import java.io.ByteArrayOutputStream;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.List;
import java.util.Map;

/**
 * A mesh a script builds (3D-BASIC-SPEC-ja.md §6.3, 0.2): vertices (position; normal and UV for all of them or none),
 * triangles of three vertex numbers and a material slot. HyperTalk numbers vertices, triangles and slots from 1; here they are
 * 0-based. Given no normals, the renderer makes smooth ones from the faces.
 * <p>
 * Saved as a .glb in the stack's assets/3d under the hash of its bytes, as a model file is: POSITION (accessor 0), NORMAL and
 * TEXCOORD_0 when given, and one primitive per slot that uses them all, with that slot's triangles as its indices. The
 * mesh's extras say which slot each primitive is ({@code HZ_slots}), so it reads back the same.
 */
final class ScriptMesh {
	static final int MAX_VERTICES=1_000_000,MAX_TRIANGLES=2_000_000;

	float[] positions=new float[0],normals,uvs;
	int[] indices=new int[0],slots=new int[0];
	/** Bumped by every change (the drawn mesh is made again) */
	int revision;

	int vertexCount(){ return positions.length/3; }
	int triangleCount(){ return slots.length; }
	/** The slots used: one more than the highest (at least 1) */
	int slotCount(){ int m=0; for(int s:slots)m=Math.max(m,s+1); return Math.max(1,m); }

	ScriptMesh copy(){
		ScriptMesh c=new ScriptMesh();
		c.positions=positions.clone(); c.normals=normals==null?null:normals.clone(); c.uvs=uvs==null?null:uvs.clone();
		c.indices=indices.clone(); c.slots=slots.clone();
		return c;
	}

	/** What the renderer draws (normals made when none are given) */
	Render3DScene.Mesh mesh(){
		return new Render3DScene.Mesh(positions,normals,uvs,indices,slots);
	}

	// ================================================================== changes

	/** Adds a vertex; normal and uv may be null. Its number from 1 */
	int addVertex(float[] p,float[] n,float[] uv) throws xTalkException {
		int count=vertexCount();
		if(count>=MAX_VERTICES)throw new xTalkException("A mesh can have at most {0} vertices",Integer.toString(MAX_VERTICES));
		positions=Arrays.copyOf(positions,count*3+3);
		System.arraycopy(p,0,positions,count*3,3);
		// a normal for every vertex or for none: one without a normal makes them all computed again
		if(n!=null&&(normals!=null||count==0)){ normals=normals==null?new float[3]:Arrays.copyOf(normals,count*3+3); System.arraycopy(n,0,normals,count*3,3); }
		else normals=null;
		if(uv!=null||uvs!=null){
			uvs=uvs==null?new float[(count+1)*2]:Arrays.copyOf(uvs,count*2+2);
			if(uv!=null){ uvs[count*2]=uv[0]; uvs[count*2+1]=uv[1]; }
		}
		revision++;
		return count+1;
	}
	/** Adds a triangle of 0-based vertex numbers in slot (0-based). Its number from 1 */
	int addTriangle(int a,int b,int c,int slot) throws xTalkException {
		int t=triangleCount();
		if(t>=MAX_TRIANGLES)throw new xTalkException("A mesh can have at most {0} triangles",Integer.toString(MAX_TRIANGLES));
		checkVertex(a); checkVertex(b); checkVertex(c);
		if(slot<0||slot>=256)throw new xTalkException("The slot of a triangle must be 1 to 256");
		indices=Arrays.copyOf(indices,t*3+3);
		indices[t*3]=a; indices[t*3+1]=b; indices[t*3+2]=c;
		slots=Arrays.copyOf(slots,t+1);
		slots[t]=slot;
		revision++;
		return t+1;
	}
	private void checkVertex(int v) throws xTalkException {
		if(v<0||v>=vertexCount())throw new xTalkException("No such vertex: {0} (the mesh has {1})",Integer.toString(v+1),Integer.toString(vertexCount()));
	}

