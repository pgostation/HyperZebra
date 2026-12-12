import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Clips added to a .glb (ENGINE-ASSETS-SPEC-ja.md §2, F4: Unity's .anim on the model it moves): the file read, each clip's
 * channels (a node's translation, rotation or scale, sampled at the times given) put after its data as new accessors, and
 * the file written again. The node a channel moves is found by its path of names from a root (or the end of one).
 */
final class GlbAnimations {
	private GlbAnimations() {}

	/** One channel: the node's index, "translation" / "rotation" / "scale", the times (s) and the values (3 or 4 a time) */
	static final class Channel {
		final int node; final String path; final float[] times, values;
		Channel(int node, String path, float[] times, float[] values) { this.node = node; this.path = path; this.times = times; this.values = values; }
	}
	static final class Clip { final String name; final List<Channel> channels = new ArrayList<>(); Clip(String name) { this.name = name; } }

	/** The glb's JSON and data */
	static final class Glb {
		final Map<String,Object> json; final ByteArrayOutputStream bin = new ByteArrayOutputStream();
		Glb(Map<String,Object> json, byte[] bin) { this.json = json; this.bin.write(bin, 0, bin.length); }

		@SuppressWarnings("unchecked")
		List<Object> list(String key) {
			Object v = json.get(key);
			if (v instanceof List) return (List<Object>) v;
			List<Object> l = new ArrayList<>(); json.put(key, l); return l;
		}
		/** Each node's name path from its root ("Armature/Hips/Spine") */
		@SuppressWarnings("unchecked")
		List<String> paths() {
			List<Object> nodes = list("nodes");
			String[] p = new String[nodes.size()];
			int[] parent = new int[nodes.size()];
			java.util.Arrays.fill(parent, -1);
			for (int i = 0; i < nodes.size(); i++) {
				Object ch = ((Map<String,Object>) nodes.get(i)).get("children");
				if (ch instanceof List<?> l) for (Object c : l) if (c instanceof Double d && d.intValue() < parent.length) parent[d.intValue()] = i;
			}
			List<String> out = new ArrayList<>();
			for (int i = 0; i < nodes.size(); i++) {
				StringBuilder b = new StringBuilder();
				int k = i, guard = 0;
				while (k >= 0 && guard++ < 256) {
					Object n = ((Map<String,Object>) nodes.get(k)).get("name");
					b.insert(0, (b.length() > 0 ? "/" : "")).insert(0, n == null ? "" : n.toString());
					k = parent[k];
				}
				out.add(b.toString());
			}
			return out;
		}
		/** The node a path names: the whole path from a root, else the shortest path that ends with it; -1 for none */
		int node(String path, List<String> paths) {
			if (path.isEmpty()) return -1;
			int best = -1;
			for (int i = 0; i < paths.size(); i++) {
				String p = paths.get(i);
				if (p.equals(path)) return i;
				if (p.endsWith("/" + path) && (best < 0 || p.length() < paths.get(best).length())) best = i;
			}
			return best;
		}
		/** The names of its clips */
		@SuppressWarnings("unchecked")
		List<String> clipNames() {
			List<String> out = new ArrayList<>();
			for (Object a : list("animations")) { Object n = ((Map<String,Object>) a).get("name"); out.add(n == null ? "" : n.toString()); }
			return out;
		}

		private int floats(float[] v, int comps, boolean minMax) {
			while (bin.size() % 4 != 0) bin.write(0);
			int off = bin.size();
			for (float f : v) { int b = Float.floatToIntBits(f); bin.write(b); bin.write(b >> 8); bin.write(b >> 16); bin.write(b >> 24); }
			List<Object> views = list("bufferViews");
			Map<String,Object> view = new LinkedHashMap<>();
			view.put("buffer", 0.0); view.put("byteOffset", (double) off); view.put("byteLength", (double) (v.length * 4));
			views.add(view);
			Map<String,Object> acc = new LinkedHashMap<>();
			acc.put("bufferView", (double) (views.size() - 1)); acc.put("componentType", 5126.0);
			acc.put("count", (double) (v.length / comps)); acc.put("type", comps == 1 ? "SCALAR" : comps == 3 ? "VEC3" : "VEC4");
			if (minMax) {
				float lo = Float.MAX_VALUE, hi = -Float.MAX_VALUE;
				for (float f : v) { lo = Math.min(lo, f); hi = Math.max(hi, f); }
				acc.put("min", new ArrayList<Object>(List.of((double) lo))); acc.put("max", new ArrayList<Object>(List.of((double) hi)));
			}
			List<Object> accs = list("accessors");
			accs.add(acc);
			return accs.size() - 1;
		}

		void add(Clip c) {
			List<Object> channels = new ArrayList<>(), samplers = new ArrayList<>();
			for (Channel ch : c.channels) {
				int in = floats(ch.times, 1, true), out = floats(ch.values, ch.path.equals("rotation") ? 4 : 3, false);
				Map<String,Object> s = new LinkedHashMap<>();
				s.put("input", (double) in); s.put("output", (double) out); s.put("interpolation", "LINEAR");
				samplers.add(s);
				Map<String,Object> t = new LinkedHashMap<>();
				t.put("node", (double) ch.node); t.put("path", ch.path);
				Map<String,Object> chn = new LinkedHashMap<>();
				chn.put("sampler", (double) (samplers.size() - 1)); chn.put("target", t);
				channels.add(chn);
			}
			Map<String,Object> a = new LinkedHashMap<>();
			a.put("name", c.name); a.put("channels", channels); a.put("samplers", samplers);
			list("animations").add(a);
		}

		@SuppressWarnings("unchecked")
		byte[] write() {
			while (bin.size() % 4 != 0) bin.write(0);
			List<Object> bufs = list("buffers");
			if (bufs.isEmpty()) bufs.add(new LinkedHashMap<String,Object>());
			((Map<String,Object>) bufs.get(0)).put("byteLength", (double) bin.size());
			byte[] js = HzJson.write(json, false).getBytes(StandardCharsets.UTF_8);
			byte[] body = bin.toByteArray();
			int jl = (js.length + 3) & ~3, bl = (body.length + 3) & ~3;
			int total = 12 + 8 + jl + 8 + bl;
			byte[] o = new byte[total];
			put(o, 0, 0x46546C67); put(o, 4, 2); put(o, 8, total);
			put(o, 12, jl); put(o, 16, 0x4E4F534A);
			System.arraycopy(js, 0, o, 20, js.length);
			for (int i = js.length; i < jl; i++) o[20 + i] = ' ';
			put(o, 20 + jl, bl); put(o, 24 + jl, 0x004E4942);
			System.arraycopy(body, 0, o, 28 + jl, body.length);
			return o;
		}
	}

	/** A .glb read (its JSON chunk and binary chunk) */
	static Glb read(byte[] b) {
		if (b.length < 20 || le(b, 0) != 0x46546C67) throw new IllegalArgumentException("This is not a .glb file");
		int jl = le(b, 12);
		if (le(b, 16) != 0x4E4F534A || 20 + jl > b.length) throw new IllegalArgumentException("The .glb file is broken");
		Map<String,Object> json = HzJson.object(new String(b, 20, jl, StandardCharsets.UTF_8).trim());
		byte[] bin = new byte[0];
		int at = 20 + jl;
		if (at + 8 <= b.length && le(b, at + 4) == 0x004E4942) {
			int bl = Math.min(le(b, at), b.length - at - 8);
			bin = java.util.Arrays.copyOfRange(b, at + 8, at + 8 + bl);
		}
		if (json.get("buffers") instanceof List<?> l && !l.isEmpty() && ((Map<?, ?>) l.get(0)).containsKey("uri")) throw new IllegalArgumentException("The .glb keeps its data in another file");
		return new Glb(json, bin);
	}

	private static int le(byte[] b, int at) { return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8 | (b[at + 2] & 0xff) << 16 | (b[at + 3] & 0xff) << 24; }
	private static void put(byte[] b, int at, int v) { b[at] = (byte) v; b[at + 1] = (byte) (v >> 8); b[at + 2] = (byte) (v >> 16); b[at + 3] = (byte) (v >> 24); }
}
