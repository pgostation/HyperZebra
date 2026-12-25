import java.awt.Component;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntSupplier;
import javax.swing.JOptionPane;

/**
 * An editor whose edits reach the stack only when they are applied: a timeline, a card animation, a shader whose text has an
 * error, a picture or a sound being edited. Its window goes with the stack, so closing the stack, quitting or going to
 * another stack asks about them first (UnappliedQuestion); in the IDE they are in its close question (GIde.unsavedItems).
 */
interface UnappliedEdits {
	/** Whether it edits this stack. */
	boolean belongsTo(OStack stack);
	/** What is not applied, one line of the question; null when nothing is. Event thread. */
	String unapplied();
	/** The edits go into the stack; false when they can not (the editor shows why). */
	boolean applyEdits();
	/** The edits are given up: it is not asked about them again. */
	void dropEdits();
	/** It stays open, with its edits, when the stack is left for a window of its own (the resource editors: ResSession.park). */
	default boolean keptWhenParked() { return false; }
}

/** The question about edits that are not applied. */
final class UnappliedQuestion {
	private UnappliedQuestion() {}

	static final int APPLY = 0, DONT_APPLY = 1, CANCEL = 2;

	/** For the tests: the answer (APPLY, DONT_APPLY, CANCEL) instead of the question; null asks. */
	static volatile IntSupplier answerForTest;

	/** "{0} has changes that are not applied." */
	static String line(String name) { return International.t("{0} has changes that are not applied.", name); }

	/** Apply (when they can be applied), Don't Apply or (when cancellable) Cancel; its close box is Cancel, or -1. */
	static int ask(Component parent, String title, String message, boolean canApply, boolean cancellable) {
		IntSupplier test = answerForTest;
		if(test!=null) return test.getAsInt();
		if(GraphicsEnvironment.isHeadless()) return DONT_APPLY;
		ArrayList<String> labels = new ArrayList<String>();
		ArrayList<Integer> answers = new ArrayList<Integer>();
		if(canApply){ labels.add(International.t("Apply")); answers.add(APPLY); }
		labels.add(International.t("Don't Apply")); answers.add(DONT_APPLY);
		if(cancellable){ labels.add(International.t("Cancel")); answers.add(CANCEL); }
		//(what loses nothing is what Return chooses)
		Object first = canApply || !cancellable ? labels.get(0) : labels.get(labels.size()-1);
		int chosen = JOptionPane.showOptionDialog(parent, message, title, JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, labels.toArray(), first);
		return chosen>=0 ? answers.get(chosen) : cancellable ? CANCEL : -1;
	}

	/** The open editors with edits of the stack that are not applied (parking: only those that do not stay with it). Event thread. */
	static List<UnappliedEdits> of(OStack stack, boolean parking) {
		ArrayList<UnappliedEdits> list = new ArrayList<UnappliedEdits>();
		for(Window w : Window.getWindows())
			if(w.isDisplayable() && w instanceof UnappliedEdits && ((UnappliedEdits)w).belongsTo(stack)
				&& !(parking && ((UnappliedEdits)w).keptWhenParked()) && ((UnappliedEdits)w).unapplied()!=null) list.add((UnappliedEdits)w);
		return list;
	}

	/** Before the stack goes (it closes, HyperZebra quits, another stack comes) or is parked: false when it stays. Any thread. */
	static boolean settle(OStack stack, boolean parking) {
		if(stack==null) return true;
		final boolean[] go = { true };
		WindowUI.runOnEventThread(() -> go[0] = settle(of(stack, parking), ResSession.find(stack), PCARD.pc));
		return go[0];
	}

	/** Asks about these editors' edits; false when they stay as they are (Cancel, or one of them could not be applied). Event thread. */
	static boolean settle(List<UnappliedEdits> editors, ResSession session, Component parent) {
		if(editors.isEmpty()) return true;
		StringBuilder message = new StringBuilder();
		for(UnappliedEdits e : editors) message.append(message.length()>0 ? "\n" : "").append(e.unapplied());
		int answer = ask(parent, International.t("Not applied"), message.toString(), true, true);
		if(answer==DONT_APPLY){
			for(UnappliedEdits e : editors) e.dropEdits();
			return true;
		}
		if(answer!=APPLY) return false;
		boolean clean = session!=null && !session.isDirty();
		if(!applyAll(editors)) return false;
		//what these pictures and sounds put into the working copy was just agreed to: it goes into the stack, not asked about again
		return !clean || !session.isDirty() || session.commit();
	}

	/** Applies them all; one that can not be is brought to the front, and false. */
	static boolean applyAll(List<UnappliedEdits> editors) {
		for(UnappliedEdits e : editors) if(!e.applyEdits()){
			if(!GraphicsEnvironment.isHeadless()){ ((Window)e).setVisible(true); ((Window)e).toFront(); }
			return false;
		}
		return true;
	}
}
