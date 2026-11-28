import java.util.ArrayList;
import java.util.List;

/**
 * A shared behavior: a script of the stack that buttons, fields, shapes and panels can take on (OObject.behaviorId). Its
 * handlers run with the assigned object as {@code me}, after that object's own script and before the next stop of the
 * message path (TTalk.ReceiveMessage). Editing the definition reaches every object that has it.
 * <p>
 * A definition has an id that never changes (assignments keep the id, so renaming it renames it everywhere), a name unique
 * in its stack ignoring case, and a HyperTalk script edited in the Script Editor like any other. It is written as
 * {@code <behaviors><behavior id name><script/></behavior></behaviors>} at the end of the stack element, only when the stack
 * has some: a stack without behaviors reads and writes as before.
 */
public class OBehavior extends OObject {
	final OStack stack;

	OBehavior(OStack stack, int id, String name){
		this.stack = stack;
		this.parent = stack;
		this.id = id;
		this.name = name==null ? "" : name;
		this.objectType = "behavior";
		this.scriptList = new ArrayList<String>();
	}

	@Override public void setScript(String str){
		super.setScript(str==null ? "" : str);
		if(stack!=null) stack.changed = true;
	}

	String getScriptText(){ return String.join("\n", scriptList); }

	@Override public String typeName(){ return "behavior"; }
	@Override public String getShortName(){ return "behavior \""+name+"\""; }
	@Override public String getLongName(){ return stack==null ? getShortName() : getShortName()+" of "+stack.getLongName(); }

	//---------------------------------------------------------------- the stack's list

	/** The stack an object belongs to (a part through its card or background), or null */
	static OStack stackOf(OObject obj){
		for(OObject o = obj; o!=null; o = o.parent){
			if(o instanceof OStack) return (OStack)o;
			if(o instanceof OCardBase) return ((OCardBase)o).stack;
		}
		return null;
	}

	static OBehavior byId(OStack stack, int id){
		if(stack==null || id==0) return null;
		ArrayList<OBehavior> list = stack.behaviors;
		for(int i=0; i<list.size(); i++){ OBehavior b = list.get(i); if(b.id==id) return b; }
		return null;
	}

	static OBehavior named(OStack stack, String name){
		if(stack==null || name==null) return null;
		String n = name.trim();
		for(OBehavior b : stack.behaviors) if(b.name.equalsIgnoreCase(n)) return b;
		return null;
	}

	/** The definition assigned to obj, or null: none, or an id this stack has no definition for (it passes through) */
	static OBehavior of(OObject obj){
		if(obj==null || obj.behaviorId==0) return null;
		return byId(stackOf(obj), obj.behaviorId);
	}

	/** Whether a button, field, shape or panel can take a behavior */
	static boolean canHave(OObject obj){
		return obj instanceof OButton || obj instanceof OField || obj instanceof OShape || obj instanceof OPanel;
	}

	static String checkName(OStack stack, String name, OBehavior except) throws xTalkException {
		String n = name==null ? "" : name.trim();
		if(n.isEmpty()) throw new xTalkException("A behavior needs a name");
		if(n.indexOf('\n')>=0 || n.indexOf('\r')>=0 || n.indexOf('"')>=0) throw new xTalkException("Behavior names cannot contain quotes or returns");
		OBehavior same = named(stack, n);
		if(same!=null && same!=except) throw new xTalkException("There is already a behavior named {0}", n);
		return n;
	}

	static OBehavior create(OStack stack, String name, String script) throws xTalkException {
		String n = checkName(stack, name, null);
		int id = 1;
		for(OBehavior b : stack.behaviors) id = Math.max(id, b.id+1);
		id = Math.max(id, stack.lastBehaviorId+1);
		stack.lastBehaviorId = id;
		OBehavior b = new OBehavior(stack, id, n);
		if(script!=null && !script.isEmpty()) b.setScript(script);
		ArrayList<OBehavior> next = new ArrayList<OBehavior>(stack.behaviors);
		next.add(b);
		stack.behaviors = next; //a new list: a message going along a path meanwhile keeps the one it read
		stack.changed = true;
		return b;
	}

	void rename(String name) throws xTalkException {
		String n = checkName(stack, name, this);
		if(n.equals(this.name)) return;
		this.name = n;
		stack.changed = true;
	}

	/** Deletes the definition; while objects still have it, nothing is deleted and the error names them */
	void delete() throws xTalkException {
		List<OObject> users = users();
		if(!users.isEmpty()){
			StringBuilder names = new StringBuilder();
			for(int i=0; i<users.size() && i<5; i++){
				if(names.length()>0) names.append(", ");
				names.append(users.get(i).getShortName());
			}
			if(users.size()>5) names.append(", …");
			throw new xTalkException("Behavior {0} is still used by {1}", name, names.toString());
		}
		ArrayList<OBehavior> next = new ArrayList<OBehavior>(stack.behaviors);
		next.remove(this);
		stack.behaviors = next;
		stack.changed = true;
	}

