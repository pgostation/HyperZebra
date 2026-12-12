import java.util.ArrayList;
import java.util.List;

/**
 * A picture layer of a card or background (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.3): one picture of the stack (an icon,
 * colour icon or picture resource, or a picture file, by name or id) drawn in the sprite layer among the sprites and tile
 * layers by depth, repeated across (x), down (y), both (xy) or not (none), from its origin (stage pixels). It moves with the
 * layer's scroll times its parallax (0: still, a sky; 0.5: far hills; 1: with the sprites; 1.5: near grass) and flows by its
 * scrollSpeed (pixels a second, clouds) while the game runs. Its HyperTalk word is pictureLayer2D; it is kept in the owner's
 * {@code <sprites>} element (as {@code <picturelayer>}).
 */
public class OPictureLayer extends OObject {
	String picture = "";
	/** none, x, y or xy */
	String repeat = "none";
	double originX, originY, depth, opacity = 100;
	double parallaxX = 1, parallaxY = 1;
	double scrollSpeedX, scrollSpeedY;
	/** how far it has flowed by its scrollSpeed (not kept: a playing state) */
	transient double flowX, flowY;
	List<String[]> keptAttrs;
	List<XmlKeep.Node> keptXml;

	public OPictureLayer(OCardBase owner, int id) {
		this.parent = owner;
		this.id = id;
		this.objectType = "picturelayer2d";
		this.scriptList = new ArrayList<String>();
	}

	OCardBase owner() { return parent instanceof OCardBase cb ? cb : null; }
	OStack stack() { OCardBase o = owner(); return o == null ? null : o.stack; }

	@Override public String typeName() { return parent != null && parent.objectType.equals("background") ? "bkgnd pictureLayer2D" : "card pictureLayer2D"; }
	@Override public String getShortName() { return name.isEmpty() ? getIdName() : typeName() + " \"" + name + "\""; }
	@Override public String getShortShortName() { return "pictureLayer2D " + (name.isEmpty() ? "id " + id : "\"" + name + "\""); }

	void changed() {
		OCardBase o = owner();
		if (o != null) o.changed = true;
		PictureLayers.repaint(this);
	}

	// ================================================================== properties

	static final java.util.Set<String> PROPERTIES = java.util.Set.of("name", "id", "number", "picture", "repeat", "origin", "depth",
		"opacity", "visible", "parallax", "scrollspeed", "size", "rect", "rectangle");

	String property(String p) {
		switch (p) {
			case "name": case "short name": return name;
			case "id": return Integer.toString(id);
			case "number": { OCardBase o = owner(); return o == null ? "0" : Integer.toString(o.pictureLayers.indexOf(this) + 1); }
			case "picture": return picture;
			case "repeat": return repeat;
			case "origin": return OSprite.num(originX) + "," + OSprite.num(originY);
			case "depth": return OSprite.num(depth);
			case "opacity": return OSprite.num(opacity);
			case "visible": return Boolean.toString(getVisible());
			case "parallax": return OTileLayer.parallaxText(parallaxX, parallaxY);
			case "scrollspeed": return OSprite.num(scrollSpeedX) + "," + OSprite.num(scrollSpeedY);
			case "size": { int[] wh = PictureLayers.size(this); return wh[0] + "," + wh[1]; }
			case "rect": case "rectangle": {
				int[] wh = PictureLayers.size(this);
				return OSprite.num(originX) + "," + OSprite.num(originY) + "," + OSprite.num(originX + wh[0]) + "," + OSprite.num(originY + wh[1]);
			}
		}
		return null;
	}

