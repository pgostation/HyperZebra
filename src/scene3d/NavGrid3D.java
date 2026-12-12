import java.util.ArrayList;
import java.util.List;

/**
 * Where models can walk in a 3D space (3D-RPG-SAMPLE-SPEC-ja.md §4.1, N1): a height field over the floor seen from above.
 * The faces of the models that are {@code walkable} (no steeper than {@link #MAX_SLOPE}) give each cell of the grid a floor
 * height (the highest floor over the cell's middle); the models that are an {@code obstacle} take away the cells under them
 * where they stand between a step and a head above that floor. A cell also knows how far it is from the nearest cell that
 * cannot be walked on (its clearance), so one grid serves walkers of any radius: a walker of radius r stands only on cells
 * at least r from anything in its way.
 * <p>
 * A path is A* over the cells (eight ways, no corner cut, no step up or down higher than {@link #STEP}), then pulled
 * straight: from each corner the furthest later cell that can be seen across walkable ground. Everything is plain arithmetic
 * on the script's thread, so the desktop, the browser and a headless run find the same path.
 * <p>
 * One floor a cell: a bridge over a path hides the path under it (the walkable floor highest over a cell is the one walked on).
 */
final class NavGrid3D {
	/** The steepest face that is still floor (degrees) */
	static final float MAX_SLOPE=50;
	/** The highest step up or down between cells next to each other (m) */
	static final float STEP=0.35f;
	/** How high a walker is: an obstacle higher above the floor than this does not get in the way (a roof, a branch) */
	static final float HEAD=1.8f;
	/** The most cells along a side */
	static final int MAX_SIDE=512;

	final float x0,z0,cell;
	final int nx,nz;
	/** each cell's floor height (NaN: no floor) */
	final float[] height;
	/** each cell's distance to the nearest cell that cannot be walked on (m); 0 for those */
	final float[] clearance;
	/** what it was made from (Walk3D.keyOf) */
	final String key;

	private NavGrid3D(float x0,float z0,float cell,int nx,int nz,String key){
		this.x0=x0; this.z0=z0; this.cell=cell; this.nx=nx; this.nz=nz; this.key=key;
		height=new float[nx*nz]; clearance=new float[nx*nz];
		java.util.Arrays.fill(height,Float.NaN);
	}

	/** Triangles in world space, 9 floats each */
	static final class Tris {
		float[] v=new float[9*64];
		int n;
		void add(float[] m,float[] p,int a,int b,int c){
			if(9*(n+1)>v.length)v=java.util.Arrays.copyOf(v,v.length*2);
			int o=9*n;
			for(int k:new int[]{a,b,c}){
				float x=p[k*3],y=p[k*3+1],z=p[k*3+2];
				v[o++]=m[0]*x+m[4]*y+m[8]*z+m[12];
				v[o++]=m[1]*x+m[5]*y+m[9]*z+m[13];
				v[o++]=m[2]*x+m[6]*y+m[10]*z+m[14];
			}
			n++;
		}
	}

