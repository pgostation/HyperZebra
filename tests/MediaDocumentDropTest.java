import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import javax.swing.SwingUtilities;

/**
 * A sound or movie file dropped on the launcher (PCARD.openFiles): with no Mac program for it known, a System 7 sound
 * file plays in HyperZebra's media player (GMediaPlayerWindow) - not in a resource editor claiming any file, nor the
 * "no program" message - and a QuickTime movie shows its frames there; dropped again, the same window comes forward;
 * closing it stops it. With a program whose bundle claims 'MooV', the "Open With" chooser offers the player as well.
 * The sounds are silent. Needs a display.
 */
public class MediaDocumentDropTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static List<GMediaPlayerWindow> players(){
		List<GMediaPlayerWindow> r=new ArrayList<GMediaPlayerWindow>();
		for(java.awt.Window w:java.awt.Window.getWindows())if(w instanceof GMediaPlayerWindow&&w.isShowing())r.add((GMediaPlayerWindow)w);
		return r;
	}
	/** Waits until the player has decoded its file (it loads away from the event thread). */
	static boolean loaded(GMediaPlayerWindow w) throws Exception {
		for(int i=0;i<200;i++){final boolean[] done={false};SwingUtilities.invokeAndWait(()->done[0]=w.asset!=null);if(done[0])return true;Thread.sleep(25);}
		return false;
	}
	static void closeAll() throws Exception {SwingUtilities.invokeAndWait(()->{for(GMediaPlayerWindow w:players())w.dispose();});}

	public static void main(String[] args) throws Exception {
		File state=Files.createTempDirectory("media-drop").toFile().getCanonicalFile();
		System.setProperty("hz.state.dir",state.getPath());
		File resEdit=DocumentOpenersTest.program(state,"Res Editor","RSED","APPL","****");
		SwingUtilities.invokeAndWait(()->{
			try{PCARD.pc=new PCARD();HZ.setIntl(new International("English"));}catch(Exception e){throw new RuntimeException(e);}
			LauncherStore.enabled=true;
			LauncherStore.get().addToDock(resEdit);
			GLauncher.install();
		});
		try{
			// a sound file of two silent sounds
			File bells=new File(state,"Bells");Files.write(bells.toPath(),new byte[0]);
			byte[] info=new byte[16];System.arraycopy("sfilmovr".getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(bells,info);
			byte[] silence=new byte[2205];java.util.Arrays.fill(silence,(byte)0x80);
			ResourceFile68k rf=new ResourceFile68k(bells);
			rf.add(new ResourceFile68k.Resource(MediaDocument.SND,8192,"Ding",0,MediaDocumentTest.standardSnd(silence,22050)));
			rf.add(new ResourceFile68k.Resource(MediaDocument.SND,8193,"Dong",0,MediaDocumentTest.standardSnd(silence,11025)));
			rf.write();
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(bells)));
			List<GMediaPlayerWindow> shown=players();
			check(shown.size()==1,"a sound file no program opens plays in the media player, not in a program claiming any file");
			if(shown.size()==1){
				GMediaPlayerWindow w=shown.get(0);
				check(loaded(w)&&w.asset.sound!=null&&w.asset.sound.rate==22050,"its first sound is decoded");
				final boolean[] playing={false};SwingUtilities.invokeAndWait(()->playing[0]=w.isPlaying());
				check(playing[0],"and plays");
				check(TextDocumentDropTest.find(w.getContentPane(),javax.swing.JComboBox.class)!=null,"a menu chooses among its sounds");
			}
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(bells)));
			check(players().size()==1,"dropped again: the same window comes to the front");
			final GMediaPlayerWindow first=players().isEmpty()?null:players().get(0);
			closeAll();
			if(first!=null){final boolean[] playing={true};SwingUtilities.invokeAndWait(()->playing[0]=first.isPlaying());check(!playing[0],"closing the window stops the sound");}

			// a QuickTime movie: its frames
			// (its 'moov' resource is in the AppleDouble sidecar, which goes along)
			File movie=new File(state,"Intro.mov");Files.copy(new File("tests/data/quicktime/video/video-smc-8.mov").toPath(),movie.toPath());
			Files.copy(new File("tests/data/quicktime/video/._video-smc-8.mov").toPath(),new File(state,"._Intro.mov").toPath());
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(movie)));
			shown=players();
			check(shown.size()==1&&loaded(shown.get(0))&&shown.get(0).asset.hasVideo(),"a movie plays in the media player with its video ("+shown.size()+" players"+(shown.size()==1?", video "+(shown.get(0).asset!=null&&shown.get(0).asset.hasVideo()):"")+")");
			closeAll();

			// a program made for movies: the chooser offers it and the player
			File moviePlayer=DocumentOpenersTest.program(state,"Movie Player","TVOD","APPL","MooV");
			LauncherStore.get().addToDock(moviePlayer);
			final List<Object> offered=new ArrayList<Object>();
			GLauncher.openerChoiceForTest=choices->{offered.addAll(choices);return null;};
			SwingUtilities.invokeAndWait(()->PCARD.openFiles(java.util.Collections.singletonList(movie)));
			GLauncher.openerChoiceForTest=null;
			check(offered.contains(moviePlayer.getCanonicalFile())||offered.contains(moviePlayer),"with a program for movies, the chooser offers it");
			check(offered.contains(GLauncher.OPEN_MEDIA),"and the media player");
			check(!offered.contains(resEdit),"not the program claiming any file");
			check(players().isEmpty(),"the movie waits for the choice (cancelled here)");
		}finally{
			closeAll();
		}
		if(failures>0)throw new AssertionError(failures+" failure(s)");
		System.out.println("MediaDocumentDropTest: all passed");
		System.exit(0);
	}
}
