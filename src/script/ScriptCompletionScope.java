import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The stack around a script for completion (ScriptCompletion.Scope): the parts of the card the script works on, the
 * cards and backgrounds, the stack's handlers (ScriptIndex, with unsaved editor text), the stacks in use and Home, and
 * XCMDs. Objects are written as the script would refer to them from there ("card button &quot;OK&quot;", a part of
 * another card with "of card …").
 */
final class ScriptCompletionScope implements ScriptCompletion.Scope {
	private final OObject object;
	private final OStack stack;
	/** the card "button &quot;x&quot;" means from this script: its own card, or the stack's current card */
	private final OCard card;
	private ScriptIndex.Snapshot snapshot;

	ScriptCompletionScope(OObject object){
		this.object = object;
		this.stack = stackOf(object);
		this.card = cardOf(object, stack);
	}

	static OStack stackOf(OObject obj){
		for(OObject o = obj; o!=null; o = o.parent){
			if(o instanceof OStack) return (OStack)o;
			if(o instanceof OCardBase && ((OCardBase)o).stack!=null) return ((OCardBase)o).stack;
		}
		return null;
	}

	private static OCard cardOf(OObject obj, OStack stack){
		if(obj instanceof OCard) return (OCard)obj;
		if(obj!=null && obj.parent instanceof OCard) return (OCard)obj.parent;
		if(stack==null) return null;
		if(stack.curCard!=null && stack.curCard.stack==stack) return stack.curCard;
		try{
			if(!stack.cardIdList.isEmpty()) return stack.GetCardbyId(stack.cardIdList.get(0));
		}catch(RuntimeException e){ /* the card could not be read */ }
		return null;
	}

	private ScriptIndex.Snapshot snapshot(){
		if(snapshot==null) snapshot = ScriptIndex.snapshot(stack);
		return snapshot;
	}

	public List<ScriptCompletion.ObjectRef> objects(String kind){
		List<ScriptCompletion.ObjectRef> list = new ArrayList<ScriptCompletion.ObjectRef>();
		if(stack==null) return list;
		try{
			OBackground bg = card==null ? null : card.getBg();
			switch(kind){
			case "cardButton": if(card!=null && card.btnList!=null) for(OButton b : card.btnList) list.add(ref(b)); break;
			case "bgButton": if(bg!=null && bg.btnList!=null) for(OButton b : bg.btnList) list.add(ref(b)); break;
			case "cardField": if(card!=null && card.fldList!=null) for(OField f : card.fldList) list.add(ref(f)); break;
			case "bgField": if(bg!=null && bg.fldList!=null) for(OField f : bg.fldList) list.add(ref(f)); break;
			case "shape":
				if(card!=null && card.shapeList!=null) for(OShape s : card.shapeList) list.add(ref(s));
				if(bg!=null && bg.shapeList!=null) for(OShape s : bg.shapeList) list.add(ref(s));
				break;
			case "card":
				for(int i=0; i<stack.cardIdList.size() && list.size()<2000; i++){
					OCard cd = stack.GetCardbyId(stack.cardIdList.get(i));
					if(cd!=null) list.add(ref(cd));
				}
				break;
			case "background": for(OBackground b : stack.backgroundsInOrder()) list.add(ref(b)); break;
			case "action": // the stack's action names, the standard ones too (INPUT-TOUCH-PWA-SPEC-ja.md §3.6)
				for(InputActions.Action a : InputActions.of(stack).values()) list.add(new ScriptCompletion.ObjectRef(a.name, null, a.line.substring(a.line.indexOf(':')+1).trim()));
				break;
			case "dialogue": // the dialogues of the stack's scripts (DIALOGUE-SPEC-ja.md §10)
				for(OObject o : ScriptEditor.scriptedObjects(stack))
					if(o.scriptList!=null) for(DialogueScript d : DialogueScript.of(new ArrayList<String>(o.scriptList))) list.add(new ScriptCompletion.ObjectRef(d.name, null, ScriptIndex.label(o)));
				break;
			case "stack":
				Set<OStack> seen = new HashSet<OStack>();
				for(OStack s : stacksInUse()) if(seen.add(s)) list.add(ref(s));
				break;
			default: break;
			}
		}catch(RuntimeException e){
			//cards came and went while a script ran: nothing this time
		}
		return list;
	}

