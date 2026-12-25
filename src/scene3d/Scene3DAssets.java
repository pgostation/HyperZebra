import java.io.File;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/**
 * The stack's 3D model files (3D-BASIC-SPEC-ja.md §6.1): a file a model was made from (glTF, or an OBJ made into glTF by
 * ObjReader) is kept in the stack's folder as
 * assets/3d/&lt;SHA-256 of its bytes&gt;.glb, once however many models (in however many scenes and cards) use it. A .gltf
 * with its buffers and images beside it is packed into one .glb first, so the stack carries all of it. The file is kept as
 * it came otherwise: what HyperZebra does not draw yet (animations, skins...) is there for later versions.
 * <p>
 * Models are read once per stack and asset and kept while the stack is open (read through HzImages.bytes, so the web
 * player reads them from the stack it was given).
 */
final class Scene3DAssets {
	private Scene3DAssets(){}

	static final String FOLDER="assets/3d/";

	/**
	 * Takes a model file into the stack: checks it reads, packs a .gltf, writes assets/3d/&lt;hash&gt;.glb (unless the stack
	 * has it already) and gives that name. IllegalArgumentException with a message for the author when it cannot be used.
	 */
	static String importFile(OStack st,File file) throws java.io.IOException {
		if(st==null||st.file==null)throw new ModelError("The stack has no folder to keep the model in");
		if(!file.isFile())throw new ModelError("No such file: {0}", file.getPath());
		if(file.length()>GltfReader.MAX_FILE)throw new ModelError("The model file is too large");
		byte[] data=Platform.get().readAllBytes(file);
		File folder=file.getAbsoluteFile().getParentFile();
		GltfReader.Files beside=uri->{
			File f=new File(folder,uri).getCanonicalFile();
			if(!f.getPath().startsWith(folder.getCanonicalPath()+File.separator))return null;
			return f.isFile()?Platform.get().readAllBytes(f):null;
		};
		byte[] glb;
		if(GltfReader.looksLikeGltf(data)){
			GltfReader.read(data,beside); // it must read, with all it refers to
			glb=isGlb(data)?data:pack(data,beside);
		}else if(file.getName().toLowerCase().endsWith(".obj")||ObjReader.looksLikeObj(data)){
			glb=ObjReader.toGlb(data,beside); // an OBJ (and its MTL and textures) becomes a .glb
			GltfReader.read(glb,null);
		}else{
			glb=otherModel(data,file.getName(),beside);
			if(glb==null)throw new ModelError("This is not a 3D model file (.glb, .gltf, .obj, .fbx, .vox, .stl or .ply)");
			GltfReader.read(glb,null);
		}
		return store(st,glb);
	}

	/** An FBX, MagicaVoxel, STL or PLY file made into a .glb (ENGINE-ASSETS-SPEC-ja.md §13.2), or null when it is none of them */
	static byte[] otherModel(byte[] data,String fileName,GltfReader.Files beside){
		String lower=fileName==null?"":fileName.toLowerCase(java.util.Locale.ROOT);
		if(VoxReader.looksLikeVox(data))return VoxReader.toGlb(data);
		if(FbxReader.looksLikeFbx(data,fileName))return FbxReader.toGlb(data,beside);
		if(PlyReader.looksLikePly(data))return PlyReader.toGlb(data,beside);
		if(lower.endsWith(".stl")||StlReader.looksLikeStl(data,fileName))return StlReader.toGlb(data);
		return null;
	}

