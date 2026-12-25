import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.IntConsumer;

/**
 * MP4 export with the stack's scripts running (ANIMATION-VIDEO-ja.md "スクリプトを動かして書き出す"): the stack is opened in the
 * player's loop (PlayerLoop, the core the browser player runs: HyperTalk, idle, stepFrame, physics, timelines, visual effects)
 * with a clock of its own that moves on only as the player waits (MovieHost). Each frame is drawn when the clock reaches its
 * time, however long the drawing or a handler really takes, so no frame is dropped and the same stack gives the same video.
 * The sound (play, 3D voices, the timelines' sound, the 68K VMs' stream) is mixed on the same clock.
 *
 * It runs in a process of its own (hz movie, which the desktop's export dialog starts: MovieExportDialog), so the stack the
 * user has open and its windows are not touched; the stack is read from its saved files and never written.
 *   hz movie <stack> --out <file> --timeline <name> [--scope stack|card|animation] [--card <id>] [--format mp4|gif|vr360|vr180]
 *            [--size WxH] [--fps n] [--from ms] [--to ms] [--background rrggbb] [--no-sound] [--replace] [--lang ja]
 *            MP4: [--loudness: the sound to -14 LUFS, no true peak over -1 dBTP] [--audio-bitrate 128|192|256|320 (kbps AAC)]
 *            GIF: [--plays n (0 = forever)] [--transparent]   VR: [--eye height] [--baseline mm] [--camera node id]
 *            [--screen-degrees n: how wide the card's 2D is seen ahead, 10–160, default 70]
 * VR (Apple Vision Pro, ImmersiveExport): each frame shows the 3D of the card shown then, all round, from its camera as the
 * timeline and the scripts move it; a card without 3D is shown on a screen ahead; a card switch with a visual effect is a
 * dissolve as long as the effect.
 * Progress lines ("progress n", 0–100) go to the standard output, the stack's script errors and dialogs to the standard error;
 * with --loudness a line "loudness … LUFS, true peak … dBTP (was … LUFS, gain … dB)" before the end.
 */
final class ScriptedMovie {
    private ScriptedMovie() {}
    /** What is filmed: a stack timeline (from a starting card), a card timeline, or a card animation (clip), by name. */
    enum Scope { STACK, CARD, ANIMATION }
    /** width, height and toMs are -1 when not given: the stack's size (fitted to MovieExport's limits) and the timeline's end */
    /** The file made: an MP4, an animated GIF, or VR video (a MOV for Vision Pro, all round or as two eyes) */
    enum Format { MP4, GIF, VR360, VR180 }
    record Request(Path stack,Path out,Scope scope,String name,int card,int width,int height,int fps,int fromMs,int toMs,
                   int background,boolean sound,boolean replace,String lang,Format format,int plays,boolean transparent,
                   int eye,int baselineMm,int camera,int screenDegrees,boolean loudness,int audioKbps) {}

    static final int AUDIO_RATE=48_000;
    /** How far the clock moves at each look at the input (a turn of the loop, and every 256 statements of a running handler):
     *  so that a handler busy without waiting still sees time pass (the ticks, the timelines). */
    static final long NANOS_PER_LOOK=50_000L;
    /** The longest the opening messages, and the go to the card, may take on the clock before filming starts */
    static final long SETTLE_NANOS=20_000_000_000L;

    /** hz movie (HzCli): 0 saved, 1 failed, 2 a mistake in the command line, 3 the stack could not be opened */
    static int main(String[] args) {
        Request request;
        try { request=parse(args); }
        catch (RuntimeException e) {
            System.err.println("hz movie: "+e.getMessage());
            System.err.println("usage: hz movie <stack> --out <file> --timeline <name> [--scope stack|card|animation] [--card <id>]"
                +" [--format mp4|gif|vr360|vr180] [--size WxH] [--fps n] [--from ms] [--to ms] [--background rrggbb] [--no-sound]"
                +" [--replace] [--lang ja] [--plays n] [--transparent] [--eye height] [--baseline mm] [--camera id] [--screen-degrees n]"
                +" [--loudness] [--audio-bitrate 128|192|256|320]");
            return 2;
        }
        try {
            MovieExport.Job job=new MovieExport.Job();
            film(request,job,percent->System.out.println("progress "+percent));
            if (job.loudness()!=null) System.out.println(job.loudness());
            System.out.println("saved "+request.out.toAbsolutePath());
            return 0;
        } catch (IOException | RuntimeException e) {
            String message=e.getMessage()==null?e.toString():e.getMessage();
            System.err.println("error: "+message.replace('\n',' '));
            return e instanceof NoStack?3:1;
        }
    }

    static final class NoStack extends IOException { NoStack(String message) { super(message); } }

    static Request parse(String[] a) {
        Path stack=null,out=null;
        Scope scope=Scope.STACK;
        String name=null,lang="en";
        int card=0,fps=-1,from=0,to=-1,w=-1,h=-1,background=0xFFFFFF,plays=0,eye=1920,baseline=64,camera=0,degrees=ImmersiveExport.DEFAULT_SCREEN_DEGREES;
        int kbps=MovieExport.Options.DEFAULT_KBPS;
        boolean sound=true,replace=false,transparent=false,loudness=false;
        Format format=Format.MP4;
        for (int i=0;i<a.length;i++) {
            String s=a[i];
            if (!s.startsWith("--")) {
                if (stack!=null) throw new IllegalArgumentException("give one stack");
                stack=Path.of(s);
                continue;
            }
            if (s.equals("--no-sound")) { sound=false; continue; }
            if (s.equals("--replace")) { replace=true; continue; }
            if (s.equals("--transparent")) { transparent=true; continue; }
            if (s.equals("--loudness")) { loudness=true; continue; }
            if (i+1>=a.length) throw new IllegalArgumentException(s+" needs a value");
            String v=a[++i];
            switch (s) {
                case "--out" -> out=Path.of(v);
                case "--timeline", "--animation" -> name=v;
                case "--scope" -> scope=Scope.valueOf(v.toUpperCase(Locale.ROOT));
                case "--card" -> card=Integer.parseInt(v);
                case "--fps" -> fps=Integer.parseInt(v);
                case "--from" -> from=Integer.parseInt(v);
                case "--to" -> to=Integer.parseInt(v);
                case "--background" -> background=Integer.parseInt(v.replace("#",""),16)&0xFFFFFF;
                case "--lang" -> lang=v;
                case "--format" -> format=Format.valueOf(v.toUpperCase(Locale.ROOT));
                case "--plays" -> plays=Integer.parseInt(v);
                case "--eye" -> eye=Integer.parseInt(v);
                case "--baseline" -> baseline=Integer.parseInt(v);
                case "--camera" -> camera=Integer.parseInt(v);
                case "--screen-degrees" -> degrees=Integer.parseInt(v);
                case "--audio-bitrate" -> {
                    kbps=Integer.parseInt(v.toLowerCase(Locale.ROOT).replace("k",""));
                    int chosen=kbps;
                    if (java.util.Arrays.stream(MovieExport.Options.AUDIO_KBPS).noneMatch(k->k==chosen))
                        throw new IllegalArgumentException("--audio-bitrate is 128, 192, 256 or 320");
                }
                case "--size" -> {
                    String[] p=v.toLowerCase(Locale.ROOT).split("x");
                    if (p.length!=2) throw new IllegalArgumentException("--size is WIDTHxHEIGHT");
                    w=Integer.parseInt(p[0].trim());
                    h=Integer.parseInt(p[1].trim());
                }
                default -> throw new IllegalArgumentException("unknown option "+s);
            }
        }
        if (stack==null || out==null || name==null || name.isBlank()) throw new IllegalArgumentException("give the stack, --out and --timeline");
        if (fps<0) fps=format==Format.GIF?15:30;
        return new Request(stack,out,scope,name,card,w,h,fps,from,to,background,sound&&format!=Format.GIF,replace,lang,format,plays,
            transparent,eye,baseline,camera,degrees,loudness,kbps);
    }

