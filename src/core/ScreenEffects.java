/**
 * The screen effects of the effects property (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.4): rgbShift, glitch, scanlines, vignette,
 * grain, glow, zoomBlur, mirror and pixelate, worked on ARGB pixels (not premultiplied) the same in the desktop, the browser
 * player and an exported movie. Only integer arithmetic and +, -, *, / on doubles (exact in IEEE 754 everywhere): no sin, exp
 * or pow, whose last bits may differ between Java and the browser.
 *
 * Spatial amounts are card pixels: scale is the screen pixels a card pixel takes in the picture worked on (the desktop's
 * magnified drawing). glitch and grain change with the time given (the card's playback clock, or the frame's time in an
 * export) and a fixed seed, so the same time always gives the same picture.
 */
final class ScreenEffects {
    private ScreenEffects(){}

    /** The effects' names as the effects property writes them (lower case: it is read without regard to case) */
    static final String[] NAMES={"rgbshift","glitch","scanlines","vignette","grain","glow","zoomblur","mirror","pixelate"};
    /** mirror's ways: the left half reflected on the right, the top half on the bottom, eight reflections round the centre */
    static final String[] MIRRORS={"horizontal","vertical","kaleidoscope"};

    static boolean known(String name){ for(String n:NAMES)if(n.equals(name))return true; return false; }
    /** The lowest and highest amount (mirror has a way, not an amount: null) */
    static float[] range(String name){
        return switch(name){
            case "rgbshift" -> new float[]{0,50};
            case "pixelate" -> new float[]{1,64};
            case "mirror" -> null;
            default -> new float[]{0,100};
        };
    }
    /** The amount when the effect is written without one */
    static float standard(String name){
        return switch(name){
            case "rgbshift" -> 4; case "pixelate" -> 8; case "glitch", "scanlines" -> 50; case "vignette", "glow" -> 60;
            case "grain" -> 30; case "zoomblur" -> 40; default -> 100;
        };
    }
    /** The amount that changes nothing */
    static float neutral(String name){ return name.equals("pixelate")?1:0; }
    /** Whether the picture changes with time */
    static boolean timed(String name,float amount){ return amount>0 && (name.equals("glitch")||name.equals("grain")); }
    /** Card pixels the effect may reach past what was drawn */
    static int padding(String name,float amount){
        return switch(name){
            case "rgbshift" -> (int)Math.ceil(amount);
            case "glow" -> 3*glowRadius(amount)*GLOW_STEP;
            default -> 0;
        };
    }

    /** The picture time for glitch: a new pattern 15 times a second */
    static final long GLITCH_STEP_US=66_666;
    /** grain: new grain 30 times a second */
    static final long GRAIN_STEP_US=33_333;
    /** The time key of an effect: pictures at times with the same key are the same */
    static long timeKey(String name,float amount,long timeUs){
        if(!timed(name,amount))return 0;
        return Math.floorDiv(timeUs,name.equals("glitch")?GLITCH_STEP_US:GRAIN_STEP_US);
    }

    /**
     * The effect on the pixels (w × h ARGB; in is not changed): a new array, or in itself when nothing changes. mode is mirror's
     * way.
     */
    static int[] apply(String name,float amount,String mode,int[] in,int w,int h,double scale,long timeUs){
        if(w<=0||h<=0||in.length<w*h)return in;
        if(!Double.isFinite(scale)||scale<=0)scale=1;
        switch(name){
            case "rgbshift": return rgbShift(in,w,h,(int)(amount*scale+0.5));
            case "glitch": return glitch(in,w,h,amount,timeKey(name,amount,timeUs));
            case "scanlines": return scanlines(in,w,h,amount,scale);
            case "vignette": return vignette(in,w,h,amount);
            case "grain": return grain(in,w,h,amount,scale,timeKey(name,amount,timeUs));
            case "glow": return glow(in,w,h,amount,scale);
            case "zoomblur": return zoomBlur(in,w,h,amount);
            case "mirror": return mirror(in,w,h,mode);
            case "pixelate": return pixelate(in,w,h,Math.max(1,(int)(amount*scale+0.5)));
            default: return in;
        }
    }

    private static int clamp(int v){ return v<0?0:v>255?255:v; }
    /** work over rows 0 … count, in parts on the desktop's cores (Platform.rows): a part about 64 K pixels or more */
    private static void rows(int count,int width,Platform.Rows work){ Platform.get().rows(count,Math.max(1,65536/Math.max(1,width)),work); }

