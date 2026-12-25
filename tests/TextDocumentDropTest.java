import java.io.File;
import java.nio.charset.Charset;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

/**
 * A text document dropped on the launcher (PCARD.openFiles): with no Mac program for text known, a Shift-JIS ReadMe opens
 * in HyperZebra's text viewer (GTextDocumentWindow) read as Shift-JIS - not the "no program" message, nor a resource
 * editor claiming any file; text and picture clippings open there too, an Internet location offers its URL; with a
 * program whose bundle claims 'TEXT', the "Open With" chooser offers the viewer as well.
 * Needs a display.
 */
public class TextDocumentDropTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static List<GTextDocumentWindow> viewers(){
		List<GTextDocumentWindow> r=new ArrayList<GTextDocumentWindow>();
		for(java.awt.Window w:java.awt.Window.getWindows())if(w instanceof GTextDocumentWindow&&w.isShowing())r.add((GTextDocumentWindow)w);
		return r;
	}
	static String shownText(GTextDocumentWindow w) throws Exception {
		javax.swing.JTextPane pane=find(w.getContentPane(),javax.swing.JTextPane.class);
		return pane.getDocument().getText(0,pane.getDocument().getLength());
	}
	static <T> T find(java.awt.Container c,Class<T> type){
		for(java.awt.Component k:c.getComponents()){
			if(type.isInstance(k))return type.cast(k);
			if(k instanceof java.awt.Container){T t=find((java.awt.Container)k,type);if(t!=null)return t;}
		}
		return null;
	}

	static List<javax.swing.JButton> buttons(java.awt.Container c){
		List<javax.swing.JButton> r=new ArrayList<javax.swing.JButton>();
		for(java.awt.Component k:c.getComponents()){
			if(k instanceof javax.swing.JButton)r.add((javax.swing.JButton)k);
			if(k instanceof java.awt.Container)r.addAll(buttons((java.awt.Container)k));
		}
		return r;
	}
	/** A PICT 2 of a 4x4 black square (a PaintRect). */
	static byte[] blackPict(){
		return new byte[]{0,0, 0,0,0,0,0,4,0,4, 0,0x11,2,(byte)0xFF, 0x0C,0, (byte)0xFF,(byte)0xFE,0,0, 0,0x48,0,0, 0,0x48,0,0, 0,0,0,0,0,4,0,4, 0,0,0,0,
			0,0x31, 0,0,0,0,0,4,0,4, 0,(byte)0xFF};
	}

	public static void main(String[] args) throws Exception {
		File state=Files.createTempDirectory("text-drop").toFile().getCanonicalFile();
		System.setProperty("hz.state.dir",state.getPath());
		String japanese="ソフト名：テスト\r遊び方は、ゲームを起動してください。\r";
		File readMe=new File(state,"お読みください");Files.write(readMe.toPath(),japanese.getBytes(Charset.forName("Shift_JIS")));
		File resEdit=DocumentOpenersTest.program(state,"Res Editor","RSED","APPL","****");
		SwingUtilities.invokeAndWait(()->{
			try{PCARD.pc=new PCARD();HZ.setIntl(new International("English"));}catch(Exception e){throw new RuntimeException(e);}
			LauncherStore.enabled=true;
			LauncherStore.get().addToDock(resEdit);
			GLauncher.install();
		});
		try{
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(readMe)));
			List<GTextDocumentWindow> shown=viewers();
			check(shown.size()==1,"a ReadMe no program for text opens is shown in the text viewer, not in a program claiming any file");
			check(shown.size()==1&&shownText(shown.get(0)).equals(japanese.replace('\r','\n')),"read as Shift-JIS with LF line ends");
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(readMe)));
			check(viewers().size()==1,"dropped again: the same window comes to the front");
			SwingUtilities.invokeAndWait(()->{for(GTextDocumentWindow w:viewers())w.dispose();});

			// a text clipping (empty data fork, 'TEXT' 256) and a picture clipping ('PICT' 256) open in the viewer too
			byte[] info=new byte[16];
			File clip=new File(state,"はじめにお読み下さい");Files.write(clip.toPath(),new byte[0]);
			System.arraycopy("clptdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(clip,info);
			ResourceFile68k rf=new ResourceFile68k(clip);
			rf.add(new ResourceFile68k.Resource(TextDocument.TEXT,256,null,0,japanese.getBytes(Charset.forName("Shift_JIS"))));
			rf.write();
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(clip)));
			shown=viewers();
			check(shown.size()==1&&shownText(shown.get(0)).equals(japanese.replace('\r','\n')),"a text clipping is shown in the viewer, read as Shift-JIS");
			SwingUtilities.invokeAndWait(()->{for(GTextDocumentWindow w:viewers())w.dispose();});
			File pclip=new File(state,"picture clipping");Files.write(pclip.toPath(),new byte[0]);
			System.arraycopy("clppdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(pclip,info);
			rf=new ResourceFile68k(pclip);
			rf.add(new ResourceFile68k.Resource(TextDocument.PICT,256,null,0,blackPict()));
			rf.write();
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(pclip)));
			shown=viewers();
			check(shown.size()==1&&shownText(shown.get(0)).equals(" ")&&find(shown.get(0).getContentPane(),javax.swing.JComboBox.class)==null,"a picture clipping is shown in the viewer as its picture alone");
			SwingUtilities.invokeAndWait(()->{for(GTextDocumentWindow w:viewers())w.dispose();});

			// an Internet location: its URL, to open or copy
			File web=new File(state,"My web site");Files.write(web.toPath(),new byte[0]);
			System.arraycopy("ilhtdrag".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(web,info);
			rf=new ResourceFile68k(web);
			rf.add(new ResourceFile68k.Resource(InternetLocation.URL,256,null,0,"http://example.com/old/".getBytes("US-ASCII")));
			rf.write();
			java.awt.datatransfer.Clipboard clipboard=java.awt.Toolkit.getDefaultToolkit().getSystemClipboard();
			java.awt.datatransfer.Transferable before=clipboard.getContents(null); // the user's clipboard, put back after the check
			SwingUtilities.invokeLater(()->PCARD.openFiles(java.util.Collections.singletonList(web)));
			GDialog asked=null;
			for(int i=0;i<100&&asked==null;i++){Thread.sleep(50);for(java.awt.Window w:java.awt.Window.getWindows())if(w instanceof GDialog&&w.isShowing())asked=(GDialog)w;}
			check(asked!=null,"an Internet location asks what to do with its URL");
			if(asked!=null){
				final GDialog d=asked;
				final javax.swing.JButton[] copy={null};
				SwingUtilities.invokeAndWait(()->{for(javax.swing.JButton b:buttons(d.getContentPane()))if(b.getText().equals("Copy URL"))copy[0]=b;});
				check(copy[0]!=null,"it offers to copy the URL");
				if(copy[0]!=null)SwingUtilities.invokeAndWait(copy[0]::doClick);
				else SwingUtilities.invokeAndWait(d::dispose);
				Thread.sleep(200);
				Object copied=java.awt.Toolkit.getDefaultToolkit().getSystemClipboard().getData(java.awt.datatransfer.DataFlavor.stringFlavor);
				check("http://example.com/old/".equals(copied),"the URL is copied: "+copied);
				if(before!=null)try{clipboard.setContents(before,null);}catch(IllegalStateException busy){}
			}
			check(viewers().isEmpty(),"an Internet location is not shown as text");

			File writer=DocumentOpenersTest.program(state,"Writer","WRTR","APPL","TEXT");
			LauncherStore.get().addToDock(writer);
			final List<Object> offered=new ArrayList<Object>();
			GLauncher.openerChoiceForTest=choices->{offered.addAll(choices);return GLauncher.OPEN_TEXT;};
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(readMe)));
			check(offered.size()==2&&writer.equals(offered.get(0))&&GLauncher.OPEN_TEXT.equals(offered.get(1)),"with a program for text known (a ReadMe without Finder info counts as 'TEXT'), the chooser offers it and the viewer: "+offered);
			check(viewers().size()==1,"the viewer chosen there opens");
		}
		finally{
			GLauncher.openerChoiceForTest=null;
			SwingUtilities.invokeAndWait(()->{for(GTextDocumentWindow w:viewers())w.dispose();if(GLauncher.instance!=null)GLauncher.instance.dispose();if(PCARD.pc!=null)PCARD.pc.dispose();});
		}
		if(failures>0)throw new AssertionError(failures+" failure(s)");
		System.out.println("TextDocumentDropTest passed");
		System.exit(0);
	}
}
