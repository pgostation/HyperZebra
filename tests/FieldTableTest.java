import java.awt.Font;
import java.awt.GraphicsEnvironment;
import java.awt.Window;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.TreeSet;
import javax.swing.SwingUtilities;

/**
 * Table fields (tableStyle): the tab-delimited text as rows and cells (FieldTableData), the HyperTalk properties (tableStyle,
 * columnWidths, columnNames, sortable, gridLines, selectedLine/selectedLines/selectedColumn), chunk access to the same cells,
 * saving in the .hzb XML, and the table view itself (rows from the text, header names, column widths, sorting and cell editing
 * writing the text back, the text changing from a script redrawing the table, row selection kept in the field).
 */
public class FieldTableTest {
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

	static final String FRUIT = "Apple\t100\tTokyo\nOrange\t200\tOsaka\nBanana\t150\tKobe";

	static void columns(){
		same("a\t\tb\nc\n", FieldTableData.insertColumn("a\tb\nc\n", 2, 2), "a column in between; a short row stays as it is");
		same("\ta\tb", FieldTableData.insertColumn("a\tb", 1, 2), "a first column");
		same("a\tb\t", FieldTableData.insertColumn("a\tb", 3, 2), "a last column");
		same("\t\t", FieldTableData.insertColumn("", 2, 2), "no rows: an empty row of the columns");
		same("a\nc\n", FieldTableData.deleteColumn("a\tb\nc\n", 2), "a column out; a short row stays");
		same("A\t\tB", FieldTableData.insertName("A\tB", 2), "names keep their separator");
		same("A,B", FieldTableData.insertName("A,B", 3), "no name added past the names");
		same("", FieldTableData.insertName("", 1), "no names stay none");
		same("B", FieldTableData.deleteName("A,B", 1), "a name out");
		same("", FieldTableData.deleteName("A", 1), "the only name out");
		same("120,,80", FieldTableData.insertWidth("120,80", 2), "a shared width put in");
		same("80", FieldTableData.deleteWidth("120,80", 1), "a width out");
	}

	static void data(){
		columns();
		List<String[]> rows = FieldTableData.parseRows(FRUIT+"\n");
		check(rows.size()==3 && rows.get(1)[2].equals("Osaka"), "rows and cells from the text (a final return adds no row)");
		check(FieldTableData.parseRows("").isEmpty(), "empty text has no rows");
		check(FieldTableData.columnCount(FieldTableData.parseRows("a\nb\tc\td")) == 3, "widest line gives the columns");
		same("Apple\t100\tTokyo\nOrange\tX\tOsaka\nBanana\t150\tKobe", FieldTableData.setCell(FRUIT, 2, 2, "X"), "set a cell");
		same("a\n\n\t\tz", FieldTableData.setCell("a", 3, 3, "z"), "setting past the end adds lines and tabs");
		same("a b c\n", FieldTableData.setCell("x\n", 1, 1, "a\tb\nc"), "tabs and returns typed into a cell become spaces");
		int[] byNumber = FieldTableData.sortOrder(FieldTableData.parseRows(FRUIT), 1, true);
		same("Apple\t100\tTokyo\nBanana\t150\tKobe\nOrange\t200\tOsaka", FieldTableData.reorder(FRUIT, byNumber), "numeric sort");
		int[] byName = FieldTableData.sortOrder(FieldTableData.parseRows(FRUIT), 0, false);
		same("Orange\t200\tOsaka\nBanana\t150\tKobe\nApple\t100\tTokyo", FieldTableData.reorder(FRUIT, byName), "text sort descending");
		int[] numbers = FieldTableData.sortOrder(FieldTableData.parseRows("x\t9\ny\t10\nz\t\nw\t-1"), 1, true);
		same("w\t-1\nx\t9\ny\t10\nz\t\n", FieldTableData.reorder("x\t9\ny\t10\nz\t\nw\t-1\n", numbers), "numbers not as text, empty last, final return kept");
		int[] stable = FieldTableData.sortOrder(FieldTableData.parseRows("b\t1\na\t1\nc\t0"), 1, true);
		check(stable[0]==2 && stable[1]==0 && stable[2]==1, "equal rows keep their order");
		check(FieldTableData.parseNames("Name,Score,City").length==3, "names by comma");
		check(FieldTableData.parseNames("A, B\tC").length==2, "names by tab when there is one");
		int[] widths = FieldTableData.parseWidths("120,,200");
		check(widths.length==3 && widths[0]==120 && widths[1]==0 && widths[2]==200, "widths with a gap");
	}

