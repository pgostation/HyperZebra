import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A panel template: a panel of the stack saved under a name (Panel Info > Save as Template…), to be put on cards and
 * backgrounds of the same stack again (Objects > Panel Templates…, insert panel template "T" into this card [as "P"]).
 * <p>
 * A template is a snapshot taken when it was saved: the panel (name, visible, effects, contents, data, custom properties,
 * script, behavior) and its buttons, fields and shapes in their order and places, with the members' contents, scripts,
 * custom properties and behaviors. Behaviors and the stack's resources are kept as references (ids). Changing the panel
 * afterwards, or deleting it, leaves the template as it was; each inserted panel and its members get new ids and are then
 * ordinary objects of their own, only a shared behavior is the same definition for all.
 * <p>
 * Templates are immutable (renaming makes a new one with the same id) and kept in {@code OStack.panelTemplates}, a list that is
 * replaced, never changed in place. They are written last in the stack element, only when the stack has some, as
 * {@code <panelTemplates next><panelTemplate id name>snapshot</panelTemplate></panelTemplates>}, the snapshot as escaped text:
 * a reader that does not know templates finds no element it would take for one of its own (a script, a part).
 */
final class OPanelTemplate {
	final int id;
	final String name;
	/** The snapshot: {@code <template><panel/><member>…</member>…</template>} with control characters encoded (XmlText) */
	final String xml;
	/** (from the snapshot) the panel's name and how many members it has */
	final String panelName;
	final int memberCount;

	OPanelTemplate(int id, String name, String xml){
		this.id = id;
		this.name = name;
		this.xml = xml;
		String pn = "";
		int members = 0;
		try{
			XmlIn r = reader(xml);
			while(r.hasNext()){
				if(r.next()!=XmlIn.START_ELEMENT) continue;
				String elm = r.getLocalName();
				if(elm.equals("panel") && pn.isEmpty()){ String n = r.getAttributeValue(null, "name"); pn = n==null ? "" : n; }
				else if(elm.equals("member")) members++;
			}
		}catch(Exception e){ /* a damaged snapshot: insert reports it */ }
		this.panelName = pn;
		this.memberCount = members;
	}

	@Override public String toString(){ return name; }

	//---------------------------------------------------------------- the stack's list

	static OPanelTemplate byId(OStack stack, int id){
		if(stack==null) return null;
		for(OPanelTemplate t : stack.panelTemplates) if(t.id==id) return t;
		return null;
	}

	static OPanelTemplate named(OStack stack, String name){
		if(stack==null || name==null) return null;
		String n = name.trim();
		for(OPanelTemplate t : stack.panelTemplates) if(t.name.equalsIgnoreCase(n)) return t;
		return null;
	}

	static String checkName(OStack stack, String name, OPanelTemplate except) throws xTalkException {
		String n = name==null ? "" : name.trim();
		if(n.isEmpty()) throw new xTalkException("A panel template needs a name");
		if(n.indexOf('\n')>=0 || n.indexOf('\r')>=0 || n.indexOf('"')>=0) throw new xTalkException("Panel template names cannot contain quotes or returns");
		OPanelTemplate same = named(stack, n);
		if(same!=null && same!=except) throw new xTalkException("There is already a panel template named {0}", n);
		return n;
	}

	/** A name not taken yet: base, else "base 2", "base 3"… */
	static String uniqueName(OStack stack, String base){
		String b = base==null || base.trim().isEmpty() ? "Panel" : base.trim();
		if(named(stack, b)==null) return b;
		for(int i=2; ; i++) if(named(stack, b+" "+i)==null) return b+" "+i;
	}

	private static void replace(OStack stack, OPanelTemplate old, OPanelTemplate next){
		ArrayList<OPanelTemplate> list = new ArrayList<OPanelTemplate>(stack.panelTemplates);
		int at = old==null ? -1 : list.indexOf(old);
		if(next==null){ if(at>=0) list.remove(at); }
		else if(at>=0) list.set(at, next);
		else list.add(next);
		stack.panelTemplates = list;
		stack.changed = true;
	}

