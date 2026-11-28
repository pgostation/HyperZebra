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
    static final int MAX_SHOWS=64, MAX_SOUNDS=256, MAX_MOTIONS=2048, MAX_CUTS=1024, MAX_MARKERS=256;
    /** Resource types a sound can use: an imported WAV, or a stack's 'snd '. */
    static final String WAV=TimelineAudio.TYPE, SND="SND";
    enum Start { MANUAL, OPEN_CARD, CLICK, OPEN_STACK }

    /** A sound from {@code at} for {@code duration} ms (its length when it was placed). */
    record Sound(String type,int resource,int at,int duration) {
        Sound {
            if (!WAV.equals(type) && !SND.equals(type) || resource<-32768 || resource>32767 || at<0 || at>Timeline.MAX_MS
                    || duration<1 || duration>Timeline.MAX_MS) throw new IllegalArgumentException("Invalid timeline sound settings");
        }
        long endMs() { return (long)at+duration; }
        Sound at(int ms) { return new Sound(type,resource,ms,duration); }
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
     * the order of markers at the same time.
     */
    record Def(String name,boolean stack,Start start,Timeline.Target source,boolean loop,int end,Sound bgm,
               List<Sound> sounds,List<Motion> motions,List<Cut> cuts,List<Timeline.Marker> markers) {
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
            if (sounds.size()>MAX_SOUNDS || motions.size()>MAX_MOTIONS || cuts.size()>MAX_CUTS || markers.size()>MAX_MARKERS)
                throw new IllegalArgumentException("The timeline has too many items.");
            if (!stack && !cuts.isEmpty()) throw new IllegalArgumentException("Card switches belong in a stack timeline.");
            var seen=new HashSet<List<Object>>();
            for (Motion motion:motions) {
                if (stack!=(motion.card>0)) throw new IllegalArgumentException("Invalid timeline motion");
                Timeline.Property property=motion.track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:motion.track.property();
                if (!seen.add(List.of(motion.card,motion.track.target(),property)))
                    throw new IllegalArgumentException("The part already has a motion for that property.");
            }
        }
        Def(String name,boolean stack) {
            this(name,stack,Start.MANUAL,null,false,-1,null,List.of(),List.of(),List.of(),List.of());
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
        List<Sound> allSounds() {
            if (bgm==null) return sounds;
            List<Sound> all=new ArrayList<>(sounds.size()+1);
            all.add(bgm);
            all.addAll(sounds);
            return all;
        }
        Def with(Start start,Timeline.Target source,boolean loop,int end) {
            return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers);
        }
        Def named(String name) { return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers); }
        Def withItems(Sound bgm,List<Sound> sounds,List<Motion> motions,List<Cut> cuts,List<Timeline.Marker> markers) {
            return new Def(name,stack,start,source,loop,end,bgm,sounds,motions,cuts,markers);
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
                motions.add(new Motion(motion.card,new Timeline.Track(target,track.property(),track.keys(),path)));
            }
            Timeline.Target source=Timeline.pastedTarget(show.source,from,to,sameBackground);
            Start start=show.start==Start.CLICK && source==null?Start.MANUAL:show.start;
            try {
                result.add(new Def(show.name,false,start,source,show.loop,show.end,sameStack?show.bgm:null,
                    sameStack?show.sounds:List.of(),motions,List.of(),show.markers));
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
        out.writeEndElement();
    }
    private static Sound readSound(XmlIn in) {
        try {
            return new Sound(Timeline.attr(in,"type",WAV),Timeline.integer(in,"resource",0),Timeline.integer(in,"at",0),
                Timeline.integer(in,"duration",0));
        } catch (IllegalArgumentException ignored) { return null; }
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
            while (Timeline.child(in,"show")) {
                switch (in.getLocalName()) {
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
                    shows.add(new Def(name,stack,Start.valueOf(start),source,loop,end,bgm,sounds,motions,cuts,markers));
            } catch (IllegalArgumentException ignored) { /* keep the rest of the card or stack */ }
        }
        return List.copyOf(shows);
    }
}
