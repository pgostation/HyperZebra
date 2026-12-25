import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * The icons a program's bundle gives its documents (FinderIcons68k.ofDocument): 'BNDL' maps local icon numbers to
 * 'ICN#' family IDs and 'FREF' resources to file types; the program's own icon is the 'APPL' entry; the 16x16 member
 * ('ics8'/'ics#') answers a small request and the 32x32 one a large request, either standing in for the other; a type
 * the bundle does not claim answers null (the launcher then tries '****'); a document's own custom icon (-16455) is
 * found by ofCustom. Headless.
 */
public class BundleIconTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static byte[] fref(String type,int local){ByteArrayOutputStream o=new ByteArrayOutputStream();for(int i=0;i<4;i++)o.write(type.charAt(i));o.write(local>>8);o.write(local);o.write(0);return o.toByteArray();}
	static void pair(ByteArrayOutputStream o,int local,int id){o.write(local>>8);o.write(local);o.write(id>>8);o.write(id);}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-bundle").toFile();
		File app=new File(dir,"Writer");Files.write(app.toPath(),new byte[]{1});
		ResourceFile68k rf=new ResourceFile68k(app);
		// BNDL 'WRTR': ICN# {0->128, 1->129, 2->130}; FREF {0->128 (APPL), 1->129 (TEXT), 2->130 (****)}
		ByteArrayOutputStream b=new ByteArrayOutputStream();
		for(char c:"WRTR".toCharArray())b.write(c);b.write(0);b.write(0);b.write(0);b.write(1); // version 0, 2 types
		for(char c:"ICN#".toCharArray())b.write(c);b.write(0);b.write(2);pair(b,0,128);pair(b,1,129);pair(b,2,130);
		for(char c:"FREF".toCharArray())b.write(c);b.write(0);b.write(2);pair(b,0,128);pair(b,1,129);pair(b,2,130);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("BNDL"),128,null,0,b.toByteArray()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),128,null,0,fref("APPL",0)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),129,null,0,fref("TEXT",1)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),130,null,0,fref("****",2)));
		// icon families: 128 (APPL) large only, palette index 3; 129 (TEXT) both sizes, large index 5 / small index 7; 130 (****) small only, index 9
		byte[] icl128=new byte[1024];java.util.Arrays.fill(icl128,(byte)3);byte[] icn=new byte[256];java.util.Arrays.fill(icn,128,256,(byte)0xff);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),128,null,0,icl128));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),128,null,0,icn));
		byte[] icl129=new byte[1024];java.util.Arrays.fill(icl129,(byte)5);byte[] ics129=new byte[256];java.util.Arrays.fill(ics129,(byte)7);byte[] ics=new byte[64];java.util.Arrays.fill(ics,32,64,(byte)0xff);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),129,null,0,icl129));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),129,null,0,icn));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics8"),129,null,0,ics129));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics#"),129,null,0,ics));
		byte[] ics130=new byte[256];java.util.Arrays.fill(ics130,(byte)9);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics8"),130,null,0,ics130));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics#"),130,null,0,ics));
		ResourceFile68k.writeForkBytes(app,rf.serialize(),ResourceFile68k.Storage.NONE);

		FinderIcons68k.Bundle bundle=FinderIcons68k.bundleOf(app);
		check(bundle.signature==ResourceFile68k.fourcc("WRTR"),"the bundle's signature is the program's creator");
		check(Integer.valueOf(129).equals(bundle.iconIdFor(ResourceFile68k.fourcc("TEXT"))),"FREF maps TEXT to icon family 129");
		check(bundle.iconIdFor(ResourceFile68k.fourcc("PICT"))==null,"a type without an FREF is not claimed");

		BufferedImage img=FinderIcons68k.ofDocument(app,FinderIcons68k.APPL,32);
		check(img!=null&&img.getWidth()==32&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(3)&0xffffff),"APPL gives the program's own 32x32 icon");
		check(FinderIcons68k.ofDocument(app,FinderIcons68k.APPL,16).getWidth()==32,"without an ics8 the small request gets the large icon");
		img=FinderIcons68k.ofDocument(app,ResourceFile68k.fourcc("TEXT"),32);
		check(img!=null&&img.getWidth()==32&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(5)&0xffffff),"TEXT gives the 32x32 member of family 129");
		img=FinderIcons68k.ofDocument(app,ResourceFile68k.fourcc("TEXT"),16);
		check(img!=null&&img.getWidth()==16&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(7)&0xffffff),"a small request gets the 16x16 member");
		check(FinderIcons68k.ofDocument(app,ResourceFile68k.fourcc("PICT"),32)==null,"an unclaimed type answers null");
		img=FinderIcons68k.ofDocument(app,FinderIcons68k.ANY_TYPE,32);
		check(img!=null&&img.getWidth()==16&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(9)&0xffffff),"'****' gives the any-file family (small only: the large request takes it)");

		// a program without a BNDL
		File plain=new File(dir,"Plain");Files.write(plain.toPath(),new byte[]{1});
		ResourceFile68k prf=new ResourceFile68k(plain);prf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),128,null,0,icl128));
		ResourceFile68k.writeForkBytes(plain,prf.serialize(),ResourceFile68k.Storage.NONE);
		check(FinderIcons68k.bundleOf(plain).isEmpty()&&FinderIcons68k.ofDocument(plain,FinderIcons68k.APPL,32)==null,"no BNDL: nothing claimed");
		check(FinderIcons68k.of(plain)!=null,"…but its icl8 128 still serves as its icon");

		// a control panel: its bundle gives its own type 'cdev' its icon (Kaleidoscope: family -1000), not the first icl8
		File cdev=new File(dir,"Panel");Files.write(cdev.toPath(),new byte[]{1});
		ResourceFile68k crf=new ResourceFile68k(cdev);
		ByteArrayOutputStream cb=new ByteArrayOutputStream();
		for(char c:"Acid".toCharArray())cb.write(c);cb.write(0);cb.write(0);cb.write(0);cb.write(1);
		for(char c:"ICN#".toCharArray())cb.write(c);cb.write(0);cb.write(0);pair(cb,0,-1000);
		for(char c:"FREF".toCharArray())cb.write(c);cb.write(0);cb.write(0);pair(cb,0,128);
		crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("BNDL"),128,null,0,cb.toByteArray()));
		crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),128,null,0,fref("cdev",0)));
		crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),-4000,null,0,icl129));crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),-4000,null,0,icn));
		crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),-1000,null,0,icl128));crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),-1000,null,0,icn));
		ResourceFile68k.writeForkBytes(cdev,crf.serialize(),ResourceFile68k.Storage.NONE);
		check(Integer.valueOf(-1000).equals(FinderIcons68k.bundleOf(cdev).iconIdFor(FinderIcons68k.CDEV)),"FREF maps cdev to icon family -1000");
		img=FinderIcons68k.ofDocument(cdev,FinderIcons68k.CDEV,32);
		check(img!=null&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(3)&0xffffff),"the control panel's own icon is family -1000");

		// a document with its own custom icon
		File note=new File(dir,"Note");Files.write(note.toPath(),new byte[]{1});
		check(FinderIcons68k.ofCustom(note,32)==null,"a plain document has no custom icon");
		File doc=new File(dir,"Letter");Files.write(doc.toPath(),new byte[]{1});
		ResourceFile68k drf=new ResourceFile68k(doc);drf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),FinderIcons68k.CUSTOM_ICON_ID,null,0,icl129));drf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),FinderIcons68k.CUSTOM_ICON_ID,null,0,icn));
		ResourceFile68k.writeForkBytes(doc,drf.serialize(),ResourceFile68k.Storage.NONE);
		img=FinderIcons68k.ofCustom(doc,32);
		check(img!=null&&(img.getRGB(0,0)&0xffffff)==(MacSystemPalette.rgb(5)&0xffffff),"the custom icon -16455 is found");

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("BundleIconTest passed");
	}
}