	static OPanelTemplate rename(OStack stack, OPanelTemplate t, String name) throws xTalkException {
		String n = checkName(stack, name, t);
		if(n.equals(t.name)) return t;
		OPanelTemplate next = new OPanelTemplate(t.id, n, t.xml);
		replace(stack, t, next);
		return next;
	}

	static void delete(OStack stack, OPanelTemplate t){
		if(stack.panelTemplates.contains(t)) replace(stack, t, null);
	}

	/** What saving a panel as a template made, and what the author should look at (one line each) */
	static final class Registration {
		final OPanelTemplate template;
		final List<String> notes;
		Registration(OPanelTemplate template, List<String> notes){ this.template = template; this.notes = notes; }
	}

	/** Saves the panel as a new template of its stack. The panel's script gets a member's id or unscoped name written as
	 *  {@code button "Name" of me} in the snapshot where that names one member only; the rest is reported (notes). */
	static Registration register(OPanel panel, String name) throws xTalkException {
		OStack stack = OBehavior.stackOf(panel);
		if(stack==null) throw new xTalkException("The panel is not in a stack");
		String n = checkName(stack, name, null);
		List<String> notes = new ArrayList<String>();
		String panelScript = checkScripts(panel, notes);
		String xml;
		try{ xml = snapshot(panel, panelScript); }
		catch(Exception e){ throw new xTalkException("Cannot save the panel as a template: {0}", String.valueOf(e.getMessage())); }
		int id = 1;
		for(OPanelTemplate t : stack.panelTemplates) id = Math.max(id, t.id+1);
		id = Math.max(id, stack.lastPanelTemplateId+1);
		stack.lastPanelTemplateId = id;
		OPanelTemplate t = new OPanelTemplate(id, n, xml);
		replace(stack, null, t);
		return new Registration(t, notes);
	}

	//---------------------------------------------------------------- the snapshot

	/** The panel and its members as a snapshot; {@code panelScript} (null: the panel's own) is the script the panel gets there */
	static String snapshot(OPanel panel, String panelScript) throws Exception {
		StringWriter text = new StringWriter();
		XmlOut w = Platform.get().xmlOut(text);
		w.writeStartElement("template");
		OCardBase owner = panel.owner;
		if(panelScript==null) panel.writeXML(w);
		else{
			//a copy of the panel with that script (the panel itself, whose script may be running, is not touched)
			StringWriter own = new StringWriter();
			XmlOut ow = Platform.get().xmlOut(own);
			panel.writeXML(ow);
			ow.close();
			XmlIn r = reader(XmlText.encodeControlChars(own.toString()));
			while(r.hasNext() && r.next()!=XmlIn.START_ELEMENT){}
			OPanel copy = OPanel.readXML(r, owner);
			copy.scriptList = lines(panelScript);
			copy.writeXML(w);
		}
		owner.normalizeLayers();
		List<OObject> members = panel.members();
		for(OObject part : members){
			w.writeStartElement("member");
			if(part instanceof OShape){
				//the shape's place among the panel's own buttons and fields (how many of them are beneath it)
				int below = 0;
				for(int i=0; i<owner.partsList.size() && i<((OShape)part).layer; i++) if(owner.partsList.get(i).panelId==panel.id) below++;
				w.writeAttribute("layer", Integer.toString(below));
				((OShape)part).writeXML(w);
			}
			else{
				w.writeStartElement("content");
				w.writeCharacters(part.getText()==null ? "" : part.getText());
				w.writeEndElement();
				if(part instanceof OButton) ((OButton)part).writeXML(w);
				else ((OField)part).writeXML(w);
			}
			w.writeEndElement();
		}
		w.writeEndElement();
		w.close();
		return XmlText.encodeControlChars(text.toString());
	}

	private static ArrayList<String> lines(String script){
		ArrayList<String> out = new ArrayList<String>();
		if(!script.isEmpty()) for(String line : script.split("\n", -1)) out.add(line);
		return out;
	}

