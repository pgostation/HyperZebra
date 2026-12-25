import java.awt.Color;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Dimension;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Toolkit;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.HashMap;

import javax.imageio.ImageIO;
import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JToggleButton;
import javax.swing.border.EmptyBorder;

public class TUtil {
	static TUtil tutil = new TUtil();

	//classic Mac OSがQuickDraw内蔵で提供していた標準カーソル（1=Ibeam, 2=cross, 3=plus, 4=watch）。
	//スタック自身のリソースフォークには含まれない（Toolboxが直接持っていたため）ので、
	//現行OSのカーソルに読み替える。
	static final HashMap<Integer,Integer> CLASSIC_MAC_CURSOR_IDS = new HashMap<Integer,Integer>();
	static {
		CLASSIC_MAC_CURSOR_IDS.put(0, Cursor.DEFAULT_CURSOR);   //arrow
		CLASSIC_MAC_CURSOR_IDS.put(1, Cursor.TEXT_CURSOR);      //iBeam
		CLASSIC_MAC_CURSOR_IDS.put(2, Cursor.CROSSHAIR_CURSOR); //cross
		CLASSIC_MAC_CURSOR_IDS.put(3, Cursor.CROSSHAIR_CURSOR); //plus(表計算用の十字)
		CLASSIC_MAC_CURSOR_IDS.put(4, Cursor.WAIT_CURSOR);      //watch
	}



	static final HashMap<String,String> compatibilityProperties = new HashMap<String,String>();
	/** reset printing: the print properties back to HyperCard's defaults (大福帳 resets them before it prints). */
	static void resetPrinting(){
		compatibilityProperties.put("printmargins", "0,0,0,0"); //HyperCardの既定値
		compatibilityProperties.put("printtextalign", "left");
		compatibilityProperties.put("printtextfont", "Geneva");
		compatibilityProperties.put("printtextheight", "16");
		compatibilityProperties.put("printtextsize", "10"); //HyperCardの既定値
		compatibilityProperties.put("printtextstyle", "plain");
	}
	static {
		//the address: zone:computer:program, HyperCard's network address for program-to-program messages (HC 2.2 measured in the VM:
		//"*:HyperZebra:HyperCard" with the computer name of the VM's Sharing Setup; Rinaldi's PPCList demo reads its defaults from it)
		compatibilityProperties.put("address", "*:"+ClassicMac.COMPUTER_NAME+":HyperCard");
		compatibilityProperties.put("blindtyping", "false");
		compatibilityProperties.put("brush", "8"); //HyperCard の既定のブラシ(丸)
		compatibilityProperties.put("centered", "false");
		compatibilityProperties.put("checkmark", "✓");
		compatibilityProperties.put("cmdchar", "⌘");
		compatibilityProperties.put("commandchar", "⌘");
		compatibilityProperties.put("cursor", "hand");
		compatibilityProperties.put("debugger", "false");
		compatibilityProperties.put("dialingtime", "30");
		compatibilityProperties.put("dialingvolume", "3");
		compatibilityProperties.put("environment", "development");
		compatibilityProperties.put("longwindowtitles", "false");
		compatibilityProperties.put("lockrecent", "false");
		compatibilityProperties.put("markchar", "✓");
		compatibilityProperties.put("menumessage", "");
		compatibilityProperties.put("menumsg", "");
		compatibilityProperties.put("multiple", "false");
		resetPrinting();
		compatibilityProperties.put("reporttemplates", "");
		compatibilityProperties.put("scripteditor", "false");
		compatibilityProperties.put("scriptinglanguage", "HyperTalk");
		compatibilityProperties.put("soundchannel", "1");
		compatibilityProperties.put("textalign", "left");
		compatibilityProperties.put("textheight", "16"); //HyperCard の既定(ペイントの文字の行の高さ)
		compatibilityProperties.put("textarrows", "false"); //HyperCardの既定値
		compatibilityProperties.put("navigationarrows", "true"); //OpenXTalk: the arrows of the stack window (accepted, not drawn)
		compatibilityProperties.put("randomseed", "0"); //OpenXTalk: random() and any go by it once set (HzRandom)
		compatibilityProperties.put("usesystemdate", "false"); //OpenXTalk: accepted, dates are always the system's
		compatibilityProperties.put("defaultfolder", "");
		compatibilityProperties.put("dialogdata", ""); //OpenXTalk: the answer of the last dialog, kept
		compatibilityProperties.put("tooltipdelay", "500"); //OpenXTalk: accepted
		compatibilityProperties.put("beepsound", "System"); //OpenXTalk: accepted; the beep is the system's
		compatibilityProperties.put("beeploudness", "100");
		compatibilityProperties.put("beepduration", "500");
		compatibilityProperties.put("beeppitch", "1000");
		compatibilityProperties.put("lockcursor", "false"); //OpenXTalk: accepted, the cursor is HyperZebra's own
		compatibilityProperties.put("tracedelay", "0");
		compatibilityProperties.put("usermodify", "false"); //HyperCardの既定値
	}

	/** the traceDelay等、値を保持するだけの互換プロパティの現在値 */
	/** the soundChannel is the first one again (the stack closed) */
	static void resetSoundChannel() { compatibilityProperties.put("soundchannel", "1"); }
	static String compatibilityProperty(String name) {
		String value = compatibilityProperties.get(name.toLowerCase(java.util.Locale.ROOT));
		return value==null ? "" : value;
	}

	/** The ticks: the same count as an external's TickCount (Toolbox68k.tickCount, 16_666_667 ns a tick from the same origin). */
	/** one tick (1/60 s) in nanoseconds: the ticks and wait N ticks count with it */
	static final long TICK_NANOS = 16_666_667L;
	/** the ticks, on the clock wait uses (Platform: the player's host clock in the browser) */
	static long currentTicks() {
		return Math.floorDiv(Platform.get().nanoTime(), TICK_NANOS);
	}

	static Point getCardOriginOnScreen() { return UiHost.get().getCardOriginOnScreen(); }

	/**
	 * The card window's rect in global (screen) coordinates, as HyperCard gives it: the part of the card the window shows,
	 * without the title bar and (Windows/Linux) the in-window menu bar. It used to be the OWindow's own left/top/width/height,
	 * which nothing sets, so "the rect of the card window" was 0,0,0,0 and a stack that sets the window from it (Slot Machine:
	 * set the rect of the card window to item 1 of r, item 2 of r, item 1 of r + 336, item 4 of r) shrank it to its title bar.
	 */
	static java.awt.Rectangle cardWindowRect() { return UiHost.get().cardWindowRect(); }

	/** Moves/sizes the card window so that the card part it shows is {@code r} (global coordinates); the frame keeps its
	 *  title bar, menu bar and borders around it. */
	static void setCardWindowRect(java.awt.Rectangle r) { UiHost.get().setCardWindowRect(r); }

	/** Geometry properties of the card window (left, top, right, bottom, width, height, rect, loc/topLeft, bottomRight), or null.
	 *  The loc of a window is its top-left corner (HyperCard). */
	static String cardWindowProperty(String prpty) {
		java.awt.Rectangle r = externalGlobal(cardWindowRect());
		switch(prpty){
			case "rect": case "rectangle": return r.x+","+r.y+","+(r.x+r.width)+","+(r.y+r.height);
			case "left": return Integer.toString(r.x);
			case "top": return Integer.toString(r.y);
			case "right": return Integer.toString(r.x+r.width);
			case "bottom": return Integer.toString(r.y+r.height);
			case "width": return Integer.toString(r.width);
			case "height": return Integer.toString(r.height);
			case "loc": case "location": case "topleft": return r.x+","+r.y;
			case "bottomright": case "botright": return (r.x+r.width)+","+(r.y+r.height);
			default: return null;
		}
	}

	/** Sets a geometry property of the card window; false when the property is not one of them. */
	static boolean setCardWindowProperty(String prpty, String value) throws xTalkException {
		if(cardWindowProperty(prpty)==null) return false; //zoomed や visible などは従来どおり(値を数値として読まない)
		String[] items = value.split(",");
		int[] v = new int[items.length];
		try{
			for(int i=0; i<items.length; i++) v[i] = (int)Double.parseDouble(items[i].trim());
		}catch(NumberFormatException e){
			throw new xTalkException("A number is required here");
		}
		ExternalFrame frame = currentFrame(); //the externals' classic screen while one is up (scriptsFrame)
		java.awt.Rectangle r = frame!=null ? frame.toGuest().apply(cardWindowRect()) : toLogicalGlobal(cardWindowRect());
		switch(prpty){
			case "rect": case "rectangle":
				if(v.length!=4) throw new xTalkException("A rectangle is required here");
				r = new java.awt.Rectangle(v[0], v[1], v[2]-v[0], v[3]-v[1]); break;
			case "loc": case "location": case "topleft":
				if(v.length!=2) throw new xTalkException("Coordinates are required here");
				r.setLocation(v[0], v[1]); break;
			case "bottomright": case "botright":
				if(v.length!=2) throw new xTalkException("Coordinates are required here");
				r.setSize(v[0]-r.x, v[1]-r.y); break;
			case "left": case "top": case "right": case "bottom": case "width": case "height":
				if(v.length!=1) throw new xTalkException("A number is required here");
				if(prpty.equals("left")) r.x = v[0];
				else if(prpty.equals("top")) r.y = v[0];
				else if(prpty.equals("right")) r.x = v[0]-r.width;
				else if(prpty.equals("bottom")) r.y = v[0]-r.height;
				else if(prpty.equals("width")) r.width = v[0];
				else r.height = v[0];
				break;
			default: return false;
		}
		setCardWindowRect(frame!=null ? frame.hostRect(r) : toPhysicalGlobal(r));
		return true;
	}

	/**
	 * The screen an external sees while it evaluates an expression (EvalExpr), when that is not the display: a 68K external's VM
	 * on a small card window gets a classic screen round it (ExternalScreenArea), so `the rect of the card window` and
	 * `the screenRect` must be in that screen's coordinates - Apple's PlotPICT clipped to them (nothing drawn), DragRect took them
	 * as its limit and MonitorConfig("CardWindow") found the card on no monitor. {@code toGuest} maps a display rectangle to the
	 * external's global coordinates; null = the scripts' own coordinates.
	 */
	record ExternalFrame(java.awt.Rectangle screen, java.util.function.UnaryOperator<java.awt.Rectangle> toGuest,
			java.util.function.UnaryOperator<java.awt.Rectangle> toHost) {
		ExternalFrame(java.awt.Rectangle screen, java.util.function.UnaryOperator<java.awt.Rectangle> toGuest){ this(screen, toGuest, null); }
		/** The display rectangle showing a rectangle of the external's global coordinates: toHost, or toGuest undone (it is a
		 *  shift and a scale away from the display's coordinates) */
		java.awt.Rectangle hostRect(java.awt.Rectangle guest) {
			if(toHost!=null) return toHost.apply(guest);
			final int far = 100000; //far off any window, where toGuest is the plain shift and scale
			java.awt.Rectangle g = toGuest.apply(new java.awt.Rectangle(-far, -far, far, far));
			double scale = g.width>0 ? g.width/(double)far : 1;
			int x = (int)Math.round(-far+(guest.x-g.x)/scale), y = (int)Math.round(-far+(guest.y-g.y)/scale);
			return new java.awt.Rectangle(x, y, (int)Math.round(guest.width/scale), (int)Math.round(guest.height/scale));
		}
	}
	static final ThreadLocal<ExternalFrame> externalFrame = new ThreadLocal<ExternalFrame>();
	/**
	 * The classic screen the 68K externals see, for the scripts too while one is up (null otherwise; set by the VM side, see
	 * ExternalScreenArea): HyperCard has one coordinate system, so a card-window rect an external hands back (Process Monitor's
	 * resizeHCWindow, resizeWindow XFCN: "64,106,576,504" for set the rect of card window to it) and one a script hands an
	 * external (Semi-Modal Window Demo: Window "…",top+50,… from the rect of card window: "off the screen") must agree. Stacks
	 * that run no external on a small card window never get one, so they keep the display's coordinates.
	 */
	static volatile java.util.function.Supplier<ExternalFrame> scriptsFrame;
	private static volatile boolean scriptsFrameLoaded;
	/** The frame the asker's global coordinates are in: the external's own during its EvalExpr, else the scripts' (null = the display) */
	static ExternalFrame currentFrame() {
		ExternalFrame frame = externalFrame.get();
		if(frame!=null) return frame;
		java.util.function.Supplier<ExternalFrame> shared = scriptsFrame;
		if(shared==null && !scriptsFrameLoaded){
			//the VM side sets it when its class loads, which was at the first external's VM: Semi-Modal Window Demo's first click
			//(before any external ran) got display coordinates
			scriptsFrameLoaded = true;
			try{ Class.forName("ExternalScreenArea"); }catch(Throwable e){}
			shared = scriptsFrame;
		}
		if(shared==null) return null;
		try{ return shared.get(); }catch(RuntimeException e){ return null; }
	}
	/** A display rectangle in the global coordinates of whoever asks: the external's screen during its EvalExpr, else the scripts'. */
	static java.awt.Rectangle externalGlobal(java.awt.Rectangle r) {
		ExternalFrame frame = currentFrame();
		return frame!=null ? frame.toGuest().apply(r) : toLogicalGlobal(r);
	}

	/** A screen rectangle in the global coordinates scripts see: at a zoom the screen is the smaller Mac screen it magnifies
	 *  (the screenRect, the card window's rect), so a script that sets the card window to its card size and centres it in the
	 *  screenRect (Myst Preview: width 544, loc (item 3 of the screenRect - 544) div 2) gets the whole card, centred. */
	static java.awt.Rectangle toLogicalGlobal(java.awt.Rectangle r) {
		int left = Host.get().toLogical(r.x), top = Host.get().toLogical(r.y);
		return new java.awt.Rectangle(left, top, Host.get().toLogical(r.x+r.width)-left, Host.get().toLogical(r.y+r.height)-top);
	}
	/** The screen pixels of a rectangle in the scripts' global coordinates ({@link #toLogicalGlobal}). */
	static java.awt.Rectangle toPhysicalGlobal(java.awt.Rectangle r) {
		int left = Host.get().toPhysical(r.x), top = Host.get().toPhysical(r.y);
		return new java.awt.Rectangle(left, top, Host.get().toPhysical(r.x+r.width)-left, Host.get().toPhysical(r.y+r.height)-top);
	}

	/** set loc of the tool window が位置を決めた直後の show では既定の位置へ戻さない */
	static boolean toolWindowPlaced;

	/** Screen point of the card window's content (below the title bar and, on Windows/Linux, the in-window
	 *  menu bar): the origin of the card-window coordinates picture/movie/external windows are placed in. */
	static Point windowOrigin() { return UiHost.get().windowOrigin(); }

	/** スタックを移動したときの初期化: userModify は別のスタックへ行くと false に戻る(HyperCard) */
	static void resetStackProperties() {
		compatibilityProperties.put("usermodify", "false");
	}

	static boolean propertyBoolean(String name, String value) throws xTalkException {
		if(value.equalsIgnoreCase("true")) return true;
		if(value.equalsIgnoreCase("false")) return false;
		throw new xTalkException("{0} requires true or false", name);
	}

	static double propertyNumber(String name, String value) throws xTalkException {
		try{
			return Double.parseDouble(value.trim());
		}catch(NumberFormatException|NullPointerException err){
			throw new xTalkException("Specify a number for {0}", name);
		}
	}

	static int propertyInteger(String name, String value) throws xTalkException {
		try{
			return (int)Double.parseDouble(value);
		}catch(NumberFormatException err){
			throw new xTalkException("Specify a number for {0}", name);
		}
	}

	private static String textAlignName(int align) {
		if(align==1) return "center";
		if(align==2) return "right";
		return "left";
	}

	private static int textAlignValue(String value) throws xTalkException {
		value = value.trim(); //HyperCard J-2.3 takes " center" and "right " (Practical XFCNs' Draw Tree: item 4 of "Geneva, 9, 9, center")
		if(value.equalsIgnoreCase("left")) return 0;
		if(value.equalsIgnoreCase("center")) return 1;
		if(value.equalsIgnoreCase("right")) return 2;
		throw new xTalkException("textAlign requires left, center or right");
	}

	/** The textFont of the paint text: HyperCard's own font until a script sets one (HC J-2.3 answers Osaka, also after
	 *  set textFont to empty), Geneva on a Roman system. */
	static String paintTextFont() {
		String font = UiHost.get().paintTextFontSetting();
		if(font!=null && !font.isEmpty()) return font;
		OStack st = HZ.stack();
		return st!=null && st.legacyTextEncoding==StackTextEncoding.JAPANESE ? "Osaka" : "Geneva";
	}

	static String textStyleName(int style) {
		if(style==0) return "plain";
		StringBuilder result = new StringBuilder();
		String[] names = {"bold","italic","underline","outline","shadow","condense","extend","group"};
		for(int i=0; i<names.length; i++){
			if((style & (1<<i))!=0){
				if(result.length()>0) result.append(',');
				result.append(names[i]);
			}
		}
		return result.toString();
	}

	static int textStyleValue(String value) {
		if(value.equalsIgnoreCase("plain")) return 0;
		int style = 0;
		String lower = value.toLowerCase();
		if(lower.contains("bold")) style |= 1;
		if(lower.contains("italic")) style |= 2;
		if(lower.contains("underline")) style |= 4;
		if(lower.contains("outline")) style |= 8;
		if(lower.contains("shadow")) style |= 16;
		if(lower.contains("condense")) style |= 32;
		if(lower.contains("extend")) style |= 64;
		if(lower.contains("group")) style |= 128;
		return style;
	}

	//フォーカスのあるフィールドを探す。無ければ最後にクリックしたフィールドを返す
	//クリック位置の語の範囲[start,end)。クリックした文字がGroupスタイルなら、
	//空白をまたいでもGroupスタイルが続く範囲全体(HyperCardのclickText/clickChunk)
	static final int GROUP_STYLE = 128;
	/** clickedTextRange for a hit already made ({character, right of it, lines below}, OField.hitTestClick's form: the browser
	 *  player's comes from CardRenderer.hitClick); jpWords: a Japanese stack's words also end where 1- and 2-byte characters meet */
	static int[] clickedTextRange(OField field, String text, int[] hit, boolean jpWords) {
		int pos = hit[0];
		if(pos<0 || pos>=text.length()) return null;
		if(text.charAt(pos)=='\n') return new int[]{pos, pos+1, 1}; //空行
		if(hit[1]!=0 && (pos+1==text.length() || text.charAt(pos+1)=='\n')) return new int[]{pos+1, pos+2, 1};
		//Groupスタイルの空白はグループの一部、そうでない空白はその1文字で clickText は空(HyperCard J-2.3、probe F Click Space)。
		//以前は空白で clickChunk が空になり、京大カードの mouseDown の get the textStyle of chunkClicked がエラーになっていた
		boolean group = (field.textStyleAt(pos).style & GROUP_STYLE)!=0;
		if(!group && clickSpace(text.charAt(pos))) return new int[]{pos, pos+1, 1};
		int start=pos, end=pos+1;
		if(group){
			while(start>0 && text.charAt(start-1)!='\n' && (field.textStyleAt(start-1).style & GROUP_STYLE)!=0) start--;
			while(end<text.length() && text.charAt(end)!='\n' && (field.textStyleAt(end).style & GROUP_STYLE)!=0) end++;
		}else{
			//日本語のスタックでは1バイト文字と2バイト文字の境目でも語が切れる(HyperCard J の word と同じ)
			boolean jp = jpWords && HZ.stack()!=null && HZ.stack().legacyTextEncoding==StackTextEncoding.JAPANESE;
			boolean wide = TTalk.isDoubleByteChar(text.charAt(pos));
			while(start>0 && !clickSpace(text.charAt(start-1)) && !(jp && TTalk.isDoubleByteChar(text.charAt(start-1))!=wide)) start--;
			while(end<text.length() && !clickSpace(text.charAt(end)) && !(jp && TTalk.isDoubleByteChar(text.charAt(end))!=wide)) end++;
		}
		return new int[]{start, end};
	}

	/** A space that ends the clicked word. The ideographic space is not one: in HyperCard J-2.3 a click anywhere on "攻　撃"
	 *  (the space too) gives the clickText "攻　撃", although word 1 of it is "攻" (ブレイヴパーソン's battle commands "攻　撃" and
	 *  status "体　力" are tested with "is"; HZ gave "攻" and the attack command did nothing). */
	private static boolean clickSpace(char c){
		return c!='　' && Character.isWhitespace(c);
	}

	/** clickedLineRef for a hit already made (clickedTextRange's); localY: the click below the field's top, card pixels */
	static String clickedLineRef(OField field, String text, int[] hit, boolean byScript, int localY){
		int line = 1;
		if(hit[0]>=0){
			for(int i=0; i<hit[0] && i<text.length(); i++) if(text.charAt(i)=='\n') line++;
			if(!field.autoSelect || byScript) line += hit[2]; //click at below a list: "line 4" (HC J-2.3 probe D Click List)
		}else{
			//まだ描かれていない(当たり判定の箱が無い)フィールド: 行の高さで数える
			int lineHeight = field.lineHeight();
			line = Math.max(1, (localY - OField.textTopMargin(1, field.wideMargins))/lineHeight + 1);
			int lineCount = 1;
			for(int i=0; i<text.length(); i++) if(text.charAt(i)=='\n') lineCount++;
			if(field.autoSelect && line>lineCount) line = lineCount;
		}
		return "line "+line+" of "+fieldNumberRef(field);
	}

	/** the selectedLine of <field>: "line N [to M] of card field N", empty without a selection. A list field (autoSelect)
	 *  always gives the range form, "line 3 to 3 of card field 2" for one line (HyperCard J-2.3 / 2.4). */
	static String fieldSelectedLineRef(OField f){
		if(f.tableStyle || f.outlineStyle) return f.tableSelectedLine(fieldNumberRef(f));
		if(f.getSelectedLine()>0) return "line "+f.getSelectedLine()+(f.autoSelect ? " to "+f.getSelectedLine() : "")+" of "+fieldNumberRef(f);
		if(UiHost.get().fieldHasView(f) && f.view().getSelectionEnd()>f.view().getSelectionStart()){
			String text = f.getText();
			int s0 = f.view().getSelectionStart(), e0 = f.view().getSelectionEnd();
			int first=1, last=1;
			for(int i=0; i<text.length() && i<e0; i++){ if(text.charAt(i)=='\n'){ if(i<s0) first++; if(i<e0-1) last++; } }
			return first==last && !f.autoSelect ? "line "+first+" of "+fieldNumberRef(f) : "line "+first+" to "+last+" of "+fieldNumberRef(f);
		}
		return "";
	}

	/** "card field N" / "bkgnd field N"(HyperCardのselectedField等の形式) */
	/** 表の選択行を"2,5,7"で */
	static String tableRowList(OField field){
		StringBuilder sb = new StringBuilder();
		for(int row : field.selectedRows){ if(sb.length()>0) sb.append(','); sb.append(row); }
		return sb.toString();
	}

	/** "3" / "2,5,7" / "2 to 4" / "line 2 to 4 of card field 1" / empty → 行番号(1..rowCount) */
	static int[] parseRowList(String value, int rowCount) throws xTalkException {
		java.util.TreeSet<Integer> rows = new java.util.TreeSet<Integer>();
		if(value==null) return new int[0];
		String v = value.trim().toLowerCase();
		int of = v.indexOf(" of ");
		if(v.startsWith("line ")) v = v.substring(5, of>0 ? of : v.length()).trim();
		if(!v.isEmpty()){
			for(String part : v.split(",")){
				String p = part.trim();
				if(p.isEmpty()) continue;
				String[] range = p.split("\\s+to\\s+");
				try{
					int a = Integer.parseInt(range[0].trim());
					int b = range.length>1 ? Integer.parseInt(range[1].trim()) : a;
					for(int r=Math.min(a,b); r<=Math.max(a,b); r++) if(r>=1 && r<=rowCount) rows.add(r);
				}catch(NumberFormatException e){
					throw new xTalkException("Specify line numbers like \"3\", \"2,5\" or \"2 to 4\"");
				}
			}
		}
		int[] result = new int[rows.size()];
		int i = 0;
		for(int r : rows) result[i++] = r;
		return result;
	}

	/** HyperCard copies the part's rectangle of the card into the window when it is shown or hidden on the card on show and
	 *  the screen is not locked - also when it was visible already: a 68K external that hooked that copy (ColorizeHC) draws
	 *  its pictures there. G'S LAIR adds the monsters' pictures and then shows their buttons, which its saved battle card
	 *  has visible: the first battle stayed black. */
	static boolean partRedrawnByExternal(OObject part){ return UiHost.get().partRedrawnByExternal(part); }

	/** Shows or hides a part ({@code change}) as HyperCard does: when an external draws the card window on HyperCard's copy
	 *  (see {@link #partRedrawnByExternal}) the window goes from the old picture straight to what the external draws on the
	 *  copy. Swing painted the part in between (its repaint) with the external's old drawing over it: G'S LAIR's opaque white
	 *  monster button flashed white at every show of the blinking after a hit. */
	private static void showOrHidePart(OObject part, Runnable change){
		UiHost.get().partShownOrHidden(part);
		if(!partRedrawnByExternal(part)){
			change.run();
			//the copy puts the card back over what an external drew in that rectangle (UxMaruPeke's ○×)
			if(!HZ.lockedScreen && Host.get().hasCardWindow() && HZ.stack()!=null && (part.parent==HZ.stack().curCard || HZ.stack().curCard!=null && part.parent==HZ.stack().curCard.bg))
				UiHost.get().cardWindow68kPartCopied(part.top, part.left, part.top+part.height, part.left+part.width);
			return;
		}
		UiHost.get().cardWindow68kHoldScreen();
		try{
			change.run();
			UiHost.get().xcmd68kRedrawHookedCards(HZ.stack(), part.top, part.left, part.top+part.height, part.left+part.width);
		}finally{ UiHost.get().cardWindow68kReleaseScreen(); }
	}

	/** Properties whose change HyperCard draws by copying the part's rectangle of its card into the window (see
	 *  {@link #partChangedOnScreen}); "visible" has its own copy (showOrHidePart). */
	private static final java.util.Set<String> REDRAWN_PART_PROPERTIES = java.util.Set.of(
		"text", "label", "hilite", "highlight", "highlite", "hilight", "name", "icon", "textstyle", "textfont", "textsize", "textalign",
		"textheight", "style", "rect", "rectangle", "loc", "location", "left", "top", "right", "bottom", "width", "height",
		"topleft", "bottomright", "showname", "enabled", "color", "backcolor", "hilitecolor", "scroll", "showlines", "family",
		"widemargins", "locktext", "autohilite");
	/** When a hooked card was last redrawn for a part change and when a part last changed (System.nanoTime), the parts'
	 *  rectangle still to redraw, its stack. */
	static long partRedrawnAt, partChangedAt;
	static java.awt.Rectangle pendingPartRedraw;
	static OStack pendingPartStack;
	static java.util.concurrent.ScheduledExecutorService partRedrawTimer;
	/** Changes this close together (a repeat loop of puts) are drawn together, once: a tick, a refresh of the Mac's screen
	 *  (ColorHCテクニカル's bird walked at 24 frames a second with 40 ms, at the screen's rate in HyperCard). */
	static final long PART_REDRAW_INTERVAL_MS = 17;

	static void partChangedOnScreen(OObject part){ partChangedOnScreen(part, null); }
	/**
	 * A part of the card on show changed while the screen is not locked (put into a field, set the hilite of a button…): HyperCard
	 * redraws it in its copy of the card and copies that rectangle into the window with CopyBits, which a 68K external that hooked
	 * the copy colours (ColorizeHC's coloured card kept the old field text and a washed-out button); a part that moved has its
	 * rectangle {@code before} copied too. The first change is drawn at once; further ones within {@link #PART_REDRAW_INTERVAL_MS}
	 * are drawn together with the first change after it, here on the script's thread, at the same point of the script as
	 * HyperCard's copy: the external's pictures go to the window only then. Drawn at some moment from a thread of its own, the copy
	 * fell between ColorizeHC "Erase" and "Add" of ColorHCテクニカル's walking bird (Erase, Add, set top in a loop) and showed it
	 * gone until the next copy. Only when the script changes no part any more is what is left drawn by a timer.
	 * A change on the event thread (the user scrolled a field) is drawn from the timer's thread: the external's session may be
	 * held by a call that waits for the event thread.
	 */
	static void partChangedOnScreen(OObject part, java.awt.Rectangle before){ UiHost.get().partChangedOnScreen(part, before); }
	static synchronized java.util.concurrent.ScheduledExecutorService partRedrawTimer(){
		if(partRedrawTimer==null) partRedrawTimer = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(task -> {
			Thread th = new Thread(task, "HyperZebra part redraw"); th.setDaemon(true); return th; });
		return partRedrawTimer;
	}
	static void schedulePartRedraw(long ms){
		partRedrawTimer().schedule(TUtil::flushPartRedraw, Math.max(1, ms), java.util.concurrent.TimeUnit.MILLISECONDS);
	}
	/** The timer: the parts left to redraw, once the script has changed none for an interval (until then its next change draws them). */
	private static void flushPartRedraw(){
		java.awt.Rectangle r; OStack stack;
		synchronized(TUtil.class){
			if(pendingPartRedraw==null) return;
			long quiet = (System.nanoTime()-partChangedAt)/1_000_000L;
			if(quiet < PART_REDRAW_INTERVAL_MS){ schedulePartRedraw(PART_REDRAW_INTERVAL_MS-quiet); return; }
			r = pendingPartRedraw; stack = pendingPartStack; pendingPartRedraw = null; pendingPartStack = null; partRedrawnAt = System.nanoTime();
		}
		//locked since (unlock screen redraws the whole card), or another stack now
		if(HZ.lockedScreen || !Host.get().hasCardWindow() || HZ.stack()!=stack) return;
		try{ UiHost.get().xcmd68kRedrawHookedCards(stack, r.y, r.x, r.y+r.height, r.x+r.width); }
		catch(RuntimeException e){ System.err.println("[xcmd] the card's redraw failed: "+e); }
	}

	private static StackTextEncoding scriptEncoding(){
		OStack st = Host.get().hasCardWindow() ? HZ.stack() : null;
		return st!=null && st.legacyTextEncoding!=null ? st.legacyTextEncoding : HCData.currentEncoding;
	}

	/** The character the byte 128-255 stands for in the stack's text encoding, or null (a lead byte of a two-byte code). */
	static String legacyChar(int b){
		StackTextEncoding enc = scriptEncoding();
		if(enc==null) return null;
		try{
			String s = enc.decode(new byte[]{(byte)b});
			if(s.length()!=1 || s.charAt(0)=='\uFFFD' || s.charAt(0)=='?') return null;
			return s;
		}catch(RuntimeException e){ return null; }
	}

	/** The character in the stack's text encoding (one or two bytes), or null when it has none. */
	static byte[] legacyBytes(char c){
		StackTextEncoding enc = scriptEncoding();
		if(enc==null) return null;
		try{ return enc.encode(String.valueOf(c)); }
		catch(Exception e){ return null; }
	}

	/** Whether the parentheses outside quoted strings pair up. */
	static boolean parenthesesBalanced(String s){
		int depth = 0;
		boolean quoted = false;
		for(int i=0; i<s.length(); i++){
			char c = s.charAt(i);
			if(c=='"') quoted = !quoted;
			else if(!quoted && c=='(') depth++;
			else if(!quoted && c==')' && --depth<0) return false;
		}
		return depth==0;
	}

	/** A value of max/min/average/sum: empty or blanks count as 0 (HyperCard J-2.3: max(-3, " ") = 0, average(empty, 4) = 2) */
	private static double blankZero(String v){
		return v.trim().isEmpty() ? 0 : Double.valueOf(v);
	}

	static String fieldNumberRef(OField field){
		OCardBase owner = field.parent instanceof OCardBase ? (OCardBase)field.parent : null;
		if(owner==null || owner.fldList==null) return field.getShortName(); //a card not loaded (HTML TagWriter's palette)
		int n = -1;
		for(int i=0; i<owner.fldList.size(); i++){ if(owner.fldList.get(i).id==field.id){ n = i+1; break; } }
		if(n<0) return field.getShortName();
		return (owner.objectType.equals("background") ? "bkgnd field " : "card field ")+n;
	}

	/** The selection is the message box's: no field has one and a script selected its text */
	static boolean messageBoxSelected(){
		return UiHost.get().msgExists() && UiHost.get().msgVisible() && UiHost.get().msgHasArea() && (UiHost.get().msgSelectionEnd()>UiHost.get().msgSelectionStart() || UiHost.get().msgTypedInto());
	}

	static OField findFocusedOrClickedField(){
		OField found = HZ.clickField;
		//select コマンドやクリックで決まったフィールドを優先する(フォーカスの移動は非同期なので)
		if(found!=null && UiHost.get().fieldHasView(found)) return found;
		for(int i=0; i<HZ.stack().curCard.fldList.size(); i++){
			OField field = HZ.stack().curCard.fldList.get(i);
			JComponent compo = field.getComponent();
			if(UiHost.get().focusOwner(compo)) found = field;
		}
		if(HZ.stack().curCard.bg!=null) for(int i=0; i<HZ.stack().curCard.bg.fldList.size(); i++){ //(a card built without one)
			OField field = HZ.stack().curCard.bg.fldList.get(i);
			JComponent compo = field.getComponent();
			if(UiHost.get().focusOwner(compo)) found = field;
		}
		return found;
	}

	/** The field the global selectedChunk, selectedLine, selectedLoc… speak of: a list field's line is no selection of text */
	static OField selectionField(){
		OField field = findFocusedOrClickedField();
		return field!=null && field.isListField() ? null : field;
	}

	/** The number of controlKey for Control and a key: a letter's control code (Control-A 1 … Control-Z 26, as [ \\ ] ^ _ give
	 *  27-31), another key's own character code (Control-8 is 56). HyperWrite's controlKey handler picks its menu items by it
	 *  (2 Bold, 3 Copy, 46 for Control-period …). c is the key's character or, on the desktop, its key code (the same for these). */
	static int controlKeyNumber(int c){
		if(c>='a' && c<='z') return c-96;
		if(c>='@' && c<='_') return c-64;
		return c;
	}

	private static final String[] STYLE_MENU_ITEMS = {"plain","bold","italic","underline","outline","shadow","condense","extend","group"};
	/** doMenu of an item of HyperCard's Style menu (Plain, Bold … Group) on the selected text, as choosing it: Plain takes every
	 *  style off, another one comes off when every selected character has it, else every one gets it (HyperWrite's Style menu
	 *  sends doMenu "Bold" after select). False for another item or without selected text. */
	static boolean styleSelectedText(String item){
		if(item==null) return false;
		String it = item.trim().toLowerCase(java.util.Locale.ROOT);
		int k = java.util.Arrays.asList(STYLE_MENU_ITEMS).indexOf(it);
		if(k<0) return false;
		OField field = selectionField();
		if(field==null || !UiHost.get().fieldHasView(field)) return false;
		int start = field.view().getSelectionStart(), end = field.view().getSelectionEnd();
		if(end<=start) return false;
		final int bit = k==0 ? 0 : 1<<(k-1);
		boolean all = true;
		for(int pos=start; pos<end && all; pos++) if((field.textStyleAt(pos).style&bit)==0) all = false;
		final boolean off = all;
		field.restyleText(start, end, spec -> spec.style = bit==0 ? 0 : off ? spec.style&~bit : spec.style|bit);
		if(field.view().getSelectionStart()!=start || field.view().getSelectionEnd()!=end) field.view().select(start, end);
		field.view().repaint();
		return true;
	}

	/** A number followed at once by a character that is neither a letter, a digit, a space nor HyperTalk punctuation */
	private static final java.util.regex.Pattern NUMBER_THEN_STRAY_SIGN =
		java.util.regex.Pattern.compile(Platform.get().regex("[0-9][^\\s\\p{L}\\p{N}_.,+\\-*/^&=<>≠≤≥()\"]"));

	/** math functions that read their arguments as numbers (TTalk.rawArgsFor) */
	private static final java.util.Set<String> RAW_NUMBER_ARGS = new java.util.HashSet<String>(java.util.Arrays.asList(
		"abs","atan","acos","asin","cos","exp","exp1","exp2","ln","ln1","log2","round","sin","sqrt","tan","trunc","annuity","compound",
		"average","max","min","sum"));

	/** one-number math functions whose empty argument is 0 (HyperCard J-2.3: ln(empty) = -INF, exp(empty) = 1, abs(empty) = 0) */
	private static final java.util.Set<String> EMPTY_IS_ZERO = new java.util.HashSet<String>(java.util.Arrays.asList(
		"abs","atan","cos","exp","exp1","exp2","ln","ln1","log2","random","round","sin","sqrt","tan","trunc"));

	/** trunc/round of SANE's NAN/INF: HyperCard converts them to a 32-bit integer (NAN = 0 in J-2.3), null for other values */
	/** trunc/round give a 32-bit integer: beyond it the value saturates (HC J-2.3 probes D Nan Int / E MathInf, Oct 13 2026:
	 *  trunc(3000000000) = 2147483647, trunc(3000000000.5) too; NAN = -2147483648, as the PowerPC/SANE conversions do) */
	/** round(v, places): v to that many decimal places (negative: to tens, hundreds...), halves away from zero. Through the
	 *  decimal text, so that 1.005 or 2.675 written in a script round as they read (1.01, 2.68), not by their binary value */
	static double roundPlaces(double v,int places){
		if(Double.isNaN(v)||Double.isInfinite(v))return v;
		return new java.math.BigDecimal(Double.toString(v)).setScale(places,java.math.RoundingMode.HALF_UP).doubleValue();
	}
	static String int32Saturated(double whole){
		if(whole>2147483647d) return "2147483647";
		if(whole<-2147483648d) return "-2147483648";
		return wholeNumberString(whole);
	}

