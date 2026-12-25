import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.StringReader;
import java.io.StringWriter;
import java.io.ByteArrayOutputStream;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.TreeSet;
import javax.imageio.ImageIO;

public class ShapeTest {
	private static void check(boolean value,String message){if(!value)throw new AssertionError(message);}
	private static Result execute(String script) throws Exception {
		MemoryData m=new MemoryData();m.treeset=new TreeSet<>();m.nameList=new ArrayList<>();m.valueList=new ArrayList<>();
		Method method=TTalk.class.getDeclaredMethod("doScript",OObject.class,OObject.class,String.class,String.class,MemoryData.class,String[].class,int.class);
		method.setAccessible(true);return (Result)method.invoke(TTalk.talk,null,null,"test",script,m,new String[0],1);
	}
	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");init.setAccessible(true);TTalk.talk=new TTalk();init.invoke(TTalk.talk);
		PCARD original=PCARD.pc;
		try{
			PCARD.pc=new PCARD();OStack stack=new OStack(null);OCard card=new OCard(stack);OBackground bg=new OBackground(stack);card.bg=bg;stack.curCard=card;HZ.setStack(stack);
			for(String kind:new String[]{"line","ellipse","regularPolygon","polygon","freehand","bezier","text"}){
				OShape shape=OShape.create(card,card.shapeList.size()+1,kind);card.shapeList.add(shape);
				check(shape.geometry()!=null,kind+" geometry");
			}
			stack.width=400;stack.height=300;
			OShape exportShape=OShape.create(bg,1,"ellipse");exportShape.left=260;exportShape.top=140;exportShape.width=20;exportShape.height=20;exportShape.fillColor=Color.RED;exportShape.strokeColor=null;bg.shapeList.add(exportShape);
			check(CardImageExport.render(card).getRGB(270,150)==Color.RED.getRGB(),"card image contains background shape");
			exportShape.setVisible(false);check((CardImageExport.render(card).getRGB(270,150)>>>24)==0,"card image respects shape visibility");exportShape.setVisible(true);
			Path exported=Files.createTempFile("hyperzebra-card-shapes-",".png");
			try{execute("export card to file \""+exported.toString()+"\"");check(ImageIO.read(exported.toFile()).getRGB(270,150)==Color.RED.getRGB(),"script exports card shapes");}
			finally{Files.deleteIfExists(exported);}
			check(ShapePath.parse("M 0 0 A 20 20 0 0 1 40 0").getBounds2D().getWidth()>0,"SVG arc path");
			OShape caption=OShape.create(card,20,"text");caption.name="Caption";card.shapeList.add(caption);
			execute("set the text of shape \"Caption\" to \"New title\"");check(caption.text.equals("New title")&&caption.width>0,"script edits text shape");
			OShape text=card.shapeList.get(6);text.name="Headline";text.panelId=card.newPanel("Title").id;text.text="Video";
			AuthoringUndo history=stack.authoringUndo;history.context(card);
			AuthoringUndo.Snapshot beforeStyle=history.snapshot();
			text.outlines.add(new OShape.Outline(10,Color.RED));text.shadows.add(new OShape.Shadow(8,8,3,7,new Color(0,0,0,120)));
			BufferedImage tile=new BufferedImage(2,2,BufferedImage.TYPE_INT_ARGB);tile.setRGB(0,0,Color.YELLOW.getRGB());tile.setRGB(1,1,Color.RED.getRGB());ByteArrayOutputStream png=new ByteArrayOutputStream();ImageIO.write(tile,"png",png);text.setTexture(png.toByteArray());
			history.record(beforeStyle);check(history.restore(false)&&text.outlines.size()==1&&text.shadows.size()==1,"shape style undo");
			check(history.restore(true)&&text.outlines.size()==2&&text.shadows.size()==2,"shape style redo");
			BufferedImage image=new BufferedImage(400,200,BufferedImage.TYPE_INT_ARGB);Graphics2D g=image.createGraphics();text.render(g);g.dispose();
			boolean drawn=false;for(int y=0;y<100&&!drawn;y++)for(int x=0;x<300;x++)if((image.getRGB(x,y)>>>24)!=0){drawn=true;break;}check(drawn,"decorated text renders");
			text.convertTextToBezier();check(text.kind.equals("bezier")&&text.pathData.contains("C"),"text converts to editable Bézier outline");
			StringWriter out=new StringWriter();var writer=StaxXml.out(out);text.writeXML(writer);writer.close();
			var reader=StaxXml.in(new StringReader(out.toString()));reader.nextTag();OShape restored=OShape.readXML(reader,card);
			check(restored.panelId==text.panelId&&restored.outlines.size()==2&&restored.shadows.size()==2&&restored.pathData.equals(text.pathData)&&restored.texturePng.length>0,"shape XML round trip");
			check(restored.shadows.equals(text.shadows)&&restored.shadows.get(1).spread==7,"shadow width XML round trip");
			// A shadow's width widens it like an outline: 10 px past the edge of a rectangle offset by 0.
			OShape wide=OShape.create(card,93,"rectangle");wide.width=40;wide.height=40;wide.strokeColor=null;wide.fillColor=null;
			wide.shadows.add(new OShape.Shadow(0,0,0,10,Color.BLUE));
			BufferedImage spreadImage=new BufferedImage(100,100,BufferedImage.TYPE_INT_ARGB);Graphics2D sg=spreadImage.createGraphics();sg.translate(30,30);wide.render(sg);sg.dispose();
			check(spreadImage.getRGB(30+20,30-8)==Color.BLUE.getRGB()&&(spreadImage.getRGB(30+20,30-14)>>>24)==0,"shadow width widens the shadow");
			card.bitmapName="";StringWriter cardXml=new StringWriter();var cardWriter=StaxXml.out(cardXml);card.writeXML(cardWriter);cardWriter.close();
			OCard loaded=new OCard(stack);var cardReader=StaxXml.in(new StringReader(cardXml.toString()));cardReader.nextTag();loaded.readXML(cardReader);
			check(loaded.shapeList.size()==8&&loaded.shapeList.get(6).name.equals("Headline"),"card shape persistence");
			execute("set the left of shape \"Headline\" to 120");check(text.left==120,"script moves shape");
			execute("hide shape \"Headline\"");check(!text.getVisible(),"script hides shape");
			execute("show panel \"Title\"");check(!text.getVisible(),"showing the panel leaves a shape hidden on its own hidden");
			execute("show shape \"Headline\"\nhide panel \"Title\"");check(text.getVisible()&&!text.isShown(),"a hidden panel hides its shape, whose visible stays");
			execute("show panel \"Title\"");check(text.isShown(),"panel shows shape");
			Path file=Files.createTempFile("hyperzebra-shapes-",".svg");
			try{
				Files.writeString(file,"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 200 100'><defs><circle id='unused' r='9'/><linearGradient id='grad'><stop offset='0%' stop-color='red'/><stop offset='100%' stop-color='blue'/></linearGradient></defs><g transform='translate(10,5)' fill='#ff0000'><path id='curve' d='M 0 0 C 40 0 40 40 80 40'/><ellipse cx='120' cy='30' rx='20' ry='10'/><line x1='0' y1='70' x2='100' y2='70' stroke='blue'/><text x='20' y='90' font-size='16'>Hi</text><rect x='10' y='10' width='20' height='20' fill='url(#grad)'/></g><use href='#unused' x='180' y='80'/><image x='150' y='5' width='20' height='20' href='data:image/png;base64,"+java.util.Base64.getEncoder().encodeToString(png.toByteArray())+"'/></svg>");
				ArrayList<OShape> imported=ShapeSvg.read(file.toFile(),card);check(imported.size()==7,"SVG elements become shapes");check(imported.get(4).gradientStart!=null,"SVG gradient");check(imported.get(6).stretchTexture&&imported.get(6).texturePng!=null,"SVG embedded image");
				OPanel logo=card.newPanel("Logo");for(OShape shape:imported)shape.panelId=logo.id;card.shapeList.addAll(imported);int x=imported.get(0).left;card.getPanel("Logo").setTopLeft(100,100);check(imported.get(0).left!=x,"SVG panel moves as group");
				Files.writeString(file,"<s:svg xmlns:s='http://www.w3.org/2000/svg' viewBox='0 0 20 20'><s:circle cx='10' cy='10' r='8'/></s:svg>");
				check(ShapeSvg.read(file.toFile(),card).size()==1,"namespaced SVG imports");
				Files.writeString(file,"<svg xmlns='http://www.w3.org/2000/svg' viewBox='0 0 100 100'><defs>"
					+"<filter id='blur'><feGaussianBlur stdDeviation='3'/></filter>"
					+"<filter id='shadow'><feDropShadow dx='8' dy='2' stdDeviation='1' flood-color='red'/></filter>"
					+"<filter id='chain'><feGaussianBlur in='SourceAlpha' stdDeviation='2' result='blurred'/><feOffset in='blurred' dx='6' result='moved'/><feFlood flood-color='blue' result='color'/><feComposite in='color' in2='moved' operator='in' result='tinted'/><feMerge><feMergeNode in='tinted'/><feMergeNode in='SourceGraphic'/></feMerge></filter>"
					+"<filter id='color'><feColorMatrix type='matrix' values='0 0 0 0 0  0 0 0 0 1  0 0 0 0 0  0 0 0 1 0'/><feComponentTransfer><feFuncA type='linear' slope='0.5'/></feComponentTransfer></filter>"
					+"<filter id='arith'><feFlood style='flood-color:rgb(255,0,0)' result='red'/><feComposite in='red' in2='SourceAlpha' operator='in' result='masked'/><feComposite in='masked' in2='SourceGraphic' operator='arithmetic' k1='0' k2='1' k3='0' k4='0'/></filter>"
					+"<filter id='dilate'><feMorphology in='SourceAlpha' operator='dilate' radius='3' result='expanded'/><feFlood flood-color='green' result='paint'/><feComposite in='paint' in2='expanded' operator='in'/></filter>"
					+"</defs><rect x='10' y='10' width='20' height='20' fill='black' filter='url(#blur)'/>"
					+"<g filter='url(#shadow)'><rect x='45' y='10' width='20' height='20' fill='black'/></g>"
					+"<rect x='10' y='50' width='20' height='20' fill='black' filter='url(#chain)'/>"
					+"<rect x='45' y='50' width='20' height='20' fill='black' filter='url(#color)'/>"
					+"<rect x='80' y='50' width='15' height='15' fill='black' filter='url(#arith)'/>"
					+"<rect x='80' y='80' width='10' height='10' fill='black' filter='url(#dilate)'/></svg>");
				ArrayList<OShape> filtered=ShapeSvg.read(file.toFile(),card);check(filtered.size()==6&&filtered.stream().allMatch(s->s.svgFilter!=null),"SVG filters import including group inheritance");
				BufferedImage effects=new BufferedImage(120,120,BufferedImage.TYPE_INT_ARGB);Graphics2D eg=effects.createGraphics();for(OShape s:filtered){eg.translate(s.left,s.top);s.render(eg);eg.translate(-s.left,-s.top);}eg.dispose();
				check((effects.getRGB(8,20)>>>24)>0,"Gaussian blur extends beyond source");
				check(((effects.getRGB(71,20)>>>16)&255)>0,"drop shadow has flood color and offset");
				check((effects.getRGB(34,60)&255)>0,"filter chain combines named results");
				check(((effects.getRGB(55,60)>>>8)&255)>200&&((effects.getRGB(55,60)>>>24)&255)>100&&((effects.getRGB(55,60)>>>24)&255)<150,"color matrix and component transfer");
				check(((effects.getRGB(85,55)>>>16)&255)>200,"arithmetic composite and CSS flood color");
				check(((effects.getRGB(78,85)>>>8)&255)>100,"morphology expands alpha before compositing");
				StringWriter filterXml=new StringWriter();var fw=StaxXml.out(filterXml);filtered.get(3).writeXML(fw);fw.close();
				var fr=StaxXml.in(new StringReader(filterXml.toString()));fr.nextTag();check(OShape.readXML(fr,card).svgFilter.equals(filtered.get(3).svgFilter),"SVG filter persists in shape XML");
			}finally{Files.deleteIfExists(file);}
			System.out.println("Shape tests passed.");
		}finally{PCARD.pc=original;}
	}
}
