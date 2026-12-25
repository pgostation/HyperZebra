import java.awt.Color;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;
import java.util.concurrent.CancellationException;

/** Real FFmpeg encode and decode of a card picture, moving parts, media buttons, and two clocks. */
public class MovieExportTest {
    private static final int WIDTH=256, HEIGHT=128, MATTE=0xf2e1ce;

    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static byte[] wav(int rate,int seconds,double signalFrom,double signalTo) {
        int size=rate*seconds*2;
        ByteBuffer out=ByteBuffer.allocate(44+size).order(ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46464952).putInt(36+size).putInt(0x45564157);
        out.putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)1);
        out.putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
        out.putInt(0x61746164).putInt(size);
        for (int i=0;i<rate*seconds;i++) {
            double time=(double)i/rate;
            out.putShort((short)(time>=signalFrom && time<signalTo ? Math.round(11000*Math.sin(2*Math.PI*440*time)) : 0));
        }
        return out.array();
    }
    private static OButton button(OCard card,String name,int x,int y,int w,int h,int color) {
        OButton button=new OButton(card,card.newPartId());
        button.name=name; button.left=x; button.top=y;button.width=w;button.height=h;
        button.style=2;button.showName=false;button.bgColor=new Color(color);
        card.btnList.add(button);card.partsList.add(button);
        return button;
    }
    private static byte[] decode(Path file,String... output) throws Exception {
        var args=new java.util.ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",file.toString()));
        args.addAll(List.of(output));
        args.add("pipe:1");
        return ButtonVideoTools.capture(args,24*1024*1024);
    }
    private static String probe(Path file) throws Exception {
        byte[] details=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffprobe"),"-v","error",
            "-show_entries","stream=codec_name,width,height,nb_frames,duration,r_frame_rate",
            "-of","default=noprint_wrappers=1",file.toString()),8192);
        return new String(details,java.nio.charset.StandardCharsets.UTF_8);
    }
    private static int pixel(byte[] data,int frame,int x,int y) {
        int i=((frame*HEIGHT+y)*WIDTH+x)*3;
        return (data[i]&255)<<16 | (data[i+1]&255)<<8 | (data[i+2]&255);
    }
    private static boolean near(int actual,int expected,int tolerance) {
        for (int shift=0;shift<=16;shift+=8)
            if (Math.abs((actual>>shift&255)-(expected>>shift&255))>tolerance) return false;
        return true;
    }
    private static int audioPeak(byte[] pcm,double from,double to) {
        ByteBuffer audio=ByteBuffer.wrap(pcm).order(ByteOrder.LITTLE_ENDIAN);
        int peak=0;
        for (int i=(int)(48000*from)*2;i<Math.min((int)(48000*to)*2,pcm.length);i+=2)
            peak=Math.max(peak,Math.abs((int)audio.getShort(i)));
        return peak;
    }

    private static void export(OCard card,Timeline.Clip clip,MovieExport.Options options,Path target) throws Exception {
        try (MovieScene scene=MovieScene.capture(card,clip)) {
            MovieExport.write(scene,options,target,false,new MovieExport.Job(),p->{});
        }
    }
    private static void export(OCard card,Show.Def show,MovieExport.Options options,Path target) throws Exception {
        try (MovieScene scene=MovieScene.capture(card,show)) {
            MovieExport.write(scene,options,target,false,new MovieExport.Job(),p->{});
        }
    }

    public static void main(String[] args) throws Exception {
        Path folder=Files.createTempDirectory("movie-export");
        Path hzb=folder.resolve("Original.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),hzb);
        PlayerSim sim=PlayerSim.open(hzb.toString());
        OStack stack=HZ.stack();
        OCard source=stack.curCard;
        source.btnList.clear();source.fldList.clear();source.partsList.clear();
        source.bitmapName="";
        source.bg.showPict=false;
        source.bg.btnList.clear();source.bg.fldList.clear();source.bg.partsList.clear();
        stack.width=192;stack.height=128;

        OButton actor=button(source,"Actor",12,20,22,19,0x197870);
        stack.pixelEffects=stack.pixelEffects.with(PixelEffects.Definition.compile("Clock red",false,
            "put 50 + time * 80 into r"));
        actor.effects=VisualEffects.parse("pixel Clock red",100);
        int clipWav=MediaImport.addTimelineAudio(stack.rsrc,"Timeline",TimelineAudio.parse(wav(8000,2,0.1,0.6)));
        var track=TimelineTest.track(actor,Timeline.Property.POSITION,TimelineTest.key(0,23,29),TimelineTest.key(1800,112,29));
        var clip=new Timeline.Clip("Scene",1800,200,1,Timeline.Trigger.SCRIPT,null,List.of(track),
            new Timeline.Audio(clipWav,2000,300,0),List.of(new Timeline.Marker(50,"Never dispatch")));
        source.timelines=List.of(clip);
        source.setScript("on animationMarker\n put \"movie marker leaked\"\nend animationMarker");

        File gif=folder.resolve("motion.gif").toFile();
        GifAnimationTest.gif(gif,0);
        int gifId=MediaImport.addAnimation(stack.rsrc,gif,16000);
        OButton animated=button(source,"GIF",12,79,40,20,0xffffff);
        animated.media=new ButtonMedia(gifId,"","stretch","auto",0);

        File movie=folder.resolve("movie.mp4").toFile();
        ButtonVideoTest.fixture(movie,3);
        int mp4=MediaImport.addVideo(stack.rsrc,movie,16001);
        OButton video=button(source,"MP4",98,72,80,45,0xffffff);
        video.style=1;
        video.media=new ButtonMedia(mp4,"","stretch","auto",1,"video",160,90,3000,true,100,false,0,0,0,
            new ChromaKey(true,0x00ff00,18,10));

        CorePlayerTest.msg(sim,"AddColor \"colorRect\",\"cd\",\"140,5,175,20\",\"49152,32768,16384\"");
        check(HzAddColor.layer(stack)!=null,"the live card has an AddColor overlay");

        stack.saveXML=XMLwrite.withoutAutosave(stack);
        check(stack.saveXML.saveStackNow(),"test stack initially saved");
        byte[] xml=Files.readAllBytes(hzb.resolve("_stack.xml"));
        actor.name="Unsaved actor";
        source.pict=new java.awt.image.BufferedImage(192,128,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        java.awt.Graphics2D drawing=source.pict.createGraphics();
        try { drawing.setColor(new Color(0x5b31cc)); drawing.fillRect(12,44,24,18); }
        finally { drawing.dispose(); }
        source.changed=true;stack.userEdited=true;
        stack.animations.tweenLoc(actor,source,170,119);

        var options=new MovieExport.Options(WIDTH,HEIGHT,20,100,1700,MATTE,true);
        Path first=folder.resolve("first.mp4"), second=folder.resolve("second.mp4");
        export(source,clip,options,first);
        export(source,clip,options,second);
        check(Files.mismatch(first,second)==-1,"separate encode runs produce identical files");
        check(HZ.stack()==stack && stack.curCard==source && source.changed && stack.userEdited &&
            actor.left==12 && stack.animations.pose(actor,source).dx==147,"source edits and presentation state were kept");
        check(java.util.Arrays.equals(xml,Files.readAllBytes(hzb.resolve("_stack.xml"))),"video export did not save the stack");
        check(sim.posts.stream().noneMatch(s->s.equals("msg: movie marker leaked")),"no application script ran during export");

        String meta=probe(first);
        check(meta.contains("codec_name=h264") && meta.contains("codec_name=aac") && meta.contains("width=256")
            && meta.contains("height=128") && meta.contains("nb_frames=32") && meta.contains("duration=1.600000"),meta);
        byte[] frames=decode(first,"-map","0:v:0","-pix_fmt","rgb24","-f","rawvideo");
        check(frames.length==WIDTH*HEIGHT*3*32,"exact CFR frame count");
        check(near(pixel(frames,0,5,64),MATTE,8),"letterbox uses the requested background");
        int red=MATTE>>16&255, green=MATTE>>8&255, blue=MATTE&255;
        int tint=(red*191/255)<<16 | (green*127/255)<<8 | blue*63/255;
        check(near(pixel(frames,0,184,12),tint,12),"the authored MP4 includes the live AddColor overlay");
        check(near(pixel(frames,0,56,52),0x5b31cc,15),"an unsaved card picture is captured in the offscreen session");
        check(near(pixel(frames,0,55,29),0x3a7870,12),"first sample uses the source pose and the pixel filter clock");
        check(near(pixel(frames,20,100,29),0x8a7870,13),"fixed time position and filter advance");
        check((pixel(frames,0,143,86)>>16&255)>185,"MP4 first red actor");
        check((pixel(frames,25,191,86)&255)>185,"MP4 later blue actor");
        check(near(pixel(frames,20,152,108),MATTE,14),"video chroma key reveals the matte");
        boolean gifMoved=false;
        for (int i=1;i<10;i++) if (!near(pixel(frames,i,59,83),pixel(frames,0,59,83),25)) gifMoved=true;
        check(gifMoved,"GIF sampled at export time");
        byte[] sound=decode(first,"-map","0:a:0","-ac","1","-ar","48000","-f","s16le");
        check(Math.abs(sound.length/2-76800)<=1024,"audio mux matches video length");
        check(audioPeak(sound,0.15,0.4)<60 && audioPeak(sound,0.6,0.85)>4000 && audioPeak(sound,1.15,1.45)<60,
            "WAV is delayed by clip offset minus export start, then padded");

        Path cancelled=folder.resolve("cancelled.mp4");
        Files.writeString(cancelled,"original destination");
        var job=new MovieExport.Job();
        try (MovieScene scene=MovieScene.capture(source,clip)) {
            try {
                MovieExport.write(scene,options,cancelled,true,job,p->{if (p>=25) job.cancel();});
                throw new AssertionError("cancel did not abort");
            } catch (CancellationException expected) {}
        }
        check(Files.readString(cancelled).equals("original destination"),"cancellation left the previous file intact");
        try (var files=Files.list(folder)) {
            check(files.noneMatch(p->p.getFileName().toString().startsWith(".hyperzebra-movie-")),"temporary output cleaned up");
        }

        // A card timeline: its BGM placed at 100 ms, its sound mixed from the timeline's start (ShowMix)
        int voice=MediaImport.addTimelineAudio(stack.rsrc,"Short voice",TimelineAudio.parse(wav(8000,2,0.35,0.55)));
        var timeline=new Show.Def("Timeline scene",false,Show.Start.MANUAL,null,false,1800,new Show.Sound(Show.WAV,voice,100,2000),
            List.of(),List.of(new Show.Motion(0,track)),List.of(),List.of());
        check(MovieExport.durationMs(timeline)==1800 && MovieExport.hasAudio(timeline),"a card timeline can be exported");
        Path excerpt=folder.resolve("excerpt.mp4");
        export(source,timeline,new MovieExport.Options(WIDTH,HEIGHT,20,250,950,MATTE,true),excerpt);
        byte[] excerptSound=decode(excerpt,"-map","0:a:0","-ac","1","-ar","48000","-f","s16le");
        check(audioPeak(excerptSound,0,0.15)<60 && audioPeak(excerptSound,0.24,0.36)>4000 && audioPeak(excerptSound,0.45,0.65)<60,
            "excerpt uses the timeline's BGM at its place");
        var follower=clip;
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard visible=stack.curCard;
        check(visible!=source,"test moved away from the export card");
        Path silent=folder.resolve("silent.mp4");
        export(source,follower,new MovieExport.Options(WIDTH,HEIGHT,20,0,125,MATTE,false),silent);
        check(!probe(silent).contains("aac") && stack.curCard==visible,"silent output can render an offscreen card");

        String ffmpeg=System.getProperty("hz.ffmpeg");
        try {
            System.setProperty("hz.ffmpeg",folder.resolve("missing-ffmpeg").toString());
            try (MovieScene scene=MovieScene.capture(source,clip)) {
                MovieExport.write(scene,options,cancelled,true,new MovieExport.Job(),p->{});
                throw new AssertionError("missing encoder did not fail");
            } catch (java.io.IOException expected) {
                check(expected.getMessage().contains("FFmpeg is needed"),expected.toString());
            }
            check(Files.readString(cancelled).equals("original destination"),"encoder failure left the previous file intact");
        } finally {
            if (ffmpeg==null) System.clearProperty("hz.ffmpeg"); else System.setProperty("hz.ffmpeg",ffmpeg);
        }
        System.out.println("MovieExportTest OK");
    }
}
