import java.io.IOException;
import java.util.ArrayList;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Plays timelines ({@link Show}): at most one card timeline (of the card shown) and one stack timeline at a time. Each has
 * its own clock: with sound, the position the audio output reports (it waits while the output starts or the browser waits
 * for a click, and goes on from the end of the mix on the monotonic clock); without, the monotonic clock. Card switches and
 * markers are queued as ordinary messages during normal playback only. Owned by {@link AnimationSession}, whose lock
 * guards it; a stack that has no timeline never makes one play, so it opens no output.
 */
final class ShowPlayer implements Timelines.StackPlayer {
    private static final int CUES_PER_TICK=128, MIXES_KEPT=3, ANALYSES_KEPT=6;
    private final OStack stack;
    private Run cardRun, stackRun, preview;
    private long order;
    /** Mixes by timeline and the track levels they were made with. */
    private final Map<List<Object>,TimelineAudio.Wave> mixes=new LinkedHashMap<>(4,0.75f,true);
    /** The tracks' levels the scripts set, by timeline (levelKey) and track (ShowMix.key): kept while the stack is open. */
    private final Map<String,Map<String,ShowMix.Level>> levels=new HashMap<>();
    private final ShowMix.Sources sources=new ShowMix.Sources();
    /** Analyses by timeline, levels and track ("" for the whole mix). */
    private final Map<List<Object>,AudioAnalysis> analyses=new LinkedHashMap<>(4,0.75f,true);
    private record CachedPath(MotionPath.Geometry geometry,MotionPath path) {}
    /** A part on a card as a motion names it: card 0 in a card timeline, the card's id in a stack timeline. */
    private record PartKey(int card,Timeline.Target target) {}
    private final Map<Timeline.Target,CachedPath> paths=new HashMap<>();

    /** A card switch (card &gt; 0), a beat or a marker, in the order they are handled: by time, switches, then beats, then markers
     *  as edited. */
    private record Cue(int ms,int card,Timeline.Marker marker,String command,Show.Beat beat) {
        int kind() { return card>0?0:beat!=null?1:2; }
    }

    private final class Run {
        final Show.Def def;
        /** The card a card timeline belongs to; 0 for a stack timeline. */
        final int card;
        final List<Cue> cues=new ArrayList<>();
        final long durationUs;
        final Map<List<Object>,EnumSet<Timeline.Property>> overridden=new HashMap<>();
        /** Each part's motions in the timeline's order, and the cards they are on: a frame looks up a part's own motions
         *  instead of going through all of them for every part (a timeline can have thousands: lyrics a character each). */
        final Map<PartKey,Show.Motion[]> byPart=new HashMap<>();
        final java.util.Set<Integer> motionCards=new java.util.HashSet<>();
        long elapsed, anchor, mixEndUs=-1, order;
        boolean playing, finished, silent;
        /** Changes on stop and seek: cues queued before then are dropped when they come up. */
        volatile long generation;
        int cue;
        TimelineAudio audio;
        String error="";