	static OField field(OCard card, int id, String name, String text){
		OField f = new OField(card, id);
		f.name = name;
		f.left = 10; f.top = 20; f.width = 400; f.height = 120;
		f.setText(text);
		card.partsList.add(f);
		card.fldList.add(f);
		return f;
	}

	static void hyperTalk(OField f) throws Exception {
		String ref = "field \"People\"";
		run("set the itemDelimiter to tab");
		expect("item 3 of line 2 of "+ref, "Osaka");
		expect("line 2 of "+ref, "Orange\t200\tOsaka");
		//an existing row: past the last line HyperCard puts the value as the whole new line (HC J-2.3 probe I PutNestedPadding)
		run("set the itemDelimiter to tab\nput \"John\" into item 2 of line 3 of "+ref);
		same("John", FieldTableData.parseRows(f.getText()).get(2)[1], "put into item of line reaches the cell");
		f.setText(FRUIT);

		expect("the tableStyle of "+ref, "false");
		run("set the tableStyle of "+ref+" to true");
		check(f.tableStyle, "tableStyle set");
		run("set the columnWidths of "+ref+" to \"120,80,200\"");
		expect("the columnWidths of "+ref, "120,80,200");
		run("set the columnWidths of "+ref+" to \"120, ,80.4\"");
		expect("the columnWidths of "+ref, "120,,80");
		boolean refused = false;
		try{ FieldTableData.normalizeWidths("wide"); }catch(xTalkException e){ refused = true; }
		check(refused, "columnWidths that are not numbers are refused");
		run("set the columnWidths of "+ref+" to \"120,80,200\"");
		run("set the columnNames of "+ref+" to \"Fruit,Price,City\"");
		expect("the columnNames of "+ref, "Fruit,Price,City");
		expect("the sortable of "+ref, "true");
		run("set the sortable of "+ref+" to false");
		expect("the sortable of "+ref, "false");
		run("set the gridLines of "+ref+" to false");
		expect("the gridLines of "+ref, "false");
		run("set the sortable of "+ref+" to true\nset the gridLines of "+ref+" to true");

		expect("the selectedLine of "+ref, "");
		run("set the selectedLine of "+ref+" to 2");
		expect("the selectedLine of "+ref, "line 2 of card field 1");
		expect("the selectedText of "+ref, "Orange\t200\tOsaka");
		run("set the selectedLines of "+ref+" to \"1 to 2\"");
		expect("the selectedLine of "+ref, "line 1 to 2 of card field 1");
		expect("the selectedLines of "+ref, "1,2");
		expect("the selectedText of "+ref, "Apple\t100\tTokyo\nOrange\t200\tOsaka");
		run("set the selectedLines of "+ref+" to \"1,3,9\"");
		expect("the selectedLines of "+ref, "1,3");
		expect("the selectedLine of "+ref, "line 1 of card field 1");
		run("set the selectedColumn of "+ref+" to 2");
		expect("the selectedColumn of "+ref, "2");
		run("select line 3 of "+ref);
		expect("the selectedLine of "+ref, "line 3 of card field 1");
		expect("the selectedLines of "+ref, "3");
		run("set the selectedLine of "+ref+" to empty");
		expect("the selectedLine of "+ref, "");
		expect("the selectedColumn of "+ref, "");
	}

