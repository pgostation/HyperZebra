import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

/**
 * Reads glTF 2.0 (3D-BASIC-SPEC-ja.md §6.2): a .glb, or a .gltf with its buffers and images embedded or beside it. The
 * default scene (or the first) becomes one mesh: every node's meshes placed by the node's transform, each glTF material a
 * slot of it, in glTF's order (a primitive without a material gets a white one after them).
 * <p>
 * Read: triangles (lists, strips and fans), POSITION, NORMAL, TANGENT, TEXCOORD_0 in any accessor type (normalised integers
 * included: KHR_mesh_quantization), sparse accessors, indices (a texture on another UV set, texCoord 1 and up, is left out:
 * it would land wrong); metallic-roughness materials with their textures,
 * alphaMode MASK (cutout), doubleSided, KHR_materials_unlit, KHR_materials_emissive_strength, KHR_texture_transform (the base
 * colour's, applied to the UVs); samplers (nearest / linear, repeat / clamp); PNG and JPEG images. Punctual lights
 * (KHR_lights_punctual) are reported with their world placement.
 * <p>
 * Skins, morph targets and animation clips are read into {@link GltfAnimation} (the mesh posed by it); cameras are reported
 * with their world placement. Not drawn but left in the file, which is kept as it came: other extensions;
 * meshopt compressed buffer views (EXT_meshopt_compression) are decoded (MeshoptDecoder); a file that requires Draco
 * compression is refused with a message saying so. Limits guard against files made to
 * exhaust memory.
 */
final class GltfReader {
	/** What an import gives */
	static final class Model {
		Render3DScene.Mesh mesh;
		/** The glTF materials' names, by slot (empty for an unnamed one) */
		final List<String> materialNames=new ArrayList<>();
		/** The picture each slot's material asked for in the OBJ's MTL (map_Kd, kept by ObjReader), by slot; empty: none */
		final List<String> textureNames=new ArrayList<>();
		final List<Light> lights=new ArrayList<>();
		/** The file's cameras, placed as in it */
		final List<Camera> cameras=new ArrayList<>();
		/** Things the file has that are kept but not shown yet */
		final List<String> notShown=new ArrayList<>();
		/** The model's node tree, skins, morph targets and clips, or null when nothing in it moves */
		GltfAnimation animation;
		/**
		 * Its expressions by name (MUSIC-VIDEO-SAMPLE-SPEC-ja.md §4.5): VRM 1.0's (aa, ih, ou, ee, oh, blink …), VRM 0.x's
		 * blend shape groups (A, I, U, E, O, Blink … by preset, else by name), then each mesh's morph targets by the names
		 * glTF's extras.targetNames gives them. Each a list of morph weights it sets: {node, target, weight 0-1}.
		 */
		final java.util.LinkedHashMap<String,List<float[]>> expressions=new java.util.LinkedHashMap<>();
	}
	/** A camera of the file: perspective (its vertical field of view, radians) or orthographic (half its height), near and far
	 *  (far 0: none given), where it is and how it is turned (looking along its -Z, as glTF's) */
	static final class Camera {
		String name; boolean orthographic; float yfov=0.8f,ymag=1,near=0.05f,far; float[] position,rotation;
	}
	static final class Light {
		String name,type; float[] color; float intensity,range; float[] position,direction;
		/** a spot light's cone, radians (glTF's defaults: 0 and π/4) */
		float innerCone=0,outerCone=(float)(Math.PI/4);
	}

	static final long MAX_FILE=512L<<20;
	static final int MAX_VERTICES=8_000_000,MAX_TRIANGLES=16_000_000,MAX_NODES=100_000,MAX_TEXTURE=8192;
	private static final java.util.Set<String> UNDERSTOOD=java.util.Set.of("KHR_materials_unlit","KHR_texture_transform",
		"KHR_mesh_quantization","KHR_lights_punctual","KHR_materials_emissive_strength","EXT_meshopt_compression");

	/** Reads files a .gltf names beside it (null: none can be read) */
	interface Files { byte[] read(String uri) throws java.io.IOException; }

	private final Map<String,Object> json;
	private final List<byte[]> buffers=new ArrayList<>();
	private final Files files;
	private final Map<Integer,Render3DScene.Texture> textures=new HashMap<>();

	/** Reads a model; IllegalArgumentException with a message for the author when the file cannot be used */
	static Model read(byte[] data,Files beside){
		if(data==null)throw new ModelError("no data");
		if(data.length>MAX_FILE)throw new ModelError("The model file is too large");
		return new GltfReader(data,beside).model();
	}

	/** Is this a glTF file (GLB magic, or JSON with an asset) */
	static boolean looksLikeGltf(byte[] b){
		if(b==null||b.length<12)return false;
		if(b[0]=='g'&&b[1]=='l'&&b[2]=='T'&&b[3]=='F')return true;
		int i=0;
		while(i<b.length&&i<64&&(b[i]==' '||b[i]=='\n'||b[i]=='\r'||b[i]=='\t'||(b[i]&0xff)==0xEF||(b[i]&0xff)==0xBB||(b[i]&0xff)==0xBF))i++;
		return i<b.length&&b[i]=='{'&&new String(b,0,Math.min(b.length,4096),StandardCharsets.UTF_8).contains("\"asset\"");
	}

