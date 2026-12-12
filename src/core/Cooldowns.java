import java.util.ArrayList;
import java.util.List;

/**
 * Buttons with a wait after each press (3D-RPG-SAMPLE-SPEC-ja.md §4.5, N5: a special move that cannot be used twice in a
 * row). A button's {@code cooldown} (seconds, 0: none) starts when the player's click sends it mouseUp (or
 * mouseDoubleClick); for that long on the game clock ({@link GameClock}: still while the card is edited or the game paused)
 * clicks on it send nothing, and a shadow over it clears clockwise from twelve o'clock. At the end the button gets
 * {@code cooldownEnd}. A script reads {@code the cooldownLeft} (seconds) and may set it (0: ready at once, without
 * cooldownEnd; more: a wait started by the script, as at a battle's start).
 */
final class Cooldowns {
	private Cooldowns(){}

	/** The buttons waiting, on any card */
	private static final List<OButton> WAITING=new ArrayList<>();
	/** How often the shadow is drawn again while one waits (nanos) */
	private static final long FRAME=33_000_000L;

	/** Whether a message from the player's click to obj is dropped: obj is a button waiting */
	static boolean blocks(String message,OObject obj){
		if(!(obj instanceof OButton b)||!b.coolingDown())return false;
		return isClick(message);
	}
	/** The player's click sent obj its mouseUp: its wait starts (obj a button with a cooldown) */
	static void pressed(String message,OObject obj){
		if(!(obj instanceof OButton b)||b.cooldown<=0)return;
		if(!message.equalsIgnoreCase("mouseUp")&&!message.equalsIgnoreCase("mouseDoubleClick"))return;
		start(b,b.cooldown);
	}
	private static boolean isClick(String m){
		return m.equalsIgnoreCase("mouseDown")||m.equalsIgnoreCase("mouseStillDown")||m.equalsIgnoreCase("mouseUp")
			||m.equalsIgnoreCase("mouseDoubleClick")||m.equalsIgnoreCase("mouseRelease");
	}

	/** The button waits so many seconds from now (0 or less: not at all, no cooldownEnd) */
	static void start(OButton b,double seconds){
		synchronized(WAITING){
			if(seconds<=0){ b.cooldownStart=0; b.cooldownUntil=0; WAITING.remove(b); }
			else{
				long now=GameClock.now();
				b.cooldownStart=now; b.cooldownUntil=now+Math.max(1,Math.round(seconds*1e9));
				if(!WAITING.contains(b))WAITING.add(b);
			}
		}
		repaint(b);
	}

	/** Seconds left of b's wait (0: none) */
	static double left(OButton b){
		long u=b.cooldownUntil;
		if(u==0)return 0;
		return Math.max(0,(u-GameClock.now())/1e9);
	}
	/** The part of b's wait still to come, 1 at the press .. 0 at the end (0: none) */
	static float fraction(OButton b){
		long u=b.cooldownUntil,s=b.cooldownStart;
		if(u==0||u<=s)return 0;
		return (float)Math.max(0,Math.min(1,(u-GameClock.now())/(double)(u-s)));
	}

	/** Ends the waits that are over (cooldownEnd to each) and draws the others' shadows again; nanos until the next look, -1: none waits */
	static long poll(){
		List<OButton> ended=null,going=null;
		synchronized(WAITING){
			if(WAITING.isEmpty())return -1;
			long now=GameClock.now();
			for(int i=WAITING.size()-1;i>=0;i--){
				OButton b=WAITING.get(i);
				if(b.cooldownUntil==0){ WAITING.remove(i); continue; }
				if(now-b.cooldownUntil>=0){
					WAITING.remove(i); b.cooldownUntil=0; b.cooldownStart=0;
					if(ended==null)ended=new ArrayList<>();
					ended.add(b);
				}else{
					if(going==null)going=new ArrayList<>();
					going.add(b);
				}
			}
		}
		if(!GameClock.stopped()&&going!=null)for(OButton b:going)repaint(b);
		if(ended!=null)for(OButton b:ended){
			repaint(b);
			TTalk.runOnScriptThread(()->{
				TTalk talk=TTalk.talk;
				if(talk==null)return;
				try{ talk.ReceiveMessage("cooldownEnd",new String[0],b,null,false); }
				catch(xTalkException e){ /* the error was shown */ }
			});
		}
		synchronized(WAITING){ return WAITING.isEmpty()?-1:FRAME; }
	}

	/** A shadow changed since the last look: one waits, or one just ended (the player draws a frame: PlayerLoop) */
	private static volatile boolean changed;
	static boolean takeChanged(){
		boolean c=changed;
		changed=false;
		synchronized(WAITING){ return c||!WAITING.isEmpty()&&!GameClock.stopped(); }
	}

	/** Drops the waits of a stack closed */
	static void forget(OStack st){
		synchronized(WAITING){ WAITING.removeIf(b->!(b.parent instanceof OCardBase c)||c.stack==null||c.stack==st); }
	}

	private static void repaint(OButton b){
		changed=true;
		if(!HZ.lockedScreen)Host.get().repaintLogicalRect(b.left,b.top,b.width,b.height);
	}

	/**
	 * The shadow over a w × h button a fraction f of its wait still to come: ARGB, half-dark where it has not cleared yet
	 * (from twelve o'clock clockwise round to where it has come; f 1 all dark, 0 none), inside an oval for an oval button
	 * (style 7). Each pixel's edge is smoothed by 4 samples. Both the desktop's buttons and the card renderer draw it.
	 */
	static int[] shade(int w,int h,float f,boolean oval){
		int[] px=new int[Math.max(0,w*h)];
		if(w<=0||h<=0||f<=0)return px;
		double cx=w/2.0,cy=h/2.0,cleared=(1-f)*360;
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			int in=0;
			for(int s=0;s<4;s++){
				double sx=x+0.25+0.5*(s&1)-cx,sy=y+0.25+0.5*(s>>1)-cy;
				if(oval&&(sx*sx)/(cx*cx)+(sy*sy)/(cy*cy)>1)continue;
				double a=Math.toDegrees(Math.atan2(sx,-sy)); // (clockwise from up)
				if(a<0)a+=360;
				if(a>=cleared)in++;
			}
			if(in>0)px[y*w+x]=(0x90*in/4)<<24;
		}
		return px;
	}
}
