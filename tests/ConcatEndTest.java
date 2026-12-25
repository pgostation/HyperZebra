import java.nio.file.Files;
import java.nio.file.Path;

/**
 * An expression that ends in & or && (put a && -- the rest a comment): a script error about the operator, the same every
 * time - && looked two words on, past the end, and the error carried the Java exception's text, which the JVM leaves out
 * once that code is hot (TalkJitTest's interpreter and compiled runs then differed).
 */
public class ConcatEndTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("scripterror: ")) return sim.posts.get(i).substring(13);
		return null;
	}

	public static void main(String[] args) throws Exception {
		Path root = Files.createTempDirectory("hz-concat"), folder = root.resolve("C.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "put \"x\" into t");
		String[][] cases = {{"put t && -- one", "&&"}, {"put t & t && -- two", "&&"}, {"put t &", "&"}, {"put t & t &", "&"}};
		for (String[] c : cases) {
			String first = error(sim, c[0]);
			check(first != null, c[0] + ": a script error");
			check(first.contains(c[1]) && !first.contains("Exception") && !first.contains("java."), c[0] + ": the operator's error, no Java text: " + first);
			for (int k = 0; k < 300; k++) {
				String again = error(sim, c[0]);
				check(first.equals(again), c[0] + ": the same error every time (run " + k + "): " + again + " / " + first);
			}
		}
		CorePlayerTest.msg(sim, "put t && t & t into u");
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put u");
		check(sim.posts.subList(before, sim.posts.size()).contains("msg: x xx"), "&& and & still join: " + sim.posts.subList(before, sim.posts.size()));
		System.out.println("ConcatEndTest ok");
		System.exit(0);
	}
}
