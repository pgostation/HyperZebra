import java.awt.AWTEvent;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

/** The desktop's pointer moves over the card window, for MetaCard's mouseMove (MouseMoveMessage): one AWT listener sees them over
 *  every part; the object pressed is the one under the pointer when the button went down */
final class MouseMoveDesktop {
	private MouseMoveDesktop() {}
	private static boolean installed;
	private static OObject pressed;

	static synchronized void install() {
		if (installed || java.awt.GraphicsEnvironment.isHeadless()) return;
		installed = true;
		Toolkit.getDefaultToolkit().addAWTEventListener(e -> {
			if (!(e instanceof MouseEvent m)) return;
			OStack st = HZ.stack();
			PCARD pc = PCARD.pc;
			if (st == null || !st.oxtOrigin || pc == null || pc.mainPane == null || m.getComponent() == null) return;
			if (!SwingUtilities.isDescendingFrom(m.getComponent(), pc.mainPane) && m.getComponent() != pc.mainPane) return;
			Point p = SwingUtilities.convertPoint(m.getComponent(), m.getPoint(), pc.mainPane);
			double s = Math.max(0.01, PCARD.scale());
			int x = (int) Math.floor(p.x / s), y = (int) Math.floor(p.y / s);
			switch (m.getID()) {
				case MouseEvent.MOUSE_PRESSED -> pressed = HeadlessPointer.partAt(x, y, new boolean[1]);
				case MouseEvent.MOUSE_RELEASED -> pressed = null;
				case MouseEvent.MOUSE_MOVED, MouseEvent.MOUSE_DRAGGED -> MouseMoveMessage.moved(x, y, m.getID() == MouseEvent.MOUSE_DRAGGED ? pressed : null);
				default -> {}
			}
		}, AWTEvent.MOUSE_EVENT_MASK | AWTEvent.MOUSE_MOTION_EVENT_MASK);
	}
}
