import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * Writes one mesh as a .glb (glTF 2.0) for the model readers that are not glTF themselves (VoxReader, StlReader, PlyReader;
 * ENGINE-ASSETS-SPEC-ja.md §13.2): positions, normals and UVs shared by every material slot, one primitive per slot (its
 * material is the slot), each material a colour and finish with an optional PNG texture. The same mesh gives the same bytes.
 */
final class GlbWriter {
	private GlbWriter(){}

	/** A material slot: its name, colour (linear 0-1, alpha last), finish and an optional texture */
	static final class Material {
		String name="";
		float[] color={1,1,1,1};
		float metallic=0,roughness=0.9f;
		/** A PNG (or JPEG) to draw on it, or null */
		byte[] png;
		/** Its texture sampled without smoothing and not repeated (a palette) */
		boolean nearest,clamp;
		Material(String name){ this.name=name==null?"":name; }
	}

	/**
	 * The .glb of a mesh. indices: per slot, the triangles' vertex numbers (three a triangle); normals and uvs may be null.
	 * extras: a JSON object's text kept in the file's extras (where the mesh came from), or null.
	 */
	static byte[] write(String generator,float[] positions,float[] normals,float[] uvs,int[][] indices,List<Material> materials,String extras){
		ByteArrayOutputStream bin=new ByteArrayOutputStream();
		StringBuilder views=new StringBuilder(),accessors=new StringBuilder();
		int[] count={0};
		int pos=floats(bin,views,accessors,count,positions,3);
		int nrm=normals==null?-1:floats(bin,views,accessors,count,normals,3);
		int uv=uvs==null?-1:floats(bin,views,accessors,count,uvs,2);
		StringBuilder prims=new StringBuilder();
		for(int s=0;s<indices.length;s++){
			int[] ix=indices[s];
			if(ix==null||ix.length==0)continue;
			int at=bin.size();
			for(int x:ix)le(bin,x);
			view(views,at,ix.length*4);
			if(accessors.length()>0)accessors.append(',');
			accessors.append("{\"bufferView\":").append(count[0]).append(",\"componentType\":5125,\"count\":").append(ix.length).append(",\"type\":\"SCALAR\"}");
			if(prims.length()>0)prims.append(',');
			prims.append("{\"attributes\":{\"POSITION\":").append(pos);
			if(nrm>=0)prims.append(",\"NORMAL\":").append(nrm);
			if(uv>=0)prims.append(",\"TEXCOORD_0\":").append(uv);
			prims.append("},\"indices\":").append(count[0]++).append(",\"material\":").append(s).append('}');
		}
		StringBuilder mats=new StringBuilder(),images=new StringBuilder(),textures=new StringBuilder(),samplers=new StringBuilder();
		int texCount=0;
		for(int m=0;m<materials.size();m++){
			Material mt=materials.get(m);
			if(m>0)mats.append(',');
			mats.append("{\"name\":").append(HzJson.write(mt.name,false)).append(",\"pbrMetallicRoughness\":{\"baseColorFactor\":[")
				.append(num(mt.color[0])).append(',').append(num(mt.color[1])).append(',').append(num(mt.color[2])).append(',').append(num(mt.color.length>3?mt.color[3]:1))
				.append("],\"metallicFactor\":").append(num(mt.metallic)).append(",\"roughnessFactor\":").append(num(mt.roughness));
			if(mt.png!=null){
				while(bin.size()%4!=0)bin.write(0);
				int at=bin.size();
				bin.write(mt.png,0,mt.png.length);
				view(views,at,mt.png.length);
				if(images.length()>0){ images.append(','); textures.append(','); samplers.append(','); }
				images.append("{\"bufferView\":").append(count[0]++).append(",\"mimeType\":\"").append(mt.png.length>2&&(mt.png[0]&255)==0xFF&&(mt.png[1]&255)==0xD8?"image/jpeg":"image/png").append("\"}");
				samplers.append("{\"magFilter\":").append(mt.nearest?9728:9729).append(",\"minFilter\":").append(mt.nearest?9728:9987)
					.append(",\"wrapS\":").append(mt.clamp?33071:10497).append(",\"wrapT\":").append(mt.clamp?33071:10497).append('}');
				textures.append("{\"source\":").append(texCount).append(",\"sampler\":").append(texCount).append('}');
				mats.append(",\"baseColorTexture\":{\"index\":").append(texCount++).append('}');
			}
			mats.append("}}");
		}
		while(bin.size()%4!=0)bin.write(0);
		StringBuilder json=new StringBuilder("{\"asset\":{\"version\":\"2.0\",\"generator\":").append(HzJson.write(generator,false)).append("},");
		json.append("\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],\"meshes\":[{\"primitives\":[").append(prims).append("]}],");
		json.append("\"materials\":[").append(mats).append("],");
		if(images.length()>0)json.append("\"images\":[").append(images).append("],\"samplers\":[").append(samplers).append("],\"textures\":[").append(textures).append("],");
		json.append("\"accessors\":[").append(accessors).append("],\"bufferViews\":[").append(views).append("],\"buffers\":[{\"byteLength\":").append(bin.size()).append("}]");
		if(extras!=null)json.append(",\"extras\":").append(extras);
		json.append('}');
		return glb(json.toString().getBytes(StandardCharsets.UTF_8),bin.toByteArray());
	}

