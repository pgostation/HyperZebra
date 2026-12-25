import java.awt.Component;
import java.awt.Container;
import java.awt.Cursor;
import java.awt.Point;
import java.awt.Robot;
import java.awt.Window;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.Callable;
import java.util.concurrent.FutureTask;
import javax.swing.*;

/** The recorder samples the card window and hands control back to a real, independently editable stack. */
public class CardRecordingSwingTest {
    static <T> T edt(Callable<T> task) throws Exception {
        var call=new FutureTask<>(task);
        SwingUtilities.invokeAndWait(call);
        return call.get();
    }

    static <T> T await(String name,Callable<T> task) throws Exception {
        long end=System.nanoTime()+15_000_000_000L;
        do {
            T value=edt(task);
            if (value!=null) return value;
            Thread.sleep(20);
        } while (System.nanoTime()<end);
        throw new AssertionError("Timed out waiting for "+name);
    }

    private static <T extends Window> T window(Class<T> type) {
        for (Window window:Window.getWindows()) if (window.isShowing() && type.isInstance(window)) return type.cast(window);
        return null;
    }

    private static Component namedWindowChild(String name) {
        for (Window window:Window.getWindows()) if (window.isShowing()) {
            Component found=GifAnimationSwingTest.find(window,name);
            if (found!=null) return found;
        }
        return null;
    }

    private static JFileChooser chooser(Container root) {
        if (root instanceof JFileChooser choice) return choice;
        for (Component child:root.getComponents()) if (child instanceof Container c) {
            JFileChooser result=chooser(c);
            if (result!=null) return result;
        }
        return null;
    }

    private static void check(boolean condition,String reason) {
        if (!condition) throw new AssertionError(reason);
    }

    private static JMenu checkGroup(JMenu file,String title,String... commands) {
        International intl=HZ.intl();
        for (Component part:file.getMenuComponents()) {
            if (!(part instanceof JMenu group) || !group.getText().equals(intl.getText(title))) continue;
            check(group.getItemCount()==commands.length,"number of items in "+title);
            for (int i=0;i<commands.length;i++) {
                String label=intl.getText(commands[i]);
                check(group.getItem(i).getText().equals(label),label+" is in "+title);
                for (Component direct:file.getMenuComponents())
                    check(!(direct instanceof JMenuItem item) || !item.getText().equals(label),
                        label+" appears only in the submenu");
            }
            return group;
        }
        throw new AssertionError("Missing submenu "+title);
    }

    private static Point moveMouse(Robot robot,OStack source) throws Exception {
        return await("mouse on the card",()->{
            var canvas=PCARD.pc.mainPane;
            Point topLeft=canvas.getLocationOnScreen();
            Point desired=new Point(topLeft.x+17,topLeft.y+18);
            if (!java.awt.MouseInfo.getPointerInfo().getLocation().equals(desired)) {
                robot.mouseMove(desired.x,desired.y);
                return null;
            }
            return new Point(17*source.width/canvas.getWidth(),18*source.height/canvas.getHeight());
        });
    }

    private static int cursorInk(java.awt.image.BufferedImage frame,Point origin) {
        int count=0;
        for (int y=Math.max(0,origin.y-5);y<Math.min(frame.getHeight(),origin.y+23);y++)
            for (int x=Math.max(0,origin.x-5);x<Math.min(frame.getWidth(),origin.x+18);x++)
                if (frame.getRGB(x,y)==0xff000000) count++;
        return count;
    }

    private static long cursorFrame(OCard card,String cursor,int type,long start) throws Exception {
        TTalk.queueMessageBoxLine("set the cursor to "+cursor+"\nwait 30 ticks",card);
        await(cursor+" on the card window",()->!TTalk.idle && PCARD.pc.getCursor().getType()==type?card:null);
        Thread.sleep(170);
        long time=(System.nanoTime()-start)/1000;
        await("cursor handler completed",()->TTalk.idle?card:null);
        return time;
    }

