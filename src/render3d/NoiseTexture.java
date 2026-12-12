import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Made textures (3D-MODELER-SPEC-ja.md §7): a picture from a preset, its parameters and a seed, written
 * {@code noise <preset> name value, … [seed n]} as a material's texture. Only that text is saved; the picture is made again,
 * the same on every machine (Recipe3D's hash, no java.util.Random). Every picture tiles (its left edge meets its right, its
 * top its bottom), so a repeated texture shows no seams.
 * <p>
 * Each preset makes a colour and a height: the same text in a material's normal texture gives the normal map of that height
 * (bumps where the bricks stand out of the mortar), in its occlusion texture darker hollows. The paint tools' textures
 * (Wood, Marble, Clouds, Sand, Granite, Brick, Canvas, Water: PaintTexture) are these presets too (M9).
 */
final class NoiseTexture {
	private NoiseTexture(){}

	static final int MIN_SIZE=16,MAX_SIZE=2048,DEFAULT_SIZE=512;
	/** What a texture value is used as */
	static final int COLOUR=0,NORMAL=1,OCCLUSION=2,ROUGHNESS=3;

	/** A made picture: size × size ARGB (top row first) and its height 0..1 */
	static final class Picture {
		final int size;
		final int[] argb;
		final float[] height;
		Picture(int size,int[] argb,float[] height){ this.size=size; this.argb=argb; this.height=height; }
	}