	@SuppressWarnings("unchecked")
	private GltfReader(byte[] data,Files files){
		this.files=files;
		byte[] bin=null;
		String text;
		if(data.length>=12&&data[0]=='g'&&data[1]=='l'&&data[2]=='T'&&data[3]=='F'){
			int version=le32(data,4),length=le32(data,8);
			if(version!=2)throw new ModelError("Only glTF 2.0 files can be read (this is version {0})", version);
			if(length>data.length||length<20)throw new ModelError("The GLB file is cut short");
			int at=12;
			text=null;
			while(at+8<=length){
				int len=le32(data,at),type=le32(data,at+4);
				if(len<0||at+8L+len>length)throw new ModelError("The GLB file is cut short");
				if(type==0x4E4F534A&&text==null)text=new String(data,at+8,len,StandardCharsets.UTF_8);
				else if(type==0x004E4942&&bin==null)bin=java.util.Arrays.copyOfRange(data,at+8,at+8+len);
				at+=8+((len+3)&~3);
			}
			if(text==null)throw new ModelError("The GLB file has no JSON");
		}else text=new String(data,StandardCharsets.UTF_8);
		if(text.startsWith("﻿"))text=text.substring(1);
		Object parsed;
		try{ parsed=HzJson.parse(text); }catch(RuntimeException e){ throw new ModelError("The glTF JSON cannot be read: {0}", e.getMessage()); }
		if(!(parsed instanceof Map))throw new ModelError("The glTF JSON is not an object");
		json=(Map<String,Object>)parsed;
		Map<String,Object> asset=obj(json,"asset");
		String v=asset==null?null:str(asset,"version");
		if(v==null||!v.startsWith("2"))throw new ModelError("Only glTF 2.0 files can be read");
		for(Object req:list(json,"extensionsRequired")){
			String name=String.valueOf(req);
			if(!UNDERSTOOD.contains(name))throw new ModelError("This model needs {0}, which HyperZebra cannot read yet", name);
		}
		List<Object> bufs=list(json,"buffers");
		for(int i=0;i<bufs.size();i++){
			Map<String,Object> b=(Map<String,Object>)bufs.get(i);
			String uri=str(b,"uri");
			byte[] bytes;
			Map<String,Object> bext=obj(b,"extensions");
			Map<String,Object> mo=bext==null?null:obj(bext,"EXT_meshopt_compression");
			if(uri==null&&mo!=null&&Boolean.TRUE.equals(mo.get("fallback"))&&(i!=0||bin==null))bytes=new byte[0]; // (only the compressed views are read)
			else if(uri==null){
				if(i!=0||bin==null)throw new ModelError("A glTF buffer has no data");
				bytes=bin;
			}else bytes=uriBytes(uri);
			long need=(long)num(b,"byteLength",0);
			if(bytes.length<need&&bytes.length>0)throw new ModelError("A glTF buffer is shorter than it says");
			if(bytes.length<need&&!(mo!=null&&Boolean.TRUE.equals(mo.get("fallback"))))throw new ModelError("A glTF buffer is shorter than it says");
			buffers.add(bytes);
		}
	}

	private byte[] uriBytes(String uri){
		if(uri.startsWith("data:")){
			int comma=uri.indexOf(',');
			if(comma<0||!uri.substring(0,comma).endsWith(";base64"))throw new ModelError("Only base64 data URIs can be read");
			try{ return java.util.Base64.getDecoder().decode(uri.substring(comma+1)); }
			catch(IllegalArgumentException e){ throw new ModelError("A data URI is not base64"); }
		}
		if(files==null)throw new ModelError("The model refers to a file beside it: {0}", uri);
		String name=decodePercent(uri);
		if(name.contains("..")||name.startsWith("/")||name.contains(":"))throw new ModelError("The model refers to a file outside its folder: {0}", uri);
		try{
			byte[] b=files.read(name);
			if(b==null)throw new ModelError("The file beside the model is missing: {0}", name);
			return b;
		}catch(java.io.IOException e){ throw new ModelError("The file beside the model cannot be read: {0}", name); }
	}
	/** %XX escapes of a URI as UTF-8 bytes */
	private static String decodePercent(String s){
		if(s.indexOf('%')<0)return s;
		java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
		for(int i=0;i<s.length();i++){
			char c=s.charAt(i);
			if(c=='%'&&i+2<s.length()&&Character.digit(s.charAt(i+1),16)>=0&&Character.digit(s.charAt(i+2),16)>=0){
				out.write(Character.digit(s.charAt(i+1),16)*16+Character.digit(s.charAt(i+2),16)); i+=2;
			}else{ byte[] b=String.valueOf(c).getBytes(StandardCharsets.UTF_8); out.write(b,0,b.length); }
		}
		return new String(out.toByteArray(),StandardCharsets.UTF_8);
	}

	// ================================================================== the scene

	private float[] pos=new float[3*1024],nrm=new float[3*1024],uv=new float[2*1024],tan=new float[4*1024];
	private boolean anyTangents;
	private int vc;
	private int[] idx=new int[3*1024],slot=new int[1024];
	private int tc;
	private boolean needsDefaultMaterial;
	private int nodesSeen;

	static final String SECOND_UV="textures on a second UV set (TEXCOORD_1: lightmaps)";
	/** A material's texture was on a UV set past the first (left out) */
	private boolean secondUv;

	@SuppressWarnings("unchecked")
	private Model model(){
		Model m=new Model();
		boolean morphs=false;
		for(Object me:list(json,"meshes"))for(Object pr:list((Map<String,Object>)me,"primitives"))if(!list((Map<String,Object>)pr,"targets").isEmpty())morphs=true;
		if(morphs||!list(json,"animations").isEmpty()||!list(json,"skins").isEmpty()){
			rig=new GltfAnimation();
			for(int i=0;i<list(json,"nodes").size();i++)rig.nodes.add(new GltfAnimation.Joint());
		}
		List<Object> scenes=list(json,"scenes");
		List<Object> roots=new ArrayList<>();
		if(!scenes.isEmpty()){
			int s=(int)num(json,"scene",0);
			if(s<0||s>=scenes.size())s=0;
			roots=list((Map<String,Object>)scenes.get(s),"nodes");
		}else{
			// no scene: every node that is no one's child
			List<Object> nodes=list(json,"nodes");
			java.util.Set<Integer> children=new java.util.HashSet<>();
			for(Object n:nodes)for(Object c:list((Map<String,Object>)n,"children"))children.add(((Number)c).intValue());
			for(int i=0;i<nodes.size();i++)if(!children.contains(i))roots.add((double)i);
		}
		for(Object r:roots)node(((Number)r).intValue(),-1,Math3D.identity(),0,m,new java.util.HashSet<>());
		List<Object> mats=list(json,"materials");
		Render3DScene.Mesh mesh=new Render3DScene.Mesh(java.util.Arrays.copyOf(pos,vc*3),java.util.Arrays.copyOf(nrm,vc*3),
			java.util.Arrays.copyOf(uv,vc*2),java.util.Arrays.copyOf(idx,tc*3),java.util.Arrays.copyOf(slot,tc));
		if(anyTangents)mesh.tangents=java.util.Arrays.copyOf(tan,vc*4);
		for(int i=0;i<mats.size();i++){
			Map<String,Object> mj=(Map<String,Object>)mats.get(i);
			mesh.slots.add(material(mj));
			if(secondUv&&!m.notShown.contains(SECOND_UV))m.notShown.add(SECOND_UV);
			String name=str(mj,"name");
			m.materialNames.add(name==null?"":name);
			Map<String,Object> ex=obj(mj,"extras"),phong=ex==null?null:obj(ex,"HZ_phong");
			String map=phong==null?null:str(phong,"map_Kd");
			m.textureNames.add(map==null?"":map);
		}
		if(needsDefaultMaterial){ mesh.slots.add(new Render3DScene.Material()); m.materialNames.add(""); m.textureNames.add(""); }
		m.mesh=mesh;
		if(rig!=null){
			skins(); clips();
			if(rig.restNeedsPose())rig.pose(-1,0,mesh); // skins and morph weights at rest: how the file means it to look
			m.animation=rig;
			expressions(m);
		}
		return m;
	}

