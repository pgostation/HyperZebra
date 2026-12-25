import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Named pixel programs saved with the stack and shared by the two renderers. */
final class PixelEffects {
    static final PixelEffects EMPTY = new PixelEffects(Map.of());
    private static final int MAX_EFFECTS=64, MAX_PARAMETERS=16, MAX_PIXELS=180_000;
    private final Map<String,Definition> programs;

    private static final ThreadLocal<PaintBudget> paintBudget=new ThreadLocal<>();

    /** Bounds aggregate script work too, when many parts are filtered in one frame. */
    static final class PaintBudget {
        private long remaining=12_000_000, started, nextCheck=remaining;
        final boolean offline;
        final BooleanSupplier cancelled;
        PaintBudget(boolean offline,BooleanSupplier cancelled) { this.offline=offline; this.cancelled=cancelled; }
        boolean spend(int cost) {
            remaining-=cost;
            if (remaining<0) return false;
            if (!offline && remaining<=nextCheck) {
                long now=System.nanoTime();
                if (started==0) started=now;
                if (now-started>125_000_000L) { remaining=-1; return false; }
                nextCheck=remaining-512;
            }
            return true;
        }
    }
    static final class PaintLimit extends xTalkException {
        PaintLimit() { super("Pixel effect exceeded its frame budget"); }
    }
    static PaintBudget paintBudget() { return paintBudget.get(); }

    static void paint(OStack stack,Runnable draw) {
        if (stack==null || stack.pixelEffects==EMPTY || paintBudget.get()!=null) {
            draw.run();
            return;
        }
        paintBudget.set(new PaintBudget(false,()->false));
        try { draw.run(); }
        finally { paintBudget.remove(); }
    }

    static void paintOffline(BooleanSupplier cancelled,Runnable draw) {
        PaintBudget previous=paintBudget.get();
        paintBudget.set(new PaintBudget(true,cancelled));
        try { draw.run(); }
        finally { if (previous==null) paintBudget.remove(); else paintBudget.set(previous); }
    }

    /** A named pixel program: its script's text, and its program (null when this program does not have the Pixel Editing
     *  extension: Pixels.compileEffect; it is kept and saved, and does nothing) */
    record Definition(String name, boolean transition, String source, Pixels.Program script) {
        static Definition compile(String name,boolean transition,String text) throws xTalkException {
            name=name.strip();
            if (name.isEmpty() || name.length()>80 || name.indexOf(',')>=0 || name.chars().anyMatch(Character::isISOControl))
                throw new xTalkException("Enter a pixel effect name of up to 80 characters without commas");
            if (text.isBlank()) throw new xTalkException("Enter a pixel effect script");
            if (text.length()>8192) throw new xTalkException("Pixel effect script is too large");
            return new Definition(name,transition,text,Pixels.compileEffect(text,transition));
        }
        @Override public String toString() { return name; }
    }

    record Selection(String name,double[] parameters) {
        static Selection parse(String text) throws xTalkException {
            String[] words=text.split(",",2);
            if (words[0].isBlank()) throw new xTalkException("A pixel effect name is required");
            return new Selection(words[0].strip(),parameters(words.length==1?"":words[1]));
        }
        static double[] parameters(String text) throws xTalkException {
            if (text.isBlank()) return new double[0];
            String[] values=text.split(",",-1);
            if (values.length>MAX_PARAMETERS) throw new xTalkException("A pixel effect accepts up to 16 parameters");
            double[] params=new double[values.length];
            try {
                for (int i=0;i<params.length;i++) {
                    params[i]=Double.parseDouble(values[i].strip());
                    if (!Double.isFinite(params[i])) throw new NumberFormatException();
                }
            } catch (NumberFormatException e) { throw new xTalkException("Pixel effect parameters must be finite numbers"); }
            return params;
        }
    }

