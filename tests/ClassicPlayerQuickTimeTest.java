import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.file.Files;

/**
 * QuickTime's components in the browser's classic player (ClassicParts), headless in a Carbon program (PpcCarbonHarness; run
 * with -Dhz.portable68k=true): a tune queued to the Tune Player plays without a thread of its own, through the player's small
 * synthesizer (MidiSynth68k) and to its end, TuneStop silences it, the Note Allocator's notes sound; the graphics importers
 * read a PNG and a GIF and draw them into a window.
 */
public class ClassicPlayerQuickTimeTest {
	public static void main(String[] args) throws Exception {
		final File home=Files.createTempDirectory("hz-cpqt").toFile().getCanonicalFile();
		final File png=new File(home,"picture.png"),gif=new File(home,"picture.gif");
		BufferedImage image=new BufferedImage(20,10,BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<10;y++)for(int x=0;x<20;x++)image.setRGB(x,y,x<10?0xff0000:0x0000ff);
		javax.imageio.ImageIO.write(image,"png",png);javax.imageio.ImageIO.write(image,"gif",gif);
		PpcCarbonHarness.page=RealTime::new;
		PpcCarbonHarness.run("PlayerQuickTime",h->{
			int event=h.alloc(16),status=h.alloc(32);
			h.eq("driven",true,SoundMixer68k.driven);
			// a one-second tune
			int tune=h.call("OpenDefaultComponent",QuickTimeMusic68k.TUNE,0);h.check("the Tune Player opens",tune!=0);
			int header=longs(h,App68kBasilisk2QuickTimeTest.HEADER),notes=longs(h,App68kBasilisk2QuickTimeTest.TUNE);
			h.eq("TuneSetHeader",0,h.call("TuneSetHeader",tune,header));h.eq("TuneSetTimeScale",0,h.call("TuneSetTimeScale",tune,600));
			h.eq("TuneQueue",0,h.call("TuneQueue",tune,notes,0x10000,0,0x7fffffff,0,0,0));
			long start=System.nanoTime();int heard=0;
			while(true){
				h.call("WaitNextEvent",0,event,1,0);if(SoundMixer68k.get().sounding())heard++;
				h.eq("TuneGetStatus",0,h.call("TuneGetStatus",tune,status));
				if(h.readLong(status+16)==0)break;
				h.check("the tune ends",System.nanoTime()-start<3_000_000_000L);
			}
			long ms=(System.nanoTime()-start)/1_000_000;h.check("in its time: "+ms,ms>=900&&ms<=1600);h.check("its notes sound: "+heard,heard>5);
			// a long one, stopped
			int held=longs(h,App68kBasilisk2QuickTimeTest.LONG_TUNE);
			h.eq("TuneQueue",0,h.call("TuneQueue",tune,held,0x10000,0,0x7fffffff,0,0,0));
			idle(h,event,150);h.check("the long note sounds",SoundMixer68k.get().sounding());
			h.eq("TuneStop",0,h.call("TuneStop",tune,0));
			idle(h,event,1500);h.check("silent after TuneStop",!SoundMixer68k.get().sounding());
			h.check("nothing is polled any more",!SoundMixer68k.watching());
			h.call("CloseComponent",tune);
			// the Note Allocator
			int na=h.call("OpenDefaultComponent",QuickTimeMusic68k.NOTA,0),channel=h.alloc(4);
			h.eq("NANewNoteChannel",0,h.call("NANewNoteChannel",na,0,channel));
			h.eq("NAPlayNote",0,h.call("NAPlayNote",na,h.readLong(channel),60,90));idle(h,event,80);
			h.check("the note sounds",SoundMixer68k.get().sounding());
			h.eq("NAPlayNote off",0,h.call("NAPlayNote",na,h.readLong(channel),60,0));h.call("CloseComponent",na);
			// pictures
			int bounds=h.alloc(8);h.memory.writeWord(bounds,40);h.memory.writeWord(bounds+2,20);h.memory.writeWord(bounds+4,240);h.memory.writeWord(bounds+6,320);
			int window=h.call("NewCWindow",0,bounds,h.pstr("Pictures"),1,4,-1,0,0);h.check("a window",window!=0);
			int port=h.call("GetWindowPort",window);h.call("SetPort",port);
			for(File f:new File[]{png,gif}){
				String name=f.getName();int spec=h.alloc(72),importer=h.alloc(4),r=h.alloc(8);
				h.rt.toolbox.files.writeFileSpec(spec,f);
				h.eq("GetGraphicsImporterForFile "+name,0,h.call("GetGraphicsImporterForFile",spec,importer));int gi=h.readLong(importer);
				h.eq("natural bounds",0,h.call("GraphicsImportGetNaturalBounds",gi,r));h.eq("its height",10,h.readWord(r+4));h.eq("its width",20,h.readWord(r+6));
				h.eq("GraphicsImportSetGWorld",0,h.call("GraphicsImportSetGWorld",gi,port,0));h.eq("GraphicsImportDraw",0,h.call("GraphicsImportDraw",gi));
				int color=h.alloc(6);
				h.call("GetCPixel",3,3,color);h.eq("red of "+name,"ffff00000000",hex(h,color));
				h.call("GetCPixel",15,3,color);h.eq("blue of "+name,"00000000ffff",hex(h,color));
				h.call("CloseComponent",gi);h.call("EraseRect",r);
			}
		});
		for(File f:new File[]{png,gif})f.delete();home.delete();
		System.out.println("QuickTime components in the classic player: passed.");
		System.exit(0);
	}
	/** A page whose clock is the real one, as the tune's and the mixer's are in a browser */
	static final class RealTime extends PlayerSim {
		@Override public long nanoTime(){return System.nanoTime();}
		@Override public void sleep(long nanos){try{Thread.sleep(Math.max(1,nanos/1_000_000));}catch(InterruptedException e){Thread.currentThread().interrupt();}}
	}
	static int longs(PpcCarbonHarness h,int[] v) throws Exception {int p=h.alloc(v.length*4);for(int i=0;i<v.length;i++)h.memory.writeLong(p+4*i,v[i]);return p;}
	static void idle(PpcCarbonHarness h,int event,int ms) throws Exception {long end=System.nanoTime()+ms*1_000_000L;while(System.nanoTime()<end)h.call("WaitNextEvent",0,event,1,0);}
	static String hex(PpcCarbonHarness h,int p) throws Exception {StringBuilder b=new StringBuilder();for(int i=0;i<3;i++)b.append(String.format("%04x",h.readWord(p+2*i)));return b.toString();}
}
