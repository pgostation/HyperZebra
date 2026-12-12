import java.io.File;
import java.io.IOException;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.net.URL;
import java.net.URLClassLoader;
import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.jar.JarFile;

/**
 * Classic Macintosh archives expanded on the host by the two expanders HyperZebra ships beside itself, each a program that
 * also runs on its own: Peeler.jar (StuffIt .sit/.sea, Compact Pro .cpt, BinHex .hqx, MacBinary .bin - a Java port of
 * pappadf's Peeler) and jLHA.jar (LHA/MacLHA .lzh/.lha, built on Michel Ishizuka's jLHA). Sources and build: expanders/.
 *
 * <p>The jars are found in "Expanders" beside the program (a release) or in build/expanders (the project tree), and loaded in
 * a class loader of their own; their manifest's "HyperZebra-Expander" class has {@code expandForHost(byte[] data, byte[] rsrc,
 * int type, int creator)}, which returns the entries as maps (path components as the archive's bytes, both forks, Finder
 * info, Mac dates). They are written here the way an expanded disk image is ({@link DiskImages}): names in the archive's
 * encoding (Shift-JIS or Mac OS Roman), resource forks and Finder info natively on macOS, else in "._" sidecars.
 */
final class MacArchives {

	/** Archive file types: StuffIt (SIT!, SITD, SIT5, SIT2), Compact Pro (PACT), LHA (LHA , LHa ), BinHex ('TEXT' with creator BnHq is caught by name). */
	static final int[] ARCHIVE_TYPES={0x53495421,0x53495444,0x53495435,0x53495432,0x50414354,0x4c484120,0x4c486120};
	private static final String[] ARCHIVE_SUFFIXES={".sit",".sitx",".cpt",".lzh",".lha",".hqx",".sea"};
	private static final int BINHEX_CREATOR=0x426e4871; // BnHq

	/** Whether the file is an archive a Mac expander program opens (by file type, or by name when the host knows no type):
	 *  the launcher offers the expanders for it (DocumentOpeners) */
	static boolean isMacArchive(File f){
		if(f==null||!f.isFile())return false;
		int type=FinderInfo68k.type(f);
		for(int t:ARCHIVE_TYPES)if(t==type)return true;
		//a HyperCard stack named like an archive ("Maya Calendar 1.71-1.sea", as an expander renames a stack beside its archive)
		if(type==0x5354414b||startsWithStak(f))return false;
		if(isBinHex(f))return true;
		String name=f.getName().toLowerCase();
		if(name.endsWith(".bin"))name=name.substring(0,name.length()-4); // "x.sit.bin": a MacBinary wrapper the host reads through
		for(String s:ARCHIVE_SUFFIXES)if(name.endsWith(s))return true;
		return false;
	}

	/** The data fork starts with a HyperCard stack header (size, then "STAK"). */
	private static boolean startsWithStak(File f){
		try(java.io.InputStream in=new java.io.FileInputStream(f)){
			byte[] b=in.readNBytes(8);
			return b.length==8&&b[4]=='S'&&b[5]=='T'&&b[6]=='A'&&b[7]=='K';
		}catch(java.io.IOException e){return false;}
	}

	/** A BinHex file: 'TEXT' of creator BnHq, or named .hqx. */
	static boolean isBinHex(File f){return f!=null&&f.isFile()&&(FinderInfo68k.creator(f)==BINHEX_CREATOR||f.getName().toLowerCase().endsWith(".hqx"));}

	private MacArchives(){}

	/** The two expanders and the archives each one takes. */
	enum Tool {
		PEELER("Peeler.jar"), JLHA("jLHA.jar");
		final String jarName;
		Tool(String jarName){this.jarName=jarName;}
	}

	private static final int LHA_TYPE=0x4c484120,LHA_TYPE2=0x4c486120;

	/** Whether the file is an archive these expanders take, by its type, name or first bytes. */
	static boolean isArchive(File f){return f!=null&&f.isFile()&&toolFor(f)!=null;}

