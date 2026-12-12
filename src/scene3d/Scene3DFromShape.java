import java.awt.image.BufferedImage;
import java.util.ArrayList;
import java.util.List;

/**
 * The author's own shapes (3D-MODELER-SPEC-ja.md §8, version 4): a recipe made from a shape's outline or a picture
 * (`create model3D from lathe of card shape "Outline"`, `… from extrude of …`, `… from heightmap of card picture`), its points
 * or heights copied into the recipe so the shape or picture may go; `bake3D` (a recipe made into a mesh of its own whose
 * vertices a script can change, the recipe kept as bakedFrom) and `merge3D` (models put in one, which baking makes one mesh).
 */
final class Scene3DFromShape {
	private Scene3DFromShape(){}

	/** The pixels a metre of the card's 3D space (its pixelsPerMeter; 100 without one) */
	static float ppm(OCardBase owner){
		Scene3DPart part=owner==null?null:Scene3DWorld.of(owner,false);
		return part!=null?part.settings("pixelspermeter").pixelsPerMeter:100;
	}

	// ================================================================== from a shape

	/** Every stroke of a shape's outline as points in the shape's rect (pixels, turned as the shape is), curves cut into pieces */
	static List<List<float[]>> strokes(OShape sh){
		List<List<float[]>> out=new ArrayList<>();
		java.awt.geom.PathIterator it=sh.geometry().getPathIterator(null);
		double[] c=new double[6];
		double x=0,y=0;
		List<float[]> cur=null;
		while(!it.isDone()){
			int type=it.currentSegment(c);
			it.next();
			switch(type){
				case java.awt.geom.PathIterator.SEG_MOVETO:
					cur=new ArrayList<>(); out.add(cur);
					x=c[0]; y=c[1]; cur.add(turned(sh,x,y)); break;
				case java.awt.geom.PathIterator.SEG_LINETO:
					if(cur==null){ cur=new ArrayList<>(); out.add(cur); }
					x=c[0]; y=c[1]; cur.add(turned(sh,x,y)); break;
				case java.awt.geom.PathIterator.SEG_QUADTO:
					if(cur==null){ cur=new ArrayList<>(); out.add(cur); }
					for(int k=1;k<=16;k++){ double t=k/16.0,u=1-t; cur.add(turned(sh,u*u*x+2*u*t*c[0]+t*t*c[2],u*u*y+2*u*t*c[1]+t*t*c[3])); }
					x=c[2]; y=c[3]; break;
				case java.awt.geom.PathIterator.SEG_CUBICTO:
					if(cur==null){ cur=new ArrayList<>(); out.add(cur); }
					for(int k=1;k<=16;k++){ double t=k/16.0,u=1-t;
						cur.add(turned(sh,u*u*u*x+3*u*u*t*c[0]+3*u*t*t*c[2]+t*t*t*c[4],u*u*u*y+3*u*u*t*c[1]+3*u*t*t*c[3]+t*t*t*c[5])); }
					x=c[4]; y=c[5]; break;
				default: break;
			}
		}
		out.removeIf(s->s.size()<2);
		return out;
	}
	private static float[] turned(OShape sh,double px,double py){
		if(sh.rotation!=0){
			double a=Math.toRadians(sh.rotation),cx=sh.width/2.0,cy=sh.height/2.0;
			double x=px-cx,y=py-cy;
			px=cx+x*Math.cos(a)-y*Math.sin(a); py=cy+x*Math.sin(a)+y*Math.cos(a);
		}
		return new float[]{(float)px,(float)py};
	}

	/** A lathe's recipe from a shape's first stroke: its leftmost point on the axis side, its lowest at y = 0 */
	static String lathe(OShape sh,float ppm) throws xTalkException {
		List<List<float[]>> s=strokes(sh);
		if(s.isEmpty()||s.get(0).size()<2)throw new xTalkException("The shape has no outline to turn");
		List<float[]> line=s.get(0);
		float minX=Float.MAX_VALUE,maxY=-Float.MAX_VALUE;
		for(float[] p:line){ minX=Math.min(minX,p[0]); maxY=Math.max(maxY,p[1]); }
		StringBuilder b=new StringBuilder();
		int count=0;
		for(float[] p:line){
			if(++count>Recipe3D.MAX_POINTS)break;
			if(b.length()>0)b.append(';');
			b.append(ONode3D.num((p[0]-minX)/ppm)).append(',').append(ONode3D.num((maxY-p[1])/ppm));
		}
		return "shape/lathe profile "+b;
	}

