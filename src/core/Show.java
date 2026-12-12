import java.util.ArrayList;
import java.util.HashSet;
import java.util.List;

/**
 * Timelines (タイムライン): a BGM, sound effects, part motions, card switches and markers placed on one clock. A card
 * timeline belongs to its card and plays while the card is shown; a stack timeline belongs to the stack, keeps playing
 * across card changes and can switch cards. Immutable definitions in milliseconds; {@link ShowPlayer} plays them.
 * Separate from the card animations of {@link Timeline}, which keep working as before.
 */
final class Show {
    static final int MAX_SHOWS=64, MAX_SOUNDS=256, MAX_MOTIONS=16384, MAX_CUTS=1024, MAX_MARKERS=256, MAX_TEMPOS=256,
            MAX_TRACK_NAME=64, MAX_BEATS=16;
    static final double MIN_BPM=20, MAX_BPM=400;
    /** The most beats listed at once (the ruler of a long timeline at a small zoom asks for fewer). */
    static final int MAX_BEAT_LIST=65536;
    /**
     * The motions a timeline could have before December 2026. An older HyperZebra reads only that many and drops the rest,
     * so a stack with a longer timeline needs "bigTimelines" (StackFormat): it opens read-only there and loses nothing.
     */
    static final int OLD_MAX_MOTIONS=2048;
    /** Resource types a sound can use: an imported WAV, or a stack's 'snd '. */
    static final String WAV=TimelineAudio.TYPE, SND="SND";
    enum Start { MANUAL, OPEN_CARD, CLICK, OPEN_STACK }

    /**
     * A sound from {@code at} for {@code duration} ms (its length when it was placed). A named sound is on the track of that
     * name (the sounds of one name are one track: set the volume of track "歌" of animation "MV" of this stack to 0); it
     * sounds at volume % (0-100), panned from -100 (left) to 100 (right), faded in over fadeIn ms from its start and out over
     * fadeOut ms to its end (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2).
     */
    record Sound(String type,int resource,int at,int duration,String name,int volume,int pan,int fadeIn,int fadeOut) {
        Sound {
            if (!WAV.equals(type) && !SND.equals(type) || resource<-32768 || resource>32767 || at<0 || at>Timeline.MAX_MS
                    || duration<1 || duration>Timeline.MAX_MS) throw new IllegalArgumentException("Invalid timeline sound settings");
            name=name==null?"":name.strip();
            if (name.length()>MAX_TRACK_NAME || volume<0 || volume>100 || pan<-100 || pan>100 || fadeIn<0 || fadeOut<0)
                throw new IllegalArgumentException("Invalid timeline sound settings");
            fadeIn=Math.min(fadeIn,duration);
            fadeOut=Math.min(fadeOut,duration);
        }
        Sound(String type,int resource,int at,int duration) { this(type,resource,at,duration,"",100,0,0,0); }
        long endMs() { return (long)at+duration; }
        Sound at(int ms) { return new Sound(type,resource,ms,duration,name,volume,pan,fadeIn,fadeOut); }
        Sound mixed(String name,int volume,int pan,int fadeIn,int fadeOut) {
            return new Sound(type,resource,at,duration,name,volume,pan,fadeIn,fadeOut);
        }
        /** What a HyperZebra from before December 2026 reads the same: no track name, full volume, centre, no fades. */
        boolean plain() { return name.isEmpty() && volume==100 && pan==0 && fadeIn==0 && fadeOut==0; }
        /** On the track of this name (case ignored). */
        boolean on(String track) { return !name.isEmpty() && name.equalsIgnoreCase(track.strip()); }
    }
    /**
     * The tempo from {@code ms} on: beats a minute, and beats a bar. The first one's time is the start of bar 1 (time before
     * it is bar 0, a lead-in); each later one starts a new bar at its time.
     */
    record Tempo(int ms,double bpm,int beats) {
        Tempo {
            if (ms<0 || ms>Timeline.MAX_MS || !(bpm>=MIN_BPM && bpm<=MAX_BPM) || beats<1 || beats>MAX_BEATS)
                throw new IllegalArgumentException("Invalid tempo");
        }
        double beatMs() { return 60000.0/bpm; }
    }
    /** Where a time falls in the tempo: bar (1 for the first; 0 and less before it), beat in the bar (1 on), fraction of the beat. */
    record Beat(int bar,int beat,double fraction) {
        @Override public String toString() {
            double f=Math.floor(fraction*1000)/1000;
            return bar+","+beat+","+(f==Math.rint(f)?Long.toString((long)f):Double.toString(f));
        }
    }
    /** A track of keyframes on one card: 0 in a card timeline (its own card), the card's id in a stack timeline. */
    record Motion(int card,Timeline.Track track) {
        Motion { if (card<0 || track==null) throw new IllegalArgumentException("Invalid timeline motion"); }
        int firstMs() { return track.keys().get(0).ms(); }
        int lastMs() { return track.keys().get(track.keys().size()-1).ms(); }
    }
    /**
     * Go to the card with this id at this time (stack timelines), with a visual effect as the visual effect command
     * writes it after "visual effect" ("dissolve fast", "push left to black"), or "" for none.
     */
    record Cut(int ms,int card,String effect) {
        Cut {
            if (ms<0 || ms>Timeline.MAX_MS || card<1) throw new IllegalArgumentException("Invalid card switch");
            effect=effect==null?"":effect.strip().toLowerCase(java.util.Locale.ROOT);
            if (effect.length()>64 || !effect.matches("[a-z ]*")) throw new IllegalArgumentException("Invalid card switch");
        }
        Cut(int ms,int card) { this(ms,card,""); }
        Cut at(int time) { return new Cut(time,card,effect); }
        /** The script line the switch runs (its visual effect first). */
        String command() { return (effect.isEmpty()?"":"visual effect "+effect+"\n")+"go to card id "+card; }
    }

