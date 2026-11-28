/** Non-destructive RGB key, before scaling/filtering. Both players operate on these exact ARGB values. */
final class ChromaKey {
    static final ChromaKey NONE=new ChromaKey(false,0x00ff00,0,0);
    final boolean enabled;final int rgb,tolerance,feather;
    ChromaKey(boolean enabled,int rgb,int tolerance,int feather){this.enabled=enabled;this.rgb=rgb&0xffffff;this.tolerance=Math.max(0,Math.min(255,tolerance));this.feather=Math.max(0,Math.min(255,feather));}
    void apply(HzImage source,HzImage target){
        int r=rgb>>>16,g=rgb>>>8&255,b=rgb&255;
        for(int i=0;i<source.argb.length;i++){
            int p=source.argb[i],dr=(p>>>16&255)-r,dg=(p>>>8&255)-g,db=(p&255)-b;
            double d=Math.sqrt((dr*dr+dg*dg+db*db)/3.0);
            double k=d<=tolerance?0:feather==0?1:Math.min(1,(d-tolerance)/feather);
            target.argb[i]=((int)Math.round((p>>>24)*k)<<24)|(p&0xffffff);
        }
        target.repainted();
    }
    @Override public boolean equals(Object o){return o instanceof ChromaKey k&&enabled==k.enabled&&rgb==k.rgb&&tolerance==k.tolerance&&feather==k.feather;}
    @Override public int hashCode(){return java.util.Objects.hash(enabled,rgb,tolerance,feather);}
}
