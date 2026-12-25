import java.util.ArrayList;
import java.util.Calendar;
import java.util.Date;
import java.util.Locale;
import java.util.TreeSet;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.awt.AWTException;
import java.awt.Component;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.MouseInfo;
import java.awt.Point;
import java.awt.PointerInfo;
import java.awt.Rectangle;
import java.awt.Robot;
import java.awt.event.ActionEvent;
import java.awt.event.ActionListener;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.FileInputStream;
import java.io.FileNotFoundException;
import java.io.FileOutputStream;
import java.io.IOException;
import java.text.*;
import javax.imageio.ImageIO;
import javax.swing.JFileChooser;
import javax.swing.JMenu;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.SwingUtilities;
import javax.swing.filechooser.FileFilter;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Toolkit;
import java.awt.geom.Point2D;
import java.awt.geom.Rectangle2D;
import java.net.URI;
import java.net.URISyntaxException;
import java.util.HashMap;
import javax.swing.AbstractButton;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComponent;
import javax.swing.JToggleButton;
import javax.swing.border.EmptyBorder;

/** Desktop code moved out of the core's TTalk unchanged (tools/wasm-core/moves.txt); the core reaches it through
 * {@link UiHost}. */
final class PointerUI {
	private PointerUI(){}

	// from TTalk (instance)
	/** Branches of TTalk.CommandExec8 (the chain asks this in their place): true when one of them matched. */
	static boolean clickAndDrag(TTalk self, ArrayList<String> stringList, TTalk.wordType[] typeAry, OObject object, OObject target, MemoryData memData, Result result, String str) throws xTalkException {
		if(str=="click"){
			int next=1;
			if(next<stringList.size()&&stringList.get(next).equalsIgnoreCase("at"))
			{
				self.resetFindResume(); //a click makes the next find start at the top (HC J-2.3 probe F Unyo Find2)
				next++;
				if(next>=stringList.size()) throw new xTalkException("Missing coordinates for click at");
				int[] stop = new int[1];
				String param = self.evalPointList(stringList, typeAry, next, "with", stop, memData, object, target);
				next = stop[0];
				int[] at = self.commandPoint(param, "Cannot interpret the coordinates for click at", memData, object, target);
				int x = at[0], y = at[1];
				
				//with shiftKey,optionKey,commandKey : クリック中だけそのキーが押されている状態にする
				int[] modKeys = self.clickModifierKeys(stringList, typeAry, next, memData, object, target);
				if(!Host.get().paintToolActive() && !Host.get().authToolActive()){
					//browse tool
					OObject obj = null;
					for(int k : modKeys) GUI.key[k] = 1;
					try{
					//under lock screen show/hide/move wait for the unlock (runOnEDTWhenShown): bring the parts up to date first, so
					//a part the script has just shown takes the click (BIKKY流's pseudo menu bar: lock screen, show the popup, click at it)
					if(HZ.lockedScreen) Host.get().runOnEDT(() -> {});
					//the parts are laid out in window pixels (display zoom)
					int px = Host.get().toPhysical(x), py = Host.get().toPhysical(y);
					boolean absorbed = false;
					for(int i=0; i<PCARD.pc.mainPane.getComponentCount(); i++)
					{
						Component c = PCARD.pc.mainPane.getComponent(i);
						//a part put in the card's 3D space: its view lies at its rect behind the background's picture (Board3DInput):
						//a click there is not its (its board in the 3D space takes clicks, below)
						if(Board3DInput.boardView(c)) continue;
						//a disabled button takes the click and sends nothing: the card behind it gets no mouseUp either
						//(HC 2.4 in the VM: IsRunning/PadList's dimmed Help button over a card whose mouseUp goes prev)
						if(c.isVisible() && !c.isEnabled() && px>=c.getX()&&py>=c.getY()&&px<c.getX()+c.getWidth()&&py<c.getY()+c.getHeight()
								&& disabledButtonOf(c)){ absorbed = true; break; }
						if(c.isVisible() &&
								px>=c.getX()&&py>=c.getY()&&px<c.getX()+c.getWidth()&&py<c.getY()+c.getHeight() && //containsを使うと透明ボタンで反応しない
								c.isEnabled()){
							if(c.getClass()==MyPopup.class) obj = ((MyPopup)c).btnData;
							if(c.getClass()==MyPopupNameLabel.class) obj = ((MyPopupNameLabel)c).btnData;
							if(c.getClass()==MyCheck.class) obj = ((MyCheck)c).btnData;
							if(c.getClass()==MyRadio.class) obj = ((MyRadio)c).btnData;
							if(c.getClass()==RoundButton.class) obj = ((RoundButton)c).btnData;
							if(c.getClass()==RectButton.class) obj = ((RectButton)c).btnData;
							if(c.getClass()==RoundedCornerButton.class) obj = ((RoundedCornerButton)c).btnData;
							if(c.getClass()==MyButton.class) obj = ((MyButton)c).btnData;
							if(c.getClass()==MyTextArea.class) obj = ((MyTextArea)c).fldData;
							if(c instanceof MyScrollPane) obj = ((MyScrollPane)c).fldData;
							//a 3D view: the node (or the part put in the 3D space) a ray from its camera hits, as the player's click at
							//(HeadlessPointer.partAt); the card's own 3D space with nothing there: the card. Before, the click went to
							//the view's hidden shape: no node, board or clickNode3D got it
							boolean view3D = c instanceof OShape.ShapeView && ((OShape.ShapeView)c).shape.scene3d!=null;
							if(view3D){
								OShape s3 = ((OShape.ShapeView)c).shape;
								if(Scene3DWorld.is(s3)){
									obj = Scene3DWorld.targetAt(PCARD.pc.stack.curCard, x, y);
									if(obj==null) break;
								}else if(s3.hitsCard(x, y)) obj = Scene3DPart.pointTarget(s3, x, y);
								if(obj!=null){
									Scene3DPart.noteClick(obj, x, y);
									if(obj.place3d!=null && Scene3DWorld.lastBoardPoint!=null){ x = Scene3DWorld.lastBoardPoint[0]; y = Scene3DWorld.lastBoardPoint[1]; }
								}
							}
							//シェイプは描いている部分だけがクリックを受ける(外れたら下の部品へ)
							else if(c instanceof OShape.ShapeView && ((OShape.ShapeView)c).shape.hitsCard(x, y)) obj = ((OShape.ShapeView)c).shape;
							//if(c.getClass()==MyLabel.class) obj = ((MyLabel)c).cd;
							
							if(obj!=null){
								GUI.clickH = x;
								GUI.clickV = y;
								if(obj instanceof OField && scrollBarClick((OField)obj, x, y)) break;
								GUI.mouseClicked = true; GUI.userClickPending = false;
								//click at a button: the clickChunk/clickText no longer name the last field click (HC J-2.3
								//probe D Click BgField; a user's click on the card during a handler keeps them)
								if(!(obj instanceof OField)) GUI.clickTextField = null;
								if(obj instanceof OField && ((OField)obj).fld!=null){
									//the clickChunk / clickText / clickLine もこのクリックを指す(フィールドの描画位置で)
									OField cf = (OField)obj;
									//down by the field's scroll, not by where the pane's view is now: a scroll the script set just before is
									//placed on the event thread later, after the text is laid out (MyScrollPane.followScroll) - the click
									//then hit the line above (probe A List Click: row3 in HyperZebra, row4 in HC J-2.3 and the player)
									java.awt.Point view = cf.scrollPane!=null ? new java.awt.Point(cf.scrollPane.getViewport().getViewPosition().x, MyScrollPane.toViewScroll(cf.scroll)) : new java.awt.Point(0,0);
									GUI.noteFieldClick(cf, Host.get().toPhysical(x-cf.left)+view.x, Host.get().toPhysical(y-cf.top)+view.y);
									GUI.clickByScript = true;
									//a locked list field (autoSelect) hilites the clicked line, below the text its last line (HC J-2.3
									//probes D Click List / A List Click: click at selects, select empty keeps it)
									if(cf.locked() && cf.autoSelect && cf.dontWrap){
										String text = cf.getText();
										int lines = OField.textLineCount(text);
										int[] hit = OField.hitTestClick(cf, Host.get().toPhysical(x-cf.left)+view.x, Host.get().toPhysical(y-cf.top)+view.y);
										if(lines>0 && hit[0]>=0){
											int line = 1;
											for(int k=0; k<hit[0] && k<text.length(); k++) if(text.charAt(k)=='\n') line++;
											cf.setSelectedLine(Math.min(lines, Math.max(1, line)));
										}
									}
								}
								if(obj instanceof OField && !((OField)obj).enabled && ((OField)obj).fld!=null){
									//ロックされていないフィールド: メッセージではなく、その位置に挿入ポイントを置く
									OField f = (OField)obj;
									javax.swing.text.JTextComponent tc = f.fld;
									java.awt.Point local = new java.awt.Point(Host.get().toPhysical(x-f.left), Host.get().toPhysical(y-f.top));
									java.awt.Point drawn = new java.awt.Point(local.x + (f.scrollPane!=null ? f.scrollPane.getViewport().getViewPosition().x : 0),
										local.y + (f.scrollPane!=null ? MyScrollPane.toViewScroll(f.scroll) : 0));
									long clickedAt = System.nanoTime();
									self.runOnEventThread(() -> { //on the EDT (see insertAtCaret)
										//by the characters as drawn, after one in its right half (HC J-2.3 probe A Small9 Diag Dec 14 2026: in
										//Geneva 10 "abc" from x 139, click at 142 is after the a; Swing's place was before it up to 145)
										int pos = f.fld.ownCaretIndexAt(drawn.x, drawn.y);
										if(pos<0) pos = tc.viewToModel2D(local);
										String text = tc.getText();
										if(pos<0) pos = text.length();
										pos = Math.min(pos, text.length());
										tc.requestFocusInWindow();
										int[] word = scriptDoubleClick(f, pos, clickedAt) ? wordAt(text, pos) : null;
										if(word!=null){ tc.setCaretPosition(word[0]); tc.moveCaretPosition(word[1]); }
										else tc.setCaretPosition(pos);
									});
									HZ.clickField = f;
									self.openFieldNow(f, true);
									Host.get().runOnEDT(() -> GField.fillToClickedLine(f, local.y));
								}else if(obj instanceof OButton && ((OButton)obj).popup!=null && !SwingUtilities.isEventDispatchThread()){
									//a popup button pulls its menu down (HyperCard tracks it): mouseUp only when an item is chosen
									self.talk.ReceiveMessage("mouseDown", "", obj, null, false);
									if(self.choosePopupItem((OButton)obj)) self.talk.ReceiveMessage("mouseUp", "", obj, null, false);
								}else{
									//a button or shape closes the open field; a locked field or a button without autoHilite keeps it open
									if(!(obj instanceof OField) && !(obj instanceof OButton && !((OButton)obj).getAutoHilite())) self.closeOpenField(true, true);
									//HyperCardは mouseDown, mouseStillDown, mouseUp の順に送る
									self.talk.ReceiveMessage("mouseDown", "", obj, null, false);
									self.talk.ReceiveMessage("mouseStillDown", "", obj, null, false);
									if(obj instanceof OButton) self.clickHilite((OButton)obj);
									self.talk.ReceiveMessage("mouseUp", "", obj, null, false);
								}
								break;
							}
						}
					}
					if(obj==null&&!absorbed&&x>=0&&y>=0&&x<HZ.stack().width&&y<HZ.stack().height){
						GUI.clickH = x;
						GUI.clickV = y;
						GUI.mouseClicked = true; GUI.userClickPending = false;
						GUI.clickTextField = null; //click at the card: the clickChunk is empty (HC J-2.3 probe D Click BgField)
						self.closeOpenField(true, true);
						self.talk.ReceiveMessage("mouseDown", "", HZ.stack().curCard, null, false);
						self.talk.ReceiveMessage("mouseStillDown", "", HZ.stack().curCard, null, false);
						self.talk.ReceiveMessage("mouseUp", "", HZ.stack().curCard, null, false);
					}
					}finally{
						for(int k : modKeys) GUI.key[k] = 0;
					}
				}
				else{
					//auth or paint tool
					if(x<0||x>PCARD.pc.getWidth()||y<0||y>PCARD.pc.getHeight()){
						result.theResult = "Error: out of card window";
						return true;
					}
					if(paintToolDrag(x, y, x, y, modKeys)) return true;
					//button / field tool: the click selects the part under the point (HyperCard; 夏休み's install button does
					//choose button tool / click at the loc of button 3 / doMenu コピーボタン). Was a real mouse click via Robot
					if(AuthTool.tool instanceof ButtonTool || AuthTool.tool instanceof FieldTool){
						boolean buttons = AuthTool.tool instanceof ButtonTool;
						OObject hit = self.authToolPartAt(x, y, buttons);
						if(buttons){
							ButtonGUI.gui.tgtOBtn = (OButton)hit;
							ButtonGUI.gui.target = hit==null ? null : ((OButton)hit).getComponent();
						}else{
							FieldGUI.gui.tgtOFld = (OField)hit;
							FieldGUI.gui.target = hit==null ? null : ((OField)hit).getComponent();
						}
						if(PCARD.pc.mainPane!=null) PCARD.pc.mainPane.repaint();
						return true;
					}
					int j;
					for(j=2; j<stringList.size(); j++){
						if(stringList.get(j).equalsIgnoreCase("with")){
							break;
						}
					}
					String withKey = self.modifierKeyWords(self.clickModifierKeys(stringList, typeAry, j, memData, object, target));
					if(aiStandsIn()){ //(an AI assistant's run: never the OS pointer, which may be over another program's window)
						result.theResult = "Error: click at with this tool needs the real mouse";
						return true;
					}
					Robot rb = null;
					try {
						rb = new Robot();
					} catch (AWTException e) {
						e.printStackTrace();
					}
					java.awt.Point sp = cardToScreen(x, y);
					x = sp.x; y = sp.y;
					if(rb!=null){
						/*BufferedImage bi = new BufferedImage(16,16, BufferedImage.TYPE_INT_ARGB);
						Toolkit kit = Toolkit.getDefaultToolkit();
						Cursor cr = kit.createCustomCursor(bi, new Point(0, 0), "none-cursor");
						PCARD.pc.setCursor(cr);*/
						
						if(withKey.contains("control")) rb.keyPress(KeyEvent.VK_CONTROL);
						if(withKey.contains("shift")) rb.keyPress(KeyEvent.VK_SHIFT);
						if(withKey.contains("option") || withKey.contains("alt")) rb.keyPress(KeyEvent.VK_ALT);
						if(withKey.contains("command")||withKey.contains("cmd")) rb.keyPress(KeyEvent.VK_META);
						if(withKey.length()>0) rb.delay(100);
						{
					        PointerInfo pointerInfo = MouseInfo.getPointerInfo();
							int savex = pointerInfo.getLocation().x;
							int savey = pointerInfo.getLocation().y;
							rb.mouseMove(x, y);
							rb.delay(10);
							rb.mousePress(InputEvent.BUTTON1_DOWN_MASK);
							rb.delay(20);
							rb.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
							rb.delay(20);
							rb.mouseMove(savex, savey);
						}
						if(withKey.contains("control")) rb.keyRelease(KeyEvent.VK_CONTROL);
						if(withKey.contains("shift")) rb.keyRelease(KeyEvent.VK_SHIFT);
						if(withKey.contains("option") || withKey.contains("alt")) rb.keyRelease(KeyEvent.VK_ALT);
						if(withKey.contains("command")||withKey.contains("cmd")) rb.keyRelease(KeyEvent.VK_META);
						
						/*PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));*/
					}
				}
			}
			else throw new xTalkException("Cannot understand click");
		}
		else if(str=="drag"){
			int next=1;
			int sx=0, sy=0;
			int ex=0, ey=0;
			if(next<stringList.size()&&stringList.get(next).equalsIgnoreCase("from"))
			{
				next++;
				if(next>=stringList.size()) throw new xTalkException("Missing coordinates for drag from");
				int[] stop = new int[1];
				String param = self.evalPointList(stringList, typeAry, next, "to", stop, memData, object, target);
				next = stop[0];
				int[] at = self.commandPoint(param, "Cannot interpret the coordinates for drag from", memData, object, target);
				sx = at[0];
				sy = at[1];
			}
			else throw new xTalkException("Missing from");

			if(next<stringList.size()&&stringList.get(next).equalsIgnoreCase("to"))
			{
				next++;
				if(next>=stringList.size()) throw new xTalkException("Missing coordinates for drag to");
				int[] stop = new int[1];
				String param = self.evalPointList(stringList, typeAry, next, "with", stop, memData, object, target);
				next = stop[0];
				int[] at = self.commandPoint(param, "Cannot interpret the coordinates for drag to", memData, object, target);
				ex = at[0];
				ey = at[1];
			}
			else throw new xTalkException("Missing to");
			//a paint tool takes the drag itself, before the next line runs (らくがきカレンダー: choose tool 4, drag over the
			//picture, doMenu "Copy Picture"). The OS pointer is not moved: a Robot drag lands wherever the pointer's window is
			int[] dragKeys = self.clickModifierKeys(stringList, typeAry, next, memData, object, target);
			if(paintToolDrag(sx, sy, ex, ey, dragKeys)){
				//with the option key the select tool closes in on the picture as the lasso does (エンボス加工: only the shapes are copied)
				for(int key : dragKeys) if(key==12 && Host.get().paintToolActive() && PCARD.pc.tool.getClass()==SelectTool.class){
					self.selectToolWentLasso = PCARD.pc.tool;
					self.runOnEventThread(() -> { if(PaintTool.floating()!=null) PaintTool.tightenSelection(); });
				}
				return true;
			}
			if(self.authToolDrag(sx, sy, ex, ey, dragKeys, memData)) return true;
			if(aiStandsIn()){ modelDrag(sx, sy, ex, ey, dragKeys); return true; }
			{
				int j;
				for(j=next; j<stringList.size(); j++){
					if(stringList.get(j).equalsIgnoreCase("with")){
						break;
					}
				}
				String withKey = self.modifierKeyWords(self.clickModifierKeys(stringList, typeAry, j, memData, object, target));
				Robot rb = null;
				try {
					rb = new Robot();
				} catch (AWTException e) {
					e.printStackTrace();
				}
				//カード座標→スクリーン座標(mainPaneの位置と拡大率を考慮)
				java.awt.Point p0 = cardToScreen(sx, sy), p1 = cardToScreen(ex, ey);
				sx = p0.x; sy = p0.y; ex = p1.x; ey = p1.y;
				if(rb!=null){
					/*BufferedImage bi = new BufferedImage(16,16, BufferedImage.TYPE_INT_ARGB);
					Toolkit kit = Toolkit.getDefaultToolkit();
					Cursor cr = kit.createCustomCursor(bi, new Point(0, 0), "none-cursor");
					PCARD.pc.setCursor(cr);*/
					
					if(withKey.contains("control")) rb.keyPress(KeyEvent.VK_CONTROL);
					if(withKey.contains("shift")) rb.keyPress(KeyEvent.VK_SHIFT);
					if(withKey.contains("option") || withKey.contains("alt")) rb.keyPress(KeyEvent.VK_ALT);
					if(withKey.contains("command")||withKey.contains("cmd")) rb.keyPress(KeyEvent.VK_META);
					if(withKey.length()>0) rb.delay(100);
					{
				        PointerInfo pointerInfo = MouseInfo.getPointerInfo();
						int savex = pointerInfo.getLocation().x;
						int savey = pointerInfo.getLocation().y;
						rb.mouseMove(sx, sy);
						rb.delay(10);
						rb.mousePress(InputEvent.BUTTON1_DOWN_MASK);
						rb.delay(20);
						if(self.dragspeed>0){
							double start = new Date().getTime();
							double d = Math.sqrt((ex-sx)*(ex-sx)+(ey-sy)*(ey-sy));
							while(true){
								double sec = (new Date().getTime()-start)/10.0*3/5/60;
								double per = sec*self.dragspeed/(d+0.4);
								if(per>=1) break;
								rb.mouseMove((int)(sx*(1-per)+ex*per), (int)(sy*(1-per)+ey*per));

								try {
									Platform.get().sleep(10);
								} catch (InterruptedException e) {
								}
							}
						}
						rb.mouseMove(ex, ey);
						rb.delay(20);
						rb.mouseRelease(InputEvent.BUTTON1_DOWN_MASK);
						rb.delay(20);
						rb.mouseMove(savex, savey);
					}
					if(withKey.contains("control")) rb.keyRelease(KeyEvent.VK_CONTROL);
					if(withKey.contains("shift")) rb.keyRelease(KeyEvent.VK_SHIFT);
					if(withKey.contains("option") || withKey.contains("alt")) rb.keyRelease(KeyEvent.VK_ALT);
					if(withKey.contains("command")||withKey.contains("cmd")) rb.keyRelease(KeyEvent.VK_META);
					
					/*PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.DEFAULT_CURSOR));*/
				}
			}
		}
		else return false;
		return true;
	}

