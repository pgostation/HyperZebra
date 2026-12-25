import java.awt.Color;
import java.awt.Dimension;
import java.awt.FlowLayout;
import java.awt.event.ActionListener;
import javax.swing.BorderFactory;
import javax.swing.BoxLayout;
import javax.swing.JButton;
import javax.swing.JComboBox;
import javax.swing.JLabel;
import javax.swing.JOptionPane;
import javax.swing.JPanel;
import javax.swing.SwingUtilities;

/**
 * The translation settings (the launcher's Translation page; Translation, VMTranslation, StackTranslation): the language programs
 * ("Resource Translation…") and stacks (File > Translation Settings…) are translated into, the engine (named by what it is good for, with when to choose it under it), and what this computer can do - "not available" with the reason on a computer without the translators,
 * a language that still has to be downloaded (with a button for macOS's download sheet), Apple Intelligence turned off.
 */
final class GTranslationForm extends JPanel {
	private static final long serialVersionUID = 1L;
	final JComboBox<String> targetCombo, engineCombo;
	private final JLabel status = new JLabel(" ");
	/** When to choose the selected engine. */
	private final JLabel engineHelp = new JLabel(" ");
	private final JLabel pictureStatus = new JLabel(" ");
	private final JButton downloadTesseract = new JButton(International.t("Download Tesseract…")), tesseractLanguages = new JButton(International.t("Languages…"));
	private volatile boolean installing;
	private final JButton download = new JButton(GPreferencesDialog.dialogText("Download Languages…"));
	private final String[] targets = Translation.TARGETS;

	/** User-facing text of an engine choice. */
	static String engineLabel(String engine){
		switch(engine){
			case Translation.ENGINE_MIXED:return GPreferencesDialog.dialogText("Natural menu words (partly Apple Intelligence)");
			case Translation.ENGINE_LLM:return GPreferencesDialog.dialogText("Most natural, slow (all Apple Intelligence)");
			default:return GPreferencesDialog.dialogText("Recommended: fast (translation model)");
		}
	}
	/** An engine in a few words (translating ahead says which one is at work). */
	static String engineShortName(String engine){
		switch(engine){
			case Translation.ENGINE_MIXED:return GPreferencesDialog.dialogText("partly Apple Intelligence");
			case Translation.ENGINE_LLM:return "Apple Intelligence";
			default:return GPreferencesDialog.dialogText("translation model");
		}
	}
	/** When to choose an engine, in plain words (shown under the choice). */
	static String engineHelp(String engine){
		switch(engine){
			case Translation.ENGINE_MIXED:return GPreferencesDialog.dialogText("When menu and button words come out odd. Needs Apple Intelligence.");
			case Translation.ENGINE_LLM:return GPreferencesDialog.dialogText("Most natural, but slow; not for games. Needs Apple Intelligence.");
			default:return GPreferencesDialog.dialogText("Start with this. Fast, on any Mac.");
		}
	}

