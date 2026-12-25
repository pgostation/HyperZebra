import java.util.ArrayList;
import java.util.List;

/**
 * The engine's game loop (SPRITE-GAMELOOP-SPEC-ja.md §5): the current card's game steps, 2D and 3D on one tick.
 * <p>
 * A card runs (§5.1) while its 3D space shows nodes (its own or its background's) or it shows sprites, or when it or its background has a
 * stepRate of its own ({@code set the stepRate of this card to 60}): a card with neither, as every older stack's, gets
 * nothing. Its steps come at the stepRate (the card's, else its background's, else 60 a second; 0: none) on the game clock
 * ({@link GameClock}: still while the card is edited or its game paused). Each tick is one action on the script thread
 * (§5.2): the input is taken for the tick ({@link GameInput}), the screen locked, {@code stepFrame dt} sent to the 3D space's
 * nodes whose own script or template3D handles it, the sprites whose script does, then once to the card when its path (card,
 * background, stack) does, and the sprites move by their velocities and animations (SpriteLayer.step); the
 * screen unlocks when the action ends (HyperCard's unlock at idle: one picture of what changed). A late tick sends the ones
 * missed in the same action, at most {@link Scene3DStepper#MAX_CATCH_UP}; while a tick still waits in the message queue (a
 * slow handler) the ones that come due meanwhile are dropped, not piled up. A target whose step ends in a script error gets
 * no more until its script changes (Scene3DStepper.stoppedByError).
 * <p>
 * Polled where the script thread waits for messages (the desktop, TTalk.run) and by the player's loop (the browser, hz, the
 * tests). The scene3D parts' own steps, the triggers, physics and node sounds stay in {@link Scene3DStepper}, polled from here.
 */
final class GameLoop {
	private GameLoop(){}

	/** The time on the game clock the last step stands for (when it was due, not when it ran): Follow3D keeps to it */
	private static volatile long stepAt=Long.MIN_VALUE;
	/** The time the card's last game step stands for, or Long.MIN_VALUE when its game steps do not run */
	static synchronized long stepTime(OCard cd){ return cd!=null&&cd==card&&due>=0?stepAt:Long.MIN_VALUE; }
	/** The time of the step running now (when it was due; the steps of a catch-up one after another), Long.MIN_VALUE between steps */
	private static volatile long stepNow=Long.MIN_VALUE;
	/** Now for the states' times (States): the step's time in a step, so that they grow by its dt; else the game clock */
	static long stateNow(){ long s=stepNow; return s!=Long.MIN_VALUE?s:GameClock.now(); }

	/** The card the counts and the pause belong to (another card shown: they start again) */
	private static OCard card;
	/** When the next tick is due (nanos on the game clock), -1: not running */
	private static long due=-1;
	/** A tick queued and not run yet */
	private static volatile boolean tickQueued;
	/** A tick is running now (its stepFrame handlers): the player keeps input that comes meanwhile for after it (PlayerLoop.tick) */
	static volatile boolean inTick;
	/** pause game (§5.3), for this card */
	private static volatile boolean paused;
	/** Ticks run on this card, and their time in seconds (the frameCount, the gameTime) */
	private static volatile long frames;
	private static volatile double seconds;

	/** Sends the ticks that are due; how long until the next one (nanos), or -1 when nothing steps */
	static long poll(){
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		boolean left;
		synchronized(GameLoop.class){
			left=cd!=card;
			if(left){ card=cd; due=-1; stepAt=Long.MIN_VALUE; frames=0; seconds=0; paused=false; GameInput.reset(); if(GameStats.on)GameStats.reset(); }
		}
		SpriteLayer.follow(cd); // (what was spawned on a card left goes: SPRITE-GAMELOOP-SPEC-ja.md §4.1)
		if(left)Emitters.visit(cd); // (its emitters start again: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.3)
		if(left)Reveals.visit(cd); // (the reveals of the card left end shown: §6.4)
		if(left)Tweens.visit(cd); // (the tweens of the card left end at their last value: TWEEN-SPEC-ja.md §5)
		if(left)Dialogues.visit(); // (a dialogue goes on on the new card or ends: DIALOGUE-SPEC-ja.md §5)
		if(left)Follow3D.visit(cd); // (the cameras that follow start again where they should be: FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
		States.follow(); // (the states of what is no longer shown stop counting: STATE-MACHINE-SPEC-ja.md §4.2)
		GameStats.follow(st); // (the stack's showStats: SAVE-INSPECT-SPEC-ja.md §4.3)
		GameClock.follow();
		long soonest=Scene3DStepper.poll();
		long mine=pollCard(cd);
		if(mine>=0)soonest=soonest<0?mine:Math.min(soonest,mine);
		long cool=Cooldowns.poll(); // (buttons waiting after a press: their shadows, cooldownEnd: 3D-RPG-SAMPLE-SPEC-ja.md §4.5)
		if(cool>=0)soonest=soonest<0?cool:Math.min(soonest,cool);
		long reveal=Reveals.poll(); // (the typewriter's characters, sounds and revealDone: §6.4)
		if(reveal>=0)soonest=soonest<0?reveal:Math.min(soonest,reveal);
		long tween=Tweens.poll(mine>=0); // (the tweens of a card this loop does not tick: TWEEN-SPEC-ja.md §7.2)
		if(tween>=0)soonest=soonest<0?tween:Math.min(soonest,tween);
		long timeout=States.poll(mine>=0); // (the stateTimeouts of a card this loop does not step: STATE-MACHINE-SPEC-ja.md §15)
		if(timeout>=0)soonest=soonest<0?timeout:Math.min(soonest,timeout);
		long dialogue=Dialogues.poll(); // (a line all out, a wait over, ok: DIALOGUE-SPEC-ja.md §8)
		if(dialogue>=0)soonest=soonest<0?dialogue:Math.min(soonest,dialogue);
		return soonest;
	}

