import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;
import java.util.Set;

/** Check the pixels and script messages during a go, including a card with no soundtrack. */
public class LiveCardTransitionTest {
    private static final int FROM_COLOR=0xffbe00ba, TO_COLOR=0xff00a7ae;
    private static final class Sim extends PlayerSim {
        final List<Movie> movies = new ArrayList<>();
        int maxAudible;
        @Override public ButtonVideo openButtonVideo(OStack stack,ButtonMedia media) {
            Movie movie = new Movie(this);
            movies.add(movie);
            return movie;
        }
        void countAudio() {
            int audible=0;
            for (Movie movie:movies) if(movie.playing && !movie.muted) audible++;
            maxAudible=Math.max(maxAudible,audible);
        }
    }
    private static final class Movie extends ButtonVideo {
        final Sim sim;
        final HzImage image = new HzImage(2,2);
        boolean playing, muted;
        long held, anchor;
        Movie(Sim sim) { this.sim=sim; }
        @Override HzImage frame() {
            int color=(timeUs()/90_000)%2==0?0xffff8800:0xff0088ff;
            java.util.Arrays.fill(image.argb,color);
            image.version++;
            return image;
        }
        @Override long timeUs() { return held+(playing?(sim.now-anchor)/1000:0); }
        @Override String state() { return playing?"playing":"paused"; }
        @Override String error() { return ""; }
        @Override void request(boolean play,long seekUs) {
            held=seekUs<0?timeUs():seekUs;
            anchor=sim.now;playing=play;sim.countAudio();
        }
        @Override void volume(int percent,boolean mute) { muted=mute || percent==0;sim.countAudio(); }
        @Override void close() { playing=false; }
    }
    private static void check(boolean value,String message) {
        if (!value) throw new AssertionError(message);
    }
    private static OButton button(OCardBase owner,String name,int left,int top,int width,int height,Color color) {
        OButton button=new OButton(owner,owner.newPartId());
        button.name=name;button.style=2;button.showName=false;
        button.left=left;button.top=top;button.width=width;button.height=height;button.bgColor=color;
        owner.btnList.add(button);owner.partsList.add(button);owner.changed=true;
        return button;
    }
    private static Timeline.Clip dance(OButton button,String name,Timeline.Trigger trigger,String marker) {
        int x=button.left+button.width/2, y=button.top+button.height/2;
        return new Timeline.Clip(name,2000,0,1,trigger,null,
            List.of(TimelineTest.track(button,Timeline.Property.POSITION,TimelineTest.key(0,x,y),TimelineTest.key(2000,x,y+140))),
            null,List.of(new Timeline.Marker(500,marker)));
    }
    private static int centerY(BufferedImage image,int color) {
        int sum=0,count=0;
        for (int y=60;y<236;y++) for (int x=0;x<image.getWidth();x++) {
            if (image.getRGB(x,y)==color) { sum+=y;count++; }
        }
        return count>30?sum/count:-1;
    }
    private static void colorRow(BufferedImage image,int row,int left,int right,Set<Integer> colors,Set<Integer> valid) {
        for (int x=left;x<right;x++) {
            int color=image.getRGB(x,row);
            if (valid.contains(color)) colors.add(color);
            if (valid.contains(0xff00ff00)) {
                int r=color>>16&255, g=color>>8&255, b=color&255;
                if (g>190 && r<70 && b<70) colors.add(0xff00ff00);
                if (b>190 && r<70 && g<70) colors.add(0xff0000ff);
            }
        }
    }
    private static void go(PlayerSim sim,OCard card,String effect) {
        CorePlayerTest.msg(sim,effect+"\ngo card id "+card.id);
    }

    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("live-card");
        Path folder=dir.resolve("Live.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        Sim sim=new Sim();
        PlayerSim.open(sim,folder.toString(),"en");
        OStack stack=HZ.stack();
        OCard first=stack.curCard;
        first.btnList.clear();
        first.fldList.clear();
        first.partsList.clear();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard second=stack.curCard;
        OButton oldDancer=button(first,"First dancer",385,75,24,18,new Color(FROM_COLOR,true));
        OButton newDancer=button(second,"Next dancer",90,75,24,18,new Color(TO_COLOR,true));
        first.timelines=List.of(dance(oldDancer,"First motion",Timeline.Trigger.SCRIPT,"outgoing marker"));
        second.timelines=List.of(dance(newDancer,"Next motion",Timeline.Trigger.OPEN_CARD_EACH,"incoming marker"));
        first.setScript("on closeCard\n put \"closed first\"\nend closeCard");
        second.setScript("on openCard\n put \"opened second\"\nend openCard");
        stack.setScript("on animationMarker clipName, markerName\n put markerName\nend animationMarker");

        File gif=dir.resolve("Changing.gif").toFile();
        GifAnimationTest.gif(gif,0);
        int animation=MediaImport.addAnimation(stack.rsrc,gif,16001);
        OButton oldGif=button(first,"First GIF",385,25,40,24,Color.WHITE);
        OButton newGif=button(second,"Next GIF",90,25,40,24,Color.WHITE);
        OBackground background=second.bg;
        check(background.id==first.bgid,"test cards share the same background");
        OButton video=button(background,"Shared video",215,260,80,45,Color.WHITE);
        int movie=16002;
        if (args.length==2 && args[0].equals("--web")) {
            File source=dir.resolve("Changing.mp4").toFile();
            ButtonVideoTest.fixture(source,3);
            movie=MediaImport.addVideo(stack.rsrc,source,movie);
        }
        CorePlayerTest.msg(sim,"go card id "+first.id);
        oldGif.media=newGif.media=new ButtonMedia(animation,"","stretch","auto",0);
        video.media=new ButtonMedia(movie,"","stretch","auto",0,"video",160,90,3000,true,100,false,0,0,0,ChromaKey.NONE);
        sim.turns(3);
        if (args.length==2 && args[0].equals("--web")) {
            stack.saveXML=XMLwrite.withoutAutosave(stack);
            check(stack.saveXML.saveStackNow(),"save Web fixture");
            WebExport.export(stack,new File("build/wasm-core/web-player"),new File(args[1]));
            return;
        }
        stack.changed=first.changed=second.changed=background.changed=false;
        String authored=GifAnimationTest.xml(newDancer);
        CorePlayerTest.msg(sim,"AddColor \"colorRect\",\"cd\",\"0,315,512,331\",\"0,50000,65000\"");
        check(HzAddColor.layer(stack)!=null,"AddColor layer is present before the transition");
        CorePlayerTest.msg(sim,"animation play \"First motion\"");
        Set<Integer> gifColors=Set.of(0xff00ff00,0xff0000ff), movieColors=Set.of(0xffff8800,0xff0088ff);
        Set<Integer> oldGifColors=new HashSet<>(),newGifColors=new HashSet<>(),oldVideo=new HashSet<>(),newVideo=new HashSet<>();
        List<int[]> poses=new ArrayList<>();
        int[] coloredFrames={0};
        long start=sim.now;
        sim.onPresent=p->{
            if (stack.animations.transitionSource()!=first || stack.curCard!=second) return;
            int a=centerY(p.image,FROM_COLOR), b=centerY(p.image,TO_COLOR);
            if (a>=0 && b>=0) {
                poses.add(new int[]{a,b});
                int tint=HzAddColor.layer(stack).get(4,320);
                if (p.image.getRGB(4,320)==tint && p.image.getRGB(500,320)==tint) coloredFrames[0]++;
            }
            int split=p.image.getWidth()-(int)(p.image.getWidth()*Math.min(1,(p.now-start)/1_967_000_000.0));
            for (int y:new int[]{28,45}) {
                colorRow(p.image,y,0,split,oldGifColors,gifColors);
                colorRow(p.image,y,split,p.image.getWidth(),newGifColors,gifColors);
            }
            colorRow(p.image,279,0,split,oldVideo,movieColors);
            colorRow(p.image,279,split,p.image.getWidth(),newVideo,movieColors);
        };
        go(sim,second,"visual effect push left very slowly");
        check(stack.shows.isEmpty(),"runs without a timeline");
        check(poses.size()>10,"both poses appear in the same composite");
        check(coloredFrames[0]>10,"the AddColor layer stays on both moving cards");
        int[] begin=poses.get(0),end=poses.get(poses.size()-1);
        check(end[0]-begin[0]>45 && end[1]-begin[1]>45,"both 2D timelines advance during the push");
        check(!oldGifColors.isEmpty() && !newGifColors.isEmpty(),"both GIFs show animated frames: "+oldGifColors+", "+newGifColors);
        check(oldVideo.size()==2 && newVideo.size()==2,"both MP4 sessions supply changing frames: "+oldVideo+", "+newVideo+", "+sim.movies.size());
        check(sim.movies.size()==2 && sim.maxAudible==1 && !sim.movies.get(0).playing && sim.movies.get(1).playing
            && !sim.movies.get(1).muted,"shared background video audio plays once and hands off");
        check(stack.animations.timeline(second,"Next motion","time",0).matches("19[0-9]{2}|2000"),
            "the automatic incoming animation did not restart after the transition");
        check(!sim.posts.contains("msg: outgoing marker") && sim.posts.contains("msg: incoming marker"),
            "markers are dispatched only for the destination");
        check(sim.posts.indexOf("msg: closed first") < sim.posts.indexOf("msg: opened second"),"classic lifecycle order");
        check(!HZ.lockedScreen && stack.animations.transitionSource()==null,"screen unlocks");

        sim.onPresent=null;
        CorePlayerTest.msg(sim,"AddColor \"remove\"");
        go(sim,first,"visual effect plain very fast\nvisual effect fade fast to black\nvisual effect push right fast");
        check(stack.curCard==first && !HZ.lockedScreen,"an effect queue completes on its destination");
        check(!sim.posts.contains("msg: outgoing marker"),"skipped markers do not fire on a later visit");
        check(authored.equals(GifAnimationTest.xml(newDancer)) && !stack.changed && !first.changed && !second.changed,
            "presentation and holds are never written into stack data");

        int[] last={0};
        sim.onPresent=p->{
            if (stack.animations.transitionSource()==first) last[0]=p.image.getRGB(0,0);
        };
        sim.abortAt=sim.now+205_000_000;
        TTalk.queueMessageBoxLine("visual effect fade very slowly to black\ngo card id "+second.id,first);
        TalkPump.drain(1);
        check(stack.curCard==second && stack.animations.hasInterruptedFrame() && !HZ.lockedScreen,
            "Command-period ends the effect and keeps its last presented frame for a follow-up go");
        int intermediate=last[0];
        check(intermediate!=HzEffects.WHITE && intermediate!=HzEffects.BLACK,"the interrupted frame is a partial fade");
        int[] next={0};
        sim.onPresent=p->{
            if (next[0]==0 && stack.animations.transitionSource()==second) next[0]=p.image.getRGB(0,0);
        };
        TTalk.queueMessageBoxLine("visual effect push left fast\ngo card id "+first.id,second);
        TalkPump.drain(1);
        check(next[0]==intermediate && stack.curCard==first && !stack.animations.hasInterruptedFrame(),
            "the next effect starts from the visible interrupted composite");

        sim.onPresent=p->check(stack.animations.transitionSource()==null,"explicit lock uses the frozen picture");
        CorePlayerTest.msg(sim,"lock screen\ngo card id "+second.id+"\nunlock screen with visual effect dissolve very fast");
        check(!HZ.lockedScreen && stack.curCard==second,"explicit lock and unlock still work");
        System.out.println("LiveCardTransitionTest OK");
    }
}
