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
     *  (starts slowly), EASE_OUT only slows down (arrives gently). */
    enum Curve {
        HOLD, LINEAR, EASE, EASE_IN, EASE_OUT;
        /** The part of the way covered at this part (0–1) of the time. */
        double apply(double t) {
            return switch (this) {
                case HOLD -> 0;
                case LINEAR -> t;
                case EASE -> t*t*(3 - 2*t);
                case EASE_IN -> t*t;
                case EASE_OUT -> t*(2 - t);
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
    enum Property {
        POSITION, ROTATION, SCALE, OPACITY, VISIBLE, PATH, FILL, STROKE;
        boolean colour() { return this==FILL || this==STROKE; }
    }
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
            return object instanceof OButton || object instanceof OField || object instanceof OShape || object instanceof OPanel;
        }
        OObject find(OCard card) {
            OCardBase owner = background == 0 ? card : card.bg;
            if (owner == null || background != 0 && owner.id != background) return null;
            if (type.equals("panel")) return owner.panelById(id);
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

    record Key(int ms, double x, double y, Curve curve) {
        Key {
            if (ms < 0 || ms > MAX_MS || !Double.isFinite(x) || !Double.isFinite(y))
                throw new IllegalArgumentException("Invalid keyframe");
        }
    }
    record PathBinding(Target source, boolean constantSpeed, boolean tangent, double x, double y) {
        PathBinding {
            if (source==null || !source.type.equals("shape") || !Double.isFinite(x) || !Double.isFinite(y)
                    || Math.abs(x)>1_000_000 || Math.abs(y)>1_000_000) throw new IllegalArgumentException("Invalid motion path");
        }
    }
    record Track(Target target, Property property, List<Key> keys, PathBinding path) {
        Track(Target target,Property property,List<Key> keys) { this(target,property,keys,null); }
        Track {
            if ((property==Property.PATH)!=(path!=null)) throw new IllegalArgumentException("Invalid motion path");
            if (property.colour() && !target.type.equals("shape")) throw new IllegalArgumentException("Only shapes have fill and stroke colours");
            keys = new ArrayList<>(keys);
            keys.sort(Comparator.comparingInt(Key::ms));
            if (keys.isEmpty() || keys.size() > MAX_KEYS) throw new IllegalArgumentException("Invalid keyframe count");
            int last = -1;
            for (Key key : keys) {
                if (key.ms <= last || !valid(property,key.x,key.y)) throw new IllegalArgumentException("Invalid or duplicate keyframe");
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
            };
        }
        Key at(long us) {
            int low = 0, high = keys.size();
            while (low < high) {
                int mid = (low + high) / 2;
                if (keys.get(mid).ms * 1000L <= us) low = mid + 1; else high = mid;
            }
            Key a = keys.get(Math.max(0,low-1));
            if (low == 0 || low == keys.size() || property == Property.VISIBLE || a.curve == Curve.HOLD
                    || us == a.ms * 1000L) return a;
            Key b = keys.get(low);
            double t = (us - a.ms * 1000L) / ((b.ms - a.ms) * 1000.0);
            t = a.curve.apply(t);
            if (property.colour()) return new Key((int)(us / 1000), mix((long)a.x,(long)b.x,t), 0, a.curve);
            return new Key((int)(us / 1000), a.x + (b.x - a.x)*t, a.y + (b.y - a.y)*t, a.curve);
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
                tracks.add(new Track(ref,track.property,track.keys,path));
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
                        Double.parseDouble(attr(in,"y","0")),Curve.parse(attr(in,"curve","LINEAR"))));
                } catch (IllegalArgumentException ignored) { /* Skip the invalid key. */ }
            }
            in.skipElement();
        }
        try { return new Track(target,Property.valueOf(property),keys,path); }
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
