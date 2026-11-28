import java.io.*;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import javax.sound.sampled.*;

/** The WAV of a recording: its header, and the recorded sound opened for the replay window. */
final class ReplayAudio {
    private ReplayAudio() {}

    static void header(OutputStream out,long frames,int channels,int rate) throws IOException {
        int stride=channels*2;
        long dataBytes=frames*stride;
        out.write(new byte[]{'R','I','F','F'});
        little(out,dataBytes+36,4);
        out.write(new byte[]{'W','A','V','E','f','m','t',' '});
        little(out,16,4);
        little(out,1,2);
        little(out,channels,2);
        little(out,rate,4);
        little(out,rate*stride,4);
        little(out,stride,2);
        little(out,16,2);
        out.write(new byte[]{'d','a','t','a'});
        little(out,dataBytes,4);
    }

    private static void little(OutputStream out,long value,int count) throws IOException {
        for (int i=0;i<count;i++) out.write((int)(value>>>(8*i))&255);
    }

    static StreamingSound open(CardRecording recording) throws IOException {
        // The RIFF header contains the length, so opening and seeking need no in-memory decode.
        try (AudioInputStream in=pcm(recording)) {
            AudioFormat format=in.getFormat();
            long frames=in.getFrameLength();
            if (frames<=0 || format.getSampleSizeInBits()!=16 || format.isBigEndian()
                    || !AudioFormat.Encoding.PCM_SIGNED.equals(format.getEncoding())
                    || format.getChannels()<1 || format.getChannels()>2
                    || format.getSampleRate()<8_000 || format.getSampleRate()>48_000
                    || format.getFrameSize()!=format.getChannels()*2
                    || frames>Math.ceil(recording.duration*format.getSampleRate()/1_000_000.0))
                throw new IOException("The recording sound is damaged or unsupported.");
            return new StreamingSound(frame->{
                AudioInputStream stream=pcm(recording);
                try {
                    stream.skipNBytes(frame*format.getFrameSize());
                    return stream;
                } catch (IOException failure) {
                    stream.close();
                    throw failure;
                }
            },format,frames);
        }
    }

    private static AudioInputStream pcm(CardRecording recording) throws IOException {
        InputStream in=recording.audio();
        try { return AudioSystem.getAudioInputStream(in); }
        catch (UnsupportedAudioFileException | IOException failure) {
            in.close();
            throw new IOException("The recording sound is damaged or unsupported.",failure);
        }
    }
}
