import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * The 3D tools of hz mcp (3D-MODELER-SPEC-ja.md §10): the presets an AI can make things from, a model made from one, the
 * card's 3D space read and changed, and pictures of it from other places. They work on the working copy like the other
 * tools; what make, makeEmitter, build and set change is kept as a change (HzMcpAuthoring.Tool3D) that save_stack's mode
 * "changes" does again on the stack as its file has it, with the same node ids.
 * Nodes are named by a key (card:3001:node3D:12, bg:2305:node3D:4), by their id (12) or by their name.
 */
final class HzMcp3D {
	private HzMcp3D() {}

	// ---- what can be made

	static Object listPresets(Map<String, Object> a) {
		String what = HzMcp.str(a, "kind");
		String layer = lower(HzMcp.str(a, "layer")), category = lower(HzMcp.str(a, "category")), query = lower(HzMcp.str(a, "query"));
		List<Object> out = new ArrayList<>();
		if (what == null || what.isBlank() || what.equals("shapes")) {
			for (Presets3D.Info i : Presets3D.list()) {
				if (!layer.isEmpty() && !i.layer.equals(layer)) continue;
				if (!category.isEmpty() && !i.category.equals(category)) continue;
				String name = Scene3DPresets.label(i.id);
				if (!query.isEmpty() && !(i.id + " " + name + " " + i.look).toLowerCase(Locale.ROOT).contains(query)) continue;
				out.add(LspJson.obj("id", i.id, "name", name, "layer", i.layer, "category", i.category, "look", i.look,
					"parts", i.layer.equals(Presets3D.BACKGROUND) && i.category.equals("room")));
			}
		} else if (what.equals("materials")) {
			for (String id : MaterialPresets3D.ids()) if (query.isEmpty() || id.contains(query)) out.add(id);
		} else if (what.equals("textures")) {
			for (String id : NoiseTexture.presets()) if (query.isEmpty() || id.contains(query)) out.add(LspJson.obj("id", id, "look", NoiseTexture.look(id)));
		} else if (what.equals("skies")) {
			for (String[] l : Sky3D.LOOKS) out.add(LspJson.obj("name", l[0], "sky3D", l[1]));
			for (String k : Sky3D.kinds()) out.add(LspJson.obj("kind", k));
		}
		return LspJson.obj("presets", out, "next", "describe_preset3d gives a preset's parameters; make_model3d makes one");
	}

