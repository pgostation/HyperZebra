import java.awt.Cursor;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

import javax.swing.JFileChooser;

/**
 * File menu "Export for Web…" on the desktop (WebExport writes the folder): the save dialog and its choices, the window
 * that shows how far compiling the scripts is, the download of the script compiler, and the test server's window.
 */
final class WebExportDialog {
	private WebExportDialog() {}

	/** The choices made the last time (the next export starts with them) */
	private static boolean lastMenuBar = true, lastCompile = true, lastApp = true, lastHandPad = false, lastLater = true;

	/** The dialog's VR rows (Export for Web): the ways a headset may show the stack's 3D, and the hand pad */
	static final class XrChoice {
		static final String[] WAYS = {"vr,ar", "vr", "ar", ""};
		final javax.swing.JComboBox<String> way;
		final javax.swing.JCheckBox handPad;
		XrChoice(International intl, String own, boolean pad) {
			way = new javax.swing.JComboBox<>(new String[]{intl.getDialogText("VR and AR"), intl.getDialogText("VR only"),
				intl.getDialogText("AR only (the room seen through)"), intl.getDialogText("None")});
			way.setSelectedIndex(Math.max(0, java.util.Arrays.asList(WAYS).indexOf(own)));
			way.setToolTipText(intl.getDialogText("For a stack with 3D: the buttons the page shows on a VR headset, on every card"));
			handPad = new javax.swing.JCheckBox(intl.getDialogText("Offer the hand pad in VR (手のパッド)"), pad);
			handPad.setToolTipText(intl.getDialogText("A button on the VR bar: the left hand closed and its thumb moved is the stick, the right thumb on the middle, ring or little finger buttons 1, 2, 3"));
			way.addActionListener(e -> handPad.setEnabled(!xr().isEmpty()));
			handPad.setEnabled(!xr().isEmpty());
		}
		String xr() { return WAYS[Math.max(0, way.getSelectedIndex())]; }
		void addTo(javax.swing.JPanel checks) {
			javax.swing.JPanel row = new javax.swing.JPanel(new java.awt.BorderLayout(6, 0));
			row.add(new javax.swing.JLabel(PCARD.pc.intl.getDialogText("VR headsets:")), java.awt.BorderLayout.WEST);
			row.add(way, java.awt.BorderLayout.CENTER);
			checks.add(row);
			checks.add(handPad);
		}
	}