	/** The grid of the floors and the obstacles given; null when there is no floor */
	static NavGrid3D build(Tris floor,Tris walls,String key){
		if(floor.n==0)return null;
		float minX=Float.MAX_VALUE,minZ=Float.MAX_VALUE,maxX=-Float.MAX_VALUE,maxZ=-Float.MAX_VALUE;
		for(int i=0;i<floor.n*9;i+=3){
			minX=Math.min(minX,floor.v[i]); maxX=Math.max(maxX,floor.v[i]);
			minZ=Math.min(minZ,floor.v[i+2]); maxZ=Math.max(maxZ,floor.v[i+2]);
		}
		float side=Math.max(maxX-minX,maxZ-minZ);
		float cell=Math.max(0.1f,side/MAX_SIDE);
		// a border cell round it: the edge of the floor is always a cell that cannot be walked on
		int nx=Math.min(MAX_SIDE+2,(int)Math.ceil((maxX-minX)/cell)+2),nz=Math.min(MAX_SIDE+2,(int)Math.ceil((maxZ-minZ)/cell)+2);
		NavGrid3D g=new NavGrid3D(minX-cell,minZ-cell,cell,nx,nz,key);
		float cosMax=(float)Math.cos(Math.toRadians(MAX_SLOPE));
		float[] v=floor.v;
		for(int t=0;t<floor.n;t++){
			int o=t*9;
			float ax=v[o],ay=v[o+1],az=v[o+2],bx=v[o+3],by=v[o+4],bz=v[o+5],cx=v[o+6],cy=v[o+7],cz=v[o+8];
			float ux=bx-ax,uy=by-ay,uz=bz-az,wx=cx-ax,wy=cy-ay,wz=cz-az;
			float nX=uy*wz-uz*wy,nY=uz*wx-ux*wz,nZ=ux*wy-uy*wx;
			float len=(float)Math.sqrt(nX*nX+nY*nY+nZ*nZ);
			if(len<1e-9f||Math.abs(nY)/len<cosMax)continue; // (either winding: a face seen from below is floor too)
			g.fill(ax,ay,az,bx,by,bz,cx,cy,cz,null);
		}
		boolean[] blocked=new boolean[nx*nz];
		v=walls.v;
		for(int t=0;t<walls.n;t++){
			int o=t*9;
			g.fill(v[o],v[o+1],v[o+2],v[o+3],v[o+4],v[o+5],v[o+6],v[o+7],v[o+8],blocked);
		}
		g.clearances(blocked);
		return g;
	}

	/**
	 * A triangle's cells: floor (blocked null) raises their heights; an obstacle (blocked given) blocks those whose floor it
	 * stands over between a step and a head. Its inside by the cells' middles, its edges walked in half cells (a thin wall seen
	 * from above is a line).
	 */
	private void fill(float ax,float ay,float az,float bx,float by,float bz,float cx,float cy,float cz,boolean[] blocked){
		float lo=Math.min(ay,Math.min(by,cy)),hi=Math.max(ay,Math.max(by,cy));
		int i0=Math.max(0,(int)Math.floor((Math.min(ax,Math.min(bx,cx))-x0)/cell)),i1=Math.min(nx-1,(int)Math.floor((Math.max(ax,Math.max(bx,cx))-x0)/cell));
		int j0=Math.max(0,(int)Math.floor((Math.min(az,Math.min(bz,cz))-z0)/cell)),j1=Math.min(nz-1,(int)Math.floor((Math.max(az,Math.max(bz,cz))-z0)/cell));
		if(i0>i1||j0>j1)return;
		float d=(bz-cz)*(ax-cx)+(cx-bx)*(az-cz);
		if(Math.abs(d)>1e-12f){
			for(int j=j0;j<=j1;j++)for(int i=i0;i<=i1;i++){
				float px=x0+(i+0.5f)*cell,pz=z0+(j+0.5f)*cell;
				float l1=((bz-cz)*(px-cx)+(cx-bx)*(pz-cz))/d,l2=((cz-az)*(px-cx)+(ax-cx)*(pz-cz))/d,l3=1-l1-l2;
				if(l1<-1e-5f||l2<-1e-5f||l3<-1e-5f)continue;
				if(blocked==null){
					float y=l1*ay+l2*by+l3*cy;
					int k=j*nx+i;
					if(Float.isNaN(height[k])||y>height[k])height[k]=y;
				}else block(i,j,lo,hi,blocked);
			}
		}
		if(blocked!=null){
			edge(ax,az,bx,bz,lo,hi,blocked); edge(bx,bz,cx,cz,lo,hi,blocked); edge(cx,cz,ax,az,lo,hi,blocked);
		}
	}
	private void edge(float ax,float az,float bx,float bz,float lo,float hi,boolean[] blocked){
		float len=(float)Math.hypot(bx-ax,bz-az);
		int steps=Math.max(1,(int)Math.ceil(len/(cell*0.5f)));
		for(int s=0;s<=steps;s++){
			float t=s/(float)steps;
			int i=(int)Math.floor((ax+(bx-ax)*t-x0)/cell),j=(int)Math.floor((az+(bz-az)*t-z0)/cell);
			if(i>=0&&j>=0&&i<nx&&j<nz)block(i,j,lo,hi,blocked);
		}
	}
	private void block(int i,int j,float lo,float hi,boolean[] blocked){
		int k=j*nx+i;
		float f=height[k];
		if(Float.isNaN(f))return;
		if(hi>f+STEP*0.5f&&lo<f+HEAD)blocked[k]=true;
	}

