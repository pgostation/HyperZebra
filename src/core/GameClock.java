/**
 * Game time (SPRITE-GAMELOOP-SPEC-ja.md §5.5; 3D-BASIC-SPEC-ja.md §7): the player's clock, standing still while the card is
 * edited or its game is paused (pause game, §5.3). One clock for the 2D cards' steps (GameLoop) and the 3D spaces. HyperCard
 * sends no messages while a tool other than Browse is chosen, so a card being edited does not run: here no stepFrame, no
 * physics, no clip moving on while a paint, button, field or shape tool is chosen or the card's 3D space is edited (Objects ▸
 * Edit 3D Space). Choosing Browse again goes on from the moment it stopped: nothing jumps, nothing is caught up. Clips
 * (ONode3D.clipTime), physics (ScenePhysics3D) and stepFrame (GameLoop, Scene3DStepper, which look at the tools each poll)
 * read it.
 */
final class GameClock {
	private GameClock(){}

	/** when it stopped (-1: running), and how long it has stood still in all */
	private static long stoppedAt=-1,stoppedFor;

	/** Now on the 3D clock (nanoseconds, the player's clock less the time it stood still) */
	static synchronized long now(){
		long t=Platform.get().nanoTime();
		return (stoppedAt>=0?stoppedAt:t)-stoppedFor;
	}
	static synchronized boolean stopped(){ return stoppedAt>=0; }

	/** A tool other than Browse is chosen, or the card's 3D space is edited (the desktop's or the player's) */
	static boolean editing(){
		Host h=Host.get();
		return h.paintToolActive()||h.authToolActive()||h.editing3D()||!HzPaint.tool().equals("browse")||HzEdit3D.active()||TileLayers.editing;
	}

	/** The clock stopped or started as editing() and pause game say (GameLoop.poll at each look); a clip's end message waits
	 *  with it */
	static void follow(){
		boolean stop=editing()||GameLoop.paused()||GameLoop.inactive(),changed;
		synchronized(GameClock.class){
			long t=Platform.get().nanoTime();
			changed=stop!=(stoppedAt>=0);
			if(stop&&stoppedAt<0)stoppedAt=t;
			else if(!stop&&stoppedAt>=0){ stoppedFor+=t-stoppedAt; stoppedAt=-1; }
		}
		if(changed)Scene3DPart.clockChanged(stop);
	}
}
