/**
 * The browser's decoded-block cache (PpcBlocks: the PowerPC interpreter's code cache where there is no JIT) against the plain
 * interpreter: PpcJitTest's checks (PpcCpuTest's instruction tests, code that rewrites itself, a failing access, a jump to
 * 0, freed and reloaded code, natives called through glue, the poll pace, thousands of random programs) with the browser's
 * parts, where useJit(true) attaches PpcBlocks instead of the JIT. Headless.
 */
public class PpcBlocksTest {
	public static void main(String[] args) throws Exception {
		System.setProperty("hz.portable68k", "true"); // (before PpcHost is first used: its parts are chosen then)
		System.setProperty("hzppc.jitthreshold", "1");
		PpcJitTest.main(args);
		System.exit(0);
	}
}
