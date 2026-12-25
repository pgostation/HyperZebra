import java.awt.Window;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.TreeSet;
import javax.swing.SwingUtilities;
import javax.swing.tree.DefaultMutableTreeNode;
import javax.swing.tree.TreePath;

/**
 * Outline fields (outlineStyle): JSON or tab-indented text as a tree (FieldOutlineData), the HyperTalk properties
 * (outlineStyle, outlineLevel, selectedPath, selectedLine/selectedText), tableStyle and outlineStyle excluding each other,
 * saving in the .hzb XML, and the view itself (nodes from the text, open levels, open nodes kept when a script changes the
 * text, the selection kept in the field, labels edited in place writing the line back).
 */
public class FieldOutlineTest {
	static int checks;
	static void check(boolean ok, String label){ checks++; if(!ok) throw new AssertionError(label); }
	static void same(String expected, String actual, String label){
		check(expected.equals(actual), label+": expected <"+expected+"> got <"+actual+">");
	}
	static String script(String source) throws Exception {
		MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
		Method method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true); TTalk.stop = false;
		OCard card = PCARD.pc.stack.curCard;
		return ((Result)method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1)).theResult;
	}
	static void run(String source) throws Exception { same("done", script(source+"\nreturn \"done\""), source); }
	static void expect(String expression, String value) throws Exception { same(value, script("return "+expression), expression); }
	static void flushEDT() throws Exception { SwingUtilities.invokeAndWait(() -> {}); SwingUtilities.invokeAndWait(() -> {}); }

	static final String PLAN = "Trip\n\tDay 1\n\t\tTokyo\n\t\tKyoto\n\tDay 2\n\n\t\t\tOsaka\nNotes";
	static final String JSON = "{\"city\":\"Tokyo\",\"weather\":{\"temp\":21.5,\"days\":[{\"name\":\"Mon\"},{\"name\":\"Tue\"}]},\"ok\":true,\"none\":null}";

	static void data() throws Exception {
		FieldOutlineData.Tree t = FieldOutlineData.parse(PLAN);
		check(!t.json, "indented text is not JSON");
		check(t.root.children.size()==2, "two top-level lines");
		FieldOutlineData.Node trip = t.root.children.get(0);
		same("Trip", trip.label, "top label");
		check(trip.children.size()==2 && trip.children.get(0).children.size()==2, "tabs give the levels");
		FieldOutlineData.Node day2 = trip.children.get(1);
		check(day2.children.size()==1 && day2.children.get(0).label.equals("Osaka") && day2.children.get(0).line==7,
			"a line indented more than one step is still a child; blank lines are skipped but counted");
		same("Kyoto", t.atLine(4).label, "node at a line");
		same("Trip\n\tDay 1\n\t\tNara\n\t\tKyoto\n\tDay 2\n\n\t\t\tOsaka\nNotes", FieldOutlineData.setLabel(PLAN, 3, "Nara"), "a label keeps its tabs");
		same("a\n\tb c\n", FieldOutlineData.setLabel("a\n\tb\n", 2, "b\tc"), "tabs typed into a label become spaces, final return kept");

		FieldOutlineData.Tree j = FieldOutlineData.parse(JSON);
		check(j.json, "JSON object text is JSON");
		same("city: Tokyo", j.root.children.get(0).label, "a string member");
		same("weather {2}", j.root.children.get(1).label, "an object member");
		same("days [2]", j.find("weather.days").label, "an array member");
		same("name: Tue", j.find("weather.days.2.name").label, "array indexes from 1 in the path");
		same("none: null", j.find("none").label, "null shown");

		//the line changes typing makes
		same("a\n\tb\n\tnew\nc", FieldOutlineData.insertLine("a\n\tb\nc", 3, 1, "new"), "a new line in between");
		same("x", FieldOutlineData.insertLine("", 1, 0, "x"), "the first line");
		same("a\nb\n", FieldOutlineData.insertLine("a\n", 2, 0, "b"), "a last line before the final return");
		same("a\nc", FieldOutlineData.deleteLine("a\nb\nc", 2), "a line removed");
		same("", FieldOutlineData.deleteLine("a", 1), "the only line removed");
		same("a\n\tb\n\t\tc\nd", FieldOutlineData.shift("a\nb\n\tc\nd", 2, 3, 1), "lines indented");
		same("a\nb\n\tc", FieldOutlineData.shift("a\n\tb\n\t\tc", 2, 3, -1), "lines outdented");
		check(FieldOutlineData.depth(PLAN, 7)==3 && FieldOutlineData.depth(PLAN, 1)==0, "a line's tabs");
		check(FieldOutlineData.lastLine(t.root.children.get(0))==7, "a node's last line with its children");
		FieldOutlineData.Tree typed = FieldOutlineData.parse("a\n\t"+FieldOutlineData.NEW_NODE);
		check(typed.atLine(2)!=null && typed.atLine(2).label.isEmpty(), "a new node being typed shows as empty");
		same("21.5", j.find("weather.temp").text(), "a scalar's value");
		same("Mon", TalkCollection.decode(j.find("weather.days.1").text()).get("name"), "an object's value is a collection");
		check(FieldOutlineData.parse("[1, 2]").json, "a JSON array");
		check(!FieldOutlineData.parse("[not json\n\tchild").json, "bracket text that is not JSON is an indented outline");
		String collection = TalkCollection.decode(TalkJson.value("{\"a\":{\"b\":[\"x\",\"y\"]}}", "a")).encode();
		FieldOutlineData.Tree c = FieldOutlineData.parse(collection);
		check(c.json && c.find("b.2").label.equals("2: y"), "a HyperTalk collection is shown like JSON");
	}

	static OField field(OCard card, int id, String name, String text){
		OField f = new OField(card, id);
		f.name = name;
		f.left = 10; f.top = 20; f.width = 300; f.height = 200;
		f.setText(text);
		card.partsList.add(f);
		card.fldList.add(f);
		return f;
	}

	static void hyperTalk(OField f) throws Exception {
		String ref = "field \"Plan\"";
		expect("the outlineStyle of "+ref, "false");
		run("set the tableStyle of "+ref+" to true");
		run("set the outlineStyle of "+ref+" to true");
		check(f.outlineStyle && !f.tableStyle, "outlineStyle turns tableStyle off");
		run("set the tableStyle of "+ref+" to true");
		check(f.tableStyle && !f.outlineStyle, "and the other way round");
		run("set the outlineStyle of "+ref+" to true");
		expect("the outlineLevel of "+ref, "1");
		run("set the outlineLevel of "+ref+" to 3");
		expect("the outlineLevel of "+ref, "3");
		run("set the outlineLevel of "+ref+" to 1");

		run("set the selectedLine of "+ref+" to 4");
		expect("the selectedLine of "+ref, "line 4 of card field 1");
		expect("the selectedText of "+ref, "Kyoto");
		run("select line 2 of "+ref);
		expect("the selectedLine of "+ref, "line 2 of card field 1");
		expect("the selectedText of "+ref, "Day 1");
		boolean refused = false;
		try{ script("set the selectedPath of "+ref+" to \"a.b\""); }catch(Exception e){ refused = true; }
		check(refused, "selectedPath is for JSON outlines");

		run("put \""+JSON.replace("\"", "\" & quote & \"")+"\" into "+ref);
		same(JSON, f.getText(), "JSON put into the field");
		run("set the selectedPath of "+ref+" to \"weather.days.2.name\"");
		expect("the selectedPath of "+ref, "weather.days.2.name");
		expect("the selectedText of "+ref, "Tue");
		expect("JSONValue("+ref+", the selectedPath of "+ref+")", "Tue");
		f.setScript("on pick\nglobal picked\nput JSONValue(me, the selectedPath of me) into picked\nend pick");
		run("send \"pick\" to "+ref);
		same("Tue", script("global picked\nreturn picked"), "JSONValue(me, the selectedPath of me) in the field's script");
		refused = false;
		try{ script("set the selectedPath of "+ref+" to \"weather.nothing\""); }catch(Exception e){ refused = true; }
		check(refused, "a path that is not there is refused");
		run("set the selectedPath of "+ref+" to empty");
		expect("the selectedPath of "+ref, "");
		f.setText(PLAN);
	}

	static void xml(OField f, OCard card) throws Exception {
		f.outlineLevel = 2;
		StringWriter out = new StringWriter();
		var writer = StaxXml.out(out);
		f.writeXML(writer);
		writer.close();
		OField loaded = new OField(card, f.id);
		XmlIn reader = StaxXml.in(new StringReader(out.toString()));
		reader.nextTag();
		loaded.readXML(reader);
		check(loaded.outlineStyle && !loaded.tableStyle && loaded.outlineLevel==2, "outline saved");
		f.outlineLevel = 1;
		OField plain = new OField(card, 99);
		out = new StringWriter();
		writer = StaxXml.out(out);
		plain.writeXML(writer);
		writer.close();
		check(!out.toString().contains("outline"), "a field that is not an outline saves as before");
	}

	static int visibleRows(FieldOutline o) throws Exception {
		int[] n = new int[1];
		SwingUtilities.invokeAndWait(() -> n[0] = o.tree.getRowCount());
		return n[0];
	}

	static TreePath pathAtLine(FieldOutline o, int line){
		DefaultMutableTreeNode root = (DefaultMutableTreeNode)o.tree.getModel().getRoot();
		var e = root.preorderEnumeration();
		while(e.hasMoreElements()){
			DefaultMutableTreeNode t = (DefaultMutableTreeNode)e.nextElement();
			if(t.getUserObject() instanceof FieldOutlineData.Node n && n.line==line) return new TreePath(t.getPath());
		}
		return null;
	}

	static void key(javax.swing.JComponent c, String action) throws Exception {
		SwingUtilities.invokeAndWait(() -> c.getActionMap().get(action).actionPerformed(null));
		flushEDT();
	}

	/** Typing into an unlocked indented outline: Return, Tab, Shift-Tab, Delete and characters, as an outliner. */
	static void typing(OField f, FieldOutline o) throws Exception {
		java.lang.reflect.Field editorField = FieldOutline.class.getDeclaredField("editor");
		editorField.setAccessible(true);
		javax.swing.JTextField editor = (javax.swing.JTextField)editorField.get(o);
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		run("put \"A\" & return & tab & \"B\" & return & \"C\" into field \"Plan\"");
		flushEDT();
		run("set the selectedLine of field \"Plan\" to 3");
		flushEDT();
		key(o.tree, "hzIndent");
		same("A\n\tB\n\tC", f.getText(), "Tab: the node goes under the node above");
		key(o.tree, "hzIndent");
		same("A\n\tB\n\t\tC", f.getText(), "Tab again: under B");
		check(o.tree.isVisible(pathAtLine(o, 3)) && o.tree.isPathSelected(pathAtLine(o, 3)), "the moved node stays shown and selected");
		key(o.tree, "hzOutdent");
		key(o.tree, "hzOutdent");
		same("A\n\tB\nC", f.getText(), "Shift-Tab: back up");
		key(o.tree, "hzOutdent");
		same("A\n\tB\nC", f.getText(), "Shift-Tab on the top level does nothing");
		run("set the selectedLine of field \"Plan\" to 1");
		flushEDT();
		key(o.tree, "hzIndent");
		same("A\n\tB\nC", f.getText(), "Tab on the first node does nothing");

		//Return edits the selected node; Return in the editor keeps the label and goes on to a new node below
		run("set the selectedLine of field \"Plan\" to 2");
		flushEDT();
		key(o.tree, "hzEditNode");
		check(o.tree.isEditing() && editor.getText().equals("B"), "Return edits the selected node");
		SwingUtilities.invokeAndWait(() -> editor.setText("B2"));
		key(editor, "hzNextNode");
		same("A\n\tB2\nC", f.getText(), "Return keeps the label; the new node is not in the text yet");
		check(o.tree.isEditing() && editor.getText().isEmpty() && o.tree.getRowForPath(o.tree.getEditingPath())==2, "a new empty node under B2 being typed");
		SwingUtilities.invokeAndWait(() -> editor.setText("D"));
		key(editor, "hzIndent");
		same("A\n\tB2\n\t\tD\nC", f.getText(), "Tab while typing: the new node written and put under B2");
		check(o.tree.isEditing() && editor.getText().equals("D"), "and still typed into");
		key(editor, "hzNextNode");
		check(o.tree.isEditing() && editor.getText().isEmpty(), "Return: another new node");
		key(editor, "hzOutdent");
		check(o.tree.isEditing() && f.getText().equals("A\n\tB2\n\t\tD\nC"), "Shift-Tab on an empty new node only moves it: "+f.getText());
		key(editor, "hzNextNode");
		check(!o.tree.isEditing(), "Return on an empty new node ends typing");
		same("A\n\tB2\n\t\tD\nC", f.getText(), "and leaves no line");
		//Escape on a new node takes it away again
		run("set the selectedLine of field \"Plan\" to 4");
		flushEDT();
		key(o.tree, "hzEditNode");
		key(editor, "hzNextNode");
		check(o.tree.isEditing(), "a new node after C");
		SwingUtilities.invokeAndWait(o.tree::cancelEditing);
		flushEDT();
		check(!o.tree.isEditing() && o.tree.getRowCount()==4 && f.getText().equals("A\n\tB2\n\t\tD\nC"), "Escape: the new node is gone");

		//a character typed on a selected node replaces its label
		run("set the selectedLine of field \"Plan\" to 4");
		flushEDT();
		//(the tree is in no window, so the key goes straight to its key handling, not through the focus owner)
		java.awt.event.KeyEvent typedX = new java.awt.event.KeyEvent(o.tree, java.awt.event.KeyEvent.KEY_TYPED, 0, 0, java.awt.event.KeyEvent.VK_UNDEFINED, 'x');
		SwingUtilities.invokeAndWait(() -> check(o.typeIntoNode(typedX), "a typed character is taken"));
		check(o.tree.isEditing() && editor.getText().equals("x"), "typing replaces the label: "+editor.getText());
		SwingUtilities.invokeAndWait(() -> editor.replaceSelection("yz"));
		SwingUtilities.invokeAndWait(o.tree::stopEditing);
		flushEDT();
		same("A\n\tB2\n\t\tD\nxyz", f.getText(), "a click elsewhere keeps what was typed");

		//Delete removes the node; its children go under the node above
		run("set the selectedLine of field \"Plan\" to 2");
		flushEDT();
		key(o.tree, "hzDeleteNode");
		same("A\n\t\tD\nxyz", f.getText(), "Delete removes the line");
		expect("the selectedText of field \"Plan\"", "D");

		//an empty outline: Return starts its first node
		run("put empty into field \"Plan\"");
		flushEDT();
		key(o.tree, "hzEditNode");
		SwingUtilities.invokeAndWait(() -> editor.setText("First"));
		key(editor, "hzNextNode");
		SwingUtilities.invokeAndWait(() -> editor.setText("Second"));
		SwingUtilities.invokeAndWait(o.tree::stopEditing);
		flushEDT();
		same("First\nSecond", f.getText(), "typed into an empty outline");

		//locked or another tool: the keys do nothing
		f.enabled = true;
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(!o.tree.getActionMap().get("hzEditNode").isEnabled(), "locked: no typing");
		f.enabled = false;
		HZ.editMode = 1;
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(!o.tree.isFocusable() && !o.tree.getActionMap().get("hzDeleteNode").isEnabled(), "field tool: no typing");
		HZ.editMode = 0;
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(o.tree.isFocusable(), "browse tool: the outline takes the keyboard again");
		run("put \""+PLAN.replace("\n", "\" & return & \"").replace("\t", "\" & tab & \"")+"\" into field \"Plan\"");
		flushEDT();
	}

	static void view(OField f) throws Exception {
		f.setText(PLAN);
		f.selectedRows = new int[0];
		SwingUtilities.invokeAndWait(() -> OField.buildOField(f));
		check(f.scrollPane instanceof FieldOutline, "an outline field is built as a FieldOutline");
		FieldOutline o = (FieldOutline)f.scrollPane;
		check(o.getParent()==PCARD.pc.mainPane && f.fld.getParent()==null, "the outline is on the card, the text area is not");
		//outlineLevel 1: the top level open, one level shown below it (Trip, Day 1, Day 2, Notes)
		check(visibleRows(o)==4, "outlineLevel 1 opens the top level: "+visibleRows(o));
		run("set the outlineLevel of field \"Plan\" to 0");
		flushEDT();
		check(visibleRows(o)==2, "outlineLevel 0 closes everything");
		run("set the outlineLevel of field \"Plan\" to 9");
		flushEDT();
		check(visibleRows(o)==7, "a high outlineLevel opens everything");
		run("set the outlineLevel of field \"Plan\" to 1");
		flushEDT();

		//open a node by hand; a script changing the text keeps it open
		SwingUtilities.invokeAndWait(() -> o.tree.expandPath(pathAtLine(o, 2)));
		check(visibleRows(o)==6, "Day 1 opened");
		run("put return & \"More\" after field \"Plan\"");
		flushEDT();
		check(visibleRows(o)==7, "the open node stays open when the text changes: "+visibleRows(o));

		//selecting a node is the field's selection
		SwingUtilities.invokeAndWait(() -> o.tree.setSelectionPath(pathAtLine(o, 4)));
		expect("the selectedLine of field \"Plan\"", "line 4 of card field 1");
		expect("the selectedText of field \"Plan\"", "Kyoto");
		//and a script's selection is shown
		run("set the selectedLine of field \"Plan\" to 7");
		flushEDT();
		check(o.tree.isPathSelected(pathAtLine(o, 7)) && o.tree.isVisible(pathAtLine(o, 7)), "selectedLine shows (and opens to) the node");

		//editing a label rewrites its line
		f.enabled = false; //lockText off
		check(o.tree.isPathEditable(pathAtLine(o, 3)), "unlocked text: labels can be edited");
		SwingUtilities.invokeAndWait(() -> o.tree.getModel().valueForPathChanged(pathAtLine(o, 3), "Nara"));
		flushEDT();
		same("\t\tNara", FieldTableData.lines(f.getText())[2], "edited label in the text");
		f.enabled = true; //lockText
		check(!o.tree.isPathEditable(pathAtLine(o, 3)), "locked text: labels cannot be edited");
		f.enabled = false;
		typing(f, o);

		//JSON in the same field: read-only, selection by path
		run("put \""+JSON.replace("\"", "\" & quote & \"")+"\" into field \"Plan\"");
		flushEDT();
		check(o.data.json && visibleRows(o)==6, "JSON outline with the top level open: "+visibleRows(o));
		check(!o.tree.isPathEditable(o.tree.getPathForRow(0)), "JSON is read-only");
		run("set the selectedPath of field \"Plan\" to \"weather.days.1.name\"");
		flushEDT();
		TreePath selected = o.tree.getSelectionPath();
		check(selected!=null && ((FieldOutlineData.Node)((DefaultMutableTreeNode)selected.getLastPathComponent()).getUserObject()).path.equals("weather.days.1.name"),
			"selectedPath shows the node");
		SwingUtilities.invokeAndWait(() -> o.tree.setSelectionRow(0));
		expect("the selectedPath of field \"Plan\"", "city");
		expect("the selectedText of field \"Plan\"", "Tokyo");

		run("set the textSize of field \"Plan\" to 18");
		flushEDT();
		int scale = Math.max(1, (int)PCARD.scale());
		check(o.tree.getFont().getSize()==18*scale, "textSize reaches the outline");

		run("set the outlineStyle of field \"Plan\" to false");
		flushEDT();
		check(!(f.scrollPane instanceof FieldOutline) && f.fld!=null && f.fld.getParent()==PCARD.pc.mainPane && o.getParent()==null, "back to a plain field");
	}

	public static void main(String[] args) throws Exception {
		try{
			data();
			PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
			PCARD.pc.mainPane = new MyPanel(PCARD.pc);
			OStack stack = new OStack(PCARD.pc); HZ.setStack(stack);
			OCard card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
			Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
			OField f = field(card, 1, "Plan", PLAN);
			hyperTalk(f);
			xml(f, card);
			view(f);
			System.out.println("Field outline tests passed ("+checks+" checks).");
		}finally{ for(Window w : Window.getWindows()) w.dispose(); }
		System.exit(0);
	}
}
