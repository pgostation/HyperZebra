import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.lang.reflect.InvocationTargetException;
import java.nio.channels.SeekableByteChannel;
import java.nio.file.AtomicMoveNotSupportedException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.StandardCopyOption;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.CancellationException;
import java.util.concurrent.ConcurrentHashMap;
import java.util.function.IntConsumer;
import javax.swing.SwingUtilities;

/** Streams deterministic card frames to FFmpeg, and muxes the animation's sound or the card timeline's mix at the same origin. */
final class MovieExport {
    static final int MAX_SIDE=4096, MAX_PIXELS=3840*2160;
    private static final int AUDIO_RATE=48_000;
    /**
     * loudness: the sound brought to -14 LUFS with no true peak over -1 dBTP (Loudness); audioKbps: the AAC bit rate
     * (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.6).
     */
    record Options(int width,int height,int fps,int fromMs,int toMs,int background,boolean sound,boolean loudness,int audioKbps) {
        static final int[] AUDIO_KBPS={128,192,256,320};
        static final int DEFAULT_KBPS=192;
        Options(int width,int height,int fps,int fromMs,int toMs,int background,boolean sound) {
            this(width,height,fps,fromMs,toMs,background,sound,false,DEFAULT_KBPS);
        }
        Options {
            if (java.util.Arrays.stream(AUDIO_KBPS).noneMatch(k->k==audioKbps))
                throw new IllegalArgumentException("The sound's bit rate is 128, 192, 256 or 320 kbps.");
            if (width<2 || height<2 || width>MAX_SIDE || height>MAX_SIDE || (width&1)!=0 || (height&1)!=0
                || (long)width*height>MAX_PIXELS || fps<1 || fps>60)
                throw new IllegalArgumentException("Use even video dimensions up to 4K and a frame rate from 1 to 60.");
            if (fromMs<0 || toMs<=fromMs || toMs>Timeline.MAX_MS)
                throw new IllegalArgumentException("The video end time must be after its start time.");
        }
        int frames() { return (int)(((toMs-(long)fromMs)*fps+999)/1000); }
        long timeUs(int frame) { return fromMs*1000L+frame*1_000_000L/fps; }
    }
    /** An animated GIF: plays 0 = loop forever, 1 = once, n = n times; transparent = pixels of the background colour are clear. */
    record GifOptions(int width,int height,int fps,int fromMs,int toMs,int background,int plays,boolean transparent) {
        static final int MAX_FPS=50;
        GifOptions {
            if (width<1 || height<1 || width>MAX_SIDE || height>MAX_SIDE || (long)width*height>MAX_PIXELS || fps<1 || fps>MAX_FPS)
                throw new IllegalArgumentException("Use GIF dimensions up to 4K and a frame rate from 1 to 50.");
            if (fromMs<0 || toMs<=fromMs || toMs>Timeline.MAX_MS)
                throw new IllegalArgumentException("The video end time must be after its start time.");
            if (plays<0 || plays>65536) throw new IllegalArgumentException("Choose a play count from 1 to 65536.");
        }
        int frames() { return (int)(((toMs-(long)fromMs)*fps+999)/1000); }
        long timeUs(int frame) { return fromMs*1000L+frame*1_000_000L/fps; }
    }

    static int durationMs(Timeline.Clip clip) {
        long end=clip.playbackEnd();
        return end==Long.MAX_VALUE || end<=0 ? 0 : (int)Math.min(Timeline.MAX_MS,(end+999)/1000);
    }
    /** A timeline: one pass, also of one that loops (a stack timeline from its starting card, StackMovie). */
    static int durationMs(Show.Def show) { return show.duration(); }

    static boolean hasAudio(Timeline.Clip clip) { return clip.audio()!=null; }
    static boolean hasAudio(Show.Def show) { return show.hasSound(); }

