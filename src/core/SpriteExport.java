/**
 * Sprites for OpenXTalk (SPRITE-GAMELOOP-SPEC-ja.md §7.3): LiveCode has no sprites, so before a stack goes to
 * OXT-HyperZebra-Converter (tools/oxt-export) each kept sprite becomes a button - transparent with the sprite's icon, or
 * opaque in its fill colour - at its place and size, with its name, script and template (a template2D becomes a plain
 * behavior), shown or hidden as it was. The button keeps what the converter has no place for in custom properties: hzSprite
 * (true: made from a sprite), hzVelocity, hzAnimation, hzDepth, hzGroup (the converter may leave them out). A template2D's
 * script is put after the button's own (the converter writes no shared behaviors).
 * <p>
 * The engine's game loop becomes a script of the card (its old script after it), with the moving buttons (by name, with their
 * velocities) and the stepping ones written into it: every 16 ms, while the card is shown, each moves by its velocity and
 * gets stepFrame when its script has one, then the card gets stepFrame
 * - slower than HyperZebra's loop, but the same game. The animations, the hit groups and spawn are not carried.
 */
final class SpriteExport {
	private SpriteExport() {}

	/** The owner's sprites made buttons (spawned ones are dropped); how many */
	static int toButtons(OCardBase owner) {
		OStack st = owner.stack;
		int n = 0;
		java.util.List<String> steppers = new java.util.ArrayList<>(), movers = new java.util.ArrayList<>(), all = new java.util.ArrayList<>();
		String followName = null;
		double followVx = 0, followVy = 0;
		java.util.Set<String> names = new java.util.HashSet<>();
		for (OObject p : owner.partsList) names.add(p.name.toLowerCase(java.util.Locale.ROOT));
		boolean cardSteps = handles(owner);
		for (OSprite s : new java.util.ArrayList<>(owner.sprites)) {
			owner.sprites.remove(s);
			if (s.spawned) continue;
			OButton b = new OButton(owner, owner.newPartId());
			// (a name of its own: the loop script names the buttons, as the converter may give them other ids)
			String name = s.name.isEmpty() || s.name.contains("\"") || names.contains(s.name.toLowerCase(java.util.Locale.ROOT)) ? "hzSprite" + s.id : s.name;
			while (names.contains(name.toLowerCase(java.util.Locale.ROOT))) name = name + "_";
			names.add(name.toLowerCase(java.util.Locale.ROOT));
			b.name = name;
			int l = (int) Math.round(s.x - s.width() / 2), t = (int) Math.round(s.y - s.height() / 2);
			b.left = l; b.top = t; b.width = (int) Math.round(s.width()); b.height = (int) Math.round(s.height());
			b.showName = false;
			int icon = 0;
			if (!s.icon.isEmpty() && st != null && st.rsrc != null) {
				try { icon = Integer.parseInt(s.icon.trim()); } catch (NumberFormatException e) { icon = st.rsrc.getRsrcIdAll(s.icon, "ICON"); }
			}
			if (icon != 0) { b.icon = icon; b.style = 1; }
			else if (s.fill != 0) { b.style = 2; b.bgColor = new java.awt.Color(s.fill & 0xFFFFFF); }
			else b.style = 1;
			b.setVisibleInternal(s.getVisible());
			// its script, and its template's after it (the converter writes no shared behaviors)
			StringBuilder script = new StringBuilder(String.join("\n", s.scriptList));
			OBehavior tmpl = OBehavior.of(s);
			if (tmpl != null) {
				if (script.length() > 0) script.append("\n\n");
				script.append("-- from template2D \"").append(tmpl.name).append("\"\n").append(String.join("\n", tmpl.scriptList));
			}
			b.scriptList = new java.util.ArrayList<String>(java.util.Arrays.asList(script.toString().split("\n", -1)));
			if (s.userProps != null) b.userProps = new java.util.LinkedHashMap<>(s.userProps);
			b.setUserProp("hzsprite", "true");
			if (s.vx != 0 || s.vy != 0) b.setUserProp("hzvelocity", OSprite.num(s.vx) + "," + OSprite.num(s.vy));
			if (!s.animation.isEmpty()) b.setUserProp("hzanimation", s.animation);
			if (s.depth != 0) b.setUserProp("hzdepth", OSprite.num(s.depth));
			if (s.groups.length > 0) b.setUserProp("hzgroup", String.join(",", s.groups));
			if (s.region != null) b.setUserProp("hzregion", s.property("region")); // (the button shows all of the icon: GODOT-NODES-SPEC-ja.md §9.6)
			if (s.tint != 0) b.setUserProp("hztint", s.property("tint"));
			if (s.keyColors != null) { // (the button shows the icon with its background: kept for the way back, §11)
				b.setUserProp("hzkeycolor", s.property("keycolor").replace('\n', ';'));
				if (s.keyTolerance != 0) b.setUserProp("hzkeytolerance", Integer.toString(s.keyTolerance));
				if (s.keyFeather != 0) b.setUserProp("hzkeyfeather", Integer.toString(s.keyFeather));
			}
			owner.partsList.add(b); owner.btnList.add(b);
			if (handles(s) || tmpl != null && handles(tmpl)) steppers.add(name);
			if (s.vx != 0 || s.vy != 0) movers.add(name + "," + OSprite.num(s.vx) + "," + OSprite.num(s.vy));
			all.add(name);
			if (followed(owner, s)) { followName = name; followVx = s.vx; followVy = s.vy; }
			n++;
		}
		if (n > 0) {
			owner.lastSpriteId = 0;
			// the 2D camera (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5): a card that follows a sprite, is scrolled, or shakes
			boolean camera = owner instanceof OCard && (followName != null || owner.spriteScrollX != 0 || owner.spriteScrollY != 0 || shakes(owner));
			if (!steppers.isEmpty() || !movers.isEmpty() || cardSteps || camera) {
				java.util.List<String> loop = new java.util.ArrayList<>(java.util.List.of(
					"-- HyperZebra's game loop for the sprites made buttons (tools/oxt-export, SPRITE-GAMELOOP-SPEC-ja.md §7.3)",
					"local sHzX, sHzY",
					"on openCard",
					"  send \"hzGameTick\" to me in 16 milliseconds",
					"  pass openCard",
					"end openCard",
					"on hzGameTick",
					"  if the long id of me is not the long id of this card then exit hzGameTick",
					"  put " + literal(movers) + " into tMovers",
					"  repeat for each line tLine in tMovers",
					"    put item 1 of tLine into tName",
					"    if sHzX[tName] is empty then",
					"      put item 1 of the loc of button tName into sHzX[tName]",
					"      put item 2 of the loc of button tName into sHzY[tName]",
					"    end if",
					"    add item 2 of tLine * 0.016667 to sHzX[tName]",
					"    add item 3 of tLine * 0.016667 to sHzY[tName]",
					camera ? "    -- (placed with the camera below)" : "    set the loc of button tName to round(sHzX[tName]), round(sHzY[tName])",
					"  end repeat",
					"  put " + literal(steppers) + " into tSteppers",
					"  repeat for each line tName in tSteppers",
					"    send \"stepFrame 0.016667\" to button tName",
					"  end repeat",
					cardSteps ? "  send \"stepFrame 0.016667\" to me" : "  -- (the card has no stepFrame of its own)",
					"  send \"hzGameTick\" to me in 16 milliseconds",
					"end hzGameTick"));
				if (camera) {
					int at = loop.indexOf("  put " + literal(steppers) + " into tSteppers");
					loop.addAll(at, cameraLines(owner, followName, followVx, followVy));
					loop.addAll(loop.indexOf("  put " + literal(movers) + " into tMovers"), syncLines(all));
					loop.set(1, "local sHzX, sHzY, sHzPut, sHzOffX, sHzOffY, sHzCamX, sHzCamY, sHzShake, sHzShakeEnd, sHzShakeLen");
					loop.addAll(java.util.List.of(
						"-- shake camera|card (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2): the sprites' buttons shake from the strength down to 0",
						"on hzShake pStrength, pSeconds",
						"  put pStrength into sHzShake",
						"  put max(1, pSeconds * 1000) into sHzShakeLen",
						"  put the milliseconds + sHzShakeLen into sHzShakeEnd",
						"end hzShake"));
				}
				String old = owner.scriptList == null ? "" : String.join("\n", owner.scriptList);
				// a card with an openCard of its own: the loop starts there (LiveCode runs only the first handler of a name)
				java.util.regex.Matcher own = java.util.regex.Pattern.compile("(?im)^\\s*on\\s+openCard\\b[^\\n]*$").matcher(old);
				if (own.find()) {
					loop.subList(2, 6).clear();
					old = old.substring(0, own.end()) + "\n  send \"hzGameTick\" to me in 16 milliseconds" + old.substring(own.end());
				}
				owner.setScript(String.join("\n", loop) + (old.isBlank() ? "" : "\n\n" + old));
			}
			owner.changed = true;
		}
		return n;
	}

