/** Installs the Timelines extension's code (Timelines.runtime): the desktop (BuiltInExtensions) and a web player built with it */
final class TimelineExtension {
	private TimelineExtension() {}
	static void install() {
		Timelines.runtime = new Timelines.Runtime() {
			public Timelines.CardPlayer card() { return new TimelinePlayer(); }
			public Timelines.StackPlayer stack(OStack stack) { return new ShowPlayer(stack); }
		};
		Extensions.installed(Extensions.TIMELINE);
	}
}
