import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.IOException;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Map;
import java.util.function.BooleanSupplier;

/** Authoring data copied into a card with its own animation state and no Swing views or script dispatch. */
final class MovieScene implements AutoCloseable {
    final OCard card;
    /** What is rendered: a card animation, or a card timeline (show). One of them is null. */
    final Timeline.Clip clip;
    final Show.Def show;
    /** The stack the card was copied from (a timeline's sounds are read from it). */
    final OStack source;
    private final Map<OCardBase,HzImage> pictures;
    private final BufferedImage frame;
    private final HzImage addColor;
    private final ArrayList<SwingMediaGfx> layers=new ArrayList<>();

    private MovieScene(OCard card,Timeline.Clip clip,Show.Def show,OStack source,Map<OCardBase,HzImage> pictures,HzImage addColor) {
        this.card=card;
        this.clip=clip;
        this.show=show;
        this.source=source;
        this.pictures=pictures;
        this.addColor=addColor;
        frame=new BufferedImage(card.stack.width,card.stack.height,BufferedImage.TYPE_INT_ARGB);
    }

    static MovieScene capture(OCard source,Timeline.Clip selection) throws IOException { return capture(source,selection,null); }
    /** A timeline's frames: of a card timeline, or the given card's motions of a stack timeline (the editor's preview). */
    static MovieScene capture(OCard source,Show.Def show) throws IOException { return capture(source,null,show); }
    private static MovieScene capture(OCard source,Timeline.Clip selection,Show.Def show) throws IOException {
        OStack original=source.stack;
        if (original.width<1 || original.height<1 || (long)original.width*original.height>FrameAnimation.MAX_PIXELS)
            throw new IOException("The card is too large to render for video.");
        OStack stack=new OStack(null);
        stack.file=original.file;
        stack.path=original.path;
        stack.name=original.name;
        stack.width=original.width;
        stack.height=original.height;
        stack.legacyTextEncoding=original.legacyTextEncoding;
        stack.fontList.addAll(original.fontList);
        stack.styleList.addAll(original.styleList);
        stack.effects=original.effects;
        stack.pixelEffects=original.pixelEffects;
        stack.rsrc=original.rsrc.renderCopy(stack);
        for (OStack used:original.usingStacks) {
            if (used==null || used.rsrc==null) continue;
            OStack resources=new OStack(null);
            resources.file=used.file;
            resources.rsrc=used.rsrc.renderCopy(resources);
            stack.usingStacks.add(resources);
        }

        try {
            OCard card=new OCard(stack);
            readLayer(source,card);
            stack.cardIdList.add(card.id);
            stack.curCard=card;
            Map<OCardBase,HzImage> pictures=new HashMap<>();
            pictures.put(card,snapshotPicture(source));
            OBackground background=source.bg;
            if (background==null && source.bgid>0)
                background=OBackground.getOBackground(original,source,source.bgid,true);
            if (background!=null) {
                OBackground copy=new OBackground(stack);
                readLayer(background,copy);
                stack.bgCacheList.add(copy);
                card.bg=copy;
                card.parent=copy;
                copy.viewCard=card;
                OBackground.applyCardContents(copy,card);
                pictures.put(copy,snapshotPicture(background));
            }
            // The clip can also be an unapplied draft from the animation editor. Only this clip is evaluated.
            card.timelines=selection==null?java.util.List.of():java.util.List.of(selection);
            card.shows=java.util.List.of();
            HzImage colors=source==original.curCard?UiHost.get().snapshotAddColor(original):null;
            return new MovieScene(card,selection,show,original,pictures,colors);
        } catch (IOException e) { throw e; }
        catch (Exception e) { throw new IOException("Cannot prepare the card for video export.",e); }
    }

    private static void readLayer(OCardBase from,OCardBase copy) throws Exception {
        StackXml.Utf8Out bytes=new StackXml.Utf8Out(4096);
        XmlOut out=Platform.get().xmlOut(bytes);
        if (from instanceof OCard card) card.writeXML(out);
        else ((OBackground)from).writeXML(out);
        out.close();
        XmlIn in=XmlText.decodingReader(Platform.get().xmlIn(new ByteArrayInputStream(bytes.toByteArray())));
        try {
            while (in.hasNext() && in.next()!=XmlIn.START_ELEMENT) {}
            if (copy instanceof OCard card) card.readXML(in);
            else ((OBackground)copy).readXML(in);
        } finally { in.close(); }
    }

    private static HzImage snapshotPicture(OCardBase source) throws IOException {
        if (Boolean.FALSE.equals(source.showPict)) return null;
        BufferedImage base=source.pict;
        PCARD pc=PCARD.pc;
        if (pc!=null && pc.stack==source.stack && pc.tool!=null && pc.stack.curCard!=null) {
            if (pc.stack.curCard==source && pc.mainImg!=null) base=pc.mainImg;
            if (pc.stack.curCard.bg==source && pc.bgImg!=null) base=pc.bgImg;
        }
        HzImage picture=picture(source.stack,source.bitmapName,base);
        if (source.layers==null || source.layers.isEmpty()) return picture;
        ArrayList<HzImage> layers=new ArrayList<>();
        for (PaintLayer layer:source.layers) layers.add(layer.visible?picture(source.stack,layer.fileName,layer.image):null);
        // A hidden layer may still supply the clip mask of the layer immediately above it.
        for (int i=1;i<source.layers.size();i++) if (source.layers.get(i).clipToBelow && layers.get(i-1)==null) {
            PaintLayer below=source.layers.get(i-1);
            layers.set(i-1,picture(source.stack,below.fileName,below.image));
        }
        return HzLayers.flatten(picture,source.layers,layers,source.stack.width,source.stack.height);
    }

