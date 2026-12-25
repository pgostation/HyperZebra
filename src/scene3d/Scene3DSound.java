import java.util.ArrayList;
import java.util.List;

/**
 * Sounds placed in 3D (3D-BASIC-SPEC-ja.md §4.5, 立体音響): {@code play "name" at <node> [looping]} plays a sound of the stack
 * from a node, heard from the scene's main camera: louder the nearer (the inverse of the distance from 1 m on, nothing past
 * the node's soundRange, its soundVolume on top), to the left or right as it is seen. One sound a node (a new one stops the
 * one before); {@code play stop at <node>} stops it, {@code play stop} stops them all. The gains follow the node and the
 * camera as they move (Scene3DStepper.poll); a node no longer shown stops. The host plays the samples (SoundChannels.Output: the
 * mixer on the desktop, WebAudio in the browser); the sounds are on a sound channel, with its level (SOUND-MIXER-SPEC-ja.md).
 */
final class Scene3DSound {
	private Scene3DSound(){}

	/** below this distance (m) a sound is as loud as it is */
	static final float NEAR=1;

	private static final class Playing {
		final ONode3D node; final String name; final boolean looping; final SoundChannels.Playing voice;
		float left=-1,right=-1;
		float[] placed;
		Playing(ONode3D node,String name,boolean looping,SoundChannels.Playing voice){ this.node=node; this.name=name; this.looping=looping; this.voice=voice; }
	}
	private static final List<Playing> PLAYING=new ArrayList<>();

	/**
	 * Plays a sound from a node on a sound channel, coming in over fade seconds; the one it played goes out as long. False when
	 * the stack has no sound of that name (the result). On a channel with a name the sound the node loops already goes on.
	 */
	static synchronized boolean play(ONode3D n,String name,boolean looping,OSoundChannel channel,double fade){
		if(channel.named()&&looping)for(Playing p:PLAYING)if(p.node==n&&p.looping&&p.name.equalsIgnoreCase(name)&&p.voice.channel==channel&&SoundChannels.playing(p.voice))return true;
		if(!channel.named())stop(n,fade);
		SoundChannels.Playing v=SoundChannels.play3D(n.stack(),channel,name,looping,fade);
		if(v==null)return false; // (on a channel with a name the one before goes on then)
		if(channel.named())stop(n,fade);
		Playing p=new Playing(n,name,looping,v);
		PLAYING.add(p);
		tune(p);
		return true;
	}
	static synchronized void stop(ONode3D n,double fade){
		for(Playing p:new ArrayList<>(PLAYING))if(p.node==n){ SoundChannels.stop(p.voice,fade); PLAYING.remove(p); }
	}
	static synchronized void stopAll(){
		for(Playing p:PLAYING)SoundChannels.stop(p.voice,SoundChannels.NO_FADE);
		PLAYING.clear();
	}
	/** play stop on a numbered sound channel: the sounds of the nodes, but those on a channel with a name */
	static synchronized void stopNumbered(double fade){
		for(Playing p:new ArrayList<>(PLAYING))if(!p.voice.channel.named()){ SoundChannels.stop(p.voice,fade); PLAYING.remove(p); }
	}
	/** the sound a node plays now (its sound3D), "done" when none (as HyperCard's the sound) */
	static synchronized String soundOf(ONode3D n){
		for(Playing p:PLAYING)if(p.node==n&&SoundChannels.playing(p.voice))return p.name;
		return "done";
	}
	/** the left and right gains a node's sound plays at now, or null */
	static synchronized float[] gainsOf(ONode3D n){
		for(Playing p:PLAYING)if(p.node==n)return new float[]{p.left,p.right};
		return null;
	}

	/** The gains made again for where things are now; sounds whose node is not shown any more stop; how long until the next (nanos), -1: none plays */
	static synchronized long poll(List<Scene3DPart> shown){
		if(PLAYING.isEmpty())return -1;
		for(Playing p:new ArrayList<>(PLAYING)){
			Scene3DPart part=p.node.part();
			boolean seen=part!=null&&p.node.isShown()&&part.nodes.contains(p.node);
			if(seen){ seen=false; for(Scene3DPart s:shown)if(s==part||s.shownNodes().contains(p.node))seen=true; }
			if(!seen){ SoundChannels.stop(p.voice,SoundChannels.NO_FADE); PLAYING.remove(p); continue; }
			if(!SoundChannels.playing(p.voice)){ PLAYING.remove(p); continue; }
			tune(p);
		}
		return PLAYING.isEmpty()?-1:16_000_000L;
	}

	private static void tune(Playing p){
		// (where it is, for a host that places sounds itself: told when it moved a centimetre or its loudness changed)
		float[] at=p.node.worldPosition();
		float[] now={at[0],at[1],at[2],p.node.soundVolume,Math.max(NEAR,p.node.soundRange)};
		boolean moved=p.placed==null;
		for(int i=0;!moved&&i<5;i++)moved=Math.abs(now[i]-p.placed[i])>(i<3?0.01f:1e-3f);
		if(moved){ p.placed=now; SoundChannels.place(p.voice,now[0],now[1],now[2],now[3],now[4]); }
		float[] g=gains(p.node);
		if(Math.abs(g[0]-p.left)<1e-3f&&Math.abs(g[1]-p.right)<1e-3f)return;
		p.left=g[0]; p.right=g[1];
		SoundChannels.gains(p.voice,g[0],g[1]);
	}

	/** How loud a node's sound is in each ear: heard from its scene's main camera (or the scene's origin, looking along -z) */
	static float[] gains(ONode3D n){
		Scene3DPart part=n.part();
		ONode3D cam=part==null?null:part.camera();
		float[] src=n.worldPosition();
		float[] at=cam==null?new float[3]:cam.worldPosition();
		float[] right=cam==null?new float[]{1,0,0}:Math3D.rotate(cam.worldRotation(),new float[]{1,0,0});
		float dx=src[0]-at[0],dy=src[1]-at[1],dz=src[2]-at[2];
		float d=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
		float range=Math.max(NEAR,n.soundRange);
		float loud=NEAR/Math.max(NEAR,d);
		if(d>=range)loud=0;
		else if(d>range*0.8f)loud*=(range-d)/(range*0.2f); // (fading out towards the edge of its range)
		loud*=Math.max(0,Math.min(1,n.soundVolume/100f));
		float pan=d<1e-4f?0:Math.max(-1,Math.min(1,(dx*right[0]+dy*right[1]+dz*right[2])/d));
		double a=(pan+1)*Math.PI/4;
		float l=(float)Math.min(1,Math.sqrt(2)*Math.cos(a)),r=(float)Math.min(1,Math.sqrt(2)*Math.sin(a));
		return new float[]{l*loud,r*loud};
	}
}
