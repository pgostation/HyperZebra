import java.util.ArrayList;

/**
 * Table chunks (LibreXTalk's TBL-6 to TBL-8, OpenXTalk's columnDelimiter and rowDelimiter): a table is text whose rows are
 * its lines and whose cells are cut by the columnDelimiter (a tab, as a table field's text is).
 * <ul>
 * <li>{@code row} is {@code line} (MediaTalk's word; TalkWords turns it into line where it starts a chunk);</li>
 * <li>{@code cell n of t} is a piece between columnDelimiters, as an item is between itemDelimiters (TTalk runs the item
 *     code with this delimiter); {@code cell a,b of t} is cell a of row b, column then row as OpenXTalk names cells
 *     (TalkWords writes it as cell a of line b);</li>
 * <li>{@code column n of t} is cell n of every row, one a line; the columns of a table are as many as its widest row's
 *     cells. Reading, putting and deleting a column go row by row (here).</li>
 * </ul>
 * The rowDelimiter is OpenXTalk's: only split and combine by row or column use it (rows are lines).
 * Both delimiters go back to a tab and a return when the handlers end (as the itemDelimiter does), and belong to the
 * handler in a stack that came from OpenXTalk.
 */
final class TalkTable {
	private TalkTable(){}

	static final String DEFAULT_COLUMN_DELIMITER = "\t", DEFAULT_ROW_DELIMITER = "\n";
	static String columnDelimiter = DEFAULT_COLUMN_DELIMITER;
	static String rowDelimiter = DEFAULT_ROW_DELIMITER;

	/** The columnDelimiter as the chunks use it: a tab when it was set to empty */
	static String col(){ return columnDelimiter==null || columnDelimiter.isEmpty() ? DEFAULT_COLUMN_DELIMITER : columnDelimiter; }
	/** The rowDelimiter as split and combine use it: a return when it was set to empty */
	static String row(){ return rowDelimiter==null || rowDelimiter.isEmpty() ? DEFAULT_ROW_DELIMITER : rowDelimiter; }

	/** Back to a tab and a return (when every handler has ended) */
	static void reset(){
		columnDelimiter = DEFAULT_COLUMN_DELIMITER;
		rowDelimiter = DEFAULT_ROW_DELIMITER;
	}

	/** The rows of a text (its line breaks already returns): a return at the very end ends the last row; empty text has none */
	static ArrayList<String> rows(String text){
		ArrayList<String> out = new ArrayList<String>();
		if(text.isEmpty()) return out;
		int at = 0;
		while(true){
			int found = text.indexOf('\n', at);
			if(found<0){ out.add(text.substring(at)); break; }
			out.add(text.substring(at, found));
			at = found+1;
			if(at==text.length()) break;
		}
		return out;
	}

	/** [from, to) of each cell of a row; a delimiter at the very end makes no cell after it, as an item's does; "" has none */
	private static ArrayList<int[]> cellRanges(String row, String d){
		ArrayList<int[]> out = new ArrayList<int[]>();
		if(row.isEmpty()) return out;
		int at = 0;
		while(true){
			int found = row.indexOf(d, at);
			if(found<0){ out.add(new int[]{at, row.length()}); break; }
			out.add(new int[]{at, found});
			at = found+d.length();
			if(at==row.length()) break;
		}
		return out;
	}

	/** How many columns: the cells of the widest row */
	static int columnCount(String text){
		String d = col();
		int most = 0;
		for(String r : rows(text)) most = Math.max(most, cellRanges(r, d).size());
		return most;
	}

	/** Cells from to to of a row, with the delimiters between them (empty when the row has fewer) */
	private static String cells(String row, int from, int to, String d){
		ArrayList<int[]> c = cellRanges(row, d);
		if(from>c.size()) return "";
		return row.substring(c.get(from-1)[0], c.get(Math.min(to, c.size())-1)[1]);
	}

	/** column from [to to] of text: those cells of every row, a row a line (a row without them gives an empty line) */
	static String column(String text, int from, int to){
		if(to<from) to = from;
		String d = col();
		StringBuilder out = new StringBuilder();
		ArrayList<String> rows = rows(text);
		for(int i=0; i<rows.size(); i++){
			if(i>0) out.append('\n');
			out.append(cells(rows.get(i), from, to, d));
		}
		return out.toString();
	}

	/** Each column of the text, for repeat for each column */
	static ArrayList<String> columns(String text){
		ArrayList<String> out = new ArrayList<String>();
		int n = columnCount(text);
		for(int c=1; c<=n; c++) out.add(column(text, c, c));
		return out;
	}

	static final int INTO = 0, BEFORE = 1, AFTER = 2;

	/** A row with value put into (or before / after) its cells from to to: short rows get delimiters first, as put into an item */
	private static String putCells(String row, int from, int to, String value, int how, String d){
		if(row.isEmpty()) return d.repeat(from-1)+value; //an empty row is one empty cell, as an empty text is one item
		ArrayList<int[]> c = cellRanges(row, d);
		int count = c.size();
		if(from>count){
			StringBuilder sb = new StringBuilder(row);
			int have = !row.isEmpty() && row.endsWith(d) ? 1 : 0; //a delimiter at the end already stands for an empty cell
			for(int i=count+have; i<from; i++) sb.append(d);
			return sb.append(value).toString();
		}
		int start = c.get(from-1)[0], end = c.get(Math.min(to, count)-1)[1];
		if(how==BEFORE) return row.substring(0, start)+value+row.substring(start);
		if(how==AFTER) return row.substring(0, end)+value+row.substring(end);
		return row.substring(0, start)+value+row.substring(end);
	}

