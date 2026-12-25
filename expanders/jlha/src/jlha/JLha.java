package jlha;

import hzexpand.ExpanderMain;
import hzexpand.MacEntry;
import java.io.ByteArrayInputStream;
import java.io.IOException;
import java.io.InputStream;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.TimeZone;
import jp.gr.java_conf.dangan.util.lha.CompressMethod;
import jp.gr.java_conf.dangan.util.lha.LhaProperty;

/**
 * jLHA for Macintosh archives: expands LHA (.lzh, .lha) files, including MacLHA's, whose entries are MacBinary files (OS
 * 'm') that come out with their resource forks and Finder info. The decompression is Michel Ishizuka's jLHA library
 * (jp.gr.java_conf.dangan.util.lha); the headers are read here, so that Shift-JIS names keep their bytes (a 0x5C second byte
 * is no path separator) and the names' encoding is left to whoever writes the files.
 *
 * <p>Runs on its own ({@code java -jar jLHA.jar}, see {@link ExpanderMain}); HyperZebra loads it from its jar and calls
 * {@link #expandForHost} by reflection.
 */
public final class JLha implements ExpanderMain.Expander {
	public static final String VERSION="1.0";

	public static void main(String[] args){ExpanderMain.run(new JLha(),args);}
	public String name(){return "jLHA";}
	public String formats(){return "LHA archives (.lzh, .lha), MacLHA's included";}
	public List<MacEntry> expand(byte[] data,byte[] rsrc,int type,int creator) throws IOException {return extract(data);}

	public static List<Map<String,Object>> expandForHost(byte[] data,byte[] rsrc,int type,int creator) throws IOException {
		return MacEntry.toMaps(extract(data));
	}
	public static boolean accepts(byte[] data,byte[] rsrc,int type,int creator){return findStart(data)>=0;}

	// ------------------------------------------------------------------ headers

	private static final class Header {
		String method;long packed,original;int level;int crc=-1;int os;
		List<byte[]> dirs=new ArrayList<byte[]>();byte[] name=new byte[0];
		long dosTime=-1,unixTime=-1;int dataStart;
		boolean directory(){return "-lhd-".equals(method);}
	}

	/** Where the first header is (a self-extracting archive has a program before it), or -1. */
	static int findStart(byte[] b){
		int limit=Math.min(b.length-22,1<<20);
		for(int i=0;i<=limit;i++){
			if(b[i+2]!='-'||b[i+3]!='l'||(b[i+4]!='h'&&b[i+4]!='z')||b[i+6]!='-')continue;
			int level=b[i+20]&0xff;
			if(level>2)continue;
			if(level<2){
				int size=b[i]&0xff;
				if(size<22||i+2+size>b.length)continue;
				int sum=0;for(int k=i+2;k<i+2+size;k++)sum+=b[k]&0xff;
				if((sum&0xff)!=(b[i+1]&0xff))continue;
			}else if(le16(b,i)<26)continue;
			return i;
		}
		return -1;
	}

	private static int le16(byte[] b,int o){return (b[o]&0xff)|(b[o+1]&0xff)<<8;}
	private static long le32(byte[] b,int o){return ((b[o]&0xff)|(b[o+1]&0xff)<<8|(b[o+2]&0xff)<<16|(long)(b[o+3]&0xff)<<24)&0xffffffffL;}
	private static byte[] copy(byte[] b,int o,int n){byte[] r=new byte[n];System.arraycopy(b,o,r,0,n);return r;}

