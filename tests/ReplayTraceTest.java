import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.StringWriter;
import java.util.List;

/** A recording's debug trace: each message's path, the handlers that took or passed it, nested calls, errors, samples. */
public class ReplayTraceTest {
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }

    /** The desktop UI host forwards the interpreter's trace calls the same way (SwingUiHost) */
    static final class TraceHost extends UiHost {
        @Override void traceSend(String message,String[] params,boolean isFunc,OObject object,OObject target) { ReplayTrace.send(message,params,isFunc,object,target); }
        @Override void traceSendEnd() { ReplayTrace.sendEnd(); }
        @Override void traceVisit(OObject object,boolean handler) { ReplayTrace.visit(object,handler); }
        @Override void traceHandlerEnd(int ret) { ReplayTrace.handlerEnd(ret); }
        @Override void traceError(String text,String statement,OObject object,int line) { ReplayTrace.error(text,statement,object,line); }
    }

    private static ReplayTrace.Message find(ReplayTrace trace,String name) {
        for (var m:trace.messages) if (trace.string(m.name).equalsIgnoreCase(name)) return m;
        throw new AssertionError("no "+name+" in the trace");
    }

    public static void main(String[] args) throws Exception {
        Platform.set(new PortablePlatform()); Host.set(new HeadlessHost()); UiHost.set(new TraceHost()); MenuNodes.set(new PlainMenus());
        HZ.setIntl(new International("en"));
        OStack stack=new OStack(null); HZ.setStack(stack);
        stack.name="Trace Lab";
        OCard card=new OCard(stack); stack.curCard=card;
        card.id=1002;
        OBackground bg=new OBackground(stack); card.bg=bg; card.parent=bg; bg.parent=stack;
        bg.id=2;
        stack.rsrc=new Rsrc(stack);
        OButton button=new OButton(card,1);
        button.name="Go";
        button.parent=card;
        TalkPump.start();
        TTalk.errorDialogForTest=()->0; TTalk.lockErrorDialogs=true;

        button.setScript("on mouseUp\n  put twice(4) into x\n  pass mouseUp\nend mouseUp");
        card.setScript("on mouseUp\n  doThing \"a\",\"b\"\nend mouseUp\nfunction twice n\n  return n*2\nend twice");
        bg.setScript("");
        stack.setScript("on doThing p\n  put p into y\nend doThing\non broken\n  put 1 into\nend broken");

        var recorder=ReplayTrace.begin(System.nanoTime());
        check(TTalk.traceMessages,"tracing switched on");
        TTalk.talk.ReceiveMessage("mouseUp",new String[0],button,button,null);
        TTalk.talk.ReceiveMessage("idle",new String[0],card,card,null);
        try { TTalk.talk.ReceiveMessage("nobodyHasThis",new String[0],card,card,null); }
        catch (xTalkException expected) {} // HyperCard: "Can't understand"
        TTalk.talk.ReceiveMessage("broken",new String[0],card,card,null);
        Thread.sleep(120);
        recorder.sample();
        ReplayTrace live=recorder.end(10_000_000);
        check(!TTalk.traceMessages,"tracing switched off");

        var out=new ByteArrayOutputStream();
        live.write(out);
        ReplayTrace trace=ReplayTrace.read(new ByteArrayInputStream(out.toByteArray()),10_000_000);
        check(trace.messages.size()==live.messages.size() && trace.samples.size()==live.samples.size(),"round trip");

        var mouseUp=find(trace,"mouseUp");
        check(mouseUp.depth==0 && mouseUp.parent<0,"mouseUp was sent from outside any handler");
        String path=trace.path(mouseUp);
        check(path.startsWith("card button \"Go\" of card id 1002 [passed]")
            && path.contains("[passed]") && path.contains("card id 1002 [handled]"),"mouseUp path: "+path);
        check(mouseUp.steps.length==2 && mouseUp.steps[0].ret()==1 && mouseUp.steps[1].ret()==0,"button passed, card took it");
        check(mouseUp.taken(),"did not reach HyperCard");

        var twice=find(trace,"twice");
        check(twice.function && twice.depth==1 && trace.messages.get(twice.parent)==mouseUp && "4".equals(twice.params),
            "twice() was called by the button's mouseUp with 4: depth "+twice.depth+" params "+twice.params);
        check(trace.path(twice).contains("card id 1002 [handled]"),"function went button → card: "+trace.path(twice));
        var doThing=find(trace,"doThing");
        check(doThing.depth==1 && "a, b".equals(doThing.params) && trace.path(doThing).endsWith("[handled]")
            && trace.path(doThing).contains("Trace Lab"),"doThing went to the stack: "+trace.path(doThing)+" "+doThing.params);
        check(doThing.us>=mouseUp.us && doThing.us+doThing.durUs<=mouseUp.us+mouseUp.durUs,"nested in time");

        for (var m:trace.messages) check(!trace.string(m.name).equalsIgnoreCase("idle"),"idle with no handler left out");
        check(trace.quiet>=1,"left-out idle counted");
        var nobody=find(trace,"nobodyHasThis");
        check(!nobody.handled() && trace.path(nobody).endsWith("HyperCard"),"unhandled message reaches HyperCard: "+trace.path(nobody));

        var broken=find(trace,"broken");
        check(broken.failed(),"the error shows on the handler: "+trace.path(broken));
        check(trace.errors.size()==1 && trace.messages.get(trace.errors.get(0).message())==broken
            && trace.errors.get(0).line()==4 && trace.string(trace.errors.get(0).object()).contains("Trace Lab"),
            "the error belongs to broken, line 5 of the stack: "+trace.errors);

        check(trace.samples.size()>=2,"samples");
        var last=trace.samples.get(trace.samples.size()-1);
        check(last.used()>0 && last.committed()>=last.used() && last.cpu()>=0,"memory and CPU sampled: "+last);

        var text=new StringWriter();
        trace.writeText(text);
        String log=text.toString();
        check(log.contains("[messages]") && log.contains("[samples]") && log.contains("[errors]")
            && log.toLowerCase(java.util.Locale.ROOT).contains("dothing\ta, b"),"text log:\n"+log);
        check(trace.messageAt(doThing.us)>=trace.messages.indexOf(doThing),"messageAt");
        System.out.println("ReplayTraceTest: "+trace.messages.size()+" messages, "+trace.samples.size()+" samples: OK");
        System.exit(0);
    }
}
