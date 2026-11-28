import java.io.File;
import java.io.IOException;

/** PpcHost on the desktop: the JVM's Math.fma, the JIT, java.nio.file */
final class PpcHostDesktop extends PpcHost {
	PpcHostDesktop() {}
	@Override double doFma(double a, double b, double c) { return Math.fma(a, b, c); }
	@Override boolean jitWanted(Boolean program) { return PpcJit.wanted(program); }
	@Override Thread poller(Runnable once, java.util.function.BooleanSupplier going, String name) {
		Thread t = new Thread(() -> { while (going.getAsBoolean()) { once.run(); try { Thread.sleep(1); } catch (InterruptedException e) { return; } } }, name);
		t.setDaemon(true);
		return t;
	}
	@Override void start(Thread t) { t.start(); }
	@Override void spinWait(long remainingNanos) { Thread.onSpinWait(); }
	@Override PpcCpu.Jit attachJit(M68kMemory memory, PpcCpu cpu) { return PpcJit.attach(memory, cpu); }
	@Override byte[] read(File f) throws IOException { return java.nio.file.Files.readAllBytes(f.toPath()); }
}
