import java.util.ArrayList;
import java.util.Collection;
import java.util.Comparator;
import java.util.Iterator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.ListIterator;
import java.util.Map;
import java.util.Spliterator;
import java.util.function.Consumer;
import java.util.function.Predicate;
import java.util.function.UnaryOperator;

/**
 * A collection held decoded in a variable while a script reads and changes its elements. Values stay strings
 * ({@link TalkCollection}'s encoding); a variable whose elements are changed one by one would otherwise be decoded and
 * encoded whole for every {@code put … into v[i][j]} (an image as a 2-D array of pixels took minutes). A node keeps the
 * encoded text it was made from or last gave out, and drops it when it, or an element below it, changes.
 */
final class LiveNode {
	/** String, or LiveNode for an element that is a collection being worked on; null for a dictionary and a row of pixels */
	ArrayList<Object> items;
	final LinkedHashMap<String,Object> entries;
	private String encoded;
	/** An array whose rows are the rows of these pixels (TalkPixels): items holds the row nodes */
	TalkPixels.Grid pixels;
	/** A row of pixels: element x is rowGrid's cell row*w + x-1 */
	private TalkPixels.Grid rowGrid;
	private int row;
	private boolean pixelsTried;
	/** An array whose rows are the rows of these numbers (TalkNumbers): items holds the row nodes */
	TalkNumbers.Grid nums;
	/** A row of numbers: element x is rowNums' cell numRow*w + x-1; vector: the array itself (a 1-D array, h = 1) */
	private TalkNumbers.Grid rowNums;
	private int numRow;
	private boolean vector, numsTried;

	private LiveNode(boolean array) {
		items = array ? new ArrayList<>() : null;
		entries = array ? null : new LinkedHashMap<>();
	}

	private LiveNode(TalkPixels.Grid grid, int row) {
		items = null; entries = null; rowGrid = grid; this.row = row;
	}

	private LiveNode(TalkNumbers.Grid grid, int row, boolean vector) {
		items = null; entries = null; rowNums = grid; numRow = row; this.vector = vector;
	}

	private static LiveNode numArray(TalkNumbers.Grid grid) {
		LiveNode node = new LiveNode(true);
		node.items.ensureCapacity(grid.h);
		for(int y=0; y<grid.h; y++) node.items.add(new LiveNode(grid, y, false));
		node.nums = grid;
		return node;
	}

	static LiveNode decode(String value) throws xTalkException {
		Object[] known = TalkPixels.lookup(value);
		if(known != null) {
			int w = (Integer)known[0], h = (Integer)known[1];
			LiveNode node = pixelArray(new TalkPixels.Grid(w, h, ((int[])known[2]).clone()));
			node.encoded = value;
			return node;
		}
		Object[] numbers = TalkNumbers.lookup(value);
		if(numbers != null) {
			TalkNumbers.Grid g = (TalkNumbers.Grid)numbers[0];
			LiveNode node = (Boolean)numbers[1] ? new LiveNode(g, 0, true) : numArray(g);
			node.encoded = value;
			return node;
		}
		Object[] given = givenOut(value);
		if(given != null) { // the text a node gave out just now, read back (a handler's argument, a copy): its elements as they were
			LiveNode node = new LiveNode(given[1] instanceof ArrayList);
			if(node.isArray()) node.items.addAll((java.util.Collection<?>)given[1]);
			else for(java.util.Map.Entry<?,?> e : ((java.util.Map<?,?>)given[1]).entrySet()) node.entries.put((String)e.getKey(), e.getValue());
			node.encoded = value;
			return node;
		}
		TalkCollection c = TalkCollection.decode(value);
		LiveNode node = new LiveNode(c.isArray());
		if(c.isArray()) node.items.addAll(c.items);
		else node.entries.putAll(c.entries);
		node.encoded = value;
		return node;
	}

