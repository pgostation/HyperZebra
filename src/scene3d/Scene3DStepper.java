import java.util.ArrayList;
import java.util.IdentityHashMap;
import java.util.List;
import java.util.Map;

/**
 * Game time for 3D scenes (3D-BASIC-SPEC-ja.md §7, D6, 0.3): {@code stepFrame dt} at a fixed rate (a scene's stepRate, 60 a
 * second unless set; 0: none), dt in seconds, on the clock the timelines and tasks use (Platform.nanoTime: a headless run's
 * clock moves by what its waits skipped, so the same script gives the same steps).
 * <p>
 * Each step goes to every scene3D part shown on the current card (its own and its background's) whose path has a stepFrame handler
 * (the scene, the card, the background, the stack), and to each node of it whose own script or template3D has one (each
 * enemy can move itself; what it passes goes on to its parent and the scene). A step late by more than one period sends the
 * ones missed, at most {@link #MAX_CATCH_UP} at once; while a step for a target is still waiting in the message queue (a slow
 * handler), no more are added for it: those are dropped, not piled up.
 * <p>
 * The card's own 3D space is stepped by {@link GameLoop} (the card's game steps, 2D and 3D on one tick); here only the
 * scene3D parts, and for all the shown scenes the triggers, physics and sounds. Polled by GameLoop.poll.
 */
final class Scene3DStepper {
	private Scene3DStepper(){}

	static final int MAX_CATCH_UP=4;

	/** Per scene: when its next step is due (nanos) */
	private static final Map<Scene3DPart,long[]> DUE=new IdentityHashMap<>();
	/** Handler lookups, made again every so often (scripts change) */
	private static final Map<Object,Boolean> HANDLES=new IdentityHashMap<>();
	private static long handlesAt;

	/**
	 * Sends the steps that are due; how long until the next one (nanos), or -1 when nothing steps (no scene shown with a
	 * stepFrame handler)
	 */
	static synchronized long poll(){
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		// (a tool other than Browse, the 3D space edited or pause game: the clock stands still; GameClock.follow in GameLoop.poll)
		if(cd==null){ DUE.clear(); Scene3DSound.stopAll(); return -1; } // (no stack open: nothing is shown to sound from)
		if(GameClock.stopped()){ DUE.clear(); return -1; }
		long now=GameClock.now();
		if(now-handlesAt>500_000_000L||now<handlesAt){ HANDLES.clear(); handlesAt=now; }
		long soonest=-1;
		List<Scene3DPart> all=shown(cd),shown=new ArrayList<>();
		for(Scene3DPart p:all)if(!p.world&&p.stepRate>0)shown.add(p);
		DUE.keySet().retainAll(shown);
		// the triggers: enters and exits since the last poll (Scene3DTriggers)
		Scene3DTriggers.forgetAllBut(all);
		for(Scene3DPart p:all)Scene3DTriggers.check(p);
		// the physics of the shown scenes (3D-BASIC-SPEC-ja.md §14): 60 steps a second (not while the card is edited: above)
		long pt=Prof3D.t();
		long physics=ScenePhysics3D.poll(all,now);
		Prof3D.add(Prof3D.PHYSICS,pt);
		if(physics>=0)soonest=physics;
		// the particles of the emitter3D nodes, after the physics (PARTICLE-3D-SPEC-ja.md §5)
		long particles=Emitters3D.poll(all,now);
		if(particles>=0)soonest=soonest<0?particles:Math.min(soonest,particles);
		// the walkers (walk … to, Walk3D): where their walks have taken them, walkEnd3D at the end
		long walks=Walk3D.poll(all);
		if(walks>=0)soonest=soonest<0?walks:Math.min(soonest,walks);
		// the cameras that follow, after what they follow has been put where it is now (FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
		long follows=Follow3D.poll(all);
		if(follows>=0)soonest=soonest<0?follows:Math.min(soonest,follows);
		// sounds played from nodes: their gains as the nodes and the camera move (Scene3DSound)
		long sound=Scene3DSound.poll(all);
		if(sound>=0)soonest=soonest<0?sound:Math.min(soonest,sound);
		for(Scene3DPart p:shown){
			List<OObject> targets=targets(p,cd);
			if(targets.isEmpty()){ DUE.remove(p); continue; }
			float rate=rate(p);
			long period=Math.max(1_000_000L,Math.round(1e9/rate));
			long[] due=DUE.get(p);
			if(due==null){ due=new long[]{now+period}; DUE.put(p,due); }
			else if(now-due[0]>=0){
				int n=(int)Math.min(MAX_CATCH_UP,(now-due[0])/period+1);
				String dt=seconds(1.0/rate);
				for(OObject t:targets){
					if(waiting(t))continue; // (a slow handler: these steps are dropped)
					for(int i=0;i<n;i++)TTalk.CallMessage("stepFrame",new String[]{dt},t);
				}
				due[0]+=(long)n*period;
				if(now-due[0]>=0)due[0]=now+period; // further behind than the catch-up: start again from now
			}
			long left=Math.max(0,due[0]-now);
			soonest=soonest<0?left:Math.min(soonest,left);
		}
		return soonest;
	}

