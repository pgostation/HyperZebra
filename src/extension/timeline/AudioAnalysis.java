/**
 * What a timeline's sound (or one track of it) is doing every 10 ms, measured from the mix rather than from the output, so
 * playing, the browser and a movie export give the same values at the same time (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.3):
 * the level (the RMS of 20 ms round the time, -60..0 dBFS as 0-100), 32 bands from 40 Hz to 12 kHz spaced evenly on a
 * log scale (the power in each from a 1024-point FFT of 43 ms round the time, -80..0 dB of a full-scale sine as 0-100),
 * and the onset (how much the bands rose over the last 30 ms, 0-100: drums and new notes; the FFT's window is longer than a
 * hop, so a rise is spread over a few: compared with 30 ms before, an attack shows whole, as a pulse of about 50 ms round
 * its start). Worked out a second at a time
 * as they are asked for, at 24 kHz, in one channel.
 */
final class AudioAnalysis {
    static final int RATE=24000, HOP=RATE/100, FFT=1024, BANDS=32, BLOCK=100, ONSET_LAG=3;
    static final double LOW_HZ=40, HIGH_HZ=12000;
    private static final int LEVEL_WINDOW=RATE/50;
    /** A full-scale sine's power in its bin through the Hann window: (FFT/4)². */
    private static final double FULL_POWER=(FFT/4.0)*(FFT/4.0);
    /** The bins of each band: first, last (a band narrower than a bin takes the nearest one). */
    private static final int[][] BINS=new int[BANDS][];
    private static final double[] WINDOW=new double[FFT], COS=new double[FFT/2], SIN=new double[FFT/2];
    private static final int[] REVERSED=new int[FFT];
    static {
        for (int i=0;i<FFT;i++) WINDOW[i]=0.5-0.5*Math.cos(2*Math.PI*i/FFT);
        for (int i=0;i<FFT/2;i++) { COS[i]=Math.cos(2*Math.PI*i/FFT); SIN[i]=-Math.sin(2*Math.PI*i/FFT); }
        int bits=Integer.numberOfTrailingZeros(FFT);
        for (int i=0;i<FFT;i++) REVERSED[i]=Integer.reverse(i)>>>(32-bits);
        double binHz=(double)RATE/FFT;
        for (int b=0;b<BANDS;b++) {
            double lo=LOW_HZ*Math.pow(HIGH_HZ/LOW_HZ,(double)b/BANDS), hi=LOW_HZ*Math.pow(HIGH_HZ/LOW_HZ,(b+1.0)/BANDS);
            int first=(int)Math.ceil(lo/binHz), last=(int)Math.ceil(hi/binHz)-1;
            if (last<first) first=last=(int)Math.round(Math.sqrt(lo*hi)/binHz);
            BINS[b]=new int[]{Math.max(1,first),Math.min(FFT/2-1,Math.max(1,last))};
        }
    }

    private final float[] signal;
    private final int hops;
    private final byte[] level, bands, onset;
    private final boolean[] done;

    /** signal: one channel at RATE from time 0 (ShowMix.signal) */
    AudioAnalysis(float[] signal) {
        this.signal=signal;
        hops=Math.max(1,(signal.length+HOP-1)/HOP);
        level=new byte[hops];
        bands=new byte[hops*BANDS];
        onset=new byte[hops];
        done=new boolean[(hops+BLOCK-1)/BLOCK];
    }

