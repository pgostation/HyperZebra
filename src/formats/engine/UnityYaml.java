import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The part of YAML that Unity writes (ENGINE-ASSETS-SPEC-ja.md §3.5): a file of documents, each "--- !u!&lt;classID&gt;
 * &amp;&lt;fileID&gt;" with one key (the object's type) holding block maps and lists, flow maps ({fileID: 4, guid: …,
 * type: 3}) and flow lists, plain and quoted scalars. A .meta file is one such document without the header. Anchors, aliases,
 * tags other than Unity's, multi-line plain scalars and block scalars are not read (a block scalar is kept as its first line).
 * Scalars stay text. Limits on depth and documents keep a hostile file small.
 */
final class UnityYaml {
	private UnityYaml(){}

	static final int MAX_DOCUMENTS=200_000,MAX_DEPTH=64;

	static final class Document {
		final int classId; final long fileId;
		/** A "stripped" object: a stand-in for one in a prefab this file uses (only its links are written) */
		boolean stripped;
		/** Its type (the document's one key: GameObject, Transform, Material…) and what it holds */
		final String type; final Map<String,Object> body;
		Document(int classId,long fileId,String type,Map<String,Object> body){ this.classId=classId; this.fileId=fileId; this.type=type; this.body=body; }
	}

	/** The documents of a Unity YAML file (a .meta or a file of one document without a header: one, class 0) */
	static List<Document> documents(String text){
		List<Document> out=new ArrayList<>();
		List<String> lines=new ArrayList<>();
		int classId=0; long fileId=0;
		boolean started=false,stripped=false;
		for(String raw:text.replace("\r\n","\n").replace('\r','\n').split("\n",-1)){
			if(raw.startsWith("%"))continue;
			if(raw.startsWith("---")){
				if(started||!lines.isEmpty())add(out,classId,fileId,lines,stripped);
				lines=new ArrayList<>();
				started=true;
				classId=0; fileId=0; stripped=false;
				for(String part:raw.substring(3).trim().split("\\s+")){
					if(part.equals("stripped"))stripped=true;
					if(part.startsWith("!u!"))try{ classId=Integer.parseInt(part.substring(3)); }catch(NumberFormatException e){ classId=0; }
					else if(part.startsWith("&"))try{ fileId=Long.parseLong(part.substring(1)); }catch(NumberFormatException e){ fileId=0; }
				}
				continue;
			}
			lines.add(raw);
		}
		if(!lines.isEmpty())add(out,classId,fileId,lines,stripped);
		return out;
	}
	private static void add(List<Document> out,int classId,long fileId,List<String> lines,boolean stripped){
		if(out.size()>=MAX_DOCUMENTS)throw new IllegalArgumentException("The Unity file has too many objects");
		Map<String,Object> top=map(lines);
		if(top.isEmpty())return;
		if(top.size()==1){
			Map.Entry<String,Object> e=top.entrySet().iterator().next();
			@SuppressWarnings("unchecked")
			Map<String,Object> body=e.getValue() instanceof Map?(Map<String,Object>)e.getValue():new LinkedHashMap<>();
			Document d=new Document(classId,fileId,e.getKey(),body);
			d.stripped=stripped;
			out.add(d);
		}else out.add(new Document(classId,fileId,"",top));
	}

	/** One YAML document's lines as a map */
	@SuppressWarnings("unchecked")
	static Map<String,Object> map(List<String> lines){
		R r=new R(lines);
		r.skipBlank();
		if(r.end())return new LinkedHashMap<>();
		Object v=r.block(r.indent(),0);
		return v instanceof Map?(Map<String,Object>)v:new LinkedHashMap<>();
	}

	/** A value found by a path of keys ("m_Script", "guid"), or null */
	@SuppressWarnings("unchecked")
	static Object get(Object from,String... keys){
		Object v=from;
		for(String k:keys){
			if(!(v instanceof Map))return null;
			v=((Map<String,Object>)v).get(k);
		}
		return v;
	}
	static String text(Object from,String... keys){ Object v=get(from,keys); return v instanceof String s?s:null; }

