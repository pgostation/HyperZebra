/**
 * How Color QuickDraw finds the pixel value of a colour in a colour table, measured on Apple's own (System 7.5.3 and Mac OS
 * 9.0.4, tools/vmtest): not the nearest colour by distance, but what the device's inverse table holds.
 * <ul>
 * <li>A table with colours: each component is cut to its top four bits, and the entry with the smallest sum of differences of
 *     those wins; on a tie the first entry, then the last (white and black as a rule), then the others in order.
 *     {@link #index} looks at the whole colour again among the entries that are the same in those four bits (Color2Index, and
 *     the colours of a source with a table of its own); {@link #cell} does not (32- and 16-bit pixels, arithmetic modes).
 * <li>A table of greys only: the luminance (5 red + 9 green + 2 blue) / 16 and the grey nearest to it, the darker on a tie.
 * </ul>
 * An entry that is there more than once with the very colour asked for gives its last copy, white the first entry (the pixel
 * looks the same): Factory 1.1 cycles entries 128-144 and draws its wall in a colour they hold too.
 */
final class ColorMatch {
	private final int[] palette;private final int size;
	/** Greys only: the entry for each luminance 0-255; else null. */
	private final short[] greys;
	/** The entry for the top four bits of red, green and blue, worked out when first asked for (-1 = not yet). */
	private final short[] cells;
	/** The last entry with the same colour as each entry, and the next one (or -1) with the same top four bits. */
	private int[] last,mate;

	ColorMatch(int[] palette){
		this.palette=palette;size=palette.length;greys=greys(palette);
		if(greys!=null)cells=null;else{cells=new short[4096];java.util.Arrays.fill(cells,(short)-1);}
	}
	/** The entry for each luminance when {@code colors} are all greys, else null. Black and
	 *  white count even where the table has neither: as pixel values of all ones and 0. */
	private static short[] greys(int[] colors){
		for(int c:colors)if((c>>>16&255)!=(c&255)||(c>>>8&255)!=(c&255))return null;
		int[] entry=new int[256];java.util.Arrays.fill(entry,-1);
		for(int i=0;i<colors.length;i++)if(entry[colors[i]&255]<0)entry[colors[i]&255]=i;
		if(entry[0]<0)entry[0]=255;if(entry[255]<0)entry[255]=0;
		short[] result=new short[256];
		for(int l=0,below=0;l<256;l++){if(entry[l]>=0)below=l;int above=l;while(entry[above]<0)above++;
			result[l]=(short)entry[l-below<=above-l?below:above];}
		return result;
	}
	boolean isFor(int[] colors){return java.util.Arrays.equals(palette,colors);}
	/** Color2Index: the pixel value of an 0xRRGGBB colour. */
	int index(int rgb){
		rgb&=0xffffff;int best;
		if(greys!=null)best=grey((5*(rgb>>>16&255)+9*(rgb>>>8&255)+2*(rgb&255))*257>>>12);
		else{
			best=cell(rgb);links();
			if(mate[best]>=0||(palette[best]&0xffffff)!=rgb){int distance=distance(best,rgb);
				for(int i=first(best);i>=0;i=mate[i]){int d=distance(i,rgb);if(d<distance||d==distance&&i<best){distance=d;best=i;}}}
		}
		return same(best,rgb);
	}
	/** The pixel value a 32-bit pixel gets in the arithmetic and Boolean modes: from the top four bits alone. */
	int cell(int rgb){
		int r=rgb>>>20&15,g=rgb>>>12&15,b=rgb>>>4&15;if(greys!=null)return grey(5*r+9*g+2*b);
		int at=r<<8|g<<4|b,found=cells[at];if(found<0)cells[at]=(short)(found=nearest(palette,4,r,g,b));return found;
	}
	/** The pixel value a pixel of {@code depth} (16 or 32) gets in srcCopy: as {@link #cell}, but onto greys from all its bits. */
	int copied(int rgb,int depth){
		if(greys==null)return same(cell(rgb),rgb);
		int r=rgb>>>16&255,g=rgb>>>8&255,b=rgb&255;
		if(depth==16&&size==2){r&=0xf8;g&=0xf8;b&=0xf8;}
		else if(depth==16){int value=(r>>>3)<<10|(g>>>3)<<5|b>>>3;r=value>>>7&255;g=value>>>2&255;b=value<<3&255;} // each taken as a byte of the 16-bit pixel: the next component's bits below its own five
		return same(grey((5*r+9*g+2*b)>>>4),rgb);
	}
	private int grey(int luminance){return greys[luminance]&size-1;}
	private int same(int best,int rgb){
		if((palette[best]&0xffffff)!=(rgb&0xffffff)||best==0&&(rgb&0xffffff)==0xffffff)return best;links();return last[best];}
	private int distance(int i,int rgb){int c=palette[i];
		return Math.abs((c>>>16&255)-(rgb>>>16&255))+Math.abs((c>>>8&255)-(rgb>>>8&255))+Math.abs((c&255)-(rgb&255));}
	private int first(int i){int key=palette[i]&0xf0f0f0;for(int k=0;k<size;k++)if((palette[k]&0xf0f0f0)==key)return k;return i;}
	private void links(){
		if(last!=null)return;int[] l=new int[size],m=new int[size];java.util.HashMap<Integer,Integer> color=new java.util.HashMap<Integer,Integer>(),cell=new java.util.HashMap<Integer,Integer>();
		for(int i=size-1;i>=0;i--){int c=palette[i]&0xffffff;Integer same=color.putIfAbsent(c,i);l[i]=same==null?i:same;
			Integer next=cell.put(c&0xf0f0f0,i);m[i]=next==null?-1:next;}
		mate=m;last=l;
	}
	/** The entry of {@code colors} nearest to components of {@code bits} bits. */
	private static int nearest(int[] colors,int bits,int r,int g,int b){
		int best=0,distance=Integer.MAX_VALUE,n=colors.length,shift=8-bits,mask=(1<<bits)-1;
		for(int k=0;k<n;k++){int i=k==0?0:k==1?n-1:k-1,c=colors[i];
			int d=Math.abs((c>>>16+shift&mask)-r)+Math.abs((c>>>8+shift&mask)-g)+Math.abs((c>>>shift&mask)-b);
			if(d<distance){distance=d;best=i;if(d==0)break;}}
		return best;
	}
	/** MakeITable's bytes for a colour table (0xRRGGBB in table order) at {@code resolution} 3 to 5: the positions in the table. */
	static byte[] inverse(int[] colors,int resolution){
		int levels=1<<resolution,up=8-resolution;byte[] cells=new byte[levels*levels*levels];short[] greys=greys(colors);
		for(int r=0,o=0;r<levels;r++)for(int g=0;g<levels;g++)for(int b=0;b<levels;b++,o++)
			cells[o]=(byte)(greys!=null?greys[(5*r+9*g+2*b)<<up>>>4]:nearest(colors,resolution,r,g,b));
		return cells;
	}