	/** The nodes that show each mesh (by mesh number), as the scene placed them */
	private final Map<Integer,List<Integer>> meshNodes=new java.util.HashMap<>();
	/** Model.expressions: VRM 1.0's, VRM 0.x's, then the meshes' target names */
	@SuppressWarnings("unchecked")
	private void expressions(Model m){
		Map<String,Object> ext=obj(json,"extensions");
		Map<String,Object> v1=ext==null?null:obj(ext,"VRMC_vrm"),exs=v1==null?null:obj(v1,"expressions");
		if(exs!=null)for(String group:new String[]{"preset","custom"}){
			Map<String,Object> named=obj(exs,group);
			if(named!=null)for(Map.Entry<String,Object> e:named.entrySet()){
				if(!(e.getValue() instanceof Map))continue;
				for(Object b:list((Map<String,Object>)e.getValue(),"morphTargetBinds"))if(b instanceof Map){
					Map<String,Object> bind=(Map<String,Object>)b;
					bind(m,e.getKey(),(int)num(bind,"node",-1),(int)num(bind,"index",-1),(float)num(bind,"weight",1));
				}
			}
		}
		Map<String,Object> v0=ext==null?null:obj(ext,"VRM"),master=v0==null?null:obj(v0,"blendShapeMaster");
		if(master!=null)for(Object g:list(master,"blendShapeGroups"))if(g instanceof Map){
			Map<String,Object> group=(Map<String,Object>)g;
			String preset=str(group,"presetName"),name=preset==null||preset.isEmpty()||preset.equals("unknown")?str(group,"name"):preset;
			if(name==null||name.isEmpty())continue;
			for(Object b:list(group,"binds"))if(b instanceof Map){
				Map<String,Object> bind=(Map<String,Object>)b;
				for(int node:meshNodes.getOrDefault((int)num(bind,"mesh",-1),List.of()))
					bind(m,name,node,(int)num(bind,"index",-1),(float)(num(bind,"weight",100)/100));
			}
		}
		List<Object> meshes=list(json,"meshes");
		for(Map.Entry<Integer,List<Integer>> e:new java.util.TreeMap<>(meshNodes).entrySet()){
			Map<String,Object> mj=(Map<String,Object>)meshes.get(e.getKey()),ex=obj(mj,"extras");
			List<Object> names=ex==null?List.of():list(ex,"targetNames");
			if(names.isEmpty())for(Object p:list(mj,"primitives")){
				Map<String,Object> pex=p instanceof Map?obj((Map<String,Object>)p,"extras"):null;
				if(pex!=null&&!list(pex,"targetNames").isEmpty()){ names=list(pex,"targetNames"); break; }
			}
			for(int i=0;i<names.size();i++)if(names.get(i) instanceof String name&&!name.isEmpty())
				for(int node:e.getValue())bind(m,name,node,i,1);
		}
	}
	private void bind(Model m,String name,int node,int index,float weight){
		if(node<0||node>=rig.nodes.size()||rig.nodes.get(node).weights==null||index<0||index>=rig.nodes.get(node).weights.length)return;
		if(m.expressions.size()>=1024&&!m.expressions.containsKey(name))return;
		m.expressions.computeIfAbsent(name,k->new ArrayList<>()).add(new float[]{node,index,Math.max(0,Math.min(1,weight))});
	}

	@SuppressWarnings("unchecked")
	private void node(int index,int parentIndex,float[] parent,int depth,Model m,java.util.Set<Integer> path){
		List<Object> nodes=list(json,"nodes");
		if(index<0||index>=nodes.size())throw new ModelError("A glTF node number is out of range");
		if(depth>256||!path.add(index))throw new ModelError("The glTF nodes loop");
		if(++nodesSeen>MAX_NODES)throw new ModelError("The model has too many nodes");
		Map<String,Object> n=(Map<String,Object>)nodes.get(index);
		float[] local;
		List<Object> matrix=list(n,"matrix");
		if(matrix.size()==16){ local=new float[16]; for(int i=0;i<16;i++)local[i]=((Number)matrix.get(i)).floatValue(); }
		else{
			float[] t=floats(list(n,"translation"),new float[]{0,0,0});
			float[] r=floats(list(n,"rotation"),new float[]{0,0,0,1});
			float[] s=floats(list(n,"scale"),new float[]{1,1,1});
			local=Math3D.trs(t,Math3D.quatNormalize(r),s);
		}
		float[] world=Math3D.mul(parent,local);
		if(rig!=null&&!placed.get(index)){ placed.set(index);
			GltfAnimation.Joint j=rig.nodes.get(index);
			j.parent=parentIndex;
			if(matrix.size()==16)j.matrix=local;
			else{ j.t=floats(list(n,"translation"),new float[]{0,0,0}); j.r=Math3D.quatNormalize(floats(list(n,"rotation"),new float[]{0,0,0,1})); j.s=floats(list(n,"scale"),new float[]{1,1,1}); }
			rig.order.add(index);
		}
		if(n.containsKey("mesh"))mesh((int)num(n,"mesh",-1),world,index,n.containsKey("skin")?(int)num(n,"skin",-1):-1,n);
		Map<String,Object> ext=obj(n,"extensions");
		Map<String,Object> lp=ext==null?null:obj(ext,"KHR_lights_punctual");
		if(lp!=null)light((int)num(lp,"light",-1),world,m);
		if(n.containsKey("camera"))camera((int)num(n,"camera",-1),world,m);
		for(Object c:list(n,"children"))node(((Number)c).intValue(),index,world,depth+1,m,path);
		path.remove(index);
	}