	private interface Maker { Picture make(Recipe3D r,int size); }
	private static final class Preset {
		final Recipe3D.Kind kind; final Maker maker; final String look;
		Preset(Recipe3D.Kind kind,String look,Maker maker){ this.kind=kind; this.maker=maker; this.look=look; }
	}
	private static final Map<String,Preset> PRESETS=new LinkedHashMap<>();
	private static void add(String id,String look,Maker m,Recipe3D.Param... own){
		List<Recipe3D.Param> ps=new ArrayList<>(List.of(own));
		ps.add(Recipe3D.Param.integer("size",MIN_SIZE,MAX_SIZE,DEFAULT_SIZE));
		ps.add(Recipe3D.Param.number("bump",0,1,0.5f,""));
		PRESETS.put(id,new Preset(new Recipe3D.Kind(id,1,ps.toArray(new Recipe3D.Param[0])),look,m));
	}
	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,""); }
	private static Recipe3D.Param c(String name,int rgb){ return Recipe3D.Param.colour(name,rgb); }

	static {
		add("wood","Wood grain: rings across, warped by noise",NoiseTexture::wood,n("rings",1,40,6),n("grain",0,1,0.5f),c("color1",0xD2A15A),c("color2",0x8B5A2B));
		add("planks","Wooden boards side by side, their ends staggered",NoiseTexture::planks,Recipe3D.Param.integer("boards",1,32,10),Recipe3D.Param.integer("pieces",1,8,2),n("gap",0,0.2f,0.025f),
			Recipe3D.Param.choice("direction","horizontal","vertical"),c("color1",0xC89A62),c("color2",0x8E6234));
		add("bark","Tree bark: furrows running up the trunk",NoiseTexture::bark,n("furrows",2,64,12),c("color1",0x6E5238),c("color2",0x3E2C1C));
		add("windows","A building's face: rows of windows",NoiseTexture::windows,Recipe3D.Param.integer("floors",1,16,4),Recipe3D.Param.integer("columns",1,16,4),n("lit",0,1,0.3f),
			c("color1",0xC8C0B0),c("color2",0x2A3440));
		add("marble","Marble: veins through a white stone",NoiseTexture::marble,n("veins",1,10,2),n("turbulence",0,5,2.5f),c("color1",0xF2F0EC),c("color2",0x6E6A72));
		add("clouds","Clouds in a sky",NoiseTexture::clouds,n("scale",1,32,4),n("cover",0,1,0.5f),c("color1",0x5C9BE0),c("color2",0xFFFFFF));
		add("sand","Sand",NoiseTexture::sand,n("scale",1,128,32),c("color1",0xE6D3A3),c("color2",0xC2A66B));
		add("granite","Granite: fine grains and flecks",NoiseTexture::granite,n("grain",4,256,64),c("color1",0xC4C1BB),c("color2",0x5A5754),c("color3",0xE0CFC0));
		add("brick","Bricks in rows, every other row moved by half a brick",NoiseTexture::brick,
			Recipe3D.Param.integer("rows",1,64,8),Recipe3D.Param.integer("columns",1,32,4),n("mortar",0,0.3f,0.08f),c("color1",0xB5432E),c("color2",0x8E2F1F),c("mortarcolor",0xD8D2C8));
		add("tiles","Square tiles with gaps",NoiseTexture::tiles,Recipe3D.Param.integer("tiles",1,64,8),n("gap",0,0.3f,0.05f),c("color1",0xE8E8E8),c("color2",0xD0D0D8),c("gapcolor",0x909090));
		add("cobblestone","Round stones set in the ground",NoiseTexture::cobblestone,Recipe3D.Param.integer("stones",2,64,8),n("gap",0,0.3f,0.08f),c("color1",0x8A8580),c("color2",0x5E5A56),c("gapcolor",0x3A3634));
		add("concrete","Concrete with small pits",NoiseTexture::concrete,n("scale",1,64,8),n("pits",0,1,0.3f),c("color1",0xB8B6B0),c("color2",0x8E8C86));
		add("asphalt","Asphalt: dark with small stones",NoiseTexture::asphalt,n("grain",8,256,96),n("stones",0,1,0.4f),c("color1",0x4A4A4C),c("color2",0x2E2E30));
		add("metal","Brushed metal: fine streaks one way",NoiseTexture::metal,n("streaks",1,512,128),c("color1",0xC8CACC),c("color2",0x9EA2A6));
		add("rust","Rust eating into metal",NoiseTexture::rust,n("amount",0,1,0.6f),n("scale",1,32,4),c("color1",0x8A4A24),c("color2",0xC27A3A),c("color3",0x7A7C7E));
		add("grass","Grass seen from above",NoiseTexture::grass,n("scale",4,256,64),c("color1",0x4E8A2E),c("color2",0x2F5E1A),c("color3",0x7FA84A));
		add("dirt","Earth with pebbles",NoiseTexture::dirt,n("scale",1,64,8),n("pebbles",0,1,0.3f),c("color1",0x7A5A3A),c("color2",0x4E3824));
		add("rock","Rock with cracks",NoiseTexture::rock,n("scale",1,32,4),n("cracks",0,1,0.5f),c("color1",0x8C8780),c("color2",0x4F4B47));
		add("canvas","Woven cloth",NoiseTexture::canvas,n("threads",4,256,64),c("color1",0xF0E9DA),c("color2",0xC8BFA8));
		add("water","Water with ripples",NoiseTexture::water,n("waves",1,16,4),c("color1",0x1F5FA8),c("color2",0x8FD3F4));
		add("leather","Leather grain",NoiseTexture::leather,n("scale",4,128,32),c("color1",0x7A4A2A),c("color2",0x5A341C));
		add("stripes","Stripes",NoiseTexture::stripes,Recipe3D.Param.integer("stripes",1,64,8),n("width",0,1,0.5f),Recipe3D.Param.choice("direction","vertical","horizontal","diagonal"),c("color1",0xF0F0F0),c("color2",0x3060A0));
		add("check","Squares of two colours",NoiseTexture::check,Recipe3D.Param.integer("squares",1,64,8),c("color1",0xF0F0F0),c("color2",0x404040));
		add("dots","Dots in a grid",NoiseTexture::dots,Recipe3D.Param.integer("dots",1,64,8),n("radius",0,0.5f,0.25f),c("color1",0xF0E0D0),c("color2",0xC03030));
		add("camouflage","Camouflage blots of four colours",NoiseTexture::camouflage,n("scale",1,16,4),c("color1",0x6B7A4A),c("color2",0x4A5634),c("color3",0x8C8560),c("color4",0x2E3322));
		add("stars","Stars in the night",NoiseTexture::stars,n("density",0,1,0.5f),c("color1",0x05060F),c("color2",0xFFFFFF));
		add("cells","Cells (Voronoi)",NoiseTexture::cells,Recipe3D.Param.integer("cells",2,64,8),n("edge",0,0.5f,0.1f),c("color1",0xE0C080),c("color2",0x604020));
		add("noise","Plain noise: soft cloudy shades of two colours",NoiseTexture::plain,n("scale",1,64,4),Recipe3D.Param.integer("octaves",1,8,4),n("contrast",0,4,1),c("color1",0xFFFFFF),c("color2",0x000000));
	}

	/** The presets' ids, in the order a list shows them */
	static List<String> presets(){ return new ArrayList<>(PRESETS.keySet()); }
	static Recipe3D.Kind kind(String id){ Preset p=PRESETS.get(id); return p==null?null:p.kind; }
	/** One line about what a preset looks like */
	static String look(String id){ Preset p=PRESETS.get(id); return p==null?"":p.look; }

	/** The recipe of a texture value's text after "noise" ("wood rings 8 seed 3"), or null when it names no preset */
	static Recipe3D recipe(String text,List<String> problems){ return Recipe3D.parse(text,NoiseTexture::kind,problems); }

	private static final Map<String,Picture> CACHE=java.util.Collections.synchronizedMap(new LinkedHashMap<String,Picture>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Picture> e){ return size()>48; }
	});

	/** The picture of a recipe (made once, then kept while it is used) */
	static Picture picture(Recipe3D r){
		String key=r.canonical();
		Picture p=CACHE.get(key);
		if(p==null){
			int size=Math.max(MIN_SIZE,Math.min(MAX_SIZE,r.integer("size")));
			p=PRESETS.get(r.kind.id).maker.make(r,size);
			CACHE.put(key,p);
		}
		return p;
	}

	/** The pixels of a recipe used as a colour, normal or occlusion map */
	static int[] pixels(Recipe3D r,int map){
		Picture p=picture(r);
		switch(map){
			case NORMAL: return normalMap(p.height,p.size,r.number("bump"));
			case OCCLUSION: return occlusionMap(p.height,p.size,r.number("bump"));
			case ROUGHNESS: return roughnessMap(p.height,p.size,r.number("bump"));
			default: return p.argb;
		}
	}

	/** The paint tools' texture of that name (PaintTexture's eight), size × size */
	static int[] paintTile(String name,int size){
		String id=name.toLowerCase(java.util.Locale.ROOT);
		Preset p=PRESETS.get(id);
		if(p==null)return null;
		// (the paint tools' own seeds, 1 to 10, as PaintTexture had them)
		long seed=switch(id){ case "wood"->1; case "marble"->2; case "clouds"->3; case "sand"->4; case "granite"->6; case "brick"->8; case "canvas"->9; case "water"->10; default->1; };
		Recipe3D r=Recipe3D.defaults(p.kind).with(Map.of("size",Integer.toString(size)),seed);
		if(id.equals("brick"))r=r.with(Map.of("rows",Integer.toString(Math.max(1,size/16)),"columns",Integer.toString(Math.max(1,size/32)),"mortar","0.125"),null);
		if(id.equals("canvas"))r=r.with(Map.of("threads",Integer.toString(Math.max(4,size/2))),null);
		return p.maker.make(r,size).argb;
	}

	// ================================================================== noise that tiles

	private static float smooth(float t){ return t*t*(3-2*t); }
	private static float fract(float v){ return v-(float)Math.floor(v); }
	private static int wrap(int i,int n){ int m=i%n; return m<0?m+n:m; }

	/** Value noise with `period` cells across the tile, at a point given in tile units (0..1 = once across), 0..1 */
	static float value(long seed,float x,float y,int period){
		float fx=x*period,fy=y*period;
		int x0=(int)Math.floor(fx),y0=(int)Math.floor(fy);
		float tx=smooth(fx-x0),ty=smooth(fy-y0);
		int ax=wrap(x0,period),bx=wrap(x0+1,period),ay=wrap(y0,period),by=wrap(y0+1,period);
		float a=Recipe3D.hash(seed,ax,ay,period),b=Recipe3D.hash(seed,bx,ay,period),c=Recipe3D.hash(seed,ax,by,period),d=Recipe3D.hash(seed,bx,by,period);
		return (a+(b-a)*tx)*(1-ty)+(c+(d-c)*tx)*ty;
	}
	/** Gradient (Perlin-like) noise that tiles, about -0.7..0.7 */
	static float gradient(long seed,float x,float y,int period){
		float fx=x*period,fy=y*period;
		int x0=(int)Math.floor(fx),y0=(int)Math.floor(fy);
		float dx=fx-x0,dy=fy-y0;
		float tx=dx*dx*dx*(dx*(dx*6-15)+10),ty=dy*dy*dy*(dy*(dy*6-15)+10);
		float a=grad(seed,wrap(x0,period),wrap(y0,period),period,dx,dy),b=grad(seed,wrap(x0+1,period),wrap(y0,period),period,dx-1,dy);
		float c=grad(seed,wrap(x0,period),wrap(y0+1,period),period,dx,dy-1),d=grad(seed,wrap(x0+1,period),wrap(y0+1,period),period,dx-1,dy-1);
		return (a+(b-a)*tx)*(1-ty)+(c+(d-c)*tx)*ty;
	}
	private static final float[] GX={1,-1,1,-1,1.41421356f,-1.41421356f,0,0},GY={1,1,-1,-1,0,0,1.41421356f,-1.41421356f};
	private static float grad(long seed,int ix,int iy,int period,float dx,float dy){
		int g=(int)(Recipe3D.hash(seed^0x5bd1e995L,ix,iy,period)*8)&7;
		return GX[g]*dx+GY[g]*dy;
	}
	/** Several octaves of value noise (each twice as fine, `persistence` times as strong), 0..1 */
	static float fbm(long seed,float x,float y,int period,int octaves,float persistence){
		float sum=0,amp=1,total=0;
		for(int o=0;o<octaves;o++){ sum+=value(seed+o*1013,x,y,period<<o)*amp; total+=amp; amp*=persistence; }
		return sum/total;
	}
	/** Ridged noise (sharp crests where the gradient noise crosses 0), 0..1 */
	static float ridged(long seed,float x,float y,int period,int octaves){
		float sum=0,amp=1,total=0;
		for(int o=0;o<octaves;o++){ float v=1-Math.abs(gradient(seed+o*7919,x,y,period<<o))*1.4f; sum+=Math.max(0,v)*v*amp; total+=amp; amp*=0.5f; }
		return Math.max(0,Math.min(1,sum/total));
	}
	/** Cells round jittered points (Voronoi) that tile: {nearest distance, second distance, the nearest cell's number} in cells */
	static float[] voronoi(long seed,float x,float y,int cells,float[] out){
		float fx=x*cells,fy=y*cells;
		int cx=(int)Math.floor(fx),cy=(int)Math.floor(fy);
		float d1=9,d2=9; int id=0;
		for(int j=-1;j<=1;j++)for(int i=-1;i<=1;i++){
			int gx=cx+i,gy=cy+j,wx=wrap(gx,cells),wy=wrap(gy,cells);
			float px=gx+0.1f+0.8f*Recipe3D.hash(seed,wx,wy,1),py=gy+0.1f+0.8f*Recipe3D.hash(seed,wx,wy,2);
			float dx=px-fx,dy=py-fy,d=(float)Math.sqrt(dx*dx+dy*dy);
			if(d<d1){ d2=d1; d1=d; id=wy*cells+wx; } else if(d<d2)d2=d;
		}
		out[0]=d1; out[1]=d2; out[2]=id;
		return out;
	}

	// ================================================================== colours

	private static int rgb(float r,float g,float b){ return 0xff000000|cl(r)<<16|cl(g)<<8|cl(b); }
	private static int cl(float v){ int i=Math.round(v); return i<0?0:i>255?255:i; }
	/** Between two colours (0xRRGGBB), t clamped to 0..1 */
	static int mixColour(int a,int b,float t){
		t=t<0?0:t>1?1:t;
		return rgb((a>>16&255)+((b>>16&255)-(a>>16&255))*t,(a>>8&255)+((b>>8&255)-(a>>8&255))*t,(a&255)+((b&255)-(a&255))*t);
	}
	private static float clamp01(float v){ return v<0?0:v>1?1:v; }

	/** Fills a picture from a function of the pixel's place (0..1 across, 0..1 down) giving colour and height */
	private interface Pixel { int at(float u,float v,float[] height); }
	private static Picture fill(int size,Pixel f){
		int[] px=new int[size*size]; float[] h=new float[size*size]; float[] one=new float[1];
		for(int y=0;y<size;y++){
			float v=(y+0.5f)/size;
			for(int x=0;x<size;x++){
				one[0]=0.5f;
				px[y*size+x]=f.at((x+0.5f)/size,v,one);
				h[y*size+x]=clamp01(one[0]);
			}
		}
		return new Picture(size,px,h);
	}

	// ================================================================== the presets

	private static Picture wood(Recipe3D r,int s){
		float rings=r.number("rings"),grain=r.number("grain"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,4,3,0.5f);
			float t=(float)Math.sin((u*Math.round(rings)+n*1.5f*grain*2)*Math.PI*2)*0.5f+0.5f;
			float fine=value(sd+9,u,v,64)*0.15f;
			h[0]=1-t*0.6f-fine;
			return mixColour(a,b,t*0.8f+n*0.2f+fine);
		});
	}
	private static Picture planks(Recipe3D r,int s){
		int boards=r.integer("boards"),pieces=r.integer("pieces"); float gap=r.number("gap"); boolean vert=r.is("direction","vertical");
		int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u0,v0,h)->{
			float u=vert?v0:u0,v=vert?u0:v0; // boards run along u
			float fy=v*boards; int row=(int)Math.floor(fy); float by=fy-row;
			float off=Recipe3D.hash(sd,wrap(row,boards),0,21);
			float fx=u*pieces+off; int piece=(int)Math.floor(fx); float bx=fx-piece;
			float gx=gap*pieces/(float)boards; // (as thick as the gaps between the boards)
			if(by<gap/2||by>1-gap/2||bx<gx/2||bx>1-gx/2){ h[0]=0.05f; return mixColour(b,0x000000,0.3f); }
			float tone=Recipe3D.hash(sd,wrap(piece,pieces*4),wrap(row,boards),22);
			float n=fbm(sd+row,u*0.25f,v,4,3,0.5f);
			float grain=(float)Math.sin((by*3+n*4+tone*7)*Math.PI*2)*0.5f+0.5f;
			h[0]=0.8f+grain*0.1f;
			return mixColour(a,b,tone*0.25f+grain*0.3f+n*0.25f);
		});
	}
	private static Picture bark(Recipe3D r,int s){
		int f=Math.max(2,Math.round(r.number("furrows"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float wob=fbm(sd+1,u,v,4,3,0.5f)*0.15f;
			float ridge=1-Math.abs(gradient(sd,u+wob,v*0.08f,f))*2.2f;
			float n=value(sd+2,u,v,64)*0.2f;
			h[0]=clamp01(ridge*0.8f+n);
			return mixColour(b,a,clamp01(ridge)*0.8f+n);
		});
	}
	private static Picture windows(Recipe3D r,int s){
		int fl=r.integer("floors"),cols=r.integer("columns"); float lit=r.number("lit"); int wall=r.colour("color1"),glass=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float fy=v*fl,fx=u*cols; int iy=(int)Math.floor(fy),ix=(int)Math.floor(fx);
			float by=fy-iy,bx=fx-ix;
			boolean win=bx>0.2f&&bx<0.8f&&by>0.25f&&by<0.8f;
			float n=value(sd,u,v,32)*0.1f;
			if(!win){ h[0]=0.8f; return mixColour(wall,0x000000,n); }
			h[0]=0.4f;
			boolean on=Recipe3D.hash(sd,wrap(ix,cols),wrap(iy,fl),31)<lit;
			return on?mixColour(0xF0D890,0xFFF0C0,by):mixColour(glass,0x6080A0,(1-by)*0.4f+n);
		});
	}
	private static Picture marble(Recipe3D r,int s){
		float veins=Math.round(r.number("veins")),turb=r.number("turbulence"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,4,4,0.5f);
			float t=(float)Math.abs(Math.sin((v*veins+n*turb)*Math.PI));
			float k=(float)Math.sqrt(t);
			h[0]=0.5f+k*0.1f;
			return mixColour(b,a,k);
		});
	}
	private static Picture clouds(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale")));float cover=r.number("cover"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,5,0.5f);
			float t=(n-(0.8f-cover*0.6f))*2.2f+0.5f;
			h[0]=n;
			return mixColour(a,b,t);
		});
	}
	private static Picture sand(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,3,0.7f),m=fbm(sd+5,u,v,Math.max(1,period/8),2,0.5f);
			float dune=(float)Math.sin((v*3+m*2)*Math.PI*2)*0.5f+0.5f;
			h[0]=dune*0.6f+n*0.4f;
			return mixColour(a,b,n*0.7f+m*0.3f);
		});
	}
	private static Picture granite(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("grain"))); int a=r.colour("color1"),b=r.colour("color2"),c=r.colour("color3"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=value(sd,u,v,period),m=fbm(sd+7,u,v,Math.max(1,period/2),2,0.5f);
			int base=mixColour(a,b,n*0.7f+m*0.3f);
			h[0]=n*0.5f+m*0.5f;
			return m>0.6f&&n>0.5f?mixColour(base&0xffffff,c,0.7f):base;
		});
	}
	private static Picture brick(Recipe3D r,int s){
		int rows=r.integer("rows"),cols=r.integer("columns"); float mortar=r.number("mortar");
		int a=r.colour("color1"),b=r.colour("color2"),m=r.colour("mortarcolor"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float fy=v*rows; int row=(int)Math.floor(fy);
			float fx=u*cols+((row&1)==1?0.5f:0); int col=(int)Math.floor(fx);
			float bx=fx-col,by=fy-row;
			// (mortar: a part of a row's height; as thick between the bricks of a row as between the rows)
			float gapY=mortar/2,gapX=mortar/2*cols/(float)rows;
			boolean joint=bx<gapX||bx>1-gapX||by<gapY||by>1-gapY;
			float n=fbm(sd,u,v,8,3,0.5f);
			if(joint){ h[0]=0.1f+n*0.1f; return 0xff000000|m; }
			float tone=Recipe3D.hash(sd,wrap(col,cols),wrap(row,rows),3);
			h[0]=0.8f+n*0.2f;
			return mixColour(a,b,tone*0.6f+n*0.4f);
		});
	}
	private static Picture tiles(Recipe3D r,int s){
		int n=r.integer("tiles"); float gap=r.number("gap"); int a=r.colour("color1"),b=r.colour("color2"),g=r.colour("gapcolor"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float fx=u*n,fy=v*n; int ix=(int)Math.floor(fx),iy=(int)Math.floor(fy);
			float bx=fx-ix,by=fy-iy;
			if(bx<gap/2||bx>1-gap/2||by<gap/2||by>1-gap/2){ h[0]=0.1f; return 0xff000000|g; }
			float tone=Recipe3D.hash(sd,wrap(ix,n),wrap(iy,n),5);
			h[0]=0.9f;
			return mixColour(a,b,tone*0.5f+value(sd,u,v,16)*0.2f);
		});
	}
	private static Picture cobblestone(Recipe3D r,int s){
		int n=r.integer("stones"); float gap=r.number("gap"); int a=r.colour("color1"),b=r.colour("color2"),g=r.colour("gapcolor"); long sd=r.seed;
		float[] cell=new float[3];
		return fill(s,(u,v,h)->{
			voronoi(sd,u,v,n,cell);
			float edge=cell[1]-cell[0];
			float tone=Recipe3D.hash(sd,(int)cell[2],0,11);
			float rough=value(sd+3,u,v,32)*0.2f;
			if(edge<gap){ h[0]=edge/Math.max(1e-4f,gap)*0.3f; return mixColour(g,b,rough); }
			float dome=clamp01((edge-gap)*3);
			h[0]=0.3f+0.7f*(float)Math.sqrt(dome)-rough*0.5f;
			return mixColour(a,b,tone*0.7f+rough);
		});
	}
	private static Picture concrete(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))); float pits=r.number("pits"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,4,0.55f),p=value(sd+1,u,v,128);
			boolean pit=p>1-pits*0.12f;
			h[0]=pit?0.2f:0.6f+n*0.2f;
			return mixColour(a,b,n*0.8f+(pit?0.5f:0));
		});
	}
	private static Picture asphalt(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("grain"))); float stones=r.number("stones"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=value(sd,u,v,period),m=fbm(sd+2,u,v,8,3,0.5f);
			boolean stone=n>1-stones*0.35f;
			h[0]=stone?0.7f+n*0.3f:0.4f*m;
			return mixColour(a,b,stone?(1-n)*0.3f:0.4f+m*0.6f);
		});
	}
	private static Picture metal(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("streaks"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			// long thin streaks: noise fine across, slow along
			float n=value(sd,u*0.02f+v,0.5f,period)*0.6f+value(sd+1,u,v,period*2)*0.15f+fbm(sd+2,u,v,2,2,0.5f)*0.25f;
			h[0]=n;
			return mixColour(a,b,n);
		});
	}
	private static Picture rust(Recipe3D r,int s){
		float amount=r.number("amount"); int period=Math.max(1,Math.round(r.number("scale")));
		int a=r.colour("color1"),b=r.colour("color2"),m=r.colour("color3"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,5,0.55f),f=value(sd+4,u,v,64);
			float rusty=clamp01((n-(1-amount)*0.7f-0.15f)*6);
			int iron=mixColour(m,0x5A5C5E,value(sd+8,u,v,128)*0.4f);
			int rr=mixColour(a,b,f);
			h[0]=0.5f+rusty*0.3f*f;
			return mixColour(iron&0xffffff,rr&0xffffff,rusty);
		});
	}
	private static Picture grass(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))); int a=r.colour("color1"),b=r.colour("color2"),c=r.colour("color3"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float blade=value(sd,u,v,period),patch=fbm(sd+3,u,v,4,3,0.5f);
			h[0]=blade;
			int base=mixColour(b,a,blade*0.8f+patch*0.4f);
			return patch>0.62f?mixColour(base&0xffffff,c,(patch-0.62f)*3):base;
		});
	}
	private static Picture dirt(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))); float pebbles=r.number("pebbles"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		float[] cell=new float[3];
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,4,0.55f);
			voronoi(sd+1,u,v,32,cell);
			boolean pebble=cell[0]<0.25f&&Recipe3D.hash(sd,(int)cell[2],1,2)<pebbles;
			h[0]=pebble?0.6f+(0.25f-cell[0])*1.6f:n*0.5f;
			return pebble?mixColour(0x9A9088,0x6A625A,cell[0]*4):mixColour(a,b,n);
		});
	}
	private static Picture rock(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))); float cracks=r.number("cracks"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,5,0.55f),cr=ridged(sd+1,u,v,period,3);
			float crack=clamp01((cr-(1-cracks*0.4f))*8);
			h[0]=n*0.8f-crack*0.4f+0.2f;
			return mixColour(a,b,n*0.8f+crack*0.6f);
		});
	}
	private static Picture canvas(Recipe3D r,int s){
		int threads=Math.max(2,Math.round(r.number("threads"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			int tx=(int)Math.floor(u*threads),ty=(int)Math.floor(v*threads);
			float weave=((tx+ty)&1)==0?0.25f:0.55f;
			float n=value(sd,u,v,Math.max(1,threads))-0.5f;
			h[0]=weave+0.2f;
			return mixColour(a,b,weave+n*0.5f);
		});
	}
	private static Picture water(Recipe3D r,int s){
		int waves=Math.max(1,Math.round(r.number("waves"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,4,4,0.5f);
			float t=(float)Math.sin((u*waves+v*Math.max(1,waves/2)+n*3)*Math.PI*2)*0.5f+0.5f;
			h[0]=t*0.7f+n*0.3f;
			return mixColour(a,b,t*0.6f+n*0.4f);
		});
	}
	private static Picture leather(Recipe3D r,int s){
		int period=Math.max(2,Math.round(r.number("scale"))); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		float[] cell=new float[3];
		return fill(s,(u,v,h)->{
			voronoi(sd,u,v,period,cell);
			float edge=clamp01((cell[1]-cell[0])*4);
			float n=fbm(sd+1,u,v,4,3,0.5f);
			h[0]=edge*0.7f+n*0.3f;
			return mixColour(b,a,edge*0.6f+n*0.4f);
		});
	}
	private static Picture stripes(Recipe3D r,int s){
		int n=r.integer("stripes"); float w=r.number("width"); int a=r.colour("color1"),b=r.colour("color2");
		String dir=r.text("direction");
		return fill(s,(u,v,h)->{
			float t=dir.equals("horizontal")?v*n:dir.equals("diagonal")?(u+v)*n:u*n;
			boolean on=fract(t)<w;
			h[0]=on?0.6f:0.4f;
			return 0xff000000|(on?b:a);
		});
	}
	private static Picture check(Recipe3D r,int s){
		int n=r.integer("squares"); int a=r.colour("color1"),b=r.colour("color2");
		return fill(s,(u,v,h)->{
			boolean on=(((int)Math.floor(u*n)+(int)Math.floor(v*n))&1)==1;
			h[0]=on?0.6f:0.4f;
			return 0xff000000|(on?b:a);
		});
	}
	private static Picture dots(Recipe3D r,int s){
		int n=r.integer("dots"); float rad=r.number("radius"); int a=r.colour("color1"),b=r.colour("color2");
		return fill(s,(u,v,h)->{
			float dx=fract(u*n)-0.5f,dy=fract(v*n)-0.5f,d=(float)Math.sqrt(dx*dx+dy*dy);
			boolean on=d<rad;
			h[0]=on?0.5f+(rad-d)/Math.max(1e-4f,rad)*0.4f:0.4f;
			return 0xff000000|(on?b:a);
		});
	}
	private static Picture camouflage(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale")));
		int[] cs={r.colour("color1"),r.colour("color2"),r.colour("color3"),r.colour("color4")}; long sd=r.seed;
		return fill(s,(u,v,h)->{
			float wu=u+(fbm(sd+5,u,v,period,2,0.5f)-0.5f)*0.15f,wv=v+(fbm(sd+6,u,v,period,2,0.5f)-0.5f)*0.15f;
			float n=fbm(sd,wu,wv,period,3,0.5f);
			int k=n<0.42f?0:n<0.5f?1:n<0.58f?2:3;
			h[0]=0.5f;
			return 0xff000000|cs[k];
		});
	}
	private static Picture stars(Recipe3D r,int s){
		float density=r.number("density"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			int ix=(int)(u*s),iy=(int)(v*s);
			float k=Recipe3D.hash(sd,ix,iy,7);
			float limit=1-density*0.01f;
			h[0]=0;
			if(k>limit){ float br=(k-limit)/(1-limit); return mixColour(a,b,0.4f+br*0.6f); }
			float glow=fbm(sd+1,u,v,4,4,0.5f);
			return mixColour(a,mixColour(a,0x302050,1)&0xffffff,clamp01((glow-0.5f)*1.5f));
		});
	}
	private static Picture cells(Recipe3D r,int s){
		int n=r.integer("cells"); float edge=r.number("edge"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		float[] cell=new float[3];
		return fill(s,(u,v,h)->{
			voronoi(sd,u,v,n,cell);
			float e=cell[1]-cell[0];
			if(e<edge){ h[0]=0.2f; return 0xff000000|b; }
			float tone=Recipe3D.hash(sd,(int)cell[2],3,4);
			h[0]=0.5f+tone*0.3f;
			return mixColour(a,b,tone*0.4f);
		});
	}
	private static Picture plain(Recipe3D r,int s){
		int period=Math.max(1,Math.round(r.number("scale"))),oct=r.integer("octaves"); float k=r.number("contrast"); int a=r.colour("color1"),b=r.colour("color2"); long sd=r.seed;
		return fill(s,(u,v,h)->{
			float n=fbm(sd,u,v,period,oct,0.5f);
			h[0]=n;
			return mixColour(a,b,(n-0.5f)*k+0.5f);
		});
	}

	// ================================================================== maps from the height

	/** A tangent-space normal map (glTF's: +X right, +Y up the picture, +Z out) of a height, wrapping at the edges */
	static int[] normalMap(float[] h,int size,float bump){
		int[] out=new int[size*size];
		float k=bump*size/64f;
		for(int y=0;y<size;y++)for(int x=0;x<size;x++){
			float l=h[y*size+wrap(x-1,size)],r=h[y*size+wrap(x+1,size)],u=h[wrap(y-1,size)*size+x],d=h[wrap(y+1,size)*size+x];
			float nx=-(r-l)*k,ny=(d-u)*k,nz=1;
			float len=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
			nx/=len; ny/=len; nz/=len;
			out[y*size+x]=rgb((nx*0.5f+0.5f)*255,(ny*0.5f+0.5f)*255,(nz*0.5f+0.5f)*255);
		}
		return out;
	}
	/** A roughness map (glTF's metallic-roughness: roughness in green, metallic in blue kept whole): the low places rougher,
	 *  the high ones smoother (worn), by bump */
	static int[] roughnessMap(float[] h,int size,float bump){
		int[] out=new int[size*size];
		for(int i=0;i<out.length;i++){ int g=cl((1-bump*0.6f*h[i])*255); out[i]=0xffff0000|g<<8|0xff; }
		return out;
	}
	/** An occlusion map (glTF's: in red): the low places a little darker */
	static int[] occlusionMap(float[] h,int size,float bump){
		int[] out=new int[size*size];
		for(int i=0;i<out.length;i++){ float o=1-bump*0.6f*(1-h[i]); int g=cl(o*255); out[i]=0xff000000|g<<16|g<<8|g; }
		return out;
	}
}
