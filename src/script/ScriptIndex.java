import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.TreeMap;

/**
 * What the Script Editor's workspace shows about a whole stack without going to any card: which objects have scripts and
 * which handlers they define (read from the editor's unsaved text where a script is open), and the path a message is
 * expected to take from an object (predicted from the scripts, or as a run went: {@link MessagePathTrace}).
 * No Swing here, so it can be tested headless (ScriptWorkspaceTest).
 */
final class ScriptIndex {
	private ScriptIndex(){}

	//---------------------------------------------------------------- handlers of one script

	/** A handler: on/function line to its end line (0-based), and whether it passes its message on */
	static final class Handler {
		final String name;
		final boolean function;
		final int line;
		int endLine;
		/** PASS_NONE, PASS_MAYBE (a pass inside an if, repeat or else, or after an exit/return under a condition) or
		 *  PASS_ALWAYS (a pass at the handler's top level that nothing before can leave out) */
		int pass = PASS_NONE;
		/** the handler has a send or do statement: where its messages go is decided when it runs */
		boolean dynamic;
		Handler(String name, boolean function, int line){
			this.name = name;
			this.function = function;
			this.line = line;
			this.endLine = line;
		}
		String keyword(){ return function ? "function" : "on"; }
	}

	static final int PASS_NONE = 0, PASS_MAYBE = 1, PASS_ALWAYS = 2;

	/** The handlers of a script in order. Lines outside any handler are skipped; an unterminated handler runs to the end. */
	static ArrayList<Handler> handlers(String[] lines){
		ArrayList<Handler> list = new ArrayList<Handler>();
		Handler current = null;
		//block nesting inside the handler: 'i' = block if, 'r' = repeat
		StringBuilder blocks = new StringBuilder();
		boolean pendingIf = false; //"if cond" on a line of its own, its then on the next
		boolean mayLeave = false; //an exit or return under a condition came before: a later pass may never be reached
		boolean left = false; //an exit or return at the top level came before: the lines after it never run
		int closures = 0; //inside create closure … end closure: those lines run when the closure is invoked, not here
		for(int i=0; lines!=null && i<lines.length; i++){
			String[] w = words(lines[i]);
			if(w.length==0) continue;
			String first = w[0].toLowerCase(Locale.ROOT);
			if(current==null){
				if((first.equals("on") || first.equals("function")) && w.length>=2){
					closures = 0;
					current = new Handler(w[1], first.equals("function"), i);
					blocks.setLength(0);
					pendingIf = false;
					mayLeave = false;
					left = false;
				}
				continue;
			}
			current.endLine = i;
			if(first.equals("create") && w.length>=2 && w[1].equalsIgnoreCase("closure")){ closures++; continue; }
			if(closures>0){
				if(first.equals("end") && w.length>=2 && w[1].equalsIgnoreCase("closure")) closures--;
				continue;
			}
			if(first.equals("end") && w.length>=2){
				String what = w[1].toLowerCase(Locale.ROOT);
				if(what.equals("if") || what.equals("repeat")){
					if(blocks.length()>0) blocks.setLength(blocks.length()-1);
					continue;
				}
				if(what.equalsIgnoreCase(current.name)){
					list.add(current);
					current = null;
					continue;
				}
				continue;
			}
			if(first.equals("repeat")){ blocks.append('r'); pendingIf = false; continue; }
			int stmt = 0; //where the statement on this line starts
			boolean conditional = false;
			if(first.equals("if") || first.equals("else") || (first.equals("then") && pendingIf)){
				int k = 0;
				boolean elseIf = false;
				if(first.equals("else")){
					k = 1;
					conditional = true;
					if(w.length==1){ pendingIf = false; continue; } //else of a block if
					if(w[1].equalsIgnoreCase("if")){ elseIf = true; k = 2; }
				}
				if(first.equals("if") || elseIf){
					int then = indexOf(w, "then", k);
					if(then<0){ pendingIf = true; continue; }
					if(then==w.length-1){
						//a block if (an else if goes on with the block it is in)
						if(!(elseIf && blocks.length()>0 && blocks.charAt(blocks.length()-1)=='i')) blocks.append('i');
						continue;
					}
					stmt = then+1;
					conditional = true;
				}
				else if(first.equals("then")){
					pendingIf = false;
					if(w.length==1){ blocks.append('i'); continue; }
					stmt = 1;
					conditional = true;
				}
				else stmt = k;
			}
			pendingIf = false;
			if(stmt>=w.length) continue;
			if(left) continue;
			String verb = w[stmt].toLowerCase(Locale.ROOT);
			boolean underCondition = conditional || blocks.length()>0;
			if(verb.equals("pass")){
				int how = underCondition || mayLeave ? PASS_MAYBE : PASS_ALWAYS;
				current.pass = Math.max(current.pass, how);
			}
			else if(leavesHandler(w, stmt)){
				if(underCondition) mayLeave = true;
				else left = true;
			}
			else if(verb.equals("send") || verb.equals("do")) current.dynamic = true;
		}
		if(current!=null) list.add(current);
		return list;
	}

