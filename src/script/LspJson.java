import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The little JSON the language server (HyperTalkLanguageServer) and the script folder's hzscripts.json need: objects as
 * LinkedHashMap, arrays as ArrayList, numbers as Double (Long when whole and small enough), strings, Boolean, null.
 */
final class LspJson {
	private LspJson(){}

	//---------------------------------------------------------------- reading

	static Object parse(String text){
		Reader r = new Reader(text);
		r.space();
		Object v = r.value();
		r.space();
		if(r.i<text.length()) throw new IllegalArgumentException("JSON: text after the value at "+r.i);
		return v;
	}

	private static final class Reader {
		final String s;
		int i;
		/** the arrays and objects open now: text nested deeper than MAX_DEPTH is refused (it would use up the stack) */
		private int depth;
		private static final int MAX_DEPTH = 1000;
		Reader(String s){ this.s = s; }

		void space(){ while(i<s.length() && s.charAt(i)<=' ') i++; }

		Object value(){
			if(i>=s.length()) throw new IllegalArgumentException("JSON: value missing");
			char c = s.charAt(i);
			switch(c){
			case '{': case '[': {
				if(++depth>MAX_DEPTH) throw new IllegalArgumentException("JSON: nested too deeply at "+i);
				Object v = c=='{' ? object() : array();
				depth--;
				return v;
			}
			case '"': return string();
			case 't': word("true"); return Boolean.TRUE;
			case 'f': word("false"); return Boolean.FALSE;
			case 'n': word("null"); return null;
			default: return number();
			}
		}

		void word(String w){
			if(!s.startsWith(w, i)) throw new IllegalArgumentException("JSON: bad word at "+i);
			i += w.length();
		}

		Map<String,Object> object(){
			LinkedHashMap<String,Object> m = new LinkedHashMap<String,Object>();
			i++;
			space();
			if(i<s.length() && s.charAt(i)=='}'){ i++; return m; }
			while(true){
				space();
				String k = string();
				space();
				if(i>=s.length() || s.charAt(i)!=':') throw new IllegalArgumentException("JSON: ':' expected at "+i);
				i++;
				space();
				m.put(k, value());
				space();
				if(i>=s.length()) throw new IllegalArgumentException("JSON: object not closed");
				char c = s.charAt(i++);
				if(c=='}') return m;
				if(c!=',') throw new IllegalArgumentException("JSON: ',' expected at "+(i-1));
			}
		}

		List<Object> array(){
			ArrayList<Object> a = new ArrayList<Object>();
			i++;
			space();
			if(i<s.length() && s.charAt(i)==']'){ i++; return a; }
			while(true){
				space();
				a.add(value());
				space();
				if(i>=s.length()) throw new IllegalArgumentException("JSON: array not closed");
				char c = s.charAt(i++);
				if(c==']') return a;
				if(c!=',') throw new IllegalArgumentException("JSON: ',' expected at "+(i-1));
			}
		}

		String string(){
			if(i>=s.length() || s.charAt(i)!='"') throw new IllegalArgumentException("JSON: string expected at "+i);
			i++;
			StringBuilder b = new StringBuilder();
			while(true){
				if(i>=s.length()) throw new IllegalArgumentException("JSON: string not closed");
				char c = s.charAt(i++);
				if(c=='"') return b.toString();
				if(c!='\\'){ b.append(c); continue; }
				char e = s.charAt(i++);
				switch(e){
				case 'n': b.append('\n'); break;
				case 'r': b.append('\r'); break;
				case 't': b.append('\t'); break;
				case 'b': b.append('\b'); break;
				case 'f': b.append('\f'); break;
				case 'u': b.append((char)Integer.parseInt(s.substring(i, i+4), 16)); i += 4; break;
				default: b.append(e); break;
				}
			}
		}

		Object number(){
			int start = i;
			while(i<s.length() && "+-0123456789.eE".indexOf(s.charAt(i))>=0) i++;
			if(start==i) throw new IllegalArgumentException("JSON: unexpected '"+s.charAt(i)+"' at "+i);
			String n = s.substring(start, i);
			if(n.indexOf('.')<0 && n.indexOf('e')<0 && n.indexOf('E')<0 && n.length()<18) return Long.parseLong(n);
			return Double.parseDouble(n);
		}
	}

