import java.util.ArrayList;
import java.util.List;

/**
 * Triangles of a flat polygon with holes (3D-MODELER-SPEC-ja.md §8.1: an extruded outline's faces). Each hole is joined to
 * the outline by a cut to the nearest point it can see (so the outline and its holes are one polygon), then ears are cut off
 * one by one. The outline goes counter-clockwise, the holes clockwise (Author3D turns them so).
 */
final class Polygons2D {
	private Polygons2D(){}

	/** Triangles (3 indices each) of the points added to `pts` */
	static int[] triangulate(float[][] outer,List<float[][]> holes,List<float[]> pts){
		List<Integer> poly=new ArrayList<>();
		for(float[] p:outer){ poly.add(pts.size()); pts.add(p); }
		// holes from the one furthest right (its rightmost point) in
		List<float[][]> hs=new ArrayList<>(holes);
		hs.sort((a,b)->Float.compare(maxX(b),maxX(a)));
		for(float[][] h:hs){
			int base=pts.size();
			for(float[] p:h)pts.add(p);
			int m=0;
			for(int i=1;i<h.length;i++)if(h[i][0]>h[m][0])m=i;
			float[] mp=h[m];
			// the nearest point of the polygon so far that the cut to it crosses no edge
			int best=-1; double bd=Double.MAX_VALUE;
			for(int k=0;k<poly.size();k++){
				float[] v=pts.get(poly.get(k));
				double d=(v[0]-mp[0])*(v[0]-mp[0])+(v[1]-mp[1])*(v[1]-mp[1]);
				if(d>=bd)continue;
				if(crosses(mp,v,pts,poly,h))continue;
				bd=d; best=k;
			}
			if(best<0)continue; // (a hole it cannot reach: left out)
			List<Integer> joined=new ArrayList<>(poly.subList(0,best+1));
			for(int i=0;i<=h.length;i++)joined.add(base+(m+i)%h.length);
			joined.add(poly.get(best));
			joined.addAll(poly.subList(best+1,poly.size()));
			poly=joined;
		}
		return earClip(poly,pts);
	}
	private static float maxX(float[][] h){ float m=-Float.MAX_VALUE; for(float[] p:h)m=Math.max(m,p[0]); return m; }

	/** Whether the segment a-b crosses an edge of the polygon or of the hole (edges touching a or b do not count) */
	private static boolean crosses(float[] a,float[] b,List<float[]> pts,List<Integer> poly,float[][] hole){
		int n=poly.size();
		for(int i=0;i<n;i++){
			float[] p=pts.get(poly.get(i)),q=pts.get(poly.get((i+1)%n));
			if(same(p,a)||same(p,b)||same(q,a)||same(q,b))continue;
			if(intersect(a,b,p,q))return true;
		}
		for(int i=0;i<hole.length;i++){
			float[] p=hole[i],q=hole[(i+1)%hole.length];
			if(same(p,a)||same(p,b)||same(q,a)||same(q,b))continue;
			if(intersect(a,b,p,q))return true;
		}
		return false;
	}
	private static boolean same(float[] a,float[] b){ return a[0]==b[0]&&a[1]==b[1]; }
	private static double cross(float[] o,float[] a,float[] b){ return (double)(a[0]-o[0])*(b[1]-o[1])-(double)(a[1]-o[1])*(b[0]-o[0]); }
	private static boolean intersect(float[] a,float[] b,float[] c,float[] d){
		double d1=cross(c,d,a),d2=cross(c,d,b),d3=cross(a,b,c),d4=cross(a,b,d);
		return (d1>0&&d2<0||d1<0&&d2>0)&&(d3>0&&d4<0||d3<0&&d4>0);
	}

	/** Ears cut off a counter-clockwise polygon (its points may repeat where holes were joined) */
	private static int[] earClip(List<Integer> poly,List<float[]> pts){
		List<Integer> v=new ArrayList<>(poly);
		int[] out=new int[Math.max(0,(v.size()-2)*3)];
		int k=0;
		int guard=0,i=0;
		while(v.size()>3&&guard<v.size()*2){
			int n=v.size();
			int ia=(i-1+n)%n,ib=i%n,ic=(i+1)%n;
			float[] a=pts.get(v.get(ia)),b=pts.get(v.get(ib)),c=pts.get(v.get(ic));
			if(cross(a,b,c)>1e-12&&!anyInside(v,pts,ia,ib,ic,a,b,c)){
				out[k++]=v.get(ia); out[k++]=v.get(ib); out[k++]=v.get(ic);
				v.remove(ib);
				guard=0;
				i=Math.max(0,ib-1);
			}else{ i=(i+1)%n; guard++; }
		}
		if(v.size()>3){ // (no ear left: a twisted outline) a fan of what is left, so something is drawn
			for(int j=1;j+1<v.size();j++){ out[k++]=v.get(0); out[k++]=v.get(j); out[k++]=v.get(j+1); }
		}else if(v.size()==3&&cross(pts.get(v.get(0)),pts.get(v.get(1)),pts.get(v.get(2)))>0){ out[k++]=v.get(0); out[k++]=v.get(1); out[k++]=v.get(2); }
		return java.util.Arrays.copyOf(out,k);
	}
	private static boolean anyInside(List<Integer> v,List<float[]> pts,int ia,int ib,int ic,float[] a,float[] b,float[] c){
		for(int j=0;j<v.size();j++){
			if(j==ia||j==ib||j==ic)continue;
			float[] p=pts.get(v.get(j));
			if(same(p,a)||same(p,b)||same(p,c))continue;
			if(cross(a,b,p)>=0&&cross(b,c,p)>=0&&cross(c,a,p)>=0)return true;
		}
		return false;
	}
}
