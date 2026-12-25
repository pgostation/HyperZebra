import java.awt.AWTEvent;
import java.awt.Component;
import java.awt.Container;
import java.awt.EventQueue;
import java.awt.Point;
import java.awt.Toolkit;
import java.awt.event.MouseEvent;
import javax.swing.SwingUtilities;

/** Remap native browse clicks before Swing's lightweight dispatcher chooses an untransformed child. One queue is pushed for
 *  the process; each stack that runs (StackSpaces) adds its own remapping. */
final class TimelineMouse extends EventQueue {
    private static boolean installed;
    private Component pressed;
    private OObject pressedPart;
    private OCard pressedCard;
    private boolean released;
    private static final class RemappedEvent extends MouseEvent {
        final Point cardPoint;
        RemappedEvent(Component source,MouseEvent original,Point local,Point cardPoint) {
            super(source,original.getID(),original.getWhen(),original.getModifiersEx(),local.x,local.y,
                original.getXOnScreen(),original.getYOnScreen(),original.getClickCount(),original.isPopupTrigger(),original.getButton());
            this.cardPoint=cardPoint;
        }
    }
    static Point cardPoint(MouseEvent event,MyPanel pane) {
        return event instanceof RemappedEvent mapped ? mapped.cardPoint
            : SwingUtilities.convertPoint(event.getComponent(),event.getPoint(),pane);
    }

    static void install() {
        if (installed) return;
        TimelineMouse queue = new TimelineMouse();
        StackSpaces.mouseRemaps.add(queue::remap);
        if (StackSpaces.mouseRemaps.size()==1) Toolkit.getDefaultToolkit().getSystemEventQueue().push(queue);
        installed = true;
    }
    @Override protected void dispatchEvent(AWTEvent event) {
        if (event instanceof MouseEvent mouse)
            for (var remap : StackSpaces.mouseRemaps) if (remap.test(mouse)) return;
        super.dispatchEvent(event);
    }
    private boolean remap(MouseEvent event) {
        int id = event.getID();
        if (id==MouseEvent.MOUSE_PRESSED) clearPress();
        if (id!=MouseEvent.MOUSE_PRESSED && id!=MouseEvent.MOUSE_RELEASED && id!=MouseEvent.MOUSE_DRAGGED
                && id!=MouseEvent.MOUSE_CLICKED) return false;
        if (PCARD.pc==null || PCARD.pc.mainPane==null || PCARD.pc.tool!=null || AuthTool.tool!=null) return false;
        MyPanel pane = PCARD.pc.mainPane;
        OStack stack = HZ.stack();
        if (stack==null || stack.curCard==null || !pane.isShowing()) return false;
        Component original = event.getComponent();
        if (original == null || (original != PCARD.pc && !SwingUtilities.isDescendingFrom(original,pane))) return false;
        OCard card = stack.curCard;
        boolean capture = pressed!=null && (id==MouseEvent.MOUSE_CLICKED ? released : !released);
        if (id==MouseEvent.MOUSE_CLICKED && !capture) return false;
        if (capture && (pressedCard!=card || !SwingUtilities.isDescendingFrom(pressed,pane) && pressed!=pane)) {
            clearPress();
            return true;
        }
        if (!capture && !stack.animations.hasTimelinePose(card)) return false;
        Point p = SwingUtilities.convertPoint(original,event.getPoint(),pane);
        if (!capture && !pane.contains(p)) return false;
        double scale = Host.get().scale(), x = p.x/scale, y = p.y/scale;
        OObject part = capture ? pressedPart : find(card,x,y);
        Component root = part == null ? pane : AnimationDesktop.component(part);
        if (root == null || !capture && !root.isShowing()) return false;
        Point local = part==null ? p : localPoint(card,part,root,x,y,scale);
        Component target = capture ? pressed : root;
        if (!capture && part!=null && root instanceof Container container) {
            Component child = SwingUtilities.getDeepestComponentAt(container,local.x,local.y);
            if (child!=null) target=child;
        }
        if (id==MouseEvent.MOUSE_PRESSED) {
            pressed=target;pressedPart=part;pressedCard=card;
        }
        Point destination = SwingUtilities.convertPoint(root,local,target);
        target.dispatchEvent(new RemappedEvent(target,event,destination,p));
        if (id==MouseEvent.MOUSE_RELEASED) released=true;
        if (id==MouseEvent.MOUSE_CLICKED) clearPress();
        return true;
    }
    private void clearPress() { pressed=null;pressedPart=null;pressedCard=null;released=false; }
    private static Point localPoint(OCard card,OObject part,Component root,double x,double y,double scale) {
        var pose = card.stack.animations.pose(part,card);
        if (!pose.visible) return new Point(-1,-1);
        int offset = part instanceof OShape s ? s.padding() : 0;
        return new Point((int)Math.floor((pose.transform.inverseX(x,y)-part.left+offset)*scale),
            (int)Math.floor((pose.transform.inverseY(x,y)-part.top+offset)*scale));
    }
    private static OObject find(OCard card,double x,double y) {
        for (OCardBase owner : new OCardBase[]{card,card.bg}) {
            if (owner==null) continue;
            var parts = owner.stacking();
            for (int i=parts.size()-1;i>=0;i--) {
                OObject part = parts.get(i);
                if (part instanceof OShape && !GShape.receivesMouse()) continue;
                if (card.stack.animations.pose(part,card).hits(part,x,y)) return part;
            }
        }
        return null;
    }
}
