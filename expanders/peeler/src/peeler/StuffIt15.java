// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

/**
 * StuffIt method 15 ("Arsenic"): adaptive arithmetic coding of blocks that are undone by zero-run expansion, move-to-front,
 * the inverse Burrows-Wheeler transform, bzip2's randomization and a final run-length expansion.
 */
final class StuffIt15 {
	private StuffIt15(){}

	private static final int PRECISION=26,ONE=1<<(PRECISION-1),HALF=1<<(PRECISION-2);
	private static final int[] RAND={
		0xEE,0x56,0xF8,0xC3,0x9D,0x9F,0xAE,0x2C,0xAD,0xCD,0x24,0x9D,0xA6,0x101,0x18,0xB9,
		0xA1,0x82,0x75,0xE9,0x9F,0x55,0x66,0x6A,0x86,0x71,0xDC,0x84,0x56,0x96,0x56,0xA1,
		0x84,0x78,0xB7,0x32,0x6A,0x03,0xE3,0x02,0x11,0x101,0x08,0x44,0x83,0x100,0x43,0xE3,
		0x1C,0xF0,0x86,0x6A,0x6B,0x0F,0x03,0x2D,0x86,0x17,0x7B,0x10,0xF6,0x80,0x78,0x7A,
		0xA1,0xE1,0xEF,0x8C,0xF6,0x87,0x4B,0xA7,0xE2,0x77,0xFA,0xB8,0x81,0xEE,0x77,0xC0,
		0x9D,0x29,0x20,0x27,0x71,0x12,0xE0,0x6B,0xD1,0x7C,0x0A,0x89,0x7D,0x87,0xC4,0x101,
		0xC1,0x31,0xAF,0x38,0x03,0x68,0x1B,0x76,0x79,0x3F,0xDB,0xC7,0x1B,0x36,0x7B,0xE2,
		0x63,0x81,0xEE,0x0C,0x63,0x8B,0x78,0x38,0x97,0x9B,0xD7,0x8F,0xDD,0xF2,0xA3,0x77,
		0x8C,0xC3,0x39,0x20,0xB3,0x12,0x11,0x0E,0x17,0x42,0x80,0x2C,0xC4,0x92,0x59,0xC8,
		0xDB,0x40,0x76,0x64,0xB4,0x55,0x1A,0x9E,0xFE,0x5F,0x06,0x3C,0x41,0xEF,0xD4,0xAA,
		0x98,0x29,0xCD,0x1F,0x02,0xA8,0x87,0xD2,0xA0,0x93,0x98,0xEF,0x0C,0x43,0xED,0x9D,
		0xC2,0xEB,0x81,0xE9,0x64,0x23,0x68,0x1E,0x25,0x57,0xDE,0x9A,0xCF,0x7F,0xE5,0xBA,
		0x41,0xEA,0xEA,0x36,0x1A,0x28,0x79,0x20,0x5E,0x18,0x4E,0x7C,0x8E,0x58,0x7A,0xEF,
		0x91,0x02,0x93,0xBB,0x56,0xA1,0x49,0x1B,0x79,0x92,0xF3,0x58,0x4F,0x52,0x9C,0x02,
		0x77,0xAF,0x2A,0x8F,0x49,0xD0,0x99,0x4D,0x98,0x101,0x60,0x93,0x100,0x75,0x31,0xCE,
		0x49,0x20,0x56,0x57,0xE2,0xF5,0x26,0x2B,0x8A,0xBF,0xDE,0xD0,0x83,0x34,0xF4,0x17};
	private static final int[] GROUP_LO={2,4,8,16,32,64,128},GROUP_HI={3,7,15,31,63,127,255},GROUP_STEP={8,4,4,4,2,2,1};

	/** Adaptive frequencies, halved when the total passes the ceiling. */
	private static final class Model {
		final int count,base,step,ceiling;int total;final int[] freq;
		Model(int lo,int hi,int step,int ceiling){count=hi-lo+1;base=lo;this.step=step;this.ceiling=ceiling;freq=new int[count];reset();}
		void reset(){total=count*step;java.util.Arrays.fill(freq,step);}
		void bump(int i){
			freq[i]+=step;total+=step;
			if(total>ceiling){total=0;for(int k=0;k<count;k++){freq[k]=(freq[k]+1)>>1;total+=freq[k];}}
		}
	}

	private final static class State {
		final byte[] src;final int end;int pos;int window,avail;
		int range,code;
		Model primary,selector;final Model[] groups=new Model[7];
		int blockExp,capacity;byte[] block;int[] lf;int blockLength,origin;
		int outPos,bwtIndex;boolean randomized;int randIndex,randNext;
		int rlePrev,rleStreak,rleRepeat;boolean eos;
		State(byte[] src,int off,int len){this.src=src;pos=off;end=off+len;}

