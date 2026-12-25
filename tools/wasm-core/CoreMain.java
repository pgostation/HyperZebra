import java.io.File;
import java.util.ArrayList;

/**
 * P1: the entry point of the headless HyperTalk core (what the browser build runs and what CoreGate measures).
 *
 * Everything the desktop would give is the core's own here: PortablePlatform (one thread, a virtual clock, its own
 * Unicode, charsets and XML), HeadlessHost, UiHost (no windows: dialogs answer with their default button), PlainMenus
 * (the standard menus). The stack comes from a StackSource (an .hzb folder or ZIP); its messages run through TalkPump on
 * this thread.
 *
 *   CoreMain <stack.hzb> [--lang en] [--probe <out.txt>] [message...]
 *     --probe: runs the HyperTalk Probe stack's groups as tools/probestack/ProbeRun does and writes its log
 */
public class CoreMain {
	public static void main(String[] a) throws Exception {
		String lang = "en", probeOut = null, path = null;
		boolean probeToOut = false;
		int bench = 0;
		long t0 = System.nanoTime();
		java.util.List<String> messages = new ArrayList<>();
		for (int i = 0; i < a.length; i++) {
			if (a[i].equals("--lang")) lang = a[++i];
			else if (a[i].equals("--probe")) probeOut = a[++i];
			else if (a[i].equals("--probe-print")) probeToOut = true;
			else if (a[i].equals("--bench")) bench = Integer.parseInt(a[++i]);
			else if (a[i].equals("--kernel")) benchKernels = a[++i].split(",");
			else if (a[i].equals("--formatcheck")) { formatCheck(Integer.parseInt(a[++i]), i + 1 < a.length && a[i + 1].matches("-?[0-9]+") ? Integer.parseInt(a[++i]) : -1); return; }
			else if (a[i].equals("--jdk")) useJdk = true; // JdkPlatform (a JVM only): the JDK's text, charsets, XML, threads
			else if (a[i].equals("--latin1")) {
				// the browser: a stack file's bytes as a string of chars 0-255, put into TeaVM's file system
				String name = a[++i], data = a[++i];
				byte[] b = new byte[data.length()];
				for (int k = 0; k < b.length; k++) b[k] = (byte) data.charAt(k);
				File dir = new File("/stacks"); dir.mkdirs();
				File f = new File(dir, name);
				try (java.io.FileOutputStream o = new java.io.FileOutputStream(f)) { o.write(b); }
				path = f.getPath();
			}
			else if (path == null) path = a[i];
			else messages.add(a[i]);
		}
		setUp(lang);
		System.out.println("platform " + Platform.get().getClass().getName());
		if (path == null) { System.out.println("no stack"); return; }
		OStack stack = open(null, path);
		OCard card = stack.curCard;
		long t1 = System.nanoTime();
		if (bench > 0) { bench(card, bench); return; }
		if (probeToOut) {
			String log = probe(card);
			long t2 = System.nanoTime();
			System.out.println(String.format(java.util.Locale.ROOT, "@@TIMES open %.1f ms, probe %.1f ms", (t1 - t0) / 1e6, (t2 - t1) / 1e6));
			System.out.println("@@LOG-BEGIN");
			System.out.println(log.replace('\r', '\n'));
			System.out.println("@@LOG-END");
			return;
		}
		if (probeOut != null) {
			String log = probe(card);
			try (java.io.FileOutputStream o = new java.io.FileOutputStream(probeOut)) { o.write(log.replace('\r', '\n').getBytes(java.nio.charset.StandardCharsets.UTF_8)); }
			System.out.println("wrote " + probeOut + " " + log.length());
			return;
		}
		for (String m : messages) { TTalk.CallMessage(m, card); TalkPump.drain(1_000_000); }
		System.out.println("done");
	}

	static boolean useJdk;

	/** The core's own platform and hosts. */
	static void setUp(String lang) throws Exception {
		// --jdk (a JVM only): JdkPlatform, by name so that the web build never reaches it
		if (useJdk) { String n = "Jdk" + "Platform"; Platform.set((Platform) Class.forName(n).getDeclaredConstructor().newInstance()); }
		else Platform.set(new PortablePlatform());
		Host.set(new HeadlessHost());
		UiHost.set(new UiHost());
		MenuNodes.set(new PlainMenus());
		BuiltInExtensions.installAll(); // (the built-in official extensions: the Probe's core has them all, as the desktop)
		HZ.setIntl(new International(lang));
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		TalkPump.start();
	}

	/** A stack read and shown at its first card, its opening messages run (HeadlessStacks: as OStack.openStackFileInThread). */
	static OStack open(StackSource source, String path) throws Exception {
		OStack stack = new OStack(null);
		stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		if (!HeadlessStacks.open(stack, path, false)) throw new java.io.IOException("cannot open " + path);
		TalkPump.drain(1_000_000);
		return stack;
	}

