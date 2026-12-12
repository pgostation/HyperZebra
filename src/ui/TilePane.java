import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.GridLayout;
import java.awt.Insets;
import java.awt.RenderingHints;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.Box;
import javax.swing.BoxLayout;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.JButton;
import javax.swing.JCheckBox;
import javax.swing.JComboBox;
import javax.swing.JComponent;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JMenuItem;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JPopupMenu;
import javax.swing.JScrollPane;
import javax.swing.JSlider;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;

/**
 * The IDE's right pane while the tile tool is chosen (TILE-PARTICLE-CAMERA-RUBY-SPEC-ja.md §3.5): the tileset (chosen, made,
 * its picture, tile size, name), its tiles as a palette (click: one tile, drag: a stamp of several), its terrains (a terrain
 * chosen: the pen paints it, its edges picked by the neighbours), the layers of the card or background (shown / locked, chosen,
 * made, deleted, moved, renamed, sized, their opacity), and the chosen tile's properties (solid, platform, type, frames, rate
 * and the author's own). Every change is one step to undo.
 */
final class TilePane {
	private TilePane(){}

	private static JPanel pane;
	private static JComboBox<OTileset> tilesets;
	private static Palette palette;
	private static JScrollPane paletteScroll;
	private static DefaultListModel<OTileset.Terrain> terrainModel;
	private static JList<OTileset.Terrain> terrainList;
	private static DefaultListModel<OTileLayer> layerModel;
	private static JList<OTileLayer> layerList;
	private static JSlider opacity;
	private static JLabel tileTitle, notice;
	private static JCheckBox solid, platform;
	private static JTextField type, frames, rate;
	private static JTextArea others;
	private static boolean updating;
	private static String signature = "";

