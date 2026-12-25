import java.awt.BorderLayout;
import java.awt.Color;
import java.awt.Component;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.Image;
import java.awt.Insets;
import java.awt.event.MouseAdapter;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.Locale;
import java.util.TreeSet;

import javax.swing.BorderFactory;
import javax.swing.DefaultListCellRenderer;
import javax.swing.DefaultListModel;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JList;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextField;
import javax.swing.JWindow;
import javax.swing.ListSelectionModel;
import javax.swing.event.DocumentEvent;
import javax.swing.event.DocumentListener;

/**
 * The IDE's resource list (SINGLE-WINDOW-IDE-SPEC-ja.md §4): every resource of the stack shown in the IDE, narrowed by type
 * and by name or ID, pictures with a thumbnail, where each one comes from (the stack's folder or a file outside it) and,
 * for icons, how many buttons use it. It works on the resource editor's working copy (ResSession) like the ResEdit windows:
 * nothing reaches the stack before Save. Pictures open in an icon editor tab, other types in their type window (also a tab);
 * import, renumbering and deletion are here, with the buttons that use an icon looked after.
 */
final class GIdeResources extends JPanel {
	private static final long serialVersionUID = 1L;

	/** One row: a resource of the working copy. */
	record Entry(String type, int id, String name, String filename, OStack from) {
		Entry(String type, int id, String name, String filename){ this(type, id, name, filename, null); }
		/** Whose it is: null for the stack's own, else the stack in use (Home, start using) it comes from. */
		boolean shared(){ return from!=null; }
	}

	private final OStack stack;
	private final ResSession session;
	/** Keeps the session alive while the panel shows it (a session ends with its last window). */
	private final JWindow sessionHolder = new JWindow();
	private final JComboBox<String> typeBox = new JComboBox<String>();
	private final JTextField search = new JTextField(14);
	private final DefaultListModel<Entry> model = new DefaultListModel<Entry>();
	private final JList<Entry> list = new JList<Entry>(model);
	private final JLabel status = new JLabel(" ");
	private final HashMap<String,ImageIcon> thumbs = new HashMap<String,ImageIcon>();
	private HashMap<Integer,Integer> iconUsers = new HashMap<Integer,Integer>();
	private boolean filling;

	static String text(String english){ return International.t(english); }

	GIdeResources(OStack stack) {
		super(new BorderLayout());
		this.stack = stack;
		this.session = ResSession.of(stack);
		session.attach(sessionHolder);
		setName("ideResources");

		JPanel top = new JPanel(new FlowLayout(FlowLayout.LEFT, 6, 4));
		top.add(new JLabel(International.t("Type")+":"));
		typeBox.setName("ideResourceType");
		typeBox.addActionListener(e -> { if(!filling) fill(); });
		top.add(typeBox);
		top.add(new JLabel(International.t("Name or ID")+":"));
		search.setName("ideResourceSearch");
		search.getDocument().addDocumentListener(new DocumentListener(){
			public void insertUpdate(DocumentEvent e){ fill(); }
			public void removeUpdate(DocumentEvent e){ fill(); }
			public void changedUpdate(DocumentEvent e){}
		});
		top.add(search);
		add(top, BorderLayout.NORTH);

		list.setName("ideResourceList");
		list.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		list.setCellRenderer(new DefaultListCellRenderer(){
			private static final long serialVersionUID = 1L;
			@Override public Component getListCellRendererComponent(JList<?> l, Object value, int index, boolean sel, boolean focus){
				Entry e = (Entry)value;
				super.getListCellRendererComponent(l, label(e), index, sel, focus);
				ImageIcon thumb = thumbnail(e);
				//in dark mode a picture sits on a light tile (a black icon on the dark list would hardly show)
				setIcon(thumb!=null && thumb!=NO_THUMB && l.getClientProperty(IdeTheme.DARK)==Boolean.TRUE ? onTile(thumb) : thumb);
				setIconTextGap(10);
				setBorder(BorderFactory.createEmptyBorder(2, 6, 2, 6));
				return this;
			}
		});
		list.setFixedCellHeight(40);
		list.addMouseListener(new MouseAdapter(){
			@Override public void mouseClicked(MouseEvent e){ if(e.getClickCount()==2) open(); }
		});
		list.addListSelectionListener(e -> showStatus());
		add(new JScrollPane(list), BorderLayout.CENTER);

		JPanel bottom = new JPanel(new BorderLayout());
		JPanel buttons = new JPanel(new FlowLayout(FlowLayout.LEFT, 4, 4));
		buttons.add(button(International.t("Open"), "ideResourceOpen", this::open));
		buttons.add(button(International.t("Import Picture…"), "ideResourceImport", this::importPicture));
		buttons.add(button(International.t("Change ID…"), "ideResourceRenumber", this::renumber));
		buttons.add(button(International.t("Delete…"), "ideResourceDelete", this::delete));
		buttons.add(button(International.t("Type Window…"), "ideResourceTypeWindow", this::typeWindow));
		buttons.add(button(International.t("Save Resources"), "ideResourceSave", this::save));
		bottom.add(buttons, BorderLayout.NORTH);
		status.setBorder(BorderFactory.createEmptyBorder(0, 8, 4, 8));
		status.setForeground(new Color(0x555555));
		bottom.add(status, BorderLayout.SOUTH);
		add(bottom, BorderLayout.SOUTH);
		refresh();
	}

