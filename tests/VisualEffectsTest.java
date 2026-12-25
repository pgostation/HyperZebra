import java.awt.*;
import java.awt.image.BufferedImage;
import java.io.*;
import java.lang.reflect.Method;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/** Scope isolation, strength, persistence, script/UI agreement and the shared player/Swing pipeline. */
public class VisualEffectsTest {
    static int checks;
    static void check(boolean value,String message){checks++;if(!value)throw new AssertionError(message);}
    static BufferedImage solid(int w,int h,int color){BufferedImage b=new BufferedImage(w,h,2);for(int y=0;y<h;y++)for(int x=0;x<w;x++)b.setRGB(x,y,color);return b;}
    static void pixels() throws Exception {
        BufferedImage red=solid(9,9,0xffff0000);
        check(VisualEffects.parse("invert 100",100).apply(red).getRGB(4,4)==0xff00ffff,"invert RGB");
        check(VisualEffects.parse("invert 100",0).apply(red)==red,"zero strength bypass");
        check(VisualEffects.parse("invert 100",50).apply(red).getRGB(4,4)==0xff808080,"half strength mixes with original");
        BufferedImage alpha=solid(9,9,0x80ff0000);
        int c=VisualEffects.parse("opacity 0",50).apply(alpha).getRGB(4,4);
        check(c==0x40ff0000,"strength interpolation uses premultiplied alpha: "+Integer.toHexString(c));
        check(VisualEffects.parse("blur 3",100).apply(red).getRGB(0,0)==0xffff0000,"whole-image blur keeps opaque edge color");
        BufferedImage point=new BufferedImage(15,15,2);point.setRGB(7,7,0xffff0000);
        BufferedImage blur=VisualEffects.parse("blur 2",100).apply(point);
        check((blur.getRGB(8,7)>>>24)>0,"blur spreads beyond source ink");
        check((blur.getRGB(8,7)&0xffffff)==0xff0000,"transparent pixels do not darken blur");
        check(VisualEffects.parse("invert 100; grayscale 100",100).apply(red).getRGB(4,4)==0xffc9c9c9,"effect order");
        for(String text:new String[]{"blur -1","blur 33","invert 101","contrast NaN","unknown 2","blur 2 extra"}) {
            boolean failed=false;try{VisualEffects.parse(text,100);}catch(xTalkException e){failed=true;}check(failed,"invalid effect rejected: "+text);
        }
        SvgFilter svg=SvgFilter.fromSvgText("<svg><filter><feGaussianBlur stdDeviation='2' result='soft'/><feOffset in='soft' dx='2'/><feComponentTransfer><feFuncR type='linear' slope='0'/></feComponentTransfer></filter></svg>");
        check(svg.primitives.size()==3&&svg.primitives.get(2).attributes.containsKey("feFuncR.type"),"portable SVG parser keeps steps and channels");
        check(svg.equals(SvgFilter.fromSvgText(svg.toSvg())),"SVG round trip");
        boolean failed=false;try{SvgFilter.fromSvgText("<!DOCTYPE filter><filter/>");}catch(xTalkException e){failed=true;}check(failed,"SVG DTD rejected");
    }
    static String script(String source) throws Exception {
        MemoryData m=new MemoryData();m.treeset=new TreeSet<>();m.nameList=new ArrayList<>();m.valueList=new ArrayList<>();
        Method method=TTalk.class.getDeclaredMethod("doScript",OObject.class,OObject.class,String.class,String.class,MemoryData.class,String[].class,int.class);method.setAccessible(true);TTalk.stop=false;
        OCard cd=HZ.stack().curCard;
        return ((Result)method.invoke(TTalk.talk,cd,cd,"test",source,m,new String[0],1)).theResult;
    }
    static OShape shape(OCardBase cd,int id,int x,int y,int w,int h,Color color){
        OShape s=OShape.create(cd,id,"rectangle");s.left=x;s.top=y;s.width=w;s.height=h;s.fillColor=color;s.strokeColor=null;cd.shapeList.add(s);return s;
    }
    static BufferedImage player(OStack st){BufferedImage out=new BufferedImage(st.width,st.height,2);CardRenderer.screen(new Java2DGfx(out),st);return out;}
    static BufferedImage desktop(PCARD frame){BufferedImage out=new BufferedImage(frame.mainPane.getWidth(),frame.mainPane.getHeight(),2);Graphics2D g=out.createGraphics();frame.mainPane.paint(g);g.dispose();return out;}

