import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * A scene built from a plan (3D-MODELER-SPEC-ja.md §10, version 2): HyperTalk's {@code build3D <JSON>} and MCP's
 * build_scene3d. The plan has the sky, then its layers in the order a scene is built - background, main, decor - so a later
 * thing can stand on, against or beside an earlier one, named as the plan named it:
 * <pre>
 * {"sky": "day sunheight 30" | {"preset": "day", "params": {…}, "seed": 3},
 *  "background": [{"name": "Ground", "preset": "ground/terrain", "params": {"size": 80}, "seed": 8}, …],
 *  "main":  [{"name": "House", "preset": "building/house", "place": {"on": "Ground", "at": [0, -6]}}, …],
 *  "decor": [{"name": "Road", "preset": "road/street", "path": [[-40, 5], [40, 5]]},
 *            {"scatter": "nature/tree", "count": 25, "on": "Ground", "within": [-40, -40, 40, -15], "spacing": 4, "seed": 4}]}
 * </pre>
 * Each thing: preset, params, seed, name, position [x,y,z], rotation [x,y,z], scale, place {on|against|beside|inside: name,
 * at: [x,z], side}, path [[x,z] or [x,y,z], …]. With replace, a thing whose name is already in the space is made again.
 * What cannot be done is listed in problems; the rest is built. The same plan always builds the same scene.
 */
final class Scene3DBuild {
	private Scene3DBuild(){}

	static final String[] LAYERS={"background","main","decor"};

	/**
	 * A figure's own keys (§5): animation (played looping), expression, handPose, lookAt [x,y,z], holds [{preset, params, at:
	 * bone}, …] (things in its hands); clothing: its clothes are the recipe's params (top, bottom, shoes, hat, glasses)
	 */
	private static void figure(ONode3D n,Map<?,?> m,String where,List<String> problems) throws xTalkException {
		boolean fig=Scene3DFigures.figure(n)!=null;
		for(String k:new String[]{"animation","expression","handPose","lookAt","holds"})
			if(m.get(k)!=null&&!fig){ problems.add(where+": "+k+" is a figure's (figure/human, figure/dog …)"); return; }
		if(m.get("clothing")!=null)problems.add(where+": clothing is in the figure's params (top, bottom, shoes, hat, glasses and their colours)");
		if(!fig)return;
		if(m.get("expression")!=null)n.setProperty("expression",str(m.get("expression")));
		if(m.get("handPose")!=null)n.setProperty("handpose",str(m.get("handPose")));
		float[] look=floats(m.get("lookAt"),3);
		if(look!=null)n.gaze=look;
		if(m.get("animation")!=null){ n.animationLooping=true; n.playAnimation(str(m.get("animation")),true); }
		if(m.get("holds") instanceof List<?> held)for(Object h:held){
			if(!(h instanceof Map<?,?> hm)||hm.get("preset")==null){ problems.add(where+": holds lists things: {\"preset\": \"prop/sword\", \"at\": \"rightHand\"}"); continue; }
			StringBuilder t=new StringBuilder(str(hm.get("preset")));
			boolean first=true;
			if(hm.get("params") instanceof Map<?,?> ps)for(Map.Entry<?,?> e:ps.entrySet()){ t.append(first?" ":", ").append(e.getKey()).append(' ').append(value(e.getValue())); first=false; }
			String at=hm.get("at")==null?"rightHand":str(hm.get("at"));
			if(!Scene3DFigures.hasBone(n,at)){ problems.add(where+": no bone "+at); continue; }
			if(Presets3D.recipe(t.toString(),null)==null){ problems.add(where+": no such preset "+hm.get("preset")); continue; }
			ONode3D thing=n.part().addNode(ONode3D.MODEL,hm.get("name")!=null?str(hm.get("name")):International.t(Scene3DPresets.label(Recipe3D.idOf(t.toString()))));
			Scene3DPresets.apply(thing,t.toString());
			thing.attachTo(n,at);
		}
	}