	/** An extrusion's recipe from a shape's strokes (each closed): seen from the front, its middle at 0,0 */
	static String extrude(OShape sh,float ppm) throws xTalkException {
		List<List<float[]>> s=strokes(sh);
		List<float[][]> cs=new ArrayList<>();
		for(List<float[]> l:s)if(l.size()>=3)cs.add(l.toArray(new float[0][]));
		if(cs.isEmpty())throw new xTalkException("The shape has no closed outline to extrude");
		return "shape/extrude outline "+contours(cs,sh.width/2f,sh.height/2f,ppm);
	}
	private static String contours(List<float[][]> cs,float cx,float cy,float ppm){
		StringBuilder b=new StringBuilder();
		int total=0;
		for(float[][] c:cs){
			StringBuilder one=new StringBuilder();
			for(float[] p:c){
				if(++total>Recipe3D.MAX_CONTOUR_POINTS)break;
				if(one.length()>0)one.append(';');
				one.append(ONode3D.num((p[0]-cx)/ppm)).append(',').append(ONode3D.num((cy-p[1])/ppm));
			}
			if(one.length()==0)continue;
			if(b.length()>0)b.append('|');
			b.append(one);
		}
		return b.toString();
	}

	// ================================================================== from a picture

	/** Whether a pixel is ink: not see-through and dark */
	private static boolean ink(int argb){
		if((argb>>>24)<128)return false;
		int r=argb>>16&255,g=argb>>8&255,bl=argb&255;
		return r*299+g*587+bl*114<128*1000;
	}
	/** The card's or background's picture (its paint layers on it), or an error when it has none */
	static BufferedImage picture(OCardBase cb) throws xTalkException {
		BufferedImage p=cb==null?null:cb.composite();
		if(p==null)throw new xTalkException("There is no picture to read");
		return p;
	}

