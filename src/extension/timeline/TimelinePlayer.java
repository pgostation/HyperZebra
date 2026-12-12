import java.io.IOException;
import java.util.EnumMap;
import java.util.EnumSet;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/** Per-card transport, held values, sound clocks and ordered marker delivery. */
final class TimelinePlayer implements Timelines.CardPlayer {
    private static final int MARKERS_PER_TICK = 128;

    private static final class Run {
        final Timeline.Clip clip;
        final Map<Timeline.Target,EnumSet<Timeline.Property>> overridden = new HashMap<>();
        long elapsed, anchor, cycle;
        long sourceUs=-1;
        int marker;
        boolean playing;
        TimelineAudio audio;
        String error="";

        Run(Timeline.Clip clip) { this.clip=clip; }
        long wallTime(long now) { return Math.min(clip.playbackEnd(),elapsed+Math.max(0,now-anchor)); }
        long time(long now) { return playing && clip.audio()==null ? wallTime(now) : elapsed; }

        void advance(OCard card,long now) {
            if (!playing || clip.audio()==null) return;
            long start=clip.audioStart(), end=clip.playbackEnd();
            if (audio==null) {
                long next=wallTime(now);
                if (next<start) return;
                // A delayed start waits for the first sample; it does not skip speech if a frame was late.
                elapsed=Math.max(elapsed,start);
                try {
                    audio=UiHost.get().openTimelineAudio(card.stack,clip.audio());
                    if (sourceUs<0) sourceUs=elapsed-start;
                    audio.play(sourceUs);
                } catch (IOException | RuntimeException e) {
                    error=e.getMessage()==null?"Timeline audio output is unavailable.":e.getMessage();
                    pause(now);
                }
                return;
            }
            switch (audio.state()) {
                case "unavailable" -> {
                    error=audio.error().isEmpty()?"Timeline audio output is unavailable.":audio.error();
                    pause(now);
                }
                case "ended" -> { elapsed=end; pause(now); }
                case "playing" -> {
                    readAudioTime();
                    if (elapsed>=end && (end==clip.end() || start+sourceUs>=end)) pause(now);
                }
                default -> {} // Seeking, buffering and autoplay rejection retain the previous sample.
            }
        }

        long current(long now) {
            if (!playing || clip.audio()==null || audio!=null) return time(now);
            return Math.min(clip.audioStart(),wallTime(now));
        }
        private void readAudioTime() {
            sourceUs=audio.timeUs();
            long visual=clip.audioStart()+sourceUs+clip.audio().compensation()*1000L;
            elapsed=Math.min(clip.playbackEnd(),Math.max(elapsed,visual));
        }
        void pause(long now) {
            if (audio!=null && audio.state().equals("playing")) readAudioTime();
            elapsed=current(now);
            playing=false;
            closeAudio();
        }
        void closeAudio() {
            if(audio!=null) { audio.close(); audio=null; }
        }
        boolean finished(long now) {
            long end=clip.playbackEnd();
            return current(now)>=end && (clip.audio()==null || !playing);
        }
        void start(long now) {
            anchor=now;
            playing=true;
            error="";
        }
        long markerTime() {
            if (clip.markers().isEmpty() || clip.repeat()!=0 && cycle>=clip.repeat()) return Long.MAX_VALUE;
            return clip.delay()*1000L+cycle*clip.cycle()+clip.markers().get(marker).ms()*1000L;
        }
        private void nextMarker() {
            if (++marker==clip.markers().size()) { marker=0; cycle++; }
        }
        void skipMarkers(long us) {
            marker=0;
            cycle=Math.max(0,us-clip.delay()*1000L)/clip.cycle();
            while (markerTime()<=us) nextMarker();
        }
        void emitMarkers(OCard card,long now) {
            long time=current(now);
            for (int count=0;count<MARKERS_PER_TICK && markerTime()<=time;count++) {
                Timeline.Marker reached=clip.markers().get(marker);
                TTalk.CallMessage("animationMarker",new String[]{clip.name(),reached.name(),Integer.toString(reached.ms())},card);
                nextMarker();
            }
        }
    }

