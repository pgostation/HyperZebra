import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.Locale;
import java.util.Map;
import java.util.stream.IntStream;

/**
 * The script of imageFilter and the screenFilter: HyperTalk run once for every pixel, on numbers only, so that any
 * filter can be written in a stack (grayscale, blur, a wave, a mosaic...) and still run at the speed of a built-in one.
 *
 * <p>It starts with r, g, b, a = the pixel (0-255), x, y = where it is (from 0 at the top left), w, h = the size of the
 * image, width, height = the size of the result (the same unless imageFilter is given one), scale = the screen's
 * magnification (1 for images). It may read any pixel of the image: red(x, y), green(x, y), blue(x, y), alpha(x, y),
 * lum(x, y) (edges repeat, between pixels is blended), and take one whole: get pixel x, y (outside the image: clear).
 * What r, g, b, a hold at the end is the new pixel.
 *
 * <p>Statements: put … into, add … to, subtract … from, multiply … by, divide … by, get pixel, if … then [… else …]
 * on one line or as a block to end if, repeat with v = a [down] to b / repeat n [times] / repeat while|until c / repeat,
 * to end repeat, exit repeat, next repeat, -- comments. Lines may also be separated by ";". Operators and functions
 * as in HyperTalk: + - * / div mod ^, = is <> is not < > <= >=, and or not, abs min max sqrt sin cos tan atan exp ln
 * log2 round trunc random, pi, true, false. Other variables start at 0 for every pixel.
 */
final class TalkPixelScript implements Pixels.Program {
	static final int X = 0, Y = 1, W = 2, H = 3, WIDTH = 4, HEIGHT = 5, R = 6, G = 7, B = 8, A = 9, SCALE = 10, TIME = 11,
        PROGRESS = 12, STRENGTH = 13, FIRST = 14;
	private static final String[] BUILT_IN = {"x", "y", "w", "h", "width", "height", "r", "g", "b", "a", "scale", "time", "progress", "strength"};
	/** random(k) (not ThreadLocalRandom: TeaVM's cannot be made, its Random constructor calls the setSeed it refuses) */
	private static final java.util.Random RANDOM = new java.util.Random();
	/** Steps of loops one pixel may take: a loop that does not end stops with an error, the card window is not frozen */
	static final long STEPS_PER_PIXEL = 200_000;

	final String source;
	private final Stmt body;
	private final int slots;
    private final RowWipe rowWipe;
    final boolean readsTime;

    private TalkPixelScript(String source, Stmt body, int slots, boolean readsTime, RowWipe rowWipe) {
        this.source=source; this.body=body; this.slots=slots; this.readsTime=readsTime;
        this.rowWipe=rowWipe;
    }

    public boolean isRowWipe() { return rowWipe != null; }
    public boolean readsTime() { return readsTime; }

	// ---- running ----

	private static final class Ctx {
		final double[] v;
		final int[] src;
		final int sw, sh;
		long budget;
        int[] next;
        double[] params;
        FrameBudget frame;
        long random;
		Ctx(int slots, int[] src, int sw, int sh) { v = new double[slots]; this.src = src; this.sw = sw; this.sh = sh; }

        void step(int cost) {
            budget -= cost;
            if (budget < 0) throw new Stop(0, 0);
            if (frame != null) frame.spend(cost);
        }

        long random(long limit) {
            if (frame == null) return RANDOM.nextLong(limit);
            random = random * 6364136223846793005L + 1442695040888963407L;
            return (random >>> 1) % limit;
        }
	}

    private static final class FrameBudget {
        private static final long MAX_WORK = 6_000_000, MAX_NANOS = 75_000_000;
        final java.util.function.BooleanSupplier cancel;
        final PixelEffects.PaintBudget paint=PixelEffects.paintBudget();
        final long start = System.nanoTime();
        long left = MAX_WORK, nextCheck = MAX_WORK;
        FrameBudget(java.util.function.BooleanSupplier cancel) { this.cancel=cancel; }
        void spend(int cost) {
            left -= cost;
            if (left < 0) throw new Stop(0,0);
            if (paint!=null && !paint.spend(cost)) throw new Stop(-2,0);
            if (left <= nextCheck) {
                if (cancel.getAsBoolean() || paint!=null && paint.cancelled.getAsBoolean()) throw new Stop(-1,0);
                if ((paint==null || !paint.offline) && System.nanoTime()-start > MAX_NANOS) throw new Stop(0,0);
                nextCheck=left-512;
            }
        }
    }

