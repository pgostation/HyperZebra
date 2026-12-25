import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * The text in a program's PICT resources (PictTranslation): the opcodes of version 1 and 2 pictures are stepped over and
 * their text opcodes found; strings translated in place keep version 2 opcodes at even offsets (the VM plays the result);
 * places drawn anew as a 1-bit BitMap or 32-bit direct pixels come out of the VM's own DrawPicture; an extended header's
 * space is where they go; translated() takes the strings' translations from the cache and leaves a PICT with nothing
 * translated alone.
 */
public class PictTranslationTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}
	static void equal(Object expected,Object actual,String what){check(expected.equals(actual),what+" (expected ["+expected+"], got ["+actual+"])");}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static void word(ByteArrayOutputStream o,int v){o.write(v>>8);o.write(v);}
	static void rect(ByteArrayOutputStream o,int top,int left,int bottom,int right){word(o,top);word(o,left);word(o,bottom);word(o,right);}
	static void text(ByteArrayOutputStream o,String s){o.write(s.length());o.writeBytes(s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));}
	static byte[] done(ByteArrayOutputStream o){byte[] d=o.toByteArray();d[0]=(byte)(d.length>>8);d[1]=(byte)d.length;return d;}

	/** Version 1, 40x100: a black PaintRect over all of it, then "Hello" (LongText) and " World" (DHText). */
	static byte[] version1(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		word(o,0);rect(o,0,0,40,100);
		o.write(0x11);o.write(0x01);
		o.write(0x31);rect(o,0,0,40,100);
		o.write(0x28);word(o,20);word(o,10);text(o,"Hello");
		o.write(0x29);o.write(30);text(o," World");
		o.write(0xFF);
		return done(o);
	}
	/** Version 2 (extended header, 72 dpi), 40x100: a header, a red RGBForeColor PaintRect, "Odd" (LongText: odd length, a pad byte follows). */
	static byte[] version2(int scale){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		word(o,0);rect(o,0,0,40,100);
		word(o,0x0011);word(o,0x02FF);
		word(o,0x0C00);word(o,0xFFFE);word(o,0);o.writeBytes(new byte[]{0,(byte)(72*scale),0,0,0,(byte)(72*scale),0,0});rect(o,0,0,40*scale,100*scale);o.writeBytes(new byte[4]);
		word(o,0x001A);word(o,0xFFFF);word(o,0);word(o,0); // RGBFgCol red
		word(o,0x0031);rect(o,0,0,40*scale,100*scale);
		word(o,0x001A);word(o,0);word(o,0);word(o,0);
		word(o,0x0028);word(o,20*scale);word(o,10*scale);text(o,"Odd");
		if(o.size()%2!=0)o.write(0);
		word(o,0x00FF);
		return done(o);
	}

	static void run() throws Exception {
		File dir=Files.createTempDirectory("hz-pict-translation").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);
		M68kCpu cpu=new M68kCpu(memory,0x1000,api);cpu.a[7]=0x00eff000;

		// --- the opcodes
		byte[] v1=version1();
		PictTranslation.Pict p1=PictTranslation.read(v1);
		check(p1!=null&&p1.version==1&&p1.ops!=null,"a version 1 picture is read and its opcodes stepped over");
		equal(Arrays.asList("Hello"," World"),p1.runs(StackTextEncoding.ROMAN),"its text opcodes' strings");
		equal(v1.length-1,p1.end,"its end opcode");
		check(p1.image.getWidth()==100&&p1.image.getHeight()==40,"the host decodes it at its frame's size");
		byte[] v2=version2(1);
		PictTranslation.Pict p2=PictTranslation.read(v2);
		check(p2!=null&&p2.version==2&&p2.ops!=null,"a version 2 picture too");
		equal(Arrays.asList("Odd"),p2.runs(StackTextEncoding.ROMAN),"its strings");
		check(PictTranslation.read(new byte[]{0,12,0,0,0,0,0,10,0,10,0x55,0x55})==null,"not a picture: nothing");

		// --- strings replaced: a version 2 opcode after an odd string still starts at an even offset
		Map<PictTranslation.Op,byte[]> strings=new HashMap<PictTranslation.Op,byte[]>();
		for(PictTranslation.Op o:p2.ops)if(o.countAt>=0)strings.put(o,"Even".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		byte[] r2=PictTranslation.rebuild(p2,strings,null,new ArrayList<Rectangle>());
		PictTranslation.Pict again=PictTranslation.read(r2);
		check(again!=null&&again.ops!=null,"the rebuilt picture's opcodes step over to its end");
		equal(Arrays.asList("Even"),again.runs(StackTextEncoding.ROMAN),"the string replaced");
		equal(r2.length&0xFFFF,(r2[0]&255)<<8|r2[1]&255,"picSize is its new length");
		check(api.quickDraw().renderPictureAtDepth(r2,32)!=null,"the VM plays it");

		// --- places drawn anew, played by the VM's DrawPicture
		BufferedImage img=new BufferedImage(100,40,BufferedImage.TYPE_INT_ARGB);
		for(int y=0;y<40;y++)for(int x=0;x<100;x++)img.setRGB(x,y,x<30?0xFFFFFFFF:0xFF000000);
		byte[] patched1=PictTranslation.rebuild(p1,new HashMap<PictTranslation.Op,byte[]>(),img,Arrays.asList(new Rectangle(0,0,30,40)));
		BufferedImage vm1=api.quickDraw().renderPictureAtDepth(patched1,32);
		check((vm1.getRGB(5,5)&0xFFFFFF)==0xFFFFFF&&(vm1.getRGB(60,5)&0xFFFFFF)==0,"version 1: the place drawn white as a BitMap, the rest of the picture as it was");
		for(int y=0;y<40;y++)for(int x=0;x<100;x++)img.setRGB(x,y,x<30?0xFF00A000:0xFFFF0000);
		byte[] patched2=PictTranslation.rebuild(p2,new HashMap<PictTranslation.Op,byte[]>(),img,Arrays.asList(new Rectangle(0,0,30,40)));
		BufferedImage vm2=api.quickDraw().renderPictureAtDepth(patched2,32);
		int green=vm2.getRGB(5,5)&0xFFFFFF,red=vm2.getRGB(60,5)&0xFFFFFF;
		check((green>>8&255)>0x80&&(green>>16&255)<0x40,"version 2: a colour place drawn as direct pixels ("+Integer.toHexString(green)+")");
		check((red>>16&255)>0x80&&(red>>8&255)<0x40,"the picture's own red stays ("+Integer.toHexString(red)+")");
		PictTranslation.Pict big=PictTranslation.read(version2(4));
		equal(new Rectangle(40,8,80,16),big.toPicture(new Rectangle(10,2,20,4)),"a place in an extended picture's space (4 times the frame)");

		// --- from the translation cache
		Translation.Translator t=new Translation.Translator(new Translation.Config(true,"en","fr",Translation.ENGINE_TRANSLATION),"en",null);
		t.accept(Translation.Kind.TEXT,Arrays.asList("Hello"),Arrays.asList("Bonjour"));
		Translation.Vocabulary none=Translation.Vocabulary.of(new ArrayList<Translation.ProgramText>());
		Object[] tr=PictTranslation.translated(v1,t,StackTextEncoding.ROMAN,none,s->{String c=t.cached(Translation.Kind.TEXT,s);return c==null?null:ResourceTranslation.encode(c,StackTextEncoding.ROMAN);});
		check(tr!=null,"a picture with a translated string is translated");
		PictTranslation.Pict out=PictTranslation.read((byte[])tr[0]);
		equal(Arrays.asList("Bonjour"," World"),out.runs(StackTextEncoding.ROMAN),"its string in the translation, the one not translated as it was");
		check(PictTranslation.translated(version2(1),t,StackTextEncoding.ROMAN,none,s->null)==null,"nothing translated: nothing to write");
	}
}
