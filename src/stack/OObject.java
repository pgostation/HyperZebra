import java.io.File;
import java.awt.Frame;
import java.awt.Rectangle;
import java.util.ArrayList;
import java.util.TreeSet;

import javax.swing.JDialog;
import javax.swing.JFrame;

public class OObject {
	/** Child elements a later HyperZebra wrote that this one does not know (XmlKeep): written back when the stack is saved. */
	java.util.List<XmlKeep.Node> keptXml;
	/** Made by spawn while playing (SPRITE-GAMELOOP-SPEC-ja.md §4.1: a sprite, a 3D node, a button, field or shape): never
	 *  saved, gone when its card is left */
	transient boolean spawned;
	/** In the way of those that walk by themselves: a sprite, button, field or shape of walk2D (PATHFINDING-2D-SPEC-ja.md §3.2),
	 *  a model3D of walk3D */
	boolean obstacle;
	/**
	 * A host font for a stack object's font name. The stacks were laid out with the classic Japanese system fonts, whose
	 * two-byte glyphs all take a full em: macOS's own "Osaka" is the proportional face (kana narrower than an em, full-width
	 * Latin such as "ＯＫ！" proportional), so text measured and drawn with it comes out narrower than on a Mac and the
	 * alignment shifts. It goes to a family whose two-byte glyphs take an em; "Osaka−等幅" (not a family name Java knows)
	 * goes to Osaka-Mono, whose metrics match its classic namesake. Other names are used as they are, unless the host has no
	 * family for them and the stack has the font itself ({@link StackStrikeFont}).
	 */
	static java.awt.Font stackFont(String name,int style,int size){
		java.awt.Font own=UiHost.get().stackStrikeFont(name,style,size);
		if(own!=null)return own;
		return new java.awt.Font(hostFamily(name),style,size);
	}
	/** A stack font at a size that may be fractional (a point size times a magnification such as 1.25). */
	static java.awt.Font stackFont(String name,int style,double size){
		if(size==HzMath.rint(size))return stackFont(name,style,(int)size);
		java.awt.Font own=UiHost.get().stackStrikeFont(name,style,size);
		if(own!=null)return own;
		return new java.awt.Font(hostFamily(name),style,(int)size).deriveFont((float)size);
	}
	private static final java.util.Map<String,String> hostFamilies=new java.util.concurrent.ConcurrentHashMap<String,String>();
	static String hostFamily(String name){
		if(name==null)return "";
		String family=hostFamilies.get(name);
		if(family==null){
			family=name;
			String lower=name.toLowerCase();
			if(lower.equals("osaka")){String f=availableFamily(JAPANESE_GOTHIC);if(f!=null)family=f;}
			else if(lower.startsWith("osaka")&&lower.endsWith("等幅")){String f=availableFamily("Osaka-Mono","Osaka−等幅","Osaka－等幅");if(f==null)f=availableFamily(JAPANESE_GOTHIC);if(f!=null)family=f;}
			else if(availableFamily(name)==null){String f=classicStandIn(lower);if(f==null)f=containedFamily(name);if(f!=null)family=f;}
			hostFamilies.put(name,family);
		}
		return family;
	}
	/** Whether the host has a family for this stack font name (itself or a stand-in, see {@link #hostFamily}) */
	static boolean hostHasFamily(String name){
		return name!=null && !name.isEmpty() && availableFamily(hostFamily(name))!=null;
	}
	/**
	 * A host family whose name is in a screen font's name: PostScript-era screen fonts carry a style prefix and suffix
	 * ("CB Futura CondensedBold", "B Helvetica Bold", "I Times Italic"), the family is the host's Futura (Magellan at Venus's
	 * title was drawn from the stack's FONT strike instead). The longest family found as whole words, 4 letters at least.
	 */
	private static String containedFamily(String name){ return UiHost.get().containedFamily(name); }
	private static final String[] JAPANESE_GOTHIC={"Hiragino Kaku Gothic ProN","Hiragino Sans","Hiragino Kaku Gothic Pro","Meiryo","MS Gothic","Noto Sans CJK JP","Noto Sans JP"};
	/**
	 * A host family for a classic Mac font the host does not have. Java turned such a name into its sans-serif Dialog: on
	 * this macOS there is no "Times" (only Times New Roman) nor "Courier", so trueHelp's Times 18 "trueColor" came out wider
	 * in Dialog, wrapped below its field and was gone (HC J-2.3 shows it). Null: no stand-in (the name is used as it is).
	 */
	private static String classicStandIn(String lower){
		switch(lower){
			case "times": case "new york": case "bookman": case "new century schlbk": case "palatino": case "toronto": case "athens":
				return availableFamily("Times New Roman","Times","Georgia","Palatino","Hiragino Mincho ProN");
			case "courier": case "monaco":
				return availableFamily("Courier New","Courier","Menlo","Monaco");
			case "helvetica": case "n helvetica narrow":
				return availableFamily("Helvetica","Helvetica Neue","Arial");
			case "avant garde":
				return availableFamily("Avenir","Century Gothic","Helvetica Neue","Helvetica","Arial");
			case "zapf chancery":
				return availableFamily("Apple Chancery","Zapfino");
			case "本明朝−ｍ": case "本明朝－ｍ": case "平成明朝": case "細明朝体": case "等幅明朝":
				return availableFamily("Hiragino Mincho ProN","Hiragino Mincho Pro","Yu Mincho","MS Mincho","Noto Serif CJK JP");
			case "平成角ゴシック": case "中ゴシック体": case "等幅ゴシック":
				return availableFamily(JAPANESE_GOTHIC);
		}
		return null;
	}
	private static String availableFamily(String... candidates){ return UiHost.get().availableFamily(candidates); }
	VisualEffects effects = VisualEffects.NONE;
	OObject parent=null;
	String objectType="";
	int id;
	String name="";
	/** The id of the panel (OPanel) of the same card or background a button, field or shape belongs to; 0 = none. */
	int panelId;
	/** The shared behavior (OBehavior id in its stack) of a button, field, shape or panel; 0: none */
	int behaviorId;
	/** Per object: the caches and script locals of its behavior's script while it runs here (TTalk.behaviorCode) */
	OObject behaviorCode;
	private String text="";
	boolean wrapFlag;
	ArrayList<String> scriptList;
	/** HyperCard 2.2+: the script compiled by an OSA component (AppleScript), kept as it was; null for HyperTalk. Such an
	 *  object has no handlers here (TTalk.ensureHandlerList) and scriptList holds only its stored source text, if any */
	OsaScript osaScript;
	TreeSet<String> handlerList;
	/** Script-level local/constant declarations of scriptList (TTalk.ScriptState); rebuilt when the script list is replaced */
	Object scriptState;
	/** User-defined (custom) properties set by scripts, by lower-case name (OpenXTalk: set the uLevel of this stack to 3); null while there are none */
	java.util.LinkedHashMap<String,String> userProps;
	/** A button, field or shape put in the card's 3D space (Part3DPlace, 3D-BASIC-SPEC-ja.md §4.6); null: on the screen */
	Part3DPlace place3d;
	String userProp(String name){ return userProps==null ? null : userProps.get(name.toLowerCase(java.util.Locale.ROOT)); }
	void setUserProp(String name,String value){
		if(userProps==null) userProps=new java.util.LinkedHashMap<String,String>();
		userProps.put(name.toLowerCase(java.util.Locale.ROOT), value);
		TUtil.userPropertyChanged(this);
	}
	/** The object's state machine (States, STATE-MACHINE-SPEC-ja.md): null until a script gives it a state */
	States.Rec stateRec;
	/** Writes the custom properties as <userProps><p n="name">value</p>…</userProps>, and the state and the states in the same
	 *  element after them (<state>walk</state><states>…</states>: an older HyperZebra reads only the <p>s); nothing when there
	 *  are none */
	void writeUserProps(XmlOut w) throws XmlException {
		boolean state = States.saved(this);
		if((userProps==null || userProps.isEmpty()) && !state) return;
		w.writeStartElement("userProps");
		if(userProps!=null) for(java.util.Map.Entry<String,String> e : userProps.entrySet()){
			w.writeStartElement("p"); w.writeAttribute("n", e.getKey()); w.writeCharacters(e.getValue()); w.writeEndElement();
		}
		if(state) States.write(this, w);
		w.writeEndElement();
	}
	/** Reads what writeUserProps wrote; the reader is at <userProps> and is left at its end */
	void readUserProps(XmlIn r) throws XmlException {
		while(r.hasNext()){
			int event=r.next();
			if(event==XmlIn.START_ELEMENT && r.getLocalName().equals("p")){
				String name=r.getAttributeValue(null,"n");
				String value=r.getElementText();
				if(name!=null){ if(userProps==null) userProps=new java.util.LinkedHashMap<String,String>(); userProps.put(name.toLowerCase(java.util.Locale.ROOT), value); }
			}else if(event==XmlIn.START_ELEMENT && (r.getLocalName().equals("state") || r.getLocalName().equals("states") || r.getLocalName().equals("stateTimeout"))){
				String element=r.getLocalName();
				States.read(this, element, r.getElementText());
			}else if(event==XmlIn.END_ELEMENT && r.getLocalName().equals("userProps")) break;
		}
	}
	/** See TTalk.handlerEntry */
	HandlerTable handlerTable;
	ArrayList<String>[] stringList;
	/** The compiled blocks of this script (TalkJit); dropped with the script. */
	TalkJit.ScriptCode jit;
	/** The functions a script of this object may have compiled in place (TalkJit.Inline.of): kept here, so they go with the object */
	TalkJit.InlineCache jitInlines;
	TalkWasmStatements.Cache wasmStatements;
	TalkWasmLoops.Cache wasmLoops;
	/** {@link hypertalk.TTalk}'s first declaring line of the words of each handler, by script line; for the lines of scopeOf */
	java.util.HashMap<String,Integer>[] scopeLines;
	Object scopeOf;
	ArrayList<TTalk.wordType>[] typeList;
	ArrayList<Integer> handlerLineList;
	/** a handler name with diacritical marks by the name without them, lower case (TTalk.ensureHandlerList); null when none */
	java.util.Map<String,String> markedHandlers;
	/** 実行時の構造キャッシュ(if文の構造、repeatの終わり、ハンドラ行の単語)。各項目は元の行の String と
	 *  同一かを確かめてから使うので、スクリプトが書き換わっても古い内容は使われない(TTalk.ControlCacheEntry) */
	java.util.concurrent.ConcurrentHashMap<Integer,Object> controlCache;
	/** 最後にスクリプトエラーになった行(scriptListの行番号、無ければ-1)とそのメッセージ。スクリプトエディタが赤く示す */
	int lastErrorLine = -1;
	String lastErrorMessage = null;
	/** What its lines did that is most likely a mistake while they ran (TalkWarnings); null when nothing. The Script Editor marks
	 *  the lines; a new script forgets them */
	java.util.ArrayList<TalkWarnings.Warning> runWarnings;
	/** デバッガのチェックポイント(scriptListの行番号)。無ければnull */
	TreeSet<Integer> checkpoints;
	private boolean visible=true;
	boolean enabled=true;
	
