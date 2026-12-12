import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

/**
 * Mac files written onto the host (a disk image's, DiskImages; an archive's, MacArchives): their names (the encoding of a
 * volume's names, a name decoded, a host name for it) and their resource fork, Finder info and dates.
 */
final class HostMacFiles {
	/** The private alias record (type $485A 'HZ') carrying the UTF-8 host path that the 68K File Manager writes into the
	 *  aliases it makes (FileSystem68k.makeAlias) and QuickTime's data references give back (QuickTimeFile) */
	static final int ALIAS_HOST_PATH_RECORD=0x485a;

	private HostMacFiles(){}

	// ------------------------------------------------------------------ names

	/**
	 * The encoding of a volume's names: Japanese when more of its names read as Shift-JIS with two-byte characters than there
	 * are names that are neither Shift-JIS nor UTF-8, else Mac OS Roman. ("QuickTime™" is Roman: $AA alone is a half-width kana
	 * in Shift-JIS.) Each name is still read on its own by {@link #decodeName}: a Japanese system disk holds English programs'
	 * names and names copied from Mac OS X as UTF-8 bytes.
	 */
	static StackTextEncoding encodingOf(DiskImage.Volume volume){
		List<byte[]> names=new ArrayList<byte[]>();names.add(volume.name);collectNames(volume.root,names);
		return encodingOfNames(names);
	}
	/** The same choice for any list of Mac names (an archive's: MacArchives). */
	static StackTextEncoding encodingOfNames(List<byte[]> names){
		int japanese=0,other=0;
		for(byte[] n:names){
			boolean high=false;for(byte b:n)if((b&0x80)!=0){high=true;break;}
			if(!high)continue;
			if(readsAsJapanese(n)){if(hasDoubleByte(n))japanese++;}
			else if(!readsAsUtf8(n))other++;
		}
		return japanese>0&&japanese>=other?StackTextEncoding.JAPANESE:StackTextEncoding.ROMAN;
	}
	/** A name in the volume's encoding; on a Japanese volume a name that is not Shift-JIS is UTF-8 (cut short at 31 bytes) or Roman. */
	static String decodeName(byte[] name,StackTextEncoding encoding){
		if(encoding!=StackTextEncoding.JAPANESE||readsAsJapanese(name))return encoding.decode(name);
		if(readsAsUtf8(name))return utf8(name);
		return StackTextEncoding.ROMAN.decode(name);
	}
	/** Whether a name holds UTF-8 multi-byte characters only (the last one may be cut off by the 31-byte limit). */
	private static boolean readsAsUtf8(byte[] n){
		boolean multi=false;
		for(int i=0;i<n.length;){
			int b=n[i]&0xff,extra=b<0x80?0:b>=0xc2&&b<=0xdf?1:b>=0xe0&&b<=0xef?2:b>=0xf0&&b<=0xf4?3:-1;
			if(extra<0)return false;
			if(extra>0)multi=true;
			for(int k=1;k<=extra;k++){if(i+k>=n.length)return multi;if((n[i+k]&0xc0)!=0x80)return false;}
			i+=extra+1;
		}
		return multi;
	}
	private static String utf8(byte[] n){
		int end=n.length;
		for(int i=0;i<n.length;){int b=n[i]&0xff,extra=b<0x80?0:b<0xe0?1:b<0xf0?2:3;if(i+extra>=n.length){end=i;break;}i+=extra+1;}
		return new String(n,0,end,java.nio.charset.StandardCharsets.UTF_8);
	}
	private static void collectNames(DiskImage.Entry e,List<byte[]> out){for(DiskImage.Entry c:e.children){if(c.unicodeName==null)out.add(c.name);collectNames(c,out);}}
	/** The volume's name: Unicode on HFS Plus, else its bytes in the volume's encoding. */
	static String volumeName(DiskImage.Volume volume,StackTextEncoding encoding){return volume.unicodeName!=null?volume.unicodeName:decodeName(volume.name,encoding);}
	private static boolean readsAsJapanese(byte[] n){
		for(int i=0;i<n.length;i++){
			int b=n[i]&0xff;
			if(lead(b)){if(i+1>=n.length)return false;int t=n[i+1]&0xff;if(t<0x40||t==0x7f||t>0xfc)return false;i++;}
			else if(b>=0xfd)return false;
		}
		try{String s=StackTextEncoding.JAPANESE.decode(n);return s.indexOf('�')<0;}catch(RuntimeException e){return false;}
	}
	private static boolean hasDoubleByte(byte[] n){for(int i=0;i+1<n.length;i++)if(lead(n[i]&0xff))return true;return false;}
	private static boolean lead(int b){return b>=0x81&&b<=0x9f||b>=0xe0&&b<=0xfc;}

	/**
	 * The host name of a Mac name: '/' becomes ':' (the macOS convention, read back by FileManager68k.programName), and on
	 * Windows the characters it forbids are escaped the way the File Manager escapes them.
	 */
	static String hostName(String macName){
		String n=macName.replace('\0',' ').replace('/',':');
		if(n.equals(".")||n.equals(".."))n=n.replace('.','_');
		return hostFileName(n);
	}
	/** Escape Mac file-name characters that Win32 cannot put in a path. The private-use marker is escaped too. */
	static String hostFileName(String name){
		if(File.separatorChar!='\\')return name;
		StringBuilder out=new StringBuilder();
		for(int i=0;i<name.length();i++){
			char c=name.charAt(i);
			boolean invalid=c<32||c=='<'||c=='>'||c==':'||c=='"'||c=='/'||c=='\\'||c=='|'||c=='?'||c=='*'||c=='\uF000'||((c=='.'||c==' ')&&i==name.length()-1);
			if(invalid){out.append('\uF000');String hex=String.format(java.util.Locale.ROOT,"%04X",(int)c);out.append(hex);}else out.append(c);
		}
		String base=name.split("\\.",2)[0];
		if(base.matches("(?i)CON|PRN|AUX|NUL|COM[1-9]|LPT[1-9]"))out.insert(0,"\uF000R");
		return out.toString();
	}

	// ------------------------------------------------------------------ forks, Finder info, dates

	/** A file's resource fork and Finder info: natively on macOS, else in its AppleDouble "._" sidecar. */
	static void writeMacInfo(File file,byte[] fork,byte[] finderInfo) throws IOException {
		boolean info=!isZero(finderInfo);
		if(ResourceFile68k.nativeForks()){
			if(fork!=null&&fork.length>0)try(FileOutputStream out=new FileOutputStream(ResourceFile68k.nativeForkFile(file))){out.write(fork);}
			if(info)FinderInfo68k.write(file,finderInfo);
			return;
		}
		if((fork==null||fork.length==0)&&!info)return;
		byte[] fi=new byte[32];System.arraycopy(finderInfo,0,fi,0,16);
		Files68k.write(ResourceFile68k.AppleDouble.sidecarOf(file),ResourceFile68k.AppleDouble.build(fork==null?new byte[0]:fork,fi));
	}
	/** Host dates from Mac dates (local seconds since 1904, the image's own: not the VM clock's shift); 0 leaves a date alone. */
	static void setDates(File file,int created,int modified){
		try{
			if(modified!=0)Files68k.setModified(file,hostMillis(modified));
			if(created!=0)Files68k.setCreated(file,hostMillis(created));
		}catch(IOException|RuntimeException ignored){}
	}
	static long hostMillis(int macDate){return (Integer.toUnsignedLong(macDate)-2_082_844_800L-LocalTime68k.localOffsetSeconds())*1000L;}
	static boolean isZero(byte[] b){for(byte v:b)if(v!=0)return false;return true;}
}
