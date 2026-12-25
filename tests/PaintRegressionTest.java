import java.awt.Color;
import java.awt.Component;
import java.awt.Graphics2D;
import java.awt.GraphicsEnvironment;
import java.awt.Point;
import java.awt.Rectangle;
import java.awt.event.MouseEvent;
import java.awt.image.BufferedImage;

import javax.swing.JPanel;
import javax.swing.JScrollPane;
import javax.swing.JTextArea;
import javax.swing.SwingUtilities;

//ペイントツールの回帰テスト。
//塗りつぶし・座標変換・ブレンド範囲は表示無しで動く。サーフェースの入れ替え、
//Undo/Redo、レイヤー分離、選択移動はPCARDFrame(JFrame)が必要なので、
//ヘッドレス環境ではスキップする。
public class PaintRegressionTest {
	public static void main(String[] args) throws Exception {
		try{
			testSnapshotImageFormats();
			testBinarizationUsesAlpha();
			testFloodFillThinLine();
			testFloodFillCorridor();
			testGradFillZeroWidth();
			testBlendOffsetKeepsPixels();
			testBlendLevelForDarken();
			testSelectToolMoveRect();
			testMouseCoordinateThroughScrollPane();
			testLassoClearWhiteFromEdges();
			testMaskOutline();
			testDrawingMath();
			testPowerKeyMap();
			testFloodFillTolerance();
			testTraceEdges();
			testFloatingTransform();
			testScaledRect();
			testGradFillRadialAndAlpha();
			testPatternFromImage();
			testSelectionMaskMath();
			if(GraphicsEnvironment.isHeadless()){
				TestSkip.part("headless: the display-dependent tests are not run");
				System.out.println("Paint regression tests passed.");
			}
			else{
				SwingUtilities.invokeAndWait(() -> {
					try{
						testSetSurfaceKeepsLayersSeparate();
						testUndoRedo();
						testDiffHistoryIsSmall();
						testHistorySequence();
						testFloatingHistory();
						testTextHistory();
						testLeavingFatBitsResetsOffsets();
						testTextCommitIgnoresDisplayScale();
						testTextPreviewScale();
						testEraserCellAtHighZoom();
						testRestoredClassicTools();
						testClassicDrawingOptions();
						testGradientShapeFill();
						testFilledOvalHasNoHoles();
						testEyedropperTool();
						testUserMouseIgnoredWhileHandlerRuns();
						testPatternClipboardAndFiles();
						testSelectionMoveKeepsLayersSeparate();
						testBrushPreviewLayer();
						testPanelRendersLayers();
						testLassoSelectionAndOverlay();
						testIrregularSelectionRotation();
						testPaintListenerRoundTrip();
						testQuickColorPalette();
						testPatternGrid();
						testModelessColorDialog();
						testToolOptionPopups();
						testGradientAngleDial();
						testMultiSpace();
						testSymmetry();
						testSmudgeAndStamp();
						testLayerCompositing();
						testTransformHandles();
						testFloatingDragRepaintCoversHandles();
						testPowerKeysOnCanvas();
						testTypeToolFollowsSettings();
						testFractionalZoom();
						testBrushQuality();
						testTabletPressure();
						testClassicBrushShapes();
						testSelectionAddSubtract();
						testSelectionReshape();
						testPaintFileRoundTrip();
						testPaintScriptProperties();
						testTintAndBlend();
						testTextureFill();
						testDrawingGridSize();
					}catch(Exception e){
						throw new RuntimeException(e);
					}
				});
				testColorDialogLiveApply();
				System.out.println("Paint regression tests passed.");
			}
			System.exit(0);
		}catch(Throwable t){
			t.printStackTrace();
			System.exit(1);
		}
	}

	static void testSnapshotImageFormats(){
		for(int type : new int[]{BufferedImage.TYPE_INT_RGB, BufferedImage.TYPE_3BYTE_BGR, BufferedImage.TYPE_BYTE_INDEXED}){
			BufferedImage src = new BufferedImage(4,4,type);
			src.setRGB(1,1,0xFF123456);
			BufferedImage copy = PaintUndo.copyInto(null, src);
			check(copy.getRGB(1,1)==src.getRGB(1,1), "snapshot preserves imported image colors");
		}
	}

