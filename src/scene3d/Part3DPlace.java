/**
 * A button, field or shape put in the card's 3D space (3D-BASIC-SPEC-ja.md §4.6, D11, 0.5): `space3D` world makes the part a
 * board there, its picture (drawn as on the card, by whoever draws the card) on a quad the size of its rect at the card's
 * pixelsPerMeter, facing +Z, placed by position3D / rotation3D / scale3D. It keeps its rect (the size, and the frame clicks are
 * given in: a ray that hits the board is the point of the rect it hits, so the part takes it as a part of the card would). A
 * part on the screen (the default) has none of this (OObject.place3d is null).
 */
final class Part3DPlace {
	float[] position;
	float[] rotation={0,0,0,1};
	float[] scale={1,1,1};
	boolean billboard,lit,castsShadow;

	/** What the renderer gets (Scene3DPart.scene) */
	transient final Render3DScene.Node node=new Render3DScene.Node();
	transient final Render3DScene.Material material=new Render3DScene.Material();
	transient Render3DScene.Mesh mesh;
	private transient float meshW,meshH;
	/** The part's picture last drawn (ARGB, its rect's size) and its texture */
	transient int[] pixels;
	transient int pixelsW,pixelsH;
	transient Render3DScene.Texture texture;
	/** Bumped when the picture changed (the world's picture is drawn again) */
	transient int revision;

	static final java.util.Set<String> PROPERTIES=java.util.Set.of("space3d","position3d","rotation3d","scale3d","billboard","lit3d","castsshadow");

	/** The parts that can be put in 3D: buttons, fields and shapes (not a scene3D part) */
	static boolean takes(OObject o){ return o instanceof OButton||o instanceof OField||o instanceof OShape s&&s.scene3d==null; }
	/** The part is a board in the 3D space */
	static boolean inWorld(OObject o){ return o!=null&&o.place3d!=null; }

	// ================================================================== properties

	static String property(OObject o,String p){
		if(!PROPERTIES.contains(p)||!takes(o))return null;
		Part3DPlace q=o.place3d;
		switch(p){
			case "space3d": return q==null?"screen":"world";
			case "position3d": return q==null||q.position==null?"":ONode3D.nums(q.position);
			case "rotation3d": return q==null?"":ONode3D.nums(Math3D.eulerFromQuat(q.rotation));
			case "scale3d": return q==null?"":ONode3D.nums(q.scale);
			case "billboard": return Boolean.toString(q!=null&&q.billboard);
			case "lit3d": return Boolean.toString(q!=null&&q.lit);
			case "castsshadow": return Boolean.toString(q!=null&&q.castsShadow);
		}
		return null;
	}

	static boolean setProperty(OObject o,String p,String value) throws xTalkException {
		if(!PROPERTIES.contains(p)||!takes(o))return false;
		String v=value.trim();
		if(p.equals("space3d")){
			if(v.equalsIgnoreCase("screen")){ if(o.place3d!=null){ o.place3d=null; changed(o,true); } return true; }
			if(!v.equalsIgnoreCase("world"))throw new xTalkException("space3D must be screen or world");
			if(o.place3d==null){ o.place3d=new Part3DPlace(); placeAsSeen(o); changed(o,true); }
			return true;
		}
		Part3DPlace q=o.place3d;
		if(q==null)throw new xTalkException("Set the space3D of the part to world first");
		switch(p){
			case "position3d": q.position=ONode3D.numbers(p,v,3); break;
			case "rotation3d":{ float[] e=ONode3D.numbers(p,v,3); q.rotation=Math3D.quatFromEuler(e[0],e[1],e[2]); break; }
			case "scale3d":{
				float[] f=ONode3D.numbers(v);
				if(f!=null&&f.length==1)q.scale=new float[]{f[0],f[0],f[0]};
				else q.scale=ONode3D.numbers(p,v,3);
				break;
			}
			case "billboard": q.billboard=ONode3D.bool(p,v); break;
			case "lit3d": q.lit=ONode3D.bool(p,v); break;
			case "castsshadow": q.castsShadow=ONode3D.bool(p,v); break;
		}
		changed(o,false);
		return true;
	}

