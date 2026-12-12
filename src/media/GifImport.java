import java.awt.AlphaComposite;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.io.DataOutputStream;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.stream.ImageInputStream;
import org.w3c.dom.Node;

/** Desktop GIF normalization. Preserve the original, but play the same composited frames on JVM and Wasm. */
final class GifImport {
    /**
     * Frames drawn elsewhere (Aseprite, sprite sheets, WebP animations; ENGINE-ASSETS-SPEC-ja.md §5.1) as an animation
     * resource: a GIF made of them kept as the original (its alpha one bit), the frames themselves as PNG (alpha kept).
     * @param plays 0 = forever
     */
    static byte[] fromFrames(java.util.List<int[]> frames,int w,int h,java.util.List<Integer> delaysMs,int plays) throws IOException {
        if(frames.isEmpty()||w<1||h<1||frames.size()>FrameAnimation.MAX_FRAMES||(long)w*h*frames.size()>FrameAnimation.MAX_PIXELS)
            throw new IOException("The animation exceeds 2048 frames or 16 million total frame pixels");
        ByteArrayOutputStream gif=new ByteArrayOutputStream();
        GifWriter writer=new GifWriter(gif,w,h,plays);
        long us=0;
        java.util.List<Integer> delays=new java.util.ArrayList<>();
        for(int i=0;i<frames.size();i++){
            int d=delaysMs.get(i)<=0?100:Math.max(20,delaysMs.get(i));
            delays.add(d);
            writer.frame(frames.get(i),us);
            us+=d*1000L;
        }
        writer.finish(us);
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
        out.writeInt(FrameAnimation.MAGIC);out.writeInt(w);out.writeInt(h);out.writeInt(frames.size());out.writeInt(plays);
        byte[] original=gif.toByteArray();out.writeInt(original.length);out.write(original);
        BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
        for(int i=0;i<frames.size();i++){
            img.setRGB(0,0,w,h,frames.get(i),0,w);
            ByteArrayOutputStream png=new ByteArrayOutputStream();ImageIO.write(img,"png",png);
            out.writeInt(delays.get(i));out.writeInt(png.size());out.write(png.toByteArray());
            if(bytes.size()>FrameAnimation.MAX_BYTES)throw new IOException("The animation exceeds 64 MB");
        }
        out.flush();return bytes.toByteArray();
    }