	private static final class Stop extends RuntimeException {
		private static final long serialVersionUID = 1L;
		final int x, y;
		Stop(int x, int y) { super(null, null, false, false); this.x = x; this.y = y; }
	}

	/** The script over src, giving an image of outW x outH (src's own size for a filter) */
	BufferedImage run(BufferedImage src, int outW, int outH, double scale) throws xTalkException {
		int sw = src.getWidth(), sh = src.getHeight();
		int[] in = ((DataBufferInt)src.getRaster().getDataBuffer()).getData();
		BufferedImage out = new BufferedImage(outW, outH, BufferedImage.TYPE_INT_ARGB);
		int[] o = ((DataBufferInt)out.getRaster().getDataBuffer()).getData();
		boolean script = !java.awt.EventQueue.isDispatchThread();//a script's call: Command-period stops it (TTalk.stop)
		try {
			IntStream.range(0, outH).parallel().forEach(row -> {
				if(script && TTalk.stop) throw new Stop(-1, row);
				Ctx c = new Ctx(slots, in, sw, sh);
                for(int x=0; x<outW; x++) {
                    try { o[row*outW+x]=pixel(c,x,row,outW,outH,scale,0,0,1); }
                    catch(Stop stop) { throw new Stop(x,row); }
                }
			});
		}catch(RuntimeException e){
			Throwable t = e;
			while(t != null && !(t instanceof Stop)) t = t.getCause();
			if(t == null) throw e;
			Stop s = (Stop)t;
			if(s.x < 0) throw new xTalkException("The image script was interrupted");
			throw new xTalkException("The image script runs too long at the pixel {0},{1}", s.x, s.y);
		}
		return out;
	}

	/** The same on raw ARGB buffers, one row after another (the core's: the browser player has one thread) */
	public void runImage(int[] in, int sw, int sh, int[] out, int outW, int outH, double scale, java.util.function.BooleanSupplier stop) throws xTalkException {
		Ctx c = new Ctx(slots, in, sw, sh);
		for(int y=0; y<outH; y++) {
			if(stop.getAsBoolean()) throw new xTalkException("The image script was interrupted");
			for(int x=0; x<outW; x++) {
				try { out[y*outW+x] = pixel(c,x,y,outW,outH,scale,0,0,1); }
				catch(Stop s) { throw new xTalkException("The image script runs too long at the pixel {0},{1}", x, y); }
			}
		}
	}

    /** Bounded, deterministic evaluation on raw ARGB buffers for portable effects. */
    public void runEffect(int[] input, int[] next, int[] output, int width, int height, double scale,
            double time, double progress, double strength, double[] parameters,
            java.util.function.BooleanSupplier cancel) throws xTalkException {
        Ctx c=new Ctx(slots,input,width,height);
        c.next=next;
        c.params=parameters;
        c.frame=new FrameBudget(cancel);
        try {
            if (rowWipe!=null && next!=null) {
                rowWipe.render(c,output,scale,time,progress,strength);
                return;
            }
            for (int y=0; y<height; y++) for (int x=0; x<width; x++) {
                c.frame.spend(1);
                c.random=0x5EEDL ^ (long)x*73856093 ^ (long)y*19349663;
                output[y*width+x]=pixel(c,x,y,width,height,scale,time,progress,strength);
            }
        } catch (Stop stop) {
            if (stop.x==-2) throw new PixelEffects.PaintLimit();
            if (stop.x<0) throw new xTalkException("Pixel effect interrupted");
            throw new xTalkException("Pixel effect exceeded its frame budget");
        }
    }

