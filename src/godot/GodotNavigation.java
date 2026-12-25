import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Godot's 2D way finding taken into a stack (PATHFINDING-2D-SPEC-ja.md §8): a NavigationRegion2D's polygon the outline of a
 * hidden walkable shape, and the handlers of HyperZebraTalk the converted scripts use for an AStarGrid2D (cellPath on a map of
 * characters; a search of its own for weights and the ways between the sides) and a NavigationAgent2D (walkPath2D through the
 * walkable shapes, then where it is on the way). Registered into {@link GodotLogicHelpers} (a stack gets only those it uses).
 */
final class GodotNavigation {
	private GodotNavigation() {}

	// ================================================================== a NavigationPolygon's outline

	/** A list written Array[T]([…]) or […] */
	static List<?> list(Object v) {
		if (v instanceof GodotText.Call c && c.name.startsWith("Array") && !c.args.isEmpty()) v = c.args.get(0);
		return v instanceof List<?> l ? l : List.of();
	}

	/**
	 * The ground of a NavigationPolygon (its [resource] or [sub_resource]): closed lines (x, y, x, y …) round its polygons,
	 * those round what is in it clockwise on the screen, the holes' the other way round - filled by winding they are the ground.
	 * The polygons' common sides are taken out; one not baked (no polygons): its outlines as they were drawn.
	 */
	static List<double[]> ground(GodotText.Section s) {
		double[] v = s.props.get("vertices") instanceof GodotText.Call c ? c.numbers() : new double[0];
		List<int[]> polys = new ArrayList<>();
		for (Object o : list(s.props.get("polygons"))) {
			if (!(o instanceof GodotText.Call c)) continue;
			double[] n = c.numbers();
			int[] p = new int[n.length];
			boolean ok = n.length >= 3;
			for (int i = 0; i < n.length; i++) { p[i] = (int) n[i]; ok &= p[i] >= 0 && 2 * p[i] + 1 < v.length; }
			if (!ok) continue;
			if (area(v, p) < 0) for (int i = 0, j = p.length - 1; i < j; i++, j--) { int t = p[i]; p[i] = p[j]; p[j] = t; }
			if (area(v, p) > 0) polys.add(p);
		}
		if (polys.isEmpty()) return outlines(s);
		// (each side of a polygon the way round it: one that another goes along the other way is inside the ground)
		Map<Long, Integer> sides = new LinkedHashMap<>();
		for (int[] p : polys) for (int i = 0; i < p.length; i++) {
			long a = p[i], b = p[(i + 1) % p.length];
			if (a == b) continue;
			if (sides.containsKey(b << 32 | a)) sides.merge(b << 32 | a, -1, (x, y) -> x + y == 0 ? null : x + y);
			else sides.merge(a << 32 | b, 1, Integer::sum);
		}
		Map<Integer, List<Integer>> next = new LinkedHashMap<>();
		for (Map.Entry<Long, Integer> e : sides.entrySet()) for (int k = 0; k < e.getValue(); k++)
			next.computeIfAbsent((int) (e.getKey() >> 32), x -> new ArrayList<>()).add((int) (long) e.getKey());
		List<double[]> out = new ArrayList<>();
		while (!next.isEmpty()) {
			int from = next.keySet().iterator().next(), at = from, was = -1;
			List<Integer> line = new ArrayList<>();
			do {
				line.add(at);
				List<Integer> to = next.get(at);
				if (to == null) break;
				int pick = 0;
				// (two parts that touch in a point: on along the same part, the sharpest turn to the left)
				if (to.size() > 1 && was >= 0) {
					double best = -9;
					double in = Math.atan2(v[2 * at + 1] - v[2 * was + 1], v[2 * at] - v[2 * was]);
					for (int k = 0; k < to.size(); k++) {
						double t = Math.atan2(v[2 * to.get(k) + 1] - v[2 * at + 1], v[2 * to.get(k)] - v[2 * at]) - in;
						while (t <= -Math.PI) t += 2 * Math.PI;
						while (t > Math.PI) t -= 2 * Math.PI;
						if (t > best) { best = t; pick = k; }
					}
				}
				was = at;
				at = to.remove(pick);
				if (to.isEmpty()) next.remove(was);
			} while (at != from);
			if (at != from || line.size() < 3) return parts(v, polys); // (sides that do not close: each polygon by itself)
			// (points on a straight line are not corners)
			List<Integer> corners = new ArrayList<>();
			for (int i = 0; i < line.size(); i++) {
				int p = line.get((i + line.size() - 1) % line.size()), q = line.get(i), r = line.get((i + 1) % line.size());
				double cross = (v[2 * q] - v[2 * p]) * (v[2 * r + 1] - v[2 * q + 1]) - (v[2 * q + 1] - v[2 * p + 1]) * (v[2 * r] - v[2 * q]);
				if (Math.abs(cross) > 1e-6) corners.add(q);
			}
			if (corners.size() < 3) continue;
			double[] d = new double[2 * corners.size()];
			for (int i = 0; i < corners.size(); i++) { d[2 * i] = v[2 * corners.get(i)]; d[2 * i + 1] = v[2 * corners.get(i) + 1]; }
			out.add(d);
		}
		return out;
	}

