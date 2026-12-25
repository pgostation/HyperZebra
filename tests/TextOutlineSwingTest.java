import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.util.ArrayList;

/**
 * The outline round a field's letters drawn by the desktop's field (OField's MyTextArea, textOutlineWidth and
 * textOutlineColor): the outline's colour round the letters, the letters over it, the ink wider by about the width; none at
 * 0; the field drawn by its own drawing while it is typed into (Swing's area draws no outline).
 */
public class TextOutlineSwingTest {
	static void check(boolean ok, String message) { if (!ok) throw new AssertionError(message); }
	static BufferedImage paint(OField f) {
		BufferedImage im = new BufferedImage(f.width, f.height, BufferedImage.TYPE_INT_RGB);
		Graphics2D g = im.createGraphics();
		g.setColor(Color.WHITE); g.fillRect(0, 0, f.width, f.height);
		f.fld.paint(g);
		g.dispose();
		return im;
	}

	public static void main(String[] args) throws Exception {
		try { run(); } catch (Throwable t) { t.printStackTrace(); System.exit(1); }
		System.out.println("TextOutlineSwingTest: OK");
		System.exit(0);
	}

	static void run() throws Exception {
		File dir = java.nio.file.Files.createTempDirectory("hz-outline-swing").toFile();
		File folder = new File(dir, "Outline.hzb");
		check(folder.mkdir(), "stack folder made");
		OStack stack = new OStack(null);
		stack.scriptList = new ArrayList<String>();
		stack.file = new File(folder, "_stack.xml"); stack.path = stack.file.getPath();
		OCard card = new OCard(stack);
		card.id = 1;
		card.bg = new OBackground(stack);
		card.bg.id = card.bgid = 10;
		stack.bgCacheList.add(card.bg);
		stack.AddNewCard(card.id);
		PCARD.pc = new PCARD();
		stack.curCard = card; stack.width = 512; stack.height = 342; stack.rsrc = new Rsrc(stack);
		HZ.setStack(stack);
		HZ.setIntl(new International("English"));
		PCARD.pc.mainPane = new MyPanel(PCARD.pc);

		OField f = new OField(card, 5);
		f.style = 1; f.left = 0; f.top = 0; f.width = 300; f.height = 100; f.textFont = "SansSerif"; f.textSize = 36; f.textHeight = 48;
		f.textAlign = 1; f.enabled = true; f.color = Color.BLUE;
		card.partsList.add(f); card.fldList.add(f);
		f.setTextInternal("Hoi");
		OField.buildOField(f); f.fld.setSize(300, 100);

		int[] plain = TextOutlineTest.ink(paint(f), 0, 0, 300, 100);
		check(plain[1] > 50 && plain[0] == 0, "the letters drawn, no outline: " + plain[0] + " red, " + plain[1] + " blue");
		f.setTextOutline(3, Color.RED);
		int[] outlined = TextOutlineTest.ink(paint(f), 0, 0, 300, 100);
		check(outlined[0] > 100, "the outline's colour round the letters: " + outlined[0]);
		check(outlined[1] > plain[1] / 2, "the letters over it: " + outlined[1] + " of " + plain[1]);
		check(outlined[2] <= plain[2] - 2 && outlined[4] >= plain[4] + 2 && outlined[3] <= plain[3] - 2 && outlined[5] >= plain[5] + 2,
			"the ink wider all round: " + java.util.Arrays.toString(plain) + " → " + java.util.Arrays.toString(outlined));
		check(outlined[2] >= plain[2] - 5 && outlined[4] <= plain[4] + 5, "by about the width: " + plain[2] + " → " + outlined[2]);
		java.lang.reflect.Method styled = MyTextArea.class.getDeclaredMethod("editsStyledText");
		styled.setAccessible(true);
		check((Boolean) styled.invoke(f.fld), "drawn by its own drawing also while typed into (Swing's area has no outline)");
		f.setTextOutline(0, null);
		check(TextOutlineTest.ink(paint(f), 0, 0, 300, 100)[0] == 0, "0: none again");
	}
}