	/** exit <handler>, exit to HyperCard or return: the handler ends there (exit repeat and next repeat do not) */
	private static boolean leavesHandler(String[] w, int stmt){
		String verb = w[stmt].toLowerCase(Locale.ROOT);
		if(verb.equals("return")) return true;
		if(!verb.equals("exit")) return false;
		return stmt+1<w.length && !w[stmt+1].equalsIgnoreCase("repeat");
	}

	private static int indexOf(String[] w, String word, int from){
		for(int i=from; i<w.length; i++) if(w[i].equalsIgnoreCase(word)) return i;
		return -1;
	}

	/** The words of a line without its comment (a -- outside quotes) */
	static String[] words(String line){
		if(line==null) return new String[0];
		boolean quoted = false;
		int end = line.length();
		for(int i=0; i<line.length(); i++){
			char c = line.charAt(i);
			if(c=='"') quoted = !quoted;
			else if(!quoted && c=='-' && i+1<line.length() && line.charAt(i+1)=='-'){ end = i; break; }
		}
		String text = line.substring(0, end).strip();
		if(text.isEmpty()) return new String[0];
		return text.split("[ \\t\\u3000]+");
	}

	/** The handler whose lines hold {@code line}, or null */
	static Handler handlerAt(List<Handler> handlers, int line){
		for(Handler h : handlers) if(h.line<=line && line<=h.endLine) return h;
		return null;
	}

	/** The handler for message in the list, by type (a function call meets function handlers only) */
	static Handler find(List<Handler> handlers, String message, boolean function){
		if(message==null) return null;
		for(Handler h : handlers) if(h.function==function && h.name.equalsIgnoreCase(message)) return h;
		return null;
	}

	//---------------------------------------------------------------- names shown

	/** Button “OK” / Card id 7 (the kind is translated) */
	static String label(OObject obj){
		if(obj==null) return "HyperZebra"; //the end of the path: the program itself (it said HyperCard in a HyperZebra stack)
		if(obj instanceof OStack){
			if(obj==HZ.home) return "Home";
			if(obj.name==null || obj.name.isEmpty()) return kindName(obj);
			return International.t("{0} “{1}”", kindName(obj), obj.name);
		}
		if(obj.name==null || obj.name.isEmpty()) return International.t("{0} id {1}", kindName(obj), obj.id);
		return International.t("{0} “{1}”", kindName(obj), obj.name);
	}

	static String kindName(OObject obj){
		String type = obj.objectType==null ? "" : obj.objectType;
		switch(type){
		case "stack": return International.tc("script", "Stack");
		case "background": return International.tc("script", "Background");
		case "card": return International.tc("script", "Card");
		case "button": return International.tc("script", "Button");
		case "field": return International.tc("script", "Field");
		case "shape": return International.tc("script", "Shape");
		case "panel": return International.tc("script", "Panel");
		case "behavior": return International.tc("script", "Behavior");
		default: return type;
		}
	}

	/** The object that owns obj in the stack's structure (a part's card or background, a card's... nothing: cards and
	 *  backgrounds hang off the stack), for the jump bar: never a panel, which is membership, not ownership */
	static OObject owner(OObject obj){
		if(obj==null || obj instanceof OStack) return null;
		if(obj instanceof OCardBase) return ((OCardBase)obj).stack;
		return obj.parent;
	}

	/** Stack ＞ Card “Q” ＞ Button “Answer”: the owners from the stack down to obj */
	static ArrayList<OObject> ownerChain(OObject obj){
		ArrayList<OObject> chain = new ArrayList<OObject>();
		for(OObject o = obj; o!=null && chain.size()<8; o = owner(o)) chain.add(0, o);
		return chain;
	}

