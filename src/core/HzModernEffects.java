/** Frames for HyperZebra's visual effects, shared by Java and the Web player. */
final class HzModernEffects {
    static final int FADE=28, MOSAIC=29, BLUR=30, BLOCK_DISSOLVE=31, RADIAL_WIPE=32, CIRCLE_OPEN=33, CIRCLE_CLOSE=34,
        CROSS_ZOOM=35, PAGE_TURN_LEFT=36, PAGE_TURN_RIGHT=37;

    private final int width, height, largest;
    private int[] scratch, blurScratch, blocks;
    private int columns, blockSize;

    int width() { return width; }
    int height() { return height; }
    HzModernEffects(int width, int height) {
        this.width = width;
        this.height = height;
        largest = Math.max(width, height);
    }

    boolean frame(int effect, int[] old, int[] next, int[] out, double t) {
        switch (effect) {
            case FADE -> mix(old, next, out, t);
            case MOSAIC -> {
                int maxBlock = Math.max(4, largest / 16);
                int size = 1 + (int) Math.round((maxBlock - 1) * (1 - Math.abs(2 * t - 1)));
                if (scratch == null) scratch = new int[out.length];
                mix(old, next, scratch, smoothstep(0.42, 0.58, t));
                pixelate(scratch, out, width, height, size);
            }
            case BLUR -> {
                mix(old, next, out, smoothstep(0.3, 0.7, t));
                blur(out, Math.max(3, largest / 28.0) * Math.sin(Math.PI * t));
            }
            case BLOCK_DISSOLVE -> blockDissolve(old, next, out, t);
            case RADIAL_WIPE, CIRCLE_OPEN, CIRCLE_CLOSE -> circle(effect, old, next, out, t);
            case CROSS_ZOOM -> {
                double fade = smoothstep(0.4, 0.6, t);
                zoom(old, out, 1 + 6 * t * t);
                if (fade > 0) {
                    if (scratch == null) scratch = new int[out.length];
                    zoom(next, scratch, 1 + 6 * (1 - t) * (1 - t));
                    mix(out, scratch, out, fade);
                }
                blur(out, Math.max(3, largest / 32.0) * Math.pow(Math.sin(Math.PI * t), 2));
            }
            case PAGE_TURN_LEFT, PAGE_TURN_RIGHT -> pageTurn(old, next, out, width, height, smoothstep(0, 1, t), effect == PAGE_TURN_LEFT);
            default -> { return false; }
        }
        for (int i = 0; i < out.length; i++) out[i] |= 0xFF000000;
        return true;
    }

    private void blur(int[] pixels, double radius) {
        if (radius < 0.75) return;
        if (blurScratch == null) blurScratch = new int[pixels.length];
        int r = Math.max(1, (int) Math.round(radius / 1.6));
        boxBlur(pixels, blurScratch, width, height, r);
        boxBlur(pixels, blurScratch, width, height, r);
    }

    private void blockDissolve(int[] old, int[] next, int[] out, double t) {
        if (blocks == null) {
            blockSize = Math.max(8, largest / 24);
            columns = (width + blockSize - 1) / blockSize;
            int rows = (height + blockSize - 1) / blockSize;
            blocks = new int[columns * rows];
            for (int i = 0; i < blocks.length; i++) blocks[i] = i;
            java.util.Random random = new java.util.Random(0x5EED);
            for (int i = blocks.length - 1; i > 0; i--) {
                int j = random.nextInt(i + 1);
                int value = blocks[i];
                blocks[i] = blocks[j];
                blocks[j] = value;
            }
        }
        System.arraycopy(old, 0, out, 0, out.length);
        int count = (int) (blocks.length * t);
        for (int i = 0; i < count; i++) {
            int x = blocks[i] % columns * blockSize, y = blocks[i] / columns * blockSize;
            int span = Math.min(blockSize, width - x);
            for (int row = y; row < Math.min(y + blockSize, height); row++) {
                int offset = row * width + x;
                System.arraycopy(next, offset, out, offset, span);
            }
        }
    }