    private int pixel(Ctx c,int x,int y,int width,int height,double scale,double time,double progress,double strength) {
        double[] v=c.v;
        java.util.Arrays.fill(v,FIRST,v.length,0);
        v[X]=x; v[Y]=y; v[W]=c.sw; v[H]=c.sh; v[WIDTH]=width; v[HEIGHT]=height; v[SCALE]=scale;
        v[TIME]=time; v[PROGRESS]=progress; v[STRENGTH]=c.frame==null?0:strength;
        int p=x<c.sw && y<c.sh ? c.src[y*c.sw+x] : 0;
        v[R]=p>>16&255; v[G]=p>>8&255; v[B]=p&255; v[A]=p>>>24;
        c.budget=c.frame==null?STEPS_PER_PIXEL:4096;
        body.run(c);
        return c255(v[A])<<24 | c255(v[R])<<16 | c255(v[G])<<8 | c255(v[B]);
    }

	private static int c255(double v) { return v > 0 ? v < 255 ? (int)(v + 0.5) : 255 : 0; }//NaN is 0

	/** A channel of the image at fx, fy: edges repeat, between pixels blended. shift 16 red, 8 green, 0 blue, 24 alpha */
	private static double sample(Ctx c, int[] image, double fx, double fy, int shift) {
		int sw = c.sw, sh = c.sh;
		if(image==null || !Double.isFinite(fx) || !Double.isFinite(fy)) return 0;
        fx=Math.max(0,Math.min(sw-1,fx)); fy=Math.max(0,Math.min(sh-1,fy));
		int ix = (int)Math.floor(fx), iy = (int)Math.floor(fy);
		double tx = fx - ix, ty = fy - iy;
		if(tx == 0 && ty == 0) return image[clamp(iy, sh)*sw + clamp(ix, sw)] >>> shift & 255;
		int x0 = clamp(ix, sw), x1 = clamp(ix+1, sw), y0 = clamp(iy, sh), y1 = clamp(iy+1, sh);
		double top = (image[y0*sw + x0] >>> shift & 255) * (1-tx) + (image[y0*sw + x1] >>> shift & 255) * tx;
		double bottom = (image[y1*sw + x0] >>> shift & 255) * (1-tx) + (image[y1*sw + x1] >>> shift & 255) * tx;
		return top * (1-ty) + bottom * ty;
	}

	private static int clamp(int i, int n) { return i < 0 ? 0 : i >= n ? n-1 : i; }

	/** get pixel fx, fy: the four channels, clear outside the image */
	private static void take(Ctx c, int[] image, double fx, double fy) {
		double[] v = c.v;
		if(image==null || !(fx > -1 && fy > -1 && fx < c.sw && fy < c.sh)) { v[R] = v[G] = v[B] = v[A] = 0; return; }
		v[R] = sample(c, image, fx, fy, 16); v[G] = sample(c, image, fx, fy, 8); v[B] = sample(c, image, fx, fy, 0); v[A] = sample(c, image, fx, fy, 24);
		if(fx < 0 || fy < 0 || fx > c.sw-1 || fy > c.sh-1) {//the edge fades out
			double k = Math.min(1, Math.min(fx+1, c.sw-fx)) * Math.min(1, Math.min(fy+1, c.sh-fy));
			v[A] *= k;
		}
	}

	// ---- the compiled tree ----

	private interface Num { double v(Ctx c); }
	private interface Stmt { int run(Ctx c); }//0 on, 1 exit repeat, 2 next repeat
	private static final int ON = 0, EXIT = 1, NEXT = 2;

    /** A left-to-right wipe can copy original pixels on either side of the edge in each row. */
    private record RowWipe(Num edge, int cost) {
        void render(Ctx c, int[] output, double scale, double time, double progress, double strength) {
            c.v[W]=c.v[WIDTH]=c.sw;
            c.v[H]=c.v[HEIGHT]=c.sh;
            c.v[SCALE]=scale;
            c.v[TIME]=time;
            c.v[PROGRESS]=progress;
            c.v[STRENGTH]=strength;
            for (int y=0; y<c.sh; y++) {
                c.frame.spend(cost);
                c.v[Y]=y;
                int split=Math.max(0,Math.min(c.sw,(int)Math.ceil(edge.v(c))));
                int start=y*c.sw;
                System.arraycopy(c.next,start,output,start,split);
                System.arraycopy(c.src,start+split,output,start+split,c.sw-split);
            }
        }
    }