	//パターンボタンのポップアップ(PatButton.PatternGrid)。本物のHyperCardと同じ
	//4列×10段の升目で、番号は列ごとに上から下(12番=黒は2列目の2段目)。升を
	//押した瞬間にパターンが決まってポップアップが閉じ、set patternでも絵が
	//変わること(以前は40個の縦長なチェックメニューだった)。
	static void testPatternGrid() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		frame.stack = new OStack(frame);
		javax.swing.JFrame host = new javax.swing.JFrame();
		try{
			PatButton btn = new PatButton(11, 0, 0);
			host.setLayout(null);
			host.add(btn);
			host.setSize(200, 100);
			host.setVisible(true);
			PatButton.PatternGrid grid = null;
			for(Component c : btn.popup.getComponents()) if(c instanceof PatButton.PatternGrid) grid = (PatButton.PatternGrid)c;
			check(grid!=null, "pattern popup holds the grid panel");
			check(grid.getPreferredSize().width < grid.getPreferredSize().height, "grid is 4 columns by 10 rows");
			btn.popup.show(btn, 0, btn.getHeight());
			check(btn.popup.isVisible(), "pattern popup opens");
			BufferedImage img = new BufferedImage(grid.getWidth(), grid.getHeight(), BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = img.createGraphics();
			grid.paint(g);
			g.dispose();
			javax.imageio.ImageIO.write(img, "png", new java.io.File(System.getProperty("java.io.tmpdir"), "pattern-grid.png"));
			int cell = PatButton.CELL+PatButton.GAP;
			//2列目2段目(12番=黒)の中は黒、1列目1段目(1番=白)の中は白
			check((img.getRGB(cell+cell/2, cell+cell/2)&0xFFFFFF)==0x000000, "pattern 12 (black) sits at column 2 row 2");
			check((img.getRGB(cell/2+2, cell/2+2)&0xFFFFFF)==0xFFFFFF, "pattern 1 (white) sits at column 1 row 1");
			//3列目1段目を押す → 21番(index 20)
			grid.dispatchEvent(new java.awt.event.MouseEvent(grid, java.awt.event.MouseEvent.MOUSE_PRESSED, System.currentTimeMillis(), 0, 2*cell+cell/2, cell/2, 1, false, java.awt.event.MouseEvent.BUTTON1));
			check(btn.pattern==20, "clicking column 3 row 1 selects pattern 21: "+btn.pattern);
			check(!btn.popup.isVisible(), "pattern popup closes after the click");
			javax.swing.Icon before = btn.getIcon();
			btn.select(0);
			check(btn.pattern==0 && btn.getIcon()!=before, "select() updates the button icon");
			PatternEditor editor=new PatternEditor(btn,0);
			editor.cells[2][3]=PatternEditor.INK_FORE;
			BufferedImage edited=editor.makeImage();
			check(edited.getWidth()==8 && edited.getHeight()==8, "pattern editor produces an 8x8 pattern");
			check(edited.getRGB(3,2)==0xFF000000 && edited.getRGB(0,0)==0xFFFFFFFF,
				"pattern editor preserves individual black/white dots");
			//カラーパターン: 黒=前景色、白=背景色、色付きドットは固定色
			editor.cells[0][1]=0xFF00FF00;
			BufferedImage colored=PaintTool.colorizePattern(editor.makeImage(), new Color(255,0,0), new Color(0,0,255,128));
			check(colored.getRGB(3,2)==0xFFFF0000, "black dots take the foreground colour");
			check(colored.getRGB(0,0)==0x800000FF, "white dots take the background colour (with its alpha)");
			check(colored.getRGB(1,0)==0xFF00FF00, "coloured dots keep their own colour");
			//変形: 前景/背景の入れ替えは固定色に触らない、ずらしは巻き付く
			editor.invert();
			check(editor.cells[2][3]==PatternEditor.INK_BACK && editor.cells[0][0]==PatternEditor.INK_FORE
				&& editor.cells[0][1]==0xFF00FF00, "invert swaps only fore/back inks");
			editor.shift(-1,0);
			check(editor.cells[0][0]==0xFF00FF00 && editor.cells[0][7]==PatternEditor.INK_FORE, "shift wraps around");
			editor.setSide(16);
			check(editor.makeImage().getWidth()==16 && editor.cells[8][8]==editor.cells[0][0], "16x16 tiles the 8x8 pattern");
			editor.setSide(64);
			check(editor.makeImage().getWidth()==64, "64x64 is the largest ppat size offered");
			check(PatButton.ppatSide(12)==16 && PatButton.ppatSide(100)==64 && PatButton.ppatSide(3)==8, "sizes round up to a power of two (ppat rule)");
			//パレットの升目とボタンは前景色/背景色で色付けされる
			PCARDFrame pf = new PCARDFrame();
			pf.fore = new CPButton(new Color(255,0,0),0,0,false);
			pf.back = new CPButton(new Color(0,0,255),0,1,true);
			btn.frame = pf;
			btn.select(11);
			BufferedImage ci = btn.colorized(11);
			check(ci.getRGB(0,0)==0xFFFF0000, "pattern 12 (black) shows in the foreground colour");
			check(btn.colorized(0).getRGB(0,0)==0xFF0000FF, "pattern 1 (white) shows in the background colour");

			//保存はppat: スタックのフォルダにPAT_n.ppatが書かれ、読み直すと同じ絵になる
			java.io.File dir = java.nio.file.Files.createTempDirectory("hzpat").toFile();
			frame.stack.file = new java.io.File(dir, "_stack.xml");
			for(int i=0;i<40;i++) frame.stack.Pattern[i] = "PAT_"+(i+1)+".png";
			BufferedImage toStore = new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<16;y++) for(int x=0;x<16;x++) toStore.setRGB(x,y, (x+y)%3==0 ? 0xFF000000 : (x+y)%3==1 ? 0xFFFFFFFF : 0xFF00A0FF);
			btn.store(4, toStore);
			check("PAT_5.ppat".equals(frame.stack.Pattern[4]), "store() switches the stack entry to the ppat file: "+frame.stack.Pattern[4]);
			BufferedImage back = PatButton.loadPatternFile(new java.io.File(dir,"PAT_5.ppat"));
			check(back!=null && back.getWidth()==16 && back.getHeight()==16, "ppat file reloads with its size");
			boolean same = back!=null;
			for(int y=0;same && y<16;y++) for(int x=0;x<16;x++) if((back.getRGB(x,y)&0xFFFFFF)!=(toStore.getRGB(x,y)&0xFFFFFF)){ same=false; break; }
			check(same, "ppat round trip keeps the colours");

			//HyperTalk: pattern N の imageData / text / width / height と brushColor 等
			java.lang.reflect.Method init = TTalk.class.getDeclaredMethod("init");
			init.setAccessible(true);
			TTalk.talk = new TTalk();
			init.invoke(TTalk.talk);
			PCARD.pc.pat = btn; PCARD.pc.fore = pf.fore; PCARD.pc.back = pf.back;
			MemoryData mem = new MemoryData();
			mem.treeset = new java.util.TreeSet<String>(); mem.nameList = new java.util.ArrayList<String>(); mem.valueList = new java.util.ArrayList<String>();
			check("16".equals(TTalk.Evalution("the width of pattern 5", mem, null, null)), "the width of pattern 5");
			check("16".equals(TTalk.Evalution("the height of pattern 5", mem, null, null)), "the height of pattern 5");
			String data = TTalk.Evalution("the imageData of pattern 5", mem, null, null);
			check(data.length()==16*16*4 && (data.charAt(2*4+1)&0xFF)==0x00 && (data.charAt(2*4+2)&0xFF)==0xA0 && (data.charAt(2*4+3)&0xFF)==0xFF,
				"the imageData of pattern 5 is 4 bytes per dot (0,R,G,B): "+data.length());
			java.lang.reflect.Method exec = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
			exec.setAccessible(true);
			exec.invoke(new TTalk(), null, null, "test", "set the text of pattern 3 to \"10101010\" & return & \"01010101\"", mem, new String[0], 1);
			check("8".equals(TTalk.Evalution("the width of pattern 3", mem, null, null)) && btn.patterns[2].getRGB(0,0)==0xFF000000 && btn.patterns[2].getRGB(1,0)==0xFFFFFFFF
				&& btn.patterns[2].getRGB(0,1)==0xFFFFFFFF, "set the text of pattern 3 writes 1/0 rows");
			check(TTalk.Evalution("line 1 of the text of pattern 3", mem, null, null).equals("10101010"), "the text of pattern 3 reads back");
			exec.invoke(new TTalk(), null, null, "test", "set the width of pattern 3 to 32", mem, new String[0], 1);
			check(btn.patterns[2].getWidth()==32 && btn.patterns[2].getHeight()==8, "set the width of pattern 3 to 32 tiles the pattern");
			exec.invoke(new TTalk(), null, null, "test", "set the brushColor to 65535,0,0\nset the brushBackColor to transparent\nset the fillPattern to 7", mem, new String[0], 1);
			check(pf.fore.color.getRed()==255 && pf.fore.color.getGreen()==0, "set the brushColor changes the foreground colour");
			check(pf.back.color.getAlpha()==0 && "transparent".equals(TTalk.Evalution("the penBackColor", mem, null, null)), "set the brushBackColor to transparent");
			check(btn.pattern==6 && "7".equals(TTalk.Evalution("the brushPattern", mem, null, null)), "fillPattern/brushPattern are the pattern number");
			check("255,0,0".equals(TTalk.Evalution("the penColor", mem, null, null)), "the penColor reads as r,g,b of 0-255: "+TTalk.Evalution("the penColor", mem, null, null));
		}finally{
			host.dispose();
			PCARD.pc = saved;
		}
	}

	//ツールパレットの色ボタンを押すと出るクイックパレット(CPButton.showPalette)。
	//色のマスを押した瞬間にボタンの色が変わり、パレットが閉じ、最近使った色に
	//加わること(以前は色選択ダイアログでOKを押すまで色が決まらなかった)。
	static void testQuickColorPalette() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		javax.swing.JFrame host = new javax.swing.JFrame();
		try{
			CPButton btn = new CPButton(Color.BLACK, 0, 0, false);
			host.setLayout(null);
			host.add(btn);
			host.setSize(200, 100);
			host.setVisible(true);
			CPButton.recentColors.clear();

			btn.showPalette();
			check(btn.palettePopup!=null && btn.palettePopup.isVisible(), "quick palette pops up on click");
			java.util.List<JPanel> swatches = new java.util.ArrayList<JPanel>();
			collectSwatches(btn.palettePopup, swatches);
			check(swatches.size()>=256, "quick palette shows the 256 Mac system colors: "+swatches.size());
			JPanel red = null;
			for(JPanel p : swatches) if(p.getBackground().equals(new Color(0xFF0000))) red = p;
			check(red!=null, "pure red is among the swatches");
			red.dispatchEvent(new java.awt.event.MouseEvent(red, java.awt.event.MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1));
			check(btn.color.equals(new Color(0xFF0000)), "pressing a swatch sets the button color immediately: "+btn.color);
			check(!btn.palettePopup.isVisible(), "the palette closes as soon as a swatch is pressed");
			check(CPButton.recentColors.size()==1 && CPButton.recentColors.get(0).equals(new Color(0xFF0000)),
				"the picked color goes to the recent colors row");

			//2回目はrecent行にも赤が並び、そこから選んでも同じように決まる
			btn.makeIcon(Color.BLACK);
			btn.showPalette();
			swatches.clear();
			collectSwatches(btn.recentPanel, swatches);
			check(swatches.size()==1 && swatches.get(0).getBackground().equals(new Color(0xFF0000)),
				"the recent row lists the previously picked color");
			swatches.get(0).dispatchEvent(new java.awt.event.MouseEvent(swatches.get(0), java.awt.event.MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1));
			check(btn.color.equals(new Color(0xFF0000)), "picking from the recent row works too");
			check(CPButton.recentColors.size()==1, "re-picking a recent color does not duplicate it");

			//白黒限定(IconEditor)のボタンはパレットを出さずに白黒を切り替えるだけ
			CPButton mono = new CPButton(Color.BLACK, 0, 1, false);
			mono.monochromeOnly = true;
			host.add(mono);
			mono.doClick();
			check(mono.color.equals(Color.WHITE) && mono.palettePopup==null, "monochrome buttons still just toggle black/white");
		}finally{
			host.dispose();
			PCARD.pc = saved;
		}
	}

	//「その他の色…」で開く従来ダイアログはモードレス(GColorDialog.open)で、
	//出したままペイントツールを使える。色を変えた瞬間にボタンへ反映、外から
	//(スポイト等で)ボタンの色が変わればダイアログにも反映、別のボタンで開けば
	//同じウインドウが付け替わり、Cancelで元の色に戻り、ボタンのウインドウが
	//閉じられればダイアログも閉じること。
	static void testModelessColorDialog() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		javax.swing.JFrame host = new javax.swing.JFrame();
		try{
			CPButton fore = new CPButton(Color.BLACK, 0, 0, false);
			CPButton back = new CPButton(Color.WHITE, 0, 1, true);
			host.setLayout(null);
			host.add(fore);
			host.add(back);
			host.setSize(200, 100);
			host.setVisible(true);
			CPButton.recentColors.clear();

			fore.openColorDialog();
			GColorDialog dlg = GColorDialog.modeless;
			check(dlg!=null && dlg.isVisible(), "Other Colors… opens the dialog without blocking");
			check(dlg.getModalityType()==java.awt.Dialog.ModalityType.MODELESS, "the dialog is modeless so paint tools stay usable");
			check("Foreground Color".equals(dlg.getTitle()), "the title names the button: "+dlg.getTitle());
			check(GColorDialog.chooser.getColor().equals(Color.BLACK), "the chooser starts at the button color");

			GColorDialog.chooser.setColor(Color.BLUE);
			check(fore.color.equals(Color.BLUE), "changing the chooser applies to the button at once: "+fore.color);

			//スポイト等で外から色が変わったらダイアログも追随(liveの往復で無限ループしない)
			fore.makeIcon(Color.GREEN);
			check(GColorDialog.chooser.getColor().equals(Color.GREEN), "external color changes show up in the open dialog");
			check(fore.color.equals(Color.GREEN), "syncing the dialog does not disturb the button");

			//別のボタンで開くと同じウインドウが付け替わり、前のボタンの色は確定
			back.openColorDialog();
			check(GColorDialog.modeless==dlg && dlg.isVisible(), "opening for another button reuses the same window");
			check("Background Color".equals(dlg.getTitle()), "the title follows the new button: "+dlg.getTitle());
			check(fore.color.equals(Color.GREEN), "the previous button keeps its color");
			check(CPButton.recentColors.contains(Color.GREEN), "the previous button's final color is committed to recent colors");
			check(GColorDialog.chooser.getColor().equals(Color.WHITE), "the chooser shows the new button's color");
			GColorDialog.chooser.setColor(Color.RED);
			check(back.color.equals(Color.RED) && fore.color.equals(Color.GREEN), "changes now go to the new button only");

			//同じボタンでもう一度開いても何も変わらない
			back.openColorDialog();
			check(GColorDialog.modeless==dlg && back.color.equals(Color.RED), "re-opening for the same button just fronts the window");

			//Cancelで元の色に戻って閉じる
			findButton(dlg, "Cancel").doClick();
			check(back.color.equals(Color.WHITE), "Cancel reverts the button: "+back.color);
			check(!dlg.isDisplayable() && GColorDialog.modeless==null, "Cancel closes the modeless dialog");
			check(!CPButton.recentColors.contains(Color.RED), "a cancelled color is not remembered");

			//ボタンのウインドウが閉じられたらダイアログも閉じる(色は確定)
			fore.openColorDialog();
			GColorDialog dlg2 = GColorDialog.modeless;
			GColorDialog.chooser.setColor(Color.YELLOW);
			host.dispose();
			check(!dlg2.isDisplayable() && GColorDialog.modeless==null, "closing the button's window closes the dialog");
			check(fore.color.equals(Color.YELLOW) && CPButton.recentColors.get(0).equals(Color.YELLOW),
				"the color chosen so far is kept and remembered");

			//閉じた後は共有chooserを触ってもボタンに影響しない
			GColorDialog.chooser.setColor(Color.PINK);
			check(fore.color.equals(Color.YELLOW), "no stale live listener remains on the shared chooser");
		}finally{
			host.dispose();
			PCARD.pc = saved;
		}
	}

	//ツールをダブルクリックしたときのオプション(GToolOptions)。見た目付きの
	//マス目を押した瞬間に値が変わること、今の値(スクリプトで変えた値も)が
	//開くたびに強調表示されること、スライダーは動かした瞬間に効くこと。
	static void testToolOptionPopups() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		PCARDFrame owner = newFrame(20, 20);
		owner.trans = new TransButton("Transparency", 0, 0);
		int savedBrush = PaintTool.brushSize; float savedLine = PaintTool.lineSize; int savedSpray = PaintTool.sprayRadius;
		int savedSides = PaintTool.regPolySides; int savedWand = PaintTool.smartSelectPercent; int savedAlpha = PaintTool.alpha;
		try{
			check(GToolOptions.build("Pencil")==null && !GToolOptions.hasOptions("Pencil"), "tools without options get no popup");

			//ブラシ: 8つのマス、今の値が1つだけ強調、押すと即反映
			PaintTool.brushSize = 3;
			javax.swing.JPopupMenu popup = GToolOptions.build("Brush");
			java.util.List<GToolOptions.OptionCell> cells = cellsOf(popup);
			check(cells.size()==8, "brush popup shows one cell per size: "+cells.size());
			check(selectedLabels(cells).equals("3"), "the current brush size is highlighted: "+selectedLabels(cells));
			press(cells.get(6));
			check(PaintTool.brushSize==16, "pressing a brush cell applies at once: "+PaintTool.brushSize);
			check(!popup.isVisible(), "the popup closes after a pick");
			//筆圧のチェック: 今の設定を映し、押すと即反映
			boolean pSize = PaintTool.pressureSize, pOpacity = PaintTool.pressureOpacity;
			try{
				PaintTool.pressureSize = true; PaintTool.pressureOpacity = false;
				popup = GToolOptions.build("Brush");
				javax.swing.JCheckBox sizeBox = findCheck(popup, "Size"), opacityBox = findCheck(popup, "Opacity");
				check(sizeBox!=null && opacityBox!=null, "brush popup has the pen pressure checks");
				check(sizeBox.isSelected() && !opacityBox.isSelected(), "the checks show the current pressure settings");
				opacityBox.doClick();
				sizeBox.doClick();
				check(!PaintTool.pressureSize && PaintTool.pressureOpacity, "clicking a check applies at once");
			}finally{ PaintTool.pressureSize = pSize; PaintTool.pressureOpacity = pOpacity; }

			//線: スクリプトでの変更(set the lineSize)も開いたときに反映される
			PaintTool.lineSize = 1.5f;
			cells = cellsOf(GToolOptions.build("Line"));
			check(cells.size()==13 && selectedLabels(cells).equals("1.5"), "line popup highlights the value set elsewhere: "+selectedLabels(cells));
			press(cells.get(0));
			check(PaintTool.lineSize==0f, "the hairline cell sets lineSize 0: "+PaintTool.lineSize);

			//四角/楕円: 塗りつぶしの2択
			owner.fill = false;
			cells = cellsOf(GToolOptions.build("Oval"));
			check(cells.size()==2 && selectedLabels(cells).equals("Don't Fill"), "fill popup highlights the current mode: "+selectedLabels(cells));
			press(cells.get(1));
			check(owner.fill, "pressing the filled shape turns Draw Filled on");
			check(selectedLabels(cellsOf(GToolOptions.build("Rect"))).equals("Fill"), "Rect shares the same fill setting");
			check(selectedLabels(cellsOf(GToolOptions.build("RoundRect"))).equals("Fill"), "Round Rect shares the same fill setting");
			check(selectedLabels(cellsOf(GToolOptions.build("Curve"))).equals("Fill"), "Curve shares the same fill setting");

			//スプレー・正多角形
			press(cellsOf(GToolOptions.build("SprayCan")).get(7));
			check(PaintTool.sprayRadius==32, "spray cell applies the radius: "+PaintTool.sprayRadius);
			press(cellsOf(GToolOptions.build("RegPoly")).get(0));
			check(PaintTool.regPolySides==3, "polygon cell applies the side count: "+PaintTool.regPolySides);

			//スライダー: 自動選択の許容範囲と透明度は動かした瞬間に効く
			PaintTool.smartSelectPercent = 5;
			javax.swing.JSlider slider = sliderOf(GToolOptions.build("MagicWand"));
			check(slider.getValue()==5, "tolerance slider starts at the current value: "+slider.getValue());
			slider.setValue(20);
			check(PaintTool.smartSelectPercent==20, "moving the tolerance slider applies at once: "+PaintTool.smartSelectPercent);

			PaintTool.alpha = 100;
			slider = sliderOf(GToolOptions.build("Transparency"));
			check(slider.getValue()==0, "transparency slider shows 0% when opaque");
			slider.setValue(40);
			check(PaintTool.alpha==60, "transparency 40% means alpha 60: "+PaintTool.alpha);
			check("40%".equals(owner.trans.getText()), "the palette button shows the new transparency: "+owner.trans.getText());
		}finally{
			PaintTool.brushSize = savedBrush; PaintTool.lineSize = savedLine; PaintTool.sprayRadius = savedSpray;
			PaintTool.regPolySides = savedSides; PaintTool.smartSelectPercent = savedWand; PaintTool.alpha = savedAlpha;
			PCARD.pc = saved;
		}
	}

	//グラデーションボタン右クリックの角度ダイヤル(GToolOptions.showGradientAngle)。
	//以前は「角度 0〜350」の36項目メニューだった。ダイヤルを押した/ドラッグ
	//した位置の向きがそのままボタンの角度になり(shiftで15°刻み)、数値と
	//ボタンのアイコンもその場で更新されること。
	static void testGradientAngleDial() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		PCARDFrame owner = newFrame(20, 20);
		owner.fore = new CPButton(Color.RED, 0, 0, false);
		owner.back = new CPButton(Color.BLUE, 0, 1, false);
		try{
			GradButton btn = new GradButton(Color.BLACK, Color.WHITE, 0, 0);
			btn.use = true;
			btn.angle = Math.toRadians(90);
			JPanel content = GToolOptions.gradientAngleContent(btn);
			GToolOptions.AngleDial dial = null;
			javax.swing.JLabel val = null;
			for(Component c : allChildren(content)){
				if(c instanceof GToolOptions.AngleDial) dial = (GToolOptions.AngleDial)c;
				if(c instanceof javax.swing.JLabel && "value".equals(c.getName())) val = (javax.swing.JLabel)c;
			}
			check(dial!=null && val!=null, "the popup has a dial and a value label");
			check(dial.degrees()==90 && "90°".equals(val.getText()), "the dial starts at the button's angle: "+val.getText());

			dial.setSize(GToolOptions.AngleDial.SIZE, GToolOptions.AngleDial.SIZE);
			int cx = GToolOptions.AngleDial.SIZE/2;
			//真下を押す→0°(上から下へのグラデーション)
			dial.dispatchEvent(new java.awt.event.MouseEvent(dial, java.awt.event.MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, cx, cx+30, 1, false, java.awt.event.MouseEvent.BUTTON1));
			check(dial.degrees()==0 && Math.abs(btn.angle)<1e-9, "pressing straight down sets 0°: "+dial.degrees());
			check("0°".equals(val.getText()), "the value label follows: "+val.getText());
			check(btn.getIcon()!=null, "the gradient button icon is redrawn at once");

			//左上へドラッグ→ 225°付近(0°が下、90°が右、時計回り)。shift付きなら15°刻みに丸める
			dial.dispatchEvent(new java.awt.event.MouseEvent(dial, java.awt.event.MouseEvent.MOUSE_DRAGGED,
				System.currentTimeMillis(), 0, cx-30, cx-31, 0, false, java.awt.event.MouseEvent.BUTTON1));
			check(dial.degrees()==224 && Math.abs(Math.toDegrees(btn.angle)-224)<1e-9, "dragging follows the pointer at 1° steps: "+dial.degrees());
			dial.dispatchEvent(new java.awt.event.MouseEvent(dial, java.awt.event.MouseEvent.MOUSE_DRAGGED,
				System.currentTimeMillis(), java.awt.event.InputEvent.SHIFT_DOWN_MASK, cx-30, cx-31, 0, false, java.awt.event.MouseEvent.BUTTON1));
			check(dial.degrees()==225, "shift snaps to 15° steps: "+dial.degrees());

			//中心のごく近くは無視(向きが決まらない)
			dial.dispatchEvent(new java.awt.event.MouseEvent(dial, java.awt.event.MouseEvent.MOUSE_PRESSED,
				System.currentTimeMillis(), 0, cx+1, cx, 1, false, java.awt.event.MouseEvent.BUTTON1));
			check(dial.degrees()==225, "a press at the centre leaves the angle alone");
		}finally{
			PCARD.pc = saved;
		}
	}

	private static java.util.List<Component> allChildren(java.awt.Container c){
		java.util.List<Component> out = new java.util.ArrayList<Component>();
		for(Component child : c.getComponents()){
			out.add(child);
			if(child instanceof java.awt.Container) out.addAll(allChildren((java.awt.Container)child));
		}
		return out;
	}

	private static java.util.List<GToolOptions.OptionCell> cellsOf(java.awt.Container c){
		java.util.List<GToolOptions.OptionCell> out = new java.util.ArrayList<GToolOptions.OptionCell>();
		for(Component child : c.getComponents()){
			if(child instanceof GToolOptions.OptionCell) out.add((GToolOptions.OptionCell)child);
			else if(child instanceof java.awt.Container) out.addAll(cellsOf((java.awt.Container)child));
		}
		return out;
	}
	private static javax.swing.JSlider sliderOf(java.awt.Container c){
		for(Component child : c.getComponents()){
			if(child instanceof javax.swing.JSlider) return (javax.swing.JSlider)child;
			if(child instanceof java.awt.Container){
				javax.swing.JSlider s = sliderOf((java.awt.Container)child);
				if(s!=null) return s;
			}
		}
		return null;
	}
	private static String selectedLabels(java.util.List<GToolOptions.OptionCell> cells){
		StringBuilder sb = new StringBuilder();
		for(GToolOptions.OptionCell cell : cells) if(cell.selected){ if(sb.length()>0) sb.append(","); sb.append(cell.label); }
		return sb.toString();
	}
	private static void press(Component c){
		c.dispatchEvent(new java.awt.event.MouseEvent(c, java.awt.event.MouseEvent.MOUSE_PRESSED,
			System.currentTimeMillis(), 0, 1, 1, 1, false, java.awt.event.MouseEvent.BUTTON1));
	}

	private static void collectSwatches(java.awt.Container c, java.util.List<JPanel> out){
		for(Component child : c.getComponents()){
			if(child instanceof JPanel && child.getMouseListeners().length>0 && ((JPanel)child).isOpaque()
				&& ((JPanel)child).getComponentCount()==0){
				out.add((JPanel)child);
			}
			if(child instanceof java.awt.Container) collectSwatches((java.awt.Container)child, out);
		}
	}

	//「その他の色…」で開く色選択ダイアログ(GColorDialog)は、色を変えた瞬間に
	//liveコールバックで呼び出し側に反映され、Cancel/クローズボックスなら元の
	//色に戻して元の色を返し、OKなら変えた色を返すこと。
	//getColorはモーダルで呼び出し側スレッドを止めるので、EDTの外から呼ぶ。
	static void testColorDialogLiveApply() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		try{
			final java.util.List<Color> seen = java.util.Collections.synchronizedList(new java.util.ArrayList<Color>());
			final Color[] result = new Color[1];
			//Cancel
			Thread t = new Thread(() -> result[0] = GColorDialog.getColor(null, Color.RED, false, c -> seen.add(c)));
			t.start();
			GColorDialog dlg = waitForDialog();
			SwingUtilities.invokeAndWait(() -> GColorDialog.chooser.setColor(Color.BLUE));
			check(seen.size()==1 && seen.get(0).equals(Color.BLUE), "changing the chooser color applies immediately: "+seen);
			SwingUtilities.invokeAndWait(() -> findButton(dlg, "Cancel").doClick());
			t.join(5000);
			check(!t.isAlive(), "the dialog closes on Cancel");
			check(seen.size()==2 && seen.get(1).equals(Color.RED), "Cancel restores the original color live: "+seen);
			check(Color.RED.equals(result[0]), "Cancel returns the original color: "+result[0]);

			//OK
			seen.clear();
			Thread t2 = new Thread(() -> result[0] = GColorDialog.getColor(null, Color.RED, false, c -> seen.add(c)));
			t2.start();
			GColorDialog dlg2 = waitForDialog();
			SwingUtilities.invokeAndWait(() -> GColorDialog.chooser.setColor(Color.GREEN));
			SwingUtilities.invokeAndWait(() -> findButton(dlg2, "OK").doClick());
			t2.join(5000);
			check(!t2.isAlive(), "the dialog closes on OK");
			check(seen.size()==1 && seen.get(0).equals(Color.GREEN), "OK keeps the chosen color: "+seen);
			check(Color.GREEN.equals(result[0]), "OK returns the chosen color: "+result[0]);

			//クローズボックスはCancel扱い
			seen.clear();
			Thread t3 = new Thread(() -> result[0] = GColorDialog.getColor(null, Color.RED, false, c -> seen.add(c)));
			t3.start();
			GColorDialog dlg3 = waitForDialog();
			SwingUtilities.invokeAndWait(() -> GColorDialog.chooser.setColor(Color.BLUE));
			SwingUtilities.invokeAndWait(() -> dlg3.dispatchEvent(new java.awt.event.WindowEvent(dlg3, java.awt.event.WindowEvent.WINDOW_CLOSING)));
			t3.join(5000);
			check(!t3.isAlive(), "the dialog closes from the close box");
			check(Color.RED.equals(result[0]) && seen.get(seen.size()-1).equals(Color.RED), "closing the window reverts like Cancel: "+seen);
			//閉じた後は共有chooserの色を変えてもliveが呼ばれない(リスナーが外れている)
			int before = seen.size();
			SwingUtilities.invokeAndWait(() -> GColorDialog.chooser.setColor(Color.YELLOW));
			check(seen.size()==before, "the live listener is removed from the shared chooser after the dialog closes");
		}finally{
			PCARD.pc = saved;
		}
	}

	private static GColorDialog waitForDialog() throws Exception {
		for(int i=0; i<200; i++){
			for(java.awt.Window w : java.awt.Window.getWindows()){
				if(w instanceof GColorDialog && w.isVisible()) return (GColorDialog)w;
			}
			Thread.sleep(20);
		}
		throw new AssertionError("GColorDialog did not appear");
	}

	private static javax.swing.JButton findButton(java.awt.Container c, String name){
		for(Component child : c.getComponents()){
			if(child instanceof javax.swing.JButton && name.equals(child.getName())) return (javax.swing.JButton)child;
			if(child instanceof java.awt.Container){
				javax.swing.JButton b = findButton((java.awt.Container)child, name);
				if(b!=null) return b;
			}
		}
		return null;
	}

	private static void check(boolean cond, String msg){
		if(!cond) throw new AssertionError(msg);
	}

	private static BufferedImage argb(int w, int h, int fill){
		BufferedImage img = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		for(int y=0; y<h; y++) for(int x=0; x<w; x++) img.setRGB(x, y, fill);
		return img;
	}

	//幅1pxの縦線(下方向に伸びる領域)が最後まで塗られること
	static void testFloodFillThinLine(){
		int w=20, h=20;
		BufferedImage img = argb(w, h, 0xFFFFFFFF);
		for(int y=2; y<18; y++) img.setRGB(10, y, 0xFF000000);
		//塗りつぶし対象=黒の縦線
		BufferedImage mask = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		PaintBucketTool.floodFill(img, mask, 10, 2);
		for(int y=2; y<18; y++){
			check((mask.getRGB(10, y)&0xFF000000)!=0, "thin line not filled at y="+y);
		}
		check((mask.getRGB(9, 5)&0xFF000000)==0, "leaked outside the line");
		check((mask.getRGB(10, 18)&0xFF000000)==0, "leaked below the line");
	}

	//細い通路(1px)でつながった2つの部屋が両方塗られること。上方向にも下方向にも通路を通す。
	static void testFloodFillCorridor(){
		int w=30, h=30;
		BufferedImage img = argb(w, h, 0xFF000000);
		//部屋A(左上)、部屋B(右下)、部屋C(右上)を白にして、1pxの通路でつなぐ
		for(int y=2; y<8; y++) for(int x=2; x<8; x++) img.setRGB(x, y, 0xFFFFFFFF);
		for(int y=20; y<28; y++) for(int x=20; x<28; x++) img.setRGB(x, y, 0xFFFFFFFF);
		for(int y=2; y<8; y++) for(int x=20; x<28; x++) img.setRGB(x, y, 0xFFFFFFFF);
		for(int y=8; y<20; y++) img.setRGB(7, y, 0xFFFFFFFF);   //A→下へ
		for(int x=7; x<=20; x++) img.setRGB(19, x, 0xFFFFFFFF); //→B(横の通路 y=19)
		for(int x=8; x<=20; x++) img.setRGB(x, 2, 0xFFFFFFFF);  //A→C(横の通路 y=2)
		for(int y=8; y<20; y++) img.setRGB(24, y, 0xFFFFFFFF);  //C→B(縦の通路)
		BufferedImage mask = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		PaintBucketTool.floodFill(img, mask, 3, 3);
		int expected = 0;
		for(int y=0; y<h; y++) for(int x=0; x<w; x++){
			boolean white = img.getRGB(x, y)==0xFFFFFFFF;
			boolean filled = (mask.getRGB(x, y)&0xFF000000)!=0;
			if(white) expected++;
			check(white==filled, "flood fill mismatch at "+x+","+y+" white="+white+" filled="+filled);
		}
		check(expected>0, "test image has no white");
		//塗りつぶし後にマスクを使わない画素は残っていない
		check((mask.getRGB(0,0)&0xFF000000)==0, "black must stay unfilled");
	}

	//投影幅が0の領域(1ドット)でも0除算にならないこと
	static void testGradFillZeroWidth(){
		BufferedImage img = new BufferedImage(5, 5, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(2, 2, 0xFF000000);
		PaintBucketTool.gradfill(img, Color.RED, Color.BLUE, 0.0);
		int c = img.getRGB(2, 2);
		check((c&0xFF000000)!=0, "pixel lost");
		//1ライン(投影幅0: angle=0では縦方向がyのみ→横1ラインは幅0)
		BufferedImage line = new BufferedImage(10, 3, BufferedImage.TYPE_INT_ARGB);
		for(int x=0; x<10; x++) line.setRGB(x, 1, 0xFF000000);
		PaintBucketTool.gradfill(line, Color.RED, Color.BLUE, 0.0);
		check((line.getRGB(5, 1)&0xFF000000)!=0, "line pixel lost");
	}

	//放射状グラデーション: 中心が前景色(color1)、縁が背景色(color2)。線形でも
	//放射状でも元の画素のアルファ(図形の縁のアンチエイリアス)を残し、色の
	//アルファも掛かること。
	static void testGradFillRadialAndAlpha(){
		BufferedImage img = argb(21, 21, 0xFF000000);
		PaintBucketTool.gradfill(img, Color.RED, Color.BLUE, 0.0, true);
		int centre = img.getRGB(10, 10), corner = img.getRGB(0, 0);
		check(((centre>>16)&0xFF)>200 && (centre&0xFF)<60, "radial centre is the foreground colour: "+Integer.toHexString(centre));
		check((corner&0xFF)>200 && ((corner>>16)&0xFF)<60, "radial corner is the background colour: "+Integer.toHexString(corner));
		//アルファ: 元が半透明の画素は半透明のまま
		BufferedImage aa = argb(4, 4, 0xFF000000);
		aa.setRGB(0, 0, 0x80000000);
		PaintBucketTool.gradfill(aa, Color.RED, Color.BLUE, 0.0, false);
		check((aa.getRGB(0,0)>>>24)==0x80, "gradfill keeps the source alpha: "+Integer.toHexString(aa.getRGB(0,0)));
		check((aa.getRGB(1,1)>>>24)==0xFF, "opaque pixels stay opaque");
		BufferedImage ca = argb(4, 4, 0xFF000000);
		PaintBucketTool.gradfill(ca, new Color(255,0,0,0), new Color(0,0,255,0), 0.0, false);
		check((ca.getRGB(2,2)>>>24)==0, "transparent gradient colours give a transparent fill");
	}

	//任意の画像→パターンの原画(PatButton.fromImage): 透明は背景(白)、灰色は
	//インク、色は固定色、大きさはppatの規則(2のべき乗、最大64)。
	static void testPatternFromImage(){
		BufferedImage src = argb(10, 6, 0);
		src.setRGB(0, 0, 0xFF000000);
		src.setRGB(1, 0, 0xFFFF0000);
		BufferedImage pat = PatButton.fromImage(src);
		check(pat.getWidth()==16 && pat.getHeight()==8, "pattern size rounds up to a power of two: "+pat.getWidth()+"x"+pat.getHeight());
		check(pat.getRGB(0,0)==PatternEditor.INK_FORE, "black becomes the foreground ink");
		check(pat.getRGB(1,0)==0xFFFF0000, "coloured dots stay fixed colours");
		check(pat.getRGB(2,0)==PatternEditor.INK_BACK, "transparent dots become the background ink");
		check(pat.getRGB(10,0)==pat.getRGB(0,0), "the rounded-up part tiles the source");
		BufferedImage big = argb(100, 100, 0xFF00FF00);
		BufferedImage bp = PatButton.fromImage(big);
		check(bp.getWidth()==64 && bp.getHeight()==64, "oversized images are cropped to 64x64");
	}

	//Draw Filledの図形にもグラデーションが効くこと(ShapeToolBase.fillShape):
	//線形は角度0°で上=背景色→下=前景色、放射状は中心が前景色。切ならパターン
	//(パターン12=黒なら前景色のベタ)。
	static void testGradientShapeFill(){
		PCARDFrame frame = newFrame(64, 64);
		frame.fore = new CPButton(Color.RED, 0, 0, false);
		frame.back = new CPButton(Color.BLUE, 0, 1, false);
		frame.pat = null;
		frame.grad = new GradButton(Color.BLACK, Color.WHITE, 0, 0);
		float savedLine = PaintTool.lineSize;
		boolean savedAA = PaintTool.antialias;
		try{
			PaintTool.lineSize = 1;
			PaintTool.antialias = false;
			frame.fill = true;
			frame.grad.setKind(1);
			frame.tool = new RectTool();
			frame.tool.mouseDown(10, 10);
			frame.tool.mouseStillDown(50, 50);
			frame.tool.mouseUp(50, 50);
			int top = frame.mainImg.getRGB(30, 12), bottom = frame.mainImg.getRGB(30, 48);
			check((top&0xFF)>200 && ((top>>16)&0xFF)<60, "linear fill starts with the background colour at the top: "+Integer.toHexString(top));
			check(((bottom>>16)&0xFF)>200 && (bottom&0xFF)<60, "linear fill ends with the foreground colour at the bottom: "+Integer.toHexString(bottom));
			check((frame.mainImg.getRGB(5,5)>>>24)==0, "outside the shape stays clear");
			check(PaintUndo.undo(frame), "gradient rect is undoable");

			frame.grad.setKind(2);
			frame.tool = new OvalTool();
			frame.tool.mouseDown(10, 10);
			frame.tool.mouseStillDown(50, 50);
			frame.tool.mouseUp(50, 50);
			int centre = frame.mainImg.getRGB(30, 30), edge = frame.mainImg.getRGB(30, 12);
			check(((centre>>16)&0xFF)>200 && (centre&0xFF)<60, "radial fill centre is the foreground colour: "+Integer.toHexString(centre));
			check((edge&0xFF)>150 && ((edge>>16)&0xFF)<120, "radial fill edge is close to the background colour: "+Integer.toHexString(edge));
			check(PaintUndo.undo(frame), "gradient oval is undoable");

			frame.grad.setKind(0);
			check(!frame.grad.use && !frame.grad.radial, "kind 0 turns the gradient off");
			frame.tool = new RectTool();
			frame.tool.mouseDown(10, 10);
			frame.tool.mouseStillDown(50, 50);
			frame.tool.mouseUp(50, 50);
			check(frame.mainImg.getRGB(30, 30)==0xFFFF0000, "without a gradient the fill is the foreground colour");
			PaintUndo.undo(frame);
		}finally{
			PaintTool.lineSize = savedLine;
			PaintTool.antialias = savedAA;
			frame.dispose();
		}
	}

	//楕円の塗りと輪郭の間に、白い背景の見える孤立した透明画素が残らない。
	static void testFilledOvalHasNoHoles(){
		PCARDFrame frame = newFrame(96, 96);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.BLUE, 0, 1, false);
		frame.pat = null;
		frame.grad = new GradButton(Color.BLACK, Color.BLUE, 0, 0);
		float savedLine = PaintTool.lineSize;
		boolean savedAA = PaintTool.antialias;
		try{
			frame.fill = true;
			PaintTool.lineSize = 1;
			for(boolean aa : new boolean[]{false, true}){
				PaintTool.antialias = aa;
				for(int kind : new int[]{0, 1, 2}){
					frame.grad.setKind(kind);
					for(int[] size : new int[][]{{2,5},{6,44},{44,6},{31,31},{40,40},{63,47},{47,63}}){
						frame.mainImg = argb(96, 96, 0);
						frame.tool = new OvalTool();
						frame.tool.mouseDown(10, 10);
						frame.tool.mouseStillDown(10+size[0], 10+size[1]);
						checkNoEnclosedTransparentPixels(frame.previewBuf);
						frame.tool.mouseUp(10+size[0], 10+size[1]);
						checkNoEnclosedTransparentPixels(frame.mainImg);
						check((frame.mainImg.getRGB(0,0)>>>24)==0, "oval leaves the exterior clear");
						check((frame.mainImg.getRGB(10+size[0]/2,10+size[1]/2)>>>24)!=0, "oval fills its centre");
						check(PaintUndo.undo(frame), "filled oval is undoable");
						check(PaintTool.isAllTransparent(frame.mainImg), "oval undo restores the surface");
					}
				}
			}
		}finally{
			PaintTool.lineSize = savedLine;
			PaintTool.antialias = savedAA;
			frame.dispose();
		}
	}

	static void checkNoEnclosedTransparentPixels(BufferedImage image){
		int w=image.getWidth(), h=image.getHeight();
		boolean[] outside = new boolean[w*h];
		java.util.ArrayDeque<Point> pending = new java.util.ArrayDeque<>();
		pending.add(new Point(0,0));
		outside[0] = true;
		while(!pending.isEmpty()){
			Point p = pending.removeFirst();
			for(Point n : new Point[]{new Point(p.x-1,p.y), new Point(p.x+1,p.y), new Point(p.x,p.y-1), new Point(p.x,p.y+1)}){
				if(n.x<0 || n.y<0 || n.x>=w || n.y>=h) continue;
				int i=n.x+n.y*w;
				if(!outside[i] && (image.getRGB(n.x,n.y)>>>24)==0){
					outside[i] = true;
					pending.add(n);
				}
			}
		}
		for(int y=0; y<h; y++) for(int x=0; x<w; x++){
			check(outside[x+y*w] || (image.getRGB(x,y)>>>24)!=0, "no white pixel inside oval at "+x+","+y);
		}
	}

	//スポイトツール: 押した点の色(アルファ込み)が前景色に、右ボタンなら背景色になる。
	//ドラッグ中も拾い続ける。
	static void testEyedropperTool() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD pc = new PCARD();
		PCARD.pc = pc;
		pc.intl = new International("English");
		PCARDFrame frame = newFrame(32, 32);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.mainImg.setRGB(5, 5, 0xFF123456);
		frame.mainImg.setRGB(9, 9, 0x80ABCDEF);
		boolean savedRight = paintGUI.right;
		try{
			frame.tool = new EyedropperTool();
			paintGUI.right = false;
			frame.tool.mouseDown(5, 5);
			check(frame.fore.color.getRGB()==0xFF123456, "eyedropper sets the foreground colour: "+Integer.toHexString(frame.fore.color.getRGB()));
			frame.tool.mouseStillDown(9, 9);
			check(frame.fore.color.getRGB()==0x80ABCDEF, "dragging keeps sampling, alpha included: "+Integer.toHexString(frame.fore.color.getRGB()));
			frame.tool.mouseUp(9, 9);
			paintGUI.right = true;
			frame.tool.mouseDown(5, 5);
			check(frame.back.color.getRGB()==0xFF123456, "right button sets the background colour");
			frame.tool.mouseDown(100, 100);
			check(frame.back.color.getRGB()==0xFF123456, "outside the surface nothing changes");
			check(TTalk.normalizeToolName("eyedropper").equals("Eyedropper") && TTalk.isImplementedTool("Eyedropper"), "choose eyedropper tool is accepted");
			check(TTalk.normalizeToolName("magic wand").equals("MagicWand") && TTalk.isImplementedTool("MagicWand"), "choose magic wand tool is accepted");
		}finally{
			paintGUI.right = savedRight;
			frame.dispose();
			PCARD.pc = saved;
		}
	}

	//ハンドラ実行中のユーザーのマウスはペイントツールへ渡らず、the mouseClick になるだけ(HyperCard)。
	//スクリプトがツールを変えてもカーソルはハンドラが終わるまで変わらない。
	//年表はグラフを drag from … to …(dragSpeed 50)で描くが、その間のクリックがポインタまで線を引いていた。
	static void testUserMouseIgnoredWhileHandlerRuns() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD pc = new PCARD();
		PCARD.pc = pc;
		pc.intl = new International("English");
		pc.mainPane = new MyPanel(pc);
		pc.mainPane.setBounds(0, 0, 32, 32);
		pc.mainImg = new BufferedImage(32, 32, BufferedImage.TYPE_INT_ARGB);
		pc.bgImg = argb(32, 32, 0xFFFFFFFF);
		pc.fore = new CPButton(Color.BLACK, 0, 0, false);
		pc.back = new CPButton(Color.WHITE, 0, 1, false);
		pc.pat = null;
		pc.tool = new PencilTool();
		PaintTool.owner = pc;
		HZ.editBackground = false;
		boolean savedIdle = TTalk.idle;
		paintGUI gui = new paintGUI();
		try{
			TTalk.idle = false;
			GUI.mouseClicked = false;
			GUI.consumedPress = -1;
			gui.mousePressed(mouse(pc.mainPane, MouseEvent.MOUSE_PRESSED, 4, 4));
			gui.mouseDragged(mouse(pc.mainPane, MouseEvent.MOUSE_DRAGGED, 20, 4));
			TTalk.idle = true; //the handler ends before the release
			gui.mouseReleased(mouse(pc.mainPane, MouseEvent.MOUSE_RELEASED, 20, 4));
			for(int x=0; x<32; x++) check((pc.mainImg.getRGB(x, 4)>>>24)==0, "a click during a handler paints nothing at "+x);
			check(GUI.mouseClicked, "a click during a handler is the mouseClick");
			GUI.mouseClicked = false;
			gui.mousePressed(mouse(pc.mainPane, MouseEvent.MOUSE_PRESSED, 4, 10));
			gui.mouseDragged(mouse(pc.mainPane, MouseEvent.MOUSE_DRAGGED, 20, 10));
			gui.mouseReleased(mouse(pc.mainPane, MouseEvent.MOUSE_RELEASED, 20, 10));
			check((pc.mainImg.getRGB(12, 10)>>>24)!=0, "at idle the pencil draws");
			//a script's choose tool / drag leaves the pointer alone until the handler is over
			pc.mainPane.setCursor(null);
			TTalk.idle = false;
			pc.mainPane.setCursor(java.awt.Cursor.getPredefinedCursor(java.awt.Cursor.CROSSHAIR_CURSOR));
			check(!pc.mainPane.isCursorSet(), "the tool's cursor waits while a handler runs");
			TTalk.idle = true;
			pc.mainPane.releaseHeldCursor();
			check(pc.mainPane.isCursorSet() && pc.mainPane.getCursor().getType()==java.awt.Cursor.CROSSHAIR_CURSOR, "the tool's cursor comes when the handler is over");
		}finally{
			TTalk.idle = savedIdle;
			GUI.mouseClicked = false;
			pc.dispose();
			PCARD.pc = saved;
		}
	}

	private static MouseEvent mouse(java.awt.Component c, int id, int x, int y){
		return new MouseEvent(c, id, System.currentTimeMillis(), id==MouseEvent.MOUSE_DRAGGED ? MouseEvent.BUTTON1_DOWN_MASK : 0,
			x, y, 1, false, MouseEvent.BUTTON1);
	}

	//パターンのコピー/ペースト/選択範囲からの取り込み/ファイル書き出し・読み込み。
	//保存先は一時フォルダのスタック(PatButton.storeはスタックのフォルダへ書く)。
	static void testPatternClipboardAndFiles() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		frame.stack = new OStack(frame);
		java.io.File dir = java.nio.file.Files.createTempDirectory("hz-pattern").toFile();
		frame.stack.file = new java.io.File(dir, "_stack.xml");
		for(int i=0; i<40; i++) frame.stack.Pattern[i] = "PAT_"+(i+1)+".ppat";
		PCARDFrame owner = newFrame(40, 40);
		owner.fore = new CPButton(Color.RED, 0, 0, false);
		owner.back = new CPButton(Color.WHITE, 0, 1, false);
		try{
			PatButton btn = new PatButton(11, 0, 0);
			btn.frame = owner;
			owner.pat = btn;
			//選択範囲をパターンにする: 赤い4x4の浮動選択 → 固定色の8x8パターン
			BufferedImage surface = owner.mainImg;
			for(int y=0; y<4; y++) for(int x=0; x<4; x++) surface.setRGB(x, y, 0xFFFF0000);
			owner.floating = FloatingSelection.lift(surface, new Rectangle(0, 0, 4, 4), false);
			check(btn.selectionForPattern()!=null, "a floating selection can become a pattern");
			check(btn.pickupPattern(20), "pickup stores the selection");
			BufferedImage p = btn.patterns[20];
			check(p.getWidth()==8 && p.getHeight()==8, "picked-up pattern is padded to 8x8: "+p.getWidth());
			check(p.getRGB(0,0)==0xFFFF0000 && p.getRGB(4,4)==0xFFFF0000, "picked-up pattern tiles the selection");
			check(btn.pattern==20, "pickup selects the pattern");
			check(new java.io.File(dir, "PAT_21.ppat").isFile(), "pickup writes the ppat into the stack");
			//コピー → 別の番号へペースト
			btn.copyPattern(20);
			check(PatButton.clipboardPattern()!=null, "copied pattern is available for paste");
			check(btn.pastePattern(25), "paste stores the copied pattern");
			check(btn.patterns[25].getRGB(0,0)==0xFFFF0000, "pasted pattern has the copied dots");
			//書き出し → 読み込み(ファイルを通しても同じ絵)
			java.io.File out = new java.io.File(dir, "exported.ppat");
			PatButton.writePatternFile(btn.patterns[20], out);
			BufferedImage back = PatButton.loadPatternFile(out);
			check(back!=null && (back.getRGB(0,0)&0xFFFFFF)==0xFF0000, "exported ppat reads back");
			java.io.File all = new java.io.File(dir, "all");
			btn.exportAllPatterns(all);
			check(new java.io.File(all, "PAT_21.ppat").isFile() && new java.io.File(all, "PAT_1.ppat").isFile(), "export all writes every pattern");
			//別のスタック(ボタン)へ全部読み込む
			OStack other = new OStack(frame);
			java.io.File dir2 = java.nio.file.Files.createTempDirectory("hz-pattern2").toFile();
			other.file = new java.io.File(dir2, "_stack.xml");
			frame.stack = other;
			PatButton btn2 = new PatButton(11, 0, 0);
			int n = btn2.importAllPatterns(all);
			check(n==40, "import all reads every pattern: "+n);
			check(btn2.patterns[20].getRGB(0,0)==0xFFFF0000, "imported pattern matches the exported one");
			check(new java.io.File(dir2, "PAT_21.ppat").isFile(), "import writes the ppat into the other stack");
			deleteTree(dir2);
		}finally{
			deleteTree(dir);
			owner.dispose();
			PCARD.pc = saved;
		}
	}

	static void deleteTree(java.io.File f){
		java.io.File[] children = f.listFiles();
		if(children!=null) for(java.io.File c : children) deleteTree(c);
		f.delete();
	}

	//移動後の浮動選択が、サーフェースの範囲内にある限り消えないこと(Addモード)
	static void testBlendOffsetKeepsPixels(){
		BufferedImage surface = argb(200, 100, 0xFF202020);
		BufferedImage flow = argb(20, 10, 0xFF404040);
		BufferedImage out = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB);
		MyPanel.makeBlendImage(out, flow, surface, new Point(100, 50), MyPanel.blendMode.Add, 100);
		for(int y=0; y<10; y++) for(int x=0; x<20; x++){
			int c = out.getRGB(x, y);
			check((c&0xFF000000)!=0, "blended pixel vanished at "+x+","+y);
			check((c&0x00FFFFFF)==0x606060, "add result wrong: "+Integer.toHexString(c));
		}
		//サーフェースからはみ出した部分はそのままの色で残る
		out = new BufferedImage(20, 10, BufferedImage.TYPE_INT_ARGB);
		MyPanel.makeBlendImage(out, flow, surface, new Point(190, 95), MyPanel.blendMode.Multiply, 100);
		check((out.getRGB(15, 8)&0xFF000000)!=0, "outside pixel vanished");
		check((out.getRGB(15, 8)&0x00FFFFFF)==0x404040, "outside pixel changed");
		check((out.getRGB(5, 2)&0x00FFFFFF)==(0x20*0x40/255)*0x010101, "multiply result wrong");
	}

	//Darken等でもBlend Levelが効くこと(0なら変化なし、100なら暗いほう)
	static void testBlendLevelForDarken(){
		BufferedImage surface = argb(10, 10, 0xFF808080);
		BufferedImage flow = argb(4, 4, 0xFF101010);
		BufferedImage out = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
		MyPanel.makeBlendImage(out, flow, surface, new Point(3, 3), MyPanel.blendMode.Darken, 100);
		check((out.getRGB(1,1)&0x00FFFFFF)==0x101010, "darken level 100");
		out = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
		MyPanel.makeBlendImage(out, flow, surface, new Point(3, 3), MyPanel.blendMode.Darken, 0);
		check((out.getRGB(1,1)&0x00FFFFFF)==0x808080, "darken level 0 must keep the surface color");
		out = new BufferedImage(4, 4, BufferedImage.TYPE_INT_ARGB);
		MyPanel.makeBlendImage(out, flow, surface, new Point(3, 3), MyPanel.blendMode.Luminosity, 50);
		int c = out.getRGB(1,1)&0x00FFFFFF;
		check(c!=0x808080 && c!=0x101010, "luminosity level 50 must be in between: "+Integer.toHexString(c));
	}

	//浮動選択の現在位置と持ち上げ位置。移動量が二重加算されないこと
	static void testSelectToolMoveRect(){
		BufferedImage surface = argb(200, 150, 0xFF336699);
		FloatingSelection f = FloatingSelection.lift(surface, new Rectangle(50, 40, 20, 10), false);
		check(f.pristine, "lifted selection is pristine");
		check(f.image.getRGB(0,0)==0xFF336699 && (surface.getRGB(50,40)&0xFF000000)==0, "lift cuts the pixels out");
		f.moveBy(70, 50);
		check(!f.pristine, "moving clears pristine");
		check(f.bounds().equals(new Rectangle(120, 90, 20, 10)), "bounds is the absolute position: "+f.bounds());
		check(f.originBounds().equals(new Rectangle(50, 40, 20, 10)), "originBounds");
		check(f.contains(125, 95) && !f.contains(55, 45), "contains follows the current position");
		//マスク付き
		BufferedImage mask = argb(200, 150, 0);
		for(int y=10; y<14; y++) for(int x=6; x<10; x++) mask.setRGB(x, y, 0xFF000000);
		mask.setRGB(6, 10, 0); //角を欠く
		FloatingSelection m = FloatingSelection.lift(surface, mask, false);
		check(m.bounds().equals(new Rectangle(6, 10, 4, 4)), "mask lift bounds: "+m.bounds());
		check(!m.contains(6, 10) && m.contains(7, 10), "mask hit test");
		check((m.image.getRGB(0,0)&0xFF000000)==0 && m.image.getRGB(1,0)==0xFF336699, "mask lift keeps only the masked pixels");
		check((surface.getRGB(7,10)&0xFF000000)==0 && surface.getRGB(6,10)==0xFF336699, "mask lift cuts only the masked pixels");
		//操作はマスクの内側だけ
		m.invert();
		check(m.image.getRGB(1,0)==0xFFCC9966 && (m.image.getRGB(0,0)&0xFF000000)==0, "invert inside the mask only");
		m.rotate(true);
		check(m.bounds().equals(new Rectangle(6, 10, 4, 4)), "square rotation keeps the position");
		m.expand();
		check(m.bounds().equals(new Rectangle(5, 9, 6, 6)) && m.contains(5, 10), "expand grows the mask by one pixel");
		FloatingSelection c = m.copy();
		check(c.sameAs(m), "copy is identical");
		c.moveBy(1,0);
		check(!c.sameAs(m), "moved copy differs");
	}

	//スクロールペインの中のテキスト領域上のマウス座標がカード座標へ正しく変換されること
	static void testMouseCoordinateThroughScrollPane(){
		JPanel mainPane = new JPanel(null);
		mainPane.setBounds(-30, -20, 1280, 960); //カードが(15,10)スクロールされた2倍表示
		JTextArea area = new JTextArea();
		JScrollPane scroll = new JScrollPane(area);
		scroll.setBounds(200, 100, 300, 200);
		mainPane.add(scroll);
		scroll.getViewport().setBounds(2, 2, 280, 180);
		area.setBounds(0, 0, 280, 400);
		Point p = paintGUI.toImagePoint(area, new Point(10, 8), mainPane, 200);
		//area(10,8) → viewport(12,10) → scroll(212,110) → mainPane(212,110) → /2
		check(p.equals(new Point(106, 55)), "field coordinate: "+p);
		//mainPane自身の上ならそのまま/scale(以前はbounds.xを足していたのでスクロール時にずれた)
		p = paintGUI.toImagePoint(mainPane, new Point(31, 21), mainPane, 200);
		check(p.equals(new Point(15, 10)), "mainPane coordinate: "+p);
		//負の座標も切り捨て方向が揃う
		p = paintGUI.toImagePoint(mainPane, new Point(-3, -1), mainPane, 200);
		check(p.equals(new Point(-2, -1)), "negative coordinate: "+p);
	}

	//投げなわ: 縁に接する白だけが透明になり、囲まれた白は残ること
	static void testLassoClearWhiteFromEdges(){
		int w=12, h=12;
		BufferedImage src = argb(w, h, 0xFFFFFFFF);
		//黒い輪(内側に白を閉じ込める)
		for(int i=3; i<=8; i++){ src.setRGB(i,3,0xFF000000); src.setRGB(i,8,0xFF000000); src.setRGB(3,i,0xFF000000); src.setRGB(8,i,0xFF000000); }
		BufferedImage dst = argb(w, h, 0xFFFFFFFF);
		LassoTool.clearWhiteFromEdges(src, dst);
		check((dst.getRGB(0,0)&0xFF000000)==0, "edge white must become transparent");
		check((dst.getRGB(2,5)&0xFF000000)==0, "outside white must become transparent");
		check((dst.getRGB(5,5)&0xFF000000)!=0, "enclosed white must stay");
		check((dst.getRGB(3,3)&0xFF000000)!=0, "ring must stay");
	}

	//マスクの輪郭と範囲
	static void testMaskOutline(){
		BufferedImage mask = new BufferedImage(20, 20, BufferedImage.TYPE_INT_ARGB);
		for(int y=5; y<10; y++) for(int x=4; x<12; x++) mask.setRGB(x, y, 0xFF000000);
		MaskOutline o = MaskOutline.of(mask, null);
		check(o.bounds.equals(new Rectangle(4, 5, 8, 5)), "bounds: "+o.bounds);
		check(o.count==8*2+3*2, "outline count: "+o.count);
		check(MaskOutline.of(mask, o)==o, "same mask must reuse the outline");
		check(LassoTool.makeSelectedRect(mask).equals(new Rectangle(4, 5, 8, 5)), "makeSelectedRect");
	}

	static void testDrawingMath(){
		int saved=PaintTool.drawingGridSize;
		try{
			PaintTool.drawingGridSize=8;
			check(PaintTool.snapDrawingCoordinate(3)==0, "drawing grid rounds down");
			check(PaintTool.snapDrawingCoordinate(5)==8, "drawing grid rounds up");
			Point p=PaintTool.constrainAngle(0,0,30,10,15);
			check(p.equals(new Point(31,8)), "15 degree constraint: "+p);
			Rectangle r=ShapeToolBase.dragRectangle(new Point(20,20),30,25,false);
			check(r.equals(new Rectangle(20,20,10,5)), "corner rectangle: "+r);
			PaintTool.drawCentered=true;
			r=ShapeToolBase.dragRectangle(new Point(20,20),30,25,false);
			check(r.equals(new Rectangle(10,15,20,10)), "centered rectangle: "+r);
			BufferedImage solid=argb(8,4,0xFF000000);
			BufferedImage perspective=GMenuPaint.perspectiveImage(solid,0.5,0);
			int top=0,bottom=0;
			for(int x=0;x<perspective.getWidth();x++){
				if((perspective.getRGB(x,0)>>>24)!=0) top++;
				if((perspective.getRGB(x,perspective.getHeight()-1)>>>24)!=0) bottom++;
			}
			check(top==4 && bottom==8, "perspective narrows the far edge: "+top+","+bottom);
			BufferedImage rotated=GMenuPaint.affineImage(solid,
				java.awt.geom.AffineTransform.getRotateInstance(Math.PI/2,4,2));
			check(rotated.getHeight()>=8 && rotated.getWidth()>=4, "arbitrary rotation expands its output bounds");
		}finally{
			PaintTool.drawingGridSize=saved; PaintTool.drawCentered=false;
		}
	}

	//---- 以下は表示が必要 ----

	//Power Keysの割り当て(HyperCardのPower Keys一覧)
	static void testPowerKeyMap(){
		check("Select All".equals(PaintTool.powerKeyCommand('a')), "A = Select All (case-insensitive)");
		check(("pattern:"+PaintTool.PATTERN_BLACK).equals(PaintTool.powerKeyCommand('B')), "B = black pattern");
		check(("pattern:"+PaintTool.PATTERN_WHITE).equals(PaintTool.powerKeyCommand('W')), "W = white pattern");
		check("Draw Centered".equals(PaintTool.powerKeyCommand('C')) && "Draw Multiple".equals(PaintTool.powerKeyCommand('M')) &&
			"Grid Snap".equals(PaintTool.powerKeyCommand('G')), "C/M/G toggle the Options");
		check("Darken".equals(PaintTool.powerKeyCommand('D')) && "Lighten".equals(PaintTool.powerKeyCommand('L')) &&
			"Invert".equals(PaintTool.powerKeyCommand('I')) && "Fill".equals(PaintTool.powerKeyCommand('F')) &&
			"Pickup".equals(PaintTool.powerKeyCommand('P')), "D/L/I/F/P");
		check("Flip Horizontal".equals(PaintTool.powerKeyCommand('H')) && "Flip Vertical".equals(PaintTool.powerKeyCommand('V')), "H/V flip");
		check("Opaque".equals(PaintTool.powerKeyCommand('O')) && "Transparent".equals(PaintTool.powerKeyCommand('T')), "O/T");
		check("Rotate Left".equals(PaintTool.powerKeyCommand('[')) && "Rotate Right".equals(PaintTool.powerKeyCommand(']')), "[ ] rotate");
		check("lineSize:1".equals(PaintTool.powerKeyCommand('1')) && "lineSize:8".equals(PaintTool.powerKeyCommand('8')), "1-8 line size");
		check("Trace Edges".equals(PaintTool.powerKeyCommand('E')) && "Revert".equals(PaintTool.powerKeyCommand('r')), "E/R");
		check(PaintTool.powerKeyCommand('9')==null && PaintTool.powerKeyCommand('x')==null && PaintTool.powerKeyCommand(' ')==null, "other keys are not power keys");
	}

	//Trace Edges: a filled square becomes its outline just outside it; the inside is cleared (white on the background)
	static void testTraceEdges(){
		BufferedImage img = argb(7, 7, 0);
		for(int y=2; y<=4; y++) for(int x=2; x<=4; x++) img.setRGB(x, y, 0xFF000000);
		BufferedImage t = GMenuPaint.traceEdges(img, false);
		check(t.getRGB(1,3)==0xFF000000 && t.getRGB(3,1)==0xFF000000 && t.getRGB(5,3)==0xFF000000 && t.getRGB(3,5)==0xFF000000, "trace edges outlines the sides");
		check(t.getRGB(3,3)==0 && t.getRGB(2,2)==0, "trace edges clears the shape");
		check(t.getRGB(1,1)==0 && t.getRGB(0,3)==0, "trace edges: corners and farther pixels stay clear");
		BufferedImage w = argb(7, 7, 0xFFFFFFFF);
		w.setRGB(3, 3, 0xFFFF0000);
		BufferedImage tw = GMenuPaint.traceEdges(w, true);
		check(tw.getRGB(3,3)==0xFFFFFFFF && tw.getRGB(2,3)==0xFFFF0000 && tw.getRGB(0,0)==0xFFFFFFFF, "trace edges on a white ground keeps the colour");
	}

	//バケツの許容範囲: 0なら同じ色だけ、許容範囲を上げると近い色まで広がる
	static void testFloodFillTolerance(){
		BufferedImage img = argb(10, 1, 0xFFFFFFFF);
		img.setRGB(3, 0, 0xFFF0F0F0); //少し違う色
		img.setRGB(6, 0, 0xFF000000); //壁
		BufferedImage mask = argb(10, 1, 0);
		PaintBucketTool.floodFill(img, mask, 0, 0);
		check((mask.getRGB(2,0)>>>24)!=0 && (mask.getRGB(3,0)>>>24)==0, "exact fill stops at a slightly different colour");
		mask = argb(10, 1, 0);
		PaintBucketTool.floodFill(img, mask, 0, 0, 10);
		check((mask.getRGB(3,0)>>>24)!=0 && (mask.getRGB(5,0)>>>24)!=0, "10% tolerance crosses the near colour");
		check((mask.getRGB(6,0)>>>24)==0 && (mask.getRGB(7,0)>>>24)==0, "tolerance still stops at the wall");
	}

	//浮動選択のアフィン変換: 拡大縮小は位置を保ち、回転は中心を保って外接矩形になり、
	//矩形選択の空いた隅はマスクで選択範囲から外れる
	static void testFloatingTransform(){
		BufferedImage surface = argb(100, 100, 0xFF336699);
		FloatingSelection f = FloatingSelection.lift(surface, new Rectangle(10, 10, 40, 20), false);
		f.transform(java.awt.geom.AffineTransform.getScaleInstance(2, 0.5), false);
		check(f.bounds().equals(new Rectangle(10, 10, 80, 10)), "scale keeps the top-left: "+f.bounds());
		check(f.mask==null, "axis-aligned scale keeps a rectangular selection");
		check(f.image.getRGB(79, 9)==0xFF336699, "scaled pixels are filled");
		FloatingSelection r = FloatingSelection.lift(surface, new Rectangle(60, 10, 40, 20), false);
		r.transform(java.awt.geom.AffineTransform.getRotateInstance(Math.PI/2, 20, 10), false);
		check(r.bounds().equals(new Rectangle(70, 0, 20, 40)), "90 degree rotation keeps the centre: "+r.bounds());
		check(r.originBounds().equals(new Rectangle(70, 0, 20, 40)), "origin follows the rotation");
		FloatingSelection d = FloatingSelection.lift(surface, new Rectangle(10, 60, 20, 20), false);
		d.transform(java.awt.geom.AffineTransform.getRotateInstance(Math.PI/4, 10, 10), false);
		check(d.mask!=null, "a rotated rectangle gets a mask");
		check(!d.contains(d.x, d.y) && d.contains(d.x+d.width()/2, d.y+d.height()/2), "the empty corner is outside, the centre inside");
		//マスク付きの回転はマスクも回る
		BufferedImage smask = argb(100, 100, 0);
		for(int y=60; y<70; y++) for(int x=60; x<80; x++) smask.setRGB(x, y, 0xFF000000);
		FloatingSelection m = FloatingSelection.lift(surface, smask, false);
		m.transform(java.awt.geom.AffineTransform.getRotateInstance(Math.PI/2, 10, 5), false);
		check(m.bounds().width==10 && m.bounds().height==20, "mask selection rotates: "+m.bounds());
		check(m.contains(m.x+5, m.y+10), "rotated mask still selects the pixels");
		//restoreFromでドラッグ前に戻せる
		FloatingSelection src = m.copy();
		m.transform(java.awt.geom.AffineTransform.getScaleInstance(3, 3), false);
		m.restoreFrom(src);
		check(m.sameAs(src), "restoreFrom returns to the source state");
	}

	//ハンドルの矩形計算: 反対側は動かない、shiftで縦横比、Optionで中心固定、1未満にしない
	static void testScaledRect(){
		Rectangle b = new Rectangle(10, 10, 40, 20);
		check(PaintTool.scaledRect(b, 8, 90, 50, false, false).equals(new Rectangle(10, 10, 80, 40)), "SE handle");
		check(PaintTool.scaledRect(b, 1, 0, 0, false, false).equals(new Rectangle(0, 0, 50, 30)), "NW handle");
		check(PaintTool.scaledRect(b, 5, 70, 99, false, false).equals(new Rectangle(10, 10, 60, 20)), "E handle only changes the width");
		check(PaintTool.scaledRect(b, 7, 99, 40, false, false).equals(new Rectangle(10, 10, 40, 30)), "S handle only changes the height");
		check(PaintTool.scaledRect(b, 8, 90, 20, true, false).equals(new Rectangle(10, 10, 80, 40)), "shift keeps the aspect ratio: "+PaintTool.scaledRect(b, 8, 90, 20, true, false));
		check(PaintTool.scaledRect(b, 8, 70, 40, false, true).equals(new Rectangle(-10, 0, 80, 40)), "option scales about the centre: "+PaintTool.scaledRect(b, 8, 70, 40, false, true));
		Rectangle tiny = PaintTool.scaledRect(b, 8, 0, 0, false, false);
		check(tiny.width>=1 && tiny.height>=1, "never smaller than 1: "+tiny);
	}

	//追加レイヤーの合成(PaintLayers): 通常/不透明度/合成モード/クリップ、平らにする、
	//アルファロックの復元、XMLの往復。カードウインドウ無しで計算だけを確かめる。
	static void testLayerCompositing() throws Exception {
		BufferedImage base = argb(8, 8, 0xFFFFFFFF);
		for(int y=0;y<8;y++) for(int x=4;x<8;x++) base.setRGB(x,y,0x00000000); //右半分は透明
		//通常合成・不透明度50%: 赤を白の上に置くと桃色、透明の上ならアルファ半分の赤
		BufferedImage red = argb(8, 8, 0xFFFF0000);
		BufferedImage out = PaintUndo.copyInto(null, base);
		PaintLayers.blendOnto(out, red, MyPanel.blendMode.Copy, 50, null);
		int p = out.getRGB(1,1);
		check((p>>>24)==0xFF && ((p>>8)&0xFF)>=0x7E && ((p>>8)&0xFF)<=0x81, "50% red over white is pink: "+Integer.toHexString(p));
		p = out.getRGB(6,1);
		check(Math.abs(((p>>>24)&0xFF)-0x80)<=1 && ((p>>16)&0xFF)==0xFF, "50% red over transparent keeps the colour with half alpha: "+Integer.toHexString(p));
		//Multiply: 灰色(0x80)を白に掛けると灰色のまま、透明の上ではそのままの色
		BufferedImage grey = argb(8, 8, 0xFF808080);
		out = PaintUndo.copyInto(null, base);
		PaintLayers.blendOnto(out, grey, MyPanel.blendMode.Multiply, 100, null);
		check(out.getRGB(1,1)==0xFF808080, "multiply grey on white = grey: "+Integer.toHexString(out.getRGB(1,1)));
		check(out.getRGB(6,1)==0xFF808080, "multiply over transparent keeps the layer colour: "+Integer.toHexString(out.getRGB(6,1)));
		out = PaintUndo.copyInto(null, base);
		BufferedImage darkBase = argb(8, 8, 0xFF404040);
		PaintLayers.blendOnto(darkBase, grey, MyPanel.blendMode.Multiply, 100, null);
		check(darkBase.getRGB(1,1)==0xFF202020, "multiply darkens: "+Integer.toHexString(darkBase.getRGB(1,1)));
		//Clip to Below: 下(base)が透明な右半分には出ない
		out = PaintUndo.copyInto(null, base);
		PaintLayers.blendOnto(out, red, MyPanel.blendMode.Copy, 100, base);
		check(out.getRGB(1,1)==0xFFFF0000 && (out.getRGB(6,1)>>>24)==0, "clip to below hides the layer where the base is transparent");
		//flatten: 見えないレイヤーは飛ばす。クリップは「すぐ下」のレイヤーに対して
		PaintLayer l1 = new PaintLayer("a", red); l1.visible = false;
		PaintLayer l2 = new PaintLayer("b", argb(8, 8, 0xFF0000FF)); l2.clipToBelow = true;
		java.util.List<PaintLayer> ls = java.util.Arrays.asList(l1, l2);
		BufferedImage flat = PaintLayers.flatten(base, ls, 8, 8);
		check(flat.getRGB(1,1)==0xFF0000FF, "hidden layer skipped, blue clipped to red (which is opaque everywhere): "+Integer.toHexString(flat.getRGB(1,1)));
		check(flat.getRGB(6,1)==0xFF0000FF, "clip uses the layer directly below even when it is hidden");
		flat = PaintLayers.flatten(null, java.util.Arrays.asList(l2), 8, 8);
		check((flat.getRGB(1,1)>>>24)==0, "clip to nothing shows nothing");
		//アルファロック: 操作後の絵に操作前の不透明度を戻す
		BufferedImage before = argb(8, 8, 0x00000000);
		for(int y=0;y<8;y++) before.setRGB(2,y,0xFF00FF00);
		BufferedImage after = argb(8, 8, 0xFFFF0000);
		PaintLayers.enforceAlphaLock(after, before);
		check(after.getRGB(2,3)==0xFFFF0000, "alpha lock keeps the new colour where the layer was opaque");
		check(after.getRGB(5,3)==0, "alpha lock discards paint where the layer was transparent");
		//XMLの往復
		PaintLayer src = new PaintLayer("Shadow", null);
		src.fileName = "BMAP_7_L1.png"; src.visible = false; src.opacity = 40; src.blend = MyPanel.blendMode.Multiply; src.alphaLock = true; src.clipToBelow = true;
		java.io.StringWriter sw = new java.io.StringWriter();
		XmlOut w = StaxXml.out(sw);
		w.writeStartElement("card"); src.writeXML(w); w.writeEndElement(); w.close();
		XmlIn r = StaxXml.in(new java.io.StringReader(sw.toString()));
		PaintLayer back = null;
		while(r.hasNext()){ if(r.next()==XmlIn.START_ELEMENT && r.getLocalName().equals("paintLayer")){ back = PaintLayer.readXML(r); break; } }
		check(back!=null && back.name.equals("Shadow") && back.fileName.equals("BMAP_7_L1.png") && !back.visible && back.opacity==40 &&
			back.blend==MyPanel.blendMode.Multiply && back.alphaLock && back.clipToBelow, "paintLayer XML round trip: "+sw);
		check(PaintLayer.parseBlend("multiply")==MyPanel.blendMode.Multiply && PaintLayer.parseBlend("normal")==0 && PaintLayer.parseBlend("copy")==0 && PaintLayer.parseBlend("x")<0, "blend names parse");
		//カードウインドウ無し(paintGroup==null)のフレームではレイヤーは1枚だけ
		PCARDFrame frame = newFrame(8, 8);
		try{
			check(PaintLayers.count(frame)==1 && frame.activeLayer()==0 && frame.activePaintLayer()==null, "no stack: only the base layer");
			check(frame.getSurface()==frame.mainImg, "surface is the card image");
			check(PaintLayers.add(frame)==null, "cannot add a layer without a stack");
		}finally{ frame.dispose(); }
	}

	//指先(Smudge)は押した所の絵を拾ってドラッグ先へ引き伸ばし、スタンプ(Stamp)は
	//Optionクリックで決めた写し元の絵を、ずれを保ったままドラッグ先へ写す。
	static void testSmudgeAndStamp() throws Exception {
		PCARDFrame frame=newFrame(64,48);
		frame.fore=new CPButton(Color.BLACK,0,0,false);
		frame.back=new CPButton(Color.WHITE,0,1,false);
		frame.pat=null; frame.fill=false;
		int oldSym=PaintTool.symmetry, oldBrush=PaintTool.brushSize, oldStrength=PaintTool.smudgeStrength, oldOpacity=PaintTool.brushOpacity, oldAlpha=PaintTool.alpha;
		int oldHardness=PaintTool.brushHardness;
		Point oldSource=StampTool.source; boolean oldOffsetSet=StampTool.offsetSet;
		try{
			PaintTool.symmetry=PaintTool.SYM_NONE; PaintTool.brushSize=6; PaintTool.brushHardness=100; PaintTool.brushOpacity=100; PaintTool.alpha=100;
			//指先: 左半分が赤、右半分が透明。境目を右へなでると赤が右へ伸び、薄くなっていく
			PaintTool.smudgeStrength=100;
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<48;y++) for(int x=0;x<32;x++) frame.mainImg.setRGB(x,y,0xFFFF0000);
			frame.tool=new SmudgeTool();
			frame.tool.mouseDown(30,24);
			frame.tool.mouseStillDown(40,24);
			frame.tool.mouseUp(44,24);
			int c=frame.mainImg.getRGB(36,24);
			check((c>>>24)!=0 && ((c>>16)&0xFF)>0x80, "smudge drags the red into the transparent side: "+Integer.toHexString(c));
			check((frame.mainImg.getRGB(36,10)>>>24)==0, "smudge only changes the brush's path");
			check((frame.mainImg.getRGB(60,24)>>>24)==0, "smudge stops where the drag stopped");
			//強さ50%では薄くなる(premultiplied補間なのでアルファが下がる)
			PaintTool.smudgeStrength=30;
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			for(int y=0;y<48;y++) for(int x=0;x<32;x++) frame.mainImg.setRGB(x,y,0xFFFF0000);
			frame.tool.mouseDown(30,24);
			frame.tool.mouseStillDown(44,24);
			frame.tool.mouseUp(44,24);
			int weak=frame.mainImg.getRGB(40,24)>>>24;
			check(weak<0xFF, "weaker smudge deposits less: alpha="+weak);
			check(SmudgeTool.lerpPremultiplied(0x00000000, 0xFFFF0000, 0.5f)==0x80FF0000, "premultiplied lerp keeps the colour and halves the alpha: "+Integer.toHexString(SmudgeTool.lerpPremultiplied(0, 0xFFFF0000, 0.5f)));
			//スタンプ: (10,10)の青い箱を写し元に、(40,30)へ写す
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			for(int y=6;y<16;y++) for(int x=6;x<16;x++) frame.mainImg.setRGB(x,y,0xFF0000FF);
			frame.tool=new StampTool();
			StampTool.source=null; StampTool.offsetSet=false;
			frame.tool.mouseDown(10,10); //写し元未指定: 最初のクリックは写し元になる
			frame.tool.mouseUp(10,10);
			check(StampTool.source!=null && StampTool.source.x==10 && StampTool.source.y==10, "first click sets the source");
			check((frame.mainImg.getRGB(40,30)>>>24)==0, "setting the source paints nothing");
			frame.tool.mouseDown(40,30);
			frame.tool.mouseStillDown(44,34);
			frame.tool.mouseUp(44,34);
			check(StampTool.offsetSet && StampTool.offsetX==-30 && StampTool.offsetY==-20, "offset fixed by the first stroke: "+StampTool.offsetX+","+StampTool.offsetY);
			check(frame.mainImg.getRGB(40,30)==0xFF0000FF, "stamp copies the source colour: "+Integer.toHexString(frame.mainImg.getRGB(40,30)));
			check(frame.mainImg.getRGB(44,34)==0xFF0000FF, "stamp follows the drag");
			check((frame.mainImg.getRGB(50,30)>>>24)==0, "stamp copies transparency from beyond the box (nothing drawn)");
			//2本目のストロークも同じずれ(調整あり): (20,20)へ描くと写し元は(-10,0)で範囲外→何も描かない
			frame.tool.mouseDown(20,20);
			frame.tool.mouseUp(20,20);
			check((frame.mainImg.getRGB(20,20)>>>24)==0, "aligned offset keeps the source relative to the first stroke");
			//写し元は透明な絵を写すと消さない(アルファは大きい方を残す)
			check(frame.mainImg.getRGB(10,10)==0xFF0000FF, "source untouched");
			check(TTalk.normalizeToolName("smudge").equals("Smudge") && TTalk.normalizeToolName("clone stamp").equals("Stamp") &&
				TTalk.isImplementedTool("Smudge") && TTalk.isImplementedTool("Stamp"), "choose smudge/stamp tool accepted");
		}finally{
			PaintTool.symmetry=oldSym; PaintTool.brushSize=oldBrush; PaintTool.smudgeStrength=oldStrength; PaintTool.brushOpacity=oldOpacity; PaintTool.alpha=oldAlpha;
			PaintTool.brushHardness=oldHardness;
			StampTool.source=oldSource; StampTool.offsetSet=oldOffsetSet; frame.dispose();
		}
	}

	//対称描画(the symmetry): ペンシル・ブラシ・矩形・バケツの1回の操作が、軸/中心について
	//対称な位置にも同時に描かれる。キャンバスの端の画素は反対側の端の画素に写る。
	static void testSymmetry(){
		PCARDFrame frame=newFrame(64,48);
		frame.fore=new CPButton(Color.BLACK,0,0,false);
		frame.back=new CPButton(Color.WHITE,0,1,false);
		frame.pat=null; frame.fill=false;
		int oldSym=PaintTool.symmetry, oldAxes=PaintTool.symmetryAxes; float oldCx=PaintTool.symmetryCenterX, oldCy=PaintTool.symmetryCenterY;
		float oldLine=PaintTool.lineSize; boolean oldMultiple=PaintTool.drawMultiple;
		try{
			PaintTool.lineSize=1; PaintTool.drawMultiple=false;
			PaintTool.symmetryCenterX=PaintTool.symmetryCenterY=-1;
			//変換の数
			PaintTool.symmetry=PaintTool.SYM_NONE;
			check(PaintTool.symmetryTransforms().length==1, "no symmetry = identity only");
			PaintTool.symmetry=PaintTool.SYM_QUAD;
			check(PaintTool.symmetryTransforms().length==4, "quadrant = 4 copies");
			PaintTool.symmetry=PaintTool.SYM_RADIAL; PaintTool.symmetryAxes=5;
			check(PaintTool.symmetryTransforms().length==5, "radial = N copies");
			//画素の写り先: 左端(0)は右端(63)、上端は下端に
			PaintTool.symmetry=PaintTool.SYM_QUAD;
			java.awt.geom.AffineTransform[] ts=PaintTool.symmetryTransforms();
			Point m=PaintTool.symPoint(ts[1], 0, 0);
			check(m.x==63 && m.y==0, "vertical axis mirrors column 0 to 63: "+m);
			m=PaintTool.symPoint(ts[3], 0, 0);
			check(m.x==63 && m.y==47, "both axes mirror (0,0) to (63,47): "+m);
			m=PaintTool.symPoint(ts[1], 31, 10);
			check(m.x==32, "column 31 mirrors to 32 (even width): "+m);
			//ペンシル: 左上に描いた線が4隅に出る
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			frame.tool=new PencilTool();
			frame.tool.mouseDown(5,5);
			PaintTool.lastx[0]=5; PaintTool.lasty[0]=5;
			frame.tool.mouseStillDown(10,5);
			frame.tool.mouseUp(10,5);
			check((frame.mainImg.getRGB(7,5)>>>24)!=0, "pencil draws the original");
			check((frame.mainImg.getRGB(63-7,5)>>>24)!=0, "pencil draws the horizontal mirror");
			check((frame.mainImg.getRGB(7,47-5)>>>24)!=0, "pencil draws the vertical mirror");
			check((frame.mainImg.getRGB(63-7,47-5)>>>24)!=0, "pencil draws the diagonal copy");
			check((frame.mainImg.getRGB(32,24)>>>24)==0, "centre stays clear");
			//ブラシ(プレビュー経由の確定)
			PaintTool.symmetry=PaintTool.SYM_VERTICAL;
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			int oldBrush=PaintTool.brushSize; int oldOpacity=PaintTool.brushOpacity;
			PaintTool.brushSize=3; PaintTool.brushOpacity=100;
			frame.tool=new BrushTool();
			frame.tool.mouseDown(8,20);
			frame.tool.mouseStillDown(16,20);
			frame.tool.mouseUp(16,20);
			PaintTool.brushSize=oldBrush; PaintTool.brushOpacity=oldOpacity;
			check((frame.mainImg.getRGB(12,20)>>>24)!=0, "brush draws the original");
			check((frame.mainImg.getRGB(63-12,20)>>>24)!=0, "brush draws the mirror");
			check((frame.mainImg.getRGB(12,40)>>>24)==0, "brush: no vertical copy with vertical symmetry");
			//矩形(図形ツールはShapeToolBase.drawShape経由)
			PaintTool.symmetry=PaintTool.SYM_HORIZONTAL;
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			frame.tool=new RectTool();
			frame.tool.mouseDown(4,4);
			frame.tool.mouseStillDown(20,12);
			frame.tool.mouseUp(20,12);
			check((frame.mainImg.getRGB(10,4)>>>24)!=0, "rect top edge drawn");
			check((frame.mainImg.getRGB(10,47-4)>>>24)!=0, "rect mirrored across the horizontal axis (bottom edge)");
			check((frame.mainImg.getRGB(10,47-12)>>>24)!=0, "rect mirrored across the horizontal axis (top edge)");
			//対称の中心を指定: 左右対称の軸をx=16に
			PaintTool.symmetry=PaintTool.SYM_VERTICAL;
			check(PaintTool.setSymmetryCenter("16,24"), "center accepts x,y");
			ts=PaintTool.symmetryTransforms();
			m=PaintTool.symPoint(ts[1], 4, 10);
			check(m.x==27 && m.y==10, "custom axis x=16 mirrors 4 to 27: "+m);
			check(PaintTool.setSymmetryCenter(""), "empty resets the centre");
			check(PaintTool.symmetryCenterX<0, "centre back to the canvas centre");
			check(!PaintTool.setSymmetryCenter("abc"), "garbage rejected");
			check(PaintTool.parseSymmetry("radial 8")==PaintTool.SYM_RADIAL && PaintTool.symmetryAxes==8, "radial N parses the count");
			check(PaintTool.parseSymmetry("quad")==PaintTool.SYM_QUAD && PaintTool.parseSymmetry("bogus")<0, "names parse");
			//バケツ: 対称な位置からも塗る(左半分だけ囲った箱に塗ると右の箱も塗られる)
			PaintTool.symmetry=PaintTool.SYM_VERTICAL;
			frame.mainImg=new BufferedImage(64,48,BufferedImage.TYPE_INT_ARGB);
			java.awt.Graphics2D g=frame.mainImg.createGraphics();
			g.setColor(Color.BLACK); g.drawRect(2,2,20,20); g.drawRect(63-22,2,20,20); g.dispose();
			frame.pat=null;
			PaintTool.setPattern(false);
			frame.tool=new PaintBucketTool();
			frame.tool.mouseDown(10,10);
			frame.tool.mouseUp(10,10);
			check((frame.mainImg.getRGB(10,10)>>>24)!=0, "bucket fills the clicked box");
			check((frame.mainImg.getRGB(63-10,10)>>>24)!=0, "bucket fills the mirrored box too");
			check((frame.mainImg.getRGB(32,40)>>>24)==0, "bucket leaves the outside alone");
		}finally{
			PaintTool.symmetry=oldSym; PaintTool.symmetryAxes=oldAxes; PaintTool.symmetryCenterX=oldCx; PaintTool.symmetryCenterY=oldCy;
			PaintTool.lineSize=oldLine; PaintTool.drawMultiple=oldMultiple; frame.dispose();
		}
	}

	//Draw Multipleの間隔(multiSpace): 前回残した位置からその画素数未満の動きでは
	//図形を残さない。1なら以前どおり毎回残す。
	static void testMultiSpace(){
		PCARDFrame frame=newFrame(72,64);
		frame.fore=new CPButton(Color.BLACK,0,0,false);
		frame.back=new CPButton(Color.WHITE,0,1,false);
		frame.pat=null; frame.fill=false;
		boolean oldMultiple=PaintTool.drawMultiple; int oldSpace=PaintTool.multiSpace; float oldLine=PaintTool.lineSize;
		try{
			PaintTool.drawMultiple=true; PaintTool.lineSize=1;
			for(int space : new int[]{1, 9}){
				PaintTool.multiSpace=space;
				frame.mainImg=new BufferedImage(72,64,BufferedImage.TYPE_INT_ARGB);
				frame.tool=new RectTool();
				frame.tool.mouseDown(10,10);
				frame.tool.mouseStillDown(12,12);
				frame.tool.mouseStillDown(14,14);
				frame.tool.mouseStillDown(30,30);
				frame.tool.mouseUp(30,30);
				boolean midKept=(frame.mainImg.getRGB(14,12)>>>24)!=0;
				check(midKept==(space==1), "multiSpace "+space+": intermediate outline kept="+midKept);
				check((frame.mainImg.getRGB(12,11)>>>24)!=0, "multiSpace "+space+": first outline kept");
				check((frame.mainImg.getRGB(30,20)>>>24)!=0, "multiSpace "+space+": final outline kept");
			}
		}finally{
			PaintTool.drawMultiple=oldMultiple; PaintTool.multiSpace=oldSpace; PaintTool.lineSize=oldLine; frame.dispose();
		}
	}

	//浮動選択のハンドル: 角をドラッグすると拡大縮小、角の外側をドラッグすると回転。
	//1回のドラッグがUndoの1段。
	//選択範囲を動かしたときの再描画範囲(PaintTool.floatingPaintBounds)は、選択枠
	//だけでなく枠の外にはみ出す変形ハンドルと回転のつまみも含むこと。以前は
	//選択範囲+1ピクセルしか描き直さず、ドラッグするとハンドルやつまみの跡が
	//画面に残っていた(画面全体が描き直されると消える)。
	static void testFloatingDragRepaintCoversHandles(){
		PCARDFrame frame=newFrame(160,140);
		float savedBit=frame.bit;
		try{
			for(int y=40; y<70; y++) for(int x=40; x<90; x++) frame.mainImg.setRGB(x,y,0xFF336699);
			frame.tool=new SelectTool();
			for(float bit : new float[]{1f, 0.5f, 2f}){
				frame.bit=bit;
				PaintTool.mouseDown(40,40); PaintTool.mouseUp(90,70);
				FloatingSelection f=frame.floating;
				check(f!=null, "lifted at zoom "+bit);
				for(int[] at : new int[][]{{40,40},{40,2},{5,90}}){ //つまみが上/下に来る位置も
					f.moveBy(at[0]-f.x, at[1]-f.y);
					BufferedImage img=new BufferedImage(400,400,BufferedImage.TYPE_INT_ARGB);
					Graphics2D g=img.createGraphics();
					g.translate(100,100);
					f.paintAnts(g);
					PaintTool.paintTransformHandles(g);
					g.dispose();
					Rectangle r=PaintTool.toPhysical(PaintTool.floatingPaintBounds(f));
					r.translate(100,100);
					for(int y=0; y<img.getHeight(); y++) for(int x=0; x<img.getWidth(); x++){
						if((img.getRGB(x,y)>>>24)!=0 && !r.contains(x,y)){
							check(false, "overlay pixel ("+(x-100)+","+(y-100)+") outside the drag repaint rect "+r+" at zoom "+bit+" pos "+at[0]+","+at[1]);
						}
					}
				}
				PaintTool.discardFloating();
			}
		}finally{
			frame.bit=savedBit;
			frame.floating=null;
		}
	}

	static void testTransformHandles(){
		PCARDFrame frame=newFrame(120,100);
		boolean savedAA=PaintTool.antialias;
		try{
			PaintTool.antialias=false;
			for(int y=10; y<30; y++) for(int x=10; x<50; x++) frame.mainImg.setRGB(x,y,0xFF336699);
			frame.tool=new SelectTool();
			PaintTool.mouseDown(10,10); PaintTool.mouseUp(50,30);
			FloatingSelection f=frame.floating;
			check(f!=null && f.bounds().equals(new Rectangle(10,10,40,20)), "lifted: "+(f==null?null:f.bounds()));
			check(PaintTool.hitTransformHandle(f,50,30)==8, "SE corner handle");
			check(PaintTool.hitTransformHandle(f,30,10)==2, "N edge handle");
			check(PaintTool.hitTransformHandle(f,10,20)==4, "W edge handle");
			check(PaintTool.hitTransformHandle(f,30,20)==PaintTool.HANDLE_NONE, "inside is not a handle");
			Point knob=PaintTool.rotateKnob(f);
			check(knob.equals(new Point(30,30+18)), "knob goes below when the top is near the canvas edge: "+knob);
			check(PaintTool.hitTransformHandle(f,knob.x,knob.y)==PaintTool.HANDLE_ROTATE, "the knob rotates");
			check(PaintTool.hitTransformHandle(f,62,42)==PaintTool.HANDLE_NONE, "outside a corner is nothing (click commits)");
			check(PaintTool.hitTransformHandle(f,20,40)==PaintTool.HANDLE_NONE, "outside an edge is nothing");
			//拡大: 右下のハンドルを(90,50)へ
			PaintTool.mouseDown(50,30);
			check(PaintTool.transformMode==8, "drag on the handle starts a transform");
			PaintTool.mouseStillDown(70,40);
			check(frame.floating.bounds().equals(new Rectangle(10,10,60,30)), "live preview: "+frame.floating.bounds());
			PaintTool.mouseStillDown(90,50);
			PaintTool.mouseUp(90,50);
			check(PaintTool.transformMode==PaintTool.HANDLE_NONE, "transform ends on mouse up");
			check(frame.floating.bounds().equals(new Rectangle(10,10,80,40)), "scaled to the dragged corner: "+frame.floating.bounds());
			check(frame.floating.image.getRGB(79,39)==0xFF336699, "scaled pixels");
			check(frame.mainImg.getRGB(10,10)==0, "surface untouched while floating");
			//回転: つまみから、中心(50,30)まわりに90°(shiftで15°刻み)
			knob=PaintTool.rotateKnob(frame.floating);
			PaintTool.mouseDown(knob.x,knob.y);
			check(PaintTool.transformMode==PaintTool.HANDLE_ROTATE, "drag on the knob rotates");
			GUI.key[11]=2;
			try{
				//つまみの中心からのベクトル(dx,dy)を90°回すと(-dy,dx)
				int dx=knob.x-50, dy=knob.y-30;
				PaintTool.mouseStillDown(50-dy+1,30+dx+1); //少しずれても15°刻みに丸まる
				PaintTool.mouseUp(50-dy+1,30+dx+1);
			}finally{ GUI.key[11]=0; }
			check(frame.floating.width()==40 && frame.floating.height()==80, "rotated 90 degrees: "+frame.floating.bounds());
			check(frame.floating.bounds().equals(new Rectangle(30,-10,40,80)), "rotation keeps the centre: "+frame.floating.bounds());
			//Undo: 回転が1段、持ち上げ直後の拡大は持ち上げと1段(選択して動かすのと同じ)
			GMenuPaint.applyHistory(frame,false);
			check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(10,10,80,40)), "undo reverts the rotation: "+frame.floating.bounds());
			GMenuPaint.applyHistory(frame,false);
			check(frame.floating==null && frame.mainImg.getRGB(10,10)==0xFF336699, "undo of lift+scale restores the surface");
			GMenuPaint.applyHistory(frame,true);
			check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(10,10,80,40)), "redo re-floats the scaled selection");
			//確定
			PaintTool.mouseDown(100,90); PaintTool.mouseUp(100,90);
			check(frame.floating==null && frame.mainImg.getRGB(89,39)==0xFF336699, "click outside commits the scaled selection");
		}finally{
			PaintTool.antialias=savedAA;
			frame.dispose();
		}
	}

	//Power Keys: オンのときだけ、修飾キー無しの1文字でペイントメニューが動く
	static void testPowerKeysOnCanvas() throws Exception {
		PCARD saved=PCARD.pc;
		PCARD frame=new PCARD();
		PCARD.pc=frame;
		frame.intl=new International("English");
		frame.mainPane=new MyPanel(frame);
		frame.mainPane.setBounds(0,0,100,80);
		frame.mainImg=new BufferedImage(100,80,BufferedImage.TYPE_INT_ARGB);
		frame.bgImg=argb(100,80,0xFFFFFFFF);
		PaintTool.owner=frame;
		HZ.editBackground=false;
		boolean savedPower=PaintTool.powerKeys, savedCentered=PaintTool.drawCentered;
		float savedLine=PaintTool.lineSize;
		java.awt.event.KeyEvent c=new java.awt.event.KeyEvent(frame.mainPane, java.awt.event.KeyEvent.KEY_PRESSED, 0, 0, java.awt.event.KeyEvent.VK_C, 'c');
		try{
			frame.tool=new SelectTool();
			PaintTool.drawCentered=false;
			PaintTool.setPowerKeys(false);
			check(!PaintTool.handlePowerKey(c), "power keys off: not handled");
			check(!PaintTool.drawCentered, "power keys off: nothing changed");
			PaintTool.setPowerKeys(true);
			check(PaintTool.handlePowerKey(c), "C is handled");
			check(PaintTool.drawCentered, "C toggles Draw Centered");
			java.awt.event.KeyEvent cmdC=new java.awt.event.KeyEvent(frame.mainPane, java.awt.event.KeyEvent.KEY_PRESSED, 0,
				java.awt.event.InputEvent.META_DOWN_MASK, java.awt.event.KeyEvent.VK_C, 'c');
			check(!PaintTool.handlePowerKey(cmdC), "command-C is a shortcut, not a power key");
			frame.tool=null; //ブラウズツール
			check(!PaintTool.handlePowerKey(c), "browse tool: not handled");
			frame.tool=new BrushTool();
			check(PaintTool.runPowerKey('3') && PaintTool.lineSize==3, "3 sets the line size");
			//選択範囲に対するコマンド
			for(int y=10; y<20; y++) for(int x=10; x<30; x++) frame.mainImg.setRGB(x,y, x<20 ? 0xFF000000 : 0xFFFFFFFF);
			frame.tool=new SelectTool();
			PaintTool.mouseDown(10,10); PaintTool.mouseUp(30,20);
			check(PaintTool.runPowerKey('H'), "H handled");
			check(frame.floating.image.getRGB(0,0)==0xFFFFFFFF && frame.floating.image.getRGB(19,0)==0xFF000000, "H flips the selection horizontally");
			check(PaintTool.runPowerKey(']') && frame.floating.width()==10 && frame.floating.height()==20, "] rotates right");
			//文字入力中は効かない
			frame.tool=new TypeTool();
			frame.floating=null;
			frame.tool.mouseDown(5,5); frame.tool.mouseUp(5,5);
			check(!PaintTool.handlePowerKey(c), "typing paint text: not handled");
			frame.tool.clear();
		}finally{
			PaintTool.setPowerKeys(savedPower);
			PaintTool.drawCentered=savedCentered;
			PaintTool.lineSize=savedLine;
			frame.dispose();
			PCARD.pc=saved;
		}
	}

	//Paint Text: 入力中にフォント・大きさ・色を変えるとその場で反映され、確定は
	//PaintメニューのAntialiasに従う(オフなら中間色の画素が出ない)
	static void testTypeToolFollowsSettings(){
		PCARD saved=PCARD.pc;
		PCARD settings=new PCARD();
		PCARD.pc=settings;
		settings.stack=new OStack(settings);
		settings.stack.createdByVersion="2.0";
		settings.textFont="Dialog";
		settings.textSize=12;
		settings.textStyle=0;
		PCARDFrame frame=newFrame(200,80);
		frame.fore=new CPButton(Color.BLACK,0,0,false);
		boolean savedAA=PaintTool.antialias;
		try{
			TypeTool tool=new TypeTool();
			frame.tool=tool;
			tool.mouseDown(10,10); tool.mouseUp(10,10);
			tool.area.setText("ABAB");
			int h12=tool.area.getHeight();
			check(tool.area.getFont().getSize()==12, "starts at the current size");
			//入力中に大きさと色を変える
			settings.textSize=24;
			frame.fore.makeIcon(Color.RED);
			check(tool.area.getFont().getSize()==24, "size change applies while typing: "+tool.area.getFont().getSize());
			check(tool.area.getHeight()>h12, "the input box grows with the text");
			check(tool.area.getForeground().equals(Color.RED), "colour change applies while typing");
			//確定: Antialiasオフでは黒か透明の画素だけ
			PaintTool.antialias=false;
			TypeTool.refreshLive();
			frame.fore.makeIcon(Color.BLACK);
			tool.end();
			check(!hasIntermediateGrey(frame.mainImg), "antialias off: no grey edge pixels");
			Rectangle big=inkBounds(frame.mainImg);
			check(big!=null && big.height>=16, "committed at 24pt: "+big);
			//Antialiasオンなら中間色が出る
			PaintTool.clearImage(frame.mainImg);
			PaintTool.antialias=true;
			tool=new TypeTool(); frame.tool=tool;
			tool.mouseDown(10,10); tool.mouseUp(10,10);
			tool.area.setText("ABAB");
			tool.end();
			check(hasIntermediateGrey(frame.mainImg), "antialias on: grey edge pixels");
		}finally{
			PaintTool.antialias=savedAA;
			frame.dispose();
			settings.dispose();
			PCARD.pc=saved;
		}
	}

	private static boolean hasIntermediateGrey(BufferedImage img){
		for(int y=0; y<img.getHeight(); y++){
			for(int x=0; x<img.getWidth(); x++){
				int c=img.getRGB(x,y);
				int a=c>>>24;
				if(a==0) continue;
				int r=(c>>16)&0xFF;
				if(a!=255 || (r!=0 && r!=255)) return true;
			}
		}
		return false;
	}

	private static PCARDFrame newFrame(int w, int h){
		PCARDFrame frame = new PCARDFrame();
		frame.mainPane = new MyPanel(frame);
		frame.mainPane.setBounds(0, 0, w, h);
		frame.mainImg = new BufferedImage(w, h, BufferedImage.TYPE_INT_ARGB);
		frame.bgImg = argb(w, h, 0xFFFFFFFF);
		PaintTool.owner = frame;
		HZ.editBackground = false;
		return frame;
	}

	//HyperCard本来の18ツールのうち未実装だった角丸矩形と曲線。
	//角丸矩形は角を残し、曲線はDraw Filled時に軌跡を閉じて塗ること。
	static void testRestoredClassicTools(){
		PCARDFrame frame = newFrame(64, 48);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		float savedLine = PaintTool.lineSize;
		boolean savedAA = PaintTool.antialias;
		try{
			PaintTool.lineSize = 1;
			PaintTool.antialias = false;
			frame.fill = false;
			frame.tool = new RoundRectTool();
			frame.tool.mouseDown(8, 8);
			frame.tool.mouseStillDown(40, 28);
			frame.tool.mouseUp(40, 28);
			check((frame.mainImg.getRGB(8,8)>>>24)==0, "round rect leaves its corner outside");
			check((frame.mainImg.getRGB(24,8)>>>24)!=0, "round rect draws its top edge");
			check((frame.mainImg.getRGB(8,18)>>>24)!=0, "round rect draws its side edge");
			check(PaintUndo.undo(frame), "round rect is undoable");
			check(PaintTool.isAllTransparent(frame.mainImg), "round rect undo restores the surface");

			frame.fill = true;
			frame.tool = new CurveTool();
			frame.tool.mouseDown(10, 34);
			frame.tool.mouseStillDown(25, 10);
			frame.tool.mouseStillDown(44, 34);
			frame.tool.mouseUp(10, 34);
			check((frame.mainImg.getRGB(25,25)>>>24)!=0, "filled curve closes and fills its freehand path");
			check(PaintUndo.undo(frame), "curve is undoable");
			check(PaintTool.isAllTransparent(frame.mainImg), "curve undo restores the surface");
		}finally{
			PaintTool.lineSize = savedLine;
			PaintTool.antialias = savedAA;
			frame.dispose();
		}
	}

	static void testClassicDrawingOptions(){
		PCARDFrame frame=newFrame(72,64);
		frame.fore=new CPButton(Color.BLACK,0,0,false);
		frame.back=new CPButton(Color.WHITE,0,1,false);
		frame.pat=null; frame.fill=false;
		boolean oldCentered=PaintTool.drawCentered, oldMultiple=PaintTool.drawMultiple, oldGrid=PaintTool.drawingGrid;
		int oldGridSize=PaintTool.drawingGridSize;
		try{
			PaintTool.drawCentered=true;
			frame.tool=new RectTool();
			frame.tool.mouseDown(30,24); frame.tool.mouseUp(40,29);
			check((frame.mainImg.getRGB(20,24)>>>24)!=0 && (frame.mainImg.getRGB(30,19)>>>24)!=0,
				"Draw Centered uses the first point as the centre");
			check((frame.mainImg.getRGB(30,24)>>>24)==0, "center of an outline stays empty");

			frame.mainImg=new BufferedImage(72,64,BufferedImage.TYPE_INT_ARGB);
			PaintTool.drawCentered=false; PaintTool.drawMultiple=true;
			frame.tool=new RectTool();
			frame.tool.mouseDown(10,10); frame.tool.mouseStillDown(20,20);
			frame.tool.mouseStillDown(30,30); frame.tool.mouseUp(30,30);
			check((frame.mainImg.getRGB(15,20)>>>24)!=0, "Draw Multiple retains an earlier drag outline");
			check((frame.mainImg.getRGB(30,15)>>>24)!=0, "Draw Multiple also retains the final outline");

			frame.mainImg=new BufferedImage(72,64,BufferedImage.TYPE_INT_ARGB);
			PaintTool.drawMultiple=false; PaintTool.drawingGrid=true; PaintTool.drawingGridSize=8;
			frame.tool=new LineTool(); PaintTool.owner=frame;
			PaintTool.mouseDown(3,5); PaintTool.mouseUp(19,22);
			check((frame.mainImg.getRGB(0,8)>>>24)!=0 && (frame.mainImg.getRGB(16,24)>>>24)!=0,
				"drawing grid snaps both line endpoints to 8px intersections");

			frame.mainImg=new BufferedImage(72,64,BufferedImage.TYPE_INT_ARGB);
			PaintTool.drawingGrid=false; frame.tool=new LineTool();
			GUI.key[11]=2;
			frame.tool.mouseDown(10,10); frame.tool.mouseUp(40,20);
			check((frame.mainImg.getRGB(41,18)>>>24)!=0, "Shift constrains a line to 15 degree steps");
		}finally{
			GUI.key[11]=0; PaintTool.drawCentered=oldCentered; PaintTool.drawMultiple=oldMultiple;
			PaintTool.drawingGrid=oldGrid; PaintTool.drawingGridSize=oldGridSize; frame.dispose();
		}
	}

	private static int countListener(Component c, Object listener){
		int n=0;
		for(java.awt.event.MouseListener l : c.getMouseListeners()) if(l==listener) n++;
		return n;
	}
	private static int countMotionListener(Component c, Object listener){
		int n=0;
		for(java.awt.event.MouseMotionListener l : c.getMouseMotionListeners()) if(l==listener) n++;
		return n;
	}

	//ペイント→ブラウズ→ペイントと往復しても、paintGUIの解除が冪等で
	//(2回目の解除でdropがnullでも例外にならず)、部品とmainPaneに
	//paintGUIがちょうど1つずつ付くこと。以前は2回目の突入で
	//NullPointerExceptionになり、カード全体のマウス操作が効かなくなっていた。
	static void testPaintListenerRoundTrip(){
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		try{
			frame.mainPane = new MyPanel(frame);
			OStack stack = new OStack(null);
			frame.stack = stack;
			OCard card = new OCard(stack);
			stack.curCard = card;
			card.bg = new OBackground(stack);
			OField fld = new OField(card, 1);
			fld.fld = new MyTextArea("");
			card.fldList.add(fld);
			OButton btn = new OButton(card, 2);
			btn.style = 1;
			btn.btn = new RectButton(btn, "b");
			card.btnList.add(btn);

			//一度も付けていない状態で外しても落ちない
			paintGUI.gui.removeListenerFromParts();
			//Browse→Paint→Browse→Paint
			paintGUI.gui.addListenerToParts();
			paintGUI.gui.removeListenerFromParts();
			check(paintGUI.gui.drop==null, "drop must be released on leaving paint mode");
			//ChangeTool()は登録前にもう一度外す
			paintGUI.gui.removeListenerFromParts();
			paintGUI.gui.addListenerToParts();
			paintGUI.gui.removeListenerFromParts();
			paintGUI.gui.addListenerToParts();
			check(countListener(fld.fld, paintGUI.gui)==1, "field must have exactly one paintGUI mouse listener");
			check(countMotionListener(fld.fld, paintGUI.gui)==1, "field must have exactly one paintGUI motion listener");
			check(countListener(btn.btn, paintGUI.gui)==1, "button must have exactly one paintGUI mouse listener");
			check(countMotionListener(btn.btn, paintGUI.gui)==1, "button must have exactly one paintGUI motion listener");
			check(paintGUI.gui.drop!=null && frame.mainPane.getDropTarget()==paintGUI.gui.drop, "mainPane drop target must be installed");

			//カード作り直し相当: 新しい部品へ付け直すと古い部品には残らず新しい部品に1つ
			OField fld2 = new OField(card, 3);
			fld2.fld = new MyTextArea("");
			card.fldList.set(0, fld2);
			paintGUI.gui.removeListenerFromParts();
			paintGUI.gui.addListenerToParts();
			check(countListener(fld2.fld, paintGUI.gui)==1, "rebuilt field must get paintGUI");
			paintGUI.gui.removeListenerFromParts();
		}
		finally{
			PCARD.pc = saved;
			frame.dispose();
		}
	}

	//背景編集でsetSurface()してもカード画像が置き換わらないこと
	static void testSetSurfaceKeepsLayersSeparate(){
		PCARDFrame frame = newFrame(40, 30);
		BufferedImage card = frame.mainImg;
		BufferedImage newBg = argb(40, 30, 0xFF00FF00);
		HZ.editBackground = true;
		try{
			frame.setSurface(newBg);
			check(frame.bgImg==newBg, "bgImg must be replaced");
			check(frame.mainImg==card, "mainImg must not be replaced while editing the background");
		}
		finally{
			HZ.editBackground = false;
		}
		BufferedImage newCard = argb(40, 30, 0xFFFF0000);
		frame.setSurface(newCard);
		check(frame.mainImg==newCard, "mainImg must be replaced");
		check(frame.bgImg==newBg, "bgImg must not be replaced while editing the card");
	}

	//Undo/Redoがスナップショット専用バッファで動くこと
	static void testUndoRedo(){
		PCARDFrame frame = newFrame(40, 30);
		frame.mainImg.setRGB(5, 5, 0xFF0000FF);
		PaintUndo.snapshot(frame);
		frame.mainImg.setRGB(5, 5, 0xFFFF0000);
		frame.mainImg.setRGB(6, 5, 0xFFFF0000);
		check(PaintUndo.undo(frame), "undo");
		check(frame.mainImg.getRGB(5,5)==0xFF0000FF && (frame.mainImg.getRGB(6,5)&0xFF000000)==0, "undo restores");
		check(PaintUndo.redo(frame), "redo");
		check(frame.mainImg.getRGB(5,5)==0xFFFF0000 && frame.mainImg.getRGB(6,5)==0xFFFF0000, "redo restores");
		//サイズが変わっていてもサイズごと戻る
		PaintUndo.snapshot(frame);
		frame.setSurface(new BufferedImage(30, 40, BufferedImage.TYPE_INT_ARGB));
		check(PaintUndo.undo(frame), "undo after resize");
		check(frame.mainImg.getWidth()==40 && frame.mainImg.getHeight()==30, "undo restores the size");
		check(frame.mainImg.getRGB(5,5)==0xFFFF0000, "undo restores the pixels after resize");
	}

	//履歴は変わった画素を囲む矩形だけを持つ(全画面のコピーを段数ぶん持たない)
	static void testDiffHistoryIsSmall(){
		PCARDFrame frame = newFrame(400, 300);
		try{
			PaintUndo.snapshot(frame);
			frame.mainImg.setRGB(10, 20, 0xFF112233);
			frame.mainImg.setRGB(13, 22, 0xFF445566);
			PaintUndo.flush(frame);
			PaintUndo.Entry e = frame.paintHistory.past.peekLast();
			check(e!=null && e.rect.equals(new Rectangle(10, 20, 4, 3)), "entry holds the changed rectangle: "+(e==null?null:e.rect));
			check(e.bytes()==4L*4*3*2, "entry stores before/after of that rectangle only: "+e.bytes());
			//同じ状態のまま区切っても何も積まれない
			PaintUndo.snapshot(frame);
			PaintUndo.flush(frame);
			check(frame.paintHistory.size()==1, "no-op snapshot leaves no entry");
			check(PaintUndo.undo(frame) && (frame.mainImg.getRGB(10,20)&0xFF000000)==0 && (frame.mainImg.getRGB(13,22)&0xFF000000)==0, "undo the diff");
			check(PaintUndo.redo(frame) && frame.mainImg.getRGB(13,22)==0xFF445566, "redo the diff");
		}finally{ frame.dispose(); }
	}

	static void testHistorySequence(){
		PCARDFrame frame = newFrame(12, 10);
		try{
			for(int i=1; i<=4; i++){
				PaintUndo.snapshot(frame);
				frame.mainImg.setRGB(1,1,0xFF000000+i);
			}
			for(int i=3; i>=0; i--){
				check(PaintUndo.undo(frame), "multiple undo " + i);
				check(frame.mainImg.getRGB(1,1)==(i==0 ? 0 : 0xFF000000+i), "undo pixels " + i);
			}
			check(!PaintUndo.undo(frame), "undo stops at oldest state");
			for(int i=1; i<=4; i++){
				check(PaintUndo.redo(frame), "multiple redo " + i);
				check(frame.mainImg.getRGB(1,1)==0xFF000000+i, "redo pixels " + i);
			}
			check(!PaintUndo.redo(frame), "redo stops at newest state");
			PaintUndo.undo(frame);
			PaintUndo.snapshot(frame);
			frame.mainImg.setRGB(1,1,0xFFFF0000);
			check(!PaintUndo.redo(frame), "new edit discards redo");

			HZ.editBackground = true;
			PaintUndo.snapshot(frame);
			frame.bgImg.setRGB(1,1,0xFF0000FF);
			HZ.editBackground = false;
			check(PaintUndo.undo(frame), "undo background while editing card");
			check(frame.bgImg.getRGB(1,1)==0xFFFFFFFF, "background restored");
			check(frame.mainImg.getRGB(1,1)==0xFFFF0000, "card unaffected by background undo");
			check(PaintUndo.redo(frame) && frame.bgImg.getRGB(1,1)==0xFF0000FF, "background redo");
			frame.releasePaintBuffers();
			check(frame.paintHistory.past.isEmpty() && frame.paintHistory.future.isEmpty(), "release clears history");
			frame.mainImg = argb(12,10,0);
			for(int i=1; i<=PaintUndo.MAX_STEPS+10; i++){
				PaintUndo.snapshot(frame);
				frame.mainImg.setRGB(1,1,0xFF000000+i);
			}
			check(frame.paintHistory.past.size()==PaintUndo.MAX_STEPS, "history bounded");
		}finally{
			HZ.editBackground = false;
			frame.dispose();
		}
	}

	static void testTextHistory(){
		PCARD saved = PCARD.pc;
		PCARD settings = new PCARD();
		PCARD.pc = settings;
		settings.stack = new OStack(settings);
		settings.stack.createdByVersion = "2.0";
		settings.textFont = "Dialog";
		settings.textSize = 14;
		PCARDFrame frame = newFrame(100,60);
		frame.fore = new CPButton(Color.BLACK,0,0,false);
		try{
			TypeTool tool = new TypeTool();
			frame.tool = tool;
			tool.mouseDown(5,5);
			tool.mouseUp(5,5);
			tool.area.setText("Undo");
			check(frame.paintHistory.past.isEmpty() && frame.paintHistory.pending(), "text creates only one pending snapshot");
			GMenuPaint.applyHistory(frame, false);
			check(frame.paintHistory.past.isEmpty() && frame.paintHistory.future.size()==1, "text is one history step");
			check(PaintTool.isAllTransparent(frame.mainImg), "undo active text");
			GMenuPaint.applyHistory(frame, true);
			check(!PaintTool.isAllTransparent(frame.mainImg), "redo active text retains glyphs");
			check(!PaintUndo.redo(frame), "no extra text redo step");
		}finally{
			frame.dispose();
			settings.dispose();
			PCARD.pc = saved;
		}
	}

	//FatBitsを抜けたあとbitLeft/bitTopが残っていると、bit==1でも物理座標への変換が
	//ずれ、文字ツールの入力枠がクリックした場所と違うところに出ていた。
	static void testLeavingFatBitsResetsOffsets() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame);
		frame.mainPane.setBounds(0, 0, 200, 120);
		frame.mainImg = new BufferedImage(200, 120, BufferedImage.TYPE_INT_ARGB);
		frame.bgImg = argb(200, 120, 0xFFFFFFFF);
		PaintTool.owner = frame;
		HZ.editBackground = false;
		try{
			frame.bit = 8;
			frame.bitLeft = 40;
			frame.bitTop = 30;
			Rectangle fat = PaintTool.toPhysical(new Rectangle(50,40,1,1));
			check(fat.x==80 && fat.y==80, "FatBits maps through the view offset");
			frame.tool = new PencilTool();
			GUI.key[14] = 1;
			try{ frame.tool.mouseDown(60,50); }
			finally{ GUI.key[14] = 0; }
			check(frame.bit==1 && frame.bitLeft==0 && frame.bitTop==0, "command-click leaves FatBits with offsets cleared");
			frame.bit = 8; frame.bitLeft = 40; frame.bitTop = 30;
			GMenuPaint.doMenu("FatBits");
			check(frame.bit==1 && frame.bitLeft==0 && frame.bitTop==0, "FatBits menu clears the offsets");
			//念のため: 古い値が残っていても等倍では使わない
			frame.bitLeft = 40; frame.bitTop = 30;
			Rectangle plain = PaintTool.toPhysical(new Rectangle(50,40,1,1));
			check(plain.x==50 && plain.y==40, "offsets are ignored at 1x");
		}finally{
			frame.dispose();
			PCARD.pc = saved;
		}
	}

	//2倍表示モードでは、確定した文字が入力中の2倍の大きさになり、幅が足りずに
	//末尾の文字が折り返されて消えていた。確定は論理サイズで、折り返し無しで行う。
	static void testTextCommitIgnoresDisplayScale(){
		PCARD saved = PCARD.pc;
		int savedZoom = PCARD.zoomChoice;
		PCARD settings = new PCARD();
		PCARD.pc = settings;
		settings.stack = new OStack(settings);
		settings.stack.createdByVersion = "2.0";
		settings.textFont = "Dialog";
		settings.textSize = 12;
		PCARDFrame frame = newFrame(200,80);
		frame.fore = new CPButton(Color.BLACK,0,0,false);
		try{
			Rectangle[] boxes = new Rectangle[2];
			for(int i=0; i<2; i++){
				PCARD.zoomChoice = i==1 ? DisplayZoom.ONE_OR_TWO : DisplayZoom.ONE;
				PaintTool.clearImage(frame.mainImg);
				TypeTool tool = new TypeTool();
				frame.tool = tool;
				tool.mouseDown(10,10);
				tool.mouseUp(10,10);
				tool.area.setText("ABAB");
				tool.end();
				boxes[i] = inkBounds(frame.mainImg);
				//HyperCard J-2.3's paint text is opaque: the line stands on a white box
				check((frame.mainImg.getRGB(boxes[i].x-1, boxes[i].y+boxes[i].height/2)&0xFFFFFFFF)==0xFFFFFFFF, "paint text on a white box at scale "+(i+1)+": "+Integer.toHexString(frame.mainImg.getRGB(boxes[i].x-1, boxes[i].y+boxes[i].height/2)));
				check(boxes[i]!=null, "text committed at scale "+(i+1));
			}
			check(boxes[0].equals(boxes[1]), "committed text is the same at 1x and 2x: "+boxes[0]+" vs "+boxes[1]);
			check(boxes[0].height<=settings.textSize+2, "committed text has the logical size: "+boxes[0]);
			check(boxes[0].width>=24, "all four letters were committed (no wrapping): "+boxes[0]);
			//HyperCard puts the pen and the first baseline at the clicked point (10,10)
			check(boxes[0].x>=10 && boxes[0].x<=12, "text starts at the clicked point: "+boxes[0]);
			check(boxes[0].y+boxes[0].height>=9 && boxes[0].y+boxes[0].height<=11, "text stands on the clicked point: "+boxes[0]);
		}finally{
			frame.dispose();
			settings.dispose();
			PCARD.pc = saved;
			PCARD.zoomChoice = savedZoom;
		}
	}

	//入力中のテキスト枠は、フォーカスが無いとき(他のアプリが前面)はMyTextAreaの独自描画で
	//描かれる。そのときもFatBitsの倍率で文字と余白が描かれ、確定した文字と同じ位置になる。
	static void testTextPreviewScale(){
		PCARD saved = PCARD.pc;
		PCARD settings = new PCARD();
		PCARD.pc = settings;
		settings.stack = new OStack(settings);
		settings.stack.createdByVersion = "2.0";
		settings.textFont = "Dialog";
		settings.textSize = 12;
		PCARDFrame frame = newFrame(64,32);
		frame.fore = new CPButton(Color.BLACK,0,0,false);
		try{
			frame.bit = 8;
			TypeTool tool = new TypeTool();
			frame.tool = tool;
			//the click is the pen and the baseline (HyperCard): low enough for the letter to be on the canvas
			tool.mouseDown(4,20);
			tool.mouseUp(4,20);
			tool.area.setText("H");
			check(tool.area.fixedScale==8, "preview draws at the canvas zoom");
			tool.area.fldData.useMyDraw = true;
			BufferedImage preview = new BufferedImage(tool.area.getWidth(), tool.area.getHeight(), BufferedImage.TYPE_INT_ARGB);
			Graphics2D g = preview.createGraphics();
			tool.area.paint(g);
			g.dispose();
			tool.area.fldData.useMyDraw = false;
			Rectangle p = opaqueBounds(preview);
			check(p!=null, "own-draw preview paints the glyph");
			check(p.width<tool.area.getWidth() && (preview.getRGB(0,0)>>>24)==0, "own-draw preview does not fill its box with white: "+p);
			Rectangle box = new Rectangle(tool.typeRect);
			tool.end();
			Rectangle c = inkBounds(frame.mainImg);
			check(c!=null, "text committed");
			//プレビューは物理(8倍)座標、確定は論理座標(枠はtypeRectから: the click is the pen and the baseline)
			check(Math.abs(p.x/8 + box.x - c.x)<=1 && Math.abs(p.y/8 + box.y - c.y)<=1,
				"own-draw preview lands where the text commits: preview "+p+" commit "+c);
			check(Math.abs(p.width/8 - c.width)<=1 && Math.abs(p.height/8 - c.height)<=1,
				"own-draw preview has the committed size: preview "+p+" commit "+c);
		}finally{
			frame.dispose();
			settings.dispose();
			PCARD.pc = saved;
		}
	}

	//16倍以上のFatBitsでは消しゴムはマス目1つぶん。マス目の中央をクリックすると
	//隣のマス目が消えていた。
	static void testEraserCellAtHighZoom(){
		PCARDFrame frame = newFrame(32,32);
		frame.bgImg = null;
		try{
			frame.bit = 16;
			frame.tool = new EraserTool();
			for(int y=0; y<32; y++) for(int x=0; x<32; x++) frame.mainImg.setRGB(x,y,0xFF000000);
			//マス目(5,5)の中央 = 物理(5*16+8, 5*16+8)
			PaintTool.mouseDown(5*16+8, 5*16+8);
			PaintTool.mouseUp(5*16+8, 5*16+8);
			check((frame.mainImg.getRGB(5,5)>>>24)==0, "eraser clears the cell under the pointer at 16x");
			for(int[] n : new int[][]{{4,4},{6,6},{6,5},{5,6},{4,5},{5,4}})
				check((frame.mainImg.getRGB(n[0],n[1])>>>24)!=0, "neighbour "+n[0]+","+n[1]+" survives");
			//最後の行・列も消せる
			PaintTool.mouseDown(31*16+8, 31*16+8);
			PaintTool.mouseUp(31*16+8, 31*16+8);
			check((frame.mainImg.getRGB(31,31)>>>24)==0, "eraser reaches the last cell at 16x");
			//8倍ではマス目2つぶんの四角
			frame.bit = 8;
			for(int y=0; y<32; y++) for(int x=0; x<32; x++) frame.mainImg.setRGB(x,y,0xFF000000);
			PaintTool.mouseDown(5*8+4, 5*8+4);
			PaintTool.mouseUp(5*8+4, 5*8+4);
			int cleared = 0;
			for(int y=0; y<32; y++) for(int x=0; x<32; x++) if((frame.mainImg.getRGB(x,y)>>>24)==0) cleared++;
			check(cleared==4, "eraser at 8x clears a 2x2 block, cleared="+cleared);
			check((frame.mainImg.getRGB(5,5)>>>24)==0, "the block includes the pointer's cell at 8x");
		}finally{
			frame.dispose();
		}
	}

	/** The bounds of the opaque dark pixels (the ink of text, not the white box it stands on) */
	private static Rectangle inkBounds(BufferedImage img){
		int l=Integer.MAX_VALUE, t=Integer.MAX_VALUE, r=-1, b=-1;
		for(int y=0; y<img.getHeight(); y++) for(int x=0; x<img.getWidth(); x++){
			int p=img.getRGB(x,y);
			if((p>>>24)<0x80 || ((p>>16)&255)+((p>>8)&255)+(p&255)>=384) continue;
			l=Math.min(l,x); t=Math.min(t,y); r=Math.max(r,x); b=Math.max(b,y);
		}
		return r<0 ? null : new Rectangle(l,t,r-l+1,b-t+1);
	}
	private static Rectangle opaqueBounds(BufferedImage img){
		int l=Integer.MAX_VALUE, t=Integer.MAX_VALUE, r=-1, b=-1;
		for(int y=0; y<img.getHeight(); y++) for(int x=0; x<img.getWidth(); x++){
			if((img.getRGB(x,y)>>>24)<0x80) continue;
			l=Math.min(l,x); t=Math.min(t,y); r=Math.max(r,x); b=Math.max(b,y);
		}
		return r<0 ? null : new Rectangle(l,t,r-l+1,b-t+1);
	}

	//浮動選択も履歴の一部: 持ち上げ+移動が1段、浮いている間の各操作が1段ずつ、
	//確定すると持ち上げから確定までが1段に畳まれる(HyperCard流)
	static void testFloatingHistory(){
		PCARDFrame frame = newFrame(60,40);
		try{
			frame.mainImg.setRGB(11,11,0xFF123456);
			frame.tool = new SelectTool();
			PaintTool.mouseDown(10,10);
			PaintTool.mouseUp(20,20);
			check(frame.floating!=null && frame.floating.pristine, "lifted");
			PaintTool.mouseDown(15,15);
			PaintTool.mouseStillDown(35,25);
			PaintTool.mouseUp(35,25);
			check(frame.floating.bounds().equals(new Rectangle(30,20,10,10)), "moved: "+frame.floating.bounds());
			//まだ浮いている状態でのUndo: 持ち上げ+移動がまとめて戻る
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating==null, "undo of lift+move drops the selection");
			check(frame.mainImg.getRGB(11,11)==0xFF123456, "undo floating move restores source");
			GMenuPaint.applyHistory(frame, true);
			check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(30,20,10,10)), "redo re-floats at the moved position");
			check(frame.mainImg.getRGB(11,11)==0, "redo move clears source");
			check(frame.floating.image.getRGB(1,1)==0xFF123456, "redo keeps the floating pixels");

			//浮いている間の操作は1段ずつ
			GMenuPaint.setUndo(); frame.floating.flipHorizontal(); //メニューのFlip Horizontalと同じ
			check(frame.floating.image.getRGB(8,1)==0xFF123456, "flip moved the pixel");
			GMenuPaint.setUndo(); frame.floating.invert();
			check(frame.floating.image.getRGB(8,1)==0xFFEDCBA9, "invert");
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating!=null && frame.floating.image.getRGB(8,1)==0xFF123456, "undo invert only");
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating!=null && frame.floating.image.getRGB(1,1)==0xFF123456, "undo flip only");
			GMenuPaint.applyHistory(frame, true);
			check(frame.floating.image.getRGB(8,1)==0xFF123456, "redo flip");

			//外をクリックして確定 → 持ち上げ・移動・反転・確定が1段に畳まれ、Undo1回で元へ
			PaintTool.mouseDown(55,35);
			check(frame.floating==null && frame.mainImg.getRGB(38,21)==0xFF123456, "commit stamps at the moved position");
			GMenuPaint.applyHistory(frame, false);
			check(frame.paintHistory.size()==0 && frame.paintHistory.future.size()==1, "commit collapsed the session into one step");
			check(frame.floating==null && frame.mainImg.getRGB(11,11)==0xFF123456 && frame.mainImg.getRGB(38,21)==0, "undo back to the original");
			GMenuPaint.applyHistory(frame, true);
			check(frame.floating==null && frame.mainImg.getRGB(38,21)==0xFF123456 && frame.mainImg.getRGB(11,11)==0, "redo the whole session");

			//ペースト
			PaintTool.pasteAsSelection(argb(3,3,0xFFFF0000));
			check(frame.floating!=null, "paste floats");
			frame.tool.end(); //ツール切替による確定でも履歴が残る
			check(frame.mainImg.getRGB(0,0)==0xFFFF0000, "paste committed");
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0, "undo paste after tool switch");
			check(frame.mainImg.getRGB(38,21)==0xFF123456, "paste undo retains prior edit");
			GMenuPaint.applyHistory(frame, true);
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0xFFFF0000, "redo paste");
			//浮いたままのペーストをUndo/Redo
			PaintTool.pasteAsSelection(argb(3,3,0xFF00FF00));
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0xFFFF0000, "undo uncommitted paste");
			//Redoで浮動選択が戻るとき、ツールが選択ツールでなければ切り替わる
			frame.tool = new PencilTool();
			GMenuPaint.applyHistory(frame, true);
			check(frame.floating!=null && frame.floating.image.getRGB(0,0)==0xFF00FF00, "redo uncommitted paste");
			check(frame.tool instanceof SelectTool, "redo into a floating state selects the select tool");
			//ペーストして捨てただけなら絵は変わらないので履歴に残らない
			int steps = frame.paintHistory.size();
			frame.tool.clear();
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0xFFFF0000, "clear discards the paste");
			PaintUndo.flush(frame);
			check(frame.paintHistory.size()==steps-1, "paste+discard leaves no history step");
			//持ち上げて捨てると穴が残る → 1段
			PaintTool.mouseDown(0,0);
			PaintTool.mouseUp(3,3);
			check(frame.floating!=null && frame.floating.image.getRGB(0,0)==0xFFFF0000, "lifted the red paste");
			frame.tool.clear();
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0, "discard leaves the hole");
			GMenuPaint.applyHistory(frame, false);
			check(frame.floating==null && frame.mainImg.getRGB(0,0)==0xFFFF0000, "undo discard restores the pixels");
		}finally{ frame.dispose(); }
	}

	//矩形選択→移動→確定で、浮動選択・Undo・サーフェースが別バッファで動くこと
	static void testSelectionMoveKeepsLayersSeparate(){
		PCARDFrame frame = newFrame(100, 80);
		for(int y=10; y<20; y++) for(int x=10; x<20; x++) frame.mainImg.setRGB(x, y, 0xFF123456);
		SelectTool tool = new SelectTool();
		frame.tool = tool;
		PaintTool.mouseDown(10, 10);
		PaintTool.mouseStillDown(15, 15);
		PaintTool.mouseUp(20, 20);
		check(tool.isMove(), "selection must float");
		check(frame.floating!=null && frame.floating.width()==10 && frame.floating.height()==10, "floating image sized to the selection");
		check(frame.floating.image.getRGB(0,0)==0xFF123456, "floating image holds the selected pixels");
		check((frame.mainImg.getRGB(10,10)&0xFF000000)==0, "selected area must be cut out of the surface");
		check(frame.paintHistory.pending(), "undo snapshot taken before the cut");
		check(frame.previewBuf==null, "previewBuf must not be used by the selection");
		check(tool.getSelectedSurface(frame)==frame.floating.image, "getSelectedSurface");

		//移動
		PaintTool.mouseDown(15, 15);
		PaintTool.mouseStillDown(45, 35);
		PaintTool.mouseUp(45, 35);
		check(frame.floating.bounds().equals(new Rectangle(40, 30, 10, 10)), "bounds: "+frame.floating.bounds());
		check(tool.getMoveRect().equals(new Rectangle(40, 30, 10, 10)), "getMoveRect: "+tool.getMoveRect());
		check(tool.getSelectedRect().equals(new Rectangle(10, 10, 10, 10)), "getSelectedRect: "+tool.getSelectedRect());

		//確定
		PaintTool.mouseDown(80, 70);
		check(!tool.isMove(), "selection must be dropped");
		check(frame.floating==null, "floating released");
		check(frame.mainImg.getRGB(45, 35)==0xFF123456, "pixels stamped at the new position");
		check((frame.mainImg.getRGB(10,10)&0xFF000000)==0, "old position stays empty");

		//Undo1回で元の位置へ戻る(持ち上げ〜確定が1段)
		check(PaintUndo.undo(frame), "undo after move");
		check(frame.floating==null, "undo of the move drops the selection");
		check(frame.mainImg.getRGB(10,10)==0xFF123456, "undo restores the original position");
		check((frame.mainImg.getRGB(45,35)&0xFF000000)==0, "undo removes the moved copy");
	}

	private static BufferedImage render(PCARDFrame frame){
		BufferedImage out = new BufferedImage(frame.mainPane.getWidth(), frame.mainPane.getHeight(), BufferedImage.TYPE_INT_ARGB);
		Graphics2D g = out.createGraphics();
		frame.mainPane.paintComponent(g);
		g.dispose();
		return out;
	}

	//paintComponentがサーフェース・プレビュー・浮動選択(ブレンド)・選択枠を重ねて描くこと
	static void testPanelRendersLayers(){
		PCARDFrame frame = newFrame(60, 40);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		for(int y=0; y<40; y++) for(int x=0; x<60; x++) frame.mainImg.setRGB(x, y, 0xFF808080);

		//浮動選択(Addモード)を作って描画
		SelectTool tool = new SelectTool();
		frame.tool = tool;
		PaintTool.mouseDown(10, 10);
		PaintTool.mouseUp(20, 20);
		frame.blendMode = MyPanel.blendMode.Add;
		frame.blendLevel = 100;
		BufferedImage out = render(frame);
		//切り取った穴の位置には背景(白)が見える
		check((out.getRGB(25, 25)&0x00FFFFFF)==0x808080, "surface drawn: "+Integer.toHexString(out.getRGB(25,25)));
		//浮動選択はAddで明るくなる(0x80+0x80=0xFF)
		check((out.getRGB(15, 15)&0x00FFFFFF)==0xFFFFFF, "floating selection blended: "+Integer.toHexString(out.getRGB(15,15)));
		//選択枠は白か黒の点で描かれる
		int edge = out.getRGB(10, 12)&0x00FFFFFF;
		check(edge==0xFFFFFF || edge==0x000000, "ants drawn on the selection edge: "+Integer.toHexString(edge));
		//移動しても消えない(以前は移動後の座標を選択画像の幅と比較していた)
		PaintTool.mouseDown(15, 15);
		PaintTool.mouseStillDown(45, 25);
		PaintTool.mouseUp(45, 25);
		out = render(frame);
		check((out.getRGB(45, 25)&0x00FFFFFF)==0xFFFFFF, "moved floating selection still drawn: "+Integer.toHexString(out.getRGB(45,25)));
		frame.blendMode = MyPanel.blendMode.Copy;
		tool.end();

		//消しゴムのプレビュー(背景の白が見える)
		EraserTool eraser = new EraserTool();
		frame.tool = eraser;
		frame.bit = 1;
		PaintTool.mouseDown(30, 30);
		PaintTool.mouseStillDown(50, 30);
		out = render(frame);
		check((out.getRGB(40, 30)&0x00FFFFFF)==0xFFFFFF, "eraser preview shows the background: "+Integer.toHexString(out.getRGB(40,30)));
		check(frame.mainImg.getRGB(40, 30)==0xFF808080, "surface untouched until the stroke ends");
		PaintTool.mouseUp(50, 30);
		check((frame.mainImg.getRGB(40, 30)&0xFF000000)==0, "eraser clears the surface at the end");
		out = render(frame);
		check((out.getRGB(40, 30)&0x00FFFFFF)==0xFFFFFF, "erased area shows the background");
	}

	//投げなわ選択→移動→確定と、輪郭のオーバーレイ描画
	static void testLassoSelectionAndOverlay(){
		PCARDFrame frame = newFrame(80, 60);
		for(int y=10; y<20; y++) for(int x=10; x<20; x++) frame.mainImg.setRGB(x, y, 0xFF224466);
		LassoTool tool = new LassoTool();
		frame.tool = tool;
		PaintTool.mouseDown(5, 5);
		PaintTool.mouseStillDown(30, 5);
		PaintTool.mouseStillDown(30, 30);
		PaintTool.mouseStillDown(5, 30);
		PaintTool.mouseUp(5, 30);
		check(tool.isMove(), "lasso must float");
		check(frame.floating!=null && frame.floating.image.getRGB(5, 5)==0xFF224466, "lasso float holds the pixels");
		check(frame.floating.bounds().equals(new Rectangle(10, 10, 10, 10)), "transparent margin is not selected: "+frame.floating.bounds());
		check(!frame.floating.isRectangular(), "lasso selection carries a mask");
		check((frame.mainImg.getRGB(15, 15)&0xFF000000)==0, "lasso cuts the surface");
		check(tool.getSelectedRect().equals(new Rectangle(10, 10, 10, 10)), "lasso bounds: "+tool.getSelectedRect());
		render(frame); //輪郭描画が例外を出さない
		PaintTool.mouseDown(15, 15);
		PaintTool.mouseStillDown(55, 45);
		PaintTool.mouseUp(55, 45);
		check(tool.getMoveRect().equals(new Rectangle(50, 40, 10, 10)), "lasso move rect: "+tool.getMoveRect());
		BufferedImage out = render(frame);
		check((out.getRGB(55, 45)&0x00FFFFFF)==0x224466, "moved lasso selection drawn");
		PaintTool.mouseDown(75, 55);
		check(!tool.isMove() && frame.floating==null, "lasso dropped");
		check(frame.mainImg.getRGB(55, 45)==0xFF224466, "lasso stamped at the new position");
		check(PaintUndo.undo(frame), "undo lasso move");
		check(frame.mainImg.getRGB(15, 15)==0xFF224466 && (frame.mainImg.getRGB(55,45)&0xFF000000)==0, "undo restores lasso move");
	}

	// 投げなわ／スマート選択の浮動画像はサーフェース全体と同じ大きさを持つ。
	// その全体を回転すると、縦横の違うカードでバッファの寸法と回転中心が壊れる。
	static void testIrregularSelectionRotation() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD settings = new PCARD();
		settings.intl = new International("English");
		PCARD.pc = settings;
		PCARDFrame frame = newFrame(40, 30);
		try{
			checkIrregularSelectionRotation(frame, new LassoTool(), "Rotate Left", true);
			checkIrregularSelectionRotation(frame, new LassoTool(), "Rotate Right", false);
			checkIrregularSelectionRotation(frame, new SmartSelectTool(), "Rotate Left", true);
			checkIrregularSelectionRotation(frame, new SmartSelectTool(), "Rotate Right", false);
		}
		finally{
			frame.dispose();
			settings.dispose();
			PCARD.pc = saved;
		}
	}

	private static void checkIrregularSelectionRotation(PCARDFrame frame, toolSelectInterface tool,
		String command, boolean left)
	{
		BufferedImage mask = new BufferedImage(40, 30, BufferedImage.TYPE_INT_ARGB);
		for(int y=12; y<14; y++) for(int x=6; x<10; x++) mask.setRGB(x, y, 0xFF000000);
		frame.mainImg = argb(40, 30, 0);
		frame.mainImg.setRGB(6, 12, 0xFFFF0000);
		frame.mainImg.setRGB(9, 13, 0xFF0000FF);
		frame.tool = tool;
		PaintTool.owner = frame;
		PaintTool.liftMask(mask);
		frame.floating.moveBy(3, -2);

		GMenuPaint.doMenu(command);

		String name = tool.getClass().getSimpleName()+" "+command;
		FloatingSelection f = frame.floating;
		check(f.width()==2 && f.height()==4 && !f.isRectangular(),
			name+" swaps the selection size and keeps the mask");
		check(tool.getSelectedRect().equals(new Rectangle(7, 11, 2, 4)),
			name+" rotates around the selection centre: "+tool.getSelectedRect());
		check(tool.getMoveRect().equals(new Rectangle(10, 9, 2, 4)),
			name+" keeps the moved selection centred: "+tool.getMoveRect());
		//持ち上げ位置(7,11)基準: 左回転なら赤は(7,14)、青は(8,11)へ
		int redX = (left ? 7 : 8)-7;
		int redY = (left ? 14 : 11)-11;
		int blueX = (left ? 8 : 7)-7;
		int blueY = (left ? 11 : 14)-11;
		check(f.image.getRGB(redX, redY)==0xFFFF0000,
			name+" puts the red corner at "+redX+","+redY);
		check(f.image.getRGB(blueX, blueY)==0xFF0000FF,
			name+" puts the blue corner at "+blueX+","+blueY);
		frame.tool.clear();
	}

	//半透明ブラシがプレビューレイヤーを使い、確定時にだけサーフェースへ合成されること
	static void testBrushPreviewLayer(){
		PCARDFrame frame = newFrame(60, 40);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null; //パターン無し
		BrushTool tool = new BrushTool();
		frame.tool = tool;
		PaintTool.alpha = 50;
		try{
			PaintTool.mouseDown(10, 20);
			PaintTool.mouseStillDown(40, 20);
			check(frame.previewVisible, "preview must be visible while stroking");
			check(frame.previewBuf!=null && (frame.previewBuf.getRGB(25,20)&0xFF000000)!=0, "stroke goes to the preview layer");
			check((frame.mainImg.getRGB(25,20)&0xFF000000)==0, "surface untouched until the stroke ends");
			check(frame.floating==null, "other layers untouched");
			PaintTool.mouseUp(40, 20);
			check(!frame.previewVisible, "preview hidden after the stroke");
			int a = frame.mainImg.getRGB(25,20)>>>24;
			check(a>100 && a<160, "stroke composited with 50% alpha: "+a);
		}
		finally{
			PaintTool.alpha = 100;
		}
	}

	//-------------------
	// 任意倍率のZoom(bitはfloat)、ブラシの品質、選択範囲の追加/削除・Feather/Grow/Shrink、
	// PNG/JPEGの読み書き(Sept 2026)
	//-------------------

	//距離変換による形の操作: 広げる/狭めるは円形、ぼかしは縁が0〜255になる
	static void testSelectionMaskMath(){
		BufferedImage m = argb(40, 40, 0);
		for(int y=15; y<25; y++) for(int x=15; x<25; x++) m.setRGB(x, y, 0xFF000000);
		BufferedImage g = SelectionMask.grow(m, 3);
		check((g.getRGB(12, 20)>>>24)!=0 && (g.getRGB(11, 20)>>>24)==0, "grow by 3 reaches 3 pixels out along an axis");
		check((g.getRGB(13, 13)>>>24)!=0 && (g.getRGB(12, 12)>>>24)==0, "grow is circular at the corners");
		BufferedImage sh = SelectionMask.shrink(m, 2);
		check((sh.getRGB(17, 20)>>>24)!=0 && (sh.getRGB(16, 20)>>>24)==0, "shrink by 2 removes 2 pixels at the edge: "+SelectionMask.count(sh));
		check(SelectionMask.count(sh)==6*6, "shrunk square is 6x6: "+SelectionMask.count(sh));
		BufferedImage f = SelectionMask.feather(m, 3);
		int inside = f.getRGB(20, 20)>>>24, edge = f.getRGB(15, 20)>>>24, out = f.getRGB(13, 20)>>>24, far = f.getRGB(10, 20)>>>24;
		check(inside==255, "feather keeps the middle solid: "+inside);
		check(edge>0 && edge<255 && out>0 && out<edge, "feather ramps across the edge: "+edge+" > "+out);
		check(far==0, "feather stops at the radius: "+far);
		//縁に接した選択は縁から削られない
		BufferedImage e = argb(20, 20, 0);
		for(int y=0; y<20; y++) for(int x=0; x<10; x++) e.setRGB(x, y, 0xFF000000);
		BufferedImage es = SelectionMask.shrink(e, 2);
		check((es.getRGB(0, 10)>>>24)!=0 && (es.getRGB(7, 10)>>>24)!=0 && (es.getRGB(8, 10)>>>24)==0, "shrink does not erode from the canvas edge");
		//合成
		BufferedImage o = argb(40, 40, 0);
		for(int y=20; y<30; y++) for(int x=20; x<30; x++) o.setRGB(x, y, 0xFF000000);
		check(SelectionMask.count(SelectionMask.combine(m, o, true))==100+100-25, "union counts the overlap once");
		check(SelectionMask.count(SelectionMask.combine(m, o, false))==75, "subtract removes the overlap");
	}

	//bitがfloatになった: 1.5倍・3倍・0.5倍でも論理→物理→論理が往復し、表示位置は
	//見える範囲に収まる。IconEditorは整数倍のまま。
	static void testFractionalZoom(){
		PCARDFrame frame = newFrame(200, 120);
		frame.tool = new PencilTool();
		PaintTool.setZoom(frame, 3, 100, 60);
		check(frame.bit==3, "zoom 300%");
		check(frame.bitLeft==(int)(100-200/3f/2) && frame.bitTop==(int)(60-120/3f/2), "zoom centres on the point: "+frame.bitLeft+","+frame.bitTop);
		int lx = 120, ly = 70;
		Rectangle ph = PaintTool.toPhysical(new Rectangle(lx, ly, 1, 1));
		check(PaintTool.toLogicalX(ph.x, false)==lx && PaintTool.toLogicalY(ph.y, false)==ly, "logical->physical->logical round trip at 3x");
		check(PaintTool.toLogicalX(ph.x+2, false)==lx, "a physical pixel inside the cell maps to the same logical pixel");
		PaintTool.setZoom(frame, 1.5f, -1, -1);
		check(frame.bit==1.5f, "zoom 150%");
		ph = PaintTool.toPhysical(new Rectangle(lx, ly, 1, 1));
		check(ph.width>=1 && ph.width<=2, "1.5x cell is 1 or 2 pixels wide: "+ph.width);
		check(PaintTool.toLogicalX(ph.x, false)==lx && PaintTool.toLogicalY(ph.y, false)==ly, "round trip at 1.5x");
		check(frame.bitLeft+200/1.5f<=200+0.01f && frame.bitLeft>=0, "view stays inside the picture at 1.5x: "+frame.bitLeft);
		//縮小: 全体が見え、表示位置は0
		PaintTool.setZoom(frame, 0.5f, -1, -1);
		check(frame.bit==0.5f && frame.bitLeft==0 && frame.bitTop==0, "zoom out shows the whole picture from the origin");
		check(PaintTool.toPhysical(new Rectangle(0, 0, 200, 120)).equals(new Rectangle(0, 0, 100, 60)), "zoom out halves the picture");
		check(PaintTool.toLogicalX(50, false)==100, "zoom out maps physical 50 to logical 100");
		//Zoom In/Outの刻み
		check(PaintTool.nextZoom(1, 1)==1.5f && PaintTool.nextZoom(1.5f, 1)==2 && PaintTool.nextZoom(1, -1)==0.75f, "zoom steps");
		check(PaintTool.nextZoom(32, 1)==32 && PaintTool.nextZoom(0.25f, -1)==0.25f, "zoom steps clamp");
		//倍率が1以外の間はカードの部品を描かない判定(bit!=1)、FatBitsチェックは>1
		PaintTool.setZoom(frame, 8, 5, 5);
		check(frame.bit==8 && frame.bitLeft==0 && frame.bitTop==0, "FatBits near the corner clamps to the origin");
		//描画: 論理画素が倍率どおりの大きさで、表示位置ぶんずれて出る(グリッドは論理画素の境界)
		PCARDFrame.useGrid = false;
		frame.mainImg.setRGB(10, 10, 0xFFAA0000);
		frame.bitLeft = 8; frame.bitTop = 9;
		BufferedImage shown = render(frame);
		check(shown.getRGB(16, 8)==0xFFAA0000 && shown.getRGB(23, 15)==0xFFAA0000, "pixel (10,10) at 8x from (8,9) fills 16..23 x 8..15");
		check((shown.getRGB(15, 8)&0xFFFFFF)!=0xAA0000 && (shown.getRGB(24, 8)&0xFFFFFF)!=0xAA0000, "and no wider");
		PaintTool.setZoom(frame, 1.5f, 0, 0);
		frame.bitLeft = 0; frame.bitTop = 0;
		shown = render(frame);
		check(shown.getRGB(15, 15)==0xFFAA0000 && (shown.getRGB(13, 15)&0xFFFFFF)!=0xAA0000 && (shown.getRGB(17, 15)&0xFFFFFF)!=0xAA0000, "pixel (10,10) at 1.5x lands at 15..16");
		PCARDFrame.useGrid = true;
		PaintTool.setZoom(frame, 8, 5, 5);
		render(frame);
		PaintTool.leaveFatBits(frame);
		check(frame.bit==1 && frame.bitLeft==0, "leaving FatBits");
		//マス目の丸め(矩形選択)は倍率がfloatでも半マスで切り替わる
		frame.bit = 4; frame.bitLeft = 10; frame.bitTop = 0;
		check(PaintTool.toLogicalX(1, true)==10 && PaintTool.toLogicalX(2, true)==11 && PaintTool.toLogicalX(3, false)==10, "grid snapping at 4x");
		PaintTool.leaveFatBits(frame);
	}

	//ブラシ: 硬さ100/不透明度100/間隔10%の既定では、以前と同じ黒い連続した線になる。
	//不透明度は丸が重なっても一様、硬さを下げると縁が薄くなり、手ぶれ補正は
	//放したときに終点まで描き切る。
	static void testBrushQuality(){
		PCARDFrame frame = newFrame(120, 60);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		BrushTool tool = new BrushTool();
		frame.tool = tool;
		int size = PaintTool.brushSize, hard = PaintTool.brushHardness, op = PaintTool.brushOpacity, sp = PaintTool.brushSpacing, st = PaintTool.brushStabilization;
		boolean aa = PaintTool.antialias;
		try{
			PaintTool.brushSize = 8; PaintTool.brushHardness = 100; PaintTool.brushOpacity = 100; PaintTool.brushSpacing = 10; PaintTool.brushStabilization = 0;
			PaintTool.antialias = false;
			PaintTool.mouseDown(10, 30);
			PaintTool.mouseStillDown(60, 30);
			PaintTool.mouseUp(100, 30);
			for(int x=10; x<=100; x+=5) check(frame.mainImg.getRGB(x, 30)==0xFF000000, "hard brush paints a continuous black line at "+x);
			check(frame.mainImg.getRGB(50, 27)==0xFF000000 && frame.mainImg.getRGB(50, 33)==0xFF000000, "brush of size 8 is 8 pixels tall");
			check((frame.mainImg.getRGB(50, 25)&0xFF000000)==0 && (frame.mainImg.getRGB(50, 35)&0xFF000000)==0, "and no taller");
			check((frame.mainImg.getRGB(5, 30)&0xFF000000)==0 && (frame.mainImg.getRGB(105, 30)&0xFF000000)==0, "round caps stay within the radius");
			//不透明度50%: 重なっても一様
			PaintTool.clearImage(frame.mainImg);
			PaintTool.brushOpacity = 50;
			PaintTool.mouseDown(10, 30);
			PaintTool.mouseStillDown(60, 30);
			PaintTool.mouseStillDown(10, 30); //戻る(同じ場所を2度通る)
			PaintTool.mouseUp(10, 30);
			int a1 = frame.mainImg.getRGB(30, 30)>>>24, a2 = frame.mainImg.getRGB(55, 30)>>>24;
			check(a1>=120 && a1<=135 && a1==a2, "opacity 50% is uniform along the stroke even where it overlaps: "+a1+" "+a2);
			//硬さ0%: 中心は濃く縁は薄い
			PaintTool.clearImage(frame.mainImg);
			PaintTool.brushOpacity = 100; PaintTool.brushHardness = 0; PaintTool.brushSize = 16;
			PaintTool.mouseDown(60, 30);
			PaintTool.mouseUp(60, 30);
			int centre = frame.mainImg.getRGB(60, 30)>>>24, rim = frame.mainImg.getRGB(60, 24)>>>24, edge = frame.mainImg.getRGB(60, 22)>>>24;
			//直径16の丸は中心が画素の境目に来るので、中心の画素も少しだけ薄い
			check(centre>=225 && rim>0 && rim<centre && edge<rim, "soft brush fades from the centre: "+centre+" > "+rim+" > "+edge);
			//間隔200%: 丸が離れて置かれる
			PaintTool.clearImage(frame.mainImg);
			PaintTool.brushHardness = 100; PaintTool.brushSize = 4; PaintTool.brushSpacing = 200;
			PaintTool.mouseDown(10, 30);
			PaintTool.mouseStillDown(50, 30);
			PaintTool.mouseUp(50, 30);
			int painted = 0, gaps = 0;
			for(int x=10; x<=50; x++){ if((frame.mainImg.getRGB(x, 30)&0xFF000000)!=0) painted++; else gaps++; }
			check(painted>0 && gaps>0, "spacing 200% leaves gaps between the dabs: "+painted+"/"+gaps);
			//手ぶれ補正: ドラッグ中は遅れるが、放すと終点まで描かれる
			PaintTool.clearImage(frame.mainImg);
			PaintTool.brushSpacing = 10; PaintTool.brushStabilization = 90; PaintTool.brushSize = 4;
			PaintTool.mouseDown(10, 30);
			PaintTool.mouseStillDown(100, 30);
			check((frame.previewBuf.getRGB(90, 30)&0xFF000000)==0, "stabilised stroke lags behind the pointer");
			PaintTool.mouseUp(100, 30);
			check(frame.mainImg.getRGB(100, 30)==0xFF000000 && frame.mainImg.getRGB(50, 30)==0xFF000000, "stroke reaches the end point on release");
		}
		finally{
			PaintTool.brushSize = size; PaintTool.brushHardness = hard; PaintTool.brushOpacity = op; PaintTool.brushSpacing = sp; PaintTool.brushStabilization = st;
			PaintTool.antialias = aa;
		}
	}

	//ペンタブレットの筆圧(TabletInput)。ネイティブ部が記録したペンの点を、マウスイベントの画面座標に
	//一番近い最近の点と照合して、そのイベントの筆圧にする。ブラシは筆圧で太さ(と、指定すれば濃さ)が
	//変わり、ペンの消しゴム側は鉛筆でもブラシでも消す。ペンの点が無いイベント(マウス)は等倍。
	static void testTabletPressure(){
		PCARDFrame frame = newFrame(120, 60);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		BrushTool brush = new BrushTool();
		frame.tool = brush;
		int size = PaintTool.brushSize, hard = PaintTool.brushHardness, op = PaintTool.brushOpacity, sp = PaintTool.brushSpacing, st = PaintTool.brushStabilization;
		boolean aa = PaintTool.antialias, pSize = PaintTool.pressureSize, pOpacity = PaintTool.pressureOpacity, avail = TabletInput.available;
		javax.swing.JPanel source = new javax.swing.JPanel();
		try{
			TabletInput.reset();
			TabletInput.available = true;
			PaintTool.brushSize = 20; PaintTool.brushHardness = 100; PaintTool.brushOpacity = 100; PaintTool.brushSpacing = 10; PaintTool.brushStabilization = 0;
			PaintTool.antialias = false; PaintTool.pressureSize = true; PaintTool.pressureOpacity = false;

			//照合: 近い点の筆圧、同じ位置なら新しい点、遠ければマウス(NaN)
			TabletInput.record(500, 400, 0.2f, false, true);
			TabletInput.record(530, 400, 0.8f, false, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 530, 400));
			check(TabletInput.pressure()==0.8f, "pressure of the nearest pen point: "+TabletInput.pressure());
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 501, 401));
			check(TabletInput.pressure()==0.2f, "an older point that is nearer wins: "+TabletInput.pressure());
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 700, 100));
			check(Float.isNaN(TabletInput.pressure()), "no pen point there: a mouse, no pressure");
			TabletInput.record(700, 100, 0f, false, false);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 700, 100));
			check(Float.isNaN(TabletInput.pressure()), "a hovering pen (no contact) has no pressure");
			TabletInput.record(700, 100, 0.6f, true, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_PRESSED, 700, 100));
			check(TabletInput.pressure()==0.6f && TabletInput.eraser(), "the eraser end is reported");
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_RELEASED, 700, 100));
			check(TabletInput.pressure()==0.6f, "the release keeps the stroke's last pressure");
			TabletInput.endStroke();
			check(Float.isNaN(TabletInput.pressure()) && !TabletInput.eraser(), "mouseUp ends the pen state");

			//太さ: 軽く押して始め、強く押して終わる線は、始めが細く終わりが太い
			TabletInput.reset();
			TabletInput.record(10, 30, 0.1f, false, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_PRESSED, 10, 30));
			PaintTool.mouseDown(10, 30);
			TabletInput.record(100, 30, 1f, false, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 100, 30));
			PaintTool.mouseStillDown(100, 30);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_RELEASED, 100, 30));
			PaintTool.mouseUp(100, 30);
			int thin = columnHeight(frame.mainImg, 14), thick = columnHeight(frame.mainImg, 96);
			check(thin>=2 && thin<=8, "light pressure draws a thin line: "+thin);
			check(thick>=17 && thick<=21, "full pressure draws the brush size: "+thick);
			check(columnHeight(frame.mainImg, 55)>thin && columnHeight(frame.mainImg, 55)<thick, "the width changes smoothly in between");

			//マウスなら等倍
			PaintTool.clearImage(frame.mainImg);
			TabletInput.reset();
			PaintTool.mouseDown(10, 30);
			PaintTool.mouseStillDown(100, 30);
			PaintTool.mouseUp(100, 30);
			check(columnHeight(frame.mainImg, 14)>=19 && columnHeight(frame.mainImg, 96)>=19, "a mouse stroke keeps the full size");

			//濃さ: 筆圧0.5なら半分の不透明度(太さには効かせない)
			PaintTool.clearImage(frame.mainImg);
			PaintTool.pressureSize = false; PaintTool.pressureOpacity = true;
			TabletInput.record(10, 30, 0.5f, false, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_PRESSED, 10, 30));
			PaintTool.mouseDown(10, 30);
			TabletInput.record(100, 30, 0.5f, false, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 100, 30));
			PaintTool.mouseStillDown(100, 30);
			PaintTool.mouseUp(100, 30);
			int a = frame.mainImg.getRGB(55, 30)>>>24;
			check(a>=120 && a<=135, "pressure 0.5 paints at half opacity: "+a);
			check(columnHeight(frame.mainImg, 55)>=19, "and keeps the size when only opacity follows pressure");

			//ペンの消しゴム側: ブラシは描いた範囲を消し、鉛筆は消しゴムになる
			PaintTool.pressureSize = true; PaintTool.pressureOpacity = false;
			PaintTool.clearImage(frame.mainImg);
			java.awt.Graphics2D g = frame.mainImg.createGraphics();
			g.setColor(Color.BLACK); g.fillRect(0, 0, 120, 60); g.dispose();
			TabletInput.reset();
			TabletInput.record(10, 30, 1f, true, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_PRESSED, 10, 30));
			PaintTool.mouseDown(10, 30);
			TabletInput.record(60, 30, 1f, true, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 60, 30));
			PaintTool.mouseStillDown(60, 30);
			PaintTool.mouseUp(60, 30);
			check((frame.mainImg.getRGB(35, 30)>>>24)==0, "the eraser end of the pen erases with the brush");
			check(frame.mainImg.getRGB(35, 5)==0xFF000000, "only under the stroke");
			frame.tool = new PencilTool();
			TabletInput.reset();
			TabletInput.record(80, 30, 1f, true, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_PRESSED, 80, 30));
			PaintTool.mouseDown(80, 30);
			TabletInput.record(110, 30, 1f, true, true);
			TabletInput.update(penEvent(source, MouseEvent.MOUSE_DRAGGED, 110, 30));
			PaintTool.mouseStillDown(110, 30);
			PaintTool.mouseUp(110, 30);
			check(frame.mainImg.getRGB(95, 30)!=0xFF000000, "the eraser end turns the pencil into the eraser");
			check(frame.tool instanceof PencilTool, "and the pencil stays the chosen tool");
			//次のマウスのストロークはふつうの鉛筆
			PaintTool.mouseDown(95, 30);
			PaintTool.mouseUp(95, 30);
			check(frame.mainImg.getRGB(95, 30)!=0xFFFFFFFF && (frame.mainImg.getRGB(95, 30)>>>24)!=0, "after it the pencil draws again");
		}
		finally{
			PaintTool.brushSize = size; PaintTool.brushHardness = hard; PaintTool.brushOpacity = op; PaintTool.brushSpacing = sp; PaintTool.brushStabilization = st;
			PaintTool.antialias = aa; PaintTool.pressureSize = pSize; PaintTool.pressureOpacity = pOpacity;
			TabletInput.reset();
			TabletInput.available = avail;
		}
	}

	//名前がnameのチェックボックス(無ければnull)
	private static javax.swing.JCheckBox findCheck(java.awt.Container c, String name){
		for(Component k : c.getComponents()){
			if(k instanceof javax.swing.JCheckBox && name.equals(k.getName())) return (javax.swing.JCheckBox)k;
			if(k instanceof java.awt.Container){
				javax.swing.JCheckBox r = findCheck((java.awt.Container)k, name);
				if(r!=null) return r;
			}
		}
		return null;
	}

	//画面座標(sx,sy)のマウスイベント(筆圧の照合用)
	private static MouseEvent penEvent(Component source, int id, int sx, int sy){
		return new MouseEvent(source, id, System.currentTimeMillis(), 0, 0, 0, sx, sy, 1, false, MouseEvent.BUTTON1);
	}

	//列xの不透明な画素の数
	private static int columnHeight(BufferedImage img, int x){
		int n = 0;
		for(int y=0; y<img.getHeight(); y++) if((img.getRGB(x, y)>>>24)!=0) n++;
		return n;
	}

	//set the brush to 1〜32: HyperCardのブラシ形(HC J-2.3で1点ずつ置いて測った形)で描く。
	//Hyper書道はマウスを止めている間に番号を下げて(5〜8の丸で5が最大)筆を太らせる。
	static void testClassicBrushShapes() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame);
		frame.mainPane.setBounds(0, 0, 120, 60);
		frame.mainImg = new BufferedImage(120, 60, BufferedImage.TYPE_INT_ARGB);
		frame.bgImg = argb(120, 60, 0xFFFFFFFF);
		frame.fore = new CPButton(Color.BLACK, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		frame.pat = null;
		frame.tool = new BrushTool();
		PaintTool.owner = frame;
		int size = PaintTool.brushSize, classic = PaintTool.classicBrush;
		boolean aa = PaintTool.antialias;
		try{
			PaintTool.antialias = false;
			TUtil.SetProperty(null, "brush", "5");
			check(PaintTool.classicBrush==5, "set the brush to 5 picks HyperCard's brush 5");
			PaintTool.mouseDown(30, 30); PaintTool.mouseUp(30, 30);
			//丸5は16x16: 一番上の行は x-3〜x+2、中ほどの行は x-8〜x+7
			check(frame.mainImg.getRGB(27, 22)==0xFF000000 && frame.mainImg.getRGB(32, 22)==0xFF000000, "brush 5 top row spans 6 pixels");
			check((frame.mainImg.getRGB(26, 22)>>>24)==0 && (frame.mainImg.getRGB(33, 22)>>>24)==0, "brush 5 top row corners are empty");
			check(frame.mainImg.getRGB(22, 30)==0xFF000000 && frame.mainImg.getRGB(37, 30)==0xFF000000, "brush 5 is 16 pixels wide");
			check((frame.mainImg.getRGB(21, 30)>>>24)==0 && (frame.mainImg.getRGB(38, 30)>>>24)==0, "and no wider");
			PaintTool.clearImage(frame.mainImg);
			TUtil.SetProperty(null, "brush", "8");
			PaintTool.mouseDown(30, 30); PaintTool.mouseUp(30, 30);
			int ink = 0;
			for(int y=20; y<40; y++) for(int x=20; x<40; x++) if((frame.mainImg.getRGB(x, y)>>>24)!=0) ink++;
			check(ink==12 && (frame.mainImg.getRGB(28, 28)>>>24)==0 && frame.mainImg.getRGB(29, 28)==0xFF000000, "brush 8 is the 4x4 round dot: "+ink);
			//横線21(16x2)を8ピクセル動かすと24x2の帯
			PaintTool.clearImage(frame.mainImg);
			TUtil.SetProperty(null, "brush", "21");
			PaintTool.mouseDown(30, 30);
			for(int x=31; x<=38; x++) PaintTool.mouseStillDown(x, 30);
			PaintTool.mouseUp(38, 30);
			check(frame.mainImg.getRGB(22, 30)==0xFF000000 && frame.mainImg.getRGB(45, 31)==0xFF000000, "brush 21 dragged 8 pixels is a 24x2 bar");
			check((frame.mainImg.getRGB(21, 30)>>>24)==0 && (frame.mainImg.getRGB(46, 30)>>>24)==0 && (frame.mainImg.getRGB(30, 29)>>>24)==0 && (frame.mainImg.getRGB(30, 32)>>>24)==0, "and nothing outside it");
			//斜線9: 右上がり
			PaintTool.clearImage(frame.mainImg);
			TUtil.SetProperty(null, "brush", "9");
			PaintTool.mouseDown(30, 30); PaintTool.mouseUp(30, 30);
			check(frame.mainImg.getRGB(37, 23)==0xFF000000 && frame.mainImg.getRGB(22, 37)==0xFF000000 && (frame.mainImg.getRGB(22, 23)>>>24)==0, "brush 9 rises to the right");
			//大きさを選ぶ(set the brushSize)と丸ブラシに戻る
			TUtil.SetProperty(null, "brushSize", "4");
			check(PaintTool.classicBrush==0, "set the brushSize goes back to the round brush");
		}
		finally{
			PaintTool.brushSize = size; PaintTool.classicBrush = classic;
			PaintTool.antialias = aa;
			PCARD.pc = saved;
		}
	}

	//選択範囲の外でShift+ドラッグ=追加、Option+ドラッグ=削除(矩形・投げなわ・スマート選択共通)。
	//動かしていない選択なら履歴に何も残らず、合成した形で持ち上げ直される。
	static void testSelectionAddSubtract(){
		PCARDFrame frame = newFrame(100, 60);
		for(int y=0; y<60; y++) for(int x=0; x<100; x++) frame.mainImg.setRGB(x, y, 0xFF336699);
		SelectTool tool = new SelectTool();
		frame.tool = tool;
		PaintUndo.reset(frame);
		PaintTool.mouseDown(10, 10); PaintTool.mouseStillDown(30, 30); PaintTool.mouseUp(30, 30);
		check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(10,10,20,20)), "first rectangle");
		//Shift: 別の矩形を足す(離れているのでマスク付きの1つの選択になる)
		GUI.key[11] = 2;
		try{ PaintTool.mouseDown(50, 10); PaintTool.mouseStillDown(70, 30); PaintTool.mouseUp(70, 30); }
		finally{ GUI.key[11] = 0; }
		check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(10,10,60,20)), "shift adds the second rectangle: "+frame.floating.bounds());
		check(frame.floating.contains(15,15) && frame.floating.contains(60,15) && !frame.floating.contains(40,15), "union has a gap between the rectangles");
		check((frame.mainImg.getRGB(15,15)&0xFF000000)==0 && frame.mainImg.getRGB(40,15)==0xFF336699, "both rectangles are lifted, the gap stays");
		check(frame.paintHistory.size()==0, "adding to an untouched selection leaves no history: "+frame.paintHistory.size());
		//Option: 真ん中を除く
		GUI.key[12] = 2;
		try{ PaintTool.mouseDown(20, 5); PaintTool.mouseStillDown(60, 35); PaintTool.mouseUp(60, 35); }
		finally{ GUI.key[12] = 0; }
		check(frame.floating!=null && frame.floating.contains(15,15) && frame.floating.contains(65,15) && !frame.floating.contains(25,15), "option subtracts the middle");
		check(frame.mainImg.getRGB(25,15)==0xFF336699, "subtracted pixels are back on the surface");
		//移動してから足すと、今の位置で確定してから合成される
		PaintTool.mouseDown(15, 15); PaintTool.mouseStillDown(15, 25); PaintTool.mouseUp(15, 25);
		GUI.key[11] = 2;
		try{ PaintTool.mouseDown(80, 40); PaintTool.mouseStillDown(90, 50); PaintTool.mouseUp(90, 50); }
		finally{ GUI.key[11] = 0; }
		check(frame.floating!=null && frame.floating.contains(15,25) && frame.floating.contains(85,45), "adding after a move keeps the moved pixels selected at the new place");
		check(frame.paintHistory.size()==1, "the move became one history step: "+frame.paintHistory.size());
		//投げなわとスマート選択も同じ入口を通る
		frame.tool.end();
		frame.tool = new LassoTool();
		PaintTool.mouseDown(5, 5); PaintTool.mouseStillDown(30, 5); PaintTool.mouseStillDown(30, 30); PaintTool.mouseStillDown(5, 30); PaintTool.mouseUp(5, 30);
		check(frame.floating!=null, "lasso selection");
		GUI.key[12] = 2;
		try{ PaintTool.mouseDown(0, 0); PaintTool.mouseStillDown(20, 0); PaintTool.mouseStillDown(20, 20); PaintTool.mouseStillDown(0, 20); PaintTool.mouseUp(0, 20); }
		finally{ GUI.key[12] = 0; }
		check(frame.floating!=null && !frame.floating.contains(10,10) && frame.floating.contains(25,25), "lasso subtracts the polygon");
		frame.tool.end();
		frame.tool = new SmartSelectTool();
		for(int y=40; y<50; y++) for(int x=40; x<50; x++) frame.mainImg.setRGB(x, y, 0xFFFF0000);
		PaintTool.mouseDown(45, 45); PaintTool.mouseUp(45, 45);
		check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(40,40,10,10)), "wand picks the red square: "+frame.floating.bounds());
		GUI.key[11] = 2;
		try{ PaintTool.mouseDown(5, 55); PaintTool.mouseUp(5, 55); }
		finally{ GUI.key[11] = 0; }
		check(frame.floating!=null && frame.floating.contains(45,45) && frame.floating.contains(5,55), "shift-click with the wand adds the blue area");
		frame.tool.end();
	}

	//Feather/Grow/Shrink: 動かしていない選択の形を変えて持ち上げ直す。ぼかした縁は
	//絵とサーフェースに被覆率で分かれ、そのまま確定すると元の絵に戻る。
	static void testSelectionReshape(){
		PCARDFrame frame = newFrame(80, 60);
		for(int y=0; y<60; y++) for(int x=0; x<80; x++) frame.mainImg.setRGB(x, y, 0xFF804020);
		frame.tool = new SelectTool();
		PaintUndo.reset(frame);
		PaintTool.mouseDown(20, 20); PaintTool.mouseStillDown(40, 40); PaintTool.mouseUp(40, 40);
		PaintTool.growSelection(3);
		check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(17,17,26,26)), "grow by 3: "+frame.floating.bounds());
		check(!frame.floating.isRectangular() && !frame.floating.contains(17,17) && frame.floating.contains(17,30), "grown corners are round");
		PaintTool.shrinkSelection(3);
		check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(20,20,20,20)), "shrink by 3 undoes the grow: "+frame.floating.bounds());
		check(frame.mainImg.getRGB(17,30)==0xFF804020 && (frame.mainImg.getRGB(30,30)&0xFF000000)==0, "shrunk pixels return to the surface");
		PaintTool.featherSelection(4);
		check(frame.floating!=null && frame.floating.soft, "feather makes a soft selection");
		int lifted = frame.floating.image.getRGB(20-frame.floating.x, 30-frame.floating.y)>>>24;
		int left = frame.mainImg.getRGB(20, 30)>>>24;
		check(lifted>0 && lifted<255 && left>0 && left<255 && lifted+left>=254 && lifted+left<=256, "feathered edge is split between the selection and the surface: "+lifted+"+"+left);
		check(frame.floating.image.getRGB(30-frame.floating.x, 30-frame.floating.y)==0xFF804020, "the middle stays solid");
		check(frame.paintHistory.size()==0, "reshaping an untouched selection leaves no history: "+frame.paintHistory.size());
		//そのまま確定: 元の絵
		PaintTool.commitFloating();
		for(int x=15; x<=45; x+=5) check(frame.mainImg.getRGB(x, 30)==0xFF804020, "committing a feathered selection in place restores the picture at "+x+": "+Integer.toHexString(frame.mainImg.getRGB(x,30)));
		//動かして確定: 縁が薄い
		PaintTool.mouseDown(20, 20); PaintTool.mouseStillDown(40, 40); PaintTool.mouseUp(40, 40);
		PaintTool.featherSelection(4);
		PaintTool.mouseDown(30, 30); PaintTool.mouseStillDown(60, 30); PaintTool.mouseUp(60, 30);
		//透明な場所へ確定すると縁が半透明
		PaintTool.clearImage(frame.mainImg, new Rectangle(45, 0, 35, 60));
		PaintTool.commitFloating();
		int edgeA = frame.mainImg.getRGB(50, 30)>>>24, midA = frame.mainImg.getRGB(60, 30)>>>24;
		check(edgeA>0 && edgeA<255 && midA==255, "a moved feathered selection has a soft edge: "+edgeA+" / "+midA);
		check(PaintUndo.undo(frame) && frame.mainImg.getRGB(30,30)==0xFF804020, "undo restores");
	}

	//PNG/JPEG: 書き出した絵が読み戻せる。JPEGは白の上に合成される。
	static void testPaintFileRoundTrip() throws Exception {
		PCARDFrame frame = newFrame(40, 30);
		for(int y=5; y<15; y++) for(int x=5; x<15; x++) frame.mainImg.setRGB(x, y, 0xFF102030);
		java.io.File dir = java.nio.file.Files.createTempDirectory("hzpaint").toFile();
		try{
			java.io.File png = PaintFile.write(PaintFile.exportImage(frame), new java.io.File(dir, "a.png"));
			BufferedImage back = PaintFile.read(png);
			check(back!=null && back.getRGB(10,10)==0xFF102030 && (back.getRGB(30,20)&0xFF000000)==0, "PNG keeps colour and transparency");
			java.io.File jpg = PaintFile.write(PaintFile.exportImage(frame), new java.io.File(dir, "a.jpg"));
			back = PaintFile.read(jpg);
			check(back!=null && (back.getRGB(30,20)&0xFFFFFF)==0xFFFFFF, "JPEG flattens transparency onto white");
			java.io.File noExt = PaintFile.write(PaintFile.exportImage(frame), new java.io.File(dir, "b"));
			check(noExt.getName().equals("b.png"), "a missing extension becomes .png: "+noExt.getName());
			//浮いている選択範囲も書き出しに含まれる
			frame.tool = new SelectTool();
			PaintTool.liftRect(new Rectangle(5,5,10,10));
			frame.floating.moveBy(20, 10);
			BufferedImage ex = PaintFile.exportImage(frame);
			check(ex.getRGB(30,20)==0xFF102030 && (ex.getRGB(10,10)&0xFF000000)==0, "export includes the floating selection at its position");
			PaintTool.discardFloating();
			//読み込みは浮動選択として置かれる
			PaintTool.pasteAsSelection(PaintFile.read(png));
			check(frame.floating!=null && frame.floating.bounds().equals(new Rectangle(0,0,40,30)), "imported picture floats at the origin");
			PaintTool.discardFloating();
		}
		finally{
			for(java.io.File f : dir.listFiles()) f.delete();
			dir.delete();
		}
	}

	//AppleWorksのTint(前景色へ寄せる)とBlend(隣とならす)。選択範囲があればそこだけ、
	//無ければサーフェース全体。どちらも繰り返すほど効く。
	//白黒フィルターはアルファを明るさに含める: 黒×アルファの階調だけの絵(アンチエイリアス
	//されたアイコン)はRGBだけ見ると全画素が黒で何も変わらなかった
	static void testBinarizationUsesAlpha() throws Exception {
		BufferedImage img = new BufferedImage(4, 1, BufferedImage.TYPE_INT_ARGB);
		img.setRGB(0, 0, 0xFF000000);  // 不透明な黒
		img.setRGB(1, 0, 0xC0000000);  // 濃い半透明の黒 → 黒
		img.setRGB(2, 0, 0x30000000);  // 薄い半透明の黒 → 透明
		img.setRGB(3, 0, 0xFFFFFFFF);  // 不透明な白 → 白のまま
		for(int mode=-1; mode<=1; mode++){
			BufferedImage out = PaintFilter.BinarizationDither(img, mode);
			if(mode==-1){
				check(out.getRGB(0,0)==0xFF000000 && out.getRGB(1,0)==0xFF000000, "binarization: dark alpha becomes opaque black");
				check(out.getRGB(2,0)==0, "binarization: light alpha becomes transparent");
				check(out.getRGB(3,0)==0xFFFFFFFF, "binarization: opaque white stays opaque white");
			}
			for(int x=0; x<4; x++){
				int c = out.getRGB(x,0);
				check(c==0xFF000000 || c==0xFFFFFFFF || c==0, "binarization mode "+mode+" yields only black/white/transparent, got "+Integer.toHexString(c));
			}
		}
	}

	static void testTintAndBlend() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD pc = new PCARD();
		PCARD.pc = pc;
		pc.intl = new International("English");
		PCARDFrame frame = newFrame(40, 30);
		frame.fore = new CPButton(Color.RED, 0, 0, false);
		frame.back = new CPButton(Color.WHITE, 0, 1, false);
		try{
			//Tint: 白い画素が赤へ25%寄る。透明な画素はそのまま
			int tinted = PaintTool.tintPixel(0xFFFFFFFF, Color.RED);
			check(tinted==0xFFFFC0C0, "tint moves white a quarter of the way to red: "+Integer.toHexString(tinted));
			check(PaintTool.tintPixel(0, Color.RED)==0, "tint leaves transparent pixels alone");
			check(PaintTool.tintPixel(0xFF000000, new Color(255,0,0,0))==0xFF000000, "a fully transparent colour tints nothing");

			frame.mainImg = argb(40, 30, 0xFFFFFFFF);
			frame.tool = new SelectTool();
			PaintTool.liftRect(new Rectangle(5, 5, 10, 10));
			GMenuPaint.doMenu("Tint");
			check(frame.floating.image.getRGB(2, 2)==0xFFFFC0C0, "Tint on a selection tints the lifted pixels");
			check(frame.mainImg.getRGB(30, 20)==0xFFFFFFFF, "Tint on a selection leaves the rest of the surface");
			GMenuPaint.doMenu("Tint");
			int twice = frame.floating.image.getRGB(2, 2);
			check(((twice>>8)&0xFF)<0xC0, "a second Tint moves further: "+Integer.toHexString(twice));
			check(PaintUndo.undo(frame) && frame.floating.image.getRGB(2, 2)==0xFFFFC0C0, "Tint is one undo step");
			PaintTool.discardFloating();

			frame.mainImg = argb(40, 30, 0xFFFFFFFF);
			GMenuPaint.doMenu("Tint");
			check(frame.mainImg.getRGB(30, 20)==0xFFFFC0C0, "Tint without a selection tints the whole surface");
			check(PaintUndo.undo(frame) && frame.mainImg.getRGB(30, 20)==0xFFFFFFFF, "whole-surface Tint is undoable");

			//Blend: 黒い1ドットが隣へにじむ
			frame.mainImg = argb(40, 30, 0xFFFFFFFF);
			frame.mainImg.setRGB(20, 15, 0xFF000000);
			GMenuPaint.doMenu("Blend");
			int centre = frame.mainImg.getRGB(20, 15)&0xFF, side = frame.mainImg.getRGB(21, 15)&0xFF, far = frame.mainImg.getRGB(25, 15)&0xFF;
			check(centre>0 && centre<255 && side>0 && side<255 && far==255, "Blend averages a pixel with its neighbours: "+centre+" "+side+" "+far);
			check(PaintUndo.undo(frame) && frame.mainImg.getRGB(21, 15)==0xFFFFFFFF, "Blend is undoable");
			frame.tool = new SelectTool();
			PaintTool.liftRect(new Rectangle(15, 10, 10, 10));
			GMenuPaint.doMenu("Blend");
			check((frame.floating.image.getRGB(6, 5)&0xFF)<255, "Blend on a selection softens inside it");
			PaintTool.discardFloating();
		}finally{
			frame.dispose();
			PCARD.pc = saved;
		}
	}

	//テクスチャ塗り(塗りの種類3): 内蔵テクスチャは端がつながる128×128、図形の塗りは
	//キャンバスに揃えて敷き詰める。the fillTexture / the gradient = texture。
	static void testTextureFill() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD pc = new PCARD();
		PCARD.pc = pc;
		pc.intl = new International("English");
		PCARDFrame frame = newFrame(64, 64);
		frame.fore = new CPButton(Color.RED, 0, 0, false);
		frame.back = new CPButton(Color.BLUE, 0, 1, false);
		frame.pat = null;
		frame.grad = new GradButton(Color.BLACK, Color.WHITE, 0, 0);
		pc.grad = frame.grad;
		float savedLine = PaintTool.lineSize;
		boolean savedAA = PaintTool.antialias;
		String savedName = PaintTexture.currentName;
		BufferedImage savedTex = PaintTexture.current, savedCustom = PaintTexture.custom;
		try{
			PaintTool.lineSize = 1;
			PaintTool.antialias = false;
			for(String name : PaintTexture.BUILT_IN){
				BufferedImage t = PaintTexture.named(name);
				check(t!=null && t.getWidth()==PaintTexture.TILE && t.getHeight()==PaintTexture.TILE, name+" is a tile");
				boolean varied = false;
				int first = t.getRGB(0, 0);
				for(int i=1; i<PaintTexture.TILE && !varied; i+=7) varied = t.getRGB(i, i)!=first;
				check(varied, name+" is not flat");
			}
			check(PaintTexture.named("wood")==PaintTexture.named("Wood"), "built-in names are case-insensitive and cached");
			check(!PaintTexture.select("no such texture"), "unknown texture names are refused");

			//塗りの種類をテクスチャに: 未選択なら最初の内蔵テクスチャになる
			PaintTexture.select("none");
			frame.grad.setKind(3);
			check(frame.grad.kind()==3 && frame.grad.use && frame.grad.texture && PaintTexture.current!=null, "kind 3 selects a texture");
			check(PaintTexture.currentName.equals("Wood"), "the first built-in texture is picked by default: "+PaintTexture.currentName);

			//塗った図形はキャンバス座標でテクスチャに揃う
			PaintTexture.select("Brick");
			frame.fill = true;
			frame.tool = new RectTool();
			frame.tool.mouseDown(10, 10);
			frame.tool.mouseStillDown(50, 50);
			frame.tool.mouseUp(50, 50);
			BufferedImage brick = PaintTexture.named("Brick");
			check(frame.mainImg.getRGB(30, 30)==brick.getRGB(30, 30) && frame.mainImg.getRGB(12, 40)==brick.getRGB(12, 40), "texture fill is aligned to the canvas");
			check((frame.mainImg.getRGB(5, 5)>>>24)==0, "outside the shape stays clear");
			check(PaintUndo.undo(frame), "texture rect is undoable");

			//バケツもテクスチャで塗る
			frame.mainImg = argb(64, 64, 0);
			frame.tool = new PaintBucketTool();
			frame.tool.mouseDown(3, 3);
			frame.tool.mouseUp(3, 3);
			check(frame.mainImg.getRGB(40, 20)==brick.getRGB(40, 20), "bucket fills with the texture");
			PaintUndo.undo(frame);

			//選択範囲のFillは選択範囲の位置に揃う
			frame.mainImg = argb(64, 64, 0xFFFFFFFF);
			frame.tool = new SelectTool();
			PaintTool.liftRect(new Rectangle(20, 20, 16, 16));
			GMenuPaint.doMenu("Fill");
			check(frame.floating.image.getRGB(0, 0)==brick.getRGB(20, 20), "selection Fill tiles the texture from the selection's canvas position");
			PaintTool.discardFloating();

			//選択範囲からテクスチャ、透明部分のアルファは掛け合わされる
			BufferedImage src = argb(4, 4, 0xFF00FF00);
			src.setRGB(0, 0, 0);
			check(PaintTexture.setCustom(src) && PaintTexture.currentName.equals(PaintTexture.CUSTOM), "a picture becomes the custom texture");
			BufferedImage target = argb(8, 8, 0xFF000000);
			PaintTexture.fill(target, PaintTexture.current, 0, 0);
			check(target.getRGB(1, 1)==0xFF00FF00 && (target.getRGB(4, 4)>>>24)==0 && target.getRGB(5, 5)==0xFF00FF00, "custom texture tiles with its transparency");
			BufferedImage half = argb(2, 2, 0x80000000);
			PaintTexture.fill(half, PaintTexture.current, 1, 1);
			check((half.getRGB(0, 0)>>>24)==0x80, "texture fill keeps the source alpha");

			//HyperTalk
			MemoryData mem = new MemoryData();
			mem.treeset = new java.util.TreeSet<String>();
			mem.nameList = new java.util.ArrayList<String>();
			mem.valueList = new java.util.ArrayList<String>();
			TUtil.SetProperty(null, "fillTexture", "marble");
			check(PaintTexture.currentName.equals("Marble") && frame.grad.kind()==3, "set the fillTexture picks the texture and the fill kind");
			check(TUtil.CallSystemFunction("fillTexture", new String[0], null, mem, true).theResult.equals("Marble"), "the fillTexture");
			check(TUtil.CallSystemFunction("gradient", new String[0], null, mem, true).theResult.equals("texture"), "the gradient reports texture");
			TUtil.SetProperty(null, "gradient", "linear");
			check(frame.grad.kind()==1 && !frame.grad.texture, "set the gradient to linear leaves texture");
			TUtil.SetProperty(null, "gradient", "texture");
			check(frame.grad.kind()==3, "set the gradient to texture");
			boolean refused = false;
			try{ TUtil.SetProperty(null, "fillTexture", "no such texture"); }catch(xTalkException e){ refused = true; }
			check(refused, "an unknown fillTexture is refused");
			TUtil.SetProperty(null, "fillTexture", "none");
			check(frame.grad.kind()==0 && PaintTexture.current==null, "set the fillTexture to none turns the fill off");
		}finally{
			PaintTool.lineSize = savedLine;
			PaintTool.antialias = savedAA;
			PaintTexture.current = savedTex; PaintTexture.currentName = savedName; PaintTexture.custom = savedCustom;
			frame.dispose();
			PCARD.pc = saved;
		}
	}

	//描画グリッドの大きさは4/8/16に限らない(メニューの「その他…」/ the gridSize)
	static void testDrawingGridSize() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD pc = new PCARD();
		PCARD.pc = pc;
		pc.intl = new International("English");
		PCARDFrame frame = newFrame(64, 64);
		frame.tool = new LineTool();
		int savedSize = PaintTool.drawingGridSize;
		boolean savedGrid = PaintTool.drawingGrid;
		try{
			MemoryData mem = new MemoryData();
			mem.treeset = new java.util.TreeSet<String>();
			mem.nameList = new java.util.ArrayList<String>();
			mem.valueList = new java.util.ArrayList<String>();
			TUtil.SetProperty(null, "gridSize", "12");
			check(PaintTool.drawingGridSize==12, "set the gridSize to 12");
			check(TUtil.CallSystemFunction("gridSize", new String[0], null, mem, true).theResult.equals("12"), "the gridSize");
			PaintTool.drawingGrid = true;
			Point p = PaintTool.snapDrawingPoint(17, 31);
			check(p.x==12 && p.y==36, "snapping uses the free grid size: "+p);
			boolean refused = false;
			try{ TUtil.SetProperty(null, "gridSize", "0"); }catch(xTalkException e){ refused = true; }
			check(refused && PaintTool.drawingGridSize==12, "gridSize 0 is refused");
			GMenuPaint.doMenu("Drawing Grid Size 32");
			check(PaintTool.drawingGridSize==32 && PaintTool.drawingGrid, "the menu sets any listed size and turns snapping on");
			PaintTool.setDrawingGridSize(1000);
			check(PaintTool.drawingGridSize==PaintTool.GRID_SIZE_MAX, "sizes are clamped to the maximum");
		}finally{
			PaintTool.drawingGridSize = savedSize;
			PaintTool.drawingGrid = savedGrid;
			frame.dispose();
			PCARD.pc = saved;
		}
	}

	//HyperTalk: the brushSize/brushHardness/brushOpacity/brushSpacing/brushStabilization、
	//the zoom(%)/zoomOrigin がツールオプションと同じ値を読み書きする
	static void testPaintScriptProperties() throws Exception {
		PCARD saved = PCARD.pc;
		PCARD frame = new PCARD();
		PCARD.pc = frame;
		frame.intl = new International("English");
		frame.mainPane = new MyPanel(frame);
		frame.mainPane.setBounds(0, 0, 200, 120);
		frame.mainImg = new BufferedImage(200, 120, BufferedImage.TYPE_INT_ARGB);
		frame.bgImg = argb(200, 120, 0xFFFFFFFF);
		frame.tool = new BrushTool();
		PaintTool.owner = frame;
		int size = PaintTool.brushSize, hard = PaintTool.brushHardness, op = PaintTool.brushOpacity, sp = PaintTool.brushSpacing, st = PaintTool.brushStabilization;
		try{
			MemoryData mem = new MemoryData();
			mem.treeset = new java.util.TreeSet<String>();
			mem.nameList = new java.util.ArrayList<String>();
			mem.valueList = new java.util.ArrayList<String>();
			TUtil.SetProperty(null, "brushSize", "12");
			TUtil.SetProperty(null, "brushHardness", "40");
			TUtil.SetProperty(null, "brushOpacity", "70");
			TUtil.SetProperty(null, "brushSpacing", "50");
			TUtil.SetProperty(null, "brushStabilization", "30");
			check(PaintTool.brushSize==12 && PaintTool.brushHardness==40 && PaintTool.brushOpacity==70 && PaintTool.brushSpacing==50 && PaintTool.brushStabilization==30, "set the brush properties");
			check(TUtil.CallSystemFunction("brushHardness", new String[0], null, mem, true).theResult.equals("40"), "the brushHardness");
			check(TUtil.CallSystemFunction("brushStabilizer", new String[0], null, mem, true).theResult.equals("30"), "the brushStabilizer alias");
			boolean refused = false;
			try{ TUtil.SetProperty(null, "brushHardness", "150"); }catch(xTalkException e){ refused = true; }
			check(refused, "brushHardness out of range is refused");
			//筆圧を何に効かせるか
			boolean pSize = PaintTool.pressureSize, pOpacity = PaintTool.pressureOpacity;
			try{
				TUtil.SetProperty(null, "brushPressure", "opacity");
				check(!PaintTool.pressureSize && PaintTool.pressureOpacity, "set the brushPressure to opacity");
				TUtil.SetProperty(null, "brushPressure", "size,opacity");
				check(TUtil.CallSystemFunction("brushPressure", new String[0], null, mem, true).theResult.equals("size,opacity"), "the brushPressure");
				TUtil.SetProperty(null, "brushPressure", "none");
				check(TUtil.CallSystemFunction("brushPressure", new String[0], null, mem, true).theResult.equals("none"), "set the brushPressure to none");
				refused = false;
				try{ TUtil.SetProperty(null, "brushPressure", "colour"); }catch(xTalkException e){ refused = true; }
				check(refused, "an unknown brushPressure is refused");
				TabletInput.reset();
				check(TUtil.CallSystemFunction("penPressure", new String[0], null, mem, true).theResult.equals(""), "the penPressure is empty with no pen");
				TabletInput.record(1, 1, 0.42f, false, true);
				check(TUtil.CallSystemFunction("penPressure", new String[0], null, mem, true).theResult.equals("42"), "the penPressure of the pen now");
				TabletInput.reset();
			}finally{ PaintTool.pressureSize = pSize; PaintTool.pressureOpacity = pOpacity; }
			TUtil.SetProperty(null, "zoom", "300");
			check(frame.bit==3 && TUtil.CallSystemFunction("zoom", new String[0], null, mem, true).theResult.equals("300"), "set the zoom to 300: "+frame.bit);
			TUtil.SetProperty(null, "zoomOrigin", "50,20");
			check(frame.bitLeft==50 && frame.bitTop==20, "set the zoomOrigin: "+frame.bitLeft+","+frame.bitTop);
			check(TUtil.CallSystemFunction("zoomOrigin", new String[0], null, mem, true).theResult.equals("50,20"), "the zoomOrigin");
			TUtil.SetProperty(null, "zoomOrigin", "500,500");
			check(PaintTool.viewLeftOf(frame)==(int)(200-200/3f) && PaintTool.viewTopOf(frame)==(int)(120-120/3f), "zoomOrigin is kept inside the picture: "+frame.bitLeft+","+frame.bitTop);
			TUtil.SetProperty(null, "zoom", "100");
			check(frame.bit==1 && frame.bitLeft==0, "set the zoom to 100 leaves FatBits");
		}
		finally{
			PaintTool.brushSize = size; PaintTool.brushHardness = hard; PaintTool.brushOpacity = op; PaintTool.brushSpacing = sp; PaintTool.brushStabilization = st;
			frame.dispose();
			PCARD.pc = saved;
		}
	}
}
