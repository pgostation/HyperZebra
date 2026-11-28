import java.awt.Color;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.io.*;
import java.nio.file.*;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;
import javax.imageio.ImageIO;

/** A take stores timestamped card images, an optional PCM track, and separate interactive checkpoints. */
final class CardRecording implements AutoCloseable {
    static final int FPS=30;
    static final long MAX_US=60*60*1_000_000L;
    static final long FRAME_INTERVAL_US=32_000;
    private static final int MAX_FRAMES=1+(int)(MAX_US/FRAME_INTERVAL_US);
    private static final long MAX_STORAGE=8L*1024*1024*1024;
    private static final int MAX_CHECKPOINT=64*1024*1024;
    private static final int FORMAT=0x485A5201;
    static final String TRACE="trace";
    static final Color SCENE_BACKGROUND=new Color(0x2d2d2d);
    record Point(long us,int card,int model) {}

    /** Logical bounds relative to the card, with pixels fitted to the recording's export limits. */
    record Viewport(Rectangle bounds,int width,int height) {
        static Viewport fit(Rectangle bounds) {
            int w=bounds.width,h=bounds.height;
            if (sizeAllowed(w,h)) return new Viewport(bounds,w,h);
            double scale=Math.min(1,Math.min(MovieExport.MAX_SIDE/(double)Math.max(w,h),
                Math.sqrt(MovieExport.MAX_PIXELS/((double)w*h))));
            return new Viewport(bounds,Math.max(2,(int)(w*scale)&~1),Math.max(2,(int)(h*scale)&~1));
        }

        double scaleX() { return width/(double)bounds.width; }
        double scaleY() { return height/(double)bounds.height; }
    }

    private final ZipFile zip;
    private final Path temporary;
    final Path file;
    final String source;
    final int width,height;
    final long duration;
    private final long[] frames;
    private final List<Point> points;

    static CardRecording open(Path file,Path temporary) throws IOException {
        ZipFile zip=new ZipFile(file.toFile());
        try { return new CardRecording(file,zip,temporary); }
        catch (IOException | RuntimeException failure) {
            zip.close();
            throw failure;
        }
    }

    private CardRecording(Path file,ZipFile zip,Path temporary) throws IOException {
        this.file=file;
        this.zip=zip;
        this.temporary=temporary;
        try (var in=new DataInputStream(entry("recording",8_000_000))) {
            if (in.readInt()!=FORMAT) throw invalid();
            width=in.readInt();
            height=in.readInt();
            if (!sizeAllowed(width,height)) throw invalid();
            duration=in.readLong();
            if (duration<1 || duration>MAX_US) throw invalid();
            source=in.readUTF();
            int count=in.readInt();
            if (count<1 || count>MAX_FRAMES) throw invalid();
            frames=new long[count];
            for (int i=0;i<count;i++) {
                frames[i]=in.readLong();
                if (frames[i]>duration || (i==0?frames[i]!=0:frames[i]<=frames[i-1])) throw invalid();
            }
            count=in.readInt();
            if (count<0 || count>20_000) throw invalid();
            var checkpoints=new ArrayList<Point>(count);
            long last=-1;
            for (int i=0;i<count;i++) {
                var point=new Point(in.readLong(),in.readInt(),in.readInt());
                if (point.us<last || point.us>duration || point.card<=0 || point.model<0 || point.model>i) throw invalid();
                checkpoints.add(point);
                last=point.us;
            }
            points=List.copyOf(checkpoints);
        }
    }

    static boolean sizeAllowed(int w,int h) {
        return w>0 && h>0 && w<=MovieExport.MAX_SIDE && h<=MovieExport.MAX_SIDE
            && (long)(w+(w&1))*(h+(h&1))<=MovieExport.MAX_PIXELS;
    }

    static String sourceOf(OStack stack) {
        File original=StackBundle.host(stack.file.getAbsoluteFile().getParentFile());
        String path;
        try { path=original.getCanonicalPath(); }
        catch (IOException ex) { path=original.toPath().normalize().toString(); }
        try {
            byte[] bytes=path.getBytes(java.nio.charset.StandardCharsets.UTF_8);
            return java.util.HexFormat.of().formatHex(java.security.MessageDigest.getInstance("SHA-256").digest(bytes));
        } catch (java.security.NoSuchAlgorithmException ex) { throw new AssertionError(ex); }
    }

    static boolean allowsCheckpoints(OStack stack) {
        if (stack==null || stack.file==null || stack.cantPeek || stack.getPrivateAccess() || StackProtection.sealsXml(stack))
            return false;
        File folder=stack.file.getAbsoluteFile().getParentFile();
        return StackBundle.packedOf(stack.file)!=null || StackBundle.hasHzbExtension(folder);
    }

    boolean canResume(OStack stack) {
        return allowsCheckpoints(stack) && source.equals(sourceOf(stack));
    }