	/** Each cell's distance to the nearest cell that cannot be walked on (two passes, steps of 1 and √2 cells) */
	private void clearances(boolean[] blocked){
		final float big=1e9f,diag=(float)Math.sqrt(2);
		for(int k=0;k<clearance.length;k++)clearance[k]=Float.isNaN(height[k])||blocked[k]?0:big;
		for(int j=0;j<nz;j++)for(int i=0;i<nx;i++){
			int k=j*nx+i;
			if(clearance[k]==0)continue;
			if(i==0||j==0||i==nx-1||j==nz-1){ clearance[k]=0; continue; }
			float c=clearance[k];
			c=Math.min(c,near(k-1,k)+1); c=Math.min(c,near(k-nx,k)+1);
			c=Math.min(c,near(k-nx-1,k)+diag); c=Math.min(c,near(k-nx+1,k)+diag);
			clearance[k]=c;
		}
		for(int j=nz-1;j>=0;j--)for(int i=nx-1;i>=0;i--){
			int k=j*nx+i;
			if(clearance[k]==0)continue;
			float c=clearance[k];
			c=Math.min(c,near(k+1,k)+1); c=Math.min(c,near(k+nx,k)+1);
			c=Math.min(c,near(k+nx+1,k)+diag); c=Math.min(c,near(k+nx-1,k)+diag);
			clearance[k]=c;
		}
		// in metres; a cell next to the wall is half a cell from it
		for(int k=0;k<clearance.length;k++)if(clearance[k]>0)clearance[k]=(clearance[k]-0.5f)*cell;
	}
	/** a neighbour's distance, or 0 when a step too high lies between them (the edge of a ledge is a wall) */
	private float near(int n,int k){
		return Math.abs(height[n]-height[k])>STEP||Float.isNaN(height[n])?0:clearance[n];
	}

	// ================================================================== asking it

	int cellX(float x){ return (int)Math.floor((x-x0)/cell); }
	int cellZ(float z){ return (int)Math.floor((z-z0)/cell); }
	boolean inside(int i,int j){ return i>=0&&j>=0&&i<nx&&j<nz; }
	/** A walker of radius r can stand there */
	boolean open(int k,float r){ return clearance[k]>=r&&clearance[k]>0; }
	float midX(int i){ return x0+(i+0.5f)*cell; }
	float midZ(int j){ return z0+(j+0.5f)*cell; }

	/** The floor height under x,z: between the middles of the floor cells round it (NaN: no floor there) */
	float heightAt(float x,float z){
		float fx=(x-x0)/cell-0.5f,fz=(z-z0)/cell-0.5f;
		int i=(int)Math.floor(fx),j=(int)Math.floor(fz);
		float u=fx-i,w=fz-j;
		float near=Float.NaN;
		int ni=cellX(x),nj=cellZ(z);
		if(inside(ni,nj))near=height[nj*nx+ni];
		float sum=0,weights=0;
		for(int dj=0;dj<2;dj++)for(int di=0;di<2;di++){
			int a=i+di,b=j+dj;
			if(!inside(a,b))continue;
			float h=height[b*nx+a];
			if(Float.isNaN(h)||!Float.isNaN(near)&&Math.abs(h-near)>STEP)continue; // (not across a ledge)
			float wt=(di==0?1-u:u)*(dj==0?1-w:w);
			sum+=h*wt; weights+=wt;
		}
		return weights>1e-6f?sum/weights:near;
	}