	static JComponent pane(){
		if(pane!=null) return pane;
		JPanel body = new JPanel();
		body.setLayout(new BoxLayout(body, BoxLayout.Y_AXIS));
		body.setBorder(BorderFactory.createEmptyBorder(4, 6, 6, 6));
		body.setName("ideTilePane");

		// the tileset
		tilesets = new JComboBox<>();
		tilesets.setName("tileTilesets");
		tilesets.setFont(tilesets.getFont().deriveFont(11f));
		tilesets.setRenderer(new DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus){
				return super.getListCellRendererComponent(l, v instanceof OTileset t ? name(t) : "", i, sel, focus);
			}
		});
		tilesets.addActionListener(e -> { if(!updating && tilesets.getSelectedItem() instanceof OTileset t) TileCardEdit.chooseTileset(t); });
		JButton tsMenu = small("…", International.t("Tileset"), null);
		tsMenu.setName("tileTilesetMenu");
		tsMenu.addActionListener(e -> tilesetMenu().show(tsMenu, 0, tsMenu.getHeight()));
		JPanel tsRow = new JPanel(new BorderLayout(4, 0));
		tsRow.add(tilesets, BorderLayout.CENTER);
		tsRow.add(tsMenu, BorderLayout.EAST);
		body.add(section("Tileset", tsRow));

		palette = new Palette();
		palette.setName("tilePalette");
		paletteScroll = new JScrollPane(palette);
		paletteScroll.setBorder(BorderFactory.createLineBorder(new Color(0xA0A0A0)));
		paletteScroll.getVerticalScrollBar().setUnitIncrement(16);
		paletteScroll.setPreferredSize(new Dimension(GIde.inspectorWidth()-16, 200));
		paletteScroll.setAlignmentX(0);
		body.add(paletteScroll);
		notice = new JLabel(" ");
		notice.setFont(notice.getFont().deriveFont(11f));
		notice.setForeground(new Color(0x606060));
		notice.setAlignmentX(0);
		body.add(notice);

		// the terrains
		terrainModel = new DefaultListModel<>();
		terrainList = new JList<>(terrainModel);
		terrainList.setName("tileTerrains");
		terrainList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		terrainList.setVisibleRowCount(3);
		terrainList.setCellRenderer(new DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus){
				super.getListCellRendererComponent(l, "", i, sel, focus);
				if(v instanceof OTileset.Terrain t){
					setText(t.name()+"  ("+t.kind()+")");
					OTileset ts = TileCardEdit.tileset;
					BufferedImage b = ts==null ? null : TileArt.tile(ts, t.tiles()[t.tiles().length-1]);
					setIcon(b==null ? null : new javax.swing.ImageIcon(b.getScaledInstance(16, 16, java.awt.Image.SCALE_FAST)));
				}
				return this;
			}
		});
		terrainList.addListSelectionListener(e -> { if(!updating && !e.getValueIsAdjusting()) TileCardEdit.chooseTerrain(terrainList.getSelectedValue()); });
		JScrollPane terrainScroll = new JScrollPane(terrainList);
		terrainScroll.setPreferredSize(new Dimension(GIde.inspectorWidth()-16, 58));
		JPanel terrainButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));
		terrainButtons.add(small("+", International.t("New Terrain from the Chosen Tiles…"), TilePane::newTerrain));
		terrainButtons.add(small("−", International.t("Delete Terrain"), TilePane::deleteTerrain));
		JPanel terrainBox = new JPanel(new BorderLayout());
		terrainBox.add(terrainScroll, BorderLayout.CENTER);
		terrainBox.add(terrainButtons, BorderLayout.SOUTH);
		body.add(section("Terrains", terrainBox));

		// the layers
		layerModel = new DefaultListModel<>();
		layerList = new JList<>(layerModel);
		layerList.setName("tileLayers");
		layerList.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		layerList.setVisibleRowCount(4);
		layerList.setCellRenderer(new LayerRow());
		layerList.addMouseListener(new MouseAdapter(){
			@Override public void mousePressed(MouseEvent e){
				int i = layerList.locationToIndex(e.getPoint());
				if(i<0 || !layerList.getCellBounds(i, i).contains(e.getPoint())) return;
				OTileLayer l = layerModel.get(i);
				if(e.getX()<20){ TileCardEdit.edit(() -> { l.setVisibleInternal(!l.getVisible()); l.changedAll(); }); return; }
				if(e.getX()<38){ TileCardEdit.edit(() -> { l.locked = !l.locked; if(l.owner()!=null) l.owner().changed = true; }); return; }
				if(e.getClickCount()==2){ rename(l); return; }
				if(l!=TileCardEdit.layer) TileCardEdit.chooseLayer(l);
			}
		});
		JScrollPane layerScroll = new JScrollPane(layerList);
		layerScroll.setPreferredSize(new Dimension(GIde.inspectorWidth()-16, 92));
		JPanel layerButtons = new JPanel(new FlowLayout(FlowLayout.LEFT, 2, 2));
		layerButtons.add(small("+", International.t("New Tile Layer"), () -> TileCardEdit.newLayer(International.t("Layer {0}", Integer.toString(TileCardEdit.layers().size()+1)))));
		layerButtons.add(small("−", International.t("Delete Tile Layer"), () -> TileCardEdit.deleteLayer(TileCardEdit.layer)));
		layerButtons.add(small("▲", International.t("Bring the Layer Forward"), () -> TileCardEdit.moveLayer(TileCardEdit.layer, 1)));
		layerButtons.add(small("▼", International.t("Send the Layer Back"), () -> TileCardEdit.moveLayer(TileCardEdit.layer, -1)));
		JButton layerMenu = small("…", International.t("Tile Layer"), null);
		layerMenu.addActionListener(e -> layerMenu().show(layerMenu, 0, layerMenu.getHeight()));
		layerButtons.add(layerMenu);
		opacity = new JSlider(0, 100, 100);
		opacity.setName("tileOpacity");
		opacity.addChangeListener(e -> {
			OTileLayer l = TileCardEdit.layer;
			if(updating || l==null || opacity.getValueIsAdjusting()) return;
			TileCardEdit.edit(() -> { l.opacity = opacity.getValue(); l.changedAll(); });
		});
		JPanel layerBox = new JPanel(new BorderLayout());
		layerBox.add(layerScroll, BorderLayout.NORTH);
		layerBox.add(layerButtons, BorderLayout.CENTER);
		layerBox.add(labelled("Opacity", opacity), BorderLayout.SOUTH);
		body.add(section("Tile Layers", layerBox));

		// the chosen tile
		tileTitle = new JLabel();
		tileTitle.setFont(tileTitle.getFont().deriveFont(Font.BOLD, 11f));
		tileTitle.setAlignmentX(0);
		body.add(Box.createVerticalStrut(6));
		body.add(tileTitle);
		solid = check("Solid", "solid");
		platform = check("Platform", "platform");
		JPanel checks = new JPanel(new GridLayout(1, 2));
		checks.add(solid); checks.add(platform);
		checks.setAlignmentX(0);
		body.add(checks);
		type = field("type");
		frames = field("frames");
		rate = field("rate");
		JPanel fields = new JPanel(new GridLayout(0, 1, 0, 2));
		fields.add(labelled("Type", type));
		fields.add(labelled("Frames", frames));
		fields.add(labelled("Rate", rate));
		fields.setAlignmentX(0);
		body.add(fields);
		others = new JTextArea(3, 20);
		others.setName("tileOthers");
		others.setFont(others.getFont().deriveFont(11f));
		others.setToolTipText(International.t("The tile's own properties: name: value, a line each"));
		others.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ applyOthers(); } });
		JScrollPane othersScroll = new JScrollPane(others);
		othersScroll.setAlignmentX(0);
		othersScroll.setPreferredSize(new Dimension(GIde.inspectorWidth()-16, 56));
		body.add(section("Other Properties", othersScroll));
		body.add(Box.createVerticalGlue());

		pane = new JPanel(new BorderLayout());
		JScrollPane scroll = new JScrollPane(body, JScrollPane.VERTICAL_SCROLLBAR_AS_NEEDED, JScrollPane.HORIZONTAL_SCROLLBAR_NEVER);
		scroll.setBorder(null);
		scroll.getVerticalScrollBar().setUnitIncrement(16);
		pane.add(scroll, BorderLayout.CENTER);
		refresh(true);
		return pane;
	}

	// ------------------------------------------------------------------ following the editing

	/** What is chosen or the stack's tilesets and layers changed: the pane shows them */
	static void refresh(boolean force){
		if(pane==null) return;
		OStack st = PCARD.pc==null ? null : PCARD.pc.stack;
		List<OTileLayer> layers = TileCardEdit.layers();
		StringBuilder sig = new StringBuilder();
		if(st!=null) for(OTileset t : st.tilesets2d) sig.append(System.identityHashCode(t)).append(':').append(t.name).append(':').append(t.revision).append(',');
		sig.append('|');
		for(OTileLayer l : layers) sig.append(System.identityHashCode(l)).append(':').append(l.name).append(l.getVisible()).append(l.locked).append(l.opacity).append(',');
		sig.append('|').append(System.identityHashCode(TileCardEdit.tileset)).append('|').append(System.identityHashCode(TileCardEdit.layer))
			.append('|').append(System.identityHashCode(TileCardEdit.terrain)).append('|').append(TileCardEdit.chosenTile);
		if(!force && sig.toString().equals(signature)){ palette.repaint(); return; }
		signature = sig.toString();
		updating = true;
		try{
			tilesets.removeAllItems();
			if(st!=null) for(OTileset t : st.tilesets2d) tilesets.addItem(t);
			tilesets.setSelectedItem(TileCardEdit.tileset);
			terrainModel.clear();
			OTileset ts = TileCardEdit.tileset;
			if(ts!=null) for(OTileset.Terrain t : ts.terrains) terrainModel.addElement(t);
			terrainList.setSelectedValue(TileCardEdit.terrain, true);
			if(TileCardEdit.terrain==null) terrainList.clearSelection();
			layerModel.clear();
			for(int i=layers.size()-1; i>=0; i--) layerModel.addElement(layers.get(i)); // (the front one on top)
			layerList.setSelectedValue(TileCardEdit.layer, true);
			OTileLayer l = TileCardEdit.layer;
			opacity.setEnabled(l!=null);
			opacity.setValue(l==null ? 100 : (int)Math.round(l.opacity));
			palette.revalidate();
			palette.repaint();
			showTile();
			if(st!=null && st.tilesets2d.isEmpty()) notice.setText(International.t("Make a tileset first: … ▸ New Tileset…"));
			else if(layers.isEmpty()) notice.setText(International.t("No tile layer here yet: + under Tile Layers"));
			else notice.setText(" ");
		} finally { updating = false; }
	}

	private static void showTile(){
		OTileset ts = TileCardEdit.tileset;
		int n = TileCardEdit.chosenTile;
		boolean on = ts!=null && n>=1;
		tileTitle.setText(on ? International.t("Tile {0}", Integer.toString(n)) : International.t("Tile"));
		for(JComponent c : new JComponent[]{solid, platform, type, frames, rate, others}) c.setEnabled(on);
		if(!on) return;
		solid.setSelected(ts.solid(n));
		platform.setSelected(ts.platform(n));
		type.setText(ts.type(n));
		frames.setText(ts.tileProperty(n, "frames"));
		rate.setText(ts.tileProperty(n, "rate"));
		StringBuilder b = new StringBuilder();
		java.util.Map<String, String> m = ts.tiles.get(n);
		if(m!=null) for(java.util.Map.Entry<String, String> e : m.entrySet()){
			if(OWN.contains(e.getKey())) continue;
			if(b.length()>0) b.append('\n');
			b.append(e.getKey()).append(": ").append(e.getValue());
		}
		others.setText(b.toString());
	}
	private static final java.util.Set<String> OWN = java.util.Set.of("solid", "platform", "type", "frames", "rate");

	private static void setTile(String p, String v){
		OTileset ts = TileCardEdit.tileset;
		int n = TileCardEdit.chosenTile;
		if(updating || ts==null || n<1) return;
		if(ts.tileProperty(n, p).equals(v) || v.isEmpty() && ts.tileProperty(n, p).equals("false")) return;
		if(p.equals("frames") && !v.isBlank()) for(String f : v.split(",")) if(!f.trim().matches("[0-9]+")){ java.awt.Toolkit.getDefaultToolkit().beep(); showTile(); return; }
		if(p.equals("rate") && !v.isBlank()) try{ Double.parseDouble(v.trim()); } catch(NumberFormatException e){ java.awt.Toolkit.getDefaultToolkit().beep(); showTile(); return; }
		TileCardEdit.edit(() -> ts.setTileProperty(n, p, v.trim()));
	}
	private static void applyOthers(){
		OTileset ts = TileCardEdit.tileset;
		int n = TileCardEdit.chosenTile;
		if(updating || ts==null || n<1) return;
		java.util.Map<String, String> want = new java.util.LinkedHashMap<>();
		for(String line : others.getText().split("\n")){
			int c = line.indexOf(':');
			if(c<=0) continue;
			String k = line.substring(0, c).trim().toLowerCase(java.util.Locale.ROOT), v = line.substring(c+1).trim();
			if(!k.matches("[a-z][a-z0-9_]*") || OWN.contains(k)) continue;
			want.put(k, v);
		}
		java.util.Map<String, String> m = ts.tiles.get(n);
		java.util.Map<String, String> had = new java.util.LinkedHashMap<>();
		if(m!=null) for(java.util.Map.Entry<String, String> e : m.entrySet()) if(!OWN.contains(e.getKey())) had.put(e.getKey(), e.getValue());
		if(had.equals(want)) return;
		TileCardEdit.edit(() -> {
			for(String k : had.keySet()) if(!want.containsKey(k)) ts.setTileProperty(n, k, "");
			for(java.util.Map.Entry<String, String> e : want.entrySet()) ts.setTileProperty(n, e.getKey(), e.getValue());
		});
	}

	// ------------------------------------------------------------------ tilesets

	private static JPopupMenu tilesetMenu(){
		JPopupMenu m = new JPopupMenu();
		OTileset ts = TileCardEdit.tileset;
		m.add(item("New Tileset…", TilePane::newTileset, true));
		m.add(item("Picture…", () -> pictureOf(ts), ts!=null));
		m.add(item("Tile Size…", () -> tileSizeOf(ts), ts!=null));
		m.add(item("Rename Tileset…", () -> {
			String n = ask(International.t("The tileset's name:"), ts.name);
			if(n!=null) TileCardEdit.edit(() -> { ts.name = n.trim(); ts.changed(); });
		}, ts!=null));
		m.addSeparator();
		m.add(item("Delete Tileset", () -> {
			try{
				AuthoringUndo.Snapshot before = AuthoringUndo.capture();
				TileLayers.deleteTileset(ts);
				AuthoringUndo.commit(before);
				OStack.userEdit();
				TileCardEdit.tileset = null;
				OStack st = PCARD.pc.stack;
				TileCardEdit.chooseTileset(st.tilesets2d.isEmpty() ? null : st.tilesets2d.get(0));
			} catch(xTalkException e){ JOptionPane.showMessageDialog(PCARD.pc, e.getMessage()); }
		}, ts!=null));
		return m;
	}

	/** New Tileset…: a picture of the stack (or a picture file brought in) and the size of its tiles */
	static void newTileset(){
		OStack st = PCARD.pc.stack;
		if(st==null) return;
		String[] pic = choosePicture(st, "", 16, 16);
		if(pic==null) return;
		try{
			int w = Integer.parseInt(pic[1]), h = Integer.parseInt(pic[2]);
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			String name = pic[0].replaceAll("\\.[A-Za-z0-9]+$", "");
			OTileset t = TileLayers.createTileset(st, TileLayers.tileset(st, name)==null ? name : "", pic[0], w, h);
			AuthoringUndo.commit(before);
			OStack.userEdit();
			TileCardEdit.chooseTileset(t);
		} catch(NumberFormatException | xTalkException e){ JOptionPane.showMessageDialog(PCARD.pc, e.getMessage()); }
	}
	private static void pictureOf(OTileset ts){
		String[] pic = choosePicture(ts.stack(), ts.picture, ts.tileW, ts.tileH);
		if(pic==null) return;
		try{
			int w = Integer.parseInt(pic[1]), h = Integer.parseInt(pic[2]);
			if(w<1 || h<1 || w>1024 || h>1024) throw new NumberFormatException();
			TileCardEdit.edit(() -> { ts.picture = pic[0]; ts.tileW = w; ts.tileH = h; ts.changed(); });
		} catch(NumberFormatException e){ java.awt.Toolkit.getDefaultToolkit().beep(); }
	}
	private static void tileSizeOf(OTileset ts){
		String v = ask(International.t("The size of a tile (width,height):"), ts.tileW+","+ts.tileH);
		if(v==null) return;
		String[] it = v.split(",");
		try{
			int w = Integer.parseInt(it[0].trim()), h = Integer.parseInt(it[it.length-1].trim());
			if(w<1 || h<1 || w>1024 || h>1024) throw new NumberFormatException();
			TileCardEdit.edit(() -> { ts.tileW = w; ts.tileH = h; ts.changed(); });
		} catch(NumberFormatException e){ java.awt.Toolkit.getDefaultToolkit().beep(); }
	}

	/** Asks for a picture (one of the stack's icons and pictures by name, or a picture file brought into the stack) and a tile size: {picture, w, h} */
	private static String[] choosePicture(OStack st, String now, int tw, int th){
		JComboBox<String> names = new JComboBox<>();
		names.setEditable(true);
		java.util.LinkedHashSet<String> seen = new java.util.LinkedHashSet<>();
		if(st.rsrc!=null) for(Rsrc.rsrcClass r : new java.util.ArrayList<>(st.rsrc.rsrcIdMap.values()))
			if(r.type.equals("ICON") || r.type.equals("cicn") || r.type.equals("PICT")) seen.add(r.name!=null && !r.name.isEmpty() ? r.name : Integer.toString(r.id));
		java.io.File dir = st.rsrc==null ? null : st.rsrc.ownDirectory();
		java.io.File[] files = dir==null ? null : dir.listFiles((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".png") && !n.startsWith("BMAP_") && !n.startsWith("PICT_"));
		if(files!=null){ java.util.Arrays.sort(files); for(java.io.File f : files) seen.add(f.getName()); }
		for(String s : seen) names.addItem(s);
		names.setSelectedItem(now);
		JButton file = new JButton(International.t("Choose a Picture File…"));
		file.addActionListener(e -> {
			java.awt.FileDialog fd = new java.awt.FileDialog(PCARD.pc, International.t("Choose a Picture File…"), java.awt.FileDialog.LOAD);
			fd.setFilenameFilter((d, n) -> n.toLowerCase(java.util.Locale.ROOT).endsWith(".png"));
			fd.setVisible(true);
			if(fd.getFile()==null || dir==null) return;
			java.io.File from = new java.io.File(fd.getDirectory(), fd.getFile());
			java.io.File to = new java.io.File(dir, from.getName());
			try{
				if(!to.getCanonicalFile().equals(from.getCanonicalFile())) java.nio.file.Files.copy(from.toPath(), to.toPath(), java.nio.file.StandardCopyOption.REPLACE_EXISTING);
				HzImages.forget(st, to.getName());
				names.addItem(to.getName());
				names.setSelectedItem(to.getName());
			} catch(java.io.IOException x){ JOptionPane.showMessageDialog(PCARD.pc, x.getMessage()); }
		});
		JTextField size = new JTextField(tw+","+th, 8);
		JPanel p = new JPanel(new GridLayout(0, 1, 0, 4));
		p.add(new JLabel(International.t("The picture (an icon or picture of the stack, or a picture file):")));
		p.add(names);
		p.add(file);
		p.add(new JLabel(International.t("The size of a tile (width,height):")));
		p.add(size);
		if(JOptionPane.showConfirmDialog(PCARD.pc, p, International.t("Tileset"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.PLAIN_MESSAGE)!=JOptionPane.OK_OPTION) return null;
		Object v = names.getSelectedItem();
		String[] it = size.getText().split(",");
		if(v==null || v.toString().isBlank() || it.length<1) return null;
		return new String[]{v.toString().trim(), it[0].trim(), it[it.length-1].trim()};
	}

	// ------------------------------------------------------------------ terrains

	/** New Terrain from the Chosen Tiles…: the stamp's tiles (left to right, top to bottom) in the order of their masks */
	private static void newTerrain(){
		OTileset ts = TileCardEdit.tileset;
		if(ts==null) return;
		java.util.List<Integer> tiles = new java.util.ArrayList<>();
		for(int v : TileCardEdit.stamp.tiles) if((v & OTileLayer.TILE)!=0) tiles.add(v & OTileLayer.TILE);
		int kind = tiles.size()>=47 ? 47 : tiles.size()==16 ? 16 : 0;
		if(kind==0){ JOptionPane.showMessageDialog(PCARD.pc, International.t("Choose 16 or 47 tiles in the palette first, in the order of their neighbour masks (SPRITES-ja.md)")); return; }
		String name = ask(International.t("The terrain's name:"), International.t("Terrain {0}", Integer.toString(ts.terrains.size()+1)));
		if(name==null || name.isBlank()) return;
		int[] t = new int[kind];
		for(int i=0; i<kind; i++) t[i] = tiles.get(i);
		OTileset.Terrain made = new OTileset.Terrain(name.trim(), kind, t);
		TileCardEdit.edit(() -> { java.util.List<OTileset.Terrain> list = new java.util.ArrayList<>(ts.terrains); list.add(made); ts.terrains = list; ts.changed(); });
		TileCardEdit.chooseTerrain(made);
	}
	private static void deleteTerrain(){
		OTileset ts = TileCardEdit.tileset;
		OTileset.Terrain t = TileCardEdit.terrain;
		if(ts==null || t==null) return;
		TileCardEdit.edit(() -> { java.util.List<OTileset.Terrain> list = new java.util.ArrayList<>(ts.terrains); list.remove(t); ts.terrains = list; ts.changed(); });
		TileCardEdit.chooseTerrain(null);
	}

	// ------------------------------------------------------------------ layers

	private static JPopupMenu layerMenu(){
		JPopupMenu m = new JPopupMenu();
		OTileLayer l = TileCardEdit.layer;
		m.add(item("Rename Layer…", () -> rename(l), l!=null));
		m.add(item("Layer Size…", () -> {
			String v = ask(International.t("The layer's size in cells (columns,rows):"), l.cols+","+l.rows);
			if(v==null) return;
			String[] it = v.split(",");
			try{
				int c = Integer.parseInt(it[0].trim()), r = Integer.parseInt(it[it.length-1].trim());
				AuthoringUndo.commitStep(TileEdit.resize(l, c, r));
				OStack.userEdit();
				TileCardEdit.repaintCard();
				TileCardEdit.changed();
			} catch(NumberFormatException | xTalkException e){ java.awt.Toolkit.getDefaultToolkit().beep(); }
		}, l!=null));
		m.add(item("Use the Chosen Tileset", () -> {
			OTileset ts = TileCardEdit.tileset;
			if(ts!=null) TileCardEdit.edit(() -> { l.tilesetId = ts.id; l.changedAll(); });
		}, l!=null && TileCardEdit.tileset!=null && l.tilesetId!=TileCardEdit.tileset.id));
		return m;
	}
	private static void rename(OTileLayer l){
		String n = ask(International.t("The layer's name:"), l.name);
		if(n!=null) TileCardEdit.edit(() -> { l.name = n.trim(); l.changedAll(); });
	}

	private static final class LayerRow extends DefaultListCellRenderer {
		private static final long serialVersionUID = 1L;
		private OTileLayer row;
		@Override public Component getListCellRendererComponent(JList<?> l, Object v, int i, boolean sel, boolean focus){
			super.getListCellRendererComponent(l, "", i, sel, focus);
			row = v instanceof OTileLayer t ? t : null;
			if(row!=null){
				OTileset ts = row.tileset();
				setText((row.name.isEmpty() ? "id "+row.id : row.name)+(ts==null ? "" : "  · "+name(ts))+(row.locked ? "  🔒" : ""));
				if(!row.getVisible()) setForeground(Color.GRAY);
			}
			setBorder(BorderFactory.createEmptyBorder(2, 40, 2, 2));
			return this;
		}
		@Override protected void paintComponent(Graphics g0){
			super.paintComponent(g0);
			if(row==null) return;
			Graphics2D g = (Graphics2D)g0.create();
			g.setRenderingHint(RenderingHints.KEY_ANTIALIASING, RenderingHints.VALUE_ANTIALIAS_ON);
			int h = getHeight(), y = h/2;
			g.setColor(getForeground());
			// the eye: shown or hidden
			if(row.getVisible()){ g.drawOval(4, y-4, 12, 8); g.fillOval(8, y-2, 4, 4); }
			else g.drawLine(4, y, 16, y);
			// the lock
			g.drawRect(24, y-1, 8, 6);
			if(row.locked) g.fillRect(24, y-1, 8, 6);
			g.drawArc(25, y-6, 6, 8, 0, 180);
			g.dispose();
		}
	}

	// ------------------------------------------------------------------ the palette

	/** The tileset's picture as a grid of tiles: click one, drag a block of them (the stamp) */
	private static final class Palette extends JComponent implements javax.swing.Scrollable {
		private static final long serialVersionUID = 1L;
		private int[] from, to;
		Palette(){
			MouseAdapter m = new MouseAdapter(){
				@Override public void mousePressed(MouseEvent e){ from = tileAt(e); to = from; repaint(); }
				@Override public void mouseDragged(MouseEvent e){ if(from!=null){ int[] t = tileAt(e); if(t!=null) to = t; repaint(); } }
				@Override public void mouseReleased(MouseEvent e){
					if(from==null || to==null){ from = null; return; }
					OTileset ts = TileCardEdit.tileset;
					int cols = TileLayers.columns(ts);
					int c0 = Math.min(from[0], to[0]), r0 = Math.min(from[1], to[1]), w = Math.abs(to[0]-from[0])+1, h = Math.abs(to[1]-from[1])+1;
					int[] t = new int[w*h];
					for(int y=0; y<h; y++) for(int x=0; x<w; x++) t[y*w+x] = (r0+y)*cols + c0+x + 1;
					from = null; to = null;
					TileCardEdit.chooseStamp(new TileEdit.Stamp(w, h, t));
				}
			};
			addMouseListener(m);
			addMouseMotionListener(m);
		}
		/** pixels a picture pixel (the tiles big enough to see and click) */
		int zoom(){
			BufferedImage p = TileArt.picture(TileCardEdit.tileset);
			if(p==null) return 1;
			int room = GIde.inspectorWidth()-24;
			return Math.max(1, Math.min(4, room/Math.max(1, p.getWidth())));
		}
		int[] tileAt(MouseEvent e){
			OTileset ts = TileCardEdit.tileset;
			if(ts==null) return null;
			int z = zoom(), cols = TileLayers.columns(ts), count = TileLayers.tileCount(ts);
			if(cols<1) return null;
			int c = (e.getX()/z - ts.margin) / (ts.tileW+ts.spacing), r = (e.getY()/z - ts.margin) / (ts.tileH+ts.spacing);
			if(e.getX()<0 || e.getY()<0 || c<0 || r<0 || c>=cols || r*cols+c>=count) return null;
			return new int[]{c, r};
		}
		@Override public Dimension getPreferredSize(){
			BufferedImage p = TileArt.picture(TileCardEdit.tileset);
			int z = zoom();
			return p==null ? new Dimension(10, 40) : new Dimension(p.getWidth()*z, p.getHeight()*z);
		}
		@Override protected void paintComponent(Graphics g0){
			Graphics2D g = (Graphics2D)g0.create();
			OTileset ts = TileCardEdit.tileset;
			BufferedImage p = TileArt.picture(ts);
			// a checkerboard under the see-through pixels
			for(int y=0; y<getHeight(); y+=8) for(int x=0; x<getWidth(); x+=8){
				g.setColor(((x+y)/8 & 1)==0 ? new Color(0xE8E8E8) : Color.WHITE);
				g.fillRect(x, y, 8, 8);
			}
			if(p==null || ts==null){ g.dispose(); return; }
			int z = zoom();
			g.setRenderingHint(RenderingHints.KEY_INTERPOLATION, RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);
			g.drawImage(p, 0, 0, p.getWidth()*z, p.getHeight()*z, null);
			int cols = TileLayers.columns(ts), count = TileLayers.tileCount(ts);
			// solid (red corner), platform (blue top), animated (a dot)
			for(int n=1; n<=count && cols>0; n++){
				int x = (ts.margin + ((n-1)%cols)*(ts.tileW+ts.spacing))*z, y = (ts.margin + ((n-1)/cols)*(ts.tileH+ts.spacing))*z;
				if(ts.solid(n)){ g.setColor(new Color(220, 30, 30, 200)); g.fillPolygon(new int[]{x, x+6, x}, new int[]{y, y, y+6}, 3); }
				if(ts.platform(n)){ g.setColor(new Color(40, 90, 255, 200)); g.fillRect(x, y, ts.tileW*z, 2); }
				if(!ts.tileProperty(n, "frames").isEmpty()){ g.setColor(new Color(0, 150, 60)); g.fillOval(x+ts.tileW*z-6, y+ts.tileH*z-6, 4, 4); }
			}
			// the stamp (or the block being dragged), the terrain's tiles
			g.setStroke(new java.awt.BasicStroke(2));
			if(from!=null && to!=null){
				g.setColor(new Color(0x3070C0));
				box(g, ts, z, Math.min(from[0], to[0]), Math.min(from[1], to[1]), Math.max(from[0], to[0]), Math.max(from[1], to[1]));
			}
			else if(TileCardEdit.terrain!=null){
				g.setColor(new Color(0x30A050));
				for(int n : TileCardEdit.terrain.tiles()) if(cols>0) box(g, ts, z, (n-1)%cols, (n-1)/cols, (n-1)%cols, (n-1)/cols);
			}
			else{
				g.setColor(new Color(0x3070C0));
				for(int v : TileCardEdit.stamp.tiles){
					int n = v & OTileLayer.TILE;
					if(n>0 && cols>0) box(g, ts, z, (n-1)%cols, (n-1)/cols, (n-1)%cols, (n-1)/cols);
				}
			}
			g.dispose();
		}
		private static void box(Graphics2D g, OTileset ts, int z, int c0, int r0, int c1, int r1){
			int x = (ts.margin + c0*(ts.tileW+ts.spacing))*z, y = (ts.margin + r0*(ts.tileH+ts.spacing))*z;
			int w = ((c1-c0)*(ts.tileW+ts.spacing) + ts.tileW)*z, h = ((r1-r0)*(ts.tileH+ts.spacing) + ts.tileH)*z;
			g.drawRect(x, y, w-1, h-1);
		}
		@Override public Dimension getPreferredScrollableViewportSize(){ return getPreferredSize(); }
		@Override public int getScrollableUnitIncrement(java.awt.Rectangle r, int o, int d){ return 16; }
		@Override public int getScrollableBlockIncrement(java.awt.Rectangle r, int o, int d){ return 64; }
		@Override public boolean getScrollableTracksViewportWidth(){ return false; }
		@Override public boolean getScrollableTracksViewportHeight(){ return false; }
	}

	// ------------------------------------------------------------------ small parts

	static String name(OTileset t){ return t.name.isEmpty() ? "id "+t.id : t.name; }

	private static JPanel section(String title, JComponent body){
		JPanel p = new JPanel(new BorderLayout(0, 2));
		JLabel l = new JLabel(International.t(title));
		l.setFont(l.getFont().deriveFont(Font.BOLD, 11f));
		l.setBorder(BorderFactory.createEmptyBorder(6, 0, 0, 0));
		p.add(l, BorderLayout.NORTH);
		p.add(body, BorderLayout.CENTER);
		p.setAlignmentX(0);
		p.setMaximumSize(new Dimension(Integer.MAX_VALUE, p.getPreferredSize().height));
		return p;
	}
	private static JPanel labelled(String name, JComponent c){
		JPanel row = new JPanel(new BorderLayout(4, 0));
		JLabel l = new JLabel(International.t(name));
		l.setFont(l.getFont().deriveFont(11f));
		l.setPreferredSize(new Dimension(62, l.getPreferredSize().height));
		row.add(l, BorderLayout.WEST);
		row.add(c, BorderLayout.CENTER);
		return row;
	}
	private static JCheckBox check(String label, String property){
		JCheckBox b = new JCheckBox(International.t(label));
		b.setName("tile:"+property);
		b.setFont(b.getFont().deriveFont(11f));
		b.addActionListener(e -> setTile(property, b.isSelected() ? "true" : ""));
		return b;
	}
	private static JTextField field(String property){
		JTextField f = new JTextField();
		f.setName("tile:"+property);
		f.setFont(f.getFont().deriveFont(11f));
		f.addActionListener(e -> setTile(property, f.getText()));
		f.addFocusListener(new java.awt.event.FocusAdapter(){ @Override public void focusLost(java.awt.event.FocusEvent e){ setTile(property, f.getText()); } });
		return f;
	}
	private static JButton small(String glyph, String tip, Runnable action){
		JButton b = new JButton(glyph);
		b.setToolTipText(tip);
		b.getAccessibleContext().setAccessibleName(tip);
		b.setMargin(new Insets(0, 4, 0, 4));
		b.setFont(b.getFont().deriveFont(11f));
		b.setFocusable(false);
		b.setPreferredSize(new Dimension(30, 22));
		if(action!=null) b.addActionListener(e -> action.run());
		return b;
	}
	private static JMenuItem item(String english, Runnable r, boolean enabled){
		JMenuItem i = new JMenuItem(International.t(english));
		i.setEnabled(enabled);
		i.addActionListener(e -> r.run());
		return i;
	}
	private static String ask(String question, String value){
		Object v = JOptionPane.showInputDialog(PCARD.pc, question, International.t("Tile Layer"), JOptionPane.PLAIN_MESSAGE, null, null, value);
		return v==null ? null : v.toString();
	}
}