    /**
     * One timeline. {@code end} is -1 when the length follows the contents. Markers keep the order of the editor, which is
     * the order of markers at the same time. The tempo (by time, none or more) gives the ruler its bars and beats, the beat
     * of this stack, and the animationBeat messages.
     */
    record Def(String name,boolean stack,Start start,Timeline.Target source,boolean loop,int end,Sound bgm,
               List<Sound> sounds,List<Motion> motions,List<Cut> cuts,List<Timeline.Marker> markers,List<Tempo> tempo) {
        Def {
            name=name==null?"":name.strip();
            if (name.isEmpty() || name.length()>128) throw new IllegalArgumentException("Give the timeline a name.");
            if (start==null || stack!=(start==Start.OPEN_STACK || start==Start.MANUAL && stack)
                    || start==Start.CLICK && source==null || end<-1 || end==0 || end>Timeline.MAX_MS)
                throw new IllegalArgumentException("Invalid timeline settings");
            if (start!=Start.CLICK) source=null;
            sounds=List.copyOf(sounds);
            motions=List.copyOf(motions);
            cuts=new ArrayList<>(cuts);
            cuts.sort(java.util.Comparator.comparingInt(Cut::ms));
            cuts=List.copyOf(cuts);
            markers=List.copyOf(markers);
            List<Tempo> tempi=new ArrayList<>(tempo==null?List.of():tempo);
            tempi.sort(java.util.Comparator.comparingInt(Tempo::ms));
            for (int i=1;i<tempi.size();i++) if (tempi.get(i).ms()==tempi.get(i-1).ms()) throw new IllegalArgumentException("Invalid tempo");
            if (tempi.size()>MAX_TEMPOS) throw new IllegalArgumentException("The timeline has too many items.");
            tempo=List.copyOf(tempi);
            if (sounds.size()>MAX_SOUNDS || motions.size()>MAX_MOTIONS || cuts.size()>MAX_CUTS || markers.size()>MAX_MARKERS)
                throw new IllegalArgumentException("The timeline has too many items.");
            if (!stack && !cuts.isEmpty()) throw new IllegalArgumentException("Card switches belong in a stack timeline.");
            var seen=new HashSet<List<Object>>();
            for (Motion motion:motions) {
                if (stack!=(motion.card>0)) throw new IllegalArgumentException("Invalid timeline motion");
                Timeline.Property property=motion.track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:motion.track.property();
                // (an expression motion's expression is part of what it moves: aa and blink of one model are two)
                if (!seen.add(List.of(motion.card,motion.track.target(),property,motion.track.channel()==null?"":motion.track.channel())))
                    throw new IllegalArgumentException("The part already has a motion for that property.");
            }
        }
        Def(String name,boolean stack,Start start,Timeline.Target source,boolean loop,int end,Sound bgm,
            List<Sound> sounds,List<Motion> motions,List<Cut> cuts,List<Timeline.Marker> markers) {
            this(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers,List.of());
        }
        Def(String name,boolean stack) {
            this(name,stack,Start.MANUAL,null,false,-1,null,List.of(),List.of(),List.of(),List.of(),List.of());
        }
        /** The length: the end time when set, else up to the last item (at least 1 ms). */
        int duration() {
            if (end>0) return end;
            long last=1;
            if (bgm!=null) last=Math.max(last,bgm.endMs());
            for (Sound sound:sounds) last=Math.max(last,sound.endMs());
            for (Motion motion:motions) last=Math.max(last,motion.lastMs());
            for (Cut cut:cuts) last=Math.max(last,cut.ms);
            for (Timeline.Marker marker:markers) last=Math.max(last,marker.ms());
            return (int)Math.min(Timeline.MAX_MS,last);
        }
        boolean hasSound() { return bgm!=null || !sounds.isEmpty(); }
        /** More motions than an older HyperZebra reads (OLD_MAX_MOTIONS). */
        boolean big() { return motions.size()>OLD_MAX_MOTIONS; }
        List<Sound> allSounds() {
            if (bgm==null) return sounds;
            List<Sound> all=new ArrayList<>(sounds.size()+1);
            all.add(bgm);
            all.addAll(sounds);
            return all;
        }
        Def with(Start start,Timeline.Target source,boolean loop,int end) {
            return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers,tempo);
        }
        Def named(String name) { return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers,tempo); }
        Def withItems(Sound bgm,List<Sound> sounds,List<Motion> motions,List<Cut> cuts,List<Timeline.Marker> markers) {
            return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers,tempo);
        }
        Def withTempo(List<Tempo> tempo) {
            return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers,tempo);
        }
        /**
         * Uses what a HyperZebra from before December 2026 would play differently and lose when it saved: a tempo, or a sound
         * with a track name, a volume, a pan or fades. Such a stack needs "timelineMusic" (StackFormat).
         */
        boolean music() {
            if (!tempo.isEmpty() || bgm!=null && !bgm.plain()) return true;
            for (Sound sound:sounds) if (!sound.plain()) return true;
            return false;
        }
        /** Whether a motion moves a value added in December 2026 or uses the overshoot curve (StackFormat: timelineValues). */
        boolean addedValues() {
            for (Motion m:motions) if (m.track().added()) return true;
            return false;
        }
        /** Whether a sound is on the track of this name. */
        boolean hasTrack(String track) {
            for (Sound sound:allSounds()) if (sound.on(track)) return true;
            return false;
        }
        /** The names of the tracks, in the order of their first sounds. */
        List<String> trackNames() {
            List<String> names=new ArrayList<>();
            for (Sound sound:allSounds()) {
                if (sound.name().isEmpty()) continue;
                boolean seen=false;
                for (String name:names) if (name.equalsIgnoreCase(sound.name())) { seen=true; break; }
                if (!seen) names.add(sound.name());
            }
            return names;
        }

        /** Where this time (ms) falls in the tempo; null without one. */
        Beat beat(double ms) {
            if (tempo.isEmpty()) return null;
            Tempo first=tempo.get(0);
            if (ms<first.ms()) return beatIn(first,ms,1);
            int bars=1, i=0;
            for (;i+1<tempo.size() && tempo.get(i+1).ms()<=ms;i++) bars+=barsIn(i);
            return beatIn(tempo.get(i),ms,bars);
        }
        private static Beat beatIn(Tempo t,double ms,int firstBar) {
            double beats=(ms-t.ms())/t.beatMs();
            long k=(long)Math.floor(beats+1e-6);
            return new Beat(firstBar+(int)Math.floorDiv(k,(long)t.beats()),(int)Math.floorMod(k,(long)t.beats())+1,Math.max(0,beats-k));
        }
        /** The bars from tempo i to the next one: a bar cut short by the next tempo counts as one. */
        private int barsIn(int i) {
            Tempo t=tempo.get(i);
            double beats=(tempo.get(i+1).ms()-t.ms())/t.beatMs();
            return Math.max(1,(int)Math.ceil(beats/t.beats()-1e-3));
        }
        /**
         * The beats from fromMs to toMs (both included), divided into steps a beat (1 a beat, 2 halves, 4 quarters): each
         * {time ms (not rounded), bar, beat, step in the beat (0 on the beat)}. None without a tempo.
         */
        List<double[]> beats(double fromMs,double toMs,int steps) {
            List<double[]> out=new ArrayList<>();
            if (tempo.isEmpty() || toMs<fromMs) return out;
            steps=Math.max(1,Math.min(16,steps));
            int bars=1;
            for (int i=0;i<tempo.size();i++) {
                Tempo t=tempo.get(i);
                double step=t.beatMs()/steps, end=i+1<tempo.size()?tempo.get(i+1).ms():Double.POSITIVE_INFINITY;
                long k=i==0?(long)Math.floor((fromMs-t.ms())/step):Math.max(0,(long)Math.floor((fromMs-t.ms())/step));
                for (;;k++) {
                    double at=t.ms()+k*step;
                    if (at>toMs+1e-6 || at>=end-1e-6) break;
                    if (at<fromMs-1e-6) continue;
                    long beat=Math.floorDiv(k,(long)steps);
                    out.add(new double[]{at,bars+Math.floorDiv(beat,(long)t.beats()),Math.floorMod(beat,(long)t.beats())+1,Math.floorMod(k,(long)steps)});
                    if (out.size()>=MAX_BEAT_LIST) return out;
                }
                if (i+1<tempo.size()) bars+=barsIn(i);
                if (end>toMs) break;
            }
            return out;
        }
    }

    static Def find(List<Def> shows,String name) {
        if (name==null) return null;
        String wanted=name.strip();
        for (Def show:shows) if (show.name.equalsIgnoreCase(wanted)) return show;
        return null;
    }

    /** A pasted card's own timelines: references to a background that did not come along go; sounds stay in their stack. */
    static List<Def> pasted(List<Def> shows,int from,int to,boolean sameBackground,boolean sameStack) {
        if (shows.isEmpty() || sameBackground && sameStack && from==to) return shows;
        List<Def> result=new ArrayList<>();
        for (Def show:shows) {
            List<Motion> motions=new ArrayList<>();
            for (Motion motion:show.motions) {
                Timeline.Track track=motion.track;
                Timeline.Target target=Timeline.pastedTarget(track.target(),from,to,sameBackground);
                if (target==null) continue;
                Timeline.PathBinding path=track.path();
                if (path!=null) {
                    Timeline.Target guide=Timeline.pastedTarget(path.source(),from,to,sameBackground);
                    if (guide==null) continue;
                    path=new Timeline.PathBinding(guide,path.constantSpeed(),path.tangent(),path.x(),path.y());
                }
                motions.add(new Motion(motion.card,new Timeline.Track(target,track.property(),track.keys(),path,track.channel())));
            }
            Timeline.Target source=Timeline.pastedTarget(show.source,from,to,sameBackground);
            Start start=show.start==Start.CLICK && source==null?Start.MANUAL:show.start;
            try {
                result.add(new Def(show.name,false,start,source,show.loop,show.end,sameStack?show.bgm:null,
                    sameStack?show.sounds:List.of(),motions,List.of(),show.markers,show.tempo));
            } catch (IllegalArgumentException ignored) { /* nothing usable is left */ }
        }
        return List.copyOf(result);
    }

    // ------------------------------------------------------------------------------------------------- XML

    static void write(XmlOut out,List<Def> shows) throws XmlException {
        if (shows.isEmpty()) return;
        out.writeStartElement("shows");
        for (Def show:shows) {
            out.writeStartElement("show");
            out.writeAttribute("name",show.name);
            out.writeAttribute("scope",show.stack?"stack":"card");
            out.writeAttribute("start",show.start.name());
            if (show.loop) out.writeAttribute("loop","true");
            if (show.end>0) out.writeAttribute("end",Integer.toString(show.end));
            if (show.source!=null) {
                out.writeStartElement("source");
                show.source.write(out);
                out.writeEndElement();
            }
            for (Tempo tempo:show.tempo) {
                out.writeStartElement("tempo");
                out.writeAttribute("ms",Integer.toString(tempo.ms()));
                out.writeAttribute("bpm",number(tempo.bpm()));
                out.writeAttribute("beats",Integer.toString(tempo.beats()));
                out.writeEndElement();
            }
            if (show.bgm!=null) writeSound(out,"bgm",show.bgm);
            for (Sound sound:show.sounds) writeSound(out,"sound",sound);
            for (Motion motion:show.motions) {
                out.writeStartElement("motion");
                out.writeAttribute("card",Integer.toString(motion.card));
                Timeline.writeTrack(out,motion.track,"track");
                out.writeEndElement();
            }
            for (Cut cut:show.cuts) {
                out.writeStartElement("cut");
                out.writeAttribute("ms",Integer.toString(cut.ms));
                out.writeAttribute("card",Integer.toString(cut.card));
                if (!cut.effect.isEmpty()) out.writeAttribute("effect",cut.effect);
                out.writeEndElement();
            }
            for (Timeline.Marker marker:show.markers) {
                out.writeStartElement("marker");
                out.writeAttribute("ms",Integer.toString(marker.ms()));
                out.writeAttribute("name",marker.name());
                out.writeEndElement();
            }
            out.writeEndElement();
        }
        out.writeEndElement();
    }
    private static void writeSound(XmlOut out,String element,Sound sound) throws XmlException {
        out.writeStartElement(element);
        out.writeAttribute("type",sound.type);
        out.writeAttribute("resource",Integer.toString(sound.resource));
        out.writeAttribute("at",Integer.toString(sound.at));
        out.writeAttribute("duration",Integer.toString(sound.duration));
        if (!sound.name.isEmpty()) out.writeAttribute("name",sound.name);
        if (sound.volume!=100) out.writeAttribute("volume",Integer.toString(sound.volume));
        if (sound.pan!=0) out.writeAttribute("pan",Integer.toString(sound.pan));
        if (sound.fadeIn>0) out.writeAttribute("fadeIn",Integer.toString(sound.fadeIn));
        if (sound.fadeOut>0) out.writeAttribute("fadeOut",Integer.toString(sound.fadeOut));
        out.writeEndElement();
    }
    private static Sound readSound(XmlIn in) {
        try {
            return new Sound(Timeline.attr(in,"type",WAV),Timeline.integer(in,"resource",0),Timeline.integer(in,"at",0),
                Timeline.integer(in,"duration",0),Timeline.attr(in,"name",""),Timeline.integer(in,"volume",100),
                Timeline.integer(in,"pan",0),Timeline.integer(in,"fadeIn",0),Timeline.integer(in,"fadeOut",0));
        } catch (IllegalArgumentException ignored) { return null; }
    }
    /** A number as written: whole numbers without a point. */
    static String number(double value) {
        return value==Math.rint(value) && Math.abs(value)<1e15?Long.toString((long)value):Double.toString(value);
    }

    /** The definitions under a {@code <shows>} element; an invalid one is left out and the rest are kept. */
    static List<Def> read(XmlIn in) throws XmlException {
        List<Def> shows=new ArrayList<>();
        while (Timeline.child(in,"shows")) {
            if (!in.getLocalName().equals("show") || shows.size()==MAX_SHOWS) { in.skipElement(); continue; }
            String name=Timeline.attr(in,"name","");
            boolean stack=Timeline.attr(in,"scope","card").equals("stack");
            String start=Timeline.attr(in,"start","MANUAL");
            boolean loop=Boolean.parseBoolean(Timeline.attr(in,"loop","false"));
            int end=Timeline.integer(in,"end",-1);
            Timeline.Target source=null;
            Sound bgm=null;
            List<Sound> sounds=new ArrayList<>();
            List<Motion> motions=new ArrayList<>();
            List<Cut> cuts=new ArrayList<>();
            List<Timeline.Marker> markers=new ArrayList<>();
            List<Tempo> tempo=new ArrayList<>();
            while (Timeline.child(in,"show")) {
                switch (in.getLocalName()) {
                    case "tempo" -> {
                        try {
                            int ms=Timeline.integer(in,"ms",-1);
                            boolean taken=false;
                            for (Tempo t:tempo) taken|=t.ms()==ms;
                            if (!taken && tempo.size()<MAX_TEMPOS)
                                tempo.add(new Tempo(ms,Double.parseDouble(Timeline.attr(in,"bpm","")),Timeline.integer(in,"beats",4)));
                        } catch (IllegalArgumentException ignored) {}
                        in.skipElement();
                    }
                    case "source" -> { source=Timeline.Target.read(in); in.skipElement(); }
                    case "bgm" -> { bgm=readSound(in); in.skipElement(); }
                    case "sound" -> {
                        Sound sound=readSound(in);
                        if (sound!=null && sounds.size()<MAX_SOUNDS) sounds.add(sound);
                        in.skipElement();
                    }
                    case "motion" -> {
                        int card=Timeline.integer(in,"card",-1);
                        while (Timeline.child(in,"motion")) {
                            if (in.getLocalName().equals("track")) {
                                Timeline.Track track=Timeline.readTrack(in,"track");
                                if (track!=null && card>=0 && motions.size()<MAX_MOTIONS) motions.add(new Motion(card,track));
                            } else in.skipElement();
                        }
                    }
                    case "cut" -> {
                        try { if (cuts.size()<MAX_CUTS) cuts.add(new Cut(Timeline.integer(in,"ms",-1),Timeline.integer(in,"card",0),Timeline.attr(in,"effect",""))); }
                        catch (IllegalArgumentException ignored) {}
                        in.skipElement();
                    }
                    case "marker" -> {
                        try { if (markers.size()<MAX_MARKERS) markers.add(new Timeline.Marker(Timeline.integer(in,"ms",-1),Timeline.attr(in,"name",""))); }
                        catch (IllegalArgumentException ignored) {}
                        in.skipElement();
                    }
                    default -> in.skipElement();
                }
            }
            try {
                if (find(shows,name)==null)
                    shows.add(new Def(name,stack,Start.valueOf(start),source,loop,end,bgm,sounds,motions,cuts,markers,tempo));
            } catch (IllegalArgumentException ignored) { /* keep the rest of the card or stack */ }
        }
        return List.copyOf(shows);
    }
}