    int hops() { return hops; }
    /** The hop of a time (µs), or -1 past the end of the sound. */
    int hop(long us) {
        if (us<0) return 0;
        long h=us/10_000;
        return h>=hops?-1:(int)h;
    }
    int level(int hop) { if (hop<0) return 0; ensure(hop); return level[hop]; }
    int onset(int hop) { if (hop<0) return 0; ensure(hop); return onset[hop]; }
    /** n values (1-32): the 32 bands put together into n, low to high, each the level of their mean power. */
    int[] bands(int hop,int n) {
        n=Math.max(1,Math.min(BANDS,n));
        int[] out=new int[n];
        if (hop<0) return out;
        ensure(hop);
        for (int i=0;i<n;i++) {
            int from=i*BANDS/n, to=(i+1)*BANDS/n;
            double power=0;
            for (int b=from;b<to;b++) power+=powerOf(bands[hop*BANDS+b]);
            out[i]=value(10*Math.log10(power/(to-from)),80);
        }
        return out;
    }
    /** A band's value back as power relative to full scale (the inverse of value). */
    private static double powerOf(int v) { return v<=0?0:Math.pow(10,(v*0.8-80)/10); }
    /** dB (0 at full scale) over a range of this many dB below it as 0-100. */
    private static int value(double db,double range) {
        if (!(db>-range)) return 0;
        return (int)Math.round(Math.min(100,(db+range)*100/range));
    }

    private void ensure(int hop) {
        int block=hop/BLOCK;
        if (done[block]) return;
        done[block]=true;
        // The block's first hops compare with the ones before it (worked out again: ONSET_LAG FFTs).
        int first=block*BLOCK, last=Math.min(hops,first+BLOCK);
        double[] re=new double[FFT], im=new double[FFT];
        int[][] earlier=new int[ONSET_LAG][];
        for (int h=first-ONSET_LAG;h<first;h++) earlier[Math.floorMod(h,ONSET_LAG)]=h>=0?spectrum(h,re,im):new int[BANDS];
        for (int h=first;h<last;h++) {
            int[] now=spectrum(h,re,im), before=earlier[h%ONSET_LAG];
            int rise=0;
            for (int b=0;b<BANDS;b++) {
                bands[h*BANDS+b]=(byte)now[b];
                rise+=Math.max(0,now[b]-before[b]);
            }
            // A kick from quiet raises the low bands by about 40 each: ten of them reach 100.
            onset[h]=(byte)Math.min(100,Math.round(rise/4.0));
            earlier[h%ONSET_LAG]=now;
            level[h]=(byte)levelAt(h);
        }
    }

    private int levelAt(int hop) {
        int centre=hop*HOP+HOP/2, from=Math.max(0,centre-LEVEL_WINDOW/2), to=Math.min(signal.length,centre+LEVEL_WINDOW/2);
        if (to<=from) return 0;
        double sum=0;
        for (int i=from;i<to;i++) sum+=signal[i]*(double)signal[i];
        double rms=Math.sqrt(sum/(centre+LEVEL_WINDOW/2-(centre-LEVEL_WINDOW/2)));
        return rms<=0?0:value(20*Math.log10(rms),60);
    }

    /** The bands of one hop (0-100) through the FFT of the window round its middle. */
    private int[] spectrum(int hop,double[] re,double[] im) {
        int centre=hop*HOP+HOP/2, start=centre-FFT/2;
        for (int i=0;i<FFT;i++) {
            int j=start+i;
            re[REVERSED[i]]=j>=0 && j<signal.length?signal[j]*WINDOW[i]:0;
            im[REVERSED[i]]=0;
        }
        fft(re,im);
        int[] out=new int[BANDS];
        for (int b=0;b<BANDS;b++) {
            double power=0;
            for (int k=BINS[b][0];k<=BINS[b][1];k++) power+=re[k]*re[k]+im[k]*im[k];
            power/=BINS[b][1]-BINS[b][0]+1;
            out[b]=power<=0?0:value(10*Math.log10(power/FULL_POWER),80);
        }
        return out;
    }

    /** In place, the input already in bit-reversed order. */
    private static void fft(double[] re,double[] im) {
        for (int size=2;size<=FFT;size<<=1) {
            int half=size>>1, step=FFT/size;
            for (int start=0;start<FFT;start+=size) {
                for (int k=0;k<half;k++) {
                    double c=COS[k*step], s=SIN[k*step];
                    int a=start+k, b=a+half;
                    double tr=re[b]*c-im[b]*s, ti=re[b]*s+im[b]*c;
                    re[b]=re[a]-tr; im[b]=im[a]-ti;
                    re[a]+=tr; im[a]+=ti;
                }
            }
        }
    }
}
