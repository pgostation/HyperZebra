import java.util.ArrayList;
import java.util.List;

/**
 * Putting things where they belong (3D-MODELER-SPEC-ja.md §6.3, version 2):
 * <pre>
 *   place3D model3D "Desk" on model3D "Floor" [at x,z]          its bottom on the other's top (a ground: its height there)
 *   place3D model3D "Shelf" against model3D "North Wall" [at x,z]  its back to the wall, turned to face away from it
 *   place3D model3D "Chair" beside model3D "Desk" [side front]   next to it on that side (front, back, left, right), facing it
 *   place3D model3D "Ken" inside model3D "Room"                  on the room's floor where there is most room
 *   scatter3D "nature/tree" count 30 on model3D "Ground" [within x1,z1,x2,z2] [spacing 2] [seed n]
 * </pre>
 * Places are worked out from the world boxes (Scene3DPresets.worldBounds) and the grounds' heights; what is placed moves (and
 * turns) as a whole, what is in it with it. A thing's front is +Z (the presets are made so).
 */
final class Scene3DPlace {
	private Scene3DPlace(){}

	static void place(ONode3D what,String how,ONode3D to,float[] at,String side) throws xTalkException {
		if(what==to||to.isOrIsInside(what))throw new xTalkException("A 3D thing cannot be put on itself");
		switch(how){
			case "on": on(what,to,at); break;
			case "against": against(what,to,at); break;
			case "beside": beside(what,to,side==null?"front":side); break;
			case "inside": inside(what,to); break;
			default: throw new xTalkException("Use place3D <model3D> on, against, beside or inside <model3D>");
		}
	}

	/** what's world box now */
	private static float[] box(ONode3D n) throws xTalkException {
		float[] b=Scene3DPresets.worldBounds(n);
		if(b==null)throw new xTalkException("{0} has no size to place it by",n.getShortName());
		return b;
	}
	/** Moves a node by a world offset */
	private static void move(ONode3D n,float dx,float dy,float dz){
		float[] p=n.worldPosition();
		n.setWorldPosition(new float[]{p[0]+dx,p[1]+dy,p[2]+dz});
	}
	/** Turns a node about Y to face a way (its +Z along dx,dz), keeping where its box's middle is */
	private static void face(ONode3D n,float dx,float dz) throws xTalkException {
		float yaw=(float)Math.toDegrees(Math.atan2(dx,dz));
		float[] b0=box(n);
		n.setWorldRotation(Math3D.quatAxisAngle(0,1,0,yaw));
		float[] b1=box(n);
		move(n,(b0[0]+b0[3])/2-(b1[0]+b1[3])/2,0,(b0[2]+b0[5])/2-(b1[2]+b1[5])/2);
	}
	/** The top of a thing under x,z: a ground's height there, else its box's top */
	private static float topAt(ONode3D to,float x,float z) throws xTalkException {
		Recipe3D r=to.recipe.isEmpty()?null:Presets3D.recipe(to.recipe,null);
		if(r!=null&&r.kind.id.startsWith("ground/")){
			String h=Scene3DPresets.height(Float.toString(x),Float.toString(z),to);
			if(!h.isEmpty())return Float.parseFloat(h);
		}
		// a room: its floor
		for(ONode3D c:to.children())if(c.partKey.equals("floor"))return box(c)[4];
		return box(to)[4];
	}

	private static void on(ONode3D what,ONode3D to,float[] at) throws xTalkException {
		float[] tb=box(to);
		float x=at!=null?at[0]:(tb[0]+tb[3])/2,z=at!=null?at[1]:(tb[2]+tb[5])/2;
		float[] b=box(what);
		move(what,x-(b[0]+b[3])/2,0,z-(b[2]+b[5])/2);
		b=box(what);
		move(what,0,topAt(to,x,z)-b[1],0);
	}