	/** The cell a walker of radius r can stand on nearest to x,z (by distance across the ground), or -1 */
	int nearestOpen(float x,float z,float r){
		int ci=cellX(x),cj=cellZ(z);
		if(inside(ci,cj)&&open(cj*nx+ci,r))return cj*nx+ci;
		int best=-1; float bestD=Float.MAX_VALUE;
		for(int k=0;k<clearance.length;k++){
			if(!open(k,r))continue;
			float dx=midX(k%nx)-x,dz=midZ(k/nx)-z,d=dx*dx+dz*dz;
			if(d<bestD){ bestD=d; best=k; }
		}
		return best;
	}

	/** The point a walker of radius r can stand on nearest to x,z: x,y,z, or null when there is none */
	float[] nearestPoint(float x,float z,float r){
		int k=nearestOpen(x,z,r);
		if(k<0)return null;
		int ci=cellX(x),cj=cellZ(z);
		float px,pz;
		if(inside(ci,cj)&&cj*nx+ci==k){ px=x; pz=z; } else { px=midX(k%nx); pz=midZ(k/nx); }
		return new float[]{px,heightAt(px,pz),pz};
	}

	/**
	 * A path for a walker of radius r from one point to another, as the points it turns at (the first where it starts, the
	 * last where it ends: x,y,z). When the goal cannot be reached, the path ends at the reachable cell nearest to it and
	 * reached[0] is false. null: it does not stand on walkable ground and none is near.
	 */
	List<float[]> path(float[] from,float[] to,float r,boolean[] reached){
		int s=nearestOpen(from[0],from[2],r);
		float[] goalPoint=nearestPoint(to[0],to[2],r);
		if(s<0||goalPoint==null)return null;
		int g=nearestOpen(goalPoint[0],goalPoint[2],r);
		int n=nx*nz;
		float[] cost=new float[n];
		java.util.Arrays.fill(cost,Float.MAX_VALUE);
		int[] came=new int[n];
		boolean[] done=new boolean[n];
		Heap open=new Heap();
		cost[s]=0; came[s]=s;
		int gi=g%nx,gj=g/nx;
		open.push(s,h(s,gi,gj));
		int closest=s; float closestH=h(s,gi,gj);
		final float diag=(float)Math.sqrt(2);
		int[] di={1,-1,0,0,1,1,-1,-1},dj={0,0,1,-1,1,-1,1,-1};
		while(open.size>0){
			int k=open.pop();
			if(done[k])continue;
			done[k]=true;
			float hk=h(k,gi,gj);
			if(hk<closestH){ closestH=hk; closest=k; }
			if(k==g)break;
			int i=k%nx,j=k/nx;
			for(int d=0;d<8;d++){
				int a=i+di[d],b=j+dj[d];
				if(!inside(a,b))continue;
				int m=b*nx+a;
				if(done[m]||!open(m,r)||Math.abs(height[m]-height[k])>STEP)continue;
				if(d>=4&&(!open(j*nx+a,r)||!open(b*nx+i,r)))continue; // (no corner cut)
				float c=cost[k]+(d>=4?diag:1);
				if(c<cost[m]){ cost[m]=c; came[m]=k; open.push(m,c+h(m,gi,gj)); }
			}
		}
		boolean ok=done[g];
		if(reached!=null)reached[0]=ok&&Math.abs(goalPoint[0]-to[0])<cell&&Math.abs(goalPoint[2]-to[2])<cell;
		int end=ok?g:closest;
		ArrayList<Integer> cells=new ArrayList<>();
		for(int k=end;;k=came[k]){ cells.add(k); if(k==s)break; }
		java.util.Collections.reverse(cells);
		// the points: where it stands now, the cells, the goal itself (or the last cell's middle)
		ArrayList<float[]> pts=new ArrayList<>();
		float[] start=nearestPoint(from[0],from[2],r);
		pts.add(start);
		for(int k:cells)pts.add(new float[]{midX(k%nx),height[k],midZ(k/nx)});
		if(ok)pts.add(goalPoint);
		return pull(pts,r);
	}
	private float h(int k,int gi,int gj){
		int dx=Math.abs(k%nx-gi),dz=Math.abs(k/nx-gj);
		return Math.max(dx,dz)+(float)(Math.sqrt(2)-1)*Math.min(dx,dz);
	}