	GTranslationForm() {
		setLayout(new BoxLayout(this, BoxLayout.Y_AXIS));
		setAlignmentX(LEFT_ALIGNMENT);
		String reason = Translation.unavailableReason();
		boolean mac = Translation.osHasTranslators(); // elsewhere the engine and macOS's status are not shown at all

		//翻訳はMacアプリだけのものではない(スタックも翻訳表示できる)ので、Macアプリ設定とは別のページ。
		//プログラムはリソース翻訳(「リソース翻訳…」)、スタックはボタン名とフィールドの表示。ここは両方の既定値(個別設定で上書きできる)
		JLabel intro = new JLabel(GPreferencesDialog.wrap(GPreferencesDialog.dialogText(mac
			? "Programs are translated by Resource Translation… (their menus, dialogs and strings); stacks show their button names and fields translated (File > Translation Settings…). These are the defaults; a program or stack can have its own."
			: "Programs are translated by Resource Translation with AI Chat… (their menus, dialogs and strings); stacks show their button names and fields translated (File > Translation Settings…). These are the defaults; a program or stack can have its own.")));
		intro.setBorder(BorderFactory.createEmptyBorder(16, 16, 4, 16));
		intro.setAlignmentX(LEFT_ALIGNMENT);
		add(intro);

		JPanel row = GPreferencesDialog.row();
		row.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
		row.add(new JLabel(GPreferencesDialog.dialogText("Translate into:")));
		String[] names = new String[targets.length];
		int selected = 0;
		for(int i=0; i<targets.length; i++){ names[i] = Translation.languageName(targets[i]); if(targets[i].equals(TranslationSettings.translateTo68k)) selected = i; }
		targetCombo = new JComboBox<String>(names);
		targetCombo.setSelectedIndex(selected);
		row.add(targetCombo);
		add(row);

		//方式は選択肢の名前で「何がよくなるか」を示し、選んだ方式をいつ選ぶかを下に常に出す
		row = GPreferencesDialog.row();
		row.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
		row.add(new JLabel(GPreferencesDialog.dialogText("Engine:")));
		String[] engines = new String[Translation.ENGINES.length];
		int engine = 0;
		for(int i=0; i<engines.length; i++){ engines[i] = engineLabel(Translation.ENGINES[i]); if(Translation.ENGINES[i].equals(TranslationSettings.translateEngine68k)) engine = i; }
		engineCombo = new JComboBox<String>(engines);
		engineCombo.setSelectedIndex(engine);
		row.add(engineCombo);
		if(mac) add(row);
		JPanel helpRow = GPreferencesDialog.row();
		helpRow.setBorder(BorderFactory.createEmptyBorder(0, 16, 0, 16));
		engineHelp.setFont(engineHelp.getFont().deriveFont(engineHelp.getFont().getSize2D()-1f));
		helpRow.add(engineHelp);
		if(mac) add(helpRow);
		showEngineHelp();
		engineCombo.addActionListener(e -> showEngineHelp());

		JPanel statusRow = new JPanel(new FlowLayout(FlowLayout.LEFT)) {
			private static final long serialVersionUID = 1L;
			@Override public Dimension getMaximumSize() { return new Dimension(Integer.MAX_VALUE, getPreferredSize().height); }
		};
		statusRow.setAlignmentX(LEFT_ALIGNMENT);
		statusRow.setBorder(BorderFactory.createEmptyBorder(0, 16, 8, 16));
		status.setFont(status.getFont().deriveFont(status.getFont().getSize2D()-1f));
		statusRow.add(status);
		download.setVisible(false);
		download.addActionListener(e -> {
			String to = targets[targetCombo.getSelectedIndex()];
			Translation.prepare(to.startsWith("en") ? "ja" : "en", to);
		});
		statusRow.add(download);
		if(mac) add(statusRow);

		//絵の中の文字(PictureTranslation): Tesseractで読み、同じ翻訳で訳した写しを表示する。入っているかどうかと入れ方
		JPanel pictureRow = GPreferencesDialog.row();
		pictureRow.setBorder(BorderFactory.createEmptyBorder(4, 16, 0, 16));
		pictureRow.add(new JLabel(International.t("Text in pictures:")));
		JButton checkAgain = new JButton(International.t("Check Again"));
		pictureRow.add(checkAgain);
		//Tesseractは同梱しない: 後からダウンロードする(TesseractInstall)。言語データ(traineddata)も足せる
		downloadTesseract.setVisible(false);
		tesseractLanguages.setVisible(false);
		pictureRow.add(downloadTesseract);
		pictureRow.add(tesseractLanguages);
		add(pictureRow);
		downloadTesseract.addActionListener(e -> installTesseract());
		tesseractLanguages.addActionListener(e -> new GTesseractLanguagesDialog(SwingUtilities.getWindowAncestor(this), () -> refreshPictureStatus(true)).setVisible(true));
		JPanel pictureStatusRow = GPreferencesDialog.row();
		pictureStatusRow.setBorder(BorderFactory.createEmptyBorder(0, 16, 8, 16));
		pictureStatus.setFont(pictureStatus.getFont().deriveFont(pictureStatus.getFont().getSize2D()-1f));
		pictureStatusRow.add(pictureStatus);
		add(pictureStatusRow);
		checkAgain.addActionListener(e -> refreshPictureStatus(true));
		refreshPictureStatus(false);

		if(reason!=null){
			engineCombo.setEnabled(false); // the language still counts for Resource Translation with AI Chat…
			showStatus(GPreferencesDialog.wrap(GPreferencesDialog.dialogText("Not available:")+" "+GPreferencesDialog.dialogText(reason)+" "+International.t("Resource Translation with AI Chat… works without it.")), true);
		}else{
			ActionListener refresh = e -> refreshStatus();
			targetCombo.addActionListener(refresh); engineCombo.addActionListener(refresh);
			refreshStatus();
		}
	}

	/** Calls {@code l} when anything changes (the live form of the launcher stores at once). */
	void addChangeListener(ActionListener l) { targetCombo.addActionListener(l); engineCombo.addActionListener(l); }

	void apply() {
		boolean on = TranslationSettings.translate68k; // not shown: a program uses its translated resources when its own setting turns them on
		String to = targets[targetCombo.getSelectedIndex()], engine = Translation.unavailableReason()!=null ? TranslationSettings.translateEngine68k : Translation.ENGINES[engineCombo.getSelectedIndex()];
		if(on!=TranslationSettings.translate68k || !to.equals(TranslationSettings.translateTo68k) || !engine.equals(TranslationSettings.translateEngine68k)) PCARD.setTranslation68k(on, to, engine);
	}

	/** Whether tesseract is here to read the text in pictures (PictureTranslation), found on another thread. */
	private void refreshPictureStatus(boolean again) {
		pictureStatus.setText(GPreferencesDialog.dialogText("Checking…"));
		pictureStatus.setForeground(Color.GRAY);
		Thread t = new Thread(() -> {
			String[] s = PictureTranslation.status(again);
			boolean found = PictureOcr.executable()!=null, modern = found && PictureOcr.modern();
			SwingUtilities.invokeLater(() -> {
				if(installing) return;
				pictureStatus.setText(GPreferencesDialog.wrap(s[0]!=null ? s[0] : s[1]));
				pictureStatus.setForeground(s[0]!=null ? new Color(0xb0, 0x40, 0x00) : Color.GRAY);
				downloadTesseract.setVisible(!found && TesseractInstall.canDownload());
				tesseractLanguages.setVisible(modern);
				revalidate();
				if(again){ StackTranslation.settingsChanged(); StackSpace.othersTranslationChanged(); } // a stack shown draws its pictures with what was found
			});
		}, "Tesseract status");
		t.setDaemon(true); t.start();
	}

