import java.io.File;
import java.io.IOException;
import java.io.PrintStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * hz godot: stacks as Godot 4 projects and back (GODOT-INTEROP-SPEC-ja.md §11.5).
 *
 *   hz godot check <stack> [--json]                      what would not run in Godot, before writing anything
 *   hz godot export <stack> <folder> [--force] [--json]  the project written (again) into the folder
 *   hz godot import <folder> <stack.hzb> [--replace]     a project HyperZebra wrote, read back as a stack
 *   hz godot import <folder> --into <stack> [<out.hzb>] [--take godot|stack|<path>=godot|stack]… [--report r.json]
 *                                                        what was changed in Godot put into the stack it came from
 *   hz godot compile <file.hts> [--class HZButton]       one script as GDScript, printed
 *   hz godot compile <file.hts> --write                  one script of a project made again beside it (.hz.gd), as the
 *                                                        export makes it (the Godot editor plugin calls it on save)
 *   hz godot where                                       the Godot program HyperZebra opens projects with
 *
 * The stack given is only read. export writes only files whose contents change, and refuses (exit 1) when files it wrote
 * before were changed since (in Godot), unless --force.
 */
final class HzGodot {
	private HzGodot() {}

	static int main(String[] a) {
		PrintStream out = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.out), true, StandardCharsets.UTF_8);
		PrintStream err = new PrintStream(new java.io.FileOutputStream(java.io.FileDescriptor.err), true, StandardCharsets.UTF_8);
		if (a.length == 0 || a[0].equals("--help") || a[0].equals("-h") || a[0].equals("help")) { help(out); return a.length == 0 ? HzCli.USAGE : HzCli.OK; }
		String sub = a[0];
		List<String> args = new ArrayList<>();
		boolean json = false, force = false;
		String cls = null, into = null, report = null, takeAll = null, license = null;
		boolean list = false, write = false;
		boolean bake = true;
		java.util.HashMap<String, String> takeEach = new java.util.HashMap<>();
		List<String> scenesIn = new ArrayList<>(), scenesOut = new ArrayList<>();
		for (int i = 1; i < a.length; i++) {
			String s = a[i];
			if (s.equals("--json")) json = true;
			else if (s.equals("--force") || s.equals("--replace")) force = true;
			else if (s.equals("--write")) write = true;
			else if (s.equals("--class") && i + 1 < a.length) cls = a[++i];
			else if (s.equals("--into") && i + 1 < a.length) into = a[++i];
			else if (s.equals("--report") && i + 1 < a.length) report = a[++i];
			else if (s.equals("--license") && i + 1 < a.length) license = a[++i];
			else if (s.equals("--scene") && i + 1 < a.length) scenesIn.add(a[++i]);
			else if (s.equals("--not-scene") && i + 1 < a.length) scenesOut.add(a[++i]);
			else if (s.equals("--list")) list = true;
			else if (s.equals("--no-bake")) bake = false;
			else if (s.equals("--take") && i + 1 < a.length) {
				String t = a[++i];
				int eq = t.lastIndexOf('=');
				String side = eq < 0 ? t : t.substring(eq + 1);
				if (!side.equals("godot") && !side.equals("stack")) { err.println("hz godot " + sub + ": --take is godot, stack or <path>=godot|stack"); return HzCli.USAGE; }
				if (eq < 0) takeAll = side; else takeEach.put(t.substring(0, eq), side);
			}
			else if (s.equals("--help") || s.equals("-h")) { help(out); return HzCli.OK; }
			else if (s.startsWith("--")) { err.println("hz godot " + sub + ": unknown option " + s); return HzCli.USAGE; }
			else args.add(s);
		}
		try {
			switch (sub) {
				case "check": {
					if (args.size() != 1) return usage(err, "hz godot check <stack> [--json]");
					GodotExport.Result r = GodotExport.build(new File(args.get(0)));
					if (json) out.print(r.json());
					else {
						out.println(r.stackName + ": " + r.summary());
						for (GodotExport.Issue i : r.issues) out.println("  " + i);
					}
					return HzCli.OK;
				}
				case "export": {
					if (args.size() != 2) return usage(err, "hz godot export <stack> <folder> [--force] [--json]");
					GodotExport.Written w = GodotExport.export(new File(args.get(0)), new File(args.get(1)), force);
					if (!w.changedInGodot.isEmpty() && !force) {
						err.println("hz godot export: these files were changed since the last export (in Godot); nothing written (--force writes over them):");
						for (String p : w.changedInGodot) err.println("  " + p);
						return HzCli.FAILED;
					}
					if (json) out.print(w.result.json());
					else {
						out.println("Exported " + args.get(0) + " to " + args.get(1) + ": " + w.written + " file(s) written, " + w.unchanged + " unchanged, " + w.removed + " removed");
						out.println(w.result.summary());
						for (GodotExport.Issue i : w.result.issues) out.println("  " + i);
					}
					return HzCli.OK;
				}
				case "import": {
					if (!args.isEmpty() && GodotProjectImport.isMadeInGodot(new File(args.get(0))) && into == null)
						return madeInGodot(args, license, scenesIn, scenesOut, list, report, json, bake, out, err);
					if (into != null) {
						if (args.size() < 1 || args.size() > 2) return usage(err, "hz godot import <folder> --into <stack> [<out.hzb>] [--take godot|stack|<path>=godot|stack]… [--report r.json]");
						File folder = new File(args.get(0));
						GodotReturn.Result r = GodotReturn.read(folder);
						final String all = takeAll;
						GodotReturn.Merge m = GodotReturn.merge(r, folder, new File(into), p -> takeEach.getOrDefault(p, all));
						if (report != null) Files.writeString(new File(report).toPath(), mergeJson(r, m), StandardCharsets.UTF_8);
						if (json) out.print(mergeJson(r, m));
						if (!m.conflicts.isEmpty()) {
							err.println("hz godot import: changed both in Godot and in the stack since the export; nothing written (--take godot|stack, or --take <path>=godot|stack, decides):");
							for (String c : m.conflicts) err.println("  " + c.replace('\t', ' '));
							for (GodotExport.Issue i : m.issues) err.println("  " + i);
							return HzCli.FAILED;
						}
						if (args.size() == 2) {
							GodotReturn.Result w = new GodotReturn.Result();
							w.stackName = r.stackName;
							w.others.putAll(m.others);
							w.xml = m.xml;
							GodotReturn.write(w, new File(args.get(1)), force);
						} else {
							GodotReturn.writeInto(m, r.stackName);
							GodotReturn.taken(r, folder);
						}
						if (!json) {
							String target = args.size() == 2 ? args.get(1) : into;
							out.println("Put " + args.get(0) + " into " + target + ": " + m.fromGodot.size() + " from Godot, " + m.fromStack.size() + " changed in the stack kept"
								+ (m.decided.isEmpty() ? "" : ", " + m.decided.size() + " conflict(s) decided"));
							for (String p : m.fromGodot) out.println("  godot\t" + p);
							for (String p : m.decided) out.println("  decided\t" + p);
							for (String p : m.fromStack) out.println("  stack\t" + p);
							// measured from the export: after an earlier return they are listed again, so said to be since then
							if (!r.edits.isEmpty()) out.println("  changed in Godot since the export:");
							for (String e : r.edits) out.println("    " + e);
							for (GodotExport.Issue i : r.issues) out.println("  " + i);
							for (GodotExport.Issue i : m.issues) out.println("  " + i);
						}
						return HzCli.OK;
					}
					if (args.size() != 2) return usage(err, "hz godot import <folder> <stack.hzb> [--replace]");
					GodotReturn.Result r = GodotReturn.read(new File(args.get(0)));
					GodotReturn.write(r, new File(args.get(1)), force);
					out.println("Imported " + args.get(0) + " into " + args.get(1) + (r.edits.isEmpty() ? " (nothing changed in Godot)" : ": " + r.edits.size() + " change(s) made in Godot"));
					for (String e : r.edits) out.println("  " + e);
					for (GodotExport.Issue i : r.issues) out.println("  " + i);
					return HzCli.OK;
				}
				case "compile": {
					if (args.size() != 1) return usage(err, "hz godot compile <file.hts> [--class HZButton] [--write]");
					File f = new File(args.get(0)).getAbsoluteFile();
					String src = Files.readString(f.toPath(), StandardCharsets.UTF_8);
					if (src.endsWith("\n")) src = src.substring(0, src.length() - 1);
					if (!write) {
						GodotScriptCompiler.Output o = GodotScriptCompiler.compile(src, cls == null ? "HZButton" : cls, f.getName());
						out.print(o.gdscript);
						for (GodotScriptCompiler.Problem p : o.problems) err.println(f.getName() + ":" + p.line + ": " + p.kind + ": " + p.what);
						return HzCli.OK;
					}
					return compileInProject(f, src, cls, out, err);
				}
				case "where": {
					if (!args.isEmpty()) return usage(err, "hz godot where");
					File g = GodotRuntime.godotProgram();
					if (g == null) { err.println("hz godot where: no Godot found (HZ_GODOT names one)"); return HzCli.FAILED; }
					out.println(g.getPath());
					return HzCli.OK;
				}
				default:
					err.println("hz godot: unknown subcommand " + sub + " (check, export, import, compile, where)");
					return HzCli.USAGE;
			}
		} catch (StackFiles.NotAStack e) {
			err.println("hz godot " + sub + ": " + e.getMessage());
			return HzCli.NO_STACK;
		} catch (IOException | XmlException | IllegalStateException e) {
			err.println("hz godot " + sub + ": " + e.getMessage());
			return HzCli.FAILED;
		}
	}

	/**
	 * hz godot import of a project HyperZebra did not write (GODOT-INTEROP-SPEC-ja.md §9.2): its screens made cards of a new
	 * stack. Whose the project is (--license; "Own work" keeps the author's scripts and makes drafts) must be said unless
	 * the project's own documents say a licence.
	 */
	static int madeInGodot(List<String> args, String license, List<String> scenesIn, List<String> scenesOut, boolean list, String report, boolean json,
			boolean bake, PrintStream out, PrintStream err) throws IOException {
		String use = "hz godot import <godot project> <new.hzb> [--license <name>] [--scene res://….tscn]… [--not-scene res://….tscn]… [--no-bake] [--list] [--report r.json]";
		if (args.size() != (list ? 1 : 2) && !(list && args.size() == 2)) return usage(err, use);
		File folder = new File(args.get(0));
		GodotProjectImport.Plan p = GodotProjectImport.plan(folder);
		for (String sc : scenesIn) {
			String path = GodotProjectImport.resolve(p, sc.startsWith("res://") || sc.startsWith("uid://") ? sc : "res://" + sc);
			if (path == null || !new File(p.folder, path).isFile()) { err.println("hz godot import: no scene " + sc + " in the project"); return HzCli.USAGE; }
			GodotProjectImport.Scene s = p.scene(path);
			if (s == null) { s = new GodotProjectImport.Scene(path, "chosen", true); s.name = GodotProjectImport.stem(path); p.scenes.add(s); }
			s.chosen = true;
		}
		for (String sc : scenesOut) {
			String path = GodotProjectImport.resolve(p, sc.startsWith("res://") || sc.startsWith("uid://") ? sc : "res://" + sc);
			GodotProjectImport.Scene s = path == null ? null : p.scene(path);
			if (s != null) s.chosen = false;
		}
		if (license == null) license = GodotProjectImport.guessedLicense(p.folder);
		p.bakeInGodot = bake;
		if (list) {
			out.println(p.name + "	" + p.width + "x" + p.height + "	" + (license == null ? "licence not known (--license)" : license));
			out.println("cards	the scenes" + (p.madeByScripts ? " (they are made by their scripts: the cards have what the scene files hold)" : ""));
			for (GodotProjectImport.Scene s : p.scenes) out.println("scene	" + s.path + "	" + (s.chosen ? "card \"" + s.name + "\"" : "not a card") + "	" + s.why);
			for (java.util.Map.Entry<String, String> e : p.autoloads.entrySet()) out.println("autoload	" + e.getKey() + "	" + e.getValue());
			if (!p.actions.isEmpty()) for (String l : p.actions.split("\n")) out.println("action	" + l);
			for (String n : p.notes) out.println("note	" + n);
			return HzCli.OK;
		}
		if (license == null) {
			err.println("hz godot import: whose is the project? --license \"Own work\" when it is yours (its scripts are kept in the stack, with drafts),");
			err.println("  else its licence (only the names of its scripts are kept)");
			return HzCli.USAGE;
		}
		if (AssetLicenses.classOf(license).equals(AssetLicenses.UNKNOWN)) { err.println("hz godot import: unknown licence: " + license); return HzCli.USAGE; }
		p.license = license;
		EngineAssetImport.Report r = GodotProjectImport.run(p, new File(args.get(1)));
		if (report != null || json) {
			StringBuilder b = new StringBuilder("{\n  \"project\": ").append(GodotExport.Json.quote(p.name));
			b.append(",\n  \"stack\": ").append(GodotExport.Json.quote(args.get(1)));
			list(b, "taken", r.taken);
			list(b, "changed", r.notes);
			list(b, "left", r.left);
			b.append("\n}\n");
			if (report != null) Files.writeString(new File(report).toPath(), b.toString(), StandardCharsets.UTF_8);
			if (json) { out.print(b); return HzCli.OK; }
		}
		out.println("Made " + args.get(1) + " from the Godot project " + args.get(0));
		out.print(r.tsv());
		return HzCli.OK;
	}

	/** A merge's report (§11.4): what came from where, the conflicts, the changes seen in Godot, the warnings */
	static String mergeJson(GodotReturn.Result r, GodotReturn.Merge m) {
		StringBuilder b = new StringBuilder("{\n  \"stack\": ").append(GodotExport.Json.quote(r.stackName));
		list(b, "from_godot", m.fromGodot);
		list(b, "from_stack", m.fromStack);
		list(b, "conflicts", m.conflicts);
		list(b, "decided", m.decided);
		list(b, "edits", r.edits);
		List<String> w = new ArrayList<>();
		for (GodotExport.Issue i : r.issues) w.add(i.toString());
		for (GodotExport.Issue i : m.issues) w.add(i.toString());
		list(b, "warnings", w);
		return b.append("\n}\n").toString();
	}

	static void list(StringBuilder b, String key, List<String> l) {
		b.append(",\n  \"").append(key).append("\": [");
		for (int i = 0; i < l.size(); i++) b.append(i == 0 ? "\n    " : ",\n    ").append(GodotExport.Json.quote(l.get(i)));
		b.append(l.isEmpty() ? "]" : "\n  ]");
	}

	/**
	 * A script of an exported project made again beside it (name.hts → name.hz.gd) as the export makes it: its class from
	 * where it is in stack/ (GodotExport.scriptClass), the built-in commands the project's scripts catch, written only when
	 * it changes. Its problems on stderr as path:line: kind: what.
	 */
	static int compileInProject(File f, String src, String cls, PrintStream out, PrintStream err) throws IOException {
		if (!f.getName().endsWith(".hts")) return usage(err, "hz godot compile <file.hts> --write (a .hts file)");
		File project = f.getParentFile();
		while (project != null && !new File(project, "project.godot").isFile()) project = project.getParentFile();
		File stackDir = project == null ? null : new File(project, GodotExport.STACK);
		String rel = f.getName();
		boolean inStack = stackDir != null && f.getPath().startsWith(stackDir.getPath() + File.separator);
		if (inStack) rel = stackDir.toPath().relativize(f.toPath()).toString().replace(File.separatorChar, '/');
		GodotScriptCompiler.Output o = GodotExport.madeFromHts(inStack ? stackDir : null, rel, src, cls);
		File gd = new File(f.getParentFile(), f.getName().substring(0, f.getName().length() - 4) + ".hz.gd");
		byte[] now = o.gdscript.getBytes(StandardCharsets.UTF_8);
		if (gd.isFile() && java.util.Arrays.equals(Files.readAllBytes(gd.toPath()), now)) out.println("unchanged " + gd.getPath());
		else {
			Files.write(gd.toPath(), now);
			out.println("wrote " + gd.getPath());
		}
		out.println(o.compiled + " of " + o.lines + " line(s) converted");
		for (GodotScriptCompiler.Problem p : o.problems) err.println(rel + ":" + p.line + ": " + p.kind + ": " + p.what);
		return HzCli.OK;
	}

	static int usage(PrintStream err, String line) {
		err.println("usage: " + line + " (hz godot help tells more)");
		return HzCli.USAGE;
	}

	static void help(PrintStream o) {
		o.println("hz godot check <stack> [--json]");
		o.println("  What of the stack would not run in Godot (lines of scripts not made into GDScript, things kept only for");
		o.println("  HyperZebra), with how many script lines are made; writes nothing.");
		o.println("hz godot export <stack> <folder> [--force] [--json]");
		o.println("  The stack as a Godot 4.4 project (scenes, the HyperZebra runtime, scripts as .hts with GDScript made from them).");
		o.println("  Exporting again writes only what changed; files changed in Godot since are not written over without --force.");
		o.println("hz godot import <folder> <stack.hzb> [--replace]");
		o.println("  A project hz godot export wrote, read back as a stack (with what was changed in Godot: places, sizes, names,");
		o.println("  shown or hidden, field texts, highlights). An unchanged project gives the stack it was made from.");
		o.println("hz godot import <folder> --into <stack> [<out.hzb>] [--take godot|stack|<path>=godot|stack]… [--report r.json] [--json]");
		o.println("  What was changed in Godot put into the stack the project was exported from, which may have been changed since");
		o.println("  too (into <out.hzb> instead when given). Something changed on both sides is a conflict: nothing is written until");
		o.println("  --take decides it (all of them, or one by its path as listed).");
		o.println("hz godot import <godot project> <new.hzb> [--license <name>] [--scene res://….tscn]… [--not-scene …]… [--no-bake] [--list] [--report r.json]");
		o.println("  A Godot project HyperZebra did not write made into a new stack: its first scene and the scenes its scripts go to");
		o.println("  become cards (--scene adds one, --not-scene leaves one out, --list shows them and writes nothing); Controls become");
		o.println("  buttons, fields and shapes, Sprite2D sprites, tiles tile layers, 3D nodes the card's 3D space. With --license");
		o.println("  \"Own work\" the scripts, shaders and add-ons are kept in the stack (put back by hz godot export); the scripts of a");
		o.println("  game whose scenes they make (a root node and its script) are made into HyperZebraTalk in the stack's script (what");
		o.println("  does not run yet left as comments), another's each a commented draft. Another licence keeps only the scripts'");
		o.println("  names. No card or background picture is made, and Godot is not needed.");
		o.println("  Pictures only Godot makes (NoiseTexture2D) are drawn by Godot without a window when it is found (--no-bake: never).");
		o.println("hz godot compile <file.hts> [--class HZButton] [--write]");
		o.println("  One script as GDScript, printed (its problems on stderr). With --write, a script of an exported project made");
		o.println("  again beside it (.hz.gd) as the export makes it: the Godot editor plugin calls this when a .hts is saved.");
		o.println("hz godot where");
		o.println("  The Godot program found (HZ_GODOT, /Applications, ~/Applications, beside the HyperZebra folder, Spotlight).");
	}
}
