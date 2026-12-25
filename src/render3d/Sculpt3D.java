import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Bodies carved as one smooth surface (3D-MODELER-SPEC-ja.md §19, the figures' version 2): a shape is given as a field - the
 * distance to it, below 0 inside - put together from round limbs and lumps that melt into each other ({@link Blob}), and its
 * surface is taken from the field as an even net of triangles ({@link #net}) or by rays from a middle point ({@link #rays}).
 * A surface can then be cut along a line (a sleeve's end, an eye's opening: {@link Surface#cut}) or painted on one side of it
 * (a white belly), both exactly on the line, and be given a hem. The same numbers, the same surface, on every machine.
 */
final class Sculpt3D {
	private Sculpt3D(){}

	/** A shape: about the distance to its surface, below 0 inside */
	interface Field { float at(float x,float y,float z); }

	// ================================================================== fields

	/** A round limb from a to b (a lump when they are one place), its section stretched along two axes across it */
	static final class Limb {
		final float ax,ay,az,bx,by,bz,ra,rb,su,sv,se,k;
		private final float dx,dy,dz,len2,ux,uy,uz,vx,vy,vz,ex,ey,ez;
		/** the bone it moves with */
		final int bone;
		final boolean hollow;
		Limb(float[] a,float[] b,float ra,float rb,float[] u,float su,float sv,float se,float k,int bone,boolean hollow){
			ax=a[0]; ay=a[1]; az=a[2]; bx=b[0]; by=b[1]; bz=b[2]; this.ra=ra; this.rb=rb; this.su=su; this.sv=sv; this.se=se; this.k=k; this.bone=bone; this.hollow=hollow;
			dx=bx-ax; dy=by-ay; dz=bz-az; len2=dx*dx+dy*dy+dz*dz;
			float[] e=len2>1e-12f?Figure3D.unit(new float[]{dx,dy,dz}):new float[]{0,1,0};
			float[] v=Figure3D.cross(e,u);
			if(Figure3D.lengthOf(v)<1e-4f)v=Figure3D.cross(e,Math.abs(e[0])<0.9f?new float[]{1,0,0}:new float[]{0,0,1});
			v=Figure3D.unit(v);
			float[] w=Figure3D.unit(Figure3D.cross(v,e));
			ux=w[0]; uy=w[1]; uz=w[2]; vx=v[0]; vy=v[1]; vz=v[2]; ex=e[0]; ey=e[1]; ez=e[2];
		}
		float at(float x,float y,float z){
			float px=x-ax,py=y-ay,pz=z-az;
			float t=len2>1e-12f?Math.max(0,Math.min(1,(px*dx+py*dy+pz*dz)/len2)):0;
			px-=dx*t; py-=dy*t; pz-=dz*t;
			float r=ra+(rb-ra)*t;
			float a=(px*ux+py*uy+pz*uz),b=(px*vx+py*vy+pz*vz),c=(px*ex+py*ey+pz*ez);
			float ru=r*su,rv=r*sv,re=r*se;
			float a1=a/ru,b1=b/rv,c1=c/re,a2=a1/ru,b2=b1/rv,c2=c1/re;
			float k0=(float)Math.sqrt(a1*a1+b1*b1+c1*c1),k1=(float)Math.sqrt(a2*a2+b2*b2+c2*c2);
			return k1<1e-6f?-Math.min(ru,rv):k0*(k0-1)/k1;
		}
	}

	/** Limbs and lumps melted together, each by its own amount; hollow ones are taken away */
	static final class Blob implements Field {
		final List<Limb> limbs=new ArrayList<>();
		private Limb[] all;
		/** a limb: a to b, radii, the amount it melts into what is there, its bone */
		Blob limb(float[] a,float[] b,float ra,float rb,float k,int bone){ return add(new Limb(a,b,ra,rb,new float[]{1,0,0},1,1,1,k,bone,false)); }
		/** the same with a section stretched su along the axis u and sv across it */
		Blob limb(float[] a,float[] b,float ra,float rb,float[] u,float su,float sv,float k,int bone){ return add(new Limb(a,b,ra,rb,u,su,sv,1,k,bone,false)); }
		/** a lump with its three radii (x, y, z) */
		Blob lump(float[] c,float rx,float ry,float rz,float k,int bone){ return add(new Limb(c,c,1,1,new float[]{1,0,0},rx,rz,ry,k,bone,false)); }
		/** a band of the trunk from a to b: w across (x), d deep, its ends rounded by `end` */
		Blob band(float[] a,float[] b,float w,float d,float end,float k,int bone){ return add(new Limb(a,b,1,1,new float[]{1,0,0},w,d,end,k,bone,false)); }
		/** a lump turned: its long axis along d (radius rd), ru along u, rv across both */
		Blob lump(float[] c,float[] d,float[] u,float rd,float ru,float rv,float k,int bone){
			float[] e=Figure3D.unit(d);
			return add(new Limb(Figure3D.add(c,e,-1e-4f),Figure3D.add(c,e,1e-4f),1,1,u,ru,rv,rd,k,bone,false));
		}
		Blob hollow(float[] c,float rx,float ry,float rz,float k){ return add(new Limb(c,c,1,1,new float[]{1,0,0},rx,rz,ry,k,0,true)); }
		Blob groove(float[] a,float[] b,float ra,float rb,float k){ return add(new Limb(a,b,ra,rb,new float[]{1,0,0},1,1,1,k,0,true)); }
		Blob add(Limb l){ limbs.add(l); all=null; return this; }
		public float at(float x,float y,float z){
			Limb[] a=all;
			if(a==null)a=all=limbs.toArray(new Limb[0]);
			float d=1e6f;
			for(Limb l:a){
				float e=l.at(x,y,z);
				d=l.hollow?-melt(-d,e,l.k):melt(d,e,l.k);
			}
			return d;
		}
	}
	/** Two distances joined; where they are about the same the two shapes melt together (k: how far) */
	static float melt(float a,float b,float k){
		float h=k-Math.abs(a-b);
		if(h<=0||k<=0)return Math.min(a,b);
		return Math.min(a,b)-h*h/(4*k);
	}
	static Field union(Field a,Field b,float k){ return (x,y,z)->melt(a.at(x,y,z),b.at(x,y,z),k); }
	static Field grow(Field a,float by){ return (x,y,z)->a.at(x,y,z)-by; }
	/** what is above a height only */
	static Field above(Field a,float y0){ return (x,y,z)->Math.max(a.at(x,y,z),y0-y); }

	static float[] slope(Field f,float x,float y,float z,float e){
		float[] g={f.at(x+e,y,z)-f.at(x-e,y,z),f.at(x,y+e,z)-f.at(x,y-e,z),f.at(x,y,z+e)-f.at(x,y,z-e)};
		g[0]/=2*e; g[1]/=2*e; g[2]/=2*e;
		return g;
	}

	// ================================================================== surfaces

	/** A surface being made: its places, triangles and each triangle's slot */
	static final class Surface {
		float[] p=new float[3072],n;
		int[] tri=new int[6144],slot=new int[2048];
		int vc,tc;
		/** the field it was taken from (its normals, and where a cut's new places go) */
		Field field;
		/** the size of its triangles */
		float cell;
		int vertex(float x,float y,float z){
			if((vc+1)*3>p.length)p=java.util.Arrays.copyOf(p,p.length*2);
			p[vc*3]=x; p[vc*3+1]=y; p[vc*3+2]=z;
			return vc++;
		}
		void triangle(int a,int b,int c,int s){
			if(a==b||b==c||a==c)return;
			if((tc+1)*3>tri.length){ tri=java.util.Arrays.copyOf(tri,tri.length*2); slot=java.util.Arrays.copyOf(slot,slot.length*2); }
			tri[tc*3]=a; tri[tc*3+1]=b; tri[tc*3+2]=c; slot[tc++]=s;
		}
		float[] at(int v){ return new float[]{p[v*3],p[v*3+1],p[v*3+2]}; }

		/** Brings a place onto the field's surface */
		private void settle(int v,int steps){
			for(int i=0;i<steps;i++){
				float x=p[v*3],y=p[v*3+1],z=p[v*3+2],d=field.at(x,y,z);
				float[] g=slope(field,x,y,z,cell*0.1f);
				float l=g[0]*g[0]+g[1]*g[1]+g[2]*g[2];
				if(l<0.05f)return;
				float s=Math.max(-cell*0.5f,Math.min(cell*0.5f,d/l));
				p[v*3]-=g[0]*s; p[v*3+1]-=g[1]*s; p[v*3+2]-=g[2]*s;
			}
		}
		/** Evens the net: each place toward the middle of its neighbours and back onto the surface (its edges stay) */
		Surface even(int times){
			boolean[] edge=new boolean[vc];
			for(long e:borders()){ edge[(int)(e>>>32)]=true; edge[(int)e]=true; }
			for(int k=0;k<times;k++){
				float[] s=new float[vc*3]; int[] c=new int[vc];
				for(int t=0;t<tc;t++)for(int i=0;i<3;i++){
					int a=tri[t*3+i],b=tri[t*3+(i+1)%3];
					for(int q=0;q<3;q++){ s[a*3+q]+=p[b*3+q]; s[b*3+q]+=p[a*3+q]; }
					c[a]++; c[b]++;
				}
				for(int v=0;v<vc;v++)if(c[v]>0&&!edge[v]){ for(int q=0;q<3;q++)p[v*3+q]=p[v*3+q]*0.4f+0.6f*s[v*3+q]/c[v]; settle(v,2); }
			}
			return this;
		}
		/** The edges with one triangle, a to b as that triangle goes round */
		List<Long> borders(){
			Map<Long,Integer> count=new HashMap<>();
			for(int t=0;t<tc;t++)for(int i=0;i<3;i++)count.merge(key(tri[t*3+i],tri[t*3+(i+1)%3]),1,Integer::sum);
			List<Long> out=new ArrayList<>();
			for(int t=0;t<tc;t++)for(int i=0;i<3;i++){
				int a=tri[t*3+i],b=tri[t*3+(i+1)%3];
				if(count.get(key(a,b))==1)out.add((long)a<<32|b);
			}
			return out;
		}
		private static long key(int a,int b){ return a<b?(long)a<<32|b:(long)b<<32|a; }

		/**
		 * Splits the surface along the line where g is 0. What is above 0 goes (drop) or takes the slot `to` (from any slot, or
		 * only `from`). Places near the line are moved onto it first, so no slivers are left beside it.
		 */
		Surface cut(Field g,boolean drop,int from,int to){
			float[] d=new float[vc];
			for(int v=0;v<vc;v++)d[v]=g.at(p[v*3],p[v*3+1],p[v*3+2]);
			boolean[] near=new boolean[vc];
			for(int t=0;t<tc;t++){
				if(!drop&&from>=0&&slot[t]!=from)continue;
				int a=tri[t*3],b=tri[t*3+1],c=tri[t*3+2];
				if((d[a]>0)!=(d[b]>0)||(d[b]>0)!=(d[c]>0)){ near[a]=true; near[b]=true; near[c]=true; }
			}
			boolean[] edge=new boolean[vc];
			for(long e:borders()){ edge[(int)(e>>>32)]=true; edge[(int)e]=true; }
			for(int v=0;v<vc;v++)if(near[v]&&!edge[v]&&!fixed(v)){
				float x=p[v*3],y=p[v*3+1],z=p[v*3+2];
				float[] s=slope(g,x,y,z,cell*0.05f);
				float l=s[0]*s[0]+s[1]*s[1]+s[2]*s[2];
				if(l<1e-6f)continue;
				float far=Math.abs(d[v])/(float)Math.sqrt(l);
				if(far>cell*0.3f)continue;
				p[v*3]-=s[0]*d[v]/l; p[v*3+1]-=s[1]*d[v]/l; p[v*3+2]-=s[2]*d[v]/l;
				settle(v,1);
				d[v]=0;
			}
			for(int v=0;v<vc;v++)if(d[v]==0)fix(v);
			int[] old=tri,os=slot; int count=tc;
			tri=new int[Math.max(6,count*4)]; slot=new int[Math.max(2,count*4/3+1)]; tc=0;
			Map<Long,Integer> made=new HashMap<>();
			int[] q=new int[4];
			for(int t=0;t<count;t++){
				int a=old[t*3],b=old[t*3+1],c=old[t*3+2],s=os[t];
				boolean touch=drop||from<0||s==from;
				float da=d[a],db=d[b],dc=d[c];
				if(!touch||da<=0&&db<=0&&dc<=0){ triangle(a,b,c,s); continue; }
				if(da>=0&&db>=0&&dc>=0){ if(!drop)triangle(a,b,c,to); continue; }
				for(int side=0;side<2;side++){ // the part below 0, then the part above
					if(side==1&&drop)continue;
					int m=0;
					for(int i=0;i<3;i++){
						int v=i==0?a:i==1?b:c,w=i==0?b:i==1?c:a;
						float dv=d[v],dw=d[w];
						if(side==0?dv<=0:dv>=0)q[m++]=v;
						if(dv<0&&dw>0||dv>0&&dw<0)q[m++]=between(v,w,d,g,made);
					}
					for(int i=2;i<m;i++)triangle(q[0],q[i-1],q[i],side==0?s:to);
				}
			}
			return this;
		}
		Surface drop(Field g){ return cut(g,true,-1,0); }
		Surface paint(Field g,int to){ return cut(g,false,-1,to); }
		/** places already on a line (a later cut leaves them) */
		private boolean[] onLine=new boolean[0];
		private boolean fixed(int v){ return v<onLine.length&&onLine[v]; }
		private void fix(int v){ if(v>=onLine.length)onLine=java.util.Arrays.copyOf(onLine,Math.max(v+1,onLine.length*2)); onLine[v]=true; }
		private int between(int v,int w,float[] d,Field g,Map<Long,Integer> made){
			long k=key(v,w);
			Integer have=made.get(k);
			if(have!=null)return have;
			int a=Math.min(v,w),b=Math.max(v,w); // (the same place whichever triangle asks first)
			float lo=0,hi=1,dl=d[a],t=d[a]/(d[a]-d[b]);
			for(int i=0;i<5;i++){
				float m=g.at(p[a*3]+(p[b*3]-p[a*3])*t,p[a*3+1]+(p[b*3+1]-p[a*3+1])*t,p[a*3+2]+(p[b*3+2]-p[a*3+2])*t);
				if((m>0)==(dl>0))lo=t; else hi=t;
				t=(lo+hi)/2;
			}
			int n=vertex(p[a*3]+(p[b*3]-p[a*3])*t,p[a*3+1]+(p[b*3+1]-p[a*3+1])*t,p[a*3+2]+(p[b*3+2]-p[a*3+2])*t);
			settle(n,1);
			fix(n);
			made.put(k,n);
			return n;
		}
		/** Leaves out the places no triangle uses */
		Surface tidy(){
			int[] to=new int[vc]; java.util.Arrays.fill(to,-1);
			int n=0;
			for(int i=0;i<tc*3;i++)if(to[tri[i]]<0)to[tri[i]]=0;
			for(int v=0;v<vc;v++)if(to[v]==0){ p[n*3]=p[v*3]; p[n*3+1]=p[v*3+1]; p[n*3+2]=p[v*3+2]; to[v]=n++; }
			for(int i=0;i<tc*3;i++)tri[i]=to[tri[i]];
			vc=n; onLine=new boolean[0];
			return this;
		}
		/** The normals: the field's slope (finer than the triangles, so small forms show in the light) */
		Surface normals(){ return normals(cell*0.35f); }
		Surface normals(float e){
			n=new float[vc*3];
			for(int v=0;v<vc;v++){
				float[] g=slope(field,p[v*3],p[v*3+1],p[v*3+2],e);
				float l=Figure3D.lengthOf(g);
				if(l<1e-6f){ g[1]=1; l=1; }
				for(int q=0;q<3;q++)n[v*3+q]=g[q]/l;
			}
			return this;
		}
		/** The normals evened over their neighbours, so many times: only the large forms are left in the light */
		Surface calm(int times){
			for(int k=0;k<times;k++){
				float[] s=n.clone();
				for(int t=0;t<tc;t++)for(int i=0;i<3;i++){
					int a=tri[t*3+i]*3,b=tri[t*3+(i+1)%3]*3;
					for(int q=0;q<3;q++){ s[a+q]+=n[b+q]*0.5f; s[b+q]+=n[a+q]*0.5f; }
				}
				for(int v=0;v<vc;v++){
					float l=(float)Math.sqrt(s[v*3]*s[v*3]+s[v*3+1]*s[v*3+1]+s[v*3+2]*s[v*3+2]);
					if(l>1e-6f)for(int q=0;q<3;q++)s[v*3+q]/=l; else System.arraycopy(n,v*3,s,v*3,3);
				}
				n=s;
			}
			return this;
		}
		/** An edge given a thickness: the borders turned in toward the inside by `in` (after normals) */
		Surface hem(float in,Field only){
			return hemOn(in,only==null?null:(v,w)->only.at(p[v*3],p[v*3+1],p[v*3+2])>=0&&only.at(p[w*3],p[w*3+1],p[w*3+2])>=0);
		}
		/** the same for the edges (from a place to a place) chosen: by number, the same ones on every body */
		interface Edges { boolean has(int v,int w); }
		Surface hemOn(float in,Edges only){
			List<Long> b=borders();
			Map<Integer,int[]> made=new HashMap<>();
			Map<Integer,float[]> out=new HashMap<>();
			List<Long> use=new ArrayList<>();
			for(long e:b){
				int v=(int)(e>>>32),w=(int)e;
				if(only!=null&&!only.has(v,w))continue;
				use.add(e);
				// the way out of the surface across this edge: the edge × the normal
				float[] ed={p[w*3]-p[v*3],p[w*3+1]-p[v*3+1],p[w*3+2]-p[v*3+2]},nv={n[v*3],n[v*3+1],n[v*3+2]};
				float[] o=Figure3D.unit(Figure3D.cross(ed,nv));
				for(int x:new int[]{v,w}){ float[] s=out.computeIfAbsent(x,k->new float[3]); for(int q=0;q<3;q++)s[q]+=o[q]; }
			}
			int before=vc;
			for(Map.Entry<Integer,float[]> e:sorted(out)){
				int v=e.getKey(); float[] o=Figure3D.unit(e.getValue());
				float x=p[v*3],y=p[v*3+1],z=p[v*3+2],nx=n[v*3],ny=n[v*3+1],nz=n[v*3+2];
				int a=vertex(x,y,z),c=vertex(x-nx*in,y-ny*in,z-nz*in);
				n=java.util.Arrays.copyOf(n,p.length);
				for(int q=0;q<3;q++){ n[a*3+q]=o[q]; n[c*3+q]=o[q]; }
				made.put(v,new int[]{a,c});
			}
			if(vc==before)return this;
			Map<Long,Integer> slots=new HashMap<>();
			for(int t=0;t<tc;t++)for(int i=0;i<3;i++)slots.put((long)tri[t*3+i]<<32|tri[t*3+(i+1)%3],slot[t]);
			for(long e:use){
				int[] v=made.get((int)(e>>>32)),w=made.get((int)e);
				int s=slots.getOrDefault(e,0);
				triangle(v[0],v[1],w[1],s); triangle(v[0],w[1],w[0],s);
			}
			return this;
		}
		private static List<Map.Entry<Integer,float[]>> sorted(Map<Integer,float[]> m){
			List<Map.Entry<Integer,float[]>> l=new ArrayList<>(m.entrySet());
			l.sort((a,b)->Integer.compare(a.getKey(),b.getKey()));
			return l;
		}
	}

	/**
	 * The surface of a field inside a box as an even net: one place in each cell the surface goes through, joined where it
	 * crosses the cells' edges. Parts of the box far from the surface are passed over.
	 */
	static Surface net(Field f,float[] lo,float[] hi,float cell){
		int B=4;
		int nx=blocks(lo[0],hi[0],cell,B),ny=blocks(lo[1],hi[1],cell,B),nz=blocks(lo[2],hi[2],cell,B);
		int gx=nx*B,gy=ny*B,gz=nz*B;
		Surface s=new Surface(); s.field=f; s.cell=cell;
		int W=gx+1,Hh=gy+1,D=gz+1;
		float[] v=new float[W*Hh*D];
		java.util.Arrays.fill(v,1e6f);
		boolean[] busy=new boolean[nx*ny*nz];
		float reach=cell*B*0.5f*1.7321f*1.6f;
		for(int bz=0;bz<nz;bz++)for(int by=0;by<ny;by++)for(int bx=0;bx<nx;bx++){
			float d=f.at(lo[0]+(bx+0.5f)*B*cell,lo[1]+(by+0.5f)*B*cell,lo[2]+(bz+0.5f)*B*cell);
			if(Math.abs(d)>reach)continue;
			busy[(bz*ny+by)*nx+bx]=true;
			for(int k=0;k<=B;k++)for(int j=0;j<=B;j++)for(int i=0;i<=B;i++){
				int x=bx*B+i,y=by*B+j,z=bz*B+k,a=(z*Hh+y)*W+x;
				if(v[a]==1e6f)v[a]=f.at(lo[0]+x*cell,lo[1]+y*cell,lo[2]+z*cell);
			}
		}
		int[] id=new int[gx*gy*gz];
		java.util.Arrays.fill(id,-1);
		int[][] E={{0,1},{2,3},{4,5},{6,7},{0,2},{1,3},{4,6},{5,7},{0,4},{1,5},{2,6},{3,7}};
		float[] c=new float[8];
		for(int z=0;z<gz;z++)for(int y=0;y<gy;y++)for(int x=0;x<gx;x++){
			if(!busy[(z/B*ny+y/B)*nx+x/B])continue;
			int in=0;
			for(int q=0;q<8;q++){ c[q]=v[((z+(q>>2))*Hh+y+(q>>1&1))*W+x+(q&1)]; if(c[q]<0)in|=1<<q; }
			if(in==0||in==255)continue;
			float px=0,py=0,pz=0; int m=0;
			for(int[] e:E){
				float a=c[e[0]],b=c[e[1]];
				if((a<0)==(b<0))continue;
				float t=a/(a-b);
				px+=(e[0]&1)+t*((e[1]&1)-(e[0]&1)); py+=(e[0]>>1&1)+t*((e[1]>>1&1)-(e[0]>>1&1)); pz+=(e[0]>>2)+t*((e[1]>>2)-(e[0]>>2));
				m++;
			}
			id[(z*gy+y)*gx+x]=s.vertex(lo[0]+(x+px/m)*cell,lo[1]+(y+py/m)*cell,lo[2]+(z+pz/m)*cell);
		}
		for(int z=0;z<gz;z++)for(int y=0;y<gy;y++)for(int x=0;x<gx;x++){
			int o=(z*Hh+y)*W+x;
			boolean in=v[o]<0;
			if(v[o]==1e6f)continue;
			// (an edge has cells on all sides when it is not on the box's own side: the box's first row counts along its edge)
			if(y>0&&z>0&&v[o+1]!=1e6f&&(v[o+1]<0)!=in)face(s,id,gx,gy,x,y,z,0,in);
			if(x>0&&z>0&&v[o+W]!=1e6f&&(v[o+W]<0)!=in)face(s,id,gx,gy,x,y,z,1,in);
			if(x>0&&y>0&&v[o+W*Hh]!=1e6f&&(v[o+W*Hh]<0)!=in)face(s,id,gx,gy,x,y,z,2,in);
		}
		return s;
	}
	private static int blocks(float lo,float hi,float cell,int b){ return Math.max(1,(int)Math.ceil((hi-lo)/cell/b)); }
	/** The four cells round a crossed edge joined, facing out */
	private static void face(Surface s,int[] id,int gx,int gy,int x,int y,int z,int axis,boolean in){
		int o=(z*gy+y)*gx+x,X=1,Y=gx,Z=gx*gy;
		int u=axis==0?Y:axis==1?Z:X,w=axis==0?Z:axis==1?X:Y;
		int a=id[o-u-w],b=id[o-w],c=id[o],d=id[o-u];
		if(a<0||b<0||c<0||d<0)return;
		// (split along the shorter diagonal)
		float ac=dist(s,a,c),bd=dist(s,b,d);
		if(!in){ int t=b; b=d; d=t; }
		if(ac<=bd){ s.triangle(a,b,c,0); s.triangle(a,c,d,0); }
		else{ s.triangle(a,b,d,0); s.triangle(b,c,d,0); }
	}
	private static float dist(Surface s,int a,int b){
		float x=s.p[a*3]-s.p[b*3],y=s.p[a*3+1]-s.p[b*3+1],z=s.p[a*3+2]-s.p[b*3+2];
		return x*x+y*y+z*z;
	}

	/** How far from a middle point the surface is along a direction (going in from `far`, the outermost) */
	static float ray(Field f,float[] c,float dx,float dy,float dz,float far){
		float t=far;
		for(int i=0;i<60;i++){
			float d=f.at(c[0]+dx*t,c[1]+dy*t,c[2]+dz*t);
			if(Math.abs(d)<far*2e-4f)break;
			t-=d*(d>0?0.85f:0.6f);
			if(t<=0)return 0;
			if(t>far)t=far;
		}
		return t;
	}

	/**
	 * A closed surface seen from a middle point: cols × rows directions, the angles given (turn from the front, height above
	 * the level; radians), the first and last row one place each when at the poles
	 */
	static Surface rays(Field f,float[] c,float[] turn,float[] height,float far,float cell){
		Surface s=new Surface(); s.field=f; s.cell=cell;
		int cols=turn.length,rows=height.length;
		int[][] id=new int[rows][cols];
		for(int k=0;k<rows;k++){
			boolean pole=Math.abs(height[k])>1.5707f;
			for(int i=0;i<cols;i++){
				if(pole&&i>0){ id[k][i]=id[k][0]; continue; }
				float ch=(float)Math.cos(height[k]),dx=(float)Math.sin(turn[i])*ch,dy=(float)Math.sin(height[k]),dz=(float)Math.cos(turn[i])*ch;
				float t=ray(f,c,dx,dy,dz,far);
				id[k][i]=s.vertex(c[0]+dx*t,c[1]+dy*t,c[2]+dz*t);
			}
		}
		for(int k=0;k+1<rows;k++)for(int i=0;i<cols;i++){
			int j=(i+1)%cols,a=id[k][i],b=id[k][j],d=id[k+1][i],e=id[k+1][j];
			if((i+k&1)==0){ s.triangle(a,b,e,0); s.triangle(a,e,d,0); } else { s.triangle(a,b,d,0); s.triangle(b,e,d,0); }
		}
		return s;
	}

	/** An open tube round a line: a ring of `sides` places at each distance along dir from c (few, long faces for a low-poly limb) */
	static Surface tube(Field f,float[] c,float[] dir,float[] along,int sides,float far,float cell){
		Surface s=new Surface(); s.field=f; s.cell=cell;
		float l=(float)Math.sqrt(dir[0]*dir[0]+dir[1]*dir[1]);
		float[] n={-dir[1]/l,dir[0]/l,0};
		float bx=dir[1]*n[2]-dir[2]*n[1],by=dir[2]*n[0]-dir[0]*n[2],bz=dir[0]*n[1]-dir[1]*n[0];
		for(int k=0;k<along.length;k++){
			float[] o={c[0]+dir[0]*along[k],c[1]+dir[1]*along[k],c[2]+dir[2]*along[k]};
			for(int i=0;i<sides;i++){
				double w=Math.PI*2*(i+(k&1)*0.5)/sides;
				float u=(float)Math.cos(w),v=(float)Math.sin(w),dx=n[0]*u+bx*v,dy=n[1]*u+by*v,dz=n[2]*u+bz*v,t=ray(f,o,dx,dy,dz,far);
				s.vertex(o[0]+dx*t,o[1]+dy*t,o[2]+dz*t);
			}
		}
		for(int k=0;k+1<along.length;k++)for(int i=0;i<sides;i++){
			int j=(i+1)%sides,a=k*sides+i,b=k*sides+j,d=a+sides,e=b+sides;
			if((k&1)==0){ s.triangle(a,b,d,0); s.triangle(b,e,d,0); } else { s.triangle(a,b,e,0); s.triangle(a,e,d,0); }
		}
		return s;
	}

	// ================================================================== bones

	/**
	 * The bones a place goes with, up to four: those whose limbs are near it, less and less with the distance (soft: how far the
	 * share of a bone goes past its limbs)
	 */
	static void weigh(Blob b,float x,float y,float z,float soft,int[] bones,float[] weights){
		java.util.Arrays.fill(bones,0); java.util.Arrays.fill(weights,0);
		float least=1e6f;
		int n=0; int[] bn=new int[24]; float[] bd=new float[24];
		for(Limb l:b.limbs){
			if(l.hollow||l.bone<0)continue;
			float d=l.at(x,y,z);
			int i=0;
			while(i<n&&bn[i]!=l.bone)i++;
			if(i==n){ if(n==24)continue; bn[n]=l.bone; bd[n++]=d; } else bd[i]=Math.min(bd[i],d);
			least=Math.min(least,d);
		}
		for(int i=0;i<n;i++){
			float w=(float)Math.exp(-(bd[i]-least)/soft);
			if(w<0.02f)continue;
			int at=-1;
			for(int q=0;q<4;q++)if(weights[q]<w&&(at<0||weights[q]<weights[at]))at=q;
			if(at>=0){ weights[at]=w; bones[at]=bn[i]; }
		}
		float sum=0;
		for(float w:weights)sum+=w;
		if(sum<=0){ weights[0]=1; return; }
		for(int q=0;q<4;q++)weights[q]/=sum;
	}

	// ================================================================== the same net on another body

	/**
	 * Moves a surface made round one body onto another with the same limbs in the same order (so every body has the same net):
	 * each place goes with the limbs near it as they are stretched and widened, then onto the new surface
	 */
	static Surface refit(Surface s,Blob from,Blob to,Field field,float cell,float soft){
		Surface o=new Surface();
		o.p=java.util.Arrays.copyOf(s.p,Math.max(3,s.vc*3)); o.tri=java.util.Arrays.copyOf(s.tri,Math.max(3,s.tc*3)); o.slot=java.util.Arrays.copyOf(s.slot,Math.max(1,s.tc)); o.vc=s.vc; o.tc=s.tc;
		o.field=field; o.cell=cell;
		int m=from.limbs.size();
		float[] d=new float[m];
		for(int v=0;v<s.vc;v++){
			float x=s.p[v*3],y=s.p[v*3+1],z=s.p[v*3+2],least=1e6f;
			for(int i=0;i<m;i++){ Limb l=from.limbs.get(i); d[i]=l.hollow||l.bone<0?1e6f:l.at(x,y,z); least=Math.min(least,d[i]); }
			float sx=0,sy=0,sz=0,sum=0;
			for(int i=0;i<m;i++){
				if(d[i]-least>soft*4)continue;
				float w=(float)Math.exp(-(d[i]-least)/soft);
				Limb a=from.limbs.get(i),b=to.limbs.get(i);
				float px=x-a.ax,py=y-a.ay,pz=z-a.az;
				float t=a.len2>1e-7f?(px*a.dx+py*a.dy+pz*a.dz)/a.len2:0,tc=Math.max(0,Math.min(1,t));
				px-=a.dx*tc; py-=a.dy*tc; pz-=a.dz*tc;
				float ra=a.ra+(a.rb-a.ra)*tc,rb=b.ra+(b.rb-b.ra)*tc;
				float u=(px*a.ux+py*a.uy+pz*a.uz)*rb*b.su/(ra*a.su),q=(px*a.vx+py*a.vy+pz*a.vz)*rb*b.sv/(ra*a.sv),e=(px*a.ex+py*a.ey+pz*a.ez)*rb*b.se/(ra*a.se);
				sx+=w*(b.ax+b.dx*tc+b.ux*u+b.vx*q+b.ex*e); sy+=w*(b.ay+b.dy*tc+b.uy*u+b.vy*q+b.ey*e); sz+=w*(b.az+b.dz*tc+b.uz*u+b.vz*q+b.ez*e);
				sum+=w;
			}
			o.p[v*3]=sx/sum; o.p[v*3+1]=sy/sum; o.p[v*3+2]=sz/sum;
			o.settle(v,3);
		}
		return o;
	}

	static float smooth(float a,float b,float x){ float t=Math.max(0,Math.min(1,(x-a)/(b-a))); return t*t*(3-2*t); }
	static float mix(float a,float b,float t){ return a+(b-a)*t; }
	/** A value between keys: k0, v0, k1, v1 … (smooth between them) */
	static float keys(float x,float... kv){
		if(x<=kv[0])return kv[1];
		for(int i=2;i<kv.length;i+=2)if(x<=kv[i])return mix(kv[i-1],kv[i+1],smooth(kv[i-2],kv[i],x));
		return kv[kv.length-1];
	}
	/** A colour made darker (below 1) or lighter (above 1: toward white by what is over 1) */
	static int shade(int rgb,float k){
		int r=rgb>>16&255,g=rgb>>8&255,b=rgb&255;
		if(k<=1)return Math.round(r*k)<<16|Math.round(g*k)<<8|Math.round(b*k);
		return blend(rgb,0xFFFFFF,k-1);
	}
	static int blend(int a,int b,float t){
		return Math.round(mix(a>>16&255,b>>16&255,t))<<16|Math.round(mix(a>>8&255,b>>8&255,t))<<8|Math.round(mix(a&255,b&255,t));
	}
}
