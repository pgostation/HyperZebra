import java.awt.Component;
import java.awt.Graphics;
import java.awt.KeyboardFocusManager;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.concurrent.atomic.AtomicInteger;
import javax.swing.JComponent;
import javax.swing.SwingUtilities;
import javax.swing.text.JTextComponent;

/**
 * Myst Preview's book cards: HyperTint blits its picture into the card window (CardWindow68k.overlay, painted last by
 * MyPanel.paint) over an unlocked, visible rectangle field. In HyperCard the picture covers the field and nothing puts
 * an insertion point in it when the card opens. HyperZebra showed the field with a blinking caret over the picture:
 * (1) Swing gave the first focusable part (the unlocked field) the focus when the card window was shown or activated;
 * (2) a field repainting only itself (caret blink, new text) was drawn without the card panel, so the overlay was not
 * painted over it. The same paint covered the parts lying over the field: つばめ飛ぶ's map is a locked, opaque field over
 * the whole card, and a click on it moved Swing's caret, which repaints the whole field - the characters (card buttons
 * with icons) vanished during the talk while the map stayed. Likewise a scrolling field scrolled by the user was moved by
 * Swing's BLIT scroll together with the parts over it, which were not painted again.
 * Runs the test stack copy (its fields "Log" and "Scratch" are unlocked) in a scratch folder; needs a screen.
 */
public class CardOverlayFocusTest {
	static int failures = 0;
	static void check(boolean ok, String name){ if(!ok){ failures++; System.out.println("FAIL: "+name); } }

	static OField field(String name){
		for(OField f : PCARD.pc.stack.curCard.fldList) if(name.equals(f.name)) return f;
		return null;
	}
	static Component focusOwner() throws Exception {
		Component[] owner = new Component[1];
		SwingUtilities.invokeAndWait(() -> owner[0] = KeyboardFocusManager.getCurrentKeyboardFocusManager().getFocusOwner());
		return owner[0];
	}
	static boolean cardWindowActive() throws Exception {
		boolean[] active = new boolean[1];
		SwingUtilities.invokeAndWait(() -> active[0] = KeyboardFocusManager.getCurrentKeyboardFocusManager().getActiveWindow()==PCARD.pc);
		return active[0];
	}

	/** Lets the field repaint itself (as its caret does) and returns how often the card panel painted under it meanwhile:
	 *  a probe part laid behind the field paints only when the paint starts at the panel, where the overlay is drawn. */
	static int panelPaintsForFieldRepaint(JComponent fieldComponent) throws Exception {
		Rectangle r = fieldComponent.getBounds();
		return probePaints(new Rectangle(r.x+2, r.y+2, 4, 4), false, () -> fieldComponent.repaint(1, 1, 3, 3));
	}

	/** How often a probe part at {@code bounds} (card panel pixels), laid in front of the card's parts or behind them, is
	 *  painted while {@code repaint} runs on the event thread. */
	static int probePaints(Rectangle bounds, boolean inFront, Runnable repaint) throws Exception {
		AtomicInteger paints = new AtomicInteger();
		JComponent probe = new JComponent(){
			private static final long serialVersionUID = 1L;
			@Override protected void paintComponent(Graphics g){ paints.incrementAndGet(); }
		};
		probe.setOpaque(false);
		SwingUtilities.invokeAndWait(() -> {
			probe.setBounds(bounds);
			PCARD.pc.mainPane.add(probe, inFront ? 0 : PCARD.pc.mainPane.getComponentCount());
			PCARD.pc.mainPane.paintImmediately(PCARD.pc.mainPane.getBounds());
		});
		Thread.sleep(100);
		SwingUtilities.invokeAndWait(() -> {});
		paints.set(0);
		SwingUtilities.invokeAndWait(repaint);
		Thread.sleep(200); // CardRepaintManager hands requests over at the end of a frame
		SwingUtilities.invokeAndWait(() -> {});
		int n = paints.get();
		SwingUtilities.invokeAndWait(() -> { PCARD.pc.mainPane.remove(probe); PCARD.pc.mainPane.repaint(); });
		return n;
	}

