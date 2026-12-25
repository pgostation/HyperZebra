/** Installs the WebRTC extension (Extensions.RTC): what BuiltInExtensions and a web player's build call. */
final class RtcExtension {
	private RtcExtension() {}
	static void install() {
		Rtc.runtime = RtcWords.INSTANCE;
		Extensions.installed(Extensions.RTC);
	}
}
