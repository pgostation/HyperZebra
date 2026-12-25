import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * The 2D way finding for OpenXTalk (PATHFINDING-2D-SPEC-ja.md §8), done before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes). Sprites that walk by themselves are not carried, as tileCollide is not: the walk2D and stop
 * walk2D lines become comments, so the scripts they are in still compile. cellPath and cellReach, the ways on a map of
 * characters, go as functions of the stack's script, with the same cells in the same order as HyperZebra's (PathGrid2D.board:
 * the same queue, the same whole numbers).
 */
final class WalkExport {
	private WalkExport() {}

	static final String NOTE = "-- (walk2D is not carried to OpenXTalk) ";
	private static final Set<String> CELLS = Set.of("cellpath", "cellreach"), ASKED = Set.of("walkpath2d", "walkpoint2d");

	/** How many walk2D lines were made comments, how many lines ask for walkPath2D or walkPoint2D, how many for cellPath or cellReach */
	static int[] toScripts(OStack st) {
		Set<OObject> all = new java.util.LinkedHashSet<>(); // (a behavior may be found twice)
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		if (st.behaviors != null) all.addAll(st.behaviors);
		int[] n = new int[3];
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			int before = n[0];
			String now = rewrite(String.join("\n", o.scriptList), n);
			if (n[0] == before) continue;
			o.setScript(now);
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		if (n[2] > 0) {
			String own = st.scriptList == null ? "" : String.join("\n", st.scriptList);
			st.setScript(own + (own.isBlank() ? "" : "\n\n") + FUNCTIONS);
			st.changed = true;
		}
		return n;
	}

	/** How many lines of these objects' scripts use it (walk2D, stop walk2D, walkPath2D, walkPoint2D, cellPath, cellReach): what HyperCard's export says */
	static int lines(Iterable<? extends OObject> all) {
		int[] n = new int[3];
		for (OObject o : all) if (o.scriptList != null) rewrite(String.join("\n", o.scriptList), n);
		return n[0] + n[1] + n[2];
	}

