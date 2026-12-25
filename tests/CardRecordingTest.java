import java.awt.Color;
import java.awt.image.BufferedImage;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** Checkpoints and recorded output do not depend on the card having an authored animation. */
public class CardRecordingTest {
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    static BufferedImage picture(Color color) {
        var image=new BufferedImage(64,48,BufferedImage.TYPE_INT_RGB);
        var g=image.createGraphics();
        try { g.setColor(color); g.fillRect(0,0,64,48); }
        finally { g.dispose(); }
        return image;
    }

    static byte[] ffprobe(Path file) throws Exception {
        Process probe=new ProcessBuilder(ButtonVideoTools.tool("ffprobe"),"-v","error","-show_entries",
            "stream=codec_name,nb_frames","-of","csv=p=0",file.toString()).redirectErrorStream(true).start();
        byte[] out;
        try (var in=probe.getInputStream()) { out=in.readAllBytes(); }
        check(probe.waitFor()==0,new String(out,StandardCharsets.UTF_8));
        return out;
    }

    private static void checkRecordingFrameTiming(Path root) throws Exception {
        Path movie=root.resolve("Frame timing.mp4");
        try (var builder=new CardRecording.Builder("timing test",64,48)) {
            builder.frame(0,picture(Color.RED));
            builder.frame(12_000,picture(Color.GREEN));
            builder.frame(118_000,picture(Color.BLUE));
            builder.frame(128_000,picture(Color.RED));
            builder.frame(178_000,picture(Color.YELLOW));
            try (var recording=builder.finish(200_000,null)) {
                var options=new MovieExport.Options(64,48,30,7,177,Color.WHITE.getRGB(),false);
                MovieExport.writeRecording(recording,options,movie,false,new MovieExport.Job(),p->{});
                // The same part of the take as a GIF: the frames merge to red, green, blue, red at their 1/100 s.
                Path gif=root.resolve("Frame timing.gif");
                MovieExport.writeRecordingGif(recording,new MovieExport.GifOptions(64,48,30,7,177,Color.WHITE.getRGB(),1,false),
                    gif,false,new MovieExport.Job(),p->{});
                var read=GifExportTest.read(Files.readAllBytes(gif));
                int[] colors={Color.RED.getRGB(),Color.GREEN.getRGB(),Color.BLUE.getRGB(),Color.RED.getRGB()}, delays={3,7,3,4};
                check(read.frames().size()==4 && read.loops()==null,"GIF of the range: "+read.frames().size()+" frames");
                for (int i=0;i<4;i++)
                    check(read.frames().get(i).argb()[22*64+30]==colors[i] && read.frames().get(i).delay()==delays[i],
                        "GIF range frame "+i+": delay "+read.frames().get(i).delay());
            }
        }

        var decode=new ProcessBuilder(ButtonVideoTools.tool("ffmpeg"),"-v","error","-i",movie.toString(),
            "-vf","crop=2:2:30:22","-f","rawvideo","-pix_fmt","rgb24","pipe:1").redirectError(ProcessBuilder.Redirect.INHERIT).start();
        byte[] pixels;
        try (var in=decode.getInputStream()) { pixels=in.readAllBytes(); }
        check(decode.waitFor()==0,"could not decode the exported frames");
        int[] expected={0,1,1,2,0,0};
        int bytesPerFrame=2*2*3;
        check(pixels.length==expected.length*bytesPerFrame,"all six export frames should decode");
        for (int i=0;i<expected.length;i++) {
            int offset=i*bytesPerFrame;
            int want=expected[i];
            // Keep the cut-in state, round the blue and following red cues to their nearest frames,
            // and exclude the yellow cue beyond the end of the cut.
            check(Byte.toUnsignedInt(pixels[offset+want])>200
                && Byte.toUnsignedInt(pixels[offset+(want+1)%3])<50
                && Byte.toUnsignedInt(pixels[offset+(want+2)%3])<50,"incorrect color on exported frame "+i);
        }
    }