    // ------------------------------------------------------------------------------------------------ from the desktop

    /** What the export dialog films with the scripts running (its scene): the stack's saved files are read by the process */
    record Run(OStack stack,Scope scope,String name,int card) implements AutoCloseable { @Override public void close() {} }

    /**
     * The desktop's export (MovieExportDialog): hz movie in a process of its own (this Java and class path), its progress
     * passed on, cancelled with the job. The stack must be saved first: the process reads its files.
     */
    static void inProcess(Run run,Object options,Path destination,boolean replace,MovieExport.Job job,IntConsumer progress)
            throws IOException {
        java.io.File file=run.stack().file;
        if (file==null || !file.exists()) throw new IOException("Save the stack first: the video is made from its saved file.");
        Path target=destination.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose a file, not a folder.");
        List<String> command=new ArrayList<>();
        command.add(Path.of(System.getProperty("java.home"),"bin",java.io.File.separatorChar=='\\'?"java.exe":"java").toString());
        command.addAll(List.of("-Djava.awt.headless=true","--enable-native-access=ALL-UNNAMED","--add-exports=java.desktop/com.sun.media.sound=ALL-UNNAMED",
            "-Xss16m","-cp",System.getProperty("java.class.path"),"HzCli","movie",file.getAbsolutePath(),
            "--out",target.toString(),"--timeline",run.name(),"--scope",run.scope().name().toLowerCase(Locale.ROOT),
            "--card",Integer.toString(run.card()),"--lang",International.language()));
        command.addAll(arguments(options));
        if (replace) command.add("--replace");
        Path errors=Files.createTempFile("hyperzebra-movie-",".log");
        try {
            Process process;
            try {
                ProcessBuilder builder=new ProcessBuilder(command).directory(new java.io.File(System.getProperty("user.dir",".")))
                    .redirectError(errors.toFile());
                builder.environment().remove("HYPERZEBRA_RELAUNCHED");
                job.check();
                process=builder.start();
            } catch (IOException e) { throw new IOException("Cannot start the export: "+e.getMessage(),e); }
            try {
                job.watch(process);
                try (var lines=new java.io.BufferedReader(new java.io.InputStreamReader(process.getInputStream(),java.nio.charset.StandardCharsets.UTF_8))) {
                    for (String line;(line=lines.readLine())!=null;) {
                        if (line.startsWith("progress ")) {
                            try { progress.accept(Math.min(99,Integer.parseInt(line.substring(9).trim()))); } catch (NumberFormatException ignored) {}
                        } else if (line.startsWith("loudness")) job.loudness(line);
                    }
                }
                int code;
                try { code=process.waitFor(); }
                catch (InterruptedException e) { Thread.currentThread().interrupt(); throw new java.util.concurrent.CancellationException(); }
                job.check();
                if (code!=0) {
                    String detail="";
                    for (String line:Files.readAllLines(errors)) if (line.startsWith("error: ")) detail=line.substring(7);
                    throw new IOException(detail.isEmpty()?"The video could not be made with the scripts running.":detail);
                }
            } finally { job.release(process); }
            job.published();
            progress.accept(100);
        } finally { Files.deleteIfExists(errors); }
    }

    /** The command line's options for what the dialog chose (MovieExport.Options, GifOptions or ImmersiveExport.Options) */
    static List<String> arguments(Object options) {
        List<String> a=new ArrayList<>();
        if (options instanceof MovieExport.Options o) {
            a.addAll(List.of("--format","mp4","--size",o.width()+"x"+o.height(),"--fps",Integer.toString(o.fps()),
                "--from",Integer.toString(o.fromMs()),"--to",Integer.toString(o.toMs()),"--background",hex(o.background())));
            if (!o.sound()) a.add("--no-sound");
            if (o.loudness()) a.add("--loudness");
            if (o.audioKbps()!=MovieExport.Options.DEFAULT_KBPS) a.addAll(List.of("--audio-bitrate",Integer.toString(o.audioKbps())));
        } else if (options instanceof MovieExport.GifOptions o) {
            a.addAll(List.of("--format","gif","--size",o.width()+"x"+o.height(),"--fps",Integer.toString(o.fps()),
                "--from",Integer.toString(o.fromMs()),"--to",Integer.toString(o.toMs()),"--background",hex(o.background()),
                "--plays",Integer.toString(o.plays())));
            if (o.transparent()) a.add("--transparent");
        } else if (options instanceof ImmersiveExport.Options o) {
            a.addAll(List.of("--format",o.layout().stereo?"vr180":"vr360","--eye",Integer.toString(o.eye()),"--fps",Integer.toString(o.fps()),
                "--from",Integer.toString(o.fromMs()),"--to",Integer.toString(o.toMs()),"--baseline",Integer.toString(o.baselineUm()/1000),
                "--camera",Integer.toString(o.camera()),"--screen-degrees",Integer.toString(o.screenDegrees())));
            if (!o.sound()) a.add("--no-sound");
        } else throw new IllegalArgumentException("Unknown export settings");
        return a;
    }
    private static String hex(int rgb) { return String.format(Locale.ROOT,"%06x",rgb&0xFFFFFF); }

