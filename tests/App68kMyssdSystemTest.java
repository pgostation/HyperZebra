import java.io.File;
import java.util.concurrent.CountDownLatch;
import java.util.concurrent.TimeUnit;

/**
 * Files, devices and system services Apple's HyperCard toolkits rely on (the XCMDs_myssd round), in one synthetic 68K program:
 * the unit table's ROM drivers with their names (CD Audio Toolkit's CDOpen compares dCtlDriver+18 with ".AppleCD"), the disk
 * driver's controlErr for the AppleCD audio csCodes and badUnitErr for refNum 0, UniqueID drawing random IDs from the third
 * call (Caliban's MakeTextRes wants one above 8191), PBDTGetAPPL with ioIndex 0 finding an application beside the program,
 * a resource fork opened with fsCurPerm and only read keeping its host modification date (Prototyping Toolkit's FileCopy,
 * HyperBBS's macBinify), IntlTokenize as Apple's Serial Tool parses its configuration string, the machine-name list
 * STR# -16395 for Gestalt 'mach', and the Slot Manager's video sResource SetColorState asks for 256 colours with.
 */
public class App68kMyssdSystemTest {
	static final class Vm {
		final MacApp68k p;Vm(MacApp68k p){this.p=p;}
		M68kMemory m(){return p.memory;}
		void run(final Step r,int seconds) throws Exception {
			final CountDownLatch done=new CountDownLatch(1);final Throwable[] failure=new Throwable[1];
			p.toolbox.later(new Runnable(){public void run(){try{r.run(Vm.this);}catch(Throwable t){failure[0]=t;}finally{done.countDown();}}});
			if(!done.await(seconds,TimeUnit.SECONDS))throw new AssertionError("timeout");
			if(failure[0]!=null)throw new AssertionError(failure[0].toString(),failure[0]);
		}
		/** An OS trap with A0 = pb (register-based): the result word. */
		int os(int trap,int pb) throws Exception {p.cpu.a[0]=pb;if(!p.toolbox.handle(p.cpu,trap,0))throw new AssertionError("trap "+Integer.toHexString(trap)+" not handled");return (short)p.cpu.d[0];}
		int pb() throws Exception {int pb=m().allocate(128,4);m().fill(pb,128,0);return pb;}
		int pstr(String s) throws Exception {byte[] b=s.getBytes("ISO-8859-1");int q=m().allocate(b.length+2,2);m().writeByte(q,b.length);m().load(q+1,b);return q;}
		void push(int value,int size) throws Exception {p.cpu.a[7]-=size;if(size==2)m().writeWord(p.cpu.a[7],value);else m().writeLong(p.cpu.a[7],value);}
		int popLong() throws Exception {int v=m().readLong(p.cpu.a[7]);p.cpu.a[7]+=4;return v;}
		int popWord() throws Exception {int v=(short)m().readWord(p.cpu.a[7]);p.cpu.a[7]+=2;return v;}
		void toolbox(int trap) throws Exception {if(!p.api.handle(p.cpu,trap,0))throw new AssertionError("trap "+Integer.toHexString(trap)+" not handled");}
		String pascal(int at) throws Exception {return new String(m().readBytes(at+1,m().readByte(at)),"ISO-8859-1");}
	}
	interface Step {void run(Vm vm) throws Exception;}
	/** -Dmyssd.only=unit,fork,... runs only those parts (to see each fail against older classes). */
	static boolean on(String part){String only=System.getProperty("myssd.only");return only==null||java.util.Arrays.asList(only.split(",")).contains(part);}

	static final int OPEN_RF=0xa00a,READ=0xa002,WRITE=0xa003,CLOSE=0xa001,CONTROL=0xa004,STATUS=0xa005,HFS_DISPATCH=0xa260,SLOT_MANAGER=0xa06e,DRVR_INSTALL=0xa03d;

