import java.util.function.BooleanSupplier;

/**
 * The Pixel Editing extension (Extensions.PIXELS) as the core sees it. Its words (imageToArray, import overlay from px, the
 * screen effects…) are checked where the core runs them (Extensions.check); the stack's pixel effects (PixelEffects: pixel
 * filters of parts and cards, pixel transitions) are kept and saved as text by the core whatever the program has, and run by
 * the pixel script compiler (TalkPixelScript), reached only through {@link #runtime}, which PixelExtension.install sets.
 * Without it (a web player built for a stack that does not declare the extension) a pixel effect has no program and does
 * nothing.
 */
final class Pixels {
	private Pixels() {}

	/** A compiled pixel effect (TalkPixelScript) */
	interface Program {
		boolean isRowWipe();
		/** whether it reads time (it is drawn again as time goes on) */
		boolean readsTime();
		void runEffect(int[] input, int[] next, int[] output, int width, int height, double scale,
			double time, double progress, double strength, double[] parameters, BooleanSupplier cancel) throws xTalkException;
		/** imageFilter and the screenFilter: over the picture in (sw x sh) into out (w x h); stop is asked row by row */
		void runImage(int[] in, int sw, int sh, int[] out, int w, int h, double scale, BooleanSupplier stop) throws xTalkException;
	}
	interface Runtime {
		Program compileEffect(String source, boolean transition) throws xTalkException;
		Program compileImage(String source) throws xTalkException;
	}
	/** Set by PixelExtension.install (the desktop, a web player built with the extension) */
	static volatile Runtime runtime;

	/** The program of a pixel effect's script, or null when this program does not have the extension */
	static Program compileEffect(String source, boolean transition) throws xTalkException {
		Runtime r = Extensions.has(Extensions.PIXELS) ? runtime : null;
		return r == null ? null : r.compileEffect(source, transition);
	}

	/** The program of imageFilter's or the screenFilter's script */
	static Program compileImage(String source) throws xTalkException {
		if (runtime == null) throw new xTalkException("Images are not available here: {0}", "imageFilter");
		return runtime.compileImage(source);
	}
}
