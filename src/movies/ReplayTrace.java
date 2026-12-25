import java.io.*;
import java.lang.management.ManagementFactory;
import java.lang.management.ThreadMXBean;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The debug track of a stack recording: every message and function call with the objects its path went through, the
 * handlers that ran there (how long, whether they passed it on), the message that sent it; CPU and memory every 100 ms;
 * script errors. Messages are written on the script thread (TTalk via UiHost.trace…), samples on the EDT.
 */
final class ReplayTrace {
    static final long SAMPLE_US=100_000;
    static final int MAX_MESSAGES=500_000, MAX_SAMPLES=40_000, MAX_ERRORS=10_000, MAX_STRINGS=200_000;
    private static final int FORMAT=0x485A5401, MAX_STEPS=64, MAX_PARAMS=160;
    /** Sent many times a second: kept only when a handler took them */
    static final Set<String> NOISY=Set.of("idle","mousewithin","mousestilldown","mousestilldownorup");

    /** One object on a message's path. handler: its script has a handler that ran; ret 1 passed the message on, 0 took
     *  it, below 0 an error stopped it */
    record Step(int object,boolean handler,int ret,long durUs) {}
    /** A script error: message, the index of the message whose handler had it (-1 none) */
    record ScriptError(long us,int message,String text,String statement,int object,int line) {}
    /** cpu, script, ui: percent of one core (the whole program, the script thread, the event thread); bytes of heap */
    record Sample(long us,float cpu,float script,float ui,long used,long committed,long max,int gcCount,long gcMs) {}

    static final class Message {
        long us,durUs;
        int depth,parent,name,target;
        boolean function;
        String params;
        Step[] steps;
        /** Whether a handler took it (did not pass it on), so it did not reach HyperCard itself */
        boolean taken() {
            for (Step s:steps) if (s.handler && s.ret<=0) return true;
            return false;
        }
        boolean handled() {
            for (Step s:steps) if (s.handler) return true;
            return false;
        }
        boolean failed() {
            for (Step s:steps) if (s.handler && s.ret<0) return true;
            return false;
        }
    }

    final List<String> strings;
    final List<Message> messages;
    final List<Sample> samples;
    final List<ScriptError> errors;
    /** Messages not kept: past MAX_MESSAGES, and noisy ones no handler took */
    final long dropped,quiet;

    private ReplayTrace(List<String> strings,List<Message> messages,List<Sample> samples,List<ScriptError> errors,
            long dropped,long quiet) {
        this.strings=strings;
        this.messages=messages;
        this.samples=samples;
        this.errors=errors;
        this.dropped=dropped;
        this.quiet=quiet;
    }

    String string(int index) { return index<0 || index>=strings.size()?"":strings.get(index); }

    /** The last message sent at or before us, or -1 */
    int messageAt(long us) {
        int low=0,high=messages.size();
        while (low<high) {
            int mid=(low+high)>>>1;
            if (messages.get(mid).us<=us) low=mid+1;
            else high=mid;
        }
        return low-1;
    }

    int sampleAt(long us) {
        int low=0,high=samples.size();
        while (low<high) {
            int mid=(low+high)>>>1;
            if (samples.get(mid).us<=us) low=mid+1;
            else high=mid;
        }
        return Math.max(0,low-1);
    }

    // ---------------------------------------------------------------- recording

    private static volatile Recorder active;

    /** Starts the trace of a recording that began at startNanos (System.nanoTime) */
    static Recorder begin(long startNanos) { return begin(startNanos,System::nanoTime); }

    /** The same on another clock (nanos): hz mcp's make_recording keeps the times of play's clock */
    static Recorder begin(long startNanos,java.util.function.LongSupplier clock) {
        Recorder recorder=new Recorder(startNanos,clock);
        active=recorder;
        TTalk.traceMessages=true;
        recorder.sample();
        return recorder;
    }

    static void send(String message,String[] params,boolean function,OObject object,OObject target) {
        Recorder r=active;
        if (r!=null) r.send(message,params,function,object,target);
    }
    static void sendEnd() { Recorder r=active; if (r!=null) r.sendEnd(); }
    static void visit(OObject object,boolean handler) { Recorder r=active; if (r!=null) r.visit(object,handler); }
    static void handlerEnd(int ret) { Recorder r=active; if (r!=null) r.handlerEnd(ret); }
    static void error(String text,String statement,OObject object,int line) {
        Recorder r=active;
        if (r!=null) r.error(text,statement,object,line);
    }

