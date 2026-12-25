import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.Map;
import org.w3c.dom.Element;
import org.w3c.dom.Node;

/** SVG の主要なフィルタープリミティブを、同一サイズの透明画像上で順に合成する。 */
final class SvgFilter {
	static final class Primitive {
		final String type;
		final LinkedHashMap<String,String> attributes=new LinkedHashMap<>();
		final ArrayList<String> mergeInputs=new ArrayList<>();
		Primitive(String type){this.type=type;}
		String get(String name,String fallback){return attributes.getOrDefault(name,fallback);}
		@Override public boolean equals(Object other){return other instanceof Primitive p&&type.equals(p.type)&&attributes.equals(p.attributes)&&mergeInputs.equals(p.mergeInputs);}
		@Override public int hashCode(){return java.util.Objects.hash(type,attributes,mergeInputs);}
	}
	final ArrayList<Primitive> primitives=new ArrayList<>();
	SvgFilter(){}

	static SvgFilter fromSvg(Element filter){
		SvgFilter result=new SvgFilter();
		for(Node child=filter.getFirstChild();child!=null;child=child.getNextSibling()){
			if(!(child instanceof Element element))continue;
			String name=element.getLocalName()!=null?element.getLocalName():element.getTagName();
			if(!supported(name))continue;
			Primitive p=new Primitive(name);
			var attrs=element.getAttributes();
			for(int i=0;i<attrs.getLength();i++){Node a=attrs.item(i);if(!a.getNodeName().contains(":"))p.attributes.put(a.getNodeName(),a.getNodeValue());}
			for(String declaration:element.getAttribute("style").split(";")){int colon=declaration.indexOf(':');if(colon>0)p.attributes.put(declaration.substring(0,colon).trim(),declaration.substring(colon+1).trim());}
			if(name.equals("feMerge"))for(Node node=element.getFirstChild();node!=null;node=node.getNextSibling())
				if(node instanceof Element entry&&"feMergeNode".equals(entry.getLocalName()!=null?entry.getLocalName():entry.getTagName()))p.mergeInputs.add(entry.getAttribute("in"));
			if(name.equals("feComponentTransfer"))for(Node node=element.getFirstChild();node!=null;node=node.getNextSibling()){
				if(!(node instanceof Element function))continue;String channel=function.getLocalName()!=null?function.getLocalName():function.getTagName();
				if(!channel.matches("feFunc[RGBA]"))continue;
				var functionAttrs=function.getAttributes();for(int i=0;i<functionAttrs.getLength();i++){Node a=functionAttrs.item(i);p.attributes.put(channel+"."+a.getNodeName(),a.getNodeValue());}
			}
			result.primitives.add(p);
		}
		return result;
	}
	private static boolean supported(String name){if(name==null)return false;return switch(name){
		case "feGaussianBlur","feDropShadow","feOffset","feFlood","feComposite","feMerge","feColorMatrix","feComponentTransfer","feMorphology","feBlend" -> true;
		default -> false;
	};}
	/** Whether a browser's own SVG filter draws every step as apply does: only the SVG steps read here, none of HyperZebra's
	 *  own (a screen effect). The player's page applies such a filter itself over the layers it composes with the card's 3D
	 *  space (VisualEffects.pageFilter) */
	boolean browserDrawn(){
		if(primitives.isEmpty())return false;
		for(Primitive p:primitives)if(!supported(p.type))return false;
		return true;
	}
	int padding(){
		float pad=0;
		for(Primitive p:primitives){
			double[] deviation=numbers(p.get("stdDeviation","0"));float blur=deviation.length>0?(float)(Math.max(deviation[0],deviation.length>1?deviation[1]:deviation[0])*4):0;
			if(p.type.equals("feGaussianBlur")||p.type.equals("feDropShadow"))pad+=blur;
			if(p.type.equals("feMorphology")){double[] radius=numbers(p.get("radius","0"));if(radius.length>0)pad+=Math.max(radius[0],radius.length>1?radius[1]:radius[0]);}
			if(p.type.equals("feOffset")||p.type.equals("feDropShadow"))pad+=Math.max(Math.abs(number(p.get("dx","0"),0)),Math.abs(number(p.get("dy","0"),0)));
			if(p.type.equals(SCREEN))pad+=ScreenEffects.padding(p.get("kind",""),number(p.get("amount","0"),0));
		}
		return Math.min(512,Math.max(0,(int)Math.ceil(pad+4)));
	}
	/** Spatial filter values are in card pixels, including when Swing draws a magnified layer. */
	SvgFilter scaled(double scale) {
		if(scale==1)return this;
		SvgFilter result=new SvgFilter();
		for(Primitive original:primitives){
			Primitive p=new Primitive(original.type);p.attributes.putAll(original.attributes);p.mergeInputs.addAll(original.mergeInputs);
			if(p.type.equals("feGaussianBlur")||p.type.equals("feDropShadow")){
				double[] values=numbers(p.get("stdDeviation",p.type.equals("feDropShadow")?"2":"0"));
				if(values.length>0)p.attributes.put("stdDeviation",(Math.max(0,Math.min(32,values[0]))*scale)+" "+(Math.max(0,Math.min(32,values.length>1?values[1]:values[0]))*scale));
			}
			if(p.type.equals("feOffset")||p.type.equals("feDropShadow"))for(String key:new String[]{"dx","dy"})p.attributes.put(key,Double.toString(number(p.get(key,p.type.equals("feDropShadow")?"2":"0"),0)*scale));
			if(p.type.equals("feMorphology")){
				double[] v=numbers(p.get("radius","0"));if(v.length>0)p.attributes.put("radius",(v[0]*scale)+" "+((v.length>1?v[1]:v[0])*scale));
			}
			if(p.type.equals(SCREEN))p.attributes.put("scale",Double.toString(number(p.get("scale","1"),1)*scale));
			result.primitives.add(p);
		}
		return result;
	}

