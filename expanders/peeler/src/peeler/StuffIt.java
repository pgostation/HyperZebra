// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import hzexpand.MacEntry;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * StuffIt archives (.sit, .sea): the classic layout of StuffIt 1.5-4.5 (sequential 112-byte headers, folders as start/end
 * markers) and StuffIt 5's (linked entries under an 80-byte text magic). Methods 0 (stored), 1 (RLE90), 2 (LZW), 3 (Huffman),
 * 5 (LZAH), 13 (LZSS + Huffman) and 15 (Arsenic, BWT); 8 (MW) and password-protected (encrypted) entries are reported
 * unsupported ({@link EncryptedException}).
 */
final class StuffIt {
	private StuffIt(){}

	private static final String[] CLASSIC_SIGNATURES={"SIT!","ST46","ST50","ST60","ST65","STin","STi2","STi3","STi4"};
	private static final String SIT5_A="StuffIt (c)1997-",SIT5_B=" Aladdin Systems, Inc., http://www.aladdinsys.com/StuffIt/";
	private static final int MAX_FILES=65536;

	static int findClassic(byte[] b){
		if(b.length<22)return -1;
		for(int o=0;o+14<=b.length;o++){
			if(b[o+10]!='r'||b[o+11]!='L'||b[o+12]!='a'||b[o+13]!='u')continue;
			for(String s:CLASSIC_SIGNATURES)if(Bytes.matches(b,o,s))return o;
		}
		return -1;
	}
	static int findSit5(byte[] b){
		for(int o=0;o+80<=b.length;o++)if(b[o]=='S'&&Bytes.matches(b,o,SIT5_A)&&Bytes.matches(b,o+20,SIT5_B))return o;
		return -1;
	}
	static boolean detect(byte[] b){return findClassic(b)>=0||findSit5(b)>=0;}
	/** Only at the very start (inside a wrapper: the archive itself, not a program that carries one). */
	static boolean detectAtStart(byte[] b){
		if(b.length>=22)for(String s:CLASSIC_SIGNATURES)if(Bytes.matches(b,0,s)&&Bytes.matches(b,10,"rLau"))return true;
		return b.length>=80&&Bytes.matches(b,0,SIT5_A)&&Bytes.matches(b,20,SIT5_B);
	}

	/** One fork to decompress. */
	private static final class Fork {
		int raw,packed,crc,method;int offset;boolean encrypted;
		Fork(int raw,int packed,int crc,int method,int offset){this.raw=raw;this.packed=packed;this.crc=crc;this.method=method;this.offset=offset;}
	}

	static List<MacEntry> extract(byte[] b) throws PeelException {
		int classic=findClassic(b),sit5=findSit5(b);
		List<MacEntry> out=new ArrayList<MacEntry>();
		try{
			if(classic>=0&&(sit5<0||classic<=sit5))classic(b,classic,out);
			else if(sit5>=0)sit5(b,sit5,out);
			else throw new PeelException("StuffIt: no StuffIt signature found");
		}catch(ArrayIndexOutOfBoundsException|NegativeArraySizeException e){
			throw new PeelException("StuffIt: damaged archive");
		}
		return out;
	}

	// ------------------------------------------------------------------ classic

