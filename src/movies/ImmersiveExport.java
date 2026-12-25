import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.EnumMap;
import java.util.function.IntConsumer;

/**
 * VR video for Apple Vision Pro from the 3D a card shows (VR-SPEC-ja.md §8.4, stage B): the card's timeline (or a stack
 * timeline from this card) at fixed times - frame i at from + i/fps - with its 3D camera track (Camera3DTrack) moving the
 * chosen camera, drawn all round (VR360 mono) or as two eyes (VR180), with the timeline's BGM and sound effects. Like the
 * MP4 export it plays nothing: scripts, markers and physics do not run, so the same timeline gives the same video.
 */
final class ImmersiveExport {
	private ImmersiveExport(){}

	/**
	 * layout; eye = the picture's height (VR360: width 2·eye; VR180: each eye eye×eye); a camera node id (0: the card's own);
	 * screenDegrees = how wide the card's 2D is seen ahead (the parts over a 3D card, or the whole card without 3D)
	 */
	record Options(ApmpVideo.Layout layout,int eye,int fps,int fromMs,int toMs,int baselineUm,boolean sound,int camera,int screenDegrees){
		Options(ApmpVideo.Layout layout,int eye,int fps,int fromMs,int toMs,int baselineUm,boolean sound,int camera){
			this(layout,eye,fps,fromMs,toMs,baselineUm,sound,camera,DEFAULT_SCREEN_DEGREES);
		}
		Options {
			if(screenDegrees<MIN_SCREEN_DEGREES||screenDegrees>MAX_SCREEN_DEGREES)throw new IllegalArgumentException("Choose a 2D width from 10 to 160 degrees.");
			if(eye<64||eye>4096||(eye&1)!=0)throw new IllegalArgumentException("Choose an even height from 64 to 4096 pixels.");
			if(fps<1||fps>60)throw new IllegalArgumentException("Choose 1 to 60 frames per second.");
			if(fromMs<0||toMs<=fromMs||toMs>Timeline.MAX_MS)throw new IllegalArgumentException("The video end time must be after its start time.");
			if(layout.stereo&&(baselineUm<1_000||baselineUm>1_000_000))throw new IllegalArgumentException("Choose a camera distance from 1 to 1000 mm.");
		}
		int frames(){ return (int)(((toMs-(long)fromMs)*fps+999)/1000); }
		long timeUs(int frame){ return fromMs*1000L+frame*1_000_000L/fps; }
		ApmpVideo.Options video(){ return new ApmpVideo.Options(layout,2*eye,eye,fps,baselineUm); }
	}

	/**
	 * One frame: scene (as Scene3DPart.scene() makes it) seen from the camera at that pose, the timeline's values for it
	 * applied (null: none), drawn with r; 2·eye × eye ARGB.
	 */
	static int[] frame(Renderer3D r,Render3DScene scene,Options o,float[] position,float[] rotation,
			EnumMap<Timeline.Property,Timeline.Key> values,long us){
		Render3DScene.Camera c=scene.camera;
		if(position!=null)c.position=position.clone();
		if(rotation!=null)c.rotation=rotation.clone();
		Camera3DTrack.apply(c,values);
		scene.time=(float)(us/1e6%100000); // (shaders' time: the frame's, not the clock's)
		return o.layout().stereo?Panorama3D.render180(r,scene,o.eye(),o.baselineUm()/1e6):Panorama3D.render(r,scene,2*o.eye());
	}

	// ---------------------------------------------------------------- cards in VR (a stack timeline, or a run with its scripts)

	/** Round a card's screen: a dark room */
	static final int SCREEN_BACKGROUND=0xFF16181E;
	/** The card's 2D in VR is on a flat screen this far ahead at eye level (m), DEFAULT_SCREEN_DEGREES wide unless set */
	static final double SCREEN_DISTANCE=3;
	static final int DEFAULT_SCREEN_DEGREES=70, MIN_SCREEN_DEGREES=10, MAX_SCREEN_DEGREES=160;

	/** The 3D a card shows, or null: a card without one is shown on the screen */
	/** the emitters of a stack timeline's cards on the export's clock (surroundings: Emitters3D.exportAt); an export at a time */
	private static final java.util.Map<Emitter3D,double[]> PARTICLES=new java.util.IdentityHashMap<>();
	static Scene3DPart part(OCard card){ return card==null?null:Scene3DPanorama.shown(card); }

