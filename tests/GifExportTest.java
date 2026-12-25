import java.awt.Color;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.CancellationException;
import javax.imageio.ImageIO;
import javax.imageio.ImageReader;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageInputStream;

/** Animated GIF export: the encoder (LZW, palettes, merged frames, clearing, long holds, loop count) read back through
 *  ImageIO with a compositing viewer, and a card animation exported with a transparent background. */
public class GifExportTest {
    private static void check(boolean ok,String message) {
        if (!ok) throw new AssertionError(message);
    }

    /** What a browser shows: each frame composited by its disposal, with its delay (1/100 s). */
    record Shown(int[] argb,int delay) {}
    record Gif(List<Shown> frames,int width,int height,Integer loops) {}

    static Gif read(byte[] bytes) throws Exception {
        try (ImageInputStream in=ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))) {
            ImageReader reader=ImageIO.getImageReadersByFormatName("gif").next();
            reader.setInput(in,false);
            int count=reader.getNumImages(true);
            IIOMetadataNode screen=(IIOMetadataNode)reader.getStreamMetadata().getAsTree("javax_imageio_gif_stream_1.0");
            IIOMetadataNode descriptor=(IIOMetadataNode)screen.getElementsByTagName("LogicalScreenDescriptor").item(0);
            int width=Integer.parseInt(descriptor.getAttribute("logicalScreenWidth"));
            int height=Integer.parseInt(descriptor.getAttribute("logicalScreenHeight"));
            int[] canvas=new int[width*height];
            List<Shown> frames=new ArrayList<>();
            Integer loops=null;
            for (int i=0;i<count;i++) {
                BufferedImage image=reader.read(i);
                IIOMetadataNode tree=(IIOMetadataNode)reader.getImageMetadata(i).getAsTree("javax_imageio_gif_image_1.0");
                IIOMetadataNode place=(IIOMetadataNode)tree.getElementsByTagName("ImageDescriptor").item(0);
                IIOMetadataNode control=(IIOMetadataNode)tree.getElementsByTagName("GraphicControlExtension").item(0);
                var apps=tree.getElementsByTagName("ApplicationExtension");
                for (int a=0;a<apps.getLength();a++) {
                    IIOMetadataNode app=(IIOMetadataNode)apps.item(a);
                    if (app.getAttribute("applicationID").equals("NETSCAPE")) {
                        byte[] data=(byte[])app.getUserObject();
                        loops=(data[1]&255)|(data[2]&255)<<8;
                    }
                }
                int x=Integer.parseInt(place.getAttribute("imageLeftPosition")), y=Integer.parseInt(place.getAttribute("imageTopPosition"));
                for (int row=0;row<image.getHeight();row++)
                    for (int col=0;col<image.getWidth();col++) {
                        int argb=image.getRGB(col,row);
                        if (argb>>>24!=0) canvas[(y+row)*width+x+col]=argb;
                    }
                frames.add(new Shown(canvas.clone(),Integer.parseInt(control.getAttribute("delayTime"))));
                if (control.getAttribute("disposalMethod").equals("restoreToBackgroundColor"))
                    for (int row=0;row<image.getHeight();row++)
                        java.util.Arrays.fill(canvas,(y+row)*width+x,(y+row)*width+x+image.getWidth(),0);
            }
            return new Gif(frames,width,height,loops);
        }
    }

    private static int[] fill(int w,int h,int argb) {
        int[] pixels=new int[w*h];
        java.util.Arrays.fill(pixels,argb);
        return pixels;
    }

    private static void encoder() throws Exception {
        int w=40, h=30;
        ByteArrayOutputStream bytes=new ByteArrayOutputStream();
        GifWriter gif=new GifWriter(bytes,w,h,3);
        int[] a=fill(w,h,0xffffffff);
        for (int i=0;i<10;i++) a[5*w+i]=0xffff0000;
        gif.frame(a,0);
        gif.frame(a.clone(),50_000);          // identical: merged into the first frame's delay
        int[] b=a.clone();
        b[20*w+30]=0xff0000ff;
        gif.frame(b,100_000);                 // one changed pixel
        int[] c=new int[w*h];                 // gradient: 1200 colours → median cut
        for (int y=0;y<h;y++) for (int x=0;x<w;x++) c[y*w+x]=0xff000000|(x*6)<<16|(y*8)<<8|((x+y)*3);
        gif.frame(c,200_000);
        int[] d=c.clone();
        for (int i=0;i<w*10;i++) d[i]=0;      // the top turns transparent: the frame before is cleared
        gif.frame(d,333_333);
        int[] e=fill(w,h,0xff00ff00);
        gif.frame(e,400_000);
        gif.finish(1_000_400_000);            // a 1000 s hold: more than one GIF delay
        Gif read=read(bytes.toByteArray());
        check(read.width==w && read.height==h,"logical screen size");
        check(read.loops!=null && read.loops==2,"3 plays = 2 repeats in the NETSCAPE extension: "+read.loops);
        List<Shown> f=read.frames;
        check(f.size()==6,"merged frames and the long hold's filler frames: "+f.size());
        check(f.get(0).delay==10 && f.get(1).delay==10 && f.get(2).delay==13 && f.get(3).delay==7,"delays in 1/100 s from frame times");
        check(f.get(4).delay==65535 && f.get(4).delay+f.get(5).delay==100_000,"the last hold adds up across filler frames");
        check(java.util.Arrays.equals(f.get(0).argb,a) && java.util.Arrays.equals(f.get(1).argb,b),"exact colours (palette ≤255)");
        int worst=0;
        for (int i=0;i<w*h;i++)
            for (int s=0;s<=16;s+=8) worst=Math.max(worst,Math.abs((f.get(2).argb[i]>>s&255)-(c[i]>>s&255)));
        check(worst<=24,"median-cut gradient stays close: "+worst);
        for (int i=0;i<w*10;i++) check(f.get(3).argb[i]==0,"cleared to transparent where the frame is clear");
        check(f.get(3).argb[w*20]>>>24==255 && f.get(3).argb[w*h-1]>>>24==255,"rest of the cleared frame redrawn");
        for (int k=4;k<6;k++) check(java.util.Arrays.equals(f.get(k).argb,e),"hold frames keep the picture");

        // Play once: no NETSCAPE extension. Forever: 0.
        ByteArrayOutputStream once=new ByteArrayOutputStream(), forever=new ByteArrayOutputStream();
        GifWriter one=new GifWriter(once,4,4,1); one.frame(fill(4,4,0xff123456),0); one.finish(100_000);
        GifWriter loop=new GifWriter(forever,4,4,0); loop.frame(fill(4,4,0xff123456),0); loop.finish(100_000);
        check(read(once.toByteArray()).loops==null,"played once: no loop extension");
        check(read(forever.toByteArray()).loops==0,"loop forever: 0");

        // LZW: long noisy data past the 4096-code table reset, against ImageIO's decoder.
        int big=300;
        int[] noise=new int[big*big];
        java.util.Random random=new java.util.Random(7);
        int[] colors=new int[200];
        for (int i=0;i<colors.length;i++) colors[i]=0xff000000|random.nextInt(0xffffff);
        for (int i=0;i<noise.length;i++) noise[i]=colors[random.nextInt(colors.length)];
        ByteArrayOutputStream noisy=new ByteArrayOutputStream();
        GifWriter n=new GifWriter(noisy,big,big,0); n.frame(noise,0); n.finish(100_000);
        check(java.util.Arrays.equals(read(noisy.toByteArray()).frames.get(0).argb,noise),"LZW round trip across table resets");

        // FFmpeg's GIF decoder agrees on the frame count and the transparent pixels, when FFmpeg is here.
        try {
            Path file=Files.createTempFile("gif-export",".gif");
            Files.write(file,bytes.toByteArray());
            byte[] rgba=ButtonVideoTools.capture(List.of(ButtonVideoTools.tool("ffmpeg"),"-v","error","-nostdin","-i",file.toString(),
                "-vsync","passthrough","-pix_fmt","rgba","-f","rawvideo","pipe:1"),16*1024*1024);
            Files.deleteIfExists(file);
            int frame=w*h*4;
            check(rgba.length>=frame*5,"ffmpeg decodes the frames: "+rgba.length/frame);
            check((rgba[frame*3+3]&255)==0 && (rgba[frame*3+w*20*4+3]&255)==255,"ffmpeg sees the cleared top as transparent");
        } catch (java.io.IOException noFfmpeg) {
            TestSkip.part("FFmpeg does not decode the GIF here ("+noFfmpeg.getMessage()+")");
        }
    }

    public static void main(String[] args) throws Exception {
        encoder();

        Path folder=Files.createTempDirectory("gif-export");
        Path hzb=folder.resolve("Original.hzb");
        NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),hzb);
        PlayerSim.open(hzb.toString());
        OStack stack=HZ.stack();
        OCard source=stack.curCard;
        source.btnList.clear();source.fldList.clear();source.partsList.clear();
        source.bitmapName="";
        source.bg.showPict=false;
        source.bg.btnList.clear();source.bg.fldList.clear();source.bg.partsList.clear();
        stack.width=96;stack.height=64;
        OButton actor=new OButton(source,source.newPartId());
        actor.name="Actor"; actor.left=4; actor.top=20; actor.width=16; actor.height=16;
        actor.style=2; actor.showName=false; actor.bgColor=new Color(0x197870);
        source.btnList.add(actor); source.partsList.add(actor);
        var track=TimelineTest.track(actor,Timeline.Property.POSITION,TimelineTest.key(0,12,28),TimelineTest.key(1000,84,28));
        var clip=new Timeline.Clip("Scene",1000,0,1,Timeline.Trigger.SCRIPT,null,List.of(track),null,List.of());
        source.timelines=List.of(clip);

        Path target=folder.resolve("scene.gif");
        var options=new MovieExport.GifOptions(96,64,10,0,1000,0xffffff,0,true);
        try (MovieScene scene=MovieScene.capture(source,clip)) {
            MovieExport.writeGif(scene,options,target,false,new MovieExport.Job(),p->{});
        }
        Gif gif=read(Files.readAllBytes(target));
        check(gif.width==96 && gif.height==64 && gif.loops==0,"card GIF size and endless loop");
        check(gif.frames.size()==10,"one frame per 1/10 s: "+gif.frames.size());
        int total=0;
        for (Shown s:gif.frames) total+=s.delay;
        check(total==100,"delays add up to the range: "+total);
        int[] first=gif.frames.get(0).argb, last=gif.frames.get(9).argb;
        check(first[2*96+2]==0,"white card background is transparent");
        check(first[28*96+12]==0xff197870,"the actor at its first place: "+Integer.toHexString(first[28*96+12]));
        check(first[28*96+76]==0 && (last[28*96+76]&0xffffff)==0x197870 && last[28*96+12]==0,"the actor moved and its old place cleared");

        Path cancelled=folder.resolve("cancelled.gif");
        Files.writeString(cancelled,"original destination");
        var job=new MovieExport.Job();
        try (MovieScene scene=MovieScene.capture(source,clip)) {
            MovieExport.writeGif(scene,options,cancelled,true,job,p->{if (p>=25) job.cancel();});
            throw new AssertionError("cancel did not abort");
        } catch (CancellationException expected) {}
        check(Files.readString(cancelled).equals("original destination"),"cancellation left the previous file intact");
        try (var files=Files.list(folder)) {
            check(files.noneMatch(p->p.getFileName().toString().startsWith(".hyperzebra-movie-")),"temporary output cleaned up");
        }
        System.out.println("GifExportTest OK");
        System.exit(0);
    }
}