	private static List<double[]> parts(double[] v, List<int[]> polys) {
		List<double[]> out = new ArrayList<>();
		for (int[] p : polys) {
			double[] d = new double[2 * p.length];
			for (int i = 0; i < p.length; i++) { d[2 * i] = v[2 * p[i]]; d[2 * i + 1] = v[2 * p[i] + 1]; }
			out.add(d);
		}
		return out;
	}

	/** Its outlines as they were drawn: filled by winding, as Godot's baking takes them (one the other way round is a hole) */
	private static List<double[]> outlines(GodotText.Section s) {
		List<double[]> out = new ArrayList<>();
		for (Object o : list(s.props.get("outlines"))) if (o instanceof GodotText.Call c && c.args.size() >= 6) out.add(c.numbers());
		return out;
	}

	private static double area(double[] v, int[] p) {
		double a = 0;
		for (int i = 0; i < p.length; i++) { int q = p[(i + 1) % p.length]; a += v[2 * p[i]] * v[2 * q + 1] - v[2 * q] * v[2 * p[i] + 1]; }
		return a;
	}
	/** Whether a point is inside closed lines, filled by winding */
	private static boolean inside(List<double[]> lines, double x, double y) {
		int n = 0;
		for (double[] d : lines)
			for (int i = 0, j = d.length - 2; i + 1 < d.length; j = i, i += 2)
				if (d[i + 1] > y != d[j + 1] > y && x < (d[j] - d[i]) * (y - d[i + 1]) / (d[j + 1] - d[i + 1]) + d[i]) n += d[i + 1] > d[j + 1] ? 1 : -1;
		return n != 0;
	}

	/**
	 * The squares the card is walked on in (its walkCell): 8 pixels, or 4 or 2 where the ground is so narrow somewhere that in
	 * squares of 8 it falls apart or a way through is lost (other pieces, other holes than in the finest ones; Godot's agents
	 * are points, on a ground made narrower by their radius).
	 */
	static int cell(List<double[]> lines) {
		double x0 = Double.MAX_VALUE, y0 = Double.MAX_VALUE, x1 = -Double.MAX_VALUE, y1 = -Double.MAX_VALUE;
		for (double[] d : lines) for (int i = 0; i + 1 < d.length; i += 2) { x0 = Math.min(x0, d[i]); x1 = Math.max(x1, d[i]); y0 = Math.min(y0, d[i + 1]); y1 = Math.max(y1, d[i + 1]); }
		if (!(x1 > x0 && y1 > y0) || (x1 - x0) * (y1 - y0) > 4e6) return 8;
		long finest = pieces(lines, x0, y0, x1, y1, 2);
		return pieces(lines, x0, y0, x1, y1, 8) == finest ? 8 : pieces(lines, x0, y0, x1, y1, 4) == finest ? 4 : 2;
	}

