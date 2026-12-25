import java.io.ByteArrayInputStream;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * hz mcp's list_changes and undo_change (a script put back, a shader, a card left out and the stack opened again), the save
 * data tools (get_save_data, set_save_data: the scripts read the values at once; replace; delete_save_data), check_access
 * (unnamed, sameName, lowContrast, small; what is read on a card) and the recording tools (read_recording: summary, messages,
 * errors, samples, frame; resume_recording: the checkpoint's global back, save_stack refused there, go back home). The
 * recording is made here as the app's recorder writes one (CardRecording.Builder). Everything is under a temporary folder.
 */
public class HzMcpChangesSavesTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static Map<String, Object> map(Object o) { return HzMcpMediaTextTest.map(o); }
	static List<Object> list(Object o) { return HzMcpMediaTextTest.list(o); }

	public static void main(String[] a) throws Exception {
		Path work = Files.createTempDirectory("hz-mcp-changes-saves");
		Files.createDirectories(work.resolve("home"));
		File game = work.resolve("Game.hzb").toFile();
		try (HzMcpTest.Client c = new HzMcpTest.Client(work)) {
			c.request("initialize", LspJson.obj("protocolVersion", "2099-01-01"));
			check(!c.call("new_stack", "path", game.getPath()).error, "made");
			check(!c.call("set_script", "object", "stack", "script", String.join("\n",
				"on keepBest n", "  set the savedValue of \"best\" to n", "end keepBest")).error, "a stack script");
			check(!c.call("save_stack").error, "saved");
			changes(c);
			saves(c);
			access(c);
			recordings(c, work, game);
		}
		System.out.println("HzMcpChangesSavesTest passed");
	}

	static void changes(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("list_changes");
		check(!r.error && ((Number) map(r.json()).get("count")).intValue() == 0, "nothing yet: " + r.text());
		check(!c.call("set_script", "object", "stack", "script", "on keepBest n\n  set the savedValue of \"best\" to n * 2\nend keepBest").error, "change 1");
		check(!c.call("new_card", "name", "Second").error, "change 2: a card");
		check(!c.call("set_script", "object", "stack", "script", "on keepBest n\n  set the savedValue of \"best\" to n * 3\nend keepBest").error, "change 3");
		r = c.call("list_changes");
		Map<String, Object> m = map(r.json());
		Map<String, Object> st = map(list(m.get("stacks")).get(0));
		List<Object> ch = list(st.get("changes"));
		check(!r.error && ch.size() == 3 && "set_script".equals(map(ch.get(0)).get("tool")) && "new_card".equals(map(ch.get(1)).get("tool"))
			&& "change".equals(map(ch.get(1)).get("kind")), "three changes in order: " + r.text());
		String diff = String.valueOf(map(list(st.get("scripts")).get(0)).get("diff"));
		check(diff.contains("-  set the savedValue of \"best\" to n") && diff.contains("+  set the savedValue of \"best\" to n * 3"), "the script's diff with its file: " + diff);
		check(String.valueOf(map(st.get("saveStack")).get("scripts")).contains("stay unsaved"), "what each mode writes: " + st.get("saveStack"));
		// the newest: the script back to change 1's text
		r = c.call("undo_change");
		check(!r.error && ((Number) map(r.json()).get("changesLeft")).intValue() == 2, "the newest taken back: " + r.text());
		r = c.call("get_script", "object", "stack");
		check(r.text().contains("n * 2") && !r.text().contains("n * 3"), "the script as change 1 made it: " + r.text());
		// the card (change 2): the stack opened again without it
		r = c.call("undo_change", "change", 2);
		check(!r.error && String.valueOf(map(r.json()).get("note")).contains("opened again"), "the card left out: " + r.text());
		check(list(map(c.call("get_stack").json()).get("cards")).size() == 1, "one card again");
		check(c.call("get_script", "object", "stack").text().contains("n * 2"), "the script change kept through it");
		// change 1: the script as its file has it, nothing left
		r = c.call("undo_change", "change", 1);
		check(!r.error && ((Number) map(r.json()).get("changesLeft")).intValue() == 0, "all taken back: " + r.text());
		check(((Number) map(c.call("list_changes").json()).get("count")).intValue() == 0, "nothing to save");
		r = c.call("undo_change");
		check(r.error && r.text().contains("No change"), "nothing to take back: " + r.text());
		// a shader made and taken back: gone again
		r = c.call("set_shader3d", "text", String.join("\n", "shader3D \"glowtest\"", "  lighting pbr", "  param glow color 255,40,30",
			"  emissive = glow", "end shader3D"));
		check(!r.error && Boolean.TRUE.equals(map(r.json()).get("applied")), "a shader: " + r.text());
		check(String.valueOf(c.call("list_shaders3d").json()).contains("glowtest"), "the shader is there");
		r = c.call("undo_change");
		check(!r.error && String.valueOf(map(r.json()).get("note")).contains("gone"), "the shader taken back: " + r.text());
		check(!String.valueOf(c.call("list_shaders3d").json()).contains("glowtest"), "no glowtest shader any more");
	}

	static void saves(HzMcpTest.Client c) throws Exception {
		HzMcpTest.Result r = c.call("get_save_data");
		Map<String, Object> m = map(r.json());
		check(!r.error && list(m.get("slots")).isEmpty() && "1".equals(m.get("slotInUse")) && Boolean.FALSE.equals(map(m.get("read")).get("exists")), "no save yet: " + r.text());
		check(!c.call("run_script", "script", "keepBest 50").error, "the stack saves");
		r = c.call("get_save_data");
		m = map(r.json());
		check(list(m.get("slots")).size() == 1 && "50".equals(String.valueOf(map(map(m.get("read")).get("values")).get("best"))), "the slot the stack wrote: " + r.text());
		r = c.call("set_save_data", "values", LspJson.obj("best", 1200, "level", 5));
		check(!r.error, "written: " + r.text());
		r = c.call("evaluate", "expression", "the savedValue of \"best\" && the savedValue of \"level\"");
		check("1200 5".equals(map(r.json()).get("value")), "the scripts read the values at once: " + r.text());
		r = c.call("set_save_data", "values", LspJson.obj("level", 2), "replace", true);
		check(!r.error && map(map(r.json()).get("values")).size() == 1, "replaced: " + r.text());
		check("".equals(map(c.call("evaluate", "expression", "the savedValue of \"best\"").json()).get("value")), "best gone");
		r = c.call("set_save_data", "values", LspJson.obj("level", ""));
		check(!r.error && String.valueOf(map(r.json()).get("deleted")).contains("level"), "a value deleted with \"\": " + r.text());
		check(!c.call("set_save_data", "slot", "2", "values", LspJson.obj("level", 9)).error, "another slot");
		r = c.call("get_save_data", "slot", "2");
		check("9".equals(String.valueOf(map(map(map(r.json()).get("read")).get("values")).get("level"))) && list(map(r.json()).get("slots")).size() == 2, "slot 2 read: " + r.text());
		check(!c.call("delete_save_data", "slot", "2").error, "deleted");
		r = c.call("delete_save_data", "slot", "2");
		check(r.error && r.text().contains("no save slot"), "not there: " + r.text());
		check(c.call("set_save_data", "values", "x").error, "values is an object");
	}

	static void access(HzMcpTest.Client c) throws Exception {
		check(!c.call("new_part", "kind", "button", "name", "Go", "rect", List.of(10, 10, 110, 40), "script", "on mouseUp\n  go next\nend mouseUp").error, "Go 1");
		check(!c.call("new_part", "kind", "button", "name", "Go", "rect", List.of(10, 50, 110, 80), "script", "on mouseUp\n  go prev\nend mouseUp").error, "Go 2");
		HzMcpTest.Result r = c.call("new_part", "kind", "button", "rect", List.of(10, 90, 50, 130), "properties", LspJson.obj("name", "", "showName", false));
		check(!r.error, "an icon with no name: " + r.text());
		check(!c.call("new_part", "kind", "button", "name", "x", "rect", List.of(200, 10, 212, 22)).error, "a tiny button");
		r = c.call("new_part", "kind", "field", "name", "Faint", "rect", List.of(200, 50, 400, 100),
			"properties", LspJson.obj("style", "opaque", "color", "190,190,190", "backColor", "255,255,255"));
		check(!r.error, "a faint field: " + r.text());
		r = c.call("check_access");
		Map<String, Object> m = map(r.json());
		Map<String, Object> by = map(m.get("byKind"));
		check(!r.error && num(by.get("unnamed")) == 1 && num(by.get("sameName")) == 1 && num(by.get("small")) == 1 && num(by.get("lowContrast")) == 1,
			"each kind found once: " + r.text());
		String text = r.text();
		check(text.contains("Card button 3") && text.contains("set_properties"), "the unnamed one as it is read, and the fix: " + text);
		r = c.call("check_access", "card", "1");
		List<Object> reads = list(map(r.json()).get("reads"));
		check(!r.error && reads.size() == 5 && "Go".equals(map(reads.get(0)).get("name")) && "button".equals(map(reads.get(0)).get("role")), "what is read on the card: " + r.text());
	}

	static int num(Object o) { return o == null ? 0 : ((Number) o).intValue(); }

	static void recordings(HzMcpTest.Client c, Path work, File game) throws Exception {
		check(!c.call("save_stack").error, "the parts saved");
		Map<String, Object> st = map(c.call("get_stack").json());
		int cardId = ((Number) map(st.get("currentCard")).get("id")).intValue();
		Path take = work.resolve("Bug.hzreplay");
		write(take, game, cardId);
		// ---- read it
		HzMcpTest.Result r = c.call("read_recording", "file", take.toString());
		Map<String, Object> m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("ofTheStackOpenHere")) && num(m.get("errors")) == 1 && num(m.get("messages")) == 2
			&& list(m.get("checkpoints")).size() == 1 && Boolean.TRUE.equals(m.get("debugTrack")), "the summary: " + r.text());
		r = c.call("read_recording", "file", take.toString(), "part", "messages", "filter", "mouse");
		List<Object> rows = list(map(r.json()).get("messages"));
		check(!r.error && rows.size() == 1 && String.valueOf(map(rows.get(0)).get("path")).contains("[passed") && String.valueOf(map(rows.get(0)).get("path")).endsWith("[handled 2.0 ms]"),
			"a message with its path: " + r.text());
		r = c.call("read_recording", "file", take.toString(), "part", "errors");
		check(!r.error && r.text().contains("Expected a value") && r.text().contains("\"line\":5") && r.text().contains("broken"), "the error and its message: " + r.text());
		r = c.call("read_recording", "file", take.toString(), "part", "samples");
		check(!r.error && list(map(r.json()).get("samples")).size() == 2, "CPU and memory: " + r.text());
		r = c.call("read_recording", "file", take.toString(), "part", "frame", "at_ms", 600);
		check(!r.error && r.image != null && r.image.length > 0, "a frame: " + r.text());
		check(c.call("read_recording", "file", work.resolve("nope.hzreplay").toString()).error, "no such file");
		// ---- resume its checkpoint: the global back, no save there, home again
		r = c.call("resume_recording", "file", take.toString(), "at_ms", 800);
		check(!r.error, "resumed: " + r.text());
		m = map(r.json());
		check(!r.error && Boolean.TRUE.equals(m.get("resumed")) && m.get("resumedFrom") != null, "resumed: " + r.text());
		r = c.call("run_script", "script", "global gLevel\nput gLevel into msg");
		check(String.valueOf(map(r.json()).get("messageBox")).contains("7"), "the checkpoint's global: " + r.text());
		r = c.call("save_stack");
		check(r.error && r.text().contains("not saved"), "no save of a resumed copy: " + r.text());
		check(!c.call("reset_stack").error && "Game".equals(map(c.call("get_stack").json()).get("stack"))
			&& map(c.call("get_stack").json()).get("awayNote") == null, "home again");
	}

	/** A recording of the stack as the app's recorder writes it: a frame at 0 and 500 ms, a checkpoint at 500 ms (the stack as it
	 *  is, the global gLevel 7), and a debug track: mouseUp passed by a button and taken by the card, a broken handler's error */
	static void write(Path take, File stack, int cardId) throws Exception {
		String source = java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256")
			.digest(stack.getCanonicalPath().getBytes(StandardCharsets.UTF_8)));
		byte[] model;
		try (java.util.zip.ZipFile z = new java.util.zip.ZipFile(stack)) { model = z.getInputStream(z.getEntry("_stack.xml")).readAllBytes(); }
		ByteArrayOutputStream state = new ByteArrayOutputStream();
		try (DataOutputStream o = new DataOutputStream(state)) {
			o.writeInt(1); o.writeUTF("glevel"); byte[] v = "7".getBytes(StandardCharsets.UTF_8); o.writeInt(v.length); o.write(v); o.writeBoolean(false);
			o.writeLong(0); o.writeUTF("stopped"); o.writeInt(0); // (no animations)
			o.writeByte(1); o.writeLong(0); o.writeBoolean(false); o.writeBoolean(false); // (no AddColor)
		}
		ByteArrayOutputStream trace = new ByteArrayOutputStream();
		try (DataOutputStream o = new DataOutputStream(trace)) {
			o.writeInt(0x485A5401);
			String[] strings = {"mouseUp", "card button \"Go\"", "card 1", "broken", "stack \"Game\"", "Expected a value", "put 1 into"};
			o.writeInt(strings.length);
			for (String s : strings) { byte[] b = s.getBytes(StandardCharsets.UTF_8); o.writeInt(b.length); o.write(b); }
			o.writeInt(2);
			// mouseUp at 100 ms: the button passed it, the card took it
			o.writeLong(100_000); o.writeLong(3_000); o.writeInt(0); o.writeInt(-1); o.writeInt(0); o.writeBoolean(false); o.writeInt(1);
			o.writeInt(0); o.writeByte(2);
			o.writeInt(1); o.writeBoolean(true); o.writeByte(1); o.writeLong(1_000);
			o.writeInt(2); o.writeBoolean(true); o.writeByte(0); o.writeLong(2_000);
			// broken at 300 ms: an error in the stack's handler
			o.writeLong(300_000); o.writeLong(500); o.writeInt(0); o.writeInt(-1); o.writeInt(3); o.writeBoolean(false); o.writeInt(2);
			o.writeInt(0); o.writeByte(1);
			o.writeInt(4); o.writeBoolean(true); o.writeByte(-1); o.writeLong(500);
			o.writeInt(2);
			for (long us : new long[] {100_000, 200_000}) { o.writeLong(us); o.writeFloat(12.5f); o.writeFloat(10f); o.writeFloat(2f); o.writeLong(50L << 20); o.writeLong(80L << 20); o.writeLong(512L << 20); o.writeInt(1); o.writeLong(3); }
			o.writeInt(1);
			o.writeLong(300_000); o.writeInt(1); byte[] e = strings[5].getBytes(StandardCharsets.UTF_8); o.writeInt(e.length); o.write(e);
			byte[] s6 = strings[6].getBytes(StandardCharsets.UTF_8); o.writeInt(s6.length); o.write(s6); o.writeInt(4); o.writeInt(4);
			o.writeLong(0); o.writeLong(5);
		}
		try (var builder = new CardRecording.Builder(source, 64, 48)) {
			java.awt.image.BufferedImage frame = new java.awt.image.BufferedImage(64, 48, java.awt.image.BufferedImage.TYPE_INT_RGB);
			builder.frame(0, frame);
			builder.frame(500_000, frame);
			builder.checkpoint(500_000, cardId, model, state.toByteArray());
			builder.trace(ReplayTrace.read(new ByteArrayInputStream(trace.toByteArray()), 1_000_000));
			try (var recording = builder.finish(1_000_000)) { recording.save(take, false); }
		}
	}
}
