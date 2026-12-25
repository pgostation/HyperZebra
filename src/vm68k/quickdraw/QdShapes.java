import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Which pixels QuickDraw's shapes cover, row by row: ovals, round rectangles, arcs, slanted lines and polygons, and which
 * source pixels a scaled copy takes. The rules were fitted to some 5,000 drawings made by Apple's own QuickDraw (System 7.5.3
 * and Mac OS 9.0.4 in emulators) and give the same pixels as those (Dec 22 2026); drawings and regions both come from here.
 *
 * A shape is a list of rows from {@link #top}; each row holds the h where the shape begins and ends, in pairs, ascending.
 */
final class QdShapes {
	private static final int[] NONE={};
	final int top;final int[][] rows;
	private QdShapes(int top,int count){this.top=top;rows=new int[Math.max(0,count)][];Arrays.fill(rows,NONE);}

	QdRegion region(){return QdRegion.fromRows(top,Arrays.asList(rows));}

	/** The rectangle left, top, right, bottom with a quarter of an {@code ovalWidth} x {@code ovalHeight} oval at each corner
	 *  (an oval when these are the rectangle's own size). */
	static QdShapes roundRect(int left,int top,int right,int bottom,int ovalWidth,int ovalHeight){
		QdShapes shape=ovalWidth<=0||ovalHeight<=0?corners(left,top,right,bottom,0,0):corners(left,top,right,bottom,ovalWidth,ovalHeight);
		// a flat oval's middle row comes out a pixel too long on each side: cut to the rectangle (but not the hole in a frame)
		for(int[] row:shape.rows)if(row.length==2){row[0]=Math.max(row[0],left);row[1]=Math.min(row[1],right);}
		return shape;
	}
	/** (An oval of no height but some width still moves the right edge of an odd one: only a frame's inside comes to that.) */
	private static QdShapes corners(int left,int top,int right,int bottom,int ovalWidth,int ovalHeight){
		if(right<=left||bottom<=top)return new QdShapes(top,0);
		QdShapes shape=new QdShapes(top,bottom-top);
		int ow=Math.max(0,Math.min(ovalWidth,right-left)),oh=Math.max(0,Math.min(ovalHeight,bottom-top));
		// QuickDraw's oval: half the oval's width at a row, in half pixels (n), follows n * height / width against the squared
		// distance left over, both kept from one row to the next (32.32 fixed point)
		long ratio=ow==0?0:((long)oh<<16)/ow,odd=ratio*ratio,bump=2*odd,square=0,rest=2L*oh-1;
		int y=1-oh,n=0,leftHalf=2*left+ow,rightHalf=2*right-ow;
		int straightTop=top+oh/2,straightBottom=bottom-(oh-oh/2);
		for(int v=top;v<bottom;v++){
			if(ow==0){shape.rows[v-top]=new int[]{left,right};continue;}
			if(oh!=0&&(v<straightTop||v>=straightBottom)){
				while(square>>32<rest&&n<=ow){square+=odd;odd+=bump;n++;}
				while(square>>32>rest&&n>0){odd-=bump;square-=odd;n--;}
				y+=2;rest-=4L*(y-1);}
			int l=(leftHalf-n)>>1,r=(rightHalf+n+1)>>1;
			if(l<r)shape.rows[v-top]=new int[]{l,r};
		}
		return shape;
	}
	static QdShapes oval(int left,int top,int right,int bottom){return roundRect(left,top,right,bottom,right-left,bottom-top);}

	/** The frame a pen of {@code penWidth} x {@code penHeight} leaves inside this shape of the given rectangle and corners. */
	QdShapes frame(int left,int top,int right,int bottom,int ovalWidth,int ovalHeight,int penWidth,int penHeight){
		if(right-left<=2*penWidth||bottom-top<=2*penHeight)return this;
		if(ovalWidth<=0||ovalHeight<=0)ovalWidth=ovalHeight=0;
		QdShapes inner=corners(left+penWidth,top+penHeight,right-penWidth,bottom-penHeight,
			Math.max(0,ovalWidth-2*penWidth),Math.max(0,ovalHeight-2*penHeight));
		QdShapes frame=new QdShapes(this.top,rows.length);
		for(int i=0;i<rows.length;i++){int k=i+this.top-inner.top;
			frame.rows[i]=k<0||k>=inner.rows.length||inner.rows[k].length==0?rows[i]:without(rows[i],inner.rows[k][0],inner.rows[k][1]);}
		return frame;
	}
	private static int[] without(int[] row,int from,int to){
		int[] out=new int[row.length+2];int n=0;
		for(int i=0;i<row.length;i+=2){int l=row[i],r=row[i+1];
			if(Math.min(r,from)>l){out[n++]=l;out[n++]=Math.min(r,from);}
			if(Math.max(l,to)<r){out[n++]=Math.max(l,to);out[n++]=r;}}
		return Arrays.copyOf(out,n);
	}

	/** The part of this shape (an oval in the given rectangle, or its frame) between two angles: 0 is up, clockwise. */
	QdShapes arc(int left,int top,int right,int bottom,int startAngle,int arcAngle){
		if(Math.abs((long)arcAngle)>=360)return this;
		int start=startAngle,sweep=arcAngle;if(sweep<0){start+=sweep;sweep=-sweep;}
		start=((start%360)+360)%360;int end=start+sweep,width=right-left,height=bottom-top;
		QdShapes arc=new QdShapes(this.top,rows.length);if(sweep==0||height<=0)return arc;
		int middleH=left+width/2,middleV=top+height/2;long ratio=((long)width<<16)/height;
		for(int i=0;i<rows.length;i++){if(rows[i].length==0)continue;
			int up=middleV-(this.top+i);boolean upper=up>0;int from=upper?-90:90,to=from+180;
			int[] parts=new int[8];int n=0;
			for(int turn=-720;turn<=360;turn+=360){
				int a=Math.max(start+turn,from),b=Math.min(end+turn,to);if(a>=b)continue;
				// the angles of the upper half run from left to right, those of the lower half from right to left
				int first=edge(a,from,to,upper,middleH,ratio,up),second=edge(b,from,to,upper,middleH,ratio,up);
				int l=upper?first:second,r=upper?second:first;if(l<r){parts[n++]=l;parts[n++]=r;}}
			arc.rows[i]=both(rows[i],parts,n);}
		return arc;
	}
	private static int edge(int angle,int from,int to,boolean upper,int middleH,long ratio,int up){
		if(angle==from)return upper?Integer.MIN_VALUE:Integer.MAX_VALUE;if(angle==to)return upper?Integer.MAX_VALUE:Integer.MIN_VALUE;
		long slope=-(long)slopeFromAngle(angle)*ratio>>16;
		return (int)Math.max(-100_000,Math.min(100_000,((long)middleH<<16)+slope*up>>16));
	}
	/** A row cut to the union of up to four spans. */
	private static int[] both(int[] row,int[] parts,int n){
		if(n==0)return NONE;
		if(n==4&&parts[2]<parts[0]){int l=parts[0],r=parts[1];parts[0]=parts[2];parts[1]=parts[3];parts[2]=l;parts[3]=r;}
		if(n==4&&parts[2]<=parts[1]){parts[1]=Math.max(parts[1],parts[3]);n=2;}
		int[] out=new int[(row.length+n)*2];int m=0;
		for(int i=0;i<row.length;i+=2)for(int j=0;j<n;j+=2){int l=Math.max(row[i],parts[j]),r=Math.min(row[i+1],parts[j+1]);if(l<r){out[m++]=l;out[m++]=r;}}
		return Arrays.copyOf(out,m);
	}

	/** What a pen of {@code penWidth} x {@code penHeight} covers on its way from one point to another. */
	static QdShapes line(int h0,int v0,int h1,int v1,int penWidth,int penHeight){
		if(v1<v0){int t=h0;h0=h1;h1=t;t=v0;v0=v1;v1=t;}
		int low=Math.min(h0,h1),high=Math.max(h0,h1)+penWidth,down=v1-v0;QdShapes shape=new QdShapes(v0,down+penHeight);
		if(down==0){Arrays.fill(shape.rows,new int[]{low,high});return shape;}
		long slope=(long)(h1-h0)*0x10000/down,at=((long)h0<<16)+0x8000+slope/2;
		int[] lefts=new int[down+1],rights=new int[down+1];
		for(int i=0;i<=down;i++,at+=slope){ // a pen one pixel high; a flat line covers what it passes from one row to the next
			long l=slope>=0x10000?at-slope:slope<-0x10000?at+0x10000:at,r=slope>=0x10000?at+((long)(penWidth-1)<<16):slope<-0x10000?at-slope+((long)penWidth<<16):at+((long)penWidth<<16);
			lefts[i]=(int)Math.max(low,l>>16);rights[i]=(int)Math.min(high,r>>16);}
		for(int y=0;y<shape.rows.length;y++){int first=Math.max(0,y-penHeight+1),last=Math.min(down,y);
			int l=Math.min(lefts[first],lefts[last]),r=Math.max(rights[first],rights[last]);if(l<r)shape.rows[y]=new int[]{l,r};}
		return shape;
	}

	/** The inside (even-odd) of a closed set of line segments {h0, v0, h1, v1}: a polygon with its closing edge. */
	static QdShapes inside(List<int[]> lines){return inside(lines,new ArrayList<int[]>());}
	/**
	 * What CloseRgn makes of the lines drawn since OpenRgn, which need not be closed: a loose end (a point where an odd number of
	 * lines meet) stays an edge at its h in every row from there down, and the region ends with the last row in which an edge
	 * moves. So one upright line or two sides of a square leave an empty region, three sides the whole square, and two slanted
	 * sides the area beside them (measured on System 7.5.3 and Mac OS 9.0, Dec 24 2026).
	 */
	static QdShapes outline(List<int[]> lines){
		java.util.Map<Long,int[]> ends=new java.util.LinkedHashMap<Long,int[]>();
		for(int[] l:lines)for(int i=0;i<4;i+=2){long point=(long)l[i+1]<<32|l[i]&0xffffffffL;if(ends.remove(point)==null)ends.put(point,new int[]{l[i],l[i+1]});}
		QdShapes shape=inside(lines,ends.values());if(ends.isEmpty())return shape;
		int[] left=new int[ends.size()];int n=0;for(int[] end:ends.values())left[n++]=end[0];left=edges(left); // what the ends come to below the last line
		int rows=shape.rows.length;while(rows>0&&Arrays.equals(shape.rows[rows-1],left))rows--;
		QdShapes cut=new QdShapes(shape.top,rows);System.arraycopy(shape.rows,0,cut.rows,0,rows);return cut;
	}
	/** The h where a row changes, ascending: two edges at one place cancel. */
	private static int[] edges(int[] row){
		Arrays.sort(row);int n=0;for(int x:row){if(n>0&&row[n-1]==x)n--;else row[n++]=x;}
		return n==row.length?row:Arrays.copyOf(row,n);
	}
	/** @param ends loose ends {h, v}: with them every row has an even number of edges */
	private static QdShapes inside(List<int[]> lines,java.util.Collection<int[]> ends){
		int top=Integer.MAX_VALUE,bottom=Integer.MIN_VALUE;
		for(int[] l:lines){if(l[1]==l[3])continue;top=Math.min(top,Math.min(l[1],l[3]));bottom=Math.max(bottom,Math.max(l[1],l[3]));}
		for(int[] e:ends){top=Math.min(top,e[1]);bottom=Math.max(bottom,e[1]);}
		if(top>=bottom)return new QdShapes(0,0);
		QdShapes shape=new QdShapes(top,bottom-top);int[] counts=new int[bottom-top];
		for(int[] e:ends)for(int v=e[1];v<bottom;v++)counts[v-top]++;
		for(int[] l:lines)for(int v=Math.min(l[1],l[3]);v<Math.max(l[1],l[3]);v++)counts[v-top]++;
		for(int i=0;i<counts.length;i++){shape.rows[i]=new int[counts[i]];counts[i]=0;}
		for(int[] l:lines){if(l[1]==l[3])continue;boolean down=l[1]<l[3];int h0=down?l[0]:l[2],v0=down?l[1]:l[3],h1=down?l[2]:l[0],v1=down?l[3]:l[1];
			long slope=((long)(h1-h0)*0x10000)/(v1-v0),at=((long)h0<<16)+0x8000+slope/2+(slope<-0x10000?0x10000:slope>0&&slope<0x10000?slope:0);
			for(int v=v0;v<v1;v++,at+=slope)shape.rows[v-top][counts[v-top]++]=(int)(at>>16);}
		for(int[] e:ends)for(int v=e[1];v<bottom;v++)shape.rows[v-top][counts[v-top]++]=e[0];
		for(int i=0;i<shape.rows.length;i++)shape.rows[i]=edges(shape.rows[i]);
		return shape;
	}
	static List<int[]> closed(int[] h,int[] v){
		List<int[]> lines=new ArrayList<int[]>(h.length);
		for(int i=0;i<h.length;i++){int j=i+1==h.length?0:i+1;lines.add(new int[]{h[i],v[i],h[j],v[j]});}
		return lines;
	}

	/** SlopeFromAngle's values for 1 to 89 degrees, sign left out: Apple's table, a few units off the exact tangents in places. */
	private static final int[] SLOPES={
		1144,2289,3435,4583,5734,6888,8047,9210,10380,11556,12739,13930,15130,16340,17560,
		18792,20036,21294,22566,23853,25157,26478,27818,29179,30560,31964,33392,34846,36327,37837,
		39378,40951,42560,44205,45889,47615,49385,51202,53070,54991,56970,59009,61113,63287,65536,
		67865,70279,72785,75391,78103,80930,83882,86969,90203,93595,97161,100917,104879,109070,113512,
		118230,123255,128622,134369,140542,147196,154393,162207,170727,180059,190330,201699,214358,228551,244584,
		262850,283867,308322,337153,371673,413777,466312,533747,623533,749079,937205,1250493,1876695,3754544
	};
	/** SlopeFromAngle: dh/dv as a Fixed for an angle in degrees. */
	static int slopeFromAngle(int angle){
		int a=((angle%180)+180)%180;return a==0?0:a==90?-Integer.MAX_VALUE:a<90?-SLOPES[a-1]:SLOPES[179-a];
	}

	// ---- scaled copies

	/** The source pixel (from 0) that pixel {@code x} of {@code to} takes along a side of {@code from} pixels that is stretched
	 *  (the one under its centre); along a side that shrinks, the last of those it covers. */
	static int source(int x,int from,int to){
		if(from==to)return x;
		if(from<to)return (int)(((2L*x+1)*from+2L*to-1)/(2L*to))-1;
		return (int)Math.max(0,(2L*(x+1)*from+to)/(2L*to)-1);
	}
	/** The first source pixel covered: the same one along a stretched side. */
	static int firstSource(int x,int from,int to){return from<=to?source(x,from,to):x==0?0:source(x-1,from,to)+1;}

	/** Shrinking pixel values of an indexed or one-bit source: where in {@code values} ({@code width} x {@code height}) the highest
	 *  value lies among those each pixel of the result covers. QuickDraw keeps that one, so black lines stay in one-bit pictures.
	 *  A side of the result that is not smaller than the source's stays as long as that. */
	static int[] highest(int[] values,int width,int height,int toWidth,int toHeight){
		int w=Math.min(width,toWidth),h=Math.min(height,toHeight);int[] picked=new int[w*h];
		for(int y=0;y<h;y++){int y0=firstSource(y,height,h),y1=source(y,height,h);
			for(int x=0;x<w;x++){int x0=firstSource(x,width,w),x1=source(x,width,w),best=y0*width+x0;
				for(int v=y0;v<=y1;v++)for(int u=x0;u<=x1;u++)if(values[v*width+u]>values[best])best=v*width+u;
				picked[y*w+x]=best;}}
		return picked;
	}
	/** Shrinking a direct (16- or 32-bit) source: the mean of the pixels covered, down the columns first and then along the row,
	 *  each rounded to the nearest. {@code pixels} are inks (complements of 0xRRGGBB); {@code fiveBits}: they come from 16-bit pixels,
	 *  whose five bits count as eight by repeating the high ones. */
	static int[] mean(int[] pixels,int width,int height,int toWidth,int toHeight,boolean fiveBits){
		if(fiveBits){int[] wide=new int[width*height];for(int i=0;i<wide.length;i++){int p=~pixels[i];wide[i]=~(wide(p>>>16&255)<<16|wide(p>>>8&255)<<8|wide(p&255))&0xffffff;}pixels=wide;}
		int w=Math.min(width,toWidth),h=Math.min(height,toHeight);int[] result=new int[w*h],row=new int[width];
		for(int y=0;y<h;y++){int y0=firstSource(y,height,h),y1=source(y,height,h);
			for(int x=0;x<width;x++)row[x]=mean(pixels,y0*width+x,width,y1-y0+1);
			for(int x=0;x<w;x++){int x0=firstSource(x,width,w);result[y*w+x]=mean(row,x0,1,source(x,width,w)-x0+1);}}
		return result;
	}
	private static int wide(int value){int five=(value*31+127)/255;return five<<3|five>>2;}
	private static int mean(int[] pixels,int from,int step,int count){
		if(count==1)return pixels[from]&0xffffff;
		// (counted from white down: the values are inks, and a half goes to the lighter side)
		long r=0,g=0,b=0;for(int i=0,at=from;i<count;i++,at+=step){int p=~pixels[at];r+=p>>>16&255;g+=p>>>8&255;b+=p&255;}
		return ~((int)((2*r+count)/(2*count))<<16|(int)((2*g+count)/(2*count))<<8|(int)((2*b+count)/(2*count)))&0xffffff;
	}

	/** value * to / from to the nearest, a half away from zero: MapPt, MapRect and the like. */
	static int scaled(int value,int from,int to){
		if(from==0)return value;long p=2L*value*to;boolean negative=p<0!=from<0;long f=Math.abs((long)from),q=(Math.abs(p)+f)/(2*f);
		return (int)(negative?-q:q);
	}
	/** ScalePt: as {@link #scaled}, but what was not 0 is at least 1. */
	static int scaledSize(int value,int from,int to){int s=scaled(value,from,to);return s==0&&value!=0?value<0?-1:1:s;}
}