	/**
	 * put value into|before|after column from [to to] of text: line k of the value goes to row k. Rows are added when the
	 * value has more lines; with into, the rows past its lines have their cells there emptied (a row too short to have one
	 * stays as it is); before and after leave them alone.
	 * A return at the very end of the text stays.
	 */
	static String replaceColumns(String text, int from, int to, String value, int how){
		if(to<from) to = from;
		String d = col();
		ArrayList<String> rows = rows(text);
		ArrayList<String> values = rows(value);
		if(values.isEmpty()) values.add("");
		int n = Math.max(rows.size(), values.size());
		StringBuilder out = new StringBuilder();
		for(int k=0; k<n; k++){
			String r = k<rows.size() ? rows.get(k) : "";
			//rows past the value's lines: before/after leave them; into empties their cells there, but adds none to a shorter row
			if(k>=values.size() && (how!=INTO || cellRanges(r, d).size()<from)) r = rows.get(k);
			else r = putCells(r, from, to, k<values.size() ? values.get(k) : "", how, d);
			if(k>0) out.append('\n');
			out.append(r);
		}
		if(text.endsWith("\n")) out.append('\n');
		return out.toString();
	}

	/** delete column from [to to] of text: those cells and one delimiter go from every row that has them */
	static String deleteColumns(String text, int from, int to){
		if(to<from) to = from;
		String d = col();
		ArrayList<String> rows = rows(text);
		StringBuilder out = new StringBuilder();
		for(int k=0; k<rows.size(); k++){
			String r = rows.get(k);
			ArrayList<int[]> c = cellRanges(r, d);
			int count = c.size();
			if(from<=count){
				int last = Math.min(to, count);
				int start = c.get(from-1)[0], end = c.get(last-1)[1];
				if(last<count) end = c.get(last)[0];          //with the delimiter after them
				else if(from>1) start = c.get(from-2)[1];      //the last cells: with the delimiter before them
				r = r.substring(0, start)+r.substring(end);
			}
			if(k>0) out.append('\n');
			out.append(r);
		}
		if(text.endsWith("\n")) out.append('\n');
		return out.toString();
	}

	/** split by row: the rows (cut by the rowDelimiter; one at the very end makes no empty row) */
	static ArrayList<String> splitRows(String text){
		ArrayList<String> out = new ArrayList<String>();
		if(text.isEmpty()) return out;
		String r = row();
		int at = 0;
		while(true){
			int found = text.indexOf(r, at);
			if(found<0){ out.add(text.substring(at)); break; }
			out.add(text.substring(at, found));
			at = found+r.length();
			if(at==text.length()) break;
		}
		return out;
	}

	/** split by column: element k is cell k of every row (rows cut by the rowDelimiter), joined by the rowDelimiter */
	static ArrayList<String> splitColumns(String text){
		ArrayList<String> rows = splitRows(text);
		String d = col(), r = row();
		ArrayList<ArrayList<String>> cells = new ArrayList<ArrayList<String>>();
		int most = 0;
		for(String row : rows){
			ArrayList<String> c = new ArrayList<String>();
			for(int[] range : cellRanges(row, d)) c.add(row.substring(range[0], range[1]));
			cells.add(c);
			most = Math.max(most, c.size());
		}
		ArrayList<String> out = new ArrayList<String>();
		for(int k=0; k<most; k++){
			StringBuilder sb = new StringBuilder();
			for(int i=0; i<cells.size(); i++){
				if(i>0) sb.append(r);
				if(k<cells.get(i).size()) sb.append(cells.get(i).get(k));
			}
			out.add(sb.toString());
		}
		return out;
	}

	/** combine by row: the elements (in key order) joined by the rowDelimiter */
	static String combineRows(java.util.List<String> elements){
		return String.join(row(), elements);
	}

	/** combine by column: each element is a column (its rows cut by the rowDelimiter); row k is cell k of every column */
	static String combineColumns(java.util.List<String> elements){
		String d = col(), r = row();
		ArrayList<ArrayList<String>> columns = new ArrayList<ArrayList<String>>();
		int most = 0;
		for(String e : elements){
			ArrayList<String> c = e.isEmpty() ? new ArrayList<String>() : new ArrayList<String>(java.util.Arrays.asList(e.split(java.util.regex.Pattern.quote(r), -1)));
			columns.add(c);
			most = Math.max(most, c.size());
		}
		StringBuilder out = new StringBuilder();
		for(int k=0; k<most; k++){
			if(k>0) out.append(r);
			for(int j=0; j<columns.size(); j++){
				if(j>0) out.append(d);
				if(k<columns.get(j).size()) out.append(columns.get(j).get(k));
			}
		}
		return out.toString();
	}
}
