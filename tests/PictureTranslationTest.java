import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics2D;
import java.awt.Rectangle;
import java.awt.RenderingHints;
import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * The text in a stack's pictures (PictureTranslation, PictureOcr): lines are found among letter-sized marks (not in
 * dithered areas, frames or pixel-art blocks), pieces of a row are joined and a paragraph's lines go together while
 * labels one under another stay apart; what was read is kept by the picture's content; a translated copy wipes each
 * paragraph with the colour around it and writes the translation in the letters' colour, the picture itself unchanged;
 * a stack shows it from its own Languages/<tag>.po. With tesseract installed (English), a drawn line is really read.
 */
public class PictureTranslationTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}
	static void equal(Object expected,Object actual,String what){check(expected.equals(actual),what+" (expected ["+expected+"], got ["+actual+"])");}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	/** A 1-bit-looking card: white, black text without smoothing, a 50% gray patch, a frame and a block of pixel art. */
	static BufferedImage card(String text){
		BufferedImage img=new BufferedImage(320,200,BufferedImage.TYPE_INT_ARGB);
		Graphics2D g=img.createGraphics();
		g.setColor(Color.WHITE);g.fillRect(0,0,320,200);
		g.setColor(Color.BLACK);
		g.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
		g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,16));
		g.drawString(text,40,60);
		for(int y=120;y<180;y++)for(int x=20;x<120;x++)if(((x+y)&1)==0)img.setRGB(x,y,0xFF000000); // gray
		g.drawRect(150,110,150,70); // a frame
		g.fillRect(200,130,8,8);g.fillRect(212,130,8,8); // pixel-art blocks side by side
		g.dispose();
		return img;
	}

	static void run() throws Exception {
		File dir=Files.createTempDirectory("hz-picture-translation").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());

		// --- lines among the marks
		BufferedImage img=card("OPEN THE DOOR");
		BufferedImage flat=PictureOcr.flatten(img);
		check(flat.getRGB(60,150)==0xFFFFFFFF&&flat.getRGB(61,150)==0xFFFFFFFF,"a dithered gray area is whitened before reading");
		boolean[] ink=PictureOcr.ink(flat);
		check(ink!=null,"a light picture: its dark pixels are the ink");
		List<Rectangle> lines=PictureOcr.lineCandidates(ink,flat.getWidth(),flat.getHeight());
		check(lines.size()==1,"one line found: the text, not the gray, the frame nor the blocks ("+lines+")");
		Rectangle line=lines.get(0);
		check(line.x>=38&&line.x<=44&&line.y>=44&&line.y<=50&&line.height>=10&&line.height<=14&&line.width>100,"the line's box is the text's ("+line+")");

		// --- light coloured letters on a coloured panel (Ultimate Spell's status: cyan and white on blue), beside a white panel
		BufferedImage panel=new BufferedImage(320,120,BufferedImage.TYPE_INT_ARGB);
		Graphics2D pg=panel.createGraphics();
		pg.setColor(new Color(0x2a,0x3a,0xa8));pg.fillRect(0,0,320,90);
		pg.setColor(new Color(0xff,0xff,0x80));pg.fillRect(0,90,320,30);
		pg.setRenderingHint(RenderingHints.KEY_TEXT_ANTIALIASING,RenderingHints.VALUE_TEXT_ANTIALIAS_OFF);
		pg.setFont(new Font(Font.SANS_SERIF,Font.BOLD,16));
		pg.setColor(new Color(0x80,0xf0,0xff));pg.drawString("CURRENT PLACE",30,40);
		pg.setColor(Color.BLACK);pg.drawString("COMMAND",30,110);
		pg.dispose();
		BufferedImage pflat=PictureOcr.flatten(panel);
		List<Rectangle> plines=PictureOcr.lineCandidates(PictureOcr.ink(pflat),320,120);
		check(plines.size()==2,"light letters on blue and dark letters on yellow are both lines ("+plines+")");
		check((pflat.getRGB(5,5)&0xFF)>200&&(pflat.getRGB(5,100)&0xFF)>200,"both panels become white, the letters ink");

		// --- rows and paragraphs
		List<PictureOcr.Block> blocks=PictureOcr.paragraphs(
			new ArrayList<Rectangle>(Arrays.asList(new Rectangle(43,211,83,11),new Rectangle(137,211,187,11),new Rectangle(43,227,124,11),new Rectangle(176,227,140,11),new Rectangle(43,243,28,11),
				new Rectangle(27,280,90,11),new Rectangle(27,299,80,11))),
			new ArrayList<String>(Arrays.asList("その ID 番号は、","このスタックの","よって使われています。","このアイコンと置き換えま","すか。","スタックの大きさ","スタックの空き")));
		equal(3,blocks.size(),"a paragraph found in pieces is one block; labels one under another are two");
		equal("その ID 番号は、このスタックのよって使われています。このアイコンと置き換えますか。",blocks.get(0).text(),"the paragraph's text: Japanese lines joined without spaces");
		equal(new Rectangle(43,211,281,43),blocks.get(0).box,"the paragraph's box");
		equal("スタックの大きさ",blocks.get(1).text(),"a label");
		equal("one two three",new PictureOcr.Block(new Rectangle(),new ArrayList<String>(Arrays.asList("one two","three"))).text(),"English lines joined with a space");
		equal("information here",new PictureOcr.Block(new Rectangle(),new ArrayList<String>(Arrays.asList("infor-","mation here"))).text(),"a word hyphenated at a line's end joined");
		check(!PictureOcr.isText("ーーニーニー",90*6,6),"a grid read as dashes is not text");
		check(!PictureOcr.isText("an",50*2,2),"an unsure reading is not text");
		check(PictureOcr.isText("Print...",90*8,8),"a label is text");
		check(PictureOcr.similar("クリックしても、も","クタリックしても、も")&&!PictureOcr.similar("BY","Bt"),"readings much the same");
		check(!PictureTranslation.worth("ABORT","ja")&&PictureTranslation.worth("キャンセル","ja")&&PictureTranslation.worth("ABORT","fr"),"Latin text in a Japanese picture is left as it is");
		check(!PictureTranslation.changes("ABORT","Abort")&&PictureTranslation.changes("ABORT","Abandonner")&&!PictureTranslation.changes("x"," "),"a translation in other capitals changes nothing");
		Translation.Vocabulary words=Translation.Vocabulary.of(Arrays.asList(new Translation.ProgramText(Translation.Kind.TEXT,Arrays.asList("すばやさ\r運の良さ","攻撃力","防御力","Race"))));
		equal("すばやさ",words.snap("すばやき"),"a misread label is snapped to the program's own text");
		equal("運の良さ",words.snap("連の良さ"),"another");
		equal("攻撃力",words.snap("攻撃力"),"a label read right stays");
		equal("回避力",words.snap("回避力"),"two characters off a known text: kept as read");
		equal("Rice",words.snap("Rice"),"Latin text is never snapped");
		Translation.Vocabulary units=Translation.Vocabulary.of(Arrays.asList(new Translation.ProgramText(Translation.Kind.TEXT,Arrays.asList("エネミーユニット数"))));
		equal("エネミーユニット",units.snap("エネミーユニット"),"never a character more: a label is not snapped to a longer text");
		equal("jpn",PictureOcr.tesseractLanguage("ja"),"Tesseract's name of Japanese");
		equal("chi_tra",PictureOcr.tesseractLanguage("zh-Hant"),"of traditional Chinese");

		// --- what was read, kept by content
		String hash=PictureTranslation.hash(img);
		equal(hash,PictureTranslation.hash(card("OPEN THE DOOR")),"the same picture has the same hash");
		check(!hash.equals(PictureTranslation.hash(card("OPEN THE GATE"))),"another picture another hash");
		check(PictureTranslation.reading(hash,"eng")==null,"not read yet");
		List<PictureOcr.Block> read=new ArrayList<PictureOcr.Block>();
		read.add(new PictureOcr.Block(new Rectangle(line),new ArrayList<String>(Arrays.asList("OPEN THE DOOR"))));
		PictureTranslation.store(hash,"eng",read);
		File kept=new File(new File(new File(new File(dir,"state"),"Translations"),"Pictures"),hash+".eng.txt");
		check(kept.isFile(),"the reading is kept in the state folder");
		List<PictureOcr.Block> again=PictureTranslation.parse(new String(Files.readAllBytes(kept.toPath()),StandardCharsets.UTF_8));
		check(again.size()==1&&again.get(0).box.equals(line)&&again.get(0).text().equals("OPEN THE DOOR"),"and read back");

		// --- the translated copy
		BufferedImage before=PictureTranslation.render(img,read,Arrays.asList((String)null));
		check(same(before,img,null),"nothing translated: the picture as it is");
		BufferedImage shown=PictureTranslation.render(img,read,Arrays.asList("OUVREZ"));
		check(shown!=img&&same(img,card("OPEN THE DOOR"),null),"the picture itself is not changed");
		check(same(shown,img,grown(line,3)),"outside the text nothing changes");
		check(!same(shown,img,null),"the text is written anew");
		Rectangle right=new Rectangle(line.x+line.width-20,line.y,20,line.height);
		check(black(img,right)>0&&black(shown,right)==0,"the original letters at its end are wiped (the translation is shorter, centred)");
		check(black(shown,line)>0,"the translation is written in the letters' colour");

		BufferedImage colour=new BufferedImage(200,60,BufferedImage.TYPE_INT_ARGB);
		Graphics2D g=colour.createGraphics();
		g.setColor(new Color(0,0,160));g.fillRect(0,0,200,60);
		g.setColor(Color.YELLOW);g.setFont(new Font(Font.SANS_SERIF,Font.BOLD,14));g.drawString("SCORE",20,30);
		g.dispose();
		Rectangle box=new Rectangle(18,18,56,16);
		BufferedImage tr=PictureTranslation.render(colour,Arrays.asList(new PictureOcr.Block(box,new ArrayList<String>(Arrays.asList("SCORE")))),Arrays.asList("POINTS"));
		equal(0xFF0000A0,PictureTranslation.background(colour,box),"the background is the colour around the text");
		equal(0xFFFFFF00,PictureTranslation.foreground(colour,box,0xFF0000A0),"the letters' colour");
		int yellowish=0;
		for(int y=box.y;y<box.y+box.height;y++)for(int x=box.x;x<box.x+box.width;x++){int p=tr.getRGB(x,y);if((p>>16&255)>128&&(p>>8&255)>128&&(p&255)<100)yellowish++;}
		check(yellowish>10,"the translation is yellow on blue");

		// --- a stack shows it (its own Languages/fr.po; no tesseract needed for a picture read before)
		System.setProperty("hz.ocr.languages","eng");
		File folder=new File(dir,"Doors.hzb");
		File languages=new File(folder,"Languages");
		check(languages.mkdirs(),"stack folder");
		Files.writeString(new File(languages,"fr.po").toPath(),String.join("\n","msgid \"\"","msgstr \"\"","","msgid \"OPEN THE DOOR\"","msgstr \"OUVREZ\"",""),StandardCharsets.UTF_8);
		OStack stack=new OStack(null);
		stack.scriptList=new ArrayList<String>();
		stack.file=new File(folder,"_stack.xml");stack.path=stack.file.getPath();
		OCard card=new OCard(stack);
		card.id=1;
		PCARD.language="fr";
		BufferedImage onCard=PictureTranslation.shown(card,img);
		check(onCard!=img&&same(onCard,shown,null),"the card shows the picture translated from the stack's own catalog");
		check(PictureTranslation.shown(card,img)==onCard,"drawn again: the same copy (not made anew)");
		BufferedImage other=card("NO TEXT HERE");
		PictureTranslation.store(PictureTranslation.hash(other),"eng",new ArrayList<PictureOcr.Block>());
		check(PictureTranslation.shown(card,other)==other,"a picture without text is shown as it is");
		System.setProperty("hz.translate.pictures","off");
		StackTranslation.settingsChanged();
		check(PictureTranslation.shown(card,img)==img,"-Dhz.translate.pictures=off: the picture as it is");
		System.clearProperty("hz.translate.pictures");
		PCARD.language="en";
		StackTranslation.settingsChanged();
		check(PictureTranslation.shown(card,img)==img,"English (no catalog, translation off): the picture as it is");
		System.clearProperty("hz.ocr.languages");

		// --- really read (only where tesseract reads English)
		if(PictureOcr.executable()==null||!PictureOcr.languages().contains("eng")){
			TestSkip.part("tesseract with English is not installed here: nothing is really read");
			return;
		}
		List<PictureOcr.Block> real=PictureOcr.recognize(img,"eng");
		check(real.size()==1,"tesseract "+PictureOcr.version()+": one paragraph read ("+real+")");
		check(real.get(0).text().replace(" ","").contains("OPENTHE"),"the text read ("+real.get(0).text()+")");
	}

	static Rectangle grown(Rectangle r,int by){Rectangle g=new Rectangle(r);g.grow(by,by);return g;}

	/** Whether two pictures are the same, outside {@code except} when given. */
	static boolean same(BufferedImage a,BufferedImage b,Rectangle except){
		if(a.getWidth()!=b.getWidth()||a.getHeight()!=b.getHeight())return false;
		for(int y=0;y<a.getHeight();y++)for(int x=0;x<a.getWidth();x++){
			if(except!=null&&except.contains(x,y))continue;
			if(a.getRGB(x,y)!=b.getRGB(x,y))return false;
		}
		return true;
	}
	static int black(BufferedImage img,Rectangle r){
		int n=0;
		for(int y=r.y;y<r.y+r.height;y++)for(int x=r.x;x<r.x+r.width;x++){int p=img.getRGB(x,y);if((p>>>24)>128&&(p&0xFFFFFF)<0x404040)n++;}
		return n;
	}
}