	/** An AI assistant's run stands in for the user (the live link: LiveRun): the OS pointer and keyboard are not used, since
	 *  HyperZebra is mostly in the background then and a Robot's press would land in another program's window */
	static boolean aiStandsIn() { return LiveRun.standingIn()!=null; }

	/**
	 * A browse-tool drag done by the model, as the player's (HeadlessPointer.browseDrag): mouseDown to the part under the
	 * start, the pointer moving a step each time a script reads the mouse (mouseStillDown for the steps its handlers did not
	 * take), mouseUp when the end is inside the part. The OS pointer is not moved and no button is pressed; the mouse functions
	 * read the drag's pointer while it goes on (inputFunctions). For an AI assistant's run (LIVE-LINK-SPEC-ja.md §5.3)
	 */
	static void modelDrag(int sx, int sy, int ex, int ey, int[] modKeys) throws xTalkException {
		boolean[] set = new boolean[modKeys.length];
		for(int i=0; i<modKeys.length; i++) if(GUI.key[modKeys[i]]==0){ GUI.key[modKeys[i]] = 1; set[i] = true; }
		GUI.clickH = sx; GUI.clickV = sy;
		GUI.mouseClicked = true; GUI.userClickPending = false;
		GUI.clickTextField = null;
		try{ HeadlessPointer.browseDrag(sx, sy, ex, ey); }
		finally{ for(int i=0; i<modKeys.length; i++) if(set[i]) GUI.key[modKeys[i]] = 0; }
	}

