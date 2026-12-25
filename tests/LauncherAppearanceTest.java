import java.io.File;
import java.nio.file.Files;

/** Appearance preferences survive restart and malformed values fall back to usable defaults. */
public class LauncherAppearanceTest {
    public static void main(String[] args) throws Exception {
        File file = Files.createTempDirectory("launcher-appearance-test").resolve("appearance.properties").toFile();
        try {
            LauncherAppearance a = new LauncherAppearance(file);
            assert !a.dark() && a.dockSize == 48 && !a.compact && a.accentIndex == 0;
            a.theme = "dark"; a.dockSize = 64; a.compact = true; a.accentIndex = 3;
            a.save();
            LauncherAppearance loaded = new LauncherAppearance(file);
            assert loaded.dark() && loaded.dockSize == 64 && loaded.compact && loaded.accentIndex == 3;
            loaded.theme = "light"; loaded.dockSize = 32; loaded.save();
            loaded = new LauncherAppearance(file);
            assert !loaded.dark() && loaded.dockSize == 32 && loaded.compact && loaded.accentIndex == 3;
            Files.writeString(file.toPath(), "theme=unknown\ndockSize=-99\naccent=1234\ncompact=garbage\n");
            loaded = new LauncherAppearance(file);
            assert !loaded.dark() && loaded.dockSize == 48 && !loaded.compact && loaded.accentIndex == 0;
            Files.writeString(file.toPath(), "dockSize=oops\naccent=oops\n");
            loaded = new LauncherAppearance(file);
            assert loaded.dockSize == 48 && loaded.accentIndex == 0;
            // the earlier sizes map onto the pixel-exact ones; the dock filling the window is a passing view, never saved
            Files.writeString(file.toPath(), "dockSize=60\ndockSide=grid\n");
            loaded = new LauncherAppearance(file);
            assert loaded.dockSize == 64 && !loaded.dockGrid && !loaded.dockLeft;
            loaded.dockGrid = true; loaded.save();
            loaded = new LauncherAppearance(file);
            assert !loaded.dockGrid && !loaded.dockLeft;
            Files.writeString(file.toPath(), "dockSize=40\ndockSide=left\n");
            loaded = new LauncherAppearance(file);
            assert loaded.dockSize == 32 && loaded.dockLeft && !loaded.dockGrid;
            System.out.println("LauncherAppearanceTest passed");
        } finally { Files.deleteIfExists(file.toPath()); Files.deleteIfExists(file.toPath().getParent()); }
    }
}
