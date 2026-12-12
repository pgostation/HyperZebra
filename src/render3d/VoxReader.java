import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * MagicaVoxel .vox files as a .glb (ENGINE-ASSETS-SPEC-ja.md §13.2): every model of the file (SIZE/XYZI), placed by the
 * scene graph (nTRN translation and rotation, nGRP, nSHP) when there is one, drawn as the voxels' outer faces only. The
 * colours are the file's palette (RGBA, MagicaVoxel's default palette without one) as a 256-texel texture sampled without
 * smoothing. MagicaVoxel's Z up becomes Y up; a voxel is 0.1 m; the whole is centred on X and Z with its bottom at Y 0.
 * Materials (MATL), layers and cameras are not read. The same file gives the same bytes.
 */
final class VoxReader {
	private VoxReader(){}

	/** A voxel's size in metres */
	static final float VOXEL=0.1f;
	static final int MAX_VOXELS=4_000_000;

	static boolean looksLikeVox(byte[] b){ return b!=null&&b.length>=8&&b[0]=='V'&&b[1]=='O'&&b[2]=='X'&&b[3]==' '; }

	private static final class Model { int sx,sy,sz; byte[] grid; }
	private static final class Node {
		int kind; // 0 transform, 1 group, 2 shape
		int child=-1;
		int[] children=new int[0];
		int[] models=new int[0];
		int[] t={0,0,0};
		int r=-1;
	}

