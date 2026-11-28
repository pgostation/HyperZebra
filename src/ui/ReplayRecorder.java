import java.awt.*;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.File;
import java.io.IOException;
import java.util.Arrays;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.concurrent.atomic.AtomicReference;
import javax.swing.*;

/** Capture the card and its Picture windows, sampled at up to 30 frames per second. */
final class ReplayRecorder {
    private static volatile ReplayRecorder active;
    private static boolean opening;
    private static Controls controls;
    private static boolean recordCursor=true;
    /** Keep a debug trace: each message's path and handlers, CPU and memory (ReplayTrace) */
    private static boolean recordTrace=true;
    private final OStack stack;
    private final MyPanel canvas;
    private final int width,height;
    private final CardRecording.Builder take;
    private final ReplayMediaAudio media;
    private final ReplayCheckpoint checkpoints=new ReplayCheckpoint();
    private final long start;
    private final ReplayTrace.Recorder trace;
    private long lastSampleUs=-ReplayTrace.SAMPLE_US;
    private final ExecutorService worker=Executors.newSingleThreadExecutor(r->{
        Thread thread=new Thread(r,"Card recorder");
        thread.setDaemon(true);
        return thread;
    });
    private final AtomicInteger pendingFrames=new AtomicInteger();
    private final AtomicReference<Exception> failure=new AtomicReference<>();
    private final Timer timer;
    private final JLabel elapsed;
    private BufferedImage scratch;
    private int[] previous;
    private CardRecording.Viewport previousView;
    private long lastFrameUs=-1,lastCheckpointUs=-250_000;
    private boolean checkpointPending;
    private volatile boolean finishing;
    private final boolean resumable;

    private ReplayRecorder(OStack stack,JLabel elapsed) throws IOException {
        this.stack=stack;
        this.elapsed=elapsed;
        canvas=PCARD.pc.mainPane;
        width=stack.width;
        height=stack.height;
        resumable=CardRecording.allowsCheckpoints(stack);
        take=new CardRecording.Builder(CardRecording.sourceOf(stack),stack.width,stack.height);
        timer=new Timer(1000/CardRecording.FPS,e->sample(null));
        timer.setCoalesce(true);
        start=System.nanoTime();
        media=ReplayMediaAudio.begin(stack,start,take.directory);
        trace=recordTrace?ReplayTrace.begin(start):null;
    }

    static void showControls() {
        SwingUtilities.invokeLater(()->{
            OStack stack=HZ.stack();
            if (!hasCard(stack)) return;
            if (controls==null) controls=new Controls();
            controls.setVisible(true);
            controls.toFront();
        });
    }

    private static boolean canRecordOpening() { return active==null && !opening; }

    /** A user-selected stack, with the request scoped to this open even if loading fails or is cancelled. */
    static void openStack(File file,boolean newWindow) {
        PCARD.runOnEDT(()->{
            if (!canRecordOpening()) return;
            if (!(file.isDirectory() && TTalk.isStackCandidate(file) || file.isFile() &&
                    (StackBundle.isPacked(file) || OStack.looksLikeHyperCardStack(file.getPath()) ||
                     OStack.stackFileType(file.getPath()) || ZipExpander.isZip(file) ||
                     file.getName().toLowerCase(java.util.Locale.ROOT).endsWith(".xml")))) {
                ReplayWindow.error(PCARD.pc,new xTalkException("Cannot open stack: {0}",file.getName()));
                return;
            }
            opening=true;
            if (controls!=null) controls.updateButtons();
            Sandbox.trust(file);
            TTalk.openStackForRecording(file,newWindow,stack->PCARD.runOnEDT(()->start(stack)),
                failure->SwingUtilities.invokeLater(()->{
                    opening=false;
                    if (controls!=null) controls.updateButtons();
                    if (failure!=null) ReplayWindow.error(PCARD.pc,failure);
                }));
        });
    }

    private static boolean hasCard(OStack stack) { return stack!=null && stack.file!=null && stack.curCard!=null; }

    private static void start(OStack stack) {
        if (active!=null || !hasCard(stack)) return;
        if (controls==null) controls=new Controls();
        try {
            // The first capture can run before Swing's queued resize after opening the card window.
            PCARD.pc.validate();
            active=new ReplayRecorder(stack,controls.elapsed);
            controls.updateButtons();
            controls.place();
            active.sample(null);
            if (!active.finishing) active.timer.start();
            controls.setVisible(true);
            // Return focus to the card. The modeless controls remain available.
            PCARD.pc.toFront();
        } catch (IOException ex) { ReplayWindow.error(controls,ex); }
    }