	private static final java.util.regex.Pattern SANE_NAN = java.util.regex.Pattern.compile("(?i)NAN(\\(\\d*\\))?|NaN"),
		SANE_INF = java.util.regex.Pattern.compile("(?i)\\+?INF|\\+?Infinity"), SANE_MINUS_INF = java.util.regex.Pattern.compile("(?i)-INF|-Infinity");
	static String saneIntegerOf(String param){
		String t = param.trim();
		//every form has an n: an ordinary number answers at once (round/trunc run per sprite and frame; a regex compiled for
		//each of the three checks was most of round's cost)
		if(t.indexOf('n')<0 && t.indexOf('N')<0) return null;
		if(SANE_NAN.matcher(t).matches()) return "-2147483648";
		if(SANE_INF.matcher(t).matches()) return "2147483647";
		if(SANE_MINUS_INF.matcher(t).matches()) return "-2147483648";
		return null;
	}

	//HyperTalk内蔵関数
	public static Result CallSystemFunction(String message, String[] params, OObject target, MemoryData memData, boolean isFunc)
		throws xTalkException 
	{
		//a built-in function or property was read: how a caught command writes an object in its params (HyperCard J-2.3)
		if(message!=null) BuiltinCommandMessage.noteProperty(message.toLowerCase(java.util.Locale.ROOT));
		//a closure as a built-in's argument would be read as text (length(c), c's chars…): TalkClosure
		if(params!=null) for(String p : params) if(p!=null && p.length()>0 && p.charAt(0)=='\u001f' && TalkClosure.isToken(p)) throw TalkClosure.asText();
		//the clickNode3D / clickPoint3D / clickNormal3D (3D-BASIC-SPEC-ja.md §4.4), the shaders3D: the 3D functions read with "the"
		if(message!=null && isFunc && (params==null || params.length==0) && message.equalsIgnoreCase("clicksprite")){
			Result rs = new Result();
			rs.theResult = SpriteLayer.clickSprite();
			rs.ret = 0;
			return rs;
		}
		if(message!=null && isFunc && (params==null || params.length==0) && (message.toLowerCase(java.util.Locale.ROOT).startsWith("click") || message.equalsIgnoreCase("shaders3d")) && Scene3DWords.handles(message, true)){
			Result r3 = new Result();
			r3.theResult = Scene3DWords.run(message, params==null ? new String[0] : params);
			r3.ret = 0;
			return r3;
		}
		String[] raw = TTalk.rawArgsFor(params);
		if(raw!=null && message!=null && RAW_NUMBER_ARGS.contains(message.toLowerCase(java.util.Locale.ROOT))){
			//math functions take a computed argument at full precision (HyperCard: round(cos(pi/2)*1000000000) = 0)
			params = params.clone();
			for(int k=0; k<params.length && k<raw.length; k++) if(raw[k]!=null) params[k] = raw[k];
		}
		if(params!=null && params.length==1 && params[0]!=null && params[0].trim().isEmpty() && EMPTY_IS_ZERO.contains(message.toLowerCase(java.util.Locale.ROOT))){
			params = new String[]{"0"}; //abs(empty) = 0 (HyperCard J-2.3)
		}
		try{
			return callSystemFunction1(message, params, target, memData, isFunc);
		}catch(NumberFormatException e){
			//空の引数は 0(HyperCard J-2.3: ln(empty) = -INF, exp(empty) = 1, abs(empty) = 0。Periodic Table の Convert)
			boolean blank = false;
			String[] zeroed = params==null ? null : params.clone();
			if(zeroed!=null) for(int i=0; i<zeroed.length; i++) if(zeroed[i]!=null && zeroed[i].trim().isEmpty()){ zeroed[i] = "0"; blank = true; }
			if(blank){
				try{ return callSystemFunction1(message, zeroed, target, memData, isFunc); }
				catch(NumberFormatException e2){ /* below */ }
			}
			//a whole number written with the numberFormat's decimals: param(1) under set numberFormat to "0.00" is param("1.00")
			//(HyperCard passes the number; umich Archivist/Exercise Log: if param(1) is not "script" then pass set)
			String[] whole = zeroed==null ? null : zeroed.clone();
			boolean changed = false;
			if(whole!=null) for(int i=0; i<whole.length; i++){
				String w = whole[i]==null ? null : wholeNumberText(whole[i]);
				if(w!=null && !w.equals(whole[i])){ whole[i] = w; changed = true; }
			}
			if(changed){
				try{ return callSystemFunction1(message, whole, target, memData, isFunc); }
				catch(NumberFormatException e2){ /* below */ }
			}
			//exp("abc"): 数値でない引数はスクリプトのエラー(以前は Java の例外がハンドラを抜けていた)
			throw new xTalkException("{0} requires a number", message);
		}
	}

	/** "1.00" → "1" (a number with a whole value written with decimals), null for text or other numbers */
	private static String wholeNumberText(String text){
		String t = text.trim();
		if(t.indexOf('.')<0 || !TTalk.isNumberString(t)) return null;
		try{
			double d = Double.parseDouble(t);
			if(d!=HzMath.rint(d) || Math.abs(d)>=1e15) return null;
			return Long.toString((long)d);
		}catch(NumberFormatException e){ return null; }
	}

	private static void arguments(String name, String[] params, int min, int max, String usage) throws xTalkException {
		int n = params==null ? 0 : params.length;
		if(n<min || n>max) throw new xTalkException("Wrong number of arguments for {0}: {1}", name, usage);
	}

	/** The names CallSystemFunction answers that are not in TTalk.funcSet (called as name(…)): ScriptLint's and the message box's */
	static final java.util.Set<String> EXTRA_FUNCTIONS = java.util.Set.of(
		"tan", "exists", "jsonvalue", "jsontoarray", "arraytojson", "matchtext", "matchchunk", "replacetext", "checkhcfont", "stacksinuse", "version",
		"numberformat", "itemdelimiter", "columndelimiter", "rowdelimiter", "textfont", "textsize", "textstyle", "userlevel", "language", "lockscreen",
		"lockmessages", "bytetonum", "numtobyte", "binaryencode", "binarydecode", "base64encode", "base64decode", "compress",
		"decompress", "md5digest", "sha1digest", "messagedigest", "textencode", "textdecode", "byteoffset", "imagetoarray",
		"arraytoimage", "imagefilter", "imagecombine", "imagecreate", "imagesize", "fontexists");

	/** TalkBinary's functions, or null for another name */
	static Result binaryFunction(String message, String[] params) throws xTalkException {
		String value;
		switch(message){
			case "bytetonum": arguments("byteToNum", params, 1, 1, "byteToNum(byte)"); value = Integer.toString(TalkBinary.byteToNum(params[0])); break;
			case "numtobyte": arguments("numToByte", params, 1, 1, "numToByte(number)"); value = TalkBinary.numToByte(params[0]); break;
			case "binaryencode": value = TalkBinary.binaryEncode(params==null ? new String[0] : params); break;
			case "binarydecode": throw new xTalkException("Wrong number of arguments for {0}: {1}", "binaryDecode", "binaryDecode(format, data, var1, …)");
			case "base64encode": arguments("base64Encode", params, 1, 1, "base64Encode(data)"); value = TalkBinary.base64Encode(params[0]); break;
			case "base64decode": arguments("base64Decode", params, 1, 1, "base64Decode(text)"); value = TalkBinary.base64Decode(params[0]); break;
			case "compress": arguments("compress", params, 1, 1, "compress(data)"); value = TalkBinary.compress(params[0]); break;
			case "decompress": arguments("decompress", params, 1, 1, "decompress(data)"); value = TalkBinary.decompress(params[0]); break;
			case "md5digest": arguments("md5Digest", params, 1, 1, "md5Digest(data)"); value = TalkBinary.digest(params[0], "MD5"); break;
			case "sha1digest": arguments("sha1Digest", params, 1, 1, "sha1Digest(data)"); value = TalkBinary.digest(params[0], "SHA-1"); break;
			case "messagedigest": arguments("messageDigest", params, 2, 2, "messageDigest(data, \"SHA-256\")"); value = TalkBinary.digest(params[0], params[1]); break;
			case "textencode": arguments("textEncode", params, 1, 2, "textEncode(text, \"UTF-8\")"); value = TalkBinary.textEncode(params[0], params.length>1 ? params[1] : "native"); break;
			case "textdecode": arguments("textDecode", params, 1, 2, "textDecode(data, \"UTF-8\")"); value = TalkBinary.textDecode(params[0], params.length>1 ? params[1] : "native"); break;
			case "byteoffset": {
				arguments("byteOffset", params, 2, 3, "byteOffset(find, data [, skip])");
				int skip = 0;
				if(params.length>2){ try{ skip = (int)Math.floor(Double.parseDouble(params[2].trim())); }catch(NumberFormatException e){ throw new xTalkException("A number is required here: {0}", params[2]); } }
				value = Integer.toString(TalkBinary.byteOffset(params[0], params[1], skip));
				break;
			}
			case "imagetoarray": Extensions.check(HZ.stack(), Extensions.PIXELS); arguments("imageToArray", params, 1, 1, "imageToArray(URL \"binfile:photo.png\")"); value = TalkBinary.imageToArray(params[0]); break;
			case "imagefilter": Extensions.check(HZ.stack(), Extensions.PIXELS); value = UiHost.get().talkImage("imageFilter", params); break;
			case "imagecombine": Extensions.check(HZ.stack(), Extensions.PIXELS); value = UiHost.get().talkImage("imageCombine", params); break;
			case "imagecreate": Extensions.check(HZ.stack(), Extensions.PIXELS); value = UiHost.get().talkImage("imageCreate", params); break;
			case "imagesize": Extensions.check(HZ.stack(), Extensions.PIXELS); arguments("imageSize", params, 1, 1, "imageSize(data)"); value = UiHost.get().talkImage("imageSize", params); break;
			case "arraytoimage": Extensions.check(HZ.stack(), Extensions.PIXELS); arguments("arrayToImage", params, 1, 2, "arrayToImage(pixels [, \"png\"])"); value = TalkBinary.arrayToImage(params[0], params.length>1 ? params[1] : "png"); break;
			default: return null;
		}
		Result result = new Result();
		result.theResult = value;
		result.ret = 0;
		return result;
	}

