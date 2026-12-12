import java.io.IOException;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Locale;

/**
 * A movie's sound brought to a loudness (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.6): integrated loudness after ITU-R BS.1770-4 (the
 * K-weighting worked out for the sample rate, 400 ms blocks overlapping by 75 %, gated at -70 LUFS and 10 LU under the
 * mean), its true peak (4× oversampled, annex 2), and one gain with a look-ahead limiter so that it comes out at the target
 * (-14 LUFS, as video sites play it) with no true peak over the ceiling (-1 dBTP, room for the AAC encoder).
 */
final class Loudness {
    private Loudness() {}

    static final double TARGET_LUFS=-14, CEILING_DBTP=-1;
    /** Silence (or near it): what lufs gives when no block passes the absolute gate */
    static final double SILENT=-70;
    /** The most gain put on a sound (+40 dB) */
    private static final double MAX_GAIN=100;

    /** What was measured: the loudness and true peak the sound has now, the gain put on it (dB), its loudness before */
    record Result(double lufs,double truePeakDb,double gainDb,double beforeLufs) {
        /** The line the export reports (hz movie prints it, the export dialog shows it) */
        String report() {
            if (beforeLufs<=SILENT) return "loudness: silent, left as it is";
            return String.format(Locale.ROOT,"loudness %.1f LUFS, true peak %.1f dBTP (was %.1f LUFS, gain %+.1f dB)",lufs,truePeakDb,beforeLufs,gainDb);
        }
    }

    /** The two biquads of the K-weighting at this rate: {b0,b1,b2,a1,a2} of the high shelf, then of the high-pass */
    static double[][] kWeighting(double rate) {
        // (the BS.1770 filters as analogue prototypes, through the bilinear transform: the same as the standard's 48 kHz table)
        double f0=1681.974450955533, g=3.999843853973347, q=0.7071752369554196;
        double k=Math.tan(Math.PI*f0/rate), vh=Math.pow(10,g/20), vb=Math.pow(vh,0.4996667741545416);
        double a0=1+k/q+k*k;
        double[] shelf={(vh+vb*k/q+k*k)/a0,2*(k*k-vh)/a0,(vh-vb*k/q+k*k)/a0,2*(k*k-1)/a0,(1-k/q+k*k)/a0};
        f0=38.13547087602444; q=0.5003270373238773;
        k=Math.tan(Math.PI*f0/rate);
        a0=1+k/q+k*k;
        double[] high={1,-2,1,2*(k*k-1)/a0,(1-k/q+k*k)/a0};
        return new double[][]{shelf,high};
    }

    /** Integrated loudness (LUFS) of the channels at this rate; SILENT when nothing passes the gate */
    static double lufs(float[][] channels,double rate) {
        int n=channels[0].length, block=(int)Math.round(0.4*rate), hop=Math.max(1,block/4);
        if (n<block) block=n;
        if (block<=0) return SILENT;
        double[][] f=kWeighting(rate);
        double[] power=new double[n];
        for (float[] ch:channels) {
            double x1=0,x2=0,y1=0,y2=0,u1=0,u2=0,z1=0,z2=0;
            for (int i=0;i<n;i++) {
                double x=ch[i], y=f[0][0]*x+f[0][1]*x1+f[0][2]*x2-f[0][3]*y1-f[0][4]*y2;
                x2=x1; x1=x; y2=y1; y1=y;
                double z=f[1][0]*y+f[1][1]*u1+f[1][2]*u2-f[1][3]*z1-f[1][4]*z2;
                u2=u1; u1=y; z2=z1; z1=z;
                power[i]+=z*z;
            }
        }
        // block sums from prefix sums (no drift over a long movie)
        double[] prefix=new double[n+1];
        for (int i=0;i<n;i++) prefix[i+1]=prefix[i]+power[i];
        int blocks=(n-block)/hop+1;
        double[] z=new double[blocks];
        for (int b=0;b<blocks;b++) z[b]=(prefix[b*hop+block]-prefix[b*hop])/block;
        double absolute=Math.pow(10,(SILENT+0.691)/10), mean=0;
        int count=0;
        for (double v:z) if (v>absolute) { mean+=v; count++; }
        if (count==0) return SILENT;
        double relative=mean/count*0.1, gated=0;
        count=0;
        for (double v:z) if (v>absolute && v>relative) { gated+=v; count++; }
        return -0.691+10*Math.log10(gated/count);
    }

