import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * audioBands, audioLevel and audioOnset give the same values in a movie export with the scripts running (hz movie: a
 * clock of its own, no sound device) as when the stack plays (the sound's clock) and as the analysis of the mix itself, at
 * the same time of the timeline (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.3): an idle handler puts them with the timeline's
 * time in an answer dialog each frame of the export (its process tells them); the same times played give the same numbers.
 */
public class ShowAudioExportTest {
    private static final int W=80, H=60, FPS=20;
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }

    private static final class Sound implements TimelineAudio {
        long time;
        String state="loading";
        @Override public void play(long at) { time=at; }
        @Override public long timeUs() { return time; }
        @Override public String state() { return state; }
        @Override public String error() { return ""; }
        @Override public void close() {}
    }
    private static final class Sim extends PlayerSim {
        Sound sound;
        @Override public TimelineAudio openTimelineWave(OStack stack,TimelineAudio.Wave wave) { return sound=new Sound(); }
    }

    /** The loudness of an MP4's sound, decoded again (32-bit float WAV) */
    static Loudness.Result measure(Path movie,Path folder) throws Exception {
        Path wav=folder.resolve(movie.getFileName()+".wav");
        Process p=new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-y","-i",movie.toString(),"-map","0:a:0",
            "-c:a","pcm_f32le",wav.toString()).redirectErrorStream(true).start();
        String log=new String(p.getInputStream().readAllBytes());
        check(p.waitFor()==0,"the sound decoded: "+log);
        return Loudness.measure(wav);
    }

    public static void main(String[] args) throws Exception {
        String ffmpeg=ButtonVideoTools.tool("ffmpeg");
        if (!new java.io.File(ffmpeg).isFile()) { TestSkip.whole("no FFmpeg"); return; }
        Path folder=Files.createTempDirectory("show-audio-export"), stackFolder=folder.resolve("Audio.hzb");
        Files.createDirectories(stackFolder);
        Platform.set(new PortablePlatform());
        Host.set(new HeadlessHost());
        UiHost.set(new UiHost());
        HZ.setIntl(new International("en"));
        OStack stack=new OStack(null);
        HZ.setStack(stack);
        stack.file=stackFolder.resolve("_stack.xml").toFile();
        stack.name="Audio";
        stack.width=W; stack.height=H; stack.userLevel=5;
        stack.createdByVersion=stack.lastCompactedVersion=stack.firstEditedVersion=stack.lastEditedVersion=HZ.longVersion;
        stack.fontList.add(stack.new fontClass(0,"SansSerif"));
        java.util.Arrays.fill(stack.Pattern,"0000000000000000");
        stack.setScript("");
        OBackground bg=new OBackground(stack);
        bg.id=100; bg.bitmapName=""; bg.setScript("");
        stack.AddNewBg(bg);
        stack.firstBg=bg.id;
        OCard card=new OCard(stack);
        card.id=200; card.bg=bg; card.bgid=bg.id; card.parent=bg; card.bitmapName="";
        // each idle: the timeline's time and what the sound is doing then, written beside the stack
        card.setScript("on idle\n  animation status \"Show\" of this stack\n  put the result into s\n"
            +"  animation time \"Show\" of this stack\n  put the result into t\n"
            +"  if s is \"playing\" then answer \"AUDIO \" & t & \";\" & audioBands(8) & \";\" & audioLevel(\"tone\") & \";\" & audioOnset()\n"
            +"  pass idle\nend idle");
        stack.AddNewCard(card.id);
        stack.firstCard=card.id; stack.curCard=card;
        // a low hum all along, a 1 kHz tone from 300 ms (its start an onset)
        int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(ShowMusicTest.sine(1500,1000,0.5,300,1500)));
        int low=MediaImport.addTimelineAudio(stack.rsrc,"Low",TimelineAudio.parse(ShowMusicTest.sine(1500,80,0.25,0,1500)));
        stack.shows=List.of(new Show.Def("Show",true,Show.Start.MANUAL,null,false,1500,null,
            List.of(new Show.Sound(Show.WAV,tone,0,1500).mixed("tone",100,0,0,0),new Show.Sound(Show.WAV,low,0,1500).mixed("low",80,-30,0,0)),
            List.of(),List.of(),List.of(),List.of()));
        Extensions.declare(stack,Extensions.TIMELINE,true);
        stack.saveXML=XMLwrite.withoutAutosave(stack);
        check(stack.saveXML.saveStackNow(),"the stack is written");

        // ---- exported with the scripts running
        Path mp4=folder.resolve("Show.mp4");
        List<String> command=new ArrayList<>(List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Djava.awt.headless=true","-Dhz.sandbox=allow","--enable-native-access=ALL-UNNAMED","-cp",System.getProperty("java.class.path"),"HzCli","movie",
            stackFolder.toString(),"--out",mp4.toString(),"--timeline","Show","--card","200","--size",W+"x"+H,"--fps",Integer.toString(FPS)));
        Process process=new ProcessBuilder(command).redirectErrorStream(true).start();
        String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        check(process.waitFor()==0,"hz movie ends well:\n"+output);
        // (the export's process tells each answer dialog, and goes on)
        List<String[]> exported=new ArrayList<>();
        for (String line:output.split("\n")) {
            int at=line.indexOf("AUDIO ");
            if (at>=0) exported.add(line.substring(at+6).replaceAll(" → OK$","").trim().split(";"));
        }
        check(exported.size()>=20,"a line a frame or so: "+exported.size()+"\n"+output);

        // ---- the same times played (the sound's clock), and the mix's own analysis
        Sim sim=new Sim();
        PlayerSim.open(sim,stackFolder.toString(),"en");
        OStack played=HZ.stack();
        Show.Def show=played.shows.get(0);
        AudioAnalysis all=new AudioAnalysis(ShowMix.signal(played,show,null,Map.of(),new ShowMix.Sources(),AudioAnalysis.RATE));
        AudioAnalysis toneOnly=new AudioAnalysis(ShowMix.signal(played,show,"tone",Map.of(),new ShowMix.Sources(),AudioAnalysis.RATE));
        played.curCard.setScript("");
        CorePlayerTest.msg(sim,"animation play \"Show\" of this stack");
        sim.sound.state="playing";
        int compared=0, sounding=0;
        java.util.Set<String> distinct=new java.util.HashSet<>();
        for (String[] e:exported) {
            long ms=Long.parseLong(e[0].trim());
            if (ms>=1490) continue; // (past the end of the sound: the export's last frame)
            int hop=all.hop(ms*1000);
            StringBuilder bands=new StringBuilder();
            for (int v:all.bands(hop,8)) bands.append(bands.length()==0?"":",").append(v);
            String want=bands+";"+toneOnly.level(toneOnly.hop(ms*1000))+";"+all.onset(hop);
            String got=e[1]+";"+e[2]+";"+e[3];
            check(got.equals(want),"the export at "+ms+" ms: "+got+" (the mix: "+want+")");
            distinct.add(e[1]);
            if (Integer.parseInt(e[2].trim())>0) sounding++;
            if (compared%4==0) {
                sim.sound.time=ms*1000+500;
                sim.turns(2);
                CorePlayerTest.msg(sim,"put audioBands(8) & \";\" & audioLevel(\"tone\") & \";\" & audioOnset()");
                String play=sim.posts.get(sim.posts.size()-1).substring(5);
                check(play.equals(got),"played at "+ms+" ms: "+play+" (exported: "+got+")");
            }
            compared++;
        }
        check(compared>=20 && sounding>=10 && distinct.size()>=3,"the values change with the sound: "+compared+" lines, tone in "+sounding+", "+distinct.size()+" kinds");
        CorePlayerTest.msg(sim,"animation stop \"Show\" of this stack");

        // ---- -14 LUFS: hz movie --loudness (the scripts' export) and the timeline-only export, measured again from the MP4
        Path loud=folder.resolve("Loud.mp4");
        List<String> again=new ArrayList<>(command);
        again.set(again.indexOf(mp4.toString()),loud.toString());
        again.addAll(List.of("--loudness","--audio-bitrate","256"));
        process=new ProcessBuilder(again).redirectErrorStream(true).start();
        output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        check(process.waitFor()==0,"hz movie --loudness ends well:\n"+output);
        check(output.contains("loudness -14.0 LUFS, true peak "),"its measured values are told: "+output);
        Loudness.Result scripted=measure(loud,folder);
        check(Math.abs(scripted.lufs()+14)<0.3 && scripted.truePeakDb()<=-0.5,"the movie's sound measured again: "+scripted.report());
        String rate=new String(ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffprobe"),"-v","error","-select_streams","a:0",
            "-show_entries","stream=bit_rate","-of","default=nw=1:nk=1",loud.toString()),4096)).trim();
        check(Integer.parseInt(rate)>200_000,"AAC at 256 kbps: "+rate);
        Path plain=folder.resolve("Timeline.mp4");
        MovieExport.Job job=new MovieExport.Job();
        try (StackMovie movie=StackMovie.capture(played,show,played.curCard.id)) {
            MovieExport.write(movie,new MovieExport.Options(W,H,FPS,0,1500,0xFFFFFF,true,true,192),plain,false,job,p->{});
        }
        check(job.loudness()!=null && job.loudness().startsWith("loudness -14.0 LUFS"),"the timeline export's values: "+job.loudness());
        Loudness.Result timeline=measure(plain,folder);
        check(Math.abs(timeline.lufs()+14)<0.3 && timeline.truePeakDb()<=-0.5,"the timeline export measured again: "+timeline.report());
        System.out.println("ShowAudioExportTest OK ("+scripted.report()+"; "+timeline.report()+")");
        System.exit(0);
    }
}