	// from TUtil
	/** Branches of TUtil.CallSystemFunction2 (the chain asks this in their place): true when one of them matched. */
	static boolean inputFunctions(String message, String[] params, OObject target, MemoryData memData, boolean isFunc, Result result) throws xTalkException {
		//a model drag going on (modelDrag): the mouse and its place are the drag's
		String dragged = message.startsWith("mouse") ? HeadlessPointer.dragRead(message) : null;
		if(dragged!=null){ result.theResult = dragged; return true; }
		if(0==message.compareTo("mouseclick")){
			//外部ウィンドウ(ムービー等)へのクリックもハンドラ実行中はキューに残り、the mouseClick が取る(Myst Preview の PlayLogo)
			String v = GUI.mouseClicked || GUI.takeHeldPress() || Xcmd68k.hasSessions() && Xcmd68k.takeWindowClick() ||
				TTalk.takeQueuedClick() ?"true":"false";
			GUI.mouseClicked = false;//一度読んだらfalseに戻る
			result.theResult = v;
		}
		else if(0==message.compareTo("mouse")){
			result.theResult = GUI.takeMouseState()?"down":"up";
		}
		else if(0==message.compareTo("mouseh")){
	        PointerInfo pointerInfo = MouseInfo.getPointerInfo();
	        result.theResult = Integer.toString(Host.get().toLogical(pointerInfo.getLocation().x-TUtil.getCardOriginOnScreen().x));
		}
		else if(0==message.compareTo("mousev")){
	        PointerInfo pointerInfo = MouseInfo.getPointerInfo();
	        result.theResult = Integer.toString(Host.get().toLogical(pointerInfo.getLocation().y-TUtil.getCardOriginOnScreen().y));
		}
		else if(0==message.compareTo("mouseloc")){
			//カードの左上起点のマウス座標
	        PointerInfo pointerInfo = MouseInfo.getPointerInfo();
	        result.theResult = Integer.toString(Host.get().toLogical(pointerInfo.getLocation().x-TUtil.getCardOriginOnScreen().x))+","+
			Integer.toString(Host.get().toLogical(pointerInfo.getLocation().y-TUtil.getCardOriginOnScreen().y));
		}
		else if(0==message.compareTo("clickh")){
			result.theResult = Integer.toString(GUI.clickH);
		}
		else if(0==message.compareTo("clickv")){
			result.theResult = Integer.toString(GUI.clickV);
		}
		else if(0==message.compareTo("clickloc")){
			//カードの左上起点のクリック座標
			result.theResult = Integer.toString(GUI.clickH)+","+Integer.toString(GUI.clickV);
		}
		else if(0==message.compareTo("clickline")){
			//最後にクリックしたフィールドの行: "line 2 of card field 1"(名前があっても番号の形、HyperCard J-2.3 / 2.4)
			OField field = GUI.clickTextField;
			if(field!=null && field.fld!=null && !field.outlineStyle && !field.tableStyle) result.theResult = clickedLineRef(field);
			else result.theResult = GUI.clickLine;
		}
		else if(0==message.compareTo("clickchunk")){
			//最後にクリックした語(Groupスタイルなら連続するグループ全体)を指すチャンク式。
			//"char 5 to 7 of card field 1"(名前があっても番号の形、HyperCard J-2.3 / 2.4)
			result.theResult = "";
			OField field = GUI.clickTextField;
			if(field!=null && field.outlineStyle){
				//アウトライン: クリックした項目の行(字下げしたテキストのとき)
				if(field.clickNode!=null && field.clickNode.line>0) result.theResult = "line "+field.clickNode.line+" of "+field.getShortName();
			}
			else if(field!=null && field.tableStyle){
				//表: クリックしたセル
				if(field.clickRow>0 && field.clickColumn>0) result.theResult = "item "+field.clickColumn+" of line "+field.clickRow+" of "+field.getShortName();
			}
			else if(field!=null && field.fld!=null && !GUI.clickOnOtherCard()){
				try{
					int[] r = clickedTextRange(field);
					if(r!=null) result.theResult = "char "+(r[0]+1)+" to "+r[1]+" of "+TUtil.fieldNumberRef(field);
				}catch(Exception e){}
			}
		}
		else if(0==message.compareTo("clicktext")){
			//最後にクリックした語(Groupスタイルなら連続するグループ全体)
			result.theResult = "";
			OField field = GUI.clickTextField;
			if(field!=null && field.outlineStyle){
				//アウトライン: クリックした項目の見出し(JSONなら値)
				if(field.clickNode!=null) result.theResult = field.clickNode.text();
			}
			else if(field!=null && field.tableStyle){
				if(field.clickRow>0 && field.clickColumn>0){
					java.util.List<String[]> rows = FieldTableData.parseRows(field.getText());
					if(field.clickRow<=rows.size()){
						String[] cells = rows.get(field.clickRow-1);
						result.theResult = field.clickColumn<=cells.length ? cells[field.clickColumn-1] : "";
					}
				}
			}
			else if(field!=null && GUI.clickOnOtherCard()){
				if(GUI.clickTextAtClick!=null) result.theResult = GUI.clickTextAtClick;
			}
			else if(field!=null && field.fld!=null){
				try{
					int[] r = clickedTextRange(field);
					if(r!=null && r.length==2) result.theResult = field.fld.getText().substring(r[0], r[1]);
				}catch(Exception e){}
			}
		}
		else if(0==message.compareTo("commandkey")||0==message.compareTo("cmdkey")){
			GUI.noteKeyPoll();
			if(GUI.key[14]>=1) result.theResult = "down"; else result.theResult = "up";
		}
		else if(0==message.compareTo("optionkey")){
			GUI.noteKeyPoll();
			if(GUI.key[12]>=1) result.theResult = "down"; else result.theResult = "up";
		}
		else if(0==message.compareTo("shiftkey")){
			GUI.noteKeyPoll();
			if(GUI.key[11]>=1) result.theResult = "down"; else result.theResult = "up";
		}
		else if(0==message.compareTo("controlkey")){
			GUI.noteKeyPoll();
			if(GUI.key[13]>=1) result.theResult = "down"; else result.theResult = "up";
		}
		else return false;
		return true;
	}

