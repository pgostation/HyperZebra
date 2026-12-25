import java.awt.*;
import java.awt.datatransfer.DataFlavor;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/**
 * The Timeline editor (タイムライン): a BGM, sound effects, part motions, card switches (stack timelines) and markers on
 * one time scale. Card Info's "Timeline…" edits the card's timelines, a part's "Animation…" the same with that part
 * chosen for new motions, Stack Info's "Timeline…" the stack's. Lanes show only what was added; the selected item's
 * values are edited below. Apply saves (one undo step of the stack); inside the editor every change is its own step
 * (⌘Z / ⇧⌘Z), and unapplied changes are asked about before another timeline, a new one or closing replaces them.
 * Several keyframes, switches, markers and sound clips can be selected (Shift-click, or a box dragged over empty lane
 * space) and are dragged, copied and pasted together; times snap to the playhead, markers, sounds and other keys.
 * Motions are grouped by part under a row that can be folded. The preview beside the lanes is drawn from a copy of the card
 * (MovieScene), so scrubbing or playing it here runs no script and leaves the card window and the playing timelines alone.
 * A part dragged in the preview (or a selected position motion nudged with the arrow keys) gets a position keyframe at the
 * playhead, with its motion made when it has none.
 */
final class TimelineEditor extends JDialog implements IdeHostable, UnappliedEdits {
	// the single-window IDE (GIde) shows this window as one of its tabs while it is up
	@Override public void setVisible(boolean visible){
		if(visible && GIde.showHosted(this)){  return; }
		if(!visible && GIde.isHosted(this)) GIde.unhost(this);
		super.setVisible(visible);
	}
	@Override public void toFront(){
		if(GIde.showHosted(this)) return;
		super.toFront();
	}
	@Override public void superSetVisible(boolean visible){ super.setVisible(visible); }
	/** Shown as a window or as a tab of the IDE. */
	boolean isOpen(){ return isVisible() || GIde.isHosted(this); }
	@Override public boolean belongsTo(OStack s){ return s==stack; }
	/** In the IDE it can be a short strip below the card (or a wide tab). */
	@Override public boolean dockable(){ return true; }

    private static TimelineEditor openEditor;
    private static final int LABEL_W=150, ROW_H=30, SECONDS_H=24, BEATS_H=16, PAD=10, PREVIEW_W=320;

    // ------------------------------------------------------------------------------------------------- the draft
    private static final class DraftMotion {
        int card;
        Timeline.Target target;
        Timeline.Property property;
        Timeline.PathBinding path;
        /** An EXPRESSION3D motion's expression (null for every other) */
        String channel;
        final List<Timeline.Key> keys=new ArrayList<>();
        DraftMotion(int card,Timeline.Target target,Timeline.Property property,Timeline.PathBinding path) {
            this(card,target,property,path,null);
        }
        DraftMotion(int card,Timeline.Target target,Timeline.Property property,Timeline.PathBinding path,String channel) {
            this.card=card;this.target=target;this.property=property;this.path=path;this.channel=channel;
        }
        /** Whether it moves the same thing as another motion would (a path and a position are one; expressions by name) */
        boolean same(int card,Timeline.Target target,Timeline.Property property,String channel) {
            Timeline.Property a=this.property==Timeline.Property.PATH?Timeline.Property.POSITION:this.property;
            Timeline.Property b=property==Timeline.Property.PATH?Timeline.Property.POSITION:property;
            return this.card==card && this.target.equals(target) && a==b && java.util.Objects.equals(this.channel,channel);
        }
        Timeline.Track track(List<Timeline.Key> keys) { return new Timeline.Track(target,property,keys,path,channel); }
    }
    private static final class Draft {
        String name;
        boolean stack;
        Show.Start start=Show.Start.MANUAL;
        Timeline.Target source;
        boolean loop;
        int end=-1;
        Show.Sound bgm;
        final List<Show.Sound> sounds=new ArrayList<>();
        final List<DraftMotion> motions=new ArrayList<>();
        final List<Show.Cut> cuts=new ArrayList<>();
        final List<Timeline.Marker> markers=new ArrayList<>();
        final List<Show.Tempo> tempo=new ArrayList<>();
    }
    /** A draft as plain values: compared to tell changes and kept for the editor's own undo. */
    private record MotionState(int card,Timeline.Target target,Timeline.Property property,Timeline.PathBinding path,String channel,List<Timeline.Key> keys) {}
    private record DraftState(String name,boolean stack,Show.Start start,Timeline.Target source,boolean loop,int end,Show.Sound bgm,
            List<Show.Sound> sounds,List<MotionState> motions,List<Show.Cut> cuts,List<Timeline.Marker> markers,List<Show.Tempo> tempo) {
        static DraftState of(Draft d) {
            List<MotionState> motions=new ArrayList<>();
            for (DraftMotion m:d.motions) motions.add(new MotionState(m.card,m.target,m.property,m.path,m.channel,List.copyOf(m.keys)));
            return new DraftState(d.name,d.stack,d.start,d.source,d.loop,d.end,d.bgm,List.copyOf(d.sounds),motions,List.copyOf(d.cuts),
                List.copyOf(d.markers),List.copyOf(d.tempo));
        }
        void into(Draft d) {
            d.name=name;d.stack=stack;d.start=start;d.source=source;d.loop=loop;d.end=end;d.bgm=bgm;
            d.sounds.clear();d.sounds.addAll(sounds);
            d.motions.clear();
            for (MotionState m:motions) { DraftMotion motion=new DraftMotion(m.card,m.target,m.property,m.path,m.channel); motion.keys.addAll(m.keys); d.motions.add(motion); }
            d.cuts.clear();d.cuts.addAll(cuts);
            d.markers.clear();d.markers.addAll(markers);
            d.tempo.clear();d.tempo.addAll(tempo);
        }
    }
    private enum Lane { BGM, SOUND, PART, MOTION, CUT, MARKER }
    /** The motions of one part (in the order they were added), shown under one row that can be folded. */
    private record PartGroup(int card,Timeline.Target target,List<Integer> motions) {}
    /** One row of the lanes: its kind and index (a sound effect, a motion). */
    private record Row(Lane lane,int index) {}
    /** The selected item: a row, and in it a key, a cut or a marker (item), -1 for the row itself. */
    private record Selection(Row row,int item) {}

    private final OStack stack;
    private final OCard card;
    private final boolean stackMode;
    private final Timeline.Target initialTarget;
    private final JComboBox<String> names=new JComboBox<>();
    private final JButton play=button("▶ Play","showPlay",this::togglePlay);
    private final JButton stopButton=button("■ Stop","showStop",this::stopAll);
    private final JButton add=button("+ Add","showAdd",null);
    private final JButton settings=button("Settings…","showSettings",this::editSettings);
    private final JButton apply=button("Apply","showApply",this::apply);
    private final JButton export=button("Export MP4…","showExport",()->exportMovie(false));
    private final JButton exportGif=button("Export GIF…","showExportGif",()->exportMovie(true));
    private final JButton silent=button("Play without sound","showSilent",()->startPlayback(true));
    private final JButton undoButton=menuButton("Undo","showUndo",()->undoEdit(false));
    private final JButton redoButton=menuButton("Redo","showRedo",()->undoEdit(true));
    private final JButton tryButton=button("Try in the Card Window","showTry",this::tryInCard);
    private final JButton cardAnimations=button("Card Animations…","showCardAnimations",this::openCardAnimations);
    /** The work range menu: start/end at the playhead (B/N, or Shift-drag on the ruler), clear, repeat. */
    private final JButton rangeButton=button("Range ▾","showRange",null);
    private final JCheckBoxMenuItem repeatRange=new JCheckBoxMenuItem(t("Repeat Range"),true);
    private final JLabel unapplied=new JLabel();
    /** All of the editor: in its own window, or in a tab of the IDE (its own window is hidden then, never active, and has no focus owner). */
    private final JPanel body=new JPanel(new BorderLayout(8,8));
    private final Lanes lanes=new Lanes();
    private final JPanel details=new JPanel();
    private final JLabel status=new JLabel(" ");
    private final JLabel previewLabel=new JLabel();
    private final JLabel empty=new JLabel();
    /** The hint under the preview, wrapped to the preview's width. */
    private final JLabel previewHint=new JLabel() {
        @Override public Dimension getPreferredSize() {
            Object view=getClientProperty(javax.swing.plaf.basic.BasicHTML.propertyKey);
            if (!(view instanceof javax.swing.text.View v)) return super.getPreferredSize();
            v.setSize(PREVIEW_W,0);
            return new Dimension(PREVIEW_W+2,(int)Math.ceil(v.getPreferredSpan(javax.swing.text.View.Y_AXIS)));
        }
    };
    private PoseDrag poseDrag;
    private final Timer timer=new Timer(33,e->pulse());
    private final Map<Integer,MovieScene> scenes=new HashMap<>();
    private final Map<String,Peaks> peaks=new HashMap<>();
    private final List<Row> rows=new ArrayList<>();
    private final List<PartGroup> groups=new ArrayList<>();
    private final java.util.Set<List<Object>> folded=new java.util.HashSet<>();
    /** The selected items (keys, switches, markers, sound clips; a row's own selection is not in it). */
    private final java.util.LinkedHashSet<Selection> picked=new java.util.LinkedHashSet<>();
    private final java.util.ArrayDeque<DraftState> undo=new java.util.ArrayDeque<>(), redo=new java.util.ArrayDeque<>();
    /** The draft as last recorded for undo, and as it was applied (null for a timeline not applied yet). */
    private DraftState lastState, appliedState;
    private boolean dirty, away, tried;
    private Draft draft;
    private Show.Def original;
    private Selection selection;
    private int cursor;
    private boolean loading;
    private double pixelsPerMs=0.1;
    // the editor's own playback (no scripts, no cues)
    private TimelineAudio audio;
    private boolean playing;
    private long playAnchorNs, playFromUs;
    private boolean playSilent;
    /** The sound mix of the timeline last played (kept for the range's repeats). */
    private Show.Def mixedDef;
    private TimelineAudio.Wave mixed;
    /** The work range in ms (-1 = the timeline's start / end): Play stays in it and repeats it; export starts with it.
     *  Only in this editor (not saved); loading another timeline clears it. */
    private int rangeFrom=-1, rangeTo=-1;
    private String renderError="";

    static void open(Component owner,Object selected,boolean stackTimelines) {
        OStack st=HZ.stack();
        if (st==null || st.curCard==null || st.cantModify || StackProtection.effectiveUserLevel()<4) return;
        if (openEditor!=null) {
            if (!openEditor.settleChanges(true)) { openEditor.toFront(); return; }
            openEditor.dispose();
        }
        Window window=owner instanceof Window w?w:SwingUtilities.getWindowAncestor(owner);
        openEditor=new TimelineEditor(window,st,stackTimelines,selected instanceof OObject o && Timeline.Target.supports(o)?Timeline.Target.of(o):null);
        openEditor.setVisible(true);
    }

    private TimelineEditor(Window owner,OStack stack,boolean stackMode,Timeline.Target initialTarget) {
        super(owner,t(stackMode?"Stack Timeline…":"Timeline…"),ModalityType.MODELESS);
        this.stack=stack;
        this.card=stack.curCard;
        this.stackMode=stackMode;
        this.initialTarget=initialTarget;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new WindowAdapter() {
            @Override public void windowClosing(WindowEvent e) { if (settleChanges(true)) dispose(); }
        });