	private static XmlIn reader(String xml) throws XmlException {
		return XmlText.decodingReader(Platform.get().xmlIn(new StringReader(xml)));
	}

	/** How insert treats the snapshot: a template (the references checked first; the name given or the template's, made unique)
	 *  or copy panel (OpenXTalk copy: the name as it is, behaviors kept within the stack only) */
	enum Mode { TEMPLATE, COPY }

	/** Puts this template on {@code dest} (a card or background of the template's stack) as a new panel; the panel and its members
	 *  get new ids. {@code name} null or empty: the template's panel name, with a number if the card or background has it already;
	 *  a name given that is taken there is an error. Nothing is added when anything fails. */
	OPanel insertInto(OCardBase dest, String name) throws xTalkException {
		if(dest==null) throw new xTalkException("A panel template is inserted into a card or a background");
		OStack stack = dest.stack;
		if(byId(stack, id)!=this) throw new xTalkException("Panel template {0} is not in the stack of {1}", this.name, dest.getShortName());
		String panelNameHere;
		if(name!=null && !name.trim().isEmpty()){
			panelNameHere = name.trim();
			if(panelNameHere.indexOf('\n')>=0 || panelNameHere.indexOf('\r')>=0) throw new xTalkException("Panel names cannot contain returns");
			if(dest.panelNamed(panelNameHere)!=null) throw new xTalkException("There is already a panel named {0} on {1}", panelNameHere, dest.getShortName());
		}
		else{
			String base = panelName.isEmpty() ? this.name : panelName;
			panelNameHere = base;
			for(int i=2; dest.panelNamed(panelNameHere)!=null; i++) panelNameHere = base+" "+i;
		}
		return insert(xml, dest, panelNameHere, Mode.TEMPLATE, this.name, true);
	}

	/** The snapshot's objects read for {@code dest}, not yet on it */
	private static final class Parsed {
		OPanel panel;
		final List<OObject> members = new ArrayList<OObject>();
		final List<Integer> shapeLayers = new ArrayList<Integer>();
	}

	private static Parsed parse(String xml, OCardBase dest) throws Exception {
		Parsed out = new Parsed();
		XmlIn r = reader(xml);
		String content = null;
		int layer = 0;
		while(r.hasNext()){
			int event = r.next();
			if(event!=XmlIn.START_ELEMENT) continue;
			String elm = r.getLocalName();
			if(elm.equals("panel") && out.panel==null) out.panel = OPanel.readXML(r, dest);
			else if(elm.equals("member")){
				content = null;
				try{ layer = Integer.parseInt(r.getAttributeValue(null, "layer")); }catch(NumberFormatException | NullPointerException e){ layer = 0; }
			}
			else if(elm.equals("content")) content = r.getElementText();
			else if(elm.equals("shape")){
				OShape shape = OShape.readXML(r, dest);
				out.members.add(shape);
				out.shapeLayers.add(layer);
			}
			else if(elm.equals("part")){
				OObject copy = null;
				while(r.hasNext()){
					int e = r.next();
					if(e==XmlIn.END_ELEMENT && r.getLocalName().equals("part")) break;
					if(e!=XmlIn.START_ELEMENT) continue;
					String pe = r.getLocalName();
					if(pe.equals("id")) r.getElementText();
					else if(pe.equals("type")){
						String type = r.getElementText().trim();
						if(type.equals("button")){ OButton b = new OButton(dest, 0); b.readXML(r); copy = b; }
						else{ OField f = new OField(dest, 0); f.readXML(r); copy = f; }
						break;
					}
				}
				if(copy==null) throw new XmlException("a member without its type");
				if(content!=null) copy.setTextInternal(content);
				out.members.add(copy);
			}
		}
		if(out.panel==null) throw new XmlException("no panel");
		return out;
	}

