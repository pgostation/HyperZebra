/**
 * The graphics card's copies kept between frames (Wgpu3dRenderer): nodes sharing a primitive's geometry
 * (ONode3D.sharedPrimitiveMesh) drawn with their own colours as the software renderer draws them; a texture changed at
 * every frame and meshes made and dropped for over 1000 frames stay right and leave the caches bounded (the sweep).
 * Skipped where there is no graphics card renderer.
 */
public class Gpu3DCacheTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }

	private static int differing(int[] a, int[] b) {
		int n = 0;
		for (int i = 0; i < a.length; i++) {
			int x = a[i], y = b[i];
			if (Math.abs((x >> 16 & 255) - (y >> 16 & 255)) > 24 || Math.abs((x >> 8 & 255) - (y >> 8 & 255)) > 24 || Math.abs((x & 255) - (y & 255)) > 24) n++;
		}
		return n;
	}
	private static int cached(Renderer3D r, String field) throws Exception {
		java.lang.reflect.Field f = r.getClass().getDeclaredField(field);
		f.setAccessible(true);
		return ((java.util.Map<?, ?>) f.get(r)).size();
	}

	public static void main(String[] args) throws Exception {
		Renderer3D gpu = Renderer3D.openGpu();
		if (gpu == null) { TestSkip.whole("no GPU: " + Renderer3D.gpuUnavailableReason()); return; }
		Renderer3D soft = Renderer3D.software();
		int w = 160, h = 120;
		Render3DScene s = new Render3DScene();
		s.background = 0xff202830;
		s.camera.position = new float[]{0, 0, 6};
		Render3DScene.Light sun = new Render3DScene.Light();
		sun.direction = new float[]{-0.3f, -1, -0.5f};
		s.lights.add(sun);
		// twelve boxes on one shared geometry, each its own colour (its own mesh's slot)
		Render3DScene.Mesh first = null;
		for (int i = 0; i < 12; i++) {
			Render3DScene.Node n = new Render3DScene.Node();
			n.mesh = ONode3D.sharedPrimitiveMesh("box 0.3,0.3,0.3");
			Render3DScene.Material m = new Render3DScene.Material();
			m.baseColor = new float[]{(i % 3) / 2f, (i / 3 % 2), (i % 4) / 3f, 1};
			n.mesh.slots.add(m);
			n.world = Math3D.trs(new float[]{(i % 4) * 1.2f - 1.8f, (i / 4) * 1.2f - 1.2f, 0}, Math3D.quatFromEuler(20 + i * 7, 30 + i * 11, 0), new float[]{1, 1, 1});
			s.nodes.add(n);
			if (first == null) first = n.mesh;
			else check(n.mesh != first && n.mesh.positions == first.positions, "own meshes on one geometry");
		}
		int[] a = new int[w * h], b = new int[w * h];
		gpu.render(s, w, h, a);
		soft.render(s, w, h, b);
		int off = differing(a, b);
		check(off < w * h / 50, "shared geometry, own colours: as the software draws them (" + off + " pixels off)");

		// a textured plane whose picture changes at every frame, and a new mesh every frame (the old ones dropped)
		Render3DScene.Node plane = new Render3DScene.Node();
		plane.mesh = ONode3D.primitiveMesh("plane 1,1,1,1");
		Render3DScene.Material pm = new Render3DScene.Material();
		int[] texels = new int[16 * 16];
		pm.baseTexture = new Render3DScene.Texture(16, 16, texels);
		pm.unlit = true;
		plane.mesh.slots.add(pm);
		plane.world = Math3D.trs(new float[]{0, 0, 1}, Math3D.quatFromEuler(90, 0, 0), new float[]{1, 1, 1});
		s.nodes.add(plane);
		Render3DScene.Node extra = new Render3DScene.Node();
		extra.world = Math3D.trs(new float[]{2.2f, 1.4f, 0}, new float[]{0, 0, 0, 1}, new float[]{1, 1, 1});
		s.nodes.add(extra);
		for (int f = 0; f < 1300; f++) {
			java.util.Arrays.fill(texels, 0xff000000 | (f * 37 & 255) << 16 | (f * 11 & 255) << 8 | 0x40);
			pm.baseTexture.version++;
			extra.mesh = Primitives3D.sphere(0.3f + (f % 5) * 0.01f, 8, 6);
			extra.mesh.slots.add(new Render3DScene.Material());
			gpu.render(s, w, h, a);
		}
		soft.render(s, w, h, b);
		off = differing(a, b);
		check(off < w * h / 50, "after 1300 frames of changes: still as the software draws it (" + off + " pixels off)");
		int meshes = cached(gpu, "meshes"), groups = cached(gpu, "materials"), textures = cached(gpu, "textures");
		int sweep = gpu.getClass().getDeclaredField("SWEEP_FRAMES").getInt(null);
		check(meshes <= 2 * sweep + 10 && meshes < 1300, "meshes no frame uses any more go (every " + sweep + " frames, those unused that long): " + meshes);
		check(groups <= 20 && textures <= 20, "bind groups and textures stay few: " + groups + ", " + textures);
		gpu.close();
		soft.close();
		System.out.println("GPU caches: " + meshes + " meshes, " + groups + " bind groups, " + textures + " textures kept after 1300 frames");
		System.out.println("Gpu3DCacheTest ok");
	}
}
