import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Mp3Decoder against macOS's own MP3 decoder: tests/data/mp3/oracle.txt keeps what CoreAudio made of each test MP3
 * (block RMS per channel, samples of the loudest blocks; tools/mp3/Mp3Oracle -features), covering MPEG-1/2/2.5, every
 * sample rate group, joint/forced M/S/dual/mono, CRC, VBR and short blocks. Then the stream handling (ID3 tags, junk,
 * a cut-off frame), seeking, an MP3 sound track inside a QuickTime movie, the Movie Toolbox's view of an MP3 file and the
 * streaming player. Headless; needs no audio device (the player part is skipped without one).
 */
public class Mp3DecoderTest {
	static int failures;
	static void check(String what,boolean ok){if(!ok){failures++;System.out.println("FAIL: "+what);}}

	public static void main(String[] args) throws Exception {
		oracle();framing();seeking();movieTrack();movieAsset();streaming();
		if(failures>0){System.out.println("Mp3DecoderTest: "+failures+" failure(s)");System.exit(1);}
		System.out.println("Mp3DecoderTest: passed");System.exit(0);
	}

	static File data(String name){return TestData.file("mp3/"+name);}

	/** Every file of the oracle within a rounding step of CoreAudio's decoding. */
	static void oracle() throws Exception {
		int files=0;
		for(String line:Files.readAllLines(data("oracle.txt").toPath())){
			if(line.startsWith("#")||line.isBlank())continue;
			String[] w=line.trim().split("\\s+");String name=w[0];
			Mp3Decoder.Stream s=Mp3Decoder.scan(data(name));short[] ours=s.decodeAll();int ch=s.channels();
			int lag=Integer.parseInt(w[2]);int i=4;
			List<Integer> rms=new ArrayList<Integer>();while(!w[i].startsWith("@"))rms.add(Integer.parseInt(w[i++]));
			int blocks=rms.size()/ch,worst=0;
			for(int c=0;c<ch;c++)for(int b=0;b<blocks;b++){
				double e=0;for(int k=b*1152;k<b*1152+1152;k++){int at=(k+lag)*ch+c;double v=at<ours.length?ours[at]:0;e+=v*v;}
				worst=Math.max(worst,(int)Math.abs(Math.round(Math.sqrt(e/1152))-rms.get(c*blocks+b)));
			}
			check(name+": block RMS off by "+worst,worst<=1);
			int sampleWorst=0;
			while(i<w.length){int frame=Integer.parseInt(w[i++].substring(1));for(int k=0;k<32;k++){int v=Integer.parseInt(w[i++]);sampleWorst=Math.max(sampleWorst,Math.abs(ours[(frame+lag+k)*ch]-v));}}
			check(name+": samples off by "+sampleWorst,sampleWorst<=1);
			files++;
		}
		check("16 oracle files, saw "+files,files==16);
	}

	/** An ID3v2 tag, junk between frames, an ID3v1 tag and a frame cut off at the end change nothing but what they must. */
	static void framing() throws Exception {
		File f=data("chord-cbr128.mp3");byte[] plain=Files.readAllBytes(f.toPath());
		Mp3Decoder.Stream s=Mp3Decoder.scan(plain);short[] pcm=s.decodeAll();
		check("LAME's Info frame (at 0) is not sound: first frame at "+s.offsets[0],s.offsets[0]==Mp3Decoder.Header.at(plain,0).length);
		check("1 s + encoder delay and padding = 40 frames: "+s.frames(),s.frames()==40);
		check("looks like MP3",Mp3Decoder.looksLikeMp3(f));
		check("a movie does not",!Mp3Decoder.looksLikeMp3(data("sweep-12k-mp3track.mov")));
		check("the oracle text does not",!Mp3Decoder.looksLikeMp3(data("oracle.txt")));
		// ID3v2 (10-byte header, syncsafe size 30) + junk after the second frame + ID3v1
		int second=s.offsets[2];
		java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream();
		o.write(new byte[]{'I','D','3',3,0,0,0,0,0,30});o.write(new byte[30]);
		o.write(plain,0,second);byte[] junk=new byte[77];new java.util.Random(5).nextBytes(junk);junk[0]=(byte)0xff;o.write(junk);o.write(plain,second,plain.length-second);
		byte[] tag=new byte[128];tag[0]='T';tag[1]='A';tag[2]='G';o.write(tag);
		Mp3Decoder.Stream t=Mp3Decoder.scan(o.toByteArray());
		check("same frames through tags and junk: "+t.frames(),t.frames()==s.frames());
		check("same sound through tags and junk",Arrays.equals(t.decodeAll(),pcm));
		Mp3Decoder.Stream cut=Mp3Decoder.scan(Arrays.copyOf(plain,plain.length-100));
		check("a cut-off last frame is dropped: "+cut.frames(),cut.frames()==s.frames()-1);
		boolean refused=false;try{Mp3Decoder.scan(new byte[5000]);}catch(java.io.IOException e){refused=true;}
		check("no frames: IOException",refused);
	}

