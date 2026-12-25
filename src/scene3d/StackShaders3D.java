import java.util.ArrayList;
import java.util.List;
import java.util.Locale;

/**
 * A stack's own shaders (SHADER-SPEC-ja.md §5.3, S7, H2): each written as shader text (ShaderText3D) by its author, a
 * script ({@code create shader3D}), the shader editor or an AI (MCP), and chosen by its name like a built-in one
 * ({@code set the shader of model3D 1 to "pulse"}). Each keeps one Shaders3D id while the stack has it (Shaders3D.Custom):
 * editing it gives that id another graph, so what chose it draws the new one at once.
 * <p>
 * Saved in the stack as {@code <shaders3d><shader3d name="pulse" version="1"><text>…</text><graph>{…}</graph></shader3d>}:
 * the text to edit, and the graph made from it (ShaderGraph3D.json) - a HyperZebra whose text reader does not take the text
 * (written for a later one) still draws the graph. One whose text makes no graph and that has no graph is kept as it is
 * (its error told) and draws as if none were chosen. A name a model chose that the stack does not have draws so too
 * (Scene3DShaders keeps the name: the stack's default shader).
 */
final class StackShaders3D {
	/** One shader of the stack */
	static final class Entry {
		final Shaders3D.Custom custom;
		/** the text as written (with its first and last lines: shader3D "name" … end shader3D) */
		volatile String text;
		/** the graph as saved (when the text made none: the graph read beside it), else null */
		volatile String keptGraph;
		/** why the text makes no graph (null: it makes one) */
		volatile String error;
		/** the version read with it, written back while it has no graph (else the graph's) */
		String keptVersion;
		/** attributes and elements this version does not know, written back as they were read */
		List<String[]> keptAttrs;
		List<XmlKeep.Node> keptXml;
		Entry(Shaders3D.Custom custom,String text){ this.custom=custom; this.text=text; }
		String name(){ return custom.name; }
		int id(){ return custom.id; }
		ShaderGraph3D graph(){ return custom.graph(); }
	}

	private final List<Entry> entries=new ArrayList<>();

	/** The stack's (made the first time it is asked for) */
	static StackShaders3D of(OStack st){
		StackShaders3D s=st.shaders3D;
		if(s==null)synchronized(st){ s=st.shaders3D; if(s==null)st.shaders3D=s=new StackShaders3D(); }
		return s;
	}
	/** The stack's, or null when it has made none (nothing to look a name up in) */
	static StackShaders3D peek(OStack st){ return st==null?null:st.shaders3D; }

	synchronized List<Entry> entries(){ return new ArrayList<>(entries); }
	synchronized boolean isEmpty(){ return entries.isEmpty(); }
	synchronized Entry get(String name){
		String n=name.trim();
		for(Entry e:entries)if(e.name().equalsIgnoreCase(n))return e;
		return null;
	}
	/** The Shaders3D id that name draws with in this stack (-1: the stack has no such shader) */
	int id(String name){ Entry e=get(name); return e==null?-1:e.id(); }

