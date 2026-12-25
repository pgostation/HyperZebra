import java.io.File;
import java.nio.file.Files;

/**
 * Movies and compressed pictures made with the native Movie Toolbox and Image Compression Manager (Oct 19 2026, UDI's
 * UxCardToMovie, MyMovieTool and UxCompressRsrc): the Graphics ('smc ') and Animation ('rle ') compressors give back the pixels
 * through HyperZebra's own decoders; CreateMovieFile, NewMovieTrack, NewTrackMedia, AddMediaSample, InsertMediaIntoTrack and
 * FlattenMovieData make a movie file QuickTimeFile reads (two frames, their durations, 'smc ' samples) and HyperZebra plays;
 * a movie whose 'moov' is a resource flattens into one data fork with its chunk offsets moved; the calls QuickTime Player
 * 4.1.1 makes as it starts answer (GetMovieIndTrackType, GetMovieNaturalBoundsRect, GetMovieStatus ...); MoviePlayer 1.1's
 * Save works (PutMovieIntoHandle, AddMovieResource into the file OpenMovieFile opened to write). Headless.
 */
public class App68kMovieWriteTest {
	private static final int TOP=0x00fff000;

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-moviewrite").toFile().getCanonicalFile();
		try{
			codecsRoundTrip();
			movieThroughTheToolbox(new File(dir,"S"));
		}finally{deleteTree(dir);}
		System.out.println("App68kMovieWriteTest passed");
		System.exit(0);
	}

	/** Two test frames in colours of the system palette (white, black and three others): smc keeps them exactly. */
	private static int[] frame(int width,int height,int variant){
		int[] palette={MacSystemPalette.rgb(0),MacSystemPalette.rgb(255),MacSystemPalette.rgb(35),MacSystemPalette.rgb(210),MacSystemPalette.rgb(185)};
		int[] rgb=new int[width*height];
		for(int y=0;y<height;y++)for(int x=0;x<width;x++){
			int c=palette[(x/5+y/3+variant)%palette.length];
			if(x>=10&&x<20&&y>=8&&y<16)c=palette[(variant+1)%palette.length]; // a flat area: one-colour blocks
			rgb[y*width+x]=c;}
		return rgb;
	}

	static void codecsRoundTrip(){
		int w=37,h=21; // not multiples of 4: the edge blocks
		for(int variant=0;variant<2;variant++){
			int[] rgb=frame(w,h,variant);
			for(int codec:new int[]{ImageCodecs68k.SMC,ImageCodecs68k.RLE,ImageCodecs68k.RAW}){
				byte[] data=ImageCodecs68k.encode(codec,rgb,w,h,0x200);
				check(data!=null&&data.length<=ImageCodecs68k.maxSize(codec,w,h),QuickTimeFile.typeName(codec)+" within its maximum size");
				int[] back=QuickTimeImage68k.decode(ImageCodecs68k.description(codec,w,h,0x200,data.length),data);
				check(back!=null&&back.length==w*h,QuickTimeFile.typeName(codec)+" decodes");
				for(int i=0;i<w*h;i++)check((back[i]&0xffffff)==rgb[i],QuickTimeFile.typeName(codec)+" pixel "+(i%w)+","+(i/w)+": "+Integer.toHexString(back[i]&0xffffff)+" for "+Integer.toHexString(rgb[i]));
			}
		}
		int[] flat=new int[64*64];java.util.Arrays.fill(flat,0xffffff);
		check(ImageCodecs68k.encode(ImageCodecs68k.SMC,flat,64,64,0x200).length<16,"a flat picture is a few bytes of 'smc ' (one-colour run)");
		check(ImageCodecs68k.paletteIndex(0xfefefe)==ImageCodecs68k.paletteIndex(0xffffff),"colours go to the nearest system palette entry");
	}

	/** UxCardToMovie's calls: a two-frame 'smc ' movie built in a VM and flattened, read back and played. */
	static void movieThroughTheToolbox(File dir) throws Exception {
		OStack stack=App68kRinaldiXcmdTest.stackIn(dir,"S");
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount: the Toolbox set up
		Toolbox68k tb=api.application();
		int vRef=tb.files.volumeRefNumFor(dir),dirId=tb.files.directoryIdFor(dir);
		int temp=spec(memory,vRef,dirId,"Temp Movie"),target=spec(memory,vRef,dirId,"Cards.mov");
		check(qt(cpu,memory,api,0x0001,2)==0,"EnterMovies");
		int refPtr=memory.allocate(2,2),moviePtr=memory.allocate(4,2);
		int err=qt(cpu,memory,api,0x0191,2,l(temp),l(0x54564f44),w(0),l(0x80000000),l(refPtr),l(moviePtr)); // CreateMovieFile(spec, 'TVOD', 0, deleteCurFile, &resRef, &movie)
		int movie=memory.readLong(moviePtr),resRef=(short)memory.readWord(refPtr);
		check(err==0&&movie!=0&&resRef>0,"CreateMovieFile: "+err+" movie $"+Integer.toHexString(movie)+" resRef "+resRef);
		check(new File(dir,"Temp Movie").isFile()&&FinderInfo68k.type(new File(dir,"Temp Movie"))==0x4d6f6f56,"the movie file is made, type MooV");
		int w=40,h=24;
		int track=qt(cpu,memory,api,0x0188,4,l(movie),l(w<<16),l(h<<16),w(0)); // NewMovieTrack
		int media=qt(cpu,memory,api,0x018e,4,l(track),l(0x76696465),l(600),l(0),l(0)); // NewTrackMedia(track, 'vide', 600, nil, 0)
		check(track!=0&&media!=0&&qt(cpu,memory,api,0x0003,2)==0,"NewMovieTrack / NewTrackMedia");
		check(qt(cpu,memory,api,0x0072,2,l(media))==0,"BeginMediaEdits");
		int timePtr=memory.allocate(4,2);
		for(int variant=0;variant<2;variant++){
			int[] rgb=frame(w,h,variant);byte[] data=ImageCodecs68k.encode(ImageCodecs68k.SMC,rgb,w,h,0x200);
			int dataHandle=api.createHandle(data),desc=api.createHandle(ImageCodecs68k.description(ImageCodecs68k.SMC,w,h,0x200,data.length));
			err=qt(cpu,memory,api,0x007c,2,l(media),l(dataHandle),l(0),l(data.length),l(100),l(desc),l(1),w(0),l(timePtr)); // AddMediaSample(..., duration 100, ..., 1 sample)
			check(err==0&&memory.readLong(timePtr)==variant*100,"AddMediaSample "+variant+": "+err+" at "+memory.readLong(timePtr));
		}
		check(qt(cpu,memory,api,0x0073,2,l(media))==0,"EndMediaEdits");
		check(qt(cpu,memory,api,0x006a,4,l(media))==200,"GetMediaDuration = two samples of 100");
		check(qt(cpu,memory,api,0x0183,2,l(track),l(0),l(0),l(200),l(0x10000))==0,"InsertMediaIntoTrack");
		check(qt(cpu,memory,api,0x002b,4,l(movie))==200,"GetMovieDuration (600 a second, as the media)");
		// what QuickTime Player 4.1.1 asks as it starts (Dec 18 2026: it stopped at each of these)
		int vide=0x76696465,soun=0x736f756e,eyes=0x65796573,ears=0x65617273;
		check(qt(cpu,memory,api,0x0208,4,l(movie),l(1),l(vide),l(1))==track,"GetMovieIndTrackType(movie, 1, 'vide', movieTrackMediaType)");
		check(qt(cpu,memory,api,0x0208,4,l(movie),l(2),l(vide),l(1))==0&&qt(cpu,memory,api,0x0208,4,l(movie),l(1),l(soun),l(1))==0,"no second video track, no sound track");
		check(qt(cpu,memory,api,0x0208,4,l(movie),l(1),l(eyes),l(2|4))==track&&qt(cpu,memory,api,0x0208,4,l(movie),l(1),l(ears),l(2))==0,"by characteristic: visual, not audible");
		int rect=memory.allocate(8,2);
		qt(cpu,memory,api,0x022c,0,l(movie),l(rect)); // GetMovieNaturalBoundsRect
		check(memory.readWord(rect)==0&&memory.readWord(rect+2)==0&&memory.readWord(rect+4)==h&&memory.readWord(rect+6)==w,"GetMovieNaturalBoundsRect: the track's size");
		int problem=memory.allocate(4,2);memory.writeLong(problem,-1);
		check(qt(cpu,memory,api,0x0173,4,l(movie),l(problem))==0&&memory.readLong(problem)==0,"GetMovieStatus: noErr, no problem track");
		check(qt(cpu,memory,api,0x0172,4,l(track))==0,"GetTrackStatus: noErr");
		qt(cpu,memory,api,0x02da,0,l(0),l(0)); // CheckQuickTimeRegistration(key, flags)
		check(cpu.a[7]==TOP,"CheckQuickTimeRegistration takes its two parameters off the stack");
		memory.writeWord(TOP-2,0x0100);
		check(qt(cpu,memory,api,0x02e2,2)==0&&cpu.a[7]==TOP-2,"$02E2: false, its result left on the stack");
		check(qt(cpu,memory,api,0x00d5,2,w(resRef))==0,"CloseMovieFile");
		int made=qt(cpu,memory,api,0x019c,4,l(movie),l(1),l(target),l(0x54564f44),w(0),l(0x80000000)); // FlattenMovieData(movie, flattenAddMovieToDataFork, spec, 'TVOD', 0, deleteCurFile)
		check(made!=0&&qt(cpu,memory,api,0x0003,2)==0,"FlattenMovieData gives the new file's movie");
		check(qt(cpu,memory,api,0x002b,4,l(made))==200,"the flattened movie lasts as long");
		File out=new File(dir,"Cards.mov");
		QuickTimeFile q=QuickTimeFile.open(out);
		try{
			check(q.source.startsWith("data fork"),"a flattened movie keeps its 'moov' in the data fork: "+q.source);
			check(q.timeScale==600&&q.duration==200&&q.tracks.size()==1,"one track of 200/600: "+q.timeScale+" "+q.duration+" "+q.tracks.size());
		}finally{q.close();}
		TQTMovie.MovieAsset asset=TQTMovie.assetFor(out);
		check(asset!=null&&asset.hasVideo()&&asset.frameCount()==2,"the movie plays two frames");
		for(int variant=0;variant<2;variant++){
			java.awt.image.BufferedImage image=asset.frameAtMillis(variant*1000/6+20);int[] rgb=frame(w,h,variant);
			for(int y=0;y<h;y+=3)for(int x=0;x<w;x+=3)check((image.getRGB(x,y)&0xffffff)==rgb[y*w+x],"frame "+variant+" pixel "+x+","+y);
		}
		// a movie with its 'moov' a resource (the temporary file after AddMovieResource): one data fork, chunk offsets moved
		int idPtr=memory.allocate(2,2);memory.writeWord(idPtr,0);
		refPtr=memory.allocate(2,2);
		check(qt(cpu,memory,api,0x0192,2,l(temp),l(refPtr),w(3))==0,"OpenMovieFile of the temporary file");
		int ref2=tb.resources.openFile(new File(dir,"Temp Movie"));
		check(qt(cpu,memory,api,0x00d7,2,l(movie),w(ref2),l(idPtr),l(0))==0&&memory.readWord(idPtr)==128,"AddMovieResource as 'moov' 128");
		tb.resources.closeResFile(ref2);
		// MoviePlayer 1.1's Save: the movie in a Handle, and into the file OpenMovieFile opened to write (a SInt8: the word's high byte)
		int publicMovie=api.createHandle(new byte[0]);
		check(qt(cpu,memory,api,0x0022,2,l(movie),l(publicMovie))==0,"PutMovieIntoHandle");
		check(api.handleSize(publicMovie)>100&&memory.readLong(memory.readLong(publicMovie))==api.handleSize(publicMovie)&&memory.readLong(memory.readLong(publicMovie)+4)==0x6d6f6f76,"a 'moov' atom of "+api.handleSize(publicMovie)+" bytes");
		memory.writeLong(moviePtr,0);
		check(qt(cpu,memory,api,0x00f1,2,l(moviePtr),l(publicMovie),w(1),l(0))==0&&memory.readLong(moviePtr)!=0&&qt(cpu,memory,api,0x002b,4,l(memory.readLong(moviePtr)))==200,"NewMovieFromHandle reads it back");
		check(qt(cpu,memory,api,0x0022,2,l(0x1234),l(publicMovie))==-2010,"PutMovieIntoHandle of no movie: invalidMovie");
		int currentFile=tb.resources.currentRefNum();
		check(qt(cpu,memory,api,0x0192,2,l(temp),l(refPtr),w(0x0301))==0,"OpenMovieFile(fsRdWrPerm)");
		int written=(short)memory.readWord(refPtr);
		check(tb.resources.currentRefNum()==currentFile,"OpenMovieFile leaves the current resource file");
		memory.writeWord(idPtr,200);
		check(qt(cpu,memory,api,0x00d7,2,l(movie),w(written),l(idPtr),l(0))==0,"AddMovieResource into the refNum OpenMovieFile gave");
		check(qt(cpu,memory,api,0x00d5,2,w(written))==0&&!tb.resources.isOpenFile(new File(dir,"Temp Movie")),"CloseMovieFile closes the resource file it opened");
		check(ResourceFile68k.open(new File(dir,"Temp Movie")).get(0x6d6f6f76,200)!=null,"and the 'moov' resource is in the file");
		int own=tb.resources.openFile(new File(dir,"Temp Movie"));
		check(qt(cpu,memory,api,0x0192,2,l(temp),l(refPtr),w(0x0300))==0&&qt(cpu,memory,api,0x00d5,2,w(memory.readWord(refPtr)))==0&&tb.resources.isOpenFile(new File(dir,"Temp Movie")),"a resource file the program had open stays open");
		tb.resources.closeResFile(own);
		File flat=new File(dir,"Flat.mov");
		check(MovieWriter68k.flattenFile(new File(dir,"Temp Movie"),flat),"a resource movie flattens");
		QuickTimeFile r=QuickTimeFile.open(new File(dir,"Temp Movie")),f=QuickTimeFile.open(flat);
		try{check(r.source.startsWith("resource")&&f.source.startsWith("data fork")&&f.duration==200,"from a 'moov' resource to the data fork: "+r.source+" / "+f.source);}
		finally{r.close();f.close();}
		java.awt.image.BufferedImage first=TQTMovie.assetFor(flat).frameAtMillis(20);int[] rgb=frame(w,h,0);
		check((first.getRGB(5,5)&0xffffff)==rgb[5*w+5],"the flattened copy plays its first frame");
		// a movie opened from a file and saved into another one plays that file's data (its own data references would name the new file)
		check(qt(cpu,memory,api,0x0192,2,l(spec(memory,vRef,dirId,"Flat.mov")),l(refPtr),w(0x0100))==0,"OpenMovieFile(fsRdPerm)");
		int flatRef=(short)memory.readWord(refPtr);memory.writeLong(moviePtr,0);
		check(qt(cpu,memory,api,0x00f0,2,l(moviePtr),w(flatRef),l(0),l(0),w(1),l(0))==0&&memory.readLong(moviePtr)!=0,"NewMovieFromFile");
		int opened=memory.readLong(moviePtr);qt(cpu,memory,api,0x00d5,2,w(flatRef));
		check(qt(cpu,memory,api,0x0022,2,l(opened),l(publicMovie))==0,"PutMovieIntoHandle of a movie from a file");
		memory.writeLong(moviePtr,0);
		check(qt(cpu,memory,api,0x00f1,2,l(moviePtr),l(publicMovie),w(1),l(0))==0&&memory.readLong(moviePtr)!=0,"and the Handle names that file");
		check(qt(cpu,memory,api,0x0191,2,l(spec(memory,vRef,dirId,"Copy")),l(0x54564f44),w(0),l(0x80000000),l(refPtr),l(moviePtr))==0,"CreateMovieFile of the copy");
		int copyRef=(short)memory.readWord(refPtr);memory.writeWord(idPtr,0);
		check(qt(cpu,memory,api,0x00d7,2,l(opened),w(copyRef),l(idPtr),l(0))==0&&qt(cpu,memory,api,0x00d5,2,w(copyRef))==0,"AddMovieResource of a movie from a file");
		TQTMovie.MovieAsset copied=TQTMovie.assetFor(new File(dir,"Copy"));
		check(copied!=null&&copied.hasVideo()&&(copied.frameAtMillis(20).getRGB(5,5)&0xffffff)==rgb[5*w+5],"the saved copy shows the first frame");
		check(java.util.Arrays.equals(MovieWriter68k.referTo(new byte[]{0,0,0,8,'f','r','e','e',0,0,0,0},new byte[4]),new byte[]{0,0,0,8,'f','r','e','e',0,0,0,0}),"other atoms and a closing zero stay");
		// NewMovieFromDataFork ($01B3): the movie whose atom is at an offset of an open data fork (a Director projector's movies, inside itself)
		long at=QuickTimeFile.dataForkMovies(flat).get(0);
		int fork=tb.files.fileManager.openFork(flat,false,1),changed=memory.allocate(2,2);
		check(fork>0,"the data fork opens: "+fork);
		memory.writeLong(moviePtr,0);memory.writeByte(changed,1);
		check(qt(cpu,memory,api,0x01b3,2,l(moviePtr),w(fork),l((int)at),w(1),l(changed))==0,"NewMovieFromDataFork");
		int inside=memory.readLong(moviePtr);
		check(inside!=0&&memory.readByte(changed)==0,"its movie $"+Integer.toHexString(inside));
		check(qt(cpu,memory,api,0x002b,4,l(inside))==200,"GetMovieDuration of the movie inside: "+qt(cpu,memory,api,0x002b,4,l(inside)));
		check(qt(cpu,memory,api,0x01b3,2,l(moviePtr),w(fork),l((int)at+4),w(1),l(0))!=0&&memory.readLong(moviePtr)==0,"no movie where none is");
		// QTGetEffectsList ($02C9): an empty list, no error (Iconographer 2.4 makes its menu of it)
		memory.writeLong(moviePtr,0);
		check(qt(cpu,memory,api,0x02c9,2,l(moviePtr),l(0),l(2),l(0))==0&&memory.readLong(moviePtr)!=0,"QTGetEffectsList");
	}

	// ------------------------------------------------------------------ helpers

	private static int spec(M68kMemory memory,int vRef,int dirId,String name) throws Exception {
		int s=memory.allocate(70,2);memory.writeWord(s,vRef);memory.writeLong(s+2,dirId);byte[] n=name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
		memory.writeByte(s+6,n.length);memory.load(s+7,n);return s;
	}
	private static long[] l(int v){return new long[]{4,v};}
	private static long[] w(int v){return new long[]{2,v};}
	/** A Movie Toolbox call ($AAAA, selector in D0): the arguments pushed in order, a result of {@code resultSize} bytes (2 or 4). */
	private static int qt(M68kCpu cpu,M68kMemory memory,Mac68kApi api,int selector,int resultSize,long[]... arguments) throws Exception {
		int size=0;for(long[] a:arguments)size+=(int)a[0];
		int sp=TOP-resultSize-size;cpu.a[7]=sp;int at=sp+size;
		for(long[] a:arguments){at-=(int)a[0];if(a[0]==4)memory.writeLong(at,(int)a[1]);else memory.writeWord(at,(int)a[1]);}
		cpu.d[0]=selector;api.handle(cpu,0xaaaa,0x2000);
		return resultSize==4?memory.readLong(TOP-4):(short)memory.readWord(TOP-2);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
