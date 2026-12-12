import java.awt.Color;
import java.awt.Component;
import java.awt.KeyboardFocusManager;
import java.awt.Toolkit;
import java.util.function.Consumer;

import javax.swing.JCheckBoxMenuItem;
import javax.swing.JMenu;
import javax.swing.JMenuBar;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.event.MenuEvent;
import javax.swing.event.MenuListener;

/**
 * HyperCard's Font and Style menus for the text being edited in a field: the font, size and style of the selected
 * characters, and HyperZebra's own text colour of them. Like the Help menu (GMenu.balloonHelpMenu) they live only in the
 * bar on the screen: the menus scripts see (the menus, menu numbers, doMenu "Bold", "Style") keep HyperCard's stand-ins
 * in TTalk, which have no place in the bar. A stack that deletes menu "Font" or "Style", or makes its own of that name,
 * has no menu of HyperZebra's there.
 */
class FieldTextMenus {
	private static final String[] STYLES = {"Plain","Bold","Italic","Underline","Outline","Shadow","Condense","Extend","Group"};
	private static final int[] SIZES = {9,10,12,14,18,24};

	/** Puts the menus into the bar on the screen (bar), after the menus of the browse tool's model bar (model). */
	static void addTo(JMenuBar bar, JMenuBar model){
		if(PCARD.pc==null || PCARD.pc.menu==null || model!=PCARD.pc.menu.mb) return; //not with a paint tool's menus
		boolean hasFont = TTalk.fontMenuDeleted, hasStyle = TTalk.styleMenuDeleted;
		for(int i=0; i<model.getComponentCount(); i++){
			if(!(model.getComponent(i) instanceof JMenu)) continue;
			JMenu m = (JMenu)model.getComponent(i);
			String n = java.text.Normalizer.normalize(PCARD.pc.intl!=null ? PCARD.pc.intl.getEngText(m.getText()) : m.getText(),
				java.text.Normalizer.Form.NFKC).trim();
			if(n.equalsIgnoreCase("Font") || n.equals("フォント")) hasFont = true;
			if(n.equalsIgnoreCase("Style") || n.equals("スタイル")) hasStyle = true;
		}
		if(!hasFont) bar.add(fontMenu());
		if(!hasStyle) bar.add(styleMenu());
	}

	private static String text(String english){
		return PCARD.pc.intl==null ? english : PCARD.pc.intl.getText(english);
	}

	/** The selection the menus act on: the field being typed into and its selected characters. */
	private static final class Target {
		final MyTextArea area;
		final OField field;
		final int start, end;
		Target(MyTextArea area){
			this.area = area;
			field = area.fldData;
			int length = area.getText().length();
			start = Math.max(0, Math.min(area.getSelectionStart(), length));
			end = Math.max(start, Math.min(area.getSelectionEnd(), length));
		}
	}
	/** The card's field with the keyboard focus (also while a menu is open), with characters selected; null when none */
	private static Target target(){
		Component c = KeyboardFocusManager.getCurrentKeyboardFocusManager().getPermanentFocusOwner();
		if(!(c instanceof MyTextArea)) return null;
		MyTextArea area = (MyTextArea)c;
		if(area.fldData==null || area.fldData.card==null || !area.isEditable() || !area.isShowing()) return null;
		if(PCARD.pc.stack==null || area.fldData.card.stack!=PCARD.pc.stack) return null;
		Target t = new Target(area);
		return t.end>t.start ? t : null;
	}

	/** The style of every selected character, or null when there is none (for the check marks) */
	private static java.util.List<OField.TextStyleSpec> specs(Target t){
		if(t==null) return null;
		java.util.ArrayList<OField.TextStyleSpec> list = new java.util.ArrayList<OField.TextStyleSpec>();
		for(int pos=t.start; pos<t.end; pos++) list.add(t.field.textStyleAt(pos));
		return list;
	}

	/** Changes each selected run with change; the selection stays */
	private static void restyle(Target t, Consumer<OField.TextStyleSpec> change){
		if(t==null){ Toolkit.getDefaultToolkit().beep(); return; }
		t.field.restyleText(t.start, t.end, change);
		t.area.repaint();
	}