	boolean setProperty(String p, String value) throws xTalkException {
		String v = value == null ? "" : value.trim();
		switch (p) {
			case "name": name = v; changed(); return true;
			case "picture": picture = v; changed(); return true;
			case "repeat": {
				String r = v.toLowerCase(java.util.Locale.ROOT);
				if (r.isEmpty() || r.equals("false")) r = "none";
				if (r.equals("yx") || r.equals("true") || r.equals("both")) r = "xy";
				if (!java.util.Set.of("none", "x", "y", "xy").contains(r)) throw new xTalkException("repeat is none, x, y or xy");
				repeat = r; changed(); return true;
			}
			case "origin": { double[] o = two(v, "origin"); originX = o[0]; originY = o[1]; changed(); return true; }
			case "depth": try { depth = Double.parseDouble(v); changed(); return true; } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "depth"); }
			case "opacity": try { opacity = Math.max(0, Math.min(100, Double.parseDouble(v))); changed(); return true; } catch (NumberFormatException e) { throw new xTalkException("{0} requires a number", "opacity"); }
			case "visible": setVisibleInternal(v.equalsIgnoreCase("true")); changed(); return true;
			case "parallax": {
				double[] f = OTileLayer.parallax(v);
				if (f == null) throw new xTalkException("parallax is a number or two (x,y): {0}", v);
				parallaxX = f[0]; parallaxY = f[1]; changed(); return true;
			}
			case "scrollspeed": { double[] o = two(v, "scrollSpeed"); scrollSpeedX = o[0]; scrollSpeedY = o[1]; changed(); return true; }
		}
		return false;
	}
	private static double[] two(String v, String name) throws xTalkException {
		String[] it = v.split(",");
		if (it.length != 2) throw new xTalkException("{0} requires {1} numbers", name, "2");
		try { return new double[]{Double.parseDouble(it[0].trim()), Double.parseDouble(it[1].trim())}; }
		catch (NumberFormatException e) { throw new xTalkException("{0} requires {1} numbers", name, "2"); }
	}

	// ================================================================== XML (in the owner's <sprites>)

	static final java.util.Set<String> ATTRIBUTES = java.util.Set.of("id", "name", "picture", "repeat", "origin", "depth", "opacity",
		"visible", "parallax", "scrollSpeed");

	void writeXML(XmlOut w) throws XmlException {
		w.writeStartElement("picturelayer");
		w.writeAttribute("id", Integer.toString(id));
		if (!name.isEmpty()) w.writeAttribute("name", name);
		w.writeAttribute("picture", picture);
		if (!repeat.equals("none")) w.writeAttribute("repeat", repeat);
		if (originX != 0 || originY != 0) w.writeAttribute("origin", OSprite.num(originX) + "," + OSprite.num(originY));
		if (depth != 0) w.writeAttribute("depth", OSprite.num(depth));
		if (opacity != 100) w.writeAttribute("opacity", OSprite.num(opacity));
		if (!getVisible()) w.writeAttribute("visible", "false");
		if (parallaxX != 1 || parallaxY != 1) w.writeAttribute("parallax", OTileLayer.parallaxText(parallaxX, parallaxY));
		if (scrollSpeedX != 0 || scrollSpeedY != 0) w.writeAttribute("scrollSpeed", OSprite.num(scrollSpeedX) + "," + OSprite.num(scrollSpeedY));
		XmlKeep.writeAttributes(w, keptAttrs);
		writeUserProps(w);
		XmlKeep.write(w, keptXml, null);
		w.writeEndElement();
	}

	static OPictureLayer readXML(XmlIn r, OCardBase owner) throws XmlException {
		int id = 0;
		try { id = Integer.parseInt(attr(r, "id", "0").trim()); } catch (NumberFormatException e) { }
		OPictureLayer l = new OPictureLayer(owner, id);
		l.name = attr(r, "name", "");
		l.picture = attr(r, "picture", "");
		String rep = attr(r, "repeat", "none");
		l.repeat = java.util.Set.of("none", "x", "y", "xy").contains(rep) ? rep : "none";
		String[] o = attr(r, "origin", "0,0").split(",");
		try { l.originX = Double.parseDouble(o[0].trim()); l.originY = Double.parseDouble(o[o.length - 1].trim()); } catch (NumberFormatException e) { }
		try { l.depth = Double.parseDouble(attr(r, "depth", "0").trim()); } catch (NumberFormatException e) { }
		try { l.opacity = Math.max(0, Math.min(100, Double.parseDouble(attr(r, "opacity", "100").trim()))); } catch (NumberFormatException e) { }
		l.setVisibleInternal(!"false".equals(attr(r, "visible", "")));
		double[] px = OTileLayer.parallax(attr(r, "parallax", "1"));
		if (px != null) { l.parallaxX = px[0]; l.parallaxY = px[1]; }
		String[] sp = attr(r, "scrollSpeed", "0,0").split(",");
		try { l.scrollSpeedX = Double.parseDouble(sp[0].trim()); l.scrollSpeedY = Double.parseDouble(sp[sp.length - 1].trim()); } catch (NumberFormatException e) { }
		l.keptAttrs = XmlKeep.unknownAttributes(r, ATTRIBUTES);
		while (r.hasNext()) {
			int e = r.next();
			if (e == XmlIn.START_ELEMENT) {
				if (r.getLocalName().equals("userProps")) l.readUserProps(r);
				else l.keptXml = XmlKeep.add(l.keptXml, r);
			} else if (e == XmlIn.END_ELEMENT && r.getLocalName().equals("picturelayer")) break;
		}
		return l;
	}
	private static String attr(XmlIn r, String k, String fallback) { String v = r.getAttributeValue(null, k); return v == null ? fallback : v; }
}
