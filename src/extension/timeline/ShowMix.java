import java.io.IOException;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A timeline's BGM and sound effects mixed into one 16-bit PCM WAV from time 0, so one output (one device clock) carries
 * all of a timeline's sound: what sounds at the same time is summed (and limited), silence fills the gaps. The output
 * rate is the highest of the sounds' rates; it is stereo when one of them is, or one is panned. Each sound sounds at its
 * volume and pan, faded in and out; a track's level set while it plays (set the volume of track …) multiplies the volume
 * of its sounds and moves their pan (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2).
 */
final class ShowMix {
    private ShowMix() {}

    /** A track's level while it plays: volume % applied to its sounds' own, pan added to theirs (clamped to -100..100). */
    record Level(int volume,int pan) {
        static final Level FULL=new Level(100,0);
        Level {
            if (volume<0 || volume>100 || pan<-100 || pan>100) throw new IllegalArgumentException("Invalid track level");
        }
    }
    /** The levels of tracks by name (lower case): what the scripts set. */
    static String key(String track) { return track.strip().toLowerCase(Locale.ROOT); }

    /** Decoded sounds kept between mixes (a remix after a level change decodes nothing again), by type and resource. */
    static final class Sources {
        private final Map<String,HzSound> decoded=new HashMap<>();
        /** Decodes a sound without the stack open (the Godot export: from the text form's files; null when it is missing);
         *  null: from the stack */
        private final java.util.function.Function<Show.Sound,HzSound> decoder;
        Sources() { this(null); }
        Sources(java.util.function.Function<Show.Sound,HzSound> decoder) { this.decoder=decoder; }
        HzSound get(OStack stack,Show.Sound sound) throws IOException {
            String key=sound.type()+sound.resource();
            HzSound s=decoded.get(key);
            if (s==null) {
                s=decoder!=null?decoder.apply(sound):decode(stack,sound);
                if (s==null || s.frames()==0) throw missing();
                decoded.put(key,s);
            }
            return s;
        }
        void clear() { decoded.clear(); }
    }

    /** The samples of one placed sound: a WAV imported for timelines, or one of the stack's 'snd ' resources (an Ogg Vorbis
     *  file kept as one too: HzSound reads it). */
    static HzSound decode(OStack stack,Show.Sound sound) throws IOException {
        if (stack==null || stack.rsrc==null) throw missing();
        if (sound.type().equals(Show.WAV)) return samples(TimelineAudio.read(stack,sound.resource()));
        Rsrc.rsrcClass resource=stack.rsrc.rsrcIdMap.get("SND"+sound.resource());
        HzSound decoded=resource==null?null:HzSound.decode(HzImages.bytes(stack,resource.filename));
        if (decoded==null || decoded.frames()==0) throw new IOException("This sound cannot be read as a waveform.");
        return decoded;
    }
    /** A WAV's samples as a sound */
    static HzSound samples(TimelineAudio.Wave wave) {
        short[] left=new short[wave.frames()], right=wave.channels()==2?new short[wave.frames()]:null;
        for (int i=0;i<wave.frames();i++) {
            left[i]=wave.sample(i,0);
            if (right!=null) right[i]=wave.sample(i,1);
        }
        return new HzSound(left,right,wave.rate());
    }
    /** How long the sound is, rounded up to whole milliseconds. */
    static int durationMs(HzSound sound) { return (int)Math.max(1,Math.ceil(sound.frames()*1000.0/sound.rate)); }

    private static IOException missing() { return new IOException("A sound of this timeline is missing from the stack."); }

    /** The mix as saved (every track at its full level), or null when the timeline has no sound. */
    static TimelineAudio.Wave mix(OStack stack,Show.Def show) throws IOException { return mix(stack,show,Map.of(),new Sources()); }

    /** The volume (0-1) and pan (-1..1) a sound has with the tracks' levels. */
    static double[] gainOf(Show.Sound sound,Map<String,Level> levels) {
        Level level=sound.name().isEmpty()?null:levels.get(key(sound.name()));
        if (level==null) level=Level.FULL;
        return new double[]{sound.volume()/100.0*level.volume()/100.0,Math.max(-100,Math.min(100,sound.pan()+level.pan()))/100.0};
    }

    /** The mix with these track levels, or null when the timeline has no sound. */
    static TimelineAudio.Wave mix(OStack stack,Show.Def show,Map<String,Level> levels,Sources sources) throws IOException {
        if (!show.hasSound()) return null;
        var sounds=show.allSounds();
        HzSound[] decoded=new HzSound[sounds.size()];
        double rate=8000;
        boolean stereo=false;
        long endUs=0;
        for (int i=0;i<decoded.length;i++) {
            decoded[i]=sources.get(stack,sounds.get(i));
            rate=Math.max(rate,Math.min(48000,decoded[i].rate));
            stereo|=decoded[i].stereo() || gainOf(sounds.get(i),levels)[1]!=0;
            long length=Math.min(sounds.get(i).duration()*1000L,(long)(decoded[i].frames()*1_000_000.0/decoded[i].rate));
            endUs=Math.max(endUs,sounds.get(i).at()*1000L+length);
        }
        int outRate=(int)Math.round(rate), channels=stereo?2:1, stride=channels*2;
        long frames=Math.max(1,(endUs*outRate+999_999)/1_000_000);
        long bytes=44+frames*stride;
        if (bytes>TimelineAudio.MAX_BYTES) throw new IOException("The timeline's sound is too long (up to 64 MiB of mixed sound).");
        byte[] out=new byte[(int)bytes];
        header(out,(int)frames,channels,outRate);
        for (int i=0;i<decoded.length;i++) add(out,(int)frames,channels,outRate,decoded[i],sounds.get(i),gainOf(sounds.get(i),levels));
        return TimelineAudio.parse(out);
    }

