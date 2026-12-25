import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * Save data apart from the stack (SAVE-INSPECT-SPEC-ja.md §3): a game's values in slots that outlive the stack's file - a
 * new version of the stack, the stack moved, a new web export - and a stack that never writes itself (keepChanges false).
 * <pre>
 *   the savedValue of "best"          a value of the slot in use ("" when none); set the savedValue of "best" to 1200
 *   the saveData                      all the slot's values (a dictionary); set the saveData to tArray
 *   the saveSlot                      the slot in use (1 unless set); set the saveSlot to "2"
 *   the saveSlots                     the slots there are, a line each: name,saved (seconds),version (newest first)
 *   delete save slot "2"              copy save slot "1" to "2"           save game (now)
 *   the saveId / saveVersion of this stack                               on saveDataUpgrade oldVersion (to the stack)
 * </pre>
 * The slot is kept in memory and written at most once a second after a change ({@link #flushIfDue}: the desktop's autosave
 * thread, the player's loop), at once by save game, on another slot, and when the stack closes or the page is hidden. A slot
 * is JSON: {"format":1,"version":n,"saved":seconds,"values":{name:value}}; a value that is an array is kept as JSON too. Where:
 * the host (UiHost.readSaveSlot…): files under HyperZebra's own folder (written aside and renamed, the one before kept as
 * .bak), the browser's IndexedDB in the web player. Beside the slots, under a name no slot can have, the lines of dialogues
 * read so far ({@link #read}, for the dialogueSkip: DIALOGUE-SPEC-ja.md §7).
 */
final class SaveData {
	private SaveData(){}

	static final int FORMAT = 1;
	/** The most one slot may hold (its JSON) */
	static final int MAX_BYTES = 1_000_000;

	private static OStack owner;
	private static String slot = "1";
	/** lower-case name → {name as written, value} */
	private static LinkedHashMap<String, String[]> values = new LinkedHashMap<>();
	private static boolean dirty;
	private static long dirtyAt;
	/** The version of the slot read (0: none yet) */
	private static int slotVersion;

	// ================================================================== the stack's save

	/** The stack's save id: its own, else one made from its name (the same whenever the name is; kept in the stack from then on) */
	static String saveId(OStack st) {
		if (st.saveId != null && !st.saveId.isEmpty()) return st.saveId;
		String id = idOf(st);
		st.saveId = id;
		st.changed = true; // (kept when the stack is written: the author may rename the stack later)
		return id;
	}
	/** The save id saveId gives, not kept in the stack (a look from outside: hz mcp's save data tools) */
	static String idOf(OStack st) {
		if (st.saveId != null && !st.saveId.isEmpty()) return st.saveId;
		String name = st.name == null ? "" : st.name.trim();
		StringBuilder b = new StringBuilder();
		for (char c : name.toCharArray()) if (Character.isLetterOrDigit(c) && c < 128) b.append(Character.toLowerCase(c));
		return (b.length() == 0 ? "stack" : b.length() > 24 ? b.substring(0, 24) : b.toString()) + "-" + Integer.toHexString(name.hashCode());
	}
	/** The slot the stack's scripts use now ("1" until they choose one) */
	static synchronized String slotOf(OStack st) { return owner == st ? slot : "1"; }
	private static final java.util.regex.Pattern WORDS = java.util.regex.Pattern.compile("(?i)\\b(savedValue|saveData|saveSlots?|dialogueSkip)\\b|\\bsave\\s+game\\b|\\[\\s*once\\s*\\]");
	private static final java.util.regex.Pattern SKIPS = java.util.regex.Pattern.compile("(?i)\\bdialogueSkip\\b");
	/** Whether the stack's scripts use the save data (the cards read so far, their parts, the backgrounds, templates) */
	static boolean usedBy(OStack st) { return says(st, WORDS); }
	private static boolean says(OStack st, java.util.regex.Pattern words) {
		List<OObject> all = new ArrayList<>();
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); all.addAll(bg.sprites); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); all.addAll(cd.sprites); }
		all.addAll(st.behaviors);
		for (OObject o : all) if (o != null && o.scriptList != null && words.matcher(String.join("\n", o.scriptList)).find()) return true;
		return false;
	}
	/** Its saveId fixed in the stack (an export: the copy keeps the same saves even if its file is named otherwise) */
	static void fixSaveId(OStack st) {
		if (st.saveId != null && !st.saveId.isEmpty() || !usedBy(st)) return;
		saveId(st);
		st.userEdited = true; // (written even when the stack keeps no changes of itself: the author's export)
	}
	static int saveVersion(OStack st) { return st.saveVersion > 0 ? st.saveVersion : 1; }

	/** The stack in use: its slot read (another stack's written first) */
	private static void ensure() throws xTalkException {
		OStack st = HZ.stack();
		if (st == null) throw new xTalkException("There is no stack");
		if (owner == st) return;
		flush();
		owner = st;
		slot = "1";
		load();
		UiHost.get().saveDataUsed(saveId(st)); // (the page's Save Data panel, §3.3)
	}

	private static void load() {
		values = new LinkedHashMap<>();
		slotVersion = 0;
		dirty = false;
		String json = UiHost.get().readSaveSlot(saveId(owner), slot);
		if (json == null || json.isEmpty()) return;
		try {
			Object o = Json.parse(json);
			if (!(o instanceof Map<?, ?> m)) return;
			Object v = m.get("version");
			slotVersion = v instanceof Number n ? n.intValue() : 1;
			Object vals = m.get("values");
			if (vals instanceof Map<?, ?> vm)
				for (Map.Entry<?, ?> e : vm.entrySet()) values.put(String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), new String[]{String.valueOf(e.getKey()), Json.toTalk(e.getValue())});
		} catch (RuntimeException e) { System.err.println("A save slot could not be read: " + e.getMessage()); }
		// an older version's slot: the stack's scripts bring it up to date (after the handler that read it)
		if (slotVersion > 0 && slotVersion < saveVersion(owner)) {
			try { TTalk.CallMessage("saveDataUpgrade", Integer.toString(slotVersion), owner, false, false); } catch (RuntimeException e) { }
		}
	}

	private static String json() {
		StringBuilder b = new StringBuilder("{\"format\":").append(FORMAT).append(",\"version\":").append(saveVersion(owner))
			.append(",\"saved\":").append(System.currentTimeMillis() / 1000).append(",\"values\":{");
		boolean first = true;
		for (String[] nv : values.values()) {
			if (!first) b.append(',');
			first = false;
			Json.string(b, nv[0]);
			b.append(':');
			Json.fromTalk(b, nv[1]);
		}
		return b.append("}}").toString();
	}

	/** Writes the slot now when it changed; the result: "" or why not */
	static synchronized String flush() {
		if (owner == null || !dirty) return "";
		String text = json();
		if (text.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return "The save slot is larger than 1 MB";
		if (!UiHost.get().writeSaveSlot(saveId(owner), slot, text)) return "The save slot could not be written";
		dirty = false;
		slotVersion = saveVersion(owner);
		return "";
	}
	/** A second after the last change, written (the autosave's beat) */
	static synchronized void flushIfDue() {
		if (readDirty && keepsRead && System.currentTimeMillis() - readAt >= 1000) flushRead();
		if (dirty && System.currentTimeMillis() - dirtyAt >= 1000) flush();
	}
	/** The stack closes (or the page is hidden): written, and forgotten when it is that stack */
	static synchronized void closing(OStack st) {
		if (readOwner != null && (st == null || readOwner == st)) {
			if (readDirty && (keepsRead || says(readOwner, SKIPS))) { keepsRead = true; flushRead(); }
			if (st != null) readOwner = null;
		}
		if (owner == null || st != null && owner != st) return;
		flush();
		if (st != null) owner = null;
	}

	private static void changed() { if (!dirty) dirtyAt = System.currentTimeMillis(); dirty = true; }

	// ================================================================== the lines of dialogues read (DIALOGUE-SPEC-ja.md §7)

	/** The name they are kept under beside the slots (no slot's: slotName) */
	private static final String READ = ".read";
	/** The most lines kept */
	private static final int MOST_READ = 80_000;
	private static OStack readOwner;
	/** The lines (DialogueScript.print), in the order they were read */
	private static final java.util.LinkedHashSet<String> read = new java.util.LinkedHashSet<>();
	private static boolean readDirty;
	/** Something asks for them: a stack whose scripts never say dialogueSkip leaves no file */
	private static boolean keepsRead;
	private static long readAt;

	private static void ensureRead() {
		OStack st = HZ.stack();
		if (st == readOwner) return;
		if (readOwner != null && readDirty && keepsRead) flushRead();
		readOwner = st;
		read.clear();
		readDirty = false;
		keepsRead = st != null && says(st, SKIPS);
		if (st == null) return;
		String json = UiHost.get().readSaveSlot(idOf(st), READ);
		if (json == null || json.isEmpty()) return;
		try {
			if (Json.parse(json) instanceof Map<?, ?> m && m.get("read") instanceof String all)
				for (int i = 0; i + 11 <= all.length(); i += 11) read.add(all.substring(i, i + 11));
		} catch (RuntimeException e) { /* (they are marked again as they are read) */ }
	}
	private static void flushRead() {
		StringBuilder b = new StringBuilder("{\"format\":").append(FORMAT).append(",\"read\":\"");
		for (String r : read) b.append(r);
		if (UiHost.get().writeSaveSlot(idOf(readOwner), READ, b.append("\"}").toString())) readDirty = false;
		else readAt = System.currentTimeMillis() + 60_000; // (no room: not every second)
	}
	/** Whether the line was read, in any slot and any run of the game */
	static synchronized boolean wasRead(String print) { ensureRead(); return read.contains(print); }
	static synchronized void read(String print) {
		ensureRead();
		if (readOwner == null || read.size() >= MOST_READ || !read.add(print)) return;
		if (!readDirty) readAt = System.currentTimeMillis();
		readDirty = true;
	}
	/** The dialogueSkip is asked for or set: what was read is kept from now on */
	static synchronized void keepRead() { ensureRead(); keepsRead = true; }

	/** The slots a save id has */
	private static List<String> slots(String id) {
		List<String> names = new ArrayList<>();
		for (String s : UiHost.get().saveSlotNames(id)) if (!s.startsWith(".")) names.add(s);
		return names;
	}

	// ================================================================== the words

	/** the savedValue of name, the saveData, the saveSlot, the saveSlots: null when the name is not one */
	static synchronized String function(String name, String[] p) throws xTalkException {
		switch (name) {
			case "savedvalue": {
				if (p == null || p.length < 1 || p[0].trim().isEmpty()) throw new xTalkException("{0} needs a name", "savedValue");
				ensure();
				String[] nv = values.get(p[0].trim().toLowerCase(Locale.ROOT));
				return nv == null ? "" : nv[1];
			}
			case "savedata": {
				ensure();
				LinkedHashMap<String, String> d = new LinkedHashMap<>();
				for (String[] nv : values.values()) d.put(nv[0], nv[1]);
				return TalkCollection.encodeDictionary(d);
			}
			case "saveslot": ensure(); return slot;
			case "saveslots": {
				ensure();
				flush(); // (the one in use is in the list with its time)
				List<String[]> rows = new ArrayList<>();
				for (String s : slots(saveId(owner))) {
					String json = UiHost.get().readSaveSlot(saveId(owner), s);
					long saved = 0; int version = 1;
					try {
						Object o = json == null ? null : Json.parse(json);
						if (o instanceof Map<?, ?> m) {
							if (m.get("saved") instanceof Number n) saved = n.longValue();
							if (m.get("version") instanceof Number n) version = n.intValue();
						}
					} catch (RuntimeException e) { }
					rows.add(new String[]{s, Long.toString(saved == 0 ? 0 : shownSeconds(saved)), Integer.toString(version)});
				}
				rows.sort((a, b) -> Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
				StringBuilder b = new StringBuilder();
				for (String[] r : rows) b.append(b.length() > 0 ? "\n" : "").append(r[0]).append(',').append(r[1]).append(',').append(r[2]);
				return b.toString();
			}
		}
		return null;
	}
	/** A slot's time (seconds since 1970, UTC, as the file keeps it) as the seconds gives a time: local, since 1904, so it
	 *  compares with the seconds and convert takes it */
	static long shownSeconds(long unixSeconds) {
		java.util.Calendar cal = java.util.Calendar.getInstance();
		cal.setTimeInMillis(unixSeconds * 1000L + UiHost.get().toolbox68kProgramClockSeconds() * 1000L);
		return HCDateTime.toMacSeconds(cal);
	}

	static synchronized void setValue(String name, String value) throws xTalkException {
		String n = name.trim();
		if (n.isEmpty()) throw new xTalkException("{0} needs a name", "savedValue");
		ensure();
		String k = n.toLowerCase(Locale.ROOT);
		String[] was = values.get(k);
		if (value.isEmpty()) { if (was != null) { values.remove(k); changed(); } return; }
		if (was != null && was[1].equals(value)) return;
		values.put(k, new String[]{was != null ? was[0] : n, value});
		changed();
	}
	static synchronized void setAll(String value) throws xTalkException {
		ensure();
		LinkedHashMap<String, String[]> now = new LinkedHashMap<>();
		if (value != null && !value.isEmpty()) {
			if (!TalkCollection.isCollection(value)) throw new xTalkException("{0} needs an array", "saveData");
			TalkCollection c = TalkCollection.decode(value);
			if (c.isArray()) { List<String> items = c.arrayItems(); for (int i = 0; i < items.size(); i++) now.put(Integer.toString(i + 1), new String[]{Integer.toString(i + 1), items.get(i)}); }
			else for (Map.Entry<String, String> e : c.entries.entrySet()) if (!e.getValue().isEmpty()) now.put(e.getKey().toLowerCase(Locale.ROOT), new String[]{e.getKey(), e.getValue()});
		}
		values = now;
		changed();
	}
	static synchronized void setSlot(String name) throws xTalkException {
		String n = slotName(name);
		ensure();
		if (n.equals(slot)) return;
		flush();
		slot = n;
		load();
	}
	static synchronized String save() throws xTalkException { ensure(); return flush(); }
	static synchronized void deleteSlot(String name) throws xTalkException {
		String n = slotName(name);
		ensure();
		UiHost.get().deleteSaveSlot(saveId(owner), n);
		if (n.equals(slot)) { values = new LinkedHashMap<>(); dirty = false; slotVersion = 0; }
	}
	static synchronized void copySlot(String from, String to) throws xTalkException {
		String a = slotName(from), b = slotName(to);
		ensure();
		if (a.equals(slot)) flush();
		String json = UiHost.get().readSaveSlot(saveId(owner), a);
		if (json == null) throw new xTalkException("No such save slot: {0}", a);
		if (!UiHost.get().writeSaveSlot(saveId(owner), b, json)) throw new xTalkException("The save slot could not be written");
		if (b.equals(slot)) load();
	}
	/** A slot's name: letters, digits, spaces, - and _, at most 40 */
	static String slotName(String name) throws xTalkException {
		String n = name == null ? "" : name.trim();
		if (n.isEmpty() || n.length() > 40) throw new xTalkException("A save slot's name is 1 to 40 letters, digits, spaces, - or _: {0}", n);
		for (char c : n.toCharArray()) if (!(Character.isLetterOrDigit(c) || c == ' ' || c == '-' || c == '_')) throw new xTalkException("A save slot's name is 1 to 40 letters, digits, spaces, - or _: {0}", n);
		return n;
	}

	// ================================================================== for the Save Data window and the page's panel (§3.3)

	/** The slots of a save id: {name, saved (seconds), version, bytes}, newest first */
	static List<String[]> slotsOf(String id) {
		flushOwner(id);
		List<String[]> rows = new ArrayList<>();
		for (String s : slots(id)) {
			String json = UiHost.get().readSaveSlot(id, s);
			long saved = 0; int version = 1;
			try {
				Object o = json == null ? null : Json.parse(json);
				if (o instanceof Map<?, ?> m) {
					if (m.get("saved") instanceof Number n) saved = n.longValue();
					if (m.get("version") instanceof Number n) version = n.intValue();
				}
			} catch (RuntimeException e) { }
			rows.add(new String[]{s, Long.toString(saved), Integer.toString(version), Integer.toString(json == null ? 0 : json.getBytes(StandardCharsets.UTF_8).length)});
		}
		rows.sort((a, b) -> Long.compare(Long.parseLong(b[1]), Long.parseLong(a[1])));
		return rows;
	}
	/** The slot in use written first when it is that save id's */
	private static synchronized void flushOwner(String id) { if (owner != null && saveId(owner).equals(id)) flush(); }

	/** A slot's JSON as a file holds it (export), or null */
	static String exportSlot(String id, String slot) { flushOwner(id); return UiHost.get().readSaveSlot(id, slot); }

	/** A slot from a file (import): checked to be a slot's JSON (and not over 1 MB); the one in use read again; "" or why not */
	static synchronized String importSlot(String id, String slot, String json) {
		try { slotName(slot); } catch (xTalkException e) { return e.getMessage(); }
		if (json == null || json.getBytes(StandardCharsets.UTF_8).length > MAX_BYTES) return "The save slot is larger than 1 MB";
		try {
			Object o = Json.parse(json);
			if (!(o instanceof Map<?, ?> m) || !(m.get("values") instanceof Map)) return "This is not a save slot";
		} catch (RuntimeException e) { return "This is not a save slot"; }
		if (!UiHost.get().writeSaveSlot(id, slot, json)) return "The save slot could not be written";
		changedOutside(id, slot);
		return "";
	}
	/** A slot deleted from outside the stack (the window, the page) */
	static synchronized boolean deleteOutside(String id, String slot) {
		boolean was = UiHost.get().deleteSaveSlot(id, slot);
		changedOutside(id, slot);
		return was;
	}
	/** A slot changed from outside: the one in use is read again (its unsaved changes are the outside's to replace) */
	static synchronized void changedOutside(String id, String slot) {
		if (owner != null && saveId(owner).equals(id) && SaveData.slot.equals(slot)) load();
	}
	/** The save id of the stack in use, made when needed (the Save Data window) */
	static String currentSaveId() { OStack st = HZ.stack(); return st == null ? null : saveId(st); }

	/** Forget the stack's save in memory (tests) */
	static synchronized void reset() { readOwner = null; read.clear(); readDirty = false; owner = null; slot = "1"; values = new LinkedHashMap<>(); dirty = false; }

	// ================================================================== the files (the desktop's and the headless player's)

	/** Save slots as files: <root>/<saveId>/<slot>.json, written aside and renamed, the one before kept as .bak */
	static final class Files {
		private Files(){}
		/** -Dhz.saves.dir, else HyperZebra's own folder of this account (as AppPaths.platformDirectory) + Saves */
		static File root() {
			String own = System.getProperty("hz.saves.dir");
			if (own != null && !own.isBlank()) return new File(own);
			String os = System.getProperty("os.name", "").toLowerCase(Locale.ROOT);
			File home = new File(System.getProperty("user.home", "."));
			File base = os.contains("windows") ? new File(new File(home, "AppData" + File.separator + "Local"), "HyperZebra")
				: os.contains("linux") ? new File(new File(home, ".local" + File.separator + "state"), "HyperZebra")
				: new File(new File(home, "Library" + File.separator + "Application Support"), "HyperZebra");
			return new File(base, "Saves");
		}
		private static File folder(String id) { return new File(root(), safe(id)); }
		private static String safe(String s) {
			StringBuilder b = new StringBuilder();
			for (char c : s.toCharArray()) {
				if (c < 128 && Character.isLetterOrDigit(c) || c == '-' || c == '_') b.append(c);
				else if (c == ' ') b.append('+');
				else { String h = Integer.toHexString(c); b.append('%'); for (int i = h.length(); i < 4; i++) b.append('0'); b.append(h); }
			}
			return b.toString();
		}
		private static String unsafe(String s) {
			StringBuilder b = new StringBuilder();
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				if (c == '+') b.append(' ');
				else if (c == '%' && i + 4 < s.length()) { b.append((char) Integer.parseInt(s.substring(i + 1, i + 5), 16)); i += 4; }
				else b.append(c);
			}
			return b.toString();
		}
		static String read(String id, String slot) {
			File f = new File(folder(id), safe(slot) + ".json");
			for (File x : new File[]{f, new File(f.getPath() + ".bak")}) {
				try {
					if (!x.isFile()) continue;
					String t;
					try (java.io.FileInputStream in = new java.io.FileInputStream(x)) { t = new String(in.readAllBytes(), StandardCharsets.UTF_8); }
					Json.parse(t); // (a torn or broken file: the one before)
					return t;
				} catch (Exception e) { }
			}
			return null;
		}
		/** Written to .tmp, the old one made the .bak, the .tmp put in its place */
		static boolean write(String id, String slot, String json) {
			try {
				File dir = folder(id);
				if (!dir.isDirectory() && !dir.mkdirs()) return false;
				File f = new File(dir, safe(slot) + ".json"), tmp = new File(dir, safe(slot) + ".json.tmp"), bak = new File(dir, safe(slot) + ".json.bak");
				try (java.io.FileOutputStream out = new java.io.FileOutputStream(tmp)) { out.write(json.getBytes(StandardCharsets.UTF_8)); }
				if (writeHook != null) writeHook.run(); // (tests: a write broken off here leaves the slot as it was)
				if (f.isFile()) { if (bak.exists() && !bak.delete()) return false; if (!f.renameTo(bak)) return false; }
				if (!tmp.renameTo(f)) return false;
				return true;
			} catch (Exception e) { return false; }
		}
		static boolean delete(String id, String slot) {
			File dir = folder(id);
			boolean any = false;
			for (String end : new String[]{".json", ".json.bak", ".json.tmp"}) { File f = new File(dir, safe(slot) + end); if (f.exists()) any |= f.delete(); }
			return any;
		}
		static String[] names(String id) {
			String[] list = folder(id).list();
			if (list == null) return new String[0];
			List<String> out = new ArrayList<>();
			for (String n : list) if (n.endsWith(".json")) out.add(unsafe(n.substring(0, n.length() - 5)));
			return out.toArray(new String[0]);
		}
		/** Tests: run between writing the new slot aside and putting it in place */
		static volatile Runnable writeHook;
	}

	// ================================================================== JSON (the slot's form)

	static final class Json {
		private Json(){}
		static void string(StringBuilder b, String s) {
			b.append('"');
			for (int i = 0; i < s.length(); i++) {
				char c = s.charAt(i);
				switch (c) {
					case '"': b.append("\\\""); break;
					case '\\': b.append("\\\\"); break;
					case '\n': b.append("\\n"); break;
					case '\r': b.append("\\r"); break;
					case '\t': b.append("\\t"); break;
					default: if (c < 0x20) { String h = Integer.toHexString(c); b.append("\\u"); for (int z = h.length(); z < 4; z++) b.append((char) 48); b.append(h); } else b.append(c);
				}
			}
			b.append('"');
		}
		/** A HyperZebraTalk value as JSON: an array or a dictionary as one (their elements too), else a string */
		static void fromTalk(StringBuilder b, String v) {
			if (TalkCollection.isCollection(v)) {
				try {
					TalkCollection c = TalkCollection.decode(v);
					if (c.isArray()) {
						b.append('[');
						List<String> items = c.arrayItems();
						for (int i = 0; i < items.size(); i++) { if (i > 0) b.append(','); fromTalk(b, items.get(i)); }
						b.append(']');
					} else {
						b.append('{');
						boolean first = true;
						for (Map.Entry<String, String> e : c.entries.entrySet()) { if (!first) b.append(','); first = false; string(b, e.getKey()); b.append(':'); fromTalk(b, e.getValue()); }
						b.append('}');
					}
					return;
				} catch (xTalkException e) { }
			}
			string(b, v);
		}
		/** JSON back to a HyperZebraTalk value */
		static String toTalk(Object o) {
			if (o instanceof List<?> l) { List<String> items = new ArrayList<>(); for (Object x : l) items.add(toTalk(x)); return TalkCollection.encodeArray(items); }
			if (o instanceof Map<?, ?> m) { LinkedHashMap<String, String> d = new LinkedHashMap<>(); for (Map.Entry<?, ?> e : m.entrySet()) d.put(String.valueOf(e.getKey()), toTalk(e.getValue())); return TalkCollection.encodeDictionary(d); }
			if (o instanceof Double dv && dv == Math.rint(dv) && Math.abs(dv) < 1e15) return Long.toString(dv.longValue());
			return o == null ? "" : String.valueOf(o);
		}
		static Object parse(String s) { int[] at = {0}; Object o = value(s, at); skip(s, at); if (at[0] != s.length()) throw new IllegalArgumentException("JSON: more after the value"); return o; }
		private static void skip(String s, int[] at) { while (at[0] < s.length() && Character.isWhitespace(s.charAt(at[0]))) at[0]++; }
		private static Object value(String s, int[] at) {
			skip(s, at);
			if (at[0] >= s.length()) throw new IllegalArgumentException("JSON: no value");
			char c = s.charAt(at[0]);
			if (c == '{') {
				at[0]++;
				LinkedHashMap<String, Object> m = new LinkedHashMap<>();
				skip(s, at);
				if (at[0] < s.length() && s.charAt(at[0]) == '}') { at[0]++; return m; }
				while (true) {
					skip(s, at);
					String k = str(s, at);
					skip(s, at);
					expect(s, at, ':');
					m.put(k, value(s, at));
					skip(s, at);
					if (at[0] < s.length() && s.charAt(at[0]) == ',') { at[0]++; continue; }
					expect(s, at, '}');
					return m;
				}
			}
			if (c == '[') {
				at[0]++;
				List<Object> l = new ArrayList<>();
				skip(s, at);
				if (at[0] < s.length() && s.charAt(at[0]) == ']') { at[0]++; return l; }
				while (true) {
					l.add(value(s, at));
					skip(s, at);
					if (at[0] < s.length() && s.charAt(at[0]) == ',') { at[0]++; continue; }
					expect(s, at, ']');
					return l;
				}
			}
			if (c == '"') return str(s, at);
			if (s.startsWith("true", at[0])) { at[0] += 4; return Boolean.TRUE; }
			if (s.startsWith("false", at[0])) { at[0] += 5; return Boolean.FALSE; }
			if (s.startsWith("null", at[0])) { at[0] += 4; return null; }
			int start = at[0];
			while (at[0] < s.length() && "+-0123456789.eE".indexOf(s.charAt(at[0])) >= 0) at[0]++;
			if (start == at[0]) throw new IllegalArgumentException("JSON: unexpected " + c);
			return Double.parseDouble(s.substring(start, at[0]));
		}
		private static void expect(String s, int[] at, char c) { if (at[0] >= s.length() || s.charAt(at[0]) != c) throw new IllegalArgumentException("JSON: expected " + c); at[0]++; }
		private static String str(String s, int[] at) {
			expect(s, at, '"');
			StringBuilder b = new StringBuilder();
			while (at[0] < s.length()) {
				char c = s.charAt(at[0]++);
				if (c == '"') return b.toString();
				if (c != '\\') { b.append(c); continue; }
				char e = s.charAt(at[0]++);
				switch (e) {
					case 'n': b.append('\n'); break;
					case 'r': b.append('\r'); break;
					case 't': b.append('\t'); break;
					case 'b': b.append('\b'); break;
					case 'f': b.append('\f'); break;
					case 'u': b.append((char) Integer.parseInt(s.substring(at[0], at[0] + 4), 16)); at[0] += 4; break;
					default: b.append(e);
				}
			}
			throw new IllegalArgumentException("JSON: a string without its end");
		}
	}
}