	// from TTalk
	/** Lines of TTalk.returnToIdle (the core calls this in their place). */
	static void pointerAtIdle() {
		if(!GUI.mouseDown) TTalk.resetIdleCursor();
		else TTalk.cursorHeldByPress = true; //GUI.mouseUped puts the browse cursor back
		if(PCARD.pc.mainPane!=null) PCARD.pc.mainPane.releaseHeldCursor(); //a script's choose tool shows its cursor now
		mouseWithinCheck(HZ.stack());

		ScriptDebugger.reset();
	}

	//---- moved from TTalk: the card window's own parts of click at / drag (desktop only) ----

	/** A card-window component that draws a disabled button (enabled false). */
	static boolean disabledButtonOf(java.awt.Component c){
		OButton b = null;
		if(c instanceof MyPopup) b = ((MyPopup)c).btnData;
		else if(c instanceof MyPopupNameLabel) b = ((MyPopupNameLabel)c).btnData;
		else if(c instanceof MyCheck) b = ((MyCheck)c).btnData;
		else if(c instanceof MyRadio) b = ((MyRadio)c).btnData;
		else if(c instanceof RoundButton) b = ((RoundButton)c).btnData;
		else if(c instanceof RectButton) b = ((RectButton)c).btnData;
		else if(c instanceof RoundedCornerButton) b = ((RoundedCornerButton)c).btnData;
		else if(c instanceof MyButton) b = ((MyButton)c).btnData;
		return b!=null && !b.enabled;
	}