	private static int floats(ByteArrayOutputStream bin,StringBuilder views,StringBuilder accessors,int[] count,float[] v,int per){
		int at=bin.size();
		for(float f:v)le(bin,Float.floatToIntBits(f));
		view(views,at,v.length*4);
		if(accessors.length()>0)accessors.append(',');
		accessors.append("{\"bufferView\":").append(count[0]).append(",\"componentType\":5126,\"count\":").append(v.length/per)
			.append(",\"type\":\"").append(per==3?"VEC3":"VEC2").append('"');
		if(per==3&&v.length>0){ // POSITION needs its bounds
			float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
			for(int i=0;i<v.length;i++){ lo[i%3]=Math.min(lo[i%3],v[i]); hi[i%3]=Math.max(hi[i%3],v[i]); }
			accessors.append(",\"min\":[").append(num(lo[0])).append(',').append(num(lo[1])).append(',').append(num(lo[2]))
				.append("],\"max\":[").append(num(hi[0])).append(',').append(num(hi[1])).append(',').append(num(hi[2])).append(']');
		}
		accessors.append('}');
		return count[0]++;
	}
	private static void view(StringBuilder views,int at,int length){
		if(views.length()>0)views.append(',');
		views.append("{\"buffer\":0,\"byteOffset\":").append(at).append(",\"byteLength\":").append(length).append('}');
	}
	private static String num(float f){
		if(f==(int)f)return Integer.toString((int)f);
		return Float.toString(f);
	}
	private static void le(ByteArrayOutputStream b,int x){ b.write(x); b.write(x>>8); b.write(x>>16); b.write(x>>24); }

	private static byte[] glb(byte[] js,byte[] bin){
		int jl=(js.length+3)&~3,bl=(bin.length+3)&~3;
		int total=12+8+jl+8+bl;
		byte[] o=new byte[total];
		put(o,0,0x46546C67); put(o,4,2); put(o,8,total);
		put(o,12,jl); put(o,16,0x4E4F534A);
		System.arraycopy(js,0,o,20,js.length);
		for(int i=js.length;i<jl;i++)o[20+i]=' ';
		put(o,20+jl,bl); put(o,24+jl,0x004E4942);
		System.arraycopy(bin,0,o,28+jl,bin.length);
		return o;
	}
	private static void put(byte[] b,int at,int v){ b[at]=(byte)v; b[at+1]=(byte)(v>>8); b[at+2]=(byte)(v>>16); b[at+3]=(byte)(v>>24); }

	/** A palette texture of these colours (ARGB), as many texels a row as fits 64, and the UV of colour i's texel centre */
	static final class Palette {
		final int width,height;
		final byte[] png;
		Palette(int[] argb){
			int n=Math.max(1,argb.length);
			width=Math.min(n,64); height=(n+width-1)/width;
			int[] px=new int[width*height];
			System.arraycopy(argb,0,px,0,argb.length);
			png=HzPng.encode(new HzImage(width,height,px));
		}
		float u(int i){ return ((i%width)+0.5f)/width; }
		float v(int i){ return ((i/width)+0.5f)/height; }
	}

	/** sRGB 0-255 as the linear 0-1 glTF keeps colours in */
	static float linear(int c){
		double s=c/255.0;
		return (float)(s<=0.04045?s/12.92:Math.pow((s+0.055)/1.055,2.4));
	}

	static boolean has(List<?> l){ return l!=null&&!l.isEmpty(); }
}