    private void circle(int effect, int[] old, int[] next, int[] out, double t) {
        double radius = Math.hypot(width, height) / 2 + 1;
        double edge = radius * (effect == CIRCLE_CLOSE ? 1 - t : t);
        double angle = Math.PI * 2 * t;
        for (int y = 0; y < height; y++) {
            double dy = y + 0.5 - height / 2.0;
            for (int x = 0; x < width; x++) {
                double dx = x + 0.5 - width / 2.0;
                boolean reveal;
                if (effect == RADIAL_WIPE) {
                    double a = Math.atan2(dx, -dy);
                    reveal = (a < 0 ? a + Math.PI * 2 : a) <= angle;
                } else {
                    boolean inside = dx * dx + dy * dy <= edge * edge;
                    reveal = effect == CIRCLE_OPEN ? inside : !inside;
                }
                int i = y * width + x;
                out[i] = reveal ? next[i] : old[i];
            }
        }
    }

    private void zoom(int[] source, int[] out, double scale) {
        double cx = (width - 1) / 2.0, cy = (height - 1) / 2.0;
        for (int y = 0; y < height; y++) {
            int row = (int) Math.round(cy + (y - cy) / scale) * width;
            for (int x = 0; x < width; x++)
                out[y * width + x] = source[row + (int) Math.round(cx + (x - cx) / scale)];
        }
    }

    static double smoothstep(double from, double to, double x) {
        double t = Math.max(0, Math.min(1, (x - from) / (to - from)));
        return t * t * (3 - 2 * t);
    }

	/** out = a*(1-t) + b*t(各色8ビット) */
	static void mix(int[] a, int[] b, int[] out, double t){
		int k = (int)Math.round(t*256), j = 256-k;
		if(k<=0){ System.arraycopy(a, 0, out, 0, out.length); return; }
		if(k>=256){ System.arraycopy(b, 0, out, 0, out.length); return; }
		for(int i=0; i<out.length; i++){
			int p = a[i], q = b[i];
			out[i] = (((p&0xFF00FF)*j + (q&0xFF00FF)*k)>>>8 & 0xFF00FF) | (((p&0xFF00)*j + (q&0xFF00)*k)>>>8 & 0xFF00);
		}
	}

	/** 明るさを factor(0..1)倍にする */
	private static int shade(int p, double factor){
		int k = (int)(factor*256);
		if(k>=256) return p;
		return ((p&0xFF00FF)*k>>>8 & 0xFF00FF) | ((p&0xFF00)*k>>>8 & 0xFF00);
	}

	/** block 四方のモザイク。升目は画面の中央に揃える */
	static void pixelate(int[] src, int[] out, int width, int height, int block){
		if(block<=1){ System.arraycopy(src, 0, out, 0, out.length); return; }
		int ox = -((block - width%block)%block)/2, oy = -((block - height%block)%block)/2;
		for(int by=oy; by<height; by+=block){
			int y0 = Math.max(0, by), y1 = Math.min(height, by+block);
			for(int bx=ox; bx<width; bx+=block){
				int x0 = Math.max(0, bx), x1 = Math.min(width, bx+block);
				long r=0, g=0, bl=0;
				for(int y=y0; y<y1; y++) for(int x=x0, i=y*width+x0; x<x1; x++, i++){
					int p = src[i]; r += p>>16&0xFF; g += p>>8&0xFF; bl += p&0xFF;
				}
				int n = (y1-y0)*(x1-x0);
				int avg = (int)(r/n)<<16 | (int)(g/n)<<8 | (int)(bl/n);
				for(int y=y0; y<y1; y++) java.util.Arrays.fill(out, y*width+x0, y*width+x1, avg);
			}
		}
	}

	/** 半径 r の箱型ぼかし(横、縦の順)。結果は p に戻る。端は端の画素を延ばす */
	static void boxBlur(int[] p, int[] tmp, int w, int h, int r){
		blurLine(p, tmp, w, h, r, 1, w);
		blurLine(tmp, p, h, w, r, w, 1);
	}

