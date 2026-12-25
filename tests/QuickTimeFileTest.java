import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * QuickTimeFile, HyperZebra's own QuickTime container reader:
 * <ul>
 * <li>synthetic movies built here (flattened data-fork movie with edits, sync samples, several chunk runs, uncompressed
 *     stereo sound; the same movie compressed as 'cmov', with 64-bit atoms and 'co64', in a resource fork over raw data,
 *     with an alias data reference to another file, inside a MacBinary file);</li>
 * <li>the movies checked against the installed QuickTime: tests/data/quicktime/container/oracle.txt holds the SHA-256 of
 *     the real Movie Toolbox's dump of each movie (tools/qt/QtContainerOracle), which QuickTimeFile.describe() must
 *     reproduce exactly. The movies (tests/data/quicktime) are QuickTime's own writing of synthetic material (tools/qt);
 *     their resource forks travel as AppleDouble "._" sidecars.</li>
 * </ul>
 */
public class QuickTimeFileTest {
	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("qtfile").toFile();
		try{
			synthetic(dir);
			oracle();
		}finally{
			File[] files=dir.listFiles();if(files!=null)for(File f:files)ResourceFile68k.AppleDouble.deleteWith(f);
			if(files!=null)for(File f:files)f.delete();dir.delete();
		}
		System.out.println("QuickTimeFile test passed.");
	}

	// ------------------------------------------------------------------ synthetic movies

	static final byte[] VIDEO=new byte[250],SOUND=new byte[1000*4];
	static{for(int i=0;i<VIDEO.length;i++)VIDEO[i]=(byte)(i*7+1);for(int i=0;i<SOUND.length;i++)SOUND[i]=(byte)(i*13+5);}

	private static void synthetic(File dir) throws Exception {
		// data fork: 'mdat' (video samples, then two sound chunks), then 'moov'
		int mdatHeader=8,videoAt=mdatHeader,soundAt=videoAt+VIDEO.length;
		byte[] moov=moov(new long[]{videoAt,videoAt+150,videoAt+220},new long[]{soundAt,soundAt+600*4},false,alias(null));
		File flat=new File(dir,"flat.mov");
		Files.write(flat.toPath(),concat(atom("mdat",VIDEO,SOUND),moov));
		QuickTimeFile q=QuickTimeFile.open(flat);
		check(q.source.equals("data fork at "+(8+VIDEO.length+SOUND.length)),"source "+q.source);
		check(q.timeScale==600&&q.duration==1200&&q.tracks.size()==2,"movie header");
		checkMovie(q);
		String reference=q.describe();q.close();

		// the same movie atom compressed ('cmov' / 'dcom' zlib / 'cmvd')
		File cmov=new File(dir,"cmov.mov");
		Files.write(cmov.toPath(),concat(atom("mdat",VIDEO,SOUND),compressed(moov)));
		q=QuickTimeFile.open(cmov);check(q.source.endsWith("(cmov)"),"cmov source "+q.source);
		check(q.describe().equals(reference),"cmov movie differs");q.close();

		// 64-bit atom sizes: 'mdat' with a largesize, 'co64' chunk offsets, the movie atom itself 64-bit sized
		int wide=16;
		byte[] moov64=moov(new long[]{wide,wide+150,wide+220},new long[]{wide+VIDEO.length,wide+VIDEO.length+600*4},true,alias(null));
		File big=new File(dir,"big.mov");
		Files.write(big.toPath(),concat(atom64("mdat",concat(VIDEO,SOUND)),atom64("moov",Arrays.copyOfRange(moov64,8,moov64.length))));
		q=QuickTimeFile.open(big);check(q.source.equals("data fork at "+(16+VIDEO.length+SOUND.length)),"64-bit source "+q.source);checkMovie(q);q.close();

		// classic single-fork movie: raw samples in the data fork (no atoms at all), the movie as 'moov' resource 128
		File rsrc=new File(dir,"rsrc.mov");
		Files.write(rsrc.toPath(),concat(VIDEO,SOUND));
		byte[] moovRaw=moov(new long[]{0,150,220},new long[]{VIDEO.length,VIDEO.length+2400},false,alias(null));
		ResourceFile68k rf=new ResourceFile68k(rsrc);rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("moov"),128,null,0,moovRaw));rf.write();
		q=QuickTimeFile.open(rsrc);check(q.source.equals("resource 'moov' 128"),"resource source "+q.source);checkMovie(q);q.close();

		// alias data reference: the samples live in another file, found by the name in the alias record
		File samples=new File(dir,"samples data");
		Files.write(samples.toPath(),concat(VIDEO,SOUND));
		File ref=new File(dir,"ref.mov");
		Files.write(ref.toPath(),moov(new long[]{0,150,220},new long[]{VIDEO.length,VIDEO.length+2400},false,alias("samples data")));
		q=QuickTimeFile.open(ref);
		QuickTimeFile.DataRef dataRef=q.tracks.get(0).media.dataRefs.get(0);
		check(!dataRef.self()&&samples.getCanonicalFile().equals(dataRef.file==null?null:dataRef.file.getCanonicalFile()),"alias data reference resolved to "+dataRef.file);
		checkMovie(q);q.close();

		// MacBinary: the data fork follows the 128-byte header
		File mb=new File(dir,"macbinary.bin");
		byte[] data=Files.readAllBytes(flat.toPath());
		byte[] header=new byte[128];header[1]=8;System.arraycopy("flat.mov".getBytes(StandardCharsets.ISO_8859_1),0,header,2,8);
		System.arraycopy("MooVTVOD".getBytes(StandardCharsets.ISO_8859_1),0,header,65,8);put4(header,83,data.length);
		Files.write(mb.toPath(),concat(header,data,new byte[(128-data.length%128)%128]));
		q=QuickTimeFile.open(mb);check(q.describe().equals(reference),"MacBinary movie differs");q.close();
	}

	/** What every variant of the synthetic movie must answer. */
	private static void checkMovie(QuickTimeFile q) throws Exception {
		QuickTimeFile.Track video=q.tracks.get(0),sound=q.tracks.get(1);
		// movie box: the 64x48 track scaled 2x by its matrix
		check(Arrays.equals(q.box(),new int[]{0,0,96,128}),"box "+Arrays.toString(q.box()));
		// edits: 300 units empty, then the media from 0 at normal rate
		check(video.offset()==300&&video.editDuration()==1200,"track offset "+video.offset()+" duration "+video.editDuration());
		check(video.mediaTimeAt(0)==-1&&video.mediaTimeAt(300)==0&&video.mediaTimeAt(900)==30,"edit mapping "+video.mediaTimeAt(900));
		QuickTimeFile.Media m=video.media;
		check(m.samples()==4&&m.chunkCount()==3,"video samples "+m.samples());
		check(m.sampleTime(3)==30&&m.sampleDuration(3)==15&&m.sampleAt(29)==2&&m.sampleAt(30)==3&&m.sampleAt(45)==-1,"video timing");
		check(m.sync(0)&&!m.sync(1)&&m.sync(2)&&!m.sync(3)&&m.syncBefore(3)==2&&m.syncBefore(1)==0,"sync samples");
		int[] sizes={100,50,70,30};int at=0;
		for(int i=0;i<4;i++){check(Arrays.equals(m.readSample(i),Arrays.copyOfRange(VIDEO,at,at+sizes[i])),"video sample "+i);at+=sizes[i];}
		QuickTimeFile.VideoDescription vd=(QuickTimeFile.VideoDescription)m.description(1);
		check(vd.width==64&&vd.height==48&&vd.depth==8&&vd.name.equals("Test"),"image description");
		// sound: 16-bit stereo 'twos' (4 bytes a frame), chunks of 600 and 400 frames
		QuickTimeFile.Media s=sound.media;
		QuickTimeFile.SoundDescription sd=(QuickTimeFile.SoundDescription)s.description(1);
		check(sd.channels==2&&sd.sampleSize==16&&sd.bytesPerFrame==4&&sd.sampleRate==22050,"sound description");
		check(s.samples()==1000&&s.chunkBytes(0)==2400&&s.chunkBytes(1)==1600,"sound chunks");
		check(s.sampleOffset(600)==s.chunkOffsets[1]&&s.sampleOffset(601)==s.chunkOffsets[1]+4,"sound offsets");
		check(Arrays.equals(concat(s.readChunk(0),s.readChunk(1)),SOUND),"sound bytes");
		// no edit list: QuickTime truncates 1000/22050 s to 27/600 and stretches the rate to fit (1000*600/(27*22050) in 16.16)
		check(sound.offset()==0&&sound.editDuration()==27&&sound.edits.get(0).rate==66047&&sound.mediaTimeAt(20)==740&&sound.mediaTimeAt(27)==-1,"implicit edit "+sound.editDuration()+" "+sound.mediaTimeAt(20)+" rate "+sound.edits.get(0).rate+" media "+sound.media.duration+"/"+sound.media.timeScale);
	}

	private static byte[] moov(long[] videoChunks,long[] soundChunks,boolean co64,byte[] dref) throws Exception {
		byte[] mvhd=full("mvhd",0,u4(0),u4(0),u4(600),u4(1200),u4(0x10000),u2(0x100),new byte[10],identity(1),new byte[24],u4(3));
		// video: 64x48, scaled 2x; 4 samples (100, 50, 70, 30 bytes; 10, 10, 10, 15 units at 30/s); sync 1 and 3; chunks of 2, 1, 1
		byte[] vtkhd=full("tkhd",0xf,u4(0),u4(0),u4(1),u4(0),u4(1200),new byte[8],u2(0),u2(0),u2(0),u2(0),identity(2),u4(64<<16),u4(48<<16));
		byte[] edts=atom("edts",full("elst",0,u4(2),u4(300),u4(-1),u4(0x10000),u4(900),u4(0),u4(0x10000)));
		byte[] vstsd=full("stsd",0,u4(1),imageDescription());
		byte[] vstbl=atom("stbl",vstsd,full("stts",0,u4(2),u4(3),u4(10),u4(1),u4(15)),full("stss",0,u4(2),u4(1),u4(3)),
			full("stsc",0,u4(2),u4(1),u4(2),u4(1),u4(2),u4(1),u4(1)),full("stsz",0,u4(0),u4(4),u4(100),u4(50),u4(70),u4(30)),chunkOffsets(videoChunks,co64));
		byte[] vtrak=atom("trak",vtkhd,edts,atom("mdia",full("mdhd",0,u4(0),u4(0),u4(30),u4(45),u2(0),u2(0)),hdlr("mhlr","vide"),
			atom("minf",full("vmhd",1,new byte[8]),hdlr("dhlr","alis"),atom("dinf",dref),vstbl)));
		// sound: 22050 Hz 16-bit stereo 'twos', 1000 frames in chunks of 600 and 400; no edit list
		byte[] stsd=full("stsd",0,u4(1),soundDescription());
		byte[] sstbl=atom("stbl",stsd,full("stts",0,u4(1),u4(1000),u4(1)),full("stsc",0,u4(2),u4(1),u4(600),u4(1),u4(2),u4(400),u4(1)),
			full("stsz",0,u4(1),u4(1000)),chunkOffsets(soundChunks,co64));
		byte[] strak=atom("trak",full("tkhd",0xf,u4(0),u4(0),u4(2),u4(0),u4(1200),new byte[8],u2(0),u2(0),u2(0x100),u2(0),identity(1),u4(0),u4(0)),
			atom("mdia",full("mdhd",0,u4(0),u4(0),u4(22050),u4(1000),u2(0),u2(0)),hdlr("mhlr","soun"),
			atom("minf",full("smhd",0,new byte[4]),hdlr("dhlr","alis"),atom("dinf",dref),sstbl)));
		return atom("moov",mvhd,vtrak,strak);
	}
	private static byte[] chunkOffsets(long[] offsets,boolean co64){
		ByteArrayOutputStream out=new ByteArrayOutputStream();out.writeBytes(u4(offsets.length));
		for(long o:offsets){if(co64){out.writeBytes(u4((int)(o>>>32)));}out.writeBytes(u4((int)o));}
		return full(co64?"co64":"stco",0,out.toByteArray());
	}
	/** A 'dref' with one 'alis' entry: a self reference (null name) or an alias record naming {@code name}. */
	private static byte[] alias(String name){
		if(name==null)return full("dref",0,u4(1),full("alis",1));
		byte[] record=new byte[0x96+4];put2(record,4,record.length);put2(record,6,2);
		byte[] n=name.getBytes(StandardCharsets.ISO_8859_1);record[50]=(byte)n.length;System.arraycopy(n,0,record,51,n.length);
		put2(record,0x96,-1);
		return full("dref",0,u4(1),full("alis",0,record));
	}
	private static byte[] imageDescription(){
		byte[] d=new byte[86];put4(d,0,86);System.arraycopy("raw ".getBytes(StandardCharsets.ISO_8859_1),0,d,4,4);put2(d,14,1);
		put2(d,32,64);put2(d,34,48);put4(d,36,0x480000);put4(d,40,0x480000);put2(d,48,1);d[50]=4;System.arraycopy("Test".getBytes(StandardCharsets.ISO_8859_1),0,d,51,4);
		put2(d,82,8);put2(d,84,8); // clut 8: no table stored
		return d;
	}
	private static byte[] soundDescription(){
		byte[] d=new byte[36];put4(d,0,36);System.arraycopy("twos".getBytes(StandardCharsets.ISO_8859_1),0,d,4,4);put2(d,14,1);
		put2(d,24,2);put2(d,26,16);put4(d,32,22050<<16);return d;
	}
	static byte[] hdlr(String type,String subtype){return full("hdlr",0,type.getBytes(StandardCharsets.ISO_8859_1),subtype.getBytes(StandardCharsets.ISO_8859_1),"appl".getBytes(StandardCharsets.ISO_8859_1),u4(0),u4(0),new byte[]{0});}
	static byte[] identity(int scale){byte[] m=new byte[36];put4(m,0,scale<<16);put4(m,16,scale<<16);put4(m,32,0x40000000);return m;}
	private static byte[] compressed(byte[] moov){
		java.util.zip.Deflater d=new java.util.zip.Deflater();d.setInput(moov);d.finish();byte[] buf=new byte[moov.length+64];int n=d.deflate(buf);d.end();
		return atom("moov",atom("cmov",atom("dcom","zlib".getBytes(StandardCharsets.ISO_8859_1)),atom("cmvd",u4(moov.length),Arrays.copyOf(buf,n))));
	}
	static byte[] atom(String type,byte[]... parts){byte[] body=concat(parts);byte[] a=new byte[8+body.length];put4(a,0,a.length);System.arraycopy(type.getBytes(StandardCharsets.ISO_8859_1),0,a,4,4);System.arraycopy(body,0,a,8,body.length);return a;}
	static byte[] atom64(String type,byte[] body){byte[] a=new byte[16+body.length];put4(a,0,1);System.arraycopy(type.getBytes(StandardCharsets.ISO_8859_1),0,a,4,4);put4(a,12,a.length);System.arraycopy(body,0,a,16,body.length);return a;}
	static byte[] full(String type,int flags,byte[]... parts){return atom(type,concat(u4(flags&0xffffff)),concat(parts));}
	static byte[] concat(byte[]... parts){ByteArrayOutputStream out=new ByteArrayOutputStream();for(byte[] p:parts)out.writeBytes(p);return out.toByteArray();}
	static byte[] u4(int v){byte[] b=new byte[4];put4(b,0,v);return b;}
	static byte[] u2(int v){byte[] b=new byte[2];put2(b,0,v);return b;}
	static void put4(byte[] b,int p,int v){b[p]=(byte)(v>>>24);b[p+1]=(byte)(v>>>16);b[p+2]=(byte)(v>>>8);b[p+3]=(byte)v;}
	static void put2(byte[] b,int p,int v){b[p]=(byte)(v>>8);b[p+1]=(byte)v;}

	// ------------------------------------------------------------------ the installed QuickTime's answers

	private static void oracle() throws Exception {
		int checked=0;
		for(String line:Files.readAllLines(TestData.file("quicktime/container/oracle.txt").toPath(),StandardCharsets.UTF_8)){
			if(line.startsWith("#")||line.isBlank())continue;
			String hash=line.substring(0,64),target=line.substring(65);
			long offset=-1;int at=target.lastIndexOf('@');
			if(at>0&&target.substring(at+1).matches("\\d+")){offset=Long.parseLong(target.substring(at+1));target=target.substring(0,at);}
			File f=TestData.file(target);
			QuickTimeFile q=offset>=0?QuickTimeFile.openDataFork(f,offset):QuickTimeFile.open(f);
			String dump=q.describe();q.close();
			if(!sha256(dump).equals(hash))throw new AssertionError("QuickTimeFile disagrees with QuickTime on "+target+" (tools/qt/QtContainerOracle shows the difference)\n"+dump.substring(0,Math.min(600,dump.length())));
			checked++;
		}
		// a movie kept as a 'moov' resource: found in its fork (the "._" sidecar where the host has no forks)
		QuickTimeFile q=QuickTimeFile.open(TestData.file("quicktime/container/sound-raw.mov"));check(q.source.equals("resource 'moov' 128"),"resource fork movie read from "+q.source);q.close();
		System.out.println("QuickTime oracle: "+checked+" movies match");
	}
	static String sha256(String s) throws Exception {return sha256(s.getBytes(StandardCharsets.UTF_8));}
	static String sha256(byte[] bytes) throws Exception {
		byte[] d=java.security.MessageDigest.getInstance("SHA-256").digest(bytes);
		StringBuilder sb=new StringBuilder();for(byte b:d)sb.append(String.format("%02x",b&0xff));return sb.toString();
	}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
}
