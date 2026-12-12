import java.io.File;

/**
 * A HyperZebra stack's own settings (the launcher's and the File menu's "Individual Stack Settings…", GAppSettingsDialog for a
 * stack): its zoom, its game controller bindings, the host keys for Command, Option and Control, Control-key shortcuts
 * (macOS), its speed limit (StackSpeed) and its access outside its folders (Sandbox). They are kept in LauncherStore like a program's, by the stack's
 * identity (its folder), and null follows the shared value, as for programs.
 * <p>The open stack's values are copied here when it opens ({@link #apply}) and again when its settings change
 * ({@link #changed}); the card window reads them from here (PCARD.scalePercent, GUI's keys, GamepadHost). The access
 * policy and the allowed places are Sandbox's, by the stack's requester name (Sandbox.stackOpened registers it).
 */
final class StackSettings {
	private StackSettings(){}

	/** The open stack's zoom (DisplayZoom choice, unchecked), or null to follow the settings. */
	static volatile Integer zoom;
	/** The open stack's host keys for Command, Option and Control (the ModifierKeys text: ModifierKeys.hasOwnKey reads it), or null for the default keys. */
	static volatile String modifierKeys;
	/** Control-arrow and the other system shortcuts go to the open stack while Control is held (macOS); null = no (the standard for stacks). */
	static volatile Boolean controlKeys;
	/** The identity of the stack these values are for (null: none open). */
	private static volatile String current;

	/** The stored settings of a stack (its folder, _stack.xml or file), or null. */
	static AppSettings of(File stack){
		if(stack==null||!AppSettings.kept())return null;
		try{return AppSettings.of(stack);}catch(RuntimeException e){e.printStackTrace();return null;}
	}

	/** A stack opens in the card window: its own values apply from now on (before its window is sized). */
	static void apply(OStack stack){
		File f=StackTranslation.fileOf(stack);
		current=f==null?null:UiHost.get().launcherStoreIdentity(f);
		set(of(f));
	}
	/** The card window shows no stack any more: the shared values apply again. */
	static void clear(){current=null;set(null);}
	private static void set(AppSettings s){
		zoom=s==null?null:s.screenScale; // (PCARD.stackZoomChoice uses only a valid one)
		modifierKeys=s==null||s.modifierKeys==null||s.modifierKeys.isBlank()?null:s.modifierKeys;
		controlKeys=s==null?null:s.controlKeys;
		StackSpeed.set(s);
		CameraShake.off=s!=null&&Boolean.TRUE.equals(s.noShake); // (the player's "don't shake the screen")
		Reveals.instant=s!=null&&Boolean.TRUE.equals(s.instantText); // (the player's "show text at once": §6.4)
		Emitter3D.calm=s!=null&&Boolean.TRUE.equals(s.calmEffects); // (the player's "tone down flashy effects": PARTICLE-3D-SPEC-ja.md §7.3)
	}
	/** Whether {@code stack} is the stack open in the card window. */
	static boolean isOpen(File stack){String id=stack==null?null:UiHost.get().launcherStoreIdentity(stack);return id!=null&&id.equals(current);}

	/** The stack's settings were stored (its dialog's OK): the open stack takes them at once, the zoom too. */
	static void changed(File stack){
		if(!isOpen(stack))return;
		Integer oldZoom=zoom;
		set(of(stack));
		UiHost.get().stackSettingsApplied(!java.util.Objects.equals(oldZoom,zoom)); // held keys let go, the zoom at once
	}

	/** Whether the open stack's game controller is keys and mouse even while its scripts read it through action names
	 *  (INPUT-TOUCH-PWA-SPEC-ja.md §3.4; standard: not then) */
	static boolean gamepadKeysWithActions(){
		OStack shown=UiHost.get().cardWindowFrame()!=null?HZ.stack():null;
		if(current==null||shown==null)return false;
		AppSettings s=of(StackTranslation.fileOf(shown));
		return s!=null&&Boolean.TRUE.equals(s.gamepadKeys);
	}

	/** The player's own bindings for the stack's actions (INPUT-TOUCH-PWA-SPEC-ja.md §3.5), "" for none */
	/** The player's bindings while there is no settings store (-Dhz.launcher=false): for this session only, by the stack's file */
	private static final java.util.Map<String,String> sessionPlayerActions=new java.util.concurrent.ConcurrentHashMap<>();
	static String playerActions(OStack stack){
		File f=StackTranslation.fileOf(stack);
		if(f!=null&&!AppSettings.kept())return sessionPlayerActions.getOrDefault(f.getAbsolutePath(),"");
		AppSettings s=of(f);
		return s==null||s.playerActions==null?"":s.playerActions;
	}
	/** Keeps the player's own bindings for the stack in its Individual Stack Settings (empty: none) */
	static void savePlayerActions(OStack stack,String text){
		File f=StackTranslation.fileOf(stack);
		if(f==null)return;
		if(!AppSettings.kept()){ if(text==null||text.isEmpty())sessionPlayerActions.remove(f.getAbsolutePath()); else sessionPlayerActions.put(f.getAbsolutePath(),text); return; }
		try{
			AppSettings now=AppSettings.of(f);
			AppSettings s=now==null?new AppSettings():now.copy();
			s.playerActions=text==null||text.isEmpty()?null:text;
			AppSettings.put(f,s);
		}catch(RuntimeException e){e.printStackTrace();}
	}

	/** The game controller bindings of the open stack, or null to follow the preference. */
	static String gamepadMapping(){
		OStack shown=UiHost.get().cardWindowFrame()!=null?HZ.stack():null;
		if(current==null||shown==null)return null;
		AppSettings s=of(StackTranslation.fileOf(shown));
		return s==null?null:s.gamepadMapping;
	}

}