	/** The header at {@code p}, or null at the archive's end (a zero byte). */
	private static Header header(byte[] b,int p) throws IOException {
		if(p>=b.length||b[p]==0)return null;
		if(p+22>b.length)throw new IOException("LHA: truncated header");
		Header h=new Header();
		h.method=new String(b,p+2,5,java.nio.charset.StandardCharsets.ISO_8859_1);
		h.packed=le32(b,p+7);h.original=le32(b,p+11);
		h.level=b[p+20]&0xff;
		if(h.level==0||h.level==1){
			int size=(b[p]&0xff)+2,nameLength=b[p+21]&0xff;
			if(p+size>b.length||22+nameLength>size)throw new IOException("LHA: damaged header");
			h.dosTime=le32(b,p+15);
			splitLevel0Name(copy(b,p+22,nameLength),h);
			if(22+nameLength+2<=size)h.crc=le16(b,p+22+nameLength);
			if(h.level==0){h.dataStart=p+size;return h;}
			h.os=22+nameLength+2<size?b[p+22+nameLength+2]&0xff:0;
			int ext=p+size,next=le16(b,p+size-2);long extTotal=0;
			while(next>=3){
				if(ext+next>b.length)throw new IOException("LHA: damaged extended header");
				extension(b,ext,next,h);
				extTotal+=next;ext+=next;
				next=le16(b,ext-2);
			}
			h.dataStart=ext;h.packed-=extTotal;
			return h;
		}
		// level 2: a 16-bit total size, the Unix time, then extended headers
		int total=le16(b,p);
		if(p+total>b.length||total<26)throw new IOException("LHA: damaged header");
		h.unixTime=le32(b,p+15);h.crc=le16(b,p+21);h.os=b[p+23]&0xff;
		int ext=p+26,next=le16(b,p+24);
		while(next>=3&&ext+next<=p+total){ // the same extended headers as level 1's
			extension(b,ext,next,h);
			int following=le16(b,ext+next-2);ext+=next;next=following;
		}
		h.dataStart=p+total;
		return h;
	}
	/** An extended header at {@code at}, {@code length} bytes: its id, its data, then the size of the next one. */
	private static void extension(byte[] b,int at,int length,Header h){
		int id=b[at]&0xff,body=at+1,bodyLength=length-3;
		if(bodyLength<0)return;
		if(id==0x01)h.name=copy(b,body,bodyLength);
		else if(id==0x02){h.dirs.clear();splitDirectories(copy(b,body,bodyLength),h.dirs);}
		else if(id==0x54&&bodyLength>=4)h.unixTime=le32(b,body);
		else if(id==0x42&&bodyLength>=16){h.packed=le32(b,body);h.original=le32(b,body+8);}
	}
	private static void splitDirectories(byte[] d,List<byte[]> out){
		int start=0;
		for(int i=0;i<=d.length;i++)if(i==d.length||(d[i]&0xff)==0xff){if(i>start)out.add(copy(d,start,i-start));start=i+1;}
	}
	/** A level 0/1 name: directories split at 0xFF, or at a '\' that is no Shift-JIS second byte. */
	private static void splitLevel0Name(byte[] n,Header h){
		List<byte[]> parts=new ArrayList<byte[]>();int start=0;
		for(int i=0;i<n.length;i++){
			int c=n[i]&0xff;
			if(c>=0x81&&c<=0x9f||c>=0xe0&&c<=0xfc){i++;continue;}
			if(c==0xff||c=='\\'){if(i>start)parts.add(copy(n,start,i-start));start=i+1;}
		}
		if(start<n.length)parts.add(copy(n,start,n.length-start));
		if(parts.isEmpty())return;
		h.name=parts.remove(parts.size()-1);
		h.dirs.addAll(parts);
	}

	// ------------------------------------------------------------------ entries

	static List<MacEntry> extract(byte[] b) throws IOException {
		int p=findStart(b);
		if(p<0)throw new IOException("Not an LHA archive");
		List<MacEntry> out=new ArrayList<MacEntry>();
		Map<String,MacEntry> folders=new HashMap<String,MacEntry>();
		for(int count=0;;count++){
			Header h=header(b,p);
			if(h==null)break;
			if(count>65536)throw new IOException("LHA: too many entries");
			if(h.packed<0||h.dataStart+h.packed>b.length)throw new IOException("LHA: data past the archive's end");
			int next=(int)(h.dataStart+h.packed);
			List<byte[]> path=new ArrayList<byte[]>(h.dirs);
			if(h.directory()||h.name.length==0){
				if(h.name.length>0)path.add(h.name);
				if(!path.isEmpty())folder(path,h,out,folders);
				p=next;continue;
			}
			for(int i=1;i<=h.dirs.size();i++)folder(new ArrayList<byte[]>(h.dirs.subList(0,i)),null,out,folders);
			byte[] data=decompress(b,h);
			MacEntry e=new MacEntry(h.dirs,h.name);
			e.modified=macTime(h);
			MacEntry mac=h.os=='m'?macBinary(data):null;
			if(mac!=null){
				e.data=mac.data;e.rsrc=mac.rsrc;e.type=mac.type;e.creator=mac.creator;e.finderFlags=mac.finderFlags;
				if(mac.name().length>0){e.path.set(e.path.size()-1,mac.name());}
				if(mac.created!=0)e.created=mac.created;
				if(mac.modified!=0)e.modified=mac.modified;
			}else e.data=data;
			out.add(e);
			p=next;
		}
		if(out.isEmpty())throw new IOException("The archive is empty.");
		return out;
	}
	private static void folder(List<byte[]> path,Header h,List<MacEntry> out,Map<String,MacEntry> folders){
		String key=key(path);
		MacEntry f=folders.get(key);
		if(f==null){f=new MacEntry();f.path.addAll(path);f.folder=true;folders.put(key,f);out.add(f);}
		if(h!=null)f.modified=macTime(h);
	}
	private static String key(List<byte[]> path){
		StringBuilder sb=new StringBuilder();
		for(byte[] c:path){sb.append(new String(c,java.nio.charset.StandardCharsets.ISO_8859_1)).append('\u0000');}
		return sb.toString();
	}