    /** A frame recorded from 150 ms before {@code us} to 300 ms after it matches. */
    private static boolean shownNear(CardRecording take,long us,java.util.function.Predicate<BufferedImage> test) throws Exception {
        for (int i=take.frameAt(us-150_000);i<=take.frameAt(us+300_000);i++) if (test.test(take.frame(i))) return true;
        return false;
    }

    private static int[] cursorPatch(BufferedImage frame, Point point) {
        return frame.getRGB(point.x-8,point.y-8,26,29,null,0,26);
    }

    private static void recordOpening(OStack source,Path file,int firstId,int secondId) throws Exception {
        int audio=MediaImport.addTimelineAudio(source.rsrc,"Opening tone",TimelineAudio.parse(TimelineSoundPathTest.wav(4)));
        OCard first=source.GetCardbyId(firstId);
        int buttonId=first.btnList.get(0).id;
        edt(()->{
            source.setScript("on openStack\n hide card button id "+buttonId+"\n animation play \"Opening\" of this stack\n wait 24 ticks\n"+
                " visual effect wipe left slowly\n go card id "+secondId+"\nend openStack");
            source.shows=java.util.List.of(new Show.Def("Opening",true,Show.Start.MANUAL,null,false,-1,
                new Show.Sound(Show.WAV,audio,0,4000),java.util.List.of(),java.util.List.of(),java.util.List.of(),java.util.List.of()));
            source.changed=true;
            return null;
        });
        ReplayRecorder.showControls();
        JButton open=(JButton)await("Open and Record Stack",()->namedWindowChild("replayOpenAndRecord"));
        JButton record=(JButton)await("Record button",()->namedWindowChild("replayRecordStop"));
        JCheckBox cursor=(JCheckBox)await("Cursor switch",()->namedWindowChild("replayRecordCursor"));
        edt(()->{
            if (cursor.isSelected()) cursor.doClick();
            SwingUtilities.invokeLater(open::doClick);
            return null;
        });
        JFileChooser canceled=await("recording stack chooser",CardRecordingSwingTest::showingChooser);
        edt(()->{ canceled.cancelSelection(); return null; });
        check(HZ.stack()==source && record.getText().equals(ReplayWindow.t("Record")),
            "cancelling leaves the stack and recorder alone");
        edt(()->{ SwingUtilities.invokeLater(open::doClick); return null; });
        JFileChooser chooser=await("recording stack chooser",CardRecordingSwingTest::showingChooser);
        edt(()->{ chooser.setSelectedFile(file.toFile()); chooser.approveSelection(); return null; });
        await("recording is active during openStack",()->HZ.stack()!=source && !TTalk.idle &&
            record.getText().equals(ReplayWindow.t("Stop Recording"))?HZ.stack():null);
        await("openStack has navigated to the second card",()->HZ.stack().curCard!=null &&
            HZ.stack().curCard.id==secondId && TTalk.idle && !HZ.lockedScreen?HZ.stack():null);
        Thread.sleep(180);
        edt(()->{ record.doClick(); return null; });
        ReplayWindow playback=await("opening replay",()->window(ReplayWindow.class));
        var field=ReplayWindow.class.getDeclaredField("recording");
        field.setAccessible(true);
        CardRecording take=(CardRecording)field.get(playback);
        check(take.frame(0).getRGB(275,162)==java.awt.Color.RED.getRGB(),"first frame precedes the first line of openStack");
        int last=take.frameAt(take.duration);
        check(take.frame(last).getRGB(275,162)==java.awt.Color.BLUE.getRGB(),"opening transition reached second card");
        boolean sawHandler=false;
        for (int i=1;i<last;i++) if (take.frame(i).getRGB(275,162)==java.awt.Color.WHITE.getRGB()) { sawHandler=true; break; }
        check(sawHandler,"the hidden button during openStack was visible in the replay as white");
        if (!HZ.stack().animations.show(HZ.stack().curCard,"Opening",true,"status",0,false).equals("unavailable")) {
            check(take.hasAudio(),"sound started by openStack was recorded");
            try (var input=take.audio()) {
                var wave=TimelineAudio.parse(input.readAllBytes());
                int peak=0;
                for (int i=0;i<wave.frames();i++) peak=Math.max(peak,Math.abs(wave.sample(i,0)));
                check(peak>1000,"the recording contains the opening tone");
            }
        }
        System.out.println("Reopening captures the initial card, openStack's display changes and its card transition");
    }

