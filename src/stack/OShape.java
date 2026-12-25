import java.awt.BasicStroke;
import java.awt.Color;
import java.awt.Font;
import java.awt.Graphics;
import java.awt.Graphics2D;
import java.awt.Paint;
import java.awt.RenderingHints;
import java.awt.Shape;
import java.awt.TexturePaint;
import java.awt.font.FontRenderContext;
import java.awt.geom.AffineTransform;
import java.awt.geom.Ellipse2D;
import java.awt.geom.Path2D;
import java.awt.geom.Rectangle2D;
import java.awt.image.BufferedImage;
import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.Base64;
import javax.swing.JComponent;

/** 編集可能なベクター部品。座標はカードの論理ピクセル。 */
public class OShape extends OObject {
	String kind="line"; // rectangle, line, ellipse, regularPolygon, polygon, freehand, bezier, text
	String pathData="";
	boolean pathGuide;
	/** Sprites that walk by themselves stay inside the walkable shapes (walk2D, PATHFINDING-2D-SPEC-ja.md §4.1) */
	boolean walkable;
	String text="Text";
	String fontFamily="SansSerif";
	int fontSize=64;
	boolean bold=true;
	int sides=5;
	/** The corner radius of a rectangle (0: square corners; OpenXTalk roundRadius) */
	float roundRadius=0;
	Color fillColor=Color.WHITE, strokeColor=Color.BLACK;
	Color gradientStart, gradientEnd;
	float[] rampPos; Color[] rampColors; //OpenXTalk fillGradient ramp with more than two stops (gradientStart/End are its ends)
	boolean radialGradient;
	float gradientX1=0,gradientY1=0,gradientX2=1,gradientY2=0;
	float strokeWidth=2;
	/** Opacity of the whole shape, 0–1 (its effects and filters included). */
	float opacity=1;
	/** How it goes over what is under it: BlendModes' copy, or a mode drawn over it (add, multiply, screen …) */
	int blendMode;
	/** Rotation in degrees, clockwise about the centre of the shape's rectangle (left/top/width/height are the unrotated frame). */
	float rotation=0;
	/**
	 * Place among the owner's buttons and fields: the number of parts beneath this shape (OCardBase.stacking). A new shape, or one
	 * from a stack saved before shapes joined the part order, is above every part.
	 */
	int layer=Integer.MAX_VALUE;
	byte[] texturePng;
	boolean stretchTexture;
	final ArrayList<Outline> outlines=new ArrayList<>();
	final ArrayList<Shadow> shadows=new ArrayList<>();
	SvgFilter svgFilter;
	transient ShapeView view;
	/** A 3D scene part (kind "scene3d", 3D-BASIC-SPEC-ja.md): its nodes and settings; null for every other kind */
	Scene3DPart scene3d;
	/** Made by a script for the time the card is shown (the Box2D extension's spawned parts and sprites): never saved */
	transient boolean temporary;
	/** A picture drawn over the whole rectangle in place of the fill (a Box2D sprite's frame), or null */
	transient BufferedImage spriteFrame;
	/** UiHost.hits: the stroked outline last tested, for that geometry (hitKey) and width */
	transient Shape hitStroke;
	transient Object hitKey;
	transient float hitWidth;
	private transient BufferedImage textureCache;
	private transient String parsedPathData;
	private transient Shape parsedPath;

