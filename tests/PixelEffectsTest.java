import java.awt.Color;
import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.HashSet;

/** The pixel interpreter and full HyperTalk, drawing, interruption and save paths. */
public class PixelEffectsTest {
    private static final int ACTOR_X=56, ACTOR_Y=66, SCENE_X=126, SCENE_Y=66;
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }
    private static PixelEffects.Definition effect(String name,boolean transition,String code) throws xTalkException {
        return PixelEffects.Definition.compile(name,transition,code);
    }
    private static void expectError(String expected, Checked action) throws Exception {
        try { action.run(); }
        catch (xTalkException e) {
            check(e.sourceMessage().contains(expected),e.sourceMessage());
            return;
        }
        throw new AssertionError("Expected error: "+expected);
    }
    private interface Checked { void run() throws Exception; }

    private static void interpreter() throws Exception {
        int[] from={0x80901020,0xff112233}, to={0xff000000,0x40345678}, out=new int[2];
        var filter=new PixelEffects.Invocation(effect("Pulse",false,"put param(1) + time * 10 + strength * 8 into r"),new double[]{11});
        filter.render(from,null,out,2,1,1,0.5,0,0.25,()->false);
        check(out[0]==0x80121020 && out[1]==0xff122233,"time, parameters, strength and alpha are raw pixel data");
        var transition=new PixelEffects.Invocation(effect("Two images",true,
            "if progress > 0.25 then get next pixel 1,0\nput red(0,0) into r\nput nextGreen(1,0) into g"),new double[0]);
        transition.render(from,to,out,2,1,1,0.25,0.5,1,()->false);
        check(out[0]==0x40905678 && out[1]==out[0],"both source images are readable");
        var random=new PixelEffects.Invocation(effect("Noise",false,"put random(255) into r"),new double[0]);
        random.render(from,null,out,2,1,1,0,0,1,()->false);
        int[] same=new int[2];
        random.render(from,null,same,2,1,1,100,0,1,()->false);
        check(java.util.Arrays.equals(out,same),"fixed seed per pixel");
        expectError("Can't understand",()->effect("No movement",false,"go next card"));
        expectError("Can't understand",()->effect("One input",false,"get next pixel x,y"));
        expectError("finite",()->PixelEffects.Selection.parameters("NaN"));
        expectError("budget",()->effect("Too long",false,"repeat\nend repeat").script()
            .runEffect(from,null,out,2,1,1,0,0,1,new double[0],()->false));
        expectError("interrupted",()->transition.render(from,to,out,2,1,1,0,0,1,()->true));
    }

    private static void fullResolutionWipe() throws Exception {
        int width=900, height=570, size=width*height;
        int[] from=new int[size], to=new int[size], out=new int[size];
        for (int i=0; i<size; i++) {
            from[i]=0xff000000 | i;
            to[i]=0x80ffffff ^ i;
        }
        for (String script : new String[]{
                "if x < progress * (w + h / 2) - y / 2 then get next pixel x,y",
                "if x < progress * (w + h / 2) - y / 2 then\n  get next pixel x,y\nend if"}) {
            var wipe=new PixelEffects.Invocation(effect("Diagonal",true,script),new double[0]);
            for (double progress : new double[]{0, 0.5, 1}) {
                wipe.render(from,to,out,width,height,1,0.5,progress,1,()->false);
                for (int y=0; y<height; y++) {
                    for (int x=0; x<width; x++) {
                        int i=y*width+x;
                        int expected=x<progress*(width+height/2.0)-y/2.0?to[i]:from[i];
                        if (out[i]!=expected) throw new AssertionError("wipe resampled pixel at "+x+","+y);
                    }
                }
            }
            expectError("interrupted",()->wipe.render(from,to,out,width,height,1,0.5,0.5,1,()->true));
        }
    }

    private static OButton button(OCard owner,String name,int x,int y,int rgb) {
        OButton button=new OButton(owner,owner.newPartId());
        button.name=name;button.style=2;button.showName=false;button.bgColor=new Color(rgb);
        button.left=x-15;button.top=y-15;button.width=30;button.height=30;
        owner.btnList.add(button);owner.partsList.add(button);owner.changed=true;
        return button;
    }
    private static void blank(OCard card) {
        card.btnList.clear();card.fldList.clear();card.partsList.clear();card.bitmapName="";
    }

    public static void main(String[] args) throws Exception {
        interpreter();
        fullResolutionWipe();
        Path dir=Files.createTempDirectory("pixel-effects").resolve("Pixels.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),dir);
        PlayerSim sim=PlayerSim.open(dir.toString());
        OStack stack=HZ.stack();
        OCard first=stack.curCard;
        blank(first);
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");
        OCard second=stack.curCard;
        OButton actor=button(first,"Actor",ACTOR_X,ACTOR_Y,0xc8141e);
        OButton other=button(first,"Other",ACTOR_X,ACTOR_Y+85,0xf48140);
        button(first,"Old",SCENE_X,SCENE_Y,0xc81010);
        button(second,"New",SCENE_X,SCENE_Y,0x1428d0);
        second.setScript("on openCard\n put \"pixel destination\"\nend openCard");
        stack.pixelEffects=stack.pixelEffects
            .with(effect("Pulse",false,"put param(1) + (time mod 2) * 100 into r"))
            .with(effect("Two images",true,"put param(1) into g\nput nextBlue(x,y) into b"))
            .with(effect("Blue value",false,"put param(1) into b"))
            .with(effect("Too long",false,"repeat\nend repeat"));
        CorePlayerTest.msg(sim,"go card id "+first.id);
        CorePlayerTest.msg(sim,"set the effects of card button \"Actor\" to \"pixel Pulse, 25\"\n"
            +"set the effectStrength of card button \"Actor\" to 50");
        check(actor.effects.text.equals("pixel Pulse, 25"),"real HyperTalk sets the named filter");
        if (args.length==2 && args[0].equals("--web")) {
            stack.saveXML=XMLwrite.withoutAutosave(stack);
            check(stack.saveXML.saveStackNow(),"save Web fixture");
            WebExport.export(stack,new File("build/wasm-core/web-player"),new File(args[1]));
            return;
        }

        int initial=sim.image.getRGB(ACTOR_X,ACTOR_Y);
        sim.sleep(200_000_000);
        sim.turns(3);
        check(initial!=sim.image.getRGB(ACTOR_X,ACTOR_Y),"time input schedules automatic redraws");
        check(sim.image.getRGB(ACTOR_X,ACTOR_Y+85)==0xfff48140,"part filter does not affect its neighbor");
        OPanel panel=first.newPanel("Props");
        other.panelId=panel.id;
        CorePlayerTest.msg(sim,"set the effects of panel \"Props\" to \"pixel Blue value, 85\"");
        check(sim.image.getRGB(ACTOR_X,ACTOR_Y+85)==0xfff48155,"named filters apply to a panel's rendered parts");
        CorePlayerTest.msg(sim,"set the effectStrength of card button \"Actor\" to 0");
        check(sim.image.getRGB(ACTOR_X,ACTOR_Y)==0xffc8141e,"strength zero stops a filter");

        CorePlayerTest.msg(sim,"set the effects of card button \"Actor\" to \"pixel Too long\"\n"
            +"set the effectStrength of card button \"Actor\" to 100");
        var broken=stack.pixelEffects.find("Too long",false);
        check(!stack.animations.pixelEffectError(broken).isEmpty() && sim.image.getRGB(ACTOR_X,ACTOR_Y)==0xffc8141e,
            "over-budget programs leave the original view usable");
        CorePlayerTest.msg(sim,"set the effects of card button \"Actor\" to \"pixel Pulse, 25\"");

        var seen=new HashSet<Integer>();
        sim.onPresent=p->{if(HZ.lockedScreen) seen.add(p.image.getRGB(SCENE_X,SCENE_Y));};
        CorePlayerTest.msg(sim,"visual effect pixel \"Two images\" slowly with \"77\"\ngo card id "+second.id);
        check(seen.contains(0xffc84dd0),"live go uses both card images and supplied parameters: "+seen);
        check(stack.curCard==second && !HZ.lockedScreen && sim.image.getRGB(SCENE_X,SCENE_Y)==0xff1428d0,
            "duration ends on the unfiltered destination");
        seen.clear();
        CorePlayerTest.msg(sim,"lock screen\ngo card id "+first.id+"\nunlock screen with visual effect pixel \"Two images\" with \"99\"");
        check(seen.contains(0xff146310),"explicit unlock uses both frozen pictures: "+seen);

        sim.abortAt=sim.now+150_000_000;
        CorePlayerTest.msg(sim,"visual effect pixel \"Two images\" very slowly\ngo card id "+second.id+"\nput \"abort failure\"");
        check(stack.curCard==second && !HZ.lockedScreen && !sim.posts.contains("msg: abort failure"),"interrupt custom effect");
        sim.onPresent=null;
        CorePlayerTest.msg(sim,"go card id "+first.id);
        stack.saveXML=XMLwrite.withoutAutosave(stack);
        check(stack.saveXML.saveStackNow(),"saved declarations");
        PlayerSim.open(dir.toString());
        OStack reopened=HZ.stack();
        check(reopened.pixelEffects.find("two images",true)!=null && reopened.pixelEffects.find("Pulse",false)!=null
            && reopened.curCard.btnList.get(0).effects.text.equals("pixel Pulse, 25"),"definitions and references survive reopen");
        check(reopened.animations.pixelEffectError(reopened.pixelEffects.find("Too long",false)).isEmpty(),"runtime failure is not saved");
        System.out.println("PixelEffectsTest OK");
    }
}
