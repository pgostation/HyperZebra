import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's read_recording: a stack recording (.hzreplay, the app's Record Stack…) as the replay window shows it, for an
 * assistant: what it is (length, size, the checkpoints, whether it is of the stack open here), its debug track (ReplayTrace:
 * the messages with their paths and handlers, the script errors, CPU and memory), and a frame at a time as a picture.
 * resume_recording (HzMcp) opens a checkpoint of it as the replay window's Resume Operations Here does.
 */
final class HzMcpRecording {
	private HzMcpRecording() {}

	/** The recording at a path the user gave (a .hzreplay that is there) */
	static File fileOf(Map<String, Object> a) throws HzMcp.ToolError {
		File f = new File(HzMcp.need(a, "file")).getAbsoluteFile();
		if (!f.isFile()) throw new HzMcp.ToolError("No such file: " + f.getPath());
		if (!f.getName().toLowerCase(Locale.ROOT).endsWith(".hzreplay")) throw new HzMcp.ToolError("Not a stack recording (.hzreplay): " + f.getPath());
		return f;
	}

	/** The recording opened (no temporary folder: closing it deletes the one it is given) */
	static CardRecording open(File f) throws HzMcp.ToolError {
		try { return CardRecording.open(f.toPath(), null); }
		catch (IOException | RuntimeException e) { throw new HzMcp.ToolError("The recording could not be read: " + e.getMessage()); }
	}

	/** The SHA-256 the recording keeps of the stack it was made of (CardRecording.sourceOf): of the user's stack file */
	static String sourceOf(File stackFile) {
		String path;
		try { path = stackFile.getCanonicalPath(); } catch (IOException e) { path = stackFile.toPath().normalize().toString(); }
		try {
			byte[] bytes = path.getBytes(java.nio.charset.StandardCharsets.UTF_8);
			return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
		} catch (java.security.NoSuchAlgorithmException e) { throw new AssertionError(e); }
	}

	/** read_recording: part summary (default), messages, errors, samples or frame */
	static HzMcp.Reply read(Map<String, Object> a, File stackHere) throws HzMcp.ToolError {
		File f = fileOf(a);
		String part = HzMcp.str(a, "part");
		if (part == null || part.isBlank()) part = "summary";
		try (CardRecording r = open(f)) {
			if (part.equals("frame")) return frame(r, a);
			if (part.equals("summary")) return new HzMcp.Reply().json(summary(r, f, stackHere));
			if (!r.hasTrace()) throw new HzMcp.ToolError("This recording has no debug track (messages, CPU and memory): it was made with "
				+ "\"Record Messages, CPU and Memory\" off, or by an older HyperZebra. part \"frame\" shows its pictures.");
			ReplayTrace t = trace(r);
			switch (part) {
				case "messages": return new HzMcp.Reply().json(messages(t, a));
				case "errors": return new HzMcp.Reply().json(errors(t, a));
				case "samples": return new HzMcp.Reply().json(samples(t, a));
				default: throw new HzMcp.ToolError("part is summary, messages, errors, samples or frame");
			}
		} catch (IOException e) {
			throw new HzMcp.ToolError("The recording could not be read: " + e.getMessage());
		}
	}

	private static ReplayTrace trace(CardRecording r) throws HzMcp.ToolError {
		try { return r.trace(); } catch (IOException | RuntimeException e) { throw new HzMcp.ToolError("The recording's debug track could not be read: " + e.getMessage()); }
	}

	static String ms(long us) { return String.format(Locale.ROOT, "%.1f", us / 1000.0); }
	static double msNum(long us) { return Math.round(us / 100.0) / 10.0; }

