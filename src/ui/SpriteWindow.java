import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTextField;
import javax.swing.JToggleButton;
import javax.swing.ListSelectionModel;

/**
 * Objects > Sprites… (SPRITE-GAMELOOP-SPEC-ja.md §6): the sprites of the card shown (its own and its background's) and the
 * stack's sprite templates. A sprite's properties are edited in place - a change applies at once (as the info windows do) -
 * and New, Delete, Script…, Make Template… and New from Template act on the lists. With "Move on Card" the sprites can be
 * dragged on the card (SpriteView takes the mouse on them whatever the tool). Each change is one undo step.
 */
final class SpriteWindow {
	private SpriteWindow(){}

	private static JDialog window;
	/** the sprites of the card, then its particle emitters (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4) */
	private static final DefaultListModel<OObject> sprites = new DefaultListModel<>();
	private static final DefaultListModel<OBehavior> templates = new DefaultListModel<>();
	private static JList<OObject> spriteList;
	private static JList<OBehavior> templateList;
	private static JLabel problem;
	/** Sprites are dragged on the card (SpriteView) */
	static volatile boolean moving;
	private static JToggleButton moveButton;

	/** The properties in the form, in order: the property and its label */
	private static final String[][] FIELDS = {{"name","Name"},{"loc","Location"},{"width","Width"},{"height","Height"},
		{"rotation","Rotation"},{"scale","Scale"},{"depth","Depth"},{"opacity","Opacity"},{"blendingMode","Blending Mode"},{"icon","Icon"},{"animation","Animation"},
		{"fill","Fill"},{"velocity","Velocity"},{"group","Group"},{"hitBox","Hit Box"},{"visible","Visible"},{"pickable","Pickable"},
		{"offscreen","Off Screen"},{"state","State"}};
	private static final JTextField[] inputs = new JTextField[FIELDS.length];

	static boolean isOpen(){ return window!=null && window.isShowing(); }

	static void openWindow(PCARD owner){
		if(window==null) build(owner);
		refresh();
		window.setVisible(true);
		window.toFront();
	}