    private record CachedPath(MotionPath.Geometry geometry, MotionPath path) {}
    private final Map<Timeline.Clip,Run> runs = new LinkedHashMap<>();
    private final Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> values = new HashMap<>();
    private final Map<Timeline.Target,CachedPath> paths = new HashMap<>();
    private List<Timeline.Clip> definitions = List.of();
    private Run preview;
    private long evaluated = -1;
    private boolean idleStarted;
    private final java.util.Set<Timeline.Clip> started = new java.util.HashSet<>();

    public void definitions(List<Timeline.Clip> clips) {
        if (definitions==clips) return;
        definitions=clips;
        runs.entrySet().removeIf(e -> {
            if (clips.contains(e.getKey())) return false;
            e.getValue().closeAudio();
            return true;
        });
        started.retainAll(clips);
        invalidatePaths();
    }
    public void leave(long now) {
        for (Run run : runs.values()) run.pause(now);
        clearPreview();
        idleStarted=false;
        invalidatePaths();
    }
    public void close() {
        for(Run run:runs.values()) run.closeAudio();
        clearPreview();
    }
    void invalidatePaths() {
        paths.clear();
        evaluated=-1;
    }
    public boolean event(Timeline.Trigger trigger,Timeline.Target source,Timeline.Target panel,long now) {
        if (trigger==Timeline.Trigger.IDLE) {
            if (idleStarted) return false;
            idleStarted=true;
        }
        boolean changed=false;
        for (Timeline.Clip clip : definitions) {
            if (clip.trigger()!=trigger && !(trigger==Timeline.Trigger.OPEN_CARD && clip.trigger()==Timeline.Trigger.OPEN_CARD_EACH)) continue;
            if (trigger==Timeline.Trigger.MOUSE_UP && !clip.source().equals(source) && !clip.source().equals(panel)) continue;
            if ((clip.trigger()==Timeline.Trigger.OPEN_CARD || clip.trigger()==Timeline.Trigger.IDLE) && !started.add(clip)) continue;
            Run run=new Run(clip);
            start(run,now);
            promote(run);
            changed=true;
        }
        return changed;
    }
    public String control(Timeline.Clip clip,String action,long us,long now) {
        Run run=runs.get(clip);
        if (action.equals("status")) {
            if (run==null) return "stopped";
            if (!run.error.isEmpty()) return "unavailable";
            if (run.finished(now)) return "finished";
            if (!run.playing) return "paused";
            if (run.audio==null) return "playing";
            String state=run.audio.state();
            return state.equals("paused")||state.equals("ended")?"buffering":state;
        }
        if (action.equals("error")) return run==null?"":run.error;
        if (action.equals("time")) return Long.toString(run==null?0:run.current(now)/1000);
        if (action.equals("reset")) {
            if (run!=null) run.closeAudio();
            runs.remove(clip);
        } else if (action.equals("pause") || action.equals("stop")) {
            if (run!=null) {
                run.pause(now);
                run.skipMarkers(run.elapsed);
            }
        } else {
            if (run==null) run=new Run(clip);
            run.overridden.clear();
            if (action.equals("seek")) {
                run.pause(now);
                run.elapsed=Math.min(us,clip.playbackEnd());
                run.sourceUs=-1;
                run.skipMarkers(run.elapsed);
            } else if (!run.playing) {
                if (run.finished(now)) { run.elapsed=0; run.sourceUs=-1; run.cycle=0; run.marker=0; }
                start(run,now);
            }
            promote(run);
        }
        evaluated=-1;
        return "";
    }
    private void start(Run next,long now) {
        if (next.clip.audio()!=null) {
            // A card has one soundtrack at a time. Other timed clips keep running.
            for (Run run : runs.values()) if (run!=next && run.clip.audio()!=null && run.playing) run.pause(now);
            if (preview!=null && preview!=next && preview.clip.audio()!=null) preview.pause(now);
        }
        next.start(now);
    }
    private void promote(Run run) {
        Run prior=runs.remove(run.clip);
        if (prior!=null && prior!=run) prior.closeAudio();
        runs.put(run.clip,run);
        evaluated=-1;
    }
    private void clearPreview() {
        if (preview!=null) preview.closeAudio();
        preview=null;
        evaluated=-1;
    }
    public void preview(Timeline.Clip clip,long us,boolean play,long now) {
        clearPreview();
        if (clip!=null) {
            preview=new Run(clip);
            preview.elapsed=Math.min(us,clip.playbackEnd());
            if (play && !preview.finished(now)) start(preview,now);
        }
    }
    public long previewTime(long now) { return preview==null?-1:preview.current(now); }
    public String previewError() { return preview==null?"":preview.error; }
    public boolean active() {
        return !runs.isEmpty() || preview!=null;
    }

