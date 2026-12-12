import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.TreeSet;

/**
 * Godot's and Unity's particle systems as emitter3D nodes (PARTICLE-3D-SPEC-ja.md §9, stage 4). What maps to the emitter's
 * settings is taken (how many a second, life, speed, the emit shape, gravity, colour and size from start to end, the
 * picture and its flipbook, blend, space, collisions, the sub-emitter at a hit); what does not (curves, trails, the other
 * sub-emitter kinds, the engines' own collision shapes) is set to a near value and named in the import's report.
 */
final class EngineParticles {
	private EngineParticles(){}

	/** The settings to give an emitter, in order, and what was only near */
	static final class Made {
		final Map<String,String> set=new LinkedHashMap<>();
		final TreeSet<String> near=new TreeSet<>();
		boolean emitting=true;
		void put(String k,String v){ set.put(k,v); }
	}

	/** An emitter3D node with those settings (a setting it refuses is named as near); the report says what was near */
	static ONode3D make(EngineAssetImport.Run run,String path,String name,Made md,ONode3D up) throws xTalkException {
		ONode3D n=run.world.addNode(ONode3D.EMITTER,name);
		if(up!=null)n.parentId=up.id;
		Emitter3D em=n.emitter;
		for(Map.Entry<String,String> e:md.set.entrySet()){
			try{ em.setProperty(e.getKey().toLowerCase(java.util.Locale.ROOT),e.getValue()); }
			catch(xTalkException x){ md.near.add(e.getKey()); }
		}
		if(!md.emitting)synchronized(em){ em.emitting=false; }
		if(!md.near.isEmpty())run.rep.notes.add(International.t("{0}: the particles of {1} have near values for: {2}",path,name,String.join(", ",md.near)));
		return n;
	}

	static String num(double v){ return GodotText.num(Math.round(v*10000)/10000.0); }
	static String range(double a,double b){ return Math.abs(a-b)<1e-9?num(a):num(a)+","+num(b); }
	static String rgb(double r,double g,double b){ return ch(r)+","+ch(g)+","+ch(b); }
	static int ch(double x){ return Double.isNaN(x)?0:(int)Math.round(Math.max(0,Math.min(1,x))*255); }
	static String vec(double[] v){ return num(v[0])+","+num(v[1])+","+num(v[2]); }

	/** Godot's damping (a slowing of so many m/s each second) as the drag (the part of its speed lost each second) */
	static double dragOf(double damping,double speed){
		if(damping<=0)return 0;
		return Math.max(0,Math.min(0.95,damping/Math.max(0.5,speed)));
	}

	/** A Godot Curve's first and last values (its _data: Vector2(x, y), then 4 numbers, a point) */
	static double[] curveEnds(Object data){
		double first=Double.NaN,last=Double.NaN;
		if(data instanceof List<?> l)for(Object o:l)if(o instanceof GodotText.Call c&&c.name.equals("Vector2")){
			double[] v=c.numbers();
			if(v.length>=2){ if(Double.isNaN(first))first=v[1]; last=v[1]; }
		}
		if(data instanceof Map<?,?> m&&m.get("points") instanceof GodotText.Call pc){ // (Godot 3's {"points": PoolRealArray(x, y, l, r, …)})
			double[] v=pc.numbers();
			if(v.length>=4){ first=v[1]; last=v[v.length-3]; }
		}
		return Double.isNaN(first)?null:new double[]{first,last};
	}

	/** A Godot Gradient's colour at its start and end: {r,g,b,a, r,g,b,a} (null: none) */
	static double[] gradientEnds(GodotText.Section g){
		if(g==null)return null;
		Object c=g.props.get("colors");
		if(!(c instanceof GodotText.Call cc))return new double[]{0,0,0,1,1,1,1,1}; // (Godot's default: black to white)
		double[] v=cc.numbers();
		if(v.length<4)return null;
		int last=(v.length/4-1)*4;
		return new double[]{v[0],v[1],v[2],v[3],v[last],v[last+1],v[last+2],v[last+3]};
	}
}