	private static final java.util.regex.Pattern ACTION_WORD = java.util.regex.Pattern.compile("(?i)\\baction(held|pressed|released|axis|vector|device)\\b");

	/**
	 * The action names for OpenXTalk (INPUT-TOUCH-PWA-SPEC-ja.md §6): LiveCode has no actionHeld, so each card whose scripts (its
	 * own, its parts', its sprites' made buttons, its background's) read them gets these functions in its card script
	 * ({@link #actionsToCards}: not the stack script, which a HyperCard stack's own may leave uncompilable in LiveCode), made
	 * from the stack's actions (the standard ones and its own): keys only, read with
	 * the keysDown (no controller, no touch; mouse with the mouse). actionPressed and actionReleased compare with the call
	 * before for the same name (once a step, as the loop script calls stepFrame). Empty when no script reads them.
	 */
	/** The functions put into each card that reads action names (before its own script); how many cards */
	static int actionsToCards(OStack st) {
		String functions = null;
		int n = 0;
		boolean stackReads = reads(st);
		for (OCard cd : new java.util.ArrayList<>(st.cdCacheList)) {
			boolean reads = stackReads || reads(cd) || cd.bg != null && reads(cd.bg);
			for (OObject p : cd.partsList) reads |= reads(p);
			if (cd.bg != null) for (OObject p : cd.bg.partsList) reads |= reads(p);
			if (!reads) continue;
			if (functions == null) functions = actionsScript(st);
			String old = cd.scriptList == null ? "" : String.join("\n", cd.scriptList);
			cd.setScript(functions + (old.isBlank() ? "" : "\n\n" + old));
			cd.changed = true;
			n++;
		}
		return n;
	}
	private static boolean reads(OObject o) { return o != null && o.scriptList != null && ACTION_WORD.matcher(String.join("\n", o.scriptList)).find(); }

