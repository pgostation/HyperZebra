import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * Strict JSON reader for the JSONValue(json, key) HyperTalk function, and both ways between JSON and HyperZebraTalk values:
 * JSONToArray(json), ArrayToJSON(value [, forceRootType [, pretty]]) and the [minified|prettified] JSON of value, with
 * LiveCode's names and arguments (so scripts written for LiveCode or OpenXTalk, libreXTalk too, work as they are).
 */
final class TalkJson {
	private final String source;
	private int position;

	private TalkJson(String source) { this.source=source; }

	/**
	 * JSONValue(json, key). A key the object does not have, written as a path ("weather.temperature", "items.2.name": array
	 * indexes start at 1), walks down the nested objects and arrays.
	 */
	static String value(String json, String key) throws xTalkException {
		if(TalkCollection.isCollection(json)) return collectionValue(json, key);
		Object root=parsedRoot(json);
		if(!(root instanceof Map<?,?>) && !(root instanceof ArrayList<?>))
			throw new xTalkException("The first argument to JSONValue must be an object or array");
		return result(select(root, key));
	}

	/** The last JSON text JSONValue parsed and its tree, which nothing changes (select and result only read it) */
	private record Parsed(String json, Object root) {}
	private static volatile Parsed lastParsed;

	/** parse, the same text as last time not again: a loop asks JSONValue for one path after another of one source text */
	private static Object parsedRoot(String json) throws xTalkException {
		Parsed last=lastParsed;
		if(last!=null && json!=null && (last.json==json || last.json.length()==json.length() && last.json.equals(json))) return last.root;
		Object root=parse(json);
		lastParsed=new Parsed(json, root);
		return root;
	}

	/** The JSON text parsed: Map (objects, in order), ArrayList, String, NumberText, Boolean or null. */
	static Object parse(String json) throws xTalkException {
		if(json==null || json.length()>16*1024*1024) throw new xTalkException("JSON is too large");
		TalkJson reader=new TalkJson(json);
		Object root=reader.readValue(0);
		reader.space();
		if(reader.position!=json.length()) throw reader.error(International.t("Extra characters after the value"));
		return root;
	}

	/** A JSON object's members as HyperTalk values (nested objects and arrays become collections). */
	static LinkedHashMap<String,String> object(String json) throws xTalkException {
		Object root=parse(json);
		if(!(root instanceof Map<?,?>)) throw new xTalkException("A JSON object is required");
		LinkedHashMap<String,String> values=new LinkedHashMap<>();
		for(Map.Entry<?,?> entry:((Map<?,?>)root).entrySet()) values.put((String)entry.getKey(), result(entry.getValue()));
		return values;
	}

	private static Object select(Object node, String key) throws xTalkException {
		if(node instanceof Map<?,?> && ((Map<?,?>)node).containsKey(key)) return ((Map<?,?>)node).get(key);
		if(node instanceof ArrayList<?> && !key.contains(".")) return element((ArrayList<?>)node, key);
		if(!key.contains(".")) return null;
		for(String step:key.split("\\.", -1)) {
			if(node instanceof Map<?,?>) node=((Map<?,?>)node).get(step);
			else if(node instanceof ArrayList<?>) {
				try{ node=element((ArrayList<?>)node, step); }
				catch(xTalkException e){ return null; }
			}
			else return null;
		}
		return node;
	}

	private static Object element(ArrayList<?> array, String key) throws xTalkException {
		int index=TalkCollection.arrayIndex(key);
		return index<=array.size() ? array.get(index-1) : null;
	}

	/** The same path walk through HyperTalk collections (JSONValue of a value that JSONValue returned). */
	private static String collectionValue(String value, String key) throws xTalkException {
		TalkCollection collection=TalkCollection.decode(value);
		if(!key.contains(".") || (!collection.isArray() && collection.entries.containsKey(key))) return collection.get(key);
		String node=value;
		for(String step:key.split("\\.", -1)) {
			if(!TalkCollection.isCollection(node)) return "";
			TalkCollection c=TalkCollection.decode(node);
			if(c.isArray()) {
				try{ TalkCollection.arrayIndex(step); }catch(xTalkException e){ return ""; }
			}
			node=c.get(step);
		}
		return node;
	}

	/** A parsed JSON value as a HyperTalk value: text for scalars (null is empty), collections for objects and arrays. */
	static String result(Object value) throws xTalkException {
		if(value==null) return "";
		if(value instanceof String) return (String)value;
		if(value instanceof NumberText) return ((NumberText)value).text;
		if(value instanceof Boolean) return value.toString();
		if(value instanceof ArrayList<?>) {
			TalkCollection array=TalkCollection.array();
			for(Object item:(ArrayList<?>)value) array.items.add(result(item));
			return array.encode();
		}
		TalkCollection dictionary=TalkCollection.dictionary();
		for(Map.Entry<?,?> entry:((Map<?,?>)value).entrySet())
			dictionary.entries.put((String)entry.getKey(), result(entry.getValue()));
		return dictionary.encode();
	}

