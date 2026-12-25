import java.io.File;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * QuickDraw 3D 1.6 served natively (PpcQuickDraw3D): the library's functions called as a PowerPC program calls them -
 * the math of QD3DMath.h, cameras' matrices, scenes rendered into pixmap draw contexts, 3DMF models the test writes
 * (binary, little-endian and text, shaped as games' and Apple's sample models were) read, bounded and drawn, and the
 * Viewer showing some of them. With -Dhzqd3d.real=DIR naming the folder of the real QuickDraw 3D 1.6 (opt-in: it is
 * never looked for), the same calls go to it and its Viewer too and the results are compared (-Dhzqd3d.out=DIR writes
 * the images side by side); -Dhzqd3d.models=FILE,... and -Dhzqd3d.viewermodels=FILE,... (absolute paths) read other
 * models instead. Headless.
 */
public final class PpcQuickDraw3DTest {
	interface Lib { int tv(String name) throws Exception; String name(); }
	static PpcCarbonHarness h;static M68kMemory m;static Lib ours,real;
	static int failures;

	static int call(Lib lib,String name,int... a) throws Exception {return h.rt.cpu.call(lib.tv(name),a,null);}
	static int callF(Lib lib,String name,int[] a,double[] f) throws Exception {return h.rt.cpu.call(lib.tv(name),a,f);}
	static float lastF(){return (float)h.lastDouble();}
	static int fl(float... v) throws Exception {int p=h.alloc(4*v.length+4);for(int i=0;i<v.length;i++)m.writeLong(p+4*i,Float.floatToIntBits(v[i]));return p;}
	static float[] rf(int p,int n) throws Exception {float[] f=new float[n];for(int i=0;i<n;i++)f[i]=Float.intBitsToFloat(m.readLong(p+4*i));return f;}
	static int blk(Object... v) throws Exception {int p=h.alloc(4*v.length+4);for(int i=0;i<v.length;i++){Object o=v[i];m.writeLong(p+4*i,o instanceof Float?Float.floatToIntBits((Float)o):(Integer)o);}return p;}
	static void fail(String what){failures++;System.out.println("FAIL "+what);}
	static boolean close(float a,float b,float tol){if(Float.isNaN(a)&&Float.isNaN(b))return true;return Math.abs(a-b)<=tol*Math.max(1,Math.max(Math.abs(a),Math.abs(b)));}

	// ================================================================== math

	/**
	 * A math function described by its parameters: p2 p3 p4 v2 v3 q m3 m4 (inputs of 2, 3, 4, 2, 3, 4, 9, 16 floats), f (a
	 * float argument), o2 o3 o4 o9 o16 (an output of that many floats), F (a float result), R (the result pointer).
	 */
	static final String[] MATH={
		"Q3Point2D_Set o2 f f","Q3Param2D_Set o2 f f","Q3Point3D_Set o3 f f f","Q3RationalPoint3D_Set o3 f f f","Q3RationalPoint4D_Set o4 f f f f",
		"Q3Vector2D_Set o2 f f","Q3Vector3D_Set o3 f f f","Q3PolarPoint_Set o2 f f","Q3SphericalPoint_Set o3 f f f",
		"Q3Point2D_To3D p2 o3","Q3RationalPoint3D_To2D p3 o2","Q3Point3D_To4D p3 o4","Q3RationalPoint4D_To3D p4 o3","Q3Vector2D_To3D v2 o3","Q3Vector3D_To2D v3 o2",
		"Q3Point2D_Subtract p2 p2 o2","Q3Param2D_Subtract p2 p2 o2","Q3Point3D_Subtract p3 p3 o3",
		"Q3Point2D_Distance p2 p2 F","Q3Point2D_DistanceSquared p2 p2 F","Q3Param2D_Distance p2 p2 F","Q3Param2D_DistanceSquared p2 p2 F",
		"Q3RationalPoint3D_Distance p3 p3 F","Q3RationalPoint3D_DistanceSquared p3 p3 F","Q3Point3D_Distance p3 p3 F","Q3Point3D_DistanceSquared p3 p3 F",
		"Q3RationalPoint4D_Distance p4 p4 F","Q3RationalPoint4D_DistanceSquared p4 p4 F",
		"Q3Point2D_RRatio p2 p2 f f o2","Q3Param2D_RRatio p2 p2 f f o2","Q3Point3D_RRatio p3 p3 f f o3","Q3RationalPoint4D_RRatio p4 p4 f f o4",
		"Q3Point2D_Vector2D_Add p2 v2 o2","Q3Param2D_Vector2D_Add p2 v2 o2","Q3Point3D_Vector3D_Add p3 v3 o3",
		"Q3Point2D_Vector2D_Subtract p2 v2 o2","Q3Param2D_Vector2D_Subtract p2 v2 o2","Q3Point3D_Vector3D_Subtract p3 v3 o3",
		"Q3Vector2D_Scale v2 f o2","Q3Vector3D_Scale v3 f o3","Q3Vector2D_Length v2 F","Q3Vector3D_Length v3 F","Q3Vector2D_Normalize v2 o2","Q3Vector3D_Normalize v3 o3",
		"Q3Vector2D_Add v2 v2 o2","Q3Vector3D_Add v3 v3 o3","Q3Vector2D_Subtract v2 v2 o2","Q3Vector3D_Subtract v3 v3 o3",
		"Q3Vector2D_Cross v2 v2 F","Q3Vector3D_Cross v3 v3 o3","Q3Point3D_CrossProductTri p3 p3 p3 o3","Q3Vector2D_Dot v2 v2 F","Q3Vector3D_Dot v3 v3 F",
		"Q3Vector2D_Transform v2 m3 o2","Q3Vector3D_Transform v3 m4 o3","Q3Point2D_Transform p2 m3 o2","Q3Param2D_Transform p2 m3 o2",
		"Q3Point3D_Transform p3 m4 o3","Q3RationalPoint4D_Transform p4 m4 o4","Q3Vector2D_Negate v2 o2","Q3Vector3D_Negate v3 o3",
		"Q3Point2D_ToPolar p2 o2","Q3PolarPoint_ToPoint2D p2 o2","Q3Point3D_ToSpherical p3 o3","Q3SphericalPoint_ToPoint3D p3 o3",
		"Q3Matrix3x3_Copy m3 o9","Q3Matrix4x4_Copy m4 o16","Q3Matrix3x3_SetIdentity o9","Q3Matrix4x4_SetIdentity o16",
		"Q3Matrix3x3_Transpose m3 o9","Q3Matrix4x4_Transpose m4 o16","Q3Matrix3x3_Invert m3 o9","Q3Matrix4x4_Invert m4 o16","Q3Matrix3x3_Adjoint m3 o9",
		"Q3Matrix3x3_Multiply m3 m3 o9","Q3Matrix4x4_Multiply m4 m4 o16","Q3Matrix3x3_SetTranslate o9 f f","Q3Matrix3x3_SetScale o9 f f",
		"Q3Matrix3x3_SetRotateAboutPoint o9 p2 f","Q3Matrix4x4_SetTranslate o16 f f f","Q3Matrix4x4_SetScale o16 f f f",
		"Q3Matrix4x4_SetRotateAboutPoint o16 p3 f f f","Q3Matrix4x4_SetRotateAboutAxis o16 p3 n3 f","Q3Matrix4x4_SetRotate_X o16 f","Q3Matrix4x4_SetRotate_Y o16 f",
		"Q3Matrix4x4_SetRotate_Z o16 f","Q3Matrix4x4_SetRotate_XYZ o16 f f f","Q3Matrix4x4_SetRotateVectorToVector o16 n3 n3","Q3Matrix4x4_SetQuaternion o16 u4",
		"Q3Matrix3x3_Determinant m3 F","Q3Matrix4x4_Determinant m4 F",
		"Q3Quaternion_Set o4 f f f f","Q3Quaternion_SetIdentity o4","Q3Quaternion_Copy q o4","Q3Quaternion_Invert q o4","Q3Quaternion_Normalize q o4",
		"Q3Quaternion_Dot q q F","Q3Quaternion_Multiply u4 u4 o4","Q3Quaternion_SetRotateAboutAxis o4 n3 f","Q3Quaternion_SetRotate_XYZ o4 f f f",
		"Q3Quaternion_SetRotate_X o4 f","Q3Quaternion_SetRotate_Y o4 f","Q3Quaternion_SetRotate_Z o4 f","Q3Quaternion_SetMatrix o4 r16",
		"Q3Quaternion_SetRotateVectorToVector o4 n3 n3","Q3Quaternion_MatchReflection q q o4","Q3Quaternion_InterpolateFast u4 u4 t o4",
		"Q3Quaternion_InterpolateLinear u4 u4 t o4","Q3Vector3D_TransformQuaternion v3 u4 o3","Q3Point3D_TransformQuaternion p3 u4 o3",
	};
	static final Random random=new Random(1996);
	static final String DEBUG=System.getProperty("hzqd3d.debug","");
	static float rnd(){return (random.nextFloat()-0.5f)*8;}
	static float[] rnds(int n){float[] f=new float[n];for(int i=0;i<n;i++)f[i]=rnd();return f;}
	static float[] unit(int n){float[] f=rnds(n);double l=0;for(float v:f)l+=v*v;l=Math.sqrt(l);for(int i=0;i<n;i++)f[i]/=l;return f;}
	/** A rotation matrix (for SetMatrix), from a random unit quaternion. */
	static float[] rotation(){float[] q=unit(4);return Q3.quaternionMatrix(q[0],q[1],q[2],q[3]);}

	static void math() throws Exception {
		int tested=0,differ=0;
		for(String spec:MATH){
			String[] w=spec.split(" ");String name=w[0];
			for(int trial=0;trial<4;trial++){
				// the same inputs for both libraries
				List<float[]> inputs=new ArrayList<float[]>();List<Float> floats=new ArrayList<Float>();
				for(int i=1;i<w.length;i++){String k=w[i];
					switch(k){
						case "p2":case "v2":inputs.add(rnds(2));break;case "p3":case "v3":inputs.add(rnds(3));break;case "p4":inputs.add(rnds(4));break;
						case "q":inputs.add(rnds(4));break;case "u4":inputs.add(unit(4));break;case "n3":inputs.add(unit(3));break;
						case "m3":inputs.add(rnds(9));break;case "m4":inputs.add(rnds(16));break;case "r16":inputs.add(rotation());break;
						case "f":floats.add(rnd());break;case "t":floats.add(random.nextFloat());break;default:break;}
				}
				float[][] results=new float[2][];
				for(int li=0;li<2;li++){
					Lib lib=li==0?ours:real;if(lib==null)continue;
					List<Integer> ints=new ArrayList<Integer>();List<Double> fs=new ArrayList<Double>();
					int in=0,fi=0,out=0,outN=0;boolean fres=false;
					for(int i=1;i<w.length;i++){String k=w[i];
						if(k.startsWith("o")){outN=Integer.parseInt(k.substring(1));out=h.alloc(4*outN+8);for(int z=0;z<outN;z++)m.writeLong(out+4*z,0x7fc00000);ints.add(out);}
						else if(k.equals("F"))fres=true;
						else if(k.equals("f")||k.equals("t")){float v=floats.get(fi++);fs.add((double)v);ints.add(0);} // a float takes an integer slot too
						else{ints.add(fl(inputs.get(in++)));}
					}
					int[] ia=new int[ints.size()];for(int i=0;i<ia.length;i++)ia[i]=ints.get(i);
					double[] fa=new double[fs.size()];for(int i=0;i<fa.length;i++)fa[i]=fs.get(i);
					int r=callF(lib,name,ia,fa);
					if(fres)results[li]=new float[]{lastF()};
					else{results[li]=rf(out,outN);if(r!=out&&r!=0)results[li]=null;}
				}
				tested++;
				if(real==null||results[0]==null||results[1]==null)continue;
				boolean same=results[0].length==results[1].length;
				for(int i=0;same&&i<results[0].length;i++)if(!close(results[0][i],results[1][i],2e-4f))same=false;
				if(DEBUG.contains(name))System.out.println("debug "+name+" inputs "+inputs.stream().map(java.util.Arrays::toString).reduce("",String::concat)+" floats "+floats+" ours "+java.util.Arrays.toString(results[0])+" Apple's "+java.util.Arrays.toString(results[1]));
				if(!same){differ++;if(differ<=40)System.out.println("math "+name+": ours "+java.util.Arrays.toString(results[0])+" Apple's "+java.util.Arrays.toString(results[1]));}
			}
		}
		System.out.println("math: "+tested+" calls, "+differ+" differ from QuickDraw 3D 1.6");
		if(differ>0)fail("math: "+differ+" results differ");
	}


