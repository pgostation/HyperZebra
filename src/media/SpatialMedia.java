import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.concurrent.TimeUnit;

/**
 * Spatial photos and spatial videos as the iPhone and Apple Vision Pro make them (VR-SPEC-ja.md §9), read for a stereo board
 * in the card's 3D space: both eyes' pictures, and what the cameras were (the horizontal field of view, the distance between
 * them, the disparity adjustment that puts the window's plane at the right depth).
 * <p>
 * A spatial photo is a HEIF (HEIC) file with a stereo pair group ('grpl'/'ster': the left eye's item, then the right's); each
 * eye is one HEVC picture or a grid of HEVC tiles. The file's boxes are read here; FFmpeg only decodes the tiles (FFmpeg 8 does
 * not put a HEIF grid together itself). Apple keeps the cameras in item properties of its own ('uuid'), found by writing
 * spatial photos that differ in one value with ImageIO (tools/spatial-media/MakeSpatial.swift) and comparing them:
 * the disparity adjustment ({@link #UUID_DISPARITY}, 1/10000 of the width, on the group), the camera's place
 * ({@link #UUID_POSITION}, x in micrometres) and its focal length ({@link #UUID_INTRINSICS}: a shift s, then the focal
 * length and the principal point as fractions of the width with s fraction bits).
 * <p>
 * A spatial video is a QuickTime movie with an MV-HEVC track (two views: ffprobe's view_pos_available says which is which eye)
 * and the 'vexu' box (eyes, baseline, disparity adjustment) and 'hfov' after it; FFmpeg 8 decodes both views.
 */
final class SpatialMedia {
	private SpatialMedia(){}

	/** Apple's item properties ('uuid' boxes) of a spatial photo */
	static final String UUID_DISPARITY="de22508536cb436587432f8705e7c78a",UUID_POSITION="4363e9145b7d4aab97aebea69803b434",
		UUID_INTRINSICS="22cc04c7d6d94e079d904eb6ecbaf3a3";
	/** The longest side an eye's picture is kept at (a bigger one is made smaller): a little more than Vision Pro's eye shows of
	 *  a board 60° wide (about 2200 pixels), and the Apple app is sent each texture whole */
	static final int MAX_EYE=2560;
	/** The field of view used when the file does not say (degrees) */
	static final double DEFAULT_FOV=60;
	static final long MAX_FILE=512L*1024*1024;

	/** Both eyes of a spatial photo or of a video's frame, as the board shows them (the disparity adjustment already applied) */
	static final class Pair {
		BufferedImage left,right;
		/** the cameras' horizontal field of view in degrees (NaN: not known), their distance apart in micrometres (-1: not
		 *  known), the disparity adjustment in 1/10000 of the width (0: none or not known) */
		double fov=Double.NaN; int baselineUm=-1,disparity;
		/** the field of view of the picture as shown (after the disparity adjustment cut a strip off) */
		double shownFov(){
			double f=Double.isNaN(fov)?DEFAULT_FOV:fov;
			double keep=1-Math.abs(disparity)/10000.0;
			return Math.toDegrees(2*Math.atan(keep*Math.tan(Math.toRadians(f)/2)));
		}
	}

	// ================================================================== the photo

	/** Whether the file starts as a HEIF does ('ftyp' with a HEIF brand) */
	static boolean looksLikeHeif(File f){
		try(InputStream in=Files.newInputStream(f.toPath())){
			byte[] h=in.readNBytes(32);
			if(h.length<12||!new String(h,4,4,StandardCharsets.ISO_8859_1).equals("ftyp"))return false;
			String all=new String(h,8,h.length-8,StandardCharsets.ISO_8859_1);
			for(String b:new String[]{"heic","heix","heim","heis","mif1","msf1","hevc"})if(all.contains(b))return true;
			return false;
		}catch(IOException e){ return false; }
	}

	/** A spatial photo's two eyes; IOException when the file is not one (one picture only, a codec other than HEVC …) */
	static Pair readPhoto(File f) throws IOException {
		if(f.length()>MAX_FILE)throw new IOException(International.t("The file is too large"));
		Heif h=new Heif(Files.readAllBytes(f.toPath()));
		if(h.stereo==null)throw new IOException(International.t("Not a spatial photo: it has no left and right pictures"));
		BufferedImage l=h.picture(h.stereo[0]),r=h.picture(h.stereo[1]);
		if(l.getWidth()!=r.getWidth()||l.getHeight()!=r.getHeight())throw new IOException(International.t("The left and right pictures differ in size"));
		Pair p=new Pair();
		p.disparity=h.disparity();
		p.fov=h.fov(h.stereo[0],l.getWidth());
		long xl=h.cameraX(h.stereo[0]),xr=h.cameraX(h.stereo[1]);
		if(xl!=Long.MIN_VALUE&&xr!=Long.MIN_VALUE&&xr!=xl)p.baselineUm=(int)Math.abs(xr-xl);
		adjust(p,l,r);
		return p;
	}