	static void xml(OField f, OCard card) throws Exception {
		StringWriter out = new StringWriter();
		var writer = StaxXml.out(out);
		f.writeXML(writer);
		writer.close();
		OField loaded = new OField(card, f.id);
		XmlIn reader = StaxXml.in(new StringReader(out.toString()));
		reader.nextTag();
		loaded.readXML(reader);
		check(loaded.tableStyle && loaded.sortable && loaded.gridLines, "table flags saved");
		same("120,80,200", loaded.columnWidths, "columnWidths saved");
		same("Fruit,Price,City", loaded.columnNames, "columnNames saved");
		loaded.sortable = false;
		loaded.columnNames = "A\tB";
		out = new StringWriter();
		writer = StaxXml.out(out);
		loaded.writeXML(writer);
		writer.close();
		OField again = new OField(card, f.id);
		reader = StaxXml.in(new StringReader(out.toString()));
		reader.nextTag();
		again.readXML(reader);
		check(!again.sortable, "sortable false saved");
		same("A\tB", again.columnNames, "tab-separated names survive the XML");
		OField plain = new OField(card, 99);
		out = new StringWriter();
		writer = StaxXml.out(out);
		plain.writeXML(writer);
		writer.close();
		check(!out.toString().contains("tableStyle"), "a field that is not a table saves as before");
	}

