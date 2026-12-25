import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.swing.*;

/** Exercise actual Swing buttons, moved input bounds, opacity, undo and media inspector. */
public class GifAnimationSwingTest {
    static void check(boolean ok,String text){if(!ok)throw new AssertionError(text);}
    static int pixel(BufferedImage image,int x,int y){return image.getRGB(Host.get().toPhysical(x),Host.get().toPhysical(y));}
    static void run() throws Exception {
        UiHost.set(new SwingUiHost());Host.set(new SwingHost());Platform.set(new JdkPlatform());
        PCARD frame=PCARD.pc=new PCARD();HZ.setIntl(new International("ja"));frame.intl=HZ.intl();frame.setJMenuBar(new JMenuBar());
        OStack st=new OStack(frame);HZ.setStack(st);st.createdByVersion="3.0";st.scriptList=new java.util.ArrayList<>();st.width=200;st.height=130;
        Path folder=Files.createTempDirectory("gif-swing");st.file=folder.resolve("_stack.xml").toFile();
        OCard cd=AuthoringUndoTest.setup(st);st.cdCacheList.add(cd);st.cardIdList.add(cd.id);cd.bitmapName="";cd.bg.bitmapName="";
        frame.toolbar=new GToolBar(frame);
        java.io.File file=folder.resolve("fixture.gif").toFile();GifAnimationTest.gif(file,0);int id=MediaImport.addAnimation(st.rsrc,file,16000);
        OButton b=new OButton(cd,1);b.name="Media";b.style=1;b.showName=false;b.left=10;b.top=10;b.width=40;b.height=20;
        b.media=new ButtonMedia(id,"","stretch","script",1);AuthoringUndoTest.add(cd,b);
        frame.mainPane=new MyPanel(frame);frame.mainPane.setLayout(null);frame.mainPane.setBackground(Color.WHITE);frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(200),Host.get().toPhysical(130)));frame.add(frame.mainPane);frame.pack();frame.setVisible(true);
        OCard.reloadCurrentCard();
        check(pixel(VisualEffectsTest.desktop(frame),15,15)==0xffff0000,"Swing displays GIF first frame");
        st.animations.seek(b,cd,60000);AnimationDesktop.changed(st);
        int green=pixel(VisualEffectsTest.desktop(frame),25,12);
        check((green>>>8&255)>180&&(green>>>16&255)<80,"Swing seeks to partial green frame: "+Integer.toHexString(green));
        String before=GifAnimationTest.xml(b);cd.changed=st.changed=false;
        st.animations.tweenLoc(b,cd,80,60);st.animations.tweenOpacity(b,cd,.5f);AnimationDesktop.changed(st);
        check(b.btn.getX()==Host.get().toPhysical(60)&&b.btn.getY()==Host.get().toPhysical(50),"Swing hit bounds move independently from model");
        BufferedImage shown=VisualEffectsTest.desktop(frame);int faded=pixel(shown,65,65);
        check((faded>>>16&255)==255&&Math.abs((faded&255)-128)<=1,"Swing fades the whole media button");
        check(pixel(shown,15,15)==0xffffffff,"old Swing bounds cleared");
        check(before.equals(GifAnimationTest.xml(b))&&!cd.changed&&!st.changed,"Swing presentation stays out of saving");
        OCard.reloadCurrentCard();AnimationDesktop.changed(st);
        check(b.btn.getX()==Host.get().toPhysical(60),"rebuild retains presentation bounds");
        AuthoringUndo.Snapshot snapshot=AuthoringUndo.capture();b.media=new ButtonMedia(id,"","cover","click",0);AuthoringUndo.commit(snapshot);
        check(st.authoringUndo.restore(false)&&b.media.fit.equals("stretch"),"undo restores immutable media settings");
        b.setTopLeft(20,30);AnimationDesktop.changed(st);check(b.btn.getX()==Host.get().toPhysical(20),"ordinary edit replaces position override");
        IconTypeEditor icons=openIcons(frame,b);
        JButton settings=(JButton)find(icons,"iconMediaSettings");
        check(settings.isShowing(),"assigned GIF has settings in the icon picker");
        settings.doClick();
        ButtonMediaDialog inspector=mediaDialog(icons);
        check(inspector!=null,"assigned GIF settings open");
        check(((JTextField)find(inspector,"mediaPath")).getText().equals(st.rsrc.getName1(id,"ANIM")),"applied GIF is selected");
        if(System.getProperty("out")!=null){Path out=Path.of(System.getProperty("out"));Files.createDirectories(out);Container panel=inspector.getContentPane();BufferedImage shot=new BufferedImage(panel.getWidth(),panel.getHeight(),2);Graphics2D g=shot.createGraphics();panel.paint(g);g.dispose();javax.imageio.ImageIO.write(shot,"png",out.resolve("gif-dialog.png").toFile());}
        inspector.dispose();
        inspector=chooseMedia(icons,file);
        check(((JLabel)find(inspector,"mediaType")).getText().equals("GIF"),"GIF selected as animated media");
        inspector.dispose();
        ((JButton)find(icons,"assignIcon")).doClick();
        check(b.media.active(),"closing the icon picker with no static selection keeps the GIF");
        icons=openIcons(frame,b);
        Path png=folder.resolve("static.png");
        javax.imageio.ImageIO.write(new BufferedImage(8,8,BufferedImage.TYPE_INT_ARGB),"png",png.toFile());
        int icon=icons.addPictureFile(png.toFile());
        icons.reload();icons.selectIds(new int[]{icon});
        ((JButton)find(icons,"assignIcon")).doClick();
        check(!b.media.active()&&b.icon==icon,"selecting a still icon replaces the GIF");
        check(st.authoringUndo.restore(false)&&b.media.resource==id,"undo restores the GIF icon");
        System.out.println("GifAnimationSwingTest OK");
    }
    static IconTypeEditor openIcons(PCARD frame,OButton button){
        AuthDialog.openAuthDialog(frame,"button",button);
        check(find(AuthDialog.authDialog,"gifAnimation")==null,"Button Info has only the Icon entry");
        ((JButton)find(AuthDialog.authDialog,"buttonIcon")).doClick();
        for(Window w:Window.getWindows())if(w instanceof IconTypeEditor icons&&icons.isShowing())return icons;
        throw new AssertionError("icon picker opens from Button Info");
    }
    static ButtonMediaDialog mediaDialog(IconTypeEditor icons){
        for(Window w:icons.getOwnedWindows())if(w instanceof ButtonMediaDialog dialog&&dialog.isShowing())return dialog;
        return null;
    }
    static ButtonMediaDialog chooseMedia(IconTypeEditor icons,java.io.File file){
        boolean[] accepted={false};
        Timer timer=new Timer(100,e->{
            for(Window window:icons.getOwnedWindows())if(window.isShowing()&&window instanceof JDialog dialog){
                JFileChooser chooser=fileChooser(dialog);
                if(chooser==null)continue;
                accepted[0]=chooser.getFileFilter().accept(file);
                chooser.setSelectedFile(file);
                chooser.approveSelection();
                return;
            }
        });
        timer.start();
        try{((JButton)find(icons,"addImageFile")).doClick();}finally{timer.stop();}
        check(accepted[0],"icon file chooser accepts "+file.getName());
        ButtonMediaDialog dialog=mediaDialog(icons);
        check(dialog!=null,"choosing media opens its settings");
        check(((JTextField)find(dialog,"mediaPath")).getText().equals(file.getAbsolutePath()),"selected file carried into settings");
        return dialog;
    }
    static JFileChooser fileChooser(Container root){
        if(root instanceof JFileChooser chooser)return chooser;
        for(Component c:root.getComponents())if(c instanceof Container child){JFileChooser chooser=fileChooser(child);if(chooser!=null)return chooser;}
        return null;
    }
    static Component find(Container root,String name){for(Component c:root.getComponents()){if(name.equals(c.getName()))return c;if(c instanceof Container){Component hit=find((Container)c,name);if(hit!=null)return hit;}}return null;}
    public static void main(String[] args) throws Exception {
        try{SwingUtilities.invokeAndWait(()->{try{run();}catch(Exception e){throw new RuntimeException(e);}});}
        finally{for(Window w:Window.getWindows())w.dispose();}System.exit(0);
    }
}
