import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** A stack timeline exported straight to MP4/GIF: the starting card, a card switch with its visual effect, the second
 *  card's motion and the BGM, all without running the timeline in the card window. */
public class StackMovieTest {
    private static final int W=160, H=100;
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
    private static OButton block(OCard card,int color) {
        OButton button=new OButton(card,card.newPartId());
        button.name="Block"; button.left=0; button.top=0; button.width=W; button.height=H;
        button.style=2; button.showName=false; button.bgColor=new Color(color);
        card.btnList.add(button); card.partsList.add(button);
        return button;
    }
    private static OButton dot(OCard card) {
        OButton button=new OButton(card,card.newPartId());
        button.name="Dot"; button.left=10; button.top=40; button.width=20; button.height=20;
        button.style=2; button.showName=false; button.bgColor=Color.WHITE;
        card.btnList.add(button); card.partsList.add(button);
        return button;
    }
    private static void clear(OCard card) {
        card.btnList.clear(); card.fldList.clear(); card.partsList.clear(); card.bitmapName="";
        if (card.bg!=null) { card.bg.showPict=false; card.bg.btnList.clear(); card.bg.fldList.clear(); card.bg.partsList.clear(); }
    }
    private static int rgb(byte[] data,int frame,int x,int y) {
        int i=((frame*H+y)*W+x)*3;
        return (data[i]&255)<<16|(data[i+1]&255)<<8|(data[i+2]&255);
    }
    private static boolean near(int a,int b,int tolerance) {
        for (int s=0;s<=16;s+=8) if (Math.abs((a>>s&255)-(b>>s&255))>tolerance) return false;
        return true;
    }

    public static void main(String[] args) throws Exception {
        Path folder=Files.createTempDirectory("stack-movie");
        Path hzb=folder.resolve("Stack.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),hzb);
        PlayerSim sim=PlayerSim.open(hzb.toString());
        OStack stack=HZ.stack();
        stack.width=W; stack.height=H;
        OCard first=stack.curCard;
        clear(first);
        block(first,0xd02020);
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard second=stack.curCard;
        clear(second);
        block(second,0x2040d0);
        OButton moving=dot(second);
        CorePlayerTest.msg(sim,"go to card id "+first.id);
        check(stack.curCard==first,"back on the first card");

        // effects as the card switch writes them
        check(StackMovie.effect(stack,"wipe left fast")!=null && StackMovie.effect(stack,"wipe left fast").durationMillis()>0,"wipe parsed");
        check(StackMovie.effect(stack,"")==null && StackMovie.effect(stack,"pixel no such effect")==null,"none / unknown pixel effect: a plain switch");

        int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(MovieExportTestWav.wav(8000,2)));
        var motion=new Show.Motion(second.id,TimelineTest.track(moving,Timeline.Property.POSITION,
            TimelineTest.key(500,20,50),TimelineTest.key(1500,140,50)));
        Show.Def opening=new Show.Def("Opening",true,Show.Start.OPEN_STACK,null,false,1500,new Show.Sound(Show.WAV,tone,0,1500),
            List.of(),List.of(motion),List.of(new Show.Cut(500,second.id,"wipe left fast")),List.of());
        stack.shows=List.of(opening);
        check(MovieExport.durationMs(opening)==1500,"a stack timeline has its length");

        try (StackMovie movie=StackMovie.capture(stack,opening,first.id)) {
            check(movie.shot(100_000).card()==first.id && movie.shot(100_000).effect()==null,"before the switch: the starting card");
            var during=movie.shot(520_000);
            check(during.card()==second.id && during.previous()==first.id && during.effect()!=null && during.progress()>0,"during the wipe");
            long wipeMs=during.effect().durationMillis();
            check(movie.shot((500+wipeMs+10)*1000L).effect()==null,"after the wipe: the second card alone");

            Path mp4=folder.resolve("Opening.mp4");
            MovieExport.write(movie,new MovieExport.Options(W,H,20,0,1500,0xffffff,true),mp4,false,new MovieExport.Job(),p->{});
            byte[] frames=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",mp4.toString(),
                "-map","0:v:0","-pix_fmt","rgb24","-f","rawvideo","pipe:1"),8*1024*1024);
            check(frames.length==W*H*3*30,"30 frames: "+frames.length/(W*H*3));
            check(near(rgb(frames,2,80,20),0xd02020,24),"0.1 s: the first card");
            // the wipe from the left: at frame 10 (500 ms) it has just begun; part way it shows both cards
            int mid=10+(int)Math.max(1,wipeMs*20/1000/2);
            check(near(rgb(frames,mid,150,20),0xd02020,30) || near(rgb(frames,mid,5,20),0xd02020,30),"part way through the wipe: some of the first card");
            boolean both=false;
            for (int x=0;x<W;x+=4) if (near(rgb(frames,mid,x,20),0x2040d0,30)) both=true;
            check(both,"part way through the wipe: some of the second card");
            check(near(rgb(frames,24,80,20),0x2040d0,24),"1.2 s: the second card");
            // the dot moves on the second card: at 1.0 s it is at x=80, at 1.4 s at x=128
            check(near(rgb(frames,20,80,50),0xffffff,30) && near(rgb(frames,28,128,50),0xffffff,30),"the second card's motion");
            byte[] sound=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",mp4.toString(),
                "-map","0:a:0","-ac","1","-ar","48000","-f","s16le","pipe:1"),8*1024*1024);
            int peak=0;
            for (int i=0;i+1<sound.length;i+=2) peak=Math.max(peak,Math.abs((short)((sound[i]&255)|sound[i+1]<<8)));
            check(sound.length/2>=70_000 && peak>3000,"the BGM is in the video: "+peak);

            Path gif=folder.resolve("Opening.gif");
            MovieExport.writeGif(movie,new MovieExport.GifOptions(W,H,10,0,1500,0xffffff,0,false),gif,false,new MovieExport.Job(),p->{});
            var read=GifExportTest.read(Files.readAllBytes(gif));
            int total=0;
            for (var f:read.frames()) total+=f.delay();
            check(total==150,"GIF: the whole timeline in 1/100 s: "+total);
            check(near(read.frames().get(0).argb()[20*W+80],0xd02020,8)
                && near(read.frames().get(read.frames().size()-1).argb()[20*W+80],0x2040d0,8),"GIF: from the first card to the second");
        }
        check(stack.curCard==first && !stack.animations.showsRunning(),"the card window stayed on its card and no timeline started");
        System.out.println("StackMovieTest OK");
        System.exit(0);
    }
}

/** A plain sine WAV (16-bit mono). */
final class MovieExportTestWav {
    static byte[] wav(int rate,int seconds) {
        int size=rate*seconds*2;
        java.nio.ByteBuffer out=java.nio.ByteBuffer.allocate(44+size).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        out.putInt(0x46464952).putInt(36+size).putInt(0x45564157);
        out.putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)1);
        out.putInt(rate).putInt(rate*2).putShort((short)2).putShort((short)16);
        out.putInt(0x61746164).putInt(size);
        for (int i=0;i<rate*seconds;i++) out.putShort((short)Math.round(11000*Math.sin(2*Math.PI*440*i/(double)rate)));
        return out.array();
    }
}
