import java.awt.EventQueue;
import java.awt.Graphics2D;
import java.awt.SecondaryLoop;
import java.awt.Toolkit;
import java.awt.image.BufferedImage;
import java.util.List;
import java.util.concurrent.CountDownLatch;
import java.util.function.BooleanSupplier;
import java.util.function.Consumer;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Presents successive complete images without blocking the EDT between frames. */
final class SwingLiveTransition {
    static boolean play(OStack stack,List<CardVisualEffect> effects) {
        MyPanel pane=PCARD.pc==null?null:PCARD.pc.mainPane;
        if (stack==null || stack.animations.transitionSource()==null || pane==null) return false;
        List<CardVisualEffect> queue=effects.stream().map(stage->stage.withSpeed(VEffect.playSpeed(stage.speed()))).toList();
        await(done->startLive(stack,pane,queue,done));
        return true;
    }

    static void playFrozen(OStack stack,CardVisualEffect stage,boolean finish) {
        MyPanel pane=PCARD.pc==null?null:PCARD.pc.mainPane;
        if (stack==null || pane==null) { HZ.lockedScreen=false; return; }
        await(done->startFrozen(stack,pane,stage.withSpeed(VEffect.playSpeed(stage.speed())),finish,done));
    }

    private static void await(Consumer<Runnable> start) {
        if (SwingUtilities.isEventDispatchThread()) {
            EventQueue events=Toolkit.getDefaultToolkit().getSystemEventQueue();
            SecondaryLoop loop=events.createSecondaryLoop();
            SwingUtilities.invokeLater(()->start.accept(loop::exit));
            loop.enter();
        } else {
            CountDownLatch done=new CountDownLatch(1);
            SwingUtilities.invokeLater(()->start.accept(done::countDown));
            boolean interrupted=false;
            for (;;) {
                try { done.await(); break; }
                catch(InterruptedException e) { interrupted=true; TTalk.requestUserAbort(); }
            }
            if (interrupted) Thread.currentThread().interrupt();
        }
    }

    private static void startLive(OStack stack,MyPanel pane,List<CardVisualEffect> effects,Runnable done) {
        try {
            VEffect.lazyLock=false;
            CardWindow68k.cardCopied();
            PCARD.runDeferred();
            LiveCardTransition transition=new LiveCardTransition(stack,effects,Platform.get().nanoTime());
            int w=stack.width,h=stack.height;
            BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            // (opaque, as the window: names get its subpixel smoothing only there)
            SwingMediaGfx source=new SwingMediaGfx(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)).asCardWindow();
            SwingMediaGfx target=new SwingMediaGfx(new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB)).asCardWindow();
            SwingMediaGfx display=new SwingMediaGfx(image);
            animate(pane,image,transition::valid,
                ()->transition.frame(source,target,display,Platform.get().nanoTime()),transition::interrupt,()->{
                    source.dispose(); target.dispose(); display.dispose();
                    exit(stack,pane,null,done);
                });
        } catch (RuntimeException failure) {
            exit(stack,pane,null,done);
            throw failure;
        }
    }

    private static void startFrozen(OStack stack,MyPanel pane,CardVisualEffect stage,boolean finish,Runnable done) {
        try {
            VEffect.captureBeforeChange();
            if (VEffect.oldoff==null) VEffect.setOldOff();
            BufferedImage previous=VEffect.oldoff;
            if (finish) CardWindow68k.cardCopied();
            VEffect.lazyLock=false;
            PCARD.runDeferred();
            HZ.lockedScreen=true;
            int w=stack.width,h=stack.height, paneWidth=pane.getWidth(),paneHeight=pane.getHeight();
            if (w<=0 || h<=0 || (long)w*h>FrameAnimation.MAX_PIXELS || previous==null
                    || paneWidth==0 || paneHeight==0) {
                exit(stack,pane,null,done);
                return;
            }
            BufferedImage next=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            Graphics2D graphics=next.createGraphics();
            try {
                graphics.scale((double)w/paneWidth,(double)h/paneHeight);
                VEffect.paintCurrentPanel(graphics);
            } finally { graphics.dispose(); }
            BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            Graphics2D resized=image.createGraphics();
            try {
                resized.setColor(java.awt.Color.WHITE);
                resized.fillRect(0,0,w,h);
                resized.scale((double)w/paneWidth,(double)h/paneHeight);
                resized.drawImage(previous,0,0,null);
            } finally { resized.dispose(); }

            int[] old=image.getRGB(0,0,w,h,null,0,w), target=next.getRGB(0,0,w,h,null,0,w), output=new int[w*h];
            long start=Platform.get().nanoTime(), duration=Math.max(1,stage.durationMillis())*1_000_000;
            OCard card=stack.curCard;
            animate(pane,image,()->HZ.stack()==stack && stack.curCard==card && stack.width==w && stack.height==h,()->{
                long elapsed=Platform.get().nanoTime()-start;
                if (elapsed>=duration) image.setRGB(0,0,w,h,target,0,w);
                else {
                    stage.pixelFrame(stack,old,target,output,w,h,elapsed/1_000_000_000.0,(double)elapsed/duration);
                    image.setRGB(0,0,w,h,output,0,w);
                }
                return elapsed>=duration;
            },()->{},()->exit(stack,pane,finish?null:atSize(next,paneWidth,paneHeight),done));
        } catch (RuntimeException failure) {
            exit(stack,pane,null,done);
            throw failure;
        }
    }

    private static BufferedImage atSize(BufferedImage image,int width,int height) {
        if (image.getWidth()==width && image.getHeight()==height) return image;
        BufferedImage resized=new BufferedImage(width,height,BufferedImage.TYPE_INT_RGB);
        Graphics2D g=resized.createGraphics();
        try { g.drawImage(image,0,0,width,height,null); }
        finally { g.dispose(); }
        return resized;
    }

    private static void animate(MyPanel pane,BufferedImage image,BooleanSupplier valid,BooleanSupplier frame,
            Runnable interrupted,Runnable onFinish) {
        Timer timer=new Timer(16,null);
        timer.addActionListener(e->{
            boolean finish=true;
            try {
                if (!valid.getAsBoolean() || !pane.isShowing()) return;
                if (TTalk.stop) { interrupted.run(); return; }
                finish=frame.getAsBoolean();
                pane.liveTransitionFrame=image;
                pane.paintImmediately(0,0,pane.getWidth(),pane.getHeight());
            } catch (RuntimeException failure) {
                finish=true;
                throw failure;
            } finally {
                if (finish) {
                    timer.stop();
                    onFinish.run();
                }
            }
        });
        timer.setInitialDelay(0);
        timer.start();
    }

    private static void exit(OStack stack,MyPanel pane,BufferedImage hold,Runnable done) {
        try {
            pane.liveTransitionFrame=null;
            HostFieldLook.forget();
            if (HZ.stack()==stack) {
                HZ.lockedScreen=hold!=null;
                VEffect.oldoff=hold;
                pane.revalidate();
                AnimationDesktop.changed(stack);
                pane.repaint();
            }
        } finally { done.run(); }
    }
}