	/** カード座標をスクリーン座標へ(Robot用)。mouseWithinCheck の逆変換 */
	static java.awt.Point cardToScreen(int x, int y) {
		java.awt.Point origin = PCARD.pc.getLocationOnScreen();
		int mx = PCARD.pc.mainPane!=null ? PCARD.pc.mainPane.getX() : 0;
		int my = PCARD.pc.mainPane!=null ? PCARD.pc.mainPane.getY() : 0;
		return new java.awt.Point(origin.x+mx+Host.get().toPhysical(x), origin.y+my+Host.get().toPhysical(y));
	}

	/**
	 * click at / drag from … to … while a paint tool is chosen: the tool gets mouseDown, mouseStillDown along the way
	 * and mouseUp in card coordinates on the event thread, and the command returns when the tool has done its work
	 * (a selection made by the select tool is there for doMenu "Copy Picture" on the next line). The dragSpeed (pixels a
	 * second, 0 = at once) paces the steps. False when no paint tool is chosen (the button/field tools keep the old way).
	 */
	static boolean paintToolDrag(int sx, int sy, int ex, int ey, int[] modKeys){
		if(!Host.get().hasCardWindow() || !Host.get().paintToolActive() || Host.get().authToolActive()) return false;
		//held (2): 1 is GUI's "just released", which the shape tools read as up (drag … with shiftKey made no square)
		for(int k : modKeys) GUI.key[k] = 2;
		try{
			double d = Math.hypot(ex-sx, ey-sy);
			int steps = (int)Math.min(200, Math.max(1, Math.ceil(d/4)));
			long pause = TTalk.dragspeed>0 ? Math.round(d*1000.0/TTalk.dragspeed/steps) : 0;
			if(pause==0 && !StackSpeed.limited()){
				//at once: the whole drag is one task for the event thread (a game draws thousands of these), and a shape
				//that is only redrawn along the way needs just its end point
				TTalk.runOnEventThread(() -> {
					PaintTool.owner = PCARD.pc;
					scriptedPaintPress(sx, sy);
					if(PaintTool.dragIsOneStroke()) PaintTool.mouseStillDown(ex, ey);
					else if(!PaintTool.endPointIsEnough()){
						for(int i=1; i<=steps; i++) PaintTool.mouseStillDown(sx+(int)Math.round((ex-sx)*(double)i/steps), sy+(int)Math.round((ey-sy)*(double)i/steps));
					}
					PaintTool.mouseUp(ex, ey);
				});
				return true;
			}
			TTalk.runOnEventThread(() -> { PaintTool.owner = PCARD.pc; scriptedPaintPress(sx, sy); });
			for(int i=1; i<=steps; i++){
				final int x = sx+(int)Math.round((ex-sx)*(double)i/steps), y = sy+(int)Math.round((ey-sy)*(double)i/steps);
				TTalk.runOnEventThread(() -> PaintTool.mouseStillDown(x, y));
				if(pause>0){ try{ Platform.get().sleep(Math.min(pause, 200)); }catch(InterruptedException e){ break; } }
			}
			TTalk.runOnEventThread(() -> PaintTool.mouseUp(ex, ey));
		}finally{
			for(int k : modKeys) GUI.key[k] = 0;
		}
		return true;
	}

