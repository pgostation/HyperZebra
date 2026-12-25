import java.awt.AWTEvent;
import java.awt.Toolkit;
import java.awt.event.AWTEventListener;
import java.awt.event.AWTEventListenerProxy;
import java.awt.event.InputEvent;
import java.awt.event.KeyEvent;
import java.awt.event.WindowEvent;
import javax.swing.JFrame;

/**
 * The key map a HyperCard external reads with GetKeys (K-0Fighters' KStealKeyX) follows the key events of HyperZebra's
 * windows. A key let go while another application had the keyboard sent no release, and the external saw it held for the
 * rest of the battle; now the keys and modifiers go up when HyperZebra's window is deactivated with no window of its own
 * taking over. A deactivation toward another of HyperZebra's windows (the PAUSE answer dialog) keeps them: the release
 * still arrives there. Run with a display.
 */
public class App68kExternalKeyMapTest {
	static VmHostListener listener(){
		return (VmHostListener)java.lang.reflect.Proxy.newProxyInstance(VmHostListener.class.getClassLoader(),
			new Class<?>[]{VmHostListener.class},(proxy,method,args)->method.getReturnType()==boolean.class?Boolean.FALSE:method.getReturnType()==int.class?Integer.valueOf(0):null);
	}

	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

	public static void main(String[] args) throws Exception {
		MacAppHost host=new MacAppHost(listener(),new M68kMemory(),"KStealKeyX",false,true);
		try{
			// the host's own listener, as the toolkit hands it the events of every window (window events included)
			AWTEventListener events=null;
			for(AWTEventListener l:Toolkit.getDefaultToolkit().getAWTEventListeners(AWTEvent.WINDOW_EVENT_MASK)){
				AWTEventListener inner=l instanceof AWTEventListenerProxy?((AWTEventListenerProxy)l).getListener():l;
				if(inner.getClass().getEnclosingClass()==MacAppHost.class)events=inner;
			}
			check(events!=null,"the external's host listens to window events");
			JFrame card=new JFrame("card"),dialog=new JFrame("PAUSE");
			long when=System.currentTimeMillis();
			// D (walk right) and Command (kick) held in the card window
			events.eventDispatched(new KeyEvent(card,KeyEvent.KEY_PRESSED,when,0,KeyEvent.VK_D,'d',KeyEvent.KEY_LOCATION_STANDARD));
			events.eventDispatched(new KeyEvent(card,KeyEvent.KEY_PRESSED,when,InputEvent.META_DOWN_MASK,KeyEvent.VK_META,KeyEvent.CHAR_UNDEFINED,KeyEvent.KEY_LOCATION_LEFT));
			check(host.isKeyDown(2)&&host.isKeyDown(55)&&(host.modifiers()&0x100)!=0,"D and Command down");
			// the PAUSE dialog takes the keyboard: the keys stay down, their releases come to the dialog
			events.eventDispatched(new WindowEvent(card,WindowEvent.WINDOW_DEACTIVATED,dialog,0,0));
			check(host.isKeyDown(2)&&host.isKeyDown(55)&&(host.modifiers()&0x100)!=0,"keys kept while another HyperZebra window has the keyboard");
			// another application takes the keyboard: whatever is let go there never comes back as a release
			events.eventDispatched(new WindowEvent(card,WindowEvent.WINDOW_DEACTIVATED,null,0,0));
			byte[] map=new byte[16];host.keyMap(map);
			for(int i=0;i<16;i++)check(map[i]==0,"no key held after another application took the keyboard (byte "+i+")");
			check((host.modifiers()&0x1b00)==0,"no modifier held after another application took the keyboard: "+Integer.toHexString(host.modifiers()));
			// keys pressed afterwards are seen as before
			events.eventDispatched(new KeyEvent(card,KeyEvent.KEY_PRESSED,when,0,KeyEvent.VK_A,'a',KeyEvent.KEY_LOCATION_STANDARD));
			check(host.isKeyDown(0),"A down after reactivation");
			events.eventDispatched(new KeyEvent(card,KeyEvent.KEY_RELEASED,when,0,KeyEvent.VK_A,'a',KeyEvent.KEY_LOCATION_STANDARD));
			check(!host.isKeyDown(0),"A up");
			card.dispose();dialog.dispose();
		}finally{host.dispose();}
		System.out.println("External key map test passed.");
		System.exit(0);
	}
}
