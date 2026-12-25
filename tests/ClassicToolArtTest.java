import java.awt.Point;
import java.awt.image.BufferedImage;

/** Classic tool scaling preserves original cursor hotspots and usable images at every size. */
public class ClassicToolArtTest {
    private static void check(boolean condition,String message) {
        if(!condition)throw new AssertionError(message);
    }
    public static void main(String[] args) {
        // the smudge finger points down-left: its tip (0,15 of the 16x16 sprite) is the hotspot
        check(ClassicToolArt.hotspot("Smudge").equals(new Point(4,19)),"finger hotspot: "+ClassicToolArt.hotspot("Smudge"));
        check(ClassicToolArt.hotspot("Eyedropper").equals(new Point(5,19)),"pipette hotspot: "+ClassicToolArt.hotspot("Eyedropper"));
        String[] tools={"Browse","Button","Field","Shape","Select","Lasso","MagicWand","Pencil",
            "Brush","Eraser","Line","SprayCan","Rect","RoundRect","PaintBucket","Oval","Curve",
            "Type","RegPoly","Poly","Smudge","Stamp","Eyedropper","Arrow","Crosshair","IBeam"};
        for(String tool:tools)for(int scale:new int[]{1,2,3,4}) {
            BufferedImage image=ClassicToolArt.cursorImage(tool,24*scale,24*scale);
            int visible=0;
            for(int yy=0;yy<image.getHeight();yy++)for(int xx=0;xx<image.getWidth();xx++) {
                int alpha=image.getRGB(xx,yy)>>>24;
                if(alpha!=0)visible++;
            }
            check(visible>0,"nonempty tool: "+tool);
            Point hotspot=ClassicToolArt.hotspot(tool);
            check(hotspot.x>=0&&hotspot.y>=0&&hotspot.x<24&&hotspot.y<24,"hotspot in bounds: "+tool);
            if(tool.equals("Pencil")||tool.equals("Smudge")||tool.equals("Eyedropper"))
                check((image.getRGB(hotspot.x*scale,hotspot.y*scale)>>>24)>0,"visible working tip: "+tool);
        }
        System.out.println("Classic tool scaling tests passed.");
    }
}