	private static Stmt block(ArrayList<Stmt> list) {
		Stmt[] s = list.toArray(new Stmt[0]);
		if(s.length == 1) return s[0];
		return c -> {
			for(Stmt t : s) { int r = t.run(c); if(r != ON) return r; }
			return ON;
		};
	}

	// ---- compiling ----

	private static final LinkedHashMap<String,TalkPixelScript> compiled = new LinkedHashMap<>(32, 0.75f, true) {
		@Override protected boolean removeEldestEntry(Map.Entry<String,TalkPixelScript> e) { return size() > 32; }
	};

	static synchronized TalkPixelScript compile(String source) throws xTalkException {
        return compile(source,0);
    }

    static synchronized TalkPixelScript compileEffect(String source,boolean transition) throws xTalkException {
        if (source.length()>8192) throw new xTalkException("Pixel effect script is too large");
        return compile(source,transition?2:1);
    }

    private static TalkPixelScript compile(String source,int mode) throws xTalkException {
        String key=mode+"\u0000"+source;
		TalkPixelScript hit = compiled.get(key);
		if(hit != null) return hit;
		Compiler k = new Compiler(source,mode);
		Stmt body = k.lines(0, null);
		if(k.at < k.lines.size()) throw k.wrong(k.at);
		TalkPixelScript script = new TalkPixelScript(source, body, k.names.size(), k.readsTime,
            mode==2 ? k.rowWipe() : null);
		compiled.put(key, script);
		return script;
	}

	private static final class Line {
		final int number;
		final String text;
		final String[] t;
		Line(int number, String text, String[] t) { this.number = number; this.text = text; this.t = t; }
	}

	private static final class Compiler {
		final ArrayList<Line> lines = new ArrayList<>();
		final HashMap<String,Integer> names = new HashMap<>();
		int at;
		//within the line being read
		String[] t;
		int p;
		Line line;
        final int mode;
        boolean readsTime;
        int nesting;

		Compiler(String source,int mode) throws xTalkException {
            this.mode=mode;
            int count=0;
			for(String b : BUILT_IN) names.put(b, names.size());
			String[] physical = source.split("\r\n|\r|\n", -1);
			for(int n=0; n<physical.length; n++) {
				String text = physical[n];
				int comment = text.indexOf("--");
				if(comment >= 0) text = text.substring(0, comment);
				for(String part : text.split(";")) {
					String[] tokens = tokens(part, n+1);
                    count+=tokens.length;
                    if (mode!=0 && (tokens.length>96 || count>1024)) throw new xTalkException("Pixel effect script is too large");
					if(tokens.length > 0) lines.add(new Line(n+1, part.trim(), tokens));
				}
			}
		}

		xTalkException wrong(int index) {
			Line l = index < lines.size() ? lines.get(index) : lines.isEmpty() ? new Line(1, "", new String[0]) : lines.get(lines.size()-1);
			return new xTalkException("Can't understand the image script at line {0}: {1}", l.number, l.text);
		}
		xTalkException wrong() { return new xTalkException("Can't understand the image script at line {0}: {1}", line.number, line.text); }

