import java.awt.Toolkit;
import java.awt.datatransfer.DataFlavor;
import java.awt.datatransfer.Transferable;
import java.awt.datatransfer.UnsupportedFlavorException;
import java.awt.image.BufferedImage;
import java.io.File;

/**
 * The desk scrap and the host clipboard exchange pictures as well as text. The program records a 30x20 picture with a
 * black rectangle in its top-left, puts it and the text "hi" on the scrap: the host clipboard must then hold that text
 * and an image with the black rectangle. Its event loop keeps pasting the scrap's PICT into its window; when the test
 * puts a red/blue image and new text on the host clipboard, the window must show red and blue. Run with a display.
 */
public class App68kClipboardTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header: first JT entry offset 0, 1 entry
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);            // PEA -4(A5); _InitGraf
		a.w(0xa8fe,0xa912,0xa930,0xa9cc);     // _InitFonts _InitWindows _InitMenus _TEInit
		a.w(0x42a7,0xa97b,0xa850);            // CLR.L -(SP); _InitDialogs; _InitCursor
		a.w(0x598f,0x42a7);a.peaPc("bounds");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,0x0002,0x2f3c,0xffff,0xffff,0x3f3c,0x0000,0x42a7,0xa913); // NewWindow(visible, plainDBox, behind -1)
		a.w(0x2b5f,0xff5c);                   // MOVE.L (SP)+,-164(A5)
		a.w(0x2f2d,0xff5c,0xa873);            // SetPort(window)
		// record the picture: a black rectangle in the top-left of a 30x20 frame
		a.w(0x598f);a.peaPc("frame");a.w(0xa8f3,0x285f); // OpenPicture(frame) -> A4
		a.peaPc("black");a.w(0xa8a2);         // PaintRect((0,0,10,15))
		a.w(0xa8f4);                          // ClosePicture
		// ZeroScrap; PutScrap(GetHandleSize(pict), 'PICT', *pict); PutScrap(2, 'TEXT', "hi")
		a.w(0x598f,0xa9fc,0x588f);
		a.w(0x598f,0x204c,0xa025,0x2f00,0x2f3c,0x5049,0x4354,0x2f14,0xa9fe,0x588f);
		a.w(0x598f,0x2f3c,0x0000,0x0002,0x2f3c,0x5445,0x5854);a.peaPc("text");a.w(0xa9fe,0x588f);
		a.w(0x4280,0xa122,0x2648);            // CLR.L D0; _NewHandle -> A3 (GetScrap destination)
		a.label("loop");
		a.w(0x558f,0x3f3c,0xffff,0x486d,0xff60,0x2f3c,0x0000,0x000a,0x42a7,0xa860); // WaitNextEvent(everyEvent,&event,10,nil)
		a.w(0x4a5f);                          // TST.W (SP)+
		// paste: if GetScrap(A3, 'PICT', &offset) > 0 then DrawPicture(A3, dest)
		a.w(0x598f,0x2f0b,0x2f3c,0x5049,0x4354,0x486d,0xff38,0xa9fd,0x201f);
		a.branch(0x6f,"loop");                // BLE loop
		a.w(0x2f0b);a.peaPc("dest");a.w(0xa8f6);
		a.branch(0x60,"loop");
		a.label("bounds");a.w(60,60,260,360);
		a.label("title");a.pstr("Clipboard");
		a.label("frame");a.w(0,0,20,30);
		a.label("black");a.w(0,0,10,15);
		a.label("dest");a.w(100,100,124,140);
		a.label("text");a.bytes("hi".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
		return a.assemble();
	}

	/** Text and an image together, as a host application's Copy leaves them. */
	static final class HostContents implements Transferable {
		final String text;final BufferedImage image;
		HostContents(String text,BufferedImage image){this.text=text;this.image=image;}
		@Override public DataFlavor[] getTransferDataFlavors(){return new DataFlavor[]{DataFlavor.stringFlavor,DataFlavor.imageFlavor};}
		@Override public boolean isDataFlavorSupported(DataFlavor flavor){return DataFlavor.stringFlavor.equals(flavor)||DataFlavor.imageFlavor.equals(flavor);}
		@Override public Object getTransferData(DataFlavor flavor) throws UnsupportedFlavorException {
			if(DataFlavor.stringFlavor.equals(flavor))return text;if(DataFlavor.imageFlavor.equals(flavor))return image;throw new UnsupportedFlavorException(flavor);}
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ClipboardApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		java.awt.datatransfer.Clipboard clipboard=Toolkit.getDefaultToolkit().getSystemClipboard();
		clipboard.setContents(new java.awt.datatransfer.StringSelection("before"),null);
		MacApp68k process=MacApp68k.launch(file,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(process.toolbox==null||process.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(process.toolbox==null||process.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not open a window: "+process.exitMessage);
		WindowManager68k.Window w=process.toolbox.windows.order.get(0);

		// 68K -> host: the program's Copy reaches the host clipboard as text and an image
		Object image=null;String text=null;deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline){
			if(clipboard.isDataFlavorAvailable(DataFlavor.imageFlavor)&&clipboard.isDataFlavorAvailable(DataFlavor.stringFlavor)){image=clipboard.getData(DataFlavor.imageFlavor);text=(String)clipboard.getData(DataFlavor.stringFlavor);if("hi".equals(text))break;}
			Thread.sleep(100);
		}
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(!"hi".equals(text))throw new AssertionError("the scrap's TEXT did not reach the host clipboard: "+text);
		if(!(image instanceof java.awt.Image))throw new AssertionError("the scrap's PICT did not reach the host clipboard as an image");
		BufferedImage copy=new BufferedImage(((java.awt.Image)image).getWidth(null),((java.awt.Image)image).getHeight(null),BufferedImage.TYPE_INT_RGB);
		copy.getGraphics().drawImage((java.awt.Image)image,0,0,null);
		System.out.println("host image "+copy.getWidth()+"x"+copy.getHeight()+" (5,5)="+Integer.toHexString(copy.getRGB(5,5)&0xffffff)+" (25,15)="+Integer.toHexString(copy.getRGB(25,15)&0xffffff));
		if(copy.getWidth()!=30||copy.getHeight()!=20)throw new AssertionError("the host image does not have the picture frame's size");
		if((copy.getRGB(5,5)&0xffffff)!=0)throw new AssertionError("the painted rectangle is not black in the host image");
		if((copy.getRGB(25,15)&0xffffff)!=0xffffff)throw new AssertionError("the unpainted part is not white in the host image");
		// the program pastes its own picture meanwhile: black where the rectangle lands, white elsewhere
		deadline=System.currentTimeMillis()+5000;
		while(System.currentTimeMillis()<deadline&&App68kHiddenWindowTest.pixel(process,w.record,102,102)!=0)Thread.sleep(100);
		if(App68kHiddenWindowTest.pixel(process,w.record,102,102)!=0)throw new AssertionError("the program did not paste its own picture");

		// host -> 68K: an image copied on the host becomes the scrap's PICT
		BufferedImage host=new BufferedImage(40,24,BufferedImage.TYPE_INT_ARGB);
		for(int y=0;y<24;y++)for(int x=0;x<40;x++)host.setRGB(x,y,x<20?0xffff0000:0xff0000ff);
		clipboard.setContents(new HostContents("host",host),null);
		deadline=System.currentTimeMillis()+5000;int left=0,right=0;
		while(System.currentTimeMillis()<deadline){left=App68kHiddenWindowTest.pixel(process,w.record,110,105);right=App68kHiddenWindowTest.pixel(process,w.record,130,115);if(left==0xff0000&&right==0x0000ff)break;Thread.sleep(100);}
		System.out.println("pasted host image: left="+Integer.toHexString(left)+" right="+Integer.toHexString(right));
		if(process.finished)throw new AssertionError("the application stopped: "+process.exitMessage);
		if(left!=0xff0000||right!=0x0000ff)throw new AssertionError("the host image was not pasted through the scrap");
		System.out.println("68K clipboard test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
