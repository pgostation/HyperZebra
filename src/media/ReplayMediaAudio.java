import java.io.*;
import java.nio.ByteBuffer;
import java.nio.channels.FileChannel;
import java.nio.file.*;
import java.util.*;
import java.util.function.DoubleConsumer;
import java.util.function.LongSupplier;
import javax.sound.midi.Sequence;
import javax.sound.sampled.*;

/** Media audio on the recorder's clock. Live players keep ownership of their audio devices. */
final class ReplayMediaAudio {
    private static final int RATE=SoundMixer68k.RATE, BLOCK=4096;
    private static final Set<Track> playing=new HashSet<>(); // guarded by the class lock
    private static final Set<Track> muted=new HashSet<>();
    private static ReplayMediaAudio active;
    private static OStack mutedStack;

    interface Sound { AudioInputStream open() throws Exception; }

    static final class Track {
        private final OStack owner;
        private final Sound sound;
        private final LongSupplier position;
        private final long length;
        private final DoubleConsumer outputGain;
        private boolean loop;
        private double gain;

        Track(OStack owner,Sound sound,LongSupplier position,long length,DoubleConsumer outputGain) {
            this.owner=owner; this.sound=sound; this.position=position; this.length=length; this.outputGain=outputGain;
        }

        void start(boolean loop,double gain) {
            synchronized (ReplayMediaAudio.class) {
                if (owner==null || length<=0 || playing.contains(this)) return;
                this.loop=loop; this.gain=gain;
                playing.add(this);
                if (owner==mutedStack && muted.add(this)) outputGain.accept(0);
                if (active!=null) active.start(this,System.nanoTime());
            }
        }

        void stop() {
            synchronized (ReplayMediaAudio.class) {
                if (playing.remove(this) && active!=null) active.end(this,System.nanoTime());
            }
        }

        void update(boolean loop,double gain) {
            synchronized (ReplayMediaAudio.class) {
                if (this.loop==loop && this.gain==gain) return;
                if (!playing.contains(this)) { this.loop=loop; this.gain=gain; return; }
                stop();
                start(loop,gain);
            }
        }

        void close() {
            synchronized (ReplayMediaAudio.class) {
                stop();
                muted.remove(this);
            }
        }

        double liveGain(double gain) {
            synchronized (ReplayMediaAudio.class) { return muted.contains(this)?0:gain; }
        }
    }

    /** Keep the current stack's live movie and play-command sound out of the replay preview. */
    static synchronized void muteLive(OStack stack) {
        mutedStack=stack;
        SoundMixer68k.mutedReplayOwner=stack;
        if (stack==null) {
            for (Track track:muted) track.outputGain.accept(track.gain);
            muted.clear();
        } else {
            for (Track track:playing) if (track.owner==stack && muted.add(track)) track.outputGain.accept(0);
        }
    }

    static void clipGain(Clip clip,double level) {
        if (!clip.isControlSupported(FloatControl.Type.MASTER_GAIN)) return;
        var control=(FloatControl)clip.getControl(FloatControl.Type.MASTER_GAIN);
        float db=level<=0?control.getMinimum():(float)(20*Math.log10(level));
        control.setValue(Math.max(control.getMinimum(),Math.min(control.getMaximum(),db)));
    }

    private record Span(long from,long to,long source,boolean loop,double gain) {}
    private record Start(long wall,long source,boolean loop,double gain) {}
    private static final class Take {
        final ArrayList<Span> spans=new ArrayList<>();
        Start start;
    }

    private final OStack owner;
    private final long origin;
    private final Path mixerPath;
    private final Map<Track,Take> tracks=new HashMap<>();
    private FileChannel mixer;
    private long mixerEnd;
    private long nextDeviceFrame;
    private IOException mixerError;
    private boolean stopped;

    private ReplayMediaAudio(OStack owner,long origin,Path directory) {
        this.owner=owner; this.origin=origin; mixerPath=directory.resolve("mixer.pcm");
    }

    static synchronized ReplayMediaAudio begin(OStack owner,long origin,Path directory) {
        ReplayMediaAudio take=new ReplayMediaAudio(owner,origin,directory);
        active=take;
        for (Track track:playing) take.start(track,origin);
        SoundMixer68k.replayCapture=new SoundMixer68k.ReplayCapture(owner,take::mixerSamples);
        return take;
    }

