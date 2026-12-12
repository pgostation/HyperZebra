import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Godot's text files (ENGINE-ASSETS-SPEC-ja.md §3.5): .tscn, .tres, .import and project.godot, Godot 3 and 4. A file is a
 * list of sections, each "[tag key=value …]" with its "key = value" lines after it (keys before the first section belong to
 * a section with an empty tag). Values: strings, numbers, true/false/null, arrays, dictionaries and calls such as
 * Vector3(…), Transform3D(…), Color(…), ExtResource("id"), SubResource("id"), PackedByteArray(…) (a call is {@link Call}).
 * &amp;"name" and ^"path" are strings. Nothing in the file is run.
 */
final class GodotText {
	private GodotText(){}

	static final int MAX_DEPTH=64;

	static final class Section {
		final String tag;
		final Map<String,Object> attrs=new LinkedHashMap<>();
		final Map<String,Object> props=new LinkedHashMap<>();
		Section(String tag){ this.tag=tag; }
		String attr(String key){ Object v=attrs.get(key); return v==null?null:v instanceof Double d?num(d):v.toString(); }
		@Override public String toString(){ return "["+tag+" "+attrs+"] "+props; }
	}

	/** A value written as a call: Vector3(1, 2, 3), ExtResource("1_abc"), Array[int]([1, 2]) */
	static final class Call {
		final String name; final List<Object> args;
		Call(String name,List<Object> args){ this.name=name; this.args=args; }
		/** Its arguments as numbers (NaN for one that is not) */
		double[] numbers(){
			double[] d=new double[args.size()];
			for(int i=0;i<d.length;i++)d[i]=args.get(i) instanceof Double x?x:Double.NaN;
			return d;
		}
		/** Its first argument as text (ExtResource and SubResource: the resource's id) */
		String first(){ if(args.isEmpty())return ""; Object a=args.get(0); return a instanceof Double d?num(d):String.valueOf(a); }
		@Override public String toString(){ return name+args; }
	}

	static String num(double d){ return d==Math.rint(d)&&Math.abs(d)<1e15?Long.toString((long)d):Double.toString(d); }

	/** A value written as Godot writes it in a .tscn or .tres (what parse reads back) */
	static String write(Object v){
		if(v==null)return "null";
		if(v instanceof Boolean b)return b.toString();
		if(v instanceof Double d)return d.isNaN()?"nan":d.isInfinite()?(d>0?"inf":"-inf"):num(d);
		if(v instanceof Call c){
			StringBuilder sb=new StringBuilder(c.name).append('(');
			for(int i=0;i<c.args.size();i++){ if(i>0)sb.append(", "); sb.append(write(c.args.get(i))); }
			return sb.append(')').toString();
		}
		if(v instanceof List<?> l){
			StringBuilder sb=new StringBuilder("[");
			for(int i=0;i<l.size();i++){ if(i>0)sb.append(", "); sb.append(write(l.get(i))); }
			return sb.append(']').toString();
		}
		if(v instanceof Map<?,?> m){
			StringBuilder sb=new StringBuilder("{");
			boolean first=true;
			for(Map.Entry<?,?> e:m.entrySet()){ sb.append(first?"\n":",\n").append(write(e.getKey())).append(": ").append(write(e.getValue())); first=false; }
			return sb.append(m.isEmpty()?"}":"\n}").toString();
		}
		return "\""+v.toString().replace("\\","\\\\").replace("\"","\\\"")+"\"";
	}

	static List<Section> parse(String text){
		P p=new P(text);
		List<Section> out=new ArrayList<>();
		Section cur=new Section("");
		out.add(cur);
		while(true){
			p.skipSpace();
			if(p.end())break;
			char c=p.peek();
			if(c=='['){
				p.at++;
				p.skipSpace();
				cur=new Section(p.word());
				while(true){
					p.skipSpace();
					if(p.end())throw p.error("a section is not closed");
					if(p.peek()==']'){ p.at++; break; }
					String k=p.word();
					p.skipSpace();
					if(p.peek()!='=')throw p.error("= expected after "+k);
					p.at++;
					cur.attrs.put(k,p.value(0));
				}
				out.add(cur);
			}else{
				String k=p.key();
				p.skipSpace();
				if(p.end()||p.peek()!='=')throw p.error("= expected after "+k);
				p.at++;
				cur.props.put(k,p.value(0));
			}
		}
		if(out.get(0).props.isEmpty())out.remove(0);
		return out;
	}