	/**
	 * A model from OBJ text and its MTL text (empty: none), the text itself (from a variable, a field, a URL): nothing is read from
	 * disk, so the pictures the MTL names are not loaded (material3D's textureFile says which each slot wants). Kept in the
	 * stack as a .glb, as a file would be; IllegalArgumentException with a message when it is not a model.
	 */
	static String importObjText(OStack st,String obj,String mtl) throws java.io.IOException {
		if(st==null||st.file==null)throw new ModelError("The stack has no folder to keep the model in");
		byte[] o=obj.replace('\r','\n').getBytes(StandardCharsets.UTF_8);
		byte[] m=mtl==null||mtl.trim().isEmpty()?null:mtl.replace('\r','\n').getBytes(StandardCharsets.UTF_8);
		boolean named=false;
		for(String line:obj.replace('\r','\n').split("\n",-1))if(line.trim().startsWith("mtllib "))named=true;
		if(m!=null&&!named){ // the MTL given without a mtllib line: as if the OBJ named it
			byte[] head="mtllib given.mtl\n".getBytes(StandardCharsets.UTF_8);
			byte[] both=new byte[head.length+o.length];
			System.arraycopy(head,0,both,0,head.length); System.arraycopy(o,0,both,head.length,o.length);
			o=both;
		}
		byte[] mtlBytes=m;
		GltfReader.Files only=uri->uri.toLowerCase().endsWith(".mtl")?mtlBytes:null;
		byte[] glb=ObjReader.toGlb(o,only);
		GltfReader.read(glb,null);
		return store(st,glb);
	}

	/** Keeps the bytes of a .glb in the stack and gives its asset name */
	static String store(OStack st,byte[] glb) throws java.io.IOException { return store(st,glb,".glb"); }
	/** Keeps a file's bytes in the stack under their hash with that extension (a texture: .png, .jpg) and gives its name */
	static String store(OStack st,byte[] glb,String extension) throws java.io.IOException {
		String name=FOLDER+hex(Digests.digest("SHA-256",glb))+extension;
		seen(st,name);
		File folder=st.file.getParentFile();
		if(folder==null||!folder.isDirectory()){
			// a stack the player opened from a .hzb it cannot write into (the browser, a zipped stack): kept for this session
			synchronized(MEMORY){ MEMORY.computeIfAbsent(st,k->new java.util.HashMap<>()).put(name,glb.clone()); }
			// and among the stack's written files, so the browser player keeps it with the stack (PlayerSaving → IndexedDB):
			// else the kept _stack.xml names an asset the next visit cannot find (a script's mesh, an OBJ, a painted texture
			// drawn as nothing - 3D Full HD's terrain, trees and window textures, Dec 1)
			HeadlessStacks.writeFile(st,name,glb.clone());
			return name;
		}
		File target=new File(folder,name);
		if(!target.isFile()||target.length()!=glb.length){
			target.getParentFile().mkdirs();
			File tmp=new File(target.getParentFile(),target.getName()+".part");
			try(java.io.FileOutputStream o=new java.io.FileOutputStream(tmp)){ o.write(glb); }
			// (java.io only: the browser player has no java.nio.file) the name is the content's hash, so a file there is the same
			if(target.isFile())target.delete();
			if(!tmp.renameTo(target)){ tmp.delete(); throw new java.io.IOException("Cannot write "+target.getPath()); }
		}
		return name;
	}

	/**
	 * A file a script names by its path (a model's file, importAssets3D, a texture's file): a relative path is inside the
	 * stack, in its folder - for a packed .hzb the folder it is worked on in (the desktop's working folder, hz mcp's unpacked
	 * one), which holds the same files. The path under the .hzb itself (UiHost.stackBundleHost) is no file on the disk:
	 * there such paths found nothing, so a stack that worked as a folder failed once packed.
	 */
	static File scriptFile(OStack st,String path){
		File f=new File(path);
		if(f.isAbsolute()||st==null||st.file==null)return f;
		File own=st.file.getAbsoluteFile().getParentFile();
		return own==null?f:new File(own,path);
	}

	/** Files made while the stack runs that its folder could not take (store), by stack */
	private static final Map<OStack,Map<String,byte[]>> MEMORY=new java.util.WeakHashMap<>();

