import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Godot 4's binary resource files (.res, "RSRC"): the main resource's properties as the values GodotText gives for a .tres
 * file's [resource] - the packed arrays as calls (PackedVector2Array(x, y, …)), arrays and dictionaries as lists and maps,
 * resources inside the file as SubResource("n") and other files as ExtResource("n"). Not read: the compressed ones ("RSCC")
 * and files of another version's layout; an IllegalArgumentException says why.
 */
final class GodotResource {
	private final ByteBuffer b;
	private final boolean real64;
	private String[] strings;
	/** The files it names: n → path */
	final Map<String, String> ext = new LinkedHashMap<>();
	/** The resources in it, the main one last */
	final Map<String, GodotText.Section> subs = new LinkedHashMap<>();
	/** The main resource: its type, its properties */
	GodotText.Section main;

	static boolean is(byte[] d) { return d.length > 64 && d[0] == 'R' && d[1] == 'S' && (d[2] == 'R' || d[2] == 'C') && d[3] == 'C'; }

	static GodotResource read(byte[] d) {
		if (!is(d)) throw new IllegalArgumentException("not a Godot binary resource");
		if (d[2] == 'C') throw new IllegalArgumentException("a compressed Godot resource");
		try { return new GodotResource(d); }
		catch (java.nio.BufferUnderflowException | IndexOutOfBoundsException | NegativeArraySizeException e) { throw new IllegalArgumentException("a Godot resource cut short"); }
	}

	private GodotResource(byte[] d) {
		b = ByteBuffer.wrap(d).order(ByteOrder.LITTLE_ENDIAN);
		b.position(4);
		if (b.getInt() != 0) b.order(ByteOrder.BIG_ENDIAN);
		b.getInt(); // (64-bit numbers in the file: the flag below says whether vectors are)
		int major = b.getInt();
		b.getInt();
		int format = b.getInt();
		if (major != 4 || format < 4 || format > 6) throw new IllegalArgumentException("a resource of Godot " + major + " (format " + format + ")");
		String type = text();
		b.getLong(); // (import data)
		int flags = b.getInt();
		b.getLong(); // (its uid)
		real64 = (flags & 4) != 0;
		if ((flags & 8) != 0) text(); // (a script's class)
		for (int i = 0; i < 11; i++) b.getInt();
		strings = new String[count(4)];
		for (int i = 0; i < strings.length; i++) strings[i] = text();
		int n = count(8);
		for (int i = 0; i < n; i++) {
			text();
			String path = text();
			if ((flags & 2) != 0) b.getLong();
			ext.put(Integer.toString(i), path);
		}
		n = count(12);
		String[] paths = new String[n];
		long[] at = new long[n];
		for (int i = 0; i < n; i++) { paths[i] = text(); at[i] = b.getLong(); }
		for (int i = 0; i < n; i++) {
			if (at[i] < 0 || at[i] >= d.length) throw new IllegalArgumentException("a Godot resource cut short");
			b.position((int) at[i]);
			boolean last = i == n - 1;
			GodotText.Section s = new GodotText.Section(last ? "resource" : "sub_resource");
			s.attrs.put("type", text());
			String id = paths[i].startsWith("local://") ? paths[i].substring(8) : Integer.toString(i);
			s.attrs.put("id", id);
			int props = count(8);
			for (int k = 0; k < props; k++) { String name = name(); s.props.put(name, value(0)); }
			if (last) { s.attrs.put("type", type); main = s; }
			else subs.put(id, s);
		}
		if (main == null) throw new IllegalArgumentException("a Godot resource with nothing in it");
	}

	/** A number of things at least so many bytes each: not more than the file can hold */
	private int count(int each) {
		int n = b.getInt();
		if (n < 0 || (long) n * each > b.remaining()) throw new IllegalArgumentException("a Godot resource cut short");
		return n;
	}

	private String text() { return text(count(1)); }
	private String text(int n) {
		if (n < 0 || n > b.remaining()) throw new IllegalArgumentException("a Godot resource cut short");
		byte[] t = new byte[n];
		b.get(t);
		while (n > 0 && t[n - 1] == 0) n--;
		return new String(t, 0, n, StandardCharsets.UTF_8);
	}

	private String name() {
		int id = b.getInt();
		if (id < 0) return text(id & 0x7fffffff);
		return strings[id];
	}

	private double real() { return real64 ? b.getDouble() : b.getFloat(); }

	private GodotText.Call reals(String type, int n) {
		List<Object> a = new ArrayList<>();
		for (int i = 0; i < n; i++) a.add(real());
		return new GodotText.Call(type, a);
	}

	private GodotText.Call ints(String type, int n) {
		List<Object> a = new ArrayList<>();
		for (int i = 0; i < n; i++) a.add((double) b.getInt());
		return new GodotText.Call(type, a);
	}