    /** Red taken from s pixels to the left, blue from s to the right (each with its own alpha); the edges repeat */
    private static int[] rgbShift(int[] in,int w,int h,int s){
        if(s<=0)return in;
        int[] out=new int[w*h];
        rows(h,w,(y0,y1)->{
            for(int y=y0;y<y1;y++){
                int row=y*w;
                for(int x=0;x<w;x++){
                    int cr=in[row+Math.max(0,x-s)],cg=in[row+x],cb=in[row+Math.min(w-1,x+s)];
                    int ar=cr>>>24,ag=cg>>>24,ab=cb>>>24,a=Math.max(ar,Math.max(ag,ab));
                    if(a==0)continue;
                    if(a==255&&ar==255&&ag==255&&ab==255){ out[row+x]=0xff000000|(cr&0xff0000)|(cg&0xff00)|(cb&0xff); continue; }
                    int r=(((cr>>>16)&255)*ar+a/2)/a,g=(((cg>>>8)&255)*ag+a/2)/a,b=((cb&255)*ab+a/2)/a;
                    out[row+x]=(a<<24)|(clamp(r)<<16)|(clamp(g)<<8)|clamp(b);
                }
            }
        });
        return out;
    }

    /** A 32-bit mix (the same in every Java and in the browser: int arithmetic wraps the same) */
    static int mix(int v){
        v^=v>>>16; v*=0x7feb352d; v^=v>>>15; v*=0x846ca68b; v^=v>>>16;
        return v;
    }
    private static final int SEED=0x5ca1ab1e;

    /**
     * At some steps (more often as the amount grows, every step at 100) a few horizontal bands are moved sideways (wrapping
     * round) with their red and blue split further apart.
     */
    private static int[] glitch(int[] in,int w,int h,float amount,long step){
        if(amount<=0)return in;
        int k=mix(SEED^(int)step^(int)(step>>>32)*31);
        if(Integer.remainderUnsigned(k,100)>=amount)return in;
        int[] out=in.clone();
        int r=mix(k+w*7919+h);
        int bands=1+Integer.remainderUnsigned(r,1+(int)(amount/15));
        int maxShift=Math.max(1,(int)(w*amount/1000));
        int tall=Math.max(1,h/12);
        for(int b=0;b<bands;b++){
            r=mix(r+b*0x9e3779b9);
            int y0=Integer.remainderUnsigned(r,h);
            r=mix(r);
            int bh=Math.max(1,h/100)+Integer.remainderUnsigned(r,tall);
            r=mix(r);
            int dx=Integer.remainderUnsigned(r,2*maxShift+1)-maxShift;
            int split=Math.max(1,Math.abs(dx)/3),top=y0;
            rows(Math.min(h,y0+bh)-y0,w,(from,to)->{
                for(int y=top+from;y<top+to;y++){
                    int row=y*w;
                    for(int x=0;x<w;x++){
                        int cr=in[row+Math.floorMod(x-dx-split,w)],cg=in[row+Math.floorMod(x-dx,w)],cb=in[row+Math.floorMod(x-dx+split,w)];
                        int ar=cr>>>24,ag=cg>>>24,ab=cb>>>24,a=Math.max(ar,Math.max(ag,ab));
                        if(a==0){ out[row+x]=0; continue; }
                        int rr=(((cr>>>16)&255)*ar+a/2)/a,gg=(((cg>>>8)&255)*ag+a/2)/a,bb=((cb&255)*ab+a/2)/a;
                        out[row+x]=(a<<24)|(clamp(rr)<<16)|(clamp(gg)<<8)|clamp(bb);
                    }
                }
            });
        }
        return out;
    }

    /** Every other card-pixel row darkened: by half at 100 */
    private static int[] scanlines(int[] in,int w,int h,float amount,double scale){
        if(amount<=0)return in;
        int half=Math.max(1,(int)(scale+0.5)),keep=256-(int)(amount*128/100);
        int[] out=new int[w*h];
        rows(h,w,(y0,y1)->{
            for(int y=y0;y<y1;y++){
                int row=y*w;
                if((y/half)%2==0){ System.arraycopy(in,row,out,row,w); continue; }
                for(int x=0;x<w;x++){
                    int c=in[row+x];
                    out[row+x]=(c&0xff000000)|((((c>>>16)&255)*keep>>8)<<16)|((((c>>>8)&255)*keep>>8)<<8)|((c&255)*keep>>8);
                }
            }
        });
        return out;
    }

