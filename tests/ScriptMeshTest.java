import java.nio.file.Files;
import java.nio.file.Path;

/**
 * Meshes a script builds (3D-BASIC-SPEC-ja.md §6.3, 0.2): ScriptMesh's vertices, triangles, normals, UVs and slots, its lines,
 * its checks, its .glb (read back the same, triangle order and slots kept, and a glTF other readers take); then in the
 * player's loop: create model3D … from mesh, add vertex / add triangle (it is the number), the vertices and triangles
 * properties, a click on the mesh, a second slot's material3D, saved under assets/3d and opened again, duplicate, back to a
 * primitive, the errors.
 */
public class ScriptMeshTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	public static void main(String[] args) throws Exception {
		ScriptMesh m = new ScriptMesh();
		check(m.addVertex(new float[]{0,0,0}, null, null) == 1 && m.addVertex(new float[]{1,0,0}, null, null) == 2, "vertices numbered from 1");
		m.addVertex(new float[]{1,1,0}, null, null); m.addVertex(new float[]{0,1,0}, null, null);
		check(m.addTriangle(0, 1, 2, 0) == 1 && m.addTriangle(0, 2, 3, 1) == 2, "triangles numbered from 1");
		check(m.verticesText().equals("0,0,0\n1,0,0\n1,1,0\n0,1,0"), "vertices as lines: " + m.verticesText());
		check(m.trianglesText().equals("1,2,3\n1,3,4,2"), "triangles as lines (the slot when not 1): " + m.trianglesText());
		check(m.slotCount() == 2 && m.normals == null, "two slots; normals made by the renderer");
		Render3DScene.Mesh drawn = m.mesh();
		check(drawn.triangleCount() == 2 && Math.abs(drawn.normals[2] - 1) < 1e-5, "drawn with normals from the faces (+Z)");
		boolean refused = false;
		try { m.addTriangle(0, 1, 9, 0); } catch (xTalkException e) { refused = true; }
		check(refused, "a triangle past the vertices is refused");
		refused = false;
		try { m.setVertices("0,0,0\n1,0,0"); } catch (xTalkException e) { refused = true; }
		check(refused && m.vertexCount() == 4, "fewer vertices than the triangles use: refused, unchanged");
		refused = false;
		try { m.setTriangles("1,2"); } catch (xTalkException e) { refused = true; }
		check(refused, "a triangle line needs three numbers");

		// interleaved slots, normals and UVs through the .glb
		m.setTriangles("1,2,3,2\n1,3,4\n2,3,4,2");
		m.setNormals("0,0,1\n0,0,1\n0,0,1\n0,0,1");
		m.setUvs("0,0\n1,0\n1,1\n0,1");
		byte[] glb = m.toGlb();
		check(java.util.Arrays.equals(glb, m.copy().toGlb()), "the same mesh, the same bytes");
		ScriptMesh back = ScriptMesh.fromGlb(glb);
		check(back.verticesText().equals(m.verticesText()) && back.trianglesText().equals(m.trianglesText()), "read back the same, triangle order kept: " + back.trianglesText());
		check(back.normalsText().equals(m.normalsText()) && back.uvsText().equals(m.uvsText()), "normals and UVs kept");
		GltfReader.Model other = GltfReader.read(glb, null);
		check(other.mesh.triangleCount() == 3 && other.materialNames.size() == 2, "a glTF file other programs can read: " + other.mesh.triangleCount());
		ScriptMesh empty = ScriptMesh.fromGlb(new ScriptMesh().toGlb());
		check(empty.vertexCount() == 0 && empty.triangleCount() == 0, "an empty mesh too");
		m.addVertex(new float[]{2,2,2}, null, null);
		check(m.normals == null && m.uvs.length == 10, "a vertex without a normal: the normals made again; UVs get 0,0");

