/** Non-destructive RGB key, before scaling/filtering. Both players operate on these exact ARGB values. */
final class ChromaKey {
    static final ChromaKey NONE=new ChromaKey(false,0x00ff00,0,0);
    final boolean enabled;final int rgb,tolerance,feather;
    ChromaKey(boolean enabled,int rgb,int tolerance,int feather){this.enabled=enabled;this.rgb=rgb&0xffffff;this.tolerance=Math.max(0,Math.min(255,tolerance));this.feather=Math.max(0,Math.min(255,feather));}
    void apply(HzImage source,HzImage target){
        int[] one={rgb};
        for(int i=0;i<source.argb.length;i++){
            int p=source.argb[i];
            double k=kept(p,one,tolerance,feather);
            target.argb[i]=((int)Math.round((p>>>24)*k)<<24)|(p&0xffffff);
        }
        target.repainted();
    }
    /** How much of a pixel's alpha stays (0-1) under key colours (0xRRGGBB each): 0 as near as tolerance to one of them (the
     *  root mean square of the three differences, 0-255), coming back over feather more; the least of them. Sprites'
     *  keyColor (OSprite) and a button's movie key use it */
    static double kept(int p,int[] rgbs,int tolerance,int feather){
        double k=1;
        for(int rgb:rgbs){
            int dr=(p>>>16&255)-(rgb>>>16&255),dg=(p>>>8&255)-(rgb>>>8&255),db=(p&255)-(rgb&255);
            double d=Math.sqrt((dr*dr+dg*dg+db*db)/3.0);
            double one=d<=tolerance?0:feather==0?1:Math.min(1,(d-tolerance)/feather);
            if(one<k)k=one;
        }
        return k;
    }
    @Override public boolean equals(Object o){return o instanceof ChromaKey k&&enabled==k.enabled&&rgb==k.rgb&&tolerance==k.tolerance&&feather==k.feather;}
    @Override public int hashCode(){return java.util.Objects.hash(enabled,rgb,tolerance,feather);}
}
