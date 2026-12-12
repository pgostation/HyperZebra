import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * FBX files (binary 7.0-7.7 with 32- or 64-bit offsets and zlib arrays, and ASCII 7.x) as a .glb (ENGINE-ASSETS-SPEC-ja.md
 * §4.1), written from the file format's public description (ufbx's documentation read as a reference; no GPL code read):
 * <ul>
 * <li>the Model tree with FBX's full local transform (translation, rotation offset and pivot, pre/post rotation, the rotation
 * order, scaling offset and pivot), a mesh's geometric transform on a node of its own;</li>
 * <li>meshes: polygons fanned into triangles, normals and UVs (by polygon vertex or control point, direct or by index), the
 * material of each polygon; materials (Lambert/Phong colours, shininess as roughness, emissive, opacity) with their diffuse
 * and normal maps (embedded in the file, or beside it);</li>
 * <li>skins (clusters: up to four bones a vertex, the bind matrices) and animation stacks, each a clip sampled 30 times a
 * second (keys joined in straight lines);</li>
 * <li>GlobalSettings: the file's axes made Y up, right-handed, and its unit (centimetres unless it says otherwise) metres.</li>
 * </ul>
 * Not read: FBX 6 and older, NURBS and patches, blend shapes, lights, cameras and constraints. The same file gives the same bytes.
 */
final class FbxReader {
	private FbxReader(){}

	static final double TICKS=46186158000.0;
	static final int MAX_NODES=2_000_000,MAX_DEPTH=64;
	static final float FPS=30;

	// ================================================================== the node tree

	static final class Node {
		final String name;
		final List<Object> props=new ArrayList<>();
		final List<Node> children=new ArrayList<>();
		Node(String name){ this.name=name; }
		Node child(String n){ for(Node c:children)if(c.name.equals(n))return c; return null; }
		List<Node> all(String n){ List<Node> l=new ArrayList<>(); for(Node c:children)if(c.name.equals(n))l.add(c); return l; }
		Object prop(int i){ return i<props.size()?props.get(i):null; }
		@Override public String toString(){ return name+props; }
	}