	/** A click of the user's at {@code p} (card panel pixels): pressed and released on the card window, which hands it
	 *  to the part under the pointer as AWT does. */
	static void click(java.awt.Point p){
		java.awt.Point w = SwingUtilities.convertPoint(PCARD.pc.mainPane, p, PCARD.pc);
		long now = System.currentTimeMillis();
		PCARD.pc.dispatchEvent(new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_PRESSED, now,
			java.awt.event.InputEvent.BUTTON1_DOWN_MASK, w.x, w.y, 1, false, java.awt.event.MouseEvent.BUTTON1));
		PCARD.pc.dispatchEvent(new java.awt.event.MouseEvent(PCARD.pc, java.awt.event.MouseEvent.MOUSE_RELEASED, now+50,
			0, w.x, w.y, 1, false, java.awt.event.MouseEvent.BUTTON1));
	}

	/** The middle pixel of the card panel as it paints on the screen, or ({@code capture}) as an external's snapshot takes it. */
	static int panelPixel(boolean capture) throws Exception {
		int[] rgb = new int[1];
		SwingUtilities.invokeAndWait(() -> {
			JComponent pane = PCARD.pc.mainPane;
			BufferedImage image = new BufferedImage(pane.getWidth(), pane.getHeight(), BufferedImage.TYPE_INT_RGB);
			java.awt.Graphics2D g = image.createGraphics();
			try{ if(capture) VEffect.paintCurrentPanel(g); else pane.paint(g); }finally{ g.dispose(); }
			rgb[0] = image.getRGB(image.getWidth()/2, image.getHeight()/2);
		});
		return rgb[0];
	}

	/** ColorizeHC rebuilds its offscreen colour picture while the locked window still shows the previous card.
	 *  Force a paint between the unlock and the CopyBits hook: the bare card must never appear there. */
	static void colorUnlock(boolean implicit, BufferedImage before, BufferedImage after) throws Exception {
		java.util.concurrent.CountDownLatch done = new java.util.concurrent.CountDownLatch(1);
		java.util.concurrent.atomic.AtomicReference<Throwable> error = new java.util.concurrent.atomic.AtomicReference<>();
		TTalk.runOnScriptThread(() -> {
			UiHost saved = UiHost.get();
			try{
				UiHost.set(new UiHost(){
					@Override boolean hasCardPane(){ return true; }
					@Override boolean xcmd68kCardDrawingHooked(OStack stack){ return true; }
					@Override void cardWindow68kHoldScreen(){ CardWindow68k.holdScreen(); }
					@Override void cardWindow68kReleaseScreen(){ CardWindow68k.releaseScreen(); }
					@Override void vEffectVisualEffect(int effect, int to, int speed){ VEffect.visualEffect(effect, to, speed); }
					@Override void unlockScreenAtIdle(){ VEffect.visualEffect(0, 0, 3); }
					@Override boolean xcmd68kRedrawHookedCards(OStack stack){
						try{
							check(!HZ.lockedScreen, "the colour hook runs after unlocking ("+implicit+")");
							check((panelPixel(false)&0xffffff)==0x3060a0, "the previous colour picture stays visible until the hook finishes ("+implicit+")");
							check((panelPixel(true)&0xffffff)!=0x3060a0, "the hook can capture the new bare card ("+implicit+")");
							CardWindow68k.overlay = after;
						}catch(Exception e){ throw new RuntimeException(e); }
						return true;
					}
				});
				CardWindow68k.overlay = before;
				VEffect.setOldOff();
				HZ.lockedScreen = true;
				TTalk.lockScreenDepth = 1;
				CardWindow68k.overlay = null;
				if(implicit){
					java.lang.reflect.Method idle = TTalk.class.getDeclaredMethod("returnToIdle");
					idle.setAccessible(true); idle.invoke(null);
				}else check(!String.valueOf(NavigationTest.run("unlock screen")).startsWith("ERROR:"), "explicit colour unlock succeeds");
				check(CardWindow68k.held==null && (panelPixel(false)&0xffffff)==0xc02020, "the completed colour picture shows after unlocking ("+implicit+")");
			}catch(Throwable e){ error.set(e); }
			finally{
				UiHost.set(saved); HZ.lockedScreen = false; TTalk.lockScreenDepth = 0;
				CardWindow68k.overlay = null; CardWindow68k.releaseScreen(); done.countDown();
			}
		});
		if(!done.await(10, java.util.concurrent.TimeUnit.SECONDS)) throw new AssertionError("colour unlock timeout");
		if(error.get()!=null) throw new AssertionError("colour unlock", error.get());
		NavigationTest.waitIdle();
	}

	/**
	 * 3D Mix Bug Hunt card 12: a game tick locks the screen without a picture (lock screen, 60 a second while the stack has
	 * stepFrame) from the script thread while the event thread paints the card. The parts checked the lock as they came to
	 * be painted, so a paint begun unlocked drew the background and the 3D space and left out every part after the lock: the
	 * window flickered without its buttons and fields. Here a part laid behind the others sets that lock as it is painted.
	 */
	static void lockedMidPaint() throws Exception {
		NavigationTest.waitIdle();
		JComponent fieldComponent = field("Scratch").getComponent();
		Rectangle fr = fieldComponent.getBounds();
		int w = PCARD.pc.mainPane.getWidth(), h = PCARD.pc.mainPane.getHeight();
		JComponent locker = new JComponent(){
			private static final long serialVersionUID = 1L;
			@Override protected void paintComponent(Graphics g){ if(!HZ.lockedScreen) VEffect.lockLazily(); }
		};
		BufferedImage[] shots = new BufferedImage[2];
		SwingUtilities.invokeAndWait(() -> {
			for(int i=0; i<2; i++){
				if(i==1){ locker.setBounds(0, 0, w, h); PCARD.pc.mainPane.add(locker, PCARD.pc.mainPane.getComponentCount()); }
				shots[i] = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
				Graphics g = shots[i].createGraphics();
				try{ PCARD.pc.mainPane.paint(g); }finally{ g.dispose(); }
			}
			PCARD.pc.mainPane.remove(locker);
			HZ.lockedScreen = false; VEffect.lazyLock = false; CardRepaintManager.takeLazyDirty();
			PCARD.pc.mainPane.repaint();
		});
		int differ = 0;
		for(int y=fr.y; y<fr.y+fr.height; y++) for(int x=fr.x; x<fr.x+fr.width; x++) if(shots[0].getRGB(x, y)!=shots[1].getRGB(x, y)) differ++;
		check(differ==0, "a paint begun unlocked still draws the parts when a game tick locks the screen midway ("+differ+" pixels of the field differ)");
	}

	public static void main(String[] args) throws Exception {
		Path dir = Files.createTempDirectory("hzoverlayfocus");
		Path main = dir.resolve("Overlay.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), main);
		new Thread(() -> { try{ PCARD.main(new String[]{main.toString()}); }catch(Exception e){ e.printStackTrace(); } }).start();
		long t0 = System.currentTimeMillis();
		while(PCARD.pc==null || PCARD.pc.stack==null || PCARD.pc.stack.curCard==null || !TTalk.idle){
			Thread.sleep(200);
			if(System.currentTimeMillis()-t0>60000){ System.out.println("FAIL: boot timeout"); System.exit(1); }
		}
		Thread.sleep(1000);

		OField scratch = field("Scratch");
		check(scratch!=null && scratch.getComponent()!=null && scratch.getComponent().isShowing(), "the unlocked rectangle field is on the card");
		check(scratch!=null && scratch.fld!=null && scratch.fld.isFocusable() && scratch.fld.isEditable(), "the field takes typing (unlocked, browse tool)");

		// (1) no insertion point when the card window is shown or activated
		check(PCARD.pc.getFocusTraversalPolicy().getInitialComponent(PCARD.pc)==null, "showing the card window focuses no part");
		check(PCARD.pc.getFocusTraversalPolicy().getDefaultComponent(PCARD.pc)==null, "activating the card window focuses no part");
		Component owner = focusOwner();
		check(!(owner instanceof JTextComponent), "no field has the focus after the stack opened: "+owner);
		if(cardWindowActive()){
			// a script's select still puts the insertion point there, and going to another card takes it away
			NavigationTest.run("select after text of field \"Scratch\"");
			Thread.sleep(300);
			check(focusOwner() instanceof JTextComponent, "select puts the insertion point in the field");
			NavigationTest.run("go next");
			NavigationTest.waitIdle();
			check(!(focusOwner() instanceof JTextComponent), "the insertion point goes with the card: "+focusOwner());
			NavigationTest.run("go prev");
			NavigationTest.waitIdle();
			check(!(focusOwner() instanceof JTextComponent), "and does not come back with it: "+focusOwner());
		}
		else TestSkip.part("card window not active: the focus checks after select are not run");

		// (2) an external's drawing over the card is painted over a field that repaints itself
		scratch = field("Scratch");
		JComponent fieldComponent = scratch.getComponent();
		Rectangle fr = fieldComponent.getBounds();
		check(probePaints(new Rectangle(fr.x+2, fr.y+2, 4, 4), true, () -> fieldComponent.repaint(1, 1, 3, 3))>0,
			"a part lying over a field that repaints itself is painted again");
		check(probePaints(new Rectangle(fr.x+fr.width-8, fr.y+fr.height-8, 4, 4), true, () -> fieldComponent.repaint(1, 1, 3, 3))==0,
			"a part beside the repainted spot is not (the check can tell)");

		// つばめ飛ぶ: a click on the locked map field moves Swing's caret, which repaints the field (on macOS all of it);
		// the characters over it must stay
		NavigationTest.run("put \"aaaaaaaaaaaaaaaaaaaaaaaaaaaaaa\" into field \"Scratch\"");
		NavigationTest.run("set lockText of field \"Scratch\" to true");
		NavigationTest.waitIdle();
		MyTextArea lockedArea = scratch.fld;
		SwingUtilities.invokeAndWait(() -> lockedArea.setCaretPosition(0));
		java.awt.Point inField = new java.awt.Point(fr.x+fr.width/2, fr.y+8);
		check(probePaints(new Rectangle(fr.x, fr.y, fr.width, 20), true, () -> click(inField))>0,
			"a part over a locked field is painted again when a click moves the field's caret");
		check(lockedArea.getCaretPosition()>0, "the click moved the caret (the repaint that covered the characters): "+lockedArea.getCaretPosition());
		NavigationTest.run("set lockText of field \"Scratch\" to false");
		NavigationTest.run("put empty into field \"Scratch\"");
		NavigationTest.waitIdle();

		// a scrolling field scrolled by the user (scroll bar, wheel): Swing's BLIT scroll copied the pixels of the parts lying
		// over the field along with the text and did not paint those parts again
		NavigationTest.run("put empty into field \"Log\"\nrepeat with i=1 to 200\nput \"line \"&i&return after field \"Log\"\nend repeat\nset scroll of field \"Log\" to 0");
		NavigationTest.waitIdle();
		javax.swing.JScrollPane logPane = (javax.swing.JScrollPane)field("Log").scrollPane;
		Rectangle lr = logPane.getBounds();
		check(probePaints(new Rectangle(lr.x+40, lr.y+40, 20, 20), true, () -> logPane.getVerticalScrollBar().setValue(60))>0,
			"a part over a scrolling field is painted again when the user scrolls the field");
		NavigationTest.run("put empty into field \"Log\"");
		NavigationTest.waitIdle();
		int w = PCARD.pc.stack.width, h = PCARD.pc.stack.height;
		BufferedImage drawn = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for(int y=0; y<h; y++) for(int x=0; x<w; x++) drawn.setRGB(x, y, 0xff3060a0);
		CardWindow68k.overlay = drawn;
		try{
			check(panelPaintsForFieldRepaint(fieldComponent)>0, "with HyperTint's picture on the card the field's repaint goes through the card panel (overlay on top)");
		}finally{
			CardWindow68k.overlay = null;
			SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint());
		}

		// (3) a part shown or hidden that an external redraws (ColorizeHC on HyperCard's CopyBits): the window keeps the old
		// picture until the external has drawn (G'S LAIR's white monster button flashed between Swing's repaint and the
		// external's drawing), while the external's own capture of the card sees the change
		BufferedImage after = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for(int y=0; y<h; y++) for(int x=0; x<w; x++) after.setRGB(x, y, 0xffc02020);
		CardWindow68k.overlay = drawn;
		try{
			CardWindow68k.holdScreen();
			CardWindow68k.overlay = after;
			check((panelPixel(false)&0xffffff)==0x3060a0, "while held the card window shows the picture from before the change");
			check((panelPixel(true)&0xffffff)==0xc02020, "the external's capture of the card sees the change");
			CardWindow68k.releaseScreen();
			check(CardWindow68k.held==null && (panelPixel(false)&0xffffff)==0xc02020, "released, the card window shows the external's new drawing");
		}finally{
			CardWindow68k.releaseScreen();
			CardWindow68k.overlay = null;
			SwingUtilities.invokeAndWait(() -> PCARD.pc.mainPane.repaint());
		}
		colorUnlock(false, drawn, after);
		colorUnlock(true, drawn, after);
		lockedMidPaint();

		if(failures==0) System.out.println("Card overlay/focus tests passed.");
		else System.out.println(failures+" card overlay/focus test(s) failed.");
		System.exit(failures==0 ? 0 : 1);
	}
}
