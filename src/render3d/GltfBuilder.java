import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Builds a .glb with a node tree, meshes, materials, textures, skins and animations (FbxReader; ENGINE-ASSETS-SPEC-ja.md §4.1).
 * The JSON is kept in insertion order and written by HzJson, the binary chunk in the order things were added, so the same
 * calls give the same bytes.
 */
final class GltfBuilder {
	private final ByteArrayOutputStream bin=new ByteArrayOutputStream();
	final List<Object> nodes=new ArrayList<>(),meshes=new ArrayList<>(),materials=new ArrayList<>(),images=new ArrayList<>(),
		textures=new ArrayList<>(),samplers=new ArrayList<>(),skins=new ArrayList<>(),animations=new ArrayList<>(),
		accessors=new ArrayList<>(),views=new ArrayList<>(),roots=new ArrayList<>();
	final Map<String,Object> extras=new LinkedHashMap<>();

	static final int FLOAT=5126,USHORT=5123,UINT=5125;

	private int view(byte[] data){
		while(bin.size()%4!=0)bin.write(0);
		Map<String,Object> v=new LinkedHashMap<>();
		v.put("buffer",0.0); v.put("byteOffset",(double)bin.size()); v.put("byteLength",(double)data.length);
		bin.write(data,0,data.length);
		views.add(v);
		return views.size()-1;
	}

	/** An accessor of floats: per 1 (SCALAR), 2, 3, 4 (VEC) or 16 (MAT4); bounds for positions and animation times */
	int floats(float[] v,int per,boolean bounds){
		byte[] b=new byte[v.length*4];
		for(int i=0;i<v.length;i++){ int x=Float.floatToIntBits(v[i]); b[i*4]=(byte)x; b[i*4+1]=(byte)(x>>8); b[i*4+2]=(byte)(x>>16); b[i*4+3]=(byte)(x>>24); }
		Map<String,Object> a=accessor(view(b),FLOAT,v.length/per,per);
		if(bounds&&v.length>0){
			List<Object> lo=new ArrayList<>(),hi=new ArrayList<>();
			for(int c=0;c<per;c++){
				float l=Float.MAX_VALUE,h=-Float.MAX_VALUE;
				for(int i=c;i<v.length;i+=per){ l=Math.min(l,v[i]); h=Math.max(h,v[i]); }
				lo.add((double)l); hi.add((double)h);
			}
			a.put("min",lo); a.put("max",hi);
		}
		return accessors.size()-1;
	}
	/** An accessor of unsigned shorts (JOINTS_0) */
	int ushorts(int[] v,int per){
		byte[] b=new byte[v.length*2];
		for(int i=0;i<v.length;i++){ b[i*2]=(byte)v[i]; b[i*2+1]=(byte)(v[i]>>8); }
		accessor(view(b),USHORT,v.length/per,per);
		return accessors.size()-1;
	}
	/** An accessor of indices */
	int indices(int[] v){
		byte[] b=new byte[v.length*4];
		for(int i=0;i<v.length;i++){ b[i*4]=(byte)v[i]; b[i*4+1]=(byte)(v[i]>>8); b[i*4+2]=(byte)(v[i]>>16); b[i*4+3]=(byte)(v[i]>>24); }
		accessor(view(b),UINT,v.length,1);
		return accessors.size()-1;
	}
	private Map<String,Object> accessor(int view,int type,int count,int per){
		Map<String,Object> a=new LinkedHashMap<>();
		a.put("bufferView",(double)view); a.put("componentType",(double)type); a.put("count",(double)count);
		a.put("type",per==1?"SCALAR":per==16?"MAT4":"VEC"+per);
		accessors.add(a);
		return a;
	}

