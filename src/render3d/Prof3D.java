/**
 * Where a 3D frame's time goes (measuring only): -Dhz.prof3d=true turns it on, else every call is a constant false test.
 * Each phase keeps its total, count and longest time; {@link #report} gives them as a table (ms per frame counted by
 * {@link #frame}). Phases may nest (DRAW_CARD holds SCENE_BUILD, the GPU's phases and PAINT): the table says so.
 */
final class Prof3D {
	private Prof3D(){}

	/** -Dhz.prof3d=true, or the Game Monitor's 3D Details… while its window is open */
	static volatile boolean ON=Boolean.getBoolean("hz.prof3d");

	static final int SCRIPTS=0,STEP3D=1,PHYSICS=2,DRAW_CARD=3,SCENE_BUILD=4,GPU_PREP=5,GPU_UPLOAD=6,GPU_ENCODE=7,GPU_WAIT=8,
		READBACK=9,VIEW_BLEND=10,PAINT=11,SOFT_RENDER=12,BOARDS=13,PART_PAINT=14,SHAPE_RENDER=15,SHAPE_GETRGB=16,SHAPE_DIFF=17,HOST_UPLOAD=18,COUNT=19;
	private static final String[] NAMES={"scripts (message drain)","3D poll (triggers, physics, sound)","  physics",
		"card draw (all)","  scene build (nodes → Render3DScene)","  gpu: draw list + uniforms","  gpu: mesh/texture upload",
		"  gpu: encode + submit","  gpu: wait for the frame","  gpu: read back + RGBA→ARGB","  views blended","  picture onto card (drawImage)",
		"  software render","  boards (parts in 3D)","3D part paint (all of Scene3DPart.paint)",
		"  shape picture: render into BufferedImage","  shape picture: getRGB","  shape picture: diff + copy","  host: picture to canvas (setRGB)"};

	/** The desktop: each paint of a 3D part counts as a frame (the player counts its own draws) */
	static boolean paintFrames;

	private static final long[] total=new long[COUNT],max=new long[COUNT];
	private static final int[] count=new int[COUNT];
	private static int frames;
	private static long frameStart,frameTotal;

	/** Now (nanos), or 0 when off */
	static long t(){ return ON?System.nanoTime():0L; }

	/** A phase that began at start (from {@link #t}) has ended */
	static void add(int phase,long start){
		if(!ON)return;
		long d=System.nanoTime()-start;
		synchronized(Prof3D.class){ total[phase]+=d; count[phase]++; if(d>max[phase])max[phase]=d; }
	}

	/** A frame was shown (the time since the last one counted as the frame's wall time) */
	static synchronized void frame(){
		if(!ON)return;
		long now=System.nanoTime();
		if(frameStart!=0){ frames++; frameTotal+=now-frameStart; }
		frameStart=now;
	}

	static synchronized void reset(){
		java.util.Arrays.fill(total,0); java.util.Arrays.fill(max,0); java.util.Arrays.fill(count,0);
		frames=0; frameTotal=0; frameStart=0;
	}

	/** The table: per phase ms per frame, calls, average and longest call */
	static synchronized String report(){
		StringBuilder b=new StringBuilder();
		int f=Math.max(1,frames);
		b.append(String.format(java.util.Locale.ROOT,"frames %d, wall %.2f ms/frame (%.1f fps)%n",frames,frameTotal/1e6/f,frames==0?0:1e9*frames/frameTotal));
		b.append(String.format(java.util.Locale.ROOT,"%-40s %10s %7s %9s %9s%n","phase","ms/frame","calls","avg ms","max ms"));
		for(int i=0;i<COUNT;i++){
			if(count[i]==0)continue;
			b.append(String.format(java.util.Locale.ROOT,"%-40s %10.3f %7d %9.3f %9.3f%n",NAMES[i],total[i]/1e6/f,count[i],total[i]/1e6/count[i],max[i]/1e6));
		}
		return b.toString();
	}
}
