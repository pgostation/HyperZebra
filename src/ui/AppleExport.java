import java.awt.Color;
import java.awt.Cursor;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.FileVisitResult;
import java.nio.file.Files;
import java.nio.file.Path;
import java.nio.file.SimpleFileVisitor;
import java.nio.file.StandardCopyOption;
import java.nio.file.attribute.BasicFileAttributes;
import java.util.List;
import java.util.Locale;
import javax.imageio.ImageIO;
import javax.swing.JFileChooser;

/**
 * "Export for Apple Devices…" (REALITYKIT-SPEC-ja.md §6): the stack as an Xcode project of the Apple app - visionOS (the card
 * in a window, the 3D in the room or all round), iPhone and iPad (the card, and AR for mixed) - that the author builds and
 * signs in Xcode. The project is a copy of the app's template (native/apple; Support Files/AppleApp in the distribution) with
 * the stack exported for the web into its HZPlayer/web folder (WebExport: the scripts compiled when this copy can, no PWA),
 * the app's name and bundle ID set, and the stack's icon as the app's.
 * <p>
 * A stack with 68K external commands (XCMD/XFCN) carries the player with the 68K VM (player-68k.wasm), as its web export
 * does, so they run in the app (REALITYKIT-SPEC-ja.md §10.12; refused until 2026-12-08). PowerPC-only ones do not run.
 */
final class AppleExport {
	private AppleExport() {}

	/** What the export writes besides the stack */
	static final class Settings {
		/** the name under the icon (the stack's name by default) */
		String appName;
		/** the app's bundle ID (reverse domain: net.example.mystack) */
		String bundleId;
		/** the scripts compiled ahead of time into the page's player */
		boolean compileScripts;
		/** the stack's menu bar above the card (off by default: an app shows its own) */
		boolean menuBar = false;
		/** visionOS: the 手のパッド button under the card (the hand pad, REALITYKIT-SPEC-ja.md §9.7) */
		boolean handPad = true;
		/** the space styles the app offers (window always among them) and the one it starts in; null: the stack's own */
		List<String> styles;
		String firstStyle;
	}
	/** The choices made the last time (the next export starts with them) */
	private static boolean lastMenuBar = false, lastHandPad = true;

	/** The template's folder (HZPlayer.xcodeproj and HZPlayer/ in it): beside the application, or the project's; null if none */
	static File templateFolder() {
		File dist = AppPaths.distributionDirectory();
		File[] places = {
			new File(dist, "Support Files/AppleApp"),
			new File(dist, "native/apple"),           // build/classes run from the project folder
			new File(dist, "../native/apple"),        // build/HyperZebra.jar
		};
		for (File f : places) if (new File(f, "HZPlayer.xcodeproj/project.pbxproj").isFile() && new File(f, "HZPlayer").isDirectory()) return f;
		return null;
	}

	/** A bundle ID made of the stack's name: net.hyperzebra.stack.<letters and digits> */
	static String suggestedBundleId(String name) {
		String n = java.text.Normalizer.normalize(name == null ? "" : name, java.text.Normalizer.Form.NFKD)
			.replaceAll("[^A-Za-z0-9-]", "").toLowerCase(Locale.ROOT);
		if (n.isEmpty()) n = "stack";
		if (Character.isDigit(n.charAt(0))) n = "s" + n;
		return "net.hyperzebra.stack." + n;
	}
	/** Whether a bundle ID is one Apple takes: two or more parts of letters, digits and hyphens, separated by dots */
	static boolean validBundleId(String id) {
		return id != null && id.matches("[A-Za-z0-9-]+(\\.[A-Za-z0-9-]+)+");
	}

	/** What the app keeps an AppleDouble file as (LocalServer.swift asks for the same name) */
	static final String FORK_PREFIX = "hz-fork~";