        Run(Show.Def def,int card) {
            this.def=def;
            this.card=card;
            durationUs=def.duration()*1000L;
            for (Show.Cut cut:def.cuts()) cues.add(new Cue(cut.ms(),cut.card(),null,cut.command(),null));
            for (Timeline.Marker marker:def.markers()) cues.add(new Cue(marker.ms(),0,marker,null,null));
            // A beat at a time rounded to the ms, as the ruler shows it (the beats of the tempo, up to the end).
            for (double[] beat:def.beats(0,def.duration(),1))
                cues.add(new Cue((int)Math.round(beat[0]),0,null,null,new Show.Beat((int)beat[1],(int)beat[2],0)));
            Map<PartKey,List<Show.Motion>> parts=new HashMap<>();
            for (Show.Motion motion:def.motions()) {
                parts.computeIfAbsent(new PartKey(motion.card(),motion.track().target()),k->new ArrayList<>(4)).add(motion);
                motionCards.add(motion.card());
            }
            parts.forEach((part,motions)->byPart.put(part,motions.toArray(new Show.Motion[0])));
            // A stable sort: switches, beats, markers at the same time; markers in the editor's order.
            cues.sort((a,b)->a.ms!=b.ms?Integer.compare(a.ms,b.ms):Integer.compare(a.kind(),b.kind()));
        }
        long time(long now) {
            if (!playing) return elapsed;
            if (audio!=null) {
                if (audio.state().equals("playing")) return Math.min(durationUs,Math.max(elapsed,audio.timeUs()));
                return elapsed;
            }
            return Math.min(durationUs,elapsed+Math.max(0,now-anchor));
        }
        void closeAudio() {
            if (audio!=null) { audio.close(); audio=null; }
        }
        void skipCues() {
            cue=0;
            while (cue<cues.size() && cues.get(cue).ms*1000L<=elapsed) cue++;
        }
        String status() {
            if (!error.isEmpty()) return "unavailable";
            if (finished) return "finished";
            if (!playing) return "paused";
            if (audio==null) return "playing";
            return switch (audio.state()) {
                case "playing", "ended" -> "playing";
                case "blocked" -> "blocked";
                case "unavailable" -> "unavailable";
                default -> "buffering";
            };
        }
    }

    ShowPlayer(OStack stack) { this.stack=stack; }

    private static long now() { return Platform.get().nanoTime()/1000; }

    public void clear() {
        for (Run run:new Run[]{cardRun,stackRun,preview}) if (run!=null) { run.closeAudio(); run.generation++; }
        cardRun=stackRun=preview=null;
        mixes.clear();
        analyses.clear();
        sources.clear();
        levels.clear();
        paths.clear();
    }
    public boolean active() { return cardRun!=null || stackRun!=null || preview!=null; }
    public boolean running() { return cardRun!=null && cardRun.playing || stackRun!=null && stackRun.playing; }

    /** The card shown is now this one: a card timeline of another card stops (the stack timeline goes on). */
    public void cardShown(int id,int transitionSource) {
        if (cardRun!=null && cardRun.card!=id && cardRun.card!=transitionSource) stop(cardRun);
        paths.clear();
    }

    // ------------------------------------------------------------------------------------------------- transport

    private Run runOf(Show.Def def,int card) {
        Run run=def.stack()?stackRun:cardRun;
        return run!=null && run.def.equals(def) && run.card==card ? run : null;
    }
    private void install(Run run) {
        Run old=run.def.stack()?stackRun:cardRun;
        if (old!=null && old!=run) stop(old);
        if (run.def.stack()) stackRun=run; else cardRun=run;
    }
    private void stop(Run run) {
        run.closeAudio();
        run.playing=false;
        run.generation++;
        if (run==cardRun) cardRun=null;
        if (run==stackRun) stackRun=null;
    }

    /**
     * play (silent: without its sound), pause, stop, seek (to us), time, status, error, of a card timeline of this card
     * (card = its id) or a stack timeline (card = 0).
     */
    public String control(Show.Def def,int card,String action,long us,boolean silent) {
        Run run=runOf(def,card);
        long now=now();
        switch (action) {
            case "status":
                if (run!=null) advance(run,now,true);
                return run==null?"stopped":run.status();
            case "error": return run==null?"":run.error;
            case "time":
                if (run!=null) advance(run,now,true);
                return Long.toString(run==null?0:run.time(now)/1000);
            case "stop":
                if (run!=null) stop(run);
                return "";
            case "pause":
                if (run!=null && run.playing) {
                    advance(run,now,true);
                    run.elapsed=run.time(now);
                    run.playing=false;
                    run.closeAudio();
                }
                return "";
            case "seek": {
                if (run==null) { run=new Run(def,card); install(run); }
                run.closeAudio();
                run.playing=false;
                run.finished=false;
                run.error="";
                run.elapsed=Math.max(0,Math.min(us,run.durationUs));
                run.generation++;
                run.overridden.clear();
                run.skipCues();
                run.order=++order;
                return "";
            }
            case "play": {
                if (run==null) { run=new Run(def,card); install(run); }
                run.overridden.clear();
                run.order=++order;
                if (run.playing) return "";
                if (run.finished || run.elapsed>=run.durationUs) {
                    run.elapsed=0;
                    run.cue=0;
                    run.finished=false;
                }
                run.silent=silent;
                run.error="";
                run.playing=true;
                run.anchor=now;
                openAudio(run);
                return "";
            }
            default: return "";
        }
    }