	@SuppressWarnings("unchecked")
	private void camera(int index,float[] world,Model m){
		List<Object> cams=list(json,"cameras");
		if(index<0||index>=cams.size())return;
		Map<String,Object> c=(Map<String,Object>)cams.get(index);
		Camera out=new Camera();
		out.name=str(c,"name");
		out.orthographic="orthographic".equals(str(c,"type"));
		Map<String,Object> o=obj(c,out.orthographic?"orthographic":"perspective");
		if(o!=null){
			if(out.orthographic)out.ymag=(float)Math.abs(num(o,"ymag",1));
			else out.yfov=(float)num(o,"yfov",0.8);
			out.near=(float)num(o,"znear",0.05);
			out.far=(float)num(o,"zfar",0);
		}
		out.position=Math3D.transformPoint(world,0,0,0);
		float[] x={world[0],world[1],world[2]},y={world[4],world[5],world[6]},z={world[8],world[9],world[10]};
		for(float[] a:new float[][]{x,y,z}){ float l=(float)Math.sqrt(a[0]*a[0]+a[1]*a[1]+a[2]*a[2]); if(l>0){ a[0]/=l; a[1]/=l; a[2]/=l; } }
		out.rotation=Math3D.quatFromBasis(x[0],x[1],x[2],y[0],y[1],y[2],z[0],z[1],z[2]);
		m.cameras.add(out);
	}

	@SuppressWarnings("unchecked")
	private void light(int index,float[] world,Model m){
		Map<String,Object> ext=obj(json,"extensions");
		Map<String,Object> lp=ext==null?null:obj(ext,"KHR_lights_punctual");
		List<Object> lights=lp==null?List.of():list(lp,"lights");
		if(index<0||index>=lights.size())return;
		Map<String,Object> l=(Map<String,Object>)lights.get(index);
		Light out=new Light();
		out.name=str(l,"name"); out.type=String.valueOf(str(l,"type"));
		out.color=floats(list(l,"color"),new float[]{1,1,1});
		out.intensity=(float)num(l,"intensity",1); out.range=(float)num(l,"range",0);
		Map<String,Object> spot=obj(l,"spot");
		if(spot!=null){ out.innerCone=(float)num(spot,"innerConeAngle",0); out.outerCone=(float)num(spot,"outerConeAngle",Math.PI/4); }
		out.position=Math3D.transformPoint(world,0,0,0);
		float dx=-world[8],dy=-world[9],dz=-world[10];
		float len=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
		out.direction=len>0?new float[]{dx/len,dy/len,dz/len}:new float[]{0,0,-1};
		m.lights.add(out);
	}

	@SuppressWarnings("unchecked")
	private void mesh(int index,float[] world,int nodeIndex,int skin,Map<String,Object> node){
		List<Object> meshes=list(json,"meshes");
		if(index<0||index>=meshes.size())throw new ModelError("A glTF mesh number is out of range");
		Map<String,Object> meshJson=(Map<String,Object>)meshes.get(index);
		List<Integer> showing=meshNodes.computeIfAbsent(index,k->new ArrayList<>());
		if(!showing.contains(nodeIndex))showing.add(nodeIndex);
		if(rig!=null&&rig.nodes.get(nodeIndex).weights==null){
			int targets=0;
			for(Object p:list(meshJson,"primitives"))targets=Math.max(targets,list((Map<String,Object>)p,"targets").size());
			if(targets>0){
				float[] w=new float[targets];
				List<Object> given=!list(node,"weights").isEmpty()?list(node,"weights"):list(meshJson,"weights");
				for(int i=0;i<targets&&i<given.size();i++)if(given.get(i) instanceof Number x)w[i]=x.floatValue();
				rig.nodes.get(nodeIndex).weights=w;
			}
		}
		float[] nm=Math3D.normalMatrix(world);
		boolean mirrored=det3(world)<0;
		int materials=list(json,"materials").size();
		for(Object p:list(meshJson,"primitives")){
			Map<String,Object> prim=(Map<String,Object>)p;
			int mode=(int)num(prim,"mode",4);
			if(mode<4||mode>6)continue; // points and lines are not drawn
			Map<String,Object> attr=obj(prim,"attributes");
			if(attr==null||!attr.containsKey("POSITION"))continue;
			float[] p3=accessor((int)num(attr,"POSITION",-1),3);
			int n=p3.length/3;
			if((long)vc+n>MAX_VERTICES)throw new ModelError("The model has too many vertices");
			float[] n3=attr.containsKey("NORMAL")?accessor((int)num(attr,"NORMAL",-1),3):null;
			float[] t2=attr.containsKey("TEXCOORD_0")?accessor((int)num(attr,"TEXCOORD_0",-1),2):null;
			float[] t4=attr.containsKey("TANGENT")?accessor((int)num(attr,"TANGENT",-1),4):null;
			if(n3!=null&&n3.length/3!=n||t2!=null&&t2.length/2!=n||t4!=null&&t4.length/4!=n)throw new ModelError("A glTF primitive's attributes differ in count");
			int mat=prim.containsKey("material")?(int)num(prim,"material",-1):-1;
			if(mat<0||mat>=materials){ mat=materials; needsDefaultMaterial=true; }
			float[] uvTransform=t2!=null&&mat<materials?textureTransform(mat):null;
			// indices, made into a triangle list
			int[] raw;
			if(prim.containsKey("indices")){
				float[] f=accessor((int)num(prim,"indices",-1),1);
				raw=new int[f.length];
				for(int i=0;i<f.length;i++){ raw[i]=(int)f[i]; if(raw[i]<0||raw[i]>=n)throw new ModelError("A glTF index is out of range"); }
			}else{ raw=new int[n]; for(int i=0;i<n;i++)raw[i]=i; }
			int[] tris=triangles(raw,mode);
			// vertices into world space
			ensureVertices(vc+n);
			if(t4!=null&&!anyTangents)anyTangents=true;
			for(int i=0;i<n;i++){
				float[] w=Math3D.transformPoint(world,p3[i*3],p3[i*3+1],p3[i*3+2]);
				int o=vc+i;
				pos[o*3]=w[0]; pos[o*3+1]=w[1]; pos[o*3+2]=w[2];
				if(n3!=null){
					float a=n3[i*3],b=n3[i*3+1],c=n3[i*3+2];
					float x=nm[0]*a+nm[4]*b+nm[8]*c,y=nm[1]*a+nm[5]*b+nm[9]*c,z=nm[2]*a+nm[6]*b+nm[10]*c;
					float l=(float)Math.sqrt(x*x+y*y+z*z);
					if(l>0){ x/=l; y/=l; z/=l; }
					nrm[o*3]=x; nrm[o*3+1]=y; nrm[o*3+2]=z;
				}else{ nrm[o*3]=Float.NaN; } // made from the faces below
				float u=t2!=null?t2[i*2]:0,v=t2!=null?t2[i*2+1]:0;
				if(uvTransform!=null){ float u2=uvTransform[0]*u+uvTransform[2]*v+uvTransform[4],v2=uvTransform[1]*u+uvTransform[3]*v+uvTransform[5]; u=u2; v=v2; }
				uv[o*2]=u; uv[o*2+1]=v;
				if(t4!=null){
					float a=t4[i*4],b=t4[i*4+1],c=t4[i*4+2];
					tan[o*4]=world[0]*a+world[4]*b+world[8]*c; tan[o*4+1]=world[1]*a+world[5]*b+world[9]*c; tan[o*4+2]=world[2]*a+world[6]*b+world[10]*c;
					tan[o*4+3]=t4[i*4+3]*(mirrored?-1:1);
				}
			}
			if((long)tc+tris.length/3>MAX_TRIANGLES)throw new ModelError("The model has too many triangles");
			ensureTriangles(tc+tris.length/3);
			for(int t=0;t<tris.length;t+=3){
				int a=tris[t],b=tris[t+1],c=tris[t+2];
				if(mirrored){ int x=b; b=c; c=x; }
				idx[tc*3]=vc+a; idx[tc*3+1]=vc+b; idx[tc*3+2]=vc+c;
				slot[tc]=mat;
				tc++;
			}
			if(n3==null)faceNormals(vc,n,tc-tris.length/3,tc);
			if(rig!=null)piece(prim,attr,nodeIndex,skin,n,p3,n3,t4,tc-tris.length/3,tc);
			vc+=n;
		}
	}

