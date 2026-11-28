import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ExecutionException;
import java.util.function.Consumer;
import javax.swing.*;
import javax.swing.filechooser.FileNameExtensionFilter;
import javax.swing.filechooser.FileSystemView;

/** The replay transport owns the take. Scrubbing it never sends HyperTalk input messages. */
final class ReplayWindow extends JDialog {
    private static final String TITLE="Stack Replay";
    private final CardRecording recording;
    private final JSlider position;
    private final JLabel time=new JLabel(), checkpoint=new JLabel();
    private final JPanel preview;
    private final JButton play=new JButton(), resume=new JButton(t("Resume Operations Here"));
    private final JButton save=new JButton(t("Save Recording…")), export=new JButton(t("Export MP4…"));
    private final JButton exportGif=new JButton(t("Export GIF…"));
    /** The part of the take MP4 and GIF export write: start/end in ms, -1 = the recording's own start/end. */
    private final JButton rangeStart=new JButton(t("Set Start Here")), rangeEnd=new JButton(t("Set End Here")),
        rangeAll=new JButton(t("Whole Recording"));
    private final JLabel range=new JLabel();
    private int fromMs=-1, toMs=-1;
    private final JButton close=new JButton(t("Close")), cancel=new JButton(t("Cancel"));
    private final JProgressBar progress=new JProgressBar();
    private final Timer timer;
    private BufferedImage frame;
    private StreamingSound sound;
    private final OStack underlying;
    private long currentUs, playBaseUs, playBaseNanos;
    private boolean playing, internalSlider, decoding, busy, closed, branching, damaged;
    private int loaded=-1;
    private MovieExport.Job exportJob;
    /** The take's messages, CPU and memory (null: recorded without them, or an older take) */
    private ReplayDebugPanel debug;

    static void open() {
        SwingUtilities.invokeLater(()->{
            JFileChooser chooser=new JFileChooser();
            chooser.setDialogTitle(t("Open Recording…"));
            chooser.setFileFilter(new FileNameExtensionFilter(t(TITLE)+" (.hzreplay)","hzreplay"));
            if (PCARD.showFileChooser(chooser,PCARD.pc,false,false)!=JFileChooser.APPROVE_OPTION) return;
            try { show(CardRecording.open(chooser.getSelectedFile().toPath().toAbsolutePath(),null)); }
            catch (IOException ex) { error(PCARD.pc,ex); }
        });
    }

    static void show(CardRecording recording) {
        var playback=new ReplayWindow(recording);
        playback.display(0);
        playback.setVisible(true);
    }

