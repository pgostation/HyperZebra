import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host pictures as a hosted program sees them ({@link PictureFile68k} through {@link FileManager68k}): a PNG on the
 * host is a 'PICT' file to the program (type, length and a picture that plays back to the same pixels), a PICT file
 * the program creates is saved as PNG under the same name with type PNGf, its SetFInfo(PICT) does not change the
 * host's type, and the preference off leaves PICT files alone. Drives the File Manager with parameter blocks.
 */
public final class App68kPictureFileTest {
	private static final int PB=0x2000,NAME=0x2100,BUFFER=0x4000;
	private static M68kMemory memory;private static M68kCpu cpu;private static FileManager68k fm;
	private static final int PICT=0x50494354,PNGF=0x504E4766;

	public static void main(String[] args) throws Exception {
		File volume=Files.createTempDirectory("hz-pict").toFile();
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		List<File> volumes=new ArrayList<File>(Arrays.asList(volume));List<String> names=new ArrayList<String>(Arrays.asList("Pict"));
		fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,volumes,names);fm.setRequester("Prog");
		FileManager68k.pngPictureFiles=true;

		// a host PNG: red left half, blue right half
		BufferedImage image=new BufferedImage(8,4,BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<4;y++)for(int x=0;x<8;x++)image.setRGB(x,y,x<4?0xff0000:0x0000ff);
		File photo=new File(volume,"photo.png");Files.write(photo.toPath(),PictureFile68k.png(image));

		// the program sees a PICT file: type, length and contents
		int[] info=getFileInfo("photo.png");
		assertEquals(PICT,info[0],"a host PNG is typed PICT for the program");
		int ref=open("photo.png",true);
		int eof=getEof(ref);
		assertEquals(eof,info[2],"GetFInfo by name reports the PICT's length");
		byte[] file=read(ref,eof);close(ref);
		assertEquals(eof,file.length,"the whole PICT file reads");
		byte[] picture=PictureFile68k.pictureOf(file);
		assertTrue(picture!=null,"512-byte header and a picture behind it");
		BufferedImage back=PictureFile68k.renderWithHost(file);
		assertTrue(back!=null&&back.getWidth()==8&&back.getHeight()==4,"the picture plays back at the PNG's size");
		assertEquals(0xff0000,back.getRGB(1,1)&0xffffff,"left pixels red");
		assertEquals(0x0000ff,back.getRGB(6,2)&0xffffff,"right pixels blue");
		assertTrue(PictureFile68k.looksLikeImage(Files.readAllBytes(photo.toPath())),"the host file is still a PNG after a read");

		// a host GIF (usually an animation) is left alone: the program sees the GIF itself, not a PICT of one frame
		File clip=new File(volume,"clip.gif");javax.imageio.ImageIO.write(image,"gif",clip);
		byte[] gif=Files.readAllBytes(clip.toPath());
		info=getFileInfo("clip.gif");
		assertEquals(0x47494666,info[0],"a host GIF keeps its GIFf type for the program");
		assertEquals(gif.length,info[2],"and its own length");
		ref=open("clip.gif",true);
		assertTrue(Arrays.equals(gif,read(ref,getEof(ref))),"the program reads the GIF's own bytes");close(ref);

		// a host JPEG too: classic programs read JPEG themselves (Adobe PageMill showed a PICT behind a .jpg as a broken image)
		File shot=new File(volume,"shot.jpg");javax.imageio.ImageIO.write(image,"jpg",shot);
		byte[] jpeg=Files.readAllBytes(shot.toPath());
		info=getFileInfo("shot.jpg");
		assertEquals(0x4a504547,info[0],"a host JPEG is typed JPEG for the program");
		assertEquals(jpeg.length,info[2],"and keeps its own length");
		ref=open("shot.jpg",true);
		assertTrue(Arrays.equals(jpeg,read(ref,getEof(ref))),"the program reads the JPEG's own bytes");close(ref);

		// the program creates a PICT file: the host gets a PNG of the same name, typed PNGf
		byte[] pict=new byte[512+picture.length];System.arraycopy(picture,0,pict,512,picture.length);
		create("drawing");
		setFileInfo("drawing",PICT,0x74747874);
		ref=open("drawing",false);write(ref,pict);close(ref);
		File drawing=new File(volume,"drawing");
		byte[] host=Files.readAllBytes(drawing.toPath());
		assertTrue(PictureFile68k.looksLikeImage(host),"the new PICT file is a PNG on the host");
		BufferedImage png=javax.imageio.ImageIO.read(drawing);
		assertTrue(png.getWidth()==8&&png.getHeight()==4,"the PNG has the picture's size");
		assertEquals(0xff0000,png.getRGB(0,0)&0xffffff,"the PNG has the picture's pixels");
		assertEquals(PNGF,FinderInfo68k.type(drawing),"the host file is typed PNGf");
		assertEquals(0x74747874,FinderInfo68k.creator(drawing),"the host file keeps the program's creator (not prvw)");
		info=getFileInfo("drawing");
		assertEquals(PICT,info[0],"the program still sees a PICT");
		assertEquals(0x74747874,info[1],"...of its own creator");
		ref=open("drawing",true);byte[] again=read(ref,getEof(ref));close(ref);
		assertTrue(PictureFile68k.pictureOf(again)!=null,"the program reads its picture back as a PICT");
		setFileInfo("drawing",PICT,0x64726177); // 'draw': the program re-types its file
		assertEquals(PNGF,FinderInfo68k.type(drawing),"SetFInfo(PICT) keeps the host's PNGf");
		assertEquals(0x64726177,FinderInfo68k.creator(drawing),"...but the creator goes through");

