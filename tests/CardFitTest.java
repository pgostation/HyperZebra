import java.nio.charset.StandardCharsets;

/**
 * The web player's card is shown pixel for pixel: the canvas's size on the page is the size the worker draws at that scale.
 * Rounded apart, the page showed 658 rows of pixels in 657 (a 1024 x 680 card in a window of 1024 x 768), the unsmoothed
 * canvas left one out, and the line of a field it went through looked cut at its top or bottom. The page's and the worker's
 * own code in Node: tools/wasm-core/cardfit-check.cjs (in a browser: tools/wasm-core/cardfit-browser.cjs)
 */
public class CardFitTest {
	public static void main(String[] args) throws Exception {
		Process p = new ProcessBuilder("node", "tools/wasm-core/cardfit-check.cjs").redirectErrorStream(true).start();
		p.getOutputStream().close();
		String said = new String(p.getInputStream().readAllBytes(), StandardCharsets.UTF_8);
		System.out.print(said);
		if (p.waitFor() != 0 || !said.contains("checks passed")) throw new AssertionError("cardfit-check.cjs: " + said);
	}
}
