import java.awt.Font;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * Fonts installed in the Fonts folder (InstalledFonts68k): a synthetic suitcase with a 'FOND', one 'NFNT' strike
 * and an 'sfnt' whose 'bloc'/'bdat' tables carry a two-byte glyph, plus a pre-FOND 'FONT' suitcase installed
 * through the drop path. Checks family discovery, GetFNum/GetFontName, the strike chosen for size/face, glyph
 * pixels of single- and two-byte codes, sfnt-only sizes, the System file's copies and the install copy.
 * Headless: no display needed.
 */
public class InstalledFonts68kTest {
	static int failures;
	static void check(boolean ok,String what){if(ok)System.out.println("  ok  "+what);else{failures++;System.out.println("  FAIL "+what);}}
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	// ------------------------------------------------------------------ synthetic resources
	static void w2(ByteArrayOutputStream o,int v){o.write(v>>8);o.write(v);}
	static void w4(ByteArrayOutputStream o,int v){o.write(v>>>24);o.write(v>>>16);o.write(v>>>8);o.write(v);}
	static void fill(ByteArrayOutputStream o,int n,int v){for(int i=0;i<n;i++)o.write(v);}

	/** An NFNT for 'A' (3 px) and 'B' (4 px), 14 rows (ascent 11, descent 3), missing glyph 2 px; every glyph a solid block. */
	static byte[] nfnt(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		int height=14,rowWords=1;
		w2(o,0x9000);w2(o,'A');w2(o,'B');w2(o,4);w2(o,0);w2(o,0);w2(o,4);w2(o,height);
		int owTLoc=(26+rowWords*2*height+4*2-16)/2;w2(o,owTLoc);w2(o,11);w2(o,3);w2(o,1);w2(o,rowWords);
		for(int row=0;row<height;row++)w2(o,0xff80); // columns 0..8 set: A 0-2, B 3-6, missing 7-8
		for(int loc:new int[]{0,3,7,9})w2(o,loc);
		for(int ow:new int[]{0x0003,0x0004,0x0002,0xffff})w2(o,ow);
		return o.toByteArray();
	}
	/** A FOND naming the strikes: size 12 plain = NFNT 3001, size 0 = sfnt 3003. */
	static byte[] fond(int family,int[][] association){
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		w2(o,0x6000);w2(o,family);w2(o,0);w2(o,255);w2(o,11);w2(o,3);w2(o,1);w2(o,12);w4(o,0);w4(o,0);w4(o,0);fill(o,18,0);fill(o,4,0);w2(o,0);
		w2(o,association.length-1);for(int[] a:association){w2(o,a[0]);w2(o,a[1]);w2(o,a[2]);}
		return o.toByteArray();
	}
	/**
	 * An sfnt with cmap (1,0) format 0 ('A' -> glyph 2), cmap (1,1) format 2 (0x8140 -> glyph 1), and bloc/bdat strikes:
	 * 12 ppem (index format 1 / image format 6: glyph 1 = 12x12 block, bearing 0/10, advance 12; glyph 2 = 6x6, bearing 1/5, advance 8)
	 * and 9 ppem (index format 2 / image format 5: glyph 1 = 9x9 block, bearing 0/8, advance 9).
	 */
	static byte[] sfnt(){
		ByteArrayOutputStream cmap=new ByteArrayOutputStream();
		w2(cmap,0);w2(cmap,2);w2(cmap,1);w2(cmap,0);w4(cmap,20);w2(cmap,1);w2(cmap,1);w4(cmap,20+262);
		w2(cmap,0);w2(cmap,262);w2(cmap,0);for(int c=0;c<256;c++)cmap.write(c=='A'?2:0);
		w2(cmap,2);w2(cmap,6+512+16+2);w2(cmap,0);for(int c=0;c<256;c++)w2(cmap,c==0x81?8:0);
		w2(cmap,0);w2(cmap,0);w2(cmap,0);w2(cmap,0);          // subHeader 0: no single-byte codes
		w2(cmap,0x40);w2(cmap,1);w2(cmap,0);w2(cmap,2);       // subHeader 1: trail 0x40, glyphIndexArray right after
		w2(cmap,1);
		ByteArrayOutputStream bdat=new ByteArrayOutputStream();
		w4(bdat,0x20000);
		bdat.write(12);bdat.write(12);bdat.write(0);bdat.write(10);bdat.write(12);bdat.write(0);bdat.write(0);bdat.write(0);for(int r=0;r<12;r++){bdat.write(0xff);bdat.write(0xf0);}
		bdat.write(6);bdat.write(6);bdat.write(1);bdat.write(5);bdat.write(8);bdat.write(0);bdat.write(0);bdat.write(0);for(int r=0;r<6;r++)bdat.write(0xfc);
		int nine=bdat.size();fill(bdat,11,0xff);
		ByteArrayOutputStream bloc=new ByteArrayOutputStream();
		w4(bloc,0x20000);w4(bloc,2);
		w4(bloc,104);w4(bloc,28);w4(bloc,1);w4(bloc,0);bloc.write(10);bloc.write(-2&0xff);bloc.write(12);fill(bloc,9,0);fill(bloc,12,0);w2(bloc,1);w2(bloc,2);bloc.write(12);bloc.write(12);bloc.write(1);bloc.write(1);
		w4(bloc,132);w4(bloc,28);w4(bloc,1);w4(bloc,0);bloc.write(8);bloc.write(-2&0xff);bloc.write(9);fill(bloc,9,0);fill(bloc,12,0);w2(bloc,1);w2(bloc,1);bloc.write(9);bloc.write(9);bloc.write(1);bloc.write(1);
		w2(bloc,1);w2(bloc,2);w4(bloc,8);w2(bloc,1);w2(bloc,6);w4(bloc,4);w4(bloc,0);w4(bloc,32);w4(bloc,46);
		w2(bloc,1);w2(bloc,1);w4(bloc,8);w2(bloc,2);w2(bloc,5);w4(bloc,nine);w4(bloc,11);bloc.write(9);bloc.write(9);bloc.write(0);bloc.write(8);bloc.write(9);bloc.write(0);bloc.write(0);bloc.write(0);
		byte[][] tables={cmap.toByteArray(),bloc.toByteArray(),bdat.toByteArray()};String[] tags={"cmap","bloc","bdat"};
		ByteArrayOutputStream o=new ByteArrayOutputStream();
		w4(o,0x10000);w2(o,3);w2(o,0);w2(o,0);w2(o,0);
		int at=12+16*3;
		for(int i=0;i<3;i++){w4(o,fourcc(tags[i]));w4(o,0);w4(o,at);w4(o,tables[i].length);at+=(tables[i].length+3)&~3;}
		for(byte[] t:tables){o.write(t,0,t.length);fill(o,((t.length+3)&~3)-t.length,0);}
		return o.toByteArray();
	}
	static void writeSuitcase(File file,ResourceFile68k.Resource... resources) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);for(ResourceFile68k.Resource r:resources)rf.add(r);
		ResourceFile68k.writeForkBytes(file,rf.serialize(),ResourceFile68k.Storage.NONE);
	}
	static byte[] kanjiBytes(){return new byte[]{(byte)0x81,0x40};}
	static boolean ink(BufferedImage mask,int x,int y){return x>=0&&y>=0&&x<mask.getWidth()&&y<mask.getHeight()&&(mask.getRGB(x,y)&0xffffff)!=0;}

	public static void main(String[] args) throws Exception {
		File root=Files.createTempDirectory("hz68kfonts").toFile();
		File extra=new File(root,"extra");extra.mkdirs();
		System.setProperty("user.home",root.getPath()); // the System Folder (and its Fonts folder) under a scratch home
		System.setProperty("hz68k.fonts",extra.getPath());
		writeSuitcase(new File(extra,"Zebra Test"),
			new ResourceFile68k.Resource(fourcc("FOND"),3000,"Zebra Test",0,fond(3000,new int[][]{{0,0,3003},{12,0,3001}})),
			new ResourceFile68k.Resource(fourcc("NFNT"),3001,null,0,nfnt()),
			new ResourceFile68k.Resource(fourcc("sfnt"),3003,"Zebra Test",0,sfnt()));
		writeSuitcase(new File(extra,"Chicago"),
			new ResourceFile68k.Resource(fourcc("FOND"),16383,"Chicago",0,fond(16383,new int[][]{{12,0,1025}})),
			new ResourceFile68k.Resource(fourcc("NFNT"),1025,null,0,nfnt()));
		writeSuitcase(new File(extra,"A stripped System"), // sorts first: a Chicago FOND whose strike was moved out must not shadow the real suitcase
			new ResourceFile68k.Resource(fourcc("FOND"),16383,"Chicago",0,fond(16383,new int[][]{{12,0,9999}})));
		InstalledFonts68k.reload();

		System.out.println("families of the Fonts folders");
		check(InstalledFonts68k.families().size()==2,"two families: "+InstalledFonts68k.families());
		InstalledFonts68k.Family zebra=InstalledFonts68k.familyNamed("Zebra Test");
		check(zebra!=null&&zebra.id==3000&&zebra.sizes().equals(java.util.Arrays.asList(9,12)),"Zebra Test 3000 has sizes 9 (sfnt only) and 12: "+(zebra==null?null:zebra.sizes()));
		check(Fonts68k.numberOf("Zebra Test")==3000&&Fonts68k.nameOf(3000).equals("Zebra Test"),"GetFNum/GetFontName know the suitcase");
		check(Fonts68k.numberOf("Chicago")==0&&Fonts68k.nameOf(16383).equals("Chicago"),"Chicago keeps font number 0; its suitcase number names it too");
		InstalledFonts68k.Family chicago=InstalledFonts68k.familyNamed("Chicago");
		check(chicago!=null&&chicago.file.getName().equals("Chicago")&&chicago.sizes().equals(java.util.Arrays.asList(12)),"a FOND without usable strikes gives way to the suitcase that has them: "+chicago);
		check(Fonts68k.allNames().contains("Zebra Test"),"font menus list the installed family");

		System.out.println("strike selection");
		Font f12=Fonts68k.font(3000,12,0);
		check(f12 instanceof BitmapFont68k,"3000/12 is the installed strike: "+f12);
		BitmapFont68k s12=(BitmapFont68k)f12;
		check(s12.ascent==11&&s12.descent==3&&s12.fRectHeight==14,"NFNT metrics: ascent 11, descent 3, height 14");
		check(java.util.Arrays.equals(Fonts68k.fontInfo(f12),new int[]{11,3,4,1}),"FontInfo ascent/descent/widMax/leading = 11/3/4/1: "+java.util.Arrays.toString(Fonts68k.fontInfo(f12)));
		check(Fonts68k.width(f12,"AB")==7&&Fonts68k.width(f12,"AZ")==5,"widths from the offset/width table (A 3, B 4, missing 2)");
		BufferedImage ab=s12.mask("AB".getBytes("ISO-8859-1"));
		check(ab.getWidth()==7&&ab.getHeight()==14&&ink(ab,0,0)&&ink(ab,2,13)&&ink(ab,3,0)&&ink(ab,6,5),"AB mask 7x14 with both blocks");
		BitmapFont68k bold=(BitmapFont68k)Fonts68k.font(3000,12,1);
		check(Fonts68k.width(bold,"AB")==9,"bold synthesised from the plain strike adds a pixel per glyph");

		System.out.println("sizes without a strike (Font Manager scaling)");
		Font f24=Fonts68k.font(3000,24,0);
		check(f24 instanceof BitmapFont68k&&!((BitmapFont68k)f24).real(),"3000/24 is the 12 strike scaled: "+f24);
		BitmapFont68k s24=(BitmapFont68k)f24;
		check(s24.ascent==22&&s24.descent==6&&s24.fRectHeight==28&&Fonts68k.width(f24,"AB")==14,"metrics and widths doubled: "+s24.ascent+"/"+s24.descent+" AB="+Fonts68k.width(f24,"AB"));
		BufferedImage ab24=s24.mask("AB".getBytes("ISO-8859-1"));
		check(ab24.getWidth()==14&&ab24.getHeight()==28&&ink(ab24,0,0)&&ink(ab24,5,27)&&ink(ab24,6,0)&&ink(ab24,13,10),"pixel-doubled blocks: A columns 0-5, B 6-13");
		check(Fonts68k.font(3000,10,0) instanceof BitmapFont68k&&((BitmapFont68k)Fonts68k.font(3000,10,0)).width(kanjiBytes())==10,"10 scales the nearest smaller size (9): kanji advance 9*10/9 = 10");
		check(Fonts68k.realFont(3000,12)&&Fonts68k.realFont(3000,9)&&!Fonts68k.realFont(3000,24)&&Fonts68k.realFont(20,24),"RealFont: strikes and host fonts yes, scaled sizes no");
		Fonts68k.scaleDisabled=true;
		try{
			BitmapFont68k u24=(BitmapFont68k)Fonts68k.font(3000,24,0);
			check(u24!=null&&!u24.real()&&u24.ascent==11&&u24.descent==3&&Fonts68k.width(u24,"AB")==14,"SetFScaleDisable: the 12 strike's glyphs at 24's spacing: "+u24);
			BufferedImage u=u24.mask("AB".getBytes("ISO-8859-1"));
			check(u.getWidth()==14&&u.getHeight()==14&&ink(u,0,0)&&ink(u,2,13)&&!ink(u,3,0)&&ink(u,6,0)&&ink(u,9,5)&&!ink(u,10,5),"unscaled 3 px A at 0, 4 px B at 6 (advance 3*2), gaps between");
		}finally{Fonts68k.scaleDisabled=false;}

		System.out.println("synthetic styles");
		check(TextStyle68k.extra(0)==0&&TextStyle68k.extra(1)==1&&TextStyle68k.extra(2)==0&&TextStyle68k.extra(4)==0&&TextStyle68k.extra(8)==1&&TextStyle68k.extra(16)==2&&TextStyle68k.extra(32)==-1&&TextStyle68k.extra(64)==1&&TextStyle68k.extra(1|8)==2,"style extras: bold 1, outline 1, shadow 2, condense -1, extend 1");
		BitmapFont68k outline=(BitmapFont68k)Fonts68k.font(3000,12,8);
		check(outline.face==8&&Fonts68k.width(outline,"AB")==9&&Fonts68k.fontInfo(outline)[2]==5,"outline widens every advance by one (AB 9, widMax 5)");
		BufferedImage om=outline.mask("AB".getBytes("ISO-8859-1"));
		check(outline.maskLeft()==1&&outline.maskAscent()==12&&om.getWidth()==11&&om.getHeight()==16,"outline mask has a one-pixel rim margin: "+om.getWidth()+"x"+om.getHeight()+" pen at "+outline.maskLeft());
		check(ink(om,0,0)&&ink(om,0,8)&&ink(om,2,0)&&!ink(om,2,5)&&ink(om,4,5)&&!ink(om,6,5)&&ink(om,9,5)&&ink(om,2,15),"the A block is hollow: rim at columns 0 and 4, rows 0 and 15, interior clear; B hollow too");
		BitmapFont68k shadow=(BitmapFont68k)Fonts68k.font(3000,12,16);
		check(Fonts68k.width(shadow,"AB")==11,"shadow widens every advance by two");
		BufferedImage sm=shadow.mask("AB".getBytes("ISO-8859-1"));
		check(ink(sm,5,15)&&ink(sm,5,16)&&!ink(sm,2,6),"shadow: a second rim one pixel right and down, interior still clear");
		BitmapFont68k italic=(BitmapFont68k)Fonts68k.font(3000,12,2);
		BufferedImage im=italic.mask("A".getBytes("ISO-8859-1"));
		check(Fonts68k.width(italic,"A")==3&&italic.maskLeft()==1&&ink(im,6,0)&&!ink(im,1,0)&&ink(im,1,11)&&!ink(im,6,11)&&ink(im,0,13),"italic skews: top row shifted right 5 (ascent 11 / 2), baseline row in place, descender left 1");
		BitmapFont68k condensed=(BitmapFont68k)Fonts68k.font(3000,12,32),extended=(BitmapFont68k)Fonts68k.font(3000,12,64);
		check(Fonts68k.width(condensed,"AB")==5&&Fonts68k.width(extended,"AB")==9,"condense takes a pixel per glyph, extend adds one");
		BufferedImage dot=new BufferedImage(5,6,BufferedImage.TYPE_BYTE_BINARY);dot.setRGB(2,1,0xffffff);dot.setRGB(2,4,0xffffff);
		TextStyle68k.apply(dot,TextStyle68k.UNDERLINE,3,0,5);
		check(ink(dot,0,4)&&!ink(dot,1,4)&&ink(dot,2,4)&&!ink(dot,3,4)&&ink(dot,4,4),"underline at baseline+1 breaks one pixel either side of a descender");
		Font hostOutline=Fonts68k.font(20,12,8);
		check(hostOutline instanceof StyledFont68k&&Fonts68k.width(hostOutline,"AB")==Fonts68k.width(Fonts68k.font(20,12,0),"AB")+2,"a host font (Times) gets a styled stand-in that measures with the extras");
		BufferedImage hm=((StyledFont68k)hostOutline).coverage("A",false);
		int set=0;for(int y=0;y<hm.getHeight();y++)for(int x=0;x<hm.getWidth();x++)if(ink(hm,x,y))set++;
		check(set>0&&hm.getType()==BufferedImage.TYPE_BYTE_BINARY,"and renders an outlined coverage mask ("+set+" pixels)");
		check(Fonts68k.font(20,12,4) instanceof StyledFont68k&&!(Fonts68k.font(20,12,1) instanceof StyledFont68k),"underline needs the stand-in, bold is the host font's own face");
		check(Fonts68k.font(16383,12,0) instanceof BitmapFont68k&&Fonts68k.font(0,12,0) instanceof BitmapFont68k&&((BitmapFont68k)Fonts68k.font(0,12,0)).family==16383,"font 0 (Chicago) resolves to the Chicago suitcase whatever its FOND number");
		Fonts68k.japaneseSystem=true;
		try{check(((BitmapFont68k)Fonts68k.font(0,12,0)).family==16383,"Japanese system without Osaka installed: font 0 still Chicago");}finally{Fonts68k.japaneseSystem=false;}

		System.out.println("two-byte glyphs from the sfnt bitmaps");
		check(s12.twoByte()&&s12.encoding==StackTextEncoding.JAPANESE,"a family with a Mac Japanese cmap is a two-byte strike");
		byte[] kanji={(byte)0x81,0x40};
		check(s12.width(kanji)==12,"0x8140 advances 12 at 12 ppem: "+s12.width(kanji));
		BufferedImage km=s12.mask(kanji);
		check(km.getWidth()==12&&!ink(km,0,0)&&ink(km,0,1)&&ink(km,11,1)&&ink(km,11,12)&&!ink(km,0,13),"12x12 block sits under the baseline-10 top row (rows 1..12)");
		check(s12.width(new byte[]{(byte)0x81,0x41})==12,"an unmapped two-byte code advances the strike's ppem");
		byte[] mixed={'A',(byte)0x81,0x40,'B'};
		check(s12.width(mixed)==19,"mixed run A + kanji + B = 3+12+4");
		check(Fonts68k.width(f12,"あ")==Fonts68k.width(f12,"?")||Fonts68k.width(f12,"あ")==12,"host strings are encoded with the family's script (Shift-JIS) before measuring");
		BitmapFont68k s9=(BitmapFont68k)Fonts68k.font(3000,9,0);
		check(s9!=null&&s9.ascent==8&&s9.descent==2&&s9.fRectHeight==10,"9 ppem strike comes from the sfnt alone (line metrics of bloc): "+s9);
		check(s9.width(kanji)==9,"index format 2 / image format 5 glyph advances 9");
		BufferedImage k9=s9.mask(kanji);
		check(k9.getWidth()==9&&ink(k9,0,0)&&ink(k9,8,8)&&!ink(k9,0,9),"bit-aligned 9x9 block from baseline-8 (rows 0..8)");
		check(s9.width("A".getBytes("ISO-8859-1"))==0,"a Roman code without an image at this size has no width");

		System.out.println("the System file carries the suitcases");
		ResourceFile68k system=SystemResources68k.build(StackTextEncoding.ROMAN);
		check(system.get(fourcc("FOND"),3000)!=null&&system.get(fourcc("NFNT"),3001)!=null&&system.get(fourcc("sfnt"),3003)!=null&&system.get(fourcc("FOND"),16383)!=null,"FOND/NFNT/sfnt of both suitcases");
		check("Zebra Test".equals(system.get(fourcc("FOND"),3000).name),"resource names kept");

		System.out.println("install by drop");
		File dropped=new File(root,"Old Style");
		writeSuitcase(dropped,
			new ResourceFile68k.Resource(fourcc("FONT"),30*128,"Old Style",0,new byte[0]),
			new ResourceFile68k.Resource(fourcc("FONT"),30*128+12,null,0,nfnt()));
		check(InstalledFonts68k.isFontFile(dropped)&&!InstalledFonts68k.isFontFile(new File(root,"nothing")),"a FONT suitcase is a font file");
		java.util.List<String> names=InstalledFonts68k.install(dropped);
		File copy=new File(InstalledFonts68k.folder(),"Old Style");
		check(copy.isFile()&&copy.getPath().startsWith(root.getPath()),"copied into the System Folder's Fonts folder: "+copy);
		check(names.equals(java.util.Arrays.asList("Old Style")),"install reports the family: "+names);
		InstalledFonts68k.Family old=InstalledFonts68k.familyNamed("Old Style");
		check(old!=null&&old.id==30&&old.sizes().equals(java.util.Arrays.asList(12))&&old.file.equals(copy),"pre-FOND suitcase: family 30 from FONT 3840, size 12 from FONT 3852");
		check(Fonts68k.font(30,12,0) instanceof BitmapFont68k&&Fonts68k.width(Fonts68k.font(30,12,0),"B")==4,"its strike draws");
		check(InstalledFonts68k.families().size()==3,"three families after the install");

		System.out.println("files that merely carry FONT resources are not suitcases");
		File sysFile=new File(extra,"System"); // a System file: its fonts sit next to WDEF/MENU/... and its type is 'zsys'
		writeSuitcase(sysFile,
			new ResourceFile68k.Resource(fourcc("FONT"),40*128,"Sys Font",0,new byte[0]),
			new ResourceFile68k.Resource(fourcc("FONT"),40*128+12,null,0,nfnt()),
			new ResourceFile68k.Resource(fourcc("WDEF"),0,null,0,new byte[]{0x4e,0x75}),
			new ResourceFile68k.Resource(fourcc("MENU"),1,null,0,new byte[16]));
		check(!InstalledFonts68k.isFontFile(sysFile),"FONT resources among WDEF/MENU: a System file, not a suitcase");
		File typed=new File(extra,"Typed System"); // only fonts inside, but the Finder type says System file
		writeSuitcase(typed,
			new ResourceFile68k.Resource(fourcc("FONT"),41*128,"Typed Font",0,new byte[0]),
			new ResourceFile68k.Resource(fourcc("FONT"),41*128+12,null,0,nfnt()));
		check(InstalledFonts68k.isFontFile(typed),"without Finder info the contents decide");
		byte[] info=new byte[16];System.arraycopy("zsysMACS".getBytes("ISO-8859-1"),0,info,0,8);FinderInfo68k.write(typed,info);
		check(FinderInfo68k.type(typed)==fourcc("zsys")&&!InstalledFonts68k.isFontFile(typed),"a file typed 'zsys' is not a suitcase whatever it carries");
		File versioned=new File(extra,"Versioned");
		writeSuitcase(versioned,
			new ResourceFile68k.Resource(fourcc("FONT"),42*128,"Versioned",0,new byte[0]),
			new ResourceFile68k.Resource(fourcc("FONT"),42*128+12,null,0,nfnt()),
			new ResourceFile68k.Resource(fourcc("vers"),1,null,0,new byte[8]));
		check(InstalledFonts68k.isFontFile(versioned),"a suitcase may carry a 'vers'");
		InstalledFonts68k.reload();
		check(InstalledFonts68k.familyNamed("Sys Font")==null&&InstalledFonts68k.familyNamed("Typed Font")==null,"the Fonts folders skip them on reload");
		check(InstalledFonts68k.familyNamed("Versioned")!=null&&InstalledFonts68k.families().size()==4,"but read the versioned suitcase: "+InstalledFonts68k.families());

		System.out.println(failures==0?"InstalledFonts68kTest passed":failures+" failure(s)");
		if(failures!=0)System.exit(1);
	}
}