	private static final class P {
		final String s; int at;
		P(String s){ this.s=s.startsWith("﻿")?s.substring(1):s; }
		boolean end(){ return at>=s.length(); }
		char peek(){ return s.charAt(at); }
		IllegalArgumentException error(String what){
			int line=1;
			for(int i=0;i<at&&i<s.length();i++)if(s.charAt(i)=='\n')line++;
			return new IllegalArgumentException("Godot file, line "+line+": "+what);
		}
		void skipSpace(){
			while(!end()){
				char c=peek();
				if(c==';'){ while(!end()&&peek()!='\n')at++; continue; } // a comment
				if(Character.isWhitespace(c)){ at++; continue; }
				break;
			}
		}
		String word(){
			int b=at;
			while(!end()&&(Character.isLetterOrDigit(peek())||peek()=='_'||peek()=='/'||peek()=='.'||peek()==':'||peek()=='-'))at++;
			if(b==at)throw error("a name expected");
			return s.substring(b,at);
		}
		/** A property's key: up to the '=' (it may have spaces in quotes, slashes, digits) */
		String key(){
			if(peek()=='"')return string();
			int b=at;
			while(!end()&&peek()!='='&&peek()!='\n')at++;
			String k=s.substring(b,at).trim();
			if(k.isEmpty())throw error("a key expected");
			return k;
		}
		String string(){
			at++; // "
			StringBuilder b=new StringBuilder();
			while(true){
				if(end())throw error("a string is not closed");
				char c=s.charAt(at++);
				if(c=='"')break;
				if(c=='\\'&&!end()){
					char e=s.charAt(at++);
					switch(e){
						case 'n': b.append('\n'); break;
						case 't': b.append('\t'); break;
						case 'r': b.append('\r'); break;
						case 'u':{
							if(at+4>s.length())throw error("a bad escape");
							try{ b.append((char)Integer.parseInt(s.substring(at,at+4),16)); }catch(NumberFormatException x){ throw error("a bad escape"); }
							at+=4; break;
						}
						default: b.append(e);
					}
				}else b.append(c);
			}
			return b.toString();
		}
		Object value(int depth){
			if(depth>MAX_DEPTH)throw error("too deep");
			skipSpace();
			if(end())throw error("a value expected");
			char c=peek();
			if(c=='"')return string();
			if((c=='&'||c=='^')&&at+1<s.length()&&s.charAt(at+1)=='"'){ at++; return string(); }
			if(c=='['){
				at++;
				List<Object> l=new ArrayList<>();
				while(true){
					skipSpace();
					if(end())throw error("an array is not closed");
					if(peek()==']'){ at++; return l; }
					if(peek()==','){ at++; continue; }
					l.add(value(depth+1));
				}
			}
			if(c=='{'){
				at++;
				Map<String,Object> m=new LinkedHashMap<>();
				while(true){
					skipSpace();
					if(end())throw error("a dictionary is not closed");
					if(peek()=='}'){ at++; return m; }
					if(peek()==','){ at++; continue; }
					Object k=value(depth+1);
					skipSpace();
					if(end()||peek()!=':')throw error(": expected in a dictionary");
					at++;
					m.put(k instanceof Double d?num(d):String.valueOf(k),value(depth+1));
				}
			}
			if(c=='-'||c=='+'||c=='.'||Character.isDigit(c)){
				int b=at;
				at++;
				while(!end()&&(Character.isLetterOrDigit(peek())||peek()=='.'||peek()=='-'||peek()=='+'))at++;
				String t=s.substring(b,at);
				try{ return Double.parseDouble(t); }
				catch(NumberFormatException x){
					if(t.equals("inf")||t.equals("+inf"))return Double.POSITIVE_INFINITY;
					if(t.equals("-inf"))return Double.NEGATIVE_INFINITY;
					throw error("a bad number "+t);
				}
			}
			if(Character.isLetter(c)||c=='_'){
				int b=at;
				while(!end()&&(Character.isLetterOrDigit(peek())||peek()=='_'))at++;
				String w=s.substring(b,at);
				if(!end()&&peek()=='['){ // a typed array or dictionary: Array[int]([…]), Dictionary[String, int]({…})
					int close=s.indexOf(']',at);
					if(close<0)throw error("a type is not closed");
					w=w+s.substring(at,close+1);
					at=close+1;
				}
				skipSpace();
				if(!end()&&peek()=='('){
					at++;
					List<Object> args=new ArrayList<>();
					while(true){
						skipSpace();
						if(end())throw error("a call is not closed");
						if(peek()==')'){ at++; break; }
						if(peek()==','){ at++; continue; }
						args.add(value(depth+1));
					}
					return new Call(w,args);
				}
				switch(w){
					case "true": return Boolean.TRUE;
					case "false": return Boolean.FALSE;
					case "null": case "nil": return null;
					case "inf": return Double.POSITIVE_INFINITY;
					case "nan": return Double.NaN;
					default: return w;
				}
			}
			throw error("a value expected, not "+c);
		}
	}
}
