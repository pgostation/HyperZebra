import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Button media for the export clock. A decoder only keeps its current frame, including during a loop or a held ending. */
final class MovieMedia implements AutoCloseable {
    private interface Source {
        HzImage at(long elapsedUs) throws IOException;
    }

    private final Map<Timeline.Target,Source> buttons=new LinkedHashMap<>();
    private final Map<ButtonMedia,Source> sources=new HashMap<>();
    private final List<Video> videos=new ArrayList<>();

    MovieMedia(OCard card,int fps,Path temp,MovieExport.Job job) throws IOException {
        for (OCardBase layer:new OCardBase[]{card.bg,card}) {
            if (layer==null) continue;
            for (OButton button:layer.btnList) {
                job.check();
                if (button.style>=8 || !button.media.active()) continue;
                ButtonMedia media=button.media;
                Source source=sources.get(media);
                if (source==null) {
                    try {
                        if (media.video()) {
                            Video video=new Video(file(card.stack,media),media,fps,temp.resolve("video-"+videos.size()+".log"),job);
                            videos.add(video);
                            source=video;
                        } else {
                            byte[] data=media.uri.isEmpty()?HzImages.bytes(card.stack,card.stack.rsrc.getFileName1(media.resource,"ANIM"))
                                :GifImport.convert(file(card.stack,media));
                            FrameAnimation frames=FrameAnimation.read(data);
                            int count=media.repeat<0?frames.plays:media.repeat;
                            source=time->frames.at(position(media,time,frames.durationUs,count));
                        }
                        if (media.key.enabled) source=new Keyed(source,media.key);
                    } catch (IOException problem) {
                        throw new IOException("Cannot read button media: "+button.name,problem);
                    }
                    sources.put(media,source);
                }
                buttons.put(Timeline.Target.of(button),source);
            }
        }
    }

    private static File file(OStack stack,ButtonMedia media) throws IOException {
        if (!media.uri.isEmpty()) {
            try { return MediaFiles.localFile(stack,new URI(media.uri)); }
            catch (java.net.URISyntaxException e) { throw new IOException("Invalid button media path",e); }
        }
        String path=stack.rsrc.getFilePathAll(media.resource,media.resourceType());
        if (path==null) throw new IOException("Missing button media resource");
        return new File(path).getAbsoluteFile();
    }

    void checkDestination(Path destination) throws IOException {
        if (!java.nio.file.Files.exists(destination)) return;
        for (Video video:videos) if (java.nio.file.Files.isSameFile(destination,video.file.toPath()))
            throw new IOException("Choose a different file from the card's source video.");
    }

    Map<Timeline.Target,HzImage> sample(long elapsedUs) throws IOException {
        Map<Timeline.Target,HzImage> images=new HashMap<>();
        for (var entry:buttons.entrySet()) images.put(entry.getKey(),entry.getValue().at(elapsedUs));
        return images;
    }

    private static long position(ButtonMedia media,long time,long span,int count) {
        if (!media.start.equals("auto")) return 0;
        if (count>0 && time/span>=count) return span-1;
        return time%span;
    }

    private static final class Keyed implements Source {
        private final Source source;
        private final ChromaKey key;
        private HzImage previous, keyed;
        private int version=-1;
        Keyed(Source source,ChromaKey key) { this.source=source; this.key=key; }
        @Override public HzImage at(long time) throws IOException {
            HzImage frame=source.at(time);
            if (keyed==null) keyed=new HzImage(frame.width,frame.height);
            if (previous!=frame || version!=frame.version) {
                key.apply(frame,keyed);
                previous=frame;
                version=frame.version;
            }
            return keyed;
        }
    }

    private static final class Video implements Source,AutoCloseable {
        private final File file;
        private final ButtonMedia media;
        private final int fps;
        private final Path errors;
        private final MovieExport.Job job;
        private final byte[] rgba;
        private final HzImage frame;
        private Process process;
        private InputStream stream;
        private long anchor,index,previousPosition=-1;
        private boolean haveFrame,eof;

        Video(File file,ButtonMedia media,int fps,Path errors,MovieExport.Job job) throws IOException {
            ButtonVideoTools.validateFile(file);
            this.file=file;
            this.media=media;
            this.fps=fps;
            this.errors=errors;
            this.job=job;
            frame=new HzImage(media.videoWidth,media.videoHeight);
            rgba=new byte[frame.argb.length*4];
        }

        @Override public HzImage at(long elapsed) throws IOException {
            long in=media.inMs*1000;
            long requested=in+position(media,elapsed,media.spanUs(),media.repeat<0?1:media.repeat);
            if (previousPosition==requested && haveFrame) return frame;
            if (previousPosition<0 || requested<previousPosition) open(requested);
            previousPosition=requested;
            consume(requested);
            if (!haveFrame && requested>in) {
                // An initial seek at the very end may have no frame timestamp at or after the trim point.
                open(Math.max(in,requested-1_000_000));
                consume(requested);
            }
            if (!haveFrame) throw new IOException("Cannot read a complete video frame: "+file.getName());
            return frame;
        }

        private void open(long time) throws IOException {
            close();
            job.check();
            anchor=time;
            index=-1;
            haveFrame=eof=false;
            long remaining=Math.max(1000,media.endMs()*1000-time);
            process=job.start(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error","-nostdin",
                "-threads","2","-ss",MovieExport.seconds(time),"-i",file.getAbsolutePath(),"-t",MovieExport.seconds(remaining),
                "-map","0:v:0","-an","-vf","fps="+fps+":start_time=0,scale="+frame.width+":"+frame.height,
                "-threads:v","2","-pix_fmt","rgba","-f","rawvideo","pipe:1"),errors,true);
            stream=process.getInputStream();
        }

        private void consume(long time) throws IOException {
            long required=Math.round((time-anchor)*(double)fps/1_000_000);
            try {
                while (!eof && index<required) {
                    job.check();
                    int read=stream.readNBytes(rgba,0,rgba.length);
                    if (read==0) {
                        job.completed(process,errors);
                        eof=true;
                        close();
                        break;
                    }
                    if (read!=rgba.length) throw new IOException("Incomplete MP4 frame: "+file.getName());
                    ButtonVideoTools.argb(rgba,frame.argb);
                    frame.repainted();
                    haveFrame=true;
                    index++;
                }
            } catch (IOException e) { job.check(); throw e; }
        }

        @Override public void close() {
            job.release(process);
            if (stream!=null) try { stream.close(); } catch (IOException ignored) {}
            process=null;
            stream=null;
        }
    }

    @Override public void close() {
        for (Video video:videos) video.close();
    }
}