	/**
	 * JSONToArray(json): objects become dictionaries (in the JSON's order), arrays arrays, numbers their digits as written,
	 * true and false themselves and null empty, as JSONValue gives them. Empty text (or only spaces and line breaks) is empty,
	 * as a failed get URL leaves it; anything else that is not JSON is an error, with its position, that try catches.
	 */
	static String toValue(String json) throws xTalkException {
		if(json==null) return "";
		int i=0;
		while(i<json.length() && (json.charAt(i)==' ' || json.charAt(i)=='\n' || json.charAt(i)=='\r' || json.charAt(i)=='\t')) i++;
		if(i==json.length()) return "";
		return result(parse(json));
	}

	/** Deeper collections than this are refused when written (JSONToArray reads 128 levels; a script could nest more) */
	private static final int WRITE_DEPTH = 512;

	/**
	 * ArrayToJSON(value [, forceRootType [, pretty]]), and the JSON of value (minified) or the prettified JSON of value.
	 * An array is a JSON array, a dictionary a JSON object in its own order, except a dictionary whose keys are exactly 1 to n:
	 * that is what put … into a[1], a[2] makes, and it is a JSON array in number order, as LiveCode writes it. Text that is a
	 * JSON number is written as the number, true and false as booleans, and any other text as a string. Empty at the top is an
	 * empty collection ({}, LiveCode's empty array). forceRootType (object, array or empty) changes only the top: object writes
	 * an array as {"1": …}, array writes a dictionary's values (in number order when its keys are 1 to n). pretty puts each
	 * member on a line of its own, two spaces further in; the lines are separated by return.
	 */
	static String write(String value, String forceRootType, boolean pretty) throws xTalkException {
		if(value==null) value="";
		if(TalkClosure.isToken(value)) throw TalkClosure.asText();
		String force=forceRootType==null ? "" : forceRootType.trim().toLowerCase(java.util.Locale.ROOT);
		if(!force.isEmpty() && !force.equals("object") && !force.equals("array"))
			throw new xTalkException("{0} requires object, array or empty: {1}", "ArrayToJSON", forceRootType);
		StringBuilder out=new StringBuilder(value.length()+16);
		if(value.isEmpty()) out.append(force.equals("array") ? "[]" : "{}");
		else if(TalkCollection.isCollection(value)) writeCollection(out, TalkCollection.decode(value), force, pretty, 0);
		else writeText(out, value);
		return out.toString();
	}

	private static void writeValue(StringBuilder out, String value, boolean pretty, int depth) throws xTalkException {
		if(TalkCollection.isCollection(value)) writeCollection(out, TalkCollection.decode(value), "", pretty, depth);
		else writeText(out, value);
	}

	private static void writeCollection(StringBuilder out, TalkCollection collection, String force, boolean pretty, int depth) throws xTalkException {
		if(depth>=WRITE_DEPTH) throw new xTalkException("Nesting is too deep");
		java.util.List<String> values;
		java.util.List<String> keys=null;
		if(collection.isArray()) {
			values=collection.arrayItems();
			if(force.equals("object")) {
				keys=new ArrayList<>(values.size());
				for(int i=1; i<=values.size(); i++) keys.add(Integer.toString(i));
			}
		}else {
			Map<String,String> entries=collection.dictionaryEntries();
			java.util.List<String> numbered=entries.isEmpty() ? null : numberedValues(entries);
			if(force.equals("array")) values=numbered!=null ? numbered : new ArrayList<>(entries.values());
			else if(numbered!=null && !force.equals("object")) values=numbered;
			else {
				keys=new ArrayList<>(entries.size());
				values=new ArrayList<>(entries.size());
				for(Map.Entry<String,String> entry:entries.entrySet()) { keys.add(entry.getKey()); values.add(entry.getValue()); }
			}
		}
		char open=keys==null ? '[' : '{', close=keys==null ? ']' : '}';
		out.append(open);
		if(values.isEmpty()) { out.append(close); return; }
		for(int i=0; i<values.size(); i++) {
			if(i>0) out.append(',');
			if(pretty) newLine(out, depth+1);
			if(keys!=null) {
				writeString(out, keys.get(i));
				out.append(pretty ? ": " : ":");
			}
			writeValue(out, values.get(i), pretty, depth+1);
		}
		if(pretty) newLine(out, depth);
		out.append(close);
	}

