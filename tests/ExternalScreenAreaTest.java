import java.awt.Point;
import java.awt.Rectangle;

/** Which classic screen externals see for a card window (ExternalScreenArea.sizeFor: one size up), and where the 640x480 one
 *  round a small card window goes (ExternalScreenArea.keepOn): it holds the card window
 *  below its menu-bar band, keeps its frame (Platinum: 22 top, 6 at the sides) on the display as far as that allows, and the
 *  card window wins when both cannot be had. */
public class ExternalScreenAreaTest {
	static int failures;
	static void check(String what,Object expected,Object got){if(!expected.equals(got)){failures++;System.out.println("FAIL: "+what+": expected "+expected+" got "+got);}}
	static String size(int w,int h){int[] s=ExternalScreenArea.sizeFor(w,h);return s==null?"display":s[0]+"x"+s[1];}
	public static void main(String[] args){
		Rectangle display=new Rectangle(0,25,1920,1055);
		Rectangle card=new Rectangle(700,400,512,370); // 512x342 card + title bar
		// already holding it: stays
		check("a screen holding the card window stays",new Point(600,300),ExternalScreenArea.keepOn(new Point(600,300),card,display,100,640,480));
		// the card window dragged past the right edge: the screen follows just enough
		check("follows the card window to the right",new Point(1212-640,300),ExternalScreenArea.keepOn(new Point(400,300),card,display,100,640,480));
		// the card window under the menu-bar band: the screen goes up so the band is above it
		check("the card window stays below the band",new Point(600,380),ExternalScreenArea.keepOn(new Point(600,500),card,display,100,640,480));
		// the frame kept on the display: the title bar may not go above the usable area
		Rectangle high=new Rectangle(700,60,512,370);
		check("the frame's title bar stays on the display",new Point(600,47),ExternalScreenArea.keepOn(new Point(600,-100),high,display,100,640,480));
		// card window at the display's top: the frame stays on the display (macOS would push it down over the card window)
		Rectangle top=new Rectangle(700,25,512,370);
		check("the frame wins over the card window at the display's edge",new Point(600,47),ExternalScreenArea.keepOn(new Point(600,-100),top,display,100,640,480));
		// 2x: lengths magnified
		Rectangle card2=new Rectangle(100,100,1024,740);
		check("2x screen holds a 2x card window",new Point(100-256+256,60),ExternalScreenArea.keepOn(new Point(100,60),card2,new Rectangle(0,0,3000,2000),200,640,480));
		// from far away: the screen comes as near the card window as the display allows
		check("from far away to the display's edge",new Point(600,47),ExternalScreenArea.keepOn(new Point(600,600),top,display,100,640,480));
		// sizes: one classic screen up from the card window
		check("512x342 card: 640x480","640x480",size(512,342));
		check("512x384 card: 640x480","640x480",size(512,384));
		check("640x400 card: 800x600","800x600",size(640,400));
		check("640x480 card: 800x600","800x600",size(640,480));
		check("800x600 card: 1024x768","1024x768",size(800,600));
		check("1024x768 card: 1152x870","1152x870",size(1024,768));
		check("1600x1200 card: the display","display",size(1600,1200));
		// an 800x600 screen round a 640x400 card window (+ title bar 28)
		Rectangle big=new Rectangle(640,340,640,428);
		check("800x600 holds a 640x400 card window",new Point(560,272),ExternalScreenArea.keepOn(new Point(560,272),big,display,100,800,600));
		check("800x600 follows the card window",new Point(1280-800,272),ExternalScreenArea.keepOn(new Point(300,272),big,display,100,800,600));
		if(failures>0){System.out.println("ExternalScreenAreaTest: "+failures+" failure(s)");System.exit(1);}
		System.out.println("External screen area test passed.");
	}
}
