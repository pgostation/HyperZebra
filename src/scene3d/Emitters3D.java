import java.util.ArrayList;
import java.util.Collections;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;
import java.util.Set;

/**
 * The emitter3D nodes of the shown scenes moved on (PARTICLE-3D-SPEC-ja.md §5): 60 steps a second of the game clock, after
 * the physics (Scene3DStepper.poll), at most {@link Scene3DStepper#MAX_CATCH_UP} at once. An emitter not stepped by the last
 * poll (its card was not shown) starts again from nothing, then runs its prewarm. When an emitter with a duration has sent its
 * last particle out and the last one has gone it gets emitterDone3D; one with deleteWhenDone then goes (a spawned one) or
 * stops (a kept one: deleting it would change the stack).
 */
final class Emitters3D {
	private Emitters3D(){}

	static final long PERIOD=Math.round(1e9/60);
	static final double DT=1.0/60;
	/** The most particles on a card, all its emitters together (§9) */
	static final int CARD_MAX=50_000;
	/** The longest prewarm, seconds; it runs in 1/30 s steps */
	static final double MAX_PREWARM=10;

	private static long due;
	/** The emitters the last poll stepped */
	private static Set<Emitter3D> live=Collections.newSetFromMap(new IdentityHashMap<>());

	/** Steps the emitters of these scenes that are due; how long until the next step (nanos), or -1 when none is busy */
	static synchronized long poll(List<Scene3DPart> scenes,long now){
		Map<Emitter3D,Scene3DPart> found=new IdentityHashMap<>();
		for(Scene3DPart p:scenes)for(ONode3D n:p.shownNodes())if(n.emitter!=null)found.put(n.emitter,p);
		if(found.isEmpty()){ live.clear(); return -1; }
		PlayerHost host=PlayerInput.host;
		if(host!=null)host.particles(); // (the page offers "tone down flashy effects")
		// those newly shown start from nothing (their scene's visit begins), then their prewarm
		for(Map.Entry<Emitter3D,Scene3DPart> e:found.entrySet())if(!live.contains(e.getKey())){
			Emitter3D em=e.getKey();
			em.reset();
			if(em.prewarm>0){
				float[] g=gravityOf(e.getValue());
				for(double t=0;t<em.prewarm;t+=1.0/30){ em.step(1.0/30,room(found.keySet()),g); splash(em); }
			}
		}
		Set<Emitter3D> was=live;
		live=Collections.newSetFromMap(new IdentityHashMap<>());
		live.addAll(found.keySet());
		boolean first=was.isEmpty();
		if(first||now-due>PERIOD*Scene3DStepper.MAX_CATCH_UP*4||now<due-PERIOD*2)due=now;
		int steps=0;
		if(now-due>=0){
			steps=(int)Math.min(Scene3DStepper.MAX_CATCH_UP,(now-due)/PERIOD+1);
			due+=(long)steps*PERIOD;
			if(now-due>=0)due=now+PERIOD;
		}
		boolean busy=false;
		Set<Scene3DPart> moved=Collections.newSetFromMap(new IdentityHashMap<>());
		List<ONode3D> done=new ArrayList<>();
		for(Map.Entry<Emitter3D,Scene3DPart> e:found.entrySet()){
			Emitter3D em=e.getKey();
			float[] g=gravityOf(e.getValue());
			int before=em.steps;
			for(int i=0;i<steps;i++){ em.step(DT,room(found.keySet()),g); splash(em); }
			if(em.steps!=before)moved.add(e.getValue());
			synchronized(em){
				if(!em.toldDone&&em.emittedAny&&em.count==0&&(em.finished||!em.emitting&&em.deleteWhenDone)){ em.toldDone=true; done.add(em.node); }
			}
			if(em.busy())busy=true;
		}
		for(Scene3DPart p:moved)p.changedQuietly();
		for(ONode3D n:done)finish(n);
		return busy?Math.max(0,due-now):-1;
	}

