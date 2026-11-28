import java.awt.image.BufferedImage;
import java.util.function.Consumer;

/** Immutable, persisted appearance of a render layer. Shared by Swing and the Wasm player. */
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
    boolean pixelScript() { return pixel!=null; }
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
        PixelEffects.Definition def=active()?definition(card):null;
        return def!=null && def.script().readsTime();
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
        if (pixel==null && strength>=100) return filter.scaled(scale).apply(source);
        int w=source.getWidth(), h=source.getHeight();
        int[] in=source.getRGB(0,0,w,h,null,0,w);
        int[] result=pixel!=null?applyPixels(in,w,h,scale,card):blend(in,filter.scaled(scale).apply(source).getRGB(0,0,w,h,null,0,w));
        if (result==in) return source;
        BufferedImage output=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        output.setRGB(0,0,w,h,result,0,w);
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
    /** Whole scene or card layer (its painter may use width/height). */
    void draw(Gfx target,Consumer<Gfx> painter) { draw(target,null,painter); }
    void draw(Gfx target,OCard card,Consumer<Gfx> painter) {
        drawRegion(target,0,0,target.width(),target.height(),1,card,painter);
    }
    /** A part or a panel run: allocate only its ink and filter margin. Coordinates remain card coordinates. */
    void drawObject(Gfx target,int x,int y,int w,int h,Consumer<Gfx> painter) {
        drawObject(target,x,y,w,h,1,null,painter);
    }
    void drawObject(Gfx target,int x,int y,int w,int h,float opacity,OCard card,Consumer<Gfx> painter) {
        int pad=padding();drawRegion(target,x-pad,y-pad,w+2*pad,h+2*pad,opacity,card,painter);
    }
    private void drawRegion(Gfx target,int x,int y,int w,int h,float opacity,OCard card,Consumer<Gfx> painter) {
        if(opacity<=0)return;
        boolean applied=active() && (pixel==null || definition(card)!=null);
        if(!applied&&opacity==1){painter.accept(target);return;}
        if(target instanceof FrameKey key){
            key.effect(this);
            if (applied && pixel!=null) {
                PixelEffects.Definition def=definition(card);
                if (def!=null) {
                    key.effectVersion(def.source().hashCode());
                    if (def.script().readsTime()) key.effectVersion(card.stack.animations.pixelEffectTime(card));
                }
            }
            key.setAlpha(opacity);painter.accept(target);return;
        }
        if(w<=0||h<=0||(long)w*h>16_000_000){painter.accept(target);return;}
        Gfx layer=target.offscreen(w,h);
        layer.save();
        try {layer.translate(-x,-y);painter.accept(layer);}finally{layer.restore();}
        int[] pixels=layer.getPixels(0,0,w,h);
        if (applied && pixel!=null) pixels=applyPixels(pixels,w,h,1,card);
        else if (applied) {
            BufferedImage source=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            source.setRGB(0,0,w,h,pixels,0,w);
            pixels=apply(source).getRGB(0,0,w,h,null,0,w);
        }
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
        try{return parse(text,100).withStrength(strength==null?"100":strength);}catch(xTalkException e){return NONE;}
    }
}
