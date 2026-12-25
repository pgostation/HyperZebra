import java.awt.BorderLayout;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Window;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;
import javax.swing.table.AbstractTableModel;
import javax.swing.table.DefaultTableCellRenderer;

/**
 * Card animation editor: a name, how it starts, its length, loop or once, and the tracks of keyframes. Drafts and scrub
 * previews show on the card window and are separate from both saved definitions and script playback. Sound, card switches
 * and markers go on a timeline (TimelineEditor), so there is no sound setting here.
 * Settings that older versions offered (a start delay, a repeat count, a card WAV, markers, the idle or
 * first-openCard starts) are not shown; an animation that has them keeps them when it is edited here.
 */
final class TimelineDialog extends JDialog implements UnappliedEdits {
    private record Part(Timeline.Target target,String label) {
        @Override public String toString() { return label; }
    }
    private static final class DraftTrack {
        final Part part;
        final Timeline.Property property;
        final List<Timeline.Key> keys = new ArrayList<>();
        Timeline.PathBinding path;
        DraftTrack(Part part, Timeline.Property property) { this.part=part; this.property=property; }
        @Override public String toString() { return part+"  ·  "+label(property); }
    }

    private final OCard card;
    private final OStack stack;
    private final Timeline.Target initialTarget;
    private final List<Part> parts = new ArrayList<>();
    private final JComboBox<String> clips = new JComboBox<>();
    private final JTextField name = new JTextField(17);
    private final JSpinner duration = spinner(1000,1,Timeline.MAX_MS,50);
    private final JCheckBox loop = new JCheckBox(t("Loop"));
    private static final Timeline.Trigger[] STARTS = {Timeline.Trigger.SCRIPT,Timeline.Trigger.OPEN_CARD_EACH,Timeline.Trigger.MOUSE_UP};
    private final JComboBox<Timeline.Trigger> trigger = combo(STARTS);
    private final JLabel scriptHint = new JLabel();
    private final JComboBox<Part> source = new JComboBox<>();
    private final JComboBox<Part> target = new JComboBox<>();
    private final JComboBox<Timeline.Property> property = combo(java.util.Arrays.stream(Timeline.Property.values()).filter(p->!p.colour()&&!p.in3D()&&!p.added()).toArray(Timeline.Property[]::new));
    private final DefaultListModel<DraftTrack> tracks = new DefaultListModel<>();
    private final JList<DraftTrack> trackList = new JList<>(tracks);
    private final KeyTable keys = new KeyTable();
    private final JTable table = new JTable(keys);
    private final JSlider ruler = new JSlider(0,1000,0);
    private final JLabel time = new JLabel("0 ms");
    private final JLabel playbackStatus = new JLabel();
    private final JButton pathSettings;
    private final Timer pulse = new Timer(35,e -> updatePreview());
    private Timeline.Clip original;
    /** What is shown as it was loaded or last applied: anything else is not applied yet. */
    private Shown loaded;
    private boolean asking;
    private boolean loading;
    private boolean preview;
    private static TimelineDialog openDialog;

    static void open(Component owner,OObject part) {
        OStack st = HZ.stack();
        if (st==null || st.curCard==null || st.cantModify || StackProtection.effectiveUserLevel()<4) return;
        if (openDialog!=null) {
            if (!openDialog.settle(true)) { openDialog.toFront(); return; }
            openDialog.dispose();
        }
        openDialog = new TimelineDialog(SwingUtilities.getWindowAncestor(owner),st.curCard,part);
        openDialog.setVisible(true);
    }