	/** The menu command: asks for the new folder's name and place (and whether the page has the menu bar), writes it, says what was done */
	static void exportFromMenu() {
		OStack stack = PCARD.pc == null ? null : PCARD.pc.stack;
		if (stack == null || stack.file == null) return;
		International intl = PCARD.pc.intl;
		File player = WebExport.playerFolder();
		if (player == null) {
			new GDialog(PCARD.pc, intl.getDialogText("The web player is not in this copy of HyperZebra.") + "\r"
				+ intl.getDialogText("It belongs in the folder Support Files/WebPlayer beside the application."), null, "OK", null, null);
			return;
		}
		if (PCARD.pc.tool != null) PaintTool.saveCdPictures();
		JFileChooser chooser = new JFileChooser();
		File suggestedDirectory = GMenuBrowse.stackChooserDirectory(stack.file);
		if (suggestedDirectory != null) chooser.setCurrentDirectory(suggestedDirectory);
		String name = stack.name == null || stack.name.isEmpty() ? "Untitled" : stack.name.replace('/', '_').replace(':', '_');
		chooser.setSelectedFile(new File(name + " Web"));
		chooser.setDialogTitle(intl.getDialogText("Export for Web"));
		chooser.setDialogType(JFileChooser.SAVE_DIALOG);
		chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
		javax.swing.JCheckBox menuBar = new javax.swing.JCheckBox(intl.getDialogText("Show the menu bar on the page"), lastMenuBar);
		// the scripts compiled ahead of time into the page's player (WebAotBuild): faster, the same results; the export takes longer
		boolean canCompile = WebAotBuild.available(player, false) || WebAotBuild.available(player, true);
		javax.swing.JCheckBox compile = new javax.swing.JCheckBox(intl.getDialogText("Compile the scripts (faster in the browser)"), lastCompile && canCompile);
		compile.setEnabled(canCompile);
		// an optional part of the distribution (jpackage.sh --with-web-compiler): Support Files/WebPlayer/compiler
		if (!canCompile) compile.setToolTipText(intl.getDialogText("Needs the script compiler, which this copy does not have"));
		javax.swing.JPanel accessory = new javax.swing.JPanel(new java.awt.BorderLayout());
		accessory.setBorder(javax.swing.BorderFactory.createEmptyBorder(8, 12, 8, 8));
		javax.swing.JPanel checks = new javax.swing.JPanel(new java.awt.GridLayout(0, 1));
		checks.add(menuBar);
		checks.add(compile);
		// the game pad a phone or tablet shows (it has no keyboard): the keys the stack reads as they are held, found in it, or
		// the ones the author chooses (a stack whose external reads the keyboard itself names none: the arrows, Space and Return
		// are only a guess), typed as their names or pressed; empty: no game pad. Remembered for this stack
		List<String> found = foundGamepadKeys(stack);
		String keptKeys = keptGamepadKeys(stack);
		javax.swing.JTextField padKeys = new javax.swing.JTextField(keptKeys != null ? keptKeys : String.join(", ", found), 16);
		padKeys.setToolTipText(intl.getDialogText("up, down, left, right, space, return, shift, option, command, control, a letter or digit; empty: no game pad"));
		javax.swing.JToggleButton press = new javax.swing.JToggleButton(intl.getDialogText("Press Keys…"));
		press.setToolTipText(intl.getDialogText("Press the keys to add them; click again when done"));
		java.awt.KeyEventDispatcher recorder = e -> {
			if (!press.isSelected()) return false;
			if (e.getID() == java.awt.event.KeyEvent.KEY_PRESSED) {
				String t = gamepadToken(e);
				if (t != null) {
					List<String> now = new ArrayList<>(WebExport.parseGamepadKeys(padKeys.getText()));
					if (!now.contains(t)) { now.add(t); padKeys.setText(String.join(", ", now)); }
				}
			}
			return true; // (no key reaches the dialog while the keys are pressed: Escape, Return, Command-letters are keys too)
		};
		java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().addKeyEventDispatcher(recorder);
		press.addActionListener(e -> press.setText(press.isSelected() ? intl.getDialogText("Done") : intl.getDialogText("Press Keys…")));
		javax.swing.JPanel padRow = new javax.swing.JPanel(new java.awt.BorderLayout(6, 0));
		padRow.add(padKeys, java.awt.BorderLayout.CENTER);
		padRow.add(press, java.awt.BorderLayout.EAST);
		checks.add(new javax.swing.JLabel(intl.getDialogText("Game pad keys (phones and tablets):")));
		checks.add(padRow);
		// an app for phones (INPUT-TOUCH-PWA-SPEC-ja.md §5): a home screen icon, offline, a new version offered; the screen's
		// orientation is the stack's (a wide card suggests landscape)
		// the big pictures, sounds and 3D models the first card does not use come while the stack plays (WebLater): it starts sooner
		javax.swing.JCheckBox later = new javax.swing.JCheckBox(intl.getDialogText("Download big files while the stack plays (starts sooner)"), lastLater);
		later.setToolTipText(intl.getDialogText("Pictures, sounds and 3D models the first card does not use are put beside the stack and downloaded after it has started"));
		checks.add(later);
		javax.swing.JCheckBox app = new javax.swing.JCheckBox(intl.getDialogText("Make it an app for phones (works offline)"), lastApp);
		checks.add(app);
		String[] ways = {"any", "landscape", "portrait"};
		String[] wayNames = {intl.getDialogText("Any orientation"), intl.getDialogText("Landscape"), intl.getDialogText("Portrait")};
		javax.swing.JComboBox<String> way = new javax.swing.JComboBox<>(wayNames);
		String own = stack.orientation == null || stack.orientation.isEmpty() ? (stack.width > stack.height * 1.15 ? "landscape" : "any") : stack.orientation;
		way.setSelectedIndex(java.util.Arrays.asList(ways).indexOf(own));
		javax.swing.JPanel wayRow = new javax.swing.JPanel(new java.awt.BorderLayout(6, 0));
		wayRow.add(new javax.swing.JLabel(intl.getDialogText("Screen:")), java.awt.BorderLayout.WEST);
		wayRow.add(way, java.awt.BorderLayout.CENTER);
		checks.add(wayRow);
		app.addActionListener(e -> way.setEnabled(app.isSelected()));
		way.setEnabled(app.isSelected());
		// a stack with 3D in a VR headset (xr.js): the ways offered, and the hand pad (a 手のパッド button on the VR bar)
		XrChoice xrChoice = new XrChoice(intl, WebExport.xrOf(stack), lastHandPad);
		xrChoice.addTo(checks);
		// a release without the compiler can download it (the one built with its player: WebAotBuild.download)
		WebAotBuild.Download download = canCompile ? null : WebAotBuild.download(player);
		if (download != null) {
			javax.swing.JButton get = new javax.swing.JButton(International.t("Download the Script Compiler ({0})…", download.sizeText()));
			get.addActionListener(e -> downloadCompiler(get, player, () -> {
				compile.setEnabled(true);
				compile.setSelected(true);
				compile.setToolTipText(null);
				get.setVisible(false);
			}));
			checks.add(get);
		}
		// the official extensions (Box2D…): on for one the stack declares; one its scripts seem to use without declaring it is
		// on too and marked, so that it is not left out by mistake. The choice is the stack's declaration (Extensions.declare)
		java.util.Map<Extensions.Info, javax.swing.JCheckBox> extensionBoxes = new java.util.LinkedHashMap<>();
		String scripts = WebExport.stackScripts(stack);
		for (Extensions.Info info : Extensions.ALL) {
			boolean declared = Extensions.declares(stack, info), used = Extensions.mentionedIn(scripts).contains(info), data = WebExport.holdsData(stack, info);
			if (!declared && !used && !data) continue;
			String label = International.t("Include {0} (official extension)", info.shownName());
			if (!declared) label += " " + intl.getDialogText(used ? "(the scripts use it)" : "(the stack uses it)");
			javax.swing.JCheckBox box = new javax.swing.JCheckBox(label, true);
			box.setToolTipText(intl.getDialogText(info.builtIn()
				? "Left out, the player is smaller when the scripts are compiled, the stack's calls of it are errors in the browser and its data does nothing there"
				: "Left out, the page is smaller and the stack's calls of it are errors in the browser"));
			extensionBoxes.put(info, box);
			checks.add(box);
		}
		accessory.add(checks, java.awt.BorderLayout.NORTH);
		chooser.setAccessory(accessory);
		int answer;
		try {
			answer = PCARD.showFileChooser(chooser, PCARD.pc, true, false);
		} finally {
			java.awt.KeyboardFocusManager.getCurrentKeyboardFocusManager().removeKeyEventDispatcher(recorder);
		}
		if (answer != JFileChooser.APPROVE_OPTION) return;
		lastMenuBar = menuBar.isSelected();
		if (canCompile) lastCompile = compile.isSelected();
		WebExport.Options options = new WebExport.Options();
		options.menuBar = lastMenuBar;
		lastApp = app.isSelected();
		options.pwa = lastApp;
		options.later = lastLater = later.isSelected();
		if (lastApp) {
			String chosen = ways[Math.max(0, way.getSelectedIndex())];
			String kept = chosen.equals("any") ? "" : chosen;
			if (!kept.equals(stack.orientation == null ? "" : stack.orientation)) { stack.orientation = kept; stack.changed = true; } // (the stack's: the next export starts with it)
		}
		options.compileScripts = canCompile && compile.isSelected();
		options.xr = xrChoice.xr();
		options.handPad = lastHandPad = xrChoice.handPad.isSelected();
		List<String> chosen = WebExport.parseGamepadKeys(padKeys.getText());
		// (the keys as found: found again with the other stacks it takes along; the author's own: kept for the next export)
		keepGamepadKeys(stack, chosen.equals(found) ? null : String.join(", ", chosen));
		options.gamepad = chosen.equals(found) ? null : chosen;
		for (var e : extensionBoxes.entrySet()) Extensions.declare(stack, e.getKey(), e.getValue().isSelected());
		File out = chooser.getSelectedFile();
		if (out == null) return;
		if (out.exists()) {
			new GDialog(PCARD.pc, intl.getDialogText("A file or folder with that name already exists. Choose another name.") + "\r" + out.getPath(), null, "OK", null, null);
			return;
		}
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		try {
			List<String> notes = options.compileScripts ? exportWithProgress(stack, player, out, options) : WebExport.export(stack, player, out, options);
			StringBuilder m = new StringBuilder(intl.getDialogText("The stack was exported for the web."));
			m.append('\r').append(out.getPath());
			m.append('\r').append(intl.getDialogText("Put the folder on a web server and open index.html there (opened as a file, it does not run)."));
			for (String n : notes) m.append('\r').append("• ").append(n);
			String tryIt = intl.getDialogText("Try in Browser");
			if (tryIt.equals(GDialog.exported(PCARD.pc, m.toString(), out, tryIt))) startTestServer(out);
		} catch (IOException e) {
			new GDialog(PCARD.pc, intl.getDialogText("Could not export the stack for the web.") + "\r" + e.getMessage(), null, "OK", null, null);
		} finally {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
		}
	}

