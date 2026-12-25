import java.lang.reflect.Field;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;

/** Part editing history. Stores model values, never Swing components or compiled scripts.
 * Changes are applied to the original objects so open inspectors and background data keep
 * their references. Only values changed by the edit are restored. The editor's side (Undo/Redo from the menu, the
 * selection taken back, the menu items) is AuthoringUndoView's; here it is reached through UiHost. */
final class AuthoringUndo {
    private static final int LIMIT = 100;
    /** Counts the edits made, undone and redone (an AI assistant's wait_for_user notices the user's edits by it) */
    static volatile long serial;
    private final ArrayDeque<Edit> undo = new ArrayDeque<>();
    private final ArrayDeque<Edit> redo = new ArrayDeque<>();
    private OCard context;
    private boolean restoring;
    /** The part selected after the edit restored last (AuthoringUndoView selects it again) */
    OObject restoredSelection;

    /** The history of the stack in the card window, for its current card (null when there is none) */
    static AuthoringUndo current() {
        OStack stack = HZ.stack();
        if (stack == null || stack.authoringUndo == null) return null;
        AuthoringUndo history = stack.authoringUndo;
        history.context(stack.curCard);
        return history;
    }

    void context(OCard card) {
        if (context != card) {
            undo.clear();
            redo.clear();
            context = card;
            restoredSelection = null;
            typing = null;
        }
    }

    static Snapshot capture() {
        AuthoringUndo h = current();
        return h == null || h.restoring || h.context == null ? null : h.snapshot();
    }

    /** The same with the display effects of these too: parts and cards other than the current one's (a pixel filter's new name) */
    static Snapshot captureEffects(List<OObject> also) {
        Snapshot s = capture();
        if (s != null) s.effectsOf(also);
        return s;
    }

    Snapshot snapshot() { return new Snapshot(this, context); }

    static void commit(Snapshot before) { commit(before, null); }

    /** An edit that is not a set of field values (the tile editor's cells: TileEdit.Change): it takes itself back and does itself again */
    interface Step { void undo(); void redo(); }

    /** A step done on the card being edited is the newest to undo */
    static void commitStep(Step step) {
        if (step == null) return;
        AuthoringUndo h = current();
        if (h == null || h.restoring) return;
        h.typing = null;
        serial++;
        h.undo.push(new Edit(List.of(), null, null, step));
        while (h.undo.size() > LIMIT) h.undo.removeLast();
        h.redo.clear();
        updateMenus();
    }

    /**
     * An edit made while typing in a text field of an info window or the inspector ({@code field}): the keystrokes in a row
     * in the same field are one step to undo (the name as it was before the typing), not one per character.
     */
    static void commitTyping(Snapshot before, Object field) { commit(before, field); }

    /** The typing in {@code field} ended (it lost the focus): the next keystroke there starts a new step. */
    static void endTyping(Object field) {
        OStack stack = HZ.stack();
        AuthoringUndo h = stack == null ? null : stack.authoringUndo;
        if (h != null && h.typing == field) h.typing = null;
    }

    private static void commit(Snapshot before, Object field) {
        if (before == null || before.history != current() || before.history.context != before.card) return;
        before.history.record(before, field);
        updateMenus();
    }

    /** The text field whose typing the newest step holds (more typing there joins it), or null. */
    private Object typing;

    void record(Snapshot before) { record(before, null); }