    private TimelineDialog(Window owner,OCard card,OObject selected) {
        super(owner,t("Card Animations…"),ModalityType.MODELESS);
        this.card = card;
        stack = card.stack;
        initialTarget = Timeline.Target.supports(selected) ? Timeline.Target.of(selected) : null;
        pathSettings=button("Path settings…","timelinePath",()->editPath(trackList.getSelectedValue()));
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { if (settle(true)) dispose(); }
        });

        for (OCardBase layer : new OCardBase[]{card,card.bg}) {
            if (layer==null) continue;
            for (OObject part : layer.stacking()) addPart(part);
            for (OPanel panel : layer.panelList) addPart(panel);
        }
        for (Part part : parts) { target.addItem(part); source.addItem(part); }
        target.setName("timelineTarget");
        clips.setName("timelineClips");
        clips.setPrototypeDisplayValue("                        ");
        name.setName("timelineName");
        trigger.setName("timelineTrigger");
        source.setName("timelineSource");
        loop.setName("timelineLoop");
        scriptHint.setName("timelineScriptHint");
        table.setName("timelineKeys");
        ruler.setName("timelineRuler");

        JPanel root = new JPanel(new BorderLayout(8,8));
        root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        JPanel settings = new JPanel();
        settings.setLayout(new BoxLayout(settings,BoxLayout.Y_AXIS));
        clips.addActionListener(e->{
            if (loading || clips.getSelectedItem()==null) return;
            Timeline.Clip selectedClip = Timeline.find(card.timelines,(String)clips.getSelectedItem());
            clips.setToolTipText((String)clips.getSelectedItem());
            if (selectedClip==original) return;
            if (settle(true)) load(Timeline.find(card.timelines,selectedClip==null?"":selectedClip.name()));
            else refreshClips(original);
        });
        settings.add(row(new JLabel(t("Animation…")),clips,button("New animation","timelineNew",()->{ if (settle(true)) load(null); }),
            button("Delete","timelineDelete",this::delete)));
        trigger.addActionListener(e->updateStart());
        name.getDocument().addDocumentListener((SimpleDocumentListener)e->updateStart());
        settings.add(row(new JLabel(t("Name:")),name,new JLabel(t("Starts:")),trigger,source));
        duration.addChangeListener(e->{
            ruler.setMajorTickSpacing(Math.max(1,value(duration)/4));
            ruler.setMaximum(value(duration));
        });
        settings.add(row(new JLabel(t("Duration (ms):")),duration,loop));
        scriptHint.setFont(new java.awt.Font(java.awt.Font.MONOSPACED,java.awt.Font.PLAIN,scriptHint.getFont().getSize()));
        settings.add(row(scriptHint));
        root.add(settings,BorderLayout.NORTH);

        JPanel tracksPane = new JPanel(new BorderLayout(4,4));
        trackList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
        trackList.addListSelectionListener(e->{
            if (e.getValueIsAdjusting()) return;
            DraftTrack track=trackList.getSelectedValue();
            pathSettings.setVisible(track!=null && track.property==Timeline.Property.PATH);
            keys.fireTableDataChanged();
            if(ruler.getParent()!=null)ruler.getParent().repaint();
        });
        pathSettings.setVisible(false);
        JScrollPane trackScroll = new JScrollPane(trackList);
        trackScroll.setPreferredSize(new Dimension(240,220));
        tracksPane.add(trackScroll);
        JPanel picker = new JPanel();
        picker.setLayout(new BoxLayout(picker,BoxLayout.Y_AXIS));
        picker.add(target);
        picker.add(property);
        picker.add(row(button("Add track","timelineAddTrack",this::addTrack),button("Remove track","timelineRemoveTrack",this::removeTrack)));
        picker.add(row(pathSettings));
        tracksPane.add(picker,BorderLayout.SOUTH);

        JPanel keysPane = new JPanel(new BorderLayout(4,4));
        table.putClientProperty("terminateEditOnFocusLost",true);
        table.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(combo(java.util.Arrays.stream(Timeline.Curve.values()).filter(c->c!=Timeline.Curve.OVERSHOOT).toArray(Timeline.Curve[]::new))));
        table.getColumnModel().getColumn(3).setCellRenderer(new DefaultTableCellRenderer(){
            @Override protected void setValue(Object value) { super.setValue(label(value)); }
        });
        JScrollPane keyScroll = new JScrollPane(table);
        keyScroll.setPreferredSize(new Dimension(410,220));
        keysPane.add(keyScroll);
        keysPane.add(row(button("Add keyframe","timelineAddKey",this::addKey),button("Remove keyframe","timelineRemoveKey",this::removeKey)),BorderLayout.SOUTH);
        JSplitPane split = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,tracksPane,keysPane);
        split.setResizeWeight(.35);
        root.add(split);
        JPanel bottom = new JPanel();
        bottom.setLayout(new BoxLayout(bottom,BoxLayout.Y_AXIS));
        ruler.setMajorTickSpacing(250);
        ruler.setPaintTicks(true);
        ruler.addChangeListener(e->{
            time.setText(ruler.getValue()+" ms");
            if (!loading && !tracks.isEmpty()) showPreview(false,true);
        });
        bottom.add(ruler);
        bottom.add(new JPanel() {
            @Override protected void paintComponent(Graphics g) {
                super.paintComponent(g);
                DraftTrack track = trackList.getSelectedValue();
                if (track==null) return;
                g.setColor(UIManager.getColor("Label.foreground"));
                for (Timeline.Key key : track.keys) {
                    if (key.ms()>ruler.getMaximum()) continue;
                    int x = 8+(int)((getWidth()-16L)*key.ms()/ruler.getMaximum());
                    g.fillPolygon(new int[]{x-4,x,x+4,x},new int[]{5,1,5,9},4);
                }
            }
            @Override public Dimension getPreferredSize(){return new Dimension(100,11);}
        });
        bottom.add(row(time,button("Play","timelinePreview",()->showPreview(true,false)),
            button("Stop","timelineStopPreview",this::stopPreview),playbackStatus));
        bottom.add(row(button("Apply","timelineApply",this::apply),button("Close","timelineClose",()->{ if (settle(true)) dispose(); })));
        root.add(bottom,BorderLayout.SOUTH);
        setContentPane(root);

        Timeline.Clip first = null;
        for (Timeline.Clip clip : card.timelines)
            if (initialTarget==null || clip.targets(initialTarget)) { first=clip; break; }
        load(first);
        pack();
        setMinimumSize(new Dimension(Math.min(750,getWidth()),470));
        setLocationByPlatform(true);
        pulse.start();
    }

    private void addPart(OObject part) {
        String type = switch(part.objectType) {
            case "button" -> International.tc("reference","Button");
            case "field" -> International.tc("reference","Field");
            case "panel" -> International.tc("reference","Panel");
            default -> International.tc("reference","Shape");
        };
        String owner = part.parent instanceof OBackground ? International.tc("reference","Background") : International.tc("reference","Card");
        parts.add(new Part(Timeline.Target.of(part),owner+" "+type+" "+part.id+
            (part.name==null || part.name.isEmpty() ? "" : " — "+part.name)));
    }
    private Part part(Timeline.Target ref) {
        for (Part part : parts) if (part.target.equals(ref)) return part;
        return new Part(ref,t("Missing part")+" "+ref.type()+" "+ref.id());
    }
    private void refreshClips(Timeline.Clip selected) {
        loading = true;
        try {
            clips.removeAllItems();
            for (Timeline.Clip clip : card.timelines) clips.addItem(clip.name());
            clips.setSelectedItem(selected==null?null:selected.name());
            clips.setToolTipText(selected==null?null:selected.name());
        } finally { loading = false; }
    }
    private void load(Timeline.Clip clip) {
        stopPreview();
        original = clip;
        loading = true;
        try {
            tracks.clear();
            name.setText(clip==null?"":clip.name());
            duration.setValue(clip==null?1000:clip.duration());
            loop.setSelected(clip!=null&&clip.repeat()==0);
            trigger.setSelectedItem(clip==null?Timeline.Trigger.SCRIPT:start(clip.trigger()));
            updateStart();
            if (clip!=null && clip.source()!=null) source.getModel().setSelectedItem(part(clip.source()));
            else if (initialTarget!=null) source.setSelectedItem(part(initialTarget));
            if (initialTarget!=null) target.setSelectedItem(part(initialTarget));
            if (clip!=null) for (Timeline.Track track : clip.tracks()) {
                DraftTrack draft = new DraftTrack(part(track.target()),track.property());
                draft.keys.addAll(track.keys());
                draft.path=track.path();
                tracks.addElement(draft);
            }
            if (!tracks.isEmpty()) {
                int selected = 0;
                for(int i=0;i<tracks.size();i++) if(tracks.get(i).part.target.equals(initialTarget)){selected=i;break;}
                trackList.setSelectedIndex(selected);
            }
            ruler.setValue(0);
            keys.fireTableDataChanged();
        } finally { loading = false; }
        refreshClips(clip);
        loaded=shown();
    }

    // ------------------------------------------------------------------------------------------------- not applied yet

    private record ShownTrack(Timeline.Target target,Timeline.Property property,Timeline.PathBinding path,List<Timeline.Key> keys) {}
    private record Shown(String name,int duration,boolean loop,Object trigger,Object source,List<ShownTrack> tracks) {}
    private Shown shown() {
        List<ShownTrack> list=new ArrayList<>();
        for (int i=0;i<tracks.size();i++) {
            DraftTrack track=tracks.get(i);
            list.add(new ShownTrack(track.part.target,track.property,track.path,List.copyOf(track.keys)));
        }
        Object start=trigger.getSelectedItem();
        return new Shown(name.getText(),value(duration),loop.isSelected(),start,start==Timeline.Trigger.MOUSE_UP?source.getSelectedItem():null,list);
    }
    /** What is still being typed (a key's cell, the duration) is taken in first. */
    private boolean edited() {
        if (table.isEditing()) table.getCellEditor().stopCellEditing();
        try { duration.commitEdit(); } catch (java.text.ParseException e) { /* not a number: the field keeps the one before */ }
        return !shown().equals(loaded);
    }
    private String clipName() { return original!=null?original.name():name.getText().isBlank()?t("New animation"):name.getText().strip(); }
    /** Before what is shown goes (closed, another animation chosen): Apply, Don't Apply or Cancel; false when it stays. */
    private boolean settle(boolean cancellable) {
        while (edited()) {
            int answer=UnappliedQuestion.ask(getContentPane(),getTitle(),UnappliedQuestion.line(clipName()),true,cancellable);
            if (answer==UnappliedQuestion.APPLY && apply()) return true;
            if (answer==UnappliedQuestion.DONT_APPLY) return true;
            if (cancellable) return false;
        }
        return true;
    }
    // closing the stack asks about it with the other edits (UnappliedEdits)
    @Override public boolean belongsTo(OStack s) { return s==stack; }
    @Override public String unapplied() { return edited()?UnappliedQuestion.line(clipName()):null; }
    @Override public boolean applyEdits() { return apply(); }
    @Override public void dropEdits() { load(original); }

    /** The three starts shown; an older idle or first-openCard start is shown as the card opening. */
    private static Timeline.Trigger start(Timeline.Trigger trigger) {
        return switch (trigger) {
            case SCRIPT, MOUSE_UP -> trigger;
            case OPEN_CARD, OPEN_CARD_EACH, IDLE -> Timeline.Trigger.OPEN_CARD_EACH;
        };
    }
    private void updateStart() {
        boolean click=trigger.getSelectedItem()==Timeline.Trigger.MOUSE_UP;
        source.setVisible(click);
        String label=name.getText().strip().replace("\"","");
        // Every animation can be started from a script, whatever else starts it.
        scriptHint.setText(t("Script:")+" animation play \""+(label.isEmpty()?t("Name"):label)+"\"");
        if (source.getParent()!=null) source.getParent().revalidate();
    }
    private interface SimpleDocumentListener extends javax.swing.event.DocumentListener {
        void changed(javax.swing.event.DocumentEvent e);
        @Override default void insertUpdate(javax.swing.event.DocumentEvent e) { changed(e); }
        @Override default void removeUpdate(javax.swing.event.DocumentEvent e) { changed(e); }
        @Override default void changedUpdate(javax.swing.event.DocumentEvent e) { changed(e); }
    }

    private void addTrack() {
        Part p = (Part)target.getSelectedItem();
        Timeline.Property prop = (Timeline.Property)property.getSelectedItem();
        if (p==null || tracks.size()>=Timeline.MAX_TRACKS) return;
        for (int i=0;i<tracks.size();i++) {
            DraftTrack track=tracks.get(i);
            if (track.part.equals(p) && track.property==prop) { trackList.setSelectedIndex(i); return; }
        }
        OObject object = p.target.find(card);
        if (object==null) return;
        DraftTrack track = new DraftTrack(p,prop);
        double x=0,y=0;
        switch (prop) {
            case POSITION -> { x=object.getLeft()+object.getWidth()/2; y=object.getTop()+object.getHeight()/2; }
            case SCALE -> { x=100; y=100; }
            case OPACITY -> x=100;
            case VISIBLE -> x=object.getVisible()?1:0;
            default -> {}
        }
        if (prop==Timeline.Property.PATH && !editPath(track)) return;
        track.keys.add(new Timeline.Key(0,x,y,Timeline.Curve.LINEAR));
        if (prop==Timeline.Property.PATH) track.keys.add(new Timeline.Key(value(duration),100,0,Timeline.Curve.LINEAR));
        tracks.addElement(track);
        trackList.setSelectedIndex(tracks.size()-1);
    }
    private boolean editPath(DraftTrack track) {
        if (track==null || track.property!=Timeline.Property.PATH) return false;
        var existing=track.path;
        JComboBox<Part> paths=new JComboBox<>();
        for (OCardBase layer:new OCardBase[]{card,card.bg}) {
            if (layer==null) continue;
            for (OShape shape:layer.shapeList)
                if (!shape.kind.equals("text") && !Timeline.Target.of(shape).equals(track.part.target))
                    paths.addItem(part(Timeline.Target.of(shape)));
        }
        if (existing!=null) paths.getModel().setSelectedItem(part(existing.source()));
        if (paths.getItemCount()==0 && existing==null) {
            error(t("Create a shape to use as a motion path first."));
            return false;
        }
        JCheckBox constant=new JCheckBox(t("Constant speed along path"),existing==null||existing.constantSpeed());
        JCheckBox tangent=new JCheckBox(t("Rotate along path"),existing!=null&&existing.tangent());
        double x=existing==null?0:existing.x(), y=existing==null?0:existing.y();
        JTextField offsetX=new JTextField(OShape.num(x),8), offsetY=new JTextField(OShape.num(y),8);
        JPanel settings=new JPanel();
        settings.setLayout(new BoxLayout(settings,BoxLayout.Y_AXIS));
        settings.add(row(new JLabel(t("Motion path")),paths));
        settings.add(row(constant,tangent));
        settings.add(row(new JLabel(t("Path offset X / Y:")),offsetX,offsetY));
        while (JOptionPane.showConfirmDialog(this,settings,t("Path settings…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)==JOptionPane.OK_OPTION) {
            Part source=(Part)paths.getSelectedItem();
            try {
                track.path=new Timeline.PathBinding(source==null?null:source.target,constant.isSelected(),tangent.isSelected(),
                    Double.parseDouble(offsetX.getText().trim()),Double.parseDouble(offsetY.getText().trim()));
                if (preview) showPreview(false,true);
                return true;
            } catch (IllegalArgumentException e) { error(t("Invalid motion path")); }
        }
        return false;
    }
    private void removeTrack() {
        int index=trackList.getSelectedIndex();
        if (index<0) return;
        stopPreview(); tracks.remove(index);
        if (!tracks.isEmpty()) trackList.setSelectedIndex(Math.min(index,tracks.size()-1));
        keys.fireTableDataChanged();
    }
    private void addKey() {
        if (!commitCell()) return;
        DraftTrack track = trackList.getSelectedValue();
        if (track==null || track.keys.size()>=Timeline.MAX_KEYS) return;
        int ms = ruler.getValue();
        int index=0;
        while(index<track.keys.size() && track.keys.get(index).ms()<ms) index++;
        if(index==track.keys.size() || track.keys.get(index).ms()!=ms) {
            Timeline.Key key = new Timeline.Track(track.part.target,track.property,track.keys,track.path).at(ms*1000L);
            track.keys.add(index,new Timeline.Key(ms,key.x(),key.y(),key.curve()));
            keys.fireTableDataChanged();
        }
        table.setRowSelectionInterval(index,index);
    }
    private void removeKey() {
        if (!commitCell()) return;
        DraftTrack track = trackList.getSelectedValue();
        int row=table.getSelectedRow();
        if (track!=null && row>=0 && track.keys.size()>1) { track.keys.remove(row); keys.fireTableDataChanged(); }
    }
    private boolean commitCell() { return !table.isEditing() || table.getCellEditor().stopCellEditing(); }

    private Timeline.Clip draft(boolean forPreview) throws java.text.ParseException {
        duration.commitEdit();
        List<Timeline.Track> result = new ArrayList<>();
        for (int i=0;i<tracks.size();i++) {
            DraftTrack track = tracks.get(i);
            result.add(new Timeline.Track(track.part.target,track.property,track.keys,track.path));
        }
        // Once or forever; an older repeat count stays while Loop is off.
        int repeat=loop.isSelected()?0:original!=null&&original.repeat()>1?original.repeat():1;
        if (forPreview) return new Timeline.Clip("Preview",value(duration),0,repeat==0?0:1,Timeline.Trigger.SCRIPT,null,result);
        var event=(Timeline.Trigger)trigger.getSelectedItem();
        if (original!=null && start(original.trigger())==event) event=original.trigger();
        Part eventSource = event==Timeline.Trigger.MOUSE_UP ? (Part)source.getSelectedItem() : null;
        Timeline.Clip kept=original;
        return new Timeline.Clip(name.getText(),value(duration),kept==null?0:kept.delay(),repeat,event,
            eventSource==null?null:eventSource.target,result,kept==null?null:kept.audio(),
            kept==null?List.of():kept.markers());
    }
    private boolean current() { return HZ.stack()==stack && stack.curCard==card; }
    /** Apply also works once the card is left (asked about then), while it is in the stack. */
    private boolean canSave() { return HZ.stack()==stack && !stack.cantModify && stack.cardIdList.contains(card.id); }
    private void showPreview(boolean play,boolean quiet) {
        if (!current() || !commitCell()) return;
        try {
            Timeline.Clip clip=draft(true);
            int at=play && ruler.getValue()*1000L>=clip.playbackEnd()?0:ruler.getValue();
            stack.animations.preview(card,clip,at,play);
            playbackStatus.setText("");
            preview=true;
            AnimationDesktop.changed(stack);
        } catch (IllegalArgumentException | java.text.ParseException e) {
            if (!quiet) error(t(e.getMessage()));
        }
    }
    private void updatePreview() {
        if (!current()) {
            if (asking) return; // (this timer goes on while the question is up)
            asking=true;
            if (canSave()) settle(false);
            dispose();
            return;
        }
        if (!preview) return;
        long elapsed=stack.animations.previewTime(card);
        if(elapsed<0) {preview=false;return;}
        if(loop.isSelected() && ruler.getMaximum()>0) elapsed%=ruler.getMaximum();
        String failure=stack.animations.previewError(card);
        if (!failure.isEmpty()) playbackStatus.setText(t(failure));
        loading=true;
        try {ruler.setValue((int)elapsed);} finally {loading=false;}
    }
    private void stopPreview() {
        if (!preview) return;
        preview=false;
        playbackStatus.setText("");
        if (current()) {
            stack.animations.preview(card,null,0,false);
            AnimationDesktop.changed(stack);
        }
    }
    @Override public void dispose() {
        pulse.stop();
        stopPreview();
        super.dispose();
        if (openDialog==this) openDialog=null;
    }
    private boolean apply() {
        if (!canSave() || !commitCell()) return false;
        try {
            Timeline.Clip clip = draft(false);
            List<Timeline.Clip> list = new ArrayList<>(card.timelines);
            Timeline.Clip duplicate = Timeline.find(list,clip.name());
            if (duplicate!=null && !duplicate.equals(original)) { error(t("That animation name is already used.")); return false; }
            if (original==null && list.size()<Timeline.MAX_CLIPS) list.add(clip);
            else if (original!=null && list.contains(original)) list.set(list.indexOf(original),clip);
            else { error(t("Reload the animation before editing.")); return false; }
            save(list);
            load(clip);
            return true;
        } catch (IllegalArgumentException | java.text.ParseException e) { error(t(e.getMessage())); return false; }
    }
    private void delete() {
        if (!current() || original==null) return;
        List<Timeline.Clip> list = new ArrayList<>(card.timelines);
        if (list.remove(original)) save(list);
        load(null);
    }
    private void save(List<Timeline.Clip> list) {
        if (list.equals(card.timelines)) return;
        AuthoringUndo.Snapshot before = AuthoringUndo.capture();
        card.timelines=List.copyOf(list);
        card.changed=true;
        if (!list.isEmpty()) Extensions.used(card.stack,Extensions.TIMELINE);
        OStack.userEdit();
        AuthoringUndo.commit(before);
        AnimationDesktop.changed(stack);
    }
    private void error(String message) { JOptionPane.showMessageDialog(this,message,t("Animation…"),JOptionPane.ERROR_MESSAGE); }

    private final class KeyTable extends AbstractTableModel {
        private final String[] columns = {t("Time (ms)"),t("Value / X"),t("Y"),t("Interpolation")};
        @Override public int getRowCount() { var track=trackList.getSelectedValue(); return track==null?0:track.keys.size(); }
        @Override public int getColumnCount() { return columns.length; }
        @Override public String getColumnName(int column) { return columns[column]; }
        @Override public boolean isCellEditable(int row,int column) {
            var prop=trackList.getSelectedValue().property;
            return (column!=2 || prop==Timeline.Property.POSITION || prop==Timeline.Property.SCALE)
                && (column!=3 || prop!=Timeline.Property.VISIBLE);
        }
        @Override public Object getValueAt(int row,int column) {
            DraftTrack track=trackList.getSelectedValue();
            var key=track.keys.get(row);
            return switch(column) {
                case 0 -> key.ms();
                case 1 -> OShape.num(key.x());
                case 2 -> isCellEditable(row,2)?OShape.num(key.y()):"";
                default -> track.property==Timeline.Property.VISIBLE?Timeline.Curve.HOLD:key.curve();
            };
        }
        @Override public void setValueAt(Object value,int row,int column) {
            DraftTrack track=trackList.getSelectedValue();
            Timeline.Key old=track.keys.get(row);
            try {
                String str=value.toString().trim();
                var next=new Timeline.Key(column==0?Integer.parseInt(str):old.ms(),
                    column==1?Double.parseDouble(str):old.x(),column==2?Double.parseDouble(str):old.y(),
                    column==3?(Timeline.Curve)value:old.curve());
                List<Timeline.Key> revised=new ArrayList<>(track.keys);
                revised.set(row,next);
                track.keys.clear();
                try { track.keys.addAll(new Timeline.Track(track.part.target,track.property,revised,track.path).keys()); }
                catch (IllegalArgumentException e) { revised.set(row,old); track.keys.addAll(revised); throw e; }
                fireTableDataChanged();
                ruler.getParent().repaint();
            } catch (IllegalArgumentException e) { error(t("Invalid or duplicate keyframe")); }
        }
    }

    private static String t(String text) { return International.t(text); }
    private static String label(Object value) {
        if (value==null) return "";
        if (value instanceof Timeline.Property p) return switch(p) {
            case POSITION -> International.tc("shape","Position"); case ROTATION -> t("Rotation (degrees)"); case SCALE -> t("Scale (%)");
            case OPACITY -> t("Opacity (%)"); case VISIBLE -> t("Visible (0 / 1)");
            case PATH -> t("Path progress (%)");
            default -> TimelineEditor.propertyName(p);
        };
        if (value instanceof Timeline.Trigger event) return switch(event) {
            case SCRIPT -> t("From a script"); case OPEN_CARD -> t("On first openCard");
            case OPEN_CARD_EACH -> t("When the card opens");
            case IDLE -> t("On idle"); case MOUSE_UP -> t("When clicked:");
        };
        if (value instanceof Timeline.Curve curve) return curveName(curve);
        return value.toString();
    }
    /** A keyframe curve as the editors name it. */
    static String curveName(Timeline.Curve curve) {
        return switch(curve) {
            case HOLD -> t("Hold"); case LINEAR -> International.tc("menu","Linear"); case EASE -> t("Ease in and out");
            case EASE_IN -> t("Ease in (speed up)"); case EASE_OUT -> t("Ease out (slow down)");
            case OVERSHOOT -> t("Overshoot and settle");
        };
    }
    private static <T> JComboBox<T> combo(T[] values) {
        JComboBox<T> combo = new JComboBox<>(values);
        combo.setRenderer(new DefaultListCellRenderer() {
            @Override public Component getListCellRendererComponent(JList<?> list,Object value,int index,boolean selected,boolean focused) {
                return super.getListCellRendererComponent(list,label(value),index,selected,focused);
            }
        });
        return combo;
    }
    private static JButton button(String text,String id,Runnable operation) {
        JButton button=new JButton(text.equals("Delete")?International.tc("menu","Delete"):t(text));
        button.setName(id);
        button.addActionListener(e->operation.run());
        return button;
    }
    private static JPanel row(Component... items) {
        JPanel row=new JPanel(new FlowLayout(FlowLayout.LEFT,5,3));
        for(Component item:items) row.add(item);
        return row;
    }
    private static JSpinner spinner(int value,int min,int max,int step) {
        return new JSpinner(new SpinnerNumberModel(value,min,max,step));
    }
    private static int value(JSpinner spinner) { return ((Number)spinner.getValue()).intValue(); }
}
