import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * PLY files (ASCII, binary little- and big-endian) as a .glb (ENGINE-ASSETS-SPEC-ja.md §13.2): the vertex element's
 * x y z, normals (nx ny nz), texture coordinates (s t, u v, texture_u texture_v) and colours (red green blue, bytes or
 * 0-1), the face element's polygons (vertex_indices / vertex_index, fanned into triangles) and a face's texcoord list.
 * A texture named by a "comment TextureFile" line is used with the UVs; otherwise the vertex colours become a palette
 * texture (each vertex its colour's texel). Units and axes are kept as they are. A PLY with no faces (a point cloud, Gaussian
 * splats) is refused. The same file gives the same bytes.
 */
final class PlyReader {
	private PlyReader(){}

	static boolean looksLikePly(byte[] b){ return b!=null&&b.length>=4&&b[0]=='p'&&b[1]=='l'&&b[2]=='y'&&(b[3]=='\n'||b[3]=='\r'); }

	private static final class Prop {
		String name,type,countType; // countType: a list
		Prop(String name,String type,String countType){ this.name=name; this.type=type; this.countType=countType; }
	}
	private static final class Element {
		final String name; final long count; final List<Prop> props=new ArrayList<>();
		Element(String name,long count){ this.name=name; this.count=count; }
	}

