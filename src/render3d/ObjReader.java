import java.nio.ByteBuffer;
import java.nio.ByteOrder;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Wavefront OBJ with its MTL (3D-BASIC-SPEC-ja.md §6.2), made into a glTF 2.0 binary (.glb) that the stack keeps and
 * GltfReader draws - one way into the scene for every file kind.
 * <p>
 * OBJ: v (x y z), vt (u v; v turned for glTF's top-left origin), vn, f with any of v, v/vt, v//vn, v/vt/vn and negative
 * (relative) indices, polygons as fans, usemtl, mtllib, s (smoothing groups: faces with no group get their own normal,
 * the others the average over their group where the file gives none). One glTF primitive per material.
 * <p>
 * MTL: Kd colour, Ks and Ns (the highlight: roughness ≈ √(2/(Ns+2)), none when Ks is black), Ke glow, d / Tr as the base
 * colour's alpha, map_Kd texture (with -clamp), and a black Kd with a texture shows the texture as it is. The values are
 * kept as they were in the material's extras ("HZ_phong": Kd, Ks, Ns, Ke, d) for going back to Phong-style programs.
 * Textures: PNG and JPEG as they are; BMP and TGA (uncompressed or RLE, 24 / 32 bit) turned into PNG; a texture with
 * transparent pixels makes its material cutout (alphaMode MASK).
 */
final class ObjReader {
	private ObjReader(){}

	/** Is this probably an OBJ (by its first statements) */
	static boolean looksLikeObj(byte[] b){
		if(b==null||b.length==0)return false;
		String head=new String(b,0,Math.min(b.length,8192),StandardCharsets.ISO_8859_1);
		for(String line:head.split("\n")){
			String t=line.trim();
			if(t.isEmpty()||t.startsWith("#"))continue;
			return t.startsWith("v ")||t.startsWith("vt ")||t.startsWith("vn ")||t.startsWith("o ")||t.startsWith("g ")||t.startsWith("mtllib ")||t.startsWith("usemtl ")||t.startsWith("f ")||t.startsWith("s ");
		}
		return false;
	}

	/** One material of the MTL */
	private static final class Mtl {
		final String name;
		float[] kd={0.8f,0.8f,0.8f},ks={0,0,0},ke={0,0,0};
		float ns=32,d=1;
		boolean hasKd;
		String mapKd; boolean clamp;
		Mtl(String name){ this.name=name; }
	}

	/** Faces of one material: corner keys (v/vt/vn) and their smoothing group per triangle */
	private static final class Part {
		final String material;
		final List<int[]> corners=new ArrayList<>(); // per triangle: v0 t0 n0 v1 t1 n1 v2 t2 n2
		final List<Integer> groups=new ArrayList<>();
		Part(String material){ this.material=material; }
	}

	/** The .glb of an OBJ (files it names, the MTL and its textures, read through beside) */
	static byte[] toGlb(byte[] objBytes,GltfReader.Files beside){
		if(objBytes.length>GltfReader.MAX_FILE)throw new ModelError("The model file is too large");
		String text=new String(objBytes,StandardCharsets.UTF_8);
		List<float[]> v=new ArrayList<>(),vt=new ArrayList<>(),vn=new ArrayList<>();
		Map<String,Part> parts=new LinkedHashMap<>();
		Map<String,Mtl> mtls=new LinkedHashMap<>();
		String material="";
		int group=0;
		long triangles=0;
		String[] lines=text.split("\r\n|\r|\n");
		for(int ln=0;ln<lines.length;ln++){
			String line=lines[ln];
			while(line.endsWith("\\")&&ln+1<lines.length)line=line.substring(0,line.length()-1)+" "+lines[++ln];
			int hash=line.indexOf('#');
			if(hash>=0)line=line.substring(0,hash);
			line=line.trim();
			if(line.isEmpty())continue;
			String[] w=line.split("\\s+");
			switch(w[0]){
				case "v"->{ v.add(floats(w,3,0f)); if(v.size()>GltfReader.MAX_VERTICES)throw new ModelError("The model has too many vertices"); }
				case "vt"->{ float[] t=floats(w,2,0f); t[1]=1-t[1]; vt.add(t); }
				case "vn"->vn.add(floats(w,3,0f));
				case "usemtl"->material=line.substring(6).trim();
				case "mtllib"->{
					for(String file:mtlFiles(line.substring(6).trim())){
						byte[] b=read(beside,file);
						if(b!=null)readMtl(new String(b,StandardCharsets.UTF_8),mtls);
					}
				}
				case "s"->group=w.length>1&&!w[1].equalsIgnoreCase("off")?parseInt(w[1],1):0;
				case "f"->{
					if(w.length<4)break;
					int n=w.length-1;
					int[] c=new int[n*3];
					for(int i=0;i<n;i++){
						String[] p=w[i+1].split("/",-1);
						c[i*3]=index(p[0],v.size());
						c[i*3+1]=p.length>1&&!p[1].isEmpty()?index(p[1],vt.size()):-1;
						c[i*3+2]=p.length>2&&!p[2].isEmpty()?index(p[2],vn.size()):-1;
						if(c[i*3]<0)throw new ModelError("An OBJ face refers to a vertex that is not there (line {0})", (ln+1));
					}
					Part part=parts.computeIfAbsent(material,Part::new);
					for(int i=1;i+1<n;i++){
						part.corners.add(new int[]{c[0],c[1],c[2],c[i*3],c[i*3+1],c[i*3+2],c[i*3+3],c[i*3+4],c[i*3+5]});
						part.groups.add(group);
						if(++triangles>GltfReader.MAX_TRIANGLES)throw new ModelError("The model has too many triangles");
					}
				}
				default->{} // o, g, l, p and the rest
			}
		}
		if(parts.isEmpty())throw new ModelError("The OBJ file has no faces");
		return glb(parts,mtls,v,vt,vn,beside);
	}

	/** mtllib takes one or more names; a name with spaces in it comes whole when no single part ends in .mtl */
	private static List<String> mtlFiles(String rest){
		List<String> out=new ArrayList<>();
		String[] w=rest.split("\\s+");
		boolean each=true;
		for(String s:w)if(!s.toLowerCase().endsWith(".mtl"))each=false;
		if(each&&w.length>1){ for(String s:w)out.add(s); }
		else out.add(rest);
		return out;
	}

	private static int index(String s,int count){
		int i=parseInt(s,0);
		if(i>0&&i<=count)return i-1;
		if(i<0&&count+i>=0)return count+i;
		return -1;
	}
	private static int parseInt(String s,int fallback){ try{ return Integer.parseInt(s.trim()); }catch(NumberFormatException e){ return fallback; } }
	private static float[] floats(String[] w,int n,float fallback){
		float[] out=new float[n];
		for(int i=0;i<n;i++){
			float f=fallback;
			if(i+1<w.length)try{ f=Float.parseFloat(w[i+1]); }catch(NumberFormatException e){ f=fallback; }
			out[i]=Float.isFinite(f)?f:fallback;
		}
		return out;
	}
	private static byte[] read(GltfReader.Files beside,String name){
		if(beside==null)return null;
		String n=name.replace('\\','/');
		String alone=n.substring(n.lastIndexOf('/')+1);
		try{
			byte[] b=n.contains("..")||n.startsWith("/")||n.contains(":")?null:beside.read(n);
			// a path from the author's machine (C:\models\wood.png): the name alone, beside the model
			if(b==null&&!alone.equals(n)&&!alone.isEmpty()&&!alone.equals(".."))b=beside.read(alone);
			return b;
		}catch(java.io.IOException e){ return null; }
	}

	private static void readMtl(String text,Map<String,Mtl> out){
		Mtl m=null;
		for(String raw:text.split("\r\n|\r|\n")){
			String line=raw;
			int hash=line.indexOf('#');
			if(hash>=0)line=line.substring(0,hash);
			line=line.trim();
			if(line.isEmpty())continue;
			String[] w=line.split("\\s+");
			String key=w[0].toLowerCase();
			if(key.equals("newmtl")){ m=new Mtl(line.substring(6).trim()); out.put(m.name,m); continue; }
			if(m==null)continue;
			switch(key){
				case "kd"->{ m.kd=floats(w,3,0f); m.hasKd=true; }
				case "ks"->m.ks=floats(w,3,0f);
				case "ke"->m.ke=floats(w,3,0f);
				case "ns"->m.ns=Math.max(0,floats(w,1,32f)[0]);
				case "d"->m.d=clamp01(floats(w,1,1f)[0]);
				case "tr"->m.d=1-clamp01(floats(w,1,0f)[0]);
				case "map_kd"->texture(m,w);
			}
		}
	}
	private static float clamp01(float f){ return Math.max(0,Math.min(1,f)); }

	/** map_Kd [options] file: the options and their argument counts, then the rest is the file name */
	private static void texture(Mtl m,String[] w){
		Map<String,Integer> args=Map.ofEntries(Map.entry("-s",3),Map.entry("-o",3),Map.entry("-t",3),Map.entry("-bm",1),Map.entry("-blendu",1),
			Map.entry("-blendv",1),Map.entry("-clamp",1),Map.entry("-mm",2),Map.entry("-texres",1),Map.entry("-imfchan",1),Map.entry("-boost",1),
			Map.entry("-cc",1),Map.entry("-type",1));
		int i=1;
		while(i<w.length&&args.containsKey(w[i].toLowerCase())){
			String opt=w[i].toLowerCase();
			int n=args.get(opt);
			if(opt.equals("-clamp")&&i+1<w.length)m.clamp=w[i+1].equalsIgnoreCase("on");
			// -s, -o, -t take 1 to 3 numbers
			int took=0;
			while(took<n&&i+1+took<w.length&&(n==1||isNumber(w[i+1+took])))took++;
			i+=1+Math.max(1,took);
		}
		if(i<w.length)m.mapKd=String.join(" ",java.util.Arrays.copyOfRange(w,i,w.length));
	}
	private static boolean isNumber(String s){ try{ Float.parseFloat(s); return true; }catch(NumberFormatException e){ return false; } }

	// ================================================================== writing the .glb

	private static byte[] glb(Map<String,Part> parts,Map<String,Mtl> mtls,List<float[]> v,List<float[]> vt,List<float[]> vn,GltfReader.Files beside){
		java.io.ByteArrayOutputStream bin=new java.io.ByteArrayOutputStream();
		List<Object> accessors=new ArrayList<>(),views=new ArrayList<>(),primitives=new ArrayList<>(),materials=new ArrayList<>();
		List<Object> images=new ArrayList<>(),textures=new ArrayList<>(),samplers=new ArrayList<>();
		Map<String,Integer> materialIndex=new HashMap<>();
		Map<String,Integer> textureIndex=new HashMap<>();
		for(Part part:parts.values()){
			// the corners made into vertices: one per distinct v/vt/vn (and smoothing group where normals are made)
			Map<String,Integer> seen=new HashMap<>();
			List<Integer> pos=new ArrayList<>(),uv=new ArrayList<>(),nrm=new ArrayList<>(),grp=new ArrayList<>();
			int[] idx=new int[part.corners.size()*3];
			boolean anyUv=false;
			for(int t=0;t<part.corners.size();t++){
				int[] c=part.corners.get(t);
				int g=part.groups.get(t);
				for(int k=0;k<3;k++){
					int pv=c[k*3],pt=c[k*3+1],pn=c[k*3+2];
					if(pt>=0)anyUv=true;
					// a flat face (no group, no normal): its own vertices
					String key=pn<0&&g==0?"f"+t+"/"+k:pv+"/"+pt+"/"+pn+"/"+(pn<0?g:0);
					Integer at=seen.get(key);
					if(at==null){ at=pos.size(); seen.put(key,at); pos.add(pv); uv.add(pt); nrm.add(pn); grp.add(g); }
					idx[t*3+k]=at;
				}
			}
			int n=pos.size();
			float[] p=new float[n*3],no=new float[n*3],tc=new float[n*2];
			for(int i=0;i<n;i++){
				float[] a=v.get(pos.get(i));
				p[i*3]=a[0]; p[i*3+1]=a[1]; p[i*3+2]=a[2];
				if(uv.get(i)>=0){ float[] b=vt.get(uv.get(i)); tc[i*2]=b[0]; tc[i*2+1]=b[1]; }
				if(nrm.get(i)>=0){ float[] b=vn.get(nrm.get(i)); no[i*3]=b[0]; no[i*3+1]=b[1]; no[i*3+2]=b[2]; }
			}
			makeNormals(p,no,idx,nrm);
			float[] min={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},max={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
			for(int i=0;i<n;i++)for(int k=0;k<3;k++){ min[k]=Math.min(min[k],p[i*3+k]); max[k]=Math.max(max[k],p[i*3+k]); }
			Map<String,Object> attrs=new LinkedHashMap<>();
			attrs.put("POSITION",(double)accessor(bin,views,accessors,p,"VEC3",min,max));
			attrs.put("NORMAL",(double)accessor(bin,views,accessors,no,"VEC3",null,null));
			if(anyUv)attrs.put("TEXCOORD_0",(double)accessor(bin,views,accessors,tc,"VEC2",null,null));
			Map<String,Object> prim=new LinkedHashMap<>();
			prim.put("attributes",attrs);
			prim.put("indices",(double)indices(bin,views,accessors,idx,n));
			Integer mi=materialIndex.get(part.material);
			if(mi==null){
				mi=materials.size();
				materialIndex.put(part.material,mi);
				materials.add(material(part.material,mtls.get(part.material),beside,bin,views,images,textures,samplers,textureIndex));
			}
			prim.put("material",(double)mi);
			primitives.add(prim);
		}
		Map<String,Object> json=new LinkedHashMap<>();
		Map<String,Object> asset=new LinkedHashMap<>();
		asset.put("version","2.0"); asset.put("generator","HyperZebra OBJ import");
		json.put("asset",asset);
		json.put("scene",0.0);
		json.put("scenes",List.of(obj("nodes",List.of(0.0))));
		json.put("nodes",List.of(obj("mesh",0.0)));
		json.put("meshes",List.of(obj("primitives",primitives)));
		json.put("materials",materials);
		if(!textures.isEmpty()){ json.put("textures",textures); json.put("images",images); json.put("samplers",samplers); }
		json.put("accessors",accessors);
		json.put("bufferViews",views);
		while(bin.size()%4!=0)bin.write(0);
		json.put("buffers",List.of(obj("byteLength",(double)bin.size())));
		byte[] js=HzJson.write(json,false).getBytes(StandardCharsets.UTF_8);
		int jl=(js.length+3)&~3;
		byte[] body=bin.toByteArray();
		ByteBuffer out=ByteBuffer.allocate(12+8+jl+8+body.length).order(ByteOrder.LITTLE_ENDIAN);
		out.putInt(0x46546C67).putInt(2).putInt(out.capacity());
		out.putInt(jl).putInt(0x4E4F534A).put(js);
		for(int i=js.length;i<jl;i++)out.put((byte)' ');
		out.putInt(body.length).putInt(0x004E4942).put(body);
		return out.array();
	}

	/** Normals where the file has none: a face's own (flat faces have their own vertices), else summed over the vertex's faces */
	private static void makeNormals(float[] p,float[] no,int[] idx,List<Integer> given){
		int n=p.length/3;
		boolean any=false;
		for(int i=0;i<n;i++)if(given.get(i)<0){ any=true; no[i*3]=no[i*3+1]=no[i*3+2]=0; }
		if(!any)return;
		for(int t=0;t<idx.length;t+=3){
			int a=idx[t]*3,b=idx[t+1]*3,c=idx[t+2]*3;
			float ux=p[b]-p[a],uy=p[b+1]-p[a+1],uz=p[b+2]-p[a+2],vx=p[c]-p[a],vy=p[c+1]-p[a+1],vz=p[c+2]-p[a+2];
			float x=uy*vz-uz*vy,y=uz*vx-ux*vz,z=ux*vy-uy*vx;
			for(int q:new int[]{idx[t],idx[t+1],idx[t+2]})if(given.get(q)<0){ no[q*3]+=x; no[q*3+1]+=y; no[q*3+2]+=z; }
		}
		for(int i=0;i<n;i++){
			if(given.get(i)>=0)continue;
			float x=no[i*3],y=no[i*3+1],z=no[i*3+2],l=(float)Math.sqrt(x*x+y*y+z*z);
			if(l>0){ no[i*3]=x/l; no[i*3+1]=y/l; no[i*3+2]=z/l; } else no[i*3+1]=1;
		}
	}

	private static int accessor(java.io.ByteArrayOutputStream bin,List<Object> views,List<Object> accessors,float[] data,String type,float[] min,float[] max){
		int per=type.equals("VEC3")?3:2;
		int view=view(bin,views,floatBytes(data),34962);
		Map<String,Object> a=new LinkedHashMap<>();
		a.put("bufferView",(double)view); a.put("componentType",5126.0); a.put("count",(double)(data.length/per)); a.put("type",type);
		if(min!=null){ a.put("min",doubles(min)); a.put("max",doubles(max)); }
		accessors.add(a);
		return accessors.size()-1;
	}
	private static int indices(java.io.ByteArrayOutputStream bin,List<Object> views,List<Object> accessors,int[] idx,int vertices){
		ByteBuffer b=ByteBuffer.allocate(idx.length*4).order(ByteOrder.LITTLE_ENDIAN);
		for(int i:idx)b.putInt(i);
		int view=view(bin,views,b.array(),34963);
		Map<String,Object> a=new LinkedHashMap<>();
		a.put("bufferView",(double)view); a.put("componentType",5125.0); a.put("count",(double)idx.length); a.put("type","SCALAR");
		accessors.add(a);
		return accessors.size()-1;
	}
	private static int view(java.io.ByteArrayOutputStream bin,List<Object> views,byte[] bytes,int target){
		while(bin.size()%4!=0)bin.write(0);
		Map<String,Object> v=new LinkedHashMap<>();
		v.put("buffer",0.0); v.put("byteOffset",(double)bin.size()); v.put("byteLength",(double)bytes.length);
		if(target!=0)v.put("target",(double)target);
		bin.write(bytes,0,bytes.length);
		views.add(v);
		return views.size()-1;
	}
	private static byte[] floatBytes(float[] f){
		ByteBuffer b=ByteBuffer.allocate(f.length*4).order(ByteOrder.LITTLE_ENDIAN);
		for(float x:f)b.putFloat(x);
		return b.array();
	}
	/** A JSON object with its keys in this order (the same bytes every time: the stack keeps the file by its hash) */
	private static Map<String,Object> obj(Object... kv){
		Map<String,Object> m=new LinkedHashMap<>();
		for(int i=0;i<kv.length;i+=2)m.put((String)kv[i],kv[i+1]);
		return m;
	}
	private static List<Object> doubles(float[] f){ List<Object> l=new ArrayList<>(); for(float x:f)l.add((double)x); return l; }

	/** A glTF material from an MTL one (null: the OBJ named none, or one the MTL does not have) */
	private static Map<String,Object> material(String name,Mtl m,GltfReader.Files beside,java.io.ByteArrayOutputStream bin,List<Object> views,
			List<Object> images,List<Object> textures,List<Object> samplers,Map<String,Integer> textureIndex){
		Map<String,Object> out=new LinkedHashMap<>();
		if(!name.isEmpty())out.put("name",name);
		Map<String,Object> pbr=new LinkedHashMap<>();
		out.put("pbrMetallicRoughness",pbr);
		pbr.put("metallicFactor",0.0);
		if(m==null){ pbr.put("roughnessFactor",0.8); return out; }
		Integer tex=null;
		boolean transparentTexels=false;
		if(m.mapKd!=null){
			String key=m.mapKd+(m.clamp?"#clamp":"");
			tex=textureIndex.get(key);
			if(tex==null){
				byte[] img=read(beside,m.mapKd);
				byte[] png=img==null?null:imageForGltf(img);
				if(png!=null){
					HzImage decoded=PlayerUiHost.decodeImageData(png);
					if(decoded!=null)for(int px:decoded.argb)if((px>>>24)<128){ transparentTexels=true; break; }
					int view=view(bin,views,png,0);
					Map<String,Object> im=new LinkedHashMap<>();
					im.put("bufferView",(double)view); im.put("mimeType",PngDecoder.isPng(png)?"image/png":"image/jpeg");
					images.add(im);
					Map<String,Object> s=new LinkedHashMap<>();
					if(m.clamp){ s.put("wrapS",33071.0); s.put("wrapT",33071.0); }
					samplers.add(s);
					textures.add(obj("source",(double)(images.size()-1),"sampler",(double)(samplers.size()-1)));
					tex=textures.size()-1;
					textureIndex.put(key,tex);
					if(transparentTexels)textureIndex.put(key+"#alpha",1);
				}
			}else transparentTexels=textureIndex.containsKey(key+"#alpha");
		}
		float[] kd=m.kd;
		if(tex!=null&&(!m.hasKd||kd[0]==0&&kd[1]==0&&kd[2]==0))kd=new float[]{1,1,1}; // a black Kd with a texture: the texture as it is
		pbr.put("baseColorFactor",List.of((double)kd[0],(double)kd[1],(double)kd[2],(double)m.d));
		if(tex!=null)pbr.put("baseColorTexture",obj("index",(double)tex));
		float ks=(m.ks[0]+m.ks[1]+m.ks[2])/3;
		double rough=ks<=0?1:Math.max(0.05,Math.min(1,Math.sqrt(2/(m.ns+2))));
		pbr.put("roughnessFactor",rough);
		if(m.ke[0]>0||m.ke[1]>0||m.ke[2]>0)out.put("emissiveFactor",List.of((double)clamp01(m.ke[0]),(double)clamp01(m.ke[1]),(double)clamp01(m.ke[2])));
		if(transparentTexels){ out.put("alphaMode","MASK"); out.put("alphaCutoff",0.5); }
		else if(m.d<1)out.put("alphaMode","BLEND");
		Map<String,Object> phong=new LinkedHashMap<>();
		phong.put("Kd",doubles(m.kd)); phong.put("Ks",doubles(m.ks)); phong.put("Ns",(double)m.ns); phong.put("Ke",doubles(m.ke)); phong.put("d",(double)m.d);
		if(m.mapKd!=null)phong.put("map_Kd",m.mapKd);
		out.put("extras",obj("HZ_phong",phong));
		return out;
	}

	/** PNG and JPEG as they are; BMP and TGA as PNG; null for anything else */
	static byte[] imageForGltf(byte[] b){
		if(PngDecoder.isPng(b))return b;
		if(b.length>3&&(b[0]&255)==0xFF&&(b[1]&255)==0xD8)return b;
		HzImage img=b.length>2&&b[0]=='B'&&b[1]=='M'?bmp(b):WebpDecoder.looksLikeWebp(b)||PsdReader.looksLikePsd(b)?picture(b):tga(b);
		return img==null?null:HzPng.encode(img);
	}

	/** A WebP picture (an animation's first frame) or a Photoshop file's merged picture, or null when it cannot be read */
	static HzImage picture(byte[] b){
		try{
			if(WebpDecoder.looksLikeWebp(b)){ WebpDecoder.Image w=WebpDecoder.decode(b); return new HzImage(w.width,w.height,w.argb); }
			if(PsdReader.looksLikePsd(b)){ PsdReader.Image p=PsdReader.decode(b); return new HzImage(p.width,p.height,p.argb); }
		}catch(IllegalArgumentException e){ /* not readable */ }
		return null;
	}

	/** An uncompressed 24 or 32 bit BMP */
	static HzImage bmp(byte[] b){
		try{
			ByteBuffer x=ByteBuffer.wrap(b).order(ByteOrder.LITTLE_ENDIAN);
			int off=x.getInt(10),w=x.getInt(18),h=x.getInt(22);
			int bits=x.getShort(28)&0xffff,comp=x.getInt(30);
			if(w<=0||h==0||w>GltfReader.MAX_TEXTURE||Math.abs(h)>GltfReader.MAX_TEXTURE||(bits!=24&&bits!=32)||(comp!=0&&comp!=3))return null;
			boolean down=h<0; h=Math.abs(h);
			int row=((w*bits/8)+3)&~3;
			if(off+(long)row*h>b.length)return null;
			int[] argb=new int[w*h];
			for(int y=0;y<h;y++){
				int src=off+(down?y:h-1-y)*row;
				for(int i=0;i<w;i++){
					int p=src+i*bits/8;
					int a=bits==32?b[p+3]&255:255;
					argb[y*w+i]=a<<24|(b[p+2]&255)<<16|(b[p+1]&255)<<8|(b[p]&255);
				}
			}
			if(bits==32){ boolean allClear=true; for(int px:argb)if((px>>>24)!=0){ allClear=false; break; } if(allClear)for(int i=0;i<argb.length;i++)argb[i]|=0xff000000; }
			return new HzImage(w,h,argb);
		}catch(RuntimeException e){ return null; }
	}

	/** A TGA: true colour (2) or its RLE (10), 24 or 32 bit */
	static HzImage tga(byte[] b){
		try{
			if(b.length<18)return null;
			int idLen=b[0]&255,type=b[2]&255;
			int w=(b[12]&255)|(b[13]&255)<<8,h=(b[14]&255)|(b[15]&255)<<8,bits=b[16]&255,desc=b[17]&255;
			if((type!=2&&type!=10)||(bits!=24&&bits!=32)||w<=0||h<=0||w>GltfReader.MAX_TEXTURE||h>GltfReader.MAX_TEXTURE||(b[1]&255)!=0)return null;
			int bpp=bits/8,p=18+idLen;
			int[] px=new int[w*h];
			int i=0;
			while(i<w*h){
				if(type==2){ if(p+bpp>b.length)return null; px[i++]=pixel(b,p,bpp); p+=bpp; continue; }
				if(p>=b.length)return null;
				int head=b[p++]&255,count=(head&0x7f)+1;
				if((head&0x80)!=0){ if(p+bpp>b.length)return null; int c=pixel(b,p,bpp); p+=bpp; for(int k=0;k<count&&i<w*h;k++)px[i++]=c; }
				else for(int k=0;k<count&&i<w*h;k++){ if(p+bpp>b.length)return null; px[i++]=pixel(b,p,bpp); p+=bpp; }
			}
			boolean top=(desc&0x20)!=0;
			int[] argb=new int[w*h];
			for(int y=0;y<h;y++)System.arraycopy(px,(top?y:h-1-y)*w,argb,y*w,w);
			return new HzImage(w,h,argb);
		}catch(RuntimeException e){ return null; }
	}
	private static int pixel(byte[] b,int p,int bpp){
		int a=bpp==4?b[p+3]&255:255;
		return a<<24|(b[p+2]&255)<<16|(b[p+1]&255)<<8|(b[p]&255);
	}
}