	private static Map<String, Object> summary(CardRecording r, File f, File stackHere) throws HzMcp.ToolError {
		Map<String, Object> m = LspJson.obj("file", f.getPath(), "durationMs", msNum(r.duration), "size", List.of(r.width, r.height));
		if (stackHere != null) m.put("ofTheStackOpenHere", r.source.equals(sourceOf(stackHere)));
		List<Object> points = new ArrayList<>();
		int count = r.checkpointAt(r.duration) + 1;
		for (int i = 0; i < count && points.size() < 200; i++) {
			CardRecording.Point p = r.point(i);
			points.add(LspJson.obj("atMs", msNum(p.us()), "card", "card:" + p.card()));
		}
		m.put("checkpoints", points);
		if (count > points.size()) m.put("moreCheckpoints", count - points.size());
		m.put("audio", r.hasAudio());
		m.put("debugTrack", r.hasTrace());
		if (r.hasTrace()) {
			ReplayTrace t = trace(r);
			m.put("messages", t.messages.size());
			if (t.dropped > 0) m.put("messagesNotRecorded", t.dropped);
			if (t.quiet > 0) m.put("idleLeftOut", t.quiet);
			m.put("errors", t.errors.size());
			List<Object> first = new ArrayList<>();
			for (int i = 0; i < Math.min(5, t.errors.size()); i++) first.add(error(t, t.errors.get(i)));
			if (!first.isEmpty()) m.put("firstErrors", first);
			// the messages sent most, and the handlers that took longest in all
			Map<String, long[]> by = new LinkedHashMap<>();
			for (ReplayTrace.Message msg : t.messages) {
				long[] c = by.computeIfAbsent(t.string(msg.name), k -> new long[3]);
				c[0]++;
				for (ReplayTrace.Step s : msg.steps) if (s.handler()) { c[1]++; c[2] += s.durUs(); }
			}
			List<Map.Entry<String, long[]>> rows = new ArrayList<>(by.entrySet());
			rows.sort((x, y) -> Long.compare(y.getValue()[2], x.getValue()[2]));
			List<Object> busiest = new ArrayList<>();
			for (int i = 0; i < Math.min(10, rows.size()); i++) {
				long[] c = rows.get(i).getValue();
				busiest.add(LspJson.obj("message", rows.get(i).getKey(), "sent", c[0], "handled", c[1], "handlerMs", msNum(c[2])));
			}
			m.put("busiestMessages", busiest);
			if (!t.samples.isEmpty()) {
				double cpuMax = 0, cpuSum = 0, scriptMax = 0; long heapMax = 0;
				for (ReplayTrace.Sample s : t.samples) {
					cpuMax = Math.max(cpuMax, s.cpu()); cpuSum += s.cpu(); scriptMax = Math.max(scriptMax, s.script()); heapMax = Math.max(heapMax, s.used());
				}
				m.put("cpu", LspJson.obj("averagePercent", Math.round(cpuSum / t.samples.size() * 10) / 10.0, "maxPercent", Math.round(cpuMax * 10) / 10.0,
					"scriptThreadMaxPercent", Math.round(scriptMax * 10) / 10.0, "heapUsedMaxMB", Math.round(heapMax / 104857.6) / 10.0));
			}
		}
		m.put("note", "part messages (filter, handled_only, from_ms, to_ms, offset, limit), errors and samples read the debug track; part frame "
			+ "with at_ms shows the card then. resume_recording {file, at_ms} opens the checkpoint before a time, as the replay window's "
			+ "Resume Operations Here does (the stack open here must be the one recorded).");
		return m;
	}

