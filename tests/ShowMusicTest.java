import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.Map;

/**
 * Timelines as music (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2, §4.3): tracks with volume, pan and fades in the mix; a track's
 * level set by a script while the timeline plays (mixed again from where it is: the karaoke version); the tempo map (bars
 * and beats, a lead-in, a change of tempo, the beat of this stack, animationBeat only to a handler there is); saving them
 * (and the timelineMusic need); the sound measured every 10 ms (audioLevel, audioBands, audioOnset), the same each time.
 */
public class ShowMusicTest {
    private static final class Sound implements TimelineAudio {
        long time, seek=-1;
        String state="loading";
        boolean closed;
        final Wave wave;
        Sound(Wave wave) { this.wave=wave; }
        @Override public void play(long at) { time=seek=at; }
        @Override public long timeUs() { return time; }
        @Override public String state() { return state; }
        @Override public String error() { return ""; }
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

    /** A mono 16-bit WAV at 48 kHz: a sine of this frequency and amplitude (0-1) from startMs to endMs, silence round it. */
    static byte[] sine(int ms,double hz,double amplitude,int startMs,int endMs) {
        int rate=48000, frames=rate*ms/1000, size=frames*2;
        ByteBuffer b=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        b.put(new byte[]{'R','I','F','F'}).putInt(36+size).put(new byte[]{'W','A','V','E','f','m','t',' '}).putInt(16);
        b.putShort((short)1).putShort((short)1).putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
        b.put(new byte[]{'d','a','t','a'}).putInt(size);
        for (int i=0;i<frames;i++) {
            double t=i*1000.0/rate;
            b.putShort((short)(t>=startMs && t<endMs?Math.round(32767*amplitude*Math.sin(2*Math.PI*hz*i/rate)):0));
        }
        return b.array();
    }

