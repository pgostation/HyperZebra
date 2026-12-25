import java.awt.image.BufferedImage;

/**
 * The smooth zoom's magnifiers (SmoothScaler): Bresenham repeats pixels, bicubic interpolates (flat stays flat, a ramp
 * stays a ramp), and the enhanced Scale2x rules keep straight edges, rectangles, single pixels and checkerboards sharp while
 * diagonals get anti-aliased edges; auto keeps drawn pixel art like Scale2x+ but smooths dithered textures like bicubic;
 * masks and premultiplied images scale the same way. Headless.
 */
public class SmoothScalerTest {
	private static int failures;
	private static void check(boolean ok,String what){System.out.println((ok?"ok   ":"FAIL ")+what);if(!ok)failures++;}

	public static void main(String[] args){
		bresenham();bicubic();scale2x();auto();images();
		if(failures>0){System.out.println(failures+" smooth scaler check(s) failed");System.exit(1);}
		System.out.println("Smooth scaler test passed.");
	}

	static int[] picture(int w,int h,int background){int[] p=new int[w*h];java.util.Arrays.fill(p,background);return p;}
	static boolean uniformBlock(int[] hi,int stride,int x,int y,int s){int c=hi[y*s*stride+x*s];for(int j=0;j<s;j++)for(int i=0;i<s;i++)if(hi[(y*s+j)*stride+x*s+i]!=c)return false;return true;}
	static java.util.Set<Integer> colours(int[] p){java.util.Set<Integer> c=new java.util.HashSet<Integer>();for(int v:p)c.add(v);return c;}

	static void bresenham(){
		int[] src={0x112233,0x445566,0x778899,0xaabbcc};
		for(int s=2;s<=4;s++){int[] up=SmoothScaler.scale(SmoothScaler.BRESENHAM,src,2,2,s,false);boolean ok=true;
			for(int y=0;y<2*s;y++)for(int x=0;x<2*s;x++)if(up[y*2*s+x]!=src[(y/s)*2+x/s])ok=false;
			check(ok,"Bresenham x"+s+" repeats every pixel as a solid block");}
	}

	static void bicubic(){
		int[] flat=picture(5,5,0x406080);
		check(colours(SmoothScaler.scale(SmoothScaler.BICUBIC,flat,5,5,3,false)).size()==1,"bicubic keeps a flat area flat");
		int w=8;int[] ramp=new int[w*3];for(int y=0;y<3;y++)for(int x=0;x<w;x++){int v=x*32;ramp[y*w+x]=v<<16|v<<8|v;}
		int s=4;int[] up=SmoothScaler.scale(SmoothScaler.BICUBIC,ramp,w,3,s,false);
		boolean monotonic=true;int row=s*w*s+0; // first hi-res row of the middle source row
		for(int x=s;x<(w-1)*s;x++)if((up[row+x+1]&255)<(up[row+x]&255))monotonic=false;
		int a=up[row+3*s]&255,b=up[row+3*s+s-1]&255; // inside source pixel 3 (value 96): from below 96 to above it
		check(monotonic&&a<96&&b>96,"bicubic interpolates a ramp smoothly across each pixel ("+a+".."+b+" around 96)");
	}