	// ================================================================== what moves (GltfAnimation)

	private GltfAnimation rig;
	private final java.util.BitSet placed=new java.util.BitSet();

	@SuppressWarnings("unchecked")
	private void piece(Map<String,Object> prim,Map<String,Object> attr,int node,int skin,int n,float[] p3,float[] n3,float[] t4,int firstTri,int endTri){
		GltfAnimation.Piece pc=new GltfAnimation.Piece();
		pc.node=node; pc.firstVertex=vc; pc.count=n; pc.firstTriangle=firstTri; pc.endTriangle=endTri;
		pc.pos=p3; pc.nrm=n3!=null?n3:new float[n*3]; pc.faceNormals=n3==null; pc.tan=t4;
		List<Object> targets=list(prim,"targets");
		if(!targets.isEmpty()){
			int k=targets.size();
			pc.dPos=new float[k][]; pc.dNrm=new float[k][]; pc.dTan=new float[k][];
			for(int i=0;i<k;i++){
				Map<String,Object> tg=(Map<String,Object>)targets.get(i);
				if(tg.containsKey("POSITION"))pc.dPos[i]=sized(accessor((int)num(tg,"POSITION",-1),3),n*3);
				if(tg.containsKey("NORMAL"))pc.dNrm[i]=sized(accessor((int)num(tg,"NORMAL",-1),3),n*3);
				if(tg.containsKey("TANGENT"))pc.dTan[i]=sized(accessor((int)num(tg,"TANGENT",-1),3),n*3);
			}
		}
		if(skin>=0&&attr.containsKey("JOINTS_0")&&attr.containsKey("WEIGHTS_0")){
			// four joints for each JOINTS_n / WEIGHTS_n pair the file gives (JOINTS_1 …: eight or more a vertex)
			int sets=0;
			while(sets<8&&attr.containsKey("JOINTS_"+sets)&&attr.containsKey("WEIGHTS_"+sets))sets++;
			int per=4*sets;
			pc.joints=new int[n*per]; pc.jointWeights=new float[n*per]; pc.influences=per;
			for(int k=0;k<sets;k++){
				float[] j=sized(accessor((int)num(attr,"JOINTS_"+k,-1),4),n*4),wt=sized(accessor((int)num(attr,"WEIGHTS_"+k,-1),4),n*4);
				for(int v=0;v<n;v++)for(int e=0;e<4;e++){ pc.joints[v*per+4*k+e]=(int)j[v*4+e]; pc.jointWeights[v*per+4*k+e]=wt[v*4+e]; }
			}
			pc.skin=skin;
		}
		rig.pieces.add(pc);
	}
	private static float[] sized(float[] a,int want){
		if(a.length!=want)throw new ModelError("A glTF primitive's attributes differ in count");
		return a;
	}

	@SuppressWarnings("unchecked")
	private void skins(){
		int nodes=rig.nodes.size();
		for(Object o:list(json,"skins")){
			Map<String,Object> sj=(Map<String,Object>)o;
			GltfAnimation.Skin sk=new GltfAnimation.Skin();
			List<Object> joints=list(sj,"joints");
			sk.joints=new int[joints.size()];
			for(int i=0;i<sk.joints.length;i++){
				int jn=joints.get(i) instanceof Number x?x.intValue():-1;
				if(jn<0||jn>=nodes)throw new ModelError("A glTF skin's joint is out of range");
				sk.joints[i]=jn;
			}
			sk.inverseBind=new float[sk.joints.length][];
			float[] ibm=sj.containsKey("inverseBindMatrices")?accessor((int)num(sj,"inverseBindMatrices",-1),16):null;
			if(ibm!=null&&ibm.length<sk.joints.length*16)throw new ModelError("A glTF skin has too few inverse bind matrices");
			for(int i=0;i<sk.joints.length;i++)sk.inverseBind[i]=ibm==null?Math3D.identity():java.util.Arrays.copyOfRange(ibm,i*16,i*16+16);
			rig.skins.add(sk);
		}
	}