	/** The pair with the disparity adjustment made (each eye shifted half of it: a strip cut off the far side of each) and no
	 *  side over MAX_EYE */
	static void adjust(Pair p,BufferedImage l,BufferedImage r){
		int w=l.getWidth(),h=l.getHeight();
		int cut=(int)Math.round(Math.abs(p.disparity)/10000.0*w);
		if(cut>0&&cut<w/2){
			// positive: the left picture moves left and the right one right (the far scene behind the window's plane)
			boolean push=p.disparity>0;
			l=l.getSubimage(push?cut:0,0,w-cut,h);
			r=r.getSubimage(push?0:cut,0,w-cut,h);
		}
		p.left=fit(l); p.right=fit(r);
	}

	private static BufferedImage fit(BufferedImage img){
		int w=img.getWidth(),h=img.getHeight();
		double s=Math.min(1,(double)MAX_EYE/Math.max(w,h));
		int nw=Math.max(1,(int)Math.round(w*s)),nh=Math.max(1,(int)Math.round(h*s));
		BufferedImage out=new BufferedImage(nw,nh,BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g=out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING,RenderingHints.VALUE_RENDER_QUALITY);
		g.drawImage(img,0,0,nw,nh,null);
		g.dispose();
		return out;
	}

	/** The boxes of a HEIF file that say where its pictures are and how they are put together */
	static final class Heif {
		final byte[] d;
		final Map<Integer,String> types=new HashMap<>();
		/** per item its extents: construction method, then offset/length pairs */
		final Map<Integer,long[]> locations=new HashMap<>();
		/** per item (or entity group) its properties' boxes, in the order ipma lists them */
		final Map<Integer,List<int[]>> props=new HashMap<>();
		final List<int[]> boxes=new ArrayList<>(); // ipco's boxes: start, end of body, type start
		final Map<Integer,int[]> grids=new HashMap<>(); // dimg: item -> its tiles
		int idat=-1,idatEnd=-1,primary;
		/** the stereo pair's left and right item, null when there is none; its group's id */
		int[] stereo; int stereoGroup;

		Heif(byte[] data) throws IOException {
			d=data;
			int meta=-1,metaEnd=0;
			for(int at=0;at+8<=d.length;){
				long size=boxSize(at); if(size<8||at+size>d.length)break;
				if(type(at).equals("meta")){ meta=at; metaEnd=(int)(at+size); }
				at+=size;
			}
			if(meta<0)throw new IOException(International.t("Not a HEIF picture (no meta box)"));
			for(int at=meta+12;at+8<=metaEnd;){
				long size=boxSize(at); if(size<8||at+size>metaEnd)throw new IOException("A damaged HEIF meta box");
				int body=at+8,end=(int)(at+size);
				switch(type(at)){
					case "pitm": primary=d[body]==0?u16(body+4):(int)u32(body+4); break;
					case "iinf": iinf(body,end); break;
					case "iloc": iloc(body,end); break;
					case "iref": iref(body,end); break;
					case "iprp": iprp(body,end); break;
					case "idat": idat=body; idatEnd=end; break;
					case "grpl": grpl(body,end); break;
				}
				at=end;
			}
		}

