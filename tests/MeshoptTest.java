import java.io.ByteArrayOutputStream;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;

/**
 * glTF meshopt compression (EXT_meshopt_compression, MeshoptDecoder, 3D-BASIC-SPEC-ja.md §6.2): streams made by hand from
 * the extension's description — attributes in each byte-group mode (zeros, 2-bit with an odd value after, 4-bit, whole
 * bytes), triangles from a fresh one, a shared edge and a free index, an index sequence, the octahedral, quaternion and
 * exponential filters, a broken stream refused with a message; then a .glb whose positions and triangles are compressed,
 * read like any other.
 */
public class MeshoptTest {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static int zz(int d) { return ((d << 1) ^ (d >> 31)) & 255; }

	public static void main(String[] args) {
		attributes();
		triangles();
		sequence();
		filters();
		broken();
		glb();
		System.out.println("MeshoptTest ok");
	}

	static void attributes() {
		// three vertices of four bytes; the first's baseline in the tail is 10,20,30,40
		ByteArrayOutputStream s = new ByteArrayOutputStream();
		s.write(0xa0);
		// byte 0: 2-bit group (2,2 then 3 = the odd one, written after)
		s.write(0x01); s.writeBytes(new byte[]{(byte) 0xAC, 0, 0, 0}); s.write(3);
		// byte 1: 4-bit group (4,4,7)
		s.write(0x02); s.writeBytes(new byte[]{0x44, 0x70, 0, 0, 0, 0, 0, 0});
		// byte 2: whole bytes (6,6,11)
		s.write(0x03); byte[] g = new byte[16]; g[0] = 6; g[1] = 6; g[2] = 11; s.writeBytes(g);
		// byte 3: whole bytes (8,8,15)
		s.write(0x03); g = new byte[16]; g[0] = 8; g[1] = 8; g[2] = 15; s.writeBytes(g);
		byte[] tail = new byte[32]; tail[28] = 10; tail[29] = 20; tail[30] = 30; tail[31] = 40;
		s.writeBytes(tail);
		byte[] out = MeshoptDecoder.decode(s.toByteArray(), 0, s.size(), 3, 4, "ATTRIBUTES", "NONE");
		int[] want = {11, 22, 33, 44, 12, 24, 36, 48, 10, 20, 30, 40};
		for (int i = 0; i < want.length; i++) check((out[i] & 255) == want[i], "attribute byte " + i + ": " + (out[i] & 255) + " not " + want[i]);
		// a zeros group: a vertex the same as the baseline
		s = new ByteArrayOutputStream();
		s.write(0xa0);
		for (int k = 0; k < 4; k++) s.write(0x00);
		s.writeBytes(tail);
		out = MeshoptDecoder.decode(s.toByteArray(), 0, s.size(), 1, 4, "ATTRIBUTES", null);
		check((out[0] & 255) == 10 && (out[3] & 255) == 40, "a zeros group gives the baseline");
	}

	static void triangles() {
		// (0,1,2) fresh; (2,1,3) on the edge 2-1 with the next vertex; (3,1,7) on the edge 3-1 with a free index 7
		byte[] table = {0x00, 0x76, (byte) 0x87, 0x56, 0x67, 0x78, (byte) 0xa9, (byte) 0x86, 0x65, (byte) 0x89, 0x68, (byte) 0x98, 0x01, 0x69, 0, 0};
		ByteArrayOutputStream s = new ByteArrayOutputStream();
		s.write(0xe0);
		s.write(0xf0); s.write(0x10); s.write(0x1f);
		s.write(zz(7));
		s.writeBytes(table);
		byte[] out = MeshoptDecoder.decode(s.toByteArray(), 0, s.size(), 9, 2, "TRIANGLES", null);
		ByteBuffer b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
		int[] want = {0, 1, 2, 2, 1, 3, 3, 1, 7};
		for (int i = 0; i < 9; i++) { int v = b.getShort(i * 2) & 0xffff; check(v == want[i], "index " + i + ": " + v + " not " + want[i]); }
		// version 1: 13 and 14 are the last free index -1 and +1
		s = new ByteArrayOutputStream();
		s.write(0xe1);
		s.write(0xf0); s.write(0x10); s.write(0x1f); s.write(0x3e); // (the last: the edge 7-1 … with last+1 = 8)
		s.write(zz(7));
		s.writeBytes(table);
		out = MeshoptDecoder.decode(s.toByteArray(), 0, s.size(), 12, 4, "TRIANGLES", null);
		b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
		check(b.getInt(9 * 4 + 8) == 8, "version 1: one past the last free index: " + b.getInt(9 * 4 + 8));
	}

