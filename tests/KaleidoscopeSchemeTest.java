import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * Kaleidoscope schemes for the native controls (KaleidoscopeScheme68k) on a scheme made here: the scroll bar layout (single
 * and double arrows, the thumb's Fixed rounding over its travel), the scroll bar, push button and progress bar drawn from
 * the cicns (arrows, the pressed cicn, the track's shadow past the thumb, the inactive and "nothing to scroll" tracks, the
 * frame's inside colour and text pixel, the fill over the track), a pattern track ('ppat' between a separator line's two
 * halves), and the cicn / ppat decoders. The rules are the ones measured against the real Kaleidoscope 2.3.1 engine.
 */
public class KaleidoscopeSchemeTest {
	static int checks;
	static void check(boolean ok,String label){checks++;if(!ok)throw new AssertionError(label);}
	static void same(int expected,int actual,String label){check(expected==actual,label+": expected "+expected+" got "+actual);}

	/** Palette index -> colour for the test cicns. */
	static final int[] COLOURS={0xffffff,0x111111,0x222222,0x333333,0x444444,0x555555,0x666666,0x777777,0x888888,0x999999,0xaaaaaa};
	static int colour(int index){return 0xff000000|COLOURS[index];}

	/** An 8-bit 'cicn' of indices into COLOURS; -1 is clear. */
	static byte[] cicn(int[][] px){
		int h=px.length,w=px[0].length,rowBytes=(w+1)&~1,maskRow=((w+15)/16)*2;
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		byte[] pm=new byte[50];word(pm,4,0x8000|rowBytes);word(pm,10,h);word(pm,12,w);word(pm,32,8);word(pm,34,1);word(pm,36,8);
		out.write(pm,0,50);
		byte[] mask=new byte[14];word(mask,4,maskRow);word(mask,10,h);word(mask,12,w);out.write(mask,0,14);
		byte[] bits=new byte[14];word(bits,4,maskRow);word(bits,10,h);word(bits,12,w);out.write(bits,0,14);
		out.write(new byte[4],0,4);
		byte[] m=new byte[maskRow*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++)if(px[y][x]>=0)m[y*maskRow+x/8]|=0x80>>(x%8);
		out.write(m,0,m.length);out.write(new byte[maskRow*h],0,maskRow*h);
		byte[] ctab=new byte[8+8*COLOURS.length];word(ctab,6,COLOURS.length-1);
		for(int i=0;i<COLOURS.length;i++){int c=COLOURS[i],p=8+8*i;word(ctab,p,i);word(ctab,p+2,(c>>16&255)*257);word(ctab,p+4,(c>>8&255)*257);word(ctab,p+6,(c&255)*257);}
		out.write(ctab,0,ctab.length);
		byte[] data=new byte[rowBytes*h];for(int y=0;y<h;y++)for(int x=0;x<w;x++)data[y*rowBytes+x]=(byte)Math.max(0,px[y][x]);
		out.write(data,0,data.length);
		return out.toByteArray();
	}
	/** A type-1 'ppat' of indices into COLOURS. */
	static byte[] ppat(int[][] px){
		int h=px.length,w=px[0].length,rowBytes=w;
		byte[] b=new byte[28+50+rowBytes*h+8+8*COLOURS.length];
		word(b,0,1);long32(b,2,28);long32(b,6,78);
		int pm=28;word(b,pm+4,0x8000|rowBytes);word(b,pm+10,h);word(b,pm+12,w);word(b,pm+32,8);long32(b,pm+42,78+rowBytes*h);
		for(int y=0;y<h;y++)for(int x=0;x<w;x++)b[78+y*rowBytes+x]=(byte)px[y][x];
		int t=78+rowBytes*h;word(b,t+6,COLOURS.length-1);
		for(int i=0;i<COLOURS.length;i++){int c=COLOURS[i],p=t+8+8*i;word(b,p,i);word(b,p+2,(c>>16&255)*257);word(b,p+4,(c>>8&255)*257);word(b,p+6,(c&255)*257);}
		return b;
	}
	/** A 16x16 'ics8' whose 12x12 box (columns 2-13, rows 0-11) is palette index {@code index}, and its 'ics#' mask. */
	static byte[] ics8(int index){byte[] b=new byte[256];for(int y=0;y<12;y++)for(int x=2;x<14;x++)b[y*16+x]=(byte)index;return b;}
	static byte[] icsMask(){byte[] b=new byte[64];for(int y=0;y<12;y++){int bits=0x3ffc;word(b,y*2,bits);word(b,32+y*2,bits);}return b;}
	static void word(byte[] b,int o,int v){b[o]=(byte)(v>>8);b[o+1]=(byte)v;}
	static void long32(byte[] b,int o,int v){word(b,o,v>>>16);word(b,o+2,v);}
	static int[][] fill(int w,int h,int v){int[][] p=new int[h][w];for(int[] r:p)java.util.Arrays.fill(r,v);return p;}
	static void rows(int[][] p,int from,int to,int v){for(int y=from;y<to;y++)java.util.Arrays.fill(p[y],v);}
	static void cols(int[][] p,int from,int to,int v){for(int[] r:p)for(int x=from;x<to;x++)r[x]=v;}

	/** Vertical track: up arrow 0-15 (frame row, glyph), track 16-22 (a shadow row, then the tile), down arrow 23-38. */
	static int[][] track(int arrow,int shadow,int tile){
		int[][] p=fill(16,39,arrow);p[0]=new int[16];java.util.Arrays.fill(p[0],1);p[7][7]=3;rows(p,16,17,shadow);rows(p,17,23,tile);java.util.Arrays.fill(p[23],1);p[31][7]=3;return p;
	}
	/** The double one: arrows 0-14 and 15-29, track 30-38 framed at both ends, arrows 39-53 and 54-68. */
	static int[][] doubleTrack(){
		int[][] p=fill(16,69,2);for(int y:new int[]{0,15,30,38,39,54})java.util.Arrays.fill(p[y],1);rows(p,31,32,4);rows(p,32,38,5);return p;
	}
	static int[][] transpose(int[][] p){int[][] t=new int[p[0].length][p.length];for(int y=0;y<p.length;y++)for(int x=0;x<p[0].length;x++)t[x][y]=p[y][x];return t;}

	static ResourceFile68k scheme(boolean pattern){
		ResourceFile68k f=new ResourceFile68k((File)null);
		int cicn=ResourceFile68k.fourcc("cicn");
		add(f,cicn,-8278,cicn(track(2,4,5)));add(f,cicn,-8277,cicn(track(6,4,7)));add(f,cicn,-8274,cicn(doubleTrack()));
		add(f,cicn,-8279,cicn(fill(16,39,8)));add(f,cicn,-8280,cicn(fill(16,39,9)));
		add(f,cicn,-8286,cicn(transpose(track(2,4,5))));add(f,cicn,-8282,cicn(transpose(doubleTrack())));
		int[][] thumb=fill(16,17,7);thumb[8][0]=-1;add(f,cicn,-10208,cicn(thumb));add(f,cicn,-10207,cicn(fill(16,17,10)));add(f,cicn,-10206,cicn(transpose(thumb)));add(f,cicn,-10205,cicn(fill(17,16,10)));
		int[][] button=fill(16,16,2);rows(button,0,1,1);rows(button,15,16,1);cols(button,0,1,1);cols(button,15,16,1);button[8][8]=3;
		add(f,cicn,-10239,cicn(button));add(f,cicn,-10240,cicn(button));add(f,cicn,-10238,cicn(button));
		int[][] track=fill(12,14,5);cols(track,0,2,1);cols(track,10,12,1);add(f,cicn,-10224,cicn(track));
		int[][] bar=fill(12,14,7);cols(bar,0,2,1);cols(bar,2,3,6);cols(bar,8,10,6);cols(bar,10,12,1);add(f,cicn,-10223,cicn(bar));
		if(pattern){ // a separator line in the track section: the pattern of the cicn's ID goes between its two halves
			int[][] t=track(2,4,5);rows(t,19,20,-1);t[19][0]=1;add(f,cicn,-8278,cicn(t));
			int[][] pp=fill(8,8,9);rows(pp,4,8,10);add(f,ResourceFile68k.fourcc("ppat"),-8278,ppat(pp));
		}
		return f;
	}
	static void add(ResourceFile68k f,int type,int id,byte[] data){f.add(new ResourceFile68k.Resource(type,id,null,0,data));}

	static BufferedImage image(int w,int h){BufferedImage i=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);Graphics2D g=i.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,w,h);g.dispose();return i;}

	public static void main(String[] args) throws Exception {
		KaleidoscopeScheme68k k=new KaleidoscopeScheme68k(scheme(false),null,"test");

		// layout: single arrows the bar's thickness long, the double cicn from 8 arrows on (each a pixel shorter), the thumb
		KaleidoscopeScheme68k.Bar b=k.bar(0,0,16,100,0,100,50);
		check(!b.doubled,"100 long: single arrows");same(16,b.arrows[0][1],"up arrow end");same(84,b.arrows[1][0],"down arrow start");
		same(16,b.trackStart,"track start");same(84,b.trackEnd,"track end");
		same(42,b.thumbStart,"thumb at 50%: 16-1+round(53*0.5)");same(59,b.thumbEnd,"thumb keeps its 17 rows");
		same(20,b.part(5),"up arrow part");same(21,b.part(90),"down arrow part");same(22,b.part(30),"page up");same(23,b.part(70),"page down");same(129,b.part(50),"thumb part");
		same(15,k.bar(0,0,16,100,0,100,0).thumbStart,"value 0: the thumb's frame over the arrow's");same(85,k.bar(0,0,16,100,0,100,100).thumbEnd,"value 100: its last row on the down arrow's frame");
		check(!k.bar(0,0,16,127,0,100,50).doubled,"127 long: single");
		KaleidoscopeScheme68k.Bar d=k.bar(0,0,16,128,0,100,50);
		check(d.doubled,"128 long: double arrows");same(15,d.arrows[0][1],"first up arrow 15 long");same(30,d.arrows[1][1],"its down arrow");
		same(98,d.arrows[2][0],"far up arrow");same(113,d.arrows[3][0],"far down arrow");same(21,d.part(20),"the near pair's second arrow is down");
		same(20,d.part(100),"far up arrow");same(21,d.part(120),"far down arrow");
		// Fixed rounding: 135*FixRatio(70,100) = 94.497 -> 94 (a double's 94.5 would give 95)
		KaleidoscopeScheme68k.Bar h=k.bar(0,0,210,16,0,100,70);
		check(!h.vertical&&h.doubled,"horizontal double");same(29+94,h.thumbStart,"thumb at 70% of 135");
		check(k.bar(0,0,16,100,0,0,0).thumbEnd==0,"nothing to scroll: no thumb");

		// drawing a scroll bar
		BufferedImage img=image(16,100);Graphics2D g=img.createGraphics();
		check(k.drawScrollBar(g,0,0,16,100,50,0,100,0,false,true),"drawn");g.dispose();
		same(colour(3),img.getRGB(7,7),"up arrow glyph");same(colour(1),img.getRGB(3,0),"arrow frame row");
		same(colour(4),img.getRGB(3,16),"track's leading (shadow) line");same(colour(5),img.getRGB(3,30),"track tile");
		same(colour(7),img.getRGB(3,45),"thumb");same(colour(5),img.getRGB(0,50),"track through the thumb's clear pixel");
		same(colour(4),img.getRGB(3,59),"the shadow again just past the thumb");same(colour(5),img.getRGB(3,70),"then the tile");
		same(colour(1),img.getRGB(3,84),"down arrow's frame");same(colour(3),img.getRGB(7,92),"down arrow glyph");
		img=image(16,100);g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,20,false,true);g.dispose();
		same(colour(6),img.getRGB(3,3),"pressed up arrow from the pressed cicn");same(colour(2),img.getRGB(3,90),"down arrow not pressed");
		same(colour(7),img.getRGB(3,30),"the pressed cicn's track while a part is pressed");
		img=image(16,100);g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,129,false,true);g.dispose();
		same(colour(10),img.getRGB(3,45),"pressed thumb");
		img=image(16,100);g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,255,true,true);g.dispose();
		same(colour(8),img.getRGB(3,5),"inactive control: the nothing-to-scroll track");same(colour(8),img.getRGB(3,50),"no thumb");
		img=image(16,100);g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,0,false,false);g.dispose();
		same(colour(9),img.getRGB(3,50),"inactive window: the inactive track");
		img=image(16,140);g=img.createGraphics();k.drawScrollBar(g,0,0,16,140,50,0,100,0,false,true);g.dispose();
		same(colour(1),img.getRGB(3,15),"double: the second arrow's frame");same(colour(1),img.getRGB(3,30),"double track's leading frame line");
		same(colour(4),img.getRGB(3,31),"then its shadow");
		img=image(210,16);g=img.createGraphics();k.drawScrollBar(g,0,0,210,16,70,0,100,0,false,true);g.dispose();
		same(colour(7),img.getRGB(125,3),"horizontal thumb");

		// push button: the inside in the background pixel's colour, the corners as they are, the title in the text pixel's
		img=image(80,20);g=img.createGraphics();Font font=new Font(Font.SANS_SERIF,Font.PLAIN,12);g.setFont(font);
		check(k.drawPushButton(g,0,0,80,20,"OK",false,false,g.getFontMetrics()),"button drawn");g.dispose();
		same(colour(1),img.getRGB(0,0),"corner");same(colour(1),img.getRGB(40,0),"top side");same(colour(2),img.getRGB(10,10),"inside");
		boolean text=false;for(int y=0;y<20;y++)for(int x=0;x<80;x++)if(img.getRGB(x,y)==colour(3))text=true;
		check(text,"title in the text pixel's colour");

		// progress bar: the track from the end of the fill, the fill's own end columns at its end (3% of 96 = 2 columns)
		img=image(100,14);g=img.createGraphics();check(k.drawProgressBar(g,0,0,100,14,3,0,100,false),"progress drawn");g.dispose();
		same(colour(1),img.getRGB(0,5),"frame column");same(colour(6),img.getRGB(2,5),"the fill's end");same(colour(6),img.getRGB(3,5),"the fill's end, 2 columns");
		same(colour(5),img.getRGB(4,5),"track after the fill");
		img=image(100,14);g=img.createGraphics();k.drawProgressBar(g,0,0,100,14,50,0,100,false);g.dispose();
		same(colour(6),img.getRGB(2,5),"the fill's start");same(colour(7),img.getRGB(20,5),"the fill's middle");
		same(colour(6),img.getRGB(48,5),"its end");same(colour(6),img.getRGB(49,5),"its end");same(colour(5),img.getRGB(50,5),"track");
		same(colour(1),img.getRGB(99,5),"track's right frame");
		img=image(100,20);g=img.createGraphics();k.drawProgressBar(g,0,0,100,20,50,0,100,false);g.dispose();
		same(0xffffffff,img.getRGB(50,16),"the cicn's height, top aligned");
		img=image(100,14);g=img.createGraphics();k.drawProgressBar(g,0,0,100,14,1,0,100,false);g.dispose();
		same(colour(5),img.getRGB(2,5),"under one column filled: track only");

		// a pattern track: the scheme's 'ppat' of the track's ID, anchored at the control's corner, between the separator's halves
		KaleidoscopeScheme68k p=new KaleidoscopeScheme68k(scheme(true),null,"pattern");
		img=image(16,120);g=img.createGraphics();p.drawScrollBar(g,0,0,16,120,50,0,100,0,false,true);g.dispose();
		same(colour(4),img.getRGB(3,16),"start half");same(colour(9),img.getRGB(3,40),"pattern row 0");same(colour(10),img.getRGB(3,44),"pattern row 4");
		same(colour(5),img.getRGB(3,101),"end half");

		KaleidoscopeScheme68k.Img c=KaleidoscopeScheme68k.decodeCicn(cicn(thumb()));
		same(16,c.w,"cicn width");same(17,c.h,"cicn height");same(0,c.pixel(8,0)>>>24,"masked pixel clear");same(colour(7),c.pixel(3,3),"pixel colour");
		elements();
		accents();
		windows();
		dialogWindows();
		System.out.println("KaleidoscopeSchemeTest: "+checks+" checks passed");
	}
	/** 'wnd#' bytes: rectangles {part, t, l, b, r}, then the four sides' {part, border} lists. */
	static byte[] wnd(int[][] rects,int[][]... sides){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		out.write(rects.length-1>>8);out.write(rects.length-1);for(int[] r:rects)for(int v:r){out.write(v>>8);out.write(v);}
		for(int[][] side:sides){out.write(side.length-1>>8);out.write(side.length-1);for(int[] e:side)for(int v:e){out.write(v>>8);out.write(v);}}
		return out.toByteArray();
	}
	/** A K2 scheme with only a document window: its frame cicn laid out by a 'wnd#' (20/2/2/2 round the content). */
	static ResourceFile68k k2Window(){
		int[][] k2=fill(20,24,2);
		rows(k2,0,1,1);for(int[] r:k2){r[0]=1;r[19]=1;}
		for(int y=1;y<20;y++){k2[y][10]=4;k2[y][12]=8;k2[y][14]=9;}
		for(int y=4;y<10;y++)for(int x=4;x<9;x++)k2[y][x]=3; // the close box
		for(int y=20;y<22;y++){for(int x=0;x<2;x++)k2[y][x]=5;for(int x=2;x<18;x++)k2[y][x]=-1;for(int x=18;x<20;x++)k2[y][x]=6;}
		rows(k2,22,24,7);
		ResourceFile68k f=new ResourceFile68k((File)null);
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.WINDOW_ACTIVE,null,0,cicn(k2)));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("wnd#"),KaleidoscopeScheme68k.WINDOW_INACTIVE,null,0,wnd(
			new int[][]{{0,20,2,22,18},{1,4,4,10,9},{4,2,12,18,13}},
			new int[][]{{0,0},{1,3},{2,10},{8,11},{6,12},{5,13},{6,14},{8,15},{1,20}},
			new int[][]{{0,0},{1,1},{8,2},{0,18},{1,20}},
			new int[][]{{0,20},{8,21},{0,22}},
			new int[][]{{0,20},{8,21},{0,22}})));
		return f;
	}
	/** The document window frame round a full-screen program's screen (ScreenWindowFrame): a K2 scheme's frame cicn laid out
	 *  by its 'wnd#' (fixed sections, stretches sharing the room round a centred title, the missing close box's section left
	 *  out, sides along the content, the content left clear) and a K1 scheme's miniature window with its racing stripes. */
	static void windows(){
		ResourceFile68k f=k2Window();
		FrameLook68k look=new KaleidoscopeScheme68k(f,null,"k2 window").documentWindow();
		check(look!=null,"a K2 scheme has a document window");
		check(java.util.Arrays.equals(new int[]{20,2,2,2},look.outsets()),"K2 outsets from the content rectangle: "+java.util.Arrays.toString(look.outsets()));
		BufferedImage img=look.paint(100,50,"",true);
		same(104,img.getWidth(),"K2 frame width");same(72,img.getHeight(),"K2 frame height");
		same(colour(1),img.getRGB(0,5),"fixed left end");same(colour(1),img.getRGB(103,5),"fixed right end");
		same(colour(4),img.getRGB(5,6),"the close box's section is left out (the stretch takes its place)");
		same(colour(4),img.getRGB(49,6),"left stretch: the room split evenly round the title");same(colour(2),img.getRGB(50,6),"margin before the title");
		same(colour(9),img.getRGB(98,6),"right stretch up to the fixed end");same(colour(2),img.getRGB(99,6),"fixed end section from its first column");
		same(colour(5),img.getRGB(0,40),"left side");same(colour(6),img.getRGB(103,40),"right side");
		same(colour(7),img.getRGB(50,71),"bottom side");same(0,img.getRGB(50,40)>>>24,"content left clear");
		// with a close box: its section stays, the box where the cicn has it; pressed, the first cell of the pressed-widgets strip
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.WIDGETS_PRESSED,null,0,cicn(fill(15,6,10))));
		KaleidoscopeScheme68k.WindowFrame frame=new KaleidoscopeScheme68k(f,null,"k2 widgets").documentWindow();
		Font font=new Font(Font.DIALOG,Font.PLAIN,12);
		KaleidoscopeScheme68k.FrameLayout l=frame.layout(100,50,"",KaleidoscopeScheme68k.CLOSE,font);
		same(1,l.close.size(),"one close box");check(java.util.Arrays.equals(new int[]{4,4,10,9},l.close.get(0)),"close box where the cicn has it: "+java.util.Arrays.toString(l.close.get(0)));
		check(l.zoom.isEmpty(),"no zoom box");
		img=frame.paint(l,"",true,0,font);same(colour(3),img.getRGB(5,6),"the close box drawn");same(colour(4),img.getRGB(11,6),"the stretch after the close box section");
		img=frame.paint(l,"",true,KaleidoscopeScheme68k.CLOSE,font);same(colour(10),img.getRGB(5,6),"the close box pressed");
		l=frame.layout(100,50,"Title",0,font);check(l.title!=null&&l.title[1]>=3,"a title in the title section");

		int[][] k1=fill(16,16,2);
		rows(k1,0,1,1);rows(k1,1,3,10);k1[3][7]=3;k1[3][8]=3;rows(k1,4,5,5);rows(k1,5,6,1);
		for(int y=6;y<10;y++){for(int x=0;x<6;x++)k1[y][x]=6;for(int x=10;x<16;x++)k1[y][x]=7;}
		rows(k1,10,16,8);
		f=new ResourceFile68k((File)null);
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.K1_WINDOW_ACTIVE,null,0,cicn(k1)));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.K1_STRIPES,null,0,cicn(fill(16,13,9))));
		look=new KaleidoscopeScheme68k(f,null,"k1 window").documentWindow();
		check(look!=null,"a K1 scheme has a document window");
		check(java.util.Arrays.equals(new int[]{22,6,7,7},look.outsets()),"K1 outsets: Platinum's title bar, 6-pixel sides and the shadow");
		img=look.paint(100,50,"",true);
		same(113,img.getWidth(),"K1 frame width");same(79,img.getHeight(),"K1 frame height");
		same(colour(1),img.getRGB(112,40),"the shadow right in the outline colour");same(0,img.getRGB(112,0)>>>24,"the shadow starts 2 pixels down");
		same(colour(1),img.getRGB(56,0),"top edge");same(colour(10),img.getRGB(56,1),"rows above the text row");
		same(colour(2),img.getRGB(1,12),"the text row drawn out, its text pixels left out");
		same(colour(9),img.getRGB(56,10),"racing stripes");
		same(colour(5),img.getRGB(56,20),"rows under the text row at the title bar's bottom");same(colour(1),img.getRGB(56,21),"the content's top line");
		same(colour(6),img.getRGB(2,40),"left side");same(colour(7),img.getRGB(109,40),"right side");same(colour(8),img.getRGB(56,77),"bottom");same(colour(1),img.getRGB(56,78),"the shadow below");
		same(0,img.getRGB(56,40)>>>24,"content left clear");
		img=look.paint(100,50,"",false);
		same(colour(2),img.getRGB(56,10),"no stripes when inactive");
		KaleidoscopeScheme68k.WindowFrame k1Frame=(KaleidoscopeScheme68k.WindowFrame)look;
		l=k1Frame.layout(100,50,"",KaleidoscopeScheme68k.CLOSE|KaleidoscopeScheme68k.ZOOM|KaleidoscopeScheme68k.COLLAPSE,font);
		check(l.close.size()==1&&l.zoom.size()==1&&l.collapse.size()==1,"K1 close, zoom and collapse boxes");
		check(java.util.Arrays.equals(new int[]{4,4,17,17},l.close.get(0)),"close box at (4,4), 13 pixels: "+java.util.Arrays.toString(l.close.get(0)));
		same(112-17,l.collapse.get(0)[1],"collapse box 17 pixels in from the frame's right edge");same(112-33,l.zoom.get(0)[1],"zoom box 16 left of it");
		int[] box=l.close.get(0);img=k1Frame.paint(l,"",true,0,font);
		same(colour(1),img.getRGB(box[1],box[0]),"K1 widget without the scheme's picture: a box in the window's outline colour");
		same(colour(2),img.getRGB(box[3]+2,(box[0]+box[2])/2),"no stripes right beside a widget");same(colour(9),img.getRGB(box[3]+4,10),"stripes from 4 pixels after it");
		check(new KaleidoscopeScheme68k(new ResourceFile68k((File)null),null,"none").documentWindow()==null,"no window elements: no frame of the scheme's");
	}
	/** Dialog frames (WindowManager68k: dBoxProc, movableDBoxProc, the Appearance's 1042-1046): K2 'wnd#' -14328 + 2*kind
	 *  cutting cicn -14328 + 2*kind (inactive) and the next (active); an alert without a frame of its own takes the dialog's. */
	static void dialogWindows(){
		ResourceFile68k f=new ResourceFile68k((File)null);
		int[][] modal=fill(12,12,1);for(int y=3;y<9;y++)for(int x=3;x<9;x++)modal[y][x]=-1;modal[0][0]=2;
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.DIALOG_FRAMES+1,null,0,cicn(modal)));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.DIALOG_FRAMES,null,0,cicn(fill(12,12,3))));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("wnd#"),KaleidoscopeScheme68k.DIALOG_FRAMES,null,0,wnd(
			new int[][]{{0,3,3,9,9}},new int[][]{{0,0},{1,3},{8,4},{1,12}},new int[][]{{0,0},{1,3},{8,4},{1,12}},new int[][]{{0,3},{8,4},{0,9}},new int[][]{{0,3},{8,4},{0,9}})));
		int[][] movable=fill(16,24,4);for(int y=18;y<20;y++)for(int x=3;x<13;x++)movable[y][x]=-1;
		int movableId=KaleidoscopeScheme68k.DIALOG_FRAMES+2*KaleidoscopeScheme68k.MOVABLE;
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),movableId+1,null,0,cicn(movable)));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("wnd#"),movableId,null,0,wnd(
			new int[][]{{0,18,3,20,13},{4,2,5,16,11}},new int[][]{{0,0},{1,4},{8,5},{5,6},{8,7},{1,16}},new int[][]{{0,0},{1,4},{8,5},{1,16}},new int[][]{{0,18},{8,19},{0,20}},new int[][]{{0,18},{8,19},{0,20}})));
		KaleidoscopeScheme68k k=new KaleidoscopeScheme68k(f,null,"dialogs");
		KaleidoscopeScheme68k.WindowFrame d=k.dialogWindow(KaleidoscopeScheme68k.MODAL);
		check(d!=null,"a K2 scheme's modal dialog frame");
		check(java.util.Arrays.equals(new int[]{3,3,3,3},d.outsets()),"modal outsets from the content rectangle: "+java.util.Arrays.toString(d.outsets()));
		check(k.dialogWindow(KaleidoscopeScheme68k.ALERT)==d,"an alert without its own frame takes the dialog's");
		check(d.growBox(true)==null,"no grow box on a modal dialog");
		Font font=new Font(Font.DIALOG,Font.PLAIN,12);
		BufferedImage img=d.paint(d.layout(100,50,"",0,font),"",true,0,font);
		same(106,img.getWidth(),"modal frame width");same(colour(2),img.getRGB(0,0),"active: the active cicn");same(colour(1),img.getRGB(50,1),"top side stretched");
		same(0,img.getRGB(50,25)>>>24,"content left clear");
		img=d.paint(d.layout(100,50,"",0,font),"",false,0,font);same(colour(3),img.getRGB(0,0),"inactive: the inactive cicn");
		KaleidoscopeScheme68k.WindowFrame m=k.dialogWindow(KaleidoscopeScheme68k.MOVABLE);
		check(m!=null&&m!=d,"the movable modal dialog's own frame");
		check(java.util.Arrays.equals(new int[]{18,3,4,3},m.outsets()),"movable outsets: "+java.util.Arrays.toString(m.outsets()));
		check(m.layout(100,50,"Title",0,font).title!=null,"a movable dialog's title in its title section");
		img=m.paint(m.layout(100,50,"",0,font),"",false,0,font);same(colour(4),img.getRGB(0,0),"no inactive cicn: the active one");
		check(k.dialogWindow(KaleidoscopeScheme68k.MOVABLE_ALERT)==m,"a movable alert without its own frame takes the movable dialog's");
		check(new KaleidoscopeScheme68k(new ResourceFile68k((File)null),null,"none").dialogWindow(KaleidoscopeScheme68k.MODAL)==null,"no dialog elements: none");
		// K1: the Platinum modal frame in the colours of the miniature's small square (measured on the engine)
		f=new ResourceFile68k((File)null);
		int[][] k1=fill(16,16,2);rows(k1,0,1,1);for(int[] r:k1){r[0]=1;r[15]=1;}rows(k1,15,16,1);
		for(int y=5;y<11;y++)for(int x=5;x<11;x++)k1[y][x]=3; // the square's outline
		for(int y=6;y<10;y++)for(int x=6;x<10;x++)k1[y][x]=4;
		for(int x=6;x<9;x++)k1[6][x]=5;k1[6][9]=6;k1[7][7]=7;k1[7][8]=8;k1[8][8]=9;for(int y=7;y<10;y++)k1[y][9]=10;for(int x=6;x<9;x++)k1[9][x]=10;
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.K1_WINDOW_ACTIVE,null,0,cicn(fill(16,16,2))));
		f.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cicn"),KaleidoscopeScheme68k.K1_DIALOG_ACTIVE,null,0,cicn(k1)));
		k=new KaleidoscopeScheme68k(f,null,"k1 dialogs");d=k.dialogWindow(KaleidoscopeScheme68k.MODAL);
		check(d!=null,"a K1 scheme's modal dialog frame");
		check(java.util.Arrays.equals(new int[]{6,6,7,7},d.outsets()),"K1 modal outsets: "+java.util.Arrays.toString(d.outsets()));
		img=d.paint(d.layout(100,50,"",0,font),"",true,0,font);int W=img.getWidth(),H=img.getHeight();
		same(colour(3),img.getRGB(0,30),"outline from the square's outline");same(colour(1),img.getRGB(W-1,30),"shadow in the miniature's outline colour");
		same(0,img.getRGB(W-1,0)>>>24,"no shadow at the top corner");
		same(colour(5),img.getRGB(30,1),"outer ring top: cell (6,6)");same(colour(7),img.getRGB(30,2),"inner ring top: cell (7,7)");
		same(colour(9),img.getRGB(W-4,30),"inner ring right: cell (8,8)");same(colour(10),img.getRGB(W-3,30),"outer ring right: cell (9,9)");
		same(colour(6),img.getRGB(W-3,1),"the outer ring's top right corner: cell (row 6, column 9)");same(colour(8),img.getRGB(W-4,2),"the inner ring's: cell (row 7, column 8)");
		same(0xffffffff,img.getRGB(4,30),"white margin while active");same(0,img.getRGB(10,30)>>>24,"content left clear");
		check(java.util.Arrays.equals(new int[]{3,3,4,4},k.dialogWindow(KaleidoscopeScheme68k.ALERT).outsets()),"K1 alert: no margin");
		check(java.util.Arrays.equals(new int[]{27,6,7,7},k.dialogWindow(KaleidoscopeScheme68k.MOVABLE).outsets()),"K1 movable: a 21-row title band on top");
	}
	static byte[] cinf(int corner,int side,int tile,int anchor,int pattern,int bgY,int bgX,int textY,int textX){
		byte[] b=new byte[18];b[0]=(byte)corner;b[1]=(byte)side;b[2]=(byte)tile;b[3]=(byte)anchor;word(b,4,pattern);word(b,6,bgY);word(b,8,bgX);word(b,10,textY);word(b,12,textX);return b;
	}

	/**
	 * Check boxes, radio buttons, pop-up buttons, tabs, sliders, dialog backgrounds, double arrows put together from the single
	 * cicn with a unified track, and a progress bar without frame columns (the Aqua III and Scherzo! rules).
	 */
	static void elements() throws Exception {
		ResourceFile68k f=scheme(false);int cicn=ResourceFile68k.fourcc("cicn"),ci=ResourceFile68k.fourcc("cinf");
		add(f,cicn,-9503,cicn(fill(13,11,3)));add(f,cicn,-9500,cicn(fill(13,11,4)));add(f,cicn,-9504,cicn(fill(13,11,9)));
		add(f,cicn,-9491,cicn(fill(12,12,5)));add(f,cicn,-9488,cicn(fill(12,12,6)));
		int[][] body=fill(15,15,2);rows(body,0,1,1);body[7][7]=3;add(f,cicn,-8207,cicn(body));add(f,ci,-8207,cinf(3,3,0,0,0,4,4,7,7));
		add(f,cicn,-8204,cicn(fill(15,15,6)));int[][] glyph=fill(9,12,-1);glyph[6][4]=1;add(f,cicn,-8198,cicn(glyph));
		add(f,cicn,-9983,cicn(fill(30,20,7)));add(f,cicn,-9980,cicn(fill(30,22,8)));add(f,cicn,-9977,cicn(fill(9,9,1)));
		add(f,ci,-9977,cinf(3,3,0,0,-9977,4,4,0,0));add(f,ResourceFile68k.fourcc("ppat"),-9977,ppat(fill(8,8,10)));
		int[][] track=fill(12,16,-1);rows(track,6,10,5);add(f,cicn,-10143,cicn(track));add(f,ci,-10143,cinf(5,16,1,0,0,0,0,0,0));
		int[][] thumbs=fill(15,64,2);rows(thumbs,16,32,4);add(f,cicn,-10141,cicn(thumbs));
		int[][] dialog=fill(16,16,9);add(f,cicn,-9776,cicn(dialog));add(f,ci,-9776,cinf(0,0,0,0,-9776,1,1,0,0));add(f,ResourceFile68k.fourcc("ppat"),-9776,ppat(fill(8,2,10)));
		KaleidoscopeScheme68k k=new KaleidoscopeScheme68k(f,null,"elements");
		Font font=new Font(Font.SANS_SERIF,Font.PLAIN,12);java.awt.Color bg=new java.awt.Color(0x888888);

		BufferedImage img=image(100,16);Graphics2D g=img.createGraphics();g.setFont(font);
		check(k.drawCheckOrRadio(g,0,0,100,16,"On",1,false,false,false,g.getFontMetrics(),bg),"check box drawn");g.dispose();
		same(colour(4),img.getRGB(2,2),"the checked box at (17-w)/2, centred");same(0xff888888,img.getRGB(1,1),"its background");
		boolean ink=false;for(int y=0;y<16;y++)for(int x=18;x<60;x++)if(img.getRGB(x,y)==0xff000000)ink=true;check(ink,"title from 18 pixels in");
		img=image(100,16);g=img.createGraphics();g.setFont(font);k.drawCheckOrRadio(g,0,0,100,16,"Off",0,false,false,true,g.getFontMetrics(),bg);g.dispose();
		same(colour(9),img.getRGB(2,2),"inactive empty box");ink=false;for(int y=0;y<16;y++)for(int x=18;x<60;x++)if(img.getRGB(x,y)==0xff444444)ink=true;check(ink,"a disabled title is half the background");
		img=image(100,16);g=img.createGraphics();g.setFont(font);k.drawCheckOrRadio(g,0,0,100,16,"",1,true,false,false,g.getFontMetrics(),bg);g.dispose();
		same(colour(6),img.getRGB(2,2),"radio button on");check(k.checkBoxWidth(false)>=17,"the box's width for the indicator redraw");

		check(k.hasPopup(),"pop-up elements");img=image(100,20);g=img.createGraphics();g.setFont(font);
		check(k.drawPopupBox(g,0,0,100,20,"Item",false,false,g.getFontMetrics())!=null,"pop-up drawn");g.dispose();
		same(colour(2),img.getRGB(10,10),"text part");same(colour(6),img.getRGB(95,10),"arrow part on the right");same(colour(1),img.getRGB(10,0),"text part's top side");

		// an older scheme's check boxes and radio buttons are 'ics8' icons (Sherbet): -10240 + 4 x state + value, the 12-pixel
		// box at the icon's column 2, drawn 1 pixel left of the control and centred on its height; Standard File's pop-up
		// takes the frame's text colour back
		ResourceFile68k old=new ResourceFile68k((File)null);
		add(old,ResourceFile68k.fourcc("ics8"),-10235,ics8(255));add(old,ResourceFile68k.fourcc("ics#"),-10235,icsMask());
		add(old,ResourceFile68k.fourcc("ics8"),-10236,ics8(216));add(old,ResourceFile68k.fourcc("ics#"),-10236,icsMask());
		KaleidoscopeScheme68k o=new KaleidoscopeScheme68k(old,null,"ics8");
		img=image(100,18);g=img.createGraphics();g.setFont(font);
		check(o.drawCheckOrRadio(g,10,0,100,18,"On",1,false,false,false,g.getFontMetrics(),bg),"ics8 check box drawn");g.dispose();
		same(0xff000000,img.getRGB(11,3),"box's top-left at (left+1, top+(h-12)/2)");same(0xff888888,img.getRGB(10,3),"background left of it");same(0xff888888,img.getRGB(11,2),"and above");
		same(0xff000000,img.getRGB(22,14),"box's bottom-right");check(o.checkBoxWidth(false)==17,"ics8 box width for the indicator redraw");
		img=image(100,18);g=img.createGraphics();g.setFont(font);o.drawCheckOrRadio(g,10,0,100,18,"",2,false,true,true,g.getFontMetrics(),bg);g.dispose();
		same(0xff000000,img.getRGB(11,3),"no inactive mixed icon: the active checked one");
		g=img.createGraphics();check(!o.drawCheckOrRadio(g,0,0,100,16,"",1,true,false,false,g.getFontMetrics(),bg),"no radio icons: native");g.dispose();

		check(k.hasTabs(false),"tab elements");img=image(120,60);g=img.createGraphics();
		java.awt.Color tabInk=k.drawTab(g,10,30,70,3,false);check(k.drawTabPane(g,30,0,60,120,true,false),"pane drawn");g.dispose();
		same(colour(8),img.getRGB(40,20),"front tab, its bottom on the pane");same(colour(10),img.getRGB(60,45),"pane inside in its pattern");same(colour(1),img.getRGB(60,30),"pane frame");
		check(tabInk!=null,"tab title colour");

		int[] m=k.sliderMetrics(true,2);check(m!=null&&m[0]==15&&m[1]==16&&m[2]==5,"slider: 15-pixel thumb, 16 thick, caps of 5");
		img=image(180,20);g=img.createGraphics();check(k.drawSlider(g,0,0,20,180,true,2,50,-1,true,false),"slider drawn");g.dispose();
		same(colour(4),img.getRGB(55,2),"the normal thumb (second of the sheet) at its start, top aligned");same(colour(5),img.getRGB(120,7),"track centred on the thumb");

		// bevel buttons and placards are frame elements; little arrows and disclosure triangles whole images, centred
		int[][] bevel=fill(12,12,6);rows(bevel,0,1,1);bevel[8][8]=3;add(f,cicn,KaleidoscopeScheme68k.bevelId(1,true,1),cicn(bevel));
		add(f,cicn,-10047,cicn(fill(13,23,8)));add(f,cicn,-10111,cicn(fill(12,12,9)));
		k=new KaleidoscopeScheme68k(f,null,"elements");
		img=image(80,30);g=img.createGraphics();java.awt.Color bevelInk=k.drawFrameElement(g,KaleidoscopeScheme68k.bevelId(1,true,1),0,0,30,80);g.dispose();
		check(bevelInk!=null&&bevelInk.getRGB()==0xff000000,"bevel button on, no cinf: black title");same(colour(6),img.getRGB(40,15),"inside from the middle pixel");same(colour(1),img.getRGB(40,0),"its top side");
		check(k.drawFrameElement(g,KaleidoscopeScheme68k.PLACARD+1,0,0,10,10)==null,"no placard element: native");
		img=image(20,30);g=img.createGraphics();check(k.drawCentred(g,-10047,0,0,30,20),"little arrows");g.dispose();same(colour(8),img.getRGB(10,15),"centred");same(0xffffffff,img.getRGB(1,1),"outside it");
		same(COLOURS[9],k.dialogBackground(),"dialog background pixel");check(k.dialogBackgroundPattern()!=null,"dialog background pattern");

		// double arrows put together from the single cicn, a unified track (no shadows round the thumb)
		ResourceFile68k single=new ResourceFile68k((File)null);
		add(single,cicn,-8278,cicn(track(2,4,5)));add(single,cicn,-10208,cicn(thumb()));
		byte[] colr=new byte[16];colr[9]=1;add(single,ResourceFile68k.fourcc("Colr"),129,colr);
		KaleidoscopeScheme68k c=new KaleidoscopeScheme68k(single,null,"composite");
		KaleidoscopeScheme68k.Bar bar=c.bar(0,0,16,128,0,100,50);
		check(bar.doubled&&bar.composite,"double arrows from the single cicn");same(30,bar.trackStart,"pairs of 2(a-1)");
		same(30+(int)(((98-30-17)*32768L+0x8000)>>16),bar.thumbStart,"the thumb stays between the pairs (travel = track - thumb)");
		img=image(16,128);g=img.createGraphics();c.drawScrollBar(g,0,0,16,128,50,0,100,0,false,true);g.dispose();
		same(colour(3),img.getRGB(7,7),"first up arrow");same(colour(3),img.getRGB(7,23),"its down arrow from cicn row len-a+1 on (the glyph of row 31 at 16+7)");
		same(colour(5),img.getRGB(3,bar.thumbEnd),"unified: no shadow past the thumb");

		// a progress bar without frame columns: 2 pixels in, its fill's end columns at the ends
		ResourceFile68k pf=new ResourceFile68k((File)null);add(pf,cicn,-10224,cicn(fill(13,15,5)));
		int[][] pill=fill(13,15,7);cols(pill,0,1,6);cols(pill,12,13,6);add(pf,cicn,-10223,cicn(pill));
		KaleidoscopeScheme68k pk=new KaleidoscopeScheme68k(pf,null,"pill");
		img=image(100,14);g=img.createGraphics();pk.drawProgressBar(g,0,0,100,14,50,0,100,false);g.dispose();
		same(0xffffffff,img.getRGB(1,5),"2 pixels left clear");same(colour(6),img.getRGB(2,5),"fill's first column");
		same(colour(6),img.getRGB(2+47,5),"fill's last column at 2+48-1");same(colour(5),img.getRGB(60,5),"track");same(0xffffffff,img.getRGB(98,5),"2 pixels right clear");
	}
	/** Accent colours: the colour's thumbs and progress fill replace the scheme's own; the second set only where it exists. */
	static void accents() throws Exception {
		int cicn=ResourceFile68k.fourcc("cicn");
		ResourceFile68k f=scheme(false);
		byte[] colr=new byte[16];colr[3]=1;add(f,ResourceFile68k.fourcc("Colr"),129,colr);
		int[][] thumb=thumb();for(int[] r:thumb)for(int x=0;x<r.length;x++)if(r[x]==7)r[x]=3;
		add(f,cicn,-10208+4*2,cicn(thumb));add(f,cicn,-10208+4*2+2,cicn(transpose(thumb))); // Emerald (2), no pressed one
		int[][] bar=fill(12,14,3);cols(bar,0,2,1);cols(bar,2,3,6);cols(bar,8,10,6);cols(bar,10,12,1);add(f,cicn,-10223+2,cicn(bar));
		byte[] acid=new byte[46];acid[24]=1;acid[25]=2;
		same(2,KaleidoscopeScheme68k.accentOf(acid),"prefs 'Acid' byte 25 = accent");acid[24]=0;same(0,KaleidoscopeScheme68k.accentOf(acid),"byte 24 off: none");
		KaleidoscopeScheme68k k=new KaleidoscopeScheme68k(f,null,"accent",2);
		same(2,k.accent,"Emerald");same(-10200,k.accented(-10208),"vertical thumb");same(-10197,k.accented(-10205),"horizontal pressed thumb");
		same(-10221,k.accented(-10223),"progress fill");same(-12285,k.accented(-12287),"menu highlight");same(-10224,k.accented(-10224),"track unchanged");
		BufferedImage img=image(16,100);Graphics2D g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,0,false,true);g.dispose();
		same(colour(3),img.getRGB(4,50),"the accent thumb");
		img=image(16,100);g=img.createGraphics();k.drawScrollBar(g,0,0,16,100,50,0,100,KaleidoscopeScheme68k.IN_THUMB,false,true);g.dispose();
		same(colour(10),img.getRGB(4,50),"no accent pressed thumb: the scheme's own");
		img=image(100,14);g=img.createGraphics();k.drawProgressBar(g,0,0,100,14,50,0,100,false);g.dispose();
		same(colour(3),img.getRGB(20,5),"accent progress fill");
		same(0,new KaleidoscopeScheme68k(f,null,"accent",11).accent,"no second set (cicn -12256): the first colour");
		add(f,cicn,-12256,cicn(fill(8,4,1)));KaleidoscopeScheme68k fb=new KaleidoscopeScheme68k(f,null,"accent",11);
		same(11,fb.accent,"French Blue");same(-9464,fb.accented(-10208),"second-set thumb");same(-10078,fb.accented(-10223),"second-set progress fill");same(-12254,fb.accented(-12287),"second-set menu");
		same(0,new KaleidoscopeScheme68k(f,null,"accent",8).accent,"the separator item");
		same(0,new KaleidoscopeScheme68k(scheme(false),null,"plain",2).accent,"a scheme without accent colours");
		// thumbs without bars of their own (Apple platinum) over the standard bar's longer thumb: ends kept, grip centred
		ResourceFile68k t=new ResourceFile68k((File)null);int[][] th=fill(16,17,4);rows(th,0,1,1);rows(th,16,17,1);rows(th,7,10,3);add(t,cicn,-10208,cicn(th));
		KaleidoscopeScheme68k tk=new KaleidoscopeScheme68k(t,null,"thumbs");
		img=image(16,100);g=img.createGraphics();check(tk.drawThumbOver(g,0,20,16,40,true,false),"thumb drawn over");g.dispose();
		same(colour(1),img.getRGB(5,20),"first line");same(colour(1),img.getRGB(5,59),"last line at the end");
		same(colour(3),img.getRGB(5,39),"grip centred");same(colour(4),img.getRGB(5,25),"plain line repeated");same(0xffffffff,img.getRGB(5,61),"nothing past it");
		ControlManager68k.drawScrollBar(img.createGraphics(),0,0,16,100,50,0,100,0,false,tk);
	}
	static int[][] thumb(){int[][] t=fill(16,17,7);t[8][0]=-1;return t;}
}
