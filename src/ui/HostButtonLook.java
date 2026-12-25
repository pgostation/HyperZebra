import java.awt.Graphics2D;
import java.awt.Insets;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import javax.swing.ImageIcon;
import javax.swing.JComponent;
import javax.swing.JRootPane;
import javax.swing.RepaintManager;
import javax.swing.SwingConstants;

/**
 * The buttons the card window leaves to this computer's look-and-feel (standard, default and pop-up), drawn by the same Swing
 * classes into a frame of a visual effect. The frames of a go are drawn by CardRenderer (SwingLiveTransition: both cards go
 * on moving, and the card left has no components any more), whose own drawing of these styles is the browser player's: a
 * standard button 23 pixels high or more, a disabled or a default one changed its look for as long as the effect played.
 * Each is drawn by a component made for it that is in no window.
 */
final class HostButtonLook {
	private HostButtonLook(){}

	/** Aqua's mark on the components of a window (AquaFocusHandler): whether it is the active one. A default button is blue then. */
	private static final String WINDOW_ACTIVE = "Frame.active";

	/** Whether the card window has the look-and-feel draw this button */
	static boolean draws(OButton b){ return b.style==0 || b.style==6 || b.style==8; }

	/**
	 * (EDT) Draws the button whole, at 0, 0 in card pixels.
	 * @param card the card it is shown on (its own, or one with its background)
	 * @param icon the icon it shows now, or null
	 * @param pictured the icon is the picture of a PICT button, which shows no name
	 */
	static void paint(Graphics2D g, OButton b, OCard card, BufferedImage icon, boolean pictured){
		Graphics2D g2 = (Graphics2D)g.create();
		try{
			//components have the window's size (the display zoom), frames the card's
			Rectangle window = Host.get().toPhysical(b.left, b.top, b.width, b.height);
			if(window.width<=0 || window.height<=0) return;
			windowPixels(g2, b.width, b.height, window.width, window.height);
			if(b.style!=8){ paintPush(g2, b, card, icon, pictured, window); return; }
			//a pop-up holds its drawing back while the screen is locked, which it is during an effect (HZ.partsHeld)
			boolean capturing = HZ.capturingEffect;
			HZ.capturingEffect = true;
			try{ paintPopup(g2, b, window); }finally{ HZ.capturingEffect = capturing; }
		}finally{
			g2.dispose();
		}
	}

	/** Draws in the pixels of a component (its size in the window) from here on, not in the card's (the part's size) */
	static void windowPixels(Graphics2D g, int width, int height, int windowWidth, int windowHeight){
		if(windowWidth==width && windowHeight==height) return;
		g.scale((double)width/windowWidth, (double)height/windowHeight);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BILINEAR);
	}

	/** A standard or default button as PartViews.buildOButton sets its component up */
	private static void paintPush(Graphics2D g, OButton b, OCard card, BufferedImage icon, boolean pictured, Rectangle window){
		boolean styledName = (b.textStyle&(8|16))!=0 && icon==null;
		MyButton button = new MyButton(b, b.showName && !pictured && !styledName ? b.name : "");
		button.standIn = true;
		button.autoHilite = false;
		button.hilite = b.hilite;
		button.setFocusPainted(false);
		button.setForeground(b.color);
		button.setBackground(b.bgColor);
		button.setEnabled(b.enabled);
		button.setFont(OObject.stackFont(b.textFont, b.textStyle&0x03, b.textSize*Host.get().scale()));
		if(icon!=null){
			button.setIcon(b.makeButtonIcon(new ImageIcon(icon)));
			button.setHorizontalTextPosition(SwingConstants.CENTER);
			button.setVerticalTextPosition(SwingConstants.BOTTOM);
		}
		button.setHorizontalAlignment(b.textAlign==0 ? SwingConstants.LEFT : b.textAlign==2 ? SwingConstants.RIGHT : SwingConstants.CENTER);
		button.setMargin(new Insets(0, 0, 0, 0));
		if(isDefault(b, card)){
			JRootPane root = new JRootPane();
			root.getContentPane().add(button);
			root.setDefaultButton(button);
		}
		paint(g, button, b.btn, window.width, window.height);
	}

	/** A window has one default button, the last default style one made for it: a card's parts are made front to back, then its
	 *  background's (TTalk's go, OCardBase.buidParts) */
	private static boolean isDefault(OButton b, OCard card){
		if(b.style!=6) return false;
		for(OCardBase owner : new OCardBase[]{card==null ? null : card.bg, card}){
			if(owner==null) continue;
			for(OObject part : owner.stacking()) if(part instanceof OButton o && o.style==6) return o.id==b.id && o.parent==b.parent;
		}
		return true;
	}

	private static void paintPopup(Graphics2D g, OButton b, Rectangle window){
		int title = Host.get().toPhysical(OButton.popupNameWidthFor(b, b.width));
		int height = b.height==19 ? Host.get().toPhysical(20) : window.height; //(MyPopup.setBounds)
		if(title>0){
			MyPopupNameLabel label = new MyPopupNameLabel();
			label.btnData = b;
			label.standIn = true;
			label.setOpaque(true);
			label.setText(b.name);
			label.setForeground(b.color);
			label.setBackground(b.bgColor);
			label.setEnabled(b.enabled);
			label.setFont(OObject.stackFont(b.textFont, b.textStyle&0x03, b.textSize*Host.get().scale()));
			paint(g, label, b.popupNameLabel, title, height);
		}
		if(window.width<=title) return;
		MyPopup popup = new MyPopup(b, b.getText().split("\n"));
		popup.standIn = true;
		popup.setForeground(b.color);
		popup.setBackground(b.bgColor);
		popup.setEnabled(b.enabled);
		if(b.selectedLine>=0 && b.selectedLine<=popup.getItemCount()) popup.setSelectedIndex(b.selectedLine-1);
		resize(popup, window.width-title, height);
		popup.setFont(OObject.stackFont(b.textFont, b.textStyle&0x03, b.textSize)); //(after its size: whether Aqua's small look is needed)
		g.translate(title, 0);
		paint(g, popup, b.popup, window.width-title, height);
	}

	/** Sets the size without the setBounds of the card's components, which takes card coordinates (and gives a pop-up's name its label) */
	@SuppressWarnings("deprecation")
	private static void resize(JComponent c, int width, int height){ c.reshape(0, 0, width, height); }

	/** onCard: the card's own component of the part while it has one (its window's state) */
	private static void paint(Graphics2D g, JComponent c, JComponent onCard, int width, int height){
		JComponent window = onCard!=null ? onCard : PCARD.pc==null ? null : PCARD.pc.mainPane;
		if(window!=null) c.putClientProperty(WINDOW_ACTIVE, window.getClientProperty(WINDOW_ACTIVE));
		resize(c, width, height);
		c.doLayout(); //(a component in no window is not validated)
		print(g, c, width, height);
	}

	/** Draws a component whole, straight into the frame */
	static void print(Graphics2D g, JComponent c, int width, int height){
		RepaintManager manager = RepaintManager.currentManager(c);
		boolean buffering = manager.isDoubleBufferingEnabled();
		manager.setDoubleBufferingEnabled(false); //(VEffect.paintCurrentPanel)
		Graphics2D cg = (Graphics2D)g.create();
		try{
			cg.clipRect(0, 0, width, height);
			c.print(cg);
		}finally{
			cg.dispose();
			manager.setDoubleBufferingEnabled(buffering);
		}
	}
}