	private Object value(int depth) {
		if (depth > 32) throw new IllegalArgumentException("a Godot resource too deep");
		int t = b.getInt(), w = real64 ? 8 : 4;
		switch (t) {
			case 1: return null;
			case 2: return b.getInt() != 0;
			case 3: return (double) b.getInt();
			case 4: return (double) b.getFloat();
			case 5: return text();
			case 10: return reals("Vector2", 2);
			case 11: return reals("Rect2", 4);
			case 12: return reals("Vector3", 3);
			case 13: return reals("Plane", 4);
			case 14: return reals("Quaternion", 4);
			case 15: return reals("AABB", 6);
			case 16: return reals("Basis", 9);
			case 17: return reals("Transform3D", 12);
			case 18: return reals("Transform2D", 6);
			case 20: { List<Object> a = new ArrayList<>(); for (int i = 0; i < 4; i++) a.add((double) b.getFloat()); return new GodotText.Call("Color", a); }
			case 22: {
				int names = b.getShort() & 0xffff, sub = b.getShort() & 0xffff;
				boolean abs = (sub & 0x8000) != 0;
				StringBuilder s = new StringBuilder(abs ? "/" : "");
				for (int i = 0; i < names; i++) s.append(i > 0 ? "/" : "").append(name());
				for (int i = 0; i < (sub & 0x7fff); i++) s.append(':').append(name());
				return new GodotText.Call("NodePath", new ArrayList<>(List.of(s.toString())));
			}
			case 23: return (double) b.getInt();
			case 24: switch (b.getInt()) { // (an object: none, a file by its path, one in this file, a file in the list)
				case 0: return null;
				case 1: text(); return new GodotText.Call("Resource", new ArrayList<>(List.of(text())));
				case 2: return new GodotText.Call("SubResource", new ArrayList<>(List.of(Integer.toString(b.getInt()))));
				case 3: return new GodotText.Call("ExtResource", new ArrayList<>(List.of(Integer.toString(b.getInt()))));
				default: throw new IllegalArgumentException("an object of a kind not known in a Godot resource");
			}
			case 26: {
				int n = b.getInt() & 0x7fffffff;
				Map<Object, Object> m = new LinkedHashMap<>();
				for (int i = 0; i < n; i++) { Object k = value(depth + 1); m.put(k, value(depth + 1)); }
				return m;
			}
			case 30: {
				int n = b.getInt() & 0x7fffffff;
				if ((long) n * 4 > b.remaining()) throw new IllegalArgumentException("a Godot resource cut short");
				List<Object> a = new ArrayList<>();
				for (int i = 0; i < n; i++) a.add(value(depth + 1));
				return a;
			}
			case 31: {
				byte[] v = new byte[count(1)];
				b.get(v);
				for (int pad = (4 - v.length % 4) % 4; pad > 0; pad--) b.get();
				return new GodotText.Call("PackedByteArray", new ArrayList<>(List.of(java.util.Base64.getEncoder().encodeToString(v))));
			}
			case 32: return ints("PackedInt32Array", count(4));
			case 33: { int n = count(4); List<Object> a = new ArrayList<>(); for (int i = 0; i < n; i++) a.add((double) b.getFloat()); return new GodotText.Call("PackedFloat32Array", a); }
			case 34: { int n = count(4); List<Object> a = new ArrayList<>(); for (int i = 0; i < n; i++) a.add(text()); return new GodotText.Call("PackedStringArray", a); }
			case 35: return reals("PackedVector3Array", 3 * count(3 * w));
			case 36: { int n = count(16); List<Object> a = new ArrayList<>(); for (int i = 0; i < 4 * n; i++) a.add((double) b.getFloat()); return new GodotText.Call("PackedColorArray", a); }
			case 37: return reals("PackedVector2Array", 2 * count(2 * w));
			case 40: return (double) b.getLong();
			case 41: return b.getDouble();
			case 42: case 43: return null;
			case 44: return text();
			case 45: return ints("Vector2i", 2);
			case 46: return ints("Rect2i", 4);
			case 47: return ints("Vector3i", 3);
			case 48: { int n = count(8); List<Object> a = new ArrayList<>(); for (int i = 0; i < n; i++) a.add((double) b.getLong()); return new GodotText.Call("PackedInt64Array", a); }
			case 49: { int n = count(8); List<Object> a = new ArrayList<>(); for (int i = 0; i < n; i++) a.add(b.getDouble()); return new GodotText.Call("PackedFloat64Array", a); }
			case 50: return reals("Vector4", 4);
			case 51: return ints("Vector4i", 4);
			case 52: return reals("Projection", 16);
			default: throw new IllegalArgumentException("a value of a kind not known in a Godot resource (" + t + ")");
		}
	}
}