	private List<OStack> stacksInUse(){
		List<OStack> stacks = new ArrayList<OStack>();
		if(stack!=null) stacks.add(stack);
		if(stack!=null && stack.usingStacks!=null) for(OStack s : new ArrayList<OStack>(stack.usingStacks)) if(s!=null && !stacks.contains(s)) stacks.add(s);
		if(HZ.home!=null && !stacks.contains(HZ.home)) stacks.add(HZ.home);
		return stacks;
	}

	/** obj as written from this script */
	ScriptCompletion.ObjectRef ref(OObject obj){
		String name = obj.name==null ? "" : obj.name;
		String ref;
		if(obj instanceof OStack){
			ref = obj==stack ? "this stack" : obj==HZ.home ? "stack \"Home\"" : ScriptCompletion.quoteName("stack", name, obj.id);
		}
		else if(obj instanceof OCard) ref = ScriptCompletion.quoteName("card", name, obj.id);
		else if(obj instanceof OBackground) ref = ScriptCompletion.quoteName("background", name, obj.id);
		else{
			boolean onBg = obj.parent instanceof OBackground;
			String kind = obj instanceof OButton ? (onBg ? "bg button" : "card button")
					: obj instanceof OField ? (onBg ? "field" : "card field")
					: obj instanceof OShape ? (onBg ? "background shape" : "card shape") : obj.objectType;
			ref = ScriptCompletion.quoteName(kind, name, obj.id);
			if(obj.parent instanceof OCard && obj.parent!=card) ref += " of "+ScriptCompletion.quoteName("card", obj.parent.name, obj.parent.id);
			if(onBg && card!=null && obj.parent!=card.getBg()) ref += " of "+ScriptCompletion.quoteName("background", obj.parent.name, obj.parent.id);
		}
		return new ScriptCompletion.ObjectRef(name, ref, ScriptIndex.location(obj));
	}

	public List<ScriptCompletion.HandlerInfo> handlers(){
		List<ScriptCompletion.HandlerInfo> list = new ArrayList<ScriptCompletion.HandlerInfo>();
		Set<String> seen = new HashSet<String>();
		try{
			if(stack!=null){
				for(ScriptIndex.Item item : snapshot().items.values()){
					if(item.object==object) continue; //the script being edited is read from its text
					for(ScriptIndex.Handler h : item.handlers){
						if(!seen.add((h.function ? "f:" : "c:")+h.name.toLowerCase(Locale.ROOT))) continue;
						ScriptCompletion.HandlerInfo info = ScriptCompletion.handlerLine(item.lines[h.line], ScriptIndex.label(item.object));
						if(info!=null) list.add(info);
					}
				}
			}
			//the stacks in use and Home: their scripts are not all read (the names only, from the lint's cache)
			for(OStack s : stacksInUse()){
				if(s==stack || s.scriptList==null) continue;
				for(String line : new ArrayList<String>(s.scriptList)){
					ScriptCompletion.HandlerInfo info = ScriptCompletion.handlerLine(line, ScriptIndex.label(s));
					if(info!=null && seen.add((info.function ? "f:" : "c:")+info.name.toLowerCase(Locale.ROOT))) list.add(info);
				}
			}
		}catch(RuntimeException e){
			//a script changed while it was read
		}
		return list;
	}

	public List<ScriptCompletion.ObjectRef> handlersOf(String message){
		List<ScriptCompletion.ObjectRef> list = new ArrayList<ScriptCompletion.ObjectRef>();
		if(stack==null || message==null) return list;
		try{
			ArrayList<ScriptIndex.Site> sites = snapshot().handlerSites.get(message.toLowerCase(Locale.ROOT));
			if(sites!=null) for(ScriptIndex.Site s : sites) if(!s.handler.function) list.add(ref(s.item.object));
		}catch(RuntimeException e){
			//as above
		}
		return list;
	}

	public List<String> externals(boolean functions){
		List<String> list = new ArrayList<String>();
		Set<String> seen = new HashSet<String>();
		for(OStack s : stacksInUse()){
			if(s.rsrc==null) continue;
			try{
				for(Rsrc.xcmdClass x : s.rsrc.getXcmdResources()){
					if(x.name==null || "function".equals(x.type)!=functions) continue;
					if(seen.add(x.name.toLowerCase(Locale.ROOT))) list.add(x.name);
				}
			}catch(RuntimeException e){ /* resources being changed */ }
		}
		return list;
	}
}