	/** The functions (keys only) made from the stack's actions */
	static String actionsScript(OStack st) {
		java.util.List<String> s = new java.util.ArrayList<>(java.util.List.of(
			"-- HyperZebra's action names for OpenXTalk (tools/oxt-export, INPUT-TOUCH-PWA-SPEC-ja.md §6): keys only, no controller or touch",
			"local sHzWasP, sHzWasR",
			"function hzActionValue pName"));
		if (DialogueExport.in(st)) s.add("  if hzTalkMutes(pName) then return 0 -- (a dialogue's window has it)");
		s.addAll(java.util.List.of(
			"  put \",\" & the keysDown & \",\" into tDown",
			"  switch pName"));
		for (java.util.Map.Entry<String, InputActions.Action> e : InputActions.of(st).entrySet()) {
			StringBuilder pos = new StringBuilder(), neg = new StringBuilder();
			for (InputActions.Binding b : e.getValue().bindings) {
				switch (b.kind) {
					case 0: add(pos, Integer.toString(TUtil.KEYS_DOWN_CODES[b.a])); break; // KEY
					case 1: add(neg, Integer.toString(TUtil.KEYS_DOWN_CODES[b.a])); add(pos, Integer.toString(TUtil.KEYS_DOWN_CODES[b.b])); break; // KEYS
					case 6: add(pos, "mouse"); break; // MOUSE
					default: break; // (a controller: none in OpenXTalk)
				}
			}
			s.add("    case \"" + e.getKey().replace("\"", "") + "\"");
			s.add("      return hzKeysHeld(tDown, \"" + pos + "\") - hzKeysHeld(tDown, \"" + neg + "\")");
		}
		s.addAll(java.util.List.of(
			"  end switch",
			"  return 0",
			"end hzActionValue",
			"function hzKeysHeld pDown, pCodes",
			"  repeat for each item tCode in pCodes",
			"    if tCode is \"mouse\" then",
			"      if the mouse is down then",
			"        return 1",
			"      end if",
			"    else if (\",\" & tCode & \",\") is in pDown then",
			"      return 1",
			"    end if",
			"  end repeat",
			"  return 0",
			"end hzKeysHeld",
			"function hzActionName pName",
			"  return toLower(word 1 to -1 of pName)",
			"end hzActionName",
			"function actionHeld pName",
			"  return abs(hzActionValue(hzActionName(pName))) >= 0.5",
			"end actionHeld",
			"function actionPressed pName",
			"  put hzActionName(pName) into tName",
			"  put abs(hzActionValue(tName)) >= 0.5 into tNow",
			"  put tNow and sHzWasP[tName] is not true into tResult",
			"  put tNow into sHzWasP[tName]",
			"  return tResult",
			"end actionPressed",
			"function actionReleased pName",
			"  put hzActionName(pName) into tName",
			"  put abs(hzActionValue(tName)) >= 0.5 into tNow",
			"  put (not tNow) and sHzWasR[tName] is true into tResult",
			"  put tNow into sHzWasR[tName]",
			"  return tResult",
			"end actionReleased",
			"function actionAxis pName",
			"  return hzActionValue(hzActionName(pName))",
			"end actionAxis",
			"function actionVector pName",
			"  put hzActionValue(hzActionName(pName) & \" x\") into tX",
			"  put hzActionValue(hzActionName(pName) & \" y\") into tY",
			"  put sqrt(tX * tX + tY * tY) into tLength",
			"  if tLength > 1 then",
			"    put tX / tLength into tX",
			"    put tY / tLength into tY",
			"  end if",
			"  return (round(tX * 10000) / 10000) & \",\" & (round(tY * 10000) / 10000)",
			"end actionVector",
			"function actionDevice",
			"  return \"keyboard\"",
			"end actionDevice"));
		return String.join("\n", s);
	}
	private static void add(StringBuilder b, String code) { if (b.length() > 0) b.append(','); b.append(code); }

	// ================================================================== the save data (SAVE-INSPECT-SPEC-ja.md §6)

	private static final java.util.regex.Pattern SAVE_WORD = java.util.regex.Pattern.compile("(?i)\\b(savedValue|saveData|saveSlots?)\\b|\\bsave\\s+game\\b|\\bsave\\s+slot\\b");
	// (a name: a string, a function call, a variable, or an expression in parentheses without parentheses inside: ("clear" && n))
	private static final String ARG = "(\"[^\"]*\"|[A-Za-z_][A-Za-z0-9_]*\\([^()\\n]*\\)|[A-Za-z_][A-Za-z0-9_]*|\\([^()\\n]*\\))";
	// (the start of a command: the line's, or after then / else of a one-line if: if n > best then set the savedValue of …)
	private static final String START = "^(\\s*|.*?\\b(?:then|else)\\s+)";
	private static final String[][] SAVE_REWRITES = {
		// set … to …: commands of their own in OpenXTalk (a property of a string is not LiveCode); "the" may be left out, and
		// the name may stand in parentheses as with the function (set savedValue("best") to n)
		{"(?i)" + START + "set\\s+(?:the\\s+)?savedValue\\s+of\\s+" + ARG + "\\s+to\\s+(.+)$", "$1hzSetSavedValue $2, $3"},
		{"(?i)" + START + "set\\s+(?:the\\s+)?savedValue\\s*\\(([^()\\n]*(?:\\([^()\\n]*\\)[^()\\n]*)*)\\)\\s+to\\s+(.+)$", "$1hzSetSavedValue $2, $3"},
		{"(?i)" + START + "set\\s+(?:the\\s+)?saveSlot\\s+to\\s+(.+)$", "$1hzSetSaveSlot $2"},
		{"(?i)" + START + "set\\s+(?:the\\s+)?saveData\\s+to\\s+(.+)$", "$1hzSetSaveData $2"},
		{"(?i)" + START + "save\\s+game\\s*$", "$1hzSaveGame"},
		{"(?i)" + START + "delete\\s+save\\s+slot\\s+(.+)$", "$1hzDeleteSaveSlot $2"},
		{"(?i)" + START + "copy\\s+save\\s+slot\\s+(.+?)\\s+to\\s+(.+)$", "$1hzCopySaveSlot $2, $3"},
		// reading: functions
		{"(?i)\\bthe\\s+savedValue\\s+of\\s+" + ARG, "savedValue($1)"},
		{"(?i)\\bthe\\s+saveSlots\\b", "hzSaveSlots()"},
		{"(?i)\\bthe\\s+saveSlot\\b", "hzSaveSlot()"},
		{"(?i)\\bthe\\s+saveData\\b", "hzSaveData()"},
	};