	/** HzNumbers (the portable Double.toString and numberFormat rounding) over a fixed series of doubles (an LCG of its
	 *  own, so the series is the same everywhere): a checksum of the texts, to compare the browser with the JVM. */
	static void formatCheck(int n, int show) {
		java.text.DecimalFormat[] fs = {TTalk.newNumberFormat("0.######"), TTalk.newNumberFormat("0.0"), TTalk.newNumberFormat("0.00"), TTalk.newNumberFormat("0.###############")};
		long seed = 20261109L, sum = 0;
		StringBuilder sample = new StringBuilder(), blocks = new StringBuilder();
		long t0 = System.nanoTime();
		for (int i = 0; i < n; i++) {
			seed = seed * 6364136223846793005L + 1442695040888963407L;
			double v = i % 2 == 0 ? Double.longBitsToDouble(seed) : (double) ((seed >>> 20) % 2000001 - 1000000) / (1L << (int) ((seed >>> 8) & 15)) / Math.pow(10, (seed >>> 4) & 7);
			if (i % 1000 == 0) blocks.append(Long.toHexString(sum & 0xFFFF)).append(i % 20000 == 19000 ? "\n" : " ");
			if (Double.isNaN(v)) continue;
			String t = HzNumbers.doubleToString(v);
			sum = sum * 31 + t.hashCode();
			StringBuilder line = show >= 0 && i >= show && i < show + 1000 ? new StringBuilder(i + " " + Long.toHexString(Double.doubleToRawLongBits(v)) + " " + t) : null;
			if (Math.abs(v) < 1e15) for (java.text.DecimalFormat f : fs) { String x = HzNumbers.format(f, v); sum = sum * 31 + x.hashCode(); if (line != null) line.append(" | ").append(x); }
			if (line != null) System.out.println("@@V " + line);
			if (i < 6) sample.append(t).append(' ');
		}
		System.out.println(String.format(java.util.Locale.ROOT, "@@FORMATCHECK %d values, checksum %d, %.1f ms; %s", n, sum, (System.nanoTime() - t0) / 1e6, sample));
		if (show == -2) System.out.println("@@BLOCKS\n" + blocks);
	}

	/** tools/runtime-benchmark/benchmark.ht's kernels (each 256 steps of numbers, chunks, offset, items), called n times
	 *  each, after a warm-up: the time of each, measured here (System.nanoTime: the browser's clock in the web build). */
	static final String BENCH_SCRIPT = String.join("\n",
		"function arithmetic pSeed", "put pSeed into x", "repeat with i = 1 to 256", "put (x * 17 + 31) mod 65536 into x", "end repeat", "return x", "end arithmetic",
		"function concat pSeed", "put \"abcdefghijklmnopqrstuvwxyz012345\" into s", "repeat with i = 1 to 256", "put char 2 to 32 of s & char 1 of s into s", "end repeat", "return charToNum(char 1 of s)", "end concat",
		"function search pSeed", "put \"abcdefghijklmnopqrstuvwxyz012345\" into s", "put 0 into x", "repeat with i = 1 to 256", "put char ((i + pSeed) mod 32 + 1) of s into needle", "add offset(needle,s) to x", "end repeat", "return x", "end search",
		"function items pSeed", "put \"alpha,bravo,charlie,delta,echo,foxtrot,golf,hotel\" into s", "put 0 into x", "repeat with i = 1 to 256", "add length(item ((i + pSeed) mod 8 + 1) of s) to x", "end repeat", "return x", "end items",
		"on benchKernel k, n", "global gBench", "repeat with b = 1 to n", "if k is \"arithmetic\" then put arithmetic(1 + b mod 2) into c", "else if k is \"concat\" then put concat(1 + b mod 2) into c",
		"else if k is \"search\" then put search(1 + b mod 2) into c", "else put items(1 + b mod 2) into c", "end repeat", "put c into gBench", "end benchKernel");
	/** --kernel a,b: only those */
	static String[] benchKernels = {"arithmetic", "concat", "search", "items"};
	static void bench(OCard card, int n) {
		card.setScript(BENCH_SCRIPT);
		StringBuilder out = new StringBuilder("@@BENCH kernel,batches,ms,us_per_batch,checksum\n");
		for (String k : benchKernels) {
			TTalk.CallMessage("benchKernel \"" + k + "\", " + Math.max(1, n / 10), "", card, false, true); TalkPump.drain(1_000_000); // warm-up
			long t0 = System.nanoTime();
			TTalk.CallMessage("benchKernel \"" + k + "\", " + n, "", card, false, true); TalkPump.drain(1_000_000);
			double ms = (System.nanoTime() - t0) / 1e6;
			String sum = "";
			MemoryData g = TTalk.globalData;
			for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase("gbench")) sum = g.valueList.get(i);
			out.append(String.format(java.util.Locale.ROOT, "%s,%d,%.1f,%.2f,%s\n", k, n, ms, ms * 1000 / n, sum));
		}
		System.out.print(out);
	}

	/** The Probe stack's groups, in order, as ProbeRun runs them on the desktop; the log they wrote. */
	static String probe(OCard card) {
		TTalk.CallMessage("do \"probeHeader\"", "", card, false, true);
		TalkPump.drain(1_000_000);
		for (OButton b : new ArrayList<>(card.btnList)) {
			if (!b.name.startsWith("T:")) continue;
			if (HZ.stack().curCard != card) { TTalk.CallMessage("go cd \"Probe\"", "", card, false, true); TalkPump.drain(1_000_000); }
			TTalk.stop = false;
			TTalk.CallMessage("logLine \"@@ \" & the short name of cd btn id " + b.id, "", card, false, true);
			TalkPump.drain(1_000_000);
			TTalk.stop = false;
			TTalk.CallMessage("runGroup", "", b, false, false);
			TalkPump.drain(1_000_000);
			TTalk.stop = false;
			if (HZ.stack().curCard != card) { TTalk.CallMessage("go cd \"Probe\"", "", card, false, true); TalkPump.drain(1_000_000); }
			TTalk.CallMessage("do \"flushLog\"", "", card, false, true);
			TalkPump.drain(1_000_000);
		}
		TTalk.CallMessage("do \"probeFooter\"", "", card, false, true);
		TalkPump.drain(1_000_000);
		MemoryData g = TTalk.globalData;
		for (int i = 0; i < g.nameList.size(); i++) if (g.nameList.get(i).equalsIgnoreCase("gprobelog")) return g.valueList.get(i);
		return "";
	}
}
