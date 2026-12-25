import java.io.File;

/**
 * The command behind the launcher's "Show in Finder" on Windows (OStack.explorerSelect): the command line ProcessBuilder makes
 * of it there is {@code explorer.exe /select, "<path>"} for every path. With "/select," and the path in one argument, a path
 * with a space in it got quotes round the whole argument, and Explorer opened the Documents folder instead.
 * The Windows JDK's way of making the command line is repeated here, so this runs on every platform.
 */
public class ExplorerSelectTest {
	static int failures;
	static void check(boolean ok, String what) { System.out.println((ok ? "ok: " : "FAIL: ") + what); if (!ok) failures++; }

	/** java.lang.ProcessImpl (Windows).createCommandLine as it is by default (VERIFICATION_LEGACY): quotes round an argument with a space of any kind, unless it has them. */
	static String commandLine(String... command) {
		StringBuilder line = new StringBuilder(command[0]);
		for (int i = 1; i < command.length; i++) {
			String s = command[i];
			boolean quoted = s.length() >= 2 && s.startsWith("\"") && s.endsWith("\"");
			boolean space = s.chars().anyMatch(c -> Character.isSpaceChar(c) || Character.isWhitespace(c));
			line.append(' ').append(s.isEmpty() || !quoted && space ? "\"" + s + "\"" : s);
		}
		return line.toString();
	}

	public static void main(String[] args) {
		for (String name : new String[] {"Diary.hzb", "My Stack.hzb", "Untitled folder/My Stack.hzb", "夏休み　日記.hzb", "Wings, the game.hzb", "a,b.hzb"}) {
			File stack = new File(name);
			String line = commandLine(OStack.explorerSelect(stack));
			check(line.equals("explorer.exe /select, \"" + stack.getAbsolutePath() + "\""), "only the path is in quotes: " + line);
		}
		check(commandLine("explorer.exe", "/select,C:\\My Stack.hzb").equals("explorer.exe \"/select,C:\\My Stack.hzb\""), "one argument put /select itself in the quotes");
		if (failures > 0) throw new AssertionError(failures + " failures");
		System.out.println("ExplorerSelectTest passed");
	}
}