	/**
	 * The 3D scenes shown on a card: its scene3D parts and its background's that are visible, then the card's 3D space (with its
	 * background's nodes: 3D-BASIC-SPEC-ja.md §7, 0.5) when it shows any. (The 3D space's steps are the card's game steps:
	 * GameLoop sends them, with the 2D card's, SPRITE-GAMELOOP-SPEC-ja.md §5)
	 */
	static List<Scene3DPart> shown(OCard cd){
		List<Scene3DPart> all=new ArrayList<>();
		if(cd==null)return all;
		for(OCardBase owner:new OCardBase[]{cd,cd.bg}){
			if(owner==null||owner.shapeList==null)continue;
			for(OShape s:owner.shapeList)if(s.scene3d!=null&&s.getVisible())all.add(s.scene3d);
		}
		Scene3DPart world=Scene3DWorld.shown(cd);
		if(world!=null&&!world.shownNodes().isEmpty())all.add(world);
		return all;
	}

	/** A scene's stepRate: a card's 3D space takes its background's unless it has its own */
	static float rate(Scene3DPart p){ return p.settings("steprate").stepRate; }

	/** Where a scene's steps go: its nodes that handle stepFrame, and the scene (a card's 3D space: the card) when its path does */
	private static List<OObject> targets(Scene3DPart p,OCard cd){
		List<OObject> out=new ArrayList<>();
		for(ONode3D n:p.shownNodes())if((handles(n)||handles(OBehavior.of(n)))&&!stopped(n))out.add(n);
		if(p.world){
			if((handles(cd)||handles(cd.bg)||handles(cd.stack))&&!stopped(cd))out.add(cd);
			return out;
		}
		boolean path=handles(p.shape)||handles(OBehavior.of(p.shape))||handles(cd)||handles(cd.bg)||handles(cd.stack);
		if(path&&!stopped(p.shape))out.add(p.shape);
		return out;
	}

	/**
	 * Targets whose stepFrame ended in a script error, with the scripts on their path then: they get no more steps until one of
	 * those scripts changes (it was fixed) or another card is shown. Before, the error came again every step (60 a second)
	 */
	private static final Map<OObject,List<Object>> STOPPED=new IdentityHashMap<>();
	private static OCard stoppedOn;
	static synchronized void stoppedByError(OObject target){
		if(target!=null){ STOPPED.put(target,scriptsOf(target)); stoppedOn=HZ.stack()==null?null:HZ.stack().curCard; }
	}
	private static List<Object> scriptsOf(OObject o){
		List<Object> out=new ArrayList<>();
		for(OObject x=o;x!=null;x=x.parent){ out.add(x.scriptList); OBehavior b=OBehavior.of(x); if(b!=null)out.add(b.scriptList); }
		return out;
	}
	static boolean stopped(OObject o){
		if(STOPPED.isEmpty())return false;
		OCard cd=HZ.stack()==null?null:HZ.stack().curCard;
		if(cd!=stoppedOn){ STOPPED.clear(); return false; }
		List<Object> then=STOPPED.get(o);
		if(then==null)return false;
		List<Object> now=scriptsOf(o);
		boolean same=now.size()==then.size();
		for(int i=0;same&&i<now.size();i++)same=now.get(i)==then.get(i);
		if(!same)STOPPED.remove(o);
		return same;
	}

	static boolean handles(OObject o){
		if(o==null||o.scriptList==null)return false;
		Boolean known=HANDLES.get(o);
		if(known!=null)return known;
		boolean yes=false;
		for(String line:o.scriptList){
			String t=line.trim();
			if(t.length()>=12&&t.regionMatches(true,0,"on stepframe",0,12)&&(t.length()==12||!Character.isLetterOrDigit(t.charAt(12)))){ yes=true; break; }
		}
		HANDLES.put(o,yes);
		return yes;
	}

	/** Whether a stepFrame for this target is still in the queue */
	private static boolean waiting(OObject target){
		synchronized(TTalk.messageList){
			for(Message m:TTalk.messageList)if(m.object==target&&"stepFrame".equals(m.message))return true;
		}
		return false;
	}

	static String seconds(double s){
		String t=String.format(java.util.Locale.ROOT,"%.6f",s);
		while(t.endsWith("0"))t=t.substring(0,t.length()-1);
		return t.endsWith(".")?t.substring(0,t.length()-1):t;
	}
}
