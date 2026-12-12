import java.io.File;
import java.io.IOException;
import java.util.Locale;

/**
 * A spatial photo or video (VR-SPEC-ja.md §9) taken into a 3D scene as a board: a plane facing the view, unlit, one-sided, whose
 * material has the left eye's picture as its texture and the right eye's as its rightTexture. A headset (the browser's WebXR,
 * the Apple app on Vision Pro) shows each eye its own; a flat view - the card, a movie, a screenshot - shows the left one.
 * Its size is the cameras' field of view at its distance, so it covers as much of the eye as the photo did of the camera.
 * A spatial video's board plays the MP4 FFmpeg made of it (both eyes side by side: Scene3DVideo), its first picture the
 * textures until it plays.
 */
final class SpatialBoard {
	private SpatialBoard(){}

	/** How far in front of the view a board is put (metres) */
	static final float DISTANCE=2;

	/** Whether a file is one this takes: a HEIF picture (.heic, .heif) */
	static boolean takes(File f){
		String n=f.getName().toLowerCase(Locale.ROOT);
		return (n.endsWith(".heic")||n.endsWith(".heif"))&&SpatialMedia.looksLikeHeif(f);
	}

	/** Whether a file may be a spatial video: a QuickTime or MP4 movie (.mov, .mp4, .m4v; whether it has two views, probing tells) */
	static boolean takesVideo(File f){
		String n=f.getName().toLowerCase(Locale.ROOT);
		return (n.endsWith(".mov")||n.endsWith(".mp4")||n.endsWith(".m4v")||n.endsWith(".qt"))&&SpatialMedia.looksLikeMovie(f);
	}

	/**
	 * The board of a spatial photo (a file the author chose), added to the scene part: at its distance along the ray from the
	 * camera (toward: a direction from the camera; null: the camera's own), upright (a headset's viewer stands upright), turned
	 * about the up toward the camera. IOException with a message the author reads when the file is not one.
	 */
	static ONode3D add(Scene3DPart part,File f,Render3DScene.Camera cam,float[] toward) throws IOException {
		OStack st=stackOf(part);
		SpatialMedia.Pair p=SpatialMedia.readPhoto(f);
		String left=Scene3DAssets.store(st,SpatialMedia.jpeg(p.left),".jpg"),right=Scene3DAssets.store(st,SpatialMedia.jpeg(p.right),".jpg");
		float[] size=SpatialMedia.boardSize(p.left.getWidth(),p.left.getHeight(),p.shownFov(),DISTANCE);
		return board(part,baseName(f),left,right,size,cam,toward);
	}

	/** A spatial video made ready for a board (VR-SPEC-ja.md §9.6): the side-by-side MP4 FFmpeg made of it, what it is, its first
	 *  picture's two eyes (the board's poster); delete() when it is not taken in */
	static final class Video {
		final File mp4; final SpatialMedia.VideoInfo info; final ButtonVideoTools.Info movie; final SpatialMedia.Pair poster;
		Video(File mp4,SpatialMedia.VideoInfo info,ButtonVideoTools.Info movie,SpatialMedia.Pair poster){ this.mp4=mp4; this.info=info; this.movie=movie; this.poster=poster; }
		void delete(){ TempFiles.deleteTree(mp4.getParentFile().toPath()); }
	}

	/** A spatial video converted (slow: off the card's thread, progress told; IOException when it is not one or is stopped) */
	static Video convert(File f,SpatialMedia.Progress progress) throws IOException {
		SpatialMedia.VideoInfo info=SpatialMedia.probeVideo(f);
		File dir=TempFiles.createDirectory("spatial-video-");
		File out=new File(dir,baseName(f)+".mp4");
		try{
			SpatialMedia.convertVideo(f,info,out,progress);
			ButtonVideoTools.Info movie=ButtonVideoTools.probe(out); // (as a button's video: what the players take)
			SpatialMedia.Pair poster=SpatialMedia.firstFrame(out,movie.width(),movie.height());
			return new Video(out,info,movie,poster);
		}catch(IOException|RuntimeException e){
			TempFiles.deleteTree(dir.toPath());
			throw e;
		}
	}