	/** Kinds of a deferred Swing update already queued for this part (PCARD.runOnEDTWhenShown under lock screen,
	 *  PCARD.runOnEDTDeferred for a hidden field's text). */
	volatile int queuedEdt;
	/** Kinds whose queued update the EDT is applying now, and kinds changed again meanwhile so that it runs once more
	 *  (PCARD.runOnEDTSoon: a second put while the EDT set the first text was lost from the view) */
	int applyingEdt, rerunEdt;
	int left=0; int top=0;
	int width=0; int height=0;

	/** The script this object had when its stack was closed (clean): a handler of it may still be running and call its own
	 *  functions (HyperCard Help's goExtrasStackInContext goes to Help Extras, then calls convertIDsToTitles) */
	ArrayList<String> retiredScriptList;

	public void clean(){
		parent = null;
		//objectType = null;
		if(scriptList!=null) retiredScriptList = scriptList;
		scriptList = null;
		stringList = null;
		typeList = null;
		handlerLineList = null;
		handlerList = null;
		controlCache = null;
		jit = null;
		wasmStatements = null; wasmLoops = null;
		HZ.scriptEpoch++;
	}
	
	public int getLeft(){
		return left;
	}
	public int getTop(){
		return top;
	}
	public int getWidth(){
		return width;
	}
	public int getHeight(){
		return height;
	}
	public boolean getVisible(){
		return visible;
	}
	/** The panel this button, field or shape belongs to, or null. */
	OPanel panel(){
		return panelId!=0 && parent instanceof OCardBase ? ((OCardBase)parent).panelById(panelId) : null;
	}
	/** Puts this button, field or shape into a panel of its own card or background (null takes it out). */
	public void setPanel(OPanel panel){
		if(!objectType.equals("button") && !objectType.equals("field") && !objectType.equals("shape")) return;
		int next = panel==null ? 0 : panel.id;
		if(next==panelId) return;
		panelId = next;
		partChanged();
		applyShown();
	}
	/** Whether it is drawn: its own visible, and its panel's (a hidden panel hides its members; their visible stays). */
	public boolean isShown(){
		if(!getVisible()) return false;
		OPanel p = panel();
		return p==null || p.getVisible();
	}
	/** Shows or hides the part's component as isShown says (a panel was hidden or shown, the part joined or left one). */
	void applyShown(){}
	void setVisibleInternal(boolean in){
		visible = in;
	}
	public String getText(){
		return text;
	}
	public String getShortShortName(){
		String sName = "";
		if(objectType.equals("stack")) sName += "stack";
		if(objectType.equals("background")) sName += "bg";
		if(objectType.equals("card")) sName += "cd";
		if(objectType.equals("button")) sName += "btn";
		if(objectType.equals("field")) sName += "fld";
		if(objectType.equals("panel")) sName += "panel";
		if(objectType.equals("shape")) sName += this instanceof OShape sh3 && sh3.scene3d!=null ? "scene3D" : "shape";
		if(name.equals("")) sName += " id "+id;
		else if(name.length()>9) sName += " \""+name.substring(0,8)+"...\"";
		else sName += " \""+name+"\"";
		return sName;
	}
	/** HyperTalkでの種類名: card button / bkgnd field / card / bkgnd / stack など */
	public String typeName(){
		String t = objectType.equals("background") ? "bkgnd" : objectType.toLowerCase();
		if(this instanceof OShape sh3 && sh3.scene3d!=null) t = "scene3D"; //a 3D scene part (a shape of kind scene3d)
		if((objectType.equals("button") || objectType.equals("field") || objectType.equals("panel") || objectType.equals("shape")) && parent!=null){
			if(parent instanceof OCardBase cb && cb.stack!=null && cb.stack.oxtOrigin){
				// OpenXTalk: its images and graphics are told apart by the name (the name of target is image "x")
				if(this instanceof OShape sh) return sh.texturePng!=null ? "image" : "graphic";
				return t; //button id 5 of card id 7
			}
			if(parent.objectType.equals("card")) t = "card "+t;
			else if(parent.objectType.equals("background")) t = "bkgnd "+t;
		}
		return t;
	}
	/** the name: card button "OK" / bkgnd field id 7 のように種類名と名前(無ければid) */
	public String getShortName(){
		if(name==null || name.isEmpty()) return getIdName();
		return typeName()+" \""+name+"\"";
	}
	/** 種類名 + id N */
	public String getIdName(){
		return typeName()+" id "+id;
	}
	/** the long name: stackまでの経路を付けた名前 */
	public String getLongName(){
		if(objectType.equals("stack")) return "stack \""+stackPathName()+"\"";
		OObject owner = longNameOwner();
		if(owner!=null) return getShortName()+" of "+owner.getLongName();
		return getShortName();
	}
	/** the long id: stackまでの経路を付けたid */
	public String getLongId(){
		if(objectType.equals("stack")) return getLongName();
		OObject owner = longNameOwner();
		if(owner!=null) return getIdName()+" of "+owner.getLongId();
		return getIdName();
	}
	/** the owner: カードならバックグラウンド、バックグラウンドならスタック、部品なら親。無ければnull */
	public OObject ownerObject(){
		if(objectType.equals("stack")) return null;
		if(!(this instanceof OCardBase) && (objectType.equals("card") || objectType.equals("background"))) return parent;
		if(objectType.equals("card")){
			OBackground bg = ((OCardBase)this).getBg();
			return bg!=null ? bg : ((OCardBase)this).stack;
		}
		if(objectType.equals("background")) return ((OCardBase)this).stack;
		return parent;
	}
	/** long name/long idでの上位オブジェクト。bg部品はカード経由(bkgnd field "x" of card id N of stack ...)で表す */
	private OObject longNameOwner(){
		if(objectType.equals("card") || objectType.equals("background")){
			return ((OCardBase)this).stack;
		}
		if(parent!=null && parent.objectType.equals("background")){
			OCard viewCard = ((OBackground)parent).viewCard;
			if(viewCard==null && Host.get().hasCardWindow() && HZ.stack()!=null && HZ.stack().curCard!=null &&
				HZ.stack().curCard.bgid==parent.id){
				viewCard = HZ.stack().curCard;
			}
			if(viewCard!=null) return viewCard;
		}
		return parent;
	}
	/**
	 * スタックのパス: "<volume>:<folder>:…:<stack>" (TTalk.macStackPath). Every long name under the stack ends with it, and the 3D
	 * physics sends collide3D with long names hundreds of times a step; macStackPath asks the file system for canonical paths
	 * (on Windows each one is a call to the disk: 300 bodies settling spent 130 ms a frame there), so the answer is kept for
	 * the same host path for up to a second (a disk image mounted over the stack's folder renames it within that).
	 */
	String stackPathName(){
		OStack st = (OStack)this;
		File file = UiHost.get().stackBundleHost(st.file); //a stack file (.hzb ZIP) is where its file is, not its working folder
		if(file==null) return name;
		String host = file.getPath();
		long now = System.nanoTime();
		OStack.PathMemo memo = st.pathMemo;
		if(memo!=null && memo.host().equals(host) && now-memo.at()>=0 && now-memo.at()<STACK_PATH_MEMO_NANOS) return memo.mac();
		String mac = TTalk.macStackPath(host);
		st.pathMemo = new OStack.PathMemo(host, mac, now);
		return mac;
	}
	private static final long STACK_PATH_MEMO_NANOS = 1_000_000_000L;