    private synchronized void finishCapture(long until) {
        // Detach the mixer before closing its scratch file. A callback already in flight checks stopped.
        stopped=true;
        for (Take take:tracks.values()) end(take,until);
        if (mixer!=null) try { mixer.close(); }
        catch (IOException failure) { mixerError=failure; }
    }

    static synchronized void stop(ReplayMediaAudio take,long until) {
        if (active!=take) return;
        SoundMixer68k.replayCapture=null;
        active=null;
        take.finishCapture(until);
    }

    private void start(Track track,long now) {
        if (track.owner!=owner) return;
        long source=Math.max(0,track.position.getAsLong());
        if (track.loop) source%=track.length;
        if (source<track.length)
            tracks.computeIfAbsent(track,key->new Take()).start=new Start(wall(now),source,track.loop,track.gain);
    }

    private void end(Track track,long now) {
        Take take=tracks.get(track);
        if (take!=null) end(take,wall(now));
    }

    private static void end(Take take,long us) {
        Start s=take.start;
        if (s!=null && us>s.wall) take.spans.add(new Span(s.wall,us,s.source,s.loop,s.gain));
        take.start=null;
    }

    private long wall(long nano) { return Math.max(0,(nano-origin)/1000); }
    private static long frame(long us) { return (us*RATE+500_000)/1_000_000; }

    /** The mixer sends the recorded stack's play sounds and QuickTime service samples. Position them at their estimated device playback time. */
    private synchronized void mixerSamples(long nano,long deviceFrame,byte[] stereo) {
        if (stopped || mixerError!=null) return;
        long at=frame(wall(nano));
        // Use the exact sample spacing of the shared line. Re-anchor to wall time after a real gap
        // (for instance, when the driver drained the buffer and the mixer slept waiting for a voice).
        if (mixerEnd>0) {
            long expected=mixerEnd+deviceFrame-nextDeviceFrame;
            if (Math.abs(at-expected)<RATE/8) at=expected;
            at=Math.max(mixerEnd,at);
        }
        if (at>=frame(CardRecording.MAX_US)) return;
        try {
            if (mixer==null) mixer=FileChannel.open(mixerPath,StandardOpenOption.CREATE_NEW,StandardOpenOption.WRITE);
            mixer.position(at*4);
            ByteBuffer bytes=ByteBuffer.wrap(stereo);
            while (bytes.hasRemaining()) mixer.write(bytes);
            int frames=stereo.length/4;
            mixerEnd=at+frames;
            nextDeviceFrame=deviceFrame+frames;
        } catch (IOException failure) { mixerError=failure; }
    }

    boolean hasAudio() { return mixerError!=null || mixerEnd>0 || tracks.values().stream().anyMatch(t->!t.spans.isEmpty()); }

    void write(Path destination,long until) throws IOException {
        if (mixerError!=null) throw mixerError;
        var inputs=new ArrayList<MixInput>();
        try {
            for (var entry:tracks.entrySet()) if (!entry.getValue().spans.isEmpty())
                inputs.add(new MixInput(entry.getKey().sound,entry.getKey().length,entry.getValue().spans));
            if (mixerEnd>0) {
                AudioFormat format=new AudioFormat(RATE,16,2,true,true);
                inputs.add(whole(()->new AudioInputStream(Files.newInputStream(mixerPath),format,mixerEnd),until));
            }

            try (var out=new BufferedOutputStream(Files.newOutputStream(destination))) {
                long frames=frame(until);
                ReplayAudio.header(out,frames,2,RATE);
                int[] mix=new int[BLOCK*2];
                byte[] output=new byte[mix.length*2];
                for (long at=0;at<frames;at+=BLOCK) {
                    int count=(int)Math.min(BLOCK,frames-at);
                    Arrays.fill(mix,0);
                    for (MixInput input:inputs) input.mix(at,count,mix);
                    for (int i=0;i<count*2;i++) {
                        int value=Math.max(Short.MIN_VALUE,Math.min(Short.MAX_VALUE,mix[i]));
                        output[i*2]=(byte)value; output[i*2+1]=(byte)(value>>8);
                    }
                    out.write(output,0,count*4);
                }
            }
        } finally {
            for (MixInput input:inputs) input.close();
        }
        Files.deleteIfExists(mixerPath);
    }

