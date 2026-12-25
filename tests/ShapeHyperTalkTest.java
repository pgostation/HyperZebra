import java.awt.Color;
import java.awt.Window;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.Collections;
import java.util.TreeSet;

/** Exercise the interpreter, including both expression and command object lookup paths. */
public class ShapeHyperTalkTest {
    static int checks;
    static void check(boolean ok, String label) { checks++; if (!ok) throw new AssertionError(label); }
    static String script(String source) throws Exception {
        MemoryData memory = new MemoryData(); memory.treeset = new TreeSet<>(); memory.nameList = new ArrayList<>(); memory.valueList = new ArrayList<>();
        Method method = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        method.setAccessible(true); TTalk.stop = false;
        OCard card = PCARD.pc.stack.curCard;
        return ((Result)method.invoke(TTalk.talk, card, card, "test", source, memory, new String[0], 1)).theResult;
    }
    static void run(String source) throws Exception { check("done".equals(script(source + "\nreturn \"done\"")), source); }
    static void expect(String expression, String value) throws Exception {
        String actual = script("return " + expression);
        check(value.equals(actual), expression + ": expected " + value + ", got " + actual);
    }
    static void exercise(OCardBase owner, String scope) throws Exception {
        String[] kinds = {"rectangle", "line", "ellipse", "regularPolygon", "polygon", "freehand", "bezier", "text"};
        for (int i=0; i<kinds.length; i++) {
            OShape shape = OShape.create(owner, 101+i*7, kinds[i]); shape.name = "Shape " + kinds[i]; owner.shapeList.add(shape);
        }
        for (int i=0; i<kinds.length; i++) {
            OShape shape = owner.shapeList.get(i);
            String[] refs = {scope+" shape "+(i+1), scope+" shape id "+shape.id, scope+" shape \""+shape.name+"\""};
            for (String ref : refs) {
                expect("the id of " + ref, ""+shape.id);
                expect("the number of " + ref, ""+(i+1));
                run("set the rect of " + ref + " to \"10,20,110,100\"\nset the fill of " + ref + " to \"#8044AA88\"\nset the stroke of " + ref + " to \"#113355\"\nset the strokeWidth of " + ref + " to 3.5");
                check(shape.left==10 && shape.top==20 && shape.width==100 && shape.height==80, ref+" rect reaches model");
                check(shape.fillColor.getRGB()==0x8044aa88 && shape.strokeColor.getRGB()==0xff113355 && shape.strokeWidth==3.5f, ref+" colors reach model");
                expect("the rect of "+ref,"10,20,110,100"); expect("the fill of "+ref,"#8044AA88"); expect("the stroke of "+ref,"#FF113355"); expect("the strokeWidth of "+ref,"3.5");
                run("set the loc of "+ref+" to \"90,70\"\nset the width of "+ref+" to 120\nset the height of "+ref+" to 90");
                expect("the topLeft of "+ref,"40,30"); expect("the width of "+ref,"120"); expect("the height of "+ref,"90");
                run("set the left of "+ref+" to 30\nset the top of "+ref+" to 40\nset the right of "+ref+" to 200\nset the bottom of "+ref+" to 180");
                expect("the rect of "+ref,"80,90,200,180");
                run("hide "+ref); check(!shape.getVisible(),ref+" hide command"); expect("the visible of "+ref,"false");
                run("show "+ref); check(shape.getVisible(),ref+" show command");
                run("set the visible of "+ref+" to false"); expect("the visible of "+ref,"false");
                run("set the visible of "+ref+" to true\nset the fill of "+ref+" to \"none\""); check(shape.fillColor==null,ref+" no fill");
            }
            String ref=refs[1];
            run("set the name of "+ref+" to \"Edited "+kinds[i]+"\""); expect("the short name of "+ref,"Edited "+kinds[i]);
            ((OCardBase)shape.parent).newPanel("Group "+i); //a panel is made before a part goes into it
            run("set the panel of "+ref+" to \"Group "+i+"\""); expect("the panel of "+ref,"Group "+i);
            if (shape.kind.equals("text")) {
                run("set the text of "+ref+" to \"変更済み Text\""); expect("the text of "+ref,"変更済み Text");
                check(shape.width>0 && shape.height>0,"text shape gets natural bounds");
            }
            if (!shape.pathData.isEmpty()) {
                run("set the path of "+ref+" to \"M 0,0 C 20,0 40,80 60,80\""); expect("the path of "+ref,"M 0,0 C 20,0 40,80 60,80");
                check(shape.geometry().getBounds2D().getWidth()==60,"script path renders");
                int oldWidth=shape.width;
                run("set the width of "+ref+" to "+oldWidth*2);
                check(Math.abs(shape.geometry().getBounds2D().getWidth()-120)<0.01,"path scales with scripted resize");
            }
            check(owner.changed,"script marks owner dirty");
            StringWriter xml = new StringWriter(); var writer=StaxXml.out(xml); shape.writeXML(writer); writer.close();
            var reader=StaxXml.in(new StringReader(xml.toString())); reader.nextTag(); OShape loaded=OShape.readXML(reader,owner); reader.close();
            check(loaded.id==shape.id && loaded.name.equals(shape.name) && loaded.width==shape.width && loaded.pathData.equals(shape.pathData)
                && loaded.strokeColor.equals(shape.strokeColor) && loaded.fillColor==null && loaded.text.equals(shape.text) && loaded.panelId==shape.panelId,"script changes persist "+ref);
        }
        OShape first=owner.shapeList.get(0); Collections.swap(owner.shapeList,0,1);
        expect("the number of "+scope+" shape id "+first.id,"2");
        expect("the id of "+scope+" shape 2",""+first.id);
        expect("the id of shape id "+first.id+" of "+scope+" id "+owner.id,""+first.id);
    }
    /** The Shape Info settings as properties: effects, lettering, gradients, texture, kind, filter. */
    static void styles(OCard card) throws Exception {
        OShape text=OShape.create(card,501,"text"); text.name="Styled"; card.shapeList.add(text);
        String ref="shape \"Styled\"";
        expect("the shadowWidth of "+ref,"6"); expect("the shadows of "+ref,"5,5,6,2,#A0000000");
        run("set the shadowWidth of "+ref+" to 8.5"); check(text.shadows.get(0).spread==8.5f,"shadowWidth reaches model");
        run("set the shadowOffset of "+ref+" to 7,-3\nset the shadowBlur of "+ref+" to 0\nset the shadowColor of "+ref+" to \"#40112233\"");
        expect("the shadows of "+ref,"7,-3,8.5,0,#40112233"); expect("the shadowOffset of "+ref,"7,-3");
        run("set the shadows of "+ref+" to 3,4,5,1,red"); expect("the shadows of "+ref,"3,4,5,1,#FFFF0000");
        run("set the shadows of "+ref+" to \"1,2\" & return & \"3,4,2,0,#80000000\"");
        check(text.shadows.size()==2&&text.shadows.get(1).spread==2&&text.shadows.get(1).color.getAlpha()==0x80,"multi-line shadows");
        expect("line 1 of the shadows of "+ref,"1,2,0,0,#A0000000");
        run("set the shadows of "+ref+" to empty"); check(text.shadows.isEmpty(),"shadows cleared");
        run("set the shadowWidth of "+ref+" to 4"); check(text.shadows.size()==1&&text.shadows.get(0).spread==4,"shadowWidth adds a shadow");
        run("set the outlines of "+ref+" to \"6,black\" & return & \"10,#FFFFFFFF\""); expect("the outlines of "+ref,"6,#FF000000\n10,#FFFFFFFF");
        run("set the outlineWidth of "+ref+" to 3\nset the outlineColor of "+ref+" to blue"); expect("line 1 of the outlines of "+ref,"3,#FF0000FF");
        expect("the outlineWidth of "+ref,"3"); expect("the outlineColor of "+ref,"#FF0000FF");
        run("set the outlines of "+ref+" to empty"); expect("the outlineWidth of "+ref,"0"); expect("the outlineColor of "+ref,"none");
        String before=text.shadows.toString();
        try { script("set the shadowWidth of "+ref+" to \"wide\""); } catch (Exception expected) {}
        check(text.shadows.toString().equals(before)&&text.shadows.get(0).spread==4,"bad number leaves the shadow");
        try { script("set the shadows of "+ref+" to \"1,2,3,4,red,extra\""); } catch (Exception expected) {}
        check(text.shadows.size()==1&&text.shadows.get(0).spread==4,"bad shadow line leaves the shadows");
        int width=text.width;
        run("set the textSize of "+ref+" to 32"); expect("the textSize of "+ref,"32"); check(text.width<width,"textSize refits the text");
        run("set the textStyle of "+ref+" to plain"); expect("the textStyle of "+ref,"plain"); check(!text.bold,"textStyle plain");
        run("set the textStyle of "+ref+" to bold"); check(text.bold,"textStyle bold");
        run("set the textFont of "+ref+" to \"Serif\""); expect("the textFont of "+ref,"Serif");
        expect("the kind of "+ref,"text");
        try { script("set the kind of shape 1 to text"); } catch (Exception expected) {}
        check(!card.shapeList.get(0).kind.equals("text")||card.shapeList.get(0)==text,"cannot become a text shape");

        OShape box=OShape.create(card,502,"rectangle"); box.name="Box"; card.shapeList.add(box);
        String b="shape \"Box\"";
        expect("the gradientType of "+b,"none");
        run("set the gradientType of "+b+" to radial"); check(box.gradientStart!=null&&box.radialGradient,"gradientType makes a gradient");
        expect("the gradientPoints of "+b,"0.5,0.5,0.5,0");
        run("set the gradientStart of "+b+" to red\nset the gradientEnd of "+b+" to \"#0000FF\"");
        expect("the gradientStart of "+b,"#FFFF0000"); expect("the gradientEnd of "+b,"#FF0000FF");
        run("set the gradientType of "+b+" to linear\nset the gradientAngle of "+b+" to 90");
        expect("the gradientPoints of "+b,"0.5,0,0.5,1"); expect("the gradientAngle of "+b,"90");
        run("set the gradientPoints of "+b+" to 0,0,1,1"); check(box.gradientX2==1&&box.gradientY2==1,"gradientPoints reach model");
        run("set the gradientType of "+b+" to none"); check(box.gradientStart==null,"gradientType none");
        run("set the gradientStart of "+b+" to green"); check(box.gradientStart.equals(Color.GREEN)&&box.gradientEnd!=null,"gradientStart alone starts a gradient");
        run("set the gradientEnd of "+b+" to none"); expect("the gradientType of "+b,"none");
        java.awt.image.BufferedImage tile=new java.awt.image.BufferedImage(2,2,java.awt.image.BufferedImage.TYPE_INT_ARGB); tile.setRGB(0,0,0xFFFF0000);
        java.io.ByteArrayOutputStream png=new java.io.ByteArrayOutputStream(); javax.imageio.ImageIO.write(tile,"png",png);
        String base64=java.util.Base64.getEncoder().encodeToString(png.toByteArray());
        run("set the texture of "+b+" to \""+base64+"\"\nset the stretchTexture of "+b+" to true");
        check(box.texturePng!=null&&box.stretchTexture,"texture reaches model"); expect("the texture of "+b,base64); expect("the stretchTexture of "+b,"true");
        try { script("set the texture of "+b+" to \"bm90IGFuIGltYWdl\""); } catch (Exception expected) {}
        expect("the texture of "+b,base64);
        run("set the texture of "+b+" to empty"); check(box.texturePng==null,"texture cleared");
        run("set the kind of "+b+" to ellipse"); expect("the kind of "+b,"ellipse");
        run("set the kind of "+b+" to regularPolygon\nset the sides of "+b+" to 6"); expect("the sides of "+b,"6"); check(box.sides==6,"sides reach model");
        run("set the kind of "+b+" to bezier"); check(box.kind.equals("bezier")&&box.pathData.startsWith("M")&&box.geometry().getBounds2D().getWidth()>0,"kind bezier keeps the outline as a path");
        run("set the kind of "+b+" to rectangle"); check(box.kind.equals("rectangle")&&box.pathData.isEmpty(),"kind rectangle");
        run("set the kind of shape \"Styled\" to bezier"); check(text.kind.equals("bezier")&&!text.pathData.isEmpty(),"text becomes a curve");

        run("set the filter of "+b+" to \"<filter><feGaussianBlur stdDeviation='3'/><feComponentTransfer><feFuncR type='linear' slope='2'/></feComponentTransfer></filter>\"");
        check(box.svgFilter!=null&&box.svgFilter.primitives.size()==2&&"2".equals(box.svgFilter.primitives.get(1).get("feFuncR.slope",null)),"filter reaches model");
        String svg=script("return the filter of "+b); check(svg.contains("<feGaussianBlur stdDeviation=\"3\"/>")&&svg.contains("<feFuncR ")&&svg.contains("slope=\"2\""),"filter as SVG: "+svg);
        SvgFilter kept=box.svgFilter; box.svgFilter=null; TUtil.SetProperty(box,"filter",svg); check(kept.equals(box.svgFilter),"filter SVG round trip");
        try { script("set the filter of "+b+" to \"<oops\""); } catch (Exception expected) {}
        check(kept.equals(box.svgFilter),"bad filter SVG leaves the filter");
        run("set the filter of "+b+" to empty"); check(box.svgFilter==null,"filter cleared"); expect("the filter of "+b,"");
        check(box.view==null||box.view.cache==null,"property change drops the cached picture");
    }
    /** The long id and long name of a shape or panel lead back to it: those of a background's part name the card it is seen on
     *  (bkgnd shape id 5 of card id 7 of stack …), and there it is the background's, also when the card has one of that id. */
    static void longNames(OCard card) throws Exception {
        OShape mine=OShape.create(card,901,"rectangle"), behind=OShape.create(card.bg,901,"rectangle");
        mine.name="Same"; behind.name="Same"; card.shapeList.add(mine); card.bg.shapeList.add(behind);
        OPanel group=card.newPanel("Both"), groupBehind=card.bg.newPanel("Both");
        String of=" of card id "+card.id;
        for (String word : new String[]{"card","bkgnd"}) {
            OShape shape=word.equals("card")?mine:behind; OPanel panel=word.equals("card")?group:groupBehind;
            check(shape.getLongId().startsWith(word+" shape id 901"+of),"the long id names the card: "+shape.getLongId());
            for (String ref : new String[]{shape.getLongId(), shape.getLongName(), word+" shape id 901"+of, word+" shape \"Same\""+of}) {
                shape.left=10; shape.top=10;
                run("set the left of "+ref+" to 77"); check(shape.left==77,ref+": set reaches it");
                expect("the left of "+ref,"77");
                expect("there is a "+ref,"true");
                run("hide "+ref); check(!shape.getVisible()&&(shape==mine?behind:mine).getVisible(),ref+": hide reaches it alone");
                run("show "+ref);
                // the name in a variable, as scripts keep it
                String text=ref.replace("\"","\" & quote & \"");
                run("put \""+text+"\" into x\nset the top of x to 88"); check(shape.top==88,ref+" in a variable");
                check(script("put \""+text+"\" into x\nput the top of x into y\nreturn y").equals("88"),ref+" in a variable, read");
            }
            for (String ref : new String[]{panel.getLongId(), panel.getLongName(), word+" panel \"Both\""+of}) {
                expect("the id of "+ref,""+panel.id);
                expect("there is a "+ref,"true");
                panel.name="Both";
                run("set the name of "+ref+" to \"Other\""); check(panel.name.equals("Other"),ref+": set reaches it");
                check((panel==group?groupBehind:group).name.equals("Both"),ref+": it alone");
                panel.name="Both";
            }
        }
        expect("the left of shape \"Same\""+of,"77"); // without card or bkgnd: the card's
    }
    public static void main(String[] args) throws Exception {
        try {
            PCARD.pc=new PCARD(); HZ.setIntl(new International("English"));
            OStack stack=new OStack(PCARD.pc); HZ.setStack(stack);
            OCard card=AuthoringUndoTest.setup(stack); stack.cdCacheList.add(card); stack.cardIdList.add(card.id);
            Method init=TTalk.class.getDeclaredMethod("init"); init.setAccessible(true); TTalk.talk=new TTalk(); init.invoke(TTalk.talk);
            exercise(card,"card"); exercise(card.bg,"background"); styles(card); longNames(card);
            // Same IDs and names exist on card and background: scoping must keep them separate.
            run("set the left of card shape id 101 to 345\nset the left of background shape id 101 to 678");
            expect("the left of card shape id 101","345"); expect("the left of background shape id 101","678");
            expect("the left of shape id 101","345");
            run("put 101 into shapeID\nset the top of card shape id shapeID to 222"); expect("the top of card shape id 101","222");
            expect("the id of card shape 1","108");
            check("108".equals(script("put 1 into n\nreturn the id of card shape n")),"ordinal variable read");
            run("put 1 into n\nset the top of card shape n to 123"); expect("the top of card shape id 108","123");
            // A name resembling an ID must never intercept an explicit ID reference.
            OShape decoy=card.shapeList.get(0); decoy.name="id 101";
            expect("the id of card shape id 101","101"); expect("the id of card shape \"id 101\"","108");
            run("hide card shape id 101"); check(!card.shapeList.get(1).getVisible() && decoy.getVisible(),"id lookup ignores ID-like name");
            run("show card shape id 101");
            decoy.name="id"; expect("the id of card shape \"id\"","108");
            run("set the top of card shape \"id\" to 444"); check(decoy.top==444,"literal id name in commands");
            System.out.println("Shape HyperTalk tests passed ("+checks+" checks, 8 kinds on card and background).");
        } finally { for(Window w:Window.getWindows())w.dispose(); }
        System.exit(0);
    }
}
