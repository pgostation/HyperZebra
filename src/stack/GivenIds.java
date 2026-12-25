import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.List;

/**
 * The ids a change gives, noted and given again: hz mcp's 3D tools (HzMcpAuthoring) make models, emitters and scenes on the
 * working copy while the ids are noted, and make them again on the stack as its file has it (save_stack, reset_stack)
 * with the same ids, so that a node's key (card:3001:node3D:12) names the same node in both. Runs may have given other ids
 * in the working copy meanwhile (a game spawning nodes), so the ids "the next one" would give there are not the file's.
 * <p>
 * The same for new_part's 2D kinds: shapes (OCardBase.newPartId), panels (OCardBase.newPanel), sprites, tile and picture
 * layers and emitters (SpriteLayer.nextId) and tilesets (TileLayers.createTileset) take their part ids from here too.
 * <p>
 * Used on the script thread only. Off unless hz mcp records or replays: Scene3DPart.newNodeId, OCardBase.newPartId (a
 * preset's boards are buttons) and the others then give their ids as always.
 */
final class GivenIds {
	private GivenIds() {}

	/** recording: the node ids and part ids given, in order (null: not recording) */
	private static List<Integer> nodes, parts;
	/** replaying: the ids to give again, in order (null: not replaying) */
	private static ArrayDeque<Integer> nodesAgain, partsAgain;

	/** Starts noting the ids given */
	static void record() { nodes = new ArrayList<>(); parts = new ArrayList<>(); nodesAgain = null; partsAgain = null; }

	/** Starts giving these ids again (in their order) */
	static void replay(List<Integer> nodeIds, List<Integer> partIds) {
		nodes = null; parts = null;
		nodesAgain = new ArrayDeque<>(nodeIds);
		partsAgain = new ArrayDeque<>(partIds);
	}

	/** Stops; the ids noted since record(): {node ids, part ids} (empty lists when replaying) */
	static List<List<Integer>> stop() {
		List<List<Integer>> out = List.of(nodes == null ? List.of() : List.copyOf(nodes), parts == null ? List.of() : List.copyOf(parts));
		nodes = null; parts = null; nodesAgain = null; partsAgain = null;
		return out;
	}

	/** The node id to give again (null: none, give one as always) */
	static Integer nodeAgain() { return nodesAgain == null ? null : nodesAgain.poll(); }
	/** The part id to give again (null: none, give one as always) */
	static Integer partAgain() { return partsAgain == null ? null : partsAgain.poll(); }

	/** A node id was given */
	static void gaveNode(int id) { if (nodes != null) nodes.add(id); }
	/** A part id was given */
	static void gavePart(int id) { if (parts != null) parts.add(id); }
}
