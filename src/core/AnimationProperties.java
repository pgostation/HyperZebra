/** Minimal P0 presentation controls and P1 media transport. Times exposed to HyperTalk are milliseconds. */
final class AnimationProperties {
    static boolean isProperty(String p){return p.equals("animationloc")||p.equals("animationopacity")||p.equals("animationduration")||p.equals("animationreset")||p.equals("mediastate")||p.equals("mediatime")||p.equals("mediaduration")||p.equals("mediaerror")||p.equals("mediavolume")||p.equals("mediamuted");}
    static boolean supports(OObject p){return p instanceof OButton;}
    static String presented(OObject p,String property){
        if(!Timeline.Target.supports(p))return null;OCard cd=AnimationSession.displayedCard(p);
        if(cd==null || !(p instanceof OButton) && !cd.stack.animations.hasTimelinePose(cd))return null;
        if(!property.equals("loc")&&!property.equals("location")&&!property.equals("left")&&!property.equals("top")&&!property.equals("right")&&!property.equals("bottom")&&!property.equals("topleft")&&!property.equals("rect")&&!property.equals("rectangle"))return null;
        AnimationSession.Pose pose=cd.stack.animations.pose(p,cd);if(pose.dx==0&&pose.dy==0)return null;
        if (p instanceof OPanel panel) panel.getLeft();
        int l=p.left+pose.dx,t=p.top+pose.dy;
        return switch(property){case "loc","location" -> (l+p.width/2)+","+(t+p.height/2);case "left" -> ""+l;case "top" -> ""+t;case "right" -> ""+(l+p.width);case "bottom" -> ""+(t+p.height);case "topleft" -> l+","+t;default -> l+","+t+","+(l+p.width)+","+(t+p.height);};
    }
    /** animationLoc, animationOpacity, animationDuration, animationReset: the Timelines extension's (media…: the button's own) */
    private static void check(OObject p,String property) throws xTalkException {
        if(property.startsWith("animation")){OCard cd=AnimationSession.displayedCard(p);Extensions.check(cd==null?HZ.stack():cd.stack,Extensions.TIMELINE);}
    }
    static String get(OObject p,String property) throws xTalkException {
        check(p,property);
        OCard cd=AnimationSession.displayedCard(p);if(cd==null)throw new xTalkException("Animation requires a card");
        AnimationSession a=cd.stack.animations;AnimationSession.Pose pose=a.pose(p,cd);
        return switch(property){
            case "animationloc" -> (p.left+p.width/2+pose.dx)+","+(p.top+p.height/2+pose.dy);
            case "animationopacity" -> OShape.num(pose.alpha*100);
            case "animationduration" -> Long.toString(a.duration(p,cd)/1000);
            case "mediatime" -> Long.toString(a.mediaTime((OButton)p,cd)/1000);
            case "mediaduration" -> Long.toString(a.mediaDuration((OButton)p,cd)/1000);
            case "mediastate" -> a.mediaState((OButton)p,cd);
            case "mediaerror" -> a.mediaError((OButton)p,cd);
            case "mediavolume" -> ""+a.volume((OButton)p,cd);
            case "mediamuted" -> ""+a.muted((OButton)p,cd);
            default -> "false";
        };
    }
    static void set(OObject p,String property,String value) throws xTalkException {
        check(p,property);
        OCard cd=AnimationSession.displayedCard(p);if(cd==null)throw new xTalkException("Animation requires a card");
        AnimationSession a=cd.stack.animations;
        try {
            switch(property){
                case "animationloc": {String[] xy=value.split(",");if(xy.length!=2)throw new IllegalArgumentException();
                    a.tweenLoc(p,cd,Integer.parseInt(xy[0].trim()),Integer.parseInt(xy[1].trim()));break;}
                case "animationopacity": {double n=Double.parseDouble(value);if(!Double.isFinite(n)||n<0||n>100)throw new IllegalArgumentException();a.tweenOpacity(p,cd,(float)n/100);break;}
                case "animationduration": {long n=Long.parseLong(value);if(n<0||n>86400000)throw new IllegalArgumentException();a.duration(p,cd,n*1000);break;}
                case "animationreset": if(!value.equalsIgnoreCase("true"))throw new IllegalArgumentException();else a.resetPose(p,cd,true,true);break;
                case "mediastate": {String action=value.toLowerCase(java.util.Locale.ROOT).trim();if(!action.equals("playing")&&!action.equals("paused")&&!action.equals("stopped")&&!action.equals("rewind"))throw new IllegalArgumentException();a.control((OButton)p,cd,action);break;}
                case "mediatime": {long n=Long.parseLong(value);if(n<0||n>Long.MAX_VALUE/1000)throw new IllegalArgumentException();a.seek((OButton)p,cd,n*1000);break;}
                case "mediavolume": {int n=Integer.parseInt(value);if(n<0||n>100)throw new IllegalArgumentException();a.volume((OButton)p,cd,n,a.muted((OButton)p,cd));break;}
                case "mediamuted": {if(!value.equalsIgnoreCase("true")&&!value.equalsIgnoreCase("false"))throw new IllegalArgumentException();a.volume((OButton)p,cd,a.volume((OButton)p,cd),Boolean.parseBoolean(value));break;}
                default: throw new xTalkException("{0} is read-only",property);
            }
        }catch(IllegalArgumentException e){throw new xTalkException("Invalid value for {0}",property);}
        UiHost.get().animationChanged(cd.stack);
    }
}