	//---------------------------------------------------------------- writing

	static String write(Object v){
		StringBuilder b = new StringBuilder();
		write(b, v, -1, 0);
		return b.toString();
	}

	/** With line breaks and two-space indentation (files people may read) */
	static String writePretty(Object v){
		StringBuilder b = new StringBuilder();
		write(b, v, 2, 0);
		return b.append('\n').toString();
	}

	private static void newline(StringBuilder b, int step, int depth){
		if(step<0) return;
		b.append('\n');
		for(int i=0; i<step*depth; i++) b.append(' ');
	}

	@SuppressWarnings("unchecked")
	private static void write(StringBuilder b, Object v, int step, int depth){
		if(v==null) b.append("null");
		else if(v instanceof String) quote(b, (String)v);
		else if(v instanceof Boolean) b.append(v.toString());
		else if(v instanceof Double || v instanceof Float){
			double d = ((Number)v).doubleValue();
			if(d==Math.rint(d) && Math.abs(d)<1e15) b.append((long)d);
			else b.append(d);
		}
		else if(v instanceof Number) b.append(v.toString());
		else if(v instanceof Map){
			Map<String,Object> m = (Map<String,Object>)v;
			b.append('{');
			boolean first = true;
			for(Map.Entry<String,Object> e : m.entrySet()){
				if(!first) b.append(',');
				first = false;
				newline(b, step, depth+1);
				quote(b, e.getKey());
				b.append(step<0 ? ":" : ": ");
				write(b, e.getValue(), step, depth+1);
			}
			if(!m.isEmpty()) newline(b, step, depth);
			b.append('}');
		}
		else if(v instanceof List){
			List<Object> a = (List<Object>)v;
			b.append('[');
			for(int i=0; i<a.size(); i++){
				if(i>0) b.append(',');
				newline(b, step, depth+1);
				write(b, a.get(i), step, depth+1);
			}
			if(!a.isEmpty()) newline(b, step, depth);
			b.append(']');
		}
		else quote(b, v.toString());
	}

	private static void quote(StringBuilder b, String s){
		b.append('"');
		for(int i=0; i<s.length(); i++){
			char c = s.charAt(i);
			switch(c){
			case '"': b.append("\\\""); break;
			case '\\': b.append("\\\\"); break;
			case '\n': b.append("\\n"); break;
			case '\r': b.append("\\r"); break;
			case '\t': b.append("\\t"); break;
			default:
				if(c<0x20) b.append(String.format("\\u%04x", (int)c));
				else b.append(c);
			}
		}
		b.append('"');
	}

	//---------------------------------------------------------------- reading values out

	static Map<String,Object> obj(Object... keyValues){
		LinkedHashMap<String,Object> m = new LinkedHashMap<String,Object>();
		for(int i=0; i+1<keyValues.length; i+=2) m.put((String)keyValues[i], keyValues[i+1]);
		return m;
	}

	@SuppressWarnings("unchecked")
	static Map<String,Object> map(Object v, String key){
		Object o = v instanceof Map ? ((Map<String,Object>)v).get(key) : null;
		return o instanceof Map ? (Map<String,Object>)o : null;
	}

	@SuppressWarnings("unchecked")
	static List<Object> list(Object v, String key){
		Object o = v instanceof Map ? ((Map<String,Object>)v).get(key) : null;
		return o instanceof List ? (List<Object>)o : List.of();
	}

	@SuppressWarnings("unchecked")
	static String str(Object v, String key){
		Object o = v instanceof Map ? ((Map<String,Object>)v).get(key) : null;
		return o instanceof String ? (String)o : null;
	}

	@SuppressWarnings("unchecked")
	static int num(Object v, String key, int otherwise){
		Object o = v instanceof Map ? ((Map<String,Object>)v).get(key) : null;
		return o instanceof Number ? ((Number)o).intValue() : otherwise;
	}
}
