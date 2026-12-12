import java.util.ArrayList;
import java.util.HashSet;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * Simple collisions (3D-BASIC-SPEC-ja.md §4.4, 0.3): a model whose `trigger` is true is a volume, the box its mesh fills in the
 * world (axis-aligned round it: a turned trigger is a little larger than it looks). Shown models and cameras (a camera is its
 * point) that come into it, or leave it, get {@code enterTrigger3D} / {@code exitTrigger3D} with the trigger's long id, and the
 * trigger gets the same with theirs. A trigger works shown or hidden (it is usually hidden); triggers do not set each other
 * off. Nothing is stopped or pushed back: what to do is the scripts'.
 * <p>
 * Checked at each poll of {@link Scene3DStepper} for the scenes shown on the current card (on the player's clock, so a
 * headless run gives the same messages); one that is no longer shown is let go without exits.
 */
final class Scene3DTriggers {
	private Scene3DTriggers(){}

	/** Per scene: the pairs inside now, trigger id << 32 | mover id */
	private static final Map<Scene3DPart,Set<Long>> INSIDE=new IdentityHashMap<>();

	static synchronized void forgetAllBut(List<Scene3DPart> shown){ INSIDE.keySet().retainAll(shown); }

	/** Sends the enters and exits of a scene since the last check */
	static synchronized void check(Scene3DPart p){
		List<ONode3D> triggers=new ArrayList<>(),movers=new ArrayList<>();
		for(ONode3D n:p.shownNodes()){
			if(n.kind==ONode3D.MODEL&&n.trigger)triggers.add(n);
			else if(n.kind==ONode3D.CAMERA||n.kind==ONode3D.MODEL&&n.isShown())movers.add(n);
		}
		Set<Long> before=INSIDE.get(p);
		if(triggers.isEmpty()){ INSIDE.remove(p); return; }
		Set<Long> now=new HashSet<>();
		for(ONode3D t:triggers){
			float[] tb=box(t);
			if(tb==null)continue;
			for(ONode3D m:movers){
				float[] mb=box(m);
				if(mb!=null&&overlap(tb,mb))now.add((long)t.id<<32|(m.id&0xffffffffL));
			}
		}
		INSIDE.put(p,now);
		if(before==null)before=Set.of();
		for(long k:now)if(!before.contains(k))send(p,"enterTrigger3D",k);
		for(long k:before)if(!now.contains(k))send(p,"exitTrigger3D",k);
	}

	private static void send(Scene3DPart p,String message,long pair){
		ONode3D t=byId(p,(int)(pair>>>32)),m=byId(p,(int)pair);
		if(t==null||m==null)return; // (one was deleted)
		TTalk.CallMessage(message,new String[]{m.getLongId()},t);
		TTalk.CallMessage(message,new String[]{t.getLongId()},m);
	}
	private static ONode3D byId(Scene3DPart p,int id){ for(ONode3D n:p.shownNodes())if(n.id==id)return n; return null; }

	/** The models and cameras inside a trigger now, one long id a line */
	static String occupants(ONode3D trigger){
		Scene3DPart p=trigger.part();
		if(p==null||!trigger.trigger)return "";
		float[] tb=box(trigger);
		StringBuilder s=new StringBuilder();
		if(tb!=null)for(ONode3D m:Scene3DPart.seenIn(p).shownNodes()){
			if(m==trigger||m.kind==ONode3D.LIGHT||m.kind==ONode3D.EMITTER||m.kind==ONode3D.MODEL&&(m.trigger||!m.isShown()))continue;
			float[] mb=box(m);
			if(mb!=null&&overlap(tb,mb)){ if(s.length()>0)s.append('\n'); s.append(m.getLongId()); }
		}
		return s.toString();
	}

	/** minX,minY,minZ,maxX,maxY,maxZ in the world: a model's mesh box turned and placed, a camera's point; null: none */
	static float[] box(ONode3D n){
		float[] w=n.world();
		if(n.kind==ONode3D.CAMERA)return new float[]{w[12],w[13],w[14],w[12],w[13],w[14]};
		Render3DScene.Mesh mesh=n.mesh();
		if(mesh==null||mesh.vertexCount()==0)return null;
		float[] b=mesh.bounds();
		float[] out={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
		for(int i=0;i<8;i++){
			float[] q=Math3D.transformPoint(w,(i&1)==0?b[0]:b[3],(i&2)==0?b[1]:b[4],(i&4)==0?b[2]:b[5]);
			for(int k=0;k<3;k++){ out[k]=Math.min(out[k],q[k]); out[k+3]=Math.max(out[k+3],q[k]); }
		}
		return out;
	}
	private static boolean overlap(float[] a,float[] b){
		return a[0]<=b[3]&&b[0]<=a[3]&&a[1]<=b[4]&&b[1]<=a[4]&&a[2]<=b[5]&&b[2]<=a[5];
	}
}
