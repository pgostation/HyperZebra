import java.io.IOException;

/** Time reported by the audio device or browser for one embedded PCM soundtrack. */
interface TimelineAudio {
    void play(long sourceUs);
    /** An output that can loop without a gap plays again from 0 at its end (its time goes back); others report ended. */
    default void loop(boolean on) {}
    long timeUs();
    String state(); // loading, playing, blocked, ended, unavailable
    String error();
    void close();

    String TYPE = "TAUD";
    int MAX_BYTES = 64 * 1024 * 1024;

    /** Bounded PCM WAV parser shared by the player and the waveform editor. */
    record Wave(byte[] bytes,int offset,int frames,int rate,int channels) {
        long durationUs() { return frames*1_000_000L/rate; }
        int durationMs() { return (int)((durationUs()+999)/1000); }
        int stride() { return channels*2; }
        short sample(int frame,int channel) { return (short)u16(bytes,offset+frame*stride()+channel*2); }
    }

    static Wave read(OStack stack,int id) throws IOException {
        String filename=stack.rsrc.getFileName1(id,TYPE);
        if (filename!=null && stack.file!=null && HeadlessStacks.sourceOf(stack)==null
                && new java.io.File(stack.file.getParentFile(),filename).length()>MAX_BYTES) throw formatError();
        return parse(HzImages.bytes(stack,filename));
    }

    static Wave parse(byte[] bytes) throws IOException {
        if (bytes==null || bytes.length<44 || bytes.length>MAX_BYTES || !fourCC(bytes,0,"RIFF") || !fourCC(bytes,8,"WAVE"))
            throw formatError();
        long limit=8L+u32(bytes,4);
        if (limit>bytes.length) throw formatError();
        int offset=0,length=0,rate=0,channels=0,stride=0;
        for (int p=12;p+8<=limit;) {
            long size=u32(bytes,p+4);
            if (p+8L+size>limit) throw formatError();
            int at=p+8;
            if (fourCC(bytes,p,"fmt ") && rate==0) {
                if (size<16 || u16(bytes,at)!=1 || u16(bytes,at+14)!=16) throw formatError();
                channels=u16(bytes,at+2); stride=u16(bytes,at+12);
                long sampleRate=u32(bytes,at+4);
                if ((channels!=1 && channels!=2) || stride!=channels*2 || sampleRate<8000 || sampleRate>48000
                        || u32(bytes,at+8)!=sampleRate*stride) throw formatError();
                rate=(int)sampleRate;
            }
            if (fourCC(bytes,p,"data") && offset==0) { offset=at; length=(int)size; }
            p=at+(int)size+((int)size&1);
        }
        if (rate==0 || offset==0 || length==0 || length%stride!=0) throw formatError();
        return new Wave(bytes,offset,length/stride,rate,channels);
    }

    private static IOException formatError() { return new IOException("Use a 16-bit PCM WAV file (mono or stereo, 8–48 kHz, up to 64 MiB)."); }
    private static boolean fourCC(byte[] bytes,int at,String code) {
        for (int i=0;i<4;i++) if (bytes[at+i]!=code.charAt(i)) return false;
        return true;
    }
    private static int u16(byte[] b,int at) { return (b[at]&255)|(b[at+1]&255)<<8; }
    private static long u32(byte[] b,int at) { return u16(b,at)|(long)u16(b,at+2)<<16; }
}