	private static void against(ONode3D what,ONode3D wall,float[] at) throws xTalkException {
		// the wall's face: its +Z (a room's walls face into the room: Presets3D)
		float[] nrm=Math3D.rotate(wall.worldRotation(),new float[]{0,0,1});
		float l=(float)Math.sqrt(nrm[0]*nrm[0]+nrm[2]*nrm[2]);
		if(l<1e-4f)throw new xTalkException("{0} stands no way to put things against",wall.getShortName());
		float nx=nrm[0]/l,nz=nrm[2]/l;
		face(what,nx,nz);
		float[] wb=box(wall),b=box(what);
		float wcx=(wb[0]+wb[3])/2,wcz=(wb[2]+wb[5])/2;
		// along the wall: at's place on it, else its middle; out from its face by half the thing's depth
		float alongX=-nz,alongZ=nx;
		float off=at==null?0:(at[0]-wcx)*alongX+(at[1]-wcz)*alongZ;
		float faceDist=Math.abs((wb[3]-wb[0])/2*nx)+Math.abs((wb[5]-wb[2])/2*nz);
		float depth=Math.abs((b[3]-b[0])/2*nx)+Math.abs((b[5]-b[2])/2*nz);
		float cx=wcx+alongX*off+nx*(faceDist+depth+0.01f),cz=wcz+alongZ*off+nz*(faceDist+depth+0.01f);
		move(what,cx-(b[0]+b[3])/2,0,cz-(b[2]+b[5])/2);
		b=box(what);
		// on the floor the wall stands on
		ONode3D room=wall.parentNode();
		float floor=room!=null?topAt(room,cx,cz):wb[1];
		move(what,0,floor-b[1],0);
	}

	private static void beside(ONode3D what,ONode3D to,String side) throws xTalkException {
		float[] fwd=Math3D.rotate(to.worldRotation(),new float[]{0,0,1});
		float l=(float)Math.sqrt(fwd[0]*fwd[0]+fwd[2]*fwd[2]);
		float fx=l<1e-4f?0:fwd[0]/l,fz=l<1e-4f?1:fwd[2]/l;
		float dx,dz;
		switch(side.toLowerCase(java.util.Locale.ROOT)){
			case "back": dx=-fx; dz=-fz; break;
			case "left": dx=fz; dz=-fx; break;
			case "right": dx=-fz; dz=fx; break;
			case "front": dx=fx; dz=fz; break;
			default: throw new xTalkException("side is front, back, left or right");
		}
		face(what,-dx,-dz); // facing it
		float[] tb=box(to),b=box(what);
		float reach=Math.abs((tb[3]-tb[0])/2*dx)+Math.abs((tb[5]-tb[2])/2*dz);
		float own=Math.abs((b[3]-b[0])/2*dx)+Math.abs((b[5]-b[2])/2*dz);
		// a chair goes a little under a table: its seat by the table's edge
		float gap=what.recipe.startsWith("furniture/chair")&&to.recipe.startsWith("furniture/")?-own*0.35f:0.05f;
		float cx=(tb[0]+tb[3])/2+dx*(reach+own+gap),cz=(tb[2]+tb[5])/2+dz*(reach+own+gap);
		move(what,cx-(b[0]+b[3])/2,0,cz-(b[2]+b[5])/2);
		b=box(what);
		move(what,0,tb[1]-b[1],0);
	}

