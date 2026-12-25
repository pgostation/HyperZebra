import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.List;

/**
 * QuickTimeSound, HyperZebra's own decoding of QuickTime sound tracks:
 * <ul>
 * <li>the sample formats against their definitions (8-bit offset binary 'raw ', signed 'twos', little-endian 'sowt', G.711
 *     mu-law / A-law through Java Sound against the standard expansion formulas, MACE decoded piece by piece = at once);</li>
 * <li>IMA 4:1 against the output of Apple's own decompressor for random packets (tests/data/quicktime/audio/ima4-apple-*);</li>
 * <li>an edit list as QuickTime edits (deleted, scaled, reused and empty segments) against what QuickTime handed over for it;</li>
 * <li>the movies checked against the installed QuickTime: tests/data/quicktime/audio/oracle.txt holds the SHA-256 and frame
 *     count of the samples the real QuickTime handed to the Sound Manager while playing each movie (tools/qt/QtAudioOracle);
 *     the samples QuickTimeSound plays for the movie's edits must be the same.</li>
 * </ul>
 */
public class QuickTimeSoundTest {
	public static void main(String[] args) throws Exception {
		formats();
		ima4();
		edits();
		oracle();
		System.out.println("QuickTimeSound test passed.");
	}

	private static void formats() throws Exception {
		short[] raw=QuickTimeSound.decode(QuickTimeSound.description("raw ",1,8,22050),new byte[]{(byte)0x80,(byte)0xff,0},3);
		check(raw[0]==0&&raw[1]==127<<8&&raw[2]==-32768,"raw 8-bit is offset binary");
		short[] twos=QuickTimeSound.decode(QuickTimeSound.description("twos",1,8,22050),new byte[]{0,(byte)0xff,(byte)0x80},3);
		check(twos[0]==0&&twos[1]==-256&&twos[2]==-32768,"twos 8-bit is signed");
		short[] be=QuickTimeSound.decode(QuickTimeSound.description("twos",2,16,22050),new byte[]{0x12,0x34,(byte)0xfe,(byte)0xdc},1);
		short[] le=QuickTimeSound.decode(QuickTimeSound.description("sowt",2,16,22050),new byte[]{0x34,0x12,(byte)0xdc,(byte)0xfe},1);
		check(be[0]==0x1234&&be[1]==(short)0xfedc&&le[0]==0x1234&&le[1]==(short)0xfedc,"twos / sowt byte order");
		short[] raw16=QuickTimeSound.decode(QuickTimeSound.description("raw ",1,16,22050),new byte[]{(byte)0x80,0},1);
		check(raw16[0]==(short)0x8000,"16-bit 'raw ' is two's complement (Sound Manager)");
		byte[] codes=new byte[256];for(int i=0;i<256;i++)codes[i]=(byte)i;
		short[] mu=QuickTimeSound.decode(QuickTimeSound.description("ulaw",1,16,8000),codes,256);
		short[] a=QuickTimeSound.decode(QuickTimeSound.description("alaw",1,16,8000),codes,256);
		for(int i=0;i<256;i++){
			check(mu[i]==ulaw(i),"mu-law code "+i+": "+mu[i]+" vs "+ulaw(i));
			check(a[i]==alaw(i),"A-law code "+i+": "+a[i]+" vs "+alaw(i));
		}
		// MACE: the state runs on across pieces (continueCmd, chunks)
		byte[] packets=new byte[600];for(int i=0;i<packets.length;i++)packets[i]=(byte)(i*37+11);
		for(boolean six:new boolean[]{false,true}){
			byte[] whole=six?MaceDecoder.decode6(packets,0,packets.length,1):MaceDecoder.decode3(packets,0,packets.length,1);
			MaceCodec.Stream stream=new MaceCodec.Stream(six,1);
			byte[] a1=stream.decode(packets,0,200),a2=stream.decode(packets,200,400);
			byte[] joined=new byte[a1.length+a2.length];System.arraycopy(a1,0,joined,0,a1.length);System.arraycopy(a2,0,joined,a1.length,a2.length);
			check(java.util.Arrays.equals(whole,joined),"MACE "+(six?6:3)+" stream pieces");
		}
		check(QuickTimeSound.description("MAC3",2,8,22050).bytesPerFrame==4&&QuickTimeSound.description("ima4",1,16,22050).samplesPerPacket==64,"packet geometry");
	}
	/** G.711 mu-law expansion (the standard's formula, 14-bit magnitude scaled to 16 bits). */
	static int ulaw(int code){int u=~code&0xff;int t=((u&0x0f)<<3)+0x84;t<<=(u&0x70)>>4;return (u&0x80)!=0?0x84-t:t-0x84;}
	/** G.711 A-law expansion. */
	static int alaw(int code){int v=code^0x55;int t=(v&0x0f)<<4;int seg=(v&0x70)>>4;if(seg==0)t+=8;else{t+=0x108;if(seg>1)t<<=seg-1;}return (v&0x80)!=0?t:-t;}

