import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A small JSON reader and writer for the extension packages' manifests (hzext.json), their signatures and the registries'
 * indexes (ThirdPartyExtension, ExtensionStore). Values: Map (keys in order), List, String, Double, Boolean, null. Core code
 * (the web player reads an embedded manifest too): no regular expressions, no reflection.
 */
final class HzJson {
	private HzJson() {}

	static Object parse(String text) {
		HzJson.Reader r = new HzJson.Reader(text);
		r.space();
		Object v = r.value();
		r.space();
		if (r.at < r.s.length()) throw r.error("text after the value");
		return v;
	}
	@SuppressWarnings("unchecked")
	static Map<String,Object> object(String text) {
		Object v = parse(text);
		if (!(v instanceof Map)) throw new IllegalArgumentException("not a JSON object");
		return (Map<String,Object>) v;
	}

	private static final class Reader {
		final String s;
		int at;
		Reader(String s) { this.s = s == null ? "" : s; }
		IllegalArgumentException error(String why) { return new IllegalArgumentException("JSON: " + why + " at " + at); }
		void space() { while (at < s.length() && (s.charAt(at) == ' ' || s.charAt(at) == '\t' || s.charAt(at) == '\n' || s.charAt(at) == '\r' || s.charAt(at) == '﻿')) at++; }
		Object value() {
			if (at >= s.length()) throw error("end of text");
			char c = s.charAt(at);
			switch (c) {
				case '{': {
					at++;
					Map<String,Object> m = new LinkedHashMap<>();
					space();
					if (at < s.length() && s.charAt(at) == '}') { at++; return m; }
					while (true) {
						space();
						if (at >= s.length() || s.charAt(at) != '"') throw error("a name");
						String k = string();
						space();
						if (at >= s.length() || s.charAt(at) != ':') throw error("':'");
						at++;
						space();
						m.put(k, value());
						space();
						if (at < s.length() && s.charAt(at) == ',') { at++; continue; }
						if (at < s.length() && s.charAt(at) == '}') { at++; return m; }
						throw error("',' or '}'");
					}
				}
				case '[': {
					at++;
					List<Object> l = new ArrayList<>();
					space();
					if (at < s.length() && s.charAt(at) == ']') { at++; return l; }
					while (true) {
						space();
						l.add(value());
						space();
						if (at < s.length() && s.charAt(at) == ',') { at++; continue; }
						if (at < s.length() && s.charAt(at) == ']') { at++; return l; }
						throw error("',' or ']'");
					}
				}
				case '"': return string();
				case 't': word("true"); return Boolean.TRUE;
				case 'f': word("false"); return Boolean.FALSE;
				case 'n': word("null"); return null;
				default: {
					int start = at;
					while (at < s.length() && "+-0123456789.eE".indexOf(s.charAt(at)) >= 0) at++;
					if (start == at) throw error("a value");
					try { return Double.valueOf(s.substring(start, at)); } catch (NumberFormatException e) { throw error("a number"); }
				}
			}
		}
		void word(String w) { if (!s.startsWith(w, at)) throw error(w); at += w.length(); }
		String string() {
			at++; // "
			StringBuilder b = new StringBuilder();
			while (true) {
				if (at >= s.length()) throw error("end of a string");
				char c = s.charAt(at++);
				if (c == '"') return b.toString();
				if (c != '\\') { b.append(c); continue; }
				if (at >= s.length()) throw error("end of a string");
				char e = s.charAt(at++);
				switch (e) {
					case 'n': b.append('\n'); break;
					case 't': b.append('\t'); break;
					case 'r': b.append('\r'); break;
					case 'b': b.append('\b'); break;
					case 'f': b.append('\f'); break;
					case 'u': {
						if (at + 4 > s.length()) throw error("\\u");
						b.append((char) Integer.parseInt(s.substring(at, at + 4), 16));
						at += 4;
						break;
					}
					default: b.append(e);
				}
			}
		}
	}

	/** The value as JSON text, objects and lists over lines (indented with tabs) when pretty */
	static String write(Object v, boolean pretty) {
		StringBuilder b = new StringBuilder();
		write(b, v, pretty, 0);
		return b.toString();
	}
	private static void write(StringBuilder b, Object v, boolean pretty, int depth) {
		if (v == null) b.append("null");
		else if (v instanceof String) quote(b, (String) v);
		else if (v instanceof Boolean) b.append(v);
		else if (v instanceof Number) {
			double d = ((Number) v).doubleValue();
			if (d == Math.rint(d) && Math.abs(d) < 1e15) b.append((long) d); else b.append(d);
		}
		else if (v instanceof Map) {
			Map<?,?> m = (Map<?,?>) v;
			if (m.isEmpty()) { b.append("{}"); return; }
			b.append('{');
			boolean first = true;
			for (Map.Entry<?,?> e : m.entrySet()) {
				if (!first) b.append(',');
				first = false;
				if (pretty) indent(b, depth + 1);
				quote(b, String.valueOf(e.getKey()));
				b.append(pretty ? ": " : ":");
				write(b, e.getValue(), pretty, depth + 1);
			}
			if (pretty) indent(b, depth);
			b.append('}');
		}
		else if (v instanceof List) {
			List<?> l = (List<?>) v;
			if (l.isEmpty()) { b.append("[]"); return; }
			boolean simple = true;
			for (Object o : l) simple &= !(o instanceof Map || o instanceof List);
			b.append('[');
			for (int i = 0; i < l.size(); i++) {
				if (i > 0) b.append(simple && pretty ? ", " : ",");
				if (pretty && !simple) indent(b, depth + 1);
				write(b, l.get(i), pretty, depth + 1);
			}
			if (pretty && !simple) indent(b, depth);
			b.append(']');
		}
		else quote(b, v.toString());
	}
	private static void indent(StringBuilder b, int depth) { b.append('\n'); for (int i = 0; i < depth; i++) b.append('\t'); }
	private static void quote(StringBuilder b, String s) {
		b.append('"');
		for (int i = 0; i < s.length(); i++) {
			char c = s.charAt(i);
			switch (c) {
				case '"': b.append("\\\""); break;
				case '\\': b.append("\\\\"); break;
				case '\n': b.append("\\n"); break;
				case '\r': b.append("\\r"); break;
				case '\t': b.append("\\t"); break;
				default:
					if (c < 0x20) { String h = Integer.toHexString(c); b.append("\\u"); for (int k = h.length(); k < 4; k++) b.append('0'); b.append(h); }
					else b.append(c);
			}
		}
		b.append('"');
	}

	// ---- reading a parsed object

	static String text(Map<String,Object> m, String key) { Object v = m.get(key); return v == null ? null : v instanceof Double ? write(v, false) : v.toString(); }
	static List<String> texts(Map<String,Object> m, String key) {
		List<String> out = new ArrayList<>();
		Object v = m.get(key);
		if (v instanceof List) { for (Object o : (List<?>) v) if (o != null) out.add(o.toString()); }
		else if (v instanceof String) out.add((String) v);
		return out;
	}
	@SuppressWarnings("unchecked")
	static List<Map<String,Object>> objects(Map<String,Object> m, String key) {
		List<Map<String,Object>> out = new ArrayList<>();
		Object v = m.get(key);
		if (v instanceof List) for (Object o : (List<?>) v) if (o instanceof Map) out.add((Map<String,Object>) o);
		return out;
	}
}