    public void writeReplay(java.io.DataOutputStream out,long now) throws IOException {
        out.writeBoolean(idleStarted);
        out.writeInt(started.size());
        for (var clip:started) out.writeUTF(clip.name());
        out.writeInt(runs.size());
        for (Run run:runs.values()) {
            out.writeUTF(run.clip.name());
            out.writeLong(run.current(now));
            out.writeLong(run.sourceUs);
            out.writeBoolean(run.playing);
            out.writeInt(run.overridden.size());
            for (var entry:run.overridden.entrySet()) {
                Timeline.Target target=entry.getKey();
                out.writeInt(target.background());
                out.writeUTF(target.type());
                out.writeInt(target.id());
                int bits=0;
                for (var property:entry.getValue()) bits|=1<<property.ordinal();
                out.writeInt(bits);
            }
        }
    }

    public void readReplay(java.io.DataInputStream in,long now) throws IOException {
        idleStarted=in.readBoolean();
        int seen=AnimationSession.replayCount(in,Timeline.MAX_CLIPS);
        for (int i=0;i<seen;i++) {
            Timeline.Clip clip=replayClip(in.readUTF());
            if (clip!=null) started.add(clip);
        }
        int count=AnimationSession.replayCount(in,Timeline.MAX_CLIPS);
        for (int i=0;i<count;i++) {
            Timeline.Clip clip=replayClip(in.readUTF());
            long elapsed=AnimationSession.replayTime(in), source=in.readLong();
            boolean playing=in.readBoolean();
            Run run=clip==null?null:new Run(clip);
            if (run!=null) {
                run.elapsed=Math.min(elapsed,clip.playbackEnd());
                run.sourceUs=Math.max(-1,Math.min(AnimationSession.MAX_REPLAY_TIME,source));
                run.skipMarkers(run.elapsed);
                if (playing && run.elapsed<clip.playbackEnd()) run.start(now);
            }
            int overrides=AnimationSession.replayCount(in,65536);
            for (int j=0;j<overrides;j++) {
                var target=new Timeline.Target(in.readInt(),in.readUTF(),in.readInt());
                int bits=in.readInt();
                if (run!=null) {
                    var properties=EnumSet.noneOf(Timeline.Property.class);
                    for (var property:Timeline.Property.values()) if ((bits&(1<<property.ordinal()))!=0) properties.add(property);
                    run.overridden.put(target,properties);
                }
            }
            if (run!=null) promote(run);
        }
    }

    private Timeline.Clip replayClip(String name) {
        for (var clip:definitions) if (clip.name().equals(name)) return clip;
        return null;
    }

