import java.io.File;

/**
 * Thread Manager: the program makes a cooperative thread and both threads take turns with YieldToAnyThread, counting in
 * a shared global; the thread's Pascal result reaches the location NewThread was given when its entry returns, and
 * GetCurrentThread inside the thread answers the ID NewThread made. Run with a display.
 */
public class App68kThreadTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);
		a.w(0x42ad,0xfe70,0x42ad,0xfe68,0x42ad,0xfe58);
		// NewThread(kCooperativeThread, thread, $1234, 0, 0, VAR result(-408), VAR id(-412))
		a.w(0x4267,0x2f3c,0x0000,0x0001);a.peaPc("thread");a.w(0x2f3c,0x0000,0x1234,0x42a7,0x42a7,0x486d,0xfe68,0x486d,0xfe64,0x303c,0x0e03,0xabf2);
		a.w(0x3b5f,0xfe60);                                   // OSErr -> -416
		a.label("loop");
		a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f);       // YieldToAnyThread
		a.w(0x52ad,0xfe54);                                   // main's turns counted at -428
		a.w(0x0cad,0x0000,0x0005,0xfe70);a.branch(0x6d,"loop"); // until the shared counter reaches 5
		a.w(0x0cad,0x0000,0x5678,0xfe68);a.branch(0x66,"loop"); // and the thread's result arrived
		a.w(0x3b7c,0x1234,0xfe5c);                            // done marker -420
		a.w(0xa9f4);
		a.label("thread");                                     // pascal void* thread(void* param)
		a.w(0x4e56,0x0000,0x222e,0x0008,0x2b41,0xfe6c);       // LINK; param -> -404
		a.w(0x4267,0x486d,0xfe58,0x303c,0x0206,0xabf2,0x4a5f); // GetCurrentThread(VAR -424)
		a.label("tloop");
		a.w(0x52ad,0xfe70);                                   // shared counter++
		a.w(0x4267,0x42a7,0x303c,0x0205,0xabf2,0x4a5f);       // YieldToAnyThread
		a.w(0x0cad,0x0000,0x0005,0xfe70);a.branch(0x6d,"tloop");
		a.w(0x2d7c,0x0000,0x5678,0x000c);                     // result = $5678
		a.w(0x4e5e,0x205f,0x588f,0x4ed0);                     // UNLK; return popping the parameter
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"ThreadApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int marker=process.memory.readWord(process.a5-420),err=(short)process.memory.readWord(process.a5-416),counter=process.memory.readLong(process.a5-400),param=process.memory.readLong(process.a5-404),result=process.memory.readLong(process.a5-408),id=process.memory.readLong(process.a5-412),seen=process.memory.readLong(process.a5-424),mainTurns=process.memory.readLong(process.a5-428);
		System.out.println("marker=$"+Integer.toHexString(marker)+" NewThread="+err+" counter="+counter+" param=$"+Integer.toHexString(param)+" result=$"+Integer.toHexString(result)+" id="+id+" seen="+seen+" main turns="+mainTurns);
		if(marker!=0x1234)throw new AssertionError("the program did not reach its end (marker $"+Integer.toHexString(marker)+"): "+process.exitMessage);
		if(err!=0)throw new AssertionError("NewThread failed: "+err);
		if(param!=0x1234)throw new AssertionError("the thread did not get its parameter");
		if(counter!=5)throw new AssertionError("the thread counted "+counter);
		if(mainTurns<5)throw new AssertionError("the main thread did not get its turns between the thread's: "+mainTurns);
		if(result!=0x5678)throw new AssertionError("the thread's result did not reach NewThread's result location");
		if(id<3||seen!=id)throw new AssertionError("GetCurrentThread in the thread answered "+seen+", NewThread made "+id);
		System.out.println("68K Thread Manager test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
