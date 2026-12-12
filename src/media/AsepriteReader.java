import java.util.ArrayList;
import java.util.List;

/**
 * Aseprite files (.ase, .aseprite; ENGINE-ASSETS-SPEC-ja.md §5.1, F3) as their frames drawn whole: the header, the frames
 * with their durations, layers (visible, opacity, groups hiding their children, the background layer), cels (raw, linked,
 * zlib-compressed; their opacity and z-index), the palette (new and old chunks) for indexed sprites, tags (name, frames,
 * direction, repeat) and slices (named rectangles, for cutting sprites). RGBA, greyscale and indexed pixels; layers are put
 * together with "normal" blending (another blend mode is counted, for the report). Tilemap layers are not drawn.
 * Broken data is an IllegalArgumentException.
 */
final class AsepriteReader {
	private AsepriteReader() {}

	static final int MAX_FRAMES = 2048, MAX_PIXELS = 1 << 24;

	static final class Tag { String name; int from, to, direction, repeat; }
	static final class Slice { String name; int x, y, w, h; int pivotX = -1, pivotY = -1; }
	static final class Sprite {
		int width, height, depth;
		final List<int[]> frames = new ArrayList<>(); final List<Integer> durations = new ArrayList<>();
		final List<Tag> tags = new ArrayList<>(); final List<Slice> slices = new ArrayList<>();
		/** layers with a blend mode other than normal, and tilemap layers (drawn as normal / left out) */
		int otherBlends, tilemaps;
	}

	private static final class Layer { int flags, type, level, blend, opacity; String name; int parent = -1; }
	private static final class Cel { int layer, x, y, opacity, z; int w, h; int[] px; int linkFrame = -1; }

	static boolean looksLikeAseprite(byte[] b) { return b != null && b.length >= 128 && (b[4] & 0xff) == 0xE0 && (b[5] & 0xff) == 0xA5; }