		private void iinf(int body,int end){
			int v=d[body]&255;
			int at=body+4+(v==0?2:4);
			while(at+8<=end){
				long size=boxSize(at); if(size<8||at+size>end)break;
				if(type(at).equals("infe")){
					int b=at+8,iv=d[b]&255;
					if(iv>=2){
						int id=iv==2?u16(b+4):(int)u32(b+4);
						int t=b+4+(iv==2?2:4)+2;
						types.put(id,new String(d,t,4,StandardCharsets.ISO_8859_1));
					}
				}
				at+=size;
			}
		}
		private void iloc(int body,int end) throws IOException {
			int v=d[body]&255;
			int sizes=d[body+4]&255,sizes2=d[body+5]&255;
			int offSize=sizes>>4,lenSize=sizes&15,baseSize=sizes2>>4,indexSize=v==1||v==2?sizes2&15:0;
			int at=body+6;
			long count; if(v<2){ count=u16(at); at+=2; }else{ count=u32(at); at+=4; }
			for(long i=0;i<count&&at<end;i++){
				int id; if(v<2){ id=u16(at); at+=2; }else{ id=(int)u32(at); at+=4; }
				int method=0;
				if(v==1||v==2){ method=u16(at)&15; at+=2; }
				at+=2; // data_reference_index
				long base=uN(at,baseSize); at+=baseSize;
				int extents=u16(at); at+=2;
				long[] loc=new long[1+extents*2];
				loc[0]=method;
				for(int e=0;e<extents;e++){
					at+=indexSize;
					loc[1+e*2]=base+uN(at,offSize); at+=offSize;
					loc[2+e*2]=uN(at,lenSize); at+=lenSize;
				}
				locations.put(id,loc);
			}
			if(at>end)throw new IOException("A damaged HEIF iloc box");
		}
		private void iref(int body,int end){
			int v=d[body]&255;
			for(int at=body+4;at+8<=end;){
				long size=boxSize(at); if(size<8||at+size>end)break;
				int b=at+8;
				int from=v==0?u16(b):(int)u32(b); b+=v==0?2:4;
				int n=u16(b); b+=2;
				int[] to=new int[n];
				for(int i=0;i<n;i++){ to[i]=v==0?u16(b):(int)u32(b); b+=v==0?2:4; }
				if(type(at).equals("dimg"))grids.put(from,to);
				at+=size;
			}
		}
		private void iprp(int body,int end){
			for(int at=body;at+8<=end;){
				long size=boxSize(at); if(size<8||at+size>end)break;
				int b=at+8,e=(int)(at+size);
				if(type(at).equals("ipco")){
					for(int p=b;p+8<=e;){
						long ps=boxSize(p); if(ps<8||p+ps>e)break;
						boxes.add(new int[]{p+8,(int)(p+ps),p+4});
						p+=ps;
					}
				}else if(type(at).equals("ipma")){
					int v=d[b]&255,flags=d[b+3]&255;
					long n=u32(b+4);
					int p=b+8;
					for(long i=0;i<n&&p<e;i++){
						int id; if(v<1){ id=u16(p); p+=2; }else{ id=(int)u32(p); p+=4; }
						int k=d[p++]&255;
						List<int[]> list=props.computeIfAbsent(id,x->new ArrayList<>());
						for(int j=0;j<k;j++){
							int index; if((flags&1)!=0){ index=u16(p)&0x7fff; p+=2; }else{ index=d[p++]&0x7f; }
							if(index>0&&index<=boxes.size())list.add(boxes.get(index-1));
						}
					}
				}
				at+=size;
			}
		}
		private void grpl(int body,int end){
			for(int at=body;at+8<=end;){
				long size=boxSize(at); if(size<8||at+size>end)break;
				if(type(at).equals("ster")&&size>=28&&stereo==null){
					int b=at+8;
					stereoGroup=(int)u32(b+4);
					long n=u32(b+8);
					if(n>=2)stereo=new int[]{(int)u32(b+12),(int)u32(b+16)};
				}
				at+=size;
			}
		}

		/** an item's or group's property of that type (a uuid: "uuid:" and its 32 hex digits), null when it has none */
		int[] prop(int id,String type){
			for(int[] p:props.getOrDefault(id,List.of())){
				String t=new String(d,p[2],4,StandardCharsets.ISO_8859_1);
				if(t.equals("uuid")&&type.startsWith("uuid:")){ if(p[1]-p[0]>=16&&hex(p[0],16).equals(type.substring(5)))return new int[]{p[0]+16,p[1]}; }
				else if(t.equals(type))return p;
			}
			return null;
		}

		int disparity(){
			int[] p=prop(stereoGroup,"uuid:"+UUID_DISPARITY);
			if(p==null&&stereo!=null)p=prop(stereo[0],"uuid:"+UUID_DISPARITY);
			if(p==null||p[1]-p[0]<4)return 0;
			int v=(int)u32(p[0]);
			return Math.abs(v)<5000?v:0;
		}
		/** the horizontal field of view from the camera's focal length (NaN: not said) */
		double fov(int item,int width){
			int[] p=prop(item,"uuid:"+UUID_INTRINSICS);
			if(p==null||p[1]-p[0]<8)return Double.NaN;
			int shift=d[p[0]+2]&255;
			long fx=u32(p[0]+4);
			if(shift<1||shift>40||fx<=0)return Double.NaN;
			double rel=fx/Math.pow(2,shift);
			double fov=Math.toDegrees(2*Math.atan(0.5/rel));
			return fov>=5&&fov<=175?fov:Double.NaN;
		}
		/** the camera's x in micrometres (MIN_VALUE: not said; 0 when its property says no x) */
		long cameraX(int item){
			int[] p=prop(item,"uuid:"+UUID_POSITION);
			if(p==null||p[1]-p[0]<4)return Long.MIN_VALUE;
			int flags=d[p[0]+3]&255;
			if((flags&1)==0||p[1]-p[0]<8)return 0;
			return (int)u32(p[0]+4);
		}

