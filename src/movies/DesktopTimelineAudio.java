import java.io.ByteArrayInputStream;
import java.io.IOException;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;

/** A bounded PCM buffer feeds the existing streaming output, whose clock counts device frames. */
final class DesktopTimelineAudio implements TimelineAudio {
    private final StreamingSound sound;
    private String error="";

    /** Kept by a recording of the stack ("Record Stack…"), as the movie and play sounds are. Null for a card clip's WAV. */
    private ReplayMediaAudio.Track recording;

    DesktopTimelineAudio(OStack stack,Timeline.Audio settings) throws IOException {
        this(TimelineAudio.read(stack,settings.resource()),settings.duration());
    }
    /** A timeline's mixed sound (ShowMix), which a stack recording keeps too. */
    DesktopTimelineAudio(OStack stack,Wave wave) throws IOException {
        this(wave,-1);
        AudioFormat format=new AudioFormat(wave.rate(),16,wave.channels(),true,false);
        recording=new ReplayMediaAudio.Track(stack,()->new AudioInputStream(
            new ByteArrayInputStream(wave.bytes(),wave.offset(),wave.frames()*wave.stride()),format,wave.frames()),
            sound::getMicrosecondPosition,sound.getMicrosecondLength(),gain->sound.setLevel((int)Math.round(gain*256)));
    }
    private DesktopTimelineAudio(Wave wave,int savedDuration) throws IOException {
        if (savedDuration>=0 && wave.durationMs()!=savedDuration) throw new IOException("The timeline sound no longer matches its saved duration.");
        AudioFormat format=new AudioFormat(wave.rate(),16,wave.channels(),true,false);
        sound=new StreamingSound(frame -> {
            int remaining=(int)(wave.frames()-frame);
            ByteArrayInputStream in=new ByteArrayInputStream(wave.bytes(),wave.offset()+(int)frame*wave.stride(),remaining*wave.stride());
            return new AudioInputStream(in,format,remaining);
        },format,wave.frames());
    }
    @Override public void play(long sourceUs) {
        if (sourceUs>=sound.getMicrosecondLength()) {
            sound.setMicrosecondPosition(sound.getMicrosecondLength()+1000);
            return;
        }
        if (recording!=null) recording.stop();
        sound.setMicrosecondPosition(sourceUs);
        sound.start();
        if (!sound.isRunning()) error="Timeline audio output is unavailable.";
        else if (recording!=null) recording.start(false,1);
    }
    @Override public void loop(boolean on) { sound.setLoop(on); }
    @Override public long timeUs() { return sound.getMicrosecondPosition(); }
    @Override public String state() {
        if (!error.isEmpty()) return "unavailable";
        if (timeUs()>=sound.getMicrosecondLength()-1) return "ended";
        return sound.isRunning()?"playing":"loading";
    }
    @Override public String error() { return error; }
    @Override public void close() {
        if (recording!=null) recording.close();
        sound.close();
    }
}
