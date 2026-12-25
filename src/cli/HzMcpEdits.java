import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.geom.RoundRectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * hz mcp's authoring tools beyond making and deleting (HzMcpAuthoring): copy_part, copy_card, move_card, set_layer,
 * set_timeline (get_timeline reads), set_behavior and paint. Each change is an {@link HzMcpAuthoring.Op} as there: done on the
 * working copy at once and done again the same way, with the same ids, on the stack as its file has it when saved. A copy
 * reads its source again then (what a run changed in it is not copied into the file), but keeps the scripts the source had
 * when it was copied: the scripts edited since the file was written are put in after the changes are done again.
 */
final class HzMcpEdits {
	private HzMcpEdits() {}

	// ------------------------------------------------------------------------------------------------ copy_part

	/** A button, field or shape (sourceKey) copied onto toKey with the id given; textCard: a background field's text on that
	 *  card is the copy's (0: the field's own); rect or an offset; script: the source's when it was copied */
	record CopyPart(String sourceKey, String kind, int textCard, String toKey, int id, String name, List<Integer> rect, int dx, int dy, String script) implements HzMcpAuthoring.Op {
		public String what() { return "copy " + sourceKey + " to " + toKey + ":" + kind + ":" + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			OObject src = HzMcp.byKey(st, sourceKey);
			if (!(src instanceof OButton || src instanceof OField || src instanceof OShape)) throw new HzMcp.ToolError(sourceKey + " is not in the stack");
			if (!(HzMcp.byKey(st, toKey) instanceof OCardBase to)) throw new HzMcp.ToolError(toKey + " is not in the stack");
			if (HzMcpAuthoring.partIdTaken(to, id)) throw new HzMcp.ToolError("the part id " + id + " is taken on " + toKey);
			OObject made;
			try {
				if (src instanceof OShape sh) {
					String xml = xmlOf(w -> { w.writeStartElement("hyperzebra-shape"); sh.writeXML(w); w.writeEndElement(); });
					XmlIn r = reader(xml);
					OShape copy = null;
					while (r.hasNext()) if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("shape")) { copy = OShape.readXML(r, to); break; }
					if (copy == null) throw new HzMcp.ToolError("could not copy " + sourceKey);
					copy.id = id;
					copy.panelId = 0;
					if (rect != null) { copy.left = rect.get(0); copy.top = rect.get(1); copy.width = rect.get(2) - rect.get(0); copy.height = rect.get(3) - rect.get(1); }
					else { copy.left += dx; copy.top += dy; }
					to.addShapeOnTop(copy);
					made = copy;
				} else {
					boolean button = src instanceof OButton;
					String xml = xmlOf(w -> { if (button) ((OButton) src).writeXML(w); else ((OField) src).writeXML(w); });
					String text = button ? ((OButton) src).getText() : ((OField) src).getText();
					if (!button && textCard != 0 && st.cardIdList.contains(textCard)) {
						OField f = ((OField) src).forCard(st.GetCardbyId(textCard));
						if (f != null) text = f.getText();
					}
					XmlIn r = reader(xml);
					if (button) {
						OButton b = new OButton(to, id);
						b.readXML(r);
						b.panelId = 0; b.id = id;
						b.setText(text);
						to.partsList.add(b); to.btnList.add(b);
						made = b;
					} else {
						OField f = new OField(to, id);
						f.readXML(r);
						f.panelId = 0; f.id = id;
						f.setText(text);
						to.partsList.add(f); to.fldList.add(f);
						made = f;
					}
					if (rect != null) setRect(made, rect.get(0), rect.get(1), rect.get(2), rect.get(3));
					else if (dx != 0 || dy != 0) {
						int[] r0 = rectOf(made);
						setRect(made, r0[0] + dx, r0[1] + dy, r0[2] + dx, r0[3] + dy);
					}
					to.nextPartId = Math.max(to.nextPartId, id + 1);
				}
			} catch (HzMcp.ToolError e) { throw e; }
			catch (Exception e) { throw new HzMcp.ToolError("could not copy " + sourceKey + ": " + e.getMessage()); }
			if (name != null) {
				if (made instanceof OButton b) b.setName(name);
				else if (made instanceof OField f) f.setName(name);
				else made.name = name;
			}
			if (script != null) made.setScript(script);
			to.changed = true;
			st.changed = true;
		}
	}

	private static int[] rectOf(OObject o) {
		if (o instanceof OButton b) return new int[] {b.left, b.top, b.left + b.width, b.top + b.height};
		OField f = (OField) o;
		return new int[] {f.left, f.top, f.left + f.width, f.top + f.height};
	}
	private static void setRect(OObject o, int l, int t, int r, int b) {
		if (o instanceof OButton x) x.setRect(l, t, r, b); else ((OField) o).setRect(l, t, r, b);
	}

	/** copy_part: a copy of a button, field or shape on its card or background, or on another; the copy's key */
	static Map<String, Object> copyPart(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OObject src = mcp.objectOf(HzMcp.need(a, "object"));
		if (!(src instanceof OButton || src instanceof OField || src instanceof OShape) || !(src.parent instanceof OCardBase from))
			throw new HzMcp.ToolError(HzMcp.need(a, "object") + " is not a button, field or shape (copy_card copies a card)");
		au.needInFile(src);
		String onRef = HzMcp.str(a, "to");
		OCardBase to = from;
		if (onRef != null && !onRef.isBlank()) {
			OObject o = mcp.objectOf(onRef);
			if (!(o instanceof OCardBase cb)) throw new HzMcp.ToolError(onRef + " is not a card or a background");
			to = cb;
		}
		au.needInFile(to);
		String kind = src instanceof OButton ? "button" : src instanceof OField ? "field" : "shape";
		String toKey = HzMcp.key(to);
		List<Integer> rect = null;
		if (a.get("rect") != null) { int[] r = HzMcpAuthoring.rect(a.get("rect"), st, 0, 0); rect = List.of(r[0], r[1], r[2], r[3]); }
		int[] off = {0, 0};
		if (a.get("offset") != null) {
			String[] xy = HzMcpAuthoring.value(a.get("offset")).split(",");
			try { off = new int[] {Integer.parseInt(xy[0].trim()), Integer.parseInt(xy[1].trim())}; }
			catch (RuntimeException e) { throw new HzMcp.ToolError("offset is [dx, dy] in card points"); }
		} else if (to == from && rect == null) off = new int[] {12, 12}; // (on its own card: beside it, as a pasted shape goes)
		String name = HzMcp.str(a, "name");
		int textCard = 0;
		if (src instanceof OField && from instanceof OBackground) {
			String c = HzMcp.str(a, "card");
			OCard cd = c == null || c.isBlank() ? st.curCard : mcp.cardOf(c);
			if (cd != null && cd.bgid == from.id) textCard = cd.id;
		}
		int id = au.freePartId(to, toKey); // (shapes share the ids of buttons and fields)
		CopyPart op = new CopyPart(HzMcp.key(src), kind, textCard, toKey, id, name, rect, off[0], off[1], HzMcp.scriptText(src));
		au.did(st, op);
		OObject made = HzMcp.byKey(st, toKey + ":" + kind + ":" + id);
		if (made instanceof OShape sh) UiHost.get().temporaryShapeView(sh, true);
		else UiHost.get().partAdded(made);
		Map<String, Object> m = mcp.partInfo(made, null);
		m.put("copiedFrom", HzMcp.key(src));
		return m;
	}

	// ------------------------------------------------------------------------------------------------ copy_card

	/** A card (sourceId) copied after afterId as id, on its background, its pictures under the new id's names; scripts: the
	 *  card's and its parts' scripts when it was copied, by the key after "card:<id>" ("" the card's, ":button:3" …) */
	record CopyCard(int sourceId, int id, int afterId, String name, Map<String, String> scripts) implements HzMcpAuthoring.Op {
		public String what() { return "copy card:" + sourceId + " as card:" + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (!st.cardIdList.contains(sourceId)) throw new HzMcp.ToolError("card:" + sourceId + " is not in the stack");
			if (!st.cardIdList.contains(afterId)) throw new HzMcp.ToolError("card:" + afterId + " (the card the copy goes after) is not in the stack");
			if (HzMcpAuthoring.cardOrBackgroundIdTaken(st, id)) throw new HzMcp.ToolError("the id " + id + " is taken");
			if (HzPaint.hasUnsaved(st)) HzPaint.flush(st);
			OCard src = st.GetCardbyId(sourceId);
			String xml;
			try { xml = xmlOf(src::writeXML); }
			catch (Exception e) { throw new HzMcp.ToolError("could not copy card:" + sourceId + ": " + e.getMessage()); }
			OCard cd = new OCard(st);
			try {
				XmlIn r = reader(xml);
				while (r.hasNext()) if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("card")) break;
				cd.readXML(r);
			} catch (Exception e) {
				st.cdCacheList.remove(cd);
				throw new HzMcp.ToolError("could not copy card:" + sourceId + ": " + e.getMessage());
			}
			cd.id = id;
			OBackground bg = src.getBg();
			cd.bgid = src.bgid;
			if (bg != null) { cd.bg = bg; cd.parent = bg; }
			// its pictures under the new id's names, as Paste Card puts them
			try {
				if (cd.bitmapName != null && !cd.bitmapName.isEmpty()) {
					String ext = cd.bitmapName.contains(".") ? cd.bitmapName.substring(cd.bitmapName.lastIndexOf('.')) : "";
					cd.bitmapName = copyFile(st, src.bitmapName, "BMAP_" + id + ext);
				}
				if (cd.layers != null) {
					int n = 1;
					for (PaintLayer l : cd.layers) if (l.fileName != null) l.fileName = copyFile(st, l.fileName, "BMAP_" + id + "_L" + (n++) + ".png");
				}
			} catch (IOException e) {
				st.cdCacheList.remove(cd);
				throw new HzMcp.ToolError("could not copy the pictures of card:" + sourceId + ": " + e.getMessage());
			}
			cd.pict = null;
			cd.timelines = Timeline.pasted(cd.timelines, cd.bgid, cd.bgid, true, true);
			cd.shows = Show.pasted(cd.shows, cd.bgid, cd.bgid, true, true);
			if (!cd.timelines.isEmpty() || !cd.shows.isEmpty()) Extensions.used(st, Extensions.TIMELINE);
			if (name != null) cd.name = name;
			cd.changed = true;
			st.AddNewCard(st.cardIdList.indexOf(afterId) + 1, id);
			for (Map.Entry<String, String> e : scripts.entrySet()) {
				OObject o = HzMcp.byKey(st, "card:" + id + e.getKey());
				if (o == null) continue;
				if (o instanceof OPanel p) p.setScript(e.getValue()); else o.setScript(e.getValue());
			}
			st.changed = true;
		}
	}

	/** copy_card: a copy of a card after it (or after another), on the same background */
	static Map<String, Object> copyCard(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OCard src = mcp.cardOf(HzMcp.need(a, "card"));
		au.needInFile(src);
		String afterRef = HzMcp.str(a, "after");
		OCard after = src;
		if (afterRef != null && !afterRef.isBlank()) { after = mcp.cardOf(afterRef); au.needInFile(after); }
		Map<String, String> scripts = new LinkedHashMap<>();
		String prefix = "card:" + src.id;
		for (OObject o : HzMcp.allObjects(st)) {
			String k = HzMcp.key(o);
			if (k != null && (k.equals(prefix) || k.startsWith(prefix + ":"))) scripts.put(k.substring(prefix.length()), HzMcp.scriptText(o));
		}
		int id = au.freeCardId(st);
		au.did(st, new CopyCard(src.id, id, after.id, HzMcp.str(a, "name"), scripts));
		OCard cd = st.GetCardbyId(id);
		Map<String, Object> m = mcp.cardHead(cd);
		m.put("copiedFrom", "card:" + src.id);
		m.put("background", "bg:" + cd.bgid);
		m.put("after", "card:" + after.id);
		return m;
	}

	/** A file of the stack's (a picture) written again under another name; that name */
	static String copyFile(OStack st, String from, String to) throws IOException {
		byte[] b = HzImages.bytes(st, from);
		if (b == null) return null;
		putFile(st, to, b);
		return to;
	}
	/** A file into the stack (its folder, and over a packed stack's own one) */
	static void putFile(OStack st, String name, byte[] bytes) throws IOException {
		File target = st.rsrc.fileToWrite(name);
		java.nio.file.Files.write(target.toPath(), bytes);
		HeadlessStacks.writeFile(st, name, bytes);
		HzImages.forget(st, name);
	}

	// ------------------------------------------------------------------------------------------------ move_card

	/** The card moved after afterId (0: first) */
	record MoveCard(int id, int afterId) implements HzMcpAuthoring.Op {
		public String what() { return "move card:" + id + (afterId == 0 ? " to the first place" : " after card:" + afterId); }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (!st.cardIdList.contains(id)) throw new HzMcp.ToolError("card:" + id + " is not in the stack");
			if (afterId != 0 && !st.cardIdList.contains(afterId)) throw new HzMcp.ToolError("card:" + afterId + " is not in the stack");
			st.cardIdList.remove(Integer.valueOf(id));
			st.cardIdList.add(afterId == 0 ? 0 : st.cardIdList.indexOf(afterId) + 1, id);
			st.firstCard = st.cardIdList.get(0);
			st.changed = true;
		}
	}

	/** move_card: the card to another place in the stack (after a card, first, or to a number) */
	static Map<String, Object> moveCard(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OCard cd = mcp.cardOf(HzMcp.need(a, "card"));
		au.needInFile(cd);
		String afterRef = HzMcp.str(a, "after");
		Object number = a.get("number");
		int afterId;
		List<Integer> others = new ArrayList<>(st.cardIdList);
		others.remove(Integer.valueOf(cd.id));
		if (number != null) {
			int n;
			try { n = (int) Math.round(Double.parseDouble(HzMcpAuthoring.value(number))); }
			catch (NumberFormatException e) { throw new HzMcp.ToolError("number: the card's place, 1 to " + st.cardIdList.size()); }
			if (n < 1 || n > st.cardIdList.size()) throw new HzMcp.ToolError("number: the card's place, 1 to " + st.cardIdList.size());
			afterId = n == 1 ? 0 : others.get(n - 2);
		} else if (afterRef != null && afterRef.trim().equalsIgnoreCase("first")) afterId = 0;
		else if (afterRef != null && !afterRef.isBlank()) {
			OCard after = mcp.cardOf(afterRef);
			if (after == cd) throw new HzMcp.ToolError("A card does not go after itself");
			afterId = after.id;
		} else throw new HzMcp.ToolError("Give after (a card, or \"first\") or number (its new place)");
		if (afterId != 0) au.needInFile(st.GetCardbyId(afterId));
		int was = st.cardIdList.indexOf(cd.id) + 1;
		au.did(st, new MoveCard(cd.id, afterId));
		Map<String, Object> m = mcp.cardHead(cd);
		m.put("was", was);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ set_layer

	/** A button, field or shape to another place in its card's (or background's) stacking: front, back, forward, backward or
	 *  a number (1: at the back) */
	record SetLayer(String key, String place) implements HzMcpAuthoring.Op {
		public String what() { return "set the layer of " + key + " to " + place; }
		public void apply(OStack st) throws HzMcp.ToolError {
			OObject o = HzMcp.byKey(st, key);
			if (o == null || !(o.parent instanceof OCardBase owner)) throw new HzMcp.ToolError(key + " is not in the stack");
			List<OObject> order = owner.stacking();
			int at = order.indexOf(o);
			if (at < 0) throw new HzMcp.ToolError(key + " is not a button, field or shape of " + HzMcp.key(owner));
			int to;
			switch (place) {
				case "front": to = order.size() - 1; break;
				case "back": to = 0; break;
				case "forward": to = Math.min(order.size() - 1, at + 1); break;
				case "backward": to = Math.max(0, at - 1); break;
				default:
					try { to = Integer.parseInt(place) - 1; } catch (NumberFormatException e) { throw new HzMcp.ToolError("layer: front, back, forward, backward or a number"); }
					if (to < 0 || to >= order.size()) throw new HzMcp.ToolError("layer: 1 (at the back) to " + order.size() + " (at the front)");
			}
			order.remove(at);
			order.add(to, o);
			owner.applyStacking(order);
			owner.changed = true;
			st.changed = true;
		}
	}

	static Map<String, Object> setLayer(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OObject o = mcp.objectOf(HzMcp.need(a, "object"));
		au.needInFile(o);
		if (!(o instanceof OButton || o instanceof OField || o instanceof OShape) || !(o.parent instanceof OCardBase owner))
			throw new HzMcp.ToolError(HzMcp.need(a, "object") + " is not a button, field or shape");
		String place = HzMcpAuthoring.value(a.get("layer")).trim().toLowerCase(Locale.ROOT);
		if (place.isEmpty()) throw new HzMcp.ToolError("layer: front, back, forward, backward or a number (1: at the back)");
		int was = owner.stacking().indexOf(o) + 1;
		au.did(st, new SetLayer(HzMcp.key(o), place));
		List<OObject> order = owner.stacking();
		Map<String, Object> m = LspJson.obj("key", HzMcp.key(o), "layer", order.indexOf(o) + 1, "was", was, "of", order.size());
		List<Object> names = new ArrayList<>();
		for (OObject x : order) names.add(HzMcp.key(x));
		m.put("backToFront", names);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ timelines

	/** Which timelines: a card's timelines (Show), the stack's (Show), a card's animations (Timeline.Clip) */
	static final List<String> SCOPES = List.of("card", "stack", "animation");

	/** set_timeline's change: the timelines given (XML) put in by name (all: they are the whole list), or one deleted */
	record SetTimeline(String scope, int cardId, String xml, String delete, boolean all) implements HzMcpAuthoring.Op {
		public String what() {
			return (delete != null ? "delete timeline \"" + delete + "\"" : "set timelines") + " of " + (scope.equals("stack") ? "the stack" : "card:" + cardId)
				+ (scope.equals("animation") ? " (animations)" : "");
		}
		public void apply(OStack st) throws HzMcp.ToolError {
			OCard cd = null;
			if (!scope.equals("stack")) {
				if (!st.cardIdList.contains(cardId)) throw new HzMcp.ToolError("card:" + cardId + " is not in the stack");
				cd = st.GetCardbyId(cardId);
			}
			if (scope.equals("animation")) {
				List<Timeline.Clip> now = new ArrayList<>(all ? List.of() : cd.timelines);
				if (delete != null) {
					if (!now.removeIf(c -> c.name().equalsIgnoreCase(delete))) throw new HzMcp.ToolError("card:" + cardId + " has no animation named " + delete);
				} else for (Timeline.Clip c : clips(xml)) {
					int i = indexOfClip(now, c.name());
					if (i >= 0) now.set(i, c); else now.add(c);
				}
				cd.timelines = List.copyOf(now);
				cd.changed = true;
			} else {
				List<Show.Def> now = new ArrayList<>(all ? List.of() : scope.equals("stack") ? st.shows : cd.shows);
				if (delete != null) {
					if (!now.removeIf(d -> d.name().equalsIgnoreCase(delete))) throw new HzMcp.ToolError((cd == null ? "the stack" : "card:" + cardId) + " has no timeline named " + delete);
				} else for (Show.Def d : shows(xml)) {
					if (d.stack() != scope.equals("stack")) throw new HzMcp.ToolError("timeline \"" + d.name() + "\": a " + (scope.equals("stack") ? "stack" : "card")
						+ " timeline has scope=\"" + (scope.equals("stack") ? "stack" : "card") + "\"");
					int i = indexOfShow(now, d.name());
					if (i >= 0) now.set(i, d); else now.add(d);
				}
				if (scope.equals("stack")) st.shows = List.copyOf(now);
				else { cd.shows = List.copyOf(now); cd.changed = true; }
			}
			if (delete == null) Extensions.used(st, Extensions.TIMELINE);
			st.changed = true;
		}
	}
	private static int indexOfClip(List<Timeline.Clip> l, String name) { for (int i = 0; i < l.size(); i++) if (l.get(i).name().equalsIgnoreCase(name)) return i; return -1; }
	private static int indexOfShow(List<Show.Def> l, String name) { for (int i = 0; i < l.size(); i++) if (l.get(i).name().equalsIgnoreCase(name)) return i; return -1; }

	/** The <show> elements of xml (with or without <shows> round them) */
	static List<Show.Def> shows(String xml) throws HzMcp.ToolError {
		try {
			XmlIn r = reader(wrapped(xml, "shows"));
			while (r.hasNext()) if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("shows")) return Show.read(r);
		} catch (Exception e) { throw new HzMcp.ToolError("The timeline XML could not be read: " + e.getMessage()); }
		return List.of();
	}
	/** The <timeline> elements of xml (a card's animations, with or without <timelines> round them) */
	static List<Timeline.Clip> clips(String xml) throws HzMcp.ToolError {
		try {
			XmlIn r = reader(wrapped(xml, "timelines"));
			while (r.hasNext()) if (r.next() == XmlIn.START_ELEMENT && r.getLocalName().equals("timelines")) return Timeline.read(r);
		} catch (Exception e) { throw new HzMcp.ToolError("The animation XML could not be read: " + e.getMessage()); }
		return List.of();
	}
	private static String wrapped(String xml, String list) {
		String t = xml.trim();
		if (t.startsWith("<?xml")) t = t.substring(t.indexOf("?>") + 2).trim();
		return t.startsWith("<" + list + ">") || t.startsWith("<" + list + " ") ? t : "<" + list + ">" + t + "</" + list + ">";
	}

	static String showsXml(List<Show.Def> l) throws HzMcp.ToolError {
		try { return l.isEmpty() ? "" : xmlOf(w -> Show.write(w, l)); } catch (Exception e) { throw new HzMcp.ToolError("could not write the timelines: " + e.getMessage()); }
	}
	static String clipsXml(List<Timeline.Clip> l) throws HzMcp.ToolError {
		try { return l.isEmpty() ? "" : xmlOf(w -> Timeline.write(w, l)); } catch (Exception e) { throw new HzMcp.ToolError("could not write the animations: " + e.getMessage()); }
	}

	/** get_timeline: the timelines of a card, of the stack, or a card's animations, as XML (set_timeline takes it back) */
	static Map<String, Object> getTimeline(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String scope = scope(a);
		OCard cd = scope.equals("stack") ? null : cardOf(mcp, st, a);
		String name = HzMcp.str(a, "name");
		Map<String, Object> m = LspJson.obj("scope", scope);
		if (cd != null) m.put("card", "card:" + cd.id);
		List<Object> names = new ArrayList<>();
		String xml;
		if (scope.equals("animation")) {
			List<Timeline.Clip> l = new ArrayList<>(cd.timelines);
			for (Timeline.Clip c : l) names.add(c.name());
			if (name != null && !name.isBlank()) { int i = indexOfClip(l, name.trim()); if (i < 0) throw new HzMcp.ToolError("card:" + cd.id + " has no animation named " + name); l = List.of(l.get(i)); }
			xml = clipsXml(l);
		} else {
			List<Show.Def> l = new ArrayList<>(scope.equals("stack") ? st.shows : cd.shows);
			for (Show.Def d : l) names.add(d.name());
			if (name != null && !name.isBlank()) { int i = indexOfShow(l, name.trim()); if (i < 0) throw new HzMcp.ToolError((cd == null ? "the stack" : "card:" + cd.id) + " has no timeline named " + name); l = List.of(l.get(i)); }
			xml = showsXml(l);
		}
		m.put("names", names);
		m.put("xml", xml);
		if (names.isEmpty()) m.put("note", "None yet. set_timeline puts one in (its description shows the XML); the Timeline editor makes them too.");
		return m;
	}

	/** set_timeline: timelines put in by name (or all replaced, or one deleted); what was kept, and what could not be read */
	static Map<String, Object> setTimeline(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String scope = scope(a);
		OCard cd = scope.equals("stack") ? null : cardOf(mcp, st, a);
		if (cd != null) au.needInFile(cd);
		String delete = HzMcp.str(a, "delete");
		if (delete != null && delete.isBlank()) delete = null;
		String xml = HzMcp.str(a, "xml");
		boolean all = HzMcp.bool(a, "replace_all", false);
		if (delete == null && (xml == null || xml.isBlank()) && !all) throw new HzMcp.ToolError("Give xml (the timelines to put in), delete (a name) or replace_all with no xml (none left)");
		if (delete != null && xml != null && !xml.isBlank()) throw new HzMcp.ToolError("Give xml or delete, not both");
		xml = xml == null ? "" : HzMcp.normalize(xml);
		List<String> given = new ArrayList<>();
		String kept = "";
		if (!xml.isBlank()) {
			// what is read back is compared with what was given: what the reader leaves out (a wrong name, a target not there) is said
			if (scope.equals("animation")) { List<Timeline.Clip> l = clips(xml); for (Timeline.Clip c : l) given.add(c.name()); kept = clipsXml(l); }
			else { List<Show.Def> l = shows(xml); for (Show.Def d : l) given.add(d.name()); kept = showsXml(l); }
			if (given.isEmpty()) throw new HzMcp.ToolError("No " + (scope.equals("animation") ? "<timeline>" : "<show>") + " element could be read from xml (get_timeline shows the form)");
			for (String n : given) if (n == null || n.isBlank()) throw new HzMcp.ToolError("Each timeline needs a name");
		}
		au.did(st, new SetTimeline(scope, cd == null ? 0 : cd.id, xml, delete, all));
		Map<String, Object> m = getTimeline(mcp, st, scope.equals("stack") ? Map.of("scope", scope) : Map.of("scope", scope, "card", "card:" + cd.id));
		if (!given.isEmpty()) {
			m.put("set", given);
			List<String> left = droppedElements(xml, kept);
			if (!left.isEmpty()) m.put("notKept", left);
		}
		if (delete != null) m.put("deleted", delete);
		return m;
	}
	private static String scope(Map<String, Object> a) throws HzMcp.ToolError {
		String s = HzMcp.str(a, "scope");
		s = s == null || s.isBlank() ? "card" : s.trim().toLowerCase(Locale.ROOT);
		if (s.equals("animations")) s = "animation";
		if (!SCOPES.contains(s)) throw new HzMcp.ToolError("scope is card (a card's timelines), stack (the stack's) or animation (a card's animations)");
		return s;
	}
	private static OCard cardOf(HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String c = HzMcp.str(a, "card");
		return c == null || c.isBlank() ? st.curCard : mcp.cardOf(c);
	}
	/** The elements given that the timeline reader did not keep ("2 × cut"), by counting each element's name */
	static List<String> droppedElements(String given, String kept) {
		Map<String, Integer> a = tags(given), b = tags(kept);
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, Integer> e : a.entrySet()) {
			int left = e.getValue() - b.getOrDefault(e.getKey(), 0);
			if (left > 0 && !e.getKey().equals("shows") && !e.getKey().equals("timelines")) out.add(left + " × <" + e.getKey() + ">");
		}
		return out;
	}
	private static Map<String, Integer> tags(String xml) {
		Map<String, Integer> m = new LinkedHashMap<>();
		java.util.regex.Matcher x = java.util.regex.Pattern.compile("<([A-Za-z][\\w.-]*)").matcher(xml);
		while (x.find()) m.merge(x.group(1), 1, Integer::sum);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ behaviors

	/** A behavior made with the id given (OBehavior.create's way) */
	record NewBehavior(int id, String name, String script) implements HzMcpAuthoring.Op {
		public String what() { return "new behavior:" + id + " \"" + name + "\""; }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (OBehavior.byId(st, id) != null) throw new HzMcp.ToolError("the behavior id " + id + " is taken");
			String n;
			try { n = OBehavior.checkName(st, name, null); } catch (xTalkException e) { throw new HzMcp.ToolError(e.getMessage()); }
			OBehavior b = new OBehavior(st, id, n);
			if (script != null && !script.isEmpty()) b.setScript(script);
			st.lastBehaviorId = Math.max(st.lastBehaviorId, id);
			ArrayList<OBehavior> next = new ArrayList<>(st.behaviors);
			next.add(b);
			st.behaviors = next;
			st.changed = true;
		}
	}
	record RenameBehavior(int id, String name) implements HzMcpAuthoring.Op {
		public String what() { return "rename behavior:" + id + " to \"" + name + "\""; }
		public void apply(OStack st) throws HzMcp.ToolError {
			OBehavior b = OBehavior.byId(st, id);
			if (b == null) throw new HzMcp.ToolError("behavior:" + id + " is not in the stack");
			try { b.rename(name); } catch (xTalkException e) { throw new HzMcp.ToolError(e.getMessage()); }
		}
	}
	record DeleteBehavior(int id) implements HzMcpAuthoring.Op {
		public String what() { return "delete behavior:" + id; }
		public void apply(OStack st) throws HzMcp.ToolError {
			OBehavior b = OBehavior.byId(st, id);
			if (b == null) throw new HzMcp.ToolError("behavior:" + id + " is not in the stack");
			try { b.delete(); } catch (xTalkException e) { throw new HzMcp.ToolError(e.getMessage() + " (set_properties {\"behavior\": \"\"} takes it off them)"); }
		}
	}

	/** set_behavior: a behavior made (name, script), renamed, deleted, and given to objects (assign) */
	static Map<String, Object> setBehavior(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String name = HzMcp.need(a, "name").trim();
		OBehavior b = OBehavior.named(st, name);
		if (b == null && name.matches("(?i)behavior:\\d+")) b = OBehavior.byId(st, Integer.parseInt(name.substring(9)));
		Map<String, Object> m = new LinkedHashMap<>();
		if (HzMcp.bool(a, "delete", false)) {
			if (b == null) throw new HzMcp.ToolError("There is no behavior named " + name);
			au.needInFile(b);
			au.did(st, new DeleteBehavior(b.id));
			m.put("deleted", "behavior:" + b.id);
			return m;
		}
		String script = a.get("script") instanceof String s ? HzMcp.normalize(s) : null;
		// (looked up before anything is made: one that is not there is told in errors, with the rest done)
		List<OObject> to = new ArrayList<>();
		List<Object> assigned = new ArrayList<>(), errors = new ArrayList<>();
		for (Object ref : LspJson.list(a, "assign")) {
			try {
				OObject o = mcp.objectOf(String.valueOf(ref));
				if (!OBehavior.canHave(o)) throw new HzMcp.ToolError("a behavior goes on a button, field, shape, panel, sprite or 3D node");
				au.needInFile(o);
				to.add(o);
			} catch (HzMcp.ToolError e) { errors.add(ref + ": " + e.getMessage()); }
		}
		if (b == null) {
			int id = 1;
			for (OBehavior x : st.behaviors) id = Math.max(id, x.id + 1);
			id = Math.max(id, st.lastBehaviorId + 1);
			au.did(st, new NewBehavior(id, name, script));
			b = OBehavior.byId(st, id);
			m.put("made", true);
		} else {
			au.needInFile(b);
			if (script != null) m.put("note", "The behavior was there: its script is changed with set_script on behavior:" + b.id + " (as any script: saved with the scripts)");
		}
		String rename = HzMcp.str(a, "rename");
		if (rename != null && !rename.isBlank() && !rename.trim().equals(b.name)) au.did(st, new RenameBehavior(b.id, rename.trim()));
		for (OObject o : to) {
			List<Object> e = au.setProperties(mcp, st, o, Map.of("behavior", b.name), null);
			if (e.isEmpty()) assigned.add(HzMcp.key(o)); else errors.addAll(e);
		}
		m.put("key", "behavior:" + b.id);
		m.put("name", b.name);
		m.put("lines", b.scriptList.size());
		if (!assigned.isEmpty()) m.put("assigned", assigned);
		if (!errors.isEmpty()) m.put("errors", errors);
		return m;
	}

	// ------------------------------------------------------------------------------------------------ paint

	/** The most drawing steps in one paint */
	static final int MAX_ACTIONS = 500;

	/** paint's drawing (the steps as given) on a card's or background's picture, written as its PNG (BMAP_<id>.png) */
	record Paint(String ownerKey, List<Object> actions) implements HzMcpAuthoring.Op {
		public String what() { return "paint " + actions.size() + " step" + (actions.size() == 1 ? "" : "s") + " on " + ownerKey; }
		public void apply(OStack st) throws HzMcp.ToolError {
			if (!(HzMcp.byKey(st, ownerKey) instanceof OCardBase owner)) throw new HzMcp.ToolError(ownerKey + " is not in the stack");
			if (HzPaint.hasUnsaved(st)) HzPaint.flush(st);
			BufferedImage img = picture(st, owner);
			Graphics2D g = img.createGraphics();
			try { for (int i = 0; i < actions.size(); i++) draw(g, img, actions.get(i), i + 1); }
			finally { g.dispose(); }
			java.io.ByteArrayOutputStream png = new java.io.ByteArrayOutputStream();
			try {
				if (!javax.imageio.ImageIO.write(img, "png", png)) throw new IOException("PNG encoder unavailable");
				String file = "BMAP_" + owner.id + ".png"; // (as the paint tools name it)
				putFile(st, file, png.toByteArray());
				owner.bitmapName = file;
			} catch (IOException e) { throw new HzMcp.ToolError("Could not write the picture: " + e.getMessage()); }
			owner.pict = null;
			owner.changed = true;
			st.changed = true;
		}
	}

	/** The owner's picture as it is (a new clear one the card's size when it has none), to draw on */
	static BufferedImage picture(OStack st, OCardBase owner) {
		int w = Math.max(1, st.width), h = Math.max(1, st.height);
		HzImage now = HzImages.pictureFile(owner);
		if (now != null) {
			BufferedImage img = new BufferedImage(Math.max(w, now.width), Math.max(h, now.height), BufferedImage.TYPE_INT_ARGB);
			img.setRGB(0, 0, now.width, now.height, now.argb, 0, now.width);
			return img;
		}
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		if (owner.pict != null) { Graphics2D g = img.createGraphics(); g.drawImage(owner.pict, 0, 0, null); g.dispose(); }
		return img;
	}

	private static void draw(Graphics2D g, BufferedImage img, Object action, int n) throws HzMcp.ToolError {
		if (!(action instanceof Map<?, ?>)) throw new HzMcp.ToolError("step " + n + ": an object such as {\"type\": \"rect\", \"rect\": [10,10,90,50], \"fill\": \"red\"}");
		@SuppressWarnings("unchecked") Map<String, Object> a = (Map<String, Object>) action;
		String type = HzMcp.str(a, "type");
		if (type == null) throw new HzMcp.ToolError("step " + n + ": its type (" + String.join(", ", PAINT_TYPES) + ")");
		String t = type.trim().toLowerCase(Locale.ROOT);
		boolean aa = HzMcp.bool(a, "antialias", false);
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, aa ? RenderingHints.VALUE_ANTIALIAS_ON : RenderingHints.VALUE_ANTIALIAS_OFF);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, aa ? RenderingHints.VALUE_TEXT_ANTIALIAS_ON : RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
		g.setRenderingHint(RenderingHints.KEY_STROKE_CONTROL, RenderingHints.VALUE_STROKE_PURE);
		double size = a.get("lineSize") instanceof Number x ? x.doubleValue() : 1;
		if (!(size > 0) || size > 64) throw new HzMcp.ToolError("step " + n + ": lineSize is more than 0 and at most 64");
		g.setStroke(new BasicStroke((float) size, BasicStroke.CAP_ROUND, BasicStroke.JOIN_ROUND));
		g.setComposite(java.awt.AlphaComposite.SrcOver);
		float opacity = a.get("opacity") instanceof Number o ? o.floatValue() : 1f;
		if (!(opacity >= 0 && opacity <= 1)) throw new HzMcp.ToolError("step " + n + ": opacity is 0 to 1");
		Color stroke = a.get("color") == null ? null : color(a.get("color"), n, opacity);
		Color fill = a.get("fill") == null ? null : color(a.get("fill"), n, opacity);
		switch (t) {
			case "line": case "polyline": {
				List<double[]> pts = t.equals("line") && a.get("points") == null ? List.of(point(a.get("from"), n, "from"), point(a.get("to"), n, "to")) : points(a.get("points"), n, 2);
				Path2D p = new Path2D.Double();
				p.moveTo(pts.get(0)[0], pts.get(0)[1]);
				for (int i = 1; i < pts.size(); i++) p.lineTo(pts.get(i)[0], pts.get(i)[1]);
				g.setColor(stroke != null ? stroke : withAlpha(Color.BLACK, opacity));
				g.draw(p);
				return;
			}
			case "rect": case "roundrect": case "oval": {
				double[] r = box(a.get("rect"), n);
				java.awt.Shape s = t.equals("oval") ? new Ellipse2D.Double(r[0], r[1], r[2] - r[0], r[3] - r[1])
					: t.equals("rect") ? new Rectangle2D.Double(r[0], r[1], r[2] - r[0], r[3] - r[1])
					: new RoundRectangle2D.Double(r[0], r[1], r[2] - r[0], r[3] - r[1], radius(a) * 2, radius(a) * 2);
				shape(g, s, stroke, fill, opacity);
				return;
			}
			case "polygon": {
				List<double[]> pts = points(a.get("points"), n, 3);
				Path2D p = new Path2D.Double();
				p.moveTo(pts.get(0)[0], pts.get(0)[1]);
				for (int i = 1; i < pts.size(); i++) p.lineTo(pts.get(i)[0], pts.get(i)[1]);
				p.closePath();
				shape(g, p, stroke, fill, opacity);
				return;
			}
			case "text": {
				String text = HzMcp.str(a, "text");
				if (text == null || text.isEmpty()) throw new HzMcp.ToolError("step " + n + ": the text");
				double[] at = point(a.get("at"), n, "at");
				int fontSize = a.get("size") instanceof Number x ? x.intValue() : 12;
				if (fontSize < 1 || fontSize > 512) throw new HzMcp.ToolError("step " + n + ": size is 1 to 512");
				String style = String.valueOf(a.getOrDefault("style", "")).toLowerCase(Locale.ROOT);
				int st = (style.contains("bold") ? Font.BOLD : 0) | (style.contains("italic") ? Font.ITALIC : 0);
				String family = HzMcp.str(a, "font");
				g.setFont(new Font(family == null || family.isBlank() ? Font.SANS_SERIF : family, st, fontSize));
				g.setColor(stroke != null ? stroke : withAlpha(Color.BLACK, opacity));
				float y = (float) at[1];
				for (String line : HzMcp.normalize(text).split("\n", -1)) { g.drawString(line, (float) at[0], y); y += g.getFontMetrics().getHeight(); }
				return;
			}
			case "fill": case "bucket": {
				double[] at = point(a.get("at"), n, "at");
				Color c = fill != null ? fill : stroke;
				if (c == null) throw new HzMcp.ToolError("step " + n + ": fill (the colour it pours)");
				flood(img, (int) at[0], (int) at[1], c.getRGB());
				return;
			}
			case "erase": {
				double[] r = box(a.get("rect"), n);
				java.awt.Shape s = "oval".equalsIgnoreCase(HzMcp.str(a, "shape")) ? new Ellipse2D.Double(r[0], r[1], r[2] - r[0], r[3] - r[1]) : new Rectangle2D.Double(r[0], r[1], r[2] - r[0], r[3] - r[1]);
				g.setComposite(java.awt.AlphaComposite.Clear);
				g.fill(s);
				g.setComposite(java.awt.AlphaComposite.SrcOver);
				return;
			}
			case "clear": {
				g.setComposite(java.awt.AlphaComposite.Clear);
				g.fillRect(0, 0, img.getWidth(), img.getHeight());
				g.setComposite(java.awt.AlphaComposite.SrcOver);
				return;
			}
			default: throw new HzMcp.ToolError("step " + n + ": type is " + String.join(", ", PAINT_TYPES));
		}
	}
	static final List<String> PAINT_TYPES = List.of("line", "polyline", "rect", "roundRect", "oval", "polygon", "text", "fill", "erase", "clear");

	private static void shape(Graphics2D g, java.awt.Shape s, Color stroke, Color fill, float opacity) {
		if (fill != null) { g.setColor(fill); g.fill(s); }
		if (stroke != null || fill == null) { g.setColor(stroke != null ? stroke : withAlpha(Color.BLACK, opacity)); g.draw(s); }
	}
	private static double radius(Map<String, Object> a) { return a.get("radius") instanceof Number x ? Math.max(0, x.doubleValue()) : 8; }
	private static Color withAlpha(Color c, float opacity) { return opacity >= 1 ? c : new Color(c.getRed(), c.getGreen(), c.getBlue(), Math.round(c.getAlpha() * opacity)); }

	/** A colour: a name (red, white …), #RRGGBB or #RRGGBBAA, "r,g,b" or [r, g, b] of 0-255, or "transparent" */
	static Color color(Object v, int n, float opacity) throws HzMcp.ToolError {
		String s = HzMcpAuthoring.value(v).trim();
		if (s.equalsIgnoreCase("transparent") || s.equalsIgnoreCase("none")) return new Color(0, 0, 0, 0);
		Color c;
		if (s.matches("#[0-9A-Fa-f]{8}")) {
			long x = Long.parseLong(s.substring(1), 16);
			c = new Color((int) (x >> 24) & 255, (int) (x >> 16) & 255, (int) (x >> 8) & 255, (int) x & 255);
		} else {
			try { c = TUtil.colorValue("Color", s); }
			catch (xTalkException e) { throw new HzMcp.ToolError("step " + n + ": " + s + " is not a colour (a name, #RRGGBB, or r,g,b of 0-255)"); }
		}
		return withAlpha(c, opacity);
	}
	private static double[] point(Object v, int n, String what) throws HzMcp.ToolError {
		String[] xy = v == null ? new String[0] : HzMcpAuthoring.value(v).split(",");
		try { if (xy.length == 2) return new double[] {Double.parseDouble(xy[0].trim()), Double.parseDouble(xy[1].trim())}; }
		catch (NumberFormatException e) { /* said below */ }
		throw new HzMcp.ToolError("step " + n + ": " + what + " is [x, y] in card points");
	}
	private static double[] box(Object v, int n) throws HzMcp.ToolError {
		String[] r = v == null ? new String[0] : HzMcpAuthoring.value(v).split(",");
		try {
			if (r.length == 4) {
				double[] b = new double[4];
				for (int i = 0; i < 4; i++) b[i] = Double.parseDouble(r[i].trim());
				if (b[2] > b[0] && b[3] > b[1]) return b;
			}
		} catch (NumberFormatException e) { /* said below */ }
		throw new HzMcp.ToolError("step " + n + ": rect is [left, top, right, bottom] in card points (right more than left, bottom more than top)");
	}
	private static List<double[]> points(Object v, int n, int least) throws HzMcp.ToolError {
		if (!(v instanceof List<?> l) || l.size() < least) throw new HzMcp.ToolError("step " + n + ": points is a list of at least " + least + " [x, y]");
		if (l.size() > 10000) throw new HzMcp.ToolError("step " + n + ": at most 10000 points");
		List<double[]> out = new ArrayList<>();
		for (Object p : l) out.add(point(p, n, "each point"));
		return out;
	}
	/** The area of the colour at x, y (4 neighbours, the same colour exactly) filled with argb */
	private static void flood(BufferedImage img, int x, int y, int argb) {
		int w = img.getWidth(), h = img.getHeight();
		if (x < 0 || y < 0 || x >= w || y >= h) return;
		int[] px = img.getRGB(0, 0, w, h, null, 0, w);
		int from = px[y * w + x];
		if (from == argb) return;
		java.util.ArrayDeque<Integer> todo = new java.util.ArrayDeque<>();
		todo.add(y * w + x);
		while (!todo.isEmpty()) {
			int i = todo.poll();
			if (px[i] != from) continue;
			int l = i, r = i, row = i / w;
			while (l % w > 0 && px[l - 1] == from) l--;
			while (r % w < w - 1 && px[r + 1] == from) r++;
			for (int k = l; k <= r; k++) {
				px[k] = argb;
				if (row > 0 && px[k - w] == from) todo.add(k - w);
				if (row < h - 1 && px[k + w] == from) todo.add(k + w);
			}
		}
		img.setRGB(0, 0, w, h, px, 0, w);
	}

	/** paint: drawing steps on the picture of a card or background (default the card shown) */
	static Map<String, Object> paint(HzMcpAuthoring au, HzMcp mcp, OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String on = HzMcp.str(a, "on");
		OObject o = on == null || on.isBlank() ? st.curCard : mcp.objectOf(on);
		if (!(o instanceof OCardBase owner)) throw new HzMcp.ToolError(on + " is not a card or a background");
		au.needInFile(owner);
		List<?> steps = LspJson.list(a, "actions");
		if (steps.isEmpty()) throw new HzMcp.ToolError("actions: the drawing steps, in order ({\"type\": \"rect\", \"rect\": [10,10,90,50], \"fill\": \"red\"} …)");
		if (steps.size() > MAX_ACTIONS) throw new HzMcp.ToolError("actions: at most " + MAX_ACTIONS + " steps at a time");
		// (each step is tried on a scratch image first: one that is wrong changes nothing)
		BufferedImage scratch = new BufferedImage(8, 8, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = scratch.createGraphics();
		try { for (int i = 0; i < steps.size(); i++) draw(g, scratch, steps.get(i), i + 1); }
		finally { g.dispose(); }
		au.did(st, new Paint(HzMcp.key(owner), new ArrayList<>(steps)));
		Map<String, Object> m = LspJson.obj("painted", HzMcp.key(owner), "steps", steps.size(), "picture", owner.bitmapName);
		if (owner.layers != null && !owner.layers.isEmpty()) m.put("note", "Drawn on the picture under its paint layers (the layers show over it)");
		return m;
	}

	// ------------------------------------------------------------------------------------------------ XML

	private interface XmlPart { void write(XmlOut out) throws Exception; }
	static String xmlOf(XmlPart part) throws Exception {
		StringWriter out = new StringWriter();
		XmlOut w = Platform.get().xmlOut(out);
		part.write(w);
		w.flush();
		return XmlText.encodeControlChars(out.toString());
	}
	static XmlIn reader(String xml) throws XmlException { return XmlText.decodingReader(Platform.get().xmlIn(new StringReader(xml))); }
}
