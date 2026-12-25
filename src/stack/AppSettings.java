import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * The settings of one 68K program or stack that override HyperZebra's (Application Settings…, Individual Stack Settings…):
 * null fields follow the defaults. The desktop keeps them in the launcher's store (LauncherStore, launcher.properties);
 * the core reads and keeps them through UiHost, so the player and hz (which keep none) need no launcher.
 */
public final class AppSettings {
	/** 1, 4, 8, 16 or 32; null follows the VM setting. */
	public Integer depth;
	/** "" for the largest screen of the time, "display" for the whole display, "640x480" ...; null follows the VM setting. */
	public String screenSize;
	/** 1 or 2; null follows the VM setting. */
	public Integer screenScale;
	/** A game screen (a chosen size smaller than the display) at the display's top left (true) or centre (false); null follows the VM setting. */
	public Boolean screenTopLeft;
	/** The smooth zoom (SmoothZoom.OFF/BRESENHAM/BICUBIC/SCALE2X/AUTO); null follows the Mac application settings. */
	public Integer smoothZoom;
	public Boolean wideDialogs;
	/** Control-arrow and the other system shortcuts go to the program while Control is held (macOS); null follows the preference. */
	public Boolean controlKeys;
	/** A stack: the game controller is keys and mouse (GamepadHost) even while its scripts read it through action names;
	 *  null: not then (INPUT-TOUCH-PWA-SPEC-ja.md §3.4) */
	public Boolean gamepadKeys;
	/** a stack's "don't shake the screen" (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §5.2): its shakes keep still; null: they shake */
	public Boolean noShake;
	/** the player's "show text at once" (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.4) */
	public Boolean instantText;
	/** the player's "tone down flashy effects" (PARTICLE-3D-SPEC-ja.md §7.3): fewer, dimmer 3D particles */
	public Boolean calmEffects;
	/** A stack: the player's own bindings for its actions, lines "name: bindings" (INPUT-TOUCH-PWA-SPEC-ja.md §3.5) */
	public String playerActions;
	/** A stack: the folder it was last exported to as a Godot project (GodotExportMenu); while it is set, the Script
	 *  Editor marks the lines that do not run in Godot (GODOT-INTEROP-SPEC-ja.md §7.7). null: never exported here */
	public String godotFolder;
	public Boolean realSpeed;
	/** A fixed instruction rate in MIPS, 0.1 or more (a machine of the time from GAppSettingsDialog.SPEED_MIPS, e.g. 2 =
	 *  "Classic Macintosh", a 68000 at 8 MHz for programs that pace themselves by busy loops, Seven Dice; or a rate the
	 *  user typed); null follows realSpeed. */
	public Double mips;
	/** The program's own game controller bindings (GamepadHost.Mapping.format()); null follows the preference. */
	public String gamepadMapping;
	/** A fat program (68K and PowerPC code): true runs its PowerPC code; null follows the default (PowerPC, -Dhzppc.fat=false for 68K). */
	public Boolean powerPC;
	/** PowerPC code through the JIT compiler (PpcJit: true) or the interpreter alone (false); null follows the Mac application settings. */
	public Boolean ppcJit;
	/** The host keys that stand for Command, Option and Control in this program (ModifierKeys.format()); null follows the default. */
	public String modifierKeys;
	/** The System version the program sees (Gestalt sysv, SysVersion), 0x0755 or 0x0922; null follows the standard (Mac OS 9.2.2). */
	public Integer systemVersion;
	/** The language of the System the program sees (Toolbox68k.applicationEncoding): "English" (a U.S. System) or "Japanese"
	 *  (KanjiTalk: Shift-JIS, Osaka, itl region verJapan); null follows HyperZebra's language. The U.S. QuarkXPress 3.31
	 *  refuses a Japanese System ("can't be run on this System. [4]"). */
	public String language;
	/** Access outside the program's folders (Sandbox): "ask", "allow" (always) or "deny" (always); null follows the preference. */
	public String accessPolicy;
	/** The program changes nothing outside HyperZebra HD but what the user picks in its Save dialog (Sandbox); null = no. */
	public Boolean readOnly;
	/** Translation of what the program shows (VMTranslation): on/off, the target and source languages ("auto" source:
	 *  found from the program's texts) and the engine; null follows the Mac application settings (source: auto). */
	public Boolean translate;public String translateTo,translateFrom,translateEngine;
	/** Its translated resources (ResourceTranslation, made by "Resource Translation…"): false = run with its own resources;
	 *  null = use them when there are some for the language it is translated into. */
	public Boolean translatedResources;
	/** A stack: false = the text in its pictures is not translated (PictureTranslation); null = it is, when the stack is. */
	public Boolean translatePictures;
	/** Folders the user allowed the program to use ("Allow Its Folder and Below"), as "level\tpath" (Sandbox.Level). */
	public final List<String> grants=new ArrayList<String>();
	/** Its font substitutions (Fonts68k.Substitution, as Font Patchin' made them), as "original\treplacement" family names:
	 *  the program's text in the first is drawn in the second (an English iTunes's Lucida Grande in Osaka). */
	public final List<String> fontSubstitutions=new ArrayList<String>();
	/** A copy of these settings (another program file gets them: a working copy, a moved program). */
	public AppSettings copy(){
		AppSettings c=new AppSettings();c.depth=depth;c.screenSize=screenSize;c.screenScale=screenScale;c.screenTopLeft=screenTopLeft;c.smoothZoom=smoothZoom;c.wideDialogs=wideDialogs;c.controlKeys=controlKeys;c.gamepadKeys=gamepadKeys;c.playerActions=playerActions;c.godotFolder=godotFolder;
		c.noShake=noShake;c.instantText=instantText;c.calmEffects=calmEffects;c.realSpeed=realSpeed;c.mips=mips;c.gamepadMapping=gamepadMapping;c.powerPC=powerPC;c.ppcJit=ppcJit;c.modifierKeys=modifierKeys;c.systemVersion=systemVersion;c.language=language;
		c.accessPolicy=accessPolicy;c.readOnly=readOnly;c.grants.addAll(grants);c.fontSubstitutions.addAll(fontSubstitutions);
		c.translate=translate;c.translateTo=translateTo;c.translateFrom=translateFrom;c.translateEngine=translateEngine;c.translatedResources=translatedResources;c.translatePictures=translatePictures;return c;
	}
	/** Takes what this program has not set from {@code other} (a moved program's old settings onto the new place's). */
	public void fillFrom(AppSettings o){
		if(depth==null)depth=o.depth;if(screenSize==null)screenSize=o.screenSize;if(screenScale==null)screenScale=o.screenScale;if(screenTopLeft==null)screenTopLeft=o.screenTopLeft;if(smoothZoom==null)smoothZoom=o.smoothZoom;if(wideDialogs==null)wideDialogs=o.wideDialogs;
		if(controlKeys==null)controlKeys=o.controlKeys;if(gamepadKeys==null)gamepadKeys=o.gamepadKeys;if(noShake==null)noShake=o.noShake;if(instantText==null)instantText=o.instantText;if(calmEffects==null)calmEffects=o.calmEffects;if(playerActions==null)playerActions=o.playerActions;if(godotFolder==null)godotFolder=o.godotFolder;if(realSpeed==null&&mips==null){realSpeed=o.realSpeed;mips=o.mips;}if(gamepadMapping==null)gamepadMapping=o.gamepadMapping;
		if(powerPC==null)powerPC=o.powerPC;if(ppcJit==null)ppcJit=o.ppcJit;if(modifierKeys==null)modifierKeys=o.modifierKeys;if(systemVersion==null)systemVersion=o.systemVersion;if(language==null)language=o.language;
		if(accessPolicy==null)accessPolicy=o.accessPolicy;if(readOnly==null)readOnly=o.readOnly;
		if(translate==null)translate=o.translate;if(translateTo==null)translateTo=o.translateTo;if(translateFrom==null)translateFrom=o.translateFrom;if(translateEngine==null)translateEngine=o.translateEngine;
		if(translatedResources==null)translatedResources=o.translatedResources;
		if(translatePictures==null)translatePictures=o.translatePictures;
		for(String g:o.grants)if(!grants.contains(g))grants.add(g);
		if(fontSubstitutions.isEmpty())fontSubstitutions.addAll(o.fontSubstitutions);
	}
	public boolean isEmpty(){return noShake==null&&instantText==null&&calmEffects==null&&accessPolicy==null&&readOnly==null&&grants.isEmpty()&&fontSubstitutions.isEmpty()&& depth==null&&screenSize==null&&screenScale==null&&screenTopLeft==null&&smoothZoom==null&&wideDialogs==null&&controlKeys==null&&gamepadKeys==null&&playerActions==null&&godotFolder==null&&realSpeed==null&&mips==null&&gamepadMapping==null&&powerPC==null&&ppcJit==null&&modifierKeys==null&&systemVersion==null&&language==null&&translate==null&&translateTo==null&&translateFrom==null&&translateEngine==null&&translatedResources==null&&translatePictures==null;}

	/** The settings kept for a program or stack (by its file, folder or _stack.xml), or null when it has none or nothing keeps them */
	public static AppSettings of(File file){ return file==null ? null : UiHost.get().appSettingsOf(file); }
	/** Keeps them for the program or stack (empty ones are dropped); nothing when nothing keeps them */
	public static void put(File file, AppSettings settings){ if(file!=null) UiHost.get().appSettingsPut(file, settings); }
	/** Whether settings are kept at all (the launcher's store in use: not in the player, hz, the tests or -Dhz.launcher=false) */
	public static boolean kept(){ return UiHost.get().appSettingsKept(); }
}
