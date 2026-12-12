/**
 * A model's video (VR-SPEC-ja.md §9.6): the stack's MP4 (a VIDE resource, as a button's video) shown as its texture. With
 * videoLayout sideBySide (a spatial video taken in: SpatialBoard) the picture's left half is the base texture and its right
 * half the right eye's (Render3DScene.Material.rightTexture), so a headset shows each eye its own and the card the left eye's;
 * mono shows the whole picture to both. Until its first picture the node's own textures show (a spatial video's poster).
 * <p>
 * Opened when its scene is drawn on the card shown (ONode3D.updateMaterial: apply), through UiHost.openVideoTexture; stepped
 * at each frame (Scene3DPart.animateTick: tick); closed when its card is left, the node is gone, its video changes or the
 * stack closes. On the desktop each new picture is copied into the two textures (their version changes). In the browser the
 * page's 3D draws from the page's video itself (ButtonVideo.pageClip: Texture.videoClip and videoHalf), so the textures only
 * say which clip and half, and their version changes with each picture the page shows (a new frame for WebScene3d to send);
 * where the page has no WebGPU and Java draws the card's scenes, the pixels come too and are copied as on the desktop.
 */
final class Scene3DVideo {
	private static final java.util.Map<ONode3D,Scene3DVideo> OPEN=new java.util.IdentityHashMap<>();
	/** each node's textures, kept from one opening to the next (the page's texture ids stay the same: no new GPU textures) */
	private static final java.util.Map<ONode3D,Render3DScene.Texture[]> KEPT=new java.util.WeakHashMap<>();
	/** the nodes whose video could not be opened, by what was tried (not tried again each frame) and why */
	private static final java.util.Map<ONode3D,String[]> FAILED=new java.util.WeakHashMap<>();

	final ONode3D node; final OStack stack; final ButtonVideo video; final ButtonMedia media; final String key;
	final boolean sideBySide;
	private final Render3DScene.Texture left,right;
	private HzImage shown; private int pictures=-1;
	private boolean ready,playing,held; private int volume;

	private Scene3DVideo(ONode3D node,OStack stack,ButtonVideo video,ButtonMedia media,String key,Render3DScene.Texture[] tex){
		this.node=node; this.stack=stack; this.video=video; this.media=media; this.key=key;
		sideBySide=node.videoSideBySide; left=tex[0]; right=tex[1];
		playing=node.videoPlaying; volume=node.videoVolume;
	}

	/** what the node's video is opened as: another (a new MP4, another layout) closes the one open */
	private static String keyOf(ONode3D n){
		long[] i=n.videoInfo;
		return n.video+","+n.videoSideBySide+","+(i==null?"":i[0]+"x"+i[1]+"/"+i[2]+"/"+i[3])+","+n.textureSmooth;
	}

	/** The material's textures from the node's video once it has a picture (the node's own until then: its poster) */
	static void apply(ONode3D n,Render3DScene.Material m){
		Scene3DVideo v;
		synchronized(OPEN){ v=OPEN.get(n); }
		if(n.video==0){ if(v!=null)close(n); return; }
		String key=keyOf(n);
		if(v!=null&&!v.key.equals(key)){ close(n); v=null; }
		if(v==null){
			if(!shown(n))return; // (another card's world made ahead, a card not shown: the poster)
			String[] failed;
			synchronized(OPEN){ failed=FAILED.get(n); }
			if(failed!=null&&failed[0].equals(key))return;
			v=open(n,key);
			if(v==null)return;
		}
		if(v.ready){ m.baseTexture=v.left; m.rightTexture=v.right; }
	}

