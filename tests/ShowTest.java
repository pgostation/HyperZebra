import java.awt.Color;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * Timelines (Show): saving, the mix of BGM and sound effects, the clock (audio start-up, the end of the sound, loops,
 * seek, pause, stop), motions from their first keyframe, a script's change taking a property over, markers and card
 * switches through the ordinary message queue, a card timeline stopping on another card while a stack timeline goes on,
 * and a stack without timelines opening no sound output.
 */
public class ShowTest {
    private static final class Sound implements TimelineAudio {
        long time, seek=-1;
        String state="loading";
        boolean closed;
        final Wave wave;
        Sound(Wave wave) { this.wave=wave; }
        @Override public void play(long at) { time=seek=at; }
        @Override public long timeUs() { return time; }
        @Override public String state() { return state; }
        @Override public String error() { return "test audio error"; }
        @Override public void close() { closed=true; }
    }
    private static final class Sim extends PlayerSim {
        Sound sound;
        int opened;
        @Override public TimelineAudio openTimelineWave(OStack stack,TimelineAudio.Wave wave) {
            opened++;
            return sound=new Sound(wave);
        }
    }
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }

    /** A mono 16-bit WAV of this many ms at this rate, every sample this value. */
    static byte[] wav(int rate,int ms,int channels,short value) {
        int frames=rate*ms/1000, size=frames*2*channels;
        ByteBuffer b=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R','I','F','F'}).putInt(36+size).put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16);
        b.putShort((short)1).putShort((short)channels).putInt(rate).putInt(rate*2*channels).putShort((short)(2*channels)).putShort((short)16);
        b.put(new byte[]{'d','a','t','a'}).putInt(size);
        for (int i=0;i<frames*channels;i++) b.putShort(value);
        return b.array();
    }
    /** Two seconds of a 440 Hz tone at 16 kHz. */
    static byte[] tone() {
        int rate=16000, frames=rate*2, size=frames*2;
        ByteBuffer b=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R','I','F','F'}).putInt(36+size).put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16);
        b.putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
        b.put(new byte[]{'d','a','t','a'}).putInt(size);
        for (int i=0;i<frames;i++) b.putShort((short)(3000*Math.sin(2*Math.PI*440*i/rate)));
        return b.array();
    }
    private static OButton button(OCard card,String name,int x,int y) {
        OButton button=new OButton(card,card.newPartId());button.name=name;
        button.left=x;button.top=y;button.width=20;button.height=20;
        button.style=2;button.showName=false;button.bgColor=Color.RED;
        card.partsList.add(button);card.btnList.add(button);
        return button;
    }
    private static String status(AnimationSession session,OCard card,String name,boolean stack) throws Exception {
        return session.show(card,name,stack,"status",0,false);
    }
    private static long time(AnimationSession session,OCard card,String name,boolean stack) throws Exception {
        return Long.parseLong(session.show(card,name,stack,"time",0,false));
    }
    private static int count(List<String> posts,String text) {
        int n=0;
        for (String post:posts) if (post.equals(text)) n++;
        return n;
    }

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("hz-show"), folder=root.resolve("Show.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        Sim sim=new Sim();
        PlayerSim.open(sim,folder.toString(),"en");
        OStack stack=HZ.stack();
        AnimationSession session=stack.animations;
        check(stack.shows.isEmpty(),"an existing stack has no timelines");
        CorePlayerTest.msg(sim,"go next card\ngo prev card");
        check(sim.opened==0 && !session.showsActive(),"a stack without timelines opens no sound output");

        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard first=stack.curCard;
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard second=stack.curCard;
        CorePlayerTest.msg(sim,"go card id "+first.id);
        OButton logo=button(first,"Logo",10,10);
        if (args.length==2 && args[0].equals("--web")) {
            // The fixture of tools/wasm-core/show-browser.cjs: a stack timeline with a two-second BGM, a marker, a switch
            int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(tone()));
            second.name="Main";
            var hide=new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.VISIBLE,List.of(new Timeline.Key(100,0,0,Timeline.Curve.HOLD)));
            stack.shows=List.of(new Show.Def("Tour",true,Show.Start.MANUAL,null,false,2500,new Show.Sound(Show.WAV,tone,0,2000),List.of(),
                List.of(new Show.Motion(first.id,hide)),List.of(new Show.Cut(800,second.id)),List.of(new Timeline.Marker(300,"half"))));
            stack.setScript("on animationMarker t, m, ms\n put \"stack \" & m\nend animationMarker\n"
                +"on openCard\n put \"open \" & the short name of this card\nend openCard");
            // (the web player has a built-in extension only for a stack that declares it)
            Extensions.declare(stack,Extensions.TIMELINE,true);
            first.changed=second.changed=true;
            stack.saveXML=XMLwrite.withoutAutosave(stack);
            check(stack.saveXML.saveStackNow(),"fixture save");
            stack.curCard=first;
            WebExport.export(stack,new java.io.File("build/wasm-core/web-player"),new java.io.File(args[1]));
            return;
        }

        // ---- the mix: a BGM at 0 and an effect at 100 ms sum where they overlap; a stereo source makes it stereo
        int music=MediaImport.addTimelineAudio(stack.rsrc,"Music",TimelineAudio.parse(wav(8000,400,1,(short)1000)));
        int bell=MediaImport.addTimelineAudio(stack.rsrc,"Bell",TimelineAudio.parse(wav(16000,100,2,(short)500)));
        Show.Sound bgm=new Show.Sound(Show.WAV,music,0,400), effect=new Show.Sound(Show.WAV,bell,100,100);
        var position=new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.POSITION,
            List.of(new Timeline.Key(200,20,20,Timeline.Curve.LINEAR),new Timeline.Key(400,120,20,Timeline.Curve.LINEAR)));
        Show.Def opening=new Show.Def("Opening",false,Show.Start.MANUAL,null,false,-1,bgm,List.of(effect),
            List.of(new Show.Motion(0,position)),List.of(),List.of(new Timeline.Marker(300,"half"),new Timeline.Marker(300,"same time")));
        check(opening.duration()==400,"the length follows the contents");
        TimelineAudio.Wave mixed=ShowMix.mix(stack,opening);
        check(mixed.rate()==16000 && mixed.channels()==2 && mixed.durationMs()==400,"mixed at the highest rate, in stereo");
        check(mixed.sample(800,0)==1000 && mixed.sample(2400,0)==1500 && mixed.sample(2400,1)==1500 && mixed.sample(4000,0)==1000,
            "sound effects add to the BGM where they sound: "+mixed.sample(2400,0));

        // ---- XML: what is saved comes back the same
        first.shows=List.of(opening);
        var hop=new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.VISIBLE,List.of(new Timeline.Key(100,0,0,Timeline.Curve.HOLD)));
        Show.Def tour=new Show.Def("Tour",true,Show.Start.OPEN_STACK,null,true,900,bgm,List.of(),
            List.of(new Show.Motion(first.id,hop)),List.of(new Show.Cut(500,second.id)),List.of(new Timeline.Marker(0,"top")));
        stack.shows=List.of(tour);
        var out=new StackXml.Utf8Out(1024);
        XmlOut xml=Platform.get().xmlOut(out);
        xml.writeStartElement("root");
        Show.write(xml,stack.shows);
        Show.write(xml,first.shows);
        // a card switch with a visual effect (saved as the command writes it)
        Show.Def pushed=new Show.Def("Pushed",true,Show.Start.MANUAL,null,false,-1,null,List.of(),List.of(),
            List.of(new Show.Cut(300,second.id,"Push Left fast")),List.of());
        check(pushed.cuts().get(0).effect().equals("push left fast"),"an effect is kept in lower case");
        check(pushed.cuts().get(0).command().equals("visual effect push left fast\ngo to card id "+second.id),"a switch runs its effect, then go");
        check(new Show.Cut(300,second.id).command().equals("go to card id "+second.id),"a plain switch is a go");
        boolean refused=false;
        try { new Show.Cut(300,second.id,"dissolve\ngo home"); } catch (IllegalArgumentException e) { refused=true; }
        check(refused,"an effect is words only (no second command)");
        Show.write(xml,List.of(pushed));
        xml.writeEndElement();
        xml.close();
        XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(out.toByteArray())));
        java.util.ArrayList<Show.Def> read=new java.util.ArrayList<>();
        while (in.hasNext()) if (in.next()==XmlIn.START_ELEMENT && in.getLocalName().equals("shows")) read.addAll(Show.read(in));
        check(read.equals(List.of(tour,opening,pushed)),"timelines round trip in XML: "+read);

        // ---- the clock: waits for the output, then follows it; motions apply from their first keyframe
        first.setScript("on animationMarker t, m, ms\n put t & \":\" & m & \":\" & ms\nend animationMarker");
        CorePlayerTest.msg(sim,"animation play \"Opening\" of this card");
        check(sim.opened==1 && sim.sound.seek==0,"playing opens the mix from the start");
        sim.sleep(300_000_000);sim.turns(3);
        check(time(session,first,"Opening",false)==0 && status(session,first,"Opening",false).equals("buffering"),
            "the timeline waits while its sound starts");
        check(session.pose(logo,first).dx==0,"no motion before its first keyframe");
        sim.sound.state="playing";
        sim.sound.time=300_000;
        sim.turns(4);
        check(time(session,first,"Opening",false)==300,"the sound's position is the timeline's time");
        check(session.pose(logo,first).dx==50,"the motion at 300 ms: "+session.pose(logo,first).dx);
        check(count(sim.posts,"msg: Opening:half:300")==1 && sim.posts.indexOf("msg: Opening:half:300")<sim.posts.indexOf("msg: Opening:same time:300"),
            "markers reach the card in the editor's order: "+sim.posts);
        // the script takes the property over until the timeline is played or sought again
        CorePlayerTest.msg(sim,"set the loc of card button \"Logo\" to 50,50");
        check(session.pose(logo,first).dx==0,"set the loc wins over the timeline");
        CorePlayerTest.msg(sim,"animation seek \"Opening\" of this card to 400");
        check(sim.sound.closed && status(session,first,"Opening",false).equals("paused") && session.pose(logo,first).dx==120-50,
            "seek pauses there and takes the part back: "+session.pose(logo,first).dx);
        CorePlayerTest.msg(sim,"animation stop \"Opening\" of this card");
        check(status(session,first,"Opening",false).equals("stopped") && session.pose(logo,first).dx==0,"stop removes what it showed");

        // ---- after the sound ends the time goes on by the clock; a loop starts again with its sound
        Show.Def longer=new Show.Def("Longer",false,Show.Start.MANUAL,null,true,700,effect.at(0),List.of(),List.of(),List.of(),
            List.of(new Timeline.Marker(0,"top")));
        first.shows=List.of(opening,longer);
        CorePlayerTest.msg(sim,"animation play \"Longer\" of this card");
        Sound before=sim.sound;
        before.state="ended";before.time=100_000;
        sim.turns(1);
        long after=time(session,first,"Longer",false);
        check(after>=100 && after<700 && before.closed,"the timeline goes on past the end of its sound: "+after);
        sim.sleep(700_000_000);sim.turns(3);
        check(sim.sound!=before && sim.sound.seek==0 && count(sim.posts,"msg: Longer:top:0")==2,"a loop plays its sound and cues again: "+sim.posts);
        CorePlayerTest.msg(sim,"animation stop \"Longer\" of this card");
        CorePlayerTest.msg(sim,"animation play \"Longer\" of this card without sound");
        check(sim.sound.closed && status(session,first,"Longer",false).equals("playing"),"without sound it plays on the clock");
        // a card timeline stops when its card is left
        CorePlayerTest.msg(sim,"go card id "+second.id);
        check(status(session,first,"Longer",false).equals("stopped"),"leaving the card stops its timeline");
        CorePlayerTest.msg(sim,"go card id "+first.id);

        // ---- a stack timeline: its card switch goes as go does, its sound and time go on across cards
        String trace="on openCard\n put \"open \" & the short id of this card\nend openCard\non closeCard\n put \"close \" & the short id of this card\nend closeCard";
        stack.setScript(trace+"\non animationMarker t, m, ms\n put \"stack \" & m\nend animationMarker");
        stack.shows=List.of(new Show.Def("Tour",true,Show.Start.MANUAL,null,false,900,bgm,List.of(),
            List.of(new Show.Motion(first.id,hop)),List.of(new Show.Cut(500,second.id)),List.of(new Timeline.Marker(0,"top"))));
        sim.posts.clear();
        CorePlayerTest.msg(sim,"animation play \"Tour\" of this stack");
        Sound tourSound=sim.sound;
        tourSound.state="playing";
        tourSound.time=200_000;
        sim.turns(4);
        check(count(sim.posts,"msg: stack top")==1,"a stack timeline's marker reaches the stack: "+sim.posts);
        check(!session.pose(logo,first).visible,"a stack timeline moves parts of the card it names");
        tourSound.time=520_000;
        sim.turns(8);
        check(stack.curCard==second,"the card switch went to the card");
        check(count(sim.posts,"msg: close "+first.id)==1 && count(sim.posts,"msg: open "+second.id)==1,
            "closeCard and openCard came once each: "+sim.posts);
        check(!tourSound.closed && status(session,second,"Tour",true).equals("playing"),"the stack timeline's sound goes on");
        CorePlayerTest.msg(sim,"go card id "+first.id);
        check(!tourSound.closed,"a manual go leaves the stack timeline playing");
        CorePlayerTest.msg(sim,"animation stop \"Tour\" of this stack");
        check(tourSound.closed && session.pose(logo,first).visible,"stopping the stack timeline");

        // ---- the old form finds a timeline when no card animation has that name; play sounds go on as before
        CorePlayerTest.msg(sim,"animation play \"Opening\"");
        check(!status(session,first,"Opening",false).equals("stopped"),"animation play without of finds the card timeline");
        CorePlayerTest.msg(sim,"animation stop \"Opening\" of this card");

        // ---- a big stack timeline (lyrics a character each: MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.1): thousands of motions, and a
        // part takes only its own, on its own card
        java.util.List<Show.Motion> many=new java.util.ArrayList<>();
        double cx=logo.left+logo.width/2.0;
        many.add(new Show.Motion(second.id,new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.POSITION,
            List.of(new Timeline.Key(0,cx+300,50,Timeline.Curve.HOLD)))));
        for (int i=1;i<=6000;i++)
            many.add(new Show.Motion(i%2==0?first.id:second.id,new Timeline.Track(new Timeline.Target(0,"field",20000+i),Timeline.Property.OPACITY,
                List.of(new Timeline.Key(i,0,0,Timeline.Curve.HOLD)))));
        many.add(new Show.Motion(first.id,new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.POSITION,
            List.of(new Timeline.Key(0,cx+40,50,Timeline.Curve.HOLD)))));
        many.add(new Show.Motion(first.id,new Timeline.Track(Timeline.Target.of(logo),Timeline.Property.ROTATION,
            List.of(new Timeline.Key(0,0,0,Timeline.Curve.LINEAR),new Timeline.Key(1000,90,0,Timeline.Curve.LINEAR)))));
        Show.Def lyrics=new Show.Def("Lyrics",true,Show.Start.MANUAL,null,false,2000,null,List.of(),many,List.of(),List.of());
        check(lyrics.big() && !tour.big(),"more motions than an older HyperZebra reads");
        stack.shows=List.of(tour,lyrics);
        CorePlayerTest.msg(sim,"animation seek \"Lyrics\" of this stack to 500");
        var lyricPose=session.pose(logo,first);
        check(lyricPose.dx==40 && lyricPose.visible,"the part's own motion on its own card, among 6000: "+lyricPose.dx);
        double turned=Math.toDegrees(Math.atan2(lyricPose.transform.b(),lyricPose.transform.a()));
        check(Math.abs(Math.abs(turned)-45)<0.01,"and its other motion: "+turned);
        CorePlayerTest.msg(sim,"set the loc of card button \"Logo\" to 50,50");
        check(session.pose(logo,first).dx==0,"set the loc takes it over");
        CorePlayerTest.msg(sim,"animation seek \"Lyrics\" of this stack to 600");
        check(session.pose(logo,first).dx==40,"seeking takes it back");
        CorePlayerTest.msg(sim,"animation stop \"Lyrics\" of this stack");
        check(session.pose(logo,first).dx==0,"stopped");
        stack.shows=List.of(tour);

        // ---- a stack saved with timelines opens with them
        stack.saveXML=XMLwrite.withoutAutosave(stack);first.changed=true;stack.changed=true;
        check(stack.saveXML.saveStackNow(),"save");
        int firstId=first.id;
        PlayerSim reopened=PlayerSim.open(folder.toString());
        CorePlayerTest.msg(reopened,"go card id "+firstId);
        check(HZ.stack().shows.size()==1 && HZ.stack().curCard.shows.equals(first.shows),"timelines are saved with the stack");
        System.out.println("ShowTest OK");
    }
}