	static byte[] toGlb(byte[] b,GltfReader.Files beside){
		if(!looksLikePly(b))throw new ModelError("This is not a PLY file");
		int at=0;
		String format=null,texture=null;
		List<Element> elements=new ArrayList<>();
		for(int line=1;;line++){
			int e=indexOf(b,(byte)'\n',at);
			if(e<0)throw new ModelError("The PLY file has no end_header");
			String l=new String(b,at,e-at,StandardCharsets.ISO_8859_1).trim();
			at=e+1;
			if(l.equals("end_header"))break;
			String[] p=l.split("\\s+");
			switch(p[0]){
				case "format": format=p.length>1?p[1]:""; break;
				case "comment":
					if(p.length>2&&(p[1].equals("TextureFile")||p[1].equals("texturefile")))texture=l.substring(l.indexOf(p[1])+p[1].length()).trim();
					break;
				case "element":{
					if(p.length<3)throw new ModelError("The PLY file cannot be read at line {0}",line);
					long n;
					try{ n=Long.parseLong(p[2]); }catch(NumberFormatException x){ throw new ModelError("The PLY file cannot be read at line {0}",line); }
					if(n<0||n>GltfReader.MAX_VERTICES*2L)throw new ModelError("The model has too many vertices");
					elements.add(new Element(p[1],n));
					break;
				}
				case "property":{
					if(elements.isEmpty())throw new ModelError("The PLY file cannot be read at line {0}",line);
					Element el=elements.get(elements.size()-1);
					if(p.length>=5&&p[1].equals("list"))el.props.add(new Prop(p[4],p[3],p[2]));
					else if(p.length>=3)el.props.add(new Prop(p[2],p[1],null));
					else throw new ModelError("The PLY file cannot be read at line {0}",line);
					break;
				}
				default: break;
			}
			if(line>10000)throw new ModelError("The PLY file has no end_header");
		}
		if(format==null)throw new ModelError("The PLY file says no format");
		Values in=switch(format){
			case "ascii" -> new Ascii(b,at);
			case "binary_little_endian" -> new Binary(b,at,true);
			case "binary_big_endian" -> new Binary(b,at,false);
			default -> throw new ModelError("The PLY format {0} cannot be read",format);
		};

		float[] pos=null,nrm=null,uv=null; int[] rgb=null;
		long vertexCount=0;
		VoxReader.IntList polys=new VoxReader.IntList(); // per polygon: n, then n indices
		VoxReader.FloatList faceUv=new VoxReader.FloatList(); // per polygon corner, when a face has texcoords
		boolean anyFaceUv=false;
		for(Element el:elements){
			boolean vertex=el.name.equals("vertex"),face=el.name.equals("face");
			if(vertex){
				vertexCount=el.count;
				if(vertexCount>GltfReader.MAX_VERTICES)throw new ModelError("The model has too many vertices");
				int n=(int)vertexCount;
				pos=new float[n*3];
				Map<String,Integer> idx=new LinkedHashMap<>();
				for(int i=0;i<el.props.size();i++)idx.put(el.props.get(i).name,i);
				boolean hasN=idx.containsKey("nx")&&idx.containsKey("ny")&&idx.containsKey("nz");
				String us=idx.containsKey("s")?"s":idx.containsKey("u")?"u":idx.containsKey("texture_u")?"texture_u":idx.containsKey("texture_s")?"texture_s":null;
				String vs=idx.containsKey("t")?"t":idx.containsKey("v")?"v":idx.containsKey("texture_v")?"texture_v":idx.containsKey("texture_t")?"texture_t":null;
				boolean hasC=idx.containsKey("red")&&idx.containsKey("green")&&idx.containsKey("blue");
				if(!idx.containsKey("x")||!idx.containsKey("y")||!idx.containsKey("z"))throw new ModelError("The PLY file's vertices have no x, y and z");
				if(hasN)nrm=new float[n*3];
				if(us!=null&&vs!=null)uv=new float[n*2];
				if(hasC)rgb=new int[n];
				double[] row=new double[el.props.size()];
				for(int v=0;v<n;v++){
					for(int k=0;k<row.length;k++){
						Prop pr=el.props.get(k);
						if(pr.countType!=null){ int c=(int)in.read(pr.countType); for(int q=0;q<c;q++)in.read(pr.type); row[k]=0; }
						else row[k]=in.read(pr.type);
					}
					pos[v*3]=(float)row[idx.get("x")]; pos[v*3+1]=(float)row[idx.get("y")]; pos[v*3+2]=(float)row[idx.get("z")];
					if(hasN){ nrm[v*3]=(float)row[idx.get("nx")]; nrm[v*3+1]=(float)row[idx.get("ny")]; nrm[v*3+2]=(float)row[idx.get("nz")]; }
					if(uv!=null){ uv[v*2]=(float)row[idx.get(us)]; uv[v*2+1]=1-(float)row[idx.get(vs)]; }
					if(hasC){
						int r=channel(row[idx.get("red")],el.props.get(idx.get("red")).type),g=channel(row[idx.get("green")],el.props.get(idx.get("green")).type),bl=channel(row[idx.get("blue")],el.props.get(idx.get("blue")).type);
						rgb[v]=0xff000000|r<<16|g<<8|bl;
					}
				}
			}else{
				int vi=-1,ti=-1;
				for(int i=0;i<el.props.size();i++){
					String nm=el.props.get(i).name;
					if(face&&el.props.get(i).countType!=null&&(nm.equals("vertex_indices")||nm.equals("vertex_index")))vi=i;
					if(face&&el.props.get(i).countType!=null&&nm.equals("texcoord"))ti=i;
				}
				for(long r=0;r<el.count;r++){
					for(int k=0;k<el.props.size();k++){
						Prop pr=el.props.get(k);
						if(pr.countType==null){ in.read(pr.type); continue; }
						int c=(int)in.read(pr.countType);
						if(c<0||c>1024)throw new ModelError("The PLY file has a face with too many corners");
						if(k==vi){
							polys.add(c);
							for(int q=0;q<c;q++){
								long x=(long)in.read(pr.type);
								if(x<0||x>=vertexCount)throw new ModelError("A face of the PLY file names a missing vertex");
								polys.add((int)x);
							}
						}else if(k==ti){
							for(int q=0;q<c;q++)faceUv.add((float)in.read(pr.type));
							anyFaceUv=true;
						}else for(int q=0;q<c;q++)in.read(pr.type);
					}
					if(polys.size()>GltfReader.MAX_TRIANGLES*4L)throw new ModelError("The model has too many triangles");
				}
			}
		}
		if(pos==null)throw new ModelError("The PLY file has no vertices");
		if(polys.isEmpty())throw new ModelError("The PLY file has no faces: point clouds and Gaussian splats cannot be drawn");

		// corners: shared vertices, or one vertex a polygon corner when the faces carry their own texcoords
		VoxReader.FloatList op=new VoxReader.FloatList(),on=new VoxReader.FloatList(),ou=new VoxReader.FloatList();
		VoxReader.IntList tris=new VoxReader.IntList();
		List<Integer> colourOf=new ArrayList<>();
		boolean ownCorners=anyFaceUv&&faceUv.size()>=2;
		int fu=0;
		for(int i=0;i<polys.size();){
			int c=polys.get(i++);
			int[] corner=new int[c];
			for(int q=0;q<c;q++){
				int v=polys.get(i++);
				if(ownCorners){
					int nv=op.size()/3;
					op.add(pos[v*3]); op.add(pos[v*3+1]); op.add(pos[v*3+2]);
					if(nrm!=null){ on.add(nrm[v*3]); on.add(nrm[v*3+1]); on.add(nrm[v*3+2]); }
					float u=fu+1<faceUv.size()?faceUv.get(fu):0,w=fu+1<faceUv.size()?faceUv.get(fu+1):0;
					fu+=2;
					ou.add(u); ou.add(1-w);
					if(rgb!=null)colourOf.add(rgb[v]);
					corner[q]=nv;
				}else corner[q]=v;
			}
			for(int q=1;q+1<c;q++){ tris.add(corner[0]); tris.add(corner[q]); tris.add(corner[q+1]); }
		}
		float[] p,n,u;
		int[] colours;
		if(ownCorners){
			p=op.toArray(); n=nrm==null?null:on.toArray(); u=ou.toArray();
			colours=rgb==null?null:colourOf.stream().mapToInt(Integer::intValue).toArray();
		}else{ p=pos; n=nrm; u=uv; colours=rgb; }
		int[] ix=tris.toArray();
		if(n==null)n=Render3DScene.Mesh.computeNormals(p,ix);

		GlbWriter.Material m=new GlbWriter.Material("PLY");
		m.roughness=0.8f;
		byte[] tex=null;
		if(texture!=null&&u!=null&&beside!=null){
			try{ tex=beside.read(texture); }catch(java.io.IOException x){ tex=null; }
			if(tex!=null)tex=ObjReader.imageForGltf(tex);
		}
		if(tex!=null)m.png=tex;
		if(m.png==null&&colours!=null){
			// the vertex colours as a palette: up to 4096 of them exactly, else rounded to 16 levels a channel
			Map<Integer,Integer> index=new LinkedHashMap<>();
			for(int c:colours)if(index.size()<=4096)index.putIfAbsent(c,index.size());
			boolean round=index.size()>4096;
			if(round){ index.clear(); for(int c:colours)index.putIfAbsent(quantize(c),index.size()); }
			int[] list=new int[index.size()];
			for(Map.Entry<Integer,Integer> en:index.entrySet())list[en.getValue()]=en.getKey();
			GlbWriter.Palette pal=new GlbWriter.Palette(list);
			u=new float[p.length/3*2];
			for(int v=0;v<colours.length;v++){
				int k=index.get(round?quantize(colours[v]):colours[v]);
				u[v*2]=pal.u(k); u[v*2+1]=pal.v(k);
			}
			m.png=pal.png; m.nearest=true; m.clamp=true;
		}else if(m.png==null){
			m.color=new float[]{0.7f,0.7f,0.7f,1};
		}
		return GlbWriter.write("HyperZebra PLY import",p,n,u,new int[][]{ix},List.of(m),"{\"HZ_source\":\"ply\"}");
	}

