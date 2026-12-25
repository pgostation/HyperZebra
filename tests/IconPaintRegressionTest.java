import java.awt.Window;
import java.awt.event.MouseEvent;
import java.nio.file.Files;
import javax.swing.SwingUtilities;
import javax.swing.Timer;

/** Paint entry points shared by the card window and the resource editor. */
public class IconPaintRegressionTest {
    public static void main(String[] args) throws Exception {
        try {
            SwingUtilities.invokeAndWait(() -> {
                try {
                    if (args.length == 0 || args[0].equals("cursor")) testCursorOwner();
                    if (args.length == 0 || args[0].equals("zoom")) testIconZoom();
                    if (args.length == 0 || args[0].equals("font")) testFontSize();
                    if (args.length == 0 || args[0].equals("handoff")) testOwnerHandoff();
                    if (args.length == 0 || args[0].equals("dropped")) testDroppedPicture();
                    if (args.length == 0 || args[0].equals("fileicon")) testButtonFileIcon();
                    if (args.length == 0 || args[0].equals("linkedicon")) testLinkedButtonIcon();
                    if (args.length == 0 || args[0].equals("pdat")) testPdatLikePict();
                    if (args.length == 0 || args[0].equals("preview")) testPreviewShowsFloating();
                } catch (Exception e) { throw new RuntimeException(e); }
            });
            System.out.println("Icon paint regression tests passed.");
            System.exit(0);
        } catch (Throwable e) {
            e.printStackTrace();
            System.exit(1);
        }
    }

    static void check(boolean ok, String message) {
        if (!ok) throw new AssertionError(message);
    }

    static void testCursorOwner() {
        PCARDFrame previous = PaintTool.owner;
        PCARDFrame card = new PCARDFrame();
        PCARDFrame icon = new PCARDFrame();
        try {
            card.mainPane = new MyPanel(card);
            icon.mainPane = new MyPanel(icon);
            icon.tool = new SelectTool();
            PaintTool.owner = icon;
            card.tool = new BrushTool();
            TBCursor.changeCursor(card);
            check(((BrushTool)card.tool).cursor == card.mainPane.getCursor(),
                    "brush cursor belongs to the requested canvas");
            card.tool = new EraserTool();
            TBCursor.changeCursor(card);
            check(((EraserTool)card.tool).cursor == card.mainPane.getCursor(),
                    "eraser cursor belongs to the requested canvas");
            check(icon.tool instanceof SelectTool, "other canvas tool is unchanged");
        } finally {
            card.dispose(); icon.dispose(); PaintTool.owner = previous;
        }
    }

    static PCARD settings() throws Exception {
        PCARD card = new PCARD();
        PCARD.pc = card;
        card.intl = new International("English");
        card.lang = "English";
        card.stack = new OStack(card);
        card.stack.createdByVersion = "2.0";
        card.textFont = "Dialog";
        card.textSize = 14;
        return card;
    }

