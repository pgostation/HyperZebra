import java.io.ByteArrayInputStream;
import java.io.DataInputStream;
import java.io.IOException;
import java.util.LinkedHashMap;
import java.util.Map;

/** Portable, seekable animation: composited PNG frames and integer durations. No ImageIO in the player. */
final class FrameAnimation {
    static final int MAGIC = 0x485A4131; // HZA1
    static final int MAX_BYTES = 64 * 1024 * 1024, MAX_FRAMES = 2048, MAX_PIXELS = 16 * 1024 * 1024;
    final int width, height, plays;
    final long durationUs;
    final long[] ends;
    private final byte[][] png;
    private final Map<Integer,HzImage> cache = new LinkedHashMap<Integer,HzImage>(8,.75f,true) {
        protected boolean removeEldestEntry(Map.Entry<Integer,HzImage> e) { return size()>4; }
    };
    private FrameAnimation(int w,int h,int plays,long[] ends,byte[][] png) {
        width=w;height=h;this.plays=plays;this.ends=ends;this.png=png;durationUs=ends[ends.length-1];
    }
    static FrameAnimation read(byte[] bytes) throws IOException {
        if(bytes==null || bytes.length>MAX_BYTES)throw new IOException("Animation is missing or too large");
        DataInputStream in=new DataInputStream(new ByteArrayInputStream(bytes));
        if(in.readInt()!=MAGIC)throw new IOException("Unsupported animation format");
        int w=in.readInt(),h=in.readInt(),count=in.readInt(),plays=in.readInt();
        if(w<1||h<1||count<1||count>MAX_FRAMES||(long)w*h>MAX_PIXELS/count||plays<0)
            throw new IOException("Animation dimensions or frame count exceed the limit");
        int original=in.readInt();
        if(original<0||original>in.available())throw new IOException("Invalid animation source");
        in.skipBytes(original);
        byte[][] frames=new byte[count][];long[] ends=new long[count];long end=0;
        for(int i=0;i<count;i++) {
            int ms=in.readInt(),n=in.readInt();
            if(ms<20||n<24||n>in.available())throw new IOException("Invalid animation frame");
            byte[] frame=new byte[n];in.readFully(frame);
            if(!PngDecoder.isPng(frame)||integer(frame,16)!=w||integer(frame,20)!=h)throw new IOException("Invalid animation PNG dimensions");
            frames[i]=frame;end+=(long)ms*1000;ends[i]=end;
        }
        if(in.available()!=0)throw new IOException("Unexpected animation data");
        return new FrameAnimation(w,h,plays,ends,frames);
    }
    private static int integer(byte[] b,int p) { return (b[p]&255)<<24|(b[p+1]&255)<<16|(b[p+2]&255)<<8|b[p+3]&255; }
    int frameAt(long us) {
        us=Math.max(0,Math.min(durationUs-1,us));
        int l=0,r=ends.length-1;
        while(l<r){int m=(l+r)>>>1;if(us<ends[m])r=m;else l=m+1;}return l;
    }
    synchronized HzImage frame(int index) {
        HzImage image=cache.get(index);
        if(image==null){image=PngDecoder.decode(png[index]);if(image!=null)cache.put(index,image);}
        return image;
    }
    HzImage at(long us) { return frame(frameAt(us)); }
}