    private static void checkMovieSound(OStack stack) throws Exception {
        var format=new javax.sound.sampled.AudioFormat(22_050,16,1,true,false);
        byte[] pcm=new byte[22_050*2];
        for (int i=0;i<pcm.length;i+=2) {
            int value=i<pcm.length/2?2000:4000;
            pcm[i]=(byte)value;
            pcm[i+1]=(byte)(value>>8);
        }
        ReplayMediaAudio.Sound source=()->new javax.sound.sampled.AudioInputStream(
            new java.io.ByteArrayInputStream(pcm),format,22_050);
        double[] liveGain={0.5,1};
        var movie=new ReplayMediaAudio.Track(stack,source,()->600_000,1_000_000,gain->liveGain[0]=gain);
        var other=new ReplayMediaAudio.Track(new OStack(null),source,()->0,1_000_000,gain->liveGain[1]=gain);
        movie.start(false,0.5);
        other.start(false,1);
        try (var builder=new CardRecording.Builder("movie sound test",64,48)) {
            ReplayMediaAudio.muteLive(stack);
            try { check(liveGain[0]==0 && liveGain[1]==1,"replay mutes only the current stack's live movies"); }
            finally { ReplayMediaAudio.muteLive(null); }
            check(liveGain[0]==0.5,"closing replay restores the live movie's gain");
            builder.frame(0,picture(Color.RED));
            long origin=System.nanoTime();
            ReplayMediaAudio movies=ReplayMediaAudio.begin(stack,origin,builder.directory);
            try {
                // The QuickTime service feeds stereo frames already on the device clock.
                SoundMixer68k.replayCapture.sink().samples(origin+500_000_000L,0,new byte[]{0x03,(byte)0xe8,(byte)0xf8,0x30});
                SoundMixer68k.replayCapture.sink().samples(origin+530_000_000L,1,new byte[]{0x03,(byte)0xe8,(byte)0xf8,0x30});
            } finally { ReplayMediaAudio.stop(movies,1_000_000); }
            try (var recording=builder.finish(1_000_000,movies);
                 var input=recording.audio()) {
                var wave=TimelineAudio.parse(input.readAllBytes());
                check(wave.rate()==44100 && wave.channels()==2 && wave.frames()==44100,"mixed recording has full stereo duration");
                check(wave.sample(100,0)==2000 && wave.sample(100,1)==2000,
                    "recording starts at the audible position of this stack's already playing movie");
                check(wave.sample(11025,0)==2000,"the movie goes on in the mix");
                check(wave.sample(22050,0)==1000 && wave.sample(22050,1)==-2000,
                    "QuickTime service audio joins the same mix and retains stereo");
                check(wave.sample(22051,0)==1000,"adjacent device samples stay together even with timestamp jitter");
                check(wave.sample(30000,0)==0,"the movie's natural end leaves silence");
            }
        } finally {
            movie.stop();
            other.stop();
        }
    }