	private static String t(String s){ return International.t(s); }
	/** The form's labels as the catalogs see them (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){
		International.t("Name"); International.t("Location"); International.t("Width"); International.t("Height");
		International.t("Rotation"); International.t("Scale"); International.t("Depth"); International.t("Opacity"); International.t("Blending Mode"); International.t("Icon");
		International.t("Animation"); International.t("Fill"); International.t("Velocity"); International.t("Group"); International.t("Hit Box");
		International.t("Visible"); International.t("Pickable"); International.t("Off Screen");
	}

	private static void build(PCARD owner){
		window = new JDialog(owner, International.t("Sprites"), false);
		window.setLayout(new BorderLayout());
		spriteList = new JList<>(sprites);
		spriteList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		spriteList.setCellRenderer((list, o, i, sel, focus) -> {
			boolean spawned = o instanceof OSprite sp ? sp.spawned : o instanceof OEmitter em && em.spawned;
			String text = o instanceof OEmitter em
				? "✦ " + (em.name.isEmpty() ? "emitter2D id " + em.id : em.name) + "  (" + International.t("particles") + ")"
				: (o.name.isEmpty() ? "sprite id " + o.id : o.name);
			JLabel l = new JLabel((o.parent instanceof OBackground ? "bkgnd " : "") + text + (spawned ? "  (" + International.t("spawned") + ")" : ""));
			l.setOpaque(true);
			l.setBackground(sel ? list.getSelectionBackground() : list.getBackground());
			l.setForeground(spawned ? Color.GRAY : sel ? list.getSelectionForeground() : list.getForeground());
			return l;
		});
		spriteList.addListSelectionListener(e -> {
			if(e.getValueIsAdjusting()) return;
			showSelected();
			// an emitter's row: its settings in the particle window
			if(spriteList.getSelectedValue() instanceof OEmitter em && !refreshing) ParticleWindow.open(em);
		});
		templateList = new JList<>(templates);
		templateList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		templateList.setCellRenderer((list, b, i, sel, focus) -> {
			JLabel l = new JLabel(b.name);
			l.setOpaque(true);
			l.setBackground(sel ? list.getSelectionBackground() : list.getBackground());
			l.setForeground(sel ? list.getSelectionForeground() : list.getForeground());
			return l;
		});

		JPanel left = new JPanel(new BorderLayout());
		left.add(new JLabel(International.t("Sprites of this card")), BorderLayout.NORTH);
		left.add(new JScrollPane(spriteList), BorderLayout.CENTER);
		JPanel spriteButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		spriteButtons.add(button(International.t("New"), SpriteWindow::newSprite));
		spriteButtons.add(button(International.t("Delete"), SpriteWindow::deleteSprite));
		spriteButtons.add(button(International.t("Script…"), () -> { OSprite s = selected(); if(s!=null) ScriptEditor.openScriptEditor(PCARD.pc, s); }));
		spriteButtons.add(button(International.t("Make Template…"), SpriteWindow::makeTemplate));
		spriteButtons.add(button(International.t("Particles…"), () -> ParticleWindow.open(spriteList.getSelectedValue() instanceof OEmitter em ? em : null)));
		JPanel templatesPane = new JPanel(new BorderLayout());
		templatesPane.add(new JLabel(International.t("Sprite templates (template2D)")), BorderLayout.NORTH);
		templatesPane.add(new JScrollPane(templateList), BorderLayout.CENTER);
		JPanel templateButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 2));
		templateButtons.add(button(International.t("New Sprite"), SpriteWindow::newFromTemplate));
		templateButtons.add(button(International.t("Script…"), () -> { OBehavior b = templateList.getSelectedValue(); if(b!=null) ScriptEditor.openScriptEditor(PCARD.pc, b); }));
		templateButtons.add(button(International.t("Delete"), SpriteWindow::deleteTemplate));
		templatesPane.add(templateButtons, BorderLayout.SOUTH);
		JPanel lists = new JPanel(new BorderLayout());
		JSplitPane split = new JSplitPane(JSplitPane.VERTICAL_SPLIT, left, templatesPane);
		split.setResizeWeight(0.65);
		lists.add(split, BorderLayout.CENTER);
		lists.add(spriteButtons, BorderLayout.NORTH);

		JPanel form = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(2, 4, 2, 4);
		for(int i=0; i<FIELDS.length; i++){
			final int k = i;
			c.gridx = 0; c.gridy = i; c.anchor = GridBagConstraints.EAST; c.fill = GridBagConstraints.NONE; c.weightx = 0;
			form.add(new JLabel(t(FIELDS[i][1])), c);
			JTextField f = new JTextField(14);
			f.addActionListener(e -> apply(k));
			f.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ apply(k); } });
			inputs[i] = f;
			c.gridx = 1; c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
			form.add(f, c);
		}
		problem = new JLabel(" ");
		problem.setForeground(new Color(180, 30, 30));
		c.gridx = 0; c.gridy = FIELDS.length; c.gridwidth = 2;
		form.add(problem, c);
		form.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 6));

		JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
		moveButton = new JToggleButton(International.t("Move on Card"));
		moveButton.addActionListener(e -> moving = moveButton.isSelected());
		bottom.add(moveButton);
		bottom.add(button(International.t("Close"), () -> window.setVisible(false)));
		window.addWindowListener(new java.awt.event.WindowAdapter(){
			@Override public void windowDeactivated(java.awt.event.WindowEvent e){}
			@Override public void windowClosed(java.awt.event.WindowEvent e){ moving = false; }
		});
		window.addComponentListener(new java.awt.event.ComponentAdapter(){
			@Override public void componentHidden(java.awt.event.ComponentEvent e){ moving = false; moveButton.setSelected(false); }
		});

		JSplitPane main = new JSplitPane(JSplitPane.HORIZONTAL_SPLIT, lists, new JScrollPane(form));
		main.setResizeWeight(0.4);
		window.add(main, BorderLayout.CENTER);
		window.add(bottom, BorderLayout.SOUTH);
		window.setPreferredSize(new Dimension(640, 520));
		window.pack();
		window.setLocationRelativeTo(owner);
	}

	private static JButton button(String label, Runnable action){
		JButton b = new JButton(label);
		b.addActionListener(e -> action.run());
		return b;
	}

	/** The lists brought up to date with the card shown (its sprites changed, another card) */
	private static boolean refreshing;
	static void refresh(){
		if(window==null) return;
		refreshing = true;
		try{ refreshNow(); }finally{ refreshing = false; }
	}
	private static void refreshNow(){
		OObject was = spriteList.getSelectedValue();
		OBehavior wasT = templateList.getSelectedValue();
		sprites.clear();
		templates.clear();
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		if(st!=null && st.curCard!=null) for(OSprite s : SpriteLayer.shown(st.curCard)) sprites.addElement(s);
		if(st!=null && st.curCard!=null) for(OEmitter e : Emitters.shown(st.curCard)) sprites.addElement(e);
		if(st!=null) for(OBehavior b : st.behaviors) if(b.isTemplate2D()) templates.addElement(b);
		if(was!=null && sprites.contains(was)) spriteList.setSelectedValue(was, true);
		else if(!sprites.isEmpty()) spriteList.setSelectedIndex(0);
		if(wasT!=null && templates.contains(wasT)) templateList.setSelectedValue(wasT, true);
		showSelected();
	}
	/** A sprite chosen elsewhere (dragged on the card): selected here */
	static void select(OObject s){
		if(window==null) return;
		if(!sprites.contains(s)) refresh();
		spriteList.setSelectedValue(s, true);
		showSelected();
	}