	public static void main(String[] args){
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // a failure must end the run: the program's VM keeps the JVM alive
		System.exit(0);
	}
	static void run() throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-myssd-"+System.nanoTime());dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"SystemProbe"));
		// beside the program: an application with its own creator, and a file with a resource fork that is only read
		File helper=new File(dir,"Helper App");
		ResourceFile68k hf=new ResourceFile68k(helper);hf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("vers"),1,null,0,new byte[]{1,0,(byte)0x80,0,0,0,1,'1',1,'1'}));hf.write();
		byte[] info=new byte[16];System.arraycopy("APPLHzQx".getBytes("ISO-8859-1"),0,info,0,8);FinderInfo68k.write(helper,info);
		final File forked=new File(dir,"Forked");
		ResourceFile68k ff=new ResourceFile68k(forked);ff.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("TEXT"),128,"Sample",0,"Sample text".getBytes("ISO-8859-1")));ff.write();
		final long old=System.currentTimeMillis()/1000*1000-86400_000L*30;if(!forked.setLastModified(old))throw new AssertionError("setLastModified");

		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not start: "+p.exitMessage);
		final Vm vm=new Vm(p);

		// --- the unit table: ROM drivers with DCEs whose dCtlDriver names them (GetDCtlEntry glue reads UTableBase itself)
		if(on("unit"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int table=m.readLong(0x11c);if(table==0)throw new AssertionError("UTableBase");
			Object[] units={-4,".Sound",-5,".Sony",-10,".MPP",-11,".ATP",-33,".Display_Video_HyperZebra",-38,".AppleCD",-39,".HyperZebra_Disk"};
			for(int i=0;i<units.length;i+=2){int ref=(Integer)units[i];int handle=m.readLong(table+(~ref)*4);if(handle==0)throw new AssertionError("unit "+ref+" empty");
				int dce=m.readLong(handle),driver=m.readLong(dce),flags=m.readWord(dce+4);
				if((flags&0x40)!=0)throw new AssertionError("unit "+ref+" dRAMBased");if((flags&0x20)==0)throw new AssertionError("unit "+ref+" not dOpened");
				if((short)m.readWord(dce+24)!=ref)throw new AssertionError("unit "+ref+" dCtlRefNum "+(short)m.readWord(dce+24));
				String name=vm.pascal(driver+18);if(!name.equals(units[i+1]))throw new AssertionError("unit "+ref+" named "+name);}
			// the serial drivers are closed until opened (FirstClass's "the port is in use by another application" asks dOpened of .AIn)
			Object[] serial={-6,".AIn",-7,".AOut",-8,".BIn",-9,".BOut"};
			for(int i=0;i<serial.length;i+=2){int ref=(Integer)serial[i];int dce=m.readLong(m.readLong(table+(~ref)*4));
				if(m.readWord(dce+4)==0||(m.readWord(dce+4)&0x20)!=0)throw new AssertionError("serial unit "+ref+" flags "+Integer.toHexString(m.readWord(dce+4)));
				int pb=vm.pb();m.writeLong(pb+18,vm.pstr((String)serial[i+1]));
				if(vm.os(0xa000,pb)!=0||(short)m.readWord(pb+24)!=ref)throw new AssertionError("OpenDriver "+serial[i+1]);
				if((m.readWord(dce+4)&0x20)==0)throw new AssertionError("serial unit "+ref+" not dOpened once opened");
				int pc=vm.pb();m.writeWord(pc+24,ref);if(vm.os(0xa001,pc)!=0)throw new AssertionError("Close "+serial[i+1]);
				if((m.readWord(dce+4)&0x20)!=0)throw new AssertionError("serial unit "+ref+" still dOpened after Close");}
			// a ROM unit is taken (dInstErr); a free one above takes a program's driver
			int driver=m.allocate(64,2);m.fill(driver,64,0);m.writeWord(driver,0x4f00);m.writeByte(driver+18,4);m.load(driver+19,".Zzz".getBytes("ISO-8859-1"));
			vm.p.cpu.a[0]=driver;vm.p.cpu.d[0]=-5;vm.toolbox(DRVR_INSTALL);if((short)vm.p.cpu.d[0]!=-26)throw new AssertionError("DrvrInstall on .Sony's unit "+(short)vm.p.cpu.d[0]);
			vm.p.cpu.a[0]=driver;vm.p.cpu.d[0]=-49;vm.toolbox(DRVR_INSTALL);if((short)vm.p.cpu.d[0]!=0)throw new AssertionError("DrvrInstall at unit 48 "+(short)vm.p.cpu.d[0]);
			vm.p.cpu.d[0]=-49;vm.toolbox(0xa03e);
		}},10);
		System.out.println("unit table: ROM drivers named");

		// --- the disk driver: the AppleCD audio csCodes are controlErr on a hard disk; refNum 0 and up are badUnitErr, unknown negative rfNumErr
		if(on("disk"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();
			for(int cs:new int[]{100,101,104,107}){m.writeWord(pb+24,-39);m.writeWord(pb+26,cs);int r=vm.os(CONTROL,pb);if(r!=-17)throw new AssertionError("disk Control "+cs+" -> "+r);}
			m.writeWord(pb+24,0);m.writeWord(pb+26,107);int r=vm.os(CONTROL,pb);if(r!=-21)throw new AssertionError("Control on refNum 0 -> "+r);
			m.writeWord(pb+24,3);m.writeWord(pb+26,8);r=vm.os(STATUS,pb);if(r!=-21)throw new AssertionError("Status on refNum 3 -> "+r);
			m.writeWord(pb+24,-60);m.writeWord(pb+26,8);r=vm.os(STATUS,pb);if(r!=-51)throw new AssertionError("Status on refNum -60 -> "+r);
		}},10);
		System.out.println("disk driver: controlErr / badUnitErr / rfNumErr");

		// --- UniqueID: the lowest free ID, the next one, then random IDs (500 calls reach one above 8191, none taken)
		if(on("unique"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			int type=ResourceFile68k.fourcc("TEXT");
			vm.push(0,2);vm.push(type,4);vm.toolbox(0xa9c1);int first=vm.popWord();
			vm.push(0,2);vm.push(type,4);vm.toolbox(0xa9c1);int second=vm.popWord();
			if(first<128||second<=first)throw new AssertionError("UniqueID "+first+", "+second);
			boolean high=false;
			for(int i=0;i<500&&!high;i++){vm.push(0,2);vm.push(type,4);vm.toolbox(0xa9c1);int id=vm.popWord();if(id<128)throw new AssertionError("UniqueID "+id);if(id>8191)high=true;}
			if(!high)throw new AssertionError("500 UniqueIDs never above 8191");
		}},20);
		System.out.println("UniqueID: random from the third call");

		// --- PBDTGetAPPL with ioIndex 0 (the newest): the application beside the program
		if(on("dtappl"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();vm.p.cpu.d[0]=0x20;int r=vm.os(HFS_DISPATCH,pb);if(r!=0)throw new AssertionError("PBDTGetPath "+r);
			int dt=m.readWord(pb+24);int name=m.allocate(64,2);
			for(int index:new int[]{0,1}){pb=vm.pb();m.writeWord(pb+24,dt);m.writeWord(pb+26,index);m.writeLong(pb+52,0x487a5178);m.writeLong(pb+18,name);vm.p.cpu.d[0]=0x27;
				long start=System.nanoTime();r=vm.os(HFS_DISPATCH,pb);long ms=(System.nanoTime()-start)/1_000_000;
				if(r!=0||!vm.pascal(name).equals("Helper App"))throw new AssertionError("PBDTGetAPPL #"+index+" -> "+r+" "+vm.pascal(name)+" ("+ms+" ms)");}
		}},20);
		System.out.println("PBDTGetAPPL: the program's own folder");

		// --- a resource fork opened with fsCurPerm and only read stays as it was (bytes and host date); one written is saved
		if(on("fork"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int pb=vm.pb();m.writeLong(pb+18,vm.pstr("Forked"));m.writeByte(pb+27,0);
			int r=vm.os(OPEN_RF,pb);if(r!=0)throw new AssertionError("OpenRF "+r);int ref=m.readWord(pb+24);
			int buffer=m.allocate(256,2);int rpb=vm.pb();m.writeWord(rpb+24,ref);m.writeLong(rpb+32,buffer);m.writeLong(rpb+36,64);m.writeWord(rpb+44,1);m.writeLong(rpb+46,0);
			r=vm.os(READ,rpb);if(r!=0||m.readLong(rpb+40)!=64)throw new AssertionError("Read "+r+" "+m.readLong(rpb+40));
			int cpb=vm.pb();m.writeWord(cpb+24,ref);r=vm.os(CLOSE,cpb);if(r!=0)throw new AssertionError("Close "+r);
		}},10);
		if(on("fork")&&forked.lastModified()!=old)throw new AssertionError("a fork that was only read was rewritten: date "+forked.lastModified()+" (was "+old+")");
		if(on("fork"))vm.run(new Step(){public void run(Vm vm) throws Exception { // written through fsRdWrPerm: saved on Close
			M68kMemory m=vm.m();int pb=vm.pb();m.writeLong(pb+18,vm.pstr("Forked"));m.writeByte(pb+27,3);
			int r=vm.os(OPEN_RF,pb);if(r!=0)throw new AssertionError("OpenRF rdWr "+r);int ref=m.readWord(pb+24);
			int data=m.allocate(8,2);m.load(data,"ZEBR".getBytes("ISO-8859-1"));int wpb=vm.pb();m.writeWord(wpb+24,ref);m.writeLong(wpb+32,data);m.writeLong(wpb+36,4);m.writeWord(wpb+44,2);m.writeLong(wpb+46,0);
			r=vm.os(WRITE,wpb);if(r!=0)throw new AssertionError("Write "+r);
			int cpb=vm.pb();m.writeWord(cpb+24,ref);r=vm.os(CLOSE,cpb);if(r!=0)throw new AssertionError("Close "+r);
		}},10);
		if(on("fork")&&forked.lastModified()==old)throw new AssertionError("a fork written through the File Manager was not saved");
		System.out.println("resource fork: read-only use leaves the file alone, a write is saved");

		// --- IntlTokenize as Serial Tool calls it: doString, doAlphanumeric, '"' delimits literals, '\' escapes, '.' decimal point
		if(on("tokenize"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();
			String text="Baud 2400 Port \"Modem Port\" Rate 134.5 XON/XOFF a<=b\r";
			int block=tokenBlock(vm,text,64,1024);
			int status=tokenize(vm,block);if(status!=0)throw new AssertionError("IntlTokenize "+status);
			String got=tokens(vm,block);
			String want="4:Baud 1:  5:2400 1:  4:Port 1:  2:\" 9:Modem Port 3:\" 1:  4:Rate 1:  12:134.5 1:  4:XON 29:/ 4:XOFF 1:  4:a 34:<= 4:b 6:\r";
			if(!got.equals(want))throw new AssertionError("tokens\n "+got+"\nwanted\n "+want);
			// positions point into the source; strings are Pascal strings, NUL-terminated, even-aligned
			int list=m.readLong(block+8),source=m.readLong(block);
			if(m.readLong(list+14*2+2)!=source+5||m.readLong(list+14*2+6)!=4)throw new AssertionError("position/length of 2400");
			int s=m.readLong(list+14*2+10);if((s&1)!=0||m.readByte(s+5)!=0)throw new AssertionError("string of 2400 not even-aligned/NUL-terminated");
			// an escape inside a literal, digits in identifiers, two-character operators
			block=tokenBlock(vm,"x1:=\"a\\\"b\"<>2",64,1024);status=tokenize(vm,block);
			if(status!=0||!tokens(vm,block).equals("4:x1 39::= 2:\" 9:a 10:\\\" 9:b 3:\" 41:<> 5:2"))throw new AssertionError("escape/operators "+status+" "+tokens(vm,block));
			// too many tokens, too little string space, a literal left open
			block=tokenBlock(vm,"a b c d e",3,1024);if(tokenize(vm,block)!=1||m.readLong(block+16)!=3)throw new AssertionError("tokenOverflow");
			block=tokenBlock(vm,"abcdefgh ijklmnop",64,12);if(tokenize(vm,block)!=2)throw new AssertionError("stringOverflow");
			block=tokenBlock(vm,"Port \"Modem",64,1024);if(tokenize(vm,block)!=4)throw new AssertionError("badEnding");
		}},10);
		System.out.println("IntlTokenize: Serial Tool's configuration string");

		// --- STR# -16395: the model name for Gestalt 'mach'
		if(on("machine"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();vm.p.cpu.d[0]=0x6d616368;vm.toolbox(0xa1ad);int mach=vm.p.cpu.a[0];if(vm.p.cpu.d[0]!=0)throw new AssertionError("Gestalt mach");
			vm.push(0,4);vm.push(ResourceFile68k.fourcc("STR#"),4);vm.push(-16395,2);vm.toolbox(0xa9a0);int h=vm.popLong();if(h==0)throw new AssertionError("no STR# -16395");
			int q=m.readLong(h);int count=m.readWord(q);if(count<mach)throw new AssertionError("STR# -16395 has "+count+" names, mach "+mach);
			q+=2;for(int i=1;i<mach;i++)q+=1+m.readByte(q);String name=vm.pascal(q);
			if(!name.equals(mach==26?"Macintosh Quadra 950":mach==108?"Power Macintosh 7200":name)||name.isEmpty())throw new AssertionError("machine "+mach+" named \""+name+"\"");
			System.out.println("Gestalt mach "+mach+" = "+name);
		}},10);

		// --- the Slot Manager: the on-board video's sResource and its depth modes; InitGDevice with mode $83 gives 256 colours
		if(on("slot"))vm.run(new Step(){public void run(Vm vm) throws Exception {
			M68kMemory m=vm.m();int sp=m.allocate(56,2);m.fill(sp,56,0);
			m.writeWord(sp+40,3);m.writeWord(sp+42,1);m.writeWord(sp+44,1);m.writeByte(sp+48,1); // catDisplay, typeVideo, drSwApple, ignore drvrHW
			vm.p.cpu.d[0]=0x15;int r=vm.os(SLOT_MANAGER,sp);
			if(r!=0||m.readByte(sp+49)!=0||m.readByte(sp+50)!=0x80||(short)m.readWord(sp+38)!=-33)throw new AssertionError("SNextTypeSRsrc "+r+" slot "+m.readByte(sp+49)+" id "+m.readByte(sp+50));
			int list=m.readLong(sp+4);
			vm.p.cpu.d[0]=0x15;r=vm.os(SLOT_MANAGER,sp);if(r!=-344)throw new AssertionError("a second video sResource "+r);
			m.writeByte(sp+50,2);m.writeLong(sp+4,list);vm.p.cpu.d[0]=0x03;r=vm.os(SLOT_MANAGER,sp); // SGetCString sRsrcName
			int name=m.readLong(sp);if(r!=0||name==0)throw new AssertionError("SGetCString "+r);
			m.writeByte(sp+50,0x83);m.writeLong(sp+4,list);vm.p.cpu.d[0]=0x06;r=vm.os(SLOT_MANAGER,sp);if(r!=0)throw new AssertionError("SFindStruct $83 "+r);
			int mode=m.readLong(sp+4);m.writeByte(sp+50,1);vm.p.cpu.d[0]=0x05;r=vm.os(SLOT_MANAGER,sp); // SGetBlock mVidParams
			int vp=m.readLong(sp);if(r!=0||m.readWord(vp+32)!=8)throw new AssertionError("mVidParams of $83: "+r+" pixelSize "+(r==0?m.readWord(vp+32):-1));
			m.writeByte(sp+50,0x86);m.writeLong(sp+4,list);vm.p.cpu.d[0]=0x06;r=vm.os(SLOT_MANAGER,sp);if(r!=-330)throw new AssertionError("SFindStruct $86 "+r);
			m.writeByte(sp+49,9);vm.p.cpu.d[0]=0x18;r=vm.os(SLOT_MANAGER,sp);if(r!=-300)throw new AssertionError("SCkCardStat slot 9 "+r);
			// InitGDevice(-33, $83, MainDevice): the screen goes to 8 bits
			int device=m.readLong(0x8a4);vm.push(-33,2);vm.push(0x83,4);vm.push(device,4);vm.toolbox(0xaa2e);
			int pm=m.readLong(m.readLong(device)+22);int depth=m.readWord(m.readLong(pm)+32);if(depth!=8)throw new AssertionError("depth after InitGDevice $83: "+depth);
			vm.push(-33,2);vm.push(0x85,4);vm.push(device,4);vm.toolbox(0xaa2e);
		}},10);
		System.out.println("Slot Manager: video sResource, mode $83 = 8 bits");
		System.out.println("App68kMyssdSystemTest passed");
	}

	/** A TokenBlock as Serial Tool's cscr builds it (lists of {@code tokens} records and {@code strings} bytes). */
	static int tokenBlock(Vm vm,String text,int tokens,int strings) throws Exception {
		M68kMemory m=vm.m();byte[] b=text.getBytes("ISO-8859-1");int source=m.allocate(b.length+1,2);m.load(source,b);
		int block=m.allocate(100,2);m.fill(block,100,0);
		m.writeLong(block,source);m.writeLong(block+4,b.length);m.writeLong(block+8,m.allocate(tokens*14,2));m.writeLong(block+12,tokens);
		m.writeLong(block+20,m.allocate(strings,2));m.writeLong(block+24,strings);m.writeByte(block+32,1);m.writeByte(block+34,1);
		m.writeWord(block+36,51);m.writeWord(block+38,-2);m.writeWord(block+40,51);m.writeWord(block+42,-2);
		for(int i=0;i<8;i++)m.writeWord(block+44+i*2,-2);
		m.writeWord(block+60,30);m.writeWord(block+62,46);
		return block;
	}
	/** IntlTokenize through _ScriptUtil: clr.b result word, the block, selector $8204FFFA. */
	static int tokenize(Vm vm,int block) throws Exception {
		vm.push(0,2);vm.push(block,4);vm.push(0x8204fffa,4);vm.toolbox(0xa8b5);
		int r=vm.m().readByte(vm.p.cpu.a[7]);vm.p.cpu.a[7]+=2;return r;
	}
	/** "type:string" of each token (the copy at stringPosition). */
	static String tokens(Vm vm,int block) throws Exception {
		M68kMemory m=vm.m();StringBuilder out=new StringBuilder();int list=m.readLong(block+8),count=m.readLong(block+16);
		for(int i=0;i<count;i++){int t=list+i*14;if(out.length()>0)out.append(' ');out.append((short)m.readWord(t)).append(':').append(vm.pascal(m.readLong(t+10)));}
		return out.toString();
	}
}
