import java.awt.Color;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;

/**
 * MP4 export with the scripts running (ScriptedMovie, hz movie in a process of its own): an idle handler moves a dot by the
 * stack timeline's own time, a marker's handler hides the red block, and the timeline's BGM is heard; none of these is in
 * the timeline-only export. The frames are drawn on the movie's own clock, so the dot is where the script put it at each
 * frame's time.
 */
public class ScriptedMovieTest {
    private static final int W=160, H=100, FPS=20;
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }
    private static int rgb(byte[] data,int frame,int x,int y) {
        int i=((frame*H+y)*W+x)*3;
        return (data[i]&255)<<16|(data[i+1]&255)<<8|(data[i+2]&255);
    }
    private static boolean near(int a,int b,int tolerance) {
        for (int s=0;s<=16;s+=8) if (Math.abs((a>>s&255)-(b>>s&255))>tolerance) return false;
        return true;
    }
    /** Where the dot is in a frame: the middle of the white run on its row (-1: none) */
    private static int dotX(byte[] frames,int frame) {
        int from=-1,to=-1;
        for (int x=0;x<W;x++) if (near(rgb(frames,frame,x,50),0xffffff,40)) { if (from<0) from=x; to=x; }
        return from<0?-1:(from+to)/2;
    }

    public static void main(String[] args) throws Exception {
        Path folder=Files.createTempDirectory("scripted-movie");
        Path stackFolder=folder.resolve("Scripted.hzb");
        Files.createDirectories(stackFolder);
        Platform.set(new PortablePlatform());
        Host.set(new HeadlessHost());
        UiHost.set(new UiHost());
        HZ.setIntl(new International("en"));
        OStack stack=new OStack(null);
        HZ.setStack(stack);
        stack.file=stackFolder.resolve("_stack.xml").toFile();
        stack.name="Scripted";
        stack.width=W; stack.height=H; stack.userLevel=5;
        stack.createdByVersion=stack.lastCompactedVersion=stack.firstEditedVersion=stack.lastEditedVersion=HZ.longVersion;
        stack.fontList.add(stack.new fontClass(0,"SansSerif"));
        java.util.Arrays.fill(stack.Pattern,"0000000000000000");
        stack.setScript("on animationMarker show, marker\n  if marker is \"hide\" then hide card button \"Block\"\nend animationMarker");
        OBackground bg=new OBackground(stack);
        bg.id=100; bg.bitmapName=""; bg.setScript("");
        stack.AddNewBg(bg);
        stack.firstBg=bg.id;
        OCard card=new OCard(stack);
        card.id=200; card.bg=bg; card.bgid=bg.id; card.parent=bg; card.bitmapName="";
        // the dot follows the timeline's time: 10 + time / 10 (x = 60 at 0.5 s, 110 at 1 s)
        card.setScript("on idle\n  animation time \"Show\" of this stack\n  put the result into t\n"
            +"  if t is a number then set the loc of card button \"Dot\" to 10 + round(t / 10), 50\n  pass idle\nend idle");
        stack.AddNewCard(card.id);
        stack.firstCard=card.id; stack.curCard=card;
        OButton block=new OButton(card,1);
        block.name="Block"; block.left=120; block.top=0; block.width=40; block.height=30; block.style=2; block.showName=false;
        block.bgColor=new Color(0xd02020); block.setScript("");
        OButton dot=new OButton(card,2);
        dot.name="Dot"; dot.left=0; dot.top=40; dot.width=20; dot.height=20; dot.style=2; dot.showName=false;
        dot.bgColor=Color.WHITE; dot.color=Color.WHITE; dot.setScript("");
        for (OButton b:new OButton[]{block,dot}) { card.partsList.add(b); card.btnList.add(b); }
        // a whole black card under them, so that the white dot stands out
        card.bitmapName="BMAP_200.png";
        java.awt.image.BufferedImage black=new java.awt.image.BufferedImage(W,H,java.awt.image.BufferedImage.TYPE_INT_RGB);
        javax.imageio.ImageIO.write(black,"png",stackFolder.resolve(card.bitmapName).toFile());
        int tone=MediaImport.addTimelineAudio(stack.rsrc,"Tone",TimelineAudio.parse(MovieExportTestWav.wav(8000,2)));
        stack.shows=List.of(new Show.Def("Show",true,Show.Start.MANUAL,null,false,1500,new Show.Sound(Show.WAV,tone,0,1500),
            List.of(),List.of(),List.of(),List.of(new Timeline.Marker(600,"hide"))));
        Extensions.declare(stack,Extensions.TIMELINE,true);
        stack.saveXML=XMLwrite.withoutAutosave(stack);
        check(stack.saveXML.saveStackNow(),"the stack is written");

        Path mp4=folder.resolve("Show.mp4");
        List<String> command=new ArrayList<>(List.of(Path.of(System.getProperty("java.home"),"bin","java").toString(),
            "-Djava.awt.headless=true","--enable-native-access=ALL-UNNAMED","-cp",System.getProperty("java.class.path"),"HzCli","movie",
            stackFolder.toString(),"--out",mp4.toString(),"--timeline","Show","--card","200","--size",W+"x"+H,"--fps",Integer.toString(FPS),
            "--background","000000"));
        Process process=new ProcessBuilder(command).redirectErrorStream(true).start();
        String output=new String(process.getInputStream().readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
        int code=process.waitFor();
        check(code==0,"hz movie ends well: "+code+"\n"+output);
        check(output.contains("progress 3") && output.contains("progress 100") && output.contains("saved "),"progress and the end are reported: "+output);

        byte[] frames=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",mp4.toString(),
            "-map","0:v:0","-pix_fmt","rgb24","-f","rawvideo","pipe:1"),8*1024*1024);
        check(frames.length==W*H*3*30,"30 frames: "+frames.length/(W*H*3));
        // the idle handler: the dot at 10 + t/10 (one idle a frame or more: within a few pixels)
        int at5=dotX(frames,10), at10=dotX(frames,20), at14=dotX(frames,28);
        check(Math.abs(at5-60)<=6 && Math.abs(at10-110)<=6 && Math.abs(at14-150)<=6,"the dot follows the script: "+at5+", "+at10+", "+at14);
        // the marker's handler hid the block after 600 ms
        check(near(rgb(frames,6,140,10),0xd02020,40),"0.3 s: the block is there: "+Integer.toHexString(rgb(frames,6,140,10)));
        check(near(rgb(frames,16,140,10),0x000000,40),"0.8 s: the marker's handler hid it: "+Integer.toHexString(rgb(frames,16,140,10)));
        byte[] sound=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",mp4.toString(),
            "-map","0:a:0","-ac","1","-ar","48000","-f","s16le","pipe:1"),8*1024*1024);
        int peak=0;
        for (int i=0;i+1<sound.length;i+=2) peak=Math.max(peak,Math.abs((short)((sound[i]&255)|sound[i+1]<<8)));
        check(sound.length/2>=70_000 && peak>3000,"the timeline's BGM is heard: "+peak);

        // the export dialog's way: the same in a process started from here, its progress passed on (no sound this time)
        Path second=folder.resolve("Dialog.mp4");
        int[] last={-1};
        ScriptedMovie.inProcess(new ScriptedMovie.Run(stack,ScriptedMovie.Scope.STACK,"Show",200),
            new MovieExport.Options(W,H,FPS,0,1000,0,false),second,false,new MovieExport.Job(),p->last[0]=Math.max(last[0],p));
        check(Files.size(second)>0 && last[0]==100,"the dialog's export: "+last[0]);
        byte[] again=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",second.toString(),
            "-map","0:v:0","-pix_fmt","rgb24","-f","rawvideo","pipe:1"),8*1024*1024);
        check(again.length==W*H*3*20 && Math.abs(dotX(again,10)-60)<=6,"the dialog's export: 1 s, the scripts ran: "+again.length/(W*H*3)+" frames, dot "+dotX(again,10));
        // a GIF and VR 360 the same way (the card has no 3D: in VR it is on a screen ahead)
        Path gifFile=folder.resolve("Show.gif");
        ScriptedMovie.inProcess(new ScriptedMovie.Run(stack,ScriptedMovie.Scope.STACK,"Show",200),
            new MovieExport.GifOptions(W,H,10,0,1000,0,0,false),gifFile,false,new MovieExport.Job(),p->{});
        var gif=GifExportTest.read(Files.readAllBytes(gifFile));
        int gifTotal=0;
        for (var f:gif.frames()) gifTotal+=f.delay();
        check(gifTotal==100,"GIF: one second: "+gifTotal);
        int lastDot=-1;
        int[] lastFrame=gif.frames().get(gif.frames().size()-1).argb();
        for (int x=0;x<W;x++) if (near(lastFrame[50*W+x]&0xffffff,0xffffff,40)) lastDot=x;
        check(lastDot>=100 && lastDot<=125,"GIF: the script moved the dot (to about 110 at 0.9-1 s): "+lastDot);
        Path vr=folder.resolve("Show.mov");
        ScriptedMovie.inProcess(new ScriptedMovie.Run(stack,ScriptedMovie.Scope.STACK,"Show",200),
            new ImmersiveExport.Options(ApmpVideo.Layout.MONO_360,128,10,0,1000,0,true,0),vr,false,new MovieExport.Job(),p->{});
        String info=ApmpVideoTest.probe(vr);
        check(info.contains("nb_frames=10") && info.contains("projection=equirectangular") && info.contains("codec_name=aac"),"VR 360 with its sound: "+info);
        byte[] round=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",vr.toString(),
            "-frames:v","1","-pix_fmt","rgb24","-f","rawvideo","pipe:1"),1024*1024);
        int corner=(round[0]&255)<<16|(round[1]&255)<<8|(round[2]&255), red=0;
        for (int i=0;i+2<round.length;i+=3) if (near((round[i]&255)<<16|(round[i+1]&255)<<8|(round[i+2]&255),0xd02020,50)) red++;
        check(near(corner,ImmersiveExport.SCREEN_BACKGROUND&0xffffff,24) && red>4,"VR: the card on its screen (the red block) in a dark room: "+Integer.toHexString(corner)+" "+red);

        // a stack whose file is gone: a clear message
        stack.file=folder.resolve("missing/_stack.xml").toFile();
        try {
            ScriptedMovie.inProcess(new ScriptedMovie.Run(stack,ScriptedMovie.Scope.STACK,"Show",200),
                new MovieExport.Options(W,H,FPS,0,1000,0,false),folder.resolve("x.mp4"),false,new MovieExport.Job(),p->{});
            check(false,"no file, no video");
        } catch (java.io.IOException e) { check(e.getMessage().startsWith("Save the stack first"),"message: "+e.getMessage()); }
        System.out.println("ScriptedMovieTest OK");
        System.exit(0);
    }
}