	private static synchronized long pollCard(OCard cd){
		if(cd==null||GameClock.stopped()){ due=-1; return -1; }
		Scene3DPart world=Scene3DWorld.shown(cd);
		boolean nodes=world!=null&&!world.shownNodes().isEmpty();
		boolean sprites=SpriteLayer.anyOwn(cd);
		boolean camera=SpriteLayer.cameraBusy(cd)||Emitters.busy(cd); // (a shake, a view still settling, a picture layer that flows: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5; particles: §4)
		if(!nodes&&!sprites&&!camera&&!rateSet(cd)){ due=-1; return -1; }
		float rate=rate(cd);
		if(!(rate>0)){ due=-1; return -1; }
		List<OObject> targets=targets(cd,nodes?world:null);
		boolean box2d=cd.stack!=null&&cd.stack.animations.physics().running(cd);
		if(targets.isEmpty()&&!box2d&&!camera&&Tweens.none()&&!(sprites&&(SpriteLayer.moving(cd)||!SpriteLayer.hitGroups(cd).isBlank()))){ due=-1; return -1; } // (nothing to send, nothing moves by itself, no touches to tell)
		long now=GameClock.now();
		long period=Math.max(1_000_000L,Math.round(1e9/rate));
		if(due<0){ due=now+period; return period; }
		if(now-due>=0){
			int n=(int)Math.min(Scene3DStepper.MAX_CATCH_UP,(now-due)/period+1);
			if(!tickQueued){
				tickQueued=true;
				OCard on=cd;
				double dt=1.0/rate;
				// (kept when the pending messages go - a handler that ends in an error, an abort or exit to HyperCard: the
				// loop waits for this tick before it queues another, so one thrown away ended every stepFrame for good -
				// the music video's lyrics hidden in the browser for the rest of a run)
				long at=due+(long)(n-1)*period; // (the time the last of these steps stands for)
				TTalk.runOnScriptThread(()->{ stepAt=at; tick(on,targets,n,dt); },true);
			}
			due+=(long)n*period;
			if(now-due>=0)due=now+period; // further behind than the catch-up: start again from now
		}
		return Math.max(0,due-now);
	}

	/** Whether the card or its background has a stepRate of its own (a card that runs without 3D, §5.1) */
	static boolean rateSet(OCard cd){
		Scene3DPart own=Scene3DWorld.of(cd,false),bg=Scene3DWorld.of(cd.bg,false);
		return own!=null&&own.own.contains("steprate")||bg!=null&&bg.own.contains("steprate");
	}

	/** The card's stepRate: its own, else its background's, else 60 */
	static float rate(OCard cd){
		Scene3DPart own=Scene3DWorld.of(cd,false);
		if(own!=null&&own.own.contains("steprate"))return own.stepRate;
		Scene3DPart bg=Scene3DWorld.of(cd.bg,false);
		if(bg!=null&&bg.own.contains("steprate"))return bg.stepRate;
		return own!=null?own.stepRate:60;
	}