	/**
	 * The shader of that name made from that text, or the one of that name now drawn with it (an error, and nothing changed,
	 * when the text makes no shader: ShaderText3D.Error, its line counted in the text as given). A text without its first line
	 * {@code shader3D "name"} and its last {@code end shader3D} gets them (the name given; the lines of an error counted
	 * without them). An empty name takes the text's own.
	 */
	Entry define(String name,String text){
		String given=name==null?"":name.trim();
		Wrapped w=wrap(given,text);
		ShaderGraph3D g;
		try{ g=ShaderText3D.parse(w.text); }
		catch(ShaderText3D.Error e){ throw new ShaderText3D.Error(Math.max(1,e.line-w.shift),e.detail); }
		String n=g.id.trim();
		if(!given.isEmpty()&&!given.equalsIgnoreCase(n))throw new ShaderText3D.Error(1,"the text calls the shader \""+n+"\", not \""+given+"\"");
		checkName(n);
		synchronized(this){
			Entry e=get(n);
			if(e==null){ e=new Entry(Shaders3D.newCustom(n),w.text); entries.add(e); }
			e.text=w.text; e.keptGraph=null; e.error=null; e.keptVersion=null;
			e.custom.set(g);
			return e;
		}
	}
	/** The stack's shader names may be none of the built-in ones', and are a line of their own */
	static void checkName(String n){
		if(n.isEmpty())throw new ShaderText3D.Error(1,"the shader needs a name");
		if(Shaders3D.id(n)>=0)throw new ShaderText3D.Error(1,n+" is a built-in shader: give yours another name (open the built-in one to copy it)");
		if(n.indexOf('\n')>=0||n.indexOf('\r')>=0||n.indexOf('"')>=0)throw new ShaderText3D.Error(1,"a shader's name is one line without quotes");
	}
	/** Gives the shader up: what chose it draws as if it chose none (and chooses it again when one of that name is made) */
	synchronized boolean remove(String name){
		Entry e=get(name);
		if(e==null)return false;
		entries.remove(e);
		e.custom.set(null);
		return true;
	}
	/** One given up (remove) is the stack's again, at its place in the list and drawn with its graph (Undo); false when the name is taken since */
	synchronized boolean putBack(Entry e,int at,ShaderGraph3D graph){
		if(get(e.name())!=null)return false;
		entries.add(Math.max(0,Math.min(at,entries.size())),e);
		e.custom.set(graph);
		return true;
	}
	/** A name no shader has (the built-in ones' included): base, base 2, base 3 … */
	synchronized String unusedName(String base){
		String b=base.trim().isEmpty()?"shader":base.trim();
		if(get(b)==null&&Shaders3D.id(b)<0)return b;
		for(int i=2;;i++){ String n=b+" "+i; if(get(n)==null&&Shaders3D.id(n)<0)return n; }
	}

	// ================================================================== as scripts (and the MCP) use them

	/**
	 * {@code create shader3D ["name"] with <text>}: the stack's shader of that name made, or made again from the text; its
	 * name (the error, with the line in the text as given, when the text makes no shader - nothing changed then). The stack is
	 * changed and the card's 3D drawn again.
	 */
	static String create(OStack st,String name,String text) throws xTalkException {
		if(st==null)throw new xTalkException("No stack is open");
		Entry e;
		try{ e=of(st).define(name,text); }
		catch(ShaderText3D.Error x){ throw new xTalkException("Shader line {0}: {1}",String.valueOf(x.line),x.detail); }
		st.changed=true;
		Scene3DLook.redraw(st);
		return e.name();
	}
	/** {@code delete shader3D "name"}: what chose it draws as if it chose none (and keeps the name) */
	static void delete(OStack st,String name) throws xTalkException {
		StackShaders3D s=peek(st);
		if(s==null||!s.remove(name)){
			if(Shaders3D.id(name)>=0)throw new xTalkException("{0} is a built-in shader: it can't be deleted",name.trim());
			throw new xTalkException("The stack has no shader {0}",name.trim());
		}
		st.changed=true;
		Scene3DLook.redraw(st);
	}
	/** {@code the shaders3D}: the built-in shaders' names, then the stack's own, one a line */
	static String list(OStack st){ return String.join("\n",Scene3DShaders.names(st)); }

	/** A text with its first and last lines as the shader language wants them, and how many lines were put before */
	private static final class Wrapped {
		final String text; final int shift;
		Wrapped(String text,int shift){ this.text=text; this.shift=shift; }
	}
	private static Wrapped wrap(String name,String text){
		String t=text==null?"":text.replace("\r\n","\n").replace('\r','\n');
		for(String line:t.split("\n",-1)){
			String s=line.trim();
			if(s.isEmpty()||s.startsWith("--"))continue;
			if(s.toLowerCase(Locale.ROOT).startsWith("shader3d"))return new Wrapped(t,0);
			break;
		}
		String n=name.isEmpty()?"shader":name;
		StringBuilder b=new StringBuilder("shader3D \"").append(n).append("\"\n");
		for(String line:t.strip().split("\n",-1))b.append("  ").append(line.strip()).append('\n');
		b.append("end shader3D\n");
		return new Wrapped(b.toString(),1);
	}