	static byte[] toGlb(byte[] b){
		if(!looksLikeVox(b))throw new ModelError("This is not a MagicaVoxel file");
		Cursor c=new Cursor(b,8);
		if(!c.id().equals("MAIN"))throw new ModelError("The MagicaVoxel file has no MAIN chunk");
		int mainContent=c.int32(),mainChildren=c.int32();
		c.at+=mainContent;
		int end=(int)Math.min(b.length,(long)c.at+Math.max(0,mainChildren));
		List<Model> models=new ArrayList<>();
		Map<Integer,Node> nodes=new HashMap<>();
		int[] palette=null;
		Model pending=null;
		long voxels=0;
		while(c.at+12<=end){
			String id=c.id();
			int content=c.int32(),children=c.int32();
			int body=c.at,next=(int)Math.min(end,(long)body+Math.max(0,content)+Math.max(0,children));
			if(content<0||body+content>end)throw new ModelError("The MagicaVoxel file is cut short");
			switch(id){
				case "SIZE":{
					pending=new Model();
					pending.sx=c.int32(); pending.sy=c.int32(); pending.sz=c.int32();
					if(pending.sx<=0||pending.sy<=0||pending.sz<=0||pending.sx>2048||pending.sy>2048||pending.sz>2048
						||(long)pending.sx*pending.sy*pending.sz>64L<<20)throw new ModelError("A MagicaVoxel model is too large");
					break;
				}
				case "XYZI":{
					if(pending==null)throw new ModelError("The MagicaVoxel file has voxels before their size");
					int n=c.int32();
					if(n<0||(long)n*4>content-4)throw new ModelError("The MagicaVoxel file is cut short");
					voxels+=n;
					if(voxels>MAX_VOXELS)throw new ModelError("The model has too many voxels");
					Model m=pending; pending=null;
					m.grid=new byte[m.sx*m.sy*m.sz];
					for(int i=0;i<n;i++){
						int x=b[c.at]&255,y=b[c.at+1]&255,z=b[c.at+2]&255,ci=b[c.at+3]&255;
						c.at+=4;
						if(x<m.sx&&y<m.sy&&z<m.sz&&ci!=0)m.grid[(z*m.sy+y)*m.sx+x]=(byte)ci;
					}
					models.add(m);
					break;
				}
				case "RGBA":{
					palette=new int[256];
					for(int i=0;i<255&&c.at+4<=body+content;i++){
						int r=b[c.at]&255,g=b[c.at+1]&255,bl=b[c.at+2]&255,a=b[c.at+3]&255;
						palette[i+1]=a<<24|r<<16|g<<8|bl;
						c.at+=4;
					}
					break;
				}
				case "nTRN":{
					Node n=new Node(); n.kind=0;
					int nid=c.int32(); c.dict();
					n.child=c.int32(); c.int32(); c.int32();
					int frames=c.int32();
					for(int f=0;f<frames&&f<1024;f++){
						Map<String,String> d=c.dict();
						if(f>0)continue;
						String t=d.get("_t");
						if(t!=null){
							String[] p=t.trim().split(" +");
							for(int k=0;k<3&&k<p.length;k++)try{ n.t[k]=Integer.parseInt(p[k]); }catch(NumberFormatException e){ /* 0 */ }
						}
						String r=d.get("_r");
						if(r!=null)try{ n.r=Integer.parseInt(r.trim()); }catch(NumberFormatException e){ n.r=-1; }
					}
					nodes.put(nid,n);
					break;
				}
				case "nGRP":{
					Node n=new Node(); n.kind=1;
					int nid=c.int32(); c.dict();
					int k=c.int32();
					if(k<0||k>65536)throw new ModelError("The MagicaVoxel file is cut short");
					n.children=new int[k];
					for(int i=0;i<k;i++)n.children[i]=c.int32();
					nodes.put(nid,n);
					break;
				}
				case "nSHP":{
					Node n=new Node(); n.kind=2;
					int nid=c.int32(); c.dict();
					int k=c.int32();
					if(k<0||k>65536)throw new ModelError("The MagicaVoxel file is cut short");
					n.models=new int[k];
					for(int i=0;i<k;i++){ n.models[i]=c.int32(); c.dict(); }
					nodes.put(nid,n);
					break;
				}
				default: break;
			}
			c.at=next;
		}
		if(models.isEmpty())throw new ModelError("The MagicaVoxel file has no voxels");
		if(palette==null)palette=defaultPalette();

		Mesh out=new Mesh();
		if(nodes.containsKey(0))walk(nodes,0,identity(),new int[]{0,0,0},models,out,0);
		else for(Model m:models)faces(m,identity(),new int[]{0,0,0},out);
		if(out.tris.isEmpty())throw new ModelError("The MagicaVoxel file has no voxels");

		// centred on X and Z, its bottom at Y 0
		float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
		for(int i=0;i<out.pos.size();i++){ lo[i%3]=Math.min(lo[i%3],out.pos.get(i)); hi[i%3]=Math.max(hi[i%3],out.pos.get(i)); }
		float ox=(lo[0]+hi[0])/2,oy=lo[1],oz=(lo[2]+hi[2])/2;
		float[] p=new float[out.pos.size()],n=new float[out.nrm.size()],uv=new float[out.uv.size()];
		for(int i=0;i<p.length;i+=3){ p[i]=(out.pos.get(i)-ox)*VOXEL; p[i+1]=(out.pos.get(i+1)-oy)*VOXEL; p[i+2]=(out.pos.get(i+2)-oz)*VOXEL; }
		for(int i=0;i<n.length;i++)n[i]=out.nrm.get(i);
		for(int i=0;i<uv.length;i++)uv[i]=out.uv.get(i);
		int[] ix=new int[out.tris.size()];
		for(int i=0;i<ix.length;i++)ix[i]=out.tris.get(i);

		int[] argb=new int[256];
		System.arraycopy(palette,0,argb,0,256); // texel i = colour index i
		GlbWriter.Palette pal=new GlbWriter.Palette(argb);
		// the UVs were made for a 256x1 texture: the palette is 64x4
		for(int i=0;i<uv.length;i+=2){
			int ci=Math.round(uv[i]*256-0.5f);
			uv[i]=pal.u(ci); uv[i+1]=pal.v(ci);
		}
		GlbWriter.Material mat=new GlbWriter.Material("Voxels");
		mat.png=pal.png; mat.nearest=true; mat.clamp=true; mat.roughness=0.9f;
		return GlbWriter.write("HyperZebra MagicaVoxel import",p,n,uv,new int[][]{ix},List.of(mat),"{\"HZ_source\":\"vox\"}");
	}

