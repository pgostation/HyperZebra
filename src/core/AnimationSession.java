import java.io.IOException;
import java.util.HashMap;
import java.util.Map;

/** Stack-lifetime presentation state. Never serialized; keyed by card + owner + stable part ID. */
final class AnimationSession {
    private final OStack stack;
    private final Map<Integer,Card> cards=new HashMap<>();
    private final Map<String,FrameAnimation> assets=new HashMap<>();
    private final Map<PixelEffects.Definition,String> pixelEffectErrors=new HashMap<>();
    private PixelEffects lastPixelEffects=PixelEffects.EMPTY;
    private int activeId=Integer.MIN_VALUE;
    /** The timelines (Show) of the card shown and of the stack; idle unless one of them is played. The Timelines extension's
     *  (Timelines.stack), made at the first question: the stack's declarations are read by then. */
    private Timelines.StackPlayer showPlayer;
    private long lastNanos;
    private OCard transitionSource, interruptedCard;
    private int[] interruptedFrame;
    private boolean evaluatingTransition;
    private Map<Timeline.Target,HzImage> offlineMedia;
    private long offlineEffectUs;
    private long lastVisual=Long.MIN_VALUE;
    private boolean lastFound;
    private final class Card {
        long us;
        final Map<String,State> parts = new HashMap<>();
        /** The card animations of the card (the Timelines extension's, Timelines.card) */
        final Timelines.CardPlayer timeline = Timelines.card(stack);
    }
    private Timelines.StackPlayer shows() {
        if (showPlayer==null) showPlayer=Timelines.stack(stack);
        return showPlayer;
    }
    static final class Tween {
        double from,to;long at,length;
        Tween(double from,double to,long at,long length){this.from=from;this.to=to;this.at=at;this.length=length;}
        double value(long us){return length<=0?to:from+(to-from)*Math.min(1,Math.max(0,(double)(us-at)/length));}
        boolean running(long us){return length>0&&us<at+length;}
        void freeze(long us){to=value(us);from=to;length=0;}
    }
    private record ReplayMedia(long position,long cycles,boolean playing,int volume,boolean muted) {}
    static final class State {
        Tween x,y,opacity;long duration;
        ReplayMedia replayMedia;
        ButtonMedia settings;FrameAnimation asset;String error="";
        boolean playing;long position,anchor;
        ButtonVideo video;long cycles;int volume;boolean muted,transitionMuted;HzImage keyed,keySource;int keyVersion=-1;
    }
    static final class Pose {
        final int dx,dy;final float alpha;
        final PartTransform transform;
        final boolean visible;
        /** A shape's fill and stroke colours from a timeline (ARGB bits), or -1 for its own; a field's text colour likewise. */
        final long fill,stroke,text;
        /** The part's display effects with the amounts a timeline gives them, or null for its own. */
        final VisualEffects effects;
        /** The icon a timeline shows on a button (ICON), or NO_ICON for its own */
        final int icon;
        static final int NO_ICON=Integer.MIN_VALUE;
        Pose(int dx,int dy,float alpha) {
            this(dx,dy,alpha,PartTransform.of(0,0,dx,dy,0,1,1),true);
        }
        Pose(int dx,int dy,float alpha,PartTransform transform,boolean visible) {
            this(dx,dy,alpha,transform,visible,-1,-1,-1,null);
        }
        Pose(int dx,int dy,float alpha,PartTransform transform,boolean visible,long fill,long stroke,long text,VisualEffects effects) {
            this(dx,dy,alpha,transform,visible,fill,stroke,text,effects,NO_ICON);
        }
        Pose(int dx,int dy,float alpha,PartTransform transform,boolean visible,long fill,long stroke,long text,VisualEffects effects,int icon) {
            this.dx=dx;this.dy=dy;this.alpha=alpha;this.transform=transform;this.visible=visible;this.fill=fill;this.stroke=stroke;
            this.text=text;this.effects=effects;this.icon=icon;
        }
        boolean active(){return transform!=PartTransform.IDENTITY||alpha!=1||!visible;}
        boolean coloured(){return fill>=0||stroke>=0;}
        boolean hits(OObject p,double x,double y) {
            if (!visible) return false;
            double localX = transform.inverseX(x,y)-p.left, localY = transform.inverseY(x,y)-p.top;
            if (p instanceof OShape shape) return !shape.pathGuide&&shape.hits(localX,localY);
            return localX>=0 && localY>=0 && localX<p.width && localY<p.height;
        }
    }
    AnimationSession(OStack stack){this.stack=stack;physics=new Physics2D(this,stack);}
    /** The Box2D extension's world (Physics2D): bodies of the card shown move its parts as a timeline does */
    private final Physics2D physics;
    Physics2D physics(){return physics;}
    /** The 2D physics changed the world (bodies added, moved, removed): the poses are asked for again */
    void physicsChanged(){posesChanged();}
    synchronized void clear(){physics.cardLeft();posesChanged();if(showPlayer!=null){showPlayer.clear();showPlayer=null;}for(Card c:cards.values()){c.timeline.close();for(State s:c.parts.values())if(s.video!=null)s.video.close();}cards.clear();assets.clear();pixelEffectErrors.clear();activeId=Integer.MIN_VALUE;transitionSource=null;forgetInterruptedFrame();}
    synchronized void forgetLink(String uri){assets.remove("link:"+uri);}
    private static String key(OObject p){return p.parent.objectType+":"+p.parent.id+":"+p.objectType+":"+p.id;}
    private void leave(Card old) {
        if (old==null) return;
        old.timeline.leave(old.us);
        for (State s:old.parts.values()) {
            settle(s,old.us);
            if (s.video!=null) { settleVideo(s); s.video.request(false,-1); }
            s.playing=false;
            if (s.x!=null) s.x.freeze(old.us);
            if (s.y!=null) s.y.freeze(old.us);
            if (s.opacity!=null) s.opacity.freeze(old.us);
        }
    }
    synchronized void visit(OCard cd,long nanos) {
        posesChanged();
        if(cd==null)return;
        if(activeId!=cd.id) {
            // An openCard handler can create the new card's world before the animation clock first visits it.
            if (physics.card != cd) physics.cardLeft();
            Card old=cards.get(activeId);
            if (transitionSource==null || transitionSource.id!=activeId) leave(old);
            else if(old!=null && nanos>=lastNanos) old.us+=(nanos-lastNanos)/1000;
            activeId=cd.id;
            lastNanos=nanos;
            shows().cardShown(cd.id,transitionSource==null?Integer.MIN_VALUE:transitionSource.id);
        }
        Card card=cards.computeIfAbsent(cd.id,k->new Card());
        // While a frame is painted its instant holds for everyone (a script asking for a loc meanwhile included); the time
        // is not lost, it is counted at the next visit after the frame.
        if(nanos>=lastNanos && heldClock==null){
            long wall=(nanos-lastNanos)/1000;
            long delta=wall;
            card.us+=delta;
            if (transitionSource!=null && transitionSource!=cd) {
                Card outgoing=cards.get(transitionSource.id);
                if (outgoing!=null) outgoing.us+=delta;
            }
            lastNanos+=wall*1000;
        }
        card.timeline.definitions(cd.timelines);
    }
    synchronized boolean beginTransition(OCard source) {
        posesChanged();
        if (source==null || transitionSource!=null) return false;
        visit(source,Platform.get().nanoTime());
        transitionSource=source;
        return true;
    }
    synchronized OCard transitionSource() { return transitionSource; }
    synchronized void endTransition() {
        posesChanged();
        if (transitionSource!=null && transitionSource!=stack.curCard) leave(cards.get(transitionSource.id));
        if (stack.curCard!=null) {
            Card current=cards.get(stack.curCard.id);
            if (current!=null) for (State state:current.parts.values()) if (state.transitionMuted) {
                state.transitionMuted=false;
                if (state.video!=null) state.video.volume(state.volume,state.muted);
            }
        }
        transitionSource=null;
        if (stack.curCard!=null) shows().cardShown(stack.curCard.id,Integer.MIN_VALUE);
    }
    synchronized void rememberInterruptedFrame(OCard card,int[] pixels) {
        interruptedCard=card;
        interruptedFrame=pixels;
    }
    synchronized int[] takeInterruptedFrame(OCard card) {
        int[] pixels=interruptedCard==card?interruptedFrame:null;
        forgetInterruptedFrame();
        return pixels!=null && pixels.length==(long)stack.width*stack.height?pixels:null;
    }
    synchronized void forgetInterruptedFrame() {
        interruptedCard=null;
        interruptedFrame=null;
    }
    synchronized boolean hasInterruptedFrame() { return interruptedFrame!=null; }
    synchronized void transitionFrame(long now,Runnable render) {
        posesChanged();
        tick(now);
        evaluatingTransition=true;
        try { render.run(); }
        finally { evaluatingTransition=false; }
    }
    /** Evaluate one frame in an export stack. The caller owns the snapshots and supplies media at the same instant. */
    synchronized void renderSample(OCard cd,Timeline.Clip clip,long elapsedUs,long animationUs,long effectUs,
            Map<Timeline.Target,HzImage> media,Runnable render) {
        posesChanged();
        Card card=cards.computeIfAbsent(cd.id,k->new Card());
        card.us=elapsedUs;
        card.timeline.preview(animationUs<0?null:clip,animationUs,false,elapsedUs);
        offlineMedia=media;
        offlineEffectUs=effectUs;
        evaluatingTransition=true;
        try { render.run(); }
        finally { evaluatingTransition=false; offlineMedia=null; }
    }