    /** The frames of a placed sound at this rate: from its first frame up to (not including) its end. */
    private static long[] span(Show.Sound placed,HzSound sound,int outRate,long frames) {
        long first=(long)placed.at()*outRate/1000;
        long end=Math.min(first+(long)placed.duration()*outRate/1000+1,first+(long)Math.ceil(sound.frames()*(double)outRate/sound.rate));
        return new long[]{first,Math.min(frames,end),end};
    }
    /** The fade gain of a placed sound at frame (from its first frame; end: the frame after its last). */
    private static double fade(Show.Sound placed,long frame,long first,long end,int outRate) {
        double g=1;
        if (placed.fadeIn()>0) {
            double in=placed.fadeIn()*(double)outRate/1000;
            if (frame-first<in) g*=(frame-first)/in;
        }
        if (placed.fadeOut()>0) {
            double out=placed.fadeOut()*(double)outRate/1000;
            if (end-frame<=out) g*=Math.max(0,(end-frame-1)/out);
        }
        return g;
    }

    private static void add(byte[] out,int frames,int channels,int outRate,HzSound sound,Show.Sound placed,double[] gain) {
        long[] span=span(placed,sound,outRate,frames);
        long first=span[0], limit=span[1], end=span[2];
        double step=sound.rate/outRate, volume=gain[0], pan=gain[1];
        // A balance: the side panned away from goes down, the other stays; the centre is as before.
        double leftGain=volume*(pan>0?1-pan:1), rightGain=volume*(pan<0?1+pan:1);
        boolean plain=volume==1 && pan==0 && placed.fadeIn()==0 && placed.fadeOut()==0;
        if (volume==0) return;
        int count=sound.frames();
        for (long frame=Math.max(0,first);frame<limit;frame++) {
            double source=(frame-first)*step;
            int index=(int)source;
            if (index>=count) break;
            double weight=source-index;
            int next=Math.min(count-1,index+1);
            int at=44+(int)frame*channels*2;
            double faded=plain?1:fade(placed,frame,first,end,outRate);
            for (int channel=0;channel<channels;channel++) {
                short[] samples=channel==0||!sound.stereo()?sound.left:sound.right;
                if (channels==2 && channel==1 && !sound.stereo()) samples=sound.left;
                double sample=samples[index]+(samples[next]-samples[index])*weight;
                if (!plain) sample*=faded*(channels==1?volume:channel==0?leftGain:rightGain);
                int value=(int)Math.round(sample);
                int mixed=(short)((out[at]&255)|(out[at+1]<<8))+value;
                mixed=Math.max(-32768,Math.min(32767,mixed));
                out[at]=(byte)mixed;
                out[at+1]=(byte)(mixed>>8);
                at+=2;
            }
        }
    }

    /**
     * The sounds of one track (null: all of them) as they are heard in the mix, summed to one channel at this rate without
     * limiting, from time 0 to the end of the timeline's sound: what AudioAnalysis measures.
     */
    static float[] signal(OStack stack,Show.Def show,String track,Map<String,Level> levels,Sources sources,int rate) throws IOException {
        List<Show.Sound> sounds=show.allSounds();
        long endUs=0;
        HzSound[] decoded=new HzSound[sounds.size()];
        for (int i=0;i<decoded.length;i++) {
            decoded[i]=sources.get(stack,sounds.get(i));
            long length=Math.min(sounds.get(i).duration()*1000L,(long)(decoded[i].frames()*1_000_000.0/decoded[i].rate));
            endUs=Math.max(endUs,sounds.get(i).at()*1000L+length);
        }
        long frames=Math.max(1,(endUs*rate+999_999)/1_000_000);
        if (frames>Integer.MAX_VALUE/2) throw new IOException("The timeline's sound is too long.");
        float[] out=new float[(int)frames];
        for (int i=0;i<decoded.length;i++) {
            Show.Sound placed=sounds.get(i);
            if (track!=null && !placed.on(track)) continue;
            HzSound sound=decoded[i];
            double[] gain=gainOf(placed,levels);
            double volume=gain[0], pan=gain[1];
            if (volume==0) continue;
            double leftGain=volume*(pan>0?1-pan:1), rightGain=volume*(pan<0?1+pan:1);
            long[] span=span(placed,sound,rate,frames);
            long first=span[0], limit=span[1], end=span[2];
            // Each output sample averages the source over its own length (a box filter), so a 48 kHz sound measured at a
            // lower rate does not fold its high notes down.
            double step=sound.rate/rate;
            int count=sound.frames(), width=Math.max(1,(int)Math.floor(step));
            for (long frame=Math.max(0,first);frame<limit;frame++) {
                int index=(int)((frame-first)*step);
                if (index>=count) break;
                double l=0, r=0;
                int n=0;
                for (int k=index;k<index+width && k<count;k++,n++) { l+=sound.left[k]; r+=sound.right[k]; }
                double g=fade(placed,frame,first,end,rate)/32768.0/n;
                out[(int)frame]+=(float)((l*leftGain+r*rightGain)*0.5*g);
            }
        }
        return out;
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