	private static void walk(Map<Integer,Node> nodes,int id,int[] rot,int[] at,List<Model> models,Mesh out,int depth){
		Node n=nodes.get(id);
		if(n==null||depth>64)return;
		switch(n.kind){
			case 0:{
				int[] r=n.r<0?identity():rotation(n.r);
				int[] t=apply(rot,n.t);
				walk(nodes,n.child,mul(rot,r),new int[]{at[0]+t[0],at[1]+t[1],at[2]+t[2]},models,out,depth+1);
				break;
			}
			case 1: for(int c:n.children)walk(nodes,c,rot,at,models,out,depth+1); break;
			default: for(int m:n.models)if(m>=0&&m<models.size())faces(models.get(m),rot,at,out);
		}
	}

	/** MagicaVoxel's rotation byte: where the 1 of the first two rows is, and the signs of the three rows */
	static int[] rotation(int r){
		int i0=r&3,i1=r>>2&3;
		if(i0>2||i1>2||i0==i1)return identity();
		int i2=3-i0-i1;
		int[] m=new int[9];
		m[i0]=(r>>4&1)!=0?-1:1;
		m[3+i1]=(r>>5&1)!=0?-1:1;
		m[6+i2]=(r>>6&1)!=0?-1:1;
		return m;
	}
	private static int[] identity(){ return new int[]{1,0,0,0,1,0,0,0,1}; }
	private static int[] mul(int[] a,int[] b){
		int[] r=new int[9];
		for(int i=0;i<3;i++)for(int j=0;j<3;j++)for(int k=0;k<3;k++)r[i*3+j]+=a[i*3+k]*b[k*3+j];
		return r;
	}
	private static int[] apply(int[] m,int[] v){
		return new int[]{m[0]*v[0]+m[1]*v[1]+m[2]*v[2],m[3]*v[0]+m[4]*v[1]+m[5]*v[2],m[6]*v[0]+m[7]*v[1]+m[8]*v[2]};
	}
	private static float[] apply(int[] m,float x,float y,float z){
		return new float[]{m[0]*x+m[1]*y+m[2]*z,m[3]*x+m[4]*y+m[5]*z,m[6]*x+m[7]*y+m[8]*z};
	}

	private static final class Mesh {
		final FloatList pos=new FloatList(),nrm=new FloatList(),uv=new FloatList();
		final IntList tris=new IntList();
	}

	// the six faces: their normal (MagicaVoxel axes) and four corners, counter-clockwise seen from outside
	private static final int[][] DIRS={{1,0,0},{-1,0,0},{0,1,0},{0,-1,0},{0,0,1},{0,0,-1}};
	private static final int[][][] CORNERS={
		{{1,0,0},{1,1,0},{1,1,1},{1,0,1}},
		{{0,0,0},{0,0,1},{0,1,1},{0,1,0}},
		{{0,1,0},{0,1,1},{1,1,1},{1,1,0}},
		{{0,0,0},{1,0,0},{1,0,1},{0,0,1}},
		{{0,0,1},{1,0,1},{1,1,1},{0,1,1}},
		{{0,0,0},{0,1,0},{1,1,0},{1,0,0}}};