	static void sequence() {
		ByteArrayOutputStream s = new ByteArrayOutputStream();
		s.write(0xd0);
		// 5, 6 from baseline 0; 100 from baseline 1; 4 from baseline 0
		s.write(zz(5) << 1); s.write(zz(1) << 1);
		int v = (zz(100) << 1) | 1; // 401: two bytes
		s.write((v & 127) | 128); s.write(v >> 7);
		s.write(zz(-2) << 1);
		s.writeBytes(new byte[4]);
		byte[] out = MeshoptDecoder.decode(s.toByteArray(), 0, s.size(), 4, 4, "INDICES", null);
		ByteBuffer b = ByteBuffer.wrap(out).order(ByteOrder.LITTLE_ENDIAN);
		check(b.getInt(0) == 5 && b.getInt(4) == 6 && b.getInt(8) == 100 && b.getInt(12) == 4, "an index sequence: " + b.getInt(0) + "," + b.getInt(4) + "," + b.getInt(8) + "," + b.getInt(12));
	}

	static void filters() {
		byte[] e = {6, 0, 0, (byte) 0xFE, 3, 0, 0, 1};
		MeshoptDecoder.exponential(e, 1, 8);
		ByteBuffer b = ByteBuffer.wrap(e).order(ByteOrder.LITTLE_ENDIAN);
		check(b.getFloat(0) == 1.5f && b.getFloat(4) == 6f, "exponential: 6·2⁻² and 3·2¹: " + b.getFloat(0) + "," + b.getFloat(4));
		byte[] o = {0, 0, 127, 0, 64, 0, 127, 5};
		MeshoptDecoder.octahedral(o, 2, 4);
		check(o[0] == 0 && o[1] == 0 && o[2] == 127, "octahedral straight up");
		double l = Math.sqrt(o[4] * o[4] + o[5] * o[5] + o[6] * o[6]);
		check(Math.abs(l - 127) < 1.5 && o[4] > 0 && o[6] > 0 && o[7] == 5, "octahedral leaning: unit at full scale, w kept: " + o[4] + "," + o[5] + "," + o[6] + " " + l);
		byte[] q = new byte[8];
		q[6] = (byte) 0xff; q[7] = 0x7f; // (the largest left out is w: 3; the scale 32767)
		MeshoptDecoder.quaternion(q, 1, 8);
		b = ByteBuffer.wrap(q).order(ByteOrder.LITTLE_ENDIAN);
		check(b.getShort(0) == 0 && b.getShort(2) == 0 && b.getShort(4) == 0 && b.getShort(6) == 32767, "quaternion: the identity");
	}

	static void broken() {
		String m = null;
		try { MeshoptDecoder.decode(new byte[]{(byte) 0xa0, 3}, 0, 2, 3, 4, "ATTRIBUTES", null); } catch (ModelError x) { m = x.getMessage(); }
		check(m != null, "a cut-short stream is refused");
		m = null;
		byte[] v1 = new byte[64]; v1[0] = (byte) 0xa1;
		try { MeshoptDecoder.decode(v1, 0, 64, 1, 4, "ATTRIBUTES", null); } catch (ModelError x) { m = x.getMessage(); }
		check(m != null && m.contains("version"), "a newer attribute version is named: " + m);
		m = null;
		try { MeshoptDecoder.decode(new byte[40], 0, 40, 1, 3, "ATTRIBUTES", null); } catch (ModelError x) { m = x.getMessage(); }
		check(m != null, "a stride not a multiple of 4 is refused");
	}

