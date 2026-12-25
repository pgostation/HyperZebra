import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.concurrent.ExecutionException;
import javax.swing.*;

/** A stack's reusable pixel scripts. Preview runs on sample images without modifying the stack. */
final class PixelEffectDialog extends JDialog {
    private static final String FILTER_SAMPLE="put min(255, r + 48 * sin(time + x / w * 6)) into r";
    private static final String TRANSITION_SAMPLE="if x / w < progress then get next pixel x,y";
    private static final Integer[] SCALES={25,50,100};
    private final OStack stack;
    private final JComboBox<PixelEffects.Definition> programs=new JComboBox<>();
    private final JComboBox<String> type=new JComboBox<>(new String[]{International.t("Pixel filter"),International.t("Pixel transition")});
    private final JTextField name=new JTextField(18), parameters=new JTextField(12);
    private final JTextArea code=new JTextArea(12,38);
    private final JComboBox<Integer> resolution=new JComboBox<>(SCALES);
    private final JSpinner time=new JSpinner(new SpinnerNumberModel(0.0,0.0,3600.0,0.1));
    private final JSlider progress=new JSlider(0,100,50);
    private final JLabel picture=new JLabel(), status=new JLabel(" ");
    private final JButton stop=new JButton(International.t("Stop"));
    private final JButton remove=new JButton(International.t("Delete"));
    private final JButton preview=new JButton(International.t("Preview"));
    private SwingWorker<Preview,Void> worker;
    private boolean selecting;
    /** The effect shown, and its fields as they were loaded or last applied. */
    private PixelEffects.Definition shown;
    private String loaded="";

    static void open(Component owner,OStack stack) {
        if (stack==null || stack.cantModify || StackProtection.effectiveUserLevel()<4) return;
        Window window=owner instanceof Window w?w:SwingUtilities.getWindowAncestor(owner);
        new PixelEffectDialog(window,stack).setVisible(true);
    }