	/** A line break (HyperZebraTalk's return) and two spaces a level */
	private static void newLine(StringBuilder out, int depth) {
		out.append('\n');
		for(int i=0; i<depth; i++) out.append("  ");
	}

	/** A dictionary's values in number order when its keys are exactly 1 to n (written plainly: no sign, no leading zero), else null */
	private static java.util.List<String> numberedValues(Map<String,String> entries) {
		int n=entries.size();
		String[] slots=new String[n];
		for(Map.Entry<String,String> entry:entries.entrySet()) {
			String key=entry.getKey();
			int k=key.length();
			if(k==0 || k>10 || key.charAt(0)<'1' || key.charAt(0)>'9') return null;
			long index=0;
			for(int i=0; i<k; i++) {
				char c=key.charAt(i);
				if(c<'0' || c>'9') return null;
				index=index*10+(c-'0');
			}
			if(index>n || slots[(int)index-1]!=null) return null;
			slots[(int)index-1]=entry.getValue();
		}
		return java.util.Arrays.asList(slots);
	}

	/** A scalar: true and false, a JSON number as written, any other text as a string */
	private static void writeText(StringBuilder out, String value) {
		if(value.equals("true") || value.equals("false") || isNumber(value)) out.append(value);
		else writeString(out, value);
	}

	/** Whether the whole text is a number as JSON writes one: -?(0|[1-9][0-9]*)(.[0-9]+)?([eE][+-]?[0-9]+)? */
	static boolean isNumber(String s) {
		int n=s.length(), i=0;
		if(i<n && s.charAt(i)=='-') i++;
		if(i>=n) return false;
		if(s.charAt(i)=='0') i++;
		else if(s.charAt(i)>='1' && s.charAt(i)<='9') { while(i<n && s.charAt(i)>='0' && s.charAt(i)<='9') i++; }
		else return false;
		if(i<n && s.charAt(i)=='.') {
			i++;
			int digits=i;
			while(i<n && s.charAt(i)>='0' && s.charAt(i)<='9') i++;
			if(i==digits) return false;
		}
		if(i<n && (s.charAt(i)=='e' || s.charAt(i)=='E')) {
			i++;
			if(i<n && (s.charAt(i)=='+' || s.charAt(i)=='-')) i++;
			int digits=i;
			while(i<n && s.charAt(i)>='0' && s.charAt(i)<='9') i++;
			if(i==digits) return false;
		}
		return i==n;
	}

	/** A JSON string. HyperZebraTalk's return is \n and its lineFeed \r inside (numToChar swaps 10 and 13), so a line break is
	 *  written as \n and comes back as return through the reader above; a lone half of a surrogate pair is written as \\u…,
	 *  which keeps the text valid JSON. */
	private static void writeString(StringBuilder out, String s) {
		out.append('"');
		for(int i=0; i<s.length(); i++) {
			char c=s.charAt(i);
			switch(c) {
				case '"': out.append("\\\""); break;
				case '\\': out.append("\\\\"); break;
				case '\n': out.append("\\n"); break;
				case '\r': out.append("\\r"); break;
				case '\t': out.append("\\t"); break;
				case '\b': out.append("\\b"); break;
				case '\f': out.append("\\f"); break;
				default:
					if(c<0x20) unicodeEscape(out, c);
					else if(Character.isHighSurrogate(c) && i+1<s.length() && Character.isLowSurrogate(s.charAt(i+1))) { out.append(c).append(s.charAt(i+1)); i++; }
					else if(Character.isSurrogate(c)) unicodeEscape(out, c);
					else out.append(c);
			}
		}
		out.append('"');
	}

	private static void unicodeEscape(StringBuilder out, char c) {
		String hex="0123456789abcdef";
		out.append("\\u").append(hex.charAt((c>>12)&15)).append(hex.charAt((c>>8)&15)).append(hex.charAt((c>>4)&15)).append(hex.charAt(c&15));
	}

	private static final class NumberText {
		final String text;
		NumberText(String text) { this.text=text; }
		/** The number as written (Translation reads its helper's request ids with String.valueOf). */
		@Override public String toString() { return text; }
	}

