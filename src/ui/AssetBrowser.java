import java.awt.BorderLayout;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.io.File;
import java.util.ArrayList;
import java.util.List;

import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.ButtonGroup;
import javax.swing.DefaultCellEditor;
import javax.swing.ImageIcon;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JDialog;
import javax.swing.JFileChooser;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.JRadioButton;
import javax.swing.JScrollPane;
import javax.swing.JSplitPane;
import javax.swing.JTable;
import javax.swing.JTextArea;
import javax.swing.JTextField;
import javax.swing.ListSelectionModel;
import javax.swing.table.AbstractTableModel;

/**
 * The import window for packages of assets (ENGINE-ASSETS-SPEC-ja.md §8): the package's files with their kind and the licence
 * its documents say, which ones to take in (a file whose licence keeps it out of an open stack, or whose licence is not known
 * yet, cannot be ticked until its licence is chosen), a preview of a picture or the licence document, where they go (the
 * card's or the background's 3D space) and where the package came from. Import takes them in and shows the report.
 */
final class AssetBrowser extends JDialog {
	private static final long serialVersionUID = 1L;

	private final EnginePackage pkg;
	private final List<Row> rows=new ArrayList<>();
	private final Model model=new Model();
	private final JTable table=new JTable(model);
	private final JLabel picture=new JLabel();
	private final JTextArea document=new JTextArea();
	private final JRadioButton toCard=new JRadioButton(International.t("The card's 3D space"),true);
	private final JRadioButton toBackground=new JRadioButton(International.t("The background's 3D space"));
	private final JTextField origin=new JTextField(24);
	/** Tiled and LDtk maps drawn into card pictures (as before tile layers), not tile layers */
	private final javax.swing.JCheckBox baked=new javax.swing.JCheckBox(International.t("Draw tile maps into the card picture"));

	private static final class Row {
		final EnginePackage.Entry entry;
		boolean take;
		String license;
		Row(EnginePackage.Entry e){ entry=e; license=e.license.license; take=e.takenIn()&&allowed(license); }
		String klass(){ return AssetLicenses.classOf(license); }
	}
	private static boolean allowed(String license){
		String k=AssetLicenses.classOf(license);
		return !k.equals(AssetLicenses.NOT_TAKEN)&&!k.equals(AssetLicenses.UNKNOWN);
	}

	/** File ▸ Import Game Assets…: chooses a package and opens the window for it */
	static void choose(){
		if(PCARD.pc==null||PCARD.pc.stack==null||PCARD.pc.stack.curCard==null)return;
		JFileChooser c=new JFileChooser();
		c.setFileSelectionMode(JFileChooser.FILES_AND_DIRECTORIES);
		c.setDialogTitle(International.t("Import Game Assets"));
		c.setFileFilter(new javax.swing.filechooser.FileFilter(){
			@Override public boolean accept(File f){ return f.isDirectory()||EnginePackage.isPackage(f); }
			@Override public String getDescription(){ return International.t("Asset packages (.unitypackage, .zip, Godot or Unity project folders)"); }
		});
		if(c.showOpenDialog(PCARD.pc)!=JFileChooser.APPROVE_OPTION)return;
		open(c.getSelectedFile());
	}

	/** A package dropped on the card window: a .unitypackage or a Godot or Unity project folder (true: it was one) */
	static boolean dropped(List<File> files){
		if(files.size()!=1)return false;
		File f=files.get(0);
		if(!(f.isFile()&&f.getName().toLowerCase().endsWith(".unitypackage"))&&!EnginePackage.isProjectFolder(f))return false;
		java.awt.EventQueue.invokeLater(()->open(f));
		return true;
	}

	static void open(File f){
		if(PCARD.pc==null||PCARD.pc.stack==null||PCARD.pc.stack.curCard==null)return;
		if(PCARD.pc.stack.cantModify){ JOptionPane.showMessageDialog(PCARD.pc,International.t("This stack can't be modified")); return; }
		EnginePackage pkg;
		PCARD.pc.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		try{ pkg=EnginePackage.open(f); }
		catch(java.io.IOException|RuntimeException e){
			JOptionPane.showMessageDialog(PCARD.pc,International.t("Cannot read the package: {0}",String.valueOf(e.getMessage())));
			return;
		}finally{ PCARD.pc.setCursor(java.awt.Cursor.getDefaultCursor()); }
		AssetBrowser b=new AssetBrowser(pkg);
		try{ b.setVisible(true); }
		finally{ pkg.close(); }
	}