		byte[] itemData(int id) throws IOException {
			long[] loc=locations.get(id);
			if(loc==null)throw new IOException("A HEIF item has no data: "+id);
			ByteArrayOutputStream out=new ByteArrayOutputStream();
			for(int e=1;e+1<loc.length;e+=2){
				long off=loc[e],len=loc[e+1];
				int from;
				if(loc[0]==1){ if(idat<0)throw new IOException("A HEIF item in idat without idat"); from=(int)(idat+off); if(len==0)len=idatEnd-from; if(from+len>idatEnd)throw new IOException("A HEIF item past idat"); }
				else if(loc[0]==0){ from=(int)off; if(len==0)len=d.length-from; }
				else throw new IOException("A HEIF item made of other items cannot be read");
				if(from<0||from+len>d.length)throw new IOException("A HEIF item past the end of the file");
				out.write(d,from,(int)len);
			}
			return out.toByteArray();
		}

		/** an eye's picture: its HEVC picture or grid of tiles decoded, then turned and mirrored as its properties say */
		BufferedImage picture(int id) throws IOException {
			String t=types.get(id);
			BufferedImage img;
			if("grid".equals(t)){
				byte[] g=itemData(id);
				if(g.length<8)throw new IOException("A damaged HEIF grid");
				boolean wide=(g[1]&1)!=0;
				int rows=(g[2]&255)+1,cols=(g[3]&255)+1;
				int ow=wide?(int)be(g,4,4):(int)be(g,4,2),oh=wide?(int)be(g,8,4):(int)be(g,6,2);
				int[] tiles=grids.get(id);
				if(tiles==null||tiles.length<rows*cols)throw new IOException("A HEIF grid without its tiles");
				if(ow<1||oh<1||(long)ow*oh>64L*1024*1024)throw new IOException("A HEIF grid too large");
				List<int[]> sizes=new ArrayList<>();
				for(int tile:tiles)sizes.add(size(tile));
				int tw=sizes.get(0)[0],th=sizes.get(0)[1];
				List<BufferedImage> pics=decode(tiles,sizes);
				img=new BufferedImage(ow,oh,BufferedImage.TYPE_INT_RGB);
				java.awt.Graphics2D gr=img.createGraphics();
				for(int r=0;r<rows;r++)for(int c=0;c<cols;c++)gr.drawImage(pics.get(r*cols+c),c*tw,r*th,null);
				gr.dispose();
			}else if("hvc1".equals(t)){
				img=decode(new int[]{id},List.of(size(id))).get(0);
			}else throw new IOException("The pictures are not HEVC ("+t+")");
			for(int[] p:props.getOrDefault(id,List.of())){
				String pt=new String(d,p[2],4,StandardCharsets.ISO_8859_1);
				if(pt.equals("irot"))img=rotate(img,d[p[0]]&3);
				else if(pt.equals("imir"))img=mirror(img,(d[p[0]]&1)!=0);
				else if(pt.equals("clap"))img=clap(img,p);
			}
			return img;
		}
		int[] size(int id) throws IOException {
			int[] p=prop(id,"ispe");
			if(p==null||p[1]-p[0]<12)throw new IOException("A HEIF picture without its size");
			int w=(int)u32(p[0]+4),h=(int)u32(p[0]+8);
			if(w<1||h<1||w>16384||h>16384)throw new IOException("A HEIF picture of a size that cannot be read");
			return new int[]{w,h};
		}

		/** HEVC pictures (items) decoded by FFmpeg from one Annex B stream: each with its parameter sets before it */
		List<BufferedImage> decode(int[] items,List<int[]> sizes) throws IOException {
			List<BufferedImage> out=new ArrayList<>();
			// (pictures of one size in one run of FFmpeg; a grid's tiles are all one size)
			int from=0;
			while(from<items.length){
				int to=from+1;
				while(to<items.length&&java.util.Arrays.equals(sizes.get(to),sizes.get(from)))to++;
				ByteArrayOutputStream annexB=new ByteArrayOutputStream();
				for(int i=from;i<to;i++)annexB.writeBytes(annexB(items[i]));
				out.addAll(ffmpegFrames(annexB.toByteArray(),sizes.get(from)[0],sizes.get(from)[1],to-from));
				from=to;
			}
			return out;
		}
		private byte[] annexB(int item) throws IOException {
			int[] c=prop(item,"hvcC");
			if(c==null||c[1]-c[0]<23)throw new IOException("A HEVC picture without its decoder setup");
			ByteArrayOutputStream o=new ByteArrayOutputStream();
			int lengthSize=(d[c[0]+21]&3)+1;
			int arrays=d[c[0]+22]&255,at=c[0]+23;
			for(int a=0;a<arrays&&at+3<=c[1];a++){
				int n=u16(at+1); at+=3;
				for(int i=0;i<n&&at+2<=c[1];i++){
					int len=u16(at); at+=2;
					if(at+len>c[1])throw new IOException("A damaged HEVC decoder setup");
					o.write(new byte[]{0,0,0,1}); o.write(d,at,len); at+=len;
				}
			}
			byte[] s=itemData(item);
			for(int p=0;p+lengthSize<=s.length;){
				int len=(int)be(s,p,lengthSize); p+=lengthSize;
				if(len<0||p+len>s.length)throw new IOException("A damaged HEVC picture");
				o.write(new byte[]{0,0,0,1}); o.write(s,p,len); p+=len;
			}
			return o.toByteArray();
		}

