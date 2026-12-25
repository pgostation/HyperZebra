import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Set;

/**
 * State machines for OpenXTalk (STATE-MACHINE-SPEC-ja.md §7), which has none: before a stack goes to OXT-HyperZebra-Converter
 * (tools/oxt-export, PlaceScenes) its state words are rewritten, as TweenExport does with tween:
 * <pre>
 * set the state of card button "Lamp" to "on"   → hzStateSet the long id of card button "Lamp", "on"
 * set the stateSpeed of me to 0.5                → hzStateSet the long id of me, 0.5, "stateSpeed"   (states, stateTime too)
 * the stateTime of me                            → hzStateTime(the long id of me)
 * the state of me                                → hzStateGet(the long id of me, "state")   (previousState, states, stateSpeed)
 * </pre>
 * and the handlers that keep them go into the stack's script, once for the whole stack: exitState, the state, enterState in
 * that order (dispatched, not under lock messages), a change from their handlers waits for the one under way, 100 in a row
 * an error, the names checked against the states, the same texts of errors. The time is the game clock's: on a card with
 * HyperZebra's game loop (SpriteExport's hzGameTick) it goes on by each step's 1/60 s, so a time read in stepFrame is the
 * same as in HyperZebra; elsewhere by the milliseconds; times the stateSpeed, held while the object's card is not shown. The
 * state and the states are kept as the objects' custom properties hzState and hzStates (OpenXTalk saves them with the stack,
 * as HyperZebra saves them), the times are not; what the stack was saved with goes in comment lines at the end of each
 * object's script ({@link #saved}: the converter carries no custom properties), read the first time a state is asked.
 * The stateTimeout (stage 4, §15) is looked at in each step of the game loop after its stepFrames, and on a card without one
 * every 16 milliseconds while one waits; a saved one starts when its object's state is first asked or set.
 * HyperCard's export says how many lines use them ({@link #lines}).
 */
final class StateExport {
	private StateExport() {}

	private static final Set<String> WORDS = Set.of("state", "statetime", "previousstate", "states", "statespeed", "statetimeout");
	private static final java.util.Map<String, String> SHOWN = java.util.Map.of("state", "state", "statetime", "stateTime",
		"previousstate", "previousState", "states", "states", "statespeed", "stateSpeed", "statetimeout", "stateTimeout");