	private static Result callSystemFunction1(String message, String[] params, OObject target, MemoryData memData, boolean isFunc)
		throws xTalkException 
	{
		Result result = new Result();
		result.ret = 1;//見つからなければ1
		
		message = message.toLowerCase();
		if(message.startsWith("abbr ")) message = "abbrev "+message.substring(5);
		else if(message.startsWith("abbreviated ")) message = "abbrev "+message.substring(12);
		//the English date / the English time are the LONG forms (HC 2.4: "Thursday, October 29, 2026" / "12:27:01 AM", HC J-2.3:
		//"2026年 10月 29日 木曜日"; ScheduleAWeek takes the weekday as item 1). HC compiles no other English forms.
		if(message.equals("english date")) message = "long date";
		else if(message.equals("english time")) message = "long time";
		else if(message.startsWith("english ")) message = message.substring(8);
		else if(message.startsWith("long english ")) message = "long "+message.substring(13);
		else if(message.startsWith("short english ")) message = "short "+message.substring(14);
		else if(message.startsWith("abbrev english ")) message = "abbrev "+message.substring(15);
		//OpenXTalk: URLStatus(url), the cachedURLs, libURLErrorData(url): load URL's cache (ScriptTasks)
		if(message.equals("urlstatus") || message.equals("liburlerrordata")) {
			if(params==null || params.length!=1) throw new xTalkException("{0} requires a URL", message.equals("urlstatus") ? "URLStatus" : "libURLErrorData");
			result.theResult = message.equals("urlstatus") ? ScriptTasks.urlStatus(params[0]) : ScriptTasks.urlError(params[0]);
			result.ret=0;
			return result;
		}
		if(message.equals("cachedurls")) {
			result.theResult = ScriptTasks.cachedUrls();
			result.ret=0;
			return result;
		}
		//exists(<object>) (OpenXTalk / LiveCode): whether the object its value names is there (a long id in a variable). A stack
		//from OpenXTalk reads the brackets as the object itself before this (TTalk.evalExistsCalls: exists(button "OK"))
		if(isFunc && message.equals("exists")) {
			arguments("exists", params, 1, 1, "exists(object)");
			boolean there;
			try{ there = TTalk.isObjectDescriptor(params[0]) && TTalk.getObject(params[0], memData, target)!=null; }
			catch(xTalkException e){ there = false; }
			result.theResult = there ? "true" : "false";
			result.ret=0;
			return result;
		}
		if(message.equals("jsonvalue")) {
			if(params==null || params.length!=2) throw new xTalkException("JSONValue requires two arguments: a JSON string and a key");
			result.theResult=TalkJson.value(params[0], params[1]);
			result.ret=0;
			return result;
		}
		//localizedText(text, value1, …): the stack's own translation into HyperZebra's language (StackLanguages), {1}… replaced
		if(message.equals("localizedtext")) {
			if(params==null || params.length<1) throw new xTalkException("localizedText requires a text and optional values for {1}, {2}…");
			OStack st = null;
			for(OObject o = target; o!=null && st==null; o = o.ownerObject()){
				if(o instanceof OStack) st = (OStack)o;
				else if(o instanceof OCardBase) st = ((OCardBase)o).stack;
			}
			if(st==null && Host.get().hasCardWindow()) st = HZ.stack();
			result.theResult=StackLanguages.localizedText(st, params[0], java.util.Arrays.copyOfRange(params, 1, params.length));
			result.ret=0;
			return result;
		}
		//正規表現(LiveCodeと同じ名前と引数)。結果を受け取る変数付きの呼び出しはTTalkが扱う(TTalk.regexCall)
		if(message.equals("matchtext") || message.equals("matchchunk")) {
			if(params==null || params.length!=2) throw new xTalkException(message.equals("matchtext")
				? "matchText requires a string, a regular expression and optional result variables" : "matchChunk requires a string, a regular expression and optional position variables");
			String[] found=message.equals("matchtext") ? TalkRegex.matchText(params[0], params[1]) : TalkRegex.matchChunk(params[0], params[1]);
			result.theResult=Boolean.toString(found!=null);
			result.ret=0;
			return result;
		}
		//binary data (LiveCode's functions; TalkBinary). Not in TTalk.funcSet: a stack's own handler of the name comes first
		Result binary = binaryFunction(message, params);
		if(binary != null) return binary;
		//JSON both ways (LiveCode's names and arguments; TalkJson). Not in TTalk.funcSet either: a stack's own handler of the
		//name (an older JSON library in a LiveCode stack) comes first
		if(isFunc && message.equals("jsontoarray")) {
			arguments("JSONToArray", params, 1, 1, "JSONToArray(json)");
			result.theResult=TalkJson.toValue(params[0]);
			result.ret=0;
			return result;
		}
		if(isFunc && message.equals("arraytojson")) {
			arguments("ArrayToJSON", params, 1, 3, "ArrayToJSON(value [, \"object\"|\"array\" [, true]])");
			boolean pretty = params.length>2 && !params[2].isEmpty() && propertyBoolean("ArrayToJSON", params[2].trim());
			result.theResult=TalkJson.write(params[0], params.length>1 ? params[1] : "", pretty);
			result.ret=0;
			return result;
		}
		if(message.equals("replacetext")) {
			if(params==null || params.length!=3) throw new xTalkException("replaceText requires three arguments: a string, a regular expression and replacement text");
			result.theResult=TalkRegex.replaceText(params[0], params[1], params[2]);
			result.ret=0;
			return result;
		}
		
		if(0==message.compareTo("trunc")){
			if(params.length<1) throw new xTalkException("An argument is required");
			//SANE's infinities and NaN become a 32-bit integer (HyperCard J-2.3 probes, Oct 13 2026: trunc(0/0) = -2147483648,
			//trunc(1/0) = 2147483647, trunc(-1/0) = -2147483648)
			String special = saneIntegerOf(params[0]);
			if(special!=null){ result.theResult = special; result.ret = 0; return result; }
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			//0方向への切り捨て。long(2^63)を超える値も壊さないよう、doubleのまま整形する
			result.theResult = int32Saturated(v<0 ? Math.ceil(v) : Math.floor(v));
			result.ret = 0;
		}
		else if(0==message.compareTo("round")){
			if(params.length<1) throw new xTalkException("An argument is required");
			//SANE's infinities and NaN become a 32-bit integer (HyperCard J-2.3 probes, Oct 13 2026: trunc(0/0) = -2147483648,
			//trunc(1/0) = 2147483647, trunc(-1/0) = -2147483648)
			String special = saneIntegerOf(params[0]);
			if(special!=null){ result.theResult = special; result.ret = 0; return result; }
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			if(params.length>=2){
				//round(number, places): LiveCode's form (HyperCard's round takes one): to that many decimal places (negative:
				//tens, hundreds...), halves away from zero as LiveCode rounds them
				double places;
				try{places=Double.valueOf(params[1].trim());}
				catch(Exception e) { throw new xTalkException("A number is required here"); }
				result.theResult = Platform.get().doubleToString(roundPlaces(v, (int)Math.max(-308, Math.min(308, Math.rint(places)))));
				result.ret = 0;
				return result;
			}
			result.theResult = int32Saturated(HzMath.rint(v));
			result.ret = 0;
		}
		else if(0==message.compareTo("abs")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			if(v-(int)v == 0){
				result.theResult = Integer.toString((int)(v>0?v:-v));
			}else{
				result.theResult = Platform.get().doubleToString(v>0?v:-v);
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("min")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			String[] vAry = params;
			if(params[0].contains(",")) vAry = TTalk.numberListItems(params[0], memData, ScriptDebugger.currentObject(), target);
			try{v=blankZero(vAry[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			for(int i=1; i<vAry.length; i++){
				double v2;
				try{v2=blankZero(vAry[i]);}
				catch(Exception e) { 
					if(params[0].equals("∞")) v2 = Double.MAX_VALUE;
					else throw new xTalkException("A number is required here");
				}
				if(v2 < v) v = v2;
			}
			if(v-(int)v == 0){
				result.theResult = Integer.toString((int)v);
			}else{
				result.theResult = Platform.get().doubleToString(v);
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("max")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			String[] vAry = params;
			if(params[0].contains(",")) vAry = TTalk.numberListItems(params[0], memData, ScriptDebugger.currentObject(), target);
			try{v=blankZero(vAry[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			for(int i=1; i<vAry.length; i++){
				double v2;
				try{v2=blankZero(vAry[i]);}
				catch(Exception e) { 
					if(params[0].equals("∞")) v2 = Double.MAX_VALUE;
					else throw new xTalkException("A number is required here");
				}
				if(v2 > v) v = v2;
			}
			if(v-(int)v == 0){
				result.theResult = Integer.toString((int)v);
			}else{
				result.theResult = Platform.get().doubleToString(v);
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("average")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			String[] vAry = params;
			if(params[0].contains(",")) vAry = TTalk.numberListItems(params[0], memData, ScriptDebugger.currentObject(), target);
			try{v=blankZero(vAry[0]);}
			catch(Exception e) { throw new xTalkException("A number is required here");}
			for(int i=1; i<vAry.length; i++){
				double v2;
				try{v2=blankZero(vAry[i]);}
				catch(Exception e) { throw new xTalkException("A number is required here");}
				v += v2;
			}
			v /= vAry.length;
			if(v-(int)v == 0){
				result.theResult = Integer.toString((int)v);
			}else{
				result.theResult = Platform.get().doubleToString(v);
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("sum")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			String[] vAry = params;
			if(params[0].contains(",")) vAry = TTalk.numberListItems(params[0], memData, ScriptDebugger.currentObject(), target);
			try{v=blankZero(vAry[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			for(int i=1; i<vAry.length; i++){
				double v2;
				try{v2=blankZero(vAry[i]);}
				catch(Exception e) { 
					if(params[0].equals("∞")) v2 = Double.MAX_VALUE;
					else throw new xTalkException("A number is required here");
				}
				v += v2;
			}
			if(v-(int)v == 0){
				result.theResult = Integer.toString((int)v);
			}else{
				result.theResult = Platform.get().doubleToString(v);
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("random")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			//random(n): 1〜n(nは切り捨てて整数)の一様乱数。
			//(以前は (int)(v*random+0.999999) で 0 や n+1 が出ることがあった)
			long n = (long)Math.floor(v);
			if(n<1) result.theResult = "1"; //HyperCard J-2.3/2.4: random(0), random(-3), random(empty) = 1
			else result.theResult = Long.toString(1+(long)(HzRandom.next()*n));
			result.ret = 0;
		}
		else if(0==message.compareTo("sqrt")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			result.theResult = Platform.get().doubleToString((Math.sqrt(v)));
			result.ret = 0;
		}
		else if(0==message.compareTo("sin")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			result.theResult = Platform.get().doubleToString((Math.sin(v)));
			result.ret = 0;
		}
		else if(0==message.compareTo("cos")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			result.theResult = Platform.get().doubleToString((Math.cos(v)));
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("tan")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			result.theResult = Platform.get().doubleToString((Math.tan(v)));
			result.ret = 0;
		}
		else if(0==message.compareTo("atan")){
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{v=Double.valueOf(params[0]);}
			catch(Exception e) { 
				if(params[0].equals("∞")) v = Double.MAX_VALUE;
				else throw new xTalkException("A number is required here");
			}
			result.theResult = Platform.get().doubleToString((Math.atan(v)));
			result.ret = 0;
		}
		else if(0==message.compareTo("acos") || 0==message.compareTo("asin")){
			//OpenXTalk / LiveCode: in radians; outside -1..1 NAN
			if(params.length<1) throw new xTalkException("An argument is required");
			double v;
			try{ v=Double.valueOf(params[0].trim()); }catch(Exception e){ throw new xTalkException("A number is required here"); }
			result.theResult = Platform.get().doubleToString(message.equals("acos") ? Math.acos(v) : Math.asin(v));
			result.ret = 0;
		}
		else if(0==message.compareTo("chartonum")){
			if(params.length<1) throw new xTalkException("An argument is required");
			//実機のHyperCardは複数文字なら最初の文字、空なら0を返す。
			//リファレンスの「1文字」は構文上の説明で、エラーにはしない
			char c = 0;
			if(params[0].length()>0) c = params[0].charAt(0);
			//HyperZebraは改行を内部では\nで持つが、HyperCardのreturnはCR(13)。
			//lineFeed定数は内部で\rにしてあるので、こちらはLF(10)として報告する
			if(c=='\n') c = '\r';
			else if(c=='\r') c = '\n';
			int code = c;
			//HyperCard は文字をスタックの文字コードのバイトで数える(HyperCard J-2.3: charToNum("ｱ") = 177、
			//charToNum("あ") = 130 = Shift-JIS の1バイト目)。その文字コードで表せない文字は Unicode の番号のまま
			if(c>=128 && fromOpenXTalk(target)){
				//an OpenXTalk stack's bytes are Mac OS Roman (the engine's native text on a Mac): charToNum("•") = 165
				byte[] b = Character.toString(c).getBytes(java.nio.charset.Charset.forName("x-MacRoman"));
				if(b.length==1 && b[0]!='?') code = b[0]&0xFF;
			}
			else if(c>=128){
				byte[] b = legacyBytes(c);
				if(b!=null && b.length>0) code = b[0]&0xFF;
			}
			result.theResult = Integer.toString(code);
			result.ret = 0;
		}
		else if(0==message.compareTo("number") && params!=null && params.length==1){
			//number(cards) / number(bgs)の関数形: the number of Xと同じ
			result.theResult = TTalk.evaluateExternalExpression("the number of "+params[0], target);
			result.ret = 0;
		}
		else if(0==message.compareTo("length")){
			if(params.length<1) throw new xTalkException("An argument is required");
			result.theResult = Integer.toString(TTalk.textLength(params[0]));
			result.ret = 0;
		}
		else if(0==message.compareTo("value")){
			if(params.length<1) throw new xTalkException("An argument is required");
			//再評価はハンドラの文脈(me / the target)で行う
			try{
				result.theResult = TTalk.evaluateValueText(params[0], memData, ScriptDebugger.currentObject(), target);
				String raw = TTalk.lastValueRaw();
				if(raw!=null){ result.theResult = raw; result.numeric = true; }
			}catch(xTalkException e){
				//HyperCard J-2.3: text that does not parse as an expression is its own value: value("9+-") = "9+-",
				//value("2+3 4") = "2+3 4", value("put 1") = "put 1" (HyperPiece 2 の電卓が "=" で「9+-=9+-」と表示する)。
				//エラーになるのは括弧の対応が取れないもの(value("(1+2") → ")" が必要)と、数でない値の計算(value("abc+1"))

				//A number run into a sign HyperTalk has no use for is no expression either: value("-2.5±1.23") = "-2.5±1.23"
				//(HC J-2.3 probe "AR Value d"; Lines&Kinetics re-reads its "slope±error" result lines with value of)
				if((e.isNumericError() && !NUMBER_THEN_STRAY_SIGN.matcher(params[0]).find()) || !parenthesesBalanced(params[0])) throw e;
				result.theResult = params[0];
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("param")){
			//param of i
			if(params.length<1) throw new xTalkException("An argument is required");
			int i = Integer.valueOf(params[0].trim())-1;
			if(i==-1){
				//param(0)はメッセージ名
				result.theResult = memData.message==null ? "" : memData.message;
			}
			else if(memData.params!=null && i>=0 && i<memData.params.length){
				result.theResult = memData.params[i];
			}
			result.ret = 0;
		}
		else if(0==message.compareTo("annuity")){
			//年率計算(年金現価係数)
			if(params.length<2) throw new xTalkException("Two arguments are required");
			double rate = Double.valueOf(params[0]);
			double periods = Double.valueOf(params[1]);
			//double base = 0.0;
			//for(int i=0; i<(int)periods; i++){
				//base += 1.0;
				//base /= (1.0+rate);
			//}
			//base += (periods-(int)periods);
			//base /= 1.0+(rate*(periods-(int)periods));
			
			double base = SaneMath.annuity(rate, periods);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("compound")){
			//
			if(params.length<2) throw new xTalkException("Two arguments are required");
			double rate = Double.valueOf(params[0]);
			double periods = Double.valueOf(params[1]);
			double base = SaneMath.compound(rate, periods);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("exp")){
			//指数
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = Math.exp(v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("exp1")){
			//指数-1
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = Math.expm1(v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("ln")){
			//自然対数
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = Math.log(v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("ln1")){
			//1足した数の自然対数
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = Math.log1p(v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("exp2")){
			//2のx乗
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = Math.pow(2,v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else if(0==message.compareTo("log2")){
			//2を底とする対数
			if(params.length<1) throw new xTalkException("An argument is required");
			double v = Double.valueOf(params[0]);
			double base = SaneMath.log2(v);
			result.theResult = Platform.get().doubleToString(base);
			result.ret = 0;
		}
		else return CallSystemFunction2(message, params, target, memData, isFunc, result);
		
		//ここまで来たら既知の関数/プロパティ。空文字を返す関数(param, clickText等)も
		//「未定義」と区別できるようにretを0にしておく
		result.ret = 0;
		if(result.theResult==null) result.theResult = "";
		return result;
	}

	/** The keys the keysDown asks the host about (KStealKeyX style: the desktop's GUI.key[], the page's PlayerInput). */
	static final String KEYS_DOWN_QUERY="^al^au^ar^ad^re^es^de^dl^sh^ct^op^cm abcdefghijklmnopqrstuvwxyz0123456789";
	/** LiveCode's codes for KEYS_DOWN_QUERY, in order: X11 keysyms for the special keys, lower-case ASCII for letters. */
	static final int[] KEYS_DOWN_CODES=keysDownCodes();
	private static int[] keysDownCodes(){
		int[] special={65361,65362,65363,65364,65293,65307,65288,65535,65505,65507,65513,65511};
		String plain=" abcdefghijklmnopqrstuvwxyz0123456789";
		int[] all=new int[special.length+plain.length()];
		System.arraycopy(special,0,all,0,special.length);
		for(int i=0;i<plain.length();i++)all[special.length+i]=plain.charAt(i);
		return all;
	}
	/** the keysDown (LiveCode): the codes of the keys held now, comma separated, empty when none. Arrows 65361-65364
	 *  (left, up, right, down), Return 65293, Escape 65307, Backspace 65288, Delete 65535, Shift 65505, Control 65507,
	 *  Option/Alt 65513, Command 65511; space 32, letters their lower-case code (97-122) with or without Shift, digits 48-57. */
	static String keysDown(String bits){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<bits.length()&&i<KEYS_DOWN_CODES.length;i++){
			if(bits.charAt(i)!='1')continue;
			if(b.length()>0)b.append(',');
			b.append(KEYS_DOWN_CODES[i]);
		}
		return b.toString();
	}
	private static Result CallSystemFunction2(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result)
		throws xTalkException
	{
		if(0==message.compareTo("offset")){
			if(params.length>=2){
				//HyperCardのoffsetは大文字小文字を区別しない(Romanのスタックではアクセント記号も: offset("ü","Muller") = 2, HC 2.4)
				boolean marks = TTalk.marksIgnored();
				String needle = marks ? TTalk.withoutMarks(params[0]) : params[0], hay = marks ? TTalk.withoutMarks(params[1]) : params[1];
				//(a Japanese stack folds only A-Z: offset("ａｂｃ","ＸＡＢＣ") = 0 in HyperCard J-2.3, TTalk.foldCase)
				int off = needle.isEmpty() ? -1 : TTalk.foldCase(hay).indexOf(TTalk.foldCase(needle));
				if(off>=0) result.theResult = Integer.toString(off+1);
				else result.theResult = "0";
				result.ret = 0;
			}
		}
		else if(0==message.compareTo("lineoffset") || 0==message.compareTo("itemoffset") || 0==message.compareTo("wordoffset")){
			//OpenXTalk: the number of the line/item/word where the text first occurs (case-insensitive), an optional count of units to skip
			if(params.length<2) throw new xTalkException("An argument is required");
			boolean line = message.startsWith("line"), word = message.startsWith("word");
			String hay = params[1], needle = params[0];
			int skip = 0;
			if(params.length>2 && !params[2].trim().isEmpty()){ try{ skip = (int)Double.parseDouble(params[2].trim()); }catch(NumberFormatException e){} }
			java.util.regex.Matcher m = java.util.regex.Pattern.compile(line ? "\\r\\n|\\r|\\n" : word ? "\\s+" : java.util.regex.Pattern.quote(TTalk.itemDelimiter)).matcher(hay);
			ArrayList<Integer> starts = new ArrayList<Integer>();
			int first = 0;
			if(word) while(first<hay.length() && Character.isWhitespace(hay.charAt(first))) first++;
			starts.add(first);
			int at = first;
			while(m.find(at)){
				if(word && m.end()>=hay.length()) break;
				if(m.end()==m.start()) break;
				starts.add(m.end()); at = m.end();
			}
			//skip: that many first are passed over and the number counts from the one after them, as offset's skip and
			//OpenXTalk's (it counted from the start: lineOffset("b", "a"&cr&"b"&cr&"b", 2) was 3, OpenXTalk's 1)
			skip = Math.max(0, skip);
			int found = 0;
			if(skip<starts.size()){
				int from = starts.get(skip);
				int idx = needle.isEmpty() ? -1 : TTalk.foldCase(hay.substring(from)).indexOf(TTalk.foldCase(needle));
				if(idx>=0) for(int k=0;k<starts.size();k++) if(starts.get(k)<=from+idx) found = k+1-skip;
			}
			result.theResult = Integer.toString(found);
			result.ret = 0;
		}
		else if(0==message.compareTo("format")){
			//OpenXTalk format(fmt, args…): printf-style %d %i %u %s %f %e %g %x %c %%, with flags, width and precision
			if(params.length<1) throw new xTalkException("An argument is required");
			StringBuilder out = new StringBuilder();
			String fmt = params[0];
			int arg = 1;
			for(int i=0; i<fmt.length(); i++){
				char c = fmt.charAt(i);
				if(c!='%'){ out.append(c); continue; }
				int j = i+1;
				while(j<fmt.length() && "-+ #0123456789.".indexOf(fmt.charAt(j))>=0) j++;
				if(j>=fmt.length()){ out.append(fmt.substring(i)); break; }
				char conv = fmt.charAt(j);
				String spec = fmt.substring(i, j);
				if(conv=='%'){ out.append('%'); i = j; continue; }
				String value = arg<params.length ? params[arg++] : "";
				try{
					switch(conv){
					case 'd': case 'i': case 'u': out.append(String.format(spec+"d", (long)Double.parseDouble(value.trim()))); break;
					case 'x': case 'X': case 'o': out.append(String.format(spec+conv, (long)Double.parseDouble(value.trim()))); break;
					case 'f': case 'e': case 'E': case 'g': case 'G': out.append(String.format(java.util.Locale.ROOT, spec+conv, Double.parseDouble(value.trim()))); break;
					case 'c': out.append(String.format(spec+"s", value.isEmpty() ? "" : value.substring(0,1))); break;
					default: out.append(String.format(spec+"s", value));
					}
				}catch(NumberFormatException | java.util.IllegalFormatException e){ out.append(value); }
				i = j;
			}
			result.theResult = out.toString();
			result.ret = 0;
		}
		else if(0==message.compareTo("baseconvert")){
			//OpenXTalk baseConvert(number, fromBase, toBase): bases 2 to 36, digits in capitals
			if(params.length<3) throw new xTalkException("An argument is required");
			try{
				int from = Integer.parseInt(params[1].trim()), to = Integer.parseInt(params[2].trim());
				result.theResult = Long.toString(Long.parseLong(params[0].trim(), from), to).toUpperCase(java.util.Locale.ROOT);
			}catch(NumberFormatException e){ throw new xTalkException("Invalid number for baseConvert"); }
			result.ret = 0;
		}
		else if(0==message.compareTo("screenrects") || 0==message.compareTo("workingscreenrects")){
			//OpenXTalk: one rect a line, left,top,right,bottom of each screen (the working one without the menu bar and dock)
			result.theResult = UiHost.get().screenRects(message.startsWith("working")); //(the desktop's screens)
			result.ret = 0;
		}
		else if(0==message.compareTo("workingscreenrect")){
			//OpenXTalk: the main screen's rect without the menu bar and dock (the first of the working screenRects)
			String rects = UiHost.get().screenRects(true);
			int nl = rects.indexOf('\n');
			result.theResult = nl<0 ? rects : rects.substring(0, nl);
			result.ret = 0;
		}
		else if(0==message.compareTo("fontnames")){
			//OpenXTalk: the font families of the host, one a line
			result.theResult = String.join("\n", java.awt.GraphicsEnvironment.getLocalGraphicsEnvironment().getAvailableFontFamilyNames());
			result.ret = 0;
		}
		else if(0==message.compareTo("pendingmessages")){
			result.theResult = TTalk.pendingMessages(); //OpenXTalk: the messages send … in is holding (it gave empty always)
			result.ret = 0;
		}
		else if(0==message.compareTo("urlencode") || 0==message.compareTo("urldecode")){
			//OpenXTalk urlEncode / urlDecode: UTF-8, a space is +
			if(params.length<1) throw new xTalkException("An argument is required");
			try{
				result.theResult = message.equals("urlencode")
					? java.net.URLEncoder.encode(params[0], java.nio.charset.StandardCharsets.UTF_8)
					: java.net.URLDecoder.decode(params[0], java.nio.charset.StandardCharsets.UTF_8);
			}catch(IllegalArgumentException e){ throw new xTalkException("That is not a URL-encoded text"); }
			result.ret = 0;
		}
		else if(message.endsWith("monthnames") || message.endsWith("weekdaynames")){
			//OpenXTalk: one name a line (lineOffset(m, the monthNames)), in English of the JVM; abbrev… the short forms
			java.text.DateFormatSymbols sy = java.text.DateFormatSymbols.getInstance(java.util.Locale.ENGLISH);
			String[] src = message.endsWith("monthnames") ? (message.startsWith("abbrev") ? sy.getShortMonths() : sy.getMonths())
				: (message.startsWith("abbrev") ? sy.getShortWeekdays() : sy.getWeekdays());
			StringBuilder names = new StringBuilder();
			for(String nm : src) if(!nm.isEmpty()) names.append(names.length()>0 ? "\n" : "").append(nm);
			result.theResult = names.toString();
			result.ret = 0;
		}
		else if(message.equals("defaultfolder")){
			//OpenXTalk: the folder relative paths refer to; the stack's own folder until a script sets it
			String kept = compatibilityProperty("defaultfolder");
			if(kept.isEmpty() && HZ.stack()!=null && HZ.stack().file!=null){
				java.io.File parent = HZ.stack().file.getParentFile();
				kept = parent==null ? "" : parent.getPath();
			}
			result.theResult = kept;
			result.ret = 0;
		}
		else if(message.equals("files") || message.equals("folders") || message.equals("detailedfiles")){
			//OpenXTalk: the entries of the default folder, one a line
			String dir = TUtil.CallSystemFunction("defaultfolder", new String[0], target, memData, true).theResult;
			java.io.File[] list = dir==null || dir.isEmpty() ? null : new java.io.File(dir).listFiles();
			StringBuilder names = new StringBuilder();
			if(list!=null){
				java.util.Arrays.sort(list);
				for(java.io.File f : list){
					if(f.getName().startsWith(".") || f.isDirectory()!=message.equals("folders")) continue;
					if(names.length()>0) names.append('\n');
					names.append(f.getName());
				}
			}
			result.theResult = names.toString();
			result.ret = 0;
		}
		else if(message.equals("executioncontexts") || message.equals("qtversion")){
			result.theResult = message.equals("qtversion") ? "7.7.9" : ""; //OpenXTalk: the handler call stack (not kept), QuickTime's version
			result.ret = 0;
		}
		else if(message.equals("openstacks") || message.equals("frontscripts") || message.equals("backscripts") || message.equals("buildnumber")){
			//OpenXTalk: the stacks open (the one on show), the scripts put in front/back (none are), the engine's build
			result.theResult = message.equals("openstacks") ? (HZ.stack()==null ? "" : HZ.stack().name)
				: message.equals("buildnumber") ? "2026112300" : "";
			result.ret = 0;
		}
		else if(0==message.compareTo("numtocodepoint")){
			if(params.length<1) throw new xTalkException("An argument is required");
			int cp = (int)Double.parseDouble(params[0].trim());
			result.theResult = cp<=0 || cp>0x10FFFF ? "" : new String(Character.toChars(cp));
			result.ret = 0;
		}
		else if(0==message.compareTo("codepointtonum")){
			if(params.length<1) throw new xTalkException("An argument is required");
			result.theResult = params[0].isEmpty() ? "0" : Integer.toString(params[0].codePointAt(0));
			result.ret = 0;
		}
		else if(0==message.compareTo("ticks")){
			result.theResult = Long.toString(currentTicks());
		}
		else if(message.equals("long ticks")){
			//MetaCard's finer tick clock (MC Tester): keep the ticks' origin and unit, including the fractional tick.
			result.theResult = TTalk.formatRawNumber(Platform.get().nanoTime() / (double)TICK_NANOS);
		}
		else if(0==message.compareTo("milliseconds")){
			//the milliseconds: a finer clock than the ticks (same origin); 3 decimals = microseconds. A converted stack from the
			//MetaCard family gets whole milliseconds as MetaCard gives them (its scripts print them as they are)
			long nanos = System.nanoTime();
			OStack st = HZ.stack();
			if(st!=null && st.oxtOrigin) result.theResult = Long.toString(nanos/1_000_000L);
			else result.theResult = (nanos/1_000_000L) + "." + String.format("%03d", (nanos/1000L)%1000L);
		}
		else if(UiHost.get().speechFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("seconds") || 0==message.compareTo("secs")){
			result.theResult = Long.toString(HCDateTime.toMacSeconds(HCDateTime.now()));
		}
		else if(0==message.compareTo("short version")){
			result.theResult = HZ.version;
		}
		else if(0==message.compareTo("version")){
			result.theResult = HZ.version;
		}
		else if(0==message.compareTo("long version")){
			//HyperCard: 8桁の版コード("02308000" for 2.3)。HyperZebra 3.0.0 → "03008000"
			result.theResult = HZ.hcVersionCode(HZ.longVersion);
		}
		else if(0==message.compareTo("systemname")){
			result.theResult = System.getProperty("os.name");
		}
		else if(message.equals("interpreter") || message.equals("xionname")){
			//what runs the script, for scripts shared with other xTalks (OpenXION; LibreXTalk answers "libreXTalk"). The name of and
			//the version of the interpreter: TTalk.interpreterWord
			result.theResult = HZ.AppName;
		}
		else if(message.equals("xionversion")){
			result.theResult = HZ.version;
		}
		else if(0==message.compareTo("displaylanguage")){
			//HyperZebra's display language as a BCP 47 tag ("ja", "en", "pt-BR"): the language localizedText and the stack's
			//Languages/<tag>.po use (Preferences > Language, the browser's language on the web, hz --lang). Not `the language`,
			//which is HyperCard's script language and always "English".
			result.theResult = International.language();
		}
		else if(0==message.compareTo("globalnames") && HZ.stack()!=null && HZ.stack().oxtOrigin){
			//OpenXTalk: the names of the global variables, comma separated
			StringBuilder names = new StringBuilder();
			if(TTalk.globalData!=null && TTalk.globalData.nameList!=null)
				for(String n : new java.util.ArrayList<String>(TTalk.globalData.nameList)){ if(names.length()>0) names.append(','); names.append(n); }
			result.theResult = names.toString();
		}
		else if(0==message.compareTo("revenvironmentuserpluginspath") && HZ.stack()!=null && HZ.stack().oxtOrigin){
			//OpenXTalk's IDE plugin folder: a folder under the user's home that need not exist
			result.theResult = System.getProperty("user.home","")+"/.openxtalk/Plugins";
		}
		else if(0==message.compareTo("systemversion") && HZ.stack()!=null && HZ.stack().oxtOrigin){
			result.theResult = "14.0.0"; //OpenXTalk scripts compare it with "10.5.0" as text: a modern macOS version
		}
		else if(0==message.compareTo("systemversion")){
			// HyperCard asks for the emulated Macintosh System version, not the host JVM/OS version, written as one number - the
			// minor and bug-fix digits after the point (HC J-2.3 on Mac OS 9.2.2: "9.22"), so `the systemVersion < 10` compares
			// numerically (Rinaldi's demos took their Mac OS X branch with "7.5.5"). The System externals see: 7.5.5 → "7.55".
			int v = ClassicMac.SYSTEM_VERSION;
			result.theResult = Integer.toHexString((v>>8)&0xff)+"."+String.format("%02x", v&0xff);
		}
		else if(0==message.compareTo("javaversion")){
			result.theResult = System.getProperty("java.version");
		}
		else if(0==message.compareTo("javavmversion")){
			result.theResult = System.getProperty("java.vm.version");
		}
		else if(0==message.compareTo("keysdown")){
			result.theResult = keysDown(UiHost.get().heldKeys(KEYS_DOWN_QUERY));
		}
		else if((result.theResult = GameInput.function(message, params))!=null){}
		else if((result.theResult = SaveData.function(message, params))!=null){}
		else if((result.theResult = TimelineWords.function(message, params))!=null){} //a timeline's sound now (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.3) //save data (SAVE-INSPECT-SPEC-ja.md §3.1) //the game loop's input and counts (SPRITE-GAMELOOP-SPEC-ja.md §5.4)
		else if(UiHost.get().inputFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("heapspace")){
			long freesize = Platform.get().maxMemory()-(Runtime.getRuntime().totalMemory()-Runtime.getRuntime().freeMemory());
			//a long integer as HyperCard's (its heap is part of a partition): an external reading it with StrToLong wrapped past 2^32.
			//Steady while memory is plentiful: Java's own allocations moved it by megabytes between two reads, so a stack that
			//measures what a command took (Cannons and Castles: AddColor install) saw noise
			if(freesize>=256L*1024*1024) freesize = Integer.MAX_VALUE;
			result.theResult = Long.toString(Math.max(0, Math.min(freesize, Integer.MAX_VALUE)-(Host.get().hasCardWindow() && HZ.stack()!=null ? HZ.stack().addColorHeapBytes : 0)));
		}
		else if(0==message.compareTo("stackspace")){
			//HyperCardのスタック領域の残り。ハンドラの呼び出しの深さに応じて減る値にする
			//(1呼び出しあたり約1KB、上限は128000)
			long free = 128000L - 1024L*ScriptDebugger.depth();
			result.theResult = Long.toString(Math.max(0, free));
		}
		else if(0==message.compareTo("diskspace")){
			//the diskSpace [of disk <名前>]
			File where = null;
			if(params!=null && params.length>0 && params[0].length()>0){
				String name = params[0];
				where = diskFolder(name);
				if(where==null) throw new xTalkException("No such disk: {0}", name);
			}else if(Host.get().hasCardWindow() && HZ.stack()!=null && HZ.stack().file!=null){
				where = UiHost.get().stackBundleFolderAround(HZ.stack().file); //the disk the stack is on (a stack file's, not its working folder's)
				if(where==null) where = HZ.stack().file;
			}else{
				where = new File(".");
			}
			result.theResult = Long.toString(Platform.get().freeSpace(where));
		}
		else if(message.equals("screenloc")){
			//OpenXTalk: the centre of the screen (the screenRect's)
			Result screen = new Result();
			String[] r = UiHost.get().screenFunctions("screenrect", params, target, memData, isFunc, screen) && screen.theResult!=null ? screen.theResult.split(",") : new String[0];
			try{
				result.theResult = r.length==4 ? ((Integer.parseInt(r[0].trim())+Integer.parseInt(r[2].trim()))/2)+","+((Integer.parseInt(r[1].trim())+Integer.parseInt(r[3].trim()))/2) : "320,240";
			}catch(NumberFormatException e){ result.theResult = "320,240"; }
		}
		else if(UiHost.get().screenFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("windows")){
			String windowsStr="";
			/*Frame[] frame = PCARD.getFrames();
			for(int i=0; i<frame.length; i++){
				if(GMsg.class == frame[i].getClass()){
					if(!windowsStr.equals("")) windowsStr+="\n";
					windowsStr += "Message";
				}
				if(!windowsStr.equals("")) windowsStr+="\n";
				windowsStr += frame[i].getName();
			}*/
			/*Window[] win = PCARD.getWindows();
			for(int i=0; i<win.length; i++){
				if(!windowsStr.equals("")) windowsStr+="\n";
				windowsStr += win[i].getName();
			}*/
			//HyperCard 2.4: every window name is followed by a return ("Message<CR>…<CR>Home<CR>")
			StringBuilder names = new StringBuilder();
			for(Object[] w : windowEntries()) names.append((String)w[0]).append('\n');
			result.theResult = names.toString();
		}
		else if(0==message.compareTo("result")){
			if(TTalk.lastResult != null && TTalk.lastResult.theResult != null){
				result.theResult = TTalk.lastResult.theResult;
			}
			else result.theResult = "";
		}
		else if(0==message.compareTo("columndelimiter") || 0==message.compareTo("columndel")){
			result.theResult = TalkTable.col(); //(OpenXTalk; a tab unless set: TalkTable)
		}
		else if(0==message.compareTo("rowdelimiter") || 0==message.compareTo("rowdel")){
			result.theResult = TalkTable.row(); //(OpenXTalk; a return unless set: TalkTable)
		}
		else if(0==message.compareTo("itemdelimiter") || 0==message.compareTo("itemdel")){
			//(the itemDel, OpenXTalk's short name: only set the itemDel worked, reading it was "Cannot interpret itemdel")
			result.theResult = TTalk.itemDelimiter;
		}
		else if(0==message.compareTo("tolower") || 0==message.compareTo("toupper")){
			String text = params.length>0 ? params[0] : "";
			result.theResult = message.equals("tolower") ? text.toLowerCase(java.util.Locale.ROOT) : text.toUpperCase(java.util.Locale.ROOT); //OpenXTalk
		}
		else if(0==message.compareTo("specialfolderpath")){
			String name = params.length>0 ? params[0].trim().toLowerCase(java.util.Locale.ROOT) : "";
			String home = System.getProperty("user.home", "");
			switch(name){
				case "temporary": case "temp": result.theResult = System.getProperty("java.io.tmpdir", "/tmp").replaceAll("/+$", ""); break;
				case "home": result.theResult = home; break;
				case "documents": result.theResult = home+"/Documents"; break;
				case "desktop": result.theResult = home+"/Desktop"; break;
				case "downloads": result.theResult = home+"/Downloads"; break;
				case "preferences": case "support": case "cache": result.theResult = home+"/Library/Application Support"; break;
				default: result.theResult = ""; break; //OpenXTalk gives empty for a folder it does not know
			}
		}
		else if(0==message.compareTo("platform")){
			String os = System.getProperty("os.name", "").toLowerCase(java.util.Locale.ROOT);
			result.theResult = os.contains("mac") ? "MacOS" : os.contains("win") ? "Win32" : "Linux"; //OpenXTalk's names
		}
		else if(0==message.compareTo("defaultstack")){
			result.theResult = HZ.stack()==null ? "" : HZ.stack().oxtOrigin ? stackPlainName(HZ.stack()) : HZ.stack().getShortName();
		}
		else if(0==message.compareTo("numberformat")){
			result.theResult = TTalk.numberFormatPattern;
		}
		else if(message.equals("sound") && SoundChannels.current().named()){
			result.theResult = SoundChannels.sound(SoundChannels.current()); //(SOUND-MIXER-SPEC-ja.md §3.4)
		}
		else if(UiHost.get().soundFunction(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("long time")){
			result.theResult = HCDateTime.format(HCDateTime.now(), "long time");
		}
		else if(0==message.compareTo("time") || 0==message.compareTo("short time") ||
				0==message.compareTo("abbrev time")){
			result.theResult = HCDateTime.format(HCDateTime.now(), "short time");
		}
		else if(0==message.compareTo("long date")){
			result.theResult = HCDateTime.format(HCDateTime.now(), "long date");
		}
		else if(0==message.compareTo("abbrev date")){
			result.theResult = HCDateTime.format(HCDateTime.now(), "abbrev date");
		}
		else if(0==message.compareTo("date") || 0==message.compareTo("short date")){
			result.theResult = HCDateTime.format(HCDateTime.now(), "short date");
		}
		else if(0==message.compareTo("menus")){
			//HyperCard: 1行目は "Apple"、各行の後ろに return が付く("Apple<CR>ﾌｧｲﾙ<CR>…<CR>")。名前は scriptMenuName
			StringBuilder tmpStr = new StringBuilder();
			for(String n : TTalk.scriptMenuNames()) tmpStr.append(n).append('\n');
			result.theResult = tmpStr.toString();
		}
		else if(0==message.compareTo("destination")){
			//the destination (HyperCard 2.2): the full path of the stack HyperCard is going to (HyperCard Help's closeStack
			//keeps its help functions in use only when going to another help stack); otherwise this stack
			result.theResult = TTalk.destinationStack!=null ? TTalk.destinationStack :
				(HZ.stack()==null || HZ.stack().path==null ? "" : HZ.stack().stackPathName());
		}
		else if(UiHost.get().stacksFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("foundline")){
			//見つかった文字列を含む行(findが失敗していれば空)
			if(HZ.foundObject==null){
				result.theResult = "";
			}
			else {
				String text = TTalk.Evalution(HZ.foundObject, memData, null, null);
				int line = 1;
				for(int i=0; i<HZ.foundIndex && i<text.length(); i++){
					if(text.charAt(i)=='\n') line++;
				}
				result.theResult = "line "+line+" of "+HZ.foundObject;
			}
		}
		else if(0==message.compareTo("foundtext")){
			result.theResult = HZ.foundObject==null || HZ.foundText==null ? "" : HZ.foundText;
			if(!result.theResult.isEmpty()){
				//the text now at the found place: put "コレ" into the foundChunk changes it (HC J-2.3 probe A Kotoba)
				try{
					String now = TTalk.Evalution(HZ.foundObject, memData, null, null);
					int e = Math.min(now.length(), HZ.foundIndex+HZ.foundText.length());
					if(HZ.foundIndex>=0 && HZ.foundIndex<e) result.theResult = now.substring(HZ.foundIndex, e);
				}catch(Exception ex){}
			}
		}
		else if(0==message.compareTo("foundchunk")){
			if(HZ.foundObject==null){
				result.theResult = "";
			}
			else{
				//char は1始まり
				result.theResult = "char "+(HZ.foundIndex+1)+" to "+
				(HZ.foundIndex+HZ.foundText.length())+" of "+HZ.foundObject;
			}
		}
		else if(0==message.compareTo("foundfield")){
			result.theResult = HZ.foundObject==null ? "" : HZ.foundObject;
		}
		else if(0==message.compareTo("paramcount")){
			if(memData.params==null) result.theResult = "0";
			else result.theResult = Integer.toString(memData.params.length);
		}
		else if(0==message.compareTo("params")){
			//HyperCard: メッセージなら name "p1","p2"、関数なら name("p1","p2")。組み込みコマンドのメッセージは
			//HyperCard の書き方(answer normal "Q" with "OK"、visual)
			String builtin = BuiltinCommandMessage.paramsText(memData.params);
			if(builtin!=null){ result.theResult = builtin; result.ret = 0; return result; } //found: params() in on choose (Cannons and Castles)
			String str = "";
			if(memData.message!=null) str += memData.message;
			StringBuilder args = new StringBuilder();
			if(memData.params!=null){
				for(int i=0; i<memData.params.length; i++){
					if(i>0) args.append(',');
					args.append('"').append(memData.params[i]).append('"');
				}
			}
			if(memData.isFunction) str += "("+args+")";
			else if(args.length()>0) str += " "+args;
			result.theResult = str;
		}
		else if(0==message.compareTo("target")){
			if(target!=null) result.theResult = target.getShortName();
			else result.theResult = "";
		}
		else if(0==message.compareTo("short target") || 0==message.compareTo("long target") ||
				0==message.compareTo("abbrev target") || 0==message.compareTo("abbr target") || 0==message.compareTo("abbreviated target")){
			//the [short|long|abbrev] target: the [short|long|abbrev] name of the target と同じ
			if(target==null) result.theResult = "";
			else if(message.startsWith("short")) result.theResult = target.name.isEmpty() ? target.getShortName() : target.name;
			else if(message.startsWith("long")) result.theResult = target.getLongName();
			else result.theResult = target.getShortName();
		}
		else return CallSystemFunction3(message, params, target, memData, isFunc, result);
		result.ret = 0;
		if(result.theResult==null) result.theResult = "";
		return result;
	}

	private static Result CallSystemFunction3(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result)
		throws xTalkException
	{
		if(UiHost.get().toolFunction(message, params, target, memData, isFunc, result)){}
		else if((0==message.compareTo("selectedtext") || 0==message.compareTo("selectedline") || 0==message.compareTo("selectedlines")) &&
				params!=null && params.length>0 && params[0].length()>0){
			//the selectedText/selectedLine of <listField|popupButton>; selectedLines is selectedLine (HC J-2.3: word 2 of
			//selectedLines of me in poker.hzb's Bet pop-ups), the row list of a table/outline field
			OObject obj = TTalk.getObject(params[0], memData, target);
			if(obj instanceof OField){
				OField f = (OField)obj;
				if(0==message.compareTo("selectedtext")) result.theResult = f.getSelectedText();
				else if(0==message.compareTo("selectedlines") && (f.tableStyle || f.outlineStyle)) result.theResult = tableRowList(f);
				else result.theResult = fieldSelectedLineRef(f);
			}
			else if(obj instanceof OButton){
				OButton b = (OButton)obj;
				int line = b.getSelectedLine();
				if(0==message.compareTo("selectedtext")){
					String[] lines = b.getText().split("\n", -1);
					result.theResult = (line>=1 && line<=lines.length) ? lines[line-1] : "";
				}else{
					OCardBase owner = (OCardBase)b.parent;
					int n = owner.btnList.indexOf(b)+1;
					result.theResult = line>=1 ? "line "+line+" of "+(owner.objectType.equals("background") ? "background button " : "card button ")+n : "";
				}
			}
			else throw new xTalkException("selectedText/selectedLine requires a field or pop-up button");
		}
		else if(0==message.compareTo("selectedtext") ||
				0==message.compareTo("selection"))
		{
			if(HZ.clickField!=null && UiHost.get().fieldHasView(HZ.clickField)){
				//select コマンドやクリックで決まったフィールドを優先する(フォーカスの移動は非同期なので、直前に
				//フォーカスのあった別のフィールドの選択を返していた: select line 2 of cd fld "F2" の後に "bc")
				result.theResult = HZ.clickField.isListField() ? "" : HZ.clickField.getSelectedText();
				if(result.theResult==null) result.theResult = "";
				result.ret = 0; //selectedText() called as a function checks it (スクリプト書き換え)
				return result;
			}
			//入力フォーカスのあるフィールドを検索して選択テキストを返す
			//cd
			for(int i=0; i<HZ.stack().curCard.fldList.size(); i++){
				OField field = HZ.stack().curCard.fldList.get(i);
				JComponent compo = field.getComponent();
				if(UiHost.get().focusOwner(compo)){
					result.theResult = field.getSelectedText();
				}
			}
			//bg
			for(int i=0; i<HZ.stack().curCard.bg.fldList.size(); i++){
				OField field = HZ.stack().curCard.bg.fldList.get(i);
				JComponent compo = field.getComponent();
				if(UiHost.get().focusOwner(compo)){
					result.theResult = field.getSelectedText();
				}
			}
			if(result.theResult==null){
				result.theResult = messageBoxSelected() ? UiHost.get().msgSelectedText() : "";
			}
		}
		else if(0==message.compareTo("selectedchunk")){
			//現在選択中のテキストを指すチャンク式
			result.theResult = "";
			OField field = selectionField();
			if((field==null || field!=HZ.clickField && UiHost.get().fieldHasView(field) && field.view().getSelectionEnd()==field.view().getSelectionStart()) && messageBoxSelected()){
				//select text of msg (HC J-2.3: "char 1 to 4 of message box")
				result.theResult = "char "+(UiHost.get().msgSelectionStart()+1)+" to "+UiHost.get().msgSelectionEnd()+" of message box";
				return result;
			}
			if(field!=null && UiHost.get().fieldHasView(field)){
				int start = field.view().getSelectionStart();
				int end = field.view().getSelectionEnd();
				if(end>start){
					//HyperCard J-2.3: "char 19 to 19 of card field 1"(名前があっても番号の形。selectedField/selectedLine と同じ)
					result.theResult = "char "+(start+1)+" to "+end+" of "+fieldNumberRef(field);
				}
				else if(field==HZ.clickField){
					//挿入ポイント(select before/after …)は "char N+1 to N" の形
					result.theResult = "char "+(start+1)+" to "+start+" of "+fieldNumberRef(field);
				}
			}
		}
		else if(UiHost.get().selectionFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("selectedbutton")){
			//the selectedButton of [bg] family N: そのファミリーでハイライトされているボタン
			if(params==null || params.length<1) throw new xTalkException("selectedButton requires a family number");
			String spec = params[0].trim();
			boolean bg = false;
			String[] w = spec.split("\\s+");
			int k = 0;
			if(w.length>0 && (w[0].equalsIgnoreCase("bg") || w[0].equalsIgnoreCase("bkgnd") || w[0].equalsIgnoreCase("background") || w[0].equalsIgnoreCase("cd") || w[0].equalsIgnoreCase("card"))){
				bg = !(w[0].equalsIgnoreCase("cd") || w[0].equalsIgnoreCase("card")); k++;
			}
			if(k<w.length && w[k].equalsIgnoreCase("family")) k++;
			if(k>=w.length) throw new xTalkException("selectedButton requires a family number");
			int family;
			String num = w[k].replace("\"", "").trim();
			try{ family = Integer.parseInt(num); }catch(NumberFormatException e){ throw new xTalkException("The family number is not a number: {0}", w[k]); }
			if(family<1 || family>15) throw new xTalkException("family must be between 1 and 15: {0}", family);
			OCard ownerCard = HZ.stack().curCard;
			//of <card>: that card's buttons (the card's id comes as the second parameter)
			if(params.length>=2){
				try{
					OCard c = HZ.stack().GetCardbyId(Integer.parseInt(params[1].trim()));
					if(c!=null) ownerCard = c;
				}catch(NumberFormatException e){}
			}
			OCardBase owner = bg ? ownerCard.bg : ownerCard;
			result.theResult = "";
			if(owner!=null){
				for(int i=0; i<owner.btnList.size(); i++){
					OButton b = owner.btnList.get(i);
					//a background button's hilite on the card asked about (sharedHilite false: each card has its own)
					if(bg) b = b.forCard(ownerCard);
					if(b.group==family && b.getHilite()){
						result.theResult = (bg ? "background button " : "card button ")+(i+1);
						//of <card>: the card is named too (HyperCard J-2.3: card button 10 of card id 2817)
						if(params.length>=2 && ownerCard!=HZ.stack().curCard) result.theResult += " of card id "+ownerCard.id;
						break;
					}
				}
			}
		}
		else if(UiHost.get().programsFunction(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("numtochar"))
		{
			int i = Integer.valueOf(params[0]);
			if(i<=0||i>65535) result.theResult = "";
			else{
				char c = (char)i;
				//92 is the yen sign of a Japanese stack, as its text reads that byte (HC J-2.3: numToChar(92) = "¥" = "\")
				if(i==92 && scriptEncoding()==StackTextEncoding.JAPANESE){
					String one = legacyChar(i);
					if(one!=null) c = one.charAt(0);
				}
				//128〜255 はスタックの文字コードの1バイト文字(HyperCard J-2.3: numToChar(194) = "ﾂ"(継続記号)、
				//numToChar(177) = "ｱ"。Mac OS Roman のスタックなら numToChar(165) = "•")
				if(i>=128 && i<=255 && fromOpenXTalk(target)){
					//an OpenXTalk stack's bytes are Mac OS Roman: numToChar(165) = "•"
					c = new String(new byte[]{(byte)i}, java.nio.charset.Charset.forName("x-MacRoman")).charAt(0);
				}
				else if(i>=128 && i<=255){
					String one = legacyChar(i);
					if(one!=null) c = one.charAt(0);
					//a Shift-JIS lead byte alone is one byte in HC J-2.3 (numToChar(142): length 1, $8E to an external): the raw
					//byte as MacJapaneseDecoder keeps one (U+EF00+byte, written back as that byte); U+008E counted as two bytes
					else if(scriptEncoding()==StackTextEncoding.JAPANESE) c = (char)(MacJapaneseDecoder.RAW_BYTES+i);
				}
				//charToNumと対称に、13(CR)は内部の改行\n、10(LF)は\rにする
				if(c=='\r') c = '\n';
				else if(c=='\n') c = '\r';
				result.theResult = Character.toString(c);
			}
		}
		//
		//プロパティも関数と同じ扱い。こいつらはsetできる。
		//
		else if(UiHost.get().settingsFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("dragspeed")){
			result.theResult = Integer.toString(TTalk.dragspeed);
			result.ret = 0;
		}
		else if(message.equals("playloudness")){ //LiveCode: how loud the sounds play starts are, 0-100
			result.theResult = Integer.toString(HzSound.playLoudness);
			result.ret = 0;
		}
		else if(0==message.compareTo("spacestyle3d")){ //how the stack is shown in space now (REALITYKIT-SPEC-ja.md §3.3)
			result.theResult = SpaceStyle3D.current();
			result.ret = 0;
		}
		else if(UiHost.get().paintFunctions(message, params, target, memData, isFunc, result)){}
		else return CallSystemFunction4(message, params, target, memData, isFunc, result);
		result.ret = 0;
		if(result.theResult==null) result.theResult = "";
		return result;
	}

	private static Result CallSystemFunction4(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result)
		throws xTalkException
	{
		if(UiHost.get().paintLayerFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("language")){
			//スクリプトの言語(HyperCard J-2.3 でも "English")。HyperZebra の表示言語(PCARD.pc.lang)ではない
			result.theResult = "English";
			result.ret = 0;
		}
		else if(0==message.compareTo("lockscreen")){
			result.theResult = Boolean.toString(HZ.lockedScreen);
			result.ret = 0;
		}
		else if(0==message.compareTo("lockmessages")){
			result.theResult = Boolean.toString(TTalk.lockMessages);
			result.ret = 0;
		}
		else if(0==message.compareTo("lockerrordialogs")){
			result.theResult = Boolean.toString(TTalk.lockErrorDialogs);
			result.ret = 0;
		}
		else if(UiHost.get().watcherFunctions(message, params, target, memData, isFunc, result)){}
		else if(0==message.compareTo("stacksinuse")){
			//start using しているスタックのパス(メッセージパス順、return区切り)。カレントスタック自身は含まない
			StringBuilder sb = new StringBuilder();
			if(HZ.stack()!=null && HZ.stack().usingStacks!=null){
				for(OStack u : HZ.stack().usingStacks){
					if(u==null || u.path==null) continue;
					String path = TTalk.stackIdentityPath(u.path);
					//Homeスタック(./home)はメッセージパスの一部で、stacksInUseには含まれない
					if(u==HZ.home || path.equals(TTalk.stackIdentityPath("./home"))) continue;
					if(sb.length()>0) sb.append('\n');
					//Mac paths, as the stacks gives them (UxDeleteFile compares each line with the stack's path: "File is busy" instead
					//of "Stack is in using" when the line was the host path of the .hzb)
					sb.append(Platform.get().normalize(u.file!=null ? u.stackPathName() : TTalk.macStackPath(u.path), UnicodeNorm.Form.NFC));
				}
			}
			result.theResult = sb.toString();
			result.ret = 0;
		}
		else if(0==message.compareTo("textfont")){
			result.theResult = paintTextFont();
			result.ret = 0;
		}
		else if(UiHost.get().paintTextFunctions(message, params, target, memData, isFunc, result)){}
		else if(message.equals("randomseed")){
			result.theResult = HzRandom.seedText(); //(the seed random() goes by: HzRandom)
			result.ret = 0;
		}
		else if(message.equals("soundchannel")){
			result.theResult = SoundChannels.current().name; //(the name of a channel: not in a HyperCard stack, whose play uses the first one)
		}
		else if(compatibilityProperties.containsKey(message)){
			result.theResult = compatibilityProperties.get(message);
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("checkHCFont")){
			//Homeスタックの関数
			result.theResult = ""; //とにかくemptyで
			result.ret = 0;
		}
		else{
			System.out.println("未定義の関数/プロパティ:"+message);
			if(Boolean.getBoolean("dbg.undef")) new Throwable().printStackTrace(System.out);
			return result; //ret=1のまま返す
		}
		result.ret = 0;
		if(result.theResult==null) result.theResult = "";
		return result;
	}

	
	
	/** Commands and functions of a host's own that come at the end of the message path, after every handler and before
	 *  HyperCard's (the command line's test runner: HzTest). A Result to take the message, null to let it go on. */
	interface SystemMessageHook { Result call(String message, String[] params, OObject target, MemoryData memData, boolean isFunc) throws xTalkException; }
	static volatile SystemMessageHook systemMessageHook;

	//システムメッセージおよびXCMD,XFCN
	public static Result CallSystemMessage(String message, String[] params, OObject target, MemoryData memData, boolean isFunc)
		throws xTalkException 
	{
		SystemMessageHook hook = systemMessageHook;
		if(hook!=null){
			Result taken = hook.call(message, params, target, memData, isFunc);
			if(taken!=null) return taken;
		}
		Result result = new Result();
		result.ret = 1;//見つからなければ1

		//下のメッセージ名のどれでもなければ(関数呼び出しなど)、名前を順に比べずに XCMD/組み込み関数の処理へ進む。
		//compareToIgnoreCase は ı(U+0131) のような文字も ASCII の文字と同じとみなすので、ASCII の名前のときだけ省く
		//(HyperZebra's quiet messages go on too: one only in QUIET_MESSAGE_NAMES - spaceStyleChanged3D - was an unknown command
		//here and stopped the player when the Apple app's space opened, 2026-12-04)
		if(isAscii(message) && !SYSTEM_MESSAGE_NAMES.contains(message.toLowerCase(java.util.Locale.ROOT))
				&& !QUIET_MESSAGE_NAMES.contains(message.toLowerCase(java.util.Locale.ROOT))){
			return callExternalOrFunction(message, params, target, memData, isFunc, result);
		}
		//a function call is never one of HyperCard's messages: Palette("Install",…) is the stack's own XFCN (PaletteXFCN's
		//tear-off palette never appeared: the call ended in the built-in palette command)
		if(isFunc && UiHost.get().tXcmdExternalOwner(message, "function")!=null){
			return callExternalOrFunction(message, params, target, memData, isFunc, result);
		}
		//a 68K external named like one of HyperCard's own messages takes it as the message passes the stack, before
		//HyperCard's handling (Best of HC Externals' ErrorDialog XCMD; also moveWindow/resume/openField…). One that sets
		//passFlag lets HyperCard's own handling below run. Picture stays the built-in stand-in (stacks carry copies of
		//HyperCard's own Picture XCMD), Palette too when it names a PLTE resource as HyperCard's palette does; another
		//external named Palette is the stack's own (Palette Stack's pltt XCMD: Palette "G","Logo","LogoPal")
		if(!isFunc && !message.equalsIgnoreCase("picture") && !(message.equalsIgnoreCase("palette") && namesPlteResource(params)) &&
				UiHost.get().tXcmdRunnable68kExternal(message, "command")){
			Result taken = UiHost.get().tXcmdCallExternalCommand(message, params, target, memData, false, result);
			if(taken.ret==0) return taken;
			result = new Result();
			result.ret = 1;
		}

		if(message.equalsIgnoreCase("mouseDown")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseUp")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseLeave")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseEnter")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseWithin")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseStillDown")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseDoubleClick")){
			result.ret = 0;
		}
		//表(tableStyle)のフィールドが送るメッセージ: ハンドラが無ければ何もしない
		else if(message.equalsIgnoreCase("sortTable") || message.equalsIgnoreCase("closeField") ||
				//HyperCard's own messages with nothing more to do when a script passes them (Graph Maker: on exitField … pass exitField)
				message.equalsIgnoreCase("exitField") || message.equalsIgnoreCase("openField") ||
				message.equalsIgnoreCase("resumeStack") || message.equalsIgnoreCase("suspendStack") ||
				message.equalsIgnoreCase("suspend") ||
				message.equalsIgnoreCase("moveWindow") || message.equalsIgnoreCase("errorDialog")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("resume")){
			//HyperCard's resume (the application came to the front): nothing more. resume game (SPRITE-GAMELOOP-SPEC-ja.md §5.3) is
			//this message with "game": a script's own on resume gets it first, as any command
			if(params!=null && params.length==1 && params[0].trim().equalsIgnoreCase("game")) GameLoop.setPaused(false);
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("mouseUpInPicture") ||
				message.equalsIgnoreCase("mouseDownInPicture") ||
				message.equalsIgnoreCase("openPicture") ||
				message.equalsIgnoreCase("closePicture") ||
				message.equalsIgnoreCase("openPalette") ||
				message.equalsIgnoreCase("closePalette") ||
				message.equalsIgnoreCase("openMovie") ||
				message.equalsIgnoreCase("closeMovie") ||
				message.equalsIgnoreCase("mouseDownInMovie") ||
				message.equalsIgnoreCase("mouseUpInMovie") ||
				message.equalsIgnoreCase("mouseStillDownInMovie") ||
				//Movie XCMD 1.2 reports what the user did with the controller (Myst Preview: movieRateChanged at every play)
				message.equalsIgnoreCase("movieRateChanged") ||
				message.equalsIgnoreCase("movieTimeChanged") ||
				message.equalsIgnoreCase("movieVolumeChanged")){
			//the Picture / Palette / Movie XCMDs' messages to the card: nothing to do when no script takes them
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("startUp")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("openStack")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("closeStack")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("openCard")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("closeCard")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("openBackground")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("closeBackground")){
			result.ret = 0;
		}
		//start task's end (ScriptTasks): a target with no handler for it lets it go, as a system message
		else if(message.equalsIgnoreCase("taskCompleted") || message.equalsIgnoreCase("taskFailed") || message.equalsIgnoreCase("taskCancelled")){
			result.ret = 0;
		}
		//カード/bgの作成・削除時のシステムメッセージ(GMenuBrowse.doMenuが送る)
		else if(message.equalsIgnoreCase("newCard") || message.equalsIgnoreCase("deleteCard") ||
				message.equalsIgnoreCase("newBackground") || message.equalsIgnoreCase("deleteBackground") ||
				message.equalsIgnoreCase("newButton") || message.equalsIgnoreCase("newField") ||
				message.equalsIgnoreCase("deleteButton") || message.equalsIgnoreCase("deleteField") ||
				message.equalsIgnoreCase("newPanel") || message.equalsIgnoreCase("deletePanel") ||
				message.equalsIgnoreCase("newStack") || message.equalsIgnoreCase("mouseStillDown") ||
				message.equalsIgnoreCase("mouseMove") || //(OpenXTalk's mouseMove, sent to a converted stack: passed, it ends here)
				message.equalsIgnoreCase("collide3D") || message.equalsIgnoreCase("endCollide3D") || message.equalsIgnoreCase("breakJoint3D") || //(3D physics' touches and broken joints, §14.1)
				//3D game time, triggers and clips (§7, §4.4): stepFrames already queued when their handler was taken away, a trigger
				//and the models and cameras in it that have no script, a clip played once to its end
				message.equalsIgnoreCase("stepFrame") || message.equalsIgnoreCase("enterTrigger3D") ||
				message.equalsIgnoreCase("exitTrigger3D") || message.equalsIgnoreCase("animationEnd3D") ||
				message.equalsIgnoreCase("emitterDone3D") || //(an emitter3D's last particle gone: PARTICLE-3D-SPEC-ja.md §4.4)
				message.equalsIgnoreCase("walkEnd3D") || //(a walk's end: 3D-RPG-SAMPLE-SPEC-ja.md §4.1)
				message.equalsIgnoreCase("cooldownEnd") || //(a button's wait after a press is over: §4.5)
				message.equalsIgnoreCase("tweenDone") || message.equalsIgnoreCase("tweenStep") || //(a tween's end and its value: TWEEN-SPEC-ja.md §3.5)
				message.equalsIgnoreCase("walkEnd2D") || message.equalsIgnoreCase("walkStep2D") || //(a sprite's walk: PATHFINDING-2D-SPEC-ja.md §3.3)
				message.equalsIgnoreCase("dialogueLine") || message.equalsIgnoreCase("dialogueChoice") || message.equalsIgnoreCase("dialogueDone") || //(DIALOGUE-SPEC-ja.md §3.6)
				message.equalsIgnoreCase("enterState") || message.equalsIgnoreCase("exitState") || //(a state's change: STATE-MACHINE-SPEC-ja.md §3.2)
				message.equalsIgnoreCase("revealDone") || //(a field's reveal has shown all its text: TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md)
				//the game loop's pause game and resume game (SPRITE-GAMELOOP-SPEC-ja.md §5.3)
				message.equalsIgnoreCase("gamePaused") || message.equalsIgnoreCase("gameResumed") ||
				//sprites made and gone, touches (§4.1, §5.2 ⑥)
				message.equalsIgnoreCase("spawned") || message.equalsIgnoreCase("despawned") || message.equalsIgnoreCase("spriteHit") || message.equalsIgnoreCase("spriteHitEnd")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("idle")){
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("keydown")){
			TTalk.keyDownLeftThePath();
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("commandkeydown")){
			TTalk.commandKeyLeftThePath();
			result.ret = 0;
		}
		else if(0==message.compareTo("doMenu")){
			//メニュー選択がスクリプトに捕まえられなかった: 組み込みのメニュー動作/menuMessage
			UiHost.get().doMenu(params.length>0 ? params[0] : "", params.length>1 ? params[1] : null);
			result.ret = 0;
		}
		else if(0==message.compareTo("arrowKey")){
			//ユーザーの矢印キー: スクリプトで捕まえられなければカード移動(左右)/リーセント履歴(上下)。
			//textArrows が true でフィールド編集中なら Swing 側が挿入ポイントを動かすので何もしない
			OField caret = findFocusedOrClickedField();
			boolean textArrows = compatibilityProperty("textArrows").equalsIgnoreCase("true");
			if(textArrows && caret!=null && caret.hasView() && caret.view().isFocusOwner()){
				//(the desktop: Swing has moved it)
			}else if(textArrows && caret!=null && !caret.hasView() && caret==TTalk.openField && UiHost.get().fieldHasView(caret)){
				//the browser player has no Swing view: the open field's insertion point moves here (Sedit3.1's set textArrows
				//to true: the arrows went to the card, go next, and the selection was lost)
				UiHost.get().moveCaretInView(null, message, params[0], memData, caret);
			}else if(TTalk.arrowStays()){
				//an arrow the game reads as an action (INPUT-TOUCH-PWA-SPEC-ja.md §3.7): no card move
			}else{
				TTalk.arrowKeyNavigation(params[0]);
			}
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("controlkey") || message.equalsIgnoreCase("functionkey") ||
				message.equalsIgnoreCase("returnkey") || message.equalsIgnoreCase("enterkey") ||
				message.equalsIgnoreCase("returninfield") || message.equalsIgnoreCase("enterinfield") ||
				message.equalsIgnoreCase("tabkey")){
			//キーボードコマンドが最後まで届いた: 組み込み動作はコマンド側(TTalk.keyboardCommand)で行う
			result.ret = 0;
		}
		else if(!isFunc && QUIET_MESSAGE_NAMES.contains(message.toLowerCase(java.util.Locale.ROOT))){
			//HyperZebra's own messages with nothing built in (the fingers, the game loop, 3D events): no handler took it, nothing
			//happens (touchStart reached here as an unknown command: every touch on the web player stopped it with an error,
			//2026-12-03 Vision Pro check)
			result.ret = 0;
		}
		else if(message.equalsIgnoreCase("picture")){ return UiHost.get().pictureCommand(message, params, target, memData, isFunc, result); }
		else if(message.equalsIgnoreCase("palette")){ return UiHost.get().paletteCommand(message, params, target, memData, isFunc, result); }
		else{
			return callExternalOrFunction(message, params, target, memData, isFunc, result);
		}
		
		return result;
	}

	/** One of HyperCard's own messages (openStack, mouseUp…), lower case */
	static boolean isSystemMessage(String lowerName) { return SYSTEM_MESSAGE_NAMES.contains(lowerName); }
	private static final java.util.Set<String> SYSTEM_MESSAGE_NAMES = java.util.Set.of(
		"arrowkey", "closebackground", "closecard", "closefield", "closemovie", "closepalette", "closepicture", "openpicture",
		"closestack", "commandkeydown", "controlkey", "deletebackground", "deletebutton", "deletecard",
		"deletefield", "domenu", "enterinfield", "enterkey", "functionkey", "idle",
		"keydown", "mousedoubleclick", "mousedown", "mousedowninmovie", "mousedowninpicture", "mouseenter",
		"mouseleave", "mousestilldown", "mouseup", "mouseupinmovie", "mouseupinpicture", "mousewithin",
		"mousestilldowninmovie", "movieratechanged", "movietimechanged", "movievolumechanged",
		"newbackground", "newbutton", "newcard", "newfield", "newpanel", "deletepanel", "newstack", "openbackground",
		"opencard", "openmovie", "openpalette", "openstack", "palette", "picture",
		"returninfield", "returnkey", "sorttable", "startup", "tabkey",
		"exitfield", "openfield", "resumestack", "suspendstack", "resume", "suspend", "movewindow", "errordialog",
		"taskcompleted", "taskfailed", "taskcancelled", "mousemove", "collide3d", "endcollide3d", "breakjoint3d",
		"stepframe", "entertrigger3d", "exittrigger3d", "animationend3d", "emitterdone3d", "walkend3d", "walkend2d", "walkstep2d", "cooldownend", "revealdone", "dialogueline", "dialoguechoice", "dialoguedone", "tweendone", "tweenstep",
		"enterstate", "exitstate", "gamepaused", "gameresumed", "spawned", "despawned", "spritehit", "spritehitend", "spritehittile", "touchstart", "touchmove", "touchend");

	/** HyperZebra's own messages that do nothing when no handler takes them */
	private static final java.util.Set<String> QUIET_MESSAGE_NAMES = java.util.Set.of(
		"mousemove", "collide3d", "endcollide3d", "breakjoint3d", "stepframe", "entertrigger3d", "exittrigger3d", "animationend3d",
		"emitterdone3d", "walkend3d", "walkend2d", "walkstep2d", "cooldownend", "revealdone", "dialogueline", "dialoguechoice", "dialoguedone", "tweendone", "tweenstep", "enterstate", "exitstate", "gamepaused", "gameresumed", "spawned", "despawned", "spritehit", "spritehitend", "spritehittile",
		"touchstart", "touchmove", "touchend", "taskcompleted", "taskfailed", "taskcancelled", "spacestylechanged3d");

	/** touchControls: auto, none or action names (each one of the stack's): checked, written as given (commas, single spaces) */
	static String touchControlsValue(String value) throws xTalkException {
		String v = value==null ? "" : value.trim();
		if(v.isEmpty() || v.equalsIgnoreCase("auto") || v.equalsIgnoreCase("none")) return v.toLowerCase(java.util.Locale.ROOT);
		java.util.Map<String, InputActions.Action> table = InputActions.of(HZ.stack());
		java.util.List<String> names = new java.util.ArrayList<String>();
		for(String n : v.split(",")){
			String k = InputActions.key(n);
			if(k.isEmpty()) continue;
			if(!table.containsKey(k) && !(k.equals("move") && table.containsKey("move x"))) throw new xTalkException("No such action: {0}", n.trim());
			names.add(n.trim().replaceAll("\\s+", " "));
		}
		return String.join(", ", names);
	}

	/** palette <name>: the name of a PLTE resource of the stack or an open palette (HyperCard's own palette command) */
	private static boolean namesPlteResource(String[] params) {
		if(params==null || params.length<1 || params[0]==null || params[0].isEmpty()) return false; //HyperCard's needs a name
		if(OWindow.findPaletteWindow(params[0])!=null) return true;
		OStack st = Host.get().hasCardWindow() ? HZ.stack() : null;
		if(st==null || st.rsrc==null) return true;
		for(Rsrc.PlteClass plte : st.rsrc.plteList) if(plte.name!=null && plte.name.equalsIgnoreCase(params[0])) return true;
		return false;
	}

	private static boolean isAscii(String s) {
		for(int i=0; i<s.length(); i++) if(s.charAt(i)>=0x80) return false;
		return true;
	}

	//システムメッセージ以外: スタックの XCMD/XFCN、HyperCard 自前の XCMD、組み込み関数
	/** The screen effects are the Pixel Editing extension's: false, after checking, so the setter below takes them */
	private static boolean checkPixels() throws xTalkException { Extensions.check(HZ.stack(), Extensions.PIXELS); return false; }
	private static Result callExternalOrFunction(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result)
		throws xTalkException
	{
		if(UiHost.get().tXcmdExternalOwner(message, isFunc ? "function" : "command")!=null) //the open stack's, a using stack's or Home's
		{
			return UiHost.get().tXcmdCallExternalCommand(message,params, target, memData, isFunc, result);
		}
		else if(isFunc && StackExtensions.running()!=null && (result.theResult = StackExtensions.ownFunction(message.toLowerCase(java.util.Locale.ROOT), params))!=null){
			result.ret = 0; //moduleCall/moduleText/extensionFile in a third-party extension's own handler
			return result;
		}
		else if(StackExtensions.owner(message, isFunc)!=null){
			//a third-party extension's word the stack declares: after the stack's own externals, as an XCMD (StackExtensions)
			return StackExtensions.call(StackExtensions.owner(message, isFunc), message, params, target, memData, isFunc);
		}
		else if(SpriteWords.handles(message, isFunc)){
			//the sprite functions (spritesAt(…), spriteHits(…)…, SPRITE-GAMELOOP-SPEC-ja.md §3.5): after the stack's own externals
			result.theResult = SpriteWords.run(message, params);
			result.ret = 0;
			return result;
		}
		else if(TileWords.handles(message, isFunc) && TTalk.spritesOn()){
			//the tile functions (tileAt(…), cellAt(…)…, TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.4)
			result.theResult = TileWords.run(message, params);
			result.ret = 0;
			return result;
		}
		else if(Walk2DWords.handles(message, isFunc) && TTalk.spritesOn()){
			//the 2D way finding's functions (walkPath2D(…), cellPath(…)…, PATHFINDING-2D-SPEC-ja.md §3.4, §3.5)
			result.theResult = Walk2DWords.run(message, params);
			result.ret = 0;
			return result;
		}
		else if(Scene3DWords.handles(message, isFunc)){
			//the 3D functions (clickNode3D(), screenLoc3D(…), rayCast3D(…)…): after the stack's own externals
			result.theResult = Scene3DWords.run(message, params);
			result.ret = 0;
			return result;
		}
		else if(Rtc.handles(message, isFunc)){
			//the WebRTC extension's commands and functions (rtcJoin, rtcPeers()…, RTC-ja.md): after the stack's own externals
			result.theResult = Rtc.run(message, params);
			result.ret = 0;
			return result;
		}
		else if(!isFunc && Rtc.isNotification(message)){
			result.ret = 0; //rtcPeerJoined, rtcMessage … no handler took: the room sends them whether or not one does
		}
		else if(!isFunc && Physics2D.isNotification(message)){
			result.ret = 0; //collide2D, enterTrigger2D … no handler took: the world sends them whether or not one does
		}
		else if(Physics2D.handles(message, isFunc)){
			//the 2D physics' commands and functions (grab2D, rayCastBody2D()…, BOX2D-ja.md): after the stack's own externals
			result.theResult = Physics2D.run(message, params, target, memData);
			result.ret = 0;
			return result;
		}
		else if(Physics2D.isOldWord(message)){
			throw new xTalkException("{0}: the b2k… words were replaced by HyperZebra's own physics words (BOX2D-ja.md)", message);
		}
		else if(!isFunc && (message.equalsIgnoreCase("addcolor") || message.equalsIgnoreCase("movie"))){
			//AddColor は HyperCard 2.2 以降、Movie は HyperCard 2.4 が自前で持つ XCMD(スタック側にリソースは無い): 組み込みの実装へ
			return UiHost.get().tXcmdCallExternalCommand(message,params, target, memData, isFunc, result);
		}
		else if(!isFunc && homeUserLevelHandler(message)){
			result.ret = 0;
		}
		else if(!isFunc && (message.equalsIgnoreCase("preOpenStack") || message.equalsIgnoreCase("preOpenBackground") || message.equalsIgnoreCase("preOpenCard"))){
			result.ret = 0; //OpenXTalk messages a handler passed on: nothing else takes them
		}
		else{
			result = CallSystemFunction(message.toLowerCase(), params, target, memData, isFunc);
			if(result.ret!=0){
				System.out.println("未定義の関数:"+message);
				String missing = StackExtensions.missingNote(); //(the stack uses an extension that is not here: say so)
				if(missing!=null) throw new xTalkException("{0} ({1})", UiHost.get().osaScriptCantUnderstand(message, target), missing);
				throw new xTalkException(UiHost.get().osaScriptCantUnderstand(message, target));
			}
		}
		return result;
	}

	private static Integer homeSavedUserLevel;

	/**
	 * setUserLevelFive / restoreUserLevel: handlers of the HyperCard 2.x Home stack script (J-2.3, 2.2, Player 2.4.1)
	 * that stacks call ("GG REMIX" suspendStack). HyperZebra's own Home has no stack script, so a message no handler
	 * took ends here: setUserLevelFive keeps the current level and sets 5, restoreUserLevel brings the kept level back
	 * (nothing when none was kept). getHomeInfo (Home 1.x/2.x) brings back the preference level.
	 */
	private static boolean homeUserLevelHandler(String message){
		if(message.equalsIgnoreCase("setUserLevelFive")){
			homeSavedUserLevel = UiHost.get().stackProtectionEffectiveUserLevel();
			HZ.userLevel = 5;
		}
		else if(message.equalsIgnoreCase("restoreUserLevel")){
			if(homeSavedUserLevel==null) return true;
			HZ.userLevel = homeSavedUserLevel;
		}
		else if(message.equalsIgnoreCase("getHomeInfo")){
			//HyperCard 1.x/2.x Home: re-applies the User Preferences card (user level etc.); stacks call it in
			//closeStack/CheckGlobals (If Monks Had Macs). Without the card the level is HyperZebra's preference level, 5.
			applyHomePreferences();
		}
		else return false;
		UiHost.get().enforceUserLevel();
		return true;
	}

	/**
	 * What Home's getHomeInfo does with its "User Preferences" card (HomeStack.addPreferenceCards): the user level of
	 * the hidden field "User Level", the powerKeys/textArrows/blindTyping of its check boxes, the global UserName, and
	 * the globals Stacks, Applications and Documents from the background field "Paths" of the search path cards.
	 */
	private static void applyHomePreferences(){
		int level = 5;
		OStack home = TTalk.homeStackObject();
		OCard prefs = home==null ? null : HomeStack.cardNamed(home, HomeStack.PREFERENCES_CARD);
		if(prefs!=null){
			OField levelField = prefs.GetFld("User Level");
			try { if(levelField!=null) level = Math.max(1, Math.min(5, Integer.parseInt(levelField.getText().trim()))); }
			catch(NumberFormatException e){ /* HyperZebra's level */ }
			OButton b = prefs.GetBtn("Power Keys");
			if(b!=null) UiHost.get().paintToolSetPowerKeys(b.getHilite());
			b = prefs.GetBtn("Text Arrows");
			if(b==null) b = prefs.GetBtn("Arrow Keys in Text"); //HyperCard 2.x Home's name
			if(b!=null) compatibilityProperties.put("textarrows", Boolean.toString(b.getHilite()));
			b = prefs.GetBtn("Blind Typing");
			if(b!=null) compatibilityProperties.put("blindtyping", Boolean.toString(b.getHilite()));
			OField name = prefs.GetFld("User Name");
			TTalk.setGlobal("UserName", name==null ? "" : name.getText());
			for(String card: HomeStack.PATH_CARDS) TTalk.setGlobal(card, homePaths(home, card));
		}
		HZ.userLevel = level;
	}
	/** The background field "Paths" of Home's search path card {@code card}; empty when there is none. */
	private static String homePaths(OStack home, String card){
		OCard cd = HomeStack.cardNamed(home, card);
		OBackground bg = cd==null ? null : home.GetBackgroundbyId(cd.bgid);
		OField field = bg==null ? null : bg.GetFld("Paths");
		if(field==null) return "";
		for(OBgFieldData data: cd.bgfldList) if(data.id==field.id) return data.text==null ? "" : data.text;
		return "";
	}

	static Point parsePaletteLocation(String value) {
		if(value==null) return null;
		String[] items = value.trim().split("\\s*,\\s*");
		if(items.length!=2) return null;
		try {
			return new Point(Integer.parseInt(items[0]), Integer.parseInt(items[1]));
		} catch (NumberFormatException e) {
			return null;
		}
	}

	static Point paletteLocationOnScreen(Point cardOrigin, Point paletteLocation) {
		return new Point(cardOrigin.x+paletteLocation.x, cardOrigin.y+paletteLocation.y);
	}

	/** Opens a palette window for {@code plte} at params[1] (card coordinates; HyperCard's 10,20 without) and sends openPalette. */
	private static void openPaletteWindow(Rsrc.PlteClass plte, BufferedImage image, String[] params) { UiHost.get().openPaletteWindow(plte, image, params); }

	static java.awt.Rectangle paletteButtonBounds(java.awt.Rectangle source, Point pictOrigin) {
		return new java.awt.Rectangle(source.x-pictOrigin.x, source.y-pictOrigin.y,
			source.width, source.height);
	}

	static BufferedImage normalizePaletteImage(BufferedImage source, Point pictOrigin) { return UiHost.get().normalizePaletteImage(source, pictOrigin); }
	
	

	/** パレットのボタンが押された: そのメッセージ(複数行も可)をスクリプトスレッドで実行する */
	static void sendPaletteMessage(String message){
		try { TTalk.doScriptforMenu(message); } catch (xTalkException e) {}
	}
	
	//偶数丸め
	/** SANE(HyperCard)と同じ「.5は偶数側へ」の丸め。負数や2^31を超える値でも正しく丸める */
	static long IEEE_Round(double v){
		return (long)HzMath.rint(v);
	}

	//整数値のdoubleを指数表記や".0"なしの文字列にする(trunc/round用)
	static String wholeNumberString(double v){
		if(Double.isNaN(v) || Double.isInfinite(v)) return TTalk.formatRawNumber(v);
		if(Math.abs(v)<9.007199254740992E15) return Long.toString((long)v);
		return new java.math.BigDecimal(v).toPlainString();
	}
	
	/** disk <name> (the diskSpace of disk X, there is a disk X): the disks as the 68K programs see them (FileSystem68k) —
	 *  "HyperZebra HD" (the folder of the virtual System Folder), "Macintosh HD" (the root), "Home", the volumes under /Volumes —
	 *  or an absolute path. null when there is no such disk */
	static File diskFolder(String name){
		if(name==null || name.isEmpty()) return null;
		if(name.equalsIgnoreCase(ClassicMac.BOOT_VOLUME_NAME)) return UiHost.get().quickTimeServiceSystemFolder().getParentFile();
		if(name.equalsIgnoreCase("Home")) return new File(System.getProperty("user.home"));
		if(name.equalsIgnoreCase("Macintosh HD")) return new File(File.listRoots()!=null && File.listRoots().length>0 ? File.listRoots()[0].getPath() : "/");
		File mountedDisk = UiHost.get().mountedDiskFolder(name); if(mountedDisk!=null) return mountedDisk;
		File[] roots = File.listRoots();
		if(roots!=null) for(File root : roots){ if(name.equalsIgnoreCase(root.getPath().replace("\\","").replace(":",""))) return root; }
		File volume = new File(name.startsWith("/") ? name : "/Volumes/"+name);
		return volume.isDirectory() ? volume : null;
	}

	/** picture <file>,file / open picture: a PICT file or one Java reads (PNG, JPEG, GIF…). null when the file is neither */
	static BufferedImage loadPictureFile(String path){ return UiHost.get().loadPictureFile(path); }

	/** The message box in the card-window coordinates "set the loc of msg" uses. */
	static java.awt.Rectangle messageBoxRect(){ return UiHost.get().messageBoxRect(); }

	/** loc/rect/left/…/visible of HyperCard's Scroll/FatBits windoids: kept, nothing is shown. False for another property. */
	private static boolean setHcWindowProperty(OHcWindow w, String prpty, String value) throws xTalkException {
		//answer/ask: a side or corner set alone moves the dialog from where it would come up now
		if(w.isDialog() && !w.placed && !prpty.equals("visible") && Host.get().hasCardWindow() && HZ.stack()!=null){
			java.awt.Point at = w.dialogTopLeft(HZ.stack().width, HZ.stack().height);
			w.left = at.x; w.top = at.y;
		}
		if(w.isDialog() && !prpty.equals("visible")) w.placed = true;
		if(w.setSetting(prpty, value)) return true;
		switch(prpty){
			case "visible": w.setVisible(propertyBoolean("visible", value)); return true;
			case "loc": case "location": case "topleft": {
				String[] xy = value.split(",", -1);
				if(xy.length!=2) throw new xTalkException("Coordinates are required here");
				w.left = propertyInteger(prpty, xy[0].trim()); w.top = propertyInteger(prpty, xy[1].trim()); return true;
			}
			case "rect": case "rectangle": {
				String[] p = value.split(",", -1);
				if(p.length!=4) throw new xTalkException("rect requires four coordinates");
				int x = propertyInteger(prpty, p[0].trim()), y = propertyInteger(prpty, p[1].trim());
				w.width = propertyInteger(prpty, p[2].trim())-x; w.height = propertyInteger(prpty, p[3].trim())-y; w.left = x; w.top = y; return true;
			}
			case "left": w.left = propertyInteger(prpty, value.trim()); return true;
			case "top": w.top = propertyInteger(prpty, value.trim()); return true;
			case "right": w.left = propertyInteger(prpty, value.trim())-w.width; return true;
			case "bottom": w.top = propertyInteger(prpty, value.trim())-w.height; return true;
		}
		return false;
	}

	/** left/top/…/rect of a window whose loc is its top-left corner, or null for another property. */
	static String rectProperty(java.awt.Rectangle r, String prpty){
		switch(prpty){
			case "left": return Integer.toString(r.x);
			case "top": return Integer.toString(r.y);
			case "right": return Integer.toString(r.x+r.width);
			case "bottom": return Integer.toString(r.y+r.height);
			case "topleft": case "loc": case "location": return r.x+","+r.y;
			case "botright": case "bottomright": return (r.x+r.width)+","+(r.y+r.height);
			case "rect": case "rectangle": return r.x+","+r.y+","+(r.x+r.width)+","+(r.y+r.height);
			case "width": return Integer.toString(r.width);
			case "height": return Integer.toString(r.height);
		}
		return null;
	}

	/** picture/paletteウインドウのプロパティ。該当しなければnull */
	static String getPictureWindowProperty(Object gpw, String prpty){ return UiHost.get().getPictureWindowProperty(gpw, prpty); }

	//---- pattern Nのプロパティ(画像オブジェクト風の語彙) ----
	// width/height … ドット数(ppatの規則で8/16/32/64)
	// imageData    … 1ドット4バイト(0,R,G,B)のバイナリ
	// text         … 1行1段、1ドット1文字("1"=前景インク、"0"=背景インク。色付きの
	//                ドットは明るさで丸める)。HyperCardのPATと同じ感覚で書ける
	// number/name  … 番号と"pattern N"
	static String getPatternProperty(OPattern op, String prpty) throws xTalkException { return UiHost.get().getPatternProperty(op, prpty); }

	static void setPatternProperty(OPattern op, String prpty, String value) throws xTalkException { UiHost.get().setPatternProperty(op, prpty, value); }

	//ペイントの色(brushColor/penColor=前景色、brushBackColor/penBackColor=背景色)。
	//値は他の色プロパティと同じ 0〜255 の r,g,b。背景色は"transparent"で透明になる。
	static String paintColorText(Color col){
		if(col==null) return "";
		if(col.getAlpha()==0) return "transparent";
		return colorText(col);
	}
	static Color paintColorValue(String name, String value, boolean allowTransparent) throws xTalkException {
		String v = value.trim();
		if(allowTransparent && (v.equalsIgnoreCase("transparent") || v.equalsIgnoreCase("none") || v.isEmpty())) return new Color(0,0,0,0);
		return colorValue(name, v);
	}

	/** A part's or the paint's colour as script text: "r,g,b" of 0-255 each */
	static String colorText(Color col){
		return col.getRed()+","+col.getGreen()+","+col.getBlue();
	}

	/** "r,g,b" of 0-255 each (or a colour name, #RRGGBB) as a colour. A number over 255 marks the older 16-bit form
	 *  (65535,0,0 is red), so scripts written for HyperZebra's former 0-65535 colours still give the same colour. */
	static Color colorValue(String name, String value) throws xTalkException {
		String v = value==null ? "" : value.trim();
		if(!v.isEmpty() && v.indexOf(',')<0){
			Color named = OShape.color(v);
			if(named!=null && named.getAlpha()!=0) return named;
		}
		String[] strs = v.split(",");
		int[] c = new int[3];
		try{
			if(strs.length!=3) throw new NumberFormatException();
			for(int i=0; i<3; i++) c[i] = Integer.parseInt(strs[i].trim());
		}catch(NumberFormatException e){
			if(name.equals("Color")) throw new xTalkException("Color must be specified as r,g,b");
			throw new xTalkException("{0} must be specified as r,g,b", name);
		}
		int max = 0;
		for(int x : c){
			if(x<0 || x>65535) throw new xTalkException("Color components must be between 0 and 255");
			max = Math.max(max, x);
		}
		if(max>255) return new Color(c[0]/256, c[1]/256, c[2]/256); //the older 16-bit form
		return new Color(c[0], c[1], c[2]);
	}

	/** The object is in a stack made from an OpenXTalk stack (its names and ids read as OpenXTalk's) */
	/** The name OpenXTalk gives a stack ("Ember Bricks", not stack "Ember Bricks"). */
	static String stackPlainName(OStack st){
		if(st.name!=null && !st.name.isEmpty()) return st.name;
		if(st.file!=null){
			File f = UiHost.get().stackBundleHost(st.file);
			if(f!=null){ String n = f.getName(); int dot = n.lastIndexOf('.'); return dot>0 ? n.substring(0,dot) : n; }
		}
		return st.getShortName();
	}
	/** set the defaultStack to X: X names the open stack (its plain name, short name or path). */
	static boolean isDefaultStackName(OStack st, String value){
		return value.equalsIgnoreCase(st.getShortName()) || value.equalsIgnoreCase(stackPlainName(st))
			|| value.equalsIgnoreCase(st.getLongName()) || value.equalsIgnoreCase(st.stackPathName());
	}
	static boolean fromOpenXTalk(OObject obj){
		OObject up = obj;
		for(int guard=0; up!=null && guard<8; guard++){
			if(up instanceof OCardBase cb) return cb.stack!=null && cb.stack.oxtOrigin;
			if(up instanceof OStack st) return st.oxtOrigin;
			up = up.parent;
		}
		return false;
	}

	public static String getProperty(
			String inProperty, OObject obj, OObject target, MemoryData memData) throws xTalkException
	{
		String prpty=inProperty.toLowerCase();
		if(obj!=null){ String viaHandler = TTalk.runGetProp(obj, inProperty); if(viaHandler!=null) return viaHandler; }
		if(prpty.equals("tweening") && obj!=null && obj.userProp(prpty)==null && TTalk.spritesOn()) return Boolean.toString(Tweens.tweening(obj)); //(TWEEN-SPEC-ja.md §3.3)
		if(States.isWord(prpty) && stateful(obj) && obj.userProp(prpty)==null && TTalk.spritesOn()) return States.get(obj, prpty); //(STATE-MACHINE-SPEC-ja.md §3.1)
		if((prpty.equals("obstacle") || prpty.equals("walkable")) && obj!=null && obj.userProp(prpty)==null && TTalk.spritesOn()){ String vw = WalkParts.get(obj, prpty); if(vw!=null) return vw; } //(walk2D: PATHFINDING-2D-SPEC-ja.md §3.2)
		if(obj instanceof ONode3D n3){ String v3 = n3.property(prpty); if(v3!=null) return v3; }
		//2D physics (BOX2D-ja.md): a part's physics, mass, velocity …, the card's gravity2D, walls2D
		if(obj!=null && obj.userProp(prpty)==null){ String v2 = Physics2D.get(obj, prpty); if(v2!=null) return v2; }
		if(obj instanceof OSprite sp && sp.userProp(prpty)==null){ String vs = sp.property(prpty); if(vs!=null) return vs; } //(SPRITE-GAMELOOP-SPEC-ja.md §3.1)
		//tile layers, tilesets, cells and tiles (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3)
		if(obj instanceof OTileLayer tl && tl.userProp(prpty)==null){ String vs = tl.property(prpty); if(vs!=null) return vs; }
		if(obj instanceof OPictureLayer pl && pl.userProp(prpty)==null){ String vs = pl.property(prpty); if(vs!=null) return vs; } //(§5.3)
		if(obj instanceof OEmitter em && em.userProp(prpty)==null){ String vs = em.property(prpty); if(vs!=null) return vs; } //(particle emitters: §4)
		if(obj instanceof OSoundChannel sc){ String vs = sc.property(prpty); if(vs!=null) return vs; throw new xTalkException("Unknown property {0} of {1}", inProperty, "soundChannel"); } //(SOUND-MIXER-SPEC-ja.md §3.3)
		if(obj instanceof OTileset tset && tset.userProp(prpty)==null){ String vs = tset.property(prpty); if(vs!=null) return vs; }
		if(obj instanceof OTileCell tc){ String vs = tc.property(prpty); if(vs!=null) return vs; throw new xTalkException("Unknown property {0} of {1}", inProperty, "cell"); }
		if(obj instanceof OTile tile) return tile.property(prpty);
		if(obj instanceof OMaterial3D m3){ String v3 = m3.property(prpty); if(v3!=null) return v3; }
		if(obj instanceof OShape s3 && s3.scene3d!=null){ String v3 = s3.scene3d.property(prpty); if(v3!=null) return v3; }
		//a card's or background's 3D space (3D-BASIC-SPEC-ja.md §4.1): its settings, unless the card has a custom property of that name
		if(obj instanceof OCardBase cbs && cbs.userProp(prpty)==null){ String vs = SpriteLayer.property(cbs, prpty); if(vs!=null) return vs; } //(SPRITE-GAMELOOP-SPEC-ja.md §3.2)
		if(obj instanceof OCardBase cb3 && cb3.userProp(prpty)==null){ String v3 = Scene3DWorld.property(cb3, prpty); if(v3!=null) return v3; }
		//the stack's look of its 3D (SHADER-SPEC-ja.md §11), unless the stack has a custom property of that name
		if(obj instanceof OStack st3 && st3.userProp(prpty)==null){ String v3 = Scene3DLook.property(st3, prpty); if(v3!=null) return v3; }
		if(obj instanceof OStack stp && prpty.equals("pausewheninactive")) return Boolean.toString(stp.pauseWhenInactive); //(SPRITE-GAMELOOP-SPEC-ja.md §5.3)
		if(obj instanceof OStack stt && prpty.equals("touchcontrols")) return stt.touchControls==null || stt.touchControls.isEmpty() ? "auto" : stt.touchControls; //(INPUT-TOUCH-PWA-SPEC-ja.md §4.2)
		if(obj instanceof OCard cdt && prpty.equals("touchcontrols")) return cdt.touchControls==null ? "" : cdt.touchControls; //(empty: the stack's)
		if(obj instanceof OStack stf && prpty.equals("touchfeedback")) return Boolean.toString(stf.touchFeedback);
		if(obj instanceof OStack svi && prpty.equals("saveid")) return SaveData.saveId(svi); //(SAVE-INSPECT-SPEC-ja.md §3.1)
		if(obj instanceof OStack svv && prpty.equals("saveversion")) return Integer.toString(SaveData.saveVersion(svv));
		if(obj instanceof OStack skc && prpty.equals("keepchanges")) return Boolean.toString(skc.keepChanges); //(§3.4)
		if(obj instanceof OStack sss && prpty.equals("showstats")) return Boolean.toString(sss.showStats); //(§4.3)
		if(obj instanceof OStack sts && prpty.equals("spacestyles3d")) return String.join(",", SpaceStyle3D.allowed(sts)); //(REALITYKIT-SPEC-ja.md §3.3)
		if(obj instanceof OStack sts && prpty.equals("defaultspacestyle3d")) return SpaceStyle3D.first(sts);
		if(obj instanceof OStack sts && prpty.equals("volumesize3d")){ float[] v = SpaceStyle3D.volume(sts); return ONode3D.num(v[0])+","+ONode3D.num(v[1])+","+ONode3D.num(v[2]); }
		if(obj instanceof OStack sto && prpty.equals("orientation")) return sto.orientation==null || sto.orientation.isEmpty() ? "any" : sto.orientation; //(INPUT-TOUCH-PWA-SPEC-ja.md §5.4)
		if(obj instanceof OStack stw && prpty.equals("webdisplay")) return stw.webDisplay==null || stw.webDisplay.isEmpty() ? "fullscreen" : stw.webDisplay;
		if(obj instanceof OStack stp && prpty.equals("playeractions")) return InputActions.playerText(stp); //(INPUT-TOUCH-PWA-SPEC-ja.md §3.5)
		if(obj instanceof OStack sta && prpty.equals("actions")) return InputActions.text(sta); //(INPUT-TOUCH-PWA-SPEC-ja.md §3.1: its own lines, then the standard ones)
		if(obj instanceof OStack stl && prpty.equals("spawnlimit")) return Integer.toString(stl.spawnLimit>0 ? stl.spawnLimit : SpriteLayer.MAX_SPAWNED); //(§4.1)
		{ String v3 = Part3DPlace.property(obj, prpty); if(v3!=null) return v3; } //a part put in the card's 3D space (§4.6)
		if(prpty.equals("itemdel")){ prpty="itemdelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("columndel")){ prpty="columndelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("rowdel")){ prpty="rowdelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("menuhistory") && obj instanceof OButton) return Integer.toString(((OButton)obj).getSelectedLine());
		//a button's wait after each press and what is left of it (Cooldowns: 3D-RPG-SAMPLE-SPEC-ja.md §4.5)
		if(prpty.equals("cooldown") && obj instanceof OButton cb) return OButton.number(cb.cooldown);
		if(prpty.equals("cooldownleft") && obj instanceof OButton cb) return OButton.number(Math.round(Cooldowns.left(cb)*1000)/1000.0);
		if(prpty.equals("htmltext") && obj instanceof OField){ //OpenXTalk: the text as HTML paragraphs; its readings as <ruby> (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3)
			OField hf=(OField)obj;
			return hf.hasRubies() ? Ruby.toHtml(hf.getText(), hf.rubiesNow()) : htmlOfText(hf.getText());
		}
		if(obj instanceof OField rf && TTalk.spritesOn()){
			//the readings and the typewriter (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3, §6.4)
			switch(prpty){
				case "rubytext": return Ruby.toNotation(rf.getText(), rf.rubiesNow());
				case "shownchars": return Integer.toString(Reveals.shown(rf));
				case "revealing": return Boolean.toString(Reveals.revealing(rf));
				case "revealspeed": return OSprite.num(rf.revealSpeed);
				case "revealpause": return rf.revealPause==null ? "" : rf.revealPause;
				case "revealsound": return rf.revealSound==null ? "" : rf.revealSound;
				//the outline round its letters: card pixels past their edge (0 none), its colour
				case "textoutlinewidth": return OSprite.num(rf.textOutlineWidth);
				case "textoutlinecolor": return colorText(rf.textOutlineColor);
				default: break;
			}
		}
		if(prpty.equals("blendlevel") && !(obj instanceof OShape)) prpty="blendinglevel"; //OpenXTalk's name
		if(EffectProperties.supports(obj) && EffectProperties.isProperty(prpty)) return EffectProperties.get(obj,prpty);
		if(AnimationProperties.supports(obj) && AnimationProperties.isProperty(prpty)) return AnimationProperties.get(obj,prpty);
		if(prpty.equals("beat") && (obj instanceof OStack || obj instanceof OCard)) return TimelineWords.beat(obj); //(MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2)
		String presented=AnimationProperties.presented(obj,prpty);if(presented!=null)return presented;

		//the short/long number of an object is its number (HyperCard J-2.3; 地雷ゲーム: short number of the target + …)
		if(prpty.endsWith(" number") && prpty.matches("(short|long|abbr|abbrev|abbreviated) number")) prpty = "number";
		BuiltinCommandMessage.noteProperty(prpty);
		if(obj instanceof OWindow && UiHost.get().isVariableWatcher(((OWindow)obj).dlog) && (prpty.equals("hbarloc") || prpty.equals("vbarloc"))){ return UiHost.get().watcherBarLoc(inProperty, obj, target, memData, prpty); }
		//the debugger's windows where they are, in the coordinates `set` places them in (the card window's)
		if(obj instanceof OWindow && ((OWindow)obj).dlog!=null && obj!=OWindow.msgwindow){
			java.awt.Rectangle b = UiHost.get().dialogBounds(((OWindow)obj).dlog);Point o = windowOrigin();
			int l = Host.get().toLogical(b.x-o.x), t = Host.get().toLogical(b.y-o.y), w = Host.get().toLogical(b.width), h = Host.get().toLogical(b.height);
			switch(prpty){
			case "rect": case "rectangle": return l+","+t+","+(l+w)+","+(t+h);
			case "loc": case "location": case "topleft": return l+","+t;
			case "width": return Integer.toString(w);
			case "height": return Integer.toString(h);
			default: break;
			}
		}
		if(prpty.equals("panel") && (obj instanceof OButton || obj instanceof OField || obj instanceof OShape)) return panelOfPart(obj);
		//the shared behavior's name (empty: none); a background part seen on another card has its background part's.
		//An OpenXTalk stack keeps what its scripts stored that names no behavior here (an object reference), as before
		if(prpty.equals("behavior") && obj!=null){
			String kept = fromOpenXTalk(obj) ? obj.userProp("behavior") : null;
			if(OBehavior.canHave(obj)){
				String name = OBehavior.nameOf(behaviorOwner(obj));
				return name.isEmpty() && kept!=null ? kept : name;
			}
			if(fromOpenXTalk(obj)) return kept==null ? "" : kept;
		}
		if((obj instanceof OField || obj instanceof OButton) && prpty.equals("text")) return obj.getText(); //OpenXTalk: the text of a field or button
		if((obj instanceof OField || obj instanceof OButton) && oxtColorProperty(prpty)!=null){
			//OpenXTalk: the foregroundColor / backgroundColor of a button or field: "red,green,blue" of 0-255; empty for one an
			//OpenXTalk stack never set (left to the system's: black words on white)
			boolean fore = "color".equals(oxtColorProperty(prpty));
			Color c = obj instanceof OField f ? (fore ? f.color : f.bgColor) : (fore ? ((OButton)obj).color : ((OButton)obj).bgColor);
			if(c==null || (fromOpenXTalk(obj) && c.equals(fore ? Color.BLACK : Color.WHITE))) return "";
			return c.getRed()+","+c.getGreen()+","+c.getBlue();
		}
		if(obj instanceof OField && (prpty.equals("formattedheight") || prpty.equals("formattedwidth"))) return formattedSize((OField)obj, prpty.equals("formattedheight"));
		//HyperCard 2.2+: the language of an object's script; a compiled AppleScript (OSA) one is kept but never run (OsaScript)
		if(prpty.equals("scriptinglanguage") && hasScriptingLanguage(obj)) return obj.osaScript==null ? "HyperTalk" : UiHost.get().osaLanguage(obj.osaScript);
		if(obj instanceof OShape){
			OShape shape=(OShape)obj;
			prpty=oxtShapeProperty(prpty);
			if(prpty.equals("blendlevel"))return Integer.toString(100-Math.round(shape.opacity*100));
			if(prpty.equals("number"))return Integer.toString(shape.getNumber());
			if(prpty.equals("text")){
				//OpenXTalk: the text of an image is its picture's data (HyperZebra: the PNG as Base64, the form its texture property takes)
				if(!shape.kind.equals("text") && shape.texturePng!=null) return java.util.Base64.getEncoder().encodeToString(shape.texturePng);
				return shape.text;
			}
			if(prpty.equals("path"))return shape.pathData;
			if(prpty.equals("fill"))return shape.fillColor==null?"none":String.format("#%08X",shape.fillColor.getRGB());
			if(prpty.equals("stroke"))return shape.strokeColor==null?"none":String.format("#%08X",shape.strokeColor.getRGB());
			if(prpty.equals("strokewidth"))return Float.toString(shape.strokeWidth);
			if(prpty.equals("opacity"))return Integer.toString(Math.round(shape.opacity*100));
			if(prpty.equals("blendingmode"))return BlendModes.name(shape.blendMode);
			if(prpty.equals("rotation"))return OShape.num(shape.rotation);
			//OpenXTalk: the style of a graphic, the name set the style takes (Easing Demo's dots are ovals, its tracks lines)
			if(prpty.equals("style") && fromOpenXTalk(obj)){
				switch(shape.kind){
					case "rectangle": return shape.roundRadius>0 ? "roundrect" : "rectangle";
					case "ellipse": return "oval";
					case "regularPolygon": return "regular";
					case "bezier": case "freehand": return "curve";
					default: return shape.kind;
				}
			}
			//OpenXTalk: whether a graphic is filled, and its lineSize (what set filled / set the lineSize give it)
			if(prpty.equals("filled")) return shape.fillColor!=null ? "true" : "false";
			if(prpty.equals("linesize")) return Integer.toString(Math.round(shape.strokeWidth));
			String value=shape.scriptProperty(prpty);if(value!=null)return value;
		}
		if(obj instanceof OButton && ((OButton)obj).style==11){ //OpenXTalk scrollbar
			OButton bar=(OButton)obj;
			switch(prpty){
				case "startvalue": return Integer.toString(bar.sbStart);
				case "endvalue": return Integer.toString(bar.sbEnd);
				case "thumbsize": return Integer.toString(bar.sbThumb);
				case "lineinc": return Integer.toString(bar.sbLine);
				case "pageinc": return Integer.toString(bar.sbPage);
				case "thumbposition": return Integer.toString(bar.sbValue);
				default: break;
			}
		}
		if(obj instanceof OPanel){
			OPanel panel=(OPanel)obj;
			int x=panel.getLeft(), y=panel.getTop(), w=panel.getWidth(), h=panel.getHeight();
			if(prpty.equals("visible")) return Boolean.toString(panel.getVisible());
			if(prpty.equals("left")) return Integer.toString(x);
			if(prpty.equals("top")) return Integer.toString(y);
			if(prpty.equals("right")) return Integer.toString(x+w);
			if(prpty.equals("bottom")) return Integer.toString(y+h);
			if(prpty.equals("width")) return Integer.toString(w);
			if(prpty.equals("height")) return Integer.toString(h);
			if(prpty.equals("loc") || prpty.equals("location")) return (x+w/2)+","+(y+h/2);
			if(prpty.equals("topleft")) return x+","+y;
			if(prpty.equals("rect") || prpty.equals("rectangle")) return x+","+y+","+(x+w)+","+(y+h);
			if(prpty.equals("number")) return Integer.toString(panel.getNumber());
			if(prpty.equals("hilitedbuttonname") || prpty.equals("hilitedbutton") || prpty.equals("hilitedbuttonid")){
				//OpenXTalk group: the member (radio) button that is highlighted; its name, its number among the members, or its id
				int at = 0;
				for(OObject part : panel.members()){
					if(!(part instanceof OButton)) continue;
					at++;
					if(((OButton)part).getHilite()){
						return prpty.equals("hilitedbuttonname") ? part.name : prpty.equals("hilitedbutton") ? Integer.toString(at) : Integer.toString(part.id);
					}
				}
				return prpty.equals("hilitedbuttonname") ? "" : "0";
			}
			if(prpty.equals("hscroll") || prpty.equals("vscroll")){ String kept=panel.userProp(prpty); return kept==null ? "0" : kept; }
			//Panel Data: the text (like a button's contents), the named values as a dictionary, their keys
			if(prpty.equals("text")) return panel.getText();
			if(prpty.equals("data")) return panel.allData();
			if(prpty.equals("datakeys")) return panel.dataKeys();
			if(prpty.equals("script")) return panel.getScriptText();
		}
		if(obj==OToolWindow.toolwindow && UiHost.get().toolPaletteBounds()!=null){
			//the Tools palette where it is, in the card window's coordinates set loc/topLeft place it in (ぺいんと+ saves it)
			java.awt.Rectangle b = UiHost.get().toolPaletteBounds();Point o = windowOrigin();
			int l = Host.get().toLogical(b.x-o.x), t = Host.get().toLogical(b.y-o.y);
			String v = rectProperty(new java.awt.Rectangle(l, t, Host.get().toLogical(b.width), Host.get().toLogical(b.height)), prpty);
			if(v!=null) return v;
		}
		if(obj instanceof OHcWindow){ //HyperCard's Scroll/FatBits windoids: the rect a script gave them (loc = top left, as for windows)
			OHcWindow w = (OHcWindow)obj;
			java.awt.Point at = new java.awt.Point(w.left, w.top);
			if(w.isDialog() && Host.get().hasCardWindow() && HZ.stack()!=null) at = w.dialogTopLeft(HZ.stack().width, HZ.stack().height);
			String v = rectProperty(new java.awt.Rectangle(at.x, at.y, w.width, w.height), prpty);
			if(v==null) v = w.setting(prpty);
			if(v!=null) return v;
		}
		//HyperCard itself (HC J-2.3, measured: name/short/abbr name "HyperCard", the long name the application's full path, every id
		//form "WILD"). The long name is the program that stands for HyperCard to externals here (PBDTGetAPPL 'WILD' finds the same):
		//Core Collection's GetInfoBox(long name of hypercard) got "hypercard id 0" and failed with -35 (no such volume)
		if(obj==OHyperCard.hc && isNameForm(prpty)){
			String path = prpty.equals("long name") ? TTalk.programMacPath(UiHost.get().fileSystem68kMacPathOf(UiHost.get().fileSystem68kHyperZebraProgram())) : null;
			return path!=null ? path : "HyperCard";
		}
		if(obj==OHyperCard.hc && isIdForm(prpty)) return "WILD";
		//HyperCard's own properties read "of HyperCard" are the global ones (HC J-2.3 probe Oth25 HC Prop *: the userLevel, lockScreen,
		//numberFormat, itemDelimiter, textFont… of HyperCard = the userLevel…; The Bee: if the suspended of HyperCard is true then exit fly)
		if(obj==OHyperCard.hc && !prpty.endsWith("version") && TTalk.isBareGlobalProperty(prpty)){
			Result global = CallSystemFunction(prpty, new String[0], target, memData, true);
			if(global!=null && global.theResult!=null) return global.theResult;
		}
		//the message window is the message box: its rect/loc/width… (HC J-2.3 measured: the rect of message window = the rect of msg,
		//also while hidden; it was 0,0,0,0)
		if(obj==OWindow.msgwindow && UiHost.get().msgExists()){
			String v = rectProperty(messageBoxRect(), prpty);
			if(v!=null) return v;
		}
		//every name form of a window is its title (HyperCard J-2.3, measured: the name, short, long and abbrev name of window "Message"
		//are "Message", of the card window the stack's name). Dartmouth's Index compares the name of window id N with "Index"
		if((obj instanceof OWindow || obj==OMsg.msg || obj instanceof OHcWindow || obj instanceof OXWindow) && isNameForm(prpty)){
			if(obj instanceof OXWindow || obj instanceof OHcWindow) return obj.name;
			for(Object[] w : windowEntries()) if(w[1]==obj) return (String)w[0];
			return obj==OMsg.msg ? "Message" : obj.name;
		}
		if(obj instanceof OXWindow) return ((OXWindow)obj).getProperty(inProperty); //68K外部ウィンドウ: 外部コマンドに xGetPropEvt
		if(obj instanceof OWindow && prpty.equals("zoomed")) return "false";
		if(obj instanceof OWindow && UiHost.get().isCardWindow((OWindow)obj)){
			String geometry = cardWindowProperty(prpty);
			if(geometry!=null) return geometry;
		}
		OButton btn=null;
		OField fld=null;
		//OCard cd=null;
		//OBackground bg=null;
		//OStack stk=null;
		
		/*if(obj==null) {
			return CallSystemFunction(prpty, null, target, memData, true).theResult;
		}*/

		if(obj instanceof OMenuItem){
			String v = getMenuItemProperty((OMenuItem)obj, prpty);
			if(v!=null) return v;
		}
		if(obj instanceof OMenu){
			OMenu om = (OMenu)obj;
			if(prpty.equals("english name")) return HZ.intl().getEngText(om.menu.getText());
			if(prpty.equals("enabled")) return Boolean.toString(om.menu.isEnabled());
		}
		if(obj instanceof OStack && prpty.equals("usermodify")) return compatibilityProperty("userModify");
		if(obj instanceof OPattern){
			String v = getPatternProperty((OPattern)obj, prpty);
			if(v!=null) return v;
		}
		if(0==obj.objectType.compareTo("button"))
			btn=(OButton)obj;
		if(0==obj.objectType.compareTo("field"))
			fld=(OField)obj;
		if(obj instanceof OWindow && ((OWindow)obj).movieHandle!=null){
			//the currTime / duration / loop / soundVolume / movie … of movie N (HyperCard 2.4 Movie XCMD)
			String v = UiHost.get().tQTMovieProperty(((OWindow)obj).movieHandle, prpty);
			if(v!=null) return v;
			if(prpty.equals("windowstyle")) return ((OWindow)obj).gpw==null ? "windoid" : UiHost.get().pictureUndecorated(((OWindow)obj).gpw) ? "rect" : "windoid";
		}
		if(obj instanceof OWindow && ((OWindow)obj).gpw!=null){
			String v = getPictureWindowProperty(((OWindow)obj).gpw, prpty);
			if(v!=null) return v;
		}
		if(obj instanceof OWindow && ((OWindow)obj).pict!=null){ //the browser player's Picture/Palette window
			String v = ((OWindow)obj).pict.property(prpty);
			if(v!=null) return v;
		}
		if(obj instanceof OMsg && UiHost.get().msgExists()){
			String v = rectProperty(messageBoxRect(), prpty);
			if(v!=null) return v;
		}
		/*if(0==obj.objectType.compareTo("card"))
			cd=(OCard)obj;
		if(0==obj.objectType.compareTo("background"))
			bg=(OBackground)obj;
		if(0==obj.objectType.compareTo("stack"))
			stk=(OStack)obj;*/
		
		if(0==prpty.compareTo("autohilite")){
			return btn==null ? "" : Boolean.toString(btn.getAutoHilite());
		}
		else if(0==prpty.compareTo("autoselect")){
			return fld==null ? "" : Boolean.toString(fld.autoSelect);
		}
		else if(0==prpty.compareTo("autotab")){
			return fld==null ? "" : Boolean.toString(fld.autoTab);
		}
		else if(0==prpty.compareTo("dontwrap")){
			return fld==null ? "" : Boolean.toString(fld.dontWrap);
		}
		else if(0==prpty.compareTo("fixedlineheight")){
			return fld==null ? "" : Boolean.toString(fld.fixedLineHeight);
		}
		else if(0==prpty.compareTo("multiple") || 0==prpty.compareTo("multiplelines")){
			return fld==null ? "" : Boolean.toString(fld.multipleLines);
		}
		else if(0==prpty.compareTo("sharedtext")){
			//only a background field has it: empty for a card field (HC J-2.3)
			return fld==null || !fld.parent.objectType.equals("background") ? "" : Boolean.toString(fld.sharedText);
		}
		else if(0==prpty.compareTo("showlines")){
			return fld==null ? "" : Boolean.toString(fld.showLines);
		}
		//表(tableStyle)のフィールド
		else if(0==prpty.compareTo("tablestyle")){
			return fld==null ? "" : Boolean.toString(fld.tableStyle);
		}
		else if(0==prpty.compareTo("sortable")){
			return fld==null ? "" : Boolean.toString(fld.sortable);
		}
		else if(0==prpty.compareTo("gridlines")){
			return fld==null ? "" : Boolean.toString(fld.gridLines);
		}
		else if(0==prpty.compareTo("columnwidths")){
			return fld==null ? "" : fld.columnWidths;
		}
		else if(0==prpty.compareTo("columnnames")){
			return fld==null ? "" : fld.columnNames;
		}
		else if(0==prpty.compareTo("selectedcolumn")){
			return fld==null || fld.selectedColumn<1 ? "" : Integer.toString(fld.selectedColumn);
		}
		//アウトライン(outlineStyle)のフィールド
		else if(0==prpty.compareTo("outlinestyle")){
			return fld==null ? "" : Boolean.toString(fld.outlineStyle);
		}
		else if(0==prpty.compareTo("outlinelevel")){
			return fld==null ? "" : Integer.toString(fld.outlineLevel);
		}
		else if(0==prpty.compareTo("selectedpath")){
			return fld==null || !fld.outlineStyle ? "" : fld.selectedPath;
		}
		else if(0==prpty.compareTo("selectedlines")){
			//a table/outline field's rows; otherwise the selectedLine (HC J-2.3: the selectedLines of a pop-up = "line 2 of card button 7")
			if(fld!=null && (fld.tableStyle || fld.outlineStyle)) return tableRowList(fld);
			return getProperty("selectedline", obj, target, memData);
		}
		else if(0==prpty.compareTo("widemargins")){
			return fld==null ? "" : Boolean.toString(fld.wideMargins);
		}
		else if(0==prpty.compareTo("sharedhilite")){
			return btn==null ? "" : Boolean.toString(btn.sharedHilite);
		}
		else if(0==prpty.compareTo("showname")){
			return btn==null ? "" : Boolean.toString(btn.showName);
		}
		else if(0==prpty.compareTo("label") && btn!=null){
			return btn.label==null || btn.label.isEmpty() ? btn.name : btn.label;
		}
		else if(0==prpty.compareTo("family")){
			return btn==null ? "" : Integer.toString(btn.group);
		}
		else if(0==prpty.compareTo("titlewidth")){
			return btn==null ? "" : Integer.toString(btn.titleWidth);
		}
		else if(0==prpty.compareTo("textalign")){
			if(btn!=null) return textAlignName(btn.textAlign);
			if(fld!=null) return textAlignName(fld.textAlign);
			return "";
		}
		else if(0==prpty.compareTo("textfont")){
			if(btn!=null) return btn.textFont;
			if(fld!=null) return fld.textFont;
			return "";
		}
		else if(0==prpty.compareTo("textheight")){
			if(btn!=null) return Integer.toString(btn.textHeight);
			if(fld!=null) return Integer.toString(fld.textHeight);
			return "";
		}
		else if(0==prpty.compareTo("textsize")){
			if(btn!=null) return Integer.toString(btn.textSize);
			if(fld!=null) return Integer.toString(fld.textSize);
			return "";
		}
		else if(0==prpty.compareTo("partnumber")){
			if((btn!=null || fld!=null) && obj.parent instanceof OCardBase){
				return Integer.toString(((OCardBase)obj.parent).GetNumberofParts(obj));
			}
			return "";
		}
		else if(0==prpty.compareTo("owner") || 0==prpty.compareTo("long owner") || 0==prpty.compareTo("short owner") || 0==prpty.compareTo("abbrev owner")){
			//ownerはカード(所属バックグラウンド)とウィンドウにだけある(HyperCard)
			//Scroll/FatBits too (HC J-2.3 probe Aol Owner Window List; AOL TIFF Stack asks every one of the windows)
			if(obj==OMsg.msg || obj==OToolWindow.toolwindow || obj==OPatternWindow.patternwindow || obj instanceof OHcWindow) return "HyperCard";
			if(obj instanceof OShape && obj.parent!=null){ //OpenXTalk: the card (or background) a control is on
				OObject up = obj.parent;
				return prpty.startsWith("long") ? up.getLongName() : up.getShortName();
			}
			if(fromOpenXTalk(obj) && !(obj instanceof OWindow)){ //OpenXTalk: the owner of a card is its stack, of a control its card or group
				OObject up = obj instanceof OCardBase cb ? cb.stack : obj instanceof OStack ? null : obj.parent;
				if(up==null) return "";
				if(up instanceof OStack ust && !prpty.startsWith("long")) return stackPlainName(ust);
				return prpty.startsWith("long") ? up.getLongName() : (up.name==null || up.name.isEmpty() ? up.getShortName() : up.name);
			}
			if(!(obj instanceof OCard) && !(obj instanceof OWindow)) throw new xTalkException("owner is available only for cards and windows");
			if(obj instanceof OWindow) return windowOwner((OWindow)obj);
			OObject owner = obj.ownerObject();
			if(owner==null) return "";
			if(prpty.startsWith("long")) return owner.getLongName();
			if(prpty.startsWith("short")) return owner.name==null || owner.name.isEmpty() ? owner.getShortName() : owner.name;
			return owner.getShortName();
		}
		else if(0==prpty.compareTo("dontsearch")){
			if(fld!=null) return Boolean.toString(fld.dontSearch);
			if(obj instanceof OCard) return Boolean.toString(((OCard)obj).dontSearch);
			if(obj instanceof OBackground) return Boolean.toString(((OBackground)obj).dontSearch);
			return "";
		}
		else if(0==prpty.compareTo("marked")){
			return obj instanceof OCard ? Boolean.toString(((OCard)obj).marked) : "";
		}
		else if(0==prpty.compareTo("icon")){
			if(btn!=null) {
				if(btn.iconURI!=null && !btn.iconURI.toString().isEmpty()) return btn.iconURI.toString();
				else return Integer.toString(btn.icon);
			}
			else return "";
		}
		else if(0==prpty.compareTo("hilite") || 0==prpty.compareTo("highlight") || 0==prpty.compareTo("highlite") || 0==prpty.compareTo("hilight")){
			if(btn!=null) {
				return btn.getHilite()?"true":"false";
			}
			//a (list) field: whether a line is hilited (HyperCard 2.4 answers false after "set the hilite of fld to false")
			else if(fld!=null) return fld.getSelectedLine()>0 ? "true" : "false";
			else return "";
		}
		else if(0==prpty.compareTo("enabled")){
			//enabled はボタンとメニュー/メニュー項目だけ(フィールドは lockText)
			if(btn!=null) {
				return (btn.enabled)?"true":"false";
			}
			else if(fld!=null) throw new xTalkException("Fields have no enabled property (use lockText)");
			else return "";
		}
		else if(0==prpty.compareTo("selectedtext")){
			if(fld!=null) return fld.getSelectedText();
			if(btn!=null) return btn.getSelectedText();
			else return "";
		}
		else if(0==prpty.compareTo("selectedline")){
			//the selectedLine of <listField|popupButton>: "line N [to M] of card field N"(番号形式)。選択が無ければ空
			if(fld!=null) return fieldSelectedLineRef(fld);
			if(btn!=null){
				int line = btn.getSelectedLine();
				if(line<1) return "";
				OCardBase owner = (OCardBase)btn.parent;
				int n = owner.btnList.indexOf(btn)+1;
				return "line "+line+" of "+(owner.objectType.equals("background") ? "background button " : "card button ")+n;
			}
			return "";
		}
		else if(0==prpty.compareTo("selectedfield")){
			//入力フォーカスのあるフィールドを検索
			//cd
			for(int i=0; i<HZ.stack().curCard.fldList.size(); i++){
				OField field = HZ.stack().curCard.fldList.get(i);
				JComponent compo = field.getComponent();
				if(UiHost.get().focusOwner(compo)){
					return field.getShortName();
				}
			}
			//bg
			for(int i=0; i<HZ.stack().curCard.bg.fldList.size(); i++){
				OField field = HZ.stack().curCard.bg.fldList.get(i);
				JComponent compo = field.getComponent();
				if(UiHost.get().focusOwner(compo)){
					return field.getShortName();
				}
			}
			return "";
		}
		/*else if(0==prpty.compareTo("selectedbutton")){
			//ファミリーの中で選択されたボタン
			return "";
		}*/
		else if(obj instanceof OCardBase && (prpty.equals("left") || prpty.equals("top") || prpty.equals("right") || prpty.equals("bottom")
				|| prpty.equals("botright") || prpty.equals("bottomright") || prpty.equals("topleft") || prpty.equals("loc") || prpty.equals("location"))){
			//カードの矩形は 0,0,幅,高さ(Readymade Buttons: put bottom of this cd - 30 into floor; UxGrowCard puts its grow button
			//at the bottomRight of this card - it was 0,0, which took the button off the card)
			OStack st = ((OCardBase)obj).stack;
			if(prpty.equals("right")) return Integer.toString(st.width);
			if(prpty.equals("bottom")) return Integer.toString(st.height);
			if(prpty.equals("botright") || prpty.equals("bottomright")) return st.width+","+st.height;
			if(prpty.equals("topleft")) return "0,0";
			if(prpty.equals("loc") || prpty.equals("location")) return (st.width/2)+","+(st.height/2);
			return "0";
		}
		else if(0==prpty.compareTo("left")){
			return Integer.toString(obj.left);
		}
		else if(0==prpty.compareTo("top")){
			return Integer.toString(obj.top);
		}
		else if(0==prpty.compareTo("right")){
			return Integer.toString(obj.left+obj.width);
		}
		else if(0==prpty.compareTo("bottom")){
			return Integer.toString(obj.top+obj.height);
		}
		else if(0==prpty.compareTo("botright") || 0==prpty.compareTo("bottomright")){
			return Integer.toString(obj.left+obj.width)+","+Integer.toString(obj.top+obj.height);
		}
		else if(0==prpty.compareTo("topleft")){
			return Integer.toString(obj.left)+","+Integer.toString(obj.top);
		}
		else if(0==prpty.compareTo("loc") || 0==prpty.compareTo("location")){
			return Integer.toString(obj.left+obj.width/2)+","+Integer.toString(obj.top+obj.height/2);
		}
		else if(0==prpty.compareTo("rect") || 0==prpty.compareTo("rectangle")){
			if(obj instanceof OCardBase) return "0,0,"+((OCardBase)obj).stack.width+","+((OCardBase)obj).stack.height;
			return Integer.toString(obj.left)+","+Integer.toString(obj.top)+","+Integer.toString(obj.left+obj.width)+","+Integer.toString(obj.top+obj.height);
		}
		else if(0==prpty.compareTo("width")){
			if(obj instanceof OCardBase) return Integer.toString(((OCardBase)obj).stack.width);
			return Integer.toString(obj.width);
		}
		else if(0==prpty.compareTo("height")){
			if(obj instanceof OCardBase) return Integer.toString(((OCardBase)obj).stack.height);
			return Integer.toString(obj.height);
		}
		else if(0==prpty.compareTo("visible")){
			return (obj.getVisible()==true)?"true":"false";
		}
		else if(0==prpty.compareTo("locktext")){
			if(obj.objectType.equals("field")){
				return (obj.enabled)?"true":"false";
			}
			else throw new xTalkException("lockText can only be read from fields");
		}
		else if(0==prpty.compareTo("showpict")){
			if(obj.objectType.equals("card")||obj.objectType.equals("background")){
				return (((OCardBase)obj).showPict==true)?"true":"false";
			}
			else throw new xTalkException("showPict can only be read from cards and backgrounds");
		}
		else if(0==prpty.compareTo("short name")){
			//名前のないオブジェクトのshort nameは、HyperCardと同様に"card button id 3"の形
			return obj.name.isEmpty() ? obj.getShortName() : obj.name;
		}
		else if(0==prpty.compareTo("name") && (obj instanceof OWindow || obj==OMsg.msg)){
			//the name of window K: ウィンドウの名前そのもの(Power Tools: if the name of window K is "Pelican")
			for(Object[] w : windowEntries()) if(w[1]==obj) return (String)w[0];
			return obj==OMsg.msg ? "Message" : obj.name;
		}
		else if(0==prpty.compareTo("name")){
			return obj.getShortName();
		}
		else if(0==prpty.compareTo("long name")){
			return obj.getLongName();
		}
		else if(0==prpty.compareTo("id")){
			//HyperCard J-2.3: the id of this card = "card id 3001"(HyperPiece 2 は word 3 of id of this cd で番号を取る)。
			//バックグラウンド・ボタン・フィールドは番号だけ。番号だけが欲しいときは the short id
			if(obj instanceof OCard && !fromOpenXTalk(obj)) return "card id "+obj.id;
			//the card window / the message box: the WindowPtr externals see (HyperCard answers its window's address)
			String window = hcWindowPointer(obj);
			if(window!=null) return window;
			return Integer.toString(obj.id);
		}
		else if(0==prpty.compareTo("long id")){
			//HyperCard J-2.3: ボタン/フィールドの long id / abbr id は番号だけ (OpenXTalk's is the whole path: button id 5 of card id 7 of stack …)
			if((btn!=null || fld!=null) && !fromOpenXTalk(obj)) return Integer.toString(obj.id);
			String window = hcWindowPointer(obj);
			if(window!=null) return window;
			return obj.getLongId();
		}
		else if(0==prpty.compareTo("abbrev name") || 0==prpty.compareTo("abbreviated name") || 0==prpty.compareTo("abbr name")){
			return obj.getShortName();
		}
		else if(0==prpty.compareTo("short id")){
			//QuickDraw Utilities' CardWindow() = the short id of card window, the port every demo draws into (it was 0: nothing drawn)
			String window = hcWindowPointer(obj);
			return window!=null ? window : Integer.toString(obj.id);
		}
		else if(0==prpty.compareTo("abbrev id") || 0==prpty.compareTo("abbreviated id") || 0==prpty.compareTo("abbr id")){
			if(btn!=null || fld!=null) return Integer.toString(obj.id);
			String window = hcWindowPointer(obj);
			if(window!=null) return window;
			return obj.getIdName();
		}
		else if(0==prpty.compareTo("number")){
			if(fld!=null) return Integer.toString(((OCardBase) fld.parent).GetNumberof(fld));
			if(btn!=null) return Integer.toString(((OCardBase) btn.parent).GetNumberof(btn));
			if(obj.objectType.equals("card")){
				//スタック内でのカードの順番(1始まり)
				OStack st = ((OCard)obj).stack!=null ? ((OCard)obj).stack : HZ.stack();
				int index = st.cardIdList==null ? -1 : st.cardIdList.indexOf(obj.id);
				return index<0 ? "" : Integer.toString(index+1);
			}
			if(obj.objectType.equals("background")){
				//HyperCard のバックグラウンド一覧での番号(1始まり、OStack.backgroundsInOrder)。カードの並びには依存しない
				OStack st = ((OBackground)obj).stack!=null ? ((OBackground)obj).stack : HZ.stack();
				int n = st.GetNumberof((OBackground)obj);
				return n<=0 ? "" : Integer.toString(n);
			}
			if(obj instanceof OWindow){
				int i = OWindow.list.indexOf(obj);
				return i<0 ? "1" : Integer.toString(i+1);
			}
			else {
				System.out.println("未定義のオブジェクトプロパティ:"+prpty);
				return "";
			}
		}
		else if(0==prpty.compareTo("script")){
			//HyperCard は字下げを保存せず、読み出すときに整える(TTalk.formatScript)
			return TTalk.formatScript(obj.scriptList);
		}
		else if(0==prpty.compareTo("version") || 0==prpty.compareTo("long version") || 0==prpty.compareTo("short version")){
			//the version of HyperCard は the long version と同じ8桁("02418000")、
			//the version of stack は「作成/圧縮/最終変更時のHyperCardのバージョン,最終変更日時(秒)」の5項目。
			//HyperCard 2.4: the [long|short] version of HyperCard / stack (the short one is "2.4.1"-style)
			if(obj.objectType.equals("hypercard")) return prpty.equals("short version") ? HZ.version : HZ.hcVersionCode(HZ.longVersion);
			if(obj.objectType.equals("stack")){
				//HyperCard J-2.3: "02218000,02218000,02218000,02308000,3874211277" = 作成した版, 最後に整理した版,
				//整理以降に変更した最も古い版, 最後に変更した版, 最終変更日時(秒)
				OStack st = (OStack)obj;
				String cur = HZ.hcVersionCode(HZ.longVersion);
				String created = st.createdByVersion==null ? cur : HZ.hcVersionCode(st.createdByVersion);
				String compacted = st.lastCompactedVersion==null ? created : HZ.hcVersionCode(st.lastCompactedVersion);
				String first = st.firstEditedVersion==null ? compacted : HZ.hcVersionCode(st.firstEditedVersion);
				String last = st.changed || st.lastEditedVersion==null ? cur : HZ.hcVersionCode(st.lastEditedVersion);
				Calendar modified = Calendar.getInstance();
				if(!st.changed && st.file!=null && st.file.exists()) modified.setTimeInMillis(st.file.lastModified());
				return created+","+compacted+","+first+","+last+","+HCDateTime.toMacSeconds(modified);
			}
			System.out.println("未定義のオブジェクトプロパティ:"+prpty);
			return "";
		}
		else if(0==prpty.compareTo("freesize")){
			if(obj.objectType.equals("stack")){
				return "0";
			}
			else System.out.println("未定義のオブジェクトプロパティ:"+prpty);
		}
		else if(0==prpty.compareTo("style")){
			if(fld!=null) {
				//表・アウトラインはスタイルの一つとして選ぶ(枠はstyleのまま)
				if(fld.tableStyle) return "table";
				if(fld.outlineStyle) return "outline";
				switch(fld.style){
				case 0: return "transparent"; //旧データのstyle 0はtransparentとして報告する
				case 1: return "transparent";
				case 2: return "opaque";
				case 3: return "rectangle";
				case 4: return "shadow";
				case 5: return "scrolling";
				default: return "???";
				}
			}
			else if(btn!=null) {
				switch(btn.style){
				case 0: return "standard";
				case 1: return "transparent";
				case 2: return "opaque";
				case 3: return "rectangle";
				case 4: return "shadow";
				case 5: return "roundRect";
				case 6: return "default";
				case 7: return "oval";
				case 8: return "popup";
				case 9: return "checkBox";
				case 10: return "radioButton";
				default: return "???";
				}
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("textstyle")){
			if(fld!=null) return textStyleName(fld.textStyle);
			else if(btn!=null) return textStyleName(btn.textStyle);
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("cantmodify")){
			if(obj instanceof OStack) return Boolean.toString(((OStack)obj).cantModify);
			if(obj instanceof OCard) return Boolean.toString(((OCard)obj).cantModify);
			if(obj instanceof OBackground) return Boolean.toString(((OBackground)obj).cantModify);
			return "";
		}
		else if(0==prpty.compareTo("cantabort")){
			if(obj.objectType.equals("stack")){
				return (((OStack)obj).cantAbort==true)?"true":"false";
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("cantdelete")){
			if(obj instanceof OStack) return Boolean.toString(((OStack)obj).cantDelete);
			if(obj instanceof OCard) return Boolean.toString(((OCard)obj).cantDelete);
			if(obj instanceof OBackground) return Boolean.toString(((OBackground)obj).cantDelete);
			return "";
		}
		else if(0==prpty.compareTo("cantpeek")){
			return obj instanceof OStack ? Boolean.toString(((OStack)obj).cantPeek) : "";
		}
		else if(0==prpty.compareTo("assetcredits") && obj instanceof OStack){
			//the credit lines the stack's assets taken in from packages want (ENGINE-ASSETS-SPEC-ja.md §7.4), one a line
			AssetLedger ledger = AssetLedger.of((OStack)obj, false);
			return ledger==null ? "" : ledger.credits();
		}
		else if(0==prpty.compareTo("scroll")){
			//only a scrolling field has a scroll: HyperCard J-2.3 stops the handler for any other one (probe Arc28 Scroll Get;
			//Real-Time Messages' message log)
			if(fld!=null && fld.style!=5) throw new xTalkException("Not a scrolling field.");
			if(fld!=null) return Integer.toString(fld.scroll);
			if(obj==OWindow.cdwindow || obj instanceof OCard){
				//the scroll of card window: the card point at the window's top left (0,0 unless the window is smaller than the card)
				Point s = UiHost.get().cardScroll();
				return s.x+","+s.y;
			}
			if(obj instanceof OWindow && ((OWindow)obj).gpw!=null){
				Object gpw = ((OWindow)obj).gpw;
				return UiHost.get().pictureScroll(gpw);
			}
			if(obj instanceof OWindow && ((OWindow)obj).pict!=null) return ((OWindow)obj).pict.property("scroll");
			return "";
		}
		else if(0==prpty.compareTo("zoomed")){
			if(obj instanceof OWindow) return Boolean.toString(((OWindow)obj).isZoomed());
			return "false";
		}
		else if(0==prpty.compareTo("rate")){
			if(obj instanceof OWindow){
				OWindow window=(OWindow)obj;
				if(window.movieHandle!=null) return Integer.toString(UiHost.get().tQTMovieRate(window.movieHandle));
			}
			return "";
		}
		else if(0==prpty.compareTo("blendingmode")){
			if(obj.objectType.equals("button")){
				int mode=((OButton)obj).blendMode;
				return mode>=0 && mode<BlendModes.NAMES.length ? BlendModes.NAMES[mode] : "";
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("blendinglevel")){
			if(obj.objectType.equals("button")){
				return Integer.toString(((OButton)obj).blendLevel);
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("color")){
			if(obj.objectType.equals("button")){
				Color col = ((OButton)obj).color;
				return colorText(col);
			}
			if(obj.objectType.equals("field")){
				Color col = ((OField)obj).color;
				return colorText(col);
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("hilitecolor")){
			if(obj.objectType.equals("button")){
				Color col = ((OButton)obj).hiliteColor;
				if(col==null) return ""; //空 = HyperCardと同じ反転
				return colorText(col);
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(0==prpty.compareTo("backcolor")){
			if(obj.objectType.equals("button")){
				Color col = ((OButton)obj).bgColor;
				return colorText(col);
			}
			if(obj.objectType.equals("field")){
				Color col = ((OField)obj).bgColor;
				return colorText(col);
			}
			else System.out.println("このオブジェクトにプロパティ"+prpty+"はありません");
		}
		else if(obj instanceof OStack && (prpty.equals("filename") || prpty.equals("effective filename"))){
			//OpenXTalk: the file of the stack (a .hzb ZIP is where it is, not its working folder)
			File f = UiHost.get().stackBundleHost(((OStack)obj).file);
			return f==null ? "" : f.getPath();
		}
		else if(0==prpty.compareTo("size")){
			OStack sizeOf = obj instanceof OStack && ((OStack)obj).file!=null ? (OStack)obj : HZ.stack();
			File packed = UiHost.get().stackBundlePackedOf(sizeOf.file);
			if(packed!=null && packed.isFile()) return Long.toString(packed.length()); //a stack file (.hzb ZIP): the file's size
			File parent = new File(sizeOf.file.getParent());
			long size=0;
			File files[] = parent.listFiles();
			if (files != null) {
			    for (int i=0; i < files.length; i++) {
			        size += files[i].length();
			    }
			}
			return Long.toString(size);
		}
		else {
			//a custom property (OpenXTalk: the uLevel of this stack): empty until it is set
			String user=obj==null ? null : obj.userProp(prpty);
			//HyperCard: a property that is not there is an error; an OpenXTalk stack reads an unset custom property as empty
			if(user==null && (obj instanceof OCardBase || obj instanceof OStack || obj instanceof OButton || obj instanceof OField) && !fromOpenXTalk(obj)) throw new xTalkException("Cannot understand property {1} of {0}", obj.getShortName(), prpty);
			return user==null ? "" : user;
		}
		return "";
	}

	/** A custom property of the object changed: the stack is changed (saved with the stack file) */
	static void userPropertyChanged(OObject obj){
		OStack stack=obj instanceof OStack ? (OStack)obj : HZ.stack();
		if(stack!=null) stack.changed=true;
	}
	
	private static boolean isNameForm(String prpty){
		switch(prpty){
			case "name": case "short name": case "long name": case "abbrev name": case "abbreviated name": case "abbr name": return true;
			default: return false;
		}
	}
	private static boolean isIdForm(String prpty){
		switch(prpty){
			case "id": case "short id": case "long id": case "abbrev id": case "abbreviated id": case "abbr id": return true;
			default: return false;
		}
	}
	/** The card window's / message box's id in every form: the WindowPtr externals see (HyperCard J-2.3, measured: the id, short,
	 *  long and abbr id of card window and of message window are all its address). Null for another object. */
	private static String hcWindowPointer(OObject obj){
		if(obj==OWindow.cdwindow || obj instanceof OWindow && UiHost.get().isCardWindow((OWindow)obj)) return Integer.toString(ClassicMac.CARD_WINDOW_RECORD);
		if(obj==OMsg.msg || obj==OWindow.msgwindow) return Integer.toString(ClassicMac.MESSAGE_WINDOW_RECORD);
		return null;
	}

	//---- menuItem のプロパティ ----
	private static String getMenuItemProperty(OMenuItem omi, String prpty) throws xTalkException {
		MMenuItem mi = omi.item();
		if(mi==null){
				//区切り線: 名前は "-"、有効/チェックはfalse
			switch(prpty){
			case "name": case "short name": case "abbrev name": case "long name": case "english name": return "-";
			case "enabled": case "checkmark": return "false";
			case "menumessage": case "menumsg": {
				//HyperCard keeps the message given for a "-" item (put "A,-,B" into menu … with menuMsg "a,-,b": "-")
				MComponent c = omi.separator();
				Object m = c!=null ? c.getClientProperty("menuMessage") : null; //(a JComponent's client property; null for another kind)
				return m==null ? "" : m.toString();
			}
			case "commandchar": case "cmdchar": return "";
			case "id": return Integer.toString(omi.index+1);
			}
			throw new xTalkException("No such menu item");
		}
		switch(prpty){
		case "name": case "short name": case "abbrev name": case "long name": return TTalk.scriptMenuItemText(omi.menu, mi);
		case "english name": return HZ.intl().getEngText(mi.getText());
		case "enabled": return Boolean.toString(mi.isEnabled());
		case "checkmark": return Boolean.toString(mi instanceof MCheckBoxMenuItem && ((MCheckBoxMenuItem)mi).isSelected());
		case "menumessage": case "menumsg": { Object m = mi.getClientProperty("menuMessage"); return m==null ? "" : m.toString(); }
		case "commandchar": case "cmdchar": {
			MKeyStroke ks = mi.getAccelerator();
			char key = ks==null ? 0 : ks.commandChar();
			return key==0 ? "" : String.valueOf(key);
		}
		case "id": return Integer.toString(omi.index+1);
		case "textstyle": { Object st = mi.getClientProperty(MENU_ITEM_STYLE); return textStyleName(st instanceof Integer ? (Integer)st : 0); }
		case "markchar": {
			//HyperCard 2.x: empty, the char set, or numToChar(18) (Chicago's check mark) for an item checked with checkMark
			if(!(mi instanceof MCheckBoxMenuItem) || !((MCheckBoxMenuItem)mi).isSelected()) return "";
			Object m = mi.getClientProperty(MENU_ITEM_MARK);
			return m==null ? "\u0012" : m.toString();
		}
		}
		return null;
	}

	/** Client properties of a menu item: its textStyle (QuickDraw style bits) and the markChar set by a script */
	private static final String MENU_ITEM_STYLE = "hzTextStyle", MENU_ITEM_MARK = "hzMarkChar";

	/** The item's font for a textStyle: bold/italic/underline show, outline/shadow/condense/extend are only kept */
	private static void applyMenuItemStyle(MMenuItem mi, int style){
		mi.applyTextStyle(style); //the desktop's SwingMenus shows it in the item's font
	}

	static void setMenuItemProperty(OMenuItem omi, String prpty, String value) throws xTalkException {
		MMenuItem mi = omi.item();
		//a separator ("-"): HyperCard lets a loop over every item set checkMark/enabled on it too (Parara2.0's
		//"repeat with M=6 to the number of menuItems … set the checkMark of menuItem M … to false")
		if(mi==null && (prpty.equals("checkmark") || prpty.equals("enabled")) && omi.index>=0) return;
		if(mi==null && omi.separator()!=null){
			//Power Tools Menu Maker sets menuMsg/commandChar of every item, the "-" ones too
			if(prpty.equals("menumessage") || prpty.equals("menumsg")){
				omi.separator().putClientProperty("menuMessage", value.trim()); //(a JComponent's client property; nothing for another kind)
				return;
			}
			if(prpty.equals("commandchar") || prpty.equals("cmdchar") || prpty.equals("name")) return;
		}
		if(mi==null) throw new xTalkException("No such menu item");
		switch(prpty){
		case "name":
			mi.setText(value);
			break;
		case "enabled":
			mi.setEnabled(propertyBoolean("enabled", value));
			break;
		case "checkmark": {
			boolean on = propertyBoolean("checkMark", value);
			if(!(mi instanceof MCheckBoxMenuItem)){
				//普通の項目はチェック表示できないので、同じ内容のチェック項目に差し替える
				MCheckBoxMenuItem cb = MCheckBoxMenuItem.create(mi.getText());
				cb.setEnabled(mi.isEnabled());
				cb.setAccelerator(mi.getAccelerator());
				cb.copyActionsFrom(mi);
				cb.putClientProperty("menuMessage", mi.getClientProperty("menuMessage"));
				cb.putClientProperty(MENU_ITEM_STYLE, mi.getClientProperty(MENU_ITEM_STYLE));
				if(mi.getClientProperty(MENU_ITEM_STYLE)!=null) cb.copyFontFrom(mi);
				omi.menu.remove(omi.index);
				omi.menu.insert(cb, omi.index);
				mi = cb;
			}
			((MCheckBoxMenuItem)mi).setSelected(on);
			mi.putClientProperty(MENU_ITEM_MARK, null);
			break;
		}
		case "markchar": {
			//set the markChar … to "x": the item is checked (HyperCard: the checkMark is then true), empty unchecks it
			String mark = value.isEmpty() ? "" : value.substring(0, 1);
			setMenuItemProperty(omi, "checkmark", mark.isEmpty() ? "false" : "true");
			MMenuItem now = omi.item();
			if(now!=null && !mark.isEmpty() && !mark.equals("\u0012")) now.putClientProperty(MENU_ITEM_MARK, mark);
			return;
		}
		case "textstyle": {
			int style = textStyleValue(value.trim());
			mi.putClientProperty(MENU_ITEM_STYLE, style);
			applyMenuItemStyle(mi, style);
			break;
		}
		case "menumessage": case "menumsg": {
			//実行は doMenu メッセージ経由(リスナーはそのまま)。ここでは値だけ更新する
			String msg = value.trim();
			mi.putClientProperty("menuMessage", msg.equalsIgnoreCase("empty") ? "" : msg);
			break;
		}
		case "commandchar": case "cmdchar":
			if(value.isEmpty()) mi.setAccelerator(null);
			else mi.setAccelerator(MenuNodes.get().menuKey(value.charAt(0)));
			break;
		default:
			throw new xTalkException("Cannot set property {0} on a menuItem", prpty);
		}
		if(UiHost.get().hasCardMenus()) MenuNodes.get().menuBarChanged();
	}

	/**
	 * The debugger's windows (Variable Watcher, Message Watcher), which scripts place like HyperCard's (rect, loc and topLeft in the
	 * card window's coordinates, as for other windows), and the Variable Watcher's bars hBarLoc and vBarLoc (Rinaldi's GlobalMaster
	 * demo: "Cannot set rect on this object", "Cannot interpret property hbarloc"). False for other properties.
	 */
	private static boolean setWatcherWindowProperty(OWindow w, String prpty, String value) throws xTalkException { return UiHost.get().setWatcherWindowProperty(w, prpty, value); }

	/** Objects with HyperCard 2.2's scriptingLanguage property: stacks, backgrounds, cards, buttons and fields. */
	private static boolean hasScriptingLanguage(OObject obj){
		return obj instanceof OStack || obj instanceof OCardBase || obj instanceof OButton || obj instanceof OField;
	}

	/**
	 * set the scriptingLanguage of an object (HyperCard 2.2+): "HyperTalk" turns a compiled AppleScript object script into a
	 * HyperTalk one (its stored source text, usually empty, stays the script); its own language changes nothing. HyperZebra
	 * runs no OSA object scripts, so no other language can be given.
	 */
	private static void setScriptingLanguage(OObject obj, String value) throws xTalkException {
		if(value.equalsIgnoreCase("HyperTalk")){
			if(obj.osaScript==null) return;
			obj.osaScript = null;
			obj.setScript(obj.scriptList==null ? "" : String.join("\n", obj.scriptList));
			return;
		}
		if(obj.osaScript!=null && (value.equalsIgnoreCase(UiHost.get().osaLanguage(obj.osaScript)) || value.equals(UiHost.get().osaSubtype(obj.osaScript)))) return;
		throw new xTalkException("Cannot set an object's script language to {0} (HyperZebra object scripts support only HyperTalk / AppleScript object scripts are not supported)", value);
	}

	/** Integer properties an empty value sets to 0 (HyperCard J-2.3); other values that are no integer stay errors */
	private static final java.util.Set<String> EMPTY_PROPERTY_IS_ZERO = java.util.Set.of(
		"scroll", "width", "height", "left", "top", "right", "bottom", "textsize", "dragspeed");

	/** The part whose behavior a reference reads: a background part's view on another card is the background part */
	private static OObject behaviorOwner(OObject obj){
		if(obj instanceof OField && ((OField)obj).viewOf!=null) return ((OField)obj).viewOf;
		if(obj instanceof OButton && ((OButton)obj).viewOf!=null) return ((OButton)obj).viewOf;
		return obj;
	}

	/** the panel of a button, field or shape: its panel's name (panel id N when it has none), empty when it is in none. */
	static String panelOfPart(OObject part){
		OPanel p = part.panel();
		if(p==null) return "";
		return p.name.isEmpty() ? "panel id "+p.id : p.name;
	}
	private static final java.util.regex.Pattern PANEL_REFERENCE =
		java.util.regex.Pattern.compile("(?i)(?:(?:card|cd|bkgnd|bg|background)\\s+)?panel\\s+(id\\s+)?(\"?)(.*?)\\2");
	/** set the panel of a button, field or shape to a panel of its own card or background: its name, "panel 2",
	 *  "panel id 3" (or the name of a panel), or empty to take it out. A panel is made first (New Panel, create panel). */
	static void setPanelOfPart(OObject part, String value) throws xTalkException {
		String v = value==null ? "" : value.trim();
		if(v.isEmpty()){ part.setPanel(null); return; }
		if(!(part.parent instanceof OCardBase)) throw new xTalkException("No such panel: {0}", v);
		OCardBase owner = (OCardBase)part.parent;
		OPanel p = owner.panelNamed(v);
		if(p==null){
			java.util.regex.Matcher m = PANEL_REFERENCE.matcher(v);
			if(m.matches()) p = TTalk.findPanel(owner, m.group(3), m.group(1)!=null, !m.group(2).isEmpty());
		}
		if(p==null) throw new xTalkException("No such panel: {0}", v);
		part.setPanel(p);
	}

	/** The properties that put a part somewhere (a part with a 2D physics body goes there with it: Physics2D.moved) */
	private static final java.util.Set<String> PHYSICS_PLACE = java.util.Set.of("loc", "location", "rect", "rectangle", "left", "top",
		"right", "bottom", "topleft", "bottomright", "rotation");
	/** Whether an object can have a state (States): not a tile layer's cell or tile, a sound channel or a window, which are
	 *  made for the moment they are named */
	static boolean stateful(OObject obj){
		return obj!=null && !(obj instanceof OTileCell || obj instanceof OTile || obj instanceof OSoundChannel || obj instanceof OWindow);
	}

	public static void SetProperty(
			OObject obj, String inProperty, String value)
	throws xTalkException 
	{
		obj = backgroundPartOfView(obj, inProperty);
		Tweens.wasSet(obj, inProperty); //(a tween of it ends here, unless it is the one setting it: TWEEN-SPEC-ja.md §5)
		Walk2D.wasSet(obj, inProperty); //(a sprite that walks by itself: put somewhere else it stops, PATHFINDING-2D-SPEC-ja.md §5)
		if(inProperty.equalsIgnoreCase("tweening") && obj!=null && obj.userProp("tweening")==null && TTalk.spritesOn()) throw new xTalkException("Can't set the {0} of a {1}", inProperty, obj.typeName());
		if(TTalk.runSetProp(obj, inProperty, value)) return; //OpenXTalk setProp handler
		//the state of any object (STATE-MACHINE-SPEC-ja.md §3.1): exitState and enterState go to it; not a custom property
		String lowered = inProperty.toLowerCase(java.util.Locale.ROOT);
		if(States.isWord(lowered) && stateful(obj) && obj.userProp(lowered)==null && TTalk.spritesOn()){ States.set(obj, lowered, value); return; }
		//a part that moves is copied at its old place too
		java.awt.Rectangle before = obj instanceof OButton || obj instanceof OField ? new java.awt.Rectangle(obj.left, obj.top, obj.width, obj.height) : null;
		java.awt.Point windowWas = obj==OWindow.cdwindow ? UiHost.get().cardWindowPlace() : null;
		//a part spawned while playing is not kept: changing it leaves its card as saved as it was (SPRITE-GAMELOOP-SPEC-ja.md §4.4)
		OCardBase quiet = obj != null && obj.spawned && obj.parent instanceof OCardBase ow && !ow.changed ? ow : null;
		setPropertyNow(obj, inProperty, value);
		if(quiet!=null) quiet.changed = false;
		if(PHYSICS_PLACE.contains(inProperty.toLowerCase(java.util.Locale.ROOT))) Physics2D.moved(obj, inProperty.toLowerCase(java.util.Locale.ROOT)); //a part with a 2D body goes there
		AnimationSession.modelPropertyChanged(obj,inProperty.toLowerCase(java.util.Locale.ROOT));
		if(windowWas!=null && !windowWas.equals(UiHost.get().cardWindowPlace())) TTalk.cardWindowMoved();
		if(REDRAWN_PART_PROPERTIES.contains(inProperty.toLowerCase(java.util.Locale.ROOT))) partChangedOnScreen(obj, before);
		//a stack that is not open (read on the side for "stack X", or one in use) has no autosave: HyperCard writes the change
		//into that stack's file (HC J-2.3 measured: set the script of stack "Bare Words" from another stack, then the file holds
		//it). The Prototyping Toolkit's set the script of stack "Background" changed a copy, and "go stack" opened the file without it
		if(obj instanceof OStack && Host.get().hasCardWindow() && obj!=HZ.stack()){
			OStack other = (OStack)obj;
			if(other.changed && other.saveXML==null && other.file!=null && other.cdCacheList!=null){
				boolean lockChange = inProperty.equalsIgnoreCase("cantModify"); //a stack locked now is written once more with its lock
				UiHost.get().writeStackFile(other, lockChange);
			}
		}
	}

	/** bg fld|btn X of cd Y for a card that is not shown is a view of the part (OField/OButton.forCard) whose card keeps only
	 *  the text / the hilite: any other property set on it is the background part's, as in HyperCard (HC J-2.3 probe
	 *  group_sim_bg_part_other_card: set the textStyle of bg fld "Note" of cd "_2" changes it on every card; it changed a copy) */
	static OObject backgroundPartOfView(OObject obj, String property) {
		String p = property.toLowerCase(java.util.Locale.ROOT);
		if(AnimationProperties.isProperty(p))return obj; // runtime state belongs to the addressed card, including background views
		if(obj instanceof OField && ((OField)obj).viewOf!=null && !p.equals("text")) return ((OField)obj).viewOf;
		if(obj instanceof OButton && ((OButton)obj).viewOf!=null &&
				!(p.equals("hilite") || p.equals("highlight") || p.equals("highlite") || p.equals("hilight"))) return ((OButton)obj).viewOf;
		return obj;
	}

	/** MetaCard's formattedHeight / formattedWidth of a field: the room its text takes, wrapped to the field's width */
	static String formattedSize(OField field, boolean height){
		String text = field.getText();
		//in the field's bold and italic too (a bold label sized to a plain measure cut its words off)
		int style = ((field.textStyle&1)!=0 ? java.awt.Font.BOLD : 0) | ((field.textStyle&2)!=0 ? java.awt.Font.ITALIC : 0);
		java.awt.Font font = new java.awt.Font(field.textFont==null || field.textFont.isEmpty() ? java.awt.Font.SANS_SERIF : field.textFont, style, Math.max(1, field.textSize));
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		try{
			java.awt.FontMetrics m = g.getFontMetrics(font);
			//a field that does not wrap: each line is as wide as its text, whatever the field's width (OpenXTalk sizes a field
			//to its formattedWidth that way); one that wraps: no wider than the room it has
			boolean wraps = !Boolean.TRUE.equals(field.dontWrap);
			int room = Math.max(1, field.getWidth()-8), lines = 0, widest = 0;
			for(String line : text.split("\n", -1)){
				int w = m.stringWidth(line);
				widest = Math.max(widest, wraps ? Math.min(w, room) : w);
				lines += wraps ? Math.max(1, (w+room-1)/room) : 1;
			}
			return Integer.toString(height ? lines*m.getHeight()+4 : widest+8);
		}finally{ g.dispose(); }
	}

	/** OpenXTalk's formattedTop of a char of a field: where the line it is on starts, the text wrapped to the field's width
	 *  (a line breaks after a space, as the field wraps; a word wider than the field breaks where it must). */
	static String formattedTopAt(OField field, int pos){
		String text = field.getText();
		java.awt.Font font = new java.awt.Font(field.textFont==null || field.textFont.isEmpty() ? java.awt.Font.SANS_SERIF : field.textFont, java.awt.Font.PLAIN, Math.max(1, field.textSize));
		java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(1, 1, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g = image.createGraphics();
		try{
			java.awt.FontMetrics m = g.getFontMetrics(font);
			int room = Math.max(1, field.getWidth()-8), line = 0, used = 0, i = 0, n = text.length();
			pos = Math.max(0, Math.min(pos, n));
			while(i<n && i<=pos){
				if(text.charAt(i)=='\n'){ if(i==pos) break; line++; used = 0; i++; continue; }
				int j = i; //a word and the spaces after it
				while(j<n && text.charAt(j)!=' ' && text.charAt(j)!='\n') j++;
				int wordEnd = j;
				while(j<n && text.charAt(j)==' ') j++;
				int wordWidth = m.stringWidth(text.substring(i, wordEnd));
				if(used>0 && used+wordWidth>room){ line++; used = 0; }
				if(pos<j){ //the char is in this word or its spaces
					if(pos<wordEnd && wordWidth>room){ //a long word breaks where it must
						int w = 0, extra = 0;
						for(int k=i; k<=pos; k++){ int cw = m.charWidth(text.charAt(k)); if(w+cw>room){ extra++; w = 0; } w += cw; }
						line += extra;
					}
					break;
				}
				used += m.stringWidth(text.substring(i, j));
				if(used>room){ line += used/room; used = used%room; }
				i = j;
			}
			return Integer.toString(line*m.getHeight()+2);
		}finally{ g.dispose(); }
	}

	/** A field's saved setting changed (revealSpeed and the others): the stack is to be saved; a view's goes to its field */
	private static void changedField(OField f){
		OField own = f.viewOf!=null ? f.viewOf : f;
		if(f!=own){ own.revealSpeed = f.revealSpeed; own.revealPause = f.revealPause; own.revealSound = f.revealSound; }
		if(own.parent instanceof OCardBase cb) cb.changed = true;
	}

	/** A field's text as the HTML OpenXTalk's htmlText gives: one paragraph per line, the special characters as entities */
	static String htmlOfText(String text){
		if(text==null || text.isEmpty()) return "";
		StringBuilder html = new StringBuilder();
		for(String line : text.split("\r?\n|\r", -1)){
			html.append("<p>");
			for(int i=0;i<line.length();i++){
				char c = line.charAt(i);
				if(c=='<') html.append("&lt;"); else if(c=='>') html.append("&gt;"); else if(c=='&') html.append("&amp;");
				else if(c>126) html.append("&#").append((int)c).append(';');
				else html.append(c);
			}
			html.append("</p>");
		}
		return html.toString();
	}

	/** The plain text of HTML: tags dropped, </p> and <br> as line ends, entities read */
	static String textOfHtml(String html){
		if(html==null) return "";
		String t = html.replaceAll("(?is)<\\s*(script|style)[^>]*>.*?<\\s*/\\s*\\1\\s*>", "")
			.replaceAll("(?i)<\\s*br\\s*/?\\s*>", "\n").replaceAll("(?i)<\\s*/\\s*(p|div|li|h[1-6]|tr)\\s*>", "\n")
			.replaceAll("(?s)<[^>]*>", "");
		t = t.replace("&lt;", "<").replace("&gt;", ">").replace("&quot;", "\"").replace("&nbsp;", " ").replace("&amp;", "&");
		java.util.regex.Matcher m = java.util.regex.Pattern.compile("&#(\\d+);").matcher(t);
		StringBuffer out = new StringBuffer();
		while(m.find()) m.appendReplacement(out, java.util.regex.Matcher.quoteReplacement(new String(Character.toChars(Integer.parseInt(m.group(1))))));
		m.appendTail(out);
		t = out.toString();
		while(t.endsWith("\n")) t = t.substring(0, t.length()-1);
		return t;
	}

	/** The HyperTalk property for OpenXTalk's name of a part's colour, or null */
	static String oxtColorProperty(String p){
		switch(p){
			case "foregroundcolor": case "forecolor": case "textcolor": return "color"; //LiveCode: textColor is the foregroundColor
			case "backgroundcolor": return "backcolor";
			default: return null;
		}
	}

	/** OpenXTalk's names for a shape's colours: the background colour is the fill, the foreground colour the outline */
	static String oxtShapeProperty(String p){
		switch(p){
			case "backgroundcolor": case "backcolor": return "fill";
			case "foregroundcolor": case "forecolor": return "stroke";
			default: return p;
		}
	}

	private static void setPropertyNow(
			OObject obj, String inProperty, String value)
	throws xTalkException 
	{
		String prpty=inProperty.toLowerCase();
		//2D physics (BOX2D-ja.md): a part's physics, mass, velocity …, the card's gravity2D, walls2D
		if(obj!=null && obj.userProp(prpty)==null && Physics2D.set(obj, prpty, value)) return;
		if((prpty.equals("obstacle") || prpty.equals("walkable")) && obj!=null && obj.userProp(prpty)==null && TTalk.spritesOn() && WalkParts.set(obj, prpty, value)) return; //(walk2D goes round a part, inside a shape)
		//sprites (SPRITE-GAMELOOP-SPEC-ja.md §3.1): their own properties, then a custom one
		if(obj instanceof OSprite sp){
			if(sp.userProp(prpty)==null && sp.setProperty(prpty, value)) return;
			if(prpty.equals("script")){ sp.setScript(value); return; }
			if(prpty.equals("id")) throw new xTalkException("Can't set the {0} of a {1}", inProperty, "sprite");
			if(TTalk.CUSTOM_NAME.matcher(prpty).matches()){ sp.setUserProp(prpty, value); sp.changed(); return; } //a custom property
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "sprite");
		}
		//tile layers and tilesets: their own properties, then a custom one; cells (tile); tiles (any property of the tile)
		if(obj instanceof OTileLayer tl){
			if(tl.userProp(prpty)==null && tl.setProperty(prpty, value)) return;
			if(!prpty.equals("id") && TTalk.CUSTOM_NAME.matcher(prpty).matches() && !OTileLayer.PROPERTIES.contains(prpty)){ tl.setUserProp(prpty, value); tl.stack().changed = true; return; }
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "tileLayer2D");
		}
		if(obj instanceof OEmitter em){
			if(em.userProp(prpty)==null && em.setProperty(prpty, value)) return;
			if(!prpty.equals("id") && !prpty.equals("particlecount") && TTalk.CUSTOM_NAME.matcher(prpty).matches() && !OEmitter.PROPERTIES.contains(prpty)){ em.setUserProp(prpty, value); if(em.stack()!=null && !em.spawned) em.stack().changed = true; return; }
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "emitter2D");
		}
		if(obj instanceof OPictureLayer pl){
			if(pl.userProp(prpty)==null && pl.setProperty(prpty, value)) return;
			if(!prpty.equals("id") && TTalk.CUSTOM_NAME.matcher(prpty).matches() && !OPictureLayer.PROPERTIES.contains(prpty)){ pl.setUserProp(prpty, value); if(pl.stack()!=null) pl.stack().changed = true; return; }
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "pictureLayer2D");
		}
		if(obj instanceof OSoundChannel sc){
			if(sc.setProperty(prpty, value)) return;
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "soundChannel");
		}
		if(obj instanceof OTileset tset){
			if(tset.userProp(prpty)==null && tset.setProperty(prpty, value)) return;
			if(TTalk.CUSTOM_NAME.matcher(prpty).matches() && !OTileset.PROPERTIES.contains(prpty)){ tset.setUserProp(prpty, value); tset.stack().changed = true; return; }
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "tileset2D");
		}
		if(obj instanceof OTileCell tc){
			if(tc.setProperty(prpty, value)) return;
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "cell");
		}
		if(obj instanceof OTile tile){
			if(tile.setProperty(prpty, value)) return;
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "tile");
		}
		//3D scenes and their nodes (3D-BASIC-SPEC-ja.md §4): their own properties first
		if(obj instanceof ONode3D n3){
			if(n3.setProperty(prpty, value)) return;
			if(prpty.equals("script")){ n3.setScript(value); return; }
			if(!TTalk.propertySet.contains(prpty) && TTalk.CUSTOM_NAME.matcher(prpty).matches()){ n3.setUserProp(prpty, value); n3.changed(); return; } //a custom property
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, n3.typeName());
		}
		if(obj instanceof OShape s3 && s3.scene3d!=null && s3.scene3d.setProperty(prpty, value)) return;
		if(obj instanceof OCardBase cbs && cbs.userProp(prpty)==null && SpriteLayer.setProperty(cbs, prpty, value)) return;
		if(obj instanceof OCardBase cb3 && cb3.userProp(prpty)==null && Scene3DWorld.setProperty(cb3, prpty, value)) return;
		if(obj instanceof OStack st3 && st3.userProp(prpty)==null && Scene3DLook.setProperty(st3, prpty, value)) return;
		if(obj instanceof OStack stp && prpty.equals("pausewheninactive")){ stp.pauseWhenInactive = propertyBoolean("pauseWhenInactive", value); stp.changed = true; return; }
		if(obj instanceof OStack stt && prpty.equals("touchcontrols")){ String v = touchControlsValue(value); if(v.equalsIgnoreCase("auto")) v = ""; if(!v.equals(stt.touchControls)){ stt.touchControls = v; stt.changed = true; } return; }
		if(obj instanceof OCard cdt && prpty.equals("touchcontrols")){ String v = touchControlsValue(value); if(!v.equals(cdt.touchControls==null ? "" : cdt.touchControls)){ cdt.touchControls = v; cdt.changed = true; } return; }
		if(obj instanceof OStack svi && prpty.equals("saveid")){
			String v = value==null ? "" : value.trim();
			if(v.isEmpty() || v.length()>64 || !v.matches("[A-Za-z0-9_-]+")) throw new xTalkException("A save id is 1 to 64 letters, digits, - or _: {0}", v);
			SaveData.closing(svi); //(the save of the id before is written first)
			if(!v.equals(svi.saveId)){ svi.saveId = v; svi.changed = true; }
			return;
		}
		if(obj instanceof OStack svv && prpty.equals("saveversion")){
			int n = propertyInteger("saveVersion", value);
			if(n<1) throw new xTalkException("saveVersion is 1 or more");
			if(n!=svv.saveVersion){ svv.saveVersion = n; svv.changed = true; }
			return;
		}
		if(obj instanceof OStack sss && prpty.equals("showstats")){
			boolean b = propertyBoolean("showStats", value);
			if(b!=sss.showStats){ sss.showStats = b; sss.changed = true; }
			GameStats.showStats(b || GameStats.monitorShows());
			return;
		}
		if(obj instanceof OStack skc && prpty.equals("keepchanges")){
			boolean b = propertyBoolean("keepChanges", value);
			if(b!=skc.keepChanges){ skc.keepChanges = b; skc.changed = true; skc.userEdited = true; } //(the author's choice: written even when it says not to keep)
			return;
		}
		if(obj instanceof OStack sts && (prpty.equals("spacestyles3d") || prpty.equals("defaultspacestyle3d") || prpty.equals("volumesize3d"))){ //(REALITYKIT-SPEC-ja.md §3.3)
			String v;
			if(prpty.equals("spacestyles3d")){
				v = SpaceStyle3D.list(value);
				if(v==null) throw new xTalkException("{0} is {1}", "spaceStyles3D", "window, volume, mixed, progressive, full (separated by commas)");
				if(v.equals("window")) v = "";
				if(!v.equals(sts.spaceStyles3D)){ sts.spaceStyles3D = v; sts.changed = true; }
			}else if(prpty.equals("defaultspacestyle3d")){
				v = value==null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
				if(!v.isEmpty() && !SpaceStyle3D.known(v)) throw new xTalkException("{0} is {1}", "defaultSpaceStyle3D", "window, volume, mixed, progressive, full");
				if(!v.equals(sts.defaultSpaceStyle3D)){ sts.defaultSpaceStyle3D = v; sts.changed = true; }
			}else{
				v = SpaceStyle3D.volumeValue(value);
				if(v==null) throw new xTalkException("{0} is {1}", "volumeSize3D", "width,height,depth in metres");
				if(v.equals("1,1,1")) v = "";
				if(!v.equals(sts.volumeSize3D)){ sts.volumeSize3D = v; sts.changed = true; }
			}
			return;
		}
		if(obj instanceof OStack sto && prpty.equals("orientation")){
			String v = value==null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
			if(!v.equals("any") && !v.equals("landscape") && !v.equals("portrait")) throw new xTalkException("{0} is {1}", "orientation", "any, landscape, portrait");
			if(v.equals("any")) v = "";
			if(!v.equals(sto.orientation)){ sto.orientation = v; sto.changed = true; } return;
		}
		if(obj instanceof OStack stw && prpty.equals("webdisplay")){
			String v = value==null ? "" : value.trim().toLowerCase(java.util.Locale.ROOT);
			if(!v.equals("fullscreen") && !v.equals("standalone")) throw new xTalkException("{0} is {1}", "webDisplay", "fullscreen, standalone");
			if(v.equals("fullscreen")) v = "";
			if(!v.equals(stw.webDisplay)){ stw.webDisplay = v; stw.changed = true; } return;
		}
		if(obj instanceof OStack stf && prpty.equals("touchfeedback")){ boolean b = propertyBoolean("touchFeedback", value); if(b!=stf.touchFeedback){ stf.touchFeedback = b; stf.changed = true; } return; }
		if(obj instanceof OStack stp && prpty.equals("playeractions")){ InputActions.setPlayerText(stp, value==null ? "" : value); return; }
		if(obj instanceof OStack sta && prpty.equals("actions")){ String own = InputActions.ownText(value); if(!own.equals(sta.actions)){ sta.actions = own; sta.changed = true; } return; }
		if(obj instanceof OStack stl && prpty.equals("spawnlimit")){
			int n = propertyInteger("spawnLimit", value);
			if(n<1 || n>1_000_000) throw new xTalkException("spawnLimit is 1 to 1000000");
			stl.spawnLimit = n==SpriteLayer.MAX_SPAWNED ? 0 : n; stl.changed = true; return;
		}
		if(Part3DPlace.setProperty(obj, prpty, value)) return;
		if(obj instanceof OMaterial3D m3){
			if(m3.setProperty(prpty, value)) return;
			throw new xTalkException("Can't set the {0} of a {1}", inProperty, "material3D");
		}
		if(prpty.equals("itemdel")){ prpty="itemdelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("columndel")){ prpty="columndelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("rowdel")){ prpty="rowdelimiter"; inProperty=prpty; } //OpenXTalk abbreviation
		if(prpty.equals("htmltext") && obj instanceof OField){
			//OpenXTalk: set the htmlText of fld: the text of the HTML (tags dropped, paragraphs and breaks as lines); <ruby> as
			//the field's readings (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3)
			if(value!=null && value.toLowerCase(java.util.Locale.ROOT).contains("<ruby") && TTalk.spritesOn()){
				Object[] tr = Ruby.fromHtml(value, TUtil::textOfHtml);
				@SuppressWarnings("unchecked") ArrayList<Ruby> rs = (ArrayList<Ruby>)tr[1];
				((OField)obj).setTextWithRubies((String)tr[0], rs);
				return;
			}
			((OField)obj).setText(textOfHtml(value));
			return;
		}
		if(obj instanceof OField rf && TTalk.spritesOn()){
			switch(prpty){
				case "rubytext": {
					Object[] tr = Ruby.fromNotation(value);
					@SuppressWarnings("unchecked") ArrayList<Ruby> rs = (ArrayList<Ruby>)tr[1];
					rf.setTextWithRubies((String)tr[0], rs);
					return;
				}
				case "shownchars": {
					double n = propertyNumber("shownChars", value);
					Reveals.setShown(rf, n<0 ? -1 : (int)Math.round(n));
					return;
				}
				case "revealing": throw new xTalkException("Can't set the {0} of a {1}", inProperty, "field");
				case "revealspeed": {
					double n = propertyNumber("revealSpeed", value);
					if(!(n>0)) throw new xTalkException("{0} must be above 0", "revealSpeed");
					rf.revealSpeed = n; changedField(rf);
					return;
				}
				case "revealpause": {
					if(!Reveals.validPauses(value)) throw new xTalkException("revealPause is character=seconds, apart by commas");
					rf.revealPause = value==null ? "" : value; changedField(rf);
					return;
				}
				case "revealsound": rf.revealSound = value==null ? "" : value.trim(); changedField(rf); return;
				case "textoutlinewidth": {
					double n = value==null || value.isBlank() ? 0 : propertyNumber("textOutlineWidth", value);
					if(!(n>=0) || n>100) throw new xTalkException("{0} must be between 0 and 100", "textOutlineWidth");
					OField own = rf.viewOf!=null ? rf.viewOf : rf;
					own.setTextOutline((float)n, null);
					if(own!=rf) rf.textOutlineWidth = own.textOutlineWidth;
					return;
				}
				case "textoutlinecolor": {
					OField own = rf.viewOf!=null ? rf.viewOf : rf;
					own.setTextOutline(own.textOutlineWidth, colorValue("textOutlineColor", value));
					if(own!=rf) rf.textOutlineColor = own.textOutlineColor;
					return;
				}
				default: break;
			}
		}
		if((prpty.equals("cooldown") || prpty.equals("cooldownleft")) && obj instanceof OButton cb){
			double n = value.isBlank() ? 0 : propertyNumber(prpty.equals("cooldown") ? "cooldown" : "cooldownLeft", value);
			if(!(n >= 0) || n > 86400) throw new xTalkException("{0} is seconds from 0 to 86400", prpty.equals("cooldown") ? "cooldown" : "cooldownLeft");
			if(prpty.equals("cooldown")){ if(n != cb.cooldown){ cb.cooldown = n; if(cb.parent instanceof OCardBase pc) pc.changed = true; } }
			else Cooldowns.start(cb, n);
			return;
		}
		if(prpty.equals("menuhistory") && obj instanceof OButton){
			//OpenXTalk: the chosen item of a menu button, from 1
			((OButton)obj).setSelectedLine(Math.max(1, propertyInteger("menuHistory", value)));
			return;
		}
		if(prpty.equals("layer") && (obj instanceof OShape || obj instanceof OButton || obj instanceof OField) && obj.parent instanceof OCardBase){
			//OpenXTalk: the layer of a control is its place from the back (1 = the back), over buttons, fields and shapes together
			OCardBase owner=(OCardBase)obj.parent;
			ArrayList<OObject> order=owner.stacking();
			int to=Math.max(1,Math.min(order.size(),propertyInteger("layer",value)));
			if(order.indexOf(obj)!=to-1){ order.remove(obj); order.add(to-1,obj); owner.applyStacking(order); OCard.reloadCurrentCard(); }
			return;
		}
		if(prpty.equals("blendlevel") && !(obj instanceof OShape)){ prpty="blendinglevel"; inProperty=prpty; } //OpenXTalk's name
		if((obj instanceof OField || obj instanceof OButton) && oxtColorProperty(prpty)!=null && fromOpenXTalk(obj) && (value==null || value.isBlank())){
			//OpenXTalk: set the backgroundColor of … to empty: back to the inherited colour
			boolean fore = "color".equals(oxtColorProperty(prpty));
			if(obj instanceof OField f){ if(fore) f.setColor(Color.BLACK); else f.setBgColor(Color.WHITE); }
			else{ OButton b=(OButton)obj; if(fore) b.setColor(Color.BLACK); else b.setBgColor(Color.WHITE); }
			OCard.reloadCurrentCard();
			return;
		}
		//OpenXTalk's names for a part's colours: the same 0-255 r,g,b (or a colour name) as color/backColor
		if((obj instanceof OField || obj instanceof OButton) && oxtColorProperty(prpty)!=null){
			prpty=oxtColorProperty(prpty); inProperty=prpty;
		}
		//OpenXTalk: a stack, card or background has a backColor; HyperZebra paints these from bitmaps, so the colour is accepted and not drawn
		if((obj instanceof OStack || obj instanceof OCard || obj instanceof OBackground) && fromOpenXTalk(obj)
				&& (prpty.equals("backcolor") || prpty.equals("backgroundcolor") || prpty.equals("forecolor") || prpty.equals("foregroundcolor"))) return;
		//OpenXTalk group: set the hilitedButtonName|hilitedButton|hilitedButtonId of panel highlights that member, the others go off
		if(obj instanceof OPanel && (prpty.equals("hilitedbuttonname") || prpty.equals("hilitedbutton") || prpty.equals("hilitedbuttonid"))){
			int at = 0;
			for(OObject member : ((OPanel)obj).members()){
				if(!(member instanceof OButton)) continue;
				at++;
				boolean on = prpty.equals("hilitedbuttonname") ? member.name.equalsIgnoreCase(value.trim())
					: prpty.equals("hilitedbutton") ? Integer.toString(at).equals(value.trim()) : Integer.toString(member.id).equals(value.trim());
				((OButton)member).setHilite(on);
			}
			return;
		}
		//OpenXTalk enable/disable of a group: every button and field in it
		if(obj instanceof OPanel && prpty.equals("enabled")){
			for(OObject member : ((OPanel)obj).members()){
				if(member instanceof OButton) setPropertyNow(member, inProperty, value);
			}
			return;
		}
		//OpenXTalk stack window settings (style palette/modeless, visible, decorations…): the stack opens as an ordinary stack here
		if(obj instanceof OStack){
			switch(prpty){
				case "style": case "visible": case "decorations": case "minimizebox": case "maximizebox": case "closebox": case "resizable":
				case "systemwindow": case "liveresizing": case "shadow": case "metal": case "dynamicpaths":
					return;
				case "rect": case "rectangle":
					if(fromOpenXTalk(obj)) return; //OpenXTalk: the stack window's rectangle; the card window keeps the card's size
					break;
				case "topleft":
					if(Host.get().hasCardWindow() && obj==HZ.stack()){ setCardWindowProperty("topleft", value); }
					return;
				default: break;
			}
		}
		if(EffectProperties.supports(obj) && EffectProperties.isProperty(prpty)) { EffectProperties.set(obj,prpty,value); return; }
		if(AnimationProperties.supports(obj) && AnimationProperties.isProperty(prpty)) { AnimationProperties.set(obj,prpty,value); return; }

		//HyperCard J-2.3 takes an empty integer as 0: set the scroll of fld 1 to indexScroll while that global is still empty
		//(the openCard of Info-Mac XI's glossary stacks), set the height of btn 1 to empty (0), the textSize (then 1)
		if(value!=null && value.trim().isEmpty() && EMPTY_PROPERTY_IS_ZERO.contains(prpty)) value = "0";
		if(prpty.equals("panel") && (obj instanceof OButton || obj instanceof OField || obj instanceof OShape)){
			setPanelOfPart(obj, value);
			return;
		}
		if(prpty.equals("behavior") && obj!=null){
			//OpenXTalk's behavior is an object reference (the long id of a button), and cards and stacks have one there: a stack
			//made from one keeps such a value as the custom property it was before, with no behavior stage
			boolean named = value!=null && !value.trim().isEmpty() && OBehavior.named(OBehavior.stackOf(obj), value)!=null;
			if(fromOpenXTalk(obj) && (!OBehavior.canHave(obj) || !named && value!=null && !value.trim().isEmpty())){
				obj.setUserProp("behavior", value);
				return;
			}
			OBehavior.setByName(obj, value); //an error for cards, backgrounds and stacks, and for a name that is no behavior
			if(obj.userProps!=null && obj.userProps.remove("behavior")!=null) userPropertyChanged(obj); //an OpenXTalk reference kept before
			return;
		}
		if(prpty.equals("scriptinglanguage") && hasScriptingLanguage(obj)){
			setScriptingLanguage(obj, value.trim());
			return;
		}
		if(obj instanceof OHcWindow && setHcWindowProperty((OHcWindow)obj, prpty, value)) return;
		if(obj instanceof OStackWindow && prpty.equals("visible")){ obj.setVisible(propertyBoolean("visible", value)); return; }
		if(obj instanceof OWindow && ((OWindow)obj).dlog!=null && obj!=OWindow.msgwindow && setWatcherWindowProperty((OWindow)obj, prpty, value)) return;
		//カードウィンドウの位置と大きさ(グローバル座標、loc は左上): 表示しているカードの部分を指定どおりにする
		if(UiHost.get().cardWindowProperty(obj, inProperty, value, prpty)) return;
		//set the textSize|textFont|textStyle of msg (Mono Eye): the message box's own text
		if(UiHost.get().msgFontProperty(obj, inProperty, value, prpty)) return;
		//set the top/left/right/bottom of message box (TEXTURE TIME): moves it, card-window coordinates like its loc
		if(UiHost.get().msgPlaceProperty(obj, inProperty, value, prpty)) return;
		//globalLoc/globalRect of a picture window: screen coordinates (its loc/rect are card-window coordinates)
		if(UiHost.get().pictureWindowGlobalProperty(obj, inProperty, value, prpty)) return;
		if(obj instanceof OShape){
			OShape shape=(OShape)obj;
			prpty=oxtShapeProperty(prpty);
			if(prpty.equals("blendlevel")){int v=propertyInteger(prpty,value);shape.setOpacityValue((100-Math.max(0,Math.min(100,v)))/100f);return;}
			if(prpty.equals("visible")){shape.setVisible(propertyBoolean("visible",value));return;}
			if(prpty.equals("text")){
				if(!shape.kind.equals("text") && shape.texturePng==null && fromOpenXTalk(shape) && !value.trim().isEmpty() && !value.trim().matches("[A-Za-z0-9+/=\\s]{200,}")){
					shape.setUserProp("label", value); return; //a plain graphic's text is its label, not a picture
				}
				if(!shape.kind.equals("text") && (shape.texturePng!=null || fromOpenXTalk(shape))){
					//OpenXTalk: set the text of image X to the data of another image: the picture changes, the rect stays
					shape.setScriptProperty("texture", value);
					((OCardBase)shape.parent).changed=true;return;
				}
				if(!shape.kind.equals("text"))throw new xTalkException("text can only be set on text shapes");
				shape.text=value;java.awt.Dimension natural=UiHost.get().shapeTextSize(shape);
				shape.setSize(natural.width,natural.height);return;
			}
			//the same value again (a game sets its looks every frame): nothing to draw again
			if(prpty.equals("path")){if(value.equals(shape.pathData)&&shape.kind.equals("bezier"))return;shape.pathData=value;shape.kind="bezier";shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("name")){shape.name=value;((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("script")){shape.setScript(value);return;}
			if(prpty.equals("rotation")){try{float v=Float.parseFloat(value.trim());if(!Float.isFinite(v))throw new NumberFormatException();if(OShape.normalizeAngle(v)==shape.rotation)return;shape.rotation=OShape.normalizeAngle(v);}catch(NumberFormatException e){throw new xTalkException("rotation requires a number");}shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("opacity")){int v=propertyInteger(prpty,value);if(v<0||v>100)throw new xTalkException("opacity must be between 0 and 100");shape.setOpacityValue(v/100f);return;}
			//copy, or a blend over what is under it: add, multiply, screen, darken, lighten, difference (BlendModes)
			if(prpty.equals("blendingmode")){int v=BlendModes.pictureSettable(value);if(v<0)throw new xTalkException("Invalid value for property {1} of {0}",shape.getShortName(),"blendingMode");if(v==shape.blendMode)return;shape.blendMode=v;shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("fill")){Color fill=OShape.color(value);if(java.util.Objects.equals(fill,shape.fillColor)&&shape.gradientStart==null&&shape.gradientEnd==null)return;shape.fillColor=fill;shape.gradientStart=null;shape.gradientEnd=null;shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("stroke")){Color stroke=OShape.color(value);if(java.util.Objects.equals(stroke,shape.strokeColor))return;shape.strokeColor=stroke;shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(shape.setScriptProperty(prpty,value))return;
			if(prpty.equals("strokewidth")){try{float w=Float.parseFloat(value.trim());if(w==shape.strokeWidth)return;shape.strokeWidth=w;}catch(NumberFormatException e){throw new xTalkException("strokeWidth requires a number");}shape.repaintView();((OCardBase)shape.parent).changed=true;return;}
			if(prpty.equals("left")||prpty.equals("top")||prpty.equals("right")||prpty.equals("bottom")){
				int v=propertyInteger(prpty,value),x=shape.left,y=shape.top;
				if(prpty.equals("left"))x=v;else if(prpty.equals("top"))y=v;else if(prpty.equals("right"))x=v-shape.width;else y=v-shape.height;
				shape.setTopLeft(x,y);return;
			}
			if(prpty.equals("loc")||prpty.equals("location")||prpty.equals("topleft")){
				String[] xy=value.split(",",-1);if(xy.length!=2)throw new xTalkException("Coordinates are required here");
				int x=propertyInteger(prpty,xy[0].trim()),y=propertyInteger(prpty,xy[1].trim());
				if(!prpty.equals("topleft")){x-=shape.width/2;y-=shape.height/2;}shape.setTopLeft(x,y);return;
			}
			if(prpty.equals("width")){shape.setSize(propertyInteger(prpty,value),shape.height);return;}
			if(prpty.equals("height")){shape.setSize(shape.width,propertyInteger(prpty,value));return;}
			if(prpty.equals("rect")||prpty.equals("rectangle")){
				String[] p=value.split(",",-1);if(p.length!=4)throw new xTalkException("rect requires four coordinates");
				int x=propertyInteger(prpty,p[0].trim()),y=propertyInteger(prpty,p[1].trim());
				int right=propertyInteger(prpty,p[2].trim()),bottom=propertyInteger(prpty,p[3].trim());shape.setSize(right-x,bottom-y);shape.setTopLeft(x,y);return;
			}
			//OpenXTalk's graphic vocabulary
			if(prpty.equals("style")){
				String v=value.trim().toLowerCase(java.util.Locale.ROOT);
				switch(v){
					case "rectangle": case "rect": shape.setScriptProperty("kind","rectangle"); shape.roundRadius=0; break;
					case "roundrect": case "roundrectangle": shape.setScriptProperty("kind","rectangle"); shape.roundRadius=Math.max(1,Math.min(shape.width,shape.height)/8f); break;
					case "oval": case "ellipse": case "circle": shape.setScriptProperty("kind","ellipse"); break;
					case "line": shape.setScriptProperty("kind","line"); break;
					case "polygon": shape.setScriptProperty("kind","polygon"); break;
					case "regular": case "regularpolygon": shape.setScriptProperty("kind","regularPolygon"); break;
					case "curve": case "bezier": shape.setScriptProperty("kind","bezier"); break;
					default: throw new xTalkException("Cannot understand this style");
				}
				shape.repaintView(); ((OCardBase)shape.parent).changed=true; return;
			}
			if(prpty.equals("filled")){
				if(propertyBoolean("filled",value)){ if(shape.fillColor==null) shape.fillColor=Color.LIGHT_GRAY; }
				else shape.fillColor=null;
				shape.repaintView(); ((OCardBase)shape.parent).changed=true; return;
			}
			if(prpty.equals("showborder")){
				if(propertyBoolean("showBorder",value)){ if(shape.strokeColor==null) shape.strokeColor=Color.BLACK; }
				else shape.strokeColor=null;
				shape.repaintView(); ((OCardBase)shape.parent).changed=true; return;
			}
			if(prpty.equals("points")){
				//OpenXTalk: one "x,y" per line, in card coordinates: the shape's box becomes theirs, its path is relative to it
				java.util.ArrayList<double[]> pts=new java.util.ArrayList<double[]>();
				if(value.trim().matches("-?[\\d.]+(\\s*,\\s*-?[\\d.]+){3,}") ){
					//x1,y1,x2,y2,…: the numbers of one line, two at a time
					String[] nums=value.trim().split("\\s*,\\s*");
					if(nums.length%2==0){
						StringBuilder lines=new StringBuilder();
						for(int k=0;k<nums.length;k+=2){ if(k>0) lines.append('\n'); lines.append(nums[k]).append(',').append(nums[k+1]); }
						value=lines.toString();
					}
				}
				for(String line : value.split("[\\r\\n]+")){
					if(line.trim().isEmpty()) continue;
					String[] xy=line.split(",");
					if(xy.length!=2) throw new xTalkException("Coordinates are required here");
					try{ pts.add(new double[]{Double.parseDouble(xy[0].trim()),Double.parseDouble(xy[1].trim())}); }
					catch(NumberFormatException e){ throw new xTalkException("A number is required here"); }
				}
				if(pts.size()<2) throw new xTalkException("A graphic needs at least two points");
				double minX=Double.MAX_VALUE,minY=Double.MAX_VALUE,maxX=-Double.MAX_VALUE,maxY=-Double.MAX_VALUE;
				for(double[] pt : pts){ minX=Math.min(minX,pt[0]); minY=Math.min(minY,pt[1]); maxX=Math.max(maxX,pt[0]); maxY=Math.max(maxY,pt[1]); }
				StringBuilder path=new StringBuilder();
				for(int k=0;k<pts.size();k++) path.append(k==0?"M ":" L ").append(pts.get(k)[0]-minX).append(',').append(pts.get(k)[1]-minY);
				if(shape.kind.equals("polygon")) path.append(" Z");
				shape.setSize(Math.max(1,(int)Math.ceil(maxX-minX)),Math.max(1,(int)Math.ceil(maxY-minY))); //(first: it scales the path there is)
				shape.pathData=path.toString();
				shape.setTopLeft((int)Math.floor(minX),(int)Math.floor(minY));
				shape.repaintView(); ((OCardBase)shape.parent).changed=true; return;
			}
			if(prpty.equals("linesize")){ shape.strokeWidth=Math.max(0,propertyInteger(prpty,value)); shape.repaintView(); ((OCardBase)shape.parent).changed=true; return; }
			if(fromOpenXTalk(shape) && (prpty.equals("textalign") || prpty.equals("textsize") || prpty.equals("textfont") || prpty.equals("textstyle")
					|| prpty.equals("textheight") || prpty.equals("label") || prpty.equals("showname"))){
				shape.setUserProp(prpty, value); return; //a graphic's own text look: kept for the script, not drawn
			}
			if(!TTalk.propertySet.contains(prpty) && TTalk.CUSTOM_NAME.matcher(prpty).matches()){ shape.setUserProp(prpty, value); return; } //a custom property
			throw new xTalkException("Cannot set {0} on this Shape", inProperty);
		}
		if(obj instanceof OButton && ((OButton)obj).style==11){ //OpenXTalk scrollbar
			OButton bar=(OButton)obj;
			boolean mine=true;
			switch(prpty){
				case "startvalue": bar.sbStart=propertyInteger(prpty,value); break;
				case "endvalue": bar.sbEnd=propertyInteger(prpty,value); break;
				case "thumbsize": bar.sbThumb=propertyInteger(prpty,value); break;
				case "lineinc": bar.sbLine=propertyInteger(prpty,value); break;
				case "pageinc": bar.sbPage=propertyInteger(prpty,value); break;
				case "thumbposition": bar.sbValue=propertyInteger(prpty,value); break;
				case "numberformat": case "orientation": case "showvalue": case "scrollbarmode": case "showborder": case "borderwidth":
					bar.setUserProp(prpty, value); return; //kept for the script; the bar looks as it does
				default: mine=false;
			}
			if(mine){ bar.syncScrollbar(); return; }
		}
		if(obj instanceof OPanel){
			OPanel panel=(OPanel)obj;
			if(prpty.equals("visible")){ panel.setVisible(propertyBoolean("visible",value)); return; }
			if(prpty.equals("text")){ panel.setText(TalkCollection.display(value)); return; }
			if(prpty.equals("data")){ panel.setAllData(value); return; }
			if(prpty.equals("name")){ panel.name=value==null ? "" : value; panel.owner.changed=true; return; }
			if(prpty.equals("script")){ panel.setScript(value); return; }
			if(prpty.equals("hscroll") || prpty.equals("vscroll")){ panel.setUserProp(prpty, Integer.toString(propertyInteger(prpty,value))); return; } //kept, not drawn: a panel does not scroll its members
			if(prpty.equals("showborder") || prpty.equals("borderwidth")) return; //OpenXTalk: a group's scroll; a panel does not scroll its members
			if(prpty.equals("left") || prpty.equals("top") || prpty.equals("right") || prpty.equals("bottom")){
				int v=propertyInteger(prpty,value), x=panel.getLeft(), y=panel.getTop();
				if(prpty.equals("left")) x=v;
				else if(prpty.equals("top")) y=v;
				else if(prpty.equals("right")) x=v-panel.getWidth();
				else y=v-panel.getHeight();
				panel.setTopLeft(x,y); return;
			}
			if(prpty.equals("loc") || prpty.equals("location") || prpty.equals("topleft")){
				String[] xy=value.split(",",-1);
				if(xy.length!=2) throw new xTalkException("Coordinates are required here");
				int x=propertyInteger(prpty,xy[0].trim()), y=propertyInteger(prpty,xy[1].trim());
				if(!prpty.equals("topleft")){ x-=panel.getWidth()/2; y-=panel.getHeight()/2; }
				panel.setTopLeft(x,y); return;
			}
			if(prpty.equals("width") || prpty.equals("height")) return; //OpenXTalk: a group's size is its members' bounds; the members are not scaled
			if(prpty.equals("rect") || prpty.equals("rectangle")){
				String[] r=value.split(",",-1);
				if(r.length!=4) throw new xTalkException("A rectangle is required here");
				panel.setTopLeft(propertyInteger(prpty,r[0].trim()),propertyInteger(prpty,r[1].trim())); return;
			}
			if(prpty.equals("opaque") || prpty.equals("backcolor") || prpty.equals("backgroundcolor") || prpty.equals("shadow") || prpty.equals("hilite")) return; //OpenXTalk group looks: not drawn by a panel
			if(!TTalk.propertySet.contains(prpty) && TTalk.CUSTOM_NAME_KEYED.matcher(prpty).matches()){ panel.setUserProp(prpty, value); return; } //a custom property
			throw new xTalkException("Cannot set {0} on this Panel", inProperty);
		}
		if(obj instanceof OMenuItem){
			setMenuItemProperty((OMenuItem)obj, prpty, value);
			return;
		}
		if(obj instanceof OXWindow){ //68K外部ウィンドウ: 外部コマンドに xSetPropEvt を送る
			((OXWindow)obj).setProperty(inProperty, value);
			return;
		}
		if(obj instanceof OStack && prpty.equals("usermodify")){
			//set the userModify of this stack to … (Referenceの例) はグローバルプロパティと同じ
			SetProperty(null, inProperty, value);
			return;
		}
		if(UiHost.get().paletteWindowProperty(obj, inProperty, value, prpty)) return;
		if(UiHost.get().movieWindowProperty(obj, inProperty, value, prpty)) return;
		if(obj instanceof OWindow && prpty.equals("zoomed")){
			//the zoomed of the card window: カードウィンドウは常にカードの大きさなので何もしない
			propertyBoolean("zoomed", value);
			return;
		}
		if(obj instanceof OPattern){
			setPatternProperty((OPattern)obj, prpty, value);
			return;
		}
		OButton btn=null;
		OField fld=null;
		OCard cd=null;
		/*OBackground bg=null;
		OStack stk=null;*/

		if(obj==null){
			setHyperCardProperty(inProperty, value, prpty);
			return;
		}
		
		if(0==obj.objectType.compareTo("button"))
			btn=(OButton)obj;
		if(0==obj.objectType.compareTo("field"))
			fld=(OField)obj;
		if(0==obj.objectType.compareTo("card"))
			cd=(OCard)obj;
		/*if(0==obj.objectType.compareTo("background"))
			bg=(OBackground)obj;
		if(0==obj.objectType.compareTo("stack"))
			stk=(OStack)obj;*/
		
		if(0==prpty.compareTo("autohilite")){
			if(btn==null && fld!=null && fromOpenXTalk(obj)) return; //OpenXTalk: a field's autoHilite (its whole-line highlight) is not drawn here
			if(btn==null) throw new xTalkException("autoHilite can only be set on buttons");
			btn.setAutoHilite(propertyBoolean("autoHilite", value));
		}
		else if(0==prpty.compareTo("autoselect")){
			if(fld==null) throw new xTalkException("autoSelect can only be set on fields");
			fld.autoSelect = propertyBoolean("autoSelect", value);
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("autotab")){
			if(fld==null) throw new xTalkException("autoTab can only be set on fields");
			fld.autoTab = propertyBoolean("autoTab", value);
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("dontwrap")){
			if(fld==null) throw new xTalkException("dontWrap can only be set on fields");
			fld.dontWrap = propertyBoolean("dontWrap", value);
			fld.showLineWrap(!fld.dontWrap);
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("fixedlineheight")){
			if(fld==null) throw new xTalkException("fixedLineHeight can only be set on fields");
			fld.fixedLineHeight = propertyBoolean("fixedLineHeight", value);
			if(fld.hasView()) fld.view().repaint();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("multiple") || 0==prpty.compareTo("multiplelines")){
			if(fld==null) throw new xTalkException("multipleLines can only be set on fields");
			fld.multipleLines = propertyBoolean("multipleLines", value);
			fld.refreshTable();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("sharedtext")){
			if(fld==null) throw new xTalkException("sharedText can only be set on background fields");
			if(fld.parent==null || !fld.parent.objectType.equals("background")) return; //a card field: nothing, no error (HC J-2.3)
			fld.sharedText = propertyBoolean("sharedText", value);
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("tablestyle") || 0==prpty.compareTo("outlinestyle")){
			//表とアウトラインはどちらか一方(片方をtrueにするともう一方はfalse)
			if(fld==null) throw new xTalkException("{0} can only be set on fields", inProperty);
			boolean on = propertyBoolean(inProperty, value);
			boolean table = 0==prpty.compareTo("tablestyle") ? on : on ? false : fld.tableStyle;
			boolean outline = 0==prpty.compareTo("outlinestyle") ? on : on ? false : fld.outlineStyle;
			if(table!=fld.tableStyle || outline!=fld.outlineStyle){
				fld.tableStyle = table;
				fld.outlineStyle = outline;
				fld.selectedRows = new int[0];
				fld.selectedColumn = 0;
				fld.selectedPath = "";
				fld.rebuildComponent();
			}
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("outlinelevel")){
			if(fld==null) throw new xTalkException("outlineLevel can only be set on fields");
			int level = propertyInteger("outlineLevel", value);
			if(level<0) throw new xTalkException("outlineLevel must be at least 0");
			fld.outlineLevel = level;
			UiHost.get().expandOutline(fld);
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("selectedpath")){
			if(fld==null || !fld.outlineStyle) throw new xTalkException("selectedPath can only be set on outline (outlineStyle) fields");
			String path = value==null ? "" : value.trim();
			if(!path.isEmpty()){
				FieldOutlineData.Tree tree = FieldOutlineData.parse(fld.getText());
				if(!tree.json) throw new xTalkException("selectedPath is for JSON outlines (use selectedLine for indented outlines)");
				if(tree.find(path)==null) throw new xTalkException("No such item: {0}", path);
			}
			fld.setSelectedPath(path);
		}
		else if(0==prpty.compareTo("sortable") || 0==prpty.compareTo("gridlines")){
			if(fld==null) throw new xTalkException("{0} can only be set on fields", inProperty);
			boolean on = propertyBoolean(inProperty, value);
			if(0==prpty.compareTo("sortable")) fld.sortable = on; else fld.gridLines = on;
			fld.refreshTable();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("columnwidths")){
			if(fld==null) throw new xTalkException("columnWidths can only be set on fields");
			fld.columnWidths = FieldTableData.normalizeWidths(value);
			fld.refreshTable();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("columnnames")){
			if(fld==null) throw new xTalkException("columnNames can only be set on fields");
			fld.columnNames = value==null ? "" : value;
			fld.refreshTable();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("selectedline") || 0==prpty.compareTo("selectedlines")){
			//表の行の選択: "3" / "2,5,7" / "2 to 4" / "line 2 to 4 of …" / empty
			if(fld==null || !(fld.tableStyle || fld.outlineStyle)) throw new xTalkException("{0} can only be set on table (tableStyle) or outline (outlineStyle) fields", inProperty);
			int[] rows = parseRowList(value, FieldTableData.parseRows(fld.getText()).size());
			if(fld.outlineStyle && !fld.multipleLines && rows.length>1) rows = new int[]{rows[0]};
			fld.setSelectedRows(rows);
		}
		else if(0==prpty.compareTo("selectedcolumn")){
			if(fld==null || !fld.tableStyle) throw new xTalkException("selectedColumn can only be set on table (tableStyle) fields");
			int column = value==null || value.trim().isEmpty() ? 0 : propertyInteger("selectedColumn", value);
			if(column<0) throw new xTalkException("selectedColumn requires a column number of at least 1");
			fld.selectedColumn = column;
			fld.setSelectedRows(fld.selectedRows);
			fld.selectedColumn = column;
		}
		else if(0==prpty.compareTo("showlines")){
			if(fld==null) throw new xTalkException("showLines can only be set on fields");
			fld.showLines = propertyBoolean("showLines", value);
			//lines shown fix the line height: HyperCard J-2.3 turns fixedLineHeight on with showLines, and turning showLines off
			//leaves it on (measured Dec 13 2026; the probe's Scratch field then had 13-pixel rows in A List Click)
			if(fld.showLines) fld.fixedLineHeight = true;
			if(fld.hasView()) fld.view().repaint();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("widemargins")){
			if(fld==null) throw new xTalkException("wideMargins can only be set on fields");
			fld.setWideMargins(propertyBoolean("wideMargins", value));
		}
		else if(0==prpty.compareTo("locktext")){
			if(fld==null) throw new xTalkException("lockText can only be set on fields");
			fld.enabled = propertyBoolean("lockText", value);
			fld.updateTextEditable();
			((OCardBase)fld.parent).changed = true;
		}
		else if(0==prpty.compareTo("partnumber")){
			if((btn==null && fld==null) || !(obj.parent instanceof OCardBase)) throw new xTalkException("partNumber can only be set on buttons and fields");
			int n = propertyInteger("partNumber", value);
			OCardBase owner = (OCardBase)obj.parent;
			if(owner.setPartNumber(obj, n) && UiHost.get().hasCardPane() && !owner.restackComponents())
				OCard.reloadCurrentCard();
		}
		else if(0==prpty.compareTo("number")){
			throw new xTalkException("Cannot change number (use partNumber)");
		}
		else if(0==prpty.compareTo("sharedhilite")){
			if(btn==null || btn.parent==null || !btn.parent.objectType.equals("background"))
				throw new xTalkException("sharedHilite can only be set on background buttons");
			btn.sharedHilite = propertyBoolean("sharedHilite", value);
			((OCardBase)btn.parent).changed = true;
		}
		else if(0==prpty.compareTo("label") && btn!=null){
			btn.setLabel(value);
		}
		else if(0==prpty.compareTo("showname")){
			if(btn==null) throw new xTalkException("showName can only be set on buttons");
			btn.setShowName(propertyBoolean("showName", value));
		}
		else if(0==prpty.compareTo("family")){
			if(btn==null) throw new xTalkException("family can only be set on buttons");
			int family = propertyInteger("family", value);
			if(family<0 || family>16) throw new xTalkException("family must be between 0 and 16");
			btn.group = family;
			((OCardBase)btn.parent).changed = true;
		}
		else if(0==prpty.compareTo("titlewidth")){
			if(btn==null) throw new xTalkException("titleWidth can only be set on buttons");
			btn.titleWidth = propertyInteger("titleWidth", value);
			//popup(style==8)でshowNameがオンのときは、titleWidthが名前表示欄の
			//幅として実際に画面へ反映されるので、即座に描き直す。
			UiHost.get().popupBoundsView(obj, inProperty, value, btn);
			((OCardBase)btn.parent).changed = true;
		}
		else if(0==prpty.compareTo("textalign")){
			int align = textAlignValue(value);
			if(btn!=null) btn.textAlign = align;
			else if(fld!=null){ fld.textAlign = align; fld.refreshTable(); }
			else throw new xTalkException("textAlign can only be set on buttons or fields");
			((OCardBase)obj.parent).changed = true;
		}
		else if(0==prpty.compareTo("textfont")){
			if(btn!=null) btn.setTextFont(value);
			else if(fld!=null){ fld.setTextFont(value); fld.clearRunAttribute("font"); }
			else throw new xTalkException("textFont can only be set on buttons or fields");
		}
		else if(0==prpty.compareTo("textheight")){
			int height = propertyInteger("textHeight", value);
			if(btn!=null){ btn.textHeight = height; ((OCardBase)btn.parent).changed = true; }
			else if(fld!=null) fld.setTextHeight(height);
			else throw new xTalkException("textHeight can only be set on buttons or fields");
		}
		else if(0==prpty.compareTo("textsize")){
			int size = propertyInteger("textSize", value);
			if(size<1) size = 1;//HyperCard J-2.3: 0 (or empty) gives the textSize 1, no error
			//Swing側のフォントは物理サイズ(2倍表示モードではscale倍)で指定する
			if(btn!=null){
				btn.textSize = size;
				UiHost.get().buttonFontSizeView(obj, inProperty, value, btn, size);
				((OCardBase)btn.parent).changed = true;
			}
			else if(fld!=null){
				fld.textSize = size;
				fld.textHeight = size + size/3; //HyperCard: textHeightは新しいサイズの既定値に戻る
				UiHost.get().showFieldFont(fld, fld.textFont, fld.textStyle & 0x03, size*Host.get().scale());
				fld.clearRunAttribute("size");
				fld.refreshTable();
				((OCardBase)fld.parent).changed = true;
			}
			else if((obj instanceof OStack || obj instanceof OCard || obj instanceof OBackground) && fromOpenXTalk(obj)){} //OpenXTalk: the default for its controls, kept by their own sizes here
			else throw new xTalkException("textSize can only be set on buttons or fields");
		}
		else if(0==prpty.compareTo("textstyle")){
			int style = textStyleValue(value);
			if(btn!=null){
				btn.textStyle = style;
				UiHost.get().buttonFontStyleView(obj, inProperty, value, btn, style);
			}
			else if(fld!=null){
				fld.textStyle = style;
				UiHost.get().showFieldFont(fld, fld.textFont, style & 0x03, fld.textSize*Host.get().scale());
				fld.clearRunAttribute("style");
				fld.refreshTable();
			}
			else throw new xTalkException("textStyle can only be set on buttons or fields");
			((OCardBase)obj.parent).changed = true;
		}
		else if(0==prpty.compareTo("dontsearch")){
			boolean flag = propertyBoolean("dontSearch", value);
			if(fld!=null){ fld.dontSearch = flag; ((OCardBase)fld.parent).changed = true; }
			else if(obj instanceof OCard){ ((OCard)obj).dontSearch = flag; ((OCard)obj).changed = true; }
			else if(obj instanceof OBackground){ ((OBackground)obj).dontSearch = flag; ((OBackground)obj).changed = true; }
			else throw new xTalkException("dontSearch can only be set on cards, backgrounds or fields");
		}
		else if(0==prpty.compareTo("marked")){
			if(!(obj instanceof OCard)) throw new xTalkException("marked can only be set on cards");
			((OCard)obj).marked = propertyBoolean("marked", value);
			((OCard)obj).changed = true;
		}
		else if(0==prpty.compareTo("botright") || 0==prpty.compareTo("bottomright")){
			String[] point = value.split(",");
			if(point.length!=2) throw new xTalkException("bottomRight requires coordinates");
			int right = propertyInteger("bottomRight", point[0]);
			int bottom = propertyInteger("bottomRight", point[1]);
			if(btn!=null) btn.setTopLeft(right-btn.getWidth(), bottom-btn.getHeight());
			else if(fld!=null) fld.setTopLeft(right-fld.getWidth(), bottom-fld.getHeight());
			else if("window".equals(obj.objectType) || "msg".equals(obj.objectType)){
				//set the bottomright of window nomeimmagine to 508,338 (Veglia's picture windows): the window keeps its size
				String[] rect = getProperty("rect", obj, null, null).split(",");
				if(rect.length!=4) throw new xTalkException("Cannot set bottomRight on this object");
				int width = propertyInteger("bottomRight", rect[2].trim())-propertyInteger("bottomRight", rect[0].trim());
				int height = propertyInteger("bottomRight", rect[3].trim())-propertyInteger("bottomRight", rect[1].trim());
				SetProperty(obj, "topleft", (right-width)+","+(bottom-height));
			}
			else throw new xTalkException("Cannot set bottomRight on this object");
		}
		else if(0==prpty.compareTo("icon")){
			if(btn==null) throw new xTalkException("Icons can only be set on buttons");
			int iconId;
			if(value.trim().isEmpty()){
				//HyperCard互換: "set icon of btn to empty" はアイコンなし(0)にする。実機(HyperCard J-2.3)で
				//ハンドラ内から実行すると the icon は 0 になりエラーも出ない(メッセージボックスからだと
				//"Can't understand arguments"になる)。表示中の部品を消す処理などで使われる。
				iconId = 0;
			}
			else try{
				iconId = TTalk.wholeNumber(value); //"1.00" under numberFormat "0.00" is icon 1
			}catch(NumberFormatException err){
				//IDでなければアイコン名。名前でも見つからなければHyperZebra拡張の
				//絶対URI(画像ファイル)として扱う。相対URIはtoURL()できず表示も
				//されないので、以下の「存在しないアイコン」扱いに落とす。
				Rsrc rsrc = btn.parent instanceof OCardBase && ((OCardBase)btn.parent).stack!=null ? ((OCardBase)btn.parent).stack.rsrc : HZ.stack().rsrc;
				iconId = rsrc.getRsrcIdAll(value,"ICON");
				if(iconId==0){
					try {
						URI uri = new URI(value);
						if(uri.isAbsolute()){
							btn.setIconURI(uri);
							return;
						}
					} catch (URISyntaxException e) {
					}
					iconId = Integer.MIN_VALUE;
				}
			}
			//HyperCard互換: 存在しないアイコンを指定した場合、メッセージボックス
			//から直接実行したときだけエラーになり、ハンドラ内からの実行では
			//エラーを出さずにボタンのアイコンも変更しない。
			if(!btn.iconExists(iconId)){
				if(ScriptDebugger.depth()==0) throw new xTalkException("No such icon");
				return;
			}
			if(iconId==btn.icon && btn.iconURI==null) StackSpeed.unchanged(); //HyperCard draws nothing for the icon it has (speed limit)
			btn.setIcon(iconId);
		}
		else if(0==prpty.compareTo("visible")){
			if(btn!=null || fld!=null){
				boolean visible = propertyBoolean("visible", value);
				if(!visible && fld!=null && fld==TTalk.openField) TTalk.closeOpenField(true, true); //hide closes it (HC J-2.3)
				final OButton b = btn; final OField f = fld;
				showOrHidePart(btn!=null ? btn : fld, () -> { if(b!=null) b.setVisible(visible); else f.setVisible(visible); });
			}
			else if(0==obj.objectType.compareTo("titlebar")){
				//PCARD.pc.setVisible(false);
				//PCARD.pc.setUndecorated(!value.equalsIgnoreCase("true"));
				//PCARD.pc.setVisible(true);
			}
			else if(0==obj.objectType.compareTo("menubar")){
				/*GraphicsEnvironment ge = GraphicsEnvironment.getLocalGraphicsEnvironment();
				GraphicsDevice device = ge.getDefaultScreenDevice();  // GraphicsDeviceの取得

		        if (device.isFullScreenSupported()) {
			        // フルスクリーン化！
			        device.setFullScreenWindow(PCARD.pc);
		        }*/
				
				//これではメニューを消せないので、メニューがないウィンドウを作ってそちらに移動とか？Macでは無意味だが。
				/*if(value.equalsIgnoreCase("true")){
					PCARD.pc.setJMenuBar(MenuNodes.get().cardMenuBar());
				}else{
					PCARD.pc.setJMenuBar(new MMenuBar());
				}*/
			}
			else if(UiHost.get().windowsSetVisible(obj, inProperty, value, prpty)){}
			else if(0==obj.objectType.compareTo("picture")){
				obj.setVisible(value.equalsIgnoreCase("true"));
			}
			else if(UiHost.get().windowSetVisible(obj, inProperty, value, prpty)){}
			else throw new xTalkException("Cannot set visible on this object");
		}
		else if(0==prpty.compareTo("enabled")){
			if(btn!=null){
				btn.setEnabled(propertyBoolean("enabled", value));
			}
			else if(fld!=null){
				throw new xTalkException("Cannot set enabled on a field (use lockText)");
			}
			else if(obj instanceof OMenu){
				//(以前は value をメニュー名として渡していたため何も変わらなかった)
				((OMenu)obj).menu.setEnabled(propertyBoolean("enabled", value));
				MenuNodes.get().menuBarChanged();
			}
			else throw new xTalkException("Cannot set enabled on this object");
		}
		else {
			SetProperty2(obj, inProperty, value, prpty, btn, fld, cd);
			return;
		}
	}

	//HyperCard自身のプロパティ(SetPropertyが大きすぎてJITコンパイルされないので分けてある)
	private static void setHyperCardProperty(String inProperty, String value, String prpty)
	throws xTalkException
	{
			//HyperCardのプロパティ
			if(UiHost.get().textSettingsSetters(inProperty, value, prpty)){}
			else if(0==prpty.compareTo("textheight")){
				//the line height of painted text (Graph Maker: set textHeight to fontSize); kept for the text tool's lines
				compatibilityProperties.put("textheight", Integer.toString(propertyInteger("textHeight", value.trim())));
			}
			else if(0==prpty.compareTo("defaultstack")){
				//OpenXTalk: the stack the script talks to; HyperZebra has one open stack, so naming another is an error
				if(HZ.stack()!=null && !value.trim().isEmpty() && !isDefaultStackName(HZ.stack(), value.trim()))
					throw new xTalkException("No such stack: {0}", value);
			}
			else if(0==prpty.compareTo("itemdelimiter")){
				if(value.length()==1) {
					TTalk.itemDelimiter = value;
				}
				else if(value.length()==0) {
					TTalk.itemDelimiter = ",";
				}
				else {
					throw new xTalkException("itemDelimiter requires a single character");
				}
			}
			else if(0==prpty.compareTo("columndelimiter") || 0==prpty.compareTo("rowdelimiter")){
				//the table chunks' delimiters (TalkTable): any text, several characters too; empty gives back a tab / a return
				if(prpty.equals("columndelimiter")) TalkTable.columnDelimiter = value.isEmpty() ? TalkTable.DEFAULT_COLUMN_DELIMITER : value;
				else TalkTable.rowDelimiter = value.isEmpty() ? TalkTable.DEFAULT_ROW_DELIMITER : value;
			}
			else if(0==prpty.compareTo("numberformat")){
				if(value.length()==0){
					throw new xTalkException("numberFormat requires a format");
				}
				//only the format characters count: HC J-2.3 reads "0.00 ", "$0.00" and "0.##"&return as 0.00 / 0.## (measured;
				//Numerical Methods sets its format from a field line with the return, and every number got a return)
				String pattern = value.replaceAll("[^0#.]", "");
				if(pattern.isEmpty()) pattern = value;
				try{
					TTalk.numFormat = TTalk.newNumberFormat(pattern);
					TTalk.numberFormatPattern = pattern;
				}catch(IllegalArgumentException err){
					throw new xTalkException("Invalid numberFormat");
				}
			}
			else if(0==prpty.compareTo("userlevel")){
				//HyperCard J-2.3: an integer is brought into 1..5 (0 and empty give 1, 9 gives 5); "abc" or 2.7 are errors.
				//TK HTML Edit's closeStack sets it to a global that its openStack never filled. "5.00" (a variable holding 5
				//under set numberFormat to "0.00") is 5, as beep's count
				int level;
				String v = value.trim();
				if(v.isEmpty()) level = 0;
				else{
					try{
						level = TTalk.wholeNumber(v.startsWith("+") ? v.substring(1) : v);
					}catch(NumberFormatException err){
						throw new xTalkException("userLevel requires an integer from 1 to 5");
					}
				}
				level = Math.max(1, Math.min(5, level));
				HZ.userLevel = level;
				//スタックの「ユーザーレベルの制限」より上にはならない(StackProtection.effectiveUserLevel)
				UiHost.get().enforceUserLevel();
			}
			else if(0==prpty.compareTo("usermodify")){
				//true/false のみ。userModify はスタックを移動すると false に戻る(resetStackProperties)
				compatibilityProperties.put(prpty, Boolean.toString(propertyBoolean(inProperty, value)));
			}
			else if(UiHost.get().cursorSetters(inProperty, value, prpty)){}
			else if(0==prpty.compareTo("lockscreen")){
				if(value.equalsIgnoreCase("true")){
					TTalk.doScriptforMenu("lock screen");
				}else if(value.equalsIgnoreCase("false")){
					TTalk.doScriptforMenu("unlock screen");
				}
			}
			else if(0==prpty.compareTo("language")){
				//set language to oldLanguage (HyperBib の cleanExit): スクリプトの翻訳言語。HyperZebra は表示言語を変えないので受け付けるだけ
			}
			else if(0==prpty.compareTo("lockrecent")){
				if(value.equalsIgnoreCase("true")){
					
				}else if(value.equalsIgnoreCase("false")){
					
				}
				compatibilityProperties.put("lockrecent", Boolean.toString(propertyBoolean("lockRecent", value)));
			}
			else if(0==prpty.compareTo("lockmessages")){
				if(value.equalsIgnoreCase("true")){
					TTalk.doScriptforMenu("lock messages");
				}else if(value.equalsIgnoreCase("false")){
					TTalk.doScriptforMenu("unlock messages");
				}
			}
			else if(0==prpty.compareTo("lockerrordialogs")){
				if(value.equalsIgnoreCase("true")){
					TTalk.lockErrorDialogs = true;
				}else if(value.equalsIgnoreCase("false")){
					TTalk.lockErrorDialogs = false;
				}
				else throw new xTalkException("A boolean is required here");
			}
			else if(0==prpty.compareTo("dragspeed")){
				TTalk.dragspeed = propertyInteger("dragSpeed", value.trim());
			}
			else if(prpty.equals("playloudness")){
				HzSound.playLoudness = Math.max(0, Math.min(100, propertyInteger("playLoudness", value.trim())));
			}
			else if((prpty.equals("screenfilter") || prpty.equals("screenoverlay")) && checkPixels()){} //(Pixel Editing: then below)
			else if(UiHost.get().paintSetters(inProperty, value, prpty)){}
			else if(0==prpty.compareTo("textalign")){
				compatibilityProperties.put("textalign", textAlignName(textAlignValue(value)));
			}
			else if(prpty.equals("printtextsize") || prpty.equals("printtextheight")){
				int v = propertyInteger(prpty, value);
				if(v<1) throw new xTalkException("{0} requires a positive integer", inProperty);
				compatibilityProperties.put(prpty, Integer.toString(v));
			}
			else if(prpty.equals("printtextalign")){
				compatibilityProperties.put(prpty, textAlignName(textAlignValue(value)));
			}
			else if(prpty.equals("printmargins")){
				String[] parts = value.split(",");
				if(parts.length!=4) throw new xTalkException("printMargins requires four integers (left,top,right,bottom)");
				StringBuilder sb = new StringBuilder();
				for(int i=0; i<4; i++){
					int v = propertyInteger("printMargins", parts[i].trim());
					if(v<0) throw new xTalkException("printMargins requires nonnegative integers");
					if(i>0) sb.append(',');
					sb.append(v);
				}
				compatibilityProperties.put(prpty, sb.toString());
			}
			else if(prpty.equals("printtextstyle")){
				compatibilityProperties.put(prpty, textStyleName(textStyleValue(value)));
			}
			else if(prpty.equals("soundchannel") && SoundChannels.choose(value)!=null){
				compatibilityProperties.put(prpty, SoundChannels.choose(value)); //a channel with a name (SOUND-MIXER-SPEC-ja.md §3.1)
			}
			else if(prpty.equals("soundchannel")){
				int v = propertyInteger("soundChannel", value);
				//HC J-2.3 ignores a channel below 1 without an error (probe A Err SoundChannel: set to 0 leaves 1)
				if(v>=1) compatibilityProperties.put(prpty, Integer.toString(v));
			}
			else if(prpty.equals("randomseed")){
				//random() and any go by this seed from now on (HzRandom: a replayed game comes out the same)
				HzRandom.setSeed(value);
				compatibilityProperties.put(prpty, HzRandom.seedText());
			}
			else if(compatibilityProperties.containsKey(prpty)){
				compatibilityProperties.put(prpty, value);
			}
			else throw new xTalkException("Cannot interpret property {0}", prpty);
	}


	/** The numbers of a point or rectangle being set (loc, topLeft, rect): an empty item is 0 as in HyperCard J-2.3
	 *  (set the loc of btn 1 to "," -> 0,0; "60," -> 60,0; Logo 2.1 sets the turtle to empty globals before it places it).
	 *  HyperCard wants integers; fractions are kept lenient here (truncated). */
	static int[] coordinates(String value, int count, String wrongCount) throws xTalkException {
		String[] items = value.split(",", -1);
		if(items.length!=count) throw new xTalkException(wrongCount);
		int[] v = new int[count];
		for(int i=0; i<count; i++){
			String t = items[i].trim();
			if(t.isEmpty()) continue;
			try{ v[i] = (int)Double.parseDouble(t); }
			catch(NumberFormatException err){ throw new xTalkException("A number is required here"); }
		}
		return v;
	}

	private static void SetProperty2(OObject obj, String inProperty, String value, String prpty,
			OButton btn, OField fld, OCard cd)
	throws xTalkException
	{
		if(0==prpty.compareTo("hilite") || 0==prpty.compareTo("highlight") || 0==prpty.compareTo("highlite") || 0==prpty.compareTo("hilight")){
			if(btn!=null){
				btn.setHilite(propertyBoolean("hilite", value));
			}
			else if(fld!=null){
				//HyperCard Help Extras: set the hilite of bkgnd field "Index" to false - the list field's hilited line goes
				if(!propertyBoolean("hilite", value)) fld.setSelectedLine(0);
			}
			else throw new xTalkException("Cannot set hilite on this object");
		}
		else if(0==prpty.compareTo("text")){
			value = TalkCollection.display(value);
			if(btn!=null) btn.setText(value);
			else if(fld!=null){
				if(StackSpeed.limited()) StackSpeed.fieldText(value.length()); //速度制限: 当時のTextEditの組版時間
				fld.setText(value);
			}
			else if(obj.objectType.equals("menu")) {
				OMenu om = (OMenu) obj;
				om.menu.add(MMenuItem.create(value));
			}
			else throw new xTalkException("Text can only be stored in buttons and fields");
		}
		else if(0==prpty.compareTo("name")){
			if(btn!=null) btn.setName(value);
			else if(fld!=null) fld.setName(value);
			else{
				obj.name = value;
				//a card's or background's name is written with it (set the name of cd 1: nothing marked it, so it was kept only
				//when something else of the stack changed too)
				if(obj instanceof OCardBase) ((OCardBase)obj).changed = true;
			}
		}
		else if(0==prpty.compareTo("left")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setTopLeft(v, btn.getTop());
			else if(fld!=null) fld.setTopLeft(v, fld.getTop());
			else if(cd!=null) HZ.stack().setTopLeft(v, HZ.stack().getTop());
			else if(UiHost.get().windowSetLeft(obj, inProperty, value, prpty, btn, fld, cd, v)){}
			else throw new xTalkException("Cannot set left on this object");
		}
		else if(0==prpty.compareTo("top")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setTopLeft(btn.getLeft(),v);
			else if(fld!=null) fld.setTopLeft(fld.getLeft(),v);
			else if(cd!=null) HZ.stack().setTopLeft(HZ.stack().getLeft(),v);
			else if(UiHost.get().windowSetTop(obj, inProperty, value, prpty, btn, fld, cd, v)){}
			else throw new xTalkException("Cannot set top on this object");
		}
		else if(0==prpty.compareTo("right")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setTopLeft(v-btn.getWidth(), btn.getTop());
			else if(fld!=null) fld.setTopLeft(v-fld.getWidth(), fld.getTop());
			else if(cd!=null) HZ.stack().setTopLeft(v-HZ.stack().getWidth(), HZ.stack().getTop());
			else throw new xTalkException("Cannot set right on this object");
		}
		else if(0==prpty.compareTo("bottom")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setTopLeft(btn.getLeft(),v-btn.getHeight());
			else if(fld!=null) fld.setTopLeft(fld.getLeft(),v-fld.getHeight());
			else if(cd!=null) HZ.stack().setTopLeft(HZ.stack().getLeft(),v-HZ.stack().getHeight());
			else throw new xTalkException("Cannot set bottom on this object");
		}
		else if(0==prpty.compareTo("topleft")){
			int[] pt = coordinates(value, 2, "Coordinates are required here");
			int v1 = pt[0], v2 = pt[1];
			if(btn!=null) btn.setTopLeft(v1,v2);
			else if(fld!=null) fld.setTopLeft(v1,v2);
			else if(cd!=null) HZ.stack().setTopLeft(v1,v2);
			else if(UiHost.get().windowSetTopLeft(obj, inProperty, value, prpty, btn, fld, cd, v1, v2)){}
			else throw new xTalkException("Cannot set topleft on this object");
		}
		else if(0==prpty.compareTo("loc") || 0==prpty.compareTo("location")){
			if(obj instanceof OWindow && ((OWindow)obj).gpw!=null && !value.matches("\\s*[-+0-9.]+\\s*,\\s*[-+0-9.]+\\s*")){
				//a picture window's loc that is no point (HyperCard J-2.3, Gradebook's showCredits: set the loc of window
				//"credits" to card): "card" centres the window on the screen, anything else ("screen", "foo") is ignored, no error
				if(value.trim().equalsIgnoreCase("card")){
					UiHost.get().centrePictureWindow(obj, inProperty, value, prpty, btn, fld, cd);
				}
				return;
			}
			int[] pt = coordinates(value, 2, "Coordinates are required here");
			int v1 = pt[0], v2 = pt[1];
			if(obj instanceof OStack && Host.get().hasCardWindow()){
				//OpenXTalk: the loc of a stack is the centre of its window on the screen (set the loc of this stack to the screenLoc)
				java.awt.Rectangle w = toLogicalGlobal(cardWindowRect());
				setCardWindowProperty("topleft", (v1-w.width/2)+","+(v2-w.height/2));
			}
			else if(btn!=null) btn.setTopLeft(v1-btn.getWidth()/2, v2-btn.getHeight()/2);
			else if(fld!=null) fld.setTopLeft(v1-fld.getWidth()/2, v2-fld.getHeight()/2);
			else if(cd!=null) HZ.stack().setTopLeft(v1-HZ.stack().getWidth()/2, v2-HZ.stack().getHeight()/2);
			else if(UiHost.get().windowSetLoc(obj, inProperty, value, prpty, btn, fld, cd, v1, v2)){}
			/*else{
				throw new xTalkException("Cannot set loc on this object?");
			}*/
			/*else if(0==obj.objectType.compareTo("window")){
				if(((OWindow)obj).frame!=null){
					((OWindow)obj).frame.setBounds(windowOrigin().x+v1-((OWindow)obj).frame.getWidth()/2, windowOrigin().y+v2-((OWindow)obj).frame.getHeight()/2, ((OWindow)obj).frame.getWidth(), ((OWindow)obj).frame.getHeight());
				}
				else if(((OWindow)obj).gpw!=null){
					((OWindow)obj).gpw.setBounds(windowOrigin().x+v1-((OWindow)obj).gpw.getWidth()/2, windowOrigin().y+v2-((OWindow)obj).gpw.getHeight()/2, ((OWindow)obj).gpw.getWidth(), ((OWindow)obj).gpw.getHeight());
				}
				else{
					throw new xTalkException("Cannot set loc on this object?");
				}
			}
			else if(0==obj.objectType.compareTo("msg")){
				if(UiHost.get().msgExists()){
					GMsg.msg.setBounds(windowOrigin().x+v1-GMsg.msg.getWidth()/2, windowOrigin().y+v2-GMsg.msg.getHeight()/2, GMsg.msg.getWidth(), GMsg.msg.getHeight());
				}
			}*/
			else throw new xTalkException("Cannot set loc on this object");
		}
		else if(0==prpty.compareTo("rect") || 0==prpty.compareTo("rectangle")){
			int[] r = coordinates(value, 4, "A rectangle is required here");
			int v1 = r[0], v2 = r[1], v3 = r[2], v4 = r[3];
			if(btn!=null) btn.setRect(v1,v2,v3,v4);
			else if(fld!=null) fld.setRect(v1,v2,v3,v4);
			else if(cd!=null) HZ.stack().setRect(v1,v2,v3,v4);
			else if(UiHost.get().windowSetRect(obj, inProperty, value, prpty, btn, fld, cd, v1, v2, v3, v4)){}
			else throw new xTalkException("Cannot set rect on this object");
		}
		else if(0==prpty.compareTo("width")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setRect(btn.getLeft()+btn.getWidth()/2-v/2,btn.getTop(),btn.getLeft()+btn.getWidth()/2+(v+1)/2,btn.getTop()+btn.getHeight());
			else if(fld!=null) fld.setRect(fld.getLeft()+fld.getWidth()/2-v/2,fld.getTop(),fld.getLeft()+fld.getWidth()/2+(v+1)/2,fld.getTop()+fld.getHeight());
			else if(cd!=null) HZ.stack().setRect(HZ.stack().getLeft()+HZ.stack().getWidth()/2-v/2,HZ.stack().getTop(),HZ.stack().getLeft()+HZ.stack().getWidth()/2+(v+1)/2,HZ.stack().getTop()+HZ.stack().getHeight());
		}
		else if(0==prpty.compareTo("height")){
			int v;
			try{
				double d = Double.valueOf(value);
				v = (int)d;
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(btn!=null) btn.setRect(btn.getLeft(),btn.getTop()+btn.getHeight()/2-v/2,btn.getLeft()+btn.getWidth(),btn.getTop()+btn.getHeight()/2+(v+1)/2);
			else if(fld!=null) fld.setRect(fld.getLeft(),fld.getTop()+fld.getHeight()/2-v/2,fld.getLeft()+fld.getWidth(),fld.getTop()+fld.getHeight()/2+(v+1)/2);
			else if(cd!=null) HZ.stack().setRect(HZ.stack().getLeft(),HZ.stack().getTop()+HZ.stack().getHeight()/2-v/2,HZ.stack().getLeft()+HZ.stack().getWidth(),HZ.stack().getTop()+HZ.stack().getHeight()/2+(v+1)/2);
		}
		else if(0==prpty.compareTo("zoomed")){
			if(UiHost.get().windowSetZoomed(obj, inProperty, value, prpty, btn, fld, cd)){}
			else throw new xTalkException("Cannot set zoomed on this object");
		}
		else if(0==prpty.compareTo("assetcredits") && obj instanceof OStack){
			throw new xTalkException("{0} cannot be set","assetCredits");
		}
		else if(0==prpty.compareTo("cantpeek")){
			if(obj!=null&&obj.objectType.equals("stack")){
				((OStack)obj).cantPeek = propertyBoolean("cantPeek", value);
				((OStack)obj).changed = true;
			}
			else throw new xTalkException("cantpeek can only be set on stacks");
		}
		else if(0==prpty.compareTo("cantabort")){
			if(obj!=null&&obj.objectType.equals("stack")){
				((OStack)obj).cantAbort = propertyBoolean("cantAbort", value);
				((OStack)obj).changed = true;
			}
			else throw new xTalkException("cantabort can only be set on stacks");
		}
		else if(0==prpty.compareTo("cantdelete")){
			boolean flag = propertyBoolean("cantDelete", value);
			if(obj instanceof OStack){ ((OStack)obj).cantDelete = flag; ((OStack)obj).changed = true; }
			else if(obj instanceof OCard){ ((OCard)obj).cantDelete = flag; ((OCard)obj).changed = true; }
			else if(obj instanceof OBackground){ ((OBackground)obj).cantDelete = flag; ((OBackground)obj).changed = true; }
			else throw new xTalkException("cantDelete can only be set on stacks, cards and backgrounds");
		}
		else if(0==prpty.compareTo("cantmodify")){
			if(obj instanceof OStack){
				((OStack)obj).changed = true;
				UiHost.get().saveLockNow(obj, inProperty, value, prpty, btn, fld, cd);
				boolean was = ((OStack)obj).cantModify;
				((OStack)obj).cantModify = propertyBoolean("cantModify", value);
				//the menus follow the lock: New Card, Delete Card and New Background are off on a locked stack (OStack.lockedCardCommand)
				if(was != ((OStack)obj).cantModify && obj == HZ.stack()) UiHost.get().enforceUserLevel();
				//locked now (openStack's set cantModify): the card shown is put back from here on when it is left
				if(!was && ((OStack)obj).cantModify) ((OStack)obj).beginLockedVisit(((OStack)obj).curCard);
			}
			else if(obj instanceof OCard){ ((OCard)obj).cantModify = propertyBoolean("cantModify", value); ((OCard)obj).changed = true; }
			else if(obj instanceof OBackground){ ((OBackground)obj).cantModify = propertyBoolean("cantModify", value); ((OBackground)obj).changed = true; }
			else throw new xTalkException("cantModify can only be set on stacks, cards and backgrounds");
		}
		else if(0==prpty.compareTo("script")){
			if(obj!=null){
				obj.setScript(value);
			}
		}
		else if(0==prpty.compareTo("showpict")){
			if(obj!=null){
				if(obj.objectType.equals("card")||obj.objectType.equals("background")){
					boolean visible = propertyBoolean("showPict", value);
					((OCardBase)obj).showPict = visible;
					if(((OCardBase)obj).picture!=null) ((OCardBase)obj).picture.setVisible(visible);
					//((OCardBase)obj).stack.pcard.repaint();
					((OCardBase)obj).changed = true;
				}
				else throw new xTalkException("showPict can only be set on cards and backgrounds");
			}
		}

		else if(0==prpty.compareTo("audiolevel")){
			//Movie XCMDのウィンドウ用プロパティ(0-256)
			int v;
			if(value.equals("")) value="0";
			try{
				v = Integer.valueOf(value);
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(obj.objectType.equals("window") && ((OWindow)obj).movieHandle!=null) {
				UiHost.get().tQTMovieSetVolume(((OWindow)obj).movieHandle,v);
			}
			else throw new xTalkException("Cannot set audiolevel on {0}", obj.getShortName());
		}
		else if(0==prpty.compareTo("timeformat")){
			//Movie XCMDのウィンドウ用プロパティ
		}
		else {
			SetProperty3(obj, inProperty, value, prpty, btn, fld, cd);
			return;
		}
	}

	private static void SetProperty3(OObject obj, String inProperty, String value, String prpty,
			OButton btn, OField fld, OCard cd)
	throws xTalkException
	{
		if(0==prpty.compareTo("currtime")){
			//Movie XCMDのウィンドウ用プロパティ
			int v;
			if(value.equals("")) value="0";
			try{
				v = Integer.valueOf(value);
			}catch(Exception err){
				throw new xTalkException("A number is required here");
			}
			if(obj.objectType.equals("window") && ((OWindow)obj).movieHandle!=null) {
				UiHost.get().tQTMovieSetCurrentTime(((OWindow)obj).movieHandle,v);
			}
			else throw new xTalkException("Cannot set currTime on {0}", obj.getShortName());
		}
		else if(0==prpty.compareTo("scroll")){
			if(fld!=null && fld.style==5) {
				int v;
				try{
					double d = Double.valueOf(value);
					v = (int)d;
				}catch(Exception err){
					throw new xTalkException("A number is required here");
				}
				fld.setScroll(v);
			}
			else if(fld!=null) throw new xTalkException("Not a scrolling field."); //HyperCard J-2.3 probe Arc28 Err Scroll
			else if(cd!=null) {
				int v1, v2;
				String[] strAry = value.split(",");
				if(strAry.length!=2){
					throw new xTalkException("Coordinates are required here");
				}
				try{
					double d = Double.valueOf(strAry[0]);
					v1 = (int)d;
					d = Double.valueOf(strAry[1]);
					v2 = (int)d;
				}catch(Exception err){
					throw new xTalkException("A number is required here");
				}
				HZ.stack().setScroll(v1,v2);
			}
			else if(obj==OWindow.cdwindow) {
				//set the scroll of cd window to x*208+3,0 (RDS experiments): the part of the card the window shows
				String[] strAry = value.split(",");
				if(strAry.length!=2) throw new xTalkException("Coordinates are required here");
				int v1, v2;
				try{
					v1 = (int)Double.parseDouble(strAry[0].trim());
					v2 = (int)Double.parseDouble(strAry[1].trim());
				}catch(NumberFormatException err){
					throw new xTalkException("A number is required here");
				}
				//HyperCard 2.4: kept within the card at the window's size when set, and horizontally a multiple of 16
				//(100,50 -> 96,50; a full-size window stays at 0,0)
				java.awt.Rectangle view = cardWindowRect();
				int maxX = Math.max(0, HZ.stack().width-Host.get().toLogical(view.width));
				int maxY = Math.max(0, HZ.stack().height-Host.get().toLogical(view.height));
				HZ.stack().setScroll(Math.max(0, Math.min(v1, maxX))/16*16, Math.max(0, Math.min(v2, maxY)));
			}
			else if(obj!=null && obj.objectType.equals("window") && (((OWindow)obj).gpw!=null || ((OWindow)obj).pict!=null)) {
				int v1, v2;
				String[] strAry = value.split(",");
				if(strAry.length!=2){
					throw new xTalkException("Coordinates are required here");
				}
				try{
					double d = Double.valueOf(strAry[0]);
					v1 = (int)d;
					d = Double.valueOf(strAry[1]);
					v2 = (int)d;
				}catch(Exception err){
					throw new xTalkException("A number is required here");
				}
				if(((OWindow)obj).pict!=null) ((OWindow)obj).pict.setScroll(v1, v2);
				else UiHost.get().pictureSetScroll(((OWindow)obj).gpw, v1, v2);
			}
		}
		else if(0==prpty.compareTo("style")){
			if(btn!=null) {
				if(value.equalsIgnoreCase("standard")) btn.style=0;
				else if(value.equalsIgnoreCase("transparent")) btn.style=1;
				else if(value.equalsIgnoreCase("opaque")) btn.style=2;
				else if(value.equalsIgnoreCase("rectangle") || value.equalsIgnoreCase("rect")) btn.style=3; //"rect" (ハノイの塔)
				else if(value.equalsIgnoreCase("shadow")) btn.style=4;
				else if(value.equalsIgnoreCase("roundrect")) btn.style=5;
				else if(value.equalsIgnoreCase("default")) btn.style=6;
				else if(value.equalsIgnoreCase("oval")) btn.style=7;
				else if(value.equalsIgnoreCase("popup") || value.equalsIgnoreCase("menu")) btn.style=8; //OpenXTalk calls it menu
				else if(value.equalsIgnoreCase("checkbox")) btn.style=9;
				else if(value.equalsIgnoreCase("radio") || value.equalsIgnoreCase("radiobutton")) btn.style=10;
				else throw new xTalkException("Cannot understand this style");
				OCard.reloadCurrentCard();
			}
			else if(fld!=null) {
				//フィールドのスタイルは transparent/opaque/rectangle/shadow/scrolling (HyperCard) と table/outline
				boolean view = fld.tableStyle || fld.outlineStyle;
				if(value.equalsIgnoreCase("transparent")) fld.setStyleIndex(0);
				else if(value.equalsIgnoreCase("opaque")) fld.setStyleIndex(1);
				else if(value.equalsIgnoreCase("rectangle") || value.equalsIgnoreCase("rect")) fld.setStyleIndex(2);
				else if(value.equalsIgnoreCase("shadow")) fld.setStyleIndex(3);
				else if(value.equalsIgnoreCase("scroll") || value.equalsIgnoreCase("scrolling")) fld.setStyleIndex(4);
				else if(value.equalsIgnoreCase("table")) fld.setStyleIndex(5);
				else if(value.equalsIgnoreCase("outline")) fld.setStyleIndex(6);
				else throw new xTalkException("Cannot understand this style");
				//表・アウトラインになる/やめるときは、その部品だけを作り直す(tableStyle と同じ)
				if(view || fld.tableStyle || fld.outlineStyle) fld.rebuildComponent();
				else OCard.reloadCurrentCard();
			}
			else throw new xTalkException("Cannot set style on this object");
		}
		else if(prpty.equals("blendingmode")){
			//copy, blend (see-through by the blendingLevel), or a blend over the card: add, multiply, screen, darken, lighten,
			//difference (BlendModes)
			int v=BlendModes.settable(value);
			if(v<0) throw new xTalkException("Invalid value for property {1} of {0}", obj.getShortName(), prpty);
			if(btn!=null) btn.setBlendMode(v);
		}
		else if(prpty.equals("blendinglevel")){
			int v=0;
			v = Integer.valueOf(value);
			if(v<0 || v>100){		
				throw new xTalkException("Invalid value for property {1} of {0}", obj.getShortName(), prpty);
			}
			if(btn!=null) btn.setBlendLevel(v);
		}
		else if(prpty.equals("color")){
			Color col = colorValue("Color", value);
			if(btn!=null) btn.setColor(col);
			if(fld!=null) fld.setColor(col);
			//a field shown in a text view takes the colour there (setColor repaints it): no card reload, which a game that colours
			//its text every frame cannot afford (2D Game Frameworks: card faces, damage numbers)
			if(fld==null || !fld.hasView()) OCard.reloadCurrentCard();
		}
		else if(prpty.equals("hilitecolor")){
			if(btn==null && fld!=null && fromOpenXTalk(obj)) return; //OpenXTalk: a field's highlight colour is not drawn here
			if(btn==null){
				throw new xTalkException("Cannot understand property {1} of {0}", obj.getShortName(), prpty);
			}
			//empty (or "none") goes back to HyperCard's inversion
			if(value.trim().isEmpty() || value.trim().equalsIgnoreCase("none")){
				btn.setHiliteColor(null);
				return;
			}
			btn.setHiliteColor(colorValue("Color", value));
		}
		else if(prpty.equals("backcolor")){
			Color col = colorValue("Color", value);
			if(btn!=null) btn.setBgColor(col);
			if(fld!=null) fld.setBgColor(col);
			OCard.reloadCurrentCard();
		}
		else if(prpty.equals("dithering") && obj instanceof OWindow && ((OWindow)obj).pict!=null) propertyBoolean("dithering", value); //the browser player shows full colour
		else if(prpty.equals("dithering") && obj instanceof OWindow && ((OWindow)obj).gpw!=null){
			//picture windowのプロパティ(HyperCard 2.2: らんぱぶ, TK HTML Edit が set the dithering of window … to true)
			UiHost.get().pictureDithering(((OWindow)obj).gpw, propertyBoolean("dithering", value));
		}
		else if(prpty.equals("scale")){
			//picture windowのプロパティ
			int v=0;
			v = Integer.valueOf(value);
			float vv=1;
			switch(v){
			case -5: vv=1f/32;break;
			case -4: vv=1f/16;break;
			case -3: vv=1f/8;break;
			case -2: vv=1f/4;break;
			case -1: vv=1f/2;break;
			case 1: vv=2;break;
			case 2: vv=4;break;
			case 3: vv=8;break;
			case 4: vv=16;break;
			case 5: vv=32;break;
			}
			if(0==obj.objectType.compareTo("window")){
				if(((OWindow)obj).gpw!=null){
					UiHost.get().pictureScale(((OWindow)obj).gpw, vv);
				}
				else if(((OWindow)obj).pict!=null) ((OWindow)obj).pict.setScale(v); //the browser player's picture window: the picture at 2^v, the window's size kept
				else{
					throw new xTalkException("Cannot set scale on this object");
				}
			}
			else throw new xTalkException("Cannot set scale on this object");
		}
		else if(obj instanceof OStack || obj instanceof OCard || obj instanceof OBackground || obj instanceof OButton ||
				obj instanceof OField || obj instanceof OShape || obj instanceof OPanel){
			//not a property HyperZebra knows: a custom property of the object (OpenXTalk: set the uLevel of this stack to 3)
			if(TTalk.propertySet.contains(prpty) || prpty.equals("id") || prpty.equals("number") || !TTalk.CUSTOM_NAME_KEYED.matcher(prpty).matches()) throw new xTalkException("Cannot understand property {1} of {0}", obj.getShortName(), prpty);
			obj.setUserProp(prpty, value);
		}
		else{
			throw new xTalkException("Cannot understand property {1} of {0}", obj.getShortName(), prpty);
		}
	}

		
	public static int getVisualMode(ArrayList<String> strList, int start, int end) throws xTalkException{
		int mode=0; int to=0; int spd=3;
		int next=start;
		
		if(next>=strList.size()) return 0;
		int written = 0; //bit 24 of the result: plain/cut written out (HyperCard paces them by the speed, no effect at all does not)
		if(strList.get(next).equalsIgnoreCase("cut")) {
			mode=0; next++; written=1;
		}
		else if(strList.get(next).equalsIgnoreCase("plain")) {
			mode=0; next++; written=1;
		}
		else if(strList.get(next).equalsIgnoreCase("barn")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("door")) {
				next++;
				if(next<strList.size()&&strList.get(next).equalsIgnoreCase("open")) {
					mode=1; next++;
				}
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("close")) {
					mode=2; next++;
				}
				else throw new xTalkException("Cannot understand the visual effect");
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("dissolve")) {
			mode=3; next++; 
		}
		else if(strList.get(next).equalsIgnoreCase("venetian")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("blinds")) {
				mode=4; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("checkerboard")) {
			mode=5; next++;
		}
		else if(strList.get(next).equalsIgnoreCase("iris")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("open")) {
				mode=6; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("close")) {
				mode=7; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("scroll")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("left")) {
				mode=8; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("right")) {
				mode=9; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("up")) {
				mode=10; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("down")) {
				mode=11; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("wipe")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("left")) {
				mode=12; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("right")) {
				mode=13; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("up")) {
				mode=14; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("down")) {
				mode=15; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("zoom")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("open")) {
				mode=16; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("in")) {
				mode=17; next++; //zoom in = zoom close (HC J-2.3: the same time as zoom close, 13 ticks at normal; zoom open takes 42)
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("close")) {
				mode=17; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("out")) {
				mode=16; next++; //zoom out = zoom open
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("shrink")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("to")){
				next++;
				if(next<strList.size()&&strList.get(next).equalsIgnoreCase("top")) {
					mode=18; next++;
				}
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("bottom")) {
					mode=19; next++;
				}
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("center")) {
					mode=20; next++;
				}
				else throw new xTalkException("Cannot understand the visual effect");
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("stretch")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("from")){
				next++;
				if(next<strList.size()&&strList.get(next).equalsIgnoreCase("top")) {
					mode=21; next++;
				}
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("bottom")) {
					mode=22; next++;
				}
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("center")) {
					mode=23; next++;
				}
				else throw new xTalkException("Cannot understand the visual effect");
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("push")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("left")) {
				mode=24; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("right")) {
				mode=25; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("up")) {
				mode=26; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("down")) {
				mode=27; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		//HyperZebra の追加効果(After Effects 風のトランジション): fade / cross dissolve / cross fade / mosaic / pixelate /
		//blur / block dissolve / radial wipe / clock wipe / circle open|close / cross zoom / page turn|curl [left|right]
		else if(strList.get(next).equalsIgnoreCase("fade") || strList.get(next).equalsIgnoreCase("crossfade")) {
			mode=HzModernEffects.FADE; next++;
		}
		else if(strList.get(next).equalsIgnoreCase("cross")) {
			next++;
			String w = next<strList.size() ? strList.get(next) : "";
			if(w.equalsIgnoreCase("dissolve") || w.equalsIgnoreCase("fade")) mode=HzModernEffects.FADE;
			else if(w.equalsIgnoreCase("zoom")) mode=HzModernEffects.CROSS_ZOOM;
			else throw new xTalkException("Cannot understand the visual effect");
			next++;
		}
		else if(strList.get(next).equalsIgnoreCase("mosaic") || strList.get(next).equalsIgnoreCase("pixelate")) {
			mode=HzModernEffects.MOSAIC; next++;
		}
		else if(strList.get(next).equalsIgnoreCase("blur")) {
			mode=HzModernEffects.BLUR; next++;
		}
		else if(strList.get(next).equalsIgnoreCase("block")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("dissolve")) {
				mode=HzModernEffects.BLOCK_DISSOLVE; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("radial") || strList.get(next).equalsIgnoreCase("clock")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("wipe")) {
				mode=HzModernEffects.RADIAL_WIPE; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("circle")) {
			next++;
			if(next<strList.size()&&strList.get(next).equalsIgnoreCase("open")) {
				mode=HzModernEffects.CIRCLE_OPEN; next++;
			}
			else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("close")) {
				mode=HzModernEffects.CIRCLE_CLOSE; next++;
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		else if(strList.get(next).equalsIgnoreCase("page")) {
			next++;
			if(next<strList.size()&&(strList.get(next).equalsIgnoreCase("turn") || strList.get(next).equalsIgnoreCase("curl"))) {
				mode=HzModernEffects.PAGE_TURN_LEFT; next++;
				if(next<strList.size()&&strList.get(next).equalsIgnoreCase("left")) next++;
				else if(next<strList.size()&&strList.get(next).equalsIgnoreCase("right")) { mode=HzModernEffects.PAGE_TURN_RIGHT; next++; }
			}
			else throw new xTalkException("Cannot understand the visual effect");
		}
		
		//正式な順序は effect [speed] [to image] だが、to image が先でも受け付ける。
		//speed: fast / slow / slowly / very fast / very slow / very slowly。image: black/white/gray/grey/inverse/card
		boolean sawSpeed=false, sawTo=false;
		while(next<=end && next<strList.size()){
			String w = strList.get(next);
			if(!sawTo && w.equalsIgnoreCase("to")){
				next++;
				if(next>=strList.size() || next>end) throw new xTalkException("Cannot understand the visual effect (missing image after to)");
				String img = strList.get(next);
				if(img.equalsIgnoreCase("black")) to=1;
				else if(img.equalsIgnoreCase("white")) to=2;
				else if(img.equalsIgnoreCase("grey") || img.equalsIgnoreCase("gray")) to=3;
				else if(img.equalsIgnoreCase("inverse")) to=4;
				else if(img.equalsIgnoreCase("card") || img.equalsIgnoreCase("cd")) to=0; //to cd (AOL Stocks 1.0, Menu Editor)
				else throw new xTalkException("Cannot understand the visual effect: to {0}", img);
				next++; sawTo=true;
			}
			else if(!sawSpeed && w.equalsIgnoreCase("fast")){ spd=2; next++; sawSpeed=true; }
			else if(!sawSpeed && (w.equalsIgnoreCase("slow") || w.equalsIgnoreCase("slowly"))){ spd=4; next++; sawSpeed=true; }
			else if(!sawSpeed && w.equalsIgnoreCase("very")){
				next++;
				if(next>=strList.size() || next>end) throw new xTalkException("Cannot understand the visual effect (missing speed after very)");
				String sp = strList.get(next);
				if(sp.equalsIgnoreCase("fast")) spd=1;
				else if(sp.equalsIgnoreCase("slow") || sp.equalsIgnoreCase("slowly")) spd=5;
				else throw new xTalkException("Cannot understand the visual effect: very {0}", sp);
				next++; sawSpeed=true;
			}
			else throw new xTalkException("Cannot understand the visual effect: {0}", w);
		}
		return mode + (to<<8) + (spd<<16) + (written<<24);	
	}

	/** The windows in the order of "the windows" (front to back), as HyperCard 2.4 lists them: the message box, the
	 *  watchers and the shown XCMD/palette windows, the tool and pattern windows (HyperCard lists these windoids even when
	 *  they are hidden), and last the card window named after its stack. Each entry is {name, OObject}. */
	static java.util.List<Object[]> windowEntries() { return UiHost.get().windowEntries(); }

	/** window N: the Nth window of "the windows" (Power Tools: repeat with K = the number of windows down to 1 / close window K) */
	static OObject windowByNumber(int n) {
		java.util.List<Object[]> list = windowEntries();
		return n>=1 && n<=list.size() ? (OObject)list.get(n-1)[1] : null;
	}

	/** the owner of window: the external command that made it ("Picture", "Palette", "Movie", the watchers), else HyperCard */
	static String windowOwner(OWindow w) {
		if(w.isMovie()) return "Movie";
		if(w.gpw!=null) return UiHost.get().pictureIsPalette(w.gpw) ? "Palette" : "Picture";
		if(w.pict!=null) return w.pict.palette ? "Palette" : "Picture";
		if(UiHost.get().isVariableWatcher(w.dlog)) return "VariableWatcher";
		if(UiHost.get().isMessageWatcher(w.dlog)) return "MessageWatcher";
		return "HyperCard";
	}
}
