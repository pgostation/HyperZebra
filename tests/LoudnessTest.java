import java.nio.file.Files;
import java.nio.file.Path;

/**
 * The export's loudness (Loudness, MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.6): the meter reads EBU Tech 3341's 1 kHz sine at
 * -23 dBFS in both channels as -23.0 LUFS at 48 and 44.1 kHz (the K-weighting worked out for the rate), and one channel
 * 3 LU less; silence around a sound does not count (the gate); an inter-sample peak is found; mastering brings a quiet
 * sound and one with sharp peaks to -14 LUFS with no true peak over -1 dBTP, and leaves silence alone; WAVs of 16-bit and
 * float samples are read.
 */
public class LoudnessTest {
    private static void check(boolean ok,String message) { if (!ok) throw new AssertionError(message); }

    static float[] sine(double rate,double seconds,double hz,double dbfs,double phase) {
        float[] out=new float[(int)Math.round(rate*seconds)];
        double a=Math.pow(10,dbfs/20);
        for (int i=0;i<out.length;i++) out[i]=(float)(a*Math.sin(2*Math.PI*hz*i/rate+phase));
        return out;
    }

    public static void main(String[] args) throws Exception {
        for (double rate:new double[]{48000,44100}) {
            float[] tone=sine(rate,20,1000,-23,0);
            double stereo=Loudness.lufs(new float[][]{tone,tone.clone()},rate), mono=Loudness.lufs(new float[][]{tone},rate);
            check(Math.abs(stereo+23)<0.1,"EBU 3341: -23 dBFS stereo sine at "+rate+" Hz: "+stereo);
            check(Math.abs(mono+26.01)<0.1,"one channel: 3 LU less: "+mono);
        }
        // the standard's own 48 kHz table
        double[][] k=Loudness.kWeighting(48000);
        check(Math.abs(k[0][0]-1.53512485958697)<1e-6 && Math.abs(k[0][3]+1.69065929318241)<1e-6 && Math.abs(k[1][4]-0.99007225036621)<1e-6,
            "the 48 kHz coefficients: "+java.util.Arrays.toString(k[0]));
        // the gate: silence before and after does not lower it
        float[] gated=new float[48000*30];
        System.arraycopy(sine(48000,10,1000,-23,0),0,gated,48000*10,48000*10);
        double withSilence=Loudness.lufs(new float[][]{gated,gated.clone()},48000);
        // (the blocks the tone only partly fills, at its two ends, still pass the gates: a tenth of a LU lower)
        check(Math.abs(withSilence+23)<0.2 && Loudness.lufs(new float[][]{gated},48000)>-26.3,"silence round it is gated out: "+withSilence);
        check(Loudness.lufs(new float[][]{new float[48000]},48000)==Loudness.SILENT,"silence: "+Loudness.SILENT);
        // an inter-sample peak: a sine at a quarter of the rate, sampled 45° off its crests
        float[] quarter=sine(48000,0.1,12000,-6,Math.PI/4);
        double sampled=Loudness.db(Loudness.peak(quarter)), truePeak=Loudness.db(Loudness.truePeak(new float[][]{quarter}));
        check(sampled<-8.5 && Math.abs(truePeak+6)<0.3,"the true peak is between the samples: "+sampled+" "+truePeak);

        // mastering: a quiet tone up to -14 LUFS
        float[][] quiet={sine(48000,8,440,-36,0),sine(48000,8,440,-36,0.3)};
        Loudness.Result r=Loudness.master(quiet,48000,Loudness.TARGET_LUFS,Loudness.CEILING_DBTP);
        check(Math.abs(r.lufs()+14)<0.1 && r.truePeakDb()<=-0.99 && r.gainDb()>15,"a quiet tone: "+r.report());
        check(Math.abs(Loudness.lufs(quiet,48000)+14)<0.1,"measured again: "+Loudness.lufs(quiet,48000));
        // sharp peaks (a click every half second over a soft tone): limited under -1 dBTP at -14 LUFS
        float[][] clicks={sine(48000,8,220,-30,0),sine(48000,8,220,-30,0)};
        for (int c=0;c<2;c++) for (int i=0;i<clicks[c].length;i+=24000) for (int j=0;j<48 && i+j<clicks[c].length;j++) clicks[c][i+j]+=(float)(0.9*Math.exp(-j/8.0)*(j%2==0?1:-1));
        r=Loudness.master(clicks,48000,Loudness.TARGET_LUFS,Loudness.CEILING_DBTP);
        check(Math.abs(r.lufs()+14)<0.1 && Loudness.db(Loudness.truePeak(clicks))<=-0.99,"clicks limited: "+r.report());
        check(r.report().startsWith("loudness -14.0 LUFS, true peak "),"the report: "+r.report());
        // silence is left as it is
        float[][] none={new float[48000]};
        r=Loudness.master(none,48000,Loudness.TARGET_LUFS,Loudness.CEILING_DBTP);
        check(r.gainDb()==0 && r.report().contains("silent"),"silence: "+r.report());

        // WAV files: written as 16-bit, read back; a float WAV is read too
        Path dir=Files.createTempDirectory("loudness");
        Path wav=dir.resolve("tone.wav");
        Loudness.write(wav,new Loudness.Sound(new float[][]{sine(44100,3,1000,-20,0),sine(44100,3,1000,-20,0)},44100));
        Loudness.Result before=Loudness.measure(wav);
        check(Math.abs(before.lufs()+20)<0.1,"16-bit WAV measured: "+before.lufs());
        Loudness.Result after=Loudness.master(wav,-14,-1);
        check(Math.abs(Loudness.measure(wav).lufs()+14)<0.1 && Math.abs(after.gainDb()-6)<0.2,"a WAV mastered in place: "+after.report());
        java.nio.ByteBuffer f=java.nio.ByteBuffer.allocate(44+4*4800).order(java.nio.ByteOrder.LITTLE_ENDIAN);
        f.putInt(0x46464952).putInt(36+4*4800).putInt(0x45564157).putInt(0x20746d66).putInt(16).putShort((short)3).putShort((short)1)
            .putInt(48000).putInt(48000*4).putShort((short)4).putShort((short)32).putInt(0x61746164).putInt(4*4800);
        for (int i=0;i<4800;i++) f.putFloat(i==100?0.5f:0f);
        Path floats=dir.resolve("float.wav");
        Files.write(floats,f.array());
        Loudness.Sound read=Loudness.read(floats);
        check(read.rate()==48000 && read.channels().length==1 && read.channels()[0][100]==0.5f,"a float WAV read");
        System.out.println("LoudnessTest OK");
    }
}
