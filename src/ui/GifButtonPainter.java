import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.AlphaComposite;
import java.awt.image.BufferedImage;
import java.util.WeakHashMap;

/** The media button's complete drawing is shared with Canvas, including its name and frame. */
final class GifButtonPainter {
    private static final WeakHashMap<MyButton,BufferedImage> buffers=new WeakHashMap<>();
    static boolean paint(MyButton component,Graphics target){
        OButton b=component.btnData;OStack st=HZ.stack();
        if(st==null||st.curCard==null||b.style>=8)return false;
        if(b.width<1||b.height<1||(long)b.width*b.height>FrameAnimation.MAX_PIXELS)return true;
        BufferedImage image=buffers.get(component);
        if(image==null||image.getWidth()!=b.width||image.getHeight()!=b.height){image=new BufferedImage(b.width,b.height,BufferedImage.TYPE_INT_ARGB);buffers.put(component,image);}
        Graphics2D clear=image.createGraphics();
        try{clear.setComposite(AlphaComposite.Clear);clear.fillRect(0,0,b.width,b.height);}finally{clear.dispose();}
        SwingMediaGfx gfx=new SwingMediaGfx(image);
        try{gfx.translate(-b.left,-b.top);CardRenderer.button(gfx,b,st);}finally{gfx.dispose();}
        target.drawImage(image,0,0,component.getWidth(),component.getHeight(),null);return true;
    }
}
