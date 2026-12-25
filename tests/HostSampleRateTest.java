import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;

/**
 * Lines and Clips reach the host's audio output only at plain rates (HostSampleRate): CoreAudio's own converter broke
 * after a minute of the Mac's 11127.27 Hz and then kept every other line from opening - Quest for Glory I streamed its
 * music at that rate (SndPlayDoubleBuffer), the mixer never opened and the character selection waited forever for a
 * sound's callBackCmd. The double buffer's stream is converted buffer by buffer, so the buffers must join seamlessly.
 */
public class HostSampleRateTest {
	public static void main(String[] args) throws Exception {
		float rate11=(float)(0x2B7745D1/65536.0),rate22=(float)(0x56EE8BA3/65536.0);
		for(float r:new float[]{11025,22050,44100,48000})if(!HostSampleRate.plain(r))throw new AssertionError(r+" Hz is a plain rate");
		for(float r:new float[]{rate11,rate22,11127.272720336914f})if(HostSampleRate.plain(r))throw new AssertionError(r+" Hz must be converted");

		// 8-bit offset binary at rate11khz: the same samples converted in 1116-byte buffers and in one piece give the same output
		AudioFormat mono8=new AudioFormat(rate11,8,1,false,true);
		byte[] all=new byte[1116*7];for(int i=0;i<all.length;i++)all[i]=(byte)(128+100*Math.sin(i/7.0));
		byte[] whole=new HostSampleRate.Stream(mono8).convert(all);
		HostSampleRate.Stream pieces=new HostSampleRate.Stream(mono8);java.io.ByteArrayOutputStream joined=new java.io.ByteArrayOutputStream();
		for(int at=0;at<all.length;at+=1116)joined.write(pieces.convert(java.util.Arrays.copyOfRange(all,at,at+1116)));
		if(!java.util.Arrays.equals(whole,joined.toByteArray()))throw new AssertionError("buffers converted one by one must join exactly: "+whole.length+" vs "+joined.size()+" bytes");
		double expected=(all.length-1)*HostSampleRate.OUTPUT/rate11+1;
		if(Math.abs(whole.length/2-expected)>1)throw new AssertionError("converted length "+whole.length/2+" frames, expected about "+expected);
		if(!pieces.output().matches(new AudioFormat(HostSampleRate.OUTPUT,16,1,true,true)))throw new AssertionError("output format "+pieces.output());

		// levels: offset binary 0x80 is silence, 0xC0 half scale
		byte[] silence=new HostSampleRate.Stream(mono8).convert(filled(400,0x80));for(byte b:silence)if(b!=0)throw new AssertionError("0x80 must convert to silence");
		byte[] half=new HostSampleRate.Stream(mono8).convert(filled(400,0xC0));
		for(int i=0;i<half.length;i+=2)if((short)(half[i]<<8|half[i+1]&0xff)!=0x4000)throw new AssertionError("0xC0 must convert to 0x4000 at frame "+i/2);

		// 16-bit little-endian stereo ('sowt'): the channels stay apart
		AudioFormat stereo16=new AudioFormat(rate22,16,2,true,false);byte[] lr=new byte[4*300];
		for(int f=0;f<300;f++){putLE(lr,f*4,1000);putLE(lr,f*4+2,-2000);}
		byte[] st=new HostSampleRate.Stream(stereo16).convert(lr);
		for(int i=0;i<st.length;i+=4){int l=(short)(st[i]<<8|st[i+1]&0xff),r=(short)(st[i+2]<<8|st[i+3]&0xff);
			if(l!=1000||r!=-2000)throw new AssertionError("stereo frame "+i/4+" is "+l+"/"+r+", not 1000/-2000");}

		// Clips: a Mac-rate stream is converted, a plain one passed on as it is
		AudioInputStream odd=new AudioInputStream(new java.io.ByteArrayInputStream(all),mono8,all.length);
		AudioInputStream host=HostSampleRate.forHost(odd);
		if(host.getFormat().getSampleRate()!=HostSampleRate.OUTPUT||host.getFormat().getSampleSizeInBits()!=16)throw new AssertionError("an 11127 Hz Clip stream must reach the host at 44.1 kHz, not "+host.getFormat());
		if(host.readAllBytes().length<all.length*3)throw new AssertionError("the converted Clip stream lost its samples");
		AudioInputStream plain=new AudioInputStream(new java.io.ByteArrayInputStream(all),new AudioFormat(22050,8,1,false,true),all.length);
		if(HostSampleRate.forHost(plain)!=plain)throw new AssertionError("a 22050 Hz stream needs no conversion");

		System.out.println("HostSampleRateTest OK");
	}
	private static byte[] filled(int n,int v){byte[] b=new byte[n];java.util.Arrays.fill(b,(byte)v);return b;}
	private static void putLE(byte[] b,int at,int v){b[at]=(byte)v;b[at+1]=(byte)(v>>8);}
}
