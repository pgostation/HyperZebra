import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * hz mcp's make_recording: a take (.hzreplay) made while play runs, as File ▸ Record Stack… makes one in the app
 * (ReplayRecorder): the card every 32 ms of play's clock, a checkpoint every 250 ms where the stack allows them (the place
 * resume_recording, and the app's Replay window, go on from), the trace of the messages, handlers and errors. All times are
 * play's: the time the frames take to draw and write is taken back from the stack's clock (Platform.takeBack) and not
 * counted against the run's time limit (CliSession.held). On the script thread, between the messages (play's hook).
 */
final class HzMcpRecorder {
	static final long EVERY = CardRecording.FRAME_INTERVAL_US * 1000L, CHECKPOINT_EVERY = 250_000_000L, SAMPLE_EVERY = ReplayTrace.SAMPLE_US * 1000L;

	private final CliSession session;
	private final OStack stack;
	private final int width, height;
	private final CardRecording.Builder take;
	private final CardRecording.Viewport view;
	private final ReplayCheckpoint capture = new ReplayCheckpoint();
	private final boolean checkpoints;
	final ReplayTrace.Recorder trace;
	private long nextFrame, nextCheckpoint, nextSample, lastFrame = -1;
	/** where play ended (nanos of its clock), or -1 */
	long endedAt = -1;
	int frames, checkpointsTaken;
	final List<String> problems = new ArrayList<>();
	private IOException failure;

	/** source: the stack file's (HzMcpRecording.sourceOf); clock: play's (nanos) */
	HzMcpRecorder(CliSession session, OStack stack, String source, boolean withTrace, boolean withCheckpoints, java.util.function.LongSupplier clock) throws IOException {
		this.session = session;
		this.stack = stack;
		width = stack.width;
		height = stack.height;
		take = new CardRecording.Builder(source, width, height);
		view = CardRecording.Viewport.fit(new Rectangle(width, height));
		checkpoints = withCheckpoints;
		trace = withTrace ? ReplayTrace.begin(0, clock) : null;
		if (trace != null) session.ui.trace = new CliUiHost.Trace() {
			public void send(String message, String[] params, boolean isFunc, OObject object, OObject target) { ReplayTrace.send(message, params, isFunc, object, target); }
			public void sendEnd() { ReplayTrace.sendEnd(); }
			public void visit(OObject object, boolean handler) { ReplayTrace.visit(object, handler); }
			public void handlerEnd(int ret) { ReplayTrace.handlerEnd(ret); }
			public void error(String text, String statement, OObject object, int line) { ReplayTrace.error(text, statement, object, line); }
		};
	}

	boolean checkpointsAllowed() { return checkpoints; }

	/** At each turn of play: a frame, a checkpoint, a sample when they are due */
	void at(long played) {
		if (failure != null) return;
		long t0 = System.nanoTime();
		session.held = true;
		try {
			if (HZ.stack() != stack || stack.width != width || stack.height != height) {
				if (problems.isEmpty()) problems.add(HzMcpPlay.ms(played) + " ms: the stack or its size changed: the take stops at its last frame");
				failure = new IOException("stopped");
				return;
			}
			if (played >= nextFrame) {
				frame(played);
				nextFrame = (played / EVERY + 1) * EVERY;
			}
			if (checkpoints && played >= nextCheckpoint && !HZ.lockedScreen && stack.curCard != null) {
				nextCheckpoint = played + CHECKPOINT_EVERY;
				try {
					byte[] xml = StackXml.snapshot(stack), state = capture.capture(stack);
					take.checkpoint(played / 1000, stack.curCard.id, xml, state);
					checkpointsTaken++;
				} catch (XmlException | IOException | RuntimeException e) {
					if (problems.size() < 10) problems.add(HzMcpPlay.ms(played) + " ms: no checkpoint: " + e.getMessage());
				}
			}
			if (trace != null && played >= nextSample) {
				nextSample = played + SAMPLE_EVERY;
				trace.sample();
			}
		} finally {
			session.held = false;
			Platform.get().takeBack(System.nanoTime() - t0);
		}
	}

	/** The time it wants its next turn at */
	long next() {
		if (failure != null) return -1;
		long n = nextFrame;
		if (checkpoints) n = Math.min(n, nextCheckpoint);
		return n;
	}

	/** The last frame at the end of play */
	void end(long played) {
		endedAt = played;
		if (failure != null || played <= lastFrame) return;
		long t0 = System.nanoTime();
		session.held = true;
		try { frame(played); }
		finally { session.held = false; Platform.get().takeBack(System.nanoTime() - t0); }
	}

	private void frame(long played) {
		try {
			BufferedImage card = HzMcpPlay.render(stack, 1);
			BufferedImage img = new BufferedImage(view.width(), view.height(), BufferedImage.TYPE_INT_RGB);
			Graphics2D g = img.createGraphics();
			try { g.drawImage(card, 0, 0, view.width(), view.height(), null); } finally { g.dispose(); }
			take.frame(played / 1000, img);
			lastFrame = played;
			frames++;
		} catch (IOException | RuntimeException e) {
			failure = e instanceof IOException io ? io : new IOException(e.toString(), e);
			problems.add(HzMcpPlay.ms(played) + " ms: the frame could not be kept: " + e.getMessage());
		}
	}

	/**
	 * The take written to target (a new file) after play has run for duration (nanos); false: nothing was made (no
	 * frame). The temporary folder goes in any case.
	 */
	boolean finish(long duration, File target) throws IOException {
		session.ui.trace = null;
		ReplayTrace traced = trace == null ? null : trace.end(duration / 1000);
		try {
			if (frames == 0) return false;
			if (traced != null) take.trace(traced);
			try (CardRecording r = take.finish(Math.max(1, duration / 1000))) {
				File parent = target.getAbsoluteFile().getParentFile();
				if (parent != null) Files.createDirectories(parent.toPath());
				Files.copy(take.directory.resolve("take.hzreplay"), target.toPath());
			}
			return true;
		} finally {
			take.close();
		}
	}

	/** If play stops without finish (an error before it): the trace ends and the files go */
	void discard() {
		session.ui.trace = null;
		if (trace != null) trace.end(0);
		try { take.close(); } catch (IOException ignored) { }
	}
}