    private static String levelKey(Show.Def def,int card) { return (def.stack()?"stack ":"card "+card+" ")+ShowMix.key(def.name()); }
    /** The levels the scripts set for the tracks of this timeline (empty when none). */
    private Map<String,ShowMix.Level> levelsOf(Show.Def def,int card) {
        Map<String,ShowMix.Level> set=levels.get(levelKey(def,card));
        return set==null?Map.of():set;
    }
    private TimelineAudio.Wave mix(Show.Def def,int card) throws IOException {
        Map<String,ShowMix.Level> set=levelsOf(def,card);
        List<Object> key=List.of(def,set);
        TimelineAudio.Wave wave=mixes.get(key);
        if (wave==null && !mixes.containsKey(key)) {
            wave=ShowMix.mix(stack,def,set,sources);
            mixes.put(key,wave);
            while (mixes.size()>MIXES_KEPT) mixes.remove(mixes.keySet().iterator().next());
        }
        return wave;
    }
    /** The output from the run's time; none past the end of the mix, for a silent run, or one without sound. */
    private void openAudio(Run run) {
        run.closeAudio();
        if (run.silent || !run.def.hasSound()) return;
        try {
            TimelineAudio.Wave wave=mix(run.def,run.card);
            if (wave==null) return;
            run.mixEndUs=wave.durationUs();
            if (run.elapsed>=run.mixEndUs) return;
            run.audio=UiHost.get().openTimelineWave(stack,wave);
            run.audio.play(run.elapsed);
        } catch (IOException | RuntimeException failure) {
            run.closeAudio();
            run.error=failure.getMessage()==null||failure.getMessage().isEmpty()?"Timeline audio output is unavailable.":failure.getMessage();
            run.playing=false;
        }
    }

    // ------------------------------------------------------------------------------------------------- the clock

    /** Moves the run's time on, handles its end (a loop starts again) and, in normal playback, queues its cues. */
    private void advance(Run run,long now,boolean cues) {
        if (!run.playing) return;
        if (run.audio!=null) {
            switch (run.audio.state()) {
                case "playing" -> run.elapsed=Math.max(run.elapsed,Math.min(run.durationUs,run.audio.timeUs()));
                case "ended" -> {
                    run.elapsed=Math.max(run.elapsed,Math.min(run.durationUs,run.mixEndUs));
                    run.closeAudio();
                }
                case "unavailable" -> {
                    run.error=run.audio.error().isEmpty()?"Timeline audio output is unavailable.":run.audio.error();
                    run.closeAudio();
                    run.playing=false;
                    return;
                }
                default -> {} // starting, buffering, or the browser waiting for a click: the timeline waits
            }
            run.anchor=now;
        } else {
            run.elapsed=Math.min(run.durationUs,run.elapsed+Math.max(0,now-run.anchor));
            run.anchor=now;
        }
        if (cues) queueCues(run);
        if (run.elapsed<run.durationUs) return;
        if (run.def.loop()) {
            // The cues up to the end of this pass first, then the sound, the motions and the cues from the start.
            if (!cues) run.skipCues();
            run.elapsed=0;
            run.cue=0;
            run.anchor=now;
            openAudio(run);
            if (cues) queueCues(run);
        } else {
            run.elapsed=run.durationUs;
            run.playing=false;
            run.finished=true;
            run.closeAudio();
        }
    }