	private static JButton button(String text, String name, Runnable action) {
		JButton b = new JButton(text);
		b.setName(name);
		b.setMargin(new Insets(2, 6, 2, 6));
		b.setFocusable(false);
		b.addActionListener(e -> action.run());
		return b;
	}

	OStack stack(){ return stack; }

	/** The panel is no longer shown for its stack: the session may end with its other windows. */
	void release() {
		sessionHolder.dispose();
	}

	/** Shows the resources of one type ("ICON", "SND"…), or all of them with null. */
	void showType(String type) {
		refresh();
		filling = true;
		try{ typeBox.setSelectedItem(type==null ? International.t("All") : type); }finally{ filling = false; }
		fill();
	}

	/** The working copy changed (or may have): types, references and rows again. */
	void refresh() {
		Object chosen = typeBox.getSelectedItem();
		TreeSet<String> types = new TreeSet<String>();
		for(Rsrc.rsrcClass r : session.work.rsrcIdMap.values()) types.add(r.type);
		if(stack.usingStacks!=null) for(OStack using : new ArrayList<OStack>(stack.usingStacks))
			if(using!=null && using!=stack && using.rsrc!=null) for(Rsrc.rsrcClass r : new ArrayList<Rsrc.rsrcClass>(using.rsrc.rsrcIdMap.values())) types.add(r.type);
		filling = true;
		try{
			typeBox.removeAllItems();
			typeBox.addItem(International.t("All"));
			for(String t : types) typeBox.addItem(t);
			if(chosen!=null) typeBox.setSelectedItem(chosen);
		}finally{ filling = false; }
		iconUsers = iconUsers(stack);
		thumbs.clear();
		missing.clear();
		fill();
	}

