import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * A region of PowerPC code as a WebAssembly function, for the web export of a classic application ({@link PpcWasmLink} puts
 * the functions into the built player): the class {@link PpcJit#compileAhead} made of the region, its run method's bytecode
 * put as the same instructions of WebAssembly.
 * <p>
 * The bytecode is what {@link JitClassFile} and PpcJit's generator write, nothing else: one type for each local variable over
 * the whole method, an empty operand stack at every label, one exception handler, and calls of a known set of methods. So
 * every instruction translates where it stands; a method or an instruction that is not known here is an
 * {@link Unsupported} (the export then builds the player with TeaVM, as before).
 * <p>
 * WebAssembly has no jumps, only blocks, loops and branches out of them. The control flow graph is written from its dominator
 * tree (Ramsey, "Beyond Relooper", 2022): a block that several forward edges reach stands after a <i>block</i> the edges break
 * out of, a loop's head stands in a <i>loop</i>. A loop that is entered in several places (a region is entered wherever a
 * call returns to, also inside its loops) has no head: it gets one, which a number in a local variable sends on
 * ({@link #reducible}).
 * <p>
 * The function is (base, cpu) -> the count PpcCode.run returns; base is PpcCode.base.
 */
final class PpcWasmCode {
	/** Something the generated code has that this class does not translate */
	static final class Unsupported extends RuntimeException {
		private static final long serialVersionUID = 1L;
		Unsupported(String what) { super(what); }
	}

	/** What the code uses of the player it is linked into ({@link PpcWasmLink} reads it out of the module) */
	static final class Player {
		/** The value types of a PpcCpu, an M68kMemory, an exception (bytes of the module's type section) */
		byte[] cpu, memory, throwable;
		/** PpcCpu's fields: "pc" → {struct type, field index, 1 for a packed (boolean) field} */
		final Map<String, int[]> fields = new HashMap<>();
		/** The arrays of PpcCpu.r and PpcCpu.f: {the Java array's struct type, its field with the elements, the elements' array type} */
		int[] ints, longs;
		/** The functions: "PpcCpu.store32" → function index */
		final Map<String, Integer> calls = new HashMap<>();
		/** Java's exceptions' tag */
		int tag;
	}

	/** A growable byte buffer with WebAssembly's numbers */
	static final class Out {
		byte[] b = new byte[512]; int n;
		Out u1(int v) { if (n == b.length) b = Arrays.copyOf(b, n * 2); b[n++] = (byte) v; return this; }
		Out bytes(byte[] a) { return bytes(a, 0, a.length); }
		Out bytes(byte[] a, int from, int length) {
			if (n + length > b.length) b = Arrays.copyOf(b, Math.max(b.length * 2, n + length));
			System.arraycopy(a, from, b, n, length); n += length; return this;
		}
		Out bytes(Out o) { return bytes(o.b, 0, o.n); }
		/** An unsigned number (LEB128) */
		Out u32(int v) { while ((v & ~0x7f) != 0) { u1(v & 0x7f | 0x80); v >>>= 7; } return u1(v); }
		/** A signed number (LEB128) */
		Out s64(long v) { while (true) { int x = (int) (v & 0x7f); v >>= 7; if (v == 0 && (x & 0x40) == 0 || v == -1 && (x & 0x40) != 0) return u1(x); u1(x | 0x80); } }
		byte[] toArray() { return Arrays.copyOf(b, n); }
	}

	/** The body of the region's function: its locals and code, as the code section has it (without the size before it) */
	static byte[] function(byte[] classFile, Player player) { return new PpcWasmCode(classFile, player).generate(); }

	// ------------------------------------------------------------------ the class file

	private final byte[] c; private final Player player;
	/** Where each constant is (its tag) */
	private final int[] constants;
	/** run's bytecode: [codeStart, codeEnd) of c; the handler and what it covers (offsets in the bytecode) */
	private final int codeStart, codeEnd; private int handler = -1, coveredFrom, coveredTo;

	private int u1(int at) { return c[at] & 0xff; }
	private int u2(int at) { return u1(at) << 8 | u1(at + 1); }
	private int s2(int at) { return (short) u2(at); }
	private int s4(int at) { return u2(at) << 16 | u2(at + 2); }
	private long s8(int at) { return (long) s4(at) << 32 | s4(at + 4) & 0xffffffffL; }
	private String utf8(int index) { int at = constants[index]; return new String(c, at + 3, u2(at + 1), java.nio.charset.StandardCharsets.UTF_8); }

	private PpcWasmCode(byte[] classFile, Player player) {
		c = classFile; this.player = player;
		int count = u2(8), at = 10;
		constants = new int[count];
		for (int i = 1; i < count; i++) {
			constants[i] = at;
			switch (u1(at)) {
				case 1: at += 3 + u2(at + 1); break;
				case 3: case 4: case 9: case 10: case 11: case 12: at += 5; break;
				case 5: case 6: at += 9; i++; break;
				case 7: case 8: at += 3; break;
				default: throw new Unsupported("constant " + u1(at));
			}
		}
		at += 6; // access, this class, its superclass
		at += 2 + 2 * u2(at);
		if (u2(at) != 0) throw new Unsupported("fields"); // (a region's class has none)
		at += 2;
		int methods = u2(at), found = -1; at += 2;
		for (int m = 0; m < methods; m++) {
			String name = utf8(u2(at + 2)); int attributes = u2(at + 6); at += 8;
			for (int i = 0; i < attributes; i++) {
				if (name.equals("run") && utf8(u2(at)).equals("Code")) found = at + 6;
				at += 6 + s4(at + 2);
			}
		}
		if (found < 0) throw new Unsupported("no run method");
		codeStart = found + 8; codeEnd = codeStart + s4(found + 4);
		int handlers = u2(codeEnd);
		for (int i = 0; i < handlers; i++) {
			int h = codeEnd + 2 + 8 * i;
			if (i > 0 && (u2(h) != coveredFrom || u2(h + 2) != coveredTo || u2(h + 4) != handler)) throw new Unsupported("several handlers");
			coveredFrom = u2(h); coveredTo = u2(h + 2); handler = u2(h + 4);
		}
	}

	// ------------------------------------------------------------------ the control flow graph

	/** A node: a basic block of the bytecode, or (start < 0) one this class adds for a loop entered in several places */
	private static final class Node {
		int start = -1, end;
		/** Where control goes: none (return), one (goto), two (an if: taken, else), or a switch's targets, the default last */
		Node[] next = {};
		/** The if's or switch's opcode (0: none), the switch's keys */
		int branch; int[] keys;
		/** An added node: sets the entry's number (entry >= 0), or sends on by it (dispatch) */
		int entry = -1; boolean dispatch;
		// what the code is written by
		int order = -1; Node dominator; boolean merge, head;
		final List<Node> dominated = new ArrayList<>();
	}

	private static final int GOTO = JitClassFile.GOTO, SWITCH = JitClassFile.LOOKUPSWITCH;
	private static boolean isIf(int op) { return op >= JitClassFile.IFEQ && op <= JitClassFile.IF_ICMPLE; }
	/** How long the instruction at {@code pc} is */
	private int length(int pc) {
		int op = u1(codeStart + pc);
		if (op == SWITCH) { int p = pc + 4 & ~3; return p + 8 + 8 * s4(codeStart + p + 4) - pc; }
		if (op == JitClassFile.WIDE) return u1(codeStart + pc + 1) == JitClassFile.IINC ? 6 : 4;
		if (op <= 0x0f || op >= 0x1a && op <= 0x35 || op >= 0x3b && op <= 0x83 || op >= 0x85 && op <= 0x98 || op >= 0xac && op <= 0xb1 || op == 0xbf) return 1;
		if (op == JitClassFile.BIPUSH || op == JitClassFile.LDC || op >= JitClassFile.ILOAD && op <= JitClassFile.ALOAD || op >= JitClassFile.ISTORE && op <= JitClassFile.ASTORE) return 2;
		if (op == JitClassFile.SIPUSH || op == JitClassFile.LDC_W || op == JitClassFile.LDC2_W || op == JitClassFile.IINC || isIf(op) || op == GOTO || op >= JitClassFile.GETFIELD && op <= JitClassFile.INVOKESTATIC) return 3;
		throw new Unsupported("instruction " + Integer.toHexString(op));
	}

	private Set<Integer> leaders;
	private void findLeaders() {
		leaders = new HashSet<>();
		if (handler >= 0) { leaders.add(handler); leaders.add(coveredFrom); leaders.add(coveredTo); }
		for (int pc = 0; pc < codeEnd - codeStart; ) {
			int op = u1(codeStart + pc), after = pc + length(pc);
			if (isIf(op) || op == GOTO) { leaders.add(pc + s2(codeStart + pc + 1)); leaders.add(after); }
			else if (op == SWITCH) {
				int p = codeStart + (pc + 4 & ~3);
				leaders.add(pc + s4(p));
				for (int i = 0, n = s4(p + 4); i < n; i++) leaders.add(pc + s4(p + 12 + 8 * i));
				leaders.add(after);
			} else if (op == JitClassFile.IRETURN) leaders.add(after);
			pc = after;
		}
	}

	private Map<Integer, Node> blocks;
	private Node block(int at, List<Node> open) {
		Node known = blocks.get(at);
		if (known != null) return known;
		Node n = new Node(); n.start = at; blocks.put(at, n); open.add(n);
		return n;
	}
	/** The blocks that {@code root} (an offset in the bytecode) reaches */
	private Node graph(int root) {
		blocks = new HashMap<>();
		List<Node> open = new ArrayList<>();
		Node first = block(root, open);
		while (!open.isEmpty()) {
			Node n = open.remove(open.size() - 1);
			for (int pc = n.start; ; ) {
				int op = u1(codeStart + pc), after = pc + length(pc);
				if (isIf(op)) { n.branch = op; n.end = pc; n.next = new Node[]{block(pc + s2(codeStart + pc + 1), open), block(after, open)}; break; }
				if (op == GOTO) { n.end = pc; n.next = new Node[]{block(pc + s2(codeStart + pc + 1), open)}; break; }
				if (op == SWITCH) {
					int p = codeStart + (pc + 4 & ~3), count = s4(p + 4);
					n.branch = op; n.end = pc; n.keys = new int[count]; n.next = new Node[count + 1];
					for (int i = 0; i < count; i++) { n.keys[i] = s4(p + 8 + 8 * i); n.next[i] = block(pc + s4(p + 12 + 8 * i), open); }
					n.next[count] = block(pc + s4(p), open);
					break;
				}
				pc = after;
				if (op == JitClassFile.IRETURN) { n.end = pc; break; }
				if (leaders.contains(pc)) { n.end = pc; n.next = new Node[]{block(pc, open)}; break; }
			}
		}
		// (the root has no edge into it: else a loop would begin before the function's code)
		Node start = new Node(); start.next = new Node[]{first};
		return start;
	}

	/** The nodes from {@code root}, in reverse postorder; order is each one's place */
	private static List<Node> ordered(Node root) {
		List<Node> post = new ArrayList<>();
		Set<Node> seen = new HashSet<>();
		List<Node> path = new ArrayList<>(); List<int[]> at = new ArrayList<>();
		path.add(root); at.add(new int[1]); seen.add(root);
		while (!path.isEmpty()) {
			Node n = path.get(path.size() - 1); int[] i = at.get(at.size() - 1);
			if (i[0] == n.next.length) { post.add(n); path.remove(path.size() - 1); at.remove(at.size() - 1); continue; }
			// the last edge first: what follows an if, and what is further on in the code, then stands nearer to it
			Node t = n.next[i[0]++];
			if (seen.add(t)) { path.add(t); at.add(new int[1]); }
		}
		java.util.Collections.reverse(post);
		for (int i = 0; i < post.size(); i++) post.get(i).order = i;
		return post;
	}

	/**
	 * Makes every loop one with a single head. For each strongly connected set of nodes that edges from outside enter at
	 * several: a new node becomes the head, every edge to one of those entries goes to a node that sets the entry's number and
	 * goes on to the head, and the head sends on by the number. Then the same inside the set, without its head.
	 */
	private void reducible(Node root) {
		List<List<Node>> work = new ArrayList<>();
		work.add(ordered(root));
		while (!work.isEmpty()) {
			List<Node> nodes = work.remove(work.size() - 1);
			for (List<Node> set : components(nodes)) {
				Set<Node> in = new HashSet<>(set);
				// the entries: the nodes of the set that a node outside it goes to
				List<Node> entries = new ArrayList<>();
				Set<Node> entered = new HashSet<>();
				for (Node n : ordered(root)) if (!in.contains(n)) for (Node t : n.next) if (in.contains(t) && entered.add(t)) entries.add(t);
				Node head;
				if (entries.size() == 1) head = entries.get(0);
				else {
					head = new Node(); head.dispatch = true; head.next = entries.toArray(new Node[0]);
					// (an edge from inside the set and one from outside get a setter each: one for both would itself be an entry)
					Map<Node, Node> inside = new HashMap<>(), outside = new HashMap<>();
					for (int i = 0; i < entries.size(); i++) for (Map<Node, Node> m : List.of(inside, outside)) { Node s = new Node(); s.entry = i; s.next = new Node[]{head}; m.put(entries.get(i), s); }
					for (Node n : ordered(root)) for (int i = 0; i < n.next.length; i++) { Node s = (in.contains(n) ? inside : outside).get(n.next[i]); if (s != null) n.next[i] = s; }
					in.addAll(inside.values());
				}
				in.remove(head);
				if (!in.isEmpty()) work.add(new ArrayList<>(in));
			}
		}
	}

	/** The strongly connected sets among {@code nodes} that are loops (Tarjan) */
	private static List<List<Node>> components(List<Node> nodes) {
		Set<Node> among = new HashSet<>(nodes);
		Map<Node, int[]> state = new HashMap<>(); // {number, lowest, on the stack}
		List<List<Node>> out = new ArrayList<>();
		List<Node> stack = new ArrayList<>(), path = new ArrayList<>(); List<int[]> at = new ArrayList<>();
		for (Node first : nodes) {
			if (state.containsKey(first)) continue;
			path.add(first); at.add(new int[1]); state.put(first, new int[]{state.size(), state.size(), 1}); stack.add(first);
			while (!path.isEmpty()) {
				Node n = path.get(path.size() - 1); int[] i = at.get(at.size() - 1), s = state.get(n);
				if (i[0] < n.next.length) {
					Node t = n.next[i[0]++];
					if (!among.contains(t)) continue;
					int[] ts = state.get(t);
					if (ts == null) { path.add(t); at.add(new int[1]); state.put(t, new int[]{state.size(), state.size(), 1}); stack.add(t); }
					else if (ts[2] == 1) s[1] = Math.min(s[1], ts[0]);
					continue;
				}
				path.remove(path.size() - 1); at.remove(at.size() - 1);
				if (!path.isEmpty()) { int[] up = state.get(path.get(path.size() - 1)); up[1] = Math.min(up[1], s[1]); }
				if (s[0] != s[1]) continue;
				List<Node> set = new ArrayList<>(); Node t;
				do { t = stack.remove(stack.size() - 1); state.get(t)[2] = 0; set.add(t); } while (t != n);
				if (set.size() > 1 || Arrays.asList(n.next).contains(n)) out.add(set);
			}
		}
		return out;
	}

	/** The dominator tree, the loops' heads and the nodes several forward edges reach (a switch's targets among them) */
	private static void analyse(Node root) {
		List<Node> order = ordered(root);
		Map<Node, List<Node>> before = new HashMap<>();
		for (Node n : order) { n.dominator = null; n.merge = n.head = false; n.dominated.clear(); }
		for (Node n : order) for (Node t : n.next) before.computeIfAbsent(t, k -> new ArrayList<>()).add(n);
		root.dominator = root;
		for (boolean changed = true; changed; ) {
			changed = false;
			for (Node n : order) {
				if (n == root) continue;
				Node d = null;
				for (Node p : before.get(n)) {
					if (p.dominator == null) continue;
					if (d == null) { d = p; continue; }
					Node a = p, b = d;
					while (a != b) { while (a.order > b.order) a = a.dominator; while (b.order > a.order) b = b.dominator; }
					d = a;
				}
				if (n.dominator != d) { n.dominator = d; changed = true; }
			}
		}
		for (Node n : order) {
			if (n != root) n.dominator.dominated.add(n); // (in the order's order)
			int forward = 0;
			for (Node p : before.getOrDefault(n, List.of())) {
				if (p.order < n.order) { forward++; if (p.branch == SWITCH || p.dispatch) forward = 2; continue; }
				n.head = true;
				Node d = p; while (d != n && d != root) d = d.dominator;
				if (d != n) throw new Unsupported("a loop without a head");
			}
			n.merge = forward > 1;
		}
	}

	// ------------------------------------------------------------------ the function

	private final Out code = new Out();
	/** The locals after the parameters (base 0, cpu 1): each one's type */
	private final List<byte[]> locals = new ArrayList<>();
	private final Map<String, Integer> localIndex = new HashMap<>();
	private static final byte[] I32 = {0x7f}, I64 = {0x7e}, F64 = {0x7c};
	private static final int BASE = 0, CPU = 1;

	private int local(String name, byte[] type) {
		Integer i = localIndex.get(name);
		if (i == null) { i = 2 + locals.size(); locals.add(type); localIndex.put(name, i); }
		return i;
	}

	/** What the branches around the code being written go to: a node (a loop's head, or the node after a block), or null (an if) */
	private final List<Node> around = new ArrayList<>(); private final List<Boolean> loops = new ArrayList<>();
	private void enter(Node n, boolean loop) { around.add(n); loops.add(loop); }
	private void leave() { around.remove(around.size() - 1); loops.remove(loops.size() - 1); code.u1(0x0b); }
	/** How many blocks out the branch to {@code t} goes */
	private int depth(Node t, Node from) {
		boolean back = t.order <= from.order;
		for (int i = around.size() - 1; i >= 0; i--) if (around.get(i) == t && loops.get(i) == back) return around.size() - 1 - i;
		throw new Unsupported("a branch to nowhere");
	}

	private byte[] generate() {
		findLeaders();
		Node body = graph(0);
		reducible(body); analyse(body);
		if (handler < 0) { tree(body); code.u1(0x00).u1(0x0b); }
		else {
			// the whole body in one try: what is outside the handler's range (a gate's native routine, PpcJit) marks its calls
			code.u1(0x06).u1(0x7f); enter(null, false); // try (result i32)
			tree(body);
			code.u1(0x00).u1(0x07).u32(player.tag); // unreachable; catch
			int e = local("exception", player.throwable), outside = local("outside", I32);
			code.u1(0x21).u32(e);
			code.u1(0x20).u32(outside).u1(0x04).u1(0x40).u1(0x20).u32(e).u1(0x08).u32(player.tag).u1(0x0b);
			code.u1(0x20).u32(e).u1(0x10).u32(call("caught")).u1(0x45).u1(0x04).u1(0x40).u1(0x20).u32(e).u1(0x08).u32(player.tag).u1(0x0b);
			Node caught = graph(handler);
			reducible(caught); analyse(caught);
			tree(caught);
			code.u1(0x00); leave(); code.u1(0x0b);
		}
		Out f = new Out();
		// the locals, a run of the same type as one entry
		Out l = new Out(); int groups = 0;
		for (int i = 0, k; i < locals.size(); i = k) {
			for (k = i; k < locals.size() && Arrays.equals(locals.get(k), locals.get(i)); ) k++;
			l.u32(k - i).bytes(locals.get(i)); groups++;
		}
		return f.u32(groups).bytes(l).bytes(code).toArray();
	}

	/** A node and the nodes it dominates */
	private void tree(Node n) {
		if (n.head) { code.u1(0x03).u1(0x40); enter(n, true); }
		List<Node> after = new ArrayList<>();
		for (Node d : n.dominated) if (d.merge) after.add(d);
		for (int i = after.size() - 1; i >= 0; i--) { code.u1(0x02).u1(0x40); enter(after.get(i), false); }
		instructions(n);
		for (Node d : after) { leave(); tree(d); }
		if (n.head) leave();
	}
	/** Whether a branch goes to {@code t} (else its code stands at the branch: nothing else goes there) */
	private static boolean far(Node t, Node from) { return t.merge || t.order <= from.order; }
	private void go(Node t, Node from) {
		if (!far(t, from)) { tree(t); return; }
		int d = depth(t, from);
		if (d == 0 && !loops.get(loops.size() - 1)) return; // (the block ends here)
		code.u1(0x0c).u32(d);
	}

	private void instructions(Node n) {
		if (n.entry >= 0) { code.u1(0x41).s64(n.entry).u1(0x21).u32(local("entry", I32)); go(n.next[0], n); return; }
		if (n.dispatch) {
			code.u1(0x20).u32(local("entry", I32)).u1(0x0e).u32(n.next.length - 1);
			for (Node t : n.next) code.u32(depth(t, n));
			return;
		}
		if (n.start >= 0) {
			boolean outside = handler >= 0 && (n.start < coveredFrom || n.start >= coveredTo);
			types.setLength(0);
			int pc = n.start;
			if (pc == handler) { if (u1(codeStart + pc) != JitClassFile.POP) throw new Unsupported("a handler that uses its exception"); pc++; }
			for (unsigned = false; pc < n.end; pc += length(pc)) instruction(pc, n, outside);
		}
		if (n.next.length == 0) return;
		if (n.branch == 0) { go(n.next[0], n); return; }
		if (n.branch == SWITCH) { choose(n); return; }
		condition(n.branch);
		if (n.next[0] == n.next[1]) { code.u1(0x1a); go(n.next[0], n); return; }
		if (far(n.next[0], n)) code.u1(0x0d).u32(depth(n.next[0], n));
		else { code.u1(0x04).u1(0x40); enter(null, false); tree(n.next[0]); leave(); }
		go(n.next[1], n);
	}

	/** An if's condition from its operands on the stack (a compareUnsigned before it: those still there) */
	private void condition(int op) {
		boolean zero = op <= JitClassFile.IFLE; int kind = zero ? op - JitClassFile.IFEQ : op - JitClassFile.IF_ICMPEQ; // eq ne lt ge gt le
		if (zero && !unsigned) {
			pop('i');
			if (kind == 0) { code.u1(0x45); return; }
			if (kind == 1) return;
			code.u1(0x41).u1(0);
		} else { pop('i'); pop('i'); }
		code.u1(unsigned ? new int[]{0x46, 0x47, 0x49, 0x4f, 0x4b, 0x4d}[kind] : new int[]{0x46, 0x47, 0x48, 0x4e, 0x4a, 0x4c}[kind]);
		unsigned = false;
	}

	/** A switch over code addresses (PpcJit: entries, return addresses; multiples of 4) */
	private void choose(Node n) {
		pop('i');
		int count = n.keys.length; Node other = n.next[count];
		if (count == 0) { code.u1(0x1a).u1(0x0c).u32(depth(other, n)); return; }
		int from = n.keys[0], to = n.keys[count - 1]; boolean words = true; // (sorted, lookupswitch)
		for (int k : n.keys) words &= (k & 3) == 0;
		long span = ((long) to - from >> 2) + 1;
		if (words && count > 3 && span <= 64 + 16L * count) {
			int[] target = new int[(int) span]; Arrays.fill(target, count);
			for (int i = 0; i < count; i++) target[n.keys[i] - from >> 2] = i;
			code.u1(0x41).s64(from).u1(0x6b).u1(0x41).u1(2).u1(0x78).u1(0x0e).u32(target.length); // (what is no multiple of 4 turns into a large number)
			for (int t : target) code.u32(depth(n.next[t], n));
			code.u32(depth(other, n));
			return;
		}
		int v = local("switch", I32);
		code.u1(0x21).u32(v);
		search(n, v, 0, count);
		code.u1(0x0c).u32(depth(other, n));
	}
	/** The keys [from, to): halves until few are left; then each one */
	private void search(Node n, int v, int from, int to) {
		if (to - from > 8) {
			int middle = from + to >>> 1;
			code.u1(0x20).u32(v).u1(0x41).s64(n.keys[middle]).u1(0x48).u1(0x04).u1(0x40); enter(null, false);
			search(n, v, from, middle); code.u1(0x0c).u32(depth(n.next[n.keys.length], n)); leave();
			from = middle; search(n, v, from, to); return;
		}
		for (int i = from; i < to; i++) code.u1(0x20).u32(v).u1(0x41).s64(n.keys[i]).u1(0x46).u1(0x0d).u32(depth(n.next[i], n));
	}

	// ------------------------------------------------------------------ instructions

	/** The operand stack's types: i, l, d, the CPU (c), the memory (m), an int[] (r) or a long[] (f), this (t) */
	private final StringBuilder types = new StringBuilder();
	private void push(char t) { types.append(t); }
	private char pop() { if (types.length() == 0) throw new Unsupported("an empty stack"); char t = types.charAt(types.length() - 1); types.setLength(types.length() - 1); return t; }
	private void pop(char t) { char is = pop(); if (is != t) throw new Unsupported("a " + is + " where a " + t + " should be"); }
	/** compareUnsigned just before an if: its operands stay on the stack for the if */
	private boolean unsigned;

	private Unsupported unknown(String what) { return new Unsupported(what); }
	private int call(String name) { Integer f = player.calls.get(name); if (f == null) throw unknown("no " + name + " in the player"); return f; }
	private int temp(char t, int n) { return local("temp" + t + n, t == 'i' ? I32 : t == 'l' ? I64 : F64); }
	private Out get(int local) { return code.u1(0x20).u32(local); }
	private Out set(int local) { return code.u1(0x21).u32(local); }
	private Out i32(int v) { return code.u1(0x41).s64(v); }
	private void binary(char t, int op) { pop(t); pop(t); code.u1(op); push(t); }
	private void unary(char from, int op, char to) { pop(from); code.u1(op); push(to); }
	private void shift64(int op) { pop('i'); pop('l'); code.u1(0xad).u1(op); push('l'); } // (the count is an int in Java, a long here)
	/**
	 * Pushes the double in local v, or when it is a NaN the PowerPC's NaN as PpcCode.nan makes it: the operand frA's NaN, else
	 * frB's, else frC's (locals a, b, c; -1 for one the instruction does not have), made quiet, else the default NaN. (A
	 * WebAssembly engine, like HotSpot, may give the NaN of either operand.)
	 */
	private void nanOr(int v, int a, int b, int c) {
		get(v);
		code.u1(0x42).s64(0x7ff8000000000000L);
		for (int x : new int[]{c, b, a}) if (x >= 0) { get(x).u1(0xbd); get(x); get(x).u1(0x61).u1(0x1b); } // (x == x: what is there, else x's bits)
		code.u1(0x42).s64(0x0008000000000000L).u1(0x84).u1(0xbf);
		get(v); get(v).u1(0x61).u1(0x1b);
	}

	private byte[] type(char t) {
		switch (t) {
			case 'i': return I32;
			case 'l': return I64;
			case 'd': return F64;
			case 'm': return player.memory;
			case 'r': return array(player.ints);
			case 'f': return array(player.longs);
			default: throw unknown("a local " + t);
		}
	}
	/** (ref null the array of the elements) */
	private static byte[] array(int[] a) { return new Out().u1(0x63).s64(a[2]).toArray(); }

	private void load(char t, int slot) {
		push(t);
		if (t == 't') return; // (this: for its base alone, below)
		if (t == 'c') get(CPU); else get(local("v" + slot, type(t)));
	}
	private void store(int slot) { char t = pop(); if (slot < 2) throw unknown("a parameter set"); slotType.put(slot, t); set(local("v" + slot, type(t))); }
	private final Map<Integer, Character> slotType = new HashMap<>();
	private void aload(int slot) {
		if (slot == 0) { load('t', 0); return; }
		if (slot == 1) { load('c', 1); return; }
		Character t = slotType.get(slot); if (t == null) throw unknown("an object never stored");
		load(t, slot);
	}

	private void instruction(int pc, Node n, boolean outside) {
		int at = codeStart + pc, op = u1(at);
		if (op >= 0x1a && op <= 0x2d) { // iload_0 … aload_3
			int k = op - 0x1a >> 2, slot = op - 0x1a & 3;
			if (k == 4) aload(slot); else if (k == 2) throw unknown("a float"); else load(k == 0 ? 'i' : k == 1 ? 'l' : 'd', slot);
			return;
		}
		if (op >= 0x3b && op <= 0x4e) { store(op - 0x3b & 3); return; } // istore_0 … astore_3
		if (op >= JitClassFile.ICONST_0 - 1 && op <= JitClassFile.ICONST_0 + 5) { i32(op - JitClassFile.ICONST_0); push('i'); return; }
		switch (op) {
			case JitClassFile.NOP: return;
			case JitClassFile.LCONST_0: case JitClassFile.LCONST_1: code.u1(0x42).u1(op - JitClassFile.LCONST_0); push('l'); return;
			case JitClassFile.DCONST_0: case JitClassFile.DCONST_1: f64(op - JitClassFile.DCONST_0); return;
			case JitClassFile.BIPUSH: i32(c[at + 1]); push('i'); return;
			case JitClassFile.SIPUSH: i32(s2(at + 1)); push('i'); return;
			case JitClassFile.LDC: constant(u1(at + 1)); return;
			case JitClassFile.LDC_W: case JitClassFile.LDC2_W: constant(u2(at + 1)); return;
			case JitClassFile.ILOAD: load('i', u1(at + 1)); return;
			case JitClassFile.LLOAD: load('l', u1(at + 1)); return;
			case JitClassFile.DLOAD: load('d', u1(at + 1)); return;
			case JitClassFile.ALOAD: aload(u1(at + 1)); return;
			case JitClassFile.ISTORE: case JitClassFile.LSTORE: case JitClassFile.DSTORE: case JitClassFile.ASTORE: store(u1(at + 1)); return;
			case JitClassFile.IINC: increment(u1(at + 1), c[at + 2]); return;
			case JitClassFile.WIDE: {
				int wide = u1(at + 1), slot = u2(at + 2);
				switch (wide) {
					case JitClassFile.ILOAD: load('i', slot); return;
					case JitClassFile.LLOAD: load('l', slot); return;
					case JitClassFile.DLOAD: load('d', slot); return;
					case JitClassFile.ALOAD: aload(slot); return;
					case JitClassFile.ISTORE: case JitClassFile.LSTORE: case JitClassFile.DSTORE: case JitClassFile.ASTORE: store(slot); return;
					case JitClassFile.IINC: increment(slot, s2(at + 4)); return;
					default: throw unknown("wide " + Integer.toHexString(wide));
				}
			}
			case JitClassFile.IALOAD: pop('i'); pop('r'); code.u1(0xfb).u1(11).u32(player.ints[2]); push('i'); return;
			case JitClassFile.LALOAD: pop('i'); pop('f'); code.u1(0xfb).u1(11).u32(player.longs[2]); push('l'); return;
			case JitClassFile.IASTORE: pop('i'); pop('i'); pop('r'); code.u1(0xfb).u1(14).u32(player.ints[2]); return;
			case JitClassFile.LASTORE: pop('l'); pop('i'); pop('f'); code.u1(0xfb).u1(14).u32(player.longs[2]); return;
			case JitClassFile.POP: { char t = pop(); if (t != 't') code.u1(0x1a); return; }
			case JitClassFile.DUP: { char t = pop(); if (t != 'i') throw unknown("dup of a " + t); push(t); push(t); int x = temp(t, 0); code.u1(0x22).u32(x); get(x); return; }
			case JitClassFile.DUP2: {
				char t = pop(); if (t != 'l' && t != 'd') throw unknown("dup2 of a " + t);
				push(t); push(t); int x = temp(t, 0); code.u1(0x22).u32(x); get(x); return;
			}
			case JitClassFile.IADD: binary('i', 0x6a); return;
			case JitClassFile.ISUB: binary('i', 0x6b); return;
			case JitClassFile.IMUL: binary('i', 0x6c); return;
			case JitClassFile.IAND: binary('i', 0x71); return;
			case JitClassFile.IOR: binary('i', 0x72); return;
			case JitClassFile.IXOR: binary('i', 0x73); return;
			case JitClassFile.ISHL: binary('i', 0x74); return;
			case JitClassFile.ISHR: binary('i', 0x75); return;
			case JitClassFile.IUSHR: binary('i', 0x76); return;
			case JitClassFile.INEG: pop('i'); i32(-1); code.u1(0x73); i32(1); code.u1(0x6a); push('i'); return;
			case JitClassFile.LADD: binary('l', 0x7c); return;
			case JitClassFile.LSUB: binary('l', 0x7d); return;
			case JitClassFile.LMUL: binary('l', 0x7e); return;
			case JitClassFile.LAND: binary('l', 0x83); return;
			case JitClassFile.LOR: binary('l', 0x84); return;
			case JitClassFile.LXOR: binary('l', 0x85); return;
			case JitClassFile.LSHL: shift64(0x86); return;
			case JitClassFile.LSHR: shift64(0x87); return;
			case JitClassFile.LUSHR: shift64(0x88); return;
			case JitClassFile.DADD: binary('d', 0xa0); return;
			case JitClassFile.DSUB: binary('d', 0xa1); return;
			case JitClassFile.DMUL: binary('d', 0xa2); return;
			case JitClassFile.DDIV: binary('d', 0xa3); return;
			case JitClassFile.DNEG: unary('d', 0x9a, 'd'); return;
			case JitClassFile.I2L: unary('i', 0xac, 'l'); return;
			case JitClassFile.L2I: unary('l', 0xa7, 'i'); return;
			case JitClassFile.I2D: unary('i', 0xb7, 'd'); return;
			// (rounding to single and back: the float between them is on the stack as an s)
			case JitClassFile.D2F: unary('d', 0xb6, 's'); return;
			case JitClassFile.F2D: unary('s', 0xbb, 'd'); return;
			case JitClassFile.I2B: unary('i', 0xc0, 'i'); return;
			case JitClassFile.I2S: unary('i', 0xc1, 'i'); return;
			case JitClassFile.DCMPL: { // -1, 0, 1; -1 for a NaN: (a > b) - !(a >= b)
				pop('d'); pop('d'); int a = temp('d', 1), b = temp('d', 2);
				set(b); set(a); get(a); get(b).u1(0x64); get(a); get(b).u1(0x66).u1(0x45).u1(0x6b); push('i'); return;
			}
			case JitClassFile.IRETURN: pop('i'); code.u1(0x0f); return;
			case JitClassFile.GETFIELD: field(u2(at + 1), false); return;
			case JitClassFile.PUTFIELD: field(u2(at + 1), true); return;
			case JitClassFile.INVOKEVIRTUAL: case JitClassFile.INVOKESTATIC: {
				int after = pc + 3;
				invoke(u2(at + 1), outside, after == n.end && n.branch >= JitClassFile.IFEQ && n.branch <= JitClassFile.IFLE);
				return;
			}
			default: throw unknown("instruction " + Integer.toHexString(op));
		}
	}

	private void increment(int slot, int by) { int l = local("v" + slot, I32); get(l); i32(by); code.u1(0x6a); set(l); }
	private void f64(double v) { long bits = Double.doubleToRawLongBits(v); code.u1(0x44); for (int i = 0; i < 8; i++) code.u1((int) (bits >>> 8 * i)); push('d'); }
	private void constant(int index) {
		int at = constants[index];
		switch (u1(at)) {
			case 3: i32(s4(at + 1)); push('i'); return;
			case 5: code.u1(0x42).s64(s8(at + 1)); push('l'); return;
			case 6: f64(Double.longBitsToDouble(s8(at + 1))); return;
			default: throw unknown("constant " + u1(at));
		}
	}
	/** "owner.name" of a field or method */
	private String member(int index) {
		int at = constants[index], name = constants[u2(at + 3)];
		return utf8(u2(constants[u2(at + 1)] + 1)) + "." + utf8(u2(name + 1));
	}
	private String descriptor(int index) { return utf8(u2(constants[u2(constants[index] + 3)] + 3)); }

	private void field(int index, boolean put) {
		String name = member(index);
		if (name.equals("PpcCode.base") && !put) { pop('t'); get(BASE); push('i'); return; }
		if (!name.startsWith("PpcCpu.")) throw unknown(name);
		int[] f = player.fields.get(name.substring(7));
		if (f == null) throw unknown("no " + name + " in the player");
		if (put) { pop('i'); pop('c'); code.u1(0xfb).u1(5).u32(f[0]).u32(f[1]); return; }
		pop('c'); code.u1(0xfb).u1(f[2] != 0 ? 4 : 2).u32(f[0]).u32(f[1]);
		switch (descriptor(index)) {
			case "I": case "Z": push('i'); return;
			case "LM68kMemory;": push('m'); return;
			case "[I": elements(player.ints); push('r'); return;
			case "[J": elements(player.longs); push('f'); return;
			default: throw unknown(name);
		}
	}
	/** A Java array's elements */
	private void elements(int[] a) { code.u1(0xfb).u1(2).u32(a[0]).u32(a[1]); }

	/** A call: the short arithmetic ones as instructions, the others as calls of the player's functions */
	private void invoke(int index, boolean outside, boolean beforeIf) {
		String name = member(index);
		int a = temp('i', 1), b = temp('i', 2), x = temp('i', 3);
		switch (name) {
			case "java/lang/Double.longBitsToDouble": unary('l', 0xbf, 'd'); return;
			case "java/lang/Double.doubleToRawLongBits": unary('d', 0xbd, 'l'); return;
			case "java/lang/Math.sqrt": unary('d', 0x9f, 'd'); return;
			case "java/lang/Integer.rotateLeft": binary('i', 0x77); return;
			case "java/lang/Integer.numberOfLeadingZeros": unary('i', 0x67, 'i'); return;
			case "java/lang/Integer.reverseBytes":
				set(a); get(a); i32(8); code.u1(0x77); i32(0x00ff00ff); code.u1(0x71); get(a); i32(24); code.u1(0x77); i32(0xff00ff00); code.u1(0x71).u1(0x72); return;
			case "java/lang/Integer.compareUnsigned":
				if (beforeIf) { unsigned = true; return; } // (its operands compared by the if)
				pop('i'); set(b); set(a); get(a); get(b).u1(0x4b); get(a); get(b).u1(0x49).u1(0x6b); return;
			case "PpcCode.cmps": case "PpcCode.cmpu": { // (a, b, xer): 8 less, 4 greater, 2 equal; XER's SO
				boolean u = name.endsWith("u");
				pop('i'); pop('i'); set(x); set(b); set(a);
				i32(8); i32(4); i32(2); get(a); get(b).u1(u ? 0x4b : 0x4a).u1(0x1b); get(a); get(b).u1(u ? 0x49 : 0x48).u1(0x1b);
				get(x); i32(31); code.u1(0x76).u1(0x72); return;
			}
			case "PpcCode.cr0": // (v, xer): the same against 0
				pop('i'); set(x); set(a);
				i32(8); i32(4); i32(2); get(a); i32(0); code.u1(0x4a).u1(0x1b); get(a); i32(0); code.u1(0x48).u1(0x1b);
				get(x); i32(31); code.u1(0x76).u1(0x72); return;
			case "PpcCode.slw": case "PpcCode.srw": // (a count of 32 to 63: 0)
				pop('i'); set(b); set(a);
				get(a); get(b).u1(name.endsWith("slw") ? 0x74 : 0x76); i32(0); get(b); i32(32); code.u1(0x71).u1(0x45).u1(0x1b); return;
			case "PpcCode.sraw":
				pop('i'); set(b); set(a);
				get(a); get(b).u1(0x75); get(a); i32(31); code.u1(0x75); get(b); i32(32); code.u1(0x71).u1(0x45).u1(0x1b); return;
			case "PpcCode.srawCa": // a negative number with a 1 among the bits shifted out
				pop('i'); set(b); set(a);
				i32(1); get(b).u1(0x74); i32(1); code.u1(0x6b); i32(-1); get(b); i32(32); code.u1(0x71).u1(0x45).u1(0x1b);
				get(a).u1(0x71); i32(0); code.u1(0x47); get(a); i32(0); code.u1(0x48).u1(0x71); return;
			case "PpcCode.srawiCa": // (s, the mask of the bits shifted out)
				pop('i'); set(b); set(a); get(a); get(b).u1(0x71); i32(0); code.u1(0x47); get(a); i32(0); code.u1(0x48).u1(0x71); return;
			case "PpcCode.divwu": // (by 0: 0)
				pop('i'); set(b); set(a); get(b).u1(0x04).u1(0x7f); get(a); get(b).u1(0x6e).u1(0x05); i32(0); code.u1(0x0b); return;
			case "PpcCode.low": pop('d'); code.u1(0xbd).u1(0xa7); push('i'); return;
			case "PpcCode.fneg": unary('d', 0x9a, 'd'); return;
			case "PpcCode.fabs": unary('d', 0x99, 'd'); return;
			case "PpcCode.fnabs": unary('d', 0x99, 'd'); unary('d', 0x9a, 'd'); return;
			case "PpcCode.mffs": pop('i'); code.u1(0xad).u1(0x42).s64(0xfff8000000000000L).u1(0x84).u1(0xbf); push('d'); return;
			case "PpcCode.fcmp": { // 8 less, 4 greater, 2 equal, 1 for a NaN
				pop('d'); pop('d'); int p = temp('d', 1), q = temp('d', 2);
				set(q); set(p); i32(8); i32(4); i32(2); i32(1); get(p); get(q).u1(0x61).u1(0x1b); get(p); get(q).u1(0x64).u1(0x1b); get(p); get(q).u1(0x63).u1(0x1b);
				push('i'); return;
			}
			// the floating-point arithmetic, with the PowerPC's NaN (nanOr)
			case "PpcCode.fadd": case "PpcCode.fsub": case "PpcCode.fmul": case "PpcCode.fdiv": { // (frA, frB or frC)
				pop('d'); pop('d'); int p = temp('d', 1), q = temp('d', 2), v = temp('d', 3);
				set(q); set(p); get(p); get(q).u1(name.endsWith("add") ? 0xa0 : name.endsWith("sub") ? 0xa1 : name.endsWith("mul") ? 0xa2 : 0xa3); set(v);
				if (name.endsWith("mul")) nanOr(v, p, -1, q); else nanOr(v, p, q, -1);
				push('d'); return;
			}
			case "PpcCode.fsqrt": case "PpcCode.fres": case "PpcCode.frsqrte": { // (frB)
				pop('d'); int q = temp('d', 2), v = temp('d', 3);
				set(q);
				if (name.endsWith("fsqrt")) get(q).u1(0x9f);
				else { code.u1(0x44).u1(0).u1(0).u1(0).u1(0).u1(0).u1(0).u1(0xf0).u1(0x3f); get(q); if (name.endsWith("frsqrte")) code.u1(0x9f); code.u1(0xa3); } // 1.0 / ...
				set(v); nanOr(v, -1, q, -1);
				push('d'); return;
			}
			case "PpcCode.fmadd": case "PpcCode.fmsub": case "PpcCode.fnmadd": case "PpcCode.fnmsub": { // (frA, frC, frB): the player's fma
				pop('d'); pop('d'); pop('d'); int p = temp('d', 1), q = temp('d', 2), r = temp('d', 4), v = temp('d', 3);
				set(q); set(r); set(p);
				get(p); get(r); get(q); if (name.endsWith("sub")) code.u1(0x9a);
				code.u1(0x10).u32(call("PpcHost.fma"));
				if (name.startsWith("PpcCode.fn")) code.u1(0x9a); // (a NaN is not negated: nanOr takes the operands' own)
				set(v); nanOr(v, p, q, r);
				push('d'); return;
			}
			default:
		}
		// the player's: the parameters as they are, this first
		String d = descriptor(index); boolean owned = name.startsWith("PpcCpu.") || name.startsWith("M68kMemory.");
		int close = d.indexOf(')');
		for (int i = close - 1; i > 0; i--) {
			char t = d.charAt(i);
			if (t == ';') { int l = d.lastIndexOf('L', i); String object = d.substring(l, i + 1); pop(object.equals("LPpcCpu;") ? 'c' : object.equals("LM68kMemory;") ? 'm' : '?'); i = l; }
			else pop(t == 'I' || t == 'Z' ? 'i' : t == 'J' ? 'l' : t == 'D' ? 'd' : '?');
		}
		if (owned) pop(name.startsWith("PpcCpu.") ? 'c' : 'm');
		int f = call(name);
		// outside the handler's range an exception goes on out of the region (a native routine's)
		boolean mark = outside && owned; int o = mark ? local("outside", I32) : 0;
		if (mark) { i32(1); set(o); }
		code.u1(0x10).u32(f);
		if (mark) { i32(0); set(o); }
		char r = d.charAt(close + 1);
		if (r != 'V') push(r == 'I' || r == 'Z' ? 'i' : r == 'J' ? 'l' : r == 'D' ? 'd' : '?');
	}
}
