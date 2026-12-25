public class MacJapanesePunctuationTest {
	public static void main(String[] args) {
		String vertical = "前\uFE11後\uFE12";
		String expected = "前、後。";
		if(!expected.equals(MacJapaneseDecoder.normalizeHorizontalPunctuation(vertical))) {
			throw new AssertionError("vertical punctuation was not normalized: "
				+ MacJapaneseDecoder.normalizeHorizontalPunctuation(vertical));
		}
		String ordinary = "通常、文章。";
		if(ordinary != MacJapaneseDecoder.normalizeHorizontalPunctuation(ordinary)) {
			throw new AssertionError("ordinary punctuation changed unexpectedly");
		}
		System.out.println("Mac Japanese punctuation test passed.");
	}
}