	/** The expander for an archive, or null when it is in no format they read. */
	static Tool toolFor(File f){
		if(f==null||!f.isFile())return null;
		int type=FinderInfo68k.type(f);
		String name=f.getName().toLowerCase(java.util.Locale.ROOT);
		if(type==LHA_TYPE||type==LHA_TYPE2||name.endsWith(".lzh")||name.endsWith(".lha")||lhaHeader(f))return Tool.JLHA;
		if(isMacArchive(f))return Tool.PEELER;
		return null;
	}
	/** An LHA header at the start of the data fork ("-lh5-" two bytes in). */
	private static boolean lhaHeader(File f){
		byte[] b=new byte[8];
		try(java.io.RandomAccessFile in=new java.io.RandomAccessFile(f,"r")){if(in.length()<22)return false;in.readFully(b);}
		catch(IOException e){return false;}
		return b[2]=='-'&&b[3]=='l'&&(b[4]=='h'||b[4]=='z')&&b[6]=='-';
	}

	// ------------------------------------------------------------------ the jars

	/** Where the expander jars are: Expanders beside the program, else the project's build/expanders. */
	static File folder(){
		List<File> candidates=new ArrayList<File>();
		String override=System.getProperty("hz.expanders");
		if(override!=null&&!override.isEmpty())candidates.add(new File(override));
		File dist=AppPaths.distributionDirectory();
		candidates.add(new File(dist,"Expanders"));
		candidates.add(new File(dist,"build/expanders"));
		candidates.add(new File(dist.getParentFile()==null?dist:dist.getParentFile(),"Expanders"));
		try{ // inside a packaged program whose files sit beside the jar (jpackage's app/ folder off macOS)
			File code=new File(MacArchives.class.getProtectionDomain().getCodeSource().getLocation().toURI());
			if(code.isFile())candidates.add(new File(code.getParentFile(),"Expanders"));
		}catch(Exception ignored){}
		candidates.add(new File("build/expanders"));
		candidates.add(new File("Expanders"));
		for(File c:candidates)if(new File(c,Tool.PEELER.jarName).isFile()||new File(c,Tool.JLHA.jarName).isFile())return c.getAbsoluteFile().toPath().normalize().toFile();
		return null;
	}
	static boolean available(Tool tool){File dir=folder();return dir!=null&&new File(dir,tool.jarName).isFile();}

	/** A password-protected (encrypted) archive: the expanders do not decrypt them (the expander's EncryptedException). */
	static final class Encrypted extends IOException {
		private static final long serialVersionUID=1L;
		Encrypted(String message){super(message);}
	}

	private static final Map<Tool,Method> loaded=new java.util.EnumMap<Tool,Method>(Tool.class);
	private static synchronized Method entry(Tool tool) throws IOException {
		Method m=loaded.get(tool);
		if(m!=null)return m;
		File dir=folder();
		File jar=dir==null?null:new File(dir,tool.jarName);
		if(jar==null||!jar.isFile())throw new IOException(tool.jarName+" is not there (it belongs in the Expanders folder beside HyperZebra).");
		String main;
		try(JarFile j=new JarFile(jar)){
			main=j.getManifest()==null?null:j.getManifest().getMainAttributes().getValue("HyperZebra-Expander");
		}
		if(main==null)throw new IOException(tool.jarName+" is not a HyperZebra expander.");
		try{
			URLClassLoader loader=new URLClassLoader(new URL[]{jar.toURI().toURL()},MacArchives.class.getClassLoader());
			m=Class.forName(main,true,loader).getMethod("expandForHost",byte[].class,byte[].class,int.class,int.class);
		}catch(ReflectiveOperationException|LinkageError e){
			throw new IOException(tool.jarName+" can't be loaded: "+e);
		}
		loaded.put(tool,m);
		return m;
	}