	private static final int ENCRYPTED=0x80,CONTAINS_ENCRYPTED=0x10;
	private static void classic(byte[] blob,int base,List<MacEntry> out) throws PeelException {
		int avail=blob.length-base;
		if(avail<22)throw new PeelException("StuffIt: archive too small");
		int fileCount=Bytes.u16(blob,base+4);
		int cursor=22,done=0;
		List<byte[]> dirs=new ArrayList<byte[]>();
		while(done<fileCount){
			if(cursor+112>avail)break;
			int h=base+cursor;
			int rm=blob[h]&0xff,dm=blob[h+1]&0xff;
			int rmBase=rm&~(ENCRYPTED|CONTAINS_ENCRYPTED),dmBase=dm&~(ENCRYPTED|CONTAINS_ENCRYPTED); // a folder's markers say whether it holds encrypted items
			if(rmBase==0x20||dmBase==0x20){ // folder start: its own header has the folder's name and Finder info
				int nameLength=Math.min(blob[h+2]&0xff,63);
				byte[] name=Bytes.copy(blob,h+3,nameLength);
				MacEntry folder=new MacEntry(dirs,name);folder.folder=true;
				folder.finderFlags=Bytes.u16(blob,h+74);
				folder.created=Bytes.u32(blob,h+76);folder.modified=Bytes.u32(blob,h+80);
				out.add(folder);
				if(dirs.size()<64)dirs.add(name);
				cursor+=112;
				continue;
			}
			if(rmBase==0x21||dmBase==0x21){
				if(!dirs.isEmpty())dirs.remove(dirs.size()-1);
				cursor+=112;
				if(dirs.isEmpty())done++;
				continue;
			}
			// 0x80: the fork is encrypted (not supported); other high bits (StuffIt sets 0x40 on some text files) leave the method in the low nibble
			int nameLength=Math.min(blob[h+2]&0xff,63);
			MacEntry e=new MacEntry(dirs,Bytes.copy(blob,h+3,nameLength));
			e.type=Bytes.s32(blob,h+66);e.creator=Bytes.s32(blob,h+70);e.finderFlags=Bytes.u16(blob,h+74);
			e.created=Bytes.u32(blob,h+76);e.modified=Bytes.u32(blob,h+80);
			long rulen=Bytes.u32(blob,h+84),dulen=Bytes.u32(blob,h+88),rclen=Bytes.u32(blob,h+92),dclen=Bytes.u32(blob,h+96);
			int rcrc=Bytes.u16(blob,h+100),dcrc=Bytes.u16(blob,h+102);
			long rsrcAt=(long)h+112,dataAt=rsrcAt+rclen;
			if(dataAt+dclen>blob.length||rulen>0x7fffffffL||dulen>0x7fffffffL)throw new PeelException("StuffIt: fork data extends past the archive's end");
			if(rulen>0){Fork f=new Fork((int)rulen,(int)rclen,rcrc,rm&0x0F,(int)rsrcAt);f.encrypted=(rm&ENCRYPTED)!=0;e.rsrc=decompress(blob,f);}
			if(dulen>0){Fork f=new Fork((int)dulen,(int)dclen,dcrc,dm&0x0F,(int)dataAt);f.encrypted=(dm&ENCRYPTED)!=0;e.data=decompress(blob,f);}
			add(out,e);
			cursor=(int)(dataAt-base+dclen);
			if(dirs.isEmpty())done++;
		}
	}
	private static void add(List<MacEntry> out,MacEntry e) throws PeelException {
		if(out.size()>=MAX_FILES)throw new PeelException("StuffIt: too many files in the archive");
		out.add(e);
	}

	// ------------------------------------------------------------------ StuffIt 5