		// the type arrives after the close (a program that sets it last): converted then
		create("late");
		ref=open("late",false);write(ref,pict);close(ref);
		assertTrue(!PictureFile68k.looksLikeImage(Files.readAllBytes(new File(volume,"late").toPath())),"untyped: still a PICT");
		setFileInfo("late",PICT,0x74747874);
		assertTrue(PictureFile68k.looksLikeImage(Files.readAllBytes(new File(volume,"late").toPath())),"typed PICT afterwards: now a PNG");
		assertEquals(0x74747874,FinderInfo68k.creator(new File(volume,"late")),"its creator kept too");
		// a picture saved without a creator is Preview's on the host
		create("nocreator");
		setFileInfo("nocreator",PICT,0);
		ref=open("nocreator",false);write(ref,pict);close(ref);
		assertEquals(PNGF,FinderInfo68k.type(new File(volume,"nocreator")),"no creator: typed PNGf");
		assertEquals(0x70727677,FinderInfo68k.creator(new File(volume,"nocreator")),"no creator: prvw");

		// bytes that are not a picture in a PICT-typed file stay as they are
		create("bogus.pict");
		ref=open("bogus.pict",false);write(ref,new byte[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16});close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"bogus.pict").toPath()),new byte[]{1,2,3,4,5,6,7,8,9,10,11,12,13,14,15,16}),"not a picture: untouched");

		// a program that keeps its file open until it quits: closeAll converts
		create("open.pict");
		ref=open("open.pict",false);write(ref,pict);
		fm.closeAll();
		assertTrue(PictureFile68k.looksLikeImage(Files.readAllBytes(new File(volume,"open.pict").toPath())),"closeAll finishes the conversion");

		// the preference off: PICT stays PICT, and a PNG is a PNG
		FileManager68k.pngPictureFiles=false;
		create("classic.pict");
		ref=open("classic.pict",false);write(ref,pict);close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"classic.pict").toPath()),pict),"preference off: a plain PICT file");
		File photo2=new File(volume,"photo2.png");Files.write(photo2.toPath(),PictureFile68k.png(image));
		info=getFileInfo("photo2.png");
		assertEquals(PNGF,info[0],"preference off: a PNG is typed PNGf");
		ref=open("photo2.png",true);assertEquals((int)photo2.length(),getEof(ref),"preference off: PNG bytes as they are");close(ref);
		FileManager68k.pngPictureFiles=true;

		System.out.println("App68kPictureFileTest passed");
	}

	private static void name(String name) throws Exception {byte[] b=name.getBytes(StandardCharsets.US_ASCII);memory.writeByte(NAME,b.length);memory.load(NAME+1,b);}
	private static void call(int trap) throws Exception {cpu.a[0]=PB;fm.handle(cpu,trap);}
	private static int result(){return (short)cpu.d[0];}
	private static void create(String file) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);call(0xa008);assertEquals(0,result(),"Create "+file);}
	private static int open(String file,boolean readOnly) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeByte(PB+27,readOnly?1:3);call(0xa000);assertEquals(0,result(),"Open "+file);return (short)memory.readWord(PB+24);}
	private static void close(int ref) throws Exception {memory.writeWord(PB+24,ref);call(0xa001);assertEquals(0,result(),"Close");}
	private static int getEof(int ref) throws Exception {memory.writeWord(PB+24,ref);call(0xa011);assertEquals(0,result(),"GetEOF");return memory.readLong(PB+28);}
	private static byte[] read(int ref,int count) throws Exception {memory.writeWord(PB+24,ref);memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,count);memory.writeWord(PB+44,1);memory.writeLong(PB+46,0);call(0xa002);int actual=memory.readLong(PB+40);return memory.readBytes(BUFFER,actual);}
	private static void write(int ref,byte[] data) throws Exception {memory.writeWord(PB+24,ref);memory.load(BUFFER,data);memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,data.length);memory.writeWord(PB+44,0);memory.writeLong(PB+46,0);call(0xa003);assertEquals(0,result(),"Write");assertEquals(data.length,memory.readLong(PB+40),"Write count");}
	/** {type, creator, data fork length} from GetFInfo by name. */
	private static int[] getFileInfo(String file) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeWord(PB+28,0);call(0xa00c);assertEquals(0,result(),"GetFInfo "+file);return new int[]{memory.readLong(PB+32),memory.readLong(PB+36),memory.readLong(PB+54)};}
	private static void setFileInfo(String file,int type,int creator) throws Exception {getFileInfo(file);memory.writeLong(PB+32,type);memory.writeLong(PB+36,creator);call(0xa00d);assertEquals(0,result(),"SetFInfo "+file);}
	private static void assertTrue(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	private static void assertEquals(Object expected,Object actual,String message){if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(message+": expected "+expected+" but was "+actual);}
}