	/** The camera a card's 3D is filmed from: the node chosen in the dialog when the card has it, else the card's own */
	static ONode3D camera(Scene3DPart part,int chosen){
		for(ONode3D n:part.shownNodes())if(n.kind==ONode3D.CAMERA&&n.id==chosen)return n;
		return part.camera();
	}

	/**
	 * One card in VR at us (2·eye × eye ARGB): its 3D seen from its camera (camera()), moved by the values the timeline gives
	 * that camera (values: null when none), with picture (pw × ph ARGB: the 2D over the 3D, clear elsewhere) ahead over it; a
	 * card with no 3D: picture (the whole card) on a screen ahead in a dark room. Null when 3D cannot be drawn here (problem).
	 */
	static int[] cardView(OCard card,Options o,java.util.function.Function<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> values,
			long us,int[] picture,int pw,int ph,String[] problem){
		if(part(card)==null)return onScreen(null,picture,pw,ph,o);
		int[] all=surroundings(card,o,values,us,problem);
		return all==null||picture==null?all:onScreen(all,picture,pw,ph,o);
	}
	/**
	 * What is round the viewer for a card, without its 2D: its 3D all round from its camera (as cardView), or the dark room
	 * of a card without 3D. Null when 3D cannot be drawn here (problem says why).
	 */
	static int[] surroundings(OCard card,Options o,java.util.function.Function<Timeline.Target,EnumMap<Timeline.Property,Timeline.Key>> values,
			long us,String[] problem){
		Scene3DPart part=part(card);
		if(part==null){ int[] room=new int[4*o.eye()*o.eye()/2]; java.util.Arrays.fill(room,SCREEN_BACKGROUND); return room; }
		Renderer3D r=Scene3DPart.renderer();
		if(r==null){ problem[0]=String.valueOf(Renderer3D.gpuUnavailableReason()); return null; }
		ONode3D chosen=camera(part,o.camera());
		Emitters3D.exportAt(card,us/1e6,PARTICLES); // (its particles on the export's clock: PARTICLE-3D-SPEC-ja.md §7.5)
		Scene3DPart.letPosesGo(); // (each frame its own poses)
		Render3DScene scene=part.scene();
		float[] pos=chosen==null?null:chosen.worldPosition(),rot=chosen==null?null:chosen.worldRotation();
		if(chosen!=null){ scene.camera.fieldOfView=chosen.fieldOfView; scene.camera.near=chosen.near; scene.camera.far=chosen.far; }
		return frame(r,scene,o,pos,rot,chosen==null||values==null?null:values.apply(Camera3DTrack.target(chosen)),us);
	}

	/**
	 * A card switch with a visual effect in VR: what is round the viewer goes from the card left's (its 3D, or the dark room)
	 * to the next card's as a dissolve (overall: how far the switch is, 0–1), and ahead the two cards' 2D (pw × ph each: the
	 * parts over a 3D card, a whole card without 3D) go one to the other with the effect itself (effect2D) on the screen.
	 */
	static int[] switching(int[] fromAround,int[] toAround,int[] fromPicture,int[] toPicture,int pw,int ph,CardVisualEffect stage,
			int previousTarget,OStack stack,double stageProgress,double stageSeconds,double overall,Options o){
		int[] base=blend(fromAround,toAround,overall);
		if(fromPicture==null||toPicture==null)return base;
		return onScreen(base,effect2D(stage,previousTarget,stack,fromPicture,toPicture,pw,ph,stageProgress,stageSeconds),pw,ph,o);
	}

