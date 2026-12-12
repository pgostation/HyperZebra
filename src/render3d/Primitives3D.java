/**
 * The built-in shapes (3D-BASIC-SPEC-ja.md §6.3): a primitive asset is saved as its kind and sizes only and made again from
 * here. All are centred on the origin, outward faces counter-clockwise, UV 0,0 at the top left of each face.
 */
final class Primitives3D {
	private Primitives3D(){}

	/** Gathers vertices and triangles */
	private static final class Builder {
		float[] p=new float[256],n=new float[256],uv=new float[256];
		int[] idx=new int[256];
		int vc,ic;
		int vertex(float x,float y,float z,float nx,float ny,float nz,float u,float v){
			if((vc+1)*3>p.length){ p=java.util.Arrays.copyOf(p,p.length*2); n=java.util.Arrays.copyOf(n,n.length*2); uv=java.util.Arrays.copyOf(uv,uv.length*2); }
			p[vc*3]=x; p[vc*3+1]=y; p[vc*3+2]=z; n[vc*3]=nx; n[vc*3+1]=ny; n[vc*3+2]=nz; uv[vc*2]=u; uv[vc*2+1]=v;
			return vc++;
		}
		void triangle(int a,int b,int c){
			if(ic+3>idx.length)idx=java.util.Arrays.copyOf(idx,idx.length*2);
			idx[ic++]=a; idx[ic++]=b; idx[ic++]=c;
		}
		/** a b c d counter-clockwise seen from outside */
		void quad(int a,int b,int c,int d){ triangle(a,b,c); triangle(a,c,d); }
		Render3DScene.Mesh mesh(){
			return new Render3DScene.Mesh(java.util.Arrays.copyOf(p,vc*3),java.util.Arrays.copyOf(n,vc*3),java.util.Arrays.copyOf(uv,vc*2),
				java.util.Arrays.copyOf(idx,ic),null);
		}
	}

	/** A box with half sizes hx, hy, hz */
	static Render3DScene.Mesh box(float hx,float hy,float hz){ return box(hx,hy,hz,1); }
	/** the same, each face split into segments × segments squares (a cloth or soft body needs points to bend at) */
	static Render3DScene.Mesh box(float hx,float hy,float hz,int segments){
		Builder b=new Builder();
		if(segments>1){
			int n=Math.min(128,segments);
			float[][] faces={
				{0,0,1, 1,0,0, 0,1,0},{0,0,-1, -1,0,0, 0,1,0},{1,0,0, 0,0,-1, 0,1,0},
				{-1,0,0, 0,0,1, 0,1,0},{0,1,0, 1,0,0, 0,0,-1},{0,-1,0, 1,0,0, 0,0,1}};
			float[] h={hx,hy,hz};
			for(float[] f:faces){
				int[][] q=new int[n+1][n+1];
				for(int i=0;i<=n;i++)for(int j=0;j<=n;j++){
					float r=-1+2f*i/n,u=-1+2f*j/n;
					float x=(f[0]+f[3]*r+f[6]*u)*h[0],y=(f[1]+f[4]*r+f[7]*u)*h[1],z=(f[2]+f[5]*r+f[8]*u)*h[2];
					q[i][j]=b.vertex(x,y,z,f[0],f[1],f[2],(r+1)/2,(1-u)/2);
				}
				for(int i=0;i<n;i++)for(int j=0;j<n;j++)b.quad(q[i][j],q[i+1][j],q[i+1][j+1],q[i][j+1]);
			}
			return b.mesh();
		}
		// each face: normal, and its right and up directions seen from outside
		float[][] faces={
			{0,0,1, 1,0,0, 0,1,0},{0,0,-1, -1,0,0, 0,1,0},{1,0,0, 0,0,-1, 0,1,0},
			{-1,0,0, 0,0,1, 0,1,0},{0,1,0, 1,0,0, 0,0,-1},{0,-1,0, 1,0,0, 0,0,1}};
		float[] h={hx,hy,hz};
		for(float[] f:faces){
			int[] q=new int[4];
			float[][] corners={{-1,-1},{1,-1},{1,1},{-1,1}};
			for(int i=0;i<4;i++){
				float r=corners[i][0],u=corners[i][1];
				float x=(f[0]+f[3]*r+f[6]*u)*h[0],y=(f[1]+f[4]*r+f[7]*u)*h[1],z=(f[2]+f[5]*r+f[8]*u)*h[2];
				q[i]=b.vertex(x,y,z,f[0],f[1],f[2],(r+1)/2,(1-u)/2);
			}
			b.quad(q[0],q[1],q[2],q[3]);
		}
		return b.mesh();
	}

