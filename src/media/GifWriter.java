import java.io.IOException;
import java.io.OutputStream;
import java.util.Arrays;

/**
 * A streaming animated GIF (GIF89a) encoder: frames come in at their times, identical frames are merged into one longer
 * delay, each frame stores only the rectangle that changed (unchanged pixels inside it as the transparent index), and each
 * frame has its own palette (its exact colours when there are 255 or fewer, else a median cut of them, no dithering).
 * A pixel whose alpha is below 128 is transparent in the GIF; when a frame turns a shown pixel transparent, the frame before
 * it is disposed to the background (cleared) and the frame is stored whole.
 */
final class GifWriter {
    /** GIF delays are in 1/100 s and fit 16 bits; browsers slow delays under 2 to 10. */
    private static final int MAX_DELAY=65535, MIN_DELAY=2;
    private final OutputStream out;
    private final int width, height;
    private final int[] canvas;   // what a viewer shows after the frames written so far (alpha 0 = transparent)
    private int[] pending;        // the frame waiting for its delay (known at the next different frame)
    private long pendingCs;
    private boolean finished;

    /** @param plays 0 = loop forever, 1 = play once, n = play n times */
    GifWriter(OutputStream out,int width,int height,int plays) throws IOException {
        if (width<1 || height<1 || width>65535 || height>65535) throw new IllegalArgumentException("GIF size");
        if (plays<0 || plays>65536) throw new IllegalArgumentException("GIF play count");
        this.out=out;
        this.width=width;
        this.height=height;
        canvas=new int[width*height];
        out.write(new byte[]{'G','I','F','8','9','a'});
        short16(width);
        short16(height);
        out.write(0);   // no global colour table
        out.write(0);   // background colour index
        out.write(0);   // pixel aspect ratio
        if (plays!=1) {
            // NETSCAPE2.0 application extension: the number of repeats after the first play (0 = forever).
            out.write(new byte[]{0x21,(byte)0xff,0x0b,'N','E','T','S','C','A','P','E','2','.','0',0x03,0x01});
            short16(plays==0?0:plays-1);
            out.write(0);
        }
    }

    /** A frame (ARGB, width×height, row by row) shown from this time on (microseconds from the first frame). */
    void frame(int[] argb,long us) throws IOException {
        if (finished) throw new IllegalStateException("GIF finished");
        if (argb.length!=width*height) throw new IllegalArgumentException("GIF frame size");
        int[] next=new int[argb.length];
        for (int i=0;i<argb.length;i++) next[i]=argb[i]>>>24<128?0:argb[i]|0xff000000;
        if (pending!=null && Arrays.equals(pending,next)) return;
        long cs=centiseconds(us);
        if (pending!=null) write(next,cs);
        pending=next;
        pendingCs=cs;
    }

    /** Writes the last frame, shown until this time, and the trailer. Nothing is written after it. */
    void finish(long endUs) throws IOException {
        if (finished) return;
        if (pending==null) frame(new int[width*height],0);
        write(null,Math.max(centiseconds(endUs),pendingCs+MIN_DELAY));
        out.write(0x3b);
        out.flush();
        finished=true;
    }

    private static long centiseconds(long us) { return Math.floorDiv(us+5000,10000); }

    /** Writes the pending frame, shown until the next one at this time. */
    private void write(int[] next,long untilCs) throws IOException {
        int[] frame=pending;
        long delay=Math.max(MIN_DELAY,untilCs-pendingCs);
        // Does the next frame show transparency where this one is opaque? Then this frame is cleared after its delay.
        boolean clear=false;
        if (next!=null)
            for (int i=0;i<frame.length && !clear;i++) clear=next[i]==0 && frame[i]!=0;
        // The rectangle of pixels that differ from what is shown.
        int left=width, top=height, right=-1, bottom=-1;
        for (int y=0;y<height;y++) {
            int row=y*width;
            for (int x=0;x<width;x++) {
                if (frame[row+x]==canvas[row+x]) continue;
                if (x<left) left=x;
                if (x>right) right=x;
                if (y<top) top=y;
                bottom=y;
            }
        }
        long first=Math.min(delay,MAX_DELAY), rest=delay-first;
        if (clear && rest==0) { left=0; top=0; right=width-1; bottom=height-1; } // disposal clears this frame's rectangle
        else if (right<0) { left=0; top=0; right=0; bottom=0; } // no change at all (only a first, fully transparent frame)
        image(frame,left,top,right-left+1,bottom-top+1,clear && rest==0?2:1,(int)first);
        System.arraycopy(frame,0,canvas,0,frame.length);
        // A hold longer than one GIF delay: frames that change nothing, the last one clearing when needed.
        while (rest>0) {
            int part=(int)Math.min(rest,MAX_DELAY);
            rest-=part;
            boolean last=rest==0 && clear;
            if (last) image(null,0,0,width,height,2,part);
            else image(null,0,0,1,1,1,part);
        }
        if (clear) Arrays.fill(canvas,0);
    }

