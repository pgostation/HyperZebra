import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * HyperTalk outside HyperZebra: a stack's scripts folder (ScriptFolder: files, hzscripts.json, both directions,
 * conflicts, linking again) and the language server over it (HyperTalkLanguageServer: diagnostics with the stack's
 * names, completion of the stack's objects, argument hints, hover, outline, definition, references, formatting, and the
 * stdio framing). Headless; everything it writes is under a temporary folder.
 */
public class HyperTalkLanguageServerTest {
    static void check(boolean ok, String label) { if (!ok) throw new AssertionError(label); }

    static Path tmp;
    static OStack stack;
    static OCard intro, quiz;
    static OBackground bg;
    static OButton ok;

    static void add(OCardBase owner, OObject part) {
        owner.partsList.add(part);
        if (part instanceof OButton) owner.btnList.add((OButton) part);
        else owner.fldList.add((OField) part);
    }

    static void build() throws Exception {
        Path stackDir = tmp.resolve("Quiz.hzb");
        Files.createDirectories(stackDir);
        stack = new OStack(PCARD.pc);
        stack.name = "Quiz";
        stack.path = stackDir.resolve("_stack.xml").toString();
        stack.scriptList = new ArrayList<String>();
        stack.setScript("on openStack\n  show menuBar\nend openStack\n\nfunction double n\n  return n*2\nend double");
        bg = new OBackground(stack);
        bg.id = 10;
        bg.name = "Common";
        stack.bgCacheList.add(bg);
        intro = new OCard(stack);
        intro.id = 20;
        intro.name = "Intro";
        intro.bg = bg;
        intro.bgid = 10;
        stack.AddNewCard(intro.id);
        stack.curCard = intro;
        quiz = new OCard(stack);
        quiz.id = 21;
        quiz.name = "Quiz";
        quiz.bg = bg;
        quiz.bgid = 10;
        stack.AddNewCard(quiz.id);
        intro.setScript("on checkAnswer a, b\n  answer a\nend checkAnswer");
        ok = new OButton(intro, 3);
        ok.name = "OK";
        add(intro, ok);
        ok.setScript("on mouseUp\n  checkAnswer 1, 2\nend mouseUp");
        OField f = new OField(intro, 4);
        f.name = "Score";
        add(intro, f);
        quiz.setScript("");
    }

    static Path folder() { return tmp.resolve("Quiz Scripts"); }

    static void folderSync() throws Exception {
        ScriptFolder sf = ScriptFolder.link(stack);
        sf.stop(); // the test drives sync() itself
        check(sf.folder.equals(folder().toAbsolutePath().normalize()), "folder beside the stack: " + sf.folder);
        Path stackFile = folder().resolve("stack.hts");
        Path card = folder().resolve("cards/0001 Intro/card.hts");
        Path button = folder().resolve("cards/0001 Intro/button 3 OK.hts");
        check(Files.isRegularFile(stackFile) && Files.isRegularFile(card) && Files.isRegularFile(button), "files written");
        check(!Files.exists(folder().resolve("cards/0002 Quiz")), "an empty card script has no file");
        check(Files.readString(button).equals("on mouseUp\n  checkAnswer 1, 2\nend mouseUp"), "button text exact");
        Object manifest = LspJson.parse(Files.readString(folder().resolve("hzscripts.json")));
        check("hyperzebra-scripts".equals(LspJson.str(manifest, "format")), "manifest format");
        check(LspJson.list(manifest, "scripts").size() == 3, "three scripts: " + LspJson.list(manifest, "scripts").size());
        check(LspJson.list(manifest, "cards").size() == 2, "both cards listed");
        check(LspJson.str(LspJson.map(manifest, "server"), "main").equals("HyperTalkLanguageServer"), "server entry");

        // the file changed: it comes into the object
        Files.writeString(button, "on mouseUp\n  checkAnswer 3, 4\nend mouseUp");
        sf.sync();
        check(sf.imported == 1 && String.join("\n", ok.scriptList).contains("checkAnswer 3, 4"), "file → object");
        // the object changed: it goes to the file
        ok.setScript("on mouseUp\n  checkAnswer 5, 6\nend mouseUp");
        sf.sync();
        check(sf.written == 1 && Files.readString(button).contains("5, 6"), "object → file");
        // both: the stack's text stays, the file's is kept beside it
        ok.setScript("on mouseUp\n  beep\nend mouseUp");
        Files.writeString(button, "on mouseUp\n  checkAnswer 7, 8\nend mouseUp");
        sf.sync();
        check(sf.conflicts == 1 && Files.readString(button).contains("beep"), "conflict keeps the stack's");
        check(Files.readString(folder().resolve("cards/0001 Intro/button 3 OK.hts.conflict")).contains("7, 8"), "conflict file");
        ok.setScript("on mouseUp\n  checkAnswer 1, 2\nend mouseUp");
        sf.sync();
        // a new script gets a file
        quiz.setScript("on openCard\n  put double(2) into card field \"Score\" of card \"Intro\"\nend openCard");
        sf.sync();
        check(Files.isRegularFile(folder().resolve("cards/0002 Quiz/card.hts")), "new script → new file");

        // closed, then edited outside, then opened again: the edit comes in
        ScriptFolder.stackClosed(stack);
        check(ScriptFolder.of(stack) == null, "unlinked");
        Files.writeString(card, "on checkAnswer a, b\n  answer a && b\nend checkAnswer");
        ScriptFolder.stackOpened(stack);
        ScriptFolder again = ScriptFolder.of(stack);
        check(again != null, "linked again on open");
        again.stop();
        check(String.join("\n", intro.scriptList).contains("a && b"), "edit while closed came in");
    }