	/** Xcode's copy of the web folder into the app leaves the AppleDouble "._name" files out (a file's resource fork and
	 *  Finder info: movies, resource files the stack and its externals read): each is kept as "hz-fork~name", which the app's
	 *  server gives when the page asks for "._name" */
	static void renameSidecars(Path web) throws IOException {
		List<Path> sidecars;
		try (java.util.stream.Stream<Path> all = Files.walk(web)) {
			sidecars = all.filter(p -> p.getFileName().toString().startsWith("._") && Files.isRegularFile(p)).collect(java.util.stream.Collectors.toList());
		}
		for (Path p : sidecars) Files.move(p, p.resolveSibling(FORK_PREFIX + p.getFileName().toString().substring(2)));
	}

	/** Writes the project into {@code out} (a new folder); the web export's notes */
	static List<String> write(OStack stack, File player, File template, File out, Settings s, WebExport.Options options, boolean progressWindow) throws IOException {
		if (out.exists()) throw new IOException("It exists already: " + out.getPath());
		if (!validBundleId(s.bundleId)) throw new IOException("Not a bundle ID: " + s.bundleId);
		Path tmp = Files.createTempDirectory(out.getAbsoluteFile().getParentFile().toPath(), "." + out.getName() + ".");
		try {
			copyTemplate(template.toPath(), tmp);
			Path web = tmp.resolve("HZPlayer/web");
			deleteTree(web);
			options.pwa = false;
			options.later = false; // (the app's files are on the device: nothing to wait for)
			options.compileScripts = s.compileScripts;
			options.menuBar = s.menuBar;
			// (menu bar off: no "+" over the card either - the app is the game, 2026-12-06)
			options.menuButton = false;
			if (s.styles != null) {
				List<String> st = new java.util.ArrayList<>(s.styles);
				if (!st.contains("window")) st.add(0, "window");
				options.styles = String.join(",", st);
				options.firstStyle = s.firstStyle != null && st.contains(s.firstStyle) ? s.firstStyle : st.get(0);
			}
			List<String> notes = progressWindow && s.compileScripts ? WebExportDialog.exportWithProgress(stack, player, web.toFile(), options)
				: WebExport.export(stack, player, web.toFile(), options);
			renameSidecars(web);
			// the page's side of the app: native3d.js (in the web player since it carries it; else the template's sources)
			File n3 = new File(player, "native3d.js");
			if (n3.isFile()) Files.copy(n3.toPath(), web.resolve("native3d.js"), StandardCopyOption.REPLACE_EXISTING);
			else notes.add("native3d.js is not in the web player: the 3D shows on the page only");
			// the stack's own shaders as the app's materials, beside the built-in ones (SHADER-SPEC-ja.md §6, H2)
			List<ShaderGraph3D> own = new java.util.ArrayList<>();
			StackShaders3D shaders = StackShaders3D.peek(stack);
			if (shaders != null) for (StackShaders3D.Entry e : shaders.entries()) if (e.graph() != null) own.add(e.graph());
			if (!own.isEmpty()) {
				Files.write(tmp.resolve("HZPlayer/HZShaders.usda"), ShaderMaterialX3D.usda(Shaders3D.GRAPHS, own).getBytes(StandardCharsets.UTF_8));
				notes.add(own.size() + " of the stack's own shaders put into the app (shaders made while it runs are drawn with their substitute colours)");
			}
			// the app's own settings (HZPlayerApp reads them: the hand pad's button)
			Files.write(web.resolve("app.json"), ("{\"handPad\": " + s.handPad + "}\n").getBytes(StandardCharsets.UTF_8));
			boolean icon = writeIcons(stack, tmp.resolve("HZPlayer/Assets.xcassets"));
			Path pbx = tmp.resolve("HZPlayer.xcodeproj/project.pbxproj");
			Files.write(pbx, project(new String(Files.readAllBytes(pbx), StandardCharsets.UTF_8), s, icon).getBytes(StandardCharsets.UTF_8));
			Files.move(tmp, out.toPath());
			return notes;
		} finally {
			if (Files.exists(tmp)) deleteTree(tmp);
		}
	}

