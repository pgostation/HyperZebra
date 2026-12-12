import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;

/** Immutable card timeline definitions. Milliseconds are stored independently of the player clock. */
final class Timeline {
    static final int MAX_MS = 86_400_000;
    static final int MAX_CLIPS = 128, MAX_TRACKS = 128, MAX_KEYS = 2048, MAX_MARKERS = 256;
    enum Trigger { SCRIPT, OPEN_CARD, OPEN_CARD_EACH, IDLE, MOUSE_UP }
    /** How a keyframe goes to the next: HOLD jumps there, EASE speeds up and slows down, EASE_IN only speeds up
     *  (starts slowly), EASE_OUT only slows down (arrives gently), OVERSHOOT goes a little past and comes back (December
     *  2026: an older HyperZebra reads it as LINEAR, so a timeline with it needs timelineValues). */
    enum Curve {
        HOLD, LINEAR, EASE, EASE_IN, EASE_OUT, OVERSHOOT;
        /** The part of the way covered at this part (0–1) of the time. */
        double apply(double t) {
            return switch (this) {
                case HOLD -> 0;
                case LINEAR -> t;
                case EASE -> t*t*(3 - 2*t);
                case EASE_IN -> t*t;
                case EASE_OUT -> t*(2 - t);
                // (an ease out with a 10 % overshoot: 0 and 1 at the ends exactly)
                case OVERSHOOT -> t <= 0 ? 0 : t >= 1 ? 1 : 1 + 2.70158*(t-1)*(t-1)*(t-1) + 1.70158*(t-1)*(t-1);
            };
        }
        /** A saved name; one this version does not know (from a later version) is linear. */
        static Curve parse(String name) {
            for (Curve curve : values()) if (curve.name().equals(name)) return curve;
            return LINEAR;
        }
    }
    /**
     * FILL and STROKE are a shape's fill and stroke colours: a key's x is the colour as an unsigned ARGB number
     * ({@link #argb}), and keys go from one colour to the next channel by channel (alpha too).
     */
    /**
     * POSITION3D and TURN3D move a 3D camera (VR-SPEC-ja.md §8; target type {@code node3d}, the camera node's id in the 3D
     * the card shows): POSITION3D is its place in metres (x, y, z), TURN3D its heading and pitch in degrees (x: turned to the
     * right from looking along -z, y: up). They replace where the camera is drawn from while the timeline plays and in a VR
     * export; the node itself keeps its own place.
     */
    /**
     * Added in December 2026 (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2; an older HyperZebra drops a track of one, so a timeline
     * with one needs timelineValues): TEXT_COLOR, a field's text colour (as FILL); BLUR to INVERT, the amount of that
     * display effect of a part or of the card (target type {@code card}: the card itself), in place of the amount its
     * effects give (or added to them); POSITION3D and TURN3D of any 3D node, not only a camera (TURN3D: heading, pitch and
     * roll, z); SCALE3D, a node's scale in % (x, y, z); LIGHT3D, a light's intensity; LIGHT_COLOR3D, a light's colour.
     * Then (§4.4, §4.5): RGBSHIFT to PIXELATE, the amount of a screen effect (ScreenEffects) as BLUR's; EXPRESSION3D, the
     * weight in % of one expression of a 3D model (the track's channel: a made figure's open, blink …, a file model's shape
     * key, VRM's aa, blink …); ICON, the icon a button shows (its id, held from key to key: frame-by-frame pictures).
     */
    enum Property {
        POSITION, ROTATION, SCALE, OPACITY, VISIBLE, PATH, FILL, STROKE, POSITION3D, TURN3D,
        TEXT_COLOR, BLUR, BRIGHTNESS, CONTRAST, SATURATE, HUE, GRAYSCALE, SEPIA, INVERT, SCALE3D, LIGHT3D, LIGHT_COLOR3D,
        EXPOSURE3D, CONTRAST3D, SATURATION3D, WARMTH3D, VIGNETTE3D, BLOOM3D,
        RGBSHIFT, GLITCH, SCANLINES, VIGNETTE, GRAIN, GLOW, ZOOMBLUR, PIXELATE, EXPRESSION3D, ICON;
        boolean colour() { return this==FILL || this==STROKE || this==TEXT_COLOR || this==LIGHT_COLOR3D; }
        boolean in3D() { return this==POSITION3D || this==TURN3D || this==SCALE3D || this==LIGHT3D || this==LIGHT_COLOR3D || this==EXPRESSION3D; }
        /** The amount of a display effect (VisualEffects; the screen effects of ScreenEffects but mirror) */
        boolean effect() { return ordinal()>=BLUR.ordinal() && ordinal()<=INVERT.ordinal() || ordinal()>=RGBSHIFT.ordinal() && ordinal()<=PIXELATE.ordinal(); }
        /** The amount of an effect that changes nothing (BLUR … PIXELATE: brightness 100, pixelate 1, the others 0) */
        double neutral() { return this==BRIGHTNESS || this==CONTRAST || this==SATURATE ? 100 : this==PIXELATE ? 1 : 0; }
        /** Held from key to key, never between them: VISIBLE, an icon */
        boolean held() { return this==VISIBLE || this==ICON; }
        /** A value of the card's 3D look (the stack's look3D values while the card is shown: SHADER-SPEC-ja.md §11) */
        boolean look() { return ordinal()>=EXPOSURE3D.ordinal() && ordinal()<=BLOOM3D.ordinal(); }
        /** The look's setting it changes (Look3D's key) */
        String lookKey() { return switch (this) { case EXPOSURE3D -> "exposure"; case CONTRAST3D -> "contrast"; case SATURATION3D -> "saturation";
            case WARMTH3D -> "warmth"; case VIGNETTE3D -> "vignette"; case BLOOM3D -> "bloom"; default -> null; }; }
        /** The effect's name as the effects property writes it */
        String effectName() { return name().toLowerCase(java.util.Locale.ROOT); }
        /** Not known to a HyperZebra before December 2026 */
        boolean added() { return ordinal()>=TEXT_COLOR.ordinal(); }
        /** The lowest and highest value of x (keys between them; a curve going past is held to them) */
        double[] range() {
            return switch (this) {
                case BLUR -> new double[]{0,32};
                case BRIGHTNESS, CONTRAST, SATURATE -> new double[]{0,400};
                case HUE -> new double[]{-360,360};
                case GRAYSCALE, SEPIA, INVERT, OPACITY, PATH -> new double[]{0,100};
                case SCALE -> new double[]{1,1000};
                case SCALE3D -> new double[]{1,100000};
                case LIGHT3D -> new double[]{0,100000};
                case EXPOSURE3D -> new double[]{-3,3};
                case CONTRAST3D -> new double[]{0.5,2};
                case SATURATION3D -> new double[]{0,2};
                case WARMTH3D -> new double[]{-1,1};
                case VIGNETTE3D -> new double[]{0,1};
                case BLOOM3D -> new double[]{0,4};
                case RGBSHIFT -> new double[]{0,50};
                case GLITCH, SCANLINES, VIGNETTE, GRAIN, GLOW, ZOOMBLUR, EXPRESSION3D -> new double[]{0,100};
                case PIXELATE -> new double[]{1,64};
                default -> null;
            };
        }
    }
    /** The target type of a 3D node (a camera, a model, a light). */
    static final String NODE3D="node3d";
    /** The target type of the card itself (its display effects): id 0. */
    static final String CARD="card";
    static final Target CARD_TARGET=new Target(0,CARD,0);
    /** A colour as a key value (its ARGB bits as an unsigned number). */
    static double argb(java.awt.Color c) { return c==null ? 0xFF000000L : c.getRGB() & 0xFFFFFFFFL; }
    /** The colour of a FILL or STROKE key value. */
    static java.awt.Color colour(double value) { return new java.awt.Color((int)(long)value,true); }