	/**
	 * A visual effect's frame between two pictures that may be clear in places (ARGB w × h): the effects work on opaque
	 * pictures, so it is run on the colours (premultiplied by their alpha) and on the alphas (as grey) apart, and the two
	 * put back together; the effect's own picture where it goes to black, white, grey or inverse is opaque. previousTarget:
	 * a stage after the first starts from where the one before went (its target), -1 for the first.
	 */
	static int[] effect2D(CardVisualEffect stage,int previousTarget,OStack stack,int[] from,int[] to,int w,int h,double progress,double seconds){
		int n=w*h;
		int[] fc=new int[n],fa=new int[n],tc=new int[n],ta=new int[n];
		split(from,fc,fa);
		split(to,tc,ta);
		if(previousTarget>0){ fc=HzEffects.target(previousTarget,tc,w,h); fa=alphaTarget(previousTarget,ta); }
		int[] ec=HzEffects.target(stage.target(),tc,w,h),ea=alphaTarget(stage.target(),ta);
		int[] oc=new int[n],oa=new int[n];
		effectFrame(stage,stack,fc,ec,oc,w,h,progress,seconds);
		effectFrame(stage,stack,fa,ea,oa,w,h,progress,seconds);
		int[] out=new int[n];
		for(int i=0;i<n;i++){
			int a=oa[i]&255;
			if(a==0)continue;
			int c=oc[i];
			int r=Math.min(255,(c>>16&255)*255/a),g=Math.min(255,(c>>8&255)*255/a),b=Math.min(255,(c&255)*255/a);
			out[i]=a<<24|r<<16|g<<8|b;
		}
		return out;
	}
	/** colours premultiplied (opaque pictures for the effects) and alphas as grey */
	private static void split(int[] p,int[] colour,int[] alpha){
		for(int i=0;i<p.length;i++){
			int c=p[i],a=c>>>24;
			colour[i]=0xFF000000|((c>>16&255)*a/255)<<16|((c>>8&255)*a/255)<<8|(c&255)*a/255;
			alpha[i]=0xFF000000|a<<16|a<<8|a;
		}
	}
	/** where an effect ends on black, white or grey its picture is opaque; inverse keeps the card's alpha */
	private static int[] alphaTarget(int toEffect,int[] alpha){
		if(toEffect<1||toEffect>3)return alpha;
		int[] p=new int[alpha.length];
		java.util.Arrays.fill(p,0xFFFFFFFF);
		return p;
	}
	private static HzModernEffects modern;
	/** One stage's frame as the card window draws it (LiveCardTransition, StackMovie) */
	private static void effectFrame(CardVisualEffect stage,OStack stack,int[] old,int[] end,int[] out,int w,int h,double progress,double seconds){
		if(stage.pixel()!=null){ stage.pixelFrame(stack,old,end,out,w,h,seconds,progress); return; }
		if(stage.effect()==0){ System.arraycopy(old,0,out,0,out.length); return; }
		if(modern==null||modern.width()!=w||modern.height()!=h)modern=new HzModernEffects(w,h);
		if(!modern.frame(stage.effect(),old,end,out,progress))HzEffects.frame(stage.effect(),old,end,out,w,h,progress);
	}

