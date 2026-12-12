import java.util.EnumMap;
import java.util.Map;

/**
 * The 3D nodes other than cameras moved by a timeline, and the card's 3D look changed by one (MUSIC-VIDEO-SAMPLE-SPEC-ja.md
 * §4.2): POSITION3D (metres, in its parent's space), TURN3D (heading right of -z, pitch up, roll, degrees), SCALE3D (%) of
 * any model or light, LIGHT3D (intensity) and LIGHT_COLOR3D of a light, and EXPOSURE3D … BLOOM3D of the card (the stack's
 * look3D values while it is shown). While a timeline plays they replace the node's own transform where it is drawn
 * (ONode3D.local takes them, so what is attached to the node goes with it); the node keeps its own values, and scripts
 * and the 3D editor still change those. A camera keeps Camera3DTrack's way (its world place and direction).
 */
final class Node3DTrack {
	private Node3DTrack(){}

	static Timeline.Target target(ONode3D node){ return new Timeline.Target(0,Timeline.NODE3D,node.id); }

	/** Its name for the timeline editor */
	static String name(ONode3D node){
		if(node.name!=null&&!node.name.isEmpty())return node.name;
		return ONode3D.KIND_WORDS[node.kind]+" "+node.id;
	}

	/** The node a target names in a card's 3D (any kind), or null */
	static ONode3D find(OCard card,Timeline.Target target){
		Scene3DPart p=Scene3DPanorama.shown(card);
		if(p==null||!Timeline.NODE3D.equals(target.type()))return null;
		for(ONode3D n:p.shownNodes())if(n.id==target.id())return n;
		return null;
	}
	/** The nodes of a card's 3D a timeline can move: every node but the sky's own */
	static java.util.List<ONode3D> nodes(OCard card){
		Scene3DPart p=Scene3DPanorama.shown(card);
		return p==null?java.util.List.of():p.shownNodes();
	}

	/** The turn for a heading (degrees right of looking along -z), a pitch (degrees up) and a roll (degrees, about its -z) */
	static float[] rotation(double heading,double pitch,double roll){
		float[] q=Camera3DTrack.rotation(heading,pitch);
		return roll==0?q:Math3D.quatMul(q,Math3D.quatAxisAngle(0,0,1,(float)roll));
	}
	/** A turn as keys take it: heading, pitch, roll (degrees; the inverse of rotation) */
	static double[] turn(float[] q){
		float[] x=Math3D.rotate(q,new float[]{1,0,0}),y=Math3D.rotate(q,new float[]{0,1,0}),z=Math3D.rotate(q,new float[]{0,0,1});
		// R = Ry(-heading)·Rx(pitch)·Rz(roll): R12 = -sin pitch, R02/R22 the heading, R10/R11 the roll
		double pitch=Math.toDegrees(Math.asin(Math.max(-1,Math.min(1,-z[1]))));
		double heading=-Math.toDegrees(Math.atan2(z[0],z[2]));
		double roll=Math.toDegrees(Math.atan2(x[1],y[1]));
		return new double[]{clean(heading),clean(pitch),clean(roll)};
	}
	private static double clean(double degrees){ double r=Math.round(degrees*1000)/1000.0; return r==0?0:r; }

	/** A node's own values as keys take them (POSITION3D, TURN3D, SCALE3D: x, y, z) */
	static double[] own(ONode3D n,Timeline.Property property){
		return switch(property){
			case POSITION3D -> new double[]{n.position[0],n.position[1],n.position[2]};
			case TURN3D -> turn(n.rotation);
			case SCALE3D -> new double[]{n.scale[0]*100,n.scale[1]*100,n.scale[2]*100};
			case LIGHT3D -> new double[]{n.intensity,0,0};
			case LIGHT_COLOR3D -> new double[]{0xFF000000L|n.lightColor&0xFFFFFFL,0,0};
			default -> new double[3];
		};
	}