	/**
	 * An extrusion's recipe from a picture's dark shapes: their outlines traced (marching squares on the picture, at most 256
	 * cells across), simplified, seen from the front with the ink's middle at 0,0
	 */
	static String extrude(BufferedImage pic,float ppm) throws xTalkException {
		int w=pic.getWidth(),h=pic.getHeight();
		int step=Math.max(1,(Math.max(w,h)+255)/256);
		int gw=(w+step-1)/step+2,gh=(h+step-1)/step+2;
		boolean[] in=new boolean[gw*gh];
		int minX=Integer.MAX_VALUE,minY=Integer.MAX_VALUE,maxX=-1,maxY=-1;
		for(int gy=1;gy<gh-1;gy++)for(int gx=1;gx<gw-1;gx++){
			int px=Math.min(w-1,(gx-1)*step+step/2),py=Math.min(h-1,(gy-1)*step+step/2);
			if(ink(pic.getRGB(px,py))){ in[gy*gw+gx]=true; minX=Math.min(minX,px); maxX=Math.max(maxX,px); minY=Math.min(minY,py); maxY=Math.max(maxY,py); }
		}
		if(maxX<0)throw new xTalkException("The picture has nothing dark to extrude");
		List<float[][]> loops=trace(in,gw,gh);
		List<float[][]> cs=new ArrayList<>();
		for(float[][] l:loops){
			float[][] px=new float[l.length][];
			for(int i=0;i<l.length;i++)px[i]=new float[]{(l[i][0]-1)*step+step/2f,(l[i][1]-1)*step+step/2f};
			float[][] s=simplify(px,0.75f*step);
			if(s.length>=3&&Math.abs(Author3D.area(s))>step*step)cs.add(s);
		}
		if(cs.isEmpty())throw new xTalkException("The picture has nothing dark to extrude");
		return "shape/extrude outline "+contours(cs,(minX+maxX)/2f,(minY+maxY)/2f,ppm);
	}
	/** The edges between ink and not of a grid, joined into closed loops (cell corners; the grid's border is never ink) */
	private static List<float[][]> trace(boolean[] in,int gw,int gh){
		// each edge with ink on its left: from corner to corner (corners numbered y·(gw+1)+x)
		java.util.Map<Integer,List<Integer>> next=new java.util.HashMap<>();
		int cw=gw+1;
		for(int y=0;y<gh;y++)for(int x=0;x<gw;x++){
			if(!in[y*gw+x])continue;
			// the cell's four sides that face no ink, clockwise in screen terms (y down) so ink stays on one side
			if(y==0||!in[(y-1)*gw+x])add(next,y*cw+x+1,y*cw+x);           // top: right → left
			if(x==gw-1||!in[y*gw+x+1])add(next,(y+1)*cw+x+1,y*cw+x+1);    // right: bottom → top
			if(y==gh-1||!in[(y+1)*gw+x])add(next,(y+1)*cw+x,(y+1)*cw+x+1); // bottom: left → right
			if(x==0||!in[y*gw+x-1])add(next,y*cw+x,(y+1)*cw+x);           // left: top → bottom
		}
		List<float[][]> loops=new ArrayList<>();
		while(!next.isEmpty()){
			int start=next.keySet().iterator().next();
			List<float[]> pts=new ArrayList<>();
			int at=start;
			for(int guard=0;guard<4*gw*gh;guard++){
				List<Integer> outs=next.get(at);
				if(outs==null)break;
				int to=outs.remove(outs.size()-1);
				if(outs.isEmpty())next.remove(at);
				pts.add(new float[]{at%cw,at/cw});
				at=to;
				if(at==start)break;
			}
			if(pts.size()>=3)loops.add(pts.toArray(new float[0][]));
		}
		return loops;
	}
	private static void add(java.util.Map<Integer,List<Integer>> m,int from,int to){ m.computeIfAbsent(from,k->new ArrayList<>(2)).add(to); }
	/** Fewer points along a closed outline (Douglas-Peucker, within tol) */
	static float[][] simplify(float[][] c,float tol){
		if(c.length<4)return c;
		// cut at the point furthest from the first, then simplify the two halves
		int far=0; double fd=-1;
		for(int i=1;i<c.length;i++){ double d=Math.hypot(c[i][0]-c[0][0],c[i][1]-c[0][1]); if(d>fd){ fd=d; far=i; } }
		boolean[] keep=new boolean[c.length];
		keep[0]=keep[far]=true;
		dp(c,0,far,tol,keep);
		float[][] wrap=java.util.Arrays.copyOf(c,c.length+1); wrap[c.length]=c[0];
		boolean[] k2=new boolean[c.length+1];
		dp(wrap,far,c.length,tol,k2);
		for(int i=far;i<c.length;i++)keep[i]|=k2[i];
		List<float[]> out=new ArrayList<>();
		for(int i=0;i<c.length;i++)if(keep[i])out.add(c[i]);
		return out.toArray(new float[0][]);
	}
	private static void dp(float[][] c,int a,int b,float tol,boolean[] keep){
		if(b<=a+1)return;
		double dx=c[b][0]-c[a][0],dy=c[b][1]-c[a][1],l=Math.hypot(dx,dy);
		int best=-1; double bd=tol;
		for(int i=a+1;i<b;i++){
			double d=l==0?Math.hypot(c[i][0]-c[a][0],c[i][1]-c[a][1]):Math.abs(dy*(c[i][0]-c[a][0])-dx*(c[i][1]-c[a][1]))/l;
			if(d>bd){ bd=d; best=i; }
		}
		if(best<0)return;
		keep[best]=true;
		dp(c,a,best,tol,keep); dp(c,best,b,tol,keep);
	}

	/** A height map's recipe from a picture: its brightness (see-through: 0) at res × res points, the size in metres by ppm */
	static String heightmap(BufferedImage pic,float ppm,int res){
		res=Math.max(2,Math.min(128,res));
		int w=pic.getWidth(),h=pic.getHeight();
		byte[] out=new byte[res*res];
		for(int z=0;z<res;z++)for(int x=0;x<res;x++){
			int x0=x*w/res,x1=Math.max(x0+1,(x+1)*w/res),y0=z*h/res,y1=Math.max(y0+1,(z+1)*h/res);
			long sum=0; int count=0;
			for(int y=y0;y<y1&&y<h;y+=Math.max(1,(y1-y0)/4))for(int xx=x0;xx<x1&&xx<w;xx+=Math.max(1,(x1-x0)/4)){
				int c=pic.getRGB(xx,y);
				int a=c>>>24,lum=((c>>16&255)*299+(c>>8&255)*587+(c&255)*114)/1000;
				sum+=lum*a/255; count++;
			}
			out[z*res+x]=(byte)(count==0?0:sum/count);
		}
		return "ground/heightmap heights "+java.util.Base64.getEncoder().encodeToString(out)+", width "+ONode3D.num(w/ppm)+", depth "+ONode3D.num(h/ppm);
	}

