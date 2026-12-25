import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * The handlers of HyperZebraTalk that hold Godot's values and calls for {@link GodotLogic} (GODOT-INTEROP-SPEC-ja.md §9.6):
 * arrays numbered from 0, "x,y" vectors, the game's objects in gdObjects, the labels' texts through the cards' parts. A
 * stack gets only the ones its code uses ({@link #used}). Also Godot's constants as HyperZebraTalk writes them.
 */
final class GodotLogicHelpers {
	private GodotLogicHelpers() {}

	private static final Map<String, String> HELPERS = new LinkedHashMap<>();

	/** A helper of another file ({@link GodotUiHelpers}) */
	static void add(String text) { h(text); }

	private static void h(String text) {
		Matcher m = Pattern.compile("(?m)^\\s*(?:on|function) (\\w+)").matcher(text); // (after the comments over it)
		if (!m.find()) throw new IllegalStateException(text);
		// (one handler to a name: HyperZebraTalk's names are one whatever their case, and a second would take the first's place)
		for (String k : HELPERS.keySet()) if (k.equalsIgnoreCase(m.group(1))) throw new IllegalStateException("helper " + m.group(1) + " made twice");
		HELPERS.put(m.group(1), text.strip());
	}

	/** The helpers code calls (and those they call), in their order; always the ones the cards call */
	static List<String> used(String code) {
		Set<String> need = new LinkedHashSet<>();
		java.util.ArrayDeque<String> texts = new java.util.ArrayDeque<>();
		texts.add(code);
		for (String s : List.of("gdEnter", "gdBind", "gdShown", "gdFailed")) if (need.add(s)) texts.add(HELPERS.get(s));
		while (!texts.isEmpty()) {
			Matcher m = Pattern.compile("\\b(gd[A-Z0-9]\\w*)").matcher(texts.poll());
			while (m.find()) if (HELPERS.containsKey(m.group(1)) && need.add(m.group(1))) texts.add(HELPERS.get(m.group(1)));
		}
		List<String> out = new ArrayList<>();
		for (Map.Entry<String, String> e : HELPERS.entrySet()) {
			if (!need.contains(e.getKey())) continue;
			out.add("");
			for (String l : e.getValue().split("\n")) out.add(l);
		}
		return out;
	}

	static {
		// ---- values
		h("""
			function gdLen x
			  global gdObjects
			  if x is an array then return the number of elements of x
			  if gdObjects[x]["@class"] is "Dict" then return the number of elements of gdObjects[x] - 1
			  return length(x)
			end gdLen""");
		h("""
			-- Godot's truth: 0, "", null and an empty array are false
			function gdTrue x
			  if x is an array then return true
			  if x is "true" then return true
			  if x is "false" or x is empty then return false
			  if x is a number then return x <> 0
			  if gdObjects[x]["@class"] is "Dict" then return the number of elements of gdObjects[x] > 1
			  return true
			end gdTrue""".replace("function gdTrue x\n", "function gdTrue x\n  global gdObjects\n").replace("-- Godot's truth: 0, \"\", null and an empty array are false\n", ""));
		h("""
			function gdIf c, a, b
			  if c then return a
			  return b
			end gdIf""");
		h("""
			function gdStr x
			  global gdObjects
			  if x is not an array then
			    if gdObjects[x]["@class"] is not "Dict" then return x
			    put "{" into r
			    put 0 into n
			    repeat for each line k in the keys of gdObjects[x]
			      if k is "@class" then next repeat
			      if n > 0 then put ", " after r
			      add 1 to n
			      put k & ": " & gdStr(gdObjects[x][k]) after r
			    end repeat
			    return r & "}"
			  end if
			  put the keys of x into ks
			  if 0 is among the lines of ks then
			    put "[" into r
			    repeat with i = 0 to the number of elements of x - 1
			      if i > 0 then put ", " after r
			      put gdStr(x[i]) after r
			    end repeat
			    return r & "]"
			  end if
			  put "{" into r
			  put 0 into n
			  repeat for each line k in ks
			    if n > 0 then put ", " after r
			    add 1 to n
			    put k & ": " & gdStr(x[k]) after r
			  end repeat
			  return r & "}"
			end gdStr""");
		h("""
			function gdArr
			  put empty into r
			  repeat with i = 1 to the paramCount
			    put param(i) into r[i - 1]
			  end repeat
			  return r
			end gdArr""");
		h("""
			-- FastNoiseLite's get_noise_1d/2d/3d (its seed, frequency, fractal type, octaves, lacunarity, gain): a gradient noise of
			-- HyperZebra's own (not Godot's numbers: the same kind of hills), -1 to 1
			function gdNoise n, x, y, z, d
			  global gdObjects
			  put gdObjects[n]["frequency"] into f
			  if f is empty then put 0.01 into f
			  put gdObjects[n]["seed"] + 0 into sd
			  put gdObjects[n]["fractal_type"] into ft
			  if ft is empty then put 1 into ft
			  put gdObjects[n]["fractal_octaves"] into oc
			  if oc is empty then put 5 into oc
			  if ft = 0 then put 1 into oc
			  put gdObjects[n]["fractal_lacunarity"] into lac
			  if lac is empty then put 2 into lac
			  put gdObjects[n]["fractal_gain"] into gn
			  if gn is empty then put 0.5 into gn
			  put x * f into x
			  put y * f into y
			  put z * f into z
			  put 0 into sum
			  put 0 into bound
			  put 1 into amp
			  repeat with o = 1 to oc
			    put gdPerlin(sd + o - 1, x, y, z, d) into v
			    if ft = 2 then put 1 - 2 * abs(v) into v
			    add v * amp to sum
			    add amp to bound
			    multiply x by lac
			    multiply y by lac
			    multiply z by lac
			    multiply amp by gn
			  end repeat
			  return max(-1, min(1, sum / bound))
			end gdNoise""");
		h("""
			-- One gradient noise (Perlin's) at x, y (z: 3 dimensions), the seed's
			function gdPerlin sd, x, y, z, d
			  put trunc(x) into xi
			  if xi > x then subtract 1 from xi
			  put trunc(y) into yi
			  if yi > y then subtract 1 from yi
			  put x - xi into fx
			  put y - yi into fy
			  put fx * fx * fx * (fx * (fx * 6 - 15) + 10) into u
			  put fy * fy * fy * (fy * (fy * 6 - 15) + 10) into v
			  if d < 3 then
			    put gdGrad2(gdHash3(sd, xi, yi, 0), fx, fy) into a1
			    put gdGrad2(gdHash3(sd, xi + 1, yi, 0), fx - 1, fy) into b1
			    put gdGrad2(gdHash3(sd, xi, yi + 1, 0), fx, fy - 1) into c1
			    put gdGrad2(gdHash3(sd, xi + 1, yi + 1, 0), fx - 1, fy - 1) into e1
			    return 1.4 * ((a1 + (b1 - a1) * u) + ((c1 + (e1 - c1) * u) - (a1 + (b1 - a1) * u)) * v)
			  end if
			  put trunc(z) into zi
			  if zi > z then subtract 1 from zi
			  put z - zi into fz
			  put fz * fz * fz * (fz * (fz * 6 - 15) + 10) into w
			  repeat with k = 0 to 1
			    put gdGrad3(gdHash3(sd, xi, yi, zi + k), fx, fy, fz - k) into a1
			    put gdGrad3(gdHash3(sd, xi + 1, yi, zi + k), fx - 1, fy, fz - k) into b1
			    put gdGrad3(gdHash3(sd, xi, yi + 1, zi + k), fx, fy - 1, fz - k) into c1
			    put gdGrad3(gdHash3(sd, xi + 1, yi + 1, zi + k), fx - 1, fy - 1, fz - k) into e1
			    put a1 + (b1 - a1) * u into p1
			    put p1 + ((c1 + (e1 - c1) * u) - p1) * v into q[k]
			  end repeat
			  return 1.1 * (q[0] + (q[1] - q[0]) * w)
			end gdPerlin""");
		h("""
			function gdHash3 sd, i, j, k
			  put ((i * 1619 + j * 31337 + k * 6971 + sd * 1013) mod 65521 + 65521) mod 65521 into h
			  put (h * h) mod 65521 into h
			  return (h * 7919 + 13) mod 65521
			end gdHash3""");
		h("""
			function gdGrad2 h, x, y
			  put h mod 8 into g
			  if g = 0 then return x + y
			  if g = 1 then return x - y
			  if g = 2 then return -x + y
			  if g = 3 then return -x - y
			  if g = 4 then return x
			  if g = 5 then return -x
			  if g = 6 then return y
			  return -y
			end gdGrad2""");
		h("""
			function gdGrad3 h, x, y, z
			  put h mod 12 into g
			  if g < 4 then
			    if g = 0 then return x + y
			    if g = 1 then return -x + y
			    if g = 2 then return x - y
			    return -x - y
			  end if
			  if g < 8 then
			    if g = 4 then return x + z
			    if g = 5 then return -x + z
			    if g = 6 then return x - z
			    return -x - z
			  end if
			  if g = 8 then return y + z
			  if g = 9 then return -y + z
			  if g = 10 then return y - z
			  return -y - z
			end gdGrad3""");
		h("""
			-- An object's get_instance_id(): its number
			function gdInstId x
			  if char 1 of x is "@" then return char 2 to length(x) of x
			  return 0
			end gdInstId""");
		h("""
			-- Color.to_html(alpha): "rrggbbaa" (or "rrggbb")
			function gdColorHtml c, withAlpha
			  if withAlpha is empty then put true into withAlpha
			  put empty into r
			  repeat with i = 1 to 4
			    if i = 4 and withAlpha is not true then exit repeat
			    put item i of c into v
			    if v is empty then put 1 into v
			    put max(0, min(255, round(v * 255))) into v
			    put char (v div 16) + 1 of "0123456789abcdef" & char (v mod 16) + 1 of "0123456789abcdef" after r
			  end repeat
			  return r
			end gdColorHtml""");
		h("""
			function gdDict
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put "Dict" into gdObjects[o]["@class"]
			  repeat with i = 1 to the paramCount div 2
			    put param(i * 2 - 1) into k
			    put param(i * 2) into gdObjects[o][k]
			  end repeat
			  return o
			end gdDict""");
		h("""
			function gdCopy x, deep
			  global gdObjects, gdObjectCount
			  if x is an array then
			    if deep is not true then return x
			    repeat for each line k in the keys of x
			      put gdCopy(x[k], true) into x[k]
			    end repeat
			    return x
			  end if
			  if gdObjects[x]["@class"] is not "Dict" then return x
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put gdObjects[x] into gdObjects[o]
			  if deep is true then
			    repeat for each line k in the keys of gdObjects[o]
			      if k is not "@class" then put gdCopy(gdObjects[o][k], true) into gdObjects[o][k]
			    end repeat
			  end if
			  return o
			end gdCopy""");
		h("""
			-- an object's copy: its values, a new number (a sound's duplicate())
			function gdObjCopy x
			  global gdObjects, gdObjectCount
			  if x is empty or char 1 of x is not "@" then return x
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put gdObjects[x] into gdObjects[o]
			  return o
			end gdObjCopy""");
		h("""
			-- String.trim_prefix(a), trim_suffix(b)
			function gdTrimEnds s, pre, post
			  put the length of pre into n
			  if n > 0 and char 1 to n of s = pre then delete char 1 to n of s
			  put the length of post into n
			  if n > 0 and the length of s >= n then
			    put length(s) into e
			    put e - n + 1 into k
			    if char k to e of s = post then delete char k to e of s
			  end if
			  return s
			end gdTrimEnds""");
		h("""
			function gdClear c
			  global gdObjects
			  if c is an array or gdObjects[c]["@class"] is not "Dict" then return empty
			  put empty into gdObjects[c]
			  put "Dict" into gdObjects[c]["@class"]
			  return c
			end gdClear""");
		h("""
			function gdAt x, i
			  global gdObjects
			  if x is an array then return x[i]
			  if gdObjects[x]["@class"] is not empty then return gdObjects[x][i]
			  if i is a number then return char i + 1 of x
			  return empty
			end gdAt""");
		h("""
			function gdArrItems
			  put param(1) into r
			  repeat with i = 2 to the paramCount
			    put "," & param(i) after r
			  end repeat
			  return r
			end gdArrItems""");
		h("""
			function gdIn v, c
			  global gdObjects
			  if c is not an array then
			    if gdObjects[c]["@class"] is "Dict" then return v is not "@class" and v is among the lines of the keys of gdObjects[c]
			    if c is empty then return false
			    return c contains v
			  end if
			  put the keys of c into ks
			  if 0 is among the lines of ks then
			    repeat with i = 0 to the number of elements of c - 1
			      if c[i] = v then return true
			    end repeat
			    return false
			  end if
			  return v is among the lines of ks
			end gdIn""");
		h("""
			function gdHas a, k
			  global gdObjects
			  if a is not an array then
			    if gdObjects[a]["@class"] is "Dict" then return k is not "@class" and k is among the lines of the keys of gdObjects[a]
			    return false
			  end if
			  return k is among the lines of the keys of a
			end gdHas""");
		h("""
			function gdHasAll a, ks
			  repeat with i = 0 to gdLen(ks) - 1
			    if not gdHas(a, ks[i]) then return false
			  end repeat
			  return true
			end gdHasAll""");
		h("""
			-- v in a list of numbers written out ("0,7,10"): as gdIn, element by element with =
			function gdInNums v, l
			  if v is not a number then return false
			  repeat for each item e in l
			    if v = e then return true
			  end repeat
			  return false
			end gdInNums""");
		h("""
			-- a Dictionary's get(k, default): an element there that is not empty read where it is; a key not there, the default;
			-- anything else as gdGet
			function gdDGet a, k, d
			  global gdObjects
			  put gdObjects[a][k] into v
			  if v is not empty and k is not "@class" then return v
			  if gdObjects[a]["@class"] is "Dict" then
			    if k is "@class" or k is not among the lines of the keys of gdObjects[a] then return d
			    return v
			  end if
			  return gdGet(a, k, d)
			end gdDGet""");
		h("""
			function gdGet a, k, d
			  global gdObjects
			  if not gdHas(a, k) then return d
			  if a is an array then return a[k]
			  return gdObjects[a][k]
			end gdGet""");
		h("""
			function gdFind a, v, s
			  if s is empty then put 0 into s
			  repeat with i = s to gdLen(a) - 1
			    if a[i] = v then return i
			  end repeat
			  return -1
			end gdFind""");
		h("""
			function gdCount a, v
			  put 0 into n
			  repeat with i = 0 to gdLen(a) - 1
			    if a[i] = v then add 1 to n
			  end repeat
			  return n
			end gdCount""");
		h("""
			function gdRemoveAt a, i
			  put gdLen(a) into n
			  if i < 0 then add n to i
			  put empty into r
			  put 0 into j
			  repeat with k = 0 to n - 1
			    if k <> i then
			      put a[k] into r[j]
			      add 1 to j
			    end if
			  end repeat
			  return r
			end gdRemoveAt""");
		h("""
			function gdErase a, v
			  if a is not an array then return gdDictErase(a, v)
			  if not (0 is among the lines of the keys of a) then return gdDictErase(a, v)
			  put gdFind(a, v) into i
			  if i < 0 then return a
			  return gdRemoveAt(a, i)
			end gdErase""");
		h("""
			function gdDictErase d, k
			  global gdObjects
			  if d is not an array then
			    -- (a dictionary of the game: changed where it is, its number stays)
			    if gdObjects[d]["@class"] is not "Dict" then return d
			    put gdObjects[d] into a
			    put empty into gdObjects[d]
			    repeat for each line x in the keys of a
			      if x is not k then put a[x] into gdObjects[d][x]
			    end repeat
			    return d
			  end if
			  put empty into r
			  repeat for each line x in the keys of d
			    if x is not k then put d[x] into r[x]
			  end repeat
			  return r
			end gdDictErase""");
		h("""
			function gdInsert a, i, v
			  put gdLen(a) into n
			  if i < 0 then add n to i
			  put empty into r
			  put 0 into j
			  repeat with k = 0 to n
			    if k = i then
			      put v into r[j]
			      add 1 to j
			    end if
			    if k < n then
			      put a[k] into r[j]
			      add 1 to j
			    end if
			  end repeat
			  return r
			end gdInsert""");
		h("""
			function gdConcat a, b
			  put a into r
			  put gdLen(a) into n
			  repeat with i = 0 to gdLen(b) - 1
			    put b[i] into r[n + i]
			  end repeat
			  return r
			end gdConcat""");
		h("""
			-- a & b (how 1), a | b (2), a ^ b (3) of two whole numbers from 0, 32 bits
			function gdBits a, b, how
			  put round(a) into a
			  put round(b) into b
			  put 0 into r
			  put 1 into v
			  repeat 32 times
			    if a <= 0 and b <= 0 then exit repeat
			    put a mod 2 into x
			    put b mod 2 into y
			    put x * y into z
			    if how is 2 then put max(x, y) into z
			    if how is 3 then put (x + y) mod 2 into z
			    add z * v to r
			    put a div 2 into a
			    put b div 2 into b
			    put v * 2 into v
			  end repeat
			  return r
			end gdBits""");
		h("""
			-- Array.sort_custom(c): c(a, b) true when a goes before b; a merge sort, the ones c keeps in place keep their order
			function gdSortCustom a, c
			  put gdLen(a) into n
			  put 1 into w
			  repeat while w < n
			    put empty into r
			    put 0 into k
			    put 0 into lo
			    repeat while lo < n
			      put lo into i
			      put min(lo + w, n) into m
			      put m into j
			      put min(lo + 2 * w, n) into e
			      repeat while i < m or j < e
			        if j >= e then
			          put a[i] into r[k]
			          add 1 to i
			        else if i >= m then
			          put a[j] into r[k]
			          add 1 to j
			        else if gdCall(c, a[j], a[i]) is true then
			          put a[j] into r[k]
			          add 1 to j
			        else
			          put a[i] into r[k]
			          add 1 to i
			        end if
			        add 1 to k
			      end repeat
			      add 2 * w to lo
			    end repeat
			    put r into a
			    put 2 * w into w
			  end repeat
			  return a
			end gdSortCustom""");
		h("""
			function gdSlice a, s, e
			  put gdLen(a) into n
			  if e is empty or e > n then put n into e
			  if s < 0 then add n to s
			  if e < 0 then add n to e
			  put empty into r
			  repeat with i = s to e - 1
			    put a[i] into r[i - s]
			  end repeat
			  return r
			end gdSlice""");
		h("""
			function gdDictKeys d
			  global gdObjects
			  put empty into r
			  if d is not an array then
			    if gdObjects[d]["@class"] is not "Dict" then return r
			    put gdObjects[d] into d
			  end if
			  put 0 into n
			  repeat for each line k in the keys of d
			    if k is "@class" then next repeat
			    put k into r[n]
			    add 1 to n
			  end repeat
			  return r
			end gdDictKeys""");
		h("""
			function gdValues d
			  global gdObjects
			  put empty into r
			  if d is not an array then
			    if gdObjects[d]["@class"] is not "Dict" then return r
			    put gdObjects[d] into d
			  end if
			  put 0 into n
			  repeat for each line k in the keys of d
			    if k is "@class" then next repeat
			    put d[k] into r[n]
			    add 1 to n
			  end repeat
			  return r
			end gdValues""");
		h("""
			-- What a for goes through: a list's elements, a dictionary's keys, a number's 0 to n - 1, a text's characters
			function gdItems x
			  global gdObjects
			  if x is not an array and gdObjects[x]["@class"] is "Dict" then return gdDictKeys(x)
			  if x is an array then
			    if 0 is among the lines of the keys of x then return x
			    return gdDictKeys(x)
			  end if
			  if x is a number then return gdRange(x)
			  put empty into r
			  repeat with i = 1 to length(x)
			    put char i of x into r[i - 1]
			  end repeat
			  return r
			end gdItems""".replaceFirst("-- [^\n]*\n", ""));
		h("""
			function gdMerge a, b, over
			  global gdObjects
			  if b is not an array then
			    if gdObjects[b]["@class"] is not "Dict" then return a
			    put gdObjects[b] into b
			  end if
			  if a is not an array and gdObjects[a]["@class"] is "Dict" then
			    repeat for each line k in the keys of b
			      if k is not "@class" and (over is true or not gdHas(a, k)) then put b[k] into gdObjects[a][k]
			    end repeat
			    return a
			  end if
			  repeat for each line k in the keys of b
			    if k is not "@class" and (over is true or not gdHas(a, k)) then put b[k] into a[k]
			  end repeat
			  return a
			end gdMerge""");
		h("""
			function gdRange a, b, s
			  if b is empty then
			    put a into b
			    put 0 into a
			  end if
			  if s is empty then put 1 into s
			  put empty into r
			  put 0 into n
			  put a into i
			  repeat while (s > 0 and i < b) or (s < 0 and i > b)
			    put i into r[n]
			    add 1 to n
			    add s to i
			  end repeat
			  return r
			end gdRange""");
		h("""
			function gdBack a
			  return a[gdLen(a) - 1]
			end gdBack""");
		h("""
			function gdPick a
			  if gdLen(a) = 0 then return empty
			  return a[random(gdLen(a)) - 1]
			end gdPick""");
		h("""
			function gdShuffle a
			  repeat with i = gdLen(a) - 1 down to 1
			    put random(i + 1) - 1 into j
			    put a[i] into t
			    put a[j] into a[i]
			    put t into a[j]
			  end repeat
			  return a
			end gdShuffle""");
		h("""
			function gdSort a
			  put gdLen(a) into n
			  repeat with i = 1 to n - 1
			    put a[i] into v
			    put i - 1 into j
			    repeat while j >= 0
			      if not (v < a[j]) then exit repeat
			      put a[j] into a[j + 1]
			      subtract 1 from j
			    end repeat
			    put v into a[j + 1]
			  end repeat
			  return a
			end gdSort""");
		h("""
			function gdReverse a
			  put gdLen(a) into n
			  put empty into r
			  repeat with i = 0 to n - 1
			    put a[n - 1 - i] into r[i]
			  end repeat
			  return r
			end gdReverse""");
		h("""
			function gdResize a, n
			  -- (the elements kept, then the new ones empty: reading an element of empty is slow)
			  put empty into r
			  put gdLen(a) into m
			  if m > n then put n into m
			  repeat with i = 0 to m - 1
			    put a[i] into r[i]
			  end repeat
			  repeat with i = m to n - 1
			    put empty into r[i]
			  end repeat
			  return r
			end gdResize""");
		h("""
			function gdFill a, v
			  repeat with i = 0 to gdLen(a) - 1
			    put v into a[i]
			  end repeat
			  return a
			end gdFill""");
		h("""
			function gdArrMax a
			  put a[0] into m
			  repeat with i = 1 to gdLen(a) - 1
			    if a[i] > m then put a[i] into m
			  end repeat
			  return m
			end gdArrMax""");
		h("""
			function gdArrMin a
			  put a[0] into m
			  repeat with i = 1 to gdLen(a) - 1
			    if a[i] < m then put a[i] into m
			  end repeat
			  return m
			end gdArrMin""");
		h("""
			function gdSame a, b
			  return gdStr(a) is gdStr(b)
			end gdSame""");
		// ---- texts
		h("""
			function gdJoin a, sep
			  put empty into r
			  repeat with i = 0 to gdLen(a) - 1
			    if i > 0 then put sep after r
			    put gdStr(a[i]) after r
			  end repeat
			  return r
			end gdJoin""");
		h("""
			-- String.get_slice(sep, i): the i-th piece (from 0) between the separators, empty past the last
			function gdGetSlice s, sep, i
			  put gdSplit(s, sep) into r
			  if i < 0 or i >= gdLen(r) then return empty
			  return r[i]
			end gdGetSlice""");
		h("""
			function gdSplit s, sep
			  put empty into r
			  put 0 into n
			  if sep is empty then
			    repeat with i = 1 to length(s)
			      put char i of s into r[i - 1]
			    end repeat
			    return r
			  end if
			  repeat
			    put offset(sep, s) into p
			    if p = 0 then exit repeat
			    put char 1 to p - 1 of s into r[n]
			    add 1 to n
			    delete char 1 to p + length(sep) - 1 of s
			  end repeat
			  put s into r[n]
			  return r
			end gdSplit""");
		h("""
			function gdReplace s, a, b
			  if a is empty then return s
			  put empty into r
			  repeat
			    put offset(a, s) into p
			    if p = 0 then exit repeat
			    put char 1 to p - 1 of s & b after r
			    delete char 1 to p + length(a) - 1 of s
			  end repeat
			  return r & s
			end gdReplace""");
		h("""
			function gdStrip s
			  put space & tab & return & numToChar(10) into w
			  repeat while s is not empty
			    if not (w contains char 1 of s) then exit repeat
			    delete char 1 of s
			  end repeat
			  repeat while s is not empty
			    if not (w contains last char of s) then exit repeat
			    delete last char of s
			  end repeat
			  return s
			end gdStrip""");
		h("""
			function gdSubstr s, f, n
			  if n is empty or n < 0 then return char f + 1 to length(s) of s
			  return char f + 1 to f + n of s
			end gdSubstr""");
		h("""
			function gdRight s, n
			  if n >= length(s) then return s
			  return char length(s) - n + 1 to length(s) of s
			end gdRight""");
		h("""
			function gdPadZeros s, n
			  put offset(".", s) into p
			  if p = 0 then put length(s) + 1 into p
			  put empty into z
			  if char 1 of s is "-" then
			    delete char 1 of s
			    put "-" into z
			    subtract 1 from p
			  end if
			  repeat while p - 1 < n
			    put "0" before s
			    add 1 to p
			  end repeat
			  return z & s
			end gdPadZeros""");
		h("""
			function gdPad s, n, ch, left
			  if ch is empty then put space into ch
			  repeat while length(s) < n
			    if left then put ch before s
			    else put ch after s
			  end repeat
			  return s
			end gdPad""");
		h("""
			function gdRepeat s, n
			  put empty into r
			  repeat with i = 1 to n
			    put s after r
			  end repeat
			  return r
			end gdRepeat""");
		h("""
			function gdCountText s, t
			  put 0 into n
			  if t is empty then return 0
			  repeat
			    put offset(t, s) into p
			    if p = 0 then return n
			    add 1 to n
			    delete char 1 to p + length(t) - 1 of s
			  end repeat
			end gdCountText""");
		h("""
			function gdCapitalize s
			  put gdReplace(s, "_", " ") into s
			  put empty into r
			  repeat with i = 1 to the number of words of s
			    if i > 1 then put space after r
			    put word i of s into w
			    put toUpper(char 1 of w) & char 2 to length(w) of w after r
			  end repeat
			  return r
			end gdCapitalize""");
		h("""
			-- Godot's "…" % values when the format is not written in the script
			function gdFormat f
			  put empty into r
			  put 2 into a
			  put 1 into i
			  repeat while i <= length(f)
			    put char i of f into ch
			    add 1 to i
			    if ch is not "%" then
			      put ch after r
			      next repeat
			    end if
			    put "%" into spec
			    repeat while i <= length(f)
			      if not ("-+0 .123456789" contains char i of f) then exit repeat
			      put char i of f after spec
			      add 1 to i
			    end repeat
			    put char i of f into t
			    add 1 to i
			    if t is "%" then
			      put "%" after r
			    else if t is "s" or t is "v" then
			      put gdStr(param(a)) after r
			      add 1 to a
			    else if t is "d" or t is "i" then
			      put format(spec & "d", trunc(param(a))) after r
			      add 1 to a
			    else
			      put format(spec & t, param(a)) after r
			      add 1 to a
			    end if
			  end repeat
			  return r
			end gdFormat""".replaceFirst("-- [^\n]*\n", ""));
		h("""
			-- x % y of a value not known: a text formatted with y (an array: its elements), a number's remainder
			function gdPercent x, y
			  if x is a number and y is a number then return x mod y
			  if y is not an array then return gdFormat(x, y)
			  put the number of elements of y into n
			  if n is 2 then return gdFormat(x, y[0], y[1])
			  if n is 3 then return gdFormat(x, y[0], y[1], y[2])
			  if n >= 4 then return gdFormat(x, y[0], y[1], y[2], y[3])
			  return gdFormat(x, y[0])
			end gdPercent""");
		// ---- numbers
		h("""
			function gdInt x
			  if x is "true" then return 1
			  if x is "false" or x is empty then return 0
			  if x is not a number then return 0
			  return trunc(x)
			end gdInt""");
		h("""
			function gdNum x
			  if x is "true" then return 1
			  if x is "false" or x is empty then return 0
			  if x is not a number then return 0
			  return x
			end gdNum""");
		h("""
			function gdRound x
			  if x < 0 then return -trunc(-x + 0.5)
			  return trunc(x + 0.5)
			end gdRound""");
		h("""
			function gdFloor x
			  put trunc(x) into t
			  if t > x then subtract 1 from t
			  return t
			end gdFloor""");
		h("""
			function gdCeil x
			  put trunc(x) into t
			  if t < x then add 1 to t
			  return t
			end gdCeil""");
		h("""
			function gdSign x
			  if x > 0 then return 1
			  if x < 0 then return -1
			  return 0
			end gdSign""");
		h("""
			function gdClamp x, a, b
			  if x < a then return a
			  if x > b then return b
			  return x
			end gdClamp""");
		h("""
			function gdPosmod a, b
			  put a mod b into r
			  if r <> 0 and (r < 0) <> (b < 0) then add b to r
			  return r
			end gdPosmod""");
		h("""
			function gdWrap v, lo, hi
			  put hi - lo into r
			  if r = 0 then return lo
			  return lo + gdPosmod(v - lo, r)
			end gdWrap""");
		h("""
			function gdMoveToward a, b, d
			  if abs(b - a) <= d then return b
			  if b > a then return a + d
			  return a - d
			end gdMoveToward""");
		h("""
			function gdSnapped x, s
			  if s = 0 then return x
			  return gdFloor(x / s + 0.5) * s
			end gdSnapped""");
		h("""
			function gdSmooth a, b, x
			  if b = a then return 0
			  put gdClamp((x - a) / (b - a), 0, 1) into t
			  return t * t * (3 - 2 * t)
			end gdSmooth""");
		h("""
			function gdRandi a, b
			  if b < a then return a
			  return random(b - a + 1) + a - 1
			end gdRandi""");
		h("""
			function gdRandf a, b
			  put (random(1000001) - 1) / 1000000 into t
			  if a is empty then return t
			  return a + (b - a) * t
			end gdRandf""");
		// ---- vectors ("x,y") and rectangles ("x,y,w,h")
		h("""
			-- Godot's atan2(y, x): the angle of the point x,y (HyperZebraTalk's atan takes one number)
			function gdAtan2 y, x
			  if x > 0 then return atan(y / x)
			  if x < 0 and y >= 0 then return atan(y / x) + pi
			  if x < 0 then return atan(y / x) - pi
			  if y > 0 then return pi / 2
			  if y < 0 then return -pi / 2
			  return 0
			end gdAtan2""");
		h("""
			function gdVAdd a, b
			  return ((item 1 of a) + (item 1 of b)) & "," & ((item 2 of a) + (item 2 of b))
			end gdVAdd""");
		// ---- sounds (GODOT-NODES-SPEC-ja.md §2.3): a player and a sound are values in gdObjects; play plays the sound's
		// bytes made into a WAV (HyperZebraTalk's play takes sound data in a variable) or the stack sound a file became
		h("""
			function gdAudioNew c
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put c into gdObjects[o]["@class"]
			  if c is "AudioStreamPlayer" then
			    put 0 into gdObjects[o]["volume_db"]
			    put 1 into gdObjects[o]["pitch_scale"]
			  else
			    put 0 into gdObjects[o]["format"]
			    put 44100 into gdObjects[o]["mix_rate"]
			    put 0 into gdObjects[o]["loop_mode"]
			    put false into gdObjects[o]["stereo"]
			  end if
			  return o
			end gdAudioNew""");
		h("""
			-- a material (GODOT-NODES-SPEC-ja.md §9.3): its values and its shader's parameters ("p:" and the name) in gdObjects
			function gdMatNew c
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put c into gdObjects[o]["@class"]
			  return o
			end gdMatNew""");
		h("""
			-- a sound file the import made a stack sound: its name is the file's without the extension
			function gdAudioFile p
			  global gdObjects
			  put gdAudioNew("AudioStreamWAV") into s
			  put the itemDelimiter into d
			  set the itemDelimiter to "/"
			  put the last item of p into n
			  set the itemDelimiter to "."
			  if the number of items of n > 1 then delete the last item of n
			  set the itemDelimiter to d
			  put n into gdObjects[s]["sound"]
			  -- (one Godot's import of it makes loop: the import lists them)
			  if n is among the lines of the gdSoundLoops of this stack then put 1 into gdObjects[s]["loop_mode"]
			  return s
			end gdAudioFile""");
		h("""
			-- a PackedByteArray put in a sound: the text of its bytes
			function gdBytes d
			  if d is an array then return binaryEncode("C*", d)
			  return d
			end gdBytes""");
		h("""
			-- what play takes for a sound: the stack sound's name, or its bytes as a WAV file's
			function gdAudioData s
			  global gdObjects
			  if gdObjects[s]["sound"] is not empty then return gdObjects[s]["sound"]
			  put gdBytes(gdObjects[s]["data"]) into b
			  put gdObjects[s]["mix_rate"] into r
			  put 1 into c
			  if gdObjects[s]["stereo"] is true then put 2 into c
			  if gdObjects[s]["format"] is 1 then
			    put 16 into z
			  else if gdObjects[s]["format"] is 0 then
			    -- (Godot's 8 bits are signed, a WAV's are not)
			    put 8 into z
			    put empty into u
			    repeat with i = 1 to the length of b
			      put numToByte((byteToNum(byte i of b) + 128) mod 256) after u
			    end repeat
			    put u into b
			  else
			    return empty
			  end if
			  put the length of b into n
			  return binaryEncode("a4ia4a4issiissa4i", "RIFF", 36 + n, "WAVE", "fmt ", 16, 1, c, r, r * c * z / 8, c * z / 8, z, "data", n) & b
			end gdAudioData""");
		h("""
			-- a player's play, on the sound channel of its bus: over the others there, a looping one in place of the one looping
			on gdAudioPlay p
			  global gdObjects, gdAudioLoop
			  put gdObjects[p]["stream"] into s
			  if s is empty then exit gdAudioPlay
			  put gdAudioLoudness(p) into v
			  put gdAudioBus(p) into b
			  put true into gdObjects[p]["@playing"]
			  put the milliseconds into gdObjects[p]["@t0"]
			  put v into gdObjects[p]["@loud"]
			  -- (moved to another bus while its sound loops: it stops on the one before)
			  put gdObjects[p]["@bus"] into was
			  if was is not empty and was is not b and gdAudioLoop[was] is p then
			    put empty into gdAudioLoop[was]
			    play stop looping on soundChannel was
			  end if
			  put b into gdObjects[p]["@bus"]
			  if gdObjects[s]["loop_mode"] > 0 then
			    if gdAudioLoop[b] is not empty and gdAudioLoop[b] is not p then put false into gdObjects[gdAudioLoop[b]]["@playing"]
			    put p into gdAudioLoop[b]
			    -- (from the start, also the sound looping there already; silent: it comes back when the volume does)
			    play stop looping on soundChannel b
			    if v < 1 then exit gdAudioPlay
			    put gdAudioData(s) into w
			    set the playLoudness to v
			    play w looping on soundChannel b
			  else
			    if v < 1 then exit gdAudioPlay
			    put gdAudioData(s) into w
			    if gdObjects[s]["sound"] is empty then put "data" into gdObjects[p]["@name"]
			    else put w into gdObjects[p]["@name"]
			    set the playLoudness to v
			    play w on soundChannel b
			  end if
			  set the playLoudness to 100
			end gdAudioPlay""");
		h("""
			-- volume_db as the playLoudness, 0-100
			function gdAudioLoudness p
			  global gdObjects
			  put gdObjects[p]["volume_db"] into db
			  if db is empty then put 0 into db
			  return min(100, round(100 * 10 ^ (db / 20)))
			end gdAudioLoudness""");
		h("""
			-- a player's volume_db changed: its looping sound stops when it goes silent and starts again when it comes back
			on gdAudioVolume p
			  global gdObjects, gdAudioLoop
			  if gdObjects[p]["@playing"] is not true then exit gdAudioVolume
			  if gdAudioLoop[gdObjects[p]["@bus"]] is not p then exit gdAudioVolume
			  put gdAudioLoudness(p) into v
			  if (v < 1) is not (gdObjects[p]["@loud"] < 1) then gdAudioPlay p
			end gdAudioVolume""");
		h("""
			on gdAudioStop p
			  global gdObjects, gdAudioLoop
			  put gdAudioPlaying(p) into was
			  put false into gdObjects[p]["@playing"]
			  if not was then exit gdAudioStop
			  put gdObjects[p]["@bus"] into b
			  if gdAudioLoop[b] is p then
			    put empty into gdAudioLoop[b]
			    play stop looping on soundChannel b
			  else if the playingSounds of soundChannel b is gdObjects[p]["@name"] then
			    -- (the only one there: the others on the channel would stop with it)
			    play stop on soundChannel b
			  end if
			end gdAudioStop""");
		h("""
			-- get_playback_position(): the seconds since play(), round its length when it loops; 0 when it is not playing
			function gdAudioPos p
			  global gdObjects
			  if not gdAudioPlaying(p) then return 0
			  put (the milliseconds - gdObjects[p]["@t0"]) / 1000 into t
			  put gdObjects[p]["stream"] into s
			  if gdObjects[s]["loop_mode"] > 0 then
			    put gdAudioLength(s) into n
			    if n > 0 then put t mod n into t
			  end if
			  return t
			end gdAudioPos""");
		h("""
			function gdAudioPlaying p
			  global gdObjects, gdAudioLoop
			  if gdObjects[p]["@playing"] is not true then return false
			  put gdObjects[p]["@bus"] into b
			  if gdAudioLoop[b] is p then return true
			  if gdObjects[p]["@name"] is empty then return false
			  return gdObjects[p]["@name"] is among the lines of the playingSounds of soundChannel b
			end gdAudioPlaying""");
		h("""
			-- the sound channel a player plays on: the bus its bus names, Master when there is none of that name
			function gdAudioBus p
			  global gdObjects, gdBus
			  put gdBusIndex(gdObjects[p]["bus"]) into i
			  return gdBus[max(0, i)]["name"]
			end gdAudioBus""");
		// ---- the buses (SOUND-MIXER-SPEC-ja.md §8): each a sound channel; gdBus[i] its name, db, amp, mute and send
		h("""
			-- the buses of Godot's Audio panel, as the import left them in the gdBuses of this stack
			on gdBusLoad
			  global gdBus, gdBusCount
			  put empty into gdBus
			  put 0 into gdBusCount
			  put the itemDelimiter into d
			  set the itemDelimiter to tab
			  repeat for each line l in the gdBuses of this stack
			    put item 1 of l into gdBus[gdBusCount]["name"]
			    put item 2 of l into gdBus[gdBusCount]["db"]
			    put item 3 of l into gdBus[gdBusCount]["amp"]
			    put item 4 of l into gdBus[gdBusCount]["mute"]
			    put item 5 of l into gdBus[gdBusCount]["send"]
			    add 1 to gdBusCount
			  end repeat
			  set the itemDelimiter to d
			  if gdBusCount > 0 then exit gdBusLoad
			  put "Master" into gdBus[0]["name"]
			  put 0 into gdBus[0]["db"]
			  put 0 into gdBus[0]["amp"]
			  put false into gdBus[0]["mute"]
			  put 1 into gdBusCount
			end gdBusLoad""");
		h("""
			function gdBusCounted
			  global gdBusCount
			  if gdBusCount is empty then gdBusLoad
			  return gdBusCount
			end gdBusCounted""");
		h("""
			-- AudioServer.get_bus_index: -1 for none
			function gdBusIndex n
			  global gdBus
			  repeat with i = 0 to gdBusCounted() - 1
			    if gdBus[i]["name"] is n then return i
			  end repeat
			  return -1
			end gdBusIndex""");
		h("""
			-- a bus's name, volume_db, mute, send; "linear": its volume as 0 to 1
			function gdBusGet i, k
			  global gdBus
			  if gdBusCounted() <= i or i < 0 then return empty
			  if k is "linear" then return 10 ^ (gdBus[i]["db"] / 20)
			  return gdBus[i][k]
			end gdBusGet""");
		h("""
			-- a bus's value set: the channels of it and of those that send to it as loud as they are now
			on gdBusSet i, k, v
			  global gdBus
			  if gdBusCounted() <= i or i < 0 then exit gdBusSet
			  if k is "linear" then
			    if v > 0.0001 then put 20 * ln(v) / ln(10) into v
			    else put -80 into v
			    put "db" into k
			  end if
			  put v into gdBus[i][k]
			  repeat with j = 0 to gdBusCounted() - 1
			    put 0 into db
			    put false into off
			    put j into at
			    repeat gdBusCounted()
			      add gdBus[at]["db"] + gdBus[at]["amp"] to db
			      if gdBus[at]["mute"] is true then put true into off
			      if at is 0 then exit repeat
			      put max(0, gdBusIndex(gdBus[at]["send"])) into at
			    end repeat
			    put gdBus[j]["name"] into n
			    set the volume of soundChannel n to min(100, 100 * 10 ^ (db / 20))
			    set the muted of soundChannel n to off
			  end repeat
			end gdBusSet""");
		h("""
			-- a sound's seconds (a stack sound's are not known here: 0)
			function gdAudioLength s
			  global gdObjects
			  if gdObjects[s]["sound"] is not empty then return 0
			  put 1 into c
			  if gdObjects[s]["stereo"] is true then put 2 into c
			  if gdObjects[s]["format"] is 1 then multiply c by 2
			  return gdLen(gdObjects[s]["data"]) / c / gdObjects[s]["mix_rate"]
			end gdAudioLength""");
		// (a ConfigFile's values: an array of "section/key", kept in the save data under the file's path)
		h("""
			function gdCfgLoad p
			  get the savedValue of p
			  if it is an array then return it
			  return empty
			end gdCfgLoad""");
		h("""
			function gdCfgErr c
			  if c is an array then return 0
			  return 7
			end gdCfgErr""");
		h("""
			on gdCfgSave p, c
			  if c is an array then set the savedValue of p to c
			  else set the savedValue of p to empty
			end gdCfgSave""");
		h("""
			function gdCfgGet c, s, k, d
			  if c is an array and (s & "/" & k) is among the lines of the keys of c then return c[s & "/" & k]
			  return d
			end gdCfgGet""");
		// (+ - * / of values whose type the conversion does not know: numbers, "x,y" vectors, arrays, texts)
		h("""
			function gdAdd a, b
			  if a is a number and b is a number then return a + b
			  if a is an array or b is an array then return gdConcat(a, b)
			  if item 3 of a is not empty or item 3 of b is not empty then return gdV3Add(a, b)
			  if a contains "," or b contains "," then return gdVAdd(a, b)
			  return a & b
			end gdAdd""");
		h("""
			function gdSub a, b
			  if a is a number and b is a number then return a - b
			  if item 3 of a is not empty or item 3 of b is not empty then return gdV3Sub(a, b)
			  return gdVSub(a, b)
			end gdSub""");
		h("""
			function gdMul a, b
			  if a is a number and b is a number then return a * b
			  if item 3 of a is not empty or item 3 of b is not empty then return gdV3Mul(a, b)
			  return gdVMul(a, b)
			end gdMul""");
		h("""
			function gdDiv a, b
			  if a is a number and b is a number then return a / b
			  if item 3 of a is not empty then return gdV3Div(a, b)
			  return gdVDiv(a, b)
			end gdDiv""");
		h("""
			function gdVSub a, b
			  return ((item 1 of a) - (item 1 of b)) & "," & ((item 2 of a) - (item 2 of b))
			end gdVSub""");
		h("""
			function gdVMul a, b
			  if a contains "," and b contains "," then return ((item 1 of a) * (item 1 of b)) & "," & ((item 2 of a) * (item 2 of b))
			  if a contains "," then return ((item 1 of a) * b) & "," & ((item 2 of a) * b)
			  return (a * (item 1 of b)) & "," & (a * (item 2 of b))
			end gdVMul""");
		h("""
			function gdVDiv a, b
			  if b contains "," then return ((item 1 of a) / (item 1 of b)) & "," & ((item 2 of a) / (item 2 of b))
			  return ((item 1 of a) / b) & "," & ((item 2 of a) / b)
			end gdVDiv""");
		h("""
			function gdVNeg a
			  return (0 - (item 1 of a)) & "," & (0 - (item 2 of a))
			end gdVNeg""");
		h("""
			-- -x of a value not known: a number, or each item of a vector
			function gdNeg a
			  if a is a number then return 0 - a
			  if not (a contains ",") then return 0 - a
			  put empty into r
			  repeat with i = 1 to the number of items of a
			    put 0 - (item i of a) into item i of r
			  end repeat
			  return r
			end gdNeg""");
		h("""
			function gdVLen a
			  return sqrt((item 1 of a) ^ 2 + (item 2 of a) ^ 2)
			end gdVLen""");
		h("""
			function gdVNorm a
			  put gdVLen(a) into n
			  if n = 0 then return "0,0"
			  return ((item 1 of a) / n) & "," & ((item 2 of a) / n)
			end gdVNorm""");
		h("""
			-- Vector2.limit_length(n): no longer than n
			function gdVLimit a, n
			  put gdVLen(a) into l
			  if l <= n or l = 0 then return a
			  return ((item 1 of a) * n / l) & "," & ((item 2 of a) * n / l)
			end gdVLimit""");
		h("""
			-- Vector2.move_toward(to, d): d nearer to, not past it
			function gdVToward a, b, d
			  put gdVSub(b, a) into v
			  put gdVLen(v) into l
			  if l <= d or l < 0.00001 then return b
			  return ((item 1 of a) + (item 1 of v) * d / l) & "," & ((item 2 of a) + (item 2 of v) * d / l)
			end gdVToward""");
		h("""
			function gdVDot a, b
			  return (item 1 of a) * (item 1 of b) + (item 2 of a) * (item 2 of b)
			end gdVDot""");
		h("""
			function gdVMap v, f
			  put item 1 of v into x
			  put item 2 of v into y
			  if f is "abs" then return abs(x) & "," & abs(y)
			  if f is "floor" then return gdFloor(x) & "," & gdFloor(y)
			  if f is "ceil" then return gdCeil(x) & "," & gdCeil(y)
			  if f is "sign" then return gdSign(x) & "," & gdSign(y)
			  return gdRound(x) & "," & gdRound(y)
			end gdVMap""");
		h("""
			function gdVLerp a, b, t
			  return ((item 1 of a) + ((item 1 of b) - (item 1 of a)) * t) & "," & ((item 2 of a) + ((item 2 of b) - (item 2 of a)) * t)
			end gdVLerp""");
		h("""
			function gdVRot v, a
			  put item 1 of v into x
			  put item 2 of v into y
			  return (x * cos(a) - y * sin(a)) & "," & (x * sin(a) + y * cos(a))
			end gdVRot""");
		h("""
			function gdVInt v
			  return trunc(item 1 of v) & "," & trunc(item 2 of v)
			end gdVInt""");
		h("""
			function gdVClamp v, lo, hi
			  return gdClamp(item 1 of v, item 1 of lo, item 1 of hi) & "," & gdClamp(item 2 of v, item 2 of lo, item 2 of hi)
			end gdVClamp""");
		h("""
			function gdRect x, y, w, h
			  return x & "," & y & "," & w & "," & h
			end gdRect""");
		h("""
			function gdRectPos r
			  return (item 1 of r) & "," & (item 2 of r)
			end gdRectPos""");
		h("""
			function gdRectSize r
			  return (item 3 of r) & "," & (item 4 of r)
			end gdRectSize""");
		h("""
			function gdRectEnd r
			  return ((item 1 of r) + (item 3 of r)) & "," & ((item 2 of r) + (item 4 of r))
			end gdRectEnd""");
		h("""
			function gdRectCenter r
			  return ((item 1 of r) + (item 3 of r) / 2) & "," & ((item 2 of r) + (item 4 of r) / 2)
			end gdRectCenter""");
		h("""
			-- a Rect2i's centre: its position and half its size in whole numbers
			function gdRectCenterI r
			  return ((item 1 of r) + (item 3 of r) div 2) & "," & ((item 2 of r) + (item 4 of r) div 2)
			end gdRectCenterI""");
		h("""
			function gdRectGrow r, d
			  return ((item 1 of r) - d) & "," & ((item 2 of r) - d) & "," & ((item 3 of r) + 2 * d) & "," & ((item 4 of r) + 2 * d)
			end gdRectGrow""");
		h("""
			-- Whether a value is so many numbers (x is Vector2, x is Color…)
			function gdIsNums x, n
			  if x is an array or x is empty then return false
			  if the number of items of x is not n then return false
			  repeat for each item i in x
			    if i is not a number then return false
			  end repeat
			  return true
			end gdIsNums""");
		h("""
			-- Rect2.grow_individual(left, top, right, bottom)
			function gdRectGrowSides r, l, t, rr, b
			  return ((item 1 of r) - l) & "," & ((item 2 of r) - t) & "," & ((item 3 of r) + l + rr) & "," & ((item 4 of r) + t + b)
			end gdRectGrowSides""");
		h("""
			-- Geometry2D.get_closest_point_to_segment(p, a, b)
			function gdClosestOnSegment p, a, b
			  put item 1 of b - item 1 of a into dx
			  put item 2 of b - item 2 of a into dy
			  put dx * dx + dy * dy into l
			  if l <= 0 then return a
			  put ((item 1 of p - item 1 of a) * dx + (item 2 of p - item 2 of a) * dy) / l into k
			  put max(0, min(1, k)) into k
			  return (item 1 of a + dx * k) & "," & (item 2 of a + dy * k)
			end gdClosestOnSegment""");
		h("""
			function gdRectMeets a, b
			  if (item 1 of a) + (item 3 of a) <= (item 1 of b) then return false
			  if (item 1 of b) + (item 3 of b) <= (item 1 of a) then return false
			  if (item 2 of a) + (item 4 of a) <= (item 2 of b) then return false
			  if (item 2 of b) + (item 4 of b) <= (item 2 of a) then return false
			  return true
			end gdRectMeets""");
		h("""
			function gdHasPoint r, p
			  put item 1 of p into x
			  put item 2 of p into y
			  if x < (item 1 of r) or y < (item 2 of r) then return false
			  if x >= (item 1 of r) + (item 3 of r) then return false
			  if y >= (item 2 of r) + (item 4 of r) then return false
			  return true
			end gdHasPoint""");
		// ---- the game's objects
		h("""
			function gdNew c
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into id
			  put c into gdObjects[id]["@class"]
			  return id
			end gdNew""".replace("into id\n", "into o\n").replace("gdObjects[id]", "gdObjects[o]").replace("return id", "return o"));
		h("""
			function gdClassOf x
			  global gdObjects
			  if x is an array then return empty
			  if char 1 of x is not "@" then return empty
			  if gdObjects[x]["@script"] is not empty then return gdObjects[x]["@script"]
			  return gdObjects[x]["@class"]
			end gdClassOf""");
		h("""
			function gdIsA x, c
			  return gdClassOf(x) is c
			end gdIsA""");
		h("""
			function gdProp x, k
			  global gdObjects
			  if x is an array then return x[k]
			  if char 1 of x is "@" then return gdObjects[x][k]
			  -- (a vector or a rectangle in a value whose type is not known: choice.cell.x)
			  -- (a 3D basis, 9 numbers, its columns x, y, z one after another; a transform, 12: its basis and origin)
			  if (k is "x" or k is "y" or k is "z") and the number of items of x >= 9 then
			    put offset(k, "xyz") * 3 into c
			    return item c - 2 to c of x
			  end if
			  if k is "basis" and the number of items of x is 12 then return item 1 to 9 of x
			  if k is "origin" and the number of items of x is 12 then return item 10 to 12 of x
			  if (k is "x" or k is "y" or k is "z") and x contains "," then return item offset(k, "xyz") of x
			  return empty
			end gdProp""");
		// ---- input
		h("""
			function gdActHeld a
			  repeat for each item k in gdActionKeys(a)
			    if char 1 to 5 of k is "mouse" then
			      if the mouse is down and gdMouseFor(k) then
			        return true
			      end if
			    else if keyHeld(k) then
			      return true
			    end if
			  end repeat
			  return false
			end gdActHeld""");
		h("""
			function gdActPressed a
			  repeat for each item k in gdActionKeys(a)
			    if char 1 to 5 of k is "mouse" then
			      if gdMouseEdge(true) and gdMouseFor(k) then
			        return true
			      end if
			    else if keyPressed(k) then
			      return true
			    end if
			  end repeat
			  return false
			end gdActPressed""");
		h("""
			function gdActReleased a
			  repeat for each item k in gdActionKeys(a)
			    if char 1 to 5 of k is "mouse" then
			      if gdMouseEdge(false) and gdMouseFor(k) then
			        return true
			      end if
			    else if keyReleased(k) then
			      return true
			    end if
			  end repeat
			  return false
			end gdActReleased""");
		h("""
			-- Whether the button down is the one an action names: "mouse" the left one, "mouse2" the right one
			function gdMouseFor k
			  if k is "mouse2" then return gdMouseButton() = 2
			  return gdMouseButton() = 1
			end gdMouseFor""");
		h("""
			-- The mouse button gone down (or up) since the step before (an action given the mouse: InputMap.action_add_event)
			function gdMouseEdge down
			  global gdMouseWas, gdMouseCur, gdMouseAt
			  if gdMouseAt is not the frameCount then
			    put gdMouseCur is true into gdMouseWas
			    put the mouse is down into gdMouseCur
			    put the frameCount into gdMouseAt
			  end if
			  if down then return gdMouseCur and not gdMouseWas
			  return gdMouseWas and not gdMouseCur
			end gdMouseEdge""");
		h("""
			-- An action made as the game runs (InputMap.add_action, action_add_event): its keys (and "mouse") from then on
			function gdImHas a
			  global gdImSet
			  return gdImSet[a] is true or gdActionKeys(a) is not empty
			end gdImHas""");
		h("""
			on gdImAdd a
			  global gdImSet, gdImKeys
			  if gdImSet[a] is not true then put gdActionKeys(a) into gdImKeys[a]
			  put true into gdImSet[a]
			end gdImAdd""");
		h("""
			on gdImErase a
			  global gdImSet, gdImKeys
			  put true into gdImSet[a]
			  put empty into gdImKeys[a]
			end gdImErase""");
		h("""
			on gdImEvent a, ev
			  global gdImSet, gdImKeys, gdObjects
			  if gdImSet[a] is not true then gdImAdd a
			  put gdObjects[ev]["@class"] into c
			  if c is "InputEventKey" then
			    put gdObjects[ev]["physical_keycode"] into code
			    if code is empty or code is 0 then put gdObjects[ev]["keycode"] into code
			    put gdKeyName(code) into k
			  else if c is "InputEventMouseButton" and (gdObjects[ev]["button_index"] is 1 or gdObjects[ev]["button_index"] is empty) then
			    put "mouse" into k
			  else
			    exit gdImEvent
			  end if
			  if k is empty or k is among the items of gdImKeys[a] then exit gdImEvent
			  if gdImKeys[a] is empty then put k into gdImKeys[a]
			  else put "," & k after gdImKeys[a]
			end gdImEvent""");
		h("""
			function gdEventAction e, a, down
			  if e["pressed"] is not down then return false
			  if e["kind"] is "mousebutton" then
			    if e["button_index"] is 2 then return "mouse2" is among the items of gdActionKeys(a)
			    return "mouse" is among the items of gdActionKeys(a)
			  end if
			  if e["kind"] is not "key" then return false
			  return e["key"] is among the items of gdActionKeys(a)
			end gdEventAction""");
		h("""
			function gdAxis neg, pos
			  put 0 into v
			  if gdActHeld(pos) then add 1 to v
			  if gdActHeld(neg) then subtract 1 from v
			  return v
			end gdAxis""");
		h("""
			function gdAxes l, r, u, d
			  return gdAxis(l, r) & "," & gdAxis(u, d)
			end gdAxes""");
		// ---- the cards' parts: a node's key bound to a field or a button of the card shown
		h("""
			on gdEnter
			  global gdParts, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawSTex, gdDrawTObj, gdDrawTKey, gdDrawTPool, gdDrawWanted, gdDrawMeasure, gdDrawNext
			  global gdDrawOwner, gdDrawPools, gdDrawOf
			  put empty into gdParts
			  put 0 into gdDrawNext
			  put empty into gdDrawOwner
			  put empty into gdDrawPools
			  put empty into gdDrawOf
			  -- (what _draw spawned went with the card left: drawn afresh)
			  put empty into gdDrawSObj
			  put empty into gdDrawSKey
			  put empty into gdDrawSTex
			  put 0 into gdDrawSPool
			  put empty into gdDrawTObj
			  put empty into gdDrawTKey
			  put 0 into gdDrawTPool
			  put empty into gdDrawMeasure
			  put true into gdDrawWanted
			end gdEnter""");
		// ---- what _draw draws (GODOT-NODES-SPEC-ja.md §2.2): the nth shape drawn is the nth spawned shape, the nth text the nth
		// spawned field (the texts over the shapes); a thing is changed only when what is drawn there changed
		h("""
			on gdRedraw
			  global gdDrawWanted
			  put true into gdDrawWanted
			end gdRedraw""");
		h("""
			-- The pool of what node o draws (each node's own: its parts go in the drawing order, GODOT-NODES-SPEC-ja.md §7.2)
			on gdDrawUse o
			  global gdDrawOwner, gdDrawPools, gdDrawOf, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawSTex, gdDrawTObj, gdDrawTKey, gdDrawTPool, gdDrawTArg, gdDrawTText
			  if o is empty then put "-" into o
			  if o is not gdDrawOwner then
			    if gdDrawOwner is not empty then
			      put gdDrawSObj into gdDrawPools[gdDrawOwner]["SObj"]
			      put gdDrawSKey into gdDrawPools[gdDrawOwner]["SKey"]
			      put gdDrawSTex into gdDrawPools[gdDrawOwner]["STex"]
			      put gdDrawSPool into gdDrawPools[gdDrawOwner]["SPool"]
			      put gdDrawTObj into gdDrawPools[gdDrawOwner]["TObj"]
			      put gdDrawTKey into gdDrawPools[gdDrawOwner]["TKey"]
			      put gdDrawTPool into gdDrawPools[gdDrawOwner]["TPool"]
			      put gdDrawTArg into gdDrawPools[gdDrawOwner]["TArg"]
			      put gdDrawTText into gdDrawPools[gdDrawOwner]["TText"]
			    end if
			    put o into gdDrawOwner
			    put true into gdDrawOf[o]
			    put gdDrawPools[o]["SObj"] into gdDrawSObj
			    put gdDrawPools[o]["SKey"] into gdDrawSKey
			    put gdDrawPools[o]["STex"] into gdDrawSTex
			    put gdDrawPools[o]["SPool"] + 0 into gdDrawSPool
			    put gdDrawPools[o]["TObj"] into gdDrawTObj
			    put gdDrawPools[o]["TKey"] into gdDrawTKey
			    put gdDrawPools[o]["TPool"] + 0 into gdDrawTPool
			    put gdDrawPools[o]["TArg"] into gdDrawTArg
			    put gdDrawPools[o]["TText"] into gdDrawTText
			  end if
			  gdDrawBegin
			  -- (a node made here draws where it is: its place, scale and turn, GODOT-NODES-SPEC-ja.md §9.1)
			  if char 1 of o is "@" then gdDrawPlace gdNXfV(o) else gdDrawPlace gdCamXf(o)
			end gdDrawUse""");
		h("""
			on gdDrawPlace m
			  global gdDrawXf, gdDrawM
			  if m is "1,0,0,1,0,0" then put empty into m
			  put m into gdDrawXf
			  put m into gdDrawM
			end gdDrawPlace""");
		h("""
			-- draw_set_transform(position, rotation, scale): what is drawn next is placed so in the node
			on gdDrawSetXf pos, r, sc
			  global gdDrawXf, gdDrawM
			  if the paramCount < 2 then put 0 into r
			  if the paramCount < 3 then put "1,1" into sc
			  put cos(r) into cr
			  put sin(r) into sr
			  put cr * item 1 of sc & "," & sr * item 1 of sc & "," & -sr * item 2 of sc & "," & cr * item 2 of sc & "," & item 1 of pos & "," & item 2 of pos into q
			  if gdDrawXf is empty then put q into gdDrawM else put gdXfMul(gdDrawXf, q) into gdDrawM
			  if gdDrawM is "1,0,0,1,0,0" then put empty into gdDrawM
			end gdDrawSetXf""");
		h("""
			-- A point drawn, placed
			function gdDrawPt m, x, y
			  return (item 1 of m * x + item 3 of m * y + item 5 of m) & "," & (item 2 of m * x + item 4 of m * y + item 6 of m)
			end gdDrawPt""");
		h("""
			-- Node o was freed or left the tree: what it drew goes
			on gdDrawDrop o
			  global gdDrawOwner, gdDrawPools, gdDrawOf, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawSTex, gdDrawTObj, gdDrawTKey, gdDrawTPool
			  if gdDrawOf[o] is not true then exit gdDrawDrop
			  if gdDrawOwner is o then
			    put gdDrawSObj into so
			    put gdDrawSPool + 0 into sn
			    put gdDrawTObj into tob
			    put gdDrawTPool + 0 into tn
			    put empty into gdDrawSObj
			    put empty into gdDrawSKey
			    put empty into gdDrawSTex
			    put 0 into gdDrawSPool
			    put empty into gdDrawTObj
			    put empty into gdDrawTKey
			    put 0 into gdDrawTPool
			    put empty into gdDrawOwner
			  else
			    put gdDrawPools[o]["SObj"] into so
			    put gdDrawPools[o]["SPool"] + 0 into sn
			    put gdDrawPools[o]["TObj"] into tob
			    put gdDrawPools[o]["TPool"] + 0 into tn
			  end if
			  repeat with i = 1 to sn
			    try
			      delete card shape id (so[i])
			    catch gdE
			    end try
			  end repeat
			  repeat with i = 1 to tn
			    try
			      delete card field id (tob[i])
			    catch gdE
			    end try
			  end repeat
			  put empty into gdDrawPools[o]
			  put empty into gdDrawOf[o]
			end gdDrawDrop""");
		h("""
			-- A node's pool grew: its new parts went on top, so the parts from it on are made again in order
			on gdDrawGrew
			  global gdDrawOwner, gdDrawRemaking, gdUiRemake, gdUiRestack, gdObjects, gdUiRoots
			  if gdDrawRemaking is true or gdDrawOwner is empty or gdDrawOwner is "-" then exit gdDrawGrew
			  if char 1 of gdDrawOwner is "@" and gdObjects[gdDrawOwner]["@class"] is empty then exit gdDrawGrew
			  -- (a scene's root: only when nodes made here are over it)
			  if char 1 of gdDrawOwner is not "@" and not ((return & gdUiRoots) contains (return & gdDrawOwner & return)) then exit gdDrawGrew
			  put true into gdUiRemake[gdDrawOwner]
			  put true into gdUiRestack
			end gdDrawGrew""");
		h("""
			-- Node o's drawing made again where its parts are made (twice: the texts go over all its shapes)
			on gdDrawRemake o
			  global gdDrawOwner, gdDrawRemaking, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawSTex, gdDrawTObj, gdDrawTKey, gdDrawTPool
			  put gdDrawOwner into was
			  gdDrawUse o
			  repeat with i = 1 to gdDrawSPool
			    delete card shape id (gdDrawSObj[i])
			  end repeat
			  repeat with i = 1 to gdDrawTPool
			    delete card field id (gdDrawTObj[i])
			  end repeat
			  put empty into gdDrawSObj
			  put empty into gdDrawSKey
			  put empty into gdDrawSTex
			  put 0 into gdDrawSPool
			  put empty into gdDrawTObj
			  put empty into gdDrawTKey
			  put 0 into gdDrawTPool
			  put true into gdDrawRemaking
			  repeat 2 times
			    gdDrawBegin
			    gdDrawCall o
			    gdDrawEnd
			  end repeat
			  put false into gdDrawRemaking
			  if was is not empty then gdDrawUse was
			end gdDrawRemake""");
		h("""
			on gdDrawBegin
			  global gdDrawS, gdDrawT, gdDrawTRaise
			  put 0 into gdDrawS
			  put 0 into gdDrawT
			  put false into gdDrawTRaise
			end gdDrawBegin""");
		h("""
			on gdDrawEnd
			  global gdDrawS, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawT, gdDrawTObj, gdDrawTKey, gdDrawTPool, gdDrawTRaise
			  repeat with i = gdDrawS + 1 to gdDrawSPool
			    if gdDrawSKey[i] is not "hidden" then
			      set the visible of card shape id (gdDrawSObj[i]) to false
			      put "hidden" into gdDrawSKey[i]
			    end if
			  end repeat
			  -- (shapes were spawned over the texts: the texts spawned again, over them)
			  if gdDrawTRaise is true then
			    put false into gdDrawTRaise
			    repeat with i = 1 to gdDrawTPool
			      delete card field id (gdDrawTObj[i])
			    end repeat
			    put gdDrawT into gdDrawTPool
			    repeat with i = 1 to gdDrawT
			      put gdDrawTextField() into gdDrawTObj[i]
			      gdDrawTextSet i
			    end repeat
			    exit gdDrawEnd
			  end if
			  repeat with i = gdDrawT + 1 to gdDrawTPool
			    if gdDrawTKey[i] is not "hidden" then
			      set the visible of card field id (gdDrawTObj[i]) to false
			      put "hidden" into gdDrawTKey[i]
			    end if
			  end repeat
			end gdDrawEnd""");
		h("""
			-- A shape drawn: kind, its rect (rectangle, ellipse) or points (polygon, line), colour, filled, width, picture, and a box's
			-- look (corner radius, border colour, border width: a StyleBoxFlat, filled and bordered)
			on gdDrawShape hk, geo, c, filled, w, tex, look
			  global gdDrawS, gdDrawSObj, gdDrawSKey, gdDrawSPool, gdDrawTPool, gdDrawSTex, gdDrawM, gdDrawTRaise
			  if gdDrawM is not empty then
			    -- (placed where the node is: a turned rectangle becomes a polygon, an ellipse the box round it)
			    put gdDrawM into m
			    if hk is "rectangle" or hk is "ellipse" then
			      put gdDrawPt(m, item 1 of geo, item 2 of geo) into p1
			      put gdDrawPt(m, item 3 of geo, item 2 of geo) into p2
			      put gdDrawPt(m, item 3 of geo, item 4 of geo) into p3
			      put gdDrawPt(m, item 1 of geo, item 4 of geo) into p4
			      if (abs(item 2 of m) > 0.001 or abs(item 3 of m) > 0.001) and hk is "rectangle" and tex is empty then
			        put "polygon" into hk
			        put p1 & return & p2 & return & p3 & return & p4 into geo
			      else
			        put min(item 1 of p1, item 1 of p2, item 1 of p3, item 1 of p4) into x1
			        put min(item 2 of p1, item 2 of p2, item 2 of p3, item 2 of p4) into y1
			        put max(item 1 of p1, item 1 of p2, item 1 of p3, item 1 of p4) into x2
			        put max(item 2 of p1, item 2 of p2, item 2 of p3, item 2 of p4) into y2
			        put round(x1) & "," & round(y1) & "," & round(x2) & "," & round(y2) into geo
			      end if
			    else
			      put empty into g2
			      repeat for each line pt in geo
			        put gdDrawPt(m, item 1 of pt, item 2 of pt) & return after g2
			      end repeat
			      delete the last char of g2
			      put g2 into geo
			    end if
			    put sqrt(abs(item 1 of m * item 4 of m - item 2 of m * item 3 of m)) into sc
			    if w > 0 then put w * sc into w
			    if look is not empty then put (item 1 of look * sc) & "," & item 2 to 5 of look & "," & (item 6 of look * sc) into look
			  end if
			  add 1 to gdDrawS
			  put hk & "|" & geo & "|" & c & "|" & filled & "|" & w & "|" & tex & "|" & look into k
			  if gdDrawSKey[gdDrawS] is k then exit gdDrawShape
			  if gdDrawS > gdDrawSPool then
			    -- (a new shape goes over the fields: they are spawned again over it when the drawing ends)
			    if gdDrawTPool > 0 then put true into gdDrawTRaise
			    spawn shape
			    put word 4 of it into s
			    put s into gdDrawSObj[gdDrawS]
			    put gdDrawS into gdDrawSPool
			    gdDrawGrew
			  else put gdDrawSObj[gdDrawS] into s
			  put gdDrawSKey[gdDrawS] into was
			  put k into gdDrawSKey[gdDrawS]
			  if the kind of card shape id s is not hk then set the kind of card shape id s to hk
			  if hk is "rectangle" or hk is "ellipse" then set the rect of card shape id s to geo
			  else set the points of card shape id s to geo
			  if tex is not empty then
			    -- (the picture decoded again only when it is another)
			    if gdDrawSTex[gdDrawS] is not tex then
			      set the fill of card shape id s to none
			      set the stroke of card shape id s to none
			      set the texture of card shape id s to gdDrawTexData(tex)
			      set the stretchTexture of card shape id s to true
			      put tex into gdDrawSTex[gdDrawS]
			    end if
			  else
			    if gdDrawSTex[gdDrawS] is not empty then set the texture of card shape id s to empty
			    put empty into gdDrawSTex[gdDrawS]
			    put gdColor255(c) into col
			    if look is not empty then
			      -- (a box: its fill, border and corners; the border inside its rect, as Godot draws it)
			      if c is empty then set the fill of card shape id s to none else set the fill of card shape id s to col
			      if item 6 of look > 0 then
			        set the stroke of card shape id s to gdColor255(item 2 to 5 of look)
			        set the strokeWidth of card shape id s to item 6 of look
			      else set the stroke of card shape id s to none
			      set the roundRadius of card shape id s to max(0, item 1 of look - item 6 of look / 2)
			    else if filled is false or filled is 0 then
			      set the fill of card shape id s to none
			      set the stroke of card shape id s to col
			      if w <= 0 then put 1 into w
			      set the strokeWidth of card shape id s to w
			    else
			      set the fill of card shape id s to col
			      set the stroke of card shape id s to none
			    end if
			    if look is empty and hk is "rectangle" then set the roundRadius of card shape id s to 0
			  end if
			  if was is "hidden" then set the visible of card shape id s to true
			end gdDrawShape""");
		h("""
			-- A picture drawn: a cell of one (gdDrawTextureRegion) or the whole
			function gdDrawTexData tex
			  global gdPicCells
			  if char 1 to 5 of tex is "cell:" then
			    set the itemDelimiter to "|"
			    put item 1 to 2 of tex into ck
			    put item 3 of tex into n
			    set the itemDelimiter to ","
			    return line n of gdPicCells[ck]
			  end if
			  return gdPictureData(tex)
			end gdDrawTexData""");
		h("""
			-- draw_texture_rect_region(texture, rect, source, modulate): the source a cell the import cut out of the picture
			-- (gdPictureCells: of the sizes the scripts draw), drawn as a picture; another part of it is not drawn (§12)
			on gdDrawTextureRegion t, r, src, m
			  global gdPicCells
			  put round(item 3 of src) & "x" & round(item 4 of src) into wh
			  put "cell:" & t & "|" & wh into ck
			  if gdPicCells[ck] is empty then
			    put gdPictureCells(t, wh) into gdPicCells[ck]
			    if gdPicCells[ck] is empty then put "none" into gdPicCells[ck]
			  end if
			  if gdPicCells[ck] is "none" then exit gdDrawTextureRegion
			  put item 1 of src / item 3 of src into cx
			  put item 2 of src / item 4 of src into cy
			  if cx is not an integer or cy is not an integer or cx < 0 or cy < 0 then exit gdDrawTextureRegion
			  put item 1 of gdPictureSize(t) div round(item 3 of src) into cols
			  if cx >= cols then exit gdDrawTextureRegion
			  put cy * cols + cx + 1 into n
			  if n > the number of lines of gdPicCells[ck] then exit gdDrawTextureRegion
			  put item 1 of r into x
			  put item 2 of r into y
			  gdDrawShape "rectangle", round(x) & "," & round(y) & "," & round(x + item 3 of r) & "," & round(y + item 4 of r), empty, true, -1, ck & "|" & n
			end gdDrawTextureRegion""");
		h("""
			-- draw_style_box(style, rect): a StyleBoxFlat as a box (other styles: nothing)
			on gdDrawStyleBox st, r
			  if st is not an array or st["@class"] is not "StyleBoxFlat" then exit gdDrawStyleBox
			  put max(st["border_width_left"], st["border_width_top"], st["border_width_right"], st["border_width_bottom"]) into bw
			  put max(st["corner_radius_top_left"], st["corner_radius_top_right"], st["corner_radius_bottom_right"], st["corner_radius_bottom_left"]) into rr
			  if st["draw_center"] is false then put empty into fill else put st["bg_color"] into fill
			  put item 1 of r into x
			  put item 2 of r into y
			  put round(x + bw / 2) & "," & round(y + bw / 2) & "," & max(round(x + bw / 2) + 1, round(x + item 3 of r - bw / 2)) & "," & max(round(y + bw / 2) + 1, round(y + item 4 of r - bw / 2)) into geo
			  put st["border_color"] into bc
			  if bc is empty then put "0.8,0.8,0.8,1" into bc
			  if the number of items of bc < 4 then put ",1" after bc
			  gdDrawShape "rectangle", geo, fill, true, -1, empty, rr + 0 & "," & bc & "," & bw + 0
			end gdDrawStyleBox""");
		h("""
			-- draw_string_outline(font, pos, text, align, width, size, outline size, colour): the text drawn round it, an outline wide
			on gdDrawStringOutline font, p, t, align, wide, size, o, c
			  if the paramCount < 6 or size < 1 then put 16 into size
			  if the paramCount < 7 then put 1 into o
			  if the paramCount < 8 then put "1,1,1,1" into c
			  put max(1, round(o / 2)) into d
			  repeat for each line q in (-d & ",0" & return & d & ",0" & return & "0," & -d & return & "0," & d)
			    gdDrawString font, (item 1 of p + item 1 of q) & "," & (item 2 of p + item 2 of q), t, align, wide, size, c
			  end repeat
			end gdDrawStringOutline""");
		h("""
			-- A field for a text drawn: spawned, transparent, not typed into, one line
			function gdDrawTextField
			  spawn field
			  put word 4 of it into f
			  set the style of card field id f to transparent
			  set the lockText of card field id f to true
			  set the dontWrap of card field id f to true
			  set the fixedLineHeight of card field id f to true
			  return f
			end gdDrawTextField""");
		h("""
			on gdDrawRect r, c, filled, w
			  if the paramCount < 3 then put true into filled
			  if the paramCount < 4 then put -1 into w
			  put item 1 of r into x
			  put item 2 of r into y
			  gdDrawShape "rectangle", round(x) & "," & round(y) & "," & round(x + item 3 of r) & "," & round(y + item 4 of r), c, filled, w, empty
			end gdDrawRect""");
		h("""
			on gdDrawCircle p, radius, c, filled, w
			  if the paramCount < 4 then put true into filled
			  if the paramCount < 5 then put -1 into w
			  put item 1 of p into x
			  put item 2 of p into y
			  gdDrawShape "ellipse", round(x - radius) & "," & round(y - radius) & "," & round(x + radius) & "," & round(y + radius), c, filled, w, empty
			end gdDrawCircle""");
		h("""
			on gdDrawLine a, b, c, w
			  if the paramCount < 4 then put -1 into w
			  gdDrawShape "line", a & return & b, c, false, w, empty
			end gdDrawLine""");
		h("""
			function gdPts a
			  if a is not an array then return a
			  put empty into r
			  repeat with i = 0 to the number of elements of a - 1
			    put a[i] & return after r
			  end repeat
			  return r
			end gdPts""");
		h("""
			on gdDrawPolyline pts, c, w
			  if the paramCount < 3 then put -1 into w
			  gdDrawShape "line", gdPts(pts), c, false, w, empty
			end gdDrawPolyline""");
		h("""
			on gdDrawMultiline pts, c, w
			  if the paramCount < 3 then put -1 into w
			  repeat with i = 0 to gdLen(pts) div 2 - 1
			    gdDrawLine pts[2 * i], pts[2 * i + 1], c, w
			  end repeat
			end gdDrawMultiline""");
		h("""
			on gdDrawPoly pts, c
			  gdDrawShape "polygon", gdPts(pts), c, true, -1, empty
			end gdDrawPoly""");
		h("""
			on gdDrawPolygon pts, cs
			  if cs is an array then put cs[0] into cs
			  gdDrawShape "polygon", gdPts(pts), cs, true, -1, empty
			end gdDrawPolygon""");
		h("""
			on gdDrawArc p, radius, a0, a1, n, c, w
			  if the paramCount < 7 then put -1 into w
			  if n < 2 then put 2 into n
			  put empty into pts
			  repeat with i = 0 to n - 1
			    put a0 + (a1 - a0) * i / (n - 1) into a
			    put (item 1 of p + radius * cos(a)) & "," & (item 2 of p + radius * sin(a)) & return after pts
			  end repeat
			  gdDrawShape "line", pts, c, false, w, empty
			end gdDrawArc""");
		h("""
			on gdDrawTextureRect t, r, tile, m
			  put item 1 of r into x
			  put item 2 of r into y
			  gdDrawShape "rectangle", round(x) & "," & round(y) & "," & round(x + item 3 of r) & "," & round(y + item 4 of r), empty, true, -1, t
			end gdDrawTextureRect""");
		h("""
			on gdDrawTexture t, p, m
			  put gdPictureSize(t) into z
			  gdDrawTextureRect t, item 1 of p & "," & item 2 of p & "," & z
			end gdDrawTexture""");
		h("""
			-- A text drawn at its baseline (Godot's draw_string): a spawned field, transparent, its line as tall as the text
			on gdDrawString font, p, t, align, wide, size, c
			  global gdDrawT, gdDrawTObj, gdDrawTKey, gdDrawTPool, gdDrawTArg, gdDrawTText, gdDrawM
			  if the paramCount < 4 then put 0 into align
			  if the paramCount < 5 then put -1 into wide
			  if the paramCount < 6 or size < 1 then put 16 into size
			  if the paramCount < 7 then put "1,1,1,1" into c
			  if gdDrawM is not empty then
			    put sqrt(abs(item 1 of gdDrawM * item 4 of gdDrawM - item 2 of gdDrawM * item 3 of gdDrawM)) into k
			    put gdDrawPt(gdDrawM, item 1 of p, item 2 of p) into p
			    put max(1, round(size * k)) into size
			    if wide > 0 then put wide * k into wide
			  end if
			  add 1 to gdDrawT
			  put font & "|" & p & "|" & t & "|" & align & "|" & wide & "|" & size & "|" & c into k
			  if gdDrawTKey[gdDrawT] is k then exit gdDrawString
			  if gdDrawT > gdDrawTPool then
			    put gdDrawTextField() into gdDrawTObj[gdDrawT]
			    put gdDrawT into gdDrawTPool
			    gdDrawGrew
			  end if
			  put gdDrawTKey[gdDrawT] into was
			  put k into gdDrawTKey[gdDrawT]
			  put font & "|" & p & "|" & align & "|" & wide & "|" & size & "|" & c into gdDrawTArg[gdDrawT]
			  put t into gdDrawTText[gdDrawT]
			  gdDrawTextSet gdDrawT
			  if was is "hidden" then set the visible of card field id (gdDrawTObj[gdDrawT]) to true
			end gdDrawString""");
		h("""
			-- Text i drawn into its field: its font, size, colour, text and place
			on gdDrawTextSet i
			  global gdDrawTObj, gdDrawTArg, gdDrawTText
			  put gdDrawTObj[i] into f
			  set the itemDelimiter to "|"
			  put gdDrawTArg[i] into a
			  put item 1 of a into font
			  put item 2 of a into p
			  put item 3 of a into align
			  put item 4 of a into wide
			  put item 5 of a into size
			  put item 6 of a into c
			  set the itemDelimiter to ","
			  put gdDrawTText[i] into t
			  set the textFont of card field id f to gdFontOf(font)
			  set the textSize of card field id f to size
			  set the textHeight of card field id f to size
			  put gdColor255(c) into col
			  set the textColor of card field id f to item 1 to 3 of col
			  put t into card field id f
			  put the formattedWidth of card field id f into fw
			  put item 1 of p - 3 into x
			  if wide > 0 and align is 1 then add (wide - (fw - 8)) / 2 to x
			  else if wide > 0 and align is 2 then add wide - (fw - 8) to x
			  put item 2 of p - 1 - (size - size div 4) into y
			  set the rect of card field id f to round(x) & "," & round(y) & "," & (round(x) + fw) & "," & (round(y) + size + size div 2 + 2)
			end gdDrawTextSet""");
		h("""
			function gdFontOf font
			  if font is empty then return "SansSerif"
			  return font
			end gdFontOf""");
		h("""
			-- A font's names (SystemFont.font_names): the first the host has
			function gdFontName a
			  put return & the fontNames & return into have
			  if a is not an array then put a into a[0]
			  repeat with i = 0 to the number of elements of a - 1
			    put a[i] into n
			    if (return & n & return) is in have then return n
			    if n is "sans-serif" then return "SansSerif"
			    if n is "serif" then return "Serif"
			    if n is "monospace" then return "Monospaced"
			  end repeat
			  return "SansSerif"
			end gdFontName""");
		h("""
			-- A text's size in a font (Font.get_string_size): measured in a hidden spawned field
			function gdStringSize font, t, size
			  global gdDrawMeasure, gdDrawSizes
			  if size < 1 then put 16 into size
			  put font & "|" & size & "|" & t into k
			  if gdDrawSizes[k] is not empty then return gdDrawSizes[k]
			  -- (a field made to measure, unseen, gone again: the card's fields stay the game's)
			  spawn field
			  put word 4 of it into gdDrawMeasure
			  set the visible of card field id gdDrawMeasure to false
			  set the dontWrap of card field id gdDrawMeasure to true
			  set the textFont of card field id gdDrawMeasure to gdFontOf(font)
			  set the textSize of card field id gdDrawMeasure to size
			  put t into card field id gdDrawMeasure
			  put (the formattedWidth of card field id gdDrawMeasure - 8) & "," & gdFontHeight(size) into gdDrawSizes[k]
			  delete card field id gdDrawMeasure
			  return gdDrawSizes[k]
			end gdStringSize""");
		h("""
			function gdFontHeight size
			  return round(size * 1.4)
			end gdFontHeight""");
		h("""
			function gdFontAscent size
			  return size - size div 4
			end gdFontAscent""");
		// ---- colours: "r,g,b,a" from 0 to 1 (Godot's), the parts' "r,g,b,a" from 0 to 255
		h("""
			function gdColor255 c
			  if c is empty then return "255,255,255,255"
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  put item 4 of c into a
			  if a is empty then put 1 into a
			  return max(0, min(255, round((item 1 of c) * 255))) & "," & max(0, min(255, round((item 2 of c) * 255))) & "," & max(0, min(255, round((item 3 of c) * 255))) & "," & max(0, min(255, round(a * 255)))
			end gdColor255""");
		h("""
			function gdColorHex h
			  if char 1 of h is "#" then delete char 1 of h
			  if length(h) is 3 or length(h) is 4 then
			    put empty into w
			    repeat with i = 1 to length(h)
			      put char i of h & char i of h after w
			    end repeat
			    put w into h
			  end if
			  if length(h) < 8 then put "ff" after h
			  put empty into r
			  repeat with i = 0 to 3
			    if r is not empty then put "," after r
			    put baseConvert(char 2 * i + 1 to 2 * i + 2 of h, 16, 10) / 255 after r
			  end repeat
			  return r
			end gdColorHex""");
		h("""
			function gdColorA c, a
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  put a into item 4 of c
			  return c
			end gdColorA""");
		h("""
			function gdDarken c, f
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  if item 4 of c is empty then put 1 into item 4 of c
			  return (item 1 of c) * (1 - f) & "," & (item 2 of c) * (1 - f) & "," & (item 3 of c) * (1 - f) & "," & item 4 of c
			end gdDarken""");
		h("""
			function gdLighten c, f
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  if item 4 of c is empty then put 1 into item 4 of c
			  return (item 1 of c) + (1 - item 1 of c) * f & "," & (item 2 of c) + (1 - item 2 of c) * f & "," & (item 3 of c) + (1 - item 3 of c) * f & "," & item 4 of c
			end gdLighten""");
		h("""
			function gdCLerp a, b, w
			  if the number of items of a < 3 then put gdColorHex(a) into a
			  if the number of items of b < 3 then put gdColorHex(b) into b
			  repeat with i = 1 to 4
			    put item i of a into x
			    put item i of b into y
			    if x is empty then put 1 into x
			    if y is empty then put 1 into y
			    put x + (y - x) * w into item i of r
			  end repeat
			  return r
			end gdCLerp""");
		h("""
			function gdCInvert c
			  if the number of items of c < 3 then put gdColorHex(c) into c
			  if item 4 of c is empty then put 1 into item 4 of c
			  return 1 - item 1 of c & "," & 1 - item 2 of c & "," & 1 - item 3 of c & "," & item 4 of c
			end gdCInvert""");
		h("""
			on gdBind k, p
			  global gdParts
			  put p into gdParts[k]
			end gdBind""");
		h("""
			on gdShown
			  global gdParts, gdTexts, gdShows
			  if gdTexts is an array then
			    repeat for each line k in the keys of gdTexts
			      if gdParts[k] is not empty then gdPartText gdParts[k], gdTexts[k]
			    end repeat
			  end if
			  if gdShows is an array then
			    repeat for each line k in the keys of gdShows
			      if gdParts[k] is not empty then gdPartShow gdParts[k], gdShows[k]
			    end repeat
			  end if
			  put empty into gdTexts
			  put empty into gdShows
			end gdShown""");
		h("""
			on gdSetText k, v
			  global gdParts, gdTexts
			  if k is empty then exit gdSetText
			  put v into gdTexts[k]
			  if gdParts is not an array then exit gdSetText
			  if gdParts[k] is not empty then gdPartText gdParts[k], v
			end gdSetText""");
		h("""
			on gdPartText p, v
			  -- (a RichTextLabel's BBCode: the field shows the words)
			  if v contains "[" then
			    put replaceText(v, "\\[/?(b|i|u|s|code|color|bgcolor|fgcolor|font|font_size|outline_size|outline_color|center|left|right|fill|indent|url|hint|wave|shake|rainbow|tornado|fade|pulse|p)(=[^\\]]*| [^\\]]*)?\\]", "") into v
			    replace "[lb]" with "[" in v
			    replace "[rb]" with "]" in v
			  end if
			  if word 1 of p is "button" then
			    set the name of card button id (word 2 of p) to v
			  else if word 1 of p is "shape" then
			    exit gdPartText
			  else if card field id (word 2 of p) is not v then
			    put v into card field id (word 2 of p)
			  end if
			end gdPartText""");
		h("""
			function gdGetText k
			  global gdParts, gdTexts
			  if gdParts is an array then
			    put gdParts[k] into p
			    if word 1 of p is "field" then return card field id (word 2 of p)
			    if word 1 of p is "button" then return the short name of card button id (word 2 of p)
			  end if
			  return gdTexts[k]
			end gdGetText""");
		h("""
			on gdSetVisible k, v
			  global gdParts, gdShows
			  if k is empty then exit gdSetVisible
			  put v into gdShows[k]
			  if gdParts is not an array then exit gdSetVisible
			  if gdParts[k] is not empty then gdPartShow gdParts[k], v
			end gdSetVisible""");
		h("""
			on gdPartShow p, v
			  put word 2 of p into pid
			  -- (the import's 3D object of a node the game's while it plays, §9.6.1)
			  if word 1 of p is "node3D" then
			    if there is a node3D id pid then set the visible of node3D id pid to v
			    exit gdPartShow
			  end if
			  if word 1 of p is "field" then set the visible of card field id pid to v
			  else if word 1 of p is "shape" then set the visible of card shape id pid to v
			  else if word 1 of p is "sprite" then set the visible of sprite id pid to v
			  else if word 1 of p is "emitter2D" then set the visible of emitter2D id pid to v
			  else if word 1 of p is "tileLayer2D" then set the visible of tileLayer2D id pid to v
			  else set the visible of card button id pid to v
			end gdPartShow""");
		h("""
			function gdGetVisible k
			  global gdParts, gdShows
			  if gdParts is an array then
			    put gdParts[k] into p
			    if word 1 of p is "field" then return the visible of card field id (word 2 of p)
			    if word 1 of p is "button" then return the visible of card button id (word 2 of p)
			    if word 1 of p is "shape" then return the visible of card shape id (word 2 of p)
			  end if
			  if gdShows[k] is empty then return true
			  return gdShows[k]
			end gdGetVisible""");
		h("""
			on gdFailed w, e
			  global gdErrors
			  if the number of lines of gdErrors < 100 then put w & ": " & e & return after gdErrors
			end gdFailed""");
		h("""
			on gdPrint x
			  global gdLog
			  if the number of lines of gdLog > 200 then delete line 1 to 100 of gdLog
			  put x & return after gdLog
			end gdPrint""");
		GodotUiHelpers.register();
		GodotSpaceHelpers.register();
		GodotNavigation.register();
	}

	// ================================================================================================ constants

	private static final Map<String, String> CONSTANTS = new HashMap<>();

	static {
		GodotNavigation.constants(CONSTANTS);
		CONSTANTS.put("PI", "pi");
		CONSTANTS.put("TAU", "(2 * pi)");
		CONSTANTS.put("INF", "1e300");
		CONSTANTS.put("NAN", "0");
		CONSTANTS.put("OK", "0");
		CONSTANTS.put("FAILED", "1");
		CONSTANTS.put("ERR_FILE_NOT_FOUND", "7");
		CONSTANTS.put("AudioStreamWAV.FORMAT_8_BITS", "0");
		CONSTANTS.put("AudioStreamWAV.FORMAT_16_BITS", "1");
		CONSTANTS.put("AudioStreamWAV.FORMAT_IMA_ADPCM", "2");
		CONSTANTS.put("AudioStreamWAV.LOOP_DISABLED", "0");
		CONSTANTS.put("AudioStreamWAV.LOOP_FORWARD", "1");
		CONSTANTS.put("AudioStreamWAV.LOOP_PINGPONG", "2");
		CONSTANTS.put("AudioStreamWAV.LOOP_BACKWARD", "3");
		CONSTANTS.put("NOTIFICATION_APPLICATION_RESUMED", "2014");
		CONSTANTS.put("NOTIFICATION_APPLICATION_PAUSED", "2015");
		CONSTANTS.put("NOTIFICATION_APPLICATION_FOCUS_IN", "2016");
		CONSTANTS.put("NOTIFICATION_APPLICATION_FOCUS_OUT", "2017");
		CONSTANTS.put("NOTIFICATION_WM_WINDOW_FOCUS_IN", "1004");
		CONSTANTS.put("NOTIFICATION_WM_WINDOW_FOCUS_OUT", "1005");
		CONSTANTS.put("NOTIFICATION_WM_CLOSE_REQUEST", "1006");
		String[] emit = {"POINT", "SPHERE", "SPHERE_SURFACE", "RECTANGLE", "POINTS", "DIRECTED_POINTS", "RING"};
		for (int i = 0; i < emit.length; i++) CONSTANTS.put("CPUParticles2D.EMISSION_SHAPE_" + emit[i], "" + i);
		String[] blend = {"MIX", "ADD", "SUB", "MUL", "PREMULT_ALPHA"};
		for (int i = 0; i < blend.length; i++) CONSTANTS.put("CanvasItemMaterial.BLEND_MODE_" + blend[i], "" + i);
		CONSTANTS.put("MOUSE_BUTTON_MASK_LEFT", "1");
		CONSTANTS.put("MOUSE_BUTTON_MASK_RIGHT", "2");
		CONSTANTS.put("MOUSE_BUTTON_MASK_MIDDLE", "4");
		String[] joyB = {"A", "B", "X", "Y", "BACK", "GUIDE", "START", "LEFT_STICK", "RIGHT_STICK", "LEFT_SHOULDER", "RIGHT_SHOULDER", "DPAD_UP", "DPAD_DOWN",
			"DPAD_LEFT", "DPAD_RIGHT"};
		for (int i = 0; i < joyB.length; i++) CONSTANTS.put("JOY_BUTTON_" + joyB[i], "" + i);
		String[] joyA = {"LEFT_X", "LEFT_Y", "RIGHT_X", "RIGHT_Y", "TRIGGER_LEFT", "TRIGGER_RIGHT"};
		for (int i = 0; i < joyA.length; i++) CONSTANTS.put("JOY_AXIS_" + joyA[i], "" + i);
		String[] mouseModes = {"VISIBLE", "HIDDEN", "CAPTURED", "CONFINED", "CONFINED_HIDDEN"};
		for (int i = 0; i < mouseModes.length; i++) CONSTANTS.put("Input.MOUSE_MODE_" + mouseModes[i], "" + i);
		CONSTANTS.put("NOTIFICATION_WM_GO_BACK_REQUEST", "1007");
		String[] modes = {"WINDOWED", "MINIMIZED", "MAXIMIZED", "FULLSCREEN", "EXCLUSIVE_FULLSCREEN"};
		for (int i = 0; i < modes.length; i++) CONSTANTS.put("DisplayServer.WINDOW_MODE_" + modes[i], "" + i);
		// (the nodes the scripts make, GODOT-NODES-SPEC-ja.md §7)
		String[] presets = {"TOP_LEFT", "TOP_RIGHT", "BOTTOM_LEFT", "BOTTOM_RIGHT", "CENTER_LEFT", "CENTER_TOP", "CENTER_RIGHT", "CENTER_BOTTOM",
			"CENTER", "LEFT_WIDE", "TOP_WIDE", "RIGHT_WIDE", "BOTTOM_WIDE", "VCENTER_WIDE", "HCENTER_WIDE", "FULL_RECT"};
		for (int i = 0; i < presets.length; i++) { CONSTANTS.put("Control.PRESET_" + presets[i], "" + i); CONSTANTS.put("PRESET_" + presets[i], "" + i); }
		String[][] ui = {{"MOUSE_FILTER_STOP", "0"}, {"MOUSE_FILTER_PASS", "1"}, {"MOUSE_FILTER_IGNORE", "2"}, {"FOCUS_NONE", "0"}, {"FOCUS_CLICK", "1"},
			{"FOCUS_ALL", "2"}, {"SIZE_SHRINK_BEGIN", "0"}, {"SIZE_FILL", "1"}, {"SIZE_EXPAND", "2"}, {"SIZE_EXPAND_FILL", "3"}, {"SIZE_SHRINK_CENTER", "4"},
			{"SIZE_SHRINK_END", "8"}, {"PRESET_MODE_MINSIZE", "0"}, {"PRESET_MODE_KEEP_WIDTH", "1"}, {"PRESET_MODE_KEEP_HEIGHT", "2"}, {"PRESET_MODE_KEEP_SIZE", "3"},
			{"CURSOR_ARROW", "0"}, {"CURSOR_IBEAM", "1"}, {"CURSOR_POINTING_HAND", "2"}, {"CURSOR_CROSS", "3"}, {"CURSOR_WAIT", "4"}, {"CURSOR_BUSY", "5"},
			{"CURSOR_DRAG", "6"}, {"CURSOR_CAN_DROP", "7"}, {"CURSOR_FORBIDDEN", "8"}, {"CURSOR_MOVE", "13"}};
		for (String[] c : ui) { CONSTANTS.put("Control." + c[0], c[1]); CONSTANTS.put(c[0], c[1]); }
		String[][] more = {{"TextServer.AUTOWRAP_OFF", "0"}, {"TextServer.AUTOWRAP_ARBITRARY", "1"}, {"TextServer.AUTOWRAP_WORD", "2"},
			{"TextServer.AUTOWRAP_WORD_SMART", "3"}, {"VERTICAL_ALIGNMENT_TOP", "0"}, {"VERTICAL_ALIGNMENT_CENTER", "1"}, {"VERTICAL_ALIGNMENT_BOTTOM", "2"},
			{"VERTICAL_ALIGNMENT_FILL", "3"}, {"TextureRect.EXPAND_KEEP_SIZE", "0"}, {"TextureRect.EXPAND_IGNORE_SIZE", "1"}, {"TextureRect.EXPAND_FIT_WIDTH", "2"},
			{"TextureRect.EXPAND_FIT_WIDTH_PROPORTIONAL", "3"}, {"TextureRect.EXPAND_FIT_HEIGHT", "4"}, {"TextureRect.EXPAND_FIT_HEIGHT_PROPORTIONAL", "5"},
			{"TextureRect.STRETCH_SCALE", "0"}, {"TextureRect.STRETCH_TILE", "1"}, {"TextureRect.STRETCH_KEEP", "2"}, {"TextureRect.STRETCH_KEEP_CENTERED", "3"},
			{"TextureRect.STRETCH_KEEP_ASPECT", "4"}, {"TextureRect.STRETCH_KEEP_ASPECT_CENTERED", "5"}, {"TextureRect.STRETCH_KEEP_ASPECT_COVERED", "6"},
			{"ScrollContainer.SCROLL_MODE_DISABLED", "0"}, {"ScrollContainer.SCROLL_MODE_AUTO", "1"}, {"ScrollContainer.SCROLL_MODE_SHOW_ALWAYS", "2"},
			{"ScrollContainer.SCROLL_MODE_SHOW_NEVER", "3"}, {"Node.PROCESS_MODE_INHERIT", "0"}, {"Node.PROCESS_MODE_PAUSABLE", "1"},
			{"Node.PROCESS_MODE_WHEN_PAUSED", "2"}, {"Node.PROCESS_MODE_ALWAYS", "3"}, {"Node.PROCESS_MODE_DISABLED", "4"}, {"PROCESS_MODE_INHERIT", "0"},
			{"PROCESS_MODE_PAUSABLE", "1"}, {"PROCESS_MODE_WHEN_PAUSED", "2"}, {"PROCESS_MODE_ALWAYS", "3"}, {"PROCESS_MODE_DISABLED", "4"},
			{"SIDE_LEFT", "0"}, {"SIDE_TOP", "1"}, {"SIDE_RIGHT", "2"}, {"SIDE_BOTTOM", "3"}, {"CORNER_TOP_LEFT", "0"}, {"CORNER_TOP_RIGHT", "1"},
			{"CORNER_BOTTOM_RIGHT", "2"}, {"CORNER_BOTTOM_LEFT", "3"}, {"BoxContainer.ALIGNMENT_BEGIN", "0"}, {"BoxContainer.ALIGNMENT_CENTER", "1"},
			{"BoxContainer.ALIGNMENT_END", "2"}, {"CanvasItem.TEXTURE_FILTER_NEAREST", "1"}, {"CanvasItem.TEXTURE_FILTER_LINEAR", "2"},
			{"TEXTURE_FILTER_NEAREST", "1"}, {"TEXTURE_FILTER_LINEAR", "2"}, {"Button.ICON_ALIGNMENT_LEFT", "0"}, {"Button.ICON_ALIGNMENT_CENTER", "1"},
			{"Button.ICON_ALIGNMENT_RIGHT", "2"}, {"Line2D.LINE_CAP_NONE", "0"}, {"Line2D.LINE_CAP_BOX", "1"}, {"Line2D.LINE_CAP_ROUND", "2"},
			{"Line2D.LINE_JOINT_SHARP", "0"}, {"Line2D.LINE_JOINT_BEVEL", "1"}, {"Line2D.LINE_JOINT_ROUND", "2"}};
		for (String[] c : more) CONSTANTS.put(c[0], c[1]);
		// (an animation's track kinds, loops and interpolations, §12)
		String[][] anim = {{"Animation.TYPE_VALUE", "0"}, {"Animation.TYPE_POSITION_3D", "1"}, {"Animation.TYPE_ROTATION_3D", "2"},
			{"Animation.TYPE_SCALE_3D", "3"}, {"Animation.TYPE_BLEND_SHAPE", "4"}, {"Animation.TYPE_METHOD", "5"}, {"Animation.TYPE_BEZIER", "6"},
			{"Animation.TYPE_AUDIO", "7"}, {"Animation.TYPE_ANIMATION", "8"}, {"Animation.LOOP_NONE", "0"}, {"Animation.LOOP_LINEAR", "1"},
			{"Animation.LOOP_PINGPONG", "2"}, {"Animation.INTERPOLATION_NEAREST", "0"}, {"Animation.INTERPOLATION_LINEAR", "1"},
			{"Animation.INTERPOLATION_CUBIC", "2"}, {"Animation.INTERPOLATION_LINEAR_ANGLE", "3"}, {"Animation.INTERPOLATION_CUBIC_ANGLE", "4"},
			{"Animation.UPDATE_CONTINUOUS", "0"}, {"Animation.UPDATE_DISCRETE", "1"}, {"Animation.UPDATE_CAPTURE", "2"}};
		for (String[] c : anim) CONSTANTS.put(c[0], c[1]);
		// (a connection's flags: CONNECT_ONE_SHOT called once, the others as a plain connection)
		CONSTANTS.put("AudioServer.PLAYBACK_TYPE_DEFAULT", "0");
		CONSTANTS.put("AudioServer.PLAYBACK_TYPE_STREAM", "1");
		CONSTANTS.put("AudioServer.PLAYBACK_TYPE_SAMPLE", "2");
		String[][] conn = {{"CONNECT_DEFERRED", "1"}, {"CONNECT_PERSIST", "2"}, {"CONNECT_ONE_SHOT", "4"}, {"CONNECT_REFERENCE_COUNTED", "8"},
			{"Object.CONNECT_DEFERRED", "1"}, {"Object.CONNECT_PERSIST", "2"}, {"Object.CONNECT_ONE_SHOT", "4"}, {"Object.CONNECT_REFERENCE_COUNTED", "8"}};
		for (String[] c : conn) CONSTANTS.put(c[0], c[1]);
		String[] trans = {"LINEAR", "SINE", "QUINT", "QUART", "QUAD", "EXPO", "ELASTIC", "CUBIC", "CIRC", "BOUNCE", "BACK", "SPRING"};
		for (int i = 0; i < trans.length; i++) CONSTANTS.put("Tween.TRANS_" + trans[i], "" + i);
		String[] ease = {"IN", "OUT", "IN_OUT", "OUT_IN"};
		for (int i = 0; i < ease.length; i++) CONSTANTS.put("Tween.EASE_" + ease[i], "" + i);
		CONSTANTS.put("HORIZONTAL_ALIGNMENT_LEFT", "0");
		CONSTANTS.put("HORIZONTAL_ALIGNMENT_CENTER", "1");
		CONSTANTS.put("HORIZONTAL_ALIGNMENT_RIGHT", "2");
		CONSTANTS.put("HORIZONTAL_ALIGNMENT_FILL", "3");
		CONSTANTS.put("MOUSE_BUTTON_LEFT", "1");
		CONSTANTS.put("MOUSE_BUTTON_RIGHT", "2");
		CONSTANTS.put("MOUSE_BUTTON_MIDDLE", "3");
		CONSTANTS.put("MOUSE_BUTTON_WHEEL_UP", "4");
		CONSTANTS.put("MOUSE_BUTTON_WHEEL_DOWN", "5");
		String[][] keys = {{"ESCAPE", "4194305"}, {"TAB", "4194306"}, {"BACKSPACE", "4194308"}, {"ENTER", "4194309"}, {"KP_ENTER", "4194310"},
			{"INSERT", "4194311"}, {"DELETE", "4194312"}, {"HOME", "4194317"}, {"END", "4194318"}, {"LEFT", "4194319"}, {"UP", "4194320"},
			{"RIGHT", "4194321"}, {"DOWN", "4194322"}, {"PAGEUP", "4194323"}, {"PAGEDOWN", "4194324"}, {"SHIFT", "4194325"}, {"CTRL", "4194326"},
			{"META", "4194327"}, {"ALT", "4194328"}, {"SPACE", "32"}};
		for (String[] k : keys) CONSTANTS.put("KEY_" + k[0], k[1]);
		for (int i = 1; i <= 12; i++) CONSTANTS.put("KEY_F" + i, String.valueOf(4194331 + i));
		for (char c = 'A'; c <= 'Z'; c++) CONSTANTS.put("KEY_" + c, String.valueOf((int) c));
		for (char c = '0'; c <= '9'; c++) CONSTANTS.put("KEY_" + c, String.valueOf((int) c));
		String[][] vec = {{"ZERO", "0,0"}, {"ONE", "1,1"}, {"UP", "0,-1"}, {"DOWN", "0,1"}, {"LEFT", "-1,0"}, {"RIGHT", "1,0"}};
		for (String[] v : vec) { CONSTANTS.put("Vector2." + v[0], "\"" + v[1] + "\""); CONSTANTS.put("Vector2i." + v[0], "\"" + v[1] + "\""); }
		String[][] vec3 = {{"ZERO", "0,0,0"}, {"ONE", "1,1,1"}, {"UP", "0,1,0"}, {"DOWN", "0,-1,0"}, {"LEFT", "-1,0,0"}, {"RIGHT", "1,0,0"},
			{"FORWARD", "0,0,-1"}, {"BACK", "0,0,1"}, {"MODEL_FRONT", "0,0,1"}, {"MODEL_REAR", "0,0,-1"}, {"MODEL_LEFT", "1,0,0"},
			{"MODEL_RIGHT", "-1,0,0"}, {"MODEL_TOP", "0,1,0"}, {"MODEL_BOTTOM", "0,-1,0"}, {"AXIS_X", "0"}, {"AXIS_Y", "1"}, {"AXIS_Z", "2"}};
		for (String[] v : vec3) {
			String q = v[1].contains(",") ? "\"" + v[1] + "\"" : v[1];
			CONSTANTS.put("Vector3." + v[0], q); CONSTANTS.put("Vector3i." + v[0], q);
		}
		// (a Basis: its x, y and z axes; a Transform3D: those and its origin, GODOT-NODES-SPEC-ja.md §13.2)
		CONSTANTS.put("Basis.IDENTITY", "\"1,0,0,0,1,0,0,0,1\"");
		CONSTANTS.put("Transform3D.IDENTITY", "\"1,0,0,0,1,0,0,0,1,0,0,0\"");
		CONSTANTS.put("Vector3.INF", "\"1e30,1e30,1e30\"");
		// (the 3D classes' numbers, as Godot's: §13.2)
		// (FastNoiseLite's kinds, as Godot's: gdNoise makes each a gradient noise)
		String[][] noise = {{"FastNoiseLite.TYPE_SIMPLEX", "0"}, {"FastNoiseLite.TYPE_SIMPLEX_SMOOTH", "1"}, {"FastNoiseLite.TYPE_CELLULAR", "2"},
			{"FastNoiseLite.TYPE_PERLIN", "3"}, {"FastNoiseLite.TYPE_VALUE_CUBIC", "4"}, {"FastNoiseLite.TYPE_VALUE", "5"}, {"FastNoiseLite.FRACTAL_NONE", "0"},
			{"FastNoiseLite.FRACTAL_FBM", "1"}, {"FastNoiseLite.FRACTAL_RIDGED", "2"}, {"FastNoiseLite.FRACTAL_PING_PONG", "3"}};
		for (String[] c : noise) CONSTANTS.put(c[0], c[1]);
		String[][] three = {{"Mesh.PRIMITIVE_POINTS", "0"}, {"Mesh.PRIMITIVE_LINES", "1"}, {"Mesh.PRIMITIVE_LINE_STRIP", "2"},
			{"Mesh.PRIMITIVE_TRIANGLES", "3"}, {"Mesh.PRIMITIVE_TRIANGLE_STRIP", "4"}, {"Mesh.ARRAY_VERTEX", "0"}, {"Mesh.ARRAY_NORMAL", "1"},
			{"Mesh.ARRAY_TANGENT", "2"}, {"Mesh.ARRAY_COLOR", "3"}, {"Mesh.ARRAY_TEX_UV", "4"}, {"Mesh.ARRAY_TEX_UV2", "5"}, {"Mesh.ARRAY_INDEX", "12"},
			{"Mesh.ARRAY_MAX", "13"}, {"BaseMaterial3D.SHADING_MODE_UNSHADED", "0"}, {"BaseMaterial3D.SHADING_MODE_PER_PIXEL", "1"},
			{"BaseMaterial3D.SHADING_MODE_PER_VERTEX", "2"}, {"BaseMaterial3D.TRANSPARENCY_DISABLED", "0"}, {"BaseMaterial3D.TRANSPARENCY_ALPHA", "1"},
			{"BaseMaterial3D.TRANSPARENCY_ALPHA_SCISSOR", "2"}, {"BaseMaterial3D.TRANSPARENCY_ALPHA_HASH", "3"},
			{"BaseMaterial3D.TRANSPARENCY_ALPHA_DEPTH_PRE_PASS", "4"}, {"BaseMaterial3D.CULL_BACK", "0"}, {"BaseMaterial3D.CULL_FRONT", "1"},
			{"BaseMaterial3D.CULL_DISABLED", "2"}, {"BaseMaterial3D.BILLBOARD_DISABLED", "0"}, {"BaseMaterial3D.BILLBOARD_ENABLED", "1"},
			{"BaseMaterial3D.BILLBOARD_FIXED_Y", "2"}, {"BaseMaterial3D.BILLBOARD_PARTICLES", "3"}, {"BaseMaterial3D.TEXTURE_FILTER_NEAREST", "0"},
			{"BaseMaterial3D.TEXTURE_FILTER_LINEAR", "1"}, {"Environment.BG_CLEAR_COLOR", "0"}, {"Environment.BG_COLOR", "1"}, {"Environment.BG_SKY", "2"},
			{"Environment.AMBIENT_SOURCE_BG", "0"}, {"Environment.AMBIENT_SOURCE_DISABLED", "1"}, {"Environment.AMBIENT_SOURCE_COLOR", "2"},
			{"Environment.AMBIENT_SOURCE_SKY", "3"}, {"Environment.TONE_MAPPER_LINEAR", "0"}, {"Environment.TONE_MAPPER_REINHARDT", "1"},
			{"Environment.TONE_MAPPER_FILMIC", "2"}, {"Environment.TONE_MAPPER_ACES", "3"}, {"Camera3D.PROJECTION_PERSPECTIVE", "0"},
			{"Camera3D.PROJECTION_ORTHOGONAL", "1"}, {"GeometryInstance3D.SHADOW_CASTING_SETTING_OFF", "0"},
			{"GeometryInstance3D.SHADOW_CASTING_SETTING_ON", "1"}, {"GeometryInstance3D.SHADOW_CASTING_SETTING_DOUBLE_SIDED", "2"},
			{"GeometryInstance3D.SHADOW_CASTING_SETTING_SHADOWS_ONLY", "3"}, {"MultiMesh.TRANSFORM_2D", "0"}, {"MultiMesh.TRANSFORM_3D", "1"},
			{"CPUParticles3D.EMISSION_SHAPE_POINT", "0"}, {"CPUParticles3D.EMISSION_SHAPE_SPHERE", "1"}, {"CPUParticles3D.EMISSION_SHAPE_SPHERE_SURFACE", "2"},
			{"CPUParticles3D.EMISSION_SHAPE_BOX", "3"}, {"SubViewport.UPDATE_DISABLED", "0"}, {"SubViewport.UPDATE_ONCE", "1"},
			{"SubViewport.UPDATE_WHEN_VISIBLE", "2"}, {"SubViewport.UPDATE_ALWAYS", "4"}, {"Label3D.ALPHA_CUT_DISABLED", "0"}};
		for (String[] v : three) CONSTANTS.put(v[0], v[1]);
		String[][] col = {{"WHITE", "1,1,1,1"}, {"BLACK", "0,0,0,1"}, {"TRANSPARENT", "1,1,1,0"}, {"RED", "1,0,0,1"}, {"GREEN", "0,1,0,1"},
			{"BLUE", "0,0,1,1"}, {"YELLOW", "1,1,0,1"}, {"GRAY", "0.75,0.75,0.75,1"}};
		for (String[] v : col) CONSTANTS.put("Color." + v[0], "\"" + v[1] + "\"");
	}

	/** A Godot constant (KEY_ENTER, PI, Vector2.ZERO…) as HyperZebraTalk writes it, or null */
	static String constant(String name) { return CONSTANTS.get(name); }

	/** Whether Godot's class has constants here (Control.PRESET_…, TextServer.AUTOWRAP_…) */
	static boolean hasConstants(String cls) {
		String p = cls + ".";
		for (String k : CONSTANTS.keySet()) if (k.startsWith(p)) return true;
		return false;
	}
}