	/** Inserts a snapshot into dest as a new panel named {@code panelName}; nothing is left on dest when it fails */
	static OPanel insert(String xml, OCardBase dest, String panelName, Mode mode, String templateName, boolean sameStack) throws xTalkException {
		Parsed p;
		try{ p = parse(xml, dest); }
		catch(Exception e){ throw new xTalkException("Panel template {0} cannot be read: {1}", templateName, String.valueOf(e.getMessage())); }
		OStack stack = dest.stack;
		if(mode==Mode.TEMPLATE){
			List<String> problems = missingReferences(p, stack);
			if(!problems.isEmpty()) throw new xTalkException("Panel template {0} cannot be inserted: {1}", templateName, String.join("; ", problems));
		}
		OPanel panel = p.panel;
		panel.name = panelName;
		if(!sameStack) panel.behaviorId = 0;
		dest.normalizeLayers();
		int baseLayer = dest.partsList.size(); //the copy's shapes go above the parts there were, among the copy's own buttons and fields
		List<OObject> added = new ArrayList<OObject>();
		boolean done = false;
		try{
			dest.adoptPanel(panel);
			int shapeId = 1;
			for(OShape other : dest.shapeList) shapeId = Math.max(shapeId, other.id+1);
			for(OObject part : dest.partsList) shapeId = Math.max(shapeId, part.id+1);
			int shapeIndex = 0;
			for(OObject m : p.members){
				m.panelId = panel.id;
				if(!sameStack) m.behaviorId = 0; //another stack's definitions (copy panel)
				if(m instanceof OShape){
					OShape shape = (OShape)m;
					for(OObject part : dest.partsList) shapeId = Math.max(shapeId, part.id+1);
					shape.id = shapeId++;
					shape.layer = baseLayer+p.shapeLayers.get(shapeIndex++);
					dest.shapeList.add(shape);
				}
				else{
					m.id = dest.newPartId();
					dest.partsList.add(m);
					if(m instanceof OButton) dest.btnList.add((OButton)m); else dest.fldList.add((OField)m);
				}
				added.add(m);
			}
			//the layers given are counted in the part order with the copy's parts in it
			dest.layeredParts = new ArrayList<OObject>(dest.partsList);
			done = true;
		}
		finally{
			if(!done){
				dest.panelList.remove(panel);
				for(OObject m : added){
					dest.partsList.remove(m); dest.btnList.remove(m); dest.fldList.remove(m); dest.shapeList.remove(m);
				}
			}
		}
		dest.changed = true;
		HZ.scriptEpoch++;
		return panel;
	}

	/** What the snapshot needs that the stack does not have: behaviors, button icons */
	private static List<String> missingReferences(Parsed p, OStack stack){
		List<String> out = new ArrayList<String>();
		if(p.panel.behaviorId!=0 && OBehavior.byId(stack, p.panel.behaviorId)==null)
			out.add(International.t("the panel's behavior (id {0}) is not in the stack", p.panel.behaviorId));
		for(OObject m : p.members){
			String who = m.typeName()+" \""+m.name+"\"";
			if(m.behaviorId!=0 && OBehavior.byId(stack, m.behaviorId)==null)
				out.add(International.t("the behavior of {0} (id {1}) is not in the stack", who, m.behaviorId));
			if(m instanceof OButton){
				OButton b = (OButton)m;
				if(b.iconURI==null && (b.icon>0 || b.icon<-1) && !b.iconExists(b.icon))
					out.add(International.t("icon {0} of {1} is not in the stack", b.icon, who));
			}
		}
		return out;
	}

	//---------------------------------------------------------------- script references

	private static final Pattern BY_ID = Pattern.compile("(?i)\\b(?:(?:card|cd|background|bkgnd|bg)\\s+)?(button|btn|field|fld|part|shape)\\s+id\\s+(\\d+)\\b");
	private static final Pattern BY_NAME = Pattern.compile("(?i)\\b(?:(?:card|cd|background|bkgnd|bg)\\s+)?(button|btn|field|fld|shape)\\s+\"([^\"]*)\"(?!\\s*(?:of|in)\\b)");
	private static final Pattern PANEL_NAME = Pattern.compile("(?i)\\bpanel\\s+\"([^\"]*)\"");