    /** The true peak (linear, 1 = full scale): the highest of the signal upsampled 4× with a windowed-sinc interpolator */
    static double truePeak(float[][] channels) {
        int taps=12;
        double[][] h=new double[4][2*taps];
        for (int ph=0;ph<4;ph++) for (int k=0;k<2*taps;k++) {
            double x=k-taps+1-ph/4.0, sinc=x==0?1:Math.sin(Math.PI*x)/(Math.PI*x);
            h[ph][k]=sinc*(0.5+0.5*Math.cos(Math.PI*x/taps));
        }
        double max=0;
        for (float[] ch:channels) {
            int n=ch.length;
            for (int i=0;i<n;i++) {
                double a=Math.abs(ch[i]);
                max=Math.max(max,a);
                if (a<max*0.5) continue; // (an inter-sample peak is beside a large sample)
                for (int ph=1;ph<4;ph++) {
                    double y=0;
                    for (int k=0;k<2*taps;k++) { int j=i+k-taps+1; if (j>=0 && j<n) y+=ch[j]*h[ph][k]; }
                    max=Math.max(max,Math.abs(y));
                }
            }
        }
        return max;
    }
    static double db(double linear) { return linear<=0?-200:20*Math.log10(linear); }
    /** The highest sample (linear) */
    static double peak(float[] channel) { double max=0; for (float x:channel) max=Math.max(max,Math.abs(x)); return max; }

    /** The gain a look-ahead peak limiter puts on each sample: down before a sample over peak (2.5 ms ahead), back over 80 ms */
    static float[] limiterGain(float[][] channels,double peak,double rate) {
        int n=channels[0].length, look=Math.max(1,(int)Math.round(rate/400));
        double release=Math.exp(-1/(0.08*rate)), gain=1;
        double[] need=new double[n];
        for (int i=0;i<n;i++) {
            double a=0;
            for (float[] ch:channels) a=Math.max(a,Math.abs(ch[i]));
            need[i]=a>peak?peak/a:1;
        }
        for (int i=n-2;i>=0;i--) need[i]=Math.min(need[i],need[i+1]+(1-need[i+1])/look);
        float[] out=new float[n];
        for (int i=0;i<n;i++) {
            gain=need[i]<gain?need[i]:release*gain+(1-release)*need[i];
            out[i]=(float)Math.min(gain,need[i]);
        }
        return out;
    }

    /**
     * The channels brought to target LUFS with no true peak over ceiling dBTP (in place): one gain, then the limiter, a few
     * times over until both hold (the limiter takes a little loudness away). Silence is left as it is.
     */
    static Result master(float[][] channels,double rate,double target,double ceiling) {
        int n=channels[0].length;
        double before=lufs(channels,rate);
        if (before<=SILENT || n==0) return new Result(before,db(truePeak(channels)),0,before);
        double k=Math.min(MAX_GAIN,Math.pow(10,(target-before)/20)), samplePeak=Math.pow(10,ceiling/20), lufs=before, tp=0;
        float[] gain=null;
        for (int pass=0;pass<8;pass++) {
            float[][] m=new float[channels.length][];
            for (int c=0;c<m.length;c++) { m[c]=channels[c].clone(); for (int i=0;i<n;i++) m[c][i]*=(float)k; }
            gain=limiterGain(m,samplePeak,rate);
            for (float[] ch:m) for (int i=0;i<n;i++) ch[i]*=gain[i];
            lufs=lufs(m,rate);
            tp=db(truePeak(m));
            boolean loud=Math.abs(lufs-target)<0.05, peak=tp<=ceiling+0.01;
            if (loud && peak) break;
            if (!peak) samplePeak*=Math.pow(10,(ceiling-tp-0.02)/20);
            k*=Math.pow(10,(target-lufs)/20);
            // (a sound of sharp clicks cannot reach the target under the ceiling without being crushed: the gain stops at +40 dB)
            k=Math.min(k,MAX_GAIN);
        }
        for (float[] ch:channels) for (int i=0;i<n;i++) ch[i]*=(float)(k*gain[i]);
        return new Result(lufs,tp,db(k),before);
    }