	private static byte[] decompress(byte[] b,Header h) throws IOException {
		if(h.original>Integer.MAX_VALUE-16)throw new IOException("LHA: entry too large");
		// the decoders read a little ahead of the bits they use: zeros after the data, not the next header (nor the end)
		byte[] packed=new byte[(int)h.packed+64];System.arraycopy(b,h.dataStart,packed,0,(int)h.packed);
		byte[] out;
		String m=h.method;
		if(m.equals("-lh0-")||m.equals("-lz4-"))out=copy(packed,0,(int)Math.min(h.original,h.packed));
		else if(m.matches("-l[hz][1-7s]-")){
			InputStream in;
			try{in=CompressMethod.connectDecoder(new ByteArrayInputStream(packed),m,LhaProperty.getProperties(),h.original);}
			catch(RuntimeException e){throw new IOException("LHA: compression method "+m+" is not supported");}
			out=new byte[(int)h.original];int n=0;
			try{while(n<out.length){int r=in.read(out,n,out.length-n);if(r<0)break;n+=r;}}
			catch(RuntimeException e){throw new IOException("LHA: damaged data ("+m+")");}
			if(n<out.length)throw new IOException("LHA: damaged data ("+m+")");
		}else throw new IOException("LHA: compression method "+m+" is not supported");
		if(h.crc>=0&&crc16(out)!=h.crc)throw new IOException("LHA: CRC mismatch");
		return out;
	}
	private static final int[] CRC=new int[256];
	static {for(int i=0;i<256;i++){int r=i;for(int k=0;k<8;k++)r=(r&1)!=0?(r>>>1)^0xA001:r>>>1;CRC[i]=r;}}
	private static int crc16(byte[] b){int c=0;for(byte v:b)c=CRC[(c^v)&0xff]^(c>>>8);return c;}

	/** The entry's date as Mac local seconds since 1904: MS-DOS local time (levels 0, 1) or Unix UTC time (level 2, extension 0x54). */
	private static long macTime(Header h){
		if(h.unixTime>0){long ms=h.unixTime*1000L;return h.unixTime+2_082_844_800L+TimeZone.getDefault().getOffset(ms)/1000L;}
		if(h.dosTime>0){
			long t=h.dosTime;int time=(int)(t&0xffff),date=(int)(t>>>16);
			Calendar c=Calendar.getInstance(TimeZone.getTimeZone("UTC"));c.clear();
			c.set(1980+(date>>>9),((date>>>5)&15)-1,date&31,time>>>11,(time>>>5)&63,(time&31)*2);
			return c.getTimeInMillis()/1000L+2_082_844_800L;
		}
		return 0;
	}

	/** A MacBinary file's forks and Finder info, or null when the data is no MacBinary file. */
	static MacEntry macBinary(byte[] b){
		if(b.length<128||b[0]!=0||b[74]!=0)return null;
		int nameLength=b[1]&0xff;
		if(nameLength==0||nameLength>63)return null;
		long data=be32(b,83),rsrc=be32(b,87);int secondary=(b[120]&0xff)<<8|(b[121]&0xff);
		long dataAt=128+(secondary+127)/128*128,rsrcAt=dataAt+(data+127)/128*128;
		if(data>0x7fffffffL||rsrc>0x7fffffffL||dataAt+data>b.length||(rsrc>0&&rsrcAt+rsrc>b.length))return null;
		MacEntry e=new MacEntry(null,copy(b,2,nameLength));
		e.type=(int)be32(b,65);e.creator=(int)be32(b,69);
		e.finderFlags=((b[73]&0xff)<<8|(b[101]&0xff))&~0x0703;
		e.created=be32(b,91);e.modified=be32(b,95);
		e.data=copy(b,(int)dataAt,(int)data);
		e.rsrc=rsrc>0?copy(b,(int)rsrcAt,(int)rsrc):new byte[0];
		return e;
	}
	private static long be32(byte[] b,int o){return ((b[o]&0xffL)<<24)|((b[o+1]&0xff)<<16)|((b[o+2]&0xff)<<8)|(b[o+3]&0xff);}
}
