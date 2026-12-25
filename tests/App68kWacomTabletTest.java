import java.io.File;

/**
 * The ".Wacom" tablet driver for programs in the VM (WacomTablet68k), as Fractal Design Painter 1.0/2.0 use it: Open
 * ".Wacom", Status csCode 20 returns a pointer to the tablet record, whose 'TBLT' at +36 says a tablet is there; then the
 * program reads the pen state (+52), pressure (+62 of 0..+42), time (+64), place (+68/+72, mapped from the tablet area
 * +84 onto the screen area +92) and tilt (+80/+82 when bit 1 of +41 is set) from it every tick. Painter 4.0 also reads the
 * device at +40 (bits $30 = the eraser end) when an osEvt $FA00000C says the pen came near or turned round. The host's pen
 * comes from TabletInput (fed here by hand).
 */
public class App68kWacomTabletTest {
	static final int OPEN=0xa000,STATUS=0xa005,CONTROL=0xa004;

	public static void main(String[] args){
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);} // a failure must end the run: the program's VM keeps the JVM alive
		System.exit(0);
	}
	/** The message of the osEvt waiting in the queue (EventAvail, osMask), or 0. */
	static int osEvent(App68kMyssdSystemTest.Vm v) throws Exception {
		int ev=v.m().allocate(16,2);v.m().fill(ev,16,0);
		v.push(0,2);v.push(0x8000,2);v.push(ev,4);v.toolbox(0xa971);
		boolean found=(v.popWord()&0xff00)!=0;
		return found&&v.m().readWord(ev)==15?v.m().readLong(ev+2):0;
	}
	/** Takes the waiting osEvts out of the queue (GetNextEvent, osMask). */
	static void flushOsEvents(App68kMyssdSystemTest.Vm v) throws Exception {
		int ev=v.m().allocate(16,2);
		for(int i=0;i<8;i++){v.m().fill(ev,16,0);v.push(0,2);v.push(0x8000,2);v.push(ev,4);v.toolbox(0xa970);if((v.popWord()&0xff00)==0)break;}
	}

	static void run() throws Exception {
		System.setProperty("hz.tablet","false"); // no native reader in the test: TabletInput is fed by hand
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-wacom-"+System.nanoTime());dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"TabletProbe"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.toolbox==null||p.toolbox.windows.order.isEmpty())throw new AssertionError("the application did not start: "+p.exitMessage);
		App68kMyssdSystemTest.Vm vm=new App68kMyssdSystemTest.Vm(p);

		// no tablet on the host: ".Wacom" is not installed (dInstErr), as on a Mac without the driver
		TabletInput.available=false;
		vm.run(v -> {
			int pb=v.pb();v.m().writeLong(pb+18,v.pstr(".Wacom"));
			int r=v.os(OPEN,pb);if(r!=-26)throw new AssertionError("Open .Wacom without a host tablet -> "+r);
		},10);
		System.out.println("no host tablet: .Wacom is not there");

		TabletInput.available=true;
		final int[] record={0};
		vm.run(v -> {
			M68kMemory m=v.m();
			int pb=v.pb();m.writeLong(pb+18,v.pstr(".Wacom"));
			int r=v.os(OPEN,pb);if(r!=0)throw new AssertionError("Open .Wacom -> "+r);
			int ref=(short)m.readWord(pb+24);if(ref>=0)throw new AssertionError("refNum "+ref);
			int sp=v.pb();m.writeWord(sp+24,ref);m.writeWord(sp+26,20);
			r=v.os(STATUS,sp);if(r!=0)throw new AssertionError("Status csCode 20 -> "+r);
			int rec=m.readLong(sp+28);if(rec==0)throw new AssertionError("no tablet record");
			if(m.readLong(rec+36)!=0x54424C54)throw new AssertionError("signature "+Integer.toHexString(m.readLong(rec+36)));
			if(m.readWord(rec+42)<64)throw new AssertionError("pressure range "+m.readWord(rec+42)); // Painter 1.0 indexes its table with 64 for the mouse
			if((m.readByte(rec+41)&0x22)!=0x02)throw new AssertionError("capabilities "+Integer.toHexString(m.readByte(rec+41))+": X/Y tilt");
			int tw=m.readWord(rec+88)-m.readWord(rec+84),sw=m.readWord(rec+96)-m.readWord(rec+92);
			int th=m.readWord(rec+90)-m.readWord(rec+86),sh=m.readWord(rec+98)-m.readWord(rec+94);
			if(tw<=0||th<=0||tw!=sw||th!=sh)throw new AssertionError("tablet area "+tw+"x"+th+" onto the screen "+sw+"x"+sh);
			// another csCode: statusErr / controlErr
			m.writeWord(sp+26,1);if(v.os(STATUS,sp)!=-18)throw new AssertionError("unknown Status csCode");
			m.writeWord(sp+26,1);if(v.os(CONTROL,sp)!=-17)throw new AssertionError("unknown Control csCode");
			record[0]=rec;
		},10);
		System.out.println("Status 20: the 'TBLT' record");

		// the pen touching at half pressure over the pointer's place, tilted right and away from the user
		// (set while the program stands still: it refreshes the record itself at every tick, and the osEvt it posts for a pen
		// that came near before the run below began would be taken by the program, or by flushOsEvents)
		vm.run(v -> {
			TabletInput.reset();TabletInput.available=true;
			TabletInput.record(0,0,0.5f,false,true,30f,-20f);TabletInput.penNear=true;
			M68kMemory m=v.m();int rec=record[0];
			m.writeLong(0x830,(123<<16)|45); // Mouse: v=123, h=45
			p.toolbox.wacom.refresh(777);
			if((m.readByte(rec+52)&0xc0)!=0x80)throw new AssertionError("pen state "+Integer.toHexString(m.readByte(rec+52)));
			int max=m.readWord(rec+42),pressure=m.readWord(rec+62);
			if(Math.abs(pressure-max/2)>1)throw new AssertionError("pressure "+pressure+" of "+max);
			if(m.readLong(rec+68)!=45||m.readLong(rec+72)!=123)throw new AssertionError("place "+m.readLong(rec+68)+","+m.readLong(rec+72));
			if(m.readLong(rec+64)!=777)throw new AssertionError("time "+m.readLong(rec+64));
			if((short)m.readWord(rec+80)!=30||(short)m.readWord(rec+82)!=-20)throw new AssertionError("tilt "+(short)m.readWord(rec+80)+","+(short)m.readWord(rec+82));
			if((m.readByte(rec+40)&0x30)!=0x10)throw new AssertionError("device "+Integer.toHexString(m.readByte(rec+40))+": the pen tip");
			if(osEvent(v)!=0xFA00000C)throw new AssertionError("no proximity osEvt when the pen came near");
		},10);
		System.out.println("pen down: state, pressure, place, time, tilt, pen tip + osEvt");

		// the pen turned round: the eraser end (device bits $30) and another osEvt
		vm.run(v -> {
			M68kMemory m=v.m();int rec=record[0];
			flushOsEvents(v);
			TabletInput.record(0,0,0.7f,true,true,0f,0f);TabletInput.penNearEraser=true;
			p.toolbox.wacom.refresh(780);
			if((m.readByte(rec+40)&0x30)!=0x30)throw new AssertionError("device "+Integer.toHexString(m.readByte(rec+40))+": the eraser");
			if(osEvent(v)!=0xFA00000C)throw new AssertionError("no osEvt when the pen turned round");
			flushOsEvents(v);
			p.toolbox.wacom.refresh(781);
			if(osEvent(v)!=0)throw new AssertionError("an osEvt although nothing changed");
		},10);
		TabletInput.penNearEraser=false;
		System.out.println("eraser end: device $30 + osEvt");

		// hovering: in proximity, no pressure
		TabletInput.record(0,0,0f,false,false,0f,0f);
		vm.run(v -> {
			p.toolbox.wacom.refresh(778);int rec=record[0];
			if((v.m().readByte(rec+52)&0xc0)!=0x80||v.m().readWord(rec+62)!=0)throw new AssertionError("hovering pen "+v.m().readByte(rec+52)+" "+v.m().readWord(rec+62));
		},10);
		// the mouse: out of proximity, the program uses the mouse
		TabletInput.penNear=false;
		vm.run(v -> {
			p.toolbox.wacom.refresh(779);int rec=record[0];
			if((v.m().readByte(rec+52)&0xc0)==0x80||v.m().readWord(rec+62)!=0)throw new AssertionError("mouse "+v.m().readByte(rec+52)+" "+v.m().readWord(rec+62));
			if(v.m().readByte(rec+40)!=0||v.m().readWord(rec+80)!=0)throw new AssertionError("mouse: device "+v.m().readByte(rec+40)+" tilt "+v.m().readWord(rec+80));
		},10);
		System.out.println("hover / mouse: no pressure");
	}
}