    int frameAt(long us) {
        int index=Arrays.binarySearch(frames,us);
        return index>=0?index:Math.max(0,-index-2);
    }

    BufferedImage frame(int index) throws IOException {
        try (var input=entry(frameName(index),4L*width*height+262144)) {
            return readPng(input,width,height);
        }
    }

    static BufferedImage readPng(InputStream input,int width,int height) throws IOException {
        try (var image=ImageIO.createImageInputStream(input)) {
            if (image==null) throw invalid();
            var readers=ImageIO.getImageReaders(image);
            if (!readers.hasNext()) throw invalid();
            var reader=readers.next();
            try {
                reader.setInput(image);
                if (!reader.getFormatName().equalsIgnoreCase("png") || reader.getWidth(0)!=width
                        || reader.getHeight(0)!=height) throw invalid();
                return reader.read(0);
            } finally { reader.dispose(); }
        }
    }

    int checkpointAt(long us) {
        int low=0,high=points.size();
        while (low<high) {
            int mid=(low+high)>>>1;
            if (points.get(mid).us<=us) low=mid+1;
            else high=mid;
        }
        return low-1;
    }

    Point point(int index) { return points.get(index); }
    boolean hasAudio() { return zip.getEntry("sound.wav")!=null; }
    /** Whether the take kept a debug trace (messages, CPU, memory: ReplayTrace); older takes have none */
    boolean hasTrace() { return zip.getEntry(TRACE)!=null; }
    ReplayTrace trace() throws IOException {
        try (var in=entry(TRACE,MAX_STORAGE)) { return ReplayTrace.read(in,duration); }
    }
    InputStream audio() throws IOException { return entry("sound.wav",MAX_STORAGE); }
    InputStream model(int index) throws IOException { return entry(modelName(point(index).model),MAX_CHECKPOINT); }
    InputStream state(int index) throws IOException { return entry(stateName(index),MAX_CHECKPOINT); }

    private InputStream entry(String name,long limit) throws IOException {
        ZipEntry item=zip.getEntry(name);
        if (item==null || item.isDirectory() || item.getSize()<0 || item.getSize()>limit) throw invalid();
        return new BufferedInputStream(zip.getInputStream(item));
    }

    void save(Path target,boolean replace) throws IOException {
        Path temp=Files.createTempFile(target.getParent(),".hyperzebra-replay-",".tmp");
        try {
            Files.copy(file,temp,StandardCopyOption.REPLACE_EXISTING);
            publish(temp,target,replace);
        } finally { Files.deleteIfExists(temp); }
    }

