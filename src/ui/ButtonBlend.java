import java.awt.AlphaComposite;
import java.awt.Color;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.geom.AffineTransform;
import java.awt.image.BufferedImage;
import java.util.function.Consumer;
import javax.swing.JComponent;

/**
 * The card window's buttons that go over the card as one picture: see-through ones (blendingMode blend, blendingLevel below
 * 100) and those added, multiplied … over it (BlendModes.drawn). The component paints itself whole into a picture - body,
 * frame, name, icon - and that goes over what is under it, as the card renderer does it (CardRenderer.part). Set on the
 * component's own drawing instead, the level came after the body, which the button classes fill first: it stayed opaque.
 */
final class ButtonBlend {
	private ButtonBlend(){}

	/** Whether the button goes over the card as a picture (copy, and blend at level 100, are simply drawn) */
	static boolean applies(OButton b){
		return b!=null && (b.blendMode==BlendModes.BLEND && b.blendLevel<100 || BlendModes.drawn(b.blendMode));
	}
	/** The blendingLevel as an alpha */
	static float level(OButton b){
		return Math.max(0, Math.min(100, b.blendLevel))/100f;
	}

	/** Draws the component c of the button over what g has. whole: the component's own painting, into the picture */
	static void paint(JComponent c, OButton b, Graphics2D g, Consumer<Graphics> whole){
		int w = c.getWidth(), h = c.getHeight();
		float level = level(b);
		if(w>0 && h>0 && level>0){
			double density = Math.max(1, Math.abs(g.getTransform().getScaleX()));
			//only what is painted again (at a whole density: at 1.25 the picture's pixels would not fall on the window's)
			Rectangle part = new Rectangle(0, 0, w, h), clip = density==Math.rint(density) ? g.getClipBounds() : null;
			if(clip!=null) part = part.intersection(clip);
			if(!part.isEmpty()){
				BufferedImage picture = new BufferedImage((int)Math.ceil(part.width*density), (int)Math.ceil(part.height*density), BufferedImage.TYPE_INT_ARGB);
				Graphics2D pg = picture.createGraphics();
				try{
					pg.scale(density, density);
					pg.translate(-part.x, -part.y);
					pg.clipRect(0, 0, w, h); //(the button classes ask for the clip: a picture's graphics has none)
					whole.accept(pg);
				}finally{ pg.dispose(); }
				Graphics2D over = (Graphics2D)g.create();
				try{
					over.setComposite(BlendModes.drawn(b.blendMode) ? new BlendComposite(b.blendMode, level) : AlphaComposite.getInstance(AlphaComposite.SRC_OVER, level));
					over.drawImage(picture, new AffineTransform(1/density, 0, 0, 1/density, part.x, part.y), null);
				}finally{ over.dispose(); }
			}
		}
		//the Button tool shows where it is, however faint
		if(Host.get().authToolActive() && AuthTool.tool instanceof ButtonTool && ButtonGUI.gui.target!=c && MyButton.paintsOnCurrentCard(c, b)){
			g.setColor(Color.BLACK);
			Rectangle outline = ButtonGUI.localOutlineBounds(w, h);
			g.drawRect(outline.x, outline.y, outline.width, outline.height);
		}
	}
}
