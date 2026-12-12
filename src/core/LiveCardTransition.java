import java.util.List;

/** Composes an ordinary go while the two card sessions keep running. */
final class LiveCardTransition {
    private final OStack stack;
    private final OCard from, to;
    private final List<CardVisualEffect> effects;
    private final int width, height;
    private final int[] composite;
    private final HzModernEffects modern;
    private final HzImage addColor;
    private int index;
    private int[] previousTarget, solidTarget;
    private long previousWall, elapsed;
    private boolean presented;

    /** The transition last begun (on any thread): what goes on now while it is valid() and not done (VR export: its progress) */
    static volatile LiveCardTransition current;
    private final long total;

    static boolean supports(OStack stack, List<CardVisualEffect> effects) {
        return !effects.isEmpty() && stack.width > 0 && stack.height > 0
            && (long) stack.width * stack.height <= FrameAnimation.MAX_PIXELS
            && UiHost.get().supportsLiveCardTransition(stack);
    }

    LiveCardTransition(OStack stack, List<CardVisualEffect> effects, long now) {
        this.stack = stack;
        from = stack.animations.transitionSource();
        to = stack.curCard;
        this.effects = List.copyOf(effects);
        width = stack.width;
        height = stack.height;
        composite = new int[width * height];
        modern = new HzModernEffects(width, height);
        // Classic AddColor paints into the card window until a script replaces or clears its colours.
        addColor = UiHost.get().snapshotAddColor(stack);
        previousTarget = stack.animations.takeInterruptedFrame(from);
        previousWall = now;
        long sum = 0;
        for (CardVisualEffect e : effects) sum += e.durationMillis() * 1000;
        total = sum;
        current = this;
    }

    /** The card it goes away from, and to */
    OCard from() { return from; }
    OCard to() { return to; }
    /** Whether it has drawn its last stage */
    boolean done() { return index >= effects.size(); }
    /** The stage going on, how far into it (0–1, and seconds), and the target the stage before went to (-1: the first) */
    CardVisualEffect stage() { return effects.get(Math.min(index, effects.size() - 1)); }
    double stageProgress() {
        long d = stage().durationMillis() * 1000;
        return done() ? 1 : d <= 0 ? 1 : Math.max(0, Math.min(1, (double) elapsed / d));
    }
    double stageSeconds() { return done() ? stage().durationMillis() / 1000.0 : elapsed / 1_000_000.0; }
    int previousTarget() { int i = Math.min(index, effects.size() - 1); return i > 0 ? effects.get(i - 1).target() : -1; }
    /** How far it is, 0–1, over all its stages (as of the last frame drawn) */
    double progress() {
        if (total <= 0 || done()) return 1;
        long passed = elapsed;
        for (int i = 0; i < index; i++) passed += effects.get(i).durationMillis() * 1000;
        return Math.max(0, Math.min(1, (double) passed / total));
    }

    boolean valid() {
        return HZ.stack() == stack && stack.curCard == to && stack.animations.transitionSource() == from
            && stack.width == width && stack.height == height;
    }

    /** Leave the last composite available until the normal card is painted or another go takes it. */
    void interrupt() {
        if (presented && valid()) stack.animations.rememberInterruptedFrame(to, composite);
    }

    /** A visual effect runs on the wall clock, whatever a timeline's sound does meanwhile. */
    private void advanceClock(long now) {
        elapsed += Math.max(0, now - previousWall) / 1000;
        previousWall = now;
    }

    /** Returns true after the final stage. Both cards are sampled in the same frame. */
    boolean frame(Gfx source, Gfx target, Gfx display, long now) {
        stack.animations.transitionFrame(now, () -> {
            advanceClock(now);
            PixelEffects.paint(stack,()->compose(source,target));
        });
        display.putPixels(composite, 0, 0, width, height);
        presented = true;
        return index == effects.size();
    }

    private void compose(Gfx source, Gfx target) {
        int[] destination = null;
        while (index < effects.size()) {
            CardVisualEffect stage=effects.get(index);
            int effect=stage.effect(), toEffect=stage.target();
            long duration=stage.durationMillis()*1000;
            if (elapsed >= duration) {
                elapsed -= duration;
                index++;
                if (effect != 0 && index < effects.size()) {
                    if (destination == null && (toEffect == 0 || toEffect == 4)) destination = render(target, to);
                    previousTarget = stageTarget(toEffect, destination);
                }
                solidTarget = null;
                continue;
            }

            int[] old = previousTarget != null ? previousTarget : render(source, from);
            if (effect == 0) {
                System.arraycopy(old, 0, composite, 0, composite.length);
            } else {
                if (destination == null && (toEffect == 0 || toEffect == 4)) destination = render(target, to);
                int[] end = stageTarget(toEffect, destination);
                double progress = (double) elapsed / duration;
                if (stage.pixel()!=null)
                    stage.pixelFrame(stack,old,end,composite,width,height,elapsed/1_000_000.0,progress);
                else if (!modern.frame(effect, old, end, composite, progress))
                    HzEffects.frame(effect, old, end, composite, width, height, progress);
            }
            return;
        }
        // A final effect to a solid colour still unlocks on the destination card.
        CardVisualEffect last=effects.get(effects.size()-1);
        if (last.effect()!=0 && last.target()!=0) {
            if (last.target()==4 && destination==null) destination=render(target,to);
            int[] end=HzEffects.target(last.target(),destination,width,height);
            System.arraycopy(end, 0, composite, 0, composite.length);
        } else {
            if (destination == null) destination = render(target, to);
            System.arraycopy(destination, 0, composite, 0, composite.length);
        }
    }

    private int[] stageTarget(int toEffect, int[] destination) {
        if (toEffect < 1 || toEffect > 3) return HzEffects.target(toEffect, destination, width, height);
        if (solidTarget == null) solidTarget = HzEffects.target(toEffect, null, width, height);
        return solidTarget;
    }

    private int[] render(Gfx surface, OCard card) {
        CardRenderer.transitionCard(surface, stack, card, addColor);
        return surface.getPixels(0, 0, width, height);
    }
}
