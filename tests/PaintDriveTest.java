import java.awt.*;
import java.awt.event.*;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.*;
import java.util.*;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * ペイントツールをユーザー操作の順で動かす回帰テスト(画面が必要)。
 * テスト用スタックの一時コピーをPCARD.mainで開き、新しいバックグラウンドの
 * 白紙カードでツールパレットのボタン・キャンバス・メニューへ実際のマウス/キー
 * イベントを配って結果のピクセルを確認する。アイコンエディタは直接開く場合と、
 * リソースウインドウ(アイコン…)からダブルクリックで開く場合の両方を通す。
 * -Dzoom=true/false で2倍表示モードを指定できる(省略時は設定に従う)。
 * -Dout=dir を指定するとウインドウの描画をPNGで残す。
 */
public class PaintDriveTest {
	static File outDir = System.getProperty("out")!=null ? new File(System.getProperty("out")) : null;
	static int shot = 0;
	static java.util.List<String> problems = new ArrayList<>();

	static void log(String s){ if(System.getProperty("out")!=null || Boolean.getBoolean("drive.verbose")) System.out.println("[drive] "+s); }
	static void problem(String s){ problems.add(s); System.out.println("FAIL: "+s); }
	static void check(boolean ok, String s){ if(!ok) problem(s); else log("ok: "+s); }

	static void copyDir(Path from, Path to) throws Exception {
		Files.walk(from).forEach(p -> {
			try{
				Path q = to.resolve(from.relativize(p).toString());
				if(Files.isDirectory(p)) Files.createDirectories(q);
				else Files.copy(p, q, StandardCopyOption.REPLACE_EXISTING);
			}catch(Exception e){ throw new RuntimeException(e); }
		});
	}

	/** Lets the interface catch up: up to ms, and no longer than the event queue and the scripts need. A wait for time to pass
	 *  itself (a timer, a double-click window) is a Thread.sleep. */
	static void sleep(int ms){
		long deadline = System.currentTimeMillis()+ms;
		try{
			Thread.sleep(Math.min(ms, 2));
			SwingUtilities.invokeAndWait(() -> { });
			while((!TTalk.idle || !TTalk.messageList.isEmpty()) && System.currentTimeMillis()<deadline) Thread.sleep(5);
			SwingUtilities.invokeAndWait(() -> { });
		}catch(Exception e){}
	}
	static void edt(Runnable r) throws Exception { SwingUtilities.invokeAndWait(r); }
	/** A fresh blank card on a new background, back on the card layer: New Background leaves the background open for editing
	 *  (HyperCard J-2.3), and these scenarios paint on the card */
	static void newBlankBackground() throws Exception {
		edt(() -> { try{ GMenuBrowse.doMenu("New Background"); }catch(Exception e){ throw new RuntimeException(e);} });
		for(int i=0; i<50 && !HZ.editBackground; i++) sleep(50);
		edt(() -> { try{ if(HZ.editBackground) GMenuBrowse.doMenu("Background"); }catch(Exception e){ throw new RuntimeException(e);} });
	}
	static <T> T edtGet(java.util.concurrent.Callable<T> c) throws Exception {
		final Object[] r = new Object[1];
		SwingUtilities.invokeAndWait(() -> { try{ r[0]=c.call(); }catch(Exception e){ throw new RuntimeException(e);} });
		@SuppressWarnings("unchecked") T t = (T)r[0]; return t;
	}