    private static MixInput whole(Sound sound,long until) {
        return new MixInput(sound,until,List.of(new Span(0,until,0,false,1)));
    }

    static Sound music(Sequence sequence) {
        return ()->{
            MidiSynth68k synth=new MidiSynth68k(sequence);
            InputStream samples=new InputStream() {
                private final short[] left=new short[1024],right=new short[1024];
                private int offset,count;
                @Override public int read() {
                    if (offset==count) {
                        // AudioInputStream enforces the sequence length. fill can report its end after filling this block.
                        synth.fill(left,right);
                        count=left.length*4;
                        offset=0;
                    }
                    int i=offset++;
                    short value=(i&2)==0?left[i/4]:right[i/4];
                    return (value>>((i&1)*8))&255;
                }
            };
            return new AudioInputStream(samples,new AudioFormat(MidiSynth68k.RATE,16,2,true,false),synth.frames());
        };
    }

    /** One bounded, forward-reading PCM buffer per source. A loop or backward seek reopens the source. */
    private static final class MixInput {
        private final Sound sound;
        private final long length;
        private final List<Span> spans;
        private AudioInputStream stream;
        private AudioFormat format;
        private byte[] buffer;
        private long base;
        private int size,index;
        private boolean eof;

        MixInput(Sound sound,long length,List<Span> spans) { this.sound=sound; this.length=length; this.spans=spans; }

        void mix(long at,int count,int[] mix) throws IOException {
            while (index<spans.size()) {
                Span span=spans.get(index);
                long from=frame(span.from), end=frame(span.to);
                if (from>=at+count) break;
                if (span.gain>0 && end>at) {
                    if (stream==null) open();
                    for (long i=Math.max(from,at);i<Math.min(end,at+count);i++) {
                        double us=span.source+(i-from)*1_000_000.0/RATE;
                        if (span.loop) us%=length;
                        else if (us>=length) break;
                        long sample=(long)(us*format.getSampleRate()/1_000_000.0+1e-7);
                        if (!contains(sample)) continue;
                        int read=(int)(sample-base)*format.getFrameSize(), write=(int)(i-at)*2;
                        mix[write]+=(int)Math.round(pcm(read)*span.gain);
                        mix[write+1]+=(int)Math.round(pcm(read+(format.getChannels()==2?2:0))*span.gain);
                    }
                }
                if (end>at+count) break;
                index++;
            }
        }

        private int pcm(int at) {
            return (short)(format.isBigEndian()?(buffer[at]<<8)|(buffer[at+1]&255):(buffer[at+1]<<8)|(buffer[at]&255));
        }

        private boolean contains(long sample) throws IOException {
            if (sample<base) { close(); open(); }
            if (sample>=base+size) {
                if (eof) return false;
                long skip=sample-(base+size);
                int stride=format.getFrameSize();
                for (long bytes=skip*stride;bytes>0;) {
                    long skipped=stream.skip(bytes);
                    if (skipped<=0) { eof=true; return false; }
                    bytes-=skipped;
                }
                base=sample;
                size=stream.readNBytes(buffer,0,buffer.length)/stride;
                eof=size<buffer.length/stride;
            }
            return sample<base+size;
        }

        private void open() throws IOException {
            try {
                stream=sound.open();
                format=stream.getFormat();
                if (format.getSampleSizeInBits()!=16 || !AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                        || format.getChannels()<1 || format.getChannels()>2 || format.getFrameSize()!=format.getChannels()*2)
                    throw new IOException("Unsupported movie audio format: "+format);
                buffer=new byte[BLOCK*format.getFrameSize()];
                base=0; size=0; eof=false;
            } catch (Exception failure) { throw new IOException("Could not read the recorded movie audio.",failure); }
        }

        void close() { if (stream!=null) try { stream.close(); } catch (IOException ignored) {} }
    }
}