	private static void sit5(byte[] blob,int base,List<MacEntry> out) throws PeelException {
		int avail=blob.length-base;
		if(avail<100)throw new PeelException("StuffIt 5: archive too small");
		int remaining=Bytes.u16(blob,base+92);
		long cursor=Bytes.u32(blob,base+94);
		Map<Long,List<byte[]>> dirs=new HashMap<Long,List<byte[]>>();
		while(remaining>0&&cursor!=0&&cursor+48<=avail){
			int h1=(int)(base+cursor);
			if(Bytes.s32(blob,h1)!=0xA5A5A5A5)throw new PeelException("StuffIt 5: invalid entry at offset "+cursor);
			int version=blob[h1+4]&0xff;
			int h1Length=Bytes.u16(blob,h1+6);
			if(cursor+h1Length>avail)throw new PeelException("StuffIt 5: header past the archive's end");
			byte[] check=Bytes.copy(blob,h1,h1Length);check[32]=check[33]=0;
			if(Bytes.crcIbm(0,check,0,check.length)!=Bytes.u16(blob,h1+32))throw new PeelException("StuffIt 5: header CRC mismatch at offset "+cursor);
			long h2=cursor+h1Length;
			int flags=blob[h1+9]&0xff;
			long created=Bytes.u32(blob,h1+10),modified=Bytes.u32(blob,h1+14);
			long parent=Bytes.u32(blob,h1+26);
			int nameLength=Bytes.u16(blob,h1+30);
			long dRaw=Bytes.u32(blob,h1+34),dPacked=Bytes.u32(blob,h1+38);int dCrc=Bytes.u16(blob,h1+42);
			boolean encrypted=(flags&0x20)!=0;
			// a file's data method and key length are at 46 and 47, its key bytes (encrypted) before the name
			int nameAt=48+((flags&0x40)==0?blob[h1+47]&0xff:0);
			int copy=(int)Math.min(Math.min(nameLength,255),avail-cursor-nameAt);
			byte[] name=Bytes.copy(blob,h1+nameAt,Math.max(0,copy));
			if(dRaw==0xFFFFFFFFL){ // a folder's end marker (and other special entries): no second header
				if((flags&0x40)!=0)remaining++;
				cursor=h2;
				continue;
			}
			if(h2+32>avail)throw new PeelException("StuffIt 5: second header past the archive's end");
			int p2=(int)(base+h2);
			int flags2=Bytes.u16(blob,p2);
			int type=Bytes.s32(blob,p2+4),creator=Bytes.s32(blob,p2+8),finderFlags=Bytes.u16(blob,p2+12);
			boolean rsrcPresent=(flags2&0x01)!=0;
			long after=h2+14+(version==1?22:18),payload=after;
			long rRaw=0,rPacked=0;int rCrc=0,rAlgo=0;
			if(rsrcPresent){
				if(base+after+14>blob.length)throw new PeelException("StuffIt 5: resource fork info past the archive's end");
				int a=(int)(base+after);
				rRaw=Bytes.u32(blob,a);rPacked=Bytes.u32(blob,a+4);rCrc=Bytes.u16(blob,a+8);rAlgo=blob[a+12]&0xff;
				payload=after+14+(blob[a+13]&0xff); // after the fork's key bytes, when encrypted
			}
			List<byte[]> parentPath=parent!=0&&dirs.containsKey(parent)?dirs.get(parent):new ArrayList<byte[]>();
			if((flags&0x40)!=0){
				int children=Bytes.u16(blob,h1+46);
				MacEntry folder=new MacEntry(parentPath,name);folder.folder=true;
				folder.finderFlags=finderFlags;folder.created=created;folder.modified=modified;
				out.add(folder);
				dirs.put(cursor,folder.path);
				remaining+=children;
				cursor=payload;
				continue;
			}
			int dAlgo=blob[h1+46]&0xff;
			long rAt=base+payload,dAt=rAt+(rsrcPresent?rPacked:0);
			if(dAt+dPacked>blob.length||dRaw>0x7fffffffL||rRaw>0x7fffffffL)throw new PeelException("StuffIt 5: data fork past the archive's end");
			MacEntry e=new MacEntry(parentPath,name);
			e.type=type;e.creator=creator;e.finderFlags=finderFlags;e.created=created;e.modified=modified;
			if(dRaw>0){Fork f=new Fork((int)dRaw,(int)dPacked,dCrc,dAlgo&0x0F,(int)dAt);f.encrypted=encrypted;e.data=decompress(blob,f);}
			if(rsrcPresent&&rRaw>0){Fork f=new Fork((int)rRaw,(int)rPacked,rCrc,rAlgo&0x0F,(int)rAt);f.encrypted=encrypted;e.rsrc=decompress(blob,f);}
			add(out,e);
			cursor=dAt-base+dPacked;
			remaining--;
		}
	}

	// ------------------------------------------------------------------ methods

	private static byte[] decompress(byte[] blob,Fork f) throws PeelException {
		if(f.offset+(long)f.packed>blob.length)throw new PeelException("StuffIt: fork data extends past the archive's end");
		if(f.encrypted)throw new EncryptedException();
		byte[] out;
		try{
			switch(f.method){
			case 0:
				if(f.packed<f.raw)throw new PeelException("StuffIt: stored fork shorter than its length");
				out=Bytes.copy(blob,f.offset,f.raw);break;
			case 1:out=rle90(blob,f.offset,f.packed,f.raw);break;
			case 2:out=new Lzw(blob,f.offset,f.packed).decode(f.raw);break;
			case 3:out=StuffIt3.decode(blob,f.offset,f.packed,f.raw);break;
			case 5:out=Lzah.decode(blob,f.offset,f.packed,f.raw);break;
			case 13:out=StuffIt13.decode(blob,f.offset,f.packed,f.raw);break;
			case 15:return StuffIt15.decode(blob,f.offset,f.packed,f.raw); // checked inside the stream
			default:throw new PeelException("StuffIt: compression method "+f.method+" is not supported");
			}
		}catch(ArrayIndexOutOfBoundsException|NegativeArraySizeException e){
			throw new PeelException("StuffIt: damaged data (method "+f.method+")");
		}
		int crc=Bytes.crcIbm(0,out,0,out.length);
		if(crc!=f.crc)throw new PeelException(String.format("StuffIt: fork CRC mismatch (expected 0x%04X, got 0x%04X)",f.crc,crc));
		return out;
	}

