/**
 * Which language and behaviour a stack's scripts were written for (FORMAT-VERSIONING-SPEC-ja.md 6): {@code <compat>} in the
 * stack file. The behaviour of HyperZebra that has to stay as each kind of stack knew it is chosen by this level - never by
 * the version strings (createdByVersion and the rest only answer {@code the version of stack}).
 *
 * <ul>
 * <li>{@code hc1}, {@code hc2}: a stack made by HyperCard 1.x or 2.x (converted when opened). Byte counts of Japanese text are
 *     Shift-JIS's; hc2 also has HyperCard 2.x's slowed part moves while {@code wait} is set and its field line fitting.</li>
 * <li>{@code oxt}: converted from OpenXTalk / LiveCode ({@link OStack#oxtOrigin}): LiveCode's meaning where it differs.</li>
 * <li>{@code hz1}: made in HyperZebra. A change of HyperZebraTalk's meaning (such as {@code and} that stops at false) comes
 *     with a new level, hz2, and only stacks of that level get it.</li>
 * </ul>
 *
 * A file without {@code <compat>} (written before levels existed) gets the level its behaviour had then: oxt for an
 * OpenXTalk stack, hc1/hc2 when it was created by HyperCard 1.x/2.x, else hz1. A level this HyperZebra does not know (a later
 * one's) is kept as written and runs as the nearest level it knows of the same kind; the stack stays writable.
 */
enum StackCompat {
	HC1("hc1"), HC2("hc2"), OXT("oxt"), HZ1("hz1");

	final String id;
	StackCompat(String id) { this.id = id; }

	/** HyperCard's own stacks */
	boolean hyperCard() { return this == HC1 || this == HC2; }

	/** The level named {@code text}, or null when this HyperZebra does not know it. */
	static StackCompat known(String text) {
		if (text == null) return null;
		String t = text.trim().toLowerCase(java.util.Locale.ROOT);
		for (StackCompat c : values()) if (c.id.equals(t)) return c;
		return null;
	}

	/** The level to run a stack of level {@code text} as: the level, or the nearest known one of its kind (hz2 runs as hz1). */
	static StackCompat runAs(String text) {
		StackCompat k = known(text);
		if (k != null) return k;
		String t = text == null ? "" : text.trim().toLowerCase(java.util.Locale.ROOT);
		if (t.startsWith("hc")) return t.startsWith("hc1") ? HC1 : HC2;
		if (t.startsWith("oxt")) return OXT;
		return HZ1;
	}

	/** The level of a stack whose file has no {@code <compat>}: what its behaviour was chosen by before levels existed. */
	static StackCompat derived(OStack st) {
		if (st.oxtOrigin) return OXT;
		String v = st.createdByVersion;
		if (v == null || v.trim().isEmpty()) return HZ1;
		if (v.startsWith("2")) return HC2; // (the test HyperZebra made for its HyperCard 2.x behaviour)
		int major;
		try { major = Integer.parseInt(HZ.hcVersionCode(v).substring(0, 2)); }
		catch (RuntimeException e) { return HZ1; }
		return major < 2 ? HC1 : major < 3 ? HC2 : HZ1;
	}
}
