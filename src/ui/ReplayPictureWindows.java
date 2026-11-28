import java.awt.*;
import java.awt.geom.Area;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.List;
import javax.swing.*;

/** Composites the stack's Picture windows at their current screen positions relative to the card. */
final class ReplayPictureWindows {
    private record Picture(GPictWindow window,Rectangle bounds,Area visible) {}
    private final List<Picture> pictures;
    private final Point origin;
    private final double scaleX,scaleY;
    final CardRecording.Viewport view;

    ReplayPictureWindows(OStack stack,Container canvas,int width,int height) {
        Rectangle scene=new Rectangle(width,height);
        scaleX=width/(double)canvas.getWidth();
        scaleY=height/(double)canvas.getHeight();
        pictures=new ArrayList<>();
        if (canvas.isShowing()) {
            origin=canvas.getLocationOnScreen();
            Area screens=null;
            for (Window window:Window.getWindows()) {
                if (!(window instanceof GPictWindow picture) || !picture.recordingPictureOf(stack)) continue;
                if (screens==null) {
                    screens=new Area();
                    for (GraphicsDevice device:GraphicsEnvironment.getLocalGraphicsEnvironment().getScreenDevices()) {
                        screens.add(new Area(device.getDefaultConfiguration().getBounds()));
                    }
                }
                Rectangle bounds=picture.getBounds();
                try { bounds.setLocation(picture.getLocationOnScreen()); }
                catch (IllegalComponentStateException closed) { continue; }
                Area visible=new Area(bounds);
                visible.intersect(screens);
                if (visible.isEmpty()) continue;
                Rectangle area=visible.getBounds();
                int left=(int)Math.floor((area.x-origin.x)*scaleX);
                int top=(int)Math.floor((area.y-origin.y)*scaleY);
                int right=(int)Math.ceil((area.x+area.width-origin.x)*scaleX);
                int bottom=(int)Math.ceil((area.y+area.height-origin.y)*scaleY);
                scene.add(new Rectangle(left,top,right-left,bottom-top));
                pictures.add(new Picture(picture,bounds,visible));
            }
            pictures.sort(Comparator.comparingLong(p->p.window.pictureLayer()));
        } else {
            origin=new Point();
        }
        view=CardRecording.Viewport.fit(scene);
    }

    private Graphics2D graphicsFor(Graphics2D graphics,Picture picture) {
        var g=(Graphics2D)graphics.create();
        g.scale(scaleX,scaleY);
        g.translate(-origin.x,-origin.y);
        g.clip(picture.visible);
        g.translate(picture.bounds.x,picture.bounds.y);
        return g;
    }

    void paint(Graphics2D graphics) {
        for (Picture picture:pictures) {
            var g=graphicsFor(graphics,picture);
            try { paintWindow(g,picture.window,picture.bounds.width,picture.bounds.height); }
            finally { g.dispose(); }
        }
    }

    boolean paintCursor(Graphics2D graphics) {
        for (int i=pictures.size()-1;i>=0;i--) {
            Picture picture=pictures.get(i);
            var g=graphicsFor(graphics,picture);
            try { if (RecordedCursor.paint(g,picture.window)) return true; }
            finally { g.dispose(); }
        }
        return false;
    }

    private static void paintWindow(Graphics2D g,GPictWindow window,int width,int height) {
        var root=window.getRootPane();
        g.setColor(window.getContentPane().getBackground());
        g.fillRect(0,0,width,height);
        if (!window.isUndecorated()) paintTitle(g,window,width,height);
        g.translate(root.getX(),root.getY());
        root.printAll(g);
    }

    /** Native window chrome is outside Swing's paint tree. Draw its title in the space reserved by the real window. */
    private static void paintTitle(Graphics2D graphics,GPictWindow window,int width,int height) {
        int top=window.getInsets().top;
        graphics.setColor(new Color(0xb5b5b5));
        graphics.drawRect(0,0,width-1,height-1);
        if (top<=1) return;
        var g=(Graphics2D)graphics.create();
        try {
            g.clipRect(1,1,width-2,top-1);
            g.setColor(new Color(0xe7e7e7));
            g.fillRect(0,0,width,top);
            g.setColor(new Color(0xb5b5b5));
            g.drawLine(0,top-1,width,top-1);
            g.setColor(new Color(0x303030));
            g.setFont(UIManager.getFont("Label.font"));
            var metrics=g.getFontMetrics();
            String title=window.getTitle();
            if (title!=null) {
                int y=(top-metrics.getHeight())/2+metrics.getAscent();
                g.drawString(title,Math.max(6,(width-metrics.stringWidth(title))/2),y);
            }
        } finally { g.dispose(); }
    }
}