	/** The vertices as lines of x,y,z. Fewer than before: no triangle may use the ones gone; another count drops normals and UVs */
	void setVertices(String text) throws xTalkException {
		float[] p=lines(text,3,"vertices",MAX_VERTICES);
		int n=p.length/3;
		for(int i:indices)if(i>=n)throw new xTalkException("A triangle uses vertex {0}: set the triangles first",Integer.toString(i+1));
		if(n!=vertexCount()){ normals=null; uvs=null; }
		positions=p;
		revision++;
	}
	/** The triangles as lines of a,b,c or a,b,c,slot (from 1) */
	void setTriangles(String text) throws xTalkException {
		String[] ls=nonEmptyLines(text);
		if(ls.length>MAX_TRIANGLES)throw new xTalkException("A mesh can have at most {0} triangles",Integer.toString(MAX_TRIANGLES));
		int[] ix=new int[ls.length*3],sl=new int[ls.length];
		for(int t=0;t<ls.length;t++){
			float[] v=ONode3D.numbers(ls[t]);
			if(v==null||(v.length!=3&&v.length!=4))throw new xTalkException("Each line of triangles must be a,b,c or a,b,c,slot: {0}",ls[t]);
			for(int k=0;k<3;k++){
				if(v[k]!=Math.rint(v[k]))throw new xTalkException("Each line of triangles must be a,b,c or a,b,c,slot: {0}",ls[t]);
				ix[t*3+k]=(int)v[k]-1; checkVertex(ix[t*3+k]);
			}
			int s=v.length==4?(int)v[3]-1:0;
			if(v.length==4&&(v[3]!=Math.rint(v[3])||s<0||s>=256))throw new xTalkException("The slot of a triangle must be 1 to 256");
			sl[t]=s;
		}
		indices=ix; slots=sl;
		revision++;
	}
	/** One normal per vertex as lines of x,y,z, or empty: made from the faces */
	void setNormals(String text) throws xTalkException {
		if(text.trim().isEmpty()){ normals=null; revision++; return; }
		float[] n=lines(text,3,"normals",MAX_VERTICES);
		if(n.length!=positions.length)throw new xTalkException("{0} needs one line for each vertex ({1})","normals",Integer.toString(vertexCount()));
		normals=n; revision++;
	}
	/** One u,v per vertex, or empty: none */
	void setUvs(String text) throws xTalkException {
		if(text.trim().isEmpty()){ uvs=null; revision++; return; }
		float[] u=lines(text,2,"uvs",MAX_VERTICES);
		if(u.length!=vertexCount()*2)throw new xTalkException("{0} needs one line for each vertex ({1})","uvs",Integer.toString(vertexCount()));
		uvs=u; revision++;
	}

	private static String[] nonEmptyLines(String text){
		String[] raw=text.split("\r\n|\r|\n",-1);
		int n=0;
		for(String l:raw)if(!l.trim().isEmpty())raw[n++]=l;
		return Arrays.copyOf(raw,n);
	}
	private static float[] lines(String text,int per,String what,int max) throws xTalkException {
		String[] ls=nonEmptyLines(text);
		if(ls.length>max)throw new xTalkException("A mesh can have at most {0} vertices",Integer.toString(max));
		float[] out=new float[ls.length*per];
		for(int i=0;i<ls.length;i++){
			float[] v=ONode3D.numbers(ls[i]);
			if(v==null||v.length!=per)throw new xTalkException("Each line of {0} needs {1} numbers: {2}",what,Integer.toString(per),ls[i]);
			System.arraycopy(v,0,out,i*per,per);
		}
		return out;
	}

	// ================================================================== text forms

	String verticesText(){ return text(positions,3); }
	String normalsText(){ return normals==null?"":text(normals,3); }
	String uvsText(){ return uvs==null?"":text(uvs,2); }
	String trianglesText(){
		StringBuilder b=new StringBuilder();
		for(int t=0;t<slots.length;t++){
			if(t>0)b.append('\n');
			b.append(indices[t*3]+1).append(',').append(indices[t*3+1]+1).append(',').append(indices[t*3+2]+1);
			if(slots[t]!=0)b.append(',').append(slots[t]+1);
		}
		return b.toString();
	}
	private static String text(float[] v,int per){
		StringBuilder b=new StringBuilder();
		for(int i=0;i<v.length;i+=per){
			if(i>0)b.append('\n');
			for(int k=0;k<per;k++){ if(k>0)b.append(','); b.append(ONode3D.num(v[i+k])); }
		}
		return b.toString();
	}

	// ================================================================== the .glb