	private Object readValue(int depth) throws xTalkException {
		if(depth>128) throw error(International.t("Nesting is too deep"));
		space();
		if(position>=source.length()) throw error(International.t("Missing value"));
		char c=source.charAt(position);
		if(c=='"') return readString();
		if(c=='{') {
			position++;
			LinkedHashMap<String,Object> result=new LinkedHashMap<>();
			space();
			if(take('}')) return result;
			while(true) {
				space();
				if(position>=source.length() || source.charAt(position)!='"') throw error(International.t("A key must be a string"));
				String key=readString();
				space();
				if(!take(':')) throw error(International.t(": is required"));
				result.put(key, readValue(depth+1));
				space();
				if(take('}')) return result;
				if(!take(',')) throw error(International.t(", or } is required"));
			}
		}
		if(c=='[') {
			position++;
			ArrayList<Object> result=new ArrayList<>();
			space();
			if(take(']')) return result;
			while(true) {
				result.add(readValue(depth+1));
				space();
				if(take(']')) return result;
				if(!take(',')) throw error(International.t(", or ] is required"));
			}
		}
		if(source.startsWith("true", position)) { position+=4; return Boolean.TRUE; }
		if(source.startsWith("false", position)) { position+=5; return Boolean.FALSE; }
		if(source.startsWith("null", position)) { position+=4; return null; }
		if(c=='-' || c>='0' && c<='9') return readNumber();
		throw error(International.t("Invalid JSON value"));
	}

	private NumberText readNumber() throws xTalkException {
		int start=position;
		take('-');
		if(take('0')) {
			if(digit()) throw error(International.t("Extra leading zero in number"));
		}else {
			if(!digit()) throw error(International.t("Invalid number"));
			while(digit()) position++;
		}
		if(take('.')) {
			if(!digit()) throw error(International.t("Missing fractional digits"));
			while(digit()) position++;
		}
		if(take('e') || take('E')) {
			if(!take('+')) take('-');
			if(!digit()) throw error(International.t("Missing exponent digits"));
			while(digit()) position++;
		}
		return new NumberText(source.substring(start, position));
	}

	private String readString() throws xTalkException {
		position++;
		StringBuilder text=new StringBuilder();
		while(position<source.length()) {
			char c=source.charAt(position++);
			if(c=='"') return text.toString();
			if(c<0x20) throw error(International.t("Control character in string"));
			if(c!='\\') {
				if(Character.isHighSurrogate(c)) {
					if(position>=source.length() || !Character.isLowSurrogate(source.charAt(position)))
						throw error(International.t("Invalid Unicode surrogate pair"));
					text.append(c).append(source.charAt(position++));
				}else if(Character.isLowSurrogate(c)) throw error(International.t("Invalid Unicode surrogate pair"));
				else text.append(c);
				continue;
			}
			if(position>=source.length()) throw error(International.t("Incomplete escape sequence"));
			char escape=source.charAt(position++);
			switch(escape) {
				case '"': text.append('"'); break;
				case '\\': text.append('\\'); break;
				case '/': text.append('/'); break;
				case 'b': text.append('\b'); break;
				case 'f': text.append('\f'); break;
				case 'n': text.append('\n'); break;
				case 'r': text.append('\r'); break;
				case 't': text.append('\t'); break;
				case 'u': {
					char unicode=(char)hex4();
					if(Character.isHighSurrogate(unicode)) {
						if(position+2>source.length() || source.charAt(position)!='\\' || source.charAt(position+1)!='u')
							throw error(International.t("Invalid Unicode surrogate pair"));
						position+=2;
						char low=(char)hex4();
						if(!Character.isLowSurrogate(low)) throw error(International.t("Invalid Unicode surrogate pair"));
						text.append(unicode).append(low);
					}else if(Character.isLowSurrogate(unicode)) throw error(International.t("Invalid Unicode surrogate pair"));
					else text.append(unicode);
					break;
				}
				default: throw error(International.t("Invalid escape sequence"));
			}
		}
		throw error(International.t("Missing closing quote in string"));
	}

	private int hex4() throws xTalkException {
		if(position+4>source.length()) throw error(International.t("Incomplete Unicode escape"));
		int value=0;
		for(int i=0;i<4;i++) {
			char c=source.charAt(position++);
			int digit=c>='0'&&c<='9' ? c-'0' : c>='a'&&c<='f' ? c-'a'+10 : c>='A'&&c<='F' ? c-'A'+10 : -1;
			if(digit<0) throw error(International.t("Invalid Unicode escape"));
			value=(value<<4)|digit;
		}
		return value;
	}

	private boolean digit() { return position<source.length() && source.charAt(position)>='0' && source.charAt(position)<='9'; }
	private boolean take(char c) { if(position<source.length() && source.charAt(position)==c) { position++; return true; } return false; }
	private void space() { while(position<source.length()) { char c=source.charAt(position); if(c==' '||c=='\n'||c=='\r'||c=='\t') position++; else break; } }
	private xTalkException error(String detail) { return new xTalkException("Invalid JSON (position {0}): {1}", (position+1), detail); }
}