	/** Where obj is, for the second line of a list row: Card “Q” · id 3, and its panel if it is in one */
	static String location(OObject obj){
		StringBuilder s = new StringBuilder();
		OObject own = owner(obj);
		if(own!=null && !(own instanceof OStack)) s.append(label(own)).append("  · ");
		if(obj instanceof OStack) s.append(obj.name);
		else s.append("id ").append(obj.id);
		OPanel panel = panelOf(obj);
		if(panel!=null) s.append("  · ").append(International.t("in {0}", label(panel)));
		return s.toString();
	}

	static OPanel panelOf(OObject obj){
		return obj!=null && obj.parent instanceof OCardBase ? ((OCardBase)obj.parent).panelOf(obj) : null;
	}

	//---------------------------------------------------------------- the whole stack

	/** One object of the stack with what its script defines */
	static final class Item {
		final OObject object;
		final ArrayList<Handler> handlers;
		final String[] lines;
		Item(OObject object, String[] lines){
			this.object = object;
			this.lines = lines;
			this.handlers = handlers(lines);
		}
		boolean hasScript(){
			for(String l : lines) if(!l.isBlank()) return true;
			return false;
		}
	}

	/** A heading of the object list (the stack, a background, a card) and the objects under it */
	static final class Group {
		final OObject owner;
		final ArrayList<Item> items = new ArrayList<Item>();
		Group(OObject owner){ this.owner = owner; }
	}

	/** One site of a handler name: the object defining it */
	static final class Site {
		final Item item;
		final Handler handler;
		Site(Item item, Handler handler){ this.item = item; this.handler = handler; }
	}

	/** The stack's scripts read once: groups for the object view, every handler name for the handler view */
	static final class Snapshot {
		final OStack stack;
		final ArrayList<Group> groups = new ArrayList<Group>();
		final Map<OObject,Item> items = new LinkedHashMap<OObject,Item>();
		/** lower-case handler name → its sites in stack order */
		final TreeMap<String,ArrayList<Site>> handlerSites = new TreeMap<String,ArrayList<Site>>();
		/** for each background, the number of cards on it */
		final Map<OBackground,Integer> cardsOnBackground = new LinkedHashMap<OBackground,Integer>();
		Snapshot(OStack stack){ this.stack = stack; }
		Item item(OObject obj){ return items.get(obj); }

		/** Reads obj's script again (its unsaved text where it is open); false when obj is not in the snapshot or its
		 *  text did not change */
		boolean update(OObject obj){
			Item old = items.get(obj);
			if(old==null) return false;
			Item now = new Item(obj, ScriptEditor.scriptLinesOf(obj));
			if(java.util.Arrays.equals(old.lines, now.lines)) return false;
			items.put(obj, now);
			for(Group g : groups){
				int i = g.items.indexOf(old);
				if(i>=0){ g.items.set(i, now); break; }
			}
			handlerSites.clear();
			for(Item item : items.values()) addSites(item);
			return true;
		}

		void addSites(Item item){
			for(Handler h : item.handlers){
				handlerSites.computeIfAbsent(h.name.toLowerCase(Locale.ROOT), k -> new ArrayList<Site>()).add(new Site(item, h));
			}
		}
	}

	/**
	 * Every object of the stack in order: the stack, each background with its parts and panels, each card with its
	 * parts and panels (Find in Stack's order). A script open in the editor is read with its unsaved changes.
	 */
	static Snapshot snapshot(OStack stack){
		Snapshot snap = new Snapshot(stack);
		if(stack==null) return snap;
		Group current = null;
		for(OObject obj : ScriptEditor.scriptedObjects(stack)){
			if(obj instanceof OStack || obj instanceof OCardBase){
				current = new Group(obj);
				snap.groups.add(current);
			}
			if(current==null) continue;
			Item item = new Item(obj, ScriptEditor.scriptLinesOf(obj));
			current.items.add(item);
			snap.items.put(obj, item);
			snap.addSites(item);
			if(obj instanceof OCard){
				OBackground bg = ((OCard)obj).getBg();
				if(bg!=null) snap.cardsOnBackground.merge(bg, 1, Integer::sum);
			}
		}
		return snap;
	}

	//---------------------------------------------------------------- the message path

	static final int DEFINED_PASS = 1, DEFINED_MAYBE_PASS = 2, DEFINED_ENDS = 3, NOT_DEFINED = 4, NOT_REACHED = 5,
			BUILT_IN = 6, RAN_PASSED = 7, RAN_ENDED = 8, RAN_ERROR = 9, WENT_THROUGH = 10;