	/** The mesh as a .glb (the same mesh gives the same bytes) */
	byte[] toGlb(){
		int n=vertexCount();
		ByteArrayOutputStream bin=new ByteArrayOutputStream();
		StringBuilder views=new StringBuilder(),accessors=new StringBuilder();
		int[] count={0};
		java.util.function.BiFunction<float[],Integer,Integer> floats=(v,per)->{
			int at=bin.size();
			for(float f:v){ int x=Float.floatToIntBits(f); bin.write(x); bin.write(x>>8); bin.write(x>>16); bin.write(x>>24); }
			if(views.length()>0){ views.append(','); accessors.append(','); }
			views.append("{\"buffer\":0,\"byteOffset\":").append(at).append(",\"byteLength\":").append(v.length*4).append('}');
			accessors.append("{\"bufferView\":").append(count[0]).append(",\"componentType\":5126,\"count\":").append(v.length/per)
				.append(",\"type\":\"").append(per==3?"VEC3":"VEC2").append('"');
			if(per==3){ // POSITION needs min and max
				float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
				for(int i=0;i<v.length;i++){ lo[i%3]=Math.min(lo[i%3],v[i]); hi[i%3]=Math.max(hi[i%3],v[i]); }
				if(v.length>0)accessors.append(",\"min\":[").append(lo[0]).append(',').append(lo[1]).append(',').append(lo[2])
					.append("],\"max\":[").append(hi[0]).append(',').append(hi[1]).append(',').append(hi[2]).append(']');
			}
			accessors.append('}');
			return count[0]++;
		};
		int pos=floats.apply(positions,3);
		int nrm=normals!=null?floats.apply(normals,3):-1;
		int uv=uvs!=null?floats.apply(uvs,2):-1;
		StringBuilder prims=new StringBuilder(),slotList=new StringBuilder();
		int used=slotCount();
		for(int s=0;s<used;s++){
			int c=0;
			for(int sl:slots)if(sl==s)c++;
			if(c==0)continue;
			int at=bin.size();
			for(int t=0;t<slots.length;t++)if(slots[t]==s)for(int k=0;k<3;k++){ int x=indices[t*3+k]; bin.write(x); bin.write(x>>8); bin.write(x>>16); bin.write(x>>24); }
			views.append(",{\"buffer\":0,\"byteOffset\":").append(at).append(",\"byteLength\":").append(c*12).append('}');
			accessors.append(",{\"bufferView\":").append(count[0]).append(",\"componentType\":5125,\"count\":").append(c*3).append(",\"type\":\"SCALAR\"}");
			if(prims.length()>0){ prims.append(','); slotList.append(','); }
			prims.append("{\"attributes\":{\"POSITION\":").append(pos);
			if(nrm>=0)prims.append(",\"NORMAL\":").append(nrm);
			if(uv>=0)prims.append(",\"TEXCOORD_0\":").append(uv);
			prims.append("},\"indices\":").append(count[0]++).append(",\"material\":").append(s).append('}');
			slotList.append(s);
		}
		StringBuilder materials=new StringBuilder();
		for(int s=0;s<used;s++){ if(s>0)materials.append(','); materials.append("{\"pbrMetallicRoughness\":{\"metallicFactor\":0,\"roughnessFactor\":0.8}}"); }
		StringBuilder json=new StringBuilder("{\"asset\":{\"version\":\"2.0\",\"generator\":\"HyperZebra script mesh\"},");
		if(prims.length()>0)json.append("\"scene\":0,\"scenes\":[{\"nodes\":[0]}],\"nodes\":[{\"mesh\":0}],\"meshes\":[{\"primitives\":[").append(prims)
			.append("],\"extras\":{\"HZ_slots\":[").append(slotList).append("],\"HZ_runs\":[").append(runs()).append("]}}],\"materials\":[").append(materials).append("],");
		json.append("\"accessors\":[").append(accessors).append("],\"bufferViews\":[").append(views).append("],\"buffers\":[{\"byteLength\":").append(bin.size()).append("}]");
		json.append(",\"extras\":{\"HZ_vertices\":").append(n).append("}}");
		return glb(json.toString(),bin.toByteArray());
	}

	/** The triangles' slots in their order as slot,count pairs (they come back in this order) */
	private String runs(){
		StringBuilder b=new StringBuilder();
		for(int t=0;t<slots.length;){
			int e=t;
			while(e<slots.length&&slots[e]==slots[t])e++;
			if(b.length()>0)b.append(',');
			b.append(slots[t]).append(',').append(e-t);
			t=e;
		}
		return b.toString();
	}

	private static byte[] glb(String json,byte[] bin){
		byte[] js=json.getBytes(StandardCharsets.UTF_8);
		int jl=(js.length+3)&~3,bl=(bin.length+3)&~3;
		int total=12+8+jl+8+bl;
		byte[] o=new byte[total];
		le(o,0,0x46546C67); le(o,4,2); le(o,8,total);
		le(o,12,jl); le(o,16,0x4E4F534A);
		System.arraycopy(js,0,o,20,js.length);
		for(int i=js.length;i<jl;i++)o[20+i]=' ';
		le(o,20+jl,bl); le(o,24+jl,0x004E4942);
		System.arraycopy(bin,0,o,28+jl,bin.length);
		return o;
	}
	private static void le(byte[] b,int at,int v){ b[at]=(byte)v; b[at+1]=(byte)(v>>8); b[at+2]=(byte)(v>>16); b[at+3]=(byte)(v>>24); }
	private static int le(byte[] b,int at){ return (b[at]&255)|(b[at+1]&255)<<8|(b[at+2]&255)<<16|(b[at+3]&255)<<24; }