	private static final class R {
		final List<String> lines; int at;
		R(List<String> lines){ this.lines=lines; }
		boolean end(){ return at>=lines.size(); }
		void skipBlank(){
			while(!end()){
				String t=lines.get(at).trim();
				if(t.isEmpty()||t.startsWith("#")){ at++; continue; }
				break;
			}
		}
		int indent(){ String l=lines.get(at); int i=0; while(i<l.length()&&l.charAt(i)==' ')i++; return i; }
		boolean isItem(){ String t=lines.get(at).trim(); return t.equals("-")||t.startsWith("- "); }

		Object block(int indent,int depth){
			if(depth>MAX_DEPTH)throw new IllegalArgumentException("The Unity file is too deep");
			skipBlank();
			if(end())return "";
			if(isItem())return list(indent,depth);
			Map<String,Object> m=new LinkedHashMap<>();
			while(true){
				skipBlank();
				if(end())break;
				int ind=indent();
				if(ind<indent||ind==indent&&isItem())break;
				if(ind>indent){ at++; continue; } // (a stray deeper line)
				entry(lines.get(at).trim(),ind,m,depth);
			}
			return m;
		}
		/** "key: value" or "key:" with its block after it; the line is at[at] */
		void entry(String t,int ind,Map<String,Object> m,int depth){
			int colon=keyEnd(t);
			if(colon<0){ at++; return; }
			String key=unquote(t.substring(0,colon).trim());
			String rest=t.substring(colon+1).trim();
			at++;
			if(rest.isEmpty()||rest.startsWith("#")){
				skipBlank();
				if(!end()&&(indent()>ind||indent()==ind&&isItem()))m.put(key,block(indent(),depth+1));
				else m.put(key,"");
			}else m.put(key,scalarOrFlow(rest,depth));
		}
		List<Object> list(int indent,int depth){
			List<Object> l=new ArrayList<>();
			while(true){
				skipBlank();
				if(end()||indent()!=indent||!isItem())break;
				String t=lines.get(at).trim();
				String rest=t.length()>1?t.substring(2).trim():"";
				if(rest.isEmpty()){ at++; skipBlank(); l.add(!end()&&indent()>indent?block(indent(),depth+1):""); continue; }
				int colon=keyEnd(rest);
				if(colon>=0&&!rest.startsWith("{")&&!rest.startsWith("[")){
					// a map in the item: its first entry on the dash line, the rest indented under it
					int inner=indent+2;
					Map<String,Object> m=new LinkedHashMap<>();
					entry(rest,inner,m,depth+1);
					while(true){
						skipBlank();
						if(end()||indent()!=inner||isItem())break;
						entry(lines.get(at).trim(),inner,m,depth+1);
					}
					l.add(m);
				}else{ at++; l.add(scalarOrFlow(rest,depth)); }
			}
			return l;
		}
		Object scalarOrFlow(String t,int depth){
			if(t.startsWith("{")||t.startsWith("[")){
				StringBuilder all=new StringBuilder(t);
				// a flow value may go on over lines until its brackets close
				while(!balanced(all)&&!end()){ all.append(' ').append(lines.get(at).trim()); at++; }
				int[] pos={0};
				return flow(all.toString(),pos,depth);
			}
			if(t.startsWith("|")||t.startsWith(">")){ skipBlank(); return end()?"":lines.get(at).trim(); }
			if(t.startsWith("'")||t.startsWith("\"")){
				StringBuilder all=new StringBuilder(t);
				char q=t.charAt(0);
				while(!closed(all.toString(),q)&&!end()){ all.append(' ').append(lines.get(at).trim()); at++; }
				return unquote(all.toString());
			}
			int hash=t.indexOf(" #");
			return hash>=0?t.substring(0,hash).trim():t;
		}
	}

