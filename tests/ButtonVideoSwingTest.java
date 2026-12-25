import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.concurrent.atomic.AtomicBoolean;
import javax.swing.*;

/** Apply a real MP4 in the inspector, then exercise Swing compositing and card reconstruction. */
public class ButtonVideoSwingTest {
    static PCARD frame;static OStack stack;static OCard card;static OButton button;static ButtonMediaDialog dialog;
    interface Work {void run()throws Exception;}
    static void on(Work work)throws Exception{SwingUtilities.invokeAndWait(()->{try{work.run();}catch(Exception e){throw new RuntimeException(e);}});}
    static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
    static Component field(String name){Component c=GifAnimationSwingTest.find(dialog,name);check(c!=null,"inspector field "+name);return c;}
    static void await(java.util.function.BooleanSupplier condition,String message)throws Exception{
        long end=System.nanoTime()+10_000_000_000L;AtomicBoolean ready=new AtomicBoolean();
        while(!ready.get()&&System.nanoTime()<end){on(()->ready.set(condition.getAsBoolean()));if(!ready.get())Thread.sleep(20);}
        check(ready.get(),message);
    }
    public static void main(String[] args)throws Exception{
        System.setProperty("hz.video.noAudio","true");Path folder=Files.createTempDirectory("video-swing");java.io.File source=folder.resolve("fixture.mp4").toFile();ButtonVideoTest.fixture(source,3);
        if(ButtonVideoTools.nativeHelper()!=null)ButtonVideoTest.disableFFmpeg(folder);
        try{
            on(()->{
                UiHost.set(new SwingUiHost());Host.set(new SwingHost());Platform.set(new JdkPlatform());
                frame=PCARD.pc=new PCARD();HZ.setIntl(new International("ja"));frame.intl=HZ.intl();frame.setJMenuBar(new JMenuBar());
                stack=new OStack(frame);HZ.setStack(stack);stack.createdByVersion="3.0";stack.scriptList=new java.util.ArrayList<>();stack.width=240;stack.height=150;stack.file=folder.resolve("_stack.xml").toFile();
                card=AuthoringUndoTest.setup(stack);stack.cdCacheList.add(card);stack.cardIdList.add(card.id);card.bitmapName="";card.bg.bitmapName="";
                frame.toolbar=new GToolBar(frame);button=new OButton(card,1);button.name="Movie";button.style=1;button.showName=false;button.left=10;button.top=10;button.width=160;button.height=90;AuthoringUndoTest.add(card,button);
                frame.mainPane=new MyPanel(frame);frame.mainPane.setLayout(null);frame.mainPane.setBackground(Color.WHITE);frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(240),Host.get().toPhysical(150)));frame.add(frame.mainPane);frame.pack();frame.setVisible(true);OCard.reloadCurrentCard();
                IconTypeEditor icons=GifAnimationSwingTest.openIcons(frame,button);
                dialog=GifAnimationSwingTest.chooseMedia(icons,source);
                check(((JLabel)field("mediaType")).getText().startsWith("MP4"),"media kind read from the file");((JRadioButton)field("mediaStartScript")).setSelected(true);
                ((JSpinner)field("mediaVolume")).setValue(30);((JCheckBox)field("mediaMuted")).setSelected(true);((JSpinner)field("mediaIn")).setValue(200L);((JSpinner)field("mediaOut")).setValue(1800L);
                ((JCheckBox)field("mediaKey")).setSelected(true);((JSpinner)field("mediaTolerance")).setValue(18);((JSpinner)field("mediaFeather")).setValue(10);((JButton)field("mediaApply")).doClick();
                check(!field("mediaScale").isEnabled()&&!field("mediaRemove").isEnabled(),"import locks draft settings");
            });
            await(()->button.media.video()&&field("mediaApply").isEnabled(),"MP4 import applies asynchronously");
            await(()->stack.animations.mediaState(button,card).equals("paused"),"Swing decoder has a first frame");
            on(()->{
                ButtonMedia m=button.media;check(m.volume==30&&m.muted&&m.inMs==200&&m.outMs==1800&&m.poster>0&&m.key.enabled,"all MP4 authoring settings applied");
                BufferedImage shown=VisualEffectsTest.desktop(frame);int green=GifAnimationSwingTest.pixel(shown,90,80),red=GifAnimationSwingTest.pixel(shown,35,35);
                check(green==0xffffffff&&(red>>>16&255)>220&&(red&255)<40,"actual Swing button keys green and keeps actor");
                stack.animations.seek(button,card,1000000);AnimationDesktop.changed(stack);
            });
            await(()->stack.animations.mediaState(button,card).equals("paused"),"Swing seek completes");
            on(()->{
                BufferedImage shown=VisualEffectsTest.desktop(frame);check((GifAnimationSwingTest.pixel(shown,130,40)&255)>220,"later movie frame painted");
                String xml=GifAnimationTest.xml(button);stack.animations.tweenOpacity(button,card,.5f);AnimationDesktop.changed(stack);OCard.reloadCurrentCard();AnimationDesktop.changed(stack);
                int faded=GifAnimationSwingTest.pixel(VisualEffectsTest.desktop(frame),35,35);check((faded&255)>100&&(faded&255)<160,"Swing media uses ordinary button opacity");check(xml.equals(GifAnimationTest.xml(button)),"runtime opacity and video time are not saved");
                String out=System.getProperty("out");if(out!=null){Path output=Path.of(out);Files.createDirectories(output);Container panel=dialog.getContentPane();BufferedImage image=new BufferedImage(panel.getWidth(),panel.getHeight(),2);Graphics2D g=image.createGraphics();panel.paint(g);g.dispose();javax.imageio.ImageIO.write(image,"png",output.resolve("video-dialog.png").toFile());}
            });
            on(()->{
                // the controller bar: drawn along the bottom 16 pixels, its play box plays, its track seeks, and it is saved
                stack.animations.tweenOpacity(button,card,1f);ButtonMedia m=button.media;
                button.media=new ButtonMedia(m.resource,m.uri,m.fit,m.start,m.repeat,m.kind,m.videoWidth,m.videoHeight,m.videoDurationMs,m.audio,m.volume,m.muted,m.inMs,m.outMs,m.poster,m.key,true);
                OCard.reloadCurrentCard();AnimationDesktop.changed(stack);
                BufferedImage withBar=VisualEffectsTest.desktop(frame);String out=System.getProperty("out");if(out!=null)javax.imageio.ImageIO.write(withBar,"png",Path.of(out).resolve("video-controller.png").toFile());
                int bar=GifAnimationSwingTest.pixel(withBar,150,86);check((bar&0xffffff)==0xdddddd,"controller bar drawn: "+Integer.toHexString(bar));
                check(GifAnimationTest.xml(button).contains("controller=\"true\""),"controller saved");
                check(!stack.animations.controllerClick(button,card,80,40),"a click on the picture is not the controller's");
                check(stack.animations.controllerClick(button,card,8,82),"play box takes the click");
            });
            await(()->stack.animations.mediaState(button,card).equals("playing"),"controller play box plays");
            on(()->{check(stack.animations.controllerClick(button,card,8,82),"play box pauses");
                int[] t=CardRenderer.controllerTrack(button.width);check(stack.animations.controllerClick(button,card,t[0]+t[1]/2,82),"track takes the click");});
            await(()->!stack.animations.mediaState(button,card).equals("playing")&&Math.abs(stack.animations.mediaTime(button,card)-button.media.spanUs()/2)<200000,"controller track seeks to the middle");
            on(()->{
                IconTypeEditor icons=(IconTypeEditor)dialog.getOwner();
                var png=folder.resolve("another-icon.png").toFile();
                javax.imageio.ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_ARGB),"png",png);
                check(icons.addPictureFile(png)!=Integer.MIN_VALUE&&icons.session.save(),"save another icon from the same resource session");
                check(stack.rsrc.getResource1(button.media.resource,"VIDE")!=null&&stack.rsrc.getResource1(button.media.poster,"ICON")!=null,"saving icons keeps the video and poster");
            });
            System.out.println("ButtonVideoSwingTest OK zoom="+System.getProperty("hz.zoom","default"));
        }finally{on(()->{if(stack!=null)stack.animations.clear();for(Window w:Window.getWindows())w.dispose();});}
        System.exit(0);
    }
}
