/**
 * The stack the handlers call each other on, where the script engine has no big stack of its own (the browser: 0.5 MB in
 * Safari, 1 MB in Chrome for the whole worker, and an overflow there ends the player, which Wasm cannot catch). A level takes
 * up to 20 KB or more (a function called in an expression in a repeat in an if), so 20 to 40 levels filled it, long before
 * TTalk.MAX_HANDLER_DEPTH.
 *
 * The host either runs every {@link #LEVELS}th level on a stack of its own (JSPI: the callers wait suspended), or says when
 * there is little room left, and the call is then "Too much handler recursion", as at MAX_HANDLER_DEPTH. On the JVM there is
 * no host: the script thread's stack holds them all (TTalk.SCRIPT_STACK_BYTES).
 */
final class HandlerStack {
	private HandlerStack() {}

	interface Host {
		/** Whether {@link #fresh} can be used */
		boolean renews();
		/** Runs the work on a new stack, and comes back when it ended. The work throws nothing. */
		void fresh(Runnable work);
		/** Whether the stack in use, with this many levels on it, has room for one more (asked only when it is not renewed) */
		boolean room(int depth);
	}
	static Host host;

	/** How many levels one stack holds: few, as Safari's workers have 0.5 MB and a level takes up to some 80 KB in Firefox (its
	 *  new stacks have 1 MB). A new stack costs little: fib(18) took as long with 2, 4 and 8. */
	static final int LEVELS = 4;
	/** the levels below the stack in use */
	private static int base;

	interface Call<T> { T run() throws xTalkException; }

	/** Whether the next handler must be run by {@link #call} */
	static boolean full() {
		if (host == null) return false;
		int depth = ScriptDebugger.frameDepth();
		if (depth < base) base = 0; // (the frames were cleared)
		return host.renews() && depth - base >= LEVELS;
	}

	/** Whether the stack is nearly used up and cannot be renewed: the next level is too much recursion */
	static boolean usedUp() {
		if (host == null || host.renews()) return false;
		int depth = ScriptDebugger.frameDepth();
		return depth >= 4 && !host.room(depth);
	}

	/** Runs the call on a new stack */
	static <T> T call(Call<T> work) throws xTalkException {
		final int below = base;
		final Object[] out = new Object[1];
		final Throwable[] error = new Throwable[1];
		base = ScriptDebugger.frameDepth();
		try {
			host.fresh(() -> {
				try { out[0] = work.run(); }
				catch (Throwable e) { error[0] = e; }
			});
		}
		finally { base = below; }
		if (error[0] instanceof xTalkException) throw (xTalkException) error[0];
		if (error[0] instanceof RuntimeException) throw (RuntimeException) error[0];
		if (error[0] instanceof Error) throw (Error) error[0];
		if (error[0] != null) throw new IllegalStateException(error[0]);
		@SuppressWarnings("unchecked") T result = (T) out[0];
		return result;
	}
}