	/** The node's transform with a timeline's values in place of its own (position, rotation, scale) */
	static float[][] transform(ONode3D n,EnumMap<Timeline.Property,Timeline.Key> v){
		Timeline.Key p=v.get(Timeline.Property.POSITION3D),t=v.get(Timeline.Property.TURN3D),s=v.get(Timeline.Property.SCALE3D);
		return new float[][]{
			p==null?n.position:new float[]{(float)p.x(),(float)p.y(),(float)p.z()},
			t==null?n.rotation:rotation(t.x(),t.y(),t.z()),
			s==null?n.scale:new float[]{(float)(s.x()/100),(float)(s.y()/100),(float)(s.z()/100)}};
	}
	/** A light's intensity and colour (sRGB) as a timeline gives them, else its own */
	static float intensity(ONode3D n){
		EnumMap<Timeline.Property,Timeline.Key> v=n.animated;
		Timeline.Key k=v==null?null:v.get(Timeline.Property.LIGHT3D);
		return k==null?n.intensity:(float)k.x();
	}
	static int lightColour(ONode3D n){
		EnumMap<Timeline.Property,Timeline.Key> v=n.animated;
		Timeline.Key k=v==null?null:v.get(Timeline.Property.LIGHT_COLOR3D);
		return k==null?n.lightColor:(int)(long)k.x()&0xFFFFFF;
	}

	/**
	 * Before a frame of the 3D is made (Scene3DPart.sceneMade): what the timelines playing give each node drawn (cameras
	 * left out) put on the nodes, so their transforms are taken from them; nodes no longer moved get their own back.
	 */
	static void prepare(Scene3DPart part,java.util.List<ONode3D> drawn){
		Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> live=liveValues(part);
		OCard card=drawnCard(part);
		for(ONode3D n:drawn){
			EnumMap<Timeline.Property,Timeline.Key> v=live==null||n.kind==ONode3D.CAMERA?null:live.get(target(n));
			if(v!=null&&v.isEmpty())v=null;
			n.animated=v;
			// a model's expression weights (EXPRESSION3D tracks, by name: Expressions3D)
			n.animatedExpressions=live==null||n.kind!=ONode3D.MODEL?null:card.stack.animations.showExpressions(card,target(n));
		}
	}
	private static OCard drawnCard(Scene3DPart part){
		OStack st=part.stackOf();
		if(st==null||st.animations==null)return null;
		OCard drawn=Camera3DTrack.drawnCard();
		OCard card=drawn!=null&&drawn.stack==st?drawn:st.curCard;
		return card==null||Scene3DPanorama.shown(card)!=part?null:card;
	}
	static Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> liveValues(Scene3DPart part){
		OCard card=drawnCard(part);
		return card==null?null:card.stack.animations.showValuesOfType(card,Timeline.NODE3D);
	}
	/** The stack's look with the values a timeline playing gives the card drawn */
	static Look3D look(Scene3DPart part,Look3D own){
		OCard card=drawnCard(part);
		EnumMap<Timeline.Property,Timeline.Key> v=card==null?null:card.stack.animations.showValues(card,Timeline.CARD_TARGET);
		if(v==null)return own;
		Look3D l=own;
		for(Map.Entry<Timeline.Property,Timeline.Key> e:v.entrySet()){
			if(!e.getKey().look())continue;
			String value=ONode3D.num((float)e.getValue().x());
			if(e.getKey()==Timeline.Property.BLOOM3D&&own.bloom>0)value+=","+ONode3D.num(own.bloomThreshold)+","+ONode3D.num(own.bloomRadius);
			try{ l=l.with(e.getKey().lookKey(),value); }catch(IllegalArgumentException ignored){}
		}
		return l;
	}
	/** A number that changes when a playing timeline moves a node of the card's 3D or changes its look (the picture's key) */
	static int liveKey(Scene3DPart part){
		Map<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> v=liveValues(part);
		OCard card=drawnCard(part);
		EnumMap<Timeline.Property,Timeline.Key> look=card==null?null:card.stack.animations.showValues(card,Timeline.CARD_TARGET);
		int key=v==null?0:v.hashCode();
		if(card!=null&&v!=null)for(Timeline.Target t:v.keySet()){
			Map<String,Double> e=card.stack.animations.showExpressions(card,t);
			if(e!=null)key=key*31+t.hashCode()*17+e.hashCode();
		}
		if(look!=null)for(Map.Entry<Timeline.Property,Timeline.Key> e:look.entrySet())if(e.getKey().look())key=key*31+e.hashCode();
		return key;
	}
}