	/**
	 * The card's 2D in VR: picture (pw × ph ARGB; null: an empty screen) on a flat screen SCREEN_DISTANCE ahead at eye level
	 * (the middle of the view), o.screenDegrees() wide, over base (the 3D all round, its clear pixels showing it), or with no
	 * base opaque in a dark room; VR180 sees it from each eye (half the camera distance to the side).
	 */
	static int[] onScreen(int[] base,int[] picture,int pw,int ph,Options o){
		int e=o.eye(),w=2*e,h=e;
		int[] out=base!=null?base:new int[w*h];
		double halfW=SCREEN_DISTANCE*Math.tan(Math.toRadians(o.screenDegrees()/2.0)),halfH=halfW*Math.max(1,ph)/Math.max(1,pw);
		boolean stereo=o.layout().stereo;
		// how many of the picture's pixels one output pixel covers in the middle (more at the screen's sides): that many
		// samples a pixel each way, each interpolated, so text and lines are not broken up where the picture is made smaller
		double ratio=pw/(2*halfW)*SCREEN_DISTANCE/pixelsPerRadian(o);
		int k=Math.max(1,Math.min(4,(int)Math.ceil(ratio-0.05)));
		if(picture!=null)k=Math.max(k,2); // (at least 2 × 2: the screen's edges smooth)
		// the rows and columns the screen can reach (with a pixel to spare), so the rest is passed by quickly
		double reachLat=Math.atan2(halfH,SCREEN_DISTANCE),reachLon=Math.atan2(halfW+o.baselineUm()/2e6,SCREEN_DISTANCE);
		int y0=Math.max(0,(int)((Math.PI/2-reachLat)*h/Math.PI)-1),y1=Math.min(h,(int)Math.ceil((Math.PI/2+reachLat)*h/Math.PI)+1);
		double[] acc=new double[4];
		for(int y=0;y<h;y++){
			boolean near=y>=y0&&y<y1;
			for(int x=0;x<w;x++){
				int c=base!=null?base[y*w+x]:SCREEN_BACKGROUND;
				if(near&&Math.abs(lonOf(x,w,e,stereo))<=reachLon+4*Math.PI/w){
					acc[0]=acc[1]=acc[2]=acc[3]=0;
					for(int j=0;j<k;j++)for(int i=0;i<k;i++){
						double fy=y+(j+0.5)/k,fx=x+(i+0.5)/k;
						double lat=Math.PI/2-fy*Math.PI/h,cl=Math.cos(lat),sl=Math.sin(lat);
						double lon,side;
						if(stereo){ int eye=x/e; lon=(fx-eye*e)*Math.PI/e-Math.PI/2; side=(eye==0?-1:1)*o.baselineUm()/2e6; }
						else{ lon=fx*2*Math.PI/w-Math.PI; side=0; }
						double dx=Math.sin(lon)*cl,dz=-Math.cos(lon)*cl;
						int s=c;
						if(dz<-1e-6){
							double t=SCREEN_DISTANCE/-dz,sx=side+t*dx,sy=t*sl;
							if(Math.abs(sx)<=halfW&&Math.abs(sy)<=halfH){
								if(picture==null)s=base==null?0xFF000000:c;
								else s=over(c,bilinear(picture,pw,ph,(sx+halfW)/(2*halfW)*pw-0.5,(halfH-sy)/(2*halfH)*ph-0.5,base==null));
							}
						}
						acc[0]+=s>>16&255; acc[1]+=s>>8&255; acc[2]+=s&255;
					}
					double n=k*k;
					c=0xFF000000|(int)Math.round(acc[0]/n)<<16|(int)Math.round(acc[1]/n)<<8|(int)Math.round(acc[2]/n);
				}
				out[y*w+x]=c;
			}
		}
		return out;
	}
	/** an output column's direction round from straight ahead (radians) */
	private static double lonOf(int x,int w,int e,boolean stereo){
		return stereo?(x%e+0.5)*Math.PI/e-Math.PI/2:(x+0.5)*2*Math.PI/w-Math.PI;
	}
	/** Output pixels per radian (straight ahead) */
	static double pixelsPerRadian(Options o){ return o.layout().stereo?o.eye()/Math.PI:2*o.eye()/(2*Math.PI); }
	/**
	 * How many times the card's size its 2D is best drawn at for VR (1–4): half as many pixels again as an output pixel takes
	 * straight ahead, so text is drawn sharp at the size it is seen and then made smaller by onScreen's averaging, not drawn
	 * at the card's size and stretched (SwingMediaGfx's scale).
	 */
	static int screenScale(Options o,int cardWidth){
		double halfW=SCREEN_DISTANCE*Math.tan(Math.toRadians(o.screenDegrees()/2.0));
		double needed=pixelsPerRadian(o)/SCREEN_DISTANCE*2*halfW/Math.max(1,cardWidth);
		return Math.max(1,Math.min(4,(int)Math.ceil(needed*1.5-0.1)));
	}
	/** The picture at (u, v) in its pixels (their middles at whole numbers), interpolated with the alpha (opaque: as opaque) */
	private static int bilinear(int[] p,int pw,int ph,double u,double v,boolean opaque){
		int u0=(int)Math.floor(u),v0=(int)Math.floor(v);
		double fu=u-u0,fv=v-v0;
		double a=0,r=0,g=0,b=0;
		for(int j=0;j<2;j++)for(int i=0;i<2;i++){
			int x=Math.min(pw-1,Math.max(0,u0+i)),y=Math.min(ph-1,Math.max(0,v0+j));
			double wgt=(i==0?1-fu:fu)*(j==0?1-fv:fv);
			int c=p[y*pw+x];
			double al=opaque?1:(c>>>24)/255.0;
			a+=wgt*al; r+=wgt*al*(c>>16&255); g+=wgt*al*(c>>8&255); b+=wgt*al*(c&255);
		}
		if(a<=1e-9)return 0;
		int A=(int)Math.round(a*255);
		return A<<24|(int)Math.round(r/a)<<16|(int)Math.round(g/a)<<8|(int)Math.round(b/a);
	}

