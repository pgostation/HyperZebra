import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Map;

/**
 * A program a 68K program made gets its bundle's icon as its custom icon for the host Finder (ProgramFileIcon68k): the
 * classic members and an 'icns' as -16455 are added after the fork's old bytes, which stay as they were (every old
 * resource, its name and its data unchanged); a fork that has a custom icon already, a program without a bundle icon and
 * a document are left alone. On macOS the file itself gets kHasCustomIcon and keeps its modification date. Headless.
 */
public class ProgramFileIconTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}
	static int t(String s){return ResourceFile68k.fourcc(s);}
	static void pair(ByteArrayOutputStream o,int local,int id){o.write(local>>8);o.write(local);o.write(id>>8);o.write(id);}

	static byte[] program(boolean withBundle){
		ResourceFile68k rf=new ResourceFile68k(null);
		if(withBundle){
			ByteArrayOutputStream b=new ByteArrayOutputStream();
			for(char c:"WDEN".toCharArray())b.write(c);b.write(0);b.write(0);b.write(0);b.write(1);
			for(char c:"FREF".toCharArray())b.write(c);b.write(0);b.write(0);pair(b,0,128);
			for(char c:"ICN#".toCharArray())b.write(c);b.write(0);b.write(0);pair(b,0,128);
			rf.add(new ResourceFile68k.Resource(t("BNDL"),128,null,0,b.toByteArray()));
			rf.add(new ResourceFile68k.Resource(t("FREF"),128,null,0,new byte[]{'A','P','P','L',0,0,0}));
		}
		byte[] icn=new byte[256];java.util.Arrays.fill(icn,128,256,(byte)0xff);
		byte[] icl8=new byte[1024];java.util.Arrays.fill(icl8,(byte)5);
		byte[] ics8=new byte[256];java.util.Arrays.fill(ics8,(byte)7); // no ics#: left out (it would be a filled square)
		rf.add(new ResourceFile68k.Resource(t("ICN#"),128,null,0,icn));
		rf.add(new ResourceFile68k.Resource(t("icl8"),128,null,0,icl8));
		rf.add(new ResourceFile68k.Resource(t("ics8"),128,null,0,ics8));
		rf.add(new ResourceFile68k.Resource(t("CODE"),0,null,0,new byte[]{0,0,0,0x28,0,0,0,1}));
		rf.add(new ResourceFile68k.Resource(t("CODE"),1,"Main",0,new byte[]{0x4e,0x75,1}));
		return rf.serialize();
	}

	public static void main(String[] args) throws Exception {
		byte[] fork=program(true);
		byte[] added=ProgramFileIcon68k.withIcon(fork);
		check(added!=null&&added.length>fork.length,"a program's fork gets its icon");
		boolean kept=true;for(int i=16;i<fork.length;i++)if(fork[i]!=added[i]){kept=false;break;}
		check(kept,"every byte after the header stays where it was");
		ResourceFile68k before=new ResourceFile68k(null),after=new ResourceFile68k(null);before.parse(fork);after.parse(added);
		boolean same=true;
		for(ResourceFile68k.Resource r:before.all()){
			ResourceFile68k.Resource n=after.get(r.type,r.id);
			if(n==null||!java.util.Arrays.equals(n.data(),r.data())||!java.util.Objects.equals(n.name,r.name)){same=false;System.err.println("changed: "+ResourceFile68k.typeName(r.type)+" "+r.id);}
		}
		check(same,"the old resources keep their data and names");
		check(after.all().size()==before.all().size()+3,"ICN#, icl8 and icns are added (no ics8 without its mask)");
		check(java.util.Arrays.equals(after.get(t("ICN#"),-16455).data(),before.get(t("ICN#"),128).data()),"ICN# -16455 is the bundle's ICN#");
		check(after.get(t("icl8"),-16455)!=null&&after.get(t("ics8"),-16455)==null,"icl8 -16455 is there, ics8 is not");
		Map<Integer,byte[]> icns=IconServices68k.parseFamily(after.get(t("icns"),-16455).data());
		check(icns!=null&&icns.containsKey(t("il32"))&&icns.containsKey(t("ic07"))&&icns.containsKey(t("ic10")),"the icns has the 32-bit and PNG sizes");
		check(ProgramFileIcon68k.withIcon(added)==null,"a fork with a custom icon is left alone");
		check(ProgramFileIcon68k.withIcon(program(false))==null,"a program without a bundle icon is left alone");

		if(ResourceFile68k.nativeForks()){
			File dir=Files.createTempDirectory("hz-program-icon").toFile();
			File app=new File(dir,"Woden");Files.write(app.toPath(),new byte[]{1,2,3});
			ResourceFile68k.writeForkBytes(app,fork,ResourceFile68k.Storage.NATIVE);
			byte[] info=new byte[32];System.arraycopy("APPLWDEN".getBytes("US-ASCII"),0,info,0,8);info[8]=0x20; // kHasBundle
			FinderInfo68k.writeNative(app,info);
			long date=820454400000L;app.setLastModified(date);
			File doc=new File(dir,"ReadMe");Files.write(doc.toPath(),new byte[]{1});
			ResourceFile68k.writeForkBytes(doc,fork,ResourceFile68k.Storage.NATIVE);
			byte[] docInfo=info.clone();System.arraycopy("TEXTttxt".getBytes("US-ASCII"),0,docInfo,0,8);FinderInfo68k.writeNative(doc,docInfo);

			check(ProgramFileIcon68k.give(app),"the program file is given its icon");
			byte[] now=FinderInfo68k.nativeFinderInfo(app);
			check(now!=null&&(now[8]&0xff)==0x24,"kHasCustomIcon is set beside kHasBundle");
			check(app.lastModified()==date,"the modification date stays");
			check(FinderIcons68k.ofCustom(app,32)!=null,"the custom icon is found in the file");
			check(!ProgramFileIcon68k.give(app),"a second pass changes nothing");
			check(!ProgramFileIcon68k.give(doc)&&(FinderInfo68k.nativeFinderInfo(doc)[8]&0x04)==0,"a document is left alone");
			for(File f:dir.listFiles())f.delete();dir.delete();
		}else TestSkip.part("no native resource forks: the file part is not checked");

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("ProgramFileIconTest: all passed");
	}
}