    /** The edges darkened toward the corners (smoothly from about the middle), by 90% at the corners at 100 */
    private static int[] vignette(int[] in,int w,int h,float amount){
        if(amount<=0)return in;
        double[] cx=new double[w],cy=new double[h];
        for(int x=0;x<w;x++){ double n=(x+0.5-w/2.0)/(w/2.0); cx[x]=n*n; }
        for(int y=0;y<h;y++){ double n=(y+0.5-h/2.0)/(h/2.0); cy[y]=n*n; }
        double much=amount/100.0*0.9;
        int[] out=new int[w*h];
        rows(h,w,(y0,y1)->{
            for(int y=y0;y<y1;y++){
                int row=y*w;
                double ny=cy[y];
                for(int x=0;x<w;x++){
                    int c=in[row+x];
                    double v=(cx[x]+ny-0.35)/1.3;
                    if(v<=0){ out[row+x]=c; continue; }
                    if(v>1)v=1;
                    v=v*v*(3-2*v);
                    int keep=(int)((1-much*v)*256+0.5);
                    out[row+x]=(c&0xff000000)|((((c>>>16)&255)*keep>>8)<<16)|((((c>>>8)&255)*keep>>8)<<8)|((c&255)*keep>>8);
                }
            }
        });
        return out;
    }

    /** Grey grain on each card pixel, up to ±64 at 100, new at each grain step */
    private static int[] grain(int[] in,int w,int h,float amount,double scale,long step){
        if(amount<=0)return in;
        int much=(int)(amount+0.5),s=(int)step^(int)(step>>>32)*31;
        int[] out=new int[w*h];
        int[] col=new int[w];
        for(int x=0;x<w;x++)col[x]=(int)(x/scale);
        rows(h,w,(y0,y1)->{
            for(int y=y0;y<y1;y++){
                int row=y*w,cy=(int)(y/scale)*0x632be5ab;
                for(int x=0;x<w;x++){
                    int c=in[row+x];
                    if((c>>>24)==0)continue;
                    int n=(mix(SEED+s*0x27d4eb2d+cy+col[x]*0x165667b1)>>24)*much/200; // (a signed byte: -128 … 127)
                    out[row+x]=(c&0xff000000)|(clamp(((c>>>16)&255)+n)<<16)|(clamp(((c>>>8)&255)+n)<<8)|clamp((c&255)+n);
                }
            }
        });
        return out;
    }