	/** One script with its walk2D lines made comments; the counts of toScripts added to count */
	static String rewrite(String script, int[] count) {
		String[] lines = script.split("\n", -1);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			if (line.toLowerCase(Locale.ROOT).contains("walk2d") && !line.stripLeading().startsWith("--")) // (one that goes on in the next line: one line)
				while (i + 1 < lines.length && (line.stripTrailing().endsWith("¬") || line.stripTrailing().endsWith("\\"))) {
					String head = line.stripTrailing();
					line = head.substring(0, head.length() - 1).stripTrailing() + " " + lines[++i].strip();
				}
			out.add(line(line, count));
		}
		return String.join("\n", out);
	}

	private static String line(String line, int[] count) {
		List<TweenExport.Word> w = TweenExport.words(line);
		boolean cells = false, asked = false;
		for (int k = 0; k + 1 < w.size(); k++)
			if (w.get(k + 1).text().equals("(")) { cells |= CELLS.contains(w.get(k).text()); asked |= ASKED.contains(w.get(k).text()); }
		String notes = "";
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			boolean starts = i == 0 || w.get(i).depth() == 0 && (TweenExport.at(w, i - 1).equals("then") || TweenExport.at(w, i - 1).equals("else"));
			if (!starts || !(TweenExport.at(w, i).equals("walk2d") && i + 1 < w.size()
				|| TweenExport.at(w, i).equals("stop") && TweenExport.at(w, i + 1).equals("walk2d"))) continue;
			count[0]++;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth() == 0 && TweenExport.at(w, end).equals("else"))) end++;
			int from = w.get(i).start(), to = w.get(end - 1).end();
			if (i == 0 && end == w.size()) return line.substring(0, from) + NOTE + line.substring(from);
			notes = " " + NOTE + line.substring(from, to) + notes; // (an if goes on with something that does nothing)
			line = line.substring(0, from) + "get empty" + line.substring(to);
		}
		if (cells) count[2]++;
		if (asked) count[1]++;
		return line.stripTrailing().length() < line.length() && !notes.isEmpty() ? line.stripTrailing() + notes : line + notes;
	}

	/** cellPath and cellReach (PathGrid2D.cellPath, cellReach): a place is row * columns + column, a step costs 100000000, one
	 *  between the sides 100001000, a turn 1 */
	static final String FUNCTIONS = String.join("\n",
		"-- cellPath and cellReach from HyperZebra (tools/oxt-export WalkExport): the ways on a map of characters",
		"local sHzWCols, sHzWRows, sHzWOpen, sHzWP, sHzWN, sHzWAt, sHzWItem, sHzWPri, sHzWSize",
		"",
		"-- the numbers among the parameters from the second on, so many (a cell may be one parameter: \"3,4\")",
		"private command hzWalkNumbers pCount, pUse",
		"  put empty into sHzWN",
		"  put 2 into sHzWAt",
		"  put 0 into tHave",
		"  set the itemDelimiter to comma",
		"  repeat while tHave < pCount",
		"    if sHzWAt > sHzWP[\"n\"] then throw pUse",
		"    put sHzWP[sHzWAt] into tText",
		"    if tText is empty then throw \"Expected a number here: \"",
		"    repeat for each item tItem in tText",
		"      if tHave is pCount then throw pUse",
		"      if tItem is not a number then throw \"Expected a number here: \" & tItem",
		"      add 1 to tHave",
		"      put floor(tItem) into sHzWN[tHave]",
		"    end repeat",
		"    add 1 to sHzWAt",
		"  end repeat",
		"end hzWalkNumbers",
		"",
		"private function hzWalkWays",
		"  put word 1 to -1 of sHzWP[sHzWAt + 1] into tWays",
		"  if tWays is empty or tWays is \"4\" then return 4",
		"  if tWays is \"8\" then return 8",
		"  throw \"The ways to step are 4 or 8: \" & tWays",
		"end hzWalkWays",
		"",
		"-- the map: which places are open (1); what is missing at the end of a short line is closed",
		"private command hzWalkBoard pMap, pWalls",
		"  set the caseSensitive to true",
		"  if pWalls is empty then put \"#\" into pWalls",
		"  -- (return is the character 10, in a stack of HyperCard's kind 13: the lines end with whichever it is here)",
		"  replace numToChar(13) & numToChar(10) with return in pMap",
		"  replace numToChar(13) with return in pMap",
		"  replace numToChar(10) with return in pMap",
		"  repeat while the last char of pMap is return",
		"    delete the last char of pMap",
		"  end repeat",
		"  put 0 into sHzWCols",
		"  put 0 into sHzWRows",
		"  put empty into sHzWOpen",
		"  repeat for each line tLine in pMap",
		"    put max(sHzWCols, the number of codepoints of tLine) into sHzWCols",
		"  end repeat",
		"  repeat for each line tLine in pMap",
		"    put sHzWRows * sHzWCols into k",
		"    repeat for each codepoint tChar in tLine",
		"      if tChar is not in pWalls then put 1 into sHzWOpen[k]",
		"      add 1 to k",
		"    end repeat",
		"    add 1 to sHzWRows",
		"  end repeat",
		"end hzWalkBoard",
		"",
		"private function hzWalkInside c, r",
		"  return c >= 0 and r >= 0 and c < sHzWCols and r < sHzWRows",
		"end hzWalkInside",
		"",
		"-- the place a step the way d from k goes to (1 to 4: right, down, left, up, then between them), or -1",
		"private function hzWalkStep k, d",
		"  put item d of \"1,0,-1,0,1,-1,-1,1\" into tDi",
		"  put item d of \"0,1,0,-1,1,1,-1,-1\" into tDj",
		"  put k mod sHzWCols into i",
		"  put k div sHzWCols into j",
		"  put i + tDi into a",
		"  put j + tDj into b",
		"  if a < 0 or b < 0 or a >= sHzWCols or b >= sHzWRows then return -1",
		"  put b * sHzWCols + a into tTo",
		"  if sHzWOpen[tTo] is empty then return -1",
		"  if d > 4 and (sHzWOpen[j * sHzWCols + a] is empty or sHzWOpen[b * sHzWCols + i] is empty) then return -1",
		"  return tTo",
		"end hzWalkStep",
		"",
		"private command hzWalkPush pItem, p",
		"  put sHzWSize into i",
		"  add 1 to sHzWSize",
		"  repeat while i > 0",
		"    put (i - 1) div 2 into tUp",
		"    if sHzWPri[tUp] <= p then exit repeat",
		"    put sHzWItem[tUp] into sHzWItem[i]",
		"    put sHzWPri[tUp] into sHzWPri[i]",
		"    put tUp into i",
		"  end repeat",
		"  put pItem into sHzWItem[i]",
		"  put p into sHzWPri[i]",
		"end hzWalkPush",
		"",
		"private function hzWalkPop",
		"  put sHzWItem[0] into tTop",
		"  subtract 1 from sHzWSize",
		"  put sHzWItem[sHzWSize] into tItem",
		"  put sHzWPri[sHzWSize] into p",
		"  put 0 into i",
		"  repeat while 2 * i + 1 < sHzWSize",
		"    put 2 * i + 1 into m",
		"    if m + 1 < sHzWSize and sHzWPri[m + 1] < sHzWPri[m] then add 1 to m",
		"    if sHzWPri[m] >= p then exit repeat",
		"    put sHzWItem[m] into sHzWItem[i]",
		"    put sHzWPri[m] into sHzWPri[i]",
		"    put m into i",
		"  end repeat",
		"  put tItem into sHzWItem[i]",
		"  put p into sHzWPri[i]",
		"  return tTop",
		"end hzWalkPop",
		"",
		"-- what is left at least from k (come to the way d, 4 ways) to the goal",
		"private function hzWalkLeft k, d, pGoal, pWays",
		"  put pGoal mod sHzWCols - k mod sHzWCols into tDx",
		"  put pGoal div sHzWCols - k div sHzWCols into tDy",
		"  if pWays is 8 then",
		"    put min(abs(tDx), abs(tDy)) into tBoth",
		"    return tBoth * 100001000 + (abs(tDx) + abs(tDy) - 2 * tBoth) * 100000000",
		"  end if",
		"  put item d of \"1,0,-1,0\" * tDx into tAlong",
		"  if tAlong is 0 then put item d of \"0,1,0,-1\" * tDy into tAlong",
		"  if tDx is 0 and tDy is 0 then put 0 into tTurns",
		"  else if tAlong > 0 then",
		"    if tDx is not 0 and tDy is not 0 then put 1 into tTurns",
		"    else put 0 into tTurns",
		"  else if tAlong < 0 then put 2 into tTurns",
		"  else put 1 into tTurns",
		"  return (abs(tDx) + abs(tDy)) * 100000000 + tTurns",
		"end hzWalkLeft",
		"",
		"function cellPath",
		"  put empty into sHzWP",
		"  repeat with i = 1 to the paramCount",
		"    put param(i) into sHzWP[i]",
		"  end repeat",
		"  put the paramCount into sHzWP[\"n\"]",
		"  hzWalkNumbers 4, \"Use cellPath(map, column, row, toColumn, toRow [, walls [, 4 or 8]])\"",
		"  put hzWalkWays() into tWays",
		"  hzWalkBoard sHzWP[1], sHzWP[sHzWAt]",
		"  if not hzWalkInside(sHzWN[1], sHzWN[2]) or not hzWalkInside(sHzWN[3], sHzWN[4]) then return empty",
		"  put sHzWN[2] * sHzWCols + sHzWN[1] into tFrom",
		"  put sHzWN[4] * sHzWCols + sHzWN[3] into tGoal",
		"  if tFrom is tGoal then return sHzWN[1] & comma & sHzWN[2]",
		"  if sHzWOpen[tGoal] is empty then return empty",
		"  put empty into sHzWItem",
		"  put empty into sHzWPri",
		"  put 0 into sHzWSize",
		"  -- (4 ways: each place once for each way it is come to, so the one with the fewest turns is found)",
		"  put 1 into tPer",
		"  if tWays is 4 then put 4 into tPer",
		"  repeat with d = 1 to tPer",
		"    put tFrom * tPer + d - 1 into s",
		"    put 0 into tBest[s]",
		"    put -1 into tCame[s]",
		"    hzWalkPush s, hzWalkLeft(tFrom, d, tGoal, tWays)",
		"  end repeat",
		"  repeat while sHzWSize > 0",
		"    put hzWalkPop() into s",
		"    if tDone[s] is true then next repeat",
		"    put true into tDone[s]",
		"    put s div tPer into k",
		"    if k is tGoal then exit repeat",
		"    put tCame[s] into tWas",
		"    repeat with d = 1 to tWays",
		"      put hzWalkStep(k, d) into tTo",
		"      if tTo < 0 then next repeat",
		"      put tBest[s] + 100000000 into c",
		"      if d > 4 then add 1000 to c",
		"      if tWays is 4 then",
		"        if d - 1 is not s mod 4 then add 1 to c",
		"        put tTo * 4 + d - 1 into t",
		"      else",
		"        if tWas >= 0 and k - tWas is not tTo - k then add 1 to c",
		"        put tTo into t",
		"      end if",
		"      if tDone[t] is true or tBest[t] is not empty and c >= tBest[t] then next repeat",
		"      put c into tBest[t]",
		"      put s into tCame[t]",
		"      hzWalkPush t, c + hzWalkLeft(tTo, d, tGoal, tWays)",
		"    end repeat",
		"  end repeat",
		"  if k is not tGoal then return empty",
		"  put empty into tPath",
		"  repeat while s >= 0",
		"    put s div tPer into k",
		"    put k mod sHzWCols & comma & k div sHzWCols & return before tPath",
		"    put tCame[s] into s",
		"  end repeat",
		"  delete the last char of tPath",
		"  return tPath",
		"end cellPath",
		"",
		"function cellReach",
		"  put empty into sHzWP",
		"  repeat with i = 1 to the paramCount",
		"    put param(i) into sHzWP[i]",
		"  end repeat",
		"  put the paramCount into sHzWP[\"n\"]",
		"  hzWalkNumbers 3, \"Use cellReach(map, column, row, steps [, walls [, 4 or 8]])\"",
		"  put hzWalkWays() into tWays",
		"  hzWalkBoard sHzWP[1], sHzWP[sHzWAt]",
		"  if not hzWalkInside(sHzWN[1], sHzWN[2]) then return empty",
		"  put sHzWN[2] * sHzWCols + sHzWN[1] into tNow",
		"  put true into tThere[tNow]",
		"  put empty into tOut",
		"  repeat with n = 0 to sHzWN[3]",
		"    if tNow is empty then exit repeat",
		"    sort lines of tNow ascending numeric",
		"    put empty into tNext",
		"    repeat for each line k in tNow",
		"      put k mod sHzWCols & comma & k div sHzWCols & comma & n & return after tOut",
		"      repeat with d = 1 to tWays",
		"        put hzWalkStep(k, d) into tTo",
		"        if tTo < 0 or tThere[tTo] is true then next repeat",
		"        put true into tThere[tTo]",
		"        put tTo & return after tNext",
		"      end repeat",
		"    end repeat",
		"    put tNext into tNow",
		"  end repeat",
		"  if tOut is not empty then delete the last char of tOut",
		"  return tOut",
		"end cellReach");
}