	/** How many pieces the ground is in, in squares of size c from the card's corner, and how many what is not ground is in
	 *  (round it and its holes); the smallest ones (under 12 by 12 pixels) not counted */
	private static long pieces(List<double[]> lines, double x0, double y0, double x1, double y1, int c) {
		int c0 = (int) Math.floor(x0 / c) - 1, r0 = (int) Math.floor(y0 / c) - 1, w = (int) Math.ceil(x1 / c) - c0 + 1, h = (int) Math.ceil(y1 / c) - r0 + 1;
		boolean[] open = new boolean[w * h], seen = new boolean[w * h];
		for (int r = 0; r < h; r++) for (int i = 0; i < w; i++) open[r * w + i] = inside(lines, (c0 + i + 0.5) * c, (r0 + r + 0.5) * c);
		long ground = 0, holes = 0;
		int[] todo = new int[w * h];
		for (int k = 0; k < open.length; k++) {
			if (seen[k]) continue;
			boolean in = open[k];
			int n = 0, size = 0;
			todo[n++] = k; seen[k] = true;
			while (n > 0) {
				int a = todo[--n], i = a % w, r = a / w;
				size++;
				for (int dr = -1; dr <= 1; dr++) for (int di = -1; di <= 1; di++) {
					if (in && dr != 0 && di != 0) continue; // (the ground is gone on by the sides of the squares, the rest closes round the corners too)
					int b = (r + dr) * w + i + di;
					if (i + di < 0 || i + di >= w || r + dr < 0 || r + dr >= h || seen[b] || open[b] != in) continue;
					seen[b] = true; todo[n++] = b;
				}
			}
			if (size * c * c >= 144) { if (in) ground++; else holes++; }
		}
		return ground << 32 | holes;
	}

	// ================================================================== the handlers

	private static void h(String text) { GodotLogicHelpers.add(text); }

	/** Godot's numbers for an AStarGrid2D's ways and measures */
	static void constants(Map<String, String> m) {
		String[] ways = {"ALWAYS", "NEVER", "AT_LEAST_ONE_WALKABLE", "ONLY_IF_NO_OBSTACLES"}, by = {"EUCLIDEAN", "MANHATTAN", "OCTILE", "CHEBYSHEV"}, shape = {"SQUARE", "ISOMETRIC_RIGHT", "ISOMETRIC_DOWN"};
		for (int i = 0; i < ways.length; i++) m.put("AStarGrid2D.DIAGONAL_MODE_" + ways[i], Integer.toString(i));
		for (int i = 0; i < by.length; i++) m.put("AStarGrid2D.HEURISTIC_" + by[i], Integer.toString(i));
		for (int i = 0; i < shape.length; i++) m.put("AStarGrid2D.CELL_SHAPE_" + shape[i], Integer.toString(i));
	}