	/** A file of the stack's assets/3d: from the stack, or one kept for this session */
	static byte[] bytes(OStack st,String name){
		if(st==null||name==null)return null;
		seen(st,name);
		synchronized(MEMORY){ Map<String,byte[]> m=MEMORY.get(st); byte[] b=m==null?null:m.get(name); if(b!=null)return b; }
		return HzImages.bytes(st,name);
	}

	// ================================================================== housekeeping (3D-BASIC-SPEC-ja.md §6.1)

	/** The asset files this session has read or written, by stack: never removed while it runs (undo, the clipboard) */
	private static final Map<OStack,java.util.Set<String>> SEEN=new java.util.WeakHashMap<>();
	private static void seen(OStack st,String name){
		if(st==null||name==null||!name.startsWith(FOLDER))return;
		synchronized(SEEN){ SEEN.computeIfAbsent(st,k->new java.util.HashSet<>()).add(name); }
	}

	/** The assets/3d names a text mentions (a stack's XML, a card's, a script) */
	static java.util.Set<String> namesIn(CharSequence text){
		java.util.Set<String> out=new java.util.HashSet<>();
		if(text==null)return out;
		String t=text.toString();
		for(int at=t.indexOf(FOLDER);at>=0;at=t.indexOf(FOLDER,at+1)){
			int h=at+FOLDER.length(),e=h;
			while(e<t.length()&&e-h<64&&Character.digit(t.charAt(e),16)>=0)e++;
			if(e-h!=64||e>=t.length()||t.charAt(e)!='.')continue;
			for(String ext:new String[]{"glb","png","jpg"})if(t.startsWith(ext,e+1)){ out.add(t.substring(at,e+1+ext.length())); break; }
		}
		return out;
	}
	private static boolean isAssetFile(String n){
		int dot=n.indexOf('.');
		if(dot!=64)return false;
		for(int i=0;i<64;i++)if(Character.digit(n.charAt(i),16)<0||Character.isUpperCase(n.charAt(i)))return false;
		String ext=n.substring(65);
		return ext.equals("glb")||ext.equals("png")||ext.equals("jpg");
	}

	/**
	 * After a save: removes the files of the folder's assets/3d that the saved stack (its XML) does not mention and this
	 * session has not used. A file a model was made from moments ago stays for undo; one left over from an earlier session
	 * goes. Only files named as HyperZebra names them (64 hex digits and .glb, .png or .jpg) are touched. The names removed.
	 */
	static java.util.List<String> removeUnused(OStack st,File folder,byte[] savedXml){
		java.util.List<String> removed=new ArrayList<>();
		File dir=new File(folder,FOLDER);
		String[] names=dir.list();
		if(savedXml==null)return removed;
		java.util.Set<String> used=namesIn(new String(savedXml,StandardCharsets.ISO_8859_1));
		java.util.Set<String> session;
		synchronized(SEEN){ session=new java.util.HashSet<>(SEEN.getOrDefault(st,java.util.Set.of())); }
		// the ledger keeps rows only for the assets still there (ENGINE-ASSETS-SPEC-ja.md §7.1)
		AssetLedger ledger=AssetLedger.of(st,false);
		if(ledger!=null){
			java.util.Set<String> kept=new java.util.HashSet<>(used); kept.addAll(session);
			if(ledger.prune(st,kept))st.changed=true;
		}
		if(names==null)return removed;
		for(String n:names){
			if(!isAssetFile(n))continue;
			String name=FOLDER+n;
			if(used.contains(name)||session.contains(name))continue;
			if(new File(dir,n).delete())removed.add(name);
		}
		return removed;
	}