	@SuppressWarnings("unchecked")
	private void clips(){
		List<Object> anims=list(json,"animations");
		for(int a=0;a<anims.size();a++){
			Map<String,Object> aj=(Map<String,Object>)anims.get(a);
			GltfAnimation.Clip clip=new GltfAnimation.Clip();
			String name=str(aj,"name");
			clip.name=name==null||name.trim().isEmpty()?"Animation "+(a+1):name;
			List<Object> samplers=list(aj,"samplers");
			for(Object co:list(aj,"channels")){
				Map<String,Object> cj=(Map<String,Object>)co;
				Map<String,Object> target=obj(cj,"target");
				if(target==null||!target.containsKey("node"))continue;
				int node=(int)num(target,"node",-1);
				if(node<0||node>=rig.nodes.size())continue;
				String path=String.valueOf(str(target,"path"));
				int pathCode=switch(path){ case "translation"->GltfAnimation.TRANSLATION; case "rotation"->GltfAnimation.ROTATION; case "scale"->GltfAnimation.SCALE; case "weights"->GltfAnimation.WEIGHTS; default->-1; };
				if(pathCode<0)continue;
				int si=(int)num(cj,"sampler",-1);
				if(si<0||si>=samplers.size())continue;
				Map<String,Object> sj=(Map<String,Object>)samplers.get(si);
				GltfAnimation.Channel c=new GltfAnimation.Channel();
				c.node=node; c.path=pathCode;
				String interp=String.valueOf(str(sj,"interpolation"));
				c.interpolation=interp.equals("STEP")?GltfAnimation.STEP:interp.equals("CUBICSPLINE")?GltfAnimation.CUBIC:GltfAnimation.LINEAR;
				c.times=accessor((int)num(sj,"input",-1),1);
				float[] weights=rig.nodes.get(node).weights;
				c.width=switch(pathCode){ case GltfAnimation.ROTATION->4; case GltfAnimation.WEIGHTS->weights==null?0:weights.length; default->3; };
				if(c.width==0)continue;
				c.values=accessor((int)num(sj,"output",-1),pathCode==GltfAnimation.WEIGHTS?1:c.width);
				int per=c.width*(c.interpolation==GltfAnimation.CUBIC?3:1);
				if(c.values.length<(long)c.times.length*per)throw new ModelError("A glTF animation has too few values");
				for(int i=1;i<c.times.length;i++)if(c.times[i]<c.times[i-1])throw new ModelError("A glTF animation's times go back");
				if(c.times.length>0)clip.duration=Math.max(clip.duration,c.times[c.times.length-1]);
				clip.channels.add(c);
			}
			rig.clips.add(clip);
		}
	}

	/** glTF: without normals, flat ones (each vertex gets the normal of the faces it is in) */
	private void faceNormals(int firstVertex,int count,int firstTri,int endTri){
		for(int i=firstVertex;i<firstVertex+count;i++){ nrm[i*3]=0; nrm[i*3+1]=0; nrm[i*3+2]=0; }
		for(int t=firstTri;t<endTri;t++){
			int a=idx[t*3]*3,b=idx[t*3+1]*3,c=idx[t*3+2]*3;
			float ux=pos[b]-pos[a],uy=pos[b+1]-pos[a+1],uz=pos[b+2]-pos[a+2],vx=pos[c]-pos[a],vy=pos[c+1]-pos[a+1],vz=pos[c+2]-pos[a+2];
			float x=uy*vz-uz*vy,y=uz*vx-ux*vz,z=ux*vy-uy*vx;
			for(int v:new int[]{a,b,c}){ nrm[v]+=x; nrm[v+1]+=y; nrm[v+2]+=z; }
		}
		for(int i=firstVertex;i<firstVertex+count;i++){
			float x=nrm[i*3],y=nrm[i*3+1],z=nrm[i*3+2],l=(float)Math.sqrt(x*x+y*y+z*z);
			if(l>0){ nrm[i*3]=x/l; nrm[i*3+1]=y/l; nrm[i*3+2]=z/l; } else nrm[i*3+1]=1;
		}
	}

	private static int[] triangles(int[] raw,int mode){
		if(mode==4){ return raw.length%3==0?raw:java.util.Arrays.copyOf(raw,raw.length-raw.length%3); }
		int n=Math.max(0,raw.length-2);
		int[] out=new int[n*3];
		for(int i=0;i<n;i++){
			if(mode==5){ // strip: every other one turned round
				if((i&1)==0){ out[i*3]=raw[i]; out[i*3+1]=raw[i+1]; out[i*3+2]=raw[i+2]; }
				else{ out[i*3]=raw[i+1]; out[i*3+1]=raw[i]; out[i*3+2]=raw[i+2]; }
			}else{ out[i*3]=raw[0]; out[i*3+1]=raw[i+1]; out[i*3+2]=raw[i+2]; } // fan
		}
		return out;
	}

	private void ensureVertices(int n){
		if(n*3<=pos.length)return;
		int cap=Math.max(n,pos.length/3*2);
		pos=java.util.Arrays.copyOf(pos,cap*3); nrm=java.util.Arrays.copyOf(nrm,cap*3); uv=java.util.Arrays.copyOf(uv,cap*2); tan=java.util.Arrays.copyOf(tan,cap*4);
	}
	private void ensureTriangles(int n){
		if(n<=slot.length)return;
		int cap=Math.max(n,slot.length*2);
		idx=java.util.Arrays.copyOf(idx,cap*3); slot=java.util.Arrays.copyOf(slot,cap);
	}

	// ================================================================== accessors