	/** The press of a script's drag or click with a paint tool: the selection's transform handles are not there for it */
	private static void scriptedPaintPress(int x, int y){
		PaintTool.scriptedPress = true;
		try{ PaintTool.mouseDown(x, y); }finally{ PaintTool.scriptedPress = false; }
	}

	/** click at on a scrolling field's bar moves the text and sends no message: an arrow a line, above or below the thumb a page,
	 *  whole lines, the page down one line shorter (HC J-2.3: 96 to 272 and 0 in a field of 12 lines, HyperPiece++ キーボードでスクロール). */
	static boolean scrollBarClick(OField f, int x, int y) {
		if(f.style!=5 || x<f.left+f.width-17 || x>=f.left+f.width || y<=f.top || y>=f.top+f.height) return false;
		int line = Math.max(1, f.lineHeight());
		int page = (f.height-4)/line*line;
		int at = f.scroll, to = at;
		int fromTop = y-f.top, fromBottom = f.top+f.height-y;
		if(fromTop<16) to = at-line;
		else if(fromBottom<16) to = at+line;
		else{
			javax.swing.JScrollBar bar = f.scrollPane==null ? null : f.scrollPane.getVerticalScrollBar();
			int max = bar==null ? 0 : Math.max(0, MyScrollPane.toLogicalScroll(bar.getMaximum()-bar.getVisibleAmount()));
			int thumb = f.top+16 + (max==0 ? 0 : at*Math.max(0, f.height-48)/max);
			if(y<thumb) to = Math.floorDiv(at-page, line)*line;
			else if(y>=thumb+16) to = -Math.floorDiv(-(at+page-line), line)*line;
		}
		f.setScroll(Math.max(0, to));
		return true;
	}