    static final class Recorder {
        private final long start;
        private final List<String> strings=new ArrayList<>();
        private final HashMap<String,Integer> stringIndex=new HashMap<>();
        private final IdentityHashMap<OObject,Integer> objects=new IdentityHashMap<>();
        private final List<Message> messages=new ArrayList<>();
        private final List<Sample> samples=new ArrayList<>();
        private final List<ScriptError> errors=new ArrayList<>();
        private long dropped,quiet;
        private boolean ended;
        private final ThreadLocal<ArrayDeque<Open>> open=ThreadLocal.withInitial(ArrayDeque::new);
        private final com.sun.management.OperatingSystemMXBean os;
        private final ThreadMXBean threads=ManagementFactory.getThreadMXBean();
        private long lastWall,lastCpu=-1,lastScript=-1,lastUi=-1;
        private Thread script,ui;

        /** A message going along its path on this thread: its steps so far, the handler running now */
        private static final class Open {
            final Message message;
            final int index;
            final ArrayList<Step> steps=new ArrayList<>(4);
            int handler=-1;
            long handlerStart;
            Open(Message message,int index) { this.message=message; this.index=index; }
        }

        private final java.util.function.LongSupplier clock;

        private Recorder(long start,java.util.function.LongSupplier clock) {
            this.start=start;
            this.clock=clock;
            var bean=ManagementFactory.getOperatingSystemMXBean();
            os=bean instanceof com.sun.management.OperatingSystemMXBean sun?sun:null;
            try { if (threads.isThreadCpuTimeSupported() && !threads.isThreadCpuTimeEnabled()) threads.setThreadCpuTimeEnabled(true); }
            catch (UnsupportedOperationException | SecurityException ignored) {}
        }

        private long now() { return Math.max(0,(clock.getAsLong()-start)/1000); }

        private int string(String text) {
            if (text==null) text="";
            Integer known=stringIndex.get(text);
            if (known!=null) return known;
            if (strings.size()>=MAX_STRINGS) return -1;
            strings.add(text);
            stringIndex.put(text,strings.size()-1);
            return strings.size()-1;
        }

        /** HyperTalk's own name: a part with its card or background, so the log reads like a script */
        private int object(OObject object) {
            if (object==null) return string("HyperCard");
            Integer known=objects.get(object);
            if (known!=null) return known;
            String name;
            try {
                name=object.getShortName();
                OObject owner=object.parent;
                if (owner!=null && !(object instanceof OCardBase) && !(object instanceof OStack)
                        && !(owner instanceof OStack)) name+=" of "+owner.getShortName();
                if (object instanceof OStack && object==HZ.home) name="Home";
            } catch (RuntimeException ex) { name=String.valueOf(object.objectType); }
            int index=string(name);
            objects.put(object,index);
            return index;
        }

        synchronized void send(String name,String[] params,boolean function,OObject object,OObject target) {
            if (ended) return;
            ArrayDeque<Open> stack=open.get();
            if (messages.size()>=MAX_MESSAGES) {
                dropped++;
                stack.push(new Open(null,-1));
                return;
            }
            Message m=new Message();
            m.us=now();
            m.durUs=-1;
            m.depth=stack.size();
            Open outer=stack.peek();
            m.parent=outer==null?-1:outer.index;
            m.name=string(name);
            m.function=function;
            m.target=object(target!=null?target:object);
            m.steps=new Step[0];
            m.params=params(params);
            messages.add(m);
            stack.push(new Open(m,messages.size()-1));
        }

        synchronized void sendEnd() {
            ArrayDeque<Open> stack=open.get();
            Open o=stack.poll();
            if (o==null || o.message==null || ended) return;
            Message m=o.message;
            m.durUs=Math.max(0,now()-m.us);
            m.steps=o.steps.toArray(new Step[0]);
            if (!m.handled() && m.name>=0 && NOISY.contains(strings.get(m.name).toLowerCase(Locale.ROOT))
                    && o.index==messages.size()-1) {
                messages.remove(o.index);
                quiet++;
            }
        }