    /** One graphic control extension and image; frame null = all pixels left as shown (the transparent index). */
    private void image(int[] frame,int x,int y,int w,int h,int disposal,int delay) throws IOException {
        int[] pixels=new int[w*h];
        boolean transparent=false;
        for (int row=0;row<h;row++)
            for (int col=0;col<w;col++) {
                int i=(y+row)*width+x+col;
                int value=frame==null || frame[i]==canvas[i]?0:frame[i];
                pixels[row*w+col]=value;
                if (value==0) transparent=true;
            }
        Palette palette=Palette.of(pixels);
        int colors=palette.colors.length+(transparent?1:0);
        int bits=1;
        while ((1<<bits)<colors) bits++;
        int transparentIndex=palette.colors.length;
        byte[] indices=new byte[pixels.length];
        for (int i=0;i<pixels.length;i++)
            indices[i]=(byte)(pixels[i]==0?transparentIndex:palette.index(pixels[i]));

        out.write(new byte[]{0x21,(byte)0xf9,0x04,(byte)(disposal<<2|(transparent?1:0))});
        short16(delay);
        out.write(transparent?transparentIndex:0);
        out.write(0);
        out.write(0x2c);
        short16(x);
        short16(y);
        short16(w);
        short16(h);
        out.write(0x80|(bits-1)); // local colour table, not interlaced
        byte[] table=new byte[3<<bits];
        for (int i=0;i<palette.colors.length;i++) {
            int rgb=palette.colors[i];
            table[i*3]=(byte)(rgb>>16);
            table[i*3+1]=(byte)(rgb>>8);
            table[i*3+2]=(byte)rgb;
        }
        out.write(table);
        lzw(out,indices,Math.max(2,bits));
    }

    private void short16(int value) throws IOException {
        out.write(value&255);
        out.write(value>>>8&255);
    }

    /** A frame's colours: exact when 255 or fewer, else 255 median-cut boxes (one index left for transparency). */
    static final class Palette {
        final int[] colors;
        private final int[] keys, values;   // sorted opaque colours → their index

        private Palette(int[] colors,int[] keys,int[] values) {
            this.colors=colors;
            this.keys=keys;
            this.values=values;
        }
        int index(int argb) { return values[Arrays.binarySearch(keys,argb)]; }

        static Palette of(int[] pixels) {
            int[] sorted=pixels.clone();
            Arrays.sort(sorted);
            int unique=0;
            int[] counts=new int[sorted.length];
            for (int i=0;i<sorted.length;i++) {
                if (sorted[i]==0) continue;
                if (unique>0 && sorted[unique-1]==sorted[i]) counts[unique-1]++;
                else { sorted[unique]=sorted[i]; counts[unique++]=1; }
            }
            int[] keys=Arrays.copyOf(sorted,unique);
            if (unique==0) return new Palette(new int[]{0},keys,new int[0]);
            if (unique<=255) {
                int[] colors=new int[unique], values=new int[unique];
                for (int i=0;i<unique;i++) { colors[i]=keys[i]&0xffffff; values[i]=i; }
                return new Palette(colors,keys,values);
            }
            return medianCut(keys,Arrays.copyOf(counts,unique),255);
        }

