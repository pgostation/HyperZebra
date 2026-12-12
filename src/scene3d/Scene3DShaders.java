/**
 * The shader a model or a material slot chooses (SHADER-SPEC-ja.md §12) as properties: shader, shaderParams, shaderColor.
 * One of these is held by a model (all its slots) and may be by each of its material3D (that slot); Shaders3D draws it.
 * <p>
 * A built-in shader is kept by its id, its parameters by position. One of the stack's own (H2, StackShaders3D) is kept by
 * its name and its parameters as written (name=value), and looked up in the stack each time it is drawn or read - so the
 * shader edited (parameters added, put in another order) or made again after it was given up, the model draws it, and a
 * name the stack does not have (a later version's built-in shader, a stack shader given up) is kept, read back and written
 * back as it was, and drawn as if none were chosen (the stack's default shader).
 */
final class Scene3DShaders {
	/** Shaders3D id of a built-in shader (INHERIT: none, or one of the stack's: custom), parameters (null or NaN: the
	 *  defaults), colour (sRGB; null: the default) */
	int shader=Shaders3D.INHERIT;
	float[] params;
	Integer colour;
	/** The stack's shader of this name (null: a built-in one or none), its parameters as written ("speed=2,…"; null: the
	 *  defaults), its colour as written when it was not one (kept) */
	String custom,customParams,customColour;

	boolean chosen(){ return shader>=0||custom!=null; }
	/** It moves by itself (a frame is due every tick) */
	boolean moving(OStack st){ return Shaders3D.moving(drawnId(st)); }

	Scene3DShaders copy(){
		Scene3DShaders c=new Scene3DShaders();
		c.shader=shader; c.params=params==null?null:params.clone(); c.colour=colour;
		c.custom=custom; c.customParams=customParams; c.customColour=customColour;
		return c;
	}

	// ================================================================== what is drawn

	/** The Shaders3D id it draws with in that stack (INHERIT: none chosen, or a name the stack has no shader of - drawn as
	 *  if none were chosen, as H1 drew a later version's built-in one) */
	int drawnId(OStack st){
		if(custom==null)return shader;
		StackShaders3D s=StackShaders3D.peek(st);
		int id=s==null?-1:s.id(custom);
		return id<0||Shaders3D.graph(id)==null?Shaders3D.INHERIT:id;
	}
	/** Its parameters there, by position in the shader's order (null: the defaults) */
	float[] drawnParams(OStack st){
		if(custom==null)return params;
		if(customParams==null)return null;
		int id=drawnId(st);
		if(id<Shaders3D.BUILTIN)return null;
		try{ return Shaders3D.parseParams(id,customParams,true); }catch(IllegalArgumentException e){ return null; }
	}
	/** Something that changes when what it draws changes (a model's materials made again: ONode3D.toRender) */
	String key(OStack st){
		int id=drawnId(st);
		return shader+"|"+custom+"|"+id+"@"+Shaders3D.stamp(id)+"|"+java.util.Arrays.toString(params)+"|"+customParams+"|"+colour;
	}

	/** Puts it on a material the renderer draws (the stack's shaders looked up in st) */
	void applyTo(Render3DScene.Material m,OStack st){
		m.shader=drawnId(st); m.shaderParams=drawnParams(st); m.shaderColor=colour;
		if(m.shaderParams!=null)m.shaderParams=m.shaderParams.clone();
	}

	// ================================================================== as a script reads and sets it

	/** One of the three properties as a script reads it, or null when p is none of them */
	String property(String p,OStack st){
		switch(p){
			case "shader": return custom!=null?custom:chosen()?Shaders3D.name(shader):"";
			case "shaderparams":{
				if(!chosen())return "";
				int id=drawnId(st);
				if(custom!=null&&id<Shaders3D.BUILTIN)return customParams==null?"":customParams; // (the stack has it not: as written)
				return Shaders3D.paramsText(id,drawnParams(st));
			}
			case "shadercolor":{
				if(!chosen())return "";
				int id=drawnId(st);
				if(custom!=null&&colour==null&&customColour!=null)return customColour;
				return ONode3D.colourText(Shaders3D.colour(id,colour));
			}
		}
		return null;
	}

	static boolean isProperty(String p){ return p.equals("shader")||p.equals("shaderparams")||p.equals("shadercolor"); }