    public static void main(String[] args) throws Exception {
        // ---- the tempo: bars and beats, a lead-in before the first, a change of tempo starting a new bar
        Show.Def tempo=new Show.Def("T",true).withTempo(List.of(new Show.Tempo(500,120,4),new Show.Tempo(3750,60,3)));
        check(tempo.beat(500).toString().equals("1,1,0") && tempo.beat(1000).toString().equals("1,2,0"),"bar 1 starts at the first tempo");
        check(tempo.beat(1250).toString().equals("1,2,0.5"),"the fraction of the beat: "+tempo.beat(1250));
        check(tempo.beat(2500).toString().equals("2,1,0"),"four beats a bar: "+tempo.beat(2500));
        check(tempo.beat(0).toString().equals("0,4,0"),"before the first tempo: the lead-in bar 0: "+tempo.beat(0));
        // 3250 ms past the start is 6.5 beats: the bar cut short at 3750 counts, so the new tempo starts bar 3
        check(tempo.beat(3750).toString().equals("3,1,0") && tempo.beat(4750).toString().equals("3,2,0")
            && tempo.beat(6750).toString().equals("4,1,0"),"a new tempo starts a new bar: "+tempo.beat(6750));
        List<double[]> halves=tempo.beats(0,1500,2);
        check(halves.size()==7 && halves.get(0)[0]==0 && halves.get(1)[0]==250 && halves.get(2)[3]==0 && halves.get(3)[3]==1,
            "half beats from 0 ms: "+halves.size());
        check(halves.get(2)[1]==1 && halves.get(2)[2]==1,"the beat at 500 is bar 1 beat 1");
        List<double[]> across=tempo.beats(3000,5000,1);
        check(across.size()==4 && across.get(0)[0]==3000 && across.get(1)[0]==3500 && across.get(2)[0]==3750 && across.get(3)[0]==4750,
            "the beats of the first tempo stop at the next one: "+across.size());
        boolean refused=false;
        try { new Show.Tempo(0,10,4); } catch (IllegalArgumentException e) { refused=true; }
        check(refused,"a tempo below 20 BPM is refused");

        Path root=Files.createTempDirectory("hz-show-music"), folder=root.resolve("Music.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        Sim sim=new Sim();
        PlayerSim.open(sim,folder.toString(),"en");
        OStack stack=HZ.stack();
        AnimationSession session=stack.animations;

        // ---- the mix: volume, pan and fades of each sound; a pan makes it stereo
        int band=MediaImport.addTimelineAudio(stack.rsrc,"Band",TimelineAudio.parse(ShowTest.wav(48000,1000,1,(short)8000)));
        int voice=MediaImport.addTimelineAudio(stack.rsrc,"Voice",TimelineAudio.parse(ShowTest.wav(48000,1000,1,(short)4000)));
        Show.Sound backing=new Show.Sound(Show.WAV,band,0,1000).mixed("伴奏",50,-100,0,0);
        Show.Sound sung=new Show.Sound(Show.WAV,voice,0,1000).mixed("歌",100,0,200,400);
        check(!backing.plain() && new Show.Sound(Show.WAV,band,0,1000).plain(),"a sound with settings is not plain");
        Show.Def mv=new Show.Def("MV",true,Show.Start.MANUAL,null,false,1000,null,List.of(backing,sung),List.of(),List.of(),List.of(),
            List.of(new Show.Tempo(0,120,4)));
        TimelineAudio.Wave mixed=ShowMix.mix(stack,mv);
        check(mixed.channels()==2 && mixed.rate()==48000,"a panned sound makes the mix stereo");
        // at 500 ms: the backing at half volume on the left only, the voice (past its fade-in) in both
        check(mixed.sample(24000,0)==4000+4000 && mixed.sample(24000,1)==4000,"volume and pan: "+mixed.sample(24000,0)+" "+mixed.sample(24000,1));
        check(mixed.sample(0,1)==0 && Math.abs(mixed.sample(4800,1)-2000)<=1,"a fade-in from silence: "+mixed.sample(4800,1));
        check(Math.abs(mixed.sample(48000-9600-1,1)-2000)<=2 && mixed.sample(47999,1)==0,"a fade-out to silence: "+mixed.sample(48000-9600-1,1));
        check(mv.trackNames().equals(List.of("伴奏","歌")) && mv.hasTrack(" 歌 ") && !mv.hasTrack("ハモリ"),"the tracks by name");
        TimelineAudio.Wave karaoke=ShowMix.mix(stack,mv,Map.of(ShowMix.key("歌"),new ShowMix.Level(0,0)),new ShowMix.Sources());
        check(karaoke.sample(24000,0)==4000 && karaoke.sample(24000,1)==0,"a track's level 0 leaves it out of the mix");

        // ---- XML: the settings and the tempo come back; such a stack needs timelineMusic
        var out=new StackXml.Utf8Out(1024);
        XmlOut xml=Platform.get().xmlOut(out);
        xml.writeStartElement("root");
        Show.write(xml,List.of(mv));
        xml.writeEndElement();
        xml.close();
        String text=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        check(text.contains("<tempo ms=\"0\" bpm=\"120\" beats=\"4\"") && text.contains("volume=\"50\"") && text.contains("fadeOut=\"400\""),
            "written: "+text);
        XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(out.toByteArray())));
        java.util.ArrayList<Show.Def> read=new java.util.ArrayList<>();
        while (in.hasNext()) if (in.next()==XmlIn.START_ELEMENT && in.getLocalName().equals("shows")) read.addAll(Show.read(in));
        check(read.equals(List.of(mv)),"tracks and tempo round trip: "+read);
        check(!StackFormat.needsToWrite(stack).contains("timelineMusic"),"no need without such a timeline");
        stack.shows=List.of(mv);
        check(StackFormat.needsToWrite(stack).contains("timelineMusic") && StackFormat.KNOWN_NEEDS.contains("timelineMusic"),
            "a timeline with tracks or a tempo needs timelineMusic");