	/** The archive's entries as the expander gives them. */
	@SuppressWarnings("unchecked")
	static List<Map<String,Object>> entries(File archive) throws IOException {
		Tool tool=toolFor(archive);
		if(tool==null)throw new IOException("Not a StuffIt, Compact Pro, BinHex, MacBinary or LHA archive.");
		byte[] data=Files68k.read(archive),rsrc=new byte[0];int type=0,creator=0;
		if(ResourceFile68k.MacBinary.read(archive)==null){ // a MacBinary file is read whole: the expander takes it apart
			byte[] fork=ResourceFile68k.readForkBytes(archive,null);
			if(fork!=null)rsrc=fork;
			byte[] info=FinderInfo68k.stored(archive);
			if(info!=null&&info.length>=8){type=ResourceFile68k.u4(info,0);creator=ResourceFile68k.u4(info,4);}
		}
		try{
			return (List<Map<String,Object>>)entry(tool).invoke(null,data,rsrc,type,creator);
		}catch(InvocationTargetException e){
			Throwable t=e.getCause();
			if(t!=null&&t.getClass().getSimpleName().equals("EncryptedException"))throw new Encrypted(t.getMessage());
			if(t instanceof OutOfMemoryError)throw new IOException("The archive is too large to expand.");
			throw new IOException(t==null||t.getMessage()==null?String.valueOf(t):t.getMessage());
		}catch(IllegalAccessException e){
			throw new IOException(e.toString());
		}
	}

	// ------------------------------------------------------------------ writing

	/**
	 * Expands the archive beside itself: straight in when it holds one top-level item not there yet, else into a new folder
	 * named after it. {@code opened} is that item (or the folder), like a ZIP's ({@link ZipExpander.Result}).
	 */
	static ZipExpander.Result expand(File archive) throws IOException {
		return expand(archive,archive.getAbsoluteFile().getParentFile());
	}
	/** A password-protected archive is an {@link Encrypted}: it is not expanded. */
	static ZipExpander.Result expand(File archive,File destination) throws IOException {
		List<Map<String,Object>> entries=entries(archive);
		if(entries.isEmpty())throw new IOException("The archive is empty.");
		List<byte[]> names=new ArrayList<byte[]>(); // the names that are not UTF-8 decide between Shift-JIS and Mac OS Roman
		for(Map<String,Object> e:entries)for(byte[] c:path(e))if(!isUtf8(c))names.add(c);
		StackTextEncoding encoding=HostMacFiles.encodingOfNames(names);
		Set<String> top=new LinkedHashSet<String>();
		for(Map<String,Object> e:entries){byte[][] p=path(e);if(p.length>0)top.add(hostName(p[0],encoding));}
		if(top.isEmpty())throw new IOException("The archive is empty.");
		String single=top.size()==1?top.iterator().next():null;
		File base,opened;
		if(single!=null&&!new File(destination,single).exists()){base=destination;opened=new File(destination,single);}
		else{
			String stem=stem(archive.getName());
			base=new File(destination,stem);for(int i=2;base.exists();i++)base=new File(destination,stem+" "+i);
			if(!base.mkdirs())throw new IOException("Can't create the folder "+base.getPath());
			opened=single!=null?new File(base,single):base;
		}
		int files=0;
		List<Object[]> folders=new ArrayList<Object[]>();
		for(Map<String,Object> e:entries){
			File target=base;for(byte[] c:path(e))target=new File(target,hostName(c,encoding));
			if(Boolean.TRUE.equals(e.get("folder"))){
				if(!target.isDirectory()&&!target.mkdirs())throw new IOException("Can't create the folder "+target.getPath());
				folders.add(new Object[]{target,e});
				continue;
			}
			File parent=target.getParentFile();
			if(!parent.isDirectory()&&!parent.mkdirs())throw new IOException("Can't create the folder "+parent.getPath());
			for(int i=2;target.exists();i++)target=new File(parent,hostName(path(e)[path(e).length-1],encoding)+" #"+i); // two names the host folds together
			Files68k.write(target,bytes(e,"data"));
			HostMacFiles.writeMacInfo(target,bytes(e,"rsrc"),finderInfo(e,false));
			HostMacFiles.setDates(target,(int)number(e,"created"),(int)number(e,"modified"));
			files++;
		}
		for(int i=folders.size()-1;i>=0;i--){ // innermost first: writing into a folder changes its date
			File f=(File)folders.get(i)[0];@SuppressWarnings("unchecked") Map<String,Object> e=(Map<String,Object>)folders.get(i)[1];
			byte[] info=finderInfo(e,true);
			if(!isZero(info))HostMacFiles.writeMacInfo(f,null,info);
			HostMacFiles.setDates(f,(int)number(e,"created"),(int)number(e,"modified"));
		}
		return new ZipExpander.Result(base,opened,files);
	}

