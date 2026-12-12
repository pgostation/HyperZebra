/**
 * What is done to a finished 3D picture after it is drawn (3D-RPG-SAMPLE-SPEC-ja.md §4.3-4.4; the stack's bloom3D and
 * paper3D): the bright parts glowing out round themselves (bloom), and the picture laid on paper (paper). Like Dither3D it
 * runs in Java on the picture every renderer gives back (software, wgpu, the browser's WebGPU read back), so it is the same
 * everywhere, and it is measured in card pixels, so a picture drawn larger (zoomed, Full HD) glows and grains as much.
 * <ul>
 * <li>bloom: what is brighter than the threshold (its brightest channel, 0..1: a red lantern or a blue flame glows as a white
 *     one does), past it in proportion, is blurred (three box blurs at a
 *     smaller size, nearly a Gaussian of the radius) and laid over the picture as a screen (it never goes past white). Over
 *     see-through parts the glow is seen over the card.</li>
 * <li>paper: a sheet's texture fixed to the screen: washi (long fibres and soft clouds), watercolor (the cold-pressed tooth
 *     of watercolour paper) or canvas (a weave). Paint lies thinner on the paper's tops and pools in its hollows.</li>
 * </ul>
 */
final class Post3D {
	private Post3D(){}

	static final int WASHI=0,WATERCOLOR=1,CANVAS=2;
	static final String[] PAPERS={"washi","watercolor","canvas"};
	static int paperId(String name){
		String n=name.trim().toLowerCase(java.util.Locale.ROOT);
		for(int i=0;i<PAPERS.length;i++)if(PAPERS[i].equals(n))return i;
		return -1;
	}
	static String paperName(int id){ return id>=0&&id<PAPERS.length?PAPERS[id]:PAPERS[0]; }

	/** It changes the picture */
	static boolean any(Look3D look){ return look.bloom>0||look.paper>0; }

	/** Bloom, then paper, on w × h ARGB pixels in place (perCardPixel: the picture's pixels a card pixel) */
	static void apply(Look3D look,int[] px,int w,int h,int perCardPixel){
		if(w<=0||h<=0)return;
		int c=Math.max(1,perCardPixel);
		if(look.bloom>0)bloom(px,w,h,look.bloom,look.bloomThreshold,look.bloomRadius*c);
		if(look.paper>0)paper(px,w,h,look.paper,look.paperKind,c);
	}

	// ================================================================== bloom