	/** Where a tick's steps go: the 3D space's nodes that handle stepFrame (in their order), then the card when its path does */
	private static List<OObject> targets(OCard cd,Scene3DPart world){
		List<OObject> out=new ArrayList<>();
		if(world!=null)for(ONode3D n:world.shownNodes())if((Scene3DStepper.handles(n)||Scene3DStepper.handles(OBehavior.of(n)))&&!Scene3DStepper.stopped(n))out.add(n);
		for(OSprite sp:SpriteLayer.shown(cd))if((Scene3DStepper.handles(sp)||Scene3DStepper.handles(OBehavior.of(sp)))&&!Scene3DStepper.stopped(sp))out.add(sp); // (SPRITE-GAMELOOP-SPEC-ja.md §3.4; a template2D's script too)
		if((Scene3DStepper.handles(cd)||Scene3DStepper.handles(cd.bg)||Scene3DStepper.handles(cd.stack))&&!Scene3DStepper.stopped(cd))out.add(cd);
		return out;
	}

	/** One tick (§5.2), on the script thread: n steps of dt seconds to the targets, the screen locked meanwhile */
	private static void tick(OCard on,List<OObject> targets,int n,double dt){ tick(on,targets,n,dt,false); }
	private static void tick(OCard on,List<OObject> targets,int n,double dt,boolean oneStep){
		if(!oneStep)tickQueued=false;
		OStack st=HZ.stack();
		if(st==null||st.curCard!=on||!oneStep&&GameClock.stopped())return; // (the card was left, edited or paused since)
		TTalk talk=TTalk.talk;
		if(talk==null)return;
		String dtText=Scene3DStepper.seconds(dt);
		TTalk.lockForTick();
		inTick=true;
		try{
			for(int i=0;i<n;i++){
				GameStats.stepBegins();
				GameInput.take(i==0);
				GameStats.mark(GameStats.INPUT);
				frames++;
				seconds+=dt;
				if(oneStep){ stepNow=GameClock.now(); States.stepped(dt); } // (the paused game's clock stands: the states count the step themselves)
				else stepNow=stepAt-(long)(n-1-i)*Math.round(1e9*dt);
				for(OObject t:targets){
					if(TTalk.stop||st.curCard!=on)return; // (Command-period, or a step went to another card)
					if(t instanceof ONode3D node&&!node.isShown())continue;
					if(t instanceof OSprite sp&&(sp.owner()==null||!sp.owner().sprites.contains(sp)))continue; // (deleted by an earlier step)
					if(Scene3DStepper.stopped(t))continue;
					TTalk.stepTarget(t);
					try{ talk.ReceiveMessage("stepFrame",new String[]{dtText},t,null,false); }
					catch(xTalkException e){ return; } // (the error was shown; the pending messages go, as after any error)
					finally{ TTalk.stepTarget(null); }
				}
				if(TTalk.stop||st.curCard!=on)return;
				if(!States.timeouts())return; // the states whose stateTimeout came, after the stepFrames (STATE-MACHINE-SPEC-ja.md §15)
				if(TTalk.stop||st.curCard!=on)return; // (an enterState went to another card)
				Tweens.step(on,oneStep?dt:0); // the tweens, before what hits, follows and draws (TWEEN-SPEC-ja.md §7.2)
				if(TTalk.stop||st.curCard!=on)return; // (a tweenDone went to another card)
				Walk2D.step(on,oneStep?dt:0); // the sprites that walk by themselves (PATHFINDING-2D-SPEC-ja.md §7.2)
				if(TTalk.stop||st.curCard!=on)return; // (a walkEnd2D went to another card)
				GameStats.mark(GameStats.STEP);
				SpriteLayer.step(on,dt); // ④ the sprites' velocities and animations (§5.2)
				GameStats.mark(GameStats.SPRITES);
				if(on.stack!=null)on.stack.animations.physics().gameStep(on,dt); // ⑤ the Box2D world of the card (its own clock elsewhere)
				GameStats.mark(GameStats.PHYSICS);
				Emitters.step(on,dt); // (the particles, after the sprites moved: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.3)
				SpriteLayer.followCamera(on,dt); // (the layer's view after the sprite it follows: spriteFollow, §11; lag, deadzone, look-ahead: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.1)
				Follow3D.afterStep(on); // (the 3D cameras that follow, after what the step moved: FOLLOW-CAMERA-3D-SPEC-ja.md §4.1)
				CameraShake.step(on); // (a shaking card drawn again: §5.2)
				PictureLayers.step(on,dt); // (picture layers that flow by their scrollSpeed: §5.3)
				// ⑥ the touches of the hitGroups' sprites: spriteHit / spriteHitEnd to both, the other's long id with it
				for(Object[] t:SpriteLayer.touches(on)){
					OSprite a=(OSprite)t[1],b=(OSprite)t[2];
					String msg=(Boolean)t[0]?"spriteHit":"spriteHitEnd";
					for(OSprite[] ab:new OSprite[][]{{a,b},{b,a}}){
						if(TTalk.stop||st.curCard!=on)return;
						if(!SpriteLayer.alive(ab[0])||!SpriteLayer.alive(ab[1]))continue; // (one deleted by an earlier message of this step: no touch to tell)
						try{ talk.ReceiveMessage(msg,new String[]{ab[1].getLongId()},ab[0],null,false); }
						catch(xTalkException e){ return; }
					}
				}
				// the typed tiles the tileCollide sprites came onto: spriteHitTile type, column, row, layer to the sprite
				// (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.3)
				for(TileLayers.TileHit h:SpriteLayer.takeTileHits()){
					if(TTalk.stop||st.curCard!=on)return;
					if(!SpriteLayer.alive(h.sprite()))continue;
					try{ talk.ReceiveMessage("spriteHitTile",new String[]{h.type(),Integer.toString(h.col()),Integer.toString(h.row()),h.layer().name},h.sprite(),null,false); }
					catch(xTalkException e){ return; }
				}
				GameStats.mark(GameStats.HITS);
				// ⑦ the sprites that left the screen with offscreen delete: despawned, then gone (§4.2)
				for(OSprite sp:SpriteLayer.offscreen(on)){
					if(TTalk.stop||st.curCard!=on)return;
					if(!SpriteLayer.alive(sp))continue;
					try{ talk.ReceiveMessage("despawned",new String[0],sp,null,false); }
					catch(xTalkException e){ return; }
					if(SpriteLayer.alive(sp))SpriteLayer.delete(sp);
				}
				GameStats.mark(GameStats.OFFSCREEN);
				GameStats.stepEnds();
			}
		}finally{ inTick=false; stepNow=Long.MIN_VALUE; GameInput.end(); }
	}

