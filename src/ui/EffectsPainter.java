import java.awt.Component;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;
import java.util.function.Consumer;
import javax.swing.RepaintManager;

/** Swing layer composition. Real Swing parts continue to receive input and paint their current contents. */
final class EffectsPainter {
    static boolean active(OCard cd) {
        if(cd==null||cd.stack==null)return false; //(a card of a stack closed meanwhile has none: OCardBase.clean)
        return cd.stack.animations.hasTimelinePose(cd)||activeLayer(cd)||activeLayer(cd.bg);
    }
    private static boolean activeLayer(OCardBase owner) {
        if(owner==null)return false;
        if(AnimationSession.effects(owner).active()||owner.pictureEffects.active())return true;
        for(OObject o:owner.stacking())if(AnimationSession.effects(o).active()||AnimationDesktop.opacity(o)<1||o.panel()!=null&&AnimationSession.effects(o.panel()).active())return true;
        return false;
    }
    private static final class Item {
        Component c; OObject object; OCardBase owner; boolean picture;
        Item(Component c,OObject object,OCardBase owner,boolean picture){this.c=c;this.object=object;this.owner=owner;this.picture=picture;}
    }
    static void children(MyPanel pane,Graphics graphics) {
        withoutDoubleBuffering(pane,() -> childrenDirect(pane,graphics));
    }
    private static void childrenDirect(MyPanel pane,Graphics graphics) {
        OCard cd=HZ.stack().curCard;
        Component[] children=pane.getComponents();
        if(cd==null){ //the stack was closed by the script thread since MyPanel asked (active): the views as they are
            for(int i=children.length-1;i>=0;i--)if(children[i].isVisible())paint(new Item(children[i],null,null,false),graphics);
            return;
        }
        List<Item> items=new ArrayList<>();
        // Which part each component shows, looked up once per paint (a card can have a thousand animated shapes).
        java.util.Map<Component,Item> parts=new java.util.IdentityHashMap<>();
        index(parts,cd.bg);index(parts,cd);
        for(int i=children.length-1;i>=0;i--) {
            Component c=children[i];if(!c.isVisible())continue;
            Item item=parts.get(c);
            if(item==null)item=new Item(c,null,null,false);
            items.add(item);
        }
        for(int i=0;i<items.size();i++) {
            Item item=items.get(i);OCardBase owner=item.owner;
            if(owner==null){paint(item,graphics);continue;}
            boolean later=false;
            for(int j=i+1;j<items.size();j++)if(items.get(j).owner==owner){later=true;break;}
            if(AnimationSession.effects(owner).active()) {
                if(later)continue;
                through(pane,graphics,AnimationSession.effects(owner),g -> layer(pane,g,items,owner));
            } else {
                int end=batchEnd(items,i,cd);
                if(end>i){paintBatch(pane,graphics,items,i,end);i=end-1;}
                else i=paintInLayer(pane,graphics,items,i);
            }
        }
    }

