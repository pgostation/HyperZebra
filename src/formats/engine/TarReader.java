import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.LinkedHashMap;
import java.util.Map;

/**
 * A tar archive (gzipped or not: a .unitypackage is a .tar.gz) read into its regular files by name (ENGINE-ASSETS-SPEC-ja.md
 * §3.5): ustar and GNU long names (././@LongLink) and pax path records. Links, devices and folders are passed over. A name
 * that leaves the archive (an absolute path, "..") is refused, and so is an archive past the size and count limits.
 */
final class TarReader {
	private TarReader(){}

	static final long MAX_TOTAL=1L<<30;
	static final int MAX_FILES=100_000;

	/** Its files, by their names in it (forward slashes) */
	static Map<String,byte[]> read(InputStream raw) throws IOException {
		java.io.BufferedInputStream buffered=new java.io.BufferedInputStream(raw);
		buffered.mark(2);
		int a=buffered.read(),b=buffered.read();
		buffered.reset();
		InputStream in=a==0x1f&&b==0x8b?new java.util.zip.GZIPInputStream(buffered,65536):buffered;
		Map<String,byte[]> out=new LinkedHashMap<>();
		byte[] header=new byte[512];
		String longName=null;
		long total=0;
		while(true){
			if(!fill(in,header))break;
			boolean empty=true;
			for(byte x:header)if(x!=0){ empty=false; break; }
			if(empty)break;
			String name=text(header,0,100);
			long size=octal(header,124,12);
			char type=(char)header[156];
			String prefix=text(header,345,155);
			if(header[257]=='u'&&header[258]=='s'&&header[259]=='t'&&header[260]=='a'&&header[261]=='r'&&!prefix.isEmpty())name=prefix+"/"+name;
			if(size<0||size>MAX_TOTAL)throw new IOException("The archive is too large");
			total+=size;
			if(total>MAX_TOTAL)throw new IOException("The archive is too large");
			byte[] data=type=='0'||type=='\0'||type=='7'||type=='L'||type=='x'?body(in,size):null;
			if(data==null)skip(in,size);
			skip(in,(512-size%512)%512);
			if(type=='L'){ longName=new String(data,StandardCharsets.UTF_8).replace("\0",""); continue; }
			if(type=='x'){ String p=paxPath(data); if(p!=null)longName=p; continue; }
			if(longName!=null){ name=longName; longName=null; }
			if(data==null)continue;
			String clean=clean(name);
			if(clean==null)throw new IOException("The archive has a file outside it: "+name);
			if(clean.isEmpty()||clean.endsWith("/"))continue;
			out.put(clean,data);
			if(out.size()>MAX_FILES)throw new IOException("The archive has too many files");
		}
		return out;
	}

	/** A name inside the archive with forward slashes and no "./", or null when it would leave it */
	static String clean(String name){
		String n=name.replace('\\','/');
		while(n.startsWith("./"))n=n.substring(2);
		if(n.startsWith("/")||n.matches("^[A-Za-z]:.*"))return null;
		for(String part:n.split("/",-1))if(part.equals(".."))return null;
		return n;
	}

	private static String paxPath(byte[] data){
		String s=new String(data,StandardCharsets.UTF_8);
		for(String line:s.split("\n")){
			int sp=line.indexOf(' ');
			if(sp<0)continue;
			String kv=line.substring(sp+1);
			if(kv.startsWith("path="))return kv.substring(5);
		}
		return null;
	}
	private static boolean fill(InputStream in,byte[] b) throws IOException {
		int at=0;
		while(at<b.length){
			int n=in.read(b,at,b.length-at);
			if(n<0){ if(at==0)return false; throw new IOException("The archive is cut short"); }
			at+=n;
		}
		return true;
	}
	private static byte[] body(InputStream in,long size) throws IOException {
		ByteArrayOutputStream o=new ByteArrayOutputStream((int)Math.min(size,1<<20));
		byte[] buf=new byte[65536];
		long left=size;
		while(left>0){
			int n=in.read(buf,0,(int)Math.min(buf.length,left));
			if(n<0)throw new IOException("The archive is cut short");
			o.write(buf,0,n); left-=n;
		}
		return o.toByteArray();
	}
	private static void skip(InputStream in,long n) throws IOException {
		byte[] buf=new byte[8192];
		while(n>0){
			int r=in.read(buf,0,(int)Math.min(buf.length,n));
			if(r<0)throw new IOException("The archive is cut short");
			n-=r;
		}
	}
	private static String text(byte[] b,int at,int len){
		int e=at;
		while(e<at+len&&b[e]!=0)e++;
		return new String(b,at,e-at,StandardCharsets.UTF_8);
	}
	private static long octal(byte[] b,int at,int len){
		if((b[at]&0x80)!=0){ // base-256 (GNU, large files)
			long v=0;
			for(int i=at+1;i<at+len;i++)v=v<<8|(b[i]&255);
			return v;
		}
		long v=0;
		boolean any=false;
		for(int i=at;i<at+len;i++){
			int c=b[i];
			if(c==0||c==' '){ if(any)break; continue; }
			if(c<'0'||c>'7')return -1;
			v=v*8+(c-'0'); any=true;
		}
		return v;
	}
}