    private static HzImage picture(OStack stack,String name,BufferedImage ready) throws IOException {
        BufferedImage image=ready;
        if (image==null && name!=null && !name.isEmpty() && stack.file!=null) {
            File file=new File(stack.file.getParentFile(),name);
            image=PictureSaver.pending(file);
            if (image==null && file.isFile()) {
                image=StackProtection.readImage(file);
                if (image==null) image=CardUI.loadImage(file.getPath(),"PICT");
            }
        }
        if (image!=null) {
            int w=image.getWidth(),h=image.getHeight();
            return new HzImage(w,h,image.getRGB(0,0,w,h,null,0,w));
        }
        return name==null?null:HzImages.file(stack,name);
    }

    void render(long elapsedUs,long animationUs,long effectUs,int background,Map<Timeline.Target,HzImage> media,
            BufferedImage output,BooleanSupplier cancelled) {
        render(show,elapsedUs,animationUs,effectUs,background,media,output,cancelled);
    }
    /** A still frame of this (possibly unapplied) timeline at this time, for the Timeline editor's preview. */
    void render(Show.Def timeline,long us,int background,BufferedImage output) {
        render(timeline,us,us,us,background,java.util.Map.of(),output,()->false); // (no movie or GIF players for a still)
    }
    private void render(Show.Def show,long elapsedUs,long animationUs,long effectUs,int background,Map<Timeline.Target,HzImage> media,
            BufferedImage output,BooleanSupplier cancelled) {
        SwingMediaGfx gfx=new SwingMediaGfx(frame,layers);
        Graphics2D g=frame.createGraphics();
        try {
            g.setComposite(java.awt.AlphaComposite.Src);
            g.setColor(new Color(background));
            g.fillRect(0,0,frame.getWidth(),frame.getHeight());
        } finally { g.dispose(); }
        try {
            Runnable paint=()->PixelEffects.paintOffline(cancelled,()->CardRenderer.exportCard(gfx,card,addColor,0xff000000|background,pictures::get));
            if (show!=null) card.stack.animations.renderShowSample(card,show,animationUs,effectUs,media,paint);
            else card.stack.animations.renderSample(card,clip,elapsedUs,animationUs,effectUs,media,paint);
        } finally {
            gfx.dispose();
            for (SwingMediaGfx layer:layers) layer.dispose();
            layers.clear();
        }

        int width=output.getWidth(),height=output.getHeight();
        double scale=Math.min((double)width/frame.getWidth(),(double)height/frame.getHeight());
        int w=Math.max(1,(int)Math.round(frame.getWidth()*scale)),h=Math.max(1,(int)Math.round(frame.getHeight()*scale));
        g=output.createGraphics();
        try {
            g.setColor(new Color(background));
            g.fillRect(0,0,width,height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(frame,(width-w)/2,(height-h)/2,w,h,null);
        } finally { g.dispose(); }
    }
    /** A part shown in the frame: its target and its centre there (card coordinates). */
    record Hit(Timeline.Target target,double x,double y) {}
    /** The topmost button, field or shape shown at this card point in the frame last rendered (as the timeline moved it). */
    Hit partAt(double x,double y) {
        for (OCardBase layer:new OCardBase[]{card,card.bg}) {
            if (layer==null) continue;
            java.util.List<OObject> order=layer.stacking();
            for (int i=order.size()-1;i>=0;i--) {
                OObject part=order.get(i);
                if (!Timeline.Target.supports(part) || part instanceof OPanel) continue;
                AnimationSession.Pose pose=card.stack.animations.samplePose(part,card);
                if (!pose.visible || pose.alpha<=0.01f) continue;
                double lx=pose.transform.inverseX(x,y), ly=pose.transform.inverseY(x,y);
                if (lx<part.left || ly<part.top || lx>=part.left+part.width || ly>=part.top+part.height) continue;
                double cx=part.left+part.width/2.0, cy=part.top+part.height/2.0;
                return new Hit(Timeline.Target.of(part),pose.transform.px(cx,cy),pose.transform.py(cx,cy));
            }
        }
        return null;
    }
    /** The card point under a pixel of an output image of this size (as render scales and centres the frame); it may lie outside the card. */
    java.awt.geom.Point2D.Double cardPoint(double px,double py,int width,int height) {
        double scale=Math.min((double)width/frame.getWidth(),(double)height/frame.getHeight());
        double w=Math.round(frame.getWidth()*scale), h=Math.round(frame.getHeight()*scale);
        double x=(px-(width-w)/2)/scale, y=(py-(height-h)/2)/scale;
        return new java.awt.geom.Point2D.Double(x,y);
    }
    @Override public void close() {
        card.stack.animations.clear();
        HzImages.forget(card.stack);
        for (OStack stack:card.stack.usingStacks) HzImages.forget(stack);
    }
}