	/**
	 * The last texts nodes gave out (encode) and the element texts they were made from, by the text itself (the same String,
	 * not an equal one): a collection passed to a handler, or copied into another variable and back, is read again at once,
	 * and decoding the text every time made building it one element at a time in a called handler quadratic. Never changed
	 * once here (a node takes copies).
	 */
	private static final Object[][] GIVEN_OUT = new Object[4][];
	private static int givenNext;
	private static synchronized Object[] givenOut(String value) {
		for(Object[] g : GIVEN_OUT) if(g != null && g[0] == value) return g;
		return null;
	}
	private static synchronized void gaveOut(String encoded, Object elements) {
		GIVEN_OUT[givenNext] = new Object[]{encoded, elements};
		givenNext = (givenNext + 1) % GIVEN_OUT.length;
	}

	private static LiveNode pixelArray(TalkPixels.Grid grid) {
		LiveNode node = new LiveNode(true);
		node.items.ensureCapacity(grid.h);
		for(int y=0; y<grid.h; y++) node.items.add(new LiveNode(grid, y));
		node.pixels = grid;
		return node;
	}

	boolean isArray() { return items != null || rowGrid != null || rowNums != null; }
	boolean changed() { return encoded == null; }
	void touch() { encoded = null; }
	int size() { return rowGrid != null ? rowGrid.w : rowNums != null ? rowNums.w : isArray() ? items.size() : entries.size(); }

	/** A row of pixels becomes a list of its texts (it grows, or an element becomes a collection being worked on) */
	private void ownRow() {
		numsTried = false;
		if(rowNums != null) {
			items = new ArrayList<>(rowNums.row(numRow));
			rowNums.broken = true;
			rowNums = null;
			vector = false;
			return;
		}
		if(rowGrid == null) return;
		ArrayList<Object> list = new ArrayList<>(rowGrid.w + 1);
		for(int x=0; x<rowGrid.w; x++) list.add(rowGrid.cell(row*rowGrid.w + x));
		rowGrid.broken = true;
		rowGrid = null;
		items = list;
	}

	private Object raw(String key) throws xTalkException {
		if(!isArray()) { Object v = entries.get(key); return v == null ? "" : v; }
		int index = TalkCollection.arrayIndex(key);
		if(rowGrid != null) return index <= rowGrid.w ? rowGrid.cell(row*rowGrid.w + index-1) : "";
		if(rowNums != null) return index <= rowNums.w ? rowNums.cell(numRow*rowNums.w + index-1) : "";
		return index <= items.size() ? items.get(index-1) : "";
	}

	private void store(String key, Object value) throws xTalkException {
		if(!isArray()) { entries.put(key, value); return; }
		int index = TalkCollection.arrayIndex(key);
		if(index > TalkCollection.MAX_SIZE) throw new xTalkException("Array index is too large");
		if(rowGrid != null) {
			if(index <= rowGrid.w && value instanceof String) { rowGrid.set(row*rowGrid.w + index-1, (String)value); return; }
			ownRow();
		}
		if(rowNums != null) {
			if(index <= rowNums.w && value instanceof String) { rowNums.set(numRow*rowNums.w + index-1, (String)value); return; }
			ownRow();
		}
		if(pixels != null) { pixels.broken = true; pixels = null; } // a row replaced
		if(nums != null) { nums.broken = true; nums = null; }
		numsTried = false;
		while(items.size() < index) items.add("");
		items.set(index-1, value);
	}

