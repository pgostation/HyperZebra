import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.*;
import javax.imageio.ImageIO;
import javax.swing.*;

public class ShapeInfoTest {
    static void check(boolean ok,String label){if(!ok)throw new AssertionError(label);}
    static void shot(Component c,String name)throws Exception{
        if(System.getProperty("out")==null)return;
        Path out=Path.of(System.getProperty("out"));Files.createDirectories(out);
        BufferedImage image=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_ARGB);
        Graphics2D g=image.createGraphics();c.paint(g);g.dispose();ImageIO.write(image,"png",out.resolve(name+".png").toFile());
    }
    static void run()throws Exception{
        PCARD.pc=new PCARD();HZ.setIntl(new International(System.getProperty("language","ja")));
        HZ.setStack(new OStack(PCARD.pc));OCard card=AuthoringUndoTest.setup(PCARD.pc.stack);
        OShape first=OShape.create(card,51,"rectangle");card.shapeList.add(first);
        OShape shape=OShape.create(card,407,"text");shape.name="タイトル";card.shapeList.add(shape);
        ShapeInfoPanel draft=new ShapeInfoPanel(shape);
        check(draft.identity.getText().contains("407")&&draft.identity.getText().contains(" 2 "),"separate number and id");
        JDialog dialog=new JDialog(PCARD.pc,"シェイプ情報");dialog.add(draft);dialog.pack();dialog.setVisible(true);dialog.validate();
        shot(dialog.getContentPane(),"shape-info");
        draft.tabs.setSelectedIndex(draft.tabs.indexOfTab(International.tc("shape","Fill & Stroke")));dialog.validate();
        draft.fill.doClick();
        JPopupMenu popup=(JPopupMenu)MenuSelectionManager.defaultManager().getSelectedPath()[0];
        shot(popup,"shape-color-palette");
        JPanel colors=(JPanel)popup.getComponent(0);((JButton)colors.getComponent(9)).doClick();
        check(draft.fill.color.equals(new Color(ShapeInfoPanel.ColorButton.COLORS[9])),"swatch chooses color");
        check(shape.fillColor.equals(Color.WHITE),"opening and choosing write nothing until the change is applied");
        draft.applyLive();
        check(draft.fill.color.equals(shape.fillColor),"a change goes to the card at once, as in Button Info");
        draft.tabs.setSelectedIndex(draft.tabs.indexOfTab(International.tc("shape","Effects")));dialog.validate();shot(dialog.getContentPane(),"shape-effects");
        draft.tabs.setSelectedIndex(draft.tabs.indexOfTab(International.tc("shape","Fill & Stroke")));dialog.validate();shot(dialog.getContentPane(),"shape-fill");
        draft.name.setText("Edited");draft.left.setValue(123);draft.fill.setColor(new Color(10,20,30,120));
        draft.outlines.get(0).color.setColor(Color.BLUE);draft.shadows.get(0).color.setColor(new Color(30,40,50,80));
        draft.finish();
        check(shape.name.equals("Edited")&&shape.left==123&&shape.fillColor.getAlpha()==120,"draft applies values including alpha");
        check(shape.outlines.get(0).color.equals(Color.BLUE)&&shape.shadows.get(0).color.getAlpha()==80,"effect colors apply");
        // Opening Shape Info without changing anything leaves the shape exactly as it was (no Undo step, no changed stack).
        java.io.StringWriter beforeXml=new java.io.StringWriter();{var bw=StaxXml.out(beforeXml);shape.writeXML(bw);bw.close();}
        new ShapeInfoPanel(shape);
        java.io.StringWriter afterXml=new java.io.StringWriter();{var aw=StaxXml.out(afterXml);shape.writeXML(aw);aw.close();}
        check(beforeXml.toString().equals(afterXml.toString()),"opening writes nothing");
        ShapeInfoPanel invalid=new ShapeInfoPanel(shape);invalid.name.setText("Invalid");int widthBefore=shape.width;
        ((JSpinner.DefaultEditor)invalid.width.getEditor()).getTextField().setText("not a number");
        invalid.finish();
        check(shape.name.equals("Invalid")&&shape.width==widthBefore,"an unreadable number keeps the last value, the rest applies");
        JPopupMenu none=draft.stroke.palette();((JMenuItem)none.getComponent(2)).doClick();draft.finish();check(shape.strokeColor==null,"no color applies");
        java.util.Collections.swap(card.shapeList,0,1);check(new ShapeInfoPanel(shape).identity.getText().contains(" 1 "),"number follows order");
        OShape background=OShape.create(card.bg,92,"ellipse");card.bg.shapeList.add(background);
        check(new ShapeInfoPanel(background).identity.getText().startsWith(International.tc("shape","Background")),"background identity");
        check(new ShapeInfoPanel(first).tabs.indexOfTab(International.t("Text"))<0,"no text controls for geometric shapes");
        first.gradientStart=Color.RED;first.gradientEnd=Color.BLUE;
        ShapeInfoPanel gradient=new ShapeInfoPanel(first);gradient.finish();check(first.gradientStart!=null,"unchanged fill preserves SVG gradient");
        gradient.fill.setColor(first.fillColor);gradient.finish();check(first.gradientStart==null,"choosing solid fill replaces SVG gradient");
        ShapeInfoPanel noPaint=new ShapeInfoPanel(first);noPaint.fill.setColor(null);noPaint.stroke.setColor(null);
        noPaint.addOutline(4,null);noPaint.addShadow(3,3,0,0,null);noPaint.finish();
        BufferedImage empty=new BufferedImage(200,200,BufferedImage.TYPE_INT_ARGB);Graphics2D g=empty.createGraphics();first.render(g);g.dispose();
        check((empty.getRGB(0,10)>>>24)==0,"no-color outline does not reuse previous paint");
        // The preview and the card change together.
        OShape box=OShape.create(card,60,"rectangle");box.width=120;box.height=80;card.shapeList.add(box);
        ShapeInfoPanel live=new ShapeInfoPanel(box);
        live.fill.setColor(Color.RED);live.applyLive();
        check(live.preview.draft!=null&&Color.RED.equals(live.preview.draft.fillColor)&&Color.RED.equals(box.fillColor),"preview and shape change together");
        // Fill kinds: a linear gradient at an angle, a radial one, back to one colour.
        live.fillKind.setSelectedIndex(1);live.gradientFrom.setColor(Color.YELLOW);live.gradientTo.setColor(Color.BLUE);live.angle.setValue(90);
        draftTab(live,dialog,"Fill & Stroke","shape-gradient");
        live.finish();
        check(box.gradientStart.equals(Color.YELLOW)&&box.gradientEnd.equals(Color.BLUE)&&!box.radialGradient,"linear gradient applies");
        check(Math.abs(box.gradientX1-0.5f)<1e-4&&Math.abs(box.gradientY1)<1e-4&&Math.abs(box.gradientY2-1)<1e-4,"90° runs top to bottom");
        ShapeInfoPanel radial=new ShapeInfoPanel(box);
        check(radial.fillKind.getSelectedIndex()==1&&radial.angle.value()==90,"a gradient reopens as itself");
        radial.fillKind.setSelectedIndex(2);radial.radius.setValue(50);radial.finish();
        check(box.radialGradient&&Math.abs(box.gradientX1-0.5f)<1e-4&&Math.abs(box.gradientX2-0.5f)<1e-4,"radial gradient centred with its size");
        ShapeInfoPanel solid=new ShapeInfoPanel(box);solid.fill.setColor(Color.GREEN);solid.finish();
        check(box.gradientStart==null&&box.fillColor.equals(Color.GREEN),"a colour replaces the gradient");
        // Rotation from the slider; a finer angle from the canvas survives an OK that leaves the slider alone.
        ShapeInfoPanel turn=new ShapeInfoPanel(box);turn.rotation.setValue(30);turn.finish();check(box.rotation==30,"rotation slider");
        // walk2D's floor and what it goes round (PATHFINDING-2D-SPEC-ja.md §4.1).
        ShapeInfoPanel walk=new ShapeInfoPanel(box);check(!walk.walkable.isSelected()&&!walk.obstacle.isSelected(),"neither at first");
        walk.walkable.setSelected(true);walk.finish();check(box.walkable&&!box.obstacle,"walkable ticked");
        ShapeInfoPanel stone=new ShapeInfoPanel(box);check(stone.walkable.isSelected(),"walkable reopens ticked");
        stone.walkable.setSelected(false);stone.obstacle.setSelected(true);stone.finish();check(!box.walkable&&box.obstacle,"obstacle ticked");box.obstacle=false;
        box.rotation=30.4f;new ShapeInfoPanel(box).finish();check(box.rotation==30.4f,"untouched slider keeps the exact angle");
        box.rotation=0;
        // Whole-shape opacity.
        ShapeInfoPanel fade=new ShapeInfoPanel(box);fade.opacity.setValue(40);fade.finish();
        check(Math.abs(box.opacity-0.4f)<1e-4&&box.costly(),"opacity applies");
        BufferedImage faded=new BufferedImage(200,200,BufferedImage.TYPE_INT_ARGB);Graphics2D fg=faded.createGraphics();box.render(fg);fg.dispose();
        int alpha=(faded.getRGB(60,40)>>>24);check(alpha>80&&alpha<120,"the shape is drawn at 40%: "+alpha);
        // Filters: added from the menu, set with sliders, kept in order, saved and read back as the same controls.
        ShapeInfoPanel filtered=new ShapeInfoPanel(box);
        check(filtered.filters.steps.isEmpty(),"no filters yet");
        filtered.filters.addStep(ShapeFilterPanel.Kind.BLUR);filtered.filters.addStep(ShapeFilterPanel.Kind.GLOW);filtered.filters.addStep(ShapeFilterPanel.Kind.SEPIA);
        filtered.filters.steps.get(0).values[0].setValue(3);
        filtered.filters.steps.get(1).color.setColor(new Color(0,200,255,200));
        draftTab(filtered,dialog,"Filters","shape-filters");
        filtered.finish();
        check(box.svgFilter!=null&&box.svgFilter.primitives.size()==3,"three filter steps");
        check(box.svgFilter.primitives.get(0).type.equals("feGaussianBlur")&&box.svgFilter.primitives.get(0).get("stdDeviation","").equals("3"),"blur radius");
        check(box.svgFilter.primitives.get(1).type.equals("feDropShadow")&&box.svgFilter.primitives.get(1).get("dx","").equals("0")&&box.svgFilter.primitives.get(1).get("flood-color","").equals("#00C8FF"),"glow colour");
        ShapeInfoPanel again=new ShapeInfoPanel(box);
        check(again.filters.steps.size()==3&&again.filters.steps.get(0).kind==ShapeFilterPanel.Kind.BLUR&&again.filters.steps.get(0).value(0)==3
            &&again.filters.steps.get(1).kind==ShapeFilterPanel.Kind.GLOW&&again.filters.steps.get(1).color.color.getAlpha()==200
            &&again.filters.steps.get(2).kind==ShapeFilterPanel.Kind.SEPIA,"filters reopen as the same steps");
        java.io.StringWriter xml=new java.io.StringWriter();var w=StaxXml.out(xml);box.writeXML(w);w.close();
        var r=StaxXml.in(new java.io.StringReader(xml.toString()));r.nextTag();OShape loaded=OShape.readXML(r,card);r.close();
        check(loaded.svgFilter.equals(box.svgFilter)&&Math.abs(loaded.opacity-0.4f)<1e-4,"filters and opacity are saved");
        again.filters.steps.get(0).values[0].setValue(0);
        again.filters.addStep(ShapeFilterPanel.Kind.SHADOW);
        again.finish();check(box.svgFilter.primitives.size()==4,"added step");
        // An imported filter graph stays whole; plain SVG primitives become steps.
        SvgFilter graph=new SvgFilter();SvgFilter.Primitive blur=new SvgFilter.Primitive("feGaussianBlur");blur.attributes.put("stdDeviation","2");blur.attributes.put("result","b");
        SvgFilter.Primitive merge=new SvgFilter.Primitive("feMerge");merge.mergeInputs.add("b");merge.mergeInputs.add("SourceGraphic");
        graph.primitives.add(blur);graph.primitives.add(merge);box.svgFilter=graph;
        ShapeInfoPanel imported=new ShapeInfoPanel(box);
        check(imported.filters.steps.size()==1&&imported.filters.steps.get(0).kind==null,"a connected SVG filter is one step");
        imported.filters.addStep(ShapeFilterPanel.Kind.HUE);imported.finish();
        check(box.svgFilter.primitives.size()==3&&box.svgFilter.primitives.get(1).type.equals("feMerge")&&box.svgFilter.primitives.get(2).get("type","").equals("hueRotate"),"imported graph kept, new step after it");
        SvgFilter plain=new SvgFilter();SvgFilter.Primitive sat=new SvgFilter.Primitive("feColorMatrix");sat.attributes.put("type","saturate");sat.attributes.put("values","0.5");plain.primitives.add(sat);box.svgFilter=plain;
        ShapeInfoPanel recognised=new ShapeInfoPanel(box);
        check(recognised.filters.steps.get(0).kind==ShapeFilterPanel.Kind.SATURATE&&recognised.filters.steps.get(0).value(0)==50,"plain saturate becomes a step");
        // A new size scales the curve: the path field follows the shape, so the next change does not undo the scaling.
        OShape curve=OShape.create(card,61,"bezier");card.shapeList.add(curve);int curveWidth=curve.width;
        ShapeInfoPanel bend=new ShapeInfoPanel(curve);bend.width.setValue(curveWidth*2);bend.applyLive();
        check(curve.width==curveWidth*2&&bend.path.getText().equals(curve.pathData),"path field follows the scaled curve");
        String scaled=curve.pathData;bend.name.setText("Bent");bend.finish();
        check(curve.pathData.equals(scaled)&&curve.name.equals("Bent"),"a later change keeps the scaled curve");
        // New text resizes a text shape; the size fields show the new size.
        ShapeInfoPanel words=new ShapeInfoPanel(shape);words.text.setText(shape.text+" and more words");words.applyLive();
        check(((Number)words.width.getValue()).intValue()==shape.width,"size fields follow fitted text");
        // Convert turns the text into a curve at once and closes; nothing written afterwards undoes it.
        JOptionPane convertPane=new JOptionPane(words,JOptionPane.PLAIN_MESSAGE,JOptionPane.DEFAULT_OPTION);
        words.convert.doClick();
        check(shape.kind.equals("bezier")&&!shape.pathData.isEmpty()&&convertPane.getValue()!=JOptionPane.UNINITIALIZED_VALUE,"convert applies and closes");
        String converted=shape.pathData;words.finish();check(shape.pathData.equals(converted)&&shape.kind.equals("bezier"),"close after convert keeps the curve");
        dialog.dispose();
    }
    static void draftTab(ShapeInfoPanel p,JDialog old,String tab,String shot)throws Exception{
        if(System.getProperty("out")==null)return;
        JDialog d=new JDialog(PCARD.pc,"Shape");d.add(p);d.pack();d.setVisible(true);
        p.tabs.setSelectedIndex(p.tabs.indexOfTab(International.tc("shape",tab)));p.applyLive();d.validate();shot(d.getContentPane(),shot);d.dispose();
    }
    public static void main(String[] args)throws Exception{
        try{SwingUtilities.invokeAndWait(()->{try{run();}catch(Exception e){throw new RuntimeException(e);}});System.out.println("Shape info tests passed.");}
        finally{for(Window w:Window.getWindows())w.dispose();}
        System.exit(0);
    }
}
