import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * hz keeps a third-party extension to its permissions (EXTENSIONS-ja.md), as the app does: while its handler runs, open file,
 * URL "file:…", delete file and the script of the stack are refused unless its manifest declares them and the run allows them,
 * whatever -Dhz.sandbox says (open file, delete file and set the script were free to it: Dec 16 2026). The stack's own scripts
 * read and write as before. Each hz in a JVM of its own, as HzCliTest.
 */
public class HzExtensionPermissionTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	static final String SCRIPT = String.join("\n",
		"function extRead f", "  open file f for read", "  if the result is not empty then return \"no:\" & the result", "  read from file f until eof", "  close file f", "  return \"read:\" & it", "end extRead",
		"function extBare f", "  open file f", "  if the result is not empty then return \"no:\" & the result", "  read from file f until eof", "  close file f", "  return \"read:\" & it", "end extBare",
		"function extUrl f", "  try", "    return \"read:\" & URL (\"file:\" & f)", "  catch e", "    return \"no:\" & e", "  end try", "end extUrl",
		"function extWrite f", "  open file f for write", "  if the result is not empty then return \"no:\" & the result", "  write \"by the extension\" to file f", "  close file f", "  return \"written\"", "end extWrite",
		"function extPut f", "  try", "    put \"by the extension\" into URL (\"file:\" & f)", "    return \"written\"", "  catch e", "    return \"no:\" & e", "  end try", "end extPut",
		"function extDelete f", "  delete file f", "  return \"deleted:\" & the result", "end extDelete",
		"function extScript", "  set the script of cd btn 1 to \"-- changed\"", "  return the script of cd btn 1", "end extScript");

	/** The Inventory stack carrying the extension acme.files with these permissions */
	static void stack(Path work, String name, String permissions) throws Exception {
		Path made = Files.createDirectories(work.resolve("make-" + name));
		HzCliTest.buildInventory(made.toFile());
		Path hzb = work.resolve(name + ".hzb");
		Files.move(made.resolve("Inventory.hzb"), hzb);
		Path ext = Files.createDirectories(hzb.resolve("_extensions/acme.files"));
		Files.writeString(ext.resolve("hzext.json"), "{\"id\":\"acme.files\",\"name\":\"Files\",\"version\":\"1.0.0\",\"permissions\":[" + permissions + "]}", StandardCharsets.UTF_8);
		Files.writeString(ext.resolve("script.hts"), SCRIPT + "\n", StandardCharsets.UTF_8);
		Path xml = hzb.resolve("_stack.xml");
		String s = Files.readString(xml);
		check(s.contains("<stackID>"), "the stack's XML");
		Files.writeString(xml, s.replaceFirst("<stackID>", "<extensions>acme.files@^1.0</extensions>\n\t\t<stackID>"));
	}

	static HzCliTest.Run hz(Path work, List<String> options, String... args) throws Exception {
		List<String> cmd = new ArrayList<>(List.of(Path.of(System.getProperty("java.home"), "bin", "java").toString(),
			"-Duser.home=" + work.resolve("home"), "-Xss16m", "-Dhz.sandbox=allow"));
		cmd.addAll(options);
		cmd.addAll(List.of("-cp", HzCliTest.absoluteClassPath(), "HzCli"));
		cmd.addAll(List.of(args));
		Path out = work.resolve("stdout.txt"), err = work.resolve("stderr.txt");
		Process p = new ProcessBuilder(cmd).directory(work.toFile()).redirectOutput(out.toFile()).redirectError(err.toFile()).start();
		check(p.waitFor(120, java.util.concurrent.TimeUnit.SECONDS), "hz ended within 120 s");
		HzCliTest.Run r = new HzCliTest.Run();
		r.code = p.exitValue();
		r.out = Files.readString(out, StandardCharsets.UTF_8);
		r.err = Files.readString(err, StandardCharsets.UTF_8);
		return r;
	}

	/** Each expression's value, one a line */
	static List<String> values(Path work, List<String> options, String stack, String... expressions) throws Exception {
		StringBuilder script = new StringBuilder();
		for (String e : expressions) script.append("put ").append(e).append('\n');
		HzCliTest.Run r = hz(work, options, "run", stack + ".hzb", "--lang", "en", "-e", script.toString());
		check(r.code == 0, "hz run: " + r.code + " [" + r.out + "] " + r.err);
		return r.out.lines().toList();
	}

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-ext-permission");
		Files.createDirectories(work.resolve("home"));
		File outside = work.resolve("outside.txt").toFile(), target = work.resolve("target.txt").toFile();
		stack(work, "None", "");
		stack(work, "Read", "\"files.read\"");
		stack(work, "Write", "\"files.read\", \"files.write\", \"stacks\"");
		String from = "\"" + outside.getPath() + "\"", to = "\"" + target.getPath() + "\"";
		List<String> allowed = List.of("-Dhz.extensions.permissions=allow");
		String[] all = {"extRead(" + from + ")", "extBare(" + from + ")", "extUrl(" + from + ")", "extWrite(" + to + ")", "extPut(" + to + ")", "extDelete(" + to + ")", "extScript()"};

		// nothing declared: refused, also with everything allowed; nothing changed on the disk
		Files.writeString(outside.toPath(), "secret"); Files.writeString(target.toPath(), "mine");
		List<String> v = values(work, allowed, "None", all);
		for (int i = 0; i < 5; i++) check(v.get(i).startsWith("no:"), "no permission: " + all[i] + " = " + v.get(i));
		check(v.get(5).startsWith("deleted:can't"), "delete file refused: " + v.get(5));
		check(v.get(6).equals("on mouseUp"), "the stack's script stays: " + v);
		check(Files.readString(target.toPath()).equals("mine"), "the file stays");

		// declared, but not allowed for the run
		v = values(work, List.of(), "Write", all);
		for (int i = 0; i < 5; i++) check(v.get(i).startsWith("no:"), "declared, not approved: " + all[i] + " = " + v.get(i));
		check(Files.readString(target.toPath()).equals("mine"), "the file stays (not approved)");

		// files.read alone: reads (a bare open file too), writes nothing
		v = values(work, allowed, "Read", all);
		check(v.subList(0, 3).equals(List.of("read:secret", "read:secret", "read:secret")), "files.read: " + v);
		check(v.get(3).startsWith("no:") && v.get(4).startsWith("no:") && v.get(5).startsWith("deleted:can't") && Files.readString(target.toPath()).equals("mine"), "files.read does not write: " + v);

		// all of it, allowed
		v = values(work, allowed, "Write", all[0], all[3]);
		check(v.equals(List.of("read:secret", "written")) && Files.readString(target.toPath()).equals("by the extension"), "files.write: " + v);
		v = values(work, allowed, "Write", all[4], all[5], all[6]);
		check(v.equals(List.of("written", "deleted:", "-- changed")) && !target.exists(), "put into URL, delete file, set the script: " + v);

		// the stack's own scripts as before, with an extension that may do nothing
		HzCliTest.Run r = hz(work, List.of(), "run", "None.hzb", "--lang", "en", "-e", String.join("\n",
			"open file " + to + " for write", "write \"by the stack\" to file " + to, "close file " + to,
			"open file " + to + " for read", "read from file " + to + " until eof", "close file " + to, "put it",
			"set the script of cd btn 1 to \"-- mine\"", "put the script of cd btn 1", "delete file " + to, "put the result & \".\""));
		check(r.code == 0 && r.out.equals("by the stack\n-- mine\n.\n") && !target.exists(), "the stack's own: " + r.code + " [" + r.out + "] " + r.err);
		System.out.println("HzExtensionPermissionTest ok");
		System.exit(0);
	}
}
