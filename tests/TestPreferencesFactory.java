import java.util.HashMap;
import java.util.Map;
import java.util.prefs.AbstractPreferences;
import java.util.prefs.BackingStoreException;
import java.util.prefs.Preferences;
import java.util.prefs.PreferencesFactory;

/**
 * java.util.prefs for a test JVM, kept in memory (RunTest selects it). The JDK's stores are outside the scratch home - macOS
 * Preferences ignore user.home, Windows uses the registry - so a test would read the developer's own settings, write into them,
 * and race the other test JVMs running beside it. Here every JVM starts from the same settings and leaves nothing: the defaults
 * of a fresh install, except that 68K programs are not paced to a real Mac's speed (tests time the VM against the host's clock:
 * App68kTimeManagerDriftTest) and the language is Japanese whatever the system's (the Mac fonts map to host fonts by language:
 * PpcSampleApp6Test).
 */
public class TestPreferencesFactory implements PreferencesFactory {
	private static final Preferences user = new Node(null, "");
	private static final Preferences system = new Node(null, "");
	static {
		Preferences app = user.node("<unnamed>"); // PCARD's: userNodeForPackage of the default package
		app.putBoolean("realSpeed68k", false);
		app.put("language", "ja");
	}

	@Override public Preferences userRoot() { return user; }
	@Override public Preferences systemRoot() { return system; }

	/** AbstractPreferences holds the node's lock around each of these calls. */
	private static final class Node extends AbstractPreferences {
		private final Map<String, String> values = new HashMap<>();
		private final Map<String, Node> children = new HashMap<>();

		Node(Node parent, String name) { super(parent, name); }

		@Override protected void putSpi(String key, String value) { values.put(key, value); }
		@Override protected String getSpi(String key) { return values.get(key); }
		@Override protected void removeSpi(String key) { values.remove(key); }
		@Override protected void removeNodeSpi() { ((Node) parent()).children.remove(name()); }
		@Override protected String[] keysSpi() { return values.keySet().toArray(new String[0]); }
		@Override protected String[] childrenNamesSpi() { return children.keySet().toArray(new String[0]); }
		@Override protected AbstractPreferences childSpi(String name) { return children.computeIfAbsent(name, n -> new Node(this, n)); }
		@Override protected void syncSpi() throws BackingStoreException { }
		@Override protected void flushSpi() throws BackingStoreException { }
	}
}