	private AssetBrowser(EnginePackage pkg){
		super(PCARD.pc,International.t("Import Game Assets"),true);
		setDefaultCloseOperation(DISPOSE_ON_CLOSE);
		this.pkg=pkg;
		for(EnginePackage.Entry e:pkg.entries)rows.add(new Row(e));

		JPanel top=new JPanel(new BorderLayout());
		String kind=switch(pkg.kind){
			case UNITY_PACKAGE -> International.t("Unity package");
			case UNITY_PROJECT -> International.t("Unity project");
			case GODOT_PROJECT -> International.t("Godot project");
			default -> International.t("Asset pack");
		};
		top.add(new JLabel(pkg.name+" — "+kind+" — "+International.t("{0} files",pkg.entries.size())),BorderLayout.WEST);
		top.setBorder(BorderFactory.createEmptyBorder(8,8,4,8));

		table.setSelectionMode(ListSelectionModel.SINGLE_SELECTION);
		table.setRowHeight(Math.max(table.getRowHeight(),20));
		JComboBox<String> licenses=new JComboBox<>();
		for(String[] c:AssetLicenses.CHOICES)licenses.addItem(c[0]);
		licenses.setEditable(true);
		table.getColumnModel().getColumn(3).setCellEditor(new DefaultCellEditor(licenses));
		int[] widths={36,300,70,170,40,260};
		for(int i=0;i<widths.length;i++)table.getColumnModel().getColumn(i).setPreferredWidth(widths[i]);
		table.getSelectionModel().addListSelectionListener(e->{ if(!e.getValueIsAdjusting())preview(); });

		document.setEditable(false);
		document.setLineWrap(true);
		document.setWrapStyleWord(true);
		JPanel side=new JPanel(new BorderLayout());
		side.add(picture,BorderLayout.NORTH);
		side.add(new JScrollPane(document),BorderLayout.CENTER);
		side.setPreferredSize(new Dimension(280,360));
		JSplitPane split=new JSplitPane(JSplitPane.HORIZONTAL_SPLIT,new JScrollPane(table),side);
		split.setResizeWeight(1);

		JPanel bottom=new JPanel();
		bottom.setLayout(new BoxLayout(bottom,BoxLayout.Y_AXIS));
		JPanel where=new JPanel(new FlowLayout(FlowLayout.LEFT));
		ButtonGroup g=new ButtonGroup(); g.add(toCard); g.add(toBackground);
		where.add(new JLabel(International.t("Into:"))); where.add(toCard); where.add(toBackground);
		baked.setToolTipText(International.t("For older HyperZebras: the map does not scroll"));
		boolean maps=false;
		for(EnginePackage.Entry e:pkg.entries) if(e.type.equals("tilemap")) maps=true;
		if(maps) where.add(baked);
		JPanel from=new JPanel(new FlowLayout(FlowLayout.LEFT));
		from.add(new JLabel(International.t("Where it came from:"))); from.add(origin);
		JLabel note=new JLabel(International.t("HyperZebra only shows what the licences seem to say: you decide. This is not legal advice."));
		note.setFont(note.getFont().deriveFont(note.getFont().getSize2D()-1f));
		JPanel notePanel=new JPanel(new FlowLayout(FlowLayout.LEFT)); notePanel.add(note);
		JPanel buttons=new JPanel(new FlowLayout(FlowLayout.RIGHT));
		JButton cancel=new JButton(International.t("Cancel")),ok=new JButton(International.t("Import"));
		cancel.addActionListener(e->dispose());
		ok.addActionListener(e->importChosen());
		buttons.add(cancel); buttons.add(ok);
		getRootPane().setDefaultButton(ok);
		bottom.add(where); bottom.add(from); bottom.add(notePanel); bottom.add(buttons);

		JPanel all=new JPanel(new BorderLayout());
		all.add(top,BorderLayout.NORTH);
		all.add(split,BorderLayout.CENTER);
		all.add(bottom,BorderLayout.SOUTH);
		setContentPane(all);
		setSize(1000,620);
		setLocationRelativeTo(PCARD.pc);
		if(!rows.isEmpty())table.setRowSelectionInterval(0,0);
	}

