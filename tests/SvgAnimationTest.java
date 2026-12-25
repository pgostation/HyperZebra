import java.io.File;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/** SVG animations (SMIL and CSS) imported as card timeline motions: ShapeSvg.load + SvgAnimation. */
public class SvgAnimationTest {
	private static int checks;
	private static void check(boolean value,String message){if(!value)throw new AssertionError(message);checks++;}
	private static boolean near(double a,double b,double tolerance){return Math.abs(a-b)<=tolerance;}
	private static OCard card;

	private static ShapeSvg.Import load(String body) throws Exception {
		Path file=Files.createTempFile("hyperzebra-svg-animation-",".svg");
		try{
			Files.writeString(file,"<svg xmlns='http://www.w3.org/2000/svg' xmlns:xlink='http://www.w3.org/1999/xlink' width='200' height='200' viewBox='0 0 200 200'>"+body+"</svg>");
			return ShapeSvg.load(file.toFile(),card);
		}finally{Files.deleteIfExists(file);}
	}
	private static Timeline.Track track(ShapeSvg.Import in,int shape,Timeline.Property property){
		OShape s=in.shapes().get(shape);
		for(Show.Motion m:in.motions())if(m.track().property()==property&&m.track().target().id()==s.id)return m.track();
		return null;
	}
	private static Timeline.Key at(Timeline.Track track,int ms){return track.at(ms*1000L);}

