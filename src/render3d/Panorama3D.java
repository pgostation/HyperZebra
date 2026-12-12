/**
 * A 360° picture of a scene (VR-SPEC-ja.md §2, VR video): seen from its camera's place every way round, as an
 * equirectangular image twice as wide as high - its middle where the camera looks (turned about the up axis only, so the
 * horizon stays level), straight up along the top, straight down along the bottom. Six square views of 90° (a cube round the
 * camera) are drawn with whatever renderer draws the scene and sampled (bilinearly) into it, so it looks as the card does.
 */
final class Panorama3D {
	private Panorama3D(){}

	static final int MIN_WIDTH=64,MAX_WIDTH=8192;

	/** the cube's faces, as turns of the camera (about its up axis, then its own x): front, right, back, left, up, down */
	private static final float[][] FACES={{0,0},{-90,0},{180,0},{90,0},{0,90},{0,-90}};

	/** width x width/2 ARGB of the scene seen from its camera's place (width rounded to a multiple of 4, within the limits) */
	static int[] render(Renderer3D r,Render3DScene scene,int width){
		int w=Math.max(MIN_WIDTH,Math.min(MAX_WIDTH,width&~3)),h=w/2;
		int face=Math.max(32,Math.min(4096,(w/4+1)&~1));
		Render3DScene.Camera cam=scene.camera;
		float[] pos=cam.position.clone(),rot=cam.rotation.clone();
		int projection=cam.projection; float fov=cam.fieldOfView;
		float yaw=yawOf(rot);
		float[] eyeWas=scene.particleEye;
		scene.particleEye=pos.clone(); // (the particles face the capture's centre from every face and both eyes: PARTICLE-3D-SPEC-ja.md §7.5)
		int[][] faces=new int[6][];
		float[][] turns=new float[6][];
		try{
			for(int f=0;f<6;f++){
				float[] q=Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,yaw+FACES[f][0]),Math3D.quatAxisAngle(1,0,0,FACES[f][1]));
				turns[f]=q;
				cam.position=pos.clone(); cam.rotation=q; cam.projection=Render3DScene.Camera.PERSPECTIVE; cam.fieldOfView=90;
				faces[f]=new int[face*face];
				r.render(scene,face,face,faces[f]);
			}
		}finally{
			cam.position=pos; cam.rotation=rot; cam.projection=projection; cam.fieldOfView=fov; scene.particleEye=eyeWas;
		}
		// each face's camera turned back: a world direction into the face's own (it looks along -z, up +y)
		float[][] back=new float[6][];
		for(int f=0;f<6;f++)back[f]=new float[]{-turns[f][0],-turns[f][1],-turns[f][2],turns[f][3]};
		float[] base=Math3D.quatAxisAngle(0,1,0,yaw);
		int[] out=new int[w*h];
		for(int y=0;y<h;y++){
			double lat=Math.PI/2-(y+0.5)*Math.PI/h;
			double cl=Math.cos(lat),sl=Math.sin(lat);
			for(int x=0;x<w;x++){
				double lon=(x+0.5)*2*Math.PI/w-Math.PI;
				// (in the camera's level frame: ahead -z, right +x, up +y), then into the world
				float[] d=Math3D.rotate(base,new float[]{(float)(Math.sin(lon)*cl),(float)sl,(float)(-Math.cos(lon)*cl)});
				out[y*w+x]=sample(faces,back,face,d);
			}
		}
		return out;
	}

	/**
	 * VR180 (VR-SPEC-ja.md §8): both eyes side by side (2·size x size), each the half sphere ahead in half-equirectangular
	 * projection (left edge 90° left, right edge 90° right, top straight up), seen from the camera moved half of baseline (m)
	 * to its level left or right: two parallel cameras, as a VR180 camera films. The five faces ahead of each eye are drawn.
	 */
	static int[] render180(Renderer3D r,Render3DScene scene,int size,double baseline){
		int e=Math.max(MIN_WIDTH/2,Math.min(MAX_WIDTH/2,size&~1));
		int[] out=new int[2*e*e];
		for(int eye=0;eye<2;eye++){
			Runnable back=eye==1?scene.rightEye():()->{}; // (a spatial photo's or video's right picture for the right eye)
			int[] half;
			try{ half=project(r,scene,e,e,Math.PI,(eye==0?-1:1)*baseline/2); }finally{ back.run(); }
			for(int y=0;y<e;y++)System.arraycopy(half,y*e,out,y*2*e+eye*e,e);
		}
		return out;
	}

	/** w x h of the directions within lonSpan round the camera's heading (all latitudes), from the camera moved side (m) to its right */
	private static int[] project(Renderer3D r,Render3DScene scene,int w,int h,double lonSpan,double side){
		int face=Math.max(32,Math.min(4096,(int)Math.ceil(w*Math.PI/2/lonSpan)+1&~1));
		Render3DScene.Camera cam=scene.camera;
		float[] pos=cam.position.clone(),rot=cam.rotation.clone();
		int projection=cam.projection; float fov=cam.fieldOfView;
		float yaw=yawOf(rot);
		float[] eyeWas=scene.particleEye;
		scene.particleEye=pos.clone(); // (the particles face the capture's centre from every face and both eyes: PARTICLE-3D-SPEC-ja.md §7.5)
		float[] base=Math3D.quatAxisAngle(0,1,0,yaw);
		float[] right=Math3D.rotate(base,new float[]{1,0,0});
		float[] eye={(float)(pos[0]+right[0]*side),(float)(pos[1]+right[1]*side),(float)(pos[2]+right[2]*side)};
		boolean back=lonSpan>Math.PI+1e-9;
		int[][] faces=new int[back?6:5][];
		float[][] turns=new float[faces.length][];
		try{
			for(int f=0,i=0;f<6;f++){
				if(f==2&&!back)continue;
				float[] q=Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,yaw+FACES[f][0]),Math3D.quatAxisAngle(1,0,0,FACES[f][1]));
				turns[i]=q;
				cam.position=eye.clone(); cam.rotation=q; cam.projection=Render3DScene.Camera.PERSPECTIVE; cam.fieldOfView=90;
				faces[i]=new int[face*face];
				r.render(scene,face,face,faces[i]);
				i++;
			}
		}finally{
			cam.position=pos; cam.rotation=rot; cam.projection=projection; cam.fieldOfView=fov; scene.particleEye=eyeWas;
		}
		float[][] backTurn=new float[faces.length][];
		for(int f=0;f<faces.length;f++)backTurn[f]=new float[]{-turns[f][0],-turns[f][1],-turns[f][2],turns[f][3]};
		int[] out=new int[w*h];
		for(int y=0;y<h;y++){
			double lat=Math.PI/2-(y+0.5)*Math.PI/h;
			double cl=Math.cos(lat),sl=Math.sin(lat);
			for(int x=0;x<w;x++){
				double lon=((x+0.5)/w-0.5)*lonSpan;
				float[] d=Math3D.rotate(base,new float[]{(float)(Math.sin(lon)*cl),(float)sl,(float)(-Math.cos(lon)*cl)});
				out[y*w+x]=sample(faces,backTurn,face,d);
			}
		}
		return out;
	}

	/** sectors a turn for each eye, how far a sector's picture reaches past it each side, the latitude stereo reaches (degrees) */
	static final int SECTORS=36;
	static final double SECTOR_MARGIN=2,STEREO_LAT=60,STRIP_HALF_HEIGHT=65;

	/**
	 * A stereo 360° picture: the left eye's above the right eye's (width x width, each half width x width/2), as eyes ipd apart
	 * see turning round on the spot (omni-directional stereo): for every sector of SECTORS a narrow picture from the camera moved
	 * half the eye distance to the side; above and below ±STEREO_LAT one picture from the middle for both eyes (there the eyes
	 * would be turned sideways anyway).
	 */
	static int[] renderStereo(Renderer3D r,Render3DScene scene,int width,double ipd){
		int w=Math.max(MIN_WIDTH,Math.min(MAX_WIDTH,width&~3)),h=w/2;
		Render3DScene.Camera cam=scene.camera;
		float[] pos=cam.position.clone(),rot=cam.rotation.clone();
		int projection=cam.projection; float fov=cam.fieldOfView;
		float yaw=yawOf(rot);
		float[] eyeWas=scene.particleEye;
		scene.particleEye=pos.clone(); // (the particles face the capture's centre from every face and both eyes: PARTICLE-3D-SPEC-ja.md §7.5)
		int face=Math.max(32,Math.min(4096,(w/4+1)&~1));
		double sector=360.0/SECTORS,fovH=sector+2*SECTOR_MARGIN;
		double tanH=Math.tan(Math.toRadians(fovH/2)),tanV=Math.tan(Math.toRadians(STRIP_HALF_HEIGHT));
		int sw=Math.max(8,(int)Math.ceil(fovH*w/360)),sh=Math.min(8192,(int)Math.round(sw*tanV/tanH));
		int[][] poles=new int[2][];
		float[][] poleTurn=new float[2][];
		int[][][] strips=new int[2][SECTORS][];
		float[][] stripTurn=new float[SECTORS][];
		try{
			// the poles from the middle (up, down)
			for(int f=0;f<2;f++){
				float[] q=Math3D.quatMul(Math3D.quatAxisAngle(0,1,0,yaw),Math3D.quatAxisAngle(1,0,0,f==0?90:-90));
				poleTurn[f]=q;
				cam.position=pos.clone(); cam.rotation=q; cam.projection=Render3DScene.Camera.PERSPECTIVE; cam.fieldOfView=90;
				poles[f]=new int[face*face];
				r.render(scene,face,face,poles[f]);
			}
			// each eye, each sector: from the eye's place for looking that way
			cam.fieldOfView=(float)(2*STRIP_HALF_HEIGHT);
			for(int k=0;k<SECTORS;k++){
				double lon=-180+(k+0.5)*sector;
				float[] q=Math3D.quatAxisAngle(0,1,0,(float)(yaw-lon));
				stripTurn[k]=q;
				float[] right=Math3D.rotate(q,new float[]{1,0,0});
				for(int e=0;e<2;e++){
					double side=(e==0?-1:1)*ipd/2;
					cam.position=new float[]{(float)(pos[0]+right[0]*side),(float)(pos[1]+right[1]*side),(float)(pos[2]+right[2]*side)};
					cam.rotation=q;
					strips[e][k]=new int[sw*sh];
					Runnable back=e==1?scene.rightEye():()->{};
					try{ r.render(scene,sw,sh,strips[e][k]); }finally{ back.run(); }
				}
			}
		}finally{
			cam.position=pos; cam.rotation=rot; cam.projection=projection; cam.fieldOfView=fov; scene.particleEye=eyeWas;
		}
		float[][] poleBack=new float[2][],stripBack=new float[SECTORS][];
		for(int f=0;f<2;f++)poleBack[f]=new float[]{-poleTurn[f][0],-poleTurn[f][1],-poleTurn[f][2],poleTurn[f][3]};
		for(int k=0;k<SECTORS;k++)stripBack[k]=new float[]{-stripTurn[k][0],-stripTurn[k][1],-stripTurn[k][2],stripTurn[k][3]};
		float[] base=Math3D.quatAxisAngle(0,1,0,yaw);
		int[] out=new int[w*w];
		double limit=Math.toRadians(STEREO_LAT);
		for(int e=0;e<2;e++)for(int y=0;y<h;y++){
			double lat=Math.PI/2-(y+0.5)*Math.PI/h;
			double cl=Math.cos(lat),sl=Math.sin(lat);
			for(int x=0;x<w;x++){
				double lon=(x+0.5)*2*Math.PI/w-Math.PI;
				float[] d=Math3D.rotate(base,new float[]{(float)(Math.sin(lon)*cl),(float)sl,(float)(-Math.cos(lon)*cl)});
				int c;
				if(Math.abs(lat)>limit)c=sample(new int[][]{poles[lat>0?0:1]},new float[][]{poleBack[lat>0?0:1]},face,d);
				else{
					int k=Math.max(0,Math.min(SECTORS-1,(int)Math.floor((Math.toDegrees(lon)+180)/sector)));
					c=strip(strips[e][k],sw,sh,tanH,tanV,Math3D.rotate(stripBack[k],d));
				}
				out[(e*h+y)*w+x]=c;
			}
		}
		return out;
	}
	/** a direction (in a strip camera's own frame) in its picture, bilinearly */
	private static int strip(int[] p,int sw,int sh,double tanH,double tanV,float[] l){
		double fx=l[0]/-l[2]/tanH,fy=l[1]/-l[2]/tanV;
		double px=(fx+1)/2*sw-0.5,py=(1-fy)/2*sh-0.5;
		int x0=(int)Math.floor(px),y0=(int)Math.floor(py);
		double ax=px-x0,ay=py-y0;
		int c00=atRect(p,sw,sh,x0,y0),c10=atRect(p,sw,sh,x0+1,y0),c01=atRect(p,sw,sh,x0,y0+1),c11=atRect(p,sw,sh,x0+1,y0+1);
		int out=0;
		for(int s=0;s<32;s+=8){
			double a=((c00>>>s)&255)*(1-ax)+((c10>>>s)&255)*ax,b=((c01>>>s)&255)*(1-ax)+((c11>>>s)&255)*ax;
			out|=(int)Math.min(255,Math.round(a*(1-ay)+b*ay))<<s;
		}
		return out;
	}
	private static int atRect(int[] p,int w,int h,int x,int y){ return p[Math.max(0,Math.min(h-1,y))*w+Math.max(0,Math.min(w-1,x))]; }

	/** the camera's heading: the angle about the up axis it looks along (degrees, 0: along -z) */
	static float yawOf(float[] q){
		float[] f=Math3D.rotate(q,new float[]{0,0,-1});
		if(Math.abs(f[0])<1e-6&&Math.abs(f[2])<1e-6){ // (looking straight up or down: its up says which way it faces)
			float[] u=Math3D.rotate(q,new float[]{0,1,0});
			f=f[1]>0?new float[]{-u[0],0,-u[2]}:new float[]{u[0],0,u[2]};
		}
		return (float)Math.toDegrees(Math.atan2(-f[0],-f[2]));
	}

	/** the colour a world direction sees: the face it goes through most, bilinearly */
	private static int sample(int[][] faces,float[][] back,int n,float[] d){
		int best=0; float most=-1e9f; float[] in=null;
		for(int f=0;f<faces.length;f++){
			float[] l=Math3D.rotate(back[f],d);
			if(-l[2]>most){ most=-l[2]; best=f; in=l; }
		}
		float fx=in[0]/-in[2],fy=in[1]/-in[2];
		float px=(fx+1)/2*n-0.5f,py=(1-fy)/2*n-0.5f;
		int x0=(int)Math.floor(px),y0=(int)Math.floor(py);
		float ax=px-x0,ay=py-y0;
		int[] p=faces[best];
		int c00=at(p,n,x0,y0),c10=at(p,n,x0+1,y0),c01=at(p,n,x0,y0+1),c11=at(p,n,x0+1,y0+1);
		int out=0;
		for(int s=0;s<32;s+=8){
			float a=((c00>>>s)&255)*(1-ax)+((c10>>>s)&255)*ax,b=((c01>>>s)&255)*(1-ax)+((c11>>>s)&255)*ax;
			out|=Math.min(255,Math.round(a*(1-ay)+b*ay))<<s;
		}
		return out;
	}
	private static int at(int[] p,int n,int x,int y){ return p[Math.max(0,Math.min(n-1,y))*n+Math.max(0,Math.min(n-1,x))]; }
}
