import java.awt.image.BufferedImage;
import java.awt.image.DataBufferByte;
import java.io.BufferedOutputStream;
import java.io.IOException;
import java.io.OutputStream;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.ArrayList;
import java.util.List;
import java.util.function.IntConsumer;

/**
 * Immersive video for Apple Vision Pro (VR-SPEC-ja.md §8): HEVC ('hvc1') in a MOV whose video sample entry carries the
 * Apple Projected Media Profile's 'vexu' box - the projection ('proj'/'prji': equirectangular for 360°, half equirectangular
 * for 180°) and, for stereo, both eyes ('eyes'/'stri'), the hero eye ('hero'), the camera baseline in micrometres
 * ('cams'/'blin') and the frame packing ('pack'/'pkin': side by side, left eye on the left). FFmpeg encodes; the box is put in
 * afterwards (FFmpeg writes the 'moov' after the samples, so no chunk offset moves). FFmpeg 8 reads the box back as its
 * Spherical Mapping and Stereo 3D side data.
 */
final class ApmpVideo {
	/** what the frames show */
	enum Layout {
		/** 360°, one picture, twice as wide as high */
		MONO_360("equi",false,2),
		/** 180°, the left eye's square on the left and the right eye's on the right */
		STEREO_180("hequ",true,2);
		final String projection; final boolean stereo; final int aspect;
		Layout(String projection,boolean stereo,int aspect){ this.projection=projection; this.stereo=stereo; this.aspect=aspect; }
	}
	/** how both eyes are put in a projected source (STEREO_180) */
	enum SourcePacking { SIDE_BY_SIDE, TOP_BOTTOM }

	static final int DEFAULT_BASELINE_UM=64_000;
	static final int AUDIO_RATE=48_000;

	private ApmpVideo(){}

	// ================================================================== the box

	/** the 'vexu' box for a layout; baselineUm only for stereo */
	static byte[] vexu(Layout layout,int baselineUm){
		byte[] proj=box("proj",full("prji",ascii(layout.projection)));
		if(!layout.stereo)return box("vexu",proj);
		byte[] eyes=box("eyes",cat(full("stri",new byte[]{3}),full("hero",new byte[]{1}),
			box("cams",full("blin",u32(baselineUm)))));
		return box("vexu",cat(eyes,proj,box("pack",full("pkin",ascii("side")))));
	}

	/**
	 * The MOV with vexu at the end of its video track's first sample entry (every box around it grown). The 'moov' must come
	 * after the 'mdat'; a MOV that already has a 'vexu', or that cannot be marked, is an IOException.
	 */
	static byte[] mark(byte[] mov,byte[] vexu) throws IOException {
		int moov=-1,mdat=-1;
		for(int at=0;at+8<=mov.length;){
			long size=u32(mov,at);
			if(size==1&&at+16<=mov.length)size=u64(mov,at+8);
			else if(size==0)size=mov.length-at;
			if(size<8||at+size>mov.length)throw new IOException("The movie FFmpeg wrote cannot be read");
			String type=type(mov,at+4);
			if(type.equals("moov"))moov=at;
			if(type.equals("mdat")&&mdat<0)mdat=at;
			at+=(int)size;
		}
		if(moov<0||mdat<0||moov<mdat)throw new IOException("The movie box is not after the samples");
		int[] path=new int[7];
		path[0]=moov;
		int trak=-1;
		for(int at=moov+8,end=moov+size(mov,moov);at+8<=end;at+=size(mov,at)){
			if(size(mov,at)<8)break;
			if(type(mov,at+4).equals("trak")&&handler(mov,at).equals("vide")){ trak=at; break; }
		}
		if(trak<0)throw new IOException("The movie has no video track");
		path[1]=trak;
		String[] down={"mdia","minf","stbl","stsd"};
		int box=trak;
		for(int i=0;i<down.length;i++){
			box=child(mov,box,down[i]);
			if(box<0)throw new IOException("The movie's video track has no "+down[i]);
			path[i+2]=box;
		}
		int entry=box+16; // stsd: header, version/flags, entry count
		if(entry+8>box+size(mov,box))throw new IOException("The movie's video track has no sample description");
		path[6]=entry;
		int entrySize=size(mov,entry);
		for(int at=entry+8+78;at+8<=entry+entrySize;at+=Math.max(8,size(mov,at)))
			if(type(mov,at+4).equals("vexu"))throw new IOException("The movie is already marked");
		int insert=entry+entrySize;
		byte[] out=new byte[mov.length+vexu.length];
		System.arraycopy(mov,0,out,0,insert);
		System.arraycopy(vexu,0,out,insert,vexu.length);
		System.arraycopy(mov,insert,out,insert+vexu.length,mov.length-insert);
		for(int at:path)put32(out,at,size(mov,at)+vexu.length);
		return out;
	}