	/** The id its parameters are read and set by: an error when none is chosen or the stack has not the shader */
	private int paramsId(OStack st) throws xTalkException {
		if(!chosen())throw new xTalkException("Choose its shader first (set the shader to …)");
		int id=drawnId(st);
		if(custom!=null&&id<Shaders3D.BUILTIN)throw new xTalkException("No such shader: {0}. Use one of: {1}",custom,String.join(", ",names(st)));
		return id;
	}

	/** One parameter by its name, as {@code the shaderParam "speed" of …} reads it (SHADER-SPEC-ja.md §5.2): a number, or the
	 *  colour as r,g,b; empty when no shader is chosen */
	String param(String name,OStack st) throws xTalkException {
		if(!chosen())return "";
		int id=paramsId(st);
		int i=paramIndex(id,name);
		if(i>=0)return Look3D.num(Shaders3D.params(id,drawnParams(st))[i]);
		return ONode3D.colourText(Shaders3D.colour(id,colour));
	}
	/** What sets that one parameter, the others kept: {"shaderparams", the parameters as name=value} or {"shadercolor", value} */
	String[] paramSetting(String name,String value,OStack st) throws xTalkException {
		int id=paramsId(st);
		int i=paramIndex(id,name);
		if(i<0)return new String[]{"shadercolor",value};
		String[] names=Shaders3D.paramNames(id);
		float f;
		try{ f=Float.parseFloat(value.trim()); }catch(NumberFormatException e){ f=Float.NaN; }
		if(!Float.isFinite(f))throw new xTalkException("The shaderParam {0} is a number",names[i]);
		float[] now=drawnParams(st);
		StringBuilder sb=new StringBuilder();
		for(int k=0;k<names.length;k++){
			float v=k==i?f:now!=null&&k<now.length?now[k]:Float.NaN;
			if(!Float.isFinite(v))continue;
			if(sb.length()>0)sb.append(',');
			sb.append(names[k]).append('=').append(ONode3D.num(v));
		}
		return new String[]{"shaderparams",sb.toString()};
	}
	/** Its number parameter of that name (-1: the colour's) */
	private static int paramIndex(int id,String name) throws xTalkException {
		String n=name.trim();
		String[] names=Shaders3D.paramNames(id);
		for(int i=0;i<names.length;i++)if(names[i].equalsIgnoreCase(n))return i;
		String c=Shaders3D.colourName(id);
		if(c!=null&&c.equalsIgnoreCase(n))return -1;
		java.util.List<String> all=new java.util.ArrayList<>(java.util.Arrays.asList(names));
		if(c!=null)all.add(c);
		throw new xTalkException("The {0} shader has no parameter {1}. It has: {2}",Shaders3D.name(id),n,String.join(", ",all));
	}

	/** The shaders a model may choose in that stack: the built-in ones, then the stack's own */
	static java.util.List<String> names(OStack st){
		java.util.List<String> l=new java.util.ArrayList<>(java.util.Arrays.asList(Shaders3D.NAMES));
		StackShaders3D s=StackShaders3D.peek(st);
		if(s!=null)for(StackShaders3D.Entry e:s.entries())l.add(e.name());
		return l;
	}

	/** {@code the shaderParam "name" of} a model3D or material3D */
	static String paramOf(OObject obj,String name) throws xTalkException {
		if(obj instanceof OMaterial3D m)return m.shaders==null?"":m.shaders.param(name,m.node().stack());
		if(obj instanceof ONode3D n)return n.shaders.param(name,n.stack());
		throw new xTalkException("Only a model3D or a material3D has a shaderParam");
	}
	/** {@code set the shaderParam "name" of} a model3D or material3D {@code to} value: as its shaderParams or shaderColor */
	static void setParamOf(OObject obj,String name,String value) throws xTalkException {
		Scene3DShaders s=obj instanceof OMaterial3D m?m.shaders:obj instanceof ONode3D n?n.shaders:null;
		if(!(obj instanceof OMaterial3D)&&!(obj instanceof ONode3D))throw new xTalkException("Only a model3D or a material3D has a shaderParam");
		if(s==null||!s.chosen())throw new xTalkException("Choose its shader first (set the shader to …)");
		OStack st=obj instanceof OMaterial3D m?m.node().stack():((ONode3D)obj).stack();
		String[] pv=s.paramSetting(name,value,st);
		boolean done=obj instanceof OMaterial3D m?m.setProperty(pv[0],pv[1]):((ONode3D)obj).setProperty(pv[0],pv[1]);
		if(!done)throw new xTalkException("Can't set the {0} of a {1}","shaderParam",obj instanceof OMaterial3D?"material3D":((ONode3D)obj).typeName());
	}

