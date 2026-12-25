// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import hzexpand.MacEntry;

/** BinHex 4.0 (.hqx): 6-bit text with run-length encoding, a header with the Finder info, both forks, CRC-16s. */
final class BinHex {
	private BinHex(){}

	private static final String PREAMBLE="(This file must be converted with BinHex";
	private static final String ALPHABET="!\"#$%&'()*+,-012345689@ABCDEFGHIJKLMNPQRSTUVXYZ[`abcdefhijklmpqr";
	private static final int[] REV=new int[256];
	static {java.util.Arrays.fill(REV,-1);for(int i=0;i<64;i++)REV[ALPHABET.charAt(i)]=i;}

	/** Where the line after the preamble starts, or -1. */
	private static int afterPreamble(byte[] b){
		outer:
		for(int i=0;i+PREAMBLE.length()<=b.length;i++){
			for(int k=0;k<PREAMBLE.length();k++)if((b[i+k]&0xff)!=PREAMBLE.charAt(k))continue outer;
			int j=i+PREAMBLE.length();
			while(j<b.length&&b[j]!='\n'&&b[j]!='\r')j++;
			while(j<b.length&&(b[j]=='\n'||b[j]=='\r'))j++;
			return j;
		}
		return -1;
	}
	static boolean detect(byte[] b){return afterPreamble(b)>=0;}

	private static final class Decoder {
		final byte[] src;int pos;int acc,bits;boolean marker;int prev,pending;
		Decoder(byte[] src,int pos){this.src=src;this.pos=pos;}
		int nextChar(){
			while(pos<src.length){
				int c=src[pos++]&0xff;
				if(c==':')return -1;
				if(c=='\r'||c=='\n'||c=='\t'||c==' ')continue;
				return c;
			}
			return -1;
		}
		int raw() throws PeelException {
			while(bits<8){
				int c=nextChar();if(c<0)return -1;
				int v=REV[c];if(v<0)throw new PeelException(String.format("BinHex: invalid character 0x%02X",c));
				acc=(acc<<6|v)&0xffffff;bits+=6;
			}
			bits-=8;
			return (acc>>>bits)&0xff;
		}
		int next() throws PeelException {
			if(pending>0){pending--;return prev;}
			for(;;){
				int r=raw();if(r<0)return -1;
				if(marker){
					marker=false;
					if(r==0){prev=0x90;return 0x90;}
					if(r==1)throw new PeelException("BinHex: illegal RLE count of 1");
					pending=r-2;return prev;
				}
				if(r==0x90){marker=true;continue;}
				prev=r;return r;
			}
		}
		byte[] read(int n) throws PeelException {
			byte[] b=new byte[n];
			for(int i=0;i<n;i++){int v=next();if(v<0)throw new PeelException("BinHex: premature end ("+(n-i)+" more bytes needed)");b[i]=(byte)v;}
			return b;
		}
	}

	static MacEntry decode(byte[] src) throws PeelException {
		int start=afterPreamble(src);
		if(start<0)throw new PeelException("BinHex: preamble not found");
		while(start<src.length&&src[start]!=':')start++;
		if(start>=src.length)throw new PeelException("BinHex: no starting colon");
		Decoder d=new Decoder(src,start+1);
		int nameLength=d.read(1)[0]&0xff;
		if(nameLength==0||nameLength>63)throw new PeelException("BinHex: invalid name length "+nameLength);
		byte[] rest=d.read(nameLength+19+2),header=new byte[1+rest.length];
		header[0]=(byte)nameLength;System.arraycopy(rest,0,header,1,rest.length);
		if(Bytes.crcCcitt(0,header,0,header.length)!=0)throw new PeelException("BinHex: header CRC mismatch");
		int n=nameLength;
		MacEntry e=new MacEntry(null,Bytes.copy(header,1,n));
		e.type=Bytes.s32(header,2+n);e.creator=Bytes.s32(header,6+n);
		e.finderFlags=Bytes.u16(header,10+n)&~0x4084&~0x0103;
		long dataLength=Bytes.u32(header,12+n),rsrcLength=Bytes.u32(header,16+n);
		if(dataLength>0x7fffffffL||rsrcLength>0x7fffffffL)throw new PeelException("BinHex: fork too long");
		e.data=fork(d,(int)dataLength,"data");
		e.rsrc=fork(d,(int)rsrcLength,"resource");
		return e;
	}
	private static byte[] fork(Decoder d,int length,String which) throws PeelException {
		byte[] data=d.read(length),crc=d.read(2);
		int c=Bytes.crcCcitt(0,data,0,data.length);c=Bytes.crcCcitt(c,crc,0,2);
		if(c!=0)throw new PeelException("BinHex: "+which+" fork CRC mismatch");
		return data;
	}
}
