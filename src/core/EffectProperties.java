/** Shared script/UI entry point. Picture appearance belongs to the card, never its temporary OPicture wrapper. */
final class EffectProperties {
    static boolean supports(OObject o) { return o instanceof OStack || o instanceof OCardBase || o instanceof OPanel || o instanceof OButton || o instanceof OField || o instanceof OShape || o instanceof OPicture; }
    static boolean isProperty(String p) { return p.equals("effects")||p.equals("effectstrength")||p.equals("pictureeffects")||p.equals("pictureeffectstrength"); }
    static VisualEffects settings(OObject o,boolean picture) throws xTalkException {
        if(o instanceof OButton && ((OButton)o).viewOf!=null)o=((OButton)o).viewOf;
        if(o instanceof OField && ((OField)o).viewOf!=null)o=((OField)o).viewOf;
        if(o instanceof OPicture)return ((OPicture)o).parent.pictureEffects;
        if(picture){if(o instanceof OCardBase)return ((OCardBase)o).pictureEffects;throw new xTalkException("pictureEffects requires a card or background");}
        return o.effects;
    }
    static String get(OObject o,String p) throws xTalkException {
        VisualEffects fx=settings(o,p.startsWith("picture"));
        return p.endsWith("strength")?OShape.num(fx.strength):fx.text;
    }
    static void set(OObject o,String p,String value) throws xTalkException {
        boolean picture=o instanceof OPicture||p.startsWith("picture");
        VisualEffects old=settings(o,picture),next=p.endsWith("strength")?old.withStrength(value):VisualEffects.parse(value,old.strength);
        OObject owner=o instanceof OPicture?((OPicture)o).parent:o;
        OStack stack=owner instanceof OStack st?st:owner instanceof OCardBase base?base.stack
            :owner.parent instanceof OCardBase base?base.stack:null;
        if (!p.endsWith("strength")) {
            if (next.pixelScript()) Extensions.check(stack,Extensions.PIXELS); // (a pixel filter: Pixel Editing)
            next.validatePixelEffect(stack);
        }
        if(picture)((OCardBase)owner).pictureEffects=next;else owner.effects=next;
        if(owner instanceof OStack)((OStack)owner).changed=true;
        else if(owner instanceof OCardBase)((OCardBase)owner).changed=true;
        else if(owner.parent instanceof OCardBase)((OCardBase)owner.parent).changed=true;
        if (stack!=null && (old.pixelScript() || next.pixelScript())) UiHost.get().animationChanged(stack);
        UiHost.get().repaintCardPane();
    }
}
