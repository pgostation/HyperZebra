import java.nio.file.Files;
import javax.sound.sampled.AudioInputStream;

/**
 * The native MACE 3:1 and 6:1 decoders against the real Sound Manager's expansions of the probe sounds
 * (tests/data/mace: probe packets from tools/mace/make_probes*.py and what the Sound Manager made of them): the decoders
 * are fitted, not bit exact, so the checks are tolerances - a small mean error and the constant-code probes reproduced
 * (nearly) exactly.
 */
public class MaceDecoderTest {
	public static void main(String[] args) throws Exception {
		check("1001",0.0,1.0);   // constant zero codes: 0 for 8 samples, then 1
		check("1102",0.5,0.9);   // one code repeated, from the top state
		check("1003",2.0,0.7);   // every byte value repeated
		check("1004",9.0,0.25);  // random packets: the hardest case
		check6("2001",0.1,0.95);  // constant zero codes: a linear ramp to full scale after a warm-up
		check6("2301",1.5,0.6);  // every all-positive byte run from a charged state (pure integration)
		check6("2303",0.5,0.7);  // small-code sign patterns at a high level (the factor's rise and fall)
		check6("2004",15.0,0.2); // random packets: the sign rule may diverge for a while
		// the same packets wrapped as a format-1 snd resource with a compressed sound header decode through streamFromSnd
		byte[] packets=Files.readAllBytes(TestData.file("mace/1004.mace").toPath()),ref=Files.readAllBytes(TestData.file("mace/1004.pcm").toPath());
		byte[] snd=new byte[84+packets.length];
		putWord(snd,0,1);putWord(snd,2,1);putWord(snd,4,5);putLong(snd,6,0x0380);putWord(snd,10,1);putWord(snd,12,0x8051);putLong(snd,16,20);
		int h=20;putLong(snd,h+4,1);putLong(snd,h+8,22050<<16);snd[h+20]=(byte)0xfe;snd[h+21]=60;putLong(snd,h+22,packets.length/2);putWord(snd,h+56,3);putWord(snd,h+58,16);putWord(snd,h+60,11);putWord(snd,h+62,8);
		System.arraycopy(packets,0,snd,84,packets.length);
		AudioInputStream stream=MaceDecoder.streamFromSnd(snd);
		if(stream==null)throw new AssertionError("streamFromSnd should decode a MACE 3:1 cmpSH resource");
		byte[] pcm=stream.readAllBytes();
		if(pcm.length!=ref.length)throw new AssertionError("6 samples per packet: "+pcm.length+" vs "+ref.length);
		if(!java.util.Arrays.equals(pcm,MaceDecoder.decode3(packets,0,packets.length,1)))throw new AssertionError("the snd path and the raw path disagree");
		if(stream.getFormat().getSampleRate()!=22050f)throw new AssertionError("sample rate from the header");
		System.out.println("MACE decoder test passed.");
	}
	private static void check(String id,double maxMean,double minExact) throws Exception {
		byte[] packets=Files.readAllBytes(TestData.file("mace/"+id+".mace").toPath()),ref=Files.readAllBytes(TestData.file("mace/"+id+".pcm").toPath());
		byte[] out=MaceDecoder.decode3(packets,0,packets.length,1);
		if(out.length!=ref.length)throw new AssertionError(id+": length "+out.length+" vs "+ref.length);
		long sum=0;int exact=0;for(int i=0;i<ref.length;i++){int e=Math.abs((out[i]&255)-(ref[i]&255));sum+=e;if(e==0)exact++;}
		double mean=sum/(double)ref.length,ex=exact/(double)ref.length;
		System.out.printf("%s: mean error %.2f, exact %.3f%n",id,mean,ex);
		if(mean>maxMean||ex<minExact)throw new AssertionError(id+": mean error "+mean+" (max "+maxMean+"), exact "+ex+" (min "+minExact+")");
	}
	private static void check6(String id,double maxMean,double minExact) throws Exception {
		byte[] packets=Files.readAllBytes(TestData.file("mace/"+id+".mace").toPath()),ref=Files.readAllBytes(TestData.file("mace/"+id+".pcm").toPath());
		byte[] out=MaceDecoder.decode6(packets,0,packets.length,1);
		if(out.length!=ref.length)throw new AssertionError(id+": length "+out.length+" vs "+ref.length);
		long sum=0;int exact=0;for(int i=0;i<ref.length;i++){int e=Math.abs((out[i]&255)-(ref[i]&255));sum+=e;if(e==0)exact++;}
		double mean=sum/(double)ref.length,ex=exact/(double)ref.length;
		System.out.printf("%s (6:1): mean error %.2f, exact %.3f%n",id,mean,ex);
		if(mean>maxMean||ex<minExact)throw new AssertionError(id+": mean error "+mean+" (max "+maxMean+"), exact "+ex+" (min "+minExact+")");
	}
	private static void putWord(byte[] b,int o,int v){b[o]=(byte)(v>>8);b[o+1]=(byte)v;}
	private static void putLong(byte[] b,int o,long v){putWord(b,o,(int)(v>>16));putWord(b,o+2,(int)v);}
}
