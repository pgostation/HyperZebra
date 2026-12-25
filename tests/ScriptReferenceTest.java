import java.util.List;

/** The script editor's HyperTalk quick reference (HyperTalkReference data, search and insertion templates). */
public class ScriptReferenceTest {
    static void check(boolean value, String message) {
        if (!value) throw new AssertionError(message);
    }

    public static void main(String[] args) throws Exception {
        // no stack window (headless): the texts follow PCARD.language (International.current)
        PCARD.language = "en";
        List<HyperTalkReference.Entry> all = HyperTalkReference.entries();
        check(all.size() > 350, "reference has its entries: " + all.size());
        int hz = 0;
        for (HyperTalkReference.Entry e : all) {
            if (e.hz) hz++;
            for (String c : e.cats) check(HyperTalkReference.category(c) != null, "unknown category " + c + " of " + e.key);
            check(!e.en.isBlank(), "explanation: " + e.key);
            String t = e.template();
            check(!t.isEmpty(), "template of " + e.key);
            check(t.indexOf('|') < 0 && !t.contains("  ") && t.indexOf('¶') < 0 && t.indexOf('`') < 0, "clean template of " + e.key + ": " + t);
            // brackets survive only as HyperZebra collection literals and indexes
            if (!e.cats.contains("coll")) check(t.indexOf('[') < 0 && t.indexOf(']') < 0, "optional parts dropped in " + e.key + ": " + t);
        }
        // HyperZebra's own entries outnumber HyperCard's now (the 3D space, physics): the marks are read, and HyperCard's stay unmarked
        check(hz > 40 && all.size() - hz > 300, "HyperZebra additions are marked: " + hz + " of " + all.size());
        for (HyperTalkReference.Category c : HyperTalkReference.CATEGORIES)
            check(!HyperTalkReference.search("", c.id, false).isEmpty(), "category has entries: " + c.id);

        // search: the key first, then keys starting with the word, then syntax words, then explanations
        check(HyperTalkReference.search("put", null, false).get(0).key.equals("put"), "put first");
        check(HyperTalkReference.search("TextFont", null, false).get(0).key.equals("textFont"), "case-insensitive key");
        check(HyperTalkReference.search("repeat with", null, false).get(0).key.equals("repeat with"), "two words");
        check(HyperTalkReference.search("colour", null, false).stream().anyMatch(e -> e.key.equals("color")), "English explanation");
        // with the Japanese catalog: the explanations and titles are translated and searched in both languages
        try {
            PCARD.language = "ja";
            for (HyperTalkReference.Entry e : all) check(!e.description().equals(e.en), "Japanese explanation of " + e.key);
            for (HyperTalkReference.Category c : HyperTalkReference.CATEGORIES) check(!c.title().equals(c.en), "Japanese title of " + c.id);
            check(HyperTalkReference.category("prop.field").title().equals("フィールド"), "category title in Japanese");
            check(HyperTalkReference.search("行", null, false).stream().anyMatch(e -> e.key.equals("line")), "Japanese explanation");
            check(HyperTalkReference.search("colour", null, false).stream().anyMatch(e -> e.key.equals("color")), "English explanation in Japanese");
        } finally {
            PCARD.language = "en";
        }
        check(HyperTalkReference.category("prop.field").title().equals("Field"), "category title in English");
        check(HyperTalkReference.search("qqqzzz", null, false).isEmpty(), "no match");
        for (HyperTalkReference.Entry e : HyperTalkReference.search("", null, true)) check(e.hz, "HZ filter: " + e.key);
        for (HyperTalkReference.Entry e : HyperTalkReference.search("", "prop", false))
            check(e.cats.stream().anyMatch(c -> c.startsWith("prop")), "properties hold their sub-categories: " + e.key);
        check(HyperTalkReference.search("", "prop.shape", false).stream().anyMatch(e -> e.key.equals("rect")), "shared property in each object's list");
        check(HyperTalkReference.search("fill", "prop.shape", false).get(0).hz, "shape fill is HyperZebra's");

        // insertion templates
        check(HyperTalkReference.template("put <expr> [into|after|before <container>]").equals("put <expr>"), "optional part dropped");
        check(HyperTalkReference.template("sort lines|items of <container> [by <expr>]").equals("sort lines of <container>"), "first alternative");
        check(HyperTalkReference.template("on mouseEnter|mouseLeave").equals("on mouseEnter\n\nend mouseEnter"), "message handler skeleton");
        check(HyperTalkReference.template("repeat with <var> = <start> to <end> ¶ ¶ end repeat")
                .equals("repeat with <var> = <start> to <end>\n\nend repeat"), "block");
        check(HyperTalkReference.template("matchText(<text>, <pattern> [, <var>, …])").equals("matchText(<text>, <pattern>)"), "optional arguments");
        check(HyperTalkReference.template("put `[1, 2`] into <var>").equals("put [1, 2] into <var>"), "literal brackets");
        check(HyperTalkReference.template("<a> + <b>  <a> - <b>").equals("<a> + <b>"), "first form");
        check(HyperTalkReference.displaySyntax("<a> + <b>  <a> - <b>").equals("<a> + <b>  ·  <a> - <b>"), "forms shown apart");
        int[] ph = HyperTalkReference.firstPlaceholder("<a> <> <b>");
        check(ph != null && ph[0] == 0 && ph[1] == 3, "first placeholder");
        check(HyperTalkReference.firstPlaceholder("the date") == null, "no placeholder");
        // SVG filter markup: alternatives inside quotes end at the quote, tags are not placeholders
        check(HyperTalkReference.template("<feMorphology operator='erode|dilate' radius='<n>'/>").equals("<feMorphology operator='erode' radius='<n>'/>"), "quoted alternative");
        String merge = "<feMerge><feMergeNode in='<name>'/></feMerge>";
        ph = HyperTalkReference.firstPlaceholder(merge);
        check(ph != null && merge.substring(ph[0], ph[1]).equals("<name>"), "tags are skipped: " + merge);
        check(HyperTalkReference.search("feMorphology", "prop.shape", false).get(0).key.equals("feMorphology"), "SVG primitives under shapes");
        check(HyperTalkReference.search("speak", null, false).get(0).key.equals("speak"), "speak");

        // looking up the word at the caret
        check(HyperTalkReference.knows("mouseUp") && HyperTalkReference.knows("textfont") && HyperTalkReference.knows("hilight"), "known words");
        check(!HyperTalkReference.knows("myHandler42") && !HyperTalkReference.knows(" "), "unknown words");
        check(!HyperTalkReference.knows("the") && !HyperTalkReference.knows("of"), "glue words keep the last search");
        System.out.println("ScriptReferenceTest: OK (" + all.size() + " entries, " + hz + " HyperZebra)");
    }
}