	/** Sets one of the three (false when p is none of them); the stack's shaders looked up in st */
	boolean setProperty(String p,String value,OStack st) throws xTalkException {
		String v=value.trim();
		switch(p){
			case "shader":{
				if(v.isEmpty()){ shader=Shaders3D.INHERIT; custom=null; params=null; colour=null; customParams=customColour=null; return true; }
				int s=Shaders3D.id(v);
				if(s>=0){
					if(s!=shader||custom!=null){ params=null; colour=null; customParams=customColour=null; }
					shader=s; custom=null;
					return true;
				}
				StackShaders3D own=StackShaders3D.peek(st);
				StackShaders3D.Entry e=own==null?null:own.get(v);
				if(e==null)throw new xTalkException("No such shader: {0}. Use one of: {1}",v,String.join(", ",names(st)));
				if(custom==null||!custom.equalsIgnoreCase(e.name())){ params=null; colour=null; customParams=customColour=null; }
				shader=Shaders3D.INHERIT; custom=e.name();
				return true;
			}
			case "shaderparams":{
				if(v.isEmpty()){ params=null; customParams=null; return true; }
				int id=paramsId(st);
				float[] ps;
				try{ ps=Shaders3D.parseParams(id,v); }catch(IllegalArgumentException e){ throw new xTalkException(e.getMessage()); }
				if(custom==null){ params=ps; return true; }
				String[] names=Shaders3D.paramNames(id);
				StringBuilder sb=new StringBuilder();
				for(int i=0;i<names.length;i++){
					if(!Float.isFinite(ps[i]))continue;
					if(sb.length()>0)sb.append(',');
					sb.append(names[i]).append('=').append(ONode3D.num(ps[i]));
				}
				customParams=sb.length()==0?null:sb.toString();
				return true;
			}
			case "shadercolor": case "shadercolour":
				if(v.isEmpty()){ colour=null; customColour=null; return true; }
				if(!chosen())throw new xTalkException("Choose its shader first (set the shader to …)");
				colour=ONode3D.colour(p,v)&0xffffff;
				customColour=null;
				return true;
		}
		return false;
	}

	// ================================================================== saved

	/** As attributes of the node's or material's element (only when chosen) */
	void write(XmlOut w) throws XmlException {
		if(!chosen())return;
		if(custom!=null){
			w.writeAttribute("shader",custom);
			if(customParams!=null)w.writeAttribute("shaderParams",customParams);
			if(colour!=null)w.writeAttribute("shaderColor",String.format("#FF%06X",colour&0xffffff));
			else if(customColour!=null)w.writeAttribute("shaderColor",customColour);
			return;
		}
		w.writeAttribute("shader",Shaders3D.name(shader));
		if(params!=null){
			StringBuilder sb=new StringBuilder();
			for(int i=0;i<params.length;i++){ if(i>0)sb.append(','); if(Float.isFinite(params[i]))sb.append(ONode3D.num(params[i])); }
			w.writeAttribute("shaderParams",sb.toString());
		}
		if(colour!=null)w.writeAttribute("shaderColor",String.format("#FF%06X",colour&0xffffff));
	}
	/** Read back from those attributes: a name that is not a built-in shader is the stack's (looked up when drawn) */
	static Scene3DShaders read(XmlIn r){
		Scene3DShaders s=new Scene3DShaders();
		String v=r.getAttributeValue(null,"shader");
		if(v==null||v.isBlank())return s;
		String c=r.getAttributeValue(null,"shaderColor");
		java.awt.Color col=c==null?null:OShape.color(c);
		s.shader=Shaders3D.id(v);
		if(s.shader<0){
			s.shader=Shaders3D.INHERIT;
			s.custom=v.trim();
			s.customParams=r.getAttributeValue(null,"shaderParams");
			if(col!=null)s.colour=col.getRGB()&0xffffff; else s.customColour=c;
			return s;
		}
		String ps=r.getAttributeValue(null,"shaderParams");
		if(ps!=null)try{ s.params=Shaders3D.parseParams(s.shader,ps); }catch(IllegalArgumentException e){}
		if(col!=null)s.colour=col.getRGB()&0xffffff;
		return s;
	}
}