    boolean tick(OCard card,long now) { return tick(card,now,true); }
    public boolean tick(OCard card,long now,boolean dispatchMarkers) {
        boolean running=false;
        for (Run run:runs.values()) {
            if (run.playing) {
                run.advance(card,now);
                if (dispatchMarkers) run.emitMarkers(card,now);
                else if (run.markerTime()<=run.current(now)) run.skipMarkers(run.current(now));
                if (run.clip.audio()==null && run.finished(now) && (!dispatchMarkers || run.markerTime()>run.current(now))) run.pause(now);
                running |= run.playing;
            } else if (run.finished(now) && run.markerTime()<=run.elapsed) {
                if (dispatchMarkers) {
                    run.emitMarkers(card,now);
                    running |= run.markerTime()<=run.elapsed;
                } else run.skipMarkers(run.elapsed);
            }
        }
        if (preview!=null && preview.playing) {
            preview.advance(card,now);
            running |= !preview.finished(now);
        }
        evaluated=-1; // audio or geometry may have changed even if the wall time did not
        return running;
    }

    public EnumMap<Timeline.Property,Timeline.Key> values(OCard card,Timeline.Target target,long now) {
        long sample=now/1000*1000;
        if (evaluated!=sample) {
            values.clear();
            for (Run run:runs.values()) apply(card,run,sample);
            if (preview!=null) apply(card,preview,sample);
            evaluated=sample;
        }
        return values.get(target);
    }
    public boolean override(Timeline.Target target,Timeline.Property property) {
        boolean changed=false;
        for (Run run:runs.values()) for (Timeline.Track track:run.clip.tracks()) {
            Timeline.Property affected=track.property()==Timeline.Property.PATH?Timeline.Property.POSITION:track.property();
            if (affected==property && track.target().equals(target))
                changed |= run.overridden.computeIfAbsent(target,t->EnumSet.noneOf(Timeline.Property.class)).add(property);
        }
        if (changed) evaluated=-1;
        return changed;
    }
    private void apply(OCard card,Run run,long now) {
        long elapsed=run.current(now);
        long sample=run.clip.sample(elapsed);
        if (sample<0) return;
        if (sample==0 && elapsed>run.clip.delay()*1000L && run.finished(now)) sample=run.clip.cycle();
        apply(card,run.clip,sample,run.overridden);
    }
    private void apply(OCard card,Timeline.Clip clip,long sample,Map<Timeline.Target,EnumSet<Timeline.Property>> overridden) {
        if (sample<0) return;
        for (Timeline.Track track:clip.tracks()) {
            Timeline.Property prop=track.property();
            Timeline.Property affected=prop==Timeline.Property.PATH?Timeline.Property.POSITION:prop;
            var skipped=overridden.get(track.target());
            if (skipped!=null && skipped.contains(affected)) continue;
            var part=values.computeIfAbsent(track.target(),t->new EnumMap<>(Timeline.Property.class));
            sampleTrack(track,sample,part,guide->path(card,guide));
        }
    }
    /** The track's value at this time into part (a motion path gives a position and a direction); also for timelines. */
    static void sampleTrack(Timeline.Track track,long sample,EnumMap<Timeline.Property,Timeline.Key> part,
            java.util.function.Function<Timeline.Target,MotionPath> paths) {
        Timeline.Property prop=track.property();
        if (prop==Timeline.Property.EXPRESSION3D) return; // (by name: ShowPlayer.expressions)
        Timeline.Key key=track.at(sample);
        if (prop==Timeline.Property.PATH) {
            Timeline.PathBinding binding=track.path();
            MotionPath path=paths.apply(binding.source());
            if (path==null) return;
            MotionPath.Point point=path.at(key.x()/100,binding.constantSpeed());
            part.put(Timeline.Property.POSITION,new Timeline.Key(key.ms(),point.x()+binding.x(),point.y()+binding.y(),key.curve()));
            double direction=point.angle();
            if (sample>0 && track.at(sample-1000).x()>key.x()) direction+=180;
            part.put(Timeline.Property.PATH,new Timeline.Key(key.ms(),binding.tangent()?direction:0,0,key.curve()));
        } else {
            part.put(prop,key);
            if (prop==Timeline.Property.POSITION) part.remove(Timeline.Property.PATH);
        }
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
}
