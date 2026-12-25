package hzexpand;

import java.io.File;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.ByteBuffer;
import java.nio.file.Files;
import java.nio.file.attribute.BasicFileAttributeView;
import java.nio.file.attribute.FileTime;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * Writes expanded Mac entries to the host's disk, for the expander run on its own (HyperZebra writes them itself, through
 * its own file helpers). Resource forks and Finder info go natively on macOS (the fork as "name/..namedfork/rsrc", the Finder
 * info with the system's xattr command), elsewhere into AppleDouble "._name" sidecars - the layout HyperZebra, the Finder
 * (from a zip) and Netatalk read. Names are decoded as Shift-JIS when the archive's names read that way, else Mac OS Roman.
 */
public final class HostWriter {
	public enum Forks { NATIVE, APPLEDOUBLE }

	private final Forks forks;
	private final Charset roman,japanese;
	private boolean nameJapanese;

	public HostWriter(Forks forks){
		this.forks=forks;
		roman=charset("x-MacRoman","ISO-8859-1");
		japanese=charset("x-MacJapanese","Shift_JIS"); // Shift_JIS alone when the JDK has no MacJapanese
	}
	public static Forks defaultForks(){return isMac()?Forks.NATIVE:Forks.APPLEDOUBLE;}
	static boolean isMac(){return System.getProperty("os.name","").toLowerCase(Locale.ROOT).startsWith("mac");}
	private static Charset charset(String name,String fallback){
		try{return Charset.forName(name);}catch(RuntimeException e){return Charset.forName(fallback);}
	}

	/** The result of one expansion: the folder it went into and the item to show (the single top-level item, or that folder). */
	public static final class Result {
		public final File base,shown;public final int files;
		Result(File base,File shown,int files){this.base=base;this.shown=shown;this.files=files;}
	}

	/**
	 * Writes the entries for {@code archive} into {@code destination}: straight in when the archive holds one top-level item
	 * not there yet, otherwise into a new folder named after the archive.
	 */
	public Result write(List<MacEntry> entries,File archive,File destination) throws IOException {
		if(entries.isEmpty())throw new IOException("The archive is empty.");
		nameJapanese=readsAsJapanese(entries);
		Set<String> top=new LinkedHashSet<String>();
		for(MacEntry e:entries)if(!e.path.isEmpty())top.add(hostName(e.path.get(0)));
		File base;File shown;
		String single=top.size()==1?top.iterator().next():null;
		if(single!=null&&!new File(destination,single).exists()){base=destination;shown=new File(destination,single);}
		else{
			String stem=stem(archive.getName());
			base=new File(destination,stem);for(int i=2;base.exists();i++)base=new File(destination,stem+" "+i);
			if(!base.mkdirs())throw new IOException("Can't create the folder "+base.getPath());
			shown=single!=null?new File(base,single):base;
		}
		int files=0;
		List<Object[]> folders=new ArrayList<Object[]>();
		for(MacEntry e:entries){
			File target=base;for(byte[] c:e.path)target=new File(target,hostName(c));
			if(e.folder){if(!target.isDirectory()&&!target.mkdirs())throw new IOException("Can't create the folder "+target.getPath());folders.add(new Object[]{target,e});continue;}
			File parent=target.getParentFile();if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Can't create the folder "+parent.getPath());
			Files.write(target.toPath(),e.data);
			writeMacInfo(target,e.rsrc,finderInfo(e));
			setDates(target,e);
			files++;
		}
		for(int i=folders.size()-1;i>=0;i--){ // innermost first: writing into a folder changes its date
			File f=(File)folders.get(i)[0];MacEntry e=(MacEntry)folders.get(i)[1];
			byte[] info=finderInfo(e);if(!isZero(info))writeMacInfo(f,null,info);
			setDates(f,e);
		}
		return new Result(base,shown,files);
	}

	/** The archive's name without its archive extensions ("Game.sit.hqx" -> "Game"). */
	public static String stem(String name){
		String s=name;
		for(boolean cut=true;cut;){
			cut=false;
			String l=s.toLowerCase(Locale.ROOT);
			for(String ext:new String[]{".hqx",".bin",".sit",".sitx",".sea",".cpt",".lzh",".lha",".zip"}){
				if(l.endsWith(ext)&&s.length()>ext.length()){s=s.substring(0,s.length()-ext.length());cut=true;break;}
			}
			if(!cut&&(l.endsWith("_")&&s.length()>1)){s=s.substring(0,s.length()-1);cut=true;} // "Game.sit_.hqx" (a web server's name)
		}
		return s.isEmpty()?"Archive":s;
	}

	/** The 16-byte FInfo of a file, DInfo of a folder (its flags at 8). */
	static byte[] finderInfo(MacEntry e){
		byte[] fi=new byte[16];
		if(e.folder){fi[8]=(byte)(e.finderFlags>>8);fi[9]=(byte)e.finderFlags;return fi;}
		put32(fi,0,e.type);put32(fi,4,e.creator);
		int flags=e.finderFlags&~0x0001&~0x0002&~0x0100; // not on the desktop, not "inited" (the Finder places it anew)
		fi[8]=(byte)(flags>>8);fi[9]=(byte)flags;
		return fi;
	}
	private static void put32(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
	private static boolean isZero(byte[] b){for(byte v:b)if(v!=0)return false;return true;}

	private void writeMacInfo(File file,byte[] rsrc,byte[] info) throws IOException {
		boolean hasFork=rsrc!=null&&rsrc.length>0,hasInfo=!isZero(info);
		if(!hasFork&&!hasInfo)return;
		if(forks==Forks.NATIVE){
			if(hasFork)Files.write(new File(file.getPath()+"/..namedfork/rsrc").toPath(),rsrc);
			if(hasInfo)writeNativeFinderInfo(file,info);
			return;
		}
		File sidecar=new File(file.getParentFile(),"._"+file.getName());
		Files.write(sidecar.toPath(),appleDouble(hasFork?rsrc:new byte[0],info));
	}
	/** macOS: the 32-byte com.apple.FinderInfo attribute, through /usr/bin/xattr (Java's own attribute view adds a "user." prefix). */
	private static void writeNativeFinderInfo(File file,byte[] info) throws IOException {
		StringBuilder hex=new StringBuilder();
		for(int i=0;i<32;i++){int b=i<info.length?info[i]&0xff:0;hex.append(Character.forDigit(b>>4,16)).append(Character.forDigit(b&15,16));}
		Process p=new ProcessBuilder("/usr/bin/xattr","-wx","com.apple.FinderInfo",hex.toString(),file.getAbsolutePath()).redirectErrorStream(true).start();
		try{p.getInputStream().readAllBytes();if(p.waitFor()!=0)throw new IOException("xattr failed for "+file);}
		catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException(e);}
	}
	/** An AppleDouble version 2 file: Finder info (entry 9, 32 bytes) and the resource fork (entry 2). */
	public static byte[] appleDouble(byte[] rsrc,byte[] finderInfo){
		int header=26+12*2,infoOffset=header,forkOffset=infoOffset+32;
		byte[] b=new byte[forkOffset+rsrc.length];
		put32(b,0,0x00051607);put32(b,4,0x00020000);
		b[24]=0;b[25]=2;
		put32(b,26,9);put32(b,30,infoOffset);put32(b,34,32);
		put32(b,38,2);put32(b,42,forkOffset);put32(b,46,rsrc.length);
		System.arraycopy(finderInfo,0,b,infoOffset,Math.min(16,finderInfo.length));
		System.arraycopy(rsrc,0,b,forkOffset,rsrc.length);
		return b;
	}
	private static void setDates(File f,MacEntry e){
		try{
			FileTime mod=e.modified!=0?FileTime.fromMillis(hostMillis(e.modified)):null,cre=e.created!=0?FileTime.fromMillis(hostMillis(e.created)):null;
			if(mod!=null||cre!=null)Files.getFileAttributeView(f.toPath(),BasicFileAttributeView.class).setTimes(mod,null,cre);
		}catch(IOException|RuntimeException ignored){}
	}
	/** Mac local seconds since 1904 as host milliseconds (the archive's local time read as this machine's). */
	static long hostMillis(long mac){
		long utcSeconds=mac-2_082_844_800L;
		long offset=java.util.TimeZone.getDefault().getOffset(utcSeconds*1000L)/1000L;
		return (utcSeconds-offset)*1000L;
	}

	// ------------------------------------------------------------------ names

	/** A host name for a Mac name: '/' as ':' on macOS (the Finder shows it as '/'), characters Windows forbids as '_'. */
	public String hostName(byte[] macName){
		String n=decode(macName).replace('\0',' ');
		if(isMac())n=n.replace('/',':');
		else{
			StringBuilder sb=new StringBuilder();
			for(char c:n.toCharArray())sb.append(c<0x20||"<>:\"/\\|?*".indexOf(c)>=0?'_':c);
			n=sb.toString();
			while(n.endsWith(".")||n.endsWith(" "))n=n.substring(0,n.length()-1)+"_";
		}
		if(n.isEmpty()||n.equals(".")||n.equals(".."))n=n.replace('.','_')+"_";
		return n;
	}
	public String decode(byte[] name){
		if(isUtf8(name))return new String(name,java.nio.charset.StandardCharsets.UTF_8); // StuffIt 7 and later write UTF-8 names
		if(nameJapanese&&strictly(japanese,name)!=null)return strictly(japanese,name);
		return new String(name,roman);
	}
	private static String strictly(Charset cs,byte[] b){
		try{return cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b)).toString();}
		catch(CharacterCodingException e){return null;}
	}
	/** Japanese when more names read as Shift-JIS with two-byte characters than there are names with high bytes that do not. */
	private boolean readsAsJapanese(List<MacEntry> entries){
		int jp=0,other=0;
		Set<String> seen=new LinkedHashSet<String>();
		for(MacEntry e:entries)for(byte[] c:e.path){
			if(!seen.add(new String(c,java.nio.charset.StandardCharsets.ISO_8859_1)))continue;
			boolean high=false;for(byte b:c)if((b&0x80)!=0){high=true;break;}
			if(!high||isUtf8(c))continue;
			if(strictly(japanese,c)!=null&&hasDoubleByte(c))jp++;else other++;
		}
		return jp>0&&jp>=other;
	}
	/** Well-formed UTF-8 with at least one multi-byte character (no overlong or surrogate forms). */
	static boolean isUtf8(byte[] n){
		boolean multi=false;
		for(int i=0;i<n.length;){
			int b=n[i]&0xff,extra=b<0x80?0:b>=0xc2&&b<=0xdf?1:b>=0xe0&&b<=0xef?2:b>=0xf0&&b<=0xf4?3:-1;
			if(extra<0)return false;
			for(int k=1;k<=extra;k++)if(i+k>=n.length||(n[i+k]&0xc0)!=0x80)return false;
			if(extra==2){int c1=n[i+1]&0xff;if(b==0xe0&&c1<0xa0||b==0xed&&c1>=0xa0)return false;}
			if(extra==3){int c1=n[i+1]&0xff;if(b==0xf0&&c1<0x90||b==0xf4&&c1>=0x90)return false;}
			if(extra>0)multi=true;
			i+=extra+1;
		}
		return multi;
	}
	private static boolean hasDoubleByte(byte[] n){
		for(int i=0;i+1<n.length;i++){int b=n[i]&0xff;if(b>=0x81&&b<=0x9f||b>=0xe0&&b<=0xfc)return true;}
		return false;
	}
}
