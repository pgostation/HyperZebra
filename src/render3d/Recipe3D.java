import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A recipe (3D-MODELER-SPEC-ja.md §2): what a preset makes from - its id and version, its parameters and a seed - written
 * {@code id@version name value, name value … [seed n]}. Only the recipe is saved; the shape or picture is made from it again
 * (M1), always the same for the same recipe (M2). Parameters left out take the preset's defaults; values out of range are
 * brought into it, not refused (a script's or an AI's rough value still makes something). {@link #canonical} writes every
 * parameter in the preset's order, the form saved and read back.
 * <p>
 * A colour is {@code r,g,b} (sRGB 0-255): the commas inside it are told from the ones between parameters by the names, so
 * {@code color1 150,100,60, color2 90,55,30} reads as two colours.
 */
final class Recipe3D {
	static final int NUMBER=0,INTEGER=1,CHOICE=2,COLOUR=3,BOOLEAN=4,POINTS=5,CONTOURS=6,DATA=7;

	/** One parameter of a preset */
	static final class Param {
		final String name;
		final int kind;
		final float min,max,def;
		final String[] choices;
		final int defColour;
		final String unit;
		/** a points or contours parameter's default (null: none) */
		String defaultValue;
		private Param(String name,int kind,float min,float max,float def,String[] choices,int defColour,String unit){
			this.name=name; this.kind=kind; this.min=min; this.max=max; this.def=def; this.choices=choices; this.defColour=defColour; this.unit=unit;
		}
		static Param number(String name,float min,float max,float def,String unit){ return new Param(name,NUMBER,min,max,def,null,0,unit); }
		static Param integer(String name,int min,int max,int def){ return new Param(name,INTEGER,min,max,def,null,0,""); }
		static Param choice(String name,String... choices){ return new Param(name,CHOICE,0,choices.length-1,0,choices,0,""); }
		static Param colour(String name,int rgb){ return new Param(name,COLOUR,0,0,0,null,rgb&0xffffff,""); }
		static Param flag(String name,boolean def){ return new Param(name,BOOLEAN,0,1,def?1:0,null,0,""); }
		/** points x,y,z (or x,z: the ground's height there, filled in when the recipe is set) separated by semicolons; a path */
		static Param points(String name){ return new Param(name,POINTS,0,0,0,null,0,"m"); }
		/** closed outlines of points x,y (metres) separated by |, the points by ; (an extruded shape and its holes) */
		static Param contours(String name){ return new Param(name,CONTOURS,0,0,0,null,0,"m"); }
		/** bytes in base64 (a height map's samples) */
		static Param data(String name){ return new Param(name,DATA,0,0,0,null,0,""); }
		/** The default as a recipe writes it */
		String defaultText(){ if(defaultValue!=null)return defaultValue; return text(kind==COLOUR?defColour:def,kind==CHOICE?choices[0]:null); }
		private String text(float v,String choice){
			switch(kind){
				case CHOICE: return choice;
				case COLOUR:{ int c=(int)v; return (c>>16&255)+","+(c>>8&255)+","+(c&255); }
				case BOOLEAN: return v!=0?"true":"false";
				case POINTS: case CONTOURS: case DATA: return "";
				case INTEGER: return Integer.toString(Math.round(v));
				default: return num(v);
			}
		}
		/** A value brought to this parameter's form: in range, a known choice, a whole number…; null when it cannot be one */
		String fit(String value){
			String v=value.trim();
			switch(kind){
				case CHOICE:
					for(String c:choices)if(c.equalsIgnoreCase(v))return c;
					return null;
				case BOOLEAN:
					if(v.equalsIgnoreCase("true")||v.equalsIgnoreCase("yes")||v.equals("1"))return "true";
					if(v.equalsIgnoreCase("false")||v.equalsIgnoreCase("no")||v.equals("0"))return "false";
					return null;
				case POINTS:{
					if(v.isEmpty())return "";
					StringBuilder b=new StringBuilder();
					int count=0;
					for(String g:v.split(";")){
						if(g.isBlank())continue;
						String[] p=g.trim().split("\\s*,\\s*|\\s+");
						if(p.length!=2&&p.length!=3)return null;
						if(++count>MAX_POINTS)break;
						if(b.length()>0)b.append(';');
						for(int i=0;i<p.length;i++){ Double d=parse(p[i]); if(d==null)return null; if(i>0)b.append(','); b.append(num((float)Math.max(-100000,Math.min(100000,d)))); }
					}
					return b.toString();
				}
				case CONTOURS:{
					if(v.isEmpty())return "";
					StringBuilder b=new StringBuilder();
					int total=0;
					for(String c:v.split("\\|")){
						StringBuilder one=new StringBuilder();
						int count=0;
						for(String g:c.split(";")){
							if(g.isBlank())continue;
							String[] p=g.trim().split("\\s*,\\s*|\\s+");
							if(p.length!=2)return null;
							Double x=parse(p[0]),y=parse(p[1]);
							if(x==null||y==null)return null;
							if(++total>MAX_CONTOUR_POINTS)break;
							if(one.length()>0)one.append(';');
							one.append(num((float)Math.max(-100000,Math.min(100000,x)))).append(',').append(num((float)Math.max(-100000,Math.min(100000,y))));
							count++;
						}
						if(count<3)continue;
						if(b.length()>0)b.append('|');
						b.append(one);
					}
					return b.toString();
				}
				case DATA:{
					if(v.length()>MAX_DATA)return null;
					for(int i=0;i<v.length();i++){ char c=v.charAt(i); if(!(c>='A'&&c<='Z'||c>='a'&&c<='z'||c>='0'&&c<='9'||c=='+'||c=='/'||c=='='))return null; }
					try{ java.util.Base64.getDecoder().decode(v); }catch(IllegalArgumentException e){ return null; }
					return v;
				}
				case COLOUR:{
					String[] p=v.split("\\s*,\\s*|\\s+");
					if(p.length!=3)return null;
					int[] c=new int[3];
					for(int i=0;i<3;i++){ Double d=parse(p[i]); if(d==null)return null; c[i]=(int)Math.max(0,Math.min(255,Math.round(d))); }
					return c[0]+","+c[1]+","+c[2];
				}
				default:{
					Double d=parse(v);
					if(d==null)return null;
					double f=Math.max(min,Math.min(max,d));
					return kind==INTEGER?Long.toString(Math.round(f)):num((float)f);
				}
			}
		}
	}

	/** What a preset is: its id, its newest version and its parameters in order */
	static final class Kind {
		final String id;
		final int version;
		final List<Param> params;
		Kind(String id,int version,Param... params){ this.id=id; this.version=version; this.params=List.of(params); }
		Param param(String name){
			for(Param p:params)if(p.name.equalsIgnoreCase(name))return p;
			return null;
		}
	}

	final Kind kind;
	final int version;
	final long seed;
	private final Map<String,String> values;

	private Recipe3D(Kind kind,int version,long seed,Map<String,String> values){ this.kind=kind; this.version=version; this.seed=seed; this.values=values; }

	/** A recipe of a kind with its defaults */
	static Recipe3D defaults(Kind kind){ return read(kind,"",kind.version); }

	/** The id at the front of a recipe's text ("room/box" of "room/box@1 width 4"), lower case */
	static String idOf(String text){
		String t=text.trim();
		int end=0;
		while(end<t.length()&&!Character.isWhitespace(t.charAt(end))&&t.charAt(end)!='@'&&t.charAt(end)!=',')end++;
		return t.substring(0,end).toLowerCase(Locale.ROOT);
	}

	/**
	 * Reads a recipe's text for a kind found from its id (the caller's lookup). Parameters it does not know, or values that
	 * cannot be one, are left out (their defaults then) and listed in {@code problems} when it is given.
	 */
	static Recipe3D parse(String text,java.util.function.Function<String,Kind> kinds,List<String> problems){
		String t=text.trim();
		Kind kind=kinds.apply(idOf(t));
		if(kind==null)return null;
		String rest=t.substring(Math.min(t.length(),idOf(t).length()));
		int version=kind.version;
		if(rest.startsWith("@")){
			int e=1;
			while(e<rest.length()&&Character.isDigit(rest.charAt(e)))e++;
			if(e>1){
				try{ version=Math.max(1,Math.min(kind.version,Integer.parseInt(rest.substring(1,e)))); }catch(NumberFormatException ex){ version=kind.version; }
			}
			rest=rest.substring(e);
		}
		return read(kind,rest,version,problems);
	}
	private static Recipe3D read(Kind kind,String rest,int version){ return read(kind,rest,version,null); }
	private static Recipe3D read(Kind kind,String rest,int version,List<String> problems){
		long seed=1;
		String body=rest.trim();
		java.util.regex.Matcher m=SEED.matcher(body);
		if(m.find()){
			try{ seed=Long.parseLong(m.group(1)); }catch(NumberFormatException e){ seed=1; }
			body=body.substring(0,m.start()).trim();
		}
		if(body.startsWith(","))body=body.substring(1).trim();
		Map<String,String> given=new LinkedHashMap<>();
		// items between commas; an item that does not start with a parameter's name goes on with the one before (a colour)
		List<String> items=new ArrayList<>();
		for(String piece:body.isEmpty()?new String[0]:body.split(",")){
			String p=piece.trim();
			String first=p.split("\\s+",2)[0];
			if(!items.isEmpty()&&(p.isEmpty()||kind.param(first)==null&&startsNumber(p)))items.set(items.size()-1,items.get(items.size()-1)+","+p);
			else items.add(p);
		}
		for(String item:items){
			if(item.isEmpty())continue;
			String[] nv=item.split("\\s+",2);
			Param p=kind.param(nv[0]);
			if(p==null){ if(problems!=null)problems.add("No parameter "+nv[0]+" in "+kind.id); continue; }
			String v=nv.length>1?p.fit(nv[1]):p.kind==BOOLEAN?"true":p.kind==POINTS||p.kind==CONTOURS||p.kind==DATA?"":null;
			if(v==null){ if(problems!=null)problems.add(p.name+" cannot be "+(nv.length>1?nv[1]:"empty")); continue; }
			given.put(p.name,v);
		}
		Map<String,String> values=new LinkedHashMap<>();
		for(Param p:kind.params)values.put(p.name,given.getOrDefault(p.name,p.defaultText()));
		return new Recipe3D(kind,version,seed,values);
	}
	private static final java.util.regex.Pattern SEED=java.util.regex.Pattern.compile("(?i)(?:^|[\\s,])seed\\s+(-?\\d+)\\s*$");
	private static boolean startsNumber(String s){ char c=s.isEmpty()?' ':s.charAt(0); return Character.isDigit(c)||c=='-'||c=='.'||c=='+'; }

	/** The same recipe with some values changed (name → value; null values left as they are) */
	Recipe3D with(Map<String,String> changes,Long newSeed){
		Map<String,String> v=new LinkedHashMap<>(values);
		if(changes!=null)for(Map.Entry<String,String> e:changes.entrySet()){
			Param p=kind.param(e.getKey());
			if(p==null||e.getValue()==null)continue;
			String f=p.fit(e.getValue());
			if(f!=null)v.put(p.name,f);
		}
		return new Recipe3D(kind,version,newSeed!=null?newSeed:seed,v);
	}

	/** Every parameter, in the preset's order, then the seed: the form saved */
	String canonical(){
		StringBuilder b=new StringBuilder(kind.id).append('@').append(version);
		boolean first=true;
		for(Map.Entry<String,String> e:values.entrySet()){
			b.append(first?" ":", ").append(e.getKey()).append(' ').append(e.getValue());
			first=false;
		}
		b.append(" seed ").append(seed);
		return b.toString();
	}
	@Override public String toString(){ return canonical(); }

	/** the most points a path takes */
	static final int MAX_POINTS=2000;
	/** a points parameter: each point x,y,z (x,z ones at y = 0) */
	float[][] points(String name){
		String t=text(name);
		if(t.isEmpty())return new float[0][];
		String[] g=t.split(";");
		float[][] out=new float[g.length][];
		for(int i=0;i<g.length;i++){
			String[] p=g[i].split(",");
			float a=Float.parseFloat(p[0]),b=Float.parseFloat(p[1]);
			out[i]=p.length==3?new float[]{a,b,Float.parseFloat(p[2])}:new float[]{a,0,b};
		}
		return out;
	}
	/** the most points of all the outlines of a contours parameter, and the longest data parameter (characters) */
	static final int MAX_CONTOUR_POINTS=8000,MAX_DATA=120000;
	/** a contours parameter: each outline's points x,y */
	float[][][] contours(String name){
		String t=text(name);
		if(t.isEmpty())return new float[0][][];
		String[] c=t.split("\\|");
		float[][][] out=new float[c.length][][];
		for(int k=0;k<c.length;k++){
			String[] g=c[k].split(";");
			out[k]=new float[g.length][];
			for(int i=0;i<g.length;i++){ String[] p=g[i].split(","); out[k][i]=new float[]{Float.parseFloat(p[0]),Float.parseFloat(p[1])}; }
		}
		return out;
	}
	/** a data parameter's bytes */
	byte[] data(String name){ return java.util.Base64.getDecoder().decode(text(name)); }
	/** whether a points parameter has points without a height (x,z) */
	boolean flatPoints(String name){
		for(String g:text(name).split(";"))if(!g.isEmpty()&&g.split(",").length==2)return true;
		return false;
	}

	String text(String name){ return values.get(kind.param(name).name); }
	float number(String name){ Double d=parse(text(name)); return d==null?0:(float)(double)d; }
	int integer(String name){ return Math.round(number(name)); }
	boolean flag(String name){ return "true".equals(text(name)); }
	/** A colour parameter, 0xRRGGBB */
	int colour(String name){
		String[] p=text(name).split(",");
		return Integer.parseInt(p[0])<<16|Integer.parseInt(p[1])<<8|Integer.parseInt(p[2]);
	}
	boolean is(String name,String choice){ return text(name).equalsIgnoreCase(choice); }

	static Double parse(String s){
		try{ double d=Double.parseDouble(s.trim()); return Double.isFinite(d)?d:null; }catch(NumberFormatException e){ return null; }
	}
	static String num(float v){
		if(v==Math.rint(v)&&Math.abs(v)<1e9)return Long.toString((long)v);
		String s=Float.toString(v);
		if(s.contains("E"))return new java.math.BigDecimal(s).stripTrailingZeros().toPlainString();
		return s;
	}

	// ================================================================== numbers that come out the same everywhere (M2)

	/** A 64-bit mix (SplitMix64's finaliser): the same bits from the same input on every machine */
	static long mix(long z){
		z=(z^(z>>>30))*0xbf58476d1ce4e5b9L;
		z=(z^(z>>>27))*0x94d049bb133111ebL;
		return z^(z>>>31);
	}
	/** 0 ≤ value < 1 from a seed and up to three whole numbers */
	static float hash(long seed,int a,int b,int c){
		long h=mix(seed*0x9e3779b97f4a7c15L+a*0x632be59bd9b4e019L+b*0x85157af5L*31+c*0xd6e8feb86659fd93L);
		return (h>>>40)/(float)(1L<<24);
	}
	/** A small seeded random source (SplitMix64) */
	static final class Rng {
		private long state;
		Rng(long seed){ state=seed*0x9e3779b97f4a7c15L+0x1234567L; }
		long next(){ state+=0x9e3779b97f4a7c15L; return mix(state); }
		/** 0 ≤ value < 1 */
		float nextFloat(){ return (next()>>>40)/(float)(1L<<24); }
		float range(float lo,float hi){ return lo+(hi-lo)*nextFloat(); }
		int nextInt(int n){ return (int)((next()>>>33)%Math.max(1,n)); }
	}
}