        names.setName("showNames");
        names.setPrototypeDisplayValue("MMMMMMMMMMMMMMMM");
        names.addActionListener(e->{
            if (loading) return;
            Object chosen=names.getSelectedItem();
            if (NEW.equals(chosen)) { newTimeline(); return; }
            Show.Def def=Show.find(definitions(),(String)chosen);
            if (def==null || def==original) return;
            if (!settleChanges(true)) { refreshNames(); return; }
            load(Show.find(definitions(),(String)chosen));
        });
        JPopupMenu addMenu=new JPopupMenu();
        add.addActionListener(e->{ fillAddMenu(addMenu); addMenu.show(add,0,add.getHeight()); });
        JPanel top=new JPanel(new FlowLayout(FlowLayout.LEFT,6,4));
        top.add(names);top.add(play);top.add(stopButton);top.add(rangeButton);top.add(add);top.add(settings);top.add(apply);top.add(unapplied);
        top.add(undoButton);top.add(redoButton);
        JPopupMenu rangeMenu=new JPopupMenu();
        JMenuItem rangeStart=new JMenuItem(t("Set Range Start at Playhead")), rangeEnd=new JMenuItem(t("Set Range End at Playhead")),
            rangeClear=new JMenuItem(t("Clear Range"));
        rangeStart.setName("showRangeStart");
        rangeEnd.setName("showRangeEnd");
        rangeClear.setName("showRangeClear");
        repeatRange.setName("showRepeatRange");
        rangeStart.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_B,0));
        rangeEnd.setAccelerator(KeyStroke.getKeyStroke(KeyEvent.VK_N,0));
        rangeStart.addActionListener(e->setRange(true));
        rangeEnd.addActionListener(e->setRange(false));
        rangeClear.addActionListener(e->clearRange());
        rangeMenu.add(rangeStart);rangeMenu.add(rangeEnd);rangeMenu.add(rangeClear);
        rangeMenu.addSeparator();
        rangeMenu.add(repeatRange);
        rangeButton.addActionListener(e->{
            rangeClear.setEnabled(hasRange());
            rangeMenu.show(rangeButton,0,rangeButton.getHeight());
        });
        unapplied.setName("showUnapplied");
        unapplied.setForeground(new Color(196,110,0));

        JScrollPane scroll=new JScrollPane(lanes,ScrollPaneConstants.VERTICAL_SCROLLBAR_AS_NEEDED,ScrollPaneConstants.HORIZONTAL_SCROLLBAR_AS_NEEDED);
        scroll.setPreferredSize(new Dimension(640,210));
        scroll.getViewport().setBackground(lanes.getBackground());
        lanes.setName("showLanes");
        empty.setHorizontalAlignment(SwingConstants.CENTER);
        empty.setForeground(UIManager.getColor("Label.disabledForeground"));

        previewLabel.setName("showPreview");
        previewLabel.setHorizontalAlignment(SwingConstants.CENTER);
        previewLabel.setVerticalAlignment(SwingConstants.TOP);
        previewLabel.setBorder(BorderFactory.createLineBorder(UIManager.getColor("Separator.foreground")));
        int previewH=Math.max(60,(int)Math.round(PREVIEW_W*(double)stack.height/Math.max(1,stack.width)));
        previewLabel.setPreferredSize(new Dimension(PREVIEW_W+2,Math.min(400,previewH)+2));

        JPanel center=new JPanel(new BorderLayout(8,8));
        center.add(scroll,BorderLayout.CENTER);
        JPanel previewSide=new JPanel(new BorderLayout(0,4));
        previewSide.add(previewLabel,BorderLayout.NORTH);
        previewHint.setName("showPreviewHint");
        previewHint.setText("<html>"+t("Drag a part to put it there at the playhead. The arrow keys move a selected position motion by 1 pixel (Shift: 10).")+"</html>");
        previewHint.setForeground(UIManager.getColor("Label.disabledForeground"));
        previewHint.setFont(previewHint.getFont().deriveFont(previewHint.getFont().getSize2D()-1));
        previewSide.add(previewHint,BorderLayout.CENTER);
        previewSide.setMinimumSize(previewSide.getPreferredSize());
        installPosing();
        center.add(previewSide,BorderLayout.EAST);

        details.setLayout(new BoxLayout(details,BoxLayout.Y_AXIS));
        details.setName("showDetails");
        status.setName("showStatus");
        silent.setVisible(false);
        JPanel bottom=new JPanel(new BorderLayout(4,4));
        bottom.add(details,BorderLayout.CENTER);
        JPanel statusRow=new JPanel(new FlowLayout(FlowLayout.LEFT,6,2));
        statusRow.add(status);statusRow.add(silent);statusRow.add(tryButton);
        statusRow.add(export); statusRow.add(exportGif);
        if (!stackMode) statusRow.add(cardAnimations);
        bottom.add(statusRow,BorderLayout.SOUTH);

        body.setBorder(BorderFactory.createEmptyBorder(PAD,PAD,PAD,PAD));
        body.add(top,BorderLayout.NORTH);
        body.add(center,BorderLayout.CENTER);
        body.add(bottom,BorderLayout.SOUTH);
        setContentPane(body);

        lanes.setTransferHandler(new WavDrop());
        getRootPane().registerKeyboardAction(e->deleteKey(),KeyStroke.getKeyStroke(KeyEvent.VK_DELETE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        getRootPane().registerKeyboardAction(e->deleteKey(),KeyStroke.getKeyStroke(KeyEvent.VK_BACK_SPACE,0),JComponent.WHEN_IN_FOCUSED_WINDOW);
        int menu=Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx();
        // ⌘Z ⇧⌘Z ⌘C ⌘V ⌘A act on the timeline unless a text field is being typed in
        Object[][] keys={{KeyEvent.VK_Z,menu,(Runnable)()->undoEdit(false)},{KeyEvent.VK_Z,menu|InputEvent.SHIFT_DOWN_MASK,(Runnable)()->undoEdit(true)},
            {KeyEvent.VK_Y,menu,(Runnable)()->undoEdit(true)},{KeyEvent.VK_C,menu,(Runnable)this::copyItems},
            {KeyEvent.VK_V,menu,(Runnable)this::pasteItems},{KeyEvent.VK_A,menu,(Runnable)this::selectAll},
            {KeyEvent.VK_B,0,(Runnable)()->setRange(true)},{KeyEvent.VK_N,0,(Runnable)()->setRange(false)}};
        for (Object[] key:keys) getRootPane().registerKeyboardAction(e->{ if (!typing()) ((Runnable)key[2]).run(); },
            KeyStroke.getKeyStroke((Integer)key[0],(Integer)key[1]),JComponent.WHEN_IN_FOCUSED_WINDOW);
        addWindowFocusListener(new WindowAdapter() {
            @Override public void windowGainedFocus(WindowEvent e) { refreshScenes(); }
        });

        Show.Def first=null;
        for (Show.Def def:definitions()) {
            if (first==null) first=def;
            if (initialTarget!=null && def.motions().stream().anyMatch(m->m.track().target().equals(initialTarget))) { first=def; break; }
        }
        load(first);
        pack();
        setMinimumSize(new Dimension(Math.min(900,getWidth()),Math.min(560,getHeight())));
        setLocationByPlatform(true);
        timer.start();
    }

    private static final String NEW="\u0000new";
    private List<Show.Def> definitions() { return stackMode?stack.shows:card.shows; }
    private boolean current() { return HZ.stack()==stack && !stack.cantModify && (stackMode || stack.curCard==card); }
    /** Apply also works while the card of a card timeline is not shown (asked about when it was left). */
    private boolean canSave() { return HZ.stack()==stack && !stack.cantModify && (stackMode || stack.cardIdList.contains(card.id)); }
    /** What has the keyboard in the editor, wherever it is shown (null: nothing of it). */
    private Component focus() {
        Component at=java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner();
        return at!=null && SwingUtilities.isDescendingFrom(at,body)?at:null;
    }
    private boolean typing() { return focus() instanceof javax.swing.text.JTextComponent; }

    // ------------------------------------------------------------------------------------------------- load / save

    private void refreshNames() {
        loading=true;
        try {
            names.removeAllItems();
            for (Show.Def def:definitions()) names.addItem(def.name());
            if (draft!=null && Show.find(definitions(),draft.name)==null) names.addItem(draft.name);
            names.addItem(NEW);
            names.setSelectedItem(draft==null?null:draft.name);
            names.setRenderer(new DefaultListCellRenderer() {
                @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean sel,boolean focus) {
                    return super.getListCellRendererComponent(list,NEW.equals(value)?t("New…"):value,index,sel,focus);
                }
            });
        } finally { loading=false; }
    }

    private void load(Show.Def def) {
        stopPlayback();
        original=def;
        draft=def==null?null:toDraft(def);
        selection=null;
        picked.clear();
        cursor=0;
        rangeFrom=rangeTo=-1; rangeChanged();
        resetHistory(draft==null?null:DraftState.of(draft));
        refreshNames();
        rebuildRows();
        updateDetails();
        updateControls();
        renderPreview();
    }
    private Draft toDraft(Show.Def def) {
        Draft d=new Draft();
        d.name=def.name();d.stack=def.stack();d.start=def.start();d.source=def.source();d.loop=def.loop();d.end=def.end();
        d.bgm=def.bgm();
        d.sounds.addAll(def.sounds());
        for (Show.Motion motion:def.motions()) {
            Timeline.Track track=motion.track();
            DraftMotion m=new DraftMotion(motion.card(),track.target(),track.property(),track.path(),track.channel());
            m.keys.addAll(track.keys());
            d.motions.add(m);
        }
        d.cuts.addAll(def.cuts());
        d.markers.addAll(def.markers());
        d.tempo.addAll(def.tempo());
        return d;
    }
    /** The draft as a definition; motions without keyframes are left out. */
    private Show.Def toDef(Draft d) {
        List<Show.Motion> motions=new ArrayList<>();
        for (DraftMotion m:d.motions) if (!m.keys.isEmpty())
            motions.add(new Show.Motion(m.card,m.track(m.keys)));
        return new Show.Def(d.name,d.stack,d.start,d.source,d.loop,d.end,d.bgm,d.sounds,motions,d.cuts,d.markers,d.tempo);
    }
    private Show.Def currentDef() {
        if (draft==null) return null;
        try { return toDef(draft); }
        catch (IllegalArgumentException e) { return null; }
    }

    private void newTimeline() {
        refreshNames();
        if (!current() || !settleChanges(true)) return;
        String base=t("Timeline");
        int n=1;
        while (Show.find(definitions(),base+" "+n)!=null) n++;
        String name=(String)JOptionPane.showInputDialog(DialogPlace.over(this),t("Name:"),t("New…"),JOptionPane.PLAIN_MESSAGE,null,null,base+" "+n);
        if (name==null || name.isBlank()) return;
        if (Show.find(definitions(),name)!=null) { error(t("That timeline name is already used.")); return; }
        if (definitions().size()>=Show.MAX_SHOWS) { error(t("The timeline has too many items.")); return; }
        stopPlayback();
        original=null;
        draft=new Draft();
        draft.name=name.strip();
        draft.stack=stackMode;
        selection=null;
        picked.clear();
        cursor=0;
        rangeFrom=rangeTo=-1; rangeChanged();
        resetHistory(null);
        refreshNames();
        rebuildRows();
        updateDetails();
        updateControls();
        renderPreview();
    }

    private void apply() {
        if (!canSave() || draft==null) return;
        if (!commitDetails()) return;
        Show.Def def;
        try { def=toDef(draft); }
        catch (IllegalArgumentException e) { error(t(e.getMessage())); return; }
        List<Show.Def> list=new ArrayList<>(definitions());
        Show.Def duplicate=Show.find(list,def.name());
        if (duplicate!=null && !duplicate.equals(original)) { error(t("That timeline name is already used.")); return; }
        if (original!=null && list.contains(original)) list.set(list.indexOf(original),def);
        else if (list.size()<Show.MAX_SHOWS) list.add(def);
        else { error(t("The timeline has too many items.")); return; }
        save(list);
        original=def;
        appliedState=DraftState.of(draft);
        checkpoint();
        refreshNames();
        updateControls();
    }
    private void delete() {
        if (!current() || draft==null) return;
        stopPlayback();
        List<Show.Def> list=new ArrayList<>(definitions());
        if (original!=null && list.remove(original)) save(list);
        load(definitions().isEmpty()?null:definitions().get(0));
    }
    private void save(List<Show.Def> list) {
        if (list.equals(definitions())) return;
        AuthoringUndo.Snapshot before=AuthoringUndo.capture();
        if (stackMode) { stack.shows=List.copyOf(list); stack.changed=true; }
        else { card.shows=List.copyOf(list); card.changed=true; }
        if (!list.isEmpty()) Extensions.used(stack,Extensions.TIMELINE);
        OStack.userEdit();
        AuthoringUndo.commit(before);
        AnimationDesktop.changed(stack);
    }

    private void updateControls() {
        boolean has=draft!=null && !away;
        for (JButton b:new JButton[]{play,stopButton,add,settings,export,exportGif,tryButton,rangeButton}) b.setEnabled(has);
        apply.setEnabled(has && dirty);
        undoButton.setEnabled(has && !undo.isEmpty());
        redoButton.setEnabled(has && !redo.isEmpty());
        cardAnimations.setEnabled(!away);
        lanes.setEnabled(!away);
        previewLabel.setEnabled(!away);
        empty.setText(t("Choose New… in the list to make a timeline."));
        lanes.revalidate();
        lanes.repaint();
    }

    // ------------------------------------------------------------------------------------------------- changes and undo

    /** A timeline loaded or made: no undo steps; applied is the state Apply last saved (null: never applied). */
    private void resetHistory(DraftState applied) {
        undo.clear();
        redo.clear();
        appliedState=applied;
        lastState=draft==null?null:DraftState.of(draft);
        dirty=draft!=null && !lastState.equals(appliedState);
        showDirty();
    }
    /**
     * Records the draft when it changed since the last record: the earlier state becomes an undo step. Called after each
     * edit and by the timer (a drag is recorded once, when it ends).
     */
    private void checkpoint() {
        if (draft==null) return;
        DraftState now=DraftState.of(draft);
        if (!now.equals(lastState)) {
            if (lastState!=null) {
                undo.push(lastState);
                while (undo.size()>200) undo.removeLast();
                redo.clear();
            }
            lastState=now;
        }
        boolean changed=!now.equals(appliedState);
        if (changed!=dirty || undoButton.isEnabled()!=!undo.isEmpty() || redoButton.isEnabled()!=!redo.isEmpty()) {
            dirty=changed;
            showDirty();
        }
    }
    private void showDirty() {
        unapplied.setText(dirty?t("Not applied"):"");
        getRootPane().putClientProperty("Window.documentModified",dirty);
        updateControls();
    }
    private void undoEdit(boolean again) {
        if (draft==null || away || !commitDetails()) return;
        checkpoint();
        java.util.ArrayDeque<DraftState> from=again?redo:undo, to=again?undo:redo;
        if (from.isEmpty()) return;
        pausePlayback();
        to.push(lastState);
        lastState=from.pop();
        lastState.into(draft);
        selection=null;
        picked.clear();
        dirty=!lastState.equals(appliedState);
        refreshNames();
        rebuildRows();
        updateDetails();
        showDirty();
        renderPreview();
    }
    /**
     * Unapplied changes before they would be lost: Apply, Don't Apply or (when cancellable) Cancel. False when the
     * changes are kept here (Cancel, or Apply failed).
     */
    boolean settleChanges(boolean cancellable) {
        if (draft==null) return true;
        commitDetails();
        checkpoint();
        if (!dirty) return true;
        int answer=UnappliedQuestion.ask(body,getTitle(),t("The timeline {0} has changes that are not applied.",draft.name),true,cancellable);
        if (answer==UnappliedQuestion.APPLY) { apply(); return !dirty; }
        return answer!=UnappliedQuestion.CANCEL;
    }

    // closing the stack asks about them with everything else that is not saved (UnappliedEdits)
    @Override public String unapplied() {
        if (draft==null) return null;
        commitDetails();
        checkpoint();
        return dirty?t("The timeline {0} has changes that are not applied.",draft.name):null;
    }
    @Override public boolean applyEdits() { apply(); return !dirty; }
    /** The timeline as it was applied (Undo brings the changes back while the editor stays open); one never applied goes. */
    @Override public void dropEdits() {
        if (draft==null) return;
        if (appliedState==null) { load(definitions().isEmpty()?null:definitions().get(0)); return; }
        pausePlayback();
        appliedState.into(draft);
        selection=null;
        picked.clear();
        checkpoint();
        refreshNames();
        rebuildRows();
        updateDetails();
        showDirty();
        renderPreview();
    }

    // ------------------------------------------------------------------------------------------------- rows

    /** The ruler: seconds, and bars and beats under them when the timeline has a tempo. */
    private int rulerH() { return draft!=null && !draft.tempo.isEmpty()?SECONDS_H+BEATS_H:SECONDS_H; }
    /** The draft's tempo as a timeline to ask for its beats (null without one). */
    private Show.Def tempoDef() {
        if (draft==null || draft.tempo.isEmpty()) return null;
        try { return new Show.Def("tempo",true).withTempo(draft.tempo); }
        catch (IllegalArgumentException e) { return null; }
    }
    /** Beats a beat is divided into for snapping and ticks at this zoom: 1, 2 or 4 (4 when a quarter is still 12 px). */
    private int beatSteps() {
        if (draft==null || draft.tempo.isEmpty()) return 1;
        double beatPx=pixelsPerMs*draft.tempo.get(0).beatMs();
        return beatPx>=48?4:beatPx>=24?2:1;
    }
    private void rebuildRows() {
        rows.clear();
        groups.clear();
        if (draft!=null) {
            if (draft.bgm!=null) rows.add(new Row(Lane.BGM,0));
            for (int i=0;i<draft.sounds.size();i++) rows.add(new Row(Lane.SOUND,i));
            Map<List<Object>,PartGroup> byPart=new java.util.LinkedHashMap<>();
            for (int i=0;i<draft.motions.size();i++) {
                DraftMotion m=draft.motions.get(i);
                byPart.computeIfAbsent(List.of(m.card,m.target),k->new PartGroup(m.card,m.target,new ArrayList<>())).motions().add(i);
            }
            for (PartGroup group:byPart.values()) {
                groups.add(group);
                rows.add(new Row(Lane.PART,groups.size()-1));
                if (!folded.contains(List.of(group.card(),group.target()))) for (int i:group.motions()) rows.add(new Row(Lane.MOTION,i));
            }
            if (!draft.cuts.isEmpty()) rows.add(new Row(Lane.CUT,0));
            if (!draft.markers.isEmpty()) rows.add(new Row(Lane.MARKER,0));
        }
        if (selection!=null && !valid(selection)) selection=null;
        picked.removeIf(item->!valid(item));
        lanes.revalidate();
        lanes.repaint();
    }
    /** Whether the row (and item) of a selection still exists in the draft (a folded motion's row does). */
    private boolean valid(Selection s) {
        if (draft==null) return false;
        Row row=s.row;
        return switch (row.lane) {
            case BGM -> draft.bgm!=null;
            case SOUND -> row.index<draft.sounds.size();
            case PART -> row.index<groups.size() && s.item<0;
            case MOTION -> row.index<draft.motions.size() && s.item<draft.motions.get(row.index).keys.size();
            case CUT -> !draft.cuts.isEmpty() && s.item<draft.cuts.size();
            case MARKER -> !draft.markers.isEmpty() && s.item<draft.markers.size();
        };
    }
    private int groupOf(int motion) {
        for (int i=0;i<groups.size();i++) if (groups.get(i).motions().contains(motion)) return i;
        return -1;
    }
    private void toggleFold(int group) {
        PartGroup g=groups.get(group);
        List<Object> key=List.of(g.card(),g.target());
        if (!folded.remove(key)) folded.add(key);
        rebuildRows();
    }
    private int duration() {
        Show.Def def=currentDef();
        if (def!=null) return def.duration();
        return draft==null||draft.end<=0?1:draft.end;
    }
    private String rowLabel(Row row) {
        return switch (row.lane) {
            case BGM -> t("BGM")+" · "+(draft.bgm.name().isEmpty()?soundName(draft.bgm):draft.bgm.name());
            case SOUND -> draft.sounds.get(row.index).name().isEmpty()?t("Sound effect")+" · "+soundName(draft.sounds.get(row.index))
                :"♪ "+draft.sounds.get(row.index).name();
            case PART -> {
                PartGroup g=groups.get(row.index);
                yield (folded.contains(List.of(g.card(),g.target()))?"▸ ":"▾ ")+partName(g.card(),g.target());
            }
            case MOTION -> "      "+motionName(draft.motions.get(row.index));
            case CUT -> t("Card switch");
            case MARKER -> t("Marker");
        };
    }
    private String soundName(Show.Sound sound) {
        Rsrc.rsrcClass resource=stack.rsrc.rsrcIdMap.get((sound.type().equals(Show.SND)?"SND":TimelineAudio.TYPE)+sound.resource());
        String name=resource==null||resource.name==null||resource.name.isEmpty()?"#"+sound.resource():resource.name;
        return resource==null?t("Missing sound")+" "+name:name;
    }
    private OCard cardOf(int id) { return id==0?card:stack.GetCardbyId(id); }
    private String partName(int cardId,Timeline.Target target) {
        if (target.type().equals(Timeline.NODE3D)) {
            OCard owner=cardOf(cardId);
            ONode3D node=owner==null?null:Node3DTrack.find(owner,target);
            String label=node==null?t("Missing 3D node")+" "+target.id()
                :node.kind==ONode3D.CAMERA?t("3D camera")+" "+Camera3DTrack.name(node):"3D · "+Node3DTrack.name(node);
            return stackMode?cardName(cardId)+" · "+label:label;
        }
        if (target.type().equals(Timeline.CARD)) {
            String label=t("The card itself");
            return stackMode?cardName(cardId)+" · "+label:label;
        }
        OCard owner=cardOf(cardId);
        OObject part=owner==null?null:target.find(owner);
        String type=switch (target.type()) {
            case "button" -> International.tc("reference","Button");
            case "field" -> International.tc("reference","Field");
            case "panel" -> International.tc("reference","Panel");
            case "sprite" -> International.t("Sprite");
            default -> International.tc("reference","Shape");
        };
        String label=part!=null&&part.name!=null&&!part.name.isEmpty()?part.name:type+" "+target.id();
        if (stackMode) label=cardName(cardId)+" · "+label;
        return part==null?t("Missing part")+" "+label:label;
    }
    private String cardName(int id) {
        OCard cd=stack.GetCardbyId(id);
        if (cd==null) return t("Missing card")+" "+id;
        int number=stack.cardIdList.indexOf(id)+1;
        return cd.name==null||cd.name.isEmpty()?International.tc("reference","Card")+" "+number:cd.name;
    }

    // ------------------------------------------------------------------------------------------------- adding

    private void fillAddMenu(JPopupMenu menu) {
        menu.removeAll();
        if (draft==null) return;
        menu.add(item(draft.bgm==null?"BGM…":"Replace BGM…",()->chooseSound(TO_BGM,cursor)));
        menu.add(item("Music line…",()->chooseSound(TO_MUSIC,cursor)));
        menu.add(item("Sound effect…",()->chooseSound(TO_EFFECT,cursor)));
        menu.add(item("Motion…",this::addMotion));
        menu.add(item("3D camera motion",this::addCameraMotion));
        JMenu presets=new JMenu(t("Motion Preset"));
        presets.setName("showPresets");
        for (Preset preset:Preset.values()) presets.add(item(preset.label,()->addPreset(preset)));
        menu.add(presets);
        menu.add(item("Match the Beat…",this::matchBeat));
        if (!card.timelines.isEmpty()) menu.add(item("Motion from an animation…",this::importAnimation));
        if (stackMode) menu.add(item("Card switch",this::addCut));
        menu.add(item("Marker",this::addMarker));
    }
    private JMenuItem item(String text,Runnable action) {
        JMenuItem item=new JMenuItem(t(text));
        item.addActionListener(e->action.run());
        return item;
    }

    /** Where a chosen sound goes: the BGM, a music line (a sound named as a track), a sound effect. */
    private static final int TO_BGM=0, TO_MUSIC=1, TO_EFFECT=2;
    private record Asset(String type,int id,String name,boolean ogg) {
        @Override public String toString() { return (ogg?"OGG · ":type.equals(Show.SND)?"snd · ":"WAV · ")+name; }
    }
    private List<Asset> assets() {
        List<Asset> list=new ArrayList<>();
        for (Rsrc.rsrcClass r:stack.rsrc.rsrcIdMap.values()) {
            if (r.type.equals(TimelineAudio.TYPE) || r.type.equals("SND"))
                list.add(new Asset(r.type.equals("SND")?Show.SND:Show.WAV,r.id,r.name==null||r.name.isEmpty()?"#"+r.id:r.name,
                    r.filename!=null && r.filename.toLowerCase(java.util.Locale.ROOT).endsWith(".ogg")));
        }
        list.sort((a,b)->a.type.equals(b.type)?a.name.compareToIgnoreCase(b.name):a.type.equals(Show.WAV)?-1:1);
        return list;
    }
    /**
     * Choose one of the stack's sounds (or import a WAV or Ogg Vorbis file) and place it at this time, as the BGM, a music
     * line or a sound effect.
     */
    private void chooseSound(int kind,int at) {
        if (draft==null) return;
        boolean bgm=kind==TO_BGM;
        JComboBox<Asset> list=new JComboBox<>(assets().toArray(new Asset[0]));
        list.setName("showSoundChoice");
        JButton importWav=new JButton(t("Import Sound…"));
        final File[] chosenFile={null};
        importWav.addActionListener(e->{
            JFileChooser chooser=new JFileChooser();
            chooser.setFileFilter(new FileNameExtensionFilter("WAV, Ogg Vorbis","wav","ogg","oga"));
            if (chooser.showOpenDialog(this)==JFileChooser.APPROVE_OPTION) {
                chosenFile[0]=chooser.getSelectedFile();
                SwingUtilities.getWindowAncestor(importWav).dispose();
            }
        });
        JPanel panel=new JPanel(new BorderLayout(6,6));
        panel.add(new JLabel(t(bgm?"Choose the BGM: music or speech":kind==TO_MUSIC?"Choose a music line: backing, vocal, harmony…":"Choose a sound effect")),BorderLayout.NORTH);
        panel.add(list,BorderLayout.CENTER);
        panel.add(importWav,BorderLayout.SOUTH);
        int answer=JOptionPane.showConfirmDialog(DialogPlace.over(this),panel,t(bgm?"BGM…":kind==TO_MUSIC?"Music line…":"Sound effect…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
        if (chosenFile[0]!=null) { importAndPlace(chosenFile[0],kind,at); return; }
        if (answer!=JOptionPane.OK_OPTION || list.getSelectedItem()==null) return;
        Asset asset=(Asset)list.getSelectedItem();
        place(asset.type,asset.id,kind,at,asset.name);
    }
    /** A WAV kept for timelines, or an Ogg Vorbis file kept as a sound of the stack (smaller: HzSound reads it). */
    private void importAndPlace(File file,int kind,int at) {
        if (!current()) return;
        try {
            String name=file.getName(), stem=name.replaceFirst("\\.[^.]+$","");
            if (name.toLowerCase(java.util.Locale.ROOT).matches(".*\\.og[ga]$")) {
                if (file.length()>TimelineAudio.MAX_BYTES) throw new IOException("This sound cannot be read as a waveform.");
                HzSound decoded=HzSound.decode(Files.readAllBytes(file.toPath()));
                if (decoded==null || decoded.frames()==0) throw new IOException("This sound cannot be read as a waveform.");
                int id=MediaImport.addFile(stack.rsrc,file,"SND",stem,16000);
                OStack.userEdit();
                place(Show.SND,id,kind,at,stem);
                return;
            }
            if (file.length()>TimelineAudio.MAX_BYTES) throw new IOException("Use a 16-bit PCM WAV file (mono or stereo, 8–48 kHz, up to 64 MiB).");
            TimelineAudio.Wave wave=TimelineAudio.parse(Files.readAllBytes(file.toPath()));
            int id=MediaImport.addTimelineAudio(stack.rsrc,file.getName(),wave);
            OStack.userEdit();
            place(Show.WAV,id,kind,at,stem);
        } catch (IOException | RuntimeException e) { error(t(e.getMessage()==null?"Cannot read the sound.":e.getMessage())); }
    }
    private void place(String type,int id,int kind,int at,String name) {
        boolean bgm=kind==TO_BGM;
        int length;
        try {
            setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
            HzSound decoded=ShowMix.decode(stack,new Show.Sound(type,id,0,1));
            length=ShowMix.durationMs(decoded);
            peaks.put(type+id,Peaks.of(decoded));
        } catch (IOException | RuntimeException e) { error(t(e.getMessage()==null?"Cannot read the sound.":e.getMessage())); return; }
        finally { setCursor(null); }
        stopPlayback();
        Show.Sound sound=new Show.Sound(type,id,Math.max(0,at),Math.min(Timeline.MAX_MS,length));
        if (kind==TO_MUSIC) {
            // a track named after the sound (one that is not taken yet)
            String track=name.length()>Show.MAX_TRACK_NAME?name.substring(0,Show.MAX_TRACK_NAME).strip():name.strip();
            if (track.isEmpty()) track=t("Track");
            String base=track;
            for (int n=2;currentDef()!=null && currentDef().hasTrack(track);n++) track=base+" "+n;
            sound=sound.mixed(track,100,0,0,0);
        }
        if (bgm) {
            draft.bgm=sound;
            rebuildRows();
            select(new Selection(new Row(Lane.BGM,0),-1));
        } else {
            if (draft.sounds.size()>=Show.MAX_SOUNDS) return;
            draft.sounds.add(sound);
            rebuildRows();
            select(new Selection(new Row(Lane.SOUND,draft.sounds.size()-1),-1));
        }
    }

    private record PartChoice(int card,Timeline.Target target,String label) {
        @Override public String toString() { return label; }
    }
    private record CardChoice(int id,String label) {
        @Override public String toString() { return label; }
    }
    private List<PartChoice> parts(int cardId) {
        List<PartChoice> list=new ArrayList<>();
        OCard owner=cardOf(cardId);
        if (owner==null) return list;
        list.add(new PartChoice(cardId,Timeline.CARD_TARGET,partName(cardId,Timeline.CARD_TARGET)));
        for (OCardBase layer:new OCardBase[]{owner,owner.bg}) {
            if (layer==null) continue;
            for (OObject part:layer.stacking()) if (Timeline.Target.supports(part)) list.add(new PartChoice(cardId,Timeline.Target.of(part),partName(cardId,Timeline.Target.of(part))));
            for (OPanel panel:layer.panelList) list.add(new PartChoice(cardId,Timeline.Target.of(panel),partName(cardId,Timeline.Target.of(panel))));
            for (OSprite sprite:layer.sprites) if (!sprite.spawned) list.add(new PartChoice(cardId,Timeline.Target.of(sprite),partName(cardId,Timeline.Target.of(sprite))));
        }
        // the nodes of the card's 3D space (a camera's motions are also made by 3D Camera Motion)
        for (ONode3D node:Node3DTrack.nodes(owner)) if (node.kind!=ONode3D.EMITTER)
            list.add(new PartChoice(cardId,Node3DTrack.target(node),partName(cardId,Node3DTrack.target(node))));
        return list;
    }
    /** The properties a timeline can move of this target (Timeline.Track's rules) */
    private List<Timeline.Property> movable(int cardId,Timeline.Target target) {
        List<Timeline.Property> out=new ArrayList<>();
        String type=target.type();
        if (type.equals(Timeline.CARD)) {
            for (Timeline.Property p:Timeline.Property.values()) if (p.effect() || p.look()) out.add(p);
            return out;
        }
        if (type.equals(Timeline.NODE3D)) {
            OCard owner=cardOf(cardId);
            ONode3D node=owner==null?null:Node3DTrack.find(owner,target);
            out.add(Timeline.Property.POSITION3D); out.add(Timeline.Property.TURN3D);
            if (node==null || node.kind!=ONode3D.CAMERA) out.add(Timeline.Property.SCALE3D);
            if (node==null || node.kind==ONode3D.LIGHT) { out.add(Timeline.Property.LIGHT3D); out.add(Timeline.Property.LIGHT_COLOR3D); }
            if (node!=null && Expressions3D.names(node)!=null) out.add(Timeline.Property.EXPRESSION3D);
            return out;
        }
        for (Timeline.Property p:Timeline.Property.values()) {
            if (p.in3D() || p.look()) continue;
            if ((p==Timeline.Property.FILL || p==Timeline.Property.STROKE) && !type.equals("shape")) continue;
            if (p==Timeline.Property.TEXT_COLOR && !type.equals("field")) continue;
            if (p==Timeline.Property.ICON && !type.equals("button")) continue;
            if (p.effect() && type.equals("sprite")) continue;
            out.add(p);
        }
        return out;
    }
    private List<CardChoice> cards() {
        List<CardChoice> list=new ArrayList<>();
        for (int id:stack.cardIdList) list.add(new CardChoice(id,(stack.cardIdList.indexOf(id)+1)+" · "+cardName(id)));
        return list;
    }
    private void addMotion() {
        if (draft==null) return;
        JComboBox<CardChoice> cardBox=new JComboBox<>(cards().toArray(new CardChoice[0]));
        JComboBox<PartChoice> partBox=new JComboBox<>();
        JComboBox<Timeline.Property> propertyBox=new JComboBox<>();
        propertyBox.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":propertyName((Timeline.Property)v),i,s,f);
            }
        });
        Runnable fill=()->{
            partBox.removeAllItems();
            int id=stackMode?((CardChoice)cardBox.getSelectedItem()).id:0;
            for (PartChoice p:parts(id)) {
                partBox.addItem(p);
                if (p.target.equals(initialTarget) && (id==0 || id==card.id)) partBox.setSelectedItem(p);
            }
        };
        // what each kind of target can have moved (fill and stroke only for shapes, text colour for fields …)
        Runnable properties=()->{
            Object chosen=propertyBox.getSelectedItem();
            PartChoice part=(PartChoice)partBox.getSelectedItem();
            propertyBox.removeAllItems();
            if (part!=null) for (Timeline.Property p:movable(part.card,part.target)) propertyBox.addItem(p);
            if (chosen!=null) propertyBox.setSelectedItem(chosen);
        };
        // an expression: which one (a 3D model's names: open, blink, aa …)
        JComboBox<String> channelBox=new JComboBox<>();
        channelBox.setEditable(true);
        JLabel channelLabel=new JLabel(t("Expression"));
        Runnable channels=()->{
            PartChoice part=(PartChoice)partBox.getSelectedItem();
            boolean expression=propertyBox.getSelectedItem()==Timeline.Property.EXPRESSION3D;
            channelBox.removeAllItems();
            OCard owner=part==null?null:cardOf(part.card);
            ONode3D node=owner==null||!expression?null:Node3DTrack.find(owner,part.target);
            List<String> names=node==null?null:Expressions3D.names(node);
            if (names!=null) for (String n:names) channelBox.addItem(n);
            channelBox.setEnabled(expression); channelLabel.setEnabled(expression);
        };
        partBox.addActionListener(e->{properties.run();channels.run();});
        propertyBox.addActionListener(e->channels.run());
        if (stackMode) {
            for (int i=0;i<cardBox.getItemCount();i++) if (cardBox.getItemAt(i).id==stack.curCard.id) cardBox.setSelectedIndex(i);
            cardBox.addActionListener(e->fill.run());
        }
        fill.run();
        properties.run();
        channels.run();
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));
        if (stackMode) { panel.add(new JLabel(t("Card"))); panel.add(cardBox); }
        panel.add(new JLabel(t("Part")));panel.add(partBox);
        panel.add(new JLabel(t("Property")));panel.add(propertyBox);
        panel.add(channelLabel);panel.add(channelBox);
        if (JOptionPane.showConfirmDialog(DialogPlace.over(this),panel,t("Motion…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        PartChoice part=(PartChoice)partBox.getSelectedItem();
        Timeline.Property property=(Timeline.Property)propertyBox.getSelectedItem();
        if (part==null || property==null) return;
        String channel=null;
        if (property==Timeline.Property.EXPRESSION3D) {
            Object chosen=channelBox.getEditor().getItem();
            channel=chosen==null?"":chosen.toString().strip();
            if (channel.isEmpty() || channel.length()>Timeline.MAX_CHANNEL) return;
        }
        for (int i=0;i<draft.motions.size();i++) {
            if (draft.motions.get(i).same(part.card,part.target,property,channel)) {
                select(new Selection(new Row(Lane.MOTION,i),-1));
                return;
            }
        }
        if (draft.motions.size()>=Show.MAX_MOTIONS) return;
        Timeline.PathBinding path=null;
        if (property==Timeline.Property.PATH) {
            path=choosePath(part.card,part.target,null);
            if (path==null) return;
        }
        draft.motions.add(new DraftMotion(part.card,part.target,property,path,channel));
        rebuildRows();
        select(new Selection(new Row(Lane.MOTION,draft.motions.size()-1),-1));
        status.setText(t("Move the playhead and press Add keyframe."));
    }
    // ------------------------------------------------------------------------------------------------- motion presets
    /** Ready-made motions put at the playhead: a fade (opacity) or a slide in from outside the card (position, slowing
     *  down into the part's place). */
    enum Preset {
        FADE_IN("Fade In…",500), FADE_OUT("Fade Out…",500), SLIDE_IN("Slide In…",600);
        final String label;
        final int length;
        Preset(String label,int length) { this.label=label; this.length=length; }
    }
    /** Where a slide in comes from (outside the card on that side). */
    enum Side { LEFT, RIGHT, TOP, BOTTOM }
    private static String sideName(Side side) {
        return switch (side) { case LEFT -> t("From the left"); case RIGHT -> t("From the right");
            case TOP -> t("From the top"); case BOTTOM -> t("From the bottom"); };
    }
    private void addPreset(Preset preset) {
        if (draft==null || away) return;
        JComboBox<CardChoice> cardBox=new JComboBox<>(cards().toArray(new CardChoice[0]));
        JComboBox<PartChoice> partBox=new JComboBox<>();
        partBox.setName("showPresetPart");
        Timeline.Target chosen=selection!=null && selection.row.lane==Lane.MOTION?draft.motions.get(selection.row.index).target:initialTarget;
        Runnable fill=()->{
            partBox.removeAllItems();
            int id=stackMode?((CardChoice)cardBox.getSelectedItem()).id:0;
            for (PartChoice p:parts(id)) {
                partBox.addItem(p);
                if (p.target.equals(chosen)) partBox.setSelectedItem(p);
            }
        };
        if (stackMode) {
            Show.Def now=currentDef();
            int at=now==null?0:cardAt(now,cursor);
            for (int i=0;i<cardBox.getItemCount();i++) if (cardBox.getItemAt(i).id==(at>0?at:stack.curCard.id)) cardBox.setSelectedIndex(i);
            cardBox.addActionListener(e->fill.run());
        }
        fill.run();
        JSpinner length=new JSpinner(new SpinnerNumberModel(preset.length,10,60_000,100));
        length.setName("showPresetLength");
        JComboBox<Side> side=new JComboBox<>(Side.values());
        side.setName("showPresetSide");
        side.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":sideName((Side)v),i,s,f);
            }
        });
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));
        if (stackMode) { panel.add(new JLabel(t("Card"))); panel.add(cardBox); }
        panel.add(new JLabel(t("Part")));panel.add(partBox);
        panel.add(new JLabel(t("Length (ms)")));panel.add(length);
        if (preset==Preset.SLIDE_IN) { panel.add(new JLabel(t("Direction"))); panel.add(side); }
        JPanel content=new JPanel(new BorderLayout(0,8));
        content.add(panel);
        content.add(new JLabel(t("Starts at the playhead ({0} ms).",cursor)),BorderLayout.SOUTH);
        if (JOptionPane.showConfirmDialog(DialogPlace.over(this),content,t(preset.label),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        try { length.commitEdit(); } catch (java.text.ParseException ignored) {}
        PartChoice part=(PartChoice)partBox.getSelectedItem();
        if (part==null) return;
        String problem=applyPreset(preset,part.card,part.target,((Number)length.getValue()).intValue(),(Side)side.getSelectedItem());
        status.setText(problem!=null?t(problem):t("{0} added at {1} ms.",t(preset.label).replace("…",""),cursor));
    }
    /** Puts the preset's two keyframes at the playhead and playhead + length (keyframes between them go); null, or why not. */
    String applyPreset(Preset preset,int motionCard,Timeline.Target target,int length,Side side) {
        if (draft==null) return null;
        int from=cursor, to=(int)Math.min(Timeline.MAX_MS,(long)cursor+Math.max(1,length));
        if (to<=from) return "The timeline has too many items.";
        Timeline.Property property=preset==Preset.SLIDE_IN?Timeline.Property.POSITION:Timeline.Property.OPACITY;
        int motion=-1;
        for (int i=0;i<draft.motions.size();i++) {
            DraftMotion m=draft.motions.get(i);
            if (m.card!=motionCard || !m.target.equals(target)) continue;
            if (property==Timeline.Property.POSITION && m.property==Timeline.Property.PATH)
                return "This part moves along a path. Remove its path motion first.";
            if (m.property==property) motion=i;
        }
        Timeline.Key first, last;
        if (preset==Preset.SLIDE_IN) {
            OCard owner=cardOf(motionCard);
            OObject part=owner==null?null:target.find(owner);
            if (part==null) return null;
            double x, y;
            if (motion>=0 && !draft.motions.get(motion).keys.isEmpty()) {
                DraftMotion m=draft.motions.get(motion);
                Timeline.Key at=m.track(m.keys).at(to*1000L);
                x=at.x(); y=at.y();
            } else {
                x=part.getLeft()+part.getWidth()/2.0;
                y=part.getTop()+part.getHeight()/2.0;
            }
            double sx=x, sy=y, w=part.getWidth(), h=part.getHeight();
            switch (side==null?Side.LEFT:side) {
                case LEFT -> sx=-w/2;
                case RIGHT -> sx=stack.width+w/2;
                case TOP -> sy=-h/2;
                case BOTTOM -> sy=stack.height+h/2;
            }
            first=new Timeline.Key(from,sx,sy,Timeline.Curve.EASE_OUT);
            last=new Timeline.Key(to,x,y,Timeline.Curve.LINEAR);
        } else {
            boolean in=preset==Preset.FADE_IN;
            first=new Timeline.Key(from,in?0:100,0,Timeline.Curve.LINEAR);
            last=new Timeline.Key(to,in?100:0,0,Timeline.Curve.LINEAR);
        }
        if (motion<0) {
            if (draft.motions.size()>=Show.MAX_MOTIONS) return "The timeline has too many items.";
            draft.motions.add(new DraftMotion(motionCard,target,property,null));
            motion=draft.motions.size()-1;
        }
        DraftMotion m=draft.motions.get(motion);
        int f=first.ms(), l=last.ms();
        // a key already at the end keeps its curve (how the part goes on from there)
        for (Timeline.Key key:m.keys) if (key.ms()==l) last=new Timeline.Key(l,last.x(),last.y(),key.curve());
        List<Timeline.Key> kept=new ArrayList<>();
        for (Timeline.Key key:m.keys) if (key.ms()<f || key.ms()>l) kept.add(key);
        if (kept.size()+2>Timeline.MAX_KEYS) return "The timeline has too many items.";
        kept.add(first);
        kept.add(last);
        kept.sort(java.util.Comparator.comparingInt(Timeline.Key::ms));
        m.keys.clear();
        m.keys.addAll(kept);
        rebuildRows();
        selection=new Selection(new Row(Lane.MOTION,motion),m.keys.indexOf(first));
        picked.clear();
        picked.add(selection);
        updateDetails();
        lanes.revalidate();
        lanes.repaint();
        renderPreview();
        return null;
    }

    // ------------------------------------------------------------------------------------------------- beat presets
    private static String patternName(BeatPreset.Pattern p) {
        return switch (p) {
            case EVERY_BEAT -> t("Every beat"); case ODD_BEATS -> t("Beats 1 and 3"); case EVEN_BEATS -> t("Beats 2 and 4 (backbeat)");
            case OFF_BEATS -> t("Between the beats (off-beats)"); case BAR_HEADS -> t("First beat of each bar");
        };
    }
    private static String shapeName(BeatPreset.Shape s) {
        return switch (s) { case PULSE -> t("Pulse (swells and comes back)"); case FLASH -> t("Flash (lights up and fades)"); };
    }
    private static <T> JComboBox<T> named(T[] values,java.util.function.Function<T,String> name) {
        JComboBox<T> box=new JComboBox<>(values);
        box.setRenderer(new DefaultListCellRenderer() {
            @SuppressWarnings("unchecked")
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":name.apply((T)v),i,s,f);
            }
        });
        return box;
    }
    /**
     * 「拍に合わせる」(MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2): a part's value, or the card's effect or 3D look, keyed on the beats
     * of the tempo between two bars: which beats, a pulse or a flash, the value at rest and at the peak.
     */
    private void matchBeat() {
        if (draft==null || away) return;
        Show.Def def=currentDef();
        if (def==null) return;
        if (def.tempo().isEmpty()) {
            JOptionPane.showMessageDialog(DialogPlace.over(this),t("Set the tempo first (Settings…: Tempo and bars)."),t("Match the Beat…"),JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        JComboBox<CardChoice> cardBox=new JComboBox<>(cards().toArray(new CardChoice[0]));
        JComboBox<PartChoice> partBox=new JComboBox<>();
        partBox.setName("showBeatPart");
        JComboBox<Timeline.Property> propertyBox=named(new Timeline.Property[0],TimelineEditor::propertyName);
        propertyBox.setName("showBeatProperty");
        JComboBox<BeatPreset.Pattern> pattern=named(BeatPreset.Pattern.values(),TimelineEditor::patternName);
        pattern.setName("showBeatPattern");
        JComboBox<BeatPreset.Shape> shape=named(BeatPreset.Shape.values(),TimelineEditor::shapeName);
        shape.setName("showBeatShape");
        JSpinner rest=new JSpinner(new SpinnerNumberModel(100.0,-1_000_000.0,1_000_000.0,1.0)), peak=new JSpinner(new SpinnerNumberModel(110.0,-1_000_000.0,1_000_000.0,1.0));
        rest.setName("showBeatRest"); peak.setName("showBeatPeak");
        int bars=Math.max(1,def.beat(def.duration()).bar());
        JSpinner firstBar=new JSpinner(new SpinnerNumberModel(Math.max(1,Math.min(bars,def.beat(cursor).bar())),1,bars,1)), lastBar=new JSpinner(new SpinnerNumberModel(bars,1,bars,1));
        firstBar.setName("showBeatFrom"); lastBar.setName("showBeatTo");
        Timeline.Target chosen=selection!=null && selection.row.lane==Lane.MOTION?draft.motions.get(selection.row.index).target:Timeline.CARD_TARGET;
        Runnable values=()->{
            Timeline.Property p=(Timeline.Property)propertyBox.getSelectedItem();
            if (p==null) return;
            double[] d=BeatPreset.defaults(p);
            PartChoice part=(PartChoice)partBox.getSelectedItem();
            if (p==Timeline.Property.LIGHT3D && part!=null) {
                OCard owner=cardOf(part.card);
                ONode3D light=owner==null?null:Node3DTrack.find(owner,part.target);
                if (light!=null) d=new double[]{light.intensity,light.intensity*2};
            }
            double step=Math.abs(d[1]-d[0])<5?0.05:1;
            ((SpinnerNumberModel)rest.getModel()).setStepSize(step);
            ((SpinnerNumberModel)peak.getModel()).setStepSize(step);
            rest.setValue(d[0]); peak.setValue(d[1]);
        };
        Runnable properties=()->{
            Object was=propertyBox.getSelectedItem();
            PartChoice part=(PartChoice)partBox.getSelectedItem();
            propertyBox.removeAllItems();
            if (part!=null) for (Timeline.Property p:movable(part.card,part.target)) if (BeatPreset.beatable(p)) propertyBox.addItem(p);
            if (was!=null) propertyBox.setSelectedItem(was);
            values.run();
        };
        Runnable fill=()->{
            partBox.removeAllItems();
            int id=stackMode?((CardChoice)cardBox.getSelectedItem()).id:0;
            for (PartChoice p:parts(id)) {
                partBox.addItem(p);
                if (p.target.equals(chosen)) partBox.setSelectedItem(p);
            }
            properties.run();
        };
        if (stackMode) {
            int at=cardAt(def,cursor);
            for (int i=0;i<cardBox.getItemCount();i++) if (cardBox.getItemAt(i).id==(at>0?at:stack.curCard.id)) cardBox.setSelectedIndex(i);
            cardBox.addActionListener(e->fill.run());
        }
        fill.run();
        partBox.addActionListener(e->properties.run());
        propertyBox.addActionListener(e->values.run());
        JPanel panel=new JPanel(new GridLayout(0,2,6,6));
        if (stackMode) { panel.add(new JLabel(t("Card"))); panel.add(cardBox); }
        panel.add(new JLabel(t("Part")));panel.add(partBox);
        panel.add(new JLabel(t("Property")));panel.add(propertyBox);
        panel.add(new JLabel(t("Beats")));panel.add(pattern);
        panel.add(new JLabel(t("Shape")));panel.add(shape);
        panel.add(new JLabel(t("At rest")));panel.add(rest);
        panel.add(new JLabel(t("At the peak")));panel.add(peak);
        panel.add(new JLabel(t("From bar")));panel.add(firstBar);
        panel.add(new JLabel(t("To bar")));panel.add(lastBar);
        if (JOptionPane.showConfirmDialog(DialogPlace.over(this),panel,t("Match the Beat…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        for (JSpinner sp:new JSpinner[]{rest,peak,firstBar,lastBar}) try { sp.commitEdit(); } catch (java.text.ParseException ignored) {}
        PartChoice part=(PartChoice)partBox.getSelectedItem();
        Timeline.Property property=(Timeline.Property)propertyBox.getSelectedItem();
        if (part==null || property==null) return;
        String problem=applyBeat(part.card,part.target,property,(BeatPreset.Pattern)pattern.getSelectedItem(),(BeatPreset.Shape)shape.getSelectedItem(),
            ((Number)rest.getValue()).doubleValue(),((Number)peak.getValue()).doubleValue(),((Number)firstBar.getValue()).intValue(),((Number)lastBar.getValue()).intValue());
        status.setText(problem!=null?t(problem):" ");
    }
    /** Puts the beat keys into the motion of that value (made when missing): null, or why not */
    String applyBeat(int motionCard,Timeline.Target target,Timeline.Property property,BeatPreset.Pattern pattern,BeatPreset.Shape shape,
            double rest,double peak,int firstBar,int lastBar) {
        Show.Def def=currentDef();
        if (def==null || def.tempo().isEmpty()) return "Set the tempo first (Settings…: Tempo and bars).";
        BeatPreset.Times times=BeatPreset.times(def,pattern,Math.min(firstBar,lastBar),Math.max(firstBar,lastBar));
        if (times.at().length==0) return "There are no such beats in those bars.";
        List<Timeline.Key> keys=BeatPreset.keys(times,shape,property,rest,peak);
        int motion=-1;
        for (int i=0;i<draft.motions.size();i++) {
            DraftMotion m=draft.motions.get(i);
            if (m.card==motionCard && m.target.equals(target) && m.property==property) motion=i;
        }
        List<Timeline.Key> merged=BeatPreset.merged(motion<0?List.of():draft.motions.get(motion).keys,keys);
        if (merged.size()>Timeline.MAX_KEYS) return "The timeline has too many items.";
        try { new Timeline.Track(target,property,merged); }
        catch (IllegalArgumentException e) { return "The values are out of range for this property."; }
        if (motion<0) {
            if (draft.motions.size()>=Show.MAX_MOTIONS) return "The timeline has too many items.";
            draft.motions.add(new DraftMotion(motionCard,target,property,null));
            motion=draft.motions.size()-1;
        }
        DraftMotion m=draft.motions.get(motion);
        m.keys.clear();
        m.keys.addAll(merged);
        rebuildRows();
        selection=new Selection(new Row(Lane.MOTION,motion),m.keys.indexOf(keys.get(0)));
        picked.clear();
        picked.add(selection);
        updateDetails();
        lanes.revalidate();
        lanes.repaint();
        renderPreview();
        return null;
    }

    private Timeline.PathBinding choosePath(int cardId,Timeline.Target moved,Timeline.PathBinding existing) {
        JComboBox<PartChoice> guides=new JComboBox<>();
        OCard owner=cardOf(cardId);
        if (owner!=null) for (OCardBase layer:new OCardBase[]{owner,owner.bg}) {
            if (layer==null) continue;
            for (OShape shape:layer.shapeList)
                if (!shape.kind.equals("text") && !Timeline.Target.of(shape).equals(moved))
                    guides.addItem(new PartChoice(cardId,Timeline.Target.of(shape),partName(cardId,Timeline.Target.of(shape))));
        }
        if (existing!=null) {
            // the path it follows now is the one chosen (also a shape that is gone: OK alone changes nothing)
            PartChoice now=null;
            for (int i=0;i<guides.getItemCount() && now==null;i++) if (guides.getItemAt(i).target.equals(existing.source())) now=guides.getItemAt(i);
            if (now==null) guides.insertItemAt(now=new PartChoice(cardId,existing.source(),partName(cardId,existing.source())),0);
            guides.setSelectedItem(now);
        }
        if (guides.getItemCount()==0) { error(t("Create a shape to use as a motion path first.")); return null; }
        JCheckBox constant=new JCheckBox(t("Constant speed along path"),existing==null||existing.constantSpeed());
        JCheckBox tangent=new JCheckBox(t("Rotate along path"),existing!=null&&existing.tangent());
        JPanel panel=new JPanel(new GridLayout(0,1,4,4));
        panel.add(new JLabel(t("Motion path")));panel.add(guides);panel.add(constant);panel.add(tangent);
        if (JOptionPane.showConfirmDialog(DialogPlace.over(this),panel,t("Path settings…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return null;
        PartChoice guide=(PartChoice)guides.getSelectedItem();
        return new Timeline.PathBinding(guide.target,constant.isSelected(),tangent.isSelected(),
            existing==null?0:existing.x(),existing==null?0:existing.y());
    }
    /** The tracks of one of this card's animations become motions here, keyframes at their times. */
    private void importAnimation() {
        JComboBox<String> clips=new JComboBox<>();
        for (Timeline.Clip clip:card.timelines) clips.addItem(clip.name());
        if (JOptionPane.showConfirmDialog(DialogPlace.over(this),clips,t("Motion from an animation…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return;
        Timeline.Clip clip=Timeline.find(card.timelines,(String)clips.getSelectedItem());
        if (clip==null) return;
        int owner=stackMode?card.id:0, skipped=0;
        for (Timeline.Track track:clip.tracks()) {
            Timeline.Property affected=track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:track.property();
            boolean taken=draft.motions.stream().anyMatch(m->m.same(owner,track.target(),track.property(),track.channel()));
            if (taken || draft.motions.size()>=Show.MAX_MOTIONS) { skipped++; continue; }
            DraftMotion m=new DraftMotion(owner,track.target(),track.property(),track.path(),track.channel());
            for (Timeline.Key key:track.keys())
                m.keys.add(new Timeline.Key((int)Math.min(Timeline.MAX_MS,(long)key.ms()+clip.delay()),key.x(),key.y(),key.curve()));
            draft.motions.add(m);
        }
        rebuildRows();
        status.setText(skipped==0?" ":t("{0} tracks were already in the timeline.",skipped));
    }
    private void addCut() {
        if (draft==null || draft.cuts.size()>=Show.MAX_CUTS) return;
        int index=stack.cardIdList.indexOf(stack.curCard.id);
        int to=stack.cardIdList.get(Math.min(stack.cardIdList.size()-1,index+1));
        draft.cuts.add(new Show.Cut(cursor,to));
        sortCuts();
        rebuildRows();
        select(new Selection(new Row(Lane.CUT,0),indexOfCut(cursor,to)));
    }
    private void sortCuts() { draft.cuts.sort(java.util.Comparator.comparingInt(Show.Cut::ms)); }
    private int indexOfCut(int ms,int to) {
        for (int i=0;i<draft.cuts.size();i++) if (draft.cuts.get(i).ms()==ms && draft.cuts.get(i).card()==to) return i;
        return -1;
    }
    private void addMarker() {
        if (draft==null || draft.markers.size()>=Show.MAX_MARKERS) return;
        int n=draft.markers.size()+1;
        draft.markers.add(new Timeline.Marker(cursor,t("Marker")+" "+n));
        rebuildRows();
        select(new Selection(new Row(Lane.MARKER,0),draft.markers.size()-1));
    }

    /** The 3D camera of the card a motion is on (its own card in a card timeline, the chosen one in a stack timeline). */
    private ONode3D cameraOn(int cardId) {
        OCard owner=cardOf(cardId);
        return owner==null?null:Camera3DTrack.camera(owner);
    }
    /** Motions of the 3D camera the card looks through (place and direction), with a keyframe of where it is now. */
    private void addCameraMotion() {
        if (draft==null) return;
        int cardId=stackMode?stack.curCard.id:0;
        ONode3D camera=cameraOn(cardId);
        if (camera==null) { status.setText(t("This card has no 3D camera. Add a camera3D to its 3D space first.")); return; }
        recordCamera(cardId,Camera3DTrack.target(camera),-1);
    }
    /**
     * A keyframe of the camera's place and direction now, at the playhead, in both of its motions (made when missing):
     * move the camera (Edit 3D Space, or a script), move the playhead, press Add keyframe.
     */
    private void recordCamera(int cardId,Timeline.Target target,int selected) {
        OCard owner=cardOf(cardId);
        ONode3D camera=owner==null?null:Camera3DTrack.find(owner,target);
        if (camera==null) { status.setText(t("The 3D camera is not on the card shown.")); return; }
        double[] pose=Camera3DTrack.pose(camera);
        int row=-1;
        for (Timeline.Property property:new Timeline.Property[]{Timeline.Property.POSITION3D,Timeline.Property.TURN3D}) {
            int index=-1;
            for (int i=0;i<draft.motions.size();i++) {
                DraftMotion m=draft.motions.get(i);
                if (m.card==cardId && m.target.equals(target) && m.property==property) index=i;
            }
            if (index<0) {
                if (draft.motions.size()>=Show.MAX_MOTIONS) return;
                draft.motions.add(new DraftMotion(cardId,target,property,null));
                index=draft.motions.size()-1;
            }
            DraftMotion m=draft.motions.get(index);
            Timeline.Key key=property==Timeline.Property.POSITION3D
                ?new Timeline.Key(cursor,pose[0],pose[1],pose[2],Timeline.Curve.EASE)
                :new Timeline.Key(cursor,pose[3],pose[4],Timeline.Curve.EASE);
            int at=0;
            while (at<m.keys.size() && m.keys.get(at).ms()<cursor) at++;
            if (at<m.keys.size() && m.keys.get(at).ms()==cursor) m.keys.set(at,new Timeline.Key(cursor,key.x(),key.y(),key.z(),m.keys.get(at).curve()));
            else if (m.keys.size()<Timeline.MAX_KEYS) m.keys.add(at,key);
            if (selected<0 ? property==Timeline.Property.POSITION3D : index==selected) row=index;
        }
        rebuildRows();
        DraftMotion shown=draft.motions.get(row);
        int item=0;
        while (item<shown.keys.size() && shown.keys.get(item).ms()!=cursor) item++;
        select(new Selection(new Row(Lane.MOTION,row),item));
        status.setText(t("Move the 3D camera, move the playhead and press Add keyframe."));
    }

    /** A keyframe at the playhead: the value there (or the part's own value for the first one). */
    private void addKey() {
        if (selection==null || selection.row.lane!=Lane.MOTION || !commitDetails()) return;
        DraftMotion m=draft.motions.get(selection.row.index);
        if (m.property.in3D()) {
            OCard owner=cardOf(m.card);
            ONode3D node=owner==null?null:Node3DTrack.find(owner,m.target);
            if (node==null || node.kind==ONode3D.CAMERA) { recordCamera(m.card,m.target,selection.row.index); return; }
            recordNode(m,node);
            return;
        }
        if (m.keys.size()>=Timeline.MAX_KEYS) return;
        int ms=cursor, index=0;
        while (index<m.keys.size() && m.keys.get(index).ms()<ms) index++;
        if (index<m.keys.size() && m.keys.get(index).ms()==ms) { select(new Selection(selection.row,index)); return; }
        Timeline.Key key;
        if (m.keys.isEmpty()) {
            double x=0,y=0;
            OCard owner=cardOf(m.card);
            OObject part=owner==null?null:m.target.find(owner);
            switch (m.property) {
                case POSITION -> { if (part!=null) { x=part.getLeft()+part.getWidth()/2; y=part.getTop()+part.getHeight()/2; } }
                case SCALE -> { x=100; y=100; }
                case OPACITY -> x=100;
                case VISIBLE -> x=part==null||part.getVisible()?1:0;
                case PATH -> x=0;
                case FILL -> x=Timeline.argb(part instanceof OShape shape?(shape.fillColor!=null?shape.fillColor:shape.gradientStart):java.awt.Color.WHITE);
                case STROKE -> x=Timeline.argb(part instanceof OShape shape&&shape.strokeColor!=null?shape.strokeColor:java.awt.Color.BLACK);
                case TEXT_COLOR -> x=Timeline.argb(part instanceof OField field&&field.color!=null?field.color:java.awt.Color.BLACK);
                case ICON -> x=part instanceof OButton button?button.icon:0;
                case EXPRESSION3D -> {
                    ONode3D node=owner==null?null:Node3DTrack.find(owner,m.target);
                    java.util.List<String> names=node==null?null:Expressions3D.names(node);
                    java.util.List<String> real=names==null?null:Expressions3D.resolve(names,m.channel);
                    java.util.Map<String,Float> now=names==null?null:Expressions3D.parse(names,node.expression,null);
                    x=real==null||now==null?0:Math.round(now.getOrDefault(real.get(0),0f)*100);
                }
                default -> {
                    if (m.property.effect()) x=effectAmount(owner,m.target,m.property);
                    else if (m.property.look()) x=lookValue(m.property);
                }
            }
            key=new Timeline.Key(ms,x,y,Timeline.Curve.LINEAR);
        } else {
            Timeline.Key at=m.track(m.keys).at(ms*1000L);
            double x=at.x();
            if (m.property==Timeline.Property.PATH) x=Math.min(100,Math.max(0,index==m.keys.size()?100:x));
            key=new Timeline.Key(ms,x,at.y(),at.z(),at.curve());
        }
        m.keys.add(index,key);
        select(new Selection(selection.row,index));
    }
    /**
     * A keyframe at the playhead of where a 3D node (not a camera) is now, its turn, size or light: move it (Edit 3D Space,
     * or a script), move the playhead, press Add keyframe.
     */
    private void recordNode(DraftMotion m,ONode3D node) {
        double[] own=Node3DTrack.own(node,m.property);
        int at=0;
        while (at<m.keys.size() && m.keys.get(at).ms()<cursor) at++;
        Timeline.Curve curve=at<m.keys.size() && m.keys.get(at).ms()==cursor?m.keys.get(at).curve():Timeline.Curve.EASE;
        List<Timeline.Key> revised=new ArrayList<>(m.keys);
        Timeline.Key key=new Timeline.Key(cursor,own[0],m.property==Timeline.Property.LIGHT3D||m.property.colour()?0:own[1],
            m.property==Timeline.Property.LIGHT3D||m.property.colour()?0:own[2],curve);
        if (at<revised.size() && revised.get(at).ms()==cursor) revised.set(at,key);
        else if (revised.size()<Timeline.MAX_KEYS) revised.add(at,key);
        else return;
        try { m.track(revised); }
        catch (IllegalArgumentException e) { status.setText(t("Invalid or duplicate keyframe")); return; }
        m.keys.clear();
        m.keys.addAll(revised);
        select(new Selection(selection.row,at));
        status.setText(t("Move the 3D node, move the playhead and press Add keyframe."));
    }
    /** The amount of an effect a part or the card has of its own (its neutral amount when it has none) */
    private static double effectAmount(OCard owner,Timeline.Target target,Timeline.Property property) {
        OObject o=owner==null?null:target.find(owner);
        double neutral=property.neutral();
        if (o==null || o.effects==null) return neutral;
        for (String step:o.effects.text.split("[;\\n]+")) {
            String[] words=step.trim().split("\\s+");
            if (words.length==2 && words[0].equalsIgnoreCase(property.effectName())) {
                try { double v=Double.parseDouble(words[1]); double[] r=property.range(); return Math.max(r[0],Math.min(r[1],v)); }
                catch (NumberFormatException e) { return neutral; }
            }
        }
        return neutral;
    }
    /** The stack's 3D look value now (look3D) */
    private double lookValue(Timeline.Property property) {
        String v=Scene3DLook.get(stack,property.lookKey());
        if (v==null || v.isEmpty()) return property==Timeline.Property.CONTRAST3D||property==Timeline.Property.SATURATION3D?1:0;
        try { return Double.parseDouble(v.split(",")[0].trim()); } catch (NumberFormatException e) { return 0; }
    }

    /** Delete or Backspace: not in a text field being typed in, nor while another window is in front. */
    private void deleteKey() {
        Window window=SwingUtilities.getWindowAncestor(body);
        if (window!=null && window.isActive() && !typing()) deleteSelection();
    }
    private void deleteSelection() {
        if (selection==null || draft==null) return;
        if (picked.size()>1 || selection.row.lane==Lane.PART) {
            List<Selection> items=new ArrayList<>(picked);
            if (selection.row.lane==Lane.PART && picked.isEmpty())
                for (int m:groups.get(selection.row.index).motions()) items.add(new Selection(new Row(Lane.MOTION,m),-1));
            deleteItems(items);
            return;
        }
        Row row=selection.row;
        switch (row.lane) {
            case PART -> {}
            case BGM -> draft.bgm=null;
            case SOUND -> draft.sounds.remove(row.index);
            case MOTION -> {
                DraftMotion m=draft.motions.get(row.index);
                if (selection.item>=0 && selection.item<m.keys.size()) m.keys.remove(selection.item);
                else draft.motions.remove(row.index);
            }
            case CUT -> { if (selection.item>=0) draft.cuts.remove(selection.item); }
            case MARKER -> { if (selection.item>=0) draft.markers.remove(selection.item); }
        }
        selection=null;
        rebuildRows();
        updateDetails();
        renderPreview();
    }

    /** Removes these items: keys, whole motions (item -1), switches, markers and sound clips. */
    private void deleteItems(List<Selection> items) {
        java.util.TreeSet<Integer> motions=new java.util.TreeSet<>(), sounds=new java.util.TreeSet<>(), cuts=new java.util.TreeSet<>(), markers=new java.util.TreeSet<>();
        Map<Integer,java.util.TreeSet<Integer>> keys=new HashMap<>();
        for (Selection it:items) switch (it.row.lane) {
            case BGM -> draft.bgm=null;
            case SOUND -> sounds.add(it.row.index);
            case MOTION -> { if (it.item<0) motions.add(it.row.index); else keys.computeIfAbsent(it.row.index,k->new java.util.TreeSet<>()).add(it.item); }
            case CUT -> { if (it.item>=0) cuts.add(it.item); }
            case MARKER -> { if (it.item>=0) markers.add(it.item); }
            case PART -> {}
        }
        for (var entry:keys.entrySet()) for (int k:entry.getValue().descendingSet()) draft.motions.get(entry.getKey()).keys.remove(k);
        for (int i:motions.descendingSet()) draft.motions.remove(i);
        for (int i:sounds.descendingSet()) draft.sounds.remove(i);
        for (int i:cuts.descendingSet()) draft.cuts.remove(i);
        for (int i:markers.descendingSet()) draft.markers.remove(i);
        selection=null;
        picked.clear();
        rebuildRows();
        updateDetails();
        renderPreview();
    }

    // ------------------------------------------------------------------------------------------------- copy and paste

    /** A copied item with what it needs to be pasted into this or another timeline. */
    private record Copied(Lane lane,int card,Timeline.Target target,Timeline.Property property,Timeline.PathBinding path,
            Timeline.Key key,Show.Cut cut,Timeline.Marker marker,Show.Sound sound,String channel) {
        int ms() { return key!=null?key.ms():cut!=null?cut.ms():marker!=null?marker.ms():sound.at(); }
    }
    private static List<Copied> copied=List.of();
    /** The selected items, or the selected one. */
    private List<Selection> chosenItems() {
        if (!picked.isEmpty()) return new ArrayList<>(picked);
        if (selection!=null && (selection.item>=0 || selection.row.lane==Lane.BGM || selection.row.lane==Lane.SOUND)) return List.of(selection);
        return List.of();
    }
    private void copyItems() {
        if (draft==null || !commitDetails()) return;
        List<Copied> list=new ArrayList<>();
        for (Selection it:chosenItems()) switch (it.row.lane) {
            case BGM -> list.add(new Copied(Lane.BGM,0,null,null,null,null,null,null,draft.bgm,null));
            case SOUND -> list.add(new Copied(Lane.SOUND,0,null,null,null,null,null,null,draft.sounds.get(it.row.index),null));
            case MOTION -> {
                DraftMotion m=draft.motions.get(it.row.index);
                list.add(new Copied(Lane.MOTION,m.card,m.target,m.property,m.path,m.keys.get(it.item),null,null,null,m.channel));
            }
            case CUT -> list.add(new Copied(Lane.CUT,0,null,null,null,null,draft.cuts.get(it.item),null,null,null));
            case MARKER -> list.add(new Copied(Lane.MARKER,0,null,null,null,null,null,draft.markers.get(it.item),null,null));
            case PART -> {}
        }
        if (list.isEmpty()) return;
        copied=List.copyOf(list);
        status.setText(t("{0} items copied. Move the playhead and paste them.",list.size()));
    }
    /**
     * The copied items at the playhead, their spacing kept: keys go back to the same part's motion (made when missing),
     * or into the selected motion when they all came from one motion of the same property.
     */
    private void pasteItems() {
        if (draft==null || away || copied.isEmpty() || !commitDetails()) return;
        pausePlayback();
        int base=Integer.MAX_VALUE;
        for (Copied c:copied) base=Math.min(base,c.ms());
        int offset=cursor-base;
        DraftMotion into=null;
        if (selection!=null && selection.row.lane==Lane.MOTION && copied.stream().allMatch(c->c.lane==Lane.MOTION)
                && copied.stream().map(c->List.of(c.card,c.target,c.property)).distinct().count()==1) {
            DraftMotion chosen=draft.motions.get(selection.row.index);
            if (chosen.property==copied.get(0).property) into=chosen;
        }
        List<Object[]> placed=new ArrayList<>(); // {lane, motion or item object, ms}
        int skipped=0;
        for (Copied c:copied) {
            int ms=(int)Math.max(0,Math.min(Timeline.MAX_MS,(long)c.ms()+offset));
            switch (c.lane) {
                case MOTION -> {
                    DraftMotion m=into!=null?into:motionFor(c);
                    if (m==null || m.keys.size()>=Timeline.MAX_KEYS) { skipped++; continue; }
                    m.keys.removeIf(k->k.ms()==ms);
                    int index=0;
                    while (index<m.keys.size() && m.keys.get(index).ms()<ms) index++;
                    m.keys.add(index,new Timeline.Key(ms,c.key.x(),c.key.y(),c.key.z(),c.key.curve()));
                    placed.add(new Object[]{Lane.MOTION,m,ms});
                }
                case CUT -> {
                    if (!stackMode || draft.cuts.size()>=Show.MAX_CUTS) { skipped++; continue; }
                    Show.Cut cut=c.cut.at(ms);
                    draft.cuts.add(cut);
                    placed.add(new Object[]{Lane.CUT,cut,ms});
                }
                case MARKER -> {
                    if (draft.markers.size()>=Show.MAX_MARKERS) { skipped++; continue; }
                    Timeline.Marker marker=new Timeline.Marker(ms,c.marker.name());
                    draft.markers.add(marker);
                    placed.add(new Object[]{Lane.MARKER,marker,ms});
                }
                case BGM, SOUND -> {
                    Show.Sound sound=c.sound.at(ms);
                    if (c.lane==Lane.BGM && draft.bgm==null) { draft.bgm=sound; placed.add(new Object[]{Lane.BGM,sound,ms}); }
                    else if (draft.sounds.size()<Show.MAX_SOUNDS) { draft.sounds.add(sound); placed.add(new Object[]{Lane.SOUND,sound,ms}); }
                    else skipped++;
                }
                case PART -> {}
            }
        }
        sortCuts();
        rebuildRows();
        picked.clear();
        for (Object[] p:placed) {
            Selection item=switch ((Lane)p[0]) {
                case MOTION -> {
                    int m=draft.motions.indexOf(p[1]);
                    List<Timeline.Key> keys=draft.motions.get(m).keys;
                    int k=0;
                    while (keys.get(k).ms()!=(int)p[2]) k++;
                    yield new Selection(new Row(Lane.MOTION,m),k);
                }
                case CUT -> new Selection(new Row(Lane.CUT,0),draft.cuts.indexOf(p[1]));
                case MARKER -> new Selection(new Row(Lane.MARKER,0),draft.markers.lastIndexOf(p[1]));
                case BGM -> new Selection(new Row(Lane.BGM,0),-1);
                default -> new Selection(new Row(Lane.SOUND,draft.sounds.lastIndexOf(p[1])),-1);
            };
            picked.add(item);
        }
        selection=picked.isEmpty()?null:picked.iterator().next();
        status.setText(skipped==0?" ":t("{0} items could not be pasted here.",skipped));
        updateDetails();
        lanes.repaint();
        renderPreview();
    }
    /** The motion of this timeline for a copied key's part and property, made when the part has none (and can have it here). */
    private DraftMotion motionFor(Copied c) {
        for (DraftMotion m:draft.motions) if (m.same(c.card,c.target,c.property,c.channel)) return m.property==c.property?m:null;
        if ((c.card==0)==stackMode || draft.motions.size()>=Show.MAX_MOTIONS) return null; // a card timeline's part in a stack timeline, or the other way
        DraftMotion m=new DraftMotion(c.card,c.target,c.property,c.path,c.channel);
        draft.motions.add(m);
        return m;
    }
    private void selectAll() {
        if (draft==null || away || !commitDetails()) return;
        picked.clear();
        if (draft.bgm!=null) picked.add(new Selection(new Row(Lane.BGM,0),-1));
        for (int i=0;i<draft.sounds.size();i++) picked.add(new Selection(new Row(Lane.SOUND,i),-1));
        for (int i=0;i<draft.motions.size();i++) for (int k=0;k<draft.motions.get(i).keys.size();k++) picked.add(new Selection(new Row(Lane.MOTION,i),k));
        for (int i=0;i<draft.cuts.size();i++) picked.add(new Selection(new Row(Lane.CUT,0),i));
        for (int i=0;i<draft.markers.size();i++) picked.add(new Selection(new Row(Lane.MARKER,0),i));
        selection=picked.isEmpty()?null:picked.iterator().next();
        updateDetails();
        lanes.repaint();
    }

    // ------------------------------------------------------------------------------------------------- settings

    private void editSettings() {
        if (draft==null || !commitDetails()) return;
        JTextField name=new JTextField(draft.name,18);
        Show.Start[] starts=stackMode?new Show.Start[]{Show.Start.MANUAL,Show.Start.OPEN_STACK}
            :new Show.Start[]{Show.Start.MANUAL,Show.Start.OPEN_CARD,Show.Start.CLICK};
        JComboBox<Show.Start> start=new JComboBox<>(starts);
        start.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":startName((Show.Start)v),i,s,f);
            }
        });
        start.setSelectedItem(draft.start);
        JComboBox<PartChoice> source=new JComboBox<>();
        if (!stackMode) for (PartChoice p:parts(0)) {
            if (p.target.type().equals("panel")) continue;
            source.addItem(p);
            if (p.target.equals(draft.source) || draft.source==null && p.target.equals(initialTarget)) source.setSelectedItem(p);
        }
        source.setVisible(draft.start==Show.Start.CLICK);
        start.addActionListener(e->{ source.setVisible(start.getSelectedItem()==Show.Start.CLICK); SwingUtilities.getWindowAncestor(start).pack(); });
        JCheckBox loop=new JCheckBox(t("Loop"),draft.loop);
        JCheckBox fixedEnd=new JCheckBox(t("End at (ms):"),draft.end>0);
        JSpinner end=new JSpinner(new SpinnerNumberModel(draft.end>0?draft.end:Math.max(1,duration()),1,Timeline.MAX_MS,100));
        end.setEnabled(draft.end>0);
        fixedEnd.addActionListener(e->end.setEnabled(fixedEnd.isSelected()));
        JLabel script=new JLabel();
        script.setFont(new Font(Font.MONOSPACED,Font.PLAIN,script.getFont().getSize()));
        script.setText(t("Script:")+" animation play \""+draft.name.replace("\"","")+"\" of this "+(stackMode?"stack":"card"));
        // the tempo: from a time, beats a minute and beats a bar (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2)
        JCheckBox useTempo=new JCheckBox(t("Tempo (bars and beats on the ruler)"),!draft.tempo.isEmpty());
        useTempo.setName("showTempo");
        javax.swing.table.DefaultTableModel tempoModel=new javax.swing.table.DefaultTableModel(new Object[]{t("From (ms)"),t("BPM"),t("Beats a bar")},0) {
            @Override public Class<?> getColumnClass(int column) { return column==1?Double.class:Integer.class; }
        };
        for (Show.Tempo tempo:draft.tempo) tempoModel.addRow(new Object[]{tempo.ms(),tempo.bpm(),tempo.beats()});
        if (draft.tempo.isEmpty()) tempoModel.addRow(new Object[]{0,120.0,4});
        JTable tempoTable=new JTable(tempoModel);
        tempoTable.setName("showTempoTable");
        tempoTable.setPreferredScrollableViewportSize(new Dimension(320,4*tempoTable.getRowHeight()));
        JButton addTempo=new JButton(t("Add Tempo Change at Playhead")), removeTempo=new JButton(t("Remove"));
        addTempo.addActionListener(e->{
            int last=tempoModel.getRowCount()-1;
            tempoModel.addRow(new Object[]{cursor,tempoModel.getValueAt(last,1),tempoModel.getValueAt(last,2)});
        });
        removeTempo.addActionListener(e->{
            int row=tempoTable.getSelectedRow();
            if (row>=0 && tempoModel.getRowCount()>1) tempoModel.removeRow(row);
        });
        Runnable tempoEnabled=()->{ tempoTable.setEnabled(useTempo.isSelected()); addTempo.setEnabled(useTempo.isSelected()); removeTempo.setEnabled(useTempo.isSelected()); };
        useTempo.addActionListener(e->tempoEnabled.run());
        tempoEnabled.run();
        JScrollPane tempoScroll=new JScrollPane(tempoTable);
        JLabel tempoHint=new JLabel(t("Bar 1 starts at the first time. Scripts read the beat of this {0} and get animationBeat on each beat.",stackMode?"stack":"card"));
        JButton remove=new JButton(t("Delete this timeline"));
        final boolean[] deleted={false};
        remove.addActionListener(e->{
            if (JOptionPane.showConfirmDialog(DialogPlace.over(this),t("Delete the timeline {0}? Its sounds stay in the stack.",draft.name),t("Settings…"),
                    JOptionPane.OK_CANCEL_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.OK_OPTION) return;
            deleted[0]=true;
            SwingUtilities.getWindowAncestor(remove).dispose();
        });
        JPanel panel=new JPanel();
        panel.setLayout(new BoxLayout(panel,BoxLayout.Y_AXIS));
        panel.add(row(new JLabel(t("Name:")),name));
        panel.add(row(new JLabel(t("Starts:")),start,source));
        panel.add(row(loop));
        panel.add(row(fixedEnd,end));
        panel.add(row(useTempo));
        panel.add(row(tempoScroll));
        panel.add(row(addTempo,removeTempo));
        panel.add(row(tempoHint));
        panel.add(row(script));
        Show.Def asIs=currentDef();
        if (asIs!=null && !asIs.trackNames().isEmpty()) {
            JLabel trackScript=new JLabel("set the volume of track \""+asIs.trackNames().get(0).replace("\"","")+"\" of animation \""
                +draft.name.replace("\"","")+"\" of this "+(stackMode?"stack":"card")+" to 0");
            trackScript.setFont(script.getFont());
            panel.add(row(trackScript));
        }
        panel.add(row(remove));
        int answer=JOptionPane.showConfirmDialog(DialogPlace.over(this),panel,t("Settings…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE);
        if (deleted[0]) { delete(); return; }
        if (answer!=JOptionPane.OK_OPTION) return;
        try { end.commitEdit(); } catch (java.text.ParseException ignored) {}
        if (tempoTable.isEditing()) tempoTable.getCellEditor().stopCellEditing();
        List<Show.Tempo> tempi=new ArrayList<>();
        if (useTempo.isSelected()) {
            try {
                for (int i=0;i<tempoModel.getRowCount();i++) {
                    Object ms=tempoModel.getValueAt(i,0), bpm=tempoModel.getValueAt(i,1), beats=tempoModel.getValueAt(i,2);
                    if (!(ms instanceof Number m) || !(bpm instanceof Number b) || !(beats instanceof Number n)) throw new IllegalArgumentException();
                    tempi.add(new Show.Tempo(m.intValue(),b.doubleValue(),n.intValue()));
                }
                new Show.Def("tempo",true).withTempo(tempi);
            } catch (IllegalArgumentException e) {
                error(t("Invalid tempo: give each change its own time, 20 to 400 BPM and 1 to 16 beats a bar."));
                return;
            }
        }
        String newName=name.getText().strip();
        if (newName.isEmpty()) { error(t("Give the timeline a name.")); return; }
        Show.Def other=Show.find(definitions(),newName);
        if (other!=null && !other.equals(original)) { error(t("That timeline name is already used.")); return; }
        Show.Start chosen=(Show.Start)start.getSelectedItem();
        PartChoice clicked=(PartChoice)source.getSelectedItem();
        if (chosen==Show.Start.CLICK && clicked==null) { error(t("Choose the part to click.")); return; }
        draft.name=newName;
        draft.start=chosen;
        draft.source=chosen==Show.Start.CLICK?clicked.target:null;
        draft.loop=loop.isSelected();
        draft.end=fixedEnd.isSelected()?((Number)end.getValue()).intValue():-1;
        draft.tempo.clear();
        draft.tempo.addAll(tempi);
        refreshNames();
        lanes.revalidate();
        lanes.repaint();
    }
    private static String startName(Show.Start start) {
        return switch (start) {
            case MANUAL -> t("Manually (from a script)");
            case OPEN_CARD -> t("When the card opens");
            case CLICK -> t("When this part is clicked:");
            case OPEN_STACK -> t("When the stack opens");
        };
    }
    /** A motion's property, and its expression's name for an expression */
    private static String motionName(DraftMotion m) {
        return m.channel==null?propertyName(m.property):propertyName(m.property)+" · "+m.channel;
    }
    static String propertyName(Timeline.Property p) {
        return switch (p) {
            case POSITION -> International.tc("shape","Position"); case ROTATION -> t("Rotation (degrees)"); case SCALE -> t("Scale (%)");
            case OPACITY -> t("Opacity (%)"); case VISIBLE -> t("Visible (0 / 1)"); case PATH -> t("Path progress (%)");
            case FILL -> t("Fill color"); case STROKE -> t("Stroke color");
            case POSITION3D -> t("3D position (m)"); case TURN3D -> t("3D direction (degrees)");
            case TEXT_COLOR -> t("Text color");
            case BLUR -> t("Blur (px)"); case BRIGHTNESS -> t("Brightness (%)"); case CONTRAST -> t("Contrast (%)");
            case SATURATE -> t("Saturation (%)"); case HUE -> t("Hue shift (degrees)"); case GRAYSCALE -> t("Grayscale (%)");
            case SEPIA -> t("Sepia (%)"); case INVERT -> t("Invert (%)");
            case SCALE3D -> t("3D size (%)"); case LIGHT3D -> t("Light intensity"); case LIGHT_COLOR3D -> t("Light color");
            case EXPOSURE3D -> t("3D exposure (stops)"); case CONTRAST3D -> t("3D contrast"); case SATURATION3D -> t("3D saturation");
            case WARMTH3D -> t("3D warmth"); case VIGNETTE3D -> t("3D vignette"); case BLOOM3D -> t("3D bloom");
            case RGBSHIFT -> t("RGB shift (px)"); case GLITCH -> t("Glitch (%)"); case SCANLINES -> t("Scan lines (%)");
            case VIGNETTE -> t("Vignette (%)"); case GRAIN -> t("Film grain (%)"); case GLOW -> t("Glow (%)");
            case ZOOMBLUR -> t("Zoom blur (%)"); case PIXELATE -> t("Pixelate (px)");
            case EXPRESSION3D -> t("Expression (%)"); case ICON -> t("Icon (ID)");
        };
    }

    // ------------------------------------------------------------------------------------------------- details

    private void select(Selection next) {
        if (!commitDetails()) return;
        selection=next;
        // The picked items follow a plain selection: the item itself (a sound row is its clip), or none for a row.
        boolean item=next!=null && (next.item>=0 || next.row.lane==Lane.BGM || next.row.lane==Lane.SOUND);
        if (!item) picked.clear();
        else if (!picked.contains(next)) { picked.clear(); picked.add(next); }
        if (next!=null && next.item>=0) {
            int ms=itemTime(next);
            if (ms>=0) cursor=ms;
        }
        updateDetails();
        lanes.repaint();
        renderPreview();
    }
    private int itemTime(Selection s) {
        return switch (s.row.lane) {
            case MOTION -> s.item<draft.motions.get(s.row.index).keys.size()?draft.motions.get(s.row.index).keys.get(s.item).ms():-1;
            case CUT -> s.item<draft.cuts.size()?draft.cuts.get(s.item).ms():-1;
            case MARKER -> s.item<draft.markers.size()?draft.markers.get(s.item).ms():-1;
            default -> -1;
        };
    }

    /** The fields of the selected item; each change goes into the draft at once. */
    private void updateDetails() {
        details.removeAll();
        if (draft!=null && picked.size()>1) {
            details.add(row(new JLabel(t("{0} items selected. Drag one of them to move them all; ⌘C copies them.",picked.size())),
                button("Remove","showRemove",this::deleteSelection)));
        } else if (draft!=null && selection!=null) {
            Row row=selection.row;
            switch (row.lane) {
                case PART -> {
                    PartGroup g=groups.get(row.index);
                    details.add(row(new JLabel(partName(g.card(),g.target())),
                        button("Remove motion","showRemoveMotion",this::deleteSelection)));
                    details.add(row(new JLabel(t("A ◆ in this row is every keyframe of the part at that time: drag it to move them together."))));
                }
                case BGM, SOUND -> {
                    Show.Sound sound=row.lane==Lane.BGM?draft.bgm:draft.sounds.get(row.index);
                    JSpinner at=msSpinner(sound.at(),value->{
                        Show.Sound moved=sound.at(value);
                        if (row.lane==Lane.BGM) draft.bgm=moved; else draft.sounds.set(row.index,moved);
                    });
                    at.setName("showSoundAt");
                    details.add(row(new JLabel(soundName(sound)),new JLabel(t("Start (ms)")),at,
                        new JLabel(t("Length: {0} ms",sound.duration())),button("Remove","showRemove",this::deleteSelection)));
                    details.add(soundSettings(row,sound));
                }
                case MOTION -> {
                    DraftMotion m=draft.motions.get(row.index);
                    JPanel line=row(new JLabel(partName(m.card,m.target)+" · "+motionName(m)),
                        button("Add keyframe","showAddKey",this::addKey));
                    if (m.property==Timeline.Property.PATH) line.add(button("Path settings…","showPath",()->{
                        Timeline.PathBinding path=choosePath(m.card,m.target,m.path);
                        if (path!=null) { m.path=path; renderPreview(); }
                    }));
                    line.add(button("Remove motion","showRemoveMotion",()->{ selection=new Selection(row,-1); deleteSelection(); }));
                    details.add(line);
                    if (selection.item>=0 && selection.item<m.keys.size()) details.add(keyEditor(m,selection.item));
                    else details.add(row(new JLabel(m.keys.isEmpty()?t("Move the playhead and press Add keyframe."):t("Click a keyframe (◆) to edit it."))));
                }
                case CUT -> {
                    if (selection.item>=0 && selection.item<draft.cuts.size()) {
                        Show.Cut cut=draft.cuts.get(selection.item);
                        JComboBox<CardChoice> to=new JComboBox<>(cards().toArray(new CardChoice[0]));
                        for (int i=0;i<to.getItemCount();i++) if (to.getItemAt(i).id==cut.card()) to.setSelectedIndex(i);
                        to.setName("showCutCard");
                        JSpinner at=msSpinner(cut.ms(),value->replaceCut(currentCut().at(value)));
                        to.addActionListener(e->{ CardChoice c=(CardChoice)to.getSelectedItem(); if (c!=null) replaceCut(new Show.Cut(currentCut().ms(),c.id,currentCut().effect())); });
                        details.add(row(new JLabel(t("Card switch")),new JLabel(t("Time (ms)")),at,new JLabel(t("Go to")),to,
                            button("Remove","showRemove",this::deleteSelection)));
                        details.add(effectEditor(cut));
                        details.add(row(new JLabel(t("A switch goes as go card does (closeCard, openCard…), with this visual effect."))));
                    } else details.add(row(new JLabel(t("Click a card switch (◆) to edit it."))));
                }
                case MARKER -> {
                    if (selection.item>=0 && selection.item<draft.markers.size()) {
                        Timeline.Marker marker=draft.markers.get(selection.item);
                        JTextField name=new JTextField(marker.name(),16);
                        name.setName("showMarkerName");
                        JSpinner at=msSpinner(marker.ms(),value->{
                            Timeline.Marker now=draft.markers.get(selection.item);
                            draft.markers.set(selection.item,new Timeline.Marker(value,now.name()));
                        });
                        name.addActionListener(e->commitDetails());
                        name.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { commitDetails(); } });
                        name.putClientProperty("marker",selection.item);
                        details.add(row(new JLabel(t("Marker")),new JLabel(t("Time (ms)")),at,new JLabel(t("Name:")),name,
                            button("Remove","showRemove",this::deleteSelection)));
                        details.add(row(new JLabel("on animationMarker timelineName, markerName, ms")));
                    } else details.add(row(new JLabel(t("Click a marker (◆) to edit it."))));
                }
            }
        } else if (draft!=null) {
            details.add(row(new JLabel(rows.isEmpty()?t("Use + Add to place a BGM, sound effects or motions."):t("Click an item to edit it, and drag it to move it. Shift-click, or drag a box over empty space, to select several."))));
        }
        details.revalidate();
        details.repaint();
        pack(false);
    }
    private Show.Cut currentCut() { return draft.cuts.get(selection.item); }
    /** The visual effect of a card switch: an effect and its speed, as the visual effect command writes them. */
    private JPanel effectEditor(Show.Cut cut) {
        JComboBox<String> effect=new JComboBox<>(), speed=new JComboBox<>();
        effect.setName("showCutEffect");speed.setName("showCutSpeed");
        effect.addItem("");
        for (String name:GVisualEffectWindow.EFFECTS) if (!name.equals("plain")) effect.addItem(name);
        for (String word:GVisualEffectWindow.SPEEDS) speed.addItem(word);
        effect.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":((String)v).isEmpty()?t("No effect"):v,i,s,f);
            }
        });
        speed.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                return super.getListCellRendererComponent(l,v==null?"":((String)v).isEmpty()?t("normal"):v,i,s,f);
            }
        });
        String chosenSpeed="";
        String rest=cut.effect();
        for (String word:GVisualEffectWindow.SPEEDS) if (!word.isEmpty() && (rest.endsWith(" "+word) || rest.equals(word))) {
            if (word.length()>chosenSpeed.length()) chosenSpeed=word;
        }
        if (!chosenSpeed.isEmpty()) rest=rest.substring(0,rest.length()-chosenSpeed.length()).strip();
        effect.setSelectedItem(rest);
        if (effect.getSelectedIndex()<0) { effect.addItem(rest); effect.setSelectedItem(rest); }
        speed.setSelectedItem(chosenSpeed);
        speed.setEnabled(!rest.isEmpty());
        java.awt.event.ActionListener changed=e->{
            String name=(String)effect.getSelectedItem(), pace=(String)speed.getSelectedItem();
            speed.setEnabled(name!=null && !name.isEmpty());
            String text=name==null||name.isEmpty()?"":(name+(pace==null||pace.isEmpty()?"":" "+pace));
            if (!text.equals(currentCut().effect())) replaceCut(new Show.Cut(currentCut().ms(),currentCut().card(),text));
        };
        effect.addActionListener(changed);
        speed.addActionListener(changed);
        return row(new JLabel(t("Visual Effects")),effect,new JLabel(t("Effect speed:")),speed);
    }
    private void replaceCut(Show.Cut cut) {
        draft.cuts.set(selection.item,cut);
        sortCuts();
        selection=new Selection(selection.row,draft.cuts.indexOf(cut));
        picked.clear();
        picked.add(selection);
        lanes.repaint();
        renderPreview();
    }
    private JPanel keyEditor(DraftMotion m,int index) {
        Timeline.Key key=m.keys.get(index);
        // The key these fields belong to. A field also gives its value when it loses the focus, and by then the key clicked
        // is the selected one: its values were replaced with this one's.
        Timeline.Key[] own={key};
        JSpinner at=msSpinner(key.ms(),value->own[0]=changeKey(m,own[0],new Timeline.Key(value,own[0].x(),own[0].y(),own[0].z(),own[0].curve())));
        at.setName("showKeyTime");
        boolean colour=m.property.colour();
        JTextField x=new JTextField(colour?colourText(key.x()):OShape.num(key.x()),colour?9:7), y=new JTextField(OShape.num(key.y()),7),
            z=new JTextField(OShape.num(key.z()),7);
        x.setName("showKeyX");y.setName("showKeyY");z.setName("showKeyZ");
        boolean camera=m.property==Timeline.Property.TURN3D && isCamera(m);
        boolean twoValues=m.property==Timeline.Property.POSITION || m.property==Timeline.Property.SCALE
            || m.property==Timeline.Property.POSITION3D || m.property==Timeline.Property.TURN3D || m.property==Timeline.Property.SCALE3D;
        boolean threeValues=m.property==Timeline.Property.POSITION3D || m.property==Timeline.Property.SCALE3D
            || m.property==Timeline.Property.TURN3D && !camera;
        y.setVisible(twoValues);
        JComboBox<Timeline.Curve> curve=new JComboBox<>(Timeline.Curve.values());
        curve.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> l,Object v,int i,boolean s,boolean f) {
                String label=v==null?"":TimelineDialog.curveName((Timeline.Curve)v);
                return super.getListCellRendererComponent(l,label,i,s,f);
            }
        });
        curve.setSelectedItem(key.curve());
        curve.setVisible(m.property!=Timeline.Property.VISIBLE);
        Runnable values=()->{
            try {
                Timeline.Key now=own[0];
                double vx=colour?colourValue(x.getText()):Double.parseDouble(x.getText().trim()), vy=twoValues?Double.parseDouble(y.getText().trim()):now.y();
                double vz=threeValues?Double.parseDouble(z.getText().trim()):now.z();
                own[0]=changeKey(m,now,new Timeline.Key(now.ms(),vx,vy,vz,(Timeline.Curve)curve.getSelectedItem()));
            } catch (RuntimeException e) { status.setText(t("Invalid or duplicate keyframe")); }
        };
        for (JTextField field:new JTextField[]{x,y,z}) {
            field.addActionListener(e->values.run());
            field.addFocusListener(new FocusAdapter() { @Override public void focusLost(FocusEvent e) { values.run(); } });
        }
        curve.addActionListener(e->values.run());
        if (colour) {
            // a swatch that opens the colour chooser, next to the #AARRGGBB text
            JButton swatch=new JButton(t("Color…"));
            swatch.setName("showKeyColour");
            swatch.setIcon(swatchIcon(Timeline.colour(key.x())));
            swatch.addActionListener(e->{
                java.awt.Color before=Timeline.colour(own[0].x());
                java.awt.Color chosen=GColorDialog.getColor(PCARD.pc,before,false);
                if (chosen==null || chosen.equals(before)) return;
                x.setText(colourText(Timeline.argb(chosen)));
                swatch.setIcon(swatchIcon(chosen));
                values.run();
            });
            return row(new JLabel(t("Time (ms)")),at,new JLabel(International.tc("shape","Color")),x,swatch,curve,button("Remove keyframe","showRemoveKey",this::deleteSelection));
        }
        if (m.property==Timeline.Property.TURN3D && !camera)
            return row(new JLabel(t("Time (ms)")),at,new JLabel(t("Heading (degrees)")),x,new JLabel(t("Tilt (degrees)")),y,
                new JLabel(t("Roll (degrees)")),z,curve,button("Remove keyframe","showRemoveKey",this::deleteSelection));
        if (threeValues)
            return row(new JLabel(t("Time (ms)")),at,new JLabel("X"),x,new JLabel("Y"),y,new JLabel("Z"),z,curve,
                button("Remove keyframe","showRemoveKey",this::deleteSelection));
        if (m.property==Timeline.Property.TURN3D)
            return row(new JLabel(t("Time (ms)")),at,new JLabel(t("Heading (degrees)")),x,new JLabel(t("Tilt (degrees)")),y,curve,
                button("Remove keyframe","showRemoveKey",this::deleteSelection));
        return row(new JLabel(t("Time (ms)")),at,new JLabel(m.property==Timeline.Property.POSITION?"X":t("Value")),x,
            new JLabel(twoValues?"Y":""),y,curve,button("Remove keyframe","showRemoveKey",this::deleteSelection));
    }
    /** Whether a motion's target is the 3D camera (its turn has no roll) */
    private boolean isCamera(DraftMotion m) {
        OCard owner=cardOf(m.card);
        return owner!=null && Camera3DTrack.find(owner,m.target)!=null;
    }
    /** A colour key value as #AARRGGBB (#RRGGBB when opaque). */
    static String colourText(double value) {
        long v=(long)value;
        return (v>>>24)==255?String.format("#%06X",v&0xFFFFFF):String.format("#%08X",v);
    }
    /** #RRGGBB, #AARRGGBB or a colour name as a key value. */
    static double colourValue(String text) {
        java.awt.Color c=OShape.color(text.trim());
        if (c==null) throw new IllegalArgumentException("Invalid colour");
        return Timeline.argb(c);
    }
    private static Icon swatchIcon(java.awt.Color c) {
        return new Icon() {
            public int getIconWidth() { return 14; }
            public int getIconHeight() { return 14; }
            public void paintIcon(Component comp,java.awt.Graphics g,int x,int y) {
                g.setColor(java.awt.Color.WHITE);g.fillRect(x,y,14,14);
                g.setColor(java.awt.Color.LIGHT_GRAY);g.fillRect(x,y,7,7);g.fillRect(x+7,y+7,7,7);
                g.setColor(c);g.fillRect(x,y,14,14);
                g.setColor(java.awt.Color.GRAY);g.drawRect(x,y,13,13);
            }
        };
    }
    /** The motion's key old replaced; the key it is now (old when the new one is not valid, or old is no longer in the motion). */
    private Timeline.Key changeKey(DraftMotion m,Timeline.Key old,Timeline.Key key) {
        int at=m.keys.indexOf(old);
        if (at<0) return old;
        List<Timeline.Key> revised=new ArrayList<>(m.keys);
        revised.set(at,key);
        Timeline.Key result=old;
        try {
            List<Timeline.Key> sorted=m.track(revised).keys();
            // the selected key, found again: a new time can change the order
            boolean here=selection!=null && selection.row.lane==Lane.MOTION && selection.item>=0 && selection.item<m.keys.size()
                && draft.motions.get(selection.row.index)==m;
            Timeline.Key selected=!here?null:selection.item==at?key:m.keys.get(selection.item);
            m.keys.clear();
            m.keys.addAll(sorted);
            if (here) selection=new Selection(selection.row,m.keys.indexOf(selected));
            result=key;
            status.setText(" ");
        } catch (IllegalArgumentException e) { status.setText(t("Invalid or duplicate keyframe")); }
        lanes.repaint();
        renderPreview();
        return result;
    }
    /** A sound's track, volume, pan and fades (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2). */
    private JPanel soundSettings(Row row,Show.Sound sound) {
        JTextField track=new JTextField(sound.name(),8);
        track.setName("showSoundTrack");
        track.setToolTipText(t("Sounds with the same track name are one track: a script can set its volume and pan"));
        track.addActionListener(e->commitTrack(row,track));
        track.addFocusListener(new java.awt.event.FocusAdapter() {
            @Override public void focusLost(java.awt.event.FocusEvent e) { commitTrack(row,track); }
        });
        JSpinner volume=levelSpinner(sound.volume(),0,100,5,"showSoundVolume",v->changeSound(row,s->s.mixed(s.name(),v,s.pan(),s.fadeIn(),s.fadeOut())));
        JSpinner pan=levelSpinner(sound.pan(),-100,100,10,"showSoundPan",v->changeSound(row,s->s.mixed(s.name(),s.volume(),v,s.fadeIn(),s.fadeOut())));
        pan.setToolTipText(t("-100 is left, 100 is right"));
        JSpinner fadeIn=levelSpinner(sound.fadeIn(),0,sound.duration(),100,"showSoundFadeIn",v->changeSound(row,s->s.mixed(s.name(),s.volume(),s.pan(),v,s.fadeOut())));
        JSpinner fadeOut=levelSpinner(sound.fadeOut(),0,sound.duration(),100,"showSoundFadeOut",v->changeSound(row,s->s.mixed(s.name(),s.volume(),s.pan(),s.fadeIn(),v)));
        return row(new JLabel(t("Track:")),track,new JLabel(t("Volume (%)")),volume,new JLabel(t("Pan:")),pan,
            new JLabel(t("Fade in (ms)")),fadeIn,new JLabel(t("Fade out (ms)")),fadeOut);
    }
    private JSpinner levelSpinner(int value,int min,int max,int step,String id,java.util.function.IntConsumer changed) {
        JSpinner spinner=new JSpinner(new SpinnerNumberModel(Math.max(min,Math.min(max,value)),min,max,step));
        spinner.setName(id);
        ((JSpinner.DefaultEditor)spinner.getEditor()).getTextField().setColumns(Math.max(3,Integer.toString(max).length()+1));
        spinner.addChangeListener(e->changed.accept(((Number)spinner.getValue()).intValue()));
        return spinner;
    }
    /** The selected BGM or sound replaced by what change makes of it. */
    private void changeSound(Row row,java.util.function.UnaryOperator<Show.Sound> change) {
        if (draft==null) return;
        try {
            if (row.lane==Lane.BGM) { if (draft.bgm!=null) draft.bgm=change.apply(draft.bgm); }
            else if (row.lane==Lane.SOUND && row.index<draft.sounds.size()) draft.sounds.set(row.index,change.apply(draft.sounds.get(row.index)));
        } catch (IllegalArgumentException e) { error(t("Invalid timeline sound settings")); return; }
        stopPlayback();
        lanes.repaint();
    }
    private void commitTrack(Row row,JTextField field) {
        Show.Sound now=row.lane==Lane.BGM?draft==null?null:draft.bgm:draft!=null && row.index<draft.sounds.size()?draft.sounds.get(row.index):null;
        if (now==null || now.name().equals(field.getText().strip())) return;
        if (field.getText().strip().length()>Show.MAX_TRACK_NAME) { error(t("A track name is up to {0} characters.",Show.MAX_TRACK_NAME)); return; }
        changeSound(row,s->s.mixed(field.getText(),s.volume(),s.pan(),s.fadeIn(),s.fadeOut()));
    }
    /**
     * Commits the field still being edited (a key's value, a time, a marker's name, a track's) into the item selected, before
     * another one is. False when its value is not valid.
     */
    private boolean commitDetails() {
        Component focus=focus();
        if (draft==null || selection==null) return true;
        if (focus!=null && SwingUtilities.getAncestorOfClass(JSpinner.class,focus) instanceof JSpinner spinner && SwingUtilities.isDescendingFrom(spinner,details)) {
            try { spinner.commitEdit(); } catch (java.text.ParseException e) { /* not a number: the spinner puts its value back */ }
        }
        if ((selection.row.lane==Lane.BGM || selection.row.lane==Lane.SOUND) && focus instanceof JTextField field && "showSoundTrack".equals(field.getName()))
            commitTrack(selection.row,field);
        if (selection.row.lane==Lane.MARKER && selection.item>=0 && selection.item<draft.markers.size()) {
            for (Component c:allComponents(details)) if (c instanceof JTextField field && "showMarkerName".equals(field.getName())) {
                try {
                    Timeline.Marker now=draft.markers.get(selection.item);
                    draft.markers.set(selection.item,new Timeline.Marker(now.ms(),field.getText()));
                } catch (IllegalArgumentException e) { error(t("Invalid timeline marker")); return false; }
            }
        }
        if (focus instanceof JTextField field && field.getName()!=null && field.getName().startsWith("showKey")) field.postActionEvent();
        lanes.repaint();
        return true;
    }
    private static List<Component> allComponents(Container parent) {
        List<Component> list=new ArrayList<>();
        for (Component c:parent.getComponents()) { list.add(c); if (c instanceof Container inner) list.addAll(allComponents(inner)); }
        return list;
    }
    private JSpinner msSpinner(int value,java.util.function.IntConsumer changed) {
        JSpinner spinner=new JSpinner(new SpinnerNumberModel(value,0,Timeline.MAX_MS,10));
        ((JSpinner.DefaultEditor)spinner.getEditor()).getTextField().setColumns(7);
        spinner.addChangeListener(e->{
            changed.accept(((Number)spinner.getValue()).intValue());
            cursor=((Number)spinner.getValue()).intValue();
            lanes.revalidate();
            lanes.repaint();
            renderPreview();
        });
        return spinner;
    }
    private void pack(boolean always) {
        Dimension wanted=getPreferredSize();
        if (always) pack();
        else if (getWidth()<wanted.width || getHeight()<wanted.height) setSize(Math.max(getWidth(),wanted.width),Math.max(getHeight(),wanted.height));
    }

    // ------------------------------------------------------------------------------------------------- preview

    /** The scenes are copies of the cards: taken again when the editor comes back to the front (the cards may have changed). */
    private void refreshScenes() {
        for (MovieScene scene:scenes.values()) scene.close();
        scenes.clear();
        renderPreview();
    }
    /** The card a stack timeline shows at this time: the last switch before it, else the card the editor was opened on. */
    private int cardAt(Show.Def def,int ms) {
        if (!stackMode) return card.id;
        int id=card.id;
        for (Show.Cut cut:def.cuts()) if (cut.ms()<=ms) id=cut.card();
        return id;
    }
    private void renderPreview() {
        Show.Def def=currentDef();
        if (def==null) { previewLabel.setIcon(null); return; }
        int id=cardAt(def,cursor);
        try {
            MovieScene scene=scenes.get(id);
            if (scene==null) {
                OCard source=stack.GetCardbyId(id);
                if (source==null) { previewLabel.setIcon(null); previewLabel.setText(t("Missing card")+" "+id); return; }
                scene=MovieScene.capture(source,def);
                scenes.put(id,scene);
            }
            int w=PREVIEW_W, h=Math.max(1,Math.min(400,(int)Math.round(PREVIEW_W*(double)stack.height/Math.max(1,stack.width))));
            BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            scene.render(def,cursor*1000L,0xffffff,image);
            previewLabel.setText(null);
            previewLabel.setIcon(new ImageIcon(image));
            previewLabel.setToolTipText(stackMode?cardName(id):null);
            renderError="";
        } catch (IOException | RuntimeException e) {
            renderError=e.getMessage()==null?"":e.getMessage();
            previewLabel.setIcon(null);
            previewLabel.setText("<html>"+t("Cannot show the preview.")+"</html>");
        }
    }

    // ------------------------------------------------------------------------------------------------- posing in the preview

    /** A part being dragged in the preview: its motion's card (0 in a card timeline), where it was pressed and its position then. */
    private static final class PoseDrag {
        MovieScene scene;
        int card;
        Timeline.Target target;
        double pressX, pressY, baseX, baseY;
        boolean moved;
    }
    private void installPosing() {
        previewLabel.setFocusable(true);
        MouseAdapter mouse=new MouseAdapter() {
            @Override public void mousePressed(MouseEvent e) { posePress(e.getPoint()); }
            @Override public void mouseDragged(MouseEvent e) { poseDragTo(e.getPoint()); }
            @Override public void mouseReleased(MouseEvent e) { poseRelease(); }
            @Override public void mouseMoved(MouseEvent e) {
                MovieScene scene=previewScene();
                java.awt.geom.Point2D.Double at=scene==null?null:previewPoint(scene,e.getPoint());
                boolean part=at!=null && scene.partAt(at.x,at.y)!=null;
                previewLabel.setCursor(part?Cursor.getPredefinedCursor(Cursor.MOVE_CURSOR):null);
            }
        };
        previewLabel.addMouseListener(mouse);
        previewLabel.addMouseMotionListener(mouse);
        int[][] arrows={{KeyEvent.VK_LEFT,-1,0},{KeyEvent.VK_RIGHT,1,0},{KeyEvent.VK_UP,0,-1},{KeyEvent.VK_DOWN,0,1}};
        for (int[] arrow:arrows) for (int step:new int[]{1,10}) {
            String name="nudge"+arrow[0]+"x"+step;
            previewLabel.getInputMap(JComponent.WHEN_FOCUSED).put(KeyStroke.getKeyStroke(arrow[0],step==1?0:InputEvent.SHIFT_DOWN_MASK),name);
            previewLabel.getActionMap().put(name,new AbstractAction() {
                @Override public void actionPerformed(ActionEvent e) { nudge(arrow[1]*step,arrow[2]*step); }
            });
        }
    }
    /** The copy of the card the preview shows now (rendered at the playhead), or null. */
    private MovieScene previewScene() {
        Show.Def def=currentDef();
        return def==null?null:scenes.get(cardAt(def,cursor));
    }
    /** The card point under a point of the preview label (the image is centred at the top, inside the border). */
    private java.awt.geom.Point2D.Double previewPoint(MovieScene scene,Point p) {
        Icon icon=previewLabel.getIcon();
        if (icon==null) return null;
        Insets in=previewLabel.getInsets();
        int left=in.left+(previewLabel.getWidth()-in.left-in.right-icon.getIconWidth())/2;
        java.awt.geom.Point2D.Double at=scene.cardPoint(p.x-left,p.y-in.top,icon.getIconWidth(),icon.getIconHeight());
        return at;
    }
    /** The motion that sets this part's position (its position or path motion), or -1. */
    private int positionMotion(int motionCard,Timeline.Target target) {
        for (int i=0;i<draft.motions.size();i++) {
            DraftMotion m=draft.motions.get(i);
            if (m.card==motionCard && m.target.equals(target) && (m.property==Timeline.Property.POSITION || m.property==Timeline.Property.PATH)) return i;
        }
        return -1;
    }
    /** The position the timeline gives the part at the playhead: its own centre before the motion's first keyframe. */
    private double[] positionAt(int motionCard,Timeline.Target target,int motion) {
        if (motion>=0) {
            DraftMotion m=draft.motions.get(motion);
            if (!m.keys.isEmpty() && cursor>=m.keys.get(0).ms()) {
                Timeline.Key at=m.track(m.keys).at(cursor*1000L);
                return new double[]{at.x(),at.y()};
            }
        }
        OCard owner=cardOf(motionCard);
        OObject part=owner==null?null:target.find(owner);
        if (part==null) return null;
        return new double[]{part.getLeft()+part.getWidth()/2,part.getTop()+part.getHeight()/2};
    }
    private void posePress(Point point) {
        previewLabel.requestFocusInWindow();
        poseDrag=null;
        if (draft==null || !current()) return;
        if (playing) pausePlayback();
        if (!commitDetails()) return;
        Show.Def def=currentDef();
        MovieScene scene=previewScene();
        if (def==null || scene==null) return;
        java.awt.geom.Point2D.Double at=previewPoint(scene,point);
        MovieScene.Hit hit=at==null?null:scene.partAt(at.x,at.y);
        if (hit==null) return;
        int motionCard=stackMode?cardAt(def,cursor):0;
        int motion=positionMotion(motionCard,hit.target());
        if (motion>=0 && draft.motions.get(motion).property==Timeline.Property.PATH) {
            select(new Selection(new Row(Lane.MOTION,motion),-1));
            status.setText(t("This part moves along a motion path. Change its path progress instead."));
            return;
        }
        double[] base=positionAt(motionCard,hit.target(),motion);
        if (base==null) return;
        PoseDrag drag=new PoseDrag();
        drag.scene=scene;
        drag.card=motionCard;
        drag.target=hit.target();
        drag.pressX=at.x;drag.pressY=at.y;
        drag.baseX=base[0];drag.baseY=base[1];
        poseDrag=drag;
    }
    private void poseDragTo(Point point) {
        PoseDrag drag=poseDrag;
        if (drag==null || draft==null) return;
        java.awt.geom.Point2D.Double at=previewPoint(drag.scene,point);
        if (at==null) return;
        double x=Math.round(drag.baseX+at.x-drag.pressX), y=Math.round(drag.baseY+at.y-drag.pressY);
        if (!drag.moved && x==Math.round(drag.baseX) && y==Math.round(drag.baseY)) return;
        drag.moved=true;
        placeAt(drag.card,drag.target,x,y);
    }
    private void poseRelease() {
        PoseDrag drag=poseDrag;
        poseDrag=null;
        if (drag==null || draft==null) return;
        if (drag.moved) { updateDetails(); return; }
        // A click selects the part's position motion, and its keyframe at the playhead when there is one.
        int motion=positionMotion(drag.card,drag.target);
        if (motion<0) { status.setText(t("Drag a part to put it there at the playhead. The arrow keys move a selected position motion by 1 pixel (Shift: 10).")); return; }
        List<Timeline.Key> keys=draft.motions.get(motion).keys;
        int key=-1;
        for (int i=0;i<keys.size();i++) if (keys.get(i).ms()==cursor) key=i;
        select(new Selection(new Row(Lane.MOTION,motion),key));
    }
    /** The arrow keys move the selected position motion's part at the playhead. */
    private void nudge(int dx,int dy) {
        if (draft==null || selection==null || selection.row.lane!=Lane.MOTION || !current()) return;
        if (playing) pausePlayback();
        DraftMotion m=draft.motions.get(selection.row.index);
        if (m.property!=Timeline.Property.POSITION) return;
        double[] now=positionAt(m.card,m.target,selection.row.index);
        if (now==null) return;
        placeAt(m.card,m.target,Math.round(now[0])+dx,Math.round(now[1])+dy);
        updateDetails();
    }
    /**
     * Puts the part at x,y (its centre) at the playhead: the keyframe there gets this value, or a keyframe is added.
     * A part without a position motion gets one; its first keyframe is then where the part is, at 0 ms (unless the
     * playhead is at 0), so the part moves from there to the new place.
     */
    private void placeAt(int motionCard,Timeline.Target target,double x,double y) {
        int motion=positionMotion(motionCard,target);
        if (motion<0) {
            if (draft.motions.size()>=Show.MAX_MOTIONS) { status.setText(t("The timeline has too many items.")); return; }
            double[] own=positionAt(motionCard,target,-1);
            if (own==null) return;
            DraftMotion m=new DraftMotion(motionCard,target,Timeline.Property.POSITION,null);
            if (cursor>0) m.keys.add(new Timeline.Key(0,own[0],own[1],Timeline.Curve.LINEAR));
            draft.motions.add(m);
            motion=draft.motions.size()-1;
            rebuildRows();
        }
        DraftMotion m=draft.motions.get(motion);
        int ms=cursor, index=0;
        while (index<m.keys.size() && m.keys.get(index).ms()<ms) index++;
        if (index<m.keys.size() && m.keys.get(index).ms()==ms) {
            m.keys.set(index,new Timeline.Key(ms,x,y,m.keys.get(index).curve()));
        } else {
            if (m.keys.size()>=Timeline.MAX_KEYS) { status.setText(t("The timeline has too many items.")); return; }
            Timeline.Curve curve=m.keys.isEmpty()?Timeline.Curve.LINEAR:m.track(m.keys).at(ms*1000L).curve();
            m.keys.add(index,new Timeline.Key(ms,x,y,curve));
        }
        selection=new Selection(new Row(Lane.MOTION,motion),index);
        picked.clear();
        picked.add(selection);
        status.setText(" ");
        lanes.revalidate();
        lanes.repaint();
        renderPreview();
    }

    /**
     * Applies the timeline and runs it for real in the card window: the Browse tool, scripts and card switches as when
     * the stack is used. A timeline started by a click waits for that click; the others start now. Stop ends it.
     */
    private void tryInCard() {
        if (draft==null || away || !commitDetails()) return;
        checkpoint();
        if (dirty) { apply(); if (dirty) return; }
        stopPlayback();
        String name=draft.name;
        boolean ofStack=stackMode;
        Show.Start start=draft.start;
        Timeline.Target source=draft.source;
        TBButtonListener.ChangeTool("Browse",null);
        if (PCARD.pc!=null) PCARD.pc.toFront();
        tried=true;
        if (start==Show.Start.CLICK) {
            status.setText(t("Click {0} in the card window to start it.",source==null?"":partName(0,source)));
            return;
        }
        status.setText(t("Running in the card window: scripts and card switches work as usual."));
        TTalk.runOnScriptThread(()->{
            OStack st=HZ.stack();
            if (st!=stack || st.curCard==null) return;
            try {
                st.animations.show(st.curCard,name,ofStack,"play",0,false);
                UiHost.get().animationChanged(st);
            } catch (xTalkException e) { SwingUtilities.invokeLater(()->status.setText(t(e.getMessage()))); }
        });
    }
    private void openCardAnimations() { TimelineDialog.open(this,card); }
    private void stopAll() { stopPlayback(); stopTried(); status.setText(" "); }
    /** Stop also ends a run started with Try in the Card Window. */
    private void stopTried() {
        if (!tried || draft==null) return;
        tried=false;
        String name=original==null?draft.name:original.name();
        boolean ofStack=stackMode;
        TTalk.runOnScriptThread(()->{
            OStack st=HZ.stack();
            if (st!=stack || st.curCard==null) return;
            try {
                st.animations.show(st.curCard,name,ofStack,"stop",0,false);
                UiHost.get().animationChanged(st);
            } catch (xTalkException ignored) {}
        });
    }

    private void togglePlay() {
        if (playing) pausePlayback();
        else startPlayback(false);
    }
    /** Plays the draft here with its sound (or without), from the playhead; no script runs. */
    private void startPlayback(boolean withoutSound) {
        Show.Def def;
        try { def=draft==null?null:toDef(draft); }
        catch (IllegalArgumentException e) { error(t(e.getMessage())); return; }
        if (def==null) return;
        closeAudio();
        if (hasRange()) { if (cursor<rangeStart() || cursor>=rangeEnd()) cursor=rangeStart(); }
        else if (cursor>=def.duration()) cursor=0;
        playSilent=withoutSound;
        playFromUs=cursor*1000L;
        playAnchorNs=System.nanoTime();
        playing=true;
        silent.setVisible(false);
        status.setText(" ");
        if (!withoutSound && def.hasSound()) {
            try {
                if (!def.equals(mixedDef)) { mixed=ShowMix.mix(stack,def); mixedDef=def; }
                TimelineAudio.Wave wave=mixed;
                if (wave!=null && playFromUs<wave.durationUs()) {
                    audio=UiHost.get().openTimelineWave(stack,wave);
                    audio.play(playFromUs);
                }
            } catch (IOException | RuntimeException e) {
                closeAudio();
                playing=false;
                status.setText(t(e.getMessage()==null?"Timeline audio output is unavailable.":e.getMessage()));
                silent.setVisible(true);
            }
        }
        play.setText(t(playing?"❚❚ Pause":"▶ Play"));
    }
    private void pausePlayback() {
        if (!playing) return;
        cursor=(int)(playTime()/1000);
        playing=false;
        closeAudio();
        play.setText(t("▶ Play"));
        lanes.repaint();
        renderPreview();
    }
    private void stopPlayback() {
        playing=false;
        closeAudio();
        play.setText(t("▶ Play"));
        cursor=0;
        lanes.repaint();
        renderPreview();
    }
    private void closeAudio() { if (audio!=null) { audio.close(); audio=null; } }
    private long playTime() {
        if (audio!=null) {
            String state=audio.state();
            if (state.equals("playing")) return audio.timeUs();
            if (state.equals("ended")) {
                long end=audio.timeUs();
                closeAudio();
                playFromUs=end;
                playAnchorNs=System.nanoTime();
                return end;
            }
            if (state.equals("unavailable")) {
                status.setText(t(audio.error().isEmpty()?"Timeline audio output is unavailable.":audio.error()));
                silent.setVisible(true);
                closeAudio();
                playing=false;
                return playFromUs;
            }
            playAnchorNs=System.nanoTime(); // waiting for the output
            return playFromUs;
        }
        return playFromUs+(System.nanoTime()-playAnchorNs)/1000;
    }
    private void pulse() {
        if (HZ.stack()!=stack || stack.cantModify) { dispose(); return; }
        boolean gone=!stackMode && stack.curCard!=card;
        if (gone!=away) {
            away=gone;
            if (gone) {
                pausePlayback();
                settleChanges(false);
                status.setText(t("Go back to the card {0} to edit its timelines.",cardName(card.id)));
            } else {
                status.setText(" ");
                refreshScenes();
            }
            updateControls();
        }
        if (away) return;
        if (!lanes.busy() && poseDrag==null) checkpoint();
        if (!playing) return;
        Show.Def def=currentDef();
        if (def==null) { stopPlayback(); return; }
        long us=playTime();
        boolean range=hasRange();
        long end=(range?rangeEnd():def.duration())*1000L;
        if (us>=end) {
            if (range?repeatRange.isSelected():def.loop()) {
                cursor=range?rangeStart():0;
                startPlayback(playSilent);
                return;
            }
            cursor=(int)(end/1000);
            playing=false;
            closeAudio();
            play.setText(t("▶ Play"));
        } else cursor=(int)(us/1000);
        lanes.scrollToCursor();
        lanes.repaint();
        renderPreview();
    }

    private void exportMovie(boolean gif) {
        Show.Def def;
        try { def=toDef(draft); }
        catch (IllegalArgumentException e) { error(t(e.getMessage())); return; }
        int[] range=hasRange()?new int[]{rangeStart(),rangeEnd()}:null;
        stopPlayback();
        MovieExportDialog.open(this,card,def,gif,range);
    }

    // ------------------------------------------------------------------------------------------------- work range
    int rangeStart() { return Math.max(0,rangeFrom); }
    int rangeEnd() { return rangeTo<0?duration():Math.min(rangeTo,duration()); }
    /** A range is set and some of it lies within the timeline. */
    boolean hasRange() { return draft!=null && (rangeFrom>=0 || rangeTo>=0) && rangeStart()<rangeEnd(); }
    /** The playhead becomes the range's start (or end). A start at or after the end lets the end go back to the timeline's
     *  end; an end at or before the start, the start to the timeline's start. */
    void setRange(boolean start) {
        if (draft==null || away) return;
        int ms=Math.min(cursor,duration());
        if (start) {
            if (ms>=duration()) { Toolkit.getDefaultToolkit().beep(); return; }
            rangeFrom=ms;
            if (rangeTo>=0 && rangeTo<=ms) rangeTo=-1;
        } else {
            if (ms<=0) { Toolkit.getDefaultToolkit().beep(); return; }
            rangeTo=ms;
            if (rangeFrom>=0 && rangeFrom>=ms) rangeFrom=-1;
        }
        rangeChanged();
    }
    void clearRange() {
        rangeFrom=rangeTo=-1;
        rangeChanged();
    }
    private void setRange(int from,int to) {
        rangeFrom=Math.max(0,Math.min(from,to));
        rangeTo=Math.max(from,to);
        rangeChanged();
    }
    private void rangeChanged() {
        // the label stays the same width (the row does not move); the range is on the ruler and in the tooltip
        rangeButton.setToolTipText(hasRange()?t("Range: {0} – {1} ms",rangeStart(),rangeEnd()):t("Shift-drag on the ruler to choose the range."));
        lanes.repaint();
    }

    @Override public void dispose() {
        GIde.unhost(this);
        timer.stop();
        closeAudio();
        for (MovieScene scene:scenes.values()) scene.close();
        scenes.clear();
        super.dispose();
        if (openEditor==this) openEditor=null;
    }

    // ------------------------------------------------------------------------------------------------- lanes

    private record Peaks(int duration,float[] min,float[] max) {
        static final int BUCKETS=1024;
        static Peaks of(HzSound sound) {
            float[] min=new float[BUCKETS], max=new float[BUCKETS];
            int frames=Math.max(1,sound.frames());
            for (int frame=0;frame<sound.frames();frame++) {
                int bucket=(int)((long)frame*BUCKETS/frames);
                float v=Math.max(Math.abs(sound.left[frame]),Math.abs(sound.right[frame]))/32768f;
                if (v>max[bucket]) max[bucket]=v;
                if (-v<min[bucket]) min[bucket]=-v;
            }
            return new Peaks(ShowMix.durationMs(sound),min,max);
        }
    }
    private Peaks peaksOf(Show.Sound sound) {
        String key=sound.type()+sound.resource();
        if (!peaks.containsKey(key)) {
            peaks.put(key,null);
            new SwingWorker<Peaks,Void>() {
                @Override protected Peaks doInBackground() throws IOException { return Peaks.of(ShowMix.decode(stack,sound)); }
                @Override protected void done() {
                    try { peaks.put(key,get()); } catch (Exception ignored) {}
                    lanes.repaint();
                }
            }.execute();
        }
        return peaks.get(key);
    }

    private final class Lanes extends JComponent implements Scrollable {
        private static final int SNAP_PX=6, FOLD_W=20;
        // a drag of picked items: the draft before it, the items as they were, the item held and how far it has gone
        private DraftState dragBase;
        private List<Selection> dragItems;
        private Selection anchor;
        private int anchorMs, dragOffsetMs, appliedDelta, cursorAtPress;
        private int[] snapPoints=new int[0];
        private int snapMs=-1;
        // a box over empty lane space
        private Point boxStart;
        private Rectangle box;
        private Row boxRow;
        private List<Selection> boxBase=List.of();
        private boolean scrubbing, moved;
        /** Shift-drag on the ruler: the time the range drag started (-1 = none). */
        private int rangeAnchor=-1;

        Lanes() {
            setOpaque(true);
            setBackground(UIManager.getColor("TextArea.background")==null?Color.WHITE:UIManager.getColor("TextArea.background"));
            setFocusable(true);
            MouseAdapter mouse=new MouseAdapter() {
                @Override public void mousePressed(MouseEvent e) { press(e); }
                @Override public void mouseDragged(MouseEvent e) { drag(e); }
                @Override public void mouseReleased(MouseEvent e) { release(e); }
                @Override public void mouseWheelMoved(MouseWheelEvent e) {
                    if (!(e.isControlDown() || e.isMetaDown())) { getParent().dispatchEvent(SwingUtilities.convertMouseEvent(Lanes.this,e,getParent())); return; }
                    pixelsPerMs=Math.max(0.005,Math.min(2,pixelsPerMs*(e.getWheelRotation()<0?1.25:0.8)));
                    revalidate();repaint();
                }
            };
            addMouseListener(mouse);
            addMouseMotionListener(mouse);
            addMouseWheelListener(mouse);
        }
        /** A drag, box or scrub is under way (the timer records the draft only after it). */
        boolean busy() { return dragItems!=null || boxStart!=null || scrubbing || rangeAnchor>=0; }
        int x(long ms) { return LABEL_W+(int)Math.round(ms*pixelsPerMs); }
        int ms(int x) { return (int)Math.max(0,Math.min(Timeline.MAX_MS,Math.round((x-LABEL_W)/pixelsPerMs))); }
        int span() { return Math.max(4000,duration()+1000); }
        @Override public Dimension getPreferredSize() {
            JViewport view=(JViewport)SwingUtilities.getAncestorOfClass(JViewport.class,this);
            int visible=view==null?640:view.getWidth();
            if (view!=null && visible>LABEL_W+40 && !fitted) {
                pixelsPerMs=Math.max(0.005,(visible-LABEL_W-20)/(double)span());
                fitted=true;
            }
            return new Dimension(Math.max(visible,x(span())+20),rulerH()+Math.max(1,rows.size())*ROW_H+8);
        }
        private boolean fitted;
        void scrollToCursor() {
            int px=x(cursor);
            Rectangle visible=getVisibleRect();
            if (px<visible.x+LABEL_W || px>visible.x+visible.width-20) scrollRectToVisible(new Rectangle(Math.max(0,px-LABEL_W-40),0,visible.width,1));
        }
        private Row rowAt(int y) {
            int index=(y-rulerH())/ROW_H;
            return y<rulerH()||index<0||index>=rows.size()?null:rows.get(index);
        }

        // ---------------------------------------------------------------- items in a row
        /** The distinct times of a part's keyframes (its row's ◆). */
        private List<Integer> partTimes(PartGroup g) {
            java.util.TreeSet<Integer> times=new java.util.TreeSet<>();
            for (int m:g.motions()) for (Timeline.Key k:draft.motions.get(m).keys) times.add(k.ms());
            return new ArrayList<>(times);
        }
        /** A part's keyframes at this time, in all its motions. */
        private List<Selection> partKeys(PartGroup g,int ms) {
            List<Selection> list=new ArrayList<>();
            for (int m:g.motions()) {
                List<Timeline.Key> keys=draft.motions.get(m).keys;
                for (int k=0;k<keys.size();k++) if (keys.get(k).ms()==ms) list.add(new Selection(new Row(Lane.MOTION,m),k));
            }
            return list;
        }
        /** The items under x in the row: a sound clip, a key, a switch, a marker, or a part's keys at one time. */
        private List<Selection> hit(Row row,int x) {
            switch (row.lane) {
                case BGM, SOUND -> {
                    Show.Sound s=row.lane==Lane.BGM?draft.bgm:draft.sounds.get(row.index);
                    if (x>=x(s.at())-2 && x<=x(s.endMs())+2) return List.of(new Selection(row,-1));
                }
                case PART -> {
                    PartGroup g=groups.get(row.index);
                    List<Integer> times=partTimes(g);
                    for (int i=times.size()-1;i>=0;i--) if (Math.abs(x-x(times.get(i)))<=6) return partKeys(g,times.get(i));
                }
                case MOTION -> {
                    List<Timeline.Key> keys=draft.motions.get(row.index).keys;
                    for (int i=keys.size()-1;i>=0;i--) if (Math.abs(x-x(keys.get(i).ms()))<=6) return List.of(new Selection(row,i));
                }
                case CUT -> { for (int i=draft.cuts.size()-1;i>=0;i--) if (Math.abs(x-x(draft.cuts.get(i).ms()))<=6) return List.of(new Selection(row,i)); }
                case MARKER -> { for (int i=draft.markers.size()-1;i>=0;i--) if (Math.abs(x-x(draft.markers.get(i).ms()))<=6) return List.of(new Selection(row,i)); }
            }
            return List.of();
        }
        /** The items of the visible rows inside the box. */
        private List<Selection> inside(Rectangle r) {
            List<Selection> list=new ArrayList<>();
            int from=ms(r.x), to=ms(r.x+r.width);
            for (int i=0;i<rows.size();i++) {
                int top=rulerH()+i*ROW_H;
                if (top+ROW_H<=r.y || top>=r.y+r.height) continue;
                Row row=rows.get(i);
                switch (row.lane) {
                    case BGM, SOUND -> {
                        Show.Sound s=row.lane==Lane.BGM?draft.bgm:draft.sounds.get(row.index);
                        if (s.at()<=to && s.endMs()>=from) list.add(new Selection(row,-1));
                    }
                    case PART -> {
                        PartGroup g=groups.get(row.index);
                        for (int ms:partTimes(g)) if (ms>=from && ms<=to) for (Selection k:partKeys(g,ms)) if (!list.contains(k)) list.add(k);
                    }
                    case MOTION -> {
                        List<Timeline.Key> keys=draft.motions.get(row.index).keys;
                        for (int k=0;k<keys.size();k++) if (keys.get(k).ms()>=from && keys.get(k).ms()<=to) {
                            Selection item=new Selection(row,k);
                            if (!list.contains(item)) list.add(item);
                        }
                    }
                    case CUT -> { for (int k=0;k<draft.cuts.size();k++) if (draft.cuts.get(k).ms()>=from && draft.cuts.get(k).ms()<=to) list.add(new Selection(row,k)); }
                    case MARKER -> { for (int k=0;k<draft.markers.size();k++) if (draft.markers.get(k).ms()>=from && draft.markers.get(k).ms()<=to) list.add(new Selection(row,k)); }
                }
            }
            return list;
        }
        private int timeOf(Selection s) {
            if (s.row.lane==Lane.BGM) return draft.bgm.at();
            if (s.row.lane==Lane.SOUND) return draft.sounds.get(s.row.index).at();
            return Math.max(0,itemTime(s));
        }

        // ---------------------------------------------------------------- mouse
        private void press(MouseEvent e) {
            boolean settled=draft==null || away || !isEnabled() || commitDetails(); // (before the focus and the selection go)
            requestFocusInWindow();
            if (!settled || draft==null || away || !isEnabled()) return;
            moved=false;
            if (e.getY()<rulerH() && e.isShiftDown()) { rangeAnchor=ms(e.getX()); return; }
            if (e.getY()<rulerH()) { scrubbing=true; scrub(e.getX()); return; }
            Row row=rowAt(e.getY());
            boolean extend=e.isShiftDown() || (e.getModifiersEx()&Toolkit.getDefaultToolkit().getMenuShortcutKeyMaskEx())!=0;
            if (row!=null && e.getX()<LABEL_W) {
                if (row.lane==Lane.PART && e.getX()<FOLD_W) { toggleFold(row.index); return; }
                select(new Selection(row,-1));
                return;
            }
            List<Selection> items=row==null?List.of():hit(row,e.getX());
            if (items.isEmpty()) {
                // empty space: the playhead goes here; a drag draws a box that picks what it covers
                boxStart=e.getPoint();
                boxRow=row;
                boxBase=extend?new ArrayList<>(picked):List.of();
                cursor=Math.min(ms(e.getX()),Math.max(duration(),span()));
                if (playing) pausePlayback();
                repaint();
                renderPreview();
                return;
            }
            if (extend) {
                // Shift (or ⌘) adds the items or takes them out again
                if (picked.containsAll(items)) items.forEach(picked::remove);
                else picked.addAll(items);
                selection=picked.isEmpty()?null:items.get(0);
                if (selection!=null && !picked.contains(selection)) selection=picked.iterator().next();
                updateDetails();
                repaint();
                return;
            }
            if (!picked.containsAll(items)) { picked.clear(); picked.addAll(items); }
            List<Selection> held=new ArrayList<>(picked);
            selection=items.get(0);
            updateDetails();
            dragBase=DraftState.of(draft);
            dragItems=held;
            anchor=items.get(0);
            anchorMs=timeOf(anchor);
            dragOffsetMs=ms(e.getX())-anchorMs;
            appliedDelta=0;
            cursorAtPress=cursor;
            if (held.size()==1) { cursor=anchorMs; renderPreview(); }
            snapPoints=snapPoints(held);
            repaint();
        }
        /** Times a dragged item snaps to: the playhead, markers, switches, sound starts and ends, keys not being dragged. */
        private int[] snapPoints(List<Selection> held) {
            java.util.TreeSet<Integer> points=new java.util.TreeSet<>();
            points.add(cursorAtPress);
            points.add(0);
            for (int i=0;i<draft.markers.size();i++) if (!held.contains(new Selection(new Row(Lane.MARKER,0),i))) points.add(draft.markers.get(i).ms());
            for (int i=0;i<draft.cuts.size();i++) if (!held.contains(new Selection(new Row(Lane.CUT,0),i))) points.add(draft.cuts.get(i).ms());
            if (draft.bgm!=null && !held.contains(new Selection(new Row(Lane.BGM,0),-1))) { points.add(draft.bgm.at()); points.add((int)Math.min(Timeline.MAX_MS,draft.bgm.endMs())); }
            for (int i=0;i<draft.sounds.size();i++) if (!held.contains(new Selection(new Row(Lane.SOUND,i),-1))) {
                points.add(draft.sounds.get(i).at()); points.add((int)Math.min(Timeline.MAX_MS,draft.sounds.get(i).endMs()));
            }
            for (int m=0;m<draft.motions.size();m++) for (int k=0;k<draft.motions.get(m).keys.size();k++)
                if (!held.contains(new Selection(new Row(Lane.MOTION,m),k))) points.add(draft.motions.get(m).keys.get(k).ms());
            // the beats (halves and quarters when they are far enough apart to pick), as the ruler shows them
            Show.Def tempo=tempoDef();
            if (tempo!=null) for (double[] beat:tempo.beats(0,Math.min(Timeline.MAX_MS,span()),beatSteps())) points.add((int)Math.round(beat[0]));
            return points.stream().mapToInt(Integer::intValue).toArray();
        }
        private void drag(MouseEvent e) {
            if (scrubbing) { scrub(e.getX()); return; }
            if (rangeAnchor>=0) {
                int ms=Math.min(ms(e.getX()),Math.max(duration(),span()));
                if (ms!=rangeAnchor) setRange(rangeAnchor,ms);
                return;
            }
            if (boxStart!=null) {
                if (box==null && boxStart.distance(e.getPoint())<4) return;
                box=new Rectangle(Math.min(boxStart.x,e.getX()),Math.min(boxStart.y,e.getY()),Math.abs(e.getX()-boxStart.x),Math.abs(e.getY()-boxStart.y));
                picked.clear();
                picked.addAll(boxBase);
                picked.addAll(inside(box));
                repaint();
                return;
            }
            if (dragItems==null || draft==null) return;
            int at=Math.max(0,ms(e.getX())-dragOffsetMs);
            snapMs=-1;
            if ((e.getModifiersEx()&InputEvent.SHIFT_DOWN_MASK)==0) {
                // to 10 ms, or onto a time nearby; Shift for 1 ms
                int best=-1;
                for (int p:snapPoints) if (Math.abs(x(p)-x(at))<=SNAP_PX && (best<0 || Math.abs(p-at)<Math.abs(best-at))) best=p;
                if (best>=0) { at=best; snapMs=best; }
                else at=(at+5)/10*10;
            }
            int delta=at-anchorMs, earliest=Integer.MAX_VALUE, latest=0;
            for (Selection it:dragItems) {
                int ms=timeOf(it,dragBase);
                earliest=Math.min(earliest,ms);
                latest=Math.max(latest,ms);
            }
            delta=Math.max(-earliest,Math.min(Timeline.MAX_MS-latest,delta));
            if (delta==appliedDelta && moved) return;
            moved=true;
            if (shift(delta)) appliedDelta=delta;
            else shift(appliedDelta); // a key cannot land on another key of its motion
            if (dragItems.size()==1) cursor=timeOf(selection);
            repaint();
            renderPreview();
        }
        private int timeOf(Selection s,DraftState state) {
            return switch (s.row.lane) {
                case BGM -> state.bgm().at();
                case SOUND -> state.sounds().get(s.row.index).at();
                case MOTION -> state.motions().get(s.row.index).keys().get(s.item).ms();
                case CUT -> state.cuts().get(s.item).ms();
                case MARKER -> state.markers().get(s.item).ms();
                case PART -> 0;
            };
        }
        /**
         * The dragged items this far from where they were (the draft before the drag, shifted). False when a key would
         * land on another key of its motion. The picked items and the selection follow the items to their new places.
         */
        private boolean shift(int delta) {
            dragBase.into(draft);
            for (Selection it:dragItems) {
                Row row=it.row;
                switch (row.lane) {
                    case BGM -> draft.bgm=draft.bgm.at(draft.bgm.at()+delta);
                    case SOUND -> draft.sounds.set(row.index,draft.sounds.get(row.index).at(draft.sounds.get(row.index).at()+delta));
                    case MOTION -> {
                        Timeline.Key k=draft.motions.get(row.index).keys.get(it.item);
                        draft.motions.get(row.index).keys.set(it.item,new Timeline.Key(k.ms()+delta,k.x(),k.y(),k.z(),k.curve()));
                    }
                    case CUT -> draft.cuts.set(it.item,draft.cuts.get(it.item).at(draft.cuts.get(it.item).ms()+delta));
                    case MARKER -> { Timeline.Marker mk=draft.markers.get(it.item); draft.markers.set(it.item,new Timeline.Marker(mk.ms()+delta,mk.name())); }
                    case PART -> {}
                }
            }
            // keys and switches back in time order; the items found again by their new times
            List<Selection> now=new ArrayList<>();
            List<Show.Cut> movedCuts=new ArrayList<>();
            for (Selection it:dragItems) if (it.row.lane==Lane.CUT) movedCuts.add(draft.cuts.get(it.item));
            for (DraftMotion m:draft.motions) {
                m.keys.sort(java.util.Comparator.comparingInt(Timeline.Key::ms));
                for (int k=1;k<m.keys.size();k++) if (m.keys.get(k).ms()==m.keys.get(k-1).ms()) { dragBase.into(draft); return false; }
            }
            sortCuts();
            List<Show.Cut> left=new ArrayList<>(draft.cuts);
            int cutIndex=0;
            for (Selection it:dragItems) {
                Selection item=switch (it.row.lane) {
                    case MOTION -> {
                        int ms=dragBase.motions().get(it.row.index).keys().get(it.item).ms()+delta;
                        List<Timeline.Key> keys=draft.motions.get(it.row.index).keys;
                        int k=0;
                        while (keys.get(k).ms()!=ms) k++;
                        yield new Selection(it.row,k);
                    }
                    case CUT -> {
                        Show.Cut cut=movedCuts.get(cutIndex++);
                        int index=-1;
                        for (int i=0;i<left.size();i++) if (left.get(i)==cut) { index=i; break; }
                        yield new Selection(it.row,index);
                    }
                    default -> it;
                };
                if (it.equals(anchor)) selection=item;
                now.add(item);
            }
            picked.clear();
            picked.addAll(now);
            return true;
        }
        private void release(MouseEvent e) {
            if (rangeAnchor>=0) { rangeAnchor=-1; return; }
            if (dragItems!=null) {
                if (moved) {
                    if (dragItems.size()>1) cursor=cursorAtPress;
                    lanes.revalidate();
                }
                updateDetails();
                renderPreview();
                dragItems=null;
                dragBase=null;
                anchor=null;
                snapMs=-1;
            } else if (boxStart!=null) {
                if (box==null) {
                    // a click on empty space: the row is selected (nothing picked); the playhead moved at the press
                    picked.clear();
                    picked.addAll(boxBase);
                    if (boxBase.isEmpty()) select(boxRow==null?null:new Selection(boxRow,-1));
                } else {
                    selection=picked.isEmpty()?null:picked.iterator().next();
                    updateDetails();
                }
                boxStart=null;
                box=null;
                boxRow=null;
            }
            scrubbing=false;
            revalidate();
            repaint();
        }
        private void scrub(int x) {
            if (playing) pausePlayback();
            cursor=Math.min(ms(x),Math.max(duration(),span()));
            repaint();
            renderPreview();
        }

        // ---------------------------------------------------------------- painting
        private boolean isPicked(Row row,int item) { return picked.contains(new Selection(row,item)) || picked.isEmpty() && selection!=null && selection.equals(new Selection(row,item)); }
        @Override protected void paintComponent(Graphics graphics) {
            Graphics2D g=(Graphics2D)graphics.create();
            try {
                g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
                g.setColor(getBackground());
                g.fillRect(0,0,getWidth(),getHeight());
                Color text=UIManager.getColor("Label.foreground"), line=UIManager.getColor("Separator.foreground");
                if (line==null) line=Color.GRAY;
                if (draft==null) {
                    g.setColor(IdeTheme.adapt(this, UIManager.getColor("Label.disabledForeground")));
                    String message=t("Choose New… in the list to make a timeline.");
                    g.drawString(message,Math.max(8,(getVisibleRect().width-g.getFontMetrics().stringWidth(message))/2),rulerH()+20);
                    return;
                }
                int end=duration(), right=Math.max(getWidth(),x(span()));
                // ruler: seconds with a label, tenths as short ticks
                g.setColor(IdeTheme.adapt(this, line));
                g.drawLine(LABEL_W,SECONDS_H-1,right,SECONDS_H-1);
                int step=pixelsPerMs*1000<40?5000:pixelsPerMs*1000<90?2000:1000;
                for (int ms=0;x(ms)<=right;ms+=step/ (step==1000&&pixelsPerMs*100>=8?10:1)) {
                    boolean major=ms%step==0;
                    g.setColor(IdeTheme.adapt(this, line));
                    g.drawLine(x(ms),major?SECONDS_H-9:SECONDS_H-4,x(ms),SECONDS_H-1);
                    if (major) {
                        g.setColor(IdeTheme.adapt(this, text));
                        g.drawString(t("{0} s",ms/1000),x(ms)+2,SECONDS_H-11);
                    }
                }
                if (!draft.tempo.isEmpty()) paintBeats(g,right,text,line);
                // the end of the timeline
                g.setColor(IdeTheme.adapt(this, new Color(150,150,150,60)));
                g.fillRect(x(end),rulerH(),Math.max(0,right-x(end)),getHeight()-rulerH());
                // only the rows in the area being painted (a timeline can have thousands)
                Rectangle area=g.getClipBounds();
                int firstRow=area==null?0:Math.max(0,(area.y-rulerH())/ROW_H);
                int lastRow=area==null?rows.size()-1:Math.min(rows.size()-1,(area.y+area.height-rulerH())/ROW_H);
                for (int i=firstRow;i<=lastRow;i++) {
                    Row row=rows.get(i);
                    int top=rulerH()+i*ROW_H, mid=top+ROW_H/2;
                    boolean rowSelected=selection!=null && selection.row.equals(row) && picked.size()<=1;
                    if (rowSelected) {
                        g.setColor(IdeTheme.adapt(this, selectionColor(40)));
                        g.fillRect(0,top,right,ROW_H);
                    } else if (row.lane==Lane.PART) {
                        g.setColor(IdeTheme.adapt(this, new Color(128,128,128,22)));
                        g.fillRect(0,top,right,ROW_H);
                    }
                    g.setColor(IdeTheme.adapt(this, line));
                    g.drawLine(0,top+ROW_H-1,right,top+ROW_H-1);
                    g.setColor(IdeTheme.adapt(this, text));
                    String label=rowLabel(row);
                    Shape clip=g.getClip();
                    g.clipRect(0,top,LABEL_W-6,ROW_H);
                    g.drawString(label,6,mid+5);
                    g.setClip(clip);
                    paintRow(g,row,top,mid,rowSelected);
                }
                g.setColor(IdeTheme.adapt(this, line));
                g.drawLine(LABEL_W-1,0,LABEL_W-1,getHeight());
                if (snapMs>=0) {
                    // the time a dragged item snapped to
                    g.setColor(IdeTheme.adapt(this, new Color(40,120,220)));
                    g.setStroke(new BasicStroke(1,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,1,new float[]{3,3},0));
                    g.drawLine(x(snapMs),rulerH(),x(snapMs),getHeight());
                    g.setStroke(new BasicStroke());
                }
                if (hasRange()) {
                    // the work range: a band on the ruler with its ends, the lanes tinted under it
                    int from=x(rangeStart()), to=x(rangeEnd());
                    Color tint=new Color(40,150,90);
                    g.setColor(IdeTheme.adapt(this, new Color(tint.getRed(),tint.getGreen(),tint.getBlue(),26)));
                    g.fillRect(from,rulerH(),to-from,getHeight()-rulerH());
                    g.setColor(IdeTheme.adapt(this, new Color(tint.getRed(),tint.getGreen(),tint.getBlue(),110)));
                    g.fillRect(from,rulerH()-7,to-from,6);
                    g.setColor(IdeTheme.adapt(this, tint));
                    g.fillRect(from,rulerH()-12,2,12);
                    g.fillRect(to-2,rulerH()-12,2,12);
                }
                if (box!=null) {
                    g.setColor(IdeTheme.adapt(this, selectionColor(40)));
                    g.fill(box);
                    g.setColor(IdeTheme.adapt(this, selectionColor(160)));
                    g.draw(box);
                }
                // playhead
                int px=x(cursor);
                g.setColor(IdeTheme.adapt(this, new Color(214,61,57)));
                g.drawLine(px,rulerH()-2,px,getHeight());
                g.fillPolygon(new int[]{px-5,px+5,px},new int[]{rulerH()-10,rulerH()-10,rulerH()-2},3);
            } finally { g.dispose(); }
        }
        private Color selectionColor(int alpha) {
            Color c=UIManager.getColor("List.selectionBackground");
            if (c==null) c=new Color(60,120,220);
            return new Color(c.getRed(),c.getGreen(),c.getBlue(),alpha);
        }
        /** Bars (numbered) and beats under the seconds, from the tempo; a faint line down the lanes at each bar. */
        private void paintBeats(Graphics2D g,int right,Color text,Color line) {
            Show.Def tempo=tempoDef();
            if (tempo==null) return;
            int base=rulerH();
            Rectangle area=g.getClipBounds();
            int fromX=area==null?LABEL_W:Math.max(LABEL_W,area.x), toX=area==null?right:Math.min(right,area.x+area.width);
            double barPx=pixelsPerMs*tempo.tempo().get(0).beatMs()*tempo.tempo().get(0).beats();
            int every=barPx>=28?1:barPx>=14?2:barPx>=7?4:barPx>=3?8:16;
            int steps=beatSteps();
            boolean beats=barPx/tempo.tempo().get(0).beats()>=4;
            g.setColor(IdeTheme.adapt(this, text));
            g.drawString(t("Bar"),6,base-4);
            g.setColor(IdeTheme.adapt(this, line));
            g.drawLine(LABEL_W,base-1,right,base-1);
            for (double[] b:tempo.beats(Math.max(0,ms(fromX)-1),ms(toX)+1,steps)) {
                int x=x(Math.round(b[0]));
                boolean onBeat=b[3]==0, bar=onBeat && b[2]==1;
                int barNumber=(int)b[1];
                if (bar && Math.floorMod(barNumber-1,every)==0) {
                    g.setColor(IdeTheme.adapt(this, line));
                    g.drawLine(x,base-BEATS_H+1,x,base-1);
                    g.setColor(IdeTheme.adapt(this, new Color(128,128,128,40)));
                    g.drawLine(x,base,x,getHeight());
                    g.setColor(IdeTheme.adapt(this, text));
                    g.drawString(Integer.toString(barNumber),x+2,base-4);
                } else if (beats && !bar) {
                    g.setColor(IdeTheme.adapt(this, line));
                    g.drawLine(x,onBeat?base-6:base-3,x,base-1);
                }
            }
        }
        private void paintRow(Graphics2D g,Row row,int top,int mid,boolean rowSelected) {
            switch (row.lane) {
                case BGM, SOUND -> {
                    Show.Sound s=row.lane==Lane.BGM?draft.bgm:draft.sounds.get(row.index);
                    int x0=x(s.at()), x1=Math.max(x0+3,x(s.endMs()));
                    boolean selected=rowSelected || picked.contains(new Selection(row,-1));
                    g.setColor(IdeTheme.adapt(this, row.lane==Lane.BGM?new Color(65,124,170,selected?110:70):new Color(84,160,96,selected?110:70)));
                    g.fillRoundRect(x0,top+3,x1-x0,ROW_H-7,6,6);
                    g.setColor(IdeTheme.adapt(this, row.lane==Lane.BGM?new Color(45,94,140):new Color(52,120,64)));
                    if (selected) g.setStroke(new BasicStroke(2));
                    g.drawRoundRect(x0,top+3,x1-x0,ROW_H-7,6,6);
                    g.setStroke(new BasicStroke());
                    Peaks p=peaksOf(s);
                    if (p!=null) {
                        int half=(ROW_H-10)/2;
                        for (int x=x0+1;x<x1-1;x++) {
                            double ms=(x-x0)/pixelsPerMs;
                            if (ms>=p.duration) break;
                            int n=(int)Math.min(Peaks.BUCKETS-1,ms*Peaks.BUCKETS/p.duration);
                            g.drawLine(x,mid-Math.round(p.max[n]*half),x,mid-Math.round(p.min[n]*half));
                        }
                    }
                    if (s.fadeIn()>0 || s.fadeOut()>0 || s.volume()<100) {
                        // the level over the clip: up over the fade-in, down over the fade-out, as high as the volume
                        int high=top+4+(int)Math.round((ROW_H-9)*(1-s.volume()/100.0)), low=top+ROW_H-5;
                        g.setColor(IdeTheme.adapt(this, new Color(230,150,30)));
                        g.setStroke(new BasicStroke(1.5f));
                        int in=x(s.at()+s.fadeIn()), out=x(s.endMs()-s.fadeOut());
                        g.drawPolyline(new int[]{x0,in,Math.max(in,out),x1},new int[]{s.fadeIn()>0?low:high,high,high,s.fadeOut()>0?low:high},4);
                        g.setStroke(new BasicStroke());
                    }
                    g.setColor(IdeTheme.adapt(this, UIManager.getColor("Label.foreground")));
                    Shape clip=g.getClip();
                    g.clipRect(x0,top,x1-x0,ROW_H);
                    g.drawString(soundName(s)+(s.pan()==0?"":s.pan()<0?"  L"+(-s.pan()):"  R"+s.pan()),x0+5,top+14);
                    g.setClip(clip);
                }
                case PART -> {
                    PartGroup group=groups.get(row.index);
                    List<Integer> times=partTimes(group);
                    g.setColor(IdeTheme.adapt(this, new Color(150,150,150)));
                    if (times.size()>1) g.drawLine(x(times.get(0)),mid,x(times.get(times.size()-1)),mid);
                    for (int ms:times) {
                        List<Selection> keys=partKeys(group,ms);
                        boolean all=!keys.isEmpty() && keys.stream().allMatch(k->picked.contains(k));
                        diamond(g,x(ms),mid,all,new Color(160,110,60));
                    }
                }
                case MOTION -> {
                    List<Timeline.Key> keys=draft.motions.get(row.index).keys;
                    g.setColor(IdeTheme.adapt(this, new Color(120,120,120)));
                    if (keys.size()>1) g.drawLine(x(keys.get(0).ms()),mid,x(keys.get(keys.size()-1).ms()),mid);
                    for (int i=0;i<keys.size();i++) diamond(g,x(keys.get(i).ms()),mid,isPicked(row,i),new Color(201,119,24));
                }
                case CUT -> {
                    for (int i=0;i<draft.cuts.size();i++) {
                        Show.Cut cut=draft.cuts.get(i);
                        diamond(g,x(cut.ms()),mid,isPicked(row,i),new Color(128,86,190));
                        g.setColor(IdeTheme.adapt(this, UIManager.getColor("Label.foreground")));
                        g.drawString(cardName(cut.card())+(cut.effect().isEmpty()?"":" · "+cut.effect()),x(cut.ms())+9,mid+5);
                    }
                }
                case MARKER -> {
                    for (int i=0;i<draft.markers.size();i++) {
                        Timeline.Marker marker=draft.markers.get(i);
                        diamond(g,x(marker.ms()),mid,isPicked(row,i),new Color(200,80,120));
                        g.setColor(IdeTheme.adapt(this, UIManager.getColor("Label.foreground")));
                        g.drawString(marker.name(),x(marker.ms())+9,mid+5);
                    }
                }
            }
        }
        private void diamond(Graphics2D g,int x,int y,boolean selected,Color color) {
            int r=selected?7:5;
            Polygon p=new Polygon(new int[]{x-r,x,x+r,x},new int[]{y,y-r,y,y+r},4);
            g.setColor(IdeTheme.adapt(this, color));
            g.fillPolygon(p);
            if (selected) { g.setColor(IdeTheme.adapt(this, UIManager.getColor("Label.foreground"))); g.drawPolygon(p); }
        }
        @Override public String getToolTipText(MouseEvent e) { return ms(e.getX())+" ms"; }
        @Override public Dimension getPreferredScrollableViewportSize() { return new Dimension(640,210); }
        @Override public int getScrollableUnitIncrement(Rectangle r,int o,int d) { return o==SwingConstants.VERTICAL?ROW_H:40; }
        @Override public int getScrollableBlockIncrement(Rectangle r,int o,int d) { return o==SwingConstants.VERTICAL?r.height:r.width; }
        @Override public boolean getScrollableTracksViewportWidth() { return false; }
        @Override public boolean getScrollableTracksViewportHeight() { return false; }
    }

    /** A WAV dropped on the lanes: on the BGM row (or with no BGM yet, on the empty space) it is the BGM, else a sound effect. */
    private final class WavDrop extends TransferHandler {
        @Override public boolean canImport(TransferSupport support) {
            return draft!=null && support.isDataFlavorSupported(DataFlavor.javaFileListFlavor);
        }
        @Override public boolean importData(TransferSupport support) {
            if (!canImport(support)) return false;
            try {
                @SuppressWarnings("unchecked")
                List<File> files=(List<File>)support.getTransferable().getTransferData(DataFlavor.javaFileListFlavor);
                Point at=support.getDropLocation().getDropPoint();
                Row row=lanes.rowAt(at.y);
                int ms=at.x<LABEL_W?cursor:lanes.ms(at.x);
                boolean placed=false;
                for (File file:files) {
                    if (!file.getName().toLowerCase(java.util.Locale.ROOT).matches(".*\\.(wav|ogg|oga)$")) continue;
                    boolean bgm=row!=null?row.lane==Lane.BGM:draft.bgm==null;
                    importAndPlace(file,bgm?TO_BGM:TO_EFFECT,ms);
                    placed=true;
                    row=null; // the next files are sound effects
                }
                if (!placed) status.setText(t("Drop a WAV or Ogg Vorbis file."));
                return placed;
            } catch (Exception e) { return false; }
        }
    }

    // ------------------------------------------------------------------------------------------------- helpers

    private void error(String message) { JOptionPane.showMessageDialog(DialogPlace.over(this),message,getTitle(),JOptionPane.ERROR_MESSAGE); }
    private static String t(String text,Object... args) { return International.t(text,args); }
    private static JButton button(String text,String id,Runnable action) {
        JButton button=new JButton(t(text));
        button.setName(id);
        if (action!=null) button.addActionListener(e->action.run());
        return button;
    }
    /** A button with the Edit menu's own text (Undo, Redo). */
    private static JButton menuButton(String text,String id,Runnable action) {
        JButton button=new JButton(International.tc("menu",text));
        button.setName(id);
        button.addActionListener(e->action.run());
        return button;
    }
    private static JPanel row(Component... items) {
        JPanel row=new JPanel(new FlowLayout(FlowLayout.LEFT,5,2));
        for (Component item:items) row.add(item);
        return row;
    }
}
