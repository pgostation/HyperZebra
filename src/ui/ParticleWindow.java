import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridBagConstraints;
import java.awt.GridBagLayout;
import java.awt.Insets;
import java.awt.image.BufferedImage;
import javax.swing.BorderFactory;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JDialog;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.Timer;

/**
 * The particle window (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §4.4), from the Sprites window (an emitter's row, or Particles…) or
 * the info window's part list: the presets, every setting of an emitter (a slider for each number, two for a range or a start
 * and an end), a preview that sends particles out over and over in the window, and Place on Card. It edits an emitter of the
 * card in place (each change one undo step, drawn on the card at once), or, opened without one, a draft that Place on Card
 * puts on the card (as an emitter2D in the middle of the card, or the background's while it is edited).
 */
final class ParticleWindow {
	private ParticleWindow(){}

	private static JDialog window;
	/** the emitter of the card edited, or null: the draft */
	private static OEmitter target;
	private static OEmitter draft;
	/** the preview's own emitter (its settings follow the one edited, it sends particles out in the window) */
	private static OEmitter preview;
	private static JList<String> presets;
	private static JLabel title, problem;
	private static JButton place;
	private static Timer timer;
	private static long last;
	private static boolean filling;

	/** A row of the form: the property, its label, its kind (1: a number, 2: two, text, choice, color, bool), and for the
	 *  numbers the slider's range and how many steps a unit */
	private record Row(String prop, String label, String kind, double min, double max, double scale, String[] choices) {}
	private static final Row[] ROWS = {
		new Row("emitRate", "Emit rate", "1", 0, 1000, 1, null),
		new Row("duration", "Duration", "1", 0, 10, 100, null),
		new Row("cycle", "Repeat every", "1", 0, 10, 100, null),
		new Row("warmUp", "Warm up", "1", 0, 10, 100, null),
		new Row("lifetime", "Lifetime", "2", 0.05, 10, 100, null),
		new Row("speed", "Speed", "2", 0, 1000, 1, null),
		new Row("direction", "Direction", "1", 0, 360, 1, null),
		new Row("spread", "Spread", "1", 0, 360, 1, null),
		new Row("gravity", "Gravity", "2", -1000, 1000, 1, null),
		new Row("drag", "Drag", "1", 0, 1, 100, null),
		new Row("size", "Size", "2", 0, 100, 1, null),
		new Row("opacity", "Opacity", "2", 0, 100, 1, null),
		new Row("spin", "Spin", "2", -720, 720, 1, null),
		new Row("angle", "Angle", "2", -360, 360, 1, null),
		new Row("color", "Color", "color", 0, 0, 0, null),
		new Row("particle", "Particle", "choice", 0, 0, 0, new String[]{"circle", "square", "spark", "star"}),
		new Row("tint", "Color the picture", "bool", 0, 0, 0, null),
		new Row("blend", "Blend", "choice", 0, 0, 0, new String[]{"normal", "add"}),
		new Row("emitShape", "Emit shape", "text", 0, 0, 0, null),
		new Row("space", "Space", "choice", 0, 0, 0, new String[]{"stage", "local"}),
		new Row("maxParticles", "Max particles", "1", 1, 20000, 1, null),
		new Row("deleteWhenDone", "Delete when done", "bool", 0, 0, 0, null),
		new Row("attachTo", "Attach to", "text", 0, 0, 0, null),
		new Row("offset", "Offset", "text", 0, 0, 0, null),
	};
	private static final JComponent[][] CONTROLS = new JComponent[ROWS.length][];

	/** The labels as the catalogs see them (tools/i18n finds International.t calls): never called */
	@SuppressWarnings("unused")
	private static void labelsForCatalogs(){
		International.t("Emit rate"); International.t("Duration"); International.t("Lifetime"); International.t("Speed"); International.t("Direction");
		International.t("Spread"); International.t("Gravity"); International.t("Drag"); International.t("Size"); International.t("Opacity");
		International.t("Spin"); International.t("Color"); International.t("Particle"); International.t("Blend"); International.t("Emit shape");
		International.t("Space"); International.t("Max particles"); International.t("Delete when done"); International.t("Attach to"); International.t("Offset");
		International.t("Angle"); International.t("Color the picture"); International.t("Repeat every"); International.t("Warm up");
	}

