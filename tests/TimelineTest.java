import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Exercise named clips through HyperTalk, composition, navigation, persistence and object identity. */
public class TimelineTest {
    static void check(boolean ok,String message) { if(!ok) throw new AssertionError(message); }
    static Timeline.Track track(OObject target,Timeline.Property p,Timeline.Key... keys) {
        return new Timeline.Track(Timeline.Target.of(target),p,List.of(keys));
    }
    static Timeline.Key key(int ms,double x,double y) { return new Timeline.Key(ms,x,y,Timeline.Curve.LINEAR); }
    static Timeline.Clip clip(String name,Timeline.Trigger event,OObject source,Timeline.Track... tracks) {
        return new Timeline.Clip(name,1000,0,1,event,source==null?null:Timeline.Target.of(source),List.of(tracks));
    }
    /** Ease in only speeds up, ease out only slows down; both are saved, and a curve name from a later version reads as linear. */
    static void curves(OButton part) throws Exception {
        java.util.function.Function<Timeline.Curve,Double> quarter=curve->
            track(part,Timeline.Property.OPACITY,new Timeline.Key(0,0,0,curve),key(1000,100,0)).at(250_000).x();
        check(Math.abs(quarter.apply(Timeline.Curve.LINEAR)-25)<1e-9,"linear");
        check(Math.abs(quarter.apply(Timeline.Curve.EASE_IN)-6.25)<1e-9,"ease in starts slowly: "+quarter.apply(Timeline.Curve.EASE_IN));
        check(Math.abs(quarter.apply(Timeline.Curve.EASE_OUT)-43.75)<1e-9,"ease out starts fast: "+quarter.apply(Timeline.Curve.EASE_OUT));
        check(Math.abs(quarter.apply(Timeline.Curve.EASE)-15.625)<1e-9,"ease in and out is unchanged");
        for (Timeline.Curve curve:Timeline.Curve.values())
            check(curve==Timeline.Curve.HOLD || Math.abs(curve.apply(1)-1)<1e-12 && curve.apply(0)==0,"curve ends: "+curve);
        var clip=clip("Curves",Timeline.Trigger.SCRIPT,null,
            track(part,Timeline.Property.POSITION,new Timeline.Key(0,0,0,Timeline.Curve.EASE_IN),
                new Timeline.Key(500,10,0,Timeline.Curve.EASE_OUT),key(1000,20,0)));
        var out=new StackXml.Utf8Out(1024);
        XmlOut xml=Platform.get().xmlOut(out);
        xml.writeStartElement("root");
        Timeline.write(xml,java.util.List.of(clip));
        xml.writeEndElement();
        xml.close();
        String text=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        check(text.contains("EASE_IN") && text.contains("EASE_OUT"),"curves saved by name");
        for (String saved:new String[]{text,text.replace("EASE_OUT","SPRING_LATER")}) {
            XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(saved.getBytes(java.nio.charset.StandardCharsets.UTF_8))));
            java.util.List<Timeline.Clip> read=new java.util.ArrayList<>();
            while (in.hasNext()) if (in.next()==XmlIn.START_ELEMENT && in.getLocalName().equals("timelines")) read.addAll(Timeline.read(in));
            var keys=read.get(0).tracks().get(0).keys();
            check(keys.get(0).curve()==Timeline.Curve.EASE_IN,"ease in read back");
            check(keys.get(1).curve()==(saved.equals(text)?Timeline.Curve.EASE_OUT:Timeline.Curve.LINEAR),"ease out / unknown curve read back: "+keys.get(1));
        }
    }

    public static void main(String[] args) throws Exception {
        Path folder=Files.createTempDirectory("hz-timeline").resolve("Timeline.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        PlayerSim sim=PlayerSim.open(folder.toString());
        OStack stack=HZ.stack();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard card=stack.curCard;
        OButton actor=new OButton(card,card.newPartId());
        actor.name="Actor";actor.left=10;actor.top=10;actor.width=40;actor.height=20;actor.style=2;actor.showName=false;
        actor.bgColor=java.awt.Color.RED;actor.setScript("on mouseUp\n  breakpoint\nend mouseUp");
        card.partsList.add(actor);card.btnList.add(actor);
        curves(actor);
        OField field=new OField(card,card.newPartId());
        field.left=80;field.top=10;field.width=50;field.height=20;
        card.partsList.add(field);card.fldList.add(field);
        OShape shape=OShape.create(card,card.newPartId(),"rectangle");
        shape.left=80;shape.top=45;shape.width=40;shape.height=15;
        card.shapeList.add(shape);
        OPanel group=card.newPanel("Assembly");
        shape.panelId=group.id;field.panelId=group.id;
        Timeline.Clip movement=clip("Main Move",Timeline.Trigger.SCRIPT,null,
            track(actor,Timeline.Property.POSITION,key(0,30,20),key(1000,150,100)),
            track(actor,Timeline.Property.ROTATION,key(0,0,0),key(1000,180,0)),
            track(actor,Timeline.Property.SCALE,key(0,100,100),key(1000,200,100)),
            track(group,Timeline.Property.POSITION,key(0,105,35),key(1000,165,95)),
            track(shape,Timeline.Property.OPACITY,new Timeline.Key(0,100,0,Timeline.Curve.EASE),key(1000,0,0)),
            track(field,Timeline.Property.VISIBLE,key(0,1,0),key(1000,0,0)));
        Timeline.Clip click=clip("Clicked",Timeline.Trigger.MOUSE_UP,actor,
            track(actor,Timeline.Property.OPACITY,key(0,25,0)));
        Timeline.Clip open=clip("Opening",Timeline.Trigger.OPEN_CARD,null,
            track(field,Timeline.Property.SCALE,key(0,100,100)));
        Timeline.Clip idle=new Timeline.Clip("Waiting",1000,100,0,Timeline.Trigger.IDLE,null,
            List.of(track(shape,Timeline.Property.SCALE,key(0,100,100),key(1000,200,200))));
        card.timelines=List.of(movement,click,open,idle);
        stack.changed=card.changed=false;
        AnimationSession session=stack.animations;

        CorePlayerTest.msg(sim,"animation seek \"main move\" to 250+250");
        check(session.timeline(card,"Main Move","status",0).equals("paused"),"HyperTalk seek to a paused frame");
        var pose=session.pose(actor,card);
        check(pose.dx==60 && pose.dy==40 && !pose.transform.translatedOnly(),"interpolated position, rotation and nonuniform scale");
        check(session.pose(field,card).dx==30&&session.pose(shape,card).dy==30,"panel moves every member");
        check(Math.abs(session.pose(shape,card).alpha-.5f)<.001,"shape opacity interpolation");
        check(HeadlessPointer.partAt(90,40,new boolean[1])==actor&&HeadlessPointer.partAt(12,12,new boolean[1])!=actor,"inverse transform for hit testing");

        actor.setScript("on mouseUp\n put \"clicked\"\nend mouseUp");
        card.changed=false;
        sim.click(90,42);
        check(session.timeline(card,"Clicked","status",0).equals("playing")&&session.pose(actor,card).alpha==.25f,"mouseUp clip starts before normal handler");
        CorePlayerTest.msg(sim,"animation status \"Clicked\"\nput the result");
        check(sim.posts.contains("msg: playing"),"HyperTalk status in the result: "+sim.posts);
        CorePlayerTest.msg(sim,"animation reset \"Clicked\"");
        check(session.pose(actor,card).alpha==1,"reset releases only that animation's overrides");
        CorePlayerTest.msg(sim,"animation seek \"Main Move\" to 1000");
        check(!session.pose(field,card).visible && field.getVisible(),"runtime visibility only");
        CorePlayerTest.msg(sim,"animation play \"Main Move\"");
        sim.sleep(300_000_000);sim.turns(3);
        CorePlayerTest.msg(sim,"animation stop \"Main Move\"");
        long position=Long.parseLong(session.timeline(card,"Main Move","time",0));
        check(position>=300 && position<1000,"play restarts after the end");
        sim.sleep(300_000_000);sim.turns(3);
        check(Long.parseLong(session.timeline(card,"Main Move","time",0))==position,"stop holds the pose");
        check(!stack.changed&&!card.changed,"playback did not change saved flags");

        session.preview(card,movement,1000,false);
        check(!session.pose(field,card).visible,"preview evaluates draft independently");
        session.preview(card,null,0,false);
        check(session.pose(field,card).visible,"closing preview restores script playback");

        AnimationSession.event("openCard",card);
        sim.sleep(200_000_000);sim.turns(4);
        long idleBefore=Long.parseLong(session.timeline(card,"Waiting","time",0));
        AnimationSession.event("idle",card);
        check(Long.parseLong(session.timeline(card,"Waiting","time",0))>=idleBefore,"idle does not restart a running clip");
        int id=card.id;
        CorePlayerTest.msg(sim,"go first card");
        CorePlayerTest.msg(sim,"go card id "+id);
        check(Long.parseLong(session.timeline(card,"Main Move","time",0))==position,"card return retains runtime time");
        check(session.timeline(card,"Opening","status",0).equals("paused"),"first openCard does not restart on return");

        stack.saveXML=XMLwrite.withoutAutosave(stack);
        card.changed=true;
        check(stack.saveXML.saveStackNow(),"timeline saves with card");
        PlayerSim reopened=PlayerSim.open(folder.toString());
        CorePlayerTest.msg(reopened,"go card id "+id);
        OCard saved=HZ.stack().curCard;
        check(saved.timelines.equals(card.timelines),"all timeline definitions round-trip");
        check(saved.GetBtn("Actor").left==10 && HZ.stack().animations.timeline(saved,"Main Move","status",0).equals("stopped"),"saved model and fresh runtime are independent");
        System.out.println("TimelineTest OK");
    }
}