	/** Decoding from a sample on gives what decoding from the start gives there (priming frames refill the reservoir). */
	static void seeking() throws Exception {
		for(String name:new String[]{"bursts-vbr2.mp3","clicks-11k.mp3","sweep-mono.mp3"}){
			Mp3Decoder.Stream s=Mp3Decoder.scan(data(name));short[] all=s.decodeAll();int ch=s.channels();
			for(long start:new long[]{0,s.samplesPerFrame()*9+123,s.totalSamples()/2}){
				byte[] b=s.pcm(start).readAllBytes();short[] got=new short[b.length/2];for(int i=0;i<got.length;i++)got[i]=(short)((b[2*i]<<8)|(b[2*i+1]&0xff));
				short[] want=Arrays.copyOfRange(all,(int)start*ch,all.length);
				check(name+" from "+start+": "+got.length+" samples, "+want.length+" expected",Arrays.equals(got,want));
			}
		}
	}

	/** A QuickTime movie with an MP3 sound track (ffmpeg's muxing: one media sample per frame) plays the MP3's sound. */
	static void movieTrack() throws Exception {
		QuickTimeFile q=QuickTimeFile.open(data("sweep-12k-mp3track.mov"));
		check("'.mp3' track decodable",QuickTimeSound.canDecode(q));
		QuickTimeSound.Pcm p=QuickTimeSound.movie(q);
		short[] mp3=Mp3Decoder.scan(data("sweep-12k.mp3")).decodeAll();
		check("12 kHz stereo: "+p.rate+" Hz "+p.channels+"ch",p.rate==12000&&p.channels==2);
		int shift=-1;
		for(int lag=0;lag<3000&&shift<0;lag++){boolean same=true;for(int i=0;i<2000&&same;i++)same=p.samples[1000+i]==mp3[1000+i+lag];if(same)shift=lag;}
		check("the MP3's own samples (from the edit's media time)",shift>=0);
		if(shift>=0)check("edit offset "+shift/2+" = the track's first edit",shift/2==q.tracks.get(0).edits.get(0).mediaTime*12000L/q.tracks.get(0).media.timeScale); // interleaved stereo
	}

	/** The native Movie Toolbox opens an MP3 file as a sound-only movie of time scale 600 (QuickTime 4's MP3 import). */
	static void movieAsset() throws Exception {
		File f=data("sweep-32k.mp3");
		TQTMovie.MovieAsset a=TQTMovie.assetFor(f);
		check("MP3 asset",a.mp3!=null&&a.hasAudio()&&!a.hasVideo());
		check("time scale 600",a.timeScale==600);
		long want=a.mp3.totalSamples()*600/32000;
		check("duration "+a.duration+", expected "+want,a.duration==want);
		check("stream format 32 kHz stereo",a.audioStream().getFormat().getSampleRate()==32000f&&a.audioStream().getFormat().getChannels()==2);
	}

	/** The streaming player advances while it plays and keeps its place when stopped (skipped without an audio device). */
	static void streaming() throws Exception {
		Mp3Decoder.Stream s=Mp3Decoder.scan(data("chord-24k.mp3"));
		StreamingSound p=StreamingSound.of(s);
		check("length "+p.getMicrosecondLength(),Math.abs(p.getMicrosecondLength()-s.millis()*1000)<1000);
		p.setLevel(0); // silent
		p.start();Thread.sleep(400);
		long at=p.getMicrosecondPosition();
		if(at==0){TestSkip.part("no audio device: the player is not checked");p.close();return;}
		check("playing: at "+at+" us",at>100000&&at<900000);
		p.stop();long stopped=p.getMicrosecondPosition();Thread.sleep(200);
		check("stopped stays put",p.getMicrosecondPosition()==stopped);
		p.setMicrosecondPosition(500000);check("repositioned",Math.abs(p.getMicrosecondPosition()-500000)<1000);
		p.setLoop(true);p.start();Thread.sleep(800);check("looping keeps it inside the sound",p.getMicrosecondPosition()<p.getMicrosecondLength());
		p.close();
	}
}