	/** A script's save words in the form the save functions take in OpenXTalk (SAVE_REWRITES) */
	static String rewriteSaveWords(String script) {
		StringBuilder out = new StringBuilder();
		for (String line : script.split("\n", -1)) {
			String l = line;
			if (SAVE_WORD.matcher(l).find() && !l.trim().startsWith("--"))
				for (String[] r : SAVE_REWRITES) l = l.replaceAll(r[0], r[1]);
			out.append(out.length() > 0 ? "\n" : "").append(l);
		}
		return out.toString();
	}

	/**
	 * The save data for OpenXTalk: every script's save words rewritten (SAVE_REWRITES), and functions that keep the slots as
	 * encoded arrays (arrayEncode) in the user's folder: specialFolderPath("support")/HyperZebra Saves/<saveId>/<slot>.lcarray.
	 * Each set is written at once (no second's wait). Where: at the end of the stack's script when the stack's script, a
	 * background's or a behavior's uses them (a handler there that calls hzSetSavedValue looks for it from its own script on,
	 * past the card: Starwell's markVisited found nothing in the cards); else before the script of each card whose scripts
	 * (its own, its parts', its background's parts') use them, as the other functions (not dragged down by a stack script
	 * OpenXTalk cannot compile). How many scripts were given them (the stack's: 1).
	 */
	static int savesToScripts(OStack st) {
		java.util.List<OObject> all = new java.util.ArrayList<>();
		all.add(st);
		for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		all.addAll(st.behaviors);
		java.util.Set<OObject> users = new java.util.HashSet<>();
		for (OObject o : all) if (usesSaves(o)) users.add(o);
		if (users.isEmpty()) return 0;
		for (OObject o : users) {
			String old = String.join("\n", o.scriptList), now = rewriteSaveWords(old);
			if (!now.equals(old)) { o.setScript(now); if (o instanceof OCardBase cb) cb.changed = true; }
		}
		String functions = savesScript(SaveData.saveId(st));
		boolean shared = users.contains(st);
		for (OBackground bg : st.bgCacheList) shared |= users.contains(bg);
		for (OObject b : st.behaviors) shared |= users.contains(b);
		if (shared) {
			String old = st.scriptList == null ? "" : String.join("\n", st.scriptList);
			st.setScript((old.isBlank() ? "" : old + "\n\n") + functions);
			st.changed = true;
			return 1;
		}
		int n = 0;
		for (OCard cd : st.cdCacheList) {
			boolean uses = users.contains(cd);
			for (OObject p : cd.partsList) uses |= users.contains(p);
			if (cd.bg != null) for (OObject p : cd.bg.partsList) uses |= users.contains(p);
			if (!uses) continue;
			String old = cd.scriptList == null ? "" : String.join("\n", cd.scriptList);
			cd.setScript(functions + (old.isBlank() ? "" : "\n\n" + old));
			cd.changed = true;
			n++;
		}
		return n;
	}
	private static boolean usesSaves(OObject o) { return o != null && o.scriptList != null && SAVE_WORD.matcher(String.join("\n", o.scriptList)).find(); }

	/** The save functions in LiveCode for a save id */
	static String savesScript(String id) {
		return String.join("\n",
			"-- HyperZebra's save data for OpenXTalk (tools/oxt-export, SAVE-INSPECT-SPEC-ja.md §6): each slot an encoded array",
			"-- in the user's folder (HyperZebra Saves/" + id + "/<slot>.lcarray), written at once",
			"local sHzSave, sHzSlot, sHzLoaded",
			"function hzSaveFile pSlot",
			"  global gHzSaveFolder -- (another folder for the saves when set: checks)",
			"  put specialFolderPath(\"support\") & \"/HyperZebra Saves\" into tDir",
			"  if gHzSaveFolder is not empty then put gHzSaveFolder into tDir",
			"  if there is not a folder tDir then create folder tDir",
			"  put tDir & \"/" + id + "\" into tDir",
			"  if there is not a folder tDir then create folder tDir",
			"  return tDir & \"/\" & pSlot & \".lcarray\"",
			"end hzSaveFile",
			"on hzSaveLoad",
			"  if sHzSlot is empty then put \"1\" into sHzSlot",
			"  if sHzLoaded is true then exit hzSaveLoad",
			"  put empty into sHzSave",
			"  put URL (\"binfile:\" & hzSaveFile(sHzSlot)) into tData",
			"  if tData is not empty then put arrayDecode(tData) into sHzSave",
			"  put true into sHzLoaded",
			"end hzSaveLoad",
			"function savedValue pName",
			"  hzSaveLoad",
			"  return sHzSave[toLower(pName)]",
			"end savedValue",
			"on hzSetSavedValue pName, pValue",
			"  hzSaveLoad",
			"  if pValue is empty then",
			"    delete variable sHzSave[toLower(pName)]",
			"  else",
			"    put pValue into sHzSave[toLower(pName)]",
			"  end if",
			"  hzSaveGame",
			"end hzSetSavedValue",
			"on hzSaveGame",
			"  hzSaveLoad",
			"  put arrayEncode(sHzSave) into URL (\"binfile:\" & hzSaveFile(sHzSlot))",
			"end hzSaveGame",
			"function hzSaveData",
			"  hzSaveLoad",
			"  return sHzSave",
			"end hzSaveData",
			"on hzSetSaveData pData",
			"  hzSaveLoad",
			"  put pData into sHzSave",
			"  hzSaveGame",
			"end hzSetSaveData",
			"function hzSaveSlot",
			"  hzSaveLoad",
			"  return sHzSlot",
			"end hzSaveSlot",
			"on hzSetSaveSlot pSlot",
			"  hzSaveLoad",
			"  put pSlot into sHzSlot",
			"  put false into sHzLoaded",
			"end hzSetSaveSlot",
			"function hzSaveSlots",
			"  put hzSaveFile(\"x\") into tFile",
			"  set the itemDelimiter to \"/\"",
			"  delete the last item of tFile",
			"  put files(tFile) into tFiles",
			"  put empty into tOut",
			"  repeat for each line tLine in tFiles",
			"    if tLine ends with \".lcarray\" then put char 1 to -9 of tLine & return after tOut",
			"  end repeat",
			"  return char 1 to -2 of tOut",
			"end hzSaveSlots",
			"on hzDeleteSaveSlot pSlot",
			"  delete file hzSaveFile(pSlot)",
			"  if pSlot is sHzSlot then put false into sHzLoaded",
			"end hzDeleteSaveSlot",
			"on hzCopySaveSlot pFrom, pTo",
			"  hzSaveGame",
			"  put URL (\"binfile:\" & hzSaveFile(pFrom)) into URL (\"binfile:\" & hzSaveFile(pTo))",
			"  if pTo is sHzSlot then put false into sHzLoaded",
			"end hzCopySaveSlot");
	}

