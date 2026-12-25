import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * A part turned and faded by a timeline whose effects apply: the picture its effects make is drawn posed and faded, not
 * copied onto a picture of the pose first (CardRenderer.partPosed). One layer a frame instead of two for each moving lyric
 * character of the music video (MUSIC-VIDEO-SAMPLE-SPEC-ja.md stage 5: in the browser each layer is a canvas made, read back
 * and filled again). The result is the pose's own picture faded: a field whose text overlaps its filled background fades as
 * one picture either way (compared with the same field without effects, drawn the old way).
 */
public class PosedEffectsTest {
    private static int checks;
    private static void check(boolean ok,String message) { checks++; if (!ok) throw new AssertionError(message); }

    /** Java2DGfx counting the layers made off the screen */
    static final class Counting extends Java2DGfx {
        static int made;
        Counting(BufferedImage image) { super(image); }
        @Override public Gfx offscreen(int w,int h) { made++; return new Counting(new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB)); }
    }
    private static Timeline.Key key(int ms,double x) { return new Timeline.Key(ms,x,0,Timeline.Curve.LINEAR); }

    public static void main(String[] args) throws Exception {
        Path root=Files.createTempDirectory("hz-posed-effects"), folder=root.resolve("Posed.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        PlayerSim sim=PlayerSim.open(folder.toString());
        OStack stack=HZ.stack();
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        CorePlayerTest.msg(sim,"doMenu \"New Field\"");
        OCard card=stack.curCard;
        OField field=null;
        for (OObject o : card.stacking()) if (o instanceof OField f) field=f;
        check(field!=null,"a field on the new card");
        String name="card field id "+field.id;
        CorePlayerTest.msg(sim,"set the rect of "+name+" to 60,40,260,120");
        CorePlayerTest.msg(sim,"set the style of "+name+" to opaque");
        CorePlayerTest.msg(sim,"set the backColor of "+name+" to 255,200,0");
        CorePlayerTest.msg(sim,"set the textSize of "+name+" to 40");
        CorePlayerTest.msg(sim,"put \"Neon\" into "+name);
        Timeline.Target target=Timeline.Target.of(field);
        Show.Def show=new Show.Def("Turn",false,Show.Start.MANUAL,null,false,1000,null,List.of(),List.of(
            new Show.Motion(0,new Timeline.Track(target,Timeline.Property.ROTATION,List.of(key(0,0),key(1000,60)))),
            new Show.Motion(0,new Timeline.Track(target,Timeline.Property.OPACITY,List.of(key(0,100),key(1000,20))))),List.of(),List.of());
        card.shows=List.of(show);
        stack.animations.previewShow(show,card,500_000);
        AnimationSession.Pose pose=stack.animations.pose(field,card);
        check(!pose.transform.translatedOnly() && stack.animations.localOpacity(field,card)<0.7f,"turned and faded at half time");

        // without effects: the pose's own layer (as before)
        BufferedImage plain=new BufferedImage(stack.width,stack.height,BufferedImage.TYPE_INT_ARGB);
        Counting.made=0;
        CardRenderer.screen(new Counting(plain),stack);
        int plainLayers=Counting.made;
        check(plainLayers>=1,"the posed field made its own layer: "+plainLayers);

        // effects that change no pixel but apply: their layer alone
        CorePlayerTest.msg(sim,"set the effects of "+name+" to \"opacity 100\"");
        check(AnimationSession.effects(field).applies(card),"the effects apply");
        BufferedImage effects=new BufferedImage(stack.width,stack.height,BufferedImage.TYPE_INT_ARGB);
        Counting.made=0;
        CardRenderer.screen(new Counting(effects),stack);
        check(Counting.made==plainLayers,"one layer for the posed field with effects, as without: "+Counting.made+" vs "+plainLayers);

        int differ=0, worst=0, inked=0;
        for (int y=0;y<stack.height;y++) for (int x=0;x<stack.width;x++) {
            int p=plain.getRGB(x,y), q=effects.getRGB(x,y);
            if (p!=effects.getRGB(0,0)) inked++;
            if (p==q) continue;
            int d=0;
            for (int s=0;s<32;s+=8) d=Math.max(d,Math.abs((p>>>s&255)-(q>>>s&255)));
            worst=Math.max(worst,d);
            if (d>2) differ++;
        }
        check(inked>2000,"the field is drawn: "+inked);
        check(differ==0,"the same picture, turned and faded as one: "+differ+" pixels differ, worst by "+worst);

        // still turned and faded: the corner of the unturned field shows the card, the middle the faded yellow
        int middle=effects.getRGB(147,102), corner=effects.getRGB(62,42), card0=effects.getRGB(5,5);
        check(corner==card0,"the unturned corner is the card's: "+Integer.toHexString(corner));
        int r=middle>>16&255, g=middle>>8&255, b=middle&255;
        check(b>40 && r>200 && g>150,"below the text, yellow faded over white: "+Integer.toHexString(middle));
        stack.animations.previewShow(null,card,0);
        System.out.println("Posed effects passed ("+checks+" checks)");
        System.exit(0);
    }
}