    // ------------------------------------------------------------------------------------------------ the filming

    /** Opens the stack in a player of its own (this process's core: call once), films it and publishes the MP4. */
    static void film(Request r,MovieExport.Job job,IntConsumer progress) throws IOException {
        Path target=r.out.toAbsolutePath().normalize();
        if (Files.isDirectory(target)) throw new IOException("Choose an MP4 file, not a folder.");
        if (!r.replace && Files.exists(target)) throw new java.nio.file.FileAlreadyExistsException(target.toString());
        MovieHost host=new MovieHost();
        PlayerLoop loop;
        try { loop=PlayerLoop.setUp(host,r.lang); }
        catch (Exception e) { throw new IOException("Cannot start the player: "+e.getMessage(),e); }
        host.loop=loop;
        OStack stack=new OStack(null);
        stack.rsrc=new Rsrc(stack);
        HZ.setStack(stack);
        if (!HeadlessStacks.openPlayerStack(stack,r.stack.toString())) throw new NoStack("Cannot open the stack "+r.stack);
        host.settle();
        if (r.card>0) {
            host.type("go to card id "+r.card);
            host.settle();
            if (HZ.stack()==null || HZ.stack().curCard==null || HZ.stack().curCard.id!=r.card) throw new IOException("The stack has no card id "+r.card+".");
        }
        stack=HZ.stack();
        OCard card=stack.curCard;
        int length=switch (r.scope) {
            case STACK -> durationOf(Show.find(stack.shows,r.name));
            case CARD -> durationOf(Show.find(card.shows,r.name));
            case ANIMATION -> card.timelines.stream().filter(c->c.name().equalsIgnoreCase(r.name)).mapToInt(MovieExport::durationMs).findFirst().orElse(0);
        };
        if (length<=0) throw new IOException("No timeline or animation named \""+r.name+"\" with an end"+(r.scope==Scope.STACK?"":" on that card")+".");
        int w=r.width,h=r.height;
        if (w<0 || h<0) {
            double scale=Math.min(1,Math.min((double)MovieExport.MAX_SIDE/Math.max(1,Math.max(stack.width,stack.height)),
                Math.sqrt((double)MovieExport.MAX_PIXELS/Math.max(1,stack.width)/Math.max(1,stack.height))));
            w=Math.max(2,((int)(stack.width*scale))&~1);
            h=Math.max(2,((int)(stack.height*scale))&~1);
        }
        int to=r.toMs<0?length:Math.min(r.toMs,length);
        // the frames' times: from + i/fps (every format)
        MovieExport.Options times=new MovieExport.Options(2,2,r.fps,r.fromMs,to,r.background,r.sound);

        Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-movie-");
        try {
            String quoted=quote(r.name);
            String of=switch (r.scope) { case STACK -> " of this stack"; case CARD -> " of this card"; case ANIMATION -> ""; };
            host.type("animation stop "+quoted+of);
            host.settle();
            try (Sink sink=switch (r.format) {
                    case MP4 -> new Mp4Sink(host,new MovieExport.Options(w,h,r.fps,r.fromMs,to,r.background,r.sound,r.loudness,r.audioKbps),temp,job);
                    case GIF -> new GifSink(host,new MovieExport.GifOptions(w,h,r.fps,r.fromMs,to,r.background,r.plays,r.transparent),temp);
                    case VR360, VR180 -> new VrSink(host,new ImmersiveExport.Options(r.format==Format.VR180?ApmpVideo.Layout.STEREO_180:ApmpVideo.Layout.MONO_360,
                        r.eye,r.fps,r.fromMs,to,r.baselineMm*1000,r.sound,r.camera,r.screenDegrees),temp,job);
                }) {
                long origin=host.now+NANOS_PER_LOOK; // (the play runs at the next turn, after its look at the input)
                host.capture=new Capture(host,times,origin,sink,progress,job);
                host.mix.origin=origin+r.fromMs*1_000_000L;
                host.type("animation play "+quoted+of);
                while (!host.capture.finished()) {
                    job.check();
                    long sleep=loop.step();
                    host.sleep(Math.max(1,sleep));
                }
                if (host.capture.failure!=null) throw host.capture.failure;
                Path audio=null;
                if (r.sound) {
                    audio=temp.resolve("audio.wav");
                    Files.write(audio,host.mix.wav(Math.round(times.frames()*(double)AUDIO_RATE/r.fps)));
                }
                sink.finish(audio,target,r.replace);
            }
            progress.accept(100);
        } finally {
            try (var files=Files.newDirectoryStream(temp)) { for (Path f:files) Files.deleteIfExists(f); }
            Files.deleteIfExists(temp);
        }
    }

    private static int durationOf(Show.Def show) { return show==null?0:MovieExport.durationMs(show); }
    /** A HyperTalk string of any text (its quotes as quote) */
    static String quote(String text) { return "\""+text.replace("\"","\" & quote & \"")+"\""; }

    // ------------------------------------------------------------------------------------------------ frames

    /** The frames due on the clock: each drawn by the player when the clock reaches it, and given to the sink. */
    static final class Capture {
        final MovieHost host;
        final MovieExport.Options times;
        final long origin;
        final Sink sink;
        final IntConsumer progress;
        final MovieExport.Job job;
        final int frames;
        int frame, reported=-1;
        IOException failure;
        Capture(MovieHost host,MovieExport.Options times,long origin,Sink sink,IntConsumer progress,MovieExport.Job job) {
            this.host=host; this.times=times; this.origin=origin; this.sink=sink; this.progress=progress; this.job=job;
            frames=times.frames();
        }
        boolean finished() { return frame>=frames || failure!=null; }
        /** When the next frame is due on the clock */
        long nextAt() { return origin+times.timeUs(frame)*1000L; }
        void shoot() {
            if (finished()) return;
            try {
                job.check();
                host.loop.draw();
                sink.frame(times.timeUs(frame));
                frame++;
                int percent=(int)(frame*98L/frames);
                if (percent!=reported) { progress.accept(percent); reported=percent; }
            } catch (IOException e) { failure=e; }
            if (finished()) TTalk.requestUserAbort(); // (a handler still running stops: the loop comes back to film())
        }
    }

