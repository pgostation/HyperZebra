import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;

/**
 * Tileset pictures for the tile editor's Swing drawing (TileEditView, TilePane): the whole picture, and one tile as a cell of a
 * layer shows it (its flips as TileLayers draws them). Kept while the tileset is unchanged.
 */
final class TileArt {
	private TileArt(){}

	private record Kept(int revision, String picture, HzImage from, int version, BufferedImage image){}
	private static final java.util.Map<OTileset, Kept> PICTURES = new java.util.WeakHashMap<>();
	private static final java.util.Map<OTileset, java.util.Map<Integer, BufferedImage>> TILES = new java.util.WeakHashMap<>();

	/** The tileset's picture, or null */
	static BufferedImage picture(OTileset ts){
		if(ts==null) return null;
		HzImage p = TileLayers.picture(ts);
		if(p==null) return null;
		synchronized(PICTURES){
			Kept k = PICTURES.get(ts);
			if(k!=null && k.revision==ts.revision && k.picture.equals(ts.picture) && k.from==p && k.version==p.version) return k.image;
			BufferedImage b = new BufferedImage(p.width, p.height, BufferedImage.TYPE_INT_ARGB);
			b.setRGB(0, 0, p.width, p.height, p.argb, 0, p.width);
			PICTURES.put(ts, new Kept(ts.revision, ts.picture, p, p.version, b));
			synchronized(TILES){ TILES.remove(ts); }
			return b;
		}
	}

	/** Where tile n is in the picture: x, y (null: outside it) */
	static int[] place(OTileset ts, int n){
		BufferedImage pic = picture(ts);
		if(pic==null || n<1) return null;
		int cols = TileLayers.columns(ts);
		if(cols<1) return null;
		int idx = n-1;
		int x = ts.margin + (idx % cols) * (ts.tileW + ts.spacing), y = ts.margin + (idx / cols) * (ts.tileH + ts.spacing);
		if(x+ts.tileW > pic.getWidth() || y+ts.tileH > pic.getHeight()) return null;
		return new int[]{x, y};
	}

	/** A tile value (with its flips) as one picture of the tile's size, or null */
	static BufferedImage tile(OTileset ts, int value){
		int n = value & OTileLayer.TILE;
		BufferedImage pic = picture(ts);
		int[] at = place(ts, n);
		if(pic==null || at==null) return null;
		synchronized(TILES){
			java.util.Map<Integer, BufferedImage> m = TILES.computeIfAbsent(ts, k -> new java.util.HashMap<>());
			BufferedImage b = m.get(value);
			if(b!=null) return b;
			int tw = ts.tileW, th = ts.tileH;
			boolean fh = (value & OTileLayer.FLIP_H)!=0, fv = (value & OTileLayer.FLIP_V)!=0, fd = (value & OTileLayer.FLIP_D)!=0;
			b = new BufferedImage(tw, th, BufferedImage.TYPE_INT_ARGB);
			for(int y=0; y<th; y++) for(int x=0; x<tw; x++){
				int u = x, t = y;
				if(fv) t = th-1-t;
				if(fh) u = tw-1-u;
				if(fd){ int s = u; u = t; t = s; if(tw!=th){ u = Math.min(u, tw-1); t = Math.min(t, th-1); } }
				b.setRGB(x, y, pic.getRGB(at[0]+u, at[1]+t));
			}
			if(m.size()>4096) m.clear();
			m.put(value, b);
			return b;
		}
	}

	/** Draws a tile value into a rectangle (nearest pixels) */
	static void draw(Graphics2D g, OTileset ts, int value, double x, double y, double w, double h){
		BufferedImage b = tile(ts, value);
		if(b==null) return;
		Object hint = g.getRenderingHint(RenderingHints.KEY_INTERPOLATION);
		g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
		java.awt.geom.AffineTransform at = new java.awt.geom.AffineTransform(w/b.getWidth(), 0, 0, h/b.getHeight(), x, y);
		g.drawImage(b, at, null);
		if(hint!=null) g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, hint);
	}
}
