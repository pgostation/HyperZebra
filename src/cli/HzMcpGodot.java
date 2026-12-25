import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's Godot tools (GODOT-INTEROP-SPEC-ja.md §11.5, as hz godot does them): godot_check says what of the open stack would
 * not run in Godot; godot_export writes it as a Godot 4 project (again: only the files that change); godot_import puts
 * what was changed in Godot into the stack's file. check and export read the stack as save_stack would write it (the
 * tools' unsaved changes in it), named as the stack is.
 */
final class HzMcpGodot {
	private HzMcpGodot() {}

	static Object check(File asSaved, File original) throws HzMcp.ToolError {
		try {
			return LspJson.parse(GodotExport.build(asSaved, GodotExport.nameOf(original)).json());
		} catch (IOException | XmlException | StackFiles.NotAStack e) {
			throw new HzMcp.ToolError("Could not read the stack for Godot: " + e.getMessage());
		}
	}

	static Map<String, Object> export(File asSaved, File original, File folder, boolean force) throws HzMcp.ToolError {
		GodotExport.Written w;
		try {
			w = GodotExport.write(GodotExport.build(asSaved, GodotExport.nameOf(original)), folder, force);
		} catch (IOException | XmlException | StackFiles.NotAStack e) {
			throw new HzMcp.ToolError("Not exported: " + e.getMessage());
		}
		if (!w.changedInGodot.isEmpty() && !force)
			throw new HzMcp.ToolError("These files of " + folder + " were changed in Godot since the last export, so nothing was written: "
				+ String.join(", ", w.changedInGodot) + ". godot_import puts those changes into the stack first; force: true writes over them.");
		Map<String, Object> m = LspJson.obj("exported", true, "folder", folder.getPath(), "written", w.written, "unchanged", w.unchanged, "removed", w.removed,
			"summary", w.result.summary());
		List<Object> issues = new ArrayList<>();
		for (GodotExport.Issue i : w.result.issues) issues.add(i.toString());
		if (!issues.isEmpty()) m.put("issues", issues);
		return m;
	}

	/** What was changed in the project put into the stack's file; take: godot or stack decides what was changed on both sides */
	static Map<String, Object> back(File folder, File stackFile, String take) throws HzMcp.ToolError {
		Back b = prepare(folder, stackFile, take);
		return b.write();
	}

	/** godot_import's merge, read and decided before anything is written: the live link closes the user's stack in between */
	static final class Back {
		final GodotReturn.Result r;
		final GodotReturn.Merge m;
		final File folder;
		Back(GodotReturn.Result r, GodotReturn.Merge m, File folder) { this.r = r; this.m = m; this.folder = folder; }

		/** Writes the merge into the stack's file; what was taken and kept */
		Map<String, Object> write() throws HzMcp.ToolError {
			try {
				List<Object> issues = new ArrayList<>();
				for (GodotExport.Issue i : r.issues) issues.add(i.toString());
				for (GodotExport.Issue i : m.issues) issues.add(i.toString());
				GodotReturn.writeInto(m, r.stackName);
				GodotReturn.taken(r, folder);
				Map<String, Object> out = LspJson.obj("imported", true, "fromGodot", m.fromGodot, "keptFromStack", m.fromStack);
				if (!m.decided.isEmpty()) out.put("decided", m.decided);
				if (!r.edits.isEmpty()) out.put("changedInGodot", r.edits);
				if (!issues.isEmpty()) out.put("issues", issues);
				return out;
			} catch (IOException | XmlException e) {
				throw new HzMcp.ToolError("Not imported: " + e.getMessage());
			}
		}
	}

	/** Reads the Godot project and merges it with the stack's file (nothing written); refused when both changed the same thing */
	static Back prepare(File folder, File stackFile, String take) throws HzMcp.ToolError {
		try {
			GodotReturn.Result r = GodotReturn.read(folder);
			GodotReturn.Merge m = GodotReturn.merge(r, folder, stackFile, p -> take);
			if (!m.conflicts.isEmpty()) {
				List<Object> c = new ArrayList<>();
				for (String x : m.conflicts) c.add(x.replace('\t', ' '));
				throw new HzMcp.ToolError("Changed both in Godot and in the stack since the export; nothing written. take: \"godot\" or \"stack\" "
					+ "decides them: " + LspJson.write(c));
			}
			return new Back(r, m, folder);
		} catch (IOException | XmlException | StackFiles.NotAStack e) {
			throw new HzMcp.ToolError("Not imported: " + e.getMessage());
		}
	}
}
