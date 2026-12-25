import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * Stage 3 of the music-video sample (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.4-4.5): the screen effects (rgbShift, glitch, scan lines,
 * vignette, grain, glow, zoom blur, mirror, pixelate) as effects texts take them, their amounts held to their ranges, what
 * each does to pixels, the timed ones decided by the clock alone; buttons added, screened and multiplied over the card; the
 * timeline's new tracks (screen effect amounts, a button's ICON held between keys, a 3D node's EXPRESSION3D per expression)
 * and saving them; the words for expressions on VRM 1.0, VRM 0.x and ARKit-named models and a file model's shape keys read
 * from glTF, VRM 0.x and VRM 1.0; and the same from scripts in the player. Also the desktop's way with effects: big pictures in
 * parts on all cores (the same pixels as in one go), and blurred layers on a Retina screen at the card's own pixels.
 */
public class ScreenEffectsTest {
    private static int checks;
    private static void check(boolean ok,String message) { checks++; if (!ok) throw new AssertionError(message); }
    private static boolean refused(Runnable r) {
        try { r.run(); return false; } catch (IllegalArgumentException e) { return true; }
    }
    private static boolean rejected(String effects) {
        try { VisualEffects.parse(effects,100); return false; } catch (xTalkException e) { return true; }
    }
    private static Timeline.Key key(int ms,double x) { return new Timeline.Key(ms,x,0,Timeline.Curve.LINEAR); }
    private static Timeline.Track line(Timeline.Target target,Timeline.Property property,double from,double to) {
        return new Timeline.Track(target,property,List.of(key(0,from),key(1000,to)));
    }
    private static int grey(int v) { return 0xff000000|v<<16|v<<8|v; }
    private static int luma(int argb) { return ((argb>>16&255)+(argb>>8&255)+(argb&255))/3; }

    public static void main(String[] args) throws Exception {
        effectsTexts();
        pixels();
        cores();
        retina();
        blendModes();
        tracks();
        expressionWords();
        shapeKeys();
        player();
        System.out.println("ScreenEffectsTest OK ("+checks+" checks)");
    }

    /** The effects texts: names, default amounts, ranges, mirror's ways */
    static void effectsTexts() throws Exception {
        VisualEffects fx=VisualEffects.parse("glitch 40; rgbShift 6",100);
        check(fx.text.equals("glitch 40; rgbShift 6") && fx.active() && fx.screenEffects(),"screen effects read as written");
        check(VisualEffects.parse("glitch",100).active() && VisualEffects.parse("mirror",100).active() && VisualEffects.parse("Mirror Kaleidoscope",100).active(),
            "an amount or a way may be left out");
        check(!VisualEffects.parse("blur 2; sepia 40",100).screenEffects() && !VisualEffects.NONE.screenEffects(),"the older effects are not screen effects");
        for (String bad : new String[]{"rgbShift 51","rgbShift -1","pixelate 0","pixelate 65","glitch 101","scanlines 101","vignette -1","grain 200",
                "glow 101","zoomBlur 101","mirror sideways","grain 10 20"})
            check(rejected(bad),"refused: "+bad);
        for (String good : new String[]{"rgbShift 50","pixelate 1","pixelate 64","glitch 0","glitch 100","zoomBlur 100","mirror vertical","glow 0"})
            check(!rejected(good),"taken: "+good);
        try { VisualEffects.parse("mirror sideways",100); }
        catch (xTalkException e) { check(e.getMessage()!=null && e.getMessage().contains("kaleidoscope"),"mirror says its ways: "+e.getMessage()); }
        for (String name : ScreenEffects.NAMES) {
            check(ScreenEffects.known(name),"known: "+name);
            float[] r=ScreenEffects.range(name);
            if (r!=null) check(ScreenEffects.standard(name)>=r[0] && ScreenEffects.standard(name)<=r[1] && ScreenEffects.neutral(name)>=r[0],"default in range: "+name);
        }
        check(ScreenEffects.range("rgbshift")[1]==50 && ScreenEffects.range("pixelate")[0]==1 && ScreenEffects.range("pixelate")[1]==64 && ScreenEffects.range("mirror")==null,"ranges");
        check(ScreenEffects.timed("glitch",10) && ScreenEffects.timed("grain",10) && !ScreenEffects.timed("glitch",0) && !ScreenEffects.timed("vignette",50),
            "glitch and grain change with time");
        check(VisualEffects.parse("vignette 30; grain 20",100).timed(null) && !VisualEffects.parse("vignette 30; rgbShift 4",100).timed(null),"a text with a timed effect is timed");
        check(ScreenEffects.padding("rgbshift",6)>=6 && ScreenEffects.padding("glow",60)>0 && ScreenEffects.padding("vignette",60)==0,"room round the layer");
    }