        synchronized void visit(OObject object,boolean handler) {
            Open o=open.get().peek();
            if (o==null || o.message==null || ended || o.steps.size()>=MAX_STEPS) return;
            o.steps.add(new Step(object(object),handler,handler?-2:1,0));
            if (handler) {
                o.handler=o.steps.size()-1;
                o.handlerStart=now();
            }
        }

        synchronized void handlerEnd(int ret) {
            Open o=open.get().peek();
            if (o==null || o.message==null || o.handler<0) return;
            Step s=o.steps.get(o.handler);
            o.steps.set(o.handler,new Step(s.object,true,ret,Math.max(0,now()-o.handlerStart)));
            o.handler=-1;
        }

        synchronized void error(String text,String statement,OObject object,int line) {
            if (ended || errors.size()>=MAX_ERRORS) return;
            Open o=open.get().peek();
            errors.add(new ScriptError(now(),o==null?-1:o.index,text==null?"":text,statement==null?"":statement,
                object(object),line));
        }

        private static String params(String[] params) {
            if (params==null || params.length==0) return "";
            StringBuilder text=new StringBuilder();
            for (String p:params) {
                if (text.length()>0) text.append(", ");
                text.append(p==null?"":p.replace('\r',' ').replace('\n',' '));
                if (text.length()>MAX_PARAMS) break;
            }
            return text.length()>MAX_PARAMS?text.substring(0,MAX_PARAMS)+"…":text.toString();
        }

        /** CPU and memory now (on the EDT: its thread is the UI's) */
        void sample() {
            long wall=System.nanoTime();
            if (ui==null) ui=Thread.currentThread();
            if (TTalk.talk!=null) script=TTalk.talk;
            long cpu=os==null?-1:os.getProcessCpuTime();
            long scriptCpu=cpuOf(script), uiCpu=cpuOf(ui);
            var heap=ManagementFactory.getMemoryMXBean().getHeapMemoryUsage();
            int gcCount=0;
            long gcMs=0;
            for (var gc:ManagementFactory.getGarbageCollectorMXBeans()) {
                if (gc.getCollectionCount()>0) gcCount+=(int)gc.getCollectionCount();
                if (gc.getCollectionTime()>0) gcMs+=gc.getCollectionTime();
            }
            float cpuPct=0,scriptPct=0,uiPct=0;
            if (lastWall!=0 && wall>lastWall) {
                double span=wall-lastWall;
                cpuPct=percent(cpu,lastCpu,span);
                scriptPct=percent(scriptCpu,lastScript,span);
                uiPct=percent(uiCpu,lastUi,span);
            }
            lastWall=wall;
            lastCpu=cpu;
            lastScript=scriptCpu;
            lastUi=uiCpu;
            synchronized (this) {
                if (ended || samples.size()>=MAX_SAMPLES) return;
                long us=now();
                if (!samples.isEmpty() && samples.get(samples.size()-1).us>=us) return;
                samples.add(new Sample(us,cpuPct,scriptPct,uiPct,heap.getUsed(),heap.getCommitted(),heap.getMax(),gcCount,gcMs));
            }
        }

        private long cpuOf(Thread thread) {
            if (thread==null || !thread.isAlive()) return -1;
            try { return threads.getThreadCpuTime(thread.getId()); }
            catch (UnsupportedOperationException ex) { return -1; }
        }

        private static float percent(long now,long before,double span) {
            if (now<0 || before<0 || now<before) return 0;
            return (float)Math.min(100.0*Runtime.getRuntime().availableProcessors(),(now-before)*100.0/span);
        }

        /** Stops recording and gives what was recorded (messages still running end at duration) */
        ReplayTrace end(long duration) {
            if (active==this) {
                active=null;
                TTalk.traceMessages=false;
            }
            synchronized (this) {
                ended=true;
                for (Message m:messages) if (m.durUs<0) m.durUs=Math.max(0,duration-m.us);
                return new ReplayTrace(List.copyOf(strings),List.copyOf(messages),List.copyOf(samples),
                    List.copyOf(errors),dropped,quiet);
            }
        }
    }

    // ---------------------------------------------------------------- file

