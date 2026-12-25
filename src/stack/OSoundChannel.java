/**
 * A sound channel (SOUND-MIXER-SPEC-ja.md): {@code soundChannel "Music"}, or one of HyperCard's numbered ones
 * ({@code soundChannel 1}). How loud it is now, whether it is muted, what it does to its sounds (muffle and reverb:
 * {@link SoundFx}); what sounds on it is {@link SoundChannels}'. It is made by its first use and never saved: closing the
 * stack forgets it.
 */
public final class OSoundChannel extends OObject {
	/** 1 or more: HyperCard's channel of that number, whose sounds wait in a queue; 0: one with a name, whose sounds overlap */
	final int number;
	/** What the hosts know it by: its number, or below 0 for one with a name */
	final int key;
	double volume = 100;
	boolean muted;
	/** 0 (as it is) to 100 (deep under water); how much of it echoes, 0 to 100, and in how large a room, 0 to 100 */
	double muffle, reverb, reverbSize = 50;
	/** A script played on it or set something of it (the soundChannels lists those) */
	boolean used;
	/** Its level has to be told to what plays the sounds before the next one starts (the stack was closed: its values are new) */
	boolean stale;

	OSoundChannel(String name, int number, int key) {
		this.name = name;
		this.number = number;
		this.key = key;
		this.id = number;
		this.objectType = "soundchannel";
		this.scriptList = new java.util.ArrayList<String>();
	}

	boolean named() { return number == 0; }
	/** As it was at first: every sound as loud as it is, and nothing done to it */
	boolean plain() { return level() == 1 && muffle == 0 && reverb == 0; }
	void forget() { volume = 100; muted = false; muffle = 0; reverb = 0; reverbSize = 50; used = false; }
	/** The gain of all its sounds together, 0 to 1 */
	double level() { return muted ? 0 : volume / 100; }

	@Override public String typeName() { return "soundChannel"; }
	@Override public String getShortName() { return named() ? "soundChannel \"" + name + "\"" : "soundChannel " + number; }
	@Override public String getShortShortName() { return getShortName(); }

	String property(String p) {
		switch (p) {
			case "name": case "short name": return name;
			case "volume": return ONode3D.num(volume);
			case "muted": return Boolean.toString(muted);
			case "muffle": return ONode3D.num(muffle);
			case "reverb": return ONode3D.num(reverb);
			case "reverbsize": return ONode3D.num(reverbSize);
			case "playing": return Boolean.toString(!SoundChannels.sounds(this).isEmpty());
			case "playingsounds": return String.join("\n", SoundChannels.sounds(this));
		}
		return null;
	}
	boolean setProperty(String p, String value) throws xTalkException {
		switch (p) {
			case "volume": volume = share("volume", value); break;
			case "muffle": muffle = share("muffle", value); break;
			case "reverb": reverb = share("reverb", value); break;
			case "reverbsize": reverbSize = share("reverbSize", value); break;
			case "muted": muted = TUtil.propertyBoolean("muted", value); break;
			default: return false;
		}
		SoundChannels.changed(this);
		return true;
	}
	/** A number from 0 to 100 (a tween whose curve goes past its end: no more than 100) */
	private static double share(String p, String value) throws xTalkException {
		double v = TUtil.propertyNumber(p, value == null ? "" : value);
		if (!Double.isFinite(v)) throw new xTalkException("Specify a number for {0}", p);
		return Math.max(0, Math.min(100, v));
	}
}
