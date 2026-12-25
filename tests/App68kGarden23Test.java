import java.io.File;
import java.nio.file.Files;

/**
 * MacintoshGarden23-27 sweep (Nov 2 2026):
 * <ul>
 * <li>The Start Manager calls an INIT with its handle in A0 (and D1) and its locked code address in A1 (and D0). Power On
 * Software's INIT 0 loaders (ACTION WYSIWYG, ACTION Menus) find their own header through A1; it was whatever the VM left
 * there, and ACTION WYSIWYG jumped to $112.</li>
 * <li>GetToolTrapAddress($AA75) is _IconServicesDispatch's own address, not _Unimplemented's: ACTION Menus patched it on a
 * System 9.2.2 and called through the address it saved, which stopped the INIT and every extension after it (QuickTime).</li>
 * <li>Programs linked with the 1984-86 Printing Manager glue (PrLink) open the printer resource file named by 'STR ' -8192
 * and JSR into its 'PDEF's (Add 1.0: "The Printer Driver Could not be Opened"). OpenResFile of that name gives an
 * in-memory file whose PDEF 4 entries run PrintDefault (offset 0) and PrValidate (offset $18) like _PrGlue.</li>
 * </ul>
 */
public class App68kGarden23Test {
	// A5-relative globals (negative), below the QuickDraw globals InitGraf puts at -4(A5)..-$CA(A5)
	private static final int DONE=0x128,INIT_FLAG=0x12a,ICON_TRAP=0x130,UNIMPLEMENTED=0x134,REF=0x136,PDEF=0x13c,SAVED_SP=0x140,VALID=0x142,SP_DIFF=0x148,BOTTOM=0x14a;
	private static final int APPL_SCRATCH=0x0a78;

