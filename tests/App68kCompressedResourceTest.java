import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * A resource compressed for the program's own header-version-9 'dcmp' (Alliance Power Tools 2.7.1 keeps every CODE behind its
 * 'dcmp' 128): such a 'dcmp' opens with the table of three routine offsets the System's 'dcmp' 2 and 3 have, and the second
 * routine expands, as decompress(source, destination, header). Entered at its start it returned at once and every CODE was zeros.
 * This 'dcmp' also calls FlushCodeCache through its trap table entry ($6F4, jCacheFlush) with its loop count in D0, as Alliance's
 * self-decrypting one does: the routine keeps every register (D0 came back 0 and only one byte was decrypted).
 */
public class App68kCompressedResourceTest {
	static final int TEST=ResourceFile68k.fourcc("TEST"),DCMP=ResourceFile68k.fourcc("dcmp");
	static final byte[] EXPECTED="Expanded by the program's own 'dcmp' 128".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-compressed-resource-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final File packed=packedFile(new File(dir,"Packed"));
		final MacApp68k p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;Toolbox68k tb=p.toolbox;
			tb.resources.openFile(packed);
			int h=App68kMapChainTest.getResource(tb,p.cpu,m,1);
			if(h==0)throw new AssertionError("GetResource of the compressed resource");
			byte[] got=tb.api.handleContents(h);
			if(!java.util.Arrays.equals(got,EXPECTED))throw new AssertionError("expanded by the 'dcmp' table's second routine, the whole count (jCacheFlush keeps D0): "+new String(got,java.nio.charset.StandardCharsets.ISO_8859_1));
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K compressed resource test passed");
		System.exit(0);
	}

	/** 'TEST' 1 behind a version 9 header naming 'dcmp' 128 (the data XORed with $5A), and that 'dcmp'. */
	static File packedFile(File file) throws Exception {
		file.delete();
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0006,0x000a,0x0006);       // routine table: the second one expands
		a.w(0x2e9f,0x4e75);              // +6: MOVE.L (SP)+,(SP); RTS (one argument, nothing done)
		a.w(0x226f,0x0004);              // +$A: MOVEA.L 4(SP),A1 - the header
		a.w(0x206f,0x0008);              // MOVEA.L 8(SP),A0 - destination
		a.w(0x246f,0x000c);              // MOVEA.L 12(SP),A2 - source
		a.w(0x2029,0x0008,0x5380);       // MOVE.L 8(A1),D0; SUBQ.L #1,D0 - the expanded size from the header
		a.w(0x2678,0x06f4,0x4e93);       // MOVEA.L $6F4.W,A3; JSR (A3) - FlushCodeCache, D0 live across it
		a.label("loop");
		a.w(0x121a,0x0a01,0x005a,0x10c1); // MOVE.B (A2)+,D1; EORI.B #$5A,D1; MOVE.B D1,(A0)+
		a.dbra(0,"loop");
		a.w(0x205f,0x4fef,0x000c,0x4ed0); // MOVEA.L (SP)+,A0; LEA 12(SP),SP; JMP (A0)
		byte[] packed=new byte[18+EXPECTED.length];
		int[] header={0xa8,0x9f,0x65,0x72,0x00,0x12,0x09,0x01,0,0,0,EXPECTED.length,0x00,0x80,0,0,0,0};
		for(int i=0;i<18;i++)packed[i]=(byte)header[i];
		for(int i=0;i<EXPECTED.length;i++)packed[18+i]=(byte)(EXPECTED[i]^0x5a);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(TEST,1,"",ResourceFile68k.RES_COMPRESSED,packed));
		rf.add(new ResourceFile68k.Resource(DCMP,128,"",0,a.assemble()));
		rf.write();return file;
	}
}