	/**
	 * One component of an arithmetic transfer mode (32 blend, 33 addPin, 34 addOver, 35 subPin, 37 adMax, 38 subOver, 39 adMin)
	 * at {@code bits} bits: 8, or 5 where the pixels are 16-bit ones. {@code op} is the port's 16-bit OpColor component.
	 * Blending with an OpColor of 50% grey ({@link #half}) is the average, cut; with any other it is rounded.
	 */
	static int arithmetic(int mode,int source,int destination,int op,int bits,boolean half){
		int mask=(1<<bits)-1;
		switch(mode){
			case 32:return half?source+destination>>>1:source*op+destination*(65536-op)+32768>>>16;
			case 33:return Math.min(op>>>16-bits,source+destination);
			case 34:return source+destination&mask;
			case 35:return Math.max(op>>>16-bits,destination-source);
			case 37:return Math.max(source,destination);
			case 38:return destination-source&mask;
			case 39:return Math.min(source,destination);
			default:return source;}
	}
	/** A 16-bit pixel as 0xRRGGBB: each five bits with their top three repeated below. */
	static int rgb555(int v){int r=v>>>10&31,g=v>>>5&31,b=v&31;return (r<<3|r>>>2)<<16|(g<<3|g>>>2)<<8|b<<3|b>>>2;}
	/** 50% grey, or as good as: 7FF0 to 8010 were measured so, 7F00 and 8080 not. */
	static boolean half(int red,int green,int blue){return near(red)&&near(green)&&near(blue);}
	private static boolean near(int c){return c>=0x7ff0&&c<=0x8010;}
}