    /** Card pixels a glow's sample covers */
    private static final int GLOW_STEP=4;
    /** The radius of each of glow's three blurs, in samples */
    private static int glowRadius(float amount){ return amount<=0?0:1+(int)(amount/25); }
    /**
     * 2D bloom: the bright parts (luma over 140, fully from 240), taken in samples of GLOW_STEP card pixels, blurred three times
     * and added back over the picture, as strong as the amount (1.5 times at 100). Where the picture is clear the glow makes
     * its own see-through colour.
     */
    private static int[] glow(int[] in,int w,int h,float amount,double scale){
        if(amount<=0)return in;
        int f=Math.max(1,(int)(GLOW_STEP*scale+0.5));
        int sw=(w+f-1)/f,sh=(h+f-1)/f;
        int[] sr=new int[sw*sh],sg=new int[sw*sh],sb=new int[sw*sh];
        int area=f*f;
        boolean[] any={false};
        // (each part a row of samples: the f rows of pixels it covers)
        rows(sh,w*f,(s0,s1)->{
            boolean seen=false;
            for(int sy=s0;sy<s1;sy++){
                int srow=sy*sw;
                for(int y=sy*f;y<Math.min(h,(sy+1)*f);y++){
                    int row=y*w;
                    for(int x=0;x<w;x++){
                        int c=in[row+x],a=c>>>24;
                        if(a==0)continue;
                        int r=(c>>>16)&255,g=(c>>>8)&255,b=c&255;
                        int luma=(r*54+g*183+b*19)>>8;
                        if(luma<=140)continue;
                        int k=Math.min(255,(luma-140)*255/100)*a/255; // 0-255
                        int i=srow+x/f;
                        sr[i]+=r*k; sg[i]+=g*k; sb[i]+=b*k; seen=true;
                    }
                }
                for(int i=srow;i<srow+sw;i++){ sr[i]/=area; sg[i]/=area; sb[i]/=area; } // (colour × 255)
            }
            if(seen)any[0]=true;
        });
        if(!any[0])return in;
        int radius=glowRadius(amount);
        for(int[] ch:new int[][]{sr,sg,sb}){
            int[] tmp=new int[ch.length];
            for(int pass=0;pass<3;pass++){ boxBlur(ch,tmp,sw,sh,radius,true); boxBlur(tmp,ch,sw,sh,radius,false); }
        }
        int gain=(int)(amount*384/100+0.5); // (1.5 × 256 at 100)
        int[] out=new int[w*h];
        // bilinear from the samples (their centres at f/2), in 1/256ths
        int[] x0=new int[w],fx=new int[w];
        for(int x=0;x<w;x++){ int p=((x*2+1)*256-f*256)/(2*f); if(p<0)p=0; x0[x]=Math.min(sw-1,p>>8); fx[x]=x0[x]>=sw-1?0:p&255; }
        rows(h,w,(from,to)->{
            for(int y=from;y<to;y++){
                int p=((y*2+1)*256-f*256)/(2*f); if(p<0)p=0;
                int y0=Math.min(sh-1,p>>8),fy=y0>=sh-1?0:p&255,y1=Math.min(sh-1,y0+1);
                int row=y*w;
                for(int x=0;x<w;x++){
                    int i00=y0*sw+x0[x],i01=Math.min(i00+1,y0*sw+sw-1),i10=y1*sw+x0[x],i11=Math.min(i10+1,y1*sw+sw-1);
                    int a=fx[x],b=fy;
                    int gr=lerp2(sr[i00],sr[i01],sr[i10],sr[i11],a,b)*gain>>8;
                    int gg=lerp2(sg[i00],sg[i01],sg[i10],sg[i11],a,b)*gain>>8;
                    int gb=lerp2(sb[i00],sb[i01],sb[i10],sb[i11],a,b)*gain>>8;
                    int c=in[row+x];
                    if(gr<255&&gg<255&&gb<255){ out[row+x]=c; continue; } // (less than one level: nothing)
                    gr/=255; gg/=255; gb/=255;
                    int ca=c>>>24;
                    if(ca==255){ out[row+x]=0xff000000|(clamp(((c>>>16)&255)+gr)<<16)|(clamp(((c>>>8)&255)+gg)<<8)|clamp((c&255)+gb); continue; }
                    // premultiplied: the picture's colour plus the glow's light, the alpha the more of the two
                    int pr=((c>>>16)&255)*ca/255+gr,pg=((c>>>8)&255)*ca/255+gg,pb=(c&255)*ca/255+gb;
                    int na=Math.max(ca,Math.min(255,Math.max(pr,Math.max(pg,pb))));
                    if(na==0){ out[row+x]=0; continue; }
                    out[row+x]=(na<<24)|(clamp(pr*255/na)<<16)|(clamp(pg*255/na)<<8)|clamp(pb*255/na);
                }
            }
        });
        return out;
    }
    private static int lerp2(int v00,int v01,int v10,int v11,int fx,int fy){
        int top=v00+((v01-v00)*fx>>8),bottom=v10+((v11-v10)*fx>>8);
        return top+((bottom-top)*fy>>8);
    }
    /** A box blur of radius r along rows or columns (the edges repeat) */
    private static void boxBlur(int[] in,int[] out,int w,int h,int r,boolean rows){
        int lines=rows?h:w,length=rows?w:h,step=rows?1:w,span=2*r+1;
        rows(lines,length,(from,to)->{
            for(int line=from;line<to;line++){
                int base=rows?line*w:line;
                long sum=0;
                for(int k=-r;k<=r;k++)sum+=in[base+Math.max(0,Math.min(length-1,k))*step];
                for(int i=0;i<length;i++){
                    out[base+i*step]=(int)(sum/span);
                    sum+=in[base+Math.min(length-1,i+r+1)*step]-in[base+Math.max(0,i-r)*step];
                }
            }
        });
    }

