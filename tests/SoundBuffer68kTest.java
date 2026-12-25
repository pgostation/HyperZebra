/**
 * The compact Mac's sound buffer (SoundBase) as a DAC (SoundBuffer68k): MacinTalk 1's .SPEECH driver writes its speech
 * there, one sample in the high byte of each of 370 words - words 250-369, wrap, 0-119, then 120-369 after each tick, and
 * in its 2x mode each pair back to front (word w+1, then w). The samples must come out in buffer order, a pair written
 * back to front included (also the first pair of a stream: its first slot was read a whole buffer late on every pass), only
 * while VIA1 port B bit 7 is clear, and never for a program that only writes one value or clears the buffer to another -
 * such a program must not be paced. The output side removes the DC level (AC coupling) and ends after the stream stops.
 * A BlockMove into the region reaches the device too. No VM, no audio line: the FIFO is read directly.
 */
public class SoundBuffer68kTest {
	static final int W=SoundBuffer68k.WORDS;

	public static void main(String[] args) throws Exception {
		byte[] raw=new byte[0x1000];int base=0x100;
		SoundBuffer68k sb=new SoundBuffer68k(raw,base,null);
		java.util.Random random=new java.util.Random(7);

		// sound off (the state the ROM leaves): nothing reaches the FIFO
		sb.setPorts(0x80,7);
		for(int i=0;i<3*W;i++)write(raw,base,sb,i%W,0x80+random.nextInt(60)-30);
		check(sb.backlog()==0&&!sb.streaming(),"samples written with the sound off were played");

		// sound on, MacinTalk's order: 250-369, 0-119, 120-369, 0-119, ... comes out as written
		sb=new SoundBuffer68k(raw,base,null);sb.setPorts(0x00,7);
		java.util.List<Integer> want=new java.util.ArrayList<Integer>();
		int slot=250;
		for(int n=0;n<5*W;n++){int u=0x80+(int)(60*Math.sin(n*0.07))+random.nextInt(5);write(raw,base,sb,slot,u);want.add(u);slot=(slot+1)%W;}
		java.util.List<Integer> got=drain(sb);
		check(got.equals(want.subList(want.size()-got.size(),want.size()))&&got.size()>=want.size()-1,"in-order writes came out as "+got.size()+" samples, not the "+want.size()+" written, in order");

		// pairs back to front from the very first write (MacinTalk's 2x path starts with word 251, then 250)
		sb=new SoundBuffer68k(raw,base,null);sb.setPorts(0x00,7);
		want.clear();int[] values=new int[4*W];
		for(int n=0;n<values.length;n++)values[n]=0x80+(int)(50*Math.sin(n*0.11))+(n&1);
		for(int n=0;n<values.length;n+=2){int w=(250+n)%W;write(raw,base,sb,(w+1)%W,values[n+1]);write(raw,base,sb,w,values[n]);}
		for(int v:values)want.add(v);
		got=drain(sb);
		check(got.size()>=values.length-2&&got.equals(want.subList(want.size()-got.size(),want.size())),"pairs written back to front came out of order: "+firstDifference(got,want));

		// a game that writes silence every loop, then clears the buffer to 0 and keeps it there: never a stream
		sb=new SoundBuffer68k(raw,base,null);sb.setPorts(0x00,7);
		for(int pass=0;pass<50;pass++)for(int w=0;w<W;w++)write(raw,base,sb,w,0x80);
		for(int pass=0;pass<50;pass++)for(int w=0;w<W;w++)write(raw,base,sb,w,0);
		check(sb.backlog()==0&&!sb.streaming(),"silence and a clear to another value started a stream ("+sb.backlog()+" samples)");
		check(!sb.pace(),"silence counted as sound for the throttle");
		// the low bytes (the disk motor's PWM) are not samples
		for(int w=0;w<W;w++){raw[base+2*w+1]=(byte)random.nextInt();sb.written(2*w+1);}
		check(sb.backlog()==0,"writes to the low bytes were played");

		// a stream ends after half a second of one value; the samples before it stay
		sb=new SoundBuffer68k(raw,base,null);sb.setPorts(0x00,7);
		for(int n=0;n<W;n++)write(raw,base,sb,n,0x80+(n&8));
		check(sb.streaming(),"a square wave did not start a stream");
		for(int n=0;n<SoundBuffer68k.QUIET_SAMPLES+3*W;n++)write(raw,base,sb,n%W,0x80);
		check(!sb.streaming(),"the stream did not end after "+SoundBuffer68k.QUIET_SAMPLES+" samples of one value");
		int kept=drain(sb).size();
		check(kept>=W-10+SoundBuffer68k.QUIET_SAMPLES-2&&kept<=W+SoundBuffer68k.QUIET_SAMPLES+1,"the stream kept "+kept+" samples");
		check(sb.pace(),"a stream that made samples did not count as activity");
		// turning the sound off ends a stream at once
		for(int n=0;n<W;n++)write(raw,base,sb,n,0x80+(n&8));
		check(sb.streaming(),"a new square wave did not start a stream");
		sb.setPorts(0x80,7);
		check(!sb.streaming(),"turning the sound off did not end the stream");

		// the output: buffers a cushion, removes the DC level, and ends after the stream stops
		sb=new SoundBuffer68k(raw,base,null);sb.setPorts(0x00,7);
		SoundMixer68k.Source out=sb.newOutput(0x80);
		short[] l=new short[256];
		check(out.fill(l,l)==256&&l[255]==0,"the output did not wait for a cushion with silence");
		for(int n=0;n<8*W;n++)write(raw,base,sb,(250+n)%W,0xc0+((n/20&1)==0?20:-20)); // a square wave around a DC offset of +64
		int frames=0,peak=0;long sum=0;
		while(sb.backlog()>0&&frames<10*W){int k=out.fill(l,l);check(k>0,"the output ended with samples left");for(int i=0;i<k;i++){if(frames+i>=3*W){peak=Math.max(peak,Math.abs(l[i]));sum+=l[i];}}frames+=k;}
		check(peak>3000&&peak<20*256*2+512,"the output's level is "+peak);
		check(Math.abs(sum/(double)(frames-3*W))<300,"the DC offset was not removed: mean "+sum/(double)(frames-3*W));
		// the writer stops: once pace() sees it, the rest plays out and the voice ends
		long until=System.nanoTime()+300_000_000L;while(System.nanoTime()<until&&sb.streaming()){sb.pace();Thread.sleep(20);}
		check(!sb.streaming(),"the stream did not end after the writer stopped");
		int tail=0,k;while((k=out.fill(l,l))>0&&tail<SoundBuffer68k.RATE)tail+=k;
		check(k==0,"the output did not end after its stream");

		// a BlockMove into a mapped device region reaches the device byte by byte
		M68kMemory memory=new M68kMemory(0x1000000,0x100000);
		final java.util.List<Integer> deviceWrites=new java.util.ArrayList<Integer>();
		memory.mapIo(0x4000,0x100,new M68kMemory.IoDevice(){@Override public int read(int o){return 0;}@Override public void write(int o,int v){deviceWrites.add(o<<8|v);}});
		for(int i=0;i<8;i++)memory.writeByte(0x3000+i,0x40+i);
		deviceWrites.clear();
		memory.copy(0x3000,0x40fc,8);
		check(deviceWrites.equals(java.util.Arrays.asList(0xfc40,0xfd41,0xfe42,0xff43)),"BlockMove into the device region gave "+deviceWrites);

		System.out.println("Sound buffer DAC test passed.");
	}

	static void write(byte[] raw,int base,SoundBuffer68k sb,int word,int value){raw[base+2*word]=(byte)value;sb.written(2*word);}
	static java.util.List<Integer> drain(SoundBuffer68k sb){java.util.List<Integer> out=new java.util.ArrayList<Integer>();int u;while((u=sb.take())>=0)out.add(u);return out;}
	static String firstDifference(java.util.List<Integer> got,java.util.List<Integer> want){
		int off=want.size()-got.size();
		for(int i=0;i<got.size();i++)if(!got.get(i).equals(want.get(i+off)))return "sample "+i+" is "+got.get(i)+", not "+want.get(i+off)+" ("+got.size()+" of "+want.size()+")";
		return got.size()+" of "+want.size()+" samples";
	}
	static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