    /** Background ids distinguish equally numbered parts even when a card is moved to a different background. */
    record Target(int background, String type, int id) {
        static Target of(OObject object) {
            return new Target(object.parent instanceof OBackground ? object.parent.id : 0, object.objectType, object.id);
        }
        static boolean supports(OObject object) {
            return object instanceof OButton || object instanceof OField || object instanceof OShape || object instanceof OPanel || object instanceof OSprite;
        }
        OObject find(OCard card) {
            if (type.equals(CARD)) return card;
            OCardBase owner = background == 0 ? card : card.bg;
            if (owner == null || background != 0 && owner.id != background) return null;
            if (type.equals("panel")) return owner.panelById(id);
            if (type.equals("sprite")) return SpriteLayer.find(owner, Integer.toString(id), true); // (SPRITE-GAMELOOP-SPEC-ja.md §5.6)
            for (OObject part : owner.stacking())
                if (part.id == id && part.objectType.equals(type)) return part;
            return null;
        }
        void write(XmlOut out) throws XmlException {
            out.writeAttribute("background", Integer.toString(background));
            out.writeAttribute("type", type);
            out.writeAttribute("id", Integer.toString(id));
        }
        static Target read(XmlIn in) {
            return new Target(integer(in,"background",0), attr(in,"type",""), integer(in,"id",0));
        }
    }