	/** Every object's script (a behavior may be found twice) */
	private static Set<OObject> all(OStack st) {
		Set<OObject> all = new java.util.LinkedHashSet<>();
		all.add(st);
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) { all.add(bg); all.addAll(bg.partsList); }
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) { all.add(cd); all.addAll(cd.partsList); }
		if (st.behaviors != null) all.addAll(st.behaviors);
		return all;
	}

	/**
	 * The state and the states each object was saved with as comment lines at the end of its script ("-- hzState: idle",
	 * "-- hzStates: walk" tab "idle"; a sprite's go with it to the button it becomes): before SpriteExport.toButtons. How many
	 */
	static int saved(OStack st) {
		List<OObject> objects = new ArrayList<>(all(st));
		if (st.bgCacheList != null) for (OBackground bg : st.bgCacheList) objects.addAll(bg.sprites);
		if (st.cdCacheList != null) for (OCard cd : st.cdCacheList) objects.addAll(cd.sprites);
		int n = 0;
		for (OObject o : objects) {
			States.Rec r = o.stateRec;
			if (r == null || r.state.isEmpty() && r.states.isEmpty() && r.after < 0) continue;
			String own = o.scriptList == null ? "" : String.join("\n", o.scriptList).stripTrailing();
			o.setScript((own.isEmpty() ? "" : own + "\n\n") + "-- the state it was saved in (HyperZebra's StateExport)"
				+ (r.state.isEmpty() ? "" : "\n-- hzState: " + r.state) + (r.states.isEmpty() ? "" : "\n-- hzStates: " + r.states.replace("\n", "\t"))
				+ (r.after < 0 ? "" : "\n-- hzStateTimeout: " + States.timeout(r)));
			if (o instanceof OCardBase cb) cb.changed = true;
			n++;
		}
		return n;
	}

	/** The stack's state lines rewritten and the handlers put into its script (hzStatesTick in each game loop); how many lines */
	static int toScripts(OStack st) {
		Set<OObject> all = all(st);
		int n = 0;
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			int[] count = new int[1];
			String was = String.join("\n", o.scriptList), now = rewrite(was, count);
			if (count[0] == 0) continue;
			n += count[0];
			o.setScript(now);
			if (o instanceof OCardBase cb) cb.changed = true;
		}
		if (n == 0) return 0;
		// (each game loop's step moves the clock on before its stepFrames, and looks at the timeouts after them: SpriteExport)
		for (OObject o : all) {
			if (!(o instanceof OCardBase) || o.scriptList == null) continue;
			String s = String.join("\n", o.scriptList), guard = "  if the long id of me is not the long id of this card then exit hzGameTick";
			String again = "  send \"hzGameTick\" to me in 16 milliseconds\nend hzGameTick";
			if (!s.contains(guard) || s.contains("hzStatesTick")) continue;
			s = s.replace(guard, guard + "\n  hzStatesTick 0.016667");
			if (s.contains(again)) s = s.replace(again, "  hzStatesTimeouts\n" + again);
			o.setScript(s);
			((OCardBase) o).changed = true;
		}
		String own = st.scriptList == null ? "" : String.join("\n", st.scriptList);
		st.setScript(own + (own.isBlank() ? "" : "\n\n") + HANDLERS);
		st.changed = true;
		return n;
	}

	/** How many lines of these objects' scripts use the state words: what HyperCard's export says */
	static int lines(Iterable<? extends OObject> all) {
		int lines = 0;
		for (OObject o : all) {
			if (o.scriptList == null) continue;
			for (String l : o.scriptList) {
				int[] n = new int[1];
				line(l, n);
				if (n[0] > 0) lines++;
			}
		}
		return lines;
	}

	static String rewrite(String script, int[] count) {
		String[] lines = script.split("\n", -1);
		List<String> out = new ArrayList<>();
		for (int i = 0; i < lines.length; i++) {
			String line = lines[i];
			if (mentions(line))
				while (i + 1 < lines.length && (line.stripTrailing().endsWith("¬") || line.stripTrailing().endsWith("\\"))) {
					String head = line.stripTrailing();
					line = head.substring(0, head.length() - 1).stripTrailing() + " " + lines[++i].strip();
				}
			out.add(line(line, count));
		}
		return String.join("\n", out);
	}

	private static boolean mentions(String line) {
		String l = line.toLowerCase(Locale.ROOT);
		return l.contains("state") && !l.stripLeading().startsWith("--");
	}

	private static String line(String line, int[] count) {
		if (!mentions(line)) return line;
		List<TweenExport.Word> w = TweenExport.words(line);
		// the statements: at the start, after then or else
		for (int i = w.size() - 1; i >= 0; i--) {
			boolean starts = i == 0 || w.get(i).depth() == 0 && (TweenExport.at(w, i - 1).equals("then") || TweenExport.at(w, i - 1).equals("else"));
			if (!starts || !TweenExport.at(w, i).equals("set")) continue;
			int end = i + 1;
			while (end < w.size() && !(w.get(end).depth() == 0 && TweenExport.at(w, end).equals("else"))) end++;
			int p = i + (TweenExport.at(w, i + 1).equals("the") ? 2 : 1);
			String word = TweenExport.at(w, p);
			if (!WORDS.contains(word) || !TweenExport.at(w, p + 1).equals("of")) continue;
			int ref = TweenExport.reference(w, p + 2);
			if (ref < 0 || ref >= end || !TweenExport.at(w, ref).equals("to") || ref + 1 >= end) continue;
			String object = object(line, w, p + 2, ref), value = TweenExport.value(line, w, ref + 1, end);
			String call = "hzStateSet " + object + ", " + value + (word.equals("state") ? "" : ", \"" + SHOWN.get(word) + "\"");
			line = line.substring(0, w.get(i).start()) + call + line.substring(w.get(end - 1).end());
			count[0]++;
			w = TweenExport.words(line);
		}
		// what is asked: the stateTime of me, the state of card button "Lamp" (the last first)
		for (int i = w.size() - 3; i >= 0; i--) {
			if (!TweenExport.at(w, i).equals("the") || !WORDS.contains(TweenExport.at(w, i + 1)) || !TweenExport.at(w, i + 2).equals("of")) continue;
			int end = TweenExport.reference(w, i + 3);
			if (end < 0) continue;
			String word = TweenExport.at(w, i + 1), object = object(line, w, i + 3, end);
			String call = word.equals("statetime") ? "hzStateTime(" + object + ")" : "hzStateGet(" + object + ", \"" + SHOWN.get(word) + "\")";
			line = line.substring(0, w.get(i).start()) + call + line.substring(w.get(end - 1).end());
			count[0]++;
			w = TweenExport.words(line);
		}
		return line;
	}

	/** The object as a parameter: its long id; a sprite the button it became; what OpenXTalk has no object for its name */
	private static String object(String s, List<TweenExport.Word> w, int from, int to) {
		return TweenExport.object(s, w, from, to).replace("hzTweenSprite(", "hzStateSprite(");
	}

	/**
	 * What keeps the states in OpenXTalk. sHzStateOf[o], sHzStatesOf[o]: the state and the names (o the long id; also the
	 * object's custom properties hzState and hzStates where there is the object); sHzStateWas: the previousState; sHzStateBanked,
	 * sHzStateSince (empty: not counting), sHzStateSpeed: the time. sHzStateClock: the game clock in seconds.
	 */
	static final String HANDLERS = """
		-- state machines, carried from HyperZebra (set the state of … to …; HyperZebra's tools/oxt-export, STATE-MACHINE-SPEC-ja.md
		-- §7): exitState, the state, enterState in that order; a change from their handlers after the one under way; the time
		-- the game clock's (each step of HyperZebra's game loop on a card that has one, else the milliseconds) times the
		-- stateSpeed, held while the object's card is not shown; the state and the states kept as hzState and hzStates
		local sHzStateOf, sHzStatesOf, sHzStateLoaded, sHzStateWas, sHzStateBanked, sHzStateSince, sHzStateSpeed
		local sHzStateChanging, sHzStateWaiting, sHzStateClock, sHzStateMs, sHzStateTickCard, sHzStateTickMs, sHzStateShown
		local sHzStateAfter, sHzStateThen, sHzStateSetAt, sHzStateSetCount, sHzStateTimer
		on hzStateSet pObject, pValue, pWord
		  hzStateFollow
		  hzStateLoad pObject
		  if pWord is empty or pWord is "state" then
		    hzStateChange pObject, pValue
		  else if pWord is "states" then
		    put hzStateNames(pValue) into sHzStatesOf[pObject]
		    if hzStateThere(pObject) then
		      set the hzStates of pObject to sHzStatesOf[pObject]
		    end if
		  else if pWord is "stateTime" then
		    if not hzStateNumber(pValue) then throw "The stateTime must be a number, not " & pValue
		    put pValue into sHzStateBanked[pObject]
		    hzStateStart pObject
		  else if pWord is "stateSpeed" then
		    if not hzStateNumber(pValue) then throw "The stateSpeed must be a number, not " & pValue
		    if pValue < 0 then throw "The stateSpeed must be 0 or more, not " & pValue
		    if sHzStateSince[pObject] is not empty then
		      put hzStateClock() into tNow
		      add (tNow - sHzStateSince[pObject]) * hzStateSpeedOf(pObject) to sHzStateBanked[pObject]
		      put tNow into sHzStateSince[pObject]
		    end if
		    put pValue into sHzStateSpeed[pObject]
		  else if pWord is "stateTimeout" then
		    hzStateTimeoutSet pObject, pValue
		  else
		    throw "Can't set the previousState of a " & word 1 of pObject
		  end if
		end hzStateSet
		function hzStateGet pObject, pWord
		  hzStateFollow
		  hzStateLoad pObject
		  if pWord is "state" then return sHzStateOf[pObject]
		  if pWord is "states" then return sHzStatesOf[pObject]
		  if pWord is "previousState" then return sHzStateWas[pObject]
		  if pWord is "stateTimeout" then return hzStateTimeoutOf(pObject)
		  return hzStateSpeedOf(pObject)
		end hzStateGet
		function hzStateTime pObject
		  hzStateFollow
		  if sHzStateSince[pObject] is empty and hzStatePresent(pObject) then put hzStateClock() into sHzStateSince[pObject]
		  put sHzStateBanked[pObject] + 0 into tTime
		  if sHzStateSince[pObject] is not empty then add max(0, hzStateClock() - sHzStateSince[pObject]) * hzStateSpeedOf(pObject) to tTime
		  return tTime
		end hzStateTime
		-- one step of a card's game loop (hzGameTick): the clock 1/60 s on, before its stepFrames
		on hzStatesTick pStep
		  if not hzStateTicking() then get hzStateClock()
		  add pStep to sHzStateClock
		  put the milliseconds into sHzStateMs
		  put the milliseconds into sHzStateTickMs
		  put the long id of this card into sHzStateTickCard
		  hzStateFollow
		end hzStatesTick
		function hzStateTicking
		  return sHzStateTickCard is the long id of this card and the milliseconds - sHzStateTickMs < 100
		end hzStateTicking
		function hzStateClock
		  if sHzStateClock is empty then put 0 into sHzStateClock
		  if hzStateTicking() then return sHzStateClock
		  if sHzStateMs is not empty then add (the milliseconds - sHzStateMs) / 1000 to sHzStateClock
		  put the milliseconds into sHzStateMs
		  return sHzStateClock
		end hzStateClock
		-- another card shown: the times of what is no longer shown stop, those of what is shown now go on
		on hzStateFollow
		  put the long id of this card into tCard
		  if tCard is sHzStateShown then exit hzStateFollow
		  put tCard into sHzStateShown
		  put hzStateClock() into tNow
		  repeat for each key tKey in sHzStateBanked
		    put hzStatePresent(tKey) into tIsShown
		    if sHzStateSince[tKey] is not empty and not tIsShown then
		      add max(0, tNow - sHzStateSince[tKey]) * hzStateSpeedOf(tKey) to sHzStateBanked[tKey]
		      put empty into sHzStateSince[tKey]
		    else if sHzStateSince[tKey] is empty and tIsShown then
		      put tNow into sHzStateSince[tKey]
		    end if
		  end repeat
		end hzStateFollow
		on hzStateChange pObject, pTo
		  if return is in pTo then
		    put pTo into tShown
		    replace return & return with return in tShown
		    replace return with " / " in tShown
		    throw "A state's name is one line: " & tShown
		  end if
		  if pTo is not empty and sHzStatesOf[pObject] is not empty and pTo is not among the lines of sHzStatesOf[pObject] then
		    throw hzStateName(pObject) && "has no state" && quote & pTo & quote
		  end if
		  if sHzStateChanging is true then
		    put pObject & tab & pTo & return after sHzStateWaiting
		    exit hzStateChange
		  end if
		  put true into sHzStateChanging
		  put empty into sHzStateWaiting
		  try
		    hzStateStep pObject, pTo
		    put 1 into tCount
		    set the itemDelimiter to tab
		    repeat while sHzStateWaiting is not empty
		      put line 1 of sHzStateWaiting into tNext
		      delete line 1 of sHzStateWaiting
		      if tCount >= 100 then throw "The states changed 100 times in a row: one enterState or exitState sets another state each time"
		      add 1 to tCount
		      hzStateStep item 1 of tNext, item 2 of tNext
		    end repeat
		  catch tError
		    put false into sHzStateChanging
		    put empty into sHzStateWaiting
		    throw tError
		  end try
		  put false into sHzStateChanging
		  put empty into sHzStateWaiting
		end hzStateChange
		on hzStateStep pObject, pTo
		  hzStateLoad pObject
		  put sHzStateOf[pObject] into tFrom
		  if tFrom is not empty and not the lockMessages and hzStateThere(pObject) then dispatch "exitState" to pObject with tFrom, pTo
		  if sHzStateAfter[pObject] is not empty then
		    -- (the timeout was the state's: enterState sets the next one's)
		    put empty into sHzStateAfter[pObject]
		    put empty into sHzStateThen[pObject]
		    hzStateTimeoutKeep pObject
		  end if
		  put pTo into sHzStateOf[pObject]
		  if hzStateThere(pObject) then set the hzState of pObject to pTo
		  put tFrom into sHzStateWas[pObject]
		  put 0 into sHzStateBanked[pObject]
		  hzStateStart pObject
		  if pTo is not empty and not the lockMessages and hzStateThere(pObject) then dispatch "enterState" to pObject with pTo, tFrom
		end hzStateStep
		on hzStateStart pObject
		  if hzStatePresent(pObject) then
		    put hzStateClock() into sHzStateSince[pObject]
		  else
		    put empty into sHzStateSince[pObject]
		  end if
		  if sHzStateBanked[pObject] is empty then put 0 into sHzStateBanked[pObject]
		end hzStateStart
		-- the state and the states the stack was saved with, the first time it is asked: the object's hzState and hzStates
		-- (OpenXTalk's own), else the lines at the end of its script (HyperZebra's)
		on hzStateLoad pObject
		  if sHzStateLoaded[pObject] is true then exit hzStateLoad
		  put true into sHzStateLoaded[pObject]
		  if not hzStateThere(pObject) then exit hzStateLoad
		  repeat for each line tLine in the script of pObject
		    if tLine begins with "-- hzState: " then
		      put char 13 to -1 of tLine into sHzStateOf[pObject]
		    else if tLine begins with "-- hzStates: " then
		      put char 14 to -1 of tLine into tNames
		      replace tab with return in tNames
		      put tNames into sHzStatesOf[pObject]
		    else if tLine begins with "-- hzStateTimeout: " then
		      put char 20 to -1 of tLine into tTimeout
		    end if
		  end repeat
		  put the customKeys of pObject into tKeys
		  if "hzState" is among the lines of tKeys then put the hzState of pObject into sHzStateOf[pObject]
		  if "hzStates" is among the lines of tKeys then put the hzStates of pObject into sHzStatesOf[pObject]
		  if "hzStateTimeout" is among the lines of tKeys then put the hzStateTimeout of pObject into tTimeout
		  set the itemDelimiter to comma
		  if comma is in tTimeout and hzStateNumber(word 1 to -1 of item 1 of tTimeout) then
		    if word 1 to -1 of item 1 of tTimeout >= 0 then
		      put word 1 to -1 of item 1 of tTimeout + 0 into sHzStateAfter[pObject]
		      put offset(comma, tTimeout) into tComma
		      put char (tComma + 1) to -1 of tTimeout into tTo
		      put word 1 to -1 of tTo into sHzStateThen[pObject]
		      add 1 to sHzStateSetCount
		      put sHzStateSetCount into sHzStateSetAt[pObject]
		      hzStatesTimer
		    end if
		  end if
		end hzStateLoad
		-- set the stateTimeout of … to "0.5,slash": the state that comes once the stateTime is there (STATE-MACHINE-SPEC-ja.md §15)
		on hzStateTimeoutSet pObject, pValue
		  put word 1 to -1 of pValue into tValue
		  if tValue is empty then
		    put empty into sHzStateAfter[pObject]
		    put empty into sHzStateThen[pObject]
		    hzStateTimeoutKeep pObject
		    exit hzStateTimeoutSet
		  end if
		  if comma is not in tValue then throw "The stateTimeout is seconds and a state, as " & quote & "0.5,slash" & quote & ", not " & pValue
		  put offset(comma, tValue) into tComma
		  put char 1 to (tComma - 1) of tValue into tSeconds
		  put word 1 to -1 of tSeconds into tSeconds
		  put char (tComma + 1) to -1 of tValue into tTo
		  put word 1 to -1 of tTo into tTo
		  if not hzStateNumber(tSeconds) then throw "The stateTimeout must be a number, not " & tSeconds
		  if tSeconds < 0 then throw "The stateTimeout must be 0 or more, not " & tSeconds
		  if return is in tTo then
		    put tTo into tShown
		    replace return & return with return in tShown
		    replace return with " / " in tShown
		    throw "A state's name is one line: " & tShown
		  end if
		  if tTo is not empty and sHzStatesOf[pObject] is not empty and tTo is not among the lines of sHzStatesOf[pObject] then
		    throw hzStateName(pObject) && "has no state" && quote & tTo & quote
		  end if
		  put tSeconds + 0 into sHzStateAfter[pObject]
		  put tTo into sHzStateThen[pObject]
		  add 1 to sHzStateSetCount
		  put sHzStateSetCount into sHzStateSetAt[pObject]
		  hzStateTimeoutKeep pObject
		  hzStatesTimer
		end hzStateTimeoutSet
		function hzStateTimeoutOf pObject
		  if sHzStateAfter[pObject] is empty then return empty
		  put format("%.6f", sHzStateAfter[pObject]) into tText
		  repeat while char -1 of tText is "0"
		    delete char -1 of tText
		  end repeat
		  if char -1 of tText is "." then delete char -1 of tText
		  return tText & comma & sHzStateThen[pObject]
		end hzStateTimeoutOf
		on hzStateTimeoutKeep pObject
		  if hzStateThere(pObject) then set the hzStateTimeout of pObject to hzStateTimeoutOf(pObject)
		end hzStateTimeoutKeep
		-- the timeouts due on the card shown go, in the order they were set (after the stepFrames of a game loop's step)
		on hzStatesTimeouts
		  hzStateFollow
		  put empty into tDue
		  repeat for each key tKey in sHzStateAfter
		    if sHzStateAfter[tKey] is empty or not hzStatePresent(tKey) then next repeat
		    if word 2 of tKey is "id" and not hzStateThere(tKey) then next repeat
		    if hzStateTime(tKey) >= sHzStateAfter[tKey] - 0.000001 then put sHzStateSetAt[tKey] & tab & tKey & return after tDue
		  end repeat
		  if tDue is empty then exit hzStatesTimeouts
		  set the itemDelimiter to tab
		  sort lines of tDue numeric by item 1 of each
		  repeat for each line tLine in tDue
		    set the itemDelimiter to tab
		    put item 2 of tLine into tKey
		    if sHzStateAfter[tKey] is empty or sHzStateSetAt[tKey] is not item 1 of tLine then next repeat
		    if hzStateTime(tKey) < sHzStateAfter[tKey] - 0.000001 then next repeat
		    put sHzStateThen[tKey] into tTo
		    put empty into sHzStateAfter[tKey]
		    put empty into sHzStateThen[tKey]
		    hzStateTimeoutKeep tKey
		    hzStateChange tKey, tTo
		  end repeat
		end hzStatesTimeouts
		-- on a card without HyperZebra's game loop: a look every 16 milliseconds while a timeout waits
		on hzStatesTimer
		  if sHzStateTimer is true then exit hzStatesTimer
		  put true into sHzStateTimer
		  send "hzStatesTimerTick" to me in 16 milliseconds
		end hzStatesTimer
		on hzStatesTimerTick
		  put false into sHzStateTimer
		  repeat for each key tKey in sHzStateAfter
		    if sHzStateAfter[tKey] is not empty then
		      hzStatesTimer
		      if not hzStateTicking() then hzStatesTimeouts
		      exit hzStatesTimerTick
		    end if
		  end repeat
		end hzStatesTimerTick
		function hzStateSpeedOf pObject
		  if sHzStateSpeed[pObject] is empty then return 1
		  return sHzStateSpeed[pObject]
		end hzStateSpeedOf
		function hzStateNames pValue
		  if return is not in pValue then replace comma with return in pValue
		  put empty into tOut
		  repeat for each line tLine in pValue
		    put word 1 to -1 of tLine into tName
		    if tName is empty or tSeen[tName] is true then next repeat
		    put true into tSeen[tName]
		    put tName & return after tOut
		  end repeat
		  if tOut is not empty then delete the last char of tOut
		  return tOut
		end hzStateNames
		function hzStateNumber pValue
		  return pValue is a number
		end hzStateNumber
		function hzStateName pObject
		  if hzStateThere(pObject) then return the name of pObject
		  return pObject
		end hzStateName
		function hzStateSprite pName
		  if there is a button pName of this card then return the long id of button pName of this card
		  return "sprite" && pName
		end hzStateSprite
		function hzStateThere pObject
		  if word 2 of pObject is not "id" and word 1 of pObject is not "stack" then return false
		  return value("there is a" && pObject)
		end hzStateThere
		-- whether it is on the card shown: the stack, a card's own part or the card, a background's (it has no card in its id)
		function hzStatePresent pObject
		  if not hzStateThere(pObject) then return true
		  if word 1 of pObject is "stack" then return true
		  put the long id of this card into tCard
		  if pObject is tCard then return true
		  if " of card id " is not in pObject and word 1 of pObject is not "card" then return true
		  return pObject ends with " of " & tCard
		end hzStatePresent
		""";
}
