import java.awt.Component;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Supplier;

import javax.swing.JDialog;
import javax.swing.Timer;

/**
 * A window that lists things of the stack (Objects > Behaviors…, Panel Templates…) goes on showing them as they are: made or
 * given up by a script, by Undo or in an info window, or another stack in the card window. It was made again only when it was
 * clicked, and its buttons worked on the stack it had been opened for.
 */
final class ListFollower {
	private ListFollower(){}

	/** While the window is there, {@code changed} runs when what {@code state} answers is no longer the same */
	static void follow(JDialog d, Supplier<Object> state, Runnable changed){ follow(d, d.getContentPane(), state, changed); }

	/** The same for a window the IDE may hold as a tab: {@code inside} is on the screen when the window is not */
	static void follow(JDialog d, Component inside, Supplier<Object> state, Runnable changed){
		Object[] last = {state.get()};
		Timer timer = new Timer(250, null);
		timer.addActionListener(e -> {
			if(!d.isDisplayable()){ timer.stop(); return; }
			if(!inside.isShowing()) return;
			Object now = state.get();
			if(now.equals(last[0])) return;
			last[0] = now;
			changed.run();
		});
		timer.start();
	}

	/** The stack, whether (and where) it can be edited, its things with their names, and the count of the edits (who uses them) */
	static Object state(OStack stack, Object editing, List<?> things){
		List<Object> s = new ArrayList<Object>();
		s.add(System.identityHashCode(stack)); s.add(editing); s.add(AuthoringUndo.serial);
		if(things!=null) for(Object t : things){ s.add(System.identityHashCode(t)); if(t instanceof OObject o) s.add(o.name); }
		return s;
	}
}