		private static String[] tokens(String s, int number) throws xTalkException {
			ArrayList<String> out = new ArrayList<>();
			int i = 0, n = s.length();
			while(i < n) {
				char c = s.charAt(i);
				if(Character.isWhitespace(c) || c == '¬') { i++; continue; }
				if(Character.isDigit(c) || c == '.' && i+1 < n && Character.isDigit(s.charAt(i+1))) {
					int j = i;
					while(j < n && (Character.isDigit(s.charAt(j)) || s.charAt(j) == '.')) j++;
					if(j < n && (s.charAt(j) == 'e' || s.charAt(j) == 'E') && j+1 < n && (Character.isDigit(s.charAt(j+1)) ||
							(s.charAt(j+1) == '-' || s.charAt(j+1) == '+') && j+2 < n && Character.isDigit(s.charAt(j+2)))) {
						j += 2;
						while(j < n && Character.isDigit(s.charAt(j))) j++;
					}
					out.add(s.substring(i, j)); i = j; continue;
				}
				if(Character.isLetter(c) || c == '_') {
					int j = i;
					while(j < n && (Character.isLetterOrDigit(s.charAt(j)) || s.charAt(j) == '_')) j++;
					out.add(s.substring(i, j).toLowerCase(Locale.ROOT)); i = j; continue;
				}
				if(i+1 < n) {
					String two = s.substring(i, i+2);
					if(two.equals("<=") || two.equals(">=") || two.equals("<>")) { out.add(two); i += 2; continue; }
				}
				if("+-*/^()=<>,≤≥≠".indexOf(c) >= 0) { out.add(String.valueOf(c)); i++; continue; }
				throw new xTalkException("Can't understand the image script at line {0}: {1}", number, s.trim());
			}
			return out.toArray(new String[0]);
		}

		// -- statements --

		/** Lines from {@code at} up to one that starts with one of the words in {@code ends} (left for the caller) */
		Stmt lines(int depth, String[] ends) throws xTalkException {
			ArrayList<Stmt> list = new ArrayList<>();
			while(at < lines.size()) {
				Line l = lines.get(at);
				if(ends != null) for(String e : ends) if(l.t[0].equals(e)) return block(list);
				list.add(statement());
			}
			if(ends != null) throw wrong(lines.size()-1);//no end if / end repeat
			return list.isEmpty() ? c -> ON : block(list);
		}

		private void begin(int index) { line = lines.get(index); t = line.t; p = 0; }
		private boolean is(String w) { return p < t.length && t[p].equals(w); }
		private void expect(String w) throws xTalkException { if(!is(w)) throw wrong(); p++; }
		private void end() throws xTalkException { if(p != t.length) throw wrong(); }
		private String name() throws xTalkException {
			if(p >= t.length || !Character.isLetter(t[p].charAt(0)) || KEYWORDS.contains(t[p])) throw wrong();
			return t[p++];
		}
		private int slot(String n) { return names.computeIfAbsent(n, k -> names.size()); }

        private static final String[] TAKE_NEXT = {"get", "next", "pixel", "x", ",", "y"};
        private static final java.util.Set<String> ROW_INPUTS = java.util.Set.of(
            "y", "w", "h", "width", "height", "scale", "time", "progress", "strength", "param", "pi",
            "+", "-", "*", "/", "^", "(", ")", "div", "mod");

        /** Recognise a single if x < edge with no else and a same-coordinate copy of the next pixel. */
        RowWipe rowWipe() throws xTalkException {
            if (lines.size()!=1 && lines.size()!=3) return null;
            begin(0);
            int then=t.length-1;
            if (lines.size()==1) {
                then-=TAKE_NEXT.length;
                if (then<4 || !java.util.Arrays.equals(t,then+1,t.length,TAKE_NEXT,0,TAKE_NEXT.length)) return null;
            } else if (then<4 || !java.util.Arrays.equals(lines.get(1).t,TAKE_NEXT)
                    || !java.util.Arrays.equals(lines.get(2).t,new String[]{"end","if"})) return null;
            if (!t[0].equals("if") || !t[1].equals("x") || !t[2].equals("<") || !t[then].equals("then")) return null;
            for (int i=3; i<then; i++) {
                char first=t[i].charAt(0);
                if (!Character.isDigit(first) && first!='.' && !ROW_INPUTS.contains(t[i])) return null;
            }
            p=3;
            Num edge=expr();
            return p==then ? new RowWipe(edge,then) : null;
        }

		Stmt statement() throws xTalkException {
			begin(at++);
			Stmt s = simple();
			return s;
		}

		/** One statement from p (if and repeat may take the lines after) */
		private Stmt simple() throws xTalkException {
            if (mode==0) return compileStatement();
            if (++nesting>24) throw wrong();
            int cost=t.length-p;
            try {
                Stmt statement=compileStatement();
                return c -> { c.step(cost); return statement.run(c); };
            } finally { nesting--; }
        }