	/** A screen effect of the effects property (ScreenEffects): kind, amount, mode (mirror's way), scale (screen pixels a card
	 *  pixel takes); made by VisualEffects only, never read from an SVG filter */
	static final String SCREEN="hzScreen";
	/** Whether the picture changes with time (a screen effect's glitch or grain) */
	boolean timed(){
		for(Primitive p:primitives)if(p.type.equals(SCREEN)&&ScreenEffects.timed(p.get("kind",""),number(p.get("amount","0"),0)))return true;
		return false;
	}
	/** A number that is the same at all times that give the same picture */
	long timeKey(long timeUs){
		long key=0;
		for(Primitive p:primitives)if(p.type.equals(SCREEN))key=key*31+ScreenEffects.timeKey(p.get("kind",""),number(p.get("amount","0"),0),timeUs);
		return key;
	}
	BufferedImage apply(BufferedImage source){ return apply(source,0); }
	/**
	 * Whether what the filter gives has no detail finer than a card pixel: a chain of steps (pixelsOnly, so nothing sharp is
	 * merged back in, as a drop shadow merges its SourceGraphic) with a Gaussian blur of a card pixel or more
	 */
	boolean softens(){
		if(!pixelsOnly())return false;
		for(Primitive p:primitives)if(p.type.equals("feGaussianBlur")){
			double[] d=numbers(p.get("stdDeviation","0"));
			if(d.length>0&&Math.max(d[0],d.length>1?d[1]:d[0])>=1)return true;
		}
		return false;
	}
	/**
	 * Whether every step works on what the step before gave (no named inputs or results) and is one the effects property
	 * makes: a screen effect, a Gaussian blur, a colour matrix or a component transfer. applyPixels does such a filter.
	 */
	boolean pixelsOnly(){
		if(primitives.isEmpty())return false;
		for(Primitive p:primitives){
			if(!p.get("in","").isEmpty()||!p.get("result","").isEmpty())return false;
			switch(p.type){
				case SCREEN,"feGaussianBlur","feColorMatrix","feComponentTransfer" -> {}
				default -> { return false; }
			}
		}
		return true;
	}
	/** A pixelsOnly filter on w × h ARGB pixels at a time, as apply does it without making an image for each step (in is not
	 *  changed): a new array, or in itself when nothing changes */
	int[] applyPixels(int[] in,int w,int h,long timeUs){
		int[] px=in;
		for(Primitive p:primitives)px=switch(p.type){
			case SCREEN -> ScreenEffects.apply(p.get("kind",""),number(p.get("amount","0"),0),p.get("mode",""),px,w,h,number(p.get("scale","1"),1),timeUs);
			case "feGaussianBlur" -> blurPixels(px,w,h,p.get("stdDeviation","0"),p.get("edgeMode","none").equals("duplicate"));
			case "feColorMatrix" -> matrixPixels(px,w,h,colorMatrix(p));
			case "feComponentTransfer" -> transferPixels(px,w,h,p);
			default -> px;
		};
		return px;
	}
	/** The filter at a time (microseconds of the card's playback clock): what glitch and grain show then */
	BufferedImage apply(BufferedImage source,long timeUs){
		BufferedImage previous=source;
		Map<String,BufferedImage> named=new LinkedHashMap<>();
		named.put("SourceGraphic",source); // (SourceAlpha made when a step takes it: input)
		for(Primitive p:primitives){
			BufferedImage input=input(named,p.get("in",""),previous,source);
			BufferedImage output=switch(p.type){
				case "feGaussianBlur" -> blur(input,p.get("stdDeviation","0"),p.get("edgeMode","none").equals("duplicate"));
				case "feOffset" -> offset(input,number(p.get("dx","0"),0),number(p.get("dy","0"),0));
				case "feFlood" -> flood(source.getWidth(),source.getHeight(),p);
				case "feDropShadow" -> shadow(input,p);
				case "feColorMatrix" -> matrix(input,p);
				case "feComponentTransfer" -> componentTransfer(input,p);
				case "feMorphology" -> morphology(input,p);
				case "feComposite" -> p.get("operator","over").equals("arithmetic")?arithmetic(input,input(named,p.get("in2",""),previous,source),p):composite(input,input(named,p.get("in2",""),previous,source),p);
				case "feBlend" -> blend(input,input(named,p.get("in2",""),previous,source),p.get("mode","normal"));
				case "feMerge" -> merge(named,p,previous,source);
				case SCREEN -> screen(input,p,timeUs);
				default -> input;
			};
			previous=output;
			String result=p.get("result","");if(!result.isEmpty())named.put(result,output);
		}
		return previous;
	}
	private static BufferedImage screen(BufferedImage source,Primitive p,long timeUs){
		int w=source.getWidth(),h=source.getHeight();
		int[] in=argb(source),out=ScreenEffects.apply(p.get("kind",""),number(p.get("amount","0"),0),p.get("mode",""),in,w,h,number(p.get("scale","1"),1),timeUs);
		return out==in?source:image(out,w,h);
	}
	private static BufferedImage input(Map<String,BufferedImage> named,String ref,BufferedImage previous,BufferedImage source){
		if(ref.isEmpty())return previous;
		if(ref.equals("SourceAlpha")&&!named.containsKey(ref))named.put(ref,alpha(source));
		return named.getOrDefault(ref,empty(source.getWidth(),source.getHeight()));
	}
	private static BufferedImage empty(int w,int h){return new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);}
	/** All pixels as ARGB: a raster copy for an int ARGB image (getRGB converts each pixel through the colour model) */
	private static int[] argb(BufferedImage b){
		int w=b.getWidth(),h=b.getHeight();
		if(w<=0||h<=0)return new int[0];
		if(b.getType()==BufferedImage.TYPE_INT_ARGB)return (int[])b.getRaster().getDataElements(0,0,w,h,null);
		return b.getRGB(0,0,w,h,null,0,w);
	}
	/** b's pixels as a w×h array (the other input of a two-input step; the old per-pixel reads failed past b's size) */
	private static int[] argb(BufferedImage b,int w,int h){
		if(b.getWidth()==w&&b.getHeight()==h)return argb(b);
		int[] px=new int[w*h],in=argb(b);int bw=b.getWidth(),cw=Math.min(w,bw),ch=Math.min(h,b.getHeight());
		for(int y=0;y<ch;y++)System.arraycopy(in,y*bw,px,y*w,cw);
		return px;
	}
	private static BufferedImage image(int[] px,int w,int h){BufferedImage r=empty(w,h);if(w>0&&h>0)r.getRaster().setDataElements(0,0,w,h,px);return r;}
	private static BufferedImage alpha(BufferedImage source){
		int[] in=argb(source);for(int i=0;i<in.length;i++)in[i]&=0xff000000;
		return image(in,source.getWidth(),source.getHeight());
	}
	private static BufferedImage offset(BufferedImage source,float dx,float dy){
		BufferedImage out=empty(source.getWidth(),source.getHeight());Graphics2D g=out.createGraphics();
		g.drawImage(source,Math.round(dx),Math.round(dy),null);g.dispose();return out;
	}
	private static BufferedImage blur(BufferedImage source,String deviation){return blur(source,deviation,false);}
	private static BufferedImage blur(BufferedImage source,String deviation,boolean duplicate){
		int w=source.getWidth(),h=source.getHeight();
		int[] in=argb(source),out=blurPixels(in,w,h,deviation,duplicate);
		return out==in?source:image(out,w,h);
	}
	/** feGaussianBlur on w × h ARGB pixels (in is not changed): a new array, or in when the deviation is 0 */
	static int[] blurPixels(int[] in,int w,int h,String deviation,boolean duplicate){
		String[] pair=deviation.trim().split("[ ,]+",2);
		float sx=Math.max(0,Math.min(128,number(pair.length>0?pair[0]:"0",0)));
		float sy=Math.max(0,Math.min(128,pair.length>1?number(pair[1],sx):sx));
		int[] current=in;
		if(w<=0||h<=0)return in;
		if(sx>0)current=convolve(current,w,h,sx,true,duplicate);
		if(sy>0)current=convolve(current,w,h,sy,false,duplicate);
		return current;
	}
	/**
	 * One pass of the Gaussian blur along rows or columns. Each pixel sums its taps in the same order (left to right, top to
	 * bottom) with the same arithmetic as always, so the result is the same to the bit whatever the parts: the rows are cut into
	 * parts worked on all the desktop's cores at once (Platform.rows), and each part goes tap by tap over whole rows (the column
	 * pass reads rows, not columns). Transparent samples add nothing and are skipped, as are rows without ink.
	 */
	private static int[] convolve(int[] in,int w,int h,float sigma,boolean horizontal,boolean duplicate){
		int radius=Math.min(384,Math.max(1,(int)Math.ceil(sigma*3)));
		float[] weights=new float[radius*2+1];
		double sum=0;for(int i=-radius;i<=radius;i++){weights[i+radius]=(float)Math.exp(-i*i/(2*sigma*sigma));sum+=weights[i+radius];}
		for(int i=0;i<weights.length;i++)weights[i]/=sum;
		int[] out=new int[in.length];
		boolean[] inked=new boolean[h];
		Platform.get().rows(h,Math.max(1,65536/w),(y0,y1)->{
			for(int y=y0;y<y1;y++){int row=y*w;for(int x=0;x<w;x++)if((in[row+x]>>>24)!=0){inked[y]=true;break;}}
		});
		Platform.get().rows(h,Math.max(1,8192/(w*Math.max(1,radius/4))),(y0,y1)->{
			double[] alpha=new double[w],red=new double[w],green=new double[w],blue=new double[w];
			for(int y=y0;y<y1;y++){
				if(horizontal&&!inked[y])continue;
				java.util.Arrays.fill(alpha,0);java.util.Arrays.fill(red,0);java.util.Arrays.fill(green,0);java.util.Arrays.fill(blue,0);
				boolean any=false;
				for(int k=-radius;k<=radius;k++){
					float weight=weights[k+radius];
					if(horizontal){
						// along the row: x+k, the edges repeated (duplicate) or left out
						int row=y*w,lo=Math.max(0,-k),hi=Math.min(w,w-k);
						if(lo<hi)taps(in,row+lo+k,alpha,red,green,blue,lo,hi-lo,weight);
						if(duplicate){
							if(lo>0)tap(in[row],alpha,red,green,blue,0,Math.min(lo,w),weight);
							if(hi<w)tap(in[row+w-1],alpha,red,green,blue,Math.max(hi,0),w-Math.max(hi,0),weight);
						}
						any=true;
					}else{
						int at=y+k;
						if(duplicate)at=Math.max(0,Math.min(h-1,at));
						else if(at<0||at>=h)continue;
						if(!inked[at])continue;
						taps(in,at*w,alpha,red,green,blue,0,w,weight);
						any=true;
					}
				}
				if(!any)continue;
				int row=y*w;
				for(int x=0;x<w;x++){
					double al=alpha[x];
					if(al>0)out[row+x]=(clamp((int)Math.round(al))<<24)|(clamp((int)Math.round(red[x]/al))<<16)|(clamp((int)Math.round(green[x]/al))<<8)|clamp((int)Math.round(blue[x]/al));
				}
			}
		});
		return out;
	}

	/**
	 * One tap of the blur for n pixels: the samples from in[from …] times weight into the sums from to on. A transparent sample
	 * adds +0.0, which changes no sum (they start at +0.0), so there is no test for it and the loop has no branch.
	 */
	private static void taps(int[] in,int from,double[] alpha,double[] red,double[] green,double[] blue,int to,int n,float weight){
		for(int i=0;i<n;i++){
			int c=in[from+i];
			double a=(c>>>24)*weight;
			alpha[to+i]+=a;red[to+i]+=((c>>>16)&255)*a;green[to+i]+=((c>>>8)&255)*a;blue[to+i]+=(c&255)*a;
		}
	}
	/** One tap of the same sample c for n pixels (a repeated edge) */
	private static void tap(int c,double[] alpha,double[] red,double[] green,double[] blue,int to,int n,float weight){
		double a=(c>>>24)*weight,r=((c>>>16)&255)*a,g=((c>>>8)&255)*a,b=(c&255)*a;
		for(int i=0;i<n;i++){alpha[to+i]+=a;red[to+i]+=r;green[to+i]+=g;blue[to+i]+=b;}
	}

	private static BufferedImage flood(int w,int h,Primitive p){
		Color color=paint(p.get("flood-color","black"));if(color==null)color=Color.BLACK;
		float opacity=Math.max(0,Math.min(1,number(p.get("flood-opacity","1"),1)));
		BufferedImage out=empty(w,h);Graphics2D g=out.createGraphics();g.setColor(new Color(color.getRed(),color.getGreen(),color.getBlue(),Math.round(color.getAlpha()*opacity)));g.fillRect(0,0,w,h);g.dispose();return out;
	}
	private static BufferedImage shadow(BufferedImage source,Primitive p){
		BufferedImage mask=blur(alpha(source),p.get("stdDeviation","2"));
		mask=offset(mask,number(p.get("dx","2"),2),number(p.get("dy","2"),2));
		Primitive flood=new Primitive("feFlood");flood.attributes.put("flood-color",p.get("flood-color","black"));flood.attributes.put("flood-opacity",p.get("flood-opacity","1"));
		return over(source,composite(flood(source.getWidth(),source.getHeight(),flood),mask,"in"));
	}
	private static BufferedImage merge(Map<String,BufferedImage> named,Primitive p,BufferedImage previous,BufferedImage source){
		BufferedImage result=empty(source.getWidth(),source.getHeight());
		for(String ref:p.mergeInputs)result=over(input(named,ref,previous,source),result);
		return result;
	}
	private static BufferedImage matrix(BufferedImage source,Primitive p){
		float[] m=colorMatrix(p);
		if(m==null)return source;
		int w=source.getWidth(),h=source.getHeight();
		return image(matrixPixels(argb(source),w,h,m),w,h);
	}
	/** feColorMatrix's 20 numbers (null: values not 20 numbers, the step does nothing) */
	private static float[] colorMatrix(Primitive p){
		float[] m=new float[20];String type=p.get("type","matrix");float value=number(p.get("values","1"),1);
		if(type.equals("saturate")){m=new float[]{.213f+.787f*value,.715f-.715f*value,.072f-.072f*value,0,0,.213f-.213f*value,.715f+.285f*value,.072f-.072f*value,0,0,.213f-.213f*value,.715f-.715f*value,.072f+.928f*value,0,0,0,0,0,1,0};}
		else if(type.equals("luminanceToAlpha")){m[15]=.2126f;m[16]=.7152f;m[17]=.0722f;}
		else{
			if(type.equals("hueRotate")){double a=Math.toRadians(value),c=Math.cos(a),s=Math.sin(a);m=new float[]{(float)(.213+.787*c-.213*s),(float)(.715-.715*c-.715*s),(float)(.072-.072*c+.928*s),0,0,(float)(.213-.213*c+.143*s),(float)(.715+.285*c+.140*s),(float)(.072-.072*c-.283*s),0,0,(float)(.213-.213*c-.787*s),(float)(.715-.715*c+.715*s),(float)(.072+.928*c+.072*s),0,0,0,0,0,1,0};}
			else{double[] values=numbers(p.get("values",""));if(values.length!=20)return null;for(int i=0;i<20;i++)m[i]=(float)values[i];}
		}
		return m;
	}
	/** feColorMatrix's matrix (20 numbers; null: none) on ARGB pixels, in parts on the cores: a new array */
	private static int[] matrixPixels(int[] in,int w,int h,float[] m){
		if(m==null)return in;
		int[] res=new int[in.length];
		Platform.get().rows(h,Math.max(1,65536/Math.max(1,w)),(y0,y1)->{
			float[] c=new float[4];int[] v=new int[4];
			for(int i=y0*w;i<y1*w;i++){
				int argb=in[i];c[0]=((argb>>>16)&255)/255f;c[1]=((argb>>>8)&255)/255f;c[2]=(argb&255)/255f;c[3]=((argb>>>24)&255)/255f;
				for(int row=0;row<4;row++)v[row]=clamp(Math.round(255*(m[row*5]*c[0]+m[row*5+1]*c[1]+m[row*5+2]*c[2]+m[row*5+3]*c[3]+m[row*5+4])));
				res[i]=(v[3]<<24)|(v[0]<<16)|(v[1]<<8)|v[2];
			}
		});
		return res;
	}
	private static BufferedImage componentTransfer(BufferedImage source,Primitive p){
		int w=source.getWidth(),h=source.getHeight();
		return image(transferPixels(argb(source),w,h,p),w,h);
	}
	/** feComponentTransfer on ARGB pixels (each channel through a table of 256), in parts on the cores: a new array */
	private static int[] transferPixels(int[] in,int w,int h,Primitive p){
		String[] channels={"feFuncR","feFuncG","feFuncB","feFuncA"};int[][] lookup=new int[4][256];
		for(int channel=0;channel<4;channel++)for(int value=0;value<256;value++)lookup[channel][value]=clamp(Math.round(255*transfer(value/255f,p,channels[channel])));
		int[] res=new int[in.length];
		int[] la=lookup[3],lr=lookup[0],lg=lookup[1],lb=lookup[2];
		Platform.get().rows(h,Math.max(1,65536/Math.max(1,w)),(y0,y1)->{
			for(int i=y0*w;i<y1*w;i++){int argb=in[i];res[i]=(la[(argb>>>24)&255]<<24)|(lr[(argb>>>16)&255]<<16)|(lg[(argb>>>8)&255]<<8)|lb[argb&255];}
		});
		return res;
	}
	private static BufferedImage morphology(BufferedImage source,Primitive p){
		double[] radii=numbers(p.get("radius","0"));if(radii.length==0)return source;
		int rx=Math.min(32,Math.max(0,(int)Math.round(radii[0]))),ry=Math.min(32,Math.max(0,(int)Math.round(radii.length>1?radii[1]:radii[0])));
		if(rx==0&&ry==0)return source;
		boolean dilate=p.get("operator","erode").equals("dilate");
		int w=source.getWidth(),h=source.getHeight();
		int[] pixels=argb(source);
		if(rx>0)pixels=morphPass(pixels,w,h,rx,true,dilate);
		if(ry>0)pixels=morphPass(pixels,w,h,ry,false,dilate);
		return image(pixels,w,h);
	}
	/** Each channel's largest (dilate) or smallest (erode) value over radius pixels either side along rows or columns; a
	 *  sample outside the image counts as transparent black (0). */
	private static int[] morphPass(int[] in,int w,int h,int radius,boolean horizontal,boolean dilate){
		int[] out=new int[in.length];
		int lines=horizontal?h:w, length=horizontal?w:h, step=horizontal?1:w;
		int[] ink=new int[length+1];
		for(int line=0;line<lines;line++){
			int base=horizontal?line*w:line;
			for(int i=0;i<length;i++)ink[i+1]=ink[i]+(in[base+i*step]!=0?1:0);
			if(ink[length]==0)continue;
			for(int i=0;i<length;i++){
				int lo=i-radius,hi=i+radius;
				if(dilate){
					lo=Math.max(0,lo);hi=Math.min(length-1,hi);
					if(ink[hi+1]-ink[lo]==0)continue; // (all 0: stays 0)
					int a=0,r=0,g=0,b=0;
					for(int at=lo;at<=hi;at++){int c=in[base+at*step];
						a=Math.max(a,c>>>24);r=Math.max(r,(c>>>16)&255);g=Math.max(g,(c>>>8)&255);b=Math.max(b,c&255);}
					out[base+i*step]=(a<<24)|(r<<16)|(g<<8)|b;
				}else{
					if(lo<0||hi>=length||ink[hi+1]-ink[lo]!=hi-lo+1)continue; // (a sample outside or a 0 pixel: 0)
					int a=255,r=255,g=255,b=255;
					for(int at=lo;at<=hi;at++){int c=in[base+at*step];
						a=Math.min(a,c>>>24);r=Math.min(r,(c>>>16)&255);g=Math.min(g,(c>>>8)&255);b=Math.min(b,c&255);}
					out[base+i*step]=(a<<24)|(r<<16)|(g<<8)|b;
				}
			}
		}
		return out;
	}
	private static float transfer(float input,Primitive p,String channel){
		String prefix=channel+".",type=p.get(prefix+"type","identity");
		return switch(type){
			case "linear" -> number(p.get(prefix+"slope","1"),1)*input+number(p.get(prefix+"intercept","0"),0);
			case "gamma" -> number(p.get(prefix+"amplitude","1"),1)*(float)Math.pow(input,number(p.get(prefix+"exponent","1"),1))+number(p.get(prefix+"offset","0"),0);
			case "table","discrete" -> {double[] values=numbers(p.get(prefix+"tableValues",""));if(values.length==0)yield input;if(values.length==1)yield (float)values[0];
				if(type.equals("discrete"))yield (float)values[Math.min(values.length-1,(int)(input*values.length))];
				float index=input*(values.length-1);int i=Math.min(values.length-2,(int)index);yield (float)(values[i]+(values[i+1]-values[i])*(index-i));}
			default -> input;
		};
	}
	private static BufferedImage arithmetic(BufferedImage a,BufferedImage b,Primitive p){
		float k1=number(p.get("k1","0"),0),k2=number(p.get("k2","0"),0),k3=number(p.get("k3","0"),0),k4=number(p.get("k4","0"),0);
		int w=a.getWidth(),h=a.getHeight();int[] pa=argb(a),pb=argb(b,w,h),out=new int[pa.length],rgb=new int[3];
		for(int i=0;i<pa.length;i++){
			int ca=pa[i],cb=pb[i];float aa=((ca>>>24)&255)/255f,ab=((cb>>>24)&255)/255f;
			float alpha=Math.max(0,Math.min(1,k1*aa*ab+k2*aa+k3*ab+k4));
			for(int c=0;c<3;c++){int shift=16-c*8;float va=((ca>>>shift)&255)/255f*aa,vb=((cb>>>shift)&255)/255f*ab;
				float premul=Math.max(0,Math.min(alpha,k1*va*vb+k2*va+k3*vb+k4));rgb[c]=alpha>0?clamp(Math.round(255*premul/alpha)):0;}
			out[i]=(clamp(Math.round(alpha*255))<<24)|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2];
		}return image(out,w,h);
	}
	private static BufferedImage composite(BufferedImage a,BufferedImage b,Primitive p){return composite(a,b,p.get("operator","over"));}
	private static BufferedImage composite(BufferedImage a,BufferedImage b,String operator){
		int w=a.getWidth(),h=a.getHeight();int[] pa=argb(a),pb=argb(b,w,h),out=new int[pa.length];
		int op=switch(operator){case "in"->1;case "out"->2;case "atop"->3;case "xor"->4;default->0;};
		for(int i=0;i<pa.length;i++){
			int ca=pa[i],cb=pb[i];
			if(((ca|cb)&0xff000000)==0)continue; // (both transparent: 0)
			if(op==0&&(ca>>>24)==255){out[i]=ca;continue;} // (opaque over anything: itself)
			float aa=((ca>>>24)&255)/255f,ab=((cb>>>24)&255)/255f;
			float fa=1,fb=1-aa;
			switch(op){case 1:fa=ab;fb=0;break;case 2:fa=1-ab;fb=0;break;case 3:fa=ab;fb=1-aa;break;case 4:fa=1-ab;fb=1-aa;break;}
			float alpha=aa*fa+ab*fb;
			int r=0,g=0,bl=0;
			if(alpha>0){
				r=clamp(Math.round((((ca>>>16)&255)*aa*fa+((cb>>>16)&255)*ab*fb)/alpha));
				g=clamp(Math.round((((ca>>>8)&255)*aa*fa+((cb>>>8)&255)*ab*fb)/alpha));
				bl=clamp(Math.round(((ca&255)*aa*fa+(cb&255)*ab*fb)/alpha));
			}
			out[i]=(clamp(Math.round(alpha*255))<<24)|(r<<16)|(g<<8)|bl;
		}return image(out,w,h);
	}
	private static BufferedImage over(BufferedImage top,BufferedImage bottom){
		// Use the same premultiplied arithmetic on both hosts (Java2D SrcOver rounds translucent shadows differently).
		return composite(top,bottom,"over");
	}

	private static BufferedImage blend(BufferedImage a,BufferedImage b,String mode){
		if(mode.equals("normal"))return over(a,b);
		int m=switch(mode){case "multiply"->1;case "screen"->2;case "darken"->3;case "lighten"->4;default->0;};
		int w=a.getWidth(),h=a.getHeight();int[] pa=argb(a),pb=argb(b,w,h),out=new int[pa.length],rgb=new int[3];
		for(int i=0;i<pa.length;i++){
			int ca=pa[i],cb=pb[i];
			if(((ca|cb)&0xff000000)==0)continue; // (both transparent: 0)
			float aa=((ca>>>24)&255)/255f,ab=((cb>>>24)&255)/255f,alpha=aa+ab-aa*ab;
			for(int c=0;c<3;c++){int shift=16-c*8;float va=((ca>>>shift)&255)/255f,vb=((cb>>>shift)&255)/255f;
				float blend=switch(m){case 1 -> va*vb;case 2 -> va+vb-va*vb;case 3 -> Math.min(va,vb);case 4 -> Math.max(va,vb);default -> va;};
				float premul=aa*(1-ab)*va+ab*(1-aa)*vb+aa*ab*blend;rgb[c]=alpha>0?clamp(Math.round(255*premul/alpha)):0;
			}out[i]=(clamp(Math.round(alpha*255))<<24)|(rgb[0]<<16)|(rgb[1]<<8)|rgb[2];
		}return image(out,w,h);
	}

	private static int clamp(int value){return Math.max(0,Math.min(255,value));}
	private static float number(String text,float fallback){try{float value=Float.parseFloat(text.trim());return Float.isFinite(value)?value:fallback;}catch(Exception e){return fallback;}}
	private static double[] numbers(String text){String[] parts=text.trim().split("[ ,]+",-1);ArrayList<Double> values=new ArrayList<>();for(String part:parts)try{double value=Double.parseDouble(part);if(Double.isFinite(value))values.add(value);}catch(Exception ignored){}double[] out=new double[values.size()];for(int i=0;i<out.length;i++)out[i]=values.get(i);return out;}

	/** The filter as SVG markup (the filter property of a shape): a filter element whose steps are its primitives. */
	String toSvg(){ return toSvg(""); }
	/** The same with attributes of the filter element itself (each " name=\"value\"") */
	String toSvg(String attributes){
		StringBuilder b=new StringBuilder("<filter xmlns=\"http://www.w3.org/2000/svg\"").append(attributes).append('>');
		for(Primitive p:primitives){
			b.append('\n').append('<').append(p.type);
			LinkedHashMap<String,LinkedHashMap<String,String>> functions=new LinkedHashMap<>();
			for(var attr:p.attributes.entrySet()){
				int dot=attr.getKey().indexOf('.');
				if(dot>0)functions.computeIfAbsent(attr.getKey().substring(0,dot),k->new LinkedHashMap<>()).put(attr.getKey().substring(dot+1),attr.getValue());
				else b.append(' ').append(attr.getKey()).append("=\"").append(escape(attr.getValue())).append('"');
			}
			if(functions.isEmpty()&&p.mergeInputs.isEmpty()){b.append("/>");continue;}
			b.append('>');
			for(String input:p.mergeInputs)b.append("<feMergeNode in=\"").append(escape(input)).append("\"/>");
			for(var function:functions.entrySet()){b.append('<').append(function.getKey());for(var attr:function.getValue().entrySet())b.append(' ').append(attr.getKey()).append("=\"").append(escape(attr.getValue())).append('"');b.append("/>");}
			b.append("</").append(p.type).append('>');
		}
		return b.append("\n</filter>").toString();
	}
	private static String escape(String s){return s.replace("&","&amp;").replace("<","&lt;").replace("\"","&quot;");}
	/** A filter from SVG markup: a filter element, or an svg document holding one (its first). */
	static SvgFilter fromSvgText(String markup) throws xTalkException {
		try {
			XmlIn r = new HzPullParser(markup);
			SvgFilter filter = null;
			Primitive current = null;
			int depth = 0, filterDepth = -1;
			while (r.hasNext()) {
				int event = r.next();
				if (event == XmlIn.DTD) throw new xTalkException("Cannot read the filter SVG");
				if (event == XmlIn.START_ELEMENT) {
					depth++;
					String name = r.getLocalName();
					if (name.equals("filter") && filter == null) { filter = new SvgFilter(); filterDepth = depth; }
					else if (filter != null && depth == filterDepth + 1 && supported(name)) {
						current = new Primitive(name);
						for (int i=0;i<r.getAttributeCount();i++) current.attributes.put(r.getAttributeLocalName(i),r.getAttributeValue(i));
						for (String declaration : current.get("style", "").split(";")) {
							int colon=declaration.indexOf(':');
							if(colon>0) current.attributes.put(declaration.substring(0,colon).trim(),declaration.substring(colon+1).trim());
						}
						filter.primitives.add(current);
					} else if (current != null && depth == filterDepth + 2) {
						if(name.equals("feMergeNode")) current.mergeInputs.add(r.getAttributeValue(null,"in"));
						else if(name.matches("feFunc[RGBA]")) for(int i=0;i<r.getAttributeCount();i++) current.attributes.put(name+"."+r.getAttributeLocalName(i),r.getAttributeValue(i));
					}
				} else if(event == XmlIn.END_ELEMENT) {
					if(depth == filterDepth + 1) current=null;
					if(depth == filterDepth) filterDepth=-100;
					depth--;
				}
			}
			if(filter == null) throw new xTalkException("filter requires an SVG filter element");
			return filter;
		} catch(XmlException e) { throw new xTalkException("Cannot read the filter SVG"); }
	}

	private static String localName(Element e){return e.getLocalName()!=null?e.getLocalName():e.getTagName();}
	void writeXML(XmlOut writer) throws XmlException {
		writer.writeStartElement("svgFilter");
		for(Primitive p:primitives){writer.writeStartElement("primitive");writer.writeAttribute("name",p.type);
			for(var attr:p.attributes.entrySet())writer.writeAttribute(attr.getKey(),attr.getValue());
			for(String input:p.mergeInputs){writer.writeEmptyElement("mergeNode");writer.writeAttribute("in",input);}
			writer.writeEndElement();
		}writer.writeEndElement();
	}
	static SvgFilter readXML(XmlIn reader) throws XmlException {
		SvgFilter filter=new SvgFilter();Primitive current=null;
		while(reader.hasNext()){int event=reader.next();
			if(event==XmlIn.START_ELEMENT){String name=reader.getLocalName();
				if(name.equals("primitive")){String type=reader.getAttributeValue(null,"name");if(!supported(type))continue;current=new Primitive(type);
					for(int i=0;i<reader.getAttributeCount();i++){String key=reader.getAttributeLocalName(i);if(!key.equals("name"))current.attributes.put(key,reader.getAttributeValue(i));}}
				else if(name.equals("mergeNode")&&current!=null)current.mergeInputs.add(reader.getAttributeValue(null,"in"));
			}else if(event==XmlIn.END_ELEMENT){String name=reader.getLocalName();if(name.equals("primitive")&&current!=null){filter.primitives.add(current);current=null;}else if(name.equals("svgFilter"))break;}
		}return filter;
	}
	@Override public boolean equals(Object other){return other instanceof SvgFilter f&&primitives.equals(f.primitives);}
	@Override public int hashCode(){return primitives.hashCode();}

	/** An SVG paint (a colour name, rgb(…), #RRGGBB, an HTML colour name) as a colour; none and url(…) give null */
	static Color paint(String value){if(value==null||value.equals("none")||value.startsWith("url("))return null;switch(value.toLowerCase()){
		case "black":return Color.BLACK;case "white":return Color.WHITE;case "red":return Color.RED;case "green":return Color.GREEN;case "blue":return Color.BLUE;case "yellow":return Color.YELLOW;case "gray":case "grey":return Color.GRAY;case "transparent":return new Color(0,0,0,0);
	}if(value.startsWith("rgb")){double[] n=paintNumbers(value);if(n.length>=3)return new Color(paintByte(n[0]),paintByte(n[1]),paintByte(n[2]));}return OShape.color(value);}
	private static int paintByte(double value){return Math.max(0,Math.min(255,(int)Math.round(value)));}
	private static double[] paintNumbers(String value){
		java.util.regex.Matcher m=java.util.regex.Pattern.compile("[-+]?(?:\\d*\\.\\d+|\\d+\\.?\\d*)(?:[eE][-+]?\\d+)?").matcher(value);
		ArrayList<Double> list=new ArrayList<>();while(m.find())try{list.add(Double.parseDouble(m.group()));}catch(NumberFormatException ignored){}
		double[] result=new double[list.size()];for(int i=0;i<result.length;i++)result[i]=list.get(i);return result;
	}
}