	private static void inside(ONode3D what,ONode3D room) throws xTalkException {
		ONode3D floor=null;
		for(ONode3D c:room.children())if(c.partKey.equals("floor")||c.partKey.equals("floor-1"))floor=c;
		float[] fb=box(floor!=null?floor:room);
		float[] b=box(what);
		float hw=(b[3]-b[0])/2,hd=(b[5]-b[2])/2;
		// what is already there (not the room's own parts, not what is placed)
		List<float[]> taken=new ArrayList<>();
		Scene3DPart part=room.part();
		for(ONode3D n:part.shownNodes()){
			if(n==what||n.isOrIsInside(what)||!n.partKey.isEmpty()||n==room||n.kind!=ONode3D.MODEL)continue;
			float[] nb=Scene3DPresets.worldBounds(n);
			if(nb==null||nb[3]<fb[0]||nb[0]>fb[3]||nb[5]<fb[2]||nb[2]>fb[5])continue;
			taken.add(nb);
		}
		float bestX=(fb[0]+fb[3])/2,bestZ=(fb[2]+fb[5])/2,best=-1;
		float x0=fb[0]+hw+0.3f,x1=fb[3]-hw-0.3f,z0=fb[2]+hd+0.3f,z1=fb[5]-hd-0.3f;
		if(x1>=x0&&z1>=z0)for(float x=x0;x<=x1+1e-3f;x+=Math.max(0.25f,(x1-x0)/12))for(float z=z0;z<=z1+1e-3f;z+=Math.max(0.25f,(z1-z0)/12)){
			float room2=Float.MAX_VALUE;
			for(float[] t:taken){
				float ddx=Math.max(0,Math.max(t[0]-(x+hw),(x-hw)-t[3])),ddz=Math.max(0,Math.max(t[2]-(z+hd),(z-hd)-t[5]));
				room2=Math.min(room2,ddx*ddx+ddz*ddz);
			}
			if(taken.isEmpty()){ float cx=(fb[0]+fb[3])/2,cz=(fb[2]+fb[5])/2; room2=-((x-cx)*(x-cx)+(z-cz)*(z-cz)); }
			if(room2>best||best==-1){ best=room2; bestX=x; bestZ=z; }
		}
		move(what,bestX-(b[0]+b[3])/2,0,bestZ-(b[2]+b[5])/2);
		b=box(what);
		move(what,0,fb[4]-b[1],0);
	}

	/**
	 * scatter3D: count models of a recipe (each with its own seed, so trees are not alike) on a ground or a model, within a
	 * box (x1,z1,x2,z2; else all of it), no two nearer than spacing; each turned about Y at random. Returns the new nodes.
	 */
	static List<ONode3D> scatter(String recipe,int count,ONode3D on,float[] within,float spacing,long seed) throws xTalkException {
		Recipe3D r=Scene3DPresets.read(recipe);
		if(count<1)return List.of();
		if(count>1000)throw new xTalkException("scatter3D puts at most 1000 things");
		Scene3DPart part=on.part();
		float[] ob=box(on);
		float x0=ob[0],z0=ob[2],x1=ob[3],z1=ob[5];
		if(within!=null){ x0=Math.max(x0,Math.min(within[0],within[2])); x1=Math.min(x1,Math.max(within[0],within[2])); z0=Math.max(z0,Math.min(within[1],within[3])); z1=Math.min(z1,Math.max(within[1],within[3])); }
		if(x1<=x0||z1<=z0)throw new xTalkException("Nowhere to scatter: the area is outside {0}",on.getShortName());
		Recipe3D.Rng rng=new Recipe3D.Rng(seed);
		List<float[]> spots=new ArrayList<>();
		for(int tries=0;spots.size()<count&&tries<count*40;tries++){
			float x=rng.range(x0,x1),z=rng.range(z0,z1);
			boolean near=false;
			for(float[] s:spots)if((s[0]-x)*(s[0]-x)+(s[1]-z)*(s[1]-z)<spacing*spacing){ near=true; break; }
			if(!near)spots.add(new float[]{x,z,rng.range(0,360)});
		}
		String name=International.t(Scene3DPresets.label(r.kind.id));
		List<ONode3D> made=new ArrayList<>();
		int k=1;
		for(float[] s:spots){
			ONode3D n=part.addNode(ONode3D.MODEL,name+" "+(k++));
			Scene3DPresets.apply(n,r.with(null,r.seed*1000+made.size()+1).canonical());
			n.rotation=Math3D.quatAxisAngle(0,1,0,s[2]);
			on(n,on,new float[]{s[0],s[1]});
			made.add(n);
		}
		return made;
	}
}
