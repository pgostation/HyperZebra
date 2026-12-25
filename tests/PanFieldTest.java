import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.TreeSet;
import javax.swing.SwingUtilities;

/**
 * Fields as the XCMDs_Pan stacks use them (QuickDraw Utilities' "Styled Text Fields", SendAEData's reply field):
 * - put into/before/after a chunk of a field, or before/after the field, keeps the style runs of the text it does not
 *   replace, and the new text takes the style of the character after it (the last character's at the end); put into the whole
 *   field drops the runs. Expected values measured in HyperCard 2.2 and J-2.3 (same results; probe group Pan Field Style).
 *   The text reaching the field's Swing component no longer goes through the typing listener (which dropped every run).
 * - word wrap at the last break before a word whose start is in an earlier style run ("gggg" with one big "g" broke "ggg|g").
 * - typing over text where a run starts inside the replaced characters keeps the style of the text after them.
 */
public class PanFieldTest {
	static int checks;
	static void check(boolean ok, String label){ checks++; if(!ok) throw new AssertionError(label); }
	static void same(Object expected, Object actual, String label){
		check(String.valueOf(expected).equals(String.valueOf(actual)), label+": expected <"+expected+"> got <"+actual+">");
	}
	static String script(String source) throws Exception {
		MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
		Method method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true); TTalk.stop = false;
		OCard card = PCARD.pc.stack.curCard;
		Result r = (Result)method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1);
		return r==null ? null : r.theResult;
	}
	static void run(String source) throws Exception { same("done", script(source+"\nreturn \"done\""), source); }
	static void flushEDT() throws Exception { SwingUtilities.invokeAndWait(() -> {}); SwingUtilities.invokeAndWait(() -> {}); }

	/** "char:style " for every character of field name, as the probe group logs it */
	static String styles(String name, String property) throws Exception {
		return script("put empty into r\nrepeat with i = 1 to the length of field \""+name+"\"\n"+
			"put char i of field \""+name+"\" & \":\" & the "+property+" of char i of field \""+name+"\" & \" \" after r\nend repeat\n"+
			"return r").replace("\n", "<CR>");
	}
	/** Runs the setup (with F for the field reference) and compares the styles with HyperCard's */
	static void hc(String name, String setup, String expected, String label) throws Exception {
		run(setup.replace("F", "field \""+name+"\""));
		same(expected, styles(name, "textStyle"), label+" ("+name+")");
	}

	static void putKeepsRuns(String name) throws Exception {
		String plain = "set the textStyle of F to plain\n";
		hc(name, "put \"AAA\" into F\n"+plain+"set the textStyle of char 1 of F to bold\nput \"BBB\" before F",
			"B:bold B:bold B:bold A:bold A:plain A:plain ", "before the field: the new text takes the first character's style");
		hc(name, "put \"AAA\" into F\n"+plain+"set the textStyle of char 2 of F to italic\nput \"BBB\" before F",
			"B:plain B:plain B:plain A:plain A:italic A:plain ", "before the field, plain first character");
		hc(name, "put \"AAA BBB CCC\" into F\n"+plain+"set the textStyle of word 2 of F to bold\nput \"xy\" into word 2 of F",
			"A:plain A:plain A:plain  :plain x:plain y:plain  :plain C:plain C:plain C:plain ", "into a bold word: the style of the space after it");
		hc(name, "put \"AAA BBB CCC\" into F\n"+plain+"set the textStyle of word 1 of F to bold\nput \"xy\" into word 2 of F",
			"A:bold A:bold A:bold  :plain x:plain y:plain  :plain C:plain C:plain C:plain ", "into word 2 keeps bold word 1");
		hc(name, "put \"L1\" & return & \"L2\" & return & \"L3\" into F\n"+plain+"set the textStyle of line 2 of F to bold\nput \"x\" after line 2 of F",
			"L:plain 1:plain <CR>:plain L:bold 2:bold x:plain <CR>:plain L:plain 3:plain ", "after a bold line");
		hc(name, "put \"L1\" & return & \"L2\" & return & \"L3\" into F\n"+plain+"set the textStyle of line 2 of F to bold\nput \"x\" before line 3 of F",
			"L:plain 1:plain <CR>:plain L:bold 2:bold <CR>:plain x:plain L:plain 3:plain ", "before the line after a bold line");
		hc(name, "put \"xyz\" into F\n"+plain+"set the textStyle of char 2 to 3 of F to bold\nput \"pqrs\" into F",
			"p:plain q:plain r:plain s:plain ", "into the whole field drops the runs");
		hc(name, "put \"xyz\" into F\n"+plain+"set the textStyle of char 1 of F to bold\nput \"xyzw\" into F",
			"x:plain y:plain z:plain w:plain ", "into the whole field drops the runs, also of the same first characters");
		hc(name, "put \"AAAbbb\" into F\n"+plain+"set the textStyle of char 4 to 6 of F to bold\nput \"x\" into char 3 to 4 of F",
			"A:plain A:plain x:bold b:bold b:bold ", "into a range across runs: the style after it, the bold text after stays bold");
		hc(name, "put \"AAAbbb\" into F\n"+plain+"set the textStyle of char 4 to 6 of F to bold\nput \"x\" before char 4 of F",
			"A:plain A:plain A:plain x:bold b:bold b:bold b:bold ", "before a bold character");
		hc(name, "put \"abc\" into F\n"+plain+"set the textStyle of char 1 to 2 of F to plain\nput empty into F\nput \"qq\" into F",
			"q:plain q:plain ", "emptied, then put into");
		hc(name, "put \"abc\" into F\n"+plain+"set the textStyle of char 3 of F to bold\nput \"Q\" into char 2 of F",
			"a:plain Q:bold c:bold ", "into a plain character before a bold one");
		hc(name, "put \"abc\" into F\n"+plain+"set the textStyle of char 2 of F to bold\nput \"QR\" into char 2 of F",
			"a:plain Q:plain R:plain c:plain ", "into a bold character before a plain one");
		hc(name, "put \"AAA\" into F\n"+plain+"set the textStyle of char 1 of F to bold\nput \"B\" after F",
			"A:bold A:plain A:plain B:plain ", "after the field: the last character's style");
		hc(name, "put \"Rep:\" & return into F\n"+plain+"set the textStyle of line 1 of F to bold\nput return & \"dd\" after F",
			"R:bold e:bold p:bold ::bold <CR>:plain <CR>:plain d:plain d:plain ", "SendAEData: the bold \"Reply Text:\" line stays bold");
		hc(name, "put \"AA\" & return & \"BB\" into F\n"+plain+"set the textStyle of line 1 of F to bold\nput \"C\" after F",
			"A:bold A:bold <CR>:plain B:plain B:plain C:plain ", "after the field, bold first line");
		hc(name, "put \"AAA\" into F\n"+plain+"set the textStyle of char 1 to 2 of F to bold\nput \"B\" into char 3 of F",
			"A:bold A:bold B:plain ", "into the last character");
		hc(name, "put \"AAAB\" into F\n"+plain+"set the textStyle of char 1 to 3 of F to bold\nset the textStyle of char 4 of F to italic\nput \"x\" after F",
			"A:bold A:bold A:bold B:italic x:italic ", "after the field takes the last character's style");
		//a value that repeats the characters around it lines up where put puts it: before = at the start
		hc(name, "put \"ab\" into F\n"+plain+"set the textStyle of char 1 of F to bold\nput \"a\" before F",
			"a:bold a:bold b:plain ", "before: a value repeating the first character");
		//other writers of the text (delete): the runs follow the text
		hc(name, "put \"abcd\" into F\n"+plain+"set the textStyle of char 3 of F to bold\ndelete char 1 of F",
			"b:plain c:bold d:plain ", "delete before a bold character moves its run");
		//repeated characters around the deleted text: the runs follow the characters delete chunk really took out
		hc(name, "put \"l1\" & return & \"l2\" & return & \"l3\" into F\n"+plain+"set the textStyle of line 3 of F to bold\ndelete line 2 of F",
			"l:plain 1:plain <CR>:plain l:bold 3:bold ", "delete line 2 keeps the whole bold line 3 bold");
		hc(name, "put \"l1\" & return & \"l2\" & return & \"l3\" into F\n"+plain+"set the textStyle of line 3 of F to bold\ndelete char 4 to 6 of F",
			"l:plain 1:plain <CR>:plain l:bold 3:bold ", "delete char 4 to 6 keeps the whole bold line 3 bold");
		//sizes: QuickDraw Utilities' demo copies 18-point initials, then puts a return after the field
		run("put \"abc\" into field \""+name+"\"\nset the textStyle of field \""+name+"\" to plain\nset the textSize of char 2 of field \""+name+"\" to 18\n"+
			"put \"Z\" after char 2 of field \""+name+"\"");
		same("a:12 b:18 Z:12 c:12 ", styles(name, "textSize"), "after an 18-point character: the size of the one after ("+name+")");
		run("put \"abc def\" into field \""+name+"\"\nset the textStyle of field \""+name+"\" to plain\nset the textStyle of char 1 to 3 of field \""+name+"\" to bold\n"+
			"set the textSize of char 5 of field \""+name+"\" to 18\nput return after field \""+name+"\"");
		same("bold|18", script("return the textStyle of char 1 to 3 of field \""+name+"\" & \"|\" & the textSize of char 5 of field \""+name+"\""),
			"QuickDraw Utilities: put return after a styled field keeps its runs ("+name+")");
		run("set the textStyle of field \""+name+"\" to plain\nput empty into field \""+name+"\"");
	}

	static OField field(OCard card, int id, String name, int width){
		OField f = new OField(card, id);
		f.name = name;
		f.left = 10; f.top = 20 + 130*(id-1); f.width = width; f.height = 120;
		f.textSize = 12;
		f.setText("");
		card.partsList.add(f);
		card.fldList.add(f);
		return f;
	}

	/** The field's component shows the model's text after scripts change it (the listener is muted, not the update). */
	static void componentFollows(OField f) throws Exception {
		run("put \"one\" & return & \"two\" into field \""+f.name+"\"\nset the textStyle of line 1 of field \""+f.name+"\" to bold\n"+
			"put \" more\" after field \""+f.name+"\"");
		flushEDT();
		String[] shown = new String[1];
		SwingUtilities.invokeAndWait(() -> shown[0] = f.fld.getText());
		same(f.getText(), shown[0], "the component has the script's text");
		same("one\ntwo more", f.getText(), "the model keeps it (not emptied by the component's update)");
		check(f.styleList!=null && !f.styleList.isEmpty(), "the runs survive the component's update");
		run("set the textStyle of field \""+f.name+"\" to plain\nput empty into field \""+f.name+"\"");
	}

	/** Typing: a run that began inside the replaced characters still styles the text after them. */
	static void typing(OStack stack, OCard card) {
		OField f = new OField(card, 9);
		f.textFont = "Dialog"; f.textSize = 12;
		f.setTextInternal("AAAbbb");
		f.applyTextStyle(3, 6, "Dialog", 12, 1);
		f.preserveStylesForTextChange("AAxbb"); //"Ab" typed over with "x"
		f.setTextInternal("AAxbb");
		same(0, f.textStyleAt(2).style, "typed text takes the style before it");
		same(1, f.textStyleAt(3).style, "the bold text after the typed text stays bold");
		same(1, f.textStyleAt(4).style, "to its end");
		//typing at the very start takes the first character's style (TextEdit)
		f.preserveStylesForTextChange("zAAxbb");
		f.setTextInternal("zAAxbb");
		same(0, f.textStyleAt(0).style, "typed at the start of plain text: plain");
		same(1, f.textStyleAt(4).style, "the runs after move with the text");
		//typed over a selection: the selection's first character's style, not the one before it (TextEdit; HyperCard RTF's
		//italic "Times" selected and typed over came out plain): "zAAxbb", "bb" (bold) replaced by "y"
		f.preserveStylesForTextChange("zAAxyb");
		f.setTextInternal("zAAxyb");
		same(0, f.textStyleAt(3).style, "the plain x before it stays plain");
		same(1, f.textStyleAt(4).style, "typed over bold text: bold");
		//Swing's replaceSelection: the selection goes first, then the typed text comes at that place (TextEdit's null scrap)
		f.preserveStylesForTextChange("zAAxb");
		f.setTextInternal("zAAxb");
		f.preserveStylesForTextChange("zAAxwb");
		f.setTextInternal("zAAxwb");
		same(1, f.textStyleAt(4).style, "deleted, then typed at the same place: the deleted text's style");
		same(0, f.textStyleAt(3).style, "the x before it still plain");
	}

	static void textChange() {
		same("[1, 1, 1]", Arrays.toString(OField.textChange("ab", "aab", false)), "after: the latest place");
		same("[0, 0, 1]", Arrays.toString(OField.textChange("ab", "aab", true)), "before: the earliest place");
		same("[3, 3, 3]", Arrays.toString(OField.textChange("AAA", "AAABBB", false)), "appended");
		same("[0, 3, 4]", Arrays.toString(OField.textChange("xyz", "pqrs", false)), "all replaced");
	}

	/** One big "g" in "gggg": the whole word wraps, not just the characters after the big one. */
	static void wrap(OCard card, String family) throws Exception {
		OField f = field(card, 3, "W", 400);
		f.textFont = family;
		Font small = OObject.stackFont(family, 0, 12), big = OObject.stackFont(family, 0, 24);
		java.awt.Graphics2D g = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_RGB).createGraphics();
		FontMetrics fs = g.getFontMetrics(small), fb = g.getFontMetrics(big);
		g.dispose();
		//the line holds "aaaa bbbb g" and the big g, not one more small g: the overflow is in the run after the big g
		int room = fs.stringWidth("aaaa bbbb g")+fb.stringWidth("g")+fs.stringWidth("g")/2;
		f.width = room+7; //a field line wraps when it is wider than the field less 7
		SwingUtilities.invokeAndWait(() -> OField.buildOField(f));
		run("put \"aaaa bbbb gggg\" into field \"W\"\nset the textStyle of field \"W\" to plain\nset the textSize of char 12 of field \"W\" to 24");
		flushEDT();
		SwingUtilities.invokeAndWait(() -> { f.fld.setSize(f.width, f.height); f.fld.refreshHitBoxes(); });
		//{index, x, row top, width, height}: a big run's row top is higher on the same line, its baseline the same
		int[][] at = new int[14][];
		for(int[] box : f.fld.hitBoxes) if(box[0]>=0 && box[0]<at.length) at[box[0]] = box;
		for(int i=0; i<at.length; i++) check(at[i]!=null, "character "+i+" laid out");
		check(at[10][1]==at[0][1], "the word wraps from its first g (at the left like line 1's a): x "+at[10][1]+" vs "+at[0][1]);
		check(at[10][2]>at[5][2] && at[11][2]>at[5][2], "the first and the big g are below line 1");
		check(at[11][1]>at[10][1] && at[13][1]>at[12][1] && at[12][1]>at[11][1], "the four g side by side");
		same(at[10][2], at[13][2], "the last g on the first g's row");
	}

	/** The Font and Style menus (FieldTextMenus) restyle the selection run by run, and a run may have its own text colour,
	 *  kept in the stack's style table (.hzb styleentry color) and drawn; a click in a field drawn by the own drawing while it
	 *  is edited (a styled one) puts the caret at the character as drawn. */
	static void menuStylesAndColour(OStack stack, OCard card, String family) throws Exception {
		OField f = field(card, 4, "M", 300);
		f.textFont = family;
		SwingUtilities.invokeAndWait(() -> OField.buildOField(f));
		run("put \"AAbb\" into field \"M\"\nset the textStyle of field \"M\" to plain\nset the textStyle of char 3 to 4 of field \"M\" to bold");
		flushEDT();
		f.restyleText(0, 4, spec -> spec.style |= 2);
		same(2, f.textStyleAt(0).style, "italic added to the plain characters");
		same(3, f.textStyleAt(3).style, "the bold ones stay bold");
		f.restyleText(1, 3, spec -> spec.color = 0xFF0000);
		same(-1, f.textStyleAt(0).color, "before the coloured characters: the field's colour");
		same(0xFF0000, f.textStyleAt(1).color, "the coloured characters");
		same(3, f.textStyleAt(2).style, "colour keeps the style");
		same(-1, f.textStyleAt(3).color, "after them: the field's colour");
		run("set the textSize of char 1 to 4 of field \"M\" to 18");
		same(0xFF0000, f.textStyleAt(2).color, "a script's textSize keeps the run's colour");
		same("bold,italic", script("return the textStyle of char 3 of field \"M\""), "and its style");
		//drawn in the run's colour
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(300, 100, java.awt.image.BufferedImage.TYPE_INT_RGB);
		SwingUtilities.invokeAndWait(() -> {
			f.fld.setSize(f.width, f.height);
			java.awt.Graphics2D g = img.createGraphics();
			g.setClip(0, 0, 300, 100);
			f.fld.paintComponent(g);
			g.dispose();
		});
		int[] box = null;
		for(int[] b : f.fld.hitBoxes) if(b[0]==1) box = b;
		check(box!=null, "character 2 laid out");
		boolean red = false;
		for(int x=box[1]; x<box[1]+box[3]; x++) for(int y=box[2]; y<box[2]+box[4]; y++){
			int rgb = img.getRGB(x, y);
			if(((rgb>>16)&255)>160 && ((rgb>>8)&255)<90 && (rgb&255)<90) red = true;
		}
		check(red, "character 2 is drawn red");
		//caret places by the drawn characters
		int[] b3 = null;
		for(int[] b : f.fld.hitBoxes) if(b[0]==2) b3 = b;
		same(2, f.fld.ownCaretIndexAt(b3[1]+1, b3[2]+b3[4]/2), "left half of character 3: before it");
		same(3, f.fld.ownCaretIndexAt(b3[1]+b3[3]-1, b3[2]+b3[4]/2), "right half: after it");
		same(4, f.fld.ownCaretIndexAt(290, b3[2]+b3[4]/2), "past the line's end: the end");
		//the stack's style table keeps the colour
		java.io.StringWriter out = new java.io.StringWriter();
		XmlOut w = StaxXml.out(out);
		w.writeStartDocument("utf-8", "1.0"); w.writeStartElement("x"); stack.writeStyleXML(w); w.writeEndElement(); w.writeEndDocument(); w.close();
		check(out.toString().contains("<color>#FF0000</color>"), "the style entry is written with its colour");
		XmlIn r = StaxXml.in(new java.io.StringReader(
			"<styleentry><id>900</id><textStyle>bold</textStyle><color>#00FF00</color></styleentry>"));
		r.next();
		int before = stack.styleList.size();
		stack.readStyleXML(r);
		same(before+1, stack.styleList.size(), "one entry read");
		OStack.styleClass read = stack.styleList.get(stack.styleList.size()-1);
		same(900, read.id, "its id");
		same(0x00FF00, read.color, "its colour");
		same(1, read.style, "its style");
		stack.styleList.remove(read);
	}

	public static void main(String[] args) throws Exception {
		try{
			PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
			PCARD.pc.mainPane = new MyPanel(PCARD.pc);
			OStack stack = new OStack(PCARD.pc); HZ.setStack(stack);
			OCard card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
			Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
			textChange();
			typing(stack, card);
			OField shown = field(card, 1, "S", 300);
			OField model = field(card, 2, "T", 300);
			for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()){
				if(Font.decode(family).getFontName().equals(family)){ shown.textFont = model.textFont = family; break; }
			}
			SwingUtilities.invokeAndWait(() -> OField.buildOField(shown)); //a field on the card: its component and typing listener
			check(shown.fld!=null, "the field has its component");
			putKeepsRuns("S");
			putKeepsRuns("T"); //a field without a component (another card's): the same runs
			componentFollows(shown);
			wrap(card, shown.textFont);
			menuStylesAndColour(stack, card, shown.textFont);
			System.out.println("Pan field tests passed ("+checks+" checks).");
		}finally{ for(Window w : Window.getWindows()) w.dispose(); }
		System.exit(0);
	}
}