	// ================================================================== bake3D

	/**
	 * bake3D: the model's recipe (or, for a model with models in it, theirs too) made into a mesh of its own, saved like a
	 * script's mesh; its material slots keep their looks; the recipe stays in bakedFrom. A figure keeps the pose it is in.
	 */
	static void bake(ONode3D n) throws xTalkException {
		if(n.kind!=ONode3D.MODEL)throw new xTalkException("bake3D bakes a model3D");
		Scene3DPart part=n.part();
		List<ONode3D> merged=new ArrayList<>();
		for(ONode3D c:n.children())if(c.kind==ONode3D.MODEL&&c.partKey.isEmpty()&&c.attachBone.isEmpty())merged.add(c);
		boolean own=!n.recipe.isEmpty()||n.isScriptMesh()||!n.asset.isEmpty()||merged.isEmpty(); // (a primitive alone: its own)
		ScriptMesh sm=new ScriptMesh();
		List<String> looks=new ArrayList<>();
		List<OMaterial3DCopy> copies=new ArrayList<>();
		if(own||!n.partKey.isEmpty()){
			Render3DScene.Mesh m=n.restMesh();
			if(m!=null&&m.vertexCount()>0){ // (a merged model's own empty mesh: nothing)
				append(sm,m,Math3D.identity(),0);
				int slots=Math.max(1,m.slots.size());
				List<String> sl=Scene3DPresets.slotLooks(n);
				for(int i=0;i<slots;i++)copies.add(new OMaterial3DCopy(n,i,i>=1&&i-1<sl.size()?sl.get(i-1):null));
			}
		}
		// the models put in it (merge3D): their meshes in its space, their slots after its own
		float[] inv=Math3D.invert(n.world());
		for(ONode3D c:merged){
			Render3DScene.Mesh m=c.restMesh();
			if(m==null)continue;
			int first=copies.size();
			append(sm,m,Math3D.mul(inv,c.world()),first);
			List<String> sl=Scene3DPresets.slotLooks(c);
			for(int i=0;i<Math.max(1,m.slots.size());i++)copies.add(new OMaterial3DCopy(c,i,i>=1&&i-1<sl.size()?sl.get(i-1):null));
		}
		boolean hasParts=false;
		for(ONode3D c:n.children())if(!c.partKey.isEmpty())hasParts=true;
		if(sm.vertexCount()==0&&!hasParts)throw new xTalkException("There is nothing to bake in this model3D");
		String from=n.recipe;
		// the parts of a preset's model are baked each on its own (a door stays a node of its own)
		for(ONode3D c:n.children())if(!c.partKey.isEmpty()){
			if(c.kind==ONode3D.MODEL)bake(c);
			else c.partKey="";
		}
		if(!n.recipe.isEmpty())Scene3DPresets.dropBoards(n,java.util.Set.of());
		for(OMaterial3DCopy c:copies)c.read();
		n.bakeInto(sm,from);
		for(int i=0;i<copies.size();i++)copies.get(i).writeTo(n,i);
		for(ONode3D c:merged)part.removeNode(c);
		n.changed();
	}
	/** Adds a mesh moved by a matrix, its slots moved up by `firstSlot` */
	private static void append(ScriptMesh sm,Render3DScene.Mesh m,float[] world,int firstSlot){
		int base=sm.vertexCount(),n=m.vertexCount();
		float[] nm=Math3D.normalMatrix(world);
		float[] p=java.util.Arrays.copyOf(sm.positions,(base+n)*3),nr=java.util.Arrays.copyOf(sm.normals==null?new float[base*3]:sm.normals,(base+n)*3),uv=java.util.Arrays.copyOf(sm.uvs==null?new float[base*2]:sm.uvs,(base+n)*2);
		for(int v=0;v<n;v++){
			float[] q=Math3D.transformPoint(world,m.positions[v*3],m.positions[v*3+1],m.positions[v*3+2]);
			p[(base+v)*3]=q[0]; p[(base+v)*3+1]=q[1]; p[(base+v)*3+2]=q[2];
			float x=m.normals[v*3],y=m.normals[v*3+1],z=m.normals[v*3+2];
			float nx=nm[0]*x+nm[4]*y+nm[8]*z,ny=nm[1]*x+nm[5]*y+nm[9]*z,nz=nm[2]*x+nm[6]*y+nm[10]*z,l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
			if(l>0){ nx/=l; ny/=l; nz/=l; }
			nr[(base+v)*3]=nx; nr[(base+v)*3+1]=ny; nr[(base+v)*3+2]=nz;
			if(m.uvs!=null){ uv[(base+v)*2]=m.uvs[v*2]; uv[(base+v)*2+1]=m.uvs[v*2+1]; }
		}
		int t=m.triangleCount(),tb=sm.triangleCount();
		int[] idx=java.util.Arrays.copyOf(sm.indices,(tb+t)*3),sl=java.util.Arrays.copyOf(sm.slots,tb+t);
		for(int i=0;i<t*3;i++)idx[tb*3+i]=base+m.indices[i];
		for(int i=0;i<t;i++)sl[tb+i]=firstSlot+m.triangleSlots[i];
		sm.positions=p; sm.normals=nr; sm.uvs=uv; sm.indices=idx; sm.slots=sl;
		sm.revision++;
	}
	/** A material slot's values read before baking and written to the baked model's slot */
	private static final class OMaterial3DCopy {
		static final String[] PROPS={"color","alpha","metallic","roughness","emissive","unlit","doublesided","cutout","flat","texture","normaltexture","roughnesstexture","specular"};
		final ONode3D from; final int slot; final String look;
		final java.util.Map<String,String> values=new java.util.LinkedHashMap<>();
		OMaterial3DCopy(ONode3D from,int slot,String look){ this.from=from; this.slot=slot; this.look=look; }
		void read(){
			if(look!=null)return;
			from.updateMaterial(); // (the node's own material is brought up to date when it is drawn)
			OMaterial3D m=from.materialObject(slot,true);
			for(String p:PROPS){ String v=m.property(p); if(v!=null)values.put(p,v); }
		}
		void writeTo(ONode3D n,int s) throws xTalkException {
			OMaterial3D m=n.materialObject(s,true);
			if(look!=null){ m.setProperty("preset",look); return; }
			for(java.util.Map.Entry<String,String> e:values.entrySet()){
				if(e.getKey().endsWith("texture")&&(e.getValue().isEmpty()||e.getValue().equals("preset")))continue;
				try{ m.setProperty(e.getKey(),e.getValue()); }catch(xTalkException ignored){}
			}
		}
	}

