import java.awt.image.BufferedImage;
import java.io.DataOutputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;

/**
 * What the externals of XCMDs_basilisk2 (Oct 23 2026: The Yennie eXternals, UDI's UxCardImage2Res "What's TransfarMode" and
 * UxGetFileIcon) need from QuickDraw, the Menu Manager, PICT buttons, the System's icons and the desktop database: a hilite-mode
 * InvertRect that toggles at every depth (colorHilite on a 16-bit screen), a picture MDEF whose items are one PICT each
 * (pictMDEF) taken as graphical, srcXor/notSrcXor PICT buttons that invert the card under them, the special icon families of
 * the System, HyperCard's application and stack icons for 'WILD', and one walk of the volumes for every creator. Headless; all
 * fixtures are made here.
 */
public class App68kBasilisk2GraphicsTest {
	private static final int TOP=0x00fff000;
	private static int pc=0x1000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-basilisk2-graphics").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			for(int depth:new int[]{16,8,4,32})hiliteToggles(stack,depth);
			pictureMdefIsGraphical(stack);
			xorPictureButton(dir);
			specialIconFamilies();
			hyperCardDesktopIcons(stack);
			creatorWalk(stack,new File(dir,"walk"));
		}finally{deleteTree(dir);}
		System.out.println("App68kBasilisk2GraphicsTest passed");
		System.exit(0);
	}

	/** Hilite mode compares pixel values at the destination's depth: the second InvertRect after clearing HiliteMode's bit takes
	 *  the highlight colour back to the background, though #CCCCFF reads back as #CDCDFF at 16 bits and as the nearest entry of
	 *  the colour table at 4 and 8 bits (Yennie's colorHilite button stayed light blue). */
	static void hiliteToggles(OStack stack,int depth) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int bounds=memory.allocate(8,2),result=memory.allocate(4,2),rgb=memory.allocate(6,2);
		memory.writeWord(bounds,0);memory.writeWord(bounds+2,0);memory.writeWord(bounds+4,4);memory.writeWord(bounds+6,4);
		cpu.a[7]=TOP-22;memory.writeLong(cpu.a[7],0);memory.writeLong(cpu.a[7]+4,0);memory.writeLong(cpu.a[7]+8,0);memory.writeLong(cpu.a[7]+12,bounds);memory.writeWord(cpu.a[7]+16,depth);memory.writeLong(cpu.a[7]+18,result);cpu.d[0]=0;
		call(api,cpu,0xab1d); // NewGWorld
		int world=memory.readLong(result);check(world!=0,"NewGWorld "+depth+" bits");
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],0);memory.writeLong(cpu.a[7]+4,world);cpu.d[0]=6;call(api,cpu,0xab1d); // SetGWorld
		memory.writeWord(rgb,0xcccc);memory.writeWord(rgb+2,0xcccc);memory.writeWord(rgb+4,0xffff);
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],rgb);call(api,cpu,0xaa22); // HiliteColor(#CCCCFF)
		cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],bounds);call(api,cpu,0xa8a3); // EraseRect
		check(pixel(memory,api,cpu,rgb)==0xffffff,depth+" bits: erased to white");
		int[] seen=new int[3];
		for(int i=0;i<3;i++){
			memory.writeByte(0x938,memory.readByte(0x938)&0x7f); // BitClr(HiliteMode, pHiliteBit)
			cpu.a[7]=TOP-4;memory.writeLong(cpu.a[7],bounds);call(api,cpu,0xa8a4); // InvertRect
			seen[i]=pixel(memory,api,cpu,rgb);
		}
		check(seen[0]!=0xffffff&&seen[0]!=0,depth+" bits: the first hilite paints the highlight colour ("+Integer.toHexString(seen[0])+")");
		check(seen[1]==0xffffff,depth+" bits: the second hilite takes it back to white ("+Integer.toHexString(seen[1])+")");
		check(seen[2]==seen[0],depth+" bits: and the third hilites again");
	}
	private static int pixel(M68kMemory memory,Mac68kApi api,M68kCpu cpu,int rgb) throws Exception {
		cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],rgb);memory.writeWord(cpu.a[7]+4,1);memory.writeWord(cpu.a[7]+6,1);call(api,cpu,0xaa17); // GetCPixel(1,1,rgb)
		return (memory.readWord(rgb)>>>8)<<16|(memory.readWord(rgb+2)>>>8)<<8|memory.readWord(rgb+4)>>>8;
	}

	/** A custom MDEF over text items is graphical when its mDrawMsg draws a picture, even with one region per item (Yennie's
	 *  pictMDEF: the items are PICT IDs); one that draws no picture or icon stays a text menu. */
	static void pictureMdefIsGraphical(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		byte[] picture={0,14, 0,0,0,0,0,10,0,10, 0x11,0x01, (byte)0xff,0};
		int pictureHandle=api.createHandle(picture);
		java.lang.reflect.Method graphical=MenuManager68k.class.getDeclaredMethod("graphicalMdef",int.class,int.class,int[].class);graphical.setAccessible(true);
		for(boolean draws:new boolean[]{true,false}){
			Mini68kAssembler a=new Mini68kAssembler(0);
			a.w(0x302f,0x0014);a.branch(0x66,"choose");       // MOVE.W message,D0; BNE choose
			if(draws){a.w(0x2f3c);a.l(pictureHandle);a.w(0x2f2f,0x0010,0xa8f6);} // DrawPicture(picture, menuRect)
			a.branch(0x60,"done");
			a.label("choose");a.w(0x0c40,0x0001);a.branch(0x66,"done"); // mChooseMsg: whichItem = 1 wherever the point is
			a.w(0x206f,0x0004,0x30bc,0x0001);
			a.label("done");a.w(0x205f,0x4fef,0x0012,0x4ed0); // pop the 18 bytes of arguments and return
			int code=api.createHandle(a.assemble());
			int title=memory.allocate(8,2);memory.load(title,new byte[]{1,'P'});
			cpu.a[7]=TOP-10;memory.writeLong(cpu.a[7],title);memory.writeWord(cpu.a[7]+4,233);call(api,cpu,0xa931); // NewMenu(233, "P")
			int menu=memory.readLong(TOP-4);check(menu!=0,"NewMenu");
			int items=memory.allocate(32,2);memory.load(items,new byte[]{17,'1','7','4','4','0',';','1','1','9','7','3',';','2','4','6','2','4'});
			cpu.a[7]=TOP-8;memory.writeLong(cpu.a[7],items);memory.writeLong(cpu.a[7]+4,menu);call(api,cpu,0xa933); // AppendMenu
			memory.writeLong(memory.readLong(menu)+6,code); // menuProc: the MDEF
			boolean answer=(Boolean)graphical.invoke(api.application().menus,menu,3,new int[]{40,30});
			check(answer==draws,draws?"an MDEF that draws a picture per item is graphical":"an MDEF that draws no picture stays a text menu");
		}
	}

	/** A srcXor PICT (a PICT button, icon -1) inverts what is under its black bits where it draws nothing itself: the image keeps
	 *  them black (as on white) and carries the mask, and the button's icon inverts the card there (What's TransfarMode). */
	static void xorPictureButton(File dir) throws Exception {
		File xor=bitsPicture(new File(dir,"xor.pict"),2,1),copy=bitsPicture(new File(dir,"copy.pict"),0,1),twice=bitsPicture(new File(dir,"twice.pict"),2,2);
		BufferedImage image=PictureFile.loadPICT(xor.getPath());
		check(image!=null&&image.getWidth()==16&&image.getHeight()==8,"the srcXor PICT loads");
		check(image.getRGB(2,2)==0xff000000,"its black bits show black on their own (as drawn on white)");
		BufferedImage mask=PictureFile.invertMask(image);
		check(mask!=null&&(mask.getRGB(2,2)>>>24)==255&&(mask.getRGB(12,2)>>>24)==0,"the inverted pixels are in the mask");
		check(PictureFile.invertMask(PictureFile.loadPICT(copy.getPath()))==null,"a srcCopy PICT has no mask");
		BufferedImage twiceImage=PictureFile.loadPICT(twice.getPath());
		check(PictureFile.invertMask(twiceImage)==null||(PictureFile.invertMask(twiceImage).getRGB(2,2)>>>24)==0,"inverted twice is the card again");
		check((twiceImage.getRGB(2,2)>>>24)==0,"and draws nothing there");
		javax.swing.Icon icon=PictureFile.invertingIcon(new javax.swing.ImageIcon(image),image);
		BufferedImage card=new BufferedImage(16,8,BufferedImage.TYPE_INT_RGB);java.awt.Graphics2D g=card.createGraphics();
		g.setColor(java.awt.Color.BLACK);g.fillRect(0,0,16,8);icon.paintIcon(null,g,0,0);g.dispose();
		check((card.getRGB(2,2)&0xffffff)==0xffffff,"over a black card the flower's black bits come out white");
		check((card.getRGB(12,2)&0xffffff)==0,"and the rest of the card stays black");
	}
	/** A version 2 PICT, 16x8, of {@code times} 1-bit BitsRect opcodes in {@code mode}: the left half black, the right half white. */
	private static File bitsPicture(File file,int mode,int times) throws Exception {
		try(DataOutputStream out=new DataOutputStream(new FileOutputStream(file))){
			out.write(new byte[512]);out.writeShort(0);out.writeShort(0);out.writeShort(0);out.writeShort(8);out.writeShort(16);
			out.writeShort(0x0011);out.writeShort(0x02ff);out.writeShort(0x0c00);out.writeShort(0xfffe);out.writeShort(0);
			out.writeInt(72<<16);out.writeInt(72<<16);out.writeShort(0);out.writeShort(0);out.writeShort(8);out.writeShort(16);out.writeInt(0);
			for(int t=0;t<times;t++){
				out.writeShort(0x0090);out.writeShort(2); // BitsRect, rowBytes 2 (a BitMap)
				for(int r=0;r<3;r++){out.writeShort(0);out.writeShort(0);out.writeShort(8);out.writeShort(16);} // bounds, srcRect, dstRect
				out.writeShort(mode);
				for(int y=0;y<8;y++){out.writeByte(0xff);out.writeByte(0);}
			}
			out.writeShort(0x00ff);
		}
		return file;
	}

	/** The System's special icon families (Icons.h IDs, the 'MACS' bundle's zsys/INIT/CLIP and the Finder's), drawn by HyperZebra. */
	static void specialIconFamilies() throws Exception {
		ResourceFile68k f=new ResourceFile68k(null);SystemIcons68k.addTo(f);
		int[] ids={-3981,-3982,-3976,-3974,-3973,-3968,-3971,-3989,-16415,-16494,-16509,-16482,-4000,-3999};
		String[] types={"ICN#","icl8","icl4","ics#","ics8","ics4"};int[] sizes={256,1024,512,64,256,128};
		for(int id:ids)for(int i=0;i<types.length;i++){
			ResourceFile68k.Resource r=f.get(ResourceFile68k.fourcc(types[i]),id);
			check(r!=null&&r.data().length==sizes[i],types[i]+" "+id+" in the System file");
		}
		java.util.Set<String> pictures=new java.util.HashSet<String>();
		for(int id:ids)pictures.add(java.util.Arrays.toString(f.get(ResourceFile68k.fourcc("icl8"),id).data()));
		check(pictures.size()==ids.length,"every family has a picture of its own");
		for(String type:new String[]{"INIT","CLIP","zsys","FNDR"})
			check(SystemIcons68k.systemFileIcon(ResourceFile68k.fourcc(type),ResourceFile68k.fourcc("ICN#"))!=null,"'MACS' "+type+" has an icon");
	}

	/** PBDTGetIcon for HyperCard's creator: an application and a stack icon of HyperZebra's own, no walk of the disk. */
	static void hyperCardDesktopIcons(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory memory=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int pb=memory.allocate(128,2),buffer=memory.allocate(1024,2);
		byte[][] got=new byte[2][];
		String[] types={"APPL","STAK","TEXT"};
		for(int i=0;i<types.length;i++){
			memory.fill(pb,128,0);memory.writeLong(pb+32,buffer);memory.writeLong(pb+36,1024);memory.writeByte(pb+45,3); // kLarge8BitIcon
			memory.writeLong(pb+52,ResourceFile68k.fourcc("WILD"));memory.writeLong(pb+56,ResourceFile68k.fourcc(types[i]));
			cpu.a[0]=pb;cpu.d[0]=0x23;long started=System.nanoTime();call(api,cpu,0xa260);
			int error=(short)memory.readWord(pb+16);
			if(i<2){check(error==0&&memory.readLong(pb+40)==1024,"PBDTGetIcon WILD/"+types[i]+": "+error);got[i]=memory.readBytes(buffer,1024);}
			else check(error==-5012,"WILD/TEXT has no icon: "+error);
			check(System.nanoTime()-started<500_000_000L,"answered at once");
		}
		check(!java.util.Arrays.equals(got[0],got[1]),"the application and the stack look different");
		check(SystemIcons68k.hyperCardIcon(ResourceFile68k.fourcc("STAK"),ResourceFile68k.fourcc("ics#")).length==64,"a small stack icon too");
	}

	/** One walk indexes every creator: the application wins over a file with a bundle of the same creator. */
	static void creatorWalk(OStack stack,File root) throws Exception {
		Object[] v=vm(stack);Mac68kApi api=(Mac68kApi)v[1];
		File apps=new File(root,"Apps");apps.mkdirs();
		withFinderInfo(new File(apps,"Zebra Extra"),"zxtr","Zbr1",0x2000);
		withFinderInfo(new File(apps,"Zebra"),"APPL","Zbr1",0x2000);
		withFinderInfo(new File(apps,"Other"),"APPL","Zbr2",0);
		FileManager68k fm=api.application().files.fileManager;
		java.lang.reflect.Method walk=FileManager68k.class.getDeclaredMethod("walkCreators",java.util.ArrayDeque.class);walk.setAccessible(true);
		java.lang.reflect.Method pick=FileManager68k.class.getDeclaredMethod("pickWithCreator",java.util.Map.class,int.class,int.class,int.class);pick.setAccessible(true);
		java.util.ArrayDeque<File[]> roots=new java.util.ArrayDeque<File[]>();roots.add(new File[]{root,null,null,null,null,null,null});
		Object index=walk.invoke(fm,roots);
		File owner=(File)pick.invoke(null,index,ResourceFile68k.fourcc("Zbr1"),1,2),bundle=(File)pick.invoke(null,index,ResourceFile68k.fourcc("Zbr1"),1,1);
		check(owner!=null&&owner.getName().equals("Zebra"),"the bundle owner is the application: "+owner);
		check(bundle!=null,"a file with a bundle is found by creator");
		check(pick.invoke(null,index,ResourceFile68k.fourcc("Zbr2"),1,0)!=null,"another creator from the same walk");
		check(pick.invoke(null,index,ResourceFile68k.fourcc("Zbr3"),1,0)==null,"an unknown creator: none");
	}
	/** An empty data fork with Finder info in an AppleDouble sidecar (the walk only reads files with a fork or sidecar). */
	private static void withFinderInfo(File file,String type,String creator,int flags) throws Exception {
		Files.write(file.toPath(),new byte[]{0});
		java.io.ByteArrayOutputStream b=new java.io.ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(b);
		out.writeInt(0x00051607);out.writeInt(0x00020000);out.write(new byte[16]);out.writeShort(1);
		out.writeInt(9);out.writeInt(26+12);out.writeInt(32); // Finder info entry
		out.write(type.getBytes("ISO-8859-1"));out.write(creator.getBytes("ISO-8859-1"));out.writeShort(flags);out.write(new byte[22]);
		Files.write(new File(file.getParentFile(),"._"+file.getName()).toPath(),b.toByteArray());
	}

	// ------------------------------------------------------------------ helpers

	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox is set up
		return new Object[]{memory,api,cpu};
	}
	private static void call(Mac68kApi api,M68kCpu cpu,int trap) throws Exception {pc+=2;api.handle(cpu,trap,pc);}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
