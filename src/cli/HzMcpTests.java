import java.io.BufferedReader;
import java.io.File;
import java.io.IOException;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's run_tests: hz test (HzTest: *.test.hts files, "on test…" handlers with assert…) on the open stack as save_stack
 * would write it (the tools' unsaved changes in it, not what runs did), in a process of its own, so that the tests'
 * fresh stacks and globals do not touch the server's working copy. The tests are a file or folder, a test script given as
 * text, or the *.test.hts files beside the stack (and in a tests folder there). Each test done is a progress notification;
 * a cancel ends the process.
 */
final class HzMcpTests {
	private HzMcpTests() {}

	static Map<String, Object> run(HzMcp server, File stackFile, File asSaved, File scratch, Map<String, Object> a, String lang, long timeoutMillis)
			throws HzMcp.ToolError, IOException {
		List<String> files = new ArrayList<>();
		String text = HzMcp.str(a, "text"), file = HzMcp.str(a, "file");
		File home = stackFile.getAbsoluteFile().getParentFile();
		if (text != null && !text.isBlank()) {
			File t = new File(scratch, "text.test.hts");
			Files.writeString(t.toPath(), text.replace("\r\n", "\n").replace('\r', '\n'), StandardCharsets.UTF_8);
			files.add(t.getPath());
		}
		if (file != null && !file.isBlank()) {
			File f = new File(file);
			if (!f.isAbsolute()) f = new File(home, file);
			if (!f.exists()) throw new HzMcp.ToolError("No such test file or folder: " + f);
			files.add(f.getPath());
		}
		if (files.isEmpty()) {
			List<File> found = new ArrayList<>();
			File[] here = home == null ? null : home.listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".test.hts"));
			if (here != null) for (File f : here) found.add(f);
			File tests = home == null ? null : new File(home, "tests");
			if (tests != null && tests.isDirectory()) found.add(tests);
			if (found.isEmpty()) throw new HzMcp.ToolError("No tests: there is no *.test.hts file beside the stack nor a tests folder; "
				+ "give a test script as text (\"on testAdding\" … assertEqual 4, 2 + 2 … \"end testAdding\") or a file");
			for (File f : found) files.add(f.getPath());
		}

		File junit = new File(scratch, "mcp-tests.xml");
		Files.deleteIfExists(junit.toPath());
		List<String> cmd = new ArrayList<>();
		cmd.add(ProcessHandle.current().info().command().orElse(new File(System.getProperty("java.home"), "bin/java").getPath()));
		cmd.add("-Djava.awt.headless=true");
		cmd.add("-Dapple.awt.UIElement=true");
		cmd.add("-Xss16m");
		for (String p : System.getProperties().stringPropertyNames())
			if (p.equals("user.home") || p.startsWith("hz.") || p.startsWith("hz68k.")) cmd.add("-D" + p + "=" + System.getProperty(p));
		cmd.add("-cp");
		cmd.add(System.getProperty("java.class.path"));
		cmd.add("HzCli");
		cmd.add("test");
		cmd.addAll(files);
		cmd.addAll(List.of("--stack", asSaved.getPath(), "--tap", "--junit", junit.getPath(), "--lang", lang,
			"--timeout", String.valueOf(Math.max(1, timeoutMillis / 1000.0))));
		String filter = HzMcp.str(a, "filter");
		if (filter != null && !filter.isBlank()) cmd.addAll(List.of("--filter", filter.trim()));

		ProcessBuilder pb = new ProcessBuilder(cmd).directory(home == null ? scratch : home).redirectErrorStream(true);
		Process p = pb.start();
		server.onCancel = p::destroyForcibly;
		StringBuilder tap = new StringBuilder();
		int total = 0, done = 0;
		try (BufferedReader r = new BufferedReader(new InputStreamReader(p.getInputStream(), StandardCharsets.UTF_8))) {
			for (String line; (line = r.readLine()) != null; ) {
				tap.append(line).append('\n');
				if (line.startsWith("1..")) try { total = Integer.parseInt(line.substring(3).trim()); } catch (NumberFormatException ignored) {}
				else if (line.startsWith("ok ") || line.startsWith("not ok ")) {
					done++;
					server.progress(done, total, line.replaceFirst("^(not )?ok \\d+ - ", ""));
				}
			}
		}
		int exit;
		try { exit = p.waitFor(); } catch (InterruptedException e) { p.destroyForcibly(); throw new HzMcp.ToolError("Interrupted"); }

		Map<String, Object> out = LspJson.obj();
		List<Object> failures = new ArrayList<>(), passed = new ArrayList<>(), skipped = new ArrayList<>();
		if (junit.isFile()) {
			try {
				javax.xml.parsers.DocumentBuilderFactory f = javax.xml.parsers.DocumentBuilderFactory.newInstance();
				f.setFeature("http://apache.org/xml/features/disallow-doctype-decl", true);
				org.w3c.dom.Document d = f.newDocumentBuilder().parse(junit);
				org.w3c.dom.NodeList cases = d.getElementsByTagName("testcase");
				for (int i = 0; i < cases.getLength(); i++) {
					org.w3c.dom.Element c = (org.w3c.dom.Element) cases.item(i);
					// (the file's name: its path is the server's work folder's or the user's)
					String name = new File(c.getAttribute("classname")).getName() + ": " + c.getAttribute("name");
					org.w3c.dom.Element bad = first(c, "failure");
					if (bad == null) bad = first(c, "error");
					org.w3c.dom.Element skip = first(c, "skipped");
					if (bad != null) {
						Map<String, Object> m = LspJson.obj("test", name, "kind", bad.getTagName(), "message", bad.getAttribute("message"));
						String detail = bad.getTextContent() == null ? "" : bad.getTextContent().trim();
						if (detail.startsWith(bad.getAttribute("message"))) detail = detail.substring(bad.getAttribute("message").length()).trim();
						// "at …/text.test.hts:5": the file's name and line
						detail = detail.replaceAll("(?m)^at (?:.*/)?([^/\\n]+:\\d+)$", "at $1");
						if (!detail.isEmpty()) m.put("detail", detail);
						failures.add(m);
					} else if (skip != null) skipped.add(name + (skip.getAttribute("message").isEmpty() ? "" : " (" + skip.getAttribute("message") + ")"));
					else passed.add(name);
				}
			} catch (Exception e) {
				out.put("reportUnreadable", e.toString());
			}
		}
		out.put("ok", exit == 0 && failures.isEmpty());
		out.put("passed", passed.size());
		out.put("failed", failures.size());
		if (!skipped.isEmpty()) out.put("skipped", skipped);
		if (!failures.isEmpty()) out.put("failures", failures);
		if (passed.size() <= 40) out.put("passedTests", passed);
		out.put("stack", "as save_stack would write it (the tools' unsaved changes in it, not what runs did)");
		if (!junit.isFile() || passed.isEmpty() && failures.isEmpty()) {
			String t = tap.toString().strip();
			out.put("output", t.length() > 4000 ? t.substring(0, 4000) + "\n…" : t);
		}
		if (exit != 0 && failures.isEmpty()) out.put("exitCode", exit);
		return out;
	}

	private static org.w3c.dom.Element first(org.w3c.dom.Element in, String tag) {
		org.w3c.dom.NodeList l = in.getElementsByTagName(tag);
		return l.getLength() == 0 ? null : (org.w3c.dom.Element) l.item(0);
	}
}