	/** A button, field or shape changed: its card or background has changes to save, unless it was spawned (not kept,
	 *  SPRITE-GAMELOOP-SPEC-ja.md §4.4) */
	final void partChanged(){
		if(!spawned && parent instanceof OCardBase ow) ow.changed = true;
	}
	public void setVisible(boolean in) {
		visible = in;
		partChanged();
	}
	public void setText(String in){
		text = in;
	}
	public void setTextInternal(String in){
		text = in;
	}
	public boolean hasCheckpoint(int line) {
		TreeSet<Integer> set = checkpoints;
		return set!=null && set.contains(line);
	}

	/** チェックポイントの設定/解除。設定後の状態を返す */
	public boolean toggleCheckpoint(int line) {
		if(checkpoints==null) checkpoints = new TreeSet<Integer>();
		if(checkpoints.remove(line)){
			if(checkpoints.isEmpty()) checkpoints = null;
			return false;
		}
		checkpoints.add(line);
		return true;
	}

	public void clearCheckpoints() {
		checkpoints = null;
	}

	/**
	 * スクリプトを保存し直したときに、チェックポイントを同じ内容の行へ付け替える。
	 * 同じ行番号の内容が変わっていなければそのまま、変わっていれば同じ内容の行のうち
	 * 一番近いものへ移し、見つからなければ捨てる。
	 */
	static TreeSet<Integer> remapCheckpoints(TreeSet<Integer> checkpoints,
			ArrayList<String> oldScript, ArrayList<String> newScript) {
		if(checkpoints==null || checkpoints.isEmpty()) return null;
		TreeSet<Integer> remapped = new TreeSet<Integer>();
		for(int line : checkpoints){
			if(line<0 || line>=oldScript.size()) continue;
			String text = oldScript.get(line).trim();
			if(line<newScript.size() && newScript.get(line).trim().equals(text)){
				remapped.add(line);
				continue;
			}
			if(text.isEmpty()) continue;
			int best = -1;
			for(int i=0; i<newScript.size(); i++){
				if(!newScript.get(i).trim().equals(text)) continue;
				if(best<0 || Math.abs(i-line)<Math.abs(best-line)) best = i;
			}
			if(best>=0) remapped.add(best);
		}
		return remapped.isEmpty() ? null : remapped;
	}