    private void queueCues(Run run) {
        for (int count=0;count<CUES_PER_TICK && run.cue<run.cues.size() && run.cues.get(run.cue).ms*1000L<=run.elapsed;count++) {
            Cue cue=run.cues.get(run.cue++);
            final long generation=run.generation;
            final Run owner=run;
            java.util.function.BooleanSupplier valid=()->owner.generation==generation && (owner==cardRun || owner==stackRun)
                && HZ.stack()==stack && stack.curCard!=null && (owner.card==0 || stack.curCard.id==owner.card);
            if (cue.card>0) {
                // Already there (a loop's switch back to the first card): nothing to do.
                final int to=cue.card;
                TTalk.queueTimelineCue(()->valid.getAsBoolean() && stack.curCard.id!=to,null,null,null,cue.command);
            } else {
                OObject receiver=run.card==0?stack:stack.curCard;
                if (cue.beat!=null) {
                    // Only to a handler there is (a message ten times a second would fill the message watcher).
                    TTalk.queueTimelineCue(()->valid.getAsBoolean() && TTalk.handlerInPath(receiver,"animationbeat"),receiver,"animationBeat",
                        new String[]{run.def.name(),Integer.toString(cue.beat.bar()),Integer.toString(cue.beat.beat())},null);
                    continue;
                }
                TTalk.queueTimelineCue(valid,receiver,"animationMarker",
                    new String[]{run.def.name(),cue.marker.name(),Integer.toString(cue.marker.ms())},null);
            }
        }
    }

    /** One frame: true while a timeline plays (its motions may move). */
    public boolean tick() {
        long now=now();
        boolean running=false;
        for (Run run:new Run[]{stackRun,cardRun}) {
            if (run==null) continue;
            advance(run,now,true);
            running|=run.playing;
        }
        return running;
    }

    // ------------------------------------------------------------------------------------------------- motions

    /** A still frame of this timeline at this time in place of the others (the editor's preview), or none (null). */
    public void preview(Show.Def def,int card,long us) {
        if (def==null) { preview=null; return; }
        preview=new Run(def,def.stack()?0:card);
        preview.elapsed=Math.max(0,Math.min(us,preview.durationUs));
        preview.order=Long.MAX_VALUE;
    }