	/** -Dhz.pointerwithin=false (test.sh, test.ps1): no mouseWithin from where the screen's pointer rests. The tests' card
	 *  windows open on the user's screen: with the pointer resting over one, a part got mouseWithin all the time and the tests'
	 *  waits for an empty message queue ran out at each step (NavigationTest: 10 minutes instead of half of one, and its
	 *  mouseStillDown counts failed). Their own mouse events still send it (GUI's mouseMoved). */
	private static final boolean POINTER_WITHIN = !"false".equalsIgnoreCase(System.getProperty("hz.pointerwithin"));

	/** mouseWithin to the part under the pointer (moved from OStack: the pointer is the card window's) */
	static void mouseWithinCheck(OStack st){
		if(!POINTER_WITHIN) return;
		if(HZ.stack().curCard==null) return;
		if(PCARD.pc.mainPane==null || !PCARD.pc.isShowing()) return; //テスト(カードウインドウなし)
		java.awt.PointerInfo pointerInfo = java.awt.MouseInfo.getPointerInfo();
		if(pointerInfo==null || !PCARD.pc.mainPane.isShowing()) return;
		//the card pane's own place on the screen: its x/y are within the content pane, below the title and menu bars. As the
		//mouseLoc reads it (WindowUI.getCardOriginOnScreen: no AWT tree lock, which the event thread holds while it paints)
		java.awt.Point origin = WindowUI.offsetIn(PCARD.pc.mainPane, PCARD.pc)!=null ? WindowUI.getCardOriginOnScreen()
			: PCARD.pc.mainPane.getLocationOnScreen(); //(the pane in another window)
		int x = Host.get().toLogical(pointerInfo.getLocation().x-origin.x);
		int y = Host.get().toLogical(pointerInfo.getLocation().y-origin.y);
		if((x<0)||(y<0)||
				(x>st.width)||
				(y>st.height)){
			return;
		}
		if(st.curCard!=null){
			//カードの部品(シェイプを含む重なり順の手前から)、次にバックグラウンドの部品。
			//受け取ったらその下には送らない
			for(OCardBase owner : new OCardBase[]{st.curCard, st.curCard.bg}){
				if(owner==null) continue;
				java.util.ArrayList<OObject> order = owner.stacking();
				//the sprite layer among the card's parts (SPRITE-GAMELOOP-SPEC-ja.md §3.4)
				boolean sprites = owner==st.curCard && SpriteLayer.any(st.curCard) && GShape.receivesMouse();
				for(int i=order.size()-1;i>=-1;i--){
					if(sprites && i<st.curCard.spriteLayer){
						sprites = false;
						OSprite sp = SpriteLayer.at(st.curCard, x, y);
						if(sp!=null){ TTalk.CallMessage("mouseWithin","",sp,true,false); return; }
					}
					if(i<0) break;
					OObject obj = order.get(i);
					if(obj.place3d!=null) continue; //(a part put in the 3D space: its board, below)
					boolean hit = (obj instanceof OShape ? GShape.receivesMouse() && ((OShape)obj).view!=null : obj.enabled)
						&& st.animations.pose(obj,st.curCard).hits(obj,x,y);
					if(hit){
						//a 3D scene part: the node under the pointer (the scene where there is none), as its clicks
						if(obj instanceof OShape sh && sh.scene3d!=null) obj = Scene3DPart.pointTarget(sh, x, y);
						TTalk.CallMessage("mouseWithin","",obj,true,false);
						return;
					}
				}
			}
			//the card's 3D space under its parts: the node (or part put in it) the pointer is over (3D-BASIC-SPEC-ja.md §4.4)
			OObject in3d = Scene3DWorld.targetAt(st.curCard, x, y);
			if(in3d!=null) TTalk.CallMessage("mouseWithin","",in3d,true,false);
		}
	}