    /** Evaluate one frame of a timeline in an export or preview stack, as renderSample does for a card animation. */
    synchronized void renderShowSample(OCard cd,Show.Def def,long us,long effectUs,Map<Timeline.Target,HzImage> media,Runnable render) {
        posesChanged();
        Card card=cards.computeIfAbsent(cd.id,k->new Card());
        card.us=us;
        card.timeline.preview(null,0,false,us);
        shows().preview(def,cd.id,us);
        offlineMedia=media;
        offlineEffectUs=effectUs;
        evaluatingTransition=true;
        try { render.run(); }
        finally { evaluatingTransition=false; offlineMedia=null; }
    }

    void primeOpenCard(OCard card) {
        if (trigger(card,Timeline.Trigger.OPEN_CARD,null,null)) UiHost.get().animationChanged(stack);
    }
    synchronized long pixelEffectTime(OCard cd) {
        if (offlineMedia!=null) return offlineEffectUs;
        return card(cd).us/1000*1000;
    }
    synchronized String pixelEffectError(PixelEffects.Definition def) {
        if (lastPixelEffects!=stack.pixelEffects) {
            lastPixelEffects=stack.pixelEffects;
            pixelEffectErrors.clear();
        }
        return pixelEffectErrors.getOrDefault(def,"");
    }
    synchronized void pixelEffectFailed(PixelEffects.Definition def,xTalkException failure) {
        if (pixelEffectError(def).isEmpty()) {
            pixelEffectErrors.put(def,failure.getMessage());
            System.err.println(def.name()+": "+failure.getMessage());
        }
    }
    /** Whether an effect of the layer or its parts changes with time (a pixel program that reads it; glitch, grain): the card
     *  is drawn again as its clock goes on. The effects a timeline gives them count. */
    private boolean timedPixelLayer(OCardBase layer,OCard card) {
        if (layer==null) return false;
        if (effects(layer).timed(card) || layer.pictureEffects.timed(card)) return true;
        for (OObject part:layer.stacking()) {
            OPanel panel=part.panel();
            if ((effects(part).timed(card) || panel!=null && effects(panel).timed(card)) && pose(part,card).visible) return true;
        }
        return false;
    }
    static final long MAX_REPLAY_TIME=Timeline.MAX_MS*1000L*365;
    static long replayTime(java.io.DataInputStream in) throws IOException {
        long value=in.readLong();
        if (value<0 || value>MAX_REPLAY_TIME) throw new IOException("Invalid animation state in recording");
        return value;
    }
    static int replayCount(java.io.DataInputStream in,int max) throws IOException {
        int count=in.readInt();
        if (count<0 || count>max) throw new IOException("Invalid animation state in recording");
        return count;
    }
    synchronized void writeReplay(java.io.DataOutputStream out) throws IOException {
        visit(stack.curCard,Platform.get().nanoTime());
        // Recordings made while the former stack BGM existed carry its clock here; it is written empty and skipped on read.
        out.writeLong(0);
        out.writeUTF("stopped");
        out.writeInt(cards.size());
        for (var entry:cards.entrySet()) {
            Card card=entry.getValue();
            out.writeInt(entry.getKey());
            out.writeLong(card.us);
            card.timeline.writeReplay(out,card.us);
            out.writeInt(card.parts.size());
            for (var part:card.parts.entrySet()) {
                State state=part.getValue();
                out.writeUTF(part.getKey());
                writeTween(out,state.x);
                writeTween(out,state.y);
                writeTween(out,state.opacity);
                out.writeLong(state.duration);
                ReplayMedia media=state.replayMedia;
                if (state.settings!=null) {
                    if (state.video!=null) settleVideo(state);
                    else settle(state,card.us);
                    media=new ReplayMedia(state.position,state.cycles,state.playing,state.volume,state.muted);
                }
                out.writeBoolean(media!=null);
                if (media!=null) {
                    out.writeLong(media.position);
                    out.writeLong(media.cycles);
                    out.writeBoolean(media.playing);
                    out.writeInt(media.volume);
                    out.writeBoolean(media.muted);
                }
            }
        }
    }
    synchronized void readReplay(java.io.DataInputStream in) throws IOException, xTalkException {
        posesChanged();
        clear();
        replayTime(in);
        in.readUTF();
        var definitions=new HashMap<Integer,OCard>();
        for (OCard card:stack.cdCacheList) definitions.put(card.id,card);
        int count=replayCount(in,65536);
        for (int i=0;i<count;i++) {
            int id=in.readInt();
            OCard definition=definitions.get(id);
            Card card=new Card();
            card.us=replayTime(in);
            if (definition!=null) card.timeline.definitions(definition.timelines);
            card.timeline.readReplay(in,card.us);
            int parts=replayCount(in,65536);
            for (int j=0;j<parts;j++) {
                String name=in.readUTF();
                State state=new State();
                state.x=readTween(in);
                state.y=readTween(in);
                state.opacity=readTween(in);
                state.duration=replayTime(in);
                if (in.readBoolean()) state.replayMedia=new ReplayMedia(replayTime(in),replayTime(in),in.readBoolean(),
                    Math.max(0,Math.min(100,in.readInt())),in.readBoolean());
                card.parts.put(name,state);
            }
            if (definition!=null) cards.put(id,card);
        }
        activeId=stack.curCard.id;
        lastNanos=Platform.get().nanoTime();
    }
    private static void writeTween(java.io.DataOutputStream out,Tween tween) throws IOException {
        out.writeBoolean(tween!=null);
        if (tween!=null) {
            out.writeDouble(tween.from);
            out.writeDouble(tween.to);
            out.writeLong(tween.at);
            out.writeLong(tween.length);
        }
    }
    private static Tween readTween(java.io.DataInputStream in) throws IOException {
        if (!in.readBoolean()) return null;
        double from=in.readDouble(),to=in.readDouble();
        if (!Double.isFinite(from) || !Double.isFinite(to)) throw new IOException("Invalid animation state in recording");
        return new Tween(from,to,replayTime(in),replayTime(in));
    }
    private Card card(OCard cd){if(!evaluatingTransition&&heldClock!=Thread.currentThread())visit(stack.curCard,Platform.get().nanoTime());return cards.computeIfAbsent(cd.id,k->new Card());}
    /** The thread painting a frame (paintFrame): its pose questions all get the instant the frame started. */
    private Thread heldClock;
    /**
     * Paints one frame with the clock read once at its start, so every part is drawn at the same instant and the timelines
     * are sampled once per frame (not again for each part as the clock moves on while a large card is drawn). The lock is
     * not held while painting.
     */
    void paintFrame(Runnable paint) {
        boolean hold;
        synchronized (this) {
            // Only one thread holds the clock; a nested frame keeps the outer one's instant, another painter reads the time.
            hold=heldClock==null;
            if (hold) {
                if (stack.curCard!=null && !evaluatingTransition) visit(stack.curCard,Platform.get().nanoTime());
                heldClock=Thread.currentThread();
                posesChanged();
            }
        }
        try { paint.run(); }
        finally { if (hold) synchronized (this) { heldClock=null; } }
    }
    private State state(OObject p,OCard cd){return card(cd).parts.computeIfAbsent(key(p),k->new State());}
    synchronized Pose legacyPose(OObject p,OCard cd) {
        if(cd==null)return new Pose(0,0,1);
        return legacyPose(p,card(cd));
    }
    private static final Pose STILL=new Pose(0,0,1);
    private Pose legacyPose(OObject p,Card card) {
        if(card.parts.isEmpty())return STILL; // (most cards: no key string to make for every part in every frame)
        State s=card.parts.get(key(p));
        return s==null?new Pose(0,0,1):new Pose(s.x==null?0:(int)Math.round(s.x.value(card.us))-p.left-p.width/2,
            s.y==null?0:(int)Math.round(s.y.value(card.us))-p.top-p.height/2,s.opacity==null?1:(float)s.opacity.value(card.us));
    }
    /** A part's pose in the last sample of an export or preview stack (renderShowSample), without visiting or moving its clock. */
    synchronized Pose samplePose(OObject p,OCard cd) {
        boolean was=evaluatingTransition;
        evaluatingTransition=true;
        try { return pose(p,cd); }
        finally { evaluatingTransition=was; }
    }
    /** Whether a timeline of the card or of the stack plays or is previewed now (the sprites ask for their poses only then) */
    synchronized boolean timelinesActive(OCard cd) {
        if (cd == null) return false;
        Card card = cards.get(cd.id);
        return card != null && card.timeline.active() || shows().active();
    }
    synchronized Pose pose(OObject p,OCard cd) {
        if (cd == null) return new Pose(0,0,1);
        Card card = card(cd);
        Pose own = ownPose(p,cd,card);
        OPanel panel = p.panel();
        if (panel == null) return own;
        Pose group = ownPose(panel,cd,card);
        if (!group.active()) return own;
        PartTransform transform = own.transform.then(group.transform);
        double cx = p.left+p.width/2, cy = p.top+p.height/2;
        return new Pose((int)Math.round(transform.px(cx,cy)-cx),(int)Math.round(transform.py(cx,cy)-cy),
            own.alpha*group.alpha,transform,own.visible&&group.visible,own.fill,own.stroke,own.text,own.effects,own.icon);
    }
    /**
     * The parts' own poses in the frame being painted (paintFrame): a part's pose is asked for several times while it is
     * drawn (visible?, transform, opacity, its group). Only for the painting thread; emptied at each frame and whenever
     * the poses can change.
     */
    private final java.util.IdentityHashMap<OObject,Pose> framePoses=new java.util.IdentityHashMap<>();
    private OCard framePosesCard;
    private void posesChanged(){
        // Part queries between paints can visit the card thousands of times. clear() scans the table even when empty.
        if (!framePoses.isEmpty()) framePoses.clear();
    }
    private Pose ownPose(OObject p,OCard cd,Card card) {
        if (heldClock!=Thread.currentThread() || evaluatingTransition) return computeOwnPose(p,cd,card);
        if (framePosesCard!=cd) { posesChanged(); framePosesCard=cd; }
        Pose pose=framePoses.get(p);
        if (pose==null) { pose=computeOwnPose(p,cd,card); framePoses.put(p,pose); }
        return pose;
    }
    private Pose computeOwnPose(OObject p,OCard cd,Card card) {
        Pose legacy = legacyPose(p,card);
        Physics2D.Pose body = physics.pose(p,cd);
        if (body != null) {
            // a body of the Box2D extension: its place and turn (it holds the part as long as it has one)
            double cx = p.left+p.width/2.0, cy = p.top+p.height/2.0, dx = body.x()-cx, dy = body.y()-cy;
            return new Pose((int)Math.round(dx),(int)Math.round(dy),legacy.alpha,PartTransform.of(cx,cy,dx,dy,body.degrees(),1,1),p.getVisible());
        }
        var values = card.timeline.active() ? card.timeline.values(cd,Timeline.Target.of(p),card.us) : null;
        var shown = shows().active() ? shows().values(cd,Timeline.Target.of(p)) : null;
        if (shown != null) {
            // A timeline's values go over a card animation's (the timeline was started later or is the editor's preview).
            if (values == null) values = shown;
            else {
                values = new java.util.EnumMap<>(values);
                if (shown.containsKey(Timeline.Property.POSITION) && !shown.containsKey(Timeline.Property.PATH)) values.remove(Timeline.Property.PATH);
                values.putAll(shown);
            }
        }
        if (values == null) return new Pose(legacy.dx,legacy.dy,legacy.alpha,legacy.transform,p.getVisible());
        if (p instanceof OPanel panel) panel.getLeft(); // Refresh the panel's model bounds from its current members.
        double cx = p.left+p.width/2, cy = p.top+p.height/2;
        Timeline.Key position = values.get(Timeline.Property.POSITION), rotation = values.get(Timeline.Property.ROTATION);
        Timeline.Key scale = values.get(Timeline.Property.SCALE), opacity = values.get(Timeline.Property.OPACITY);
        Timeline.Key visible = values.get(Timeline.Property.VISIBLE);
        Timeline.Key fill = values.get(Timeline.Property.FILL), stroke = values.get(Timeline.Property.STROKE);
        double dx = position == null ? legacy.dx : position.x()-cx, dy = position == null ? legacy.dy : position.y()-cy;
        Timeline.Key direction = values.get(Timeline.Property.PATH);
        double angle = (rotation==null?0:rotation.x())+(direction==null?0:direction.x());
        PartTransform transform = PartTransform.of(cx,cy,dx,dy,angle,
            scale==null?1:scale.x()/100,scale==null?1:scale.y()/100);
        Timeline.Key text = values.get(Timeline.Property.TEXT_COLOR), icon = values.get(Timeline.Property.ICON);
        return new Pose((int)Math.round(dx),(int)Math.round(dy),opacity==null?legacy.alpha:(float)(opacity.x()/100),
            transform,visible==null?p.getVisible():visible.x()!=0,
            fill==null?-1:(long)fill.x(),stroke==null?-1:(long)stroke.x(),text==null?-1:(long)text.x(),animatedEffects(p.effects,values),
            icon==null?Pose.NO_ICON:(int)icon.x());
    }
    /**
     * The display effects of a part or of a card as they are drawn now: its own, with the amounts a timeline playing gives
     * it (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.2). What draws them asks here rather than reading the effects property.
     */
    static VisualEffects effects(OObject o) {
        VisualEffects own = o.effects;
        boolean card = o instanceof OCard;
        if (!card && !Timeline.Target.supports(o)) return own;
        OCard cd = card ? (OCard)o : displayedCard(o);
        if (cd == null || cd.stack == null || cd.stack.animations == null) return own;
        return cd.stack.animations.effectsOf(o,cd,own);
    }
    private synchronized VisualEffects effectsOf(OObject o,OCard cd,VisualEffects own) {
        if (o instanceof OCard) {
            if (!shows().active()) return own;
            var values = shows().values(cd,Timeline.CARD_TARGET);
            return values == null ? own : animatedEffects(own,values);
        }
        // (a card animation's effect amounts too, as its places: not only a timeline's)
        if (!timelinesActive(cd)) return own;
        Pose pose = ownPose(o,cd,card(cd));
        return pose.effects == null ? own : pose.effects;
    }
    /** The icon a button shows now: its own, or what a timeline playing gives it (ICON: frame-by-frame pictures). */
    static int icon(OButton button) {
        OCard cd = displayedCard(button);
        if (cd == null || cd.stack == null || cd.stack.animations == null) return button.icon;
        int shown = cd.stack.animations.iconOf(button,cd);
        return shown == Pose.NO_ICON ? button.icon : shown;
    }
    private synchronized int iconOf(OButton button,OCard cd) {
        if (!shows().active() && !card(cd).timeline.active()) return Pose.NO_ICON;
        return ownPose(button,cd,card(cd)).icon;
    }
    /** A field's text colour as it is drawn now: its own, or what a timeline playing gives it. */
    static java.awt.Color textColour(OObject field,java.awt.Color own) {
        OCard cd = displayedCard(field);
        if (cd == null || cd.stack == null || cd.stack.animations == null) return own;
        return cd.stack.animations.textColourOf(field,cd,own);
    }
    private synchronized java.awt.Color textColourOf(OObject field,OCard cd,java.awt.Color own) {
        if (!shows().active() && !card(cd).timeline.active()) return own;
        Pose pose = ownPose(field,cd,card(cd));
        return pose.text < 0 ? own : Timeline.colour(pose.text);
    }
    /** Effects made from a timeline's values, kept while they are drawn again (the same amounts give the same effects). */
    private static final java.util.LinkedHashMap<String,VisualEffects> ANIMATED_EFFECTS = new java.util.LinkedHashMap<>(64,0.75f,true) {
        @Override protected boolean removeEldestEntry(java.util.Map.Entry<String,VisualEffects> eldest) { return size() > 64; }
    };
    /**
     * own with the effect amounts in values: each animated effect takes the place of the same effect in own's steps, or is
     * added after them; one at its neutral amount (blur 0, brightness 100 …) is left out. SVG markup and pixel filters are
     * left as they are. null when values has no effect amount.
     */
    static VisualEffects animatedEffects(VisualEffects own,java.util.Map<Timeline.Property,Timeline.Key> values) {
        java.util.EnumMap<Timeline.Property,Double> amounts = null;
        for (var e : values.entrySet()) if (e.getKey().effect()) {
            if (amounts == null) amounts = new java.util.EnumMap<>(Timeline.Property.class);
            amounts.put(e.getKey(), e.getValue().x());
        }
        if (amounts == null) return null;
        String text = own.text;
        if (text.startsWith("<") || text.regionMatches(true,0,"pixel ",0,6)) return null;
        StringBuilder steps = new StringBuilder();
        for (String step : text.split("[;\\n]+")) {
            if (step.isBlank()) continue;
            String kind = step.trim().split("\\s+")[0].toLowerCase(java.util.Locale.ROOT);
            Timeline.Property p = effectProperty(kind);
            if (p != null && amounts.containsKey(p)) {
                double amount = amounts.remove(p);
                if (!neutral(p,amount)) step(steps,kind,amount);
            } else {
                if (steps.length() > 0) steps.append("; ");
                steps.append(step.trim());
            }
        }
        for (var e : amounts.entrySet()) if (!neutral(e.getKey(),e.getValue())) step(steps,e.getKey().effectName(),e.getValue());
        String key = own.strength + "|" + steps;
        synchronized (ANIMATED_EFFECTS) {
            VisualEffects made = ANIMATED_EFFECTS.get(key);
            if (made != null) return made;
        }
        VisualEffects made;
        try { made = VisualEffects.parse(steps.toString(),own.strength); }
        catch (xTalkException e) { return null; }
        synchronized (ANIMATED_EFFECTS) { ANIMATED_EFFECTS.put(key,made); }
        return made;
    }
    private static Timeline.Property effectProperty(String kind) {
        for (Timeline.Property p : Timeline.Property.values()) if (p.effect() && p.effectName().equals(kind)) return p;
        return null;
    }
    /** The amount at which an effect changes nothing */
    private static boolean neutral(Timeline.Property p,double amount) {
        double rounded = Math.round(amount*100)/100.0;
        return p == Timeline.Property.PIXELATE ? rounded <= 1 : rounded == p.neutral();
    }
    private static void step(StringBuilder steps,String kind,double amount) {
        if (steps.length() > 0) steps.append("; ");
        double rounded = Math.round(amount*100)/100.0;
        steps.append(kind).append(' ').append(rounded == Math.rint(rounded) ? Long.toString((long)rounded) : Double.toString(rounded));
    }
    synchronized float localOpacity(OObject part,OCard cd) {
        return ownPose(part,cd,card(cd)).alpha;
    }
    static void modelPropertyChanged(OObject part,String property) {
        if (!Timeline.Target.supports(part)) return;
        OCard card = displayedCard(part);
        if (card==null || card.stack!=HZ.stack() || card.stack.curCard!=card || card.timelines.isEmpty() && !card.stack.animations.showsActive()) return;
        Timeline.Property affected = switch (property) {
            case "loc", "location", "topleft", "left", "top", "right", "bottom", "rect", "rectangle" -> Timeline.Property.POSITION;
            case "visible" -> Timeline.Property.VISIBLE;
            case "rotation" -> Timeline.Property.ROTATION;
            case "opacity" -> Timeline.Property.OPACITY;
            case "fill" -> Timeline.Property.FILL;
            case "stroke" -> Timeline.Property.STROKE;
            default -> null;
        };
        if (affected!=null && card.stack.animations.override(card,part,affected)) UiHost.get().animationChanged(card.stack);
    }
    private synchronized boolean override(OCard cd,OObject p,Timeline.Property property) {
        posesChanged();
        boolean changed=card(cd).timeline.override(Timeline.Target.of(p),property);
        return shows().override(cd,Timeline.Target.of(p),property) | changed;
    }
    /** The fill and stroke a timeline gives this shape where it is shown now ({fill, stroke}, -1 = its own), or null. */
    static long[] colours(OShape shape) {
        OCard cd = displayedCard(shape);
        if (cd == null || cd.stack == null || cd.stack.animations == null || !cd.stack.animations.hasTimelinePose(cd)) return null;
        Pose pose = cd.stack.animations.pose(shape,cd);
        return pose.coloured() ? new long[]{pose.fill,pose.stroke} : null;
    }
    synchronized boolean hasTimelinePose(OCard cd) {
        return cd != null && (card(cd).timeline.active() || shows().moves(cd) || physics.active(cd));
    }
    synchronized boolean showsActive() { return shows().active(); }
    /** What the timelines playing give a part, or a 3D camera (Camera3DTrack), on this card now; null when none moves it. */
    synchronized java.util.EnumMap<Timeline.Property,Timeline.Key> showValues(OCard cd,Timeline.Target target) {
        return cd!=null && shows().active() ? shows().values(cd,target) : null;
    }
    /** What the timelines playing give every target of this type (node3d) on this card now; null when none moves one. */
    synchronized java.util.Map<Timeline.Target,java.util.EnumMap<Timeline.Property,Timeline.Key>> showValuesOfType(OCard cd,String type) {
        return cd!=null && shows().active() ? shows().valuesOfType(cd,type) : null;
    }
    /** The expression weights (name: %) the timelines playing give a 3D node of the card (EXPRESSION3D tracks), or null */
    synchronized java.util.Map<String,Double> showExpressions(OCard cd,Timeline.Target target) {
        return cd!=null && shows().active() ? shows().expressions(cd,target) : null;
    }
    /** Whether a timeline is playing (its clock runs, so frames keep coming). */
    synchronized boolean showsRunning() { return shows().running(); }
    /**
     * The animation command for a timeline of this card (stack false) or of the stack. silent plays it without its sound
     * (when the sound output cannot be used).
     */
    synchronized String show(OCard cd,String name,boolean ofStack,String action,long ms,boolean silent) throws xTalkException {
        posesChanged();
        Show.Def def=Show.find(ofStack?stack.shows:cd.shows,name);
        if (def==null) throw new xTalkException("No timeline named {0}",name);
        visit(stack.curCard,Platform.get().nanoTime());
        return shows().control(def,ofStack?0:cd.id,action,ms*1000,silent);
    }
    /**
     * A track's level of a timeline of this card (stack false) or of the stack: get (value null) or set its "volume" or
     * "pan". The level stays while the stack is open; the sound playing is mixed again from where it is.
     */
    synchronized String showTrack(OCard cd,String name,boolean ofStack,String track,String property,Integer value) throws xTalkException {
        Show.Def def=Show.find(ofStack?stack.shows:cd.shows,name);
        if (def==null) throw new xTalkException("No timeline named {0}",name);
        if (!def.hasTrack(track)) throw new xTalkException("No track named {0} in the timeline {1}",track,def.name());
        if (value!=null) posesChanged();
        return shows().track(def,ofStack?0:cd.id,track,property,value);
    }
    /** the beat of this stack (ofStack) or of this card: "bar,beat,fraction" of the timeline playing, empty without one or a tempo */
    synchronized String showBeat(OCard cd,boolean ofStack) { return shows().beat(ofStack?0:cd.id); }
    /** audioLevel, audioOnset (kind level, onset) or audioBands (bands, n of them) of the timeline playing or of its track */
    synchronized String audio(String kind,String track,int n) throws xTalkException {
        String value=shows().audio(kind,track,n);
        if (value==null) throw new xTalkException("No track named {0} in the timeline playing",track);
        return value;
    }
    /** A still frame of a timeline in place of the playing ones (the Timeline editor's preview), or none. */
    synchronized void previewShow(Show.Def def,OCard cd,long us) { posesChanged(); shows().preview(def,cd==null?0:cd.id,us); }
    synchronized String timeline(OCard cd,String name,String action,long ms) throws xTalkException {
        posesChanged();
        Timeline.Clip clip = Timeline.find(cd.timelines,name.strip());
        if (clip == null) {
            // animation play "name" without "of this card/stack": a timeline of that name when no card animation has it
            if (Show.find(cd.shows,name)!=null) return show(cd,name,false,action,ms,false);
            if (Show.find(stack.shows,name)!=null) return show(cd,name,true,action,ms,false);
            throw new xTalkException("No animation named {0}",name);
        }
        Card c = card(cd);
        return c.timeline.control(clip,action,ms*1000,c.us);
    }
    synchronized void preview(OCard cd,Timeline.Clip clip,int ms,boolean play) {
        posesChanged();
        Card c = card(cd);
        c.timeline.preview(clip,ms*1000L,play,c.us);
    }
    synchronized long previewTime(OCard cd) {
        Card c = card(cd);
        long us = c.timeline.previewTime(c.us);
        return us < 0 ? -1 : us/1000;
    }
    synchronized String previewError(OCard cd) { return card(cd).timeline.previewError(); }
    static void event(String message,OObject receiver) {
        if (receiver == null) return;
        OStack stack = HZ.stack();
        if (stack == null || stack.curCard == null) return;
        OCard cd = stack.curCard;
        if ((!cd.shows.isEmpty() || !stack.shows.isEmpty()) && stack.animations.showEvent(message,receiver,cd))
            UiHost.get().animationChanged(stack);
        if (cd.timelines.isEmpty()) return;
        Timeline.Trigger trigger;
        Timeline.Target source = null, panel = null;
        if (receiver == cd && message.equalsIgnoreCase("openCard")) trigger = Timeline.Trigger.OPEN_CARD;
        else if (receiver == cd && message.equalsIgnoreCase("idle")) trigger = Timeline.Trigger.IDLE;
        else if (message.equalsIgnoreCase("mouseUp") && Timeline.Target.supports(receiver)
                && (receiver.parent == cd || receiver.parent == cd.bg)) {
            trigger = Timeline.Trigger.MOUSE_UP;
            source = Timeline.Target.of(receiver);
            if (receiver.panel() != null) panel = Timeline.Target.of(receiver.panel());
        } else return;
        if (stack.animations.trigger(cd,trigger,source,panel)) UiHost.get().animationChanged(stack);
    }
    private synchronized boolean showEvent(String message,OObject receiver,OCard cd) {
        posesChanged();
        visit(cd,Platform.get().nanoTime());
        return shows().event(message,receiver,cd);
    }
    private synchronized boolean trigger(OCard cd,Timeline.Trigger trigger,Timeline.Target source,Timeline.Target panel) {
        posesChanged();
        Card c = card(cd);
        return c.timeline.event(trigger,source,panel,c.us);
    }
    synchronized void tweenLoc(OObject p,OCard cd,int x,int y) {
        posesChanged();
        Card c=card(cd);State s=state(p,cd);Pose pose=pose(p,cd);
        s.x=new Tween(p.left+p.width/2+pose.dx,x,c.us,s.duration);s.y=new Tween(p.top+p.height/2+pose.dy,y,c.us,s.duration);
    }
    synchronized void tweenOpacity(OObject p,OCard cd,float alpha) {
        posesChanged();
        Card c=card(cd);State s=state(p,cd);s.opacity=new Tween(pose(p,cd).alpha,alpha,c.us,s.duration);
    }
    synchronized void duration(OObject p,OCard cd,long us){state(p,cd).duration=us;}
    synchronized long duration(OObject p,OCard cd){return state(p,cd).duration;}
    synchronized void resetPose(OObject p,OCard cd,boolean location,boolean opacity){posesChanged();
        State s=state(p,cd);if(location){s.x=null;s.y=null;}if(opacity)s.opacity=null;
    }
    private State media(OButton b,OCard cd) {
        State s=state(b,cd);ButtonMedia m=b.media;
        if(s.settings!=m) {
            if(s.video!=null){s.video.close();s.video=null;}
            s.settings=m;s.asset=null;s.cycles=0;s.volume=m.volume;s.muted=m.muted;s.transitionMuted=false;s.keyed=null;s.keySource=null;s.error="";s.position=0;s.anchor=card(cd).us;s.playing=false;
            if(m.active()&&m.video())try {
                s.video=UiHost.get().openButtonVideo(stack,m);
                s.playing=m.start.equals("auto") && (transitionSource!=cd || stack.curCard==cd);
                if (transitionSource!=null && cd==stack.curCard && b.parent==transitionSource.bg) {
                    Card outgoing=cards.get(transitionSource.id);
                    State old=outgoing==null?null:outgoing.parts.get(key(b));
                    s.transitionMuted=old!=null && old.video!=null && old.playing && !old.muted && old.volume>0;
                }
                s.video.volume(s.volume,s.muted||s.transitionMuted);
                if (s.replayMedia==null) s.video.request(s.playing,m.inMs*1000);
            }catch(IOException|RuntimeException e){s.error=e.getMessage()==null?"Cannot open MP4":e.getMessage();}
            else if(m.active())try {
                String name=m.uri.isEmpty()?stack.rsrc.getFileName1(m.resource,"ANIM"):m.uri;
                String cacheKey=(m.uri.isEmpty()?"resource:":"link:")+name;
                FrameAnimation asset=assets.get(cacheKey);
                if(asset==null){asset=FrameAnimation.read(m.uri.isEmpty()?HzImages.bytes(stack,name):UiHost.get().linkedAnimation(stack,m.uri));assets.put(cacheKey,asset);}
                s.asset=asset;s.playing=m.start.equals("auto");
            }catch(IOException|RuntimeException e){s.error=e.getMessage()==null?"Cannot read GIF animation":e.getMessage();}
        }
        if (s.replayMedia!=null) {
            ReplayMedia restored=s.replayMedia;
            s.replayMedia=null;
            s.position=restored.position;
            s.cycles=restored.cycles;
            s.playing=restored.playing;
            s.volume=restored.volume;
            s.muted=restored.muted;
            if (s.video!=null) {
                long span=m.spanUs();
                s.cycles=Math.min(s.cycles,s.position/span);
                s.video.volume(s.volume,s.muted||s.transitionMuted);
                s.video.request(s.playing,m.inMs*1000+Math.min(span,s.position-s.cycles*span));
            }
            return s;
        }
        settle(s,card(cd).us);if(s.video!=null)settleVideo(s);return s;
    }
    private static void settle(State s,long us) {
        if(s.asset==null||!s.playing)return;
        s.position+=Math.max(0,us-s.anchor);s.anchor=us;
        int count=s.settings.repeat<0?s.asset.plays:s.settings.repeat;
        if(count>0&&s.position>=s.asset.durationUs*count){s.position=s.asset.durationUs*count;s.playing=false;}
    }
    private static void settleVideo(State s){
        ButtonMedia m=s.settings;long span=m.spanUs();
        s.position=s.cycles*span+Math.max(0,Math.min(span,s.video.timeUs()-m.inMs*1000));
        s.error=s.video.error();
        if(s.video.state().equals("unavailable"))s.playing=false;
        if(s.playing&&s.video.state().equals("ended")){
            int count=m.repeat<0?1:m.repeat;
            if(count==0||s.cycles+1<count){s.cycles++;s.video.request(true,m.inMs*1000);s.position=s.cycles*span;}
            else{s.playing=false;s.position=span*count;}
        }
    }
    synchronized HzImage frame(OButton b,OCard cd){
        if(!b.media.active())return null;
        if (offlineMedia!=null) return offlineMedia.get(Timeline.Target.of(b));
        State s=media(b,cd);HzImage image;
        if(s.video!=null){image=s.video.frame();if(image==null&&b.media.poster!=0)image=HzImages.resource(stack,b.media.poster,"ICON");}
        else if(s.asset!=null){long t=s.position;int count=b.media.repeat<0?s.asset.plays:b.media.repeat;
            if(count>0&&t>=s.asset.durationUs*count)t=s.asset.durationUs-1;else t%=s.asset.durationUs;image=s.asset.at(t);}
        else image=b.media.video()&&b.media.poster!=0?HzImages.resource(stack,b.media.poster,"ICON"):null;
        if(image!=null&&b.media.key.enabled){
            if(s.keyed==null||s.keyed.width!=image.width||s.keyed.height!=image.height)s.keyed=new HzImage(image.width,image.height);
            if(s.keySource!=image||s.keyVersion!=image.version){b.media.key.apply(image,s.keyed);s.keySource=image;s.keyVersion=image.version;}
            return s.keyed;
        }
        return image;
    }
    synchronized String mediaState(OButton b,OCard cd){State s=media(b,cd);
        if(s.video!=null){String status=s.video.state();return status.equals("ended")?"paused":status;}
        return s.asset==null?"unavailable":s.playing?"playing":"paused";
    }
    synchronized String mediaError(OButton b,OCard cd){return media(b,cd).error;}
    synchronized long mediaTime(OButton b,OCard cd){return media(b,cd).position;}
    synchronized long mediaDuration(OButton b,OCard cd){State s=media(b,cd);return s.video!=null?b.media.spanUs():s.asset==null?0:s.asset.durationUs;}
    synchronized int volume(OButton b,OCard cd){return media(b,cd).volume;}
    synchronized boolean muted(OButton b,OCard cd){return media(b,cd).muted;}
    synchronized void volume(OButton b,OCard cd,int percent,boolean muted){State s=media(b,cd);s.volume=percent;s.muted=muted;if(s.video!=null)s.video.volume(percent,muted||s.transitionMuted);}
    synchronized void control(OButton b,OCard cd,String action){
        State s=media(b,cd);
        if(s.video!=null){
            if(action.equals("rewind")){s.cycles=0;s.position=0;s.playing=false;s.video.request(false,b.media.inMs*1000);}
            else if(action.equals("playing")){
                int count=b.media.repeat<0?1:b.media.repeat;
                if(count>0&&s.position>=b.media.spanUs()*count){s.cycles=0;s.position=0;s.video.request(true,b.media.inMs*1000);}
                else s.video.request(true,-1);s.playing=true;
            }else{s.playing=false;s.video.request(false,-1);}
            return;
        }
        if(s.asset==null)return;
        if(action.equals("playing")) {
            int count=b.media.repeat<0?s.asset.plays:b.media.repeat;
            if(count>0&&s.position>=s.asset.durationUs*count)s.position=0;
            s.anchor=card(cd).us;s.playing=true;
        }else if(action.equals("rewind")){s.position=0;s.anchor=card(cd).us;s.playing=false;}
        else s.playing=false;
    }
    synchronized void seek(OButton b,OCard cd,long us){State s=media(b,cd);
        if(s.video!=null){long span=b.media.spanUs();int count=b.media.repeat<0?1:b.media.repeat;long bound=count>0?span*count:span;
            s.position=Math.max(0,Math.min(us,bound));s.cycles=s.position==bound&&count>0?count-1:s.position/span;
            long local=s.position-s.cycles*span;s.video.request(s.playing,b.media.inMs*1000+local);return;}
        if(s.asset==null)return;
        int count=b.media.repeat<0?s.asset.plays:b.media.repeat;
        s.position=Math.max(0,Math.min(us,s.asset.durationUs*(count>0?count:1)));s.anchor=card(cd).us;
    }
    synchronized boolean tick() { return tick(Platform.get().nanoTime()); }
    private boolean tick(long now) {
        posesChanged();
        boolean wasEvaluating=evaluatingTransition;
        evaluatingTransition=true;
        try { return tickCard(now); }
        finally { evaluatingTransition=wasEvaluating; }
    }
    private boolean tickCard(long now) {
        OCard cd=stack.curCard;if(cd==null)return false;
        visit(cd,now);
        Card current = card(cd);
        if (transitionSource!=null && transitionSource!=cd) {
            Card outgoing=cards.get(transitionSource.id);
            if(outgoing!=null) {
                outgoing.timeline.tick(transitionSource,outgoing.us,false);
            }
        }
        boolean moving=physics.advance(cd,current.us);
        boolean running=current.timeline.tick(cd,current.us,true)|shows().tick()|moving,found=current.timeline.active()||shows().moves(cd);long visual=cd.id;
        if (physics.active(cd)) { found=true; visual=visual*31+physics.hashCode(); }
        if (found) visual=visual*31+Camera3DTrack.liveKey(cd);
        if (found && shows().active()) { var effects=shows().values(cd,Timeline.CARD_TARGET); if (effects!=null) visual=visual*31+effects.hashCode(); }
        if (found) for (OObject part : cd.stacking()) visual=timelineVisual(cd,part,visual);
        if (found && cd.bg!=null) for (OObject part : cd.bg.stacking()) visual=timelineVisual(cd,part,visual);
        java.util.Set<String> live=new java.util.HashSet<>();
        boolean anyState=!current.parts.isEmpty();
        for(OCardBase owner:new OCardBase[]{cd.bg,cd})if(owner!=null)for(OObject p:owner.stacking()) {
            // Only parts with a state (a tween, a media button) take part; a card of animated shapes has none.
            if(!anyState&&!(p instanceof OButton b&&b.media.active()))continue;
            String partKey=key(p);
            live.add(partKey);State old=current.parts.get(partKey);
            State s=p instanceof OButton&&(((OButton)p).media.active()||old!=null&&old.settings!=((OButton)p).media)?media((OButton)p,cd):old;
            if(s!=null){
                found=true;
                if(s.video!=null){String status=s.video.state();running|=status.equals("loading")||status.equals("buffering");visual=visual*31+status.hashCode();visual=visual*31+s.video.timeUs()/33000;
                    // A paused seek may publish its frame after the transport acknowledgement.
                    // Sampling the cached frame here also retries a busy Web shared surface on the next tick.
                    HzImage shown=s.video.frame();visual=visual*31+(shown==null?0:System.identityHashCode(shown));}
                running|=s.playing||s.x!=null&&s.x.running(card(cd).us)||s.opacity!=null&&s.opacity.running(card(cd).us);
                Pose pose=pose(p,cd);visual=visual*31+pose.dx;visual=visual*31+pose.dy;visual=visual*31+Float.floatToIntBits(pose.alpha);
                if(s.asset!=null){long time=s.position;int count=s.settings.repeat<0?s.asset.plays:s.settings.repeat;
                    time=count>0&&time>=s.asset.durationUs*count?s.asset.durationUs-1:time%s.asset.durationUs;visual=visual*31+s.asset.frameAt(time);}
            }
        }
        if(!current.parts.isEmpty())current.parts.entrySet().removeIf(e->{if(live.contains(e.getKey()))return false;if(e.getValue().video!=null)e.getValue().video.close();return true;});
        if (stack.effects.timed(cd) || timedPixelLayer(cd,cd) || timedPixelLayer(cd.bg,cd)) {
            found=true;
            visual=visual*31+pixelEffectTime(cd);
        }
        boolean changed=visual!=lastVisual||lastFound!=found;
        lastVisual=visual;
        boolean hadPresentation=lastFound;
        lastFound=found;
        return running||(found||hadPresentation)&&changed;
    }
    private long timelineVisual(OCard cd,OObject part,long visual) {
        Pose pose = pose(part,cd);
        visual = visual*31+pose.transform.hashCode()*31L+Float.floatToIntBits(pose.alpha)+(pose.visible?1:0);
        return visual*31+pose.fill*7+pose.stroke*3+pose.text+(pose.effects==null?0:pose.effects.text.hashCode())+pose.icon*13L;
    }
    static OCard displayedCard(OObject p){
        if(p instanceof OButton&&((OButton)p).cardView!=null)return ((OButton)p).cardView;
        OStack st=p.parent instanceof OCardBase?((OCardBase)p.parent).stack:null;
        if(p.parent instanceof OCard)return (OCard)p.parent;
        return st==null?null:st.curCard;
    }
    static void click(OObject p){
        if(!(p instanceof OButton b)||!b.media.active())return;
        OCard cd=displayedCard(b);if(cd==null)return;
        if(b.media.showsController(b.width,b.height)){
            int[] at=clickLoc();
            if(at!=null&&cd.stack.animations.controllerClick(b,cd,at[0]-b.left,at[1]-b.top))return;
        }
        if(b.media.start.equals("click"))cd.stack.animations.control(b,cd,"playing");
    }
    /** the clickLoc in card pixels, as the host answers it to HyperTalk (the desktop's GUI.clickH/V, the player's click) */
    private static int[] clickLoc(){
        try{
            Result r=new Result();
            if(!UiHost.get().inputFunctions("clickloc",new String[0],null,null,true,r)||r.theResult==null)return null;
            String[] xy=r.theResult.split(",");return new int[]{Integer.parseInt(xy[0].trim()),Integer.parseInt(xy[1].trim())};
        }catch(Exception e){return null;}
    }
    /** A click at (x, y) in the button: on the controller bar, the play box plays or pauses and the track moves to the
     *  clicked place (CardRenderer.controller draws the same parts). false = the click was on the picture. */
    synchronized boolean controllerClick(OButton b,OCard cd,int x,int y){
        int c=ButtonMedia.CONTROLLER_HEIGHT;
        if(y<b.height-c||y>=b.height||x<0||x>=b.width)return false;
        if(x<c){control(b,cd,mediaState(b,cd).equals("playing")?"paused":"playing");}
        else{
            int[] t=CardRenderer.controllerTrack(b.width);
            double f=Math.max(0,Math.min(1,(double)(x-t[0])/t[1]));
            long span=mediaDuration(b,cd),pass=span<=0?0:mediaTime(b,cd)/span;
            if(span>0){long at=(long)(f*span);if(at>=span)at=span-1;seek(b,cd,pass*span+at);}
        }
        UiHost.get().animationChanged(stack);
        return true;
    }
}