        // ---- a track's level from a script: mixed again from where the timeline is
        CorePlayerTest.msg(sim,"put the volume of track \"歌\" of animation \"MV\" of this stack");
        check(sim.posts.get(sim.posts.size()-1).equals("msg: 100"),"a track starts at full level: "+sim.posts);
        CorePlayerTest.msg(sim,"animation play \"MV\" of this stack");
        Sound first=sim.sound;
        check(sim.opened==1 && first.wave.sample(24000,1)==4000,"playing opens the mix with the voice");
        first.state="playing";
        first.time=300_000;
        sim.turns(2);
        CorePlayerTest.msg(sim,"set the volume of track \"歌\" of animation \"MV\" of this stack to 0");
        check(sim.opened==2 && first.closed && sim.sound.seek>=300_000 && sim.sound.wave.sample(24000,1)==0,
            "setting the level mixes again and plays on from the time it was at: "+sim.sound.seek);
        CorePlayerTest.msg(sim,"put the volume of track \"歌\" of animation \"MV\" of this stack & \",\" & the pan of track \"歌\" of animation \"MV\" of this stack");
        check(sim.posts.get(sim.posts.size()-1).equals("msg: 0,0"),"the level read back: "+sim.posts.get(sim.posts.size()-1));
        CorePlayerTest.msg(sim,"set the pan of track \"伴奏\" of animation \"MV\" of this stack to 100");
        // the backing was panned hard left: a track pan of +100 brings it to the centre
        check(sim.sound.wave.sample(24000,0)==4000 && sim.sound.wave.sample(24000,1)==4000,"a track's pan moves its sounds' pan: "+sim.sound.wave.sample(24000,1));
        CorePlayerTest.msg(sim,"set the pan of track \"伴奏\" of animation \"MV\" of this stack to 0");
        String error=error(sim,"set the volume of track \"ハモリ\" of animation \"MV\" of this stack to 0");
        check(error.contains("No track named"),"a track that is not there: "+error);
        error=error(sim,"set the volume of track \"歌\" of animation \"MV\" of this stack to 120");
        check(error.contains("0 to 100"),"a volume over 100: "+error);

        // ---- the beat of this stack follows the clock; animationBeat only when a handler is there
        sim.sound.state="playing";
        sim.sound.time=625_000;
        sim.turns(4);
        CorePlayerTest.msg(sim,"put the beat of this stack");
        check(sim.posts.get(sim.posts.size()-1).equals("msg: 1,2,0.25"),"the beat at 625 ms (120 BPM): "+sim.posts.get(sim.posts.size()-1));
        check(sim.posts.stream().noneMatch(p->p.contains("msg: beat ")),"no handler, no beat messages: "+sim.posts.stream().filter(p->p.contains("beat ")).toList());
        stack.setScript("on animationBeat t, bar, beat\n put \"beat \" & t & \" \" & bar & \":\" & beat\nend animationBeat");
        sim.sound.time=1000_000;
        sim.turns(4);
        check(sim.posts.contains("msg: beat MV 1:3") && !sim.posts.contains("msg: beat MV 1:2"),"a beat reached the handler: "+sim.posts);
        CorePlayerTest.msg(sim,"put the beat of this card");
        check(sim.posts.get(sim.posts.size()-1).equals("msg: "),"no card timeline: empty");