	/** The template's project file with the app's name, bundle ID and (when there is one) the icon's asset catalog */
	static String project(String pbx, Settings s, boolean icon) {
		String name = s.appName == null || s.appName.isBlank() ? "HyperZebra" : s.appName.trim();
		String quoted = "\"" + name.replace("\\", "\\\\").replace("\"", "\\\"") + "\"";
		pbx = pbx.replace("HZ_DISPLAY_NAME = HZPlayer;", "HZ_DISPLAY_NAME = " + quoted + ";");
		pbx = pbx.replace("PRODUCT_BUNDLE_IDENTIFIER = net.hyperzebra.player;", "PRODUCT_BUNDLE_IDENTIFIER = " + s.bundleId + ";");
		if (icon && !pbx.contains("Assets.xcassets")) {
			String ref = "A1000000000000000000F012", build = "A1000000000000000000B012";
			pbx = pbx.replace("/* End PBXBuildFile section */",
				"\t\t" + build + " /* Assets.xcassets in Resources */ = {isa = PBXBuildFile; fileRef = " + ref + " /* Assets.xcassets */; };\n/* End PBXBuildFile section */");
			pbx = pbx.replace("/* End PBXFileReference section */",
				"\t\t" + ref + " /* Assets.xcassets */ = {isa = PBXFileReference; lastKnownFileType = folder.assetcatalog; path = Assets.xcassets; sourceTree = \"<group>\"; };\n/* End PBXFileReference section */");
			pbx = pbx.replace("\t\t\t\tA1000000000000000000F006 /* Info.plist */,\n",
				"\t\t\t\t" + ref + " /* Assets.xcassets */,\n\t\t\t\tA1000000000000000000F006 /* Info.plist */,\n");
			pbx = pbx.replace("\t\t\t\tA1000000000000000000B007 /* web in Resources */,\n",
				"\t\t\t\tA1000000000000000000B007 /* web in Resources */,\n\t\t\t\t" + build + " /* Assets.xcassets in Resources */,\n");
			pbx = pbx.replace("\t\t\t\tCODE_SIGN_STYLE = Automatic;\n", "\t\t\t\tASSETCATALOG_COMPILER_APPICON_NAME = AppIcon;\n\t\t\t\tCODE_SIGN_STYLE = Automatic;\n");
		}
		return pbx;
	}

	/**
	 * The app's icon from the stack's (PwaExport.art: its icon.png, else its first card's picture, else its first letter): for
	 * iPhone and iPad one 1024-point picture, for visionOS a stack of two layers (the picture's edge colour behind, the picture
	 * in front). False when it could not be made (the app then has Xcode's blank icon).
	 */
	static boolean writeIcons(OStack stack, Path catalog) {
		try {
			BufferedImage art = StackIcon.art(stack);
			Color back = StackIcon.edgeColour(art);
			Path set = catalog.resolve("AppIcon.appiconset");
			Files.createDirectories(set);
			ImageIO.write(StackIcon.icon(art, 1024, false, back), "png", set.resolve("icon-1024.png").toFile());
			text(set.resolve("Contents.json"), "{\"images\":[{\"filename\":\"icon-1024.png\",\"idiom\":\"universal\",\"platform\":\"ios\",\"size\":\"1024x1024\"}],"
				+ "\"info\":{\"author\":\"xcode\",\"version\":1}}");
			Path stackSet = catalog.resolve("AppIcon.solidimagestack");
			BufferedImage backing = new BufferedImage(1024, 1024, BufferedImage.TYPE_INT_RGB);
			Graphics2D g = backing.createGraphics();
			g.setColor(back); g.fillRect(0, 0, 1024, 1024); g.dispose();
			layer(stackSet, "Front", StackIcon.icon(art, 1024, true, back));
			layer(stackSet, "Back", backing);
			text(stackSet.resolve("Contents.json"), "{\"info\":{\"author\":\"xcode\",\"version\":1},\"layers\":[{\"filename\":\"Front.solidimagestacklayer\"},"
				+ "{\"filename\":\"Back.solidimagestacklayer\"}]}");
			text(catalog.resolve("Contents.json"), "{\"info\":{\"author\":\"xcode\",\"version\":1}}");
			return true;
		} catch (IOException | RuntimeException e) {
			return false;
		}
	}
	private static void layer(Path stackSet, String name, BufferedImage image) throws IOException {
		Path l = stackSet.resolve(name + ".solidimagestacklayer");
		Path set = l.resolve("Content.imageset");
		Files.createDirectories(set);
		ImageIO.write(image, "png", set.resolve(name.toLowerCase(Locale.ROOT) + ".png").toFile());
		text(set.resolve("Contents.json"), "{\"images\":[{\"filename\":\"" + name.toLowerCase(Locale.ROOT) + ".png\",\"idiom\":\"vision\",\"scale\":\"2x\"}],"
			+ "\"info\":{\"author\":\"xcode\",\"version\":1}}");
		text(l.resolve("Contents.json"), "{\"info\":{\"author\":\"xcode\",\"version\":1}}");
	}
	private static void text(Path p, String s) throws IOException { Files.write(p, s.getBytes(StandardCharsets.UTF_8)); }