    /** The button icon picker exposes file import and OK commits and assigns the imported image. */
    static void testButtonFileIcon() throws Exception {
        PCARD previous = PCARD.pc;
        PCARD card = settings();
        ResEdit res = null;
        try {
            java.nio.file.Path dir = Files.createTempDirectory("button-file-icon");
            java.nio.file.Path stackDir = Files.createDirectory(dir.resolve("Pictures.hzb"));
            card.stack.file = stackDir.resolve("_stack.xml").toFile();
            card.stack.rsrc = new Rsrc(card.stack);
            OButton button = new OButton(new OCardBase(card.stack), 1);
            button.icon = 42;
            res = new ResEdit(card, "ICON", button);
            IconTypeEditor picker = (IconTypeEditor)res.child;
            java.awt.Container controls = (java.awt.Container)((java.awt.BorderLayout)picker.getContentPane().getLayout()).getLayoutComponent(java.awt.BorderLayout.SOUTH);
            check(controls.getComponentCount() == 3 && "addImageFile".equals(controls.getComponent(0).getName())
                && "linkImageFile".equals(controls.getComponent(1).getName()), "file import and linking appear alongside OK");
            java.io.File jpg = dir.resolve("photo 123.jpg").toFile();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(48, 40, java.awt.image.BufferedImage.TYPE_INT_RGB), "jpg", jpg);
            int id = picker.addPictureFile(jpg);
            check(id == 123, "import uses the file's preferred ID");
            picker.reload(); picker.selectIds(new int[]{id});
            check(button.icon == 42 && card.stack.rsrc.getResource1(id, "ICON") == null, "button and stack untouched before OK");
            ((javax.swing.JButton)controls.getComponent(2)).doClick();
            check(button.icon == id && button.iconURI == null, "OK assigns a portable icon ID");
            jpg.delete();
            java.awt.image.BufferedImage saved = card.stack.rsrc.getImage(id, "ICON");
            check(saved != null && saved.getWidth() == 48 && saved.getHeight() == 40, "committed PNG loads after deleting the JPEG");
        } finally {
            if (res != null) res.child.dispose();
            card.dispose(); PCARD.pc = previous;
        }
    }

    static void testLinkedButtonIcon() throws Exception {
        PCARD previous = PCARD.pc;
        PCARD card = settings();
        ResEdit res = null;
        try {
            java.nio.file.Path dir = Files.createTempDirectory("button-linked-icon");
            java.nio.file.Path stackDir = Files.createDirectory(dir.resolve("Pictures.hzb"));
            card.stack.file = stackDir.resolve("_stack.xml").toFile();
            card.stack.rsrc = new Rsrc(card.stack);
            OButton button = new OButton(new OCardBase(card.stack), 1);
            button.icon = 42; button.showName = false; button.scaleIcon = true;
            button.btn = new MyButton(button, "");
            java.io.File source = dir.resolve("写真 & # 100%.png").toFile();
            java.awt.image.BufferedImage image = new java.awt.image.BufferedImage(48, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            image.setRGB(0, 0, 0x80FF0000);
            javax.imageio.ImageIO.write(image, "png", source);
            res = new ResEdit(card, "ICON", button);
            IconTypeEditor picker = (IconTypeEditor)res.child;
            picker.selectLinkedPicture(source.getName());
            check(button.icon == 42 && button.iconURI == null && !picker.session.isDirty(), "link selection stays pending without a resource import");
            java.awt.Container controls = (java.awt.Container)((java.awt.BorderLayout)picker.getContentPane().getLayout()).getLayoutComponent(java.awt.BorderLayout.SOUTH);
            ((javax.swing.JButton)controls.getComponent(2)).doClick();
            check(button.icon == 0 && !button.iconURI.isAbsolute(), "OK stores the relative link");
            check(card.stack.rsrc.rsrcIdMap.isEmpty() && stackDir.toFile().list().length == 0, "linking copies no files into the stack");
            check(button.btn.getIcon() != null && button.imageForScale.getRGB(0, 0) == 0x80FF0000, "first display loads the scaled image and its alpha");
            button.setScaleIcon(false); button.setScaleIcon(true);
            check(button.iconURI != null && button.imageForScale != null, "scale toggles keep the link");
            image.setRGB(0, 0, 0xFF00FF00); javax.imageio.ImageIO.write(image, "png", source);
            button.setIconURI(button.iconURI);
            check(button.imageForScale.getRGB(0, 0) == 0xFF00FF00, "redisplay reads updates in the linked file");
            source.delete(); button.setIconURI(button.iconURI);
            check(button.btn.getIcon() == null && button.imageForScale == null && button.iconURI != null, "missing link clears stale pixels but keeps the path");
        } finally {
            if (res != null) res.child.dispose();
            card.dispose(); PCARD.pc = previous;
        }
    }

    /**
     * A picture dropped on the launcher ("edit picture" with no stack open) is registered by its own path in a stack
     * without a file. Edits go to the staging folder (the file is untouched while the editor is open) and Save writes
     * them back into the dropped file itself, as a PNG (it used to lose the edit: the absolute path could not be
     * resolved inside the staging folder, and the grid then showed a broken image).
     */
    static void testDroppedPicture() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        ResEdit res = null;
        IconEditor editor = null;
        try {
            java.io.File source = Files.createTempDirectory("icon-drop-test").resolve("photo 12.png").toFile();
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(48, 40, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 40; y++) for (int x = 0; x < 48; x++) img.setRGB(x, y, (x < 24 ? 0xFF000000 : 0x80000000) | (x * 5) << 16 | (y * 6) << 8 | 0x40);
            javax.imageio.ImageIO.write(img, "png", source);
            byte[] original = Files.readAllBytes(source.toPath());

            res = new ResEdit((PCARD) null, "PICT", (OObject) null);
            IconTypeEditor list = (IconTypeEditor) res.child;
            check(list.pcard.stack.file == null, "the launcher's picture editor has no stack file");
            int id = list.addPictureFile(source);
            check(id == 12, "ID taken from the file name, got " + id);
            String registered = list.rsrc.getFilePathAll(id, "PICT");
            check(source.getPath().equals(registered), "dropped picture registered by its own path, got " + registered);
            check(list.rsrc.getImage(id, "PICT") != null, "icon grid can load the dropped picture");

            // opening and closing without a change is not an edit (a re-encoded PNG differs byte for byte)
            editor = new IconEditor(list, list.rsrc, "PICT", id);
            editor.save();
            check(!list.rsrc.dirty, "closing an unchanged picture is not an unsaved change");
            check(source.getPath().equals(list.rsrc.getFilePathAll(id, "PICT")), "nothing staged for an unchanged picture");
            editor.dispose();

            editor = new IconEditor(list, list.rsrc, "PICT", id);
            editor.mainImg.setRGB(0, 0, 0xFFFF0000); // an edit
            editor.save();
            String saved = list.rsrc.getFilePathAll(id, "PICT");
            check(saved != null && new java.io.File(saved).isFile(), "closing the editor leaves a readable file, got " + saved);
            check(saved.endsWith(".png") && new java.io.File(saved).getParentFile().equals(list.rsrc.stagingDir), "edit staged as a PNG in the staging folder, got " + saved);
            check(list.rsrc.dirty, "the edit is an unsaved change");
            check(java.util.Arrays.equals(original, Files.readAllBytes(source.toPath())), "the dropped file is untouched until Save");
            java.awt.image.BufferedImage after = list.rsrc.getImage(id, "PICT");
            check(after != null && after.getWidth() == 48 && after.getHeight() == 40, "edited picture keeps its size");
            check(after.getRGB(0, 0) == 0xFFFF0000 && after.getRGB(20, 10) == img.getRGB(20, 10), "edited picture keeps the edit and its colours");
            // a half-transparent pixel survives exactly (a PICT would have dropped the alpha)
            check(after.getRGB(30, 10) == img.getRGB(30, 10), "edited picture keeps its alpha, got " + Integer.toHexString(after.getRGB(30, 10)));

            // Save writes the edit back into the dropped file
            list.pcard.stack.rsrc.commit(list.rsrc);
            check(!list.rsrc.dirty, "saved");
            java.awt.image.BufferedImage written = javax.imageio.ImageIO.read(source);
            check(written.getRGB(0, 0) == 0xFFFF0000 && (written.getRGB(30, 10) >>> 24) == 0x80, "Save wrote the edited PNG into the dropped file itself");
            check(source.getParentFile().listFiles().length == 1, "nothing else written next to the dropped file");
            check(source.getPath().equals(list.rsrc.getFilePathAll(id, "PICT")), "after Save the picture is read from the dropped file again");
        } finally {
            if (editor != null) editor.dispose();
            if (res != null) { res.child.dispose(); res.child.pcard.dispose(); }
            card.dispose();
            PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }

    /**
     * ColorizeHC's 'Pdat' resources hold PICT data without the 512-byte file header (Pdat_<id>.data, as the import keeps
     * them for the 68K XCMD): the editor lists and opens them like PICTs, an unchanged one keeps its own bytes, an edit and
     * a new or dropped picture are written as headerless PICT data in a .data file.
     */
    static void testPdatLikePict() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        ResEdit res = null;
        IconEditor editor = null;
        try {
            java.io.File dir = Files.createTempDirectory("icon-pdat-test").toFile();
            card.stack.file = new java.io.File(dir, "_stack.xml");
            card.stack.rsrc = new Rsrc(card.stack);
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(20, 12, java.awt.image.BufferedImage.TYPE_INT_RGB);
            for (int y = 0; y < 12; y++) for (int x = 0; x < 20; x++) img.setRGB(x, y, (x * 12) << 16 | (y * 20) << 8 | 0x40);
            byte[] original = HCResourceExport.pict(img);
            Files.write(new java.io.File(dir, "Pdat_1330.data").toPath(), original);
            card.stack.rsrc.addResource(1330, "Pdat", "SS0", "Pdat_1330.data");
            check(ResEdit.isPictureType("Pdat"), "Pdat is a picture type");

            res = new ResEdit(card, "Pdat", (OObject) null);
            check(res.child instanceof IconTypeEditor, "Pdat opens in the picture grid, got " + res.child.getClass().getName());
            IconTypeEditor list = (IconTypeEditor) res.child;
            java.awt.image.BufferedImage shown = list.rsrc.getImage(1330, "Pdat");
            check(shown != null && shown.getWidth() == 20 && shown.getHeight() == 12 && shown.getRGB(5, 5) == img.getRGB(5, 5), "the headerless PICT data is decoded");

            editor = new IconEditor(list, list.rsrc, "Pdat", 1330);
            editor.save();
            check(!list.rsrc.dirty, "closing an unchanged Pdat is not an unsaved change");
            editor.dispose();

            editor = new IconEditor(list, list.rsrc, "Pdat", 1330);
            editor.mainImg.setRGB(0, 0, 0xFFFF0000);
            editor.save();
            String saved = list.rsrc.getFilePathAll(1330, "Pdat");
            check(saved.endsWith("Pdat_1330.data") && new java.io.File(saved).getParentFile().equals(list.rsrc.stagingDir), "edit staged as Pdat_1330.data, got " + saved);
            byte[] b = Files.readAllBytes(new java.io.File(saved).toPath());
            java.awt.image.BufferedImage after = PictureFile.loadPICT(b);
            check(after != null && after.getRGB(0, 0) == 0xFFFF0000 && after.getRGB(5, 5) == img.getRGB(5, 5), "the edit is headerless PICT data");
            check(list.rsrc.dirty, "the edit is an unsaved change");
            editor.dispose(); editor = null;

            java.io.File png = new java.io.File(dir.getParentFile(), "pdat drop 77.png");
            javax.imageio.ImageIO.write(img, "png", png);
            int id = list.addPictureFile(png);
            png.delete();
            String dropped = list.rsrc.getFilePathAll(id, "Pdat");
            check(dropped != null && dropped.endsWith(".data"), "a dropped PNG becomes a .data Pdat, got " + dropped);
            java.awt.image.BufferedImage d = PictureFile.loadPICT(Files.readAllBytes(new java.io.File(dropped).toPath()));
            check(d != null && d.getWidth() == 20 && d.getRGB(5, 5) == img.getRGB(5, 5), "the dropped picture is headerless PICT data");
        } finally {
            if (editor != null) editor.dispose();
            if (res != null) res.child.dispose();
            card.dispose();
            PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }

    /**
     * The 100% preview that accompanies a zoomed editor draws the floating selection too: the lifted pixels are gone
     * from the surface, so without it the selected rectangle looked like a transparent hole.
     */
    static void testPreviewShowsFloating() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        IconEditor editor = null;
        try {
            card.stack.file = Files.createTempDirectory("icon-preview-test").resolve("_stack.xml").toFile();
            java.awt.image.BufferedImage img = new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y = 0; y < 32; y++) for (int x = 0; x < 32; x++) img.setRGB(x, y, 0xFF000000 | (x * 8) << 16 | (y * 8) << 8);
            javax.imageio.ImageIO.write(img, "png", new java.io.File(card.stack.file.getParentFile(), "PICT_1000.png"));
            card.stack.rsrc.addResource(1000, "PICT", "test", "PICT_1000.png");
            editor = new IconEditor(card, card.stack.rsrc, "PICT", 1000);
            editor.tool = new SelectTool();
            editor.tool.mouseDown(4, 4);
            editor.tool.mouseStillDown(12, 12);
            editor.tool.mouseUp(12, 12);
            check(editor.floating != null, "rectangle selection lifts a floating selection");
            check((editor.mainImg.getRGB(6, 6) >>> 24) == 0, "lifted pixels leave the surface");
            // a Backspace/Delete that was pressed and released earlier (GUI.key stays 1 while no card is open to run
            // keyEventCheck) must not discard the selection as soon as the pointer moves over it
            GUI.key[20] = 1; GUI.key[21] = 1;
            PaintTool.owner = editor;
            PaintTool.mouseWithin(6, 6);
            GUI.key[20] = 0; GUI.key[21] = 0;
            check(editor.floating != null, "a released Delete key does not discard the floating selection on hover");
            java.awt.image.BufferedImage shot = new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            java.awt.Graphics2D g = shot.createGraphics();
            FatBitsPreview.paintPreview(editor, g);
            g.dispose();
            check(shot.getRGB(6, 6) == img.getRGB(6, 6), "100% preview shows the floating selection where it was lifted, got " + Integer.toHexString(shot.getRGB(6, 6)));
            check(shot.getRGB(20, 20) == img.getRGB(20, 20), "100% preview shows the rest of the picture");
            // a second selection elsewhere: the preview follows the current floating selection
            editor.tool.mouseDown(6, 6);
            editor.tool.mouseStillDown(16, 16);
            editor.tool.mouseUp(16, 16);
            g = shot.createGraphics();
            FatBitsPreview.paintPreview(editor, g);
            g.dispose();
            java.awt.Point at = editor.floating.position();
            check(shot.getRGB(at.x + 2, at.y + 2) == editor.floating.image.getRGB(2, 2) && (editor.mainImg.getRGB(at.x + 2, at.y + 2) >>> 24) == 0,
                    "100% preview shows the current selection at " + at + ", got " + Integer.toHexString(shot.getRGB(at.x + 2, at.y + 2)));
        } finally {
            if (editor != null) editor.dispose();
            card.dispose();
            PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }

    static void testIconZoom() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        boolean previousBackground = HZ.editBackground;
        int previousZoom = PCARD.zoomChoice;
        IconEditor editor = null;
        try {
            card.stack.file = Files.createTempDirectory("icon-paint-test").resolve("_stack.xml").toFile();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                    "png", new java.io.File(card.stack.file.getParentFile(), "ICON_1000.png"));
            card.stack.rsrc.addResource(1000, "ICON", "test", "ICON_1000.png");
            editor = new IconEditor(card, card.stack.rsrc, "ICON", 1000, 32, 32);
            check(PaintTool.owner == editor, "new icon editor immediately owns its paint actions");
            PaintTool.owner = card;
            new IEActionListener(editor).ChangeTool("Brush");
            check(PaintTool.owner == editor && editor.tool instanceof BrushTool, "icon toolbar selects its own canvas");
            HZ.editBackground = true;
            check(editor.getSurface() == editor.mainImg, "card background mode must not edit the icon checkerboard");
            java.awt.image.BufferedImage checkerboard = PaintUndo.copyInto(null, editor.bgImg);
            editor.setZoom(8);
            PaintTool.owner = card;
            new IEMenuListener(editor).actionPerformed(new java.awt.event.ActionEvent(editor, 0, "FatBits"));
            check(editor.bit == 1 && editor.zoomLabel.getText().equals("100%"),
                    "menu zoom-out updates the displayed magnification");
            check(editor.mainPane.getPreferredSize().width == 32, "zoom-out resizes the canvas");
            PaintTool.owner = card;
            new IEMenuListener(editor).actionPerformed(new java.awt.event.ActionEvent(editor, 0, "FatBits"));
            check(editor.bit == 8 && editor.zoomLabel.getText().equals("800%"),
                    "menu zoom-in updates the displayed magnification");
            editor.tool = new PencilTool();
            GUI.key[14] = 1;
            editor.tool.mouseDown(4, 4);
            GUI.key[14] = 0;
            check(editor.bit == 1 && editor.zoomLabel.getText().equals("100%"),
                    "command-pencil zoom uses the same canvas layout");
            editor.setZoom(4);
            editor.tool = new TypeTool();
            PCARD.zoomChoice = DisplayZoom.ONE_OR_TWO;
            editor.tool.mouseDown(2, 2);
            editor.tool.mouseUp(2, 2);
            check(((TypeTool)editor.tool).area.getX() == 8, "icon text ignores the card display scale");
            ((TypeTool)editor.tool).area.setText("A");
            editor.setZoom(8);
            check(((TypeTool)editor.tool).area == null, "zoom commits pending text before changing scale");
            check(!PaintTool.isAllTransparent(editor.mainImg), "zoom keeps typed pixels");
            GMenuPaint.applyHistory(editor, false);
            check(PaintTool.isAllTransparent(editor.mainImg), "text committed by zoom remains undoable");
            check(PaintUndo.redo(editor), "redo targets the icon, not its checkerboard");
            check(!PaintTool.isAllTransparent(editor.mainImg), "redo restores icon pixels");
            for (int y=0; y<32; y++) for (int x=0; x<32; x++)
                check(editor.bgImg.getRGB(x,y) == checkerboard.getRGB(x,y), "checkerboard remains unchanged");
            java.awt.image.BufferedImage replacement = PaintUndo.copyInto(null, editor.mainImg);
            editor.setSurface(replacement);
            check(editor.mainImg == replacement, "filters replace icon pixels in card background mode");
            // a stale command-key state (Cmd-+ zoomed the editor while a child had the focus, so the key-up never
            // reached GUI.key) must not turn a plain pencil click into a Cmd-click that leaves the magnification
            editor.setZoom(32);
            GUI.key[14] = 2;
            editor.tool = new PencilTool();
            IconGUI stale = new IconGUI(editor);
            stale.mousePressed(new MouseEvent(editor.mainPane, MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(), 0, 4*editor.zoom(), 4*editor.zoom(), 1, false, MouseEvent.BUTTON1));
            stale.mouseReleased(new MouseEvent(editor.mainPane, MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(), 0, 4*editor.zoom(), 4*editor.zoom(), 1, false, MouseEvent.BUTTON1));
            check(editor.bit == 32 && GUI.key[14] == 0, "a plain click resyncs the command key and keeps the zoom");
            check(editor.mainImg.getRGB(4,4) == 0xff000000, "the plain click drew with the pencil");
            editor.setZoom(8);

            editor.mainImg.setRGB(20,20,0);
            editor.tool = new PencilTool();
            PaintTool.owner = card;
            IconGUI input = new IconGUI(editor);
            input.mousePressed(new MouseEvent(editor.mainPane, MouseEvent.MOUSE_PRESSED,
                    System.currentTimeMillis(), 0, 20*editor.zoom(), 20*editor.zoom(), 1, false, MouseEvent.BUTTON1));
            input.mouseReleased(new MouseEvent(editor.mainPane, MouseEvent.MOUSE_RELEASED,
                    System.currentTimeMillis(), 0, 20*editor.zoom(), 20*editor.zoom(), 1, false, MouseEvent.BUTTON1));
            check(editor.mainImg.getRGB(20,20) == 0xff000000, "canvas input draws into the icon even when another owner was active");
            editor.tool = new EraserTool();
            editor.tool.mouseDown(20,20);
            editor.tool.mouseUp(20,20);
            check((editor.mainImg.getRGB(20,20) >>> 24) == 0, "icon eraser stays transparent in card background mode");
            check(PaintUndo.undo(editor), "eraser is undoable");
            check(editor.mainImg.getRGB(20,20) == 0xff000000, "undo restores the icon stroke");
            check(editor.save(), "edited icon saves");
            check(card.stack.rsrc.getImage(1000, "ICON").getRGB(20,20) == 0xff000000,
                    "saved native icon reloads the edited pixels");
        } finally {
            GUI.key[14] = 0;
            HZ.editBackground = previousBackground;
            PCARD.zoomChoice = previousZoom;
            if (editor != null) editor.dispose();
            card.dispose(); PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }

    /** The card's pending paint work must land on the card even while an icon editor was the last canvas used. */
    static void testOwnerHandoff() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        boolean previousBackground = HZ.editBackground;
        IconEditor editor = null;
        try {
            HZ.editBackground = false;
            card.stack.file = Files.createTempDirectory("icon-paint-test").resolve("_stack.xml").toFile();
            javax.imageio.ImageIO.write(new java.awt.image.BufferedImage(32, 32, java.awt.image.BufferedImage.TYPE_INT_ARGB),
                    "png", new java.io.File(card.stack.file.getParentFile(), "ICON_1000.png"));
            card.stack.rsrc.addResource(1000, "ICON", "test", "ICON_1000.png");
            card.mainPane = new MyPanel(card);
            card.mainPane.setBounds(0, 0, 100, 60);
            card.mainImg = new java.awt.image.BufferedImage(100, 60, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            card.bgImg = new java.awt.image.BufferedImage(100, 60, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            card.fore = new CPButton(java.awt.Color.BLACK, 0, 0, false);
            PaintTool.owner = card;
            // a floating selection on the card
            java.awt.image.BufferedImage stamp = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
            for (int y=0; y<4; y++) for (int x=0; x<4; x++) stamp.setRGB(x, y, 0xFFFF0000);
            card.tool = new PencilTool();
            PaintTool.pasteAsSelection(stamp);
            check(card.tool instanceof SelectTool && card.floating!=null, "card has a floating selection");
            card.floating.x = 20; card.floating.y = 20;
            // the icon editor becomes the active canvas
            editor = new IconEditor(card, card.stack.rsrc, "ICON", 1000, 32, 32);
            check(PaintTool.owner == editor, "icon editor is the active canvas");
            java.awt.image.BufferedImage iconBefore = PaintUndo.copyInto(null, editor.mainImg);
            // card navigation ends the card's tool: the selection must land on the card, not on the icon
            PaintTool.endCardTool();
            check(card.mainImg.getRGB(21, 21) == 0xFFFF0000, "card selection committed to the card");
            for (int y=0; y<32; y++) for (int x=0; x<32; x++)
                check(editor.mainImg.getRGB(x, y) == iconBefore.getRGB(x, y), "icon untouched by the card's commit");
            // a picture dropped on the card goes to the card
            PaintTool.owner = editor;
            card.tool = new PencilTool();
            MyPaintDropListener.pastePicture(stamp);
            check(PaintTool.owner == card && card.tool instanceof SelectTool, "card drop selects the card canvas");
            check(editor.floating == null || editor.floating != card.floating, "icon editor keeps its own buffers");
            card.tool.end();
            check(card.mainImg.getRGB(1, 1) == 0xFFFF0000, "dropped picture committed on the card");
            // closing the editor from its menu hands the paint tools back to the card
            PaintTool.owner = editor;
            new IEMenuListener(editor).actionPerformed(new java.awt.event.ActionEvent(editor, 0, "Close"));
            check(!editor.isDisplayable(), "Close menu disposed the editor");
            check(PaintTool.owner == card, "closed editor no longer owns the paint tools");
            editor = null;
        } finally {
            HZ.editBackground = previousBackground;
            if (editor != null) editor.dispose();
            card.dispose(); PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }

    static void testFontSize() throws Exception {
        PCARD previous = PCARD.pc;
        PCARDFrame previousOwner = PaintTool.owner;
        PCARD card = settings();
        PCARDFrame canvas = new PCARDFrame();
        try {
            canvas.mainPane = new MyPanel(canvas);
            canvas.tool = new TypeTool();
            canvas.bit = 8;
            PaintTool.owner = canvas;
            TBButton button = new TBButton("Type", 0, 0);
            Timer close = new Timer(50, e -> {
                for (Window w : canvas.getOwnedWindows()) {
                    if (w instanceof GFontDialog && w.isVisible()) w.dispose();
                }
            });
            close.start();
            try {
                new TBButtonListener().mouseClicked(new MouseEvent(button, MouseEvent.MOUSE_CLICKED,
                        System.currentTimeMillis(), 0, 1, 1, 2, false, MouseEvent.BUTTON1));
            } finally { close.stop(); }
            check(card.textSize == 14, "accepting a font at 8x must keep logical size 14, got " + card.textSize);
        } finally {
            canvas.dispose(); card.dispose(); PCARD.pc = previous; PaintTool.owner = previousOwner;
        }
    }
}