	/** lines 本の線(長さ length、画素の間隔 step、線の間隔 lineStep)をそれぞれぼかす */
	private static void blurLine(int[] src, int[] out, int length, int lines, int r, int step, int lineStep){
		int div = 2*r+1;
		for(int line=0; line<lines; line++){
			int base = line*lineStep;
			int sr=0, sg=0, sb=0;
			for(int i=-r; i<=r; i++){
				int q = src[base + Math.max(0, Math.min(length-1, i))*step];
				sr += q>>16&0xFF; sg += q>>8&0xFF; sb += q&0xFF;
			}
			for(int i=0; i<length; i++){
				out[base+i*step] = (sr/div)<<16 | (sg/div)<<8 | sb/div;
				int qo = src[base + Math.max(0, i-r)*step], qi = src[base + Math.min(length-1, i+r+1)*step];
				sr += (qi>>16&0xFF) - (qo>>16&0xFF); sg += (qi>>8&0xFF) - (qo>>8&0xFF); sb += (qi&0xFF) - (qo&0xFF);
			}
		}
	}

	/** 紙をめくる1コマ。折り目は少し傾いた直線で、その先の紙は半径 r の円筒に巻き付き、巻き切った分は裏返って
	 *  折り目の手前に重なる。progress 0 で古い画面、1 で新しい画面だけになる */
	static void pageTurn(int[] old, int[] neu, int[] out, int width, int height, double progress, boolean toLeft){
		//n: 動かない側から、めくれる縁への向き(右下の角から始まるよう少し下へ傾ける)
		double nx = toLeft ? 1 : -1, ny = 0.3, len = Math.hypot(nx, ny);
		nx /= len; ny /= len;
		double sMin = Math.min(0, width*nx) + Math.min(0, height*ny), sMax = Math.max(0, width*nx) + Math.max(0, height*ny);
		double r = Math.max(8, Math.min(width, height)/7.0);
		double shadowWidth = r*0.9;
		double c = sMax + (sMin - r - shadowWidth - sMax)*progress; //折り目の位置(最後は影も画面の外へ)
		for(int y=0; y<height; y++){
			int row = y*width;
			for(int x=0; x<width; x++){
				double s = x*nx + y*ny;
				int i = row+x;
				if(s > c+r){ //巻き上がった紙の外: 新しい画面と紙の影
					double d = s-(c+r);
					out[i] = d>=shadowWidth ? neu[i] : shade(neu[i], 0.6+0.4*d/shadowWidth);
					continue;
				}
				//手前(高い)層から: 平らに重なった裏面 → 円筒の裏側 → 円筒の表側
				int pixel = -1;
				if(s < c){
					double s0 = 2*c + Math.PI*r - s;
					int q = sample(old, width, height, x + (s0-s)*nx, y + (s0-s)*ny);
					if(q!=-1) pixel = paperBack(q, 0.97);
				}
				else{
					double angle = Math.asin(Math.min(1, (s-c)/r));
					double s0 = c + (Math.PI-angle)*r;
					int q = sample(old, width, height, x + (s0-s)*nx, y + (s0-s)*ny);
					if(q!=-1) pixel = paperBack(q, 0.72+0.25*Math.cos(angle));
					else{
						s0 = c + angle*r;
						q = sample(old, width, height, x + (s0-s)*nx, y + (s0-s)*ny);
						if(q!=-1) pixel = shade(q, 0.55+0.45*Math.cos(angle));
					}
				}
				if(pixel!=-1) out[i] = pixel;
				else if(s < c) out[i] = old[i]; //まだめくれていない紙
				else out[i] = shade(neu[i], 0.6); //巻きの下
			}
		}
	}

	/** 画像の (x, y) に最も近い画素。外なら -1 */
	private static int sample(int[] image, int width, int height, double x, double y){
		int xi = (int)Math.floor(x+0.5), yi = (int)Math.floor(y+0.5);
		if(xi<0 || yi<0 || xi>=width || yi>=height) return -1;
		return image[yi*width+xi] & 0xFFFFFF;
	}

	/** 紙の裏: 表の絵がうっすら透けた白い紙を light の明るさで */
	private static int paperBack(int p, double light){
		int q = ((p&0xFF00FF)*51>>>8 & 0xFF00FF) | ((p&0xFF00)*51>>>8 & 0xFF00); //表の20%
		q += 0xCCCCCC; //紙の白80%
		return shade(q, light);
	}
}