	/** The text of a built-in shader (a copy to start one's own from), with another name */
	static String builtInText(String builtIn,String newName){
		int id=Shaders3D.id(builtIn);
		if(id<=0)return "shader3D \""+newName+"\"\n"
			+"  -- each line sets one of baseColor, emissive, alpha, metallic, roughness, normal, offset to an expression of\n"
			+"  -- the material's own values (baseColor …), time, uv, fresnel(n), noise(…), sin, mix … and the params\n"
			+"  param tint color 255,200,120\n"
			+"  param amount number 0..1 default 0.3\n"
			+"  emissive = tint * amount * fresnel(2)\n"
			+"end shader3D\n";
		String t=Shaders3DBuiltin.TEXTS[id].strip();
		int nl=t.indexOf('\n');
		return "shader3D \""+newName+"\""+(nl<0?"":t.substring(nl))+"\n";
	}

	// ================================================================== saved

	void write(XmlOut w) throws XmlException {
		List<Entry> list=entries();
		if(list.isEmpty())return;
		w.writeCharacters("\n\t\t");
		w.writeStartElement("shaders3d");
		for(Entry e:list){
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("shader3d");
			w.writeAttribute("name",e.name());
			ShaderGraph3D g=e.graph();
			if(g!=null)w.writeAttribute("version",Integer.toString(g.version));
			else if(e.keptVersion!=null)w.writeAttribute("version",e.keptVersion);
			XmlKeep.writeAttributes(w,e.keptAttrs);
			w.writeCharacters("\n\t\t\t\t");
			w.writeStartElement("text");
			w.writeCharacters(e.text);
			w.writeEndElement();
			String json=g!=null?g.json():e.keptGraph;
			if(json!=null){
				w.writeCharacters("\n\t\t\t\t");
				w.writeStartElement("graph");
				w.writeCharacters(json);
				w.writeEndElement();
			}
			XmlKeep.write(w,e.keptXml,"\n\t\t\t\t");
			w.writeCharacters("\n\t\t\t");
			w.writeEndElement();
		}
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
	}

	private static final java.util.Set<String> ATTRIBUTES=java.util.Set.of("name","version");

	/** Read from {@code <shaders3d>} (the reader at its start): each shader's graph made from its text, else from its saved graph */
	static StackShaders3D read(XmlIn r) throws XmlException {
		StackShaders3D s=new StackShaders3D();
		String name=null,text=null,graph=null,version=null;
		List<String[]> attrs=null;
		List<XmlKeep.Node> kept=null;
		while(r.hasNext()){
			int ev=r.next();
			if(ev==XmlIn.START_ELEMENT){
				String elm=r.getLocalName();
				if(elm.equals("shader3d")){
					name=r.getAttributeValue(null,"name"); version=r.getAttributeValue(null,"version"); text=null; graph=null; kept=null;
					attrs=XmlKeep.unknownAttributes(r,ATTRIBUTES);
				}
				else if(elm.equals("text")&&name!=null)text=r.getElementText();
				else if(elm.equals("graph")&&name!=null)graph=r.getElementText();
				else if(name!=null)kept=XmlKeep.add(kept,r);
			}else if(ev==XmlIn.END_ELEMENT){
				String elm=r.getLocalName();
				if(elm.equals("shader3d")){
					if(name!=null&&!name.isBlank()&&s.get(name)==null)s.add(name.trim(),text==null?"":text,graph,version,attrs,kept);
					name=null;
				}
				else if(elm.equals("shaders3d"))break;
			}
		}
		return s;
	}
	/** One read: drawn with the text's graph, else the saved graph, else none (kept, its error told) */
	private void add(String name,String text,String graph,String version,List<String[]> attrs,List<XmlKeep.Node> kept){
		Entry e=new Entry(Shaders3D.newCustom(name),text);
		e.keptAttrs=attrs; e.keptXml=kept; e.keptVersion=version;
		ShaderGraph3D g=null;
		try{ g=ShaderText3D.parse(text); if(!g.id.trim().equalsIgnoreCase(name))g=null; }
		catch(ShaderText3D.Error x){ e.error=x.getMessage(); }
		if(g==null&&graph!=null){
			try{ g=ShaderGraph3D.fromJson(graph,text); e.keptGraph=graph; }
			catch(IllegalArgumentException x){ if(e.error==null)e.error=x.getMessage(); }
		}
		if(g==null&&e.error==null)e.error="the text names another shader";
		if(g==null&&graph!=null)e.keptGraph=graph;
		e.custom.set(g);
		entries.add(e);
	}
}