        private Stmt compileStatement() throws xTalkException {
			if(p >= t.length) throw wrong();
			String w = t[p++];
			switch(w) {
				case "put": {
					Num e = expr(); expect("into"); int v = slot(name()); end();
					return c -> { c.v[v] = e.v(c); return ON; };
				}
				case "add": {
					Num e = expr(); expect("to"); int v = slot(name()); end();
					return c -> { c.v[v] += e.v(c); return ON; };
				}
				case "subtract": {
					Num e = expr(); expect("from"); int v = slot(name()); end();
					return c -> { c.v[v] -= e.v(c); return ON; };
				}
				case "multiply": case "divide": {
					int v = slot(name()); expect("by"); Num e = expr(); end();
					if(w.equals("multiply")) return c -> { c.v[v] *= e.v(c); return ON; };
					return c -> { c.v[v] /= e.v(c); return ON; };
				}
				case "get": {
                    boolean incoming=mode==2 && is("next");
                    if (incoming) p++;
					expect("pixel"); Num fx = expr(); expect(","); Num fy = expr(); end();
					return c -> { take(c,incoming?c.next:c.src,fx.v(c),fy.v(c)); return ON; };
				}
				case "exit": expect("repeat"); end(); return c -> EXIT;
				case "next": expect("repeat"); end(); return c -> NEXT;
				case "if": return ifStatement();
				case "repeat": return repeat();
				default: p--; throw wrong();
			}
		}

		private Stmt ifStatement() throws xTalkException {
			Num cond = expr();
			expect("then");
			Stmt yes, no = null;
			if(p < t.length) {
				//if c then s [else s] on one line, or else on the next
				int elseAt = indexOf("else");
				String[] whole = t;
				if(elseAt >= 0) t = java.util.Arrays.copyOfRange(whole, 0, elseAt);
				yes = simple();
				if(elseAt >= 0) { t = whole; p = elseAt + 1; no = simple(); }
				else if(at < lines.size() && lines.get(at).t[0].equals("else")) no = elseLine();
			}else {
				yes = lines(1, new String[]{"else", "end"});
				if(lines.get(at).t[0].equals("else")) no = elseLine();
				else endOf("if");
			}
			Stmt y = yes, n = no;
			if(n == null) return c -> cond.v(c) != 0 ? y.run(c) : ON;
			return c -> cond.v(c) != 0 ? y.run(c) : n.run(c);
		}

		/** The else line at {@code at}: else s, else if …, or else then lines to end if */
		private Stmt elseLine() throws xTalkException {
			begin(at++);
			p = 1;
			if(p < t.length) return simple();//else s, else if c then …
			Stmt s = lines(1, new String[]{"end"});
			endOf("if");
			return s;
		}

		private void endOf(String what) throws xTalkException {
			begin(at++);
			p = 1;
			expect(what);
			end();
		}

		private int indexOf(String w) {
			for(int i=p; i<t.length; i++) if(t[i].equals(w)) return i;
			return -1;
		}

		private Stmt repeat() throws xTalkException {
			Stmt body;
			if(is("with")) {
				p++;
				int v = slot(name());
				expect("=");
				Num from = expr();
				boolean down = is("down");
				if(down) p++;
				expect("to");
				Num to = expr();
				end();
				body = loopBody();
				Stmt b = body;
				return c -> {
					double last = to.v(c);
					for(double i = from.v(c); down ? i >= last : i <= last; i += down ? -1 : 1) {
						c.v[v] = i;
						c.step(1);
						int r = b.run(c);
						if(r == EXIT) break;
						i = c.v[v];//the loop variable may be changed in the loop
					}
					return ON;
				};
			}
			if(is("while") || is("until")) {
                int conditionCost=mode==0?1:t.length-p;
				boolean until = is("until");
				p++;
				Num cond = expr();
				end();
				Stmt b = loopBody();
				return c -> {
					while((cond.v(c) != 0) != until) {
						c.step(conditionCost);
						if(b.run(c) == EXIT) break;
					}
					return ON;
				};
			}
			if(p == t.length) {
				Stmt b = loopBody();
				return c -> {
					while(true) {
						c.step(1);
						if(b.run(c) == EXIT) break;
					}
					return ON;
				};
			}
			if(is("for")) p++;
			Num count = expr();
			if(is("times")) p++;
			end();
			Stmt b = loopBody();
			return c -> {
				long n = (long)Math.floor(count.v(c));
				for(long i=0; i<n; i++) {
					c.step(1);
					if(b.run(c) == EXIT) break;
				}
				return ON;
			};
		}