	static Object describe(Map<String, Object> a) throws HzMcp.ToolError {
		String id = HzMcp.need(a, "preset").trim();
		String kindOf = HzMcp.str(a, "kind");
		Recipe3D.Kind k = null;
		String use;
		if ("textures".equals(kindOf) || (kindOf == null && Presets3D.kind(id) == null && NoiseTexture.kind(id) != null)) { k = NoiseTexture.kind(id); use = "set the texture of model3D … to \"noise " + id + " name value, … seed n\" (the same text as its normalTexture gives the bumps)"; }
		else if ("skies".equals(kindOf) || (kindOf == null && Presets3D.kind(id) == null && Sky3D.kind(id) != null)) { k = Sky3D.kind(id); use = "set the sky3D of this card to \"" + id + " name value, …\""; }
		else { k = Presets3D.kind(id); use = "make_model3d, or create model3D \"name\" from preset \"" + id + "\" with \"name value, …\""; }
		if (k == null) throw new HzMcp.ToolError("No such preset: " + id + " (list_presets3d lists them)");
		List<Object> ps = new ArrayList<>();
		for (Recipe3D.Param p : k.params) {
			Map<String, Object> m = LspJson.obj("name", p.name, "type", switch (p.kind) { case Recipe3D.INTEGER -> "integer"; case Recipe3D.CHOICE -> "choice"; case Recipe3D.COLOUR -> "colour r,g,b"; case Recipe3D.BOOLEAN -> "boolean"; case Recipe3D.POINTS -> "points x,y[,z] separated by ;"; case Recipe3D.CONTOURS -> "outlines of points x,y (; between points, | between outlines)"; case Recipe3D.DATA -> "base64 bytes"; default -> "number"; },
				"default", p.defaultText());
			if (p.kind == Recipe3D.NUMBER || p.kind == Recipe3D.INTEGER) { m.put("min", Double.parseDouble(Recipe3D.num(p.min))); m.put("max", Double.parseDouble(Recipe3D.num(p.max))); }
			if (p.kind == Recipe3D.CHOICE) m.put("choices", List.of((Object[]) p.choices));
			if (!p.unit.isEmpty()) m.put("unit", p.unit);
			ps.add(m);
		}
		Map<String, Object> out = LspJson.obj("id", k.id, "version", k.version, "parameters", ps, "seed", "a whole number: the same recipe and seed always make the same thing", "use", use);
		Presets3D.Info info = Presets3D.info(id);
		if (info != null) {
			out.put("look", info.look); out.put("layer", info.layer);
			Presets3D.Made made = Presets3D.made(Recipe3D.defaults(info.kind));
			if (made.mesh != null) out.put("size", sizes(made.mesh.bounds()));
			List<Object> parts = new ArrayList<>();
			for (Presets3D.Part p : made.parts) parts.add(LspJson.obj("key", p.key, "name", p.name + (p.number > 0 ? " " + p.number : ""), "light", p.light > 0, "door", p.hinge));
			if (!parts.isEmpty()) out.put("parts", parts);
			out.put("origin", info.layer.equals(Presets3D.BACKGROUND) || made.rig != null ? "standing on y = 0, its middle at x = z = 0" + (made.rig != null ? ", facing +z" : "") : "centred on its bounds (make_model3d with on: puts it on something)");
			if (made.rig != null) { // a figure (§5): what it can do
				List<Object> clips = new ArrayList<>();
				for (GltfAnimation.Clip c : made.rig.clips) clips.add(c.name);
				out.put("animations", clips);
				out.put("play", "play animation \"walk\" of model3D \"name\" looping" + (made.paces != null && made.paces.containsKey("walk") ? " (\"walk speed 1.4\": its steps at 1.4 m/s)" : ""));
				if (made.morphs != null && !made.morphs.isEmpty()) out.put("expressions", made.morphs);
				if (made.handPoses != null) out.put("handPoses", made.handPoses);
				out.put("bones", made.bones);
				out.put("figure", "set the expression of model3D … to \"smile,0.8\"; set the handPose … to \"grip,right\"; lookAt model3D … toward x,y,z turns its head and eyes; attach3D model3D \"Sword\" to model3D … at \"rightHand\"; style toon gives toonSteps and an outline");
			}
		}
		return out;
	}
	private static List<Object> sizes(float[] b) { return List.of(r(b[3] - b[0]), r(b[4] - b[1]), r(b[5] - b[2])); }

	// ---- making and changing

	static Object make(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		String preset = HzMcp.need(a, "preset").trim();
		OCardBase owner = owner(st, HzMcp.str(a, "target"));
		Map<String, String> params = new LinkedHashMap<>();
		Object pm = a.get("params");
		if (pm instanceof Map<?, ?> m) for (Map.Entry<?, ?> e : m.entrySet()) params.put(String.valueOf(e.getKey()), e.getValue() instanceof List<?> l ? join(l) : String.valueOf(e.getValue()));
		StringBuilder text = new StringBuilder(preset);
		boolean first = true;
		for (Map.Entry<String, String> e : params.entrySet()) { text.append(first ? " " : ", ").append(e.getKey()).append(' ').append(e.getValue()); first = false; }
		if (a.get("seed") instanceof Number n) text.append(" seed ").append(n.longValue());
		List<String> problems = new ArrayList<>();
		if (Presets3D.recipe(text.toString(), problems) == null) throw new HzMcp.ToolError("No such preset: " + preset + " (list_presets3d lists them)");
		Scene3DPart world = Scene3DWorld.of(owner, true);
		String name = HzMcp.str(a, "name");
		ONode3D n = world.addNode(ONode3D.MODEL, name == null || name.isBlank() ? International.t(Scene3DPresets.label(Recipe3D.idOf(preset))) : name);
		try { Scene3DPresets.apply(n, text.toString()); } catch (xTalkException e) { world.removeNode(n); throw new HzMcp.ToolError(e.getMessage()); }
		try { place(st, n, a); } catch (HzMcp.ToolError e) { world.removeNode(n); throw e; }
		owner.changed = true;
		Map<String, Object> out = node(owner, n);
		if (!problems.isEmpty()) out.put("problems", problems);
		return out;
	}

