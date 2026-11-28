import java.awt.*;
import java.awt.geom.AffineTransform;
import java.awt.geom.Path2D;
import java.awt.image.BufferedImage;
import java.lang.reflect.Method;
import java.util.HashMap;
import java.util.Map;
import java.util.WeakHashMap;

/** The pointer is a system overlay, so Swing's card painter needs its artwork and hotspot separately. */
final class RecordedCursor {
    record Artwork(Image image, double width, double height, double hotX, double hotY) {
        Artwork(Image image, Point hotspot) {
            this(image,image.getWidth(null),image.getHeight(null),hotspot.x,hotspot.y);
        }
        void paint(Graphics2D graphics, Point point) {
            AffineTransform placement=AffineTransform.getTranslateInstance(point.x-hotX,point.y-hotY);
            placement.scale(width/image.getWidth(null),height/image.getHeight(null));
            graphics.drawImage(image,placement,null);
        }
    }

    private static final Map<Cursor,Artwork> custom=new WeakHashMap<>();
    private static final Map<Integer,Artwork> standard=new HashMap<>(); // used on the EDT

    private RecordedCursor() {}

    static Cursor create(Toolkit toolkit, Image image, Point hotspot, String name) {
        Cursor cursor=toolkit.createCustomCursor(image,hotspot,name);
        if (cursor.getType()==Cursor.CUSTOM_CURSOR) {
            synchronized (custom) { custom.put(cursor,new Artwork(image,hotspot)); }
        }
        return cursor;
    }

    /**
     * Tests: where the pointer is on the card window (its coordinates), in place of the real pointer, which the person at the
     * machine or another test's window may take away; null = the real pointer.
     */
    static volatile Point pointerOnCardForTests;

    static boolean paint(Graphics2D graphics, Container canvas) {
        Point fixed=pointerOnCardForTests;
        Point point=fixed==null ? canvas.getMousePosition(true) : canvas==PCARD.pc.mainPane ? new Point(fixed) : null;
        if (point==null) return false;
        Component under=canvas.findComponentAt(point);
        while (under!=null && !under.isEnabled()) under=under.getParent();
        if (under==null) return false;
        Cursor cursor=under.getCursor();
        Artwork art;
        if (cursor.getType()==Cursor.CUSTOM_CURSOR) {
            synchronized (custom) { art=custom.get(cursor); }
        } else art=systemArtwork(cursor.getType());
        if (art!=null) art.paint(graphics,point);
        return true;
    }

    static void prepare() {
        for (int type : new int[]{Cursor.DEFAULT_CURSOR,Cursor.TEXT_CURSOR,Cursor.HAND_CURSOR,
                Cursor.CROSSHAIR_CURSOR,Cursor.WAIT_CURSOR}) systemArtwork(type);
    }

    private static Artwork systemArtwork(int type) {
        return standard.computeIfAbsent(type,key->{
            NativeMac.request(key);
            return fallback(key);
        });
    }

    /** Called on the EDT after AppKit has provided the corresponding system image. */
    static void useSystemArtwork(int type, Artwork art) {
        standard.put(type,art);
    }

    private static final class NativeMac {
        private static final Method REQUEST=load();
        private static Method load() {
            if (!System.getProperty("os.name","").startsWith("Mac")) return null;
            try { return Class.forName("NativeCursorMac").getMethod("request",int.class); }
            catch (ReflectiveOperationException | LinkageError | SecurityException ex) { return null; }
        }
        static void request(int type) {
            if (REQUEST!=null) {
                try { REQUEST.invoke(null,type); }
                catch (ReflectiveOperationException | LinkageError | SecurityException ignored) {}
            }
        }
    }

    /** A type-specific shape for runtimes where the system cursor's image is unavailable. */
    private static Artwork fallback(int type) {
        BufferedImage image=new BufferedImage(24,24,BufferedImage.TYPE_INT_ARGB);
        Point hotspot=new Point(12,12);
        Graphics2D g=image.createGraphics();
        try {
            g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
            Path2D shape=new Path2D.Double();
            boolean filled=false;
            switch (type) {
                case Cursor.HAND_CURSOR -> {
                    hotspot.setLocation(8,3);
                    polygon(shape,6,12, 6,5, 7,3, 9,3, 10,5, 10,9, 12,8, 14,10, 16,10,
                        18,12, 18,16, 15,21, 9,21, 7,17, 3,14, 4,12);
                    filled=true;
                }
                case Cursor.TEXT_CURSOR -> {
                    line(shape,12,4,12,20);
                    line(shape,8,4,16,4);
                    line(shape,8,20,16,20);
                }
                case Cursor.CROSSHAIR_CURSOR -> {
                    line(shape,3,12,21,12);
                    line(shape,12,3,12,21);
                }
                case Cursor.WAIT_CURSOR -> {
                    shape.append(new java.awt.geom.Ellipse2D.Double(5,5,14,14),false);
                    shape.moveTo(12,7); shape.lineTo(12,12); shape.lineTo(16,15);
                }
                case Cursor.MOVE_CURSOR -> {
                    doubleArrow(shape);
                    Path2D across=new Path2D.Double();
                    doubleArrow(across);
                    shape.append(AffineTransform.getRotateInstance(Math.PI/2,12,12).createTransformedShape(across),false);
                }
                case Cursor.N_RESIZE_CURSOR, Cursor.S_RESIZE_CURSOR, Cursor.E_RESIZE_CURSOR, Cursor.W_RESIZE_CURSOR,
                     Cursor.NE_RESIZE_CURSOR, Cursor.SW_RESIZE_CURSOR, Cursor.NW_RESIZE_CURSOR, Cursor.SE_RESIZE_CURSOR -> {
                    double angle=switch (type) {
                        case Cursor.E_RESIZE_CURSOR, Cursor.W_RESIZE_CURSOR -> Math.PI/2;
                        case Cursor.NE_RESIZE_CURSOR, Cursor.SW_RESIZE_CURSOR -> Math.PI/4;
                        case Cursor.NW_RESIZE_CURSOR, Cursor.SE_RESIZE_CURSOR -> -Math.PI/4;
                        default -> 0;
                    };
                    g.rotate(angle,12,12);
                    doubleArrow(shape);
                }
                default -> {
                    hotspot.setLocation(2,2);
                    polygon(shape,2,2, 2,17, 6,13, 10,20, 13,18, 9,12, 15,12);
                    filled=true;
                }
            }
            g.setColor(Color.WHITE);
            g.setStroke(new BasicStroke(3,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
            g.draw(shape);
            g.setColor(Color.BLACK);
            if (filled) g.fill(shape);
            else {
                g.setStroke(new BasicStroke(1.3f,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));
                g.draw(shape);
            }
        } finally { g.dispose(); }
        return new Artwork(image,hotspot);
    }

    private static void line(Path2D path,int x1,int y1,int x2,int y2) {
        path.moveTo(x1,y1);
        path.lineTo(x2,y2);
    }
    private static void polygon(Path2D path,int... xy) {
        path.moveTo(xy[0],xy[1]);
        for (int i=2;i<xy.length;i+=2) path.lineTo(xy[i],xy[i+1]);
        path.closePath();
    }
    private static void doubleArrow(Path2D path) {
        line(path,12,4,12,20);
        path.moveTo(8,8); path.lineTo(12,4); path.lineTo(16,8);
        path.moveTo(8,16); path.lineTo(12,20); path.lineTo(16,16);
    }
}