	/** Downloads Tesseract (TesseractInstall), after saying what and from where. */
	private void installTesseract() {
		String what = TesseractInstall.windows()
			? International.t("The Tesseract OCR installer of UB Mannheim (Apache License 2.0, {0}) is downloaded from GitHub and opened. Then English and Japanese language data are downloaded.", TesseractInstall.programSize())
			: International.t("Tesseract OCR {0} (Apache License 2.0; built by HyperZebra from the unmodified sources, {1}) is downloaded from GitHub into HyperZebra's state folder, with English and Japanese language data.", TesseractInstall.MAC_VERSION, TesseractInstall.programSize());
		if(JOptionPane.showConfirmDialog(this, GPreferencesDialog.wrap(what), International.t("Download Tesseract…"), JOptionPane.OK_CANCEL_OPTION, JOptionPane.QUESTION_MESSAGE)!=JOptionPane.OK_OPTION) return;
		installing = true;
		downloadTesseract.setEnabled(false);
		pictureStatus.setForeground(Color.GRAY);
		Thread t = new Thread(() -> {
			String problem = TesseractInstall.installProgram(new Downloads.Progress() {
				@Override public void report(String text, double fraction) {
					SwingUtilities.invokeLater(() -> pictureStatus.setText(fraction>=0 ? text+" "+(int)Math.round(fraction*100)+"%" : text));
				}
				@Override public boolean cancelled() { return !isDisplayable(); }
			});
			SwingUtilities.invokeLater(() -> {
				installing = false;
				downloadTesseract.setEnabled(true);
				if(problem!=null) JOptionPane.showMessageDialog(this, GPreferencesDialog.wrap(problem), International.t("Download Tesseract…"), JOptionPane.WARNING_MESSAGE);
				refreshPictureStatus(true);
			});
		}, "Tesseract download");
		t.setDaemon(true); t.start();
	}

	private void showEngineHelp() {
		engineHelp.setText(GPreferencesDialog.wrap(engineHelp(Translation.ENGINES[engineCombo.getSelectedIndex()])));
	}

	private int refreshes;
	/** What the translators can do for the chosen language and engine, asked of the helper on another thread. */
	private void refreshStatus() {
		final int ticket = ++refreshes;
		final String to = targets[targetCombo.getSelectedIndex()], engine = Translation.ENGINES[engineCombo.getSelectedIndex()];
		showStatus(GPreferencesDialog.dialogText("Checking…"), false);
		Thread t = new Thread(() -> {
			Translation.Status s = Translation.status(to.startsWith("en") ? "ja" : "en", to);
			SwingUtilities.invokeLater(() -> { if(ticket==refreshes) showStatus(s, to, engine); });
		}, "Translation status");
		t.setDaemon(true); t.start();
	}
	private void showStatus(Translation.Status s, String to, String engine) {
		download.setVisible(false);
		if(s==null){ showStatus(GPreferencesDialog.dialogText("The translation helper does not answer."), true); return; }
		StringBuilder b = new StringBuilder();
		boolean problem = false;
		String language = Translation.languageName(to);
		switch(s.translation){
			case "installed":
				b.append(language).append(": ").append(GPreferencesDialog.dialogText("ready"));
				if(s.fastMissing()){ b.append(" (").append(GPreferencesDialog.dialogText("the fast model is not downloaded: translating is slow")).append(")"); download.setVisible(true); problem = true; }
				break;
			case "supported": b.append(language).append(": ").append(GPreferencesDialog.dialogText("the language has to be downloaded")); download.setVisible(true); problem = true; break;
			default: b.append(language).append(": ").append(GPreferencesDialog.dialogText("not supported by the translator")); problem = true; break;
		}
		if(!engine.equals(Translation.ENGINE_TRANSLATION)){
			b.append(" / Apple Intelligence: ");
			switch(s.llm){
				case "available": b.append(GPreferencesDialog.dialogText("ready")); break;
				case "appleIntelligenceNotEnabled": b.append(GPreferencesDialog.dialogText("turned off in System Settings (the translation model is used)")); problem = true; break;
				case "deviceNotEligible": b.append(GPreferencesDialog.dialogText("not available on this Mac (the translation model is used)")); problem = true; break;
				case "modelNotReady": b.append(GPreferencesDialog.dialogText("still downloading (the translation model is used)")); problem = true; break;
				default: b.append(GPreferencesDialog.dialogText("not available (the translation model is used)")); problem = true; break;
			}
		}
		showStatus(b.toString(), problem);
	}
	private void showStatus(String text, boolean problem) {
		status.setText(text);
		status.setForeground(problem ? new Color(0xb0, 0x40, 0x00) : Color.GRAY);
	}
}
