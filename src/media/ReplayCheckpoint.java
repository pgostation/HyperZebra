import java.awt.Color;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.*;
import java.nio.charset.StandardCharsets;
import java.nio.file.*;
import java.util.TreeSet;
import javax.imageio.ImageIO;

/** The stack XML and runtime state go into the take, rather than through the stack's autosave. */
final class ReplayCheckpoint {
    private BufferedImage lastOverlay;
    private long lastRevision;
    private byte[] overlayPng;

    byte[] capture(OStack stack) throws IOException {
        var bytes=new ByteArrayOutputStream();
        try (var out=new DataOutputStream(bytes)) {
            MemoryData globals=TTalk.globalData;
            out.writeInt(globals.nameList.size());
            for (int i=0;i<globals.nameList.size();i++) {
                String name=globals.nameList.get(i);
                out.writeUTF(name);
                byte[] value=globals.valueList.get(i).getBytes(StandardCharsets.UTF_8);
                out.writeInt(value.length);
                out.write(value);
                out.writeBoolean(globals.rawNumbers!=null && globals.rawNumbers.contains(name));
            }
            stack.animations.writeReplay(out);
            writeAddColor(stack,out);
        }
        return bytes.toByteArray();
    }

    static void restore(OStack stack,InputStream input) throws IOException, xTalkException {
        try (var in=new DataInputStream(input)) {
            int count=AnimationSession.replayCount(in,65536);
            MemoryData globals=new MemoryData();
            globals.nameList=new java.util.ArrayList<>();
            globals.valueList=new ValueList();
            globals.treeset=new TreeSet<>();
            globals.rawNumbers=new java.util.HashSet<>();
            for (int i=0;i<count;i++) {
                String name=in.readUTF();
                int length=AnimationSession.replayCount(in,16*1024*1024);
                byte[] value=in.readNBytes(length);
                if (value.length!=length) throw new EOFException();
                globals.nameList.add(name);
                globals.valueList.add(new String(value,StandardCharsets.UTF_8));
                globals.treeset.add(name);
                if (in.readBoolean()) globals.rawNumbers.add(name);
            }
            stack.animations.readReplay(in);
            readAddColor(stack,in);
            TTalk.globalData=globals;
        }
    }

    private void writeAddColor(OStack stack,DataOutputStream out) throws IOException {
        BufferedImage overlay=stack.addColor;
        if (overlay!=lastOverlay || stack.addColorRevision!=lastRevision) {
            byte[] png=null;
            if (overlay!=null) {
                var bytes=new ByteArrayOutputStream();
                if (!ImageIO.write(overlay,"png",bytes)) throw new IOException("Cannot encode AddColor overlay");
                png=bytes.toByteArray();
            }
            lastOverlay=overlay;
            lastRevision=stack.addColorRevision;
            overlayPng=png;
        }
        out.writeByte(1);
        out.writeLong(stack.addColorHeapBytes);
        out.writeBoolean(overlayPng!=null);
        if (overlayPng!=null) {
            out.writeInt(overlay.getWidth());
            out.writeInt(overlay.getHeight());
            out.writeInt(overlayPng.length);
            out.write(overlayPng);
        }
        for (var owner:stack.rsrc.addcolorList) {
            for (int i=0;i<owner.objList.size();i++) {
                Color color=owner.objList.get(i).runColor;
                if (color==null) continue;
                out.writeBoolean(true);
                out.writeBoolean(owner.isBg);
                out.writeInt(owner.id);
                out.writeInt(i);
                out.writeInt(color.getRGB());
            }
        }
        out.writeBoolean(false);
    }

    private static void readAddColor(OStack stack,DataInputStream in) throws IOException {
        int version=in.read();
        if (version<0) return; // Earlier recordings end immediately after the animation state.
        if (version!=1) throw new IOException("The recording is damaged or unsupported.");
        long heap=in.readLong();
        BufferedImage overlay=null;
        if (in.readBoolean()) {
            int w=in.readInt(),h=in.readInt();
            if (!CardRecording.sizeAllowed(w,h)) throw new IOException("The recording is damaged or unsupported.");
            int size=AnimationSession.replayCount(in,4*w*h+262144);
            byte[] png=in.readNBytes(size);
            if (png.length!=size) throw new EOFException();
            BufferedImage decoded=CardRecording.readPng(new ByteArrayInputStream(png),w,h);
            overlay=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
            int[] pixels=((DataBufferInt)overlay.getRaster().getDataBuffer()).getData();
            decoded.getRGB(0,0,w,h,pixels,0,w);
        }
        while (in.readBoolean()) {
            boolean background=in.readBoolean();
            int ownerId=in.readInt(),index=in.readInt();
            Color color=new Color(in.readInt(),true);
            for (var owner:stack.rsrc.addcolorList) {
                if (owner.isBg!=background || owner.id!=ownerId) continue;
                if (index>=0 && index<owner.objList.size()) owner.objList.get(index).runColor=color;
                break;
            }
        }
        stack.addColorHeapBytes=heap;
        stack.updateAddColor(overlay);
    }

    static void copyStack(CardRecording recording,int checkpoint,OStack source,Path target) throws IOException {
        Path original=source.file.toPath().toAbsolutePath().getParent().toRealPath();
        Path parent=target.getParent().toRealPath();
        if (parent.startsWith(original) || Files.exists(target)) throw new IOException("Choose a new stack outside the original stack folder.");
        Path staging=Files.createTempDirectory(parent,".hyperzebra-resume-");
        try {
            Path folder=Files.createDirectory(staging.resolve("stack"));
            try (var paths=Files.walk(original)) {
                for (var it=paths.iterator();it.hasNext();) {
                    Path entry=it.next(), relative=original.relativize(entry);
                    String name=relative.toString();
                    if (name.isEmpty() || skip(relative) || Files.isSymbolicLink(entry)) continue;
                    Path destination=folder.resolve(relative);
                    if (Files.isDirectory(entry)) Files.createDirectories(destination);
                    else if (Files.isRegularFile(entry)) Files.copy(entry,destination);
                }
            }
            try (var xml=recording.model(checkpoint)) { Files.copy(xml,folder.resolve("_stack.xml")); }
            Path packed=staging.resolve("resumed.hzb");
            StackBundle.packFolder(folder.toFile(),packed.toFile());
            CardRecording.publish(packed,target,false);
        } finally { CardRecording.deleteTree(staging); }
    }

    private static boolean skip(Path name) {
        String first=name.getName(0).toString(), last=name.getFileName().toString();
        return first.equals("_stack.xml") || first.equals("toc.xml") || first.equals("_qtmovie_cache")
            || first.equals("bundle.properties") || last.endsWith(".hzreplay") || last.equals(".DS_Store")
            || last.matches("(?s).+\\.-?[0-9]+\\.tmp");
    }
}