	/** Lines as a HyperTalk expression: "a" & return & "b", or empty */
	/** Whether the card's view follows this sprite (its spriteFollow: the name, or id n) */
	private static boolean followed(OCardBase owner, OSprite s) {
		String f = owner.spriteFollow;
		if (f == null || f.isEmpty()) return false;
		if (f.toLowerCase(java.util.Locale.ROOT).startsWith("id ")) return f.substring(3).trim().equals(Integer.toString(s.id));
		return !s.name.isEmpty() && s.name.equalsIgnoreCase(f.trim());
	}
	private static final java.util.regex.Pattern SHAKE_LINE = java.util.regex.Pattern.compile("(?im)^(\\s*)(shake\\s+(camera|card|cd)\\b|stop\\s+shaking\\s+(camera|card|cd)\\b)(.*)$");
	private static boolean shakes(OCardBase owner) {
		if (reads(owner, SHAKE_LINE) || owner.stack != null && reads(owner.stack, SHAKE_LINE)) return true;
		for (OObject p : owner.partsList) if (reads(p, SHAKE_LINE)) return true;
		for (OSprite sp : owner.sprites) if (reads(sp, SHAKE_LINE)) return true;
		return owner instanceof OCard cd && cd.bg != null && reads(cd.bg, SHAKE_LINE);
	}
	private static boolean reads(OObject o, java.util.regex.Pattern p) { return o != null && o.scriptList != null && p.matcher(String.join("\n", o.scriptList)).find(); }

	/**
	 * The camera in the loop: the view's scroll (the card's spriteScroll to start), after the followed sprite with the card's
	 * look-ahead, deadzone, lag (one step a 60th of a second) and bounds, and the shake's offset (a random one in the strength
	 * left: simpler than HyperZebra's smooth noise); every sprite's button placed at its stage place less the scroll
	 */
	/**
	 * At the start of a step with the camera: every sprite's stage place (from its button at first: the buttons stand at the
	 * stage places); a button its script moved since (its loc not where the camera put it) taken back to the stage
	 */
	private static java.util.List<String> syncLines(java.util.List<String> all) {
		return java.util.List.of(
			"  put " + literal(all) + " into tAll",
			"  repeat for each line tName in tAll",
			"    if sHzX[tName] is empty then",
			"      put item 1 of the loc of button tName into sHzX[tName]",
			"      put item 2 of the loc of button tName into sHzY[tName]",
			"    else if the loc of button tName is not sHzPut[tName] then",
			"      put item 1 of the loc of button tName + sHzOffX into sHzX[tName]",
			"      put item 2 of the loc of button tName + sHzOffY into sHzY[tName]",
			"    end if",
			"  end repeat");
	}