	private void fill() {
		Entry selected = list.getSelectedValue();
		String type = (String)typeBox.getSelectedItem();
		boolean all = type==null || type.equals(International.t("All"));
		String q = search.getText().trim().toLowerCase(Locale.ROOT);
		ArrayList<Entry> rows = new ArrayList<Entry>();
		for(Rsrc.rsrcClass r : session.work.rsrcIdMap.values()){
			if(!all && !r.type.equals(type)) continue;
			if(!q.isEmpty() && !(Integer.toString(r.id).startsWith(q) || (r.name!=null && r.name.toLowerCase(Locale.ROOT).contains(q)))) continue;
			rows.add(new Entry(r.type, r.id, r.name==null ? "" : r.name, r.filename));
		}
		//the resources of the stacks in use (Home, start using) that the stack finds by ID when it has none of its own
		java.util.HashSet<String> own = new java.util.HashSet<String>(session.work.rsrcIdMap.keySet());
		if(stack.usingStacks!=null) for(OStack using : new ArrayList<OStack>(stack.usingStacks)){
			if(using==null || using==stack || using.rsrc==null) continue;
			for(Rsrc.rsrcClass r : new ArrayList<Rsrc.rsrcClass>(using.rsrc.rsrcIdMap.values())){
				if(!own.add(r.type+r.id)) continue;
				if(!all && !r.type.equals(type)) continue;
				if(!q.isEmpty() && !(Integer.toString(r.id).startsWith(q) || (r.name!=null && r.name.toLowerCase(Locale.ROOT).contains(q)))) continue;
				rows.add(new Entry(r.type, r.id, r.name==null ? "" : r.name, r.filename, using));
			}
		}
		rows.sort((a, b) -> a.shared()!=b.shared() ? (a.shared() ? 1 : -1) : a.type().equals(b.type()) ? Integer.compare(a.id(), b.id()) : a.type().compareTo(b.type()));
		model.clear();
		for(Entry e : rows) model.addElement(e);
		if(selected!=null) select(selected.type(), selected.id());
		showStatus();
	}

	private void select(String type, int id) {
		for(int i=0; i<model.size(); i++){
			Entry e = model.get(i);
			if(e.type().equals(type) && e.id()==id){ list.setSelectedIndex(i); list.ensureIndexIsVisible(i); return; }
		}
	}

	/** A stack's name for "from X": Home's (and a folder stack's) title can be empty, which read "[のもの]". */
	static String stackName(OStack s) {
		String t = s.getTitleName();
		if(t!=null && !t.isEmpty()) return t;
		if(s.file==null) return "?";
		java.io.File f = s.file.getName().startsWith("_stack.") && s.file.getParentFile()!=null ? s.file.getParentFile() : s.file;
		if(HomeStack.isHomeFile(f.getPath()) || HomeStack.isHomeFile(s.file.getPath())) return "Home";
		String n = f.getName();
		return n.endsWith(".hzb") ? n.substring(0, n.length()-4) : n;
	}

	/** The file behind an entry is missing (a stack that lists resources it does not have). */
	private boolean missingFile(Entry e) {
		String key = e.type()+e.id()+(e.shared() ? "@"+System.identityHashCode(e.from()) : "");
		Boolean known = missing.get(key);
		if(known!=null) return known;
		boolean gone = missingPath(e);
		missing.put(key, gone);
		return gone;
	}
	private final HashMap<String,Boolean> missing = new HashMap<String,Boolean>();
	private boolean missingPath(Entry e) {
		String path = e.shared() ? e.from().rsrc.getFilePathAll(e.id(), e.type()) : session.work.getFilePathAll(e.id(), e.type());
		return path==null || !new java.io.File(path).isFile();
	}

	private String label(Entry e) {
		StringBuilder b = new StringBuilder();
		b.append(e.type()).append("  #").append(e.id());
		if(!e.name().isEmpty()) b.append("  “").append(e.name()).append("”");
		if(e.shared()) b.append("   [").append(International.t("from {0}", stackName(e.from()))).append("]");
		else if(Rsrc.isExternalFile(e.filename())) b.append("   [").append(International.t("file outside the stack")).append("]");
		if(ResEdit.isPictureType(e.type()) && missingFile(e)) b.append("   [").append(International.t("file missing")).append("]");
		if(isIcon(e.type())){
			Integer n = iconUsers.get(e.id());
			if(n!=null && n>0) b.append("   ").append(International.t("used by {0} button(s)", n));
		}
		return b.toString();
	}

	private static boolean isIcon(String type){ return type.equals("ICON") || type.equals("cicn"); }