	/** Put where the card's camera sees it as it was on the screen: its centre on the ray through it, at the distance its size
	 *  stays (perspective), facing the camera */
	private static void placeAsSeen(OObject o){
		Part3DPlace q=o.place3d;
		OCard cd=cardOf(o);
		Scene3DPart w=cd==null?null:Scene3DWorld.of(cd,true);
		if(w==null){ q.position=new float[]{0,1,0}; return; }
		Render3DScene s=w.scene();
		Render3DScene.Camera c=s.camera;
		float ppm=w.settings("pixelspermeter").pixelsPerMeter;
		int cw=Math.max(1,w.shape.width),ch=Math.max(1,w.shape.height);
		Pick3D.Ray ray=Pick3D.rayThrough(c,o.left+o.width/2f,o.top+o.height/2f,cw,ch);
		float[] fwd=Math3D.rotate(c.rotation,new float[]{0,0,-1});
		float along;
		if(c.projection==Render3DScene.Camera.ORTHOGRAPHIC)along=2;
		else along=(ch/2f)/(ppm*(float)Math.tan(Math.toRadians(c.fieldOfView)/2));
		float cos=Math.max(0.2f,ray.dx*fwd[0]+ray.dy*fwd[1]+ray.dz*fwd[2]);
		float d=along/cos;
		q.position=new float[]{ray.ox+ray.dx*d,ray.oy+ray.dy*d,ray.oz+ray.dz*d};
		q.rotation=c.rotation.clone();
	}

	static OCard cardOf(OObject o){
		OObject p=o.parent;
		if(p instanceof OCard cd)return cd;
		if(p instanceof OBackground bg){ OStack st=bg.stack; return bg.viewCard!=null?bg.viewCard:st==null?null:st.curCard; }
		return null;
	}

	/** The part's place changed: the card (its world and its parts) is drawn again; screen changes rebuild the card's views */
	static void changed(OObject o,boolean space){
		if(o.parent instanceof OCardBase cb)cb.changed=true;
		OCard cd=cardOf(o);
		Scene3DPart w=cd==null?null:Scene3DWorld.of(cd,true);
		if(w!=null){ w.revision++; w.repaint(); }
		if(space)UiHost.get().part3DSpaceChanged(o);
	}

	// ================================================================== drawing

	/** The board's world matrix: its place, scaled to its rect at ppm pixels a metre; a billboard turned to the camera */
	float[] world(OObject o,float ppm,float[] cameraRotation){
		float[] r=billboard&&cameraRotation!=null?cameraRotation:rotation;
		float[] p=position==null?new float[]{0,1,0}:position;
		return Math3D.trs(p,r,scale);
	}

	/** The quad: w x h pixels at ppm, centred, facing +Z, the picture's top left at the top left */
	Render3DScene.Mesh mesh(int w,int h,float ppm){
		float hw=Math.max(1,w)/ppm/2,hh=Math.max(1,h)/ppm/2;
		if(mesh!=null&&meshW==hw&&meshH==hh)return mesh;
		float[] pos={-hw,-hh,0, hw,-hh,0, hw,hh,0, -hw,hh,0};
		float[] nor={0,0,1, 0,0,1, 0,0,1, 0,0,1};
		float[] uv={0,1, 1,1, 1,0, 0,0};
		mesh=new Render3DScene.Mesh(pos,nor,uv,new int[]{0,1,2, 0,2,3},null);
		mesh.slots.add(material);
		meshW=hw; meshH=hh;
		return mesh;
	}

	/** Takes the part's picture (drawn as on the card); true when it changed */
	boolean picture(int[] argb,int w,int h){
		if(argb==null||w<=0||h<=0)return false;
		if(pixels!=null&&pixelsW==w&&pixelsH==h&&java.util.Arrays.equals(pixels,argb))return false;
		pixels=argb; pixelsW=w; pixelsH=h;
		texture=new Render3DScene.Texture(w,h,argb);
		texture.smooth=true; texture.repeat=false;
		texture.version=++revision;
		return true;
	}