	/** The template copied: the project (without anyone's Xcode state) and the app's sources */
	private static void copyTemplate(Path from, Path to) throws IOException {
		Files.walkFileTree(from, new SimpleFileVisitor<Path>() {
			@Override public FileVisitResult preVisitDirectory(Path dir, BasicFileAttributes a) throws IOException {
				String n = dir.getFileName() == null ? "" : dir.getFileName().toString();
				if (!dir.equals(from) && (n.equals("xcuserdata") || n.equals("build") || n.equals("DerivedData"))) return FileVisitResult.SKIP_SUBTREE;
				Files.createDirectories(to.resolve(from.relativize(dir).toString()));
				return FileVisitResult.CONTINUE;
			}
			@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException {
				if (f.getFileName().toString().equals(".DS_Store")) return FileVisitResult.CONTINUE;
				Files.copy(f, to.resolve(from.relativize(f).toString()), StandardCopyOption.COPY_ATTRIBUTES);
				return FileVisitResult.CONTINUE;
			}
		});
	}
	private static void deleteTree(Path p) throws IOException {
		if (!Files.exists(p)) return;
		Files.walkFileTree(p, new SimpleFileVisitor<Path>() {
			@Override public FileVisitResult visitFile(Path f, BasicFileAttributes a) throws IOException { Files.delete(f); return FileVisitResult.CONTINUE; }
			@Override public FileVisitResult postVisitDirectory(Path d, IOException e) throws IOException { Files.delete(d); return FileVisitResult.CONTINUE; }
		});
	}

	private static String last;

