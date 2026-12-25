import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * The values a timeline can move since December 2026 (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2): the overshoot curve (past the
 * last key and back, held to what the value can be); effect amounts of a part or of the card itself put into its own
 * effects (in place of the same effect, after the others, left out at their neutral amount); a field's text colour; any 3D
 * node's place, turn (with a roll) and size, a light's intensity and colour, the card's 3D look (exposure …) where they are
 * drawn while the node keeps its own; what each kind of target takes; saving them and the timelineValues need.
 */
public class ShowValuesTest {
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
    private static boolean refused(Runnable r) {
        try { r.run(); return false; } catch (IllegalArgumentException e) { return true; }
    }
    private static Timeline.Key key(int ms,double x) { return new Timeline.Key(ms,x,0,Timeline.Curve.LINEAR); }
    private static Timeline.Track line(Timeline.Target target,Timeline.Property property,double from,double to) {
        return new Timeline.Track(target,property,List.of(key(0,from),key(1000,to)));
    }

    public static void main(String[] args) throws Exception {
        // ---- the overshoot curve: past the end and back
        Timeline.Curve over=Timeline.Curve.OVERSHOOT;
        double most=0;
        for (int i=1;i<100;i++) most=Math.max(most,over.apply(i/100.0));
        check(over.apply(0)==0 && Math.abs(over.apply(1)-1)<1e-12 && most>1.05 && most<1.2,"overshoot goes about 10 % past: "+most);
        Timeline.Target button=new Timeline.Target(0,"button",1), field=new Timeline.Target(0,"field",2), node=new Timeline.Target(0,Timeline.NODE3D,5);
        Timeline.Track pop=new Timeline.Track(button,Timeline.Property.SCALE,List.of(new Timeline.Key(0,100,100,over),new Timeline.Key(1000,200,200,Timeline.Curve.LINEAR)));
        check(pop.at(800_000).x()>200,"a scale overshoots its last key: "+pop.at(800_000).x());
        Timeline.Track fade=new Timeline.Track(button,Timeline.Property.OPACITY,List.of(new Timeline.Key(0,0,0,over),key(1000,100)));
        check(fade.at(800_000).x()==100,"an opacity is held to 100");
        check(pop.added() && !line(button,Timeline.Property.OPACITY,0,100).added(),"the overshoot is new to older readers");

        // ---- what each kind of target takes
        check(refused(()->line(button,Timeline.Property.TEXT_COLOR,0,1)),"a button has no text colour here");
        check(!refused(()->line(field,Timeline.Property.TEXT_COLOR,0xFF000000L,0xFFFFFFFFL)),"a field has");
        check(!refused(()->line(Timeline.CARD_TARGET,Timeline.Property.BLUR,0,8)),"the card's effects");
        check(refused(()->line(Timeline.CARD_TARGET,Timeline.Property.POSITION,0,8)),"the card itself does not move");
        check(refused(()->line(button,Timeline.Property.EXPOSURE3D,0,1)) && !refused(()->line(Timeline.CARD_TARGET,Timeline.Property.EXPOSURE3D,0,1)),
            "the 3D look is the card's");
        check(refused(()->line(button,Timeline.Property.BLUR,0,40)),"blur up to 32");
        check(!refused(()->new Timeline.Track(node,Timeline.Property.SCALE3D,List.of(new Timeline.Key(0,100,200,300,Timeline.Curve.LINEAR)))),"a node's size in x, y and z");
        check(!refused(()->new Timeline.Track(node,Timeline.Property.TURN3D,List.of(new Timeline.Key(0,30,-10,45,Timeline.Curve.LINEAR)))),"a turn with a roll");
        check(refused(()->line(button,Timeline.Property.LIGHT3D,0,1)),"a light is a 3D node");

        // ---- effects put together
        VisualEffects own=VisualEffects.parse("brightness 120; grayscale 30",100);
        java.util.EnumMap<Timeline.Property,Timeline.Key> values=new java.util.EnumMap<>(Timeline.Property.class);
        values.put(Timeline.Property.BRIGHTNESS,key(0,150));
        values.put(Timeline.Property.BLUR,key(0,2.5));
        check(AnimationSession.animatedEffects(own,values).text.equals("brightness 150; grayscale 30; blur 2.5"),
            "in place of the same effect, the others after: "+AnimationSession.animatedEffects(own,values).text);
        values.put(Timeline.Property.BRIGHTNESS,key(0,100));
        check(AnimationSession.animatedEffects(own,values).text.equals("grayscale 30; blur 2.5"),"a neutral amount is left out");
        check(AnimationSession.animatedEffects(own,values)==AnimationSession.animatedEffects(own,values),"the same amounts, the same effects");
        check(AnimationSession.animatedEffects(VisualEffects.parse("<filter><feGaussianBlur stdDeviation='2'/></filter>",100),values)==null,"SVG markup is left alone");

        // ---- played on a card
        Path root=Files.createTempDirectory("hz-show-values"), folder=root.resolve("Values.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        PlayerSim sim=PlayerSim.open(folder.toString());
        OStack stack=HZ.stack();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        CorePlayerTest.msg(sim,"doMenu \"New Field\"");
        OCard card=stack.curCard;
        OField text=null;
        for (OObject o:card.stacking()) if (o instanceof OField f) text=f;
        check(text!=null,"a field on the new card");
        Timeline.Target textTarget=Timeline.Target.of(text);
        CorePlayerTest.msg(sim,"create model3D \"Box\"");
        CorePlayerTest.msg(sim,"create light3D \"Lamp\"");
        CorePlayerTest.msg(sim,"set the intensity of light3D \"Lamp\" to 1");
        ONode3D box=null, lamp=null;
        for (ONode3D n:Node3DTrack.nodes(card)) { if (n.name.equals("Box")) box=n; if (n.name.equals("Lamp")) lamp=n; }
        check(box!=null && lamp!=null,"the nodes: "+Node3DTrack.nodes(card));
        Timeline.Target boxTarget=Node3DTrack.target(box), lampTarget=Node3DTrack.target(lamp);
        Show.Def show=new Show.Def("Values",false,Show.Start.MANUAL,null,false,1000,null,List.of(),List.of(
            new Show.Motion(0,line(Timeline.CARD_TARGET,Timeline.Property.BRIGHTNESS,100,200)),
            new Show.Motion(0,line(Timeline.CARD_TARGET,Timeline.Property.EXPOSURE3D,0,2)),
            new Show.Motion(0,line(textTarget,Timeline.Property.BLUR,0,8)),
            new Show.Motion(0,line(textTarget,Timeline.Property.TEXT_COLOR,0xFF000000L,0xFFFFFFFFL)),
            new Show.Motion(0,new Timeline.Track(boxTarget,Timeline.Property.POSITION3D,List.of(new Timeline.Key(0,0,0,0,Timeline.Curve.LINEAR),new Timeline.Key(1000,2,0,0,Timeline.Curve.LINEAR)))),
            new Show.Motion(0,new Timeline.Track(boxTarget,Timeline.Property.SCALE3D,List.of(new Timeline.Key(0,100,100,100,Timeline.Curve.LINEAR),new Timeline.Key(1000,300,300,300,Timeline.Curve.LINEAR)))),
            new Show.Motion(0,new Timeline.Track(boxTarget,Timeline.Property.TURN3D,List.of(new Timeline.Key(0,0,0,0,Timeline.Curve.LINEAR),new Timeline.Key(1000,180,0,0,Timeline.Curve.LINEAR)))),
            new Show.Motion(0,line(lampTarget,Timeline.Property.LIGHT3D,1,3)),
            new Show.Motion(0,line(lampTarget,Timeline.Property.LIGHT_COLOR3D,0xFFFFFFFFL,0xFFFF0000L))),
            List.of(),List.of());
        card.shows=List.of(show);
        AnimationSession session=stack.animations;
        session.previewShow(show,card,500_000);
        check(AnimationSession.effects(card).text.equals("brightness 150"),"the card's brightness half way: "+AnimationSession.effects(card).text);
        check(AnimationSession.effects(text).text.equals("blur 4"),"the field's blur: "+AnimationSession.effects(text).text);
        java.awt.Color grey=AnimationSession.textColour(text,java.awt.Color.BLACK);
        check(Math.abs(grey.getRed()-128)<=1 && grey.getRed()==grey.getBlue(),"the text colour half way: "+grey);
        text.effects=VisualEffects.parse("blur 2; grayscale 30",100);
        check(AnimationSession.effects(text).text.equals("blur 4; grayscale 30"),"in the field's own effects: "+AnimationSession.effects(text).text);
        Scene3DPart part=Scene3DPanorama.shown(card);
        Node3DTrack.prepare(part,part.shownNodes());
        float[] world=box.world();
        check(Math.abs(world[12]-1)<1e-4 && box.position[0]==0,"the box drawn half way, its own place kept: "+world[12]+" "+box.position[0]);
        float[] x=Math3D.rotate(Node3DTrack.transform(box,box.animated)[1],new float[]{1,0,0});
        check(Math.abs(x[2]-1)<1e-4 || Math.abs(x[2]+1)<1e-4,"turned 90° half way: "+java.util.Arrays.toString(x));
        check(Math.abs(Node3DTrack.transform(box,box.animated)[2][1]-2)<1e-4,"twice its size");
        check(Math.abs(Node3DTrack.intensity(lamp)-2)<1e-4 && lamp.intensity==1,"the lamp's intensity");
        check((Node3DTrack.lightColour(lamp)&0xFFFFFF)==0xFF8080,"the lamp's colour: "+Integer.toHexString(Node3DTrack.lightColour(lamp)));
        check(Math.abs(Node3DTrack.look(part,stack.look3D).exposure-1)<1e-4,"the 3D look's exposure");
        check(Node3DTrack.liveKey(part)!=0,"the picture's key follows the timeline");
        session.previewShow(show,card,0);
        check(AnimationSession.effects(card).text.isEmpty() && AnimationSession.effects(text).text.equals("grayscale 30"),
            "at the neutral amounts: own effects ("+AnimationSession.effects(card).text+")");
        session.previewShow(null,card,0);
        Node3DTrack.prepare(part,part.shownNodes());
        check(box.animated==null && Math.abs(box.world()[12])<1e-6 && AnimationSession.effects(card)==card.effects,"stopped: their own again");

        // ---- a node's turn back from its rotation, its own values as a first key
        double[] turn=Node3DTrack.turn(Node3DTrack.rotation(30,-10,20));
        check(Math.abs(turn[0]-30)<1e-3 && Math.abs(turn[1]+10)<1e-3 && Math.abs(turn[2]-20)<1e-3,"heading, pitch, roll back: "+java.util.Arrays.toString(turn));
        CorePlayerTest.msg(sim,"set the position of model3D \"Box\" to 1,2,3");
        double[] place=Node3DTrack.own(box,Timeline.Property.POSITION3D);
        check(place[0]==1 && place[1]==2 && place[2]==3,"its own place");

        // ---- saved, and the need
        var out=new StackXml.Utf8Out(4096);
        XmlOut xml=Platform.get().xmlOut(out);
        xml.writeStartElement("root");
        Show.write(xml,List.of(show));
        xml.writeEndElement();
        xml.close();
        XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(out.toByteArray())));
        List<Show.Def> read=new java.util.ArrayList<>();
        while (in.hasNext()) if (in.next()==XmlIn.START_ELEMENT && in.getLocalName().equals("shows")) read.addAll(Show.read(in));
        check(read.equals(List.of(show)),"the new values round trip");
        card.shows=List.of();
        stack.shows=List.of(new Show.Def("Plain",true,Show.Start.MANUAL,null,false,1000,null,List.of(),
            List.of(new Show.Motion(card.id,line(textTarget,Timeline.Property.OPACITY,0,100))),List.of(),List.of()));
        check(!StackFormat.needsToWrite(stack).contains("timelineValues"),"no need for the old values");
        stack.shows=List.of(new Show.Def("New",true,Show.Start.MANUAL,null,false,1000,null,List.of(),
            List.of(new Show.Motion(card.id,line(Timeline.CARD_TARGET,Timeline.Property.HUE,0,90))),List.of(),List.of()));
        check(StackFormat.needsToWrite(stack).contains("timelineValues") && StackFormat.KNOWN_NEEDS.contains("timelineValues"),
            "a new value needs timelineValues");
        stack.shows=List.of();
        System.out.println("ShowValuesTest OK");
    }
}