	/**
	 * Element index (from 1) as a computed number, when this array (a 1-D array, or a row of a grid) holds numbers
	 * (TalkNumbers) and that cell holds no literal: what compiled code reads without making its text (TalkJit). A 1-D array
	 * becomes that form the first time, as for compiled loops. NaN: read the element's text.
	 */
	double computedNumber(int index) {
		TalkNumbers.Grid g = rowNums;
		if(g == null) {
			if(items == null || rowGrid != null || pixels != null || nums != null) return Double.NaN;
			g = numVector();
			if(g == null) return Double.NaN;
		}
		if(index < 1 || index > g.w) return Double.NaN;
		return g.computed(numRow*g.w + index-1);
	}
	/** put the text of computed number d into element index (d = TalkNumbers.element of it), when this array holds numbers
	 *  and index is in it; false: put its text */
	boolean putComputed(int index, double d) {
		TalkNumbers.Grid g = rowNums;
		if(g == null || index < 1 || index > g.w) return false;
		g.setComputed(numRow*g.w + index-1, d);
		encoded = null;
		return true;
	}

	/** The element's text when it is no collection being worked on (empty when it is not there); null for one that is */
	String textElement(String key) throws xTalkException {
		Object v = raw(key);
		return v instanceof LiveNode ? null : (String)v;
	}

	/** The element as text */
	String get(String key) throws xTalkException {
		Object v = raw(key);
		return v instanceof LiveNode ? ((LiveNode)v).encode() : (String)v;
	}

	/** The element that is itself a collection, decoded for reading or changing; null when it is no collection */
	LiveNode child(String key) throws xTalkException {
		Object v = raw(key);
		if(v instanceof LiveNode) return (LiveNode)v;
		String text = (String)v;
		if(!TalkCollection.isCollection(text)) return null;
		LiveNode node = decode(text);
		store(key, node);//the same value, so this node's encoding still holds
		return node;
	}

	void put(String key, String value) throws xTalkException { store(key, value); encoded = null; }

	void add(String value) { ownRow(); dropGrids(); items.add(value); encoded = null; }
	void addFirst(String value) { ownRow(); dropGrids(); items.add(0, value); encoded = null; }
	private void dropGrids() {
		if(pixels != null) { pixels.broken = true; pixels = null; }
		if(nums != null) { nums.broken = true; nums = null; }
		numsTried = false;
	}

	/**
	 * This 1-D array as numbers (TalkNumbers): every element the element text of a number, made that form the first time; null
	 * when it is no such array (asked again only after it changes).
	 */
	TalkNumbers.Grid numVector() {
		if(rowNums != null) return vector && !rowNums.broken ? rowNums : null;
		if(items == null || rowGrid != null || pixels != null || nums != null || numsTried) return null;
		numsTried = true;
		int n = items.size();
		if(n == 0 || n > 50_000_000) return null;
		double[] cells = new double[n];
		String[] cache = new String[n];
		int[] tags = new int[n];
		for(int i=0; i<n; i++) {
			Object o = items.get(i);
			if(!(o instanceof String)) return null;
			double d = TalkNumbers.number((String)o);
			if(d != d) return null;
			cells[i] = d; cache[i] = (String)o; tags[i] = TalkNumbers.literalTag((String)o);
		}
		TalkNumbers.Grid g = new TalkNumbers.Grid(n, 1, cells, cache, tags);
		items = null; rowNums = g; numRow = 0; vector = true; // the same text: the encoding still holds
		if(encoded != null) TalkNumbers.remember(encoded, g, true);
		return g;
	}

