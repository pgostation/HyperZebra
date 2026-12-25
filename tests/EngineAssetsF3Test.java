import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

import javax.imageio.ImageIO;

/**
 * Game-engine assets, F3 (ENGINE-ASSETS-SPEC-ja.md §5, §6, §13.2): Ogg Vorbis decoded (a stereo tone against the sine it was
 * made from), WebP (lossless against its PNG, lossy and lossy-with-alpha against dwebp's pixels, an animation's frames),
 * Photoshop merged pictures (RLE with alpha, 16-bit grey, indexed, made here), Aseprite (layers, opacity, a hidden group, a
 * linked cel, tags and a slice, made here), WOFF back to its TrueType; then a package of them taken into a stack: the OGG as
 * a sound, Aseprite tags and a Godot SpriteFrames as animations on buttons, a Unity sprite sheet as icons, a Tiled map (an
 * external tileset, CSV and zlib layers, a flipped tile, objects) as the card's picture with tiles2D/tileInfo2D and object
 * buttons, a larger map cut into cards, an LDtk level (IntGrid, auto tiles, an entity), a font kept by the stack, a map
 * whose tiles' licence keeps it out (E10); kept through a save and reopen.
 */
public class EngineAssetsF3Test {
	private static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	private static String fn(PlayerSim sim, String e) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, "put " + e);
		for (int i = sim.posts.size() - 1; i >= before; i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5);
		throw new AssertionError("no answer for " + e + ": " + sim.posts.subList(before, sim.posts.size()));
	}
	private static void msg(PlayerSim sim, String line) {
		int before = sim.posts.size();
		CorePlayerTest.msg(sim, line);
		for (int i = before; i < sim.posts.size(); i++)
			if (sim.posts.get(i).toLowerCase().contains("error") || sim.posts.get(i).startsWith("answer:"))
				throw new AssertionError(line + " → " + sim.posts.subList(before, sim.posts.size()));
	}
	private static byte[] data(String name) throws Exception { return Files.readAllBytes(TestData.file("engine-f3/" + name).toPath()); }

	/**
	 * The Ogg file with the last packet of its first audio page padded with zero bytes to a multiple of 255 (a decoder reads
	 * no further than the packet's data, so the sound is the same), so that page's lacing ends 255, …, 255, 0. Null when no
	 * page has a packet ending on it after the headers.
	 */
	private static byte[] padLastPacket(byte[] ogg) {
		java.io.ByteArrayOutputStream out = new java.io.ByteArrayOutputStream();
		int at = 0, packetsSeen = 0;
		boolean done = false;
		while (at + 27 <= ogg.length) {
			int segs = ogg[at + 26] & 0xff, body = at + 27 + segs, len = 0;
			for (int i = 0; i < segs; i++) len += ogg[at + 27 + i] & 0xff;
			int ends = 0, lastEnd = -1;
			for (int i = 0; i < segs; i++) if ((ogg[at + 27 + i] & 0xff) < 255) { ends++; lastEnd = i; }
			if (!done && packetsSeen >= 3 && lastEnd == segs - 1) {
				// the last packet: its segments run back from the end to the previous end of a packet
				int first = lastEnd;
				while (first > 0 && (ogg[at + 27 + first - 1] & 0xff) == 255) first--;
				int before = 0;
				for (int i = 0; i < first; i++) before += ogg[at + 27 + i] & 0xff;
				int size = len - before, paddedSize = (size / 255 + 1) * 255;
				int newSegs = first + paddedSize / 255 + 1;
				if (newSegs <= 255) {
					byte[] page = new byte[27 + newSegs + before + paddedSize];
					System.arraycopy(ogg, at, page, 0, 27);
					page[26] = (byte) newSegs;
					System.arraycopy(ogg, at + 27, page, 27, first);
					for (int i = first; i < newSegs - 1; i++) page[27 + i] = (byte) 255;
					page[27 + newSegs - 1] = 0;
					System.arraycopy(ogg, body, page, 27 + newSegs, len);
					page[22] = page[23] = page[24] = page[25] = 0;
					int crc = oggCrc(page);
					page[22] = (byte) crc; page[23] = (byte) (crc >> 8); page[24] = (byte) (crc >> 16); page[25] = (byte) (crc >> 24);
					out.writeBytes(page);
					done = true;
					at = body + len;
					continue;
				}
			}
			packetsSeen += ends;
			out.write(ogg, at, body + len - at);
			at = body + len;
		}
		return done ? out.toByteArray() : null;
	}

	private static int oggCrc(byte[] b) {
		int crc = 0;
		for (byte x : b) {
			crc ^= (x & 0xff) << 24;
			for (int k = 0; k < 8; k++) crc = (crc & 0x80000000) != 0 ? crc << 1 ^ 0x04C11DB7 : crc << 1;
		}
		return crc;
	}

	// ------------------------------------------------------------------ files made here

	static byte[] png(int w, int h, int[] argb) throws Exception {
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, w, h, argb, 0, w);
		ByteArrayOutputStream out = new ByteArrayOutputStream();
		ImageIO.write(img, "png", out);
		return out.toByteArray();
	}
	/** 16x16 tiles side by side: red; blue on the left half and green on the right; yellow */
	static int[] tilesPixels() {
		int[] p = new int[48 * 16];
		for (int y = 0; y < 16; y++) for (int x = 0; x < 48; x++) p[y * 48 + x] = x < 16 ? 0xffff0000 : x < 32 ? (x < 24 ? 0xff0000ff : 0xff00ff00) : 0xffffff00;
		return p;
	}

	static void be16(ByteArrayOutputStream o, int v) { o.write(v >> 8); o.write(v); }
	static void be32(ByteArrayOutputStream o, int v) { be16(o, v >>> 16); be16(o, v & 0xffff); }
	/** PackBits of one row */
	static byte[] packbits(byte[] row) {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		int i = 0;
		while (i < row.length) {
			int run = 1;
			while (i + run < row.length && run < 128 && row[i + run] == row[i]) run++;
			if (run >= 2) { o.write(1 - run); o.write(row[i]); i += run; }
			else { int n = 1; while (i + n < row.length && n < 128 && (i + n + 1 >= row.length || row[i + n] != row[i + n + 1])) n++; o.write(n - 1); o.write(row, i, n); i += n; }
		}
		return o.toByteArray();
	}
	/** A PSD: planes[channel][y*w+x] (8-bit) or 16-bit grey, RLE or raw, layer count -1 when alpha (the merged alpha flag) */
	static byte[] psd(int w, int h, int mode, int depth, int[][] planes, boolean rle, boolean alpha, byte[] palette) {
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		o.writeBytes("8BPS".getBytes(StandardCharsets.ISO_8859_1)); be16(o, 1); o.writeBytes(new byte[6]);
		be16(o, planes.length); be32(o, h); be32(o, w); be16(o, depth); be16(o, mode);
		if (palette != null) { be32(o, 768); o.writeBytes(palette); } else be32(o, 0);
		be32(o, 0); // image resources
		if (alpha) { be32(o, 6); be32(o, 2); be16(o, 0xffff); } else be32(o, 0); // layer info: count -1
		int bpp = depth / 8;
		be16(o, rle ? 1 : 0);
		byte[][][] rows = new byte[planes.length][h][];
		for (int c = 0; c < planes.length; c++) for (int y = 0; y < h; y++) {
			byte[] r = new byte[w * bpp];
			for (int x = 0; x < w; x++) { int v = planes[c][y * w + x]; if (bpp == 2) { r[x * 2] = (byte) (v >> 8); r[x * 2 + 1] = (byte) v; } else r[x] = (byte) v; }
			rows[c][y] = rle ? packbits(r) : r;
		}
		if (rle) for (int c = 0; c < planes.length; c++) for (int y = 0; y < h; y++) be16(o, rows[c][y].length);
		for (int c = 0; c < planes.length; c++) for (int y = 0; y < h; y++) o.writeBytes(rows[c][y]);
		return o.toByteArray();
	}

	static final class Le {
		final ByteArrayOutputStream o = new ByteArrayOutputStream();
		Le u8(int v) { o.write(v); return this; }
		Le u16(int v) { o.write(v); o.write(v >> 8); return this; }
		Le u32(int v) { u16(v & 0xffff); u16(v >>> 16); return this; }
		Le str(String s) { byte[] b = s.getBytes(StandardCharsets.UTF_8); u16(b.length); o.writeBytes(b); return this; }
		Le bytes(byte[] b) { o.writeBytes(b); return this; }
		Le zero(int n) { o.writeBytes(new byte[n]); return this; }
		byte[] get() { return o.toByteArray(); }
	}
	static byte[] chunk(int type, byte[] body) { return new Le().u32(6 + body.length).u16(type).bytes(body).get(); }
	static byte[] zlib(byte[] b) {
		java.util.zip.Deflater d = new java.util.zip.Deflater(); d.setInput(b); d.finish();
		byte[] out = new byte[b.length * 2 + 64]; int n = d.deflate(out); d.end();
		return java.util.Arrays.copyOf(out, n);
	}
	static byte[] rgba(int[] argb) { byte[] b = new byte[argb.length * 4]; for (int i = 0; i < argb.length; i++) { int p = argb[i]; b[i * 4] = (byte) (p >> 16); b[i * 4 + 1] = (byte) (p >> 8); b[i * 4 + 2] = (byte) p; b[i * 4 + 3] = (byte) (p >>> 24); } return b; }
	static byte[] cel(int layer, int x, int y, int opacity, int type, int w, int h, int[] argb, int link) {
		Le c = new Le().u16(layer).u16(x).u16(y).u8(opacity).u16(type).u16(0).zero(5);
		if (type == 1) c.u16(link);
		else { c.u16(w).u16(h); byte[] px = rgba(argb); c.bytes(type == 2 ? zlib(px) : px); }
		return chunk(0x2005, c.get());
	}
	static byte[] layer(int flags, int level, int opacity, String name, int type) {
		return chunk(0x2004, new Le().u16(flags).u16(type).u16(level).u16(0).u16(0).u16(0).u8(opacity).zero(3).str(name).get());
	}
	static byte[] frame(int duration, byte[]... chunks) {
		Le body = new Le();
		for (byte[] c : chunks) body.bytes(c);
		byte[] b = body.get();
		return new Le().u32(16 + b.length).u16(0xF1FA).u16(chunks.length).u16(duration).zero(2).u32(chunks.length).bytes(b).get();
	}
	/**
	 * An 8x6 RGBA sprite of 3 frames: layer Back (red cels), layer Front at opacity 128 (a blue 2x2 cel), a hidden group with
	 * a green child layer; frame 2 links frame 1's Back cel; tags walk (0-1) and bounce (0-2, ping-pong); a slice "head"
	 */
	static byte[] aseprite() {
		int[] red = new int[8 * 6]; java.util.Arrays.fill(red, 0xffff0000);
		int[] darker = new int[8 * 6]; java.util.Arrays.fill(darker, 0xff800000);
		int[] blue = new int[4]; java.util.Arrays.fill(blue, 0xff0000ff);
		int[] green = new int[8 * 6]; java.util.Arrays.fill(green, 0xff00ff00);
		byte[] layers0 = layer(1, 0, 255, "Back", 0), layers1 = layer(1, 0, 128, "Front", 0), layers2 = layer(0, 0, 255, "Hidden", 1), layers3 = layer(1, 1, 255, "Inside", 0);
		byte[] tags = chunk(0x2018, new Le().u16(2).zero(8)
			.u16(0).u16(1).u8(0).u16(0).zero(6).zero(3).zero(1).str("walk")
			.u16(0).u16(2).u8(2).u16(0).zero(6).zero(3).zero(1).str("bounce").get());
		byte[] slice = chunk(0x2022, new Le().u32(1).u32(0).u32(0).str("head").u32(0).u32(2).u32(1).u32(4).u32(3).get());
		byte[] f0 = frame(100, layers0, layers1, layers2, layers3, tags, slice, cel(0, 0, 0, 255, 2, 8, 6, red, 0), cel(1, 3, 2, 255, 0, 2, 2, blue, 0), cel(3, 0, 0, 255, 2, 8, 6, green, 0));
		byte[] f1 = frame(200, cel(0, 0, 0, 255, 2, 8, 6, darker, 0));
		byte[] f2 = frame(300, cel(0, 0, 0, 255, 1, 0, 0, null, 1));
		Le all = new Le();
		byte[] frames = new Le().bytes(f0).bytes(f1).bytes(f2).get();
		all.u32(128 + frames.length).u16(0xA5E0).u16(3).u16(8).u16(6).u16(32).u32(1).u16(100).u32(0).u32(0).u8(0).zero(3).u16(0).u8(1).u8(1).u16(0).u16(0).u16(16).u16(16).zero(84);
		all.bytes(frames);
		return all.get();
	}

	/** A TrueType font with one glyph (a square at 'A') and the family name given */
	static byte[] ttf(String family) {
		java.util.TreeMap<String, byte[]> t = new java.util.TreeMap<>();
		ByteBuffer head = ByteBuffer.allocate(54).order(ByteOrder.BIG_ENDIAN);
		head.putInt(0x00010000).putInt(0x00010000).putInt(0).putInt(0x5F0F3CF5).putShort((short) 0).putShort((short) 1000)
			.putLong(0).putLong(0).putShort((short) 0).putShort((short) 0).putShort((short) 1000).putShort((short) 1000)
			.putShort((short) 0).putShort((short) 8).putShort((short) 2).putShort((short) 0).putShort((short) 0);
		t.put("head", head.array());
		ByteBuffer hhea = ByteBuffer.allocate(36).order(ByteOrder.BIG_ENDIAN);
		hhea.putInt(0x00010000).putShort((short) 800).putShort((short) -200).putShort((short) 0).putShort((short) 1000).putShort((short) 0).putShort((short) 0)
			.putShort((short) 1000).putShort((short) 1).putShort((short) 0).putShort((short) 0).putLong(0).putShort((short) 0).putShort((short) 2);
		t.put("hhea", hhea.array());
		ByteBuffer maxp = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN);
		maxp.putInt(0x00010000).putShort((short) 2).putShort((short) 4).putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 2)
			.putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0).putShort((short) 0);
		t.put("maxp", maxp.array());
		ByteBuffer hmtx = ByteBuffer.allocate(8).order(ByteOrder.BIG_ENDIAN);
		hmtx.putShort((short) 500).putShort((short) 0).putShort((short) 1000).putShort((short) 0);
		t.put("hmtx", hmtx.array());
		ByteBuffer glyf = ByteBuffer.allocate(34).order(ByteOrder.BIG_ENDIAN);
		glyf.putShort((short) 1).putShort((short) 0).putShort((short) 0).putShort((short) 800).putShort((short) 800).putShort((short) 3).putShort((short) 0)
			.put((byte) 1).put((byte) 1).put((byte) 1).put((byte) 1)
			.putShort((short) 0).putShort((short) 800).putShort((short) 0).putShort((short) -800)
			.putShort((short) 0).putShort((short) 0).putShort((short) 800).putShort((short) 0);
		t.put("glyf", glyf.array());
		ByteBuffer loca = ByteBuffer.allocate(6).order(ByteOrder.BIG_ENDIAN);
		loca.putShort((short) 0).putShort((short) 0).putShort((short) 17);
		t.put("loca", loca.array());
		ByteBuffer cmap = ByteBuffer.allocate(4 + 8 + 32).order(ByteOrder.BIG_ENDIAN);
		cmap.putShort((short) 0).putShort((short) 1).putShort((short) 3).putShort((short) 1).putInt(12)
			.putShort((short) 4).putShort((short) 32).putShort((short) 0).putShort((short) 4).putShort((short) 4).putShort((short) 1).putShort((short) 0)
			.putShort((short) 'A').putShort((short) 0xffff).putShort((short) 0).putShort((short) 'A').putShort((short) 0xffff)
			.putShort((short) (1 - 'A')).putShort((short) 1).putShort((short) 0).putShort((short) 0);
		t.put("cmap", cmap.array());
		byte[] fam = family.getBytes(StandardCharsets.UTF_16BE), sub = "Regular".getBytes(StandardCharsets.UTF_16BE);
		ByteBuffer name = ByteBuffer.allocate(6 + 12 * 4 + (fam.length * 3 + sub.length)).order(ByteOrder.BIG_ENDIAN);
		name.putShort((short) 0).putShort((short) 4).putShort((short) (6 + 12 * 4));
		int[][] recs = {{1, fam.length, 0}, {2, sub.length, fam.length}, {4, fam.length, fam.length + sub.length}, {6, fam.length, fam.length * 2 + sub.length}};
		for (int[] r : recs) name.putShort((short) 3).putShort((short) 1).putShort((short) 0x409).putShort((short) r[0]).putShort((short) r[1]).putShort((short) r[2]);
		name.put(fam).put(sub).put(fam).put(fam);
		t.put("name", name.array());
		ByteBuffer post = ByteBuffer.allocate(32).order(ByteOrder.BIG_ENDIAN);
		post.putInt(0x00030000).putInt(0).putShort((short) 0).putShort((short) 0).putInt(0).putInt(0).putInt(0).putInt(0).putInt(0);
		t.put("post", post.array());
		ByteBuffer os2 = ByteBuffer.allocate(78).order(ByteOrder.BIG_ENDIAN);
		os2.putShort((short) 0).putShort((short) 500).putShort((short) 400).putShort((short) 5).putShort((short) 0);
		for (int i = 0; i < 11; i++) os2.putShort((short) 0);
		os2.put(new byte[10]).putInt(0).putInt(0).putInt(0).putInt(0).put("HZ  ".getBytes(StandardCharsets.ISO_8859_1)).putShort((short) 0x40)
			.putShort((short) 'A').putShort((short) 'A').putShort((short) 800).putShort((short) -200).putShort((short) 0).putShort((short) 800).putShort((short) 200);
		t.put("OS/2", os2.array());
		int n = t.size(), at = 12 + 16 * n;
		ByteArrayOutputStream dir = new ByteArrayOutputStream(), body = new ByteArrayOutputStream();
		be32(dir, 0x00010000); be16(dir, n); be16(dir, 128); be16(dir, 3); be16(dir, n * 16 - 128);
		for (java.util.Map.Entry<String, byte[]> e : t.entrySet()) {
			byte[] v = e.getValue();
			dir.writeBytes(e.getKey().getBytes(StandardCharsets.ISO_8859_1)); be32(dir, 0); be32(dir, at + body.size()); be32(dir, v.length);
			body.writeBytes(v); while (body.size() % 4 != 0) body.write(0);
		}
		dir.writeBytes(body.toByteArray());
		return dir.toByteArray();
	}
	/** That font as WOFF (every table deflated) */
	static byte[] woff(byte[] sfnt) {
		int n = FontFiles.be16(sfnt, 4);
		ByteArrayOutputStream dir = new ByteArrayOutputStream(), body = new ByteArrayOutputStream();
		int start = 44 + 20 * n;
		for (int i = 0; i < n; i++) {
			int r = 12 + 16 * i, off = FontFiles.be32(sfnt, r + 8), len = FontFiles.be32(sfnt, r + 12);
			byte[] raw = java.util.Arrays.copyOfRange(sfnt, off, off + len), z = zlib(raw);
			byte[] keep = z.length < raw.length ? z : raw;
			be32(dir, FontFiles.be32(sfnt, r)); be32(dir, start + body.size()); be32(dir, keep.length); be32(dir, len); be32(dir, FontFiles.be32(sfnt, r + 4));
			body.writeBytes(keep); while (body.size() % 4 != 0) body.write(0);
		}
		ByteArrayOutputStream o = new ByteArrayOutputStream();
		be32(o, 0x774F4646); be32(o, 0x00010000); be32(o, start + body.size()); be16(o, n); be16(o, 0); be32(o, sfnt.length);
		be16(o, 1); be16(o, 0); be32(o, 0); be32(o, 0); be32(o, 0); be32(o, 0); be32(o, 0);
		o.writeBytes(dir.toByteArray()); o.writeBytes(body.toByteArray());
		return o.toByteArray();
	}

	static String tsx() {
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<tileset version=\"1.10\" name=\"blocks\" tilewidth=\"16\" tileheight=\"16\" tilecount=\"3\" columns=\"3\">\n"
			+ " <image source=\"../art/tiles.png\" width=\"48\" height=\"16\"/>\n"
			+ " <tile id=\"1\" type=\"wall\"><properties><property name=\"solid\" type=\"bool\" value=\"true\"/></properties>"
			+ "<objectgroup draworder=\"index\"><object id=\"1\" x=\"0\" y=\"0\" width=\"16\" height=\"16\"/></objectgroup></tile>\n</tileset>\n";
	}
	/** 4x3: ground all red (CSV); walls (base64 zlib): gid 2 at (0,0), flipped at (1,0), at (3,2); two objects */
	static String tmx() {
		int[] walls = new int[12];
		walls[0] = 2; walls[1] = 2 | 0x80000000; walls[11] = 2;
		ByteBuffer b = ByteBuffer.allocate(48).order(ByteOrder.LITTLE_ENDIAN);
		for (int v : walls) b.putInt(v);
		String enc = java.util.Base64.getEncoder().encodeToString(zlib(b.array()));
		return "<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<map version=\"1.10\" orientation=\"orthogonal\" renderorder=\"right-down\" width=\"4\" height=\"3\" tilewidth=\"16\" tileheight=\"16\" infinite=\"0\">\n"
			+ " <tileset firstgid=\"1\" source=\"blocks.tsx\"/>\n"
			+ " <layer id=\"1\" name=\"ground\" width=\"4\" height=\"3\"><data encoding=\"csv\">1,1,1,1,\n1,1,1,1,\n1,1,1,1</data></layer>\n"
			+ " <layer id=\"2\" name=\"walls\" width=\"4\" height=\"3\"><data encoding=\"base64\" compression=\"zlib\">" + enc + "</data></layer>\n"
			+ " <objectgroup id=\"3\" name=\"things\">\n"
			+ "  <object id=\"1\" name=\"start\" type=\"spawn\" x=\"24\" y=\"8\"><properties><property name=\"hp\" type=\"int\" value=\"3\"/></properties><point/></object>\n"
			+ "  <object id=\"2\" name=\"door\" x=\"32\" y=\"16\" width=\"16\" height=\"16\"/>\n"
			+ " </objectgroup>\n</map>\n";
	}
	static String bigTmx(int w, int h) {
		StringBuilder csv = new StringBuilder();
		for (int i = 0; i < w * h; i++) { if (i > 0) csv.append(','); csv.append(i % w < w / 2 ? 1 : 3); }
		return "<?xml version=\"1.0\"?>\n<map orientation=\"orthogonal\" width=\"" + w + "\" height=\"" + h + "\" tilewidth=\"16\" tileheight=\"16\">\n"
			+ " <tileset firstgid=\"1\" source=\"blocks.tsx\"/>\n <layer name=\"ground\" width=\"" + w + "\" height=\"" + h + "\"><data encoding=\"csv\">" + csv + "</data></layer>\n</map>\n";
	}
	static String ldtk() {
		return "{\"jsonVersion\":\"1.5.3\",\"defs\":{\"tilesets\":[{\"uid\":7,\"identifier\":\"Blocks\",\"relPath\":\"../art/tiles.png\",\"pxWid\":48,\"pxHei\":16,\"tileGridSize\":16,\"spacing\":0,\"padding\":0,"
			+ "\"customData\":[{\"tileId\":2,\"data\":\"lava\"}],\"enumTags\":[]}],"
			+ "\"layers\":[{\"identifier\":\"Collisions\",\"intGridValues\":[{\"value\":1,\"identifier\":\"wall\"},{\"value\":2,\"identifier\":\"water\"}]}]},"
			+ "\"levels\":[{\"identifier\":\"Level_0\",\"pxWid\":48,\"pxHei\":32,\"__bgColor\":\"#000000\",\"layerInstances\":["
			+ "{\"__identifier\":\"Things\",\"__type\":\"Entities\",\"__cWid\":3,\"__cHei\":2,\"__gridSize\":16,\"__pxTotalOffsetX\":0,\"__pxTotalOffsetY\":0,\"visible\":true,\"intGridCsv\":[],\"autoLayerTiles\":[],\"gridTiles\":[],"
			+ "\"entityInstances\":[{\"__identifier\":\"Player\",\"px\":[8,8],\"__pivot\":[0.5,0.5],\"width\":16,\"height\":16,\"fieldInstances\":[{\"__identifier\":\"hp\",\"__value\":5}]}]},"
			+ "{\"__identifier\":\"Floor\",\"__type\":\"Tiles\",\"__cWid\":3,\"__cHei\":2,\"__gridSize\":16,\"__tilesetDefUid\":7,\"__pxTotalOffsetX\":0,\"__pxTotalOffsetY\":0,\"visible\":true,\"intGridCsv\":[],\"autoLayerTiles\":[],"
			+ "\"gridTiles\":[{\"px\":[32,16],\"src\":[32,0],\"f\":0,\"t\":2}],\"entityInstances\":[]},"
			+ "{\"__identifier\":\"Collisions\",\"__type\":\"IntGrid\",\"__cWid\":3,\"__cHei\":2,\"__gridSize\":16,\"__tilesetDefUid\":7,\"__pxTotalOffsetX\":0,\"__pxTotalOffsetY\":0,\"visible\":true,"
			+ "\"intGridCsv\":[1,0,0,1,1,2],\"autoLayerTiles\":[{\"px\":[0,0],\"src\":[0,0],\"f\":0,\"t\":0},{\"px\":[0,16],\"src\":[0,0],\"f\":0,\"t\":0},{\"px\":[16,16],\"src\":[16,0],\"f\":1,\"t\":1}],\"gridTiles\":[],\"entityInstances\":[]}"
			+ "]}]}";
	}

	public static void main(String[] args) throws Exception {
		PCARD.language = "en";
		Path dir = Files.createTempDirectory("hz-engine-f3");

		// ---- Ogg Vorbis
		byte[] ogg = data("tone-lr.ogg");
		check(VorbisDecoder.looksLikeVorbis(ogg), "an Ogg Vorbis file is recognised");
		VorbisDecoder.Pcm pcm = VorbisDecoder.decode(ogg);
		check(pcm.channels == 2 && pcm.rate == 22050, "stereo 22050 Hz: " + pcm.channels + " " + pcm.rate);
		check(pcm.frames() >= 11025 && pcm.frames() <= 11025 + 2048, "about half a second: " + pcm.frames());
		// left silent, right the 660 Hz sine it was made from (coupled channels whose magnitude is 0)
		double err = 0, quiet = 0;
		for (int i = 1000; i < 10000; i++) { double want = 4096 * Math.sin(2 * Math.PI * 660 * i / 22050); err += (pcm.samples[1][i] - want) * (pcm.samples[1][i] - want); quiet = Math.max(quiet, Math.abs(pcm.samples[0][i])); }
		check(Math.sqrt(err / 9000) < 60, "the right channel is the sine (rms " + Math.sqrt(err / 9000) + ")");
		check(quiet <= 2, "the left is silent: " + quiet);
		HzSound hs = HzSound.decode(ogg);
		check(hs != null && hs.stereo() && hs.rate == 22050 && hs.frames() == pcm.frames(), "the browser player's sound reads it too");
		try (javax.sound.sampled.AudioInputStream in = TSound.vorbis(ogg)) {
			check(in.getFrameLength() == pcm.frames() && in.getFormat().getChannels() == 2, "and the desktop's");
		}
		try { VorbisDecoder.decode(java.util.Arrays.copyOf(ogg, 200)); check(false, "a cut file is an error"); } catch (IllegalArgumentException expected) { }
		// a packet whose length is a multiple of 255 ends its page with a lacing value of 0 (ffmpeg's encoder writes such pages;
		// the decoder once dropped that packet, 1024 samples, and everything after it came early)
		byte[] padded = padLastPacket(ogg);
		check(padded != null, "the tone has an audio page to pad");
		VorbisDecoder.Pcm same = VorbisDecoder.decode(padded);
		check(same.frames() == pcm.frames(), "a page ending in a 0 lacing value keeps its packet: " + same.frames() + " frames, not " + pcm.frames());
		check(java.util.Arrays.equals(same.samples[1], pcm.samples[1]), "and decodes the same");

		// ---- WebP
		WebpDecoder.Image ll = WebpDecoder.decode(data("lossless.webp"));
		BufferedImage mandel = ImageIO.read(TestData.file("engine-f3/mandel.png"));
		check(ll.width == 40 && ll.height == 30, "lossless size");
		for (int i = 0; i < ll.argb.length; i++) check(ll.argb[i] == mandel.getRGB(i % 40, i / 40), "lossless = its PNG at " + i);
		for (String n : new String[]{"lossy", "lossy-alpha"}) {
			WebpDecoder.Image im = WebpDecoder.decode(data(n + ".webp"));
			byte[] want = data(n + ".rgba");
			check(want.length == im.argb.length * 4, n + " size");
			for (int i = 0; i < im.argb.length; i++) {
				int p = im.argb[i];
				int w = (want[i * 4 + 3] & 0xff) << 24 | (want[i * 4] & 0xff) << 16 | (want[i * 4 + 1] & 0xff) << 8 | (want[i * 4 + 2] & 0xff);
				check(p == w, n + " = dwebp at " + i + ": " + Integer.toHexString(p) + " " + Integer.toHexString(w));
			}
		}
		WebpDecoder.Animation anim = WebpDecoder.frames(data("anim.webp"));
		check(anim.frames.size() == 3 && anim.durations.equals(List.of(150, 150, 150)), "the animation's frames: " + anim.frames.size() + " " + anim.durations);
		for (int f = 0; f < 3; f++) {
			BufferedImage src = ImageIO.read(TestData.file("engine-f3/fr" + (f + 1) + ".png"));
			for (int i = 0; i < 32 * 24; i++) {
				int s = src.getRGB(i % 32, i / 32), m = anim.frames.get(f).argb[i];
				check((s >>> 24) == 0 && (m >>> 24) == 0 || s == m, "frame " + f + " at " + i);
			}
		}
		byte[] asPng = ObjReader.imageForGltf(data("lossy.webp"));
		check(asPng != null && PngDecoder.isPng(asPng), "a WebP texture becomes PNG");
		try { WebpDecoder.decode(java.util.Arrays.copyOf(data("lossless.webp"), 40)); check(false, "a cut WebP is an error"); } catch (IllegalArgumentException expected) { }

		// ---- Photoshop
		int W = 7, H = 5;
		int[][] rgba = new int[4][W * H];
		for (int i = 0; i < W * H; i++) { rgba[0][i] = i * 7 & 255; rgba[1][i] = 200; rgba[2][i] = i < 10 ? 0 : 99; rgba[3][i] = i % 3 == 0 ? 255 : 128; }
		PsdReader.Image p1 = PsdReader.decode(psd(W, H, 3, 8, rgba, true, true, null));
		for (int i = 0; i < W * H; i++) check(p1.argb[i] == (rgba[3][i] << 24 | rgba[0][i] << 16 | 200 << 8 | rgba[2][i]), "PSD RGB, PackBits, merged alpha at " + i);
		PsdReader.Image p1b = PsdReader.decode(psd(W, H, 3, 8, rgba, false, false, null));
		check((p1b.argb[1] >>> 24) == 255, "an extra channel without the merged-alpha flag is not transparency");
		int[][] grey = new int[1][W * H];
		for (int i = 0; i < W * H; i++) grey[0][i] = i * 1800;
		PsdReader.Image p2 = PsdReader.decode(psd(W, H, 1, 16, grey, false, false, null));
		check((p2.argb[20] & 0xff) == (20 * 1800) >> 8, "PSD 16-bit grey");
		byte[] pal = new byte[768];
		pal[5] = (byte) 10; pal[256 + 5] = (byte) 20; pal[512 + 5] = (byte) 30;
		int[][] idx = new int[1][W * H];
		java.util.Arrays.fill(idx[0], 5);
		check(PsdReader.decode(psd(W, H, 2, 8, idx, true, false, pal)).argb[3] == 0xff0a141e, "PSD indexed");

		// ---- Aseprite
		AsepriteReader.Sprite sp = AsepriteReader.read(aseprite());
		check(sp.frames.size() == 3 && sp.durations.equals(List.of(100, 200, 300)), "its frames: " + sp.durations);
		int mix = sp.frames.get(0)[2 * 8 + 3];
		check(sp.frames.get(0)[0] == 0xffff0000, "Back drawn, the hidden group's layer not: " + Integer.toHexString(sp.frames.get(0)[0]));
		check((mix & 0xff) > 100 && (mix & 0xff) < 160 && ((mix >> 16) & 0xff) > 100 && ((mix >> 16) & 0xff) < 160, "Front at half opacity over Back: " + Integer.toHexString(mix));
		check(sp.frames.get(1)[0] == 0xff800000 && sp.frames.get(2)[0] == 0xff800000, "frame 3 links frame 2's cel");
		check(sp.tags.size() == 2 && sp.tags.get(1).name.equals("bounce") && sp.tags.get(1).direction == 2, "the tags");
		check(sp.slices.size() == 1 && sp.slices.get(0).name.equals("head") && sp.slices.get(0).w == 4, "the slice");

		// ---- WOFF
		byte[] font = ttf("HZ Test Sans");
		check(java.util.Arrays.equals(FontFiles.sfnt(woff(font)), font), "a WOFF unpacks to the font it packs");
		check("HZ Test Sans".equals(FontFiles.family(font)), "the family name: " + FontFiles.family(font));
		java.awt.Font jf = java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new java.io.ByteArrayInputStream(font));
		check(jf.getFamily().equals("HZ Test Sans"), "Java reads the test font: " + jf.getFamily());

		// ---- a package of 2D assets
		Path pkg = dir.resolve("Pack2D");
		Files.createDirectories(pkg.resolve("art")); Files.createDirectories(pkg.resolve("maps")); Files.createDirectories(pkg.resolve("godot"));
		Files.writeString(pkg.resolve("LICENSE.txt"), "CC0 1.0 Universal\n");
		Files.write(pkg.resolve("art/tiles.png"), png(48, 16, tilesPixels()));
		Files.write(pkg.resolve("art/hero.aseprite"), aseprite());
		Files.write(pkg.resolve("art/tone.ogg"), ogg);
		int[] sheet = new int[32 * 16];
		for (int i = 0; i < sheet.length; i++) sheet[i] = i % 32 < 16 ? 0xffff8000 : 0xff0080ff;
		Files.write(pkg.resolve("art/sheet.png"), png(32, 16, sheet));
		Files.writeString(pkg.resolve("art/sheet.png.meta"), "fileFormatVersion: 2\nguid: 0123456789abcdef0123456789abcdef\nTextureImporter:\n  spriteMode: 2\n  spriteSheet:\n    sprites:\n"
			+ "    - serializedVersion: 2\n      name: hero_0\n      rect:\n        serializedVersion: 2\n        x: 0\n        y: 0\n        width: 16\n        height: 16\n"
			+ "    - serializedVersion: 2\n      name: hero_1\n      rect:\n        serializedVersion: 2\n        x: 16\n        y: 0\n        width: 16\n        height: 16\n");
		Files.writeString(pkg.resolve("maps/blocks.tsx"), tsx());
		Files.writeString(pkg.resolve("maps/room.tmx"), tmx());
		Files.writeString(pkg.resolve("maps/world.ldtk"), ldtk());
		Files.writeString(pkg.resolve("godot/project.godot"), "config_version=5\n");
		Files.write(pkg.resolve("godot/sheet.png"), png(32, 16, sheet));
		Files.writeString(pkg.resolve("godot/frames.tres"), "[gd_resource type=\"SpriteFrames\" load_steps=4 format=3]\n\n"
			+ "[ext_resource type=\"Texture2D\" path=\"res://sheet.png\" id=\"1_a\"]\n\n"
			+ "[sub_resource type=\"AtlasTexture\" id=\"A1\"]\natlas = ExtResource(\"1_a\")\nregion = Rect2(0, 0, 16, 16)\n\n"
			+ "[sub_resource type=\"AtlasTexture\" id=\"A2\"]\natlas = ExtResource(\"1_a\")\nregion = Rect2(16, 0, 16, 16)\n\n"
			+ "[resource]\nanimations = [{\n\"frames\": [{\n\"duration\": 1.0,\n\"texture\": SubResource(\"A1\")\n}, {\n\"duration\": 2.0,\n\"texture\": SubResource(\"A2\")\n}],\n\"loop\": true,\n\"name\": &\"walk\",\n\"speed\": 10.0\n}]\n");
		Files.write(pkg.resolve("art/HZTest.woff"), woff(font));
		// a map whose tiles say they are not to be passed on
		Path closed = pkg.resolve("closed");
		Files.createDirectories(closed.resolve("tiles"));
		Files.writeString(closed.resolve("tiles/README.txt"), "このタイル素材は素材そのものの再配布禁止です。\n");
		Files.write(closed.resolve("tiles/tiles.png"), png(48, 16, tilesPixels()));
		Files.writeString(closed.resolve("blocks.tsx"), tsx().replace("../art/tiles.png", "tiles/tiles.png"));
		Files.writeString(closed.resolve("cave.tmx"), tmx());

		Path folder = dir.resolve("F3.hzb");
		NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(), folder);
		PlayerSim sim = PlayerSim.open(folder.toString());
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		OStack st = HZ.stack();
		int cardId = st.curCard.id;
		int cardsBefore = st.cardIdList.size();
		msg(sim, "importAssets3D \"" + pkg + "\" with baked maps");
		String rep = fn(sim, "it");
		check(rep.contains("tone.ogg → sound \"tone\""), "the OGG as a sound: " + rep);
		check(rep.contains("hero.aseprite → ") && rep.contains("\"hero walk\"") && rep.contains("\"hero bounce\"") && rep.contains("icon") && rep.contains("\"head\""), "Aseprite tags as animations, its slice an icon: " + rep);
		check(rep.contains("\"hero_0\"") && rep.contains("\"hero_1\"") && !rep.contains("sheet.png → icon 1000 \"sheet\""), "the Unity sheet's sprites as icons: " + rep);
		check(rep.contains("frames.tres") && rep.contains("\"frames walk\""), "Godot SpriteFrames as an animation: " + rep);
		check(rep.contains("room.tmx → the picture of card " + cardId), "the Tiled map on the card: " + rep);
		check(rep.contains("world.ldtk"), "the LDtk level: " + rep);
		check(rep.contains("font \"HZ Test Sans\""), "the font: " + rep);
		check(rep.contains("cave.tmx") && rep.contains("keeps it out"), "a map whose tiles may not be passed on is left: " + rep);
		check(!rep.contains("blocks.tsx →") && !rep.contains("tiles.png →"), "what the maps use comes in with them: " + rep);

		// the animations on buttons
		OButton walk = null, frames = null;
		for (OButton b : st.curCard.btnList) { if (b.name.equals("hero walk")) walk = b; if (b.name.equals("frames walk")) frames = b; }
		check(walk != null && walk.media.resource != 0 && walk.width == 8 && walk.height == 6 && walk.style == 1, "a button shows the walk tag");
		FrameAnimation fa = FrameAnimation.read(Files.readAllBytes(new File(st.rsrc.getFilePathAll(walk.media.resource, "ANIM")).toPath()));
		check(fa.ends.length == 2 && fa.ends[0] == 100_000 && fa.ends[1] == 300_000, "walk: frames 1-2 at their durations: " + java.util.Arrays.toString(fa.ends));
		FrameAnimation fb = FrameAnimation.read(Files.readAllBytes(new File(st.rsrc.getFilePathAll(frames.media.resource, "ANIM")).toPath()));
		check(fb.ends.length == 2 && fb.ends[0] == 100_000 && fb.ends[1] == 300_000, "Godot: duration / speed seconds: " + java.util.Arrays.toString(fb.ends));
		check(fn(sim, "the mediaState of button \"hero walk\"").equals("playing") || fn(sim, "the mediaError of button \"hero walk\"").isEmpty(), "it plays");

		// the Tiled map: picture, tile table, objects
		check(fn(sim, "the tiles2D of this card").equals("2,2,1,1\n1,1,1,1\n1,1,1,2".replace("\n", "\n")) || fn(sim, "line 1 of the tiles2D of this card").equals("2,2,1,1"), "tiles2D: " + fn(sim, "the tiles2D of this card"));
		check(fn(sim, "item 4 of line 3 of the tiles2D of this card").equals("2"), "a wall tile read by items and lines");
		String info = fn(sim, "the tileInfo2D of this card");
		check(info.contains("type=wall") && info.contains("solid=true") && info.contains("collision=true"), "tileInfo2D: " + info);
		check(fn(sim, "the tileSize2D of this card").equals("16,16"), "tileSize2D");
		HzImage pic = HzImages.file(st, st.curCard.bitmapName);
		check(pic != null && pic.width == 64 && pic.height == 48, "the card picture is the map's size");
		check(pic.argb[8 * 64 + 4] == 0xff0000ff && pic.argb[8 * 64 + 12] == 0xff00ff00, "tile 2 as it is at (0,0)");
		check(pic.argb[8 * 64 + 20] == 0xff00ff00 && pic.argb[8 * 64 + 28] == 0xff0000ff, "flipped at (1,0)");
		check(pic.argb[40 * 64 + 8] == 0xffff0000, "ground under the rest");
		check(fn(sim, "the type2D of button \"start\"").equals("spawn") && fn(sim, "the hp of button \"start\"").equals("3"), "a point object as a button with its properties");
		check(fn(sim, "the rect of button \"door\"").equals("32,16,48,32"), "a rectangle object at its place: " + fn(sim, "the rect of button \"door\""));

		// the LDtk level: on a card of its own (the card had the Tiled map)
		OCard ldtkCard = null;
		for (int id : st.cardIdList) { OCard cd = OCard.getOCard(st, id, true); if (cd.userProp("tiles2D") != null && cd.id != cardId && cd.userProp("mapPiece2D") != null && cd.userProp("mapPiece2D").startsWith("Level_0")) ldtkCard = cd; }
		check(ldtkCard != null, "the LDtk level on a card after this one");
		check(ldtkCard.userProp("tiles2D").equals("1,0,0\n1,1,2"), "LDtk tiles2D from its IntGrid: " + ldtkCard.userProp("tiles2D"));
		check(ldtkCard.userProp("tileInfo2D").contains("name=wall") && ldtkCard.userProp("tileInfo2D").contains("data=lava"), "LDtk tileInfo2D: " + ldtkCard.userProp("tileInfo2D"));
		OButton player = null;
		for (OButton b : ldtkCard.btnList) if (b.name.equals("Player")) player = b;
		check(player != null && player.left == 0 && player.top == 0 && "5".equals(player.userProp("hp")), "the entity as a button (pivot 0.5)");
		HzImage lp = HzImages.file(st, ldtkCard.bitmapName);
		check(lp.argb[8 * 48 + 8] == 0xffff0000 && lp.argb[24 * 48 + 20] == 0xff00ff00 && lp.argb[24 * 48 + 40] == 0xffffff00, "LDtk tiles drawn, one flipped");

		// the font
		check(st.rsrc.getFilePathAll("HZ Test Sans", "sfnt") != null, "the font kept as an sfnt resource");
		check(java.awt.Font.createFont(java.awt.Font.TRUETYPE_FONT, new File(st.rsrc.getFilePathAll("HZ Test Sans", "sfnt"))).getFamily().equals("HZ Test Sans"), "readable from the stack");

		// the ledger
		String credits = fn(sim, "the assetCredits of this stack");
		check(st.assetLedger != null && st.assetLedger.rows.size() >= 8, "the ledger has the 2D assets: " + (st.assetLedger == null ? 0 : st.assetLedger.rows.size()));

		// ---- a map larger than the card: cut into cards
		Path big = dir.resolve("Big");
		Files.createDirectories(big.resolve("art")); Files.createDirectories(big.resolve("maps"));
		Files.writeString(big.resolve("LICENSE.txt"), "CC0 1.0 Universal\n");
		Files.write(big.resolve("art/tiles.png"), png(48, 16, tilesPixels()));
		Files.writeString(big.resolve("maps/blocks.tsx"), tsx());
		int mw = (st.width / 16) * 2 + 3, mh = st.height / 16 + 2;
		Files.writeString(big.resolve("maps/huge.tmx"), bigTmx(mw, mh));
		CorePlayerTest.msg(sim, "doMenu \"New Card\"");
		int before = st.cardIdList.size();
		msg(sim, "importAssets3D \"" + big + "\" with baked maps");
		rep = fn(sim, "it");
		int cols = st.width / 16, rows = st.height / 16;
		int pieces = ((mw + cols - 1) / cols) * ((mh + rows - 1) / rows);
		check(rep.contains("cut into " + pieces + " cards"), "cut into " + pieces + ": " + rep);
		check(st.cardIdList.size() == before + pieces - 1, "the first piece on this card, the others after it: " + (st.cardIdList.size() - before));
		check(fn(sim, "the mapPiece2D of this card").equals("huge,1,1"), "the piece's place");
		check(fn(sim, "the number of lines of the tiles2D of this card").equals(String.valueOf(rows)) && fn(sim, "the number of items of line 1 of the tiles2D of this card").equals(String.valueOf(cols)), "each piece's own tile table");
		msg(sim, "go next card");
		check(fn(sim, "the mapPiece2D of this card").equals("huge,2,1"), "the next card has the next piece: " + fn(sim, "the mapPiece2D of this card"));
		check(fn(sim, "item 1 of line 1 of the tiles2D of this card").equals(String.valueOf((cols < mw / 2) ? 1 : 3)), "its tiles");

		// ---- saved and read again
		check(XMLwrite.withoutAutosave(st).saveStackNow(), "saved");
		PlayerSim sim2 = PlayerSim.open(folder.toString());
		msg(sim2, "go card id " + cardId);
		check(fn(sim2, "item 4 of line 3 of the tiles2D of this card").equals("2"), "tiles2D after a reopen");
		check(fn(sim2, "the hp of button \"start\"").equals("3"), "the objects after a reopen");
		OStack st2 = HZ.stack();
		check(new java.util.HashSet<>(st2.cardIdList).size() == st2.cardIdList.size(), "no card twice in the saved stack");
		OButton walk2 = null;
		for (OButton b : st2.curCard.btnList) if (b.name.equals("hero walk")) walk2 = b;
		check(walk2 != null && walk2.media.resource == walk.media.resource, "the animation button after a reopen");
		check(st2.rsrc.getFilePathAll("HZ Test Sans", "sfnt") != null, "the font after a reopen");
		if (args.length == 2 && args[0].equals("--web")) {
			// the fixture of tools/wasm-core/engine-assets-browser.cjs: the stack exported for the web player
			msg(sim2, "go card id " + cardId);
			WebExport.export(st2, new File("build/wasm-core/web-player"), new File(args[1]));
			// what the JVM decodes, for the browser to match exactly
			long sumL = 0, sumR = 0; int peakL = 0, peakR = 0;
			for (int i = 0; i < pcm.frames(); i++) { sumL += pcm.samples[0][i]; sumR += pcm.samples[1][i]; peakL = Math.max(peakL, Math.abs(pcm.samples[0][i])); peakR = Math.max(peakR, Math.abs(pcm.samples[1][i])); }
			Files.writeString(Path.of(args[1], "expected-sound.json"), "{\"frames\":" + pcm.frames() + ",\"left\":" + peakL + ",\"right\":" + peakR + ",\"sumL\":" + sumL + ",\"sumR\":" + sumR + "}");
		}
		System.out.println("EngineAssetsF3Test OK");
	}
}