    /** The values the timelines give this part on this card now; null when none moves it. */
    public EnumMap<Timeline.Property,Timeline.Key> values(OCard card,Timeline.Target target) {
        if (card==null) return null;
        Run[] runs=preview!=null?new Run[]{preview}:new Run[]{stackRun,cardRun};
        if (runs.length==2 && runs[0]!=null && runs[1]!=null && runs[0].order>runs[1].order) runs=new Run[]{runs[1],runs[0]};
        EnumMap<Timeline.Property,Timeline.Key> part=null;
        long now=now();
        for (Run run:runs) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            long time=run.time(now);
            int motionCard=run.card==0?card.id:0;
            Show.Motion[] own=run.byPart.get(new PartKey(motionCard,target));
            if (own==null) continue;
            var skipped=run.overridden.isEmpty()?null:run.overridden.get(List.of(card.id,target));
            for (Show.Motion motion:own) {
                Timeline.Track track=motion.track();
                if (time<motion.firstMs()*1000L) continue;
                Timeline.Property affected=track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:track.property();
                if (skipped!=null && skipped.contains(affected)) continue;
                if (part==null) part=new EnumMap<>(Timeline.Property.class);
                TimelinePlayer.sampleTrack(track,time,part,guide->path(card,guide));
            }
        }
        return part;
    }
    /** The expression weights (channel: weight in %) the timelines give this 3D node on this card now; null when none */
    public Map<String,Double> expressions(OCard card,Timeline.Target target) {
        if (card==null) return null;
        Run[] runs=preview!=null?new Run[]{preview}:new Run[]{stackRun,cardRun};
        if (runs.length==2 && runs[0]!=null && runs[1]!=null && runs[0].order>runs[1].order) runs=new Run[]{runs[1],runs[0]};
        Map<String,Double> out=null;
        long now=now();
        for (Run run:runs) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            long time=run.time(now);
            Show.Motion[] own=run.byPart.get(new PartKey(run.card==0?card.id:0,target));
            if (own==null) continue;
            for (Show.Motion motion:own) {
                Timeline.Track track=motion.track();
                if (track.property()!=Timeline.Property.EXPRESSION3D || time<motion.firstMs()*1000L) continue;
                if (out==null) out=new java.util.TreeMap<>();
                out.put(track.channel(),track.at(time).x());
            }
        }
        return out;
    }
    public Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> valuesOfType(OCard card,String type) {
        if (card==null) return null;
        Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> out=null;
        for (Run run:preview!=null?new Run[]{preview}:new Run[]{stackRun,cardRun}) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            int motionCard=run.card==0?card.id:0;
            for (PartKey key:run.byPart.keySet()) {
                if (key.card()!=motionCard || !key.target().type().equals(type)) continue;
                if (out==null) out=new HashMap<>();
                if (!out.containsKey(key.target())) {
                    EnumMap<Timeline.Property,Timeline.Key> v=values(card,key.target());
                    if (v!=null) out.put(key.target(),v);
                }
            }
        }
        return out==null || out.isEmpty()?null:out;
    }
    /** A script set this property of the part: the timelines leave it alone until they are played or sought again. */
    public boolean override(OCard card,Timeline.Target target,Timeline.Property property) {
        boolean changed=false;
        for (Run run:new Run[]{stackRun,cardRun}) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            Show.Motion[] own=run.byPart.get(new PartKey(run.card==0?card.id:0,target));
            if (own==null) continue;
            for (Show.Motion motion:own) {
                Timeline.Property affected=motion.track().property()==Timeline.Property.PATH?Timeline.Property.POSITION:motion.track().property();
                if (affected==property)
                    changed|=run.overridden.computeIfAbsent(List.of(card.id,target),k->EnumSet.noneOf(Timeline.Property.class)).add(property);
            }
        }
        return changed;
    }
    /** Whether a timeline moves a part of this card. */
    public boolean moves(OCard card) {
        for (Run run:preview!=null?new Run[]{preview}:new Run[]{stackRun,cardRun}) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            if (run.motionCards.contains(run.card==0?card.id:0)) return true;
        }
        return false;
    }
    private MotionPath path(OCard card,Timeline.Target target) {
        if (!(target.find(card) instanceof OShape shape) || shape.kind.equals("text")) return null;
        MotionPath.Geometry geometry=MotionPath.Geometry.of(shape);
        CachedPath cached=paths.get(target);
        if (cached==null || !cached.geometry.equals(geometry)) {
            cached=new CachedPath(geometry,MotionPath.from(shape));
            paths.put(target,cached);
        }
        return cached.path;
    }

    // ------------------------------------------------------------------------------------------------- tracks, beats, analysis

    public String track(Show.Def def,int card,String track,String property,Integer value) {
        String key=levelKey(def,card), name=ShowMix.key(track);
        Map<String,ShowMix.Level> set=levels.get(key);
        ShowMix.Level level=set==null?null:set.get(name);
        if (level==null) level=ShowMix.Level.FULL;
        if (value==null) return Integer.toString(property.equals("pan")?level.pan():level.volume());
        ShowMix.Level changed=property.equals("pan")?new ShowMix.Level(level.volume(),value):new ShowMix.Level(value,level.pan());
        if (changed.equals(level)) return "";
        Map<String,ShowMix.Level> next=new HashMap<>(set==null?Map.of():set);
        if (changed.equals(ShowMix.Level.FULL)) next.remove(name); else next.put(name,changed);
        if (next.isEmpty()) levels.remove(key); else levels.put(key,Map.copyOf(next));
        // Heard from where it is now: the playing output is mixed again and opened at its time.
        Run run=runOf(def,card);
        if (run!=null && run.playing) {
            long now=now();
            advance(run,now,true);
            if (run.playing && run.audio!=null) openAudio(run);
        }
        return "";
    }

    public String beat(int card) {
        Run run=card==0?stackRun:cardRun!=null && cardRun.card==card?cardRun:null;
        if (run==null) return "";
        Show.Beat beat=run.def.beat(run.time(now())/1000.0);
        return beat==null?"":beat.toString();
    }

    public String audio(String kind,String track,int n) {
        Run[] runs={stackRun,cardRun};
        if (stackRun!=null && cardRun!=null && cardRun.order>stackRun.order) runs=new Run[]{cardRun,stackRun};
        boolean any=false;
        long now=now();
        for (Run run:runs) {
            if (run==null || run.finished || !run.def.hasSound()) continue;
            any=true;
            if (track!=null && !run.def.hasTrack(track)) continue;
            AudioAnalysis analysis;
            try { analysis=analysis(run,track); }
            catch (IOException | RuntimeException e) { return Timelines.silence(kind,n); }
            int hop=analysis.hop(run.time(now));
            return switch (kind) {
                case "level" -> Integer.toString(analysis.level(hop));
                case "onset" -> Integer.toString(analysis.onset(hop));
                default -> {
                    StringBuilder b=new StringBuilder();
                    for (int v:analysis.bands(hop,n)) b.append(b.length()==0?"":",").append(v);
                    yield b.toString();
                }
            };
        }
        return any && track!=null?null:Timelines.silence(kind,n);
    }
    private AudioAnalysis analysis(Run run,String track) throws IOException {
        Map<String,ShowMix.Level> set=levelsOf(run.def,run.card);
        List<Object> key=List.of(run.def,set,track==null?"":ShowMix.key(track));
        AudioAnalysis analysis=analyses.get(key);
        if (analysis==null) {
            analysis=new AudioAnalysis(ShowMix.signal(stack,run.def,track,set,sources,AudioAnalysis.RATE));
            analyses.put(key,analysis);
            while (analyses.size()>ANALYSES_KEPT) analyses.remove(analyses.keySet().iterator().next());
        }
        return analysis;
    }

    // ------------------------------------------------------------------------------------------------- events

    /** An ordinary message reached the card or a part: the timeline set to start on it is asked to play. */
    public boolean event(String message,OObject receiver,OCard cd) {
        Show.Def chosen=null;
        int card=cd.id;
        if (receiver==cd && message.equalsIgnoreCase("openCard")) {
            for (Show.Def def:cd.shows) if (def.start()==Show.Start.OPEN_CARD) { chosen=def; break; }
        } else if (receiver==cd && message.equalsIgnoreCase("openStack")) {
            for (Show.Def def:stack.shows) if (def.start()==Show.Start.OPEN_STACK) { chosen=def; card=0; break; }
        } else if (message.equalsIgnoreCase("mouseUp") && Timeline.Target.supports(receiver)
                && (receiver.parent==cd || receiver.parent==cd.bg)) {
            Timeline.Target source=Timeline.Target.of(receiver);
            Timeline.Target panel=receiver.panel()==null?null:Timeline.Target.of(receiver.panel());
            for (Show.Def def:cd.shows)
                if (def.start()==Show.Start.CLICK && (def.source().equals(source) || def.source().equals(panel))) { chosen=def; break; }
        }
        if (chosen==null) return false;
        Run run=runOf(chosen,card);
        // Started again from the beginning, as a fresh opening or click does.
        if (run!=null) stop(run);
        control(chosen,card,"play",0,false);
        return true;
    }
}