    /** Capture a real paintImmediately/RepaintManager pass without depending on desktop screenshot permissions. */
    static class PaintingPane extends MyPanel {
        BufferedImage screen;
        int captures;
        PaintingPane(PCARD frame){super(frame);}
        @Override public Graphics getGraphics(){
            if(screen==null||screen.getWidth()!=getWidth()||screen.getHeight()!=getHeight())screen=new BufferedImage(getWidth(),getHeight(),2);
            captures++;return screen.createGraphics();
        }
    }
    static void sameRegion(BufferedImage expected,BufferedImage actual,Rectangle bounds,String label){
        int different=0;
        for(int y=bounds.y;y<bounds.y+bounds.height;y++)for(int x=bounds.x;x<bounds.x+bounds.width;x++){
            int a=expected.getRGB(x,y),b=actual.getRGB(x,y);
            if(Math.abs((a&255)-(b&255))>8||Math.abs(((a>>>8)&255)-((b>>>8)&255))>8||Math.abs(((a>>>16)&255)-((b>>>16)&255))>8)different++;
        }
        check(different==0,label+": "+different+" different pixels");
    }
    static void bufferedPaint(PCARD frame,OButton affected)throws Exception {
        OCard cd=frame.stack.curCard;
        OButton corner=new OButton(cd,3);corner.style=6;corner.name="Default";corner.left=150;corner.top=98;corner.width=44;corner.height=24;AuthoringUndoTest.add(cd,corner);
        affected.effects=VisualEffects.parse("blur 2",100);OCard.reloadCurrentCard();
        PaintingPane pane=(PaintingPane)frame.mainPane;
        RepaintManager manager=RepaintManager.currentManager(pane);boolean enabled=manager.isDoubleBufferingEnabled();manager.setDoubleBufferingEnabled(true);
        try{
            BufferedImage expected=desktop(frame);
            int captures=pane.captures;pane.paintImmediately(0,0,pane.getWidth(),pane.getHeight());
            check(pane.captures>captures,"repaint uses captured display graphics");
            sameRegion(expected,pane.screen,new Rectangle(0,0,8,8),"buffered paint does not leak a button at card origin");
            sameRegion(expected,pane.screen,corner.getComponent().getBounds(),"buffered paint keeps the complete default button");
            check(manager.isDoubleBufferingEnabled(),"effect paint restores enabled double buffering");
            // A partial repaint used to put a white stripe through an unrelated standard/default button.
            Rectangle r=corner.getComponent().getBounds();
            pane.paintImmediately(r.x+r.width/2-2,r.y,4,r.height);
            sameRegion(expected,pane.screen,r,"partial repaint preserves the default button");
            manager.addDirtyRegion(corner.getComponent(),r.width/2-2,0,4,r.height);manager.paintDirtyRegions();
            sameRegion(expected,pane.screen,r,"queued child repaint preserves the default button");
            affected.effects=VisualEffects.NONE;frame.stack.effects=VisualEffects.parse("blur 2",100);
            expected=desktop(frame);pane.paintImmediately(0,0,pane.getWidth(),pane.getHeight());
            sameRegion(expected,pane.screen,new Rectangle(0,0,8,8),"whole-scene capture also preserves the buffer origin");
            manager.setDoubleBufferingEnabled(false);pane.paintImmediately(0,0,pane.getWidth(),pane.getHeight());
            check(!manager.isDoubleBufferingEnabled(),"effect paint preserves disabled double buffering");
            manager.setDoubleBufferingEnabled(true);
            Graphics2D g=new BufferedImage(200,130,2).createGraphics();
            try{EffectsPainter.through(pane,g,frame.stack.effects,local->{throw new IllegalStateException("paint failed");});throw new AssertionError("missing paint failure");}
            catch(IllegalStateException expectedFailure){check(manager.isDoubleBufferingEnabled(),"failed capture restores double buffering");}
            finally{g.dispose();}
        }finally{
            manager.setDoubleBufferingEnabled(enabled);affected.effects=frame.stack.effects=VisualEffects.NONE;
            cd.partsList.remove(corner);cd.btnList.remove(corner);OCard.reloadCurrentCard();
        }
    }

