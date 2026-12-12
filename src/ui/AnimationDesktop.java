import java.awt.Component;
import javax.swing.SwingUtilities;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.locks.LockSupport;

/** EDT-only presentation updates. Moving a Swing component does not alter its saved model coordinates. */
final class AnimationDesktop {
    /** Frames while timelines run: one at each refresh of the card window's screen (DisplayRate: 60, 120, 144 Hz…), paced on
     *  its own thread with nanosecond deadlines (a Swing Timer counts whole milliseconds: 16 ms gave 62.5 frames a second,
     *  beating against a 60 Hz screen, and no more on a faster one). A frame the EDT has not run yet is not asked for again. */
    private static volatile boolean running;
    private static Thread pacer;
    private static final AtomicBoolean frameQueued=new AtomicBoolean();
    /** A changed() for built parts is on its way to the EDT. Checked on the calling thread: a go builds every button from
     *  the script thread, and asking per button posted two EDT tasks each (~10 per card in HCspdmetor0.1, two thirds of the
     *  EDT tasks a go makes; on Windows every one of them costs a thread wake-up). */
    private static final AtomicBoolean rebuildQueued=new AtomicBoolean();
    private static boolean timelineShown;
    /** Parts were built while the screen was locked (go): the first frame after the unlock does what changed() would. */
    private static volatile boolean builtWhileLocked;
    static void built(OStack stack){
        //locked (a go rebuilding the card): changed() could only start the frames, update() waits for the unlock
        if(HZ.lockedScreen&&!SwingUtilities.isEventDispatchThread()){builtWhileLocked=true;start();return;}
        if(!rebuildQueued.compareAndSet(false,true))return;
        SwingUtilities.invokeLater(()->{rebuildQueued.set(false);changed(stack);});
    }
    static void changed(OStack stack){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->changed(stack));return;}
        if(stack!=HZ.stack())return;
        update(stack);
        if(!HZ.lockedScreen&&PCARD.pc!=null&&PCARD.pc.mainPane!=null)PCARD.pc.mainPane.repaint();
        start();
    }
    private static synchronized void start(){
        running=true;
        if(pacer!=null&&pacer.isAlive())return;
        pacer=new Thread(AnimationDesktop::pace,"Card animation frames");
        pacer.setDaemon(true);pacer.setPriority(Thread.NORM_PRIORITY+1);pacer.start();
    }
    private static void stop(){running=false;}
    private static void pace(){
        long due=System.nanoTime();
        while(running){
            long period=DisplayRate.periodNanos();
            due+=period;
            long now=System.nanoTime();
            if(due<now)due=now+period-((now-due)%period); // late (the machine was busy): the next refresh, no catching up
            while(running&&(now=System.nanoTime())<due)LockSupport.parkNanos(due-now);
            if(!running)break;
            if(frameQueued.compareAndSet(false,true))SwingUtilities.invokeLater(()->{frameQueued.set(false);if(running)pulse();});
        }
    }
    private static void pulse(){
        OStack st=HZ.stack();
        if(st==null||st.curCard==null){stop();return;}
        if(st.animations.transitionSource()!=null)return;
        if(builtWhileLocked){
            if(HZ.lockedScreen)return; //keep the frames going until the unlock
            builtWhileLocked=false;
            if(st!=HZ.stack())return;
            update(st);
            if(PCARD.pc!=null&&PCARD.pc.mainPane!=null)PCARD.pc.mainPane.repaint();
        }
        boolean running=st.animations.tick();update(st);
        if(Scene3DPart.animateTick())running=true; //3D models playing an animation (their scene parts drawn again)
        if(running&&!HZ.lockedScreen&&PCARD.pc!=null&&PCARD.pc.mainPane!=null)PCARD.pc.mainPane.repaint();
        if(!running&&!st.animations.showsRunning()){stop();EffectsPainter.releaseBatch();}
    }
    private static void update(OStack st){
        OCard cd=st.curCard; //read once: the script thread may close the stack (curCard null) while this frame is made
        if(cd==null||HZ.lockedScreen)return;
        st.animations.paintFrame(()->updateParts(st,cd));
    }
    private static void updateParts(OStack st,OCard cd){
        boolean timeline = st.animations.hasTimelinePose(cd);
        if (timeline) TimelineMouse.install();
        for (OCardBase owner : new OCardBase[]{cd.bg,cd}) {
            if (owner == null) continue;
            for (OObject part : owner.stacking()) {
                Component c = component(part);
                if (c == null) continue;
                if (part instanceof OButton b && b.style<8 && c instanceof MyButton button) {
                    AnimationSession.Pose legacy = st.animations.legacyPose(b,cd);
                    button.presentationLocation(b.left+legacy.dx,b.top+legacy.dy);
                }
                if (timeline || timelineShown) {
                    AnimationSession.Pose pose = st.animations.pose(part,cd);
                    boolean visible = pose.visible;
                    if (c.isVisible()!=visible) c.setVisible(visible);
                    // an ICON track: the view shows the timeline's icon (the button keeps its own), and its own again after
                    if (part instanceof OButton b && b.timelineIcon!=pose.icon) {
                        b.timelineIcon = pose.icon;
                        PartViews.iconOnView(b, b.icon, true);
                        c.repaint();
                    }
                    if (part instanceof OButton b && b.popupNameLabel!=null) b.popupNameLabel.setVisible(visible && b.showName);
                }
            }
        }
        timelineShown = timeline;
    }
    static Component component(OObject part) {
        if (part instanceof OButton b) return b.getComponent();
        if (part instanceof OField f) return f.getComponent();
        if (part instanceof OShape s) return s.view;
        return null;
    }
    /**
     * Swing moves P0 buttons physically. Remove that offset before applying the combined drawing transform. No card, or one
     * whose stack was closed while the frame was painted (OCardBase.clean): the part as it lies, without a pose
     */
    static java.awt.geom.AffineTransform drawingTransform(OObject part,OCard card) {
        OStack st = card==null ? null : card.stack;
        java.awt.geom.AffineTransform result;
        if (st == null) result = new java.awt.geom.AffineTransform();
        else {
            PartTransform t = st.animations.pose(part,card).transform;
            double density = Host.get().scale();
            result = new java.awt.geom.AffineTransform(t.a(),t.b(),t.c(),t.d(),t.x()*density,t.y()*density);
        }
        if (part instanceof OButton b && b.style<8 && b.btn!=null) {
            result.translate(Host.get().toPhysical(b.left)-b.btn.getX(),Host.get().toPhysical(b.top)-b.btn.getY());
        }
        return result;
    }
    static float localOpacity(OObject part) {
        OStack st=HZ.stack();OCard cd=st==null?null:st.curCard; //(read once, as update does)
        return cd==null?1:st.animations.localOpacity(part,cd);
    }
    static float opacity(OObject part){
        OStack st=HZ.stack();OCard cd=st==null?null:st.curCard;
        return cd==null?1:st.animations.pose(part,cd).alpha;
    }
}