	static final class Outline {
		float width; Color color;
		Outline(float width,Color color){this.width=width;this.color=color;}
		@Override public boolean equals(Object other){return other instanceof Outline o&&Float.compare(width,o.width)==0&&java.util.Objects.equals(color,o.color);}
		@Override public int hashCode(){return java.util.Objects.hash(width,color);}
	}
	/** A shadow; spread widens it by that many pixels on every side, as an outline of the same width does (0 = the plain shape). */
	static final class Shadow {
		float dx,dy,blur,spread; Color color;
		Shadow(float dx,float dy,float blur,Color color){this(dx,dy,blur,0,color);}
		Shadow(float dx,float dy,float blur,float spread,Color color){this.dx=dx;this.dy=dy;this.blur=blur;this.spread=spread;this.color=color;}
		@Override public boolean equals(Object other){return other instanceof Shadow s&&Float.compare(dx,s.dx)==0&&Float.compare(dy,s.dy)==0&&Float.compare(blur,s.blur)==0&&Float.compare(spread,s.spread)==0&&java.util.Objects.equals(color,s.color);}
		@Override public int hashCode(){return java.util.Objects.hash(dx,dy,blur,spread,color);}
	}
	OShape(OCardBase owner,int id){
		this.parent=owner;this.id=id;this.objectType="shape";
		left=40;top=40;width=160;height=100;
		scriptList=new ArrayList<>();
	}
	static OShape create(OCardBase owner,int id,String kind){
		OShape shape=new OShape(owner,id);shape.kind=kind;
		if(kind.equals("line")){shape.height=60;shape.fillColor=null;}
		if(kind.equals("text")){shape.text="TEXT";shape.width=240;shape.height=75;shape.strokeColor=null;shape.outlines.add(new Outline(6,Color.BLACK));shape.shadows.add(new Shadow(5,5,2,6,new Color(0,0,0,160)));}
		if(kind.equals("polygon"))shape.pathData="M 0,80 L 60,0 L 160,60 L 100,100 Z";
		if(kind.equals("freehand")){shape.pathData="M 0,60 L 30,30 L 60,70 L 100,20 L 160,50";shape.fillColor=null;}
		shape.pathGuide=kind.equals("motionPath");
		if(kind.equals("bezier")||kind.equals("motionPath")){shape.pathData="M 0,80 C 40,0 90,120 160,20";shape.fillColor=null;}
		return shape;
	}
	/** A detached copy (no owner, no view): Shape Info draws its draft with one. */
	OShape duplicate(){
		OShape d=new OShape(null,id);
		d.effects=effects;d.name=name;d.walkable=walkable;d.obstacle=obstacle;d.kind=kind;d.pathData=pathData;d.pathGuide=pathGuide;d.text=text;d.fontFamily=fontFamily;d.fontSize=fontSize;d.bold=bold;d.sides=sides;d.roundRadius=roundRadius;
		d.fillColor=fillColor;d.strokeColor=strokeColor;d.gradientStart=gradientStart;d.gradientEnd=gradientEnd;d.rampPos=rampPos;d.rampColors=rampColors;d.radialGradient=radialGradient;
		d.gradientX1=gradientX1;d.gradientY1=gradientY1;d.gradientX2=gradientX2;d.gradientY2=gradientY2;d.strokeWidth=strokeWidth;d.opacity=opacity;d.blendMode=blendMode;d.rotation=rotation;
		d.texturePng=texturePng;d.stretchTexture=stretchTexture;d.svgFilter=svgFilter;
		for(Outline o:outlines)d.outlines.add(new Outline(o.width,o.color));
		for(Shadow s:shadows)d.shadows.add(new Shadow(s.dx,s.dy,s.blur,s.spread,s.color));
		d.scene3d=scene3d;
		d.left=left;d.top=top;d.width=width;d.height=height;d.setVisible(getVisible());
		return d;
	}
	int getNumber(){return ((OCardBase)parent).shapeList.indexOf(this)+1;}
	Shape geometry(){
		if(scene3d!=null)return new Rectangle2D.Double(0,0,width,height);
		if(kind.equals("rectangle"))return roundRadius>0?new java.awt.geom.RoundRectangle2D.Double(0,0,width,height,2*roundRadius,2*roundRadius):new Rectangle2D.Double(0,0,width,height);
		if(kind.equals("line")){if(!pathData.isEmpty())return parsedPath();Path2D.Double p=new Path2D.Double();p.moveTo(0,0);p.lineTo(width,height);return p;}
		if(kind.equals("ellipse")) return new Ellipse2D.Double(0,0,width,height);
		if(kind.equals("regularPolygon")){
			Path2D.Double p=new Path2D.Double();int n=Math.max(3,sides);
			for(int i=0;i<n;i++){double a=-Math.PI/2+i*2*Math.PI/n,x=width/2.0+width/2.0*Math.cos(a),y=height/2.0+height/2.0*Math.sin(a);if(i==0)p.moveTo(x,y);else p.lineTo(x,y);}p.closePath();return p;
		}
		if(kind.equals("text")){
			Shape glyph=glyphs(text,false);Rectangle2D b=glyph.getBounds2D();
			if(b.isEmpty()) return new Path2D.Double();
			AffineTransform t=new AffineTransform();t.translate(-b.getX(),-b.getY());glyph=t.createTransformedShape(glyph);
			if(width>0&&height>0){t=new AffineTransform();t.scale(width/b.getWidth(),height/b.getHeight());glyph=t.createTransformedShape(glyph);}
			return glyph;
		}
		return parsedPath();
	}
	/** The lettering of a text at the shape's font and size (0,0 on the baseline at the start). fallback: in SansSerif when the
	 *  shape's font has no glyphs for some of its letters (a stack's Latin title font and a Japanese translation). */
	private Shape glyphs(String s,boolean fallback){
		int style=bold?Font.BOLD:Font.PLAIN,size=Math.max(1,fontSize);
		Font font=OObject.stackFont(fontFamily,style,size);
		if(fallback&&font.canDisplayUpTo(s)>=0)font=new Font(Font.SANS_SERIF,style,size);
		return font.createGlyphVector(new FontRenderContext(null,true,true),s).getOutline();
	}
	/**
	 * The outline drawn: geometry(), except for a text shape whose text the stack's own translations have in HyperZebra's
	 * language (StackShown.shapeText: Languages/&lt;tag&gt;.po, line by line as a field's). Only the drawing changes, as for a
	 * field: the shape keeps its text and its rectangle, and geometry() stays its own lettering (converted to a path, made
	 * a 3D model or a physics body, edited) as it is in every language. The translation is lettered at the original's size
	 * and stretch (the scale that makes the original's glyphs fill the rectangle), smaller to fit inside the rectangle when
	 * it is longer or taller, and centred in it: it never reaches beyond the rectangle, so the view, its padding and the
	 * hits (the whole rectangle) stay the shape's.
	 */
	Shape drawnGeometry(){
		String shown=kind.equals("text")&&scene3d==null?StackShown.shapeText(this):null;
		if(shown==null)return geometry();
		Shape glyph=glyphs(shown,true);Rectangle2D b=glyph.getBounds2D();
		if(b.isEmpty())return new Path2D.Double();
		Rectangle2D own=glyphs(text,false).getBounds2D();
		AffineTransform t=new AffineTransform();
		if(width>0&&height>0&&!own.isEmpty()){
			double sx=width/own.getWidth(),sy=height/own.getHeight();
			double fit=Math.min(1,Math.min(width/(b.getWidth()*sx),height/(b.getHeight()*sy)));
			sx*=fit;sy*=fit;
			t.translate((width-b.getWidth()*sx)/2,(height-b.getHeight()*sy)/2);
			t.scale(sx,sy);
		}
		t.translate(-b.getX(),-b.getY());
		return t.createTransformedShape(glyph);
	}
	private Shape parsedPath(){
		//移動・回転・ヒットテストでは経路の文字列は変わらない。
		//文字列の差分を見れば、スクリプトから直接pathDataを変えた場合も更新できる。
		if(parsedPath==null || !pathData.equals(parsedPathData)){
			parsedPath=ShapePath.parse(pathData);
			parsedPathData=pathData;
		}
		return parsedPath;
	}
	Rectangle2D naturalTextBounds(){return glyphs(text,false).getBounds2D();}
	void convertTextToBezier(){ UiHost.get().convertTextToBezier(this); }
	void setPath(Shape path){pathData=ShapePath.serialize(path);if(!kind.equals("motionPath"))kind="bezier";changed();repaintView();}
	/** OpenXTalk the fillGradient of a graphic: the whole array, or one key ("fillgradient[ramp]"): type, ramp, from, to. */
	String fillGradientText(String p){
		boolean on=gradientStart!=null&&gradientEnd!=null;
		String type=!on?"":radialGradient?"radial":"linear";
		StringBuilder ramp=new StringBuilder();
		if(on){
			float[] pos=rampPos!=null?rampPos:new float[]{0,1};
			Color[] colors=rampColors!=null?rampColors:new Color[]{gradientStart,gradientEnd};
			for(int i=0;i<pos.length;i++){
				if(i>0)ramp.append('\n');
				ramp.append(String.format(java.util.Locale.ROOT,"%.5f,%d,%d,%d",pos[i],colors[i].getRed(),colors[i].getGreen(),colors[i].getBlue()));
				if(colors[i].getAlpha()<255)ramp.append(',').append(colors[i].getAlpha());
			}
		}
		String from=on?Math.round(left+gradientX1*width)+","+Math.round(top+gradientY1*height):"";
		String to=on?Math.round(left+gradientX2*width)+","+Math.round(top+gradientY2*height):"";
		int open=p.indexOf('[');
		if(open<0){
			java.util.LinkedHashMap<String,String> map=new java.util.LinkedHashMap<>();
			if(on){map.put("type",type);map.put("ramp",ramp.toString());map.put("from",from);map.put("to",to);}
			return TalkCollection.encodeDictionary(map);
		}
		switch(p.substring(open+1,p.length()-1).toLowerCase()){
			case "type":return type;
			case "ramp":return ramp.toString();
			case "from":return from;
			case "to":return to;
			default:return "";
		}
	}
	/** set the fillGradient of graphic X to an array, or set the fillGradient["ramp"] of graphic X to text. Stops beyond the ends are kept. */
	void setFillGradient(String p,String value) throws xTalkException {
		int open=p.indexOf('[');
		if(open<0){
			if(value.trim().isEmpty()||value.trim().equalsIgnoreCase("none")){gradientStart=null;gradientEnd=null;rampPos=null;rampColors=null;repaintView();return;}
			TalkCollection all=TalkCollection.decode(value);
			if(all.entries==null)throw new xTalkException("fillGradient requires an array");
			for(java.util.Map.Entry<String,String> e:all.entries.entrySet())setFillGradientKey(e.getKey().toLowerCase(),e.getValue());
		}else setFillGradientKey(p.substring(open+1,p.length()-1).toLowerCase(),value);
		changed();repaintView();
	}
	private void setFillGradientKey(String key,String value) throws xTalkException {
		String v=value.trim();
		boolean had=gradientStart!=null&&gradientEnd!=null;
		if(!had&&!key.equals("ramp")){gradientStart=fillColor!=null?fillColor:Color.WHITE;gradientEnd=Color.BLACK;had=true;}
		switch(key){
			case "type"->{
				boolean radial=v.equalsIgnoreCase("radial");
				if(!radial&&!v.equalsIgnoreCase("linear")&&!v.isEmpty()&&!v.equalsIgnoreCase("none")){/* conical, spiral, diamond, xy, sqrtxy: drawn as linear here */}
				if(radial!=radialGradient||!had){
					radialGradient=radial;
					if(radial){gradientX1=0.5f;gradientY1=0.5f;gradientX2=0.5f;gradientY2=0;}else{gradientX1=0.5f;gradientY1=0;gradientX2=0.5f;gradientY2=1;}
				}
			}
			case "ramp"->{
				java.util.ArrayList<float[]> stops=new java.util.ArrayList<>();
				java.util.ArrayList<Color> colors=new java.util.ArrayList<>();
				for(String line:v.split("\\r?\\n|\\r")){
					if(line.isBlank())continue;
					String[] f=line.trim().split("\\s*,\\s*");
					if(f.length<4)throw new xTalkException("Each fillGradient ramp line must be \"position,red,green,blue[,alpha]\"");
					try{
						float pos=Math.max(0,Math.min(1,Float.parseFloat(f[0])));
						int a=f.length>4?Integer.parseInt(f[4]):255;
						Color c=new Color(clamp255(f[1]),clamp255(f[2]),clamp255(f[3]),Math.max(0,Math.min(255,a)));
						int at=stops.size();
						while(at>0&&stops.get(at-1)[0]>pos)at--;
						stops.add(at,new float[]{pos});colors.add(at,c);
					}catch(NumberFormatException e){throw new xTalkException("Each fillGradient ramp line must be \"position,red,green,blue[,alpha]\"");}
				}
				if(stops.isEmpty()){gradientStart=null;gradientEnd=null;rampPos=null;rampColors=null;return;}
				if(stops.size()==1){stops.add(new float[]{1});colors.add(colors.get(0));}
				if(!had){radialGradient=false;gradientX1=0.5f;gradientY1=0;gradientX2=0.5f;gradientY2=1;}
				// the paints need strictly increasing positions
				float last=-1;
				float[] pos=new float[stops.size()];
				for(int i=0;i<pos.length;i++){pos[i]=Math.max(stops.get(i)[0],last+(i>0?0.00001f:0));last=pos[i];}
				gradientStart=colors.get(0);gradientEnd=colors.get(colors.size()-1);
				rampPos=pos;rampColors=colors.toArray(new Color[0]);
			}
			case "from","to"->{
				String[] xy=v.split("\\s*,\\s*");
				if(xy.length!=2)throw new xTalkException("fillGradient {0} requires a point such as 100,200",key);
				try{
					float x=(Float.parseFloat(xy[0])-left)/Math.max(1,width),y=(Float.parseFloat(xy[1])-top)/Math.max(1,height);
					if(key.equals("from")){gradientX1=x;gradientY1=y;}else{gradientX2=x;gradientY2=y;}
				}catch(NumberFormatException e){throw new xTalkException("fillGradient {0} requires a point such as 100,200",key);}
			}
			default->{/* quality, repeat, mirror, wrap, via: not drawn here */}
		}
	}
	private static int clamp255(String s){return Math.max(0,Math.min(255,Math.round(Float.parseFloat(s))));}
	/** OpenXTalk imageData (4 bytes a pixel: 0, red, green, blue) or alphaData (1 byte a pixel) of the picture, as a byte string. */
	String imagePixels(boolean alpha){
		BufferedImage img=scene3d!=null?scene3d.drawnPicture():texturePng==null?null:TalkBinary.image(texturePng); // (a scene3D: the picture it draws now)
		if(img==null)return "";
		int w=img.getWidth(),h=img.getHeight(),n=alpha?1:4;
		byte[] out=new byte[w*h*n];
		int at=0;
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			int argb=img.getRGB(x,y);
			if(alpha)out[at++]=(byte)(argb>>>24);
			else{out[at++]=0;out[at++]=(byte)(argb>>16);out[at++]=(byte)(argb>>8);out[at++]=(byte)argb;}
		}
		return TalkBinary.string(out);
	}
	/** set the imageData / alphaData: the pixels of the picture's own size (or, for a picture with none, of the shape's rect). */
	void setImagePixels(String data,boolean alpha) throws xTalkException {
		byte[] b=TalkBinary.bytes(data);
		BufferedImage old=texturePng==null?null:TalkBinary.image(texturePng);
		int n=alpha?1:4,w=0,h=0;
		if(old!=null&&old.getWidth()*old.getHeight()*n==b.length){w=old.getWidth();h=old.getHeight();}
		else{
			int rw=Math.max(1,Math.round(width)),rh=Math.max(1,Math.round(height));
			if(rw*rh*n==b.length){w=rw;h=rh;}
			else throw new xTalkException("The {0} needs {1} bytes for each pixel of the image", alpha?"alphaData":"imageData", Integer.toString(n));
		}
		BufferedImage img=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
		boolean keep=old!=null&&old.getWidth()==w&&old.getHeight()==h;
		int at=0;
		for(int y=0;y<h;y++)for(int x=0;x<w;x++){
			int prev=keep?old.getRGB(x,y):0xFF000000;
			int argb;
			if(alpha)argb=((b[at++]&255)<<24)|(prev&0xFFFFFF);
			else{at++;argb=(prev&0xFF000000)|((b[at]&255)<<16)|((b[at+1]&255)<<8)|(b[at+2]&255);at+=3;}
			img.setRGB(x,y,argb);
		}
		byte[] png=UiHost.get().encodePng(img);
		if(png==null)throw new xTalkException("Cannot make the picture");
		setTexture(png);
		stretchTexture=true;
	}
	void setTexture(byte[] png){texturePng=png;textureCache=null;changed();repaintView();}
	void setTopLeft(int x,int y){if(x==left&&y==top)return;left=x;top=y;changed();moveView();}
	/** A fade needs no new picture of the shape: only its drawing is repeated. */
	void setOpacityValue(float value){
		float v=Math.max(0,Math.min(1,value));if(v==opacity)return;
		boolean visibleBefore=opacity<1;opacity=v;changed();
		if(view==null)return;
		UiHost.get().shapeViewFaded(this, visibleBefore);
	}
	void setSize(int w,int h){
		w=Math.max(1,w);h=Math.max(1,h);
		if(!pathData.isEmpty()&&width>0&&height>0&&(w!=width||h!=height))
			pathData=ShapePath.serialize(AffineTransform.getScaleInstance((double)w/width,(double)h/height).createTransformedShape(ShapePath.parse(pathData)));
		width=w;height=h;changed();updateView();
	}
	@Override public void setVisible(boolean visible){super.setVisible(visible);if(view!=null)UiHost.get().shapeViewVisible(this);}
	/** Its panel was shown or hidden, or it joined or left one. */
	@Override void applyShown(){ UiHost.get().applyShown(this); }
	void changed(){revision++;partChanged();}
	/** Counts the changes of the shape (changed, updateView): ShapeView.picture is good while it stays. */
	transient int revision;
	/** An angle in degrees as -180 (exclusive) to 180. */
	static float normalizeAngle(double degrees){double a=degrees%360;if(a<=-180)a+=360;if(a>180)a-=360;return (float)a;}
	/** Shape coordinates to the rotated drawing (identity when not rotated). */
	AffineTransform rotationTransform(){return AffineTransform.getRotateInstance(Math.toRadians(rotation),width/2.0,height/2.0);}
	/** The rotated rectangle in card coordinates: the selection frame. */
	Shape frame(){AffineTransform t=AffineTransform.getTranslateInstance(left,top);t.concatenate(rotationTransform());return t.createTransformedShape(new Rectangle2D.Double(0,0,width,height));}
	int padding(){float pad=Math.max(8,strokeWidth);
		// A rotated shape reaches beyond its rectangle by up to half the diagonal less half the shorter side.
		if(rotation%360!=0)pad+=(float)((Math.hypot(width,height)-Math.min(width,height))/2);for(Outline o:outlines)pad=Math.max(pad,o.width);for(Shadow s:shadows)pad=Math.max(pad,Math.max(Math.abs(s.dx),Math.abs(s.dy))+Math.max(0,s.spread)+s.blur*3+8);pad+=UiHost.get().svgFilterPadding(svgFilter);return Math.max(12,(int)Math.ceil(pad));}
	void build(){ UiHost.get().build(this); }
	/** After a change of the drawing: the view's bounds and its cached picture. */
	void updateView(){
		revision++;
		if(view==null)return;
		if(scene3d!=null){
			// a 3D scene changes with every node a script moves (hundreds a frame when a script moves many cubes): one redraw on the
			// event thread for all of them, not a picture dropped, a setBounds and a repaint from the script's thread each
			// time (that flickered and left parts white)
			Host.get().runOnEDTSoon(this,Host.EDT_PICTURE,()->{ if(view!=null)UiHost.get().shapeViewUpdated(this); });
			return;
		}
		UiHost.get().shapeViewUpdated(this);
	}
	void moveView(){ UiHost.get().moveView(this); }
	void repaintView(){updateView();}
	/** The fill and stroke a timeline gives the shape now ({fill, stroke} ARGB, -1 = its own), or null. */
	long[] animatedColours(){return parent==null?null:AnimationSession.colours(this);}
	/** What the shape's picture depends on beyond its own properties: the timeline's colours ("" when none). */
	String animatedColourKey(){long[] c=animatedColours();return c==null?"":c[0]+","+c[1];}
	/** What the shape's picture depends on beyond its own properties and revision: the timeline's colours and, for a text shape,
	 *  the translation it draws (StackShown.shapeText: the language, the stack's catalogs or the tool chosen changed). */
	String lookKey(){String c=animatedColourKey();String shown=kind.equals("text")?StackShown.shapeText(this):null;return shown==null?c:c+"|"+shown;}
	private Paint fillPaint(){return fillPaint(null);}
	private Paint fillPaint(long[] animated){
		// A timeline's fill colour takes the place of the shape's fill, gradient and texture alike.
		if(animated!=null&&animated[0]>=0)return Timeline.colour(animated[0]);
		if(texturePng!=null){
			try{if(textureCache==null)textureCache=UiHost.get().shapeTexture(texturePng);
				if(textureCache!=null)return new TexturePaint(textureCache,new Rectangle2D.Double(0,0,textureCache.getWidth(),textureCache.getHeight()));}
			catch(Exception ignored){}
		}
		if(gradientStart!=null&&gradientEnd!=null){
			float[] stops=rampPos!=null?rampPos:new float[]{0,1};
			Color[] colors=rampColors!=null?rampColors:new Color[]{gradientStart,gradientEnd};
			if(radialGradient){float cx=Math.max(0,Math.min(width,gradientX1*width)),cy=Math.max(0,Math.min(height,gradientY1*height));float radius=Math.max(1,gradientX2*Math.max(width,height));return new java.awt.RadialGradientPaint(cx,cy,radius,stops,colors);}
			float x1=gradientX1*width,y1=gradientY1*height,x2=gradientX2*width,y2=gradientY2*height;
			if(x1==x2&&y1==y2)x2=x1+1;
			return new java.awt.LinearGradientPaint(x1,y1,x2,y2,stops,colors);
		}
		return fillColor;
	}
	/** Filters, blurred shadows and translucency are slow to draw: the view keeps such a shape's picture until it changes. */
	boolean costly(){
		if(opacity<1||UiHost.get().svgFilterActive(svgFilter))return true;
		for(Shadow s:shadows)if(s.blur>0)return true;
		return false;
	}
	void render(Graphics2D g){
		if(opacity>=1){renderOpaque(g);return;}
		if(opacity<=0)return;
		// Drawn apart and then faded as a whole, so the fill does not show the stroke and outlines through it.
		int pad=padding();double scale=Math.max(1,Math.min(4,Math.abs(g.getTransform().getScaleX())));
		int w=(int)Math.ceil((width+2*pad)*scale),h=(int)Math.ceil((height+2*pad)*scale);
		if(w<=0||h<=0||(long)w*h>16_000_000){renderOpaque(g);return;}
		BufferedImage faded=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);Graphics2D lg=faded.createGraphics();
		lg.scale(scale,scale);lg.translate(pad,pad);renderOpaque(lg);lg.dispose();
		Graphics2D fg=(Graphics2D)g.create();fg.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER,opacity));
		fg.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_BILINEAR);
		fg.translate(-pad,-pad);fg.scale(1/scale,1/scale);fg.drawImage(faded,0,0,null);fg.dispose();
	}
	void renderOpaque(Graphics2D g){
		if(UiHost.get().svgFilterActive(svgFilter)){
			// Rotated before filtering, so filter shadows and offsets keep their direction on the card.
			Rectangle2D bounds=rotationTransform().createTransformedShape(drawnGeometry().getBounds2D()).getBounds2D();int pad=padding();
			int x=Math.min(0,(int)Math.floor(bounds.getX()))-pad,y=Math.min(0,(int)Math.floor(bounds.getY()))-pad;
			int w=Math.max(width,(int)Math.ceil(bounds.getMaxX()))-x+pad,h=Math.max(height,(int)Math.ceil(bounds.getMaxY()))-y+pad;
			if(w>0&&h>0&&(long)w*h<=12_000_000){
				BufferedImage source=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);Graphics2D local=source.createGraphics();local.translate(-x,-y);local.transform(rotationTransform());renderPlain(local);local.dispose();
				g.drawImage(UiHost.get().applySvgFilter(svgFilter,source),x,y,null);return;
			}
		}
		Graphics2D rotated=(Graphics2D)g.create();rotated.transform(rotationTransform());renderPlain(rotated);rotated.dispose();
	}
	private void renderPlain(Graphics2D g){
		BufferedImage frame=spriteFrame;
		if(frame!=null){g.setRenderingHint(RenderingHints.KEY_INTERPOLATION,RenderingHints.VALUE_INTERPOLATION_NEAREST_NEIGHBOR);g.drawImage(frame,0,0,width,height,null);return;}
		if(scene3d!=null){scene3d.paint(g);return;}
		Shape shape=drawnGeometry();
		g.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);
		// Shadows fall the same way on the card whatever the rotation: their offset is turned back into shape coordinates.
		double r=Math.toRadians(rotation),cos=Math.cos(r),sin=Math.sin(r);
		for(Shadow shadow:shadows)renderShadow(g,shape,shadow,(float)(shadow.dx*cos+shadow.dy*sin),(float)(-shadow.dx*sin+shadow.dy*cos));
		for(int i=outlines.size()-1;i>=0;i--){Outline o=outlines.get(i);if(o.color==null||o.width<=0)continue;g.setColor(o.color);g.setStroke(new BasicStroke(Math.max(0.1f,o.width)*2,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(shape);}
		long[] animated=animatedColours();
		Paint paint=fillPaint(animated);
		boolean ownFill=animated==null||animated[0]<0;
		if(ownFill&&stretchTexture&&textureCache!=null){Shape oldClip=g.getClip();g.clip(shape);g.drawImage(textureCache,0,0,width,height,null);g.setClip(oldClip);}
		else if(paint!=null){g.setPaint(paint);g.fill(shape);}
		Color stroke=animated!=null&&animated[1]>=0?Timeline.colour(animated[1]):strokeColor;
		if(stroke!=null&&strokeWidth>0){g.setColor(stroke);g.setStroke(new BasicStroke(strokeWidth,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND));g.draw(shape);}
	}
	private static void renderShadow(Graphics2D g,Shape shape,Shadow shadow,float dx,float dy){
		if(shadow.color==null)return;
		if(shadow.spread>0){
			// Filled and stroked as one area, so a translucent shadow does not darken where the two overlap.
			java.awt.geom.Area area=new java.awt.geom.Area(shape);area.add(new java.awt.geom.Area(new BasicStroke(shadow.spread*2,BasicStroke.CAP_ROUND,BasicStroke.JOIN_ROUND).createStrokedShape(shape)));shape=area;
		}
		if(shadow.blur<=0){Graphics2D sg=(Graphics2D)g.create();sg.translate(dx,dy);sg.setColor(shadow.color);sg.fill(shape);sg.dispose();return;}
		Rectangle2D b=shape.getBounds2D();int radius=Math.min(64,Math.max(1,(int)Math.ceil(shadow.blur*2)));
		int x=(int)Math.floor(b.getX())-radius*2,y=(int)Math.floor(b.getY())-radius*2;
		int w=Math.max(1,(int)Math.ceil(b.getMaxX())-x+radius*2),h=Math.max(1,(int)Math.ceil(b.getMaxY())-y+radius*2);
		if((long)w*h>12_000_000){Graphics2D sg=(Graphics2D)g.create();sg.translate(dx,dy);sg.setColor(shadow.color);sg.fill(shape);sg.dispose();return;}
		BufferedImage source=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);Graphics2D sg=source.createGraphics();sg.setRenderingHint(RenderingHints.KEY_ANTIALIASING,RenderingHints.VALUE_ANTIALIAS_ON);sg.translate(-x,-y);sg.setColor(shadow.color);sg.fill(shape);sg.dispose();
		float[] weights=new float[radius*2+1];float sum=0,sigma=Math.max(0.5f,shadow.blur);
		for(int i=-radius;i<=radius;i++){float weight=(float)Math.exp(-(i*i)/(2*sigma*sigma));weights[i+radius]=weight;sum+=weight;}
		for(int i=0;i<weights.length;i++)weights[i]/=sum;
		java.awt.image.ConvolveOp horizontal=new java.awt.image.ConvolveOp(new java.awt.image.Kernel(weights.length,1,weights),java.awt.image.ConvolveOp.EDGE_NO_OP,null);
		java.awt.image.ConvolveOp vertical=new java.awt.image.ConvolveOp(new java.awt.image.Kernel(1,weights.length,weights),java.awt.image.ConvolveOp.EDGE_NO_OP,null);
		BufferedImage tmp=horizontal.filter(source,null),blurred=vertical.filter(tmp,null);
		g.drawImage(blurred,Math.round(x+dx),Math.round(y+dy),null);
	}
	/**
	 * Whether a point (shape coordinates, 0,0 at the top left) is on what the shape paints: its fill (a transparent one too; "none"
	 * lets clicks through), its stroke and outlines, at least 6 px wide so thin lines can be clicked. A text shape takes its whole
	 * rectangle, so the gaps between the letters count.
	 */
	boolean hits(double x,double y){ return UiHost.get().hits(this, x, y); }
	/** {@link #hits} for a visible shape, in card coordinates. */
	boolean hitsCard(int x,int y){return !pathGuide&&isShown()&&hits(x-left,y-top);}
	static final class ShapeView extends JComponent {
		final OShape shape;
		ShapeView(OShape shape){this.shape=shape;setOpaque(false);addMouseListener(GShape.gui);addMouseMotionListener(GShape.gui);addMouseWheelListener(GShape.gui::wheel);}
		// Authoring input belongs to ShapeTool (its overlay lies above every shape) and painting to the paint tools. With the browse
		// tool a shape is a part that takes the clicks on what it paints; elsewhere they reach the card and parts beneath it.
		@Override public boolean contains(int x,int y){
			if(shape.pathGuide||!GShape.receivesMouse())return false;
			double scale=Host.get().scale();int pad=shape.padding();
			return shape.hits(x/scale-pad,y/scale-pad);
		}
		/**
		 * What a 3D scene's picture depends on beyond the shape's revision (which only scripts and the editors bump): a playing
		 * timeline that moves its camera, its nodes or its look where they are drawn (Scene3DPart.revisionNow: Camera3DTrack and
		 * Node3DTrack.liveKey) and an asynchronous renderer's new pictures (frameGeneration). 0 for every other shape. The
		 * view's kept pictures are for this too: else a camera flown by a timeline stood still on the desktop (MUSIC-VIDEO-
		 * SAMPLE-SPEC-ja.md 段階 5), drawn again only when a script touched the scene.
		 */
		private long live(){ return shape.scene3d==null?0:(long)shape.scene3d.revisionNow()*31+Scene3DPart.frameGeneration; }
		/** The drawn shape for costly() shapes; OShape.updateView drops it. */
		BufferedImage cache;
		private String cacheColours="";
		private long cacheLive;
		/** True when the shape is costly only because it is translucent: its picture is kept opaque and faded as it is drawn, so a fade needs no redraw. */
		boolean fadeOnly(){
			if(shape.opacity>=1||shape.svgFilter!=null&&!shape.svgFilter.primitives.isEmpty())return false;
			for(Shadow s:shape.shadows)if(s.blur>0)return false;
			return true;
		}
		/** Painting the shape alone into its picture for its blendingMode */
		private boolean blendPass;
		@Override protected void paintComponent(Graphics g){
			if(shape.pathGuide&&!ShapeTool.active())return;
			// its blendingMode over the card (add, multiply, screen …): the shape painted whole into a picture, then put over what
			// is under it pixel by pixel (BlendComposite: the same as the card renderer, an exported movie and the browser)
			if(!blendPass&&BlendModes.drawn(shape.blendMode)&&getWidth()>0&&getHeight()>0&&g instanceof Graphics2D g2){
				double density=Math.max(1,Math.abs(g2.getTransform().getScaleX()));
				int w=getWidth(),h=getHeight();
				BufferedImage picture=new BufferedImage((int)Math.ceil(w*density),(int)Math.ceil(h*density),BufferedImage.TYPE_INT_ARGB);
				Graphics2D pg=picture.createGraphics();
				pg.scale(density,density);
				blendPass=true;
				try{paintComponent(pg);}finally{blendPass=false;pg.dispose();}
				Graphics2D bg=(Graphics2D)g.create();
				try{bg.setComposite(new BlendComposite(shape.blendMode,1f));bg.drawImage(picture,0,0,w,h,null);}finally{bg.dispose();}
				return;
			}
			if(!shape.costly()){cache=null;paintKept((Graphics2D)g);return;}
			boolean fade=fadeOnly();
			String colours=shape.lookKey();
			long live=live();
			if(cache==null||cache.getWidth()!=getWidth()||cache.getHeight()!=getHeight()||!colours.equals(cacheColours)||cacheLive!=live){
				cacheColours=colours;cacheLive=live;
				if(getWidth()<=0||getHeight()<=0)return;
				cache=new BufferedImage(getWidth(),getHeight(),BufferedImage.TYPE_INT_ARGB);
				Graphics2D cg=cache.createGraphics();paintShape(cg,fade);cg.dispose();
			}
			if(!fade){g.drawImage(cache,0,0,null);return;}
			if(shape.opacity<=0)return;
			Graphics2D fg=(Graphics2D)g.create();fg.setComposite(java.awt.AlphaComposite.getInstance(java.awt.AlphaComposite.SRC_OVER,shape.opacity));
			fg.drawImage(cache,0,0,null);fg.dispose();
		}
		/**
		 * The view as painted, for drawing it faded by an animation, cut down to what it paints (pictureX/Y = where that is in the
		 * view): the padding round a small shape is most of its view, and a rotated or scaled picture costs by its pixels.
		 * OShape.updateView and fades drop it. null when the view paints nothing.
		 */
		BufferedImage picture;
		int pictureX,pictureY;
		private boolean pictureGuide;
		private int pictureW=-1,pictureH=-1,pictureRevision;
		private String pictureColours="";
		private long pictureLive;
		BufferedImage picture(){
			boolean guide=ShapeTool.active();
			int w=getWidth(),h=getHeight();
			String colours=shape.lookKey();
			long live=live();
			if(pictureW!=w||pictureH!=h||pictureGuide!=guide||pictureRevision!=shape.revision||!colours.equals(pictureColours)||pictureLive!=live){
				pictureW=w;pictureH=h;pictureGuide=guide;pictureRevision=shape.revision;pictureColours=colours;pictureLive=live;picture=null;pictureX=pictureY=0;
				if(w<=0||h<=0){pictureW=-1;return null;}
				BufferedImage full=new BufferedImage(w,h,BufferedImage.TYPE_INT_ARGB);
				Graphics2D pg=full.createGraphics();try{paint(pg);}finally{pg.dispose();}
				int[] px=((java.awt.image.DataBufferInt)full.getRaster().getDataBuffer()).getData();
				int l=w,t=h,r=-1,b=-1;
				for(int y=0;y<h;y++)for(int x=0,i=y*w;x<w;x++,i++)if(px[i]>>>24!=0){if(x<l)l=x;if(x>r)r=x;if(y<t)t=y;b=y;}
				if(r<0)return null;
				if(l==0&&t==0&&r==w-1&&b==h-1)picture=full;
				else{
					picture=new BufferedImage(r-l+1,b-t+1,BufferedImage.TYPE_INT_ARGB);
					Graphics2D cg=picture.createGraphics();cg.setComposite(java.awt.AlphaComposite.Src);cg.drawImage(full,-l,-t,null);cg.dispose();
					pictureX=l;pictureY=t;
				}
			}
			return picture;
		}
		/**
		 * A shape drawn the same again (moved, or painted under something that moved) is copied from the picture of its last
		 * drawing, at the screen's own resolution (the second time it is drawn the same): a game's terrain, a map
		 * layer, a sprite with outlines, antialiased by Marlin in software each frame before. The picture is for this revision,
		 * size, scale and timeline colours (OShape.updateView bumps the revision for anything that changes the drawing), and the
		 * memory is the collector's to take back (SoftReference).
		 */
		private java.lang.ref.SoftReference<BufferedImage> kept;
		private int keptRevision=-1,keptW,keptH,drawnRevision=-1;
		private double keptSx,keptSy;
		private String keptColours="";
		private long drawnNanos,keptLive,drawnLive;
		/** -Dhz.shape.keep=false: always drawn */
		static final boolean KEEP=!"false".equals(System.getProperty("hz.shape.keep"));
		static final long KEEP_AFTER_NANOS=Long.getLong("hz.shape.keepafter",0)*1000; //µs a drawing must take to be kept (-Dhz.shape.keepafter)
		static final long KEEP_MAX_PIXELS=4_000_000;
		private void paintKept(Graphics2D g){
			java.awt.geom.AffineTransform t=g.getTransform();
			double sx=t.getScaleX(),sy=t.getScaleY();
			int w=getWidth(),h=getHeight();
			String colours=shape.lookKey();
			boolean plain=t.getShearX()==0&&t.getShearY()==0&&sx>0&&sy>0;
			long live=live();
			BufferedImage picture=kept==null?null:kept.get();
			if(picture!=null&&plain&&keptRevision==shape.revision&&keptLive==live&&keptW==w&&keptH==h&&keptSx==sx&&keptSy==sy&&colours.equals(keptColours)){
				Graphics2D pg=(Graphics2D)g.create();
				try{pg.scale(1/sx,1/sy);pg.drawImage(picture,0,0,null);}finally{pg.dispose();}
				return;
			}
			kept=null;
			long pw=(long)Math.ceil(w*sx),ph=(long)Math.ceil(h*sy);
			//drawn the same as last time, and slowly: keep a picture this time
			if(KEEP&&plain&&drawnRevision==shape.revision&&drawnLive==live&&drawnNanos>=KEEP_AFTER_NANOS&&pw>0&&ph>0&&pw*ph<=KEEP_MAX_PIXELS){
				picture=new BufferedImage((int)pw,(int)ph,BufferedImage.TYPE_INT_ARGB_PRE);
				Graphics2D cg=picture.createGraphics();
				try{cg.scale(sx,sy);paintShape(cg,false);}finally{cg.dispose();}
				kept=new java.lang.ref.SoftReference<BufferedImage>(picture);
				keptRevision=shape.revision;keptLive=live;keptW=w;keptH=h;keptSx=sx;keptSy=sy;keptColours=colours;
				Graphics2D pg=(Graphics2D)g.create();
				try{pg.scale(1/sx,1/sy);pg.drawImage(picture,0,0,null);}finally{pg.dispose();}
				return;
			}
			long t0=System.nanoTime();
			paintShape(g,false);
			drawnNanos=System.nanoTime()-t0;
			drawnRevision=shape.revision;drawnLive=live;
		}
		/** Forget picture() (the shape or its fade changed). */
		void dropPicture(){picture=null;pictureW=pictureH=-1;}
		private void paintShape(Graphics2D g,boolean unfaded){Graphics2D g2=(Graphics2D)g.create();double scale=Host.get().scale();int pad=shape.padding();g2.scale(scale,scale);g2.translate(pad,pad);if(unfaded)shape.renderOpaque(g2);else shape.render(g2);g2.dispose();}
	}
	static String hex(Color c){return c==null?"none":String.format("#%08X",c.getRGB());}
	static Color color(String s){if(s==null||s.isBlank()||s.equalsIgnoreCase("none"))return null;try{
		switch(s.toLowerCase()){
			case "black":return Color.BLACK;case "white":return Color.WHITE;case "red":return Color.RED;
			case "green":return Color.GREEN;case "blue":return Color.BLUE;case "yellow":return Color.YELLOW;
			case "gray":case "grey":return Color.GRAY;case "transparent":return new Color(0,0,0,0);
		}
		//OpenXTalk's "red,green,blue" (0-255; an optional fourth number is the alpha)
		if(s.indexOf(',')>0){String[] c=s.split(",");if(c.length==3||c.length==4){int[] v=new int[4];v[3]=255;for(int i=0;i<c.length;i++)v[i]=Math.max(0,Math.min(255,Integer.parseInt(c[i].trim())));return new Color(v[0],v[1],v[2],v[3]);}}
		if(s.startsWith("#")){String h=s.substring(1);if(h.length()==3)return new Color(Integer.parseInt(""+h.charAt(0)+h.charAt(0),16),Integer.parseInt(""+h.charAt(1)+h.charAt(1),16),Integer.parseInt(""+h.charAt(2)+h.charAt(2),16));
			if(h.length()==6)return new Color(Integer.parseInt(h,16));if(h.length()==8)return new Color((int)Long.parseLong(h,16),true);}
		return Color.decode(s);
	}catch(Exception e){return Color.BLACK;}}
	/*
	 * HyperTalk: what Shape Info edits, as properties (TUtil.getProperty / SetProperty ask here first).
	 * Colours are "#AARRGGBB" (a name, #RGB or #RRGGBB when set), "none" for no colour. Outlines are lines of
	 * "width,color" and shadows lines of "x,y,width,blur,color", in the order Shape Info lists them; the outline… and
	 * shadow… properties are the first of them (setting one adds it when there is none).
	 */
	static final String[] SCRIPT_PROPERTIES={"kind","textfont","textsize","textstyle","sides","polysides","roundradius",
		"gradientstart","gradientend","gradienttype","gradientangle","gradientpoints","texture","stretchtexture",
		"outlines","outlinewidth","outlinecolor","shadows","shadowoffset","shadowwidth","shadowblur","shadowcolor","filter","imagedata","alphadata","fillgradient"};
	/** The value of a shape property, or null when it is not one of these. */
	String scriptProperty(String p){
		Outline o=outlines.isEmpty()?null:outlines.get(0);Shadow s=shadows.isEmpty()?null:shadows.get(0);boolean gradient=gradientStart!=null&&gradientEnd!=null;
		if(p.startsWith("fillgradient"))return fillGradientText(p);
		return switch(p){
			case "kind"->kind;
			case "imagedata"->imagePixels(false);
			case "alphadata"->imagePixels(true);
			case "textfont"->fontFamily;
			case "textsize"->Integer.toString(fontSize);
			case "textstyle"->bold?"bold":"plain";
			case "sides","polysides"->Integer.toString(sides);
			case "roundradius"->num(roundRadius);
			case "gradientstart"->gradient?hex(gradientStart):"none";
			case "gradientend"->gradient?hex(gradientEnd):"none";
			case "gradienttype"->!gradient?"none":radialGradient?"radial":"linear";
			case "gradientangle"->num(Math.toDegrees(Math.atan2(gradientY2-gradientY1,gradientX2-gradientX1)));
			case "gradientpoints"->num(gradientX1)+","+num(gradientY1)+","+num(gradientX2)+","+num(gradientY2);
			case "texture"->texturePng==null?"":Base64.getEncoder().encodeToString(texturePng);
			case "stretchtexture"->Boolean.toString(stretchTexture);
			case "outlines"->{StringBuilder b=new StringBuilder();for(Outline e:outlines){if(b.length()>0)b.append('\n');b.append(num(e.width)).append(',').append(hex(e.color));}yield b.toString();}
			case "shadows"->{StringBuilder b=new StringBuilder();for(Shadow e:shadows){if(b.length()>0)b.append('\n');b.append(num(e.dx)).append(',').append(num(e.dy)).append(',').append(num(e.spread)).append(',').append(num(e.blur)).append(',').append(hex(e.color));}yield b.toString();}
			case "outlinewidth"->o==null?"0":num(o.width);
			case "outlinecolor"->o==null?"none":hex(o.color);
			case "shadowoffset"->s==null?"0,0":num(s.dx)+","+num(s.dy);
			case "shadowwidth"->s==null?"0":num(s.spread);
			case "shadowblur"->s==null?"0":num(s.blur);
			case "shadowcolor"->s==null?"none":hex(s.color);
			case "filter"->UiHost.get().svgFilterText(svgFilter);
			default->null;
		};
	}
	/** Sets a shape property; false when it is not one of these. */
	boolean setScriptProperty(String p,String value) throws xTalkException {
		String v=value.trim();
		if(p.startsWith("fillgradient")){setFillGradient(p,value);return true;}
		switch(p){
			case "kind"->setKind(v);
			case "imagedata"->setImagePixels(value,false);
			case "alphadata"->setImagePixels(value,true);
			case "textfont"->{if(v.isEmpty())throw new xTalkException("textFont requires a font name");fontFamily=v;fitText();}
			case "textsize"->{int size=(int)number(p,v);if(size<1)throw new xTalkException("textSize must be at least 1");fontSize=size;fitText();}
			case "textstyle"->{String l=v.toLowerCase();if(!l.matches("(plain|bold)?(\\s*,\\s*(plain|bold))*"))throw new xTalkException("A shape's textStyle must be bold or plain");bold=l.contains("bold");fitText();}
			case "roundradius"->{float r=number(p,v);if(r<0)throw new xTalkException("roundRadius must not be negative");roundRadius=r;}
			case "sides","polysides"->{int n=(int)number(p,v);if(n<3||n>100)throw new xTalkException("sides must be between 3 and 100");sides=n;}
			case "gradientstart","gradientend"->{
				Color c=color(v);
				if(c==null){gradientStart=null;gradientEnd=null;break;}
				if(gradientStart==null||gradientEnd==null){gradientStart=fillColor!=null?fillColor:Color.WHITE;gradientEnd=Color.BLACK;}
				rampPos=null;rampColors=null;
				if(p.equals("gradientstart"))gradientStart=c;else gradientEnd=c;
			}
			case "gradienttype"->{
				String l=v.toLowerCase();
				if(l.equals("none")||l.isEmpty()){gradientStart=null;gradientEnd=null;break;}
				if(!l.equals("linear")&&!l.equals("radial"))throw new xTalkException("gradientType must be linear, radial or none");
				boolean radial=l.equals("radial"),had=gradientStart!=null&&gradientEnd!=null;
				if(!had){gradientStart=fillColor!=null?fillColor:Color.WHITE;gradientEnd=Color.BLACK;}
				// As Shape Info does: a radial gradient starts at the centre, a linear one runs left to right.
				if(!had||radial!=radialGradient){if(radial){gradientX1=0.5f;gradientY1=0.5f;gradientX2=0.5f;gradientY2=0;}else{gradientX1=0;gradientY1=0.5f;gradientX2=1;gradientY2=0.5f;}}
				radialGradient=radial;
			}
			case "gradientangle"->{double r=Math.toRadians(number(p,v)),dx=Math.cos(r)/2,dy=Math.sin(r)/2;gradientX1=(float)(0.5-dx);gradientY1=(float)(0.5-dy);gradientX2=(float)(0.5+dx);gradientY2=(float)(0.5+dy);}
			case "gradientpoints"->{float[] n=numbers(p,v,4,4);gradientX1=n[0];gradientY1=n[1];gradientX2=n[2];gradientY2=n[3];}
			case "texture"->{
				if(v.isEmpty()||v.equalsIgnoreCase("none")){setTexture(null);break;}
				byte[] png;try{png=Platform.get().decodeMimeBase64(v);}catch(IllegalArgumentException e){throw new xTalkException("texture requires a Base64 image such as PNG");}
				try{if(!UiHost.get().readableImage(png))throw new java.io.IOException();}catch(java.io.IOException e){throw new xTalkException("Cannot read the texture image");}
				setTexture(png);
			}
			case "stretchtexture"->{if(!v.equalsIgnoreCase("true")&&!v.equalsIgnoreCase("false"))throw new xTalkException("stretchTexture requires true or false");stretchTexture=Boolean.parseBoolean(v);}
			case "outlines"->{ArrayList<Outline> list=new ArrayList<>();for(String line:lines(v)){String[] i=items(line);if(i.length<1||i.length>2)throw new xTalkException("Each outlines line must be \"width,color\"");list.add(new Outline(Math.max(0,number(p,i[0])),i.length>1?color(i[1]):Color.BLACK));}outlines.clear();outlines.addAll(list);}
			case "shadows"->{ArrayList<Shadow> list=new ArrayList<>();for(String line:lines(v)){String[] i=items(line);if(i.length<2||i.length>5)throw new xTalkException("Each shadows line must be \"x,y,width,blur,color\"");
				list.add(new Shadow(number(p,i[0]),number(p,i[1]),i.length>3?Math.max(0,number(p,i[3])):0,i.length>2?Math.max(0,number(p,i[2])):0,i.length>4?color(i[4]):new Color(0,0,0,160)));}shadows.clear();shadows.addAll(list);}
			case "outlinewidth"->firstOutline().width=Math.max(0,number(p,v));
			case "outlinecolor"->firstOutline().color=color(v);
			case "shadowoffset"->{float[] n=numbers(p,v,2,2);Shadow s=firstShadow();s.dx=n[0];s.dy=n[1];}
			case "shadowwidth"->firstShadow().spread=Math.max(0,number(p,v));
			case "shadowblur"->firstShadow().blur=Math.max(0,number(p,v));
			case "shadowcolor"->firstShadow().color=color(v);
			case "filter"->svgFilter=v.isEmpty()||v.equalsIgnoreCase("none")?null:UiHost.get().svgFilterFromText(v);
			default->{return false;}
		}
		changed();updateView();return true;
	}
	private Outline firstOutline(){if(outlines.isEmpty())outlines.add(new Outline(0,Color.BLACK));return outlines.get(0);}
	private Shadow firstShadow(){if(shadows.isEmpty())shadows.add(new Shadow(0,0,0,0,new Color(0,0,0,160)));return shadows.get(0);}
	/** A text shape takes its new lettering's natural size, as when its text is set. */
	private void fitText(){ UiHost.get().fitText(this); }
	private void setKind(String value) throws xTalkException {
		String k=null;for(String known:new String[]{"rectangle","line","ellipse","regularPolygon","polygon","freehand","bezier","motionPath","text"})if(known.equalsIgnoreCase(value))k=known;
		if(k==null)throw new xTalkException("Shape type must be rectangle, line, ellipse, regularPolygon, polygon, freehand, bezier or motionPath");
		if(k.equals(kind))return;
		if(k.equals("text"))throw new xTalkException("Cannot change to a text shape");
		if(k.equals("rectangle")||k.equals("ellipse")||k.equals("regularPolygon")){pathData="";kind=k;return;}
		// The path kinds keep what is drawn: a shape without a path gets its outline as one (curves for bezier).
		UiHost.get().outlineAsPath(this, value, k);
		kind=k;
	}
	static String num(double v){ return UiHost.get().num(v); }
	private static float number(String property,String text) throws xTalkException {
		try{float v=Float.parseFloat(text.trim());if(Float.isFinite(v))return v;}catch(NumberFormatException ignored){}
		throw new xTalkException("{0} requires a number", property);
	}
	private static float[] numbers(String property,String text,int min,int max) throws xTalkException {
		String[] parts=items(text);if(parts.length<min||parts.length>max)throw new xTalkException("{0} requires {1} numbers", property, max);
		float[] out=new float[parts.length];for(int i=0;i<parts.length;i++)out[i]=number(property,parts[i]);return out;
	}
	private static String[] items(String line){String[] parts=line.split(",",-1);for(int i=0;i<parts.length;i++)parts[i]=parts[i].trim();return parts;}
	private static ArrayList<String> lines(String text){ArrayList<String> out=new ArrayList<>();for(String line:text.split("\r\n|\r|\n"))if(!line.isBlank())out.add(line);return out;}
	void writeXML(XmlOut out) throws XmlException {
		if(temporary)return; // (a script's part for the time the card is shown)
		XmlOut w=scene3d!=null?new LinedXmlOut(out):out; // (a 3D scene: one child a line, its nodes JSON in the git text form)
		w.writeStartElement("shape");
		attr(w,"id",id);attr(w,"name",name);if(panelId!=0)attr(w,"panel",panelId);if(behaviorId!=0)attr(w,"behavior",behaviorId);attr(w,"kind",kind);attr(w,"x",left);attr(w,"y",top);attr(w,"width",width);attr(w,"height",height);
		attr(w,"visible",getVisible());if(pathGuide)attr(w,"pathGuide",true);if(walkable)attr(w,"walkable",true);if(obstacle)attr(w,"obstacle",true);attr(w,"path",pathData);attr(w,"text",text);attr(w,"font",fontFamily);attr(w,"fontSize",fontSize);attr(w,"bold",bold);attr(w,"sides",sides);if(roundRadius>0)attr(w,"radius",roundRadius);
		attr(w,"fill",hex(fillColor));attr(w,"stroke",hex(strokeColor));attr(w,"strokeWidth",strokeWidth);
		attr(w,"stretchTexture",stretchTexture);
		if(opacity<1)attr(w,"opacity",opacity);
		if(blendMode!=BlendModes.COPY)attr(w,"blendingMode",BlendModes.name(blendMode));
		if(rotation!=0)attr(w,"rotation",rotation);
		if(parent instanceof OCardBase owner){owner.normalizeLayers();attr(w,"layer",layer);}
		if(gradientStart!=null&&gradientEnd!=null){attr(w,"gradientStart",hex(gradientStart));attr(w,"gradientEnd",hex(gradientEnd));attr(w,"gradientRadial",radialGradient);attr(w,"gradientX1",gradientX1);attr(w,"gradientY1",gradientY1);attr(w,"gradientX2",gradientX2);attr(w,"gradientY2",gradientY2);}
		XmlKeep.writeAttributes(w,keptAttrs);
		effects.writeXML(w,"effects");
		if(texturePng!=null){w.writeStartElement("texture");w.writeCharacters(Base64.getEncoder().encodeToString(texturePng));w.writeEndElement();}
		for(Outline o:outlines){w.writeEmptyElement("outline");attr(w,"width",o.width);attr(w,"color",hex(o.color));}
		for(Shadow s:shadows){w.writeEmptyElement("shadow");attr(w,"dx",s.dx);attr(w,"dy",s.dy);attr(w,"blur",s.blur);if(s.spread!=0)attr(w,"spread",s.spread);attr(w,"color",hex(s.color));}
		if(svgFilter!=null)UiHost.get().writeSvgFilter(svgFilter,w);
		if(scene3d!=null)scene3d.writeXML(w);
		writeUserProps(w);
		Part3DPlace.writeXML(this,w);
		if(scriptList!=null&&!String.join("",scriptList).isEmpty()){w.writeStartElement("script");w.writeCharacters(String.join("\n",scriptList));w.writeEndElement();}
		XmlKeep.write(w,keptXml,null);
		w.writeEndElement();
	}
	/** The attributes readXML reads: any other (a later HyperZebra's) goes into keptAttrs and back on save. */
	private static final java.util.Set<String> KNOWN_ATTRIBUTES=java.util.Set.of("id","name","panel","behavior","kind","x","y","width","height",
		"visible","pathGuide","walkable","obstacle","path","text","font","fontSize","bold","sides","radius","fill","stroke","strokeWidth","stretchTexture","opacity",
		"blendingMode","rotation","layer","gradientStart","gradientEnd","gradientRadial","gradientX1","gradientY1","gradientX2","gradientY2");
	/** Attributes a later HyperZebra wrote on this shape (XmlKeep), written back as they were. */
	java.util.List<String[]> keptAttrs;
	private static void attr(XmlOut w,String key,Object value) throws XmlException {w.writeAttribute(key,String.valueOf(value==null?"":value));}
	static OShape readXML(XmlIn r,OCardBase owner){
		OShape s=new OShape(owner,integer(r,"id",0));s.name=string(r,"name","");s.panelId=XMLRead.panelId(string(r,"panel","0"));s.behaviorId=XMLRead.panelId(string(r,"behavior","0"));s.kind=string(r,"kind","line");
		s.left=integer(r,"x",0);s.top=integer(r,"y",0);s.width=integer(r,"width",100);s.height=integer(r,"height",100);
		s.pathGuide=Boolean.parseBoolean(string(r,"pathGuide","false"));s.walkable="true".equals(string(r,"walkable",""));s.obstacle="true".equals(string(r,"obstacle",""));s.pathData=string(r,"path","");s.text=string(r,"text","");s.fontFamily=string(r,"font","SansSerif");s.fontSize=integer(r,"fontSize",64);s.bold=Boolean.parseBoolean(string(r,"bold","true"));s.sides=integer(r,"sides",5);s.roundRadius=decimal(r,"radius",0);
		s.fillColor=color(string(r,"fill","#FFFFFFFF"));s.strokeColor=color(string(r,"stroke","#FF000000"));s.strokeWidth=decimal(r,"strokeWidth",2);
		s.stretchTexture=Boolean.parseBoolean(string(r,"stretchTexture","false"));
		s.opacity=Math.max(0,Math.min(1,decimal(r,"opacity",1)));s.blendMode=BlendModes.read(string(r,"blendingMode","copy"));s.layer=integer(r,"layer",Integer.MAX_VALUE);s.rotation=decimal(r,"rotation",0);
		s.gradientStart=color(string(r,"gradientStart","none"));s.gradientEnd=color(string(r,"gradientEnd","none"));s.radialGradient=Boolean.parseBoolean(string(r,"gradientRadial","false"));
		s.gradientX1=decimal(r,"gradientX1",0);s.gradientY1=decimal(r,"gradientY1",0);s.gradientX2=decimal(r,"gradientX2",1);s.gradientY2=decimal(r,"gradientY2",0);
		boolean visible=Boolean.parseBoolean(string(r,"visible","true"));
		s.keptAttrs=XmlKeep.unknownAttributes(r,KNOWN_ATTRIBUTES);
		try{while(r.hasNext()){int event=r.next();if(event==XmlIn.START_ELEMENT){
			if(r.getLocalName().equals("effects"))s.effects=VisualEffects.readXML(r);
			else if(r.getLocalName().equals("texture"))s.texturePng=Base64.getDecoder().decode(r.getElementText());
			else if(r.getLocalName().equals("outline"))s.outlines.add(new Outline(decimal(r,"width",2),color(string(r,"color","#FF000000"))));
			else if(r.getLocalName().equals("shadow"))s.shadows.add(new Shadow(decimal(r,"dx",2),decimal(r,"dy",2),decimal(r,"blur",0),decimal(r,"spread",0),color(string(r,"color","#80000000"))));
			else if(r.getLocalName().equals("svgFilter"))s.svgFilter=UiHost.get().readSvgFilter(r);
			else if(r.getLocalName().equals("scene3d"))s.scene3d=Scene3DPart.readXML(r,s);
			else if(r.getLocalName().equals("userProps"))s.readUserProps(r);
			else if(r.getLocalName().equals("place3d"))s.place3d=Part3DPlace.readXML(r);
			else if(r.getLocalName().equals("script"))s.readScript(r.getElementText());
			else if(!r.getLocalName().equals("outline")&&!r.getLocalName().equals("shadow"))s.keptXml=XmlKeep.add(s.keptXml,r); // a later HyperZebra's: kept
		}else if(event==XmlIn.END_ELEMENT&&r.getLocalName().equals("shape"))break;}}
		catch(Exception ignored){}
		if(s.kind.equals("scene3d")&&s.scene3d==null)s.scene3d=new Scene3DPart(s);
		s.setVisible(visible);return s;
	}
	@SuppressWarnings("unchecked")
	private void readScript(String script){
		// Keep trailing empty lines, as buttons and fields do.
		scriptList.clear();for(String line:script.split("\n",-1))scriptList.add(line);
		stringList=new ArrayList[scriptList.size()];typeList=new ArrayList[scriptList.size()];
		handlerList=null;handlerLineList=null;wrapFlag=false;jit=null;HZ.scriptEpoch++;
	}
	private static String string(XmlIn r,String key,String fallback){String v=r.getAttributeValue(null,key);return v==null?fallback:v;}
	private static int integer(XmlIn r,String key,int fallback){try{return Integer.parseInt(string(r,key,""));}catch(Exception e){return fallback;}}
	private static float decimal(XmlIn r,String key,float fallback){try{return Float.parseFloat(string(r,key,""));}catch(Exception e){return fallback;}}
}