	/**
	 * A fixed-time export or still (PARTICLE-3D-SPEC-ja.md §7.5: MP4, GIF, VR video, the timeline's preview): the card's
	 * emitters as they are `seconds` into it. Scripts and physics do not run there, but the particles go on the export's clock:
	 * each emitter from nothing (and its prewarm) where it is first seen, then 1/60 s steps up to the time and not past it
	 * (30 fps: two steps a frame); an earlier time starts it again. Only the emitters kept on the card come out (a spawned
	 * one is a script's). state is the export's own (an IdentityHashMap the caller keeps): emitter → its start, steps done.
	 */
	static synchronized void exportAt(OCard cd,double seconds,Map<Emitter3D,double[]> state){
		if(cd==null)return;
		List<Scene3DPart> scenes=new ArrayList<>();
		for(OCardBase owner:new OCardBase[]{cd,cd.bg}){
			if(owner==null||owner.shapeList==null)continue;
			for(OShape s:owner.shapeList)if(s.scene3d!=null&&s.getVisible())scenes.add(s.scene3d);
		}
		Scene3DPart world=Scene3DWorld.shown(cd);
		if(world!=null)scenes.add(world);
		Map<Emitter3D,Scene3DPart> found=new IdentityHashMap<>();
		for(Scene3DPart p:scenes)for(ONode3D n:p.shownNodes())if(n.emitter!=null&&!n.spawned)found.put(n.emitter,p);
		for(Map.Entry<Emitter3D,Scene3DPart> e:found.entrySet()){
			Emitter3D em=e.getKey();
			float[] g=gravityOf(e.getValue());
			double[] at=state.get(em);
			if(at==null||seconds<at[0]+at[1]*DT-1e-9){ // (new here, or the time went back: from the start again)
				at=new double[]{at==null?seconds:Math.min(at[0],seconds),0};
				state.put(em,at);
				em.reset();
				for(double t=0;t<em.prewarm;t+=1.0/30){ em.step(1.0/30,room(found.keySet()),g); splash(em); }
			}
			boolean moved=false;
			while(at[0]+(at[1]+1)*DT<=seconds+1e-9){ em.step(DT,room(found.keySet()),g); splash(em); at[1]++; moved=true; }
			if(moved)e.getValue().changedQuietly();
		}
	}

	/** Where an emitter's particles first hit in its last step: its subEmitter sends its particles out there (§5.3) */
	private static void splash(Emitter3D em){
		double[][] at;
		synchronized(em){ if(em.splashes.isEmpty())return; at=em.splashes.toArray(new double[0][]); }
		ONode3D sub=em.subEmitterNode();
		if(sub==null)return;
		for(double[] a:at)emit(sub,em.subCount(),a);
	}

	/** The 3D particles out now, all the shown emitters' (the game monitor) */
	static synchronized int particles(){
		int n=0;
		for(Emitter3D e:live)n+=e.count;
		return n;
	}

	/** The room left on the card: CARD_MAX less all the particles out now */
	private static int room(Set<Emitter3D> all){
		int n=0;
		for(Emitter3D e:all)n+=e.count;
		return Math.max(0,CARD_MAX-n);
	}
	private static float[] gravityOf(Scene3DPart p){
		try{ return p.settings("gravity").gravity; }catch(RuntimeException e){ return new float[]{0,-9.81f,0}; }
	}

	/** An emitter's last particle has gone: emitterDone3D, then (deleteWhenDone) a spawned one goes, a kept one stops */
	private static void finish(ONode3D n){
		TTalk.CallMessage("emitterDone3D",new String[0],n);
		if(!n.emitter.deleteWhenDone)return;
		if(n.spawned&&n.part()!=null){ n.part().removeNode(n); SpriteLayer.forgetSpawned(n); }
		else synchronized(n.emitter){ n.emitter.emitting=false; }
	}

	/** emit n [at x,y,z] from an emitter3D: how many came out (the room on the card counted) */
	static synchronized int emit(ONode3D n,int many,double[] at){
		Emitter3D em=n.emitter;
		Scene3DPart p=n.part();
		int out=0;
		if(p==null)return 0;
		Set<Emitter3D> all=Collections.newSetFromMap(new IdentityHashMap<>());
		all.addAll(live);
		all.add(em);
		if(!live.contains(em)&&n.isShown()){ em.reset(); live.add(em); }
		out=em.emit(many,at,room(all));
		synchronized(em){ em.toldDone=false; }
		if(out>0)p.changedQuietly();
		return out;
	}
}