    private ReplayWindow(CardRecording recording) {
        super(PCARD.pc,t(TITLE),Dialog.ModalityType.APPLICATION_MODAL);
        this.recording=recording;
        underlying=HZ.stack();
        try { if (recording.hasAudio()) sound=ReplayAudio.open(recording); }
        catch (IOException failure) { error(this,failure); }
        if (sound!=null) ReplayMediaAudio.muteLive(underlying);

        position=new JSlider(0,Math.toIntExact((recording.duration+999)/1000),0);
        position.setName("replayPosition");
        resume.setName("replayResume");
        save.setName("replaySave");
        export.setName("replayExport");
        exportGif.setName("replayExportGif");
        rangeStart.setName("replayRangeStart");
        rangeEnd.setName("replayRangeEnd");
        rangeAll.setName("replayRangeAll");
        range.setName("replayRange");
        rangeStart.addActionListener(e->setRange(true));
        rangeEnd.addActionListener(e->setRange(false));
        rangeAll.addActionListener(e->{ fromMs=-1; toMs=-1; updateControls(); });
        position.setToolTipText(t("Replay Position"));
        position.getAccessibleContext().setAccessibleName(t("Replay Position"));
        position.addChangeListener(e->{
            if (internalSlider) return;
            pause();
            display(Math.min(recording.duration,position.getValue()*1000L));
        });
        timer=new Timer(1000/CardRecording.FPS,e->tick());
        play.addActionListener(e->{ if (playing) pause(); else play(); });
        save.addActionListener(e->save());
        export.addActionListener(e->export());
        exportGif.addActionListener(e->exportGif());
        resume.addActionListener(e->resume());
        close.addActionListener(e->close());
        cancel.addActionListener(e->{ if (exportJob!=null && exportJob.cancel()) cancel.setEnabled(false); });
        setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
        addWindowListener(new java.awt.event.WindowAdapter() {
            @Override public void windowClosing(java.awt.event.WindowEvent e) { close(); }
        });
        preview=new JPanel() {
            @Override protected void paintComponent(Graphics graphics) {
                super.paintComponent(graphics);
                if (frame==null) return;
                double scale=Math.min(getWidth()/(double)frame.getWidth(),getHeight()/(double)frame.getHeight());
                int w=(int)Math.round(frame.getWidth()*scale), h=(int)Math.round(frame.getHeight()*scale);
                graphics.drawImage(frame,(getWidth()-w)/2,(getHeight()-h)/2,w,h,null);
            }
        };
        preview.setBackground(new Color(45,45,45));
        if (recording.hasTrace()) {
            try {
                debug=new ReplayDebugPanel(recording.trace(),recording.duration,us->{
                    pause();
                    display(Math.max(0,Math.min(recording.duration,us)));
                });
            } catch (IOException failure) { System.err.println("[recording] debug trace: "+failure); }
        }
        Rectangle screen=PCARD.pc.getGraphicsConfiguration().getBounds();
        double scale=Math.min(1,Math.min(screen.width*0.8/recording.width,
            screen.height*(debug==null?0.68:0.4)/recording.height));
        preview.setPreferredSize(new Dimension((int)(recording.width*scale),(int)(recording.height*scale)));

        JPanel timeline=new JPanel(new BorderLayout(8,0));
        timeline.add(play,BorderLayout.WEST);
        timeline.add(position,BorderLayout.CENTER);
        timeline.add(time,BorderLayout.EAST);
        JPanel span=new JPanel(new FlowLayout(FlowLayout.LEADING,6,0));
        span.add(rangeStart);
        span.add(rangeEnd);
        span.add(rangeAll);
        span.add(range);
        JPanel actions=new JPanel(new FlowLayout(FlowLayout.TRAILING));
        actions.add(save);
        actions.add(export);
        actions.add(exportGif);
        actions.add(resume);
        actions.add(close);
        JPanel status=new JPanel(new BorderLayout(6,4));
        status.add(checkpoint,BorderLayout.NORTH);
        progress.setStringPainted(true);
        status.add(progress,BorderLayout.CENTER);
        status.add(cancel,BorderLayout.EAST);
        JPanel footer=new JPanel(new BorderLayout(0,4));
        JPanel top=new JPanel(new BorderLayout(0,4));
        top.add(timeline,BorderLayout.NORTH);
        top.add(span,BorderLayout.SOUTH);
        footer.add(top,BorderLayout.NORTH);
        footer.add(status,BorderLayout.CENTER);
        footer.add(actions,BorderLayout.SOUTH);
        footer.setBorder(BorderFactory.createEmptyBorder(8,8,5,8));
        if (debug==null) add(preview,BorderLayout.CENTER);
        else {
            debug.setPreferredSize(new Dimension(Math.max(760,preview.getPreferredSize().width),(int)(screen.height*0.3)));
            JSplitPane split=new JSplitPane(JSplitPane.VERTICAL_SPLIT,preview,debug);
            split.setResizeWeight(0.55);
            split.setOneTouchExpandable(true);
            split.setName("replaySplit");
            add(split,BorderLayout.CENTER);
        }
        add(footer,BorderLayout.SOUTH);
        updateControls();
        pack();
        setLocationRelativeTo(PCARD.pc);
    }

