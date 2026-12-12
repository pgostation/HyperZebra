import java.util.ArrayList;
import java.util.List;

/**
 * Keyframes put on the beats of a timeline's tempo (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2 「拍に合わせる」): on each beat of a
 * pattern (every beat, beats 1 and 3, beats 2 and 4, the half beats between, the first beat of each bar) between two bars,
 * a key of the peak value exactly at the beat (its time rounded to the millisecond), and one back at the rest value: half
 * way to the next beat of the pattern for a pulse (eased: it swells and comes back), nine tenths of the way for a flash
 * (fast at first: it lights up and fades). The rest key holds until the next beat.
 */
final class BeatPreset {
    private BeatPreset() {}

    enum Pattern { EVERY_BEAT, ODD_BEATS, EVEN_BEATS, OFF_BEATS, BAR_HEADS }
    enum Shape { PULSE, FLASH }

    /** The beats of the pattern (ms, rounded) from the first bar to the last (inclusive); end: the next one after them. */
    record Times(int[] at,int end) {}

    static Times times(Show.Def def,Pattern pattern,int firstBar,int lastBar) {
        List<Integer> at=new ArrayList<>();
        int end=-1;
        List<double[]> beats=def.beats(0,Timeline.MAX_MS,pattern==Pattern.OFF_BEATS?2:1);
        for (double[] b:beats) {
            int bar=(int)b[1], beat=(int)b[2], step=(int)b[3];
            boolean in=switch (pattern) {
                case EVERY_BEAT -> step==0;
                case ODD_BEATS -> step==0 && beat%2==1;
                case EVEN_BEATS -> step==0 && beat%2==0;
                case OFF_BEATS -> step==1;
                case BAR_HEADS -> step==0 && beat==1;
            };
            if (!in || bar<firstBar) continue;
            int ms=(int)Math.round(b[0]);
            if (bar>lastBar) { end=ms; break; }
            if (at.isEmpty() || at.get(at.size()-1)<ms) at.add(ms);
        }
        int[] out=at.stream().mapToInt(Integer::intValue).toArray();
        if (end<0 && out.length>0) {
            // past the last beat listed: as far again as the gap before it (or a beat of the tempo there)
            int last=out[out.length-1];
            end=out.length>1?last+(last-out[out.length-2]):last+(int)Math.round(beatMs(def,last));
        }
        return new Times(out,end);
    }
    private static double beatMs(Show.Def def,int ms) {
        double beat=500;
        boolean first=true;
        for (Show.Tempo t:def.tempo()) { if (first || t.ms()<=ms) beat=t.beatMs(); first=false; }
        return beat;
    }

    /** The keys of one value: x, and y (and z) the same for a scale (a 3D size) */
    static List<Timeline.Key> keys(Times times,Shape shape,Timeline.Property property,double rest,double peak) {
        List<Timeline.Key> out=new ArrayList<>();
        int[] at=times.at();
        for (int i=0;i<at.length;i++) {
            int beat=at[i], next=i+1<at.length?at[i+1]:times.end();
            out.add(key(property,beat,peak,shape==Shape.PULSE?Timeline.Curve.EASE:Timeline.Curve.EASE_OUT));
            int gap=next-beat;
            if (gap<2) continue;
            int back=beat+Math.max(1,Math.min(gap-1,(int)Math.round(gap*(shape==Shape.PULSE?0.5:0.9))));
            out.add(key(property,back,rest,Timeline.Curve.HOLD));
        }
        return out;
    }
    private static Timeline.Key key(Timeline.Property property,int ms,double value,Timeline.Curve curve) {
        double y=property==Timeline.Property.SCALE || property==Timeline.Property.SCALE3D?value:0;
        double z=property==Timeline.Property.SCALE3D?value:0;
        return new Timeline.Key(ms,value,y,z,curve);
    }

    /** keys put into a motion's: those of the motion from the first new key to the last go, the others stay */
    static List<Timeline.Key> merged(List<Timeline.Key> existing,List<Timeline.Key> keys) {
        if (keys.isEmpty()) return new ArrayList<>(existing);
        int from=keys.get(0).ms(), to=keys.get(keys.size()-1).ms();
        List<Timeline.Key> out=new ArrayList<>();
        for (Timeline.Key k:existing) if (k.ms()<from || k.ms()>to) out.add(k);
        out.addAll(keys);
        out.sort(java.util.Comparator.comparingInt(Timeline.Key::ms));
        return out;
    }

    /** The values a beat moves for the property, and the first rest and peak offered: {rest, peak} */
    static boolean beatable(Timeline.Property p) {
        return switch (p) {
            case POSITION, PATH, VISIBLE, POSITION3D, TURN3D, EXPRESSION3D, ICON -> false;
            default -> !p.colour();
        };
    }
    static double[] defaults(Timeline.Property p) {
        return switch (p) {
            case SCALE, SCALE3D -> new double[]{100,110};
            case OPACITY -> new double[]{100,40};
            case ROTATION -> new double[]{0,8};
            case BRIGHTNESS -> new double[]{100,160};
            case CONTRAST -> new double[]{100,140};
            case SATURATE -> new double[]{100,170};
            case BLUR -> new double[]{0,4};
            case HUE -> new double[]{0,40};
            case GRAYSCALE, SEPIA, INVERT -> new double[]{0,100};
            case LIGHT3D -> new double[]{1,3};
            case EXPOSURE3D -> new double[]{0,0.6};
            case CONTRAST3D -> new double[]{1,1.3};
            case SATURATION3D -> new double[]{1,1.5};
            case WARMTH3D -> new double[]{0,0.4};
            case VIGNETTE3D -> new double[]{0,0.6};
            case BLOOM3D -> new double[]{0,1.5};
            case RGBSHIFT -> new double[]{0,8};
            case GLITCH -> new double[]{0,60};
            case SCANLINES, GRAIN, ZOOMBLUR -> new double[]{0,40};
            case VIGNETTE -> new double[]{0,60};
            case GLOW -> new double[]{0,80};
            case PIXELATE -> new double[]{1,12};
            default -> new double[]{0,100};
        };
    }
}