	/** The stack's backgrounds and cards, each once */
	private static java.util.Set<OCardBase> layers(OStack stack){
		java.util.Set<OCardBase> layers = java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<OCardBase,Boolean>());
		if(stack.bgCacheList!=null) layers.addAll(stack.bgCacheList);
		if(stack.cdCacheList!=null) layers.addAll(stack.cdCacheList);
		return layers;
	}

	/** The buttons, fields, shapes and panels of the stack's cards and backgrounds that have this behavior */
	List<OObject> users(){
		ArrayList<OObject> out = new ArrayList<OObject>();
		if(stack==null) return out;
		java.util.Set<OCardBase> layers = layers(stack);
		for(OCardBase layer : layers){
			if(layer.partsList!=null) for(OObject p : layer.partsList) if(p.behaviorId==id) out.add(p);
			if(layer.shapeList!=null) for(OObject p : layer.shapeList) if(p.behaviorId==id) out.add(p);
			if(layer.panelList!=null) for(OObject p : layer.panelList) if(p.behaviorId==id) out.add(p);
		}
		return out;
	}

	/** The objects whose behavior id names no definition of the stack (a file whose definition was lost): their messages pass
	 *  that stage, and the Behaviors window and the Info pop-up name them so they can be fixed */
	static List<OObject> missingUsers(OStack stack){
		ArrayList<OObject> out = new ArrayList<OObject>();
		if(stack==null) return out;
		java.util.Set<OCardBase> layers = layers(stack);
		for(OCardBase layer : layers){
			ArrayList<OObject> all = new ArrayList<OObject>();
			if(layer.partsList!=null) all.addAll(layer.partsList);
			if(layer.shapeList!=null) all.addAll(layer.shapeList);
			if(layer.panelList!=null) all.addAll(layer.panelList);
			for(OObject p : all) if(p.behaviorId!=0 && byId(stack, p.behaviorId)==null) out.add(p);
		}
		return out;
	}

	/** Gives obj this behavior (null: none). The object's state for the behavior it had (its script locals) is let go. */
	static void assign(OObject obj, OBehavior b){
		int next = b==null ? 0 : b.id;
		if(obj.behaviorId==next) return;
		obj.behaviorId = next;
		obj.behaviorCode = null;
		HZ.scriptEpoch++; //compiled calls that went past this object look again
		if(obj.parent instanceof OCardBase) ((OCardBase)obj.parent).changed = true;
	}

	/** the behavior of obj: the definition's name, empty when it has none (an id with no definition reads as empty too) */
	static String nameOf(OObject obj){
		OBehavior b = of(obj);
		return b==null ? "" : b.name;
	}

	/** set the behavior of obj to a definition's name, or empty */
	static void setByName(OObject obj, String value) throws xTalkException {
		if(!canHave(obj)) throw new xTalkException("Only buttons, fields, shapes and panels have a behavior");
		String v = value==null ? "" : value.trim();
		if(v.isEmpty()){ assign(obj, null); return; }
		OBehavior b = named(stackOf(obj), v);
		if(b==null) throw new xTalkException("No such behavior: {0}", v);
		assign(obj, b);
	}

	//---------------------------------------------------------------- XML

	static void writeAll(XmlOut w, OStack stack) throws XmlException {
		if(stack.behaviors.isEmpty()) return;
		w.writeStartElement("behaviors");
		w.writeAttribute("next", Integer.toString(stack.lastBehaviorId));
		for(OBehavior b : stack.behaviors){
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("behavior");
			w.writeAttribute("id", Integer.toString(b.id));
			w.writeAttribute("name", b.name);
			w.writeStartElement("script");
			w.writeCharacters(b.getScriptText());
			w.writeEndElement();
			w.writeEndElement();
		}
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
		w.writeCharacters("\n\t\t");
	}

	/** Reads the behaviors element (the reader is on its start tag) up to its end tag */
	static void readAll(XmlIn r, OStack stack) throws XmlException {
		ArrayList<OBehavior> list = new ArrayList<OBehavior>();
		try{ stack.lastBehaviorId = Integer.parseInt(r.getAttributeValue(null, "next")); }catch(NumberFormatException | NullPointerException e){ /* from the ids */ }
		OBehavior current = null;
		while(r.hasNext()){
			int event = r.next();
			if(event==XmlIn.START_ELEMENT){
				String elm = r.getLocalName();
				if(elm.equals("behavior")){
					int id = 0;
					try{ id = Integer.parseInt(r.getAttributeValue(null, "id")); }catch(NumberFormatException | NullPointerException e){ id = 0; }
					String name = r.getAttributeValue(null, "name");
					current = id>0 && name!=null && !name.trim().isEmpty() && byIdIn(list, id)==null && namedIn(list, name)==null
						? new OBehavior(stack, id, name.trim()) : null;
					if(current!=null) list.add(current);
				}
				else if(elm.equals("script")){
					String script = r.getElementText();
					if(current!=null && !script.isEmpty()) for(String line : script.split("\n", -1)) current.scriptList.add(line);
				}
			}
			else if(event==XmlIn.END_ELEMENT){
				String elm = r.getLocalName();
				if(elm.equals("behavior")) current = null;
				else if(elm.equals("behaviors")) break;
			}
		}
		for(OBehavior b : list){
			b.stringList = new ArrayList[b.scriptList.size()];
			b.typeList = new ArrayList[b.scriptList.size()];
			stack.lastBehaviorId = Math.max(stack.lastBehaviorId, b.id);
		}
		stack.behaviors = list;
	}

	private static OBehavior byIdIn(List<OBehavior> list, int id){ for(OBehavior b : list) if(b.id==id) return b; return null; }
	private static OBehavior namedIn(List<OBehavior> list, String name){ for(OBehavior b : list) if(b.name.equalsIgnoreCase(name.trim())) return b; return null; }
}
