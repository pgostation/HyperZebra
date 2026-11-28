import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dialog;
import java.awt.GridLayout;
import java.awt.Window;
import java.awt.event.KeyEvent;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.text.ParseException;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;

/** Settings and progress for a finite, offscreen movie export: an MP4, or an animated GIF (loop count, clear background). */
final class MovieExportDialog extends JPanel {
    private static final String MP4="Export MP4…", GIF="Export GIF…";
    /** How often a GIF plays (2-way choices would be radio buttons; these are three). */
    private static final String[] PLAYS={"Loop forever","Play once","Play a set number of times"};
    private record CardChoice(OCard card,int number) {
        @Override public String toString() { return number+" · "+card.getShortName(); }
    }
    /** A card animation, or a card or stack timeline (show): one of the two is set. A stack timeline starts on the chosen card. */
    private record ClipChoice(Timeline.Clip clip,Show.Def show) {
        @Override public String toString() {
            return clip!=null?clip.name():show.name()+" ("+t(show.stack()?"Stack Timeline":"Timeline")+")";
        }
        boolean stack() { return show!=null && show.stack(); }
        int duration() { return clip!=null?MovieExport.durationMs(clip):MovieExport.durationMs(show); }
        boolean audio() { return clip!=null?MovieExport.hasAudio(clip):MovieExport.hasAudio(show); }
        static boolean any(OCard card) {
            return card.timelines.stream().anyMatch(c->MovieExport.durationMs(c)>0) || card.shows.stream().anyMatch(s->MovieExport.durationMs(s)>0)
                || !card.stack.shows.isEmpty();
        }
    }
    private final OStack stack;
    private final boolean gif;
    /** "Card", or "Starting card" for a stack timeline (its first card switches away from it). */
    private JLabel cardLabel;
    /** The start and end shown first (the Timeline editor's work range), or null. */
    private final int[] range;
    private final String title;
    private final JComboBox<CardChoice> cards=new JComboBox<>();
    private final JComboBox<ClipChoice> clips=new JComboBox<>();
    private final JSpinner width=spinner(512,2,MovieExport.MAX_SIDE,2), height=spinner(342,2,MovieExport.MAX_SIDE,2);
    private final JSpinner fps=spinner(30,1,60,1), from=spinner(0,0,Timeline.MAX_MS,100), to=spinner(1000,1,Timeline.MAX_MS,100);
    private final JCheckBox audio=new JCheckBox(t("Include synchronized audio"),true);
    private final JComboBox<String> plays=new JComboBox<>();
    private final JSpinner count=spinner(3,2,65536,1);
    private final JCheckBox transparent=new JCheckBox(t("Make the background color transparent"));
    private final JButton matte=new JButton(t("Color…"));
    private Color background=Color.WHITE;

    /** The File menu's export: gif = an animated GIF, else an MP4. */
    static void open(PCARD frame,boolean gif) {
        if (!SwingUtilities.isEventDispatchThread()) { SwingUtilities.invokeLater(()->open(frame,gif)); return; }
        if (frame!=null && frame.stack!=null && frame.stack.curCard!=null)
            choose(frame,new MovieExportDialog(frame.stack,null,null,gif,null));
    }

    static void open(Component owner,OCard card,Timeline.Clip clip,boolean gif) {
        if (card!=null && HZ.stack()==card.stack)
            choose(owner,new MovieExportDialog(card.stack,card,new ClipChoice(clip,null),gif,null));
    }
    /** A card timeline, also one not applied yet (the Timeline editor's draft); range = its work range {from, to} in ms,
     *  the start and end the dialog shows first (null = the whole timeline). */
    static void open(Component owner,OCard card,Show.Def show,boolean gif,int[] range) {
        if (card!=null && HZ.stack()==card.stack)
            choose(owner,new MovieExportDialog(card.stack,card,new ClipChoice(null,show),gif,range));
    }