    /** A stack in the text form for git: its own folder is linked (no "Scripts" folder), files saved there come in (CRLF
     *  too, and a new file for an object with no script), the stack's changes are left for its save to write */
    static void textFormSync() throws Exception {
        Path text = tmp.resolve("Text.hzb");
        Files.createDirectories(text.resolve("cards/20"));
        Files.writeString(text.resolve("hzstack.txt"), "hyperzebra-stack-text 1\n");
        OStack t = new OStack(PCARD.pc);
        t.name = "Text";
        t.path = text.resolve("_stack.xml").toString();
        t.scriptList = new ArrayList<String>();
        t.setScript("on openStack\n  beep\nend openStack");
        OBackground b = new OBackground(t);
        b.id = 10;
        t.bgCacheList.add(b);
        OCard c = new OCard(t);
        c.id = 20; c.bg = b; c.bgid = 10;
        t.AddNewCard(c.id);
        t.curCard = c;
        c.setScript("on openCard\n  beep\nend openCard");
        OButton btn = new OButton(c, 3);
        add(c, btn);
        btn.setScript("on mouseUp\n  answer 1\nend mouseUp");
        OButton bare = new OButton(c, 4);
        add(c, bare);
        // the files as the stack's save writes them (StackText: the script and a line feed)
        Files.writeString(text.resolve("stack.hts"), "on openStack\n  beep\nend openStack\n");
        Files.writeString(text.resolve("cards/20/card.hts"), "on openCard\n  beep\nend openCard\n");
        Path button = text.resolve("cards/20/button-3.hts");
        Files.writeString(button, "on mouseUp\n  answer 1\nend mouseUp\n");

        ScriptFolder sf = ScriptFolder.link(t);
        sf.stop();
        check(sf.textForm && sf.folder.equals(text.toAbsolutePath().normalize()), "a text-form stack links its own folder: " + sf.folder);
        check(!Files.exists(tmp.resolve("Text Scripts")), "no Scripts folder for it");
        check(Files.isRegularFile(text.resolve(".hzscripts.json")) && !Files.exists(text.resolve("hzscripts.json")), "the manifest is hidden");
        check(Files.readString(text.resolve(".gitignore")).contains(".hzscripts.json"), "and kept out of git");
        check(sf.written == 0 && sf.imported == 0 && Files.readString(button).equals("on mouseUp\n  answer 1\nend mouseUp\n"), "nothing written or read in at first");
        check(LspJson.list(LspJson.parse(Files.readString(text.resolve(".hzscripts.json"))), "scripts").size() == 3, "the manifest lists the three files");

        // saved in another editor (CRLF): it comes in
        Files.writeString(button, "on mouseUp\r\n  answer 2\r\nend mouseUp\r\n");
        sf.sync();
        check(sf.imported == 1 && String.join("\n", btn.scriptList).equals("on mouseUp\n  answer 2\nend mouseUp"), "file → object: " + btn.scriptList);
        // a file for a button that had no script
        Files.writeString(text.resolve("cards/20/button-4.hts"), "on mouseUp\n  beep 2\nend mouseUp\n");
        sf.sync();
        check(sf.imported == 1 && String.join("\n", bare.scriptList).equals("on mouseUp\n  beep 2\nend mouseUp"), "a new file → a new script");
        // changed in the stack: not written here (the stack's save does)
        btn.setScript("on mouseUp\n  answer 3\nend mouseUp");
        sf.sync();
        check(sf.imported == 0 && sf.written == 0 && Files.readString(button).contains("answer 2"), "the stack's change is left for its save");
        Files.writeString(button, "on mouseUp\n  answer 3\nend mouseUp\n"); // (the save)
        sf.sync();
        check(sf.imported == 0 && sf.conflicts == 0, "the save's file is the stack's text");
        // changed on both sides: the stack's stays, the file's is kept
        btn.setScript("on mouseUp\n  answer 4\nend mouseUp");
        Files.writeString(button, "on mouseUp\n  answer 5\nend mouseUp\n");
        sf.sync();
        check(sf.conflicts == 1 && String.join("\n", btn.scriptList).contains("answer 4"), "a conflict keeps the stack's");
        check(Files.readString(text.resolve(".hzconflicts/cards/20/button-3.hts")).contains("answer 5"), "the file's text kept in .hzconflicts");
        sf.sync();
        check(sf.imported == 0 && sf.conflicts == 0, "and it is not taken in afterwards");

        // the language server finds the hidden manifest
        LspWorkspace ws = new LspWorkspace();
        ws.roots.add(text.toAbsolutePath().normalize());
        LspWorkspace.Manifest m = ws.manifestFor(button);
        check(m != null && m.script(button) != null && "card:20:button:3".equals(LspJson.str(m.script(button), "key")), "the server reads .hzscripts.json");
        ScriptFolder.stackClosed(t);
    }