	/** p (ARGB, its alpha) over the opaque c */
	private static int over(int c,int p){
		int a=p>>>24;
		if(a==0)return c;
		if(a==255)return p;
		int r=((c>>16&255)*(255-a)+(p>>16&255)*a+127)/255,g=((c>>8&255)*(255-a)+(p>>8&255)*a+127)/255,bl=((c&255)*(255-a)+(p&255)*a+127)/255;
		return 0xFF000000|r<<16|g<<8|bl;
	}
	/** a and b mixed: b's share t (0–1); a card switch in VR is a dissolve, whatever its visual effect */
	static int[] blend(int[] a,int[] b,double t){
		if(a==null)return b;
		if(b==null||t<=0)return a;
		if(t>=1)return b;
		int k=(int)Math.round(t*256);
		int[] out=new int[b.length];
		for(int i=0;i<out.length;i++){
			int x=a[i],y=b[i];
			int rb=((x&0xFF00FF)*(256-k)+(y&0xFF00FF)*k)>>>8&0xFF00FF,g=((x&0xFF00)*(256-k)+(y&0xFF00)*k)>>>8&0xFF00;
			out[i]=0xFF000000|rb|g;
		}
		return out;
	}
	/** ARGB into a BGR picture of the same size */
	static void bgr(int[] argb,java.awt.image.BufferedImage img){
		byte[] bgr=((java.awt.image.DataBufferByte)img.getRaster().getDataBuffer()).getData();
		for(int k=0,n=img.getWidth()*img.getHeight();k<n;k++){ int c=argb[k]; bgr[3*k]=(byte)c; bgr[3*k+1]=(byte)(c>>8); bgr[3*k+2]=(byte)(c>>16); }
	}

	/**
	 * A stack timeline in VR from its starting card (StackMovie: the cards it goes to): each card's 3D with the timeline's
	 * camera motions of that card, a card without 3D on the screen, each switch a dissolve as long as its visual effect;
	 * the BGM and sound effects. Plays nothing, as the MP4 export without the scripts.
	 */
	static void writeStack(StackMovie movie,Options o,Path destination,boolean replace,MovieExport.Job job,IntConsumer progress)
			throws IOException {
		Show.Def show=movie.show;
		if(o.toMs()>show.duration())throw new IOException("Choose a time range within a finite animation.");
		OStack source=movie.source;
		synchronized(Emitters3D.class){ PARTICLES.clear(); } // (each export's particles from its own start)
		MovieExport.Options audio=new MovieExport.Options(2,2,o.fps(),o.fromMs(),o.toMs(),0,true);
		Path temp=Files.createTempDirectory(destination.toAbsolutePath().getParent(),".hyperzebra-vr-");
		try{
			movie.openMedia(o.fps(),temp,job,destination);
			ApmpVideo.write(o.video(),o.frames(),(i,img)->{
				long us=o.timeUs(i);
				StackMovie.Shot shot=movie.shot(us);
				int[] now;
				if(shot.effect()!=null&&shot.previous()!=shot.card()){
					// (the 3D dissolves round the viewer, the two cards' 2D go with the effect itself ahead)
					int scale=screenScale(o,movie.width()),pw=movie.width()*scale,ph=movie.height()*scale;
					int[] fromPicture=picture(movie,source,shot.previous(),us,shot.previousShownUs(),job,scale);
					int[] toPicture=picture(movie,source,shot.card(),us,shot.shownUs(),job,scale);
					int[][] round=new int[2][];
					String[] problem=new String[1];
					MovieExport.onEdt(()->{
						round[0]=surroundings(source.GetCardbyId(shot.previous()),o,t->Camera3DTrack.at(show,shot.previous(),t,us),us,problem);
						round[1]=surroundings(source.GetCardbyId(shot.card()),o,t->Camera3DTrack.at(show,shot.card(),t,us),us,problem);
					});
					if(round[0]==null||round[1]==null)throw new IOException("Nothing here can draw 3D: "+problem[0]);
					now=switching(round[0],round[1],fromPicture,toPicture,pw,ph,shot.effect(),-1,source,shot.progress(),
						shot.progress()*shot.effect().durationMillis()/1000.0,shot.progress(),o);
				}else now=view(movie,source,show,shot.card(),o,us,shot.shownUs(),job);
				bgr(now,img);
			},o.sound()&&show.hasSound()?command->MovieExport.showAudio(source,show,audio,temp,command):null,destination,replace,job,progress);
		}finally{
			movie.closeMedia();
			try(var files=Files.newDirectoryStream(temp)){ for(Path f:files)Files.deleteIfExists(f); }catch(IOException ignored){}
			Files.deleteIfExists(temp);
		}
	}
	private static int[] view(StackMovie movie,OStack source,Show.Def show,int cardId,Options o,long us,long shownUs,
			MovieExport.Job job) throws IOException {
		OCard card=source.GetCardbyId(cardId);
		// (the card's 2D drawn as large as it is seen ahead: sharp text)
		int scale=screenScale(o,movie.width());
		int[] picture=picture(movie,source,cardId,us,shownUs,job,scale);
		int pw=movie.width()*scale,ph=movie.height()*scale;
		int[][] out=new int[1][];
		String[] problem=new String[1];
		MovieExport.onEdt(()->out[0]=cardView(card,o,t->Camera3DTrack.at(show,cardId,t,us),us,picture,pw,ph,problem));
		if(out[0]==null)throw new IOException("Nothing here can draw 3D: "+problem[0]);
		return out[0];
	}