    void record(Snapshot before, Object field) {
        if (restoring || context != before.card) return;
        Snapshot after = snapshot();
        after.effectsOf(before.also);
        List<Change> changes = new ArrayList<>();
        for (Map.Entry<Key, Object> entry : before.values.entrySet()) {
            Key key = entry.getKey();
            if (after.values.containsKey(key) && !Objects.equals(entry.getValue(), after.values.get(key)))
                changes.add(new Change(key, entry.getValue(), after.values.get(key)));
        }
        if (changes.isEmpty()) return; // Clicking, cancelled dialogs and boundary moves are not edits.
        if (field != null && field == typing && !undo.isEmpty() && redo.isEmpty()) {
            // more typing in the same field: the step keeps the values from before the typing began
            Edit top = undo.pop();
            List<Change> merged = new ArrayList<>(top.changes);
            for (Change c : changes) {
                int at = -1;
                for (int i = 0; i < merged.size(); i++) if (merged.get(i).key.equals(c.key)) { at = i; break; }
                if (at < 0) merged.add(c);
                else merged.set(at, new Change(c.key, merged.get(at).before, c.after));
            }
            merged.removeIf(c -> Objects.equals(c.before, c.after));
            if (!merged.isEmpty()) undo.push(new Edit(merged, top.beforeSelection, after.selection, null));
            else typing = null; // typed back to what it was: no step
            markChanged(changes);
            return;
        }
        typing = field;
        undo.push(new Edit(changes, before.selection, after.selection, null));
        while (undo.size() > LIMIT) undo.removeLast();
        redo.clear();
        markChanged(changes);
    }

    /** The edit restored last was a Step (nothing to build again) */
    boolean lastWasStep;

    boolean canUndo() { return !undo.isEmpty(); }
    /** The newest step to undo (null: none): an edit made a step when this is another one after it (an AI assistant's change) */
    Object newest() { return undo.peek(); }
    boolean canRedo() { return !redo.isEmpty(); }

    boolean restore(boolean forward) {
        ArrayDeque<Edit> from = forward ? redo : undo;
        if (from.isEmpty()) return false;
        Edit edit = from.peek();
        typing = null;
        restoring = true;
        try {
            lastWasStep = edit.step != null;
            if (edit.step != null) { if (forward) edit.step.redo(); else edit.step.undo(); }
            for (Change c : edit.changes) c.key.set(forward ? c.after : c.before);
            markChanged(edit.changes);
            restoredSelection = forward ? edit.afterSelection : edit.beforeSelection;
            from.pop();
            (forward ? undo : redo).push(edit);
        } finally { restoring = false; }
        return true;
    }

    private static void markChanged(List<Change> changes) {
        serial++;
        for (Change c : changes) {
            Object target = c.key.target;
            if (target instanceof OStack) ((OStack) target).changed = true;
            else if (target instanceof OBehavior) ((OBehavior) target).stack.changed = true;
            else if (target instanceof OCardBase) ((OCardBase) target).changed = true;
            else if (target instanceof OObject && ((OObject) target).parent instanceof OCardBase)
                ((OCardBase) ((OObject) target).parent).changed = true;
            else if (target instanceof OBgFieldData) ((OBgFieldData) target).card.changed = true;
            else if (target instanceof OBgButtonData) ((OBgButtonData) target).card.changed = true;
            if (target instanceof OTileLayer tl) tl.changedAll(); // (a tile layer's look: drawn again)
            else if (target instanceof OTileset ts) ts.changed();
            else if (target instanceof OSprite s) s.changed();
        }
    }


    static boolean attached(OObject object) {
        return object != null && object.parent instanceof OCardBase
            && (((OCardBase) object.parent).partsList.contains(object)
				|| (object instanceof OShape && ((OCardBase)object.parent).shapeList.contains(object))
				|| (object instanceof OPanel && ((OCardBase)object.parent).panelList.contains(object)));
    }



    /** The Undo and Redo menu items enabled as the history allows (the desktop's menus) */
    static void updateMenus() { UiHost.get().authoringUndoUpdateMenus(); }

    static boolean editsParts(String command) {
        return Arrays.asList("new button", "new field", "new panel", "delete button", "delete field",
            "cut button", "cut field", "paste button", "paste field", "bring closer", "send farther")
            .contains(command.toLowerCase(java.util.Locale.ROOT));
    }