	/**
	 * IMA 4:1 against Apple's own 'sdec'/'ima4' decompressor run in the VM (tools/mace/MaceOracle --ima4, pulled 1024
	 * samples at a time): random packets with valid headers, mono and stereo.
	 */
	private static void ima4() throws Exception {
		for(String name:new String[]{"mono","stereo"}){
			File in=TestData.file("quicktime/audio/ima4-apple-"+name+".bin"),ref=TestData.file("quicktime/audio/ima4-apple-"+name+".s16be");
			byte[] packets=Files.readAllBytes(in.toPath()),expected=Files.readAllBytes(ref.toPath());int channels=name.equals("mono")?1:2;
			short[] ours=QuickTimeSound.decode(QuickTimeSound.description("ima4",channels,16,22050),packets,packets.length/(34*channels)*64L);
			check(ours.length*2==expected.length,"ima4 "+name+" length");
			for(int i=0;i<ours.length;i++)check(ours[i]==(short)((expected[i*2]<<8)|(expected[i*2+1]&0xff)),"ima4 "+name+" sample "+i);
		}
	}

	/**
	 * The edit list QuickTime wrote for an edited 11127 Hz 'raw ' track (tools/qt/QtContainerOracle -make: a deleted, a
	 * scaled, an empty and a reused segment), in a movie built here: what QuickTime handed over for each of its edits.
	 */
	private static void edits() throws Exception {
		File f=File.createTempFile("edits",".mov");
		try{
			byte[] media=new byte[11127];for(int i=0;i<media.length;i++)media[i]=(byte)(128+Math.round(100*Math.sin(i*0.05)));
			Files.write(f.toPath(),editedMovie(media));
			QuickTimeFile q=QuickTimeFile.open(f);QuickTimeFile.Track t=QuickTimeSound.soundTracks(q).get(0);
			QuickTimeSound.Pcm pcmMedia=QuickTimeSound.media(t.media);
			List<QuickTimeSound.Segment> segments=QuickTimeSound.segments(t,pcmMedia);
			// QuickTime's buffers while playing it: 788 at half rate, 2226, 603 at half rate, 1391, 1391, (empty), the rest
			long[] fed={788,2226,603,1391,1391,-1,5563};long[] frames={1576,2226,1205,1391,1391,1113,5563};
			check(segments.size()==fed.length,"edit segments "+segments.size());
			for(int i=0;i<fed.length;i++){QuickTimeSound.Segment g=segments.get(i);
				check(fed[i]<0?g.empty():g.mediaFrames==fed[i],"edit "+i+" plays "+g.mediaFrames+" media frames");
				check(g.frames==frames[i],"edit "+i+" lasts "+g.frames+" frames");}
			QuickTimeSound.Pcm pcm=QuickTimeSound.track(t);
			check(pcm.frames()==14465,"timeline "+pcm.frames());
			for(int i=0;i<1113;i++)check(pcm.samples[7789+i]==0,"the empty edit is silent");
			check(pcm.samples[7788]!=0||pcm.samples[7787]!=0,"sound before the empty edit");
			q.close();
		}finally{f.delete();}
	}
	/** One sound track, 11127 Hz 8-bit mono 'raw ' in one chunk, with the edits of QuickTime's edits.mov (movie scale 600). */
	private static byte[] editedMovie(byte[] media){
		int[][] edits={{85,0,0x8000},{120,3709,0x10000},{65,788,0x8000},{75,1391,0x10000},{75,4173,0x10000},{60,-1,0x10000},{300,5564,0x10000}};
		java.io.ByteArrayOutputStream elst=new java.io.ByteArrayOutputStream();elst.writeBytes(u4(edits.length));for(int[] e:edits)for(int v:e)elst.writeBytes(u4(v));
		byte[] desc=new byte[36];QuickTimeFileTest.put4(desc,0,36);QuickTimeFileTest.put4(desc,4,QuickTimeFile.fourcc("raw "));QuickTimeFileTest.put2(desc,14,1);
		QuickTimeFileTest.put2(desc,24,1);QuickTimeFileTest.put2(desc,26,8);QuickTimeFileTest.put4(desc,32,11127<<16);
		byte[] stbl=atom("stbl",full("stsd",u4(1),desc),full("stts",u4(1),u4(media.length),u4(1)),full("stsc",u4(1),u4(1),u4(media.length),u4(1)),full("stsz",u4(1),u4(media.length)),full("stco",u4(1),u4(8)));
		byte[] trak=atom("trak",QuickTimeFileTest.full("tkhd",0xf,u4(0),u4(0),u4(1),u4(0),u4(780),new byte[8],u4(0),u4(0xff<<16),QuickTimeFileTest.identity(1),u4(0),u4(0)),atom("edts",full("elst",elst.toByteArray())),
			atom("mdia",full("mdhd",u4(0),u4(0),u4(11127),u4(media.length),u4(0)),QuickTimeFileTest.hdlr("mhlr","soun"),
			atom("minf",full("smhd",u4(0)),QuickTimeFileTest.hdlr("dhlr","alis"),atom("dinf",full("dref",u4(1),QuickTimeFileTest.full("alis",1))),stbl)));
		byte[] mvhd=full("mvhd",u4(0),u4(0),u4(600),u4(780),u4(0x10000),QuickTimeFileTest.u2(0xff),new byte[10],QuickTimeFileTest.identity(1),new byte[24],u4(2));
		return QuickTimeFileTest.concat(atom("mdat",media),atom("moov",mvhd,trak));
	}
	private static byte[] atom(String type,byte[]... parts){return QuickTimeFileTest.atom(type,parts);}
	private static byte[] full(String type,byte[]... parts){return QuickTimeFileTest.full(type,0,parts);}
	private static byte[] u4(int v){return QuickTimeFileTest.u4(v);}