	/** An accessor's values as floats (normalised integers to 0..1 / -1..1), checking it has `components` per element */
	@SuppressWarnings("unchecked")
	private float[] accessor(int index,int components){
		List<Object> accessors=list(json,"accessors");
		if(index<0||index>=accessors.size())throw new ModelError("A glTF accessor number is out of range");
		Map<String,Object> a=(Map<String,Object>)accessors.get(index);
		int count=(int)num(a,"count",0);
		int per=switch(String.valueOf(str(a,"type"))){ case "SCALAR"->1; case "VEC2"->2; case "VEC3"->3; case "VEC4"->4; case "MAT2"->4; case "MAT3"->9; case "MAT4"->16; default->0; };
		if(per!=components)throw new ModelError("A glTF accessor has the wrong type");
		if(count<0||(long)count*per>MAX_VERTICES*4L)throw new ModelError("A glTF accessor is too large");
		int ct=(int)num(a,"componentType",0);
		boolean normalized=Boolean.TRUE.equals(a.get("normalized"));
		float[] out=new float[count*per];
		if(a.containsKey("bufferView"))readView((int)num(a,"bufferView",-1),(int)num(a,"byteOffset",0),ct,normalized,count,per,out,null);
		Map<String,Object> sparse=obj(a,"sparse");
		if(sparse!=null){
			int sc=(int)num(sparse,"count",0);
			Map<String,Object> si=obj(sparse,"indices"),sv=obj(sparse,"values");
			if(si==null||sv==null||sc<0||sc>count)throw new ModelError("A glTF sparse accessor is broken");
			float[] where=new float[sc],values=new float[sc*per];
			readView((int)num(si,"bufferView",-1),(int)num(si,"byteOffset",0),(int)num(si,"componentType",0),false,sc,1,where,null);
			readView((int)num(sv,"bufferView",-1),(int)num(sv,"byteOffset",0),ct,normalized,sc,per,values,null);
			for(int i=0;i<sc;i++){
				int at=(int)where[i];
				if(at<0||at>=count)throw new ModelError("A glTF sparse index is out of range");
				System.arraycopy(values,i*per,out,at*per,per);
			}
		}
		return out;
	}

	/** buffer views compressed by meshopt (EXT_meshopt_compression), decoded once each */
	private final Map<Integer,byte[]> unpackedViews=new HashMap<>();
	private byte[] meshopt(int view,Map<String,Object> v){
		Map<String,Object> ext=obj(v,"extensions");
		Map<String,Object> mo=ext==null?null:obj(ext,"EXT_meshopt_compression");
		if(mo==null)return null;
		byte[] done=unpackedViews.get(view);
		if(done!=null)return done;
		int buf=(int)num(mo,"buffer",-1);
		if(buf<0||buf>=buffers.size())throw new ModelError("A glTF buffer number is out of range");
		long count=(long)num(mo,"count",0),stride=(long)num(mo,"byteStride",0);
		if(count<0||stride<=0||count*stride>MAX_FILE)throw new ModelError("A compressed glTF buffer view is too large");
		byte[] d=MeshoptDecoder.decode(buffers.get(buf),(int)num(mo,"byteOffset",0),(int)num(mo,"byteLength",0),(int)count,(int)stride,str(mo,"mode"),str(mo,"filter"));
		unpackedViews.put(view,d);
		return d;
	}

	@SuppressWarnings("unchecked")
	private void readView(int view,int offset,int ct,boolean normalized,int count,int per,float[] out,Object unused){
		List<Object> views=list(json,"bufferViews");
		if(view<0||view>=views.size())throw new ModelError("A glTF bufferView number is out of range");
		Map<String,Object> v=(Map<String,Object>)views.get(view);
		int buf=(int)num(v,"buffer",-1);
		if(buf<0||buf>=buffers.size())throw new ModelError("A glTF buffer number is out of range");
		byte[] b=buffers.get(buf);
		long start=(long)num(v,"byteOffset",0)+offset;
		long viewEnd=(long)num(v,"byteOffset",0)+(long)num(v,"byteLength",0);
		byte[] unpacked=meshopt(view,v);
		if(unpacked!=null){ b=unpacked; start=offset; viewEnd=unpacked.length; }
		int size=switch(ct){ case 5120,5121->1; case 5122,5123->2; case 5125,5126->4; default->0; };
		if(size==0)throw new ModelError("A glTF accessor has an unknown component type");
		int stride=(int)num(v,"byteStride",0);
		if(stride==0)stride=size*per;
		if(count>0&&(start<0||start+(long)(count-1)*stride+(long)size*per>Math.min(viewEnd,b.length)))throw new ModelError("A glTF accessor reaches past its buffer");
		for(int i=0;i<count;i++){
			int at=(int)(start+(long)i*stride);
			for(int k=0;k<per;k++){
				int p=at+k*size;
				float f;
				switch(ct){
					case 5126->f=Float.intBitsToFloat(le32(b,p));
					case 5125->f=(float)(le32(b,p)&0xffffffffL);
					case 5123->{ int x=(b[p]&255)|(b[p+1]&255)<<8; f=normalized?x/65535f:x; }
					case 5122->{ int x=(short)((b[p]&255)|(b[p+1]&255)<<8); f=normalized?Math.max(x/32767f,-1):x; }
					case 5121->{ int x=b[p]&255; f=normalized?x/255f:x; }
					default->{ int x=b[p]; f=normalized?Math.max(x/127f,-1):x; }
				}
				if(!Float.isFinite(f))throw new ModelError("A glTF accessor holds a number that is not finite");
				out[i*per+k]=f;
			}
		}
	}

	// ================================================================== materials

	@SuppressWarnings("unchecked")
	private Render3DScene.Material material(Map<String,Object> mj){
		Render3DScene.Material m=new Render3DScene.Material();
		Map<String,Object> pbr=obj(mj,"pbrMetallicRoughness");
		if(pbr!=null){
			m.baseColor=floats(list(pbr,"baseColorFactor"),new float[]{1,1,1,1});
			m.metallic=(float)num(pbr,"metallicFactor",1);
			m.roughness=(float)num(pbr,"roughnessFactor",1);
			m.baseTexture=texture(obj(pbr,"baseColorTexture"));
			m.metallicRoughnessTexture=texture(obj(pbr,"metallicRoughnessTexture"));
		}else{ m.metallic=1; m.roughness=1; }
		Map<String,Object> nt=obj(mj,"normalTexture");
		m.normalTexture=texture(nt);
		if(nt!=null)m.normalScale=(float)num(nt,"scale",1);
		Map<String,Object> ot=obj(mj,"occlusionTexture");
		m.occlusionTexture=texture(ot);
		if(ot!=null)m.occlusionStrength=(float)num(ot,"strength",1);
		m.emissive=floats(list(mj,"emissiveFactor"),new float[]{0,0,0});
		m.emissiveTexture=texture(obj(mj,"emissiveTexture"));
		Map<String,Object> ext=obj(mj,"extensions");
		if(ext!=null){
			if(ext.containsKey("KHR_materials_unlit"))m.unlit=true;
			Map<String,Object> es=obj(ext,"KHR_materials_emissive_strength");
			if(es!=null){ float k=(float)num(es,"emissiveStrength",1); for(int i=0;i<3;i++)m.emissive[i]*=k; }
		}
		String mode=str(mj,"alphaMode");
		if("MASK".equals(mode)){ m.cutout=true; m.cutoff=(float)num(mj,"alphaCutoff",0.5); }
		else if("BLEND".equals(mode))m.blend=true;
		m.doubleSided=Boolean.TRUE.equals(mj.get("doubleSided"));
		return m;
	}

