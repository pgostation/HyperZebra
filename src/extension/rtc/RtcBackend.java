/**
 * What carries a room's connections (RtcRoom): the desktop's own WebRTC (RtcDesktop) or the page's RTCPeerConnection
 * (RtcPage). Descriptions and candidates are the standard ones (SDP), so the two sides of a connection may be either.
 *
 * Each connection ("link") has two data channels agreed on beforehand - 0: every message arrives, in order; 1: a message may
 * be lost or overtaken, and is never sent again - and one voice in each direction, silent until the microphone is on.
 */
interface RtcBackend {
	int RELIABLE = 0, FAST = 1;

	/** What happens, told to the room: from one thread at a time, never holding a lock of the backend */
	interface Events {
		/** the way to the signaling server is open, brought a text, closed (why: "", the address, "insecure": ws: from an https: page) */
		void socketOpen();
		void socketText(String text);
		void socketClosed(String why);
		/** this side's description ("offer" or "answer"), a candidate of it ("candidate:…"), and that all of them are known */
		void description(int link, String type, String sdp);
		void candidate(int link, String candidate);
		void gathered(int link);
		/** "connected", "disconnected" (for the moment), "failed", "closed" */
		void state(int link, String state);
		/** both data channels are open */
		void open(int link);
		void data(int link, int channel, byte[] data);
		/** there is room for more to send */
		void drained(int link);
		/** "on", "mute", "off"; "refused" (the user, the browser), "failed" (no microphone…), with what the system says */
		void microphone(String state, String text);
		/** about five times a second */
		void tick();
	}

	/** What the user or the system did not let happen: rtcFailed's code, and what RtcWords' text for it names */
	final class Refused extends Exception {
		private static final long serialVersionUID = 1L;
		final String code, detail;
		Refused(String code, String detail) { super(code + " " + detail); this.code = code; this.detail = detail; }
	}

	/** Tells what happened since, when that is not done by itself (the browser's scripts and their player are one thread) */
	default void poll() {}

	/** The room begins: what happens goes to events until {@link #stop} */
	void start(Events events);
	void stop();

	/** A signaling server of this program for others (the desktop only): the port it listens on */
	int serve(int port, String room) throws Refused;
	/** The addresses others reach it at ("192.168.1.5:8747", a line each) */
	String served();

	/** The signaling server's address when rtcJoin names none: null when there has to be one */
	String defaultServer();
	void connect(String url) throws Refused;
	void sendText(String text);
	void disconnect();

	/** A connection; ice: the servers as RTCPeerConnection's iceServers (JSON). offer: this side makes the offer (its description follows) */
	void open(int link, boolean offer, String ice) throws Refused;
	/** The other side's description; for an offer, the answer's description follows */
	void remote(int link, String type, String sdp);
	void candidate(int link, String candidate);
	void send(int link, int channel, byte[] data);
	/** The bytes given to send that have not left yet */
	long waiting(int link);
	void close(int link);

	/** "on", "off" or "mute" (stays open but silent); headphones: what is heard does not come back through the microphone */
	void microphone(String mode, boolean headphones) throws Refused;
	/** how loud another's voice is played, 0 to 100 */
	void volume(int link, int percent);
	/** how loud a voice is now, 0 to 100; link 0: this side's microphone */
	int level(int link);
}