	/** The choices of Export for Apple Devices, each with a line saying what it does (null: cancelled) */
	private static Settings askSettings(OStack stack, International intl, String appNameWas, String bundleWas, boolean canCompile) {
		java.awt.Window owner = PCARD.pc;
		javax.swing.JDialog d = new javax.swing.JDialog(owner, intl.getDialogText("Export for Apple Devices"), java.awt.Dialog.ModalityType.APPLICATION_MODAL);
		d.setDefaultCloseOperation(javax.swing.JDialog.DISPOSE_ON_CLOSE);
		javax.swing.JPanel p = new javax.swing.JPanel(new java.awt.GridBagLayout());
		p.setBorder(javax.swing.BorderFactory.createEmptyBorder(16, 18, 12, 18));
		java.awt.GridBagConstraints c = new java.awt.GridBagConstraints();
		c.gridx = 0; c.gridy = 0; c.anchor = java.awt.GridBagConstraints.WEST; c.fill = java.awt.GridBagConstraints.HORIZONTAL; c.weightx = 1;
		final int WIDTH = 460; // (the lines that explain wrap at this width; the window is as tall as they need)
		java.util.function.BiConsumer<java.awt.Component, Integer> row = (comp, gap) -> {
			c.insets = new java.awt.Insets(gap, 0, 0, 0); c.gridwidth = 2; c.gridx = 0;
			p.add(comp, c); c.gridy++;
		};
		java.util.function.Function<String, javax.swing.JLabel> note = (text) -> {
			javax.swing.JLabel l = new javax.swing.JLabel("<html><div style='width:" + WIDTH + "px'>" + htmlText(text) + "</div></html>");
			l.setFont(l.getFont().deriveFont(l.getFont().getSize2D() - 1f));
			l.setForeground(javax.swing.UIManager.getColor("Label.disabledForeground") != null ? javax.swing.UIManager.getColor("Label.disabledForeground").darker() : java.awt.Color.GRAY);
			l.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 24, 0, 0));
			return l;
		};
		java.util.function.Function<String, javax.swing.JLabel> heading = (text) -> {
			javax.swing.JLabel l = new javax.swing.JLabel(text);
			l.setFont(l.getFont().deriveFont(java.awt.Font.BOLD));
			return l;
		};
		javax.swing.JLabel intro = new javax.swing.JLabel("<html><div style='width:" + WIDTH + "px'>"
			+ htmlText(intl.getDialogText("Makes an Xcode project that runs the stack as an app on Apple Vision Pro, iPhone and iPad.")) + "</div></html>");
		row.accept(intro, 0);

		// the app
		row.accept(heading.apply(intl.getDialogText("The app")), 14);
		javax.swing.JTextField appName = new javax.swing.JTextField(appNameWas, 24);
		javax.swing.JTextField bundle = new javax.swing.JTextField(bundleWas, 24);
		javax.swing.JPanel fields = new javax.swing.JPanel(new java.awt.GridBagLayout());
		java.awt.GridBagConstraints f = new java.awt.GridBagConstraints();
		f.anchor = java.awt.GridBagConstraints.WEST; f.insets = new java.awt.Insets(2, 0, 2, 8);
		f.gridx = 0; f.gridy = 0; fields.add(new javax.swing.JLabel(intl.getDialogText("App name:")), f);
		f.gridx = 1; f.fill = java.awt.GridBagConstraints.HORIZONTAL; f.weightx = 1; fields.add(appName, f);
		f.gridx = 0; f.gridy = 1; f.fill = java.awt.GridBagConstraints.NONE; f.weightx = 0; fields.add(new javax.swing.JLabel(intl.getDialogText("Bundle ID:")), f);
		f.gridx = 1; f.fill = java.awt.GridBagConstraints.HORIZONTAL; f.weightx = 1; fields.add(bundle, f);
		fields.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 24, 0, 0));
		row.accept(fields, 4);
		row.accept(note.apply(intl.getDialogText("The bundle ID tells this app from every other: a web address the other way round, such as com.example.mystack.")), 2);
		javax.swing.JCheckBox compile = new javax.swing.JCheckBox(intl.getDialogText("Compile the scripts ahead of time (the app runs faster)"), canCompile);
		compile.setEnabled(canCompile);
		row.accept(compile, 8);
		javax.swing.JCheckBox menuBar = new javax.swing.JCheckBox(intl.getDialogText("Show the stack's menus above the card"), lastMenuBar);
		row.accept(menuBar, 4);
		row.accept(note.apply(intl.getDialogText("Off: the app shows no menus at all (no + button either), for a game whose own buttons do everything.")), 0);

		// Apple Vision Pro: the ways it may show the 3D, named as the buttons under the card are
		row.accept(heading.apply(intl.getDialogText("Apple Vision Pro")), 14);
		row.accept(note.apply(intl.getDialogText("A stack with 3D can also be shown around the player. Buttons under the card switch between the ways ticked here.")), 2);
		String[] styleNames = {"mixed", "progressive", "full"};
		String[] styleLabels = {intl.getDialogText("In the room"), intl.getDialogText("Partly around"), intl.getDialogText("All around")};
		String[] styleNotes = {
			intl.getDialogText("The 3D scene in the room you are in, the room still seen round it. On iPhone and iPad: AR, through the camera."),
			intl.getDialogText("The 3D scene opens up in front of you; the Digital Crown sets how much of the room it covers."),
			intl.getDialogText("The 3D scene all around you, the room hidden (VR)."),
		};
		javax.swing.JLabel always = new javax.swing.JLabel(intl.getDialogText("Card") + " — " + intl.getDialogText("the card in a window, its 3D seen through it (always there)"));
		always.setBorder(javax.swing.BorderFactory.createEmptyBorder(0, 4, 0, 0));
		row.accept(always, 6);
		List<String> own = SpaceStyle3D.allowed(stack);
		boolean ownSet = stack.spaceStyles3D != null && !stack.spaceStyles3D.isBlank();
		javax.swing.JCheckBox[] styleBoxes = new javax.swing.JCheckBox[styleNames.length];
		for (int i = 0; i < styleNames.length; i++) {
			styleBoxes[i] = new javax.swing.JCheckBox(styleLabels[i], ownSet ? own.contains(styleNames[i]) : !styleNames[i].equals("progressive"));
			row.accept(styleBoxes[i], 4);
			row.accept(note.apply(styleNotes[i]), 0);
		}
		String[] firstNames = {"window", "mixed", "progressive", "full"};
		javax.swing.JComboBox<String> first = new javax.swing.JComboBox<>(new String[]{intl.getDialogText("Card"), styleLabels[0], styleLabels[1], styleLabels[2]});
		String ownFirst = ownSet ? SpaceStyle3D.first(stack) : "window";
		first.setSelectedIndex(Math.max(0, java.util.Arrays.asList(firstNames).indexOf(ownFirst)));
		javax.swing.JPanel firstRow = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.LEADING, 0, 0));
		firstRow.add(new javax.swing.JLabel(intl.getDialogText("Starts in:") + " "));
		firstRow.add(first);
		row.accept(firstRow, 8);
		javax.swing.JCheckBox handPad = new javax.swing.JCheckBox(intl.getDialogText("Show the Hand Pad button: the hands as a game controller"), lastHandPad);
		row.accept(handPad, 8);
		row.accept(note.apply(intl.getDialogText("A button under the card: the left hand closed and its thumb moved is the stick, the right thumb on the middle, ring or little finger buttons 1, 2, 3")), 0);

		// (a style left out can't be the first; the first one ticked is)
		Runnable firstOk = () -> {
			int i = first.getSelectedIndex();
			if (i > 0 && !styleBoxes[i - 1].isSelected()) first.setSelectedIndex(0);
		};
		for (javax.swing.JCheckBox b : styleBoxes) b.addActionListener(e -> firstOk.run());
		first.addActionListener(e -> firstOk.run());
		firstOk.run();

		javax.swing.JButton cancel = new javax.swing.JButton(intl.getDialogText("Cancel"));
		javax.swing.JButton go = new javax.swing.JButton(intl.getDialogText("Choose Where to Save…"));
		javax.swing.JPanel buttons = new javax.swing.JPanel(new java.awt.FlowLayout(java.awt.FlowLayout.TRAILING, 8, 0));
		buttons.add(cancel); buttons.add(go);
		row.accept(buttons, 16);
		boolean[] ok = {false};
		go.addActionListener(e -> {
			if (!validBundleId(bundle.getText().trim())) {
				new GDialog(PCARD.pc, intl.getDialogText("The bundle ID is letters, digits and hyphens in two or more parts separated by dots, such as com.example.mystack."), null, "OK", null, null);
				bundle.requestFocusInWindow();
				return;
			}
			ok[0] = true; d.dispose();
		});
		cancel.addActionListener(e -> d.dispose());
		d.getRootPane().registerKeyboardAction(e -> d.dispose(), javax.swing.KeyStroke.getKeyStroke(java.awt.event.KeyEvent.VK_ESCAPE, 0),
			javax.swing.JComponent.WHEN_IN_FOCUSED_WINDOW);
		d.getRootPane().setDefaultButton(go);
		d.setContentPane(p);
		d.pack();
		d.setResizable(false);
		d.setLocationRelativeTo(owner);
		d.setVisible(true);
		if (!ok[0]) return null;
		Settings s = new Settings();
		s.appName = appName.getText().trim();
		s.bundleId = bundle.getText().trim();
		s.compileScripts = canCompile && compile.isSelected();
		s.menuBar = lastMenuBar = menuBar.isSelected();
		s.handPad = lastHandPad = handPad.isSelected();
		s.styles = new java.util.ArrayList<>(List.of("window"));
		for (int i = 0; i < styleNames.length; i++) if (styleBoxes[i].isSelected()) s.styles.add(styleNames[i]);
		s.firstStyle = firstNames[Math.max(0, first.getSelectedIndex())];
		return s;
	}
	private static String htmlText(String s) { return s.replace("&", "&amp;").replace("<", "&lt;").replace(">", "&gt;"); }

	/** The menu command: the folder's name and place, the app's name and bundle ID; writes it; offers to open it in Xcode */
	static void exportFromMenu() {
		OStack stack = PCARD.pc == null ? null : PCARD.pc.stack;
		if (stack == null || stack.file == null) return;
		International intl = PCARD.pc.intl;
		File player = WebExport.playerFolder(), template = templateFolder();
		if (player == null || template == null) {
			new GDialog(PCARD.pc, intl.getDialogText(player == null ? "The web player is not in this copy of HyperZebra." : "The Apple app's template is not in this copy of HyperZebra.") + "\r"
				+ intl.getDialogText(player == null ? "It belongs in the folder Support Files/WebPlayer beside the application." : "It belongs in the folder Support Files/AppleApp beside the application."),
				null, "OK", null, null);
			return;
		}
		if (PCARD.pc.tool != null) PaintTool.saveCdPictures();
		String name = stack.name == null || stack.name.isEmpty() ? "Untitled" : stack.name.replace('/', '_').replace(':', '_');
		// first the choices, in a window of their own that fits them (they were an accessory beside the save dialog's list,
		// cut off and in words only visionOS users could guess at, 2026-12-06); then where to save, as any save
		String bundleWas = last != null && last.startsWith(stack.name + "\n") ? last.substring(last.indexOf('\n') + 1) : suggestedBundleId(stack.name);
		boolean canCompile = WebAotBuild.available(player, false) || WebAotBuild.available(player, true);
		Settings s = askSettings(stack, intl, stack.name == null || stack.name.isBlank() ? "HyperZebra" : stack.name.trim(), bundleWas, canCompile);
		if (s == null) return;
		JFileChooser chooser = new JFileChooser();
		File dir = GMenuBrowse.stackChooserDirectory(stack.file);
		if (dir != null) chooser.setCurrentDirectory(dir);
		chooser.setSelectedFile(new File(name + " Apple"));
		chooser.setDialogTitle(intl.getDialogText("Save the Xcode project as"));
		chooser.setDialogType(JFileChooser.SAVE_DIALOG);
		chooser.setFileSelectionMode(JFileChooser.FILES_ONLY);
		if (PCARD.showFileChooser(chooser, PCARD.pc, true, false) != JFileChooser.APPROVE_OPTION) return;
		File out = chooser.getSelectedFile();
		if (out == null) return;
		if (!validBundleId(s.bundleId)) {
			new GDialog(PCARD.pc, intl.getDialogText("The bundle ID is letters, digits and hyphens in two or more parts separated by dots, such as com.example.mystack."), null, "OK", null, null);
			return;
		}
		last = stack.name + "\n" + s.bundleId;
		if (out.exists()) {
			new GDialog(PCARD.pc, intl.getDialogText("A file or folder with that name already exists. Choose another name.") + "\r" + out.getPath(), null, "OK", null, null);
			return;
		}
		PCARD.pc.setCursor(Cursor.getPredefinedCursor(Cursor.WAIT_CURSOR));
		try {
			WebExport.Options options = new WebExport.Options();
			List<String> notes = write(stack, player, template, out, s, options, true);
			StringBuilder m = new StringBuilder(intl.getDialogText("The stack was exported as an Xcode project for Apple devices."));
			m.append('\r').append(out.getPath());
			m.append('\r').append(intl.getDialogText("Open HZPlayer.xcodeproj in Xcode, choose your team under Signing, and run it on a device or a simulator."));
			for (String n : notes) m.append('\r').append("• ").append(n);
			String open = intl.getDialogText("Open in Xcode");
			if (open.equals(GDialog.exported(PCARD.pc, m.toString(), out, open))) {
				try { new ProcessBuilder("open", new File(out, "HZPlayer.xcodeproj").getPath()).start(); }
				catch (IOException e) { /* (no Xcode: the folder stays for later) */ }
			}
		} catch (IOException e) {
			new GDialog(PCARD.pc, intl.getDialogText("Could not export the stack for Apple devices.") + "\r" + e.getMessage(), null, "OK", null, null);
		} finally {
			PCARD.pc.setCursor(Cursor.getDefaultCursor());
		}
	}
}