	static Sprite read(byte[] b) {
		if (!looksLikeAseprite(b)) throw new IllegalArgumentException("This is not an Aseprite file");
		try {
			Sprite s = new Sprite();
			int frames = u16(b, 6);
			s.width = u16(b, 8); s.height = u16(b, 10); s.depth = u16(b, 12);
			int flags = (int) u32(b, 14);
			int transparent = b[28] & 0xff;
			if (frames < 1 || frames > MAX_FRAMES || s.width < 1 || s.height < 1 || (long) s.width * s.height * frames > MAX_PIXELS * 4L)
				throw new IllegalArgumentException("The Aseprite file is too large");
			if (s.depth != 32 && s.depth != 16 && s.depth != 8) throw new IllegalArgumentException("The Aseprite file has an unknown colour depth");
			boolean layerOpacity = (flags & 1) != 0;
			int[] palette = new int[256];
			for (int i = 0; i < 256; i++) palette[i] = 0xff000000 | i * 0x010101;
			List<Layer> layers = new ArrayList<>();
			List<List<Cel>> cels = new ArrayList<>();
			int at = 128;
			for (int f = 0; f < frames; f++) {
				long bytes = u32(b, at);
				if (u16(b, at + 4) != 0xF1FA || bytes < 16) throw new IllegalArgumentException("The Aseprite file is broken");
				int old = u16(b, at + 6), dur = u16(b, at + 8);
				long count = u32(b, at + 12);
				if (count == 0) count = old;
				int end = (int) Math.min(b.length, at + bytes);
				int p = at + 16;
				List<Cel> fc = new ArrayList<>();
				Tag lastTag = null;
				for (long c = 0; c < count && p + 6 <= end; c++) {
					long size = u32(b, p);
					int type = u16(b, p + 4);
					int d = p + 6, cend = (int) Math.min(end, p + size);
					if (size < 6) break;
					switch (type) {
						case 0x2004: {
							Layer l = new Layer();
							l.flags = u16(b, d); l.type = u16(b, d + 2); l.level = u16(b, d + 4); l.blend = u16(b, d + 10); l.opacity = b[d + 12] & 0xff;
							l.name = str(b, d + 16);
							if (!layerOpacity) l.opacity = 255;
							for (int i = layers.size() - 1; i >= 0; i--) if (layers.get(i).level < l.level) { l.parent = i; break; }
							if (l.level == 0) l.parent = -1;
							if (l.type == 0 && l.blend != 0) s.otherBlends++;
							if (l.type == 2) s.tilemaps++;
							layers.add(l);
							break;
						}
						case 0x2005: {
							Cel cl = new Cel();
							cl.layer = u16(b, d); cl.x = (short) u16(b, d + 2); cl.y = (short) u16(b, d + 4); cl.opacity = b[d + 6] & 0xff;
							int ct = u16(b, d + 7);
							cl.z = (short) u16(b, d + 9);
							int q = d + 16;
							int bpp = s.depth / 8;
							if (ct == 1) cl.linkFrame = u16(b, q);
							else if (ct == 0 || ct == 2) {
								cl.w = u16(b, q); cl.h = u16(b, q + 2);
								if ((long) cl.w * cl.h > MAX_PIXELS) throw new IllegalArgumentException("The Aseprite file is too large");
								byte[] raw;
								if (ct == 0) { raw = new byte[cl.w * cl.h * bpp]; System.arraycopy(b, q + 4, raw, 0, Math.min(raw.length, cend - q - 4)); }
								else raw = inflate(b, q + 4, cend - q - 4, cl.w * cl.h * bpp);
								cl.px = pixels(raw, cl.w * cl.h, s.depth, palette, transparent, layers.size() > cl.layer && (layers.get(cl.layer).flags & 8) != 0);
							} else break; // a tilemap cel
							fc.add(cl);
							break;
						}
						case 0x2019: {
							long first = u32(b, d + 4), last = u32(b, d + 8);
							int q = d + 20;
							for (long i = first; i <= last && i < 256 && q + 6 <= cend; i++) {
								int fl = u16(b, q);
								palette[(int) i] = (b[q + 5] & 0xff) << 24 | (b[q + 2] & 0xff) << 16 | (b[q + 3] & 0xff) << 8 | (b[q + 4] & 0xff);
								q += 6;
								if ((fl & 1) != 0) q += 2 + u16(b, q);
							}
							break;
						}
						case 0x0004: case 0x0011: {
							int packets = u16(b, d), q = d + 2, idx = 0;
							for (int k = 0; k < packets && q + 2 <= cend; k++) {
								idx += b[q] & 0xff;
								int n = b[q + 1] & 0xff; if (n == 0) n = 256;
								q += 2;
								for (int i = 0; i < n && idx < 256 && q + 3 <= cend; i++, idx++, q += 3) {
									int r = b[q] & 0xff, g = b[q + 1] & 0xff, bl = b[q + 2] & 0xff;
									if (type == 0x0011) { r = r * 255 / 63; g = g * 255 / 63; bl = bl * 255 / 63; }
									palette[idx] = 0xff000000 | r << 16 | g << 8 | bl;
								}
							}
							break;
						}
						case 0x2018: {
							int n = u16(b, d), q = d + 10;
							for (int k = 0; k < n && q + 17 <= cend; k++) {
								Tag t = new Tag();
								t.from = u16(b, q); t.to = u16(b, q + 2); t.direction = b[q + 4] & 0xff; t.repeat = u16(b, q + 5);
								t.name = str(b, q + 17);
								q += 17 + 2 + u16(b, q + 17);
								s.tags.add(t);
								lastTag = t;
							}
							break;
						}
						case 0x2022: {
							int keys = (int) u32(b, d), sf = (int) u32(b, d + 4);
							String name = str(b, d + 12);
							int q = d + 12 + 2 + u16(b, d + 12);
							if (keys > 0 && q + 20 <= cend) {
								Slice sl = new Slice();
								sl.name = name;
								sl.x = (int) u32(b, q + 4); sl.y = (int) u32(b, q + 8); sl.w = (int) u32(b, q + 12); sl.h = (int) u32(b, q + 16);
								int r = q + 20;
								if ((sf & 1) != 0) r += 16;
								if ((sf & 2) != 0 && r + 8 <= cend) { sl.pivotX = (int) u32(b, r); sl.pivotY = (int) u32(b, r + 4); }
								s.slices.add(sl);
							}
							break;
						}
						default:
					}
					p = cend;
				}
				cels.add(fc);
				s.durations.add(dur);
				at += (int) bytes;
			}
			// the frames drawn: layers bottom to top (z-index moves a cel), hidden layers and their children left out
			for (int f = 0; f < frames; f++) {
				int[] canvas = new int[s.width * s.height];
				List<Cel> fc = new ArrayList<>(cels.get(f));
				fc.sort((x, y) -> { int a = x.layer + x.z, c = y.layer + y.z; return a != c ? Integer.compare(a, c) : Integer.compare(x.z, y.z); });
				for (Cel c0 : fc) {
					if (c0.layer >= layers.size()) continue;
					Layer l = layers.get(c0.layer);
					if (l.type != 0 || !visible(layers, c0.layer)) continue;
					Cel c = c0;
					if (c0.linkFrame >= 0 && c0.linkFrame < cels.size()) for (Cel k : cels.get(c0.linkFrame)) if (k.layer == c0.layer && k.px != null) { c = k; break; }
					if (c.px == null) continue;
					int op = c0.opacity * l.opacity / 255;
					for (int y = 0; y < c.h; y++) {
						int cy = c0.y + y;
						if (cy < 0 || cy >= s.height) continue;
						for (int x = 0; x < c.w; x++) {
							int cx = c0.x + x;
							if (cx < 0 || cx >= s.width) continue;
							int src = c.px[y * c.w + x];
							int a = (src >>> 24) * op / 255;
							if (a == 0) continue;
							canvas[cy * s.width + cx] = WebpDecoder.over(a << 24 | src & 0xffffff, canvas[cy * s.width + cx]);
						}
					}
				}
				s.frames.add(canvas);
			}
			return s;
		} catch (ArrayIndexOutOfBoundsException e) {
			throw new IllegalArgumentException("The Aseprite file is cut short");
		}
	}