	// ================================================================== rendering

	static final int W=128,H=128;
	static final String PROBE=System.getProperty("hzqd3d.probe","");
	/** A scene: submits objects to a view of {@code lib} (lights made with {@link #lights}). */
	interface Scene { void draw(Lib lib,int view) throws Exception; }
	static final class Named { final String name;final String lights;final Scene s;int camera;float[] eye;Named(String n,String l,Scene s){name=n;lights=l;this.s=s;} Named ortho(){camera=1;return this;} }
	static int vtx(float x,float y,float z,int attrs) throws Exception {return blk(x,y,z,attrs);}
	static int attrs(Lib lib,Object... kv) throws Exception {
		int s=call(lib,"Q3AttributeSet_New");
		for(int i=0;i+1<kv.length;i+=2){int type=(Integer)kv[i];Object v=kv[i+1];int p=v instanceof float[]?fl((float[])v):blk(v);call(lib,"Q3AttributeSet_Add",s,type,p);}
		return s;
	}
	static final float[] RED={1,0,0},GREEN={0,1,0},BLUE={0,0,1},WHITE={1,1,1};
	/** A light group: 'a' ambient 0.3, 'd' directional from the upper left front, 'p' point light, 's' spot light. */
	static int lights(Lib lib,String spec) throws Exception {
		int g=call(lib,"Q3LightGroup_New");
		for(char c:spec.toCharArray()){
			int l=0;
			switch(c){
				case 'a':l=call(lib,"Q3AmbientLight_New",blk(1,0.3f,1f,1f,1f));break;
				case 'd':l=call(lib,"Q3DirectionalLight_New",blk(1,1f,1f,1f,1f,0,0.5f,-0.5f,-1f));break;
				case 'p':l=call(lib,"Q3PointLight_New",blk(1,1f,1f,1f,1f,0,1,1.5f,1.5f,2f));break;
				case 'q':l=call(lib,"Q3PointLight_New",blk(1,1f,1f,1f,1f,0,0,0f,0f,3f));break;
				case 'Q':l=call(lib,"Q3PointLight_New",blk(1,1f,1f,1f,1f,0,2,0f,0f,1.5f));break;
				case 'r':l=call(lib,"Q3SpotLight_New",blk(1,1f,1f,1f,1f,0,0,0f,0f,4f,0f,0f,-1f,0.2f,0.4f,0));break;
				case 's':l=call(lib,"Q3SpotLight_New",blk(1,1f,1f,1f,1f,0,0,0f,0f,4f,0f,0f,-1f,0.2f,0.4f,1));break;
				default:continue;
			}
			call(lib,"Q3Group_AddObject",g,l);call(lib,"Q3Object_Dispose",l);
		}
		return g;
	}
	static int[] render(Lib lib,Named sc) throws Exception {
		int buf=h.alloc(W*H*4);
		int dc=call(lib,"Q3PixmapDrawContext_New",blk(1, 1f,0.2f,0.3f,0.4f, 0f,0f,0f,0f, 0, 0,0,0,0,0, 0, 0,  buf,W,H,W*4,32,1,0,0));
		int cam=sc.eye!=null?call(lib,"Q3ViewAngleAspectCamera_New",blk(sc.eye[0],sc.eye[1],sc.eye[2], sc.eye[3],sc.eye[4],sc.eye[5], 0f,1f,0f, sc.eye[6],sc.eye[7], -1f,1f,2f,2f, 0.8f,1f)):sc.camera==1?call(lib,"Q3OrthographicCamera_New",blk(0f,0f,5f, 0f,0f,0f, 0f,1f,0f, 0.1f,100f, -1f,1f,2f,2f, -2f,2f,2f,-2f))
			:call(lib,"Q3ViewAngleAspectCamera_New",blk(0f,0f,5f, 0f,0f,0f, 0f,1f,0f, 0.1f,100f, -1f,1f,2f,2f, 0.8f,1f));
		int view=call(lib,"Q3View_New");
		int r=call(lib,"Q3Renderer_NewFromType",Q3.INTERACTIVE);
		call(lib,"Q3View_SetRenderer",view,r);call(lib,"Q3View_SetDrawContext",view,dc);call(lib,"Q3View_SetCamera",view,cam);
		int lg=lights(lib,sc.lights);call(lib,"Q3View_SetLightGroup",view,lg);
		if(call(lib,"Q3View_StartRendering",view)==0)throw new AssertionError(lib.name()+" "+sc.name+": StartRendering failed");
		int guard=0;
		do{sc.s.draw(lib,view);}while(call(lib,"Q3View_EndRendering",view)==1&&++guard<4);
		call(lib,"Q3View_Sync",view);
		int[] px=new int[W*H];for(int i=0;i<W*H;i++)px[i]=m.readLong(buf+4*i)|0xff000000;
		for(int o:new int[]{view,r,dc,cam,lg})call(lib,"Q3Object_Dispose",o);
		return px;
	}
	/** A quad of two triangles as a TriMesh: corners x0 y0 .. x1 y1 at depth z, with vertex normals (0 0 1) and UVs. */
	static int quad(Lib lib,float x0,float y0,float x1,float y1,float z,int attrs,boolean uv) throws Exception {
		int tris=blk(0,1,2,0,2,3);int pts=fl(x0,y0,z, x1,y0,z, x1,y1,z, x0,y1,z);
		int nrm=fl(0,0,1,0,0,1,0,0,1,0,0,1);int uvs=fl(0,0,1,0,1,1,0,1);
		int va=uv?blk(3,nrm,0,1,uvs,0):blk(3,nrm,0);
		return blk(attrs,2,tris,0,0,0,0,0,0,4,pts,uv?2:1,va, x0,y0,z,x1,y1,z,0);
	}
	static List<Named> scenes(){
		List<Named> l=new ArrayList<Named>();
		l.add(new Named("ambient-triangle","a",(lib,v)->{call(lib,"Q3Triangle_Submit",blk(-1f,-1f,0f,0, 1f,-1f,0f,0, 0f,1f,0f,0, attrs(lib,Q3.ATTR_DIFFUSE,RED)),v);}));
		l.add(new Named("unlit-default","ad",(lib,v)->{call(lib,"Q3Triangle_Submit",blk(-1f,-1f,0f,0, 1f,-1f,0f,0, 0f,1f,0f,0, attrs(lib,Q3.ATTR_DIFFUSE,GREEN)),v);}));
		l.add(new Named("lambert-sphere","ad",(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3AttributeSet_Submit",attrs(lib,Q3.ATTR_DIFFUSE,new float[]{0.8f,0.6f,0.2f}),v);
			call(lib,"Q3Ellipsoid_Submit",blk(0f,0f,0f, 0f,1.3f,0f, 0f,0f,1.3f, 1.3f,0f,0f, 0f,1f,0f,1f, 0, 0,0),v);}));
		l.add(new Named("phong-sphere","ad",(lib,v)->{int s=call(lib,"Q3PhongIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3AttributeSet_Submit",attrs(lib,Q3.ATTR_DIFFUSE,new float[]{0.2f,0.4f,0.9f},Q3.ATTR_SPECULAR_CONTROL,new float[]{20}),v);
			call(lib,"Q3Ellipsoid_Submit",blk(0f,0f,0f, 0f,1.3f,0f, 0f,0f,1.3f, 1.3f,0f,0f, 0f,1f,0f,1f, 0, 0,0),v);}));
		l.add(new Named("trimesh-lit","ad",(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3MatrixTransform_Submit",fl(0.8f,0,-0.6f,0, 0,1,0,0, 0.6f,0,0.8f,0, 0,0,0,1),v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-1.5f,-1.5f,1.5f,1.5f,0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE),false),v);}));
		l.add(new Named("backfacing-both","a",(lib,v)->backfacing(lib,v,0)));
		l.add(new Named("backfacing-remove","a",(lib,v)->backfacing(lib,v,1)));
		l.add(new Named("backfacing-flip","ad",(lib,v)->backfacing(lib,v,2)));
		l.add(new Named("flat-sphere","ad",(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);call(lib,"Q3InterpolationStyle_Submit",0,v);
			call(lib,"Q3Ellipsoid_Submit",blk(0f,0f,0f, 0f,1.3f,0f, 0f,0f,1.3f, 1.3f,0f,0f, 0f,1f,0f,1f, 0, 0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));
		l.add(new Named("texture","a",(lib,v)->{
			int img=h.alloc(4*4*4);int[] c={0xffff0000,0xff00ff00,0xff0000ff,0xffffffff};
			for(int y=0;y<4;y++)for(int x=0;x<4;x++)m.writeLong(img+4*(y*4+x),c[(y<2?0:2)+(x<2?0:1)]);
			int st=call(lib,"Q3MemoryStorage_New",img,64);int tex=call(lib,"Q3PixmapTexture_New",blk(st,4,4,16,32,Q3.PIXEL_ARGB32,0,0));
			int sh=call(lib,"Q3TextureShader_New",tex);call(lib,"Q3Shader_Submit",sh,v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-1.5f,-1.5f,1.5f,1.5f,0,0,true),v);}));
		l.add(new Named("transparent","a",(lib,v)->{
			call(lib,"Q3TriMesh_Submit",quad(lib,-1.5f,-1.5f,0.5f,0.5f,0,attrs(lib,Q3.ATTR_DIFFUSE,RED,Q3.ATTR_TRANSPARENCY,new float[]{0.5f,0.5f,0.5f}),false),v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-0.5f,-0.5f,1.5f,1.5f,-0.5f,attrs(lib,Q3.ATTR_DIFFUSE,BLUE),false),v);}));
		l.add(new Named("box-cylinder","ad",(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3MatrixTransform_Submit",fl(0.8f,0.36f,-0.48f,0, 0,0.8f,0.6f,0, 0.6f,-0.48f,0.64f,0, 0,0,0,1),v);
			call(lib,"Q3Box_Submit",blk(-1.8f,-0.5f,-0.5f, 0f,1f,0f, 0f,0f,1f, 1f,0f,0f, 0,attrs(lib,Q3.ATTR_DIFFUSE,RED)),v);
			call(lib,"Q3Cylinder_Submit",blk(0.8f,-0.8f,0f, 0f,1.6f,0f, 0f,0f,0.6f, 0.6f,0f,0f, 0f,1f,0f,1f, 3, 0,0,0,0,attrs(lib,Q3.ATTR_DIFFUSE,GREEN)),v);}));
		l.add(new Named("fog","ad",(lib,v)->{call(lib,"Q3FogStyle_Submit",blk(1,0,4f,6f,1f, 1f,0.5f,0.5f,0.5f),v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-2f,-1f,0f,1f,0,attrs(lib,Q3.ATTR_DIFFUSE,RED),false),v);
			call(lib,"Q3TriMesh_Submit",quad(lib,0f,-1f,2f,1f,-1.5f,attrs(lib,Q3.ATTR_DIFFUSE,RED),false),v);}));
		// Bugdom's fog: exponential squared with density 1 and colour (0,0,0,0); its mode 4 (plane-based linear, drawn here as
		// linear) is not compared: Apple's IR hands RAVE a stray mode for it
		for(String fm:new String[]{"2 4 6 1","0 4 6 1"}){String[] f=fm.split(" ");
			l.add(new Named("fog-"+fm.replace(' ','_'),"ad",(lib,v)->{call(lib,"Q3FogStyle_Submit",blk(1,Integer.parseInt(f[0]),Float.parseFloat(f[1]),Float.parseFloat(f[2]),Float.parseFloat(f[3]), 0f,0f,0f,0f),v);
				call(lib,"Q3TriMesh_Submit",quad(lib,-2f,-1f,0f,1f,0,attrs(lib,Q3.ATTR_DIFFUSE,RED),false),v);
				call(lib,"Q3TriMesh_Submit",quad(lib,0f,-1f,2f,1f,-1.5f,attrs(lib,Q3.ATTR_DIFFUSE,GREEN),false),v);}));}
		l.add(new Named("point-spot","ps",(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-2f,-2f,2f,2f,0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE),false),v);}));
		for(String lt:new String[]{"q","Q","r","s"})l.add(new Named("light-"+lt,lt,(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3TriMesh_Submit",quad(lib,-2f,-2f,2f,2f,0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE),false),v);}));
		for(String lt:new String[]{"p","q","Q","r","s","ps"})l.add(new Named("grid-"+lt,lt,(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3TriMesh_Submit",grid(lib,8,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));
		for(String lt:new String[]{"d","p","s"})l.add(new Named("gouraud-"+lt,lt,(lib,v)->{int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			call(lib,"Q3InterpolationStyle_Submit",1,v);call(lib,"Q3TriMesh_Submit",grid(lib,8,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));
		l.add(new Named("gouraud-sphere","ad",(lib,v)->{int s=call(lib,"Q3PhongIllumination_New");call(lib,"Q3Shader_Submit",s,v);call(lib,"Q3InterpolationStyle_Submit",1,v);
			call(lib,"Q3AttributeSet_Submit",attrs(lib,Q3.ATTR_DIFFUSE,new float[]{0.2f,0.4f,0.9f},Q3.ATTR_SPECULAR_CONTROL,new float[]{20}),v);
			call(lib,"Q3Ellipsoid_Submit",blk(0f,0f,0f, 0f,1.3f,0f, 0f,0f,1.3f, 1.3f,0f,0f, 0f,1f,0f,1f, 0, 0,0),v);}));
		// facing with normals: four clockwise (seen from the camera) triangles; vertex normals toward (+z) / away, face normals toward / away
		l.add(new Named("facing-normals","ad",(lib,v)->{call(lib,"Q3BackfacingStyle_Submit",1,v);int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
			float[][] offs={{-1.5f,0.2f},{0.5f,0.2f},{-1.5f,-1.8f},{0.5f,-1.8f}};
			for(int k=0;k<4;k++){float x=offs[k][0],y=offs[k][1];
				int tris=blk(0,2,1);int pts=fl(x,y,0, x+1,y,0, x+0.5f,y+1.4f,0);float nz=(k%2==0)?1:-1;
				int vn=fl(0,0,nz,0,0,nz,0,0,nz),fn=fl(0,0,nz);
				int d=k<2?blk(attrs(lib,Q3.ATTR_DIFFUSE,RED),1,tris,0,0,0,0,0,0,3,pts,1,blk(3,vn,0), x,y,0f,x+1,y+1.4f,0f,0)
					:blk(attrs(lib,Q3.ATTR_DIFFUSE,GREEN),1,tris,1,blk(3,fn,0),0,0,0,0,3,pts,0,0, x,y,0f,x+1,y+1.4f,0f,0);
				call(lib,"Q3TriMesh_Submit",d,v);}}));
		// an "E" (concave) general polygon that claims to be convex, as 3DTexter's letters do
		for(int hint=0;hint<3;hint++){final int hh=hint;l.add(new Named("gpolygon-hint"+hint,"ad",(lib,v)->{
			float[] e={92,-34,124,-34,124,-39,99,-39,98,-40,98,-59,99,-60,121,-60,121,-65,99,-65,98,-66,98,-88,99,-89,126,-89,126,-94,91,-94,91,-34};
			int n=e.length/2;int verts=h.alloc(16*n);for(int i=0;i<n;i++){m.writeLong(verts+16*i,Float.floatToIntBits((e[2*i]-108)/30f));m.writeLong(verts+16*i+4,Float.floatToIntBits((e[2*i+1]+64)/30f));m.writeLong(verts+16*i+8,0);m.writeLong(verts+16*i+12,0);}
			call(lib,"Q3GeneralPolygon_Submit",blk(1,blk(n,verts),hh,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));}
		// a quad beyond the frustum on every side: every row and column of the pane is covered (Nanosaur's top line)
		l.add(new Named("full-cover","a",(lib,v)->call(lib,"Q3TriMesh_Submit",quad(lib,-9f,-9f,9f,9f,0,attrs(lib,Q3.ATTR_DIFFUSE,RED),false),v)));
		l.add(new Named("sphere-edges","a",(lib,v)->{call(lib,"Q3FillStyle_Submit",1,v);
			call(lib,"Q3Ellipsoid_Submit",blk(0f,0f,0f, 0f,1.3f,0f, 0f,0f,1.3f, 1.3f,0f,0f, 0f,1f,0f,1f, 0, 0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));
		l.add(new Named("cylinder-edges","a",(lib,v)->{call(lib,"Q3FillStyle_Submit",1,v);
			call(lib,"Q3MatrixTransform_Submit",fl(1,0,0,0, 0,0.8f,0.6f,0, 0,-0.6f,0.8f,0, 0,0,0,1),v);
			call(lib,"Q3Cylinder_Submit",blk(0f,-1f,0f, 0f,2f,0f, 0f,0f,1f, 1f,0f,0f, 0f,1f,0f,1f, 3, 0,0,0,0,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);}));
		l.add(new Named("ortho-lines","a",(lib,v)->{
			call(lib,"Q3Line_Submit",blk(-1.5f,-1.5f,0f,0, 1.5f,1.2f,0f,0, attrs(lib,Q3.ATTR_DIFFUSE,GREEN)),v);
			call(lib,"Q3Point_Submit",blk(-1f,1f,0f,attrs(lib,Q3.ATTR_DIFFUSE,WHITE)),v);
			call(lib,"Q3TriMesh_Submit",quad(lib,0.5f,-1.5f,1.5f,-0.5f,0,attrs(lib,Q3.ATTR_DIFFUSE,RED),false),v);}).ortho());
		return l;
	}
	/** An n x n grid over -2..2 at z 0, normals toward the camera. */
	static int grid(Lib lib,int n,int attrs) throws Exception {
		int np=(n+1)*(n+1);float[] p=new float[3*np],nr=new float[3*np];int[] t=new int[6*n*n];
		for(int j=0;j<=n;j++)for(int i=0;i<=n;i++){int k=j*(n+1)+i;p[3*k]=-2+4f*i/n;p[3*k+1]=-2+4f*j/n;nr[3*k+2]=1;}
		int q=0;for(int j=0;j<n;j++)for(int i=0;i<n;i++){int a=j*(n+1)+i;t[q++]=a;t[q++]=a+1;t[q++]=a+n+2;t[q++]=a;t[q++]=a+n+2;t[q++]=a+n+1;}
		int tris=h.alloc(4*t.length);for(int i=0;i<t.length;i++)m.writeLong(tris+4*i,t[i]);
		return blk(attrs,2*n*n,tris,0,0,0,0,0,0,np,fl(p),1,blk(3,fl(nr),0), -2f,-2f,0f,2f,2f,0f,0);
	}
	static void backfacing(Lib lib,int v,int style) throws Exception {
		call(lib,"Q3BackfacingStyle_Submit",style,v);
		int s=call(lib,"Q3LambertIllumination_New");call(lib,"Q3Shader_Submit",s,v);
		// left: faces the camera; right: faces away (clockwise), both with normals toward the camera
		call(lib,"Q3Triangle_Submit",blk(-1.8f,-1f,0f,0, -0.2f,-1f,0f,0, -1f,1f,0f,0, attrs(lib,Q3.ATTR_DIFFUSE,RED)),v);
		call(lib,"Q3Triangle_Submit",blk(0.2f,-1f,0f,0, 1f,1f,0f,0, 1.8f,-1f,0f,0, attrs(lib,Q3.ATTR_DIFFUSE,RED)),v);
	}
	static void savePng(File f,int[] a,int[] b) throws Exception {
		int s=2;java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(W*s*2+8,H*s,java.awt.image.BufferedImage.TYPE_INT_RGB);
		for(int k=0;k<2;k++){int[] px=k==0?a:b;if(px==null)continue;for(int y=0;y<H*s;y++)for(int x=0;x<W*s;x++)img.setRGB(k*(W*s+8)+x,y,px[(y/s)*W+x/s]);}
		javax.imageio.ImageIO.write(img,"png",f);
	}
	static void rendering() throws Exception {
		File out=System.getProperty("hzqd3d.out")==null?null:new File(System.getProperty("hzqd3d.out"));if(out!=null)out.mkdirs();
		for(Named sc:scenes()){
			int[] a=render(ours,sc);int[] b=null;
			try{b=real==null?null:render(real,sc);}catch(Exception e){System.out.println("render "+sc.name+": Apple's failed: "+e);}
			if(out!=null)savePng(new File(out,sc.name+".png"),a,b);
			if(b==null)continue;
			int diff=0,maxd=0;
			for(int i=0;i<W*H;i++){int d=0;for(int sh=0;sh<24;sh+=8)d=Math.max(d,Math.abs(((a[i]>>>sh)&255)-((b[i]>>>sh)&255)));if(d>12)diff++;maxd=Math.max(maxd,d);}
			System.out.printf("render %-20s %5d pixels differ (max %d)%n",sc.name,diff,maxd);
			if(sc.name.equals("full-cover")){int[][] both={a,b};for(int k=0;k<2;k++){int[] px=both[k];int top=0,bot=0,lft=0,rgt=0;
				for(int i=0;i<W;i++){if((px[i]&0xffffff)!=(px[W*H/2+W/2]&0xffffff))top++;if((px[(H-1)*W+i]&0xffffff)!=(px[W*H/2+W/2]&0xffffff))bot++;}
				for(int j=0;j<H;j++){if((px[j*W]&0xffffff)!=(px[W*H/2+W/2]&0xffffff))lft++;if((px[j*W+W-1]&0xffffff)!=(px[W*H/2+W/2]&0xffffff))rgt++;}
				System.out.printf("  %s uncovered edge pixels: top %d bottom %d left %d right %d%n",k==0?"ours":"Apple's",top,bot,lft,rgt);}}
			if(PROBE.contains(sc.name))for(int y=8;y<H;y+=16){StringBuilder sb=new StringBuilder("  y"+y+":");for(int x=8;x<W;x+=16)sb.append(String.format(" %06X/%06X",a[y*W+x]&0xffffff,b[y*W+x]&0xffffff));System.out.println(sb);}
			// exponential fog: drawn over start..end as the ATI engine this RAVE answers as (Apple's IR + software engine: per unit)
			boolean rangeFog=sc.name.startsWith("fog-2")&&!PpcRave.APPLE_SOFTWARE;
			if(diff>W*H/25&&!sc.name.contains("sphere")&&!sc.name.contains("cylinder")&&!rangeFog)fail("render "+sc.name+": "+diff+" pixels differ");
		}
	}


	// ================================================================== 3DMF models

	/** Reads a 3DMF file into a display group with {@code lib} (the drawable objects, as games load their models); also counts objects. */
	static int readModel(Lib lib,byte[] b,int[] count) throws Exception {return readModel(lib,b,count,null);}
	/** As above; {@code types} gets the leaf types of the objects read ("mtrx dspg ..."). */
	static int readModel(Lib lib,byte[] b,int[] count,StringBuilder types) throws Exception {
		int buf=h.alloc(b.length);m.load(buf,b);
		int st=call(lib,"Q3MemoryStorage_New",buf,b.length);int f=call(lib,"Q3File_New");call(lib,"Q3File_SetStorage",f,st);
		int mode=h.alloc(4);if(call(lib,"Q3File_OpenRead",f,mode)==0)throw new AssertionError(lib.name()+": OpenRead failed");
		int g=call(lib,"Q3DisplayGroup_New");
		while(call(lib,"Q3File_IsEndOfFile",f)==0){int o=call(lib,"Q3File_ReadObject",f);if(o==0)break;count[0]++;
			if(types!=null)types.append(types.length()>0?" ":"").append(fcs(call(lib,"Q3Object_GetLeafType",o)).trim());
			if(call(lib,"Q3Object_IsDrawable",o)!=0)call(lib,"Q3Group_AddObject",g,o);call(lib,"Q3Object_Dispose",o);}
		call(lib,"Q3File_Close",f);call(lib,"Q3Object_Dispose",f);call(lib,"Q3Object_Dispose",st);
		return g;
	}

	/**
	 * A 3DMF model the test writes, shaped as the games' and Apple's sample models were (view hints, nested and ordered
	 * display groups, Meshes with vertex and corner attribute sets, TriMeshes with attribute arrays and mipmap textures,
	 * references through a table of contents, text and little-endian files), and what reading it must give: the leaf
	 * types of the top-level objects, the exact bounding box of the drawable ones, the colour channels that lead in its
	 * picture ("r", "rg" ...).
	 */
	static final class Model { final String name;final byte[] data;final String types;final float[] box;final String colour;
		Model(String n,byte[] d,String t,float[] b,String c){name=n;data=d;types=t;box=b;colour=c;} }

	/** A binary 3DMF file being written (big-endian, or little-endian 'FMD3'): objects are type, size, data (padded to 4 bytes); begin/end nest. */
	static final class Bin {
		byte[] a=new byte[4096];int n;final boolean little;final java.util.ArrayDeque<Integer> open=new java.util.ArrayDeque<Integer>();final List<int[]> toc=new ArrayList<int[]>();
		Bin(boolean little){this.little=little;w(Q3.fc("3DMF"),16);h(1);h(6);w(0,0,0);}
		Bin u8(int v){if(n==a.length)a=java.util.Arrays.copyOf(a,2*n);a[n++]=(byte)v;return this;}
		Bin h(int v){return little?u8(v).u8(v>>8):u8(v>>8).u8(v);}
		Bin w(int... v){for(int x:v){if(little)u8(x).u8(x>>8).u8(x>>16).u8(x>>24);else u8(x>>24).u8(x>>16).u8(x>>8).u8(x);}return this;}
		Bin f(float... v){for(float x:v)w(Float.floatToIntBits(x));return this;}
		Bin pad(){while((n&3)!=0)u8(0);return this;}
		void put(int at,int v){for(int i=0;i<4;i++)a[at+i]=(byte)(little?v>>8*i:v>>24-8*i);}
		Bin begin(String type){w(Q3.fc(type));open.push(n);return w(0);}
		Bin end(){pad();int at=open.pop();put(at,n-at-4);return this;}
		/** An object with data: Integer words, Float, float[], int[], byte[] (raw). */
		Bin o(String type,Object... v){begin(type);for(Object x:v){if(x instanceof Integer)w((Integer)x);else if(x instanceof Float)f((Float)x);else if(x instanceof float[])f((float[])x);
			else if(x instanceof int[])w((int[])x);else for(byte y:(byte[])x)u8(y);}return end();}
		/** Marks where the next object starts as table-of-contents entry {@code id}. */
		Bin label(int id,String type){toc.add(new int[]{id,n,Q3.fc(type)});return this;}
		Bin ref(int id){return o("rfrn",id);}
		byte[] done(){
			if(!toc.isEmpty()){int at=n;begin("toc ").w(0,0,toc.size()+1,-1,1,16,toc.size());for(int[] e:toc)w(e[0],0,e[1],e[2]);end();put(16,0);put(20,at);}
			return java.util.Arrays.copyOf(a,n);
		}
	}
	static float[] translate(float x,float y,float z){return new float[]{1,0,0,0, 0,1,0,0, 0,0,1,0, x,y,z,1};}
	static float[] scaling(float x,float y,float z){return new float[]{x,0,0,0, 0,y,0,0, 0,0,z,0, 0,0,0,1};}
	/** A box's corners (bit 0 x, bit 1 y, bit 2 z) and its faces, counter-clockwise seen from outside (-x +x -y +y -z +z). */
	static float[] boxPoints(float[] lo,float[] hi){float[] p=new float[24];for(int i=0;i<8;i++){p[3*i]=(i&1)!=0?hi[0]:lo[0];p[3*i+1]=(i&2)!=0?hi[1]:lo[1];p[3*i+2]=(i&4)!=0?hi[2]:lo[2];}return p;}
	static final int[][] BOX_FACES={{0,4,6,2},{1,3,7,5},{0,1,5,4},{2,6,7,3},{0,2,3,1},{4,5,7,6}};
	static int[] boxTriangles(){int[] t=new int[36];int k=0;for(int[] f:BOX_FACES){t[k++]=f[0];t[k++]=f[1];t[k++]=f[2];t[k++]=f[0];t[k++]=f[2];t[k++]=f[3];}return t;}
	/** Unit normals from the centre of the points' box to each point (a box's corner normals). */
	static float[] cornerNormals(float[] p){float[] c=new float[3];for(int k=0;k<3;k++){float lo=Float.MAX_VALUE,hi=-Float.MAX_VALUE;for(int i=k;i<p.length;i+=3){lo=Math.min(lo,p[i]);hi=Math.max(hi,p[i]);}c[k]=(lo+hi)/2;}
		float[] nr=new float[p.length];for(int i=0;i<p.length;i+=3){double l=0;for(int k=0;k<3;k++)l+=(p[i+k]-c[k])*(p[i+k]-c[k]);l=Math.sqrt(l);for(int k=0;k<3;k++)nr[i+k]=(float)((p[i+k]-c[k])/l);}return nr;}
	static float[] uvs(int n){float[] u=new float[2*n];for(int i=0;i<n;i++){u[2*i]=i&1;u[2*i+1]=(i>>1)&1;}return u;}
	static float[] bounds(float[] p){float[] b={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
		for(int i=0;i<p.length;i+=3)for(int k=0;k<3;k++){b[k]=Math.min(b[k],p[i+k]);b[k+3]=Math.max(b[k+3],p[i+k]);}return b;}

	/**
	 * A Mesh container: vertices, faces, vertex attribute sets (normal, and shading UV when {@code uv}) listed by Include
	 * or Exclude, corner attribute sets (the face's normal at {vertex, face} pairs; {@link #ALL_CORNERS} for every one),
	 * and the mesh's attribute set ({@code attrs}: type, floats ... ; null for none). A face row starting with
	 * {@link #HOLE} is a contour (a hole) of the face before it: the file lists it after that face with a negative count,
	 * and nFaces leaves it out.
	 */
	static void mesh(Bin b,float[] v,int[][] rows,boolean exclude,boolean uv,int[][] corners,Object... attrs){
		int nv=v.length/3;
		List<int[]> fl=new ArrayList<int[]>();for(int[] f:rows)if(f[0]!=HOLE)fl.add(f);int[][] faces=fl.toArray(new int[0][]);
		b.begin("cntr").begin("mesh").w(nv).f(v).w(faces.length,rows.length-faces.length);
		for(int[] f:rows){if(f[0]==HOLE)b.w(1-f.length).w(java.util.Arrays.copyOfRange(f,1,f.length));else b.w(f.length).w(f);}b.end();
		float[] nr=cornerNormals(v),u=uvs(nv);
		b.begin("cntr");if(exclude)b.o("vasl",nv,1,0);else{b.begin("vasl").w(nv,0,nv);for(int i=0;i<nv;i++)b.w(i);b.end();}
		for(int i=0;i<nv;i++){b.begin("cntr").o("attr").o("nrml",nr[3*i],nr[3*i+1],nr[3*i+2]);if(uv)b.o("shuv",u[2*i],u[2*i+1]);b.end();}
		b.end();
		if(corners==ALL_CORNERS){List<int[]> all=new ArrayList<int[]>();for(int f=0;f<faces.length;f++)for(int x:faces[f])all.add(new int[]{x,f});corners=all.toArray(new int[0][]);}
		if(corners!=null){b.begin("cntr").begin("crnr").w(corners.length);for(int[] c:corners)b.w(c[0],1,c[1]);b.end();
			for(int[] c:corners){int[] f=faces[c[1]];float[] e=new float[6];for(int k=0;k<3;k++){e[k]=v[3*f[1]+k]-v[3*f[0]+k];e[k+3]=v[3*f[2]+k]-v[3*f[0]+k];}
				float x=e[1]*e[5]-e[2]*e[4],y=e[2]*e[3]-e[0]*e[5],z=e[0]*e[4]-e[1]*e[3],l=(float)Math.sqrt(x*x+y*y+z*z);
				b.begin("cntr").o("attr").o("nrml",x/l,y/l,z/l).end();}
			b.end();}
		if(attrs.length>0){b.begin("cntr").o("attr");for(int i=0;i+1<attrs.length;i+=2)b.o((String)attrs[i],attrs[i+1]);b.end();}
		b.end();
	}
	static final int[][] ALL_CORNERS={};
	static final int HOLE=Integer.MIN_VALUE;
	static int[][] boxFaces(){int[][] f=new int[6][];for(int i=0;i<6;i++)f[i]=BOX_FACES[i].clone();return f;}
	/**
	 * A TriMesh container: triangles, points (the box it states is theirs), attribute arrays ({type, where (0 triangles,
	 * 2 vertices), float[]}), then {@code rest} (its attribute set or a reference to one). Indices take 1, 2 or 4 bytes
	 * by the number of points.
	 */
	static void triMesh(Bin b,int[] tris,float[] pts,Object[][] arrays,Runnable rest){
		int np=pts.length/3,nt=tris.length/3,nta=0,nva=0;for(Object[] x:arrays)if((Integer)x[1]==0)nta++;else nva++;
		b.begin("cntr").begin("tmsh").w(nt,nta,0,0,np,nva);
		for(int t:tris){if(np<=0xff)b.u8(t);else if(np<=0xffff)b.h(t);else b.w(t);}
		b.f(pts).f(bounds(pts)).w(0).end();
		int[] pos=new int[3];
		for(Object[] x:arrays){int where=(Integer)x[1];b.begin("atar").w((Integer)x[0],0,where,pos[where]++,0).f((float[])x[2]).end();}
		if(rest!=null)rest.run();
		b.end();
	}
	/** An n x n grid over -s..s in x and z at height y, facing up, as triangles and points. */
	static int[] gridTriangles(int n){int[] t=new int[6*n*n];int q=0;for(int j=0;j<n;j++)for(int i=0;i<n;i++){int a=j*(n+1)+i;t[q++]=a;t[q++]=a+n+1;t[q++]=a+n+2;t[q++]=a;t[q++]=a+n+2;t[q++]=a+1;}return t;}
	static float[] gridPoints(int n,float s,float y){float[] p=new float[3*(n+1)*(n+1)];for(int j=0;j<=n;j++)for(int i=0;i<=n;i++){int k=3*(j*(n+1)+i);p[k]=-s+2*s*i/n;p[k+1]=y;p[k+2]=-s+2*s*j/n;}return p;}
	static float[] repeat(int n,float... v){float[] r=new float[n*v.length];for(int i=0;i<n;i++)System.arraycopy(v,0,r,i*v.length,v.length);return r;}
	/** A 4x4 RGB16 (x1555) image of one colour, big-endian. */
	static byte[] rgb16(int c){byte[] b=new byte[32];for(int i=0;i<16;i++){b[2*i]=(byte)(c>>8);b[2*i+1]=(byte)c;}return b;}
	/** A texture shader container with a 4x4 RGB16 mipmap texture (one level) of colour {@code c}. */
	static void textureShader(Bin b,int c){b.begin("cntr").o("txsu").o("txmm",0,2,0,0,4,4,8,0,rgb16(c)).end();}
	/** View hints: the interactive renderer, a camera, an ambient and a directional light, an attribute set, clear colour and size. */
	static void viewHints(Bin b,boolean vendor){
		b.begin("cntr").o("vwhn");
		if(vendor)b.begin("cntr").o("ctwn").o("vnid",0,0).end();else b.begin("cntr").o("ctwn").o("dbbp",0).end();
		b.begin("cntr").o("vana",0.7f,1.2f).o("cmpl",1f,3f,14f, 1f,0.5f,0f, 0f,1f,0f).o("cmrg",0.5f,60f).o("cmvp",-1f,1f,2f,2f).end()
			.begin("cntr").o("ambn").o("lght",1,0.35f,1f,1f,1f).end()
			.begin("cntr").o("drct",0.5f,-0.5f,-0.7f,0).o("lght",1,0.9f,1f,1f,1f).end()
			.begin("cntr").o("attr").o("camb",0.6f).o("kdif",0.8f,0.8f,0.8f).o("kspc",0.5f,0.5f,0.5f).o("cspc",12f).o("kxpr",1f,1f,1f).end()
			.o("imcc",1f,0f,0.6f,1f).o("imdm",240,200).end();
	}
	static final float[] UNIT_LO={-1,-1,-1},UNIT_HI={1,1,1};

	static List<Model> synthModels(){
		List<Model> l=new ArrayList<Model>();
		// a WormHole ship: view hints, a transform, display groups three deep with transforms and an attribute set (with a
		// custom element no one registered), a Mesh whose vertices all have a normal and a UV (an Include list)
		{Bin b=new Bin(false);viewHints(b,false);b.o("mtrx",translate(1,0,0));
			b.begin("bgng").o("dspg").end().o("mtrx",scaling(2,1,1))
				.begin("cntr").o("attr").o("camb",0.5f).o("kdif",1f,0.1f,0.1f).o("kspc",1f,1f,1f).o("cspc",20f).o("mpng",0x12345678).end()
				.begin("bgng").o("dspg").end().o("mtrx",translate(0,0.5f,0))
				.begin("bgng").o("dspg").end().o("mtrx",scaling(1,0.5f,1));
			mesh(b,boxPoints(UNIT_LO,UNIT_HI),boxFaces(),false,true,null);
			b.o("endg").o("endg").o("endg");
			l.add(new Model("ship.3dmf",b.done(),"vwhn mtrx dspg",new float[]{-1,0,-1,3,1,1},"r"));}
		// Apple's Red Car: ordered display groups, each a transform and a Mesh (only the apex has a vertex attribute set)
		{Bin b=new Bin(false);
			float[] pyr={-1,0,-1, 1,0,-1, 1,0,1, -1,0,1, 0,1.5f,0};int[][] faces={{0,1,2,3},{0,4,1},{1,4,2},{2,4,3},{3,4,0}};
			for(int i=0;i<3;i++){b.begin("bgng").o("ordg").end().o("mtrx",translate(3*i-3,0,0));
				int nv=5;b.begin("cntr").begin("mesh").w(nv).f(pyr).w(faces.length,0);for(int[] f:faces)b.w(f.length).w(f);b.end();
				b.begin("cntr").o("vasl",nv,0,1,4).begin("cntr").o("attr").o("nrml",0f,1f,0f).end().end();
				b.begin("cntr").o("attr").o("kdif",0.1f,0.9f,0.2f).o("kspc",1f,1f,1f).o("cspc",8f).end().end();
				b.o("endg");}
			l.add(new Model("car.3dmf",b.done(),"ordg ordg ordg",new float[]{-4,0,-1,4,1.5f,1},"g"));}
		// Apple's Teapot: a transform with a set of custom elements, three Meshes (all vertex sets, by an Exclude list; the
		// boxes' faces flat by corners), then styles, an illumination shader and view hints with the renderer's vendor
		{Bin b=new Bin(false);
			b.begin("cntr").o("mtrx",translate(0,0,1)).begin("cntr").o("set ").o("enzo",1,2).end().end();
			Object[] blue={"camb",0.4f,"kdif",new float[]{0.2f,0.3f,1},"kspc",new float[]{1,1,1},"cspc",10f};
			mesh(b,boxPoints(UNIT_LO,UNIT_HI),boxFaces(),true,true,ALL_CORNERS,blue);
			mesh(b,boxPoints(new float[]{2,-1,-0.5f},new float[]{3,0,0.5f}),boxFaces(),true,true,ALL_CORNERS,blue);
			mesh(b,boxPoints(new float[]{-1,1,-0.5f},new float[]{0,1.5f,0.5f}),boxFaces(),false,false,ALL_CORNERS,blue);
			b.o("intp",1).o("bckf",0).o("fist",0).o("ofdr",0).o("sbdv",0,8f,8f).o("lmil");
			viewHints(b,true);
			l.add(new Model("teapot.3dmf",b.done(),"mtrx mesh mesh mesh intp bckf fist ofdr sbdv lmil vwhn",new float[]{-1,-1,0,3,1.5f,2},"b"));}
		// Regenschirm: Meshes with corner attribute sets (a face's own normal at a vertex); a pentagon with a square hole
		// (a second contour, which the face count leaves out) and a box behind it, seen through the hole
		{Bin b=new Bin(false);
			float[] v={-2,-2,0, 2,-2,0, 2,-0.6f,0, 0,0.2f,0, -2,-0.6f,0, -0.8f,-1.2f,0, 0.8f,-1.2f,0, 0.8f,-0.2f,0, -0.8f,-0.2f,0};
			Object[] yellow={"camb",0.3f,"kdif",new float[]{1,0.9f,0.1f},"kspc",new float[]{1,1,1},"cspc",6f};
			mesh(b,v,new int[][]{{0,1,2,3,4},{HOLE,8,7,6,5}},false,false,new int[][]{{0,0},{2,0},{3,0}},yellow);
			mesh(b,boxPoints(new float[]{-0.5f,-0.5f,-2},new float[]{0.5f,1.5f,-1}),boxFaces(),false,false,new int[][]{{7,5},{6,5},{6,3}},yellow);
			l.add(new Model("umbrella.3dmf",b.done(),"mesh mesh",new float[]{-2,-2,-2,2,1.5f,0},"rg"));}
		// Candellabra: a text file of 3DMF 0.5, an ordered group with a matrix, an attribute set of a kind no one knows (kept
		// as unknown text) and a Mesh with its own attribute set
		{StringBuilder s=new StringBuilder("3DMetafile ( 0 5 Normal toc> )\r# a comment\rBeginGroup (\r\tOrderedDisplayGroup ( )\r)\rMatrix (\r\t1 0 0 0\r\t0 1 0 0\r\t0 0 1 0\r\t0 1 0 1\r)\r");
			s.append("Container (\r\tGeometryAttributeSet ( )\r\tAmbientCoefficient ( 0.1 )\r\tDiffuseColor ( 0.38147 0.305176 0.762939 # r g b\r\t)\r\tTransparencyColor ( 1 1 1 )\r)\r");
			float[] p=boxPoints(UNIT_LO,UNIT_HI);s.append("Container (\r\tMesh (\r\t\t8 # nVertices\r");
			for(int i=0;i<8;i++)s.append("\t\t").append(nums(p[3*i],p[3*i+1],p[3*i+2])).append('\r');
			s.append("\t\t6 0 # nFaces nContours\r");for(int[] f:BOX_FACES)s.append("\t\t4 ").append(ints(f)).append('\r');
			s.append("\t)\r\tContainer (\r\t\tAttributeSet ( )\r\t\tDiffuseColor ( 1 0 1 )\r\t)\r)\rEndGroup ( )\r");
			l.add(new Model("candelabra.3dmf",s.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),"ordg",new float[]{-1,0,-1,1,2,1},"rb"));}
		// Bugdom's lawn: display groups with a state, TriMeshes with attribute arrays (triangle normals, vertex normals, UVs;
		// 2-byte indices for 289 points), a textured attribute set and a coloured one shared through references
		{Bin b=new Bin(false);
			b.begin("bgng").o("dspg").end().o("dgst",4);
			int[] gt=gridTriangles(16);float[] gp=gridPoints(16,4,0);int np=gp.length/3;
			triMesh(b,gt,gp,new Object[][]{{3,0,repeat(gt.length/3,0,1,0)},{3,2,repeat(np,0,1,0)},{2,2,uvs(np)}},()->{b.label(1,"attr").begin("cntr").o("attr");textureShader(b,0x03e0);b.end();});
			b.begin("bgng").o("dspg").end().o("dgst",4);
			float[] b1=boxPoints(new float[]{-1,0,-1},new float[]{1,2,1}),b2=boxPoints(new float[]{2,0,2},new float[]{3,1,3}),b3=boxPoints(new float[]{-3,0,2},new float[]{-2,1,3});
			triMesh(b,boxTriangles(),b1,new Object[][]{{3,0,repeat(12,0,1,0)},{3,2,cornerNormals(b1)},{2,2,uvs(8)}},()->b.ref(1));
			triMesh(b,boxTriangles(),b2,new Object[][]{{3,2,cornerNormals(b2)}},()->b.label(2,"attr").begin("cntr").o("attr").o("kdif",0.2f,1f,0.2f).end());
			triMesh(b,boxTriangles(),b3,new Object[][]{{3,2,cornerNormals(b3)}},()->b.ref(2));
			b.o("endg").o("endg");
			l.add(new Model("lawn.3dmf",b.done(),"dspg",new float[]{-4,0,-4,4,2,4},"g"));}
		// a Nanosaur skeleton's model file, little-endian: TriMeshes at the top, one coloured (1-byte indices, 18 of them),
		// one with a pixmap texture
		{Bin b=new Bin(true);
			float[] pyr={-1,0,-1, 1,0,-1, 1,0,1, -1,0,1, 0,1.5f,0};int[] pt={0,1,2, 0,2,3, 0,4,1, 1,4,2, 2,4,3, 3,4,0};
			triMesh(b,pt,pyr,new Object[][]{{3,2,cornerNormals(pyr)}},()->b.begin("cntr").o("attr").o("kdif",1f,0.5f,0f).end());
			float[] bx=boxPoints(new float[]{1.5f,0,-0.5f},new float[]{2.5f,1,0.5f});
			byte[] img=new byte[16];for(int i=0;i<4;i++){img[4*i+1]=(byte)0xff;img[4*i+2]=(byte)0x80;}
			triMesh(b,boxTriangles(),bx,new Object[][]{{3,2,cornerNormals(bx)},{2,2,uvs(8)}},()->{b.begin("cntr").o("attr");b.begin("cntr").o("txsu").o("txpm",2,2,8,32,0,0,0,img).end();b.end();});
			l.add(new Model("skeleton.3df",b.done(),"tmsh tmsh",new float[]{-1,0,-1,2.5f,1.5f,1},"rg"));}
		// a Bugdom skeleton in text 3DMF 1.6: labels, TriMeshes with attribute arrays, a mipmap texture in hex, a reference
		// through the table of contents
		{StringBuilder s=new StringBuilder("3DMetafile ( 1 6 Normal tableofcontents0> )\r");
			float[][] boxes={boxPoints(UNIT_LO,UNIT_HI),boxPoints(new float[]{2,-1,-1},new float[]{3,0,0})};
			for(int k=0;k<2;k++){float[] p=boxes[k];
				s.append("trimesh").append(2*k+1).append(":\rContainer (\r\tTriMesh (\r\t\t12 0 0 0 8 2 # numTriangles numTriangleAttributeTypes numEdges numEdgeAttributeTypes numPoints numVertexAttributeTypes\r");
				int[] t=boxTriangles();for(int i=0;i<12;i++)s.append("\t\t").append(t[3*i]).append(' ').append(t[3*i+1]).append(' ').append(t[3*i+2]).append('\r');
				for(int i=0;i<8;i++)s.append("\t\t").append(nums(p[3*i],p[3*i+1],p[3*i+2])).append('\r');
				s.append("\t\t").append(nums(bounds(p))).append(" False\r\t)\r");
				float[] nr=cornerNormals(p),u=uvs(8);
				s.append("\tAttributeArray (\r\t\t3 0 2 0 0\r");for(int i=0;i<8;i++)s.append("\t\t").append(nums(nr[3*i],nr[3*i+1],nr[3*i+2])).append('\r');s.append("\t)\r");
				s.append("\tAttributeArray (\r\t\t2 0 2 1 0\r");for(int i=0;i<8;i++)s.append("\t\t").append(nums(u[2*i],u[2*i+1])).append('\r');s.append("\t)\r");
				if(k==0)s.append("\tattributeset2:\r\tContainer (\r\t\tAttributeSet ( )\r\t\ttextureshader3:\r\t\tContainer (\r\t\t\tTextureShader ( )\r\t\t\tmipmaptexture4:\r\t\t\tMipmapTexture (\r\t\t\t\tFalse RGB16 BigEndian BigEndian 4 4 8 0\r\t\t\t\t0x7C007C007C007C007C007C007C007C00\r\t\t\t\t0x7C007C007C007C007C007C007C007C00\r\t\t\t)\r\t\t)\r\t)\r");
				else s.append("\tReference ( 1 )\r");
				s.append(")\r");}
			s.append("tableofcontents0:\rTableOfContents (\r\ttableofcontents1> # next TOC\r\t2 # reference seed\r\t-1 # typeSeed\r\t1 # tocEntryType\r\t16 # tocEntrySize\r\t1 # nEntries\r\t1 attributeset2>\r\tAttributeSet\r)\r");
			l.add(new Model("doodlebug.3dmf",s.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1),"tmsh tmsh",new float[]{-1,-1,-1,3,1,1},"r"));}
		return l;
	}
	static String nums(float... v){StringBuilder s=new StringBuilder();for(float x:v){if(s.length()>0)s.append(' ');s.append(x==(int)x?Integer.toString((int)x):Float.toString(x));}return s.toString();}
	static String ints(int... v){StringBuilder s=new StringBuilder();for(int x:v){if(s.length()>0)s.append(' ');s.append(x);}return s.toString();}

	/**
	 * Q3Metafile's writer: two Points sharing an attribute set (a reference through a table of contents, whose location
	 * goes in the header's tocLocation), and the umbrella's Meshes (a face with a hole: nFaces leaves contours out) read
	 * and written again; what is written must read back the same here and in Apple's reader.
	 */
	static void writeBack(List<Model> list) throws Exception {
		Q3.AttrSet set=new Q3.AttrSet();set.put(Q3.ATTR_DIFFUSE,new float[]{1,0,0});
		Q3Metafile.Writer w=new Q3Metafile.Writer(false);
		for(int i=0;i<2;i++){Q3.Point p=new Q3.Point();p.x=i;p.attrs=set;w.write(p);}
		byte[] pts=w.finish();
		java.nio.ByteBuffer hb=java.nio.ByteBuffer.wrap(pts);long tocAt=hb.getLong(16);
		if(tocAt<24||tocAt+4>pts.length||hb.getInt((int)tocAt)!=Q3.fc("toc "))fail("write: header tocLocation "+tocAt+" is not the table of contents");
		if(hb.getInt(24)!=Q3.fc("cntr"))fail("write: first object type "+Integer.toHexString(hb.getInt(24))+", want cntr (a Point and its attribute set)");
		writeBackCheck("points",pts,"pnt pnt",o->{Q3.AttrSet a=((Q3.Point)o).attrs;float[] d=a==null?null:(float[])a.map.get(Q3.ATTR_DIFFUSE);return d!=null&&d[0]==1&&d[1]==0;});
		for(Model md:list){if(!md.name.equals("umbrella.3dmf"))continue;
			Q3Metafile.Reader r=Q3Metafile.read(md.data,null);w=new Q3Metafile.Writer(false);int contours=0;
			for(Q3.Obj o;(o=r.readNext())!=null;){if(o instanceof Q3.Mesh)for(Q3.Mesh.MFace f:((Q3.Mesh)o).faces)contours+=f.contours.size();w.write(o);Q3.release(o);}
			r.close();
			if(contours!=8)fail("write: umbrella read with "+contours+" contours, want 8 (1+1 and 6)");
			byte[] ub=w.finish();java.nio.ByteBuffer bb=java.nio.ByteBuffer.wrap(ub);
			for(int at=24;at+12<=ub.length;at+=4)if(bb.getInt(at)==Q3.fc("mesh")){int nv=bb.getInt(at+8),nf=bb.getInt(at+12+12*nv),nc=bb.getInt(at+16+12*nv);
				if(nf!=1||nc!=1)fail("write: the pentagon Mesh says "+nf+" faces, "+nc+" contours; want 1, 1 (nFaces leaves contours out)");break;}
			writeBackCheck("umbrella",ub,"mesh mesh",o->{int n=0;for(Q3.Mesh.MFace f:((Q3.Mesh)o).faces)n+=f.contours.size();return n==2||n==6;});}
	}
	static void writeBackCheck(String what,byte[] b,String want,java.util.function.Predicate<Q3.Obj> ok) throws Exception {
		Q3Metafile.Reader r=Q3Metafile.read(b,null);StringBuilder t=new StringBuilder();
		for(Q3.Obj o;(o=r.readNext())!=null;){t.append(t.length()>0?" ":"").append(Q3.fcName(o.leaf()).trim());if(!ok.test(o))fail("write "+what+": "+Q3.fcName(o.leaf())+" read back wrong");Q3.release(o);}
		r.close();
		int[] n={0};StringBuilder ta=new StringBuilder();if(real!=null)readModel(real,b,n,ta);
		System.out.println("write "+what+": "+b.length+" bytes, read back "+t+(real==null?"":", Apple's reader "+ta));
		if(!t.toString().equals(want))fail("write "+what+": read back "+t+", want "+want);
		if(real!=null&&!ta.toString().equals(want))fail("write "+what+": Apple's reader read "+ta+", want "+want);
	}

	static void models() throws Exception {
		File out=System.getProperty("hzqd3d.out")==null?null:new File(System.getProperty("hzqd3d.out"));if(out!=null)out.mkdirs();
		List<Model> list=new ArrayList<Model>();
		// -Dhzqd3d.models=FILE,FILE...: other models (absolute paths), read and drawn, compared with Apple's when it is loaded
		String other=System.getProperty("hzqd3d.models");
		if(other!=null){for(String fn:other.split(",")){File file=new File(fn);if(!file.isAbsolute())throw new AssertionError("-Dhzqd3d.models takes absolute paths: "+fn);
			if(!file.isFile()){System.out.println("model "+fn+": missing");continue;}list.add(new Model(file.getName(),java.nio.file.Files.readAllBytes(file.toPath()),null,null,null));}}
		else{list=synthModels();writeBack(list);}
		int bg=render(ours,new Named("empty","a",(lib,v)->{}))[0];
		for(Model md:list){
			byte[] b=md.data;String fn=md.name;
			int[] n1={0},n2={0};StringBuilder t1=new StringBuilder(),t2=new StringBuilder();
			long t0=System.nanoTime();
			int g1=readModel(ours,b,n1,t1);
			long t1n=System.nanoTime();
			int g2=real==null?0:readModel(real,b,n2,t2);
			// frame the model by our bounding box
			int view=call(ours,"Q3View_New");int bb=h.alloc(28);
			call(ours,"Q3View_StartBoundingBox",view,0);call(ours,"Q3DisplayGroup_Submit",g1,view);call(ours,"Q3View_EndBoundingBox",view,bb);call(ours,"Q3Object_Dispose",view);
			float[] box=rf(bb,6);float cx=(box[0]+box[3])/2,cy=(box[1]+box[4])/2,cz=(box[2]+box[5])/2;
			float rad=(float)Math.sqrt((box[3]-box[0])*(box[3]-box[0])+(box[4]-box[1])*(box[4]-box[1])+(box[5]-box[2])*(box[5]-box[2]))/2;
			float dist=rad*2.6f+0.001f;
			final int[] groups={g1,g2};
			Named sc=new Named(fn,"ad",(lib,v)->{call(lib,"Q3InterpolationStyle_Submit",1,v);call(lib,"Q3DisplayGroup_Submit",groups[lib==ours?0:1],v);});
			sc.eye=new float[]{cx+dist*0.35f,cy+dist*0.4f,cz+dist*0.85f,cx,cy,cz,rad*0.05f,dist*4};
			int[] a=render(ours,sc);int[] c=real==null?null:render(real,sc);
			if(out!=null)savePng(new File(out,"model-"+fn+".png"),a,c);
			String cmp="";
			if(c!=null){int diff=0;for(int i=0;i<W*H;i++){int d=0;for(int sh=0;sh<24;sh+=8)d=Math.max(d,Math.abs(((a[i]>>>sh)&255)-((c[i]>>>sh)&255)));if(d>24)diff++;}
				cmp=String.format(", %d pixels differ",diff);if(diff>W*H/15)fail("model "+fn+": "+diff+" pixels differ");}
			// the picture: how much of it the model covers, and its mean colour
			int covered=0;long[] sum=new long[3];for(int p:a)if(p!=bg){covered++;for(int k=0;k<3;k++)sum[k]+=(p>>>(16-8*k))&255;}
			int[] mean=new int[3];for(int k=0;k<3;k++)mean[k]=covered==0?0:(int)(sum[k]/covered);
			System.out.printf("model %-16s %4d objects%s %s, box %s, %d pixels drawn, mean colour %s, read in %d ms%s%n",fn,n1[0],real==null?"":" (Apple "+n2[0]+")",t1,java.util.Arrays.toString(box),covered,java.util.Arrays.toString(mean),(t1n-t0)/1000000,cmp);
			if(real!=null&&n1[0]!=n2[0])fail("model "+fn+": "+n1[0]+" objects, Apple's reader "+n2[0]);
			if(real!=null&&!t1.toString().equals(t2.toString()))fail("model "+fn+": objects "+t1+", Apple's reader "+t2);
			if(md.types==null)continue;
			if(!md.types.equals(t1.toString()))fail("model "+fn+": objects "+t1+", want "+md.types);
			for(int k=0;k<6;k++)if(!close(box[k],md.box[k],1e-3f)){fail("model "+fn+": bounding box "+java.util.Arrays.toString(box)+", want "+java.util.Arrays.toString(md.box));break;}
			if(covered<W*H/20)fail("model "+fn+": only "+covered+" pixels drawn");
			boolean leads=true;for(int k=0;k<3;k++)for(int j=0;j<3;j++)if(md.colour.indexOf("rgb".charAt(k))>=0&&md.colour.indexOf("rgb".charAt(j))<0&&mean[k]<mean[j]+16)leads=false;
			if(!leads)fail("model "+fn+": mean colour "+java.util.Arrays.toString(mean)+", want "+md.colour+" leading");
		}
	}


	// ================================================================== cameras

	static void cameras() throws Exception {
		int differ=0;
		for(int trial=0;trial<24;trial++){
			int kind=trial%3;
			float[] d={rnd(),rnd(),rnd()+6, rnd()*0.3f,rnd()*0.3f,rnd()*0.3f, 0,1,0, 0.5f+random.nextFloat(),50+random.nextFloat()*100};
			float[] vp=trial%4==0?new float[]{-0.5f,0.8f,1.2f,1.1f}:new float[]{-1,1,2,2};
			float[] extra=kind==0?new float[]{0.4f+random.nextFloat(),0.5f+random.nextFloat()*1.5f}:kind==1?new float[]{-2-random.nextFloat(),1.5f,2,-1.2f}:new float[]{3+random.nextFloat(),1.2f,0.9f,rnd()*0.2f,rnd()*0.2f};
			String ctor=kind==0?"Q3ViewAngleAspectCamera_New":kind==1?"Q3OrthographicCamera_New":"Q3ViewPlaneCamera_New";
			float[] all=new float[15+extra.length];System.arraycopy(d,0,all,0,11);System.arraycopy(vp,0,all,11,4);System.arraycopy(extra,0,all,15,extra.length);
			for(String fn:new String[]{"Q3Camera_GetWorldToView","Q3Camera_GetViewToFrustum","Q3Camera_GetWorldToFrustum"}){
				float[][] r=new float[2][];
				for(int li=0;li<2;li++){Lib lib=li==0?ours:real;if(lib==null)continue;int c=call(lib,ctor,fl(all));int o=h.alloc(64);call(lib,fn,c,o);r[li]=rf(o,16);call(lib,"Q3Object_Dispose",c);}
				if(real==null)continue;
				boolean same=true;for(int i=0;i<16;i++)if(!close(r[0][i],r[1][i],1e-4f))same=false;
				if(!same){differ++;if(differ<=12)System.out.println("camera "+ctor+" "+fn+" "+java.util.Arrays.toString(all)+"\n  ours   "+java.util.Arrays.toString(r[0])+"\n  Apple's "+java.util.Arrays.toString(r[1]));}
			}
		}
		System.out.println("cameras: "+differ+" matrices differ");
		if(differ>0)fail("cameras: "+differ+" matrices differ");
		// transform arrays with strides
		for(String fn:new String[]{"Q3Point3D_To3DTransformArray","Q3Point3D_To4DTransformArray"}){
			float[][] r=new float[2][];float[] pts=rnds(12);float[] mat=rnds(16);
			for(int li=0;li<2;li++){Lib lib=li==0?ours:real;if(lib==null)continue;int in=fl(pts),o=h.alloc(128);call(lib,fn,in,fl(mat),o,3,16,24);r[li]=rf(o,18);}
			if(real!=null&&!java.util.Arrays.equals(r[0],r[1])){boolean same=true;for(int i=0;i<18;i++)if(!close(r[0][i],r[1][i],1e-4f))same=false;
				if(!same){System.out.println(fn+" ours "+java.util.Arrays.toString(r[0])+"\n Apple's "+java.util.Arrays.toString(r[1]));fail(fn);}}
		}
	}

	// ================================================================== the Viewer

	static final int VW=Integer.getInteger("hzqd3d.vw",240),VH=Integer.getInteger("hzqd3d.vh",200);
	/** Viewer calls: the native QD3DViewerLib next to Apple's (the Viewer 1.6 file bound to Apple's QuickDraw 3D), in GWorlds. */
	static void viewer(Lib vlib,String model,StringBuilder facts,int[] pixels) throws Exception {
		int gwp=h.alloc(4),rect=h.alloc(8);m.writeWord(rect,0);m.writeWord(rect+2,0);m.writeWord(rect+4,VH);m.writeWord(rect+6,VW);
		h.eq("NewGWorld",0,h.call("NewGWorld",gwp,32,rect,0,0,0));int gw=m.readLong(gwp);
		int savePort=h.alloc(4),saveDev=h.alloc(4);h.call("GetGWorld",savePort,saveDev);h.call("SetGWorld",gw,0);
		h.call("EraseRect",rect);
		int v=call(vlib,"Q3ViewerNew",gw,rect,Integer.parseInt(System.getProperty("hzqd3d.viewerflags","-2147483648")));
		int o=h.alloc(64);
		facts.append("flags ").append(Integer.toHexString(h.rt.cpu.call(vlib.tv("Q3ViewerGetFlags"),new int[]{v},null))).append('\n');
		call(vlib,"Q3ViewerGetBackgroundColor",v,o);facts.append("background ").append(java.util.Arrays.toString(rf(o,4))).append('\n');
		call(vlib,"Q3ViewerGetMinimumDimension",v,o,o+4);facts.append("minimum ").append(m.readLong(o)).append('x').append(m.readLong(o+4)).append('\n');
		for(int b=32;b<=1024;b<<=1){int e=call(vlib,"Q3ViewerGetButtonRect",v,b,o);facts.append("button ").append(b).append(e==0?String.format(" %d,%d,%d,%d",(short)m.readWord(o+2),(short)m.readWord(o),(short)m.readWord(o+6),(short)m.readWord(o+4)):" err "+e).append('\n');}
		if(Boolean.getBoolean("hzqd3d.addlight")){Lib q0=vlib==viewerOurs?ours:real;int vw=call(vlib,"Q3ViewerGetView",v);int lgp0=h.alloc(4);call(q0,"Q3View_GetLightGroup",vw,lgp0);
			int l=call(q0,"Q3PointLight_New",blk(1,0.5f,1f,0f,0f,0,0,1f,2f,3f));call(q0,"Q3Group_AddObject",m.readLong(lgp0),l);call(q0,"Q3Object_Dispose",l);}
		if(model!=null){byte[] data=java.nio.file.Files.readAllBytes(new File(model).toPath());int buf=h.alloc(data.length);m.load(buf,data);
			if(Boolean.getBoolean("hzqd3d.usegroup")){int g=readModel(vlib==viewerOurs?ours:real,data,new int[1]);facts.append("usegroup ").append(call(vlib,"Q3ViewerUseGroup",v,g)).append('\n');}
			else facts.append("usedata ").append(call(vlib,"Q3ViewerUseData",v,buf,data.length)).append('\n');}
		facts.append("state ").append(call(vlib,"Q3ViewerGetState",v)).append('\n');
		int view=call(vlib,"Q3ViewerGetView",v);
		Lib q=vlib==viewerOurs?ours:real;
		int cam=h.alloc(4);call(q,"Q3View_GetCamera",view,cam);int c=m.readLong(cam);
		if(c!=0){call(q,"Q3Camera_GetData",c,o);facts.append("camera type ").append(Integer.toHexString(call(q,"Q3Camera_GetType",c))).append(' ').append(java.util.Arrays.toString(rf(o,15))).append('\n');
			int f=h.alloc(8);call(q,"Q3ViewAngleAspectCamera_GetFOV",c,f);call(q,"Q3ViewAngleAspectCamera_GetAspectRatio",c,f+4);facts.append("fov/aspect ").append(java.util.Arrays.toString(rf(f,2))).append('\n');}
		int lgp=h.alloc(4);call(q,"Q3View_GetLightGroup",view,lgp);int lg=m.readLong(lgp);
		if(lg!=0){int pos=h.alloc(4);call(q,"Q3Group_GetFirstPosition",lg,pos);
			while(m.readLong(pos)!=0){int lo=h.alloc(4);call(q,"Q3Group_GetPositionObject",lg,m.readLong(pos),lo);int l=m.readLong(lo);
				int t=call(q,"Q3Light_GetType",l);call(q,"Q3Light_GetData",l,o);facts.append("light ").append(fcs(t)).append(' ').append(java.util.Arrays.toString(new float[]{m.readLong(o),Float.intBitsToFloat(m.readLong(o+4)),Float.intBitsToFloat(m.readLong(o+8)),Float.intBitsToFloat(m.readLong(o+12)),Float.intBitsToFloat(m.readLong(o+16))}));
				if(t==Q3.fc("drct")){call(q,"Q3DirectionalLight_GetDirection",l,o);facts.append(" dir ").append(java.util.Arrays.toString(rf(o,3)));}
				if(t==Q3.fc("pnt ")){call(q,"Q3PointLight_GetLocation",l,o);facts.append(" at ").append(java.util.Arrays.toString(rf(o,3)));}
				facts.append('\n');call(q,"Q3Group_GetNextPosition",lg,pos);}}
		int dcp=h.alloc(4);call(q,"Q3View_GetDrawContext",view,dcp);int dc=m.readLong(dcp);
		if(dc!=0){facts.append("draw context ").append(fcs(call(q,"Q3DrawContext_GetType",dc)));int pane=h.alloc(16);
			if(call(q,"Q3DrawContext_GetPane",dc,pane)!=0)facts.append(" pane ").append(java.util.Arrays.toString(rf(pane,4)));
			int ps=h.alloc(4);call(q,"Q3DrawContext_GetPaneState",dc,ps);facts.append(" paneState ").append(m.readLong(ps));
			call(q,"Q3DrawContext_GetClearImageColor",dc,pane);facts.append(" clear ").append(java.util.Arrays.toString(rf(pane,4)));
			call(q,"Q3DrawContext_GetDoubleBufferState",dc,ps);facts.append(" double ").append(m.readLong(ps));
			if(call(q,"Q3MacDrawContext_GetWindow",dc,ps)!=0)facts.append(" window ").append(Integer.toHexString(m.readLong(ps)));
			if(call(q,"Q3MacDrawContext_GetGrafPort",dc,ps)!=0)facts.append(" port ").append(m.readLong(ps)==gw?"gw":Integer.toHexString(m.readLong(ps)));
			facts.append('\n');}
		int gp=h.alloc(4);if(call(vlib,"Q3ViewerGetGroup",v)!=0){int g=h.rt.cpu.call(vlib.tv("Q3ViewerGetGroup"),new int[]{v},null);
			for(int exact=0;exact<2;exact++){int bv=call(q,"Q3View_New");int bb=h.alloc(32);
				call(q,"Q3View_StartBoundingBox",bv,exact);do{call(q,"Q3DisplayGroup_Submit",g,bv);}while(call(q,"Q3View_EndBoundingBox",bv,bb)==1);facts.append("bbox"+exact+" ").append(java.util.Arrays.toString(rf(bb,6)));
				call(q,"Q3View_StartBoundingSphere",bv,exact);do{call(q,"Q3DisplayGroup_Submit",g,bv);}while(call(q,"Q3View_EndBoundingSphere",bv,bb)==1);facts.append(" sphere ").append(java.util.Arrays.toString(rf(bb,4))).append('\n');
				call(q,"Q3Object_Dispose",bv);}}
		int cc=h.alloc(4);call(vlib,"Q3ViewerGetCameraCount",v,cc);facts.append("cameras ").append(m.readLong(cc)).append('\n');
		for(int cv:java.util.Arrays.stream(System.getProperty("hzqd3d.views","0,1,2,3,4,5,6,7").split(",")).filter(x->!x.isEmpty()).mapToInt(Integer::parseInt).toArray()){int e=call(vlib,"Q3ViewerSetCameraByView",v,cv);call(q,"Q3View_GetCamera",view,cam);c=m.readLong(cam);
			if(c!=0){call(q,"Q3Camera_GetData",c,o);int f=h.alloc(4);call(q,"Q3ViewAngleAspectCamera_GetFOV",c,f);facts.append("view "+cv+" "+e+" ").append(java.util.Arrays.toString(rf(o,11))).append(" fov ").append(rf(f,1)[0]).append('\n');}}
		int pb=h.alloc(8);call(vlib,"Q3ViewerGetPhongShading",v,pb);call(vlib,"Q3ViewerGetRemoveBackfaces",v,pb+4);facts.append("phong ").append(m.readLong(pb)).append(" backfaces ").append(m.readLong(pb+4)).append('\n');
		String phong=System.getProperty("hzqd3d.phong");if(phong!=null)call(vlib,"Q3ViewerSetPhongShading",v,Integer.parseInt(phong));
		String bfr=System.getProperty("hzqd3d.removebackfaces");if(bfr!=null)call(vlib,"Q3ViewerSetRemoveBackfaces",v,Integer.parseInt(bfr));
		int rt=h.alloc(4);call(vlib,"Q3ViewerGetRendererType",v,rt);facts.append("renderer ").append(fcs(m.readLong(rt))).append('\n');
		int pbuf=0,pdc=0;
		if(!"false".equals(System.getProperty("hzqd3d.pixmapviewer"))){pbuf=h.alloc(VW*VH*4);
			pdc=call(q,"Q3PixmapDrawContext_New",blk(1, 1f,0.2f,0.3f,0.4f, 0f,0f,0f,0f, 0, 0,0,0,0,0, 0, 0,  pbuf,VW,VH,VW*4,32,1,0,0));
			call(q,"Q3View_SetDrawContext",view,pdc);}
		facts.append("draw ").append(call(vlib,"Q3ViewerDraw",v)).append('\n');
		call(q,"Q3View_GetCamera",view,cam);c=m.readLong(cam);
		if(c!=0){call(q,"Q3Camera_GetData",c,o);int f=h.alloc(4);call(q,"Q3ViewAngleAspectCamera_GetFOV",c,f);facts.append("after draw ").append(java.util.Arrays.toString(rf(o,11))).append(" fov ").append(rf(f,1)[0]).append('\n');}
		int pm=h.call("GetGWorldPixMap",gw);h.call("LockPixels",pm);int base=h.call("GetPixBaseAddr",pm);int rb=m.readWord(m.readLong(pm)+4)&0x3fff;
		for(int y=0;y<VH;y++)for(int x=0;x<VW;x++)pixels[y*VW+x]=m.readLong(base+y*rb+4*x)|0xff000000;
		if(pbuf!=0){call(q,"Q3View_Sync",view);for(int i=0;i<VW*VH;i++)pixels[i]=m.readLong(pbuf+4*i)|0xff000000;
			int x0=VW,x1=-1,y0=VH,y1=-1;for(int y=0;y<VH;y++)for(int x=0;x<VW;x++)if((pixels[y*VW+x]&0xffffff)!=(pixels[0]&0xffffff)){x0=Math.min(x0,x);x1=Math.max(x1,x);y0=Math.min(y0,y);y1=Math.max(y1,y);}
			facts.append("drawn ").append(x0).append(',').append(y0).append(',').append(x1+1).append(',').append(y1+1).append('\n');}
		call(vlib,"Q3ViewerDispose",v);
		h.call("SetGWorld",m.readLong(savePort),m.readLong(saveDev));h.call("DisposeGWorld",gw);
	}
	static Lib viewerOurs,viewerReal;
	/** The facts that must agree with Apple's Viewer (numbers within 1%), and the pixels drawn. */
	static void compareViewer(String model,String ours,String apple){
		String[] a=ours.split("\n"),b=apple.split("\n");
		java.util.Map<String,String> theirs=new java.util.HashMap<String,String>();for(String l:b)theirs.putIfAbsent(key(l),l);
		for(String l:a){
			String k=key(l);if(!k.matches("flags|background|minimum|button \\d+|usedata|usegroup|state|camera type|fov/aspect|cameras|phong|after draw|light \\d+|differ"))continue;
			String t=theirs.get(k);
			if(k.equals("differ")){if(Integer.parseInt(l.substring(7))>VW*VH/50)fail("viewer "+model+": "+l.substring(7)+" pixels differ");continue;}
			if(t==null||!similar(l,t))fail("viewer "+model+": "+l+" / Apple's "+t);
		}
	}
	/** The Viewer's camera and lights: from a file's view hints, or its own (with an aspect of 1 before a model is in). */
	static final String HINT_CAMERA="camera type 76616e61 [1.0, 3.0, 14.0, 1.0, 0.5, 0.0, 0.0, 1.0, 0.0, 0.5, 60.0, -1.0, 1.0, 2.0, 2.0]",
		HINT_LIGHTS="light ambn [1.0, 0.35, 1.0, 1.0, 1.0] | light drct [1.0, 0.9, 1.0, 1.0, 1.0] dir [0.5, -0.5, -0.7]",
		VIEWER_CAMERA="camera type 76616e61 [0.0, 0.0, 200.0, 0.0, 0.0, 0.0, 0.0, 1.0, 0.0, 10.0, 1500.0, -1.0, 1.0, 2.0, 2.0]",
		VIEWER_LIGHTS="light drct [1.0, 0.9, 1.0, 1.0, 1.0] dir [-0.60822874, -0.22808579, -0.7602859] | light drct [1.0, 0.8, 1.0, 1.0, 1.0] dir [0.0, -0.624695, 0.78086877]"
			+" | light drct [1.0, 0.3, 1.0, 1.0, 1.0] dir [0.6666667, -0.33333334, -0.6666667] | light ambn [1.0, 0.3, 0.5, 0.5, 0.5]";
	/**
	 * What Apple's Viewer 1.6 gives for the test's models (the same facts, checked with -Dhzqd3d.real): no model, or the
	 * model read, its bounding box, the file's camera and lights when it has view hints (the Viewer's own otherwise), and a
	 * picture of a good size.
	 */
	static void checkViewer(Model md,String facts){
		for(String p:new String[]{"hzqd3d.viewerflags","hzqd3d.addlight","hzqd3d.usegroup","hzqd3d.views"})if(System.getProperty(p)!=null)return;
		java.util.Map<String,String> got=new java.util.HashMap<String,String>();
		for(String l:facts.split("\n")){String k=key(l);if(k.equals("bbox0"))l=l.substring(0,l.indexOf(" sphere"));if(k.equals("light")&&got.containsKey(k))l=got.get(k)+" | "+l;got.put(k,l);}
		boolean hints=md!=null&&md.types.contains("vwhn");
		List<String> want=new ArrayList<String>(java.util.Arrays.asList("draw 0",hints?HINT_CAMERA:VIEWER_CAMERA,hints?HINT_LIGHTS:VIEWER_LIGHTS,"cameras "+(hints?1:0)));
		if(md==null)want.add("state 0");else{want.add("state 1");want.add("usedata 0");want.add("bbox0 "+java.util.Arrays.toString(md.box));}
		for(String w:want){String g=got.get(key(w));if(g==null||!similar(g,w))fail("viewer "+(md==null?"without a model":md.name)+": "+g+", want "+w);}
		String d=got.get("drawn");if(d==null)return;
		String[] r=d.substring(6).split(",");int dw=Integer.parseInt(r[2])-Integer.parseInt(r[0]),dh=Integer.parseInt(r[3])-Integer.parseInt(r[1]);
		if(md==null?dw>0&&dh>0:dw<VW/3||dh<VH/8)fail("viewer "+(md==null?"without a model":md.name)+": "+d);
	}
	static String key(String l){
		if(l.startsWith("button "))return l.substring(0,l.indexOf(' ',7));
		for(String k:new String[]{"camera type","fov/aspect","after draw","draw context"})if(l.startsWith(k))return k;
		int sp=l.indexOf(' ');return sp<0?l:l.substring(0,sp);
	}
	static boolean similar(String x,String y){
		String[] p=x.split("[ ,\\[\\]]+"),q=y.split("[ ,\\[\\]]+");if(p.length!=q.length)return false;
		for(int i=0;i<p.length;i++){if(p[i].equals(q[i]))continue;
			try{double u=Double.parseDouble(p[i]),w=Double.parseDouble(q[i]);if(Math.abs(u-w)>0.01*Math.max(1,Math.max(Math.abs(u),Math.abs(w))))return false;}catch(NumberFormatException e){return false;}}
		return true;
	}
	static String fcs(int t){return ""+(char)(t>>>24&255)+(char)(t>>>16&255)+(char)(t>>>8&255)+(char)(t&255);}
	static void viewers() throws Exception {
		viewerOurs=new Lib(){public int tv(String n) throws Exception {return h.rt.nativeSymbol(PpcQ3Viewer.LIBRARY,n,Pef.CLASS_TVECTOR,false);}public String name(){return "native viewer";}};
		if(real!=null){File file=new File(realDir(),"QuickDraw™ 3D Viewer");
			if(file.isFile()){byte[] data=PpcRuntime.dataFork(file);final PpcRuntime.Fragment f=h.rt.loadFragment(PpcQ3Viewer.LIBRARY,file,data,0,data.length);
				viewerReal=new Lib(){public int tv(String n){Integer v=f.exports.get(n);if(v==null)throw new IllegalArgumentException("Viewer 1.6 has no "+n);return v;}public String name(){return "Apple viewer";}};}}
		File out=System.getProperty("hzqd3d.out")==null?null:new File(System.getProperty("hzqd3d.out"));if(out!=null)out.mkdirs();
		// the models: none, three of the test's (written to temporary files) and a lone box
		java.util.Map<String,Model> synth=new java.util.HashMap<String,Model>();for(Model md:synthModels())synth.put(md.name,md);
		java.util.Map<String,Model> expect=new java.util.HashMap<String,Model>();StringBuilder defaults=new StringBuilder("-");
		for(String n:new String[]{"teapot.3dmf","car.3dmf","box","ship.3dmf"}){
			Model md=n.equals("box")?new Model("box.3dmf","3DMetafile ( 1 6 Normal tableofcontents0> )\nBox ( 0 2 0  0 0 1  4 0 0  1 2 3 )\n".getBytes(),"box",new float[]{1,2,3,5,4,4},"rgb"):synth.get(n);
			File t=File.createTempFile("viewer-"+md.name.replace(".3dmf","-"),".3dmf");t.deleteOnExit();java.nio.file.Files.write(t.toPath(),md.data);
			expect.put(t.getPath(),md);defaults.append(',').append(t.getPath());}
		String boxes=System.getProperty("hzqd3d.boxes","");StringBuilder extra=new StringBuilder();
		for(String bx:boxes.isEmpty()?new String[0]:boxes.split(";")){File t=File.createTempFile("box",".3dmf");t.deleteOnExit();
			java.nio.file.Files.write(t.toPath(),("3DMetafile ( 1 6 Normal tableofcontents0> )\n"+bx+"\n").getBytes());extra.append(',').append(t.getPath());}
		if(extra.length()>0)System.setProperty("hzqd3d.viewermodels",extra.substring(1));
		// -Dhzqd3d.viewermodels=-,FILE,...: other models (absolute paths; - for none), compared with Apple's Viewer when it is loaded
		String models=System.getProperty("hzqd3d.viewermodels",defaults.toString());
		for(String model:models.split(",")){
			if(model.equals("-"))model=null;
			if(model!=null&&!new File(model).isAbsolute())throw new AssertionError("-Dhzqd3d.viewermodels takes absolute paths: "+model);
			StringBuilder a=new StringBuilder(),b=new StringBuilder();int[] pa=new int[VW*VH],pb=new int[VW*VH];
			viewer(viewerOurs,model,a,pa);
			if(viewerReal!=null)try{viewer(viewerReal,model,b,pb);}catch(Exception e){b.append("failed: "+e);}
			if(viewerReal!=null&&!"false".equals(System.getProperty("hzqd3d.pixmapviewer"))){int diff=0;for(int i=0;i<VW*VH;i++){int d=0;for(int sh=0;sh<24;sh+=8)d=Math.max(d,Math.abs(((pa[i]>>>sh)&255)-((pb[i]>>>sh)&255)));if(d>24)diff++;}
				a.append("differ ").append(diff).append('\n');b.append("differ ").append(diff).append('\n');}
			if(viewerReal!=null)compareViewer(model,a.toString(),b.toString());
			if(model==null||expect.containsKey(model))checkViewer(model==null?null:expect.get(model),a.toString());
			System.out.println("viewer "+(model==null?"(none)":expect.containsKey(model)?expect.get(model).name:model)+":\n ours:\n"+a.toString().replaceAll("(?m)^","   ")+(viewerReal!=null?" Apple's:\n"+b.toString().replaceAll("(?m)^","   "):""));
			if(out!=null){java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(VW*2+8,VH,java.awt.image.BufferedImage.TYPE_INT_RGB);
				for(int y=0;y<VH;y++)for(int x=0;x<VW;x++){img.setRGB(x,y,pa[y*VW+x]);img.setRGB(VW+8+x,y,pb[y*VW+x]);}
				javax.imageio.ImageIO.write(img,"png",new File(out,"viewer-"+(model==null?"empty":new File(model).getName())+".png"));}
		}
	}

	// ================================================================== running

	/** The folder of the real QuickDraw 3D 1.6 (-Dhzqd3d.real=DIR), or null: it is never looked for. */
	static File realDir(){String dirName=System.getProperty("hzqd3d.real");return dirName==null||dirName.isEmpty()?null:new File(dirName);}
	static Lib loadReal() throws Exception {
		if(realDir()==null){System.out.println("qd3d: native checks only (-Dhzqd3d.real=DIR compares with the real QuickDraw 3D 1.6)");return null;}
		File file=new File(realDir(),"QuickDraw™ 3D");
		if(!file.isFile())throw new AssertionError("-Dhzqd3d.real: no "+file);
		h.rt.registeredLibraryFiles.add(0,file);
		byte[] data=PpcRuntime.dataFork(file);
		// the first container of the file is the library (ControllerCore follows it)
		int end=data.length;for(int i=16;i+8<data.length;i++)if(data[i]=='J'&&data[i+1]=='o'&&data[i+2]=='y'&&data[i+3]=='!'&&data[i+4]=='p'&&data[i+5]=='e'&&data[i+6]=='f'&&data[i+7]=='f'){end=i;break;}
		final PpcRuntime.Fragment f=h.rt.loadFragment(PpcQuickDraw3D.LIBRARY,file,data,0,end);
		Lib lib=new Lib(){public int tv(String n){Integer v=f.exports.get(n);if(v==null)throw new IllegalArgumentException("QuickDraw 3D 1.6 has no "+n);return v;}public String name(){return "Apple";}};
		call(lib,"Q3Initialize");
		return lib;
	}

	/** QuickDraw 3D 1.0 names 3D World 2.0 imports: Q3AttributeClass_Register takes the type by value (no out pointer), then the type is usable in attribute sets. */
	static void legacy() throws Exception {
		int type=0x736E6420; // 'snd '
		int name=h.alloc(16);byte[] b="3D World snd".getBytes("US-ASCII");for(int i=0;i<b.length;i++)m.writeByte(name+i,b[i]);m.writeByte(name+b.length,0);
		int cls=call(ours,"Q3AttributeClass_Register",type,name,8,0);
		if(cls==0)fail("Q3AttributeClass_Register(by value) gave no class");
		int set=call(ours,"Q3AttributeSet_New");
		int data=blk(1,2);
		if(call(ours,"Q3AttributeSet_Add",set,type,data)!=1)fail("Q3AttributeSet_Add of a Q3AttributeClass_Register type failed");
		if(call(ours,"Q3AttributeSet_Contains",set,type)!=1)fail("the attribute added by its legacy type is not contained");
		if(call(ours,"Q3Renderer_Sync",0,0)!=1)fail("Q3Renderer_Sync");
		if(call(ours,"Q3ObjectClass_Unregister",0)!=1)fail("Q3ObjectClass_Unregister");
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("qd3d",hh->{
			h=hh;m=hh.memory;
			ours=new Lib(){public int tv(String n) throws Exception {return h.rt.nativeSymbol(PpcQuickDraw3D.LIBRARY,n,Pef.CLASS_TVECTOR,false);}public String name(){return "native";}};
			call(ours,"Q3Initialize");
			try{real=loadReal();}catch(Exception e){System.out.println("qd3d: QuickDraw 3D 1.6 not loaded ("+e+"): native checks only");real=null;}
			String only=System.getProperty("hzqd3d.only","");
			if(only.isEmpty()||only.contains("legacy"))legacy();
			if(only.isEmpty()||only.contains("math"))math();
			if(only.isEmpty()||only.contains("camera"))cameras();
			if(only.isEmpty()||only.contains("render"))rendering();
			if(only.isEmpty()||only.contains("model"))models();
			if(only.isEmpty()||only.contains("viewer"))viewers();
			if(failures>0)throw new AssertionError(failures+" QuickDraw 3D checks failed");
		});
		System.exit(0);
	}
}