	/** Looks through the panel's and members' scripts for references a copy elsewhere would get wrong: members by id or by an
	 *  unscoped name, parts outside the panel, the panel itself by name. Returns the panel script for the snapshot (member
	 *  references that name one member only written as {@code kind "Name" of me}), adding a note for each place. */
	static String checkScripts(OPanel panel, List<String> notes){
		List<OObject> members = panel.members();
		StringBuilder script = new StringBuilder();
		List<String> own = panel.scriptList;
		for(int i=0; i<own.size(); i++){
			if(i>0) script.append('\n');
			script.append(checkLine(panel, members, panel, own.get(i), i+1, notes));
		}
		for(OObject m : members){
			List<String> lines = m.scriptList;
			if(lines!=null) for(int i=0; i<lines.size(); i++) checkLine(panel, members, m, lines.get(i), i+1, notes);
		}
		return script.toString();
	}

	private static String where(OObject obj, int line){
		return obj instanceof OPanel ? International.t("Panel script, line {0}", line)
			: International.t("{0}, line {1}", obj.typeName()+" \""+obj.name+"\"", line);
	}

	private static boolean kindMatches(String word, OObject m){
		String k = word.toLowerCase(java.util.Locale.ROOT);
		if(k.equals("button") || k.equals("btn")) return m instanceof OButton;
		if(k.equals("field") || k.equals("fld")) return m instanceof OField;
		if(k.equals("shape")) return m instanceof OShape;
		return !(m instanceof OShape); //part
	}

	private static String kindWord(OObject m){ return m instanceof OButton ? "button" : m instanceof OField ? "field" : "shape"; }

	/** The members of that kind with that name (ignoring case) */
	private static List<OObject> namedMembers(List<OObject> members, String kind, String name){
		List<OObject> out = new ArrayList<OObject>();
		for(OObject m : members) if(kindMatches(kind, m) && m.name!=null && m.name.equalsIgnoreCase(name)) out.add(m);
		return out;
	}

	/** Whether the text before {@code at} leaves it outside a quoted string */
	private static boolean outsideQuotes(String line, int at){
		int quotes = 0;
		for(int i=0; i<at; i++) if(line.charAt(i)=='"') quotes++;
		return quotes%2==0;
	}

	/** The line without its comment (-- outside quotes) */
	private static int codeEnd(String line){
		boolean quoted = false;
		for(int i=0; i+1<line.length(); i++){
			char c = line.charAt(i);
			if(c=='"') quoted = !quoted;
			else if(!quoted && c=='-' && line.charAt(i+1)=='-') return i;
		}
		return line.length();
	}

