import java.awt.image.BufferedImage;
import java.io.File;

/**
 * The QuickTime service: HyperZebra's QTMovie/Movie XCMDs playing through the QuickTime extension installed in the
 * virtual System Folder (a display-less 68K VM), with a test movie (tests/data/quicktime/container/source.mov: 1-bit
 * Animation video and 11127 Hz sound, 1.35 s). Opt-in, since it needs Apple's QuickTime, which the tests do not carry:
 * -Dhz.test.qtservice=HOME names a home folder whose Library/Application Support/HyperZebra/System Folder has QuickTime
 * installed (the user's own: -Dhz.test.qtservice=$HOME); without it the test is skipped.
 */
public class QuickTimeServiceTest {
	public static void main(String[] args) throws Exception {
		String home=System.getProperty("hz.test.qtservice");
		if(home==null||home.isBlank()){TestSkip.whole("opt-in: -Dhz.test.qtservice=<home folder with QuickTime in its virtual System Folder>");System.exit(0);}
		System.setProperty("user.home",new File(home).getAbsolutePath());
		if(!QuickTimeService.wanted())throw new AssertionError("no QuickTime extension in "+QuickTimeService.systemFolder());
		File movie=TestData.file("quicktime/container/source.mov").getAbsoluteFile();
		long t=System.currentTimeMillis();
		QuickTimeService service=QuickTimeService.get();
		if(service==null)throw new AssertionError("the QuickTime service did not start");
		System.out.println("service ready in "+(System.currentTimeMillis()-t)+" ms");
		QuickTimeService.GuestMovie gm=service.open(movie,false,true);
		if(gm==null)throw new AssertionError("the service could not open "+movie);
		if(gm.width!=160||gm.height!=120)throw new AssertionError("movie box "+gm.width+"x"+gm.height);
		if(gm.durationMillis()!=1350)throw new AssertionError("duration "+gm.durationMillis());
		BufferedImage first=gm.frame();if(first==null)throw new AssertionError("no first frame");
		int changes=0;BufferedImage last=first;long deadline=System.currentTimeMillis()+1000;
		while(System.currentTimeMillis()<deadline){BufferedImage f=gm.frame();if(f!=last){changes++;last=f;}Thread.sleep(10);}
		long time=gm.timeMillis();
		System.out.println("frames changed="+changes+" movie time="+time+" ms after 1 s");
		if(changes<2)throw new AssertionError("the frames did not advance");
		if(time<600||time>1350)throw new AssertionError("movie time "+time+" ms after 1 s of playback");
		gm.setTimeUnits(0);if(gm.playing)throw new AssertionError("still playing after repositioning");
		gm.setVolume(128);gm.play();Thread.sleep(300);if(!gm.playing)throw new AssertionError("not playing after Play");
		gm.dispose();
		System.out.println("QuickTime service test passed.");
		System.exit(0);
	}
}