	static void scale2x(){
		int s=3,W=8,H=8,black=0,white=0xffffff;
		// a filled rectangle: its straight edges and corners stay sharp
		int[] rect=picture(W,H,white);for(int y=2;y<6;y++)for(int x=2;x<6;x++)rect[y*W+x]=black;
		int[] up=SmoothScaler.scale(SmoothScaler.SCALE2X,rect,W,H,s,false);boolean sharp=true;
		for(int y=0;y<H;y++)for(int x=0;x<W;x++)if(!uniformBlock(up,W*s,x,y,s))sharp=false;
		check(sharp&&colours(up).size()==2,"Scale2x+ keeps a rectangle sharp (edges and corners)");
		// a single pixel and a checkerboard stay as they are
		int[] dot=picture(5,5,white);dot[2*5+2]=black;
		check(colours(SmoothScaler.scale(SmoothScaler.SCALE2X,dot,5,5,s,false)).size()==2,"Scale2x+ leaves a single pixel alone");
		int[] checker=new int[36];for(int i=0;i<36;i++)checker[i]=((i/6+i%6)&1)==0?black:white;
		check(colours(SmoothScaler.scale(SmoothScaler.SCALE2X,checker,6,6,s,false)).size()==2,"Scale2x+ leaves a checkerboard alone");
		// a 45-degree staircase gets blended corners along the diagonal, and the flat parts stay flat
		int[] stairs=picture(W,H,white);for(int y=0;y<H;y++)for(int x=0;x<W;x++)if(x+y>=W)stairs[y*W+x]=black;
		up=SmoothScaler.scale(SmoothScaler.SCALE2X,stairs,W,H,s,false);
		java.util.Set<Integer> c=colours(up);
		check(c.size()>2,"Scale2x+ anti-aliases a 45-degree staircase ("+c.size()+" colours)");
		check(uniformBlock(up,W*s,0,0,s)&&uniformBlock(up,W*s,7,7,s),"the areas away from the edge stay solid");
		// pixel (4,4) is a black step of the staircase: its top-left corner, which the diagonal crosses, mixes in white; its centre stays black
		int corner=up[(4*s)*W*s+4*s],centre=up[(4*s+1)*W*s+4*s+1];
		check(corner!=black&&corner!=white&&centre==black,"the cut corner of a step mixes in the other colour ("+Integer.toHexString(corner)+")");
		// a 1-pixel diagonal line stays connected (its corners toward the line are kept)
		int[] diag=picture(6,6,white);for(int i=0;i<6;i++)diag[i*6+i]=black;
		up=SmoothScaler.scale(SmoothScaler.SCALE2X,diag,6,6,s,false);
		boolean centres=true;for(int i=0;i<6;i++)if(up[(i*s+s/2)*6*s+i*s+s/2]!=black)centres=false;
		check(centres&&colours(up).size()>2,"a thin diagonal keeps its pixels' centres and gets smoothed edges");
		// Scale2x's rule: a white pixel beside the line has its corner toward the line filled in, so the line stays connected
		int beside=up[(2*s+s-1)*6*s+3*s]; // pixel (3,2): bottom-left output pixel, between the line's (2,2) and (3,3)
		check(beside!=white,"a white pixel beside a thin diagonal gets its corner toward the line ("+Integer.toHexString(beside)+")");
		// a 2:1 staircase is cut along its slope: the black end of a step and the white pixel in the notch above it both change
		int[] slope=picture(12,6,white);for(int y=0;y<6;y++)for(int x=0;x<12;x++)if(x+2*y>=12)slope[y*12+x]=black;
		up=SmoothScaler.scale(SmoothScaler.SCALE2X,slope,12,6,4,false);
		check(colours(up).size()>2&&!uniformBlock(up,48,6,3,4)&&!uniformBlock(up,48,7,2,4)&&uniformBlock(up,48,7,3,4),"Scale2x+ cuts a 2:1 staircase along its slope");
	}

