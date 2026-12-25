import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/** Immutable, persisted appearance of a render layer (with a cache of its last filtered region). Shared by Swing and the Wasm player. */
final class VisualEffects {
    static final VisualEffects NONE = new VisualEffects("", 100, new SvgFilter());
    final String text;
    final float strength;
    private final SvgFilter filter;
    private final PixelEffects.Selection pixel;

    private VisualEffects(String text,float strength,SvgFilter filter) { this(text,strength,filter,null); }
    private VisualEffects(String text,float strength,SvgFilter filter,PixelEffects.Selection pixel) {
        this.text=text; this.strength=strength; this.filter=filter; this.pixel=pixel;
    }
    boolean active() { return strength>0 && (pixel!=null || !filter.primitives.isEmpty()); }
    /** Whether drawing through them works on a layer of its own on this card (drawRegion): active, and a pixel filter's
     *  definition found */
    boolean applies(OCard card) { return active() && (pixel==null || definition(card)!=null); }
    /** Whether a step is a screen effect (glitch, rgbShift …: ScreenEffects): a HyperZebra before December 2026 cannot read
     *  the text, so the stack needs screenEffects (StackFormat) */
    boolean screenEffects() {
        for (SvgFilter.Primitive p : filter.primitives) if (p.type.equals(SvgFilter.SCREEN)) return true;
        return false;
    }
    boolean pixelScript() { return pixel!=null; }
    /** The same with the pixel filter's new name, when it is the one that had that name (Pixel Effects…, its name changed) */
    VisualEffects pixelRenamed(String from,String to) {
        if (pixel==null || !PixelEffects.sameName(pixel.name(),from)) return this;
        int comma=text.indexOf(',');
        return new VisualEffects("pixel "+to+(comma<0?"":text.substring(comma)),strength,filter,new PixelEffects.Selection(to,pixel.parameters()));
    }
    /** Whether the effects blur by a card pixel or more (SvgFilter.softens): a picture of them at the card's own pixels shows
     *  all there is, so a magnified or Retina screen may work them out at that size and draw them larger (EffectsPainter) */
    boolean softens() { return pixel==null && strength>=100 && filter.softens(); }
    void validatePixelEffect(OStack stack) throws xTalkException {
        if (pixel!=null && (stack==null || stack.pixelEffects.find(pixel.name(),false)==null))
            throw new xTalkException("Unknown pixel filter: {0}",pixel.name());
    }
    private PixelEffects.Definition definition(OCard card) {
        if (pixel==null || card==null) return null;
        PixelEffects.Definition def=card.stack.pixelEffects.find(pixel.name(),false);
        // (a program only where the Pixel Editing extension works for the stack: Pixels)
        if (def==null || def.script()==null || !Extensions.enabled(card.stack,Extensions.PIXELS)) return null;
        return card.stack.animations.pixelEffectError(def).isEmpty()?def:null;
    }
    boolean timed(OCard card) {
        if (!active()) return false;
        if (pixel==null) return filter.timed();
        PixelEffects.Definition def=definition(card);
        return def!=null && def.script().readsTime();
    }
    /** The time the effect is drawn at (glitch, grain: ScreenEffects), microseconds of the card's playback clock */
    private long filterTime(OCard card) {
        return card!=null && filter.timed() ? card.stack.animations.pixelEffectTime(card) : 0;
    }
    VisualEffects withStrength(String value) throws xTalkException {
        float n=number(value);
        if(n<0 || n>100) throw new xTalkException("effectStrength requires a number from 0 to 100");
        return new VisualEffects(text,n,filter,pixel);
    }
    static VisualEffects parse(String value, float strength) throws xTalkException {
        String text=value==null?"":value.trim();
        if(text.isEmpty() || text.equalsIgnoreCase("none")) return new VisualEffects("",strength,new SvgFilter());
        if(text.regionMatches(true,0,"pixel ",0,6))
            return new VisualEffects(text,strength,new SvgFilter(),PixelEffects.Selection.parse(text.substring(6)));
        if(text.startsWith("<")) return new VisualEffects(text,strength,SvgFilter.fromSvgText(text));
        SvgFilter f=new SvgFilter();
        for(String step:text.split("[;\\n]+")) {
            if(step.isBlank())continue;
            String[] words=step.trim().split("\\s+");
            if(words.length>2) throw new xTalkException("An effect requires a name and a number");
            String kind=words[0].toLowerCase(java.util.Locale.ROOT);
            if(ScreenEffects.known(kind)) { f.primitives.add(screen(kind,words.length==2?words[1]:null)); continue; }
            float amount=words.length==2?number(words[1]):kind.equals("blur")?4:100;
            SvgFilter.Primitive p;
            switch(kind) {
                case "blur":
                    range(amount,0,32);p=primitive("feGaussianBlur","stdDeviation",Float.toString(amount));p.attributes.put("edgeMode","duplicate");break;
                case "saturate": case "grayscale":
                    range(amount,0,kind.equals("grayscale")?100:400);
                    p=primitive("feColorMatrix","type","saturate");p.attributes.put("values",Float.toString(kind.equals("grayscale")?1-amount/100:amount/100));break;
                case "hue":
                    range(amount,-360,360);p=primitive("feColorMatrix","type","hueRotate");p.attributes.put("values",Float.toString(amount));break;
                case "brightness": case "contrast": case "invert": case "opacity":
                    range(amount,0,kind.equals("brightness")||kind.equals("contrast")?400:100);
                    p=new SvgFilter.Primitive("feComponentTransfer");
                    float slope=kind.equals("invert")?1-2*amount/100:amount/100;
                    float intercept=kind.equals("invert")?amount/100:kind.equals("contrast")?(1-slope)/2:0;
                    for(String c:kind.equals("opacity")?new String[]{"A"}:new String[]{"R","G","B"}) {
                        p.attributes.put("feFunc"+c+".type","linear");p.attributes.put("feFunc"+c+".slope",Float.toString(slope));p.attributes.put("feFunc"+c+".intercept",Float.toString(intercept));
                    }break;
                case "sepia":
                    range(amount,0,100);float t=amount/100;
                    p=primitive("feColorMatrix","values",(1-.607f*t)+" "+(.769f*t)+" "+(.189f*t)+" 0 0 "+(.349f*t)+" "+(1-.314f*t)+" "+(.168f*t)+" 0 0 "+(.272f*t)+" "+(.534f*t)+" "+(1-.869f*t)+" 0 0 0 0 0 1 0");break;
                default: throw new xTalkException("Unknown visual effect: {0}",kind);
            }
            f.primitives.add(p);
        }
        return new VisualEffects(text,strength,f);
    }
    /** A screen effect (ScreenEffects): its amount, or mirror's way */
    private static SvgFilter.Primitive screen(String kind,String value) throws xTalkException {
        SvgFilter.Primitive p=primitive(SvgFilter.SCREEN,"kind",kind);
        float[] r=ScreenEffects.range(kind);
        if(r==null) {
            String mode=value==null?ScreenEffects.MIRRORS[0]:value.toLowerCase(java.util.Locale.ROOT);
            if(!java.util.List.of(ScreenEffects.MIRRORS).contains(mode))
                throw new xTalkException("mirror requires one of: {0}",String.join(", ",ScreenEffects.MIRRORS));
            p.attributes.put("mode",mode);p.attributes.put("amount","100");
            return p;
        }
        float amount=value==null?ScreenEffects.standard(kind):number(value);
        range(amount,r[0],r[1]);
        p.attributes.put("amount",Float.toString(amount));
        return p;
    }
    private static SvgFilter.Primitive primitive(String type,String key,String value) {
        SvgFilter.Primitive p=new SvgFilter.Primitive(type);p.attributes.put(key,value);return p;
    }
    private static float number(String value) throws xTalkException {
        try {float n=Float.parseFloat(value.trim());if(Float.isFinite(n))return n;}catch(Exception ignored){}
        throw new xTalkException("An effect requires a finite number");
    }
    private static void range(float n,float min,float max) throws xTalkException {
        if(n<min||n>max)throw new xTalkException("Effect amount is out of range");
    }
    BufferedImage apply(BufferedImage source) { return apply(source,1,null); }
    BufferedImage apply(BufferedImage source,double scale,OCard card) {
        if (!active()) return source;
        int w=source.getWidth(), h=source.getHeight();
        int[] in=pixelsOf(source);
        int[] result=pixels(in,w,h,scale,card,source,false);
        if (result==in) return source;
        return imageOf(result,w,h); // (a copy: the arrays kept in last are nobody else's)
    }
    /**
     * The effect on w × h ARGB pixels: a new array, or in itself when nothing changes. source: the same pixels as an image
     * when the caller has one (else one is made if a step needs it); copy: a result kept from before is given as a copy.
     */
    private int[] pixels(int[] in,int w,int h,double scale,OCard card,BufferedImage source,boolean copy) {
        if (pixel!=null) return applyPixels(in,w,h,scale,card);
        Filtered f=last;
        long time=filterTime(card),timeKey=filter.timeKey(time);
        if (f!=null && f.w()==w && f.h()==h && f.scale()==scale && f.time()==timeKey && java.util.Arrays.equals(f.in(),in)) return copy?f.out().clone():f.out();
        SvgFilter scaled=filter.scaled(scale);
        int[] filtered;
        // (the effects property's own steps: on the pixels, without an image for each step)
        if (scaled.pixelsOnly()) filtered=scaled.applyPixels(in,w,h,time);
        else filtered=pixelsOf(scaled.apply(source!=null?source:imageOf(in,w,h),time));
        int[] result=strength>=100||filtered==in?filtered:blend(in,filtered);
        if ((long)w*h<=CACHE_PIXELS) last=new Filtered(w,h,scale,timeKey,copy?in.clone():in,copy?result.clone():result);
        return result;
    }