    PixelEffectDialog(Window owner,OStack stack) {
        super(owner,International.t("Pixel Effects…"),ModalityType.APPLICATION_MODAL);
        this.stack=stack;
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent event) { if (settle()) dispose(); }
        });
        JPanel root=new JPanel(new BorderLayout(10,10));
        root.setBorder(BorderFactory.createEmptyBorder(10,10,10,10));
        JPanel library=new JPanel(new BorderLayout(8,0));
        library.add(programs);
        library.add(button("New",()->{ if (settle()) load(null); }),BorderLayout.EAST);
        programs.addActionListener(event->{
            var chosen=(PixelEffects.Definition)programs.getSelectedItem();
            if (selecting || chosen==shown) return;
            if (!settle()) chosen=shown; // (Cancel: the one edited stays)
            else if (chosen!=null) chosen=stack.pixelEffects.find(chosen.name(),chosen.transition());
            if (chosen!=shown) load(chosen);
            else { selecting=true; programs.setSelectedItem(shown); selecting=false; }
        });
        programs.setName("pixelEffectLibrary");

        JPanel form=new JPanel(new GridLayout(0,2,5,5));
        name.setName("pixelEffectName");
        row(form,"Name",name);
        row(form,"Kind",type);
        JPanel editor=new JPanel(new BorderLayout(6,6));
        editor.add(form,BorderLayout.NORTH);
        code.setFont(new Font(Font.MONOSPACED,Font.PLAIN,12));
        code.setName("pixelEffectScript");
        editor.add(new JScrollPane(code));

        JPanel controls=new JPanel(new GridLayout(0,2,5,5));
        row(controls,"Preview resolution (%)",resolution);
        row(controls,"Time (seconds)",time);
        row(controls,"Progress (%)",progress);
        row(controls,"Parameters",parameters);
        resolution.setName("pixelPreviewResolution");
        resolution.setSelectedItem(50);
        progress.setPaintLabels(true);
        progress.setMajorTickSpacing(50);
        JPanel buttons=new JPanel();
        buttons.add(preview);
        buttons.add(stop);
        preview.addActionListener(event->preview());
        stop.addActionListener(event->cancelPreview());
        stop.setEnabled(false);
        JPanel previewPanel=new JPanel(new BorderLayout(6,6));
        previewPanel.add(controls,BorderLayout.NORTH);
        picture.setPreferredSize(new Dimension(320,200));
        picture.setHorizontalAlignment(SwingConstants.CENTER);
        previewPanel.add(picture);
        previewPanel.add(buttons,BorderLayout.SOUTH);

        JPanel actions=new JPanel();
        actions.add(remove);
        actions.add(button("Apply",this::save));
        actions.add(button("Close",()->{ if (settle()) dispose(); }));
        remove.addActionListener(event->remove());
        JPanel footer=new JPanel(new BorderLayout());
        footer.add(status);
        footer.add(actions,BorderLayout.EAST);
        JPanel editRow=new JPanel(new BorderLayout(12,0));
        editRow.add(editor);
        editRow.add(previewPanel,BorderLayout.EAST);
        root.add(library,BorderLayout.NORTH);
        root.add(editRow);
        root.add(footer,BorderLayout.SOUTH);
        type.addActionListener(event->{
            if (!selecting && (code.getText().equals(FILTER_SAMPLE) || code.getText().equals(TRANSITION_SAMPLE)))
                code.setText(type.getSelectedIndex()==0?FILTER_SAMPLE:TRANSITION_SAMPLE);
            progress.setEnabled(type.getSelectedIndex()==1);
        });
        refresh(null);
        setContentPane(root);
        pack();
        setLocationRelativeTo(owner);
    }

    private void refresh(PixelEffects.Definition choice) {
        selecting=true;
        programs.removeAllItems();
        for (PixelEffects.Definition def:stack.pixelEffects.definitions()) programs.addItem(def);
        if (choice!=null) programs.setSelectedItem(choice);
        selecting=false;
        load((PixelEffects.Definition)programs.getSelectedItem());
    }

    private void load(PixelEffects.Definition def) {
        cancelPreview();
        selecting=true;
        programs.setSelectedItem(def);
        name.setText(def==null?"":def.name());
        type.setSelectedIndex(def!=null && def.transition()?1:0);
        code.setText(def==null?FILTER_SAMPLE:def.source());
        code.setCaretPosition(0);
        progress.setEnabled(type.getSelectedIndex()==1);
        remove.setEnabled(def!=null);
        picture.setIcon(null);
        String error=def==null?"":stack.animations.pixelEffectError(def);
        status.setText(error.isEmpty()?" ":error);
        selecting=false;
        shown=def;
        loaded=fields();
    }

    private String fields() { return name.getText()+"\n"+type.getSelectedIndex()+"\n"+code.getText(); }
    private boolean edited() {
        if (shown==null && name.getText().isBlank() && (code.getText().equals(FILTER_SAMPLE) || code.getText().equals(TRANSITION_SAMPLE))) return false;
        return !fields().equals(loaded);
    }
    /** Before the fields go (closed, another effect chosen): Apply, Don't Apply or Cancel; false when they stay. */
    private boolean settle() {
        if (!edited()) return true;
        String title=!name.getText().isBlank()?name.getText().strip():shown!=null?shown.name():International.t("New");
        int answer=UnappliedQuestion.ask(getContentPane(),getTitle(),UnappliedQuestion.line(title),true,true);
        return answer==UnappliedQuestion.DONT_APPLY || answer==UnappliedQuestion.APPLY && save();
    }

    private boolean save() {
        if (HZ.stack()!=stack || stack.cantModify || StackProtection.effectiveUserLevel()<4) return false;
        try {
            var def=PixelEffects.Definition.compile(name.getText(),type.getSelectedIndex()==1,code.getText());
            // another effect's name: that one would be gone (the one shown is written over, as Apply says)
            var used=stack.pixelEffects.named(def.name());
            if (used!=null && (shown==null || used!=stack.pixelEffects.named(shown.name()))) {
                status.setText(International.t("That pixel effect name is already used."));
                return false;
            }
            if (shown==null || PixelEffects.sameName(shown.name(),def.name())) replace(stack.pixelEffects.with(def));
            else rename(def);
            refresh(def);
            return true;
        } catch (xTalkException failure) { status.setText(failure.getMessage()); return false; }
    }

    private void remove() {
        var def=(PixelEffects.Definition)programs.getSelectedItem();
        if (def==null || HZ.stack()!=stack || stack.cantModify || StackProtection.effectiveUserLevel()<4) return;
        replace(stack.pixelEffects.without(def.name()));
        refresh(null);
    }

    /** Its name changed: the one effect with the new name (not a second one), and what is drawn with it goes on being so.
     *  A script that names it is the author's to change, as with a button's name */
    private void rename(PixelEffects.Definition def) {
        String from=shown.name();
        List<OObject> users=new ArrayList<>();
        for (OObject o:drawn(stack)) if (o.effects.pixelRenamed(from,def.name())!=o.effects
                || o instanceof OCardBase layer && layer.pictureEffects.pixelRenamed(from,def.name())!=layer.pictureEffects) users.add(o);
        replace(stack.pixelEffects.renamed(from,def),users,()->{
            for (OObject o:users) {
                o.effects=o.effects.pixelRenamed(from,def.name());
                if (o instanceof OCardBase layer) layer.pictureEffects=layer.pictureEffects.pixelRenamed(from,def.name());
                OCardBase layer=o instanceof OCardBase l?l:o.parent instanceof OCardBase p?p:null;
                if (layer!=null) layer.changed=true;
            }
        });
    }
    /** All of the stack that can have display effects */
    private static Set<OObject> drawn(OStack stack) {
        Set<OObject> all=new LinkedHashSet<>();
        all.add(stack);
        List<OCardBase> layers=new ArrayList<>(stack.cdCacheList);
        layers.addAll(stack.bgCacheList);
        for (OCardBase layer:layers) if (layer.stack==stack) {
            all.add(layer);
            all.addAll(layer.partsList);
            all.addAll(layer.shapeList);
            all.addAll(layer.panelList);
        }
        return all;
    }

    private void replace(PixelEffects replacement) { replace(replacement,List.of(),()->{}); }
    private void replace(PixelEffects replacement,List<OObject> users,Runnable follow) {
        AuthoringUndo.Snapshot before=AuthoringUndo.captureEffects(users);
        follow.run();
        stack.pixelEffects=replacement;
        stack.changed=true;
        if (replacement!=PixelEffects.EMPTY) Extensions.used(stack,Extensions.PIXELS);
        OStack.userEdit();
        AuthoringUndo.commit(before);
        AnimationDesktop.changed(stack);
    }

    private record Preview(BufferedImage image,int width,int height,long elapsed) {}
    private void preview() {
        cancelPreview();
        try {
            boolean transition=type.getSelectedIndex()==1;
            var def=PixelEffects.Definition.compile(name.getText().isBlank()?International.t("Preview"):name.getText(),transition,code.getText());
            var invocation=new PixelEffects.Invocation(def,PixelEffects.Selection.parameters(parameters.getText()));
            double scale=(Integer)resolution.getSelectedItem()/100.0;
            int width=(int)(320*scale),height=(int)(200*scale);
            time.commitEdit();
            double seconds=((Number)time.getValue()).doubleValue(), fraction=progress.getValue()/100.0;
            SwingWorker<Preview,Void> task=new SwingWorker<>() {
                @Override protected Preview doInBackground() throws xTalkException {
                    int[] from=sample(width,height,false);
                    int[] to=transition?sample(width,height,true):null;
                    int[] output=new int[width*height];
                    long start=System.nanoTime();
                    invocation.render(from,to,output,width,height,scale,seconds,transition?fraction:0,1,this::isCancelled);
                    long elapsed=(System.nanoTime()-start)/1_000_000;
                    BufferedImage image=new BufferedImage(width,height,BufferedImage.TYPE_INT_ARGB);
                    image.setRGB(0,0,width,height,output,0,width);
                    return new Preview(image,width,height,elapsed);
                }
                @Override protected void done() {
                    if (worker!=this) return;
                    worker=null;
                    stop.setEnabled(false);
                    preview.setEnabled(true);
                    if (isCancelled()) return;
                    try {
                        Preview result=get();
                        picture.setIcon(new ImageIcon(result.image.getScaledInstance(320,200,java.awt.Image.SCALE_FAST)));
                        status.setText(result.width+" × "+result.height+" px / "+result.elapsed+" ms");
                    } catch (ExecutionException failure) { status.setText(failure.getCause().getMessage()); }
                    catch (InterruptedException failure) { Thread.currentThread().interrupt(); }
                }
            };
            worker=task;
            preview.setEnabled(false);
            stop.setEnabled(true);
            status.setText(" ");
            task.execute();
        } catch (xTalkException | java.text.ParseException failure) { status.setText(failure.getMessage()); }
    }

    private static int[] sample(int w,int h,boolean incoming) {
        BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        Graphics2D graphics=image.createGraphics();
        try {
            graphics.setPaint(new java.awt.GradientPaint(0,0,incoming?new Color(0xE5AB63):new Color(0x559EAC),
                w,h,incoming?new Color(0xCD694E):new Color(0x3657A4)));
            graphics.fillRect(0,0,w,h);
            graphics.setColor(new Color(255,255,255,210));
            if (incoming) graphics.fillRect(w/4,h/5,w/2,h*3/5);
            else graphics.fillOval(w/4,h/5,w/2,h*3/5);
        } finally { graphics.dispose(); }
        return image.getRGB(0,0,w,h,null,0,w);
    }

    private void cancelPreview() {
        if (worker!=null) { worker.cancel(false); worker=null; }
        stop.setEnabled(false);
        preview.setEnabled(true);
    }
    @Override public void dispose() { cancelPreview(); super.dispose(); }

    private static JButton button(String title,Runnable action) {
        JButton button=new JButton(International.t(title));
        button.addActionListener(event->action.run());
        return button;
    }
    private static void row(JPanel panel,String label,Component control) {
        panel.add(new JLabel(International.t(label)));
        panel.add(control);
    }
}