	/** The base colour texture's KHR_texture_transform as a 2x3 matrix (a b c d e f: u' = a u + c v + e), or null */
	@SuppressWarnings("unchecked")
	private float[] textureTransform(int material){
		Map<String,Object> mj=(Map<String,Object>)list(json,"materials").get(material);
		Map<String,Object> pbr=obj(mj,"pbrMetallicRoughness");
		Map<String,Object> info=pbr==null?null:obj(pbr,"baseColorTexture");
		Map<String,Object> ext=info==null?null:obj(info,"extensions");
		Map<String,Object> tt=ext==null?null:obj(ext,"KHR_texture_transform");
		if(tt==null)return null;
		float[] o=floats(list(tt,"offset"),new float[]{0,0}),s=floats(list(tt,"scale"),new float[]{1,1});
		float r=(float)num(tt,"rotation",0),c=(float)Math.cos(r),sn=(float)Math.sin(r);
		// translation · rotation · scale, as the extension defines it
		return new float[]{c*s[0],-sn*s[0],sn*s[1],c*s[1],o[0],o[1]};
	}

	@SuppressWarnings("unchecked")
	private Render3DScene.Texture texture(Map<String,Object> info){
		if(info==null)return null;
		int index=(int)num(info,"index",-1);
		List<Object> texs=list(json,"textures");
		if(index<0||index>=texs.size())return null;
		// only the first UV set is read: a texture laid on another (a lightmap or AO baked on TEXCOORD_1) would land wrong,
		// so it is left out (3D-RPG-SAMPLE-SPEC-ja.md §4.7: bake light into the base colour on the first UVs)
		if((int)num(info,"texCoord",0)!=0){ secondUv=true; return null; }
		if(textures.containsKey(index))return textures.get(index);
		Map<String,Object> t=(Map<String,Object>)texs.get(index);
		int source=(int)num(t,"source",-1);
		List<Object> images=list(json,"images");
		Render3DScene.Texture out=null;
		if(source>=0&&source<images.size()){
			Map<String,Object> img=(Map<String,Object>)images.get(source);
			byte[] bytes;
			if(img.containsKey("bufferView")){
				List<Object> views=list(json,"bufferViews");
				int vi=(int)num(img,"bufferView",-1);
				if(vi<0||vi>=views.size())throw new ModelError("A glTF image's bufferView is out of range");
				Map<String,Object> v=(Map<String,Object>)views.get(vi);
				int buf=(int)num(v,"buffer",-1);
				if(buf<0||buf>=buffers.size())throw new ModelError("A glTF buffer number is out of range");
				long off=(long)num(v,"byteOffset",0),len=(long)num(v,"byteLength",0);
				byte[] b=buffers.get(buf);
				if(off<0||len<0||off+len>b.length)throw new ModelError("A glTF image reaches past its buffer");
				bytes=java.util.Arrays.copyOfRange(b,(int)off,(int)(off+len));
			}else{
				String uri=str(img,"uri");
				bytes=uri==null?null:uriBytes(uri);
			}
			HzImage decoded=bytes==null?null:PlayerUiHost.decodeImageData(bytes);
			if(decoded!=null){
				if(decoded.width>MAX_TEXTURE||decoded.height>MAX_TEXTURE)throw new ModelError("A texture of the model is larger than {0} pixels", MAX_TEXTURE);
				out=new Render3DScene.Texture(decoded.width,decoded.height,decoded.argb);
				List<Object> samplers=list(json,"samplers");
				int si=(int)num(t,"sampler",-1);
				if(si>=0&&si<samplers.size()){
					Map<String,Object> s=(Map<String,Object>)samplers.get(si);
					out.smooth=(int)num(s,"magFilter",9729)!=9728;
					out.repeat=!((int)num(s,"wrapS",10497)==33071&&(int)num(s,"wrapT",10497)==33071);
				}
			}
		}
		textures.put(index,out);
		return out;
	}

	// ================================================================== JSON helpers

	@SuppressWarnings("unchecked")
	private static Map<String,Object> obj(Map<String,Object> m,String key){ Object v=m.get(key); return v instanceof Map?(Map<String,Object>)v:null; }
	@SuppressWarnings("unchecked")
	private static List<Object> list(Map<String,Object> m,String key){ Object v=m.get(key); return v instanceof List?(List<Object>)v:List.of(); }
	private static String str(Map<String,Object> m,String key){ Object v=m.get(key); return v instanceof String?(String)v:null; }
	private static double num(Map<String,Object> m,String key,double fallback){ Object v=m.get(key); return v instanceof Number&&Double.isFinite(((Number)v).doubleValue())?((Number)v).doubleValue():fallback; }
	private static float[] floats(List<Object> l,float[] fallback){
		if(l.size()!=fallback.length)return fallback.clone();
		float[] out=new float[l.size()];
		for(int i=0;i<out.length;i++){ Object v=l.get(i); if(!(v instanceof Number))return fallback.clone(); out[i]=((Number)v).floatValue(); }
		return out;
	}
	private static int le32(byte[] b,int i){ return (b[i]&255)|(b[i+1]&255)<<8|(b[i+2]&255)<<16|(b[i+3]&255)<<24; }
	private static float det3(float[] m){ return m[0]*(m[5]*m[10]-m[9]*m[6])-m[4]*(m[1]*m[10]-m[9]*m[2])+m[8]*(m[1]*m[6]-m[5]*m[2]); }
}