    record Invocation(Definition definition,double[] parameters) {
        void render(int[] from,int[] to,int[] result,int width,int height,double scale,double time,double progress,
                double strength,BooleanSupplier cancel) throws xTalkException {
            if (definition.script==null) { // (no Pixel Editing extension here: the picture as it is)
                System.arraycopy(to!=null && progress>=1?to:from,0,result,0,Math.min(result.length,width*height));
                return;
            }
            if (to!=null && definition.script.isRowWipe()) {
                definition.script.runEffect(from,to,result,width,height,scale,time,progress,strength,parameters,cancel);
                return;
            }
            int[] size=boundedSize(width,height);
            int w=size[0], h=size[1];
            if (w==width && h==height) {
                definition.script.runEffect(from,to,result,w,h,scale,time,progress,strength,parameters,cancel);
                return;
            }
            int[] a=new int[w*h], b=to==null?null:new int[w*h], out=new int[w*h];
            resize(from,width,height,a,w,h);
            if (b!=null) resize(to,width,height,b,w,h);
            definition.script.runEffect(a,b,out,w,h,scale*w/width,time,progress,strength,parameters,cancel);
            resize(out,w,h,result,width,height);
        }
    }

    private PixelEffects(Map<String,Definition> programs) {
        this.programs=java.util.Collections.unmodifiableMap(new LinkedHashMap<>(programs));
    }
    private static String key(String name) { return name.strip().toLowerCase(Locale.ROOT); }
    List<Definition> definitions() { return List.copyOf(programs.values()); }
    /** The effect of that name, a filter or a transition (null: none) */
    Definition named(String name) { return programs.get(key(name)); }
    Definition find(String name,boolean transition) {
        Definition def=programs.get(key(name));
        return def!=null && def.transition==transition?def:null;
    }
    Invocation transition(String name,double[] parameters) throws xTalkException {
        Definition definition=find(name,true);
        if (definition==null) throw new xTalkException("Unknown pixel transition: {0}",name);
        return new Invocation(definition,parameters);
    }
    PixelEffects with(Definition definition) throws xTalkException {
        var updated=new LinkedHashMap<>(programs);
        updated.put(key(definition.name),definition);
        if (updated.size()>MAX_EFFECTS) throw new xTalkException("A stack can save up to 64 pixel effects");
        return new PixelEffects(updated);
    }
    /** The effect of that name as {@code definition}, whose name may be another: it keeps its place in the list */
    PixelEffects renamed(String name,Definition definition) {
        var updated=new LinkedHashMap<String,Definition>();
        for (var entry:programs.entrySet())
            if (entry.getKey().equals(key(name))) updated.put(key(definition.name),definition);
            else updated.put(entry.getKey(),entry.getValue());
        return new PixelEffects(updated);
    }
    static boolean sameName(String a,String b) { return key(a).equals(key(b)); }
    PixelEffects without(String name) {
        var updated=new LinkedHashMap<>(programs);
        updated.remove(key(name));
        return updated.isEmpty()?EMPTY:new PixelEffects(updated);
    }

    void write(XmlOut out) throws XmlException {
        if (programs.isEmpty()) return;
        out.writeStartElement("pixelEffects");
        for (Definition def:programs.values()) {
            out.writeStartElement("pixelEffect");
            out.writeAttribute("name",def.name);
            out.writeAttribute("type",def.transition?"transition":"filter");
            out.writeCharacters(def.source);
            out.writeEndElement();
        }
        out.writeEndElement();
    }

    static PixelEffects read(XmlIn in) throws XmlException {
        var programs=new LinkedHashMap<String,Definition>();
        while (Timeline.child(in,"pixelEffects")) {
            if (!in.getLocalName().equals("pixelEffect") || programs.size()>=MAX_EFFECTS) {
                in.skipElement();
                continue;
            }
            String name=Timeline.attr(in,"name",""), type=Timeline.attr(in,"type","");
            String text=in.getElementText();
            if (!type.equals("filter") && !type.equals("transition")) continue;
            try {
                Definition def=Definition.compile(name,type.equals("transition"),text);
                programs.put(key(def.name),def);
            } catch (xTalkException ignored) {}
        }
        return programs.isEmpty()?EMPTY:new PixelEffects(programs);
    }

    static int[] boundedSize(int width,int height) {
        if ((long)width*height<=MAX_PIXELS) return new int[]{width,height};
        double ratio=Math.sqrt((double)MAX_PIXELS/width/height);
        return new int[]{Math.min(MAX_PIXELS,Math.max(1,(int)(width*ratio))),
            Math.min(MAX_PIXELS,Math.max(1,(int)(height*ratio)))};
    }
    static void resize(int[] source,int sw,int sh,int[] output,int w,int h) {
        for (int y=0;y<h;y++) {
            int row=(int)((long)y*sh/h)*sw;
            for (int x=0;x<w;x++) output[y*w+x]=source[row+(int)((long)x*sw/w)];
        }
    }
}