    static Component named(Container root,String name){
        for(Component c:root.getComponents()){
            if(name.equals(c.getName()))return c;
            if(c instanceof Container){Component found=named((Container)c,name);if(found!=null)return found;}
        }
        return null;
    }
    static EffectsDialog editor(Container root){
        if(root instanceof EffectsDialog)return (EffectsDialog)root;
        for(Component c:root.getComponents())if(c instanceof Container){EffectsDialog found=editor((Container)c);if(found!=null)return found;}
        return null;
    }
    static void screenshot(Component c,String filename)throws Exception{
        if(System.getProperty("out")==null)return;
        Path out=Path.of(System.getProperty("out"));Files.createDirectories(out);
        BufferedImage image=new BufferedImage(c.getWidth(),c.getHeight(),2);Graphics2D g=image.createGraphics();c.paint(g);g.dispose();ImageIO.write(image,"png",out.resolve(filename).toFile());
    }
    static void editFromInfo(Container info,OObject target,String buttonName)throws Exception {
        JButton button=(JButton)named(info,buttonName);check(button!=null,"Info dialog exposes "+buttonName+" for "+target.objectType);
        VisualEffects previous=EffectProperties.settings(target,false);
        Throwable[] failure={null};boolean[] edited={false};
        javax.swing.Timer timer=new javax.swing.Timer(80,event -> {
            try{
                for(Window window:Window.getWindows())if(window.isShowing()){
                    EffectsDialog editor=editor(window);
                    if(editor==null)continue;
                    editor.kind.setSelectedIndex(1);editor.amount.setValue(6);editor.strength.setValue(42);
                    edited[0]=true;
                    if(target instanceof OButton)screenshot(editor,"button-info-effects.png");
                    window.dispose();return;
                }
                throw new AssertionError("effect editor did not open");
            }catch(Throwable e){failure[0]=e;for(Window window:Window.getWindows())if(window instanceof JDialog&&((JDialog)window).isModal())window.dispose();}
        });
        timer.setRepeats(false);timer.start();button.doClick();timer.stop();
        if(failure[0]!=null)throw new AssertionError("Info effect editor failed",failure[0]);
        check(edited[0],"Info button opens the effect editor");
        VisualEffects result=EffectProperties.settings(target,false);
        check(result.text.equals("blur 6")&&result.strength==42,"Info editor changes its own target: "+target.objectType);
        target.effects=previous;
    }
    static void infoDialogs(PCARD frame,OButton button,OField field,OShape shape,OPanel panel)throws Exception {
        OCard cd=frame.stack.curCard;
        check(GMenu.searchMenuItem(frame.menu.mb,"Objects","Appearance Effects…")==null,"appearance settings no longer have a separate Objects menu item");
        OObject[] objects={button,field,cd,cd.bg,frame.stack,panel};
        for(OObject object:objects){
            AuthDialog.openAuthDialog(frame,object.objectType,object);
            if(object instanceof OButton)screenshot(AuthDialog.authDialog.getContentPane(),"button-info.png");
            if(object instanceof OStack){
                check(named(AuthDialog.authDialog,"appearanceEffects")==null,"stack effects are script-only");
                check(named(AuthDialog.authDialog,"pixelEffects")!=null,"Stack Info still has Pixel Effects");
            }else editFromInfo(AuthDialog.authDialog,object,"appearanceEffects");
            if(object instanceof OCardBase)check(named(AuthDialog.authDialog,"pictureEffects")==null,"picture-only effects are script-only");
        }
        if(AuthDialog.authDialog!=null){AuthDialog.authDialog.dispose();AuthDialog.authDialog=null;}
        ShapeInfoPanel shapeInfo=new ShapeInfoPanel(shape);JDialog dialog=new JDialog(frame);dialog.add(shapeInfo);dialog.pack();dialog.setVisible(true);
        shapeInfo.tabs.setSelectedIndex(shapeInfo.tabs.indexOfTab(International.tc("shape","Effects")));
        editFromInfo(shapeInfo,shape,"appearanceEffects");shapeInfo.finish();dialog.dispose();
    }
    static void property(OObject object,String key,String value)throws Exception{TUtil.SetProperty(object,key,value);check(value.equals(TUtil.getProperty(key,object,null,null)),key+" round trip");}
    static void run() throws Exception {
        pixels();
        PCARD frame=PCARD.pc=new PCARD();HZ.setIntl(new International("ja"));frame.intl=HZ.intl();
        OStack stack=new OStack(frame);HZ.setStack(stack);stack.createdByVersion="2.4";stack.scriptList=new ArrayList<>();stack.width=200;stack.height=130;
        stack.file=Files.createTempDirectory("effects-test-").resolve("_stack.xml").toFile();
        OCard cd=AuthoringUndoTest.setup(stack);stack.cdCacheList.add(cd);stack.cardIdList.add(cd.id);cd.bitmapName="";cd.bg.bitmapName="";
        cd.bg.pict=solid(200,130,0xff334455);cd.pict=new BufferedImage(200,130,2);
        Graphics2D pg=cd.pict.createGraphics();pg.setColor(Color.YELLOW);pg.fillRect(5,85,35,30);pg.dispose();
        cd.bitmapName="card.png";cd.bg.bitmapName="background.png";
        ImageIO.write(cd.pict,"png",new File(stack.file.getParentFile(),cd.bitmapName));ImageIO.write(cd.bg.pict,"png",new File(stack.file.getParentFile(),cd.bg.bitmapName));
        OButton button=new OButton(cd,1);button.name="Button";button.style=2;button.showName=false;button.bgColor=Color.RED;button.left=60;button.top=20;button.width=30;button.height=30;AuthoringUndoTest.add(cd,button);
        OField field=new OField(cd,2);field.name="Field";field.style=2;field.left=110;field.top=20;field.width=35;field.height=30;AuthoringUndoTest.add(cd,field);
        OShape shape=shape(cd,11,10,20,30,30,Color.RED);shape.name="Shape";
        OShape second=shape(cd,12,45,65,30,20,Color.BLUE);second.name="Second";
        OPanel panel=cd.newPanel("Group");shape.panelId=panel.id;second.panelId=panel.id;
        Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);TTalk.talk=new TTalk();init.invoke(TTalk.talk);
        String[] refs={"this stack","this card","this background","panel \"Group\"","button \"Button\"","field \"Field\"","shape \"Shape\"","card picture","background picture","picture of this card"};
        for(String ref:refs) {
            check("37".equals(script("set the effects of "+ref+" to \"blur 2\"\nset the effectStrength of "+ref+" to 37\nreturn the effectStrength of "+ref)),"interpreter target: "+ref);
            script("set the effects of "+ref+" to empty\nset the effectStrength of "+ref+" to 100");
        }
        property(cd,"pictureeffects","invert 100");property(cd,"pictureeffectstrength","45");
        check(EffectProperties.settings(new OPicture(cd),false)==cd.pictureEffects,"picture wrapper settings belong to card");
        cd.pictureEffects=VisualEffects.NONE;
        // All settings must survive XML, including button/field elements read after their type tag.
        OObject[] objects={stack,cd,cd.bg,panel,button,field,shape};
        for(OObject object:objects){property(object,"effects","sepia 60; blur 1");property(object,"effectstrength","73");}
        cd.pictureEffects=VisualEffects.parse("invert 80",48);cd.bg.pictureEffects=VisualEffects.parse("blur 2",65);
        StringWriter xml=new StringWriter();XmlOut w=StaxXml.out(xml);cd.writeXML(w);w.close();
        OCard loaded=new OCard(stack);XmlIn r=new HzPullParser(xml.toString());r.nextTag();loaded.readXML(r);
        check(loaded.effects.text.equals(cd.effects.text)&&loaded.effects.strength==73,"card effects persist");
        check(loaded.pictureEffects.strength==48&&loaded.pictureEffects.text.equals("invert 80"),"picture effects persist");
        check(loaded.btnList.get(0).effects.strength==73&&loaded.fldList.get(0).effects.strength==73,"button and field effects persist");
        check(loaded.shapeList.get(0).effects.strength==73&&loaded.panelList.get(0).effects.strength==73,"shape and panel effects persist");
        xml=new StringWriter();w=StaxXml.out(xml);cd.bg.writeXML(w);w.close();OBackground lb=new OBackground(stack);r=new HzPullParser(xml.toString());r.nextTag();lb.readXML(r);
        check(lb.effects.strength==73&&lb.pictureEffects.strength==65,"background settings persist");
        xml=new StringWriter();w=StaxXml.out(xml);stack.writeXML(w);w.close();OStack ls=new OStack(null);ls.scriptList=new ArrayList<>();r=new HzPullParser(xml.toString());r.nextTag();ls.readXML(r);check(ls.effects.strength==73,"stack effects persist");
        for(OObject object:objects)object.effects=VisualEffects.NONE;cd.pictureEffects=cd.bg.pictureEffects=VisualEffects.NONE;
        // The shared player and real Swing views, with the same geometry.
        frame.menu=new GMenu(frame,0);frame.paintMenu=new GMenu(frame,1);frame.setJMenuBar(new JMenuBar());GMenu.menuUpdate(frame.menu.mb);frame.toolbar=new GToolBar(frame);
        frame.mainPane=new PaintingPane(frame);frame.mainPane.setLayout(null);frame.mainPane.setBackground(Color.WHITE);frame.mainPane.setPreferredSize(new Dimension(200,130));frame.add(frame.mainPane);frame.pack();frame.setVisible(true);
        OCard.reloadCurrentCard();
        check(player(stack).getRGB(20,30)==0xffff0000,"player baseline");
        property(shape,"effects","invert 100");
        check(player(stack).getRGB(20,30)==0xff00ffff,"shape isolated effect in player");
        check(desktop(frame).getRGB(20,30)==0xff00ffff,"shape isolated effect in Swing");
        check(player(stack).getRGB(170,100)==0xff334455&&desktop(frame).getRGB(170,100)==0xff334455,"neighbours unchanged");
        shape.effects=VisualEffects.NONE;property(button,"effects","invert 100");property(field,"effects","invert 100");
        check(player(stack).getRGB(70,30)==0xff00ffff&&desktop(frame).getRGB(70,30)==0xff00ffff,"button effect in both renderers");
        check(player(stack).getRGB(120,30)==0xff000000&&desktop(frame).getRGB(120,30)==0xff000000,"field effect in both renderers");
        button.effects=field.effects=VisualEffects.NONE;property(cd,"pictureeffects","invert 100");
        check(player(stack).getRGB(15,95)==0xff0000ff&&desktop(frame).getRGB(15,95)==0xff0000ff,"only card picture is inverted");
        check(player(stack).getRGB(20,30)==0xffff0000&&desktop(frame).getRGB(20,30)==0xffff0000,"picture effect excludes parts");
        cd.pictureEffects=VisualEffects.NONE;property(panel,"effects","invert 100");
        check(player(stack).getRGB(20,30)==0xff00ffff&&desktop(frame).getRGB(20,30)==0xff00ffff,"panel affects first member");
        check(player(stack).getRGB(55,70)==0xffffff00&&desktop(frame).getRGB(55,70)==0xffffff00,"panel affects second member");
        OShape blocker=shape(cd,13,15,25,10,10,Color.GREEN);cd.stepInStack(blocker,false);OCard.reloadCurrentCard();
        check(player(stack).getRGB(20,30)==0xff00ff00&&desktop(frame).getRGB(20,30)==0xff00ff00,"panel preserves interleaved stacking order");
        cd.shapeList.remove(blocker);OCard.reloadCurrentCard();
        panel.effects=VisualEffects.NONE;property(shape,"effects","blur 2");
        check(player(stack).getRGB(9,30)!=0xff334455&&desktop(frame).getRGB(9,30)!=0xff334455,"object blur extends beyond its bounds in both renderers");
        check(player(stack).getRGB(170,100)==0xff334455&&desktop(frame).getRGB(170,100)==0xff334455,"cropped object blur leaves distant pixels unchanged");
        shape.effects=VisualEffects.NONE;property(cd,"effects","invert 100");
        check(player(stack).getRGB(20,30)==0xff00ffff&&desktop(frame).getRGB(20,30)==0xff00ffff,"card layer effect");
        check(player(stack).getRGB(170,100)==0xff334455&&desktop(frame).getRGB(170,100)==0xff334455,"card effect excludes background");
        cd.effects=VisualEffects.NONE;property(stack,"effects","invert 100");
        check(player(stack).getRGB(170,100)==0xffccbbaa&&desktop(frame).getRGB(170,100)==0xffccbbaa,"stack effect includes background");
        stack.effects=VisualEffects.NONE;
        bufferedPaint(frame,button);
        EffectsDialog editor=new EffectsDialog(shape);
        check(editor.source.getText().isEmpty(),"UI loads selected target");
        editor.kind.setSelectedIndex(1);editor.amount.setValue(7);editor.strength.setValue(35);
        check(shape.effects.text.equals("blur 7")&&shape.effects.strength==35,"UI updates amount and strength live");
        editor.source.setText("grayscale 100; brightness 120");editor.apply.doClick();
        check(shape.effects.text.equals(editor.source.getText()),"UI custom chain applies");
        VisualEffects before=shape.effects;editor.source.setText("blur -2");editor.apply.doClick();
        check(shape.effects==before&&!editor.error.getText().isBlank(),"invalid UI input preserves previous effect");
        AuthoringUndo history=stack.authoringUndo;AuthoringUndo.Snapshot snapshot=history.snapshot();
        stack.effects=VisualEffects.parse("invert 100",100);shape.effects=VisualEffects.NONE;cd.pictureEffects=VisualEffects.parse("blur 2",100);history.record(snapshot);
        stack.changed=false;
        check(history.restore(false)&&stack.changed&&!stack.effects.active()&&shape.effects==before&&!cd.pictureEffects.active(),"undo restores all effect targets");
        check(history.restore(true)&&stack.effects.active()&&!shape.effects.active()&&cd.pictureEffects.active(),"redo restores all effect targets");
        stack.effects=shape.effects=cd.pictureEffects=VisualEffects.NONE;
        shape.svgFilter=SvgFilter.fromSvgText("<filter><feColorMatrix type='saturate' values='0'/></filter>");
        infoDialogs(frame,button,field,shape,panel);
        UiHost previous=UiHost.get();UiHost.set(new UiHost());
        try { int color=player(stack).getRGB(20,30);check((color&255)==((color>>>16)&255),"SVG filter runs through core UiHost"); }
        finally{UiHost.set(previous);}
        if(System.getProperty("out")!=null){Path out=Path.of(System.getProperty("out"));Files.createDirectories(out);JDialog dialog=new JDialog(frame,"表示の効果");dialog.add(new EffectsDialog(shape));dialog.pack();dialog.setVisible(true);BufferedImage shot=new BufferedImage(dialog.getContentPane().getWidth(),dialog.getContentPane().getHeight(),2);Graphics2D g=shot.createGraphics();dialog.getContentPane().paint(g);g.dispose();ImageIO.write(shot,"png",out.resolve("effects-ui.png").toFile());ImageIO.write(desktop(frame),"png",out.resolve("effects-card.png").toFile());dialog.dispose();}
    }
    public static void main(String[] args)throws Exception {
        try{SwingUtilities.invokeAndWait(()->{try{run();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("Visual effects passed ("+checks+" checks)");}
        finally{for(Window window:Window.getWindows())window.dispose();}
        System.exit(0);
    }
}