	static void screenshot(String name) throws Exception { shotWindow(PCARD.pc, name); }
	static void shotWindow(Window w, String name) throws Exception {
		if(outDir==null) return;
		BufferedImage img = edtGet(() -> {
			BufferedImage b = new BufferedImage(Math.max(1,w.getWidth()), Math.max(1,w.getHeight()), BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = b.createGraphics(); w.paint(g); g.dispose(); return b; });
		File f = new File(outDir, String.format("%02d-%s.png", shot++, name));
		ImageIO.write(img, "png", f);
		log("screenshot "+f);
	}

	/** A point on a component: the component plus local coordinates. */
	static class Pt { Component c; int x, y; Pt(Component c, int x, int y){ this.c=c; this.x=x; this.y=y; } }
	static Pt screenOf(Component c, int x, int y) { return new Pt(c, x, y); }
	static int mods = 0;
	static void dispatch(Component c, int id, int x, int y, int clicks, int button) throws Exception {
		// the modifier keys the test holds via GUI.key[] travel with the event too: paint input resyncs GUI.key
		// from the event's modifiers (GUI.syncModifiers), so a bare event would release them
		int held = mods;
		if(GUI.key[11]>0) held |= InputEvent.SHIFT_DOWN_MASK;
		if(GUI.key[12]>0) held |= InputEvent.ALT_DOWN_MASK;
		if(GUI.key[13]>0) held |= InputEvent.CTRL_DOWN_MASK;
		if(GUI.key[14]>0) held |= InputEvent.META_DOWN_MASK;
		int m = held | (button==MouseEvent.BUTTON1 ? InputEvent.BUTTON1_DOWN_MASK : InputEvent.BUTTON3_DOWN_MASK);
		if(id==MouseEvent.MOUSE_RELEASED || id==MouseEvent.MOUSE_CLICKED) m = held;
		MouseEvent e = new MouseEvent(c, id, System.currentTimeMillis(), m, x, y, clicks, button==MouseEvent.BUTTON3, button);
		edt(() -> c.dispatchEvent(e));
	}
	static void click(Pt p) throws Exception { press(p); release(p); dispatch(p.c, MouseEvent.MOUSE_CLICKED, p.x, p.y, 1, MouseEvent.BUTTON1); sleep(100); }
	static void rightClick(Pt p) throws Exception {
		dispatch(p.c, MouseEvent.MOUSE_PRESSED, p.x, p.y, 1, MouseEvent.BUTTON3);
		dispatch(p.c, MouseEvent.MOUSE_RELEASED, p.x, p.y, 1, MouseEvent.BUTTON3);
		dispatch(p.c, MouseEvent.MOUSE_CLICKED, p.x, p.y, 1, MouseEvent.BUTTON3); sleep(100); }
	static void press(Pt p) throws Exception { dispatch(p.c, MouseEvent.MOUSE_PRESSED, p.x, p.y, 1, MouseEvent.BUTTON1); sleep(30); }
	static void release(Pt p) throws Exception { dispatch(p.c, MouseEvent.MOUSE_RELEASED, p.x, p.y, 1, MouseEvent.BUTTON1); sleep(30); }
	static void dblclick(Pt p) throws Exception {
		click(p);
		dispatch(p.c, MouseEvent.MOUSE_PRESSED, p.x, p.y, 2, MouseEvent.BUTTON1);
		dispatch(p.c, MouseEvent.MOUSE_RELEASED, p.x, p.y, 2, MouseEvent.BUTTON1);
		dispatch(p.c, MouseEvent.MOUSE_CLICKED, p.x, p.y, 2, MouseEvent.BUTTON1); sleep(150); }
	static void drag(Pt a, Pt b, int steps) throws Exception {
		dispatch(a.c, MouseEvent.MOUSE_MOVED, a.x, a.y, 0, MouseEvent.BUTTON1);
		press(a);
		for(int i=1;i<=steps;i++){ dispatch(a.c, MouseEvent.MOUSE_DRAGGED, a.x+(b.x-a.x)*i/steps, a.y+(b.y-a.y)*i/steps, 1, MouseEvent.BUTTON1); sleep(10); }
		dispatch(a.c, MouseEvent.MOUSE_RELEASED, b.x, b.y, 1, MouseEvent.BUTTON1); sleep(150);
	}
	static void dragPath(Pt... pts) throws Exception {
		Pt a = pts[0];
		dispatch(a.c, MouseEvent.MOUSE_MOVED, a.x, a.y, 0, MouseEvent.BUTTON1);
		press(a);
		for(int k=1;k<pts.length;k++){
			Pt p0 = pts[k-1], p1 = pts[k];
			for(int i=1;i<=8;i++){ dispatch(a.c, MouseEvent.MOUSE_DRAGGED, p0.x+(p1.x-p0.x)*i/8, p0.y+(p1.y-p0.y)*i/8, 1, MouseEvent.BUTTON1); sleep(5); }
		}
		Pt z = pts[pts.length-1];
		dispatch(a.c, MouseEvent.MOUSE_RELEASED, z.x, z.y, 1, MouseEvent.BUTTON1); sleep(150);
	}
	static void type(String s) throws Exception {
		Component focus = edtGet(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		// このプロセスがアクティブでない(他のアプリが前面)と、ダイアログを閉じた後などに
		// フォーカスの持ち主が無くなり、OSからのフォーカスの移動は遅れて届く。テキスト枠があればそこへ直接配る
		if(PaintTool.owner!=null && PaintTool.owner.tool instanceof TypeTool && ((TypeTool)PaintTool.owner.tool).area!=null){
			focus = ((TypeTool)PaintTool.owner.tool).area;
		}
		Component target = focus;
		log("typing into "+(target==null?"null":target.getClass().getSimpleName()));
		if(target==null) return;
		for(char ch : s.toCharArray()){
			int code = KeyEvent.getExtendedKeyCodeForChar(ch);
			edt(() -> {
				target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, code, ch));
				target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, KeyEvent.VK_UNDEFINED, ch));
				target.dispatchEvent(new KeyEvent(target, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), 0, code, ch));
			});
		}
		sleep(100);
	}

	static Component findButton(Container root, String name) {
		for(Component c : root.getComponents()){
			if(name.equalsIgnoreCase(c.getName()) && c instanceof JComponent) return c;
			if(c instanceof Container){ Component r = findButton((Container)c, name); if(r!=null) return r; }
		}
		return null;
	}
	static Pt cardToolButton(String eng) throws Exception {
		String text = eng;
		Component c = edtGet(() -> findButton(PCARD.pc.toolbar.tb.getContentPane(), text));
		if(c==null) throw new RuntimeException("no tool button "+eng);
		return screenOf(c, c.getWidth()/2, c.getHeight()/2);
	}
	static void chooseCardTool(String eng) throws Exception { click(cardToolButton(eng)); sleep(300); }

	// image (logical) coordinates -> screen for the card window
	static Pt cardPt(int x, int y) throws Exception {
		float ebf = edtGet(() -> PCARD.pc.bit * (float)PCARD.scale());
		int bl = edtGet(() -> PaintTool.viewLeftOf(PCARD.pc)), bt = edtGet(() -> PaintTool.viewTopOf(PCARD.pc));
		return screenOf(PCARD.pc.mainPane, (int)Math.floor((x-bl)*ebf + ebf/2), (int)Math.floor((y-bt)*ebf + ebf/2));
	}
	static int cardPixel(int x, int y) throws Exception { return edtGet(() -> PCARD.pc.mainImg.getRGB(x,y)); }
	static int bgPixel(int x, int y) throws Exception { return edtGet(() -> PCARD.pc.bgImg.getRGB(x,y)); }
	static boolean opaque(int argb){ return (argb>>>24) > 0x80; }
	static Rectangle bbox(BufferedImage img, Rectangle r){
		int l=Integer.MAX_VALUE,t=Integer.MAX_VALUE,rt=-1,bt=-1;
		for(int y=r.y;y<r.y+r.height;y++) for(int x=r.x;x<r.x+r.width;x++) if(opaque(img.getRGB(x,y))){ l=Math.min(l,x); t=Math.min(t,y); rt=Math.max(rt,x); bt=Math.max(bt,y);} 
		return rt<0 ? null : new Rectangle(l,t,rt-l+1,bt-t+1);
	}
	/** The bounds of the opaque dark pixels in r (paint text's ink, not the white box HyperCard puts under it) */
	static Rectangle inkBBox(BufferedImage img, Rectangle r){
		int l=Integer.MAX_VALUE,t=Integer.MAX_VALUE,rt=-1,bt=-1;
		for(int y=Math.max(0,r.y);y<Math.min(img.getHeight(),r.y+r.height);y++) for(int x=Math.max(0,r.x);x<Math.min(img.getWidth(),r.x+r.width);x++){
			int c=img.getRGB(x,y); if(!opaque(c) || (c&0xFFFFFF)==0xFFFFFF) continue;
			l=Math.min(l,x); t=Math.min(t,y); rt=Math.max(rt,x); bt=Math.max(bt,y);}
		return rt<0 ? null : new Rectangle(l,t,rt-l+1,bt-t+1);
	}
	/** Antialiased text: half-transparent pixels, or (paint text stands on HyperCard's white box) colours between the
	 *  ink (black or the blue the test picks) and white */
	static boolean softEdges(BufferedImage img){
		for(int y=0; y<img.getHeight(); y++) for(int x=0; x<img.getWidth(); x++){ int c=img.getRGB(x,y), a=c>>>24, rgb=c&0xFFFFFF;
			if(a!=0 && a!=255 || a==255 && rgb!=0xFFFFFF && rgb!=0x0000FF && rgb!=0) return true; }
		return false;
	}
	static Rectangle bboxColor(BufferedImage img, int argb){
		int l=Integer.MAX_VALUE,t=Integer.MAX_VALUE,rt=-1,bt=-1;
		for(int y=0;y<img.getHeight();y++) for(int x=0;x<img.getWidth();x++) if(img.getRGB(x,y)==argb){ l=Math.min(l,x); t=Math.min(t,y); rt=Math.max(rt,x); bt=Math.max(bt,y);} 
		return rt<0 ? null : new Rectangle(l,t,rt-l+1,bt-t+1);
	}
	static boolean sameImage(BufferedImage a, BufferedImage b){
		if(a==null || b==null || a.getWidth()!=b.getWidth() || a.getHeight()!=b.getHeight()) return false;
		for(int y=0;y<a.getHeight();y++) for(int x=0;x<a.getWidth();x++) if(opaque(a.getRGB(x,y))!=opaque(b.getRGB(x,y))) return false;
		return true;
	}
	static int countOpaque(BufferedImage img, Rectangle r){
		int n=0; for(int y=r.y;y<r.y+r.height;y++) for(int x=r.x;x<r.x+r.width;x++) if(opaque(img.getRGB(x,y))) n++; return n;
	}

	public static void main(String[] args) throws Exception {
		if(outDir!=null) outDir.mkdirs();
		Path source = TestData.file("HyperTalk Probe.hzb").toPath();
		Path dir = Files.createTempDirectory("hzpaint");
		Path main = dir.resolve("Main.hzb");
		copyDir(source, main);
		final String mainPath = main.toString();
		if(System.getProperty("zoom")!=null) PCARD.zoomChoice = Boolean.getBoolean("zoom") ? DisplayZoom.ONE_OR_TWO : DisplayZoom.ONE;
		new Thread(() -> { try{ PCARD.main(new String[]{mainPath}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1500);
		TTalk.errorDialogForTest = () -> 0;
		TTalk.lockErrorDialogs = true;
		try{
			Set<String> only = new HashSet<>(Arrays.asList(args));
			edt(() -> { PCARD.pc.toFront(); PCARD.pc.toolbar.tb.setVisible(true); });
			sleep(500);
			log("scale="+PCARD.scale());
			newBlankBackground();
			sleep(1500);
			log("card now "+PCARD.pc.stack.curCard.name+" id="+PCARD.pc.stack.curCard.id+" parts="+PCARD.pc.stack.curCard.btnList.size()+"/"+PCARD.pc.stack.curCard.bg.btnList.size());
			if(only.isEmpty() || only.contains("card")) new CardScenarios().run();
			if(only.isEmpty() || only.contains("icon")) new IconScenarios().run();
			if(only.isEmpty() || only.contains("more")) new MoreScenarios().run();
			if(only.isEmpty() || only.contains("resedit")) new ResEditScenarios().run();
			if(only.isEmpty() || only.contains("restext")) new ResTextScenarios().run();
			if(only.isEmpty() || only.contains("menus")) new MenuScenarios().run();
			if(only.isEmpty() || only.contains("tools2")) new ToolScenarios2().run();
			if(only.isEmpty() || only.contains("cards")) new CardNavigationScenarios().run();
			if(only.isEmpty() || only.contains("tools3")) new ToolScenarios3().run();
			if(only.isEmpty() || only.contains("icon2")) new IconScenarios2().run();
			if(only.isEmpty() || only.contains("transform")) new TransformScenarios().run();
			if(only.isEmpty() || only.contains("zoom")) new ZoomScenarios().run();
			if(only.isEmpty() || only.contains("layers")) new LayerScenarios().run();
			if(only.isEmpty() || only.contains("tools4")) new ToolScenarios4().run();
		}catch(Throwable e){
			e.printStackTrace();
			problem("exception "+e);
		}finally{
			screenshot("final");
			if(problems.isEmpty()) System.out.println("Paint drive tests passed.");
			else{
				System.out.println("FAIL: "+problems.size()+" problem(s)");
				for(String p : problems) System.out.println("  - "+p);
			}
			System.exit(problems.isEmpty()?0:1);
		}
	}

	static class CardScenarios {
		void run() throws Exception {
			// Brush stroke
			chooseCardTool("Brush");
			check(PCARD.pc.tool instanceof BrushTool, "brush tool selected: "+PCARD.pc.tool);
			log("card="+PCARD.pc.mainImg.getWidth()+"x"+PCARD.pc.mainImg.getHeight());
			drag(cardPt(40,40), cardPt(120,40), 20);
			check(opaque(cardPixel(80,40)), "brush stroke painted at 80,40");
			check(!opaque(cardPixel(80,60)), "brush stroke did not paint at 80,60");
			// Line
			chooseCardTool("Line");
			drag(cardPt(40,80), cardPt(140,80), 20);
			check(opaque(cardPixel(90,80)), "line painted at 90,80");
			// Rect
			chooseCardTool("Rect");
			drag(cardPt(40,100), cardPt(100,140), 20);
			check(opaque(cardPixel(40,120)), "rect left edge at 40,120");
			check(opaque(cardPixel(70,100)), "rect top edge at 70,100");
			check(!opaque(cardPixel(70,120)), "rect interior empty at 70,120");
			// Oval
			chooseCardTool("Oval");
			drag(cardPt(120,100), cardPt(180,160), 20);
			check(opaque(cardPixel(150,100)) || opaque(cardPixel(150,101)), "oval top at 150,100");
			// Pencil
			chooseCardTool("Pencil");
			drag(cardPt(200,40), cardPt(240,40), 20);
			check(opaque(cardPixel(220,40)), "pencil at 220,40");
			// Bucket fill inside the rect
			chooseCardTool("PaintBucket");
			click(cardPt(70,120));
			check(opaque(cardPixel(60,130)), "bucket filled rect interior 60,130");
			check(!opaque(cardPixel(20,20)), "bucket did not leak outside 20,20");
			// Undo
			edt(() -> GMenuPaint.doMenu("Undo Paint")); sleep(200);
			check(!opaque(cardPixel(60,130)), "undo removed bucket fill");
			edt(() -> GMenuPaint.doMenu("Redo Paint")); sleep(200);
			check(opaque(cardPixel(60,130)), "redo restored bucket fill");
			// Keep / Revert from a script (J-Paint's filters: choose tool 4, then doMenu "Keep", "Paint"; its 戻す Reverts)
			edt(() -> { try{ TTalk.doScriptforMenu("choose tool 4\ndoMenu \"Keep\", \"Paint\""); }catch(Exception e){ throw new RuntimeException(e);} }); sleep(500);
			chooseCardTool("Pencil");
			drag(cardPt(200,60), cardPt(240,60), 20);
			check(opaque(cardPixel(220,60)), "pencil after Keep at 220,60");
			edt(() -> { try{ TTalk.doScriptforMenu("choose tool 4\ndoMenu \"Revert\", \"Paint\""); }catch(Exception e){ throw new RuntimeException(e);} }); sleep(500);
			check(!opaque(cardPixel(220,60)), "Revert drops what was painted after Keep");
			check(opaque(cardPixel(220,40)) && opaque(cardPixel(60,130)), "Revert keeps the picture as it was at Keep");
			// Eraser
			chooseCardTool("Eraser");
			drag(cardPt(40,40), cardPt(120,40), 20);
			check(!opaque(cardPixel(80,40)), "eraser cleared brush stroke at 80,40");
			// Select & move
			chooseCardTool("Select");
			drag(cardPt(30,90), cardPt(110,150), 20);
			sleep(200);
			shotWindow(PCARD.pc, "card-selected");
			drag(cardPt(70,120), cardPt(270,220), 20); // move
			sleep(300);
			check(!opaque(cardPixel(60,130)), "moved selection left source empty 60,130");
			chooseCardTool("Brush"); // commit selection
			sleep(300);
			check(opaque(cardPixel(260,230)), "moved selection committed at 260,230 (fill)");
			check(opaque(cardPixel(240,200)), "moved rect left edge at 240,200");
			shotWindow(PCARD.pc, "card-after-move");
			// Lasso
			chooseCardTool("Lasso");
			drag(cardPt(200,30), cardPt(250,50), 10);
			sleep(200);
			// Type
			chooseCardTool("Type");
			click(cardPt(40,200));
			sleep(300);
			type("AB");
			sleep(300);
			shotWindow(PCARD.pc, "card-typing");
			chooseCardTool("Brush");
			sleep(300);
			BufferedImage img = edtGet(() -> PCARD.pc.mainImg);
			check(countOpaque(img, new Rectangle(35,180,80,50))>10, "typed text committed near 40,200");
			{
				Rectangle bb = bbox(img, new Rectangle(30,170,200,80));
				log("typed AB bbox="+bb+" textSize="+PCARD.pc.textSize+" font="+PCARD.pc.textFont);
				check(bb!=null && bb.height<=PCARD.pc.textSize+4 && bb.height>=PCARD.pc.textSize/2, "typed text height matches text size (logical)");
				check(bb!=null && bb.width>=13, "both typed letters were committed (width "+(bb==null?-1:bb.width)+")");
			}
			shotWindow(PCARD.pc, "card-typed");
			// FatBits (cmd+pencil click) in the card
			chooseCardTool("Pencil");
			edt(() -> GMenuPaint.doMenu("FatBits")); sleep(500);
			log("card bit="+PCARD.pc.bit+" bitLeft="+PCARD.pc.bitLeft+" bitTop="+PCARD.pc.bitTop);
			shotWindow(PCARC(), "card-fatbits");
			int bl=(int)PCARD.pc.bitLeft, bt=(int)PCARD.pc.bitTop;
			drag(cardPt(bl+5,bt+5), cardPt(bl+15,bt+5), 10);
			check(opaque(cardPixel(bl+10,bt+5)), "pencil in fatbits at "+(bl+10)+","+(bt+5));
			edt(() -> GMenuPaint.doMenu("FatBits")); sleep(300);
			check(PCARD.pc.bit==1, "fatbits off");
			{
				Rectangle phys = edtGet(() -> PaintTool.toPhysical(new Rectangle(0,0,1,1)));
				check(phys.x==0 && phys.y==0, "after FatBits off, logical origin maps to physical origin (got "+phys.x+","+phys.y+" bitLeft="+PCARD.pc.bitLeft+")");
				// the repaint region requested by a stroke must cover the stroke
				chooseCardTool("Pencil");
				Pt a = cardPt(100,250), b2 = cardPt(140,250);
				Rectangle dirty = edtGet(() -> {
					try{
						RepaintManager rm = RepaintManager.currentManager(PCARD.pc.mainPane);
						rm.markCompletelyClean(PCARD.pc.mainPane);
						PCARD.pc.mainPane.dispatchEvent(new MouseEvent(a.c, MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, a.x, a.y, 1, false, MouseEvent.BUTTON1));
						PCARD.pc.mainPane.dispatchEvent(new MouseEvent(a.c, MouseEvent.MOUSE_DRAGGED, System.currentTimeMillis(), InputEvent.BUTTON1_DOWN_MASK, b2.x, b2.y, 1, false, MouseEvent.BUTTON1));
						PCARD.pc.mainPane.dispatchEvent(new MouseEvent(a.c, MouseEvent.MOUSE_RELEASED, System.currentTimeMillis(), 0, b2.x, b2.y, 1, false, MouseEvent.BUTTON1));
						return rm.getDirtyRegion(PCARD.pc.mainPane);
					}catch(Exception e){ throw new RuntimeException(e); }
				});
				log("dirty after pencil stroke: "+dirty);
				check(dirty.contains(new Rectangle(a.x, a.y-1, b2.x-a.x, 3)), "pencil stroke after FatBits off repaints its own area");
				chooseCardTool("Type");
				click(cardPt(100,260)); sleep(200);
				Rectangle ab = edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getBounds());
				log("type area bounds after fatbits off: "+ab+" click at "+cardPt(100,260).x+","+cardPt(100,260).y);
				check(Math.abs(ab.x-cardPt(100,260).x)<20 && Math.abs(ab.y-cardPt(100,260).y)<40, "text area appears where clicked after FatBits off");
				type("Q");
				chooseCardTool("Pencil");
			}
			// Background editing
			edt(() -> GMenuPaint.doMenu("Background")); sleep(300);
			chooseCardTool("Brush");
			drag(cardPt(300,300), cardPt(350,300), 10);
			log("bg pixel before="+Integer.toHexString(bgPixel(325,300)));
			check(bgPixel(325,300)==0xFF000000, "background brush stroke at 325,300: "+Integer.toHexString(bgPixel(325,300)));
			check(!opaque(cardPixel(325,300)), "card layer untouched by background stroke");
			edt(() -> GMenuPaint.doMenu("Undo Paint")); sleep(200);
			check(bgPixel(325,300)!=0xFF000000, "undo of background stroke: "+Integer.toHexString(bgPixel(325,300)));
			edt(() -> GMenuPaint.doMenu("Background")); sleep(300);
			check(!HZ.editBackground, "background mode off");
			// Spray, regpoly, poly, magic wand quick sanity
			chooseCardTool("SprayCan");
			drag(cardPt(300,100), cardPt(320,100), 10);
			log("spray tool="+PCARD.pc.tool+" alpha="+PaintTool.alpha+" radius="+PaintTool.sprayRadius);
			check(countOpaque(edtGet(() -> PCARD.pc.mainImg), new Rectangle(280,80,60,40))>0, "spray painted something");
			chooseCardTool("RegPoly");
			drag(cardPt(400,100), cardPt(440,130), 10);
			log("regpoly tool="+PCARD.pc.tool);
			check(countOpaque(edtGet(() -> PCARD.pc.mainImg), new Rectangle(350,50,120,120))>0, "regpoly painted something");
			shotWindow(PCARD.pc, "card-regpoly");
			chooseCardTool("MagicWand");
			click(cardPt(60,130));
			sleep(200);
			shotWindow(PCARD.pc, "card-wand");
			// double-clicks as in HyperCard (table 5-2): a shape tool toggles Draw Filled, the bucket shows and hides the Patterns
			boolean filled = edtGet(() -> PCARD.pc.fill);
			dblclick(cardToolButton("Oval"));
			check(edtGet(() -> PCARD.pc.fill) != filled, "a double-click on the oval toggles Draw Filled");
			dblclick(cardToolButton("Oval"));
			check(edtGet(() -> PCARD.pc.fill) == filled, "and again back");
			dblclick(cardToolButton("PaintBucket"));
			check(edtGet(() -> PCARD.pc.pat.popup.isVisible()), "a double-click on the bucket shows the Patterns");
			dblclick(cardToolButton("PaintBucket"));
			check(!edtGet(() -> PCARD.pc.pat.popup.isVisible()), "and again hides them");
			edt(() -> PCARD.pc.pat.popup.setVisible(false));
			chooseCardTool("Browse");
			sleep(300);
			check(PCARD.pc.tool==null, "browse tool leaves paint mode");
		}
		Window PCARC(){ return PCARD.pc; }
	}

	static class IconScenarios {
		IconEditor editor;
		Pt iconToolButton(String eng) throws Exception {
			String text = eng;
			Component c = edtGet(() -> findButton(editor.getContentPane(), text));
			if(c==null) throw new RuntimeException("no icon tool button "+eng);
			return screenOf(c, c.getWidth()/2, c.getHeight()/2);
		}
		void chooseTool(String eng) throws Exception { click(iconToolButton(eng)); sleep(300); }
		Pt pt(int x, int y) throws Exception {
			int b = edtGet(() -> editor.zoom());
			return screenOf(editor.mainPane, x*b + b/2, y*b + b/2);
		}
		int px(int x, int y) throws Exception { return edtGet(() -> editor.mainImg.getRGB(x,y)); }

		void run() throws Exception {
			// Leave the card in a paint tool so the interplay is visible
			chooseCardTool("Brush");
			sleep(200);
			drag(cardPt(10,10), cardPt(30,10), 5);
			BufferedImage cardBefore = edtGet(() -> PaintUndo.copyInto(null, PCARD.pc.mainImg));
			edt(() -> { editor = new IconEditor(PCARD.pc, PCARD.pc.stack.rsrc, "ICON", 30001); });
			sleep(1000);
			edt(() -> editor.toFront());
			sleep(400);
			log("icon editor bit="+editor.bit+" img="+editor.mainImg.getWidth()+"x"+editor.mainImg.getHeight()+" owner="+PaintTool.owner.getClass().getSimpleName());
			shotWindow(editor, "icon-open");
			check(PaintTool.owner==editor, "icon editor is owner after opening");

			chooseTool("Pencil");
			check(editor.tool instanceof PencilTool, "icon pencil selected: "+editor.tool);
			check(PCARD.pc.tool instanceof BrushTool, "card tool unchanged by icon toolbar: "+PCARD.pc.tool);
			drag(pt(2,2), pt(12,2), 10);
			check(opaque(px(7,2)), "icon pencil drew at 7,2");
			BufferedImage cardNow = edtGet(() -> PCARD.pc.mainImg);
			check(same(cardBefore, cardNow), "card image untouched by icon pencil");

			chooseTool("Brush");
			drag(pt(2,10), pt(20,10), 10);
			check(opaque(px(10,10)), "icon brush drew at 10,10");
			chooseTool("Line");
			drag(pt(2,20), pt(28,20), 10);
			check(opaque(px(15,20)), "icon line at 15,20");
			chooseTool("Rect");
			drag(pt(16,22), pt(30,30), 10);
			check(opaque(px(16,26)), "icon rect left edge 16,26");
			chooseTool("PaintBucket");
			click(pt(22,26));
			check(opaque(px(20,25)), "icon bucket filled 20,25");
			chooseTool("Eraser");
			drag(pt(2,10), pt(20,10), 10);
			check(!opaque(px(10,10)), "icon eraser cleared 10,10");
			edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Undo Paint"))); sleep(200);
			check(opaque(px(10,10)), "icon undo restored 10,10");

			// select and move
			chooseTool("Select");
			drag(pt(15,21), pt(31,31), 10);
			sleep(200);
			shotWindow(editor, "icon-selected");
			drag(pt(22,26), pt(6,26), 10);
			sleep(300);
			chooseTool("Pencil");
			sleep(300);
			check(opaque(px(4,25)), "moved icon selection committed at 4,25");
			check(!opaque(px(28,29)), "moved icon selection source cleared 28,29");
			shotWindow(editor, "icon-moved");

			// Zoom buttons
			int before = editor.zoom();
			edt(() -> editor.setZoom(before*2)); sleep(400);
			shotWindow(editor, "icon-zoomin");
			drag(pt(1,30), pt(6,30), 6);
			check(opaque(px(3,30)), "pencil after zoom-in at 3,30");
			edt(() -> editor.setZoom(before)); sleep(400);

			// Type in the icon editor (on a blank icon so the preview can be measured)
			edt(() -> { PaintTool.clearImage(editor.mainImg); editor.mainPane.repaint(); });
			chooseTool("Type");
			click(pt(2,4));
			sleep(300);
			type("X");
			sleep(300);
			shotWindow(editor, "icon-typing");
			Rectangle areaB = edtGet(() -> ((TypeTool)editor.tool).area.getBounds());
			BufferedImage iconPre = edtGet(() -> PaintUndo.copyInto(null, editor.mainImg));
			// preview as displayed (physical) -> logical bbox of the dark pixels inside the text area
			// the preview as drawn while the window is inactive (MyTextArea's own drawing) and, when this
			// process has the focus, as drawn by Swing while typing: both must match the committed pixels
			java.util.function.Function<Boolean,Rectangle> measure = forceOwnDraw -> {
				try{ return edtGet(() -> {
					MyTextArea area = ((TypeTool)editor.tool).area;
					area.getCaret().setVisible(false);
					boolean saved = area.fldData.useMyDraw;
					if(forceOwnDraw) area.fldData.useMyDraw = true;
					BufferedImage pane = new BufferedImage(editor.mainPane.getWidth(), editor.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
					Graphics2D g = pane.createGraphics(); editor.mainPane.paint(g); g.dispose();
					area.fldData.useMyDraw = saved;
					int l=1<<20,t=1<<20,r=-1,b=-1;
					for(int y=areaB.y;y<Math.min(pane.getHeight(),areaB.y+areaB.height);y++) for(int x=areaB.x;x<Math.min(pane.getWidth(),areaB.x+areaB.width);x++){
						int c = pane.getRGB(x,y); if(iconPre.getRGB(x/editor.zoom(),y/editor.zoom())!=0) continue;
						if((c&0xff)<0x80 && ((c>>8)&0xff)<0x80){ l=Math.min(l,x); t=Math.min(t,y); r=Math.max(r,x); b=Math.max(b,y);} }
					return r<0 ? null : new Rectangle(l/editor.zoom(), t/editor.zoom(), (r-l)/editor.zoom()+1, (b-t)/editor.zoom()+1);
				}); }catch(Exception e){ throw new RuntimeException(e); }
			};
			Rectangle previewBB = measure.apply(true);
			boolean areaFocused = edtGet(() -> ((TypeTool)editor.tool).area.isFocusOwner());
			Rectangle swingBB = areaFocused ? measure.apply(false) : null;
			log("icon preview dark bbox (logical) own-draw="+previewBB+" swing="+swingBB+" focused="+areaFocused);
			if(swingBB!=null) check(previewBB!=null && Math.abs(swingBB.x-previewBB.x)<=1 && Math.abs(swingBB.y-previewBB.y)<=1 && Math.abs(swingBB.width-previewBB.width)<=2, "inactive-window preview matches the typing preview: "+swingBB+" vs "+previewBB);
			chooseTool("Pencil");
			sleep(300);
			shotWindow(editor, "icon-typed");
			{
				BufferedImage now = edtGet(() -> editor.mainImg);
				Rectangle bb = null; int l=99,t=99,r=-1,b=-1;
				for(int y=0;y<32;y++) for(int x=0;x<32;x++) if(now.getRGB(x,y)!=iconPre.getRGB(x,y)){ l=Math.min(l,x); t=Math.min(t,y); r=Math.max(r,x); b=Math.max(b,y);} 
				if(r>=0) bb=new Rectangle(l,t,r-l+1,b-t+1);
				log("icon typed X changed bbox="+bb+" preview area="+areaB+" bit="+editor.bit+" textSize="+PCARD.pc.textSize);
				// the committed text is rasterised without antialiasing (Paint > Antialias off), so its dark
				// bbox can be a pixel or two inside the 32x preview's: allow 2
				check(bb!=null && previewBB!=null && Math.abs(bb.x-previewBB.x)<=2 && Math.abs(bb.y-previewBB.y)<=2, "icon text lands where the preview was");
				check(bb!=null && previewBB!=null && Math.abs(bb.width-previewBB.width)<=2 && Math.abs(bb.height-previewBB.height)<=2, "icon text has the preview's size");
				check(bb!=null && bb.height<=PCARD.pc.textSize+2, "icon text height is logical text size, not scaled");
			}

			// Double-click toolbar buttons in the icon editor (options / select all / lasso all / fatbits)
			dblclick(iconToolButton("Select"));
			sleep(400);
			check(editor.tool instanceof SelectTool && editor.floating!=null, "icon double-click select = select all");
			check(PCARD.pc.tool instanceof BrushTool, "card tool unchanged by icon dblclick select: "+PCARD.pc.tool);
			shotWindow(editor, "icon-selectall");
			chooseTool("Pencil");
			dblclick(iconToolButton("Lasso"));
			sleep(400);
			check(PCARD.pc.tool instanceof BrushTool, "card tool unchanged by icon dblclick lasso: "+PCARD.pc.tool);
			check(editor.tool instanceof LassoTool, "icon dblclick lasso selects lasso in icon: "+editor.tool);
			check(PaintTool.owner==editor, "owner still icon after lasso dblclick: "+PaintTool.owner.getClass().getSimpleName());
			shotWindow(editor, "icon-lassoall");
			chooseTool("Pencil");
			dblclick(iconToolButton("Pencil"));
			sleep(400);
			log("after pencil dblclick icon bit="+editor.bit+" card bit="+PCARD.pc.bit);
			check(PCARD.pc.bit==1, "card fatbits untouched by icon pencil dblclick");
			dblclick(iconToolButton("Pencil"));
			sleep(400);
			dblclick(iconToolButton("Eraser"));
			sleep(400);
			check(PaintTool.isAllTransparent(editor.mainImg), "icon dblclick eraser clears icon");
			check(same(cardBefore, edtGet(() -> PCARD.pc.mainImg)), "card image untouched by icon eraser dblclick");
			edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Undo Paint"))); sleep(200);
			check(!PaintTool.isAllTransparent(editor.mainImg), "undo after eraser dblclick");
			// Options popup on brush (right-click)
			rightClick(iconToolButton("Brush")); sleep(300);
			edt(() -> { for(Window w : Window.getWindows()) if(w instanceof JWindow && w.isVisible() && w!=PCARD.pc.toolbar.tb) log("popup window "+w); });
			edt(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()); sleep(200);

			// Now go back to the card and paint; the icon must not change
			BufferedImage iconBefore = edtGet(() -> PaintUndo.copyInto(null, editor.mainImg));
			edt(() -> PCARD.pc.toFront()); sleep(500);
			chooseCardTool("Brush");
			drag(cardPt(400,300), cardPt(450,300), 10);
			check(opaque(cardPixel(425,300)), "card brush after icon editor at 425,300");
			check(same(iconBefore, edtGet(() -> editor.mainImg)), "icon untouched by card brush");
			shotWindow(PCARD.pc, "card-after-icon");
			// back to icon: draw again
			edt(() -> editor.toFront()); sleep(500);
			chooseTool("Pencil");
			drag(pt(1,1), pt(1,8), 6);
			check(opaque(px(1,5)), "icon pencil after returning at 1,5");
			// undo in the icon editor from its own menu via keyboard? Use menu listener
			// close editor and save
			edt(() -> { editor.save(); editor.dispose(); });
			sleep(500);
			check(PCARD.pc.stack.rsrc.getImage(30001, "ICON").getRGB(1,5)!=0, "saved icon has the pencil pixel");
			// card still paints after the editor closed
			chooseCardTool("Pencil");
			drag(cardPt(400,320), cardPt(450,320), 10);
			check(opaque(cardPixel(425,320)), "card pencil after icon editor closed");
			chooseCardTool("Browse");
		}
		static boolean same(BufferedImage a, BufferedImage b){
			if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight()) return false;
			for(int y=0;y<a.getHeight();y++) for(int x=0;x<a.getWidth();x++) if(a.getRGB(x,y)!=b.getRGB(x,y)) return false;
			return true;
		}
	}

	static class MoreScenarios {
		IconEditor editor;
		Pt iconToolButton(String eng) throws Exception {
			Component c = edtGet(() -> findButton(editor.getContentPane(), eng));
			if(c==null) throw new RuntimeException("no icon tool button "+eng);
			return screenOf(c, c.getWidth()/2, c.getHeight()/2);
		}
		void chooseTool(String eng) throws Exception { click(iconToolButton(eng)); sleep(300); }
		Pt pt(int x, int y) throws Exception { int b = edtGet(() -> editor.zoom()); return screenOf(editor.mainPane, x*b + b/2, y*b + b/2); }
		int px(int x, int y) throws Exception { return edtGet(() -> editor.mainImg.getRGB(x,y)); }
		void iconMenu(String cmd) throws Exception { edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, cmd))); sleep(200); }
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }

		void run() throws Exception {
			// fresh blank card
			newBlankBackground();
			sleep(1200);
			// a. text then undo/redo
			chooseCardTool("Type");
			click(cardPt(50,50)); sleep(200); type("Hi");
			chooseCardTool("Pencil"); sleep(200);
			check(countOpaque(edtGet(() -> PCARD.pc.mainImg), new Rectangle(50,50,40,20))>5, "text committed");
			cardMenu("Undo Paint");
			check(countOpaque(edtGet(() -> PCARD.pc.mainImg), new Rectangle(50,50,40,20))==0, "undo removes text");
			cardMenu("Redo Paint");
			check(countOpaque(edtGet(() -> PCARD.pc.mainImg), new Rectangle(50,50,40,20))>5, "redo restores text");
			// b. rect + select + flip horizontal (selection) + commit
			chooseCardTool("Rect");
			drag(cardPt(100,100), cardPt(160,140), 10);
			chooseCardTool("Line");
			drag(cardPt(100,100), cardPt(160,140), 10); // diagonal from top-left to bottom-right
			check(opaque(cardPixel(130,120)), "diagonal drawn");
			chooseCardTool("Select");
			drag(cardPt(95,95), cardPt(166,146), 10);
			cardMenu("Flip Horizontal");
			shotWindow(PCARD.pc, "more-flipped-selection");
			chooseCardTool("Pencil"); sleep(300);
			check(opaque(cardPixel(130,120)), "flipped diagonal still crosses centre");
			check(opaque(cardPixel(116,130)) || opaque(cardPixel(117,130)) || opaque(cardPixel(115,130)), "flipped diagonal now runs bottom-left (116,130)");
			check(!opaque(cardPixel(110,110)) , "old diagonal direction cleared (110,110)");
			// c. pasteAsSelection then move and commit
			BufferedImage stamp = new BufferedImage(20,10,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<10;y++) for(int x=0;x<20;x++) stamp.setRGB(x,y,0xFFFF0000);
			edt(() -> PaintTool.pasteAsSelection(stamp)); sleep(300);
			check(PCARD.pc.tool instanceof SelectTool && PCARD.pc.floating!=null, "paste creates floating selection");
			Rectangle mr = edtGet(() -> PCARD.pc.floating.bounds());
			log("pasted moveRect="+mr);
			check(mr.x==0 && mr.y==0, "pasted selection at origin when not in FatBits");
			drag(cardPt(10,5), cardPt(210,305), 10); sleep(200);
			chooseCardTool("Pencil"); sleep(300);
			check(cardPixel(210,305)==0xFFFF0000, "pasted stamp committed at 210,305: "+Integer.toHexString(cardPixel(210,305)));
			check(!opaque(cardPixel(10,5)), "pasted stamp not left at origin");
			// d. lasso move
			chooseCardTool("Lasso");
			dragPath(cardPt(195,295), cardPt(240,295), cardPt(240,325), cardPt(195,325), cardPt(195,295)); sleep(200);
			log("lasso move="+(PCARD.pc.floating!=null));
			shotWindow(PCARD.pc, "more-lasso");
			drag(cardPt(210,305), cardPt(310,205), 10); sleep(200);
			shotWindow(PCARD.pc, "more-lasso-moved");
			log("lasso position="+PCARD.pc.floating.position()+" srcRect="+((LassoTool)PCARD.pc.tool).getSelectedRect());
			chooseCardTool("Pencil"); sleep(300);
			log("red bbox after lasso commit="+bboxColor(edtGet(() -> PCARD.pc.mainImg), 0xFFFF0000));
			shotWindow(PCARD.pc, "more-lasso-committed");
			check(cardPixel(310,205)==0xFFFF0000, "lasso moved stamp to 310,205: "+Integer.toHexString(cardPixel(310,205)));
			check(!opaque(cardPixel(215,310)), "lasso source cleared");
			// e. FatBits + select + move at current scale
			edt(() -> { PaintTool.lastx[0]=300; PaintTool.lasty[0]=200; GMenuPaint.doMenu("FatBits"); }); sleep(400);
			log("fatbits bit="+PCARD.pc.bit+" left="+PCARD.pc.bitLeft+" top="+PCARD.pc.bitTop);
			chooseCardTool("Select");
			drag(cardPt(298,198), cardPt(322,212), 10); sleep(200);
			drag(cardPt(310,205), cardPt(320,200), 10); sleep(200);
			chooseCardTool("Pencil"); sleep(300);
			check(cardPixel(320,200)==0xFFFF0000, "fatbits select move committed: "+Integer.toHexString(cardPixel(320,200)));
			check(!opaque(cardPixel(300,197)), "fatbits select move cleared source");
			edt(() -> GMenuPaint.doMenu("FatBits")); sleep(300);
			check(PCARD.pc.bit==1 && PCARD.pc.bitLeft==0 && PCARD.pc.bitTop==0, "leaving fatbits resets offsets");
			// f. browse and back keeps pixels
			BufferedImage before = edtGet(() -> PaintUndo.copyInto(null, PCARD.pc.mainImg));
			chooseCardTool("Browse"); sleep(500);
			chooseCardTool("Brush"); sleep(500);
			{
				BufferedImage after = edtGet(() -> PCARD.pc.mainImg);
				int n=0; StringBuilder sb=new StringBuilder();
				for(int y=0;y<before.getHeight();y++) for(int x=0;x<before.getWidth();x++) if(before.getRGB(x,y)!=after.getRGB(x,y) && ((before.getRGB(x,y)>>>24)!=0 || (after.getRGB(x,y)>>>24)!=0)){ if(n<8) sb.append(" ("+x+","+y+") "+Integer.toHexString(before.getRGB(x,y))+"->"+Integer.toHexString(after.getRGB(x,y))); n++; }
				log("browse round trip diffs="+n+sb);
				check(n==0, "card picture survives browse round trip");
			}
			// g. floating selection on the card, open the icon editor, come back
			chooseCardTool("Select");
			drag(cardPt(300,185), cardPt(345,225), 10); sleep(200);
			drag(cardPt(320,200), cardPt(420,215), 10); sleep(200);
			check(PCARD.pc.floating!=null, "card has floating selection");
			edt(() -> { editor = new IconEditor(PCARD.pc, PCARD.pc.stack.rsrc, "ICON", 30001); }); sleep(800);
			check(PaintTool.owner==editor, "icon editor owns after open");
			chooseTool("Pencil");
			drag(pt(0,0), pt(5,0), 5);
			check(opaque(px(2,0)), "icon pencil while card selection floats");
			edt(() -> PCARD.pc.toFront()); sleep(400);
			// clicking on the card canvas with select tool outside the selection commits it
			check(PCARD.pc.tool instanceof SelectTool && PCARD.pc.floating!=null, "card selection still floating after icon edit");
			click(cardPt(20,300)); sleep(300);
			check(cardPixel(420,215)==0xFFFF0000 || cardPixel(421,216)==0xFFFF0000, "card selection committed at 420,215: "+Integer.toHexString(cardPixel(420,215)));
			shotWindow(PCARD.pc, "more-card-after-icon");
			// h. icon: Select All via menu, drag, commit
			edt(() -> editor.toFront()); sleep(300);
			edt(() -> { PaintTool.clearImage(editor.mainImg); editor.mainImg.setRGB(3,3,0xFF000000); editor.mainPane.repaint(); });
			chooseTool("Pencil");
			iconMenu("Select All");
			check(editor.tool instanceof SelectTool && editor.floating!=null, "icon select all floats");
			drag(pt(10,10), pt(20,15), 8); sleep(200);
			chooseTool("Pencil"); sleep(300);
			check(px(13,8)==0xFF000000, "icon select-all moved pixel to 13,8: "+Integer.toHexString(px(13,8)));
			check(!opaque(px(3,3)), "icon select-all source cleared");
			// i. icon: flip whole without selection, undo
			iconMenu("Flip Horizontal");
			check(px(31-13,8)==0xFF000000, "icon flip horizontal");
			iconMenu("Undo Paint");
			check(px(13,8)==0xFF000000 && !opaque(px(31-13,8)), "icon flip undo");
			iconMenu("Rotate Left");
			shotWindow(editor, "more-icon-rotated");
			iconMenu("Undo Paint");
			check(px(13,8)==0xFF000000, "icon rotate undo");
			// j. paste into the icon editor (scrolled canvas)
			// 大きな画面では32倍のキャンバスまでウインドウ内に収まり、スクロール
			// 値が0へ丸められる。テスト用に表示領域を狭めてスクロール可能にする。
			edt(() -> { editor.setSize(620, 520); editor.validate(); editor.setZoom(32); }); sleep(300);
			edt(() -> { editor.scrollpane.getHorizontalScrollBar().setValue(8*32); editor.scrollpane.getVerticalScrollBar().setValue(8*32); }); sleep(300);
			check(editor.scrollpane.getHorizontalScrollBar().getValue()==8*32 &&
				editor.scrollpane.getVerticalScrollBar().getValue()==8*32,
				"icon paste test has a scrolled viewport");
			BufferedImage stamp2 = new BufferedImage(4,4,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<4;y++) for(int x=0;x<4;x++) stamp2.setRGB(x,y,0xFF0000FF);
			edt(() -> { PaintTool.owner = editor; PaintTool.pasteAsSelection(stamp2); }); sleep(300);
			Rectangle mr2 = edtGet(() -> editor.floating.bounds());
			log("icon paste moveRect="+mr2+" hscroll="+editor.scrollpane.getHorizontalScrollBar().getValue());
			check(mr2.x==8 && mr2.y==8, "icon paste lands in the visible (scrolled) area");
			chooseTool("Pencil"); sleep(300);
			check(px(9,9)==0xFF0000FF, "icon paste committed at 9,9");
			edt(() -> editor.setZoom(16)); sleep(300);
			// k. cmd-click pencil toggles icon zoom, not the card
			GUI.key[14]=1; click(pt(1,1)); GUI.key[14]=0; sleep(300);
			log("after cmd-click icon bit="+editor.bit+" card bit="+PCARD.pc.bit);
			check(editor.bit==1 && PCARD.pc.bit==1, "cmd-click pencil zooms the icon only");
			GUI.key[14]=1; click(pt(1,1)); GUI.key[14]=0; sleep(300);
			check(editor.bit>1, "cmd-click pencil zooms back in");
			// m. option popups from the icon toolbar
			rightClick(iconToolButton("Brush")); sleep(300);
			boolean popup = edtGet(() -> javax.swing.MenuSelectionManager.defaultManager().getSelectedPath().length>0);
			check(popup, "brush options popup opens from the icon toolbar");
			edt(() -> javax.swing.MenuSelectionManager.defaultManager().clearSelectedPath()); sleep(200);
			// l. close via window closing
			edt(() -> editor.dispatchEvent(new WindowEvent(editor, WindowEvent.WINDOW_CLOSING))); sleep(500);
			edt(() -> editor.dispose()); sleep(300);
			log("owner after icon close="+(PaintTool.owner==null?"null":PaintTool.owner.getClass().getSimpleName()));
			chooseCardTool("Pencil");
			drag(cardPt(400,320), cardPt(450,320), 10);
			check(opaque(cardPixel(425,320)), "card pencil after icon window closed");
			cardMenu("Undo Paint");
			check(!opaque(cardPixel(425,320)), "card undo after icon window closed");
			chooseCardTool("Browse");
		}
	}

	/** Icon editor opened the way users do it: Icon… resource window, double-click an icon, while the card is in browse mode. */
	// STR/TEXT item editor: an ID already in use is refused, typing survives an encoding change, Close asks about
	// unapplied changes; the type window's Delete menu item works in every UI language (ja: Delete/Clear are both 消去);
	// a new type from the index opens in front
	static class ResTextScenarios {
		ResTypeEditor res;
		static Window visible(java.util.function.Predicate<Window> p) throws Exception {
			return edtGet(() -> { for(Window w : Window.getWindows()) if(w.isVisible() && p.test(w)) return w; return null; });
		}
		static Window waitFor(java.util.function.Predicate<Window> p) throws Exception {
			for(int i=0; i<50; i++){ Window w = visible(p); if(w!=null) return w; sleep(100); }
			return null;
		}
		static AbstractButton buttonText(Container root, String text){
			for(Component c : root.getComponents()){
				if(c instanceof AbstractButton && text.equals(((AbstractButton)c).getText())) return (AbstractButton)c;
				if(c instanceof Container){ AbstractButton r = buttonText((Container)c, text); if(r!=null) return r; }
			}
			return null;
		}
		static boolean hasOptionPane(Container root){
			for(Component c : root.getComponents()){
				if(c instanceof JOptionPane) return true;
				if(c instanceof Container && hasOptionPane((Container)c)) return true;
			}
			return false;
		}
		static Object field(Object o, String name) throws Exception {
			java.lang.reflect.Field f = o.getClass().getDeclaredField(name); f.setAccessible(true); return f.get(o);
		}
		String data(int id) throws Exception { return new String(Files.readAllBytes(new File(res.rsrc.getFilePathAll(id,"TEXT")).toPath())); }
		StrResourceEditor open(int id) throws Exception {
			SwingUtilities.invokeLater(() -> new StrResourceEditor((StrTypeEditor)res, res.rsrc.getResource1(id,"TEXT")));
			return (StrResourceEditor)waitFor(w -> w instanceof StrResourceEditor);
		}
		// clicks a button of a modal dialog later (its action may open another modal dialog)
		static void clickLater(Container root, String text){
			AbstractButton b = buttonText(root, text);
			if(b==null) throw new RuntimeException("no button "+text);
			SwingUtilities.invokeLater(b::doClick);
		}
		static String t(String english){ return PCARDFrame.pc.intl.getText(english); }
		static String dt(String english){ return PCARDFrame.pc.intl.getDialogText(english); }

		void run() throws Exception {
			log("ui Delete="+t("Delete")+" -> "+PCARDFrame.pc.intl.getEngText(t("Delete")));
			edt(() -> { res = new ResEdit(PCARD.pc, "TEXT", null).child; }); sleep(500);
			edt(() -> {
				try {
					Files.write(res.rsrc.fileToWrite("TEXT_128.data").toPath(), "aaa".getBytes());
					Files.write(res.rsrc.fileToWrite("TEXT_129.data").toPath(), "bbb".getBytes());
				} catch(java.io.IOException e){ throw new RuntimeException(e); }
				res.rsrc.addResource(128, "TEXT", "a", "TEXT_128.data");
				res.rsrc.addResource(129, "TEXT", "b", "TEXT_129.data");
				res.reload();
			});
			// 1: renumbering 128 to the existing 129 is refused and leaves 129 alone
			StrResourceEditor ed = open(128);
			check(ed!=null, "TEXT item editor opened");
			if(ed==null) return;
			JTextField idField = (JTextField)field(ed, "idField");
			JTextArea area = (JTextArea)field(ed, "textArea");
			JComboBox<?> enc = (JComboBox<?>)field(ed, "encodingCombo");
			edt(() -> { idField.setText("129"); area.setText("changed"); });
			clickLater(ed, t("Apply to Resource"));
			Window msg = waitFor(w -> w instanceof JDialog && hasOptionPane((Container)w));
			check(msg!=null, "ID already in use: message shown");
			if(msg!=null) edt(() -> buttonText(msg, UIManager.getString("OptionPane.okButtonText")).doClick());
			sleep(200);
			check(data(129).equals("bbb") && res.rsrc.getResource1(129,"TEXT").name.equals("b"), "TEXT 129 not overwritten by the renumbered 128");
			check(data(128).equals("aaa") && res.rsrc.getResource1(128,"TEXT")!=null, "TEXT 128 unchanged after the refused apply");
			// 2: changing the encoding after typing keeps the typed text
			edt(() -> enc.setSelectedIndex((enc.getSelectedIndex()+1) % enc.getItemCount())); sleep(100);
			check(edtGet(() -> area.getText()).equals("changed"), "typed text kept on an encoding change");
			// 3: Close with unapplied changes asks; Cancel keeps the editor, Don't Apply closes it
			edt(() -> idField.setText("128"));
			clickLater(ed, t("Close"));
			Window ask1 = waitFor(w -> w instanceof GDialog);
			check(ask1!=null, "Close with unapplied changes asks");
			if(ask1!=null) edt(() -> buttonText(ask1, dt("Cancel")).doClick());
			sleep(300);
			check(ed.isDisplayable(), "Cancel keeps the item editor open");
			clickLater(ed, t("Close"));
			Window ask2 = waitFor(w -> w instanceof GDialog);
			if(ask2!=null) edt(() -> buttonText(ask2, dt("Don't Apply")).doClick());
			sleep(300);
			check(!ed.isDisplayable(), "Don't Apply closes the item editor");
			check(data(128).equals("aaa"), "Don't Apply leaves the resource");
			// unchanged: Close needs no question
			StrResourceEditor ed2 = open(128);
			clickLater(ed2, t("Close")); sleep(500);
			check(!ed2.isDisplayable() && visible(w -> w instanceof GDialog)==null, "Close without changes closes at once");
			// Apply from the question
			StrResourceEditor ed3 = open(128);
			edt(() -> { try{ ((JTextArea)field(ed3, "textArea")).setText("zzz"); }catch(Exception e){ throw new RuntimeException(e);} });
			clickLater(ed3, t("Close"));
			Window ask3 = waitFor(w -> w instanceof GDialog);
			if(ask3!=null) edt(() -> buttonText(ask3, t("Apply to Resource")).doClick());
			sleep(300);
			check(!ed3.isDisplayable() && data(128).equals("zzz"), "Apply from the Close question applies and closes");
			// 4: Edit > Delete (消去 in Japanese) removes the selected resource
			edt(() -> res.selectIds(new int[]{129}));
			JMenuItem del = edtGet(() -> {
				JMenu m = res.getJMenuBar().getMenu(1);
				for(int i=0; i<m.getItemCount(); i++) if(m.getItem(i)!=null && m.getItem(i).getText().equals(t("Delete"))) return m.getItem(i);
				return null;
			});
			check(del!=null, "type window has the Delete menu item");
			if(del!=null) edt(del::doClick);
			check(res.rsrc.getResource1(129,"TEXT")==null && res.rsrc.getResource1(128,"TEXT")!=null, "Delete menu item removes the selected resource");
			// 5: a new type from the index opens in front of the index
			ResEditIndex[] index = new ResEditIndex[1];
			edt(() -> { try{ Desktop.getDesktop().requestForeground(true); }catch(Exception e){} });
			edt(() -> { index[0] = new ResEditIndex(PCARD.pc); }); sleep(800);
			log("index active before="+index[0].isActive());
			// "in front" = the last window here to become active: when the dialog closes the index gets the focus back and the
			// new type window takes it a few ms later. It stays the app's key window when another app comes to the front (the
			// user working elsewhere), which leaves no window here active - isActive() alone failed then
			java.util.concurrent.atomic.AtomicReference<Window> lastActive = new java.util.concurrent.atomic.AtomicReference<>();
			AWTEventListener activation = e -> { if(e.getID()==WindowEvent.WINDOW_ACTIVATED) lastActive.set(((WindowEvent)e).getWindow()); };
			Toolkit.getDefaultToolkit().addAWTEventListener(activation, AWTEvent.WINDOW_EVENT_MASK);
			SwingUtilities.invokeLater(() -> new NewResourceTypeDialog(index[0]));
			NewResourceTypeDialog nd = (NewResourceTypeDialog)waitFor(w -> w instanceof NewResourceTypeDialog);
			check(nd!=null, "New Resource Type dialog opened");
			if(nd!=null){
				edt(() -> nd.typeCombo.getEditor().setItem("STR#"));
				edt(() -> buttonText(nd, dt("OK")).doClick());
				Window strList = waitFor(w -> w instanceof StrTypeEditor && ((StrTypeEditor)w).type.equals("STR#"));
				check(strList!=null, "new type window opened");
				// wait for the activation (slower on a busy machine) instead of a fixed time; while another app is in front,
				// ask once a second for this one to come back (macOS then activates its key window)
				for(int i=0; i<50 && strList!=null && lastActive.get()!=strList; i++){
					if(i%10==9 && edtGet(() -> KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow())==null)
						edt(() -> { try{ Desktop.getDesktop().requestForeground(true); }catch(Exception e){} });
					sleep(100);
				}
				sleep(500); // a late hand-back to the index would show here
				Toolkit.getDefaultToolkit().removeAWTEventListener(activation);
				Window last = lastActive.get();
				log("new type active="+(strList!=null && strList.isActive())+" index active="+index[0].isActive()+" last active="+(last==null ? null : last.getClass().getSimpleName()));
				check(strList!=null && last==strList && !index[0].isActive(), "new type window is in front of the index");
			}
			edt(() -> { res.session.discard(); for(Window w : new ArrayList<Window>(res.session.windows)) w.dispose(); });
			sleep(300);
		}
	}

	static class ResEditScenarios {
		IconEditor editor;
		ResTypeEditor res;
		Pt iconToolButton(String eng) throws Exception {
			Component c = edtGet(() -> findButton(editor.getContentPane(), eng));
			if(c==null) throw new RuntimeException("no icon tool button "+eng);
			return screenOf(c, c.getWidth()/2, c.getHeight()/2);
		}
		void chooseTool(String eng) throws Exception { click(iconToolButton(eng)); sleep(300); }
		Pt pt(int x, int y) throws Exception { int b = edtGet(() -> editor.zoom()); return screenOf(editor.mainPane, x*b + b/2, y*b + b/2); }
		int px(int x, int y) throws Exception { return edtGet(() -> editor.mainImg.getRGB(x,y)); }
		void iconMenu(String cmd) throws Exception { edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, cmd))); sleep(200); }

		void run() throws Exception {
			chooseCardTool("Browse"); sleep(300);
			check(PCARD.pc.tool==null, "card in browse mode");
			edt(() -> { res = new ResEdit(PCARD.pc, "ICON", null).child; }); sleep(800);
			Component btn = edtGet(() -> findButton(res.getContentPane(), "30001"));
			check(btn!=null, "resource window lists ICON 30001");
			BufferedImage before = PCARD.pc.stack.rsrc.getImage(30001, "ICON");
			Pt bp = screenOf(btn, btn.getWidth()/2, btn.getHeight()/2);
			dblclick(bp); sleep(1000);
			edt(() -> { for(Window w : Window.getWindows()) if(w instanceof IconEditor && w.isVisible()) editor = (IconEditor)w; });
			check(editor!=null, "double-click opened the icon editor");
			if(editor==null) return;
			log("editor bit="+editor.bit+" owner="+PaintTool.owner.getClass().getSimpleName()+" tool="+editor.tool);
			check(PaintTool.owner==editor, "icon editor owns the paint tools after opening from the resource window");
			shotWindow(editor, "resedit-icon-open");
			// draw
			chooseTool("Pencil");
			drag(pt(0,31), pt(31,31), 8);
			check(opaque(px(15,31)), "pencil in editor from resource window");
			chooseTool("Brush");
			drag(pt(0,0), pt(31,0), 8);
			check(opaque(px(15,0)), "brush in editor from resource window");
			iconMenu("Undo Paint");
			check(!opaque(px(15,0)), "undo in editor from resource window");
			chooseTool("Eraser");
			drag(pt(0,31), pt(31,31), 8);
			check(!opaque(px(15,31)), "eraser in editor from resource window");
			// single-cell precision at 16x: click the centre of cell (5,5)
			edt(() -> { for(int y=3;y<9;y++) for(int x=3;x<9;x++) editor.mainImg.setRGB(x,y,0xFF000000); editor.mainPane.repaint(); });
			click(pt(5,5)); sleep(200);
			check(!opaque(px(5,5)), "eraser at 16x clears the cell under the pointer");
			check(opaque(px(6,6)) && opaque(px(4,4)) && opaque(px(6,5)) && opaque(px(5,6)), "eraser at 16x leaves the neighbours");
			// and at 8x the 2x2 block around the pointer
			edt(() -> editor.setZoom(8)); sleep(300);
			click(pt(5,5)); sleep(200);
			log("8x eraser cells: "+opaque(px(4,4))+" "+opaque(px(5,5))+" "+opaque(px(6,6))+" "+opaque(px(7,7)));
			check(!opaque(px(5,5)) && !opaque(px(6,6)) && opaque(px(7,7)) && opaque(px(4,4)), "eraser at 8x clears a 2x2 block near the pointer");
			edt(() -> editor.setZoom(16)); sleep(300);
			// FatBits menu toggles the zoom
			int b0 = editor.zoom();
			iconMenu("FatBits");
			check(editor.bit==1, "FatBits menu zooms out (bit="+editor.bit+")");
			iconMenu("FatBits");
			check(editor.bit>1, "FatBits menu zooms back in (bit="+editor.bit+")");
			// double-click the pencil button
			dblclick(iconToolButton("Pencil")); sleep(300);
			check(editor.bit==1, "pencil double-click zooms out (bit="+editor.bit+")");
			dblclick(iconToolButton("Pencil")); sleep(300);
			check(editor.bit>1, "pencil double-click zooms in (bit="+editor.bit+")");
			// type text and close via the menu (save)
			chooseTool("Type");
			click(pt(2,10)); sleep(200); type("Z");
			iconMenu("Close"); sleep(500);
			check(!editor.isDisplayable(), "Close menu disposed the editor");
			// Close commits the editor into the session's working copy; the stack itself is untouched until Save
			BufferedImage staged = res.rsrc.getImage(30001, "ICON");
			check(staged!=null && countOpaque(staged, new Rectangle(0,8,32,14))>3, "typed text kept in the working copy on Close");
			check(res.session.isDirty(), "resource session is dirty after the editor closed");
			BufferedImage untouched = PCARD.pc.stack.rsrc.getImage(30001, "ICON");
			check(sameImage(before, untouched), "stack icon unchanged before Save");
			edt(() -> res.save()); sleep(500);
			check(!res.session.isDirty(), "Save cleared the dirty flag");
			BufferedImage saved = PCARD.pc.stack.rsrc.getImage(30001, "ICON");
			check(saved!=null && countOpaque(saved, new Rectangle(0,8,32,14))>3, "typed text saved into the icon on Save");
			check(saved!=null && !opaque(saved.getRGB(15,31)), "erased row saved");
			log("owner after close="+(PaintTool.owner==null?"null":PaintTool.owner.getClass().getSimpleName()));
			// card still works in browse mode -> paint
			edt(() -> res.dispose()); sleep(300);
			chooseCardTool("Pencil"); sleep(300);
			drag(cardPt(50,50), cardPt(90,50), 8);
			check(opaque(cardPixel(70,50)), "card pencil after the resource-window editor closed");
			chooseCardTool("Browse");
		}
	}

	static void logMenuBar(String when) throws Exception {
		edt(() -> {
			JMenuBar mb = PCARD.pc.getJMenuBar();
			StringBuilder sb = new StringBuilder(when+": menubar="+(mb==null?"null":(mb.isVisible()+" "+mb.getMenuCount()+" "+mb.getBounds())));
			if(mb!=null) for(int i=0;i<mb.getMenuCount();i++) sb.append(" ["+mb.getMenu(i).getText()+"]");
			log(sb.toString());
		});
	}

	/** Paint menu commands on rectangular, lasso and wand selections, and on the whole picture. */
	static class MenuScenarios {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		BufferedImage img() throws Exception { return edtGet(() -> PCARD.pc.mainImg); }
		void blank() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
		}
		// a black 40x20 box at (100,100) with a white 4x4 hole near its top-left corner (asymmetric)
		void drawBox() throws Exception {
			edt(() -> {
				PaintTool.clearImage(PCARD.pc.mainImg);
				for(int y=100;y<120;y++) for(int x=100;x<140;x++) PCARD.pc.mainImg.setRGB(x,y,0xFF000000);
				for(int y=102;y<106;y++) for(int x=102;x<106;x++) PCARD.pc.mainImg.setRGB(x,y,0xFFFFFFFF);
				PCARD.pc.mainPane.repaint();
			});
		}
		void selectBox() throws Exception { chooseCardTool("Select"); drag(cardPt(95,95), cardPt(145,125), 8); sleep(200); }
		void lassoBox() throws Exception { lassoBoxAt(95,95,145,125); }
		void lassoBoxAt(int l, int t, int r, int b) throws Exception { chooseCardTool("Lasso"); dragPath(cardPt(l,t), cardPt(r,t), cardPt(r,b), cardPt(l,b), cardPt(l,t)); sleep(200); }
		void commit() throws Exception { chooseCardTool("Pencil"); sleep(250); }
		Rectangle black() throws Exception { return bboxColor(img(), 0xFF000000); }
		Rectangle white() throws Exception { return bboxColor(img(), 0xFFFFFFFF); }
		static boolean near(Rectangle r, int x, int y, int w, int h){ return r!=null && Math.abs(r.x-x)<=1 && Math.abs(r.y-y)<=1 && Math.abs(r.width-w)<=1 && Math.abs(r.height-h)<=1; }

		void run() throws Exception {
			blank();
			// --- rotate a rectangular selection right: 40x20 box about its centre (120,110) -> 20x40 at (110,90); hole moves to the top-right
			shotWindow(PCARD.pc, "menu-blank");
			logMenuBar("after blank");
			drawBox(); selectBox();
			logMenuBar("after select");
			shotWindow(PCARD.pc, "menu-selected");
			cardMenu("Rotate Right");
			logMenuBar("after rotate");
			shotWindow(PCARD.pc, "menu-rotate-right-floating");
			commit();
			log("rotate right: black="+black()+" white="+white());
			check(near(black(),110,90,20,40), "rotate right turns the 40x20 box into 20x40 about its centre: "+black());
			check(near(white(),124,92,4,4), "rotate right moves the hole to the top-right: "+white());
			cardMenu("Undo Paint");
			check(near(black(),100,100,40,20), "undo of rotate right restores the box: "+black());
			// --- rotate left
			drawBox(); selectBox();
			cardMenu("Rotate Left");
			commit();
			check(near(black(),110,90,20,40), "rotate left turns the box into 20x40 about its centre: "+black());
			check(near(white(),112,124,4,4), "rotate left moves the hole to the bottom-left: "+white());
			// --- flip vertical / horizontal with a rectangular selection
			drawBox(); selectBox();
			cardMenu("Flip Vertical");
			commit();
			check(near(black(),100,100,40,20), "flip vertical keeps the box in place: "+black());
			check(near(white(),102,114,4,4), "flip vertical moves the hole to the bottom-left: "+white());
			drawBox(); selectBox();
			cardMenu("Flip Horizontal");
			commit();
			check(near(white(),134,102,4,4), "flip horizontal moves the hole to the top-right: "+white());
			// --- the same with a lasso selection
			drawBox(); lassoBox();
			check(PCARD.pc.floating!=null, "lasso selected the box");
			cardMenu("Rotate Right");
			commit();
			log("lasso rotate right: black="+black()+" white="+white());
			check(near(black(),110,90,20,40), "lasso rotate right rotates about the centre: "+black());
			check(near(white(),124,92,4,4), "lasso rotate right moves the hole to the top-right: "+white());
			drawBox(); lassoBox();
			cardMenu("Rotate Left");
			commit();
			check(near(black(),110,90,20,40), "lasso rotate left rotates about the centre: "+black());
			check(near(white(),112,124,4,4), "lasso rotate left moves the hole to the bottom-left: "+white());
			drawBox(); lassoBox();
			cardMenu("Flip Vertical");
			commit();
			check(near(black(),100,100,40,20) && near(white(),102,114,4,4), "lasso flip vertical: "+black()+" "+white());
			drawBox(); lassoBox();
			cardMenu("Flip Horizontal");
			commit();
			check(near(black(),100,100,40,20) && near(white(),134,102,4,4), "lasso flip horizontal: "+black()+" "+white());
			// --- lasso then move then rotate then move again (the floating position must follow)
			drawBox(); lassoBox();
			drag(cardPt(120,110), cardPt(220,210), 8); sleep(200);
			cardMenu("Rotate Right");
			drag(cardPt(220,210), cardPt(320,210), 8); sleep(200);
			commit();
			check(near(black(),310,190,20,40), "lasso: move, rotate, move again lands where dragged: "+black());
			// --- rectangular: move, rotate, move again
			drawBox(); selectBox();
			drag(cardPt(120,110), cardPt(220,210), 8); sleep(200);
			cardMenu("Rotate Right");
			Rectangle mr = edtGet(() -> PCARD.pc.floating.bounds());
			log("rect after move+rotate moveRect="+mr);
			drag(cardPt(mr.x+mr.width/2, mr.y+mr.height/2), cardPt(mr.x+mr.width/2+100, mr.y+mr.height/2), 8); sleep(200);
			commit();
			check(near(black(),310,190,20,40), "rect: move, rotate, move again lands where dragged: "+black());
			// --- magic wand selects the box, moves it
			drawBox();
			chooseCardTool("MagicWand");
			click(cardPt(130,115)); sleep(300);
			check(PCARD.pc.tool instanceof SmartSelectTool && PCARD.pc.floating!=null, "wand selected the black box");
			drag(cardPt(130,115), cardPt(230,215), 8); sleep(200);
			commit();
			log("wand move: black="+black()+" white="+white());
			check(near(black(),200,200,40,20), "wand-selected box moved: "+black());
			check(near(white(),102,102,4,4), "the white hole (not selected by the wand) stays behind: "+white());
			// --- Invert / Fill / Opaque / Transparent on a rectangular selection
			drawBox(); selectBox();
			cardMenu("Invert");
			commit();
			log("invert: black="+black()+" white="+white());
			check(near(white(),100,100,40,20) || (white()!=null && white().contains(new Rectangle(100,100,40,20))), "invert turns the box white: "+white());
			//the selection's empty parts are white paper: they go black with the hole (HC J-2.3, HyperPiece 2 エンボス加工)
			check(near(black(),95,95,50,30), "invert turns the hole and the selection's empty parts black: "+black());
			cardMenu("Undo Paint");
			check(near(black(),100,100,40,20), "undo of invert: "+black());
			drawBox(); selectBox();
			cardMenu("Fill");
			commit();
			check(countOpaque(img(), new Rectangle(95,95,50,30))==50*30, "Fill paints the whole selection: "+countOpaque(img(), new Rectangle(95,95,50,30)));
			cardMenu("Undo Paint");
			check(countOpaque(img(), new Rectangle(95,95,50,30))==40*20, "undo of Fill");
			drawBox(); selectBox();
			cardMenu("Opaque");
			commit();
			check(countOpaque(img(), new Rectangle(95,95,50,30))==50*30, "Opaque makes the selection's transparent pixels white: "+countOpaque(img(), new Rectangle(95,95,50,30)));
			cardMenu("Undo Paint");
			check(countOpaque(img(), new Rectangle(95,95,50,30))==40*20, "undo of Opaque: "+countOpaque(img(), new Rectangle(95,95,50,30)));
			drawBox(); selectBox();
			cardMenu("Transparent");
			commit();
			check(white()==null && near(black(),100,100,40,20), "Transparent removes the white hole: "+white());
			cardMenu("Undo Paint");
			check(near(white(),102,102,4,4), "undo of Transparent: "+white());
			// --- whole-picture commands without a selection
			drawBox();
			chooseCardTool("Pencil");
			cardMenu("Flip Horizontal");
			check(near(black(),512-140,100,40,20), "whole-picture flip horizontal: "+black());
			cardMenu("Undo Paint");
			check(near(black(),100,100,40,20), "undo whole flip: "+black());
			cardMenu("Invert");
			check(near(black(),102,102,4,4), "whole-picture invert inverts only painted pixels: "+black());
			cardMenu("Undo Paint");
			check(near(black(),100,100,40,20), "undo whole invert: "+black());
			cardMenu("Darken"); cardMenu("Undo Paint");
			cardMenu("Lighten"); cardMenu("Undo Paint");
			cardMenu("Blur"); cardMenu("Undo Paint");
			cardMenu("Sharpen"); cardMenu("Undo Paint");
			check(near(black(),100,100,40,20) && near(white(),102,102,4,4), "filters undo cleanly: "+black()+" "+white());
			// --- option-drag copies the selection
			drawBox(); selectBox();
			GUI.key[12] = 2;
			drag(cardPt(120,110), cardPt(220,110), 8);
			GUI.key[12] = 0;
			sleep(200);
			commit();
			check(near(black(),100,100,140,20), "option-drag leaves a copy behind: "+black());
			check(countOpaque(img(), new Rectangle(100,100,40,20))==40*20 && countOpaque(img(), new Rectangle(200,100,40,20))==40*20, "both copies are complete");
			// --- Pickup: move an (empty-ish) rectangular selection over a red patch and pick it up
			blank();
			edt(() -> {
				for(int y=200;y<230;y++) for(int x=300;x<350;x++) PCARD.pc.mainImg.setRGB(x,y,0xFFFF0000);
				PCARD.pc.mainPane.repaint();
			});
			chooseCardTool("Select");
			drag(cardPt(50,50), cardPt(90,70), 8); sleep(200);      // 40x20 empty selection
			drag(cardPt(70,60), cardPt(325,215), 8); sleep(200);    // now over the red patch (305..345 x 205..225)
			cardMenu("Pickup");
			drag(cardPt(325,215), cardPt(125,300), 8); sleep(200);  // carry it away
			commit();
			log("pickup rect: red="+bboxColor(img(),0xFFFF0000));
			check(cardPixel(125,300)==0xFFFF0000 && cardPixel(106,291)==0xFFFF0000, "Pickup fills the rectangular selection with the pixels under it: "+Integer.toHexString(cardPixel(125,300)));
			check(cardPixel(325,215)==0xFFFF0000, "Pickup leaves the picture underneath intact");
			// lasso pickup: lasso a region on the red patch after the fact? lasso an empty area, move it over red, pick up
			blank();
			edt(() -> {
				for(int y=200;y<230;y++) for(int x=300;x<350;x++) PCARD.pc.mainImg.setRGB(x,y,0xFFFF0000);
				for(int y=50;y<70;y++) for(int x=50;x<90;x++) PCARD.pc.mainImg.setRGB(x,y,0xFF000000);
				PCARD.pc.mainPane.repaint();
			});
			lassoBoxAt(45,45,95,75);
			drag(cardPt(70,60), cardPt(325,215), 8); sleep(200);
			cardMenu("Pickup");
			drag(cardPt(325,215), cardPt(125,300), 8); sleep(200);
			commit();
			log("pickup lasso: red="+bboxColor(img(),0xFFFF0000)+" black="+black());
			check(cardPixel(125,300)==0xFFFF0000, "lasso Pickup takes the pixels under the selection: "+Integer.toHexString(cardPixel(125,300)));
			check(black()==null, "lasso Pickup replaces the old contents");
			// --- Expand Selection grows a rectangular selection by one pixel on each side
			drawBox(); selectBox();
			Rectangle before = edtGet(() -> PCARD.pc.floating.bounds());
			cardMenu("Add 1-Pixel Margin to Selection");
			Rectangle after = edtGet(() -> PCARD.pc.floating.bounds());
			check(after.x==before.x-1 && after.width==before.width+2 && after.height==before.height+2, "Expand Selection grows the rectangle: "+before+" -> "+after);
			commit();
			check(near(black(),100,100,40,20) && near(white(),102,102,4,4), "expanded selection commits in place: "+black());
			// --- Reverse Selection on a lasso: the selection becomes everything else
			drawBox(); lassoBox();
			cardMenu("Reverse Selection");
			drag(cardPt(20,20), cardPt(30,20), 8); sleep(200); // move the reversed selection (which covers 20,20) by 10
			commit();
			log("reverse: black="+black()+" white="+white());
			check(near(black(),100,100,40,20), "reverse selection leaves the box (now unselected) in place: "+black());
			// --- Scale Selection… (modal dialog, driven from a timer) doubles a rectangular and a lasso selection
			for(int mode=0; mode<2; mode++){
				final boolean lasso = (mode==1);
				drawBox();
				if(lasso) lassoBox(); else selectBox();
				Rectangle selRect = edtGet(() -> ((toolSelectInterface)PCARD.pc.tool).getMoveRect());
				javax.swing.Timer t = new javax.swing.Timer(200, ev -> {
					for(Window w : Window.getWindows()){
						if(w instanceof PaintScaleDialog && w.isVisible()){
							try{
								java.lang.reflect.Field wf = PaintScaleDialog.class.getDeclaredField("widthfield"); wf.setAccessible(true);
								java.lang.reflect.Field hf = PaintScaleDialog.class.getDeclaredField("heightfield"); hf.setAccessible(true);
								java.lang.reflect.Field kr = PaintScaleDialog.class.getDeclaredField("keepRatio"); kr.setAccessible(true);
								((javax.swing.JCheckBox)kr.get(w)).setSelected(false);
								((javax.swing.JTextField)wf.get(w)).setText(""+selRect.width*2);
								((javax.swing.JTextField)hf.get(w)).setText(""+selRect.height*2);
								JButton ok = new JButton(); ok.setName("OK");
								((PaintScaleDialog)w).actionPerformed(new ActionEvent(ok, 0, "OK"));
							}catch(Exception ex){ throw new RuntimeException(ex); }
						}
					}
				});
				t.setRepeats(true); t.start();
				try{ cardMenu("Scale Selection…"); sleep(1200); } finally { t.stop(); }
				Rectangle scaled = edtGet(() -> ((toolSelectInterface)PCARD.pc.tool).getMoveRect());
				log((lasso?"lasso":"rect")+" scale: "+selRect+" -> "+scaled);
				commit();
				Rectangle bb = black();
				log((lasso?"lasso":"rect")+" scaled black="+bb+" white="+white());
				check(bb!=null && Math.abs(bb.width-80)<=2 && Math.abs(bb.height-40)<=2, (lasso?"lasso":"rect")+" Scale Selection doubles the box: "+bb);
				check(bb!=null && Math.abs(bb.x-(lasso?100:105))<=3 && Math.abs(bb.y-(lasso?100:105))<=3, (lasso?"lasso":"rect")+" scaled box keeps its top-left: "+bb);
			}
			// --- shift-drag with the rect tool draws a square
			blank();
			chooseCardTool("Rect");
			GUI.key[11] = 2;
			drag(cardPt(50,50), cardPt(110,80), 8);
			GUI.key[11] = 0;
			Rectangle sq = black();
			check(sq!=null && sq.width==sq.height, "shift-rect is square: "+sq);
			// --- pattern fill: white pattern via the bucket makes the box white
			chooseCardTool("Browse");
		}
	}

	/** Polygon, regular polygon, constrained lines, transparency, keyboard clearing, text in FatBits, icon menu commands. */
	static class ToolScenarios2 {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		BufferedImage img() throws Exception { return edtGet(() -> PCARD.pc.mainImg); }
		void blank() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
		}
		void run() throws Exception {
			blank();
			// polygon: three clicks, then a click on the first point closes it
			chooseCardTool("Poly");
			click(cardPt(50,50)); sleep(100);
			click(cardPt(150,50)); sleep(100);
			click(cardPt(150,120)); sleep(100);
			click(cardPt(50,50)); sleep(300);
			log("poly tool="+PCARD.pc.tool+" px(100,50)="+Integer.toHexString(cardPixel(100,50))+" px(150,85)="+Integer.toHexString(cardPixel(150,85)));
			check(opaque(cardPixel(100,50)) && opaque(cardPixel(150,85)), "polygon edges drawn");
			check(opaque(cardPixel(100,85)) || opaque(cardPixel(101,85)) || opaque(cardPixel(100,86)), "polygon closing edge drawn (100,85)");
			check(!opaque(cardPixel(120,60)), "polygon interior empty without fill");
			// regular polygon with 3 sides
			int sides = PaintTool.regPolySides;
			PaintTool.regPolySides = 4;
			chooseCardTool("RegPoly");
			drag(cardPt(300,100), cardPt(340,100), 8);
			PaintTool.regPolySides = sides;
			Rectangle rp = bbox(img(), new Rectangle(240,40,120,120));
			log("regpoly bbox="+rp);
			check(rp!=null && rp.width>30 && rp.height>30, "regular polygon drawn around its centre: "+rp);
			// shift-line snaps to 15 degrees (HyperCard): a 3.6° drag lands on horizontal
			chooseCardTool("Line");
			GUI.key[11] = 2;
			drag(cardPt(50,200), cardPt(130,205), 8);
			GUI.key[11] = 0;
			check(opaque(cardPixel(90,200)) && !opaque(cardPixel(90,215)), "shift-line snaps horizontal: "+Integer.toHexString(cardPixel(90,200)));
			// 50% transparency brush
			int alpha = PaintTool.alpha;
			PaintTool.alpha = 50;
			chooseCardTool("Brush");
			drag(cardPt(200,250), cardPt(260,250), 8);
			PaintTool.alpha = 100;
			int a = cardPixel(230,250)>>>24;
			log("50% brush alpha="+a);
			check(a>100 && a<160, "50% brush paints half-transparent pixels: "+a);
			PaintTool.alpha = alpha;
			// Delete key clears a floating selection
			chooseCardTool("Select");
			drag(cardPt(40,40), cardPt(160,130), 8); sleep(200);
			check(PCARD.pc.floating!=null, "selection floats");
			GUI.key[21] = 3;
			dispatch(PCARD.pc.mainPane, MouseEvent.MOUSE_MOVED, 5, 5, 0, MouseEvent.BUTTON1);
			GUI.key[21] = 0;
			sleep(200);
			check(PCARD.pc.floating==null, "Delete key discards the floating selection");
			check(!opaque(cardPixel(100,50)), "deleted selection's pixels are gone");
			// text typed in FatBits lands at the logical position
			chooseCardTool("Pencil");
			edt(() -> { PaintTool.lastx[0]=250; PaintTool.lasty[0]=200; GMenuPaint.doMenu("FatBits"); }); sleep(300);
			int bl=(int)PCARD.pc.bitLeft, bt=(int)PCARD.pc.bitTop;
			chooseCardTool("Type");
			click(cardPt(bl+10, bt+10)); sleep(200); type("I");
			chooseCardTool("Pencil"); sleep(300);
			Rectangle tb = inkBBox(img(), new Rectangle(bl, bt-10, 60, 50));
			log("fatbits text bbox="+tb+" click at "+(bl+10)+","+(bt+10));
			//HyperCard puts the pen and the baseline at the click: the letter stands on it
			check(tb!=null && tb.x>=bl+9 && tb.x<=bl+13 && tb.y+tb.height>=bt+8 && tb.y+tb.height<=bt+11 && tb.height<=PCARD.pc.textSize+2, "text typed in FatBits lands at the click, logical size: "+tb);
			edt(() -> GMenuPaint.doMenu("FatBits")); sleep(200);
			// eraser in background mode leaves white
			cardMenu("Background");
			chooseCardTool("Brush");
			drag(cardPt(300,300), cardPt(340,300), 8);
			chooseCardTool("Eraser");
			drag(cardPt(300,300), cardPt(340,300), 8);
			check(bgPixel(320,300)==0xFFFFFFFF, "eraser on the background leaves white: "+Integer.toHexString(bgPixel(320,300)));
			cardMenu("Background");
			// --- icon editor menu commands on a selection
			IconEditor editor = edtGet(() -> new IconEditor(PCARD.pc, PCARD.pc.stack.rsrc, "ICON", 30001));
			sleep(600);
			try{
				edt(() -> { PaintTool.clearImage(editor.mainImg); for(int y=4;y<12;y++) for(int x=4;x<20;x++) editor.mainImg.setRGB(x,y,0xFF000000); editor.mainPane.repaint(); });
				Component sel = edtGet(() -> findButton(editor.getContentPane(), "Select"));
				click(new Pt(sel, 5, 5)); sleep(200);
				int b = editor.zoom();
				drag(new Pt(editor.mainPane, 2*b, 2*b), new Pt(editor.mainPane, 22*b, 14*b), 8); sleep(200);
				edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Rotate Right"))); sleep(200);
				Component pen = edtGet(() -> findButton(editor.getContentPane(), "Pencil"));
				click(new Pt(pen, 5, 5)); sleep(300);
				Rectangle rb = bboxColor(editor.mainImg, 0xFF000000);
				log("icon rotate right bbox="+rb);
				check(rb!=null && rb.width==8 && rb.height==16 && Math.abs(rb.x-8)<=1 && Math.abs(rb.y-0)<=1, "icon selection rotates about its centre (16x8 -> 8x16 at 8,0): "+rb);
				edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Undo Paint"))); sleep(200);
				rb = bboxColor(editor.mainImg, 0xFF000000);
				check(rb!=null && rb.width==16 && rb.height==8 && rb.x==4 && rb.y==4, "icon rotate undo: "+rb);
				edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Invert"))); sleep(200);
				check(editor.mainImg.getRGB(10,8)==0xFFFFFFFF && (editor.mainImg.getRGB(0,0)>>>24)==0, "icon Invert flips painted pixels only");
				edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Undo Paint"))); sleep(200);
				check(editor.mainImg.getRGB(10,8)==0xFF000000, "icon Invert undo");
				click(new Pt(sel, 5, 5)); sleep(200);
				drag(new Pt(editor.mainPane, 0, 20*b), new Pt(editor.mainPane, 32*b-1, 31*b), 8); sleep(200);
				edt(() -> new IEMenuListener(editor).actionPerformed(new ActionEvent(editor, 0, "Fill"))); sleep(200);
				click(new Pt(pen, 5, 5)); sleep(300);
				check(editor.mainImg.getRGB(16,25)==0xFF000000 && (editor.mainImg.getRGB(16,16)>>>24)==0, "icon Fill fills the selection only");
			}finally{
				edt(() -> editor.dispose());
			}
			chooseCardTool("Browse");
		}
	}

	/** Painting while moving between cards (menu Go > Next/Prev while a paint tool is active). */
	static class CardNavigationScenarios {
		void go(String cmd) throws Exception {
			edt(() -> { try{ GMenuBrowse.doMenu(cmd); }catch(Exception e){ throw new RuntimeException(e);} });
			long t0 = System.currentTimeMillis();
			while(!TTalk.idle && System.currentTimeMillis()-t0<5000) sleep(50);
			sleep(600);
		}
		void run() throws Exception {
			// two blank cards in a fresh background: A (current) and B (new card after A)
			newBlankBackground();
			sleep(1000);
			int idA = PCARD.pc.stack.curCard.id;
			go("New Card");
			int idB = PCARD.pc.stack.curCard.id;
			check(idA!=idB, "two cards");
			go("Prev");
			check(PCARD.pc.stack.curCard.id==idA, "back on card A");
			chooseCardTool("Brush");
			drag(cardPt(50,50), cardPt(100,50), 8);
			check(opaque(cardPixel(75,50)), "stroke on A");
			// floating selection left on A when leaving: must be committed to A
			chooseCardTool("Select");
			drag(cardPt(45,45), cardPt(105,55), 8); sleep(200);
			drag(cardPt(75,50), cardPt(75,150), 8); sleep(200);
			go("Next");
			check(PCARD.pc.stack.curCard.id==idB, "on card B after Next");
			log("after Next: tool="+PCARD.pc.tool+" mainImg="+(PCARD.pc.mainImg==null?"null":PCARD.pc.mainImg.getWidth()+"x"+PCARD.pc.mainImg.getHeight())+" past="+PCARD.pc.paintHistory.past.size());
			check(PCARD.pc.tool!=null, "paint tool stays active across cards");
			check(PCARD.pc.mainImg!=null && !opaque(PCARD.pc.mainImg.getRGB(75,150)) && !opaque(PCARD.pc.mainImg.getRGB(75,50)), "card B starts blank");
			check(PCARD.pc.paintHistory.past.isEmpty(), "undo history does not carry A's snapshots to B");
			edt(() -> GMenuPaint.doMenu("Undo Paint")); sleep(200);
			check(!opaque(PCARD.pc.mainImg.getRGB(75,150)) && !opaque(PCARD.pc.mainImg.getRGB(75,50)), "undo on B does not paste A's picture");
			chooseCardTool("Pencil");
			drag(cardPt(200,200), cardPt(240,200), 8);
			check(opaque(cardPixel(220,200)), "stroke on B");
			go("Prev");
			check(PCARD.pc.stack.curCard.id==idA, "back on A");
			log("A: (75,150)="+Integer.toHexString(cardPixel(75,150))+" (75,50)="+Integer.toHexString(cardPixel(75,50))+" (220,200)="+Integer.toHexString(cardPixel(220,200)));
			check(opaque(cardPixel(75,150)), "A's moved selection was committed where it floated");
			check(!opaque(cardPixel(75,50)), "A's selection source stayed cleared");
			check(!opaque(cardPixel(220,200)), "B's stroke is not on A");
			go("Next");
			check(opaque(cardPixel(220,200)) && !opaque(cardPixel(75,150)), "B keeps its own stroke");
			// background painting is shared by both cards
			edt(() -> GMenuPaint.doMenu("Background")); sleep(200);
			chooseCardTool("Brush");
			drag(cardPt(300,300), cardPt(340,300), 8);
			check(bgPixel(320,300)==0xFF000000, "background stroke on B");
			go("Prev");
			log("A bg (320,300)="+Integer.toHexString(bgPixel(320,300))+" editBackground="+HZ.editBackground);
			check(bgPixel(320,300)==0xFF000000, "background stroke visible from A");
			check(HZ.editBackground, "background mode persists across cards");
			edt(() -> GMenuPaint.doMenu("Background")); sleep(200);
			chooseCardTool("Browse"); sleep(300);
			chooseCardTool("Brush"); sleep(300);
			check(opaque(cardPixel(75,150)) && bgPixel(320,300)==0xFF000000, "pictures survive leaving and re-entering paint mode");
			chooseCardTool("Browse");
		}
	}

	/** Colours, filled shapes, large text, selections dragged off the canvas, oversized paste, background bucket. */
	static class ToolScenarios3 {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		BufferedImage img() throws Exception { return edtGet(() -> PCARD.pc.mainImg); }
		void blank() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
		}
		void run() throws Exception {
			blank();
			// fore colour from the quick palette -> brush paints it; eyedropper (option-click) picks it back
			edt(() -> PCARD.pc.fore.pick(new Color(0,128,255)));
			drag(cardPt(50,50), cardPt(100,50), 8);
			check(cardPixel(75,50)==0xFF0080FF, "brush paints the picked colour: "+Integer.toHexString(cardPixel(75,50)));
			edt(() -> PCARD.pc.fore.pick(Color.BLACK));
			GUI.key[12] = 2;
			click(cardPt(75,50));
			GUI.key[12] = 0;
			sleep(100);
			check(PCARD.pc.fore.color.getRGB()==0xFF0080FF, "option-click picks the colour under the pointer: "+Integer.toHexString(PCARD.pc.fore.color.getRGB()));
			edt(() -> PCARD.pc.fore.pick(Color.BLACK));
			// filled rectangle and oval
			edt(() -> PCARD.pc.fill = true);
			chooseCardTool("Rect");
			drag(cardPt(150,50), cardPt(200,90), 8);
			check(opaque(cardPixel(175,70)), "filled rect interior painted");
			chooseCardTool("Oval");
			drag(cardPt(250,50), cardPt(310,110), 8);
			check(opaque(cardPixel(280,80)) && !opaque(cardPixel(252,52)), "filled oval interior painted, corner empty");
			edt(() -> PCARD.pc.fill = false);
			// large bold text, two lines, then clicking elsewhere commits it and starts another
			int size = PCARD.pc.textSize, style = PCARD.pc.textStyle;
			PCARD.pc.textSize = 24; PCARD.pc.textStyle = java.awt.Font.BOLD;
			chooseCardTool("Type");
			click(cardPt(30,150)); sleep(200); type("W"); 
			Component focus = edtGet(() -> ((TypeTool)PCARD.pc.tool).area);
			edt(() -> focus.dispatchEvent(new KeyEvent(focus, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), 0, KeyEvent.VK_ENTER, '\n')));
			edt(() -> focus.dispatchEvent(new KeyEvent(focus, KeyEvent.KEY_TYPED, System.currentTimeMillis(), 0, KeyEvent.VK_UNDEFINED, '\n')));
			type("W");
			Rectangle areaB = edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getBounds());
			log("two-line text area="+areaB+" lines="+edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getLineCount()));
			click(cardPt(300,250)); sleep(200); type("Q");
			chooseCardTool("Pencil"); sleep(300);
			Rectangle t1 = inkBBox(img(), new Rectangle(25,115,150,100));
			Rectangle t2 = inkBBox(img(), new Rectangle(295,225,100,60));
			log("two-line bold text bbox="+t1+" second text="+t2);
			check(t1!=null && t1.height>=36 && t1.height<=60, "two lines of 24pt text committed: "+t1);
			check(t2!=null && t2.height>=14 && t2.height<=26, "clicking elsewhere committed the first text and typed a second: "+t2);
			PCARD.pc.textSize = size; PCARD.pc.textStyle = style;
			// selection dragged partly off the canvas, committed: clipped, no exception
			chooseCardTool("Select");
			drag(cardPt(145,45), cardPt(205,95), 8); sleep(200);
			drag(cardPt(175,70), cardPt(20,70), 8); sleep(200);   // now spans x -10..50
			chooseCardTool("Pencil"); sleep(300);
			check(opaque(cardPixel(10,70)) && !opaque(cardPixel(175,70)), "selection committed after being dragged off the left edge");
			// paste an image larger than the card
			BufferedImage big = new BufferedImage(700,400,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<400;y++) for(int x=0;x<700;x++) big.setRGB(x,y,0xFF00FF00);
			edt(() -> PaintTool.pasteAsSelection(big)); sleep(300);
			check(PCARD.pc.tool instanceof SelectTool && PCARD.pc.floating!=null, "oversized paste floats");
			chooseCardTool("Pencil"); sleep(300);
			check(cardPixel(511,341)==0xFF00FF00 && cardPixel(0,0)==0xFF00FF00, "oversized paste committed and clipped");
			cardMenu("Undo Paint");
			check(cardPixel(0,0)!=0xFF00FF00, "undo of oversized paste");
			// bucket on the background: fill inside an outline drawn on the background
			cardMenu("Background");
			chooseCardTool("Rect");
			drag(cardPt(100,200), cardPt(160,240), 8);
			chooseCardTool("PaintBucket");
			click(cardPt(130,220)); sleep(200);
			check(bgPixel(130,220)==0xFF000000 && bgPixel(50,300)==0xFFFFFFFF, "background bucket fills only inside the outline: "+Integer.toHexString(bgPixel(130,220))+" "+Integer.toHexString(bgPixel(50,300)));
			cardMenu("Undo Paint");
			check(bgPixel(130,220)==0xFFFFFFFF, "undo background bucket");
			cardMenu("Background");
			// spray with pattern white leaves white dots on black
			chooseCardTool("Browse");
		}
	}

	/** Colour version, Image Size, cursor hot spot: the icon editor's own menus and panels. */
	// Floating-selection handles (scale/rotate by drag), Power Keys, Draw Multiple spacing, paint text
	// following font/size/colour/antialias changes while typing, and the new tool options.
	//任意倍率のZoom(Paintメニュー Zoom In/Out/表示倍率、the zoom)、拡大中の描画とShift/Optionの
	//選択範囲の追加/削除、Feather/Grow/Shrinkメニュー、Import/Export Paint
	/** Symmetry (Options menu), Smudge and Stamp tools driven through the tool palette. */
	static class ToolScenarios4 {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		void run() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
			int savedSize = PaintTool.brushSize, savedSym = PaintTool.symmetry, savedStrength = PaintTool.smudgeStrength;
			try{
				int w = PCARD.pc.mainImg.getWidth(), h = PCARD.pc.mainImg.getHeight();
				edt(() -> { PCARD.pc.fore.pick(Color.BLACK); PaintTool.brushSize = 6; });
				// --- Quadrant symmetry from the Options menu: one stroke lands in all four corners
				cardMenu("Quadrant Symmetry");
				check(PaintTool.symmetry==PaintTool.SYM_QUAD, "menu sets quadrant symmetry");
				drag(cardPt(40,40), cardPt(100,40), 8); sleep(200);
				check(cardPixel(70,40)==0xFF000000, "symmetry: original stroke");
				check(cardPixel(w-1-70,40)==0xFF000000, "symmetry: mirrored across the vertical axis");
				check(cardPixel(70,h-1-40)==0xFF000000, "symmetry: mirrored across the horizontal axis");
				check(cardPixel(w-1-70,h-1-40)==0xFF000000, "symmetry: diagonal copy");
				screenshot("symmetry-quad");
				cardMenu("Symmetry Off");
				check(PaintTool.symmetry==PaintTool.SYM_NONE, "menu turns symmetry off");
				// --- Smudge from the palette: drags the black stroke downwards
				chooseCardTool("Smudge");
				check(PCARD.pc.tool instanceof SmudgeTool, "smudge tool from the palette: "+PCARD.pc.tool);
				edt(() -> PaintTool.smudgeStrength = 70);
				drag(cardPt(70,38), cardPt(70,70), 16); sleep(300);
				check((cardPixel(70,48)>>>24)>0x10 && (cardPixel(70,60)>>>24)>0x10, "smudge pulled the stroke down: "+Integer.toHexString(cardPixel(70,48))+" "+Integer.toHexString(cardPixel(70,60)));
				check((cardPixel(70,60)>>>24)<0xFF, "the smear is thinner than the stroke: "+Integer.toHexString(cardPixel(70,60)));
				check(!opaque(cardPixel(120,55)), "smudge only along the drag");
				// --- Stamp: option-click sets the source, then a drag clones the stroke elsewhere
				chooseCardTool("Stamp");
				check(PCARD.pc.tool instanceof StampTool, "stamp tool from the palette: "+PCARD.pc.tool);
				GUI.key[12] = 2; click(cardPt(70,40)); GUI.key[12] = 0; sleep(100);
				check(StampTool.source!=null && StampTool.source.x==70 && StampTool.source.y==40, "option-click set the stamp source: "+StampTool.source);
				drag(cardPt(300,200), cardPt(330,200), 8); sleep(300);
				check(cardPixel(315,200)==0xFF000000, "stamp cloned the stroke: "+Integer.toHexString(cardPixel(315,200)));
				check(!opaque(cardPixel(315,230)), "stamp copies transparency too");
				screenshot("smudge-stamp");
				// HyperTalk
				edt(() -> { try{ TTalk.doScriptforMenu("set the symmetry to radial 8"); }catch(Exception e){ throw new RuntimeException(e);} }); sleep(300);
				check(PaintTool.symmetry==PaintTool.SYM_RADIAL && PaintTool.symmetryAxes==8, "set the symmetry to radial 8");
				edt(() -> { try{ TTalk.doScriptforMenu("set the symmetry to none"); }catch(Exception e){ throw new RuntimeException(e);} }); sleep(300);
				edt(() -> { try{ TTalk.doScriptforMenu("choose brush tool"); }catch(Exception e){ throw new RuntimeException(e);} }); sleep(300);
			}finally{
				PaintTool.brushSize = savedSize; PaintTool.symmetry = savedSym; PaintTool.smudgeStrength = savedStrength;
				StampTool.source = null; StampTool.offsetSet = false;
			}
		}
	}

	/** Extra paint layers above Card Paint: strokes land in the layer, display/composite/undo/merge/save/navigation. */
	static class LayerScenarios {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		void go(String cmd) throws Exception {
			edt(() -> { try{ GMenuBrowse.doMenu(cmd); }catch(Exception e){ throw new RuntimeException(e);} });
			long t0 = System.currentTimeMillis();
			while(!TTalk.idle && System.currentTimeMillis()-t0<5000) sleep(50);
			sleep(600);
		}
		BufferedImage display() throws Exception {
			return edtGet(() -> {
				BufferedImage b = new BufferedImage(PCARD.pc.mainPane.getWidth(), PCARD.pc.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
				Graphics2D g = b.createGraphics(); PCARD.pc.mainPane.paint(g); g.dispose(); return b; });
		}
		int displayPixel(int x, int y) throws Exception {
			int sc = (int)PCARD.scale();
			return display().getRGB(x*sc, y*sc);
		}
		int layerPixel(int n, int x, int y) throws Exception {
			return edtGet(() -> PCARD.pc.stack.curCard.layers.get(n-1).image.getRGB(x, y));
		}
		void run() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
			int savedSize = PaintTool.brushSize, savedOpacity = PaintTool.brushOpacity;
			try{
				edt(() -> { PCARD.pc.fore.pick(Color.BLACK); PaintTool.brushSize = 6; PaintTool.brushOpacity = 100; });
				OCard card = PCARD.pc.stack.curCard;
				// base stroke on Card Paint
				drag(cardPt(40,60), cardPt(160,60), 12); sleep(200);
				check(cardPixel(100,60)==0xFF000000, "base stroke on Card Paint");
				// --- New Layer: becomes active, strokes go there and not to mainImg
				cardMenu("New Layer");
				check(card.layers.size()==1 && PCARD.pc.activeLayer()==1, "New Layer adds one above Card Paint and selects it: "+card.layers.size()+"/"+PCARD.pc.activeLayer());
				check(PCARD.pc.getSurface()==card.layers.get(0).image, "surface is the layer image");
				edt(() -> PCARD.pc.fore.pick(Color.RED));
				drag(cardPt(40,100), cardPt(160,100), 12); sleep(200);
				check(layerPixel(1,100,100)==0xFFFF0000, "stroke lands in the layer: "+Integer.toHexString(layerPixel(1,100,100)));
				check((cardPixel(100,100)>>>24)==0, "and not in Card Paint");
				check(displayPixel(100,100)==0xFFFF0000 && displayPixel(100,60)==0xFF000000, "display shows both layers");
				check(card.composite().getRGB(100,100)==0xFFFF0000 && card.composite().getRGB(100,60)==0xFF000000, "composite (browse/export) flattens the layer");
				// --- Undo removes the layer stroke only
				edt(() -> GMenuPaint.doMenu("Undo Paint")); sleep(200);
				check((layerPixel(1,100,100)>>>24)==0 && cardPixel(100,60)==0xFF000000, "undo clears the layer stroke, base stays");
				edt(() -> GMenuPaint.doMenu("Redo Paint")); sleep(200);
				check(layerPixel(1,100,100)==0xFFFF0000, "redo restores it");
				// --- Layers palette lists them top to bottom
				edt(() -> GLayerPalette.toggle()); sleep(300);
				check(GLayerPalette.isShowing(), "layers palette shown");
				check(GLayerPalette.get().rows().equals(java.util.Arrays.asList(1, 0)), "palette rows: "+GLayerPalette.get().rows());
				shotWindow(GLayerPalette.get().window, "layers-palette");
				screenshot("layers-card");
				// --- opacity / blend / hidden change the display, not the pixels
				edt(() -> PaintLayers.setOpacity(PCARD.pc, 50)); sleep(200);
				int p = displayPixel(100,100);
				check(((p>>8)&0xFF)>0x60 && ((p>>8)&0xFF)<0xA0 && ((p>>16)&0xFF)==0xFF, "50% layer over the white background is pink on screen: "+Integer.toHexString(p));
				check(layerPixel(1,100,100)==0xFFFF0000, "layer pixels unchanged by opacity");
				edt(() -> { PaintLayers.setOpacity(PCARD.pc, 100); PaintLayers.setBlend(PCARD.pc, MyPanel.blendMode.Multiply); }); sleep(200);
				// paint a red stroke across the black base stroke: multiply with black stays black
				drag(cardPt(100,40), cardPt(100,80), 8); sleep(200);
				check(displayPixel(100,60)==0xFF000000, "multiply red over black shows black: "+Integer.toHexString(displayPixel(100,60)));
				check(displayPixel(100,45)==0xFFFF0000, "multiply red over white shows red: "+Integer.toHexString(displayPixel(100,45)));
				edt(() -> { PaintLayers.setBlend(PCARD.pc, MyPanel.blendMode.Copy); PaintLayers.setVisible(PCARD.pc, 1, false); }); sleep(200);
				check((displayPixel(100,100)>>>24)==0 || displayPixel(100,100)==0xFFFFFFFF, "hidden layer not displayed: "+Integer.toHexString(displayPixel(100,100)));
				check((card.composite().getRGB(100,100)>>>24)==0, "hidden layer not in the composite");
				edt(() -> PaintLayers.setVisible(PCARD.pc, 1, true)); sleep(100);
				// --- Alpha Lock: painting blue over the red stroke only recolours existing pixels
				edt(() -> { PaintLayers.setAlphaLock(PCARD.pc, true); PCARD.pc.fore.pick(Color.BLUE); }); sleep(100);
				check(layerPixel(1,100,60)==0xFFFF0000, "the stroke drawn just before stays when alpha lock is switched on: "+Integer.toHexString(layerPixel(1,100,60)));
				drag(cardPt(60,90), cardPt(60,130), 8); sleep(300);
				check(layerPixel(1,60,100)==0xFF0000FF, "alpha lock recolours the existing stroke: "+Integer.toHexString(layerPixel(1,60,100)));
				check((layerPixel(1,60,125)>>>24)==0, "alpha lock keeps transparent pixels transparent: "+Integer.toHexString(layerPixel(1,60,125)));
				edt(() -> PaintLayers.setAlphaLock(PCARD.pc, false));
				// --- second layer clipped to the first: only shows over layer 1's pixels
				cardMenu("New Layer");
				check(card.layers.size()==2 && PCARD.pc.activeLayer()==2, "second layer on top");
				edt(() -> { PaintLayers.setClipToBelow(PCARD.pc, true); PCARD.pc.fore.pick(Color.GREEN); });
				drag(cardPt(120,90), cardPt(120,140), 8); sleep(300);
				check(layerPixel(2,120,130)==0xFF00FF00, "layer 2 has the green stroke");
				check(displayPixel(120,100)==0xFF00FF00, "clip shows green over layer 1's red: "+Integer.toHexString(displayPixel(120,100)));
				check(displayPixel(120,130)==0xFFFFFFFF, "clip hides green where layer 1 is transparent: "+Integer.toHexString(displayPixel(120,130)));
				check(card.composite().getRGB(120,130)>>>24==0 && card.composite().getRGB(120,100)==0xFF00FF00, "composite honours the clip");
				// --- move down/up and select via property
				edt(() -> PaintLayers.move(PCARD.pc, -1));
				check(PCARD.pc.activeLayer()==1 && card.layers.get(0).clipToBelow, "moved the clipped layer down");
				edt(() -> PaintLayers.move(PCARD.pc, 1));
				check(PCARD.pc.activeLayer()==2, "and back up");
				edt(() -> PaintLayers.setActive(PCARD.pc, 0));
				check(PCARD.pc.getSurface()==PCARD.pc.mainImg, "Card Paint active again");
				// --- Duplicate + Delete
				edt(() -> PaintLayers.setActive(PCARD.pc, 1));
				cardMenu("Duplicate Layer");
				check(card.layers.size()==3 && PCARD.pc.activeLayer()==2 && layerPixel(2,100,100)==0xFFFF0000 && layerPixel(2,60,100)==0xFF0000FF, "duplicate copies the pixels above the original");
				cardMenu("Delete Layer");
				check(card.layers.size()==2 && PCARD.pc.activeLayer()==1, "delete removes it and selects the one below");
				// --- save writes the layer PNGs, navigation keeps the layers
				int id = card.id;
				edt(() -> PaintTool.saveCdPictures());
				File dir = PCARD.pc.stack.file.getParentFile();
				check(new File(dir, "BMAP_"+id+"_L1.png").isFile() && new File(dir, "BMAP_"+id+"_L2.png").isFile(), "layer files saved: "+java.util.Arrays.toString(dir.list((d,n)->n.startsWith("BMAP_"+id+"_L"))));
				go("New Card");
				check(PCARD.pc.stack.curCard.layers.isEmpty() && PCARD.pc.activeLayer()==0, "new card has no layers");
				go("Prev");
				check(PCARD.pc.stack.curCard.id==id && PCARD.pc.stack.curCard.layers.size()==2, "back on the card with its layers");
				check(PCARD.pc.stack.curCard.layers.get(0).image.getRGB(100,100)==0xFFFF0000, "layer pixels survive navigation");
				// browse mode shows the composite
				chooseCardTool("Browse"); sleep(300);
				check(PCARD.pc.tool==null, "browse tool");
				int shown = display().getRGB(100*(int)PCARD.scale(), 100*(int)PCARD.scale());
				check(shown==0xFFFF0000, "browse mode draws the layer through the card label: "+Integer.toHexString(shown));
				screenshot("layers-browse");
				// --- Merge Down then Flatten
				chooseCardTool("Brush"); sleep(200);
				edt(() -> PaintLayers.setActive(PCARD.pc, 2));
				cardMenu("Merge Down");
				check(PCARD.pc.stack.curCard.layers.size()==1 && PCARD.pc.activeLayer()==1, "merge down leaves one layer");
				check(layerPixel(1,120,100)==0xFF00FF00 && (layerPixel(1,120,130)>>>24)==0, "merged with the clip applied");
				cardMenu("Flatten Layers");
				check(PCARD.pc.stack.curCard.layers.isEmpty() && cardPixel(100,100)==0xFFFF0000 && cardPixel(60,100)==0xFF0000FF && cardPixel(100,60)==0xFFFF0000, "flatten paints everything into Card Paint");
				check(!new File(dir, "BMAP_"+id+"_L1.png").exists(), "flatten removed the layer files");
				// --- Delete Card removes the card's picture and layer files
				go("New Card");
				int id2 = PCARD.pc.stack.curCard.id;
				chooseCardTool("Brush"); sleep(200);
				drag(cardPt(40,40), cardPt(100,40), 8); sleep(200);
				cardMenu("New Layer");
				drag(cardPt(40,80), cardPt(100,80), 8); sleep(200);
				edt(() -> PaintTool.saveCdPictures());
				check(new File(dir, "BMAP_"+id2+"_L1.png").isFile() && new File(dir, "BMAP_"+id2+".png").isFile(), "card 2 files saved");
				chooseCardTool("Browse"); sleep(300);
				go("Delete Card");
				check(PCARD.pc.stack.curCard.id!=id2, "card 2 deleted");
				check(!new File(dir, "BMAP_"+id2+"_L1.png").exists() && !new File(dir, "BMAP_"+id2+".png").exists(), "Delete Card removed its picture and layer files");
				check(new File(dir, "BMAP_"+id+".png").isFile(), "the other card's picture stays");
				edt(() -> GLayerPalette.show(false));
			}finally{
				PaintTool.brushSize = savedSize; PaintTool.brushOpacity = savedOpacity;
			}
		}
	}

	static class ZoomScenarios {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		void blank() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
		}
		void commit() throws Exception { edt(() -> { PaintTool.owner = PCARD.pc; PaintTool.commitFloating(); }); sleep(100); }
		void run() throws Exception {
			blank();
			int savedSize = PaintTool.brushSize;
			try{
				edt(() -> { PCARD.pc.fore.pick(Color.BLACK); PaintTool.brushSize = 4; });
				// --- Zoom In twice: 1 -> 1.5 -> 2, the menu check for FatBits stays off below 8x
				cardMenu("Zoom In"); cardMenu("Zoom In");
				check(PCARD.pc.bit==2, "two Zoom In steps give 200%: "+PCARD.pc.bit);
				screenshot("zoom200");
				// a stroke drawn in the zoomed view lands at the logical coordinates
				drag(cardPt(100,100), cardPt(140,100), 8); sleep(200);
				check(cardPixel(120,100)==0xFF000000, "stroke at 2x lands on the logical pixel: "+Integer.toHexString(cardPixel(120,100)));
				check((cardPixel(240,200)&0xFF000000)==0, "and not at the physical coordinate");
				// --- 300% from the submenu, the view keeps the centre and the 100% preview is up
				cardMenu("Zoom 300%");
				check(PCARD.pc.bit==3, "Zoom 300%: "+PCARD.pc.bit);
				drag(cardPt(150,120), cardPt(190,120), 8); sleep(200);
				check(cardPixel(170,120)==0xFF000000, "stroke at 3x lands on the logical pixel");
				screenshot("zoom300");
				// --- Zoom Out below 100%
				cardMenu("Zoom 50%");
				check(PCARD.pc.bit==0.5f && PCARD.pc.bitLeft==0, "Zoom 50%: "+PCARD.pc.bit);
				drag(cardPt(200,200), cardPt(240,200), 8); sleep(200);
				check(cardPixel(220,200)==0xFF000000, "stroke at 50% lands on the logical pixel");
				screenshot("zoom50");
				cardMenu("Actual Size");
				check(PCARD.pc.bit==1 && PCARD.pc.bitLeft==0 && PCARD.pc.bitTop==0, "Actual Size");
				// --- FatBits still toggles 8x
				cardMenu("FatBits");
				check(PCARD.pc.bit==8, "FatBits is 8x");
				cardMenu("FatBits");
				check(PCARD.pc.bit==1, "FatBits off");
				// --- Shift-drag adds a rectangle, Option-drag subtracts (real mouse events on the canvas)
				edt(() -> { PCARD.pc.fill = true; });
				chooseCardTool("Rect");
				drag(cardPt(60,60), cardPt(160,120), 6);
				edt(() -> { PCARD.pc.fill = false; });
				chooseCardTool("Select");
				drag(cardPt(50,50), cardPt(100,130), 6); sleep(200);
				check(PCARD.pc.floating!=null && PCARD.pc.floating.bounds().equals(new Rectangle(50,50,50,80)), "first selection: "+PCARD.pc.floating.bounds());
				GUI.key[11] = 2;
				try{ drag(cardPt(120,50), cardPt(170,130), 6); }
				finally{ GUI.key[11] = 0; }
				sleep(200);
				check(PCARD.pc.floating!=null && PCARD.pc.floating.bounds().equals(new Rectangle(50,50,120,80)), "shift-drag adds: "+PCARD.pc.floating.bounds());
				check(!PCARD.pc.floating.contains(110,90) && cardPixel(110,90)==0xFF000000, "the gap between the two rectangles is not selected");
				GUI.key[12] = 2;
				try{ drag(cardPt(40,80), cardPt(180,100), 6); }
				finally{ GUI.key[12] = 0; }
				sleep(200);
				check(PCARD.pc.floating!=null && !PCARD.pc.floating.contains(70,90) && PCARD.pc.floating.contains(70,70), "option-drag subtracts a band");
				check(cardPixel(70,90)==0xFF000000, "subtracted pixels are back on the card");
				screenshot("select-add-subtract");
				// --- grow / shrink / feather through PaintTool (the menu asks with a dialog)
				edt(() -> { PaintTool.owner = PCARD.pc; PaintTool.growSelection(5); });
				check(PCARD.pc.floating!=null && PCARD.pc.floating.contains(70,83) && !PCARD.pc.floating.contains(70,90), "grow by 5 reaches into the band but does not close it");
				edt(() -> { PaintTool.owner = PCARD.pc; PaintTool.shrinkSelection(5); });
				check(PCARD.pc.floating!=null && !PCARD.pc.floating.contains(70,83) && PCARD.pc.floating.contains(70,70), "shrink by 5 restores the band");
				edt(() -> { PaintTool.owner = PCARD.pc; PaintTool.featherSelection(3); });
				check(PCARD.pc.floating!=null && PCARD.pc.floating.soft, "feather");
				screenshot("feather");
				commit();
				check(cardPixel(70,70)==0xFF000000 && cardPixel(150,110)==0xFF000000, "committing the feathered selection in place keeps the picture");
				// --- Export Paint / Import Paint through PaintFile (the menu items use file dialogs)
				java.io.File dir = java.nio.file.Files.createTempDirectory("hzdrive").toFile();
				java.io.File png = new java.io.File(dir, "card.png");
				edt(() -> { try{ PaintFile.write(PaintFile.exportImage(PCARD.pc), png); }catch(Exception e){ throw new RuntimeException(e);} });
				check(png.exists() && png.length()>0, "export writes a PNG");
				blank();
				edt(() -> { try{ PaintTool.owner = PCARD.pc; PaintTool.pasteAsSelection(PaintFile.read(png)); }catch(Exception e){ throw new RuntimeException(e);} });
				sleep(200);
				check(PCARD.pc.floating!=null && PCARD.pc.tool instanceof SelectTool, "import floats the picture with the select tool");
				commit();
				check(cardPixel(70,70)==0xFF000000, "imported picture committed");
				png.delete(); dir.delete();
				// --- the zoom property from a script
				edt(() -> { try{ TUtil.SetProperty(null, "zoom", "400"); }catch(Exception e){ throw new RuntimeException(e);} });
				check(PCARD.pc.bit==4, "set the zoom to 400: "+PCARD.pc.bit);
				edt(() -> { try{ TUtil.SetProperty(null, "zoom", "100"); }catch(Exception e){ throw new RuntimeException(e);} });
				check(PCARD.pc.bit==1, "set the zoom to 100");
			}
			finally{
				edt(() -> { PaintTool.brushSize = savedSize; PaintTool.setZoom(PCARD.pc, 1, -1, -1); });
			}
		}
	}

	static class TransformScenarios {
		void cardMenu(String cmd) throws Exception { edt(() -> new GMenuPaint().actionPerformed(new ActionEvent(PCARD.pc, 0, cmd))); sleep(200); }
		void blank() throws Exception {
			newBlankBackground();
			sleep(1000);
			chooseCardTool("Brush"); sleep(200);
		}
		void key(char ch, int code, int modifiers) throws Exception {
			edt(() -> {
				Component target = PCARD.pc.mainPane;
				GUI.gui.keyPressed(new KeyEvent(target, KeyEvent.KEY_PRESSED, System.currentTimeMillis(), modifiers, code, ch));
				GUI.gui.keyReleased(new KeyEvent(target, KeyEvent.KEY_RELEASED, System.currentTimeMillis(), modifiers, code, ch));
			});
			sleep(150);
		}
		void run() throws Exception {
			blank();
			boolean savedPower = PaintTool.powerKeys; int savedSpace = PaintTool.multiSpace; boolean savedMultiple = PaintTool.drawMultiple;
			boolean savedAA = PaintTool.antialias; int savedTol = PaintTool.fillTolerancePercent; int savedEraser = PaintTool.eraserSize;
			int savedSize = PCARD.pc.textSize; String savedFont = PCARD.pc.textFont;
			try{
				// --- handles: filled rect, select it, drag the SE handle, then rotate with the knob
				edt(() -> { PCARD.pc.fill = true; PCARD.pc.fore.pick(Color.BLACK); });
				chooseCardTool("Rect");
				drag(cardPt(100,100), cardPt(160,140), 6);
				edt(() -> PCARD.pc.fill = false);
				chooseCardTool("Select");
				drag(cardPt(100,100), cardPt(161,141), 6);
				FloatingSelection f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.bounds().equals(new Rectangle(100,100,61,41)), "selected the rectangle: "+(f==null?null:f.bounds()));
				screenshot("transform-handles");
				Rectangle b = f.bounds();
				drag(cardPt(b.x+b.width, b.y+b.height), cardPt(b.x+b.width+60, b.y+b.height+20), 6);
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.bounds().equals(new Rectangle(100,100,121,61)), "SE handle scales the selection: "+(f==null?null:f.bounds()));
				check(f!=null && f.image.getRGB(115,55)==0xFF000000, "scaled pixels are black");
				screenshot("transform-scaled");
				Point knob = edtGet(() -> PaintTool.rotateKnob(PCARD.pc.floating));
				Point centre = new Point(b.x+121/2, b.y+61/2);
				// 90 degrees clockwise around the centre (shift snaps to 15 degrees)
				int dx = knob.x-centre.x, dy = knob.y-centre.y;
				GUI.key[11] = 2;
				try{ drag(cardPt(knob.x, knob.y), cardPt(centre.x-dy+2, centre.y+dx+1), 8); }
				finally{ GUI.key[11] = 0; }
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.width()==61 && f.height()==121, "knob rotates by 90 degrees: "+(f==null?null:f.bounds()));
				screenshot("transform-rotated");
				click(cardPt(400,300)); sleep(200);
				check(edtGet(() -> PCARD.pc.floating)==null, "click outside commits");
				check(opaque(cardPixel(centre.x, centre.y-50)) && !opaque(cardPixel(centre.x+50, centre.y)), "committed pixels are the rotated shape");
				cardMenu("Undo Paint");
				sleep(200);

				// --- Power Keys: off by default; menu turns them on; H flips, ] rotates, 3 sets the line size
				blank();
				edt(() -> PCARD.pc.fill = true);
				chooseCardTool("Rect");
				drag(cardPt(20,20), cardPt(60,40), 4);
				edt(() -> { PCARD.pc.fore.pick(Color.RED); });
				drag(cardPt(60,20), cardPt(100,40), 4);
				edt(() -> { PCARD.pc.fore.pick(Color.BLACK); PCARD.pc.fill = false; });
				chooseCardTool("Select");
				drag(cardPt(20,20), cardPt(101,41), 4);
				check(!PaintTool.powerKeys, "power keys start off");
				key('h', KeyEvent.VK_H, 0);
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.image.getRGB(10,10)==0xFF000000, "H without power keys does nothing");
				cardMenu("Power Keys");
				check(PaintTool.powerKeys, "Options > Power Keys turns them on");
				key('h', KeyEvent.VK_H, 0);
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.image.getRGB(10,10)==0xFFFF0000 && f.image.getRGB(70,10)==0xFF000000, "H = Flip Horizontal");
				key(']', KeyEvent.VK_CLOSE_BRACKET, 0);
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.width()==21 && f.height()==81, "] = Rotate Right: "+(f==null?null:f.bounds()));
				float line = PaintTool.lineSize;
				key('3', KeyEvent.VK_3, 0);
				check(PaintTool.lineSize==3, "3 = line size 3");
				PaintTool.lineSize = line;
				key('h', KeyEvent.VK_H, InputEvent.META_DOWN_MASK);
				f = edtGet(() -> PCARD.pc.floating);
				check(f!=null && f.width()==21, "command-H is not a power key");
				cardMenu("Power Keys");
				check(!PaintTool.powerKeys, "menu toggles them off again");
				click(cardPt(400,300)); sleep(200);

				// --- Draw Multiple spacing
				blank();
				edt(() -> { PCARD.pc.fill = false; });
				chooseCardTool("Rect");
				cardMenu("Draw Multiple");
				cardMenu("Multiple Space 9");
				check(PaintTool.drawMultiple && PaintTool.multiSpace==9, "menu sets Draw Multiple + spacing 9");
				// 30 drag steps of 3px: every rectangle leaves its right edge on row 55
				drag(cardPt(50,50), cardPt(140,140), 30);
				int drawn = 0;
				for(int x=52; x<=141; x+=1) if(opaque(cardPixel(x, 55))) drawn++;
				log("multiSpace 9 right edges="+drawn);
				check(drawn>=8 && drawn<=14, "spacing 9 leaves about every third rectangle (right edges="+drawn+")");
				cardMenu("Multiple Space 1");
				drag(cardPt(50,200), cardPt(140,290), 30);
				int drawn1 = 0;
				for(int x=52; x<=141; x+=1) if(opaque(cardPixel(x, 205))) drawn1++;
				log("multiSpace 1 right edges="+drawn1);
				check(drawn1>=25, "spacing 1 leaves every rectangle ("+drawn1+")");
				cardMenu("Draw Multiple");
				screenshot("multi-space");

				// --- paint text follows size and colour changes while typing; antialias menu respected on commit
				blank();
				PCARD.pc.textSize = 12;
				PaintTool.antialias = false;
				cardMenu("Antialias"); //on
				check(PaintTool.antialias, "Antialias menu on");
				chooseCardTool("Type");
				click(cardPt(30,60)); sleep(200); type("Ag");
				Rectangle small = edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getBounds());
				edt(() -> TUtilShim.setTextSize(36));
				sleep(200);
				Rectangle large = edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getBounds());
				check(large.height>small.height+10, "size change grows the typing box: "+small+" -> "+large);
				edt(() -> PCARD.pc.fore.pick(new Color(0,0,255)));
				sleep(100);
				check(edtGet(() -> ((TypeTool)PCARD.pc.tool).area.getForeground()).equals(new Color(0,0,255)), "colour change recolours the typing text");
				screenshot("type-live");
				click(cardPt(400,300)); sleep(300);
				BufferedImage img = edtGet(() -> PaintUndo.copyInto(null, PCARD.pc.mainImg));
				Rectangle tb = bbox(img, new Rectangle(0,0,img.getWidth(),img.getHeight()));
				check(tb!=null && tb.height>=24, "committed at 36pt: "+tb);
				boolean grey = false;
				grey = softEdges(img);
				check(grey, "antialias on: soft edges");
				cardMenu("Antialias"); //off
				blank();
				chooseCardTool("Type");
				click(cardPt(30,60)); sleep(200); type("Ag");
				click(cardPt(400,300)); sleep(300);
				img = edtGet(() -> PaintUndo.copyInto(null, PCARD.pc.mainImg));
				grey = false;
				grey = softEdges(img);
				check(!grey, "antialias off: hard edges");
				screenshot("type-aliased");

				// --- tool options for the bucket, polygon and eraser
				JPopupMenu bucket = edtGet(() -> GToolOptions.build("PaintBucket"));
				check(bucket!=null, "bucket has a fill tolerance option");
				JPopupMenu poly = edtGet(() -> GToolOptions.build("Poly"));
				check(poly!=null, "polygon has a draw-filled option");
				JPopupMenu eraser = edtGet(() -> GToolOptions.build("Eraser"));
				check(eraser!=null, "eraser has a size option");
				edt(() -> PCARD.pc.toolbar.tb.setVisible(true)); sleep(300);
				Pt eraserBtn = cardToolButton("Eraser");
				rightClick(eraserBtn); sleep(300);
				JPopupMenu shown = edtGet(() -> { for(Window w : Window.getWindows()){ if(w.isVisible() && w instanceof JWindow){ Component c = ((JWindow)w).getContentPane().getComponentCount()>0 ? ((JWindow)w).getContentPane().getComponent(0) : null; if(c instanceof JPopupMenu) return (JPopupMenu)c; } } for(Component c : PCARD.pc.toolbar.tb.getLayeredPane().getComponents()) if(c instanceof JPopupMenu && c.isVisible()) return (JPopupMenu)c; return null; });
				log("eraser right-click popup="+shown);
				edt(() -> { if(shown!=null) shown.setVisible(false); });
				edt(() -> MenuSelectionManager.defaultManager().clearSelectedPath());
				sleep(200);
				cardMenu("Undo Paint");
			}finally{
				PaintTool.setPowerKeys(savedPower); PaintTool.setMultiSpace(savedSpace); PaintTool.drawMultiple = savedMultiple;
				if(PaintTool.antialias!=savedAA) cardMenu("Antialias");
				PaintTool.fillTolerancePercent = savedTol; PaintTool.eraserSize = savedEraser;
				PCARD.pc.textSize = savedSize; PCARD.pc.textFont = savedFont;
				edt(() -> { PCARD.pc.fill = false; PCARD.pc.fore.pick(Color.BLACK); });
			}
		}
	}
	// set the paint text size the way a script's "set the textSize" does (refreshes the typing box)
	static class TUtilShim {
		static void setTextSize(int size){
			try{ TUtil.SetProperty(null, "textSize", Integer.toString(size)); }catch(Exception e){ throw new RuntimeException(e); }
		}
	}

	static class IconScenarios2 {
		static IconEditor visibleEditor(String type) throws Exception {
			return edtGet(() -> { IconEditor found=null; for(Window w : Window.getWindows()) if(w instanceof IconEditor && w.isVisible() && type.equals(((IconEditor)w).type)) found=(IconEditor)w; return found; });
		}
		static Pt tool(IconEditor e, String name) throws Exception { Component c = edtGet(() -> findButton(e.getContentPane(), name)); return new Pt(c, 5, 5); }
		static void menu(IconEditor e, String cmd) throws Exception { edt(() -> new IEMenuListener(e).actionPerformed(new ActionEvent(e, 0, cmd))); sleep(300); }

		void run() throws Exception {
			chooseCardTool("Browse"); sleep(200);
			Rsrc rsrc = PCARD.pc.stack.rsrc;
			// --- Create Color Version from the ICON: a cicn editor opens
			IconEditor mono = edtGet(() -> new IconEditor(PCARD.pc, rsrc, "ICON", 30001));
			sleep(600);
			menu(mono, "Create Color Version…");
			sleep(600);
			IconEditor color = visibleEditor("cicn");
			check(color!=null && color!=mono, "colour version opens its own editor");
			check(rsrc.getResource1(30001, "cicn")!=null, "cicn resource created");
			edt(() -> mono.dispose()); sleep(200);
			check(PaintTool.owner==color || PaintTool.owner==PCARD.pc, "owner after closing the mono editor: "+PaintTool.owner.getClass().getSimpleName());
			edt(() -> color.toFront()); sleep(200);
			// colour paint on the cicn
			click(tool(color, "Pencil")); sleep(200);
			edt(() -> color.fore.pick(new Color(255,0,0)));
			int b = color.zoom();
			drag(new Pt(color.mainPane, 1*b+b/2, 1*b+b/2), new Pt(color.mainPane, 10*b+b/2, 1*b+b/2), 8);
			check(color.mainImg.getRGB(5,1)==0xFFFF0000, "red pencil on the colour icon: "+Integer.toHexString(color.mainImg.getRGB(5,1)));
			// --- Image Size… 32x32 -> 48x48 (dialog is modal: fill it from a timer)
			javax.swing.Timer t = new javax.swing.Timer(200, ev -> {
				for(Window w : Window.getWindows()){
					if(w instanceof IconSizeDialog && w.isVisible()){
						IconSizeDialog d = (IconSizeDialog)w;
						d.widthField.setText("48"); d.heightField.setText("48");
						d.actionPerformed(new ActionEvent(d, 0, "OK"));
					}
				}
			});
			t.setRepeats(true); t.start();
			try{ menu(color, "Image Size…"); sleep(1200); } finally { t.stop(); }
			IconEditor big = visibleEditor("cicn");
			check(big!=null && big!=color && big.mainImg.getWidth()==48 && big.mainImg.getHeight()==48, "Image Size reopens the editor at 48x48: "+(big==null?"null":big.mainImg.getWidth()));
			check(!color.isDisplayable(), "old editor closed by Image Size");
			check(big.mainImg.getRGB(5,1)==0xFFFF0000, "pixels survive the resize");
			check(PaintTool.owner==big, "resized editor owns the paint tools");
			click(tool(big, "Pencil")); sleep(200);
			b = big.zoom();
			drag(new Pt(big.mainPane, 40*b+b/2, 40*b+b/2), new Pt(big.mainPane, 47*b+b/2, 40*b+b/2), 8);
			check(opaque(big.mainImg.getRGB(44,40)), "paint in the enlarged area");
			check(big.save(), "48x48 cicn saves");
			BufferedImage saved = rsrc.getImage(30001, "cicn");
			check(saved!=null && saved.getWidth()==48 && opaque(saved.getRGB(44,40)) && saved.getRGB(5,1)==0xFFFF0000, "saved cicn keeps size and colour: "+(saved==null?"null":saved.getWidth()+" "+Integer.toHexString(saved.getRGB(5,1))));
			edt(() -> big.dispose()); sleep(200);
			// --- CURS hot spot by clicking
			javax.imageio.ImageIO.write(new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB), "png", new File(PCARD.pc.stack.file.getParentFile(), "CURS_2000.png"));
			rsrc.addResource(2000, "CURS", "drive", "CURS_2000.png");
			IconEditor curs = edtGet(() -> new IconEditor(PCARD.pc, rsrc, "CURS", 2000));
			sleep(600);
			check(curs.hotSpotPickBtn!=null, "cursor editor has the hot spot panel");
			click(tool(curs, "Pencil")); sleep(200);
			b = curs.zoom();
			drag(new Pt(curs.mainPane, 0, 0), new Pt(curs.mainPane, 15*b, 15*b), 8);
			check(opaque(curs.mainImg.getRGB(8,8)), "cursor pencil diagonal");
			edt(() -> curs.hotSpotPickBtn.setSelected(true));
			click(new Pt(curs.mainPane, 12*b+b/2, 3*b+b/2)); sleep(200);
			log("hot spot="+curs.hotSpotX+","+curs.hotSpotY+" fields="+curs.hotXfld.getText()+","+curs.hotYfld.getText()+" picking="+curs.isPickingHotSpot());
			check(curs.hotSpotX==12 && curs.hotSpotY==3, "hot spot set by clicking the canvas");
			check(!curs.isPickingHotSpot(), "pick mode ends after one click");
			check(opaque(curs.mainImg.getRGB(8,8)) && !opaque(curs.mainImg.getRGB(12,3)), "hot spot click does not paint");
			click(new Pt(curs.mainPane, 12*b+b/2, 3*b+b/2)); sleep(200);
			check(opaque(curs.mainImg.getRGB(12,3)), "after picking, clicks paint again");
			check(curs.save(), "cursor saves");
			Rsrc.rsrcClass res = rsrc.getResource1(2000, "CURS");
			check(res!=null && res.hotsporleft==12 && res.hotsportop==3, "saved hot spot: "+(res==null?"null":res.hotsporleft+","+res.hotsportop));
			edt(() -> curs.dispose()); sleep(200);
		}
	}
}
