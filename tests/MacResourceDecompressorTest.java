import java.io.ByteArrayOutputStream;
import java.util.Arrays;

/**
 * 'dcmp' 0 streams built by hand for the codes the System 7.5 Finder's CODE resources use: the BSR/JMP-through-A5 runs
 * (extended code $01), words with variable-length deltas ($05), jump-table entries without extra entries ($00), and
 * literal runs whose length is a variable-length integer (tags $00 and $10); 'dcmp' 3 bit streams from a small encoder
 * here (the Desktop Patterns control panel's 'ppat's use it). Headless.
 */
public class MacResourceDecompressorTest {
	static int failures;
	static void check(boolean ok,String what){if(ok)System.out.println("  ok  "+what);else{failures++;System.out.println("  FAIL "+what);}}

	public static void main(String[] args) throws Exception {
		check(Arrays.equals(expand(0xfe,0x01,0x10,0x04,0x02,0xc1,0x00,0xff),
			words(0x6100,0x0010,0x4eed,0x0100, 0x6100,0x0008,0x4eed,0x0104, 0x6100,0x0000,0x4eed,0x0108)),
			"$FE $01: three BSR/JMP pairs, the A5 offset stepping by 4");
		check(Arrays.equals(expand(0xfe,0x01,0x10,0x00,0x01,0xc1,0x00,0xc2,0x00,0xff),
			words(0x6100,0x0010,0x4eed,0x0100, 0x6100,0x0008,0x4eed,0x0200)),
			"$FE $01 with a zero step reads every A5 offset");
		check(Arrays.equals(expand(0xfe,0x05,0xc1,0x00,0x02,0x10,0x7f,0xff),words(0x0100,0x0110,0x018f)),
			"$FE $05: words with variable-length deltas");
		check(Arrays.equals(expand(0xfe,0x00,0x05,0x00,0xff),words(0x3f3c,0x0005,0xa9f0)),
			"$FE $00 with no further entries: one MOVE.W #seg,-(SP) / _LoadSeg");
		byte[] literal=new byte[256];for(int i=0;i<literal.length;i++)literal[i]=(byte)(i*7+3);
		ByteArrayOutputStream s=new ByteArrayOutputStream();
		s.write(0x00);s.write(0xc0);s.write(0x80);s.write(literal,0,literal.length);s.write(0xff);
		check(Arrays.equals(expand(s.toByteArray()),literal),"tag $00: a 128-word literal whose length takes two bytes");
		s.reset();
		s.write(0x10);s.write(0xc0);s.write(0x80);s.write(literal,0,literal.length);s.write(0x23);s.write(0xff);
		byte[] twice=Arrays.copyOf(literal,512);System.arraycopy(literal,0,twice,256,256);
		check(Arrays.equals(expand(s.toByteArray()),twice),"tag $10: a long literal is remembered and repeated by tag $23");

		dcmp3();

		System.out.println(failures==0?"MacResourceDecompressorTest passed":failures+" failure(s)");
		if(failures!=0)System.exit(1);
	}

	static byte[] expand(int... body) throws Exception {byte[] b=new byte[body.length];for(int i=0;i<b.length;i++)b[i]=(byte)body[i];return expand(b);}
	/** Wraps the body in a type-8 compressed-resource header naming 'dcmp' 0; the expanded length is found by expanding once. */
	static byte[] expand(byte[] body) throws Exception {
		byte[] raw=MacResourceDecompressor.expandBody(0,body);
		byte[] data=new byte[18+body.length];
		data[0]=(byte)0xa8;data[1]=(byte)0x9f;data[2]='e';data[3]='r';data[5]=0x12;data[6]=0x08;data[7]=0x01;
		data[8]=(byte)(raw.length>>>24);data[9]=(byte)(raw.length>>>16);data[10]=(byte)(raw.length>>>8);data[11]=(byte)raw.length;
		System.arraycopy(body,0,data,18,body.length);
		byte[] out=MacResourceDecompressor.decompress(data);
		if(!Arrays.equals(out,raw))throw new AssertionError("header and headerless expansion differ");
		return out;
	}
	// ------------------------------------------------------------------ 'dcmp' 3