	/**
	 * The board of a converted spatial video (convert), placed as a photo's (add): the MP4 the stack's (a VIDE resource, as a
	 * button's video), the board's video side by side, playing and looping; its poster the first picture's eyes.
	 */
	static ONode3D addVideo(Scene3DPart part,Video v,String name,Render3DScene.Camera cam,float[] toward) throws IOException {
		OStack st=stackOf(part);
		int id=MediaImport.addVideo(st.rsrc,v.mp4,16000);
		String left=Scene3DAssets.store(st,SpatialMedia.jpeg(v.poster.left),".jpg"),right=Scene3DAssets.store(st,SpatialMedia.jpeg(v.poster.right),".jpg");
		int[] eye=v.info.eye();
		float[] size=SpatialMedia.boardSize(eye[0],eye[1],v.info.shownFov(),DISTANCE);
		ONode3D n=board(part,name,left,right,size,cam,toward);
		n.video=id;
		n.videoInfo=new long[]{v.movie.width(),v.movie.height(),v.movie.durationMs(),v.movie.audio()?1:0};
		n.videoSideBySide=true;
		n.changed();
		return n;
	}

	private static OStack stackOf(Scene3DPart part) throws IOException {
		OStack st=part.shape.parent instanceof OCardBase cb?cb.stack:null;
		if(st==null)throw new IOException(International.t("The 3D scene is not on a card"));
		return st;
	}

	/** The board itself: a plane of that size (metres) with the eyes' textures, along the ray at DISTANCE, facing the camera */
	private static ONode3D board(Scene3DPart part,String name,String left,String right,float[] size,Render3DScene.Camera cam,float[] toward) throws IOException {
		float[] d=toward!=null?toward.clone():Math3D.rotate(cam.rotation,new float[]{0,0,-1});
		float dl=(float)Math.sqrt(d[0]*d[0]+d[1]*d[1]+d[2]*d[2]);
		if(dl<1e-6f){ d=new float[]{0,0,-1}; dl=1; }
		float[] at={cam.position[0]+d[0]/dl*DISTANCE,cam.position[1]+d[1]/dl*DISTANCE,cam.position[2]+d[2]/dl*DISTANCE};
		// turned about the up only
		float hx=d[0],hz=d[2];
		float hl=(float)Math.sqrt(hx*hx+hz*hz);
		if(hl<1e-4f){ float[] f0=Math3D.rotate(cam.rotation,new float[]{0,1,0}); hx=-f0[0]; hz=-f0[2]; hl=(float)Math.sqrt(hx*hx+hz*hz); } // (straight down or up)
		if(hl<1e-4f){ hx=0; hz=-1; hl=1; }
		hx/=hl; hz/=hl;
		ONode3D n=part.addNode(ONode3D.MODEL,name);
		try{
			n.setProperty("primitive","plane "+num(size[0]/2)+","+num(size[1]/2)+",1,1");
			n.setProperty("texture",left);
			n.setProperty("righttexture",right);
			n.setProperty("unlit","true");
		}catch(xTalkException e){
			part.removeNode(n);
			throw new IOException(e.getMessage(),e);
		}
		n.position=at;
		// the plane faces up (+Y): stood up to face +Z, its picture's top up; then -Z turned along the ray, +Z toward the camera
		n.rotation=Math3D.quatMul(Math3D.quatLookAt(at,new float[]{at[0]+hx,at[1],at[2]+hz}),Math3D.quatAxisAngle(1,0,0,90));
		n.changed();
		return n;
	}

	static String baseName(File f){ String n=f.getName(); int dot=n.lastIndexOf('.'); return dot>0?n.substring(0,dot):n; }
	private static String num(float x){ return ShaderMaterialX3D.num(Math.round(x*1000)/1000f); }
}