        // ---- the sound measured: a 1 kHz tone of one track, silent at first, then sounding
        int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(sine(1000,1000,0.5,300,1000)));
        int low=MediaImport.addTimelineAudio(stack.rsrc,"Low",TimelineAudio.parse(sine(1000,80,0.25,0,1000)));
        Show.Def measured=new Show.Def("Measured",true,Show.Start.MANUAL,null,false,1000,null,
            List.of(new Show.Sound(Show.WAV,tone,0,1000).mixed("tone",100,0,0,0),new Show.Sound(Show.WAV,low,0,1000).mixed("low",100,0,0,0)),
            List.of(),List.of(),List.of(),List.of());
        stack.shows=List.of(mv,measured);
        CorePlayerTest.msg(sim,"animation stop \"MV\" of this stack");
        CorePlayerTest.msg(sim,"put audioLevel() & \"/\" & audioBands(4)");
        check(sim.posts.get(sim.posts.size()-1).equals("msg: 0/0,0,0,0"),"nothing playing: zeros: "+sim.posts.get(sim.posts.size()-1));
        CorePlayerTest.msg(sim,"animation play \"Measured\" of this stack");
        sim.sound.state="playing";
        sim.sound.time=150_000;
        sim.turns(2);
        int[] quiet=values(sim,"audioLevel(\"tone\")","audioLevel(\"low\")","audioOnset(\"tone\")");
        check(quiet[0]==0 && quiet[1]>60,"before the tone starts only the low track sounds: "+java.util.Arrays.toString(quiet));
        sim.sound.time=305_000;
        sim.turns(2);
        int[] start=values(sim,"audioOnset(\"tone\")","audioLevel(\"tone\")");
        check(start[0]>=40,"the tone's start is an onset: "+java.util.Arrays.toString(start));
        sim.sound.time=600_000;
        sim.turns(2);
        int[] steady=values(sim,"audioLevel(\"tone\")","audioOnset(\"tone\")","audioLevel()");
        // a sine of amplitude 0.5: RMS -9 dBFS, 85 of 100 (-60..0)
        check(Math.abs(steady[0]-85)<=1 && steady[1]<=3 && steady[2]>=steady[0],"a steady tone: "+java.util.Arrays.toString(steady));
        CorePlayerTest.msg(sim,"put audioBands(32,\"tone\")");
        String[] bands=sim.posts.get(sim.posts.size()-1).substring(5).split(",");
        int loudest=0;
        for (int i=1;i<bands.length;i++) if (Integer.parseInt(bands[i])>Integer.parseInt(bands[loudest])) loudest=i;
        double centre=AudioAnalysis.LOW_HZ*Math.pow(AudioAnalysis.HIGH_HZ/AudioAnalysis.LOW_HZ,(loudest+0.5)/32);
        check(bands.length==32 && centre>700 && centre<1400 && Integer.parseInt(bands[0])<20,"the 1 kHz band is the loudest: "+String.join(",",bands));
        CorePlayerTest.msg(sim,"put audioBands(32,\"tone\")");
        check(String.join(",",bands).equals(sim.posts.get(sim.posts.size()-1).substring(5)),"the same values at the same time");
        error=error(sim,"put audioLevel(\"ハモリ\")");
        check(error.contains("No track named"),"a track the timeline playing does not have: "+error);
        CorePlayerTest.msg(sim,"set the volume of track \"tone\" of animation \"Measured\" of this stack to 0");
        check(values(sim,"audioLevel(\"tone\")")[0]==0,"a track at level 0 measures 0");
        CorePlayerTest.msg(sim,"animation stop \"Measured\" of this stack");

        // ---- analysis of the same signal twice gives the same bytes
        float[] signal=ShowMix.signal(stack,measured,null,Map.of(),new ShowMix.Sources(),AudioAnalysis.RATE);
        AudioAnalysis a=new AudioAnalysis(signal), b=new AudioAnalysis(signal.clone());
        for (int hop=a.hops()-1;hop>=0;hop-=7)
            check(java.util.Arrays.equals(a.bands(hop,32),b.bands(hop,32)) && a.level(hop)==b.level(hop) && a.onset(hop)==b.onset(hop),"deterministic at "+hop);
        System.out.println("ShowMusicTest OK");
    }

    /** The script error a line gives ("" when none) */
    private static String error(Sim sim,String line) {
        int before=sim.posts.size();
        CorePlayerTest.msg(sim,line);
        for (int i=before;i<sim.posts.size();i++) if (sim.posts.get(i).startsWith("scripterror:")) return sim.posts.get(i);
        return "";
    }
    /** The numbers these expressions give now, put into the message box one by one */
    private static int[] values(Sim sim,String... expressions) throws Exception {
        int[] out=new int[expressions.length];
        for (int i=0;i<expressions.length;i++) {
            CorePlayerTest.msg(sim,"put "+expressions[i]);
            out[i]=Integer.parseInt(sim.posts.get(sim.posts.size()-1).substring(5).trim());
        }
        return out;
    }
}