    /** The last region this effect's filter was run on, and what it gave: a part drawn again unchanged (a title, a glow that
     *  does not move, a line not yet sung) is not filtered again. The pixels are compared, so the result is always what
     *  filtering them gives. Regions up to CACHE_PIXELS are kept, one per effect. (Only a cache: the effect stays immutable.) */
    private volatile Filtered last;
    private record Filtered(int w,int h,double scale,long time,int[] in,int[] out) {}
    static final int CACHE_PIXELS=1<<20;

    /** An image's pixels as ARGB (a raster copy for an int ARGB image; getRGB converts each pixel through the colour model) */
    private static int[] pixelsOf(BufferedImage b) {
        int w=b.getWidth(),h=b.getHeight();
        if (w<=0||h<=0) return new int[0];
        if (b.getType()==BufferedImage.TYPE_INT_ARGB) return (int[])b.getRaster().getDataElements(0,0,w,h,null);
        return b.getRGB(0,0,w,h,null,0,w);
    }
    private static BufferedImage imageOf(int[] argb,int w,int h) {
        BufferedImage output=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        if (w>0&&h>0) output.getRaster().setDataElements(0,0,w,h,argb);
        return output;
    }

    private int[] applyPixels(int[] input,int width,int height,double scale,OCard card) {
        PixelEffects.Definition def=definition(card);
        if (def==null) return input;
        int[] output=new int[input.length];
        try {
            double time=def.script().readsTime()?card.stack.animations.pixelEffectTime(card)/1_000_000.0:0;
            new PixelEffects.Invocation(def,pixel.parameters()).render(input,null,output,width,height,scale,time,0,strength/100.0,()->false);
            return blend(input,output);
        } catch (xTalkException failure) {
            if (!(failure instanceof PixelEffects.PaintLimit)) card.stack.animations.pixelEffectFailed(def,failure);
            return input;
        }
    }
    private int[] blend(int[] input,int[] output) {
        if (strength>=100) return output;
        double t=strength/100;
        for(int i=0;i<input.length;i++) {
            double aa=(input[i]>>>24)*(1-t),ab=(output[i]>>>24)*t,alpha=aa+ab;
            int c=(int)Math.round(alpha)<<24;
            if(alpha>0)for(int shift=0;shift<=16;shift+=8)
                c|=(int)Math.round((((input[i]>>>shift)&255)*aa+((output[i]>>>shift)&255)*ab)/alpha)<<shift;
            output[i]=c;
        }
        return output;
    }
    int padding(){return filter.padding();}
    /**
     * The effects as an SVG filter the browser's page applies itself over the layers it composes with the card's 3D space
     * (PlayerHost.presentComposed): null when the browser would not draw them as drawRegion does - none, a pixel filter, a
     * screen effect (HyperZebra's own steps). Worked out on the colours' own values (sRGB, as SvgFilter does) over the
     * layers' area only, its sizes scale times card pixels (the canvas's pixels), and the strength mixed in as the last step:
     * an arithmetic composite of the result and the layers, their premultiplied values in and out by the strength, as blend.
     */
    String pageFilter(double scale) {
        if (!active() || pixel!=null || !filter.browserDrawn()) return null;
        Object[] kept=pageSvg;
        if (kept!=null && (Double)kept[0]==scale) return (String)kept[1];
        StringBuilder svg=new StringBuilder(filter.scaled(scale).toSvg(" color-interpolation-filters=\"sRGB\" x=\"0\" y=\"0\" width=\"1\" height=\"1\""));
        if (strength<100) {
            float t=strength/100;
            svg.insert(svg.lastIndexOf("</filter>"),"<feComposite in2=\"SourceGraphic\" operator=\"arithmetic\" k1=\"0\" k2=\""+t+"\" k3=\""+(1-t)+"\" k4=\"0\"/>\n");
        }
        pageSvg=new Object[]{scale,svg.toString()};
        return svg.toString();
    }
    /** the last pageFilter: its scale and markup (a cache: the effects stay immutable) */
    private volatile Object[] pageSvg;
    /** Whole scene or card layer (its painter may use width/height). */
    void draw(Gfx target,Consumer<Gfx> painter) { draw(target,null,painter); }
    void draw(Gfx target,OCard card,Consumer<Gfx> painter) {
        drawRegion(target,0,0,target.width(),target.height(),1,card,false,painter);
    }
    /**
     * The card's layer or a picture, drawn over the card's 3D space (the 3D is in the background's layer, under the card's:
     * CardRenderer.card): worked on a layer of what the painter draws alone, as a part's effects, so the 3D is not in it and
     * nothing under it is read (FrameKey.effect lets the page compose the 3D under it).
     */
    void drawOver(Gfx target,OCard card,Consumer<Gfx> painter) {
        drawRegion(target,0,0,target.width(),target.height(),1,card,true,painter);
    }
    /** A part or a panel run: allocate only its ink and filter margin. Coordinates remain card coordinates. */
    void drawObject(Gfx target,int x,int y,int w,int h,Consumer<Gfx> painter) {
        drawObject(target,x,y,w,h,1,null,painter);
    }
    void drawObject(Gfx target,int x,int y,int w,int h,float opacity,OCard card,Consumer<Gfx> painter) {
        int pad=padding();drawRegion(target,x-pad,y-pad,w+2*pad,h+2*pad,opacity,card,true,painter);
    }
    /** own: the effects of a part, a panel run, the card's layer or a picture, worked on a layer of their own drawing only
     *  (nothing under them is read, the 3D space included); else the stack's or a background's, whose layer holds the 3D */
    private void drawRegion(Gfx target,int x,int y,int w,int h,float opacity,OCard card,boolean own,Consumer<Gfx> painter) {
        if(opacity<=0)return;
        boolean applied=applies(card);
        if(!applied&&opacity==1){painter.accept(target);return;}
        if(target instanceof FrameKey key){
            key.effect(this,own);
            if (applied && pixel!=null) {
                PixelEffects.Definition def=definition(card);
                if (def!=null) {
                    key.effectVersion(def.source().hashCode());
                    if (def.script().readsTime()) key.effectVersion(card.stack.animations.pixelEffectTime(card));
                }
            }
            else if (applied && filter.timed()) key.effectVersion(filter.timeKey(filterTime(card)));
            key.setAlpha(opacity);painter.accept(target);return;
        }
        if(w<=0||h<=0||(long)w*h>16_000_000){painter.accept(target);return;}
        Gfx layer=target.offscreen(w,h);
        layer.save();
        try {layer.translate(-x,-y);painter.accept(layer);}finally{layer.restore();}
        int[] pixels=layer.getPixels(0,0,w,h);
        if (applied && pixel!=null) pixels=applyPixels(pixels,w,h,1,card);
        else if (applied) pixels=pixels(pixels,w,h,1,card,null,true);
        target.save();
        try {
            if(opacity<1)target.setAlpha(opacity);
            target.drawImage(new HzImage(w,h,pixels),x,y);
        } finally { target.restore(); }
    }
    void writeXML(XmlOut w,String tag) throws XmlException {
        if(text.isEmpty()&&strength==100)return;
        w.writeStartElement(tag);w.writeAttribute("strength",Float.toString(strength));w.writeCharacters(text);w.writeEndElement();
    }
    static VisualEffects readXML(XmlIn r) throws XmlException {
        String strength=r.getAttributeValue(null,"strength"),text=r.getElementText();
        try{return parse(text,100).withStrength(strength==null?"100":strength);}
        catch(xTalkException e){
            // (effects of a later HyperZebra, or damaged ones) kept as written and not drawn, so a save does not lose them
            float s=100;
            try{s=Float.parseFloat(strength);}catch(RuntimeException bad){/* 100 */}
            return text==null||text.isBlank()?NONE:new VisualEffects(text.trim(),s>=0&&s<=100?s:100,new SvgFilter());
        }
    }
}