		private Stmt loopBody() throws xTalkException {
			Stmt b = lines(1, new String[]{"end"});
			endOf("repeat");
			return b;
		}

		// -- expressions (HyperTalk's order: or, and, = <>, < >, + -, * / div mod, ^, - not) --

		private static final java.util.Set<String> KEYWORDS = java.util.Set.of("into", "to", "from", "by", "then", "else", "end",
			"and", "or", "not", "is", "div", "mod", "if", "repeat", "put", "add", "subtract", "multiply", "divide", "get", "pixel",
			"with", "down", "while", "until", "times", "for", "exit", "next");

		Num expr() throws xTalkException { return or(); }

		private Num or() throws xTalkException {
			Num a = and();
			while(is("or")) { p++; Num l = a, r = and(); a = c -> l.v(c) != 0 || r.v(c) != 0 ? 1 : 0; }
			return a;
		}

		private Num and() throws xTalkException {
			Num a = equality();
			while(is("and")) { p++; Num l = a, r = equality(); a = c -> l.v(c) != 0 && r.v(c) != 0 ? 1 : 0; }
			return a;
		}

		private Num equality() throws xTalkException {
			Num a = relation();
			while(true) {
				boolean not;
				if(is("=")) { p++; not = false; }
				else if(is("<>") || is("≠")) { p++; not = true; }
				else if(is("is")) { p++; not = is("not"); if(not) p++; }
				else return a;
				Num l = a, r = relation();
				a = not ? c -> l.v(c) != r.v(c) ? 1 : 0 : c -> l.v(c) == r.v(c) ? 1 : 0;
			}
		}

		private Num relation() throws xTalkException {
			Num a = additive();
			while(true) {
				String op = p < t.length ? t[p] : "";
				if(!(op.equals("<") || op.equals(">") || op.equals("<=") || op.equals(">=") || op.equals("≤") || op.equals("≥"))) return a;
				p++;
				Num l = a, r = additive();
				switch(op) {
					case "<": a = c -> l.v(c) < r.v(c) ? 1 : 0; break;
					case ">": a = c -> l.v(c) > r.v(c) ? 1 : 0; break;
					case "<=": case "≤": a = c -> l.v(c) <= r.v(c) ? 1 : 0; break;
					default: a = c -> l.v(c) >= r.v(c) ? 1 : 0;
				}
			}
		}

		private Num additive() throws xTalkException {
			Num a = multiplicative();
			while(is("+") || is("-")) {
				boolean plus = t[p++].equals("+");
				Num l = a, r = multiplicative();
				a = plus ? c -> l.v(c) + r.v(c) : c -> l.v(c) - r.v(c);
			}
			return a;
		}

		private Num multiplicative() throws xTalkException {
			Num a = power();
			while(is("*") || is("/") || is("div") || is("mod")) {
				String op = t[p++];
				Num l = a, r = power();
				switch(op) {
					case "*": a = c -> l.v(c) * r.v(c); break;
					case "/": a = c -> l.v(c) / r.v(c); break;
					case "div": a = c -> { double d = r.v(c); return d == 0 ? 0 : (double)(long)(l.v(c) / d); }; break;
					default: a = c -> { double d = r.v(c); return d == 0 ? 0 : l.v(c) % d; };
				}
			}
			return a;
		}

		private Num power() throws xTalkException {
			Num a = unary();
			while(is("^")) { p++; Num l = a, r = unary(); a = c -> Math.pow(l.v(c), r.v(c)); }
			return a;
		}