    static final class Snapshot {
        final AuthoringUndo history;
        final OCard card;
        final OObject selection;
        final Map<Key, Object> values = new LinkedHashMap<>();
        List<OObject> also = List.of();
        void effectsOf(List<OObject> objects) {
            also = objects;
            for (OObject o : objects) {
                fields(o, OObject.class, "effects");
                if (o instanceof OCardBase) fields(o, OCardBase.class, "pictureEffects");
            }
        }
        Snapshot(AuthoringUndo history, OCard card) {
            this.history = history;
            this.card = card;
            selection = UiHost.get().authoringUndoSelection();
            if (card == null) return;
            fields(card.stack,OObject.class,"effects name width height");
            fields(card.stack,OStack.class,"shows pixelEffects behaviors panelTemplates lastPanelTemplateId actions tilesets2d look3D spaceStyles3D defaultSpaceStyle3D volumeSize3D");
            for (OTileset t : card.stack.tilesets2d) { fields(t, OObject.class, "name"); fields(t, OTileset.class, "picture tileW tileH spacing margin tiles terrains"); }
            for (OBehavior b : card.stack.behaviors) fields(b, OObject.class, "name scriptList");
            fields(card,OCard.class,"timelines shows marked cantDelete dontSearch");
            if (card.bg != null) fields(card.bg,OBackground.class,"cantDelete dontSearch");
            layer(card);
            if (card.bg != null) layer(card.bg);
            List<OCard> cards = new ArrayList<>(card.stack.cdCacheList);
            if (!cards.contains(card)) cards.add(card);
            for (OCard cd : cards) {
                if (cd.bgid != card.bgid) continue;
                fields(cd, OCard.class, "bgbtnList bgfldList");
                for (OBgButtonData b : cd.bgbtnList) fields(b, OBgButtonData.class, "check_hilite");
                for (OBgFieldData f : cd.bgfldList) fields(f, OBgFieldData.class, "text styleList");
            }
        }
        private static final String EMITTER_FIELDS = "x y depth emitRate duration cycle warmUp deleteWhenDone shape shapeA shapeB shapeC shapeD lifeMin lifeMax speedMin speedMax direction spread gravityX gravityY drag sizeStart sizeEnd sizeMiddle colorStart colorEnd colorMiddle opacityStart opacityEnd opacityMiddle spinMin spinMax angleMin angleMax particle tint blend attachTo offsetX offsetY space maxParticles seed emitting preset";
        /** What a sprite is saved with (OSprite.writeXML) */
        private static final String SPRITE_FIELDS = "x y w h rotation scaleX scaleY flipH flipV smooth pickable looping opacity blendMode depth icon animation frame region tint keyColors keyTolerance keyFeather animationRate fill vx vy tileCollide walkSpeed walkWays walkAnimation idleAnimation groups hitBox hitPixels hitCircle offscreenDelete offscreenMargin";
        private void layer(OCardBase layer) {
            layer.normalizeLayers();
            fields(layer,OObject.class,"effects name");
            fields(layer,OCardBase.class,"pictureEffects showPict");
            fields(layer, OCardBase.class, "partsList btnList fldList shapeList layeredParts panelList tileLayers emitters");
            // particle emitters (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4: the particle window's changes are undo steps)
            for (OEmitter em : layer.emitters) { fields(em, OObject.class, "name visible"); fields(em, OEmitter.class, EMITTER_FIELDS); }
            // sprites (SPRITE-GAMELOOP-SPEC-ja.md §6: each change in the Sprites window is an undo step), the spawned ones left out
            fields(layer, OCardBase.class, "sprites");
            for (OSprite s : layer.sprites) if (!s.spawned) {
                fields(s, OObject.class, "name behaviorId visible enabled obstacle scriptList checkpoints userProps stateRec");
                fields(s, OSprite.class, SPRITE_FIELDS);
            }
            for (OTileLayer tl : layer.tileLayers) { fields(tl, OObject.class, "name visible"); fields(tl, OTileLayer.class, "tilesetId originX originY depth opacity locked"); }
            for (OObject part : layer.partsList) {
                fields(part, OObject.class, "effects name panelId behaviorId text visible enabled obstacle left top width height scriptList checkpoints");
                if (part instanceof OButton)
                    fields(part, OButton.class, "color bgColor hiliteColor group check_hilite autoHilite hilite icon iconURI media sharedHilite showName style textAlign textFont textHeight textSize textStyle titleWidth selectedLine scaleIcon iconAspect blendMode blendLevel");
                else if (part instanceof OField)
                    fields(part, OField.class, "autoTab autoSelect dontSearch dontWrap color bgColor fixedLineHeight scroll sharedText showLines style textAlign textFont textHeight textSize textStyle wideMargins textOutlineWidth textOutlineColor selectedLine selectedStart selectedEnd multipleLines hilite styleList");
            }
            for (OPanel panel : layer.panelList) {
                fields(panel, OObject.class, "effects name behaviorId text visible scriptList checkpoints");
                fields(panel, OPanel.class, "values");
            }
            // 3D scenes (their nodes, emitters and settings) as their XML: one taken back whole when it changed
            if (layer.world3d != null && layer.world3d.scene3d != null) fields(layer.world3d, OShape.class, "scene3d");
            if(layer.shapeList!=null) for(OShape shape:layer.shapeList){
                if (shape.scene3d != null) fields(shape, OShape.class, "scene3d");
                fields(shape,OObject.class,"effects name panelId behaviorId visible obstacle left top width height scriptList checkpoints");
                fields(shape,OShape.class,"layer opacity blendMode rotation kind pathData pathGuide walkable text fontFamily fontSize bold sides fillColor strokeColor strokeWidth gradientStart gradientEnd radialGradient gradientX1 gradientY1 gradientX2 gradientY2 texturePng stretchTexture outlines shadows svgFilter");
            }
        }
        private void fields(Object target, Class<?> type, String names) {
            for (String name : names.split(" ")) {
                Key key = new Key(target, type, name);
                values.put(key, key.get());
            }
        }
    }