    /** What each effect does to pixels */
    static void pixels() throws Exception {
        // rgbShift: red from the left, blue from the right
        int[] line=new int[9];
        Arrays.fill(line,0xff000000);
        line[4]=0xffffffff;
        int[] shifted=ScreenEffects.apply("rgbshift",2,null,line,9,1,1,0);
        check(shifted[6]==0xffff0000 && shifted[2]==0xff0000ff && shifted[4]==0xff00ff00,"rgbShift splits the colours: "
            +Integer.toHexString(shifted[2])+" "+Integer.toHexString(shifted[4])+" "+Integer.toHexString(shifted[6]));
        check(Arrays.equals(ScreenEffects.apply("rgbshift",2,null,line,9,1,0.5,0),ScreenEffects.apply("rgbshift",1,null,line,9,1,1,0)),"in card pixels: half the scale, half the shift");
        check(Arrays.equals(ScreenEffects.apply("rgbshift",0,null,line,9,1,1,0),line),"rgbShift 0 changes nothing");
        check(line[4]==0xffffffff && line[6]==0xff000000,"the pixels given are not changed");
        // pixelate: the mean of each block
        int[] checker={0xff000000,0xffffffff,0xffffffff,0xff000000};
        int[] block=ScreenEffects.apply("pixelate",2,null,checker,2,2,1,0);
        check(block[0]==block[1] && block[1]==block[2] && block[2]==block[3] && Math.abs(luma(block[0])-128)<=1,"pixelate 2: one grey block: "+Integer.toHexString(block[0]));
        check(Arrays.equals(ScreenEffects.apply("pixelate",1,null,checker,2,2,1,0),checker),"pixelate 1 changes nothing");
        int[] half={0x00000000,0xffffffff,0xffffffff,0xffffffff};
        check(ScreenEffects.apply("pixelate",2,null,half,2,2,1,0)[0]>>>24==0xbf || ScreenEffects.apply("pixelate",2,null,half,2,2,1,0)[0]>>>24==0xc0,
            "a clear pixel lowers the block's alpha, not its colour");
        check((ScreenEffects.apply("pixelate",2,null,half,2,2,1,0)[0]&0xffffff)==0xffffff,"the colour of the inked pixels only");
        // mirror
        int[] row={grey(10),grey(20),grey(30),grey(40)};
        int[] mirrored=ScreenEffects.apply("mirror",100,"horizontal",row,4,1,1,0);
        check(mirrored[0]==mirrored[3] && mirrored[1]==mirrored[2],"mirror horizontal: "+Arrays.toString(mirrored));
        int[] column={grey(10),grey(20),grey(30),grey(40)};
        int[] flipped=ScreenEffects.apply("mirror",100,"vertical",column,1,4,1,0);
        check(flipped[0]==flipped[3] && flipped[1]==flipped[2],"mirror vertical");
        // vignette, scan lines
        int[] white=new int[21*21];
        Arrays.fill(white,0xffffffff);
        int[] dark=ScreenEffects.apply("vignette",100,null,white,21,21,1,0);
        check(luma(dark[0])<luma(dark[10*21+10]) && luma(dark[10*21+10])>=250,"vignette: corners darker than the middle");
        check(Arrays.equals(ScreenEffects.apply("vignette",0,null,white,21,21,1,0),white),"vignette 0 changes nothing");
        int[] lines=ScreenEffects.apply("scanlines",100,null,white,21,21,1,0);
        int least=255,most=0;
        for (int y=0;y<21;y++) { least=Math.min(least,luma(lines[y*21])); most=Math.max(most,luma(lines[y*21])); }
        check(least<most && most==255,"scan lines: some rows darker");
        // glow: light spreads round a bright point
        int[] dot=new int[160*160];
        Arrays.fill(dot,0xff000000);
        for (int y=72;y<88;y++) for (int x=72;x<88;x++) dot[y*160+x]=0xffffffff;
        int[] glowed=ScreenEffects.apply("glow",100,null,dot,160,160,1,0);
        check(luma(glowed[80*160+94])>luma(glowed[0]) && luma(glowed[80*160+80])==255 && luma(glowed[0])==0,
            "glow round the light, none far off: "+luma(glowed[80*160+94])+" "+luma(glowed[0]));
        int[] dim=new int[33*33];
        Arrays.fill(dim,grey(100));
        check(Arrays.equals(ScreenEffects.apply("glow",100,null,dim,33,33,1,0),dim),"nothing bright, nothing glows");
        // zoom blur: drawn out from the middle
        int[] spot=new int[33*33];
        Arrays.fill(spot,0xff000000);
        spot[16*33+28]=0xffffffff;
        int[] zoomed=ScreenEffects.apply("zoomblur",100,null,spot,33,33,1,0);
        check(!Arrays.equals(zoomed,spot) && luma(zoomed[16*33+28])<255,"zoom blur spreads the spot");
        // glitch and grain: the same time, the same picture; another step, another
        int[] ramp=new int[64*64];
        for (int i=0;i<ramp.length;i++) ramp[i]=grey((i%64)*4);
        int[] g1=ScreenEffects.apply("glitch",100,null,ramp,64,64,1,1_000_000), g2=ScreenEffects.apply("glitch",100,null,ramp,64,64,1,1_000_000);
        check(Arrays.equals(g1,g2) && !Arrays.equals(g1,ramp),"glitch 100: decided by the time");
        check(ScreenEffects.timeKey("glitch",100,1_000_000)==ScreenEffects.timeKey("glitch",100,1_000_000+60_000),"glitch holds a step (66 ms)");
        boolean other=false;
        for (int step=1;step<=6 && !other;step++) other=!Arrays.equals(g1,ScreenEffects.apply("glitch",100,null,ramp,64,64,1,1_000_000+step*66_667L));
        check(other,"glitch changes from step to step");
        int[] n1=ScreenEffects.apply("grain",50,null,ramp,64,64,1,0), n2=ScreenEffects.apply("grain",50,null,ramp,64,64,1,40_000);
        check(Arrays.equals(n1,ScreenEffects.apply("grain",50,null,ramp,64,64,1,0)) && !Arrays.equals(n1,n2),"grain: the same at one time, another a frame on");
        // through an effects text and its strength
        java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.setRGB(0,0,2,2,checker,0,2);
        java.awt.image.BufferedImage out=VisualEffects.parse("pixelate 2",100).apply(image);
        check(out.getRGB(0,0)==out.getRGB(1,1) && out.getRGB(1,0)==out.getRGB(0,1) && out.getRGB(0,0)==out.getRGB(1,0),"an effects text pixelates");
        check(VisualEffects.parse("pixelate 2",0).apply(image)==image,"strength 0: as it was");
    }