    /*
     * Many animated shapes: Java2D's GPU pipelines (Metal, Direct3D, OpenGL) pay ~15-20 µs for every image or shape drawn
     * with its own rotation, scale or opacity (a state change per draw), so a card of a thousand fading particles took
     * 15-20 ms a frame on a fast Mac. Drawn in software into one image and put on the screen with one blit they take ~2 ms.
     * SRC_OVER onto a transparent premultiplied layer and then onto the card gives the same pixels as drawing each directly.
     */
    /** Rotated, scaled or faded shapes in a run before it is drawn as one layer (tests set it to compare with and without). */
    static int batchMin=12;
    private static BufferedImage batchImage;
    /** Lets the layer image go when no animation is running. */
    static void releaseBatch(){batchImage=null;}
    /** The end of a run of shapes from index (same owner, no group effect) worth one software layer, or index for none. */
    private static int batchEnd(List<Item> items,int index,OCard cd) {
        OStack st=cd.stack;
        if(st==null||!st.animations.hasTimelinePose(cd))return index;
        Item first=items.get(index);
        int end=index,costly=0;
        while(end<items.size()) {
            Item item=items.get(end);
            if(item.owner!=first.owner||item.picture||!(item.object instanceof OShape))break;
            OPanel panel=item.object.panel();
            if(panel!=null&&(AnimationSession.effects(panel).active()||AnimationDesktop.localOpacity(panel)<1))break;
            AnimationSession.Pose pose=st.animations.pose(item.object,cd);
            if(!pose.transform.translatedOnly()||pose.alpha<1)costly++;
            end++;
        }
        return costly>=batchMin?end:index;
    }
    private static void paintBatch(MyPanel pane,Graphics g,List<Item> items,int from,int to) {
        OCard cd=HZ.stack().curCard;
        Rectangle ink=null;
        for(int k=from;k<to;k++) {
            Item item=items.get(k);
            Rectangle r=item.c.getBounds();
            if(AnimationSession.effects(item.object).active()){int pad=(int)Math.ceil(AnimationSession.effects(item.object).padding()*Host.get().scale());r.grow(pad,pad);}
            r=AnimationDesktop.drawingTransform(item.object,cd).createTransformedShape(r).getBounds();
            r.grow(1,1);
            ink=ink==null?r:ink.union(r);
        }
        Rectangle clip=g.getClipBounds();
        Rectangle bounds=ink.intersection(clip==null?new Rectangle(0,0,pane.getWidth(),pane.getHeight()):clip);
        if(bounds.isEmpty())return;
        double density=g instanceof Graphics2D g2?Math.max(1,Math.abs(g2.getTransform().getScaleX())):1;
        int iw=(int)Math.ceil(bounds.width*density),ih=(int)Math.ceil(bounds.height*density);
        if((long)iw*ih>16_000_000){for(int k=from;k<to;k++)paintInLayer(pane,g,items,k);return;}
        BufferedImage image=batchImage;
        if(image==null||image.getWidth()<iw||image.getHeight()<ih) {
            image=batchImage=new BufferedImage(Math.max(iw,image==null?0:image.getWidth()),Math.max(ih,image==null?0:image.getHeight()),BufferedImage.TYPE_INT_ARGB_PRE);
        }
        Graphics2D local=image.createGraphics();
        try {
            local.setComposite(java.awt.AlphaComposite.Clear);local.fillRect(0,0,iw,ih);local.setComposite(java.awt.AlphaComposite.SrcOver);
            local.clipRect(0,0,iw,ih);local.scale(density,density);local.translate(-bounds.x,-bounds.y);
            for(int k=from;k<to;k++)paintInLayer(pane,local,items,k);
        } finally { local.dispose(); }
        g.drawImage(image,bounds.x,bounds.y,bounds.x+bounds.width,bounds.y+bounds.height,0,0,iw,ih,null);
    }
    private static void layer(MyPanel pane,Graphics g,List<Item> items,OCardBase owner) {
        for(int i=0;i<items.size();i++)if(items.get(i).owner==owner)i=paintInLayer(pane,g,items,i);
    }
    private static int paintInLayer(MyPanel pane,Graphics g,List<Item> items,int index) {
        Item item=items.get(index);
        OPanel panel=item.object==null?null:item.object.panel();
        float opacity=panel==null?1:AnimationDesktop.localOpacity(panel);
        if(panel!=null&&(AnimationSession.effects(panel).active() || opacity<1)) {
            int end=index+1;
            while(end<items.size()&&items.get(end).object!=null&&items.get(end).object.panel()==panel)end++;
            final int last=end;
            Rectangle bounds=null;
            for(int j=index;j<last;j++){
                Rectangle r=items.get(j).c.getBounds();OObject object=items.get(j).object;
                if(AnimationSession.effects(object).active()){int pad=(int)Math.ceil(AnimationSession.effects(object).padding()*Host.get().scale());r.grow(pad,pad);}
                r=AnimationDesktop.drawingTransform(object,HZ.stack().curCard).createTransformedShape(r).getBounds();
                bounds=bounds==null?r:bounds.union(r);
            }
            through(pane,g,AnimationSession.effects(panel),bounds,opacity,pg -> {
                for(int j=index;j<last;j++)individual(pane,pg,items.get(j));
            });
            return end-1;
        }
        individual(pane,g,item);return index;
    }