    // ------------------------------------------------------------------------------------------------ WAV files

    /** A WAV's samples (-1..1) by channel and its rate: 16-, 24- or 32-bit integer PCM, or 32-bit float */
    record Sound(float[][] channels,int rate) {}

    static Sound read(Path wav) throws IOException {
        ByteBuffer b=ByteBuffer.wrap(Files.readAllBytes(wav)).order(ByteOrder.LITTLE_ENDIAN);
        if (b.remaining()<12 || b.getInt(0)!=0x46464952 || b.getInt(8)!=0x45564157) throw new IOException("Not a WAV file: "+wav.getFileName());
        int format=0, channels=0, rate=0, bits=0, at=12;
        while (at+8<=b.limit()) {
            int id=b.getInt(at), size=b.getInt(at+4), body=at+8;
            if (size<0 || body+(long)size>b.limit()) size=b.limit()-body;
            if (id==0x20746d66) { // fmt
                format=b.getShort(body)&0xFFFF; channels=b.getShort(body+2); rate=b.getInt(body+4); bits=b.getShort(body+14);
                if (format==0xFFFE && size>=26) format=b.getShort(body+24)&0xFFFF; // (WAVE_FORMAT_EXTENSIBLE: its sub-format)
            } else if (id==0x61746164) { // data
                if (channels<1 || rate<1 || !(format==1 && (bits==16 || bits==24 || bits==32) || format==3 && bits==32))
                    throw new IOException("This WAV cannot be measured: format "+format+", "+bits+" bits");
                int stride=channels*bits/8, frames=size/stride;
                float[][] out=new float[channels][frames];
                for (int i=0;i<frames;i++) for (int c=0;c<channels;c++) {
                    int p=body+i*stride+c*bits/8;
                    out[c][i]=switch (bits) {
                        case 16 -> b.getShort(p)/32768f;
                        case 24 -> ((b.get(p)&255)|(b.get(p+1)&255)<<8|b.get(p+2)<<16)/8388608f;
                        default -> format==3?b.getFloat(p):(float)(b.getInt(p)/2147483648.0);
                    };
                }
                return new Sound(out,rate);
            }
            at=body+size+(size&1);
        }
        throw new IOException("A WAV with no sound in it: "+wav.getFileName());
    }

    /** 16-bit PCM WAV (rounded, clipped to full scale) */
    static void write(Path wav,Sound sound) throws IOException {
        int channels=sound.channels().length, frames=sound.channels()[0].length, data=frames*channels*2;
        ByteBuffer b=ByteBuffer.allocate(44+data).order(ByteOrder.LITTLE_ENDIAN);
        b.putInt(0x46464952).putInt(36+data).putInt(0x45564157).putInt(0x20746d66).putInt(16).putShort((short)1).putShort((short)channels)
            .putInt(sound.rate()).putInt(sound.rate()*channels*2).putShort((short)(channels*2)).putShort((short)16).putInt(0x61746164).putInt(data);
        for (int i=0;i<frames;i++) for (float[] ch:sound.channels()) b.putShort((short)Math.max(-32768,Math.min(32767,Math.round(ch[i]*32768.0))));
        Files.write(wav,b.array());
    }

    /** Masters a WAV file (written again as 16-bit) and tells what came out */
    static Result master(Path wav,double target,double ceiling) throws IOException {
        Sound sound=read(wav);
        Result r=master(sound.channels(),sound.rate(),target,ceiling);
        if (r.beforeLufs()>SILENT) write(wav,sound);
        return r;
    }
    /** Measures a WAV file without changing it */
    static Result measure(Path wav) throws IOException {
        Sound sound=read(wav);
        double lufs=lufs(sound.channels(),sound.rate());
        return new Result(lufs,db(truePeak(sound.channels())),0,lufs);
    }
}
