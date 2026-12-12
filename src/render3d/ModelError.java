/**
 * A model file that cannot be read (GltfReader, ObjReader, Scene3DAssets): its message is a text with {0}… places and their
 * values, so it can be shown in HyperZebra's language ({@link #text}); getMessage gives it in English.
 */
final class ModelError extends IllegalArgumentException {
	private static final long serialVersionUID = 1L;
	final String template;
	final Object[] args;

	ModelError(String template, Object... args) {
		super(format(template, args));
		this.template = template;
		this.args = args;
	}

	static String format(String template, Object[] args) {
		String s = template;
		for (int i = 0; args != null && i < args.length; i++) s = s.replace("{" + i + "}", String.valueOf(args[i]));
		return s;
	}

	/** The message in HyperZebra's language */
	String localized() {
		International in = HZ.intl(); // (the player's language there; the desktop's catalog on the desktop)
		return format(in != null ? in.getDialogText(template) : International.t(template), args);
	}

	/** An error's message, in HyperZebra's language when it is a ModelError */
	static String text(Throwable e) {
		if (e instanceof ModelError m) return m.localized();
		return String.valueOf(e.getMessage());
	}
}
