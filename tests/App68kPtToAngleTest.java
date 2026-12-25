import java.io.File;

/**
 * PtToAngle(r: Rect; pt: Point; VAR angle: INTEGER) as AQUAZONE 1.5 calls it to turn its fish towards their targets: the Point is
 * passed by value (it was read as a pointer, the angle came from whatever memory that "address" held and the fish stayed in a
 * corner), the angle is clockwise from 12 o'clock and scaled to the rect's proportions (a corner of any rect is at 45 degrees).
 */
public class App68kPtToAngleTest {
	static final int RECT=-0x110,ANGLES=-0x120,DONE=-0x142;
	static int d(int offset){return offset&0xffff;}
	static final int[][] POINTS={{0,200},{50,200},{100,100},{0,150},{50,0},{50,100}}; // v,h in the rect (0,0,100,200)
	static final int[] EXPECTED={45,90,180,27,270,0};

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                          // PEA -4(A5); _InitGraf
		a.w(0x41ed,d(RECT),0x4250,0x4268,0x0002,0x317c,100,0x0004,0x317c,200,0x0006); // rect (0,0,100,200): wider than tall
		for(int i=0;i<POINTS.length;i++)
			a.w(0x486d,d(RECT),0x2f3c,POINTS[i][0],POINTS[i][1],0x486d,d(ANGLES+2*i),0xa8c3); // PtToAngle(&rect, pt by value, &angle)
		a.w(0x3b7c,0x1234,d(DONE),0xa9f4);                                  // MOVE.W #$1234,DONE(A5); ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"PtToAngleTest");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0x02,(byte)0x80,0,0,0x02,0,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(30000);
		M68kMemory m=process.memory;int a5=process.a5;
		if(m.readWord(a5+DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
		for(int i=0;i<POINTS.length;i++){
			int angle=(short)m.readWord(a5+ANGLES+2*i);
			System.out.println("PtToAngle (0,0,100,200) v="+POINTS[i][0]+" h="+POINTS[i][1]+" -> "+angle);
			if(angle!=EXPECTED[i])throw new AssertionError("point v="+POINTS[i][0]+" h="+POINTS[i][1]+" should be at "+EXPECTED[i]+" degrees, not "+angle);
		}
		System.out.println("68K PtToAngle test passed.");
		System.exit(0);
	}
}
