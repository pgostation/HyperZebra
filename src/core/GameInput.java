/**
 * The input of a game tick (SPRITE-GAMELOOP-SPEC-ja.md §5.4): at the start of each tick (GameLoop) the held keys, the mouse
 * button and the pointer are taken once, and keyHeld, keyPressed, keyReleased, mouseHeld, mousePressed, mouseReleased and the
 * frameMouseLoc answer from that picture all through the tick, wherever they are read. Pressed and released compare it with
 * the tick before (the catch-up ticks of a late loop after the first: nothing pressed or released). Outside a tick (a
 * mouseUp handler, the message box) the held ones read the keys and the mouse now, and nothing is pressed or released.
 * <p>
 * Keys are named as {@code the keysDown} counts them (TUtil.KEYS_DOWN_QUERY): LiveCode's codes (65361 left … 32 space, 97 a),
 * a letter or digit, or a name: left, up, right, down, return, escape (esc), backspace, delete, shift, control (ctrl), option
 * (alt), command (cmd), space.
 */
final class GameInput {
	private GameInput(){}

	private static final String[] NAMES={"left","up","right","down","return","escape","backspace","delete","shift","control","option","command","space"};

	/** The keys (TUtil.KEYS_DOWN_QUERY's order, '1' held) and the mouse of this tick and the one before; null: none yet */
	private static String keys,keysBefore;
	private static boolean mouse,mouseBefore;
	private static String mouseLoc="0,0";
	/** The game controllers of this tick and the one before (UiHost.padButtonsNow: bits, the hat's as 32-35) and the axes */
	private static long pad,padBefore;
	private static float[] padAxes=new float[8],padAxesBefore=new float[8];
	private static boolean inTick;

	/** A new card: no tick before */
	static synchronized void reset(){ keys=null; keysBefore=null; mouse=false; mouseBefore=false; inTick=false; pad=0; padBefore=0; padAxes=new float[8]; padAxesBefore=new float[8]; TouchInput.reset(); }

	/** The keys pressed since the last tick, held or not now (a tap between two steps), as KEYS_DOWN_QUERY bits; null: none */
	private static char[] tapped;
	/** A key went down (the desktop's key listener, the player's key event): the keys held now are kept for the next tick, so a
	 *  key let go before it still reads as pressed there (and released at the tick after) */
	static void noteKeys(){
		String now;
		try{ now=heldNow(); }catch(RuntimeException e){ return; }
		Dialogues.input(); // (a dialogue's ok, up, down: DIALOGUE-SPEC-ja.md §3.5)
		synchronized(GameInput.class){
			if(tapped==null||tapped.length!=now.length()){ tapped=now.toCharArray(); return; }
			for(int i=0;i<tapped.length;i++)if(now.charAt(i)=='1')tapped[i]='1';
		}
	}
	/** The keys held now, as KEYS_DOWN_QUERY bits, whether a tick is running or not */
	static String keysNow(){
		try{ return heldNow(); }catch(RuntimeException e){ return ""; }
	}

	/** A tick starts: first is the first step of the tick (later ones of a late loop see nothing pressed or released) */
	static synchronized void take(boolean first){
		if(first){
			String now=heldNow();
			if(tapped!=null&&tapped.length==now.length()){
				char[] c=now.toCharArray();
				for(int i=0;i<c.length;i++)if(tapped[i]=='1')c[i]='1';
				now=new String(c);
			}
			tapped=null;
			boolean down=mouseNow();
			long p=UiHost.get().padButtonsNow();
			float[] axes=UiHost.get().padAxesNow();
			// (a card's first tick, keys null: what is held already is not pressed there, the controllers' buttons and sticks too)
			keysBefore=keys==null?now:keys;
			mouseBefore=keys==null?down:mouse;
			padBefore=keys==null?p:pad;
			padAxesBefore=keys==null?axes:padAxes;
			keys=now;
			mouse=down;
			mouseLoc=input("mouseloc","0,0");
			pad=p;
			padAxes=axes;
		}else{
			keysBefore=keys;
			mouseBefore=mouse;
			padBefore=pad;
			padAxesBefore=padAxes;
		}
		inTick=true;
		TouchInput.take(first);
		InputActions.released();
		InputActions.noteDevice(keys,keysBefore,mouse,mouseBefore,pad,padBefore,padAxes,padAxesBefore);
	}