	/** A texture of a PNG or JPEG, its index */
	int texture(byte[] image,boolean nearest,boolean clamp){
		Map<String,Object> im=new LinkedHashMap<>();
		im.put("bufferView",(double)view(image));
		im.put("mimeType",image.length>2&&(image[0]&255)==0xFF&&(image[1]&255)==0xD8?"image/jpeg":"image/png");
		images.add(im);
		Map<String,Object> s=new LinkedHashMap<>();
		s.put("magFilter",(double)(nearest?9728:9729)); s.put("minFilter",(double)(nearest?9728:9987));
		s.put("wrapS",(double)(clamp?33071:10497)); s.put("wrapT",(double)(clamp?33071:10497));
		samplers.add(s);
		Map<String,Object> t=new LinkedHashMap<>();
		t.put("source",(double)(images.size()-1)); t.put("sampler",(double)(samplers.size()-1));
		textures.add(t);
		return textures.size()-1;
	}

	/** A new node, its index (children are added with {@link #child}) */
	int node(String name,float[] t,float[] r,float[] s){
		Map<String,Object> n=new LinkedHashMap<>();
		if(name!=null&&!name.isEmpty())n.put("name",name);
		if(t!=null&&(t[0]!=0||t[1]!=0||t[2]!=0))n.put("translation",list(t));
		if(r!=null&&(r[0]!=0||r[1]!=0||r[2]!=0||r[3]!=1))n.put("rotation",list(r));
		if(s!=null&&(s[0]!=1||s[1]!=1||s[2]!=1))n.put("scale",list(s));
		nodes.add(n);
		return nodes.size()-1;
	}
	@SuppressWarnings("unchecked")
	void child(int parent,int child){
		Map<String,Object> p=(Map<String,Object>)nodes.get(parent);
		List<Object> c=(List<Object>)p.computeIfAbsent("children",k->new ArrayList<>());
		c.add((double)child);
	}
	@SuppressWarnings("unchecked")
	void set(int node,String key,Object value){ ((Map<String,Object>)nodes.get(node)).put(key,value); }

	static List<Object> list(float[] v){ List<Object> l=new ArrayList<>(); for(float f:v)l.add((double)f); return l; }

	byte[] glb(String generator){
		Map<String,Object> json=new LinkedHashMap<>();
		Map<String,Object> asset=new LinkedHashMap<>();
		asset.put("version","2.0"); asset.put("generator",generator);
		json.put("asset",asset);
		json.put("scene",0.0);
		Map<String,Object> scene=new LinkedHashMap<>();
		scene.put("nodes",roots);
		List<Object> scenes=new ArrayList<>(); scenes.add(scene);
		json.put("scenes",scenes);
		json.put("nodes",nodes);
		if(!meshes.isEmpty())json.put("meshes",meshes);
		if(!materials.isEmpty())json.put("materials",materials);
		if(!images.isEmpty()){ json.put("images",images); json.put("samplers",samplers); json.put("textures",textures); }
		if(!skins.isEmpty())json.put("skins",skins);
		if(!animations.isEmpty())json.put("animations",animations);
		json.put("accessors",accessors);
		json.put("bufferViews",views);
		while(bin.size()%4!=0)bin.write(0);
		Map<String,Object> buf=new LinkedHashMap<>(); buf.put("byteLength",(double)bin.size());
		List<Object> bufs=new ArrayList<>(); bufs.add(buf);
		json.put("buffers",bufs);
		if(!extras.isEmpty())json.put("extras",extras);
		byte[] js=HzJson.write(json,false).getBytes(StandardCharsets.UTF_8);
		byte[] body=bin.toByteArray();
		int jl=(js.length+3)&~3,bl=(body.length+3)&~3;
		int total=12+8+jl+8+bl;
		byte[] o=new byte[total];
		put(o,0,0x46546C67); put(o,4,2); put(o,8,total);
		put(o,12,jl); put(o,16,0x4E4F534A);
		System.arraycopy(js,0,o,20,js.length);
		for(int i=js.length;i<jl;i++)o[20+i]=' ';
		put(o,20+jl,bl); put(o,24+jl,0x004E4942);
		System.arraycopy(body,0,o,28+jl,body.length);
		return o;
	}
	private static void put(byte[] b,int at,int v){ b[at]=(byte)v; b[at+1]=(byte)(v>>8); b[at+2]=(byte)(v>>16); b[at+3]=(byte)(v>>24); }
}
