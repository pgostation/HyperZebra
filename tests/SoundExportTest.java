/**
 * The sound channels for OpenXTalk (SoundExport, SOUND-MIXER-SPEC-ja.md §8): play lines without their channel and fade, the lines
 * that set a channel's properties made comments, what is asked of a channel as it is without any, and what stays as it was; how
 * many lines HyperCard's export names. That each line compiles in OpenXTalk: tools/oxt-export/mixer-check.sh.
 */
public class SoundExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void line(String hz, String oxt, int plays, int comments, int asked) {
		int[] n = new int[3];
		String now = SoundExport.rewrite(hz, n);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
		check(n[0] == plays && n[1] == comments && n[2] == asked, "counted: " + hz + " " + n[0] + " " + n[1] + " " + n[2]);
	}

	public static void main(String[] args) throws Exception {
		String note = "-- (a sound channel is not carried to OpenXTalk) ", not = " -- (not in OpenXTalk: ";
		line("  play \"Coin\" on soundChannel \"Effects\"", "  play \"Coin\"" + not + "on soundChannel \"Effects\")", 1, 0, 0);
		line("play \"Cave\" looping on soundChannel (a & \"x\") with fade 2 seconds -- dark", "play \"Cave\" looping -- dark" + not + "on soundChannel (a & \"x\") with fade 2 seconds)", 1, 0, 0);
		line("play \"Cave\" with fade 1 / 2 seconds looping", "play \"Cave\" looping" + not + "with fade 1 / 2 seconds)", 1, 0, 0);
		line("play \"Boing\" tempo 200 \"c4q e\" on soundChannel 2", "play \"Boing\" tempo 200 \"c4q e\"" + not + "on soundChannel 2)", 1, 0, 0);
		line("play stop on soundChannel \"Music\" with fade 30 ticks", "play stop" + not + "on soundChannel \"Music\" with fade 30 ticks)", 1, 0, 0);
		line("play stop looping on soundChannel c", "play stop looping" + not + "on soundChannel c)", 1, 0, 0);
		line("play \"Engine\" on soundChannel \"Cars\" at model3D \"Car\" looping", "play \"Engine\" at model3D \"Car\" looping" + not + "on soundChannel \"Cars\")", 1, 0, 0);
		line("if x then play \"A\" on soundChannel \"M\" else play \"B\" on soundChannel \"N\"",
			"if x then play \"A\" else play \"B\"" + not + "on soundChannel \"M\")" + not + "on soundChannel \"N\")", 2, 0, 0);
		line("play \"Tune\" ¬\n  on soundChannel \"Music\" ¬\n  with fade 1 second\nbeep", "play \"Tune\"" + not + "on soundChannel \"Music\" with fade 1 second)\nbeep", 1, 0, 0);
		line("set the volume of soundChannel \"Music\" to 50", note + "set the volume of soundChannel \"Music\" to 50", 0, 1, 0);
		line("\tset muffle of soundChannel 1 to x -- deep", "\t" + note + "set muffle of soundChannel 1 to x -- deep", 0, 1, 0);
		line("if x then set the muted of soundChannel \"M\" to true else beep", "if x then get empty else beep " + note + "set the muted of soundChannel \"M\" to true", 0, 1, 0);
		line("set the soundChannel to \"Voice\"", note + "set the soundChannel to \"Voice\"", 0, 1, 0);
		line("set the soundChannel to c", note + "set the soundChannel to c", 0, 1, 0);
		line("wait until not the playing of soundChannel \"Voice\"", "wait until not (the sound is not \"done\")", 0, 0, 1);
		line("if the muted of soundChannel \"M\" then", "if false then", 0, 0, 1);
		line("put the volume of soundChannel c / 2 + the reverbSize of soundChannel (1 + 1) into v", "put 100 / 2 + 50 into v", 0, 0, 1);
		line("repeat for each line c in the soundChannels", "repeat for each line c in empty", 0, 0, 1);
		line("if there is a soundChannel \"M\" then beep", "if true then beep", 0, 0, 1);
		line("set the volume of soundChannel \"M\" to the volume of soundChannel \"N\"", note + "set the volume of soundChannel \"M\" to the volume of soundChannel \"N\"", 0, 1, 0);
		for (String same : new String[] {"play \"Coin\"", "play \"Coin\" \"c e g\" looping", "play stop", "-- play \"x\" on soundChannel 2", "put \"on soundChannel 2\" into x",
			"set the soundChannel to 2", "put the soundChannel into c", "visual effect dissolve", "on fadeOut", "put 3 into fade", "tween the volume of soundChannel \"M\" to 3 in 1 second",
			"beep ¬\n  3", ""}) line(same, same, 0, 0, 0);

		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  set the reverb of soundChannel \"Cave\" to 40\nend openStack");
		String own = "on mouseUp\n  play \"Coin\" on soundChannel \"Effects\"\n  tween the volume of soundChannel \"Music\" to 30 in 1 second\n  put the playingSounds of soundChannel 1\n  beep\nend mouseUp";
		cd.setScript(own);
		// HyperCard's export says how many lines stop there, and leaves them
		check(SoundExport.lines(java.util.List.of(st, bg, cd)) == 4 && String.join("\n", cd.scriptList).equals(own), "the lines counted, left as they are: " + SoundExport.lines(java.util.List.of(st, bg, cd)));
		int[] n = SoundExport.toScripts(st);
		check(n[0] == 1 && n[1] == 1 && n[2] == 1, "counts " + n[0] + " " + n[1] + " " + n[2]);
		check(cd.scriptList.get(1).equals("  play \"Coin\"" + not + "on soundChannel \"Effects\")") && cd.scriptList.get(3).equals("  put (the sound)") && st.scriptList.get(1).startsWith("  " + note), "the scripts: " + cd.scriptList);
		// the tween of a channel's property: its time goes by (TweenExport)
		check(TweenExport.toScripts(st) == 1 && cd.scriptList.get(2).startsWith("  hzTween \"soundChannel Music\", \"volume\""), "the tween: " + cd.scriptList.get(2));
		System.out.println("SoundExportTest: OK");
		System.exit(0);
	}
}
