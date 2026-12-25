import java.awt.*;
import java.awt.event.InputEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import javax.swing.*;

/** Author a clip via the Java inspector and click its rotated button using native mouse dispatch. */
public class TimelineSwingTest {
    private static PCARD frame;
    private static OStack stack;
    private static OCard card;
    private static OButton actor;
    private static JDialog dialog;
    private static void check(boolean ok,String message) { TimelineTest.check(ok,message); }
    private static Component field(String id) { return GifAnimationSwingTest.find(dialog,id); }
    private static Component field(Container in,String id) { return GifAnimationSwingTest.find(in,id); }
    private static void press(String id) { ((JButton)field(id)).doClick(); }
    /** A shape's fill colour key: the editor shows #RRGGBB with a colour button, a typed colour is applied. */
    private static void colourKeys() throws Exception {
        OShape square=OShape.create(card,77,"rectangle");square.left=20;square.top=20;square.width=30;square.height=30;square.fillColor=Color.RED;
        card.shapeList.add(square);
        Timeline.Target target=Timeline.Target.of(square);
        card.shows=java.util.List.of(new Show.Def("Tint",false,Show.Start.MANUAL,null,false,-1,null,java.util.List.of(),
            java.util.List.of(new Show.Motion(0,new Timeline.Track(target,Timeline.Property.FILL,java.util.List.of(
                new Timeline.Key(0,0xFFFF0000L,0,Timeline.Curve.LINEAR),new Timeline.Key(500,0xFF0000FFL,0,Timeline.Curve.LINEAR))))),
            java.util.List.of(),java.util.List.of()));
        SwingUtilities.invokeAndWait(()->TimelineEditor.open(frame,square,false));
        TimelineEditor editor=null;
        for(Window window:Window.getWindows()) if(window instanceof TimelineEditor e && e.isVisible()) editor=e;
        check(editor!=null,"Timeline editor for the shape");
        Class<?> lane=Class.forName("TimelineEditor$Lane"),row=Class.forName("TimelineEditor$Row"),selection=Class.forName("TimelineEditor$Selection");
        var rows=TimelineEditor.class.getDeclaredField("rows");rows.setAccessible(true);
        int index=-1;java.util.List<?> list=(java.util.List<?>)rows.get(editor);
        Object motionLane=java.util.Arrays.stream(lane.getEnumConstants()).filter(c->c.toString().equals("MOTION")).findFirst().get();
        var laneOf=row.getDeclaredMethod("lane");laneOf.setAccessible(true);
        for (int i=0;i<list.size();i++) if (laneOf.invoke(list.get(i))==motionLane) index=i;
        check(index>=0,"the fill motion has a row");
        var rowMake=row.getDeclaredConstructor(lane,int.class);rowMake.setAccessible(true);
        var selectionMake=selection.getDeclaredConstructor(row,int.class);selectionMake.setAccessible(true);
        var select=TimelineEditor.class.getDeclaredMethod("select",selection);select.setAccessible(true);
        Object pick=selectionMake.newInstance(rowMake.newInstance(motionLane,0),1);
        TimelineEditor shown=editor;
        SwingUtilities.invokeAndWait(()->{try{select.invoke(shown,pick);}catch(Exception e){throw new RuntimeException(e);}});
        JTextField value=(JTextField)field(editor,"showKeyX");
        check(value!=null&&value.getText().equals("#0000FF")&&field(editor,"showKeyColour")!=null,"colour key shown as #RRGGBB with a colour button: "+(value==null?null:value.getText()));
        check(TimelineEditor.propertyName(Timeline.Property.FILL).equals(International.t("Fill color")),"fill colour row name");
        SwingUtilities.invokeAndWait(()->{value.setText("#00FF00");value.postActionEvent();});
        var checkpoint=TimelineEditor.class.getDeclaredMethod("checkpoint");checkpoint.setAccessible(true);
        checkpoint.invoke(editor); // (the editor's timer does this after each change)
        ((JButton)field(editor,"showApply")).doClick();
        long applied=(long)card.shows.get(0).motions().get(0).track().keys().get(1).x();
        check(applied==0xFF00FF00L,"typed colour applied: "+Long.toHexString(applied));
        editor.dispose();
        card.shows=java.util.List.of();card.shapeList.remove(square);
    }
    /**
     * The 3D camera motion (VR-SPEC-ja.md §8.4): + Add ▸ 3D camera motion makes a place and a direction motion of the card's
     * camera with a key of where it is; moved and turned, Add keyframe at another time keys both; the key editor shows X, Y, Z;
     * applied, the timeline has both tracks. The MP4 export's settings offer the VR formats and the card's camera.
     */
    private static void cameraKeys() throws Exception {
        Scene3DPart world=Scene3DWorld.of(card,true);
        ONode3D eye=world.addNode(ONode3D.CAMERA,"Eye");
        eye.position=new float[]{0,1.6f,0};
        card.shows=java.util.List.of(new Show.Def("Fly",false));
        SwingUtilities.invokeAndWait(()->TimelineEditor.open(frame,actor,false));
        TimelineEditor editor=null;
        for(Window window:Window.getWindows()) if(window instanceof TimelineEditor e && e.isVisible()) editor=e;
        check(editor!=null,"Timeline editor");
        TimelineEditor ed=editor;
        var add=TimelineEditor.class.getDeclaredMethod("addCameraMotion");add.setAccessible(true);
        var cursor=TimelineEditor.class.getDeclaredField("cursor");cursor.setAccessible(true);
        var addKey=TimelineEditor.class.getDeclaredMethod("addKey");addKey.setAccessible(true);
        SwingUtilities.invokeAndWait(()->{try{add.invoke(ed);}catch(Exception e){throw new RuntimeException(e);}});
        JTextField z=(JTextField)field(editor,"showKeyZ");
        check(z!=null && z.getText().equals("0") && ((JTextField)field(editor,"showKeyY")).getText().equals("1.6"),"the place key: X, Y, Z shown");
        eye.position=new float[]{2,1.6f,-3};
        eye.rotation=Camera3DTrack.rotation(45,10);
        SwingUtilities.invokeAndWait(()->{try{cursor.setInt(ed,1000);addKey.invoke(ed);}catch(Exception e){throw new RuntimeException(e);}});
        var checkpoint=TimelineEditor.class.getDeclaredMethod("checkpoint");checkpoint.setAccessible(true);
        checkpoint.invoke(editor);
        ((JButton)field(editor,"showApply")).doClick();
        Show.Def fly=card.shows.get(0);
        check(fly.motions().size()==2,"two motions: "+fly.motions());
        Timeline.Track place=fly.motions().stream().filter(m->m.track().property()==Timeline.Property.POSITION3D).findFirst().get().track();
        Timeline.Track turn=fly.motions().stream().filter(m->m.track().property()==Timeline.Property.TURN3D).findFirst().get().track();
        check(place.keys().size()==2 && place.keys().get(1).ms()==1000 && place.keys().get(1).x()==2 && Math.abs(place.keys().get(1).z()+3)<1e-6,"place keys: "+place.keys());
        check(turn.keys().size()==2 && Math.abs(turn.keys().get(1).x()-45)<0.01 && Math.abs(turn.keys().get(1).y()-10)<0.01,"turn keys: "+turn.keys());
        check(place.target().equals(Camera3DTrack.target(eye)),"the card's camera");
        editor.dispose();
        // the export settings
        var make=MovieExportDialog.class.getDeclaredConstructors()[0];
        for (var c:MovieExportDialog.class.getDeclaredConstructors()) if (c.getParameterCount()==5) make=c;
        make.setAccessible(true);
        Class<?> clipChoice=Class.forName("MovieExportDialog$ClipChoice");
        var choiceMake=clipChoice.getDeclaredConstructor(Timeline.Clip.class,Show.Def.class);choiceMake.setAccessible(true);
        var ctor=make;
        Object[] panel=new Object[1];
        SwingUtilities.invokeAndWait(()->{try{panel[0]=ctor.newInstance(stack,card,choiceMake.newInstance(null,fly),false,null);}catch(Exception e){throw new RuntimeException(e);}});
        JComboBox<?> format=(JComboBox<?>)field((Container)panel[0],"movieFormat"),camera=(JComboBox<?>)field((Container)panel[0],"movieCamera");
        check(format.getItemCount()==3 && camera.getItemCount()==1 && camera.getItemAt(0).toString().equals("Eye"),"formats and the camera: "+camera.getItemAt(0));
        Component loudness=field((Container)panel[0],"movieLoudness"), bitrate=field((Container)panel[0],"movieBitrate");
        // (this timeline has no sound: no loudness to choose; the bit rate is kept for the next)
        check(loudness!=null && !loudness.isEnabled() && bitrate!=null && ((JComboBox<?>)bitrate).getItemCount()==4,"the sound's loudness and bit rate offered");
        MovieExport.Options chosen=new MovieExport.Options(240,160,30,0,1000,0xFFFFFF,true,true,256);
        check(ScriptedMovie.arguments(chosen).containsAll(java.util.List.of("--loudness","--audio-bitrate","256")),"passed on to hz movie");
        SwingUtilities.invokeAndWait(()->format.setSelectedIndex(1));
        check(!loudness.isEnabled(),"no loudness choice for VR");
        check(field((Container)panel[0],"movieBaseline").isEnabled() && !field((Container)panel[0],"movieEyeSize").getParent().equals(null),"VR180: camera distance");
        var vr=MovieExportDialog.class.getDeclaredMethod("vrOptions");vr.setAccessible(true);
        ImmersiveExport.Options o=(ImmersiveExport.Options)vr.invoke(panel[0]);
        check(o.layout()==ApmpVideo.Layout.STEREO_180 && o.eye()==1920 && o.baselineUm()==64_000 && o.camera()==eye.id && o.toMs()==1000,"VR180 settings: "+o);
        card.shows=java.util.List.of();
    }
    /**
     * Match the Beat… (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2): the card's brightness keyed on every beat of bars 1-2 at 120 BPM
     * (peaks at 0, 500 … 3500 ms), a 3D model's size pulsing on the bar heads; Add keyframe on the model's size keys where
     * it is now (its own size, x, y and z) and the key editor shows the three; applied, the timeline has them.
     */
    private static void beatKeys() throws Exception {
        Scene3DPart world=Scene3DWorld.of(card,true);
        ONode3D box=world.addNode(ONode3D.MODEL,"Box");
        box.scale=new float[]{2,2,2};
        card.shows=java.util.List.of(new Show.Def("Beat",false).withTempo(java.util.List.of(new Show.Tempo(0,120,4))));
        SwingUtilities.invokeAndWait(()->TimelineEditor.open(frame,actor,false));
        TimelineEditor editor=null;
        for(Window window:Window.getWindows()) if(window instanceof TimelineEditor e && e.isVisible()) editor=e;
        check(editor!=null,"Timeline editor");
        TimelineEditor ed=editor;
        var apply=TimelineEditor.class.getDeclaredMethod("applyBeat",int.class,Timeline.Target.class,Timeline.Property.class,
            BeatPreset.Pattern.class,BeatPreset.Shape.class,double.class,double.class,int.class,int.class);
        apply.setAccessible(true);
        Object[] problems=new Object[2];
        SwingUtilities.invokeAndWait(()->{try{
            problems[0]=apply.invoke(ed,0,Timeline.CARD_TARGET,Timeline.Property.BRIGHTNESS,BeatPreset.Pattern.EVERY_BEAT,BeatPreset.Shape.FLASH,100.0,160.0,1,2);
            problems[1]=apply.invoke(ed,0,Node3DTrack.target(box),Timeline.Property.SCALE3D,BeatPreset.Pattern.BAR_HEADS,BeatPreset.Shape.PULSE,200.0,240.0,1,2);
        }catch(Exception e){throw new RuntimeException(e);}});
        check(problems[0]==null && problems[1]==null,"beat keys put: "+problems[0]+" "+problems[1]);
        // the size motion is selected: a key at 3000 ms of the model's own size
        var cursor=TimelineEditor.class.getDeclaredField("cursor");cursor.setAccessible(true);
        var addKey=TimelineEditor.class.getDeclaredMethod("addKey");addKey.setAccessible(true);
        SwingUtilities.invokeAndWait(()->{try{cursor.setInt(ed,3000);addKey.invoke(ed);}catch(Exception e){throw new RuntimeException(e);}});
        JTextField z=(JTextField)field(editor,"showKeyZ");
        check(z!=null && z.isVisible() && z.getText().equals("200"),"the size key's z: "+(z==null?null:z.getText()));
        var checkpoint=TimelineEditor.class.getDeclaredMethod("checkpoint");checkpoint.setAccessible(true);
        checkpoint.invoke(editor);
        ((JButton)field(editor,"showApply")).doClick();
        Show.Def beat=card.shows.get(0);
        Timeline.Track flash=beat.motions().stream().filter(m->m.track().property()==Timeline.Property.BRIGHTNESS).findFirst().get().track();
        java.util.List<Integer> peaks=new java.util.ArrayList<>();
        for (Timeline.Key k:flash.keys()) if (k.x()==160) peaks.add(k.ms());
        check(peaks.equals(java.util.List.of(0,500,1000,1500,2000,2500,3000,3500)) && flash.target().equals(Timeline.CARD_TARGET),"flashes on the beats: "+peaks);
        Timeline.Track size=beat.motions().stream().filter(m->m.track().property()==Timeline.Property.SCALE3D).findFirst().get().track();
        check(size.keys().stream().anyMatch(k->k.ms()==0 && k.x()==240 && k.z()==240) && size.keys().stream().anyMatch(k->k.ms()==3000 && k.x()==200),
            "the model's size: "+size.keys());
        check(StackFormat.needsToWrite(stack).contains("timelineValues"),"the new values need timelineValues");
        editor.dispose();
        card.shows=java.util.List.of();
        world.removeNode(box);
    }
    private static void create() throws Exception {
        UiHost.set(new SwingUiHost());Host.set(new SwingHost());Platform.set(new JdkPlatform());
        frame=PCARD.pc=new PCARD();HZ.setIntl(new International("ja"));frame.intl=HZ.intl();frame.setJMenuBar(new JMenuBar());
        stack=new OStack(frame);HZ.setStack(stack);stack.userLevel=5;stack.createdByVersion="3.0";stack.scriptList=new java.util.ArrayList<>();
        stack.width=240;stack.height=160;stack.file=Files.createTempDirectory("timeline-swing").resolve("_stack.xml").toFile();
        card=AuthoringUndoTest.setup(stack);stack.cdCacheList.add(card);stack.cardIdList.add(card.id);card.bitmapName="";card.bg.bitmapName="";
        frame.toolbar=new GToolBar(frame);
        actor=new OButton(card,1);actor.name="Actor";actor.left=10;actor.top=10;actor.width=40;actor.height=20;actor.style=2;actor.bgColor=Color.RED;actor.showName=false;
        AuthoringUndoTest.add(card,actor);
        OButton other=new OButton(card,2);other.name="Other";other.left=150;other.top=100;other.width=40;other.height=20;other.style=2;other.bgColor=Color.BLUE;other.showName=false;
        AuthoringUndoTest.add(card,other);
        frame.mainPane=new MyPanel(frame);frame.mainPane.setLayout(null);
        frame.mainPane.setBackground(Color.WHITE);
        frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(240),Host.get().toPhysical(160)));
        frame.add(frame.mainPane);frame.pack();frame.setLocation(80,100);frame.setVisible(true);OCard.reloadCurrentCard();
        // A part's Timeline… opens the Timeline editor with that part; the card's own animations are in Card Info.
        AuthDialog.openAuthDialog(frame,"button",actor);
        check(GifAnimationSwingTest.find(AuthDialog.authDialog,"timeline")==null,"Button Info has no card-animation editor");
        int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(ShowTest.tone()));
        var bounce=new Show.Def("Bounce",false,Show.Start.MANUAL,null,false,-1,new Show.Sound(Show.WAV,tone,200,2000),java.util.List.of(),
            java.util.List.of(new Show.Motion(0,TimelineTest.track(actor,Timeline.Property.POSITION,TimelineTest.key(0,30,20),TimelineTest.key(800,130,20)))),
            java.util.List.of(),java.util.List.of(new Timeline.Marker(400,"Middle")));
        card.shows=java.util.List.of(bounce);
        ((JButton)GifAnimationSwingTest.find(AuthDialog.authDialog,"showTimeline")).doClick();
        TimelineEditor editor=null;
        for(Window window:Window.getWindows()) if(window instanceof TimelineEditor e && e.isVisible()) editor=e;
        check(editor!=null,"Timeline… in Button Info opens the Timeline editor");
        var rows=TimelineEditor.class.getDeclaredField("rows");rows.setAccessible(true);
        check(((java.util.List<?>)rows.get(editor)).size()==4,"the timeline's BGM, part, motion and marker rows are shown");
        JLabel shown=(JLabel)GifAnimationSwingTest.find(editor,"showPreview");
        check(shown.getIcon()!=null,"the preview is drawn from a copy of the card");
        check(stack.animations.pose(actor,card).dx==0,"the editor's preview leaves the card window alone");
        // Posing: drag a part in the preview at the playhead and its position keyframe is set there.
        var cursorField=TimelineEditor.class.getDeclaredField("cursor");cursorField.setAccessible(true);
        var render=TimelineEditor.class.getDeclaredMethod("renderPreview");render.setAccessible(true);
        var currentDef=TimelineEditor.class.getDeclaredMethod("currentDef");currentDef.setAccessible(true);
        var checkpoint=TimelineEditor.class.getDeclaredMethod("checkpoint");checkpoint.setAccessible(true);
        var undoEdit=TimelineEditor.class.getDeclaredMethod("undoEdit",boolean.class);undoEdit.setAccessible(true);
        JLabel unapplied=(JLabel)GifAnimationSwingTest.find(editor,"showUnapplied");
        check(unapplied.getText().isEmpty() && !field(editor,"showApply").isEnabled(),"a loaded timeline has nothing to apply");
        cursorField.setInt(editor,400);render.invoke(editor);
        editor.validate();
        double scale=shown.getIcon().getIconWidth()/240.0;
        Insets in=shown.getInsets();
        int left=in.left+(shown.getWidth()-in.left-in.right-shown.getIcon().getIconWidth())/2;
        java.util.function.BiConsumer<double[],double[]> drag=(from,to)->{
            int x0=left+(int)Math.round(from[0]*scale), y0=in.top+(int)Math.round(from[1]*scale);
            int x1=left+(int)Math.round(to[0]*scale), y1=in.top+(int)Math.round(to[1]*scale);
            long now=System.currentTimeMillis();
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_PRESSED,now,InputEvent.BUTTON1_DOWN_MASK,x0,y0,1,false,MouseEvent.BUTTON1));
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_DRAGGED,now+1,InputEvent.BUTTON1_DOWN_MASK,(x0+x1)/2,(y0+y1)/2,0,false,0));
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_DRAGGED,now+2,InputEvent.BUTTON1_DOWN_MASK,x1,y1,0,false,0));
            shown.dispatchEvent(new MouseEvent(shown,MouseEvent.MOUSE_RELEASED,now+3,0,x1,y1,1,false,MouseEvent.BUTTON1));
        };
        drag.accept(new double[]{80,20},new double[]{110,35}); // the actor is half way at 400 ms
        checkpoint.invoke(editor); // (the editor's timer does this after each change)
        check(!unapplied.getText().isEmpty() && field(editor,"showApply").isEnabled(),"a change shows as not applied");
        Show.Def posed=(Show.Def)currentDef.invoke(editor);
        java.util.function.Function<Show.Def,java.util.List<Timeline.Key>> keysOf=def->def.motions().get(0).track().keys();
        check(posed.motions().size()==1 && keysOf.apply(posed).size()==3,"dragging adds a keyframe at the playhead "+posed.motions());
        Timeline.Key mid=keysOf.apply(posed).get(1);
        check(mid.ms()==400 && Math.abs(mid.x()-110)<=1 && Math.abs(mid.y()-35)<=1,"the keyframe has the dragged place "+mid);
        check(card.shows.get(0).motions().get(0).track().keys().size()==2,"posing changes only the draft until Apply");
        drag.accept(new double[]{110,35},new double[]{100,40}); // again at the same time: that keyframe moves
        checkpoint.invoke(editor);
        posed=(Show.Def)currentDef.invoke(editor);
        mid=keysOf.apply(posed).get(1);
        check(keysOf.apply(posed).size()==3 && Math.abs(mid.x()-100)<=1 && Math.abs(mid.y()-40)<=1,"dragging again moves the keyframe there "+mid);
        // the arrow keys nudge the selected position motion
        shown.requestFocusInWindow();
        var nudge=TimelineEditor.class.getDeclaredMethod("nudge",int.class,int.class);nudge.setAccessible(true);
        nudge.invoke(editor,1,0);
        posed=(Show.Def)currentDef.invoke(editor);
        check(Math.abs(keysOf.apply(posed).get(1).x()-(mid.x()+1))<0.01,"the arrow keys nudge by 1 pixel");
        checkpoint.invoke(editor);
        // each change is one step of the editor's own undo
        undoEdit.invoke(editor,false);
        posed=(Show.Def)currentDef.invoke(editor);
        check(Math.abs(keysOf.apply(posed).get(1).x()-mid.x())<0.01,"⌘Z takes back the nudge");
        undoEdit.invoke(editor,false);
        posed=(Show.Def)currentDef.invoke(editor);
        check(Math.abs(keysOf.apply(posed).get(1).x()-110)<=1,"and then the second drag");
        undoEdit.invoke(editor,true);undoEdit.invoke(editor,true);
        posed=(Show.Def)currentDef.invoke(editor);
        check(Math.abs(keysOf.apply(posed).get(1).x()-(mid.x()+1))<0.01,"⇧⌘Z does them again");
        // a part with no motion: a position motion from where it is (0 ms) to the dragged place
        drag.accept(new double[]{170,110},new double[]{200,130});
        posed=(Show.Def)currentDef.invoke(editor);
        check(posed.motions().size()==2,"dragging a still part makes its position motion");
        java.util.List<Timeline.Key> made=posed.motions().get(1).track().keys();
        check(made.size()==2 && made.get(0).ms()==0 && made.get(0).x()==170 && made.get(0).y()==110
            && made.get(1).ms()==400 && Math.abs(made.get(1).x()-200)<=1 && Math.abs(made.get(1).y()-130)<=1,"it moves from its own place to the dragged one "+made);
        check(stack.animations.pose(other,card).dx==0,"posing leaves the card window alone");
        checkpoint.invoke(editor);
        // ---- several keys in different motions move together, their spacing kept
        var lanesField=TimelineEditor.class.getDeclaredField("lanes");lanesField.setAccessible(true);
        JComponent lanes=(JComponent)lanesField.get(editor);
        var xOf=lanes.getClass().getDeclaredMethod("x",long.class);xOf.setAccessible(true);
        java.util.List<?> rowList=(java.util.List<?>)rows.get(editor);
        check(rowList.size()==6,"rows: BGM, then each part with its motion, then markers: "+rowList);
        java.util.function.IntUnaryOperator rowY=index->24+index*30+15;
        java.util.function.BiConsumer<int[],Integer> mouse=(at,modifiers)->{
            int id=at[0];
            lanes.dispatchEvent(new MouseEvent(lanes,id,System.currentTimeMillis(),modifiers,at[1],at[2],id==MouseEvent.MOUSE_DRAGGED?0:1,false,
                id==MouseEvent.MOUSE_DRAGGED?0:MouseEvent.BUTTON1));
        };
        int actorX=(int)xOf.invoke(lanes,800L), otherX=(int)xOf.invoke(lanes,400L);
        mouse.accept(new int[]{MouseEvent.MOUSE_PRESSED,actorX,rowY.applyAsInt(2)},InputEvent.BUTTON1_DOWN_MASK);
        mouse.accept(new int[]{MouseEvent.MOUSE_RELEASED,actorX,rowY.applyAsInt(2)},0);
        mouse.accept(new int[]{MouseEvent.MOUSE_PRESSED,otherX,rowY.applyAsInt(4)},InputEvent.BUTTON1_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK);
        mouse.accept(new int[]{MouseEvent.MOUSE_RELEASED,otherX,rowY.applyAsInt(4)},InputEvent.SHIFT_DOWN_MASK);
        var pickedField=TimelineEditor.class.getDeclaredField("picked");pickedField.setAccessible(true);
        check(((java.util.Set<?>)pickedField.get(editor)).size()==2,"Shift-click adds a key of another motion");
        int later=(int)xOf.invoke(lanes,1000L);
        mouse.accept(new int[]{MouseEvent.MOUSE_PRESSED,actorX,rowY.applyAsInt(2)},InputEvent.BUTTON1_DOWN_MASK);
        mouse.accept(new int[]{MouseEvent.MOUSE_DRAGGED,(actorX+later)/2,rowY.applyAsInt(2)},InputEvent.BUTTON1_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK);
        mouse.accept(new int[]{MouseEvent.MOUSE_DRAGGED,later,rowY.applyAsInt(2)},InputEvent.BUTTON1_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK);
        mouse.accept(new int[]{MouseEvent.MOUSE_RELEASED,later,rowY.applyAsInt(2)},InputEvent.SHIFT_DOWN_MASK);
        posed=(Show.Def)currentDef.invoke(editor);
        java.util.List<Timeline.Key> actorKeys=posed.motions().get(0).track().keys(), otherKeys=posed.motions().get(1).track().keys();
        int moved=actorKeys.get(2).ms()-800;
        check(Math.abs(moved-200)<=15 && otherKeys.get(1).ms()-400==moved && actorKeys.get(1).ms()==400 && otherKeys.get(0).ms()==0,
            "both keys moved the same: "+actorKeys+" "+otherKeys);
        checkpoint.invoke(editor);
        // ---- copied keys are pasted at the playhead with the same spacing
        var copy=TimelineEditor.class.getDeclaredMethod("copyItems");copy.setAccessible(true);
        var paste=TimelineEditor.class.getDeclaredMethod("pasteItems");paste.setAccessible(true);
        copy.invoke(editor);
        cursorField.setInt(editor,2000);
        paste.invoke(editor);
        posed=(Show.Def)currentDef.invoke(editor);
        actorKeys=posed.motions().get(0).track().keys();otherKeys=posed.motions().get(1).track().keys();
        check(actorKeys.size()==4 && otherKeys.size()==3 && otherKeys.get(2).ms()==2000 && actorKeys.get(3).ms()==2400,
            "pasted at the playhead: "+actorKeys+" "+otherKeys);
        checkpoint.invoke(editor);
        undoEdit.invoke(editor,false);
        posed=(Show.Def)currentDef.invoke(editor);
        check(posed.motions().get(0).track().keys().size()==3,"⌘Z takes back the paste");
        // ---- the work range: B/N at the playhead, Shift-drag on the ruler, Play repeats it, export starts with it
        cursorField.setInt(editor,300);editor.setRange(true);
        cursorField.setInt(editor,600);editor.setRange(false);
        check(editor.hasRange() && editor.rangeStart()==300 && editor.rangeEnd()==600,"range from the playhead");
        check(((JButton)field(editor,"showRange")).getToolTipText().contains("300"),"the range is shown in the button's tooltip");
        cursorField.setInt(editor,200);editor.setRange(false);
        check(editor.rangeStart()==0 && editor.rangeEnd()==200,"an end before the start lets the start go");
        JComponent lane=lanes;
        var xAt=lane.getClass().getDeclaredMethod("x",long.class);xAt.setAccessible(true);
        int x100=(Integer)xAt.invoke(lane,100L), x500=(Integer)xAt.invoke(lane,500L);
        long when=System.currentTimeMillis();
        lane.dispatchEvent(new MouseEvent(lane,MouseEvent.MOUSE_PRESSED,when,InputEvent.BUTTON1_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK,x100,8,1,false,MouseEvent.BUTTON1));
        lane.dispatchEvent(new MouseEvent(lane,MouseEvent.MOUSE_DRAGGED,when+1,InputEvent.BUTTON1_DOWN_MASK|InputEvent.SHIFT_DOWN_MASK,x500,8,0,false,0));
        lane.dispatchEvent(new MouseEvent(lane,MouseEvent.MOUSE_RELEASED,when+2,InputEvent.SHIFT_DOWN_MASK,x500,8,1,false,MouseEvent.BUTTON1));
        check(Math.abs(editor.rangeStart()-100)<=5 && Math.abs(editor.rangeEnd()-500)<=5,"Shift-drag on the ruler: "+editor.rangeStart()+"-"+editor.rangeEnd());
        var start=TimelineEditor.class.getDeclaredMethod("startPlayback",boolean.class);start.setAccessible(true);
        var pulse=TimelineEditor.class.getDeclaredMethod("pulse");pulse.setAccessible(true);
        var playingField=TimelineEditor.class.getDeclaredField("playing");playingField.setAccessible(true);
        var anchor=TimelineEditor.class.getDeclaredField("playAnchorNs");anchor.setAccessible(true);
        cursorField.setInt(editor,0);
        start.invoke(editor,true);
        check(playingField.getBoolean(editor) && cursorField.getInt(editor)==editor.rangeStart(),"Play starts at the range's start");
        anchor.setLong(editor,System.nanoTime()-450_000_000L);   // 100 + 450 ms: past the range's end
        pulse.invoke(editor);
        check(playingField.getBoolean(editor) && cursorField.getInt(editor)<200,"the range repeats: "+cursorField.getInt(editor));
        var repeat=TimelineEditor.class.getDeclaredField("repeatRange");repeat.setAccessible(true);
        ((JCheckBoxMenuItem)repeat.get(editor)).setSelected(false);
        anchor.setLong(editor,System.nanoTime()-450_000_000L);
        pulse.invoke(editor);
        check(!playingField.getBoolean(editor) && cursorField.getInt(editor)==editor.rangeEnd(),"without Repeat Range, Play stops at its end");
        Class<?> choice=java.util.Arrays.stream(MovieExportDialog.class.getDeclaredClasses())
            .filter(c->c.getSimpleName().equals("ClipChoice")).findFirst().orElseThrow();
        var makeChoice=choice.getDeclaredConstructor(Timeline.Clip.class,Show.Def.class);makeChoice.setAccessible(true);
        var makeDialog=MovieExportDialog.class.getDeclaredConstructor(OStack.class,OCard.class,choice,boolean.class,int[].class);
        makeDialog.setAccessible(true);
        var settings=(MovieExportDialog)makeDialog.newInstance(stack,card,makeChoice.newInstance(null,currentDef.invoke(editor)),true,
            new int[]{editor.rangeStart(),editor.rangeEnd()});
        var fromSpinner=MovieExportDialog.class.getDeclaredField("from");fromSpinner.setAccessible(true);
        var toSpinner=MovieExportDialog.class.getDeclaredField("to");toSpinner.setAccessible(true);
        check(((JSpinner)fromSpinner.get(settings)).getValue().equals(editor.rangeStart())
            && ((JSpinner)toSpinner.get(settings)).getValue().equals(editor.rangeEnd()),
            "the GIF/MP4 dialog starts with the range");
        // ---- folding a part keeps its motion; Apply saves and nothing is left to apply
        var toggleFold=TimelineEditor.class.getDeclaredMethod("toggleFold",int.class);toggleFold.setAccessible(true);
        toggleFold.invoke(editor,0);
        check(((java.util.List<?>)rows.get(editor)).size()==5,"a folded part shows one row");
        toggleFold.invoke(editor,0);
        ((JButton)field(editor,"showApply")).doClick();
        check(card.shows.get(0).motions().size()==2 && unapplied.getText().isEmpty(),"Apply saves the motions; nothing is left to apply");
        if (System.getProperty("out")!=null) {
            Path dir=Path.of(System.getProperty("out"));Files.createDirectories(dir);
            editor.validate();
            Container content=editor.getContentPane();
            BufferedImage image=new BufferedImage(content.getWidth(),content.getHeight(),2);
            Graphics2D g=image.createGraphics();content.paint(g);g.dispose();
            javax.imageio.ImageIO.write(image,"png",dir.resolve("timeline-editor.png").toFile());
        }
        editor.clearRange();
        check(!editor.hasRange() && !((JButton)field(editor,"showRange")).getToolTipText().contains("300"),"Clear Range");
        // ---- motion presets: Fade In and Slide In put two keyframes from the playhead; the Add menu lists them
        var fillAdd=TimelineEditor.class.getDeclaredMethod("fillAddMenu",JPopupMenu.class);fillAdd.setAccessible(true);
        JPopupMenu addMenu=new JPopupMenu();
        fillAdd.invoke(editor,addMenu);
        JMenu presetMenu=(JMenu)java.util.Arrays.stream(addMenu.getComponents()).filter(c->"showPresets".equals(c.getName())).findFirst().orElse(null);
        check(presetMenu!=null && presetMenu.getItemCount()==3,"the Add menu has the motion presets");
        Timeline.Target actorTarget=Timeline.Target.of(actor);
        cursorField.setInt(editor,1000);
        check(editor.applyPreset(TimelineEditor.Preset.FADE_IN,0,actorTarget,500,null)==null,"Fade In added");
        cursorField.setInt(editor,3000);
        check(editor.applyPreset(TimelineEditor.Preset.SLIDE_IN,0,actorTarget,600,TimelineEditor.Side.RIGHT)==null,"Slide In added");
        posed=(Show.Def)currentDef.invoke(editor);
        Timeline.Track fade=null, slide=null;
        for (Show.Motion motion:posed.motions())
            if (motion.track().target().equals(actorTarget))
                if (motion.track().property()==Timeline.Property.OPACITY) fade=motion.track();
                else if (motion.track().property()==Timeline.Property.POSITION) slide=motion.track();
        check(fade!=null && fade.keys().size()==2 && fade.keys().get(0).equals(new Timeline.Key(1000,0,0,Timeline.Curve.LINEAR))
            && fade.keys().get(1).ms()==1500 && fade.keys().get(1).x()==100,"fade keys: "+fade);
        check(Math.abs(fade.at(1250_000).x()-50)<1e-9 && fade.at(0).x()==0,"faded in from the playhead, hidden before it");
        var slideKeys=slide.keys();
        Timeline.Key arrive=slideKeys.get(slideKeys.size()-1), enter=slideKeys.get(slideKeys.size()-2);
        check(enter.ms()==3000 && enter.curve()==Timeline.Curve.EASE_OUT && enter.x()==stack.width+actor.width/2.0
            && arrive.ms()==3600 && arrive.x()==slideKeys.get(slideKeys.size()-3).x(),"slide in from the right to where the part was: "+slideKeys);
        check(slide.at(3300_000).x()-arrive.x()<(enter.x()-arrive.x())/2,"ease out: more than half way at half time");
        editor.dispose();
        card.shows=java.util.List.of();
        AuthDialog.authDialog.dispose();
        AuthDialog.openAuthDialog(frame,"card",card);
        check(GifAnimationSwingTest.find(AuthDialog.authDialog,"timeline")==null,"Card Info has one entry for animation: Timeline…");
        ((JButton)GifAnimationSwingTest.find(AuthDialog.authDialog,"showTimeline")).doClick();
        TimelineEditor cardEditor=null;
        for(Window window:Window.getWindows()) if(window instanceof TimelineEditor e && e.isVisible()) cardEditor=e;
        JButton action=cardEditor==null?null:(JButton)GifAnimationSwingTest.find(cardEditor,"showCardAnimations");
        check(action!=null && action.isEnabled(),"the card's own animations open from the Timeline editor");
        action.doClick();
        for(Window window:Window.getWindows()) if(window instanceof TimelineDialog d && d.isVisible()) dialog=d;
        check(dialog!=null,"timeline editor opens");
        ((JTextField)field("timelineName")).setText("Swing move");
        press("timelineAddTrack");
        JSlider ruler=(JSlider)field("timelineRuler");ruler.setValue(1000);
        press("timelineAddKey");
        JTable keys=(JTable)field("timelineKeys");
        keys.getModel().setValueAt("155",1,1);keys.getModel().setValueAt("90",1,2);
        ruler.setValue(0);ruler.setValue(1000);
        check(stack.animations.pose(actor,card).dx==125&&card.timelines.isEmpty(),"scrub is a draft preview");
        press("timelineApply");
        check(card.timelines.size()==1&&stack.authoringUndo.canUndo(),"authoring Apply records undo");
        check(stack.authoringUndo.restore(false)&&card.timelines.isEmpty(),"undo removes timeline");
        check(stack.authoringUndo.restore(true)&&card.timelines.size()==1,"redo restores timeline");
        String output=System.getProperty("out");
        if (output!=null) {
            Path dir=Path.of(output);Files.createDirectories(dir);
            dialog.validate();
            Container content=dialog.getContentPane();
            BufferedImage image=new BufferedImage(content.getWidth(),content.getHeight(),2);
            Graphics2D g=image.createGraphics();content.paint(g);g.dispose();
            javax.imageio.ImageIO.write(image,"png",dir.resolve("timeline-dialog.png").toFile());
        }
        dialog.dispose();cardEditor.dispose();AuthDialog.authDialog.dispose();
        Timeline.Clip authored=card.timelines.get(0);
        var rotation=TimelineTest.track(actor,Timeline.Property.ROTATION,TimelineTest.key(0,90,0));
        card.timelines=java.util.List.of(TimelineTest.clip(authored.name(),Timeline.Trigger.SCRIPT,null,authored.tracks().get(0),rotation),
            TimelineTest.clip("Click marker",Timeline.Trigger.MOUSE_UP,actor,TimelineTest.track(actor,Timeline.Property.OPACITY,TimelineTest.key(0,50,0))));
        stack.animations.timeline(card,authored.name(),"seek",1000);
        AnimationDesktop.changed(stack);
        BufferedImage drawn=VisualEffectsTest.desktop(frame);
        int red=GifAnimationSwingTest.pixel(drawn,155,74);
        check((red>>>16&255)>200 && (red&255)<64,"rotated Swing pixels at transformed coordinates "+Integer.toHexString(red));
        check(GifAnimationSwingTest.pixel(drawn,20,16)==0xffffffff,"original coordinates are clear");
        // Pump only the queued mouseUp; the native input path must still resolve the transformed component.
        TTalk.talk=null;TTalk.idle=true;
    }
    public static void main(String[] args) throws Exception {
        try {
            SwingUtilities.invokeAndWait(()->{try{create();}catch(Exception e){throw new RuntimeException(e);}});
            Point point=SwingUtilities.convertPoint(frame.mainPane,Host.get().toPhysical(155),Host.get().toPhysical(74),frame);
            EventQueue events=Toolkit.getDefaultToolkit().getSystemEventQueue();
            long now=System.currentTimeMillis();
            events.postEvent(new MouseEvent(frame,MouseEvent.MOUSE_PRESSED,now,InputEvent.BUTTON1_DOWN_MASK,
                point.x,point.y,1,false,MouseEvent.BUTTON1));
            events.postEvent(new MouseEvent(frame,MouseEvent.MOUSE_RELEASED,now+1,0,
                point.x,point.y,1,false,MouseEvent.BUTTON1));
            SwingUtilities.invokeAndWait(()->{});
            boolean delivered;
            synchronized(TTalk.messageList) {
                delivered=TTalk.messageList.stream().anyMatch(m -> m.object==actor && m.message.equals("mouseUp"));
                TTalk.messageList.clear();
            }
            check(delivered,"native click reaches the rotated button's mouseUp");
            colourKeys();
            cameraKeys();
            beatKeys();
            System.out.println("TimelineSwingTest OK");
        } finally {
            SwingUtilities.invokeAndWait(()->{
                if (stack!=null) stack.animations.clear();
                for(Window window:Window.getWindows()) window.dispose();
            });
        }
        System.exit(0);
    }
}