    private MovieExportDialog(OStack stack,OCard selected,ClipChoice draft,boolean gif,int[] range) {
        super(new BorderLayout(0,10));
        this.stack=stack;
        this.range=range;
        this.gif=gif;
        title=gif?GIF:MP4;
        if (draft==null) {
            for (int i=0;i<stack.cardIdList.size();i++) {
                OCard card=stack.GetCardbyId(stack.cardIdList.get(i));
                if (card==null || !ClipChoice.any(card)) continue;
                CardChoice choice=new CardChoice(card,i+1);
                cards.addItem(choice);
                if (card==stack.curCard) cards.setSelectedItem(choice);
            }
        } else cards.addItem(new CardChoice(selected,stack.cardIdList.indexOf(selected.id)+1));
        cards.setName("movieCard");
        clips.setName("movieClip");
        audio.setName("movieAudio");
        plays.setName("gifPlays");
        count.setName("gifPlayCount");
        transparent.setName("gifTransparent");
        for (String choice:PLAYS) plays.addItem(t(choice));
        plays.addActionListener(e->count.setEnabled(plays.getSelectedIndex()==2));
        count.setEnabled(false);
        if (gif) {
            // GIF: any size, at most 50 frames per second (shorter delays play slower in browsers).
            for (JSpinner side:new JSpinner[]{width,height}) ((SpinnerNumberModel)side.getModel()).setStepSize(1);
            ((SpinnerNumberModel)fps.getModel()).setMaximum(MovieExport.GifOptions.MAX_FPS);
            fps.setValue(15);
        }
        double scale=Math.min(1,Math.min((double)MovieExport.MAX_SIDE/Math.max(1,Math.max(stack.width,stack.height)),
            Math.sqrt((double)MovieExport.MAX_PIXELS/Math.max(1,stack.width)/Math.max(1,stack.height))));
        width.setValue(Math.max(2,gif?(int)(stack.width*scale):((int)(stack.width*scale))&~1));
        height.setValue(Math.max(2,gif?(int)(stack.height*scale):((int)(stack.height*scale))&~1));

        JPanel grid=new JPanel(new GridLayout(0,2,8,6));
        cardLabel=row(grid,"Card",cards);
        row(grid,"Animation",clips);
        row(grid,"Width (pixels)",width);
        row(grid,"Height (pixels)",height);
        row(grid,"Frames per second",fps);
        row(grid,"Start (ms)",from);
        row(grid,"End (ms)",to);
        row(grid,"Background color",matte);
        if (gif) {
            row(grid,"Repeat",plays);
            row(grid,"Number of plays",count);
        }
        add(grid);
        add(gif?transparent:audio,BorderLayout.SOUTH);

        matte.setOpaque(true);
        matte.setBackground(background);
        matte.addActionListener(e->{
            Color color=JColorChooser.showDialog(this,t("Background color"),background);
            if (color!=null) { background=color; matte.setBackground(color); }
        });
        clips.addActionListener(e->updateRange());
        if (draft==null) {
            cards.addActionListener(e->loadClips());
            loadClips();
        } else {
            cards.setEnabled(false);
            if (draft.duration()>0) clips.addItem(draft);
        }
    }