	static boolean isOpen(){ return window!=null && window.isShowing(); }

	/** Opens the window on an emitter of the card (null: on the draft, to place a new one) */
	static void open(OEmitter e){
		if(window==null) build();
		else if(window.isShowing()) applyTyped(); //(a number typed belongs to the emitter shown until now)
		target = e;
		if(e==null && draft==null) draft = draftNow();
		preview = (e==null ? draft : e).copy(null, 0);
		preview.x = 0; preview.y = 0; preview.attachTo = "";
		fill();
		window.setVisible(true);
		window.toFront();
		if(!timer.isRunning()){ last = System.nanoTime(); timer.start(); }
	}
	private static OEmitter edited(){ return target!=null ? target : draft; }

	/** The emitter edited was deleted (or its card is no longer shown): the window goes back to the draft, so nothing is set on
	 *  an emitter that is gone. True when it did. */
	private static boolean followCard(){
		if(target==null) return false;
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		OCard cd = st==null ? null : st.curCard;
		if(cd==null || cd.emitters.contains(target) || cd.bg!=null && cd.bg.emitters.contains(target)) return false;
		target = null;
		if(draft==null) draft = draftNow();
		preview = draft.copy(null, 0);
		preview.x = 0; preview.y = 0; preview.attachTo = "";
		fill();
		return true;
	}
	private static OEmitter draftNow(){
		OEmitter d = new OEmitter(null, 0);
		try{ d.applyPreset("fire"); }catch(xTalkException x){ }
		return d;
	}

