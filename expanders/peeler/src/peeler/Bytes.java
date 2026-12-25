// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

/** Big-endian reads and the two CRC-16s the formats use. */
final class Bytes {
	private Bytes(){}

	static int u8(byte[] b,int o){return b[o]&0xff;}
	static int u16(byte[] b,int o){return (b[o]&0xff)<<8|(b[o+1]&0xff);}
	static int s32(byte[] b,int o){return (b[o]&0xff)<<24|(b[o+1]&0xff)<<16|(b[o+2]&0xff)<<8|(b[o+3]&0xff);}
	static long u32(byte[] b,int o){return s32(b,o)&0xffffffffL;}
	static boolean matches(byte[] b,int o,String ascii){
		if(o<0||o+ascii.length()>b.length)return false;
		for(int i=0;i<ascii.length();i++)if((b[o+i]&0xff)!=ascii.charAt(i))return false;
		return true;
	}
	static byte[] copy(byte[] b,int o,int n){byte[] r=new byte[n];System.arraycopy(b,o,r,0,n);return r;}

	private static final int[] CCITT=new int[256],IBM=new int[256];
	static {
		for(int i=0;i<256;i++){
			int c=i<<8;for(int k=0;k<8;k++)c=(c&0x8000)!=0?(c<<1)^0x1021:c<<1;CCITT[i]=c&0xffff;
			int r=i;for(int k=0;k<8;k++)r=(r&1)!=0?(r>>>1)^0xA001:r>>>1;IBM[i]=r;
		}
	}
	/** CRC-16/CCITT (XMODEM: polynomial 0x1021, MSB first) - BinHex and MacBinary. */
	static int crcCcitt(int crc,byte[] b,int o,int n){
		for(int i=o;i<o+n;i++)crc=((crc<<8)^CCITT[((crc>>>8)^b[i])&0xff])&0xffff;
		return crc;
	}
	/** CRC-16/ARC (reflected 0x8005) - StuffIt. */
	static int crcIbm(int crc,byte[] b,int o,int n){
		for(int i=o;i<o+n;i++)crc=IBM[(crc^b[i])&0xff]^(crc>>>8);
		return crc;
	}
}