    private void loadClips() {
        clips.removeAllItems();
        CardChoice choice=(CardChoice)cards.getSelectedItem();
        if (choice!=null) {
            for (Timeline.Clip clip:choice.card.timelines)
                if (MovieExport.durationMs(clip)>0) clips.addItem(new ClipChoice(clip,null));
            for (Show.Def show:choice.card.shows)
                if (MovieExport.durationMs(show)>0) clips.addItem(new ClipChoice(null,show));
            for (Show.Def show:stack.shows)
                if (MovieExport.durationMs(show)>0) clips.addItem(new ClipChoice(null,show));
        }
        updateRange();
    }
    private void updateRange() {
        ClipChoice choice=(ClipChoice)clips.getSelectedItem();
        if (cardLabel!=null) cardLabel.setText(t(choice!=null && choice.stack()?"Starting card":"Card"));
        if (choice==null) { audio.setEnabled(false); return; }
        int length=choice.duration();
        ((SpinnerNumberModel)from.getModel()).setMaximum(Math.max(0,length-1));
        ((SpinnerNumberModel)to.getModel()).setMaximum(length);
        boolean fits=range!=null && range[0]>=0 && range[0]<range[1] && range[1]<=length;
        from.setValue(fits?range[0]:0);
        to.setValue(fits?range[1]:length);
        audio.setEnabled(choice.audio());
    }
    /** The GIF settings; plays 0 = forever. */
    MovieExport.GifOptions gifOptions() throws ParseException {
        for (JSpinner field:new JSpinner[]{width,height,fps,from,to,count}) field.commitEdit();
        int times=switch (plays.getSelectedIndex()) { case 0 -> 0; case 1 -> 1; default -> value(count); };
        MovieExport.GifOptions options=new MovieExport.GifOptions(value(width),value(height),value(fps),value(from),value(to),
            background.getRGB(),times,transparent.isSelected());
        ClipChoice selected=(ClipChoice)clips.getSelectedItem();
        if (selected==null || options.toMs()>selected.duration())
            throw new IllegalArgumentException("Choose a time range within a finite animation.");
        return options;
    }
    MovieExport.Options options() throws ParseException {
        for (JSpinner field:new JSpinner[]{width,height,fps,from,to}) field.commitEdit();
        MovieExport.Options options=new MovieExport.Options(value(width),value(height),value(fps),value(from),value(to),
            background.getRGB(),audio.isEnabled()&&audio.isSelected());
        ClipChoice selected=(ClipChoice)clips.getSelectedItem();
        if (selected==null || options.toMs()>selected.duration())
            throw new IllegalArgumentException("Choose a time range within a finite animation.");
        return options;
    }

    private static void choose(Component owner,MovieExportDialog settings) {
        String title=settings.title;
        if (settings.clips.getItemCount()==0) {
            message(owner,title,t("Choose a card with a finite animation to export."),JOptionPane.INFORMATION_MESSAGE);
            return;
        }
        Object options;
        for (;;) {
            if (JOptionPane.showConfirmDialog(owner,settings,t(title),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)
                !=JOptionPane.OK_OPTION) return;
            try { options=settings.gif?settings.gifOptions():settings.options(); break; }
            catch (ParseException | IllegalArgumentException e) { message(owner,title,t(e.getMessage()),JOptionPane.ERROR_MESSAGE); }
        }
        String extension=settings.gif?"gif":"mp4";
        if (HZ.stack()!=settings.stack) return;
        CardChoice choice=(CardChoice)settings.cards.getSelectedItem();
        ClipChoice clip=(ClipChoice)settings.clips.getSelectedItem();
        JFileChooser chooser=new JFileChooser();
        chooser.setDialogTitle(t(title));
        chooser.setFileFilter(new FileNameExtensionFilter(extension.toUpperCase(Locale.ROOT),extension));
        chooser.setSelectedFile(new File("Card-"+choice.number+"."+extension));
        if (PCARD.showFileChooser(chooser,owner,true,false)!=JFileChooser.APPROVE_OPTION) return;
        File file=chooser.getSelectedFile().getAbsoluteFile();
        if (!file.getName().toLowerCase(Locale.ROOT).endsWith("."+extension))
            file=new File(file.getParentFile(),file.getName()+"."+extension);
        Path destination=file.toPath();
        boolean replace=Files.exists(destination);
        if (replace && JOptionPane.showConfirmDialog(owner,t("Replace the existing file {0}?",file.getName()),t(title),
                JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)!=JOptionPane.YES_OPTION) return;
        if (HZ.stack()!=settings.stack) return;
        try {
            AutoCloseable scene=clip.stack()?StackMovie.capture(settings.stack,clip.show,choice.card.id)
                :clip.clip!=null?MovieScene.capture(choice.card,clip.clip):MovieScene.capture(choice.card,clip.show);
            progress(owner,title,scene,options,destination,replace);
        } catch (IOException e) { message(owner,title,error(e),JOptionPane.ERROR_MESSAGE); }
    }

