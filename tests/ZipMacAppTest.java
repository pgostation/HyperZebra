import java.io.File;
import java.io.FileOutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;

/**
 * A Finder ZIP of a 68K application comes out as a program: the Finder's Compress stores the data fork as the file's entry
 * and the resource fork and Finder info as an AppleDouble "__MACOSX/._name" entry. Built here - a program at the archive's
 * root, and one inside a folder beside a read-me (what a game's archive looks like) - and expanded with the host's own
 * forks and with "._name" sidecars (-Dhz.appledouble=true, as on Windows and Linux).
 */
public class ZipMacAppTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz68k-zip-test").toFile();
		ResourceFile68k app=new ResourceFile68k(null);
		app.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		app.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kSmokeTest.code1()));
		app.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		byte[] info=new byte[32];System.arraycopy("APPLGAME".getBytes(StandardCharsets.US_ASCII),0,info,0,8);
		byte[] sidecar=ResourceFile68k.AppleDouble.build(app.serialize(),info);
		String name="げんこつ２"; // a Japanese name, as the Finder writes it (UTF-8)
		String old=System.getProperty("hz.appledouble");
		try{
			for(boolean appleDouble:new boolean[]{false,true}){
				System.setProperty("hz.appledouble",Boolean.toString(appleDouble));
				String how=appleDouble?" (sidecars)":" (host forks)";
				// the program alone at the archive's root
				File zip=zip(new File(dir,"single-"+appleDouble+".zip"),name,new byte[0],"__MACOSX/._"+name,sidecar);
				ZipExpander.Result r=ZipExpander.expand(zip,new File(dir,"single-"+appleDouble));
				check(name.equals(r.opened.getName())&&r.sidecars==1,"the archive's single item is opened, its fork applied"+how);
				check(MacApp68k.isApplication(r.opened),"recognized as a 68K application"+how);
				check(FinderInfo68k.type(r.opened)==ResourceFile68k.fourcc("APPL"),"its Finder info says APPL"+how);
				check(!new File(r.base,"__MACOSX").exists(),"no __MACOSX folder is left behind"+how);
				if(appleDouble||!ResourceFile68k.nativeForks())check(ResourceFile68k.AppleDouble.sidecarOf(r.opened).isFile(),"the fork is a ._ sidecar"+how);
				else check(ResourceFile68k.nativeForkLength(r.opened)>0,"the fork is the file's own"+how);
				// a folder holding the program, a read-me and Finder droppings: the program inside is what opens
				zip=zip(new File(dir,"folder-"+appleDouble+".zip"),"Game/",null,"Game/Read Me","Read me first.".getBytes(StandardCharsets.US_ASCII),
					"Game/"+name,new byte[0],"Game/.DS_Store",new byte[]{0,0,0,1},"__MACOSX/Game/._"+name,sidecar);
				r=ZipExpander.expand(zip,new File(dir,"folder-"+appleDouble));
				check(name.equals(r.opened.getName())&&"Game".equals(r.opened.getParentFile().getName()),"the program inside the folder is opened: "+r.opened);
				check(MacApp68k.isApplication(r.opened),"the nested program is recognized"+how);
				check(new File(r.opened.getParentFile(),"Read Me").isFile()&&!MacApp68k.isApplication(new File(r.opened.getParentFile(),"Read Me")),"the read-me comes out as a plain file");
				check(!new File(r.opened.getParentFile(),".DS_Store").exists(),".DS_Store is dropped");
				// MacZip (Info-ZIP): the fork is "XtraStuf.mac/<path>", type and creator are in the 0x334d extra field
				byte[] stak=new byte[64];stak[2]=0x20;System.arraycopy("STAK".getBytes(StandardCharsets.US_ASCII),0,stak,4,4);
				ResourceFile68k forkOf=new ResourceFile68k(null);
				forkOf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("XCMD"),1,"UxAnswer",0,new byte[]{0x4e,0x75}));
				zip=zipExtra(new File(dir,"maczip-"+appleDouble+".zip"),"JANKEN",stak,macZipExtra(true,"STAKWILD"),
					"XtraStuf.mac/JANKEN",forkOf.serialize(),macZipExtra(false,"STAKWILD"),
					"Read Me","read me".getBytes(StandardCharsets.US_ASCII),macZipExtra(true,"TEXTttxt"));
				r=ZipExpander.expand(zip,new File(dir,"maczip-"+appleDouble));
				File stack=new File(r.base,"JANKEN");
				check(stack.isFile()&&!new File(r.base,"XtraStuf.mac").exists(),"MacZip: the stack comes out, no XtraStuf.mac folder"+how);
				check(FinderInfo68k.type(stack)==ResourceFile68k.fourcc("STAK")&&FinderInfo68k.type(new File(r.base,"Read Me"))==ResourceFile68k.fourcc("TEXT"),"MacZip: type and creator from the extra field"+how);
				check(HCConvert.getResourceForkBytes(stack.getPath())!=null&&HCConvert.getResourceForkBytes(stack.getPath()).length>0,"MacZip: the stack has its resource fork"+how);
				check(stack.equals(OStack.singleStackIn(r.base,2)),"the archive's one stack is what opens");
			}
		}finally{if(old==null)System.clearProperty("hz.appledouble");else System.setProperty("hz.appledouble",old);}
		DiskImages.deleteTree(dir);
		System.out.println("ZIP Mac application test passed.");
	}

	/** A ZIP of name/content/extra-field triples. */
	static File zipExtra(File file,Object... entries) throws Exception {
		try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file),StandardCharsets.UTF_8)){
			for(int i=0;i<entries.length;i+=3){ZipEntry e=new ZipEntry((String)entries[i]);e.setExtra((byte[])entries[i+2]);out.putNextEntry(e);out.write((byte[])entries[i+1]);out.closeEntry();}
		}
		return file;
	}
	/** MacZip's short Macintosh extra field (0x334d): attribute length, flags (1 = data fork), type and creator. */
	static byte[] macZipExtra(boolean dataFork,String typeCreator){
		byte[] b=new byte[18];b[0]=0x4d;b[1]=0x33;b[2]=14;b[4]=0x45;b[8]=(byte)(dataFork?1:0);
		System.arraycopy(typeCreator.getBytes(StandardCharsets.US_ASCII),0,b,10,8);return b;
	}

	/** A ZIP of name/content pairs (null content: a folder entry). */
	static File zip(File file,Object... entries) throws Exception {
		try(ZipOutputStream out=new ZipOutputStream(new FileOutputStream(file),StandardCharsets.UTF_8)){
			for(int i=0;i<entries.length;i+=2){out.putNextEntry(new ZipEntry((String)entries[i]));if(entries[i+1]!=null)out.write((byte[])entries[i+1]);out.closeEntry();}
		}
		return file;
	}
}
