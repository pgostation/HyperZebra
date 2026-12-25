// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

import hzexpand.MacEntry;

/** MacBinary I/II/III (.bin): a 128-byte header, then the data and resource forks padded to 128 bytes. */
final class MacBinary {
	private MacBinary(){}

	static boolean detect(byte[] b){
		if(b.length<128||b[0]!=0||b[74]!=0)return false;
		int nameLength=b[1]&0xff;
		if(nameLength==0||nameLength>63)return false;
		if(Bytes.crcCcitt(0,b,0,124)!=Bytes.u16(b,124)&&b[82]!=0)return false;
		long data=Bytes.u32(b,83),rsrc=Bytes.u32(b,87);int secondary=Bytes.u16(b,120);
		if(data>0x7fffffffL||rsrc>0x7fffffffL)return false;
		long end=128+pad(secondary)+pad(data)+rsrc;
		return end<=b.length+127; // a last fork without its padding is fine
	}
	private static long pad(long n){return (n+127)/128*128;}

	static MacEntry decode(byte[] b) throws PeelException {
		if(!detect(b))throw new PeelException("MacBinary: invalid header");
		int nameLength=b[1]&0xff;
		MacEntry e=new MacEntry(null,Bytes.copy(b,2,nameLength));
		e.type=Bytes.s32(b,65);e.creator=Bytes.s32(b,69);
		e.finderFlags=((b[73]&0xff)<<8|(b[101]&0xff))&~0x0703; // not on the desktop, inited, changed, busy
		e.created=Bytes.u32(b,91);e.modified=Bytes.u32(b,95);
		int data=(int)Bytes.u32(b,83),rsrc=(int)Bytes.u32(b,87),secondary=Bytes.u16(b,120);
		long pos=128+pad(secondary);
		if(pos+data>b.length)throw new PeelException("MacBinary: data fork truncated");
		e.data=Bytes.copy(b,(int)pos,data);
		pos+=pad(data);
		if(rsrc>0){
			if(pos+rsrc>b.length)throw new PeelException("MacBinary: resource fork truncated");
			e.rsrc=Bytes.copy(b,(int)pos,rsrc);
		}
		return e;
	}
}