	/** HyperCard's Font menu, ordered for a host with hundreds of families (FontMenuOrder): the font of the selection when
	 *  it is not listed above, the recent fonts, the usual ones, then every family in "All Fonts" by first letter */
	private static JMenu fontMenu(){
		JMenu menu = new JMenu(text("Font"));
		java.util.List<JCheckBoxMenuItem> allItems = new java.util.ArrayList<JCheckBoxMenuItem>();
		JMenu[] allMenu = new JMenu[1];
		menu.addMenuListener(new MenuListener(){
			public void menuSelected(MenuEvent e){
				java.util.List<String> families = new java.util.ArrayList<String>();
				JMenu source = SwingMenus.unwrap(TTalk.fontMenu());
				for(int i=0; i<source.getItemCount(); i++){
					JMenuItem item = source.getItem(i);
					if(item!=null) families.add(item.getText());
				}
				//every family is put in at the first opening (several hundred items on a Mac: not at every rebuild of the bar)
				if(allMenu[0]==null){
					allMenu[0] = new JMenu(International.t("All Fonts"));
					String other = International.t("Other Scripts");
					java.util.Map<String,java.util.List<String>> groups = families.size()<=FontMenuOrder.FLAT_LIMIT
						? java.util.Collections.singletonMap("", families) : FontMenuOrder.groups(families, other);
					for(java.util.Map.Entry<String,java.util.List<String>> g : groups.entrySet()){
						JMenu into = allMenu[0];
						if(!g.getKey().isEmpty()){ into = new JMenu(g.getKey()); allMenu[0].add(into); }
						for(String family : g.getValue()){
							JCheckBoxMenuItem item = item(family);
							allItems.add(item);
							into.add(item);
						}
					}
				}
				Target t = target();
				java.util.List<OField.TextStyleSpec> specs = specs(t);
				String common = null;
				if(specs!=null){
					for(OField.TextStyleSpec s : specs){
						if(common==null) common = s.font;
						else if(!common.equalsIgnoreCase(s.font)){ common = null; break; }
					}
				}
				//the top is made again at each opening: the recent fonts change with each choice
				menu.removeAll();
				java.util.List<java.util.List<String>> sections = FontMenuOrder.topSections(families, International.uses("ja"));
				boolean listed = false;
				if(common!=null) for(java.util.List<String> sec : sections) listed |= FontMenuOrder.containsIgnoreCase(sec, common);
				if(common!=null && !listed && !common.isEmpty()){
					java.util.List<String> current = new java.util.ArrayList<String>();
					current.add(FontMenuOrder.find(families, common)!=null ? FontMenuOrder.find(families, common) : common);
					sections.add(0, current);
				}
				java.util.List<JMenuItem> topItems = new java.util.ArrayList<JMenuItem>();
				for(java.util.List<String> sec : sections){
					if(menu.getItemCount()>0) menu.addSeparator();
					for(String family : sec){ JCheckBoxMenuItem item = item(family); topItems.add(item); menu.add(item); }
				}
				if(menu.getItemCount()>0) menu.addSeparator();
				menu.add(allMenu[0]);
				java.util.List<JMenuItem> every = new java.util.ArrayList<JMenuItem>(topItems);
				every.addAll(allItems);
				for(JMenuItem item : every){
					boolean check = common!=null && common.equalsIgnoreCase(item.getText());
					if(item.isSelected()!=check) item.setSelected(check);
					if(item.isEnabled()!=(t!=null)) item.setEnabled(t!=null);
				}
			}
			public void menuDeselected(MenuEvent e){}
			public void menuCanceled(MenuEvent e){}
		});
		return menu;
	}

	/** An item that gives the selected characters family (and makes it a recent font) */
	private static JCheckBoxMenuItem item(String family){
		JCheckBoxMenuItem item = new JCheckBoxMenuItem(family);
		item.addActionListener(ev -> {
			Target t = target();
			restyle(t, spec -> spec.font = family);
			if(t!=null) FontMenuOrder.used(family);
			item.setSelected(t!=null);
		});
		return item;
	}

