import java.awt.Color;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

public class TimelineSoundPathTest {
    private static final String NAME="Sound Path";
    private static final class Sound implements TimelineAudio {
        long time, seek;
        String state="blocked";
        boolean closed;
        @Override public void play(long at){time=seek=at;}
        @Override public long timeUs(){return time;}
        @Override public String state(){return state;}
        @Override public String error(){return "test audio error";}
        @Override public void close(){closed=true;}
    }
    private static final class Sim extends PlayerSim {
        Sound sound;
        @Override public TimelineAudio openTimelineAudio(OStack stack,Timeline.Audio audio) {
            return sound=new Sound();
        }
    }
    private static void check(boolean ok,String message) { if(!ok)throw new AssertionError(message); }
    private static void closeTo(double got,double expected,double tolerance,String message) {
        check(Math.abs(got-expected)<=tolerance,message+": "+got+" instead of "+expected);
    }
    static byte[] wav(int seconds) {
        int rate=16000, size=seconds*rate*2;
        ByteBuffer b=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R','I','F','F'}).putInt(36+size).put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16);
        b.putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
        b.put(new byte[]{'d','a','t','a'}).putInt(size);
        for(int i=0;i<seconds*rate;i++) {
            int ms=i*1000/rate, frequency=(ms/250)%2==0?330:550;
            double envelope=Math.min(1,Math.min(ms%250,250-ms%250)/20.0);
            b.putShort((short)(2500*envelope*Math.sin(2*Math.PI*frequency*i/rate)));
        }
        return b.array();
    }
    private static OButton button(OCard card,String name,int x,int y,Color color) {
        OButton button=new OButton(card,card.newPartId());button.name=name;
        button.left=x;button.top=y;button.width=36;button.height=16;
        button.style=2;button.showName=false;button.bgColor=color;
        card.partsList.add(button);card.btnList.add(button);
        return button;
    }
    private static Timeline.Clip build(OCard card, int duration) throws Exception {
        OShape guide=OShape.create(card,card.newPartId(),"motionPath");
        guide.name="Route";guide.left=40;guide.top=90;guide.pathData="M 0,0 L 30,0 L 30,90";
        card.shapeList.add(guide);
        MotionPath path=MotionPath.from(guide);
        closeTo(path.at(.5,true).y(),120,.01,"constant speed uses lengths of unequal segments");
        closeTo(path.at(.5,false).y(),90,.01,"parameter speed crosses the knot halfway");
        guide.pathData="M 0,0 C 0,90 120,90 120,0";
        path=MotionPath.from(guide);
        var middle=path.at(.5,true);
        closeTo(middle.x(),100,.4,"balanced cubic midpoint");
        closeTo(middle.y(),157.5,.4,"interpolate cubic geometry");
        closeTo(path.at(0,true).angle(),90,.001,"cubic tangent");
        guide.pathData="M 0,0 L 30,0 L 30,90";
        OButton back=button(card,"Red",10,10,Color.RED);
        OButton front=button(card,"Blue",20,10,Color.BLUE);
        OPanel panel=card.newPanel("Actors");
        back.panelId=front.panelId=panel.id;
        // The same WAV is portable in the exported .hzb; playback positions are kept separately.
        var wave=TimelineAudio.parse(wav(2));
        check(wave.durationMs()==2000&&wave.frames()==32000&&wave.sample(400,0)!=0,"16-bit WAV metadata and PCM");
        int audio=MediaImport.addTimelineAudio(card.stack.rsrc,"Original pulse",wave);
        var binding=new Timeline.PathBinding(Timeline.Target.of(guide),true,true,0,0);
        var follows=new Timeline.Track(Timeline.Target.of(panel),Timeline.Property.PATH,
            List.of(TimelineTest.key(0,0,0),TimelineTest.key(duration,100,0)),binding);
        var fade=TimelineTest.track(panel,Timeline.Property.OPACITY,TimelineTest.key(0,50,0));
        card.setScript("on animationMarker clipName, markerName, ms\n put clipName & \":\" & markerName & \":\" & ms\nend animationMarker");
        return new Timeline.Clip(NAME,duration,0,1,Timeline.Trigger.SCRIPT,null,List.of(follows,fade),
            new Timeline.Audio(audio,2000,100,20),List.of(new Timeline.Marker(0,"start"),new Timeline.Marker(400,"a"),new Timeline.Marker(600,"b")));
    }
    private static long time(OCard card) throws Exception {
        return Long.parseLong(card.stack.animations.timeline(card,NAME,"time",0));
    }

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("hz-timeline-audio"), folder=root.resolve("Timeline.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        Sim sim=new Sim();
        PlayerSim.open(sim,folder.toString(),"en");
        OStack stack=HZ.stack();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard card=stack.curCard;
        Timeline.Clip clip=build(card,3000);
        card.timelines=List.of(clip);
        AnimationSession session=stack.animations;
        if (args.length==2 && args[0].equals("--web")) {
            int id=card.id;
            OCard first=stack.GetCardbyId(stack.firstCard);
            first.setScript("on openCard\n go card id "+id+"\nend openCard");
            first.changed=true;card.changed=true;
            stack.saveXML=XMLwrite.withoutAutosave(stack);
            check(stack.saveXML.saveStackNow(),"fixture save");
            stack.curCard=first;
            WebExport.export(stack,new File("build/wasm-core/web-player"),new File(args[1]));
            return;
        }

        // A paused scrub places the object on the path with no audio and no marker dispatch.
        session.timeline(card,NAME,"seek",1500);
        var group=card.panelList.get(0);
        var blue=card.GetBtn("Blue");
        var pose=session.pose(blue,card);
        closeTo(pose.transform.px(38,18),70,1,"panel path x");
        closeTo(pose.transform.py(38,18),125,1,"relative member offset rotates with the panel");
        check(HeadlessPointer.partAt(70,125,new boolean[1])==blue,"transformed panel hits top overlapping member");
        check(HeadlessPointer.partAt(45,90,new boolean[1])==null,"editor-only guide does not take clicks");
        var rendered=CoreScaledIconTest.render(stack);
        int pixel=rendered.getRGB(69,123);
        check((pixel>>>16&255)>=122&&(pixel>>>16&255)<=133&&(pixel>>>8&255)>=122&&(pixel>>>8&255)<=133&&(pixel&255)>249,
            "panel alpha composites its overlap once: "+Integer.toHexString(pixel));
        check(blue.left==20&&blue.top==10&&group.getLeft()==10,"path and group transforms preserve model coordinates");
        check(sim.sound==null&&sim.posts.stream().noneMatch(v->v.contains(NAME+":")),"scrub is silent");

        stack.changed=card.changed=false;
        session.timeline(card,NAME,"reset",0);
        CorePlayerTest.msg(sim,"animation play \"Sound Path\"");
        sim.sleep(500_000_000);sim.turns(4);
        check(time(card)==100&&sim.sound.seek==0,"clock freezes at sound start during autoplay block");
        check(session.timeline(card,NAME,"status",0).equals("blocked"),"blocked state reaches scripts");
        sim.sound.state="playing";
        sim.sound.time=550_000;
        sim.turns(4);
        check(time(card)==670,"sound device position plus start and compensation drive all tracks");
        String start="msg: "+NAME+":start:0", a="msg: "+NAME+":a:400", b="msg: "+NAME+":b:600";
        check(sim.posts.indexOf(start)>=0&&sim.posts.indexOf(start)<sim.posts.indexOf(a)&&sim.posts.indexOf(a)<sim.posts.indexOf(b),
            "markers cross in chronological order despite a skipped frame: "+sim.posts);
        sim.sleep(90_000_000_000L);sim.turns(3);
        check(time(card)==670&&java.util.Collections.frequency(sim.posts,b)==1,"wall time cannot make audio pose drift or repeat a marker");

        Sound firstSound=sim.sound;
        CorePlayerTest.msg(sim,"animation pause \"Sound Path\"");
        check(firstSound.closed&&time(card)==670,"pause closes audio and holds the time");
        CorePlayerTest.msg(sim,"animation play \"Sound Path\"");
        check(sim.sound.seek==550_000&&time(card)==670,"sync compensation is applied to the picture once after resume");
        session.timeline(card,NAME,"pause",0);
        firstSound=sim.sound;
        CorePlayerTest.msg(sim,"animation seek \"Sound Path\" to 800");
        check(time(card)==800&&sim.sound==firstSound,"seek evaluates poses and leaves audio paused");
        CorePlayerTest.msg(sim,"animation play \"Sound Path\"");
        check(sim.sound!=firstSound&&sim.sound.seek==700_000,"resume audio from the shared seek position");
        sim.sound.state="ended";sim.turns(4);
        check(time(card)==2100&&session.timeline(card,NAME,"status",0).equals("finished")&&sim.sound.closed,
            "audio EOF ends the clip and holds its last sampled pose");
        check(!stack.changed&&!card.changed,"transport leaves saved state intact");

        int cardId=card.id;
        stack.saveXML=XMLwrite.withoutAutosave(stack);card.changed=true;
        check(stack.saveXML.saveStackNow(),"save definitions and embedded soundtrack");
        PlayerSim reopened=PlayerSim.open(folder.toString());
        CorePlayerTest.msg(reopened,"go card id "+cardId);
        OCard reopenedCard=HZ.stack().curCard;
        check(reopenedCard.timelines.equals(card.timelines),"path, audio and marker settings round trip");
        check(TimelineAudio.read(HZ.stack(),clip.audio().resource()).frames()==32000,"PCM resource round trips");
        System.out.println("TimelineSoundPathTest OK");
    }
}