	private static String hostName(byte[] macName,StackTextEncoding encoding){
		String n=HostMacFiles.hostName(decodeName(macName,encoding));
		return n.isEmpty()?"_":n;
	}
	/**
	 * A name: UTF-8 when it is well-formed UTF-8 with multi-byte characters (StuffIt 7 and later write their names so; such
	 * bytes almost never read as Shift-JIS or Roman text one would write), else in the archive's encoding.
	 */
	static String decodeName(byte[] macName,StackTextEncoding encoding){
		if(isUtf8(macName))return new String(macName,java.nio.charset.StandardCharsets.UTF_8);
		return HostMacFiles.decodeName(macName,encoding);
	}
	/** Well-formed UTF-8 with at least one multi-byte character (and none of the overlong or surrogate forms). */
	static boolean isUtf8(byte[] n){
		boolean multi=false;
		for(int i=0;i<n.length;){
			int b=n[i]&0xff,extra=b<0x80?0:b>=0xc2&&b<=0xdf?1:b>=0xe0&&b<=0xef?2:b>=0xf0&&b<=0xf4?3:-1;
			if(extra<0)return false;
			for(int k=1;k<=extra;k++){if(i+k>=n.length||(n[i+k]&0xc0)!=0x80)return false;}
			if(extra==2){int c1=n[i+1]&0xff;if(b==0xe0&&c1<0xa0||b==0xed&&c1>=0xa0)return false;}
			if(extra==3){int c1=n[i+1]&0xff;if(b==0xf0&&c1<0x90||b==0xf4&&c1>=0x90)return false;}
			if(extra>0)multi=true;
			i+=extra+1;
		}
		return multi;
	}
	private static byte[][] path(Map<String,Object> e){Object p=e.get("path");return p instanceof byte[][]?(byte[][])p:new byte[0][];}
	private static byte[] bytes(Map<String,Object> e,String key){Object v=e.get(key);return v instanceof byte[]?(byte[])v:new byte[0];}
	private static long number(Map<String,Object> e,String key){Object v=e.get(key);return v instanceof Number?((Number)v).longValue():0;}
	/** 16 bytes of Finder info: a file's FInfo (type, creator, flags), a folder's DInfo (flags at 8). */
	private static byte[] finderInfo(Map<String,Object> e,boolean folder){
		byte[] fi=new byte[16];
		int flags=(int)number(e,"flags")&~0x0001&~0x0100; // not on the desktop, not yet placed by the Finder
		if(!folder){
			int type=(int)number(e,"type"),creator=(int)number(e,"creator");
			fi[0]=(byte)(type>>>24);fi[1]=(byte)(type>>>16);fi[2]=(byte)(type>>>8);fi[3]=(byte)type;
			fi[4]=(byte)(creator>>>24);fi[5]=(byte)(creator>>>16);fi[6]=(byte)(creator>>>8);fi[7]=(byte)creator;
		}
		fi[8]=(byte)(flags>>>8);fi[9]=(byte)flags;
		return fi;
	}
	private static boolean isZero(byte[] b){for(byte v:b)if(v!=0)return false;return true;}

	/** The archive's name without its archive extensions ("Game.sit.hqx", "Game.sit_.hqx" -> "Game"). */
	static String stem(String name){
		String s=name;
		for(boolean cut=true;cut;){
			cut=false;
			String l=s.toLowerCase(java.util.Locale.ROOT);
			for(String ext:new String[]{".hqx",".bin",".sit",".sea",".cpt",".lzh",".lha"}){
				if(l.endsWith(ext)&&s.length()>ext.length()){s=s.substring(0,s.length()-ext.length());cut=true;break;}
			}
			if(!cut&&l.endsWith("_")&&s.length()>1){s=s.substring(0,s.length()-1);cut=true;}
		}
		return s.isEmpty()?"Archive":s;
	}
}
