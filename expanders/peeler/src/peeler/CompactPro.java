// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import hzexpand.MacEntry;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Compact Pro archives (.cpt): a catalog at the end (folders hold their children), each fork stored with Compact Pro's RLE
 * (0x81 0x82 n) alone or after its LZH stage (8 KiB window, three Huffman tables per block of 0x1FFF0 cost).
 */
final class CompactPro {
	private CompactPro(){}

	private static final int ENCRYPTED=0x0001,RSRC_LZH=0x0002,DATA_LZH=0x0004;
	private static final int WINDOW=8192,MASK=WINDOW-1,BLOCK_COST=0x1FFF0,MAX_CODE_LENGTH=15;

	static boolean detect(byte[] b){
		if(b.length<8||b[0]!=1||b[1]!=1)return false;
		long dir=Bytes.u32(b,4);
		return dir>=8&&dir<b.length;
	}

	interface Source { int next() throws PeelException; } // a byte, -1 at the end

	private static final class Memory implements Source {
		final byte[] b;int pos;final int end;
		Memory(byte[] b,int off,int len){this.b=b;pos=off;end=off+len;}
		public int next(){return pos<end?b[pos++]&0xff:-1;}
	}

	/** MSB-first bits pulled a byte at a time. */
	private static final class Bits {
		final Source src;int acc,fill;long bytesRead;boolean eof;
		Bits(Source src){this.src=src;}
		void refill(int need) throws PeelException {
			while(fill<need&&!eof){
				int v=src.next();if(v<0){eof=true;return;}
				acc|=(v&0xff)<<(24-fill);fill+=8;bytesRead++;
			}
		}
		int get(int n) throws PeelException {
			if(n<=0)return 0;
			refill(n);
			int v=acc>>>(32-n);
			if(fill<n){acc=0;fill=0;return v;}
			acc<<=n;fill-=n;
			return v;
		}
		boolean avail(int n) throws PeelException {refill(n);return fill>=n;}
		void align(){int discard=fill&7;if(discard>0){acc<<=discard;fill-=discard;}}
		void skip(int n) throws PeelException {while(n>0){int t=Math.min(n,25);get(t);n-=t;}}
	}

	private static final class Tree {
		final int[] zero=new int[2048],one=new int[2048],sym=new int[2048];int used,root;
		int alloc(){if(used>=2048)return -1;int i=used++;zero[i]=one[i]=-1;sym[i]=-1;return i;}
		boolean build(int[] lengths,int n){
			used=0;root=alloc();int code=0;
			for(int len=1;len<=MAX_CODE_LENGTH;len++){
				for(int s=0;s<n;s++){
					if(lengths[s]!=len)continue;
					int node=root;
					for(int bp=len-1;bp>=0;bp--){
						boolean bit=((code>>>bp)&1)!=0;
						int child=bit?one[node]:zero[node];
						if(child<0){child=alloc();if(child<0)return false;if(bit)one[node]=child;else zero[node]=child;}
						node=child;
					}
					sym[node]=s;code++;
				}
				code<<=1;
			}
			return true;
		}
		int decode(Bits b) throws PeelException {
			int node=root;
			for(;;){
				if(sym[node]>=0)return sym[node];
				if(!b.avail(1))return -1;
				int next=b.get(1)!=0?one[node]:zero[node];
				if(next<0)return -1;
				node=next;
			}
		}
	}

	private static final class Lzh implements Source {
		final Bits bits;final Tree lit=new Tree(),len=new Tree(),off=new Tree();boolean tables;
		final byte[] win=new byte[WINDOW];long wpos;int cost;long blockStart;long matchSrc;int matchLeft;
		Lzh(Source src){bits=new Bits(src);}
		boolean table(Tree t,int n) throws PeelException {
			if(!bits.avail(8))return false;
			int count=bits.get(8);
			if(count*2>n)return false;
			int[] lengths=new int[n];
			for(int i=0;i<count;i++){if(!bits.avail(8))return false;int v=bits.get(8);lengths[2*i]=v>>>4;lengths[2*i+1]=v&15;}
			return t.build(lengths,n);
		}
		public int next() throws PeelException {
			if(matchLeft>0){byte b=win[(int)(matchSrc&MASK)];win[(int)(wpos&MASK)]=b;wpos++;matchSrc++;matchLeft--;return b&0xff;}
			for(;;){
				if(tables&&cost>=BLOCK_COST){
					bits.align();
					long consumed=bits.bytesRead-blockStart;
					bits.skip((consumed&1)!=0?24:16);
					tables=false;
				}
				if(!tables){
					if(!bits.avail(8))return -1;
					if(!table(lit,256)||!table(len,64)||!table(off,128))return -1;
					tables=true;cost=0;blockStart=bits.bytesRead;
				}
				if(!bits.avail(1))return -1;
				if(bits.get(1)!=0){
					int s=lit.decode(bits);if(s<0)return -1;
					win[(int)(wpos&MASK)]=(byte)s;wpos++;cost+=2;
					return s;
				}
				int length=len.decode(bits);if(length<0)return -1;
				int high=off.decode(bits);if(high<0)return -1;
				if(!bits.avail(6))return -1;
				int offset=high<<6|bits.get(6);
				if(length==0)return -1;
				cost+=3;
				long from=wpos-offset;
				byte first=win[(int)(from&MASK)];
				win[(int)(wpos&MASK)]=first;wpos++;
				if(length>1){matchSrc=from+1;matchLeft=length-1;}
				return first&0xff;
			}
		}
	}