	private static String checkLine(OPanel panel, List<OObject> members, OObject owner, String line, int number, List<String> notes){
		boolean panelScript = owner==panel;
		int end = codeEnd(line);
		String code = line.substring(0, end);
		String rest = line.substring(end);
		String whereText = where(owner, number);

		StringBuilder out = new StringBuilder();
		Matcher id = BY_ID.matcher(code);
		int last = 0;
		while(id.find()){
			if(!outsideQuotes(code, id.start())) continue;
			String kind = id.group(1);
			int n;
			try{ n = Integer.parseInt(id.group(2)); }catch(NumberFormatException e){ continue; }
			OObject member = null;
			for(OObject m : members) if(m.id==n && kindMatches(kind, m)){ member = m; break; }
			if(member==null){
				notes.add(whereText+": "+International.t("{0} is outside the panel", id.group().trim()));
				continue;
			}
			boolean unique = !(member instanceof OShape) && member.name!=null && !member.name.isEmpty() && member.name.indexOf('"')<0
				&& namedMembers(members, kindWord(member), member.name).size()==1;
			if(panelScript && unique){
				String written = kindWord(member)+" \""+member.name+"\" of me";
				out.append(code, last, id.start()).append(written);
				last = id.end();
				notes.add(whereText+": "+International.t("{0} written as {1}", id.group().trim(), written));
			}
			else notes.add(whereText+": "+International.t("{0} is a member by id: copies give it a new id", id.group().trim()));
		}
		out.append(code.substring(last));
		code = out.toString();

		out = new StringBuilder();
		last = 0;
		Matcher byName = BY_NAME.matcher(code);
		while(byName.find()){
			if(!outsideQuotes(code, byName.start())) continue;
			String kind = byName.group(1);
			String name = byName.group(2);
			List<OObject> same = namedMembers(members, kind, name);
			if(same.isEmpty()){
				notes.add(whereText+": "+International.t("{0} is outside the panel", byName.group().trim()));
				continue;
			}
			if(panelScript && same.size()==1 && !(same.get(0) instanceof OShape)){
				String written = kindWord(same.get(0))+" \""+same.get(0).name+"\" of me";
				out.append(code, last, byName.start()).append(written);
				last = byName.end();
				notes.add(whereText+": "+International.t("{0} written as {1}", byName.group().trim(), written));
			}
			else if(panelScript && same.size()>1) notes.add(whereText+": "+International.t("{0} names more than one member", byName.group().trim()));
			else if(panelScript) notes.add(whereText+": "+International.t("{0} finds the first shape of that name on the card", byName.group().trim()));
			else notes.add(whereText+": "+International.t("{0} finds the first part of that name on the card; let the panel's script handle it with {1} of me",
				byName.group().trim(), kindWord(same.get(0))+" \""+same.get(0).name+"\""));
		}
		out.append(code.substring(last));
		code = out.toString();

		Matcher pn = PANEL_NAME.matcher(code);
		while(pn.find()){
			if(!outsideQuotes(code, pn.start())) continue;
			if(pn.group(1).equalsIgnoreCase(panel.name))
				notes.add(whereText+": "+International.t("{0} reaches the panel by its name; an inserted copy has a name of its own (use me in the panel's script, or let the message go on to the panel)", pn.group().trim()));
			else notes.add(whereText+": "+International.t("{0} is outside the panel", pn.group().trim()));
		}
		return code+rest;
	}

	//---------------------------------------------------------------- XML

	static void writeAll(XmlOut w, OStack stack) throws XmlException {
		List<OPanelTemplate> list = stack.panelTemplates;
		if(list.isEmpty()) return;
		w.writeStartElement("panelTemplates");
		w.writeAttribute("next", Integer.toString(stack.lastPanelTemplateId));
		for(OPanelTemplate t : list){
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("panelTemplate");
			w.writeAttribute("id", Integer.toString(t.id));
			w.writeAttribute("name", t.name);
			w.writeCharacters(t.xml);
			w.writeEndElement();
		}
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
		w.writeCharacters("\n\t\t");
	}

	/** Reads the panelTemplates element (the reader is on its start tag) up to its end tag */
	static void readAll(XmlIn r, OStack stack) throws XmlException {
		ArrayList<OPanelTemplate> list = new ArrayList<OPanelTemplate>();
		try{ stack.lastPanelTemplateId = Integer.parseInt(r.getAttributeValue(null, "next")); }catch(NumberFormatException | NullPointerException e){ /* from the ids */ }
		while(r.hasNext()){
			int event = r.next();
			if(event==XmlIn.START_ELEMENT && r.getLocalName().equals("panelTemplate")){
				int id;
				try{ id = Integer.parseInt(r.getAttributeValue(null, "id")); }catch(NumberFormatException | NullPointerException e){ id = 0; }
				String name = r.getAttributeValue(null, "name");
				String xml = r.getElementText(); //(the reader decodes control characters: the snapshot keeps them encoded)
				if(id<=0 || name==null || name.trim().isEmpty() || xml==null || xml.isEmpty()) continue;
				boolean taken = false;
				for(OPanelTemplate t : list) if(t.id==id || t.name.equalsIgnoreCase(name.trim())) taken = true;
				if(taken) continue;
				list.add(new OPanelTemplate(id, name.trim(), XmlText.encodeControlChars(xml)));
				stack.lastPanelTemplateId = Math.max(stack.lastPanelTemplateId, id);
			}
			else if(event==XmlIn.END_ELEMENT && r.getLocalName().equals("panelTemplates")) break;
		}
		stack.panelTemplates = list;
	}
}
