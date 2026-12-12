import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Pictures that only Godot makes, made by Godot (GODOT-INTEROP-SPEC-ja.md §9.2): a NoiseTexture2D's noise is Godot's own
 * FastNoiseLite, so HyperZebra does not make it again but has Godot, found as GodotRuntime finds it, draw it without a
 * window in a project of its own (one run for all of a scene's), and takes the pictures. Without Godot there are none.
 */
final class GodotBake {
	private GodotBake() {}

	/** The resource types it makes pictures of */
	static boolean makes(String type) { return "NoiseTexture2D".equals(type); }

	/**
	 * A sub resource written as a .tres of its own: its sub resources first, it the [resource]; null when it names a file
	 * (an ExtResource: not in the project of its own)
	 */
	static String tres(GodotText.Section s, Map<String, GodotText.Section> sub) {
		LinkedHashMap<String, GodotText.Section> needed = new LinkedHashMap<>();
		if (!collect(s, sub, needed, 0)) return null;
		StringBuilder sb = new StringBuilder("[gd_resource type=\"").append(s.attr("type")).append("\" format=3]\n\n");
		for (Map.Entry<String, GodotText.Section> e : needed.entrySet()) {
			sb.append("[sub_resource type=\"").append(e.getValue().attr("type")).append("\" id=").append(GodotText.write(e.getKey())).append("]\n");
			props(sb, e.getValue());
		}
		sb.append("[resource]\n");
		props(sb, s);
		return sb.toString();
	}

	private static void props(StringBuilder sb, GodotText.Section s) {
		for (Map.Entry<String, Object> p : s.props.entrySet()) sb.append(p.getKey()).append(" = ").append(GodotText.write(p.getValue())).append('\n');
		sb.append('\n');
	}

	/** The sub resources a section's values name, each after those it names itself; false when one names a file */
	private static boolean collect(GodotText.Section s, Map<String, GodotText.Section> sub, LinkedHashMap<String, GodotText.Section> out, int depth) {
		if (depth > 16) return false;
		List<Object> refs = new ArrayList<>();
		for (Object v : s.props.values()) refs(v, refs);
		for (Object r : refs) {
			GodotText.Call c = (GodotText.Call) r;
			if (c.name.equals("ExtResource")) return false;
			String id = c.first();
			GodotText.Section t = sub.get(id);
			if (t == null) return false;
			if (out.containsKey(id)) continue;
			if (!collect(t, sub, out, depth + 1)) return false;
			out.put(id, t);
		}
		return true;
	}

	private static void refs(Object v, List<Object> out) {
		if (v instanceof GodotText.Call c) {
			if (c.name.equals("SubResource") || c.name.equals("ExtResource")) out.add(c);
			else for (Object a : c.args) refs(a, out);
		} else if (v instanceof List<?> l) for (Object a : l) refs(a, out);
		else if (v instanceof Map<?, ?> m) for (Object a : m.values()) refs(a, out);
	}

	/** The script Godot runs: each resource of jobs.txt loaded, its picture (once made: noise is made apart) written as a PNG */
	private static final String SCRIPT = """
		extends SceneTree

		func _initialize():
			_bake.call_deferred()

		func _bake():
			var names := FileAccess.get_file_as_string("res://jobs.txt").split("\\n", false)
			for name in names:
				var tex = load("res://" + name + ".tres")
				if tex == null or not tex.has_method("get_image"):
					continue
				var img: Image = null
				for i in 1200:
					img = tex.get_image()
					if img != null and not img.is_empty():
						break
					img = null
					await process_frame
				if img == null:
					continue
				if img.is_compressed():
					img.decompress()
				img.convert(Image.FORMAT_RGBA8)
				img.save_png(ProjectSettings.globalize_path("res://" + name + ".png"))
			quit()
		""";

	/**
	 * The pictures of the resources (key → .tres text) Godot made: key → picture. Empty when Godot is not found; a key is
	 * left out when Godot did not make its picture. why gets a line on what went wrong.
	 */
	static Map<String, BufferedImage> bake(Map<String, String> jobs, List<String> why) {
		Map<String, BufferedImage> out = new LinkedHashMap<>();
		if (jobs.isEmpty()) return out;
		File godot = GodotRuntime.godotProgram();
		if (godot == null) { why.add("Godot was not found (HZ_GODOT, /Applications, beside HyperZebra): it draws them"); return out; }
		Path work = null;
		try {
			work = Files.createTempDirectory("hz-godot-bake-");
			File dir = work.toFile(), home = new File(dir, "home");
			home.mkdirs();
			Files.writeString(new File(dir, "project.godot").toPath(), "config_version=5\n\n[application]\n\nconfig/name=\"HyperZebra pictures\"\n", StandardCharsets.UTF_8);
			Files.writeString(new File(dir, "bake.gd").toPath(), SCRIPT, StandardCharsets.UTF_8);
			List<String> keys = new ArrayList<>(jobs.keySet());
			StringBuilder list = new StringBuilder();
			for (int i = 0; i < keys.size(); i++) {
				Files.writeString(new File(dir, "job_" + i + ".tres").toPath(), jobs.get(keys.get(i)), StandardCharsets.UTF_8);
				list.append("job_").append(i).append('\n');
			}
			Files.writeString(new File(dir, "jobs.txt").toPath(), list.toString(), StandardCharsets.UTF_8);
			File log = new File(dir, "godot.log");
			ProcessBuilder pb = new ProcessBuilder(godot.getAbsolutePath(), "--headless", "--path", dir.getAbsolutePath(), "--script", "res://bake.gd")
				.redirectErrorStream(true).redirectOutput(ProcessBuilder.Redirect.appendTo(log));
			pb.environment().put("HOME", home.getAbsolutePath());
			pb.environment().put("APPDATA", home.getAbsolutePath());
			pb.environment().put("XDG_DATA_HOME", new File(home, ".local/share").getAbsolutePath());
			Process p = pb.start();
			if (!p.waitFor(90, TimeUnit.SECONDS)) {
				p.destroy();
				if (!p.waitFor(5, TimeUnit.SECONDS)) p.destroyForcibly();
				why.add("Godot took too long drawing them");
			}
			for (int i = 0; i < keys.size(); i++) {
				File png = new File(dir, "job_" + i + ".png");
				BufferedImage img = png.isFile() ? javax.imageio.ImageIO.read(png) : null;
				if (img != null) out.put(keys.get(i), img);
			}
			if (out.size() < keys.size() && why.isEmpty()) why.add("Godot did not draw " + (keys.size() - out.size()) + " of them");
		} catch (IOException e) {
			why.add("Godot could not be run: " + e.getMessage());
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			why.add("stopped while Godot drew them");
		} finally {
			if (work != null) try { CliSession.deleteTree(work); } catch (IOException e) { /* (a temporary folder) */ }
		}
		return out;
	}
}