	/** A model's outer faces, turned and moved as the scene graph says, in Y-up axes */
	private static void faces(Model m,int[] rot,int[] at,Mesh out){
		int px=m.sx/2,py=m.sy/2,pz=m.sz/2; // MagicaVoxel's pivot: the model's middle, rounded down
		int det=rot[0]*(rot[4]*rot[8]-rot[5]*rot[7])-rot[1]*(rot[3]*rot[8]-rot[5]*rot[6])+rot[2]*(rot[3]*rot[7]-rot[4]*rot[6]);
		for(int z=0;z<m.sz;z++)for(int y=0;y<m.sy;y++)for(int x=0;x<m.sx;x++){
			int ci=m.grid[(z*m.sy+y)*m.sx+x]&255;
			if(ci==0)continue;
			float u=(ci+0.5f)/256f;
			for(int f=0;f<6;f++){
				int nx=x+DIRS[f][0],ny=y+DIRS[f][1],nz=z+DIRS[f][2];
				if(nx>=0&&ny>=0&&nz>=0&&nx<m.sx&&ny<m.sy&&nz<m.sz&&m.grid[(nz*m.sy+ny)*m.sx+nx]!=0)continue;
				int base=out.pos.size()/3;
				float[] nm=apply(rot,DIRS[f][0],DIRS[f][1],DIRS[f][2]);
				for(int k=0;k<4;k++){
					int[] cr=CORNERS[f][k];
					float[] w=apply(rot,x+cr[0]-px,y+cr[1]-py,z+cr[2]-pz);
					// Z up → Y up: (x, y, z) → (x, z, -y)
					out.pos.add(w[0]+at[0]); out.pos.add(w[2]+at[2]); out.pos.add(-(w[1]+at[1]));
					out.nrm.add(nm[0]); out.nrm.add(nm[2]); out.nrm.add(-nm[1]);
					out.uv.add(u); out.uv.add(0.5f);
				}
				if(det>0){ out.tris.add(base); out.tris.add(base+1); out.tris.add(base+2); out.tris.add(base); out.tris.add(base+2); out.tris.add(base+3); }
				else{ out.tris.add(base); out.tris.add(base+2); out.tris.add(base+1); out.tris.add(base); out.tris.add(base+3); out.tris.add(base+2); }
			}
		}
	}

	/** MagicaVoxel's palette for a file without its own: the 6-level colour cube from white, then ramps of red, green, blue and grey */
	static int[] defaultPalette(){
		int[] p=new int[256];
		int i=1;
		int[] levels={0xff,0xcc,0x99,0x66,0x33,0x00};
		for(int r:levels)for(int g:levels)for(int b:levels){
			if(r==0&&g==0&&b==0)continue;
			p[i++]=0xff000000|r<<16|g<<8|b;
		}
		int[] ramp={0xee,0xdd,0xbb,0xaa,0x88,0x77,0x55,0x44,0x22,0x11};
		for(int v:ramp)p[i++]=0xff000000|v<<16;
		for(int v:ramp)p[i++]=0xff000000|v<<8;
		for(int v:ramp)p[i++]=0xff000000|v;
		for(int v:ramp)p[i++]=0xff000000|v<<16|v<<8|v;
		return p;
	}

	private static final class Cursor {
		final byte[] b; int at;
		Cursor(byte[] b,int at){ this.b=b; this.at=at; }
		int int32(){
			if(at+4>b.length)throw new ModelError("The MagicaVoxel file is cut short");
			int v=(b[at]&255)|(b[at+1]&255)<<8|(b[at+2]&255)<<16|(b[at+3]&255)<<24;
			at+=4; return v;
		}
		String id(){
			if(at+4>b.length)throw new ModelError("The MagicaVoxel file is cut short");
			String s=new String(b,at,4,java.nio.charset.StandardCharsets.ISO_8859_1);
			at+=4; return s;
		}
		String str(){
			int n=int32();
			if(n<0||at+n>b.length)throw new ModelError("The MagicaVoxel file is cut short");
			String s=new String(b,at,n,java.nio.charset.StandardCharsets.UTF_8);
			at+=n; return s;
		}
		Map<String,String> dict(){
			int n=int32();
			if(n<0||n>4096)throw new ModelError("The MagicaVoxel file is cut short");
			Map<String,String> d=new HashMap<>();
			for(int i=0;i<n;i++){ String k=str(); d.put(k,str()); }
			return d;
		}
	}

	static final class FloatList {
		float[] a=new float[1024]; int n;
		void add(float f){ if(n==a.length)a=java.util.Arrays.copyOf(a,n*2); a[n++]=f; }
		int size(){ return n; }
		float get(int i){ return a[i]; }
		float[] toArray(){ return java.util.Arrays.copyOf(a,n); }
	}
	static final class IntList {
		int[] a=new int[1024]; int n;
		void add(int v){ if(n==a.length)a=java.util.Arrays.copyOf(a,n*2); a[n++]=v; }
		int size(){ return n; }
		int get(int i){ return a[i]; }
		boolean isEmpty(){ return n==0; }
		int[] toArray(){ return java.util.Arrays.copyOf(a,n); }
	}
}
