import java.nio.charset.StandardCharsets;
import java.util.List;

/**
 * STL files (binary and ASCII) as a .glb (ENGINE-ASSETS-SPEC-ja.md §13.2). STL has no units: it is taken to be in
 * millimetres, as 3D printing keeps it, and its Z up becomes Y up. Each facet gets its own normal from its corners (the
 * file's normals are often missing). One grey material. The same file gives the same bytes.
 */
final class StlReader {
	private StlReader(){}

	static final float UNIT=0.001f;

	static boolean looksLikeStl(byte[] b,String fileName){
		if(b==null)return false;
		if(isBinary(b))return fileName==null||fileName.toLowerCase(java.util.Locale.ROOT).endsWith(".stl");
		String head=new String(b,0,Math.min(b.length,512),StandardCharsets.ISO_8859_1).trim();
		return head.startsWith("solid")&&head.contains("facet");
	}
	private static boolean isBinary(byte[] b){
		if(b.length<84)return false;
		long n=(b[80]&255L)|(b[81]&255L)<<8|(b[82]&255L)<<16|(b[83]&255L)<<24;
		return 84+50*n==b.length;
	}

	static byte[] toGlb(byte[] b){
		VoxReader.FloatList corners=new VoxReader.FloatList();
		if(isBinary(b)){
			long n=(b[80]&255L)|(b[81]&255L)<<8|(b[82]&255L)<<16|(b[83]&255L)<<24;
			if(n>GltfReader.MAX_TRIANGLES)throw new ModelError("The model has too many triangles");
			for(int t=0;t<n;t++){
				int at=84+t*50+12;
				for(int k=0;k<9;k++)corners.add(Float.intBitsToFloat((b[at+k*4]&255)|(b[at+k*4+1]&255)<<8|(b[at+k*4+2]&255)<<16|(b[at+k*4+3]&255)<<24));
			}
		}else{
			String text=new String(b,StandardCharsets.ISO_8859_1);
			int at=0,len=text.length(),line=1;
			while(at<len){
				int e=text.indexOf('\n',at);
				if(e<0)e=len;
				String l=text.substring(at,e).trim();
				if(l.startsWith("vertex")){
					String[] p=l.substring(6).trim().split("\\s+");
					if(p.length<3)throw new ModelError("The STL file cannot be read at line {0}",line);
					try{ for(int k=0;k<3;k++)corners.add(Float.parseFloat(p[k])); }
					catch(NumberFormatException x){ throw new ModelError("The STL file cannot be read at line {0}",line); }
				}
				if(corners.size()>(long)GltfReader.MAX_TRIANGLES*9)throw new ModelError("The model has too many triangles");
				at=e+1; line++;
			}
			if(corners.size()%9!=0)throw new ModelError("The STL file is cut short");
		}
		int tris=corners.size()/9;
		if(tris==0)throw new ModelError("The STL file has no faces");
		float[] p=new float[tris*9],n=new float[tris*9];
		int[] ix=new int[tris*3];
		for(int t=0;t<tris;t++){
			for(int k=0;k<3;k++){
				int s=t*9+k*3;
				float x=corners.get(s),y=corners.get(s+1),z=corners.get(s+2);
				p[s]=x*UNIT; p[s+1]=z*UNIT; p[s+2]=-y*UNIT; // Z up → Y up
				ix[t*3+k]=t*3+k;
			}
			int s=t*9;
			float ax=p[s+3]-p[s],ay=p[s+4]-p[s+1],az=p[s+5]-p[s+2],bx=p[s+6]-p[s],by=p[s+7]-p[s+1],bz=p[s+8]-p[s+2];
			float nx=ay*bz-az*by,ny=az*bx-ax*bz,nz=ax*by-ay*bx;
			float l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
			if(l>0){ nx/=l; ny/=l; nz/=l; }else{ nx=0; ny=1; nz=0; }
			for(int k=0;k<3;k++){ n[s+k*3]=nx; n[s+k*3+1]=ny; n[s+k*3+2]=nz; }
		}
		GlbWriter.Material m=new GlbWriter.Material("STL");
		m.color=new float[]{0.6f,0.6f,0.6f,1}; m.roughness=0.7f;
		return GlbWriter.write("HyperZebra STL import",p,n,null,new int[][]{ix},List.of(m),"{\"HZ_source\":\"stl\"}");
	}
}