	static Map<String,Object> build(OCardBase owner,Object planObject,boolean replace) throws xTalkException {
		if(!(planObject instanceof Map<?,?> plan))throw new xTalkException("A 3D plan is a JSON object: sky, background, main, decor");
		Scene3DPart world=Scene3DWorld.of(owner,true);
		List<Object> made=new ArrayList<>();
		List<String> problems=new ArrayList<>();
		Map<String,ONode3D> named=new LinkedHashMap<>();
		for(ONode3D n:world.nodes)if(n.parentNode()==null&&!n.name.isEmpty())named.putIfAbsent(n.name.toLowerCase(java.util.Locale.ROOT),n);
		Object sky=plan.get("sky");
		if(sky!=null){
			try{ Scene3DWorld.setProperty(owner,"sky3d",recipeText(sky)); }
			catch(xTalkException e){ problems.add("sky: "+e.getMessage()); }
		}
		for(Object key:plan.keySet()){
			String k=String.valueOf(key);
			if(!k.equals("sky")&&!java.util.Arrays.asList(LAYERS).contains(k))problems.add(k+": not a part of a plan (sky, background, main, decor)");
		}
		for(String layer:LAYERS){
			Object list=plan.get(layer);
			if(list==null)continue;
			if(!(list instanceof List<?> items)){ problems.add(layer+": a list of things"); continue; }
			int index=0;
			for(Object item:items){
				index++;
				String where=layer+" "+index;
				if(!(item instanceof Map<?,?> m)){ problems.add(where+": a thing is an object"); continue; }
				try{
					if(m.get("scatter")!=null){ scatter(m,named,made,where,problems); continue; }
					ONode3D n=thing(world,m,named,replace,where,problems);
					if(n!=null)made.add(summary(owner,n));
				}catch(xTalkException|RuntimeException e){ problems.add(where+": "+e.getMessage()); }
			}
		}
		owner.changed=true;
		Map<String,Object> out=new LinkedHashMap<>();
		out.put("made",made);
		if(!problems.isEmpty())out.put("problems",problems);
		return out;
	}

	private static ONode3D thing(Scene3DPart world,Map<?,?> m,Map<String,ONode3D> named,boolean replace,String where,List<String> problems) throws xTalkException {
		String preset=str(m.get("preset"));
		if(preset==null)throw new xTalkException("a thing needs a preset (or scatter)");
		String name=str(m.get("name"));
		String key=name==null?null:name.toLowerCase(java.util.Locale.ROOT);
		if(key!=null&&named.containsKey(key)){
			if(!replace){ problems.add(where+": "+name+" is there already (replace makes it again)"); return null; }
			ONode3D old=named.remove(key);
			if(old.part()!=null)old.part().removeNode(old);
		}
		StringBuilder text=new StringBuilder(preset);
		boolean first=true;
		if(m.get("params") instanceof Map<?,?> ps)for(Map.Entry<?,?> e:ps.entrySet()){
			text.append(first?" ":", ").append(e.getKey()).append(' ').append(value(e.getValue())); first=false;
		}
		if(m.get("path") instanceof List<?> path){
			StringBuilder p=new StringBuilder();
			for(Object pt:path){ if(p.length()>0)p.append(';'); p.append(value(pt)); }
			text.append(first?" ":", ").append("path ").append(p); first=false;
		}
		if(m.get("seed")!=null)text.append(" seed ").append(Math.round(num(m.get("seed"))));
		List<String> recipeProblems=new ArrayList<>();
		if(Presets3D.recipe(text.toString(),recipeProblems)==null)throw new xTalkException("No such preset: {0}",preset);
		for(String rp:recipeProblems)problems.add(where+": "+rp);
		ONode3D n=world.addNode(ONode3D.MODEL,name!=null?name:International.t(Scene3DPresets.label(Recipe3D.idOf(preset))));
		try{
			float[] pos=floats(m.get("position"),3),rot=floats(m.get("rotation"),3);
			if(pos!=null)n.position=pos;
			if(rot!=null)n.rotation=Math3D.quatFromEuler(rot[0],rot[1],rot[2]);
			Object sc=m.get("scale");
			if(sc!=null){ float[] s=floats(sc,3); if(s!=null)n.scale=s; else{ float f=(float)num(sc); n.scale=new float[]{f,f,f}; } }
			Scene3DPresets.apply(n,text.toString());
			if(m.get("place") instanceof Map<?,?> pl)place(n,pl,named);
			figure(n,m,where,problems);
		}catch(xTalkException|RuntimeException e){ world.removeNode(n); throw e; }
		n.changed();
		if(key!=null)named.put(key,n); else named.putIfAbsent(n.name.toLowerCase(java.util.Locale.ROOT),n);
		return n;
	}

	private static void place(ONode3D n,Map<?,?> pl,Map<String,ONode3D> named) throws xTalkException {
		for(String how:new String[]{"on","against","beside","inside"}){
			Object to=pl.get(how);
			if(to==null)continue;
			ONode3D t=find(n,str(to),named);
			if(t==null)throw new xTalkException("No such thing to put it {0}: {1}",how,str(to));
			float[] at=floats(pl.get("at"),2);
			Scene3DPlace.place(n,how,t,at,str(pl.get("side")));
			return;
		}
		throw new xTalkException("place is on, against, beside or inside a thing");
	}

