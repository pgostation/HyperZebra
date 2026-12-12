/**
 * Two-colour dithering of a finished 3D picture (SHADER-SPEC-ja.md §11, dither3D): the look of a card on a classic Mac, in
 * whole card pixels. It runs on the picture every renderer gives back (software, wgpu, the browser's WebGPU), in Java with
 * whole numbers only, so it is the same dots everywhere.
 * <ul>
 * <li>atkinson: Bill Atkinson's error diffusion (MacPaint's, HyperCard's): each dot's error, an eighth of it to six
 *     neighbours and the rest dropped, so light and dark areas stay clean. The dots move when the picture does.</li>
 * <li>ordered: an 8x8 Bayer threshold - a fixed pattern for each grey that does not crawl when the scene moves.</li>
 * </ul>
 * A dot is the average of its cell (dotSize card pixels square); a cell mostly see-through stays see-through (the card shows).
 */
final class Dither3D {
	private Dither3D(){}

	static final int NONE=0,ATKINSON=1,ORDERED=2;
	static final String[] NAMES={"none","atkinson","ordered"};
	static int id(String name){
		String n=name.trim().toLowerCase(java.util.Locale.ROOT);
		for(int i=0;i<NAMES.length;i++)if(NAMES[i].equals(n))return i;
		return -1;
	}
	static String name(int id){ return id>=0&&id<NAMES.length?NAMES[id]:"none"; }

	/** The 8x8 Bayer matrix, 0..63 */
	private static final int[] BAYER={
		0,32,8,40,2,34,10,42, 48,16,56,24,50,18,58,26, 12,44,4,36,14,46,6,38, 60,28,52,20,62,30,54,22,
		3,35,11,43,1,33,9,41, 51,19,59,27,49,17,57,25, 15,47,7,39,13,45,5,37, 63,31,55,23,61,29,53,21};

	/**
	 * Dithers w × h ARGB pixels in place by the look (nothing when its dither is none). cell: picture pixels a dot (the
	 * look's dot size times the picture's pixels a card pixel).
	 */
	static void apply(Look3D look,int[] px,int w,int h,int cell){
		if(look.dither==NONE||w<=0||h<=0)return;
		int c=Math.max(1,cell);
		int cw=(w+c-1)/c,ch=(h+c-1)/c;
		int[] lum=new int[cw*ch];
		boolean[] clear=new boolean[cw*ch];
		for(int cy=0;cy<ch;cy++)for(int cx=0;cx<cw;cx++){
			int x0=cx*c,y0=cy*c,x1=Math.min(w,x0+c),y1=Math.min(h,y0+c);
			long l=0,a=0;int n=0;
			for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
				int p=px[y*w+x],pa=p>>>24;
				l+=(long)((p>>16&255)*77+(p>>8&255)*150+(p&255)*29)*pa; // (sRGB luminance, weighted by how opaque)
				a+=pa; n++;
			}
			int i=cy*cw+cx;
			clear[i]=a*2<255L*n;
			lum[i]=a==0?0:(int)(l/a>>8);
		}
		int ink=0xff000000|look.ditherInk,paper=0xff000000|look.ditherPaper;
		int[] dot=new int[cw*ch];
		if(look.dither==ORDERED){
			for(int cy=0;cy<ch;cy++)for(int cx=0;cx<cw;cx++){
				int i=cy*cw+cx;
				dot[i]=clear[i]?0:lum[i]>BAYER[(cy&7)*8+(cx&7)]*4+1?paper:ink;
			}
		}else{
			int[] err=new int[cw*(ch+2)+2];
			for(int cy=0;cy<ch;cy++)for(int cx=0;cx<cw;cx++){
				int i=cy*cw+cx;
				if(clear[i]){ dot[i]=0; continue; }
				int old=lum[i]+err[i];
				int now=old<128?0:255;
				dot[i]=now==0?ink:paper;
				int e=(old-now)/8;
				if(e==0)continue;
				if(cx+1<cw)err[i+1]+=e;
				if(cx+2<cw)err[i+2]+=e;
				if(cy+1<ch){ if(cx>0)err[i+cw-1]+=e; err[i+cw]+=e; if(cx+1<cw)err[i+cw+1]+=e; }
				if(cy+2<ch)err[i+2*cw]+=e;
			}
		}
		for(int cy=0;cy<ch;cy++)for(int cx=0;cx<cw;cx++){
			int d=dot[cy*cw+cx];
			int x0=cx*c,y0=cy*c,x1=Math.min(w,x0+c),y1=Math.min(h,y0+c);
			for(int y=y0;y<y1;y++)java.util.Arrays.fill(px,y*w+x0,y*w+x1,d);
		}
	}
}