	static void view(OField f) throws Exception {
		for(String family : GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames()){
			if(Font.decode(family).getFontName().equals(family)){ f.textFont = family; break; }
		}
		f.setText(FRUIT);
		f.selectedRows = new int[0];
		SwingUtilities.invokeAndWait(() -> OField.buildOField(f));
		check(f.scrollPane instanceof FieldTable, "a table field is built as a FieldTable");
		FieldTable t = (FieldTable)f.scrollPane;
		check(t.getParent()==PCARD.pc.mainPane && f.fld.getParent()==null, "the table is on the card, the text area is not");
		int scale = Math.max(1, (int)PCARD.scale());
		check(t.table.getRowCount()==3 && t.table.getColumnCount()==3, "3 rows, 3 columns");
		same("Price", t.table.getColumnName(1), "header from columnNames");
		check(t.table.getColumnModel().getColumn(0).getWidth()==120*scale, "column width from columnWidths");
		same("Kobe", (String)t.table.getValueAt(2, 2), "cell from the text");

		//the text changing from a script redraws the table
		run("set the itemDelimiter to tab\nput \"Nagoya\" into item 3 of line 3 of field \"People\"\nput return & \"Cherry\t50\tSapporo\" after field \"People\"");
		flushEDT();
		check(t.table.getRowCount()==4, "a line added by a script is a new row");
		same("Nagoya", (String)t.table.getValueAt(2, 2), "a cell put by a script");

		//selecting rows in the table is the field's selection
		SwingUtilities.invokeAndWait(() -> { t.table.getColumnModel().getSelectionModel().setSelectionInterval(1, 1); t.table.setRowSelectionInterval(1, 1); });
		expect("the selectedLine of field \"People\"", "line 2 of card field 1");
		expect("the selectedColumn of field \"People\"", "2");
		expect("the selectedText of field \"People\"", "Orange\t200\tOsaka");
		//single selection unless multipleLines
		run("set the multipleLines of field \"People\" to true");
		flushEDT();
		SwingUtilities.invokeAndWait(() -> t.table.addRowSelectionInterval(3, 3));
		expect("the selectedLines of field \"People\"", "2,4");

		//sorting rewrites the text; the selected rows move with their data
		SwingUtilities.invokeAndWait(() -> t.sortBy(1));
		flushEDT();
		same("Cherry\t50\tSapporo\nApple\t100\tTokyo\nBanana\t150\tNagoya\nOrange\t200\tOsaka", f.getText(), "sorted by price");
		expect("the selectedLines of field \"People\"", "1,4");
		same("Cherry", (String)t.table.getValueAt(0, 0), "table shows the sorted text");
		check(t.table.isRowSelected(0) && t.table.isRowSelected(3) && !t.table.isRowSelected(1), "selection shown after sorting");
		SwingUtilities.invokeAndWait(() -> t.sortBy(1));
		flushEDT();
		check(f.getText().startsWith("Orange\t200"), "sorting the same column again reverses it");

		//editing a cell writes the item back
		SwingUtilities.invokeAndWait(() -> t.table.setValueAt("Kyoto", 0, 2));
		flushEDT();
		same("Kyoto", FieldTableData.parseRows(f.getText()).get(0)[2], "edited cell in the text");
		f.enabled = true; //lockText
		check(!t.table.isCellEditable(0, 0), "locked text: cells cannot be edited");
		f.enabled = false;
		check(t.table.isCellEditable(0, 0), "unlocked text: cells can be edited");

		//unlocked: an empty row under the last line takes a new line; the tool or lockText changing shows or hides it
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		int lines = FieldTableData.parseRows(f.getText()).size();
		check(t.table.getRowCount()==lines+1 && t.table.isFocusable(), "unlocked: an empty row for a new line");
		same("", (String)t.table.getValueAt(lines, 0), "the new row is empty");
		SwingUtilities.invokeAndWait(() -> t.table.setValueAt("Fukuoka", lines, 1));
		flushEDT();
		same("\tFukuoka", FieldTableData.lines(f.getText())[lines], "typed into the empty row: a new line");
		check(t.table.getRowCount()==lines+2 && "Fukuoka".equals(t.table.getValueAt(lines, 1)), "and a new empty row under it");
		SwingUtilities.invokeAndWait(() -> t.table.setRowSelectionInterval(lines+1, lines+1));
		expect("the selectedLines of field \"People\"", "");
		HZ.editMode = 1; //the field tool (Field Info): the table is rebuilt there
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(t.table.getRowCount()==lines+1 && !t.table.isFocusable() && !t.table.isCellEditable(0, 0), "field tool: no typing, no empty row");
		HZ.editMode = 0;
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(t.table.isFocusable() && t.table.isCellEditable(0, 0) && t.table.getRowCount()==lines+2, "back to the browse tool: typing again");
		f.enabled = true;
		SwingUtilities.invokeAndWait(f::updateTextEditable);
		check(t.table.getRowCount()==lines+1 && t.table.isFocusable(), "locked: no empty row, rows still selectable");
		f.enabled = false;

		//columns put in and taken out: the cells, names and widths move together
		String keep = f.getText(), keepNames = f.columnNames, keepWidths = f.columnWidths;
		run("put \"a\" & tab & \"b\" & return & \"c\" into field \"People\"");
		run("set the columnNames of field \"People\" to \"X,Y\"");
		run("set the columnWidths of field \"People\" to \"100,60\"");
		flushEDT();
		check(t.table.getColumnCount()==2, "two columns");
		SwingUtilities.invokeAndWait(() -> t.insertColumn(2));
		flushEDT();
		same("a\t\tb\nc", f.getText(), "a column put in between");
		same("X,,Y", f.columnNames, "an empty name for it");
		same("100,,60", f.columnWidths, "and a shared width");
		check(t.table.getColumnCount()==3 && t.table.getColumnName(1).equals("2") && t.table.getColumnName(2).equals("Y"), "the new column shows its number");
		SwingUtilities.invokeAndWait(() -> t.table.setValueAt("n", 1, 1));
		flushEDT();
		same("a\t\tb\nc\tn", f.getText(), "typed into the new column");
		SwingUtilities.invokeAndWait(() -> t.deleteColumn(1));
		flushEDT();
		same("\tb\nn", f.getText(), "the first column taken out");
		same(",Y", f.columnNames, "its name too");
		same(",60", f.columnWidths, "and its width");
		SwingUtilities.invokeAndWait(() -> t.insertColumn(3));
		flushEDT();
		check(t.table.getColumnCount()==3, "a column added at the end");
		SwingUtilities.invokeAndWait(() -> { t.deleteColumn(3); t.deleteColumn(2); });
		flushEDT();
		check(t.table.getColumnCount()==1, "down to one column");
		SwingUtilities.invokeAndWait(() -> t.deleteColumn(1));
		check(t.table.getColumnCount()==1, "the last column stays");
		f.enabled = true;
		check(!t.showColumnMenu(t.table, 0, 0, 0), "locked: no column menu");
		f.enabled = false;
		run("put empty into field \"People\"");
		run("set the columnNames of field \"People\" to empty");
		flushEDT();
		SwingUtilities.invokeAndWait(() -> t.insertColumn(2));
		flushEDT();
		check(t.table.getColumnCount()==2 && f.getText().equals("\t"), "an empty table gets its second column (as an empty row)");
		f.setText(keep); f.columnNames = keepNames; f.columnWidths = keepWidths;
		f.refreshTable();
		flushEDT();

		//properties set by a script reach the view
		run("set the columnNames of field \"People\" to \"A,B,C,D\"");
		flushEDT();
		check(t.table.getColumnCount()==4 && t.table.getColumnName(3).equals("D"), "more names than items adds a column");
		run("set the textSize of field \"People\" to 18");
		flushEDT();
		check(t.table.getFont().equals(OObject.stackFont(f.textFont, f.textStyle&3, 18*scale)), "textSize reaches the table: "+t.table.getFont());

		//the style chooses a table (Field Info's Style menu does the same)
		expect("the style of field \"People\"", "table");
		run("set the style of field \"People\" to outline");
		flushEDT();
		expect("the style of field \"People\"", "outline");
		expect("the tableStyle of field \"People\"", "false");
		run("set the style of field \"People\" to table");
		flushEDT();
		check(f.scrollPane instanceof FieldTable && f.style==5, "style table: a table with the scrolling field's frame");

		//turning tableStyle off rebuilds the field as text
		run("set the tableStyle of field \"People\" to false");
		flushEDT();
		check(!(f.scrollPane instanceof FieldTable) && f.fld!=null && f.getComponent().getParent()==PCARD.pc.mainPane && t.getParent()==null, "back to a plain field");
		//LiveCode's textColor of a field is its text colour (the foregroundColor); it colours the shown text without reloading the card
		run("set the textColor of field \"People\" to \"#C8323C\"");
		flushEDT();
		check(f.color.equals(new java.awt.Color(200,50,60)) && f.fld.getForeground().equals(f.color), "textColor of a field: "+f.color);
		run("set the textColor of field \"People\" to \"blue\"\nset the foregroundColor of field \"People\" to 10,20,30");
		flushEDT();
		check(f.color.equals(new java.awt.Color(10,20,30)) && f.fld.getForeground().equals(f.color), "foregroundColor after it: "+f.color);
		run("set the tableStyle of field \"People\" to true");
		flushEDT();
		check(f.scrollPane instanceof FieldTable && f.scrollPane.getParent()==PCARD.pc.mainPane, "and a table again");
	}

	public static void main(String[] args) throws Exception {
		try{
			data();
			PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
			PCARD.pc.mainPane = new MyPanel(PCARD.pc);
			OStack stack = new OStack(PCARD.pc); HZ.setStack(stack);
			OCard card = AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
			Method init = TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk = new TTalk(); init.invoke(TTalk.talk);
			OField f = field(card, 1, "People", FRUIT);
			hyperTalk(f);
			xml(f, card);
			view(f);
			//the messages the table sends go through without a handler
			run("send \"sortTable 1,ascending\" to field \"People\"\nsend \"closeField\" to field \"People\"");
			run("set the script of field \"People\" to \"on sortTable col, dir\" & return & \"global sorted\" & return & \"put col && dir into sorted\" & return & \"end sortTable\"");
			run("send \"sortTable 2,descending\" to field \"People\"");
			same("2 descending", script("global sorted\nreturn sorted"), "sortTable handler gets the column and direction");
			System.out.println("Field table tests passed ("+checks+" checks).");
		}finally{ for(Window w : Window.getWindows()) w.dispose(); }
		System.exit(0);
	}
}
