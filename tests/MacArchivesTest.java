import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.net.URL;
import java.net.URLClassLoader;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.security.MessageDigest;
import java.util.List;

/**
 * Classic Mac archives expanded on the host (MacArchives) by the expanders built beside HyperZebra (build/expanders:
 * Peeler.jar and jLHA.jar, made by build.sh): StuffIt 4.5 in BinHex, StuffIt 5, Compact Pro (tests/data/archives, from
 * Peeler's own test suite, MIT) come out with the data forks their checksums list, resource forks and file types; an LHA
 * archive with a MacLHA entry (a MacBinary file, OS 'm') and Shift-JIS names - made here with jLHA's own encoder - comes out
 * as the Mac file it holds, its names Japanese, a 0x5C second byte no path separator. A password-protected archive is
 * reported as encrypted (it is not decrypted). Run from the project folder.
 */
public class MacArchivesTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		check(MacArchives.folder()!=null&&MacArchives.available(MacArchives.Tool.PEELER)&&MacArchives.available(MacArchives.Tool.JLHA),
			"the expanders are found ("+MacArchives.folder()+")");
		File dir=Files.createTempDirectory("hz-archives").toFile().getCanonicalFile();
		File data=new File("tests/data/archives");
		if(!data.isDirectory())throw new AssertionError("tests/data/archives is missing (run from the project folder)");

		for(String name:new String[]{"stuffit45_dlx.mac9.sit.hqx","stuffit7_dlx.mac9.sit","compact_pro_152.cpt"}){
			File work=new File(dir,name);work.mkdirs();
			File archive=new File(work,name);Files.copy(new File(data,"testfile."+name).toPath(),archive.toPath());
			check(MacArchives.isArchive(archive)&&MacArchives.toolFor(archive)==MacArchives.Tool.PEELER,name+" goes to Peeler");
			ZipExpander.Result r=MacArchives.expand(archive);
			int compared=0,wrong=0;
			for(String line:Files.readAllLines(new File(data,name+".md5sums.txt").toPath())){
				if(line.trim().isEmpty())continue;
				String md5=line.substring(0,32),path=line.substring(34).replaceFirst("^\\./","");
				if(new File(path).getName().startsWith("._"))continue; // Peeler's own AppleDouble files: forks are checked below
				File f=new File(r.base,path);
				compared++;
				if(!f.isFile()||!md5(Files.readAllBytes(f.toPath())).equals(md5)){wrong++;System.err.println("  "+name+": "+path+(f.isFile()?" differs":" missing"));}
			}
			check(compared>0&&wrong==0,name+": "+compared+" data forks as listed");
		}
		// a file with a resource fork and its type (StuffIt 4.5's "Test Text", a SimpleText document)
		File text=new File(dir,"stuffit45_dlx.mac9.sit.hqx");
		File testText=find(text,"Test Text");
		byte[] fork=testText==null?null:ResourceFile68k.readForkBytes(testText,null);
		byte[] info=testText==null?null:FinderInfo68k.stored(testText);
		check(fork!=null&&fork.length>0,"the resource fork comes out ("+(fork==null?0:fork.length)+" bytes)");
		check(info!=null&&MacApp68k.u4(info,0)==ResourceFile68k.fourcc("TEXT"),"the Finder info's type comes out ("+(info==null?"none":ResourceFile68k.typeName(MacApp68k.u4(info,0)))+")");
		check(MacArchives.stem("Game.sit_.hqx").equals("Game")&&MacArchives.stem("a.cpt.bin").equals("a")&&MacArchives.stem(".sit").equals(".sit"),"archive extensions are cut from the folder's name");

		// LHA with a MacLHA entry: "フォルダ/ソフト" ("ソ" is 0x83 0x5C in Shift-JIS) holding a MacBinary file
		Charset sjis=Charset.forName("Shift_JIS");
		byte[] dataFork="Hello from MacLHA".getBytes("US-ASCII"),rsrcFork=new byte[300];
		for(int i=0;i<rsrcFork.length;i++)rsrcFork[i]=(byte)(i*31+7);
		byte[] mb=macBinary("ソフト".getBytes(sjis),"TEXT","ttxt",dataFork,rsrcFork);
		String path=new String("フォルダ".getBytes(sjis),"ISO-8859-1")+File.separator+new String("ソフト".getBytes(sjis),"ISO-8859-1");
		File lzh=new File(dir,"maclha.lzh");
		Files.write(lzh.toPath(),lha(path,mb));
		check(MacArchives.toolFor(lzh)==MacArchives.Tool.JLHA,"an .lzh goes to jLHA");
		ZipExpander.Result r=MacArchives.expand(lzh);
		File folder=new File(dir,"フォルダ"),soft=new File(folder,"ソフト");
		check(r.opened.equals(folder)&&folder.isDirectory(),"the archive's one folder comes out beside it, its name Shift-JIS: "+r.opened.getName());
		check(soft.isFile()&&java.util.Arrays.equals(Files.readAllBytes(soft.toPath()),dataFork),"the MacBinary entry's data fork is the file");
		byte[] lhaFork=soft.isFile()?ResourceFile68k.readForkBytes(soft,null):null;
		byte[] lhaInfo=soft.isFile()?FinderInfo68k.stored(soft):null;
		check(java.util.Arrays.equals(lhaFork,rsrcFork),"and its resource fork the fork");
		check(lhaInfo!=null&&MacApp68k.u4(lhaInfo,0)==ResourceFile68k.fourcc("TEXT")&&MacApp68k.u4(lhaInfo,4)==ResourceFile68k.fourcc("ttxt"),"and its type and creator the Finder info");

		// not an archive, and a damaged one
		File plain=new File(dir,"plain.txt");Files.write(plain.toPath(),"just text".getBytes("US-ASCII"));
		check(!MacArchives.isArchive(plain),"a text file is no archive");
		File broken=new File(dir,"broken.sit");
		byte[] sit=Files.readAllBytes(new File(data,"testfile.stuffit7_dlx.mac9.sit").toPath());
		Files.write(broken.toPath(),java.util.Arrays.copyOf(sit,sit.length/2));
		try{MacArchives.expand(broken);check(false,"a damaged archive is refused");}
		catch(java.io.IOException e){check(true,"a damaged archive is refused: "+e.getMessage());}

		// a password-protected (encrypted) StuffIt archive: not decrypted, reported as encrypted
		File locked=new File(dir,"locked.sit");Files.write(locked.toPath(),encryptedSit());
		try{MacArchives.expand(locked);check(false,"an encrypted archive is refused");}
		catch(MacArchives.Encrypted e){check(true,"an encrypted archive is reported as such: "+e.getMessage());}
		catch(java.io.IOException e){check(false,"an encrypted archive is reported as encrypted, not as: "+e.getMessage());}

		DiskImages.deleteTree(dir);
		if(failures>0)throw new AssertionError(failures+" failures");
		System.out.println("PASS");
	}

	/** A classic StuffIt archive of one file whose data fork has the encryption bit (0x80) on its method byte. */
	static byte[] encryptedSit(){
		byte[] data=new byte[16];
		byte[] b=new byte[22+112+data.length];
		b[0]='S';b[1]='I';b[2]='T';b[3]='!';b[5]=1; // one entry
		put32(b,6,b.length);b[10]='r';b[11]='L';b[12]='a';b[13]='u';b[14]=1;
		int h=22;
		b[h]=0;b[h+1]=(byte)0x80; // resource fork stored, data fork stored and encrypted
		String name="Secret";b[h+2]=(byte)name.length();for(int i=0;i<name.length();i++)b[h+3+i]=(byte)name.charAt(i);
		put32(b,h+88,data.length);put32(b,h+96,data.length);
		return b;
	}
	static File find(File dir,String name){
		File[] files=dir.listFiles();if(files==null)return null;
		for(File f:files){if(f.getName().equals(name))return f;if(f.isDirectory()){File in=find(f,name);if(in!=null)return in;}}
		return null;
	}
	static String md5(byte[] b) throws Exception {
		StringBuilder s=new StringBuilder();for(byte x:MessageDigest.getInstance("MD5").digest(b))s.append(String.format("%02x",x));return s.toString();
	}
	static byte[] macBinary(byte[] name,String type,String creator,byte[] data,byte[] rsrc){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] h=new byte[128];
		h[1]=(byte)name.length;System.arraycopy(name,0,h,2,name.length);
		for(int i=0;i<4;i++){h[65+i]=(byte)type.charAt(i);h[69+i]=(byte)creator.charAt(i);}
		put32(h,83,data.length);put32(h,87,rsrc.length);
		out.write(h,0,128);
		out.write(data,0,data.length);out.write(new byte[(128-data.length%128)%128],0,(128-data.length%128)%128);
		out.write(rsrc,0,rsrc.length);out.write(new byte[(128-rsrc.length%128)%128],0,(128-rsrc.length%128)%128);
		return out.toByteArray();
	}
	static void put32(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}

	/** One -lh5- entry written by jLHA's own LhaOutputStream (loaded from jLHA.jar), MacLHA's OS id 'm'. */
	static byte[] lha(String path,byte[] content) throws Exception {
		java.util.Map<String,byte[]> one=new java.util.LinkedHashMap<String,byte[]>();one.put(path,content);
		return lha(one,(byte)'m');
	}
	/** -lh5- entries (paths with File.separator, their bytes ISO-8859-1 chars) written by jLHA's own encoder, OS id {@code os}. */
	static byte[] lha(java.util.Map<String,byte[]> entries,byte os) throws Exception {
		File jar=new File(MacArchives.folder(),"jLHA.jar");
		try(URLClassLoader loader=new URLClassLoader(new URL[]{jar.toURI().toURL()},null)){
			Class<?> header=loader.loadClass("jp.gr.java_conf.dangan.util.lha.LhaHeader");
			Class<?> stream=loader.loadClass("jp.gr.java_conf.dangan.util.lha.LhaOutputStream");
			ByteArrayOutputStream bytes=new ByteArrayOutputStream();
			OutputStream out=(OutputStream)stream.getConstructor(OutputStream.class).newInstance(bytes);
			for(java.util.Map.Entry<String,byte[]> e:entries.entrySet()){
				Object h=header.getConstructor(String.class).newInstance(e.getKey());
				header.getMethod("setOSID",byte.class).invoke(h,os);
				stream.getMethod("putNextEntry",header).invoke(out,h);
				out.write(e.getValue());
				stream.getMethod("closeEntry").invoke(out);
			}
			out.close();
			return bytes.toByteArray();
		}
	}
}