	@SuppressWarnings("unchecked")
	public void setScript(String str) {
		ArrayList<String> oldScript = scriptList==null ? new ArrayList<String>() : scriptList;
		//a new list: a handler of this object that is running keeps its own lines (AOL UserTracker: set script of me to it in
		//the button's mouseDown, whose next line was then read from the new 3-line script); set when it is whole, as the Script
		//Editor reads it on its own thread
		ArrayList<String> lines = new ArrayList<String>();
		
		//末尾の空行も残す(HyperCard: 「…end mouseUp」の後に空行のあるフィールドの内容を set the script すると、
		//the script もその空行で終わる)
		String[] strArray = str.split("\n", -1);
		for(int i=0; i<strArray.length; i++){
			lines.add(strArray[i]);
		}
		scriptList = lines;
		checkpoints = remapCheckpoints(checkpoints, oldScript, scriptList);
		lastErrorLine = -1;
		lastErrorMessage = null;
		runWarnings = null;
		
		stringList = new ArrayList[scriptList.size()];
		typeList = new ArrayList[scriptList.size()];
		handlerList = null;
		handlerLineList = null;
		controlCache = null;
		jit = null;
		wasmStatements = null; wasmLoops = null;
		HZ.scriptEpoch++;
		if(getClass()==OStack.class){
			((OStack)this).changed = true;
		}
		else if((getClass()==OCard.class || getClass()==OBackground.class)){
			((OCardBase)this).changed = true;
		}
		else partChanged();
		
		wrapFlag = false;
	}
}





//------------------------------------------

class OHyperCard extends OObject {
	static OHyperCard hc = new OHyperCard();
	
	//メイン
	public OHyperCard() {
    	objectType="hypercard";
	}
}

class OTitlebar extends OObject {
	static OTitlebar titlebar = new OTitlebar();
	
	//メイン
	public OTitlebar() {
    	objectType="titlebar";
	}
}

class OMenubar extends OObject {
	static OMenubar menubar = new OMenubar();
	
	//メイン
	public OMenubar() {
    	objectType="menubar";
	}

	//the visible of menuBar は実際のメニューバーの表示状態
	@Override
	public boolean getVisible(){
		Boolean shown = UiHost.get().menuBarShown();
		return shown==null ? super.getVisible() : shown;
	}
}

class OWindow extends OObject {
	static OWindow cdwindow;
	static OWindow msgwindow;
	static ArrayList<OWindow>list = new ArrayList<OWindow>();
	JFrame frame;
	JDialog dlog;
	/** the desktop's Picture or Palette window (GPictWindow), else null */
	Object gpw;
	/** A Picture or Palette window of the browser player (PictureWindows), else null */
	PictureWindows.Pict pict;
	String movieHandle;
	Rectangle unzoomedBounds;
	boolean zoomed;
	
	/** The card window of a player without Swing (the browser's, PlayerLoop): `the width of card window` and the like */
	static OWindow cardWindowWithoutFrame() {
		OWindow w = new OWindow();
		w.objectType = "window";
		w.name = "cd";
		cdwindow = w;
		list.add(w);
		return w;
	}
	private OWindow() {}