    private void play() {
        if (currentUs>=recording.duration) display(0);
        playBaseUs=currentUs;
        if (sound!=null) {
            sound.setMicrosecondPosition(currentUs);
            sound.start();
        }
        playBaseNanos=System.nanoTime();
        playing=true;
        timer.start();
        updateControls();
    }

    private void tick() {
        long offset=playBaseUs+(System.nanoTime()-playBaseNanos)/1000;
        if (sound!=null && sound.isRunning() && offset<recording.duration+2_000_000)
            offset=sound.getMicrosecondPosition();
        display(Math.min(recording.duration,offset));
        if (recording.duration-currentUs<125) {
            display(recording.duration);
            pause();
        }
    }

    private void pause() {
        timer.stop();
        playing=false;
        if (sound!=null) sound.stop();
        updateControls();
    }

    private void display(long us) {
        currentUs=us;
        internalSlider=true;
        try { position.setValue((int)(us/1000)); }
        finally { internalSlider=false; }
        time.setText(time(us)+" / "+time(recording.duration));
        if (debug!=null) debug.setTime(us);
        updateControls();
        loadFrame();
    }

    private void loadFrame() {
        int index=recording.frameAt(currentUs);
        if (closed || damaged || decoding || index==loaded) return;
        decoding=true;
        new SwingWorker<BufferedImage,Void>() {
            @Override protected BufferedImage doInBackground() throws IOException { return recording.frame(index); }
            @Override protected void done() {
                decoding=false;
                if (closed) return;
                try {
                    frame=get();
                    loaded=index;
                    preview.repaint();
                    loadFrame();
                } catch (ExecutionException ex) {
                    damaged=true;
                    pause();
                    error(ReplayWindow.this,ex.getCause());
                } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
        }.execute();
    }

    private void updateControls() {
        int index=recording.checkpointAt(currentUs);
        boolean canResume=index>=0 && recording.canResume(HZ.stack());
        resume.setEnabled(!busy && canResume);
        checkpoint.setText(canResume?t("Resume checkpoint at {0}",time(recording.point(index).us())):
            t("No resume checkpoint here. Open the recorded stack to resume."));
        play.setText(t(playing?"Pause":"Play"));
        play.setEnabled(!busy && !damaged);
        position.setEnabled(!busy);
        save.setEnabled(!busy);
        export.setEnabled(!busy && !damaged);
        exportGif.setEnabled(!busy && !damaged);
        for (JButton button:new JButton[]{rangeStart,rangeEnd}) button.setEnabled(!busy);
        rangeAll.setEnabled(!busy && (fromMs>=0 || toMs>=0));
        int from=exportFrom(), to=exportTo();
        range.setText(t("Export range: {0} – {1} ({2} s)",time(from*1000L),time(to*1000L),
            String.format(Locale.ROOT,"%.3f",(to-from)/1000.0)));
        close.setEnabled(!busy);
        progress.setVisible(busy);
        cancel.setVisible(exportJob!=null);
    }

    private void save() {
        pause();
        Path target=choose("Save Recording…","Recording.hzreplay","hzreplay");
        if (target==null) return;
        if (target.equals(recording.file) || Files.isDirectory(target)) {
            error(this,new IOException("Choose a different recording filename."));
            return;
        }
        boolean replace=Files.exists(target);
        if (replace && !replace(target)) return;
        work(()->{ recording.save(target,replace); return target; },
            file->JOptionPane.showMessageDialog(this,t("Recording saved to {0}",file)));
    }

    private void export() {
        pause();
        Path target=choose("Export MP4…","Recording.mp4","mp4");
        if (target==null) return;
        boolean replace=Files.exists(target);
        if (replace && !replace(target)) return;
        var options=new MovieExport.Options(recording.width+(recording.width&1),recording.height+(recording.height&1),
            CardRecording.FPS,exportFrom(),exportTo(),Color.WHITE.getRGB(),true);
        MovieExport.Job job=new MovieExport.Job();
        exportJob=job;
        cancel.setEnabled(true);
        work(()->{
            MovieExport.writeRecording(recording,options,target,replace,job,
                value->SwingUtilities.invokeLater(()->progress.setValue(value)));
            return target;
        },file->JOptionPane.showMessageDialog(this,t("Video saved to {0}",file)));
    }

    private int durationMs() { return (int)((recording.duration+999)/1000); }
    int exportFrom() { return fromMs<0?0:fromMs; }
    int exportTo() { return toMs<0?durationMs():toMs; }
    /** Marks the shown time as the export range's start or end. A start at or after the end (or an end at or before the
     *  start) lets the other side go back to the recording's own end (start). */
    private void setRange(boolean start) {
        pause();
        int ms=(int)Math.min(durationMs(),currentUs/1000);
        if (start) {
            if (ms>=durationMs()) { Toolkit.getDefaultToolkit().beep(); return; }
            fromMs=ms==0?-1:ms;
            if (toMs>=0 && toMs<=ms) toMs=-1;
        } else {
            if (ms<=0) { Toolkit.getDefaultToolkit().beep(); return; }
            toMs=ms>=durationMs()?-1:ms;
            if (fromMs>=0 && fromMs>=ms) fromMs=-1;
        }
        updateControls();
    }

    /** The recording's export range at its size as an animated GIF: how often it plays and its frame rate. */
    private void exportGif() {
        pause();
        JComboBox<String> plays=new JComboBox<>(new String[]{t("Loop forever"),t("Play once"),t("Play a set number of times")});
        JSpinner count=new JSpinner(new SpinnerNumberModel(3,2,65536,1));
        JSpinner fps=new JSpinner(new SpinnerNumberModel(15,1,CardRecording.FPS,1));
        plays.setName("replayGifPlays");
        count.setName("replayGifPlayCount");
        fps.setName("replayGifFps");
        count.setEnabled(false);
        plays.addActionListener(e->count.setEnabled(plays.getSelectedIndex()==2));
        JPanel settings=new JPanel(new GridLayout(0,2,8,6));
        settings.add(new JLabel(t("Repeat")));
        settings.add(plays);
        settings.add(new JLabel(t("Number of plays")));
        settings.add(count);
        settings.add(new JLabel(t("Frames per second")));
        settings.add(fps);
        if (JOptionPane.showConfirmDialog(this,settings,t("Export GIF…"),JOptionPane.OK_CANCEL_OPTION,JOptionPane.PLAIN_MESSAGE)
            !=JOptionPane.OK_OPTION) return;
        try { count.commitEdit(); fps.commitEdit(); }
        catch (java.text.ParseException ex) { error(this,new IOException("Choose a play count from 1 to 65536.")); return; }
        int times=switch (plays.getSelectedIndex()) { case 0 -> 0; case 1 -> 1; default -> ((Number)count.getValue()).intValue(); };
        var options=new MovieExport.GifOptions(recording.width,recording.height,((Number)fps.getValue()).intValue(),
            exportFrom(),exportTo(),Color.WHITE.getRGB(),times,false);
        Path target=choose("Export GIF…","Recording.gif","gif");
        if (target==null) return;
        boolean replace=Files.exists(target);
        if (replace && !replace(target)) return;
        MovieExport.Job job=new MovieExport.Job();
        exportJob=job;
        cancel.setEnabled(true);
        work(()->{
            MovieExport.writeRecordingGif(recording,options,target,replace,job,
                value->SwingUtilities.invokeLater(()->progress.setValue(value)));
            return target;
        },file->JOptionPane.showMessageDialog(this,t("GIF saved to {0}",file)));
    }

    private void resume() {
        pause();
        OStack source=HZ.stack();
        int index=recording.checkpointAt(currentUs);
        if (index<0 || !recording.canResume(source)) return;
        File original=StackBundle.host(source.file.getParentFile());
        String name=original.getName().replaceFirst("(?i)\\.hzb$","");
        Path target=choose("Resume Operations Here",name+"-Replay.hzb","hzb");
        if (target==null) return;
        if (Files.exists(target)) { error(this,new IOException("Choose a new stack outside the original stack folder.")); return; }
        work(()->{
            try (var state=recording.state(index)) {
                byte[] bytes=state.readNBytes(64*1024*1024+1);
                if (bytes.length>64*1024*1024) throw new IOException("The recording is damaged or unsupported.");
                ReplayCheckpoint.copyStack(recording,index,source,target);
                return bytes;
            }
        },state->{
            busy=true;
            branching=true;
            updateControls();
            TTalk.openReplayBranch(source,target.toString(),recording.point(index).card(),
                stack->ReplayCheckpoint.restore(stack,new java.io.ByteArrayInputStream(state)),
                failure->SwingUtilities.invokeLater(()->{
                    busy=false;
                    if (failure==null) close();
                    else {
                        branching=false;
                        updateControls();
                        error(this,failure);
                    }
                }));
        });
    }

    private boolean replace(Path path) {
        return JOptionPane.showConfirmDialog(this,t("Replace the existing file {0}?",path.getFileName()),
            t(TITLE),JOptionPane.YES_NO_OPTION,JOptionPane.WARNING_MESSAGE)==JOptionPane.YES_OPTION;
    }

    private Path choose(String title,String name,String extension) {
        JFileChooser chooser=new JFileChooser(FileSystemView.getFileSystemView().getDefaultDirectory());
        chooser.setDialogTitle(t(title));
        chooser.setFileFilter(new FileNameExtensionFilter(extension.toUpperCase(Locale.ROOT),extension));
        chooser.setSelectedFile(new File(chooser.getCurrentDirectory(),name));
        if (PCARD.showFileChooser(chooser,this,true,false)!=JFileChooser.APPROVE_OPTION) return null;
        Path path=chooser.getSelectedFile().toPath().toAbsolutePath().normalize();
        return path.toString().toLowerCase(Locale.ROOT).endsWith("."+extension)?path:
            path.resolveSibling(path.getFileName()+"."+extension);
    }

    private <T> void work(Callable<T> task,Consumer<T> success) {
        busy=true;
        progress.setValue(0);
        progress.setIndeterminate(exportJob==null);
        updateControls();
        new SwingWorker<T,Void>() {
            @Override protected T doInBackground() throws Exception { return task.call(); }
            @Override protected void done() {
                busy=false;
                exportJob=null;
                progress.setIndeterminate(false);
                updateControls();
                try { success.accept(get()); }
                catch (ExecutionException ex) {
                    if (!(ex.getCause() instanceof CancellationException)) error(ReplayWindow.this,ex.getCause());
                } catch (InterruptedException ex) { Thread.currentThread().interrupt(); }
            }
        }.execute();
    }

    private void close() {
        if (busy || closed) return;
        closed=true;
        timer.stop();
        if (sound!=null) {
            sound.close();
            ReplayMediaAudio.muteLive(null);
        }
        try { recording.close(); }
        catch (IOException ex) { System.err.println("[recording] "+ex); }
        dispose();
    }

    static String t(String text,Object... args) { return International.t(text,args); }
    static String time(long us) {
        long ms=us/1000;
        return String.format(Locale.ROOT,"%d:%02d.%03d",ms/60000,ms/1000%60,ms%1000);
    }
    static void error(Component parent,Throwable error) {
        String message=error.getMessage();
        if (message==null || message.isBlank()) message=error.getClass().getSimpleName();
        int newline=message.indexOf('\n');
        if (newline>=0) message=t(message.substring(0,newline))+message.substring(newline);
        else message=t(message);
        JOptionPane.showMessageDialog(parent,message,t(TITLE),JOptionPane.ERROR_MESSAGE);
    }
}
