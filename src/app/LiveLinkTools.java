import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import javax.swing.SwingUtilities;

/**
 * The tools an AI assistant's hz mcp hands over the live link (LiveLink, LIVE-LINK-SPEC-ja.md §5), done on the stack in front
 * of the card window, on the event thread. What they give is what hz mcp's own tools give (HzMcp's view of the stack: the
 * same keys, structure and problems), with "live": true.
 *
 * set_script and edit_script are a save in the Script Editor (as ScriptFolder brings in a file saved in another editor): the
 * code they replace goes into the editor's history, the object gets the script, the stack is marked as edited by the user
 * so that the autosave writes it (Can't Modify stacks too), an open tab shows the new text and the editor's status line says
 * who changed what. A script the user is editing and has not saved is never changed; Home is changed only if the user allows
 * it (as a stack changing Home's scripts is asked about); a newer HyperZebra's stack and a compiled AppleScript are never.
 *
 * run_handler and evaluate run on the app's script thread (LiveRun), after the user has allowed the assistant to run things in
 * that stack (asked once a session per assistant and stack): what they change is the user's own play, saved by the app as
 * that is; the reply is hz mcp's own run's.
 *
 * The authoring tools (new_card, delete_card, new_part, delete_part, set_properties, import_media, import_package, the 3D tools, set_shader3d;
 * §5.2) make hz mcp's own changes (HzMcpAuthoring, live) on the event thread, after the user has allowed the assistant to
 * change that stack (asked once a session per assistant and stack) and the stack's file was copied into Stack Backups (once a
 * session): the card window and the info window show it at once, a change to the card shown or its background is a step of
 * Edit ▸ Undo as the IDE's own edit is, and the autosave writes it as the user's own edits. Can't Modify stacks are refused.
 */
final class LiveLinkTools {
	private LiveLinkTools() {}

	/** Work on the event thread that may fail with a message for the assistant */
	interface Work<T> { T run() throws HzMcp.ToolError; }

	/** A tool's MCP result (content, isError); owner: the connection it came on (a run's cancel goes by it) */
	static Map<String, Object> call(Object owner, String requester, String name, Map<String, Object> a) {
		return call(owner, requester, name, a, null);
	}

	/** The call being done on this thread was given up (hz mcp stopped waiting, or its client cancelled): null for none */
	private static final ThreadLocal<java.util.function.BooleanSupplier> GIVEN_UP = new ThreadLocal<>();

	/** As call; given up says whether the call was given up meanwhile: after the user answers a question it then does nothing */
	static Map<String, Object> call(Object owner, String requester, String name, Map<String, Object> a, java.util.function.BooleanSupplier givenUp) {
		HzMcp.Reply r;
		GIVEN_UP.set(givenUp);
		try {
			r = tool(owner, requester, name, a == null ? new LinkedHashMap<>() : a);
		} catch (HzMcp.ToolError e) {
			r = new HzMcp.Reply().text(e.getMessage());
			r.error = true;
		} catch (RuntimeException e) {
			e.printStackTrace();
			r = new HzMcp.Reply().text("HyperZebra failed: " + e);
			r.error = true;
		} finally {
			GIVEN_UP.remove();
		}
		return r.toMap();
	}

	/** The user's answer to a question asked for this call (Sandbox); a call given up while the user was asked does nothing
	 *  more, whatever the answer (LIVE-LINK-SPEC-ja.md §3) */
	private static boolean answered(boolean allowed) throws HzMcp.ToolError {
		java.util.function.BooleanSupplier g = GIVEN_UP.get();
		if (g != null && g.getAsBoolean()) throw new HzMcp.ToolError("Cancelled while HyperZebra was asking the user: nothing was done.");
		return allowed;
	}

	/** hello's answer: the app, and the stack the user has in front (null: none) */
	static Map<String, Object> helloResult(String requester) {
		Map<String, Object> m = LspJson.obj("app", "HyperZebra", "version", HZ.longVersion, "protocol", LiveLink.PROTOCOL);
		try {
			m.put("stack", onEdt(() -> {
				OStack st = front();
				if (st == null) return null;
				Map<String, Object> s = LspJson.obj("name", st.name, "path", fileOf(st).getPath(), "cards", st.cardIdList.size());
				s.put("currentCard", HzMcp.viewOf(st, fileOf(st)).cardHead(st.curCard));
				return s;
			}));
		} catch (HzMcp.ToolError e) {
			m.put("stack", null);
		}
		SwingUtilities.invokeLater(() -> notice(International.t("{0} is connected: it can read and change this stack's scripts (Script Editor ▸ File ▸ Allow AI Assistant Connections)", requester)));
		return m;
	}

	static void disconnected(String requester) {
		SwingUtilities.invokeLater(() -> notice(International.t("{0} is no longer connected", requester)));
	}