    private static final class Controls extends JDialog {
        final JLabel elapsed=new JLabel(ReplayWindow.time(0));
        final JButton record=new JButton();
        final JButton open=new JButton(ReplayWindow.t("Open and Record Stack…"));

        Controls() {
            super(PCARD.pc,ReplayWindow.t("Record Stack…"),false);
            JCheckBox cursor=new JCheckBox(ReplayWindow.t("Record Mouse Cursor"),recordCursor);
            cursor.setName("replayRecordCursor");
            cursor.addActionListener(e->recordCursor=cursor.isSelected());
            JCheckBox debug=new JCheckBox(ReplayWindow.t("Record Messages, CPU and Memory"),recordTrace);
            debug.setName("replayRecordTrace");
            debug.setToolTipText(ReplayWindow.t("For debugging: message paths, CPU and memory"));
            debug.addActionListener(e->recordTrace=debug.isSelected());
            record.setName("replayRecordStop");
            record.addActionListener(e->{
                if (active!=null) active.stop();
                else start(HZ.stack());
            });
            open.setName("replayOpenAndRecord");
            open.addActionListener(e->GMenuBrowse.openStackDialog(this,true));
            setDefaultCloseOperation(DO_NOTHING_ON_CLOSE);
            addWindowListener(new java.awt.event.WindowAdapter() {
                @Override public void windowClosing(java.awt.event.WindowEvent e) {
                    if (active!=null) active.stop();
                    else if (!opening) closeControls();
                }
            });
            JPanel body=new JPanel(new FlowLayout());
            body.add(cursor);
            body.add(debug);
            body.add(elapsed);
            body.add(record);
            body.add(open);
            setContentPane(body);
            RecordedCursor.prepare();
            updateButtons();
            place();
        }

        void updateButtons() {
            record.setText(active==null?ReplayWindow.t("Record"):ReplayWindow.t("Stop Recording"));
            record.setEnabled(active==null?!opening:!active.finishing);
            if (active==null || !active.finishing) pack();
            open.setEnabled(canRecordOpening());
        }

        void place() {
            Rectangle bounds=PCARD.pc.getGraphicsConfiguration().getBounds();
            int x=Math.max(bounds.x,Math.min(PCARD.pc.getX(),bounds.x+bounds.width-getWidth()));
            int y=PCARD.pc.getY()+PCARD.pc.getHeight();
            if (y+getHeight()>bounds.y+bounds.height) y=Math.max(bounds.y,PCARD.pc.getY()-getHeight());
            setLocation(x,y);
        }
    }

    private static void closeControls() {
        if (controls!=null) controls.dispose();
        controls=null;
    }

    private long now() { return Math.min(CardRecording.MAX_US,(System.nanoTime()-start)/1000); }

    /** A frame presented by a classic transition while it has the EDT to itself. */
    static void transitionFrame(BufferedImage frame) {
        if (active!=null && SwingUtilities.isEventDispatchThread()) active.sample(frame);
    }
    static boolean recordingTransition() { return active!=null && !active.finishing && SwingUtilities.isEventDispatchThread(); }

    private void sample(BufferedImage presented) {
        if (finishing) return;
        try {
            if (failure.get()!=null || HZ.stack()!=stack || stack.curCard==null || stack.width!=width
                    || stack.height!=height) { stop(); return; }
            long time=now();
            if (time>=CardRecording.MAX_US) { stop(); return; }
            if (time-lastCheckpointUs>=250_000 && !checkpointPending && resumable && TTalk.idle && !HZ.lockedScreen)
                checkpoint(time);
            if ((lastFrameUs<0 || time-lastFrameUs>=CardRecording.FRAME_INTERVAL_US) && pendingFrames.get()<4
                    && canvas.getWidth()>0 && canvas.getHeight()>0 && !HZ.capturingEffect) {
                lastFrameUs=time;
                draw(time,presented);
            }
            if (trace!=null && time-lastSampleUs>=ReplayTrace.SAMPLE_US) {
                lastSampleUs=time;
                trace.sample();
            }
            elapsed.setText(ReplayWindow.time(time));
        } catch (RuntimeException ex) {
            failure.compareAndSet(null,ex);
            stop();
        }
    }