		player();
		System.out.println("ScriptMeshTest ok");
	}

	private static String fn(PlayerSim sim, String expression) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + expression);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + expression + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static String error(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++) if (sim.posts.get(i).startsWith("answer:") || sim.posts.get(i).toLowerCase().contains("error")) return sim.posts.get(i);
		return null;
	}
	private static boolean hits(PlayerSim sim, String point) {
		String[] xy = fn(sim, "screenLoc3D(" + point + ")").split(",");
		sim.click(Integer.parseInt(xy[0]), Integer.parseInt(xy[1]));
		sim.turns(5);
		return fn(sim, "clickNode3D()").startsWith("model3D");
	}

	private static void player() throws Exception {
		Path dir = Files.createTempDirectory("hz-script-mesh");
		Path folder = dir.resolve("Meshes.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		OStack stack = HZ.stack();
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		String cardId = fn(sim, "the id of this card");
		msg(sim, "create scene3D \"Stage\"");
		msg(sim, "set the rect of scene3D \"Stage\" to 0,0,320,240");
		msg(sim, "set the position of camera3D 1 to 0,3,4");
		msg(sim, "lookAt camera3D 1 toward 0,0,0");
		msg(sim, "create model3D \"Roof\" from mesh");
		check(fn(sim, "the primitive of model3D \"Roof\"").equals("mesh") && fn(sim, "the vertices of model3D \"Roof\"").isEmpty(), "an empty mesh");
		// a 2 x 2 square on the floor, facing up, two triangles: the second in slot 2
		msg(sim, "add vertex -1,0,-1 to model3D \"Roof\"");
		msg(sim, "add vertex -1,0,(0.5*2) to model3D \"Roof\"");
		msg(sim, "put 1 into x");
		msg(sim, "add vertex x,0,1 normal 0,1,0 to model3D \"Roof\"");
		msg(sim, "add vertex 1,0,-1 uv 1,0 to model3D \"Roof\"");
		check(fn(sim, "it").equals("4"), "it: the vertex's number");
		check(fn(sim, "the vertices of model3D \"Roof\"").equals("-1,0,-1\n-1,0,1\n1,0,1\n1,0,-1"), "expressions in the items: " + fn(sim, "the vertices of model3D \"Roof\""));
		msg(sim, "add triangle 1,2,3 to model3D \"Roof\"");
		msg(sim, "add triangle 1,3,4,2 to model3D \"Roof\"");
		check(fn(sim, "it").equals("2"), "it: the triangle's number");
		check(fn(sim, "the triangles of model3D \"Roof\"").equals("1,2,3\n1,3,4,2"), "the triangles");
		check(hits(sim, "-0.5,0,0.5") && hits(sim, "0.5,0,-0.5") && !hits(sim, "1.5,0,0"), "both triangles take clicks, beside them nothing");
		msg(sim, "set the color of model3D \"Roof\" to 255,0,0");
		msg(sim, "set the color of material3D 2 of model3D \"Roof\" to 0,0,255");
		java.awt.image.BufferedImage pic = null;
		for (OShape s : stack.curCard.shapeList) if (s.scene3d != null) pic = s.scene3d.picture(320, 240);
		String[] a = fn(sim, "screenLoc3D(-0.5,0,0.5)").split(","), b = fn(sim, "screenLoc3D(0.5,0,-0.5)").split(",");
		int ca = pic.getRGB(Integer.parseInt(a[0]), Integer.parseInt(a[1])), cb = pic.getRGB(Integer.parseInt(b[0]), Integer.parseInt(b[1]));
		check((ca >> 16 & 255) > 2 * (ca & 255) && (cb & 255) > 2 * (cb >> 16 & 255), "slot 1 red, slot 2 blue: " + Integer.toHexString(ca) + " " + Integer.toHexString(cb));

		String e = error(sim, "add triangle 1,2,9 to model3D \"Roof\"");
		check(e != null && e.contains("9"), "a triangle past the vertices: " + e);
		e = error(sim, "set the vertices of model3D \"Roof\" to \"0,0,0\"");
		check(e != null, "fewer vertices than the triangles use: " + e);
		msg(sim, "set the vertices of model3D \"Roof\" to \"-1,0,-1\" & return & \"-1,0,1\" & return & \"1,0,1\" & return & \"1,0.5,-1\"");
		check(fn(sim, "the normals of model3D \"Roof\"").isEmpty(), "the same count: normals made from the faces now");

		// a model made into a mesh by its vertices, and back to a primitive
		msg(sim, "create model3D \"Box\"");
		msg(sim, "set the vertices of model3D \"Box\" to \"0,0,0\" & return & \"1,0,0\" & return & \"0,1,0\"");
		msg(sim, "set the triangles of model3D \"Box\" to \"1,2,3\"");
		check(fn(sim, "the primitive of model3D \"Box\"").equals("mesh"), "setting vertices makes a mesh");
		msg(sim, "set the primitive of model3D \"Box\" to \"box 0.2,0.2,0.2\"");
		check(fn(sim, "the vertices of model3D \"Box\"").isEmpty() && fn(sim, "the primitive of model3D \"Box\"").startsWith("box"), "a primitive again");
		msg(sim, "duplicate model3D \"Roof\"");
		msg(sim, "set the name of model3D 3 to \"Copy\"");
		msg(sim, "add vertex 5,5,5 to model3D \"Copy\"");
		check(fn(sim, "the number of lines of the vertices of model3D \"Roof\"").equals("4") && fn(sim, "the number of lines of the vertices of model3D \"Copy\"").equals("5"), "a copy's mesh is its own");

		// saved: a .glb under assets/3d; opened again the same
		String roofV = fn(sim, "the vertices of model3D \"Roof\""), roofT = fn(sim, "the triangles of model3D \"Roof\"");
		check(stack.saveXML != null ? stack.saveXML.saveIfNeeded() : XMLwrite.withoutAutosave(stack).saveStackNow(), "saved");
		String xml = new String(Files.readAllBytes(folder.resolve("_stack.xml")), java.nio.charset.StandardCharsets.UTF_8);
		java.util.regex.Matcher mm = java.util.regex.Pattern.compile("meshAsset=\"(assets/3d/[0-9a-f]{64}\\.glb)\"").matcher(xml);
		check(mm.find() && Files.isRegularFile(folder.resolve(mm.group(1))), "kept as a .glb under assets/3d");
		check(xml.contains("mesh=\"script\""), "marked as a script's mesh");
		sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "go " + cardId);
		check(fn(sim, "the vertices of model3D \"Roof\"").equals(roofV) && fn(sim, "the triangles of model3D \"Roof\"").equals(roofT), "the mesh comes back");
		check(fn(sim, "the color of material3D 2 of model3D \"Roof\"").equals("0,0,255"), "its slot's colour too");
		check(hits(sim, "-0.5,0,0.5"), "and takes clicks");
	}
}