	/** The 3D files a copied card's (and its background's) XML refers to, with their bytes, for pasting in another stack */
	static Map<String,byte[]> filesFor(OStack st,String... xmls){
		Map<String,byte[]> out=new java.util.LinkedHashMap<>();
		for(String x:xmls)for(String name:namesIn(x)){
			byte[] b=bytes(st,name);
			if(b!=null)out.put(name,b);
		}
		return out;
	}
	/** Pastes those files into a stack (under the same names: a name is its content's hash); false when one could not be kept */
	static boolean putFiles(OStack st,Map<String,byte[]> files){
		boolean ok=true;
		if(st==null||st.file==null||files==null)return files==null||files.isEmpty();
		for(Map.Entry<String,byte[]> e:files.entrySet()){
			String n=e.getKey();
			try{ store(st,e.getValue(),n.substring(n.lastIndexOf('.'))); }
			catch(java.io.IOException x){ ok=false; }
		}
		return ok;
	}

	private static String hex(byte[] b){
		StringBuilder s=new StringBuilder(b.length*2);
		for(byte x:b)s.append(Character.forDigit(x>>4&15,16)).append(Character.forDigit(x&15,16));
		return s.toString();
	}
	private static boolean isGlb(byte[] b){ return b.length>=4&&b[0]=='g'&&b[1]=='l'&&b[2]=='T'&&b[3]=='F'; }

	// ================================================================== reading

	private static final Map<OStack,Map<String,Object>> MODELS=new java.util.WeakHashMap<>();
	/** Per stack: the model files last found missing (asked for again next time: not kept in MODELS), for {@link #problem} */
	private static final Map<OStack,Map<String,String>> MISSING=new java.util.WeakHashMap<>();

	/** The stack's model of that asset name (read once), or null with the reason in {@link #problem} */
	static GltfReader.Model model(OStack st,String asset){
		if(st==null||asset==null||asset.isEmpty())return null;
		synchronized(MODELS){
			Map<String,Object> forStack=MODELS.computeIfAbsent(st,k->new java.util.HashMap<>());
			Object known=forStack.get(asset);
			if(known instanceof GltfReader.Model m)return m;
			if(known instanceof String)return null;
			Object made;
			byte[] b=bytes(st,asset);
			if(b==null){
				// not kept: asked while the stack's XML is still being read (a saved material3D override wants the slot names),
				// the stack's file is still its bundle folder and the file is not found; once it is open the file is there
				MISSING.computeIfAbsent(st,k->new java.util.HashMap<>()).put(asset,"The model file is missing from the stack: "+asset);
				return null;
			}
			Map<String,String> missing=MISSING.get(st);
			if(missing!=null)missing.remove(asset);
			try{ made=GltfReader.read(b,null); }
			catch(IllegalArgumentException e){ made=ModelError.text(e); }
			forStack.put(asset,made);
			return made instanceof GltfReader.Model m?m:null;
		}
	}
	/**
	 * Whether {@link #model} gives that asset's model without waiting: read already, or a file the stack has here (not one the
	 * web page has still to download: HzImages.comesLater)
	 */
	static boolean ready(OStack st,String asset){
		if(st==null||asset==null||asset.isEmpty())return true;
		synchronized(MODELS){ Map<String,Object> forStack=MODELS.get(st); if(forStack!=null&&forStack.get(asset)!=null)return true; }
		synchronized(MEMORY){ Map<String,byte[]> m=MEMORY.get(st); if(m!=null&&m.containsKey(asset))return true; }
		return !HzImages.comesLater(st,asset);
	}
	/** Why {@link #model} gave null for that asset */
	static String problem(OStack st,String asset){
		synchronized(MODELS){
			Map<String,Object> forStack=MODELS.get(st);
			Object v=forStack==null?null:forStack.get(asset);
			if(v instanceof String s)return s;
			Map<String,String> missing=MISSING.get(st);
			return missing==null?null:missing.get(asset);
		}
	}

	// ================================================================== .gltf → .glb