    /** options: MovieExport.Options (MP4) or MovieExport.GifOptions. */
    private static void progress(Component owner,String title,AutoCloseable scene,Object options,Path destination,boolean replace) {
        boolean gif=options instanceof MovieExport.GifOptions;
        Window parent=owner instanceof Window window?window:SwingUtilities.getWindowAncestor(owner);
        JDialog dialog=new JDialog(parent,t(title),Dialog.ModalityType.APPLICATION_MODAL);
        dialog.setDefaultCloseOperation(WindowConstants.DO_NOTHING_ON_CLOSE);
        MovieExport.Job job=new MovieExport.Job();
        JLabel status=new JLabel(t(gif?"Rendering GIF…":"Rendering video…"));
        JProgressBar bar=new JProgressBar();
        bar.setStringPainted(true);
        JButton cancel=new JButton(t("Cancel"));
        Runnable stop=()->{
            if (job.cancel()) {
                status.setText(t("Cancelling…"));
                cancel.setEnabled(false);
            }
        };
        cancel.addActionListener(e->stop.run());
        dialog.addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { stop.run(); }
        });
        dialog.getRootPane().registerKeyboardAction(e->stop.run(),KeyStroke.getKeyStroke(KeyEvent.VK_ESCAPE,0),
            JComponent.WHEN_IN_FOCUSED_WINDOW);
        JPanel panel=new JPanel(new BorderLayout(8,8));
        panel.setBorder(BorderFactory.createEmptyBorder(12,12,12,12));
        panel.add(status,BorderLayout.NORTH);
        bar.setPreferredSize(new java.awt.Dimension(340,22));
        panel.add(bar,BorderLayout.CENTER);
        JPanel actions=new JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING));
        actions.add(cancel);
        panel.add(actions,BorderLayout.SOUTH);
        dialog.setContentPane(panel);
        dialog.pack();
        dialog.setLocationRelativeTo(owner);

        var worker=new SwingWorker<Void,Void>() {
            @Override protected Void doInBackground() throws Exception {
                try (scene) {
                    var settings=options instanceof MovieExport.GifOptions g?g:null;
                    var mp4=settings==null?(MovieExport.Options)options:null;
                    if (scene instanceof StackMovie movie) {
                        if (settings!=null) MovieExport.writeGif(movie,settings,destination,replace,job,this::setProgress);
                        else MovieExport.write(movie,mp4,destination,replace,job,this::setProgress);
                    } else {
                        MovieScene card=(MovieScene)scene;
                        if (settings!=null) MovieExport.writeGif(card,settings,destination,replace,job,this::setProgress);
                        else MovieExport.write(card,mp4,destination,replace,job,this::setProgress);
                    }
                }
                return null;
            }
            @Override protected void done() {
                dialog.dispose();
                try {
                    get();
                    message(owner,title,t(gif?"GIF saved to {0}":"Video saved to {0}",destination),JOptionPane.INFORMATION_MESSAGE);
                } catch (ExecutionException e) {
                    if (!(e.getCause() instanceof CancellationException)) message(owner,title,error(e.getCause()),JOptionPane.ERROR_MESSAGE);
                } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
        };
        worker.addPropertyChangeListener(event->{
            if (!event.getPropertyName().equals("progress")) return;
            int value=(Integer)event.getNewValue();
            bar.setValue(value);
            if (value==99 && !job.cancelled() && !gif) status.setText(t("Finishing MP4…"));
        });
        worker.execute();
        dialog.setVisible(true);
    }

    private static String error(Throwable error) {
        String message=error.getMessage();
        if (message==null || message.isBlank()) return t("Cannot render the card for video.");
        int newline=message.indexOf('\n');
        return newline<0?t(message):t(message.substring(0,newline))+message.substring(newline);
    }
    private static void message(Component owner,String title,String message,int type) { JOptionPane.showMessageDialog(owner,message,t(title),type); }
    private static JSpinner spinner(int value,int min,int max,int step) { return new JSpinner(new SpinnerNumberModel(value,min,max,step)); }
    private static int value(JSpinner spinner) { return ((Number)spinner.getValue()).intValue(); }
    private static String t(String text) { return International.t(text); }
    private static String t(String text,Object... args) { return International.t(text,args); }
    private static JLabel row(JPanel panel,String label,Component control) {
        JLabel title=new JLabel(t(label));
        title.setLabelFor(control);
        panel.add(title);
        panel.add(control);
        return title;
    }
}
