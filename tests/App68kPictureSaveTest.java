import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * A hosted program saves a PICT file the classic way (HCreate, HSetFInfo 'PICT', HOpen, Write, Close, ExitToShell):
 * the host gets a PNG of the same name, typed PNGf with the program's creator kept (Kid Pix 2 took its own pictures for
 * another program's when the creator became prvw), rendered by the program's own QuickDraw (a version 1 picture with a
 * paintOval), and the program would read it back as a PICT.
 */
public class App68kPictureSaveTest {
	/** 512-byte header, then a 100x100 version 1 picture: paintOval 10,10,90,90. */
	static byte[] pictFile(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		o.write(new byte[512],0,512);
		byte[] picture={0,22, 0,0,0,0,0,100,0,100, 0x11,0x01, 0x51,0,10,0,10,0,90,0,90, (byte)0xff};
		o.write(picture,0,picture.length);
		return o.toByteArray();
	}

	static byte[] code1(){
		byte[] data=pictFile();
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// HCreate: pb.ioNamePtr = name, vRefNum 0 / dirID 0 = the program's folder
		a.leaPc("pb",0);a.leaPc("name",1);a.w(0x2149,0x0012);a.w(0xa208);
		// HSetFInfo: the same block, ioFlFndrInfo holds 'PICT' 'ttxt'
		a.leaPc("fpb",0);a.leaPc("name",1);a.w(0x2149,0x0012);a.w(0xa20d);
		// HOpen read/write
		a.leaPc("pb",0);a.w(0x117c,0x0003,0x001b);a.w(0xa200);
		// Write the whole file from the code segment
		a.leaPc("wpb",1);a.w(0x3368,0x0018,0x0018);a.leaPc("data",2);a.w(0x234a,0x0020);a.w(0x237c);a.l(data.length);a.w(0x0024);a.w(0x2049);a.w(0xa003);
		// Close, ExitToShell
		a.leaPc("pb",0);a.w(0xa001);
		a.w(0xa9f4);
		a.label("name");a.pstr("hzoval");
		a.label("pb");a.bytes(new byte[128]);
		a.label("wpb");a.bytes(new byte[128]);
		byte[] fpb=new byte[128];fpb[32]='P';fpb[33]='I';fpb[34]='C';fpb[35]='T';fpb[36]='t';fpb[37]='t';fpb[38]='x';fpb[39]='t';
		a.label("fpb");a.bytes(fpb);
		a.label("data");a.bytes(data);
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();return file;
	}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.pngpict","true");FileManager68k.pngPictureFiles=true; // the property keeps PCARD's static initializer from applying the user's own preference (it may be off) when the class loads during launch
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File out=new File(dir,"hzoval");out.delete();
		File app=build(new File(dir,"PictureSaveApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+15000;
		while(System.currentTimeMillis()<deadline&&!p.finished)Thread.sleep(50);
		if(!p.finished)throw new AssertionError("the program did not finish: "+p.exitMessage);
		if(!out.isFile())throw new AssertionError("the program's file was not written: "+p.exitMessage);
		byte[] host=Files.readAllBytes(out.toPath());
		if(!PictureFile68k.looksLikeImage(host))throw new AssertionError("the PICT file is not a PNG on the host ("+host.length+" bytes): "+p.exitMessage);
		BufferedImage png=javax.imageio.ImageIO.read(out);
		if(png.getWidth()!=100||png.getHeight()!=100)throw new AssertionError("PNG size "+png.getWidth()+"x"+png.getHeight());
		int centre=png.getRGB(50,50)&0xffffff,corner=png.getRGB(2,2)&0xffffff;
		System.out.println("hzoval: "+host.length+" bytes PNG, centre="+Integer.toHexString(centre)+" corner="+Integer.toHexString(corner)+" type="+Integer.toHexString(FinderInfo68k.type(out)));
		if(centre!=0)throw new AssertionError("the oval is not painted: "+Integer.toHexString(centre));
		if(corner!=0xffffff)throw new AssertionError("the corner is not white: "+Integer.toHexString(corner));
		if(FinderInfo68k.type(out)!=PictureFile68k.PNGF)throw new AssertionError("the host file is not typed PNGf");
		if(FinderInfo68k.creator(out)!=ResourceFile68k.fourcc("ttxt"))throw new AssertionError("the program's creator is not kept: "+Integer.toHexString(FinderInfo68k.creator(out)));
		System.out.println("68K picture save test passed.");
		System.exit(0);
	}
}