	/** The clicked word of the last field click as {start, end} (end exclusive); a click on a space outside a Group run gives that space as {pos, pos+1, 1}
	 *  ("char 8 to 8", empty clickText), null only when nothing was hit. A click to the
	 *  right of a line's last character (also below the text) gives that line's return, or the place after the last
	 *  character, as {pos, pos+1, 1}: HyperCard J-2.3 / 2.4 answer "char 12 to 12 of card field 1" and an empty clickText. */
	static int[] clickedTextRange(OField field) throws Exception {
		return TUtil.clickedTextRange(field, field.view().getText(), OField.hitTestClick(field, GUI.clickFieldLocalX, GUI.clickFieldLocalY), Host.get().hasCardWindow());
	}
	/** the clickLine of a plain field: the line of the clicked character; below the text HyperCard J-2.3 / 2.4 go on counting
	 *  lines of the field's line height ("line 4" under two lines), a list field (autoSelect) stays on its last line. */
	static String clickedLineRef(OField field){
		return TUtil.clickedLineRef(field, field.view().getText(), OField.hitTestClick(field, GUI.clickFieldLocalX, GUI.clickFieldLocalY),
			GUI.clickByScript, Host.get().toLogical(GUI.clickFieldLocalY));
	}

	/** The last click at an unlocked field by a script (click at): the field, when (System.nanoTime) and where in its text */
	private static OField lastScriptClickField;
	private static long lastScriptClickTime;
	private static int lastScriptClickOffset;
	/** HyperCard's TextEdit takes a click at a field as a double click (the word is selected) when it comes within the double
	 *  click time (30 ticks) of the last one and at most one character from it, also when the field was closed in between
	 *  (HC J-2.3 probe A Small9 Diag Dec 14 2026: click at the field, the card and the same place, type "z" → "z"; with
	 *  wait 60 ticks before the second → "azbc"; FM: typed then card click). As TextEdit68k.TEClick. */
	static synchronized boolean scriptDoubleClick(OField f, int offset, long at){
		boolean dbl = f==lastScriptClickField && at-lastScriptClickTime < 500_000_000L && Math.abs(offset-lastScriptClickOffset)<=1;
		lastScriptClickField = f; lastScriptClickTime = at; lastScriptClickOffset = offset;
		return dbl;
	}
	/** The word a double click at offset selects (TextEdit: letters, digits, _ and non-ASCII; else the one character there) */
	static int[] wordAt(String text, int offset){
		int start = Math.min(Math.max(0, offset), text.length()), end = start;
		while(start>0 && isWordChar(text.charAt(start-1))) start--;
		while(end<text.length() && isWordChar(text.charAt(end))) end++;
		if(start==end && end<text.length()) end++;
		return new int[]{start, end};
	}
	private static boolean isWordChar(char c){ return Character.isLetterOrDigit(c) || c>=0x80 || c=='_'; }
}