	/** attributes encoded with whole-byte groups only (each byte's deltas from the vertex before, the first from itself) */
	static byte[] encodeRaw(byte[] data, int count, int stride) {
		ByteArrayOutputStream s = new ByteArrayOutputStream();
		s.write(0xa0);
		int block = Math.min((8192 / stride) & ~15, 256);
		int[] last = new int[stride];
		for (int k = 0; k < stride; k++) last[k] = data[k] & 255;
		for (int first = 0; first < count; first += block) {
			int n = Math.min(block, count - first), aligned = (n + 15) & ~15;
			for (int k = 0; k < stride; k++) {
				int groups = aligned / 16;
				for (int h = 0; h < (groups + 3) / 4; h++) {
					int hb = 0;
					for (int q = 0; q < 4 && h * 4 + q < groups; q++) hb |= 3 << (q * 2);
					s.write(hb);
				}
				int p = last[k];
				for (int i = 0; i < aligned; i++) {
					if (i < n) { int v = data[(first + i) * stride + k] & 255; s.write(zz((byte) (v - p))); p = v; }
					else s.write(0);
				}
				last[k] = p;
			}
		}
		byte[] tail = new byte[Math.max(32, stride)];
		for (int k = 0; k < stride; k++) tail[tail.length - stride + k] = data[k];
		s.writeBytes(tail);
		return s.toByteArray();
	}

	static void glb() {
		// a quad (four vertices, two triangles) whose positions and triangles are compressed; the fallback buffer has no data
		float[] pos = {-1, 0, -1, 1, 0, -1, 1, 0, 1, -1, 0, 1};
		ByteBuffer pb = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
		for (float f : pos) pb.putFloat(f);
		byte[] packedPos = encodeRaw(pb.array(), 4, 12);
		// (0,1,2) fresh, pushing the edges (1,0), (2,1), (0,2); then (0,2,3) on the last of them with the next vertex
		byte[] table = {0x00, 0x76, (byte) 0x87, 0x56, 0x67, 0x78, (byte) 0xa9, (byte) 0x86, 0x65, (byte) 0x89, 0x68, (byte) 0x98, 0x01, 0x69, 0, 0};
		ByteArrayOutputStream t = new ByteArrayOutputStream();
		t.write(0xe0); t.write(0xf0); t.write(0x00); t.writeBytes(table);
		byte[] packedIdx = t.toByteArray();
		ByteArrayOutputStream bin = new ByteArrayOutputStream();
		bin.writeBytes(packedPos);
		while (bin.size() % 4 != 0) bin.write(0);
		int idxAt = bin.size();
		bin.writeBytes(packedIdx);
		while (bin.size() % 4 != 0) bin.write(0);
		String json = "{\"asset\":{\"version\":\"2.0\"},\"extensionsUsed\":[\"EXT_meshopt_compression\"],\"extensionsRequired\":[\"EXT_meshopt_compression\"],"
			+ "\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],"
			+ "\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":0},\"indices\":1}]}],"
			+ "\"accessors\":[{\"bufferView\":0,\"componentType\":5126,\"count\":4,\"type\":\"VEC3\",\"min\":[-1,0,-1],\"max\":[1,0,1]},"
			+ "{\"bufferView\":1,\"componentType\":5123,\"count\":6,\"type\":\"SCALAR\"}],"
			+ "\"bufferViews\":[{\"buffer\":1,\"byteOffset\":0,\"byteLength\":48,\"byteStride\":12,\"extensions\":{\"EXT_meshopt_compression\":{\"buffer\":0,\"byteOffset\":0,\"byteLength\":" + packedPos.length + ",\"byteStride\":12,\"count\":4,\"mode\":\"ATTRIBUTES\"}}},"
			+ "{\"buffer\":1,\"byteOffset\":48,\"byteLength\":12,\"extensions\":{\"EXT_meshopt_compression\":{\"buffer\":0,\"byteOffset\":" + idxAt + ",\"byteLength\":" + packedIdx.length + ",\"byteStride\":2,\"count\":6,\"mode\":\"TRIANGLES\"}}}],"
			+ "\"buffers\":[{\"byteLength\":" + bin.size() + "},{\"byteLength\":60,\"extensions\":{\"EXT_meshopt_compression\":{\"fallback\":true}}}]}";
		GltfReader.Model m = GltfReader.read(GltfTest.glb(json, bin.toByteArray()), null);
		Render3DScene.Mesh mesh = m.mesh;
		check(mesh.vertexCount() == 4 && mesh.triangleCount() == 2, "the compressed quad: " + mesh.vertexCount() + " vertices, " + mesh.triangleCount() + " triangles");
		for (int i = 0; i < 12; i++) check(mesh.positions[i] == pos[i], "position " + i + ": " + mesh.positions[i]);
		int[] want = {0, 1, 2, 0, 2, 3};
		StringBuilder got = new StringBuilder();
		for (int i : mesh.indices) got.append(i).append(',');
		for (int i = 0; i < 6; i++) check(mesh.indices[i] == want[i], "its triangles: " + got);
	}
}