	/** The INIT: $1234 into ApplScratch when A1 is its own first instruction and A0 the handle to it, $BAD0 otherwise. */
	static byte[] init(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.label("start");
		a.leaPc("start",2);                                        // LEA start(PC),A2
		a.w(0xb5c9);                                               // CMPA.L A1,A2
		a.branch(0x66,"fail");                                     // BNE fail
		a.w(0x2650,0xb5cb);                                        // MOVEA.L (A0),A3; CMPA.L A3,A2
		a.branch(0x66,"fail");                                     // BNE fail
		a.w(0x31fc,0x1234,APPL_SCRATCH,0x4e75);                    // MOVE.W #$1234,ApplScratch; RTS
		a.label("fail");
		a.w(0x31fc,0xbad0,APPL_SCRATCH,0x4e75);                    // MOVE.W #$BAD0,ApplScratch; RTS
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e);                                 // PEA -4(A5); _InitGraf
		a.w(0x3b78,APPL_SCRATCH,0x10000-INIT_FLAG);                // MOVE.W ApplScratch,initFlag(A5)
		a.w(0x303c,0xaa75,0xa746,0x2b48,0x10000-ICON_TRAP);        // MOVE.W #$AA75,D0; _GetToolTrapAddress; MOVE.L A0,iconTrap(A5)
		a.w(0x303c,0xa89f,0xa746,0x2b48,0x10000-UNIMPLEMENTED);    // MOVE.W #$A89F,D0; _GetToolTrapAddress; MOVE.L A0,unimplemented(A5)
		a.w(0x554f);a.peaPc("printer");a.w(0xa997);                // SUBQ.W #2,SP; PEA printer(PC); _OpenResFile
		a.w(0x3b5f,0x10000-REF);                                   // MOVE.W (SP)+,ref(A5)
		a.w(0x594f,0x2f3c).l(0x50444546).w(0x3f3c,4,0xa9a0);       // SUBQ.W #4,SP; MOVE.L #'PDEF',-(SP); MOVE.W #4,-(SP); _GetResource
		a.w(0x265f,0x2b4b,0x10000-PDEF);                           // MOVEA.L (SP)+,A3; MOVE.L A3,pdef(A5)
		a.w(0x200b);a.branch(0x67,"done");                         // MOVE.L A3,D0; BEQ done
		a.w(0x204b,0xa029);                                        // MOVEA.L A3,A0; _HLock
		a.w(0x203c).l(120).w(0xa122,0x2848);                       // MOVE.L #120,D0; _NewHandle; MOVEA.L A0,A4: the TPrint
		a.w(0x2b4f,0x10000-SAVED_SP);                              // MOVE.L SP,savedSP(A5)
		a.w(0x2f0c,0x2053,0x4e90);                                 // MOVE.L A4,-(SP); MOVEA.L (A3),A0; JSR (A0): PrintDefault(hPrint)
		a.w(0x554f,0x2f0c,0x2053,0x4ea8,0x0018);                   // SUBQ.W #2,SP; MOVE.L A4,-(SP); MOVEA.L (A3),A0; JSR $18(A0): PrValidate(hPrint)
		a.w(0x3b5f,0x10000-VALID);                                 // MOVE.W (SP)+,valid(A5)
		a.w(0x200f,0x90ad,0x10000-SAVED_SP,0x2b40,0x10000-SP_DIFF); // MOVE.L SP,D0; SUB.L savedSP(A5),D0; MOVE.L D0,spDiff(A5)
		a.w(0x2054,0x3b68,0x000c,0x10000-BOTTOM);                  // MOVEA.L (A4),A0; MOVE.W 12(A0),bottom(A5): prInfo.rPage.bottom
		a.label("done");
		a.w(0x3b7c,0x1234,0x10000-DONE);                           // MOVE.W #$1234,done(A5)
		a.w(0xa9f4);                                               // _ExitToShell
		a.label("printer");a.pstr("HyperZebra Printer");
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File extension=new File(Extensions68k.folder(),"Garden23 Test INIT");
		extension.getParentFile().mkdirs();
		try{
			Files.write(extension.toPath(),new byte[0]);
			ResourceFile68k fork=new ResourceFile68k(extension);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),0,null,0,init()));
			ResourceFile68k.writeForkBytes(extension,fork.serialize(),ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(extension,new byte[]{'I','N','I','T','G','2','3','t',0,0,0,0,0,0,0,0});

			File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
			File file=new File(dir,"Garden23Test");
			ResourceFile68k rf=new ResourceFile68k(file);
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
			rf.write();
			MacApp68k process=MacApp68k.launch(file,null);
			process.thread.join(60000);
			if(!process.finished)throw new AssertionError("did not finish: "+process.exitMessage);
			M68kMemory m=process.memory;int a5=process.a5;
			if(m.readWord(a5-DONE)!=0x1234)throw new AssertionError("did not reach the end: "+process.exitMessage);
			int flag=m.readWord(a5-INIT_FLAG);
			if(flag!=0x1234)throw new AssertionError(flag==0xbad0?"the INIT was not called with A1 = its code and A0 = its handle":"the INIT did not run ($"+Integer.toHexString(flag)+")");
			if(m.readLong(a5-ICON_TRAP)==m.readLong(a5-UNIMPLEMENTED))throw new AssertionError("GetToolTrapAddress($AA75) is _Unimplemented's address");
			if((short)m.readWord(a5-REF)<=0)throw new AssertionError("OpenResFile(\"HyperZebra Printer\") failed: "+(short)m.readWord(a5-REF));
			if(m.readLong(a5-PDEF)==0)throw new AssertionError("the printer resource file has no PDEF 4");
			if(m.readLong(a5-SP_DIFF)!=0)throw new AssertionError("PrintDefault/PrValidate through PDEF 4 left SP off by "+m.readLong(a5-SP_DIFF));
			if((short)m.readWord(a5-BOTTOM)<=0)throw new AssertionError("PrintDefault did not fill prInfo.rPage (bottom "+(short)m.readWord(a5-BOTTOM)+")");
			System.out.println("68K Garden23 test passed (page bottom "+(short)m.readWord(a5-BOTTOM)+", PrValidate $"+Integer.toHexString(m.readWord(a5-VALID))+").");
		}finally{extension.delete();ResourceFile68k.AppleDouble.deleteWith(extension);}
		System.exit(0);
	}
}