	/**
	 * Every value is worked out as the plain way does it (each sum, product and comparison the same, in the same order: the
	 * picture comes out the same to the bit, Post3DBloomTest), only less of it and on all the cores: Prism Isles' mirror
	 * island glows at 1280×720 with no smaller size (a radius under 9: every pixel), 40 ms a frame on the event thread.
	 * <ul>
	 * <li>a pixel too dark to glow is known by its brightest byte (the threshold's test worked out once for each of the 256);</li>
	 * <li>the blur's columns are copied out a block at a time, so they are read along memory;</li>
	 * <li>a pixel where every glow round it is too faint to show is left at once (the bilinear mix of four values is never
	 *     more than the largest of them, give or take a rounding: the test keeps a margin far wider);</li>
	 * <li>rows, columns and channels are independent: Platform.rows does them in parts (one part in the browser).</li>
	 * </ul>
	 */
	static void bloom(int[] px,int w,int h,float strength,float threshold,float radius){
		// the bright part, at a size a few pixels the radius's sixth (the blur is wide anyway)
		int ds=Math.max(1,Math.round(radius/6));
		int bw=(w+ds-1)/ds,bh=(h+ds-1)/ds;
		float[] r=new float[bw*bh],g=new float[bw*bh],b=new float[bw*bh];
		float knee=Math.max(1e-3f,1-threshold);
		// whether a pixel whose brightest channel is the byte v glows at all: l = v/255 exactly (the brightest of three
		// v/255f is that of the largest byte), so this is the test (l-threshold)/knee <= 0 itself, once per byte
		boolean[] glows=new boolean[256];
		for(int v=0;v<256;v++){ float l=v/255f; glows[v]=!((l-threshold)/knee<=0); }
		Platform.get().rows(bh,Math.max(1,65536/Math.max(1,w*ds)),(from,to)->{
			for(int by=from;by<to;by++)for(int bx=0;bx<bw;bx++){
				int x0=bx*ds,y0=by*ds,x1=Math.min(w,x0+ds),y1=Math.min(h,y0+ds);
				float sr=0,sg=0,sb=0;
				for(int y=y0;y<y1;y++)for(int x=x0;x<x1;x++){
					int p=px[y*w+x];
					if((p>>>24)==0)continue; // (a==0)
					int cr=p>>16&255,cg=p>>8&255,cb=p&255;
					if(!glows[Math.max(cr,Math.max(cg,cb))])continue;
					float a=(p>>>24)/255f;
					float pr=cr/255f,pg=cg/255f,pb=cb/255f;
					float l=Math.max(pr,Math.max(pg,pb));
					float k=(l-threshold)/knee;
					k=Math.min(1,k)*a;
					sr+=pr*k; sg+=pg*k; sb+=pb*k;
				}
				float n=(x1-x0)*(y1-y0);
				int i=by*bw+bx;
				r[i]=sr/n; g[i]=sg/n; b[i]=sb/n;
			}
		});
		// three box blurs make nearly a Gaussian of this sigma
		float sigma=Math.max(0.5f,radius/ds/2);
		int box=Math.max(1,Math.round((float)Math.sqrt(12*sigma*sigma/3+1)));
		int half=box/2;
		final int BLOCK=16; // (columns copied out at a time)
		for(float[] ch:new float[][]{r,g,b})for(int pass=0;pass<3;pass++){
			Platform.get().rows(bh,Math.max(1,16384/Math.max(1,bw)),(from,to)->{
				float[] t=new float[bw],o=new float[bw];
				for(int y=from;y<to;y++)boxLine(ch,y*bw,1,bw,half,t,o);
			});
			int blocks=(bw+BLOCK-1)/BLOCK;
			Platform.get().rows(blocks,Math.max(1,16384/Math.max(1,bh*BLOCK)),(from,to)->{
				float[] cols=new float[BLOCK*bh],t=new float[bh],o=new float[bh];
				for(int blk=from;blk<to;blk++){
					int c0=blk*BLOCK,c1=Math.min(bw,c0+BLOCK),nc=c1-c0;
					for(int y=0;y<bh;y++){ int row=y*bw+c0; for(int k=0;k<nc;k++)cols[k*bh+y]=ch[row+k]; }
					for(int k=0;k<nc;k++)boxLine(cols,k*bh,1,bh,half,t,o);
					for(int y=0;y<bh;y++){ int row=y*bw+c0; for(int k=0;k<nc;k++)ch[row+k]=cols[k*bh+y]; }
				}
			});
		}
		// laid over as a screen, the glow grown back to the picture's size (bilinear)
		float s=strength;
		// where each column samples the small picture (as the plain way works it out for every pixel)
		int[] xas=new int[w],xbs=new int[w];
		float[] txs=new float[w];
		for(int x=0;x<w;x++){
			float fx=(x+0.5f)/ds-0.5f;
			int x0=(int)Math.floor(fx);
			txs[x]=fx-x0;
			xas[x]=Math.max(0,Math.min(bw-1,x0)); xbs[x]=Math.max(0,Math.min(bw-1,x0+1));
		}
		// the strongest channel of each small pixel: a glow under 0.002/s all round cannot show (a margin of 1e-4 is a
		// thousand times the rounding the mix of four can add)
		float[] most=new float[bw*bh];
		for(int i=0;i<most.length;i++)most[i]=Math.max(r[i],Math.max(g[i],b[i]));
		float faint=0.002f*(1-1e-4f);
		Platform.get().rows(h,Math.max(1,65536/Math.max(1,w)),(from,to)->{
			for(int y=from;y<to;y++){
				float fy=(y+0.5f)/ds-0.5f;
				int y0=(int)Math.floor(fy);
				float ty=fy-y0;
				int ya=Math.max(0,Math.min(bh-1,y0)),yb=Math.max(0,Math.min(bh-1,y0+1));
				for(int x=0;x<w;x++){
					int xa=xas[x],xb=xbs[x];
					int i00=ya*bw+xa,i10=ya*bw+xb,i01=yb*bw+xa,i11=yb*bw+xb;
					if(s*Math.max(Math.max(most[i00],most[i10]),Math.max(most[i01],most[i11]))<=faint)continue; // (all three ≤ 0.002 below)
					float tx=txs[x];
					float gr=s*lerp2(r,i00,i10,i01,i11,tx,ty),gg=s*lerp2(g,i00,i10,i01,i11,tx,ty),gb=s*lerp2(b,i00,i10,i01,i11,tx,ty);
					if(gr<=0.002f&&gg<=0.002f&&gb<=0.002f)continue;
					gr=Math.min(1,gr); gg=Math.min(1,gg); gb=Math.min(1,gb);
					int p=px[y*w+x];
					float a=(p>>>24)/255f;
					// premultiplied: the picture's colour (over the card, as much as it covers) screened with the glow
					float pr=(p>>16&255)/255f*a,pg=(p>>8&255)/255f*a,pb=(p&255)/255f*a;
					float ga=Math.max(gr,Math.max(gg,gb));
					float or=pr+gr-pr*gr,og=pg+gg-pg*gg,ob=pb+gb-pb*gb,oa=a+ga-a*ga;
					if(oa<=0)continue;
					px[y*w+x]=byteOf(oa)<<24|byteOf(or/oa)<<16|byteOf(og/oa)<<8|byteOf(ob/oa);
				}
			}
		});
	}
	/** One row or column of a channel (n values from start, step apart) blurred by a box 2·half+1 wide, its ends held */
	private static void boxLine(float[] ch,int start,int step,int n,int half,float[] t,float[] o){
		for(int i=0;i<n;i++)t[i]=ch[start+i*step];
		float sum=0;
		for(int i=-half;i<=half;i++)sum+=t[Math.max(0,Math.min(n-1,i))];
		float inv=1f/(2*half+1);
		for(int i=0;i<n;i++){
			o[i]=sum*inv;
			sum+=t[Math.min(n-1,i+half+1)]-t[Math.max(0,i-half)];
		}
		for(int i=0;i<n;i++)ch[start+i*step]=o[i];
	}
	private static float lerp2(float[] c,int i00,int i10,int i01,int i11,float tx,float ty){
		float top=c[i00]+(c[i10]-c[i00])*tx,bottom=c[i01]+(c[i11]-c[i01])*tx;
		return top+(bottom-top)*ty;
	}
	private static int byteOf(float v){ return Math.max(0,Math.min(255,Math.round(v*255))); }