	/** The script's object for a Picture or Palette window of the browser player, listed */
	static OWindow ofPicture(PictureWindows.Pict p) {
		OWindow w = new OWindow();
		w.objectType = "window";
		w.pict = p;
		w.name = p.name;
		w.id = nextWindowId++;
		list.add(w);
		return w;
	}

	//メイン
	public OWindow(JFrame inframe, boolean isCdWindow) {
    	objectType="window";
    	frame = inframe;
    	if(isCdWindow){
    		cdwindow = this;
    		this.name = "cd";
    	}
    	else this.name = inframe.getTitle();
    	
    	list.add(this);
	}

	//メイン(Msg)
	public OWindow(JDialog inframe) {
    	objectType="window";
    	dlog = inframe;
    	this.name = inframe.getTitle();
    	
    	list.add(this);
	}
	
	/** A Picture or Palette window of the desktop (GPictWindow) named name */
	public OWindow(Object in_gpw, String name) {
    	objectType="window";
    	gpw = in_gpw;
    	this.name = name;
    	id = nextWindowId++; //window ID n で指せるように(openPalette/closePaletteの第2引数)
    	
		list.add(this);
	}

	private static int nextWindowId = 1;

	/** このGPictWindowを持つOWindow */
	static OWindow find(Object gpw) {
		for(OWindow w : list) if(w.gpw==gpw) return w;
		return null;
	}

	/** window ID n */
	static OWindow findById(int id) {
		for(OWindow w : list) if((w.gpw!=null || w.pict!=null || w.movieHandle!=null) && w.id==id) return w;
		return null;
	}

	/** Script-visible entry for a Movie XCMD playback (movie N / window "name"); TQTMovie sets gpw and id after making the window. */
	public OWindow(String in_name,String in_movieHandle) {
		objectType="window";
		name=in_name;
		movieHandle=in_movieHandle;
		list.add(this);
	}

	boolean isMovie() { return movieHandle!=null; }

	/** A window of the Picture XCMD (picture N of HyperCard 2.4): a picture window that is neither a palette nor a movie. */
	boolean isPicture() { return UiHost.get().isPicture(this); }

	/** the number of movies / movie N: the Movie XCMD's windows in the order they were opened */
	static ArrayList<OWindow> movies() { return UiHost.get().tQTMovieScriptWindows(); }

	/** the number of pictures / picture N: the Picture XCMD's windows in the order they were opened */
	static ArrayList<OWindow> pictures() {
		ArrayList<OWindow> out = new ArrayList<OWindow>();
		for(OWindow w : list) if(w.isPicture()) out.add(w);
		return out;
	}

	/** movie N / movie "name" / picture N / picture "name" (HyperCard 2.4: a movie is also found by its file name). null when there is none. */
	static OWindow findMovieOrPicture(boolean movie, String ref) {
		if(ref==null) return null;
		ref = ref.trim();
		ArrayList<OWindow> all = movie ? movies() : pictures();
		if(ref.matches("[0-9]+")){
			int n = Integer.parseInt(ref);
			return n>=1 && n<=all.size() ? all.get(n-1) : null;
		}
		if(movie) return UiHost.get().tQTMovieFindScriptWindow(ref);
		for(OWindow w : all) if(ref.equalsIgnoreCase(w.name)) return w;
		return null;
	}

	/** movie id N / picture id N */
	static OWindow findMovieOrPictureById(boolean movie, int id) {
		for(OWindow w : movie ? movies() : pictures()) if(w.id==id) return w;
		return null;
	}

	static OWindow findPaletteWindow(String name) { return UiHost.get().findPaletteWindow(name); }
	
	public void Command(String cmdStr) throws xTalkException { UiHost.get().Command(this, cmdStr); }

	/** Whether the window is showing (hide/show window set the real window, not the flag). */
	@Override public boolean getVisible(){
		if(pict!=null) return pict.visible;
		if(frame!=null || dlog!=null || gpw!=null) return UiHost.get().windowShowing(this);
		return super.getVisible();
	}

	public boolean isZoomed() {
		return zoomed;
	}

	public void setZoomed(boolean in) throws xTalkException { UiHost.get().setZoomed(this, in); }
	
	public void Close() { UiHost.get().Close(this); }

	void removeMovieRegistration(){list.remove(this);}
}

/**
 * window "X" of a 68K external (an XWindoid the external created with NewXWindow). HyperCard keeps a few properties of
 * such a window itself (rect, loc, visible, name, id, owner); every other property goes to the external as an
 * xGetPropEvt/xSetPropEvt, and "send" as an xSendEvt.
 */
class OXWindow extends OObject {
	/**
	 * The VM side of an external's window (Xcmd68k.ExternalWindow): what HyperCard keeps of it, and the events HyperCard sends
	 * the external about it as from its event loop. A call answers null (does nothing) once the window is gone; Failed is
	 * the VM's error while it handled the event.
	 */
	interface External {
		/** Its record (its WindowPtr): the id scripts name it by. */
		int id();
		/** Its title, place and size in the VM's global coordinates and whether it shows; null once it is gone. */
		Frame frame();
		/** The card window's top left in the external's global coordinates ({0,0} when it is not known). */
		int[] cardOrigin();
		/** The external that made it: its name, or the one its resource file's name gives. */
		String owner();
		void show(boolean visible) throws Failed;
		void move(int left,int top) throws Failed;
		/** Moves it and gives it a size in one event. */
		void setBounds(int left,int top,int width,int height) throws Failed;
		/** xSetPropEvt: true when the external took the property. */
		Boolean setProperty(String property,String value) throws Failed;
		/** xGetPropEvt: the external's value, null when it passes. */
		String getProperty(String property) throws Failed;
		/** xSendEvt: the external's return value. */
		String send(String message) throws Failed;
		/** xCloseEvt, then the window closes. */
		void closeFromScript() throws Failed;
	}
	/** An external window's title, rectangle and visibility at one moment. */
	static final class Frame {
		final String title;final int left,top,width,height;final boolean visible;
		Frame(String title,int left,int top,int width,int height,boolean visible){this.title=title;this.left=left;this.top=top;this.width=width;this.height=height;this.visible=visible;}
	}
	/** The VM's error while it handled an event for the window. */
	static final class Failed extends Exception {
		private static final long serialVersionUID=1L;
		Failed(String message,Throwable cause){super(message,cause);}
	}

