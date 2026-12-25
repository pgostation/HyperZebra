import java.awt.Component;
import java.awt.GraphicsConfiguration;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.Window;
import java.awt.event.KeyEvent;

import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.KeyStroke;

/**
 * Where a small window of an editor goes, and its Escape key. An editor the IDE holds as a tab is itself a hidden window: what
 * was placed by it (or had it as its parent) came up in the middle of the screen, or outside it.
 */
final class DialogPlace {
	private DialogPlace(){}

	/** What a small window opened from {@code f} goes over: its tab while the IDE holds it, the window itself, else the card window */
	static Component over(Window f){
		Component tab = GIde.hostedTab(f);
		if(tab!=null) return tab.isShowing() ? tab : PCARD.pc;
		if(f!=null && f.isShowing()) return f;
		return PCARD.pc!=null && PCARD.pc.isShowing() ? PCARD.pc : f;
	}

	/** That place on the screen */
	static Rectangle area(Window f){
		Component c = over(f);
		if(c==null) return new Rectangle(0, 0, 0, 0);
		if(c instanceof Window || !c.isShowing()) return c.getBounds();
		Point at = c.getLocationOnScreen();
		return new Rectangle(at.x, at.y, c.getWidth(), c.getHeight());
	}

	/** The window ({@code width} × {@code height}) in the middle of what it was opened from, {@code down} lower, all of it on the screen */
	static void center(Window d, Window owner, int width, int height, int down){
		Rectangle a = area(owner);
		at(d, owner, a.x+a.width/2-width/2, a.y+a.height/2-height/2+down, width, height);
	}

	/** The same at the top of it: the picture below stays in view */
	static void top(Window d, Window owner, int width, int height){
		Rectangle a = area(owner);
		at(d, owner, a.x+a.width/2-width/2, a.y+20, width, height);
	}

	private static void at(Window d, Window owner, int x, int y, int width, int height){
		Component c = over(owner);
		GraphicsConfiguration screen = c==null ? null : c.getGraphicsConfiguration();
		if(screen!=null){
			Rectangle s = screen.getBounds();
			x = Math.max(s.x, Math.min(x, s.x+s.width-width));
			y = Math.max(s.y, Math.min(y, s.y+s.height-height));
		}
		d.setBounds(x, y, width, height);
	}

	/** Escape does what the Cancel button does */
	static void escape(JDialog d, JButton cancel){
		d.getRootPane().registerKeyboardAction(e -> cancel.doClick(0), KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE, 0), JComponent.WHEN_IN_FOCUSED_WINDOW);
	}

	/** A Cancel button in the person's language; its command stays "Cancel" (the listeners ask for that) */
	static JButton cancelButton(){
		JButton b = new JButton(International.t("Cancel"));
		b.setActionCommand("Cancel");
		return b;
	}
}