	private static Scene3DVideo open(ONode3D n,String key){
		OStack st=n.stack();
		long[] info=n.videoInfo;
		if(info==null&&st!=null){ info=UiHost.get().videoInfo(st,n.video); n.videoInfo=info; key=keyOf(n); }
		if(st==null||info==null||info[0]<2||info[1]<1){ fail(n,key,"The video's size is not known here"); return null; }
		int w=(int)info[0],h=(int)info[1];
		ButtonMedia media=new ButtonMedia(n.video,"","stretch","script",1,"video",w,h,info[2],info[3]!=0,n.videoVolume,false,0,0,0,ChromaKey.NONE);
		ButtonVideo bv;
		Scene3DPart.renderer(); // (the browser: its page first says whether it draws the 3D, else the pixels come too - WebScene3d)
		try{ bv=UiHost.get().openVideoTexture(st,media); }
		catch(java.io.IOException|RuntimeException e){ fail(n,key,e.getMessage()==null?e.toString():e.getMessage()); return null; }
		int tw=n.videoSideBySide?w/2:w;
		Render3DScene.Texture[] tex;
		synchronized(OPEN){ tex=KEPT.get(n); }
		if(tex==null||tex[0].width!=tw||tex[0].height!=h||(tex[1]!=null)!=n.videoSideBySide){
			tex=new Render3DScene.Texture[]{new Render3DScene.Texture(tw,h,new int[tw*h]),n.videoSideBySide?new Render3DScene.Texture(tw,h,new int[tw*h]):null};
			synchronized(OPEN){ KEPT.put(n,tex); }
		}
		int clip=bv.pageClip();
		for(int k=0;k<2;k++){
			Render3DScene.Texture t=tex[k];
			if(t==null)continue;
			t.smooth=n.textureSmooth; t.repeat=false; // (a picture: its edge kept, not the other side's)
			t.videoClip=clip; t.videoHalf=n.videoSideBySide?k+1:0;
			t.version++;
		}
		Scene3DVideo v=new Scene3DVideo(n,st,bv,media,key,tex);
		bv.volume(n.videoVolume,false);
		bv.request(n.videoPlaying,0);
		synchronized(OPEN){ OPEN.put(n,v); FAILED.remove(n); }
		Scene3DPart.playing(n); // (frames are due: tick)
		return v;
	}
	private static void fail(ONode3D n,String key,String why){
		synchronized(OPEN){ FAILED.put(n,new String[]{key,why}); }
	}

	/** Whether the node's card (or its background's card) is the one shown */
	static boolean shown(ONode3D n){
		Scene3DPart p=n.parent instanceof OShape?n.part():null;
		OStack st=n.stack();
		if(p==null||p.shape==null||st==null||st.curCard==null||HZ.stack()!=st)return false;
		Object at=p.shape.parent;
		return at==st.curCard||at instanceof OBackground&&st.curCard.bg==at;
	}

	static boolean isOpen(ONode3D n){ synchronized(OPEN){ return OPEN.containsKey(n); } }
	/** The node's video textures (left or all, right or null) once it has shown a picture, else null (checks) */
	static Render3DScene.Texture[] shownTextures(ONode3D n){
		Scene3DVideo v;
		synchronized(OPEN){ v=OPEN.get(n); }
		return v==null||!v.ready?null:new Render3DScene.Texture[]{v.left,v.right};
	}

	/** Closes the node's video (its textures are kept for the next time) */
	static void close(ONode3D n){
		Scene3DVideo v;
		synchronized(OPEN){ v=OPEN.remove(n); }
		if(v!=null)v.video.close();
	}

	/** The stack closes: its videos with it */
	static void stackClosed(OStack st){
		java.util.List<ONode3D> list=new java.util.ArrayList<>();
		synchronized(OPEN){ for(Scene3DVideo v:OPEN.values())if(v.stack==st)list.add(v.node); }
		for(ONode3D n:list)close(n);
	}

	/** The 3D clock stopped (the card edited) or goes on: the videos stand still with it */
	static void clockChanged(boolean stopped){
		java.util.List<Scene3DVideo> list;
		synchronized(OPEN){ list=new java.util.ArrayList<>(OPEN.values()); }
		for(Scene3DVideo v:list){
			if(stopped&&v.playing&&!v.held){ v.held=true; v.video.request(false,-1); }
			else if(!stopped&&v.held){ v.held=false; v.video.request(v.playing,-1); }
		}
	}

