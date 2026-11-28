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
    private static final int CUES_PER_TICK=128, MIXES_KEPT=3;
    private final OStack stack;
    private Run cardRun, stackRun, preview;
    private long order;
    private final Map<Show.Def,TimelineAudio.Wave> mixes=new LinkedHashMap<>(4,0.75f,true);
    private record CachedPath(MotionPath.Geometry geometry,MotionPath path) {}
    private final Map<Timeline.Target,CachedPath> paths=new HashMap<>();

    /** A card switch (card &gt; 0) or a marker, in the order they are handled: by time, switches first, markers as edited. */
    private record Cue(int ms,int card,Timeline.Marker marker,String command) {}

    private final class Run {
        final Show.Def def;
        /** The card a card timeline belongs to; 0 for a stack timeline. */
        final int card;
        final List<Cue> cues=new ArrayList<>();
        final long durationUs;
        final Map<List<Object>,EnumSet<Timeline.Property>> overridden=new HashMap<>();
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
            for (Show.Cut cut:def.cuts()) cues.add(new Cue(cut.ms(),cut.card(),null,cut.command()));
            for (Timeline.Marker marker:def.markers()) cues.add(new Cue(marker.ms(),0,marker,null));
            // A stable sort: switches before markers at the same time, markers in the editor's order.
            cues.sort((a,b)->a.ms!=b.ms?Integer.compare(a.ms,b.ms):Boolean.compare(a.card==0,b.card==0));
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

    private TimelineAudio.Wave mix(Show.Def def) throws IOException {
        TimelineAudio.Wave wave=mixes.get(def);
        if (wave==null && !mixes.containsKey(def)) {
            wave=ShowMix.mix(stack,def);
            mixes.put(def,wave);
            while (mixes.size()>MIXES_KEPT) mixes.remove(mixes.keySet().iterator().next());
        }
        return wave;
    }
    /** The output from the run's time; none past the end of the mix, for a silent run, or one without sound. */
    private void openAudio(Run run) {
        run.closeAudio();
        if (run.silent || !run.def.hasSound()) return;
        try {
            TimelineAudio.Wave wave=mix(run.def);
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
            for (Show.Motion motion:run.def.motions()) {
                Timeline.Track track=motion.track();
                if (motion.card()!=motionCard || !track.target().equals(target) || time<motion.firstMs()*1000L) continue;
                Timeline.Property affected=track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:track.property();
                var skipped=run.overridden.get(List.of(card.id,target));
                if (skipped!=null && skipped.contains(affected)) continue;
                if (part==null) part=new EnumMap<>(Timeline.Property.class);
                TimelinePlayer.sampleTrack(track,time,part,guide->path(card,guide));
            }
        }
        return part;
    }
    /** A script set this property of the part: the timelines leave it alone until they are played or sought again. */
    public boolean override(OCard card,Timeline.Target target,Timeline.Property property) {
        boolean changed=false;
        for (Run run:new Run[]{stackRun,cardRun}) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            int motionCard=run.card==0?card.id:0;
            for (Show.Motion motion:run.def.motions()) {
                Timeline.Property affected=motion.track().property()==Timeline.Property.PATH?Timeline.Property.POSITION:motion.track().property();
                if (motion.card()==motionCard && affected==property && motion.track().target().equals(target))
                    changed|=run.overridden.computeIfAbsent(List.of(card.id,target),k->EnumSet.noneOf(Timeline.Property.class)).add(property);
            }
        }
        return changed;
    }
    /** Whether a timeline moves a part of this card. */
    public boolean moves(OCard card) {
        for (Run run:preview!=null?new Run[]{preview}:new Run[]{stackRun,cardRun}) {
            if (run==null || run.card!=0 && run.card!=card.id) continue;
            int motionCard=run.card==0?card.id:0;
            for (Show.Motion motion:run.def.motions()) if (motion.card()==motionCard) return true;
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