	/** This array of rows of numbers of one length as one grid (TalkNumbers), as numVector does for a 1-D array */
	TalkNumbers.Grid numGrid() {
		if(nums != null) return nums.broken ? null : nums;
		if(items == null || rowGrid != null || pixels != null || numsTried) return null;
		numsTried = true;
		int h = items.size(), w = -1;
		if(h == 0 || h > TalkCollection.MAX_SIZE) return null;
		java.util.List<?>[] rows = new java.util.List<?>[h];
		try {
			for(int y=0; y<h; y++) {
				Object r = items.get(y);
				java.util.List<?> cells;
				if(r instanceof LiveNode) {
					LiveNode n = (LiveNode)r;
					if(n.rowNums != null) cells = n.rowNums.row(n.numRow);
					else if(n.items != null && n.rowGrid == null) cells = n.items;
					else return null;
				} else {
					if(!TalkCollection.isCollection((String)r)) return null;
					TalkCollection c = TalkCollection.decode((String)r);
					if(!c.isArray()) return null;
					cells = c.items;
				}
				if(w < 0) w = cells.size();
				if(cells.size() != w || w == 0 || (long)w * h > 50_000_000L) return null;
				rows[y] = cells;
			}
		} catch(xTalkException e) { return null; }
		double[] cells = new double[w * h];
		String[] cache = new String[w * h];
		int[] tags = new int[w * h];
		for(int y=0; y<h; y++)
			for(int x=0; x<w; x++) {
				Object o = rows[y].get(x);
				if(!(o instanceof String)) return null;
				double d = TalkNumbers.number((String)o);
				if(d != d) return null;
				int i = y*w + x;
				cells[i] = d; cache[i] = (String)o; tags[i] = TalkNumbers.literalTag((String)o);
			}
		TalkNumbers.Grid g = new TalkNumbers.Grid(w, h, cells, cache, tags);
		for(int y=0; y<h; y++) {
			Object r = items.get(y);
			String text = r instanceof LiveNode ? ((LiveNode)r).encoded : (String)r;
			LiveNode view = new LiveNode(g, y, false);
			view.encoded = text; // the same text: the encoding still holds
			items.set(y, view);
		}
		nums = g;
		if(encoded != null) TalkNumbers.remember(encoded, g, false);
		return g;
	}

	/**
	 * The pixels of this array when every row is a row of canonical pixels of one length (TalkPixels), turning it into
	 * that form the first time; null when it is no such array (asked once for an array decoded from text).
	 */
	TalkPixels.Grid pixelGrid() {
		if(pixels != null) return pixels.broken ? null : pixels;
		if(items == null || rowGrid != null || pixelsTried) return null;
		pixelsTried = true;
		int h = items.size(), w = -1;
		if(h == 0 || h > TalkCollection.MAX_SIZE) return null;
		// rows that are array text read straight from their encoding (no String per pixel), rows decoded already cell by cell
		try {
			Object r0 = items.get(0);
			if(r0 instanceof LiveNode) { LiveNode n = (LiveNode)r0; if(n.rowGrid == null && n.items != null) w = n.items.size(); }
			else if(TalkCollection.isCollection((String)r0) && TalkCollection.decode((String)r0).isArray()) w = TalkCollection.decode((String)r0).items.size();
		} catch(xTalkException e) { return null; }
		if(w <= 0 || (long)w * h > 50_000_000L) return null;
		int[] argb = new int[w * h];
		for(int y=0; y<h; y++) {
			Object r = items.get(y);
			if(r instanceof String) {
				if(TalkPixels.parseRow((String)r, argb, y*w, w) == w) continue;
				java.util.List<String> cells;
				try {
					if(!TalkCollection.isCollection((String)r)) return null;
					TalkCollection c = TalkCollection.decode((String)r);
					if(!c.isArray()) return null;
					cells = c.items;
				} catch(xTalkException e) { return null; }
				if(!fill(cells, argb, y*w, w)) return null;
			} else {
				LiveNode n = (LiveNode)r;
				if(n.rowGrid != null || n.items == null || n.items.size() != w) return null;
				for(int x=0; x<w; x++) {
					Object c = n.items.get(x);
					long p = c instanceof String ? TalkPixels.canonical((String)c) : -1;
					if(p < 0) return null;
					argb[y*w + x] = (int)p;
				}
			}
		}
		TalkPixels.Grid grid = new TalkPixels.Grid(w, h, argb);
		for(int y=0; y<h; y++) items.set(y, new LiveNode(grid, y)); // the same text: the encoding still holds
		pixels = grid;
		// the same text decoded again (the array passed to a handler again, put into another variable) needs no reading
		if(encoded != null) TalkPixels.remember(encoded, w, h, argb.clone());
		return grid;
	}