    static final class Job {
        private final java.util.Set<Process> processes=ConcurrentHashMap.newKeySet();
        private volatile boolean cancelled;
        private boolean published;
        private volatile String loudness;
        boolean cancelled() { return cancelled; }
        /** What the export measured of its sound after bringing it to a loudness (Loudness.Result.report), or null */
        String loudness() { return loudness; }
        void loudness(String report) { loudness=report; }
        synchronized boolean cancel() {
            if (published) return false;
            cancelled=true;
            for (Process process:processes) process.destroyForcibly();
            return true;
        }
        void check() {
            if (cancelled || Thread.currentThread().isInterrupted()) throw new CancellationException();
        }
        Process start(List<String> command,Path errors,boolean output) throws IOException {
            check();
            Process process;
            try {
                ProcessBuilder builder=new ProcessBuilder(command).redirectError(errors.toFile());
                if (!output) builder.redirectOutput(ProcessBuilder.Redirect.DISCARD);
                process=builder.start();
            } catch (IOException e) {
                throw new IOException("FFmpeg is needed to export MP4. Install it or set hz.ffmpeg.",e);
            }
            processes.add(process);
            if (cancelled) {
                release(process);
                check();
            }
            return process;
        }
        /** A process started elsewhere (ScriptedMovie.inProcess): Cancel ends it too */
        void watch(Process process) {
            processes.add(process);
            if (cancelled) { release(process); check(); }
        }
        /** The file was published by a process of this job (it can no longer be cancelled) */
        synchronized void published() { check(); published=true; }
        void release(Process process) {
            if (process==null) return;
            if (process.isAlive()) {
                process.destroyForcibly();
                try { process.waitFor(3,java.util.concurrent.TimeUnit.SECONDS); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); }
            }
            processes.remove(process);
        }
        void completed(Process process,Path errors) throws IOException {
            try {
                int code=process.waitFor();
                check();
                if (code!=0) throw encoderError(errors,null);
            } catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                throw new CancellationException();
            }
        }
        synchronized void publish(Path file,Path destination,boolean replace) throws IOException {
            check();
            if (replace) {
                try { Files.move(file,destination,StandardCopyOption.ATOMIC_MOVE,StandardCopyOption.REPLACE_EXISTING); }
                catch (AtomicMoveNotSupportedException e) {
                    Files.move(file,destination,StandardCopyOption.REPLACE_EXISTING);
                }
            } else Files.move(file,destination);
            published=true;
        }
    }

    static void write(MovieScene scene,Options options,Path destination,boolean replace,Job job,IntConsumer progress)
            throws IOException {
        int limit=scene.show!=null?durationMs(scene.show):durationMs(scene.clip);
        if (limit==0 || options.toMs>limit) throw new IOException("Choose a time range within a finite animation.");
        Path target=destination.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose an MP4 file, not a folder.");
        if (!replace && Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        job.check();
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try (MovieMedia media=new MovieMedia(scene.card,options.fps,temp,job)) {
            media.checkDestination(target);
            encode(options,target,replace,job,progress,temp,
                command->options.sound?audioCommand(scene,options,temp,command):null,
                (elapsed,output)->{
                    var images=media.sample(elapsed);
                    long animation=scene.show!=null?elapsed:animationTime(scene,elapsed);
                    onEdt(()->scene.render(elapsed,animation,elapsed,options.background,images,output,job::cancelled));
                });
        } finally { clean(temp); }
    }

    /** A stack timeline across its card switches and their visual effects, with its BGM and sound effects. */
    static void write(StackMovie movie,Options options,Path destination,boolean replace,Job job,IntConsumer progress)
            throws IOException {
        if (options.toMs>movie.show.duration()) throw new IOException("Choose a time range within a finite animation.");
        Path target=destination.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose an MP4 file, not a folder.");
        if (!replace && Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        job.check();
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try {
            movie.openMedia(options.fps,temp,job,target);
            encode(options,target,replace,job,progress,temp,
                command->options.sound?showAudio(movie.source,movie.show,options,temp,command):null,
                (elapsed,output)->movie.render(elapsed,options.background,output,job));
        } finally {
            movie.closeMedia();
            clean(temp);
        }
    }
    /** A stack timeline as an animated GIF (no sound). */
    static void writeGif(StackMovie movie,GifOptions options,Path destination,boolean replace,Job job,IntConsumer progress)
            throws IOException {
        if (options.toMs>movie.show.duration()) throw new IOException("Choose a time range within a finite animation.");
        Path target=gifTarget(destination,replace);
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try {
            movie.openMedia(options.fps,temp,job,target);
            encodeGif(options,target,replace,job,progress,temp,(elapsed,output)->movie.render(elapsed,options.background,output,job));
        } finally {
            movie.closeMedia();
            clean(temp);
        }
    }

    /** The scene as an animated GIF (no sound). Movie buttons are still sampled through FFmpeg. */
    static void writeGif(MovieScene scene,GifOptions options,Path destination,boolean replace,Job job,IntConsumer progress)
            throws IOException {
        int limit=scene.show!=null?durationMs(scene.show):durationMs(scene.clip);
        if (limit==0 || options.toMs>limit) throw new IOException("Choose a time range within a finite animation.");
        Path target=gifTarget(destination,replace);
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try (MovieMedia media=new MovieMedia(scene.card,options.fps,temp,job)) {
            media.checkDestination(target);
            encodeGif(options,target,replace,job,progress,temp,(elapsed,output)->{
                var images=media.sample(elapsed);
                long animation=scene.show!=null?elapsed:animationTime(scene,elapsed);
                onEdt(()->scene.render(elapsed,animation,elapsed,options.background,images,output,job::cancelled));
            });
        } finally { clean(temp); }
    }

    /** A recording as an animated GIF (no sound). */
    static void writeRecordingGif(CardRecording recording,GifOptions options,Path destination,boolean replace,
            Job job,IntConsumer progress) throws IOException {
        if (options.toMs>(recording.duration+999)/1000)
            throw new IOException("Choose a time range within the recording and dimensions that fit the card.");
        Path target=gifTarget(destination,replace);
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try {
            encodeGif(options,target,replace,job,progress,temp,recordingFrames(recording,options.fromMs,options.toMs,options.fps));
        } finally { clean(temp); }
    }

    private static Path gifTarget(Path destination,boolean replace) throws IOException {
        Path target=destination.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose a GIF file, not a folder.");
        if (!replace && Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        return target;
    }

    private static void encodeGif(GifOptions options,Path target,boolean replace,Job job,IntConsumer progress,Path temp,
            Frames source) throws IOException {
        Path result=temp.resolve("animation.gif");
        BufferedImage output=new BufferedImage(options.width,options.height,BufferedImage.TYPE_INT_RGB);
        int[] rgb=((java.awt.image.DataBufferInt)output.getRaster().getDataBuffer()).getData();
        int[] frame=new int[rgb.length];
        int key=options.background&0xffffff, frames=options.frames(), reported=-1;
        try (OutputStream file=new BufferedOutputStream(Files.newOutputStream(result),64*1024)) {
            GifWriter gif=new GifWriter(file,options.width,options.height,options.plays);
            long origin=options.fromMs*1000L;
            for (int i=0;i<frames;i++) {
                job.check();
                long us=options.timeUs(i);
                source.draw(us,output);
                job.check();
                for (int p=0;p<rgb.length;p++) {
                    int color=rgb[p]&0xffffff;
                    frame[p]=options.transparent && color==key?0:0xff000000|color;
                }
                gif.frame(frame,us-origin);
                int percent=(int)((i+1L)*99/frames);
                if (percent!=reported) { progress.accept(percent); reported=percent; }
            }
            gif.finish(options.toMs*1000L-origin);
        }
        job.publish(result,target,replace);
        progress.accept(100);
    }

    interface Frames {
        void draw(long elapsedUs,BufferedImage output) throws IOException;
    }

    interface AudioInput {
        String add(List<String> command) throws IOException;
    }

    private static void clean(Path temp) throws IOException {
        try (var files=Files.newDirectoryStream(temp)) {
            for (Path file:files) Files.deleteIfExists(file);
        } finally { Files.deleteIfExists(temp); }
    }

    static void writeRecording(CardRecording recording,Options options,Path destination,boolean replace,
            Job job,IntConsumer progress) throws IOException {
        if (options.toMs>(recording.duration+999)/1000 || options.width<recording.width || options.height<recording.height)
            throw new IOException("Choose a time range within the recording and dimensions that fit the card.");
        Path target=destination.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose an MP4 file, not a folder.");
        if (!replace && Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try {
            encode(options,target,replace,job,progress,temp,command->{
                if (!options.sound || !recording.hasAudio()) return null;
                Path audio=temp.resolve("audio.wav");
                try (var in=recording.audio(); var out=Files.newOutputStream(audio)) {
                    byte[] buffer=new byte[65536];
                    for (int read;(read=in.read(buffer))>=0;) {
                        job.check();
                        out.write(buffer,0,read);
                    }
                }
                command.addAll(List.of("-ss",seconds(options.fromMs*1000L),"-i",audio.toString()));
                long frames=Math.round(options.frames()*(double)AUDIO_RATE/options.fps);
                return "aresample="+AUDIO_RATE+",apad=whole_len="+frames+",atrim=end_sample="+frames;
            },recordingFrames(recording,options.fromMs,options.toMs,options.fps));
        } finally { clean(temp); }
    }

    /** A recording's frames at output frame times: changes on the nearest output frame, the exact cut-in kept, and the
     *  final sample inside the selected range. */
    private static Frames recordingFrames(CardRecording recording,int fromMs,int toMs,int fps) {
        return new Frames() {
            private int last=-1;
            @Override public void draw(long us,BufferedImage output) throws IOException {
                long sampleUs=us;
                if (us>fromMs*1000L) sampleUs=Math.min(us+500_000L/fps,toMs*1000L-1);
                int index=recording.frameAt(sampleUs);
                if (last==index) return;
                var graphics=output.createGraphics();
                try {
                    graphics.setColor(java.awt.Color.WHITE);
                    graphics.fillRect(0,0,output.getWidth(),output.getHeight());
                    graphics.drawImage(recording.frame(index),0,0,recording.width,recording.height,null);
                } finally { graphics.dispose(); }
                last=index;
            }
        };
    }

    private static void encode(Options options,Path target,boolean replace,Job job,IntConsumer progress,Path temp,
            AudioInput audioInputOf,Frames source) throws IOException {
        Path result=temp.resolve("video.mp4"), errors=temp.resolve("encoder.log");
        job.check();
        List<String> command=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error",
            "-nostdin","-y","-f","rawvideo","-pix_fmt","bgr24","-s",options.width+"x"+options.height,
            "-framerate",Integer.toString(options.fps),"-i","pipe:0"));
        List<String> audioInput=new ArrayList<>();
        String audio=audioInputOf.add(audioInput);
        if (audio!=null && options.loudness) {
            // the sound as it goes into the movie (its range, padded), brought to the loudness, then encoded as it is
            Path mastered=temp.resolve("mastered.wav");
            List<String> render=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error","-nostdin","-y"));
            render.addAll(audioInput);
            render.addAll(List.of("-map","0:a:0","-af",audio,"-ar",Integer.toString(AUDIO_RATE),"-c:a","pcm_f32le",mastered.toString()));
            Process renderer=job.start(render,errors,false);
            try { job.completed(renderer,errors); } finally { job.release(renderer); }
            job.loudness(Loudness.master(mastered,Loudness.TARGET_LUFS,Loudness.CEILING_DBTP).report());
            audioInput=List.of("-i",mastered.toString());
            audio="anull";
        }
        command.addAll(audioInput);
        command.addAll(List.of("-map","0:v:0","-c:v","libx264","-preset","veryfast","-crf","18",
            "-threads:v","2","-pix_fmt","yuv420p"));
        if (audio!=null) command.addAll(List.of("-map","1:a:0","-af",audio,"-c:a","aac","-b:a",options.audioKbps+"k"));
        command.addAll(List.of("-movflags","+faststart",result.toString()));
        Process encoder=job.start(command,errors,false);
        try {
            stream(source,options,encoder.getOutputStream(),job,progress,errors);
            job.completed(encoder,errors);
            job.publish(result,target,replace);
        } finally { job.release(encoder); }
        progress.accept(100);
    }

    private static void stream(Frames source,Options options,OutputStream stdin,Job job,
            IntConsumer progress,Path errors) throws IOException {
        BufferedImage output=new BufferedImage(options.width,options.height,BufferedImage.TYPE_3BYTE_BGR);
        byte[] bytes=((DataBufferByte)output.getRaster().getDataBuffer()).getData();
        int frames=options.frames(), reported=-1;
        boolean writing=false;
        try (OutputStream pipe=new BufferedOutputStream(stdin,64*1024)) {
            for (int i=0;i<frames;i++) {
                job.check();
                source.draw(options.timeUs(i),output);
                job.check();
                writing=true;
                pipe.write(bytes);
                writing=false;
                int percent=(int)((i+1L)*99/frames);
                if (percent!=reported) { progress.accept(percent); reported=percent; }
            }
            writing=true;
        } catch (IOException e) {
            job.check();
            if (writing) throw encoderError(errors,e);
            throw e;
        }
    }

    private static long animationTime(MovieScene scene,long elapsed) {
        Timeline.Clip clip=scene.clip;
        Timeline.Audio audio=clip.audio();
        if (audio==null || elapsed<clip.audioStart()) return elapsed;
        return Math.min(clip.playbackEnd(),Math.max(clip.audioStart(),elapsed+audio.compensation()*1000L));
    }

    private static String audioCommand(MovieScene scene,Options options,Path temp,List<String> command) throws IOException {
        if (scene.show!=null) return showAudio(scene.source,scene.show,options,temp,command);
        Timeline.Clip clip=scene.clip;
        Timeline.Audio audio=clip.audio();
        if (audio==null) return null;
        TimelineAudio.Wave wave=TimelineAudio.read(scene.card.stack,audio.resource());
        return audioInput(wave,clip.audioStart()/1000,audio.duration()*1000L,options,temp,command);
    }
    /** A timeline's BGM and sound effects, mixed as they play (ShowMix), from the timeline's start. */
    static String showAudio(OStack source,Show.Def show,Options options,Path temp,List<String> command) throws IOException {
        TimelineAudio.Wave wave=ShowMix.mix(source,show);
        if (wave==null) return null;
        return audioInput(wave,0,wave.durationUs(),options,temp,command);
    }
    private static String audioInput(TimelineAudio.Wave wave,long start,long soundUs,Options options,Path temp,
            List<String> command) throws IOException {
        long skip=Math.max(0,options.fromMs-start), delay=Math.max(0,start-options.fromMs);
        long length=Math.round(options.frames()*(double)AUDIO_RATE/options.fps);
        long available=Math.max(0,Math.min(wave.durationUs(),soundUs)-skip*1000L);
        String filter="aresample="+AUDIO_RATE+",asetpts=PTS-STARTPTS";
        if (available==0 || delay*48>=length) {
            command.addAll(List.of("-f","lavfi","-i","anullsrc=r="+AUDIO_RATE+":cl="+(wave.channels()==1?"mono":"stereo")));
        } else {
            Path input=temp.resolve("audio.wav");
            Files.write(input,wave.bytes());
            command.addAll(List.of("-ss",seconds(skip*1000L),"-i",input.toString()));
            filter+=",atrim=end_sample="+Math.round(available*(double)AUDIO_RATE/1_000_000)
                +",adelay="+delay*48+"S:all=1";
        }
        return filter+",apad=whole_len="+length+",atrim=end_sample="+length;
    }

    static String seconds(long us) { return String.format(Locale.ROOT,"%.6f",us/1_000_000.0); }

    static IOException encoderError(Path errors,IOException cause) {
        String detail="";
        try (SeekableByteChannel channel=Files.newByteChannel(errors)) {
            java.nio.ByteBuffer bytes=java.nio.ByteBuffer.allocate(3072);
            channel.position(Math.max(0,channel.size()-bytes.capacity()));
            while (bytes.hasRemaining() && channel.read(bytes)>0) {}
            detail=new String(bytes.array(),0,bytes.position(),java.nio.charset.StandardCharsets.UTF_8).strip();
        } catch (IOException ignored) {}
        return new IOException("FFmpeg could not finish the video."+(detail.isEmpty()?"":"\n"+detail),cause);
    }

    static void onEdt(Runnable task) throws IOException {
        if (SwingUtilities.isEventDispatchThread()) { task.run(); return; }
        try { SwingUtilities.invokeAndWait(task); }
        catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new CancellationException(); }
        catch (InvocationTargetException e) { throw new IOException("Cannot render the card for video.",e.getCause()); }
    }
}