	/** Compact Pro's RLE: 0x81 0x82 n repeats the previous byte (n counts it), 0x81 0x82 0 is "0x81 0x82", 0x81 0x81 escapes. */
	private static byte[] rle(Source src,int raw) throws PeelException {
		ByteArrayOutputStream out=new ByteArrayOutputStream(Math.max(16,raw));
		int prev=0,runLeft=0;boolean escapePending=false;
		while(out.size()<raw){
			if(runLeft>0){runLeft--;out.write(prev);continue;}
			int v;
			if(escapePending){v=0x81;escapePending=false;}
			else{v=src.next();if(v<0)break;}
			if(v!=0x81){prev=v;out.write(v);continue;}
			int next=src.next();if(next<0)break;
			if(next==0x82){
				int count=src.next();if(count<0)break;
				if(count==0){out.write(0x81);prev=0x82;runLeft=1;}
				else{out.write(prev);runLeft=count>=2?count-2:0;}
			}else if(next==0x81){out.write(0x81);prev=0x81;escapePending=true;}
			else{out.write(0x81);prev=next;runLeft=1;}
		}
		byte[] r=out.toByteArray();
		return r.length>raw?java.util.Arrays.copyOf(r,raw):r;
	}

	private static final class Item {
		List<byte[]> path;int offset,type,creator,finderFlags,flags;long created,modified;int rsrcRaw,dataRaw,rsrcPacked,dataPacked;
	}

	static List<MacEntry> extract(byte[] b) throws PeelException {
		if(!detect(b))throw new PeelException("Compact Pro: not a Compact Pro archive");
		List<MacEntry> out=new ArrayList<MacEntry>();
		try{
			int dir=(int)Bytes.u32(b,4);
			if(dir+7>b.length)throw new PeelException("Compact Pro: damaged catalog");
			int total=Bytes.u16(b,dir+4),commentLength=b[dir+6]&0xff;
			int[] cursor={dir+7+commentLength};
			List<Item> items=new ArrayList<Item>();
			walk(b,cursor,total,new ArrayList<byte[]>(),items,out,0);
			// files after their folders: the catalog lists them in order already, folders were added while walking
			for(Item it:items){
				if((it.flags&ENCRYPTED)!=0)throw new EncryptedException();
				MacEntry e=new MacEntry();e.path.addAll(it.path);
				e.type=it.type;e.creator=it.creator;e.finderFlags=it.finderFlags;e.created=it.created;e.modified=it.modified;
				long rsrcAt=it.offset&0xffffffffL,dataAt=rsrcAt+(it.rsrcPacked&0xffffffffL);
				if(rsrcAt+(it.rsrcPacked&0xffffffffL)>b.length||dataAt+(it.dataPacked&0xffffffffL)>b.length)throw new PeelException("Compact Pro: fork data extends past the archive's end");
				if(it.rsrcRaw>0)e.rsrc=fork(b,(int)rsrcAt,it.rsrcPacked,it.rsrcRaw,(it.flags&RSRC_LZH)!=0);
				if(it.dataRaw>0)e.data=fork(b,(int)dataAt,it.dataPacked,it.dataRaw,(it.flags&DATA_LZH)!=0);
				out.add(e);
			}
		}catch(ArrayIndexOutOfBoundsException|NegativeArraySizeException e){
			throw new PeelException("Compact Pro: damaged archive");
		}
		return out;
	}
	private static byte[] fork(byte[] b,int at,int packed,int raw,boolean lzh) throws PeelException {
		if(raw<0)throw new PeelException("Compact Pro: fork too long");
		Source memory=new Memory(b,at,packed);
		return rle(lzh?new Lzh(memory):memory,raw);
	}
	private static void walk(byte[] b,int[] cursor,int remaining,List<byte[]> parent,List<Item> items,List<MacEntry> folders,int depth) throws PeelException {
		if(depth>64)throw new PeelException("Compact Pro: damaged catalog");
		while(remaining>0){
			int c=cursor[0];
			if(c>=b.length)throw new PeelException("Compact Pro: damaged catalog");
			int flag=b[c]&0xff,nameLength=flag&0x7F;boolean folder=(flag&0x80)!=0;
			if(c+1+nameLength>b.length)throw new PeelException("Compact Pro: damaged catalog");
			byte[] name=Bytes.copy(b,c+1,nameLength);
			c+=1+nameLength;
			List<byte[]> path=new ArrayList<byte[]>(parent);path.add(name);
			if(folder){
				int children=Bytes.u16(b,c);c+=2;cursor[0]=c;
				MacEntry f=new MacEntry(parent,name);f.folder=true;folders.add(f);
				walk(b,cursor,children,path,items,folders,depth+1);
				remaining-=children+1;
				continue;
			}
			if(c+45>b.length)throw new PeelException("Compact Pro: damaged catalog");
			Item it=new Item();it.path=path;
			it.offset=Bytes.s32(b,c+1);it.type=Bytes.s32(b,c+5);it.creator=Bytes.s32(b,c+9);
			it.created=Bytes.u32(b,c+13);it.modified=Bytes.u32(b,c+17);it.finderFlags=Bytes.u16(b,c+21);
			it.flags=Bytes.u16(b,c+27);
			it.rsrcRaw=Bytes.s32(b,c+29);it.dataRaw=Bytes.s32(b,c+33);it.rsrcPacked=Bytes.s32(b,c+37);it.dataPacked=Bytes.s32(b,c+41);
			items.add(it);
			cursor[0]=c+45;
			remaining--;
		}
	}
}
