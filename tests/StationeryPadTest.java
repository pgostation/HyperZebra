import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;

/**
 * Stationery pads opened from the launcher (StationeryPads): a program that is not stationery-aware gets a new document,
 * a copy of the pad under the name the user gave it in the pad's folder - data, resource fork and Finder info, without the
 * stationery flag - and the pad stays as it was; a stationery-aware program (SIZE $0010) gets the pad itself; a cancelled
 * name opens nothing; a name already used is asked again; ordinary documents pass as they are. Headless.
 */
public class StationeryPadTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static File program(File dir,String name,int sizeFlags) throws Exception {
		File app=new File(dir,name);Files.write(app.toPath(),new byte[]{1});
		ResourceFile68k rf=new ResourceFile68k(app);
		byte[] size=new byte[10];size[0]=(byte)(sizeFlags>>8);size[1]=(byte)sizeFlags;
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,size));
		ResourceFile68k.writeForkBytes(app,rf.serialize(),ResourceFile68k.Storage.NONE);
		return app;
	}

	public static void main(String[] args) throws Exception {
		PCARD.language="en";
		File dir=Files.createTempDirectory("hz-stationery").toFile();
		File plain=program(dir,"Writer",0x58e0),aware=program(dir,"Aware Writer",0x58f0);
		check(!MacApp68k.isStationeryAware(plain)&&MacApp68k.isStationeryAware(aware),"SIZE $0010 is stationery-aware");

		File pad=new File(dir,"Letterhead");Files.write(pad.toPath(),"Dear ".getBytes("US-ASCII"));
		ResourceFile68k prf=new ResourceFile68k(pad);
		prf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("styl"),128,null,0,new byte[]{0,0}));
		ResourceFile68k.writeForkBytes(pad,prf.serialize(),ResourceFile68k.Storage.NONE);
		byte[] info=new byte[16];System.arraycopy("TEXTWRTR".getBytes("US-ASCII"),0,info,0,8);
		info[8]=(byte)(0x08|0x01);info[10]=0;info[11]=40;info[13]=80; // kIsStationery + kHasBeenInited, placed at 40,80
		FinderInfo68k.write(pad,info);
		File doc=new File(dir,"Report");Files.write(doc.toPath(),"text".getBytes("US-ASCII"));
		check(StationeryPads.isStationery(pad)&&!StationeryPads.isStationery(doc),"the stationery flag of the Finder info");

		final String[] offered={null};
		StationeryPads.namer=(p,name)->{offered[0]=name;return "Letter to Ann";};
		List<File> out=StationeryPads.documentsFor(null,plain,Arrays.asList(pad,doc));
		File made=new File(dir,"Letter to Ann");
		check("Letterhead copy".equals(offered[0]),"the name offered: "+offered[0]);
		check(out.size()==2&&out.get(0).equals(made)&&out.get(1).equals(doc),"the pad is replaced by its new document, the other document kept: "+out);
		check(made.isFile()&&"Dear ".equals(new String(Files.readAllBytes(made.toPath()),"US-ASCII")),"the new document has the pad's data");
		ResourceFile68k mrf=ResourceFile68k.open(made);
		check(mrf.get(ResourceFile68k.fourcc("styl"),128)!=null,"and its resource fork");
		byte[] minfo=FinderInfo68k.stored(made);
		check(minfo!=null&&MacApp68k.u4(minfo,0)==ResourceFile68k.fourcc("TEXT")&&MacApp68k.u4(minfo,4)==ResourceFile68k.fourcc("WRTR"),"and its type and creator");
		check(minfo!=null&&(minfo[8]&0x09)==0&&minfo[11]==0&&minfo[13]==0,"without the stationery flag, to be placed afresh");
		check(StationeryPads.isStationery(pad)&&"Dear ".equals(new String(Files.readAllBytes(pad.toPath()),"US-ASCII")),"the pad stays a pad");

		StationeryPads.namer=(p,name)->{offered[0]=name;return null;};
		check(StationeryPads.documentsFor(null,plain,Collections.singletonList(pad)).isEmpty(),"a cancelled name opens nothing");
		check("Letterhead copy".equals(offered[0]),"the name offered is still unused");

		final int[] asked={0};
		StationeryPads.namer=(p,name)->++asked[0]==1?"Letter to Ann":"Letter to Bob";
		out=StationeryPads.documentsFor(null,plain,Collections.singletonList(pad));
		check(asked[0]==2&&out.size()==1&&out.get(0).equals(new File(dir,"Letter to Bob")),"a name already used is asked again: "+out);

		new File(dir,"Letterhead copy").createNewFile();
		StationeryPads.namer=(p,name)->{offered[0]=name;return null;};
		StationeryPads.documentsFor(null,plain,Collections.singletonList(pad));
		check("Letterhead copy 2".equals(offered[0]),"the name offered is one not used yet: "+offered[0]);

		asked[0]=0;
		StationeryPads.namer=(p,name)->{asked[0]++;return "x";};
		out=StationeryPads.documentsFor(null,aware,Collections.singletonList(pad));
		check(asked[0]==0&&out.equals(Collections.singletonList(pad)),"a stationery-aware program gets the pad itself");
		StationeryPads.namer=null;

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("StationeryPadTest passed");
	}
}