	/**
	 * An emitter3D (PARTICLE-3D-SPEC-ja.md) in the card's 3D space (or its background's): from a preset or the defaults, its
	 * settings (props), placed at position or inside another node (it moves with it, at position in that node's own space)
	 */
	static Object makeEmitter(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OCardBase owner = owner(st, HzMcp.str(a, "target"));
		String preset = HzMcp.str(a, "preset");
		if (preset != null && !preset.isBlank() && !Emitter3D.PRESETS.containsKey(preset.trim().toLowerCase(Locale.ROOT)))
			throw new HzMcp.ToolError("No such emitter preset: " + preset + " (one of " + String.join(", ", Emitter3D.PRESETS.keySet()) + ")");
		Scene3DPart world = Scene3DWorld.of(owner, true);
		String name = HzMcp.str(a, "name");
		ONode3D n = world.addNode(ONode3D.EMITTER, name == null || name.isBlank() ? (preset == null || preset.isBlank() ? "Emitter" : preset.trim()) : name);
		List<Object> errors = new ArrayList<>();
		try {
			if (preset != null && !preset.isBlank()) n.emitter.applyPreset(preset);
			String inside = HzMcp.str(a, "inside");
			if (inside != null && !inside.isBlank()) {
				ONode3D parent = find(st, inside);
				if (parent == null) throw new HzMcp.ToolError("No such node to put it inside: " + inside);
				n.setParentNode(parent);
				n.position = new float[]{0, 0, 0}; n.rotation = new float[]{0, 0, 0, 1};
			}
			float[] pos = floats(a.get("position"), 3);
			if (pos != null) n.position = pos;
			float[] rot = floats(a.get("rotation"), 3);
			if (rot != null) n.rotation = Math3D.quatFromEuler(rot[0], rot[1], rot[2]);
			n.changed();
		} catch (xTalkException e) { world.removeNode(n); throw new HzMcp.ToolError(e.getMessage()); }
		catch (HzMcp.ToolError e) { world.removeNode(n); throw e; }
		if (a.get("props") instanceof Map<?, ?> m) for (Map.Entry<?, ?> e : m.entrySet()) {
			String p = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), v = e.getValue() instanceof List<?> l ? join(l) : String.valueOf(e.getValue());
			try { if (!n.setProperty(p, v)) errors.add(p + ": not a property of an emitter3D"); }
			catch (xTalkException x) { errors.add(p + ": " + x.getMessage()); }
		}
		owner.changed = true;
		Map<String, Object> out = node(owner, n);
		if (!errors.isEmpty()) out.put("errors", errors);
		return out;
	}

	/** position / rotation / on (another node: on top of it, at x,z of it) / scale */
	private static void place(OStack st, ONode3D n, Map<String, Object> a) throws HzMcp.ToolError {
		float[] pos = floats(a.get("position"), 3);
		float[] rot = floats(a.get("rotation"), 3);
		if (rot != null) n.rotation = Math3D.quatFromEuler(rot[0], rot[1], rot[2]);
		Object sc = a.get("scale");
		if (sc instanceof Number s) n.scale = new float[]{s.floatValue(), s.floatValue(), s.floatValue()};
		else { float[] s = floats(sc, 3); if (s != null) n.scale = s; }
		if (pos != null) n.position = pos;
		String on = HzMcp.str(a, "on");
		if (on != null && !on.isBlank()) {
			ONode3D under = find(st, on);
			if (under == null) throw new HzMcp.ToolError("No such node to put it on: " + on);
			float[] ub = Scene3DPresets.worldBounds(under);
			float x = pos != null ? pos[0] : ub == null ? 0 : (ub[0] + ub[3]) / 2, z = pos != null ? pos[2] : ub == null ? 0 : (ub[2] + ub[5]) / 2;
			String h = "";
			try { h = Scene3DPresets.height(Float.toString(x), Float.toString(z), under); } catch (xTalkException ignored) {}
			float top = !h.isEmpty() ? Float.parseFloat(h) : ub == null ? 0 : ub[4];
			n.position = new float[]{x, 0, z};
			float[] b = Scene3DPresets.worldBounds(n);
			n.position[1] = top - (b == null ? 0 : b[1]);
		}
		n.changed();
	}

	static Object build(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		Object plan = a.get("plan");
		if (plan instanceof String s) { try { plan = TalkJson.parse(s); } catch (xTalkException e) { throw new HzMcp.ToolError("plan: " + e.getMessage()); } }
		if (!(plan instanceof Map<?, ?>)) throw new HzMcp.ToolError("plan: an object with sky, background, main and decor");
		try { return Scene3DBuild.build(owner(st, HzMcp.str(a, "target")), plan, HzMcp.bool(a, "replace", false)); }
		catch (xTalkException e) { throw new HzMcp.ToolError(e.getMessage()); }
	}

	static Object set(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		ONode3D n = find(st, HzMcp.need(a, "node"));
		if (n == null) throw new HzMcp.ToolError("No such node: " + HzMcp.str(a, "node") + " (get_scene3d lists them)");
		Object pm = a.get("props");
		if (!(pm instanceof Map<?, ?> m)) throw new HzMcp.ToolError("props: an object of property names and values");
		List<Object> errors = new ArrayList<>();
		for (Map.Entry<?, ?> e : m.entrySet()) {
			String p = String.valueOf(e.getKey()).toLowerCase(Locale.ROOT), v = e.getValue() instanceof List<?> l ? join(l) : String.valueOf(e.getValue());
			try {
				if (n.setProperty(p, v)) continue;
				if (p.equals("script")) { n.setScript(v); continue; } // (as set the script of model3D … does: TUtil.setPropertyNow)
				errors.add(p + ": not a property of a " + ONode3D.KIND_WORDS[n.kind]);
			}
			catch (xTalkException x) { errors.add(p + ": " + x.getMessage()); }
		}
		if (n.parent instanceof OShape sh && sh.parent instanceof OCardBase cb) cb.changed = true;
		Map<String, Object> out = node(ownerOf(n), n);
		if (!errors.isEmpty()) out.put("errors", errors);
		return out;
	}

	static Object scene(OStack st, Map<String, Object> a) throws HzMcp.ToolError {
		OCard cd = st.curCard;
		Map<String, Object> out = new LinkedHashMap<>();
		for (OCardBase owner : new OCardBase[]{cd.bg, cd}) {
			if (owner == null) continue;
			Scene3DPart w = Scene3DWorld.of(owner, false);
			Map<String, Object> m = new LinkedHashMap<>();
			for (String s : new String[]{"sky3d", "sunlight3d", "camera", "ambientcolor", "ambientintensity", "fog", "skycolor"}) {
				String v = Scene3DWorld.property(owner, s);
				if (v != null && !v.isEmpty()) m.put(s, v);
			}
			List<Object> nodes = new ArrayList<>();
			if (w != null) for (ONode3D n : new ArrayList<>(w.nodes)) if (n.parentNode() == null) nodes.add(tree(owner, n));
			m.put("nodes", nodes);
			out.put(owner instanceof OCard ? "card" : "background", m);
		}
		out.put("axes", "metres; y up; north is -z, east +x; rotation x,y,z in degrees");
		return out;
	}
	private static Map<String, Object> tree(OCardBase owner, ONode3D n) {
		Map<String, Object> m = node(owner, n);
		List<Object> kids = new ArrayList<>();
		for (ONode3D c : n.children()) kids.add(tree(owner, c));
		if (!kids.isEmpty()) m.put("children", kids);
		return m;
	}
	private static Map<String, Object> node(OCardBase owner, ONode3D n) {
		Map<String, Object> m = LspJson.obj("key", key(owner, n), "id", n.id, "name", n.name, "kind", ONode3D.KIND_NAMES[n.kind]);
		if (n.kind == ONode3D.MODEL) {
			if (!n.recipe.isEmpty()) m.put("recipe", n.recipe);
			else if (!n.partKey.isEmpty()) m.put("part", n.partKey);
			else if (!n.asset.isEmpty()) m.put("file", n.fileName.isEmpty() ? n.asset : n.fileName);
			else if (!n.isScriptMesh()) m.put("primitive", n.primitive);
			float[] b = Scene3DPresets.worldBounds(n);
			if (b != null) m.put("bounds", List.of(r(b[0]), r(b[1]), r(b[2]), r(b[3]), r(b[4]), r(b[5])));
		}
		m.put("position", List.of(r(n.position[0]), r(n.position[1]), r(n.position[2])));
		float[] e = Math3D.eulerFromQuat(n.rotation);
		if (e[0] != 0 || e[1] != 0 || e[2] != 0) m.put("rotation", List.of(r(e[0]), r(e[1]), r(e[2])));
		if (n.scale[0] != 1 || n.scale[1] != 1 || n.scale[2] != 1) m.put("scale", List.of(r(n.scale[0]), r(n.scale[1]), r(n.scale[2])));
		if (!n.getVisible()) m.put("visible", false);
		if (n.isHinge()) m.put("open", r(n.open));
		if (n.emitter != null) { // (its settings, as the properties of emitter3D give them: name: value lines)
			Map<String, Object> em = new LinkedHashMap<>();
			for (String line : n.emitter.property("properties").split("\n")) { int c = line.indexOf(':'); if (c > 0) em.put(line.substring(0, c), line.substring(c + 1).trim()); }
			m.put("emitter", em);
		}
		int lines = n.scriptList == null ? 0 : (int) n.scriptList.stream().filter(s -> !s.isBlank()).count();
		if (lines > 0) m.put("scriptLines", lines);
		return m;
	}

	// ---- pictures from other places

	/** A picture of the card's 3D space from a view (front, top, side, orbit), looking at a node or at everything */
	static byte[] view(OStack st, Map<String, Object> a, int scale) throws HzMcp.ToolError {
		String view = lower(HzMcp.str(a, "view"));
		Scene3DPart w = Scene3DWorld.shown(st.curCard);
		if (w == null) throw new HzMcp.ToolError("This card has nothing in its 3D space");
		// the parts put in the space (boards) drawn as on the card first: before the card was ever drawn they had no picture
		// and showed as blank white boards
		SwingMediaGfx bg = new SwingMediaGfx(new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB));
		try { CardRenderer.boardsUpToDate(bg, st); } finally { bg.dispose(); }
		float[] box = null;
		String focus = HzMcp.str(a, "focus");
		if (focus != null && !focus.isBlank()) {
			ONode3D f = find(st, focus);
			if (f == null) throw new HzMcp.ToolError("No such node: " + focus);
			box = Scene3DPresets.worldBounds(f);
		} else for (ONode3D n : w.shownNodes()) if (n.parentNode() == null && n.kind == ONode3D.MODEL) {
			float[] b = Scene3DPresets.worldBounds(n);
			if (b != null) box = box == null ? b : new float[]{Math.min(box[0], b[0]), Math.min(box[1], b[1]), Math.min(box[2], b[2]), Math.max(box[3], b[3]), Math.max(box[4], b[4]), Math.max(box[5], b[5])};
		}
		if (box == null) box = new float[]{-1, 0, -1, 1, 1, 1};
		float yaw = 30, pitch = -25;
		switch (view) {
			case "front": yaw = 0; pitch = -10; break;
			case "side": yaw = 90; pitch = -10; break;
			case "top": yaw = 0; pitch = -89.9f; break;
			default: break; // orbit
		}
		if (a.get("yaw") instanceof Number y) yaw = y.floatValue();
		if (a.get("pitch") instanceof Number p) pitch = p.floatValue();
		float cx = (box[0] + box[3]) / 2, cy = (box[1] + box[4]) / 2, cz = (box[2] + box[5]) / 2;
		float rad = (float) Math.sqrt((box[3] - box[0]) * (box[3] - box[0]) + (box[4] - box[1]) * (box[4] - box[1]) + (box[5] - box[2]) * (box[5] - box[2])) / 2;
		float fov = 45;
		float dist = a.get("distance") instanceof Number d ? d.floatValue() : Math.max(0.5f, rad) / (float) Math.sin(Math.toRadians(fov / 2)) * 1.05f;
		float[] rot = Math3D.quatFromEuler(pitch, yaw, 0);
		float[] back = Math3D.rotate(rot, new float[]{0, 0, 1});
		float[] pos = {cx + back[0] * dist, cy + back[1] * dist, cz + back[2] * dist};
		Render3DScene s = w.sceneFrom(pos, rot, fov);
		Renderer3D r = Scene3DPart.renderer();
		if (r == null) r = Renderer3D.software();
		int sw = Math.max(1, st.width) * scale, sh = Math.max(1, st.height) * scale;
		int[] px = new int[sw * sh];
		r.render(s, sw, sh, px);
		java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(sw, sh, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		for (int i = 0; i < px.length; i++) if ((px[i] >>> 24) == 0) px[i] = 0xff303438; // (no sky: a dark grey behind)
		img.setRGB(0, 0, sw, sh, px, 0, sw);
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		try { javax.imageio.ImageIO.write(img, "png", out); } catch (java.io.IOException e) { throw new HzMcp.ToolError("Could not make the PNG: " + e.getMessage()); }
		return out.toByteArray();
	}

	// ---- finding

	static ONode3D find(OStack st, String ref) {
		String t = ref.trim();
		String[] k = t.split(":");
		if (k.length == 4 && k[2].equalsIgnoreCase("node3D")) {
			try {
				int ownerId = Integer.parseInt(k[1]), id = Integer.parseInt(k[3]);
				OCardBase owner = k[0].equals("bg") ? st.GetBackgroundbyId(ownerId) : st.GetCardbyId(ownerId);
				Scene3DPart w = owner == null ? null : Scene3DWorld.of(owner, false);
				if (w != null) for (ONode3D n : w.nodes) if (n.id == id) return n;
			} catch (NumberFormatException ignored) {}
			return null;
		}
		if (t.matches("\\d+")) {
			int id = Integer.parseInt(t);
			Scene3DPart w = Scene3DWorld.shown(st.curCard);
			if (w != null) for (ONode3D n : w.shownNodes()) if (n.id == id) return n;
		}
		return Scene3DWords.node(t);
	}
	/** The card or background whose 3D space target names: "card" (the current one), "background" (its), or a key (card:3001) */
	static OCardBase owner(OStack st, String target) throws HzMcp.ToolError {
		if (target == null || target.isBlank() || target.equalsIgnoreCase("card")) return st.curCard;
		if (target.equalsIgnoreCase("bg") || target.equalsIgnoreCase("background")) return st.curCard.getBg();
		if (target.trim().matches("(?i)(card|bg):\\d+") && HzMcp.byKey(st, target) instanceof OCardBase cb) return cb;
		throw new HzMcp.ToolError("target is \"card\" (the current card's 3D space), \"background\", or a card's or background's key");
	}
	static OCardBase ownerOf(ONode3D n) { return n.parent instanceof OShape sh && sh.parent instanceof OCardBase cb ? cb : null; }
	static String key(OCardBase owner, ONode3D n) { return owner == null ? "node3D:" + n.id : (owner instanceof OBackground ? "bg:" : "card:") + owner.id + ":node3D:" + n.id; }

	private static float[] floats(Object v, int count) {
		if (v instanceof List<?> l && l.size() == count) {
			float[] f = new float[count];
			for (int i = 0; i < count; i++) { if (!(l.get(i) instanceof Number n)) return null; f[i] = n.floatValue(); }
			return f;
		}
		if (v instanceof String s) { float[] f = ONode3D.numbers(s); return f != null && f.length == count ? f : null; }
		return null;
	}
	private static String join(List<?> l) { StringBuilder b = new StringBuilder(); for (Object o : l) { if (b.length() > 0) b.append(','); b.append(o); } return b.toString(); }
	private static String lower(String s) { return s == null ? "" : s.trim().toLowerCase(Locale.ROOT); }
	private static double r(float v) { return Math.round(v * 1000) / 1000.0; }
}