	/** One stop of the message path */
	static final class Step {
		/** null: HyperCard itself, at the end of the path */
		final OObject object;
		/** why the message comes here when that is not plain ownership: the card a background part goes through, a stack in use */
		final String role;
		/** for a behavior's stop, the object that has the behavior (me while its handler runs); otherwise null */
		OObject self;
		Handler handler;
		int state;
		/** 2 surely reached, 1 reached if a handler before passes, 0 not reached */
		int reached;
		Step(OObject object, String role){ this.object = object; this.role = role; }
	}

	/**
	 * The static path from start as TTalk.ReceiveMessage goes along it: a part in a panel → the panel; a background part
	 * (or panel) → the card shown on that background → the background; a card → its background → the stack → the stacks
	 * in use (when start's stack is the one open) → HyperCard. Handlers are read from the scripts (unsaved text included):
	 * a pass at a handler's top level goes on, one inside if/repeat may, anything else ends the message there.
	 */
	static ArrayList<Step> predict(OObject start, String message, boolean function){
		ArrayList<Step> steps = pathSteps(start);
		int reached = 2;
		for(Step s : steps){
			s.reached = reached;
			if(s.object==null){
				s.state = reached>0 ? BUILT_IN : NOT_REACHED;
				continue;
			}
			s.handler = find(handlers(ScriptEditor.scriptLinesOf(s.object)), message, function);
			if(reached==0){ s.state = NOT_REACHED; continue; }
			if(s.handler==null){ s.state = NOT_DEFINED; continue; }
			if(s.handler.pass==PASS_ALWAYS) s.state = DEFINED_PASS;
			else if(s.handler.pass==PASS_MAYBE){ s.state = DEFINED_MAYBE_PASS; reached = 1; }
			else { s.state = DEFINED_ENDS; reached = 0; }
		}
		return steps;
	}

	/** The stops of the static path from start, without their handlers; the last one is HyperCard (object null) */
	static ArrayList<Step> pathSteps(OObject start){
		ArrayList<Step> steps = new ArrayList<Step>();
		if(start==null) return steps;
		OObject o = start;
		String role = null;
		OStack stack = null;
		for(int guard=0; o!=null && guard<24; guard++){
			steps.add(new Step(o, role));
			//its shared behavior comes right after the object's own script (TTalk.ReceiveMessage)
			OBehavior behavior = OBehavior.of(o);
			if(behavior!=null){
				Step b = new Step(behavior, International.t("behavior of {0}", o.getShortName()));
				b.self = o;
				steps.add(b);
			}
			if(o instanceof OStack){ stack = (OStack)o; break; }
			role = null;
			OObject next;
			OPanel panel = panelOf(o);
			if(panel!=null) next = panel;
			else if(o instanceof OCard){
				OBackground bg = ((OCard)o).getBg();
				next = bg!=null ? bg : ((OCard)o).stack;
			}
			else if(o instanceof OBackground) next = ((OBackground)o).stack;
			else if(o.parent instanceof OBackground){
				OBackground bg = (OBackground)o.parent;
				OCard cd = cardShowing(bg);
				next = cd!=null ? cd : bg;
				if(cd!=null) role = International.t("the card on show");
			}
			else next = o.parent;
			o = next;
		}
		OStack open = PCARD.pc==null ? null : PCARD.pc.stack;
		if(stack!=null && stack==open && stack.usingStacks!=null){
			for(OStack used : new ArrayList<OStack>(stack.usingStacks)){
				if(used==null || used==stack || used.scriptList==null) continue;
				steps.add(new Step(used, used==HZ.home ? null : International.t("stack in use")));
			}
		}
		steps.add(new Step(null, null));
		return steps;
	}

	/** The card a background part's message goes through: the one on show, else the current card, else the first on it */
	static OCard cardShowing(OBackground bg){
		if(bg.viewCard!=null && bg.viewCard.getBg()==bg) return bg.viewCard;
		OStack st = bg.stack;
		if(st!=null && st.curCard!=null && st.curCard.getBg()==bg) return st.curCard;
		if(st!=null){
			for(OCard cd : new ArrayList<OCard>(st.cdCacheList)) if(cd.getBg()==bg) return cd;
		}
		return null;
	}

	/** The message as the first handler that took it spells it (a sent message may come in lower case) */
	static String spelling(MessagePathTrace.Event event){
		for(MessagePathTrace.Visit v : event.visits){
			Handler h = find(handlers(ScriptEditor.scriptLinesOf(v.object)), event.message, event.function);
			if(h!=null) return h.name;
		}
		return event.message;
	}