    /** Where the frames go: the card as the player drew it (host.image) at us (from the timeline's start) */
    interface Sink extends AutoCloseable {
        void frame(long us) throws IOException;
        /** The end: the sound heard (a WAV, null: none) put in, the file published at target */
        void finish(Path audio,Path target,boolean replace) throws IOException;
        @Override void close();
    }

    /** The card letterboxed on the background, at the output's size */
    static void letterbox(BufferedImage card,BufferedImage output,int background) {
        Graphics2D g=output.createGraphics();
        try {
            g.setColor(new Color(background));
            g.fillRect(0,0,output.getWidth(),output.getHeight());
            if (card!=null) {
                double scale=Math.min((double)output.getWidth()/card.getWidth(),(double)output.getHeight()/card.getHeight());
                int w=Math.max(1,(int)Math.round(card.getWidth()*scale)),h=Math.max(1,(int)Math.round(card.getHeight()*scale));
                g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
                g.drawImage(card,(output.getWidth()-w)/2,(output.getHeight()-h)/2,w,h,null);
            }
        } finally { g.dispose(); }
    }

    /** H.264 MP4: the frames to FFmpeg as raw BGR (video only), then the sound muxed in */
    static final class Mp4Sink implements Sink {
        private final MovieHost host;
        private final MovieExport.Options options;
        private final MovieExport.Job job;
        private final Path temp,video,errors;
        private final VideoPipe pipe;
        private final BufferedImage output;
        Mp4Sink(MovieHost host,MovieExport.Options options,Path temp,MovieExport.Job job) throws IOException {
            this.host=host; this.options=options; this.job=job; this.temp=temp;
            video=temp.resolve("video.mp4"); errors=temp.resolve("encoder.log");
            output=new BufferedImage(options.width(),options.height(),BufferedImage.TYPE_3BYTE_BGR);
            pipe=new VideoPipe(options,video,errors,job);
        }
        @Override public void frame(long us) throws IOException { letterbox(host.image,output,options.background()); pipe.write(output); }
        @Override public void finish(Path audio,Path target,boolean replace) throws IOException {
            pipe.finish();
            Path result=video;
            if (audio!=null) {
                // (the sound mixed on the movie's clock is the movie's whole sound: brought to the loudness as it is)
                if (options.loudness()) job.loudness(Loudness.master(audio,Loudness.TARGET_LUFS,Loudness.CEILING_DBTP).report());
                result=temp.resolve("movie.mp4");
                Process mux=job.start(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error","-nostdin","-y",
                    "-i",video.toString(),"-i",audio.toString(),"-map","0:v:0","-map","1:a:0","-c:v","copy","-c:a","aac","-b:a",options.audioKbps()+"k",
                    "-movflags","+faststart",result.toString()),errors,false);
                try { job.completed(mux,errors); } finally { job.release(mux); }
            }
            job.publish(result,target,replace);
        }
        @Override public void close() { pipe.close(); }
    }

    /** Frames to FFmpeg as raw BGR (a video-only MP4; the sound is muxed after, when the whole run has been heard) */
    static final class VideoPipe implements AutoCloseable {
        private final Process encoder;
        private final OutputStream pipe;
        private final MovieExport.Job job;
        private final Path errors;
        private boolean finished;
        VideoPipe(MovieExport.Options options,Path video,Path errors,MovieExport.Job job) throws IOException {
            this.job=job; this.errors=errors;
            encoder=job.start(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error","-nostdin","-y",
                "-f","rawvideo","-pix_fmt","bgr24","-s",options.width()+"x"+options.height(),"-framerate",Integer.toString(options.fps()),
                "-i","pipe:0","-map","0:v:0","-c:v","libx264","-preset","veryfast","-crf","18","-threads:v","2","-pix_fmt","yuv420p",
                "-movflags","+faststart",video.toString()),errors,false);
            pipe=new BufferedOutputStream(encoder.getOutputStream(),256*1024);
        }
        void write(BufferedImage frame) throws IOException {
            try { pipe.write(((DataBufferByte)frame.getRaster().getDataBuffer()).getData()); }
            catch (IOException e) { job.check(); throw MovieExport.encoderError(errors,e); }
        }
        void finish() throws IOException {
            finished=true;
            pipe.close();
            job.completed(encoder,errors);
        }
        @Override public void close() {
            if (!finished) try { pipe.close(); } catch (IOException ignored) {}
            job.release(encoder);
        }
    }

    /** An animated GIF (GifWriter: no sound), its background colour made clear when asked */
    static final class GifSink implements Sink {
        private final MovieHost host;
        private final MovieExport.GifOptions options;
        private final Path result;
        private final OutputStream file;
        private final GifWriter gif;
        private final BufferedImage output;
        private final int[] rgb, frame;
        GifSink(MovieHost host,MovieExport.GifOptions options,Path temp) throws IOException {
            this.host=host; this.options=options;
            result=temp.resolve("animation.gif");
            file=new BufferedOutputStream(Files.newOutputStream(result),64*1024);
            gif=new GifWriter(file,options.width(),options.height(),options.plays());
            output=new BufferedImage(options.width(),options.height(),BufferedImage.TYPE_INT_RGB);
            rgb=((java.awt.image.DataBufferInt)output.getRaster().getDataBuffer()).getData();
            frame=new int[rgb.length];
        }
        @Override public void frame(long us) throws IOException {
            letterbox(host.image,output,options.background());
            int key=options.background()&0xffffff;
            for (int p=0;p<rgb.length;p++) {
                int color=rgb[p]&0xffffff;
                frame[p]=options.transparent() && color==key?0:0xff000000|color;
            }
            gif.frame(frame,us-options.fromMs()*1000L);
        }
        @Override public void finish(Path audio,Path target,boolean replace) throws IOException {
            gif.finish((options.toMs()-(long)options.fromMs())*1000L);
            file.close();
            new MovieExport.Job().publish(result,target,replace);
        }
        @Override public void close() { try { file.close(); } catch (IOException ignored) {} }
    }

    /**
     * VR for Vision Pro: the card shown at each frame seen all round (ImmersiveExport.cardView): its 3D from its camera as
     * the timeline and the scripts left it, or (no 3D) the card on a screen ahead, its 2D over its 3D ahead. A card switch
     * with a visual effect dissolves from the card left (still drawn moving: Camera3DTrack.drawing) as long as the effect.
     */
    static final class VrSink implements Sink {
        private final MovieHost host;
        private final ImmersiveExport.Options options;
        private final ApmpVideo.Pipe pipe;
        private final BufferedImage output;
        VrSink(MovieHost host,ImmersiveExport.Options options,Path temp,MovieExport.Job job) throws IOException {
            this.host=host; this.options=options;
            pipe=new ApmpVideo.Pipe(options.video(),temp,job);
            output=new BufferedImage(options.video().width(),options.video().height(),BufferedImage.TYPE_3BYTE_BGR);
        }
        /**
         * The card shown; while a visual effect takes the stack from a card to it (LiveCardTransition), what is round the
         * viewer (each card's 3D, or the dark room) dissolves as far as the effect has gone, and ahead the two cards' 2D,
         * each drawn on its own (the effect's own picture has the 3D in it, drawn flat), go with the effect itself
         * (ImmersiveExport.switching). A switch without an effect is a cut.
         */
        @Override public void frame(long us) throws IOException {
            OStack st=HZ.stack();
            OCard card=st==null?null:st.curCard;
            LiveCardTransition t=LiveCardTransition.current;
            OCard from=t!=null && st!=null && t.to()==card && !t.done() && t.valid()?t.from():null;
            int[] now;
            if (from!=null && host.image!=null) {
                int scale=ImmersiveExport.screenScale(options,st.width);
                Picture before=draw(from,st,scale,ImmersiveExport.part(from)!=null,false);
                Picture after=draw(card,st,scale,ImmersiveExport.part(card)!=null,false);
                String[] problem=new String[1];
                int[][] old=new int[1][];
                Camera3DTrack.drawing(from,()->old[0]=ImmersiveExport.surroundings(from,options,v->st.animations.showValues(from,v),us,problem));
                int[] round=ImmersiveExport.surroundings(card,options,v->st.animations.showValues(card,v),us,problem);
                if (old[0]==null || round==null) throw new IOException("Nothing here can draw 3D: "+problem[0]);
                now=ImmersiveExport.switching(old[0],round,before.px,after.px,before.w,before.h,t.stage(),t.previousTarget(),st,
                    t.stageProgress(),t.stageSeconds(),t.progress(),options);
            } else now=view(card,us);
            ImmersiveExport.bgr(now,output);
            pipe.write(output);
        }
        /** One card all round, the card the player shows: its 2D drawn as large as it is seen (a locked screen as it shows) */
        private int[] view(OCard card,long us) throws IOException {
            BufferedImage image=host.image;
            OStack st=HZ.stack();
            Picture picture=null;
            if (card!=null && st!=null && image!=null) {
                int scale=ImmersiveExport.screenScale(options,st.width);
                boolean flat=ImmersiveExport.part(card)==null;
                if (flat && HZ.lockedScreen)
                    picture=new Picture(((java.awt.image.DataBufferInt)image.getRaster().getDataBuffer()).getData().clone(),image.getWidth(),image.getHeight());
                else picture=draw(card,st,scale,!flat,st.animations.transitionSource()==null);
            }
            String[] problem=new String[1];
            int[] out=ImmersiveExport.cardView(card,options,t->st==null?null:st.animations.showValues(card,t),us,
                picture==null?null:picture.px,picture==null?1:picture.w,picture==null?1:picture.h,problem);
            if (out==null) throw new IOException("Nothing here can draw 3D: "+problem[0]);
            return out;
        }
        private record Picture(int[] px,int w,int h) {}
        /** The card drawn scale times its size: only the 2D over its 3D (over: CardRenderer.OVER, clear elsewhere), or all of
         *  it; the card shown as the player draws it now, or the card a switch is leaving */
        private SwingMediaGfx layer;
        private BufferedImage layerImage;
        private Picture draw(OCard card,OStack st,int scale,boolean over,boolean shownNow) {
            int w=Math.max(1,st.width)*scale,h=Math.max(1,st.height)*scale;
            if (layerImage==null || layerImage.getWidth()!=w || layerImage.getHeight()!=h) {
                if (layer!=null) layer.dispose();
                layerImage=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                layer=new SwingMediaGfx(layerImage,null,scale);
            }
            int[] px=((java.awt.image.DataBufferInt)layerImage.getRaster().getDataBuffer()).getData();
            java.util.Arrays.fill(px,0);
            int saved=CardRenderer.layers;
            CardRenderer.layers=over?CardRenderer.OVER:CardRenderer.ALL;
            try {
                if (shownNow) st.animations.paintFrame(()->CardRenderer.screen(layer,st));
                else CardRenderer.transitionCard(layer,st,card,null);
            } finally { CardRenderer.layers=saved; }
            return new Picture(px.clone(),w,h);
        }
        @Override public void finish(Path audio,Path target,boolean replace) throws IOException { pipe.finish(audio,target,replace); }
        @Override public void close() { pipe.close(); if (layer!=null) layer.dispose(); }
    }

    // ------------------------------------------------------------------------------------------------ the player's host

    /** The player's host for a movie: a clock that moves only as the player waits (and a little at each look at the input),
     *  the card drawn on a picture, dialogs answered with their first button, the sound mixed on the clock. */
    static final class MovieHost implements PlayerHost {
        long now=1_000_000_000L;
        PlayerLoop loop;
        Capture capture;
        final Mix mix=new Mix(this);
        private final ArrayDeque<int[]> events=new ArrayDeque<>();
        private String typed="";
        BufferedImage image;
        private SwingMediaGfx gfx;

        /** A message box line, run at the next turn */
        void type(String line) {
            typed=line;
            events.add(new int[]{MESSAGE_BOX,0,0,0,0,0,line.length()});
        }
        /** Turns of the loop until the messages are done and nothing more is queued (on the clock, at most SETTLE_NANOS) */
        void settle() {
            long end=now+SETTLE_NANOS, quiet=0;
            while (now<end) {
                long sleep=loop.step();
                boolean idle=TTalk.idle && TTalk.messageList.isEmpty() && events.isEmpty();
                if (idle && ++quiet>=3) return;
                if (!idle) quiet=0;
                sleep(Math.max(1,Math.min(sleep,16_000_000L)));
            }
        }
        /** The clock moves on by nanos: each frame due on the way is drawn then */
        private void advance(long nanos) {
            long target=now+Math.max(0,nanos);
            if (capture!=null) while (!capture.finished() && capture.nextAt()<=target) {
                now=Math.max(now,capture.nextAt());
                capture.shoot();
            }
            now=Math.max(now,target);
        }

        @Override public int[] nextEvent() { advance(NANOS_PER_LOOK); return events.poll(); }
        @Override public int mouseX() { return -1; }
        @Override public int mouseY() { return -1; }
        @Override public boolean mouseIsDown() { return false; }
        @Override public int modifiers() { return 0; }
        @Override public boolean takeAbort() { return false; }
        @Override public String eventText(int length) { return typed.substring(0,Math.min(length,typed.length())); }
        @Override public long nanoTime() { return now; }
        @Override public void sleep(long nanos) { advance(Math.max(1,nanos)); }
        @Override public Gfx canvas(int w,int h) {
            if (image==null || image.getWidth()!=w || image.getHeight()!=h) {
                if (gfx!=null) gfx.dispose();
                image=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                gfx=new SwingMediaGfx(image);
            }
            return gfx;
        }
        @Override public Gfx offscreen(int w,int h) { return new SwingMediaGfx(new BufferedImage(Math.max(1,w),Math.max(1,h),BufferedImage.TYPE_INT_ARGB)); }
        @Override public void present() {}
        @Override public int dialog(String kind,String prompt,String[] buttons,String text,String[] reply) {
            System.err.println("dialog ("+kind+"): "+(prompt==null?"":prompt.replace('\n',' '))+" → "+(buttons!=null && buttons.length>0?buttons[0]:"OK"));
            if (reply!=null && reply.length>0) reply[0]=text==null?"":text;
            return 1;
        }
        @Override public void post(String kind,String text) {
            if (kind.toLowerCase(Locale.ROOT).contains("error")) System.err.println(kind+": "+(text==null?"":text.strip().replace('\n',' ')));
        }

        // ---- sound, on the clock ----
        @Override public void soundData(int id,short[] left,short[] right,double rate) { mix.sounds.put(id,new Mix.Sound(left,right,rate)); }
        @Override public void playNote(int id,double pitch,double seconds,int loopStart,int loopEnd,double gain) { mix.note(1,id,pitch,seconds,loopStart,loopEnd,gain,0); }
        @Override public void stopSound() { mix.stopNotes(1,0); }
        @Override public void playNote(int channel,int id,double pitch,double seconds,int loopStart,int loopEnd,double gain,double fade) { mix.note(channel,id,pitch,seconds,loopStart,loopEnd,gain,fade); }
        @Override public void stopSound(int channel,double fade) { mix.stopNotes(channel,fade); }
        @Override public void channel(int channel,double level,double muffle,double reverb,double reverbSize) { mix.channel(channel).add(new double[]{now,level,muffle,reverb,reverbSize}); }
        @Override public void voice(int voice,int channel,int sound,double at,double pitch,double seconds,int loopStart,int loopEnd,boolean looping,double gain,double fade) {
            mix.part(voice,channel,sound,at,pitch,seconds,loopStart,loopEnd,looping,gain,fade);
        }
        @Override public void voice3D(int voice,int channel,int sound,boolean loop,double left,double right,double fade) { mix.voice(voice,channel,sound,loop,left,right,fade); }
        @Override public void voice3DGains(int voice,double left,double right) { mix.gains(voice,left,right); }
        @Override public void voice3DStop(int voice) { mix.stopVoice(voice,SoundChannels.CUT_SECONDS); }
        @Override public void voiceStop(int voice,double seconds) { mix.stopVoice(voice,seconds); }
        @Override public void audio(short[] interleaved,int frames,int rate) { mix.stream(interleaved,frames,rate); }
        @Override public TimelineAudio openTimelineWave(OStack stack,TimelineAudio.Wave wave) { return mix.track(wave); }
        @Override public TimelineAudio openTimelineAudio(OStack stack,Timeline.Audio audio) throws IOException {
            TimelineAudio.Wave wave=TimelineAudio.read(stack,audio.resource());
            if (wave.durationMs()!=audio.duration()) throw new IOException("The timeline sound no longer matches its saved duration.");
            return mix.track(wave);
        }
    }

    // ------------------------------------------------------------------------------------------------ the sound

    /** Everything that sounds, kept with its times on the clock and mixed at the end (48 kHz stereo) */
    static final class Mix {
        record Sound(short[] left,short[] right,double rate) { int frames() { return left.length; } }
        /** Sounds of a sound channel that come in and go out together: one play (SOUND-MIXER-SPEC-ja.md) */
        private static final class Voice {
            final long start; final int channel; final double fadeIn;
            /** when it ends, in nanos, and its fades out so far: {from when, until when, from what level} */
            long end=Long.MAX_VALUE;
            final List<double[]> outs=new ArrayList<>(1);
            final List<Part> parts=new ArrayList<>();
            final List<double[]> gains=new ArrayList<>(); // {nanos, left, right}
            Voice(long start,int channel,double fadeIn) { this.start=start; this.channel=channel; this.fadeIn=fadeIn*1e9; }
            double fade(double t) {
                for (int i=outs.size()-1;i>=0;i--) {
                    double[] o=outs.get(i);
                    double length=o[1]-o[0];
                    if (t>=o[0]) return t>=o[1]?0:o[2]*(length>LONGEST_CUT?Math.cos(Math.PI/2*(t-o[0])/length):(o[1]-t)/length);
                }
                return fadeIn>0 && t-start<fadeIn?Math.sin(Math.PI/2*Math.max(0,t-start)/fadeIn):1;
            }
            /** Whether it sounds at a time (over: the sounds run out, or it was stopped), or did this long before */
            boolean heard(double t,double before,Map<Integer,Sound> sounds) {
                if (start>=t || end+before<=t) return false;
                for (Part p:parts) {
                    Sound s=sounds.get(p.sound);
                    if (s!=null && p.end+before>t && (p.loop || p.loopEnd>p.loopStart || p.at+s.frames()/s.rate/p.pitch*1e9+before>t)) return true;
                }
                return false;
            }
            /** It goes out from now over so many nanos (slower than it already does: no change) */
            void stop(long now,double nanos) {
                if (now+nanos>=end) return;
                end=now+(long)nanos;
                outs.add(new double[]{now,end,fade(now)});
            }
        }
        private static final long LONGEST_CUT=10_000_000L;
        /** A sound of a voice from at (nanos) to end: seconds 0 its whole, loopEnd a note held longer than the sound */
        private record Part(int sound,long at,long end,double pitch,boolean cut,int loopStart,int loopEnd,boolean loop,double gain) {}
        private record Chunk(long start,short[] samples,int frames,int rate) {}
        /** A timeline's sound: played from sourceUs at start until end (looping or not) */
        private record Run(TimelineAudio.Wave wave,long start,long sourceUs,long end,boolean loop) {}

        private final MovieHost host;
        long origin;
        final Map<Integer,Sound> sounds=new HashMap<>();
        /** The notes of each numbered channel that can still be stopped, and when its queue ends; the voices by number */
        private final Map<Integer,List<Voice>> queues=new HashMap<>();
        private final Map<Integer,Long> queueEnds=new HashMap<>();
        private final Map<Integer,Voice> voices=new HashMap<>();
        /** Each channel's values as they were set: {nanos, level, muffle, reverb, reverbSize}, in order */
        private final Map<Integer,List<double[]>> channels=new HashMap<>();
        List<double[]> channel(int c) { return channels.computeIfAbsent(c,k->new ArrayList<>()); }
        private final List<Voice> allVoices=new ArrayList<>();
        private final List<Chunk> chunks=new ArrayList<>();
        private long streamEnd=Long.MIN_VALUE;
        private final List<Run> runs=new ArrayList<>();
        private final List<Track> open=new ArrayList<>();
        Mix(MovieHost host) { this.host=host; }

        void note(int channel,int id,double pitch,double seconds,int loopStart,int loopEnd,double gain,double fade) {
            long start=Math.max(host.now,queueEnds.getOrDefault(channel,0L)), end=start+(long)(seconds*1e9);
            queueEnds.put(channel,end);
            if (id<=0) return;
            Voice v=new Voice(start,channel,fade);
            v.parts.add(new Part(id,start,end,pitch,true,loopStart,loopEnd,false,gain));
            List<Voice> queue=queues.computeIfAbsent(channel,k->new ArrayList<>());
            queue.removeIf(old->old.parts.get(0).end<=host.now);
            queue.add(v);
            allVoices.add(v);
        }
        /** play stop: the note now goes out, those waiting never start */
        void stopNotes(int channel,double fade) {
            long now=host.now;
            for (Voice v:queues.getOrDefault(channel,List.of())) {
                if (v.start>=now) allVoices.remove(v);
                else v.stop(now,Math.max(SoundChannels.CUT_SECONDS,fade)*1e9);
            }
            queues.remove(channel);
            queueEnds.put(channel,now);
        }
        void voice(int v,int channel,int sound,boolean loop,double left,double right,double fade) {
            Voice voice=new Voice(host.now,channel,fade);
            voice.parts.add(new Part(sound,host.now,Long.MAX_VALUE,1,false,0,0,loop,1));
            voice.gains.add(new double[]{host.now,left,right});
            voices.put(v,voice);
            allVoices.add(voice);
        }
        /** A note of a voice of a channel with a name, at seconds after its first one (which begins it) */
        void part(int v,int channel,int sound,double at,double pitch,double seconds,int loopStart,int loopEnd,boolean loop,double gain,double fade) {
            Voice voice=voices.get(v);
            if (voice==null) { voices.put(v,voice=new Voice(host.now,channel,fade)); allVoices.add(voice); }
            long start=voice.start+(long)(at*1e9);
            voice.parts.add(new Part(sound,start,seconds>0?start+(long)(seconds*1e9):Long.MAX_VALUE,pitch,seconds>0,loopStart,loopEnd,loop,gain));
        }
        void gains(int v,double left,double right) { Voice voice=voices.get(v); if (voice!=null) voice.gains.add(new double[]{host.now,left,right}); }
        void stopVoice(int v,double seconds) { Voice voice=voices.get(v); if (voice!=null) voice.stop(host.now,seconds*1e9); }
        void stream(short[] interleaved,int frames,int rate) {
            if (frames<=0 || rate<=0) return;
            long start=streamEnd>=host.now-50_000_000L?streamEnd:host.now;
            chunks.add(new Chunk(start,java.util.Arrays.copyOf(interleaved,frames*2),frames,rate));
            streamEnd=start+frames*1_000_000_000L/rate;
        }
        TimelineAudio track(TimelineAudio.Wave wave) { Track t=new Track(wave); open.add(t); return t; }

        /** A timeline's sound output on the clock: its time is how long it has played */
        final class Track implements TimelineAudio {
            final TimelineAudio.Wave wave;
            long start=-1, sourceUs;
            boolean loop, closed;
            Track(TimelineAudio.Wave wave) { this.wave=wave; }
            @Override public void play(long sourceUs) {
                end();
                this.sourceUs=Math.max(0,sourceUs);
                start=host.now;
            }
            @Override public void loop(boolean on) {
                if (start>=0 && on!=loop) { long t=timeUs(); end(); sourceUs=t; start=host.now; }
                loop=on;
            }
            @Override public long timeUs() {
                if (start<0) return sourceUs;
                long t=sourceUs+(host.now-start)/1000, d=wave.durationUs();
                return loop && d>0?t%d:Math.min(t,d);
            }
            @Override public String state() { return start<0?"loading":!loop && timeUs()>=wave.durationUs()-1?"ended":"playing"; }
            @Override public String error() { return ""; }
            @Override public void close() { end(); closed=true; }
            private void end() {
                if (start<0) return;
                runs.add(new Run(wave,start,sourceUs,host.now,loop));
                start=-1;
            }
        }

        /** The mix as a WAV of this many frames from origin (48 kHz, 16-bit stereo) */
        byte[] wav(long frames) {
            for (Track t:open) if (!t.closed) t.end();
            int n=(int)Math.max(1,frames);
            float[] l=new float[n], r=new float[n];
            Map<Integer,float[]> levels=new HashMap<>();
            // (the channels with muffle or reverb last, one by one: their voices together, through SoundFx, then their level)
            java.util.TreeSet<Integer> effects=new java.util.TreeSet<>();
            channels.forEach((c,set) -> { for (double[] s:set) if (s[2]>0 || s[3]>0) effects.add(c); });
            for (Voice v:allVoices) if (!effects.contains(v.channel)) voice(v,l,r,levels.computeIfAbsent(v.channel,c->level(c,n)));
            if (!effects.isEmpty()) {
                float[] cl=new float[n], cr=new float[n];
                for (int c:effects) {
                    java.util.Arrays.fill(cl,0); java.util.Arrays.fill(cr,0);
                    for (Voice v:allVoices) if (v.channel==c) voice(v,cl,cr,null);
                    through(c,cl,cr);
                    float[] level=level(c,n);
                    for (int i=0;i<n;i++) { l[i]+=cl[i]*level[i]; r[i]+=cr[i]*level[i]; }
                }
            }
            for (Chunk c:chunks) {
                long from=at(c.start);
                double step=c.rate/(double)AUDIO_RATE;
                for (int i=(int)Math.max(0,from);i<n;i++) {
                    double p=(i-from)*step;
                    int j=(int)p;
                    if (j>=c.frames) break;
                    l[i]+=c.samples[j*2]/32768f;
                    r[i]+=c.samples[j*2+1]/32768f;
                }
            }
            for (Run run:runs) {
                TimelineAudio.Wave w=run.wave;
                long from=at(run.start); int to=(int)Math.min(n,at(run.end));
                double step=w.rate()/(double)AUDIO_RATE, first=run.sourceUs*w.rate()/1e6;
                for (int i=(int)Math.max(0,from);i<to;i++) {
                    double p=first+(i-from)*step;
                    if (run.loop && w.frames()>0) p%=w.frames(); else if (p>=w.frames()-1) break;
                    int j=(int)p;
                    double f=p-j;
                    int j2=Math.min(w.frames()-1,j+1);
                    double a=w.sample(j,0)*(1-f)+w.sample(j2,0)*f;
                    double b=w.channels()>1?w.sample(j,1)*(1-f)+w.sample(j2,1)*f:a;
                    l[i]+=a/32768.0;
                    r[i]+=b/32768.0;
                }
            }
            ByteBuffer out=ByteBuffer.allocate(44+n*4).order(ByteOrder.LITTLE_ENDIAN);
            out.putInt(0x46464952).putInt(36+n*4).putInt(0x45564157);
            out.putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)2);
            out.putInt(AUDIO_RATE).putInt(AUDIO_RATE*4).putShort((short)4).putShort((short)16);
            out.putInt(0x61746164).putInt(n*4);
            for (int i=0;i<n;i++) {
                out.putShort((short)Math.round(Math.max(-1,Math.min(1,l[i]))*32767));
                out.putShort((short)Math.round(Math.max(-1,Math.min(1,r[i]))*32767));
            }
            return out.array();
        }
        /** A voice into the sides, at its channel's level at each frame (null: full) */
        private void voice(Voice v,float[] l,float[] r,float[] level) {
            int n=l.length;
            for (Part part:v.parts) {
                Sound s=sounds.get(part.sound);
                if (s==null || s.frames()==0) continue;
                long from=at(part.at), over=at(part.end); int to=(int)Math.min(n,Math.min(over,at(v.end)));
                double step=s.rate*part.pitch/AUDIO_RATE;
                int cut=(int)(AUDIO_RATE*PlayerSound.FADE_SECONDS), k=0;
                boolean held=part.loopEnd>part.loopStart;
                for (int i=(int)Math.max(0,from);i<to;i++) {
                    double p=(i-from)*step;
                    if (part.loop) p%=s.frames();
                    else {
                        if (held && p>=part.loopEnd) p=part.loopStart+(p-part.loopStart)%(part.loopEnd-part.loopStart);
                        if (p>=s.frames()-1) break;
                    }
                    double t=origin+i*1e9/AUDIO_RATE, g=part.gain*v.fade(t)*(level==null?1:level[i]);
                    if (part.cut) g*=Math.min(1,(over-i)/(double)cut);
                    double left=g, right=g;
                    if (!v.gains.isEmpty()) {
                        while (k+1<v.gains.size() && v.gains.get(k+1)[0]<=t) k++;
                        left*=v.gains.get(k)[1]; right*=v.gains.get(k)[2];
                    }
                    l[i]+=left*sample(s.left,p);
                    r[i]+=right*sample(s.right==null?s.left:s.right,p);
                }
            }
        }
        /** The sound of a channel through its muffle and reverb as they were set on the way */
        private void through(int channel,float[] l,float[] r) {
            List<double[]> set=channels.get(channel);
            SoundFx.Chain chain=new SoundFx.Chain(AUDIO_RATE);
            for (int k=0,at=0;at<l.length;k++) {
                int to=k<set.size()?(int)Math.max(at,Math.min(l.length,at((long)set.get(k)[0]))):l.length;
                chain.run(l,r,at,to-at,true);
                at=to;
                if (k<set.size()) { double[] s=set.get(k); chain.set(s[2],s[3],s[4],at==0 || !heard(channel,k)); }
            }
        }
        /** Whether the channel sounds, or still rings, when its k-th values are set */
        private boolean heard(int channel,int k) {
            List<double[]> set=channels.get(channel);
            double[] before=k>0?set.get(k-1):null;
            double rings=before!=null && before[3]>0?SoundFx.seconds(SoundFx.size(before[4]))*SoundFx.RING*1e9:0;
            for (Voice v:allVoices) if (v.channel==channel && v.heard(set.get(k)[0],rings,sounds)) return true;
            return false;
        }
        /** A channel's level at each frame, gliding to each value set (null: full all along) */
        private float[] level(int channel,int n) {
            List<double[]> set=channels.get(channel);
            if (set==null || set.isEmpty()) return null;
            float[] level=new float[n];
            double now=1, goal=1, step=0; int left=0, k=0;
            for (int i=0;i<n;i++) {
                double t=origin+i*1e9/AUDIO_RATE;
                while (k<set.size() && set.get(k)[0]<=t) {
                    goal=set.get(k)[1]; left=(int)(SoundChannels.GLIDE_SECONDS*AUDIO_RATE); step=(goal-now)/left;
                    // (a channel with nothing on it is there at once, as in the mixer)
                    if (i==0 || !heard(channel,k)) { now=goal; left=0; }
                    k++;
                }
                if (left>0) { now+=step; if (--left==0) now=goal; }
                level[i]=(float)now;
            }
            return level;
        }
        /** The output frame at a time on the clock (negative: before the start) */
        private long at(long nanos) { return nanos==Long.MAX_VALUE?Long.MAX_VALUE:Math.floorDiv((nanos-origin)*AUDIO_RATE,1_000_000_000L); }
        private static double sample(short[] s,double p) {
            int j=(int)p;
            if (j<0 || j>=s.length) return 0;
            int j2=Math.min(s.length-1,j+1);
            double f=p-j;
            return (s[j]*(1-f)+s[j2]*f)/32768.0;
        }
    }
}