	final External external;

	OXWindow(External external){
		objectType="window";
		this.external=external;
		Frame win=external.frame();
		this.name=win==null?"":win.title;
		this.id=external.id();
	}

	/** The external window titled {@code name}, or null (no external keeps one). */
	static OXWindow find(String name){
		// "" too: TrueIdle's window has no title, and its documented way to stop it is close window ""
		if(name==null||!UiHost.get().xcmd68kHasWindowSessions())return null;
		External w=UiHost.get().xcmd68kFindWindow(name);
		return w==null?null:new OXWindow(w);
	}

	/** The external window whose id (WindowPtr) is {@code id}, or null. */
	static OXWindow findById(int id){
		if(!UiHost.get().xcmd68kHasWindowSessions())return null;
		External w=UiHost.get().xcmd68kFindWindowById(id);
		return w==null?null:new OXWindow(w);
	}

	@Override
	public boolean getVisible(){Frame win=external.frame();return win!=null&&win.visible;}

	@Override
	public void setVisible(boolean in){
		try{
			if(offeredToExternal("visible",Boolean.toString(in)))return;
			external.show(in);
		}
		catch(Failed e){throw new RuntimeException(e.getMessage(),e);}
	}

	/**
	 * HyperCard asks the external first about the properties it keeps itself (HC J-2.3 measured, Oct 24 2026: set loc, hide/show
	 * and set visible each send an xSetPropEvt; reading rect/loc/visible sends an xGetPropEvt too, whose answer HyperZebra does
	 * not use - HyperCard's own values stand), and does its own part only when the external passes: ListTable positions its table and marks it ready to draw in its xSetPropEvt handler - without it the
	 * table windows stayed blank. True when the external took the property.
	 */
	private boolean offeredToExternal(String property,String value) throws Failed {
		Boolean handled=external.setProperty(property,value);
		return handled!=null&&handled;
	}


	/** The card window's top left in the external's global coordinates: HyperCard gives an external window's loc and rect
	 *  relative to it (HC J-2.3: UxProgressBar placed at card point 20,30 reads back loc 20,30, set the loc to 100,100 reads 100,100;
	 *  they were the VM's screen coordinates, 112,157 for the card's own corner). */
	private int[] cardOrigin(){return external.cardOrigin();}

	/** The property when HyperCard or the external knows it; an error for one neither does. */
	String getProperty(String property) throws xTalkException {
		String p=property.toLowerCase();
		Frame win=external.frame();
		if(win==null)throw new xTalkException("No such window: {0}", name);
		int[] o=p.equals("rect")||p.equals("rectangle")||p.equals("loc")||p.equals("location")||p.equals("topleft")||p.equals("bottomright")||p.equals("botright")||
			p.equals("left")||p.equals("top")||p.equals("right")||p.equals("bottom")?cardOrigin():null;
		int left=o==null?win.left:win.left-o[0],top=o==null?win.top:win.top-o[1];
		if(p.equals("rect")||p.equals("rectangle"))return left+","+top+","+(left+win.width)+","+(top+win.height);
		if(p.equals("loc")||p.equals("location")||p.equals("topleft"))return left+","+top;
		//topLeft/bottomRight of window wn (Macbeth: is the window on the screen?), and the sides
		if(p.equals("bottomright")||p.equals("botright"))return (left+win.width)+","+(top+win.height);
		if(p.equals("left"))return Integer.toString(left);
		if(p.equals("top"))return Integer.toString(top);
		if(p.equals("right"))return Integer.toString(left+win.width);
		if(p.equals("bottom"))return Integer.toString(top+win.height);
		if(p.equals("width"))return Integer.toString(win.width);
		if(p.equals("height"))return Integer.toString(win.height);
		if(p.equals("visible"))return Boolean.toString(win.visible);
		if(p.equals("name")||p.equals("long name")||p.equals("abbrev name")||p.equals("abbreviated name")||p.equals("abbr name"))return getShortName();
		if(p.equals("short name"))return name;
		if(p.equals("id")||p.equals("long id")||p.equals("short id")||p.equals("abbrev id"))return Integer.toString(id);
		if(p.equals("owner"))return owner();
		if(p.equals("zoomed"))return "false";
		if(p.equals("properties")){
			//the external's own list first (UxProgressBar, UxMovie document theirs); HyperCard's when it passes
			try{String v=external.getProperty(property);if(v!=null&&!v.isEmpty())return v;}catch(Failed e){}
			return "id\nname\nowner\nvisible\nrect\nloc";
		}
		try{
			String v=external.getProperty(property);
			if(v==null)throw new xTalkException("Window has no property {0}: {1}", property, name);
			return v;
		}
		catch(Failed e){throw new xTalkException("Cannot read {1} of window {0}: {2}", name, property, e.getMessage());}
	}