	private static void build(){
		window = new JDialog(PCARD.pc, International.t("Particles"), false);
		window.setLayout(new BorderLayout());
		DefaultListModel<String> names = new DefaultListModel<>();
		for(String n : OEmitter.PRESETS.keySet()) names.addElement(n);
		presets = new JList<>(names);
		presets.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		presets.addListSelectionListener(e -> { if(!e.getValueIsAdjusting() && !filling && presets.getSelectedValue()!=null) set("preset", presets.getSelectedValue()); });
		JPanel left = new JPanel(new BorderLayout(0, 4));
		left.add(new JLabel(International.t("Presets")), BorderLayout.NORTH);
		left.add(new JScrollPane(presets), BorderLayout.CENTER);
		left.setPreferredSize(new Dimension(120, 300));
		left.setBorder(BorderFactory.createEmptyBorder(6, 6, 6, 0));

		JPanel form = new JPanel(new GridBagLayout());
		GridBagConstraints c = new GridBagConstraints();
		c.insets = new Insets(1, 4, 1, 4);
		for(int i=0; i<ROWS.length; i++){
			Row r = ROWS[i];
			final int k = i;
			c.gridx = 0; c.gridy = i; c.anchor = GridBagConstraints.EAST; c.fill = GridBagConstraints.NONE; c.weightx = 0;
			form.add(new JLabel(International.t(r.label)), c);
			JPanel cell = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 0));
			switch(r.kind){
				case "1", "2" -> {
					int n = r.kind.equals("1") ? 1 : 2;
					JComponent[] parts = new JComponent[n * 2];
					for(int j=0; j<n; j++){
						JSlider s = new JSlider((int)Math.round(r.min * r.scale), (int)Math.round(r.max * r.scale));
						s.setPreferredSize(new Dimension(n==1 ? 180 : 80, s.getPreferredSize().height));
						JTextField f = new JTextField(4);
						final int which = j;
						s.addChangeListener(e -> { if(!filling){ fromSlider(k, which); } });
						f.addActionListener(e -> fromFields(k));
						f.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ if(typed(f)) fromFields(k); } });
						parts[j * 2] = s; parts[j * 2 + 1] = f;
						cell.add(s); cell.add(f);
					}
					CONTROLS[i] = parts;
				}
				case "color" -> {
					JButton a = new JButton(), b = new JButton();
					for(JButton btn : new JButton[]{a, b}){
						btn.setPreferredSize(new Dimension(44, 20));
						btn.setOpaque(true);
						btn.setBorderPainted(true);
					}
					a.addActionListener(e -> chooseColor(k, 0));
					b.addActionListener(e -> chooseColor(k, 1));
					a.setToolTipText(International.t("Start")); b.setToolTipText(International.t("End"));
					cell.add(a); cell.add(new JLabel("→")); cell.add(b);
					CONTROLS[i] = new JComponent[]{a, b};
				}
				case "choice" -> {
					JComboBox<String> box = new JComboBox<>(r.choices);
					box.setEditable(r.prop.equals("particle")); // (a picture of the stack by name or id, too)
					box.addActionListener(e -> { if(!filling) set(r.prop, String.valueOf(box.getSelectedItem())); });
					cell.add(box);
					CONTROLS[i] = new JComponent[]{box};
				}
				case "bool" -> {
					JCheckBox box = new JCheckBox();
					box.addActionListener(e -> { if(!filling) set(r.prop, Boolean.toString(box.isSelected())); });
					cell.add(box);
					CONTROLS[i] = new JComponent[]{box};
				}
				default -> {
					JTextField f = new JTextField(16);
					f.addActionListener(e -> set(r.prop, f.getText()));
					f.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ if(typed(f)) set(r.prop, f.getText()); } });
					cell.add(f);
					CONTROLS[i] = new JComponent[]{f};
				}
			}
			c.gridx = 1; c.anchor = GridBagConstraints.WEST; c.fill = GridBagConstraints.HORIZONTAL; c.weightx = 1;
			form.add(cell, c);
		}
		problem = new JLabel(" ");
		problem.setForeground(new Color(180, 30, 30));
		c.gridx = 0; c.gridy = ROWS.length; c.gridwidth = 2;
		form.add(problem, c);

		JPanel right = new JPanel(new BorderLayout(0, 4));
		title = new JLabel(" ");
		right.add(title, BorderLayout.NORTH);
		JComponent view = new JComponent(){
			private static final long serialVersionUID = 1L;
			private BufferedImage shown;
			@Override protected void paintComponent(Graphics g0){
				Graphics2D g = (Graphics2D) g0;
				g.setColor(new Color(24, 26, 32));
				g.fillRect(0, 0, getWidth(), getHeight());
				if(preview==null || getWidth()<2 || getHeight()<2) return;
				HzImage img = Emitters.previewImage(preview, getWidth(), getHeight());
				if(shown==null || shown.getWidth()!=img.width || shown.getHeight()!=img.height) shown = new BufferedImage(img.width, img.height, BufferedImage.TYPE_INT_ARGB);
				shown.setRGB(0, 0, img.width, img.height, img.argb, 0, img.width);
				g.drawImage(shown, 0, 0, null);
			}
		};
		view.setPreferredSize(new Dimension(260, 220));
		view.setToolTipText(International.t("The particles as they come out (the emitter in the middle)"));
		right.add(view, BorderLayout.CENTER);
		right.setBorder(BorderFactory.createEmptyBorder(6, 0, 6, 6));
		timer = new Timer(16, e -> {
			if(!window.isShowing()){ ((Timer) e.getSource()).stop(); return; }
			followCard();
			long now = System.nanoTime();
			double dt = Math.min(0.05, (now - last) / 1e9);
			last = now;
			if(preview!=null) Emitters.previewStep(preview, dt);
			view.repaint();
		});

		JPanel center = new JPanel(new BorderLayout());
		JScrollPane scroll = new JScrollPane(form, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		center.add(scroll, BorderLayout.CENTER);
		JPanel bottom = new JPanel(new FlowLayout(FlowLayout.RIGHT, 6, 4));
		place = new JButton(International.t("Place on Card"));
		place.addActionListener(e -> placeOnCard());
		bottom.add(place);
		JButton close = new JButton(International.t("Close"));
		close.addActionListener(e -> window.setVisible(false));
		bottom.add(close);
		window.add(left, BorderLayout.WEST);
		window.add(center, BorderLayout.CENTER);
		window.add(right, BorderLayout.EAST);
		window.add(bottom, BorderLayout.SOUTH);
		window.setPreferredSize(new Dimension(900, 560));
		window.pack();
		window.setLocationRelativeTo(PCARD.pc);
	}

	/** A colour button's face: the colour in a small framed square (Aqua buttons do not paint a background) */
	private static javax.swing.Icon swatch(int rgb){
		return new javax.swing.Icon(){
			@Override public void paintIcon(java.awt.Component c, Graphics g, int x, int y){
				g.setColor(new Color(rgb)); g.fillRect(x, y, 28, 12);
				g.setColor(Color.GRAY); g.drawRect(x, y, 27, 11);
			}
			@Override public int getIconWidth(){ return 28; }
			@Override public int getIconHeight(){ return 12; }
		};
	}

	/** What each field was filled with: what differs was typed */
	private static final java.util.Map<JTextField, String> FILLED = new java.util.HashMap<>();
	private static void show(JTextField f, String text){
		if(!f.getText().equals(text)) f.setText(text);
		FILLED.put(f, text);
	}
	private static boolean typed(JTextField f){ return !f.getText().equals(FILLED.get(f)); }
	private static void applyTyped(){
		for(int k=0; k<ROWS.length; k++) for(JComponent c : CONTROLS[k]) if(c instanceof JTextField f && typed(f)){
			if(CONTROLS[k].length > 1) fromFields(k); else set(ROWS[k].prop, f.getText());
			break;
		}
	}

	/** The controls show the emitter edited */
	private static void fill(){
		OEmitter e = edited();
		filling = true;
		try{
			title.setText(target==null ? International.t("New emitter (Place on Card puts it on the card)") : target.getShortName());
			place.setVisible(target==null);
			presets.setSelectedValue(e.preset.isEmpty() ? null : e.preset, true);
			if(e.preset.isEmpty()) presets.clearSelection();
			for(int i=0; i<ROWS.length; i++){
				Row r = ROWS[i];
				String v = e.property(r.prop.toLowerCase(java.util.Locale.ROOT));
				JComponent[] cs = CONTROLS[i];
				switch(r.kind){
					case "1", "2" -> {
						String[] it = v.split(",");
						int n = cs.length / 2;
						for(int j=0; j<n; j++){
							// (size and opacity may go through values between: the sliders are the start and the end)
							String one = it[j == n - 1 ? it.length - 1 : Math.min(j, it.length - 1)].trim();
							double d;
							try{ d = Double.parseDouble(one); }catch(NumberFormatException x){ d = 0; }
							((JSlider) cs[j * 2]).setValue((int)Math.round(Math.max(r.min, Math.min(r.max, d)) * r.scale));
							show((JTextField) cs[j * 2 + 1], one);
						}
					}
					case "color" -> { ((JButton) cs[0]).setIcon(swatch(e.colorStart)); ((JButton) cs[1]).setIcon(swatch(e.colorEnd)); }
					case "choice" -> ((JComboBox<?>) cs[0]).setSelectedItem(v);
					case "bool" -> ((JCheckBox) cs[0]).setSelected(v.equals("true"));
					default -> show((JTextField) cs[0], v);
				}
			}
			problem.setText(" ");
		} finally { filling = false; }
	}

	/** One slider of a row moved: its number, the other one of the row as it is written (it may be finer than its slider, or past its end) */
	private static void fromSlider(int k, int which){
		Row r = ROWS[k];
		JComponent[] cs = CONTROLS[k];
		JSlider s = (JSlider) cs[which * 2];
		show((JTextField) cs[which * 2 + 1], OSprite.num(Math.round(s.getValue() / r.scale * 1000) / 1000.0));
		StringBuilder b = new StringBuilder();
		for(int j=0; j<cs.length / 2; j++){ if(j > 0) b.append(','); b.append(((JTextField) cs[j * 2 + 1]).getText().trim()); }
		String v = edited().keepMiddle(r.prop, b.toString());
		if(s.getValueIsAdjusting()) setPreviewOnly(r.prop, v); // (while dragging: the preview; the emitter at the end)
		else set(r.prop, v);
	}
	private static void fromFields(int k){
		Row r = ROWS[k];
		JComponent[] cs = CONTROLS[k];
		StringBuilder b = new StringBuilder();
		for(int j=0; j<cs.length / 2; j++){ if(j > 0) b.append(','); b.append(((JTextField) cs[j * 2 + 1]).getText().trim()); }
		String v = edited().keepMiddle(r.prop, b.toString());
		if(v.equals(edited().property(r.prop.toLowerCase(java.util.Locale.ROOT)))) return;
		set(r.prop, v);
	}
	private static void chooseColor(int k, int which){
		OEmitter e = edited();
		Color now = new Color(which==0 ? e.colorStart : e.colorEnd);
		Color got = OklabColorChooserPanel.showDialog(window, International.t(which==0 ? "Start" : "End"), now);
		if(got==null) return;
		int a = which==0 ? got.getRGB() & 0xFFFFFF : e.colorStart, b = which==1 ? got.getRGB() & 0xFFFFFF : e.colorEnd;
		set("color", e.keepMiddle("color", ((a >> 16) & 255) + "," + ((a >> 8) & 255) + "," + (a & 255) + "," + ((b >> 16) & 255) + "," + ((b >> 8) & 255) + "," + (b & 255)));
	}

	private static void setPreviewOnly(String prop, String value){
		try{ preview.setProperty(prop.toLowerCase(java.util.Locale.ROOT), value); }catch(xTalkException x){ }
	}
	/** A setting changed: the emitter edited (one undo step when it is the card's), the preview, the controls */
	private static void set(String prop, String value){
		if(followCard()) return;
		String p = prop.toLowerCase(java.util.Locale.ROOT), refused = " ";
		OEmitter e = edited();
		AuthoringUndo.Snapshot before = target!=null ? AuthoringUndo.capture() : null;
		try{ e.setProperty(p, value); }
		catch(xTalkException x){ refused = x.getMessage(); }
		finally{ if(before!=null) AuthoringUndo.commit(before); }
		OEmitter fresh = e.copy(null, 0);
		fresh.x = 0; fresh.y = 0; fresh.attachTo = "";
		preview = fresh;
		// every control shows the emitter: the slider beside a number typed, the others a preset or the setting changed
		// (a value refused: what it was, and why it was refused stays told until the next change)
		fill();
		problem.setText(refused);
		SpriteWindow.refresh();
	}

	/** The draft put on the card (in the middle; the background's while it is edited): it is shown in the window from then */
	private static void placeOnCard(){
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		if(st==null || st.curCard==null) return;
		OCardBase dest = HZ.editBackground ? st.curCard.bg : st.curCard;
		if(dest==null) return;
		AuthoringUndo.Snapshot before = AuthoringUndo.capture();
		OEmitter made;
		try{
			made = Emitters.create(dest, draft.preset.isEmpty() ? International.t("Emitter") : draft.preset, null);
			for(String a : OEmitter.ATTRIBUTE_NAMES){
				if(a.equals("loc")) continue;
				String p = a.toLowerCase(java.util.Locale.ROOT);
				try{ made.setPropertyQuietly(p, draft.property(p)); }catch(xTalkException x){ }
			}
			made.changed();
		}catch(xTalkException x){ problem.setText(x.getMessage()); return; }
		finally{ AuthoringUndo.commit(before); }
		SpriteWindow.refresh();
		SpriteWindow.select(made);
		open(made);
	}
}
