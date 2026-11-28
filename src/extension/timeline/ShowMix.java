import java.io.IOException;

/**
 * A timeline's BGM and sound effects mixed into one 16-bit PCM WAV from time 0, so one output (one device clock) carries
 * all of a timeline's sound: what sounds at the same time is summed (and limited), silence fills the gaps. The output
 * rate is the highest of the sounds' rates; it is stereo when one of them is.
 */
final class ShowMix {
    private ShowMix() {}

    /** The samples of one placed sound: a WAV imported for timelines, or one of the stack's 'snd ' resources. */
    static HzSound decode(OStack stack,Show.Sound sound) throws IOException {
        if (stack==null || stack.rsrc==null) throw missing();
        if (sound.type().equals(Show.WAV)) {
            TimelineAudio.Wave wave=TimelineAudio.read(stack,sound.resource());
            short[] left=new short[wave.frames()], right=wave.channels()==2?new short[wave.frames()]:null;
            for (int i=0;i<wave.frames();i++) {
                left[i]=wave.sample(i,0);
                if (right!=null) right[i]=wave.sample(i,1);
            }
            return new HzSound(left,right,wave.rate());
        }
        Rsrc.rsrcClass resource=stack.rsrc.rsrcIdMap.get("SND"+sound.resource());
        HzSound decoded=resource==null?null:HzSound.decode(HzImages.bytes(stack,resource.filename));
        if (decoded==null || decoded.frames()==0) throw new IOException("This sound cannot be read as a waveform.");
        return decoded;
    }
    /** How long the sound is, rounded up to whole milliseconds. */
    static int durationMs(HzSound sound) { return (int)Math.max(1,Math.ceil(sound.frames()*1000.0/sound.rate)); }

    private static IOException missing() { return new IOException("A sound of this timeline is missing from the stack."); }

    /** The mix, or null when the timeline has no sound. */
    static TimelineAudio.Wave mix(OStack stack,Show.Def show) throws IOException {
        if (!show.hasSound()) return null;
        var sounds=show.allSounds();
        HzSound[] decoded=new HzSound[sounds.size()];
        double rate=8000;
        boolean stereo=false;
        long endUs=0;
        for (int i=0;i<decoded.length;i++) {
            decoded[i]=decode(stack,sounds.get(i));
            rate=Math.max(rate,Math.min(48000,decoded[i].rate));
            stereo|=decoded[i].stereo();
            long length=Math.min(sounds.get(i).duration()*1000L,(long)(decoded[i].frames()*1_000_000.0/decoded[i].rate));
            endUs=Math.max(endUs,sounds.get(i).at()*1000L+length);
        }
        int outRate=(int)Math.round(rate), channels=stereo?2:1, stride=channels*2;
        long frames=Math.max(1,(endUs*outRate+999_999)/1_000_000);
        long bytes=44+frames*stride;
        if (bytes>TimelineAudio.MAX_BYTES) throw new IOException("The timeline's sound is too long (up to 64 MiB of mixed sound).");
        byte[] out=new byte[(int)bytes];
        header(out,(int)frames,channels,outRate);
        for (int i=0;i<decoded.length;i++) add(out,(int)frames,channels,outRate,decoded[i],sounds.get(i));
        return TimelineAudio.parse(out);
    }

    private static void add(byte[] out,int frames,int channels,int outRate,HzSound sound,Show.Sound placed) {
        long first=(long)placed.at()*outRate/1000;
        long limit=Math.min(frames,first+(long)placed.duration()*outRate/1000+1);
        double step=sound.rate/outRate;
        int count=sound.frames();
        for (long frame=Math.max(0,first);frame<limit;frame++) {
            double source=(frame-first)*step;
            int index=(int)source;
            if (index>=count) break;
            double weight=source-index;
            int next=Math.min(count-1,index+1);
            int at=44+(int)frame*channels*2;
            for (int channel=0;channel<channels;channel++) {
                short[] samples=channel==0||!sound.stereo()?sound.left:sound.right;
                if (channels==2 && channel==1 && !sound.stereo()) samples=sound.left;
                int value=(int)Math.round(samples[index]+(samples[next]-samples[index])*weight);
                int mixed=(short)((out[at]&255)|(out[at+1]<<8))+value;
                mixed=Math.max(-32768,Math.min(32767,mixed));
                out[at]=(byte)mixed;
                out[at+1]=(byte)(mixed>>8);
                at+=2;
            }
        }
    }

    private static void header(byte[] b,int frames,int channels,int rate) {
        int stride=channels*2, data=frames*stride;
        put(b,0,"RIFF"); le(b,4,36+data,4); put(b,8,"WAVE"); put(b,12,"fmt ");
        le(b,16,16,4); le(b,20,1,2); le(b,22,channels,2); le(b,24,rate,4); le(b,28,rate*stride,4); le(b,32,stride,2); le(b,34,16,2);
        put(b,36,"data"); le(b,40,data,4);
    }
    private static void put(byte[] b,int at,String code) { for (int i=0;i<4;i++) b[at+i]=(byte)code.charAt(i); }
    private static void le(byte[] b,int at,long value,int count) { for (int i=0;i<count;i++) b[at+i]=(byte)(value>>>(8*i)); }
}
