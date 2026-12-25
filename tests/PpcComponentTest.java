import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * Components with PowerPC code, as QuickTime 5/6 and the fat system extensions register them: a 'thng' whose platform table
 * has only a PowerPC entry ('tppc' code) is registered on the Power Macintosh the extensions see, its code resource is
 * prepared as a fragment, and the fragment's main symbol - a routine descriptor, as in Apple's components - is called with
 * (ComponentParameters *, storage). Also the component's public resources ('thnr' map), GetComponentPublicResourceList's
 * stack frame, a Gestalt selector function that leaves the result slot alone (QuickTime PowerPlug's 'qtrs') and the
 * Sound Manager answers QuickTime 6's sound media handler reads in param1 (availableCmd, totalLoadCmd), and a GWorld whose
 * pixels its owner replaces the way QuickTime's QTNewGWorldFromPtr does.
 */
public final class PpcComponentTest {
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}
	static final int THNG_ID=128;

	public static void main(String[] args) throws Exception {
		List<ResourceFile68k.Resource> resources=new ArrayList<ResourceFile68k.Resource>();
		resources.add(new ResourceFile68k.Resource(fourcc("thng"),THNG_ID,null,0,thng()));
		resources.add(new ResourceFile68k.Resource(fourcc("tppc"),THNG_ID,null,0,componentPef()));
		resources.add(new ResourceFile68k.Resource(fourcc("thnr"),THNG_ID,null,0,thnr()));
		resources.add(new ResourceFile68k.Resource(fourcc("cpix"),THNG_ID,null,0,"2vuy".getBytes("ISO-8859-1")));
		PpcCarbonHarness.run("PowerPcComponent",resources,PpcComponentTest::powerPcComponent);
		PpcCarbonHarness.run("GestaltResultSlot",PpcComponentTest::gestaltResultSlot);
		PpcCarbonHarness.run("SndControlParam1",PpcComponentTest::sndControl);
		PpcCarbonHarness.run("GWorldPixelsReplaced",PpcComponentTest::gWorldPixelsReplaced);
		System.exit(0);
	}

	static void powerPcComponent(PpcCarbonHarness h) throws Exception {
		int cd=h.alloc(20);h.memory.writeLong(cd,fourcc("test"));h.memory.writeLong(cd+4,fourcc("ppcc"));
		short ref=(short)h.call("CurResFile");
		h.eq("RegisterComponentResourceFile registers the PowerPC-only component",1,h.call("RegisterComponentResourceFile",ref,0));
		int comp=h.call("FindNextComponent",0,cd);h.check("FindNextComponent finds it",comp!=0);
		int ci=h.call("OpenComponent",comp);h.check("OpenComponent: its PowerPC code answered kComponentOpenSelect with noErr",ci!=0);
		h.check("the PowerPC platform entry was chosen",h.rt.toolbox.components.componentById(comp).powerPC);
		h.call("SetComponentInstanceStorage",ci,0x1000);
		// the code answers what + storage: the call reached it through its routine descriptor with both arguments
		int pb=h.alloc(12);h.memory.writeByte(pb,0);h.memory.writeByte(pb+1,0);h.memory.writeWord(pb+2,5);h.memory.writeLong(pb+4,ci);
		h.eq("selector 5 with storage $1000",0x1005,h.call("CallComponentDispatch",pb));
		// public resources: the 'thnr' map with the thng's ID names 'cpix' 128 for the public ('cpix', 1)
		int out=h.alloc(4);
		h.eq("GetComponentPublicResource",0,(short)h.call("GetComponentPublicResource",comp,fourcc("cpix"),1,out));
		int handle=h.readLong(out);h.check("a Handle",handle!=0);
		h.eq("its data","2vuy",new String(h.memory.readBytes(h.readLong(handle),4),"ISO-8859-1"));
		h.eq("a public resource it does not have",Components68k.RES_NOT_FOUND,(short)h.call("GetComponentPublicResource",comp,fourcc("sent"),1,out));
		// without the installed QuickTime there is no list, but the 26 bytes of arguments are popped (10 were: the caller's frame broke)
		int list=h.alloc(4);h.memory.writeLong(list,-1);
		h.eq("GetComponentPublicResourceList",Components68k.RES_NOT_FOUND,(short)h.call("GetComponentPublicResourceList",fourcc("cpix"),1,0,cd,0,0,list));
		h.eq("no container",0,h.readLong(list));
		h.eq("CloseComponent",0,(short)h.call("CloseComponent",ci));
	}

	/** pascal OSErr f(OSType selector, long *response) that stores 1 and leaves its result slot as it was, as the QuickTime
	 *  PowerPlug's 'qtrs' function does: Gestalt must answer noErr whatever the stack held there. */
	static void gestaltResultSlot(PpcCarbonHarness h) throws Exception {
		int[] code={0x4e56,0x0000,0x206e,0x0008,0x20bc,0x0000,0x0001,0x4e5e,0x4e74,0x0008}; // LINK A6,#0; MOVEA.L 8(A6),A0; MOVE.L #1,(A0); UNLK A6; RTD #8
		int proc=h.alloc(code.length*2);for(int i=0;i<code.length;i++)h.memory.writeWord(proc+2*i,code[i]);
		int selector=fourcc("hzgs");
		h.eq("NewGestalt",0,(short)h.call("NewGestalt",selector,proc));
		M68kCpu cpu=h.rt.toolbox.cpu;h.memory.fill(cpu.a[7]-256,256,0xff); // garbage where the result slot will be
		int response=h.alloc(4);
		h.eq("Gestalt through the function: noErr",0,(short)h.call("Gestalt",selector,response));
		h.eq("response",1,h.readLong(response));
	}

	/** SndControl answers availableCmd and totalLoadCmd in param1 (QuickTime 6 refused a sound track with -201 when the CPU
	 *  load read from param1 was 75% or more). */
	static void sndControl(PpcCarbonHarness h) throws Exception {
		int cmd=h.alloc(8);
		h.memory.writeWord(cmd,24);h.memory.writeWord(cmd+2,0x7777);
		h.eq("availableCmd",0,(short)h.call("SndControl",5,cmd));h.eq("sampled synthesizer available (param1)",1,h.readWord(cmd+2));
		h.memory.writeWord(cmd,26);h.memory.writeWord(cmd+2,0x7777);
		h.eq("totalLoadCmd",0,(short)h.call("SndControl",5,cmd));h.check("a low load in param1",h.readWord(cmd+2)<75);
	}

	/**
	 * QuickTime 5/6's QTNewGWorldFromPtr (Sorenson's intermediate 'syv9' buffers): NewGWorld, then - with pmVersion 1 - RecoverHandle
	 * of baseAddr, DisposeHandle of it, its own buffer in baseAddr and pmVersion 0. The world draws in that buffer from then on and
	 * DisposeGWorld leaves it alone (pmVersion 0 used to make QuickTime answer paramErr, the movie "low on memory").
	 */
	static void gWorldPixelsReplaced(PpcCarbonHarness h) throws Exception {
		int rect=h.alloc(8);h.call("SetRect",rect,0,0,16,8);
		int out=h.alloc(4);
		h.eq("NewGWorld",0,(short)h.call("NewGWorld",out,32,rect,0,0,0));int gw=h.readLong(out);
		int pm=h.call("GetGWorldPixMap",gw),map=h.readLong(pm);
		h.eq("pmVersion 1: baseAddr points into the pixels' Handle",1,h.readWord(map+14));
		int own=h.readLong(map),handle=h.call("RecoverHandle",own);
		h.check("RecoverHandle answers a Handle",handle!=0);
		h.call("DisposeHandle",handle);
		int buffer=h.call("NewPtrClear",16*4*8);
		h.memory.writeLong(map,buffer);h.memory.writeWord(map+14,0);h.memory.writeWord(map+4,0x8000|64);
		h.call("LockPixels",pm);
		h.eq("the world's pixels are the owner's buffer",buffer,h.call("GetPixBaseAddr",pm));
		h.call("DisposeGWorld",gw);
		h.check("the owner's buffer outlives the world",h.memory.isAllocated(buffer));
	}

	// ------------------------------------------------------------------ the component

	static void put(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
	static void put2(byte[] b,int o,int v){b[o]=(byte)(v>>>8);b[o+1]=(byte)v;}

	/** ExtComponentResource 'test'/'ppcc'/'hzhz' with componentHasMultiplePlatforms and one PowerPC entry: 'tppc' 128. */
	static byte[] thng(){
		byte[] b=new byte[58+12];
		put(b,0,fourcc("test"));put(b,4,fourcc("ppcc"));put(b,8,fourcc("hzhz"));
		put(b,44,0x00010000);put(b,48,Components68k.REG_HAS_MULTIPLE_PLATFORMS);put(b,54,1);
		put(b,58,0);put(b,62,fourcc("tppc"));put2(b,66,THNG_ID);put2(b,68,Components68k.PLATFORM_POWERPC);
		return b;
	}
	/** One map entry: public ('cpix', 1) is the file's 'cpix' 128. */
	static byte[] thnr(){byte[] b=new byte[16];put(b,0,fourcc("cpix"));put2(b,4,1);put(b,8,fourcc("cpix"));put2(b,12,THNG_ID);return b;}

	/**
	 * A PEF whose main symbol is a routine descriptor (uppComponentRoutineProcInfo, PowerPC) for code that answers 0 to the
	 * negative (standard) selectors and what + storage to the others. Data: TVector at 0, the descriptor at 8.
	 */
	static byte[] componentPef(){
		int[] code={0xa8a30002,       // lha r5,2(r3)
			0x2c050000,0x4180000c,    // cmpwi r5,0; blt +12
			0x7c652214,0x4e800020,    // add r3,r5,r4; blr
			0x38600000,0x4e800020};   // li r3,0; blr
		byte[] codeSection=new byte[code.length*4];for(int i=0;i<code.length;i++)put(codeSection,4*i,code[i]);
		byte[] data=new byte[8+32];
		int rd=8;put2(data,rd,PpcRuntime.MIXED_MODE_MAGIC);data[rd+2]=7;          // routine descriptor version 7, one routine
		int r=rd+PpcRuntime.RD_HEADER;put(data,r,Components68k.COMPONENT_ROUTINE_PROC_INFO);data[r+5]=PpcRuntime.ISA_PPC;
		short[] relocs={(short)(0x4000|(3<<9)|0),(short)(5<<6|1)}; // RelocTVector8 (TVector at 0); RelocBySectDWithSkip 5,1 (the record's proc = data + 0)
		int relocInstrOffset=56+12,stringsOffset=relocInstrOffset+relocs.length*2,hashOffset=(stringsOffset+3)&~3;
		ByteArrayOutputStream loader=new ByteArrayOutputStream();
		byte[] lh=new byte[56];put(lh,0,1);put(lh,4,rd);put(lh,8,-1);put(lh,16,-1);
		put(lh,32,1);put(lh,36,relocInstrOffset);put(lh,40,stringsOffset);put(lh,44,hashOffset);
		loader.write(lh,0,56);
		byte[] rh=new byte[12];rh[1]=1;put(rh,4,relocs.length);loader.write(rh,0,12);
		for(short x:relocs){loader.write(x>>>8);loader.write(x);}
		while(loader.size()<hashOffset)loader.write(0);
		loader.write(new byte[4],0,4);
		byte[] loaderSection=loader.toByteArray();
		int headers=40+3*28,codeOff=headers,dataOff=(codeOff+codeSection.length+15)&~15,loaderOff=(dataOff+data.length+15)&~15;
		byte[] f=new byte[loaderOff+loaderSection.length];
		put(f,0,0x4a6f7921);put(f,4,0x70656666);put(f,8,0x70777063);put(f,12,1);f[33]=3;f[35]=2;
		int h=40;put(f,h,-1);put(f,h+8,codeSection.length);put(f,h+12,codeSection.length);put(f,h+16,codeSection.length);put(f,h+20,codeOff);f[h+24]=Pef.KIND_CODE;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+8,data.length);put(f,h+12,data.length);put(f,h+16,data.length);put(f,h+20,dataOff);f[h+24]=Pef.KIND_UNPACKED_DATA;f[h+26]=4;
		h+=28;put(f,h,-1);put(f,h+16,loaderSection.length);put(f,h+20,loaderOff);f[h+24]=Pef.KIND_LOADER;
		System.arraycopy(codeSection,0,f,codeOff,codeSection.length);System.arraycopy(data,0,f,dataOff,data.length);System.arraycopy(loaderSection,0,f,loaderOff,loaderSection.length);
		return f;
	}
}
