import java.awt.image.BufferedImage;
import java.awt.image.IndexColorModel;
import java.io.File;
import java.io.StringWriter;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import java.util.zip.ZipFile;
import javax.imageio.ImageIO;
import javax.imageio.ImageTypeSpecifier;
import javax.imageio.ImageWriteParam;
import javax.imageio.ImageWriter;
import javax.imageio.metadata.IIOMetadata;
import javax.imageio.metadata.IIOMetadataNode;
import javax.imageio.stream.ImageOutputStream;

/** Self-authored partial-frame GIFs: disposal, transparency, timing, transport, persistence and portable export. */
public class GifAnimationTest {
    static int checks;
    static void check(boolean ok,String message){checks++;if(!ok)throw new AssertionError(message);}
    static IIOMetadataNode child(IIOMetadataNode root,String name){
        for(int i=0;i<root.getLength();i++)if(root.item(i).getNodeName().equals(name))return (IIOMetadataNode)root.item(i);
        IIOMetadataNode n=new IIOMetadataNode(name);root.appendChild(n);return n;
    }
    static void gif(File output,int loops) throws Exception {
        ImageWriter writer=ImageIO.getImageWritersByFormatName("gif").next();
        byte[] r={0,(byte)255,0,0},g={0,0,(byte)255,0},b={0,0,0,(byte)255};
        IndexColorModel palette=new IndexColorModel(8,4,r,g,b,0);
        try(ImageOutputStream out=ImageIO.createImageOutputStream(output)){
            writer.setOutput(out);writer.prepareWriteSequence(null);
            for(int i=0;i<4;i++){
                BufferedImage img=new BufferedImage(i==0?4:1,i==0?2:1,BufferedImage.TYPE_BYTE_INDEXED,palette);
                for(int y=0;y<img.getHeight();y++)for(int x=0;x<img.getWidth();x++)img.getRaster().setSample(x,y,0,i==3?0:i+1);
                ImageWriteParam param=writer.getDefaultWriteParam();IIOMetadata meta=writer.getDefaultImageMetadata(ImageTypeSpecifier.createFromRenderedImage(img),param);
                IIOMetadataNode root=(IIOMetadataNode)meta.getAsTree("javax_imageio_gif_image_1.0");
                IIOMetadataNode control=child(root,"GraphicControlExtension");
                control.setAttribute("disposalMethod",i==1?"restoreToPrevious":i==2?"restoreToBackgroundColor":"doNotDispose");
                control.setAttribute("userInputFlag","FALSE");control.setAttribute("transparentColorFlag","TRUE");control.setAttribute("transparentColorIndex","0");control.setAttribute("delayTime",i==3?"0":Integer.toString(5+2*i));
                IIOMetadataNode desc=child(root,"ImageDescriptor");desc.setAttribute("imageLeftPosition",i==1?"1":i==2?"2":"0");desc.setAttribute("imageTopPosition",i==2?"1":"0");desc.setAttribute("interlaceFlag","FALSE");
                if(i==0&&loops>=0){IIOMetadataNode app=new IIOMetadataNode("ApplicationExtension");app.setAttribute("applicationID","NETSCAPE");app.setAttribute("authenticationCode","2.0");app.setUserObject(new byte[]{1,(byte)loops,(byte)(loops>>8)});child(root,"ApplicationExtensions").appendChild(app);}
                meta.setFromTree("javax_imageio_gif_image_1.0",root);writer.writeToSequence(new javax.imageio.IIOImage(img,null,meta),param);
            }
            writer.endWriteSequence();
        }finally{writer.dispose();}
    }
    static String xml(OButton b) throws Exception {StringWriter s=new StringWriter();XmlOut out=new PlainXmlOut(s);b.writeXML(out);out.close();return s.toString();}
    /** Independently encoded LZW fixture: no ImageIO writer, so interlaced row order is not tested against itself. */
    static void interlaced(File file) throws Exception {
        java.io.ByteArrayOutputStream gif=new java.io.ByteArrayOutputStream();
        gif.write("GIF89a".getBytes(java.nio.charset.StandardCharsets.US_ASCII));
        gif.write(new byte[]{4,0,8,0,(byte)0x81,0,0,0,0,0,(byte)255,0,0,0,(byte)255,0,0,0,(byte)255});
        gif.write(new byte[]{0x21,(byte)0xf9,4,5,5,0,0,0,0x2c,0,0,0,0,4,0,8,0,0x40,2});
        java.io.ByteArrayOutputStream codes=new java.io.ByteArrayOutputStream();int bits=0,n=0;
        for(int row:new int[]{0,4,2,6,1,3,5,7})for(int x=0;x<4;x++)for(int code:new int[]{4,row%3+1}){
            bits|=code<<n;n+=3;if(n>=8){codes.write(bits&255);bits>>>=8;n-=8;}
        }
        bits|=5<<n;n+=3;while(n>0){codes.write(bits&255);bits>>>=8;n-=8;}
        gif.write(codes.size());gif.write(codes.toByteArray());gif.write(0);gif.write(0x3b);Files.write(file.toPath(),gif.toByteArray());
    }
    static void advance(PlayerSim sim,long millis){sim.now+=millis*1_000_000;HZ.stack().animations.tick();}
    public static void main(String[] args) throws Exception {
        Path dir=Files.createTempDirectory("hz-gif-animation");File source=dir.resolve("動く # 100%.gif").toFile();gif(source,1);
        byte[] converted=GifImport.convert(source);FrameAnimation frames=FrameAnimation.read(converted);
        if(args.length==2&&args[0].equals("--fixture")){Files.write(Path.of(args[1]),converted);System.out.println("fixture written");return;}
        check(frames.width==4&&frames.height==2&&frames.ends.length==4&&frames.plays==2,"dimensions and repeat extension");
        check(frames.durationUs==310000,"integer delays; zero delay normalized to 100 ms");
        check(frames.frameAt(49999)==0&&frames.frameAt(50000)==1&&frames.frameAt(120000)==2,"exact frame boundaries");
        check(frames.frame(0).get(1,0)==0xFFFF0000,"first frame red");
        check(frames.frame(1).get(1,0)==0xFF00FF00&&frames.frame(1).get(0,1)==0xFFFF0000,"partial green over red");
        check(frames.frame(2).get(1,0)==0xFFFF0000&&frames.frame(2).get(2,1)==0xFF0000FF,"restore previous");
        check(frames.frame(3).get(2,1)==0&&frames.frame(3).get(0,1)==0xFFFF0000,"restore background to transparent");
        gif(source,-1);check(FrameAnimation.read(GifImport.convert(source)).plays==1,"without extension plays once");
        gif(source,0);check(FrameAnimation.read(GifImport.convert(source)).plays==0,"infinite GIF");gif(source,1);
        File interlace=dir.resolve("interlaced.gif").toFile();interlaced(interlace);FrameAnimation woven=FrameAnimation.read(GifImport.convert(interlace));
        for(int y=0;y<8;y++)check(woven.frame(0).get(1,y)==new int[]{0xffff0000,0xff00ff00,0xff0000ff}[y%3],"independently encoded interlaced row "+y);
        byte[] oversized=converted.clone();java.nio.ByteBuffer header=java.nio.ByteBuffer.wrap(oversized);header.putInt(4,Integer.MAX_VALUE);header.putInt(8,Integer.MAX_VALUE);header.putInt(12,2048);
        boolean tooLarge=false;try{FrameAnimation.read(oversized);}catch(java.io.IOException e){tooLarge=true;}check(tooLarge,"dimension multiplication cannot overflow the pixel limit");
        for(byte[] invalid:new byte[][]{new byte[4],Arrays.copyOf(converted,converted.length-1)}){
            boolean failed=false;try{FrameAnimation.read(invalid);}catch(java.io.IOException e){failed=true;}check(failed,"truncated asset rejected");
        }
        Path folder=dir.resolve("Animation.hzb");NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),folder);
        PlayerSim sim=PlayerSim.open(folder.toString());OStack st=HZ.stack();TTalk.lockErrorDialogs=true;
        CorePlayerTest.msg(sim,"doMenu \"New Card\"");CorePlayerTest.msg(sim,"doMenu \"New Button\"");CorePlayerTest.msg(sim,"choose browse tool");
        OCard card=st.curCard;OButton button=card.btnList.get(0);button.setName("Animated");button.showName=false;button.style=1;
        button.left=30;button.top=40;button.width=40;button.height=20;
        int id=MediaImport.addAnimation(st.rsrc,source,16000);button.media=new ButtonMedia(id,"","stretch","auto",1);
        String before=xml(button);st.changed=false;card.changed=false;
        check(st.animations.frame(button,card).get(1,0)==0xFFFF0000,"autostart first frame");
        advance(sim,60);check(st.animations.frame(button,card).get(1,0)==0xFF00FF00,"real clock advances GIF");
        st.animations.control(button,card,"paused");long paused=st.animations.mediaTime(button,card);advance(sim,1000);
        check(st.animations.mediaTime(button,card)==paused,"pause holds position");
        st.animations.seek(button,card,130000);check(st.animations.frame(button,card).get(2,1)==0xFF0000FF,"seek independent of previous frame");
        st.animations.control(button,card,"playing");advance(sim,500);
        check(st.animations.mediaTime(button,card)==310000&&st.animations.mediaState(button,card).equals("paused")&&st.animations.frame(button,card).get(2,1)==0,"natural end keeps final frame");
        st.animations.control(button,card,"rewind");st.animations.control(button,card,"playing");advance(sim,60);
        OCard other=new OCard(st);other.id=card.id+50000;st.curCard=other;st.animations.tick();advance(sim,5000);st.curCard=card;st.animations.tick();
        check(st.animations.mediaTime(button,card)==60000&&st.animations.frame(button,card).get(1,0)==0xFF00FF00,"card round trip retains paused frame");
        st.animations.duration(button,card,1000000);st.animations.tweenLoc(button,card,150,100);st.animations.tweenOpacity(button,card,.5f);advance(sim,500);
        AnimationSession.Pose pose=st.animations.pose(button,card);check(pose.dx==50&&pose.dy==25&&pose.alpha==.75f,"time-based position and opacity");
        boolean[] absorbed={false};check(HeadlessPointer.partAt(85,70,absorbed)==button&&HeadlessPointer.partAt(35,45,absorbed)!=button,"hit testing follows presentation");
        sim.loop.draw();check(sim.image.getRGB(87,76)!=0xFFFFFFFF,"portable renderer draws moved faded GIF");
        advance(sim,500);check(st.animations.pose(button,card).dx==100,"tween final position held");
        check(before.equals(xml(button))&&!st.changed&&!card.changed,"transport and presentation do not dirty or serialize model values");
        check(AnimationProperties.get(button,"animationloc").equals("150,100")&&TUtil.getProperty("loc",button,null,null).equals("150,100"),"script reads displayed location");
        button.setTopLeft(10,20);check(st.animations.pose(button,card).dx==0&&st.animations.pose(button,card).alpha==.5f,"ordinary location edit clears location override only");
        CorePlayerTest.msg(sim,"set the mediaTime of button \"Animated\" to 60");CorePlayerTest.msg(sim,"set the mediaState of button \"Animated\" to \"paused\"");
        check(st.animations.mediaTime(button,card)==60000,"HyperTalk media property parsing");
        CorePlayerTest.msg(sim,"set the animationDuration of button \"Animated\" to 0");CorePlayerTest.msg(sim,"set the animationLoc of button \"Animated\" to 200,120");
        check(st.animations.pose(button,card).dx==170,"HyperTalk presentation property parsing");
        CorePlayerTest.msg(sim,"set the animationReset of button \"Animated\" to true");
        check(!st.animations.pose(button,card).active(),"explicit reset");

        OButton linked=new OButton(card,card.newPartId());card.btnList.add(linked);card.partsList.add(linked);linked.setVisible(false);
        linked.media=new ButtonMedia(0,MediaFiles.reference(source.getAbsolutePath()).toString(),"contain","click",0);
        OButton missing=new OButton(card,card.newPartId());card.btnList.add(missing);card.partsList.add(missing);missing.setVisible(false);
        missing.media=new ButtonMedia(0,MediaFiles.reference("missing.gif").toString(),"contain","script",-1);
        st.saveXML=XMLwrite.withoutAutosave(st);check(st.saveXML.saveStackNow(),"save media settings");
        byte[] originalXml=Files.readAllBytes(st.file.toPath());File player=Files.createDirectory(dir.resolve("player")).toFile();
        for(String name:WebExport.PLAYER_FILES)Files.writeString(new File(player,name).toPath(),"<html lang=\"en\">test</html>");
        File web=dir.resolve("web").toFile();java.util.List<String> notes=WebExport.export(st,player,web);
        check(notes.stream().anyMatch(n->n.contains("missing.gif")),"broken GIF link reported");
        check(Arrays.equals(originalXml,Files.readAllBytes(st.file.toPath()))&&!linked.media.uri.isEmpty(),"export leaves author stack unchanged");
        File packed=new File(web,WebExport.stackFileName(st));
        try(ZipFile zip=new ZipFile(packed)){String text=new String(zip.getInputStream(zip.getEntry("_stack.xml")).readAllBytes(),java.nio.charset.StandardCharsets.UTF_8);
            check(!text.contains(source.getAbsolutePath())&&!text.contains("missing.gif"),"Web output contains no source paths");check(zip.getEntry(st.rsrc.getFileName1(id,"ANIM"))!=null,"embedded animation packed");}
        Files.delete(source.toPath());
        OStack reopened=new OStack(null);reopened.rsrc=new Rsrc(reopened);HZ.setStack(reopened);check(HeadlessStacks.open(reopened,packed.getPath(),false),"portable exported stack opens");
        OCard saved=reopened.GetCardbyId(card.id);reopened.curCard=saved;OButton again=saved.GetBtnbyId(button.id),linkAgain=saved.GetBtnbyId(linked.id);
        check(again.left==10&&again.top==20&&!reopened.animations.pose(again,saved).active(),"reopen restores editing values and clears presentation");
        check(reopened.animations.frame(again,saved).get(1,0)==0xFFFF0000,"reopen starts animation at beginning");
        check(linkAgain.media.resource!=0&&linkAgain.media.uri.isEmpty()&&reopened.animations.frame(linkAgain,saved)!=null,"linked GIF embedded and decodable after deleting source");
        System.out.println("GifAnimationTest OK "+checks);
    }
}