	private static OSprite selected(){ return spriteList!=null && spriteList.getSelectedValue() instanceof OSprite s ? s : null; }

	/** The sprite whose values the form shows: a field left by a click on another sprite is still this one's */
	private static OSprite shown;

	private static void showSelected(){
		//(a click on the list selects before the field typed in loses the focus: what was typed is applied first)
		if(shown!=null && shown!=selected() && !refreshing){
			for(int i=0; i<FIELDS.length; i++) if(inputs[i].isFocusOwner()) apply(i);
		}
		OSprite s = shown = selected();
		problem.setText(" ");
		for(int i=0; i<FIELDS.length; i++){
			inputs[i].setEnabled(s!=null);
			if(s==null){ inputs[i].setText(""); continue; }
			String p = FIELDS[i][0].toLowerCase(java.util.Locale.ROOT);
			String v = p.equals("name") ? s.name : p.equals("state") ? States.get(s, p) : s.property(p);
			if(p.equals("width") && s.w<0 || p.equals("height") && s.h<0) v = "";
			inputs[i].setText(v==null ? "" : v);
		}
	}

	/** A field changed: the sprite's property set to it (one undo step); an error shown under the form */
	private static void apply(int k){
		OSprite s = shown;
		if(s==null) return;
		String p = FIELDS[k][0].toLowerCase(java.util.Locale.ROOT);
		String v = inputs[k].getText();
		String now = p.equals("name") ? s.name : p.equals("state") ? States.get(s, p) : s.property(p);
		if((p.equals("width") && s.w<0 || p.equals("height") && s.h<0) && v.isEmpty()) return;
		if(v.equals(now)) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			if((p.equals("width") || p.equals("height")) && v.trim().isEmpty()){ if(p.equals("width")) s.w = -1; else s.h = -1; s.changed(); }
			else if(p.equals("state")) States.set(s, p, v.trim()); //(no enterState from an editor: STATE-MACHINE-SPEC-ja.md §8)
			else s.setProperty(p, v);
			problem.setText(" ");
		}
		catch(xTalkException e){ problem.setText(e.getMessage()); }
		finally{ AuthoringUndo.commit(before); }
		spriteList.repaint();
	}

	private static OCardBase destination(){
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		if(st==null || st.curCard==null) return null;
		return HZ.editBackground ? st.curCard.bg : st.curCard;
	}

	static void newSpriteFromMenu(){ newSprite(); }
	private static void newSprite(){
		OCardBase dest = destination();
		if(dest==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		OSprite s = SpriteLayer.create(dest, International.t("Sprite"));
		s.fill = 0xFF4080FF;
		s.changed();
		AuthoringUndo.commit(before);
		refresh();
		spriteList.setSelectedValue(s, true);
	}
	private static void deleteSprite(){
		OSprite s = selected();
		if(spriteList.getSelectedValue() instanceof OEmitter em){
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			Emitters.delete(em);
			AuthoringUndo.commit(before);
			refresh();
			return;
		}
		if(s==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		SpriteLayer.delete(s);
		AuthoringUndo.commit(before);
		refresh();
	}
	private static void makeTemplate(){
		OSprite s = selected();
		if(s==null || s.spawned) return;
		new GDialog(PCARD.pc, International.t("Name of the sprite template:"), s.name.isEmpty() ? International.t("Sprite") : s.name, PCARD.pc.intl.getDialogText("Cancel"), "OK", null);
		if(!"OK".equals(GDialog.clicked)) return;
		String name = GDialog.inputText==null ? "" : GDialog.inputText.trim();
		if(name.isEmpty()) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{ SpriteLayer.makeTemplate(name, s); }
		catch(xTalkException e){ new GDialog(PCARD.pc, e.getMessage(), null, "OK", null, null); }
		finally{ AuthoringUndo.commit(before); }
		refresh();
	}
	private static void newFromTemplate(){
		OBehavior t = templateList.getSelectedValue();
		OCardBase dest = destination();
		if(t==null || dest==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			OSprite s = SpriteLayer.createFrom(dest, t.name, t);
			OStack st = dest.stack;
			s.x = st.width/2.0; s.y = st.height/2.0; s.changed();
			refresh();
			spriteList.setSelectedValue(s, true);
		}
		catch(xTalkException e){ new GDialog(PCARD.pc, e.getMessage(), null, "OK", null, null); }
		finally{ AuthoringUndo.commit(before); }
	}
	private static void deleteTemplate(){
		OBehavior t = templateList.getSelectedValue();
		if(t==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{ t.delete(); }
		catch(xTalkException e){ new GDialog(PCARD.pc, e.getMessage(), null, "OK", null, null); }
		finally{ AuthoringUndo.commit(before); }
		refresh();
	}

	// ================================================================== pictures dropped on the card (§6)

	/**
	 * Picture files (PNG, JPEG, GIF, BMP) dropped on the card window while this window is open: each becomes a stack icon and a
	 * sprite of it where it was dropped (one undo step). False when the window is closed or none of the files is a picture.
	 */
	static boolean dropPictures(java.util.List<java.io.File> files, java.awt.Point at){
		if(!isOpen()) return false;
		OCardBase dest = destination();
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		if(dest==null || st==null || st.rsrc==null) return false;
		java.util.List<java.awt.image.BufferedImage> pictures = new java.util.ArrayList<>();
		java.util.List<String> names = new java.util.ArrayList<>();
		for(java.io.File f : files){
			String n = f.getName().toLowerCase(java.util.Locale.ROOT);
			if(!(n.endsWith(".png") || n.endsWith(".jpg") || n.endsWith(".jpeg") || n.endsWith(".gif") || n.endsWith(".bmp"))) continue;
			try{ java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(f); if(img!=null){ pictures.add(img); names.add(f.getName().replaceFirst("\\.[^.]+$", "")); } }
			catch(java.io.IOException e){ /* (not a picture after all) */ }
		}
		if(pictures.isEmpty()) return false;
		java.awt.Point p = javax.swing.SwingUtilities.convertPoint(PCARD.pc, at, PCARD.pc.mainPane);
		double scale = Host.get().scale();
		double x = p.x/scale, y = p.y/scale;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		OSprite last = null;
		try{
			for(int i=0; i<pictures.size(); i++){
				int id = MediaImport.addIcon(st.rsrc, names.get(i), pictures.get(i), 30000);
				SpriteLayer.forget(st);
				OSprite s = SpriteLayer.create(dest, names.get(i));
				s.icon = Integer.toString(id);
				s.x = Math.round(x + 16*i); s.y = Math.round(y + 16*i);
				s.changed();
				last = s;
			}
		}
		catch(java.io.IOException e){ new GDialog(PCARD.pc, e.getMessage(), null, "OK", null, null); }
		finally{ AuthoringUndo.commit(before); }
		refresh();
		if(last!=null) select(last);
		return true;
	}

	// ================================================================== Objects > Make Sprite / Make Part (§3.6)

	/**
	 * The selected button (with an icon) or shape made a sprite: the same place, size and script; a button's icon, a shape's
	 * picture (texture) or its fill colour. The part goes. One undo step.
	 */
	static void makeSprite(OObject part){
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		if(st==null || !(part instanceof OButton || part instanceof OShape) || !(part.parent instanceof OCardBase owner)) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		try{
			OSprite s = SpriteLayer.create(owner, part.name);
			s.x = part.left + part.width/2.0; s.y = part.top + part.height/2.0; s.w = part.width; s.h = part.height;
			if(part instanceof OButton b && b.icon!=0) s.icon = Integer.toString(b.icon);
			else if(part instanceof OShape sh && sh.texturePng!=null){
				java.awt.image.BufferedImage img = javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(sh.texturePng));
				if(img!=null) s.icon = Integer.toString(MediaImport.addIcon(st.rsrc, part.name.isEmpty() ? "sprite" : part.name, img, 30000));
				SpriteLayer.forget(st);
			}
			else if(part instanceof OShape sh && sh.fillColor!=null) s.fill = 0xFF000000 | (sh.fillColor.getRGB() & 0xFFFFFF);
			else s.fill = 0xFF808080;
			if(part instanceof OShape sh) s.rotation = sh.rotation;
			if(part.scriptList!=null) s.setScript(String.join("\n", part.scriptList));
			s.changed();
			removePart(owner, part);
		}
		catch(java.io.IOException e){ new GDialog(PCARD.pc, e.getMessage(), null, "OK", null, null); }
		finally{ AuthoringUndo.commit(before); }
		OCard.reloadCurrentCard();
		refresh();
	}
	/** The selected sprite made a part: a transparent button with its icon, else a shape filled with its colour; same place,
	 *  size and script. The sprite goes. One undo step. */
	static void makePart(){
		OSprite s = selected();
		if(s==null || s.spawned || s.owner()==null) return;
		OCardBase owner = s.owner();
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		int l = (int)Math.round(s.x - s.width()/2), tp = (int)Math.round(s.y - s.height()/2), w = (int)Math.round(s.width()), h = (int)Math.round(s.height());
		OStack st = owner.stack;
		int iconId = 0;
		if(!s.icon.isEmpty()){
			try{ iconId = Integer.parseInt(s.icon.trim()); }catch(NumberFormatException e){ iconId = st.rsrc==null ? 0 : st.rsrc.getRsrcIdAll(s.icon, "ICON"); }
		}
		OObject part;
		if(iconId!=0){
			OButton b = new OButton(owner, owner.newPartId());
			b.name = s.name; b.style = 1; b.showName = false; b.icon = iconId;
			b.left = l; b.top = tp; b.width = w; b.height = h;
			owner.partsList.add(b); owner.btnList.add(b);
			part = b;
		}else{
			OShape sh = OShape.create(owner, owner.newPartId(), "rectangle");
			sh.name = s.name; sh.left = l; sh.top = tp; sh.width = w; sh.height = h;
			if(s.fill!=0) sh.fillColor = new Color(s.fill & 0xFFFFFF);
			sh.rotation = (float)s.rotation;
			owner.addShapeOnTop(sh);
			part = sh;
		}
		part.setScript(String.join("\n", s.scriptList));
		owner.changed = true;
		SpriteLayer.delete(s);
		AuthoringUndo.commit(before);
		OCard.reloadCurrentCard();
		refresh();
	}
	private static void removePart(OCardBase owner, OObject part){
		if(part instanceof OShape sh) owner.shapeList.remove(sh);
		else { owner.partsList.remove(part); owner.btnList.remove(part); }
		owner.changed = true;
	}
}