	/** Reads back what {@link #toGlb} wrote; IllegalArgumentException when it is not that */
	@SuppressWarnings("unchecked")
	static ScriptMesh fromGlb(byte[] b){
		if(b==null||b.length<28||le(b,0)!=0x46546C67)throw new IllegalArgumentException("not a script mesh");
		int jl=le(b,12);
		if(jl<0||20+jl+8>b.length)throw new IllegalArgumentException("not a script mesh");
		Map<String,Object> json=(Map<String,Object>)HzJson.parse(new String(b,20,jl,StandardCharsets.UTF_8));
		int binAt=28+jl;
		List<Object> acc=(List<Object>)json.get("accessors"),views=(List<Object>)json.get("bufferViews");
		ScriptMesh m=new ScriptMesh();
		java.util.function.IntFunction<float[]> floats=i->{
			Map<String,Object> a=(Map<String,Object>)acc.get(i),v=(Map<String,Object>)views.get(((Number)a.get("bufferView")).intValue());
			int off=binAt+((Number)v.get("byteOffset")).intValue(),len=((Number)v.get("byteLength")).intValue();
			if(off<binAt||off+len>b.length||len>MAX_VERTICES*12)throw new IllegalArgumentException("not a script mesh");
			float[] out=new float[len/4];
			for(int k=0;k<out.length;k++)out[k]=Float.intBitsToFloat(le(b,off+k*4));
			return out;
		};
		m.positions=floats.apply(0);
		List<Object> meshes=(List<Object>)json.get("meshes");
		if(meshes!=null&&!meshes.isEmpty()){
			Map<String,Object> mesh=(Map<String,Object>)meshes.get(0);
			List<Object> prims=(List<Object>)mesh.get("primitives");
			List<Object> slotList=(List<Object>)((Map<String,Object>)mesh.get("extras")).get("HZ_slots");
			Map<String,Object> attrs=(Map<String,Object>)((Map<String,Object>)prims.get(0)).get("attributes");
			if(attrs.get("NORMAL") instanceof Number x)m.normals=floats.apply(x.intValue());
			if(attrs.get("TEXCOORD_0") instanceof Number x)m.uvs=floats.apply(x.intValue());
			java.util.Map<Integer,int[]> bySlot=new java.util.HashMap<>();
			int[] ix=new int[0],sl=new int[0];
			for(int p=0;p<prims.size();p++){
				int slot=((Number)slotList.get(p)).intValue();
				int first=sl.length;
				Map<String,Object> a=(Map<String,Object>)acc.get(((Number)((Map<String,Object>)prims.get(p)).get("indices")).intValue());
				Map<String,Object> v=(Map<String,Object>)views.get(((Number)a.get("bufferView")).intValue());
				int off=binAt+((Number)v.get("byteOffset")).intValue(),len=((Number)v.get("byteLength")).intValue();
				if(off<binAt||off+len>b.length||len/12>MAX_TRIANGLES)throw new IllegalArgumentException("not a script mesh");
				int t0=sl.length,c=len/12;
				ix=Arrays.copyOf(ix,(t0+c)*3); sl=Arrays.copyOf(sl,t0+c);
				for(int k=0;k<c*3;k++)ix[t0*3+k]=le(b,off+k*4);
				Arrays.fill(sl,t0,t0+c,slot);
				bySlot.put(slot,new int[]{first,first});
			}
			// back in their order: the runs of slots
			List<Object> runs=(List<Object>)((Map<String,Object>)mesh.get("extras")).get("HZ_runs");
			if(runs!=null){
				int[] ox=new int[ix.length],os=new int[sl.length];
				int t=0;
				for(int r=0;r+1<runs.size();r+=2){
					int slot=((Number)runs.get(r)).intValue(),c=((Number)runs.get(r+1)).intValue();
					int[] at=bySlot.get(slot);
					if(at==null||c<0||t+c>sl.length||at[1]+c>sl.length)throw new IllegalArgumentException("not a script mesh");
					System.arraycopy(ix,at[1]*3,ox,t*3,c*3);
					Arrays.fill(os,t,t+c,slot);
					at[1]+=c; t+=c;
				}
				if(t!=sl.length)throw new IllegalArgumentException("not a script mesh");
				ix=ox; sl=os;
			}
			for(int i:ix)if(i<0||i>=m.vertexCount())throw new IllegalArgumentException("not a script mesh");
			m.indices=ix; m.slots=sl;
		}
		return m;
	}
}