	// ================================================================== merge3D

	/**
	 * merge3D: the models put in a new model3D (an empty mesh) at the middle of their feet; they keep their recipes and can
	 * be taken out again (set the parent … to none), or baked into its one mesh with bake3D
	 */
	static ONode3D merge(List<ONode3D> nodes,String name) throws xTalkException {
		if(nodes.size()<2)throw new xTalkException("merge3D needs two or more model3Ds");
		Scene3DPart part=nodes.get(0).part();
		for(ONode3D n:nodes){
			if(n.kind!=ONode3D.MODEL)throw new xTalkException("merge3D merges model3Ds");
			if(n.part()!=part)throw new xTalkException("merge3D merges model3Ds of one 3D space");
			if(!n.partKey.isEmpty())throw new xTalkException("A preset's part cannot be merged on its own");
		}
		float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
		for(ONode3D n:nodes){
			float[] b=Scene3DPresets.worldBounds(n);
			if(b==null){ b=n.worldPosition(); b=new float[]{b[0],b[1],b[2],b[0],b[1],b[2]}; }
			for(int i=0;i<3;i++){ lo[i]=Math.min(lo[i],b[i]); hi[i]=Math.max(hi[i],b[i+3]); }
		}
		ONode3D up=nodes.get(0).parentNode();
		ONode3D g=part.addNode(ONode3D.MODEL,name==null||name.isBlank()?International.t("Merged"):name);
		g.makeScriptMesh();
		g.position=new float[]{(lo[0]+hi[0])/2,lo[1],(lo[2]+hi[2])/2};
		if(up!=null){ g.setParentNode(up); }
		for(ONode3D n:nodes)n.setParentNode(g);
		g.changed();
		return g;
	}
}