	private void preview(){
		int i=table.getSelectedRow();
		picture.setIcon(null);
		if(i<0||i>=rows.size()){ document.setText(""); return; }
		Row r=rows.get(i);
		if(r.entry.type.equals("texture")){
			try{
				java.awt.image.BufferedImage img=MediaFiles.readPicture(pkg.file(r.entry.path));
				if(img!=null){
					int w=img.getWidth(),h=img.getHeight(),most=256;
					double k=Math.min(1,Math.min(most/(double)w,most/(double)h));
					picture.setIcon(new ImageIcon(img.getScaledInstance(Math.max(1,(int)(w*k)),Math.max(1,(int)(h*k)),java.awt.Image.SCALE_SMOOTH)));
				}
			}catch(java.io.IOException|RuntimeException e){ /* no preview */ }
		}
		StringBuilder b=new StringBuilder();
		b.append(r.entry.path).append('\n');
		if(!r.entry.notTaken.isEmpty())b.append(International.t(r.entry.notTaken)).append('\n');
		if(!r.entry.license.reason.isEmpty())b.append(International.t("Found by: {0}",r.entry.license.reason)).append('\n');
		if(!r.entry.author.isEmpty())b.append(International.t("Author: {0}",r.entry.author)).append('\n');
		if(!r.entry.licenseFile.isEmpty()){
			b.append('\n').append(r.entry.licenseFile).append(":\n");
			String t=pkg.licenseTexts.get(r.entry.licenseFile);
			b.append(t==null?"":t.length()>20000?t.substring(0,20000)+"…":t);
		}else b.append('\n').append(International.t("No licence document came with this file: choose its licence."));
		document.setText(b.toString());
		document.setCaretPosition(0);
	}

	private void importChosen(){
		if(table.isEditing())table.getCellEditor().stopCellEditing();
		List<EngineAssetImport.Choice> choices=new ArrayList<>();
		for(Row r:rows){
			if(!r.take||!r.entry.takenIn()||!allowed(r.license))continue;
			EngineAssetImport.Choice c=new EngineAssetImport.Choice(r.entry);
			c.license=r.license;
			c.origin=origin.getText().trim();
			choices.add(c);
		}
		if(choices.isEmpty()){ JOptionPane.showMessageDialog(this,International.t("Tick the files to take in.")); return; }
		EngineAssetImport.Report rep;
		AuthoringUndo.Snapshot before=AuthoringUndo.capture();
		setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.WAIT_CURSOR));
		try{ rep=EngineAssetImport.run(pkg,choices,PCARD.pc.stack.curCard,toBackground.isSelected(),baked.isSelected()); }
		finally{ AuthoringUndo.commit(before); setCursor(java.awt.Cursor.getDefaultCursor()); }
		dispose();
		OCard.reloadCurrentCard();
		JTextArea out=new JTextArea(rep.text(),16,70);
		out.setEditable(false);
		JOptionPane.showMessageDialog(PCARD.pc,new JScrollPane(out),International.t("Import Game Assets"),JOptionPane.INFORMATION_MESSAGE);
	}

	private final class Model extends AbstractTableModel {
		private static final long serialVersionUID = 1L;
		private final String[] names={"",International.t("File"),International.t("Kind"),International.t("Licence"),International.t("Class"),International.t("Note")};
		@Override public int getRowCount(){ return rows.size(); }
		@Override public int getColumnCount(){ return names.length; }
		@Override public String getColumnName(int c){ return names[c]; }
		@Override public Class<?> getColumnClass(int c){ return c==0?Boolean.class:String.class; }
		@Override public boolean isCellEditable(int r,int c){
			Row row=rows.get(r);
			if(c==0)return row.entry.takenIn()&&allowed(row.license);
			return c==3&&row.entry.takenIn();
		}
		@Override public Object getValueAt(int r,int c){
			Row row=rows.get(r);
			switch(c){
				case 0: return row.take&&row.entry.takenIn()&&allowed(row.license);
				case 1: return row.entry.path;
				case 2: return International.t(row.entry.type);
				case 3: return row.license;
				case 4: return row.klass();
				default:
					if(!row.entry.takenIn())return International.t(row.entry.notTaken);
					if(row.klass().equals(AssetLicenses.NOT_TAKEN))return International.t("Its licence keeps it out of an open stack");
					if(row.klass().equals(AssetLicenses.UNKNOWN))return International.t("Choose its licence");
					if(row.klass().equals(AssetLicenses.SPREADS))return International.t("Its terms may spread to the whole stack");
					if(row.klass().equals(AssetLicenses.NONCOMMERCIAL))return International.t("No commercial use");
					if(row.klass().equals(AssetLicenses.CREDIT))return International.t("Credit needed");
					return "";
			}
		}
		@Override public void setValueAt(Object v,int r,int c){
			Row row=rows.get(r);
			if(c==0)row.take=Boolean.TRUE.equals(v);
			if(c==3){
				row.license=String.valueOf(v).trim();
				row.take=row.entry.takenIn()&&allowed(row.license);
			}
			fireTableRowsUpdated(r,r);
		}
	}
}