	private static java.util.List<String> cameraLines(OCardBase cd, String follow, double vx, double vy) {
		java.util.List<String> l = new java.util.ArrayList<>();
		l.add("  -- the camera (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1)");
		l.add("  if sHzCamX is empty then");
		l.add("    put " + OSprite.num(cd.spriteScrollX) + " into sHzCamX");
		l.add("    put " + OSprite.num(cd.spriteScrollY) + " into sHzCamY");
		l.add("  end if");
		if (follow != null) {
			double hw = cd.spriteDeadzoneW / 2, hh = cd.spriteDeadzoneH / 2;
			// the view: the whole card, or the part the card's spriteFollowRect names (tL, tT its top left)
			double[] fr = cd.spriteFollowRect;
			if (fr != null && fr[2] > fr[0] && fr[3] > fr[1]) {
				l.add("  put " + OSprite.num(fr[0]) + " into tL");
				l.add("  put " + OSprite.num(fr[1]) + " into tT");
				l.add("  put " + OSprite.num(fr[2] - fr[0]) + " into tW");
				l.add("  put " + OSprite.num(fr[3] - fr[1]) + " into tH");
			} else {
				l.add("  put 0 into tL");
				l.add("  put 0 into tT");
				l.add("  put the width of this card into tW");
				l.add("  put the height of this card into tH");
			}
			l.add("  put sHzX[\"" + follow + "\"] + " + OSprite.num(vx * cd.spriteLookAheadX) + " into tTX");
			l.add("  put sHzY[\"" + follow + "\"] + " + OSprite.num(vy * cd.spriteLookAheadY) + " into tTY");
			l.add("  put sHzCamX + tL + tW / 2 into tCX");
			l.add("  put sHzCamY + tT + tH / 2 into tCY");
			l.add("  if tTX > tCX + " + OSprite.num(hw) + " then put tTX - " + OSprite.num(hw) + " into tCX");
			l.add("  if tTX < tCX - " + OSprite.num(hw) + " then put tTX + " + OSprite.num(hw) + " into tCX");
			l.add("  if tTY > tCY + " + OSprite.num(hh) + " then put tTY - " + OSprite.num(hh) + " into tCY");
			l.add("  if tTY < tCY - " + OSprite.num(hh) + " then put tTY + " + OSprite.num(hh) + " into tCY");
			String k = OSprite.num(1 - cd.spriteFollowLag);
			l.add("  add (tCX - tL - tW / 2 - sHzCamX) * " + k + " to sHzCamX");
			l.add("  add (tCY - tT - tH / 2 - sHzCamY) * " + k + " to sHzCamY");
			double[] b = cd.spriteBounds;
			if (b != null) {
				l.add("  put max(" + OSprite.num(b[0]) + ", min(" + OSprite.num(b[2]) + " - tW, sHzCamX + tL)) - tL into sHzCamX");
				l.add("  put max(" + OSprite.num(b[1]) + ", min(" + OSprite.num(b[3]) + " - tH, sHzCamY + tT)) - tT into sHzCamY");
			}
		}
		l.add("  put 0 into tSX");
		l.add("  put 0 into tSY");
		l.add("  if sHzShakeEnd > the milliseconds then");
		l.add("    put (sHzShakeEnd - the milliseconds) / sHzShakeLen into tLeft");
		l.add("    put sHzShake * tLeft * tLeft into tS");
		l.add("    put tS * (random(2001) - 1001) / 1000 into tSX");
		l.add("    put tS * (random(2001) - 1001) / 1000 into tSY");
		l.add("  end if");
		l.add("  put sHzCamX - tSX into sHzOffX");
		l.add("  put sHzCamY - tSY into sHzOffY");
		l.add("  repeat for each line tName in tAll");
		l.add("    set the loc of button tName to round(sHzX[tName] - sHzOffX), round(sHzY[tName] - sHzOffY)");
		l.add("    put the loc of button tName into sHzPut[tName]");
		l.add("  end repeat");
		return l;
	}

