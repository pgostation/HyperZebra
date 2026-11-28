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
    private static boolean rebuildQueued;
    private static boolean timelineShown;
    static void built(OStack stack){
        if(!SwingUtilities.isEventDispatchThread()){SwingUtilities.invokeLater(()->built(stack));return;}
        if(rebuildQueued)return;rebuildQueued=true;
        SwingUtilities.invokeLater(()->{rebuildQueued=false;changed(stack);});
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
        boolean running=st.animations.tick();update(st);
        if(running&&!HZ.lockedScreen&&PCARD.pc!=null&&PCARD.pc.mainPane!=null)PCARD.pc.mainPane.repaint();
        if(!running&&!st.animations.showsRunning()){stop();EffectsPainter.releaseBatch();}
    }
    private static void update(OStack st){
        if(st.curCard==null||HZ.lockedScreen)return;
        st.animations.paintFrame(()->updateParts(st));
    }
    private static void updateParts(OStack st){
        boolean timeline = st.animations.hasTimelinePose(st.curCard);
        if (timeline) TimelineMouse.install();
        for (OCardBase owner : new OCardBase[]{st.curCard.bg,st.curCard}) {
            if (owner == null) continue;
            for (OObject part : owner.stacking()) {
                Component c = component(part);
                if (c == null) continue;
                if (part instanceof OButton b && b.style<8 && c instanceof MyButton button) {
                    AnimationSession.Pose legacy = st.animations.legacyPose(b,st.curCard);
                    button.presentationLocation(b.left+legacy.dx,b.top+legacy.dy);
                }
                if (timeline || timelineShown) {
                    boolean visible = st.animations.pose(part,st.curCard).visible;
                    if (c.isVisible()!=visible) c.setVisible(visible);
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
    /** Swing moves P0 buttons physically. Remove that offset before applying the combined drawing transform. */
    static java.awt.geom.AffineTransform drawingTransform(OObject part,OCard card) {
        PartTransform t = card.stack.animations.pose(part,card).transform;
        double density = Host.get().scale();
        java.awt.geom.AffineTransform result = new java.awt.geom.AffineTransform(t.a(),t.b(),t.c(),t.d(),t.x()*density,t.y()*density);
        if (part instanceof OButton b && b.style<8 && b.btn!=null) {
            result.translate(Host.get().toPhysical(b.left)-b.btn.getX(),Host.get().toPhysical(b.top)-b.btn.getY());
        }
        return result;
    }
    static float localOpacity(OObject part) {
        OStack st=HZ.stack();
        return st==null||st.curCard==null?1:st.animations.localOpacity(part,st.curCard);
    }
    static float opacity(OObject part){
        OStack st=HZ.stack();return st==null||st.curCard==null?1:st.animations.pose(part,st.curCard).alpha;
    }
}
