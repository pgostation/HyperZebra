import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;

/** The file dialogs open beside a stack even when the stack was opened with a relative path. */
public class StackChooserDirectoryTest {
	private static void check(File actual, File expected, String description) {
		if(expected==null ? actual!=null : !expected.equals(actual)) {
			throw new AssertionError(description+": expected "+expected+", got "+actual);
		}
	}

	public static void main(String[] args) throws Exception {
		Path parent = Files.createTempDirectory("hz-stack-chooser");
		try {
			File location = parent.toFile();
			check(GMenuBrowse.stackChooserDirectory(parent.resolve("Main.hzb/_stack.xml").toFile()),
				location, "bundle stack");
			check(GMenuBrowse.stackChooserDirectory(parent.resolve("Main.hzb").toFile()),
				location, "bundle folder");
			check(GMenuBrowse.stackChooserDirectory(parent.resolve("home/_stack.xml").toFile()),
				location, "Home stack");
			check(GMenuBrowse.stackChooserDirectory(parent.resolve("Original.stack").toFile()),
				location, "single-file stack");
			File cwd = new File(".").getAbsoluteFile().getCanonicalFile();
			check(GMenuBrowse.stackChooserDirectory(new File("home/_stack.xml")).getCanonicalFile(),
				cwd, "relative Home stack path");
			check(GMenuBrowse.stackChooserDirectory(new File("Original.stack")).getCanonicalFile(),
				cwd, "relative single-file stack path");
			check(GMenuBrowse.stackChooserDirectory(null), null, "no current stack");
		} finally {
			Files.delete(parent);
		}
		System.out.println("StackChooserDirectoryTest passed");
	}
}