	/** Sets a property HyperCard keeps, else hands it to the external; an error when it passes the event. */
	void setProperty(String property,String value) throws xTalkException {
		String p=property.toLowerCase();
		if(external.frame()==null)throw new xTalkException("No such window: {0}", name);
		try{
			if(p.equals("visible")){setVisible(TUtil.propertyBoolean("visible",value));return;}
			if((p.equals("loc")||p.equals("location")||p.equals("rect")||p.equals("rectangle"))&&offeredToExternal(property,value))return; // the external's first (offeredToExternal)
			int[] o=cardOrigin(); // the values are relative to the card window, as HyperCard reads them (getProperty)
			if(p.equals("loc")||p.equals("location")||p.equals("topleft")){
				int[] v=numbers(value,2,"Coordinates are required here");
				external.move(v[0]+o[0],v[1]+o[1]);return;
			}
			Frame win=external.frame();
			if(p.equals("left")||p.equals("top")||p.equals("right")||p.equals("bottom")||p.equals("bottomright")||p.equals("botright")){
				//the window moves by its side or corner, keeping its size (HyperCard)
				int[] v=numbers(value,p.startsWith("bot")?2:1,"A number is required here");
				int left=p.equals("left")?v[0]+o[0]:p.equals("right")?v[0]+o[0]-win.width:p.startsWith("bot")?v[0]+o[0]-win.width:win.left;
				int top=p.equals("top")?v[0]+o[1]:p.equals("bottom")?v[0]+o[1]-win.height:p.startsWith("bot")?v[1]+o[1]-win.height:win.top;
				external.move(left,top);return;
			}
			if(p.equals("rect")||p.equals("rectangle")){
				int[] v=numbers(value,4,"A rectangle is required here");
				external.setBounds(v[0]+o[0],v[1]+o[1],v[2]-v[0],v[3]-v[1]);return;
			}
			Boolean handled=external.setProperty(property,value);
			if(handled==null||!handled)throw new xTalkException("Window has no property {0}: {1}", property, name);
		}
		catch(Failed e){throw new xTalkException("Cannot set {1} of window {0}: {2}", name, property, e.getMessage());}
	}

	/** the owner: the external's name, derived from its resource file name when needed. */
	private String owner(){return external.owner();}

	private static int[] numbers(String value,int count,String error) throws xTalkException {
		String[] parts=value.split(",");
		if(parts.length!=count)throw new xTalkException(error);
		int[] v=new int[count];
		try{for(int i=0;i<count;i++)v[i]=(int)Double.parseDouble(parts[i].trim());}
		catch(NumberFormatException e){throw new xTalkException(error);}
		return v;
	}

	/** send "message" to window "X": the external gets an xSendEvt; its return value is the result. */
	String send(String message) throws xTalkException {
		try{return external.send(message);}
		catch(Failed e){throw new xTalkException("Cannot send a message to window {0}: {1}", name, e.getMessage());}
	}

	/** close window "X": xCloseEvt, then the window closes. */
	void close() throws xTalkException {
		try{external.closeFromScript();}
		catch(Failed e){throw new xTalkException("Cannot close window {0}: {1}", name, e.getMessage());}
	}
}

class OMsg extends OObject {
	static OMsg msg = new OMsg();
	
	//メイン
	public OMsg() {
    	objectType="msg";
	}

	/** Whether the message box is shown (the field was never updated, so "the visible of msg" was always true) */
	@Override public boolean getVisible(){
		return UiHost.get().msgExists() ? UiHost.get().msgVisible() : super.getVisible();
	}
}

class OToolWindow extends OObject {
	static OToolWindow toolwindow = new OToolWindow();

	//メイン
	public OToolWindow() {
    	objectType="tool window";
	}

	/** Whether the Tools palette is shown ("get the visible of tool window": ShowDialog XCMD's PICT Maker card) */
	@Override public boolean getVisible(){
		return UiHost.get().toolPaletteVisible();
	}
}

class OPatternWindow extends OObject {
	static OPatternWindow patternwindow = new OPatternWindow();

	//本物のHyperCardのPatternsパレットに相当する独立ウインドウは無いため、
	//show/hideを例外にせず受け付けるだけのオブジェクト
	public OPatternWindow() {
    	objectType="pattern window";
	}
}

/**
 * HyperCard 2.x's own windoids that HyperZebra has no window for: "Scroll" (the card-scrolling palette) and "FatBits".
 * HyperCard lists them in the windows even while they are hidden, and stacks place or hide them at start-up
 * (Myst Preview: set the loc of window "scroll" to "-200,-200" / hide window "scroll"), so they keep the rect and
 * visibility a script gives them without showing anything.
 */
class OHcWindow extends OObject {
	static final OHcWindow scroll = new OHcWindow("Scroll", 0, 0, 120, 112);
	static final OHcWindow fatbits = new OHcWindow("FatBits", 0, 0, 64, 64);
	//the answer and ask dialogs (HC J-2.3 / 2.4 probe Oth25 Answer Window: the topLeft of window "Answer" is a point and a set one
	//is where the next dialog comes up, but there is no window "Answer" and the windows do not list them). HyperCard 10th
	//Anniversary: set the loc of window "answer" to 173,196 before an answer
	static final OHcWindow answer = new OHcWindow("Answer", 0, 0, 400, 120);
	static final OHcWindow ask = new OHcWindow("Ask", 0, 0, 335, 103);
	//the debugger's windows where there are none (the browser player, hz run): a script may show, place and fill them, nothing
	//comes up (show window "Variable Watcher"; set the hBarLoc of window "Variable Watcher" to 58)
	static final OHcWindow messageWatcher = new OHcWindow("Message Watcher", 0, 0, 240, 161);
	static final OHcWindow variableWatcher = new OHcWindow("Variable Watcher", 0, 0, 240, 161);
	boolean shown;
	/** the watchers: hideIdle, hideUnused, text, nextLine, hBarLoc and vBarLoc as scripts set them */
	final java.util.Map<String, String> settings = new java.util.HashMap<>();
	boolean isWatcher(){ return this==messageWatcher || this==variableWatcher; }
	/** a watcher's own property, or null */
	String setting(String property){
		if(!isWatcher()) return null;
		switch(property){
			case "hideidle": case "hideunused": return settings.getOrDefault(property, "false");
			case "hbarloc": case "vbarloc": return settings.getOrDefault(property, "0");
			case "text": case "nextline": return settings.getOrDefault("text", "");
		}
		return null;
	}
	boolean setSetting(String property, String value){
		if(setting(property)==null) return false;
		if(property.equals("nextline")){
			String text = settings.getOrDefault("text", "");
			if(text.length()>30000) text = text.substring(text.length()-20000);
			settings.put("text", text+value);
		}
		else settings.put(property, value);
		return true;
	}
	/** answer/ask: a script gave it a place (else the dialog is centred on the card window) */
	boolean placed;
	private OHcWindow(String name, int left, int top, int width, int height) {
		objectType="hc window";
		this.name=name;
		this.left=left;this.top=top;this.width=width;this.height=height;
	}
	static OHcWindow named(String n) {
		if(n==null) return null;
		n=n.trim();
		if(n.equalsIgnoreCase("scroll")) return scroll;
		if(n.equalsIgnoreCase("fatbits") || n.equalsIgnoreCase("fat bits")) return fatbits;
		if(n.equalsIgnoreCase("answer")) return answer;
		if(n.equalsIgnoreCase("ask")) return ask;
		if(n.equalsIgnoreCase("message watcher") || n.equals("メッセージ表示")) return messageWatcher;
		if(n.equalsIgnoreCase("variable watcher") || n.equals("変数表示")) return variableWatcher;
		return null;
	}
	/** the answer/ask dialog's window, which "there is a window" does not find */
	boolean isDialog(){ return this==answer || this==ask; }
	/** where a dialog of a stack's script comes up, in the card window's coordinates: the place a script gave it, or centred */
	java.awt.Point dialogTopLeft(int cardWidth, int cardHeight){
		return placed ? new java.awt.Point(left, top) : new java.awt.Point((cardWidth-width)/2, (cardHeight-height)/2);
	}
	@Override public boolean getVisible(){ return shown; }
	@Override public void setVisible(boolean visible){ shown=visible; }
	@Override public String getShortName(){ return "window \""+name+"\""; }
}