	private static boolean closed(String s,char q){
		for(int i=1;i<s.length();i++){
			char c=s.charAt(i);
			if(q=='"'&&c=='\\'){ i++; continue; }
			if(c==q){ if(q=='\''&&i+1<s.length()&&s.charAt(i+1)=='\''){ i++; continue; } return true; }
		}
		return false;
	}
	private static boolean balanced(CharSequence s){
		int d=0; boolean q=false;
		for(int i=0;i<s.length();i++){
			char c=s.charAt(i);
			if(c=='"'||c=='\'')q=!q;
			if(q)continue;
			if(c=='{'||c=='[')d++;
			if(c=='}'||c==']')d--;
		}
		return d<=0;
	}
	/** Where a "key: " ends (the colon), or -1 when the line is no key */
	private static int keyEnd(String t){
		if(t.startsWith("\"")||t.startsWith("'")){
			char q=t.charAt(0);
			int e=t.indexOf(q,1);
			if(e<0)return -1;
			int c=t.indexOf(':',e);
			return c;
		}
		for(int i=0;i<t.length();i++){
			char c=t.charAt(i);
			if(c==':'&&(i+1==t.length()||t.charAt(i+1)==' '))return i;
			if(c=='{'||c=='[')return -1;
		}
		return -1;
	}
	private static String unquote(String s){
		if(s.length()>=2&&s.startsWith("'")&&s.endsWith("'"))return s.substring(1,s.length()-1).replace("''","'");
		if(s.length()>=2&&s.startsWith("\"")&&s.endsWith("\"")){
			String b=s.substring(1,s.length()-1);
			StringBuilder o=new StringBuilder();
			for(int i=0;i<b.length();i++){
				char c=b.charAt(i);
				if(c=='\\'&&i+1<b.length()){
					char e=b.charAt(++i);
					o.append(e=='n'?'\n':e=='t'?'\t':e);
				}else o.append(c);
			}
			return o.toString();
		}
		return s;
	}

	private static Object flow(String s,int[] p,int depth){
		if(depth>MAX_DEPTH)throw new IllegalArgumentException("The Unity file is too deep");
		skip(s,p);
		if(p[0]>=s.length())return "";
		char c=s.charAt(p[0]);
		if(c=='{'){
			p[0]++;
			Map<String,Object> m=new LinkedHashMap<>();
			while(true){
				skip(s,p);
				if(p[0]>=s.length())return m;
				char d=s.charAt(p[0]);
				if(d=='}'){ p[0]++; return m; }
				if(d==','){ p[0]++; continue; }
				String k=flowScalar(s,p,true);
				skip(s,p);
				Object v="";
				if(p[0]<s.length()&&s.charAt(p[0])==':'){ p[0]++; v=flow(s,p,depth+1); }
				m.put(k,v);
			}
		}
		if(c=='['){
			p[0]++;
			List<Object> l=new ArrayList<>();
			while(true){
				skip(s,p);
				if(p[0]>=s.length())return l;
				char d=s.charAt(p[0]);
				if(d==']'){ p[0]++; return l; }
				if(d==','){ p[0]++; continue; }
				l.add(flow(s,p,depth+1));
			}
		}
		return flowScalar(s,p,false);
	}
	private static String flowScalar(String s,int[] p,boolean key){
		skip(s,p);
		int b=p[0];
		if(b<s.length()&&(s.charAt(b)=='"'||s.charAt(b)=='\'')){
			char q=s.charAt(b);
			int e=b+1;
			while(e<s.length()&&s.charAt(e)!=q){ if(s.charAt(e)=='\\')e++; e++; }
			p[0]=Math.min(s.length(),e+1);
			return unquote(s.substring(b,p[0]));
		}
		while(p[0]<s.length()){
			char c=s.charAt(p[0]);
			if(c==','||c=='}'||c==']'||key&&c==':')break;
			p[0]++;
		}
		return s.substring(b,p[0]).trim();
	}
	private static void skip(String s,int[] p){ while(p[0]<s.length()&&Character.isWhitespace(s.charAt(p[0])))p[0]++; }
}