	private static boolean fill(java.util.List<String> cells, int[] argb, int at, int w) {
		if(cells.size() != w) return false;
		for(int x=0; x<w; x++) {
			long p = TalkPixels.canonical(cells.get(x));
			if(p < 0) return false;
			argb[at + x] = (int)p;
		}
		return true;
	}

	/** After a compiled loop wrote cells from..to (indices into the grid): the rows' and this array's text are made again */
	void cellsWritten(int from, int to) {
		if(from > to) return;
		int w = pixels != null ? pixels.w : nums != null ? nums.w : -1;
		if(w > 0) for(int y = from / w, last = to / w; y <= last; y++) ((LiveNode)items.get(y)).encoded = null;
		encoded = null;
	}

	String encode() {
		if(encoded != null) return encoded;
		if(rowGrid != null) {
			encoded = rowGrid.rowText(row);
		}else if(rowNums != null) {
			encoded = TalkCollection.encodeArray(rowNums.row(numRow));
			if(vector) TalkNumbers.remember(encoded, rowNums, true); // passed to a handler, put into another variable
		}else if(isArray()) {
			TalkPixels.Grid whole = pixels;
			if(whole != null && whole.plain()) { // every row is a row of the grid: the text in one pass (TalkPixels.gridText)
				String text = TalkPixels.gridText(whole);
				if(text != null) {
					encoded = text;
					TalkPixels.remember(encoded, whole.w, whole.h, whole.cells().clone());
					return encoded;
				}
			}
			ArrayList<String> values = new ArrayList<>(items.size());
			for(Object v : items) values.add(v instanceof LiveNode ? ((LiveNode)v).encode() : (String)v);
			encoded = TalkCollection.encodeArray(values);
			gaveOut(encoded, values);
			TalkPixels.Grid g = pixels;
			if(g != null && g.plain()) TalkPixels.remember(encoded, g.w, g.h, g.cells().clone()); // arrayToImage / decoded again
			if(nums != null && nums.plain()) TalkNumbers.remember(encoded, nums, false);
		}else {
			LinkedHashMap<String,String> values = new LinkedHashMap<>(entries.size()*2);
			for(Map.Entry<String,Object> e : entries.entrySet())
				values.put(e.getKey(), e.getValue() instanceof LiveNode ? ((LiveNode)e.getValue()).encode() : (String)e.getValue());
			encoded = TalkCollection.encodeDictionary(values);
			gaveOut(encoded, values);
		}
		return encoded;
	}
}

/**
 * The values of a handler's variables (MemoryData.valueList). A slot can hold a {@link LiveNode}: then the string in
 * the list may be older than the node, and every read brings it up to date first, so code that reads the list sees
 * the variable as it is. Writing a slot, or moving slots, lets the node go.
 */
final class ValueList extends ArrayList<String> {
	private static final long serialVersionUID = 1L;
	/** The slots that hold a node, and their nodes: a handler has only a few (one array of pixels), so a short list is
	 *  quicker than a map for the reads of every other variable. Not synchronized, like the list itself. */
	private int[] liveIndex = new int[0];
	private LiveNode[] liveNode = new LiveNode[0];
	private int liveCount;

	/** The two nodes found last (a loop reads and writes a few arrays): before the search */
	private int last0 = -1, last1 = -1;
	private int find(int index) {
		int a = last0, b = last1;
		if(a>=0 && a<liveCount && liveIndex[a]==index) return a;
		if(b>=0 && b<liveCount && liveIndex[b]==index){ last1 = a; last0 = b; return b; }
		for(int k=0; k<liveCount; k++) if(liveIndex[k]==index){ last1 = a; last0 = k; return k; }
		return -1;
	}