/** window "<stack>" of a stack open in another window (TTalk.windowStacks, shown by a GStackWindow): show/hide and visible */
class OStackWindow extends OObject {
	final String key;
	private OStackWindow(String key, String name) {
		objectType="stack window";
		this.key=key;
		this.name=name;
	}
	static OStackWindow named(String n) {
		if(n==null || n.trim().isEmpty()) return null;
		n=Platform.get().normalize(n.trim(), UnicodeNorm.Form.NFC);
		if(n.toLowerCase(java.util.Locale.ROOT).endsWith(".hzb")) n=n.substring(0, n.length()-4);
		synchronized(TTalk.windowStacks){
			for(String k : TTalk.windowStacks.keySet()){
				String title=TTalk.windowStackTitles.get(k);
				if(title==null) title=k.substring(k.lastIndexOf(':')+1);
				title=Platform.get().normalize(title, UnicodeNorm.Form.NFC);
				if(title.equalsIgnoreCase(n)) return new OStackWindow(k, title);
			}
		}
		return null;
	}
	@Override public boolean getVisible(){ return UiHost.get().gStackWindowIsShown(key); }
	@Override public void setVisible(boolean visible){ UiHost.get().gStackWindowSetShown(key, visible); }
	@Override public String getShortName(){ return "window \""+name+"\""; }
}

//"pattern N"(1〜40): ツールパレットのパターンそのもの。HyperTalkから
//中身を読み書きするためのオブジェクト(the imageData / the text / the width /
//the height of pattern 3)。
class OPattern extends OObject {
	final int index; //0始まり
	public OPattern(int index){
		objectType="pattern";
		this.index=index;
	}
	@Override
	public String getShortName(){
		return "pattern "+(index+1);
	}
	java.awt.image.BufferedImage image(){ return UiHost.get().image(this); }
	void setImage(java.awt.image.BufferedImage image){ UiHost.get().setImage(this, image); }
}

class OPicture extends OObject {
	OCardBase parent;
	//メイン
	public OPicture(OCardBase prt) {
    	objectType="picture";
    	parent = prt;
		super.parent = prt;
	}
	
	@Override
	public boolean getVisible(){
		return parent.showPict;
	}
	
	@Override
	public void setVisible(boolean in){
		parent.showPict = in;
		if(HZ.lockedScreen==false){
			UiHost.get().repaintStackFrame(parent.stack);
		}
	}
}

class OMenu extends OObject {
	MMenu menu;

	//メイン
	public OMenu(MMenu menu) {
    	objectType="menu";
    	this.menu = menu;
    	this.name = TTalk.scriptMenuName(menu);
	}

	//メニューの名前はメニュータイトルそのもの("menu \"X\""のような修飾は付かない)。
	//これが無いと"get the name of menu N"が"Menu id 0"のような値を返してしまい、
	//"create menu \"LOADING\"..repeat..if it = \"LOADING\" then exit repeat.."
	//のようなメニュー再構築の定番処理が永久ループになってしまう
	@Override
	public String getShortName(){
		return TTalk.scriptMenuName(menu);
	}
}


//menuItem N of menu X。実体は MenuNodes.get().cardMenuBar() 側のJMenuItem
class OMenuItem extends OObject {
	MMenu menu;
	int index; //ポップアップ内の位置(0始まり、区切り線も数える)

	public OMenuItem(MMenu menu, int index) {
		objectType="menuItem";
		this.menu = menu;
		this.index = index;
		MMenuItem mi = item();
		this.name = mi==null ? "-" : TTalk.scriptMenuItemText(menu, mi);
	}

	MMenuItem item() {
		if(menu==null || index<0 || index>=menu.getPopupMenu().getComponentCount()) return null;
		MComponent c = menu.getPopupMenu().getComponent(index);
		return (c instanceof MMenuItem) ? (MMenuItem)c : null;
	}

	/** The separator at this position ("-" item), or null */
	MComponent separator() {
		if(menu==null || index<0 || index>=menu.getPopupMenu().getComponentCount()) return null;
		MComponent c = menu.getPopupMenu().getComponent(index);
		return (c instanceof MMenuItem) ? null : c;
	}

	@Override
	public String getShortName(){
		MMenuItem mi = item();
		return mi==null ? "-" : TTalk.scriptMenuItemText(menu, mi);
	}
}

class OMonitor extends OObject {
	static OMonitor monitor = new OMonitor();
	
	//メイン
	public OMonitor() {
    	objectType="monitor";
	}
}