    /** A keyframe: x and y, and z for a 3D position (0 otherwise). */
    record Key(int ms, double x, double y, double z, Curve curve) {
        Key {
            if (ms < 0 || ms > MAX_MS || !Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z))
                throw new IllegalArgumentException("Invalid keyframe");
        }
        Key(int ms, double x, double y, Curve curve) { this(ms,x,y,0,curve); }
    }
    record PathBinding(Target source, boolean constantSpeed, boolean tangent, double x, double y) {
        PathBinding {
            if (source==null || !source.type.equals("shape") || !Double.isFinite(x) || !Double.isFinite(y)
                    || Math.abs(x)>1_000_000 || Math.abs(y)>1_000_000) throw new IllegalArgumentException("Invalid motion path");
        }
    }
    /** The longest name of an expression track's channel */
    static final int MAX_CHANNEL=64;
    /** A track of a part's property; channel: an EXPRESSION3D track's expression (null for every other track) */
    record Track(Target target, Property property, List<Key> keys, PathBinding path, String channel) {
        Track(Target target,Property property,List<Key> keys) { this(target,property,keys,null,null); }
        Track(Target target,Property property,List<Key> keys,PathBinding path) { this(target,property,keys,path,null); }
        Track {
            if ((property==Property.PATH)!=(path!=null)) throw new IllegalArgumentException("Invalid motion path");
            if (channel!=null) channel=channel.strip();
            if ((property==Property.EXPRESSION3D)!=(channel!=null) || channel!=null && (channel.isEmpty() || channel.length()>MAX_CHANNEL))
                throw new IllegalArgumentException("An expression track needs the name of its expression");
            if (property==Property.ICON && !target.type.equals("button")) throw new IllegalArgumentException("Only buttons have an icon here");
            if ((property==Property.FILL || property==Property.STROKE) && !target.type.equals("shape")) throw new IllegalArgumentException("Only shapes have fill and stroke colours");
            if (property==Property.TEXT_COLOR && !target.type.equals("field")) throw new IllegalArgumentException("Only fields have a text colour here");
            if (property.in3D() != target.type.equals(NODE3D)) throw new IllegalArgumentException("Only a 3D node has a 3D position and turn");
            boolean card = target.type.equals(CARD);
            if (card ? !property.effect() && !property.look() : property.look())
                throw new IllegalArgumentException("A card's display effects and 3D look are what a timeline changes of it");
            keys = new ArrayList<>(keys);
            keys.sort(Comparator.comparingInt(Key::ms));
            if (keys.isEmpty() || keys.size() > MAX_KEYS) throw new IllegalArgumentException("Invalid keyframe count");
            int last = -1;
            for (Key key : keys) {
                if (key.ms <= last || !valid(property,key.x,key.y) || !validZ(property,key.z)) throw new IllegalArgumentException("Invalid or duplicate keyframe");
                last = key.ms;
            }
            keys = List.copyOf(keys);
        }
        private static boolean valid(Property property, double x, double y) {
            return switch (property) {
                case POSITION -> Math.abs(x) <= 1_000_000 && Math.abs(y) <= 1_000_000;
                case ROTATION -> Math.abs(x) <= 36_000;
                case SCALE -> x >= 1 && x <= 1000 && y >= 1 && y <= 1000;
                case OPACITY -> x >= 0 && x <= 100;
                case VISIBLE -> x == 0 || x == 1;
                case PATH -> x >= 0 && x <= 100;
                case FILL, STROKE -> x >= 0 && x <= 0xFFFFFFFFL && x == Math.rint(x);
                case POSITION3D -> Math.abs(x) <= 1_000_000 && Math.abs(y) <= 1_000_000;
                case TURN3D -> Math.abs(x) <= 36_000 && Math.abs(y) <= 90;
                case TEXT_COLOR, LIGHT_COLOR3D -> x >= 0 && x <= 0xFFFFFFFFL && x == Math.rint(x);
                case SCALE3D -> x >= 1 && x <= 100_000 && y >= 1 && y <= 100_000;
                case ICON -> Math.abs(x) <= Integer.MAX_VALUE && x == Math.rint(x);
                default -> { double[] r = property.range(); yield r != null && x >= r[0] && x <= r[1]; }
            };
        }
        private static boolean validZ(Property property, double z) {
            return switch (property) {
                case POSITION3D -> Math.abs(z) <= 1_000_000;
                case TURN3D -> Math.abs(z) <= 36_000;
                case SCALE3D -> z >= 1 && z <= 100_000;
                default -> z == 0;
            };
        }
        /** Whether the track uses what a HyperZebra before December 2026 drops or plays differently: an added property, or
         *  the OVERSHOOT curve (a motion of a 3D node that is not a camera it keeps, and does not play) */
        boolean added() {
            if (property.added()) return true;
            for (Key key : keys) if (key.curve == Curve.OVERSHOOT) return true;
            return false;
        }
        Key at(long us) {
            int low = 0, high = keys.size();
            while (low < high) {
                int mid = (low + high) / 2;
                if (keys.get(mid).ms * 1000L <= us) low = mid + 1; else high = mid;
            }
            Key a = keys.get(Math.max(0,low-1));
            if (low == 0 || low == keys.size() || property.held() || a.curve == Curve.HOLD
                    || us == a.ms * 1000L) return a;
            Key b = keys.get(low);
            double t = (us - a.ms * 1000L) / ((b.ms - a.ms) * 1000.0);
            t = a.curve.apply(t);
            if (property.colour()) return new Key((int)(us / 1000), mix((long)a.x,(long)b.x,Math.max(0,Math.min(1,t))), 0, a.curve);
            double x = a.x + (b.x - a.x)*t, y = a.y + (b.y - a.y)*t, z = a.z + (b.z - a.z)*t;
            double[] range = property.range();
            if (range != null) {
                // (OVERSHOOT goes past the last key: held to what the property can be)
                x = Math.max(range[0], Math.min(range[1], x));
                if (property == Property.SCALE || property == Property.SCALE3D) { y = Math.max(range[0], Math.min(range[1], y)); }
                if (property == Property.SCALE3D) z = Math.max(range[0], Math.min(range[1], z));
            }
            if (property == Property.TURN3D) y = Math.max(-90, Math.min(90, y));
            return new Key((int)(us / 1000), x, y, z, a.curve);
        }
        private static double mix(long a, long b, double t) {
            long result = 0;
            for (int shift = 0; shift < 32; shift += 8) {
                long from = a >>> shift & 255, to = b >>> shift & 255;
                result |= Math.max(0, Math.min(255, Math.round(from + (to - from)*t))) << shift;
            }
            return result;
        }
    }
    record Audio(int resource,int duration,int start,int compensation) {
        Audio {
            if (resource<1 || resource>32767 || duration<1 || duration>MAX_MS || start<0 || start>MAX_MS
                    || compensation < -5000 || compensation > 5000) throw new IllegalArgumentException("Invalid timeline sound settings");
        }
    }
    record Marker(int ms,String name) {
        Marker {
            name=name.strip();
            if (ms<0 || ms>MAX_MS || name.isEmpty() || name.length()>128) throw new IllegalArgumentException("Invalid timeline marker");
        }
    }
    record Clip(String name, int duration, int delay, int repeat, Trigger trigger, Target source, List<Track> tracks,
                Audio audio, List<Marker> markers) {
        Clip(String name,int duration,int delay,int repeat,Trigger trigger,Target source,List<Track> tracks) {
            this(name,duration,delay,repeat,trigger,source,tracks,null,List.of());
        }
        Clip {
            name = name.strip();
            if (name.isEmpty() || name.length() > 128 || duration < 1 || duration > MAX_MS || delay < 0
                    || delay > MAX_MS || repeat < 0 || repeat > 1000 || tracks.size() > MAX_TRACKS || tracks.isEmpty()
                    || trigger == Trigger.MOUSE_UP && source == null) throw new IllegalArgumentException("Invalid animation settings");
            var seen = new HashSet<List<Object>>();
            for (Track track : tracks)
                if (!seen.add(List.of(track.target,track.property==Property.PATH?Property.POSITION:track.property))
                        || track.keys.get(track.keys.size()-1).ms > duration)
                    throw new IllegalArgumentException("Duplicate track or keyframe after the end");
            tracks = List.copyOf(tracks);
            if (audio!=null && audio.start>=duration) throw new IllegalArgumentException("The sound must start before the first cycle ends.");
            if (markers.size()>MAX_MARKERS) throw new IllegalArgumentException("Too many timeline markers");
            List<Marker> ordered=new ArrayList<>(markers);
            ordered.sort(Comparator.comparingInt(Marker::ms));
            for (Marker marker : ordered)
                if (marker.ms>duration) throw new IllegalArgumentException("A marker is after the end of the animation.");
            markers=List.copyOf(ordered);
        }
        long cycle() { return duration * 1000L; }
        long end() { return repeat == 0 ? Long.MAX_VALUE : delay * 1000L + cycle()*repeat; }
        long audioStart() { return (delay+(long)audio.start)*1000; }
        long playbackEnd() { return audio==null?end():Math.min(end(),audioStart()+audio.duration*1000L); }
        long sample(long elapsed) {
            if (elapsed < delay * 1000L) return -1;
            if (elapsed >= end()) return cycle();
            return (elapsed - delay * 1000L) % cycle();
        }
        boolean targets(Target target) {
            for (Track track : tracks) if (track.target.equals(target)) return true;
            return false;
        }
    }

    static Clip find(List<Clip> clips, String name) {
        for (Clip clip : clips) if (clip.name.equalsIgnoreCase(name)) return clip;
        return null;
    }

    /** Card parts keep their ids on a pasted card. Only rewrite references to a copied background. */
    static List<Clip> pasted(List<Clip> clips,int from,int to,boolean sameBackground,boolean sameStack) {
        if (clips.isEmpty() || sameBackground && sameStack && from==to) return clips;
        List<Clip> result = new ArrayList<>();
        for (Clip clip : clips) {
            List<Track> tracks = new ArrayList<>();
            for (Track track : clip.tracks) {
                Target ref = pastedTarget(track.target,from,to,sameBackground);
                if (ref==null) continue;
                PathBinding path=track.path;
                if (path!=null) {
                    Target pathSource=pastedTarget(path.source,from,to,sameBackground);
                    if (pathSource==null) continue;
                    path=new PathBinding(pathSource,path.constantSpeed,path.tangent,path.x,path.y);
                }
                tracks.add(new Track(ref,track.property,track.keys,path,track.channel));
            }
            if (tracks.isEmpty()) continue;
            Target source = pastedTarget(clip.source,from,to,sameBackground);
            Trigger trigger = clip.trigger==Trigger.MOUSE_UP && source==null ? Trigger.SCRIPT : clip.trigger;
            result.add(new Clip(clip.name,clip.duration,clip.delay,clip.repeat,trigger,source,tracks,sameStack?clip.audio:null,clip.markers));
        }
        return List.copyOf(result);
    }
    static Target pastedTarget(Target ref,int from,int to,boolean sameBackground) {
        if (ref==null || ref.background==0) return ref;
        return sameBackground && ref.background==from ? new Target(to,ref.type,ref.id) : null;
    }

    static void write(XmlOut out,List<Clip> clips) throws XmlException {
        if (clips.isEmpty()) return;
        out.writeStartElement("timelines");
        for (Clip clip : clips) {
            out.writeStartElement("timeline");
            out.writeAttribute("name",clip.name);
            out.writeAttribute("duration",Integer.toString(clip.duration));
            out.writeAttribute("delay",Integer.toString(clip.delay));
            out.writeAttribute("repeat",Integer.toString(clip.repeat));
            out.writeAttribute("trigger",clip.trigger.name());
            if (clip.source != null) {
                out.writeStartElement("source");
                clip.source.write(out);
                out.writeEndElement();
            }
            if (clip.audio!=null) {
                out.writeStartElement("sound");
                out.writeAttribute("resource",Integer.toString(clip.audio.resource));
                out.writeAttribute("duration",Integer.toString(clip.audio.duration));
                out.writeAttribute("start",Integer.toString(clip.audio.start));
                out.writeAttribute("compensation",Integer.toString(clip.audio.compensation));
                out.writeEndElement();
            }
            for (Marker marker : clip.markers) {
                out.writeStartElement("marker");
                out.writeAttribute("ms",Integer.toString(marker.ms));
                out.writeAttribute("name",marker.name);
                out.writeEndElement();
            }
            for (Track track : clip.tracks) writeTrack(out,track,"track");
            out.writeEndElement();
        }
        out.writeEndElement();
    }

    /** One track as an element of this name; {@link #readTrack} reads it back (also used by {@link Show}). */
    static void writeTrack(XmlOut out,Track track,String element) throws XmlException {
        out.writeStartElement(element);
        track.target.write(out);
        out.writeAttribute("property",track.property.name());
        if (track.channel!=null) out.writeAttribute("channel",track.channel);
        if (track.path!=null) {
            out.writeStartElement("path");
            track.path.source.write(out);
            out.writeAttribute("constantSpeed",Boolean.toString(track.path.constantSpeed));
            out.writeAttribute("tangent",Boolean.toString(track.path.tangent));
            out.writeAttribute("x",Double.toString(track.path.x));
            out.writeAttribute("y",Double.toString(track.path.y));
            out.writeEndElement();
        }
        for (Key key : track.keys) {
            out.writeStartElement("key");
            out.writeAttribute("ms",Integer.toString(key.ms));
            out.writeAttribute("x",Double.toString(key.x));
            out.writeAttribute("y",Double.toString(key.y));
            if (key.z != 0) out.writeAttribute("z",Double.toString(key.z));
            out.writeAttribute("curve",key.curve.name());
            out.writeEndElement();
        }
        out.writeEndElement();
    }

    static List<Clip> read(XmlIn in) throws XmlException {
        List<Clip> clips = new ArrayList<>();
        while (child(in,"timelines")) {
            if (!in.getLocalName().equals("timeline") || clips.size() == MAX_CLIPS) { in.skipElement(); continue; }
            String name = attr(in,"name","");
            int duration = integer(in,"duration",-1), delay = integer(in,"delay",0), repeat = integer(in,"repeat",1);
            String trigger = attr(in,"trigger","SCRIPT");
            Target source = null;
            Audio audio = null;
            List<Marker> markers = new ArrayList<>();
            List<Track> tracks = new ArrayList<>();
            while (child(in,"timeline")) {
                switch (in.getLocalName()) {
                    case "source" -> { source = Target.read(in); in.skipElement(); }
                    case "sound" -> {
                        try {
                            audio=new Audio(integer(in,"resource",0),integer(in,"duration",0),integer(in,"start",0),integer(in,"compensation",0));
                        } catch (IllegalArgumentException ignored) {}
                        in.skipElement();
                    }
                    case "marker" -> {
                        if (markers.size()<MAX_MARKERS) try { markers.add(new Marker(integer(in,"ms",-1),attr(in,"name",""))); }
                        catch (IllegalArgumentException ignored) {}
                        in.skipElement();
                    }
                    case "track" -> {
                        if (tracks.size() == MAX_TRACKS) in.skipElement();
                        else {
                            Track track = readTrack(in);
                            if (track != null) tracks.add(track);
                        }
                    }
                    default -> in.skipElement();
                }
            }
            try {
                if (find(clips,name.strip()) == null) clips.add(new Clip(name,duration,delay,repeat,Trigger.valueOf(trigger),source,tracks,audio,markers));
            } catch (IllegalArgumentException ignored) { /* Preserve the rest of a card with invalid timeline data. */ }
        }
        return List.copyOf(clips);
    }

    private static Track readTrack(XmlIn in) throws XmlException { return readTrack(in,"track"); }
    static Track readTrack(XmlIn in,String element) throws XmlException {
        Target target = Target.read(in);
        String property = attr(in,"property","");
        String channel = in.getAttributeValue(null,"channel");
        List<Key> keys = new ArrayList<>();
        PathBinding path=null;
        while (child(in,element)) {
            if (in.getLocalName().equals("path")) {
                try {
                    path=new PathBinding(Target.read(in),Boolean.parseBoolean(attr(in,"constantSpeed","true")),
                        Boolean.parseBoolean(attr(in,"tangent","false")),Double.parseDouble(attr(in,"x","0")),Double.parseDouble(attr(in,"y","0")));
                } catch (IllegalArgumentException ignored) {}
            }
            if (in.getLocalName().equals("key") && keys.size() < MAX_KEYS) {
                try {
                    keys.add(new Key(integer(in,"ms",-1),Double.parseDouble(attr(in,"x","0")),
                        Double.parseDouble(attr(in,"y","0")),Double.parseDouble(attr(in,"z","0")),Curve.parse(attr(in,"curve","LINEAR"))));
                } catch (IllegalArgumentException ignored) { /* Skip the invalid key. */ }
            }
            in.skipElement();
        }
        try { return new Track(target,Property.valueOf(property),keys,path,channel); }
        catch (IllegalArgumentException ignored) { return null; }
    }

    static boolean child(XmlIn in,String parent) throws XmlException {
        while (in.hasNext()) {
            int event = in.next();
            if (event == XmlIn.START_ELEMENT) return true;
            if (event == XmlIn.END_ELEMENT && in.getLocalName().equals(parent)) return false;
        }
        return false;
    }
    static String attr(XmlIn in,String name,String fallback) {
        String value = in.getAttributeValue(null,name);
        return value == null ? fallback : value;
    }
    static int integer(XmlIn in,String name,int fallback) {
        try { return Integer.parseInt(attr(in,name,"")); }
        catch (NumberFormatException e) { return fallback; }
    }
}