	/** A floor facing +Y, half sizes hx and hz, the texture repeated uRepeat x vRepeat times */
	static Render3DScene.Mesh plane(float hx,float hz,float uRepeat,float vRepeat){ return plane(hx,hz,uRepeat,vRepeat,1); }
	/** the same, split into segments × segments squares (a cloth needs points to bend at) */
	static Render3DScene.Mesh plane(float hx,float hz,float uRepeat,float vRepeat,int segments){
		Builder b=new Builder();
		if(segments>1){
			int n=Math.min(256,segments);
			int[][] q=new int[n+1][n+1];
			for(int i=0;i<=n;i++)for(int j=0;j<=n;j++)
				q[i][j]=b.vertex(-hx+2*hx*i/n,0,hz-2*hz*j/n,0,1,0,uRepeat*i/n,vRepeat*(1-(float)j/n));
			for(int i=0;i<n;i++)for(int j=0;j<n;j++)b.quad(q[i][j],q[i+1][j],q[i+1][j+1],q[i][j+1]);
			return b.mesh();
		}
		int a=b.vertex(-hx,0,hz,0,1,0,0,vRepeat),c=b.vertex(hx,0,hz,0,1,0,uRepeat,vRepeat),
			d=b.vertex(hx,0,-hz,0,1,0,uRepeat,0),e=b.vertex(-hx,0,-hz,0,1,0,0,0);
		b.quad(a,c,d,e);
		return b.mesh();
	}

	static Render3DScene.Mesh sphere(float radius,int slices,int stacks){
		slices=Math.max(3,slices); stacks=Math.max(2,stacks);
		Builder b=new Builder();
		for(int s=0;s<=stacks;s++){
			double phi=Math.PI*s/stacks; // 0 at the top
			for(int i=0;i<=slices;i++){
				double th=2*Math.PI*i/slices;
				float nx=(float)(Math.sin(phi)*Math.sin(th)),ny=(float)Math.cos(phi),nz=(float)(Math.sin(phi)*Math.cos(th));
				b.vertex(nx*radius,ny*radius,nz*radius,nx,ny,nz,(float)i/slices,(float)s/stacks);
			}
		}
		int row=slices+1;
		for(int s=0;s<stacks;s++)for(int i=0;i<slices;i++){
			int a=s*row+i,c=a+row;
			if(s>0)b.triangle(a,c,a+1);
			if(s<stacks-1)b.triangle(a+1,c,c+1);
		}
		return b.mesh();
	}

	/** Upright along Y, from -halfHeight to +halfHeight, with caps */
	static Render3DScene.Mesh cylinder(float radius,float halfHeight,int slices){
		slices=Math.max(3,slices);
		Builder b=new Builder();
		for(int i=0;i<=slices;i++){
			double th=2*Math.PI*i/slices;
			float nx=(float)Math.sin(th),nz=(float)Math.cos(th);
			b.vertex(nx*radius,halfHeight,nz*radius,nx,0,nz,(float)i/slices,0);
			b.vertex(nx*radius,-halfHeight,nz*radius,nx,0,nz,(float)i/slices,1);
		}
		for(int i=0;i<slices;i++){ int a=i*2; b.quad(a+1,a+3,a+2,a); }
		for(int top=0;top<2;top++){
			float y=top==0?halfHeight:-halfHeight,ny=top==0?1:-1;
			int c=b.vertex(0,y,0,0,ny,0,0.5f,0.5f),first=-1;
			for(int i=0;i<=slices;i++){
				double th=2*Math.PI*i/slices;
				int v=b.vertex((float)Math.sin(th)*radius,y,(float)Math.cos(th)*radius,0,ny,0,0.5f+0.5f*(float)Math.sin(th),0.5f-0.5f*(float)Math.cos(th)*ny);
				if(first>=0){ if(top==0)b.triangle(c,v-1,v); else b.triangle(c,v,v-1); }
				first=v;
			}
		}
		return b.mesh();
	}

	/** A cylinder of halfHeight with half spheres on its ends (overall height 2·(halfHeight + radius)) */
	static Render3DScene.Mesh capsule(float radius,float halfHeight,int slices,int stacks){
		slices=Math.max(3,slices); stacks=Math.max(2,stacks+(stacks&1)); // an even count: the equator splits the halves
		Builder b=new Builder();
		int rows=stacks+2; // the equator row twice, one for each half
		float total=2*(halfHeight+radius);
		for(int s=0;s<rows;s++){
			int ss=s<=stacks/2?s:s-1;
			double phi=Math.PI*ss/stacks;
			float off=s<=stacks/2?halfHeight:-halfHeight;
			for(int i=0;i<=slices;i++){
				double th=2*Math.PI*i/slices;
				float nx=(float)(Math.sin(phi)*Math.sin(th)),ny=(float)Math.cos(phi),nz=(float)(Math.sin(phi)*Math.cos(th));
				float y=ny*radius+off;
				b.vertex(nx*radius,y,nz*radius,nx,ny,nz,(float)i/slices,(halfHeight+radius-y)/total);
			}
		}
		int row=slices+1;
		for(int s=0;s<rows-1;s++)for(int i=0;i<slices;i++){
			int a=s*row+i,c=a+row;
			if(s>0)b.triangle(a,c,a+1);
			if(s<rows-2)b.triangle(a+1,c,c+1);
		}
		return b.mesh();
	}

	/** A checkerboard texture: size x size pixels, cells x cells squares, colours ARGB */
	static Render3DScene.Texture checker(int size,int cells,int argb1,int argb2){
		size=Math.max(1,Math.min(4096,size)); cells=Math.max(1,cells);
		int[] px=new int[size*size];
		for(int y=0;y<size;y++)for(int x=0;x<size;x++)px[y*size+x]=((x*cells/size)+(y*cells/size))%2==0?argb1:argb2;
		return new Render3DScene.Texture(size,size,px);
	}
}