	private static JMenu styleMenu(){
		JMenu menu = new JMenu(text("Style"));
		java.util.ArrayList<JCheckBoxMenuItem> styleItems = new java.util.ArrayList<JCheckBoxMenuItem>();
		for(int k=0; k<STYLES.length; k++){
			final int bit = k==0 ? 0 : 1<<(k-1);
			JCheckBoxMenuItem item = new JCheckBoxMenuItem(text(STYLES[k]));
			item.addActionListener(e -> {
				Target t = target();
				if(bit==0){ restyle(t, spec -> spec.style = 0); return; }
				//as HyperCard: the style comes off when every selected character has it, else every one gets it
				java.util.List<OField.TextStyleSpec> specs = specs(t);
				boolean all = specs!=null && specs.stream().allMatch(s -> (s.style&bit)!=0);
				restyle(t, spec -> spec.style = all ? spec.style&~bit : spec.style|bit);
			});
			styleItems.add(item);
			menu.add(item);
		}
		menu.addSeparator();
		java.util.ArrayList<JCheckBoxMenuItem> sizeItems = new java.util.ArrayList<JCheckBoxMenuItem>();
		for(int size : SIZES){
			JCheckBoxMenuItem item = new JCheckBoxMenuItem(Integer.toString(size));
			item.addActionListener(e -> restyle(target(), spec -> spec.size = size));
			sizeItems.add(item);
			menu.add(item);
		}
		JCheckBoxMenuItem other = new JCheckBoxMenuItem(text("Other…"));
		other.addActionListener(e -> {
			Target t = target();
			if(t==null){ Toolkit.getDefaultToolkit().beep(); return; }
			Object answer = JOptionPane.showInputDialog(PCARD.pc, International.t("Text size:"), text("Style"),
				JOptionPane.PLAIN_MESSAGE, null, null, Integer.toString(t.field.textStyleAt(t.start).size));
			if(answer==null) return;
			int size;
			try{ size = Integer.parseInt(answer.toString().trim()); }catch(NumberFormatException ex){ Toolkit.getDefaultToolkit().beep(); return; }
			if(size<1 || size>127){ Toolkit.getDefaultToolkit().beep(); return; }
			restyle(t, spec -> spec.size = size);
			t.area.requestFocusInWindow();
		});
		menu.add(other);
		menu.addSeparator();
		JMenuItem color = new JMenuItem(text("Text Color…"));
		color.addActionListener(e -> {
			Target t = target();
			if(t==null){ Toolkit.getDefaultToolkit().beep(); return; }
			int now = t.field.textStyleAt(t.start).color;
			Color before = now!=-1 ? new Color(now) : t.field.color!=null ? t.field.color : Color.BLACK;
			Color chosen = GColorDialog.getColor(PCARD.pc, before, false);
			if(chosen!=null && !chosen.equals(before)) restyle(t, spec -> spec.color = chosen.getRGB()&0xFFFFFF);
			t.area.requestFocusInWindow();
		});
		menu.add(color);
		//a ruby over the selected characters (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §6.3): its reading, empty to take it off
		JMenuItem ruby = new JMenuItem(International.t("Ruby…"));
		ruby.addActionListener(e -> {
			Target t = target();
			if(t==null){ Toolkit.getDefaultToolkit().beep(); return; }
			String now = Ruby.over(t.field.rubiesNow(), t.start, t.end);
			Object answer = JOptionPane.showInputDialog(PCARD.pc, International.t("Reading (empty: no ruby):"), International.t("Ruby"),
				JOptionPane.PLAIN_MESSAGE, null, null, "mixed".equals(now) ? "" : now);
			if(answer==null) return;
			try{ t.field.setRuby(t.start, t.end, answer.toString().replace("\r", "").replace("\n", "").trim()); }
			catch(IllegalArgumentException ex){
				JOptionPane.showMessageDialog(PCARD.pc, International.t("A ruby cannot go over a line break"), International.t("Ruby"), JOptionPane.WARNING_MESSAGE);
			}
			t.area.repaint();
			t.area.requestFocusInWindow();
		});
		menu.add(ruby);
		menu.addMenuListener(new MenuListener(){
			public void menuSelected(MenuEvent e){
				Target t = target();
				java.util.List<OField.TextStyleSpec> specs = specs(t);
				for(int k=0; k<styleItems.size(); k++){
					final int bit = k==0 ? 0 : 1<<(k-1);
					boolean check = specs!=null && (bit==0 ? specs.stream().allMatch(s -> s.style==0) : specs.stream().allMatch(s -> (s.style&bit)!=0));
					styleItems.get(k).setSelected(check);
					styleItems.get(k).setEnabled(t!=null);
				}
				int size = -1;
				if(specs!=null) for(OField.TextStyleSpec s : specs){ if(size==-1) size = s.size; else if(size!=s.size){ size = -2; break; } }
				boolean listed = false;
				for(int k=0; k<sizeItems.size(); k++){
					boolean check = size==SIZES[k];
					listed |= check;
					sizeItems.get(k).setSelected(check);
					sizeItems.get(k).setEnabled(t!=null);
				}
				//as HyperCard: Other… is checked for a size the menu does not list, and says it
				other.setSelected(size>0 && !listed);
				other.setText(size>0 && !listed ? text("Other…").replace("…", "")+" ("+size+")…" : text("Other…"));
				other.setEnabled(t!=null);
				color.setEnabled(t!=null);
				ruby.setEnabled(t!=null);
				ruby.setVisible(TTalk.spritesOn()); //(HyperZebra's stacks only: a HyperCard stack has no rubies)
			}
			public void menuDeselected(MenuEvent e){}
			public void menuCanceled(MenuEvent e){}
		});
		return menu;
	}
}