	private static int quantize(int c){
		int r=(c>>16&255)>>4,g=(c>>8&255)>>4,b=(c&255)>>4;
		return 0xff000000|(r*17)<<16|(g*17)<<8|b*17;
	}
	private static int channel(double v,String type){
		boolean f=type.startsWith("float")||type.equals("double");
		int x=(int)Math.round(f?v*255:v);
		return Math.max(0,Math.min(255,x));
	}
	private static int indexOf(byte[] b,byte c,int from){ for(int i=from;i<b.length;i++)if(b[i]==c)return i; return -1; }

	private interface Values { double read(String type); }

	private static final class Ascii implements Values {
		final byte[] b; int at;
		Ascii(byte[] b,int at){ this.b=b; this.at=at; }
		public double read(String type){
			while(at<b.length&&(b[at]==' '||b[at]=='\t'||b[at]=='\n'||b[at]=='\r'))at++;
			int s=at;
			while(at<b.length&&b[at]!=' '&&b[at]!='\t'&&b[at]!='\n'&&b[at]!='\r')at++;
			if(s==at)throw new ModelError("The PLY file is cut short");
			try{ return Double.parseDouble(new String(b,s,at-s,StandardCharsets.ISO_8859_1)); }
			catch(NumberFormatException x){ throw new ModelError("The PLY file has a value that is not a number"); }
		}
	}
	private static final class Binary implements Values {
		final byte[] b; int at; final boolean little;
		Binary(byte[] b,int at,boolean little){ this.b=b; this.at=at; this.little=little; }
		private long bytes(int n){
			if(at+n>b.length)throw new ModelError("The PLY file is cut short");
			long v=0;
			for(int i=0;i<n;i++){ int x=b[at+(little?n-1-i:i)]&255; v=v<<8|x; }
			at+=n; return v;
		}
		public double read(String type){
			switch(type){
				case "char": case "int8": return (byte)bytes(1);
				case "uchar": case "uint8": return bytes(1);
				case "short": case "int16": return (short)bytes(2);
				case "ushort": case "uint16": return bytes(2);
				case "int": case "int32": return (int)bytes(4);
				case "uint": case "uint32": return bytes(4);
				case "float": case "float32": return Float.intBitsToFloat((int)bytes(4));
				case "double": case "float64": return Double.longBitsToDouble(bytes(8));
				default: throw new ModelError("The PLY type {0} cannot be read",type);
			}
		}
	}
}
