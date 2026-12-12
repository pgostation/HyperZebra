import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The sky of a 3D space (3D-MODELER-SPEC-ja.md §3.1): the card's `sky3D`. A sky is a picture all round (equirectangular, as
 * the sky sphere's texture coordinates run: Primitives3D.sphere), drawn behind everything and moving only with the way the
 * camera looks. Kinds:
 * <ul>
 * <li>{@code color r,g,b}; {@code gradient top r,g,b, horizon r,g,b, bottom r,g,b}</li>
 * <li>{@code day sunheight 35, sunangle 120, haze 0.3, clouds 0.4 seed n}: a day sky (HyperZebra's own simple formulas). A low
 * sun gives a sunset, below the horizon the night.</li>
 * <li>{@code night stars 0.6, moonheight 30, moonangle 200, milkyway 0.3 seed n}; {@code space stars 0.8, nebula 0.4 seed n}</li>
 * <li>{@code image <picture of the stack>}: an equirectangular picture</li>
 * </ul>
 * The day kinds give the sun's way and colour too (sunLight3D follows them) and a colour for the ambient light and the fog.
 * Angles: sunangle 0 = north (-Z), 90 = east (+X); sunheight above the horizon in degrees.
 */
final class Sky3D {
	private Sky3D(){}

	static final int DEFAULT_HEIGHT=512;

	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,""); }
	private static final Map<String,Recipe3D.Kind> KINDS=new LinkedHashMap<>();
	private static void add(Recipe3D.Kind k){ KINDS.put(k.id,k); }
	static {
		add(new Recipe3D.Kind("color",1,Recipe3D.Param.colour("color",0x87B4E6)));
		add(new Recipe3D.Kind("gradient",1,Recipe3D.Param.colour("top",0x3C78D2),Recipe3D.Param.colour("horizon",0xCFE4F4),Recipe3D.Param.colour("bottom",0x6E6A64)));
		add(new Recipe3D.Kind("day",1,n("sunheight",-30,90,40),n("sunangle",-360,360,135),n("haze",0,1,0.3f),n("clouds",0,1,0.35f),n("cloudscale",1,16,4),
			Recipe3D.Param.colour("ground",0x5A5852),Recipe3D.Param.integer("resolution",64,2048,DEFAULT_HEIGHT)));
		add(new Recipe3D.Kind("night",1,n("stars",0,1,0.6f),n("moonheight",-90,90,30),n("moonangle",-360,360,200),n("milkyway",0,1,0.3f),
			Recipe3D.Param.integer("resolution",64,2048,DEFAULT_HEIGHT)));
		add(new Recipe3D.Kind("space",1,n("stars",0,1,0.8f),n("nebula",0,1,0.4f),Recipe3D.Param.colour("nebulacolor",0x6040A0),Recipe3D.Param.integer("resolution",64,2048,DEFAULT_HEIGHT)));
	}
	/** Skies by name, for the shelf and the card's info (§3.1): English name, sky3D value; the last ("Indoors") has none */
	static final String[][] LOOKS={
		{"Clear Day","day sunheight 45, sunangle 135, haze 0.2, clouds 0.15"},
		{"Cloudy","day sunheight 40, sunangle 135, haze 0.6, clouds 0.85, cloudscale 3"},
		{"Sunset","day sunheight 4, sunangle 250, haze 0.4, clouds 0.35"},
		{"Night","night stars 0.6, moonheight 35, moonangle 200, milkyway 0.35"},
		{"Starry Sky","night stars 1, moonheight -20, milkyway 0.8"},
		{"Outer Space","space stars 0.9, nebula 0.5"},
		{"Indoors","none"}};

	/** The kinds a script names ("image" too, which takes a picture) */
	static List<String> kinds(){ java.util.ArrayList<String> k=new java.util.ArrayList<>(KINDS.keySet()); k.add("image"); return k; }
	static Recipe3D.Kind kind(String id){ return KINDS.get(id); }
	static Recipe3D recipe(String text,List<String> problems){ return Recipe3D.parse(text,Sky3D::kind,problems); }

	/** A made sky: its picture (width = 2 × height) and what it tells the lights */
	static final class Made {
		final int width,height; final int[] argb;
		/** the way to the sun (unit, world), or null: no sun to follow; its colour (linear) and strength */
		float[] sunToward; float[] sunColor; float sunIntensity;
		/** sRGB colours for the ambient light and the fog (0xRRGGBB) */
		int ambient,fog;
		Made(int w,int h,int[] argb){ this.width=w; this.height=h; this.argb=argb; }
	}

	private static final Map<String,Made> CACHE=java.util.Collections.synchronizedMap(new LinkedHashMap<String,Made>(8,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Made> e){ return size()>8; }
	});

	/** The sky of a recipe (made once while it is used) */
	static Made made(Recipe3D r){
		String key=r.canonical();
		Made m=CACHE.get(key);
		if(m==null){ m=make(r); CACHE.put(key,m); }
		return m;
	}
	/** A sky from an equirectangular picture (its middle the north, east to the right as a panorama shows it) */
	static Made fromPicture(int pw,int ph,int[] px){
		int h=Math.max(16,Math.min(1024,ph)),w=h*2;
		int[] out=new int[w*h];
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			// (seen from inside the sphere: its u runs west, a panorama's east)
			int sx=Math.min(pw-1,Math.max(0,(int)((1-(x+0.5f)/w)*pw))),sy=Math.min(ph-1,(int)((y+0.5f)/h*ph));
			out[y*w+x]=px[sy*pw+sx]|0xff000000;
		}
		Made m=new Made(w,h,out);
		m.ambient=average(out,w,h,0,h/2); m.fog=average(out,w,h,h/2-h/16,h/2);
		return m;
	}

	/** The direction of a pixel's middle (as Primitives3D.sphere's texture coordinates run) */
	static void direction(float u,float v,float[] out){
		double th=2*Math.PI*u,ph=Math.PI*v;
		out[0]=(float)(Math.sin(ph)*Math.sin(th)); out[1]=(float)Math.cos(ph); out[2]=(float)(Math.sin(ph)*Math.cos(th));
	}
	/** The way toward a height above the horizon and an angle round from the north (degrees) */
	static float[] toward(float height,float angle){
		double e=Math.toRadians(height),a=Math.toRadians(angle);
		return new float[]{(float)(Math.sin(a)*Math.cos(e)),(float)Math.sin(e),(float)(-Math.cos(a)*Math.cos(e))};
	}

	private static Made make(Recipe3D r){
		String id=r.kind.id;
		if(id.equals("color")||id.equals("gradient")){
			int h=128,w=256; int[] px=new int[w*h];
			int top=id.equals("color")?r.colour("color"):r.colour("top"),hor=id.equals("color")?top:r.colour("horizon"),bot=id.equals("color")?top:r.colour("bottom");
			for(int y=0;y<h;y++){
				float v=(y+0.5f)/h,dy=(float)Math.cos(Math.PI*v);
				int c=dy>=0?NoiseTexture.mixColour(hor,top,(float)Math.pow(dy,0.6)):NoiseTexture.mixColour(hor,bot,(float)Math.pow(-dy,0.4));
				for(int x=0;x<w;x++)px[y*w+x]=c;
			}
			Made m=new Made(w,h,px);
			m.ambient=NoiseTexture.mixColour(top,hor,0.5f)&0xffffff; m.fog=hor;
			return m;
		}
		int h=Math.max(64,Math.min(2048,r.integer("resolution"))),w=h*2;
		int[] px=new int[w*h];
		float[] d=new float[3];
		long seed=r.seed;
		switch(id){
			case "day":{
				float sh=r.number("sunheight"),haze=r.number("haze"),clouds=r.number("clouds");
				int cloudPeriod=Math.max(1,Math.round(r.number("cloudscale")));
				int ground=r.colour("ground");
				float[] sun=toward(sh,r.number("sunangle"));
				float low=1-clamp01(sh/25f);           // 1 near the horizon: sunset colours
				float night=clamp01(-sh/10f);          // the sun gone down
				int zenith=NoiseTexture.mixColour(NoiseTexture.mixColour(0x2A64C8,0x2C3C78,low*0.7f)&0xffffff,0x070A18,night)&0xffffff;
				int horizon=NoiseTexture.mixColour(NoiseTexture.mixColour(0xB8D4EE,0xF6A15C,low*0.85f)&0xffffff,0x182030,night)&0xffffff;
				horizon=NoiseTexture.mixColour(horizon,0xE8ECF0,haze*0.5f*(1-night))&0xffffff;
				int sunColour=NoiseTexture.mixColour(0xFFF6E0,0xFF8A3C,low)&0xffffff;
				for(int y=0;y<h;y++)for(int x=0;x<w;x++){
					direction((x+0.5f)/w,(y+0.5f)/h,d);
					int c;
					if(d[1]>=0){
						float t=(float)Math.pow(d[1],0.45+haze*0.5);
						c=NoiseTexture.mixColour(horizon,zenith,t)&0xffffff;
						float cs=d[0]*sun[0]+d[1]*sun[1]+d[2]*sun[2];
						if(cs>0){
							// the glow round the sun (wide when it is low), then the sun itself
							float glow=(float)(Math.pow(cs,8)*(0.25f+0.5f*low)+Math.pow(cs,64)*0.6f);
							c=NoiseTexture.mixColour(c,sunColour,glow*(1-night))&0xffffff;
						}
						if(clouds>0&&d[1]>0.02f){
							// clouds on a plane above: their texture seen at d / d.y
							float cu=d[0]/d[1]*0.15f,cv=d[2]/d[1]*0.15f;
							float n=NoiseTexture.fbm(seed,fract(cu),fract(cv),cloudPeriod,5,0.5f);
							float cover=clamp01((n-(0.75f-clouds*0.45f))*4)*clamp01(d[1]*6);
							int lit=NoiseTexture.mixColour(0xFFFFFF,sunColour,low*0.6f)&0xffffff;
							int shade=NoiseTexture.mixColour(lit,0x8A93A0,clamp01((n-0.5f)*1.5f))&0xffffff;
							c=NoiseTexture.mixColour(c,NoiseTexture.mixColour(shade,0x10141C,night)&0xffffff,cover*0.95f)&0xffffff;
						}
						if(night>0){ float st=star(seed,x,y,w,h,d,0.5f); if(st>0)c=NoiseTexture.mixColour(c,0xFFFFFF,st*night)&0xffffff; }
						if(cs>0.99995f&&sh>-1)c=sunColour;
					}else{
						int g=NoiseTexture.mixColour(horizon,ground,clamp01(-d[1]*8))&0xffffff;
						c=NoiseTexture.mixColour(g,0x05060A,night*0.8f)&0xffffff;
					}
					px[y*w+x]=0xff000000|c;
				}
				Made m=new Made(w,h,px);
				if(sh>-6){
					m.sunToward=sun;
					float k=clamp01((sh+6)/12f);
					m.sunColor=new float[]{lin(sunColour>>16),lin(sunColour>>8),lin(sunColour)};
					m.sunIntensity=k;
				}
				m.ambient=NoiseTexture.mixColour(zenith,horizon,0.5f)&0xffffff;
				m.fog=horizon;
				return m;
			}
			case "night":{
				float stars=r.number("stars"),mw=r.number("milkyway");
				float[] moon=toward(r.number("moonheight"),r.number("moonangle"));
				float[] band=unit(new float[]{0.3f,0.6f,0.74f}); // the milky way's great circle round this axis
				for(int y=0;y<h;y++)for(int x=0;x<w;x++){
					direction((x+0.5f)/w,(y+0.5f)/h,d);
					int c=NoiseTexture.mixColour(0x0C1428,0x03050C,clamp01(d[1]*1.5f))&0xffffff;
					if(d[1]<0)c=NoiseTexture.mixColour(0x0C1428,0x020306,clamp01(-d[1]*8))&0xffffff;
					else{
						float off=Math.abs(d[0]*band[0]+d[1]*band[1]+d[2]*band[2]);
						if(mw>0){
							float n=NoiseTexture.fbm(seed+3,(x+0.5f)/w,(y+0.5f)/h,8,4,0.55f);
							float k=clamp01(1-off*6)*mw*(0.4f+n*0.8f);
							c=NoiseTexture.mixColour(c,0x6A7090,k*0.6f)&0xffffff;
						}
						float st=star(seed,x,y,w,h,d,stars);
						if(st>0)c=NoiseTexture.mixColour(c,0xFFFFFF,st)&0xffffff;
						float cm=d[0]*moon[0]+d[1]*moon[1]+d[2]*moon[2];
						if(cm>0.9997f)c=0xF0F0E6;
						else if(cm>0.99f)c=NoiseTexture.mixColour(c,0x3A4260,(cm-0.99f)/0.0097f*0.5f)&0xffffff;
					}
					px[y*w+x]=0xff000000|c;
				}
				Made m=new Made(w,h,px);
				if(moon[1]>0){ m.sunToward=moon; m.sunColor=new float[]{0.35f,0.4f,0.55f}; m.sunIntensity=0.25f; }
				m.ambient=0x101828; m.fog=0x0C1428;
				return m;
			}
			default:{ // space
				float stars=r.number("stars"),neb=r.number("nebula"); int nc=r.colour("nebulacolor");
				for(int y=0;y<h;y++)for(int x=0;x<w;x++){
					direction((x+0.5f)/w,(y+0.5f)/h,d);
					int c=0x020208;
					if(neb>0){
						float n=NoiseTexture.fbm(seed+5,(x+0.5f)/w,(y+0.5f)/h,4,5,0.55f);
						float m2=NoiseTexture.fbm(seed+6,(x+0.5f)/w,(y+0.5f)/h,8,3,0.5f);
						float k=clamp01((n-0.45f)*2.5f)*neb;
						c=NoiseTexture.mixColour(c,NoiseTexture.mixColour(nc,0x2050A0,m2)&0xffffff,k)&0xffffff;
					}
					float st=star(seed,x,y,w,h,d,stars);
					if(st>0)c=NoiseTexture.mixColour(c,0xFFFFFF,st)&0xffffff;
					px[y*w+x]=0xff000000|c;
				}
				Made m=new Made(w,h,px);
				m.ambient=0x080810; m.fog=0x020208;
				return m;
			}
		}
	}

	/** How bright a star is at a pixel (0: none): fewer toward the poles, where a pixel covers less of the sky */
	private static float star(long seed,int x,int y,int w,int h,float[] d,float density){
		float k=Recipe3D.hash(seed,x,y,13);
		float area=(float)Math.sin(Math.PI*(y+0.5f)/h);
		float limit=1-density*0.004f*area*(512f/h)*(512f/h);
		if(k<=limit)return 0;
		return 0.35f+0.65f*(k-limit)/Math.max(1e-6f,1-limit);
	}
	private static int average(int[] px,int w,int h,int y0,int y1){
		long r=0,g=0,b=0,c=0;
		for(int y=Math.max(0,y0);y<Math.min(h,y1);y+=2)for(int x=0;x<w;x+=4){ int p=px[y*w+x]; r+=p>>16&255; g+=p>>8&255; b+=p&255; c++; }
		if(c==0)return 0x808080;
		return (int)(r/c)<<16|(int)(g/c)<<8|(int)(b/c);
	}
	private static float[] unit(float[] v){ float l=(float)Math.sqrt(v[0]*v[0]+v[1]*v[1]+v[2]*v[2]); return new float[]{v[0]/l,v[1]/l,v[2]/l}; }
	private static float clamp01(float v){ return v<0?0:v>1?1:v; }
	private static float fract(float v){ return v-(float)Math.floor(v); }
	private static float lin(int c){ return Shading3D.SRGB_TO_LINEAR[c&255]; }

	private static Render3DScene.Mesh SPHERE;
	/** The sky's sphere (radius 1; the scene scales it): its inside is what shows */
	static synchronized Render3DScene.Mesh sphere(){
		if(SPHERE==null)SPHERE=Primitives3D.sphere(1,64,32);
		return SPHERE;
	}
}
