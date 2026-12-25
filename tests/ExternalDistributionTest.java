import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** Packaged launchers find optional data beside the bundle, regardless of the working directory. */
public class ExternalDistributionTest {
	public static void main(String[] args) throws Exception {
		Path root=Files.createTempDirectory("hz external distribution ");
		String previous=System.getProperty("jpackage.app-path");
		try {
			Path launcher=root.resolve("Renamed HyperZebra.app/Contents/MacOS/HyperZebra");
			Files.createDirectories(launcher.getParent());
			System.setProperty("jpackage.app-path",launcher.toString());
			check(AppPaths.distributionDirectory().equals(root.toFile()),"bundle parent");
			Path sample=root.resolve("Support Files/sampleHomeApp");
			Files.createDirectories(sample.getParent());
			Files.write(sample,new byte[]{0,0,0,8,'S','T','A','K'});
			check(HomeStack.sampleApplication().equals(sample.toFile()),"external resource extraction source");
			check(HomeStack.playerHome(root.toFile())==null,"sampleHomeApp must never supply the Home stack");
			check(HomeStack.bundledHome().equals(root.resolve("Support Files/home.hzb").toFile()),"Home template in Support Files");
			Path expanders=root.resolve("Expanders");
			Files.createDirectories(expanders);
			Files.write(expanders.resolve("Peeler.jar"),new byte[]{1});
			check(MacArchives.folder().equals(expanders.toFile()),"external Expanders");
			System.setProperty("jpackage.app-path",root.resolve("HyperZebra.exe").toString());
			check(AppPaths.distributionDirectory().equals(root.toFile()),"Windows launcher parent");
			System.out.println("PASS: external distribution lookup (renamed bundle, spaces, Windows)");
		} finally {
			if(previous==null) System.clearProperty("jpackage.app-path");
			else System.setProperty("jpackage.app-path",previous);
			try(java.util.stream.Stream<Path> paths=Files.walk(root)){
				for(Path path:paths.sorted(java.util.Comparator.reverseOrder()).toArray(Path[]::new)) Files.delete(path);
			}
		}
	}
	private static void check(boolean ok,String message){if(!ok)throw new AssertionError(message);}
}