	// ---- the picture for the action names (InputActions, INPUT-TOUCH-PWA-SPEC-ja.md §3): this tick's or the one before,
	//      outside a tick what is held now (and before = now: nothing pressed or released)

	static synchronized boolean inTick(){ return inTick; }
	/** the mouseLoc now (the desktop's finger 1: SwingUiHost.touchesNow) */
	static String mouseLocNow(){ return input("mouseloc",""); }
	static synchronized boolean keyBit(int k,boolean before){ if(!inTick&&before)return held(k,false); return held(k,before); }
	static synchronized boolean mouseBit(boolean before){ return inTick?(before?mouseBefore:mouse):mouseNow(); }
	static synchronized long padBits(boolean before){ return inTick?(before?padBefore:pad):UiHost.get().padButtonsNow(); }
	static synchronized float[] padAxisValues(boolean before){ return inTick?(before?padAxesBefore:padAxes):UiHost.get().padAxesNow(); }

	/** The tick ended */
	static synchronized void end(){ inTick=false; }

	/** A function of §5.4 or the game loop's (gamePaused, frameCount, gameTime): its answer, or null when the name is not one */
	static String function(String name,String[] params) throws xTalkException {
		switch(name){
			case "keyheld": return Boolean.toString(held(key(name,params),false));
			case "keypressed": return Boolean.toString(edge(key(name,params),true));
			case "keyreleased": return Boolean.toString(edge(key(name,params),false));
			case "mouseheld": return Boolean.toString(mouseHeld());
			case "mousepressed": return Boolean.toString(mouseEdge(true));
			case "mousereleased": return Boolean.toString(mouseEdge(false));
			case "framemouseloc": synchronized(GameInput.class){ return inTick?mouseLoc:input("mouseloc","0,0"); }
			case "padheld": { long bit=padBit(name,params); synchronized(GameInput.class){ return Boolean.toString(((inTick?pad:UiHost.get().padButtonsNow())&bit)!=0); } }
			case "padpressed": { long bit=padBit(name,params); synchronized(GameInput.class){ return Boolean.toString(inTick&&(pad&bit)!=0&&(padBefore&bit)==0); } }
			case "padreleased": { long bit=padBit(name,params); synchronized(GameInput.class){ return Boolean.toString(inTick&&(pad&bit)==0&&(padBefore&bit)!=0); } }
			case "padaxis": {
				int a=axis(params);
				float[] v; synchronized(GameInput.class){ v=inTick?padAxes:UiHost.get().padAxesNow(); }
				return ONode3D.num(a<v.length?v[a]:0);
			}
			case "gamepaused": return Boolean.toString(GameLoop.paused());
			case "framecount": return Long.toString(GameLoop.frameCount());
			case "gametime": return GameLoop.gameTime();
			case "currentdialogue": return TTalk.spritesOn()?Dialogues.current():null; // (DIALOGUE-SPEC-ja.md §3.3)
			case "dialogueauto": case "dialogueskip": case "dialoguelog": return TTalk.spritesOn()?Dialogues.property(name):null; // (§3.5)
			case "tweens": return TTalk.spritesOn()?Tweens.list():null; // (TWEEN-SPEC-ja.md §3.3)
			case "soundchannels": return TTalk.spritesOn()?SoundChannels.list():null; // (SOUND-MIXER-SPEC-ja.md §3.3)
			case "touches": case "touchloc": return TouchInput.function(name,params);
			case "actionheld": case "actionpressed": case "actionreleased": case "actionaxis": case "actionvector": case "actiondevice":
				return InputActions.function(name,params);
		}
		return null;
	}