	/**
	 * shake camera|card [strength] [for t seconds] … and stop shaking … in every script made hzShake strength, seconds (the
	 * card's loop shakes the sprites' buttons: SpriteExport.cameraLines); how many lines. Frequency and rotation are left out.
	 */
	static int shakesToScripts(OStack st) {
		int n = 0;
		java.util.List<OObject> all = new java.util.ArrayList<>();
		all.add(st);
		for (OCardBase o : owners(st)) { all.add(o); all.addAll(o.partsList); }
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			String text = String.join("\n", o.scriptList);
			java.util.regex.Matcher m = SHAKE_LINE.matcher(text);
			StringBuilder out = new StringBuilder();
			int k = 0;
			while (m.find()) {
				n++;
				String indent = m.group(1), rest = m.group(5) == null ? "" : m.group(5).trim();
				String call;
				if (m.group(2).toLowerCase(java.util.Locale.ROOT).startsWith("stop")) call = "hzShake 0, 0";
				else {
					java.util.regex.Matcher a = java.util.regex.Pattern.compile("(?i)^(.*?)(?:\\bfor\\b(.*?)(seconds?|secs?|ticks?)?)?\\s*(?:\\b(?:with|and)\\b.*)?$").matcher(rest);
					String strength = "8", seconds = "0.3";
					if (a.matches()) {
						if (!a.group(1).trim().isEmpty()) strength = a.group(1).trim();
						if (a.group(2) != null && !a.group(2).trim().isEmpty()) {
							seconds = a.group(2).trim();
							if (a.group(3) != null && a.group(3).toLowerCase(java.util.Locale.ROOT).startsWith("tick")) seconds = "(" + seconds + ") / 60";
						}
					}
					call = "hzShake " + strength + ", " + seconds;
				}
				out.append(text, k, m.start()).append(indent).append(call).append(" -- (").append(m.group(2).trim()).append(rest.isEmpty() ? "" : " " + rest).append(")");
				k = m.end();
			}
			if (k == 0) continue;
			out.append(text.substring(k));
			o.setScript(out.toString());
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		// (a card without the loop: the stack's hzShake does nothing, so its lines run)
		if (n > 0) {
			String old = st.scriptList == null ? "" : String.join("\n", st.scriptList);
			st.setScript(old + (old.isBlank() ? "" : "\n\n") + "on hzShake pStrength, pSeconds\n  -- (shake camera|card: only cards with sprites shake in OpenXTalk)\nend hzShake");
		}
		return n;
	}
	private static final java.util.regex.Pattern EMITTER_LINE = java.util.regex.Pattern.compile("(?im)^(\\s*)((?:emit\\s+\\S+\\s+from|(?:start|stop|spawn|create|delete|duplicate)\\s+(?:(?:card|cd|bkgnd|background|bg)\\s+)?emitter[23]d|set\\s+the\\s+\\w+\\s+of\\s+emitter3d)\\b.*)$");
	/**
	 * 3D particles (PARTICLE-3D-SPEC-ja.md §9): OpenXTalk's 3D has no emitters, so each 3D space's emitter3D nodes are taken out
	 * and the script of their card or background starts with a line naming each (-- emitter3D "Fire" (not converted)); the
	 * lines that use them are made comments by emittersToScripts. How many emitters.
	 */
	static int emitters3DOut(OStack st) {
		int n = 0;
		for (OCardBase o : owners(st)) {
			java.util.List<String> names = StackFormat.emitters3D(o);
			if (names.isEmpty()) continue;
			java.util.List<OShape> spaces = new java.util.ArrayList<>();
			if (o.world3d != null) spaces.add(o.world3d);
			if (o.shapeList != null) for (OShape sh : o.shapeList) if (sh != o.world3d) spaces.add(sh);
			for (OShape sh : spaces) {
				if (sh.scene3d == null) continue;
				java.util.List<ONode3D> gone = new java.util.ArrayList<>();
				synchronized (sh.scene3d) { for (ONode3D x : sh.scene3d.nodes) if (x.kind == ONode3D.EMITTER) gone.add(x); }
				for (ONode3D x : gone) sh.scene3d.removeNodeOnly(x);
			}
			StringBuilder head = new StringBuilder();
			for (String name : names) head.append("-- emitter3D \"").append(name).append("\" (not converted)\n");
			String script = o.scriptList == null ? "" : String.join("\n", o.scriptList);
			o.setScript(head + script);
			o.changed = true;
			n += names.size();
		}
		return n;
	}
	/**
	 * Particles (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §11): OpenXTalk has no emitters, so they are not carried; the emit,
	 * start/stop, spawn, create and delete emitter2D lines are made comments so the scripts still run; how many lines. The
	 * emitters themselves (kept in the cards' sprite layers) are dropped like the spawned sprites.
	 */
	static int emittersToScripts(OStack st) {
		int n = 0;
		java.util.List<OObject> all = new java.util.ArrayList<>();
		all.add(st);
		for (OCardBase o : owners(st)) {
			all.add(o); all.addAll(o.partsList);
			if (o.emitters != null && !o.emitters.isEmpty()) { o.emitters.clear(); o.changed = true; }
		}
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			String text = String.join("\n", o.scriptList);
			java.util.regex.Matcher m = EMITTER_LINE.matcher(text);
			StringBuilder out = new StringBuilder();
			int k = 0;
			while (m.find()) {
				n++;
				out.append(text, k, m.start()).append(m.group(1)).append("-- (particles are not carried to OpenXTalk) ").append(m.group(2));
				k = m.end();
			}
			if (k == 0) continue;
			out.append(text.substring(k));
			o.setScript(out.toString());
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		return n;
	}
	private static final String FIELD_REF = "((?:(?:card|cd|bkgnd|background|bg)\\s+)?(?:field|fld)\\s+(?:id\\s+)?(?:\"[^\"\\n]*\"|[^\\s,]+))";
	private static final java.util.regex.Pattern REVEAL_LINE = java.util.regex.Pattern.compile("(?im)^(\\s*)reveal\\s+" + FIELD_REF
		+ "(?:\\s+at\\s+([^\\s]+)\\s+chars?\\s+per\\s+second)?(?:\\s+from\\s+([^\\s]+))?[ \\t]*(--.*)?$");
	private static final java.util.regex.Pattern REVEAL_ALL = java.util.regex.Pattern.compile("(?im)^(\\s*)set\\s+the\\s+shownchars\\s+of\\s+" + FIELD_REF + "\\s+to\\s+-\\s*1[ \\t]*(--.*)?$");
	private static final java.util.regex.Pattern REVEALING = java.util.regex.Pattern.compile("(?i)\\bthe\\s+revealing\\s+of\\s+" + FIELD_REF);
	private static final java.util.regex.Pattern RUBY_TEXT_SET = java.util.regex.Pattern.compile("(?im)^(\\s*)set\\s+the\\s+rubytext\\s+of\\s+" + FIELD_REF + "\\s+to\\s+(.+)$");
	private static final java.util.regex.Pattern RUBY_OTHER = java.util.regex.Pattern.compile("(?im)^(\\s*)((?:set\\s+the\\s+(?:textruby|shownchars|revealspeed|revealpause|revealsound)\\b).*)$");
	/**
	 * The typewriter and ruby (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4-6.5) for OpenXTalk, whose fields have neither: reveal
	 * lines call hzReveal (a simple form: send … in adds one character at a time to the field's text, a longer wait after
	 * 。、!? and revealDone at the end), set the shownChars … to -1 calls hzRevealAll, the revealing of … is hzRevealing(),
	 * set the rubyText puts the base text alone (hzBaseText), the other ruby and reveal settings are made comments. The
	 * handlers go into the script of each card and background whose scripts (or their parts') use them. The rubies on the
	 * fields themselves stay behind: their base text goes out. How many lines were changed.
	 */
	static int revealsToScripts(OStack st) {
		int n = 0;
		for (OCardBase owner : owners(st)) {
			java.util.List<OObject> objs = new java.util.ArrayList<>();
			objs.add(owner); objs.addAll(owner.partsList);
			boolean uses = false;
			for (OObject o : objs) {
				int changed = rewriteReveals(o);
				if (changed == 0) continue;
				n += changed;
				uses = true;
			}
			if (!uses) continue;
			String own = owner.scriptList == null ? "" : String.join("\n", owner.scriptList);
			owner.setScript(own + (own.isEmpty() ? "" : "\n\n") + REVEAL_HANDLERS);
			owner.changed = true;
		}
		// the stack's own script (a talk window's handlers there: Hozuki Night): the handlers go into it
		int own = rewriteReveals(st);
		if (own > 0) {
			n += own;
			st.setScript(String.join("\n", st.scriptList) + "\n\n" + REVEAL_HANDLERS);
		}
		return n;
	}
	/** One script's typewriter and ruby lines rewritten (revealsToScripts); how many */
	private static int rewriteReveals(OObject o) {
		if (o.scriptList == null) return 0;
		String text = String.join("\n", o.scriptList), was = text;
		int[] count = {0};
		text = replaceAll(REVEAL_LINE, text, m -> { count[0]++; return m.group(1) + "hzReveal the long id of " + m.group(2) + ", " + (m.group(3) == null ? "0" : m.group(3)) + ", " + (m.group(4) == null ? "0" : m.group(4)) + (m.group(5) == null ? "" : " " + m.group(5)); });
		text = replaceAll(REVEAL_ALL, text, m -> { count[0]++; return m.group(1) + "hzRevealAll" + (m.group(3) == null ? "" : " " + m.group(3)); });
		text = replaceAll(REVEALING, text, m -> { count[0]++; return "hzRevealing()"; });
		text = replaceAll(RUBY_TEXT_SET, text, m -> { count[0]++; return m.group(1) + "set the text of " + m.group(2) + " to hzBaseText(" + m.group(3).trim() + ")"; });
		text = replaceAll(RUBY_OTHER, text, m -> { count[0]++; return m.group(1) + "-- (ruby and the typewriter's settings are not carried to OpenXTalk) " + m.group(2); });
		if (text.equals(was)) return 0;
		o.setScript(text);
		return count[0];
	}
	private static String replaceAll(java.util.regex.Pattern p, String text, java.util.function.Function<java.util.regex.Matcher, String> to) {
		java.util.regex.Matcher m = p.matcher(text);
		StringBuilder out = new StringBuilder();
		int k = 0;
		while (m.find()) { out.append(text, k, m.start()).append(to.apply(m)); k = m.end(); }
		if (k == 0) return text;
		return out.append(text.substring(k)).toString();
	}
	/** How many fields' texts have rubies (the base text alone goes to OpenXTalk) */
	static int rubyFields(OStack st) {
		int n = 0;
		for (OCardBase o : owners(st)) {
			for (OField f : o.fldList) if (Ruby.any(f.rubyList)) n++;
			if (o instanceof OCard c && c.bgfldList != null) for (OBgFieldData d : c.bgfldList) if (Ruby.any(d.rubyList)) n++;
		}
		return n;
	}
	static final String REVEAL_HANDLERS = String.join("\n",
		"-- the typewriter, carried from HyperZebra (reveal field … at n chars per second): one character at a time",
		"local sHzRevealFld, sHzRevealFull, sHzRevealAt, sHzRevealDelay",
		"on hzReveal pFld, pSpeed, pFrom",
		"  if pSpeed is not a number or pSpeed <= 0 then put 30 into pSpeed",
		"  if pFrom is not a number or pFrom < 0 then put 0 into pFrom",
		"  put pFld into sHzRevealFld",
		"  put the text of pFld into sHzRevealFull",
		"  put pFrom into sHzRevealAt",
		"  put max(1, round(1000 / pSpeed)) into sHzRevealDelay",
		"  set the text of pFld to char 1 to sHzRevealAt of sHzRevealFull",
		"  send \"hzRevealStep\" to me in 0 milliseconds",
		"end hzReveal",
		"on hzRevealStep",
		"  if sHzRevealFld is empty then exit hzRevealStep",
		"  add 1 to sHzRevealAt",
		"  set the text of sHzRevealFld to char 1 to sHzRevealAt of sHzRevealFull",
		"  if sHzRevealAt >= the number of chars of sHzRevealFull then",
		"    put sHzRevealFld into tFld",
		"    put empty into sHzRevealFld",
		"    dispatch \"revealDone\" to tFld -- (dispatch: no error when no script handles it, as in HyperZebra)",
		"    exit hzRevealStep",
		"  end if",
		"  put sHzRevealDelay into tWait",
		"  put char sHzRevealAt of sHzRevealFull into tChar",
		"  if tChar is among the chars of \"。！？!?…\" or tChar is return then add 300 to tWait",
		"  else if tChar is among the chars of \"、，,\" then add 100 to tWait",
		"  send \"hzRevealStep\" to me in tWait milliseconds",
		"end hzRevealStep",
		"on hzRevealAll",
		"  if sHzRevealFld is empty then exit hzRevealAll",
		"  put sHzRevealFld into tFld",
		"  put empty into sHzRevealFld",
		"  set the text of tFld to sHzRevealFull",
		"  dispatch \"revealDone\" to tFld",
		"end hzRevealAll",
		"function hzRevealing",
		"  return sHzRevealFld is not empty",
		"end hzRevealing",
		"-- the rubyText's notation (|漢字《かんじ》) as the base text alone: OpenXTalk's fields have no ruby",
		"function hzBaseText pText",
		"  replace \"|《\" with numToChar(1) in pText",
		"  put empty into tOut",
		"  put false into tIn",
		"  repeat for each char tChar in pText",
		"    if tIn then",
		// (a block: OpenXTalk gives the else on the next line to a one-line if before it)
		"      if tChar is \"》\" then",
		"        put false into tIn",
		"      end if",
		"    else if tChar is \"《\" then",
		"      put true into tIn",
		"    else if tChar is not \"|\" then",
		"      put tChar after tOut",
		"    end if",
		"  end repeat",
		"  replace numToChar(1) with \"《\" in tOut",
		"  return tOut",
		"end hzBaseText");

	private static java.util.List<OCardBase> owners(OStack st) {
		java.util.List<OCardBase> out = new java.util.ArrayList<>();
		if (st.bgCacheList != null) out.addAll(st.bgCacheList);
		if (st.cdCacheList != null) out.addAll(st.cdCacheList);
		return out;
	}

	private static String literal(java.util.List<String> lines) {
		if (lines.isEmpty()) return "empty";
		StringBuilder b = new StringBuilder();
		for (String l : lines) { if (b.length() > 0) b.append(" & return & "); b.append('"').append(l).append('"'); }
		return b.toString();
	}

	private static boolean handles(OObject o) {
		if (o == null || o.scriptList == null) return false;
		for (String line : o.scriptList) {
			String t = line.trim().toLowerCase(java.util.Locale.ROOT);
			if (t.startsWith("on stepframe") && (t.length() == 12 || !Character.isLetterOrDigit(t.charAt(12)))) return true;
		}
		return false;
	}
}
