import java.awt.Composite;
import java.awt.CompositeContext;
import java.awt.RenderingHints;
import java.awt.image.ColorModel;
import java.awt.image.DirectColorModel;
import java.awt.image.Raster;
import java.awt.image.WritableRaster;

/**
 * A button's blendingMode (add, multiply, screen …) as Java2D draws it: each pixel by {@link BlendModes#mix}, the same as an
 * exported movie and as the browser's canvas does it. alpha is the button's blendingLevel (and its opacity).
 */
final class BlendComposite implements Composite {
	final int mode;
	final float alpha;
	BlendComposite(int mode,float alpha){ this.mode=mode; this.alpha=Math.max(0,Math.min(1,alpha)); }

	@Override public CompositeContext createContext(ColorModel srcModel,ColorModel dstModel,RenderingHints hints){
		int a=Math.round(alpha*255);
		return new CompositeContext(){
			@Override public void dispose(){}
			@Override public void compose(Raster src,Raster dstIn,WritableRaster dstOut){
				int w=Math.min(src.getWidth(),dstIn.getWidth()),h=Math.min(src.getHeight(),dstIn.getHeight());
				int[] s=new int[w],d=new int[w];
				for(int y=0;y<h;y++){
					row(src,srcModel,y,s);
					row(dstIn,dstModel,y,d);
					for(int x=0;x<w;x++)d[x]=BlendModes.mix(mode,s[x],d[x],a);
					put(dstOut,dstModel,y,d);
				}
			}
		};
	}
	/**
	 * A premultiplied channel c of alpha a without its alpha, min(255, c·255/a), at [a<<8|c]; and a channel v given alpha a,
	 * (v·a+127)/255, at [a<<8|v]: the very values the divisions give, read from tables (three divisions a pixel each way,
	 * most of a blended sprite's drawing on a back buffer, which is premultiplied)
	 */
	private static final byte[] UNPREMULTIPLIED=new byte[65536],PREMULTIPLIED=new byte[65536];
	static{
		for(int a=0;a<256;a++)for(int c=0;c<256;c++){
			UNPREMULTIPLIED[a<<8|c]=(byte)(a==0?0:Math.min(255,c*255/a));
			PREMULTIPLIED[a<<8|c]=(byte)((c*a+127)/255);
		}
	}
	/** One row as ARGB, not premultiplied */
	private static void row(Raster r,ColorModel m,int y,int[] out){
		int w=out.length;
		if(plain(m)){
			r.getDataElements(r.getMinX(),r.getMinY()+y,w,1,out);
			boolean alpha=m.hasAlpha(),pre=m.isAlphaPremultiplied();
			for(int x=0;x<w;x++){
				int c=out[x];
				if(!alpha)c|=0xff000000;
				else if(pre){ int a=c>>>24,k=a<<8; c=a==0?0:a<<24|(UNPREMULTIPLIED[k|(c>>>16)&255]&255)<<16|(UNPREMULTIPLIED[k|(c>>>8)&255]&255)<<8|(UNPREMULTIPLIED[k|c&255]&255); }
				out[x]=c;
			}
			return;
		}
		Object pixel=null;
		for(int x=0;x<w;x++){ pixel=r.getDataElements(r.getMinX()+x,r.getMinY()+y,pixel); out[x]=m.getRGB(pixel); }
	}
	private static void put(WritableRaster r,ColorModel m,int y,int[] argb){
		int w=argb.length;
		if(plain(m)){
			int[] row=new int[w];
			boolean alpha=m.hasAlpha(),pre=m.isAlphaPremultiplied();
			for(int x=0;x<w;x++){
				int c=argb[x];
				if(pre){ int a=c>>>24,k=a<<8; c=a<<24|(PREMULTIPLIED[k|(c>>>16)&255]&255)<<16|(PREMULTIPLIED[k|(c>>>8)&255]&255)<<8|(PREMULTIPLIED[k|c&255]&255); }
				row[x]=alpha?c:c&0xffffff;
			}
			r.setDataElements(r.getMinX(),r.getMinY()+y,w,1,row);
			return;
		}
		Object pixel=null;
		for(int x=0;x<w;x++){ pixel=m.getDataElements(argb[x],pixel); r.setDataElements(r.getMinX()+x,r.getMinY()+y,pixel); }
	}
	/** An int pixel with alpha (if any) in the top byte and red, green, blue below it */
	private static boolean plain(ColorModel m){
		return m instanceof DirectColorModel d && d.getTransferType()==java.awt.image.DataBuffer.TYPE_INT
			&& d.getRedMask()==0xff0000 && d.getGreenMask()==0xff00 && d.getBlueMask()==0xff && (!d.hasAlpha()||d.getAlphaMask()==0xff000000);
	}
}
