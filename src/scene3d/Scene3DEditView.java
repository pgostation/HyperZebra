import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.event.KeyEvent;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import javax.swing.JComponent;

/**
 * The desktop's 3D edit view (3D Scene Info, and the card window's 3D editing: Scene3DCardEdit): a Swing component round
 * {@link Scene3DEditor}, which holds the editing (the editor's camera, the chosen thing, the handles) and is the same in the
 * browser player. This gives it the mouse, the wheel and the keys, and draws its picture and handles with Java2D.
 */
final class Scene3DEditView extends JComponent {
	static final int MOVE=Scene3DEditor.MOVE,TURN=Scene3DEditor.TURN,SIZE=Scene3DEditor.SIZE;
	final Scene3DEditor ed;
	private BufferedImage picture;
	/** The host's own keys, before the editor's (the card window's editing: Delete, the arrows); true when it took the key */
	java.util.function.Predicate<KeyEvent> hostKey;

	Scene3DEditView(Scene3DPart part){
		ed=new Scene3DEditor(part);
		ed.repaint=this::repaint;
		setPreferredSize(new Dimension(480,360));
		setFocusable(true);
		getAccessibleContext().setAccessibleName(International.t("3D view: drag the handles to move, turn or size"));
		javax.swing.event.MouseInputAdapter mouse=new javax.swing.event.MouseInputAdapter(){
			@Override public void mousePressed(MouseEvent e){
				requestFocusInWindow();
				fit();
				ed.press(e.getX(),e.getY(),orbitButton(e),e.isShiftDown());
				if(e.getClickCount()==2&&ed.chosen!=null&&ed.onOpen!=null)ed.onOpen.accept(ed.chosen);
			}
			@Override public void mouseDragged(MouseEvent e){ fit(); ed.drag(e.getX(),e.getY(),e.isShiftDown()); }
			@Override public void mouseReleased(MouseEvent e){ ed.release(); }
			@Override public void mouseMoved(MouseEvent e){ fit(); ed.hover(e.getX(),e.getY()); }
		};
		addMouseListener(mouse);
		addMouseMotionListener(mouse);
		addMouseWheelListener(e->ed.wheel(e.getPreciseWheelRotation()));
		addKeyListener(new java.awt.event.KeyAdapter(){
			@Override public void keyPressed(KeyEvent e){
				if(hostKey!=null&&hostKey.test(e)){ e.consume(); return; }
				if(ed.key(e.getKeyChar(),e.getKeyCode()==KeyEvent.VK_ESCAPE))e.consume();
			}
		});
	}
	@Override public javax.accessibility.AccessibleContext getAccessibleContext(){
		if(accessibleContext==null)accessibleContext=new AccessibleJComponent(){
			@Override public javax.accessibility.AccessibleRole getAccessibleRole(){ return javax.accessibility.AccessibleRole.CANVAS; }
		};
		return accessibleContext;
	}
	private static boolean orbitButton(MouseEvent e){ return javax.swing.SwingUtilities.isRightMouseButton(e)||e.isAltDown()||javax.swing.SwingUtilities.isMiddleMouseButton(e); }
	private void fit(){ ed.width=Math.max(1,getWidth()); ed.height=Math.max(1,getHeight()); }

	// what the editor does, for 3D Scene Info and the tests (the view's size first)
	void setMode(int m){ ed.setMode(m); }
	void choose(ONode3D n){ ed.choose(n); }
	void frameChosen(){ ed.frameChosen(); }
	Render3DScene.Camera camera(){ fit(); return ed.camera(); }
	float[] screen(float x,float y,float z){ fit(); return ed.screen(x,y,z); }
	float handleLength(){ fit(); return ed.handleLength(); }
	int handleAt(int x,int y){ fit(); return ed.handleAt(x,y); }
	void hover(int x,int y){ fit(); ed.hover(x,y); }
	void press(int x,int y,boolean orbit,boolean shift){ fit(); ed.press(x,y,orbit,shift); }
	void drag(int x,int y,boolean shift){ fit(); ed.drag(x,y,shift); }
	void release(){ ed.release(); }

	@Override protected void paintComponent(Graphics g0){
		Graphics2D g=(Graphics2D)g0.create();
		int w=getWidth(),h=getHeight();
		if(w<=0||h<=0)return;
		fit();
		double scale=Math.max(1,Math.min(2,g.getTransform().getScaleX()));
		int pw=(int)Math.round(w*scale),ph=(int)Math.round(h*scale);
		if(picture==null||picture.getWidth()!=pw||picture.getHeight()!=ph)picture=new BufferedImage(pw,ph,BufferedImage.TYPE_INT_ARGB);
		boolean drawn=ed.render(pw,ph,((DataBufferInt)picture.getRaster().getDataBuffer()).getData());
		if(drawn){
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
			g.drawImage(picture,0,0,w,h,null);
		}else if(!ed.overCard){ g.setColor(new Color(0x30,0x34,0x3c)); g.fillRect(0,0,w,h); }
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
		ed.draw(new Java2DPainter(g));
		g.dispose();
	}

	/** The editor's drawing in Java2D */
	private static final class Java2DPainter implements Scene3DEditor.Painter {
		private final Graphics2D g;
		Java2DPainter(Graphics2D g){ this.g=g; }
		public void color(int argb){ g.setColor(new Color(argb,true)); }
		public void stroke(float width,boolean dashed){
			g.setStroke(dashed?new BasicStroke(width,BasicStroke.CAP_BUTT,BasicStroke.JOIN_MITER,4,new float[]{4,3},0)
				:new BasicStroke(width,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
		}
		public void line(int x1,int y1,int x2,int y2){ g.drawLine(x1,y1,x2,y2); }
		public void rect(int x,int y,int w,int h){ g.drawRect(x,y,w,h); }
		public void fillRect(int x,int y,int w,int h){ g.fillRect(x,y,w,h); }
		public void oval(int x,int y,int w,int h){ g.drawOval(x,y,w,h); }
		public void fillPolygon(int[] xs,int[] ys){ g.fillPolygon(xs,ys,xs.length); }
		public void text(String s,int x,int y,float size){ g.setFont(g.getFont().deriveFont(Font.PLAIN,size)); g.drawString(s,x,y); }
		public int textWidth(String s,float size){ return g.getFontMetrics(g.getFont().deriveFont(Font.PLAIN,size)).stringWidth(s); }
		public int textHeight(float size){ return g.getFontMetrics(g.getFont().deriveFont(Font.PLAIN,size)).getHeight(); }
	}
}