	public static void main(String[] args) throws Exception {
		OStack stack=new OStack(null);card=new OCard(stack);card.bg=new OBackground(stack);stack.curCard=card;

		// Rotation about the centre: a rotation track only, repeating every 2 s.
		ShapeSvg.Import spin=load("<rect x='50' y='50' width='100' height='20' fill='red'>"
			+"<animateTransform attributeName='transform' type='rotate' from='0 100 60' to='360 100 60' dur='2s' repeatCount='indefinite'/></rect>");
		check(spin.shapes().size()==1&&spin.loop()&&spin.lengthMs()==2000,"indefinite rotation loops every 2 s: "+spin.lengthMs());
		Timeline.Track rotation=track(spin,0,Timeline.Property.ROTATION);
		check(rotation!=null&&near(at(rotation,500).x(),90,0.5)&&near(at(rotation,1000).x(),180,0.5)&&near(at(rotation,2000).x(),360,0.5),"rotation keys follow the angle");
		check(rotation.keys().size()<=4,"a steady turn needs few keys: "+rotation.keys().size());
		check(track(spin,0,Timeline.Property.POSITION)==null,"turning about the centre does not move it");

		// Rotation about another point moves the centre too: (100,10) turned 90° about (0,0) is (-10,100).
		ShapeSvg.Import orbit=load("<rect x='90' y='0' width='20' height='20'>"
			+"<animateTransform attributeName='transform' type='rotate' values='0;90' dur='1s' fill='freeze'/></rect>");
		check(!orbit.loop()&&orbit.lengthMs()==1000,"a finite animation plays once");
		Timeline.Key end=at(track(orbit,0,Timeline.Property.POSITION),1000);
		check(near(end.x(),-10,0.5)&&near(end.y(),100,0.5)&&near(at(track(orbit,0,Timeline.Property.ROTATION),1000).x(),90,0.5),"orbit: "+end);
		{	// the pose the player makes from the keys (AnimationSession.computeOwnPose) draws the corner (90,0) at (0,90)
			OShape s=orbit.shapes().get(0);double cx=s.left+s.width/2,cy=s.top+s.height/2;
			PartTransform pose=PartTransform.of(cx,cy,end.x()-cx,end.y()-cy,at(track(orbit,0,Timeline.Property.ROTATION),1000).x(),1,1);
			check(near(pose.px(90,0),0,0.5)&&near(pose.py(90,0),90,0.5)&&near(pose.px(110,20),-20,0.5)&&near(pose.py(110,20),110,0.5),"pose matches the SVG drawing");
		}
		check(near(at(track(orbit,0,Timeline.Property.POSITION),500).x(),100*Math.cos(Math.PI/4)-10*Math.sin(Math.PI/4),0.5),"orbit midway");

		// animateMotion along a path, CSS opacity, a growing circle (r from 0) with a colour animation, an unsupported dash animation.
		ShapeSvg.Import mixed=load("<style>.fade{animation:fade 1s linear infinite alternate}@keyframes fade{from{opacity:1}to{opacity:0}} .blue{fill:#0000ff}</style>"
			+"<circle cx='0' cy='0' r='5' class='fade blue'><animateMotion path='M 0 0 L 100 0' dur='1s' repeatCount='indefinite'/></circle>"
			+"<circle cx='100' cy='100' r='0'><animate attributeName='r' from='0' to='20' dur='1s' repeatCount='indefinite'/>"
			+"<animate attributeName='fill' values='red;blue' dur='1s' repeatCount='indefinite'/>"
			+"<animate attributeName='stroke-dashoffset' values='0;10' dur='1s' repeatCount='indefinite'/></circle>");
		check(mixed.shapes().size()==2&&mixed.loop()&&mixed.lengthMs()==2000,"loop of 1 s and 2 s (alternate) parts is 2 s: "+mixed.lengthMs());
		check(mixed.shapes().get(0).fillColor.getBlue()==255&&mixed.shapes().get(0).fillColor.getAlpha()==255,"class rule colours the shape; its animated opacity is not baked in");
		Timeline.Track path=track(mixed,0,Timeline.Property.POSITION);
		check(near(at(path,500).x(),50,0.5)&&near(at(path,500).y(),0,0.5)&&near(at(path,1500).x(),50,0.5),"motion path");
		Timeline.Track fade=track(mixed,0,Timeline.Property.OPACITY);
		check(near(at(fade,0).x(),100,1)&&near(at(fade,1000).x(),0,1)&&near(at(fade,1500).x(),50,1),"CSS opacity alternates");
		OShape grow=mixed.shapes().get(1);
		check(grow.width>=39&&grow.width<=42,"a circle growing from r 0 is imported at its largest: "+grow.width);
		Timeline.Track scale=track(mixed,1,Timeline.Property.SCALE);
		check(scale!=null&&near(at(scale,500).x(),50,1)&&near(at(scale,990).x(),99,1)&&near(at(scale,1000).x(),1,0.1),"radius animation becomes scale (and starts again)");
		check(at(track(mixed,1,Timeline.Property.OPACITY),0).x()==0,"scale 0 is shown as transparent");
		check(mixed.unsupported().containsKey("stroke-dashoffset")&&!mixed.unsupported().containsKey("fill"),"dash animation is reported, colour is not: "+mixed.unsupported());
		Timeline.Track red=track(mixed,1,Timeline.Property.FILL);
		check(red!=null&&Timeline.colour(at(red,0).x()).equals(java.awt.Color.RED)&&near(Timeline.colour(at(red,500).x()).getRed(),128,3)
			&&near(Timeline.colour(at(red,500).x()).getBlue(),128,3)&&near(Timeline.colour(at(red,990).x()).getBlue(),252,3),"SMIL fill colour goes red to blue");

		// Colours set on a group reach its shapes: CSS keyframes fill and fill-opacity, SMIL set of stroke, a gradient start.
		ShapeSvg.Import colours=load("<defs><linearGradient id='g'><stop offset='0' stop-color='#00ff00'/><stop offset='1' stop-color='blue'/></linearGradient></defs>"
			+"<style>.pulse{animation:pulse 2s linear infinite}@keyframes pulse{50%{fill:#ffffff;fill-opacity:0.5}}</style>"
			+"<g class='pulse' fill='#000000'><rect width='10' height='10'/><rect x='20' width='10' height='10' fill='red' stroke='none' stroke-width='2'>"
			+"<set attributeName='stroke' to='blue' begin='1s'/></rect></g>"
			+"<rect x='40' width='10' height='10' fill='url(#g)'><animate attributeName='fill' to='red' dur='1s' fill='freeze'/></rect>");
		Timeline.Track pulse=track(colours,0,Timeline.Property.FILL);
		check(pulse!=null&&(long)at(pulse,0).x()==0xFF000000L&&near(Timeline.colour(at(pulse,1000).x()).getRed(),255,2)&&near(Timeline.colour(at(pulse,1000).x()).getAlpha(),128,3),
			"CSS keyframes colour and fill-opacity inherited from the group: "+(pulse==null?null:pulse.keys()));
		Timeline.Track own=track(colours,1,Timeline.Property.FILL);
		check(own!=null&&((long)at(own,1000).x()&0xFFFFFF)==0xFF0000&&near((long)at(own,1000).x()>>>24,128,3),"a shape's own fill stays, the group's fill-opacity reaches it");
		Timeline.Track blue=track(colours,1,Timeline.Property.STROKE);
		check(blue!=null&&(at(blue,500).x()==0)&&Timeline.colour(at(blue,1500).x()).equals(java.awt.Color.BLUE),"set of stroke from none to blue at 1 s");
		Timeline.Track fromGradient=track(colours,2,Timeline.Property.FILL);
		check(fromGradient!=null&&Timeline.colour(at(fromGradient,0).x()).equals(java.awt.Color.GREEN)&&Timeline.colour(at(fromGradient,1000).x()).equals(java.awt.Color.RED),"to-animation from a gradient's first colour");

		// Frame by frame: hidden groups shown in turn by chained set elements; the loop is found from the chain.
		ShapeSvg.Import frames=load("<g display='none'><rect width='10' height='10'/><set id='a' attributeName='display' to='inline' begin='0s;b.end' dur='0.5s'/></g>"
			+"<g display='none'><rect x='20' width='10' height='10'/><set id='b' attributeName='display' to='inline' begin='a.end' dur='0.5s'/></g>");
		check(frames.shapes().size()==2&&!frames.shapes().get(0).getVisible(),"elements shown only by an animation are imported hidden");
		check(frames.loop()&&frames.lengthMs()==1000,"a chain of begins repeats: "+frames.lengthMs()+" "+frames.loop());
		Timeline.Track first=track(frames,0,Timeline.Property.VISIBLE),second=track(frames,1,Timeline.Property.VISIBLE);
		check(at(first,100).x()==1&&at(first,700).x()==0&&at(second,100).x()==0&&at(second,700).x()==1,"frames take turns");

		// CSS transform with transform-box: fill-box and a 50% origin; static CSS transforms place shapes.
		ShapeSvg.Import css=load("<style>#s{transform-box:fill-box;transform-origin:50% 50%;animation:turn 4s steps(4) infinite} @keyframes turn{to{transform:rotate(360deg)}} .moved{transform:translate(30px,0)}</style>"
			+"<rect id='s' x='40' y='40' width='20' height='20'/><rect class='moved' x='0' y='0' width='10' height='10'/>");
		check(css.shapes().get(1).left==30,"static CSS transform: "+css.shapes().get(1).left);
		Timeline.Track steps=track(css,0,Timeline.Property.ROTATION);
		check(steps!=null&&near(at(steps,500).x(),0,0.5)&&near(at(steps,1500).x(),90,0.5)&&near(at(steps,3500).x(),270,0.5),"CSS steps()");
		check(track(css,0,Timeline.Property.POSITION)==null,"fill-box 50% origin turns about the centre");

		// Event-started animations are not converted; an SVG without animations has no motions.
		ShapeSvg.Import click=load("<rect width='10' height='10'><animate attributeName='x' to='50' dur='1s' begin='click'/></rect>");
		check(!click.animated()&&!click.unsupported().isEmpty(),"click-started animation is reported");
		check(!load("<rect width='10' height='10'/>").animated(),"no animation, no timeline");

		// The import makes a card timeline that starts when the card opens and survives the card's XML.
		String name=ShapeEditor.addTimeline(card,"Spin",spin);
		Show.Def def=Show.find(card.shows,name);
		check(def!=null&&def.start()==Show.Start.OPEN_CARD&&def.loop()&&def.end()==2000,"card timeline added");
		check(ShapeEditor.addTimeline(card,"Spin",orbit).equals("Spin 2")&&Show.find(card.shows,"Spin 2").start()==Show.Start.MANUAL,"second timeline gets a free name and waits");
		// Through the player: a still frame of the orbit timeline at 1 s poses the shape where the SVG draws it.
		card.shapeList.addAll(orbit.shapes());
		Show.Def still=Show.find(card.shows,"Spin 2");
		stack.animations.previewShow(still,card,1_000_000);
		AnimationSession.Pose pose=stack.animations.pose(orbit.shapes().get(0),card);
		check(near(pose.transform.px(90,0),0,0.6)&&near(pose.transform.py(90,0),90,0.6),"player pose at 1 s: "+pose.transform.px(90,0)+","+pose.transform.py(90,0));
		stack.animations.previewShow(null,card,0);
		// Timeline colour keys: channel by channel (alpha too), only on shapes, kept in the stack's XML.
		Timeline.Target shapeTarget=Timeline.Target.of(orbit.shapes().get(0));
		Timeline.Track fade2=new Timeline.Track(shapeTarget,Timeline.Property.FILL,List.of(new Timeline.Key(0,0xFFFF0000L,0,Timeline.Curve.LINEAR),new Timeline.Key(100,0x000000FFL,0,Timeline.Curve.LINEAR)));
		check((long)fade2.at(50_000).x()==0x80800080L,"colour keys mix each channel: "+Long.toHexString((long)fade2.at(50_000).x()));
		boolean refused=false;
		try{new Timeline.Track(new Timeline.Target(0,"button",1),Timeline.Property.STROKE,List.of(new Timeline.Key(0,0,0,Timeline.Curve.LINEAR)));}catch(IllegalArgumentException e){refused=true;}
		check(refused,"only shapes have colour tracks");
		java.io.StringWriter xml=new java.io.StringWriter();var out=StaxXml.out(xml);out.writeStartElement("card");Show.write(out,card.shows);out.writeEndElement();out.close();
		var in=StaxXml.in(new java.io.StringReader(xml.toString()));in.nextTag();in.nextTag();
		List<Show.Def> reread=Show.read(in);
		check(reread.equals(card.shows),"timelines with colour keys survive the XML");

		// Drawn: a fill track paints the shape in the timeline's colour (desktop OShape.render and the browser's HzShapes key).
		OShape square=colours.shapes().get(0);
		card.shapeList.add(square);
		Show.Def tinted=new Show.Def("Tint",false,Show.Start.MANUAL,null,false,100,null,List.of(),
			List.of(new Show.Motion(0,new Timeline.Track(Timeline.Target.of(square),Timeline.Property.FILL,List.of(new Timeline.Key(0,0xFF00FF00L,0,Timeline.Curve.HOLD)))),
				new Show.Motion(0,new Timeline.Track(Timeline.Target.of(square),Timeline.Property.STROKE,List.of(new Timeline.Key(0,0xFFFF0000L,0,Timeline.Curve.HOLD))))),List.of(),List.of());
		String keyBefore=HzShapes.key(square,1);
		stack.animations.previewShow(tinted,card,50_000);
		java.awt.image.BufferedImage drawn=new java.awt.image.BufferedImage(40,40,java.awt.image.BufferedImage.TYPE_INT_ARGB);
		java.awt.Graphics2D g=drawn.createGraphics();g.translate(10,10);square.render(g);g.dispose();
		check(drawn.getRGB(15,15)==0xFF00FF00,"fill drawn in the timeline's colour: "+Integer.toHexString(drawn.getRGB(15,15)));
		check(!HzShapes.key(square,1).equals(keyBefore),"the browser's kept picture is redrawn for a new colour");
		stack.animations.previewShow(null,card,0);
		// A script's set the fill leaves the fill to the script until the timeline is played again; the stroke keeps going.
		HZ.setStack(stack);
		card.shows=new java.util.ArrayList<>(card.shows){{add(tinted);}};
		stack.animations.show(card,"Tint",false,"play",0,true);
		long[] playing=AnimationSession.colours(square);
		check(playing!=null&&playing[0]==0xFF00FF00L,"playing gives the fill colour");
		AnimationSession.modelPropertyChanged(square,"fill");
		playing=AnimationSession.colours(square);
		check(playing!=null&&playing[0]==-1&&playing[1]==0xFFFF0000L,"set the fill stops only the fill motion");
		stack.animations.show(card,"Tint",false,"stop",0,true);
		square.render(g=(drawn=new java.awt.image.BufferedImage(40,40,java.awt.image.BufferedImage.TYPE_INT_ARGB)).createGraphics());g.dispose();
		check(drawn.getRGB(5,5)==0xFF000000,"own fill again without the timeline: "+Integer.toHexString(drawn.getRGB(5,5)));
		System.out.println("SvgAnimationTest: "+checks+" checks passed");
	}
}