	/** The thumbnail's room for a picture that cannot be shown: the rows' text stays lined up. */
	private static final ImageIcon NO_THUMB = new ImageIcon(new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB));

	private static javax.swing.Icon onTile(ImageIcon picture) {
		return new javax.swing.Icon(){
			public int getIconWidth(){ return 34; }
			public int getIconHeight(){ return 34; }
			public void paintIcon(Component c, java.awt.Graphics g, int x, int y){
				java.awt.Graphics2D g2 = (java.awt.Graphics2D)g.create();
				g2.setRenderingHint(java.awt.RenderingHints.KEY_ANTIALIASING, java.awt.RenderingHints.VALUE_ANTIALIAS_ON);
				g2.setColor(new java.awt.Color(0xF2, 0xF2, 0xF2));
				g2.fillRoundRect(x, y, 34, 34, 6, 6);
				g2.dispose();
				picture.paintIcon(c, g, x+(34-picture.getIconWidth())/2, y+(34-picture.getIconHeight())/2);
			}
		};
	}

	private ImageIcon thumbnail(Entry e) {
		if(!ResEdit.isPictureType(e.type())) return null;
		String key = e.type()+e.id()+(e.shared() ? "@"+System.identityHashCode(e.from()) : "");
		if(thumbs.containsKey(key)) return thumbs.get(key);
		ImageIcon icon = null;
		if(missingFile(e)){ thumbs.put(key, NO_THUMB); return NO_THUMB; } //no exception per repaint for a file that is not there
		try{
			BufferedImage img = e.shared() ? e.from().rsrc.getImage(e.id(), e.type()) : session.work.getImage(e.id(), e.type());
			if(img!=null){
				int w = img.getWidth(), h = img.getHeight(), box = 32;
				double s = Math.min(1.0, Math.min(box/(double)w, box/(double)h));
				Image scaled = s<1 ? img.getScaledInstance(Math.max(1, (int)(w*s)), Math.max(1, (int)(h*s)), Image.SCALE_SMOOTH) : img;
				icon = new ImageIcon(scaled);
			}
		}catch(RuntimeException ignored){}
		if(icon==null) icon = NO_THUMB;
		thumbs.put(key, icon);
		return icon;
	}

	private void showStatus() {
		Entry e = list.getSelectedValue();
		if(e==null){ status.setText(International.t("{0} resources", model.size())+(session.isDirty() ? "  —  "+International.t("not saved yet") : "")); return; }
		String where = e.shared() ? International.t("from {0}", stackName(e.from()))+" — "+International.t("open it to copy it into this stack")
			: Rsrc.isExternalFile(e.filename()) ? e.filename() : International.t("in the stack's folder")+": "+e.filename();
		String refs = isIcon(e.type()) ? "  —  "+International.t("Buttons using it: {0}", iconUsers.getOrDefault(e.id(), 0))
			+" ("+International.t("scripts that set an icon by number or name are not counted")+")" : "";
		status.setText(where+refs);
	}

	// ------------------------------------------------------------------ actions

	private void open() {
		Entry e = list.getSelectedValue();
		if(e==null) return;
		if(e.shared()){
			//another stack's resource is edited as a copy in this stack (the other stack stays as it is)
			int c = JOptionPane.showConfirmDialog(this, International.t("{0} #{1} belongs to {2}. Copy it into this stack to edit it?", e.type(), e.id(), stackName(e.from())),
				International.t("Open"), JOptionPane.OK_CANCEL_OPTION);
			if(c!=JOptionPane.OK_OPTION) return;
			if(!copyIn(e)) return;
			refresh();
			select(e.type(), e.id());
			e = list.getSelectedValue();
			if(e==null) return;
		}
		if(ResEdit.isPictureType(e.type())) new IconEditor(PCARD.pc, session.work, e.type(), e.id());
		else typeWindow();
	}

	/** A copy of a resource of a stack in use goes into the working copy under the same type and ID. */
	boolean copyIn(Entry e) {
		Rsrc.rsrcClass r = e.from().rsrc.getResource1(e.id(), e.type());
		String path = e.from().rsrc.getFilePathAll(e.id(), e.type());
		if(r==null || path==null || !new java.io.File(path).exists()){ java.awt.Toolkit.getDefaultToolkit().beep(); return false; }
		try{
			String name = session.work.freeFileName(new java.io.File(path).getName(), null);
			ResEdit.copyFile(new java.io.File(path), session.work.fileToWrite(name));
			session.work.addResource(r.id, r.type, r.name, name, Integer.toString(r.hotsporleft), Integer.toString(r.hotsportop), r.optionInfo);
			return true;
		}catch(java.io.IOException ex){
			JOptionPane.showMessageDialog(this, ex.getMessage());
			return false;
		}
	}

	/** The type's own window (ResEdit), with the row chosen: duplicate, cut, copy, paste and the other editors are there. */
	private void typeWindow() {
		Entry e = list.getSelectedValue();
		String type = e!=null ? e.type() : (String)typeBox.getSelectedItem();
		if(type==null || type.equals(International.t("All"))){ new ResEditIndex(PCARD.pc); return; }
		ResEdit r = new ResEdit(PCARD.pc, type, null);
		if(e!=null && r.child!=null) r.child.selectIds(new int[]{e.id()});
	}

	private void importPicture() {
		JFileChooser chooser = new JFileChooser();
		chooser.setDialogTitle(International.t("Import Picture…"));
		if(PCARD.showFileChooser(chooser, PCARD.pc, false, false)!=JFileChooser.APPROVE_OPTION || chooser.getSelectedFile()==null) return;
		try{
			int id = MediaImport.addIcon(session.work, chooser.getSelectedFile(), session.work.getNewResourceId("ICON"));
			session.work.markChanged();
			refresh();
			typeBox.setSelectedItem("ICON");
			select("ICON", id);
		}catch(Exception ex){
			JOptionPane.showMessageDialog(this, International.t("The picture could not be imported.")+"\n"+ex.getMessage());
		}
	}

	private void renumber() {
		Entry e = list.getSelectedValue();
		if(e==null) return;
		if(e.shared()){ JOptionPane.showMessageDialog(this, International.t("{0} #{1} belongs to {2}. Copy it into this stack first.", e.type(), e.id(), stackName(e.from()))); return; }
		String answer = JOptionPane.showInputDialog(this, International.t("New ID for {0} #{1}:", e.type(), e.id()), Integer.toString(e.id()));
		if(answer==null) return;
		Integer typed = ResEdit.typedId(answer);
		if(typed!=null && typed==e.id()) return;
		if(ResEdit.idProblem(typed)!=null){ JOptionPane.showMessageDialog(this, ResEdit.idProblem(typed)); return; }
		int newId = typed;
		if(session.work.getResource1(newId, e.type())!=null){
			JOptionPane.showMessageDialog(this, International.t("{0} #{1} already exists.", e.type(), newId));
			return;
		}
		ArrayList<OButton> users = isIcon(e.type()) ? iconButtons(stack, e.id()) : new ArrayList<OButton>();
		boolean follow = false;
		if(!users.isEmpty()){
			String both = International.t("Change Both"), idOnly = International.t("Only the ID"), cancel = International.t("Cancel");
			int c = JOptionPane.showOptionDialog(this, International.t("{0} button(s) use this icon. Change them to the new ID too? The resources are saved first, so that the buttons never point to an icon the stack does not have.", users.size()),
				International.t("Change ID…"), JOptionPane.DEFAULT_OPTION, JOptionPane.QUESTION_MESSAGE, null, new Object[]{both, idOnly, cancel}, both);
			if(c==2 || c<0) return;
			follow = c==0;
		}
		Rsrc.rsrcClass r = session.work.getResource1(e.id(), e.type());
		session.work.setIdAndName(r, newId, r.name);
		if(follow){
			if(!session.save()) return; //the working copy keeps the new ID; the buttons are left as they are
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			for(OButton b : users) setIcon(b, newId);
			AuthoringUndo.commit(before);
		}
		refresh();
		select(e.type(), newId);
	}

	private void delete() {
		Entry e = list.getSelectedValue();
		if(e==null) return;
		if(e.shared()){ JOptionPane.showMessageDialog(this, International.t("{0} #{1} belongs to {2}. Copy it into this stack first.", e.type(), e.id(), stackName(e.from()))); return; }
		ArrayList<OButton> users = isIcon(e.type()) ? iconButtons(stack, e.id()) : new ArrayList<OButton>();
		boolean clear = false;
		if(!users.isEmpty()){
			String clearIt = International.t("Delete and Clear the Buttons' Icon"), keep = International.t("Delete Only"), cancel = International.t("Cancel");
			int c = JOptionPane.showOptionDialog(this, International.t("{0} button(s) use this icon. Delete it anyway? The resources are saved first when the buttons are cleared.", users.size()),
				International.t("Delete…"), JOptionPane.DEFAULT_OPTION, JOptionPane.WARNING_MESSAGE, null, new Object[]{clearIt, keep, cancel}, cancel);
			if(c==2 || c<0) return;
			clear = c==0;
		}
		else{
			int c = JOptionPane.showConfirmDialog(this, International.t("Delete {0} #{1}? It goes when the resources are saved.", e.type(), e.id()),
				International.t("Delete…"), JOptionPane.OK_CANCEL_OPTION);
			if(c!=JOptionPane.OK_OPTION) return;
		}
		session.work.deleteResource(e.type(), e.id());
		if(clear){
			if(!session.save()) return;
			AuthoringUndo.Snapshot before = AuthoringUndo.capture();
			for(OButton b : users) setIcon(b, 0);
			AuthoringUndo.commit(before);
		}
		refresh();
	}

	private void save() {
		if(session.isDirty()) session.save();
		refresh();
	}

	private static void setIcon(OButton b, int id) {
		b.icon = id;
		if(b.parent instanceof OCardBase){ ((OCardBase)b.parent).changed = true; if(((OCardBase)b.parent).stack!=null) ((OCardBase)b.parent).stack.changed = true; }
		OStack.userEdit();
		if(PCARD.pc.stack!=null && PCARD.pc.stack.curCard!=null && (b.parent==PCARD.pc.stack.curCard || b.parent==PCARD.pc.stack.curCard.bg)) OCard.reloadCurrentCard();
	}

	// ------------------------------------------------------------------ references

	/** The buttons of the stack (every card and background) whose icon is {@code id}. */
	static ArrayList<OButton> iconButtons(OStack stack, int id) {
		ArrayList<OButton> users = new ArrayList<OButton>();
		if(stack==null || id==0) return users;
		for(OCard c : stack.cdCacheList) if(c.stack==stack) for(OButton b : c.btnList) if(b.icon==id) users.add(b);
		for(OBackground g : stack.bgCacheList) if(g.stack==stack) for(OButton b : g.btnList) if(b.icon==id) users.add(b);
		return users;
	}

	/** How many buttons use each icon ID. */
	static HashMap<Integer,Integer> iconUsers(OStack stack) {
		HashMap<Integer,Integer> n = new HashMap<Integer,Integer>();
		if(stack==null) return n;
		for(OCard c : stack.cdCacheList) if(c.stack==stack) for(OButton b : c.btnList) if(b.icon!=0) n.merge(b.icon, 1, Integer::sum);
		for(OBackground g : stack.bgCacheList) if(g.stack==stack) for(OButton b : g.btnList) if(b.icon!=0) n.merge(b.icon, 1, Integer::sum);
		return n;
	}

	@Override public Dimension getMinimumSize(){ return new Dimension(200, 120); }
}