	private static boolean visible(List<Layer> layers, int i) {
		for (int k = i; k >= 0; k = layers.get(k).parent) if ((layers.get(k).flags & 1) == 0) return false;
		return true;
	}

	private static int[] pixels(byte[] raw, int n, int depth, int[] palette, int transparent, boolean background) {
		int[] px = new int[n];
		for (int i = 0; i < n; i++) {
			if (depth == 32) px[i] = (raw[i * 4 + 3] & 0xff) << 24 | (raw[i * 4] & 0xff) << 16 | (raw[i * 4 + 1] & 0xff) << 8 | (raw[i * 4 + 2] & 0xff);
			else if (depth == 16) { int v = raw[i * 2] & 0xff; px[i] = (raw[i * 2 + 1] & 0xff) << 24 | v * 0x010101; }
			else { int k = raw[i] & 0xff; px[i] = k == transparent && !background ? 0 : palette[k]; }
		}
		return px;
	}

	private static byte[] inflate(byte[] b, int at, int len, int size) {
		java.util.zip.Inflater inf = new java.util.zip.Inflater();
		inf.setInput(b, at, Math.max(0, Math.min(len, b.length - at)));
		byte[] out = new byte[size];
		try {
			int n = 0;
			while (n < size && !inf.finished()) { int k = inf.inflate(out, n, size - n); if (k == 0 && (inf.needsInput() || inf.needsDictionary())) break; n += k; }
		} catch (java.util.zip.DataFormatException e) {
			throw new IllegalArgumentException("The Aseprite file is broken");
		} finally { inf.end(); }
		return out;
	}

	private static String str(byte[] b, int at) { int n = u16(b, at); return new String(b, at + 2, Math.min(n, b.length - at - 2), java.nio.charset.StandardCharsets.UTF_8); }
	private static int u16(byte[] b, int at) { return (b[at] & 0xff) | (b[at + 1] & 0xff) << 8; }
	private static long u32(byte[] b, int at) { return (b[at] & 0xffL) | (b[at + 1] & 0xffL) << 8 | (b[at + 2] & 0xffL) << 16 | (b[at + 3] & 0xffL) << 24; }
}