	static boolean looksLikeFbx(byte[] b,String fileName){
		if(b==null||b.length<27)return false;
		if(new String(b,0,18,StandardCharsets.ISO_8859_1).equals("Kaydara FBX Binary"))return true;
		String head=new String(b,0,Math.min(b.length,4096),StandardCharsets.ISO_8859_1);
		return head.contains("FBXHeaderExtension")&&(fileName==null||fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".fbx"));
	}

	/** The file's top nodes (under a root node named "") */
	static Node parse(byte[] b){
		if(new String(b,0,Math.min(b.length,18),StandardCharsets.ISO_8859_1).equals("Kaydara FBX Binary"))return new Binary(b).read();
		return new Ascii(new String(b,StandardCharsets.UTF_8)).read();
	}

	private static final class Binary {
		final byte[] b; int at; final int version; final boolean wide; int count;
		Binary(byte[] b){
			this.b=b;
			if(b.length<27)throw new ModelError("The FBX file is cut short");
			version=i32(23);
			if(version<7000)throw new ModelError("FBX files older than version 7 cannot be read ({0})",version);
			wide=version>=7500;
			at=27;
		}
		Node read(){
			Node root=new Node("");
			while(at<b.length){
				Node n=node(0);
				if(n==null)break;
				root.children.add(n);
			}
			return root;
		}
		private Node node(int depth){
			if(depth>MAX_DEPTH)throw new ModelError("The FBX file is too deep");
			if(++count>MAX_NODES)throw new ModelError("The model has too many nodes");
			int need=wide?25:13;
			if(at+need>b.length)return null;
			long end=wide?i64(at):u32(at),numProps=wide?i64(at+8):u32(at+4),propLen=wide?i64(at+16):u32(at+8);
			int nameLen=b[at+(wide?24:12)]&255;
			at+=need;
			if(end==0)return null; // the end of a list
			if(end>b.length||numProps<0||propLen<0)throw new ModelError("The FBX file is cut short");
			String name=new String(b,at,nameLen,StandardCharsets.ISO_8859_1);
			at+=nameLen;
			Node n=new Node(name);
			for(long i=0;i<numProps;i++)n.props.add(prop());
			while(at<end){
				Node c=node(depth+1);
				if(c==null)break;
				n.children.add(c);
			}
			at=(int)end;
			return n;
		}
		private Object prop(){
			if(at>=b.length)throw new ModelError("The FBX file is cut short");
			char t=(char)b[at++];
			switch(t){
				case 'Y': { int v=(short)((b[at]&255)|(b[at+1]&255)<<8); at+=2; return (long)v; }
				case 'C': return (long)(b[at++]&255);
				case 'I': { long v=i32(at); at+=4; return v; }
				case 'L': { long v=i64(at); at+=8; return v; }
				case 'F': { double v=Float.intBitsToFloat(i32(at)); at+=4; return v; }
				case 'D': { double v=Double.longBitsToDouble(i64(at)); at+=8; return v; }
				case 'S': case 'R': {
					long len=u32(at); at+=4;
					if(len<0||at+len>b.length)throw new ModelError("The FBX file is cut short");
					byte[] raw=java.util.Arrays.copyOfRange(b,at,(int)(at+len));
					at+=(int)len;
					return t=='S'?new String(raw,StandardCharsets.UTF_8):raw;
				}
				case 'f': case 'd': case 'l': case 'i': case 'b': {
					long n=u32(at),enc=u32(at+4),clen=u32(at+8);
					at+=12;
					int size=t=='d'||t=='l'?8:t=='b'?1:4;
					if(n<0||n*size>GltfReader.MAX_FILE||clen<0||at+clen>b.length)throw new ModelError("An FBX array is too large");
					byte[] data;
					if(enc==1){
						java.util.zip.Inflater inf=new java.util.zip.Inflater();
						inf.setInput(b,at,(int)clen);
						data=new byte[(int)(n*size)];
						try{
							int got=0;
							while(got<data.length){
								int k=inf.inflate(data,got,data.length-got);
								if(k==0&&(inf.finished()||inf.needsInput()))break;
								got+=k;
							}
							if(got<data.length)throw new ModelError("An FBX array is cut short");
						}catch(java.util.zip.DataFormatException e){ throw new ModelError("An FBX array cannot be unpacked"); }
						finally{ inf.end(); }
					}else{
						if(n*size>clen)throw new ModelError("An FBX array is cut short");
						data=java.util.Arrays.copyOfRange(b,at,(int)(at+n*size));
					}
					at+=(int)clen;
					java.nio.ByteBuffer bb=java.nio.ByteBuffer.wrap(data).order(java.nio.ByteOrder.LITTLE_ENDIAN);
					int len=(int)n;
					switch(t){
						case 'f': { double[] o=new double[len]; for(int i=0;i<len;i++)o[i]=bb.getFloat(); return o; }
						case 'd': { double[] o=new double[len]; for(int i=0;i<len;i++)o[i]=bb.getDouble(); return o; }
						case 'l': { long[] o=new long[len]; for(int i=0;i<len;i++)o[i]=bb.getLong(); return o; }
						case 'i': { long[] o=new long[len]; for(int i=0;i<len;i++)o[i]=bb.getInt(); return o; }
						default: { long[] o=new long[len]; for(int i=0;i<len;i++)o[i]=data[i]; return o; }
					}
				}
				default: throw new ModelError("The FBX file has a value of an unknown kind");
			}
		}
		private int i32(int p){ if(p+4>b.length)throw new ModelError("The FBX file is cut short"); return (b[p]&255)|(b[p+1]&255)<<8|(b[p+2]&255)<<16|(b[p+3]&255)<<24; }
		private long u32(int p){ return i32(p)&0xffffffffL; }
		private long i64(int p){ return u32(p)|((long)i32(p+4))<<32; }
	}

	private static final class Ascii {
		final String s; int at; int count;
		Ascii(String s){ this.s=s; }
		Node read(){
			Node root=new Node("");
			nodes(root,0);
			Node h=root.child("FBXHeaderExtension");
			Node v=h==null?null:h.child("FBXVersion");
			if(v!=null&&v.prop(0) instanceof Number x&&x.longValue()<7000)throw new ModelError("FBX files older than version 7 cannot be read ({0})",x.longValue());
			return root;
		}
		private void nodes(Node parent,int depth){
			if(depth>MAX_DEPTH)throw new ModelError("The FBX file is too deep");
			while(true){
				skip(true);
				if(at>=s.length())return;
				char c=s.charAt(at);
				if(c=='}'){ at++; return; }
				int b=at;
				while(at<s.length()&&s.charAt(at)!=':'&&s.charAt(at)!='\n'&&s.charAt(at)!='{'&&s.charAt(at)!='}')at++;
				if(at>=s.length()||s.charAt(at)!=':'){ at++; continue; } // (not a node line)
				Node n=new Node(s.substring(b,at).trim());
				if(++count>MAX_NODES)throw new ModelError("The model has too many nodes");
				at++;
				boolean afterComma=false;
				while(true){
					skip(afterComma);
					afterComma=false;
					if(at>=s.length())break;
					char d=s.charAt(at);
					if(d=='\n'||d=='\r'){ at++; break; }
					if(d==','){ at++; afterComma=true; continue; }
					if(d=='{'){ at++; nodes(n,depth+1); break; }
					if(d=='}')break;
					n.props.add(value(depth));
				}
				parent.children.add(n);
			}
		}
		private Object value(int depth){
			char c=s.charAt(at);
			if(c=='"'){
				int e=s.indexOf('"',at+1);
				if(e<0)throw new ModelError("The FBX file is cut short");
				String v=s.substring(at+1,e).replace("&quot;","\"");
				at=e+1;
				return v;
			}
			if(c=='*'){ // an array: *N { a: v, v, … }
				at++;
				while(at<s.length()&&Character.isDigit(s.charAt(at)))at++;
				skip(true);
				if(at>=s.length()||s.charAt(at)!='{')throw new ModelError("The FBX file has a broken array");
				at++;
				Node holder=new Node("*");
				nodes(holder,depth+1);
				Node a=holder.child("a");
				List<Object> vals=a==null?List.of():a.props;
				boolean ints=true;
				for(Object o:vals)if(o instanceof Double)ints=false;
				if(ints){ long[] o=new long[vals.size()]; for(int i=0;i<o.length;i++)o[i]=vals.get(i) instanceof Number x?x.longValue():0; return o; }
				double[] o=new double[vals.size()]; for(int i=0;i<o.length;i++)o[i]=vals.get(i) instanceof Number x?x.doubleValue():0; return o;
			}
			int b=at;
			while(at<s.length()&&",{}\n\r".indexOf(s.charAt(at))<0)at++;
			String t=s.substring(b,at).trim();
			if(t.isEmpty())return "";
			try{
				if(t.matches("[-+]?\\d+"))return Long.parseLong(t);
				return Double.parseDouble(t);
			}catch(NumberFormatException e){ return t; } // T, Y, W…
		}
		private void skip(boolean newlines){
			while(at<s.length()){
				char c=s.charAt(at);
				if(c==';'){ while(at<s.length()&&s.charAt(at)!='\n')at++; continue; }
				if(c==' '||c=='\t'||newlines&&(c=='\n'||c=='\r')){ at++; continue; }
				break;
			}
		}
	}

	// ================================================================== values

	static double[] doubles(Object o){
		if(o instanceof double[] d)return d;
		if(o instanceof long[] l){ double[] d=new double[l.length]; for(int i=0;i<l.length;i++)d[i]=l[i]; return d; }
		return new double[0];
	}
	static long[] longs(Object o){
		if(o instanceof long[] l)return l;
		if(o instanceof double[] d){ long[] l=new long[d.length]; for(int i=0;i<d.length;i++)l[i]=(long)d[i]; return l; }
		return new long[0];
	}
	static long id(Object o){ return o instanceof Number n?n.longValue():o instanceof String s?s.hashCode():0; }
	static double num(Object o,double otherwise){ return o instanceof Number n?n.doubleValue():otherwise; }
	static String text(Object o){ return o instanceof String s?s:o instanceof byte[] r?new String(r,StandardCharsets.UTF_8):""; }

	/** An object's name without its class ("Name\0\1Model" in a binary file, "Model::Name" in an ASCII one) */
	static String objectName(Object o){
		String s=text(o);
		int z=s.indexOf('\0');
		if(z>=0)return s.substring(0,z);
		int c=s.indexOf("::");
		return c>=0?s.substring(c+2):s;
	}

	/** An object's Properties70 values by name: P: "name", "type", "label", "flags", values… */
	static Map<String,List<Object>> properties(Node o){
		Map<String,List<Object>> m=new HashMap<>();
		if(o==null)return m;
		Node p=o.child("Properties70");
		if(p==null)return m;
		for(Node e:p.all("P"))if(e.props.size()>=4)m.put(text(e.prop(0)),e.props.subList(4,e.props.size()));
		return m;
	}
	static double[] vec(Map<String,List<Object>> p,String name,double[] otherwise){
		List<Object> v=p.get(name);
		if(v==null||v.size()<otherwise.length)return otherwise;
		double[] d=new double[otherwise.length];
		for(int i=0;i<d.length;i++)d[i]=num(v.get(i),otherwise[i]);
		return d;
	}
	static double scalar(Map<String,List<Object>> p,String name,double otherwise){
		List<Object> v=p.get(name);
		return v==null||v.isEmpty()?otherwise:num(v.get(0),otherwise);
	}

	// ================================================================== the scene

	private static final class Scene {
		final Map<Long,Node> objects=new LinkedHashMap<>();
		/** Child → its parents (OO), and child → (parent, property) for OP */
		final Map<Long,List<Long>> parents=new HashMap<>();
		final Map<Long,List<Long>> kids=new LinkedHashMap<>();
		final Map<Long,List<Object[]>> propKids=new LinkedHashMap<>(); // parent → [child id, property]
		final Map<Long,List<Object[]>> propParents=new HashMap<>(); // child → [parent id, property]
		Map<String,List<Object>> global=new HashMap<>();

		Scene(Node root){
			Node objs=root.child("Objects");
			if(objs!=null)for(Node o:objs.children)objects.put(id(o.prop(0)),o);
			Node con=root.child("Connections");
			if(con!=null)for(Node c:con.all("C")){
				String kind=text(c.prop(0));
				long child=id(c.prop(1)),parent=id(c.prop(2));
				if(kind.equals("OO")){
					parents.computeIfAbsent(child,k->new ArrayList<>()).add(parent);
					kids.computeIfAbsent(parent,k->new ArrayList<>()).add(child);
				}else if(kind.equals("OP")){
					String prop=text(c.prop(3));
					propKids.computeIfAbsent(parent,k->new ArrayList<>()).add(new Object[]{child,prop});
					propParents.computeIfAbsent(child,k->new ArrayList<>()).add(new Object[]{parent,prop});
				}
			}
			global=properties(root.child("GlobalSettings"));
		}
		String type(long id){ Node n=objects.get(id); return n==null?"":n.name; }
		String subclass(long id){ Node n=objects.get(id); return n==null?"":text(n.prop(2)); }
		List<Long> children(long parent,String type){
			List<Long> out=new ArrayList<>();
			for(long c:kids.getOrDefault(parent,List.of()))if(type(c).equals(type))out.add(c);
			return out;
		}
		Long parentOf(long child,String type){
			for(long p:parents.getOrDefault(child,List.of()))if(type(p).equals(type))return p;
			return null;
		}
		Long propChild(long parent,String prop,String type){
			for(Object[] e:propKids.getOrDefault(parent,List.of()))if(((String)e[1]).equals(prop)&&type(((Long)e[0])).equals(type))return (Long)e[0];
			return null;
		}
	}

	/** The names of the file's mesh models, in the file's order */
	static List<String> meshNames(byte[] data){
		Scene sc=new Scene(parse(data));
		List<String> out=new ArrayList<>();
		for(Map.Entry<Long,Node> e:sc.objects.entrySet())
			if(e.getValue().name.equals("Model")&&!sc.children(e.getKey(),"Geometry").isEmpty())out.add(objectName(e.getValue().prop(1)));
		return out;
	}

	/** The whole file as a .glb: its models in a node turned and scaled to Y up and metres */
	static byte[] toGlb(byte[] data,GltfReader.Files beside){ return build(data,beside,null,false,1,true); }

	/**
	 * One mesh model of the file by name, as Unity keeps a mesh of an FBX (ENGINE-ASSETS-SPEC-ja.md §4.2): its geometry in
	 * its own space (its geometric transform kept), in metres times {@code scale}, without the model's place or the file's
	 * axes. {@code unity}: turned half round Y, as Unity's own mirror of the file and its Z made HyperZebra's -Z come to.
	 */
	static byte[] meshGlb(byte[] data,GltfReader.Files beside,String meshName,boolean unity,float scale,boolean fileUnits){ return build(data,beside,meshName,unity,scale,fileUnits); }

	private static byte[] build(byte[] data,GltfReader.Files beside,String only,boolean unity,float extraScale,boolean fileUnits){
		Scene sc=new Scene(parse(data));
		GltfBuilder g=new GltfBuilder();
		// the file's unit in metres (Unity's "Convert Units" off: one unit of the file is one metre)
		float unit=fileUnits?(float)(scalar(sc.global,"UnitScaleFactor",1)/100.0):1;
		// the file's axes as rows: right (coord), up, front
		int up=(int)scalar(sc.global,"UpAxis",1),upSign=(int)scalar(sc.global,"UpAxisSign",1),
			front=(int)scalar(sc.global,"FrontAxis",2),frontSign=(int)scalar(sc.global,"FrontAxisSign",1),
			coord=(int)scalar(sc.global,"CoordAxis",0),coordSign=(int)scalar(sc.global,"CoordAxisSign",1);
		float[] axes=Math3D.identity();
		if(up>=0&&up<3&&front>=0&&front<3&&coord>=0&&coord<3&&up!=front&&up!=coord&&front!=coord){
			axes=new float[16]; axes[15]=1;
			axes[coord*4]=coordSign<0?-1:1;   // row 0 (x) takes the file's coord axis
			axes[up*4+1]=upSign<0?-1:1;       // row 1 (y) its up axis
			axes[front*4+2]=frontSign<0?-1:1; // row 2 (z) its front axis
		}

		Map<Long,Integer> nodeOf=new LinkedHashMap<>();
		List<Long> models=new ArrayList<>();
		for(Map.Entry<Long,Node> e:sc.objects.entrySet())if(e.getValue().name.equals("Model"))models.add(e.getKey());
		Mats mats=new Mats(sc,g,beside);

		if(only!=null){
			Long pick=null;
			for(long m:models)if(objectName(sc.objects.get(m).prop(1)).equals(only)&&!sc.children(m,"Geometry").isEmpty()){ pick=m; break; }
			if(pick==null)throw new ModelError("The FBX file has no mesh named {0}",only);
			float[] q=unity?Math3D.quatAxisAngle(0,1,0,180):new float[]{0,0,0,1};
			float s=unit*extraScale;
			int root=g.node("",null,q,new float[]{s,s,s});
			g.roots.add((double)root);
			Map<String,List<Object>> p=properties(sc.objects.get(pick));
			int at=geometricNode(g,p,objectName(sc.objects.get(pick).prop(1)));
			g.child(root,at);
			mesh(sc,g,pick,at,mats,null);
			g.extras.put("HZ_source","fbx");
			return g.glb("HyperZebra FBX import");
		}

		// the root: the file's axes and unit
		float[][] trs=decompose(axes);
		float[] s=trs[2];
		int root=g.node("FBX",null,trs[1],new float[]{s[0]*unit*extraScale,s[1]*unit*extraScale,s[2]*unit*extraScale});
		g.roots.add((double)root);
		for(long m:models){
			Map<String,List<Object>> p=properties(sc.objects.get(m));
			float[][] local=decompose(localMatrix(p,null));
			nodeOf.put(m,g.node(objectName(sc.objects.get(m).prop(1)),local[0],local[1],local[2]));
		}
		for(long m:models){
			Long parent=sc.parentOf(m,"Model");
			int n=nodeOf.get(m);
			if(parent!=null&&nodeOf.containsKey(parent)&&!parent.equals(m))g.child(nodeOf.get(parent),n);
			else g.child(root,n);
		}
		for(long m:models){
			if(sc.children(m,"Geometry").isEmpty())continue;
			Map<String,List<Object>> p=properties(sc.objects.get(m));
			int at=nodeOf.get(m);
			if(hasGeometric(p)){ int gn=geometricNode(g,p,""); g.child(at,gn); at=gn; }
			mesh(sc,g,m,at,mats,nodeOf);
		}
		animations(sc,g,nodeOf);
		g.extras.put("HZ_source","fbx");
		return g.glb("HyperZebra FBX import");
	}

	private static boolean hasGeometric(Map<String,List<Object>> p){
		return p.containsKey("GeometricTranslation")||p.containsKey("GeometricRotation")||p.containsKey("GeometricScaling");
	}
	private static int geometricNode(GltfBuilder g,Map<String,List<Object>> p,String name){
		double[] t=vec(p,"GeometricTranslation",new double[]{0,0,0}),r=vec(p,"GeometricRotation",new double[]{0,0,0}),s=vec(p,"GeometricScaling",new double[]{1,1,1});
		float[] m=Math3D.mul(Math3D.mul(translation(t),euler(r,0)),scaling(s));
		float[][] trs=decompose(m);
		return g.node(name,trs[0],trs[1],trs[2]);
	}

	// ================================================================== transforms

	/** FBX's local transform: T·Roff·Rp·Rpre·R·Rpost⁻¹·Rp⁻¹·Soff·Sp·S·Sp⁻¹ (animated values over the properties when given) */
	static float[] localMatrix(Map<String,List<Object>> p,double[][] animated){
		double[] t=animated!=null&&animated[0]!=null?animated[0]:vec(p,"Lcl Translation",new double[]{0,0,0});
		double[] r=animated!=null&&animated[1]!=null?animated[1]:vec(p,"Lcl Rotation",new double[]{0,0,0});
		double[] s=animated!=null&&animated[2]!=null?animated[2]:vec(p,"Lcl Scaling",new double[]{1,1,1});
		double[] roff=vec(p,"RotationOffset",new double[]{0,0,0}),rp=vec(p,"RotationPivot",new double[]{0,0,0});
		double[] pre=vec(p,"PreRotation",new double[]{0,0,0}),post=vec(p,"PostRotation",new double[]{0,0,0});
		double[] soff=vec(p,"ScalingOffset",new double[]{0,0,0}),sp=vec(p,"ScalingPivot",new double[]{0,0,0});
		int order=(int)scalar(p,"RotationOrder",0);
		float[] m=translation(t);
		m=Math3D.mul(m,translation(roff));
		m=Math3D.mul(m,translation(rp));
		m=Math3D.mul(m,euler(pre,0));
		m=Math3D.mul(m,euler(r,order));
		m=Math3D.mul(m,Math3D.invert(euler(post,0)));
		m=Math3D.mul(m,translation(new double[]{-rp[0],-rp[1],-rp[2]}));
		m=Math3D.mul(m,translation(soff));
		m=Math3D.mul(m,translation(sp));
		m=Math3D.mul(m,scaling(s));
		m=Math3D.mul(m,translation(new double[]{-sp[0],-sp[1],-sp[2]}));
		return m;
	}
	private static float[] translation(double[] t){ float[] m=Math3D.identity(); m[12]=(float)t[0]; m[13]=(float)t[1]; m[14]=(float)t[2]; return m; }
	private static float[] scaling(double[] s){ float[] m=Math3D.identity(); m[0]=(float)s[0]; m[5]=(float)s[1]; m[10]=(float)s[2]; return m; }
	/** Euler angles in degrees, in FBX's order (0 XYZ: X first, then Y, then Z) */
	static float[] euler(double[] r,int order){
		float[] x=Math3D.trs(new float[3],Math3D.quatAxisAngle(1,0,0,(float)r[0]),new float[]{1,1,1});
		float[] y=Math3D.trs(new float[3],Math3D.quatAxisAngle(0,1,0,(float)r[1]),new float[]{1,1,1});
		float[] z=Math3D.trs(new float[3],Math3D.quatAxisAngle(0,0,1,(float)r[2]),new float[]{1,1,1});
		switch(order){
			case 1: return Math3D.mul(y,Math3D.mul(z,x)); // XZY
			case 2: return Math3D.mul(x,Math3D.mul(z,y)); // YZX
			case 3: return Math3D.mul(z,Math3D.mul(x,y)); // YXZ
			case 4: return Math3D.mul(y,Math3D.mul(x,z)); // ZXY
			case 5: return Math3D.mul(x,Math3D.mul(y,z)); // ZYX
			default: return Math3D.mul(z,Math3D.mul(y,x)); // XYZ (and spheric)
		}
	}
	/** A matrix as translation, rotation and scale (a mirrored one: its x scale negative) */
	static float[][] decompose(float[] m){
		float sx=(float)Math.sqrt(m[0]*m[0]+m[1]*m[1]+m[2]*m[2]),sy=(float)Math.sqrt(m[4]*m[4]+m[5]*m[5]+m[6]*m[6]),sz=(float)Math.sqrt(m[8]*m[8]+m[9]*m[9]+m[10]*m[10]);
		float det=m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]);
		if(det<0)sx=-sx;
		float ix=sx==0?0:1/sx,iy=sy==0?0:1/sy,iz=sz==0?0:1/sz;
		float[] q=Math3D.quatFromBasis(m[0]*ix,m[1]*ix,m[2]*ix,m[4]*iy,m[5]*iy,m[6]*iy,m[8]*iz,m[9]*iz,m[10]*iz);
		return new float[][]{{clean(m[12]),clean(m[13]),clean(m[14])},q,{clean(sx),clean(sy),clean(sz)}};
	}
	private static float clean(float f){ return Math.abs(f)<1e-6f?0:Math.abs(f-1)<1e-6f?1:Math.abs(f+1)<1e-6f?-1:f; }

	// ================================================================== materials

	private static final class Mats {
		final Scene sc; final GltfBuilder g; final GltfReader.Files beside;
		final Map<Long,Integer> index=new HashMap<>();
		Mats(Scene sc,GltfBuilder g,GltfReader.Files beside){ this.sc=sc; this.g=g; this.beside=beside; }
		int of(Long id){
			if(id==null)return plain();
			Integer known=index.get(id);
			if(known!=null)return known;
			Node o=sc.objects.get(id);
			Map<String,List<Object>> p=properties(o);
			double[] d=vec(p,"DiffuseColor",vec(p,"Diffuse",new double[]{0.8,0.8,0.8}));
			double df=scalar(p,"DiffuseFactor",1);
			double[] e=vec(p,"EmissiveColor",vec(p,"Emissive",new double[]{0,0,0}));
			double ef=scalar(p,"EmissiveFactor",1);
			double opacity=p.containsKey("Opacity")?scalar(p,"Opacity",1):1-scalar(p,"TransparencyFactor",0)*(p.containsKey("TransparentColor")?vec(p,"TransparentColor",new double[]{1,1,1})[0]:0);
			double ns=scalar(p,"ShininessExponent",scalar(p,"Shininess",-1));
			Map<String,Object> m=new LinkedHashMap<>();
			m.put("name",objectName(o.prop(1)));
			Map<String,Object> pbr=new LinkedHashMap<>();
			Long tex=sc.propChild(id,"DiffuseColor","Texture");
			byte[] img=tex==null?null:image(tex);
			// a texture shows as it is (the diffuse colour beside it is what the tools draw without one), as importers take it
			List<Object> base=new ArrayList<>();
			for(int i=0;i<3;i++)base.add(img!=null?1.0:clamp(d[i]*df));
			base.add(clamp(opacity));
			pbr.put("baseColorFactor",base);
			pbr.put("metallicFactor",0.0);
			pbr.put("roughnessFactor",ns<0?0.8:Math.min(1,Math.sqrt(2/(ns+2))));
			if(img!=null){ Map<String,Object> t=new LinkedHashMap<>(); t.put("index",(double)g.texture(img,false,false)); pbr.put("baseColorTexture",t); }
			m.put("pbrMetallicRoughness",pbr);
			Long nt=sc.propChild(id,"NormalMap","Texture");
			byte[] nimg=nt==null?null:image(nt);
			if(nimg!=null){ Map<String,Object> t=new LinkedHashMap<>(); t.put("index",(double)g.texture(nimg,false,false)); m.put("normalTexture",t); }
			if(e[0]*ef>0||e[1]*ef>0||e[2]*ef>0){ List<Object> em=new ArrayList<>(); for(int i=0;i<3;i++)em.add(clamp(e[i]*ef)); m.put("emissiveFactor",em); }
			if(opacity<0.999)m.put("alphaMode","BLEND");
			Map<String,Object> ex=new LinkedHashMap<>();
			Map<String,Object> fbx=new LinkedHashMap<>();
			fbx.put("diffuse",GltfBuilder.list(new float[]{(float)d[0],(float)d[1],(float)d[2]}));
			if(ns>=0)fbx.put("shininess",ns);
			ex.put("HZ_fbx",fbx);
			m.put("extras",ex);
			g.materials.add(m);
			index.put(id,g.materials.size()-1);
			return g.materials.size()-1;
		}
		private int plainIndex=-1;
		int plain(){
			if(plainIndex>=0)return plainIndex;
			Map<String,Object> m=new LinkedHashMap<>();
			Map<String,Object> pbr=new LinkedHashMap<>();
			pbr.put("metallicFactor",0.0); pbr.put("roughnessFactor",0.8);
			m.put("pbrMetallicRoughness",pbr);
			g.materials.add(m);
			return plainIndex=g.materials.size()-1;
		}
		/** A texture's picture: embedded in the file (its Video's Content), else the file beside, by its relative path or its name */
		byte[] image(long tex){
			byte[] b=null;
			for(long v:sc.children(tex,"Video")){
				Node vn=sc.objects.get(v);
				Node content=vn.child("Content");
				Object c=content==null?null:content.prop(0);
				if(c instanceof byte[] raw&&raw.length>0)b=raw;
				else if(c instanceof String s&&!s.isEmpty())try{ b=java.util.Base64.getDecoder().decode(s.replaceAll("\\s","")); }catch(IllegalArgumentException e){ b=null; }
				if(b!=null)break;
			}
			Node t=sc.objects.get(tex);
			if(b==null&&beside!=null){
				List<String> tries=new ArrayList<>();
				for(String key:new String[]{"RelativeFilename","FileName","Filename"}){
					Node n=t.child(key);
					String f=n==null?"":text(n.prop(0));
					if(f.isEmpty())continue;
					String fs=f.replace('\\','/');
					tries.add(fs);
					tries.add(fs.substring(fs.lastIndexOf('/')+1));
				}
				for(String f:tries){
					if(f.startsWith("/")||f.matches("^[A-Za-z]:.*"))continue;
					try{ b=beside.read(f); }catch(java.io.IOException e){ b=null; }
					if(b!=null)break;
				}
			}
			return b==null?null:ObjReader.imageForGltf(b);
		}
	}
	private static double clamp(double v){ return Math.max(0,Math.min(1,v)); }

	// ================================================================== meshes and skins

	private static void mesh(Scene sc,GltfBuilder g,long model,int nodeIndex,Mats mats,Map<Long,Integer> nodeOf){
		Long geo=sc.children(model,"Geometry").get(0);
		Node gn=sc.objects.get(geo);
		if(!text(gn.prop(2)).equals("Mesh"))return; // (NURBS, patches)
		Node vn=gn.child("Vertices"),pn=gn.child("PolygonVertexIndex");
		if(vn==null||pn==null)return;
		double[] cp=doubles(vn.prop(0));
		long[] pvi=longs(pn.prop(0));
		int cps=cp.length/3;
		if(cps>GltfReader.MAX_VERTICES||pvi.length>GltfReader.MAX_VERTICES*2L)throw new ModelError("The model has too many vertices");
		Layer normals=layer(gn,"LayerElementNormal","Normals","NormalsIndex","NormalIndex");
		Layer uvs=layer(gn,"LayerElementUV","UV","UVIndex",null);
		Node lm=gn.child("LayerElementMaterial");
		long[] polyMat=lm==null?null:longs(lm.child("Materials")==null?null:lm.child("Materials").prop(0));
		boolean allSame=lm==null||text(lm.child("MappingInformationType")==null?null:lm.child("MappingInformationType").prop(0)).equals("AllSame");
		List<Long> modelMats=sc.children(model,"Material");

		// skin: per control point up to four (bone, weight)
		Long skin=null;
		for(long d:sc.children(geo,"Deformer"))if(sc.subclass(d).equals("Skin")){ skin=d; break; }
		List<Long> bones=new ArrayList<>();
		List<float[]> ibms=new ArrayList<>();
		int[][] cpBones=null; float[][] cpWeights=null;
		if(skin!=null&&nodeOf!=null){
			cpBones=new int[cps][]; cpWeights=new float[cps][];
			for(long cl:sc.children(skin,"Deformer")){
				if(!sc.subclass(cl).equals("Cluster"))continue;
				Long bone=null;
				for(long c:sc.children(cl,"Model")){ bone=c; break; }
				if(bone==null||!nodeOf.containsKey(bone))continue;
				Node cn=sc.objects.get(cl);
				long[] ix=cn.child("Indexes")==null?new long[0]:longs(cn.child("Indexes").prop(0));
				double[] w=cn.child("Weights")==null?new double[0]:doubles(cn.child("Weights").prop(0));
				double[] tr=cn.child("Transform")==null?null:doubles(cn.child("Transform").prop(0));
				double[] tl=cn.child("TransformLink")==null?null:doubles(cn.child("TransformLink").prop(0));
				int bi=bones.size();
				bones.add(bone);
				float[] mt=tr!=null&&tr.length==16?floats(tr):Math3D.identity(),ml=tl!=null&&tl.length==16?floats(tl):Math3D.identity();
				float[] inv=Math3D.invert(ml);
				ibms.add(Math3D.mul(inv==null?Math3D.identity():inv,mt));
				for(int k=0;k<ix.length&&k<w.length;k++){
					int c=(int)ix[k];
					if(c<0||c>=cps||w[k]<=0)continue;
					cpBones[c]=append(cpBones[c],bi); cpWeights[c]=append(cpWeights[c],(float)w[k]);
				}
			}
			if(bones.isEmpty()){ skin=null; cpBones=null; }
		}

		// vertices: one per distinct (control point, normal, uv)
		Map<String,Integer> seen=new HashMap<>();
		VoxReader.FloatList P=new VoxReader.FloatList(),N=new VoxReader.FloatList(),U=new VoxReader.FloatList();
		VoxReader.IntList cpOf=new VoxReader.IntList();
		Map<Integer,VoxReader.IntList> bySlot=new java.util.TreeMap<>();
		int poly=0,start=0;
		for(int k=0;k<pvi.length;k++){
			if(pvi[k]>=0)continue;
			int n=k-start+1;
			int slotLocal=allSame?(polyMat!=null&&polyMat.length>0?(int)polyMat[0]:0):(polyMat!=null&&poly<polyMat.length?(int)polyMat[poly]:0);
			int[] corner=new int[n];
			for(int j=0;j<n;j++){
				int pv=start+j;
				long raw=pvi[pv];
				int c=(int)(raw<0?~raw:raw);
				if(c<0||c>=cps)throw new ModelError("An FBX polygon names a missing vertex");
				float[] nv=normals==null?null:normals.get(pv,c,poly,3);
				float[] uv=uvs==null?null:uvs.get(pv,c,poly,2);
				String key=c+"|"+(nv==null?"":nv[0]+","+nv[1]+","+nv[2])+"|"+(uv==null?"":uv[0]+","+uv[1]);
				Integer vi=seen.get(key);
				if(vi==null){
					vi=P.size()/3;
					P.add((float)cp[c*3]); P.add((float)cp[c*3+1]); P.add((float)cp[c*3+2]);
					if(normals!=null){ N.add(nv==null?0:nv[0]); N.add(nv==null?1:nv[1]); N.add(nv==null?0:nv[2]); }
					if(uvs!=null){ U.add(uv==null?0:uv[0]); U.add(uv==null?0:1-uv[1]); }
					cpOf.add(c);
					seen.put(key,vi);
				}
				corner[j]=vi;
			}
			VoxReader.IntList tris=bySlot.computeIfAbsent(slotLocal,x->new VoxReader.IntList());
			for(int j=1;j+1<n;j++){ tris.add(corner[0]); tris.add(corner[j]); tris.add(corner[j+1]); }
			poly++; start=k+1;
			if(tris.size()>GltfReader.MAX_TRIANGLES*3L)throw new ModelError("The model has too many triangles");
		}
		if(P.size()==0)return;
		int posA=g.floats(P.toArray(),3,true);
		int nrmA=normals==null?-1:g.floats(N.toArray(),3,false);
		int uvA=uvs==null?-1:g.floats(U.toArray(),2,false);
		int jointsA=-1,weightsA=-1;
		if(cpBones!=null){
			int vc=P.size()/3;
			int[] J=new int[vc*4]; float[] W=new float[vc*4];
			for(int v=0;v<vc;v++){
				int c=cpOf.get(v);
				int[] bs=cpBones[c]; float[] ws=cpWeights[c];
				if(bs==null){ W[v*4]=0; continue; }
				// the four heaviest, made to add up to 1
				Integer[] order=new Integer[bs.length];
				for(int i=0;i<order.length;i++)order[i]=i;
				java.util.Arrays.sort(order,(a,b2)->Float.compare(ws[b2],ws[a]));
				float sum=0;
				for(int i=0;i<4&&i<order.length;i++)sum+=ws[order[i]];
				for(int i=0;i<4&&i<order.length;i++){ J[v*4+i]=bs[order[i]]; W[v*4+i]=sum>0?ws[order[i]]/sum:0; }
			}
			jointsA=g.ushorts(J,4);
			weightsA=g.floats(W,4,false);
		}
		List<Object> prims=new ArrayList<>();
		for(Map.Entry<Integer,VoxReader.IntList> e:bySlot.entrySet()){
			int local=e.getKey();
			Long matId=local>=0&&local<modelMats.size()?modelMats.get(local):null;
			Map<String,Object> pr=new LinkedHashMap<>();
			Map<String,Object> at=new LinkedHashMap<>();
			at.put("POSITION",(double)posA);
			if(nrmA>=0)at.put("NORMAL",(double)nrmA);
			if(uvA>=0)at.put("TEXCOORD_0",(double)uvA);
			if(jointsA>=0){ at.put("JOINTS_0",(double)jointsA); at.put("WEIGHTS_0",(double)weightsA); }
			pr.put("attributes",at);
			pr.put("indices",(double)g.indices(e.getValue().toArray()));
			pr.put("material",(double)mats.of(matId));
			prims.add(pr);
		}
		Map<String,Object> mj=new LinkedHashMap<>();
		mj.put("name",objectName(sc.objects.get(model).prop(1)));
		mj.put("primitives",prims);
		g.meshes.add(mj);
		g.set(nodeIndex,"mesh",(double)(g.meshes.size()-1));
		if(cpBones!=null){
			Map<String,Object> sk=new LinkedHashMap<>();
			List<Object> joints=new ArrayList<>();
			for(long b:bones)joints.add((double)nodeOf.get(b));
			sk.put("joints",joints);
			float[] all=new float[ibms.size()*16];
			for(int i=0;i<ibms.size();i++)System.arraycopy(ibms.get(i),0,all,i*16,16);
			sk.put("inverseBindMatrices",(double)g.floats(all,16,false));
			g.skins.add(sk);
			g.set(nodeIndex,"skin",(double)(g.skins.size()-1));
		}
	}
	private static int[] append(int[] a,int v){ int[] o=a==null?new int[1]:java.util.Arrays.copyOf(a,a.length+1); o[o.length-1]=v; return o; }
	private static float[] append(float[] a,float v){ float[] o=a==null?new float[1]:java.util.Arrays.copyOf(a,a.length+1); o[o.length-1]=v; return o; }
	private static float[] floats(double[] d){ float[] f=new float[d.length]; for(int i=0;i<d.length;i++)f[i]=(float)d[i]; return f; }

	/** A layer element (normals, UVs): its values, index, and how they map */
	private static final class Layer {
		double[] values; long[] index; String mapping,reference;
		float[] get(int polygonVertex,int controlPoint,int polygon,int per){
			int i=switch(mapping){
				case "ByPolygonVertex" -> polygonVertex;
				case "ByVertice", "ByVertex", "ByControlPoint" -> controlPoint;
				case "ByPolygon" -> polygon;
				case "AllSame" -> 0;
				default -> polygonVertex;
			};
			if(reference.equals("IndexToDirect")||reference.equals("Index")){
				if(index==null||i<0||i>=index.length)return null;
				i=(int)index[i];
			}
			if(i<0||(i+1)*per>values.length)return null;
			float[] o=new float[per];
			for(int k=0;k<per;k++)o[k]=(float)values[i*per+k];
			return o;
		}
	}
	private static Layer layer(Node geo,String element,String valuesName,String indexName,String indexName2){
		Node e=null;
		for(Node c:geo.all(element)){ if(e==null||num(c.prop(0),1)==0)e=c; if(num(c.prop(0),1)==0)break; }
		if(e==null||e.child(valuesName)==null)return null;
		Layer l=new Layer();
		l.values=doubles(e.child(valuesName).prop(0));
		Node ix=e.child(indexName);
		if(ix==null&&indexName2!=null)ix=e.child(indexName2);
		l.index=ix==null?null:longs(ix.prop(0));
		Node m=e.child("MappingInformationType"),r=e.child("ReferenceInformationType");
		l.mapping=m==null?"ByPolygonVertex":text(m.prop(0));
		l.reference=r==null?"Direct":text(r.prop(0));
		return l;
	}

	// ================================================================== animation

	private static void animations(Scene sc,GltfBuilder g,Map<Long,Integer> nodeOf){
		for(Map.Entry<Long,Node> se:sc.objects.entrySet()){
			if(!se.getValue().name.equals("AnimationStack"))continue;
			long stack=se.getKey();
			// per model: its T, R, S curve nodes in this stack's layers
			Map<Long,Long[]> curves=new LinkedHashMap<>();
			double lo=Double.MAX_VALUE,hi=-Double.MAX_VALUE;
			for(long layer:sc.children(stack,"AnimationLayer")){
				for(long cn:sc.children(layer,"AnimationCurveNode")){
					for(Object[] pp:sc.propParents.getOrDefault(cn,List.of())){
						long model=(Long)pp[0];
						if(!nodeOf.containsKey(model))continue;
						int which=switch((String)pp[1]){ case "Lcl Translation"->0; case "Lcl Rotation"->1; case "Lcl Scaling"->2; default->-1; };
						if(which<0)continue;
						curves.computeIfAbsent(model,k->new Long[3])[which]=cn;
						for(Object[] ck:sc.propKids.getOrDefault(cn,List.of())){
							Node c=sc.objects.get((Long)ck[0]);
							if(c==null||!c.name.equals("AnimationCurve"))continue;
							long[] kt=c.child("KeyTime")==null?new long[0]:longs(c.child("KeyTime").prop(0));
							if(kt.length>0){ lo=Math.min(lo,kt[0]/TICKS); hi=Math.max(hi,kt[kt.length-1]/TICKS); }
						}
					}
				}
			}
			if(curves.isEmpty())continue;
			Map<String,List<Object>> sp=properties(se.getValue());
			if(sp.containsKey("LocalStart")&&sp.containsKey("LocalStop")){
				double a=scalar(sp,"LocalStart",0)/TICKS,b=scalar(sp,"LocalStop",0)/TICKS;
				if(b>a){ lo=a; hi=b; }
			}
			if(!(hi>=lo))continue;
			int frames=Math.max(2,(int)Math.round((hi-lo)*FPS)+1);
			if(frames>100_000)frames=100_000;
			float[] times=new float[frames];
			for(int f=0;f<frames;f++)times[f]=(float)(Math.min(hi-lo,f/(double)FPS));
			int timesA=g.floats(times,1,true);
			List<Object> samplers=new ArrayList<>(),channels=new ArrayList<>();
			for(Map.Entry<Long,Long[]> e:curves.entrySet()){
				long model=e.getKey();
				Map<String,List<Object>> p=properties(sc.objects.get(model));
				float[] T=new float[frames*3],R=new float[frames*4],S=new float[frames*3];
				float[] prev=null;
				for(int f=0;f<frames;f++){
					double t=lo+times[f];
					double[][] an=new double[3][];
					for(int w=0;w<3;w++)if(e.getValue()[w]!=null)an[w]=sample(sc,e.getValue()[w],t,w==0?vec(p,"Lcl Translation",new double[3]):w==1?vec(p,"Lcl Rotation",new double[3]):vec(p,"Lcl Scaling",new double[]{1,1,1}));
					float[][] trs=decompose(localMatrix(p,an));
					float[] q=trs[1];
					if(prev!=null&&prev[0]*q[0]+prev[1]*q[1]+prev[2]*q[2]+prev[3]*q[3]<0)q=new float[]{-q[0],-q[1],-q[2],-q[3]};
					prev=q;
					System.arraycopy(trs[0],0,T,f*3,3); System.arraycopy(q,0,R,f*4,4); System.arraycopy(trs[2],0,S,f*3,3);
				}
				int node=nodeOf.get(model);
				String[] paths={"translation","rotation","scale"};
				float[][] vals={T,R,S};
				for(int w=0;w<3;w++){
					Map<String,Object> smp=new LinkedHashMap<>();
					smp.put("input",(double)timesA); smp.put("output",(double)g.floats(vals[w],w==1?4:3,false)); smp.put("interpolation","LINEAR");
					samplers.add(smp);
					Map<String,Object> tgt=new LinkedHashMap<>(); tgt.put("node",(double)node); tgt.put("path",paths[w]);
					Map<String,Object> ch=new LinkedHashMap<>(); ch.put("sampler",(double)(samplers.size()-1)); ch.put("target",tgt);
					channels.add(ch);
				}
			}
			Map<String,Object> a=new LinkedHashMap<>();
			a.put("name",objectName(se.getValue().prop(1)));
			a.put("samplers",samplers); a.put("channels",channels);
			g.animations.add(a);
		}
	}

	/** A curve node's x, y, z at a time (each from its curve, keys joined straight; else the node's own value, else the model's) */
	private static double[] sample(Scene sc,long curveNode,double t,double[] model){
		Map<String,List<Object>> p=properties(sc.objects.get(curveNode));
		double[] out=new double[3];
		String[] axes={"d|X","d|Y","d|Z"};
		for(int a=0;a<3;a++){
			out[a]=scalar(p,axes[a],model[a]);
			for(Object[] ck:sc.propKids.getOrDefault(curveNode,List.of())){
				if(!((String)ck[1]).equals(axes[a]))continue;
				Node c=sc.objects.get((Long)ck[0]);
				if(c==null||!c.name.equals("AnimationCurve"))continue;
				long[] kt=c.child("KeyTime")==null?new long[0]:longs(c.child("KeyTime").prop(0));
				double[] kv=c.child("KeyValueFloat")==null?new double[0]:doubles(c.child("KeyValueFloat").prop(0));
				int n=Math.min(kt.length,kv.length);
				if(n==0)continue;
				double tk=t*TICKS;
				if(tk<=kt[0])out[a]=kv[0];
				else if(tk>=kt[n-1])out[a]=kv[n-1];
				else{
					int lo=0,hi=n-1;
					while(hi-lo>1){ int mid=(lo+hi)>>>1; if(kt[mid]<=tk)lo=mid; else hi=mid; }
					double u=(tk-kt[lo])/(double)(kt[hi]-kt[lo]);
					out[a]=kv[lo]+(kv[hi]-kv[lo])*u;
				}
			}
		}
		return out;
	}
}