    // The field list above is explicit: adding a runtime cache or widget to a model can
    // never accidentally make it part of history. Mutable collections are copied twice,
    // on capture and on restore, so later edits cannot mutate an older snapshot.
    private static Object copy(Object value) {
        if (value instanceof ArrayList<?>) {
            ArrayList<Object> result = new ArrayList<>();
            for (Object item : (ArrayList<?>) value) result.add(copy(item));
            return result;
        }
        if (value instanceof java.util.TreeSet<?>) return new java.util.TreeSet<>((java.util.TreeSet<?>) value);
        if (value instanceof byte[]) return new BinaryValue(Base64.getEncoder().encodeToString((byte[])value));
        if (value instanceof OShape.Outline o) return new OShape.Outline(o.width,o.color);
        if (value instanceof java.util.LinkedHashMap<?,?> m) {
            // (a map of maps, a tileset's tiles: the inner ones copied too, they are changed in place)
            java.util.LinkedHashMap<Object,Object> r = new java.util.LinkedHashMap<>();
            for (Map.Entry<?,?> e : m.entrySet()) r.put(e.getKey(), copy(e.getValue()));
            return r;
        }
        if (value instanceof Scene3DPart p) return new SceneValue(Scene3DPart.xmlOf(p), p.world);
        if (value instanceof States.Rec r) return new StateValue(r.state, r.states, r.after, r.then);
        if (value instanceof double[] || value instanceof int[] || value instanceof String[]) return new ArrayValue(cloned(value));
        if (value instanceof OShape.Shadow s) return new OShape.Shadow(s.dx,s.dy,s.blur,s.spread,s.color);
        if (value instanceof styleClass) {
            styleClass s = (styleClass) value;
            return new StyleValue(s.textPosition, s.styleId);
        }
        return value;
    }
    private static Object live(Object value) {
        if (value instanceof List<?>) {
            ArrayList<Object> result = new ArrayList<>();
            for (Object item : (List<?>) value) result.add(live(item));
            return result;
        }
        if (value instanceof StyleValue) {
            StyleValue s = (StyleValue) value;
            return new styleClass(s.position, s.id);
        }
        if (value instanceof ArrayValue a) return cloned(a.array);
        if (value instanceof BinaryValue b) return Base64.getDecoder().decode(b.data);
        return copy(value);
    }
    private static Object cloned(Object array) {
        return array instanceof double[] d ? d.clone() : array instanceof int[] i ? i.clone() : ((String[]) array).clone();
    }
    private record StyleValue(int position, int id) {}
    /** An object's state machine as it is saved; its times are the running card's */
    private record StateValue(String state, String states, double after, String then) {}
    /** An array of numbers or words, equal when what is in it is */
    private record ArrayValue(Object array) {
        @Override public boolean equals(Object o) { return o instanceof ArrayValue a && java.util.Arrays.deepEquals(new Object[] {array}, new Object[] {a.array}); }
        @Override public int hashCode() { return java.util.Arrays.deepHashCode(new Object[] {array}); }
    }
    private record BinaryValue(String data) {}
    /** A 3D scene as its XML (Scene3DPart.xmlOf); made a part again for its shape when restored */
    private record SceneValue(String xml, boolean world) {}
    private static final class Key {
        final Object target;
        final Field field;
        Key(Object target, Class<?> type, String name) {
            this.target = target;
            try { field = type.getDeclaredField(name); field.setAccessible(true); }
            catch (ReflectiveOperationException e) { throw new IllegalStateException(e); }
        }
        Object get() {
            try {
                if (target instanceof OCardBase layer && field.getName().equals("sprites")) return copy(kept(layer));
                return copy(field.get(target));
            }
            catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        }
        private static ArrayList<OSprite> kept(OCardBase layer) {
            ArrayList<OSprite> kept = new ArrayList<>();
            for (OSprite s : layer.sprites) if (!s.spawned) kept.add(s);
            return kept;
        }
        void set(Object value) {
            try {
                if (target instanceof OCardBase layer && field.getName().equals("sprites")) {
                    // those there before or after are drawn again; the spawned ones are the running card's: they stay
                    for (OSprite s : kept(layer)) { s.changed(); layer.sprites.remove(s); }
                    int at = 0;
                    for (Object s : (List<?>) value) { layer.sprites.add(at++, (OSprite) s); ((OSprite) s).changed(); }
                    return;
                }
                if (field.getName().equals("stateRec")) { States.restore((OObject) target, value instanceof StateValue s ? new Object[] {s.state, s.states, s.after, s.then} : null); return; }
				if(target instanceof OShape shape && value instanceof SceneValue sv){
					shape.scene3d=Scene3DPart.fromXml(sv.xml(),shape,sv.world());
					return;
				}
				if(target instanceof OShape && (field.getName().equals("outlines")||field.getName().equals("shadows"))){
					@SuppressWarnings("unchecked") List<Object> current=(List<Object>)field.get(target);
					current.clear();current.addAll((List<?>)live(value));return;
				}
                field.set(target, live(value));
                if (field.getName().equals("scriptList")) {
                    OObject part = (OObject) target;
                    part.handlerList = null; part.handlerLineList = null; part.jit = null; HZ.scriptEpoch++;
                    part.stringList = null; part.typeList = null;
                }
                if (field.getName().equals("behaviorId") || field.getName().equals("behaviors")) {
                    if (target instanceof OObject o) o.behaviorCode = null;
                    HZ.scriptEpoch++;
                }
            } catch (IllegalAccessException e) { throw new IllegalStateException(e); }
        }
        public boolean equals(Object o) {
            return o instanceof Key && ((Key) o).target == target && ((Key) o).field.equals(field);
        }
        public int hashCode() { return System.identityHashCode(target) * 31 + field.hashCode(); }
    }
    private record Change(Key key, Object before, Object after) {}
    private record Edit(List<Change> changes, OObject beforeSelection, OObject afterSelection, Step step) {}
}