    @SuppressWarnings("unchecked")
    static void server() throws Exception {
        HyperTalkLanguageServer s = new HyperTalkLanguageServer(null, null);
        s.request("initialize", LspJson.obj("rootUri", tmp.toUri().toString(), "capabilities", LspJson.obj()));
        Path button = folder().resolve("cards/0001 Intro/button 3 OK.hts");
        String uri = button.toUri().toString();
        String text = "on mouseUp\n  checkAnswer 1, 2\n  fooBar\n  put the long name of button \"\nset the  to 1\nend mouseUp";
        s.request("textDocument/didOpen", LspJson.obj("textDocument", LspJson.obj("uri", uri, "languageId", "hypertalk", "version", 1, "text", text)));
        Map<String, Object> diag = s.sent.get(s.sent.size() - 1);
        List<Object> ds = LspJson.list(LspJson.map(diag, "params"), "diagnostics");
        String all = LspJson.write(ds);
        check(all.contains("foobar") && all.contains("\"start\":{\"line\":2,\"character\":2},\"end\":{\"line\":2,\"character\":8}"), "unknown command warned on its word: " + all);
        check(!all.contains("checkAnswer"), "card handler known: " + all);
        boolean warnAndError = false;
        for (Object d : ds) if (LspJson.num(d, "severity", 0) == 1) warnAndError = true;
        check(warnAndError, "set without a property is an error");

        Object td = LspJson.obj("uri", uri);
        Map<String, Object> comp = (Map<String, Object>) s.request("textDocument/completion",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 3, "character", 34)));
        String labels = LspJson.write(LspJson.list(comp, "items"));
        check(labels.contains("\"label\":\"OK\""), "button names of the file's card: " + labels);
        comp = (Map<String, Object>) s.request("textDocument/completion",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 1, "character", 7)));
        check(LspJson.write(comp).contains("checkAnswer"), "handlers of other files offered");

        Map<String, Object> sig = (Map<String, Object>) s.request("textDocument/signatureHelp",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 1, "character", 16)));
        check(sig != null && LspJson.write(sig).contains("checkAnswer a, b"), "argument hint: " + sig);

        Map<String, Object> hover = (Map<String, Object>) s.request("textDocument/hover",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 3, "character", 3)));
        check(hover != null && LspJson.write(hover).contains("put <expr>"), "hover: reference of put: " + hover);

        List<Object> def = (List<Object>) s.request("textDocument/definition",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 1, "character", 4)));
        check(def.size() == 1 && LspJson.str(def.get(0), "uri").endsWith("card.hts"), "definition in the card's file: " + def);

        List<Object> refs = (List<Object>) s.request("textDocument/references",
                LspJson.obj("textDocument", td, "position", LspJson.obj("line", 1, "character", 4)));
        check(refs.size() == 3, "references: call, on and end: " + refs.size());

        List<Object> syms = (List<Object>) s.request("textDocument/documentSymbol", LspJson.obj("textDocument", td));
        check(syms.size() == 1 && "mouseUp".equals(LspJson.str(syms.get(0), "name")), "outline");

        List<Object> fmt = (List<Object>) s.request("textDocument/formatting", LspJson.obj("textDocument", td));
        check(fmt.size() == 1 && LspJson.str(fmt.get(0), "newText").contains("\n  set the  to 1\n"), "formatting: HyperCard indentation");

        check(HyperTalkLanguageServer.snippet("go card <n> of stack <name>").equals("go card ${1:n} of stack ${2:name}"), "snippet");
        check(HyperTalkLanguageServer.snippet("on mouseUp\n\nend mouseUp").equals("on mouseUp\n  $0\nend mouseUp"), "handler snippet");

        // a lone file outside any stack folder: no unknown-name warnings
        Path lone = tmp.resolve("lone.hts");
        Files.writeString(lone, "on x\n  fooBar\nend x");
        s.request("textDocument/didOpen", LspJson.obj("textDocument", LspJson.obj("uri", lone.toUri().toString(), "text", Files.readString(lone))));
        check(LspJson.list(LspJson.map(s.sent.get(s.sent.size() - 1), "params"), "diagnostics").isEmpty(), "lone file: no warnings");
    }

    /** The Content-Length framing over streams, as an editor talks to it */
    static void stdio() throws Exception {
        ByteArrayOutputStream in = new ByteArrayOutputStream();
        for (String body : new String[]{
                "{\"jsonrpc\":\"2.0\",\"id\":1,\"method\":\"initialize\",\"params\":{\"capabilities\":{}}}",
                "{\"jsonrpc\":\"2.0\",\"method\":\"textDocument/didOpen\",\"params\":{\"textDocument\":{\"uri\":\"untitled:x\",\"text\":\"on x\\n  put 1 into\\nend x\"}}}",
                "{\"jsonrpc\":\"2.0\",\"id\":2,\"method\":\"nope\"}",
                "{\"jsonrpc\":\"2.0\",\"id\":3,\"method\":\"shutdown\"}",
                "{\"jsonrpc\":\"2.0\",\"method\":\"exit\"}"}) {
            byte[] b = body.getBytes(StandardCharsets.UTF_8);
            in.write(("Content-Length: " + b.length + "\r\n\r\n").getBytes(StandardCharsets.US_ASCII));
            in.write(b);
        }
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        new HyperTalkLanguageServer(new ByteArrayInputStream(in.toByteArray()), out).run();
        String o = out.toString(StandardCharsets.UTF_8);
        check(o.contains("\"documentFormattingProvider\":true"), "initialize answered");
        check(o.contains("publishDiagnostics") && o.contains("\"severity\":1"), "diagnostics for 'put 1 into'");
        check(o.contains("-32601"), "unknown method error");
        check(o.contains("\"id\":3,\"result\":null"), "shutdown answered");
    }

    public static void main(String[] args) throws Exception {
        tmp = Files.createTempDirectory("hz-lsp-test").toRealPath();
        System.setProperty("hz.state.dir", tmp.resolve("state").toString());
        PCARD.language = "en";
        HyperTalkLanguageServer.useLanguage("en");
        build();
        folderSync();
        textFormSync();
        server();
        stdio();
        try (var walk = Files.walk(tmp)) {
            walk.sorted(java.util.Comparator.reverseOrder()).forEach(p -> p.toFile().delete());
        }
        System.out.println("HyperTalkLanguageServerTest OK");
        System.exit(0);
    }
}