    private static JFileChooser showingChooser() {
        for (Window window:Window.getWindows()) if (window.isShowing() && window instanceof JDialog dialog) {
            JFileChooser found=chooser(dialog);
            if (found!=null) return found;
        }
        return null;
    }

    private static void script(String line) throws Exception {
        var task=new FutureTask<>(()->TTalk.doScriptforMenuResult(line));
        TTalk.runOnScriptThread(task,true);
        task.get(10,java.util.concurrent.TimeUnit.SECONDS);
    }

    private static long held(long start) throws InterruptedException {
        Thread.sleep(240);
        return (System.nanoTime()-start)/1000;
    }

    private static void toneResource(OStack stack,int id,String name,int hz) throws Exception {
        byte[] bytes=TimelineSoundPathTest.wav(5);
        var pcm=java.nio.ByteBuffer.wrap(bytes).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        for (int i=0;i<(bytes.length-44)/2;i++)
            pcm.putShort(44+i*2,(short)(4200*Math.sin(2*Math.PI*hz*i/16000)));
        String path="SND_"+id+".wav";
        Files.write(stack.file.toPath().resolveSibling(path),bytes);
        stack.rsrc.addResource(id,"SND",name,path);
    }

    private static double tone(TimelineAudio.Wave wave,long us,int hz) {
        int start=(int)(us*wave.rate()/1_000_000), n=wave.rate()/12;
        check(start+n<=wave.frames(),"tone test segment fits the sound");
        double real=0,imaginary=0;
        for (int i=0;i<n;i++) {
            double angle=2*Math.PI*hz*i/wave.rate();
            real+=wave.sample(start+i,0)*Math.cos(angle);
            imaginary+=wave.sample(start+i,0)*Math.sin(angle);
        }
        return 2*Math.hypot(real,imaginary)/n;
    }

    private static Point sampleOf(GPictWindow picture) {
        var canvas=PCARD.pc.mainPane;
        Point c=canvas.getLocationOnScreen(),p=picture.getLocationOnScreen();
        OStack stack=HZ.stack();
        return new Point((int)((p.x-c.x+30)*stack.width/(double)canvas.getWidth()),
            (int)((p.y-c.y+30)*stack.height/(double)canvas.getHeight()));
    }

    private static GPictWindow picture(String name) {
        for (Window w:Window.getWindows())
            if (w instanceof GPictWindow p && p.isDisplayable() && p.name.equals(name)) return p;
        return null;
    }

