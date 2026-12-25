import java.io.File;

/**
 * PageMaker 6 start-up: Microsoft OLE 2 calls PPCInit (glue: moveq #0,d0; _PPC, A0 left as it was) and copies the strings of
 * its own process's PPC port name without checking GetPortNameFromProcessSerialNumber's result; PageMaker's toolbox draws
 * with families that exist only as 'FONT' resources numbered family*128+size above 32767 (".AldusFont" is family 384, $C000).
 */
public class App68kPpcPortAndFontTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.leaPc("junk",0);a.w(0x7000,0xa0dd,0x3b40,0xff56);                 // PPCInit with a stray A0 -> -170(A5)
		a.w(0x4267,0x486d,0xff4c,0x3f3c,0x0037,0xa88f,0x3b5f,0xff58);        // GetCurrentProcess(-180(A5)) -> -168(A5)
		a.w(0x4267,0x486d,0xfefc,0x486d,0xff4c,0x3f3c,0x0046,0xa88f,0x3b5f,0xff5a); // GetPortNameFromProcessSerialNumber(-260(A5), PSN) -> -166(A5)
		a.w(0x7001,0x2b40,0xff5c);                                          // MOVEQ #1,D0; MOVE.L D0,-164(A5): done
		a.label("loop");a.w(0xa9b4);a.branch(0x60,"loop");                   // SystemTask until the test ends
		a.label("junk");a.w(0,0,5,5);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=new File(dir,"PortFontApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FONT"),(short)0xc000,".Test Tool Font",0,new byte[0]));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FONT"),(short)0xc00c,null,0,InstalledFonts68kTest.nfnt()));
		rf.write();
		byte[] info=new byte[16];System.arraycopy("APPLHZpt".getBytes(java.nio.charset.StandardCharsets.US_ASCII),0,info,0,8);FinderInfo68k.write(app,info);
		MacApp68k p=MacApp68k.launch(app,null);
		boolean done=App68kSmokeTest.waitForLong(p,-164,20000);int a5=p.a5;
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		if(!done)throw new AssertionError("the program did not get past GetPortNameFromProcessSerialNumber");
		M68kMemory m=p.toolbox.memory;
		if((short)m.readWord(a5-170)!=0)throw new AssertionError("PPCInit failed: "+(short)m.readWord(a5-170));
		if((short)m.readWord(a5-168)!=0)throw new AssertionError("GetCurrentProcess failed: "+(short)m.readWord(a5-168));
		if((short)m.readWord(a5-166)!=0)throw new AssertionError("GetPortNameFromProcessSerialNumber failed: "+(short)m.readWord(a5-166));
		int port=a5-260;int length=m.readByte(port+2);
		String name=new String(m.readBytes(port+3,length),java.nio.charset.StandardCharsets.ISO_8859_1);
		if(!name.equals(p.name))throw new AssertionError("port name '"+name+"', process '"+p.name+"'");
		if(m.readWord(port+0x24)!=1)throw new AssertionError("portKindSelector "+m.readWord(port+0x24));
		if(m.readLong(port+0x26)!=0x485a7074||m.readLong(port+0x2a)!=0x65703031)throw new AssertionError(String.format("port creator/type $%08X $%08X",m.readLong(port+0x26),m.readLong(port+0x2a)));
		int family=Fonts68k.numberOf(".Test Tool Font");
		if(family!=384)throw new AssertionError("family of the size-0 'FONT' $C000: "+family);
		if(!".Test Tool Font".equals(Fonts68k.nameOf(384)))throw new AssertionError("name of family 384: "+Fonts68k.nameOf(384));
		if(p.toolbox.bitmapFont(384,12,0)==null)throw new AssertionError("no strike for family 384 size 12 ('FONT' $C00C)");
		if(p.toolbox.bitmapFont(384,24,0)==null)throw new AssertionError("size 24 is not scaled from the 12-point 'FONT'");
		System.out.println("68K PPC port name / FONT family test passed.");
		System.exit(0);
	}
}
