import java.awt.Color;
import java.awt.Font;
import java.awt.FontMetrics;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import javax.imageio.ImageIO;

/**
 * A stack's icon for the apps it is exported as (PwaExport: the web page's home screen icons; AppleExport; GodotExport):
 * the stack's own icon.png, else its first card's picture, else its name's first letter, cut square on its edge colour.
 */
final class StackIcon {
	private StackIcon(){}

	/** The picture the icons are made of: the stack's icon.png, its first card's picture, or none (null) */
	static BufferedImage art(OStack stack) {
		File dir = stack.file == null ? null : stack.file.getAbsoluteFile().getParentFile();
		try {
			if (dir != null) {
				File own = new File(dir, "icon.png");
				if (own.isFile()) { BufferedImage b = ImageIO.read(own); if (b != null) return b; }
				OCard first = stack.cardIdList.isEmpty() ? null : stack.GetCardbyId(stack.cardIdList.get(0));
				for (String bitmap : new String[]{first == null ? null : first.bitmapName, first == null || first.bg == null ? null : first.bg.bitmapName}) {
					if (bitmap == null || bitmap.isEmpty()) continue;
					File f = new File(dir, bitmap);
					if (!f.isFile()) continue;
					BufferedImage b = ImageIO.read(f);
					if (b != null) return b;
				}
			}
		} catch (IOException | RuntimeException e) { /* (a picture that cannot be read: the letter instead) */ }
		return letter(stack.name);
	}
	/** A square with the stack's first letter (no picture of its own) */
	static BufferedImage letter(String name) {
		BufferedImage im = new BufferedImage(512, 512, BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = im.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING, RenderingHints.VALUE_TEXT_ANTIALIAS_ON);
		g.setColor(new Color(0x1d2a44)); g.fillRect(0, 0, 512, 512);
		String t = name == null || name.isBlank() ? "H" : name.trim().substring(0, name.trim().offsetByCodePoints(0, 1)).toUpperCase(java.util.Locale.ROOT);
		g.setFont(new Font("SansSerif", Font.BOLD, 300));
		FontMetrics m = g.getFontMetrics();
		g.setColor(Color.WHITE);
		g.drawString(t, (512 - m.stringWidth(t)) / 2, (512 - m.getHeight()) / 2 + m.getAscent());
		g.dispose();
		return im;
	}
	/** The colour round the picture's edge (the icon's and the splash screen's background) */
	static Color edgeColour(BufferedImage b) {
		long r = 0, g = 0, bl = 0; int n = 0;
		int w = b.getWidth(), h = b.getHeight();
		for (int i = 0; i < 64; i++) {
			int[][] at = {{i * (w - 1) / 63, 0}, {i * (w - 1) / 63, h - 1}, {0, i * (h - 1) / 63}, {w - 1, i * (h - 1) / 63}};
			for (int[] p : at) { int c = b.getRGB(p[0], p[1]); if ((c >>> 24) < 128) continue; r += (c >> 16) & 255; g += (c >> 8) & 255; bl += c & 255; n++; }
		}
		return n == 0 ? new Color(0x1d2a44) : new Color((int) (r / n), (int) (g / n), (int) (bl / n));
	}
	/** An icon of size: the picture's middle square (maskable: inside the safe circle, 80%) on the edge colour */
	static BufferedImage icon(BufferedImage art, int size, boolean maskable, Color back) {
		BufferedImage out = new BufferedImage(size, size, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = out.createGraphics();
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_BICUBIC);
		g.setRenderingHint(RenderingHints.KEY_RENDERING, RenderingHints.VALUE_RENDER_QUALITY);
		g.setColor(back); g.fillRect(0, 0, size, size);
		int w = art.getWidth(), h = art.getHeight(), side = Math.min(w, h);
		int inner = maskable ? Math.round(size * 0.8f) : size, at = (size - inner) / 2;
		g.drawImage(art, at, at, at + inner, at + inner, (w - side) / 2, (h - side) / 2, (w - side) / 2 + side, (h - side) / 2 + side, null);
		g.dispose();
		return out;
	}
}