	/** The material: the picture as it is (lit3D: shaded by the lights), see-through where the part is */
	void prepareMaterial(){
		Render3DScene.Material m=material;
		m.baseTexture=texture;
		m.unlit=!lit;
		m.doubleSided=true;
		m.blend=true;
	}

	/** The point of the part's rect (card coordinates) a world point on the board is, or null when it is off the board */
	int[] rectPoint(OObject o,float[] worldMatrix,float x,float y,float z,float ppm){
		float[] inv=Math3D.invert(worldMatrix);
		if(inv==null)return null;
		float[] l=Math3D.transformPoint(inv,x,y,z);
		float hw=Math.max(1,o.width)/ppm/2,hh=Math.max(1,o.height)/ppm/2;
		if(l[0]<-hw-1e-4f||l[0]>hw+1e-4f||l[1]<-hh-1e-4f||l[1]>hh+1e-4f)return null;
		int px=(int)Math.floor((l[0]+hw)*ppm),py=(int)Math.floor((hh-l[1])*ppm);
		return new int[]{o.left+Math.max(0,Math.min(o.width-1,px)),o.top+Math.max(0,Math.min(o.height-1,py))};
	}

	/** Where a ray meets the board's plane, as a point of the part's rect (card coordinates; off the board too: a drag past its
	 *  edge), or null when the ray runs along the plane or away from it */
	int[] planePoint(OObject o,float[] worldMatrix,Pick3D.Ray ray,float ppm){
		float[] inv=Math3D.invert(worldMatrix);
		if(inv==null||ray==null)return null;
		float[] a=Math3D.transformPoint(inv,ray.ox,ray.oy,ray.oz),b=Math3D.transformPoint(inv,ray.ox+ray.dx,ray.oy+ray.dy,ray.oz+ray.dz);
		float dz=b[2]-a[2];
		if(Math.abs(dz)<1e-7f)return null;
		float t=-a[2]/dz;
		if(t<0)return null;
		float lx=a[0]+(b[0]-a[0])*t,ly=a[1]+(b[1]-a[1])*t;
		float hw=Math.max(1,o.width)/ppm/2,hh=Math.max(1,o.height)/ppm/2;
		return new int[]{o.left+(int)Math.floor((lx+hw)*ppm),o.top+(int)Math.floor((hh-ly)*ppm)};
	}

	// ================================================================== saving (inside the part's element)

	static void writeXML(OObject o,XmlOut w) throws XmlException {
		Part3DPlace q=o.place3d;
		if(q==null)return;
		w.writeStartElement("place3d");
		if(q.position!=null)w.writeAttribute("position",ONode3D.exact(q.position));
		w.writeAttribute("rotation",ONode3D.exact(q.rotation));
		if(q.scale[0]!=1||q.scale[1]!=1||q.scale[2]!=1)w.writeAttribute("scale",ONode3D.exact(q.scale));
		if(q.billboard)w.writeAttribute("billboard","true");
		if(q.lit)w.writeAttribute("lit","true");
		if(q.castsShadow)w.writeAttribute("castsShadow","true");
		w.writeEndElement();
	}

	static Part3DPlace readXML(XmlIn r){
		Part3DPlace q=new Part3DPlace();
		float[] f=ONode3D.numbers(String.valueOf(r.getAttributeValue(null,"position")));
		if(f!=null&&f.length==3)q.position=f;
		f=ONode3D.numbers(String.valueOf(r.getAttributeValue(null,"rotation")));
		if(f!=null&&f.length==4)q.rotation=Math3D.quatNormalize(f);
		f=ONode3D.numbers(String.valueOf(r.getAttributeValue(null,"scale")));
		if(f!=null&&f.length==3)q.scale=f;
		q.billboard="true".equals(r.getAttributeValue(null,"billboard"));
		q.lit="true".equals(r.getAttributeValue(null,"lit"));
		q.castsShadow="true".equals(r.getAttributeValue(null,"castsShadow"));
		return q;
	}
}
