/** A queued HyperTalk visual effect, including its resolved pixel program and arguments. */
record CardVisualEffect(int effect,int target,int speed,boolean timedCut,PixelEffects.Invocation pixel) {
    static CardVisualEffect classic(int mode) {
        return new CardVisualEffect(mode&255,(mode>>8)&255,(mode>>16)&255,(mode&(1<<24))!=0,null);
    }
    static CardVisualEffect custom(int speed,PixelEffects.Invocation pixel) {
        return new CardVisualEffect(HzModernEffects.FADE,0,speed,false,pixel);
    }
    CardVisualEffect withSpeed(int value) {
        return speed==value?this:new CardVisualEffect(effect,target,value,timedCut,pixel);
    }
    long durationMillis() { return effect!=0 || timedCut?HzEffects.duration(effect,speed):0; }

    void pixelFrame(OStack stack,int[] old,int[] next,int[] out,int width,int height,double elapsed,double progress) {
        if (stack.animations.pixelEffectError(pixel.definition()).isEmpty()) try {
            pixel.render(old,next,out,width,height,1,elapsed,progress,1,()->TTalk.stop);
            for (int i=0;i<out.length;i++) {
                int pixel=out[i], alpha=pixel>>>24;
                if (alpha==255) continue;
                int red=overWhite(pixel>>16&255,alpha), green=overWhite(pixel>>8&255,alpha), blue=overWhite(pixel&255,alpha);
                out[i]=0xff000000 | red<<16 | green<<8 | blue;
            }
            return;
        } catch (xTalkException failure) {
            if (!TTalk.stop && !(failure instanceof PixelEffects.PaintLimit)) stack.animations.pixelEffectFailed(pixel.definition(),failure);
        }
        HzModernEffects.mix(old,next,out,progress);
        for (int i=0;i<out.length;i++) out[i]|=0xff000000;
    }
    private static int overWhite(int component,int alpha) {
        return 255-((255-component)*alpha+127)/255;
    }
}