	private static synchronized boolean held(int k,boolean before){
		String bits=inTick?(before?keysBefore:keys):heldNow();
		return bits!=null&&k<bits.length()&&bits.charAt(k)=='1';
	}
	private static synchronized boolean edge(int k,boolean pressed){
		if(!inTick)return false;
		boolean now=held(k,false),then=held(k,true);
		return pressed?now&&!then:!now&&then;
	}
	private static synchronized boolean mouseHeld(){ return inTick?mouse:mouseNow(); }
	private static synchronized boolean mouseEdge(boolean pressed){
		if(!inTick)return false;
		return pressed?mouse&&!mouseBefore:!mouse&&mouseBefore;
	}

	/** A pad button by its number (1-32, as the controller settings name them) or a direction of the hat (up, right, down,
	 *  left, also "hat up" …): its bit */
	static long padBit(String function,String[] params) throws xTalkException {
		String k=params==null||params.length==0?"":params[0].trim().toLowerCase(java.util.Locale.ROOT);
		if(k.startsWith("hat "))k=k.substring(4).trim();
		if(k.startsWith("button "))k=k.substring(7).trim();
		switch(k){ case "up": return 1L<<32; case "right": return 1L<<33; case "down": return 1L<<34; case "left": return 1L<<35; }
		try{ int n=Integer.parseInt(k); if(n>=1&&n<=32)return 1L<<(n-1); }catch(NumberFormatException e){}
		throw new xTalkException("{0} needs a button (1-32) or up, down, left, right",function);
	}
	private static final String[] AXES={"x","y","z","rx","ry","rz","lt","rt"};
	/** A pad axis by name (x, y, z, rx, ry, rz, lt, rt) or number (1-8) */
	static int axis(String[] params) throws xTalkException {
		String k=params==null||params.length==0?"":params[0].trim().toLowerCase(java.util.Locale.ROOT);
		for(int i=0;i<AXES.length;i++)if(AXES[i].equals(k))return i;
		try{ int n=Integer.parseInt(k); if(n>=1&&n<=8)return n-1; }catch(NumberFormatException e){}
		throw new xTalkException("padAxis needs an axis: x, y, z, rx, ry, rz, lt, rt");
	}

	/** The key a function's parameter names: its place in TUtil.KEYS_DOWN_QUERY */
	static int key(String function,String[] params) throws xTalkException {
		String k=params==null||params.length==0?"":params[0].trim();
		if(k.isEmpty())throw new xTalkException("{0} needs a key",function);
		String lower=k.toLowerCase(java.util.Locale.ROOT);
		int[] codes=TUtil.KEYS_DOWN_CODES;
		if(lower.length()==1){
			char c=lower.charAt(0);
			for(int i=0;i<codes.length;i++)if(codes[i]==c)return i;
		}else if(lower.chars().allMatch(Character::isDigit)&&lower.length()<9){
			int code=Integer.parseInt(lower);
			for(int i=0;i<codes.length;i++)if(codes[i]==code)return i;
		}else{
			switch(lower){ case "esc": lower="escape"; break; case "ctrl": lower="control"; break; case "alt": lower="option"; break; case "cmd": lower="command"; break; }
			for(int i=0;i<NAMES.length;i++)if(NAMES[i].equals(lower))return i==NAMES.length-1?indexOf(' '):i;
		}
		throw new xTalkException("There is no key named {0}",k);
	}
	private static int indexOf(int code){
		int[] codes=TUtil.KEYS_DOWN_CODES;
		for(int i=0;i<codes.length;i++)if(codes[i]==code)return i;
		return -1;
	}

	private static String heldNow(){ return UiHost.get().heldKeys(TUtil.KEYS_DOWN_QUERY); }
	private static boolean mouseNow(){ return UiHost.get().mouseHeldNow(); }
	private static String input(String name,String fallback){
		try{
			Result r=new Result();
			if(UiHost.get().inputFunctions(name,new String[0],null,null,true,r)&&r.theResult!=null)return r.theResult;
		}catch(xTalkException|RuntimeException e){ /* (none: the fallback) */ }
		return fallback;
	}
}