		private long boxSize(int at){
			long s=u32(at);
			if(s==1&&at+16<=d.length)return u64(at+8);
			if(s==0)return d.length-at;
			return s;
		}
		private String type(int at){ return new String(d,at+4,4,StandardCharsets.ISO_8859_1); }
		private int u16(int at){ return (d[at]&255)<<8|(d[at+1]&255); }
		private long u32(int at){ return (d[at]&255L)<<24|(d[at+1]&255L)<<16|(d[at+2]&255L)<<8|(d[at+3]&255L); }
		private long u64(int at){ return u32(at)<<32|u32(at+4); }
		private long uN(int at,int n){ return n==0?0:be(d,at,n); }
		private String hex(int at,int n){ StringBuilder b=new StringBuilder(); for(int i=0;i<n;i++)b.append(String.format("%02x",d[at+i]&255)); return b.toString(); }

		private BufferedImage clap(BufferedImage img,int[] p){
			if(p[1]-p[0]<32)return img;
			double cw=frac(p[0]),ch=frac(p[0]+8),ho=frac(p[0]+16),vo=frac(p[0]+24);
			int w=img.getWidth(),h=img.getHeight();
			int nw=(int)Math.round(cw),nh=(int)Math.round(ch);
			if(nw<1||nh<1||nw>w||nh>h)return img;
			int x=(int)Math.round((w-1)/2.0+ho-(nw-1)/2.0),y=(int)Math.round((h-1)/2.0+vo-(nh-1)/2.0);
			x=Math.max(0,Math.min(w-nw,x)); y=Math.max(0,Math.min(h-nh,y));
			return img.getSubimage(x,y,nw,nh);
		}
		private double frac(int at){ long n=(int)u32(at),dn=u32(at+4); return dn==0?0:(double)n/dn; }
	}

	private static long be(byte[] b,int at,int n){ long v=0; for(int i=0;i<n;i++)v=v<<8|(b[at+i]&255); return v; }