    static void publish(Path temp,Path target,boolean replace) throws IOException {
        if (!replace) Files.move(temp,target);
        else {
            try { Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING,StandardCopyOption.ATOMIC_MOVE); }
            catch (AtomicMoveNotSupportedException failure) { Files.move(temp,target,StandardCopyOption.REPLACE_EXISTING); }
        }
    }

    @Override public void close() throws IOException {
        try { zip.close(); }
        finally { if (temporary!=null) deleteTree(temporary); }
    }

    static final class Builder implements AutoCloseable {
        private record Frame(long time,Viewport view) {}
        final Path directory;
        private final String source;
        private final Viewport card;
        private Rectangle bounds;
        private final List<Frame> frames=new ArrayList<>();
        private final List<Point> points=new ArrayList<>();
        private int modelCount;
        private byte[] lastModel;
        private long bytes;

        Builder(String source,int width,int height) throws IOException {
            if (!sizeAllowed(width,height)) throw invalid();
            bounds=new Rectangle(width,height);
            card=Viewport.fit(bounds);
            this.source=source;
            directory=Files.createTempDirectory("hyperzebra-replay-");
        }

        void frame(long us,BufferedImage frame) throws IOException {
            frame(us,frame,card);
        }

        void frame(long us,BufferedImage frame,Viewport view) throws IOException {
            if (!frames.isEmpty() && us<=frames.get(frames.size()-1).time) return;
            if (frame.getWidth()!=view.width || frame.getHeight()!=view.height) throw invalid();
            Path path=directory.resolve(frameName(frames.size()));
            if (!ImageIO.write(frame,"png",path.toFile())) throw invalid();
            account(path);
            frames.add(new Frame(frames.isEmpty()?0:us,view));
            bounds=bounds.union(view.bounds);
        }

        /** The take's debug trace, written before finish */
        void trace(ReplayTrace trace) throws IOException {
            Path path=directory.resolve(TRACE);
            try (var out=Files.newOutputStream(path)) { trace.write(out); }
            account(path);
        }

        void checkpoint(long us,int card,byte[] model,byte[] state) throws IOException {
            if (model.length>MAX_CHECKPOINT || state.length>MAX_CHECKPOINT || points.size()>=20_000) return;
            if (!Arrays.equals(lastModel,model)) {
                account(Files.write(directory.resolve(modelName(modelCount)),model));
                lastModel=model;
                modelCount++;
            }
            account(Files.write(directory.resolve(stateName(points.size())),state));
            points.add(new Point(us,card,modelCount-1));
        }

        private void account(Path file) throws IOException {
            bytes+=Files.size(file);
            if (bytes>MAX_STORAGE) throw new IOException("The recording reached its storage limit.");
        }

        CardRecording finish(long duration) throws IOException {
            return finish(duration,null);
        }

        /** media: the sound heard while recording (movies, play, timelines), or null for none. */
        CardRecording finish(long duration,ReplayMediaAudio media) throws IOException {
            if (frames.isEmpty()) throw invalid();
            Path sound=directory.resolve("sound.wav");
            if (media!=null && media.hasAudio()) media.write(sound,duration);
            Viewport view=Viewport.fit(bounds);
            Path result=directory.resolve("take.hzreplay");
            try (var zip=new ZipOutputStream(new BufferedOutputStream(Files.newOutputStream(result)))) {
                zip.putNextEntry(new ZipEntry("recording"));
                var out=new DataOutputStream(zip);
                out.writeInt(FORMAT);
                out.writeInt(view.width);
                out.writeInt(view.height);
                out.writeLong(duration);
                out.writeUTF(source);
                out.writeInt(frames.size());
                for (Frame frame:frames) out.writeLong(frame.time);
                out.writeInt(points.size());
                for (Point p:points) {
                    out.writeLong(p.us);
                    out.writeInt(p.card);
                    out.writeInt(p.model);
                }
                zip.closeEntry();
                addFrames(zip,view);
                for (int i=0;i<modelCount;i++) add(zip,modelName(i),6);
                for (int i=0;i<points.size();i++) add(zip,stateName(i),6);
                if (Files.exists(directory.resolve("sound.wav"))) addSound(zip);
                if (Files.exists(directory.resolve(TRACE))) add(zip,TRACE,6);
            }
            try (var files=Files.newDirectoryStream(directory)) {
                for (Path entry:files) if (!entry.equals(result)) Files.delete(entry);
            }
            return open(result,directory);
        }

        private void addFrames(ZipOutputStream zip,Viewport view) throws IOException {
            BufferedImage output=null;
            for (int i=0;i<frames.size();i++) {
                String name=frameName(i);
                Viewport captured=frames.get(i).view;
                if (captured.equals(view)) {
                    add(zip,name,0);
                    continue;
                }
                if (output==null) output=new BufferedImage(view.width,view.height,BufferedImage.TYPE_INT_RGB);
                BufferedImage image;
                try (var in=Files.newInputStream(directory.resolve(name))) {
                    image=readPng(in,captured.width,captured.height);
                }
                var g=output.createGraphics();
                try {
                    g.setColor(SCENE_BACKGROUND);
                    g.fillRect(0,0,view.width,view.height);
                    var placement=AffineTransform.getScaleInstance(view.scaleX(),view.scaleY());
                    placement.translate(captured.bounds.x-view.bounds.x,captured.bounds.y-view.bounds.y);
                    placement.scale(1/captured.scaleX(),1/captured.scaleY());
                    g.drawImage(image,placement,null);
                } finally { g.dispose(); }
                zip.setLevel(0);
                zip.putNextEntry(new ZipEntry(name));
                if (!ImageIO.write(output,"png",zip)) throw invalid();
                zip.closeEntry();
            }
        }

        private void add(ZipOutputStream zip,String name,int level) throws IOException {
            zip.setLevel(level);
            zip.putNextEntry(new ZipEntry(name));
            Files.copy(directory.resolve(name),zip);
            zip.closeEntry();
        }

        private void addSound(ZipOutputStream zip) throws IOException {
            Path sound=directory.resolve("sound.wav");
            var crc=new java.util.zip.CRC32();
            try (var in=new java.util.zip.CheckedInputStream(Files.newInputStream(sound),crc)) {
                in.transferTo(OutputStream.nullOutputStream());
            }
            var entry=new ZipEntry("sound.wav");
            entry.setMethod(ZipEntry.STORED);
            entry.setSize(Files.size(sound));
            entry.setCrc(crc.getValue());
            zip.putNextEntry(entry);
            Files.copy(sound,zip);
            zip.closeEntry();
        }

        @Override public void close() throws IOException { deleteTree(directory); }
    }

    private static String frameName(int index) { return "frame-"+index+".png"; }
    private static String modelName(int index) { return "stack-"+index+".xml"; }
    private static String stateName(int index) { return "state-"+index; }
    private static IOException invalid() { return new IOException("The recording is damaged or unsupported."); }

    static void deleteTree(Path directory) throws IOException {
        if (!Files.exists(directory)) return;
        try (var paths=Files.walk(directory)) {
            for (Path path:paths.sorted(java.util.Comparator.reverseOrder()).toList()) Files.deleteIfExists(path);
        }
    }
}
