import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.awt.image.DataBufferInt;
import java.io.IOException;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.function.BooleanSupplier;

/**
 * A stack timeline rendered without playing it: one offscreen copy (MovieScene) of each card it shows, the card shown at
 * each time following the card switches from the starting card, and a switch's visual effect composed from both cards'
 * frames as the card window composes it (LiveCardTransition: HzEffects / HzModernEffects / pixel transitions, one stage).
 * Like the Timeline editor's preview, only the timeline is evaluated: no script runs, so the cards' own openCard
 * animations and timelines do not start.
 */
final class StackMovie implements AutoCloseable {
    final OStack source;
    final Show.Def show;
    final int startCard;
    private final Map<Integer,MovieScene> scenes;
    private final List<CardVisualEffect> effects;
    private final Map<Integer,MovieMedia> media=new HashMap<>();
    private BufferedImage oldFrame, newFrame;
    private int[] composite;
    private HzModernEffects modern;

    private StackMovie(OStack source,Show.Def show,int startCard,Map<Integer,MovieScene> scenes,List<CardVisualEffect> effects) {
        this.source=source;
        this.show=show;
        this.startCard=startCard;
        this.scenes=scenes;
        this.effects=effects;
    }

    /** Copies the starting card and every card the timeline switches to (on the event thread, as MovieScene.capture). */
    static StackMovie capture(OStack stack,Show.Def show,int startCard) throws IOException {
        if (!show.stack()) throw new IllegalArgumentException("Not a stack timeline");
        Map<Integer,MovieScene> scenes=new LinkedHashMap<>();
        try {
            List<Integer> ids=new ArrayList<>();
            ids.add(startCard);
            for (Show.Cut cut:show.cuts()) ids.add(cut.card());
            for (int id:ids) {
                if (scenes.containsKey(id)) continue;
                OCard card=stack.GetCardbyId(id);
                if (card==null) throw new IOException("A card the timeline switches to is missing.");
                scenes.put(id,MovieScene.capture(card,show));
            }
            List<CardVisualEffect> effects=new ArrayList<>();
            for (Show.Cut cut:show.cuts()) effects.add(effect(stack,cut.effect()));
            return new StackMovie(stack,show,startCard,scenes,effects);
        } catch (IOException | RuntimeException e) {
            for (MovieScene scene:scenes.values()) scene.close();
            throw e;
        }
    }

    /** A card switch's effect as the visual effect command reads it, or null for none (or one that cannot be read). */
    static CardVisualEffect effect(OStack stack,String text) {
        if (text==null || text.isBlank()) return null;
        ArrayList<String> words=new ArrayList<>(Arrays.asList(text.strip().split("\\s+")));
        try {
            if (words.get(0).equals("pixel") && words.size()>1) {
                int end=words.size(), speed=3;
                String last=words.get(end-1);
                if (last.equals("fast") || last.equals("slow") || last.equals("slowly")) {
                    speed=last.equals("fast")?2:4;
                    end--;
                    if (end>2 && words.get(end-1).equals("very")) { speed=speed==2?1:5; end--; }
                }
                String name=String.join(" ",words.subList(1,end));
                return CardVisualEffect.custom(speed,stack.pixelEffects.transition(name,new double[0]));
            }
            CardVisualEffect effect=CardVisualEffect.classic(TUtil.getVisualMode(words,0,words.size()-1));
            return effect.durationMillis()>0?effect:null;
        } catch (xTalkException | RuntimeException e) { return null; }
    }

    int width() { return source.width; }
    int height() { return source.height; }
    java.util.Collection<MovieScene> scenes() { return scenes.values(); }

    /** The button media players of each card (movies through FFmpeg), for one export. */
    void openMedia(int fps,Path temp,MovieExport.Job job,Path destination) throws IOException {
        for (var entry:scenes.entrySet()) {
            MovieMedia players=new MovieMedia(entry.getValue().card,fps,temp,job);
            media.put(entry.getKey(),players);
            players.checkDestination(destination);
        }
    }

    /** What is on screen at this time: the card, the card before it and the switch's effect with its progress. */
    record Shot(int card,int previous,CardVisualEffect effect,double progress,long shownUs,long previousShownUs) {}
    Shot shot(long us) {
        List<Show.Cut> cuts=show.cuts();
        int index=-1;
        for (int i=0;i<cuts.size() && cuts.get(i).ms()*1000L<=us;i++) index=i;
        if (index<0) return new Shot(startCard,startCard,null,1,0,0);
        Show.Cut cut=cuts.get(index);
        int previous=index==0?startCard:cuts.get(index-1).card();
        long previousShown=index==0?0:cuts.get(index-1).ms()*1000L;
        CardVisualEffect effect=effects.get(index);
        long into=us-cut.ms()*1000L, length=effect==null?0:effect.durationMillis()*1000L;
        if (effect==null || into>=length) return new Shot(cut.card(),cut.card(),null,1,cut.ms()*1000L,0);
        return new Shot(cut.card(),previous,effect,(double)into/length,cut.ms()*1000L,previousShown);
    }