        private static Palette medianCut(int[] keys,int[] counts,int target) {
            int n=keys.length;
            int[] order=new int[n];
            for (int i=0;i<n;i++) order[i]=i;
            // boxes as ranges of order[]; each with the channel of its largest range and a score to split it by
            int[] start=new int[target], end=new int[target], channel=new int[target];
            double[] score=new double[target];
            start[0]=0; end[0]=n;
            int boxes=1;
            measure(keys,counts,order,0,n,score,channel,0);
            while (boxes<target) {
                int best=-1;
                for (int b=0;b<boxes;b++)
                    if (score[b]>0 && (best<0 || score[b]>score[best])) best=b;
                if (best<0) break;
                int shift=16-8*channel[best], s=start[best], e=end[best];
                Integer[] part=new Integer[e-s];
                for (int i=s;i<e;i++) part[i-s]=order[i];
                Arrays.sort(part,(a,b)->Integer.compare(keys[a]>>shift&255,keys[b]>>shift&255));
                long total=0;
                for (Integer i:part) total+=counts[i];
                long seen=0;
                int split=1;
                for (int i=0;i<part.length-1;i++) {
                    seen+=counts[part[i]];
                    split=i+1;
                    if (seen*2>=total) break;
                }
                for (int i=s;i<e;i++) order[i]=part[i-s];
                start[boxes]=s+split; end[boxes]=e;
                end[best]=s+split;
                measure(keys,counts,order,s,s+split,score,channel,best);
                measure(keys,counts,order,s+split,e,score,channel,boxes);
                boxes++;
            }
            int[] colors=new int[boxes], values=new int[n];
            for (int b=0;b<boxes;b++) {
                long r=0,g=0,bl=0,weight=0;
                for (int i=start[b];i<end[b];i++) {
                    int c=keys[order[i]], w=counts[order[i]];
                    r+=(long)(c>>16&255)*w; g+=(long)(c>>8&255)*w; bl+=(long)(c&255)*w; weight+=w;
                    values[order[i]]=b;
                }
                colors[b]=(int)((r+weight/2)/weight)<<16|(int)((g+weight/2)/weight)<<8|(int)((bl+weight/2)/weight);
            }
            return new Palette(colors,keys,values);
        }
        /** A box's widest channel and its split score: that range weighted by the box's pixels (0 = one colour). */
        private static void measure(int[] keys,int[] counts,int[] order,int from,int to,double[] score,int[] channel,int box) {
            int[] min={255,255,255}, max={0,0,0};
            long pixels=0;
            for (int i=from;i<to;i++) {
                int c=keys[order[i]];
                pixels+=counts[order[i]];
                for (int ch=0;ch<3;ch++) {
                    int v=c>>(16-8*ch)&255;
                    if (v<min[ch]) min[ch]=v;
                    if (v>max[ch]) max[ch]=v;
                }
            }
            score[box]=0;
            if (to-from<2) return;
            for (int ch=0;ch<3;ch++) {
                double value=(max[ch]-min[ch])*Math.sqrt(pixels);
                if (value>score[box]) { score[box]=value; channel[box]=ch; }
            }
        }
    }

    /** GIF LZW data (the minimum code size byte, then the codes in sub-blocks of up to 255 bytes, then the terminator). */
    static void lzw(OutputStream out,byte[] indices,int minBits) throws IOException {
        out.write(minBits);
        var codes=new Object() {
            final byte[] block=new byte[255];
            int used, buffer, count;
            void put(int code,int bits) throws IOException {
                buffer|=code<<count;
                count+=bits;
                while (count>=8) { add(buffer&255); buffer>>>=8; count-=8; }
            }
            void add(int b) throws IOException {
                block[used++]=(byte)b;
                if (used==255) flush();
            }
            void flush() throws IOException {
                if (used==0) return;
                out.write(used);
                out.write(block,0,used);
                used=0;
            }
            void end() throws IOException {
                if (count>0) add(buffer&255);
                buffer=0; count=0;
                flush();
                out.write(0);
            }
        };
        int clear=1<<minBits, eoi=clear+1;
        final int SIZE=1<<14, MASK=SIZE-1;
        int[] keys=new int[SIZE], values=new int[SIZE];
        Arrays.fill(keys,-1);
        int next=eoi+1, bits=minBits+1;
        codes.put(clear,bits);
        if (indices.length==0) { codes.put(eoi,bits); codes.end(); return; }
        int prefix=indices[0]&255;
        for (int i=1;i<indices.length;i++) {
            int k=indices[i]&255, key=prefix<<8|k;
            int slot=(key*0x9E3779B1>>>18)&MASK;
            while (keys[slot]!=-1 && keys[slot]!=key) slot=(slot+1)&MASK;
            if (keys[slot]==key) { prefix=values[slot]; continue; }
            codes.put(prefix,bits);
            if (next>(1<<bits)-1 && bits<12) bits++;
            if (next<4096) {
                keys[slot]=key;
                values[slot]=next++;
            } else {
                codes.put(clear,bits);
                Arrays.fill(keys,-1);
                next=eoi+1;
                bits=minBits+1;
            }
            prefix=k;
        }
        codes.put(prefix,bits);
        if (next>(1<<bits)-1 && bits<12) bits++;
        codes.put(eoi,bits);
        codes.end();
    }
}