    private static void individual(MyPanel pane,Graphics g,Item item) {
        VisualEffects fx=item.picture?item.owner.pictureEffects:item.object==null?VisualEffects.NONE:AnimationSession.effects(item.object);
        if (item.object == null) {
            through(pane,g,fx,item.picture?null:item.c.getBounds(),pg -> paint(item,pg));
            return;
        }
        // Faded out by a timeline: nothing to show, its effects included, as the export and the browser leave it out
        // (CardRenderer.part). Not skipped, each such part with effects cost a picture, its effects and a transformed draw of
        // nothing every frame: a music video's hundreds of lyric characters waiting at opacity 0 took the frame rate down
        // whenever the card's own effects made the parts paint into a software layer (MUSIC-VIDEO-SAMPLE-SPEC-ja.md 段階 5).
        if (AnimationDesktop.localOpacity(item.object) <= 0) return;
        Graphics2D transformed = (Graphics2D)g.create();
        try {
            transformed.transform(AnimationDesktop.drawingTransform(item.object,HZ.stack().curCard));
            through(pane,transformed,fx,item.c.getBounds(),pg -> paint(item,pg));
        } finally { transformed.dispose(); }
    }
    private static void paint(Item item,Graphics g) {
        Component c=item.c;
        float alpha=item.object==null?1:AnimationDesktop.localOpacity(item.object);
        if(alpha<=0)return;
        if(alpha<1){
            if(c.getWidth()<1||c.getHeight()<1)return;
            // A shape's picture is kept between frames: a fading shape is then one blit of an image already on the GPU
            // (or a small one in paintBatch's software layer).
            BufferedImage image;int x=c.getX(),y=c.getY();
            if(c instanceof OShape.ShapeView view){
                image=view.picture();
                if(image==null)return;
                x+=view.pictureX;y+=view.pictureY;
            }else{
                image=new BufferedImage(c.getWidth(),c.getHeight(),BufferedImage.TYPE_INT_ARGB);
                Graphics2D cg=image.createGraphics();try{c.paint(cg);}finally{cg.dispose();}
            }
            Graphics2D faded=(Graphics2D)g.create();
            try{faded.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER,alpha));faded.drawImage(image,x,y,null);}finally{faded.dispose();}
            return;
        }
        Graphics local=g.create(c.getX(),c.getY(),c.getWidth(),c.getHeight());
        try{c.paint(local);}finally{local.dispose();}
    }
    /** An effects picture made dw × dh (larger) with bilinear sampling, colours weighted by alpha as premultiplied pixels are */
    static BufferedImage enlarged(BufferedImage small,int dw,int dh) {
        int sw=small.getWidth(),sh=small.getHeight();
        if(sw<=0||sh<=0||sw==dw&&sh==dh)return small;
        int[] in=small.getType()==BufferedImage.TYPE_INT_ARGB?((java.awt.image.DataBufferInt)small.getRaster().getDataBuffer()).getData():small.getRGB(0,0,sw,sh,null,0,sw);
        BufferedImage big=new BufferedImage(dw,dh,BufferedImage.TYPE_INT_ARGB);
        enlarge(in,sw,sh,((java.awt.image.DataBufferInt)big.getRaster().getDataBuffer()).getData(),dw,dh);
        return big;
    }
    /** in (sw × sh ARGB) into out (dw × dh): each pixel from the four nearest, weights in 128ths a side; rows over all cores */
    static void enlarge(int[] in,int sw,int sh,int[] out,int dw,int dh) {
        int[] x0=new int[dw],x1=new int[dw],fx=new int[dw];
        for(int x=0;x<dw;x++){
            double s=Math.max(0,Math.min(sw-1,(x+.5)*sw/dw-.5));
            x0[x]=(int)s;x1[x]=Math.min(x0[x]+1,sw-1);fx[x]=(int)Math.round((s-x0[x])*128);
        }
        Platform.get().rows(dh,Math.max(1,65536/Math.max(1,dw)),(from,to)->{
            for(int y=from;y<to;y++){
                double s=Math.max(0,Math.min(sh-1,(y+.5)*sh/dh-.5));
                int y0=(int)s,fy=(int)Math.round((s-y0)*128),r0=y0*sw,r1=Math.min(y0+1,sh-1)*sw,at=y*dw;
                for(int x=0;x<dw;x++){
                    int c00=in[r0+x0[x]],c01=in[r0+x1[x]],c10=in[r1+x0[x]],c11=in[r1+x1[x]];
                    if(c00==c01&&c00==c10&&c00==c11){out[at+x]=c00;continue;}
                    int b=fx[x],a=128-b;
                    // (alpha × weight: at most 255 × 16384 a pixel, so the colour sums stay under 2^31)
                    int w00=(c00>>>24)*a*(128-fy),w01=(c01>>>24)*b*(128-fy),w10=(c10>>>24)*a*fy,w11=(c11>>>24)*b*fy;
                    int all=w00+w01+w10+w11;
                    if(all==0){out[at+x]=0;continue;}
                    int half=all>>1;
                    int red=(w00*((c00>>16)&255)+w01*((c01>>16)&255)+w10*((c10>>16)&255)+w11*((c11>>16)&255)+half)/all;
                    int green=(w00*((c00>>8)&255)+w01*((c01>>8)&255)+w10*((c10>>8)&255)+w11*((c11>>8)&255)+half)/all;
                    int blue=(w00*(c00&255)+w01*(c01&255)+w10*(c10&255)+w11*(c11&255)+half)/all;
                    out[at+x]=((all+8192)>>14)<<24|red<<16|green<<8|blue;
                }
            }
        });
    }
    static void through(MyPanel pane,Graphics g,VisualEffects fx,Consumer<Graphics> painter) {
        through(pane,g,fx,null,painter);
    }
    private static void through(MyPanel pane,Graphics g,VisualEffects fx,Rectangle ink,Consumer<Graphics> painter) {
        through(pane,g,fx,ink,1,painter);
    }
    private static void through(MyPanel pane,Graphics g,VisualEffects fx,Rectangle ink,float opacity,Consumer<Graphics> painter) {
        if(opacity<=0)return;
        if(!fx.active()&&opacity==1){painter.accept(g);return;}
        Rectangle bounds=ink==null?new Rectangle(0,0,pane.getWidth(),pane.getHeight()):new Rectangle(ink);
        if(ink!=null){int pad=(int)Math.ceil(fx.padding()*Host.get().scale());bounds.grow(pad,pad);}
        int w=bounds.width,h=bounds.height;if(w<=0||h<=0)return;
        double density=g instanceof Graphics2D?Math.max(1,Math.abs(((Graphics2D)g).getTransform().getScaleX())):1;
        // (a pixel filter works on card pixels; so do blurred effects: they have nothing finer to show, and at the card's own
        // size they cost a quarter of a Retina picture's, the same as the export and the browser work them out)
        double device=density;
        boolean cardPixels=fx.pixelScript() || fx.softens() && density*Host.get().scale()>1;
        if (cardPixels) density=1/Host.get().scale();
        int iw=(int)Math.ceil(w*density),ih=(int)Math.ceil(h*density);
        if((long)iw*ih>16_000_000){density=1;iw=w;ih=h;}
        if((long)iw*ih>16_000_000){painter.accept(g);return;}
        BufferedImage image=new BufferedImage(iw,ih,BufferedImage.TYPE_INT_ARGB);
        Graphics2D local=image.createGraphics();local.scale(density,density);local.translate(-bounds.x,-bounds.y);
        try{withoutDoubleBuffering(pane,() -> painter.accept(local));}finally{local.dispose();}
        Graphics2D group=(Graphics2D)g.create();
        try {
            if(opacity<1)group.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER,opacity));
            BufferedImage done=fx.apply(image,Host.get().scale()*density,HZ.stack().curCard);
            if(cardPixels&&!fx.pixelScript()){
                // (smoothly up to the screen's pixels here: Java2D's own bilinear scaling of a picture this size takes
                // longer in software than the effects did)
                int dw=(int)Math.ceil(w*device),dh=(int)Math.ceil(h*device);
                if((long)dw*dh<=16_000_000)done=enlarged(done,dw,dh);
                else group.setRenderingHint(java.awt.RenderingHints.KEY_INTERPOLATION,java.awt.RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            }
            group.drawImage(done,bounds.x,bounds.y,w,h,null);
        } finally { group.dispose(); }
    }

    /** Child paint() normally reuses RepaintManager's current screen buffer. Here its origin belongs to
     * an isolated layer (or to our manual child traversal), so reusing it leaks ink at the screen origin
     * and can overwrite siblings. Suppress nested buffering only for this paint; preserve the caller's state. */
    private static void withoutDoubleBuffering(MyPanel pane,Runnable painter) {
        RepaintManager manager=RepaintManager.currentManager(pane);
        boolean buffered=manager.isDoubleBufferingEnabled();
        if(buffered)manager.setDoubleBufferingEnabled(false);
        try{painter.run();}finally{if(buffered)manager.setDoubleBufferingEnabled(true);}
    }

    /** The components of the owner's parts (the card's go over the background's when both claim one, as before). */
    private static void index(java.util.Map<Component,Item> parts,OCardBase owner) {
        if(owner==null)return;
        if(owner.label!=null)parts.put(owner.label,new Item(owner.label,null,owner,true));
        for(OObject o:owner.stacking()) {
            if(o instanceof OShape s) put(parts,s.view,o,owner);
            else if(o instanceof OField f) {put(parts,f.fld,o,owner);put(parts,f.scrollPane,o,owner);}
            else if(o instanceof OButton b) {put(parts,b.btn,o,owner);put(parts,b.chkbox,o,owner);put(parts,b.radio,o,owner);put(parts,b.popup,o,owner);put(parts,b.popupNameLabel,o,owner);}
        }
    }
    private static void put(java.util.Map<Component,Item> parts,Component c,OObject o,OCardBase owner) {
        // Within an owner the first part in stacking order claims a component; the card's parts go over the background's.
        if(c!=null&&(!parts.containsKey(c)||parts.get(c).owner!=owner))parts.put(c,new Item(c,o,owner,false));
    }
}