	/**
	 * A run's path: the predicted stops from the event's target, with the handlers that ran marked (passed, ended, error)
	 * as recorded. Filled in from that: stops before the last one that ran were gone through; when the last one passed,
	 * the stops after it without a handler were gone through too and HyperCard got the message. From a stop whose
	 * handler has no record on, nothing is assumed (not reached). A handler that ran off the static path (the dynamic
	 * path, a stack in use reached otherwise) is put in after the stop before it.
	 */
	static ArrayList<Step> fromRun(MessagePathTrace.Event event){
		ArrayList<Step> steps = predict(event.target, event.message, event.function);
		int last = -1;
		for(MessagePathTrace.Visit v : event.visits){
			int at = -1;
			for(int i=Math.max(0, last); i<steps.size(); i++) if(steps.get(i).object==v.object && (v.self==null || steps.get(i).self==v.self)){ at = i; break; }
			if(at<0){
				at = Math.min(last+1, steps.size()-1);
				Step added = new Step(v.object, v.self!=null ? International.t("behavior of {0}", v.self.getShortName()) : International.t("dynamic path"));
				added.self = v.self;
				steps.add(at, added);
			}
			Step s = steps.get(at);
			s.handler = find(handlers(ScriptEditor.scriptLinesOf(v.object)), event.message, event.function);
			s.state = v.ret==1 ? RAN_PASSED : v.ret<0 ? RAN_ERROR : RAN_ENDED;
			last = at;
		}
		//what was recorded: the handlers that ran. Filled in: the stops between them, and after the last one when it
		//passed, the stops without a handler up to HyperCard (a stop with one would have been recorded as it ran)
		boolean goesOn = !event.visits.isEmpty() && event.visits.get(event.visits.size()-1).ret==1;
		for(int i=0; i<steps.size(); i++){
			Step s = steps.get(i);
			if(s.state>=RAN_PASSED && s.state<=RAN_ERROR){ s.reached = 2; continue; }
			if(i<last){ s.state = WENT_THROUGH; s.reached = 2; continue; }
			if(goesOn && s.object==null){ s.state = BUILT_IN; s.reached = 2; continue; }
			if(goesOn && i>last && s.handler==null){ s.state = WENT_THROUGH; s.reached = 2; continue; }
			goesOn = false;
			s.state = NOT_REACHED;
			s.reached = 0;
		}
		return steps;
	}

	/** The second line of a path stop */
	static String stateText(Step s){
		String text;
		switch(s.state){
		case DEFINED_PASS: text = International.t("Handler · passes it on"); break;
		case DEFINED_MAYBE_PASS: text = International.t("Handler · may pass it on"); break;
		case DEFINED_ENDS: text = International.t("Handler · ends here"); break;
		case NOT_DEFINED: text = International.t("No handler · goes on"); break;
		case BUILT_IN: text = International.t("HyperZebra's own handling"); break;
		case RAN_PASSED: text = International.t("Ran · passed it on"); break;
		case RAN_ENDED: text = International.t("Ran · ended here"); break;
		case RAN_ERROR: text = International.t("Ran · stopped by an error"); break;
		case WENT_THROUGH: text = International.t("Went through"); break;
		default: return International.t("Not reached");
		}
		if(s.reached==1 && s.state!=NOT_REACHED) text = International.t("If passed: {0}", text);
		return text;
	}

	/** The message an object's script most likely answers when no handler is chosen */
	static String defaultMessage(OObject obj){
		if(obj instanceof OStack) return "openStack";
		if(obj instanceof OBackground) return "openBackground";
		if(obj instanceof OCard) return "openCard";
		return "mouseUp";
	}

	/** The handler name a word resolves to (Jump to Definition): its sites, those on obj's own path first */
	static ArrayList<Site> definitions(Snapshot snap, OObject from, String name){
		ArrayList<Site> sites = new ArrayList<Site>();
		if(snap==null || name==null) return sites;
		ArrayList<Site> all = snap.handlerSites.get(name.toLowerCase(Locale.ROOT));
		if(all==null) return sites;
		ArrayList<OObject> path = new ArrayList<OObject>();
		for(Step s : pathSteps(from)) if(s.object!=null) path.add(s.object);
		for(OObject o : path) for(Site site : all) if(site.item.object==o && !sites.contains(site)) sites.add(site);
		for(Site site : all) if(!sites.contains(site)) sites.add(site);
		return sites;
	}

	/** Whether obj is on the static path from {@code from} (the handler view marks sites a message from there can reach) */
	static boolean onPathFrom(OObject from, OObject obj){
		if(from==null || obj==null) return false;
		for(Step s : pathSteps(from)) if(s.object==obj) return true;
		return false;
	}
}