	/** The path pulled straight: from each point on, to the furthest later one in sight */
	private List<float[]> pull(List<float[]> pts,float r){
		ArrayList<float[]> out=new ArrayList<>();
		out.add(pts.get(0));
		int at=0;
		while(at<pts.size()-1){
			int next=at+1;
			for(int k=pts.size()-1;k>at+1;k--)if(clear(pts.get(at),pts.get(k),r)){ next=k; break; }
			out.add(pts.get(next));
			at=next;
		}
		// drop points on top of each other
		for(int i=out.size()-1;i>0;i--){
			float[] a=out.get(i),b=out.get(i-1);
			if(Math.abs(a[0]-b[0])<1e-4f&&Math.abs(a[2]-b[2])<1e-4f&&out.size()>2)out.remove(i);
		}
		for(float[] p:out){ float y=heightAt(p[0],p[2]); if(!Float.isNaN(y))p[1]=y; }
		return out;
	}

	/** A walker of radius r can go straight from a to b (every half cell on the way open, no step too high) */
	boolean clear(float[] a,float[] b,float r){
		float len=(float)Math.hypot(b[0]-a[0],b[2]-a[2]);
		int steps=Math.max(1,(int)Math.ceil(len/(cell*0.5f)));
		int last=-1;
		for(int s=0;s<=steps;s++){
			float t=s/(float)steps;
			int i=cellX(a[0]+(b[0]-a[0])*t),j=cellZ(a[2]+(b[2]-a[2])*t);
			if(!inside(i,j))return false;
			int k=j*nx+i;
			if(k==last)continue;
			if(!open(k,r))return false;
			if(last>=0&&Math.abs(height[k]-height[last])>STEP)return false;
			// a diagonal step between cells: both cells beside it must be open too (no corner cut)
			if(last>=0&&k!=last+1&&k!=last-1&&k!=last+nx&&k!=last-nx){
				int li=last%nx,lj=last/nx;
				if(!open(lj*nx+i,r)||!open(j*nx+li,r))return false;
			}
			last=k;
		}
		return true;
	}

	/** A binary heap of cells by their priority */
	private static final class Heap {
		int[] cells=new int[256]; float[] pri=new float[256]; int size;
		void push(int c,float p){
			if(size==cells.length){ cells=java.util.Arrays.copyOf(cells,size*2); pri=java.util.Arrays.copyOf(pri,size*2); }
			int i=size++;
			while(i>0){ int up=(i-1)/2; if(pri[up]<=p)break; cells[i]=cells[up]; pri[i]=pri[up]; i=up; }
			cells[i]=c; pri[i]=p;
		}
		int pop(){
			int top=cells[0];
			int c=cells[--size]; float p=pri[size];
			int i=0;
			while(true){
				int l=2*i+1;
				if(l>=size)break;
				int m=l+1<size&&pri[l+1]<pri[l]?l+1:l;
				if(pri[m]>=p)break;
				cells[i]=cells[m]; pri[i]=pri[m]; i=m;
			}
			cells[i]=c; pri[i]=p;
			return top;
		}
	}
}