	private static HzMcp.Reply tool(Object owner, String requester, String name, Map<String, Object> a) throws HzMcp.ToolError {
		switch (name) {
			case "run_handler":
			case "evaluate":
				return run(owner, requester, name, a);
			case "run_script": return runScript(owner, requester, a);
			case "click": case "double_click": case "drag": return pointer(owner, requester, name, a);
			case "type_text": case "press_keys": return keys(owner, requester, name, a);
			case "play": return play(owner, requester, a, null);
			case "debug_run": case "profile": return watched(owner, requester, name, a);
			case "search_scripts": case "check_scripts": return scripts(name, a);
			case "save_stack": return save(a);
			case "reset_stack": return reset(requester, a);
			case "godot_import": return godotImport(requester, a);
			case "open_stack": return openStack(requester, a);
			case "new_stack": return newStack(requester, a);
			case "copy_stack": return copyStack();
			case "front_stack": return frontStack();
			case "new_card": return newCard(requester, a);
			case "delete_card": return deleteCard(requester, a);
			case "new_part": return newPart(requester, a);
			case "delete_part": return deletePart(requester, a);
			case "set_properties": return setProperties(requester, a);
			case "import_media": return importMedia(requester, a);
			case "import_package": return importPackage(requester, a);
			case "copy_part": case "copy_card": case "move_card": case "set_layer": case "set_timeline": case "set_behavior": case "paint":
				return edit(requester, name, a);
			case "list_media": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpMedia.list(view(), stackInFront(), a))));
			case "get_save_data": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpSaves.get(stackInFront(), a))));
			case "get_user_focus": return new HzMcp.Reply().json(onEdt(LiveLinkTools::userFocus));
			case "get_app_errors": return new HzMcp.Reply().json(onEdt(() -> appErrors(a)));
			case "check_access": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpAccess.check(view(), stackInFront(), a))));
			case "get_text": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpText.getText(view(), stackInFront(), a))));
			case "export_media": {
				HzMcpMedia.Source src = onEdt(() -> HzMcpMedia.source(view(), stackInFront(), a));
				return new HzMcp.Reply().json(live(HzMcpMedia.write(src, a)));
			}
			case "delete_media": case "rename_media": case "set_text_style": case "replace_text": return textOrMedia(requester, name, a);
			case "sort_cards": case "mark_cards": return sortOrMark(owner, requester, name, a);
			case "get_translations": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpLanguages.get(view(), stackInFront(), a))));
			case "set_translations": case "add_extension": case "remove_extension": return stackFiles(requester, name, a);
			case "get_stack_settings": return new HzMcp.Reply().json(onEdt(() -> {
				File f = settingsFile(stackInFront());
				Map<String, Object> m = HzMcpSettings.describe(f, f == null ? null : AppSettings.of(f));
				if (!AppSettings.kept()) m.put("note", "This HyperZebra keeps no settings (it runs with -Dhz.launcher=false)");
				return live(m);
			}));
			case "set_stack_settings": return stackSettings(requester, a);
			case "list_extensions": {
				Map<String, Object> plain = new LinkedHashMap<>(a);
				String words = HzMcp.str(plain, "search");
				plain.remove("search");
				Map<String, Object> m = onEdt(() -> live(HzMcpExtensions.list(stackInFront(), plain)));
				if (words != null) m.putAll(HzMcpExtensions.search(words)); // (the registries over the network: off the event thread)
				return new HzMcp.Reply().json(m);
			}
			case "install_extension": return installExtension(requester, a);
			case "update_extensions": {
				Map<String, Object> m = stackFilesMap(requester, name, a);
				if (HzMcp.bool(a, "registry", false)) { // (the registries over the network: off the event thread)
					List<StackExtensions.Declared> declared = onEdt(() -> StackExtensions.declared(stackInFront()));
					m.putAll(HzMcpExtensions.newerInRegistries(declared, HzMcp.str(a, "id")));
				}
				return new HzMcp.Reply().json(m);
			}
			case "get_timeline": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpEdits.getTimeline(view(), stackInFront(), a))));
			case "get_menus": return new HzMcp.Reply().json(onEdt(() -> { stackInFront(); return live(LspJson.obj("menus", HzMcpMenus.read())); }));
			case "make_model3d": case "make_emitter3d": case "build_scene3d": return make3D(requester, name, a);
			case "set_node3d": return setNode3D(requester, a);
			case "set_shader3d": return setShader3D(requester, a);
			case "get_scene3d": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcp3D.scene(stackInFront(), a))));
			case "list_shaders3d": return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpShaders.list(stackInFront()))));
			case "describe_shader3d": {
				String n = HzMcp.need(a, "name");
				return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpShaders.describe(stackInFront(), n))));
			}
			case "get_stack": {
				int offset = Math.max(0, HzMcp.num(a, "card_offset", 0)), limit = Math.max(0, HzMcp.num(a, "card_limit", 200));
				boolean parts = HzMcp.bool(a, "include_parts", true);
				return new HzMcp.Reply().json(onEdt(() -> live(view().structure(offset, limit, parts))));
			}
			case "get_card": {
				String card = HzMcp.str(a, "card");
				int maxText = HzMcp.num(a, "max_text", 2000);
				return new HzMcp.Reply().json(onEdt(() -> {
					HzMcp v = view();
					OCard cd = card == null || card.isBlank() ? front().curCard : v.cardOf(card);
					return live(v.cardDetail(cd, maxText));
				}));
			}
			case "list_scripts": {
				String within = HzMcp.str(a, "within");
				return new HzMcp.Reply().json(onEdt(() -> {
					HzMcp v = view();
					Map<String, Object> m = live(v.scriptList(within == null || within.isBlank() ? null : v.objectOf(within)));
					m.remove("unsavedChanges"); // (hz mcp's own: none here, the app saves the stack)
					List<Object> editing = new ArrayList<>();
					for (ScriptArea area : ScriptEditor.openAreas())
						if (!area.saved && area.object != null && HzMcp.key(area.object) != null) editing.add(HzMcp.key(area.object));
					if (!editing.isEmpty()) m.put("editorHasUnsavedEdits", editing);
					return m;
				}));
			}
			case "get_script": {
				String ref = HzMcp.need(a, "object");
				boolean numbers = HzMcp.bool(a, "line_numbers", false);
				Object[] got = onEdt(() -> {
					HzMcp v = view();
					OObject obj = v.objectOf(ref);
					String text = HzMcp.scriptText(obj);
					Map<String, Object> m = live(v.objectHead(obj));
					m.put("lines", text.isEmpty() ? 0 : text.split("\n", -1).length);
					ScriptArea area = ScriptEditor.areaFor(obj);
					if (area != null && !area.saved) {
						m.put("editorHasUnsavedEdits", true);
						m.put("note", "The user is editing this script in the Script Editor and has not saved it: this is the saved script");
					}
					return new Object[] {m, text};
				});
				@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) got[0];
				String text = (String) got[1];
				HzMcp.Reply r = new HzMcp.Reply().json(m);
				if (numbers) {
					StringBuilder b = new StringBuilder();
					String[] lines = text.split("\n", -1);
					for (int i = 0; i < lines.length; i++) b.append(String.format(Locale.ROOT, "%4d  ", i + 1)).append(lines[i]).append('\n');
					r.text(b.toString());
				} else r.text(text);
				return r;
			}
			case "set_script": {
				String ref = HzMcp.need(a, "object");
				String script = a.get("script") instanceof String ? (String) a.get("script") : null;
				if (script == null) throw new HzMcp.ToolError("set_script needs \"script\" (the whole new script; empty to remove it)");
				boolean show = HzMcp.bool(a, "show", true);
				return new HzMcp.Reply().json(onEdt(() -> {
					HzMcp v = view();
					return setScript(requester, v, v.objectOf(ref), HzMcp.normalize(script), show);
				}));
			}
			case "edit_script": {
				String ref = HzMcp.need(a, "object");
				String oldText = a.get("old_text") instanceof String ? HzMcp.normalize((String) a.get("old_text")) : null;
				String newText = a.get("new_text") instanceof String ? HzMcp.normalize((String) a.get("new_text")) : null;
				if (oldText == null || oldText.isEmpty() || newText == null) throw new HzMcp.ToolError("edit_script needs \"old_text\" (not empty) and \"new_text\"");
				boolean all = HzMcp.bool(a, "replace_all", false), show = HzMcp.bool(a, "show", true);
				return new HzMcp.Reply().json(onEdt(() -> {
					HzMcp v = view();
					OObject obj = v.objectOf(ref);
					String text = HzMcp.scriptText(obj);
					int count = 0;
					for (int at = text.indexOf(oldText); at >= 0; at = text.indexOf(oldText, at + oldText.length())) count++;
					if (count == 0) throw new HzMcp.ToolError("old_text is not in the script of " + v.label(obj) + " (get_script shows it as it is now)");
					if (count > 1 && !all) throw new HzMcp.ToolError("old_text is " + count + " times in the script of " + v.label(obj) + ": give more lines around it, or replace_all: true");
					String changed = all ? text.replace(oldText, newText) : text.substring(0, text.indexOf(oldText)) + newText + text.substring(text.indexOf(oldText) + oldText.length());
					Map<String, Object> m = setScript(requester, v, obj, changed, show);
					m.put("replaced", count);
					return m;
				}));
			}
			case "rename_symbol": {
				boolean show = HzMcp.bool(a, "show", false);
				return new HzMcp.Reply().json(onEdt(() -> {
					OStack st = stackInFront();
					HzMcp v = view();
					HzMcpHistory.Check check = obj -> {
						ScriptArea area = ScriptEditor.areaFor(obj);
						if (area != null && area.isEditable() && !area.saved)
							throw new HzMcp.ToolError("The user is editing the script of " + v.label(obj) + " in the Script Editor and has not saved it: ask them to save or "
								+ "discard their changes first (nothing was renamed)");
					};
					// the scripts changed: one record in the history, as a Save All (taken back together)
					ScriptHistory.beginBatch();
					Map<String, Object> m;
					try { m = HzMcpRename.rename(v, st, a, check, (obj, text) -> setScript(requester, v, obj, text, show)); }
					finally {
						ScriptHistory.endBatch();
						ScriptEditor ed = st.scriptEditor;
						if (ed != null && ed.historyWindow != null) ed.historyWindow.refresh();
					}
					if (!m.containsKey("dryRun") && ((Number) m.get("count")).intValue() > 0)
						m.put("note", "Renamed in the stack open in HyperZebra, as one save in its Script Editor: it runs from now on, the app saves it, and the user can take the whole rename back in File ▸ Changes and History….");
					return live(m);
				}));
			}
			case "get_script_history": {
				// the app's own history: what the user sees in File ▸ Changes and History…
				String ref = HzMcp.str(a, "object");
				return onEdt(() -> {
					OStack st = front();
					if (st == null) throw noStack();
					HzMcp v = view();
					ScriptHistory h = ScriptHistory.of(st);
					if (ref == null || ref.isBlank()) return a.get("save_id") != null ? HzMcpHistory.oneSave(h, a, st) : HzMcpHistory.saves(h, a, st);
					HzMcpHistory.Script sc = HzMcpHistory.script(v, h, ref);
					ScriptArea area = sc.obj() == null ? null : ScriptEditor.areaFor(sc.obj());
					Map<String, Object> more = area != null && area.isEditable() && !area.saved
						? LspJson.obj("editing", true, "editingNote", "The user has unsaved edits of this script in the Script Editor (not in the history until they save)")
						: null;
					return HzMcpHistory.versions(h, sc, a, more);
				});
			}
			case "restore_script": {
				boolean show = HzMcp.bool(a, "show", a.get("save_id") == null);
				return new HzMcp.Reply().json(onEdt(() -> {
					OStack st = front();
					if (st == null) throw noStack();
					HzMcp v = view();
					ScriptHistory h = ScriptHistory.of(st);
					HzMcpHistory.Check check = obj -> {
						ScriptArea area = ScriptEditor.areaFor(obj);
						if (area != null && area.isEditable() && !area.saved)
							throw new HzMcp.ToolError("The user is editing the script of " + v.label(obj) + " in the Script Editor and has not saved it: ask them to save or "
								+ "discard their changes first (nothing was put back)");
					};
					// a save's scripts: one record in the history, as a Save All (taken back together)
					boolean batch = a.get("save_id") != null;
					if (batch) ScriptHistory.beginBatch();
					Map<String, Object> m;
					try { m = HzMcpHistory.restore(v, st, h, a, check, (obj, text) -> setScript(requester, v, obj, text, show)); }
					finally {
						if (batch) {
							ScriptHistory.endBatch();
							// (the save is in the history only now: an open Changes and History window shows it, as after Save All)
							ScriptEditor ed = st.scriptEditor;
							if (ed != null && ed.historyWindow != null) ed.historyWindow.refresh();
						}
					}
					m.remove("note");
					m.put("note", "Put back in the stack open in HyperZebra, as a save in its Script Editor: it runs from now on, the app saves it, and the restore is in the history too (so it can be taken back).");
					return m;
				}));
			}
			case "go_card": return goCard(owner, requester, a, HzMcp.need(a, "card"));
			case "screenshot": {
				String card = HzMcp.str(a, "card");
				if (card != null && !card.isBlank()) {
					Map<String, Object> go = new LinkedHashMap<>(a);
					go.remove("screenshot");
					HzMcp.Reply went = goCard(owner, requester, go, card);
					if (went.error) return went;
				}
				int scale = Math.max(1, Math.min(4, HzMcp.num(a, "scale", 1)));
				// the card's 3D space from another place: drawn apart (the user's camera does not move)
				boolean view = a.get("view") instanceof String vw && !vw.isBlank() && !vw.equals("camera");
				Object[] got = onEdt(() -> {
					OStack st = front();
					if (st == null) throw noStack();
					Map<String, Object> m = live(HzMcp.viewOf(st, fileOf(st)).cardHead(st.curCard));
					m.put("size", List.of(st.width, st.height));
					if (scale > 1) m.put("scale", scale);
					return new Object[] {m, view ? HzMcp3D.view(st, a, scale) : cardPicture(st, scale)};
				});
				@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) got[0];
				String shown = onEdt(International::language);
				if (a.get("language") instanceof String l && !l.isBlank() && !International.normalize(l).equals(shown))
					m.put("languageNote", "The card window shows the user's language (" + shown + "), as here: language draws another only on hz mcp's working copy (detach_app)");
				return new HzMcp.Reply().json(m).image((byte[]) got[1]);
			}
			default:
				throw new HzMcp.ToolError(name + " is not done on the stack open in HyperZebra: detach_app to work on hz mcp's working copy");
		}
	}

	// ------------------------------------------------------------------------------------------------ scripts

	private static Map<String, Object> setScript(String requester, HzMcp v, OObject obj, String text, boolean show) throws HzMcp.ToolError {
		OStack st = front();
		String k = HzMcp.key(obj);
		if (k == null) {
			if (obj.spawned) throw new HzMcp.ToolError(v.label(obj) + " was spawned by the running stack and goes when the card is left");
			throw new HzMcp.ToolError(v.label(obj) + " cannot have a script kept in the stack");
		}
		if (st.tooNew != null) throw new HzMcp.ToolError("Not changed: " + st.tooNew + " HyperZebra does not write it.");
		if (obj.osaScript != null) throw new HzMcp.ToolError(v.label(obj) + " has a compiled AppleScript, not a HyperZebraTalk script: it is not changed here");
		ScriptArea area = ScriptEditor.areaFor(obj);
		if (area != null && area.isEditable() && !area.saved)
			throw new HzMcp.ToolError("The user is editing the script of " + v.label(obj) + " in the Script Editor and has not saved it: ask them to save or "
				+ "discard their changes first (their edits are not overwritten)");
		String label = ScriptHistory.labelOf(obj);
		if (isHome(st) && !answered(Sandbox.allowStackChange(requester, Sandbox.CHANGE_SCRIPTS, Sandbox.HOME_REQUESTER, label)))
			throw new HzMcp.ToolError("The user did not allow changing the Home stack's scripts (they run in every stack)");
		String was = ScriptHistory.savedText(obj);
		boolean changed = !text.equals(HzMcp.scriptText(obj));
		if (changed) {
			// as a save in the Script Editor (ScriptEditor.saveScript, ScriptFolder.importText)
			ScriptHistory.recordSave(st, obj, was, text);
			if (obj instanceof OPanel p) p.setScript(text); else obj.setScript(text);
			st.userEdited = true; // (the autosave writes it, a stack that can't be modified too: the user allowed this)
			ScriptFolder.scriptSaved(obj);
			RunningObjectsPane.scriptSaved(obj);
			DialogueFlowWindow.scriptSaved();
		}
		if (area != null) {
			if (changed) {
				area.replaceAllText(text);
				area.tookScript();
				area.savedScript();
				area.setRuntimeError(-1, null);
				area.refreshRunWarnings();
			}
		} else if (show) {
			area = ScriptEditor.openIn(PCARD.pc, obj, -1, false, true, false); // (in the preview tab; the user's window keeps the focus)
		}
		ScriptEditor editor = st.scriptEditor;
		if (editor != null) {
			editor.scriptsChanged(true);
			if (editor.historyWindow != null) editor.historyWindow.refresh();
			if (changed) editor.notice(International.t("{0} changed the script of {1} (File ▸ Changes and History… takes it back)", requester, label));
		}
		Map<String, Object> m = live(v.objectHead(obj));
		m.put("lines", text.isEmpty() ? 0 : text.split("\n", -1).length);
		m.put("problems", v.lint(obj, text));
		m.put("changed", changed);
		m.put("shown", area != null);
		m.put("note", changed ? "Changed in the stack open in HyperZebra, as a save in its Script Editor: it runs from now on, the app saves it, the user can take it back in the Script Editor's history."
			: "The script was already this.");
		return m;
	}

	/** Whether the stack is the Home stack (its scripts run in every stack) */
	private static boolean isHome(OStack st) {
		File f = st.file != null ? st.file : st.path == null || st.path.isEmpty() ? null : new File(st.path);
		try { return f != null && Sandbox.HOME_REQUESTER.equals(Sandbox.stackRequester(f)); }
		catch (RuntimeException e) { return false; }
	}

	// ------------------------------------------------------------------------------------------------ runs

	/** run_handler, evaluate: on the script thread (LiveRun), as hz mcp's own runs; the user is asked first, once a session */
	private static HzMcp.Reply run(Object owner, String requester, String name, Map<String, Object> a) throws HzMcp.ToolError {
		boolean evaluate = name.equals("evaluate");
		Prepared p = prepare(v -> evaluate ? v.evaluateWork(a) : v.handlerWork(a));
		String what = evaluate ? HzMcp.str(a, "expression") : HzMcp.str(a, "message");
		String notice = evaluate ? International.t("{0} evaluated {1}", requester, shorten(what)) : International.t("{0} ran {1}", requester, shorten(what));
		return runLive(owner, requester, a, p, List.of(p.work), notice, null);
	}

	/**
	 * debug_run, profile: a run (profile: or seconds of play) on the script thread as run_handler's, watched as it goes
	 * (HzMcpDebug: breakpoints, the trace, the times) from its start to its end; the user is asked first as for the runs
	 */
	private static HzMcp.Reply watched(Object owner, String requester, String name, Map<String, Object> a) throws HzMcp.ToolError {
		if (name.equals("profile") && a.get("seconds") != null) {
			HzMcpDebug.Watch w = onEdt(() -> HzMcpDebug.forTool(view(), name, a));
			try { return play(owner, requester, a, w); }
			finally { w.disarm(); }
		}
		Prepared p = prepare(v -> HzMcpDebug.work(v, a));
		HzMcpDebug.Watch w = onEdt(() -> HzMcpDebug.forTool(p.v, name, a));
		String what = HzMcp.str(a, "message") != null ? HzMcp.str(a, "message") : HzMcp.str(a, "expression") != null ? HzMcp.str(a, "expression") : HzMcp.str(a, "script");
		try {
			allowRun(requester, p.label);
			double seconds = a.get("timeout") instanceof Number n ? n.doubleValue() : 30;
			long limit = Math.round(Math.max(0.1, Math.min(570, Double.isNaN(seconds) ? 30 : seconds)) * 1000);
			List<String[]> replies = new ArrayList<>();
			HzMcp.replies(a, replies);
			LiveRun r = LiveRun.run(owner, replies, limit, List.of(w.around(p.work)));
			if (w.stoppedAsAsked()) r.endedAsAsked = true;
			return runReply(a, p.v, r, r.started() ? International.t("{0} ran {1}", requester, shorten(what)) : null, w::report);
		} finally { w.disarm(); }
	}

	/** The view of the stack in front, its label for the user, a work made from the view (on the event thread) */
	private record Prepared(HzMcp v, String label, CliSession.ScriptWork work) {}
	private interface WorkOf { CliSession.ScriptWork of(HzMcp v) throws HzMcp.ToolError; }
	private static Prepared prepare(WorkOf w) throws HzMcp.ToolError {
		return onEdt(() -> {
			HzMcp v = view();
			return new Prepared(v, stackLabel(front()), w == null ? null : w.of(v));
		});
	}

	/**
	 * A run on the app's script thread (LiveRun) for a tool: the user asked first (once a session per assistant and stack),
	 * then the works in turn under the time limit, the reply as hz mcp's own run's (more: what the tool adds to it), the
	 * card's picture with screenshot: true, the notice in the Script Editor's status line
	 */
	private static HzMcp.Reply runLive(Object owner, String requester, Map<String, Object> a, Prepared p, List<CliSession.ScriptWork> works,
			String notice, java.util.function.Consumer<Map<String, Object>> more) throws HzMcp.ToolError {
		allowRun(requester, p.label);
		double seconds = a.get("timeout") instanceof Number n ? n.doubleValue() : 30;
		long limit = Math.round(Math.max(0.1, Math.min(570, Double.isNaN(seconds) ? 30 : seconds)) * 1000);
		List<String[]> replies = new ArrayList<>();
		HzMcp.replies(a, replies);
		LiveRun r = LiveRun.run(owner, replies, limit, works);
		return runReply(a, p.v, r, r.started() ? notice : null, more);
	}

	/** Refused unless the user lets the assistant run things in the stack (asked once a session per assistant and stack) */
	private static void allowRun(String requester, String label) throws HzMcp.ToolError {
		if (!answered(Sandbox.allowAiRun(requester, label)))
			throw new HzMcp.ToolError("The user did not allow " + requester + " to run handlers and expressions in " + label
				+ " (asked once a session; go_card, the input tools and play run the stack's handlers too): get_script, set_script and the other tools still work");
	}

	/** A run's reply, as hz mcp's own runs give it */
	private static HzMcp.Reply runReply(Map<String, Object> a, HzMcp v, LiveRun r, String notice, java.util.function.Consumer<Map<String, Object>> more) throws HzMcp.ToolError {
		boolean picture = HzMcp.bool(a, "screenshot", false);
		int scale = Math.max(1, Math.min(4, HzMcp.num(a, "scale", 1)));
		Object[] out = onEdt(() -> {
			CliSession.Outcome o = r.outcome();
			Map<String, Object> m = live(v.runResult(o, more, r.output(), r.warned(), r.dialogs(), HZ.stack()));
			if (notice != null) notice(notice);
			byte[] png = null;
			OStack st = front();
			if (picture && st != null) png = cardPicture(st, scale);
			return new Object[] {m, png, o.ok()};
		});
		@SuppressWarnings("unchecked") Map<String, Object> m = (Map<String, Object>) out[0];
		HzMcp.Reply reply = new HzMcp.Reply().json(m);
		reply.error = !(Boolean) out[2];
		if (out[1] != null) reply.image((byte[]) out[1]);
		return reply;
	}

	/** A script or an expression as the status line names it: one line, at most 60 characters */
	private static String shorten(String what) {
		String shown = what == null ? "" : what.trim().replaceAll("\\s+", " ");
		return shown.length() > 60 ? shown.substring(0, 59) + "…" : shown;
	}

	/** run_script: the statements, as the message box would run them (hz mcp's own run_script's work) */
	private static HzMcp.Reply runScript(Object owner, String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String script = HzMcp.need(a, "script");
		Prepared p = prepare(v -> memData -> HzCli.scriptValue(script, memData));
		return runLive(owner, requester, a, p, List.of(p.work), International.t("{0} ran {1}", requester, shorten(script)), null);
	}

	/** The stack as the user is asked about it: its name (Home: Sandbox.HOME_REQUESTER) */
	private static String stackLabel(OStack st) {
		if (isHome(st)) return Sandbox.HOME_REQUESTER;
		return st.name == null || st.name.isEmpty() ? fileOf(st).getName() : st.name;
	}

	// ------------------------------------------------------------------------------------------------ authoring (§5.2)

	/** One authoring tool's change, made on the event thread on the stack in front */
	private static final class Edit {
		final String requester;
		HzMcp v;
		OStack st;
		HzMcpAuthoring au;
		/** The card or background it changed (null: the stack's, or cards): the card window is built again when it is shown */
		OCardBase owner;
		/** Why Edit ▸ Undo does not take it back, when the tool knows (null: it may) */
		String noUndo;
		/** No step of Edit ▸ Undo at all, though parts of the card shown changed: they follow a change outside it (a renamed
		 *  icon's buttons), and taking them back alone would leave them pointing at what is no longer there */
		boolean outsideUndo;
		/** The line for the Script Editor's status line (null: none) */
		String notice;
		/** Nothing was changed (a shader with an error, no property set) */
		boolean unchanged;
		/** The card window is built again afterwards (false: the change draws itself, a shader) */
		boolean refresh = true;
		Edit(String requester) { this.requester = requester; }
	}

	/** The change itself, on the event thread; its reply (hz mcp's own tool's) */
	private interface Change { Map<String, Object> make(Edit e) throws HzMcp.ToolError; }
	/** On the event thread before the Undo snapshot is taken */
	private interface Ready { void ready(Edit e) throws HzMcp.ToolError; }

	/** The stacks copied into Stack Backups this session before an AI assistant first changed them (by their file; null: nothing to copy) */
	private static final Map<String, File> BACKED_UP = new HashMap<>();

	private static Map<String, Object> author(String requester, Change change) throws HzMcp.ToolError {
		return author(requester, null, null, change);
	}

	/**
	 * An authoring tool on the stack in front: refused on a stack that can't be modified; the user asked (once a session per
	 * assistant and stack); the stack's file copied first (once a session); then first (off the event thread: leaving the card
	 * shown) and the change on the event thread, under Edit ▸ Undo, the card window built again, the user's edit marked for the
	 * autosave, the Script Editor's status line told. The reply with "live", "undo" (and "undoNote" when false), "backup" once.
	 */
	private static Map<String, Object> author(String requester, Work<Void> first, Ready ready, Change change) throws HzMcp.ToolError {
		Object[] got = onEdt(() -> {
			OStack st = stackInFront();
			refuseUnchangeable(st);
			return new Object[] {st, stackLabel(st), StackBackup.sourceOf(st)};
		});
		OStack st = (OStack) got[0];
		String label = (String) got[1];
		if (!answered(Sandbox.allowAiEdit(requester, label)))
			throw new HzMcp.ToolError("The user did not allow " + requester + " to change the cards and parts of " + label
				+ " (asked once a session): reading it, set_script and runs work as before");
		File backup = backUp((File) got[2], requester);
		if (first != null) first.run();
		Edit e = new Edit(requester);
		Map<String, Object> m = onEdt(() -> {
			if (front() != st) throw new HzMcp.ToolError("The stack in front of HyperZebra's card window changed meanwhile: nothing was changed (get_stack reads the one in front now)");
			refuseUnchangeable(st);
			e.st = st;
			e.v = view();
			e.au = new HzMcpAuthoring(true);
			if (ready != null) ready.ready(e);
			AuthoringUndo h = AuthoringUndo.current();
			Object top = h == null ? null : h.newest();
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			Map<String, Object> r = null;
			try { r = change.make(e); }
			finally {
				if (!e.outsideUndo) AuthoringUndo.commit(before);
				boolean stepped = h != null && h.newest() != null && h.newest() != top;
				if (r == null) { if (stepped) AuthoringUndoView.refresh(null); }
				else if (!e.unchanged) {
					st.changed = true;
					st.userEdited = true; // (the autosave writes it, as the user's own edit)
					if (e.refresh && (e.owner == null || shown(e.owner, st))) AuthoringUndoView.refresh(null);
					if (e.notice != null) notice(e.notice);
					r = live(r);
					r.put("undo", stepped);
					if (!stepped) r.put("undoNote", undoNote(e, st));
				} else r = live(r);
			}
			return r;
		});
		if (backup != null) m.put("backup", backup.getPath());
		return m;
	}

	/** A newer HyperZebra's stack and a stack that can't be modified are not changed by the authoring tools */
	private static void refuseUnchangeable(OStack st) throws HzMcp.ToolError {
		if (st.tooNew != null) throw new HzMcp.ToolError("Not changed: " + st.tooNew + " HyperZebra does not write it.");
		if (st.cantModify) throw new HzMcp.ToolError("The stack's cantModify is true (the user protects it from changes): it is not changed here. "
			+ "If the user wants it changed, they turn that off themselves (Protect Stack…).");
	}

	/** The card or background is the card shown or its background */
	private static boolean shown(OCardBase owner, OStack st) {
		return owner == st.curCard || st.curCard != null && owner == st.curCard.getBg();
	}

	private static String undoNote(Edit e, OStack st) {
		String why = e.noUndo != null ? e.noUndo
			: e.owner != null && !shown(e.owner, st) ? "it was not on the card shown or its background (Edit ▸ Undo keeps the edits of the card shown, as for the user's own)"
			: "Edit ▸ Undo does not keep this kind of change (the names of cards, backgrounds and the stack, among others)";
		File b = backupOf(st);
		return "Edit ▸ Undo does not take this back: " + why + (b != null ? ". The stack's file as it was before the first change is kept in " + b.getPath() : "");
	}

	/** The stack's file copied into Stack Backups before an assistant's first change to it this session; the copy (null: done before, or nothing to copy) */
	private static File backUp(File source, String requester) throws HzMcp.ToolError {
		if (source == null) return null;
		String key = source.getAbsolutePath();
		synchronized (BACKED_UP) {
			if (BACKED_UP.containsKey(key)) return null;
			File made = null;
			if (source.exists()) {
				try { made = StackBackup.keepForAssistant(source, requester); }
				catch (IOException | RuntimeException x) {
					throw new HzMcp.ToolError("Nothing was changed: HyperZebra could not keep a copy of the stack in Stack Backups before the first change (" + x.getMessage() + ")");
				}
			}
			BACKED_UP.put(key, made);
			return made;
		}
	}

	private static File backupOf(OStack st) {
		File source = StackBackup.sourceOf(st);
		if (source == null) return null;
		synchronized (BACKED_UP) { return BACKED_UP.get(source.getAbsolutePath()); }
	}

	/** Refuses to delete what the user is editing a script of in the Script Editor and has not saved (o, or something on it) */
	private static void refuseUnsavedScripts(HzMcp v, OObject o) throws HzMcp.ToolError {
		for (ScriptArea area : ScriptEditor.openAreas()) {
			if (area.saved || area.object == null || !area.isEditable()) continue;
			for (OObject x = area.object; x != null; x = x.parent)
				if (x == o) throw new HzMcp.ToolError("The user is editing the script of " + v.label(area.object) + " in the Script Editor and has not saved it: "
					+ "ask them to save or discard their changes first (" + v.label(o) + " is not deleted)");
		}
	}

	private static HzMcp.Reply newCard(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		Map<String, Object> m = author(requester, e -> {
			Map<String, Object> r = e.au.newCard(e.v, e.st, a);
			e.noUndo = "HyperZebra's New Card is not undone either";
			e.notice = International.t("{0} made {1}", e.requester, ScriptHistory.labelOf(e.st.GetCardbyId(((Number) r.get("id")).intValue())));
			return r;
		});
		// the card window goes to it, as New Card does (without messages: the authoring tools send none)
		int id = ((Number) m.get("id")).intValue();
		boolean went = goQuietly(id);
		onEdt(() -> {
			OStack st = front();
			if (st != null) m.put("currentCard", HzMcp.viewOf(st, fileOf(st)).cardHead(st.curCard));
			return null;
		});
		if (!went) m.put("note", "The card was made, but the card window could not go to it (HyperZebra's scripts were busy): go_card shows it");
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply deleteCard(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String ref = HzMcp.need(a, "card");
		Map<String, Object> m = author(requester, () -> {
			// the card shown is left first, for the card after it (the first after the last), as Delete Card goes; without messages
			int[] next = onEdt(() -> {
				OStack st = stackInFront();
				HzMcp v = view();
				OCard cd = v.cardOf(ref);
				new HzMcpAuthoring.DeleteCard(cd.id).check(st);
				refuseUnsavedScripts(v, cd);
				if (st.curCard != cd) return null;
				int at = st.cardIdList.indexOf(cd.id);
				return new int[] {st.cardIdList.get(at + 1 < st.cardIdList.size() ? at + 1 : 0)};
			});
			if (next != null) goQuietly(next[0]);
			return null;
		}, null, e -> {
			OCard cd = e.v.cardOf(ref);
			if (e.st.curCard == cd) throw new HzMcp.ToolError("The card shown could not be left (HyperZebra's scripts were busy): it was not deleted. Try again.");
			refuseUnsavedScripts(e.v, cd);
			OBackground bg = null;
			for (OBackground b : e.st.bgCacheList) if (b.id == cd.bgid) bg = b;
			int onIt = 0;
			for (int id : e.st.cardIdList) { OCard other = e.st.GetCardbyId(id); if (other != null && other.bgid == cd.bgid) onIt++; }
			if (onIt == 1 && bg != null) refuseUnsavedScripts(e.v, bg);
			String label = ScriptHistory.labelOf(cd);
			Map<String, Object> r = e.au.deleteCard(e.v, e.st, a);
			// its picture and paint layers' files go too, as Delete Card throws them away
			PaintLayers.deleteFiles(e.st, cd);
			if (r.get("backgroundDeleted") != null) PaintLayers.deleteFiles(e.st, bg);
			e.noUndo = "HyperZebra's Delete Card is not undone either";
			e.notice = International.t("{0} deleted {1}", e.requester, label);
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply newPart(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String script = a.get("script") instanceof String s ? HzMcp.normalize(s) : null;
		Object props = a.get("properties");
		if (props != null && !(props instanceof Map<?, ?>)) throw new HzMcp.ToolError("properties: an object of property names and values");
		boolean someProps = props instanceof Map<?, ?> pm && !pm.isEmpty();
		String kind = HzMcp.str(a, "kind");
		boolean tileset = "tileset2D".equalsIgnoreCase(kind == null ? "" : kind.trim());
		if (tileset && (someProps || script != null)) throw new HzMcp.ToolError("A tileset2D takes no properties or script here: give its picture and tileSize");
		String cardRef = HzMcp.str(a, "card");
		Map<String, Object> m = author(requester, e -> {
			Map<String, Object> args = a;
			String on = HzMcp.str(a, "on");
			// while the user edits the background, a new part goes on it (as create button / New Button make it)
			if (!tileset && (on == null || on.isBlank()) && HZ.editingBackground() && e.st.curCard.getBg() != null) {
				args = new LinkedHashMap<>(a);
				args.put("on", "bg:" + e.st.curCard.getBg().id);
			}
			String k = e.au.newPart(e.v, e.st, args);
			if (k.startsWith("tileset2D:")) {
				e.notice = International.t("{0} made {1}", e.requester, "tileset2D id " + k.substring(10));
				return LspJson.obj("made", k, "kind", "tileset2D", "ref", "tileset2D id " + k.substring(10),
					"note", "new_part kind tileLayer2D with tileset: \"id " + k.substring(10) + "\" (or its name) lays its tiles out");
			}
			OObject part = HzMcp.byKey(e.st, k);
			e.owner = HzMcp.ownerOf(part);
			List<Object> errors = someProps ? e.au.setProperties(e.v, e.st, part, props, cardRef) : List.of();
			Map<String, Object> r = e.v.partInfo(part, cardRef);
			if (!errors.isEmpty()) r.put("errors", errors);
			if (script != null && !script.isEmpty()) {
				// as set_script: a save in the Script Editor, kept in its history
				Map<String, Object> done = setScript(e.requester, e.v, part, script, false);
				r.put("scriptLines", HzMcp.lines(part));
				r.put("problems", done.get("problems"));
			}
			e.notice = International.t("{0} made {1}", e.requester, ScriptHistory.labelOf(part));
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply deletePart(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String ref = HzMcp.need(a, "object");
		Map<String, Object> m = author(requester, e -> {
			OObject part = e.v.objectOf(ref);
			refuseUnsavedScripts(e.v, part);
			e.owner = HzMcp.ownerOf(part);
			String label = ScriptHistory.labelOf(part);
			Map<String, Object> r = e.au.deletePart(e.v, e.st, a);
			e.notice = International.t("{0} deleted {1}", e.requester, label);
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply setProperties(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String ref = HzMcp.need(a, "object");
		Object props = a.get("properties");
		if (!(props instanceof Map<?, ?> pm) || pm.isEmpty())
			throw new HzMcp.ToolError("properties: an object of property names and values ({\"name\": \"OK\", \"rect\": [10,10,90,30]})");
		Map<String, Object> m = author(requester, e -> {
			OObject o = e.v.objectOf(ref);
			e.owner = o instanceof OCardBase cb ? cb : HzMcp.ownerOf(o);
			List<Object> errors = e.au.setProperties(e.v, e.st, o, props, HzMcp.str(a, "card"));
			Map<String, Object> r = e.v.objectHead(o);
			int done = pm.size() - errors.size();
			r.put("set", done);
			if (!errors.isEmpty()) r.put("errors", errors);
			if (done == 0) e.unchanged = true;
			else e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(o));
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply importMedia(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		File from = new File(HzMcp.need(a, "file")).getAbsoluteFile();
		if (!from.isFile()) throw new HzMcp.ToolError("No such file: " + from.getPath());
		if (from.length() > (256L << 20)) throw new HzMcp.ToolError("The file is over 256 MB");
		String as = HzMcp.str(a, "as");
		Map<String, Object> m = author(requester, e -> {
			if ("picture".equalsIgnoreCase(as == null ? "" : as.trim()) && Host.get().paintToolActive())
				throw new HzMcp.ToolError("The user is painting (a paint tool is chosen): a card's or background's picture is not replaced now");
			Map<String, Object> r = e.au.importMedia(e.v, e.st, a, from, from.getName());
			e.noUndo = "imported files (icons, sounds, cursors, fonts, GIFs, movies, 3D models, the pictures of cards and backgrounds) are outside Edit ▸ Undo";
			e.notice = International.t("{0} imported {1}", e.requester, from.getName());
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	/**
	 * copy_part, copy_card, move_card, set_layer, set_timeline, set_behavior, paint on the stack in front (HzMcpEdits), as the
	 * other authoring tools: asked once, under Edit ▸ Undo where it keeps them; a copied card is gone to, as Paste Card does
	 */
	private static HzMcp.Reply edit(String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		Map<String, Object> m = author(requester, e -> {
			Map<String, Object> r;
			switch (tool) {
				case "copy_part": {
					r = HzMcpEdits.copyPart(e.au, e.v, e.st, a);
					OObject made = HzMcp.byKey(e.st, String.valueOf(r.get("key")));
					e.owner = HzMcp.ownerOf(made);
					e.notice = International.t("{0} made {1}", e.requester, ScriptHistory.labelOf(made));
					return r;
				}
				case "copy_card": {
					r = HzMcpEdits.copyCard(e.au, e.v, e.st, a);
					e.noUndo = "HyperZebra's Paste Card is not undone either";
					e.notice = International.t("{0} made {1}", e.requester, ScriptHistory.labelOf(e.st.GetCardbyId(((Number) r.get("id")).intValue())));
					return r;
				}
				case "move_card": {
					r = HzMcpEdits.moveCard(e.au, e.v, e.st, a);
					e.noUndo = "the order of the cards is outside Edit ▸ Undo (sort is not undone either)";
					e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(e.st.GetCardbyId(((Number) r.get("id")).intValue())));
					return r;
				}
				case "set_layer": {
					OObject o = e.v.objectOf(HzMcp.need(a, "object"));
					e.owner = HzMcp.ownerOf(o);
					r = HzMcpEdits.setLayer(e.au, e.v, e.st, a);
					e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(o));
					return r;
				}
				case "set_timeline": {
					r = HzMcpEdits.setTimeline(e.au, e.v, e.st, a);
					AnimationDesktop.changed(e.st);
					e.refresh = false;
					e.noUndo = "timelines set here are outside Edit ▸ Undo (the Timeline editor's own undo does not see them)";
					e.notice = International.t("{0} changed {1}", e.requester, "card".equals(r.get("scope")) || "animation".equals(r.get("scope"))
						? ScriptHistory.labelOf(e.st.GetCardbyId(Integer.parseInt(String.valueOf(r.get("card")).substring(5)))) : ScriptHistory.labelOf(e.st));
					return r;
				}
				case "set_behavior": {
					r = HzMcpEdits.setBehavior(e.au, e.v, e.st, a);
					e.refresh = r.get("assigned") != null;
					e.noUndo = "behaviors made, renamed or deleted here are outside Edit ▸ Undo";
					e.notice = International.t("{0} changed {1}", e.requester, "behavior \"" + r.getOrDefault("name", HzMcp.need(a, "name")) + "\"");
					return r;
				}
				default: {
					if (Host.get().paintToolActive()) throw new HzMcp.ToolError("The user is painting (a paint tool is chosen): a card's or background's picture is not painted now");
					r = HzMcpEdits.paint(e.au, e.v, e.st, a);
					e.owner = (OCardBase) HzMcp.byKey(e.st, String.valueOf(r.get("painted")));
					e.noUndo = "the pictures painted here are outside Edit ▸ Undo (as imported pictures are)";
					e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(e.owner));
					return r;
				}
			}
		});
		if (tool.equals("copy_card") && m.get("id") instanceof Number id) {
			// the card window goes to it, as Paste Card does (without messages: the authoring tools send none)
			if (!goQuietly(id.intValue())) m.put("note", "The card was made, but the card window could not go to it (HyperZebra's scripts were busy): go_card shows it");
		}
		return new HzMcp.Reply().json(m);
	}

	/**
	 * delete_media, rename_media, set_text_style, replace_text on the stack in front (HzMcpMedia, HzMcpText), as the other
	 * authoring tools: a field's styles on the card shown are a step of Edit ▸ Undo; media are not (a deleted one's file goes
	 * to the Trash, as the Resource editor's does)
	 */
	private static HzMcp.Reply textOrMedia(String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		if (tool.equals("replace_text") && HzMcp.bool(a, "dryRun", false))
			return new HzMcp.Reply().json(onEdt(() -> liveIfMap(HzMcpText.replaceText(new HzMcpAuthoring(true), view(), stackInFront(), a))));
		Map<String, Object> m = author(requester, e -> {
			Map<String, Object> r;
			switch (tool) {
				case "delete_media": {
					r = HzMcpMedia.delete(e.au, e.v, e.st, a);
					e.outsideUndo = true;
					e.noUndo = "media deleted here are outside Edit ▸ Undo (its file is in the Trash)";
					e.notice = International.t("{0} deleted {1}", e.requester, String.valueOf(r.get("deleted")));
					return r;
				}
				case "rename_media": {
					r = HzMcpMedia.rename(e.au, e.v, e.st, a);
					e.outsideUndo = true; // (the parts that followed stay with it: undone alone they would point at the old id)
					e.noUndo = "the names and ids of media are outside Edit ▸ Undo (and so are the parts that followed the new id or name)";
					e.notice = International.t("{0} changed {1}", e.requester, String.valueOf(r.get("was")));
					return r;
				}
				case "set_text_style": {
					OObject f = e.v.objectOf(HzMcp.need(a, "field"));
					e.owner = HzMcp.ownerOf(f);
					r = HzMcpText.setTextStyle(e.au, e.v, e.st, a);
					e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(f));
					return r;
				}
				default: {
					r = HzMcpText.replaceText(e.au, e.v, e.st, a);
					if (!(r.get("replaced") instanceof Number n) || n.intValue() == 0) { e.unchanged = true; return r; }
					// (Edit ▸ Undo keeps the card shown and its background: a replace on other cards too is taken back there only)
					if (onlyShown(e.st, r)) e.owner = e.st.curCard;
					else {
						e.noUndo = "the replace changed cards other than the one shown (Edit ▸ Undo keeps the edits of the card shown)";
						r.put("undoCovers", "only the card shown and its background: the other cards keep the new text");
					}
					e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(e.st));
					return r;
				}
			}
		});
		return new HzMcp.Reply().json(m);
	}

	/** set_translations, add_extension, remove_extension, update_extensions: files and declarations of the stack, outside Edit ▸ Undo */
	private static HzMcp.Reply stackFiles(String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		return new HzMcp.Reply().json(stackFilesMap(requester, tool, a));
	}
	private static Map<String, Object> stackFilesMap(String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		return author(requester, e -> {
			e.outsideUndo = true;
			Map<String, Object> r;
			switch (tool) {
				case "set_translations": {
					r = HzMcpLanguages.set(e.au, e.v, e.st, a);
					e.noUndo = "a stack's translations are files of the stack (Languages), outside Edit ▸ Undo";
					e.notice = International.t("{0} changed {1}", e.requester, String.valueOf(r.get("file")));
					return r;
				}
				case "add_extension": {
					r = HzMcpExtensions.add(e.au, e.st, a);
					if (Boolean.TRUE.equals(r.get("unchanged"))) { e.unchanged = true; return r; }
					e.refresh = false;
					e.noUndo = "the extensions a stack uses are outside Edit ▸ Undo (remove_extension takes one away)";
					e.notice = International.t("{0} changed {1}", e.requester, String.valueOf(r.get("declared")));
					return r;
				}
				case "update_extensions": {
					r = HzMcpExtensions.update(e.au, e.st, a);
					List<String> moved = new ArrayList<>();
					if (r.get("updated") instanceof List<?> l) for (Object o : l) if (o instanceof Map<?, ?> u) moved.add(u.get("id") + " " + u.get("to"));
					if (moved.isEmpty()) { e.unchanged = true; return r; }
					e.refresh = false;
					e.noUndo = "the extensions a stack uses are outside Edit ▸ Undo (add_extension with a version locks one again)";
					e.notice = International.t("{0} changed {1}", e.requester, String.join(", ", moved));
					return r;
				}
				default: {
					r = HzMcpExtensions.remove(e.au, e.st, a);
					e.refresh = false;
					e.noUndo = "the extensions a stack uses are outside Edit ▸ Undo (add_extension puts one back)";
					e.notice = International.t("{0} changed {1}", e.requester, String.valueOf(r.get("removed")));
					return r;
				}
			}
		});
	}

	/** set_stack_settings: the stack's Individual Stack Settings, kept on this computer (LauncherStore) and applied to it at
	 *  once, as the dialog's OK does; the user asked once a session; never its access */
	private static HzMcp.Reply stackSettings(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		Object[] got = onEdt(() -> {
			OStack st = stackInFront();
			return new Object[] {st, stackLabel(st), settingsFile(st)};
		});
		OStack st = (OStack) got[0];
		File f = (File) got[2];
		if (f == null) throw new HzMcp.ToolError("The stack in front has no file yet: its settings are kept by its file (it is saved first)");
		if (!AppSettings.kept()) throw new HzMcp.ToolError("This HyperZebra keeps no settings (it runs with -Dhz.launcher=false): nothing was changed");
		AppSettings now = AppSettings.of(f);
		HzMcpSettings.change(now == null ? new AppSettings() : now.copy(), a); // (checked before the user is asked)
		if (!answered(Sandbox.allowAiSettings(requester, (String) got[1])))
			throw new HzMcp.ToolError("The user did not allow " + requester + " to change the Individual Stack Settings of " + got[1] + " (asked once a session): nothing was changed");
		Map<String, Object> m = onEdt(() -> {
			if (front() != st) throw new HzMcp.ToolError("The stack in front of HyperZebra's card window changed meanwhile: nothing was changed");
			AppSettings cur = AppSettings.of(f);
			AppSettings s = cur == null ? new AppSettings() : cur.copy();
			List<String> changed = HzMcpSettings.change(s, a);
			AppSettings.put(f, s);
			StackSettings.changed(f); // (the zoom, the keys, the speed … of the open stack at once)
			notice(International.t("{0} changed {1}", requester, International.t("Individual Stack Settings")));
			Map<String, Object> r = live(HzMcpSettings.describe(f, AppSettings.of(f)));
			r.put("changed", changed);
			return r;
		});
		m.put("note", "Kept on this computer for this stack, not in it (File ▸ Individual Stack Settings… shows them); the open stack has them already");
		return new HzMcp.Reply().json(m);
	}

	/** The file a stack's Individual Stack Settings are kept for, as the user knows it (the .hzb, not its working folder); null
	 *  for a stack with no file yet (LauncherStore.identity keys both alike) */
	private static File settingsFile(OStack st) {
		return StackTranslation.fileOf(st) == null ? null : fileOf(st);
	}

	/** install_extension: what would be installed found first (the registries over the network), shown to the user, installed
	 *  only on their yes; with use, the stack then uses it */
	private static HzMcp.Reply installExtension(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String id = HzMcp.str(a, "id"), range = HzMcp.str(a, "range"), path = HzMcp.str(a, "file");
		boolean missing = HzMcp.bool(a, "missing", false), use = HzMcp.bool(a, "use", false);
		if ((id != null ? 1 : 0) + (path != null ? 1 : 0) + (missing ? 1 : 0) != 1) throw new HzMcp.ToolError("Give one of id, file or missing");
		if (use && missing) throw new HzMcp.ToolError("use goes with id or file (the stack already declares what is missing)");
		List<String> failures = new ArrayList<>();
		List<ExtensionStore.Listing> listings = new ArrayList<>();
		List<ExtensionStore.Release> releases = new ArrayList<>();
		ThirdPartyExtension fromFile = null;
		try {
			if (path != null) {
				File f = new File(path);
				if (!f.exists()) throw new HzMcp.ToolError("No such file or folder: " + f.getPath());
				fromFile = ExtensionStore.readFile(f);
			} else if (id != null) {
				if (!ThirdPartyExtension.validId(id)) throw new HzMcp.ToolError("id: publisher.name (an official extension is part of HyperZebra: add_extension)");
				if (range != null && !ThirdPartyExtension.validRange(range)) throw new HzMcp.ToolError("range: versions as ^1.2, ~1.2.3, 1.2.3 or *");
				Object[] found = ExtensionStore.findRelease(id, range == null ? "*" : range, failures);
				if (found == null) throw new HzMcp.ToolError(id + (range == null ? "" : " (" + range + ")") + " is in no registry the user set"
					+ (failures.isEmpty() ? "" : ": " + String.join("; ", failures)) + (ExtensionStore.registries().isEmpty() ? " (there are none: File ▸ Extensions… ▸ Registries)" : ""));
				listings.add((ExtensionStore.Listing) found[0]);
				releases.add((ExtensionStore.Release) found[1]);
			} else {
				OStack st = onEdt(LiveLinkTools::stackInFront);
				Map<String, StackExtensions.Locked> locks = StackExtensions.locks(st);
				for (StackExtensions.Declared d : StackExtensions.declared(st)) {
					if (StackExtensions.embedded(st, d.id()) != null) continue;
					StackExtensions.Locked lock = locks.get(d.id());
					if (lock != null ? ExtensionStore.exact(d.id(), lock.version()) != null : ExtensionStore.best(d.id(), d.range()) != null) continue;
					Object[] found = ExtensionStore.findRelease(d.id(), lock != null ? lock.version() : d.range(), failures);
					if (found == null) { failures.add(d.id() + " (" + (lock != null ? lock.version() : d.range()) + ") is in no registry the user set"); continue; }
					listings.add((ExtensionStore.Listing) found[0]);
					releases.add((ExtensionStore.Release) found[1]);
				}
				if (listings.isEmpty()) {
					Map<String, Object> m = live(LspJson.obj("installed", List.of(), "note", failures.isEmpty() ? "Everything the stack declares is here" : "Nothing to install"));
					if (!failures.isEmpty()) m.put("problems", new ArrayList<Object>(failures));
					return new HzMcp.Reply().json(m);
				}
			}
		} catch (IOException e) { throw new HzMcp.ToolError(e.getMessage()); }
		// what the user is shown: each package, where from, its publisher, its signature and what it asks for
		StringBuilder what = new StringBuilder(), details = new StringBuilder();
		if (fromFile != null) {
			what.append(fromFile.name).append(' ').append(fromFile.version).append(" (").append(fromFile.id).append(")\n").append(path);
			describeForUser(details, fromFile.publisher, ExtensionStore.trustText(fromFile), fromFile.permissions);
		} else for (int i = 0; i < listings.size(); i++) {
			ExtensionStore.Listing l = listings.get(i);
			ExtensionStore.Release r = releases.get(i);
			if (i > 0) { what.append("\n"); details.append("\n"); }
			what.append(l.name()).append(' ').append(r.version()).append(" (").append(l.id()).append(")\n").append(r.url());
			if (listings.size() > 1) details.append(l.name()).append(":\n");
			String trust = l.key() == null ? International.t("Not signed") : ExtensionStore.trustedKey(l.key()) ? International.t("Signed by a publisher you trust")
				: International.t("Signed (publisher key {0})", ExtensionStore.fingerprint(l.key()));
			describeForUser(details, l.publisher(), trust, r.permissions());
		}
		if (!answered(Sandbox.confirmAiInstall(requester, what.toString(), details.toString().trim())))
			throw new HzMcp.ToolError("The user did not allow installing it: nothing was installed");
		List<Object> installed = new ArrayList<>();
		List<ThirdPartyExtension> got = new ArrayList<>();
		try {
			if (fromFile != null) got.add(ExtensionStore.installFile(new File(path)));
			else for (int i = 0; i < listings.size(); i++) {
				try { got.add(ExtensionStore.download(listings.get(i), releases.get(i))); }
				catch (IOException e) { failures.add(e.getMessage()); }
			}
		} catch (IOException e) { throw new HzMcp.ToolError("Not installed: " + e.getMessage()); }
		for (ThirdPartyExtension x : got) {
			installed.add(HzMcpExtensions.describe(x));
			String key = x.key();
			SwingUtilities.invokeLater(() -> notice(International.t("Installed {0}", key)));
		}
		Map<String, Object> m = live(LspJson.obj("installed", installed));
		if (!failures.isEmpty()) m.put("problems", new ArrayList<Object>(failures));
		if (use && !got.isEmpty()) {
			ThirdPartyExtension x = got.get(0);
			Map<String, Object> b = new LinkedHashMap<>();
			b.put("id", x.id);
			if (range != null) b.put("range", range);
			if (a.get("carry") != null) b.put("carry", a.get("carry"));
			m.put("used", stackFilesMap(requester, "add_extension", b));
		}
		m.put("note", "Its permissions are still the user's to allow: HyperZebra asks the first time a stack uses it");
		return new HzMcp.Reply().json(m);
	}
	private static void describeForUser(StringBuilder b, String publisher, String trust, List<String> permissions) {
		b.append(International.t("Publisher: {0}", publisher == null || publisher.isEmpty() ? "—" : publisher)).append("\n").append(trust).append("\n");
		b.append(International.t("Permissions: {0}", permissions.isEmpty() ? International.t("none") : "")).append("\n");
		for (String p : permissions) b.append("  • ").append(ExtensionStore.describe(p)).append("\n");
	}

	/** The fields replace_text changed are all on the card shown or its background (a shared one's text) */
	private static boolean onlyShown(OStack st, Map<String, Object> r) {
		if (r.get("moreFields") != null || st.curCard == null || !(r.get("fields") instanceof List<?> l)) return false;
		for (Object x : l) {
			if (!(x instanceof Map<?, ?> f)) return false;
			Object card = f.get("card");
			if (card != null && !card.equals("card:" + st.curCard.id)) return false;
			if (card == null && !String.valueOf(f.get("field")).startsWith("bg:" + st.curCard.bgid + ":")) return false;
		}
		return true;
	}

	/** sort_cards, mark_cards: the statement run in the app as the user's own input runs (asked with the runs) */
	private static HzMcp.Reply sortOrMark(Object owner, String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		boolean sort = tool.equals("sort_cards");
		Object[] before = new Object[3];
		Prepared p = prepare(v -> {
			OStack st = stackInFront();
			refuseUnchangeable(st);
			String statement = sort ? HzMcpText.sortStatement(v, st, a) : HzMcpText.markStatement(v, st, a);
			before[0] = statement;
			before[1] = new ArrayList<>(st.cardIdList);
			before[2] = HzMcpText.marks(st);
			return memData -> HzCli.scriptValue(statement, memData);
		});
		String statement = (String) before[0];
		@SuppressWarnings("unchecked") List<Integer> order = (List<Integer>) before[1];
		@SuppressWarnings("unchecked") Map<Integer, Boolean> marks = (Map<Integer, Boolean>) before[2];
		return runLive(owner, requester, a, p, List.of(p.work), International.t("{0} ran {1}", requester, shorten(statement)), m -> {
			m.put("ran", statement);
			OStack st = HZ.stack();
			if (st == null) return;
			try { HzMcpText.recordRun(null, st, sort, order, marks, m); }
			catch (HzMcp.ToolError e) { m.put("note", e.getMessage()); }
			m.put("undoNote", "Edit ▸ Undo does not take this back: " + (sort ? "sort" : "mark") + " is a script's command (the app saves the stack as after the user's own)");
		});
	}

	/** import_package: a package of assets into the card shown (or a card or background by on), as the asset import does */
	private static HzMcp.Reply importPackage(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		File pkg = HzMcp.packageOf(a);
		Map<String, Object> m = author(requester, e -> {
			Map<String, Object> r = e.au.importPackage(e.v, e.st, a, pkg);
			e.noUndo = "the assets of a package are outside Edit ▸ Undo";
			e.notice = International.t("{0} imported {1}", e.requester, pkg.getName());
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	/** make_model3d, make_emitter3d, build_scene3d: in the 3D space of the card shown (or its background, or a card or background by key) */
	private static HzMcp.Reply make3D(String requester, String tool, Map<String, Object> a) throws HzMcp.ToolError {
		String target = HzMcp.str(a, "target");
		Map<String, Object> m = author(requester, null, e -> {
			// the card's space first, so that Undo's snapshot holds it (as the 3D shelf does)
			OCardBase owner = HzMcp3D.owner(e.st, target);
			if (shown(owner, e.st)) Scene3DWorld.of(owner, true);
		}, e -> {
			OCardBase owner = HzMcp3D.owner(e.st, target);
			e.owner = owner;
			Object out = e.au.run3D(e.st, tool, a);
			Map<String, Object> r = new LinkedHashMap<>();
			if (out instanceof Map<?, ?> om) for (Map.Entry<?, ?> x : om.entrySet()) r.put(String.valueOf(x.getKey()), x.getValue());
			else r.put("result", out);
			e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(owner));
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply setNode3D(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		// its script is a script change (kept in the Script Editor's history), the rest a change of the 3D space
		Map<String, Object> args = a;
		String script = null;
		if (a.get("props") instanceof Map<?, ?> pm) {
			Map<String, Object> rest = new LinkedHashMap<>();
			for (Map.Entry<?, ?> x : pm.entrySet()) {
				if ("script".equalsIgnoreCase(String.valueOf(x.getKey()))) script = HzMcp.normalize(String.valueOf(x.getValue()));
				else rest.put(String.valueOf(x.getKey()), x.getValue());
			}
			if (script != null) { args = new LinkedHashMap<>(a); args.put("props", rest); }
		}
		Map<String, Object> fa = args;
		String sc = script;
		String ref = HzMcp.need(a, "node");
		Map<String, Object> m = author(requester, e -> {
			ONode3D n = HzMcp3D.find(e.st, ref);
			if (n == null) throw new HzMcp.ToolError("No such node: " + ref + " (get_scene3d lists them)");
			e.owner = HzMcp.ownerOf(n);
			Object out = e.au.run3D(e.st, "set_node3d", fa);
			Map<String, Object> r = new LinkedHashMap<>();
			if (out instanceof Map<?, ?> om) for (Map.Entry<?, ?> x : om.entrySet()) r.put(String.valueOf(x.getKey()), x.getValue());
			else r.put("result", out);
			if (sc != null) {
				ONode3D now = HzMcp3D.find(e.st, ref);
				Map<String, Object> done = setScript(e.requester, e.v, now == null ? n : now, sc, false);
				r.put("scriptLines", HzMcp.lines(now == null ? n : now));
				r.put("problems", done.get("problems"));
			}
			e.notice = International.t("{0} changed {1}", e.requester, ScriptHistory.labelOf(n));
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	private static HzMcp.Reply setShader3D(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String n = HzMcp.str(a, "name"), text = a.get("text") instanceof String s ? HzMcp.normalize(s) : null;
		boolean delete = HzMcp.bool(a, "delete", false);
		Map<String, Object> m = author(requester, e -> {
			if (ShaderEditorWindow.editingUnapplied(e.st, n))
				throw new HzMcp.ToolError("The user is typing in " + (n == null || n.isBlank() ? "a shader" : "that shader") + " in the Shader Editor: try again in a moment");
			Map<String, Object> r = HzMcpShaders.set(e.st, n, text, delete);
			if (!delete && !Boolean.TRUE.equals(r.get("applied"))) { e.unchanged = true; return r; }
			ShaderEditorWindow.changedElsewhere(e.st);
			e.refresh = false; // (what chose it is drawn again by StackShaders3D)
			e.noUndo = "the Shader Editor has no Undo either (its Revert puts back the text a shader had when it was opened there)";
			e.notice = International.t(delete ? "{0} deleted {1}" : "{0} changed {1}", e.requester, "shader3D \"" + (delete ? n.trim() : r.get("name")) + "\"");
			return r;
		});
		return new HzMcp.Reply().json(m);
	}

	/**
	 * The card window goes to the card without messages (as lock messages, then go), on the script thread; whether it is there
	 * within 5 s (not: the scripts were busy; the go is then given up)
	 */
	private static boolean goQuietly(int cardId) throws HzMcp.ToolError {
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicBoolean dropped = new java.util.concurrent.atomic.AtomicBoolean();
		TTalk.runOnScriptThread(() -> {
			try {
				OStack st = HZ.stack();
				if (dropped.get() || st == null || st.curCard == null || !st.cardIdList.contains(cardId)) return;
				boolean locked = TTalk.lockMessages;
				TTalk.lockMessages = true;
				try { TTalk.runExternalStatement("go to card id " + cardId, st.curCard); }
				catch (xTalkException x) { /* (not there: said below) */ }
				finally { TTalk.lockMessages = locked; }
			} finally { done.countDown(); }
		}, true);
		try { if (!done.await(5, java.util.concurrent.TimeUnit.SECONDS)) dropped.set(true); }
		catch (InterruptedException x) { dropped.set(true); Thread.currentThread().interrupt(); }
		return onEdt(() -> {
			OStack st = front();
			return st != null && st.curCard != null && st.curCard.id == cardId;
		});
	}

	// ------------------------------------------------------------------------------------------------ cards

	/** go to a card as the Go menu does: a run (closeCard, openCard … are sent; their dialogs, errors and lines come back) */
	private static HzMcp.Reply goCard(Object owner, String requester, Map<String, Object> a, String card) throws HzMcp.ToolError {
		Prepared p = prepare(v -> {
			String go = v.goStatement(card); // (no such card: said now, not after the go)
			return memData -> HzCli.scriptValue(go, memData);
		});
		return runLive(owner, requester, a, p, List.of(p.work), null, null);
	}

	// ------------------------------------------------------------------------------------------------ the user's input (§5.3)

	/**
	 * click, double_click, drag: the app's own click at and drag (the parts found among the card window's views, the messages
	 * the user's mouse sends), on the script thread after what is queued; the real pointer does not move. Refused while the
	 * user holds the mouse button down in the card window.
	 */
	private static HzMcp.Reply pointer(Object owner, String requester, String name, Map<String, Object> a) throws HzMcp.ToolError {
		int[] mods = HzMcp.modifierCodes(a);
		String with = HzMcp.modifierWords(a);
		Prepared p = prepare(null);
		int[] at, to = null;
		switch (name) {
			case "drag":
				at = pointOf(p.v, a.get("from"), "from");
				to = pointOf(p.v, a.get("to"), "to");
				break;
			case "double_click":
				at = a.get("x") instanceof Number && a.get("y") instanceof Number ? new int[] {HzMcp.num(a, "x", 0), HzMcp.num(a, "y", 0)} : pointOf(p.v, a.get("object"), "object");
				break;
			default:
				if (a.get("x") instanceof Number && a.get("y") instanceof Number) at = new int[] {HzMcp.num(a, "x", 0), HzMcp.num(a, "y", 0)};
				else if (HzMcp.str(a, "object") != null) at = pointOf(p.v, HzMcp.str(a, "object"), "object");
				else throw new HzMcp.ToolError("click needs x and y, or an object");
		}
		String statement = name.equals("drag") ? "drag from " + at[0] + "," + at[1] + " to " + to[0] + "," + to[1] + with : "click at " + at[0] + "," + at[1] + with;
		List<CliSession.ScriptWork> works = new ArrayList<>();
		works.add(memData -> {
			if (GUI.mouseDown) throw new xTalkException("The user is pressing the mouse button in the card window: nothing was " + (name.equals("drag") ? "dragged" : "clicked") + " (try again)");
			// the user's browse tool: with a paint, button or field tool chosen a click would paint or pick parts
			if (Host.get().paintToolActive() || Host.get().authToolActive())
				throw new xTalkException("The user has a tool other than the browse tool chosen in HyperZebra: the input tools act as the browse tool. "
					+ "Ask the user to choose the browse tool (or run choose browse tool)");
			return HzCli.scriptValue(statement, memData); // (a drag: PointerUI.modelDrag, never the OS pointer)
		});
		if (name.equals("double_click")) works.add(memData -> {
			// the second click, as HyperCard 2.4 sends it: only mouseDoubleClick at its release, to the part the first went to; in
			// an unlocked field a second click at selects the word there (PointerUI: two click at in a double-click's time)
			boolean[] absorbed = {false};
			OObject target = HeadlessPointer.partAt(at[0], at[1], absorbed);
			OStack st = HZ.stack();
			if (absorbed[0] || st == null || st.curCard == null) return "";
			if (target instanceof OField f && !f.enabled) return HzCli.scriptValue("click at " + at[0] + "," + at[1] + with, memData);
			if (target instanceof OButton b && b.style == 8) return "";
			if (target == null && (at[0] < 0 || at[1] < 0 || at[0] >= st.width || at[1] >= st.height)) return "";
			boolean[] held = holdModifiers(mods);
			try { TTalk.talk.ReceiveMessage("mouseDoubleClick", "", target == null ? st.curCard : target, null, false); }
			finally { releaseModifiers(mods, held); }
			return "";
		});
		String shown = name.equals("double_click") ? "double-click at " + at[0] + "," + at[1] + with : statement;
		return runLive(owner, requester, a, p, works, International.t("{0} ran {1}", requester, shown), null);
	}

	/** A point of the card given as [x, y], or a part (a key or a reference) whose centre it is (EDT) */
	private static int[] pointOf(HzMcp v, Object at, String what) throws HzMcp.ToolError {
		if (at instanceof List<?> l && l.size() == 2 && l.get(0) instanceof Number x && l.get(1) instanceof Number y)
			return new int[] {(int) Math.round(x.doubleValue()), (int) Math.round(y.doubleValue())};
		if (at instanceof String ref && !ref.isBlank()) {
			return onEdt(() -> v.centreOf(v.objectOf(ref)));
		}
		throw new HzMcp.ToolError(what + ": a point [x, y] of the card, or a part (a key or a reference)");
	}

	/** The modifier keys (11 shift, 12 option, 13 control, 14 command) down for the scripts that look: those not down already */
	private static boolean[] holdModifiers(int[] codes) {
		boolean[] set = new boolean[codes.length];
		for (int i = 0; i < codes.length; i++) if (GUI.key[codes[i]] == 0) { GUI.key[codes[i]] = 1; set[i] = true; }
		return set;
	}
	private static void releaseModifiers(int[] codes, boolean[] set) {
		for (int i = 0; i < codes.length; i++) if (set[i] && GUI.key[codes[i]] == 1) GUI.key[codes[i]] = 0;
	}

	/**
	 * type_text, press_keys: each key as the app sends the user's (the open field's keyDown, returnInField, tabKey … and
	 * HyperCard's own typing at the end; on the card keyDown, arrowKey, returnKey …: HeadlessKeys, the player's and hz mcp's
	 * own), one at a time, each after what the one before it queued
	 */
	private static HzMcp.Reply keys(Object owner, String requester, String name, Map<String, Object> a) throws HzMcp.ToolError {
		List<String> keys = new ArrayList<>();
		if (name.equals("type_text")) {
			String text = HzMcp.needText(a, "text").replace("\r\n", "\n").replace('\r', '\n');
			for (int i = 0; i < text.length(); i = text.offsetByCodePoints(i, 1)) keys.add(text.substring(i, text.offsetByCodePoints(i, 1)));
		} else {
			for (Object k : LspJson.list(a, "keys")) {
				String key = String.valueOf(k);
				if (!HeadlessKeys.known(key)) throw new HzMcp.ToolError("keys: " + key + " is not a key: one character, or " + HeadlessKeys.NAMES + ", space");
				keys.add(key);
			}
			if (keys.isEmpty()) throw new HzMcp.ToolError("keys: at least one key");
		}
		List<String> with = new ArrayList<>();
		for (Object k : LspJson.list(a, "with")) with.add(String.valueOf(k).toLowerCase(Locale.ROOT));
		boolean cmd = with.contains("command") || with.contains("cmd"), ctl = with.contains("control"), opt = with.contains("option"), sh = with.contains("shift");
		int[] mods = HzMcp.modifierCodes(a);
		String fieldRef = HzMcp.str(a, "field");
		OField[] typedInto = {null};
		Prepared p = prepare(v -> {
			if (fieldRef == null || fieldRef.isBlank()) return null;
			OObject o = v.objectOf(fieldRef);
			if (!(o instanceof OField f)) throw new HzMcp.ToolError(fieldRef + " is not a field");
			if (f.enabled) throw new HzMcp.ToolError(fieldRef + " is locked (lockText true): what is typed does not go into it");
			return memData -> { HzMcp.openForTyping(f); typedInto[0] = f; return ""; };
		});
		List<CliSession.ScriptWork> works = new ArrayList<>();
		if (p.work != null) works.add(p.work);
		for (String k : keys) works.add(memData -> {
			boolean[] held = holdModifiers(mods);
			try { HeadlessKeys.press(k, cmd, ctl, opt, sh); }
			finally { releaseModifiers(mods, held); }
			return "";
		});
		String shown = name.equals("type_text") ? "type " + shorten(HzMcp.str(a, "text")) : "keys " + String.join(" ", keys);
		return runLive(owner, requester, a, p, works, International.t("{0} ran {1}", requester, shown), m -> {
			m.put("keys", keys.size());
			OField f = TTalk.openField != null ? TTalk.openField : typedInto[0];
			if (f != null) {
				m.put("field", HzMcp.key(f));
				m.put("fieldText", f.getText() == null ? "" : f.getText().replace("\r\n", "\n").replace('\r', '\n'));
				m.put("fieldOpen", TTalk.openField == f);
			}
		});
	}

	/**
	 * play: the stack runs on in the app for some seconds of the real clock with keys held down (added to the user's own, for
	 * keyHeld, actionHeld and the keysDown; no keyDown messages); what its handlers did meanwhile comes back as for a run
	 * (LiveRun.play). Ends at the time, the client's cancel or the first script error; the stack keeps running afterwards.
	 */
	private static HzMcp.Reply play(Object owner, String requester, Map<String, Object> a, HzMcpDebug.Watch watch) throws HzMcp.ToolError {
		double secs = a.get("seconds") instanceof Number n ? n.doubleValue() : a.get("seconds") == null ? 1 : Double.NaN;
		if (!(secs > 0) || secs > 600) throw new HzMcp.ToolError("seconds: a number more than 0 and at most 600 (default 1)");
		boolean[] held = null;
		List<String> names = new ArrayList<>();
		for (Object k : LspJson.list(a, "keys")) {
			if (held == null) held = new boolean[TUtil.KEYS_DOWN_CODES.length];
			int at;
			try { at = GameInput.key("keyHeld", new String[] {String.valueOf(k)}); }
			catch (xTalkException e) { throw new HzMcp.ToolError("keys: there is no key named " + k + " (left, right, up, down, space, return, escape, shift, a … z, 0 … 9)"); }
			if (at >= 0 && at < held.length) held[at] = true;
			names.add(String.valueOf(k));
		}
		Prepared p = prepare(null);
		Map<String, Object> filmArgs = HzMcpPlay.filmArgs(a);
		HzMcpPlay.Film film = filmArgs == null ? null : HzMcpPlay.film(filmArgs, secs, sc -> livePicture(sc));
		allowRun(requester, p.label);
		List<String[]> replies = new ArrayList<>();
		HzMcp.replies(a, replies);
		OCard[] on = {null};
		long[] before = {0};
		onEdt(() -> { OStack st = front(); on[0] = st == null ? null : st.curCard; before[0] = GameLoop.frameCount(); return null; });
		if (watch != null) watch.arm(); // (profile: the seconds of play are timed)
		// frames of the card window at even times of the play (the app's own clock)
		boolean[] filming = {film != null};
		long filmStart = System.nanoTime();
		Thread camera = film == null ? null : new Thread(() -> {
			while (filming[0]) {
				long now = System.nanoTime() - filmStart, next = film.next();
				if (next < 0) break;
				if (now >= next) film.at(now);
				else try { Thread.sleep(Math.max(1, Math.min(50, (next - now) / 1_000_000L))); } catch (InterruptedException e) { return; }
			}
		}, "live link: film");
		if (camera != null) { camera.setDaemon(true); camera.start(); }
		LiveRun r = LiveRun.play(owner, replies, Math.round(secs * 1000), held);
		List<byte[]> shots = new ArrayList<>();
		if (camera != null) {
			filming[0] = false;
			try { camera.join(3000); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
			film.end(System.nanoTime() - filmStart);
		}
		String shown = "play " + (secs == Math.rint(secs) ? String.valueOf((long) secs) : String.valueOf(secs)) + " s" + (names.isEmpty() ? "" : " (" + String.join(", ", names) + ")");
		HzMcp.Reply reply = runReply(a, p.v, r, International.t("{0} ran {1}", requester, shown), m -> {
			if (film != null) {
				OStack front = front();
				try { shots.addAll(HzMcpPlay.filmReply(m, film, filmArgs, front == null ? null : fileOf(front).getAbsoluteFile().getParentFile())); }
				catch (HzMcp.ToolError e) { m.put("filmError", e.getMessage()); }
			}
			m.put("seconds", Math.round(r.playedSeconds() * 1000) / 1000.0);
			OStack st = front();
			long frames = GameLoop.frameCount();
			// (the frameCount counts per card: a step that went to another card started it again)
			m.put("frames", st != null && st.curCard == on[0] ? Math.max(0, frames - before[0]) : frames);
			if (GameLoop.paused()) m.put("gamePaused", true);
			if (r.cancelled()) m.put("note", "Cancelled: the stack goes on running in HyperZebra");
			if (watch != null) watch.report(m);
		});
		for (byte[] png : shots) reply.image(png);
		return reply;
	}

	/** The card window's picture now (play's film), or null */
	private static BufferedImage livePicture(int scale) {
		try {
			byte[] png = onEdt(() -> { OStack st = front(); return st == null ? null : cardPicture(st, scale); });
			return png == null ? null : javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(png));
		} catch (HzMcp.ToolError | IOException e) { return null; }
	}

	/** Until the script thread has nothing queued and runs nothing (a few looks in a row), or the time is up */
	private static void waitForScripts(long millis) {
		long end = System.currentTimeMillis() + millis;
		int quiet = 0;
		while (quiet < 3 && System.currentTimeMillis() < end) {
			try { Thread.sleep(20); } catch (InterruptedException e) { Thread.currentThread().interrupt(); return; }
			try { SwingUtilities.invokeAndWait(() -> { }); } catch (Exception ignored) { }
			boolean empty;
			synchronized (TTalk.messageList) { empty = TTalk.messageList.isEmpty(); }
			quiet = TTalk.idle && empty ? quiet + 1 : 0;
		}
	}

	/** The card as the card window shows it (EDT), as PNG */
	private static byte[] cardPicture(OStack st, int scale) throws HzMcp.ToolError {
		if (PCARDFrame.pc == null || PCARDFrame.pc.mainPane == null) throw noStack();
		int w = PCARDFrame.pc.mainPane.getWidth(), h = PCARDFrame.pc.mainPane.getHeight();
		if (w <= 0 || h <= 0) { w = Math.max(1, st.width); h = Math.max(1, st.height); }
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = img.createGraphics();
		try {
			g.setColor(java.awt.Color.WHITE);
			g.fillRect(0, 0, w, h);
			VEffect.paintCurrentPanel(g);
		} finally { g.dispose(); }
		// the card window draws the card at the display zoom: back to card points, then the scale asked for
		int outW = Math.max(1, st.width) * scale, outH = Math.max(1, st.height) * scale;
		if (outW != w || outH != h) {
			BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_RGB);
			Graphics2D g2 = out.createGraphics();
			g2.setRenderingHint(RenderingHints.KEY_INTERPOLATION, scale > 1 && w <= st.width ? RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR : RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g2.drawImage(img, 0, 0, outW, outH, null);
			g2.dispose();
			img = out;
		}
		ByteArrayOutputStream bytes = new ByteArrayOutputStream();
		try { javax.imageio.ImageIO.write(img, "png", bytes); }
		catch (IOException e) { throw new HzMcp.ToolError("Could not make the PNG: " + e.getMessage()); }
		return bytes.toByteArray();
	}

	// ------------------------------------------------------------------------------------------------ reading scripts

	/** search_scripts, check_scripts: hz mcp's own, on the saved scripts of the stack in front (EDT) */
	private static HzMcp.Reply scripts(String name, Map<String, Object> a) throws HzMcp.ToolError {
		java.util.regex.Pattern pattern = name.equals("search_scripts")
			? HzMcp.searchPattern(HzMcp.needText(a, "text"), HzMcp.bool(a, "regex", false), HzMcp.bool(a, "case_sensitive", false)) : null;
		int max = HzMcp.num(a, "max_results", 200);
		String ref = HzMcp.str(a, "object");
		return new HzMcp.Reply().json(onEdt(() -> {
			HzMcp v = view();
			Map<String, Object> m = live(pattern != null ? v.search(pattern, max) : v.check(ref == null || ref.isBlank() ? null : ref));
			List<Object> editing = new ArrayList<>();
			for (ScriptArea area : ScriptEditor.openAreas())
				if (!area.saved && area.object != null && HzMcp.key(area.object) != null) editing.add(HzMcp.key(area.object));
			if (!editing.isEmpty()) {
				m.put("editorHasUnsavedEdits", editing);
				m.put("note", "The user is editing these scripts in the Script Editor and has not saved them: their saved scripts were read");
			}
			return m;
		}));
	}

	// ------------------------------------------------------------------------------------------------ saving, going back (§5.4)

	/** save_stack: the app's autosave done now, by its rules (Can't Modify, keepChanges); the user's unsaved Script Editor edits are theirs */
	private static HzMcp.Reply save(Map<String, Object> a) throws HzMcp.ToolError {
		Object[] got = onEdt(() -> {
			OStack st = stackInFront();
			if (st.tooNew != null) throw new HzMcp.ToolError("Not saved: " + st.tooNew + " HyperZebra does not write it.");
			List<Object> editing = new ArrayList<>();
			for (ScriptArea area : ScriptEditor.openAreas())
				if (!area.saved && area.isEditable() && area.object != null && HzMcp.key(area.object) != null) editing.add(HzMcp.key(area.object));
			return new Object[] {st, editing};
		});
		OStack st = (OStack) got[0];
		XMLwrite w = st.saveXML;
		if (w == null) throw new HzMcp.ToolError("HyperZebra does not save this stack (it has no file of its own)");
		boolean due = w.needsSave();
		if (!w.saveIfNeeded()) throw new HzMcp.ToolError("Not saved: " + StackSaving.reason(w.lastError) + " (HyperZebra tells the user and keeps trying)");
		boolean left = w.needsSave();
		Map<String, Object> m = live(LspJson.obj("saved", due && !left, "path", fileOf(st).getPath()));
		if (!due) m.put("note", "Nothing was waiting to be written: the app's autosave had written it");
		else if (left) m.put("note", st.cantModify ? "Not written: the stack can't be modified, and what runs changed is not kept (only the user's and the assistants' edits are)"
			: "Not written: the stack keeps no changes of its own play (keepChanges false); only the user's and the assistants' edits are");
		else m.put("note", "Written now, as the app's autosave writes it");
		if (HzMcp.str(a, "mode") != null) m.put("mode", "The app saves the whole stack by its own rules: mode is for hz mcp's working copy");
		@SuppressWarnings("unchecked") List<Object> editing = (List<Object>) got[1];
		if (!editing.isEmpty()) m.put("editorHasUnsavedEdits", editing);
		return new HzMcp.Reply().json(m);
	}

	/**
	 * reset_stack: the stack put back as the copy in Stack Backups has it (made before an AI assistant's first change to it
	 * this session), after the user says so each time; the stack as it is now is copied there first; it closes and opens again
	 */
	private static HzMcp.Reply reset(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		Object[] got = onEdt(() -> {
			OStack st = stackInFront();
			refuseReopen(st, "put back");
			File backup = backupOf(st);
			if (backup == null || !backup.exists())
				throw new HzMcp.ToolError("There is no copy to go back to: HyperZebra copies a stack into Stack Backups before an AI assistant first changes its "
					+ "cards and parts in a session, and it has not done so for this stack. Edit ▸ Undo and the Script Editor's history take back what they keep.");
			return new Object[] {st, stackLabel(st), StackBackup.sourceOf(st), backup};
		});
		OStack st = (OStack) got[0];
		String label = (String) got[1];
		File source = (File) got[2], backup = (File) got[3];
		if (!answered(Sandbox.confirmAi(requester, Sandbox.AI_REVERT, label + "\n" + backup.getPath())))
			throw new HzMcp.ToolError("The user did not let " + requester + " put " + label + " back: nothing was changed");
		File kept = keepNow(st, source, requester);
		Map<String, Object> m = reopenAfter(st, source, () -> {
			try { restore(backup, source); }
			catch (IOException e) { throw new HzMcp.ToolError("Could not put the copy back (" + e.getMessage() + "): the stack as it was is in " + kept.getPath()); }
			return LspJson.obj("reverted", true, "from", backup.getPath());
		});
		m.put("kept", kept.getPath());
		return new HzMcp.Reply().json(m);
	}

	/**
	 * godot_import: what was changed in the Godot project put into the stack's file (HzMcpGodot, as hz mcp's own), after the
	 * user says so each time: merged before anything is written (conflicts: nothing changes), the stack as it is now copied
	 * into Stack Backups, closed, written, opened again
	 */
	private static HzMcp.Reply godotImport(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String take = HzMcp.str(a, "take");
		if (take != null && !take.equals("godot") && !take.equals("stack")) throw new HzMcp.ToolError("take is \"godot\" or \"stack\"");
		String folderPath = HzMcp.need(a, "folder");
		Object[] got = onEdt(() -> {
			OStack st = stackInFront();
			refuseReopen(st, "changed");
			return new Object[] {st, stackLabel(st), StackBackup.sourceOf(st)};
		});
		OStack st = (OStack) got[0];
		String label = (String) got[1];
		File source = (File) got[2];
		if (source == null) throw new HzMcp.ToolError("The stack has no file yet: nothing to import into");
		File folder = HzMcp.besideStack(folderPath, source);
		if (!answered(Sandbox.allowAiEdit(requester, label)))
			throw new HzMcp.ToolError("The user did not allow " + requester + " to change the cards and parts of " + label + " (asked once a session)");
		if (!answered(Sandbox.confirmAi(requester, Sandbox.AI_GODOT_IMPORT, label + "\n" + folder.getPath())))
			throw new HzMcp.ToolError("The user did not let " + requester + " bring the Godot project's changes into " + label + ": nothing was changed");
		backUp(source, requester);
		saveNow(st);
		HzMcpGodot.Back back = HzMcpGodot.prepare(folder, source, take);
		File kept = keepNow(st, source, requester);
		Map<String, Object> m = reopenAfter(st, source, back::write);
		m.put("kept", kept.getPath());
		return new HzMcp.Reply().json(m);
	}

	/** A stack that is put back or changed wholesale: not a newer HyperZebra's, not one that can't be modified, nothing unsaved in the Script Editor */
	private static void refuseReopen(OStack st, String what) throws HzMcp.ToolError {
		refuseUnchangeable(st);
		for (ScriptArea area : ScriptEditor.openAreas())
			if (!area.saved && area.isEditable() && area.object != null)
				throw new HzMcp.ToolError("The user is editing the script of " + ScriptHistory.labelOf(area.object) + " in the Script Editor and has not saved it: "
					+ "ask them to save or discard their changes first (the stack is not " + what + ")");
	}

	/** The stack's changes written now (its file then holds it as it is) */
	private static void saveNow(OStack st) throws HzMcp.ToolError {
		XMLwrite w = st.saveXML;
		if (w != null && !w.saveIfNeeded()) throw new HzMcp.ToolError("The stack could not be saved first (" + StackSaving.reason(w.lastError) + "): nothing was changed");
	}

	/** The stack saved and copied into Stack Backups as it is now; the copy */
	private static File keepNow(OStack st, File source, String requester) throws HzMcp.ToolError {
		saveNow(st);
		try { return StackBackup.keepForAssistant(source, requester); }
		catch (IOException | RuntimeException x) {
			throw new HzMcp.ToolError("Nothing was changed: HyperZebra could not keep a copy of the stack in Stack Backups first (" + x.getMessage() + ")");
		}
	}

	/** The work done on the stack's file between closing the stack in the app and opening it again; its reply */
	private interface FileWork { Map<String, Object> run() throws HzMcp.ToolError; }

	/**
	 * Closes the stack in the app (its close messages; its changes are saved), does work on its file, then opens it again (its
	 * open messages, as the user's open): the reply of work with the stack opened ("stack", "currentCard"). The stack's working
	 * folder (a stack file's) is dropped in between, so the stack is read again from the file.
	 */
	private static Map<String, Object> reopenAfter(OStack st, File source, FileWork work) throws HzMcp.ToolError {
		File file = st.file;
		TTalk.runOnScriptThread(() -> { if (PCARD.pc != null && PCARD.pc.stack == st) PCARD.closeCurrentStack(); }, true);
		long until = System.currentTimeMillis() + 60_000;
		while (onEdt(() -> PCARD.pc != null && PCARD.pc.stack == st && st.cdCacheList != null)) {
			if (System.currentTimeMillis() > until) throw new HzMcp.ToolError("The stack did not close (the user kept it open, or its scripts are busy): nothing was changed");
			sleep(50);
		}
		Map<String, Object> m;
		try {
			m = work.run();
		} finally {
			if (file != null) StackBundle.discard(file);
			openInApp(source, true);
		}
		m = live(m);
		m.putAll(waitInFront(source, 60_000));
		return m;
	}

	/** source replaced by the copy backup (a file, or a folder put in its place) */
	private static void restore(File backup, File source) throws IOException {
		java.nio.file.Path to = source.toPath();
		if (!backup.isDirectory()) {
			java.nio.file.Path tmp = to.resolveSibling(source.getName() + ".putback.tmp");
			java.nio.file.Files.copy(backup.toPath(), tmp, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			tmp.toFile().setLastModified(System.currentTimeMillis()); // (read again: StackBundle sees the file changed)
			java.nio.file.Files.move(tmp, to, java.nio.file.StandardCopyOption.REPLACE_EXISTING, java.nio.file.StandardCopyOption.ATOMIC_MOVE);
			return;
		}
		java.nio.file.Path aside = to.resolveSibling(source.getName() + ".putback-old");
		CliSession.deleteTree(aside);
		java.nio.file.Files.move(to, aside);
		try {
			copyTree(backup.toPath(), to);
		} catch (IOException e) {
			CliSession.deleteTree(to);
			java.nio.file.Files.move(aside, to);
			throw e;
		}
		CliSession.deleteTree(aside);
	}

	private static void copyTree(java.nio.file.Path from, java.nio.file.Path to) throws IOException {
		try (java.util.stream.Stream<java.nio.file.Path> all = java.nio.file.Files.walk(from)) {
			for (java.nio.file.Path p : (Iterable<java.nio.file.Path>) all::iterator) {
				java.nio.file.Path t = to.resolve(from.relativize(p).toString());
				if (java.nio.file.Files.isDirectory(p)) java.nio.file.Files.createDirectories(t);
				else java.nio.file.Files.copy(p, t, java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		}
	}

	// ------------------------------------------------------------------------------------------------ other stacks (§5.5)

	/** open_stack: the stack opened in the app as the user opens one, after the user says so (once a session per assistant and stack) */
	private static HzMcp.Reply openStack(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		File f = stackFileOf(HzMcp.need(a, "path"));
		boolean startUp = HzMcp.bool(a, "run_startup", true);
		Map<String, Object> inFront = onEdt(() -> {
			OStack st = front();
			return st != null && same(fileOf(st), f) ? live(LspJson.obj("opened", false, "note", "It is the stack in front already")) : null;
		});
		if (inFront != null) { inFront.putAll(waitInFront(f, 1000)); return new HzMcp.Reply().json(inFront); }
		if (!answered(Sandbox.allowAiStack(requester, Sandbox.AI_OPEN, f.getPath())))
			throw new HzMcp.ToolError("The user did not let " + requester + " open " + f.getPath() + " in HyperZebra (asked once a session): nothing was opened");
		Sandbox.stackOpened(f); // (the user let it open: as their own Open Stack…)
		boolean locked = openInApp(f, startUp);
		Map<String, Object> m = live(LspJson.obj("opened", true));
		if (!startUp && !locked) m.put("note", "Opened with its messages: there was no card to lock them from");
		if (a.get("password") != null) m.put("password", "HyperZebra asks the user for a stack's password itself");
		m.putAll(waitInFront(f, 60_000));
		return new HzMcp.Reply().json(m);
	}

	/** new_stack: a new stack made as File ▸ New Stack… makes it, then opened, after the user says so */
	private static HzMcp.Reply newStack(String requester, Map<String, Object> a) throws HzMcp.ToolError {
		String path = HzMcp.need(a, "path");
		File f = new File(path.toLowerCase(Locale.ROOT).endsWith(".hzb") ? path : path + ".hzb").getAbsoluteFile();
		int w = HzMcp.num(a, "width", 512), h = HzMcp.num(a, "height", 342);
		if (w < 64 || h < 64 || w > 8192 || h > 8192) throw new HzMcp.ToolError("width and height: 64 to 8192");
		if (f.exists()) throw new HzMcp.ToolError("There is a file there already: " + f.getPath());
		if (f.getParentFile() == null || !f.getParentFile().isDirectory()) throw new HzMcp.ToolError("No such folder: " + f.getParent());
		if (!answered(Sandbox.allowAiStack(requester, Sandbox.AI_NEW_STACK, f.getPath())))
			throw new HzMcp.ToolError("The user did not let " + requester + " make " + f.getPath() + " (asked once a session): nothing was made");
		Boolean made = onEdt(() -> GMenuBrowse.createNewStack(f, w, h, null));
		if (!made) throw new HzMcp.ToolError("The stack could not be made: " + f.getPath());
		Sandbox.stackOpened(f);
		openInApp(f, true);
		Map<String, Object> m = live(LspJson.obj("created", true));
		m.putAll(waitInFront(f, 60_000));
		return new HzMcp.Reply().json(m);
	}

	/** A stack the assistant named: an .hzb file or folder (a HyperCard stack is converted first) */
	private static File stackFileOf(String path) throws HzMcp.ToolError {
		File given = new File(path).getAbsoluteFile();
		if (given.getName().equals("_stack.xml") && given.getParentFile() != null) given = given.getParentFile();
		if (!given.exists()) throw new HzMcp.ToolError("No such stack: " + path);
		if (given.isDirectory() ? !new File(given, "_stack.xml").isFile() && !StackBundle.isTextForm(given) : !given.getName().toLowerCase(Locale.ROOT).endsWith(".hzb"))
			throw new HzMcp.ToolError("Not a HyperZebra stack (an .hzb file or folder): " + path + " (convert_hypercard makes one of a HyperCard stack)");
		try { return given.getCanonicalFile(); } catch (IOException e) { return given; }
	}

	private static boolean same(File x, File y) {
		try { return x.getCanonicalFile().equals(y.getCanonicalFile()); } catch (IOException e) { return x.getAbsoluteFile().equals(y.getAbsoluteFile()); }
	}

	/** Opens the stack in the app as the user's open does (on the script thread, after what is queued); without its messages when
	 *  startUp is false and there is a card to lock them from. Whether they were locked */
	private static boolean openInApp(File f, boolean startUp) {
		String open = "open stack " + TTalk.quoteLiteral(f.getPath());
		boolean[] locked = {false};
		if (startUp) { TTalk.CallMessage(open, "", null, false, true); return false; }
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		TTalk.runOnScriptThread(() -> {
			try {
				OStack st = HZ.stack();
				if (st == null || st.curCard == null) { TTalk.CallMessage(open, "", null, false, true); return; }
				boolean was = TTalk.lockMessages;
				TTalk.lockMessages = true;
				locked[0] = true;
				try { TTalk.runExternalStatement(open, st.curCard); }
				catch (xTalkException x) { System.err.println("[live link] " + open + ": " + x.getMessage()); }
				finally { TTalk.lockMessages = was; }
			} finally { done.countDown(); }
		}, true);
		try { done.await(60, java.util.concurrent.TimeUnit.SECONDS); } catch (InterruptedException x) { Thread.currentThread().interrupt(); }
		return locked[0];
	}

	/** Until the stack in front is f (up to millis), then the stack and its card shown; a note when it is not there */
	private static Map<String, Object> waitInFront(File f, long millis) throws HzMcp.ToolError {
		long until = System.currentTimeMillis() + millis;
		for (;;) {
			Map<String, Object> m = onEdt(() -> {
				OStack st = front();
				if (st == null || !same(fileOf(st), f)) return null;
				HzMcp v = HzMcp.viewOf(st, fileOf(st));
				return LspJson.obj("stack", st.name, "path", fileOf(st).getPath(), "cards", st.cardIdList.size(), "currentCard", v.cardHead(st.curCard));
			});
			if (m != null) { waitForScripts(3000); return m; }
			if (System.currentTimeMillis() > until)
				return LspJson.obj("note", "The stack is not in front of HyperZebra's card window yet (it is still opening, the user was asked something, or it could not be opened): get_stack reads the one in front");
			sleep(100);
		}
	}

	private static void sleep(long millis) throws HzMcp.ToolError {
		try { Thread.sleep(millis); } catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new HzMcp.ToolError("Interrupted"); }
	}

	// ------------------------------------------------------------------------------------------------ a copy for hz mcp (§5.6)

	/**
	 * front_stack (hz mcp's file tools: not a tool of its own): the stack in front's file as the user has it, so that hz mcp
	 * writes nothing over it (unpack_stack, pack_stack, migrate_stacks); stack null when none is open
	 */
	private static HzMcp.Reply frontStack() throws HzMcp.ToolError {
		return new HzMcp.Reply().json(LspJson.obj("stack", onEdt(() -> {
			OStack st = front();
			if (st == null) return null;
			XMLwrite w = st.saveXML;
			return LspJson.obj("name", st.name, "path", fileOf(st).getPath(), "unsaved", w != null && w.needsSave());
		})));
	}

	/**
	 * copy_stack (hz mcp's run_tests, godot_check, godot_export: not a tool of its own): the stack in front written now by the
	 * app's rules and its folder copied into a new temporary folder, as a .hzb folder; hz mcp works on the copy and removes it
	 */
	private static HzMcp.Reply copyStack() throws HzMcp.ToolError {
		OStack st = onEdt(LiveLinkTools::stackInFront);
		if (st.file == null) throw new HzMcp.ToolError("The stack has no file yet");
		File source = StackBackup.sourceOf(st);
		File from = st.file.getAbsoluteFile().getParentFile();
		String name = source == null ? from.getName() : source.getName();
		if (!name.toLowerCase(Locale.ROOT).endsWith(".hzb")) name += ".hzb";
		XMLwrite w = st.saveXML;
		File to;
		try {
			to = new File(java.nio.file.Files.createTempDirectory("hz-live-copy").toFile(), name);
			Object lock = w != null ? w : st;
			synchronized (lock) { // (the autosave does not write while the files are copied)
				if (w != null && !w.saveIfNeeded()) throw new HzMcp.ToolError("The stack could not be saved first: " + StackSaving.reason(w.lastError));
				StackSaving.copyBundle(from.toPath(), to.toPath(), st.file.getName());
				java.nio.file.Files.copy(st.file.toPath(), new File(to, st.file.getName()).toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
			}
		} catch (IOException e) {
			throw new HzMcp.ToolError("Could not copy the stack: " + e.getMessage());
		}
		return new HzMcp.Reply().json(LspJson.obj("copy", to.getPath(), "stackFile", source == null ? from.getPath() : source.getPath(), "stack", st.name));
	}

	// ------------------------------------------------------------------------------------------------ the stack in front

	/** The stack the card window shows, or null (EDT) */
	static OStack front() {
		OStack st = PCARDFrame.pc == null ? null : PCARDFrame.pc.stack;
		return st == null || st.curCard == null || st.cdCacheList == null || st.cardIdList == null || st.cardIdList.isEmpty() ? null : st;
	}

	/** The stack in front, or the error that none is open (EDT) */
	// ------------------------------------------------------------------------------------------------ what the user is doing

	/**
	 * get_user_focus: what the user has in front (the stack, card, tool), selected (a part with the button, field or shape
	 * tool; the text selected in the field they type in) and open (the Script Editor's tab: its object, the caret's line,
	 * the text selected, unsaved), the errors the app met, and marks that change with the user's edits (wait_for_user
	 * compares them). On the event thread.
	 */
	private static Map<String, Object> userFocus() throws HzMcp.ToolError {
		OStack st = stackInFront();
		HzMcp v = view();
		Map<String, Object> m = live(LspJson.obj("stack", st.name, "path", fileOf(st).getPath()));
		m.put("card", v.cardHead(st.curCard));
		m.put("tool", toolName());
		OObject sel = AuthoringUndoView.selection();
		if (sel != null && TTalk.stackOf(sel) == st) m.put("selectedPart", partOf(v, sel));
		OField f = TTalk.openField;
		if (f != null && TTalk.stackOf(f) == st) {
			Map<String, Object> fm = partOf(v, f);
			String t = f.getSelectedText();
			if (t != null && !t.isEmpty()) fm.put("selectedText", cut(t));
			m.put("typingIn", fm);
		}
		ScriptArea area = ScriptEditor.selectedArea();
		if (area != null && area.object != null && ScriptEditor.tabPane != null && ScriptEditor.tabPane.isShowing()) {
			Map<String, Object> e = partOf(TTalk.stackOf(area.object) == st ? v : null, area.object);
			e.put("line", area.caretLine() + 1);
			String t = area.getSelectedText();
			if (t != null && !t.isEmpty()) e.put("selectedText", cut(t));
			if (!area.saved) e.put("unsaved", true);
			if (area.errorLine >= 0) e.put("errorLine", area.errorLine + 1);
			e.put("textMark", Integer.toHexString(area.getText().hashCode()));
			List<String> tabs = new ArrayList<>();
			for (int i = 0; i < ScriptEditor.tabPane.getTabCount(); i++) {
				ScriptArea t2 = ScriptEditor.areaAt(i);
				if (t2 != null && t2.object != null) tabs.add(HzMcp.key(t2.object) + (t2.saved ? "" : " (unsaved)"));
			}
			e.put("tabs", tabs);
			m.put("scriptEditor", e);
		}
		int errors = AppErrorLog.count();
		m.put("appErrors", errors);
		for (AppErrorLog.Entry e : AppErrorLog.since(errors - 1, 1)) m.put("lastError", AppErrorLog.json(e, v, st));
		m.put("editMark", Long.toHexString(java.util.Objects.hash(AuthoringUndo.serial, ScriptHistory.of(st).saves.size(), st.cardIdList.size(),
			partCount(st.curCard), st.curCard == null ? 0 : partCount(st.curCard.bg))));
		return m;
	}

	private static Map<String, Object> partOf(HzMcp v, OObject o) {
		Map<String, Object> p = LspJson.obj("object", HzMcp.key(o));
		if (v != null) try { p.put("ref", v.ref(o)); } catch (RuntimeException ignored) { }
		if (o.name != null && !o.name.isEmpty()) p.put("name", o.name);
		return p;
	}

	private static int partCount(OCardBase c) { return c == null || c.partsList == null ? 0 : c.partsList.size(); }

	private static String cut(String t) { return t.length() > 2000 ? t.substring(0, 2000) + " …" : t; }

	/** the tool as the tool function gives it (browse tool, button tool, brush tool …) */
	private static String toolName() {
		Result r = new Result();
		try { if (ToolsUI.toolFunction("tool", new String[0], null, null, true, r) && r.theResult != null) return r.theResult; }
		catch (xTalkException | RuntimeException ignored) { }
		return "browse tool";
	}

	/** get_app_errors: the script errors HyperZebra met (the dialogs the user saw), newest last; since: after that number */
	private static Map<String, Object> appErrors(Map<String, Object> a) {
		int since = a.get("since") instanceof Number n ? n.intValue() : 0;
		int limit = a.get("limit") instanceof Number n ? Math.max(1, Math.min(100, n.intValue())) : 20;
		OStack st = front();
		HzMcp v = null;
		if (st != null) try { v = view(); } catch (HzMcp.ToolError ignored) { }
		List<Object> list = new ArrayList<>();
		for (AppErrorLog.Entry e : AppErrorLog.since(since, limit)) list.add(AppErrorLog.json(e, v, st));
		return live(LspJson.obj("count", AppErrorLog.count(), "errors", list, "note",
			"The script errors HyperZebra met since it started (the newest 100 are kept), oldest first: the dialogs the user saw. "
			+ "byAssistant: in a run an assistant started. since: the number of the last one read, for the ones after it."));
	}

	private static OStack stackInFront() throws HzMcp.ToolError {
		OStack st = front();
		if (st == null) throw noStack();
		return st;
	}

	private static HzMcp.ToolError noStack() {
		return new HzMcp.ToolError("No stack is open in HyperZebra: ask the user to open the stack (or detach_app, then open_stack to work on a copy)");
	}

	/** hz mcp's view of the stack in front (EDT) */
	private static HzMcp view() throws HzMcp.ToolError {
		OStack st = front();
		if (st == null) throw noStack();
		return HzMcp.viewOf(st, fileOf(st));
	}

	/** The stack's file as the user knows it: the .hzb (not its working folder), the folder of a folder stack */
	static File fileOf(OStack st) {
		File f = st.file != null ? st.file : st.path != null && !st.path.isEmpty() ? new File(st.path) : null;
		if (f == null) return new File(st.name == null ? "" : st.name);
		File host = StackBundle.host(f);
		if (host != null) f = host;
		if (f.getName().equals("_stack.xml") || f.getName().equals("toc.xml")) { File p = f.getParentFile(); if (p != null) f = p; }
		return f;
	}

	private static Object liveIfMap(Object o) {
		if (!(o instanceof Map<?, ?> om)) return o;
		Map<String, Object> m = new LinkedHashMap<>();
		for (Map.Entry<?, ?> x : om.entrySet()) m.put(String.valueOf(x.getKey()), x.getValue());
		return live(m);
	}

	/** The reply marked as about the stack open in HyperZebra */
	private static Map<String, Object> live(Map<String, Object> m) {
		Map<String, Object> out = LspJson.obj("live", true);
		out.putAll(m);
		return out;
	}

	/** A line in the Script Editor's status line, when it is open */
	private static void notice(String text) {
		OStack st = PCARDFrame.pc == null ? null : PCARDFrame.pc.stack;
		ScriptEditor editor = st == null ? null : st.scriptEditor;
		if (editor != null && editor.isVisible()) editor.notice(text);
	}

	static <T> T onEdt(Work<T> w) throws HzMcp.ToolError {
		if (SwingUtilities.isEventDispatchThread()) return w.run();
		Object[] out = {null};
		HzMcp.ToolError[] failed = {null};
		RuntimeException[] broke = {null};
		java.util.function.BooleanSupplier givenUp = GIVEN_UP.get(); // (a question asked on the EDT: answered() there too)
		try {
			SwingUtilities.invokeAndWait(() -> {
				GIVEN_UP.set(givenUp);
				try { out[0] = w.run(); }
				catch (HzMcp.ToolError e) { failed[0] = e; }
				catch (RuntimeException e) { broke[0] = e; }
				finally { GIVEN_UP.remove(); }
			});
		} catch (InterruptedException e) {
			Thread.currentThread().interrupt();
			throw new HzMcp.ToolError("Interrupted");
		} catch (java.lang.reflect.InvocationTargetException e) {
			throw new RuntimeException(e.getCause());
		}
		if (failed[0] != null) throw failed[0];
		if (broke[0] != null) throw broke[0];
		@SuppressWarnings("unchecked") T t = (T) out[0];
		return t;
	}
}
