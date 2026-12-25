import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;

/** The shipped Home stays clean; only the user's copy receives Player resources. */
public class BundledHomeTest {
    public static void main(String[] args) throws Exception {
        Path dir = Files.createTempDirectory("hz-bundled-home");
        try {
            File source = new File("home.hzb");
            byte[] before = Files.readAllBytes(source.toPath());
            try (ZipFile zip = new ZipFile(source)) {
                String xml = new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(), java.nio.charset.StandardCharsets.UTF_8);
                // a saved stack lists its 40 pattern slots; the template's must be empty (no PAT_ file named)
                check(!xml.contains("<media>") && !xml.matches("(?s).*<pattern>[^<]+</pattern>.*"), "template has no inherited resources");
                check(zip.stream().noneMatch(e -> e.getName().matches("(ICON|SND|PAT|PICT)_.*")), "no inherited resource files");
            }
            File app = dir.resolve("sampleHomeApp").toFile();
            HomeStackTest.makePlayer(app);
            File target = dir.resolve("home").toFile();
            check(HomeStack.install(source, app, target), "install Home template");
            OStack home = StackTranslation.read(target);
            check(home != null && home.cdCacheList.size() == 16, "all original Home cards retained");
            check(home.GetCard("User Preferences").GetFld("User Name").getText().isEmpty(), "distributed user name is empty");
            check(home.rsrc.rsrcIdMap.containsKey("ICON1000"), "standard icons extracted from sample application");
            check(Arrays.equals(before, Files.readAllBytes(source.toPath())), "distributed Home unchanged");
            Path marker = target.toPath().resolve("user-edit.txt");
            Files.writeString(marker, "keep");
            check(HomeStack.install(source, app, target) && Files.readString(marker).equals("keep"), "existing user Home preserved");
            File withoutResources = dir.resolve("without-resources").toFile();
            check(HomeStack.install(source, dir.resolve("missing-app").toFile(), withoutResources), "Home works without optional resource source");
            check(StackTranslation.read(withoutResources).cdCacheList.size() == 16, "Home cards do not come from sampleHomeApp");
            System.out.println("BundledHomeTest passed");
        } finally {
            HomeStackTest.deleteTree(dir.toFile());
        }
    }
    static void check(boolean value, String message) { if (!value) throw new AssertionError(message); }
}