    /**
     * A blur along the lines from the centre: four passes, each the mean of a pixel and the one toward the centre by a share
     * of its distance (an eighth, a quarter, a half, all of it: up to a quarter of the way at 100), so sixteen samples in all
     */
    private static int[] zoomBlur(int[] in,int w,int h,float amount){
        if(amount<=0)return in;
        double reach=amount/100.0*0.25;
        int[] a=in,b=new int[w*h];
        for(double share:new double[]{reach/8,reach/4,reach/2,reach}){
            int keep=(int)((1-share)*65536+0.5);
            int cx=w/2,cy=h/2;
            int[] sx=new int[w];
            for(int x=0;x<w;x++)sx[x]=cx+(int)(((long)(x-cx)*keep)>>16);
            int[] from=a,to=b;
            rows(h,w,(y0,y1)->{
                for(int y=y0;y<y1;y++){
                    int ty=cy+(int)(((long)(y-cy)*keep)>>16),row=y*w,trow=ty*w;
                    for(int x=0;x<w;x++){
                        int c1=from[row+x],c2=from[trow+sx[x]];
                        if(c1==c2){ to[row+x]=c1; continue; }
                        int a1=c1>>>24,a2=c2>>>24,s=a1+a2;
                        if(s==0){ to[row+x]=0; continue; }
                        int r=(((c1>>>16)&255)*a1+((c2>>>16)&255)*a2+s/2)/s,g=(((c1>>>8)&255)*a1+((c2>>>8)&255)*a2+s/2)/s,bl=((c1&255)*a1+(c2&255)*a2+s/2)/s;
                        to[row+x]=(((s+1)/2)<<24)|(r<<16)|(g<<8)|bl;
                    }
                }
            });
            if(a==in){ a=b; b=new int[w*h]; } else { int[] t=a; a=b; b=t; }
        }
        return a;
    }

    /** One side reflected on the other: horizontal (the left half on the right), vertical (the top on the bottom), kaleidoscope */
    private static int[] mirror(int[] in,int w,int h,String mode){
        int[] out=new int[w*h];
        String m=mode==null||mode.isEmpty()?"horizontal":mode;
        if(m.equals("kaleidoscope")){
            // eight reflections round the centre: each pixel from the top-left triangle between the left edge's middle and the
            // diagonal (|dx| >= |dy|: the farther of the two along x)
            int cx=w/2,cy=h/2;
            rows(h,w,(y0,y1)->{
                for(int y=y0;y<y1;y++){
                    int dy=Math.abs(y-cy);
                    for(int x=0;x<w;x++){
                        int dx=Math.abs(x-cx);
                        int far=Math.max(dx,dy),near=Math.min(dx,dy);
                        int sx=Math.max(0,cx-far),sy=Math.max(0,cy-near);
                        out[y*w+x]=in[sy*w+sx];
                    }
                }
            });
            return out;
        }
        boolean across=!m.equals("vertical");
        rows(h,w,(y0,y1)->{
            for(int y=y0;y<y1;y++){
                int sy=across||y<h/2?y:h-1-y;
                for(int x=0;x<w;x++){
                    int sx=!across||x<w/2?x:w-1-x;
                    out[y*w+x]=in[sy*w+sx];
                }
            }
        });
        return out;
    }

    /** Blocks of n×n pixels (from the top left) each one colour: their mean, weighted by alpha */
    private static int[] pixelate(int[] in,int w,int h,int n){
        if(n<=1)return in;
        int[] out=new int[w*h];
        rows((h+n-1)/n,w*n,(r0,r1)->{
            for(int by=r0*n;by<Math.min(h,r1*n);by+=n)for(int bx=0;bx<w;bx+=n){
                int ex=Math.min(w,bx+n),ey=Math.min(h,by+n);
                long sa=0,sr=0,sg=0,sb=0;
                for(int y=by;y<ey;y++)for(int x=bx;x<ex;x++){
                    int c=in[y*w+x],a=c>>>24;
                    sa+=a; sr+=(long)((c>>>16)&255)*a; sg+=(long)((c>>>8)&255)*a; sb+=(long)(c&255)*a;
                }
                int count=(ex-bx)*(ey-by);
                int c=0;
                if(sa>0)c=(int)((sa+count/2)/count)<<24|(int)((sr+sa/2)/sa)<<16|(int)((sg+sa/2)/sa)<<8|(int)((sb+sa/2)/sa);
                for(int y=by;y<ey;y++)for(int x=bx;x<ex;x++)out[y*w+x]=c;
            }
        });
        return out;
    }
}