	static void auto(){
		int s=2,W=12,H=12,black=0,white=0xffffff;
		// drawn pixel art comes out exactly as Scale2x+ draws it: a rectangle, a black-and-white checkerboard, a one-pixel
		// diagonal line between two colours
		int[] rect=picture(W,H,white);for(int y=3;y<9;y++)for(int x=3;x<9;x++)rect[y*W+x]=black;
		int[] checker=new int[W*H];for(int i=0;i<W*H;i++)checker[i]=((i/W+i%W)&1)==0?black:white;
		int[] line=new int[W*H];for(int y=0;y<H;y++)for(int x=0;x<W;x++)line[y*W+x]=x==y?black:x>y?0xff0000:0x0000ff;
		for(int[] art:new int[][]{rect,checker,line})
			check(java.util.Arrays.equals(SmoothScaler.scale(SmoothScaler.AUTO,art,W,H,s,false),SmoothScaler.scale(SmoothScaler.SCALE2X,art,W,H,s,false)),
				"auto draws pixel art as Scale2x+ ("+(art==rect?"rectangle":art==checker?"checkerboard":"diagonal line")+")");
		// a dithered texture of several colours (an 8-bit shaded sprite) is smoothed like bicubic inside, where Scale2x+ leaves blocks
		java.util.Random random=new java.util.Random(7);int[] palette={0x666600,0x999900,0x663300,0x996600,0x333300};
		int[] texture=new int[W*H];for(int i=0;i<W*H;i++)texture[i]=palette[random.nextInt(palette.length)];
		int[] auto=SmoothScaler.scale(SmoothScaler.AUTO,texture,W,H,s,false),bicubic=SmoothScaler.scale(SmoothScaler.BICUBIC,texture,W,H,s,false),
			scale2x=SmoothScaler.scale(SmoothScaler.SCALE2X,texture,W,H,s,false);
		int same=0,blocks=0;
		for(int y=2;y<H-2;y++)for(int x=2;x<W-2;x++){boolean b=true;
			for(int j=0;j<s;j++)for(int i=0;i<s;i++){int o=(y*s+j)*W*s+x*s+i;if(auto[o]!=bicubic[o])b=false;}
			if(b)same++;if(uniformBlock(scale2x,W*s,x,y,s))blocks++;}
		int inner=(W-4)*(H-4);
		check(same*10>=inner*9,"auto smooths a dithered texture like bicubic ("+same+" of "+inner+" inner pixels)");
		check(blocks*2>=inner,"(Scale2x+ leaves most of it as blocks: "+blocks+" of "+inner+")");
		// two close shades in a checkerboard (a dark dither) count as texture, unlike black and white
		int[] dark=new int[W*H];for(int i=0;i<W*H;i++)dark[i]=((i/W+i%W)&1)==0?0x111111:0x444444;
		auto=SmoothScaler.scale(SmoothScaler.AUTO,dark,W,H,s,false);
		int o=(5*s)*W*s+5*s;
		check(auto[o]!=dark[5*W+5]&&java.util.Arrays.equals(auto,SmoothScaler.scale(SmoothScaler.BICUBIC,dark,W,H,s,false)),"auto smooths a dark two-shade dither like bicubic ("+Integer.toHexString(auto[o])+")");
		check(SmoothZoom.parse("auto",-1)==SmoothZoom.AUTO&&SmoothZoom.valid(SmoothZoom.AUTO),"\"auto\" is a smooth zoom choice");
	}

	static void images(){
		BufferedImage mask=new BufferedImage(6,6,BufferedImage.TYPE_BYTE_BINARY);for(int i=0;i<6;i++)mask.setRGB(i,5-i,0xffffff);
		BufferedImage up=SmoothScaler.scaleMask(mask,4,SmoothScaler.SCALE2X);java.util.Set<Integer> levels=new java.util.HashSet<Integer>();
		for(int y=0;y<up.getHeight();y++)for(int x=0;x<up.getWidth();x++)levels.add(up.getRaster().getSample(x,y,0));
		check(up.getWidth()==24&&up.getType()==BufferedImage.TYPE_BYTE_GRAY&&levels.size()>2,"a 1-bit glyph mask scales into grey coverage ("+levels.size()+" levels)");
		BufferedImage icon=new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);icon.setRGB(1,1,0xffff0000);icon.setRGB(2,1,0xffff0000);
		BufferedImage big=SmoothScaler.scaleImage(icon,3,SmoothScaler.BICUBIC);
		// Catmull-Rom's lobes ring by a level or two two pixels away; the colour itself stays red at full coverage (premultiplied: no dark fringe)
		boolean clear=(big.getRGB(0,0)>>>24)<=2,opaque=(big.getRGB(4,4)>>>24)==255&&(big.getRGB(4,4)&0xffffff)==0xff0000;
		check(big.getWidth()==12&&clear&&opaque,"an icon with transparency keeps its alpha");
		BufferedImage hq=SmoothScaler.scaleImage(icon,4,SmoothScaler.SCALE2X);
		check(hq.getWidth()==16&&(hq.getRGB(0,0)>>>24)==0&&(hq.getRGB(6,6)>>>24)==255,"Scale2x+ scales an icon with transparency");
		int[] six=SmoothScaler.scale(SmoothScaler.SCALE2X,new int[]{1,2,3,4},2,2,6,false);
		check(six.length==144,"factors beyond 4 run Scale2x+ twice (6 = 3 x 2)");
	}
}