	/** The variable at index as a collection being worked on; null when it holds no collection */
	LiveNode live(int index) throws xTalkException {
		int k = find(index);
		if(k >= 0) return liveNode[k];
		String value = super.get(index);
		if(!TalkCollection.isCollection(value)) return null;
		LiveNode node = LiveNode.decode(value);
		if(liveCount == liveIndex.length) {
			liveIndex = java.util.Arrays.copyOf(liveIndex, liveCount*2+2);
			liveNode = java.util.Arrays.copyOf(liveNode, liveCount*2+2);
		}
		liveIndex[liveCount] = index;
		liveNode[liveCount++] = node;
		return node;
	}

	/** The text in the slot, perhaps older than its node: only to tell whether it holds a collection (a slot with a node always does) */
	String peek(int index) { return super.get(index); }

	private void sync(int k) {
		LiveNode node = liveNode[k];
		if(!node.changed()) return;
		try { super.set(liveIndex[k], node.encode()); }
		catch(RuntimeException e) { /* being changed on another thread (the variable watcher): the older text */ }
	}

	private void syncAll() { for(int k=0; k<liveCount; k++) sync(k); }

	/** Slots move: the strings are brought up to date and the nodes let go */
	private void release() {
		syncAll();
		java.util.Arrays.fill(liveNode, 0, liveCount, null);
		liveCount = 0;
	}

	@Override public String get(int index) {
		if(liveCount != 0) { int k = find(index); if(k >= 0) sync(k); }
		return super.get(index);
	}
	@Override public String set(int index, String value) {
		if(liveCount != 0) {
			int k = find(index);
			if(k >= 0) {
				sync(k);//the old value set returns
				liveCount--;
				liveIndex[k] = liveIndex[liveCount];
				liveNode[k] = liveNode[liveCount];
				liveNode[liveCount] = null;
			}
		}
		return super.set(index, value);
	}

	@Override public void add(int index, String value) { release(); super.add(index, value); }
	@Override public String remove(int index) { release(); return super.remove(index); }
	@Override public boolean remove(Object o) { release(); return super.remove(o); }
	@Override public void clear() { release(); super.clear(); }
	@Override public boolean addAll(int index, Collection<? extends String> c) { release(); return super.addAll(index, c); }
	@Override public boolean removeAll(Collection<?> c) { release(); return super.removeAll(c); }
	@Override public boolean retainAll(Collection<?> c) { release(); return super.retainAll(c); }
	@Override public boolean removeIf(Predicate<? super String> filter) { release(); return super.removeIf(filter); }
	@Override public void replaceAll(UnaryOperator<String> operator) { release(); super.replaceAll(operator); }
	@Override public void sort(Comparator<? super String> c) { release(); super.sort(c); }
	@Override protected void removeRange(int from, int to) { release(); super.removeRange(from, to); }

	@Override public Object[] toArray() { syncAll(); return super.toArray(); }
	@Override public <T> T[] toArray(T[] a) { syncAll(); return super.toArray(a); }
	@Override public Iterator<String> iterator() { syncAll(); return super.iterator(); }
	@Override public ListIterator<String> listIterator() { release(); return super.listIterator(); }
	@Override public ListIterator<String> listIterator(int index) { release(); return super.listIterator(index); }
	@Override public List<String> subList(int from, int to) { release(); return super.subList(from, to); }
	@Override public void forEach(Consumer<? super String> action) { syncAll(); super.forEach(action); }
	@Override public Spliterator<String> spliterator() { syncAll(); return super.spliterator(); }
	@Override public int indexOf(Object o) { syncAll(); return super.indexOf(o); }
	@Override public int lastIndexOf(Object o) { syncAll(); return super.lastIndexOf(o); }
	@Override public boolean contains(Object o) { syncAll(); return super.contains(o); }
	@Override public boolean equals(Object o) { syncAll(); return super.equals(o); }
	@Override public int hashCode() { syncAll(); return super.hashCode(); }
	@Override public String toString() { syncAll(); return super.toString(); }
	@Override public Object clone() { syncAll(); ValueList copy = new ValueList(); copy.addAll(this); return copy; }
}