	/** irot: turned anticlockwise by quarter turns */
	static BufferedImage rotate(BufferedImage img,int quarters){
		if(quarters==0)return img;
		int w=img.getWidth(),h=img.getHeight();
		BufferedImage out=new BufferedImage(quarters==2?w:h,quarters==2?h:w,BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			int c=img.getRGB(x,y);
			switch(quarters){
				case 1: out.setRGB(y,w-1-x,c); break;
				case 2: out.setRGB(w-1-x,h-1-y,c); break;
				default: out.setRGB(h-1-y,x,c); break;
			}
		}
		return out;
	}
	/** imir: axis 0 a vertical axis (left and right change places), 1 a horizontal one (top and bottom) */
	static BufferedImage mirror(BufferedImage img,boolean horizontalAxis){
		int w=img.getWidth(),h=img.getHeight();
		BufferedImage out=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<h;y++)for(int x=0;x<w;x++)out.setRGB(horizontalAxis?x:w-1-x,horizontalAxis?h-1-y:y,img.getRGB(x,y));
		return out;
	}

	// ================================================================== the video

	/** Each eye's picture as the converted movie keeps it, at most (side by side: 1920 wide, ButtonVideo's limit) */
	static final int MAX_VIDEO_EYE_W=960,MAX_VIDEO_EYE_H=1080;
	/** The converted movie's frame rate (the desktop decoder's) */
	static final int VIDEO_FPS=30;

	/** What a spatial video is: its eyes' size, the cameras (as Pair's), its length, its frame rate, its sound */
	static final class VideoInfo {
		int width,height;
		double fov=Double.NaN; int baselineUm=-1,disparity;
		double seconds,fps;
		/** the sound's codec when FFmpeg can decode it (else null: the movie is made without sound) */
		String audio;
		double shownFov(){ Pair p=new Pair(); p.fov=fov; p.disparity=disparity; return p.shownFov(); }
		/** each eye's size in the converted movie (cut by the disparity adjustment, made to fit) */
		int[] eye(){
			int cut=cut(width,disparity);
			double ew=width-cut,eh=height,k=Math.min(1,Math.min(MAX_VIDEO_EYE_W/ew,MAX_VIDEO_EYE_H/eh));
			return new int[]{Math.max(2,(int)Math.round(ew*k/2)*2),Math.max(2,(int)Math.round(eh*k/2)*2)};
		}
	}
	/** The columns the disparity adjustment cuts off each eye (even) */
	static int cut(int width,int disparity){ return (int)Math.round(Math.abs(disparity)/10000.0*width/2)*2; }

	/** Whether the file starts as a QuickTime or MP4 movie does ('ftyp' or 'moov'/'wide'/'mdat' first) */
	static boolean looksLikeMovie(File f){
		try(InputStream in=Files.newInputStream(f.toPath())){
			byte[] h=in.readNBytes(12);
			if(h.length<8)return false;
			String box=new String(h,4,4,StandardCharsets.ISO_8859_1);
			return box.equals("ftyp")||box.equals("moov")||box.equals("wide")||box.equals("mdat")||box.equals("free");
		}catch(IOException e){ return false; }
	}

	/** Whether a movie is a spatial video (two views: probeVideo) */
	static boolean isSpatialVideo(File f){
		try{ probeVideo(f); return true; }catch(IOException e){ return false; }
	}

	/** A spatial video's eyes and cameras (ffprobe); IOException when it is not one (one view only, not HEVC …) */
	static VideoInfo probeVideo(File f) throws IOException {
		if(f.length()>8L*1024*1024*1024)throw new IOException(International.t("The file is too large"));
		String text=new String(run(List.of(ButtonVideoTools.tool("ffprobe"),"-v","error","-show_streams","-show_format","-of","flat",f.getAbsolutePath()),1<<20),StandardCharsets.UTF_8);
		Map<String,String> v=new HashMap<>();
		for(String line:text.split("\\R")){
			int eq=line.indexOf('=');
			if(eq<=0)continue;
			String val=line.substring(eq+1);
			if(val.length()>=2&&val.startsWith("\"")&&val.endsWith("\""))val=val.substring(1,val.length()-1);
			v.put(line.substring(0,eq),val);
		}
		VideoInfo info=new VideoInfo();
		String video=null,audio=null;
		for(int i=0;v.containsKey("streams.stream."+i+".index");i++){
			String k="streams.stream."+i+".";
			if(video==null&&"video".equals(v.get(k+"codec_type")))video=k;
			if(audio==null&&"audio".equals(v.get(k+"codec_type")))audio=k;
		}
		String pos=video==null?"":v.getOrDefault(video+"view_pos_available","");
		if(video==null||!"hevc".equals(v.get(video+"codec_name"))||!(","+pos+",").contains(",1,")||!(","+pos+",").contains(",2,"))
			throw new IOException(International.t("Not a spatial video: it has no left and right views"));
		try{
			info.width=Integer.parseInt(v.get(video+"width")); info.height=Integer.parseInt(v.get(video+"height"));
		}catch(RuntimeException e){ throw new IOException(International.t("Not a spatial video: it has no left and right views"),e); }
		if(info.width<16||info.height<16||info.width>8192||info.height>8192)throw new IOException(International.t("Not a spatial video: it has no left and right views"));
		info.fps=ratio(v.get(video+"avg_frame_rate"),30);
		info.seconds=number(v.getOrDefault(video+"duration",v.get("format.duration")),0);
		if(!(info.seconds>0))info.seconds=number(v.get("format.duration"),0);
		if(!(info.seconds>0))throw new IOException(International.t("Not a spatial video: it has no left and right views"));
		for(int j=0;v.containsKey(video+"side_data_list.side_data."+j+".side_data_type");j++){
			String k=video+"side_data_list.side_data."+j+".";
			if(!"Stereo 3D".equals(v.get(k+"side_data_type")))continue;
			info.baselineUm=(int)number(v.get(k+"baseline"),-1);
			double adj=ratio(v.get(k+"horizontal_disparity_adjustment"),0);
			info.disparity=(int)Math.round(Math.max(-0.5,Math.min(0.5,adj))*10000);
			double fov=ratio(v.get(k+"horizontal_field_of_view"),Double.NaN);
			if(fov>1&&fov<180)info.fov=fov;
		}
		if(audio!=null){
			String c=v.getOrDefault(audio+"codec_name","");
			if(c.equals("aac")||c.equals("alac")||c.equals("mp3")||c.equals("opus")||c.equals("ac3")||c.equals("eac3")||c.equals("flac")||c.startsWith("pcm_"))info.audio=c;
		}
		return info;
	}
	private static double number(String s,double d){ try{ return s==null?d:Double.parseDouble(s.trim()); }catch(NumberFormatException e){ return d; } }
	private static double ratio(String s,double d){
		if(s==null)return d;
		int slash=s.indexOf('/');
		if(slash<0)return number(s,d);
		double a=number(s.substring(0,slash),Double.NaN),b=number(s.substring(slash+1),Double.NaN);
		return Double.isFinite(a)&&Double.isFinite(b)&&b!=0?a/b:d;
	}

	/** Told how far the conversion is (0 to 1); true to go on */
	interface Progress { boolean at(double done); }

	/**
	 * The spatial video as a side-by-side H.264 MP4 (left half the left eye) that ButtonVideo plays: each eye cut by the
	 * disparity adjustment (as the photos), made to fit VideoInfo.eye, 30 fps, AAC sound when the original's can be decoded,
	 * the index first. IOException when FFmpeg fails or the conversion is stopped (out is then deleted).
	 */
	static void convertVideo(File in,VideoInfo info,File out,Progress progress) throws IOException {
		int cut=cut(info.width,info.disparity);
		int[] eye=info.eye();
		int keep=info.width-cut;
		String left="crop="+keep+":"+info.height+":"+(info.disparity>0?cut:0)+":0",right="crop="+keep+":"+info.height+":"+(info.disparity>0?0:cut)+":0";
		String scale=",scale="+eye[0]+":"+eye[1]+":flags=bicubic,setsar=1";
		String graph="[0:v:0:vpos:left]"+left+scale+"[l];[0:v:0:vpos:right]"+right+scale+"[r];[l][r]hstack=inputs=2,fps="+VIDEO_FPS+",format=yuv420p[o]";
		List<String> cmd=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-y","-i",in.getAbsolutePath(),
			"-filter_complex",graph,"-map","[o]"));
		if(info.audio!=null)cmd.addAll(List.of("-map","0:a:0","-c:a","aac","-b:a","192k","-ar","48000","-ac","2"));
		else cmd.add("-an");
		cmd.addAll(List.of("-c:v",h264(),"-pix_fmt","yuv420p","-profile:v","high","-level:v","4.2"));
		if(cmd.contains("libx264"))cmd.addAll(List.of("-preset","medium","-crf","19"));
		else cmd.addAll(List.of("-b:v",Math.max(2_000_000,(long)eye[0]*eye[1]*2*VIDEO_FPS/6)+""));
		cmd.addAll(List.of("-movflags","+faststart","-progress","pipe:1","-nostats",out.getAbsolutePath()));
		Process p;
		try{ p=new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.PIPE).start(); }
		catch(IOException e){ throw new IOException(International.t("FFmpeg is needed to read spatial photos and videos (hz.ffmpeg)"),e); }
		try{ p.getOutputStream().close(); }catch(IOException e){}
		ByteArrayOutputStream err=new ByteArrayOutputStream();
		Thread drain=new Thread(()->{ try(InputStream e=p.getErrorStream()){ err.writeBytes(e.readNBytes(16384)); e.transferTo(OutputStream.nullOutputStream()); }catch(IOException x){} },"spatial video errors");
		drain.setDaemon(true); drain.start();
		boolean done=false;
		try(java.io.BufferedReader r=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(),StandardCharsets.US_ASCII))){
			String line;
			while((line=r.readLine())!=null){
				if(line.startsWith("out_time_us=")&&progress!=null){
					double t=number(line.substring(12),0)/1e6;
					if(!progress.at(Math.max(0,Math.min(1,t/Math.max(0.001,info.seconds)))))throw new IOException(International.t("Stopped"));
				}
			}
			p.waitFor();
			drain.join(1000);
			if(p.exitValue()!=0)throw new IOException("FFmpeg could not convert it: "+err.toString(StandardCharsets.UTF_8).trim());
			if(progress!=null)progress.at(1);
			done=true;
		}catch(InterruptedException e){ Thread.currentThread().interrupt(); throw new IOException("Interrupted",e); }
		finally{
			p.destroyForcibly();
			if(!done)out.delete();
		}
	}
	/** FFmpeg's H.264 encoder: libx264, else the OS's */
	private static String h264() throws IOException {
		String list=new String(run(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-hide_banner","-encoders"),1<<20),StandardCharsets.US_ASCII);
		if(list.contains(" libx264 "))return "libx264";
		for(String e:new String[]{"h264_videotoolbox","h264_mf","h264_nvenc","h264_qsv","h264_amf","h264_vaapi"})if(list.contains(" "+e+" "))return e;
		throw new IOException(International.t("FFmpeg has no H.264 encoder"));
	}

	/** The first picture of a side-by-side movie made by convertVideo, as both eyes (the board's poster) */
	static Pair firstFrame(File sbs,int w,int h) throws IOException {
		byte[] raw=run(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",sbs.getAbsolutePath(),"-frames:v","1",
			"-f","rawvideo","-pix_fmt","rgba","pipe:1"),(long)w*h*4);
		if(raw.length<(long)w*h*4)throw new IOException("FFmpeg gave no picture");
		Pair p=new Pair();
		int half=w/2;
		p.left=new BufferedImage(half,h,BufferedImage.TYPE_INT_RGB);
		p.right=new BufferedImage(half,h,BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			int o=(y*w+x)*4,c=(raw[o]&255)<<16|(raw[o+1]&255)<<8|(raw[o+2]&255);
			if(x<half)p.left.setRGB(x,y,c); else if(x-half<half)p.right.setRGB(x-half,y,c);
		}
		return p;
	}

	// ================================================================== FFmpeg

	/** n frames of w x h decoded from a HEVC elementary stream (Annex B) by FFmpeg */
	static List<BufferedImage> ffmpegFrames(byte[] stream,int w,int h,int n) throws IOException {
		File in=TempFiles.createFile("spatial-",".hevc");
		try{
			Files.write(in.toPath(),stream);
			List<String> cmd=List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-f","hevc","-i",in.getAbsolutePath(),
				"-fps_mode","passthrough","-f","rawvideo","-pix_fmt","rgba","pipe:1");
			byte[] raw=run(cmd,(long)w*h*4*n);
			if(raw.length<(long)w*h*4*n)throw new IOException("FFmpeg decoded "+raw.length/(w*h*4)+" of "+n+" pictures");
			List<BufferedImage> out=new ArrayList<>();
			for(int k=0;k<n;k++){
				BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
				int[] px=new int[w*h];
				int o=k*w*h*4;
				for(int i=0;i<w*h;i++,o+=4)px[i]=(raw[o]&255)<<16|(raw[o+1]&255)<<8|(raw[o+2]&255);
				img.setRGB(0,0,w,h,px,0,w);
				out.add(img);
			}
			return out;
		}finally{ in.delete(); }
	}

	/** A tool's output (at most limit bytes); IOException when it fails or is not there */
	static byte[] run(List<String> cmd,long limit) throws IOException {
		Process p;
		try{ p=new ProcessBuilder(cmd).redirectError(ProcessBuilder.Redirect.PIPE).start(); }
		catch(IOException e){ throw new IOException(International.t("FFmpeg is needed to read spatial photos and videos (hz.ffmpeg)"),e); }
		try{ p.getOutputStream().close(); }catch(IOException e){}
		ByteArrayOutputStream err=new ByteArrayOutputStream();
		Thread drain=new Thread(()->{ try(InputStream e=p.getErrorStream()){ byte[] b=e.readNBytes(16384); err.writeBytes(b); e.transferTo(OutputStream.nullOutputStream()); }catch(IOException x){} },"spatial media errors");
		drain.setDaemon(true); drain.start();
		try(InputStream in=p.getInputStream()){
			ByteArrayOutputStream out=new ByteArrayOutputStream();
			byte[] buf=new byte[1<<16]; int k;
			while((k=in.read(buf))>=0){
				if(out.size()+k>limit+1)throw new IOException("The decoder gave more than expected");
				out.write(buf,0,k);
			}
			if(!p.waitFor(60,TimeUnit.SECONDS))throw new IOException("FFmpeg did not finish");
			drain.join(1000);
			if(p.exitValue()!=0)throw new IOException("FFmpeg could not read it: "+err.toString(StandardCharsets.UTF_8).trim());
			return out.toByteArray();
		}catch(InterruptedException e){ Thread.currentThread().interrupt(); throw new IOException("Interrupted",e); }
		finally{ p.destroyForcibly(); }
	}

	/** The board's size in metres at that distance for a picture of that shape and field of view (as wide as the cameras saw) */
	static float[] boardSize(int w,int h,double fov,float distance){
		float bw=(float)(2*distance*Math.tan(Math.toRadians(fov)/2));
		return new float[]{bw,bw*h/w};
	}

	/** JPEG bytes of a picture (the eyes are kept as JPEG textures: Scene3DTextures) */
	static byte[] jpeg(BufferedImage img) throws IOException {
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		javax.imageio.ImageWriter wr=javax.imageio.ImageIO.getImageWritersByFormatName("jpeg").next();
		javax.imageio.ImageWriteParam pr=wr.getDefaultWriteParam();
		pr.setCompressionMode(javax.imageio.ImageWriteParam.MODE_EXPLICIT);
		pr.setCompressionQuality(0.92f);
		try(javax.imageio.stream.ImageOutputStream ios=javax.imageio.ImageIO.createImageOutputStream(out)){
			wr.setOutput(ios);
			wr.write(null,new javax.imageio.IIOImage(img,null,null),pr);
		}finally{ wr.dispose(); }
		return out.toByteArray();
	}

	static String lower(String s){ return s.toLowerCase(Locale.ROOT); }
}