	/** Method 1: 0x90 n repeats the last byte n-1 more times; 0x90 0 is a literal 0x90. */
	private static byte[] rle90(byte[] src,int off,int packed,int raw){
		byte[] out=new byte[raw];int produced=0,p=off,end=off+packed;int last=0;
		while(produced<raw&&p<end){
			int b=src[p++]&0xff;
			if(b!=0x90){out[produced++]=(byte)b;last=b;continue;}
			if(p>=end)break;
			int n=src[p++]&0xff;
			if(n==0)out[produced++]=(byte)0x90;
			else if(n>1){int r=Math.min(n-1,raw-produced);java.util.Arrays.fill(out,produced,produced+r,(byte)last);produced+=r;}
		}
		return produced==raw?out:java.util.Arrays.copyOf(out,produced);
	}

	/** Method 2: LZW with 9-14 bit codes, little-endian bit packing, clear code 256 skipping to the next 8-code block. */
	private static final class Lzw {
		static final int MAX_BITS=14,CAP=1<<MAX_BITS,CLEAR=256,FIRST=257;
		final byte[] src;final int start;final long bytes;long bitPos;
		final int[] prevCode=new int[CAP];final byte[] suffix=new byte[CAP],head=new byte[CAP];final int[] chainLength=new int[CAP];
		int next=FIRST,codeBits=9,prev=-1,blockCount;
		final byte[] stage=new byte[CAP];int stageRead,stageLength;
		Lzw(byte[] src,int start,int bytes){
			this.src=src;this.start=start;this.bytes=bytes;
			for(int i=0;i<256;i++){prevCode[i]=-1;suffix[i]=(byte)i;head[i]=(byte)i;chainLength[i]=1;}
		}
		int nextCode(){
			long byteOff=bitPos>>>3;
			if(byteOff>=bytes)return -1;
			long acc=0;int avail=(int)Math.min(4,bytes-byteOff);
			for(int i=0;i<avail;i++)acc|=(long)(src[(int)(start+byteOff+i)]&0xff)<<(8*i);
			int shift=(int)(bitPos&7);
			int code=(int)((acc>>>shift)&((1<<codeBits)-1));
			bitPos+=codeBits;blockCount++;
			return code;
		}
		void expand(int code,int extra,int extraByte){
			int length=Math.min(chainLength[code]+extra,stage.length),pos=length;
			if(extra>0)stage[--pos]=(byte)extraByte;
			int cur=code;
			while(cur!=-1&&pos>0){stage[--pos]=suffix[cur];cur=prevCode[cur];}
			if(pos>0){System.arraycopy(stage,pos,stage,0,length-pos);length-=pos;}
			stageRead=0;stageLength=length;
		}
		void add(int prevValue,byte first){
			if(next>=CAP)return;
			prevCode[next]=prevValue;suffix[next]=first;head[next]=head[prevValue];chainLength[next]=chainLength[prevValue]+1;
			next++;
			if(next<CAP&&(next&(next-1))==0&&codeBits<MAX_BITS)codeBits++;
		}
		byte[] decode(int want){
			byte[] dst=new byte[want];int got=0;
			while(got<want){
				if(stageRead<stageLength){int n=Math.min(stageLength-stageRead,want-got);System.arraycopy(stage,stageRead,dst,got,n);stageRead+=n;got+=n;continue;}
				int code=nextCode();
				if(code<0)break;
				if(code==CLEAR){
					if((blockCount&7)!=0)bitPos+=(long)codeBits*(8-(blockCount&7));
					next=FIRST;codeBits=9;prev=-1;blockCount=0;
					continue;
				}
				if(prev<0){if(code<256)dst[got++]=(byte)code;prev=code;continue;}
				byte first=code<next?head[code]:head[prev];
				add(prev,first);
				if(code<next)expand(code,0,0);
				else expand(prev,1,first&0xff); // KwKwK: the previous string and its own first byte
				prev=code;
			}
			return got==want?dst:java.util.Arrays.copyOf(dst,got);
		}
	}
}