	private static void oracle() throws Exception {
		int checked=0;
		for(String line:Files.readAllLines(TestData.file("quicktime/audio/oracle.txt").toPath(),StandardCharsets.UTF_8)){
			if(line.startsWith("#")||line.isBlank())continue;
			String[] parts=line.split(" ",3);String hash=parts[0];int frames=Integer.parseInt(parts[1]);String target=parts[2];
			QuickTimeFile q=QuickTimeFile.open(TestData.file(target));QuickTimeFile.Track t=QuickTimeSound.soundTracks(q).get(0);
			QuickTimeSound.Pcm media=QuickTimeSound.media(t.media);
			java.io.ByteArrayOutputStream fed=new java.io.ByteArrayOutputStream();int n=0;
			if(frames==-1){ // 'ima4': the packet bytes QuickTime handed over
				for(QuickTimeSound.Segment g:QuickTimeSound.segments(t,media))if(!g.empty())fed.writeBytes(QuickTimeSound.packetBytes(t.media,g.mediaStart,g.mediaFrames));
				q.close();check(QuickTimeFileTest.sha256(fed.toByteArray()).equals(hash),target+": the packets differ from QuickTime's");checked++;continue;
			}
			for(QuickTimeSound.Segment g:QuickTimeSound.segments(t,media)){
				if(g.empty())continue;
				short[] s=java.util.Arrays.copyOfRange(media.samples,(int)g.mediaStart*media.channels,(int)(g.mediaStart+g.mediaFrames)*media.channels);
				fed.writeBytes(new QuickTimeSound.Pcm(s,media.rate,media.channels).bytes());n+=s.length/media.channels;
			}
			q.close();
			check(n==frames,target+": "+n+" frames, QuickTime played "+frames);
			check(QuickTimeFileTest.sha256(fed.toByteArray()).equals(hash),target+": the samples differ from QuickTime's");
			checked++;
		}
		System.out.println("QuickTime sound oracle: "+checked+" movies match");
	}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
}