    void write(OutputStream output) throws IOException {
        var out=new DataOutputStream(new BufferedOutputStream(output));
        out.writeInt(FORMAT);
        out.writeInt(strings.size());
        for (String s:strings) writeText(out,s);
        out.writeInt(messages.size());
        for (Message m:messages) {
            out.writeLong(m.us);
            out.writeLong(m.durUs);
            out.writeInt(m.depth);
            out.writeInt(m.parent);
            out.writeInt(m.name);
            out.writeBoolean(m.function);
            out.writeInt(m.target);
            writeText(out,m.params==null?"":m.params);
            out.writeByte(m.steps.length);
            for (Step s:m.steps) {
                out.writeInt(s.object);
                out.writeBoolean(s.handler);
                out.writeByte(Math.max(-2,Math.min(4,s.ret)));
                out.writeLong(s.durUs);
            }
        }
        out.writeInt(samples.size());
        for (Sample s:samples) {
            out.writeLong(s.us);
            out.writeFloat(s.cpu);
            out.writeFloat(s.script);
            out.writeFloat(s.ui);
            out.writeLong(s.used);
            out.writeLong(s.committed);
            out.writeLong(s.max);
            out.writeInt(s.gcCount);
            out.writeLong(s.gcMs);
        }
        out.writeInt(errors.size());
        for (ScriptError e:errors) {
            out.writeLong(e.us);
            out.writeInt(e.message);
            writeText(out,e.text);
            writeText(out,e.statement);
            out.writeInt(e.object);
            out.writeInt(e.line);
        }
        out.writeLong(dropped);
        out.writeLong(quiet);
        out.flush();
    }

    /** A recording's trace; duration bounds its times */
    static ReplayTrace read(InputStream input,long duration) throws IOException {
        var in=new DataInputStream(new BufferedInputStream(input));
        if (in.readInt()!=FORMAT) throw invalid();
        int count=count(in,MAX_STRINGS);
        var strings=new ArrayList<String>(count);
        for (int i=0;i<count;i++) strings.add(readText(in));
        count=count(in,MAX_MESSAGES);
        var messages=new ArrayList<Message>(count);
        long last=0;
        for (int i=0;i<count;i++) {
            Message m=new Message();
            m.us=in.readLong();
            m.durUs=in.readLong();
            m.depth=in.readInt();
            m.parent=in.readInt();
            m.name=in.readInt();
            m.function=in.readBoolean();
            m.target=in.readInt();
            m.params=readText(in);
            if (m.us<last || m.us>duration || m.durUs<0 || m.depth<0 || m.parent>=i || m.parent<-1) throw invalid();
            last=m.us;
            int steps=in.readUnsignedByte();
            if (steps>MAX_STEPS) throw invalid();
            m.steps=new Step[steps];
            for (int s=0;s<steps;s++) m.steps[s]=new Step(in.readInt(),in.readBoolean(),in.readByte(),in.readLong());
            messages.add(m);
        }
        count=count(in,MAX_SAMPLES);
        var samples=new ArrayList<Sample>(count);
        for (int i=0;i<count;i++) samples.add(new Sample(in.readLong(),in.readFloat(),in.readFloat(),in.readFloat(),
            in.readLong(),in.readLong(),in.readLong(),in.readInt(),in.readLong()));
        count=count(in,MAX_ERRORS);
        var errors=new ArrayList<ScriptError>(count);
        for (int i=0;i<count;i++) {
            var e=new ScriptError(in.readLong(),in.readInt(),readText(in),readText(in),in.readInt(),in.readInt());
            if (e.message>=messages.size()) throw invalid();
            errors.add(e);
        }
        long dropped=in.readLong(),quiet=in.readLong();
        return new ReplayTrace(List.copyOf(strings),List.copyOf(messages),List.copyOf(samples),List.copyOf(errors),
            dropped,quiet);
    }

    private static int count(DataInputStream in,int limit) throws IOException {
        int count=in.readInt();
        if (count<0 || count>limit) throw invalid();
        return count;
    }