	// ================================================================== paper

	/** The last sheet made (it is the same until the picture's size, the paper or its scale changes) */
	private static float[] sheet;
	private static int sheetW,sheetH,sheetKind=-1,sheetScale;

	static void paper(int[] px,int w,int h,float strength,int kind,int perCardPixel){
		float[] f=sheet(w,h,kind,perCardPixel);
		float k=Math.min(1,strength);
		for(int i=0;i<w*h;i++){
			int p=px[i];
			if((p>>>24)==0)continue;
			// the paper's height (-1 hollow .. 1 top): darker in the hollows, lighter on the tops, a little warm
			float m=1-0.16f*k*f[i];
			int r=Math.round((p>>16&255)*m*(1+0.015f*k)),g=Math.round((p>>8&255)*m),b=Math.round((p&255)*m*(1-0.03f*k));
			px[i]=p&0xff000000|Math.max(0,Math.min(255,r))<<16|Math.max(0,Math.min(255,g))<<8|Math.max(0,Math.min(255,b));
		}
	}
	/** The paper's height at each pixel, -1..1 (fixed to the screen, in card pixels) */
	static synchronized float[] sheet(int w,int h,int kind,int c){
		if(sheet!=null&&sheetW==w&&sheetH==h&&sheetKind==kind&&sheetScale==c)return sheet;
		float[] f=new float[w*h];
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			float cx=(x+0.5f)/c,cy=(y+0.5f)/c; // (card pixels)
			f[y*w+x]=height(kind,cx,cy);
		}
		sheet=f; sheetW=w; sheetH=h; sheetKind=kind; sheetScale=c;
		return f;
	}
	static float height(int kind,float x,float y){
		switch(kind){
			case WATERCOLOR:{ // cold-pressed tooth: bumps a few pixels across, rounded
				float tooth=Shaders3D.noise(x*0.35f,y*0.35f)-0.5f;
				float fine=Shaders3D.noise(x*1.3f+40,y*1.3f+9)-0.5f;
				return clamp1(tooth*2.4f+fine*0.9f);
			}
			case CANVAS:{ // a weave: threads across and down, over and under
				float u=(float)Math.sin(x*1.4f),v=(float)Math.sin(y*1.4f);
				float cell=((int)Math.floor(x*1.4f/Math.PI)+(int)Math.floor(y*1.4f/Math.PI)&1)==0?u*u:v*v;
				float slub=Shaders3D.noise(x*0.08f,y*0.08f)-0.5f;
				return clamp1((cell-0.5f)*1.4f+slub*0.6f);
			}
			default:{ // washi: soft clouds of more and less pulp, long fibres running every way
				float cloud=Shaders3D.noise(x*0.025f,y*0.025f)-0.5f;
				float fibre=Shaders3D.noise(x*0.06f+y*0.45f,y*0.06f-x*0.02f)-0.5f; // (stretched: streaks)
				float fibre2=Shaders3D.noise(x*0.5f-y*0.05f+70,y*0.07f+x*0.03f)-0.5f;
				float speck=Shaders3D.noise(x*0.9f+13,y*0.9f+5)-0.5f;
				float f1=Math.max(0,1-Math.abs(fibre)/0.012f),f2=Math.max(0,1-Math.abs(fibre2)/0.01f); // (thin, soft-edged)
				return clamp1(cloud*1.6f-f1*0.35f-f2*0.25f+speck*0.35f);
			}
		}
	}
	private static float clamp1(float v){ return Math.max(-1,Math.min(1,v)); }
}
