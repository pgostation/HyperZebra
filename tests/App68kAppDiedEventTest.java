import java.io.File;

/**
 * The Application Died event: a program whose SIZE has acceptAppDiedEvents launches another with launchContinue; when that one
 * quits, an 'aevt'/'obit' high-level event arrives. PageMaker 6's installer launches its registration program and waits for it.
 */
public class App68kAppDiedEventTest {
	static byte[] launcherCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// MultiFinder LaunchStruct at -240(A5): pfName, param 0, 'LC', extBlockLen 6, fFlags 0, launchFlags $C0000000 (keep running)
		a.w(0x41ed,0xff10);a.leaPc("name",1);a.w(0x2089,0x4268,0x0004,0x317c,0x4c43,0x0006,0x217c,0x0000,0x0006,0x0008,0x4268,0x000c,0x217c,0xc000,0x0000,0x000e);
		a.w(0xa9f2);                            // _Launch
		a.label("loop");
		a.w(0x4267,0x3f3c,0xffff,0x486d,0xff38,0x2f3c,0x0000,0x0001,0x42a7,0xa860,0x4a1f); // WaitNextEvent(everyEvent, -200(A5), 1, nil)
		a.w(0x0c6d,0x0017,0xff38);a.branch(0x66,"loop"); // until kHighLevelEvent ...
		a.w(0x0cad,0x6f62,0x6974,0xff42);a.branch(0x66,"loop"); // ... with event ID 'obit' (the first one is 'oapp')
		a.w(0x2b6d,0xff3a,0xff2e,0x2b6d,0xff42,0xff2a); // message -> -210(A5), where (event ID) -> -214(A5)
		a.w(0xa9f4);
		a.label("name");a.pstr("DiedChild");
		return a.assemble();
	}
	static byte[] childCode(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0xa9f4);
		return a.assemble();
	}
	static File app(File dir,String name,byte[] code,int sizeFlags) throws Exception {
		File f=new File(dir,name);ResourceFile68k rf=new ResourceFile68k(f);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{(byte)(sizeFlags>>8),(byte)sizeFlags,0,4,0,0,0,4,0,0}));
		rf.write();
		byte[] info=new byte[16];System.arraycopy("APPLHZad".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,info,0,8);FinderInfo68k.write(f,info);
		return f;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		app(dir,"DiedChild",childCode(),0x5880);
		File launcher=app(dir,"DiedLauncher",launcherCode(),0x59c0); // acceptAppDiedEvents ($0100) + isHighLevelEventAware ($0040)
		MacApp68k p=MacApp68k.launch(launcher,null);
		p.thread.join(20000);
		if(!p.finished)throw new AssertionError("the launcher never got the Application Died event");
		int a5=p.toolbox.memory.readLong(0x904);
		int message=p.toolbox.memory.readLong(a5-210),id=p.toolbox.memory.readLong(a5-214);
		if(message!=0x61657674||id!=0x6f626974)throw new AssertionError(String.format("high-level event %08X/%08X, not aevt/obit",message,id));
		System.out.println("68K Application Died event test passed.");
		System.exit(0);
	}
}