	private static void scatter(Map<?,?> m,Map<String,ONode3D> named,List<Object> made,String where,List<String> problems) throws xTalkException {
		String preset=str(m.get("scatter"));
		StringBuilder text=new StringBuilder(preset);
		boolean first=true;
		if(m.get("params") instanceof Map<?,?> ps)for(Map.Entry<?,?> e:ps.entrySet()){ text.append(first?" ":", ").append(e.getKey()).append(' ').append(value(e.getValue())); first=false; }
		String onName=str(m.get("on"));
		ONode3D on=onName==null?null:named.get(onName.toLowerCase(java.util.Locale.ROOT));
		if(on==null)throw new xTalkException("scatter needs on: the name of a ground or a thing made before");
		int count=m.get("count")==null?10:(int)Math.round(num(m.get("count")));
		float spacing=m.get("spacing")==null?1:(float)num(m.get("spacing"));
		long seed=m.get("seed")==null?1:Math.round(num(m.get("seed")));
		List<ONode3D> list=Scene3DPlace.scatter(text.toString(),count,on,floats(m.get("within"),4),spacing,seed);
		if(list.size()<count)problems.add(where+": room for "+list.size()+" of "+count);
		OCardBase owner=on.part()!=null&&on.part().shape.parent instanceof OCardBase cb?cb:null;
		for(ONode3D n:list){ made.add(summary(owner,n)); named.putIfAbsent(n.name.toLowerCase(java.util.Locale.ROOT),n); }
	}

	/** A thing the plan named (or a part of one: "North Wall" of a room made before), or one already in the space */
	private static ONode3D find(ONode3D from,String name,Map<String,ONode3D> named){
		if(name==null)return null;
		ONode3D n=named.get(name.toLowerCase(java.util.Locale.ROOT));
		if(n!=null)return n;
		Scene3DPart p=from.part();
		if(p!=null)for(ONode3D o:p.nodes)if(o!=from&&o.name.equalsIgnoreCase(name))return o;
		return null;
	}

	private static Map<String,Object> summary(OCardBase owner,ONode3D n){
		Map<String,Object> m=new LinkedHashMap<>();
		m.put("key",(owner instanceof OBackground?"bg:":"card:")+(owner==null?0:owner.id)+":node3D:"+n.id);
		m.put("id",n.id); m.put("name",n.name);
		if(!n.recipe.isEmpty())m.put("recipe",n.recipe);
		float[] b=Scene3DPresets.worldBounds(n);
		if(b!=null){ List<Object> bl=new ArrayList<>(); for(float f:b)bl.add(Math.round(f*1000)/1000.0); m.put("bounds",bl); }
		return m;
	}

	/** A sky or a thing's recipe from a plan's value: its text, or {"preset", "params", "seed"} */
	private static String recipeText(Object v){
		if(!(v instanceof Map<?,?> m))return String.valueOf(v);
		StringBuilder t=new StringBuilder(String.valueOf(m.get("preset")));
		boolean first=true;
		if(m.get("params") instanceof Map<?,?> ps)for(Map.Entry<?,?> e:ps.entrySet()){ t.append(first?" ":", ").append(e.getKey()).append(' ').append(value(e.getValue())); first=false; }
		if(m.get("seed")!=null)t.append(" seed ").append(Math.round(num(m.get("seed"))));
		return t.toString();
	}
	/** A value as a recipe writes it: lists as x,y,z */
	private static String value(Object v){
		if(v instanceof List<?> l){ StringBuilder b=new StringBuilder(); for(Object o:l){ if(b.length()>0)b.append(','); b.append(value(o)); } return b.toString(); }
		String s=String.valueOf(v);
		if(s.endsWith(".0")&&s.matches("-?\\d+\\.0"))s=s.substring(0,s.length()-2);
		return s;
	}
	private static String str(Object v){ return v==null?null:String.valueOf(v); }
	private static double num(Object v){ try{ return Double.parseDouble(String.valueOf(v).trim()); }catch(NumberFormatException e){ return 0; } }
	private static float[] floats(Object v,int count){
		if(v instanceof List<?> l&&l.size()==count){ float[] f=new float[count]; for(int i=0;i<count;i++)f[i]=(float)num(l.get(i)); return f; }
		if(v instanceof String s){ float[] f=ONode3D.numbers(s); return f!=null&&f.length==count?f:null; }
		return null;
	}
}