	// ================================================================== writing

	/** frames for write: draws frame i (of frames) into a TYPE_3BYTE_BGR picture of the movie's size */
	interface Frames { void draw(int frame,BufferedImage output) throws IOException; }

	/** what to make: the layout, the whole frame's size, frames per second, the stereo baseline */
	record Options(Layout layout,int width,int height,int fps,int baselineUm){
		Options {
			if(width<16||height<16||width>8192||height>4096||(width&1)!=0||(height&1)!=0)
				throw new IllegalArgumentException("Choose an even width up to 8192 and an even height up to 4096.");
			if(width!=height*layout.aspect)
				throw new IllegalArgumentException(layout.stereo?"A VR180 video is two square eyes side by side: twice as wide as high."
					:"A 360° video is twice as wide as high.");
			if(fps<1||fps>60)throw new IllegalArgumentException("Choose 1 to 60 frames per second.");
			if(layout.stereo&&(baselineUm<1_000||baselineUm>1_000_000))throw new IllegalArgumentException("Choose a camera distance from 1 to 1000 mm.");
		}
	}

	/**
	 * Draws frames 0..frames-1 into a marked MOV at destination; audio (null: none) adds FFmpeg's second input and gives the
	 * filter for it (MovieExport's timeline sound, or file(path)); it becomes AAC, cut to the video's length. Until it is finished, the destination is left as it was; cancelled or failed, nothing
	 * is left behind.
	 */
	static void write(Options options,int frames,Frames source,MovieExport.AudioInput audio,Path destination,boolean replace,
			MovieExport.Job job,IntConsumer progress) throws IOException {
		if(frames<1)throw new IOException("There are no frames to write.");
		Path target=target(destination,replace);
		Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-apmp-");
		try{
			Path encoded=temp.resolve("video.mov"),errors=temp.resolve("encoder.log");
			List<String> command=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error",
				"-nostdin","-y","-f","rawvideo","-pix_fmt","bgr24","-s",options.width()+"x"+options.height(),
				"-framerate",Integer.toString(options.fps()),"-i","pipe:0"));
			String filter=audio==null?null:audio.add(command);
			command.addAll(List.of("-map","0:v:0"));
			hevc(command);
			if(filter!=null)command.addAll(List.of("-map","1:a:0","-af",filter,"-c:a","aac","-b:a","192k","-ar",Integer.toString(AUDIO_RATE),
				"-ac","2","-shortest"));
			command.addAll(List.of("-f","mov",encoded.toString()));
			Process encoder=job.start(command,errors,false);
			try{
				BufferedImage output=new BufferedImage(options.width(),options.height(),BufferedImage.TYPE_3BYTE_BGR);
				byte[] bytes=((DataBufferByte)output.getRaster().getDataBuffer()).getData();
				int reported=-1;
				try(OutputStream pipe=new BufferedOutputStream(encoder.getOutputStream(),1<<20)){
					for(int i=0;i<frames;i++){
						job.check();
						source.draw(i,output);
						job.check();
						pipe.write(bytes);
						int percent=(int)((i+1L)*95/frames);
						if(percent!=reported){ progress.accept(percent); reported=percent; }
					}
				}catch(IOException e){
					job.check();
					throw MovieExport.encoderError(errors,e);
				}
				job.completed(encoder,errors);
			}finally{ job.release(encoder); }
			finish(encoded,options.layout(),options.baselineUm(),temp,target,replace,job);
			progress.accept(100);
		}finally{ clean(temp); }
	}

	/**
	 * Frames given one at a time (a run with the stack's scripts: ScriptedMovie draws each when its clock reaches it): a
	 * video-only HEVC MOV, then the sound muxed in (copied video) and the Vision Pro marks put on, published at the target.
	 */
	static final class Pipe implements AutoCloseable {
		private final Options options;
		private final Path temp,encoded,errors;
		private final MovieExport.Job job;
		private final Process encoder;
		private final OutputStream pipe;
		private boolean closed;
		Pipe(Options options,Path temp,MovieExport.Job job) throws IOException {
			this.options=options; this.temp=temp; this.job=job;
			encoded=temp.resolve("vr-video.mov"); errors=temp.resolve("vr-encoder.log");
			List<String> command=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error",
				"-nostdin","-y","-f","rawvideo","-pix_fmt","bgr24","-s",options.width()+"x"+options.height(),
				"-framerate",Integer.toString(options.fps()),"-i","pipe:0","-map","0:v:0"));
			hevc(command);
			command.addAll(List.of("-f","mov",encoded.toString()));
			encoder=job.start(command,errors,false);
			pipe=new BufferedOutputStream(encoder.getOutputStream(),1<<20);
		}
		/** One frame (BGR, the video's size) */
		void write(BufferedImage frame) throws IOException {
			try{ pipe.write(((DataBufferByte)frame.getRaster().getDataBuffer()).getData()); }
			catch(IOException e){ job.check(); throw MovieExport.encoderError(errors,e); }
		}
		/** The end: the sound (a WAV, null: none) muxed in, marked, at target */
		void finish(Path wav,Path target,boolean replace) throws IOException {
			closed=true;
			pipe.close();
			job.completed(encoder,errors);
			Path video=encoded;
			if(wav!=null){
				video=temp.resolve("vr-sound.mov");
				Process mux=job.start(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error","-nostdin","-y",
					"-i",encoded.toString(),"-i",wav.toString(),"-map","0:v:0","-map","1:a:0","-c:v","copy","-c:a","aac","-b:a","192k",
					"-ar",Integer.toString(AUDIO_RATE),"-ac","2","-f","mov",video.toString()),errors,false);
				try{ job.completed(mux,errors); }finally{ job.release(mux); }
			}
			ApmpVideo.finish(video,options.layout(),options.baselineUm(),temp,target(target,replace),replace,job);
		}
		@Override public void close(){
			if(!closed)try{ pipe.close(); }catch(IOException ignored){}
			job.release(encoder);
		}
	}

	/** A sound file as write's audio, as it is */
	static MovieExport.AudioInput file(Path path){
		return command->{ command.addAll(List.of("-i",path.toString())); return "aresample="+AUDIO_RATE; };
	}

	/**
	 * A projected video made elsewhere (equirectangular 360°, or VR180 with both eyes side by side or one above the other)
	 * re-encoded as HEVC and marked for Vision Pro; its first audio track, if any, becomes AAC.
	 */
	static void convert(Path source,Layout layout,SourcePacking packing,int baselineUm,Path destination,boolean replace,
			MovieExport.Job job,IntConsumer progress) throws IOException {
		if(!Files.isRegularFile(source))throw new IOException("Choose a video file to convert.");
		Path target=target(destination,replace);
		Path temp=Files.createTempDirectory(target.getParent(),".hyperzebra-apmp-");
		try{
			Path encoded=temp.resolve("video.mov"),errors=temp.resolve("encoder.log");
			String fit=layout.stereo&&packing==SourcePacking.TOP_BOTTOM
				?"[0:v:0]crop=iw:ih/2:0:0[l];[0:v:0]crop=iw:ih/2:0:ih/2[r];[l][r]hstack,scale=trunc(iw/2)*2:trunc(ih/2)*2[v]"
				:"[0:v:0]scale=trunc(iw/2)*2:trunc(ih/2)*2[v]";
			List<String> command=new ArrayList<>(List.of(ButtonVideoTools.tool("ffmpeg"),"-hide_banner","-loglevel","error",
				"-nostdin","-y","-i",source.toString(),"-filter_complex",fit,"-map","[v]"));
			hevc(command);
			command.addAll(List.of("-map","0:a:0?","-c:a","aac","-b:a","192k","-ar",Integer.toString(AUDIO_RATE),"-ac","2",
				"-f","mov",encoded.toString()));
			progress.accept(0);
			Process encoder=job.start(command,errors,false);
			try{ job.completed(encoder,errors); }finally{ job.release(encoder); }
			int[] size=videoSize(encoded);
			if(size[0]!=size[1]*layout.aspect)
				throw new IOException(layout.stereo?"This video's eyes are not square ("+size[0]+"×"+size[1]+" after packing side by side)."
					:"This video is not twice as wide as high ("+size[0]+"×"+size[1]+"): it is not an equirectangular 360° video.");
			finish(encoded,layout,baselineUm,temp,target,replace,job);
			progress.accept(100);
		}finally{ clean(temp); }
	}

	/** HEVC that Apple players take: 'hvc1', 8-bit 4:2:0 */
	private static void hevc(List<String> command){
		command.addAll(List.of("-c:v","libx265","-preset",System.getProperty("hz.apmp.preset","fast"),"-crf","20",
			"-x265-params","log-level=error","-tag:v","hvc1","-pix_fmt","yuv420p"));
	}

	private static void finish(Path encoded,Layout layout,int baselineUm,Path temp,Path target,boolean replace,
			MovieExport.Job job) throws IOException {
		job.check();
		Path marked=temp.resolve("marked.mov");
		Files.write(marked,mark(Files.readAllBytes(encoded),vexu(layout,baselineUm)));
		job.publish(marked,target,replace);
	}

	private static Path target(Path destination,boolean replace) throws IOException {
		Path target=destination.toAbsolutePath().normalize();
		if(Files.isDirectory(target))throw new IOException("Choose a MOV file, not a folder.");
		if(!replace&&Files.exists(target))throw new IOException("The file already exists.");
		return target;
	}

	private static void clean(Path temp){
		try(var files=Files.newDirectoryStream(temp)){ for(Path f:files)Files.deleteIfExists(f); }catch(IOException ignored){}
		try{ Files.deleteIfExists(temp); }catch(IOException ignored){}
	}

	/** the width and height in the video track's first sample entry */
	static int[] videoSize(Path mov) throws IOException {
		byte[] b=Files.readAllBytes(mov);
		for(int at=0;at+8<=b.length;at+=Math.max(8,size(b,at))){
			if(!type(b,at+4).equals("moov"))continue;
			for(int t=at+8;t+8<=at+size(b,at);t+=Math.max(8,size(b,t))){
				if(!type(b,t+4).equals("trak")||!handler(b,t).equals("vide"))continue;
				int box=t;
				for(String name:new String[]{"mdia","minf","stbl","stsd"}){ box=child(b,box,name); if(box<0)throw new IOException("No sample description"); }
				int entry=box+16;
				return new int[]{(b[entry+32]&255)<<8|(b[entry+33]&255),(b[entry+34]&255)<<8|(b[entry+35]&255)};
			}
		}
		throw new IOException("The movie has no video track");
	}

	// ================================================================== bytes

	private static int child(byte[] b,int parent,String type){
		for(int at=parent+8,end=parent+size(b,parent);at+8<=end;){
			int s=size(b,at);
			if(s<8)return -1;
			if(type(b,at+4).equals(type))return at;
			at+=s;
		}
		return -1;
	}
	private static String handler(byte[] b,int trak){
		int mdia=child(b,trak,"mdia");
		if(mdia<0)return "";
		int hdlr=child(b,mdia,"hdlr");
		return hdlr<0||hdlr+20>b.length?"":type(b,hdlr+16);
	}
	private static byte[] box(String type,byte[] payload){ return cat(u32(8+payload.length),ascii(type),payload); }
	private static byte[] full(String type,byte[] payload){ return box(type,cat(new byte[4],payload)); }
	private static byte[] cat(byte[]... parts){
		int n=0; for(byte[] p:parts)n+=p.length;
		byte[] out=new byte[n]; int at=0;
		for(byte[] p:parts){ System.arraycopy(p,0,out,at,p.length); at+=p.length; }
		return out;
	}
	private static byte[] ascii(String s){ return s.getBytes(StandardCharsets.ISO_8859_1); }
	private static byte[] u32(int v){ return new byte[]{(byte)(v>>>24),(byte)(v>>>16),(byte)(v>>>8),(byte)v}; }
	private static int size(byte[] b,int at){ return (int)u32(b,at); }
	private static long u32(byte[] b,int at){ return ((b[at]&255L)<<24)|((b[at+1]&255L)<<16)|((b[at+2]&255L)<<8)|(b[at+3]&255L); }
	private static long u64(byte[] b,int at){ return (u32(b,at)<<32)|u32(b,at+4); }
	private static String type(byte[] b,int at){ return new String(b,at,4,StandardCharsets.ISO_8859_1); }
	private static void put32(byte[] b,int at,int v){ b[at]=(byte)(v>>>24); b[at+1]=(byte)(v>>>16); b[at+2]=(byte)(v>>>8); b[at+3]=(byte)v; }
}
