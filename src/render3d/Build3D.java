import java.util.ArrayList;
import java.util.List;

/**
 * Buildings (3D-MODELER-SPEC-ja.md §4.3), vehicles (§4.2) and things along a path (§6.1), version 2. Buildings and vehicles
 * stand on y = 0 with their middle at x = z = 0 and their front toward +Z; a house's walls, doors and windows are parts of their
 * own (a door opens, a window keeps its script when the number of windows changes), a vehicle's wheels and propellers are parts
 * that turn with the node's spin. Roads, rails, fences, walls and rivers follow their path parameter (points in the model).
 */
final class Build3D {
	private Build3D(){}

	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,"m"); }
	private static Recipe3D.Param k(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,""); }
	private static Recipe3D.Param i(String name,int min,int max,int def){ return Recipe3D.Param.integer(name,min,max,def); }
	private static Recipe3D.Param f(String name,boolean def){ return Recipe3D.Param.flag(name,def); }
	private static Recipe3D.Param c(String name,String... choices){ return Recipe3D.Param.choice(name,choices); }
	private static void add(String id,String layer,String look,String material,Presets3D.Maker m,Recipe3D.Param... ps){ Presets3D.register(new Presets3D.Info(id,layer,look,material,m,ps)); }

	/** the same at version 2: `now` makes the newest shape, `old` the one recipes saved as @1 keep */
	private static void add2(String id,String layer,String look,String material,Presets3D.Maker now,Presets3D.Maker old,Recipe3D.Param... ps){ Presets3D.register(new Presets3D.Info(id,2,layer,look,material,r->r.version>=2?now.make(r):old.make(r),ps)); }

	static final String[] COLOURS={"red","blue","white","black","yellow","green","silver"};
	/** The colours with one first (the vehicle's default) */
	static String[] colours(String first){
		String[] c=new String[COLOURS.length];
		c[0]=first;
		int k=1;
		for(String s:COLOURS)if(!s.equals(first))c[k++]=s;
		return c;
	}
	static final String[] WALL_LOOKS={"plaster","brick","wood","concrete","stone"};

	static void register(){
		String M=Presets3D.MAIN,D=Presets3D.DECOR;
		add("building/house",M,"A house you can go into: floors, a roof, a door that opens, windows","",Build3D::house,
			n("width",3,40,8),n("depth",3,40,6),i("floors",1,6,2),n("floorheight",2.2f,6,2.8f),c("roof","gable","hip","shed","flat"),k("pitch",5,60,30),
			c("walls",WALL_LOOKS),c("roofcolor","red","grey","brown","green"),i("windows",0,8,3),f("lamps",true));
		add("building/tower",M,"A tower: square, many-sided or round, windows in bands","facade/office",Build3D::tower,n("height",4,400,30),n("width",2,100,10),i("sides",3,64,4),c("top","flat","spire","dome"));
		add("building/shop",M,"A shop: a big front window, an awning and a sign","",Build3D::shop,n("width",3,30,6),n("depth",3,30,5),n("height",2.5f,8,3.6f),c("awning","red","blue","green","yellow"));
		add("building/block",M,"A row of buildings for the distance (their windows painted on)","facade/office",Build3D::block,
			i("buildings",1,20,5),n("depth",5,60,14),n("lowest",4,200,8),n("highest",4,400,30),n("width",4,60,10));
		add("building/castle",M,"A castle: walls with battlements and towers at the corners","stone/rock",Build3D::castle,n("size",8,200,24),n("wallheight",2,40,7),i("towers",3,8,4),f("roofs",true));
		add2("building/temple",M,"A pagoda: tiers of curved roofs","wood/dark",Nature3D::temple,Build3D::temple,i("tiers",1,9,3),n("size",3,40,8),n("tierheight",1.5f,8,3));
		add2("vehicle/car",M,"A car; its wheels turn with spin","paint/red",Vehicle3D::car,Build3D::car,c("body","sedan","hatchback","wagon","suv","pickup","sports"),c("color",COLOURS),n("length",2.5f,7,4.4f));
		add2("vehicle/truck",M,"A truck with a cargo box","paint/white",Vehicle3D::truck,Build3D::truck,n("length",4,16,7.5f),c("color",colours("white")));
		add2("vehicle/bus",M,"A bus","paint/yellow",Vehicle3D::bus,Build3D::bus,n("length",6,18,11),c("color",colours("yellow")));
		add2("vehicle/train",M,"A train of cars: an electric train, a locomotive or a fast train","paint/white",Vehicle3D::train,Build3D::train,c("kind","electric","locomotive","bullet"),i("cars",1,12,3),c("color",colours("white")));
		add2("vehicle/bicycle",M,"A bicycle","paint/blue",Vehicle3D::bicycle,Build3D::bicycle,n("size",0.5f,2,1));
		add2("vehicle/boat",M,"A boat; with a sail or a cabin","paint/white",Vehicle3D::boat,Build3D::boat,n("length",2,60,6),c("kind","sail","motor","rowing"));
		add2("vehicle/plane",M,"A propeller plane; its propeller turns with spin","paint/silver",Vehicle3D::plane,Build3D::plane,n("length",4,80,9));
		add2("vehicle/helicopter",M,"A helicopter; its rotors turn with spin","paint/red",Vehicle3D::helicopter,Build3D::helicopter,n("length",4,40,9));
		add2("vehicle/rocket",M,"A rocket","paint/white",Vehicle3D::rocket,Build3D::rocket,n("height",2,200,20));
		// along a path: points x,y,z (or x,z on the ground) in the model
		add("road/street",D,"A street along a path: lanes, lines and pavements","ground/asphalt",Build3D::street,Recipe3D.Param.points("path"),i("lanes",1,8,2),n("lanewidth",2,5,3.2f),f("lines",true),n("pavement",0,6,1.8f),n("corner",0,50,6));
		add("road/path",D,"A footpath along a path","ground/dirt",Build3D::footpath,Recipe3D.Param.points("path"),n("width",0.3f,10,1.4f),n("corner",0,50,2));
		add("road/rail",D,"A railway track along a path","stone/rock",Build3D::rail,Recipe3D.Param.points("path"),n("gauge",0.5f,3,1.435f),n("corner",0,500,20));
		add("road/fence",D,"A fence along a path","wood/light",Build3D::fence,Recipe3D.Param.points("path"),n("height",0.3f,4,1.1f),n("spacing",0.5f,10,2),i("rails",1,6,2));
		add("road/wall",D,"A wall along a path","stone/brick",Build3D::wall,Recipe3D.Param.points("path"),n("height",0.3f,20,1.5f),n("thickness",0.05f,5,0.3f));
		add("road/river",D,"A river along a path, a little below the ground","water",Build3D::river,Recipe3D.Param.points("path"),n("width",1,200,6),n("corner",0,200,8));
	}

	private static Presets3D.Made made(Kit3D k,String... looks){
		Presets3D.Made m=new Presets3D.Made(k.mesh());
		for(String l:looks)m.slotLooks.add(l);
		return m;
	}
	private static final float[] ONE={1,1,1},NONE={0,0,0};
	private static String wallLook(String w){
		switch(w){ case "brick": return "stone/brick"; case "wood": return "wood/panels"; case "concrete": return "stone/concrete"; case "stone": return "stone/rock"; default: return "interior/plaster"; }
	}
	private static String roofLook(String c){
		switch(c){ case "grey": return "roof/slate"; case "brown": return "roof/brown"; case "green": return "roof/green"; default: return "roof/tiles"; }
	}

	// ================================================================== buildings

	private static final String[] SIDES={"front","back","right","left"};
	private static final String[] SIDE_NAMES={"Front Wall","Back Wall","Right Wall","Left Wall"};

	private static Presets3D.Made house(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),fh=r.number("floorheight"),t=0.25f;
		int floors=r.integer("floors"),wins=r.integer("windows");
		String walls=wallLook(r.text("walls"));
		Presets3D.Made m=new Presets3D.Made(null);
		// each side: length, centre x, z, turn (its outside face toward +Z of the wall: the room presets' walls face in, these out)
		float[][] pl={{w+t*2,0,d/2,0},{w+t*2,0,-d/2,180},{d,w/2,0,90},{d,-w/2,0,-90}};
		for(int fl=0;fl<floors;fl++){
			float y=fl*fh;
			MeshBuilder3D slab=new MeshBuilder3D(); slab.uvMetres=2;
			slab.box(0,y+0.075f,0,w/2,0.075f,d/2);
			m.parts.add(new Presets3D.Part("floor-"+(fl+1),"Floor",fl+1,null,new float[]{0,0,0},new float[]{0,0,0},slab.mesh(),fl==0?"wood/planks":"wood/planks",false));
			for(int s=0;s<4;s++){
				float len=pl[s][0],inner=s<2?w:d;
				List<float[]> holes=new ArrayList<>();
				boolean door=fl==0&&s==0;
				float dw=1.0f,dh=Math.min(2.1f,fh-0.3f);
				if(door)holes.add(new float[]{0,0.15f,dw,dh});
				int n=s<2?wins:Math.max(0,wins-1);
				float ww=Math.min(1.2f,inner/(n+1)*0.6f),wh=Math.min(1.3f,fh*0.45f),sill=0.9f;
				List<Float> xs=new ArrayList<>();
				for(int j=0;j<n;j++){
					float x=-inner/2+inner*(j+0.5f)/n;
					if(door&&Math.abs(x)<dw/2+ww/2+0.2f)continue;
					xs.add(x);
				}
				for(float x:xs)holes.add(new float[]{x,sill,ww,wh});
				List<Presets3D.Part> openings=new ArrayList<>();
				String wallKey="wall-"+(fl+1)+"-"+SIDES[s];
				m.parts.add(new Presets3D.Part(wallKey,SIDE_NAMES[s],fl+1,null,new float[]{pl[s][1],y,pl[s][2]},new float[]{0,pl[s][3],0},
					Presets3D.wallMesh(len,fh,t,holes,true,1.5f),walls,false));
				if(door){
					String frame="door-front";
					Kit3D fk=new Kit3D();
					fk.block(-dw/2-0.04f,0.15f,0,0.08f,dh,t+0.06f).block(dw/2+0.04f,0.15f,0,0.08f,dh,t+0.06f).block(0,dh+0.15f,0,dw+0.16f,0.08f,t+0.06f);
					m.parts.add(new Presets3D.Part(frame,"Door Frame",0,wallKey,new float[]{0,0,0},NONE,fk.mesh(),"wood/dark",false));
					Kit3D lk=new Kit3D(); lk.block(dw/2,0.15f,0,dw-0.01f,dh-0.01f,0.05f);
					m.parts.add(new Presets3D.Part(frame+"-leaf","Door",0,frame,new float[]{-dw/2,0,t/2},NONE,lk.mesh(),"paint/green",true));
					m.parts.add(new Presets3D.Part(frame+"-knob","Door Knob",0,frame+"-leaf",new float[]{dw-0.1f,1.15f,0.06f},NONE,Primitives3D.sphere(0.035f,16,8),"metal/brass",false));
				}
				int number=1;
				for(float x:xs){
					String key="window-"+(fl+1)+"-"+SIDES[s]+"-"+number;
					Kit3D wk=new Kit3D();
					float tr=0.06f,dd=t+0.06f;
					wk.block(x-ww/2+tr/2,sill,0,tr,wh,dd).block(x+ww/2-tr/2,sill,0,tr,wh,dd).block(x,sill,0,ww,tr,dd+0.06f).block(x,sill+wh-tr,0,ww,tr,dd).block(x,sill,0,tr/2,wh,dd/2);
					Presets3D.Part wp=new Presets3D.Part(key,"Window",number,wallKey,new float[]{0,0,0},NONE,wk.mesh(),"paint/white",false);
					m.parts.add(wp);
					Kit3D gk=new Kit3D(); gk.block(x,sill+tr,0,ww-tr*2,wh-tr*2,0.01f);
					m.parts.add(new Presets3D.Part(key+"-glass","Glass",number,key,new float[]{0,0,0},NONE,gk.mesh(),"glass",false));
					number++;
				}
			}
			if(r.flag("lamps")){
				Kit3D lk=new Kit3D(); lk.mesh(Shapes3D.hemisphere(0.16f,20),new float[]{0,-0.04f,0},Math3D.quatAxisAngle(1,0,0,180),ONE);
				m.parts.add(new Presets3D.Part("lamp-"+(fl+1),"Lamp",fl+1,null,new float[]{0,y+fh,0},NONE,lk.mesh(),"glow/warm",false));
				m.light("lamp-"+(fl+1)+"-light","lamp-"+(fl+1),new float[]{0,-0.3f,0},Math.max(4,(w*w+d*d)/4*0.6f),0xFFE6C8);
			}
		}
		// the ceiling of the top floor and the roof
		float top=floors*fh;
		MeshBuilder3D cb=new MeshBuilder3D(); cb.uvMetres=2;
		cb.box(0,top+0.075f,0,w/2+t,0.075f,d/2+t);
		m.parts.add(new Presets3D.Part("ceiling","Ceiling",0,null,new float[]{0,0,0},NONE,cb.mesh(),"interior/plaster",false));
		Presets3D.Part roof=new Presets3D.Part("roof","Roof",0,null,new float[]{0,top+0.15f,0},NONE,roof(r.text("roof"),w+t*2+0.6f,d+t*2+0.6f,r.number("pitch")),roofLook(r.text("roofcolor")),false);
		roof.slotLooks.add(walls);
		m.parts.add(roof);
		return m;
	}

	/** A roof over w × d, its eaves at y = 0: slot 1 the roof, slot 2 the wall's triangles under a gable */
	static Render3DScene.Mesh roof(String kind,float w,float d,float pitch){
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=2;
		float hx=w/2,hz=d/2,tan=(float)Math.tan(Math.toRadians(pitch));
		float th=0.12f;
		switch(kind){
			case "flat":{
				b.box(0,th/2,0,hx,th/2,hz);
				b.box(0,th+0.25f,hz-0.08f,hx,0.25f,0.08f); b.box(0,th+0.25f,-hz+0.08f,hx,0.25f,0.08f);
				b.box(hx-0.08f,th+0.25f,0,0.08f,0.25f,hz); b.box(-hx+0.08f,th+0.25f,0,0.08f,0.25f,hz);
				break;
			}
			case "shed":{
				float h=d*tan;
				// one slope rising toward the back, the sides filled
				quad(b,new float[]{-hx,0,hz},new float[]{hx,0,hz},new float[]{hx,h,-hz},new float[]{-hx,h,-hz},0,1,0);
				quad(b,new float[]{-hx,-th,hz},new float[]{-hx,h-th,-hz},new float[]{hx,h-th,-hz},new float[]{hx,-th,hz},0,-1,0);
				b.slot=1;
				for(int s=-1;s<=1;s+=2){ int a=b.vertex(s*hx*0.96f,-0.2f,hz*0.96f,s,0,0,0,1),c=b.vertex(s*hx*0.96f,-0.2f,-hz*0.96f,s,0,0,1,1),e=b.vertex(s*hx*0.96f,h-0.05f,-hz*0.96f,s,0,0,1,0); b.triangleFacing(a,c,e,s,0,0); }
				quadWall(b,new float[]{-hx*0.96f,-0.2f,-hz*0.96f},new float[]{hx*0.96f,-0.2f,-hz*0.96f},new float[]{hx*0.96f,h-0.05f,-hz*0.96f},new float[]{-hx*0.96f,h-0.05f,-hz*0.96f},0,0,-1);
				break;
			}
			case "hip":{
				float h=Math.min(hx,hz)*tan,ridge=Math.max(0,hx-hz);
				float[] r1={-ridge,h,0},r2={ridge,h,0};
				float[] fl={-hx,0,hz},fr={hx,0,hz},bl={-hx,0,-hz},br={hx,0,-hz};
				quad(b,fl,fr,r2,r1,0,1,1); quad(b,br,bl,r1,r2,0,1,-1);
				tri(b,fr,br,r2,1,1,0); tri(b,bl,fl,r1,-1,1,0);
				b.box(0,-th/2,0,hx,th/2,hz,4);
				break;
			}
			default:{ // gable: ridge along X
				float h=hz*tan;
				float[] fl={-hx,0,hz},fr={hx,0,hz},bl={-hx,0,-hz},br={hx,0,-hz},r1={-hx,h,0},r2={hx,h,0};
				quad(b,fl,fr,r2,r1,0,1,1); quad(b,br,bl,r1,r2,0,1,-1);
				// the underside
				quad(b,new float[]{-hx,-th,hz},new float[]{-hx,h-th,0},new float[]{hx,h-th,0},new float[]{hx,-th,hz},0,-1,-1);
				quad(b,new float[]{-hx,-th,-hz},new float[]{hx,-th,-hz},new float[]{hx,h-th,0},new float[]{-hx,h-th,0},0,-1,1);
				b.slot=1;
				float gx=hx-0.3f,gz=hz-0.3f;
				for(int s=-1;s<=1;s+=2){
					int a=b.vertex(s*gx,-0.2f,gz,s,0,0,0,1),c=b.vertex(s*gx,-0.2f,-gz,s,0,0,1,1),e=b.vertex(s*gx,h*(gz/hz)-0.1f,0,s,0,0,0.5f,0);
					b.triangleFacing(a,c,e,s,0,0); b.triangleFacing(a,e,c,-s,0,0);
				}
			}
		}
		return b.mesh();
	}
	private static void quad(MeshBuilder3D b,float[] a,float[] c,float[] e,float[] g,float fx,float fy,float fz){
		float u1=dist(a,c)/b.uvMetres,v1=dist(c,e)/b.uvMetres;
		int i0=b.vertex(a[0],a[1],a[2],fx,fy,fz,0,v1),i1=b.vertex(c[0],c[1],c[2],fx,fy,fz,u1,v1),i2=b.vertex(e[0],e[1],e[2],fx,fy,fz,u1,0),i3=b.vertex(g[0],g[1],g[2],fx,fy,fz,0,0);
		b.quad(i0,i1,i2,i3,fx,fy,fz);
		// flat shading: the normals of this face
		float[] nrm=faceNormal(a,c,e,fx,fy,fz);
		for(int i:new int[]{i0,i1,i2,i3})b.setNormal(i,nrm[0],nrm[1],nrm[2]);
	}
	private static void quadWall(MeshBuilder3D b,float[] a,float[] c,float[] e,float[] g,float fx,float fy,float fz){ quad(b,a,c,e,g,fx,fy,fz); }
	private static void tri(MeshBuilder3D b,float[] a,float[] c,float[] e,float fx,float fy,float fz){
		float[] nrm=faceNormal(a,c,e,fx,fy,fz);
		int i0=b.vertex(a[0],a[1],a[2],nrm[0],nrm[1],nrm[2],0,1),i1=b.vertex(c[0],c[1],c[2],nrm[0],nrm[1],nrm[2],dist(a,c)/b.uvMetres,1),i2=b.vertex(e[0],e[1],e[2],nrm[0],nrm[1],nrm[2],dist(a,c)/b.uvMetres/2,0);
		b.triangleFacing(i0,i1,i2,fx,fy,fz);
	}
	private static float[] faceNormal(float[] a,float[] c,float[] e,float fx,float fy,float fz){
		float ux=c[0]-a[0],uy=c[1]-a[1],uz=c[2]-a[2],vx=e[0]-a[0],vy=e[1]-a[1],vz=e[2]-a[2];
		float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx,l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
		if(l==0)return new float[]{fx,fy,fz};
		if(nx*fx+ny*fy+nz*fz<0){ nx=-nx; ny=-ny; nz=-nz; }
		return new float[]{nx/l,ny/l,nz/l};
	}
	private static float dist(float[] a,float[] b){ float x=a[0]-b[0],y=a[1]-b[1],z=a[2]-b[2]; return (float)Math.sqrt(x*x+y*y+z*z); }

	private static Presets3D.Made tower(Recipe3D r){
		float h=r.number("height"),w=r.number("width"); int sides=r.integer("sides");
		Kit3D k=new Kit3D();
		k.b.uvMetres=12; // (the office facade: four floors of 3 m a texture)
		if(sides==4)k.block(0,0,0,w,h,w);
		else k.mesh(Shapes3D.prism(w/2,h,sides),new float[]{0,h/2,0},Math3D.quatIdentity(),ONE);
		k.slot(1);
		switch(r.text("top")){
			case "spire": k.cone(0,h,0,w*0.35f,0,h*0.25f,Math.max(4,sides)); break;
			case "dome": k.mesh(Shapes3D.hemisphere(w*0.45f,32),new float[]{0,h+w*0.225f,0},Math3D.quatIdentity(),ONE); break;
			default: k.block(0,h,0,w*0.6f,1.2f,w*0.6f);
		}
		return made(k,"paint/silver");
	}
	private static Presets3D.Made shop(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"),t=0.25f;
		Presets3D.Made m=new Presets3D.Made(null);
		List<float[]> front=new ArrayList<>();
		front.add(new float[]{-w*0.25f,0.6f,w*0.4f,h*0.55f});
		front.add(new float[]{w*0.3f,0,1.1f,Math.min(2.3f,h-0.4f)});
		m.parts.add(new Presets3D.Part("wall-front","Front Wall",0,null,new float[]{0,0,d/2},NONE,Presets3D.wallMesh(w+t*2,h,t,front,true,1.5f),"interior/plaster",false));
		m.parts.add(new Presets3D.Part("wall-back","Back Wall",0,null,new float[]{0,0,-d/2},new float[]{0,180,0},Presets3D.wallMesh(w+t*2,h,t,List.of(),true,1.5f),"interior/plaster",false));
		m.parts.add(new Presets3D.Part("wall-right","Right Wall",0,null,new float[]{w/2,0,0},new float[]{0,90,0},Presets3D.wallMesh(d,h,t,List.of(),true,1.5f),"interior/plaster",false));
		m.parts.add(new Presets3D.Part("wall-left","Left Wall",0,null,new float[]{-w/2,0,0},new float[]{0,-90,0},Presets3D.wallMesh(d,h,t,List.of(),true,1.5f),"interior/plaster",false));
		MeshBuilder3D fl=new MeshBuilder3D(); fl.uvMetres=2; fl.box(0,0.05f,0,w/2,0.05f,d/2);
		m.parts.add(new Presets3D.Part("floor","Floor",0,null,NONE,NONE,fl.mesh(),"interior/tiles",false));
		MeshBuilder3D rf=new MeshBuilder3D(); rf.uvMetres=2; rf.box(0,h+0.1f,0,w/2+t,0.1f,d/2+t);
		m.parts.add(new Presets3D.Part("roof","Roof",0,null,NONE,NONE,rf.mesh(),"stone/concrete",false));
		Kit3D gl=new Kit3D(); gl.block(-w*0.25f,0.6f,0,w*0.4f,h*0.55f,0.02f);
		m.parts.add(new Presets3D.Part("window","Window",0,"wall-front",NONE,NONE,gl.mesh(),"glass",false));
		Kit3D aw=new Kit3D();
		aw.mesh(Primitives3D.box(w/2+0.2f,0.03f,0.6f),new float[]{0,h*0.82f,t/2+0.55f},Math3D.quatAxisAngle(1,0,0,20),ONE);
		m.parts.add(new Presets3D.Part("awning","Awning",0,"wall-front",NONE,NONE,aw.mesh(),"fabric/"+(r.is("awning","yellow")?"white":r.text("awning").equals("green")?"grey":r.text("awning")),false));
		// the sign: a button in the 3D space (its text the author's), on the front wall over the awning
		float sh=Math.max(0.3f,h*0.12f);
		Presets3D.Part sign=new Presets3D.Part("sign","Sign",0,null,new float[]{0,h-sh/2-0.03f,d/2+t/2+0.03f},NONE,null,"",false);
		sign.board=new float[]{w*0.6f,sh};
		m.parts.add(sign);
		Kit3D dr=new Kit3D(); dr.block(0.55f,0,0,1.09f,Math.min(2.3f,h-0.4f)-0.01f,0.04f);
		m.parts.add(new Presets3D.Part("door-leaf","Door",0,"wall-front",new float[]{w*0.3f-0.55f,0,t/2},NONE,dr.mesh(),"glass/tinted",true));
		return m;
	}
	private static Presets3D.Made block(Recipe3D r){
		int n=r.integer("buildings"); float d=r.number("depth"),lo=r.number("lowest"),hi=Math.max(lo,r.number("highest")),bw=r.number("width");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D(); k.b.uvMetres=12;
		float x=-n*bw/2;
		for(int j=0;j<n;j++){
			float w=bw*rng.range(0.8f,1f),h=rng.range(lo,hi);
			k.slot(0).block(x+bw/2,0,0,w,h,d*rng.range(0.85f,1));
			k.slot(1).block(x+bw/2,h,0,w*0.5f,rng.range(0.8f,2.5f),d*0.3f);
			x+=bw;
		}
		return made(k,"stone/concrete");
	}
	private static Presets3D.Made castle(Recipe3D r){
		float s=r.number("size"),wh=r.number("wallheight"); int towers=r.integer("towers");
		Kit3D k=new Kit3D(); k.b.uvMetres=3;
		float rad=s/2,t=1.4f;
		float[][] corners=new float[towers][];
		for(int i=0;i<towers;i++){ double a=Math.PI*2*i/towers+Math.PI/towers; corners[i]=new float[]{(float)Math.sin(a)*rad,(float)Math.cos(a)*rad}; }
		for(int i=0;i<towers;i++){
			float[] a=corners[i],b=corners[(i+1)%towers];
			float len=(float)Math.hypot(b[0]-a[0],b[1]-a[1]),turn=(float)Math.toDegrees(Math.atan2(b[0]-a[0],b[1]-a[1]))-90;
			float cx=(a[0]+b[0])/2,cz=(a[1]+b[1])/2;
			k.slot(0).box(cx,wh/2,cz,len,wh,t,turn);
			int merlons=Math.max(2,(int)(len/1.6f));
			for(int m=0;m<merlons;m++){
				float u=(m+0.5f)/merlons;
				k.box(a[0]+(b[0]-a[0])*u,wh+0.45f,a[1]+(b[1]-a[1])*u,len/merlons*0.5f,0.9f,t,turn);
			}
			if(i==0){ // a gate in the first wall: a darker arch
				k.slot(2).mesh(Shapes3D.arch(3.2f,4,0.5f,t+0.2f,16),new float[]{cx,2,cz},Math3D.quatAxisAngle(0,1,0,turn),ONE);
			}
		}
		float tr=Math.max(1.8f,s*0.09f);
		for(float[] c:corners){
			k.slot(0).cylinder(c[0],0,c[1],tr,wh*1.5f,20);
			if(r.flag("roofs"))k.slot(1).cone(c[0],wh*1.5f,c[1],tr*1.25f,0,tr*2.2f,20);
			else for(int m=0;m<8;m++){ double a=Math.PI*2*m/8; k.slot(0).box(c[0]+(float)Math.sin(a)*tr*0.85f,wh*1.5f+0.45f,c[1]+(float)Math.cos(a)*tr*0.85f,0.8f,0.9f,0.8f,(float)Math.toDegrees(a)); }
		}
		return made(k,"roof/slate","wood/dark");
	}
	private static Presets3D.Made temple(Recipe3D r){
		int tiers=r.integer("tiers"); float s=r.number("size"),th=r.number("tierheight");
		Kit3D k=new Kit3D(); k.b.uvMetres=2;
		k.slot(2).block(0,0,0,s*1.3f,0.6f,s*1.3f);
		float y=0.6f;
		for(int i=0;i<tiers;i++){
			float w=s*(1-0.12f*i);
			k.slot(0).block(0,y,0,w,th*0.7f,w);
			y+=th*0.7f;
			k.slot(1).mesh(Shapes3D.prism(w*0.9f,th*0.3f,4),new float[]{0,y+th*0.15f,0},Math3D.quatAxisAngle(0,1,0,45),new float[]{1,1,1});
			k.cone(0,y,0,w*0.95f,w*0.55f,th*0.3f,4);
			y+=th*0.3f;
		}
		k.slot(3).cylinder(0,y,0,0.12f,th*1.2f,10);
		return made(k,"roof/slate","stone/concrete","metal/gold");
	}

	// ================================================================== vehicles

	/** a wheel lying along X: tyre (slot 1: rubber) and hub (slot 2: metal), centred */
	private static Render3DScene.Mesh wheel(float radius,float width){
		Kit3D k=new Kit3D();
		float[] side=Math3D.quatAxisAngle(0,0,1,90);
		k.mesh(Shapes3D.torus(radius-width*0.3f,width*0.6f,28,10),NONE,side,new float[]{1,1,1});
		k.mesh(Primitives3D.cylinder(radius-width*0.3f,width*0.35f,24),NONE,side,ONE);
		k.slot(1).mesh(Primitives3D.cylinder(radius*0.55f,width*0.38f,20),NONE,side,ONE);
		for(int i=0;i<5;i++){ double a=Math.PI*2*i/5; k.box(width*0.4f,(float)Math.sin(a)*radius*0.3f,(float)Math.cos(a)*radius*0.3f,0.02f,radius*0.08f,radius*0.08f); }
		return k.mesh();
	}
	private static void wheels(Presets3D.Made m,String prefix,float[][] at,float radius,float width){
		String[] names={"Front Left Wheel","Front Right Wheel","Back Left Wheel","Back Right Wheel"};
		Render3DScene.Mesh wm=wheel(radius,width);
		for(int i=0;i<at.length;i++){
			Presets3D.Part p=new Presets3D.Part(prefix+"wheel-"+(i+1),i<4?names[i]:"Wheel",i<4?0:i+1,null,at[i],new float[]{0,0,0},wm,"rubber",false);
			p.slotLooks.add("metal/silver");
			p.spinAxis='x';
			m.parts.add(p);
		}
	}
	private static String paint(Recipe3D r){ return "paint/"+r.text("color"); }

	private static Presets3D.Made car(Recipe3D r){
		String body=r.text("body"); float l=r.number("length"),w=l*0.41f,wr=l*0.075f;
		boolean tall=body.equals("suv"),low=body.equals("sports");
		float bodyH=l*(tall?0.2f:low?0.11f:0.15f),base=wr*0.75f;
		Kit3D k=new Kit3D();
		k.mesh(Shapes3D.roundedBox(w,bodyH,l,bodyH*0.35f,3),new float[]{0,base+bodyH/2,0},Math3D.quatIdentity(),ONE);
		// the cabin: where it starts and ends along the car, and how high
		float cf,cb,ch=l*(tall?0.13f:low?0.075f:0.11f);
		switch(body){
			case "hatchback": cf=0.2f; cb=-0.42f; break;
			case "wagon": case "suv": cf=0.2f; cb=-0.45f; break;
			case "pickup": cf=0.18f; cb=-0.12f; break;
			case "sports": cf=0.05f; cb=-0.3f; break;
			default: cf=0.18f; cb=-0.28f;
		}
		float cl=(cf-cb)*l,cz=(cf+cb)/2*l;
		k.slot(1).mesh(Shapes3D.roundedBox(w*0.86f,ch,cl,ch*0.3f,3),new float[]{0,base+bodyH+ch/2-0.02f,cz},Math3D.quatIdentity(),ONE);
		k.slot(0).block(0,base+bodyH+ch-0.03f,cz,w*0.8f,0.04f,cl*0.8f); // its roof over the glass
		if(body.equals("pickup")){ k.block(-w/2+0.04f,base+bodyH,-l*0.32f,0.06f,0.3f,l*0.34f).block(w/2-0.04f,base+bodyH,-l*0.32f,0.06f,0.3f,l*0.34f).block(0,base+bodyH,-l/2+0.04f,w,0.3f,0.06f); }
		k.slot(2).block(-w*0.32f,base+bodyH*0.55f,l/2-0.01f,w*0.18f,bodyH*0.2f,0.04f).block(w*0.32f,base+bodyH*0.55f,l/2-0.01f,w*0.18f,bodyH*0.2f,0.04f);
		k.slot(3).block(-w*0.34f,base+bodyH*0.6f,-l/2+0.01f,w*0.16f,bodyH*0.16f,0.04f).block(w*0.34f,base+bodyH*0.6f,-l/2+0.01f,w*0.16f,bodyH*0.16f,0.04f);
		Presets3D.Made m=made(k,"glass/tinted","light/headlight","light/tail");
		float wx=w/2-wr*0.35f,wz=l*0.33f;
		wheels(m,"",new float[][]{{-wx,wr,wz},{wx,wr,wz},{-wx,wr,-wz},{wx,wr,-wz}},wr,wr*0.6f);
		return m;
	}
	private static Presets3D.Made truck(Recipe3D r){
		float l=r.number("length"),w=2.4f,wr=0.5f;
		Kit3D k=new Kit3D();
		k.mesh(Shapes3D.roundedBox(w,2.2f,1.9f,0.15f,3),new float[]{0,wr+1.3f,l/2-0.95f},Math3D.quatIdentity(),ONE);
		k.slot(1).block(0,wr+1.5f,l/2-0.02f,w*0.85f,0.8f,0.05f);
		k.slot(2).block(0,wr+0.2f,-0.95f,w,0.25f,l-1.9f);
		k.slot(3).block(0,wr+0.45f,-1.0f,w+0.05f,2.6f,l-2.1f);
		Presets3D.Made m=made(k,"glass/tinted","plastic/black","paint/silver");
		wheels(m,"",new float[][]{{-w/2+0.2f,wr,l/2-1.1f},{w/2-0.2f,wr,l/2-1.1f},{-w/2+0.2f,wr,-l/2+1.2f},{w/2-0.2f,wr,-l/2+1.2f},{-w/2+0.2f,wr,-l/2+2.4f},{w/2-0.2f,wr,-l/2+2.4f}},wr,0.4f);
		return m;
	}
	private static Presets3D.Made bus(Recipe3D r){
		float l=r.number("length"),w=2.5f,h=3,wr=0.5f;
		Kit3D k=new Kit3D();
		k.mesh(Shapes3D.roundedBox(w,h,l,0.2f,3),new float[]{0,wr*0.6f+h/2,0},Math3D.quatIdentity(),ONE);
		k.slot(1).block(-w/2-0.005f,wr*0.6f+h*0.45f,0,0.01f,h*0.35f,l*0.86f).block(w/2+0.005f,wr*0.6f+h*0.45f,0,0.01f,h*0.35f,l*0.86f).block(0,wr*0.6f+h*0.35f,l/2+0.005f,w*0.9f,h*0.45f,0.01f);
		Presets3D.Made m=made(k,"glass/tinted");
		wheels(m,"",new float[][]{{-w/2+0.25f,wr,l/2-2},{w/2-0.25f,wr,l/2-2},{-w/2+0.25f,wr,-l/2+2.5f},{w/2-0.25f,wr,-l/2+2.5f}},wr,0.35f);
		return m;
	}
	private static Presets3D.Made train(Recipe3D r){
		String kind=r.text("kind"); int cars=r.integer("cars");
		float cl=kind.equals("bullet")?25:20,w=kind.equals("bullet")?3.4f:2.9f,h=kind.equals("locomotive")?3.6f:3.4f,gap=0.8f;
		Presets3D.Made m=new Presets3D.Made(null);
		float total=cars*cl+(cars-1)*gap,z=total/2-cl/2;
		for(int c=0;c<cars;c++){
			Kit3D k=new Kit3D();
			boolean head=c==0&&!kind.equals("locomotive");
			if(kind.equals("locomotive")&&c==0){
				k.mesh(Primitives3D.cylinder(1.2f,cl*0.35f,24),new float[]{0,2.2f,cl*0.1f},Math3D.quatAxisAngle(1,0,0,90),ONE);
				k.block(0,1,-cl*0.3f,w,h-1,cl*0.35f).block(0,1,0,w*0.9f,0.4f,cl).cylinder(0,3.2f,cl*0.35f,0.35f,1.2f,16);
				k.slot(1).block(0,2.2f,-cl*0.3f,w+0.01f,0.8f,cl*0.25f);
			}else{
				k.mesh(Shapes3D.roundedBox(w,h-0.9f,head&&kind.equals("bullet")?cl*0.75f:cl,0.3f,3),new float[]{0,0.9f+(h-0.9f)/2,head&&kind.equals("bullet")?-cl*0.125f:0},Math3D.quatIdentity(),ONE);
				if(head&&kind.equals("bullet"))k.mesh(Primitives3D.sphere(1,24,12),new float[]{0,1.6f,cl*0.25f},Math3D.quatIdentity(),new float[]{w/2,1.2f,cl*0.3f});
				k.slot(1).block(-w/2-0.005f,1.9f,0,0.01f,1.0f,cl*0.8f).block(w/2+0.005f,1.9f,0,0.01f,1.0f,cl*0.8f);
				if(head)k.block(0,1.9f,(kind.equals("bullet")?cl*0.42f:cl/2+0.005f),w*0.7f,0.8f,0.01f);
			}
			k.slot(2).block(0,0.3f,cl*0.33f,w*0.8f,0.6f,2.6f).block(0,0.3f,-cl*0.33f,w*0.8f,0.6f,2.6f);
			Presets3D.Made one=new Presets3D.Made(k.mesh());
			Presets3D.Part p=new Presets3D.Part("car-"+(c+1),"Car",c+1,null,new float[]{0,0,z},NONE,one.mesh,paint(r),false);
			p.slotLooks.add("glass/tinted"); p.slotLooks.add("plastic/black");
			m.parts.add(p);
			z-=cl+gap;
		}
		return m;
	}
	private static Presets3D.Made bicycle(Recipe3D r){
		float s=r.number("size"),wr=0.34f*s;
		Kit3D k=new Kit3D();
		float[] bb={0,wr*0.9f,0},seat={0,wr*2.4f,-0.18f*s},head={0,wr*2.3f,0.42f*s},rear={0,wr,-0.52f*s},front={0,wr,0.6f*s};
		float tr=0.018f*s;
		k.rod(bb,seat,tr,8).rod(seat,head,tr,8).rod(bb,head,tr,8).rod(bb,rear,tr*0.8f,8).rod(seat,rear,tr*0.8f,8).rod(head,front,tr,8);
		k.rod(head,new float[]{0,wr*2.6f,0.38f*s},tr,8).rod(new float[]{-0.25f*s,wr*2.6f,0.38f*s},new float[]{0.25f*s,wr*2.6f,0.38f*s},tr,8);
		k.slot(1).mesh(Shapes3D.roundedBox(0.12f*s,0.05f*s,0.26f*s,0.02f*s,2),new float[]{0,wr*2.5f,-0.2f*s},Math3D.quatIdentity(),ONE);
		Presets3D.Made m=made(k,"plastic/black");
		Kit3D wk=new Kit3D();
		float[] side=Math3D.quatAxisAngle(0,0,1,90);
		wk.mesh(Shapes3D.torus(wr-0.02f*s,0.04f*s,32,8),NONE,side,ONE);
		wk.slot(1);
		for(int i=0;i<12;i++){ double a=Math.PI*i/12; wk.rod(new float[]{0,(float)Math.sin(a)*(wr-0.04f),(float)Math.cos(a)*(wr-0.04f)},new float[]{0,-(float)Math.sin(a)*(wr-0.04f),-(float)Math.cos(a)*(wr-0.04f)},0.003f*s,4); }
		Render3DScene.Mesh wm=wk.mesh();
		for(int i=0;i<2;i++){
			Presets3D.Part p=new Presets3D.Part("wheel-"+(i+1),i==0?"Front Wheel":"Back Wheel",0,null,i==0?front:rear,NONE,wm,"rubber",false);
			p.slotLooks.add("metal/silver"); p.spinAxis='x';
			m.parts.add(p);
		}
		return m;
	}
	private static Presets3D.Made boat(Recipe3D r){
		float l=r.number("length"),w=l*0.36f,h=l*0.16f;
		String kind=r.text("kind");
		MeshBuilder3D b=new MeshBuilder3D();
		// the hull: sections from the stern (-Z) to the bow (+Z), each a U narrowing toward the bow
		int sec=12,round=8;
		int[][] ring=new int[sec+1][round+1];
		for(int i=0;i<=sec;i++){
			float t=(float)i/sec,z=-l/2+l*t;
			float half=w/2*(t<0.6f?1-0.15f*(1-t/0.6f):(float)Math.sqrt(Math.max(0,1-(t-0.6f)/0.4f)));
			float keel=h*(t>0.7f?(t-0.7f)/0.3f*0.6f:0);
			for(int j=0;j<=round;j++){
				double a=Math.PI*j/round;
				float x=(float)Math.cos(a)*half,y=keel+h*(1-(float)Math.sin(a))*(1-keel/h*0.5f);
				ring[i][j]=b.vertex(x,y,z,(float)Math.cos(a),-(float)Math.sin(a),0,t,(float)j/round);
			}
		}
		for(int i=0;i<sec;i++)for(int j=0;j<round;j++){ double a=Math.PI*(j+0.5)/round; b.quad(ring[i][j],ring[i+1][j],ring[i+1][j+1],ring[i][j+1],(float)Math.cos(a),-(float)Math.sin(a),0); }
		b.slot=1;
		b.box(0,h*0.92f,0,w*0.46f,0.02f,l*0.4f); // the deck
		if(kind.equals("motor"))b.box(0,h+h*0.5f,-l*0.1f,w*0.3f,h*0.5f,l*0.18f);
		Render3DScene.Mesh hull=b.meshSmoothed();
		Presets3D.Made m=new Presets3D.Made(hull);
		m.slotLooks.add("wood/planks");
		if(kind.equals("sail")){
			Kit3D mast=new Kit3D();
			mast.cylinder(0,h,l*0.08f,0.04f*l/6,l*1.1f,10).rod(new float[]{0,h+0.4f,l*0.08f},new float[]{0,h+0.4f,-l*0.38f},0.03f*l/6,8);
			MeshBuilder3D s=mast.b; s.slot=1;
			int a=s.vertex(0,h+0.45f,l*0.06f,1,0,0,0,1),c=s.vertex(0,h+0.45f,-l*0.36f,1,0,0,1,1),e=s.vertex(0,h+l*1.05f,l*0.06f,1,0,0,0,0);
			s.triangleFacing(a,c,e,1,0,0); s.triangleFacing(a,e,c,-1,0,0);
			Presets3D.Part p=new Presets3D.Part("mast","Mast",0,null,NONE,NONE,mast.mesh(),"wood/dark",false);
			p.slotLooks.add("fabric/white");
			m.parts.add(p);
		}
		return m;
	}
	private static Presets3D.Made plane(Recipe3D r){
		float l=r.number("length"),rad=l*0.065f;
		Kit3D k=new Kit3D();
		k.mesh(Primitives3D.capsule(rad,l*0.4f,24,12),new float[]{0,rad*2.2f,0},Math3D.quatAxisAngle(1,0,0,90),new float[]{1,1,1});
		k.box(0,rad*2.0f,l*0.08f,l*1.1f,rad*0.25f,l*0.16f);                 // the wings
		k.box(0,rad*2.6f,-l*0.42f,l*0.36f,rad*0.15f,l*0.09f);               // the tailplane
		k.box(0,rad*3.4f,-l*0.42f,rad*0.15f,rad*1.6f,l*0.1f);               // the fin
		k.slot(1).mesh(Shapes3D.roundedBox(rad*1.2f,rad*0.8f,l*0.16f,rad*0.3f,2),new float[]{0,rad*3.0f,l*0.12f},Math3D.quatIdentity(),ONE);
		k.slot(2).rod(new float[]{-rad*1.5f,rad*2,l*0.1f},new float[]{-rad*1.5f,0.15f*l/9,l*0.1f},rad*0.12f,8).rod(new float[]{rad*1.5f,rad*2,l*0.1f},new float[]{rad*1.5f,0.15f*l/9,l*0.1f},rad*0.12f,8);
		Presets3D.Made m=made(k,"glass/tinted","plastic/black");
		Kit3D pk=new Kit3D();
		pk.cone(0,0,0,rad*0.5f,0,rad*0.8f,16);
		pk.slot(1).box(0,0,0,rad*0.25f,l*0.24f,rad*0.08f).box(0,0,0,l*0.24f,rad*0.25f,rad*0.08f);
		Render3DScene.Mesh pm=pk.mesh();
		Presets3D.Part p=new Presets3D.Part("propeller","Propeller",0,null,new float[]{0,rad*2.2f,l*0.4f+rad*1.4f},new float[]{90,0,0},pm,"paint/silver",false);
		p.slotLooks.add("plastic/black"); p.spinAxis='y';
		m.parts.add(p);
		return m;
	}
	private static Presets3D.Made helicopter(Recipe3D r){
		float l=r.number("length"),s=l/9;
		Kit3D k=new Kit3D();
		k.mesh(Primitives3D.sphere(1,24,12),new float[]{0,1.5f*s,1.2f*s},Math3D.quatIdentity(),new float[]{1.2f*s,1.1f*s,2.0f*s});
		k.rod(new float[]{0,1.7f*s,-0.5f*s},new float[]{0,2.0f*s,-l*0.55f},0.35f*s,0.15f*s,12);
		k.box(0,2.5f*s,-l*0.55f,0.1f*s,1.0f*s,0.6f*s);
		k.slot(1).mesh(Primitives3D.sphere(1,20,10),new float[]{0,1.7f*s,2.2f*s},Math3D.quatIdentity(),new float[]{0.9f*s,0.7f*s,1.0f*s});
		k.slot(2).box(-0.8f*s,0.1f*s,0.8f*s,0.1f*s,0.1f*s,3.6f*s).box(0.8f*s,0.1f*s,0.8f*s,0.1f*s,0.1f*s,3.6f*s).rod(new float[]{-0.8f*s,0.1f*s,1.6f*s},new float[]{-0.5f*s,0.9f*s,1.6f*s},0.05f*s,6).rod(new float[]{0.8f*s,0.1f*s,1.6f*s},new float[]{0.5f*s,0.9f*s,1.6f*s},0.05f*s,6);
		k.slot(2).cylinder(0,2.6f*s,0.9f*s,0.12f*s,0.5f*s,10);
		Presets3D.Made m=made(k,"glass/tinted","plastic/black");
		Kit3D rk=new Kit3D();
		rk.cylinder(0,0,0,0.25f*s,0.15f*s,12);
		for(int i=0;i<4;i++)rk.box(0,0.1f*s,0,0.25f*s,0.04f*s,l*0.48f,i*90);
		Presets3D.Part p=new Presets3D.Part("rotor","Rotor",0,null,new float[]{0,3.05f*s,0.9f*s},NONE,rk.mesh(),"plastic/black",false);
		p.spinAxis='y'; m.parts.add(p);
		Kit3D tk=new Kit3D(); tk.box(0,0,0,0.05f*s,1.4f*s,0.15f*s).box(0,0,0,0.05f*s,0.15f*s,1.4f*s);
		Presets3D.Part tp=new Presets3D.Part("tailrotor","Tail Rotor",0,null,new float[]{0.15f*s,2.4f*s,-l*0.58f},NONE,tk.mesh(),"plastic/black",false);
		tp.spinAxis='x'; m.parts.add(tp);
		return m;
	}
	private static Presets3D.Made rocket(Recipe3D r){
		float h=r.number("height"),rad=h*0.06f;
		Kit3D k=new Kit3D();
		k.cylinder(0,h*0.08f,0,rad,h*0.67f,32);
		k.slot(1).cone(0,h*0.75f,0,rad,0,h*0.25f,32);
		k.slot(2).cone(0,0,0,rad*0.6f,rad*0.85f,h*0.08f,24);
		for(int i=0;i<4;i++){ double a=Math.PI/2*i; k.slot(1).box((float)Math.sin(a)*rad*1.3f,h*0.14f,(float)Math.cos(a)*rad*1.3f,rad*0.08f,h*0.14f,rad*0.9f,(float)Math.toDegrees(a)); }
		return made(k,"paint/red","plastic/black");
	}

	// ================================================================== along a path

	/** The path with its corners rounded (radius `corner`): points every so often round each corner */
	static float[][] rounded(float[][] p,float corner){
		if(p.length<3||corner<=0)return p;
		List<float[]> out=new ArrayList<>();
		out.add(p[0]);
		for(int i=1;i+1<p.length;i++){
			float[] a=p[i-1],b=p[i],c=p[i+1];
			float l1=dist(a,b),l2=dist(b,c);
			float cut=Math.min(corner,Math.min(l1,l2)*0.45f);
			if(cut<1e-3f){ out.add(b); continue; }
			float[] s={b[0]+(a[0]-b[0])*cut/l1,b[1]+(a[1]-b[1])*cut/l1,b[2]+(a[2]-b[2])*cut/l1};
			float[] e={b[0]+(c[0]-b[0])*cut/l2,b[1]+(c[1]-b[1])*cut/l2,b[2]+(c[2]-b[2])*cut/l2};
			int steps=8;
			for(int k=0;k<=steps;k++){
				float t=(float)k/steps,u=1-t;
				// a quadratic curve from s through the corner b to e
				out.add(new float[]{u*u*s[0]+2*u*t*b[0]+t*t*e[0],u*u*s[1]+2*u*t*b[1]+t*t*e[1],u*u*s[2]+2*u*t*b[2]+t*t*e[2]});
			}
		}
		out.add(p[p.length-1]);
		return out.toArray(new float[0][]);
	}
	/** each point's way across the path (in the ground plane, to the left of the way it runs) */
	static float[][] sides(float[][] p){
		float[][] s=new float[p.length][];
		for(int i=0;i<p.length;i++){
			float[] a=p[Math.max(0,i-1)],b=p[Math.min(p.length-1,i+1)];
			float dx=b[0]-a[0],dz=b[2]-a[2],l=(float)Math.sqrt(dx*dx+dz*dz);
			if(l<1e-6f){ s[i]=i>0?s[i-1]:new float[]{1,0}; continue; }
			s[i]=new float[]{-dz/l,dx/l};
		}
		return s;
	}
	/** A strip along the path from `from` to `to` across it (metres from the middle, left positive), `up` above it, facing up */
	static void strip(MeshBuilder3D b,float[][] p,float[][] s,float from,float to,float up){
		float along=0;
		int pa=-1,pb=-1;
		for(int i=0;i<p.length;i++){
			if(i>0)along+=dist(p[i-1],p[i]);
			int a=b.vertex(p[i][0]+s[i][0]*from,p[i][1]+up,p[i][2]+s[i][1]*from,0,1,0,from/b.uvMetres,along/b.uvMetres);
			int c=b.vertex(p[i][0]+s[i][0]*to,p[i][1]+up,p[i][2]+s[i][1]*to,0,1,0,to/b.uvMetres,along/b.uvMetres);
			if(pa>=0)b.quad(pa,pb,c,a,0,1,0);
			pa=a; pb=c;
		}
	}
	/** A box along the path: from..to across, y0..y1 above it; its top and both sides */
	static void band(MeshBuilder3D b,float[][] p,float[][] s,float from,float to,float y0,float y1){
		strip(b,p,s,from,to,y1);
		for(int side=0;side<2;side++){
			float x=side==0?from:to,outward=side==0?(from<to?-1:1):(from<to?1:-1);
			float along=0;
			int pa=-1,pb=-1;
			for(int i=0;i<p.length;i++){
				if(i>0)along+=dist(p[i-1],p[i]);
				float nx=s[i][0]*outward,nz=s[i][1]*outward;
				int a=b.vertex(p[i][0]+s[i][0]*x,p[i][1]+y0,p[i][2]+s[i][1]*x,nx,0,nz,along/b.uvMetres,(y1-y0)/b.uvMetres);
				int c=b.vertex(p[i][0]+s[i][0]*x,p[i][1]+y1,p[i][2]+s[i][1]*x,nx,0,nz,along/b.uvMetres,0);
				if(pa>=0)b.quad(pa,a,c,pb,nx,0,nz);
				pa=a; pb=c;
			}
		}
	}
	/** Points every `step` metres along the path: where each one is and the way across there */
	static List<float[]> every(float[][] p,float step,float offset){
		List<float[]> out=new ArrayList<>();
		float[][] s=sides(p);
		float next=offset,run=0;
		for(int i=1;i<p.length;i++){
			float l=dist(p[i-1],p[i]);
			while(next<=run+l+1e-4f){
				float t=l<=0?0:(next-run)/l;
				out.add(new float[]{p[i-1][0]+(p[i][0]-p[i-1][0])*t,p[i-1][1]+(p[i][1]-p[i-1][1])*t,p[i-1][2]+(p[i][2]-p[i-1][2])*t,s[i][0],s[i][1]});
				next+=step;
			}
			run+=l;
		}
		return out;
	}
	private static float[][] path(Recipe3D r,String cornerParam){
		float[][] p=r.points("path");
		if(p.length<2)p=new float[][]{{0,0,-5},{0,0,5}}; // (no path yet: a short straight piece to see)
		return cornerParam==null?p:rounded(p,r.number(cornerParam));
	}

	private static Presets3D.Made street(Recipe3D r){
		float[][] p=path(r,"corner"),s=sides(p);
		float half=r.integer("lanes")*r.number("lanewidth")/2,pv=r.number("pavement");
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=4;
		strip(b,p,s,-half,half,0.06f);
		if(r.flag("lines")){
			b.slot=1; b.uvMetres=1;
			// the edges, and dashed lines between the lanes
			strip(b,p,s,half-0.35f,half-0.2f,0.07f); strip(b,p,s,-half+0.2f,-half+0.35f,0.07f);
			int lanes=r.integer("lanes");
			for(int lane=1;lane<lanes;lane++){
				float x=-half+lane*2*half/lanes;
				for(float[] q:every(p,6,1.5f)){
					float[] dir={-q[4],0,q[3]};
					float[] a={q[0]-dir[0]*1.5f,q[1],q[2]-dir[2]*1.5f},c={q[0]+dir[0]*1.5f,q[1],q[2]+dir[2]*1.5f};
					strip(b,new float[][]{a,c},new float[][]{{q[3],q[4]},{q[3],q[4]}},x-0.06f,x+0.06f,0.07f);
				}
			}
		}
		Presets3D.Made m;
		if(pv>0){
			b.slot=2; b.uvMetres=2;
			band(b,p,s,half,half+pv,-0.1f,0.18f); band(b,p,s,-half-pv,-half,-0.1f,0.18f);
		}
		m=new Presets3D.Made(b.mesh());
		m.slotLooks.add("paint/white"); m.slotLooks.add("stone/concrete");
		return m;
	}
	private static Presets3D.Made footpath(Recipe3D r){
		float[][] p=path(r,"corner"),s=sides(p);
		float half=r.number("width")/2;
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=2;
		strip(b,p,s,-half,half,0.02f);
		return new Presets3D.Made(b.mesh());
	}
	private static Presets3D.Made rail(Recipe3D r){
		float[][] p=path(r,"corner"),s=sides(p);
		float g=r.number("gauge")/2;
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=2;
		band(b,p,s,-g-0.9f,g+0.9f,0,0.2f);
		b.slot=1; b.uvMetres=1;
		band(b,p,s,g,g+0.07f,0.32f,0.45f); band(b,p,s,-g-0.07f,-g,0.32f,0.45f);
		b.slot=2;
		for(float[] q:every(p,0.6f,0.3f)){
			float turn=(float)Math.toDegrees(Math.atan2(q[3],q[4]));
			b.add(Primitives3D.box(g+0.35f,0.07f,0.12f),Math3D.trs(new float[]{q[0],q[1]+0.26f,q[2]},Math3D.quatAxisAngle(0,1,0,turn+90),new float[]{1,1,1}));
		}
		Presets3D.Made m=new Presets3D.Made(b.mesh());
		m.slotLooks.add("metal/iron"); m.slotLooks.add("wood/dark");
		return m;
	}
	private static Presets3D.Made fence(Recipe3D r){
		float[][] p=path(r,null),s=sides(p);
		float h=r.number("height"); int rails=r.integer("rails");
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=1;
		for(int k=0;k<rails;k++){ float y=h*(0.3f+0.6f*(rails==1?0.5f:(float)k/(rails-1))); band(b,p,s,-0.02f,0.02f,y-0.05f,y+0.05f); }
		for(float[] q:every(p,r.number("spacing"),0))b.box(q[0],q[1]+h/2,q[2],0.05f,h/2,0.05f);
		float[] last=p[p.length-1]; b.box(last[0],last[1]+h/2,last[2],0.05f,h/2,0.05f);
		return new Presets3D.Made(b.mesh());
	}
	private static Presets3D.Made wall(Recipe3D r){
		float[][] p=path(r,null),s=sides(p);
		float h=r.number("height"),t=r.number("thickness")/2;
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=1.5f;
		band(b,p,s,-t,t,-0.1f,h);
		// the ends
		for(int e=0;e<2;e++){
			int i=e==0?0:p.length-1; float[] q=p[i];
			float dx=-s[i][1],dz=s[i][0]; if(e==0){ dx=-dx; dz=-dz; }
			b.rect(q[0],q[1]+h/2-0.05f,q[2],s[i][0]*t,0,s[i][1]*t,0,h/2+0.05f,0,dx,0,dz,0,0);
		}
		return new Presets3D.Made(b.mesh());
	}
	private static Presets3D.Made river(Recipe3D r){
		float[][] p=path(r,"corner"),s=sides(p);
		float half=r.number("width")/2;
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=4;
		strip(b,p,s,-half,half,-0.25f);
		b.slot=1; b.uvMetres=2;
		// the banks: from the water's edge up to the ground
		for(int side=-1;side<=1;side+=2){
			float in=side*half,out=side*(half+1.2f);
			float along=0; int pa=-1,pb=-1;
			for(int i=0;i<p.length;i++){
				if(i>0)along+=dist(p[i-1],p[i]);
				int a=b.vertex(p[i][0]+s[i][0]*in,p[i][1]-0.5f,p[i][2]+s[i][1]*in,0,1,0,0,along/2);
				int c=b.vertex(p[i][0]+s[i][0]*out,p[i][1]+0.02f,p[i][2]+s[i][1]*out,0,1,0,1,along/2);
				if(pa>=0)b.quad(pa,pb,c,a,0,1,0);
				pa=a; pb=c;
			}
		}
		Presets3D.Made m=new Presets3D.Made(b.meshSmoothed());
		m.slotLooks.add("ground/dirt");
		return m;
	}
}