    private static void recordStackMedia(OStack stack,Path folder) throws Exception {
        int cyan=0x00d0e6,magenta=0xc61dd8;
        for (int i=0;i<2;i++) {
            String name=i==0?"Replay Cyan":"Replay Magenta", path="ReplayPict"+i+".pict";
            Files.write(stack.file.toPath().resolveSibling(path),CorePlayerTest.pict(90,65,i==0?cyan:magenta));
            stack.rsrc.addResource(18200+i,"PICT",name,path);
        }
        toneResource(stack,18202,"Replay Low",440);
        toneResource(stack,18203,"Replay High",880);
        edt(()->{
            var pc=PCARD.pc;
            var screen=pc.getGraphicsConfiguration().getBounds();
            pc.setLocation(screen.x+45,screen.y+85);
            return null;
        });
        script("picture \"Replay Cyan\",resource,rect,false\npicture \"Replay Magenta\",resource,rect,false");
        // An undecorated, initially invisible window creates its peer on first show.
        script("show window \"Replay Cyan\"\nshow window \"Replay Magenta\"");
        GPictWindow a=await("cyan Picture window",()->picture("Replay Cyan"));
        GPictWindow b=await("magenta Picture window",()->picture("Replay Magenta"));
        edt(()->{
            Point c=PCARD.pc.mainPane.getLocationOnScreen();
            a.setLocation(c.x+45,c.y+70);
            b.setLocation(c.x+45,c.y+70);
            return null;
        });
        Point inside=await("both Picture windows overlap",()->{
            Point c=PCARD.pc.mainPane.getLocationOnScreen();
            Point expected=new Point(c.x+45,c.y+70);
            return expected.equals(a.getLocationOnScreen()) && expected.equals(b.getLocationOnScreen())?sampleOf(a):null;
        });
        script("hide window \"Replay Magenta\"\nset the soundChannel to 1\nplay \"Replay Low\"");

        ReplayRecorder.showControls();
        JButton record=(JButton)await("media recording button",()->namedWindowChild("replayRecordStop"));
        JCheckBox cursor=(JCheckBox)await("media cursor switch",()->namedWindowChild("replayRecordCursor"));
        edt(()->{ if (cursor.isSelected()) cursor.doClick(); record.doClick(); return null; });
        long start=System.nanoTime();
        long preexisting=held(start);
        script("show window \"Replay Magenta\"\nset the soundChannel to 2\nplay \"Replay High\"");
        long overlap=held(start);
        script("hide window \"Replay Magenta\"\nplay stop");
        edt(()->{
            var canvas=PCARD.pc.mainPane;
            Point c=canvas.getLocationOnScreen();
            a.setLocation(c.x+canvas.getWidth()+20,c.y+75);
            return null;
        });
        Point outside=await("Picture has moved outside the card",()->{
            Point point=sampleOf(a);
            return point.x>=stack.width?point:null;
        });
        long moved=held(start);
        script("close window \"Replay Cyan\"\nclose window \"Replay Magenta\"\nset the soundChannel to 1\nplay stop");
        long closed=held(start);
        Thread.sleep(150);
        edt(()->{ record.doClick(); return null; });
        ReplayWindow playback=await("media replay",()->window(ReplayWindow.class));
        var member=ReplayWindow.class.getDeclaredField("recording");
        member.setAccessible(true);
        CardRecording take=(CardRecording)member.get(playback);
        check(take.width>stack.width && outside.x>=stack.width && outside.x<take.width,
            "scene includes the external Picture window: width="+take.width+", card="+stack.width+", sample="+outside);
        check(take.frame(0).getRGB(inside.x,inside.y)==(0xff000000|cyan),"Picture already open in the initial frame");
        check(take.frame(take.frameAt(overlap)).getRGB(inside.x,inside.y)==(0xff000000|magenta),"front Picture covers the one behind");
        BufferedImage movedFrame=take.frame(take.frameAt(moved));
        check(movedFrame.getRGB(outside.x,outside.y)==(0xff000000|cyan) &&
            movedFrame.getRGB(inside.x,inside.y)!=(0xff000000|magenta),"a moved Picture and hidden window on the same frame");
        check(take.frame(take.frameAt(closed)).getRGB(outside.x,outside.y)==CardRecording.SCENE_BACKGROUND.getRGB(),
            "closing the Picture leaves the same canvas");
        var previewFrame=ReplayWindow.class.getDeclaredField("frame");
        previewFrame.setAccessible(true);
        edt(()->{
            var slider=(JSlider)GifAnimationSwingTest.find(playback,"replayPosition");
            slider.setValue((int)(moved/1000));
            return null;
        });
        await("moved Picture shown in replay preview",()->{
            var image=(BufferedImage)previewFrame.get(playback);
            return image!=null && image.getRGB(outside.x,outside.y)==(0xff000000|cyan)?image:null;
        });

        // The export range: marked at the shown times, a start past the end lets the end go, Whole Recording clears both.
        var window=(ReplayWindow)playback;
        int duration=(int)((take.duration+999)/1000), at=duration/4, span=duration/4;
        edt(()->{
            var slider=(JSlider)GifAnimationSwingTest.find(playback,"replayPosition");
            slider.setValue(at);
            ((JButton)GifAnimationSwingTest.find(playback,"replayRangeStart")).doClick();
            slider.setValue(at+span);
            ((JButton)GifAnimationSwingTest.find(playback,"replayRangeEnd")).doClick();
            check(window.exportFrom()==at && window.exportTo()==at+span,"range marked: "+window.exportFrom()+"-"+window.exportTo());
            check(((JLabel)GifAnimationSwingTest.find(playback,"replayRange")).getText().contains(String.format(java.util.Locale.ROOT,"%.3f",span/1000.0)),"range length shown");
            slider.setValue(at+span*2);
            ((JButton)GifAnimationSwingTest.find(playback,"replayRangeStart")).doClick();
            check(window.exportFrom()==at+span*2 && window.exportTo()==duration,"start past the end: the end goes back to the take's");
            ((JButton)GifAnimationSwingTest.find(playback,"replayRangeAll")).doClick();
            check(window.exportFrom()==0 && window.exportTo()==duration,"Whole Recording");
            slider.setValue((int)(moved/1000));
            return null;
        });

        Path mp4=folder.resolve("Stack media.mp4");
        MovieExport.writeRecording(take,new MovieExport.Options(take.width+(take.width&1),take.height+(take.height&1),
            30,0,(int)((take.duration+999)/1000),java.awt.Color.WHITE.getRGB(),true),
            mp4,false,new MovieExport.Job(),v->{});
        var imageExport=new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"),"-v","error","-ss",
            String.format(java.util.Locale.ROOT,"%.6f",(moved-100_000)/1_000_000.0),"-i",mp4.toString(),"-frames:v","1",
            "-f","image2pipe","-c:v","png","pipe:1").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        BufferedImage exported=javax.imageio.ImageIO.read(imageExport.getInputStream());
        check(imageExport.waitFor()==0 && exported!=null,"decoded the exported scene");
        java.awt.Color pixel=new java.awt.Color(exported.getRGB(outside.x,outside.y));
        check(pixel.getRed()<12 && pixel.getGreen()>195 && pixel.getBlue()>212,"outside Picture in MP4: "+pixel);

