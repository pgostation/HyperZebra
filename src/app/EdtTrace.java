import java.io.FileWriter;
import java.io.PrintWriter;
import java.nio.file.Paths;
import java.util.concurrent.atomic.AtomicLong;

import javax.swing.SwingUtilities;

/**
 * Opt-in timing of the synchronous EDT round trips a script makes (-Dhz.edt.trace=true, or the environment variable
 * HZ_EDT_TRACE=1). For each kind it adds up how long the script thread waited in invokeAndWait and how long the task itself
 * ran on the EDT; waited minus ran is the hand-over (thread wake-up and whatever the EDT did first). Every 2 seconds with
 * hops it appends one line per kind to HyperZebra-edt-trace.txt in the home folder, then where the script thread was in that
 * time: a sampler reads its stack about every millisecond and lists the busiest methods ("leaf": the running method;
 * "in": the first HyperZebra frames under it).
 * Made to compare Windows with macOS (HCspdmetor0.1: card move 2149 on a Ryzen 5 vs 19905 on an M4 Pro).
 */
final class EdtTrace {
	static final boolean ON = Boolean.getBoolean("hz.edt.trace") || "1".equals(System.getenv("HZ_EDT_TRACE"));
	static final int FREEZE=0, CLEAR=1, UNLOCK=2, CHANGE=3, OTHER=4, STAT=5, STAT_SKIPPED=6;
	private static final String[] NAMES = {"freeze", "clear", "unlock", "change", "other", "stat", "reused"};
	private static final AtomicLong[] count = counters(), waited = counters(), ran = counters(), worst = counters();
	private static volatile long windowStart = System.nanoTime();

	private static AtomicLong[] counters(){
		AtomicLong[] a = new AtomicLong[NAMES.length];
		for(int i=0; i<a.length; i++) a[i] = new AtomicLong();
		return a;
	}

	/** A display cache checked a file (Files.readAttributes) on the calling thread: {@code nanos} long, or -1 when a recent
	 *  check was reused (RecentFileCheck). Shown as "stat" (wait = the call) and "reused". */
	static void fileCheck(long nanos){
		if(!ON) return;
		int kind = nanos<0 ? STAT_SKIPPED : STAT;
		count[kind].incrementAndGet();
		if(nanos>0){ waited[kind].addAndGet(nanos); worst[kind].accumulateAndGet(nanos, Math::max); }
	}

	private static volatile Thread scriptThread;
	private static Thread sampler;
	private static final java.util.HashMap<String,Integer> leaves = new java.util.HashMap<>(), callers = new java.util.HashMap<>();
	private static int samples;

	private static synchronized void watch(Thread t){
		if(!(t instanceof TTalk)) return;
		scriptThread = t;
		if(sampler!=null) return;
		sampler = new Thread(EdtTrace::sample, "EdtTrace sampler");
		sampler.setDaemon(true);
		sampler.start();
	}

	private static boolean own(StackTraceElement e){
		String c = e.getClassName();
		return !(c.startsWith("java.") || c.startsWith("javax.") || c.startsWith("sun.") || c.startsWith("jdk.") || c.startsWith("com.sun.") || c.equals("EdtTrace"));
	}

	private static void sample(){
		while(true){
			try{ Thread.sleep(1); }catch(InterruptedException e){ return; }
			Thread t = scriptThread;
			if(t==null || !t.isAlive()) continue;
			StackTraceElement[] st = t.getStackTrace();
			if(st.length==0) continue;
			String leaf = st[0].getClassName()+"."+st[0].getMethodName();
			StringBuilder in = new StringBuilder();
			int n = 0;
			for(StackTraceElement e : st){
				if(!own(e)) continue;
				if(n>0) in.append(" < ");
				in.append(e.getClassName()).append('.').append(e.getMethodName()).append(':').append(e.getLineNumber());
				if(++n==4) break;
			}
			synchronized(leaves){
				samples++;
				leaves.merge(leaf, 1, Integer::sum);
				callers.merge(in.toString(), 1, Integer::sum);
			}
		}
	}

	private static void top(StringBuilder b, String title, java.util.Map<String,Integer> m, int total, int limit){
		m.entrySet().stream().sorted((x,y)->y.getValue()-x.getValue()).limit(limit).forEach(e ->
			b.append(String.format("    %-4s %5.1f%%  %s%n", title, e.getValue()*100.0/total, e.getKey())));
	}

	/** SwingUtilities.invokeAndWait, timed when the trace is on. */
	static void invokeAndWait(int kind, Runnable task) throws Exception {
		if(!ON){ SwingUtilities.invokeAndWait(task); return; }
		if(scriptThread!=Thread.currentThread()) watch(Thread.currentThread());
		long[] run = new long[1];
		long start = System.nanoTime();
		SwingUtilities.invokeAndWait(() -> {
			long s = System.nanoTime();
			try{ task.run(); }finally{ run[0] = System.nanoTime()-s; }
		});
		long wait = System.nanoTime()-start;
		count[kind].incrementAndGet();
		waited[kind].addAndGet(wait);
		ran[kind].addAndGet(run[0]);
		worst[kind].accumulateAndGet(wait, Math::max);
		report();
	}

	private static void report(){
		long now = System.nanoTime(), start = windowStart;
		if(now-start < 2_000_000_000L) return;
		synchronized(EdtTrace.class){
			if(windowStart!=start) return;
			windowStart = now;
			StringBuilder b = new StringBuilder();
			b.append(String.format("%tT  %.1f s  %s %s%n", System.currentTimeMillis(), (now-start)/1e9,
				System.getProperty("os.name"), System.getProperty("sun.java2d.uiScale", "")));
			for(int k=0; k<NAMES.length; k++){
				long n = count[k].getAndSet(0), w = waited[k].getAndSet(0), r = ran[k].getAndSet(0), m = worst[k].getAndSet(0);
				if(n==0) continue;
				b.append(String.format("  %-7s %7d hops  wait %6.1f us  run %6.1f us  hand-over %6.1f us  worst %7.1f us  (%.0f ms waited)%n",
					NAMES[k], n, w/1e3/n, r/1e3/n, (w-r)/1e3/n, m/1e3, w/1e6));
			}
			synchronized(leaves){
				if(samples>0){
					b.append(String.format("  script thread: %d samples%n", samples));
					top(b, "leaf", leaves, samples, 12);
					top(b, "in", callers, samples, 15);
				}
				leaves.clear(); callers.clear(); samples = 0;
			}
			try(PrintWriter out = new PrintWriter(new FileWriter(Paths.get(System.getProperty("user.home"), "HyperZebra-edt-trace.txt").toFile(), true))){
				out.print(b);
			}catch(Exception e){
				System.err.print(b);
			}
		}
	}
}
