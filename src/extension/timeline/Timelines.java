import java.io.IOException;
import java.util.EnumMap;
import java.util.List;

/**
 * The Timelines extension (Extensions.TIMELINE) as the core sees it: card animations (a card's timelines of its parts,
 * TimelinePlayer) and the timelines of cards and of the stack (ShowPlayer). The stack's definitions (Timeline, Show) are
 * read and saved by the core whatever the program has; what plays them is reached only through {@link #runtime}, which
 * TimelineExtension.install sets. Without it (a web player built for a stack that does not declare the extension), the
 * players here do nothing: the parts stay where the stack has them.
 */
final class Timelines {
	private Timelines() {}

	/** A card's card animations: transport, held values, sound clocks, markers (TimelinePlayer) */
	interface CardPlayer {
		void definitions(List<Timeline.Clip> clips);
		void leave(long now);
		void close();
		boolean event(Timeline.Trigger trigger, Timeline.Target source, Timeline.Target panel, long now);
		String control(Timeline.Clip clip, String action, long us, long now);
		void preview(Timeline.Clip clip, long us, boolean play, long now);
		long previewTime(long now);
		String previewError();
		boolean active();
		void writeReplay(java.io.DataOutputStream out, long now) throws IOException;
		void readReplay(java.io.DataInputStream in, long now) throws IOException;
		boolean tick(OCard card, long now, boolean dispatchMarkers);
		EnumMap<Timeline.Property,Timeline.Key> values(OCard card, Timeline.Target target, long now);
		boolean override(Timeline.Target target, Timeline.Property property);
	}
	/** The timelines (Show) of the card shown and of the stack (ShowPlayer) */
	interface StackPlayer {
		void clear();
		boolean active();
		boolean running();
		void cardShown(int id, int transitionSource);
		String control(Show.Def def, int card, String action, long us, boolean silent);
		boolean tick();
		void preview(Show.Def def, int card, long us);
		EnumMap<Timeline.Property,Timeline.Key> values(OCard card, Timeline.Target target);
		boolean override(OCard card, Timeline.Target target, Timeline.Property property);
		boolean moves(OCard card);
		boolean event(String message, OObject receiver, OCard cd);
	}
	interface Runtime {
		CardPlayer card();
		StackPlayer stack(OStack stack);
	}
	/** Set by TimelineExtension.install (the desktop, a web player built with the extension) */
	static volatile Runtime runtime;

	/** A card's player: the extension's when it works for this stack (Extensions.enabled), or one that does nothing */
	static CardPlayer card(OStack stack) {
		Runtime r = runtime(stack);
		return r == null ? NO_CARD : r.card();
	}
	static StackPlayer stack(OStack stack) {
		Runtime r = runtime(stack);
		return r == null ? NO_STACK : r.stack(stack);
	}
	private static Runtime runtime(OStack stack) {
		return Extensions.enabled(stack, Extensions.TIMELINE) ? runtime : null;
	}

	static final CardPlayer NO_CARD = new CardPlayer() {
		public void definitions(List<Timeline.Clip> clips) {}
		public void leave(long now) {}
		public void close() {}
		public boolean event(Timeline.Trigger trigger, Timeline.Target source, Timeline.Target panel, long now) { return false; }
		public String control(Timeline.Clip clip, String action, long us, long now) { return ""; }
		public void preview(Timeline.Clip clip, long us, boolean play, long now) {}
		public long previewTime(long now) { return -1; }
		public String previewError() { return ""; }
		public boolean active() { return false; }
		// (TimelinePlayer's form with nothing in it: not idle-started, no clip started, no run)
		public void writeReplay(java.io.DataOutputStream out, long now) throws IOException { out.writeBoolean(false); out.writeInt(0); out.writeInt(0); }
		public void readReplay(java.io.DataInputStream in, long now) throws IOException {
			in.readBoolean();
			int seen = AnimationSession.replayCount(in, Timeline.MAX_CLIPS);
			for (int i = 0; i < seen; i++) in.readUTF();
			int runs = AnimationSession.replayCount(in, Timeline.MAX_CLIPS);
			for (int i = 0; i < runs; i++) {
				in.readUTF(); in.readLong(); in.readLong(); in.readBoolean();
				int overrides = AnimationSession.replayCount(in, 65536);
				for (int j = 0; j < overrides; j++) { in.readInt(); in.readUTF(); in.readInt(); in.readInt(); }
			}
		}
		public boolean tick(OCard card, long now, boolean dispatchMarkers) { return false; }
		public EnumMap<Timeline.Property,Timeline.Key> values(OCard card, Timeline.Target target, long now) { return null; }
		public boolean override(Timeline.Target target, Timeline.Property property) { return false; }
	};
	static final StackPlayer NO_STACK = new StackPlayer() {
		public void clear() {}
		public boolean active() { return false; }
		public boolean running() { return false; }
		public void cardShown(int id, int transitionSource) {}
		public String control(Show.Def def, int card, String action, long us, boolean silent) { return ""; }
		public boolean tick() { return false; }
		public void preview(Show.Def def, int card, long us) {}
		public EnumMap<Timeline.Property,Timeline.Key> values(OCard card, Timeline.Target target) { return null; }
		public boolean override(OCard card, Timeline.Target target, Timeline.Property property) { return false; }
		public boolean moves(OCard card) { return false; }
		public boolean event(String message, OObject receiver, OCard cd) { return false; }
	};
}
