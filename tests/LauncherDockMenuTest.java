import java.io.File;
import java.nio.file.Files;
import javax.swing.*;

/** Each dock item's menu acts on that item only; no shared "…" button; the launcher's menus, tabs and spread dock. */
public class LauncherDockMenuTest {
    public static void main(String[] args) throws Exception {
        File state = Files.createTempDirectory("launcher-dock-menu").toFile();
        System.setProperty("hz.state.dir", state.getPath());
        File first = new File(state, "First.hzb"), second = new File(state, "Second.hzb");
        first.mkdir(); second.mkdir();
        SwingUtilities.invokeAndWait(() -> {
            try {
                PCARD.pc = new PCARD(); HZ.setIntl(new International("English"));
                LauncherStore store = LauncherStore.get();
                store.addToDock(first); store.addToDock(second);
                GLauncher.install();
                check(GLauncher.instance.dockFiles().equals(java.util.Arrays.asList(first.getCanonicalFile(), second.getCanonicalFile())), "registered items in dock order");
                check(!hasMoreButton(GLauncher.instance.getContentPane()), "no shared \"…\" button beside the dock");
                JPopupMenu secondMenu = GLauncher.instance.dockMenuFor(second);
                check(secondMenu!=null && store.isInDock(first) && store.isInDock(second), "building a menu changes nothing");
                JMenuItem remove = null;
                for(java.awt.Component c : secondMenu.getComponents())
                    if(c instanceof JMenuItem && ((JMenuItem)c).getText().equals("Remove from Dock")) remove = (JMenuItem)c;
                check(remove != null, "second target offers its own commands");
                remove.doClick();
                check(store.isInDock(first) && !store.isInDock(second), "second target removed, first untouched");
                GLauncher launcher = GLauncher.instance;
                // the menus: no Go menu; Tools opens Home, the resource editor and the running programs' information
                JMenuBar bar = launcher.getJMenuBar();
                JMenu tools = null;
                for(int i=0; i<bar.getMenuCount(); i++){
                    check(!bar.getMenu(i).getText().equals("Go"), "no Go menu");
                    if(bar.getMenu(i).getText().equals("Tools")) tools = bar.getMenu(i);
                }
                check(tools!=null, "a Tools menu on every platform");
                java.util.List<String> items = new java.util.ArrayList<String>();
                for(java.awt.Component c: tools.getMenuComponents()) if(c instanceof JMenuItem) items.add(((JMenuItem)c).getText());
                check(items.contains("Open Home Stack") && items.contains("Resource Editor…") && items.contains("Running Programs Info…"), "Tools items: "+items);
                // the page buttons are tabs: a second click leaves the page up
                JButton settingsTab = tab(launcher.getContentPane(), "settings");
                check(settingsTab!=null, "a Settings tab");
                settingsTab.doClick();
                check("settings".equals(launcher.currentPage()) && settingsTab.isSelected(), "the tab shows its page");
                settingsTab.doClick();
                check("settings".equals(launcher.currentPage()) && settingsTab.isSelected(), "clicking the selected tab again keeps its page");
                check(!tab(launcher.getContentPane(), "recent").isSelected(), "only one tab selected");
                // the dock spread over the window is a passing view: a tab puts it back, and it is never saved
                launcher.setDockExpanded(true);
                check(launcher.dockExpanded() && "dock".equals(launcher.currentPage()) && !settingsTab.isSelected(), "the dock fills the window, no tab selected");
                tab(launcher.getContentPane(), "appearance").doClick();
                check(!launcher.dockExpanded() && "appearance".equals(launcher.currentPage()), "a tab puts the dock back and shows its page");
                launcher.setDockExpanded(true);
                launcher.setDockExpanded(false);
                check("appearance".equals(launcher.currentPage()), "putting the dock back returns to the tab that was up");
                launcher.setDockExpanded(true);
                check(!new LauncherAppearance(new File(state, "launcher-appearance.properties")).dockGrid, "the spread dock is not a saved setting");
                launcher.setDockExpanded(false);
                // a program's own settings are reachable without the dock: its history row and the Mac Application Settings page
                File program = App68kSmokeTest.buildApplication(new File(state, "Hello Game"));
                check(MacApp68k.isApplication(program), "a small 68K program is made");
                store.recordOpened(program, LauncherStore.KIND_APP); launcher.refresh();
                check(!store.isInDock(program), "the program is only in the history");
                check(menuTexts(launcher.historyMenuFor(program)).contains("Application Settings…"), "its history menu offers Application Settings…");
                java.util.List<String> programs = menuTexts(launcher.programSettingsMenu());
                check(programs.contains(StackFiles.displayName(program)) && programs.contains("Other…"), "the settings page lists it: "+programs);
                check(menuTexts(launcher.historyMenuFor(first))==null || !menuTexts(launcher.historyMenuFor(first)).contains("Application Settings…"), "a stack has no program settings");
                // the dock's tabs: each shows its own items; the history's Add to Dock becomes a submenu of the tabs
                launcher.setDockTabs(true);
                check(launcher.dockFiles().equals(java.util.Arrays.asList(first.getCanonicalFile())), "turning the tabs on shows the first tab: the dock as it was");
                int tab = launcher.addTab(); launcher.selectDockTab(tab);
                check(store.shownDockTab()==tab && launcher.dockFiles().isEmpty(), "a new tab shows its own (no) items");
                JMenu addTo = null;
                for(java.awt.Component c: launcher.historyMenuFor(program).getComponents()) if(c instanceof JMenu && ((JMenu)c).getText().equals("Add to Dock")) addTo = (JMenu)c;
                check(addTo!=null && addTo.getItemCount()==4 && addTo.getItem(0).getText().equals("Dock") && addTo.getItem(1).getText().equals("Tab 2") && addTo.getItem(3).getText().equals("New Tab"), "Add to Dock lists the tabs, then New Tab");
                addTo.getItem(1).doClick();
                check(store.isInDockTab(program, tab) && !store.isInDockTab(program, 0) && launcher.dockFiles().equals(java.util.Arrays.asList(program.getCanonicalFile())), "choosing a tab registers the program there");
                check(menuTexts(launcher.tabMenu(tab)).equals(java.util.Arrays.asList("Rename Tab…", "Tab Color", "New Tab", "Delete Tab")), "a tab's menu: "+menuTexts(launcher.tabMenu(tab)));
                launcher.setDockTabs(false);
                check(launcher.dockFiles().equals(java.util.Arrays.asList(first.getCanonicalFile())) && menuTexts(launcher.historyMenuFor(program)).contains("Add to Dock"), "tabs off: the first tab and a plain Add to Dock");
                store.removeDockTab(tab);
                store.removeFromDock(first); GLauncher.instance.refresh();
                check(GLauncher.instance.dockFiles().isEmpty() && GLauncher.instance.dockMenuFor(first)==null, "empty dock offers nothing");
                // a HyperZebra stack is exported from its menus here as from its File > Export (a program: Export as Application…)
                File exported = new File(state, "Exported.hzb");
                exported.mkdir(); Files.write(new File(exported, "_stack.xml").toPath(), new byte[0]);
                store.recordOpened(exported, LauncherStore.KIND_STACK); store.addToDock(exported); launcher.refresh();
                java.util.List<String> exports = java.util.Arrays.asList("Export for Web…", "Export for Apple Devices…", "Export for Godot…", "Export HyperCard Stack…");
                check(exports.equals(exportTexts(launcher.historyMenuFor(exported))), "a stack's history menu: Export "+exportTexts(launcher.historyMenuFor(exported)));
                check(exports.equals(exportTexts(launcher.dockMenuFor(exported))), "a stack's dock menu: Export "+exportTexts(launcher.dockMenuFor(exported)));
                check(exportTexts(launcher.historyMenuFor(program))==null && menuTexts(launcher.historyMenuFor(program)).contains("Export as Application…"), "a program has Export as Application… instead");
                // translation: Translation Settings… alone, as a stack's File menu and a running program's Apple menu have it
                // (Resource Translation… and AI Chat… are at the foot of its dialog)
                store.addToDock(program); launcher.refresh();
                for(JPopupMenu m: new JPopupMenu[]{launcher.historyMenuFor(program), launcher.dockMenuFor(program), launcher.historyMenuFor(exported), launcher.dockMenuFor(exported)}){
                    java.util.List<String> t = menuTexts(m);
                    check(t.indexOf("Translation Settings…")>=0 && t.indexOf("Translation Settings…")==t.lastIndexOf("Translation Settings…")
                        && !t.contains("Resource Translation…") && !t.contains("Resource Translation with AI Chat…"), "one translation item, Translation Settings…: "+t);
                }
                // a history row's menu and a dock button's menu: the same commands in the same order (the history adds its own two)
                java.util.List<String> historyOnly = java.util.Arrays.asList("Remove from History", "Clear History");
                for(File f: new File[]{program, exported}){
                    java.util.List<String> h = new java.util.ArrayList<String>(menuTexts(launcher.historyMenuFor(f)));
                    check(h.subList(h.size()-2, h.size()).equals(historyOnly), "the history's own commands last: "+h);
                    h.removeAll(historyOnly);
                    check(h.equals(menuTexts(launcher.dockMenuFor(f))), "history and dock alike: "+h+" / "+menuTexts(launcher.dockMenuFor(f)));
                }
                check(menuTexts(launcher.dockMenuFor(program)).equals(java.util.Arrays.asList("Open", "Open Read-Only", "Open a Working Copy…", "Recent Documents",
                    "Application Settings…", "Translation Settings…", "Export as Application…", "Show in Finder", "Remove from Dock")), "a program's commands in order: "+menuTexts(launcher.dockMenuFor(program)));
                check(menuTexts(launcher.dockMenuFor(exported)).equals(java.util.Arrays.asList("Open", "Individual Stack Settings…", "Translation Settings…", "Export",
                    "Show in Finder", "Remove from Dock")), "a stack's commands in order: "+menuTexts(launcher.dockMenuFor(exported)));
                // moved away: Locate… and the dock, in both
                File moved = new File(state, "Moved.hzb");
                moved.mkdir(); Files.write(new File(moved, "_stack.xml").toPath(), new byte[0]);
                store.recordOpened(moved, LauncherStore.KIND_STACK); store.addToDock(moved);
                Files.delete(new File(moved, "_stack.xml").toPath()); Files.delete(moved.toPath()); launcher.refresh();
                java.util.List<String> gone = java.util.Arrays.asList("Locate…", "Remove from Dock");
                check(gone.equals(menuTexts(launcher.dockMenuFor(moved))), "a moved dock item: "+menuTexts(launcher.dockMenuFor(moved)));
                java.util.List<String> goneHistory = new java.util.ArrayList<String>(gone); goneHistory.addAll(historyOnly);
                check(goneHistory.equals(menuTexts(launcher.historyMenuFor(moved))), "a moved history row: "+menuTexts(launcher.historyMenuFor(moved)));
                store.removeFromDock(moved);
                store.removeFromDock(program);
                store.removeFromDock(exported); launcher.refresh();
                dockInAMenu(launcher, store, state);
                System.out.println("LauncherDockMenuTest passed");
            } catch(Exception e) { throw new RuntimeException(e); }
            finally { if(GLauncher.instance!=null) GLauncher.instance.dispose(); if(PCARD.pc!=null) PCARD.pc.dispose(); }
        });
        System.exit(0);
    }
    /** The dock as a VM program's Apple menu shows it: nothing is read until a list opens; a long list stops at its first entries. */
    private static void dockInAMenu(GLauncher launcher, LauncherStore store, File dir) throws Exception {
        for(File f: store.dockItems()) store.removeFromDock(f);
        check(texts(opened(launcher.dockMenu())).equals(java.util.Arrays.asList("None")) && !opened(launcher.dockMenu()).getItem(0).isEnabled(), "an empty dock: None, grey");
        int total = GLauncher.DOCK_MENU_ENTRIES+5;
        java.util.List<File> many = new java.util.ArrayList<File>();
        for(int i=0; i<total; i++){ File f = new File(dir, "Item"+i+".hzb"); f.mkdir(); many.add(f); store.addToDock(f); }
        JMenu menu = launcher.dockMenu();
        File slow = new File(dir, "Read Later.hzb");
        slow.mkdir();
        javax.swing.Icon before = launcher.dockIconLater(slow);
        check(before.getClass().getSimpleName().equals("LaterIcon") && before.getIconWidth()>0, "a dock icon is read away from the EDT: a stand-in of its size first");
        for(int i=0; i<500 && launcher.dockIconLater(slow).getClass()==before.getClass(); i++) Thread.sleep(10);
        check(launcher.dockIconLater(slow).getClass()!=before.getClass(), "the icon itself once it is read");
        check(menu.getItemCount()==1 && menu.getItem(0).getIcon()==null, "nothing of the dock is read until the menu opens");
        opened(menu);
        check(menu.getItem(0).getText().equals("Item0") && menu.getItem(0).getIcon()!=null && menu.getItem(GLauncher.DOCK_MENU_ENTRIES-1).getText().equals("Item"+(GLauncher.DOCK_MENU_ENTRIES-1)), "the first entries, with their icons");
        check(menu.getItemCount()==GLauncher.DOCK_MENU_ENTRIES+2 && menu.getItem(GLauncher.DOCK_MENU_ENTRIES)==null && menu.getItem(GLauncher.DOCK_MENU_ENTRIES+1).getText().equals("5 More in the Launcher…"), "the rest is counted: "+texts(menu));
        opened(menu);
        check(menu.getItemCount()==GLauncher.DOCK_MENU_ENTRIES+2, "opened again, filled again");
        menu.getItem(GLauncher.DOCK_MENU_ENTRIES+1).doClick();
        check(launcher.isVisible(), "the last entry shows the launcher");
        // tabs: a long list's last entry shows that tab; one tab alone needs no submenu; with the tabs off only the first tab is on show
        launcher.setDockTabs(true);
        check(texts(opened(launcher.dockMenu())).size()==GLauncher.DOCK_MENU_ENTRIES+1, "one tab: its items directly");
        int tab = launcher.addTab();
        for(File f: many) store.addToDockTab(f, tab);
        store.setDockTabColor(tab, 0xff0000);
        menu = opened(launcher.dockMenu());
        check(texts(menu).equals(java.util.Arrays.asList("Dock", "Tab 2")) && menu.getItem(0).getIcon()==null && menu.getItem(1).getIcon()!=null, "a submenu per tab, with its colour: "+texts(menu));
        JMenu second = (JMenu)menu.getItem(1);
        check(second.getItemCount()==1, "a tab's list is read when it opens");
        opened(second);
        check(second.getItem(0).getText().equals("Item0") && second.getItemCount()==GLauncher.DOCK_MENU_ENTRIES+2, "the tab's items: "+texts(second));
        second.getItem(GLauncher.DOCK_MENU_ENTRIES+1).doClick();
        check(store.shownDockTab()==tab, "the last entry of a long tab shows that tab");
        launcher.setDockTabs(false);
        check(texts(opened(launcher.dockMenu())).get(0).equals("Item0"), "the tabs off: the first tab, as the dock then shows");
        store.removeDockTab(tab);
        for(File f: store.dockItems()) store.removeFromDock(f);
    }
    /** {@code menu} after its listeners have run, as when it opens. */
    private static JMenu opened(JMenu menu) {
        javax.swing.event.MenuEvent e = new javax.swing.event.MenuEvent(menu);
        for(javax.swing.event.MenuListener l: menu.getMenuListeners()) l.menuSelected(e);
        return menu;
    }
    private static java.util.List<String> texts(JMenu menu) {
        java.util.List<String> r = new java.util.ArrayList<String>();
        for(int i=0; i<menu.getItemCount(); i++) if(menu.getItem(i)!=null) r.add(menu.getItem(i).getText());
        return r;
    }
    private static java.util.List<String> menuTexts(JPopupMenu menu) {
        if(menu==null) return null;
        java.util.List<String> r = new java.util.ArrayList<String>();
        for(java.awt.Component c: menu.getComponents()) if(c instanceof JMenuItem) r.add(((JMenuItem)c).getText());
        return r;
    }
    /** The items of a menu's Export submenu (separators left out), or null: none. */
    private static java.util.List<String> exportTexts(JPopupMenu menu) {
        if(menu==null) return null;
        for(java.awt.Component c: menu.getComponents()) if(c instanceof JMenu && ((JMenu)c).getText().equals("Export")) return texts((JMenu)c);
        return null;
    }
    private static boolean hasMoreButton(java.awt.Container in) {
        for(java.awt.Component c: in.getComponents()){
            if(c instanceof JButton && "…".equals(((JButton)c).getText())) return true;
            if(c instanceof java.awt.Container && hasMoreButton((java.awt.Container)c)) return true;
        }
        return false;
    }
    /** The side column's tab for a page, or null. */
    private static JButton tab(java.awt.Container in, String card) {
        for(java.awt.Component c: in.getComponents()){
            if(c instanceof JButton && card.equals(((JButton)c).getClientProperty("launcher.card"))) return (JButton)c;
            if(c instanceof java.awt.Container){ JButton b = tab((java.awt.Container)c, card); if(b!=null) return b; }
        }
        return null;
    }
    private static void check(boolean condition, String label) {
        if(!condition) throw new AssertionError(label);
        System.out.println("ok: "+label);
    }
}