    private static void checkLinkedPlaySound(OStack stack) {
        SoundMixer68k mixer=SoundMixer68k.get();
        short[] a={100,200},b={300,400};
        var recorded=new SoundMixer68k.Voice(a,a,SoundMixer68k.RATE,1);
        var other=new SoundMixer68k.Voice(b,b,SoundMixer68k.RATE,1);
        recorded.replayOwner=stack;
        other.replayOwner=new OStack(null);
        check(mixer.link(recorded,other),"successor is queued");
        var replay=new SoundMixer68k.ReplayMix();
        replay.begin(new SoundMixer68k.ReplayCapture(stack,(time,frame,pcm)->{}),null);
        int[] live=new int[8];
        var done=new java.util.ArrayList<SoundMixer68k.Voice>();
        try {
            mixer.mixChain(recorded,live,4,done,replay);
            check(replay.heard && replay.samples[0]==100 && replay.samples[2]==200 && replay.samples[4]==0,
                "only this stack's half of the linked chunk is recorded");
            check(live[0]==0 && live[4]==300 && live[6]==400,"the other stack's sound stays in the live mix");
        } finally {
            mixer.stop(recorded);
            mixer.stop(other);
        }
    }

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("replay-test");
        try {
            Path original=root.resolve("Original.hzb");
            NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),original);
            PlayerSim.open(original.toString());
            OStack source=HZ.stack();
            checkMovieSound(source);
            checkLinkedPlaySound(source);
            OCard first=source.curCard;
            OCard second=source.cdCacheList.stream().filter(card->card.id!=first.id).findFirst().orElseThrow();
            int secondId=second.id;
            OField field=new OField(second,second.newPartId());
            field.name="Replay answer";
            AuthoringUndoTest.add(second,field);
            int fieldId=field.id;
            OButton actor=new OButton(second,second.newPartId());
            actor.left=5; actor.width=10; actor.height=15;
            AuthoringUndoTest.add(second,actor);
            int actorId=actor.id;
            var track=TimelineTest.track(actor,Timeline.Property.OPACITY,TimelineTest.key(0,100,0),TimelineTest.key(100,50,0));
            second.timelines=List.of(new Timeline.Clip("Hold",100,0,1,Timeline.Trigger.SCRIPT,null,
                List.of(track),null,List.of()));
            byte[] onDisk=Files.readAllBytes(original.resolve("_stack.xml"));
            Files.writeString(original.resolve("replay-asset.txt"),"Embedded replay asset");
            Path take=root.resolve("Take.hzreplay"), branch=root.resolve("Resumed.hzb");
            var checkpoints=new ReplayCheckpoint();
            var colors=source.rsrc.new addcolorClass(Integer.toString(second.id),false);
            colors.addRectObject(new java.awt.Rectangle(0,0,10,10),0,Color.GREEN,true);
            source.rsrc.addcolorList.add(colors);
            try (var builder=new CardRecording.Builder(CardRecording.sourceOf(source),64,48)) {
                builder.frame(900,picture(Color.RED));
                builder.checkpoint(0,first.id,StackXml.snapshot(source),checkpoints.capture(source));

                source.curCard=second;
                var overlay=new BufferedImage(source.width,source.height,BufferedImage.TYPE_INT_ARGB);
                overlay.setRGB(3,2,0xff913c52);
                source.updateAddColor(overlay);
                source.addColorHeapBytes=50_000;
                colors.objList.get(0).runColor=Color.MAGENTA;
                field.setText("Mid-take typed text");
                actor.setHilite(true);
                source.animations.tweenLoc(actor,second,40,50);
                source.animations.timeline(second,"Hold","seek",100);
                TTalk.globalData.nameList.add("replayvalue");
                TTalk.globalData.valueList.add("original operation data");
                TTalk.globalData.treeset.add("replayvalue");
                byte[] snapshot=StackXml.snapshot(source);
                builder.checkpoint(450_000,second.id,snapshot,checkpoints.capture(source));
                overlay.setRGB(3,2,0x88feef44);
                source.updateAddColor(overlay);
                builder.checkpoint(520_000,second.id,snapshot,checkpoints.capture(source));
                builder.frame(400_000,picture(Color.BLUE));
                field.setText("Later text");
                builder.checkpoint(900_000,second.id,StackXml.snapshot(source),checkpoints.capture(source));
                check(second.changed,"taking a checkpoint must leave the card dirty");
                try (var recording=builder.finish(1_000_000)) {
                    recording.save(take,false);
                }
            }
            try (var recording=CardRecording.open(take,null)) {
                check(recording.frameAt(399_999)==0 && recording.frameAt(400_000)==1,"seek uses the last displayed frame");
                check(recording.frame(0).getRGB(0,0)==Color.RED.getRGB()
                    && recording.frame(1).getRGB(0,0)==Color.BLUE.getRGB(),"persisted pictures");
                int selected=recording.checkpointAt(600_000);
                check(selected==2 && recording.point(selected).card()==secondId,"resume from preceding checkpoint across cards");
                check(recording.point(1).model()==recording.point(2).model(),"identical saved model reused");
                check(recording.canResume(source),"recording matches its original");
                ReplayCheckpoint.copyStack(recording,selected,source,branch);
                Path movie=root.resolve("Replay.mp4");
                MovieExport.writeRecording(recording,new MovieExport.Options(64,48,30,0,1000,Color.WHITE.getRGB(),true),
                    movie,false,new MovieExport.Job(),p->{});
                String contents=new String(ffprobe(movie),StandardCharsets.UTF_8);
                check(contents.contains("h264,30") && !recording.hasAudio(),"MP4 output of a silent take "+contents);
                check(java.util.Arrays.equals(onDisk,Files.readAllBytes(original.resolve("_stack.xml"))),"source stack file untouched");
                PlayerSim.open(branch.toString());
                OStack resumed=HZ.stack();
                resumed.curCard=resumed.cdCacheList.stream().filter(card->card.id==secondId).findFirst().orElseThrow();
                ReplayCheckpoint.restore(resumed,recording.state(selected));
                check(resumed.addColor.getRGB(3,2)==0x88feef44 && resumed.addColor.getRGB(4,2)==0
                    && resumed.addColorHeapBytes==50_000,"resume restores the latest AddColor overlay and its alpha");
                check(resumed.rsrc.addcolorList.stream().anyMatch(owner->!owner.isBg && owner.id==secondId
                    && owner.objList.stream().anyMatch(object->Color.MAGENTA.equals(object.runColor))),
                    "an AddColor changeObjectColor override is still in effect for the next colorCard");
                OField restored=resumed.curCard.fldList.stream().filter(part->part.id==fieldId).findFirst().orElseThrow();
                OButton restoredActor=resumed.curCard.btnList.stream().filter(part->part.id==actorId).findFirst().orElseThrow();
                check(restored.getText().equals("Mid-take typed text"),"intermediate field text restored");
                check(restoredActor.getHilite(),"button state restored");
                var pose=resumed.animations.pose(restoredActor,resumed.curCard);
                check(pose.dx==30 && pose.alpha==0.5f,"legacy pose and held timeline restored "+pose.dx+"/"+pose.alpha);
                check(TTalk.globalData.valueList.get(TTalk.globalData.indexOfName("replayvalue")).equals("original operation data"),"globals restored");
                restored.setText("New interactive edit");
                check(source.curCard.fldList.stream().anyMatch(part->part.id==fieldId && part.getText().equals("Later text")),
                    "branched edits do not touch the original");
            }
            checkRecordingFrameTiming(root);
            System.out.println("Replay archive, field/hilite/global and animation restoration and H.264/AAC timing passed");
        } finally { CardRecording.deleteTree(root); }
    }
}
