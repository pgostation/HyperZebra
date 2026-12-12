/**
 * 3D part templates (template3D, 3D-BASIC-SPEC-ja.md §8, 0.3): a shared behavior of the stack ({@link OBehavior}) that also
 * keeps the node it was made from. Its script runs for every model made from it (the behavior stage of the message path:
 * after the model's own script, with {@code me} the model), so a change to it reaches them all; a model made from it starts
 * as a copy of that node: shape, material, its changes per slot, scale, rotation and the other properties.
 */
import java.util.ArrayList;
import java.util.List;

final class Scene3DTemplates {
	private Scene3DTemplates(){}

	/** A template of the stack by name, id or number (from 1, among its templates), or null */
	static OBehavior find(OStack st,String ref,boolean byId){
		if(st==null)return null;
		String r=ref.trim();
		int i=0;
		for(OBehavior b:st.behaviors){
			if(!b.isTemplate3D())continue;
			i++;
			if(byId?Integer.toString(b.id).equals(r):b.name.equalsIgnoreCase(r))return b;
		}
		if(!byId&&!r.isEmpty()&&r.length()<9&&r.chars().allMatch(Character::isDigit)){
			int want=Integer.parseInt(r),k=0;
			for(OBehavior b:st.behaviors)if(b.isTemplate3D()&&++k==want)return b;
		}
		return null;
	}

	/** The stack's templates' names, one a line */
	static String names(OStack st){
		StringBuilder s=new StringBuilder();
		if(st!=null)for(OBehavior b:st.behaviors)if(b.isTemplate3D()){ if(s.length()>0)s.append('\n'); s.append(b.name); }
		return s.toString();
	}

	/**
	 * create template3D "name" from model3D …: a template of the model as it is; the model's script becomes the template's,
	 * and the model one made from it
	 */
	static OBehavior make(String name,ONode3D from) throws xTalkException {
		if(from.kind!=ONode3D.MODEL)throw new xTalkException("A template3D is made from a model3D");
		OStack st=from.stack();
		if(st==null)throw new xTalkException("A template3D needs a stack");
		OBehavior t=OBehavior.create(st,name.trim().isEmpty()?from.name:name,from.scriptList==null?"":String.join("\n",from.scriptList));
		from.setScript("");
		t.prototype3d=xml(from); // (the script is the template's now)
		OBehavior.assign(from,t);
		from.changed();
		return t;
	}

	/**
	 * A template of a model and the nodes in it (a Unity prefab taken in, ENGINE-ASSETS-SPEC-ja.md §4.4): as {@link #make}, and
	 * the nodes under the model (not the lights its file makes) are kept after it, so a model made from the template comes
	 * with copies of them, in it as they were
	 */
	static OBehavior makeTree(String name,ONode3D root) throws xTalkException {
		OBehavior t=make(name,root);
		// (one element round them all: an XML document has one top element; a template of one node has none)
		StringBuilder b=new StringBuilder("<template3d>").append(t.prototype3d);
		java.util.ArrayDeque<ONode3D> todo=new java.util.ArrayDeque<>(root.children());
		int guard=0;
		while(!todo.isEmpty()&&guard++<10000){
			ONode3D c=todo.poll();
			if(c.fromFile)continue;
			b.append(xml(c));
			todo.addAll(c.children());
		}
		t.prototype3d=b.append("</template3d>").toString();
		return t;
	}

	/** A model made from the template in a scene: a copy of its node with a new id, the name given (else the template's), and
	 *  copies of the nodes the template keeps in it */
	@SuppressWarnings("unchecked") //(the per-line tables: arrays of a generic type)
	static ONode3D instantiate(OBehavior t,OShape scene,String name) throws xTalkException {
		Scene3DPart part=scene.scene3d;
		ONode3D n;
		List<ONode3D> inside=new ArrayList<>();
		try{
			XmlIn r=Platform.get().xmlIn(new java.io.StringReader(t.prototype3d));
			while(r.hasNext()&&!(r.next()==XmlIn.START_ELEMENT&&r.getLocalName().equals("node3d"))){}
			n=ONode3D.readXML(r,scene);
			while(r.hasNext())if(r.next()==XmlIn.START_ELEMENT&&r.getLocalName().equals("node3d"))inside.add(ONode3D.readXML(r,scene));
		}catch(Exception e){ throw new xTalkException("The template3D {0} cannot be read",t.name); }
		java.util.Map<Integer,Integer> ids=new java.util.HashMap<>();
		ids.put(n.id,0);
		for(ONode3D c:inside)ids.put(c.id,part.newNodeId());
		n.id=part.newNodeId();
		ids.put(-1,n.id);
		n.name=name==null||name.isEmpty()?t.name:name;
		n.parentId=0;
		n.scriptList.clear();
		n.stringList=new java.util.ArrayList[0]; n.typeList=new java.util.ArrayList[0];
		n.behaviorId=t.id; n.behaviorCode=null;
		synchronized(part){ part.nodes.add(n); }
		int rootOld=-2;
		for(java.util.Map.Entry<Integer,Integer> e:ids.entrySet())if(e.getValue()==0)rootOld=e.getKey();
		for(ONode3D c:inside){
			Integer mine=ids.get(c.id);
			c.parentId=c.parentId==rootOld?n.id:ids.getOrDefault(c.parentId,n.id);
			c.id=mine;
			synchronized(part){ part.nodes.add(c); }
			c.changed();
		}
		n.changed();
		return n;
	}

	/** The recipe of the model a template keeps (a stack's own preset, 3D-MODELER-SPEC-ja.md §8.3), or null */
	static String recipeOf(OBehavior t){
		if(t==null||t.prototype3d==null)return null;
		java.util.regex.Matcher m=java.util.regex.Pattern.compile("<node3d\\b[^>]*?\\brecipe=\"([^\"]*)\"").matcher(t.prototype3d);
		if(!m.find())return null;
		return m.group(1).replace("&quot;","\"").replace("&lt;","<").replace("&gt;",">").replace("&apos;","'").replace("&amp;","&");
	}

	/** A node's node3d XML (what a template keeps) */
	private static String xml(ONode3D n) throws xTalkException {
		try{
			java.io.StringWriter out=new java.io.StringWriter();
			XmlOut w=Platform.get().xmlOut(out);
			n.writeXML(w);
			w.flush();
			return XmlText.encodeControlChars(out.toString());
		}catch(Exception e){ throw new xTalkException("Cannot make the template3D: {0}",String.valueOf(e.getMessage())); }
	}
}
