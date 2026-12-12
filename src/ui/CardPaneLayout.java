import java.awt.Component;
import java.awt.Container;
import java.awt.Dimension;
import java.awt.LayoutManager;

/**
 * The card pane's layout: parts keep the bounds HyperZebra gives them, as with a null layout. It exists because AWT asks
 * the native cursor manager for the cursor under the pointer on every add and remove into a container without a layout
 * (Container.addImpl/remove: {@code peer != null && layoutMgr == null && isVisible()}). A go adds every button, field and
 * picture label of the card one by one: on Windows that was 55-62% of a card change (WGlobalCursorManager.setCursor and
 * findHeavyweightUnderCursor; HCspdmetor0.1 card move 2059 on a Ryzen 5 vs ~20000 on an M4 Pro), about 3% on macOS.
 * The cursor is brought up to date once per card change instead (MyPanel.refreshCursor from VEffect.visualEffect).
 * Sizes are what a null layout reports: the pane's own size.
 */
final class CardPaneLayout implements LayoutManager {
	@Override public void addLayoutComponent(String name, Component comp) {}
	@Override public void removeLayoutComponent(Component comp) {}
	@Override public Dimension preferredLayoutSize(Container parent) { return parent.getSize(); }
	@Override public Dimension minimumLayoutSize(Container parent) { return parent.getSize(); }
	@Override public void layoutContainer(Container parent) {}
}