        var device=new javax.sound.sampled.AudioFormat(SoundMixer68k.RATE,16,2,true,true);
        if (javax.sound.sampled.AudioSystem.isLineSupported(new javax.sound.sampled.DataLine.Info(
                javax.sound.sampled.SourceDataLine.class,device))) {
            check(take.hasAudio(),"ordinary play produces a replay audio track");
            Path exportedSound=folder.resolve("Exported sound.wav");
            var audioExport=new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"),"-v","error","-i",mp4.toString(),
                "-map","0:a:0","-c:a","pcm_s16le",exportedSound.toString()).inheritIO().start();
            check(audioExport.waitFor()==0,"decoded the exported sound");
            try (var in=take.audio()) {
                for (var wave:new TimelineAudio.Wave[]{TimelineAudio.parse(in.readAllBytes()),
                        TimelineAudio.parse(Files.readAllBytes(exportedSound))}) {
                    check(tone(wave,preexisting-120_000,440)>3000,"play started before recording is audible");
                    check(tone(wave,overlap-120_000,440)>2900 && tone(wave,overlap-120_000,880)>2900,
                        "two play channels are recorded together");
                    check(tone(wave,moved-120_000,440)>2900 && tone(wave,moved-120_000,880)<300,
                        "play stop takes effect on the selected channel");
                    check(tone(wave,closed-120_000,440)<300,"play stop leaves silence");
                }
            }
            var sound=ReplayWindow.class.getDeclaredField("sound");
            var play=ReplayWindow.class.getDeclaredField("play");
            sound.setAccessible(true);
            play.setAccessible(true);
            StreamingSound streaming=(StreamingSound)sound.get(playback);
            check(streaming!=null,"the replay window loaded the recorded play sounds");
            edt(()->{ ((JButton)play.get(playback)).doClick(); return null; });
            await("replay sound advances on the audio device",()->streaming.isRunning() &&
                streaming.getMicrosecondPosition()>moved+40_000?streaming:null);
        }
        edt(()->{ playback.dispatchEvent(new java.awt.event.WindowEvent(playback,java.awt.event.WindowEvent.WINDOW_CLOSING)); return null; });
        System.out.println("Picture shows, overlap, moves, and closes plus two real play channels survive replay and MP4 export");
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("hz.effects.fastest","false");
        Path folder=Files.createTempDirectory("replay-swing");
        Path original=folder.resolve("Replay Lab.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),original);
        new Thread(()->{
            try { PCARD.main(new String[]{original.toString()}); }
            catch (Exception failure) { throw new IllegalStateException(failure); }
        },"Start HyperZebra").start();
        try {
            OStack source=await("card window",()->PCARD.pc!=null && HZ.stack()!=null && HZ.stack().curCard!=null
                && PCARD.pc.isShowing()?HZ.stack():null);
            NavigationTest.waitIdle();
            OCard first=source.curCard;
            OCard second=source.cdCacheList.stream().filter(c->c.id!=first.id).findFirst().orElseThrow();
            OField field=edt(()->{
                first.partsList.clear(); first.btnList.clear(); first.fldList.clear();
                first.showPict=false;
                first.bg.partsList.clear(); first.bg.btnList.clear(); first.bg.fldList.clear();
                first.bg.showPict=false;
                OField f=new OField(second,second.newPartId());
                f.name="Resume Field";
                f.left=30;f.top=35;f.width=220;f.height=40;
                AuthoringUndoTest.add(second,f);
                for (OCard card:new OCard[]{first,second}) {
                    var button=new OButton(card,card.newPartId());
                    button.style=2;button.showName=false;
                    button.bgColor=card==first?java.awt.Color.RED:java.awt.Color.BLUE;
                    button.left=245;button.top=120;button.width=110;button.height=75;
                    AuthoringUndoTest.add(card,button);
                }
                OCard.reloadCurrentCard();
                second.setScript("on openCard\nput \"opening handler ran\" into cd fld \"Resume Field\"\nend openCard");
                return f;
            });
            TTalk.errorDialogForTest=()->0;
            TTalk.lockErrorDialogs=true;
            edt(()->{
                JMenuBar bar=PCARD.pc.getJMenuBar();
                JMenu file=GMenu.searchMenu(bar,"File");
                check(file!=null,"File menu is visible");
                checkGroup(file,"Export","Export HyperCard Stack…","Export Card Image…","Export MP4…","Export GIF…","Export 3D as USDZ…",
                    "Export for Web…","Export for Apple Devices…","Export for Godot…");
                JMenu recordings=checkGroup(file,"Record & Replay","Record Stack…","Open Recording…");
                JMenuItem recent=GMenu.searchMenuItem(bar,"File","Clear This Menu");
                check(recent!=null && recent.getParent() instanceof JPopupMenu popup
                    && popup.getInvoker() instanceof JMenu group && group.getText().equals(HZ.intl().getText("Open Recent Stack")),
                    "the recent stacks refresh touches only its own submenu");
                JMenuItem svg=GMenu.searchMenuItem(bar,"File","Import SVG…");
                check(svg!=null && svg.getParent()==file.getPopupMenu(),"SVG import stays directly in File");
                first.setScript("on doMenu commandName, menuName\n if menuName is "+TTalk.quoteLiteral(file.getText())+
                    " then pass doMenu\nend doMenu");
                recordings.getItem(0).doClick();
                return null;
            });
            JButton record=(JButton)await("Record button",()->namedWindowChild("replayRecordStop"));
            JCheckBox cursor=(JCheckBox)await("Cursor switch",()->namedWindowChild("replayRecordCursor"));
            int magenta=0xffcc0099;
            BufferedImage pointer=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
            for (int y=5;y<=11;y++) for (int x=2;x<=8;x++) pointer.setRGB(x,y,magenta);
            javax.imageio.ImageIO.write(pointer,"PNG",original.resolve("CURS_19200.png").toFile());
            source.rsrc.addResource(19200,"CURS","Recorded Pointer","CURS_19200.png","5","8");
            Robot robot=new Robot();
            edt(()->{
                if (cursor.isSelected()) cursor.doClick();
                record.doClick();
                return null;
            });
            long base=System.nanoTime();
            moveMouse(robot,source);
            Thread.sleep(200);
            long withoutCursor=(System.nanoTime()-base)/1000;
            edt(()->{ cursor.doClick(); return null; });
            Point cursorAt=moveMouse(robot,source);
            // from here the recorder draws the pointer where the robot put it, even if the real one is moved away
            RecordedCursor.pointerOnCardForTests=new Point(17,18);
            Thread.sleep(400);
            long withCursor=(System.nanoTime()-base)/1000;
            long textCursor=cursorFrame(first,"ibeam",Cursor.TEXT_CURSOR,base);
            long colorCursor=cursorFrame(first,"\"Recorded Pointer\"",Cursor.CUSTOM_CURSOR,base);
            long hiddenCursor=cursorFrame(first,"none",Cursor.CUSTOM_CURSOR,base);

            TTalk.queueMessageBoxLine("visual effect wipe left slowly\ngo card id "+second.id,first);
            await("second card",()->source.curCard==second && !HZ.lockedScreen && TTalk.idle?second:null);
            TTalk.queueMessageBoxLine("AddColor \"colorRect\",\"cd\",\"10,105,55,140\",\"0,50000,65000\"",second);
            await("recorded AddColor overlay",()->source.addColor!=null?source.addColor:null);
            edt(()->{ field.setText("Text at resume point"); return null; });
            Thread.sleep(475);
            long midpoint=(System.nanoTime()-base)/1000;
            Thread.sleep(200);
            edt(()->{ field.setText("Later text"); return null; });
            Thread.sleep(350);
            long beforeClassic=(System.nanoTime()-base)/1000;
            TTalk.queueMessageBoxLine("lock screen\ngo card id "+first.id+
                "\nunlock screen with visual effect wipe right slowly",second);
            await("classic card transition",()->source.curCard==first && !HZ.lockedScreen && TTalk.idle?first:null);
            Thread.sleep(180);
            edt(()->{ record.doClick(); return null; });
            RecordedCursor.pointerOnCardForTests=null;

            ReplayWindow playback=await("replay window",()->window(ReplayWindow.class));
            var member=ReplayWindow.class.getDeclaredField("recording");
            member.setAccessible(true);
            CardRecording take=(CardRecording)member.get(playback);
            int before=take.frameAt(withoutCursor), after=take.frameAt(withCursor);
            int off=cursorInk(take.frame(before),cursorAt);
            int on=0;
            for (int i=before+1;i<=after;i++) on=Math.max(on,cursorInk(take.frame(i),cursorAt));
            check(off==0 && on>20,"mouse overlay changes only after enabling it: "+off+"/"+on);
            int[] absent=cursorPatch(take.frame(before),cursorAt);
            int[] hand=cursorPatch(take.frame(after),cursorAt);
            // each cursor is on the card from about 170 ms before its time until its handler's 30 ticks are over: a frame in
            // that time shows it (the frame at the time itself may still be one taken a moment earlier)
            check(shownNear(take,textCursor,frame->{
                int[] beam=cursorPatch(frame,cursorAt);
                return !java.util.Arrays.equals(beam,hand) && !java.util.Arrays.equals(beam,absent);
            }),"the I-beam changes the recorded shape");
            check(shownNear(take,colorCursor,custom->custom.getRGB(cursorAt.x,cursorAt.y)==magenta && custom.getRGB(cursorAt.x+8,cursorAt.y+8)!=magenta),
                "the custom cursor's artwork is placed at its hotspot");
            check(shownNear(take,hiddenCursor,frame->java.util.Arrays.equals(absent,cursorPatch(frame,cursorAt))),
                "the transparent cursor leaves the recorded card unchanged");
            check(take.frameAt(midpoint)>after+2,"sampled several actual card transition frames "
                +after+" → "+take.frameAt(midpoint));
            check(take.frameAt(take.duration)>take.frameAt(beforeClassic)+2,
                "sampled several classic transition frames while the EDT was busy");
            int selected=take.checkpointAt(midpoint);
            check(selected>=0 && take.point(selected).card()==second.id,"checkpoint follows navigation");
            edt(()->{
                JSlider seek=(JSlider)GifAnimationSwingTest.find(playback,"replayPosition");
                seek.setValue((int)(midpoint/1000));
                check(HZ.stack()==source && field.getText().equals("Later text"),"scrubbing doesn't run operations on the stack");
                JButton resume=(JButton)GifAnimationSwingTest.find(playback,"replayResume");
                check(resume.isEnabled(),"resume enabled at checkpoint");
                SwingUtilities.invokeLater(resume::doClick);
                return null;
            });
            JFileChooser select=await("resumed stack destination",()->{
                JDialog dialog=window(JDialog.class);
                for (Window w:Window.getWindows()) if (w.isShowing() && w instanceof JDialog d && d!=dialog) {
                    JFileChooser found=chooser(d);
                    if (found!=null) return found;
                }
                return dialog==null?null:chooser(dialog);
            });
            Path branch=folder.resolve("Replay Fork.hzb");
            edt(()->{
                select.setSelectedFile(branch.toFile());
                select.approveSelection();
                return null;
            });
            OStack resumed=await("interactive branch",()->HZ.stack()!=source && HZ.stack().curCard!=null
                && !playback.isShowing()?HZ.stack():null);
            check(resumed.curCard.id==second.id,"resumed stack opened at recorded card ID");
            await("resumed AddColor painted in the card window",()->{
                if (HZ.lockedScreen || resumed.addColor==null) return null;
                java.awt.image.BufferedImage image=VisualEffectsTest.desktop(PCARD.pc);
                int x=Host.get().toPhysical(20),y=Host.get().toPhysical(115);
                return image.getRGB(x,y)==0xff00c3fd?image:null;
            });
            OField cloned=resumed.curCard.fldList.stream().filter(f->f.id==field.id).findFirst().orElseThrow();
            check(cloned.getText().equals("Text at resume point"),"mid-take text restored without openCard: "+cloned.getText());
            TTalk.queueMessageBoxLine("put \"Continued with HyperTalk\" into cd fld \"Resume Field\"",resumed.curCard);
            await("actual HyperTalk operation",()->cloned.getText().equals("Continued with HyperTalk")?cloned:null);
            check(Files.isRegularFile(branch),"resumed stack saved as a new bundle");
            System.out.println("Swing recording, cursor toggle, transition, scrub, and live branch passed");
            recordStackMedia(resumed,folder);
            recordOpening(resumed,branch,first.id,second.id);
        } finally {
            edt(()->{ for (Window window:Window.getWindows()) window.dispose(); return null; });
        }
        System.exit(0);
    }
}
