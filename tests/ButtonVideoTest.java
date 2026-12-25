import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.*;
import java.util.concurrent.atomic.*;
import java.util.zip.ZipFile;
import javax.sound.sampled.*;

/** Original H.264/AAC fixtures, real decoder pipes, a measurable audio device and portable exports. */
public class ButtonVideoTest {
    static int checks;static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static void fixture(File file,int seconds) throws Exception {
        List<String> args=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-f","lavfi","-i",
            "color=c=0x00ff00:s=160x90:r=30:d="+seconds+",drawbox=x=10:y=10:w=40:h=40:color=red:t=fill,drawbox=x=100:y=10:w=40:h=40:color=blue:t=fill:enable='gte(t,1)'",
            "-f","lavfi","-i","sine=frequency=440:sample_rate=44100:duration="+seconds,"-c:v","libx264","-threads","2","-pix_fmt","yuv420p","-profile:v","high","-c:a","aac","-movflags","+faststart",file.getAbsolutePath()));
        ButtonVideoTools.capture(args,1024);
    }
    static ButtonMedia settings(int id,String uri,ButtonVideoTools.Info info,int repeat,long from,long to,boolean audio,ChromaKey key){
        return new ButtonMedia(id,uri,"stretch","script",repeat,"video",info.width(),info.height(),info.durationMs(),audio,100,false,from,to,0,key);
    }
    static void variants(File source,File rotated,File vfr)throws Exception {
        ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-display_rotation","90","-i",source.getAbsolutePath(),"-c","copy",rotated.getAbsolutePath()),1024);
        ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",source.getAbsolutePath(),"-vf","select='if(lt(t,1),not(mod(n,3)),1)'","-fps_mode","vfr","-c:v","libx264","-threads","2","-pix_fmt","yuv420p","-c:a","copy",vfr.getAbsolutePath()),1024);
    }
    static void await(java.util.function.BooleanSupplier condition,String text) throws Exception {
        long end=System.nanoTime()+8_000_000_000L;while(!condition.getAsBoolean()&&System.nanoTime()<end)Thread.sleep(10);check(condition.getAsBoolean(),text);
    }
    static final class SoundStats {volatile long written,started;volatile boolean closed;volatile int peak;long frames(){return Math.min(written,Math.max(0,System.nanoTime()-started)*48000/1_000_000_000L);}}
    static SoundStats latest;
    static SourceDataLine audio(AudioFormat format){
        SoundStats stats=latest=new SoundStats();
        return (SourceDataLine)java.lang.reflect.Proxy.newProxyInstance(ButtonVideoTest.class.getClassLoader(),new Class<?>[]{SourceDataLine.class},(p,m,a)->{
            switch(m.getName()){
                case "start": stats.started=System.nanoTime();return null;
                case "write": {byte[] bytes=(byte[])a[0];int off=(int)a[1],len=(int)a[2];for(int i=off;i+1<off+len;i+=2)stats.peak=Math.max(stats.peak,Math.abs((short)((bytes[i]&255)|(bytes[i+1]<<8))));stats.written+=len/4;Thread.sleep(Math.max(1,len/4*1000L/48000));return len;}
                case "getLongFramePosition": return stats.frames();
                case "getFramePosition": return (int)stats.frames();
                case "close": stats.closed=true;return null;
                case "drain": while(!stats.closed&&stats.frames()<stats.written)Thread.sleep(2);return null;
                case "getFormat": return format;
                case "getControls": return new Control[0];
            }
            if(m.getReturnType()==boolean.class)return !stats.closed;if(m.getReturnType()==int.class)return 0;if(m.getReturnType()==long.class)return 0L;if(m.getReturnType()==float.class)return 0f;return null;
        });
    }
    static void disableFFmpeg(Path dir){
        System.setProperty("hz.ffmpeg",dir.resolve("no-ffmpeg").toString());
        System.setProperty("hz.ffprobe",dir.resolve("no-ffprobe").toString());
    }
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("hz-button-video");File source=dir.resolve("映像 # 100%.mp4").toFile();fixture(source,3);
        File rotated=dir.resolve("rotated.mp4").toFile(),vfr=dir.resolve("vfr.mp4").toFile();variants(source,rotated,vfr);
        if(args.length==2&&args[0].equals("--fixture")){Files.copy(source.toPath(),Path.of(args[1]),StandardCopyOption.REPLACE_EXISTING);Files.copy(rotated.toPath(),Path.of(args[1]+".rotated"),StandardCopyOption.REPLACE_EXISTING);Files.copy(vfr.toPath(),Path.of(args[1]+".vfr"),StandardCopyOption.REPLACE_EXISTING);return;}
        File fps24=dir.resolve("24fps.mp4").toFile();ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",source.getAbsolutePath(),"-vf","fps=24","-c:v","libx264","-threads","2","-pix_fmt","yuv420p","-an",fps24.getAbsolutePath()),1024);
        File longMovie=dir.resolve("long.mp4").toFile();fixture(longMovie,60);
        boolean nativeOnly=ButtonVideoTools.nativeHelper()!=null;
        if(nativeOnly)disableFFmpeg(dir);
        ButtonVideoTools.Info info=ButtonVideoTools.probe(source);check(info.width()==160&&info.height()==90&&info.audio()&&info.durationMs()==3000,"H.264 / AAC metadata");
        BufferedImage poster=ButtonVideoTools.poster(source,info,0);check((poster.getRGB(80,70)>>>8&255)>240,"first poster");
        ButtonVideoTools.Info rotatedInfo=ButtonVideoTools.probe(rotated);check(rotatedInfo.width()==90&&rotatedInfo.height()==160,"rotation uses display dimensions");
        BufferedImage rotatedPoster=ButtonVideoTools.poster(rotated,rotatedInfo,1200);
        check(rotatedPoster.getHeight()==160&&(rotatedPoster.getRGB(25,134)>>>16&255)>220,
            "rotated stream matches metadata and counterclockwise orientation");
        ButtonVideoTools.Info variable=ButtonVideoTools.probe(vfr);check(variable.durationMs()==3000&&(ButtonVideoTools.poster(vfr,variable,1200).getRGB(120,30)&255)>220,"VFR uses timestamps when seeking");
        ButtonVideoTools.Info film=ButtonVideoTools.probe(fps24);check((ButtonVideoTools.poster(fps24,film,3000).getRGB(120,30)&255)>220,"24 fps final poster survives an end seek");
        HzImage colors=new HzImage(3,1,new int[]{0xff00ff00,0x8000f000,0xffff0000}),out=new HzImage(3,1);new ChromaKey(true,0x00ff00,0,20).apply(colors,out);
        check(out.argb[0]>>>24==0&&(out.argb[1]>>>24)>0&&(out.argb[1]>>>24)<128&&out.argb[2]>>>24==255,"key, feather and original alpha");
        Path folder=dir.resolve("Video.hzb");NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);PlayerSim sim=PlayerSim.open(folder.toString());
        OStack st=HZ.stack();TTalk.lockErrorDialogs=true;CorePlayerTest.msg(sim,"doMenu \"New Card\"");CorePlayerTest.msg(sim,"doMenu \"New Button\"");CorePlayerTest.msg(sim,"choose browse tool");
        OCard card=st.curCard;OButton button=card.btnList.get(0);button.name="Movie";button.style=1;button.showName=false;button.left=10;button.top=10;button.width=160;button.height=90;
        int id=MediaImport.addVideo(st.rsrc,source,16000);byte[] original=Files.readAllBytes(source.toPath());check(Arrays.equals(original,Files.readAllBytes(Path.of(st.rsrc.getFilePathAll(id,"VIDE")))),"encoded movie preserved");
        DesktopButtonVideo.audioDevice=ButtonVideoTest::audio;
        DesktopButtonVideo filmClip=new DesktopButtonVideo(st,settings(0,fps24.toURI().toString(),film,1,0,0,false,ChromaKey.NONE));
        try{filmClip.request(false,3_000_000);await(()->filmClip.state().equals("paused"),"24 fps end seek completes");check(filmClip.timeUs()==3_000_000&&(filmClip.frame().get(120,30)&255)>220,"end seek retains final film frame");}finally{filmClip.close();}
        ButtonMedia m=settings(id,"",info,1,200,1801,true,new ChromaKey(true,0x00ff00,18,10));
        DesktopButtonVideo clip=new DesktopButtonVideo(st,m);
        try {
            clip.request(false,200000);await(()->clip.state().equals("paused")&&clip.frame()!=null,"paused video frame");check(clip.timeUs()==200000,"paused source time");
            clip.request(true,-1);await(()->clip.timeUs()>400000&&latest!=null&&latest.peak>1000,"AAC decoded and audio sample clock advances");
            clip.volume(0,true);Thread.sleep(200);latest.peak=0;Thread.sleep(120);check(latest.peak==0,"software mute");
            clip.request(false,-1);long stopped=clip.timeUs();await(()->clip.state().equals("paused"),"stop decoder");Thread.sleep(80);check(clip.timeUs()==stopped,"pause holds clock");
            clip.request(false,1200000);await(()->clip.state().equals("paused"),"seek completes");check((clip.frame().get(120,30)&255)>220,"seek reaches later blue frame");
            clip.volume(40,false);clip.request(true,1700000);await(()->clip.state().equals("ended"),"trim end reached");check(clip.timeUs()==1801000,"end keeps last time");
        }finally{clip.close();}check(latest.closed,"audio device closes");
        UiHost.set(new UiHost(){@Override ButtonVideo openButtonVideo(OStack owner,ButtonMedia media)throws IOException{return new DesktopButtonVideo(owner,media);}});
        button.media=m;st.animations.frame(button,card);await(()->st.animations.mediaState(button,card).equals("paused"),"session video ready");
        String before=GifAnimationTest.xml(button);st.changed=false;card.changed=false;
        st.animations.seek(button,card,1000000);await(()->st.animations.mediaState(button,card).equals("paused"),"session seek");
        HzImage keyed=st.animations.frame(button,card);check(keyed.get(80,70)>>>24==0&&keyed.get(25,25)>>>24==255,"session key removes compressed green, preserves actor");
        st.animations.volume(button,card,25,true);check(st.animations.volume(button,card)==25&&st.animations.muted(button,card),"runtime sound controls");
        BufferedImage painted=CoreScaledIconTest.render(st);check(painted.getRGB(90,80)==0xffffffff,"keyed movie composites with card");
        check(before.equals(GifAnimationTest.xml(button))&&!st.changed&&!card.changed,"video time / sound never saved");
        OCard other=new OCard(st);other.id=card.id+9000;st.curCard=other;st.animations.tick();st.curCard=card;st.animations.tick();check(st.animations.mediaTime(button,card)==1000000,"card round trip holds video time");st.cdCacheList.remove(other);
        OButton linked=new OButton(card,card.newPartId());card.btnList.add(linked);card.partsList.add(linked);linked.setVisible(false);linked.media=settings(0,MediaFiles.reference(source.getAbsolutePath()).toString(),info,0,0,0,true,ChromaKey.NONE);
        st.saveXML=XMLwrite.withoutAutosave(st);check(st.saveXML.saveStackNow(),"settings save");byte[] xml=Files.readAllBytes(st.file.toPath());
        File player=Files.createDirectory(dir.resolve("player")).toFile();for(String f:WebExport.PLAYER_FILES)Files.writeString(new File(player,f).toPath(),"<html lang=\"en\">test</html>");
        File web=dir.resolve("web").toFile();WebExport.export(st,player,web);check(Arrays.equals(xml,Files.readAllBytes(st.file.toPath())),"export does not mutate author stack");
        File packed=new File(web,WebExport.stackFileName(st));try(ZipFile zip=new ZipFile(packed)){
            check(Arrays.equals(original,zip.getInputStream(zip.getEntry(st.rsrc.getFileName1(id,"VIDE"))).readAllBytes()),"raw MP4 packed");
            String exported=new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);check(!exported.contains("file:")&&!exported.contains(source.getAbsolutePath()),"links become portable resources");}
        st.animations.clear();Files.delete(source.toPath());
        OStack reopened=new OStack(null);reopened.rsrc=new Rsrc(reopened);HZ.setStack(reopened);check(HeadlessStacks.open(reopened,packed.getPath(),false),"packed video stack reopens");
        OCard saved=reopened.GetCardbyId(card.id);reopened.curCard=saved;OButton again=saved.GetBtnbyId(button.id),exportedLink=saved.GetBtnbyId(linked.id);
        check(again.media.equals(m)&&again.left==10,"video configuration round trip");check(exportedLink.media.video()&&exportedLink.media.uri.isEmpty()&&exportedLink.media.resource>0,"linked movie embedded");
        ButtonVideoTools.Info longInfo=ButtonVideoTools.probe(longMovie);
        DesktopButtonVideo longClip=new DesktopButtonVideo(reopened,settings(0,longMovie.toURI().toString(),longInfo,1,0,0,false,ChromaKey.NONE));
        long started=System.nanoTime();longClip.request(true,30_000_000);await(()->longClip.frame()!=null,"long movie streams from seek");check(System.nanoTime()-started<5_000_000_000L,"long movie needs no full-frame expansion");longClip.close();
        System.setProperty("hz.video.helper","none");
        disableFFmpeg(dir);
        DesktopButtonVideo unavailable=new DesktopButtonVideo(reopened,settings(0,longMovie.toURI().toString(),longInfo,1,0,0,false,ChromaKey.NONE));
        try{unavailable.request(false,0);await(()->unavailable.state().equals("unavailable"),"missing FFmpeg is reported asynchronously");check(unavailable.error().contains("FFmpeg"),"missing dependency error");}finally{unavailable.close();}
        System.out.println("ButtonVideoTest OK "+checks+(nativeOnly?" (OS decoder, FFmpeg disabled)":" (FFmpeg)"));
    }
}