    private void draw(long time,BufferedImage presented) {
        var pictures=new ReplayPictureWindows(stack,canvas,width,height);
        var view=pictures.view;
        if (scratch==null || scratch.getWidth()!=view.width() || scratch.getHeight()!=view.height()) {
            scratch=new BufferedImage(view.width(),view.height(),BufferedImage.TYPE_INT_RGB);
        }
        BufferedImage image=scratch;
        var graphics=image.createGraphics();
        try {
            graphics.setColor(CardRecording.SCENE_BACKGROUND);
            graphics.fillRect(0,0,view.width(),view.height());
            graphics.scale(view.scaleX(),view.scaleY());
            graphics.translate(-view.bounds().x,-view.bounds().y);
            paintCard(graphics,presented);
            pictures.paint(graphics);
            if (recordCursor && !pictures.paintCursor(graphics) && canvas.isShowing()) {
                graphics.scale(width/(double)canvas.getWidth(),height/(double)canvas.getHeight());
                RecordedCursor.paint(graphics,canvas);
            }
        } finally { graphics.dispose(); }
        int[] pixels=((DataBufferInt)image.getRaster().getDataBuffer()).getData();
        if (view.equals(previousView) && Arrays.equals(previous,pixels)) return;
        previousView=view;
        previous=pixels;
        scratch=null;
        pendingFrames.incrementAndGet();
        worker.execute(()->{
            try { if (failure.get()==null) take.frame(time,image,view); }
            catch (Exception ex) { failure.compareAndSet(null,ex); }
            finally { pendingFrames.decrementAndGet(); }
        });
    }

    private void paintCard(Graphics2D graphics,BufferedImage presented) {
        var g=(Graphics2D)graphics.create();
        try {
            g.clipRect(0,0,width,height);
            g.setColor(Color.WHITE);
            g.fillRect(0,0,width,height);
            if (presented!=null) {
                g.drawImage(presented,0,0,width,height,null);
                return;
            }
            g.scale(width/(double)canvas.getWidth(),height/(double)canvas.getHeight());
            var manager=RepaintManager.currentManager(canvas);
            boolean buffered=manager.isDoubleBufferingEnabled();
            manager.setDoubleBufferingEnabled(false);
            try { canvas.paint(g); }
            finally { manager.setDoubleBufferingEnabled(buffered); }
        } finally { g.dispose(); }
    }

    private void checkpoint(long time) {
        checkpointPending=true;
        lastCheckpointUs=time;
        TTalk.runOnScriptThread(()->{
            if (finishing || HZ.stack()!=stack || stack.curCard==null || HZ.lockedScreen
                    || !CardRecording.allowsCheckpoints(stack)) {
                SwingUtilities.invokeLater(()->checkpointPending=false);
                return;
            }
            try {
                long at=now();
                int card=stack.curCard.id;
                byte[] xml=StackXml.snapshot(stack), state=checkpoints.capture(stack);
                SwingUtilities.invokeLater(()->{
                    checkpointPending=false;
                    if (!finishing) worker.execute(()->{
                        try { if (failure.get()==null) take.checkpoint(at,card,xml,state); }
                        catch (IOException ex) { failure.compareAndSet(null,ex); }
                    });
                });
            } catch (Exception ex) {
                SwingUtilities.invokeLater(()->checkpointPending=false);
                System.err.println("[recording] could not capture checkpoint: "+ex);
            }
        },true);
    }

    private void stop() {
        if (finishing) return;
        finishing=true;
        timer.stop();
        long duration=Math.max(1,now());
        ReplayMediaAudio.stop(media,duration);
        ReplayTrace traced=trace==null?null:trace.end(duration);
        if (controls!=null) {
            controls.getContentPane().setEnabled(false);
            for (Component item:controls.getContentPane().getComponents()) item.setEnabled(false);
        }
        worker.execute(()->{
            CardRecording recording=null;
            Exception problem=failure.get();
            try {
                if (problem==null && traced!=null) take.trace(traced);
                if (problem==null) recording=take.finish(duration,media);
            }
            catch (Exception ex) { problem=ex; }
            if (problem!=null) {
                try { take.close(); }
                catch (IOException ex) { problem.addSuppressed(ex); }
            }
            CardRecording result=recording;
            Exception error=problem;
            SwingUtilities.invokeLater(()->{
                active=null;
                closeControls();
                if (error==null) ReplayWindow.show(result);
                else ReplayWindow.error(PCARD.pc,error);
            });
        });
        worker.shutdown();
    }

}