	/** Downloads the script compiler while a window shows how far it is (with Cancel); then done on the event thread, or says why not */
	private static void downloadCompiler(java.awt.Component near, File player, Runnable done) {
		java.awt.Window owner = javax.swing.SwingUtilities.getWindowAncestor(near);
		javax.swing.JDialog window = new javax.swing.JDialog(owner, International.t("Script Compiler"), java.awt.Dialog.ModalityType.DOCUMENT_MODAL);
		window.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
		javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 10));
		panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(16, 20, 16, 20));
		javax.swing.JLabel label = new javax.swing.JLabel(International.t("Downloading the script compiler…"));
		javax.swing.JProgressBar bar = new javax.swing.JProgressBar(0, 1000);
		bar.setIndeterminate(true);
		bar.setPreferredSize(new java.awt.Dimension(360, bar.getPreferredSize().height));
		javax.swing.JButton cancel = new javax.swing.JButton(International.t("Cancel"));
		boolean[] cancelled = {false};
		cancel.addActionListener(e -> { cancelled[0] = true; cancel.setEnabled(false); });
		javax.swing.JPanel buttons = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT, 0, 0));
		buttons.add(cancel);
		panel.add(label, java.awt.BorderLayout.NORTH);
		panel.add(bar, java.awt.BorderLayout.CENTER);
		panel.add(buttons, java.awt.BorderLayout.SOUTH);
		window.setContentPane(panel);
		window.pack();
		window.setResizable(false);
		window.setLocationRelativeTo(owner);
		String[] problem = new String[1];
		Thread t = new Thread(() -> {
			try {
				problem[0] = WebAotBuild.install(player, new Downloads.Progress() {
					public void report(String text, double fraction) {
						javax.swing.SwingUtilities.invokeLater(() -> {
							label.setText(text);
							bar.setIndeterminate(fraction < 0);
							if (fraction >= 0) bar.setValue((int) Math.round(fraction * 1000));
						});
					}
					public boolean cancelled() { return cancelled[0]; }
				});
			} catch (RuntimeException e) {
				problem[0] = e.toString();
			} finally {
				javax.swing.SwingUtilities.invokeLater(window::dispose);
			}
		}, "web-compiler-download");
		t.start();
		window.setVisible(true); //until the download has disposed of it
		if (problem[0] == null) done.run();
		else if (!cancelled[0]) javax.swing.JOptionPane.showMessageDialog(owner, problem[0], International.t("Script Compiler"), javax.swing.JOptionPane.WARNING_MESSAGE);
	}

	/** export while a window shows how far compiling the scripts is (TeaVM takes 15-30 s; the same scripts again come from
	 *  WebAotBuild's cache at once): the export runs on its own thread, the window is modal so nothing else is done meanwhile */
	static List<String> exportWithProgress(OStack stack, File player, File out, WebExport.Options options) throws IOException {
		International intl = PCARD.pc.intl;
		javax.swing.JDialog window = new javax.swing.JDialog(PCARD.pc, intl.getDialogText("Export for Web"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
		window.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
		javax.swing.JPanel panel = new javax.swing.JPanel(new java.awt.BorderLayout(0, 8));
		panel.setBorder(javax.swing.BorderFactory.createEmptyBorder(16, 20, 16, 20));
		panel.add(new javax.swing.JLabel(intl.getDialogText("Compiling the scripts for the web…")), java.awt.BorderLayout.NORTH);
		final int steps = 1000;
		javax.swing.JProgressBar bar = new javax.swing.JProgressBar(0, steps);
		bar.setPreferredSize(new java.awt.Dimension(380, bar.getPreferredSize().height));
		panel.add(bar, java.awt.BorderLayout.CENTER);
		javax.swing.JLabel stage = new javax.swing.JLabel(" ");
		stage.setFont(stage.getFont().deriveFont(stage.getFont().getSize2D() - 2f));
		panel.add(stage, java.awt.BorderLayout.SOUTH);
		window.setContentPane(panel);
		window.pack();
		window.setResizable(false);
		window.setLocationRelativeTo(PCARD.pc);
		// what the build last said; the bar between its reports moves on with the clock, never past WebAotBuild.creepLimit
		// (TeaVM says nothing while it writes the module)
		double[] reported = {0};
		String[] words = {intl.getDialogText("Preparing the stack…")};
		double[] shown = {0};
		options.progress = (what, done) -> { synchronized (reported) { reported[0] = Math.max(reported[0], done); if (what != null) words[0] = what; } };
		javax.swing.Timer timer = new javax.swing.Timer(100, e -> {
			double r; String w;
			synchronized (reported) { r = reported[0]; w = words[0]; }
			if (r > shown[0]) shown[0] = r;
			else if (r > 0) shown[0] = Math.max(shown[0], Math.min(WebAotBuild.creepLimit(r), shown[0] + WebAotBuild.creepStep(r)));
			bar.setValue((int) Math.round(shown[0] * steps));
			if (!w.equals(stage.getText())) stage.setText(w);
		});
		timer.setInitialDelay(0);
		timer.start();
		Object[] result = new Object[1];
		Thread t = new Thread(() -> {
			try { result[0] = WebExport.export(stack, player, out, options); }
			catch (Throwable e) { result[0] = e; }
			finally { javax.swing.SwingUtilities.invokeLater(window::dispose); }
		}, "web-export");
		t.start();
		window.setVisible(true); //returns once the export has disposed of it
		timer.stop();
		options.progress = null;
		try { t.join(); } catch (InterruptedException e) { Thread.currentThread().interrupt(); }
		if (result[0] instanceof IOException e) throw e;
		if (result[0] instanceof RuntimeException e) throw e;
		if (result[0] instanceof Error e) throw e;
		@SuppressWarnings("unchecked") List<String> notes = (List<String>) result[0];
		return notes;
	}

	private static WebTestServer testServer, networkServer;

	private static javax.swing.JDialog testServerWindow;

	/** Serves {@code folder} on this computer only, opens the page in the browser, and shows a small window whose Stop button
	 *  (or closing it, or quitting) ends the server. */
	static void startTestServer(File folder) {
		International intl = PCARD.pc.intl;
		stopTestServer();
		try {
			testServer = WebTestServer.start(folder);
		} catch (IOException e) {
			new GDialog(PCARD.pc, intl.getDialogText("Could not start the test server.") + "\r" + e.getMessage(), null, "OK", null, null);
			return;
		}
		final WebTestServer server = testServer;
		javax.swing.JDialog w = new javax.swing.JDialog((java.awt.Frame) null, intl.getDialogText("Test Server"), false);
		w.setAlwaysOnTop(true);
		javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.BorderLayout(8, 8));
		p.setBorder(javax.swing.BorderFactory.createEmptyBorder(12, 16, 12, 16));
		String local = "<html>" + intl.getDialogText("The test server is running (this computer only).") + "<br>" + server.url();
		javax.swing.JLabel label = new javax.swing.JLabel(local + "</html>");
		p.add(label, java.awt.BorderLayout.CENTER);
		javax.swing.JPanel buttons = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.RIGHT));
		javax.swing.JButton open = new javax.swing.JButton(intl.getDialogText("Open in Browser"));
		javax.swing.JButton headset = new javax.swing.JButton(intl.getDialogText("Open on a Headset…"));
		javax.swing.JButton stop = new javax.swing.JButton(intl.getDialogText("Stop Server"));
		open.addActionListener(e -> browse(server.url()));
		// a VR headset (or another computer) on the same network: the folder over https at this computer's addresses
		headset.addActionListener(e -> {
			try {
				if (networkServer == null) networkServer = WebTestServer.startOnNetwork(folder);
			} catch (IOException x) {
				new GDialog(PCARD.pc, intl.getDialogText("Could not start the server for headsets.") + "\r" + x.getMessage(), null, "OK", null, null);
				return;
			}
			StringBuilder t = new StringBuilder(local).append("<br><br>").append(intl.getDialogText("For a VR headset on the same network, open this in its browser:"));
			for (String u : networkServer.networkUrls()) t.append("<br><span style='font-size:1.4em'><b>").append(u).append("</b></span>");
			t.append("<br>").append(intl.getDialogText("Its browser warns that the connection is not private (HyperZebra made the certificate itself): go on to the page, then press VR."));
			t.append("<br>").append(intl.getDialogText("While the server runs, anyone on this network can open the page."));
			label.setText(t.append("</html>").toString());
			headset.setEnabled(false);
			w.pack();
			Runtime.getRuntime().addShutdownHook(new Thread(networkServer::stop));
		});
		stop.addActionListener(e -> stopTestServer());
		buttons.add(open);
		buttons.add(headset);
		buttons.add(stop);
		p.add(buttons, java.awt.BorderLayout.SOUTH);
		w.setContentPane(p);
		w.setDefaultCloseOperation(javax.swing.WindowConstants.DO_NOTHING_ON_CLOSE);
		w.addWindowListener(new java.awt.event.WindowAdapter() { @Override public void windowClosing(java.awt.event.WindowEvent e) { stopTestServer(); } });
		w.pack();
		w.setLocationRelativeTo(null);
		w.setVisible(true);
		testServerWindow = w;
		Runtime.getRuntime().addShutdownHook(new Thread(server::stop)); // quitting ends it too
		browse(server.url());
	}

	static void stopTestServer() {
		if (testServer != null) { testServer.stop(); testServer = null; }
		if (networkServer != null) { networkServer.stop(); networkServer = null; }
		if (testServerWindow != null) { testServerWindow.dispose(); testServerWindow = null; }
	}

	private static void browse(String url) {
		try { java.awt.Desktop.getDesktop().browse(java.net.URI.create(url)); } catch (Exception ignored) {}
	}

	/** The game pad's keys found in the stack as it is on the disk (the export dialog's first choice), or none */
	private static List<String> foundGamepadKeys(OStack stack) {
		try {
			File folder = stack.file.getAbsoluteFile().getParentFile();
			File xml = stack.file.isFile() ? stack.file : new File(folder, "_stack.xml");
			if (!xml.isFile()) return new ArrayList<>();
			return WebExport.gamepadKeys(folder, List.of(new String(Files.readAllBytes(xml.toPath()), StandardCharsets.UTF_8)));
		} catch (IOException | RuntimeException e) {
			return new ArrayList<>();
		}
	}

	private static final java.util.prefs.Preferences PAD_PREFS = java.util.prefs.Preferences.userRoot().node("HyperZebra/WebExport/gamepad");

	private static String padKey(OStack stack) {
		return Integer.toHexString(stack.file.getAbsoluteFile().getParentFile().getPath().hashCode());
	}

	/** The keys the author chose for this stack's game pad the last time (null: the ones found in it) */
	private static String keptGamepadKeys(OStack stack) {
		try { return PAD_PREFS.get(padKey(stack), null); } catch (RuntimeException e) { return null; }
	}

	private static void keepGamepadKeys(OStack stack, String keys) {
		try { if (keys == null) PAD_PREFS.remove(padKey(stack)); else PAD_PREFS.put(padKey(stack), keys); } catch (RuntimeException e) {}
	}

	/** A key pressed in the export dialog as a game pad key name (null: none the pad has) */
	static String gamepadToken(java.awt.event.KeyEvent e) {
		int k = e.getKeyCode();
		boolean numpad = e.getKeyLocation() == java.awt.event.KeyEvent.KEY_LOCATION_NUMPAD;
		if (k >= java.awt.event.KeyEvent.VK_NUMPAD0 && k <= java.awt.event.KeyEvent.VK_NUMPAD9) return "num" + (k - java.awt.event.KeyEvent.VK_NUMPAD0);
		if (numpad && k >= java.awt.event.KeyEvent.VK_0 && k <= java.awt.event.KeyEvent.VK_9) return "num" + (k - java.awt.event.KeyEvent.VK_0);
		if (k >= java.awt.event.KeyEvent.VK_A && k <= java.awt.event.KeyEvent.VK_Z) return String.valueOf((char) ('a' + k - java.awt.event.KeyEvent.VK_A));
		if (k >= java.awt.event.KeyEvent.VK_0 && k <= java.awt.event.KeyEvent.VK_9) return String.valueOf((char) ('0' + k - java.awt.event.KeyEvent.VK_0));
		switch (k) {
			case java.awt.event.KeyEvent.VK_UP: case java.awt.event.KeyEvent.VK_KP_UP: return "up";
			case java.awt.event.KeyEvent.VK_DOWN: case java.awt.event.KeyEvent.VK_KP_DOWN: return "down";
			case java.awt.event.KeyEvent.VK_LEFT: case java.awt.event.KeyEvent.VK_KP_LEFT: return "left";
			case java.awt.event.KeyEvent.VK_RIGHT: case java.awt.event.KeyEvent.VK_KP_RIGHT: return "right";
			case java.awt.event.KeyEvent.VK_SPACE: return "space";
			case java.awt.event.KeyEvent.VK_ENTER: return numpad ? "enter" : "return";
			case java.awt.event.KeyEvent.VK_TAB: return "tab";
			case java.awt.event.KeyEvent.VK_ESCAPE: return "esc";
			case java.awt.event.KeyEvent.VK_BACK_SPACE: return "delete";
			case java.awt.event.KeyEvent.VK_DELETE: return "fwddelete";
			case java.awt.event.KeyEvent.VK_SHIFT: return "shift";
			case java.awt.event.KeyEvent.VK_ALT: return "option";
			case java.awt.event.KeyEvent.VK_META: return "command";
			case java.awt.event.KeyEvent.VK_CONTROL: return "control";
			case java.awt.event.KeyEvent.VK_COMMA: return "comma";
			case java.awt.event.KeyEvent.VK_SEMICOLON: return ";";
			case java.awt.event.KeyEvent.VK_EQUALS: return "=";
			case java.awt.event.KeyEvent.VK_MINUS: return "-";
			case java.awt.event.KeyEvent.VK_PERIOD: return ".";
			case java.awt.event.KeyEvent.VK_SLASH: return "/";
			case java.awt.event.KeyEvent.VK_BACK_QUOTE: return "`";
			case java.awt.event.KeyEvent.VK_OPEN_BRACKET: return "[";
			case java.awt.event.KeyEvent.VK_BACK_SLASH: return "\\";
			case java.awt.event.KeyEvent.VK_CLOSE_BRACKET: return "]";
			case java.awt.event.KeyEvent.VK_QUOTE: return "'";
			default: return null;
		}
	}
}