	/** One step of the paused game (the Game Monitor's "Step"): on the script thread, the screen unlocked after it */
	static void stepOnce(){
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		if(cd==null||!paused||cd!=card||!drives(cd))return;
		TTalk.runOnScriptThread(()->{
			if(HZ.stack()==null||HZ.stack().curCard!=cd)return;
			Scene3DPart world=Scene3DWorld.shown(cd);
			tick(cd,targets(cd,world!=null&&!world.shownNodes().isEmpty()?world:null),1,1.0/rate(cd),true);
		});
	}

	// ================================================================== pause game, resume game (§5.3)

	static boolean paused(){ return paused; }

	/** Whether the game loop runs the card (§5.1: its 3D space shows nodes, it shows sprites, or it or its background has a
	 *  stepRate of its own; a stepRate above 0): the Box2D world goes on in its ticks then (§5.2 ⑤), and stands still with
	 *  them while the card is edited or the game paused */
	static boolean drives(OCard cd){
		if(cd==null)return false;
		Scene3DPart world=Scene3DWorld.shown(cd);
		boolean nodes=world!=null&&!world.shownNodes().isEmpty();
		if(!nodes&&!SpriteLayer.anyOwn(cd)&&!rateSet(cd))return false;
		return rate(cd)>0;
	}

	/** The card window is not the front one (the desktop's window deactivated, the page lost the keyboard) */
	private static volatile boolean hostInactive;
	static void hostActive(boolean active){ hostInactive=!active; }
	/** An AI assistant's play runs the stack now (the live link, LiveRun.play): it goes on with the window in the back */
	static volatile boolean assistantPlays;
	/** The game stands still because the window is in the back and the stack's pauseWhenInactive says so (§5.3) */
	static boolean inactive(){
		if(!hostInactive||assistantPlays)return false;
		OStack st=HZ.stack();
		return st!=null&&st.pauseWhenInactive;
	}

	/** pause game / resume game: the card's ticks, motions, physics and clips stop or go on; gamePaused or gameResumed is sent to
	 *  the card when it changes */
	static void setPaused(boolean p){
		OStack st=HZ.stack();
		OCard cd=st==null?null:st.curCard;
		if(cd==null)return;
		synchronized(GameLoop.class){
			if(cd!=card){ card=cd; due=-1; stepAt=Long.MIN_VALUE; frames=0; seconds=0; GameInput.reset(); }
			if(paused==p)return;
			paused=p;
			if(p)due=-1;
		}
		GameClock.follow();
		TTalk.CallMessage(p?"gamePaused":"gameResumed",new String[0],cd);
	}

	/** the frameCount: ticks run on this card; the gameTime: their seconds (6 decimals at most) */
	static long frameCount(){ return card==currentCard()?frames:0; }
	static String gameTime(){ return card==currentCard()?Scene3DStepper.seconds(seconds):"0"; }
	private static OCard currentCard(){ OStack st=HZ.stack(); return st==null?null:st.curCard; }
}
