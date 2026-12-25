import java.lang.ref.WeakReference;
import java.util.List;
import java.util.Map;

/**
 * What Copy Card and the 3D editor's Copy hold, for all the stacks running at once: each has classes of its own
 * (StackSpaces), so what one copied was not there for another. One of the classes they share: JDK types only, all public.
 */
public final class SharedClipboard {
	private SharedClipboard() {}

	/** The card copied last; null: none */
	public static volatile Card card;
	/** The thing copied last in a 3D space; null: none */
	public static volatile Scene scene;

	/** @param stack the stack copied from (an OStack of its space's classes), held weakly: it may close
	 *  @param key its file, to know it when it was opened again; null: none
	 *  @param sealed the stack's files are sealed with a key of its own
	 *  @param files picture and layer files, @param files3d models and textures, by their names in the stack */
	public record Card(WeakReference<Object> stack, String key, boolean sealed, String xml, String bgXml, String bgName, String bgSignature,
			Map<Integer, String> fonts, List<int[]> styles, Map<String, byte[]> files, Map<String, byte[]> files3d) {}

	public record Scene(WeakReference<Object> stack, String xml, Map<String, byte[]> files) {}
}