	static void register() {
		// ---- AStarGrid2D: its rows of characters ("#" closed, "." open), the ways asked of cellPath
		h("""
			-- AStarGrid2D.new(): Godot's first values
			function gdAgNew
			  global gdObjects, gdObjectCount
			  add 1 to gdObjectCount
			  put "@" & gdObjectCount into o
			  put "AStarGrid2D" into gdObjects[o]["@class"]
			  put "0,0,0,0" into gdObjects[o]["region"]
			  put "1,1" into gdObjects[o]["cell_size"]
			  put "0,0" into gdObjects[o]["offset"]
			  put 0 into gdObjects[o]["cell_shape"]
			  put 0 into gdObjects[o]["diagonal_mode"]
			  put 0 into gdObjects[o]["default_compute_heuristic"]
			  put 0 into gdObjects[o]["default_estimate_heuristic"]
			  put false into gdObjects[o]["jumping_enabled"]
			  return o
			end gdAgNew""");
		h("""
			-- What the cells were made for: another region, size or shape makes them again (update())
			function gdAgKey n
			  global gdObjects
			  return gdObjects[n]["region"] & "/" & gdObjects[n]["cell_size"] & "/" & gdObjects[n]["offset"] & "/" & gdObjects[n]["cell_shape"]
			end gdAgKey""");
		h("""
			on gdAgUpdate n
			  global gdObjects
			  put gdObjects[n]["size"] into sz
			  if sz is not empty then put "0,0," & item 1 of sz & "," & item 2 of sz into gdObjects[n]["region"]
			  if gdAgKey(n) is gdObjects[n]["@for"] then exit gdAgUpdate
			  put gdAgKey(n) into gdObjects[n]["@for"]
			  put empty into gdObjects[n]["@row"]
			  put empty into gdObjects[n]["@w"]
			  put empty into gdObjects[n]["@map"]
			  put gdObjects[n]["region"] into rg
			  put empty into ln
			  repeat round(item 3 of rg) times
			    put "." after ln
			  end repeat
			  repeat with r = 0 to round(item 4 of rg) - 1
			    put ln into gdObjects[n]["@row"][r]
			  end repeat
			end gdAgUpdate""");
		h("""
			on gdAgClear n
			  global gdObjects
			  put "0,0,0,0" into gdObjects[n]["region"]
			  put empty into gdObjects[n]["size"]
			  put gdAgKey(n) into gdObjects[n]["@for"]
			  put empty into gdObjects[n]["@row"]
			  put empty into gdObjects[n]["@w"]
			  put empty into gdObjects[n]["@map"]
			end gdAgClear""");
		h("""
			function gdAgIn n, p
			  global gdObjects
			  put gdObjects[n]["region"] into rg
			  put item 1 of p - item 1 of rg into c
			  put item 2 of p - item 2 of rg into r
			  return c >= 0 and r >= 0 and c < item 3 of rg and r < item 4 of rg
			end gdAgIn""");
		h("""
			on gdAgSolid n, p, s
			  global gdObjects
			  if not gdAgIn(n, p) or gdAgKey(n) is not gdObjects[n]["@for"] then exit gdAgSolid
			  put gdObjects[n]["region"] into rg
			  put round(item 1 of p - item 1 of rg) + 1 into c
			  put round(item 2 of p - item 2 of rg) into r
			  if s is false then put "." into char c of gdObjects[n]["@row"][r]
			  else put "#" into char c of gdObjects[n]["@row"][r]
			  put empty into gdObjects[n]["@map"]
			end gdAgSolid""");
		h("""
			function gdAgIsSolid n, p
			  global gdObjects
			  if not gdAgIn(n, p) then return false
			  put gdObjects[n]["region"] into rg
			  return char (round(item 1 of p - item 1 of rg) + 1) of gdObjects[n]["@row"][round(item 2 of p - item 2 of rg)] is "#"
			end gdAgIsSolid""");
		h("""
			-- fill_solid_region and fill_weight_scale_region (how: "solid" or "weight")
			on gdAgFill n, q, v, how
			  repeat with y = round(item 2 of q) to round(item 2 of q + item 4 of q) - 1
			    repeat with x = round(item 1 of q) to round(item 1 of q + item 3 of q) - 1
			      if how is "solid" then gdAgSolid n, x & "," & y, v
			      else gdAgWeight n, x & "," & y, v
			    end repeat
			  end repeat
			end gdAgFill""");
		h("""
			on gdAgWeight n, p, w
			  global gdObjects
			  if not gdAgIn(n, p) then exit gdAgWeight
			  if w = 1 and gdObjects[n]["@w"] is not an array then exit gdAgWeight
			  put w into gdObjects[n]["@w"][round(item 1 of p) & "," & round(item 2 of p)]
			end gdAgWeight""");
		h("""
			function gdAgWeightOf n, p
			  global gdObjects
			  put gdObjects[n]["@w"][round(item 1 of p) & "," & round(item 2 of p)] into w
			  if w is empty then return 1
			  return w
			end gdAgWeightOf""");
		h("""
			-- get_point_position(id): where a cell's point is
			function gdAgPos n, p
			  global gdObjects
			  put gdObjects[n]["cell_size"] into sz
			  put gdObjects[n]["offset"] into o
			  put gdObjects[n]["cell_shape"] into sh
			  if sh is 1 then return (item 1 of o + (1 + item 1 of p + item 2 of p) * item 1 of sz / 2) & "," & (item 2 of o + (1 + item 2 of p - item 1 of p) * item 2 of sz / 2)
			  if sh is 2 then return (item 1 of o + (1 + item 1 of p - item 2 of p) * item 1 of sz / 2) & "," & (item 2 of o + (1 + item 1 of p + item 2 of p) * item 2 of sz / 2)
			  return (item 1 of o + item 1 of p * item 1 of sz) & "," & (item 2 of o + item 2 of p * item 2 of sz)
			end gdAgPos""");
		h("""
			-- get_id_path(from, to, partly): the cells of the shortest way, an array; none: empty. Four ways without weights are
			-- cellPath's; the others are searched for here
			function gdAgIds n, a, b, partly
			  global gdObjects
			  if gdAgKey(n) is not gdObjects[n]["@for"] or not gdAgIn(n, a) or not gdAgIn(n, b) then return empty
			  put gdObjects[n]["region"] into rg
			  put round(item 1 of rg) into x0
			  put round(item 2 of rg) into y0
			  put round(item 1 of a) - x0 into c1
			  put round(item 2 of a) - y0 into r1
			  put round(item 1 of b) - x0 into c2
			  put round(item 2 of b) - y0 into r2
			  if char (c1 + 1) of gdObjects[n]["@row"][r1] is "#" then return empty
			  put empty into t
			  if gdObjects[n]["diagonal_mode"] is 1 and gdObjects[n]["@w"] is not an array then
			    if gdObjects[n]["@map"] is empty then
			      put empty into m
			      repeat with r = 0 to round(item 4 of rg) - 1
			        put gdObjects[n]["@row"][r] & return after m
			      end repeat
			      put m into gdObjects[n]["@map"]
			    end if
			    put cellPath(gdObjects[n]["@map"], c1, r1, c2, r2, "#", 4) into t
			    if t is empty and partly is true then
			      put gdAgSearch(n, c1, r1, c2, r2, true) into t
			    end if
			  else
			    put gdAgSearch(n, c1, r1, c2, r2, partly) into t
			  end if
			  put empty into out
			  put 0 into i
			  repeat for each line q in t
			    put (item 1 of q + x0) & "," & (item 2 of q + y0) into out[i]
			    add 1 to i
			  end repeat
			  return out
			end gdAgIds""");
		h("""
			-- get_point_path(from, to, partly): the same cells' points
			function gdAgPoints n, a, b, partly
			  put gdAgIds(n, a, b, partly) into t
			  repeat with i = 0 to gdLen(t) - 1
			    put gdAgPos(n, t[i]) into t[i]
			  end repeat
			  return t
			end gdAgPoints""");
		h("""
			-- The measure of a step or of what is left (0 straight, 1 the sides' sum, 2 eight ways, 3 the longer side)
			function gdAgFar how, dx, dy
			  put abs(dx) into dx
			  put abs(dy) into dy
			  if how is 1 then return dx + dy
			  if how is 2 then return max(dx, dy) + (sqrt(2) - 1) * min(dx, dy)
			  if how is 3 then return max(dx, dy)
			  return sqrt(dx * dx + dy * dy)
			end gdAgFar""");
		h("""
			-- The way as Godot's AStarGrid2D looks for it: the weights, the ways between the sides (diagonal_mode), as far as it
			-- comes when partly; the cells a line each from the region's corner
			function gdAgSearch n, c1, r1, c2, r2, partly
			  global gdObjects
			  put gdObjects[n]["region"] into rg
			  put round(item 1 of rg) into x0
			  put round(item 2 of rg) into y0
			  put round(item 3 of rg) into cols
			  put round(item 4 of rg) into rows
			  put r1 * cols + c1 into k0
			  put r2 * cols + c2 into goal
			  if k0 = goal then return c1 & "," & r1
			  repeat with r = 0 to rows - 1
			    put gdObjects[n]["@row"][r] into rw[r]
			  end repeat
			  if char (c2 + 1) of rw[r2] is "#" and partly is not true then return empty
			  put gdObjects[n]["@w"] into w
			  put w is an array into heavy
			  put gdObjects[n]["diagonal_mode"] into dm
			  put gdObjects[n]["default_compute_heuristic"] into ch
			  put gdObjects[n]["default_estimate_heuristic"] into eh
			  put gdAgFar(ch, 1, 0) into side
			  put gdAgFar(ch, 1, 1) into across
			  put 8 into ways
			  if dm is 1 then put 4 into ways
			  put 0 into g[k0]
			  put -1 into came[k0]
			  put k0 into near
			  put gdAgFar(eh, c2 - c1, r2 - r1) into nearBy
			  -- (a heap: hk its cells, hf how far each is at least)
			  put k0 into hk[0]
			  put nearBy into hf[0]
			  put 1 into hn
			  repeat while hn > 0
			    put hk[0] into k
			    subtract 1 from hn
			    put hk[hn] into vk
			    put hf[hn] into vf
			    put 0 into i
			    repeat while 2 * i + 1 < hn
			      put 2 * i + 1 into m
			      if m + 1 < hn then
			        if hf[m + 1] < hf[m] then add 1 to m
			      end if
			      if hf[m] >= vf then exit repeat
			      put hk[m] into hk[i]
			      put hf[m] into hf[i]
			      put m into i
			    end repeat
			    put vk into hk[i]
			    put vf into hf[i]
			    if done[k] is true then next repeat
			    put true into done[k]
			    put k mod cols into c
			    put k div cols into r
			    put gdAgFar(eh, c2 - c, r2 - r) into e
			    if e < nearBy or e = nearBy and g[k] < g[near] then
			      put k into near
			      put e into nearBy
			    end if
			    if k = goal then exit repeat
			    repeat with d = 1 to ways
			      put c + item d of "1,0,-1,0,1,-1,-1,1" into a
			      put r + item d of "0,1,0,-1,1,1,-1,-1" into b
			      if a < 0 or b < 0 or a >= cols or b >= rows then next repeat
			      if char (a + 1) of rw[b] is "#" then next repeat
			      if d > 4 and dm is not 0 then
			        put char (a + 1) of rw[r] is "#" into s1
			        put char (c + 1) of rw[b] is "#" into s2
			        if s1 and s2 or dm is 3 and (s1 or s2) then next repeat
			      end if
			      put b * cols + a into t
			      if done[t] is true then next repeat
			      if d > 4 then put across into far
			      else put side into far
			      if heavy then
			        put w[(a + x0) & "," & (b + y0)] into ww
			        if ww is not empty then put far * ww into far
			      end if
			      add g[k] to far
			      if g[t] is not empty then
			        if far >= g[t] then next repeat
			      end if
			      put far into g[t]
			      put k into came[t]
			      put far + gdAgFar(eh, c2 - a, r2 - b) into f
			      put hn into i
			      add 1 to hn
			      repeat while i > 0
			        put (i - 1) div 2 into m
			        if hf[m] <= f then exit repeat
			        put hk[m] into hk[i]
			        put hf[m] into hf[i]
			        put m into i
			      end repeat
			      put t into hk[i]
			      put f into hf[i]
			    end repeat
			  end repeat
			  if done[goal] is true then put goal into k
			  else if partly is true then put near into k
			  else return empty
			  put empty into out
			  repeat while k >= 0
			    put (k mod cols) & "," & (k div cols) & return before out
			    put came[k] into k
			  end repeat
			  delete last char of out
			  return out
			end gdAgSearch""");
		// ---- NavigationAgent2D: its way through the card's walkable shapes (walkPath2D), where it is on it
		h("""
			-- target_position = p: a new way, asked for at the next question
			on gdNavTarget n, p
			  global gdObjects
			  put p into gdObjects[n]["target_position"]
			  put true into gdObjects[n]["@navNew"]
			  put false into gdObjects[n]["@navEnd"]
			  put false into gdObjects[n]["@navThere"]
			  put false into gdObjects[n]["@navLast"]
			end gdNavTarget""");
		h("""
			-- The points of a way from a to b (an array): through the walkable shapes and round the obstacles of the card, for a
			-- sprite as small as a point; to the nearest place that can be reached when b cannot
			function gdNavPath a, b
			  global gdNavWalker
			  put false into ok
			  if gdNavWalker is not empty then put there is a sprite id gdNavWalker into ok
			  if not ok then
			    spawn sprite "gdNavWalker"
			    put word 3 of it into gdNavWalker
			    set the visible of sprite id gdNavWalker to false
			    set the hitBox of sprite id gdNavWalker to "-0.5,-0.5,0.5,0.5"
			  end if
			  set the loc of sprite id gdNavWalker to item 1 to 2 of a
			  put walkPoint2D(item 1 of b, item 2 of b, 1, 1) into q
			  if q is empty then return empty
			  put the long id of sprite id gdNavWalker into me2
			  put walkPath2D(me2, item 1 of q, item 2 of q) into t
			  if t is empty then
			    -- (a place apart: towards it as near as there is a way)
			    put gdVLen(gdVSub(a, q)) into far
			    put max(8, far / 24) into st
			    put st into s
			    repeat while s < far and t is empty
			      put gdVAdd(q, gdVMul(gdVSub(a, q), s / far)) into p
			      put walkPoint2D(item 1 of p, item 2 of p, 1, 1) into p
			      put walkPath2D(me2, item 1 of p, item 2 of p) into t
			      add st to s
			    end repeat
			  end if
			  put empty into out
			  put 0 into i
			  repeat for each line p in t
			    put p into out[i]
			    add 1 to i
			  end repeat
			  return out
			end gdNavPath""");
		h("""
			-- The nearest point of the ground (NavigationServer2D.map_get_closest_point)
			function gdNavNear p
			  put walkPoint2D(item 1 of p, item 2 of p, 1, 1) into q
			  if q is empty then return p
			  return q
			end gdNavNear""");
		h("""
			-- How far a point is from the line a b
			function gdNavOff p, a, b
			  put gdVSub(b, a) into d
			  put (item 1 of d) ^ 2 + (item 2 of d) ^ 2 into l
			  if l = 0 then return gdVLen(gdVSub(p, a))
			  put ((item 1 of p - item 1 of a) * item 1 of d + (item 2 of p - item 2 of a) * item 2 of d) / l into u
			  return gdVLen(gdVSub(p, gdVAdd(a, gdVMul(d, max(0, min(1, u))))))
			end gdNavOff""");
		h("""
			-- Where the agent is on its way now (Godot asks the same at each question): a new way when the target is another or it
			-- has strayed, the points it has come to passed, then the target reached and the way at its end told
			on gdNavStep n
			  global gdObjects
			  put gdObjects[n]["target_position"] into goal
			  if goal is empty then exit gdNavStep
			  put gdNGlobal(gdObjects[n]["@parent"]) into p
			  if goal is not gdObjects[n]["@navFor"] and gdObjects[n]["@navNew"] is not true then gdNavTarget n, goal
			  put gdObjects[n]["@navI"] into i
			  put gdObjects[n]["@navNew"] is true into anew
			  if not anew and i > 0 and gdObjects[n]["@navEnd"] is not true then
			    put gdNavOff(p, gdObjects[n]["@navPath"][i - 1], gdObjects[n]["@navPath"][i]) >= gdObjects[n]["path_max_distance"] into anew
			  end if
			  if anew then
			    put false into gdObjects[n]["@navNew"]
			    put goal into gdObjects[n]["@navFor"]
			    put gdNavPath(p, goal) into gdObjects[n]["@navPath"]
			    put 0 into gdObjects[n]["@navI"]
			    put p into gdObjects[n]["@navWas"]
			    put false into gdObjects[n]["@navLast"]
			    gdNEmit n, "path_changed"
			  end if
			  put gdLen(gdObjects[n]["@navPath"]) into many
			  if many < 1 or gdObjects[n]["@navEnd"] is true then exit gdNavStep
			  -- (a point the step before went past is come to as well: a frame may be longer than Godot's)
			  put gdObjects[n]["@navWas"] into was
			  put p into gdObjects[n]["@navWas"]
			  put gdObjects[n]["path_desired_distance"] into near
			  repeat while gdObjects[n]["@navLast"] is not true
			    put gdObjects[n]["@navI"] into i
			    put gdObjects[n]["@navPath"][i] into q
			    if gdNavOff(q, was, p) >= near then exit repeat
			    if i >= many - 1 then put true into gdObjects[n]["@navLast"]
			    else put i + 1 into gdObjects[n]["@navI"]
			    if gdObjects[n]["@sig/waypoint_reached"] is an array then gdNEmit n, "waypoint_reached", gdDict("position", q)
			  end repeat
			  if gdNavOff(goal, was, p) < gdObjects[n]["target_desired_distance"] then
			    put true into gdObjects[n]["@navThere"]
			    put true into gdObjects[n]["@navEnd"]
			    gdNEmit n, "target_reached"
			    gdNEmit n, "navigation_finished"
			  else if gdObjects[n]["@navLast"] is true then
			    if gdVLen(gdVSub(gdObjects[n]["@navPath"][many - 1], goal)) > gdObjects[n]["target_desired_distance"] then
			      put true into gdObjects[n]["@navEnd"]
			      gdNEmit n, "navigation_finished"
			    end if
			  end if
			end gdNavStep""");
		h("""
			function gdNavDone n
			  global gdObjects
			  gdNavStep n
			  return gdObjects[n]["@navEnd"] is not false
			end gdNavDone""");
		h("""
			-- get_next_path_position(): the next point of the way (where it is when there is none)
			function gdNavNext n
			  global gdObjects
			  gdNavStep n
			  put gdObjects[n]["@navPath"] into t
			  if gdLen(t) < 1 then return gdNGlobal(gdObjects[n]["@parent"])
			  return t[gdObjects[n]["@navI"]]
			end gdNavNext""");
		h("""
			-- get_final_position(): where the way ends
			function gdNavFinal n
			  global gdObjects
			  gdNavStep n
			  put gdObjects[n]["@navPath"] into t
			  if gdLen(t) < 1 then return "0,0"
			  return t[gdLen(t) - 1]
			end gdNavFinal""");
		h("""
			-- How many pixels the way is from its first point to its last
			function gdNavLength n
			  global gdObjects
			  gdNavStep n
			  put gdObjects[n]["@navPath"] into t
			  put 0 into l
			  repeat with i = 1 to gdLen(t) - 1
			    add gdVLen(gdVSub(t[i], t[i - 1])) to l
			  end repeat
			  return l
			end gdNavLength""");
		// ---- TileMapLayer of a card's scene
		h("""
			-- The cells of a tile layer of the scene: "column,row,source,atlas column,atlas row", with spaces between them
			on gdTlFill n, t
			  global gdObjects
			  repeat for each word w in t
			    put item 3 to 5 of w into gdObjects[n]["@cells"][item 1 to 2 of w]
			  end repeat
			end gdTlFill""");
	}
}