    /** The 2D over a card's 3D at this time (shown since shownUs): MovieScene.overLayer, the card's size ARGB */
    int[] overLayer(int card,long us,long shownUs,MovieExport.Job job,int scale) throws IOException {
        MovieScene scene=scenes.get(card);
        if (scene==null) throw new IOException("The timeline goes to a card the stack does not have.");
        var images=sample(card,us-shownUs);
        int[][] out=new int[1][];
        MovieExport.onEdt(()->out[0]=scene.overLayer(us,images,job::cancelled,scale));
        return out[0];
    }
    /** One card alone at this time on the background, scale times its size each way (VR: a card without 3D) */
    int[] picture(int card,long us,long shownUs,int background,MovieExport.Job job,int scale) throws IOException {
        MovieScene scene=scenes.get(card);
        if (scene==null) throw new IOException("The timeline goes to a card the stack does not have.");
        var images=sample(card,us-shownUs);
        int[][] out=new int[1][];
        MovieExport.onEdt(()->out[0]=scene.picture(us,images,job::cancelled,scale,background));
        return out[0];
    }

    /** One card alone at this time (shown since shownUs), into output (VR: a card without 3D on its screen) */
    void renderCard(int card,long us,long shownUs,int background,BufferedImage output,MovieExport.Job job) throws IOException {
        MovieScene scene=scenes.get(card);
        if (scene==null) throw new IOException("The timeline goes to a card the stack does not have.");
        var images=sample(card,us-shownUs);
        MovieExport.onEdt(()->scene.render(us,us,us,background,images,output,job::cancelled));
    }

    /** Renders the frame at this time (us from the timeline's start) into output, letterboxed on the background. */
    void render(long us,int background,BufferedImage output,MovieExport.Job job) throws IOException {
        Shot shot=shot(us);
        if (shot.effect==null) {
            MovieScene scene=scenes.get(shot.card);
            var images=sample(shot.card,us-shot.shownUs);
            MovieExport.onEdt(()->scene.render(us,us,us,background,images,output,job::cancelled));
            return;
        }
        int w=width(), h=height();
        if (oldFrame==null) {
            oldFrame=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            newFrame=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
            composite=new int[w*h];
            modern=new HzModernEffects(w,h);
        }
        MovieScene before=scenes.get(shot.previous), after=scenes.get(shot.card);
        var beforeImages=sample(shot.previous,us-shot.previousShownUs);
        var afterImages=sample(shot.card,us-shot.shownUs);
        BooleanSupplier cancelled=job::cancelled;
        MovieExport.onEdt(()->{
            before.render(us,us,us,background,beforeImages,oldFrame,cancelled);
            after.render(us,us,us,background,afterImages,newFrame,cancelled);
        });
        int[] old=pixels(oldFrame), next=pixels(newFrame);
        for (int i=0;i<old.length;i++) { old[i]|=0xff000000; next[i]|=0xff000000; }
        CardVisualEffect stage=shot.effect;
        int[] end=HzEffects.target(stage.target(),next,w,h);
        if (stage.pixel()!=null)
            stage.pixelFrame(after.card.stack,old,end,composite,w,h,shot.progress*stage.durationMillis()/1000.0,shot.progress);
        else if (stage.effect()==0) System.arraycopy(old,0,composite,0,composite.length);
        else if (!modern.frame(stage.effect(),old,end,composite,shot.progress))
            HzEffects.frame(stage.effect(),old,end,composite,w,h,shot.progress);
        BufferedImage frame=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);
        System.arraycopy(composite,0,pixels(frame),0,composite.length);
        // the same scaling and letterbox as MovieScene.render
        int width=output.getWidth(), height=output.getHeight();
        double scale=Math.min((double)width/w,(double)height/h);
        int sw=Math.max(1,(int)Math.round(w*scale)), sh=Math.max(1,(int)Math.round(h*scale));
        Graphics2D g=output.createGraphics();
        try {
            g.setColor(new Color(background));
            g.fillRect(0,0,width,height);
            g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
            g.drawImage(frame,(width-sw)/2,(height-sh)/2,sw,sh,null);
        } finally { g.dispose(); }
    }

    private Map<Timeline.Target,HzImage> sample(int card,long shownUs) throws IOException {
        MovieMedia players=media.get(card);
        return players==null?Map.of():players.sample(Math.max(0,shownUs));
    }
    private static int[] pixels(BufferedImage image) { return ((DataBufferInt)image.getRaster().getDataBuffer()).getData(); }

    void closeMedia() {
        for (MovieMedia players:media.values()) {
            try { players.close(); } catch (Exception ignored) {}
        }
        media.clear();
    }
    @Override public void close() {
        closeMedia();
        for (MovieScene scene:scenes.values()) scene.close();
    }
}