    /** writeUTF has a 64 KB limit: long texts as UTF-8 with an int length */
    private static void writeText(DataOutputStream out,String text) throws IOException {
        byte[] bytes=text.getBytes(java.nio.charset.StandardCharsets.UTF_8);
        if (bytes.length>65536) bytes=java.util.Arrays.copyOf(bytes,65536);
        out.writeInt(bytes.length);
        out.write(bytes);
    }

    private static String readText(DataInputStream in) throws IOException {
        int length=in.readInt();
        if (length<0 || length>65536) throw invalid();
        return new String(in.readNBytes(length),java.nio.charset.StandardCharsets.UTF_8);
    }

    private static IOException invalid() { return new IOException("The recording is damaged or unsupported."); }

    // ---------------------------------------------------------------- text

    /** The path in one line: objects without a handler plain, handlers marked */
    String path(Message m) {
        StringBuilder text=new StringBuilder();
        for (Step s:m.steps) {
            if (text.length()>0) text.append(" → ");
            text.append(string(s.object));
            if (s.handler) text.append(" [").append(outcome(s)).append(']');
        }
        if (!m.taken()) text.append(text.length()>0?" → ":"").append("HyperCard");
        return text.toString();
    }

    static String outcome(Step s) {
        if (s.ret<0) return International.t("error");
        if (s.ret==1) return International.t("passed");
        return International.t("handled");
    }

    static String ms(long us) { return String.format(Locale.ROOT,"%.3f",us/1000.0); }
    static String mb(long bytes) { return String.format(Locale.ROOT,"%.1f",bytes/1048576.0); }

    /** The whole trace as tab-separated text, for reading or for other tools */
    void writeText(Writer writer) throws IOException {
        var out=new PrintWriter(new BufferedWriter(writer));
        out.println("# HyperZebra stack recording debug log");
        out.println("# messages: "+messages.size()+(dropped>0?" (+"+dropped+" not recorded: limit)":"")
            +(quiet>0?", "+quiet+" idle/mouseWithin/mouseStillDown without a handler left out":""));
        out.println();
        out.println("[messages]");
        out.println("index\ttime_ms\tduration_ms\tdepth\tsent_by\tkind\tmessage\tparams\ttarget\tpath");
        for (int i=0;i<messages.size();i++) {
            Message m=messages.get(i);
            out.println(i+"\t"+ms(m.us)+"\t"+ms(m.durUs)+"\t"+m.depth+"\t"+(m.parent<0?"":m.parent)+"\t"
                +(m.function?"function":"message")+"\t"+string(m.name)+"\t"+tab(m.params)+"\t"+tab(string(m.target))
                +"\t"+tab(pathWithTimes(m)));
        }
        out.println();
        out.println("[errors]");
        out.println("time_ms\tmessage_index\tobject\tline\terror\tstatement");
        for (ScriptError e:errors) out.println(ms(e.us)+"\t"+(e.message<0?"":e.message)+"\t"+tab(string(e.object))
            +"\t"+(e.line+1)+"\t"+tab(e.text)+"\t"+tab(e.statement));
        out.println();
        out.println("[samples]");
        out.println("time_ms\tcpu_pct\tscript_thread_pct\tui_thread_pct\theap_used_mb\theap_committed_mb\theap_max_mb\tgc_count\tgc_ms");
        for (Sample s:samples) out.println(ms(s.us)+"\t"+String.format(Locale.ROOT,"%.1f\t%.1f\t%.1f",s.cpu,s.script,s.ui)
            +"\t"+mb(s.used)+"\t"+mb(s.committed)+"\t"+mb(s.max)+"\t"+s.gcCount+"\t"+s.gcMs);
        out.flush();
        if (out.checkError()) throw new IOException("Could not write the debug log.");
    }

    private String pathWithTimes(Message m) {
        StringBuilder text=new StringBuilder();
        for (Step s:m.steps) {
            if (text.length()>0) text.append(" -> ");
            text.append(string(s.object));
            if (s.handler) text.append(" [").append(s.ret<0?"error":s.ret==1?"passed":"handled").append(' ')
                .append(ms(s.durUs)).append(" ms]");
        }
        if (!m.taken()) text.append(text.length()>0?" -> ":"").append("HyperCard");
        return text.toString();
    }

    private static String tab(String text) {
        return text==null?"":text.replace('\t',' ').replace('\r',' ').replace('\n',' ');
    }
}
