/**
 * A streaming voice asks its Source for a new buffer whenever the mixer has consumed the last one, so a synthesizer
 * the program keeps changing while it plays is read again and again. The Sound Driver's four-tone record works that
 * way: Space Quest 1 writes ONE 52-byte request for a whole tune and then changes its rates in place. Reading the
 * record once held the first note for the length of the request - a long beep instead of music.
 */
public class SoundStreamingVoiceTest {
	public static void main(String[] args) {
		SoundMixer68k mixer=SoundMixer68k.get();
		final int chunk=64,fills=5;
		final int[] filled={0};
		// Each refill hands out a different constant level, as a changed rate would give a different note.
		SoundMixer68k.Source source=new SoundMixer68k.Source(){
			@Override public int fill(short[] left,short[] right){
				if(filled[0]>=fills)return 0;
				short level=(short)(1000*(filled[0]+1));
				for(int i=0;i<chunk;i++)left[i]=level;
				filled[0]++;return chunk;
			}
		};
		short[] buffer=new short[chunk];
		SoundMixer68k.Voice streaming=new SoundMixer68k.Voice(buffer,buffer,SoundMixer68k.RATE,1,source);
		int[] mix=new int[chunk*2];int rounds=0;
		while(mixer.mixVoice(streaming,mix,chunk)){
			if(++rounds>fills+2)throw new AssertionError("a streaming voice never ended");
			java.util.Arrays.fill(mix,0);
		}
		if(filled[0]!=fills)throw new AssertionError("the source was asked for "+filled[0]+" buffers, not "+fills+": the mixer read it once instead of refilling");

		// A decoded voice must still play its buffer exactly once.
		short[] pcm=new short[chunk];java.util.Arrays.fill(pcm,(short)1234);
		SoundMixer68k.Voice decoded=new SoundMixer68k.Voice(pcm,pcm,SoundMixer68k.RATE,1);
		java.util.Arrays.fill(mix,0);
		if(mixer.mixVoice(decoded,mix,chunk))throw new AssertionError("a decoded voice must end when its buffer runs out");
		if(mix[0]!=1234)throw new AssertionError("a decoded voice must mix its own samples, not "+mix[0]);

		// Linked voices (queued bufferCmds, SoundMixer68k.link) follow each other within the chunk: iTunes streams 35 ms
		// buffers and each used to start a chunk or more after the previous one ended - a hole between every two buffers.
		short[] first=new short[100],second=new short[100];java.util.Arrays.fill(first,(short)1000);java.util.Arrays.fill(second,(short)2000);
		SoundMixer68k.Voice a=new SoundMixer68k.Voice(first,first,SoundMixer68k.RATE,1),b=new SoundMixer68k.Voice(second,second,SoundMixer68k.RATE,1);
		if(!mixer.link(a,b))throw new AssertionError("a voice that has not ended must take a successor");
		int[] chained=new int[150*2];java.util.List<SoundMixer68k.Voice> done=new java.util.ArrayList<SoundMixer68k.Voice>();
		mixer.mixChain(a,chained,150,done);
		for(int i=0;i<150;i++){int want=i<100?1000:2000;if(chained[i*2]!=want||chained[i*2+1]!=want)throw new AssertionError("frame "+i+" of the chained chunk is "+chained[i*2]+", not "+want);}
		if(!done.equals(java.util.List.of(a))||!b.started)throw new AssertionError("the first voice must be done and the linked one started, not "+done+" started="+b.started);
		mixer.stop(b);
		SoundMixer68k.Voice c=new SoundMixer68k.Voice(first,first,SoundMixer68k.RATE,1);
		if(mixer.link(b,c))throw new AssertionError("a stopped voice must not take a successor (the queue starts it instead)");

		// A buffer counts as nearly over two chunks before its end (Voice.onNearEnd): VocalWriter sends its next 50 ms buffer from
		// the callBack of the one playing, and a callBack at the very end left an 8 ms hole after every buffer. Once the mixer
		// has run out of a voice it takes no successor any more (one linked then would never start, and the music stopped).
		short[] longer=new short[SoundMixer68k.NEAR_END_FRAMES+300];
		SoundMixer68k.Voice nearing=new SoundMixer68k.Voice(longer,longer,SoundMixer68k.RATE,1);
		final boolean[] noticed={false};nearing.onNearEnd(()->noticed[0]=true);
		int[] scratch=new int[200*2];done.clear();
		mixer.mixChain(nearing,scratch,200,done);
		if(noticed[0]||nearing.nearlyEnded)throw new AssertionError("a buffer with more than "+SoundMixer68k.NEAR_END_FRAMES+" frames left is not nearly over");
		mixer.mixChain(nearing,scratch,200,done);
		if(!noticed[0]||!nearing.nearlyEnded)throw new AssertionError("a buffer with "+(longer.length-400)+" frames left must report that it is nearly over");
		while(done.isEmpty())mixer.mixChain(nearing,scratch,200,done);
		SoundMixer68k.Voice late=new SoundMixer68k.Voice(first,first,SoundMixer68k.RATE,1);
		if(mixer.link(nearing,late))throw new AssertionError("a voice the mixer has run out of must not take a successor");

		// play stop (SoundMixer68k.fadeOut) ramps the voice down instead of cutting it in the middle of its waveform:
		// がんばれコリ君！ clicked whenever a note was stopped.
		short[] held=new short[1000];java.util.Arrays.fill(held,(short)10000);
		SoundMixer68k.Voice fading=new SoundMixer68k.Voice(held,held,SoundMixer68k.RATE,1);
		fading.fadeRequest=100;
		int[] faded=new int[200*2];
		if(mixer.mixVoice(fading,faded,200))throw new AssertionError("a faded-out voice must end when the fade does");
		if(faded[0]!=10000||faded[99*2]<=0||faded[99*2]>200||faded[100*2]!=0||faded[199*2]!=0||!fading.stopped)
			throw new AssertionError("the fade must fall from full level to 0 over 100 frames: "+faded[0]+" "+faded[99*2]+" "+faded[100*2]+" stopped="+fading.stopped);
		for(int i=1;i<100;i++)if(faded[i*2]>faded[(i-1)*2])throw new AssertionError("the fade rises at frame "+i);

		// A closed stack's sound (SoundMixer68k.release) plays on at full level for the hold, then fades the same way.
		SoundMixer68k.Voice held2=new SoundMixer68k.Voice(held,held,SoundMixer68k.RATE,1);
		held2.fadeHoldRequest=50;held2.fadeRequest=100;
		int[] graced=new int[200*2];
		if(mixer.mixVoice(held2,graced,200))throw new AssertionError("a released voice must end when its fade does");
		if(graced[49*2]!=10000||graced[50*2]!=10000||graced[149*2]<=0||graced[149*2]>200||graced[150*2]!=0||!held2.stopped)
			throw new AssertionError("full level for 50 frames, then a 100-frame fade: "+graced[49*2]+" "+graced[50*2]+" "+graced[149*2]+" "+graced[150*2]);

		// A play note shorter than its sound (Harpsichord c4s) is cut with a short fade, not at full level.
		short[] tone=new short[1000];java.util.Arrays.fill(tone,(short)10000);
		short[][] cut=TSound.noteSamples(tone,tone,tone.length,500,50);
		if(cut[0].length!=500||cut[1]!=cut[0])throw new AssertionError("a mono note keeps one buffer of the note's length");
		if(cut[0][0]!=10000||cut[0][449]!=10000||cut[0][499]!=0||cut[0][475]>=10000||cut[0][475]<=0)
			throw new AssertionError("the cut note must fade over its last 50 frames: "+cut[0][449]+" "+cut[0][475]+" "+cut[0][499]);
		short[][] padded=TSound.noteSamples(tone,tone,100,300,50);
		if(padded[0][99]!=10000||padded[0][100]!=0||padded[0][299]!=0)throw new AssertionError("a note longer than its sound plays it whole, then silence");
		short[][] rest=TSound.noteSamples(tone,tone,0,300,50);
		for(short v:rest[0])if(v!=0)throw new AssertionError("a rest is silence");

		// A note longer than a looping sound repeats the loop (HyperCard's flute: 2048 frames, loop 744-1300), as the
		// Sound Manager's freqDurationCmd does; it was padded with silence after 0.09 s.
		short[] ramp=new short[2048];for(int i=0;i<ramp.length;i++)ramp[i]=(short)i;
		short[][] looped=TSound.noteSamples(ramp,ramp,ramp.length,5000,50,744,1300);
		if(looped[0][1299]!=1299||looped[0][1300]!=744||looped[0][1300+556]!=744||looped[0][4000]!=744+(4000-744)%556)
			throw new AssertionError("the note must go round the loop: "+looped[0][1300]+" "+looped[0][1856]+" "+looped[0][4000]);
		if(looped[0][4999]!=0)throw new AssertionError("a looped note is cut with a fade at its end: "+looped[0][4999]);
		short[][] once=TSound.noteSamples(ramp,ramp,ramp.length,5000,50,5263,5264);
		if(once[0][2047]!=2047||once[0][2048]!=0)throw new AssertionError("a one-frame loop (Harpsichord 5263-5264) is no loop");

		// Base notes: c4 is MIDI 60 and plays against the sound's own base note (HyperCard J-2.3 sends freqDurationCmd 60
		// for c4 on its Harpsichord, base 67: a fifth lower than the recording; HyperZebra played the recording as c4).
		TSound.NoteInfo harpsichord=TSound.builtInNoteInfo("Harpsichord");
		if(harpsichord==null||harpsichord.baseNote!=67||harpsichord.loops(5264))throw new AssertionError("HyperCard's Harpsichord is base note 67, unlooped");
		if(TSound.builtInNoteInfo("boing").baseNote!=74)throw new AssertionError("Boing is base note 74");
		TSound.NoteInfo flute=TSound.builtInNoteInfo("Flute");
		if(flute.baseNote!=57||!flute.loops(2048)||flute.loopStart!=744||flute.loopEnd!=1300)throw new AssertionError("flute is base note 57 looping 744-1300");
		if(TSound.builtInNoteInfo("ゲーム")!=null)throw new AssertionError("only HyperCard's own sounds have built-in base notes");
		// A format 2 'snd ' with a bufferCmd to a standard header: base note 67, loop 100-400
		byte[] snd=new byte[14+22+8];
		snd[1]=2;snd[5]=1;snd[6]=(byte)0x80;snd[7]=81;snd[13]=14; // format 2, 1 command: bufferCmd, offset 14
		snd[14+12+2]=100>>8;snd[14+12+3]=100;snd[14+16+2]=(byte)(400>>8);snd[14+16+3]=(byte)400;snd[14+21]=67;
		TSound.NoteInfo fromSnd=TSound.sndNoteInfo(snd);
		if(fromSnd==null||fromSnd.baseNote!=67||fromSnd.loopStart!=100||fromSnd.loopEnd!=400)throw new AssertionError("the snd header's base note and loop");
		snd[14+20]=(byte)0xfe; // compressed (MACE): the loop is not in sample frames
		if(TSound.sndNoteInfo(snd).loops(10000))throw new AssertionError("a compressed header is played unlooped");
		snd[14+21]=0;
		if(TSound.sndNoteInfo(snd).baseNote!=60)throw new AssertionError("base note 0 is middle C");
		// AIFF: INST base note 69 with a sustain loop between MARK 1 (10) and MARK 2 (90); without INST: none
		java.io.ByteArrayOutputStream aiff=new java.io.ByteArrayOutputStream();java.io.DataOutputStream out=new java.io.DataOutputStream(aiff);
		try{
			out.writeBytes("FORM");out.writeInt(0);out.writeBytes("AIFF");
			out.writeBytes("MARK");out.writeInt(2+2*(2+4+2));out.writeShort(2);
			out.writeShort(1);out.writeInt(10);out.writeByte(1);out.writeByte('a');
			out.writeShort(2);out.writeInt(90);out.writeByte(1);out.writeByte('b');
			out.writeBytes("INST");out.writeInt(20);out.writeByte(69);out.writeByte(0);out.writeByte(0);out.writeByte(127);out.writeByte(0);out.writeByte(127);out.writeShort(0);
			out.writeShort(1);out.writeShort(1);out.writeShort(2);out.writeShort(0);out.writeShort(0);out.writeShort(0);
		}catch(java.io.IOException e){throw new AssertionError(e);}
		TSound.NoteInfo fromAiff=TSound.aiffNoteInfo(aiff.toByteArray());
		if(fromAiff==null||fromAiff.baseNote!=69||fromAiff.loopStart!=10||fromAiff.loopEnd!=90)
			throw new AssertionError("the AIFF INST base note and sustain loop: "+(fromAiff==null?"none":fromAiff.baseNote+" "+fromAiff.loopStart+"-"+fromAiff.loopEnd));
		byte[] plain=new byte[]{'F','O','R','M',0,0,0,4,'A','I','F','F'};
		if(TSound.aiffNoteInfo(plain)!=null)throw new AssertionError("an AIFF without INST has no base note (Home's SND_128.aiff: by name)");
		if(TSound.noteInfo(null,"Harpsichord").baseNote!=67||TSound.noteInfo(null,"KLICK").baseNote!=60)
			throw new AssertionError("noteInfo falls back to HyperCard's sounds by name, else middle C");

		System.out.println("SoundStreamingVoiceTest passed");
	}
}