    /** The desktop works a big picture in parts on its cores at once (Platform.rows): the same pixels as in one go (the browser's) */
    static void cores() {
        Platform desktop=Platform.get();
        check(desktop.getClass().getSimpleName().equals("JdkPlatform"),"the desktop's platform: "+desktop.getClass());
        int w=1280,h=720;
        int[] picture=new int[w*h];
        for (int y=0;y<h;y++) for (int x=0;x<w;x++)
            picture[y*w+x]=(x+y)%97==0?0:(((x*7+y*3)&255)<<24|(x&255)<<16|(y&255)<<8|((x^y)&255)) | (((x/40+y/40)&1)==0?0xff000000:0);
        String[][] cases={{"rgbshift","6",null},{"glitch","100",null},{"scanlines","60",null},{"vignette","80",null},{"grain","50",null},
            {"glow","80",null},{"zoomblur","70",null},{"mirror","100","kaleidoscope"},{"mirror","100","vertical"},{"pixelate","7",null}};
        for (String[] c : cases) {
            float amount=Float.parseFloat(c[1]);
            int[] parts=ScreenEffects.apply(c[0],amount,c[2],picture,w,h,1.5,2_000_000);
            Platform.set(new PortablePlatform());
            int[] whole;
            try { whole=ScreenEffects.apply(c[0],amount,c[2],picture,w,h,1.5,2_000_000); }
            finally { Platform.set(desktop); }
            check(Arrays.equals(parts,whole) && parts!=picture,"in parts the same as in one go: "+c[0]);
        }
        // the effects property's own blur, colour matrix and transfer steps, and the blur by itself both ways round its edges
        java.awt.image.BufferedImage image=new java.awt.image.BufferedImage(w,h,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        image.getRaster().setDataElements(0,0,w,h,picture);
        for (String effects : new String[]{"blur 3","blur 0.6","blur 12; sepia 60; contrast 140","grayscale 70; hue 40; invert 20","glow 50; blur 2; vignette 40"}) {
            int[] parts=pixelsOf(parsed(effects).apply(image,1.5,null));
            Platform.set(new PortablePlatform());
            int[] whole;
            try { whole=pixelsOf(parsed(effects).apply(image,1.5,null)); }
            finally { Platform.set(desktop); }
            check(Arrays.equals(parts,whole),"in parts the same as in one go: "+effects);
        }
        for (boolean duplicate : new boolean[]{false,true}) {
            int[] parts=SvgFilter.blurPixels(picture,w,h,"5 2",duplicate);
            Platform.set(new PortablePlatform());
            int[] whole;
            try { whole=SvgFilter.blurPixels(picture,w,h,"5 2",duplicate); }
            finally { Platform.set(desktop); }
            check(Arrays.equals(parts,whole),"a blur in parts the same as in one go, duplicate "+duplicate);
        }
    }
    private static VisualEffects parsed(String effects) {
        try { return VisualEffects.parse(effects,100); } catch (xTalkException e) { throw new AssertionError(effects,e); }
    }
    private static int[] pixelsOf(java.awt.image.BufferedImage b) {
        return b.getRGB(0,0,b.getWidth(),b.getHeight(),null,0,b.getWidth());
    }

    /**
     * On a Retina (or magnified) screen, layers whose effects blur by a card pixel or more are worked out at the card's own
     * pixels, as the export and the browser do, and enlarged smoothly (EffectsPainter.enlarged); a drop shadow, a blend at part
     * strength and a slight blur keep the screen's pixels: something sharp is left in them
     */
    static void retina() throws Exception {
        check(parsed("blur 4").softens() && parsed("blur 1").softens() && parsed("grayscale 50; blur 2; vignette 30").softens(),"blurred layers at card pixels");
        check(!parsed("blur 0.5").softens() && !parsed("grayscale 50").softens() && !parsed("glow 80").softens() && !parsed("").softens(),"sharp layers at the screen's pixels");
        check(!VisualEffects.parse("blur 4",60).softens(),"a blur at part strength keeps the sharp picture under it");
        check(!parsed("<filter><feGaussianBlur in=\"SourceAlpha\" stdDeviation=\"3\"/><feOffset dx=\"2\" dy=\"2\" result=\"s\"/>"
            +"<feMerge><feMergeNode in=\"s\"/><feMergeNode in=\"SourceGraphic\"/></feMerge></filter>").softens(),"a drop shadow keeps its sharp graphic");
        check(parsed("<filter><feGaussianBlur stdDeviation=\"2\"/></filter>").softens(),"an SVG filter that only blurs");

        // enlarged: flat colour stays as it is, a step in between is shared out, transparent neighbours leave no dark edge
        int sw=4,sh=3;
        int[] small=new int[sw*sh];
        Arrays.fill(small,0xff336699);
        int[] big=enlarged(small,sw,sh,8,6);
        check(Arrays.stream(big).allMatch(c -> c==0xff336699),"a flat picture enlarged is the same colour");
        small=new int[]{0xff000000,0xffffffff};
        big=enlarged(small,2,1,4,1);
        check(big[0]==0xff000000 && big[3]==0xffffffff && luma(big[1])==64 && luma(big[2])==191,"black to white in steps: "+Arrays.toString(Arrays.stream(big).map(c -> luma(c)).toArray()));
        small=new int[]{0xffff0000,0x00000000};
        big=enlarged(small,2,1,4,1);
        check((big[1]>>>24)==191 && (big[2]>>>24)==64 && (big[1]&0xffffff)==0xff0000 && (big[2]&0xffffff)==0xff0000,"red into transparent stays red as it fades: "+Integer.toHexString(big[1])+" "+Integer.toHexString(big[2]));
        check(enlarged(new int[]{0,0,0,0},2,2,4,4)[5]==0,"transparent stays transparent");
        // a big one in parts the same as in one go, and the same size given back as it is
        int w=640,h=360;
        int[] picture=new int[w*h];
        for (int i=0;i<picture.length;i++) picture[i]=(int)(i*2654435761L&0xff)<<24|(int)(i*40503L&0xffffff);
        int[] parts=enlarged(picture,w,h,1280,720);
        Platform desktop=Platform.get();
        Platform.set(new PortablePlatform());
        int[] whole;
        try { whole=enlarged(picture,w,h,1280,720); }
        finally { Platform.set(desktop); }
        check(Arrays.equals(parts,whole),"enlarged in parts the same as in one go");
        java.awt.image.BufferedImage same=new java.awt.image.BufferedImage(5,5,java.awt.image.BufferedImage.TYPE_INT_ARGB);
        check(EffectsPainter.enlarged(same,5,5)==same,"the same size given back as it is");
    }
    private static int[] enlarged(int[] small,int sw,int sh,int dw,int dh) {
        int[] out=new int[dw*dh];
        EffectsPainter.enlarge(small,sw,sh,out,dw,dh);
        return out;
    }

    /** add, screen, multiply … over the card */
    static void blendModes() {
        check(BlendModes.mix(BlendModes.ADD,0xff404040,0xff202020,255)==0xff606060,"add");
        check(BlendModes.mix(BlendModes.ADD,0xffc0c0c0,0xffc0c0c0,255)==0xffffffff,"add held to white");
        check(BlendModes.mix(BlendModes.MULTIPLY,0xff808080,0xffff0000,255)==0xff800000,"multiply: "+Integer.toHexString(BlendModes.mix(BlendModes.MULTIPLY,0xff808080,0xffff0000,255)));
        check(BlendModes.mix(BlendModes.SCREEN,0xff808080,0xff000000,255)==0xff808080 && BlendModes.mix(BlendModes.SCREEN,0xff808080,0xffffffff,255)==0xffffffff,"screen");
        check(BlendModes.mix(BlendModes.DIFFERENCE,0xffffffff,0xff00ff00,255)==0xffff00ff,"difference");
        check(BlendModes.mix(BlendModes.DARKEN,0xff4080c0,0xff808080,255)==0xff408080 && BlendModes.mix(BlendModes.LIGHTEN,0xff4080c0,0xff808080,255)==0xff8080c0,"darken, lighten");
        check(BlendModes.mix(BlendModes.MULTIPLY,0xff000000,0xff123456,0)==0xff123456 && BlendModes.mix(BlendModes.ADD,0x00ffffff,0xff123456,255)==0xff123456,
            "nothing of a clear source");
        int halfway=BlendModes.mix(BlendModes.MULTIPLY,0xff000000,0xffffffff,128);
        check(halfway>>>24==255 && Math.abs((halfway&255)-127)<=1,"half the blending level, half way: "+Integer.toHexString(halfway));
        int over=BlendModes.mix(BlendModes.SCREEN,0xffffffff,0x00000000,255);
        check(over==0xffffffff,"over nothing: the source: "+Integer.toHexString(over));
        check(BlendModes.settable("add")==BlendModes.ADD && BlendModes.settable(" Screen ")==BlendModes.SCREEN && BlendModes.settable("multiply")==BlendModes.MULTIPLY
            && BlendModes.settable("copy")==BlendModes.COPY && BlendModes.settable("blend")==BlendModes.BLEND,"the modes a script sets");
        check(BlendModes.settable("subtract")<0 && BlendModes.settable("hue")<0 && BlendModes.settable("luminosity")<0 && BlendModes.settable("nonsense")<0,
            "modes not drawn here are not set");
        check(BlendModes.NAMES[BlendModes.ADD].equals("add") && BlendModes.NAMES.length==13,"the names as the format writes them");
        check(BlendModes.canvasOperation(BlendModes.ADD).equals("lighter") && BlendModes.canvasOperation(BlendModes.MULTIPLY).equals("multiply")
            && BlendModes.canvasOperation(BlendModes.COPY).equals("source-over"),"the browser's operations");
        check(!BlendModes.drawn(BlendModes.COPY) && !BlendModes.drawn(BlendModes.BLEND) && !BlendModes.drawn(BlendModes.SUBTRACT) && BlendModes.drawn(BlendModes.DIFFERENCE),"drawn modes");
    }

    /** The timeline's new tracks and saving them */
    static void tracks() throws Exception {
        Timeline.Target button=new Timeline.Target(0,"button",1), field=new Timeline.Target(0,"field",2), node=new Timeline.Target(0,Timeline.NODE3D,5);
        List<Timeline.Key> open=List.of(key(0,0),key(500,100),key(1000,0));
        check(refused(()->new Timeline.Track(node,Timeline.Property.EXPRESSION3D,open)),"an expression track names its expression");
        check(refused(()->new Timeline.Track(node,Timeline.Property.EXPRESSION3D,open,null," ")),"not an empty name");
        check(refused(()->new Timeline.Track(node,Timeline.Property.EXPRESSION3D,open,null,"x".repeat(65))),"up to 64 characters");
        check(refused(()->new Timeline.Track(button,Timeline.Property.OPACITY,open,null,"aa")),"only an expression track has one");
        check(refused(()->new Timeline.Track(button,Timeline.Property.EXPRESSION3D,open,null,"aa")),"an expression is a 3D node's");
        check(refused(()->new Timeline.Track(node,Timeline.Property.EXPRESSION3D,List.of(key(0,0),key(1000,101)),null,"aa")),"a weight up to 100 %");
        Timeline.Track aa=new Timeline.Track(node,Timeline.Property.EXPRESSION3D,open,null," aa ");
        check(aa.channel().equals("aa") && aa.at(250_000).x()==50 && aa.added(),"an expression track: "+aa.channel()+" "+aa.at(250_000));
        check(refused(()->line(field,Timeline.Property.ICON,1001,1002)),"only buttons have an icon here");
        check(refused(()->line(button,Timeline.Property.ICON,1001,1001.5)),"an icon is a whole number");
        Timeline.Track icon=line(button,Timeline.Property.ICON,1001,1002);
        check(icon.at(999_000).x()==1001 && icon.at(1_000_000).x()==1002 && icon.added(),"an icon is held to the next key");
        check(refused(()->line(button,Timeline.Property.RGBSHIFT,0,51)) && refused(()->line(button,Timeline.Property.PIXELATE,0,8))
            && refused(()->line(button,Timeline.Property.GLITCH,0,101)),"screen effect amounts held to their ranges");
        for (Timeline.Property p : new Timeline.Property[]{Timeline.Property.RGBSHIFT,Timeline.Property.GLITCH,Timeline.Property.SCANLINES,Timeline.Property.VIGNETTE,
                Timeline.Property.GRAIN,Timeline.Property.GLOW,Timeline.Property.ZOOMBLUR,Timeline.Property.PIXELATE}) {
            check(p.effect() && p.added() && ScreenEffects.known(p.effectName()),"a screen effect's amount: "+p);
            check(!refused(()->line(Timeline.CARD_TARGET,p,p.neutral(),p==Timeline.Property.RGBSHIFT?20:40)),"the card's too: "+p);
        }
        check(Timeline.Property.PIXELATE.neutral()==1 && Timeline.Property.GLITCH.neutral()==0,"neutral amounts");
        // put into the part's own effects
        VisualEffects own=VisualEffects.parse("rgbShift 4; vignette 30",100);
        java.util.EnumMap<Timeline.Property,Timeline.Key> values=new java.util.EnumMap<>(Timeline.Property.class);
        values.put(Timeline.Property.RGBSHIFT,key(0,8));
        values.put(Timeline.Property.GLITCH,key(0,20));
        values.put(Timeline.Property.PIXELATE,key(0,1));
        VisualEffects animated=AnimationSession.animatedEffects(own,values);
        check(animated!=null && animated.text.equals("rgbshift 8; vignette 30; glitch 20") && animated.timed(null),
            "in place of the same effect, the others after, pixelate 1 left out: "+(animated==null?null:animated.text));
        // a timeline: one model's aa and blink are two motions, two of aa are one too many
        Show.Motion mouth=new Show.Motion(0,aa), blink=new Show.Motion(0,new Timeline.Track(node,Timeline.Property.EXPRESSION3D,
            List.of(new Timeline.Key(0,0,0,Timeline.Curve.HOLD),new Timeline.Key(800,100,0,Timeline.Curve.HOLD)),null,"blink"));
        Show.Def show=new Show.Def("Face",false,Show.Start.MANUAL,null,false,1000,null,List.of(),
            List.of(mouth,blink,new Show.Motion(0,icon),new Show.Motion(0,line(Timeline.CARD_TARGET,Timeline.Property.GLITCH,0,60))),List.of(),List.of());
        check(show.addedValues(),"the new tracks need timelineValues");
        check(refused(()->new Show.Def("Twice",false,Show.Start.MANUAL,null,false,1000,null,List.of(),List.of(mouth,new Show.Motion(0,aa)),List.of(),List.of())),
            "two motions of one expression are refused");
        var out=new StackXml.Utf8Out(4096);
        XmlOut xml=Platform.get().xmlOut(out);
        xml.writeStartElement("root");
        Show.write(xml,List.of(show));
        xml.writeEndElement();
        xml.close();
        String text=new String(out.toByteArray(),java.nio.charset.StandardCharsets.UTF_8);
        check(text.contains("channel=\"aa\"") && text.contains("channel=\"blink\"") && text.contains("property=\"ICON\""),"written with the expressions' names");
        XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new java.io.ByteArrayInputStream(out.toByteArray())));
        List<Show.Def> read=new java.util.ArrayList<>();
        while (in.hasNext()) if (in.next()==XmlIn.START_ELEMENT && in.getLocalName().equals("shows")) read.addAll(Show.read(in));
        check(read.equals(List.of(show)),"read back the same");
    }

    /** The words for expressions on models named three ways */
    static void expressionWords() {
        List<String> vrm0=List.of("A","I","U","E","O","Blink","Blink_L","Blink_R","Joy");
        check(Expressions3D.resolve(vrm0,"aa").equals(List.of("A")) && Expressions3D.resolve(vrm0,"open").equals(List.of("A"))
            && Expressions3D.resolve(vrm0,"あ").equals(List.of("A")),"VRM 0.x: aa, open and あ are A");
        check(Expressions3D.resolve(vrm0,"ih").equals(List.of("I")) && Expressions3D.resolve(vrm0,"oh").equals(List.of("O")),"VRM 0.x vowels");
        check(Expressions3D.resolve(vrm0,"BLINK").equals(List.of("Blink")) && Expressions3D.resolve(vrm0,"まばたき").equals(List.of("Blink")),"blink, any case");
        check(Expressions3D.resolve(vrm0,"smile").equals(List.of("Joy")) && Expressions3D.resolve(vrm0,"blinkLeft").equals(List.of("Blink_L")),"joy is smile; one eye");
        check(Expressions3D.resolve(vrm0,"angry")==null,"a word the model does not have");
        List<String> vrm1=List.of("aa","ih","ou","ee","oh","blinkLeft","blinkRight","happy");
        check(Expressions3D.resolve(vrm1,"a").equals(List.of("aa")) && Expressions3D.resolve(vrm1,"口").equals(List.of("aa")),"VRM 1.0: a and 口 are aa");
        check(Expressions3D.resolve(vrm1,"blink").equals(List.of("blinkLeft","blinkRight")),"blink: both eyes when there is no blink of both");
        check(Expressions3D.resolve(vrm1,"joy").equals(List.of("happy")),"joy is happy");
        List<String> arkit=List.of("jawOpen","eyeBlinkLeft","eyeBlinkRight");
        check(Expressions3D.resolve(arkit,"aa").equals(List.of("jawOpen")) && Expressions3D.resolve(arkit,"blink").equals(List.of("eyeBlinkLeft","eyeBlinkRight")),
            "ARKit names");
        Map<String,Float> parsed=Expressions3D.parse(vrm1,"aa 0.8, blink 1",null);
        check(parsed.equals(Map.of("aa",0.8f,"blinkLeft",1f,"blinkRight",1f)),"aa 0.8, blink 1: "+parsed);
        check(Expressions3D.parse(vrm1,"aa 2",null).get("aa")==1f && Expressions3D.parse(vrm1,"",null).isEmpty(),"held to 1; none");
        String[] problem=new String[1];
        check(Expressions3D.parse(vrm1,"aa, frown 1",problem)==null && "frown".equals(problem[0]),"the word not known");
    }

    /** A file model's shape keys read from glTF, VRM 0.x and VRM 1.0, and its pose with them */
    static void shapeKeys() {
        // glTF: the names in the primitive's extras (where some exporters put them)
        GltfReader.Model gltf=GltfReader.read(quad("", "\"extras\":{\"targetNames\":[\"jawOpen\",\"eyeBlinkLeft\",\"eyeBlinkRight\"]}", false),null);
        check(gltf.expressions.keySet().equals(new java.util.LinkedHashSet<>(List.of("jawOpen","eyeBlinkLeft","eyeBlinkRight"))),"glTF target names: "+gltf.expressions.keySet());
        Render3DScene.Mesh posed=gltf.mesh.posable();
        gltf.animation.pose(-1,0,posed,Expressions3D.adjust(gltf,Map.of("jawOpen",1f)));
        check(Math.abs(posed.positions[2*3+1]-1.5f)<1e-4 && Math.abs(gltf.mesh.positions[2*3+1]-0.5f)<1e-4,"jawOpen raises the top: "+posed.positions[7]);
        gltf.animation.pose(-1,0,posed,Expressions3D.adjust(gltf,Map.of("jawOpen",0.5f,"eyeBlinkLeft",1f)));
        check(Math.abs(posed.positions[2*3+1]-1f)<1e-4 && Math.abs(posed.positions[0]+1.5f)<1e-4,"two keys at once, one half way");
        gltf.animation.pose(-1,0,posed,null);
        check(Math.abs(posed.positions[2*3+1]-0.5f)<1e-4,"none: at rest");
        check(Expressions3D.adjust(gltf,Map.of())==null && Expressions3D.adjust(gltf,Map.of("nope",1f))==null,"nothing to adjust");
        // VRM 0.x: blend shape groups by preset (or name), binds by mesh with weights in %
        String vrm0="\"extensions\":{\"VRM\":{\"blendShapeMaster\":{\"blendShapeGroups\":["
            +"{\"name\":\"A\",\"presetName\":\"a\",\"binds\":[{\"mesh\":0,\"index\":0,\"weight\":100}]},"
            +"{\"name\":\"Blink\",\"presetName\":\"blink\",\"binds\":[{\"mesh\":0,\"index\":1,\"weight\":100},{\"mesh\":0,\"index\":2,\"weight\":50}]},"
            +"{\"name\":\"Wink\",\"presetName\":\"unknown\",\"binds\":[{\"mesh\":0,\"index\":1,\"weight\":100}]},"
            +"{\"name\":\"Broken\",\"presetName\":\"\",\"binds\":[{\"mesh\":0,\"index\":9,\"weight\":100}]}]}}},";
        GltfReader.Model v0=GltfReader.read(quad(vrm0,"",true),null);
        check(v0.expressions.keySet().containsAll(List.of("a","blink","Wink")) && !v0.expressions.containsKey("Broken") && !v0.expressions.containsKey("unknown"),
            "VRM 0.x groups: "+v0.expressions.keySet());
        check(Expressions3D.resolve(new java.util.ArrayList<>(v0.expressions.keySet()),"aa").equals(List.of("a")),"aa reaches VRM 0.x's a");
        posed=v0.mesh.posable();
        v0.animation.pose(-1,0,posed,Expressions3D.adjust(v0,Map.of("blink",1f)));
        check(Math.abs(posed.positions[0]+1.5f)<1e-4 && Math.abs(posed.positions[3*3+2]-0.5f)<1e-4,"blink: one key whole, one at 50 %: "+posed.positions[11]);
        // VRM 1.0: preset and custom expressions, binds by node
        String vrm1="\"extensions\":{\"VRMC_vrm\":{\"expressions\":{\"preset\":{\"aa\":{\"morphTargetBinds\":[{\"node\":0,\"index\":0,\"weight\":1}]},"
            +"\"blink\":{\"morphTargetBinds\":[{\"node\":0,\"index\":1,\"weight\":1}]}},"
            +"\"custom\":{\"Pout\":{\"morphTargetBinds\":[{\"node\":0,\"index\":2,\"weight\":0.5}]},\"Lost\":{\"morphTargetBinds\":[{\"node\":7,\"index\":0}]}}}}},";
        GltfReader.Model v1=GltfReader.read(quad(vrm1,"",false),null);
        check(v1.expressions.keySet().equals(new java.util.LinkedHashSet<>(List.of("aa","blink","Pout"))),"VRM 1.0 expressions: "+v1.expressions.keySet());
        posed=v1.mesh.posable();
        v1.animation.pose(-1,0,posed,Expressions3D.adjust(v1,Map.of("aa",1f,"Pout",1f)));
        check(Math.abs(posed.positions[2*3+1]-1.5f)<1e-4 && Math.abs(posed.positions[3*3+2]-0.5f)<1e-4,"aa and a custom one");
    }
    /**
     * A 1 x 1 quad (node 0, mesh 0) with three morph targets: 0 raises the top by 1, 1 moves the bottom left corner 1 to the
     * left, 2 brings the top left corner 1 forward. top: what goes before "nodes" (extensions); primitive: the primitive's
     * extras; meshNames: target names in the mesh's extras.
     */
    static byte[] quad(String top,String primitive,boolean meshNames) {
        GltfAnimationTest.Bin b=new GltfAnimationTest.Bin();
        int pos=b.floats(new float[]{-0.5f,-0.5f,0, 0.5f,-0.5f,0, 0.5f,0.5f,0, -0.5f,0.5f,0},"VEC3");
        int idx=b.shorts(new int[]{0,1,2, 0,2,3},"SCALAR");
        int up=b.floats(new float[]{0,0,0, 0,0,0, 0,1,0, 0,1,0},"VEC3");
        int left=b.floats(new float[]{-1,0,0, 0,0,0, 0,0,0, 0,0,0},"VEC3");
        int forward=b.floats(new float[]{0,0,0, 0,0,0, 0,0,0, 0,0,1},"VEC3");
        byte[] bin=b.out.toByteArray();
        String json="{\"asset\":{\"version\":\"2.0\"},"+top+"\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"name\":\"Face\",\"mesh\":0}],"
            +"\"meshes\":[{\"primitives\":[{\"attributes\":{\"POSITION\":"+pos+"},\"indices\":"+idx+",\"targets\":[{\"POSITION\":"+up+"},{\"POSITION\":"+left+"},{\"POSITION\":"+forward+"}]"
            +(primitive.isEmpty()?"":","+primitive)+"}],\"weights\":[0,0,0]"
            +(meshNames?",\"extras\":{\"targetNames\":[\"Up\",\"Left\",\"Forward\"]}":"")+"}],"
            +"\"accessors\":["+String.join(",",b.accessors)+"],\"bufferViews\":["+String.join(",",b.views)+"],"
            +"\"buffers\":[{\"byteLength\":"+bin.length+"}]}";
        return GltfTest.glb(json,bin);
    }

    /** From scripts in the player: blendingMode, screen effects, an icon and an expression played by a timeline */
    static void player() throws Exception {
        Path root=Files.createTempDirectory("hz-screen-effects"), folder=root.resolve("Screen.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        PlayerSim sim=PlayerSim.open(folder.toString());
        OStack stack=HZ.stack();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        CorePlayerTest.msg(sim,"doMenu \"New Button\"");
        OCard card=stack.curCard;
        OButton button=null;
        for (OObject o : card.stacking()) if (o instanceof OButton b) button=b;
        check(button!=null,"a button on the new card");
        String name="card button id "+button.id;
        check(ask(sim,"the blendingMode of "+name).equals("copy"),"copy at first");
        CorePlayerTest.msg(sim,"set the blendingMode of "+name+" to screen");
        check(button.blendMode==BlendModes.SCREEN && ask(sim,"the blendingMode of "+name).equals("screen"),"set to screen");
        check(failed(sim,"set the blendingMode of "+name+" to hue","blendingMode"),"hue is refused");
        check(button.blendMode==BlendModes.SCREEN,"and leaves it as it was");
        CorePlayerTest.msg(sim,"set the effects of this card to \"vignette 50; glitch 20\"");
        check(card.effects.text.equals("vignette 50; glitch 20") && ask(sim,"the effects of this card").equals("vignette 50; glitch 20"),"the card's screen effects");
        check(StackFormat.needsToWrite(stack).contains("screenEffects"),"and the stack needs screenEffects");
        check(failed(sim,"set the effects of this card to \"pixelate 99\"","out of range"),"pixelate 99 is refused");
        CorePlayerTest.msg(sim,"set the effects of this card to empty");
        check(!StackFormat.needsToWrite(stack).contains("screenEffects"),"none: no need");
        CorePlayerTest.msg(sim,"create model3D \"Box\"");
        check(failed(sim,"set the expression of model3D \"Box\" to \"aa\"","expression"),"a box has no expression");
        ONode3D box=null;
        for (ONode3D n : Node3DTrack.nodes(card)) if (n.name.equals("Box")) box=n;
        check(box!=null,"the box");
        Timeline.Target boxTarget=Node3DTrack.target(box);
        Show.Def show=new Show.Def("Face",false,Show.Start.MANUAL,null,false,1000,null,List.of(),List.of(
            new Show.Motion(0,line(Timeline.Target.of(button),Timeline.Property.ICON,1001,1002)),
            new Show.Motion(0,new Timeline.Track(boxTarget,Timeline.Property.EXPRESSION3D,List.of(key(0,0),key(1000,100)),null,"aa")),
            new Show.Motion(0,line(Timeline.CARD_TARGET,Timeline.Property.PIXELATE,1,9))),List.of(),List.of());
        card.shows=List.of(show);
        AnimationSession session=stack.animations;
        session.previewShow(show,card,600_000);
        check(AnimationSession.icon(button)==1001 && button.icon!=1001,"the icon a timeline gives: "+AnimationSession.icon(button));
        check(AnimationSession.effects(card).text.equals("pixelate 5.8"),"the card pixelated: "+AnimationSession.effects(card).text);
        Map<String,Double> faces=session.showExpressions(card,boxTarget);
        check(faces!=null && Math.abs(faces.get("aa")-60)<1e-6,"aa at 60 %: "+faces);
        Scene3DPart part=Scene3DPanorama.shown(card);
        Node3DTrack.prepare(part,part.shownNodes());
        check(box.animatedExpressions!=null && Math.abs(box.animatedExpressions.get("aa")-60)<1e-6,"handed to the model");
        session.previewShow(null,card,0);
        Node3DTrack.prepare(part,part.shownNodes());
        check(AnimationSession.icon(button)==button.icon && box.animatedExpressions==null && AnimationSession.effects(card)==card.effects,"stopped: their own again");
        card.shows=List.of();
    }
    static String ask(PlayerSim sim,String expression) {
        int before=sim.posts.size();
        CorePlayerTest.msg(sim,"put "+expression);
        for (int i=sim.posts.size()-1;i>=before;i--) if (sim.posts.get(i).startsWith("msg: ")) return sim.posts.get(i).substring(5).trim();
        return "";
    }
    /** Whether the line ends in an error that mentions word */
    static boolean failed(PlayerSim sim,String line,String word) {
        int before=sim.posts.size();
        CorePlayerTest.msg(sim,line);
        for (int i=before;i<sim.posts.size();i++) {
            String p=sim.posts.get(i);
            if (!p.startsWith("msg: ") && p.toLowerCase(java.util.Locale.ROOT).contains(word.toLowerCase(java.util.Locale.ROOT))) return true;
        }
        System.err.println("posts after "+line+": "+sim.posts.subList(before,sim.posts.size()));
        return false;
    }
}
