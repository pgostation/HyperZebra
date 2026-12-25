import java.io.ByteArrayInputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.List;

import javax.sound.midi.MidiEvent;
import javax.sound.midi.MidiSystem;
import javax.sound.midi.Sequence;
import javax.sound.midi.ShortMessage;
import javax.sound.sampled.AudioFileFormat;
import javax.sound.sampled.AudioFormat;
import javax.sound.sampled.AudioInputStream;
import javax.sound.sampled.AudioSystem;

/**
 * Sound and movie files for HyperZebra's media player (MediaDocument): what counts as one - by Finder type, by name, by
 * content, a sound file's 'snd ' resources - and how each is decoded: AIFF and WAVE, Apple's IMA 4:1 AIFF-C, SoundEdit's
 * 8-bit data fork at 22.254 kHz, standard and extended (16-bit stereo) 'snd ' headers, a Standard MIDI File, an MP3, a
 * QuickTime movie's video and sound; the Mac's odd rates resampled for the host, and the samples streamed from the array
 * as they are. Headless, HyperZebra's own decoders only (-Dhz68k.xcmdmovie=native).
 */
public class MediaDocumentTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}
	static void type(File f,String typeCreator) throws Exception {byte[] info=new byte[16];System.arraycopy(typeCreator.getBytes("US-ASCII"),0,info,0,8);FinderInfo68k.write(f,info);}
	static MediaDocument.Kind kind(File f){return MediaDocument.kindOf(f,FinderInfo68k.type(f));}

	/** A format 1 'snd ' (sampled synth, one bufferCmd) with a standard header: 8-bit unsigned mono. */
	static byte[] standardSnd(byte[] samples,int rate){
		byte[] b=new byte[20+22+samples.length];
		b[1]=1;b[3]=1;b[5]=5;b[9]=(byte)0x80;b[11]=1;b[12]=(byte)0x80;b[13]=0x51;b[19]=20;
		put32(b,24,samples.length);put32(b,28,(long)rate<<16);b[41]=60;
		System.arraycopy(samples,0,b,42,samples.length);
		return b;
	}
	/** The same with an extended header (encode $FF): 16-bit signed, {@code channels} interleaved. */
	static byte[] extendedSnd(short[] samples,int channels,int rate){
		byte[] b=new byte[20+64+samples.length*2];
		b[1]=1;b[3]=1;b[5]=5;b[9]=(byte)0x80;b[11]=1;b[12]=(byte)0x80;b[13]=0x51;b[19]=20;
		put32(b,24,channels);put32(b,28,(long)rate<<16);b[40]=(byte)0xFF;b[41]=60;put32(b,42,samples.length/channels);b[69]=16;
		for(int i=0;i<samples.length;i++){b[84+i*2]=(byte)(samples[i]>>8);b[85+i*2]=(byte)samples[i];}
		return b;
	}
	static void put32(byte[] b,int at,long v){b[at]=(byte)(v>>24);b[at+1]=(byte)(v>>16);b[at+2]=(byte)(v>>8);b[at+3]=(byte)v;}

	public static void main(String[] args) throws Exception {
		PCARD.language="en";
		File dir=Files.createTempDirectory("hz-media").toFile();

		// AIFF by its name (the Finder's guess 'AIFF'), WAVE by its name and by its header alone
		byte[] ramp=new byte[2205];for(int i=0;i<ramp.length;i++)ramp[i]=(byte)(i%64-32);
		File aiff=new File(dir,"chime.aiff");
		AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(ramp),new AudioFormat(22050,8,1,true,true),ramp.length),AudioFileFormat.Type.AIFF,aiff);
		check(kind(aiff)==MediaDocument.Kind.SAMPLED,"an .aiff file is a sampled sound");
		TQTMovie.MovieAsset a=MediaDocument.load(aiff,MediaDocument.Kind.SAMPLED,null);
		check(a.sound!=null&&a.sound.frames()==2205&&a.sound.rate==22050&&a.sound.channels==1&&a.sound.samples[1]==(short)(-31<<8),"its samples as 16-bit PCM at its rate");
		check(a.timeScale>0&&a.duration*1000L/a.timeScale==100,"its length: 100 ms");
		File wav=new File(dir,"bounce.wav");
		AudioSystem.write(new AudioInputStream(new ByteArrayInputStream(ramp),new AudioFormat(11025,8,1,true,false),ramp.length),AudioFileFormat.Type.WAVE,wav);
		check(kind(wav)==MediaDocument.Kind.SAMPLED&&MediaDocument.typeFor(wav,MediaDocument.Kind.SAMPLED)==MediaDocument.WAVE,"a .wav file, seen by programs as 'WAVE'");
		File bare=new File(dir,"Boing");Files.copy(wav.toPath(),bare.toPath());
		check(kind(bare)==MediaDocument.Kind.SAMPLED,"a WAVE file without type or extension, by its header");

		// Apple's IMA 4:1 AIFF-C (Otto Matic's songs): 34-byte packets of 64 samples, silent packets here
		File ima=new File(dir,"song.aif");Files.write(ima.toPath(),ima4Aifc(10));type(ima,"AIFCSCPL");
		a=MediaDocument.load(ima,kind(ima),null);
		check(kind(ima)==MediaDocument.Kind.SAMPLED&&a.sound!=null&&a.sound.frames()==640,"an IMA 4:1 AIFF-C decoded: "+(a.sound==null?"none":a.sound.frames()+" frames"));

		// SoundEdit: unsigned 8-bit samples in the data fork at 22.254 kHz
		File soundEdit=new File(dir,"Daffy");Files.write(soundEdit.toPath(),new byte[]{(byte)0x80,(byte)0xFF,0,(byte)0x80});type(soundEdit,"FSSDSFX!");
		check(kind(soundEdit)==MediaDocument.Kind.SOUNDEDIT,"a SoundEdit file ('FSSD')");
		a=MediaDocument.load(soundEdit,MediaDocument.Kind.SOUNDEDIT,null);
		check(a.sound.rate==MediaDocument.RATE_22KHZ&&a.sound.samples[0]==0&&a.sound.samples[1]==127<<8&&a.sound.samples[2]==-128<<8,"its samples at rate22khz, centred");

		// a System 7 sound file: 'snd ' resources, standard 8-bit and extended 16-bit stereo headers
		File sfil=new File(dir,"Bells");Files.write(sfil.toPath(),new byte[0]);type(sfil,"sfilmovr");
		short[] stereo=new short[200];for(int i=0;i<stereo.length;i++)stereo[i]=(short)(i%2==0?i*100:-i*100);
		ResourceFile68k rf=new ResourceFile68k(sfil);
		rf.add(new ResourceFile68k.Resource(MediaDocument.SND,8192,"Ding",0,standardSnd(new byte[]{(byte)0x80,(byte)0x90,(byte)0x70},11025)));
		rf.add(new ResourceFile68k.Resource(MediaDocument.SND,8193,"Dong",0,extendedSnd(stereo,2,44100)));
		rf.write();
		check(kind(sfil)==MediaDocument.Kind.SOUND_RESOURCES,"a sound file ('sfil')");
		List<MediaDocument.Sound> sounds=MediaDocument.sounds(sfil);
		check(sounds.size()==2&&sounds.get(0).toString().equals("Ding")&&sounds.get(1).id==8193,"its sounds by name, in file order");
		a=MediaDocument.load(sfil,MediaDocument.Kind.SOUND_RESOURCES,sounds.get(0));
		check(a.sound.frames()==3&&a.sound.rate==11025&&a.sound.samples[1]>>8==16&&a.sound.samples[2]>>8==-16,"a standard header: 8-bit mono ("+java.util.Arrays.toString(a.sound.samples)+")");
		a=MediaDocument.load(sfil,MediaDocument.Kind.SOUND_RESOURCES,sounds.get(1));
		check(a.sound.frames()==100&&a.sound.channels==2&&a.sound.rate==44100&&a.sound.samples[2]==200&&a.sound.samples[3]==-300,"an extended header: 16-bit stereo, every frame ("+a.sound.frames()+")");
		// HyperTalk's play reads a stack's 'snd ' (kept raw as .data) the same way: the extended header used to give 2 frames
		File data=new File(dir,"snd_8193.data");Files.write(data.toPath(),extendedSnd(stereo,2,44100));
		try(AudioInputStream played=TSound.openAudioInputStream(data)){
			AudioFormat f=played.getFormat();
			check(played.getFrameLength()==100&&f.getChannels()==2&&f.getSampleSizeInBits()==16&&f.getSampleRate()==44100,"play's 'snd ' with an extended header: "+played.getFrameLength()+" frames, "+f);
		}
		Files.write(data.toPath(),standardSnd(new byte[]{(byte)0x80,(byte)0x90,(byte)0x70},11025));
		try(AudioInputStream played=TSound.openAudioInputStream(data)){check(played.getFrameLength()==3&&played.getFormat().getChannels()==1,"and with a standard header");}
		File loose=new File(dir,"Sounds unpacked");Files.write(loose.toPath(),new byte[0]);
		rf=new ResourceFile68k(loose);rf.add(new ResourceFile68k.Resource(MediaDocument.SND,128,"Beep",0,standardSnd(new byte[]{0,1},22050)));rf.write();
		check(kind(loose)==MediaDocument.Kind.SOUND_RESOURCES,"a typeless file holding sounds");
		File game=new File(dir,"Game Sounds");Files.copy(loose.toPath(),game.toPath());
		rf=new ResourceFile68k(game);rf.add(new ResourceFile68k.Resource(MediaDocument.SND,128,"Beep",0,standardSnd(new byte[]{0,1},22050)));rf.write();type(game,"SFILGAME");
		check(kind(game)==MediaDocument.Kind.SOUND_RESOURCES,"a game's own sound file (another type, sounds only, empty data fork)");
		File withCode=new File(dir,"Program");Files.write(withCode.toPath(),new byte[0]);
		rf=new ResourceFile68k(withCode);rf.add(new ResourceFile68k.Resource(MediaDocument.SND,128,null,0,standardSnd(new byte[]{0},22050)));
		rf.add(new ResourceFile68k.Resource(MediaDocument.CODE,0,null,0,new byte[16]));rf.write();
		check(kind(withCode)==null,"a file with program code is no sound file");
		File other=new File(dir,"notes.txt");Files.write(other.toPath(),"hello".getBytes("US-ASCII"));
		check(kind(other)==null,"a text file is no media file");
		File app=new File(dir,"Player");Files.write(app.toPath(),new byte[]{1,2,3});type(app,"APPLplyr");
		check(kind(app)==null,"a file of another Mac type is none");

		// a Standard MIDI File, by type and by its header
		Sequence seq=new Sequence(Sequence.PPQ,96);
		javax.sound.midi.Track t=seq.createTrack();
		t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_ON,0,60,90),0));t.add(new MidiEvent(new ShortMessage(ShortMessage.NOTE_OFF,0,60,0),96));
		File mid=new File(dir,"Invention");MidiSystem.write(seq,0,mid);
		check(kind(mid)==MediaDocument.Kind.MIDI,"a MIDI file without type, by its header");
		a=MediaDocument.load(mid,MediaDocument.Kind.MIDI,null);
		check(a.musicSequence!=null&&a.musicSequence.getTickLength()==96,"its music");

		// an MP3 and QuickTime movies from the tests' data
		File testData=new File("tests/data");
		File mp3=new File(dir,"theme.mp3");Files.copy(new File(testData,"mp3/chord-cbr128.mp3").toPath(),mp3.toPath());
		a=MediaDocument.load(mp3,kind(mp3),null);
		check(kind(mp3)==MediaDocument.Kind.MP3&&a.mp3!=null&&a.mp3.millis()>0,"an .mp3 file, decoded while it plays");
		File movie=new File(testData,"quicktime/video/video-smc-8.mov");
		a=MediaDocument.load(movie,kind(movie),null);
		check(kind(movie)==MediaDocument.Kind.MOVIE&&a.hasVideo()&&a.frameAtMillis(0)!=null,"a QuickTime movie's video");
		a.video.close();
		File soundMovie=new File(testData,"mp3/sweep-12k-mp3track.mov");
		a=MediaDocument.load(soundMovie,kind(soundMovie),null);
		check(a.hasAudio()&&!a.hasVideo(),"a movie's sound track");

		// the Mac's rates go to the host resampled; the samples stream from the array as bytes
		QuickTimeSound.Pcm odd=new QuickTimeSound.Pcm(new short[]{0,1000,2000,3000},MediaDocument.RATE_22KHZ,1);
		QuickTimeSound.Pcm host=MediaDocument.forHost(odd);
		check(HostSampleRate.plain(host.rate)&&host.frames()==(int)Math.floor(4*host.rate/odd.rate)&&host.samples[0]==0&&Math.abs(host.samples[2]-1009)<=1,"22.254 kHz resampled for the host: "+host.rate+" Hz, "+host.frames()+" frames");
		QuickTimeSound.Pcm st=new QuickTimeSound.Pcm(stereo,44100,2);
		check(MediaDocument.forHost(st)==st,"44.1 kHz stays as it is");
		byte[] all=st.bytes(),from;
		StreamingSound.Source source=StreamingSound.of(st).source();
		try(AudioInputStream s=source.open(10)){from=s.readAllBytes();check(s.getFrameLength()==90,"the stream from frame 10 has 90 frames");}
		check(java.util.Arrays.equals(from,java.util.Arrays.copyOfRange(all,40,all.length)),"its bytes are the samples' from frame 10 on");
		try(AudioInputStream s=source.open(0)){byte[] odd3=new byte[3],rest;int n=s.read(odd3,0,3);rest=s.readAllBytes();
			byte[] joined=new byte[n+rest.length];System.arraycopy(odd3,0,joined,0,n);System.arraycopy(rest,0,joined,n,rest.length);
			check(java.util.Arrays.equals(joined,all),"read in odd lengths, the bytes still follow each other");}

		// how each is stored, for the player to show
		check(MediaDocument.formats(aiff,MediaDocument.Kind.SAMPLED,null).equals(List.of("Sound: AIFF · 8-bit uncompressed · 22,050 Hz · mono")),"an AIFF's format: "+MediaDocument.formats(aiff,MediaDocument.Kind.SAMPLED,null));
		check(MediaDocument.formats(wav,MediaDocument.Kind.SAMPLED,null).equals(List.of("Sound: WAVE · 8-bit uncompressed · 11,025 Hz · mono")),"a WAVE file's: "+MediaDocument.formats(wav,MediaDocument.Kind.SAMPLED,null));
		check(MediaDocument.formats(ima,MediaDocument.Kind.SAMPLED,null).equals(List.of("Sound: AIFF-C · IMA 4:1 ('ima4') · 22,050 Hz · mono")),"an AIFF-C's compression: "+MediaDocument.formats(ima,MediaDocument.Kind.SAMPLED,null));
		check(MediaDocument.formats(soundEdit,MediaDocument.Kind.SOUNDEDIT,null).equals(List.of("Sound: SoundEdit · 8-bit uncompressed · 22,254.54 Hz · mono")),"a SoundEdit file's");
		check(MediaDocument.formats(sfil,MediaDocument.Kind.SOUND_RESOURCES,sounds.get(1)).equals(List.of("Sound: 16-bit uncompressed · 44,100 Hz · stereo"))
			&&MediaDocument.formats(sfil,MediaDocument.Kind.SOUND_RESOURCES,sounds.get(0)).equals(List.of("Sound: 8-bit uncompressed · 11,025 Hz · mono")),"each 'snd ' header's: "+MediaDocument.formats(sfil,MediaDocument.Kind.SOUND_RESOURCES,sounds.get(1)));
		byte[] mace=extendedSnd(new short[64],1,22254);mace[20+20]=(byte)0xFE;mace[20+57]=3; // a compressed header, compressionID 3
		check("Sound: MACE 3:1 ('MAC3') · 22,254 Hz · mono".equals(MediaDocument.sndFormat(mace)),"a compressed header names its compression: "+MediaDocument.sndFormat(mace));
		check(MediaDocument.formats(mid,MediaDocument.Kind.MIDI,null).equals(List.of("Music: Standard MIDI File (format 0) · 1 track")),"a MIDI file's: "+MediaDocument.formats(mid,MediaDocument.Kind.MIDI,null));
		List<String> mp3Format=MediaDocument.formats(mp3,MediaDocument.Kind.MP3,null);
		check(mp3Format.size()==1&&mp3Format.get(0).startsWith("Sound: MP3 (MPEG-1 Layer III) · 128 kbit/s · "),"an MP3's: "+mp3Format);
		List<String> movieFormat=MediaDocument.formats(movie,MediaDocument.Kind.MOVIE,null);
		check(movieFormat.size()==1&&movieFormat.get(0).startsWith("Video: Graphics ('smc ') · "),"a movie's video codec: "+movieFormat);

		for(File f:dir.listFiles())f.delete();dir.delete();
		if(failures>0)throw new AssertionError(failures+" failure(s)");
		System.out.println("MediaDocumentTest: all passed");
		System.exit(0);
	}

	/** An AIFF-C of {@code packets} silent IMA 4:1 mono packets at 22050 Hz. */
	static byte[] ima4Aifc(int packets){
		java.io.ByteArrayOutputStream o=new java.io.ByteArrayOutputStream();
		byte[] comm=new byte[18+4+18];
		comm[1]=1;put32(comm,2,packets*64);comm[7]=16;
		// 22050 as an 80-bit extended: exponent 16383+14, mantissa 22050<<(63-14)
		int e=16383+14;comm[8]=(byte)(e>>8);comm[9]=(byte)e;long m=22050L<<(63-14);for(int i=0;i<8;i++)comm[10+i]=(byte)(m>>(56-8*i));
		System.arraycopy("ima4".getBytes(),0,comm,18,4);comm[22]=17;System.arraycopy("IMA 16 bit 4-to-1".getBytes(),0,comm,23,17);
		byte[] ssnd=new byte[8+packets*34];
		int formSize=4+8+comm.length+8+ssnd.length;
		o.writeBytes("FORM".getBytes());o.writeBytes(be(formSize));o.writeBytes("AIFC".getBytes());
		o.writeBytes("COMM".getBytes());o.writeBytes(be(comm.length));o.writeBytes(comm);
		o.writeBytes("SSND".getBytes());o.writeBytes(be(ssnd.length));o.writeBytes(ssnd);
		return o.toByteArray();
	}
	static byte[] be(int v){return new byte[]{(byte)(v>>24),(byte)(v>>16),(byte)(v>>8),(byte)v};}
}