		int read(int n) throws PeelException {
			if(n>avail){
				while(avail<=24&&pos<end){window|=(src[pos++]&0xff)<<(24-avail);avail+=8;}
				if(n>avail)throw new PeelException("StuffIt 15: the compressed data ended early");
			}
			int v=window>>>(32-n);window<<=n;avail-=n;
			return v;
		}
		int readLong(int n) throws PeelException {
			if(n<=25)return read(n);
			int hi=read(25),lo=read(n-25);
			return hi<<(n-25)|lo;
		}
		int symbol(Model m) throws PeelException {
			if(m.total==0)throw new PeelException("StuffIt 15: damaged data");
			int scale=range/m.total;
			if(scale==0)throw new PeelException("StuffIt 15: damaged data");
			int target=code/scale,cum=0,k;
			for(k=0;k<m.count-1;k++){if(cum+m.freq[k]>target)break;cum+=m.freq[k];}
			int lo=cum,hi=cum+m.freq[k],w=m.freq[k],baseOff=scale*lo;
			code-=baseOff;
			if(hi==m.total)range-=baseOff;else range=w*scale;
			while(range<=HALF){range<<=1;code=code<<1|read(1);}
			m.bump(k);
			return m.base+k;
		}
		int field(Model m,int n) throws PeelException {int v=0;for(int i=0;i<n;i++)if(symbol(m)!=0)v|=1<<i;return v;}

		void header() throws PeelException {
			range=ONE;code=readLong(PRECISION);
			primary=new Model(0,1,1,256);
			if(field(primary,8)!='A'||field(primary,8)!='s')throw new PeelException("StuffIt 15: invalid signature");
			blockExp=field(primary,4);
			capacity=1<<(blockExp+9);
			eos=symbol(primary)!=0;
			block=new byte[capacity];lf=new int[capacity];
		}
		void decodeBlock() throws PeelException {
			selector=new Model(0,10,8,1024);
			for(int g=0;g<7;g++)groups[g]=new Model(GROUP_LO[g],GROUP_HI[g],GROUP_STEP[g],1024);
			byte[] mtf=new byte[256];for(int i=0;i<256;i++)mtf[i]=(byte)i;
			randomized=symbol(primary)!=0;
			origin=field(primary,blockExp+9);
			blockLength=0;
			int sel=symbol(selector);
			while(sel!=10){
				if(sel<2){
					int total=0,bit=0,tok=sel;
					do{total+=(tok+1)<<bit;bit++;tok=symbol(selector);}while(tok<2);
					if(blockLength+total>capacity||total<0)throw new PeelException("StuffIt 15: block overflow");
					byte fill=mtf[0];
					java.util.Arrays.fill(block,blockLength,blockLength+total,fill);
					blockLength+=total;
					sel=tok;
					continue;
				}
				int index=sel==2?1:symbol(groups[sel-3]);
				if(blockLength>=capacity)throw new PeelException("StuffIt 15: block overflow");
				byte v=mtf[index];System.arraycopy(mtf,0,mtf,1,index);mtf[0]=v;
				block[blockLength++]=v;
				sel=symbol(selector);
			}
			if(blockLength>0&&origin>=blockLength)throw new PeelException("StuffIt 15: damaged block");
			selector.reset();for(Model g:groups)g.reset();
			if(symbol(primary)!=0){field(primary,32);eos=true;} // the stream's end: its CRC follows
			if(blockLength>0){
				int[] freq=new int[256],base=new int[256];
				for(int i=0;i<blockLength;i++)freq[block[i]&0xff]++;
				for(int c=0,acc=0;c<256;c++){base[c]=acc;acc+=freq[c];}
				for(int i=0;i<blockLength;i++)lf[base[block[i]&0xff]++]=i;
			}
			outPos=0;bwtIndex=origin;randIndex=0;randNext=RAND[0];rlePrev=0;rleStreak=0;rleRepeat=0;
		}
		int bwtByte() throws PeelException {
			bwtIndex=lf[bwtIndex];
			if(bwtIndex<0||bwtIndex>=blockLength)throw new PeelException("StuffIt 15: damaged block");
			int b=block[bwtIndex]&0xff;
			if(randomized&&randNext==outPos){b^=1;randIndex=(randIndex+1)&0xff;randNext+=RAND[randIndex];}
			outPos++;
			return b;
		}
		int next() throws PeelException {
			for(;;){
				if(rleRepeat>0){rleRepeat--;return rlePrev;}
				if(outPos>=blockLength){
					if(eos)throw new PeelException("StuffIt 15: the compressed data ended early");
					decodeBlock();
					continue;
				}
				int b=bwtByte();
				if(rleStreak==4){rleStreak=0;if(b>0){rleRepeat=b-1;return rlePrev;}continue;}
				if(b!=rlePrev){rlePrev=b;rleStreak=1;}else rleStreak++;
				return b;
			}
		}
	}

	static byte[] decode(byte[] src,int off,int len,int raw) throws PeelException {
		byte[] out=new byte[raw];
		if(raw==0)return out;
		State s=new State(src,off,len);
		s.header();
		for(int i=0;i<raw;i++)out[i]=(byte)s.next();
		return out;
	}
}
