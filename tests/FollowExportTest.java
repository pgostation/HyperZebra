/**
 * Cameras that follow, for OpenXTalk (FollowExport, FOLLOW-CAMERA-3D-SPEC-ja.md §8): the lines that set how a camera follows and
 * the camera blends made comments (the camera stays where it was saved), what is asked of them as it is when nothing follows,
 * cameraVector3D counted to be ported by hand, what stays as it was; a camera blend is a comment before TweenExport sees it;
 * how many lines HyperCard's export names, and its warning.
 */
public class FollowExportTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static void line(String hz, String oxt, int comments, int asked, int vectors) {
		int[] n = new int[3];
		String now = FollowExport.rewrite(hz, n);
		check(now.equals(oxt), hz + "\n  became   " + now + "\n  expected " + oxt);
		check(n[0] == comments && n[1] == asked && n[2] == vectors, "counted: " + hz + " " + n[0] + " " + n[1] + " " + n[2]);
	}

	public static void main(String[] args) throws Exception {
		String note = "-- (a camera that follows is not carried to OpenXTalk) ";
		line("  set the followTarget of camera3D \"Eye\" to \"Boy\"", "  " + note + "set the followTarget of camera3D \"Eye\" to \"Boy\"", 1, 0, 0);
		line("set followDistance of camera3D id 4 to \"5,14\" -- far", note + "set followDistance of camera3D id 4 to \"5,14\" -- far", 1, 0, 0);
		line("set the following of camera3D (the camera of this card) to true", note + "set the following of camera3D (the camera of this card) to true", 1, 0, 0);
		line("set the blocksCamera of model3D \"Glass\" to false", note + "set the blocksCamera of model3D \"Glass\" to false", 1, 0, 0);
		line("set the turnToWalk of model3D \"Boy\" to true", note + "set the turnToWalk of model3D \"Boy\" to true", 1, 0, 0);
		line("set the view of camera3D \"Side\" to 4,2.5,4,-20,45,0,60", note + "set the view of camera3D \"Side\" to 4,2.5,4,-20,45,0,60", 1, 0, 0);
		line("set the viewOffset of me to 0,0,0,2,0,0,0", note + "set the viewOffset of me to 0,0,0,2,0,0,0", 1, 0, 0);
		line("tween the camera of this card to \"Side\" in 1 second", note + "tween the camera of this card to \"Side\" in 1 second", 1, 0, 0);
		line("tween the followDistance of camera3D \"Eye\" to 9 in 2 seconds", note + "tween the followDistance of camera3D \"Eye\" to 9 in 2 seconds", 1, 0, 0);
		line("if x then set the followYaw of camera3D \"Eye\" to 90 else beep", "if x then get empty else beep " + note + "set the followYaw of camera3D \"Eye\" to 90", 1, 0, 0);
		line("set the followTarget of camera3D \"Eye\" to ¬\n  \"Boy\" & return & \"Post\"\nbeep", note + "set the followTarget of camera3D \"Eye\" to \"Boy\" & return & \"Post\"\nbeep", 1, 0, 0);
		line("if the following of camera3D \"Eye\" then", "if false then", 0, 1, 0);
		line("put the followDistance of camera3D \"Eye\" * 2 + the followPitch of camera3D id (n + 1) into d", "put 5 * 2 + 20 into d", 0, 1, 0);
		line("put the followTarget of camera3D \"Eye\" & the followOffset of me into t", "put empty & \"0,1,0\" into t", 0, 1, 0);
		line("put the view of camera3D \"Side\" into v",
			"put (the position of camera3D \"Side\" & \",\" & the rotation of camera3D \"Side\" & \",\" & the fieldOfView of camera3D \"Side\") into v", 0, 1, 0);
		line("set the followYaw of camera3D \"Eye\" to the followYaw of camera3D \"Eye\" + 10",
			note + "set the followYaw of camera3D \"Eye\" to the followYaw of camera3D \"Eye\" + 10", 1, 0, 0);
		line("put cameraVector3D(1, 0) into v", "put cameraVector3D(1, 0) into v", 0, 0, 1);
		for (String same : new String[] {"set the position of camera3D \"Eye\" to 0,3,6", "set the camera of this card to \"Side\"", "put the camera of this card into c",
			"-- set the followTarget of camera3D \"Eye\" to \"Boy\"", "put \"followTarget\" into p", "put the view into v", "on followed", "set the followers of me to 3",
			"tween the position of camera3D \"Eye\" to 0,1,2 in 1 second", "beep ¬\n  3", ""}) line(same, same, 0, 0, 0);

		OStack st = new OStack(null);
		OBackground bg = new OBackground(st);
		bg.id = 2;
		st.bgCacheList.add(bg);
		OCard cd = new OCard(st);
		cd.id = 3; cd.bgid = bg.id; cd.bg = bg;
		st.cdCacheList.add(cd);
		st.setScript("on openStack\n  set the followTarget of camera3D \"Eye\" to \"Boy\"\nend openStack");
		String own = "on mouseUp\n  tween the camera of this card to \"Side\" in 1 second\n  put the following of camera3D \"Eye\"\n"
			+ "  put cameraVector3D(0, 1) into v\n  tween the position of camera3D \"Eye\" to 0,1,2 in 1 second\nend mouseUp";
		cd.setScript(own);
		// HyperCard's export says how many lines stop there, and leaves them
		check(FollowExport.lines(java.util.List.of(st, bg, cd)) == 4 && String.join("\n", cd.scriptList).equals(own), "the lines counted, left as they are: " + FollowExport.lines(java.util.List.of(st, bg, cd)));
		int[] n = FollowExport.toScripts(st);
		check(n[0] == 2 && n[1] == 1 && n[2] == 1, "counts " + n[0] + " " + n[1] + " " + n[2]);
		check(cd.scriptList.get(1).startsWith("  " + note + "tween the camera") && cd.scriptList.get(2).equals("  put false") && st.scriptList.get(1).startsWith("  " + note),
			"the scripts: " + cd.scriptList);
		// (the blend is a comment: TweenExport makes the tween of a position hzTween and leaves it)
		check(TweenExport.toScripts(st) == 1 && cd.scriptList.get(1).startsWith("  " + note) && cd.scriptList.get(4).startsWith("  hzTween "), "the tweens: " + cd.scriptList);
		// HyperCard's export: the warning with the count
		java.nio.file.Path dir = java.nio.file.Files.createTempDirectory("hz-follow-hc"), folder = dir.resolve("Follow.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim.open(folder.toString());
		OStack hs = HZ.stack();
		hs.curCard.setScript(own);
		HCExport.Result r = HCExport.exportStack(hs, dir.resolve("Follow.stack").toFile(), StackTextEncoding.ROMAN);
		check(r.warnings.contains("3 script line(s) with followTarget, cameraVector3D, tween the camera… do not run in HyperCard (it has no 3D)."), "HyperCard's warning: " + r.warnings);
		System.out.println("FollowExportTest: OK");
		System.exit(0);
	}
}