	/** 'dcmp' 3 streams made by the encoder below: literal runs (63 and shorter), long matches, distances of every tier. */
	static void dcmp3() throws Exception {
		byte[] data=new byte[26000];long seed=12345;
		for(int i=0;i<data.length;i++){seed=seed*6364136223846793005L+1442695040888963407L;data[i]=(byte)(seed>>>40);}
		java.util.function.BiConsumer<Integer,Integer> copy=(at,distance)->{for(int i=0;i<24;i++)data[at+i]=data[at+i-distance];};
		for(int[] c:new int[][]{{12,1},{30,2},{60,9},{150,40},{400,120},{900,700},{1650,1550},{3000,2500},{6000,5000},{12000,11000},{20000,19500}})copy.accept(c[0],c[1]);
		for(int i=0;i<1200;i++)data[4000+i]=data[3999];               // a run far longer than one length class
		byte[] stream=encode3(data);
		check(Arrays.equals(expand3(stream,data.length),data),"'dcmp' 3: "+data.length+" bytes from a "+stream.length+"-byte stream");
		byte[] small="ABCABCABCABCxyzABCxyz".getBytes("US-ASCII");
		check(Arrays.equals(expand3(encode3(small),small.length),small),"'dcmp' 3: short literal runs are followed by 3+ byte matches");
	}
	static byte[] expand3(byte[] stream,int length) throws Exception {
		byte[] data=new byte[18+stream.length];
		data[0]=(byte)0xa8;data[1]=(byte)0x9f;data[2]='e';data[3]='r';data[5]=0x12;data[6]=0x09;data[7]=0x01;
		data[8]=(byte)(length>>>24);data[9]=(byte)(length>>>16);data[10]=(byte)(length>>>8);data[11]=(byte)length;data[13]=3;
		System.arraycopy(stream,0,data,18,stream.length);
		return MacResourceDecompressor.decompress(data);
	}
	/** Greedy encoder for the format as MacResourceDecompressor.dcmp3 reads it. */
	static byte[] encode3(byte[] in){
		BitWriter w=new BitWriter();boolean literalAllowed=true;int pos=0,runStart=-1;
		java.util.Map<Integer,java.util.List<Integer>> seen=new java.util.HashMap<>();
		while(pos<in.length){
			int bestLength=0,bestDistance=0;
			if(pos+3<=in.length)for(int from:seen.getOrDefault(key(in,pos),java.util.List.of())){
				int n=0;while(pos+n<in.length&&n<2000&&in[from+n]==in[pos+n])n++;
				if(n>bestLength){bestLength=n;bestDistance=pos-from;}}
			if(bestLength>=3){
				if(runStart>=0){literalAllowed=flushRun(w,in,runStart,pos,literalAllowed);runStart=-1;}
				lengthCode(w,bestLength-(literalAllowed?2:3));distance(w,bestDistance,pos);literalAllowed=true;
				for(int i=0;i<bestLength;i++,pos++)remember(seen,in,pos);
			}else{
				if(runStart<0)runStart=pos;
				remember(seen,in,pos);pos++;
				if(pos-runStart==63){literalAllowed=flushRun(w,in,runStart,pos,literalAllowed);runStart=-1;}
			}
		}
		if(runStart>=0)flushRun(w,in,runStart,pos,literalAllowed);
		return w.bytes();
	}
	static int key(byte[] b,int i){return i+3>b.length?-1:(b[i]&0xff)<<16|(b[i+1]&0xff)<<8|(b[i+2]&0xff);}
	static void remember(java.util.Map<Integer,java.util.List<Integer>> seen,byte[] b,int i){
		int k=key(b,i);if(k<0)return;java.util.List<Integer> l=seen.computeIfAbsent(k,x->new java.util.ArrayList<>());l.add(0,i);if(l.size()>32)l.remove(32);}
	static boolean flushRun(BitWriter w,byte[] in,int from,int to,boolean literalAllowed){
		if(!literalAllowed)throw new AssertionError("a literal run right after a short one");
		int n=to-from;lengthCode(w,0);
		if(n==1)w.bits(0,1);
		else if(n<=3){w.bits(1,1);w.bits(n-2,2);}
		else if(n<=7){w.bits(1,1);w.bits(2,2);w.bits(n-4,2);}
		else{w.bits(1,1);w.bits(3,2);
			if(n<=15)w.bits(n-8,4);
			else if(n<=31){w.bits(8+(n-16)/4,4);w.bits((n-16)%4,2);}
			else{w.bits(12+(n-32)/8,4);w.bits((n-32)%8,3);}}
		for(int i=from;i<to;i++)w.bits(in[i]&0xff,8);
		return n>=63;
	}
	static void lengthCode(BitWriter w,int v){
		int[] first={0,2,5,11,19,27,59,123,251,507,1019};
		int c=0;while(c<10&&v>=first[c+1])c++;
		for(int i=0;i<c;i++)w.bits(1,1);if(c<10)w.bits(0,1);
		switch(c){
			case 0:w.bits(v,1);break;
			case 1:if(v==2)w.bits(0,1);else{w.bits(1,1);w.bits(v-3,1);}break;
			case 2:if(v<=6){w.bits(0,1);w.bits(v-5,1);}else{w.bits(1,1);w.bits(v-7,2);}break;
			default:w.bits(v-first[c],c<=4?3:c);
		}
	}
	static void distance(BitWriter w,int d,int pos){
		int[] tiers={10,20,40,80,160,672,1000,2688,5376,10752,21504,43008,70000,172032};
		int t=0;while(t<tiers.length&&pos>tiers[t])t++;
		int second=1+(1<<t),third=second+(1<<(t+2));
		if(d<second){w.bits(0,1);w.bits(d-1,t);return;}
		if(d<third){w.bits(2,2);w.bits(d-second,t+2);return;}
		int width=1;while(third+(1<<width)-1<pos)width++;
		if(t==7&&pos>=1645&&pos<=1664)width=11;
		w.bits(3,2);w.bits(d-third,Math.min(width,18));
	}
	static final class BitWriter {
		final ByteArrayOutputStream out=new ByteArrayOutputStream();int buffer,count;
		void bits(int v,int n){for(int i=n-1;i>=0;i--){buffer=buffer<<1|(v>>>i&1);if(++count==8){out.write(buffer);buffer=0;count=0;}}}
		byte[] bytes(){if(count>0){out.write(buffer<<(8-count));buffer=0;count=0;}return out.toByteArray();}
	}

	static byte[] words(int... w){byte[] b=new byte[w.length*2];for(int i=0;i<w.length;i++){b[2*i]=(byte)(w[i]>>8);b[2*i+1]=(byte)w[i];}return b;}
}
