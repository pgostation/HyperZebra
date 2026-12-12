/**
 * How a button with a blendingMode other than copy and blend goes over what is under it (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.4):
 * add (light added, as the browser's canvas "lighter"), multiply, screen, darken, lighten, difference, each as CSS
 * Compositing and Blending defines it, then faded by the blendingLevel. The button is drawn whole first and goes over the card
 * as one picture. The numbers are OButton.blendMode's (the stack format's blendingMode names). The browser's canvas does these
 * itself; the desktop and an exported movie use {@link #mix} (BlendComposite).
 */
final class BlendModes {
    private BlendModes(){}

    static final int COPY=0, BLEND=1, ADD=2, SUBTRACT=3, MULTIPLY=4, SCREEN=5, DARKEN=6, LIGHTEN=7, DIFFERENCE=8;
    /** blendingMode's names by number (as the stack format writes them) */
    static final String[] NAMES={"copy","blend","add","subtract","multiply","screen","darken","lighten","difference","hue","color","saturation","luminosity"};

    /** The number of a name a script may set (copy, blend and the modes drawn here), or -1 */
    static int settable(String name){
        String n=name==null?"":name.strip().toLowerCase(java.util.Locale.ROOT);
        for(int i=0;i<NAMES.length;i++)if(NAMES[i].equals(n)&&(i<=BLEND||drawn(i)))return i;
        return -1;
    }
    /**
     * The number of a name a sprite's or a shape's blendingMode may be (copy, or a mode drawn over what is under it), or -1:
     * they have their opacity for blend
     */
    static int pictureSettable(String name){
        int v=settable(name);
        return v==BLEND?-1:v;
    }
    /** A sprite's or a shape's blendingMode read from the stack (its name; anything else copy) */
    static int read(String name){ int v=pictureSettable(name); return v<0?COPY:v; }
    /** A mode's name (copy for one not known) */
    static String name(int mode){ return mode>=0&&mode<NAMES.length?NAMES[mode]:NAMES[COPY]; }
    /** Whether a mode is drawn as a blend over the card (not copy, blend, or one read from a file but not drawn) */
    static boolean drawn(int mode){ return mode==ADD||mode>=MULTIPLY&&mode<=DIFFERENCE; }
    /** The browser canvas's globalCompositeOperation for a mode drawn */
    static String canvasOperation(int mode){
        return switch(mode){
            case ADD -> "lighter"; case MULTIPLY -> "multiply"; case SCREEN -> "screen"; case DARKEN -> "darken";
            case LIGHTEN -> "lighten"; case DIFFERENCE -> "difference"; default -> "source-over";
        };
    }

    /**
     * src (ARGB, not premultiplied) over dst (the same) in the mode, src's alpha times alpha (0-255): the result, ARGB not
     * premultiplied
     */
    static int mix(int mode,int src,int dst,int alpha){
        int as=((src>>>24)*alpha+127)/255;
        if(as==0)return dst;
        int ab=dst>>>24;
        if(mode==ADD){
            // premultiplied sums, each held to 255
            int ao=Math.min(255,as+ab);
            int r=Math.min(255*255,((src>>>16)&255)*as+((dst>>>16)&255)*ab),g=Math.min(255*255,((src>>>8)&255)*as+((dst>>>8)&255)*ab),
                b=Math.min(255*255,(src&255)*as+(dst&255)*ab);
            return ao<<24|channel(r,ao)<<16|channel(g,ao)<<8|channel(b,ao);
        }
        long ao255=(long)as*255+(long)ab*(255-as); // (255² units)
        if(ao255==0)return 0;
        int out=(int)((ao255+127)/255)<<24;
        for(int shift=16;shift>=0;shift-=8){
            int cs=(src>>>shift)&255,cb=(dst>>>shift)&255;
            int blended=switch(mode){
                case MULTIPLY -> (cs*cb+127)/255;
                case SCREEN -> cs+cb-(cs*cb+127)/255;
                case DARKEN -> Math.min(cs,cb);
                case LIGHTEN -> Math.max(cs,cb);
                case DIFFERENCE -> Math.abs(cs-cb);
                default -> cs;
            };
            long num=(long)cs*as*(255-ab)+(long)cb*ab*(255-as)+(long)blended*as*ab; // (255³ units)
            out|=(int)Math.min(255,(num+ao255/2)/ao255)<<shift;
        }
        return out;
    }
    /** A premultiplied channel (255² units) without its alpha */
    private static int channel(int premultiplied,int alpha){ return alpha==0?0:Math.min(255,(premultiplied+alpha/2)/alpha); }
}
