import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import java.util.*;
import java.util.List;
import javax.imageio.ImageIO;
import javax.swing.*;

/**
 * A card looks the same in the frames of a visual effect as in the card window before and after it: the frames of a go are
 * drawn by CardRenderer (SwingLiveTransition), the window by Swing. Standard buttons 23 pixels high or more turned into grey
 * rectangles for as long as an effect played (HyperZebra Tutorial), default, disabled and pop-up ones changed too, rounded
 * corners lost their smoothing, names without a font sat two pixels lower and text of 24 points or more was bolder. Outlines
 * had other marks and no scroll bar, and opened and closed by themselves; tables had other text smoothing and grid lines.
 */
public class EffectFrameLookTest {
    static OStack stack;
    static PCARD frame;
    static OCard card;
    static int x=6, y=6, row;
    static final Map<OObject,String> parts=new LinkedHashMap<>();
    /** What the user did to the parts on the card shown */
    static final List<Runnable> used=new ArrayList<>();

    static <T extends OObject> T place(T part,String label,int w,int h) {
        if (x+w+6>stack.width) { x=6; y+=row+6; row=0; }
        part.left=x; part.top=y; part.width=w; part.height=h;
        AuthoringUndoTest.add(part instanceof OField f && f.card==card.bg ? card.bg : card,part);
        x+=w+6; row=Math.max(row,h);
        parts.put(part,label);
        return part;
    }
    static OButton button(String label,int style,int w,int h) {
        OButton b=new OButton(card,card.newPartId());
        b.style=style; b.name="名Ok"; b.showName=true; b.textSize=12; b.textFont="Osaka";
        return place(b,label+" "+w+"x"+h,w,h);
    }
    static OButton popup(String label,int w,int h,int line) {
        OButton b=button(label,8,w,h);
        b.showName=false; b.setText("いち\nに\nさん"); b.selectedLine=line;
        return b;
    }
    static void field(String label,int size,int style) {
        OField f=new OField(card,card.newPartId());
        f.style=2; f.textFont="Osaka"; f.textSize=size; f.textStyle=style; f.textHeight=size*4/3;
        f.setText("効果Zebra");
        place(f,label,size*9,size*2);
    }
    /** An outline (outline true) or a table field of a card or a background */
    static OField list(String label,boolean outline,OCardBase owner,String text,int w,int h) {
        OField f=new OField(owner,owner.newPartId());
        f.style=3; f.textFont="Osaka"; f.textSize=12; f.textHeight=18; f.outlineStyle=outline; f.tableStyle=!outline;
        f.outlineLevel=2; f.gridLines=true; f.columnNames="品名\t価格"; f.columnWidths="70,40"; f.enabled=true; // (locked)
        f.setText(text);
        return place(f,label,w,h);
    }
    static void lists() {
        String nodes="旅行の準備\n\t持ち物\n\t\tカメラ\n\t行き先\n\t\t京都\n帰り", json="{\"city\":\"Tokyo\",\"weather\":{\"days\":[{\"name\":\"Friday\"},{\"name\":\"Saturday\"}],\"rain\":false}}";
        String rows="りんご\t120\nみかん\t200\nぶどう\t350\nもも\t280\nなし\t310";
        list("outline",true,card,nodes,150,120);
        OField closed=list("outline with a node closed",true,card,nodes,150,120);
        used.add(() -> ((FieldOutline)closed.scrollPane).tree.collapseRow(1));
        list("shadow outline",true,card,nodes,120,120).style=4;
        list("transparent outline",true,card,nodes,120,120).style=1;
        OField scrolled=list("JSON outline scrolled",true,card,json,150,70); scrolled.outlineLevel=9;
        used.add(() -> scrolled.scrollPane.getVerticalScrollBar().setValue(25));
        list("table",false,card,rows,150,120);
        list("table without lines",false,card,rows,150,120).gridLines=false;
        list("table to type in",false,card,rows,150,130).enabled=false; // (not locked)
        list("shadow table",false,card,rows,120,120).style=4;
        OField wide=list("table scrolled",false,card,rows,100,80); wide.columnWidths="90,60";
        wide.selectedRows=new int[]{4};
        used.add(() -> { wide.scrollPane.getHorizontalScrollBar().setValue(20); wide.scrollPane.getVerticalScrollBar().setValue(30); });
        // (the next card has the same background: its component shows that card's text while the effect plays)
        for (boolean outline : new boolean[]{true,false}) {
            OField own=list(outline?"background outline":"background table",outline,card.bg,"",150,120);
            OBgFieldData data=new OBgFieldData(card,own.id); data.fld=own; data.text=outline?nodes:rows; card.bgfldList.add(data);
            if (outline) used.add(() -> ((FieldOutline)own.scrollPane).tree.collapseRow(0));
        }
    }
    static void parts() throws Exception {
        for (int h : new int[]{14,18,20,22,23,24,28,32,40,60}) button("standard",0,60,h);
        for (int w : new int[]{20,44,160}) button("standard",0,w,24);
        for (int h : new int[]{20,24,40}) {
            OButton b=button("hilited",0,60,h); b.hilite=true; b.autoHilite=false;
            b=button("hiliteColor",0,60,h); b.hilite=true; b.autoHilite=false; b.hiliteColor=new Color(0xff8800);
            button("disabled",0,60,h).enabled=false;
            b=button("coloured",0,60,h); b.bgColor=new Color(0xffdd88); b.color=new Color(0x0000cc);
            button("nameless",0,60,h).showName=false;
        }
        for (int h : new int[]{22,28,40}) button("default",6,60,h);
        for (int h : new int[]{19,20,24,32}) { popup("narrow pop-up",60,h,2); popup("pop-up",120,h,3); }
        popup("disabled pop-up",100,20,1).enabled=false;
        { OButton b=popup("titled pop-up",150,20,3); b.showName=true; b.titleWidth=40; }
        button("icon",0,60,60).icon=500;
        { OButton b=button("disabled icon",0,60,60); b.icon=500; b.enabled=false; }
        { OButton b=button("icon alone",0,40,40); b.icon=500; b.showName=false; }
        button("bold",0,70,24).textStyle=1;
        button("left",0,80,24).textAlign=0;
        button("right",0,80,24).textAlign=2;
        { OButton b=button("no font",5,80,50); b.textFont=""; b.textSize=20; }
        for (int s : new int[]{1,2,3,4,5,7,9,10}) {
            button("style "+s,s,70,24);
            if (s==5 || s==9 || s==10) { OButton b=button("hilited style "+s,s,70,24); b.hilite=true; b.autoHilite=false; }
        }
        { OButton b=button("coloured style 5",5,70,24); b.bgColor=new Color(0x2e8b57); b.color=Color.WHITE; }
        for (int size : new int[]{12,18,24,30}) { field("field "+size,size,0); field("bold field "+size,size,1); }
        lists();
    }
    static void run() throws Exception {
        UiHost.set(new SwingUiHost()); Host.set(new SwingHost()); Platform.set(new JdkPlatform());
        frame=PCARD.pc=new PCARD(); HZ.setIntl(new International("ja")); frame.intl=HZ.intl(); frame.setJMenuBar(new JMenuBar());
        stack=new OStack(frame); HZ.setStack(stack);
        stack.userLevel=5; stack.createdByVersion="3.0"; stack.scriptList=new ArrayList<>();
        stack.width=1200; stack.height=680;
        Path folder=Files.createTempDirectory("effect-look");
        stack.file=folder.resolve("_stack.xml").toFile();
        card=AuthoringUndoTest.setup(stack);
        stack.cdCacheList.add(card); stack.cardIdList.add(card.id); card.bitmapName=""; card.bg.bitmapName="";
        for (OCardBase owner : new OCardBase[]{card,card.bg}) { owner.btnList.clear(); owner.fldList.clear(); owner.partsList.clear(); }
        BufferedImage icon=new BufferedImage(32,32,BufferedImage.TYPE_INT_ARGB);
        Graphics2D ig=icon.createGraphics();
        ig.setColor(new Color(0xcc2244)); ig.fillOval(2,2,28,28); ig.setColor(Color.WHITE); ig.fillRect(10,10,12,12); ig.dispose();
        ImageIO.write(icon,"png",folder.resolve("icon.png").toFile());
        stack.rsrc.addResource(500,"cicn","","icon.png");
        parts();
        if (y+row>stack.height) throw new AssertionError("the parts need "+(y+row)+" pixels of height");
        frame.toolbar=new GToolBar(frame);
        frame.mainPane=new MyPanel(frame); frame.mainPane.setLayout(null); frame.mainPane.setBackground(Color.WHITE);
        frame.mainPane.setPreferredSize(new Dimension(stack.width,stack.height));
        frame.add(frame.mainPane); frame.pack(); frame.setVisible(true);
        OCard.reloadCurrentCard();
        OCard shown=stack.curCard;
        frame.validate();
        for (Runnable use : used) use.run();

        BufferedImage window=picture(), current=picture(), left=picture();
        Graphics2D g=window.createGraphics();
        try { VEffect.paintCurrentPanel(g); } finally { g.dispose(); }
        HZ.lockedScreen=true; // (as it is while an effect plays)
        try {
            frameOf(current,shown);
            compare("the card shown",window,current);
            // the card an effect leaves is not the current one any more, and its parts have no components (TTalk's go)
            OCard next=new OCard(stack);
            next.id=shown.id+1; next.bgid=shown.bgid; next.bitmapName="";
            stack.cdCacheList.add(next); stack.cardIdList.add(next.id);
            if (!stack.animations.beginTransition(shown)) throw new AssertionError("no transition began");
            shown.removeData(); shown.bg.removeData();
            stack.curCard=next; OCard.reloadCurrentCard();
            frameOf(left,shown);
            compare("the card left",window,left);
            frameOf(left,shown);
            compare("the card left, the next frame",window,left);
            stack.animations.endTransition(); HostFieldLook.forget();
        } finally { HZ.lockedScreen=false; }
    }
    static BufferedImage picture() { return new BufferedImage(stack.width,stack.height,BufferedImage.TYPE_INT_RGB); }
    static void frameOf(BufferedImage into,OCard shown) {
        SwingMediaGfx gfx=new SwingMediaGfx(into).asCardWindow();
        try { CardRenderer.transitionCard(gfx,stack,shown,null); } finally { gfx.dispose(); }
    }
    static void compare(String what,BufferedImage window,BufferedImage effect) throws Exception {
        List<String> wrong=new ArrayList<>();
        for (Map.Entry<OObject,String> e : parts.entrySet()) {
            OObject p=e.getKey();
            int different=0;
            for (int py=p.top; py<p.top+p.height; py++) for (int px=p.left; px<p.left+p.width; px++) {
                int a=window.getRGB(px,py), b=effect.getRGB(px,py);
                for (int k=0; k<24; k+=8) if (Math.abs((a>>k&255)-(b>>k&255))>8) { different++; break; }
            }
            if (different>0) wrong.add(e.getValue()+" ("+different+" pixels)");
        }
        String out=System.getProperty("out");
        if (out!=null) {
            Files.createDirectories(Path.of(out));
            ImageIO.write(window,"png",Path.of(out,"window.png").toFile());
            ImageIO.write(effect,"png",Path.of(out,what.replace(' ','-')+".png").toFile());
        }
        if (!wrong.isEmpty()) throw new AssertionError(what+" looks different in an effect: "+String.join(", ",wrong));
        System.out.println(what+": "+parts.size()+" parts look the same");
    }
    public static void main(String[] args) throws Exception {
        SwingUtilities.invokeAndWait(() -> { try { run(); } catch (Exception e) { throw new RuntimeException(e); } });
        System.out.println("EffectFrameLookTest passed");
        System.exit(0);
    }
}