	/** A card's 2D in VR at scale: the whole card when it has no 3D, else only the 2D over its 3D */
	private static int[] picture(StackMovie movie,OStack source,int cardId,long us,long shownUs,MovieExport.Job job,int scale) throws IOException {
		return part(source.GetCardbyId(cardId))==null?movie.picture(cardId,us,shownUs,0xFFFFFF,job,scale)
			:movie.overLayer(cardId,us,shownUs,job,scale);
	}

	/** The card shown, its timeline show (a card or stack timeline), into a Vision Pro MOV at destination */
	static void write(OCard card,Show.Def show,Options o,Path destination,boolean replace,MovieExport.Job job,IntConsumer progress)
			throws IOException {
		if(o.toMs()>show.duration())throw new IOException("Choose a time range within a finite animation.");
		Scene3DPart part=Scene3DPanorama.shown(card);
		if(part==null)throw new IOException("This card has no 3D to film. Add a 3D space or a 3D scene first.");
		ONode3D camera=null;
		for(ONode3D n:part.shownNodes())if(n.kind==ONode3D.CAMERA&&n.id==o.camera())camera=n;
		if(camera==null)camera=part.camera();
		ONode3D chosen=camera;
		Timeline.Target target=chosen==null?null:Camera3DTrack.target(chosen);
		MovieExport.Options audio=new MovieExport.Options(2,2,o.fps(),o.fromMs(),o.toMs(),0,true);
		Path temp=Files.createTempDirectory(destination.toAbsolutePath().getParent(),".hyperzebra-vr-");
		java.util.Map<Emitter3D,double[]> particles=new java.util.IdentityHashMap<>();
		try{
			ApmpVideo.write(o.video(),o.frames(),(i,img)->{
				long us=o.timeUs(i);
				int[][] out=new int[1][];
				String[] problem=new String[1];
				MovieExport.onEdt(()->{
					Renderer3D r=Scene3DPart.renderer();
					if(r==null){ problem[0]=String.valueOf(Renderer3D.gpuUnavailableReason()); return; }
					Emitters3D.exportAt(card,us/1e6,particles);
					Scene3DPart.letPosesGo();
					Render3DScene scene=part.scene();
					float[] pos=chosen==null?null:chosen.worldPosition(),rot=chosen==null?null:chosen.worldRotation();
					if(chosen!=null){ scene.camera.fieldOfView=chosen.fieldOfView; scene.camera.near=chosen.near; scene.camera.far=chosen.far; }
					out[0]=frame(r,scene,o,pos,rot,target==null?null:Camera3DTrack.at(show,card.id,target,us),us);
				});
				if(out[0]==null)throw new IOException("Nothing here can draw 3D: "+problem[0]);
				int w=img.getWidth(),h=img.getHeight();
				byte[] bgr=((java.awt.image.DataBufferByte)img.getRaster().getDataBuffer()).getData();
				int[] argb=out[0];
				for(int k=0,n=w*h;k<n;k++){ int c=argb[k]; bgr[3*k]=(byte)c; bgr[3*k+1]=(byte)(c>>8); bgr[3*k+2]=(byte)(c>>16); }
			},o.sound()&&show.hasSound()?command->MovieExport.showAudio(card.stack,show,audio,temp,command):null,destination,replace,job,progress);
		}finally{
			try(var files=Files.newDirectoryStream(temp)){ for(Path f:files)Files.deleteIfExists(f); }catch(IOException ignored){}
			Files.deleteIfExists(temp);
		}
	}
}
