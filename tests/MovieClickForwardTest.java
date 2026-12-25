import java.awt.*;
import java.awt.event.*;
import java.util.ArrayList;
import java.util.List;
import javax.swing.*;

/**
 * QTMovie OpenMovie,direct: clicks on the movie window belong to the card underneath (Hyper Lemon vol.5 closes its movies in the
 * card's mouseUp). The click must reach whoever a real click there reaches: the card window's own listener (GUI, which sends
 * mouseDown/mouseUp) over the card picture - a label without listeners that used to swallow it - and a button over a button.
 * Run with a display.
 */
public class MovieClickForwardTest {
	public static void main(String[] args) throws Exception {
		final List<String> cardEvents=new ArrayList<String>(),buttonEvents=new ArrayList<String>();
		final JFrame[] card=new JFrame[1];final JWindow[] movie=new JWindow[1];final JLabel[] movieLabel=new JLabel[1];final JButton[] button=new JButton[1];
		SwingUtilities.invokeAndWait(()->{
			card[0]=new JFrame("card");
			JPanel pane=new JPanel(null);pane.setPreferredSize(new Dimension(300,200));
			button[0]=new JButton("btn");button[0].setBounds(200,150,80,30);
			button[0].addMouseListener(new MouseAdapter(){@Override public void mouseReleased(MouseEvent e){buttonEvents.add("released");}});
			pane.add(button[0]);
			JLabel picture=new JLabel();picture.setBounds(0,0,300,200);pane.add(picture); // the card picture: no mouse listeners
			card[0].setContentPane(pane);
			card[0].addMouseListener(new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){cardEvents.add("pressed");}
				@Override public void mouseReleased(MouseEvent e){cardEvents.add("released");}
				@Override public void mouseClicked(MouseEvent e){cardEvents.add("clicked");}
			});
			card[0].pack();card[0].setLocation(200,200);card[0].setVisible(true);
			movie[0]=new JWindow(card[0]);movieLabel[0]=new JLabel();movie[0].getContentPane().add(movieLabel[0]);
			Point origin=pane.getLocationOnScreen();movie[0].setBounds(origin.x,origin.y,300,200);movie[0].setVisible(true);
		});
		Thread.sleep(500);
		// a click in the middle of the movie: over the card picture
		click(movieLabel[0],card[0],100,80);
		if(!cardEvents.equals(List.of("pressed","released","clicked")))throw new AssertionError("the card window did not get the click on the movie: "+cardEvents);
		// a click over the card's button goes to the button, as a real click there would
		cardEvents.clear();
		click(movieLabel[0],card[0],240,165);
		if(!buttonEvents.contains("released"))throw new AssertionError("the button under the movie did not get the click");
		if(!cardEvents.isEmpty())throw new AssertionError("the click over the button also reached the card: "+cardEvents);
		System.out.println("Movie click forward test passed.");
		System.exit(0);
	}

	static void click(JLabel source,Window card,int x,int y) throws Exception {
		SwingUtilities.invokeAndWait(()->{
			Point screen=source.getLocationOnScreen();screen.translate(x,y);
			long when=System.currentTimeMillis();
			for(int id:new int[]{MouseEvent.MOUSE_PRESSED,MouseEvent.MOUSE_RELEASED,MouseEvent.MOUSE_CLICKED})
				TQTMovie.redispatchToWindow(new MouseEvent(source,id,when,InputEvent.BUTTON1_DOWN_MASK,x,y,screen.x,screen.y,1,false,MouseEvent.BUTTON1),card);
		});
	}
}
