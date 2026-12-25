import java.awt.*;
import java.awt.image.BufferedImage;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashSet;
import java.util.function.Predicate;
import javax.swing.*;

/** Actual Swing authoring controls, layer rendering and card snapshots at desktop zoom. */
public class PixelEffectsSwingTest {
    static OStack stack;
    static PCARD frame;
    static OCard first, second;
    static OButton actor;
    static PixelEffectDialog editor;
    static Timer poll;
    static int frames;
    static final HashSet<Integer> colors = new HashSet<>();

    private static void check(boolean valid,String message) {
        if (!valid) throw new AssertionError(message);
    }
    private static OButton button(OCard card,String name,int x,int y,int rgb) {
        OButton button=new OButton(card,card.newPartId());
        button.name=name;button.style=2;button.showName=false;button.bgColor=new Color(rgb);
        button.left=x-15;button.top=y-15;button.width=30;button.height=30;
        AuthoringUndoTest.add(card,button);
        return button;
    }
    private static Component find(Container parent,Predicate<Component> check) {
        for (Component child:parent.getComponents()) {
            if (check.test(child)) return child;
            if (child instanceof Container c) {
                Component result=find(c,check);
                if (result!=null) return result;
            }
        }
        return null;
    }
    private static JButton button(String title) {
        return (JButton)find(editor,c->c instanceof JButton b && b.getText().equals(International.t(title)));
    }

    private static void setup() throws Exception {
        UiHost.set(new SwingUiHost());Host.set(new SwingHost());Platform.set(new JdkPlatform());
        frame=PCARD.pc=new PCARD(); HZ.setIntl(new International("ja"));frame.intl=HZ.intl();frame.setJMenuBar(new JMenuBar());
        stack=new OStack(frame);HZ.setStack(stack);stack.userLevel=5;stack.createdByVersion="3.0";stack.scriptList=new ArrayList<>();
        stack.width=240;stack.height=160;
        stack.file=Files.createTempDirectory("p6-swing").resolve("_stack.xml").toFile();
        first=AuthoringUndoTest.setup(stack);
        stack.cdCacheList.add(first);stack.cardIdList.add(first.id);first.bitmapName="";first.bg.bitmapName="";
        second=new OCard(stack);second.id=first.id+1;second.name="Second";second.bg=first.bg;second.parent=first.bg;second.bgid=first.bgid;
        stack.cdCacheList.add(second);stack.cardIdList.add(second.id);
        actor=button(first,"Actor",50,60,0xc8141e);
        button(first,"Old",95,60,0xc81010);button(second,"New",95,60,0x1428d0);
        frame.toolbar=new GToolBar(frame);frame.mainPane=new MyPanel(frame);
        frame.mainPane.setLayout(null);
        frame.mainPane.setPreferredSize(new Dimension(Host.get().toPhysical(240),Host.get().toPhysical(160)));
        frame.add(frame.mainPane);frame.pack();frame.setVisible(true);OCard.reloadCurrentCard();
        AuthDialog.openAuthDialog(frame,"stack",stack);
        check(GifAnimationSwingTest.find(AuthDialog.authDialog,"pixelEffects") instanceof JButton,"Stack Info exposes the pixel library");
        AuthDialog.authDialog.dispose();
        editor=new PixelEffectDialog(frame,stack);
        JTextField name=(JTextField)GifAnimationSwingTest.find(editor,"pixelEffectName");
        JTextArea code=(JTextArea)GifAnimationSwingTest.find(editor,"pixelEffectScript");
        JComboBox<?> resolution=(JComboBox<?>)GifAnimationSwingTest.find(editor,"pixelPreviewResolution");
        name.setText("Plain");code.setText("put param(1) + 50 * strength into r");
        resolution.setSelectedItem(25);
        button("Preview").doClick();
    }

    private static void install() throws Exception {
        button("Apply").doClick();
        check(stack.pixelEffects.find("Plain",false)!=null,"editor saves the named program");
        EffectsDialog effects=new EffectsDialog(actor);
        JComboBox<?> choice=(JComboBox<?>)GifAnimationSwingTest.find(effects,"pixelFilter");
        check(choice!=null && choice.getItemCount()==1,"part inspector lists the saved filter");
        choice.setSelectedIndex(0);
        BufferedImage image=VisualEffectsTest.desktop(frame);
        check(GifAnimationSwingTest.pixel(image,50,60)==0xff32141e,"Swing draws the named filter with the expected local pixels");
        check(GifAnimationSwingTest.pixel(image,95,60)==0xffc81010,"neighbour unaffected");
        stack.pixelEffects=stack.pixelEffects.with(PixelEffects.Definition.compile("Mix",true,
            "put param(1) into g\nput nextBlue(x,y) into b"));
        editor.dispose();
        poll=new Timer(15,e->{
            BufferedImage live=frame.mainPane.liveTransitionFrame;
            if (live==null) return;
            colors.add(live.getRGB(95,60));
            frames++;
        });
        poll.start();
    }

    private static void edt(Checked task) throws Exception {
        SwingUtilities.invokeAndWait(()->{try{task.run();}catch(Exception e){throw new RuntimeException(e);}});
    }
    interface Checked {void run() throws Exception;}

    public static void main(String[] args) throws Exception {
        // the frames between the two cards are looked at: the effects take the time the script gives them (at RunTest's
        // fastest, 0.1 s, a busy machine draws only the last frame)
        System.setProperty("hz.effects.fastest","false");
        try {
            edt(PixelEffectsSwingTest::setup);
            var previewReady=new java.util.concurrent.atomic.AtomicBoolean();
            long wait=System.nanoTime()+30_000_000_000L;
            while (!previewReady.get() && System.nanoTime()<wait) {
                Thread.sleep(20);
                edt(()->previewReady.set(find(editor,c->c instanceof JLabel label && label.getText().startsWith("80 × 50 px"))!=null));
            }
            check(previewReady.get(),"25% preview renders asynchronously at 80 × 50 pixels");
            edt(PixelEffectsSwingTest::install);
            TalkPump.start();
            TTalk.queueMessageBoxLine("visual effect pixel \"Mix\" slowly with \"77\"\ngo card id "+second.id,first);
            TalkPump.drain(1);
            edt(()->check(stack.curCard==second && !HZ.lockedScreen && colors.contains(0xffc84dd0),"Swing live transition uses both images: colors="+colors.stream().map(Integer::toHexString).toList()));
            int count=frames;
            TTalk.queueMessageBoxLine("lock screen\ngo card id "+first.id+
                "\nunlock screen with visual effect pixel \"Mix\" slowly with \"99\"",second);
            TalkPump.drain(1);
            edt(()->check(stack.curCard==first && !HZ.lockedScreen && colors.contains(0xff146310),"Swing explicit unlock uses both snapshots: "+stack.curCard.id+" locked="+HZ.lockedScreen+" colors="+colors.stream().map(Integer::toHexString).toList()));
            System.out.println("Swing pixel effects passed at zoom "+Host.get().scale()+"; preview 80×50, saved library, part isolation, live and frozen playback; "+count+" live EDT samples.");
        } finally {
            edt(()->{if (poll!=null) poll.stop();for(Window w:Window.getWindows())w.dispose();});
        }
        System.exit(0);
    }
}