		private Num unary() throws xTalkException {
			if(is("-")) { p++; Num e = unary(); return c -> -e.v(c); }
			if(is("not")) { p++; Num e = unary(); return c -> e.v(c) == 0 ? 1 : 0; }
			return atom();
		}

		private Num atom() throws xTalkException {
			if(p >= t.length) throw wrong();
			String w = t[p++];
			if(w.equals("(")) { Num e = expr(); expect(")"); return e; }
			char first = w.charAt(0);
			if(Character.isDigit(first) || first == '.') {
				double d;
				try { d = Double.parseDouble(w); }catch(NumberFormatException e){ throw wrong(); }
				return c -> d;
			}
			if(!Character.isLetter(first) && first != '_') { p--; throw wrong(); }
			if(is("(")) return call(w);
			switch(w) {
				case "pi": return c -> Math.PI;
				case "true": return c -> 1;
				case "false": case "empty": case "zero": return c -> 0;
				case "one": return c -> 1;
				default:
			}
			if(KEYWORDS.contains(w)) { p--; throw wrong(); }
            if (mode!=0 && w.equals("time")) readsTime=true;
			int v = slot(w);
			return c -> c.v[v];
		}

		private Num call(String f) throws xTalkException {
			expect("(");
			ArrayList<Num> args = new ArrayList<>();
			if(!is(")")) {
				args.add(expr());
				while(is(",")) { p++; args.add(expr()); }
			}
			expect(")");
			Num[] a = args.toArray(new Num[0]);
			int n = a.length;
			switch(f) {
				case "red": case "green": case "blue": case "alpha": {
					if(n != 2) throw wrong();
					int shift = f.equals("red") ? 16 : f.equals("green") ? 8 : f.equals("blue") ? 0 : 24;
					Num ax = a[0], ay = a[1];
					return c -> sample(c,c.src,ax.v(c),ay.v(c),shift);
				}
				case "lum": {
					if(n != 2) throw wrong();
					Num ax = a[0], ay = a[1];
					return c -> { double fx = ax.v(c), fy = ay.v(c); return sample(c,c.src,fx,fy, 16)*0.299 + sample(c,c.src,fx,fy, 8)*0.587 + sample(c,c.src,fx,fy, 0)*0.114; };
				}
                case "nextred": case "nextgreen": case "nextblue": case "nextalpha": {
                    if (mode!=2 || n!=2) throw wrong();
                    int shift=f.equals("nextred")?16:f.equals("nextgreen")?8:f.equals("nextblue")?0:24;
                    return c -> sample(c,c.next,a[0].v(c),a[1].v(c),shift);
                }
                case "param": {
                    if (mode==0 || n!=1) throw wrong();
                    return c -> {
                        int index=(int)a[0].v(c);
                        return index>=1 && index<=c.params.length?c.params[index-1]:0;
                    };
                }
				case "min": case "max": {
					if(n == 0) throw wrong();
					boolean min = f.equals("min");
					return c -> {
						double m = a[0].v(c);
						for(int i=1; i<a.length; i++) { double v = a[i].v(c); m = min ? Math.min(m, v) : Math.max(m, v); }
						return m;
					};
				}
				case "random": {
					if(n != 1) throw wrong();
					Num e = a[0];
					return c -> { long k = (long)Math.floor(e.v(c)); return k < 1 ? 0 : 1 + c.random(k); };
				}
				default:
			}
			if(n != 1) throw wrong();
			Num e = a[0];
			switch(f) {
				case "abs": return c -> Math.abs(e.v(c));
				case "sqrt": return c -> Math.sqrt(e.v(c));
				case "sin": return c -> Math.sin(e.v(c));
				case "cos": return c -> Math.cos(e.v(c));
				case "tan": return c -> Math.tan(e.v(c));
				case "atan": return c -> Math.atan(e.v(c));
				case "exp": return c -> Math.exp(e.v(c));
				case "ln": return c -> Math.log(e.v(c));
				case "log2": return c -> SaneMath.log2(e.v(c));
				case "round": return c -> Math.rint(e.v(c));//HyperCard's round: halves to even
				case "trunc": return c -> (double)(long)e.v(c);
				default: throw wrong();
			}
		}
	}
}
