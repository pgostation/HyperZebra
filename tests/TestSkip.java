/**
 * A test that cannot run on this machine, or a part of one that cannot (no audio output, no FFmpeg or Node, not macOS…),
 * says so with one of these lines. test.sh and test.ps1 read them from the test's log: a test that printed {@link #whole}
 * counts as skipped, not as passed, and the parts printed with {@link #part} are listed with the passed tests, so a run on a
 * machine without some tool does not look as if everything had been checked.
 */
public final class TestSkip {
	/** The start of the lines the test scripts look for (at the start of a log line). */
	public static final String WHOLE = "TEST SKIPPED: ", PART = "TEST PART SKIPPED: ";

	private TestSkip() {}

	/** Nothing of the test runs here: the caller ends main (return or exit code 0) after this. */
	public static void whole(String reason) {
		System.out.println(WHOLE + reason);
		System.out.flush();
	}

	/** A part of the test does not run here; the rest does, and the test still fails on what it checks. */
	public static void part(String reason) {
		System.out.println(PART + reason);
		System.out.flush();
	}
}
