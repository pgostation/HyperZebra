import java.awt.image.BufferedImage;
import java.util.Arrays;

/** Reject header-only CD script pictures without treating the next script record as PICT opcodes. */
public class App68kPictureVersionTest {
	private static byte[] picture(byte[] commands){
		byte[] bytes=new byte[10+commands.length];bytes[0]=(byte)(bytes.length>>8);bytes[1]=(byte)bytes.length;
		bytes[7]=20;bytes[9]=20;System.arraycopy(commands,0,bytes,10,commands.length);return bytes;
	}
	private static void assertPixel(Mac68kApi api,byte[] bytes,int expected) throws Exception {
		BufferedImage image=api.quickDraw().renderPictureAtDepth(bytes,32);
		if(image==null||(image.getRGB(5,5)&0xffffff)!=expected)throw new AssertionError("unexpected picture contents");
	}
	/** Version 1: (a black PaintRect,) then a 16-pixel BitsRect row, 8 black bits then 8 white, in the given mode. */
	private static byte[] arithmeticBits(int mode,boolean blackFirst){
		java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream();o.write(0x11);o.write(1);
		if(blackFirst)o.writeBytes(new byte[]{0x31,0,0,0,0,0,20,0,20});
		o.writeBytes(new byte[]{(byte)0x90,0,2, 0,0,0,0,0,1,0,16, 0,0,0,0,0,1,0,16, 0,0,0,0,0,1,0,16, 0,(byte)mode, (byte)0xff,0, (byte)0xff});
		return o.toByteArray();
	}
	public static void main(String[] args) throws Exception {
		Mac68kApi api=new Mac68kApi(new M68kMemory());
		// Script G's header declares 380 bytes, but is immediately followed by script records ($69, $4E...).
		byte[] bad=Arrays.copyOf(picture(java.util.HexFormat.of().parseHex("000069000004003ad6704e00000c0014000ad670003ad6700000")),380);
		bad[0]=1;bad[1]=0x7c;assertPixel(api,bad,0xffffff);
		assertPixel(api,picture(new byte[]{0x11}),0xffffff);
		assertPixel(api,picture(new byte[]{0x11,3,0x31,0,0,0,0,0,20,0,20,(byte)0xff}),0xffffff);
		byte[] valid={0x11,1,0x31,0,0,0,0,0,20,0,20,(byte)0xff};
		assertPixel(api,picture(valid),0);
		byte[] padded=new byte[30+valid.length];System.arraycopy(valid,0,padded,30,valid.length);
		assertPixel(api,picture(padded),0);
		byte[] version2={0,0,0,0,0,0x11,2,(byte)0xff,0,0x31,0,0,0,0,0,20,0,20,0,(byte)0xff};
		assertPixel(api,picture(version2),0);
		byte[] comment={(byte)0xa1,0,0,0,2,0x11,3}; // comment contents are not a VersionOp
		byte[] commented=Arrays.copyOf(comment,comment.length+valid.length);System.arraycopy(valid,0,commented,comment.length,valid.length);
		assertPixel(api,picture(commented),0);
		// Without a VersionOp a picture is version 1 and draws once its clip is set (measured on Mac OS 9.0): pages of documents
		// that are version 2 opcodes without the header ($001E, $0001 clip, $0031 PaintRect), a comment before them or not.
		byte[] unversioned=java.util.HexFormat.of().parseHex("001e0001000a0000000000140014"+"00310000000000140014"+"00ff");
		assertPixel(api,picture(unversioned),0);
		byte[] kind=java.util.HexFormat.of().parseHex("00a00098"),noted=Arrays.copyOf(kind,kind.length+unversioned.length);System.arraycopy(unversioned,0,noted,kind.length,unversioned.length);
		assertPixel(api,picture(noted),0);
		assertPixel(api,picture(java.util.HexFormat.of().parseHex("001e"+"00310000000000140014"+"00ff")),0xffffff); // no clip: nothing is drawn
		// A genuinely unsupported opcode in a versioned picture must still be reported.
		try{api.quickDraw().renderPictureAtDepth(picture(new byte[]{0x11,1,(byte)0xd6,(byte)0xff}),32);throw new AssertionError("unsupported opcode was hidden");}
		catch(M68kCpuException expected){if(!expected.getMessage().contains("$D6"))throw expected;}
		// A 1-bit BitsRect in an arithmetic mode acts like transferInk: in a 1-bit world as the boolean mode of a basic port
		// (addMax = srcBic: over black, its black bits clear to white), in a colour world through the port's colours (transparent
		// leaves the white bits). It took mode & 7 before (addMax as notSrcOr, transparent as notSrcCopy).
		BufferedImage addMax=api.quickDraw().renderPictureAtDepth(picture(arithmeticBits(37,true)),1);
		if((addMax.getRGB(1,0)&0xffffff)!=0xffffff||(addMax.getRGB(12,0)&0xffffff)!=0)throw new AssertionError("addMax bitmap in a 1-bit world is srcBic");
		BufferedImage transparent=api.quickDraw().renderPictureAtDepth(picture(arithmeticBits(36,false)),32);
		if((transparent.getRGB(1,0)&0xffffff)!=0||(transparent.getRGB(12,0)&0xffffff)!=0xffffff)throw new AssertionError("transparent bitmap draws its black bits only");
		System.out.println("App68kPictureVersionTest passed");
	}
}
