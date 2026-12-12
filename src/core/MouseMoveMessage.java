/**
 * MetaCard's mouseMove, for stacks from the xTalk family that has it (converted ones: OStack.oxtOrigin): {@code mouseMove x, y}
 * (card coordinates) to the object under the pointer, or to the one pressed while the button is down, when its message path has
 * a mouseMove handler. HyperCard has no such message (mouseWithin and mouseStillDown). A mouseMove still waiting in the queue
 * takes the newer place instead of another being added (a slow handler gets the latest, not a backlog).
 * Called by the player's loop for its pointer moves and on the desktop by an AWT listener (MouseMoveDesktop).
 */
final class MouseMoveMessage {
	private MouseMoveMessage() {}

	static void moved(int x, int y, OObject pressed) {
		OStack st = HZ.stack();
		if (st == null || !st.oxtOrigin || st.curCard == null) return;
		OObject t = pressed != null ? pressed : HeadlessPointer.partAt(x, y, new boolean[1]);
		if (t == null) t = st.curCard;
		if (!TTalk.handlerInPath(t, "mousemove") && !TTalk.handlerInPath(st.curCard, "mousemove")) return;
		String[] params = {Integer.toString(x), Integer.toString(y)};
		synchronized (TTalk.messageList) {
			for (Message m : TTalk.messageList) if ("mouseMove".equals(m.message) && m.object == t) { m.params = params; return; }
		}
		TTalk.CallMessage("mouseMove", params, t);
	}
}
