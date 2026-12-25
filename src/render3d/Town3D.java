import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Bigger made places (3D-MODELER-SPEC-ja.md §3.2, §6.1, version 2's rest): a dungeon of rooms and corridors, a network of
 * streets with crossings, and a town district (the streets with buildings and trees on their blocks). The district's buildings
 * are presets made whole and flattened into one mesh each ({@link #flatten}): far things, not houses to go into (a house
 * preset placed on a block is). Every one stands on y = 0 with its middle at the origin; the same recipe makes the same place.
 */
final class Town3D {
	private Town3D(){}

	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,"m"); }
	private static Recipe3D.Param i(String name,int min,int max,int def){ return Recipe3D.Param.integer(name,min,max,def); }

	static void register(){
		Presets3D.register(new Presets3D.Info("room/dungeon",Presets3D.BACKGROUND,"A dungeon: rooms joined by corridors; each seed another","",Town3D::dungeon,
			i("rooms",2,24,7),n("size",12,200,40),n("smallest",2,20,4),n("largest",3,40,9),n("corridor",1,6,2),n("height",2,10,3),
			Recipe3D.Param.flag("ceiling",true),Recipe3D.Param.choice("floor","stone","wood","tiles","concrete","grass"),Recipe3D.Param.choice("walls","stone","brick","concrete","plaster","wood"),Recipe3D.Param.flag("lamps",true)));
		Presets3D.register(new Presets3D.Info("road/network",Presets3D.DECOR,"Streets in a grid with crossings, the blocks between them raised as pavement","ground/asphalt",Town3D::network,
			i("blocksx",1,12,3),i("blocksz",1,12,3),n("blocksize",10,200,40),i("lanes",1,6,2),n("lanewidth",2,5,3.2f)));
		Presets3D.register(new Presets3D.Info("town/district",Presets3D.DECOR,"A town district: streets, and buildings and trees on the blocks; each seed another town","ground/asphalt",Town3D::district,
			i("blocksx",1,8,3),i("blocksz",1,8,3),n("blocksize",20,200,40),i("lanes",1,6,2),Recipe3D.Param.choice("buildings","mixed","houses","offices"),
			i("perblock",1,6,4),Recipe3D.Param.flag("trees",true)));
	}

	// ================================================================== a dungeon

	private static Presets3D.Made dungeon(Recipe3D r){
		int n=Math.round(r.number("size")),rooms=r.integer("rooms"),cw=Math.max(1,Math.round(r.number("corridor")));
		int lo=Math.max(2,Math.round(r.number("smallest"))),hi=Math.max(lo,Math.round(r.number("largest")));
		float h=r.number("height");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		boolean[][] open=new boolean[n][n];
		List<int[]> made=new ArrayList<>(); // x, z, w, d of each room (cells)
		for(int tries=0;made.size()<rooms&&tries<rooms*60;tries++){
			int w=lo+rng.nextInt(hi-lo+1),d=lo+rng.nextInt(hi-lo+1);
			if(w>=n-2||d>=n-2)continue;
			int x=1+rng.nextInt(n-w-1),z=1+rng.nextInt(n-d-1);
			boolean clash=false;
			for(int[] o:made)if(x-1<o[0]+o[2]&&x+w+1>o[0]&&z-1<o[1]+o[3]&&z+d+1>o[1]){ clash=true; break; }
			if(clash)continue;
			made.add(new int[]{x,z,w,d});
			for(int a=x;a<x+w;a++)for(int b=z;b<z+d;b++)open[a][b]=true;
		}
		// corridors: each room to the next in the order they lie from west to east, round a corner
		made.sort((a,b)->a[0]+a[2]/2-(b[0]+b[2]/2));
		for(int k=1;k<made.size();k++){
			int[] a=made.get(k-1),b=made.get(k);
			int ax=a[0]+a[2]/2,az=a[1]+a[3]/2,bx=b[0]+b[2]/2,bz=b[1]+b[3]/2;
			boolean xFirst=rng.nextFloat()<0.5f;
			int cx=xFirst?bx:ax,cz=xFirst?az:bz;
			carve(open,ax,az,cx,cz,cw); carve(open,cx,cz,bx,bz,cw);
		}
		float off=n/2f;
		Presets3D.Made m=new Presets3D.Made(null);
		MeshBuilder3D floor=new MeshBuilder3D(); floor.uvMetres=2;
		MeshBuilder3D ceil=new MeshBuilder3D(); ceil.uvMetres=2;
		MeshBuilder3D walls=new MeshBuilder3D(); walls.uvMetres=1.5f;
		for(int z=0;z<n;z++){
			// the floor and ceiling: a run of open cells along x at a time
			for(int x=0;x<n;){
				if(!open[x][z]){ x++; continue; }
				int e=x; while(e<n&&open[e][z])e++;
				float cx=(x+e)/2f-off,cz=z+0.5f-off,hx=(e-x)/2f;
				floor.rect(cx,0,cz,hx,0,0,0,0,-0.5f,0,1,0,x,z);
				ceil.rect(cx,h,cz,hx,0,0,0,0,0.5f,0,-1,0,x,z);
				x=e;
			}
		}
		// the walls: where an open cell meets a closed one (or the edge), facing into the open cell; runs merged
		int[][] dirs={{0,-1},{0,1},{1,0},{-1,0}};
		for(int[] d:dirs){
			boolean alongX=d[0]==0;
			for(int line=0;line<n;line++){
				for(int t=0;t<n;){
					int x=alongX?t:line,z=alongX?line:t;
					if(!wallAt(open,x,z,d)){ t++; continue; }
					int e=t;
					while(e<n&&wallAt(open,alongX?e:line,alongX?line:e,d))e++;
					float len=(e-t)/2f,mid=(t+e)/2f-off;
					float edge=alongX?line+0.5f-off+d[1]*0.5f:line+0.5f-off+d[0]*0.5f;
					float cx=alongX?mid:edge,cz=alongX?edge:mid;
					walls.rect(cx,h/2,cz,alongX?len:0,0,alongX?0:len,0,h/2,0,-d[0],0,-d[1],t,0);
					t=e;
				}
			}
		}
		m.parts.add(new Presets3D.Part("floor","Floor",0,null,new float[3],new float[3],floor.mesh(),floorLook(r.text("floor")),false));
		m.parts.add(new Presets3D.Part("walls","Walls",0,null,new float[3],new float[3],walls.mesh(),wallLook(r.text("walls")),false));
		if(r.flag("ceiling"))m.parts.add(new Presets3D.Part("ceiling","Ceiling",0,null,new float[3],new float[3],ceil.mesh(),"stone/rock",false));
		if(r.flag("lamps")){
			int k=1;
			for(int[] room:made){
				if(k>12)break; // (the renderers light with at most 16 lights)
				float x=room[0]+room[2]/2f-off,z=room[1]+room[3]/2f-off;
				Kit3D lk=new Kit3D(); lk.ball(0,0,0,0.12f,1,1,1,12);
				m.parts.add(new Presets3D.Part("lamp-"+k,"Lamp",k,null,new float[]{x,h-0.3f,z},new float[3],lk.mesh(),"glow/warm",false));
				m.light("lamp-"+k+"-light","lamp-"+k,new float[]{0,-0.2f,0},Math.max(3,(room[2]*room[2]+room[3]*room[3])*0.2f),0xFFC890);
				k++;
			}
		}
		// where the rooms are (for scripts: the first room's middle is the start)
		m.rooms=new ArrayList<>();
		for(int[] room:made)m.rooms.add(new float[]{room[0]+room[2]/2f-off,0,room[1]+room[3]/2f-off});
		return m;
	}
	private static boolean wallAt(boolean[][] open,int x,int z,int[] d){
		if(!open[x][z])return false;
		int nx=x+d[0],nz=z+d[1];
		return nx<0||nz<0||nx>=open.length||nz>=open.length||!open[nx][nz];
	}
	private static void carve(boolean[][] open,int x0,int z0,int x1,int z1,int w){
		int n=open.length;
		for(int x=Math.min(x0,x1);x<=Math.max(x0,x1);x++)for(int z=Math.min(z0,z1);z<=Math.max(z0,z1);z++)
			for(int a=0;a<w;a++)for(int b=0;b<w;b++){
				int px=x+a-w/2,pz=z+b-w/2;
				if(px>0&&pz>0&&px<n-1&&pz<n-1)open[px][pz]=true;
			}
	}
	private static String floorLook(String f){
		switch(f){ case "tiles": return "interior/tiles"; case "carpet": return "interior/carpet"; case "stone": return "stone/cobblestone"; case "concrete": return "stone/concrete"; case "grass": return "ground/grass"; default: return "wood/planks"; }
	}
	private static String wallLook(String w){
		switch(w){ case "brick": return "stone/brick"; case "wood": return "wood/panels"; case "concrete": return "stone/concrete"; case "stone": return "stone/rock"; case "wallpaper": return "interior/wallpaper"; default: return "interior/plaster"; }
	}

	// ================================================================== streets in a grid

	/** The streets of a grid of bx × bz blocks of `size` (each block's middle; the streets between and round them) */
	static Render3DScene.Mesh streets(int bx,int bz,float size,int lanes,float laneWidth,List<float[]> blocks){
		float road=lanes*laneWidth,half=road/2;
		float w=bx*size,d=bz*size;
		MeshBuilder3D b=new MeshBuilder3D(); b.uvMetres=4;
		// the roads: lines along x at each z boundary, along z at each x boundary (the asphalt as one sheet under them)
		for(int k=0;k<=bz;k++){ float z=-d/2+k*size; b.rect(0,0.06f,z,w/2+half,0,0,0,0,-half,0,1,0,0,0); }
		for(int k=0;k<=bx;k++){ float x=-w/2+k*size; for(int j=0;j<bz;j++){ float z=-d/2+j*size+size/2; b.rect(x,0.06f,z,half,0,0,0,0,-(size/2-half),0,1,0,0,0); } }
		// the dashed middle lines, kept out of the crossings
		b.slot=1; b.uvMetres=1;
		for(int k=0;k<=bz;k++)for(int j=0;j<bx;j++){
			float z=-d/2+k*size,x0=-w/2+j*size+half+1,x1=-w/2+(j+1)*size-half-1;
			for(float x=x0;x+3<=x1;x+=6)b.rect(x+1.5f,0.07f,z,1.5f,0,0,0,0,-0.06f,0,1,0,0,0);
		}
		for(int k=0;k<=bx;k++)for(int j=0;j<bz;j++){
			float x=-w/2+k*size,z0=-d/2+j*size+half+1,z1=-d/2+(j+1)*size-half-1;
			for(float z=z0;z+3<=z1;z+=6)b.rect(x,0.07f,z+1.5f,0.06f,0,0,0,0,-1.5f,0,1,0,0,0);
		}
		// the blocks: raised pavement
		b.slot=2; b.uvMetres=2;
		for(int i=0;i<bx;i++)for(int j=0;j<bz;j++){
			float cx=-w/2+i*size+size/2,cz=-d/2+j*size+size/2;
			b.box(cx,0.09f,cz,size/2-half,0.09f,size/2-half,8);
			if(blocks!=null)blocks.add(new float[]{cx,0.18f,cz,size-road});
		}
		return b.mesh();
	}
	private static Presets3D.Made network(Recipe3D r){
		Presets3D.Made m=new Presets3D.Made(streets(r.integer("blocksx"),r.integer("blocksz"),r.number("blocksize"),r.integer("lanes"),r.number("lanewidth"),null));
		m.slotLooks.add("paint/white"); m.slotLooks.add("stone/concrete");
		return m;
	}

	// ================================================================== a town district

	private static Presets3D.Made district(Recipe3D r){
		List<float[]> blocks=new ArrayList<>();
		Presets3D.Made m=new Presets3D.Made(null);
		Presets3D.Part streets=new Presets3D.Part("streets","Streets",0,null,new float[3],new float[3],
			streets(r.integer("blocksx"),r.integer("blocksz"),r.number("blocksize"),r.integer("lanes"),3.2f,blocks),"ground/asphalt",false);
		streets.slotLooks.add("paint/white"); streets.slotLooks.add("stone/concrete");
		m.parts.add(streets);
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		String kind=r.text("buildings");
		int per=r.integer("perblock"),number=1,trees=1;
		for(float[] blk:blocks){
			float inner=blk[3];
			int cols=per<=1?1:2,rows=(per+1)/2;
			float cw=inner/cols,cd=inner/rows;
			for(int k=0;k<per;k++){
				int cx=k%cols,cz=k/cols;
				float x=blk[0]-inner/2+cw*(cx+0.5f),z=blk[2]-inner/2+cd*(cz+0.5f);
				boolean office=kind.equals("offices")||kind.equals("mixed")&&rng.nextFloat()<0.4f;
				long seed=r.seed*7919+number;
				String recipe=office
					?"building/tower height "+Recipe3D.num(Math.round(rng.range(12,45)))+", width "+Recipe3D.num(Math.max(4,Math.min(cw,cd)*0.7f))+", sides 4 seed "+seed
					:"building/house width "+Recipe3D.num(Math.max(4,Math.min(10,cw*0.7f)))+", depth "+Recipe3D.num(Math.max(4,Math.min(9,cd*0.6f)))+", floors "+(1+rng.nextInt(2))
						+", roof "+new String[]{"gable","hip","gable","flat"}[rng.nextInt(4)]+", walls "+new String[]{"plaster","brick","wood","plaster"}[rng.nextInt(4)]
						+", roofcolor "+new String[]{"red","grey","brown"}[rng.nextInt(3)]+", lamps false seed "+seed;
				Presets3D.Made b=Presets3D.made(Presets3D.recipe(recipe,null));
				Presets3D.Made flat=flatten(b,Presets3D.materialFor(Presets3D.recipe(recipe,null)));
				// facing the nearer street across the block
				float turn=cz==0?180:0;
				Presets3D.Part p=new Presets3D.Part("building-"+number,"Building",number,null,new float[]{x,blk[1],z},new float[]{0,turn,0},flat.mesh,flat.slotLooks.get(0),false);
				for(int s=1;s<flat.slotLooks.size();s++)p.slotLooks.add(flat.slotLooks.get(s));
				m.parts.add(p);
				number++;
			}
			if(r.flag("trees"))for(int t=0;t<4;t++){
				float edge=inner/2-1.2f;
				float x=blk[0]+(t%2==0?-edge:edge),z=blk[2]+(t<2?-edge:edge);
				// (always the first version's tree: a saved town keeps its shape, and a town's many trees stay light)
				Recipe3D tr=Presets3D.recipe("nature/tree@1 height "+Recipe3D.num(Math.round(rng.range(4,7)))+" seed "+(r.seed*31+trees),null);
				Presets3D.Made tm=flatten(Presets3D.made(tr),"nature/bark");
				Presets3D.Part p=new Presets3D.Part("tree-"+trees,"Tree",trees,null,new float[]{x,blk[1],z},new float[]{0,rng.range(0,360),0},tm.mesh,tm.slotLooks.get(0),false);
				for(int s=1;s<tm.slotLooks.size();s++)p.slotLooks.add(tm.slotLooks.get(s));
				m.parts.add(p);
				trees++;
			}
		}
		return m;
	}

	/**
	 * A made thing as one mesh: its own mesh and every part's (lights left out), each part where it is, their material slots
	 * gathered (one slot a material preset). slotLooks[0] is the first slot's (the thing's own: `look`).
	 */
	static Presets3D.Made flatten(Presets3D.Made made,String look){
		MeshBuilder3D b=new MeshBuilder3D();
		Map<String,Integer> slots=new LinkedHashMap<>();
		slots.put(look==null||look.isEmpty()?"plastic/white":look,0);
		if(made.mesh!=null)add(b,made.mesh,Math3D.identity(),slots,slotsOf(look,made.slotLooks));
		Map<String,float[]> worlds=new java.util.HashMap<>();
		for(Presets3D.Part p:made.parts){
			float[] parent=p.under==null?Math3D.identity():worlds.getOrDefault(p.under,Math3D.identity());
			float[] w=Math3D.mul(parent,Math3D.trs(p.position,Math3D.quatFromEuler(p.rotation[0],p.rotation[1],p.rotation[2]),new float[]{1,1,1}));
			worlds.put(p.key,w);
			if(p.mesh!=null)add(b,p.mesh,w,slots,slotsOf(p.material,p.slotLooks));
		}
		Presets3D.Made out=new Presets3D.Made(b.mesh());
		out.slotLooks.addAll(slots.keySet());
		return out;
	}
	private static List<String> slotsOf(String first,List<String> rest){ List<String> l=new ArrayList<>(); l.add(first==null||first.isEmpty()?"plastic/white":first); l.addAll(rest); return l; }
	private static void add(MeshBuilder3D b,Render3DScene.Mesh m,float[] w,Map<String,Integer> slots,List<String> looks){
		for(int t=0;t<m.triangleCount();t++){
			int s=m.triangleSlots[t];
			String look=s<looks.size()?looks.get(s):looks.get(0);
			Integer slot=slots.get(look);
			if(slot==null){ slot=slots.size(); slots.put(look,slot); }
			b.slot=slot;
			int base=b.vertexCount();
			for(int k=0;k<3;k++){
				int v=m.indices[t*3+k];
				float[] p=Math3D.transformPoint(w,m.positions[v*3],m.positions[v*3+1],m.positions[v*3+2]);
				float nx=m.normals[v*3],ny=m.normals[v*3+1],nz=m.normals[v*3+2];
				float qx=w[0]*nx+w[4]*ny+w[8]*nz,qy=w[1]*nx+w[5]*ny+w[9]*nz,qz=w[2]*nx+w[6]*ny+w[10]*nz;
				float l=(float)Math.sqrt(qx*qx+qy*qy+qz*qz); if(l>0){ qx/=l; qy/=l; qz/=l; }
				b.vertex(p[0],p[1],p[2],qx,qy,qz,m.uvs[v*2],m.uvs[v*2+1]);
			}
			b.triangle(base,base+1,base+2);
		}
	}
}
