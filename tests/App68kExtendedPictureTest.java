import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;

/**
 * An extended version 2 picture draws in the srcRect of its $0C00 header, not in picFrame: the header carries the
 * resolution the drawing commands were recorded at (288 dpi here) and picFrame is the same rectangle at 72 dpi, so
 * DrawPicture maps srcRect onto the destination. Barney Carnage 2.0 stores every screen that way; taken as picFrame
 * its commands landed four times too large and off-screen (a blank white window).
 */
public class App68kExtendedPictureTest {
	/** A 50x50 picture recorded at 288 dpi: srcRect 200x200 and a paintRect over its top-left quarter. */
	static byte[] picture(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		word(o,52);rect(o,0,0,50,50);                                  // picSize, picFrame (72 dpi)
		word(o,0x0011);word(o,0x02ff);                                 // version 2
		word(o,0x0c00);word(o,0xfffe);word(o,0);                       // HeaderOp, extended version, reserved
		longValue(o,0x01200000);longValue(o,0x01200000);               // hRes, vRes: 288.0 dpi (Fixed)
		rect(o,0,0,200,200);longValue(o,0x00000a72);                   // srcRect at that resolution, reserved
		word(o,0x0031);rect(o,0,0,100,100);                            // paintRect over a quarter of srcRect
		word(o,0x00ff);
		return o.toByteArray();
	}
	private static void word(ByteArrayOutputStream o,int v){o.write(v>>8);o.write(v);}
	private static void longValue(ByteArrayOutputStream o,int v){word(o,v>>>16);word(o,v);}
	private static void rect(ByteArrayOutputStream o,int top,int left,int bottom,int right){word(o,top);word(o,left);word(o,bottom);word(o,right);}

	public static void main(String[] args) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);cpu.a[7]=0x00eff000;
		byte[] bytes=picture();
		if(bytes.length!=52)throw new AssertionError("picture is "+bytes.length+" bytes, not 52");
		BufferedImage image=api.quickDraw().renderPictureAtDepth(bytes,32);
		if(image==null||image.getWidth()!=50||image.getHeight()!=50)throw new AssertionError("picture did not render at its 72 dpi frame");
		int inside=image.getRGB(5,5)&0xffffff,outside=image.getRGB(40,40)&0xffffff;
		if(inside!=0)throw new AssertionError(String.format("the painted quarter should be black, not %06x",inside));
		if(outside!=0xffffff)throw new AssertionError(String.format("outside the painted quarter should be white, not %06x - srcRect was ignored and the rect covered the whole picture",outside));
		System.out.println("App68kExtendedPictureTest passed");
	}
}