	private static Map<String, Object> messages(ReplayTrace t, Map<String, Object> a) {
		String filter = HzMcp.str(a, "filter");
		String f = filter == null || filter.isBlank() ? null : filter.trim().toLowerCase(Locale.ROOT);
		boolean handledOnly = HzMcp.bool(a, "handled_only", false);
		long from = a.get("from_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : 0;
		long to = a.get("to_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : Long.MAX_VALUE;
		int offset = Math.max(0, HzMcp.num(a, "offset", 0)), limit = Math.max(1, Math.min(500, HzMcp.num(a, "limit", 100)));
		List<Object> rows = new ArrayList<>();
		int matched = 0;
		for (int i = Math.max(0, t.messageAt(from - 1) + 1); i < t.messages.size(); i++) {
			ReplayTrace.Message msg = t.messages.get(i);
			if (msg.us > to) break;
			if (handledOnly && !msg.handled()) continue;
			String name = t.string(msg.name);
			if (f != null && !name.toLowerCase(Locale.ROOT).contains(f) && !t.string(msg.target).toLowerCase(Locale.ROOT).contains(f)) continue;
			if (matched++ < offset || rows.size() >= limit) continue;
			Map<String, Object> e = LspJson.obj("index", i, "atMs", msNum(msg.us), "ms", msNum(msg.durUs), "kind", msg.function ? "function" : "message",
				"message", name, "target", t.string(msg.target), "path", path(t, msg));
			if (msg.params != null && !msg.params.isEmpty()) e.put("params", msg.params);
			if (msg.parent >= 0) e.put("sentBy", msg.parent);
			if (msg.failed()) e.put("error", true);
			rows.add(e);
		}
		Map<String, Object> m = LspJson.obj("messages", rows, "matched", matched, "offset", offset);
		if (matched > offset + rows.size()) m.put("more", matched - offset - rows.size());
		return m;
	}

	/** The message's path: the objects it went through, with what each handler did and how long it took */
	static String path(ReplayTrace t, ReplayTrace.Message m) {
		StringBuilder b = new StringBuilder();
		for (ReplayTrace.Step s : m.steps) {
			if (b.length() > 0) b.append(" → ");
			b.append(t.string(s.object()));
			if (s.handler()) b.append(" [").append(s.ret() < 0 ? "error" : s.ret() == 1 ? "passed" : "handled").append(' ').append(ms(s.durUs())).append(" ms]");
		}
		if (!m.taken()) b.append(b.length() > 0 ? " → " : "").append("HyperCard");
		return b.toString();
	}

	private static Map<String, Object> error(ReplayTrace t, ReplayTrace.ScriptError e) {
		Map<String, Object> m = LspJson.obj("atMs", msNum(e.us()), "error", e.text(), "object", t.string(e.object()), "line", e.line() + 1, "statement", e.statement());
		if (e.message() >= 0) {
			ReplayTrace.Message msg = t.messages.get(e.message());
			m.put("inMessage", LspJson.obj("index", e.message(), "message", t.string(msg.name), "path", path(t, msg)));
		}
		return m;
	}

	private static Map<String, Object> errors(ReplayTrace t, Map<String, Object> a) {
		int offset = Math.max(0, HzMcp.num(a, "offset", 0)), limit = Math.max(1, Math.min(500, HzMcp.num(a, "limit", 100)));
		List<Object> rows = new ArrayList<>();
		for (int i = offset; i < t.errors.size() && rows.size() < limit; i++) rows.add(error(t, t.errors.get(i)));
		Map<String, Object> m = LspJson.obj("errors", rows, "count", t.errors.size(), "offset", offset);
		if (t.errors.size() > offset + rows.size()) m.put("more", t.errors.size() - offset - rows.size());
		return m;
	}

	/** CPU and memory, at most limit points (the samples are every 100 ms: several taken together, their highest) */
	private static Map<String, Object> samples(ReplayTrace t, Map<String, Object> a) {
		long from = a.get("from_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : 0;
		long to = a.get("to_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : Long.MAX_VALUE;
		int limit = Math.max(1, Math.min(500, HzMcp.num(a, "limit", 100)));
		List<ReplayTrace.Sample> in = new ArrayList<>();
		for (ReplayTrace.Sample s : t.samples) if (s.us() >= from && s.us() <= to) in.add(s);
		int per = Math.max(1, (in.size() + limit - 1) / limit);
		List<Object> rows = new ArrayList<>();
		for (int i = 0; i < in.size(); i += per) {
			float cpu = 0, script = 0, ui = 0; long used = 0; int gc = 0;
			for (int j = i; j < Math.min(in.size(), i + per); j++) {
				ReplayTrace.Sample s = in.get(j);
				cpu = Math.max(cpu, s.cpu()); script = Math.max(script, s.script()); ui = Math.max(ui, s.ui()); used = Math.max(used, s.used()); gc = s.gcCount();
			}
			rows.add(LspJson.obj("atMs", msNum(in.get(i).us()), "cpu", Math.round(cpu * 10) / 10.0, "script", Math.round(script * 10) / 10.0,
				"ui", Math.round(ui * 10) / 10.0, "heapMB", Math.round(used / 104857.6) / 10.0, "gcCount", gc));
		}
		return LspJson.obj("samples", rows, "each", per * 100 + " ms", "note", "cpu, script (the script thread) and ui: percent of one core, the highest in each step");
	}

	private static HzMcp.Reply frame(CardRecording r, Map<String, Object> a) throws HzMcp.ToolError, IOException {
		long at = a.get("at_ms") instanceof Number n ? Math.round(n.doubleValue() * 1000) : 0;
		at = Math.max(0, Math.min(r.duration, at));
		int index = r.frameAt(at);
		java.awt.image.BufferedImage img = r.frame(index);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		javax.imageio.ImageIO.write(img, "png", out);
		return new HzMcp.Reply().json(LspJson.obj("atMs", msNum(at), "frame", index, "size", List.of(img.getWidth(), img.getHeight()))).image(out.toByteArray());
	}

	/** resume_recording's checkpoint: its index, its card and the state (globals, animations, AddColor) */
	record Checkpoint(int index, long us, int card, byte[] state) {}

	/** The checkpoint at or before at (μs) copied out as a stack (the recording's stack XML with the stack's files: the copy
	 *  the session reads, source) to target; its state read */
	static Checkpoint copyOut(CardRecording r, long at, OStack source, Path target) throws HzMcp.ToolError {
		int index = r.checkpointAt(at);
		if (index < 0) throw new HzMcp.ToolError("There is no checkpoint at or before " + ms(at) + " ms (read_recording lists them)");
		CardRecording.Point p = r.point(index);
		try (var in = r.state(index)) {
			byte[] state = in.readNBytes(64 * 1024 * 1024 + 1);
			if (state.length > 64 * 1024 * 1024) throw new IOException("The recording is damaged or unsupported.");
			ReplayCheckpoint.copyStack(r, index, source, target);
			return new Checkpoint(index, p.us(), p.card(), state);
		} catch (IOException | RuntimeException e) {
			throw new HzMcp.ToolError("The checkpoint could not be copied out: " + e.getMessage());
		}
	}
}
