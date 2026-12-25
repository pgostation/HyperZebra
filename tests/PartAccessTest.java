/**
 * What a screen reader is told about a card's parts (PartAccess): the name, else the tooltip, else a button's first line of
 * contents, else "Card button N"; the tooltip as the description; and the Swing parts' AccessibleContexts say the same.
 */
public class PartAccessTest {
	public static void main(String[] args) throws Exception {
		OButton b = new OButton(null, 2);
		b.style = 1; b.showName = false; b.name = "Next";
		check("Next", PartAccess.name(b), "a hidden name still names the button");
		check("", PartAccess.description(b), "no tooltip, no description");
		tooltip(b, "Go to the next card");
		check("Go to the next card", PartAccess.description(b), "tooltip as description");

		b.name = "";
		check("Go to the next card", PartAccess.name(b), "tooltip when nameless");
		check("", PartAccess.description(b), "the tooltip is not said twice");
		b.userProps.clear();
		b.setTextInternal("Start over\nsecond line");
		check("Start over", PartAccess.name(b), "first line of the contents");
		b.setTextInternal("");
		check(true, PartAccess.name(b).endsWith(" 0") && PartAccess.name(b).length() > 2, "kind name: " + PartAccess.name(b));

		b.style = 9; check("checkbox", PartAccess.role(b), "check box role");
		b.style = 10; check("radio", PartAccess.role(b), "radio role");
		b.style = 8; check("popup", PartAccess.role(b), "pop-up role");

		OField f = new OField(null, 1);
		f.name = "Address";
		f.enabled = false; check("textbox", PartAccess.role(f), "unlocked field");
		f.enabled = true; check("text", PartAccess.role(f), "locked field");
		check("Address", PartAccess.name(f), "field name");

		javax.swing.SwingUtilities.invokeAndWait(() -> {
			OButton named = new OButton(null, 3);
			named.name = "OK"; named.showName = false;
			tooltip(named, "Closes the dialog");
			MyButton mb = new MyButton(named, "");
			check("OK", mb.getAccessibleContext().getAccessibleName(), "MyButton name");
			check("Closes the dialog", mb.getAccessibleContext().getAccessibleDescription(), "MyButton description");
			check(javax.accessibility.AccessibleRole.PUSH_BUTTON, mb.getAccessibleContext().getAccessibleRole(), "MyButton role");
			MyCheck mc = new MyCheck(named, "");
			check("OK", mc.getAccessibleContext().getAccessibleName(), "MyCheck name");
			check(javax.accessibility.AccessibleRole.CHECK_BOX, mc.getAccessibleContext().getAccessibleRole(), "MyCheck role");
			MyTextArea ta = new MyTextArea("hello");
			ta.fldData = f;
			check("Address", ta.getAccessibleContext().getAccessibleName(), "MyTextArea name");
		});
		System.out.println("Part access test passed.");
	}

	private static void tooltip(OObject o, String s) {
		if (o.userProps == null) o.userProps = new java.util.LinkedHashMap<String, String>();
		o.userProps.put("tooltip", s);
	}
	private static void check(Object expected, Object actual, String what) {
		if (!expected.equals(actual)) throw new AssertionError(what + ": " + actual + " (expected " + expected + ")");
	}
}