    static byte[] convert(File file) throws IOException {
        if(!file.isFile()||file.length()>32*1024*1024)throw new IOException("GIF source exceeds 32 MB or is missing");
        try(ImageInputStream stream=ImageIO.createImageInputStream(file)) {
            if(stream==null)throw new IOException("Cannot read GIF");
            ImageReader reader=ImageIO.getImageReadersByFormatName("gif").next();
            try {
                reader.setInput(stream,false,false);
                Node sm=reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
                Node screen=find(sm,"LogicalScreenDescriptor");
                int w=number(screen,"logicalScreenWidth",0),h=number(screen,"logicalScreenHeight",0);
                int count=reader.getNumImages(true);
                if(w<1||h<1||count<1||count>FrameAnimation.MAX_FRAMES||(long)w*h*count>FrameAnimation.MAX_PIXELS)
                    throw new IOException("GIF exceeds 2048 frames or 16 million total frame pixels");
                BufferedImage canvas=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
                ArrayList<byte[]> frames=new ArrayList<>();ArrayList<Integer> delays=new ArrayList<>();int plays=1;
                long totalBytes=24+file.length();
                for(int i=0;i<count;i++) {
                    Node meta=reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                    Node desc=find(meta,"ImageDescriptor"),control=find(meta,"GraphicControlExtension");
                    int x=number(desc,"imageLeftPosition",0),y=number(desc,"imageTopPosition",0);
                    int fw=number(desc,"imageWidth",0),fh=number(desc,"imageHeight",0);
                    if(x<0||y<0||fw<1||fh<1||(long)x+fw>w||(long)y+fh>h)throw new IOException("GIF frame is outside its canvas");
                    Node apps=find(meta,"ApplicationExtensions");
                    if(apps!=null)for(Node app=apps.getFirstChild();app!=null;app=app.getNextSibling()) {
                        String id=attribute(app,"applicationID","");
                        if((id.equals("NETSCAPE")||id.equals("ANIMEXTS"))&&app instanceof javax.imageio.metadata.IIOMetadataNode) {
                            Object raw=((javax.imageio.metadata.IIOMetadataNode)app).getUserObject();
                            if(raw instanceof byte[] b&&b.length>=3&&b[0]==1){int loops=(b[1]&255)|((b[2]&255)<<8);plays=loops==0?0:loops+1;}
                        }
                    }
                    String disposal=attribute(control,"disposalMethod","none");
                    if(i==0&&!attribute(control,"transparentColorFlag","FALSE").equalsIgnoreCase("TRUE")) {
                        Node table=find(sm,"GlobalColorTable");int index=number(table,"backgroundColorIndex",0),background=0;
                        if(table!=null)for(Node c=table.getFirstChild();c!=null;c=c.getNextSibling())if(number(c,"index",-1)==index)
                            background=0xFF000000|number(c,"red",0)<<16|number(c,"green",0)<<8|number(c,"blue",0);
                        Graphics2D initial=canvas.createGraphics();try{initial.setColor(new java.awt.Color(background,true));initial.fillRect(0,0,w,h);}finally{initial.dispose();}
                    }
                    int[] before=disposal.equals("restoreToPrevious")?canvas.getRGB(0,0,w,h,null,0,w):null;
                    Graphics2D g=canvas.createGraphics();
                    try{g.drawImage(reader.read(i),x,y,null);}finally{g.dispose();}
                    ByteArrayOutputStream png=new ByteArrayOutputStream();
                    ImageIO.write(canvas,"png",png);totalBytes+=8+png.size();
                    if(totalBytes>FrameAnimation.MAX_BYTES)throw new IOException("Converted GIF exceeds 64 MB");
                    frames.add(png.toByteArray());
                    delays.add(Math.max(20,number(control,"delayTime",0)==0?100:number(control,"delayTime",0)*10));
                    if(before!=null)canvas.setRGB(0,0,w,h,before,0,w);
                    else if(disposal.equals("restoreToBackgroundColor")) {
                        // Transparent GIFs restore to transparent; opaque GIFs restore the logical screen background.
                        Graphics2D clear=canvas.createGraphics();
                        try {
                            clear.setComposite(AlphaComposite.Src);
                            int background=0;
                            if(!attribute(control,"transparentColorFlag","FALSE").equalsIgnoreCase("TRUE")) {
                                Node table=find(sm,"GlobalColorTable");int index=number(table,"backgroundColorIndex",0);
                                if(table!=null)for(Node c=table.getFirstChild();c!=null;c=c.getNextSibling())if(number(c,"index",-1)==index)
                                    background=0xFF000000|number(c,"red",0)<<16|number(c,"green",0)<<8|number(c,"blue",0);
                            }
                            clear.setColor(new java.awt.Color(background,true));clear.fillRect(x,y,fw,fh);
                        }finally{clear.dispose();}
                    }
                }
                ByteArrayOutputStream bytes=new ByteArrayOutputStream();DataOutputStream out=new DataOutputStream(bytes);
                out.writeInt(FrameAnimation.MAGIC);out.writeInt(w);out.writeInt(h);out.writeInt(count);out.writeInt(plays);
                byte[] original=Files.readAllBytes(file.toPath());out.writeInt(original.length);out.write(original);
                for(int i=0;i<count;i++){out.writeInt(delays.get(i));out.writeInt(frames.get(i).length);out.write(frames.get(i));
                    if(bytes.size()>FrameAnimation.MAX_BYTES)throw new IOException("Converted GIF exceeds 64 MB");}
                out.flush();return bytes.toByteArray();
            }finally{reader.dispose();}
        } catch(IllegalArgumentException e){throw new IOException("Invalid GIF",e);}
    }
    private static Node find(Node n,String name){if(n==null)return null;if(n.getNodeName().equals(name))return n;for(Node c=n.getFirstChild();c!=null;c=c.getNextSibling()){Node r=find(c,name);if(r!=null)return r;}return null;}
    private static String attribute(Node n,String name,String fallback){Node a=n==null||n.getAttributes()==null?null:n.getAttributes().getNamedItem(name);return a==null?fallback:a.getNodeValue();}
    private static int number(Node n,String name,int fallback){try{return Integer.parseInt(attribute(n,name,""));}catch(NumberFormatException e){return fallback;}}
}
