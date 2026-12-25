/**
 * A toon outline follows a posed mesh in place (Scene3DFigures.reposeOutline): the same arrays as the outline made at first,
 * filled as withOutline would make them for the new pose, and the version moved on (the renderer refills its buffers).
 * Before, a new outline mesh was made each frame an animated model was drawn: the GPU cache and the hit-test trees kept
 * every frame's copy (the Kyoto RPG sample's boy and cat: about 1 GB in a minute).
 */
public class OutlineReposeTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) {
		Render3DScene.Mesh m = Primitives3D.sphere(1, 16, 10).posable();
		Render3DScene.Node r = new Render3DScene.Node();
		r.mesh = m;
		Render3DScene.Material look = Scene3DFigures.outlineMaterial(0x202020);
		Render3DScene.Mesh out = Scene3DFigures.withOutline(m, r, 0.03f, look);
		float[] pos = out.positions, nrm = out.normals;
		int[] idx = out.indices;
		int before = out.version;

		// a new pose: every vertex moved and its normal turned
		for (int v = 0; v < m.vertexCount(); v++) {
			m.positions[v * 3] += 0.5f; m.positions[v * 3 + 1] *= 1.3f;
			float nx = m.normals[v * 3], nz = m.normals[v * 3 + 2];
			m.normals[v * 3] = nz; m.normals[v * 3 + 2] = -nx;
		}
		m.moved();
		Scene3DFigures.reposeOutline(m, out, 0.03f);
		Render3DScene.Mesh fresh = Scene3DFigures.withOutline(m, r, 0.03f, look);
		check(out.positions == pos && out.normals == nrm && out.indices == idx, "the same arrays (no new mesh each frame)");
		check(out.version != before, "the version moved on (the renderer uploads it again)");
		check(java.util.Arrays.equals(out.positions, fresh.positions), "positions as a new outline would have them");
		check(java.util.Arrays.equals(out.normals, fresh.normals), "normals as a new outline would have them");
		check(java.util.Arrays.equals(out.indices, fresh.indices), "the triangles unchanged");
		System.out.println("OutlineReposeTest ok");
	}
}