	/**
	 * At each frame: the videos follow their nodes (playing, volume, a time asked for, from the start again at the end) and
	 * take their new pictures; those not shown any more close. The scene parts whose pictures changed (to be drawn again).
	 */
	static java.util.Set<Scene3DPart> tick(){
		java.util.List<Scene3DVideo> list;
		synchronized(OPEN){ if(OPEN.isEmpty())return java.util.Set.of(); list=new java.util.ArrayList<>(OPEN.values()); }
		java.util.Set<Scene3DPart> changed=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<>());
		for(Scene3DVideo v:list){
			Scene3DPart p=v.node.parent instanceof OShape?v.node.part():null;
			if(p==null||!p.nodes.contains(v.node)||v.node.video==0||!shown(v.node)){
				close(v.node);
				if(p!=null)changed.add(p); // (its poster again)
				continue;
			}
			if(v.step())changed.add(p);
		}
		return changed;
	}

	/** True when its picture changed */
	private boolean step(){
		ONode3D n=node;
		if(n.videoVolume!=volume){ volume=n.videoVolume; video.volume(volume,false); }
		double seek=n.videoSeek;
		if(!Double.isNaN(seek)){
			n.videoSeek=Double.NaN;
			playing=n.videoPlaying;
			video.request(playing&&!held,Math.min(media.endMs()*1000,(long)(seek*1e6)));
		}else if(n.videoPlaying!=playing){
			playing=n.videoPlaying;
			if(!held)video.request(playing,-1);
		}
		String state=video.state();
		if(state.equals("ended")&&playing&&!held&&n.videoLoop)video.request(true,0);
		boolean changed=false;
		if(video.pageClip()!=0){ // the browser: the page draws the video's picture itself, the textures' version says it changed
			int k=video.pictures();
			if(k>0&&k!=pictures){ pictures=k; changed=true; }
		}
		// its pixels: the desktop's, and the browser's where the scenes are drawn in Java (no WebGPU)
		HzImage img=video.frame();
		if(img!=null&&img!=shown&&img.width>=left.width&&img.height>=left.height){
			shown=img;
			int w=img.width,tw=left.width;
			for(int y=0;y<left.height;y++){
				System.arraycopy(img.argb,y*w,left.argb,y*tw,tw);
				if(right!=null)System.arraycopy(img.argb,y*w+(w-tw),right.argb,y*tw,tw);
			}
			changed=true;
		}
		if(!changed)return false;
		left.version++;
		if(right!=null)right.version++;
		if(!ready){ ready=true; n.changed(); }
		return true;
	}

	/** The video's time now (seconds; 0 when it is not open) */
	static double time(ONode3D n){
		Scene3DVideo v;
		synchronized(OPEN){ v=OPEN.get(n); }
		return v==null?0:v.video.timeUs()/1e6;
	}

	/** none, closed (its card not shown), unavailable (why: videoProblem), or the player's: loading, playing, paused, ended … */
	static String state(ONode3D n){
		if(n.video==0)return "none";
		Scene3DVideo v;
		String[] failed;
		synchronized(OPEN){ v=OPEN.get(n); failed=FAILED.get(n); }
		if(v!=null)return v.video.state();
		return failed!=null&&failed[0].equals(keyOf(n))?"unavailable":"closed";
	}
	/** Why it could not play (empty: it can) */
	static String problem(ONode3D n){
		Scene3DVideo v;
		String[] failed;
		synchronized(OPEN){ v=OPEN.get(n); failed=FAILED.get(n); }
		if(v!=null)return v.video.error();
		return failed!=null&&failed[0].equals(keyOf(n))?failed[1]:"";
	}

	/** The stack's own MP4 a script names (its id or name; empty or none: 0), or -1 when it has none so named */
	static int resource(OStack st,String v){
		String s=v.trim();
		if(s.isEmpty()||s.equalsIgnoreCase("none"))return 0;
		if(st==null||st.rsrc==null)return -1;
		if(s.matches("-?[0-9]+")){
			try{ int id=Integer.parseInt(s); return st.rsrc.getFileName1(id,"VIDE")!=null?id:-1; }catch(NumberFormatException e){ return -1; }
		}
		int id=st.rsrc.getRsrcIdAll(s,"VIDE");
		return id!=0&&st.rsrc.getFileName1(id,"VIDE")!=null?id:-1;
	}

	/**
	 * What an MP4's own boxes say (moov: mvhd's length, each trak's handler, the video track's tkhd size): {width, height,
	 * length in ms, 1 with sound}, or null when it is not an MP4 with a video track (rotation is not read: the desktop's
	 * FFprobe reads it, UiHost.videoInfo)
	 */
	static long[] mp4Info(byte[] b){
		if(b==null||b.length<16)return null;
		long[] out={0,0,0,0};
		boolean[] video={false};
		if(!boxes(b,0,b.length,out,video,0)||!video[0]||out[0]<2||out[1]<1)return null;
		return out;
	}
	private static boolean boxes(byte[] b,int from,int to,long[] out,boolean[] video,int depth){
		boolean any=false;
		for(int at=from;at+8<=to;){
			long size=u32(b,at);
			String type=new String(b,at+4,4,java.nio.charset.StandardCharsets.ISO_8859_1);
			int head=8;
			if(size==1&&at+16<=to){ size=u32(b,at+8)<<32|u32(b,at+12); head=16; }
			else if(size==0)size=to-at;
			if(size<head||at+size>to)return any;
			int body=at+head,end=(int)(at+size);
			switch(type){
				case "moov": any|=boxes(b,body,end,out,video,depth+1); break;
				case "trak":{
					long[] t={0,0,0,0}; boolean[] kind={false,false}; // video, sound
					trak(b,body,end,t,kind);
					if(kind[0]&&!video[0]){ video[0]=true; out[0]=t[0]; out[1]=t[1]; }
					if(kind[1])out[3]=1;
					any=true; break;
				}
				case "mvhd":{
					int v=b[body]&255;
					long scale=v==1?u32(b,body+20):u32(b,body+12),dur=v==1?u32(b,body+24)<<32|u32(b,body+28):u32(b,body+16);
					if(scale>0)out[2]=dur*1000/scale;
					break;
				}
				default: break;
			}
			at=end;
		}
		return any;
	}
	/** a track: its tkhd size (16.16) and its handler (mdia/hdlr: vide, soun) */
	private static void trak(byte[] b,int from,int to,long[] t,boolean[] kind){
		for(int at=from;at+8<=to;){
			long size=u32(b,at);
			if(size<8||at+size>to)return;
			String type=new String(b,at+4,4,java.nio.charset.StandardCharsets.ISO_8859_1);
			int body=at+8,end=(int)(at+size);
			if(type.equals("tkhd")&&end-body>=84){
				int v=b[body]&255,o=body+(v==1?88:76);
				if(o+8<=end){ t[0]=u32(b,o)>>16; t[1]=u32(b,o+4)>>16; }
			}else if(type.equals("mdia"))trak(b,body,end,t,kind);
			else if(type.equals("hdlr")&&end-body>=12){
				String h=new String(b,body+8,4,java.nio.charset.StandardCharsets.ISO_8859_1);
				if(h.equals("vide"))kind[0]=true;
				if(h.equals("soun"))kind[1]=true;
			}
			at=end;
		}
	}
	private static long u32(byte[] b,int at){ return (b[at]&255L)<<24|(b[at+1]&255L)<<16|(b[at+2]&255L)<<8|(b[at+3]&255L); }

	/** videoInfo as saved ("width,height,ms,sound"), or null */
	static long[] info(String text){
		String[] p=text.split(",");
		if(p.length!=4)return null;
		try{
			long[] i=new long[4];
			for(int k=0;k<4;k++)i[k]=Long.parseLong(p[k].trim());
			return i[0]>=2&&i[1]>=1&&i[0]*i[1]<=ButtonVideo.MAX_PIXELS&&i[2]>=0?i:null;
		}catch(NumberFormatException e){ return null; }
	}
}