	/**
	 * One .glb from a .gltf and the files it names: every buffer one after another in the binary chunk (each from a
	 * 4-byte boundary), the buffer views moved by where their buffer went, and every image by URI made a buffer view of it.
	 */
	@SuppressWarnings("unchecked")
	static byte[] pack(byte[] gltf,GltfReader.Files beside) throws java.io.IOException {
		String text=new String(gltf,StandardCharsets.UTF_8);
		if(text.startsWith("﻿"))text=text.substring(1);
		Map<String,Object> json=(Map<String,Object>)HzJson.parse(text);
		java.io.ByteArrayOutputStream bin=new java.io.ByteArrayOutputStream();
		List<Object> buffers=list(json,"buffers");
		long[] base=new long[buffers.size()];
		for(int i=0;i<buffers.size();i++){
			Map<String,Object> b=(Map<String,Object>)buffers.get(i);
			byte[] bytes=bytesOf(String.valueOf(b.get("uri")),beside);
			align(bin);
			base[i]=bin.size();
			bin.write(bytes);
		}
		List<Object> views=list(json,"bufferViews");
		for(Object o:views){
			Map<String,Object> v=(Map<String,Object>)o;
			int b=v.get("buffer") instanceof Number n?n.intValue():0;
			double off=v.get("byteOffset") instanceof Number n?n.doubleValue():0;
			v.put("buffer",0.0);
			v.put("byteOffset",(double)(off+(b>=0&&b<base.length?base[b]:0)));
		}
		for(Object o:list(json,"images")){
			Map<String,Object> img=(Map<String,Object>)o;
			Object uri=img.get("uri");
			if(!(uri instanceof String))continue;
			byte[] bytes=bytesOf((String)uri,beside);
			align(bin);
			Map<String,Object> view=new java.util.LinkedHashMap<>();
			view.put("buffer",0.0); view.put("byteOffset",(double)bin.size()); view.put("byteLength",(double)bytes.length);
			bin.write(bytes);
			views.add(view);
			if(!json.containsKey("bufferViews"))json.put("bufferViews",views);
			img.remove("uri");
			img.put("bufferView",(double)(views.size()-1));
			if(!img.containsKey("mimeType"))img.put("mimeType",PngDecoder.isPng(bytes)?"image/png":"image/jpeg");
		}
		align(bin);
		List<Object> one=new ArrayList<>();
		if(bin.size()>0){
			Map<String,Object> b=new java.util.LinkedHashMap<>();
			b.put("byteLength",(double)bin.size());
			one.add(b);
		}
		json.put("buffers",one);
		byte[] js=HzJson.write(json,false).getBytes(StandardCharsets.UTF_8);
		int jsLen=(js.length+3)&~3;
		byte[] body=bin.toByteArray();
		int total=12+8+jsLen+(body.length>0?8+body.length:0);
		java.nio.ByteBuffer out=java.nio.ByteBuffer.allocate(total).order(java.nio.ByteOrder.LITTLE_ENDIAN);
		out.putInt(0x46546C67).putInt(2).putInt(total);
		out.putInt(jsLen).putInt(0x4E4F534A).put(js);
		for(int i=js.length;i<jsLen;i++)out.put((byte)' ');
		if(body.length>0)out.putInt(body.length).putInt(0x004E4942).put(body);
		return out.array();
	}
	private static byte[] bytesOf(String uri,GltfReader.Files beside) throws java.io.IOException {
		if(uri.startsWith("data:")){
			int comma=uri.indexOf(',');
			return java.util.Base64.getDecoder().decode(uri.substring(comma+1));
		}
		byte[] b=beside.read(uri.replace("%20"," "));
		if(b==null)throw new ModelError("The file beside the model is missing: {0}", uri);
		return b;
	}
	private static void align(java.io.ByteArrayOutputStream b){ while(b.size()%4!=0)b.write(0); }
	@SuppressWarnings("unchecked")
	private static List<Object> list(Map<String,Object> m,String key){
		Object v=m.get(key);
		if(v instanceof List)return (List<Object>)v;
		List<Object> l=new ArrayList<>();
		return l;
	}
}
