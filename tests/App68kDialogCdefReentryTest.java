import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * A dialog item made from a CNTL whose CDEF calls back into the Dialog Manager while GetNewDialog makes the items (PageMaker 6's
 * pop-up CDEF does): the items after it must still get their controls. A re-entrant sync of the half-made item list used to
 * leave them with no ControlHandle, and the program's SetControlValue calls went to NIL.
 */
public class App68kDialogCdefReentryTest {
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}
	static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,byte[] data){o.write(0);o.write(0);o.write(0);o.write(0);word(o,top);word(o,left);word(o,bottom);word(o,right);o.write(type);o.write(data.length);o.write(data,0,data.length);if((data.length&1)!=0)o.write(0);}

	/** Item 1: OK button; 2: the CNTL 128 control; 3: a radio button made after it. */
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,2);
		item(o,120,200,140,260,4,"OK".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		item(o,20,20,40,200,7,new byte[]{0,(byte)128});
		item(o,60,20,80,140,6,"After".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		return o.toByteArray();
	}
	/** An invisible dialog, as PageMaker's Document Setup is made (shown after the program has set its controls). */
	static byte[] dlog(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,100);word(o,100);word(o,260);word(o,400);word(o,1);word(o,0x0000);word(o,0);word(o,0);word(o,0);word(o,128);o.write(0);o.write(0);return o.toByteArray();}
	/** CNTL 128: procID 128*16 (CDEF 128, variant 0). */
	static byte[] cntl(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,20);word(o,20);word(o,40);word(o,200);word(o,0);word(o,0x0100);word(o,0);word(o,0);word(o,128*16);word(o,0);word(o,0);o.write(0);o.write(0);return o.toByteArray();}

	/** pascal long CDEF(short varCode, ControlHandle, short message, long param): on initCntl (3) it calls GetDialogItem(owner, 1, ...). */
	static byte[] cdef(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x4e56,0xfff0);                     // link a6,#-16
		a.w(0x0c6e,0x0003,0x000c);a.branch(0x66,"done"); // cmpi.w #3 (initCntl),12(a6); bne done
		a.w(0x206e,0x000e,0x2050,0x2f28,0x0004); // movea.l 14(a6),a0; movea.l (a0),a0; move.l 4(a0),-(sp) (contrlOwner)
		a.w(0x3f3c,0x0001,0x486e,0xfffe,0x486e,0xfffa,0x486e,0xfff2,0xa98d); // GetDialogItem(owner, 1, &type, &handle, &box)
		a.label("done");
		a.w(0x42ae,0x0014,0x4e5e,0x205f,0x4fef,0x000c,0x4ed0); // clr.l 20(a6); unlk; pop the 12 bytes of parameters; return
		return a.assemble();
	}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c); // GetNewDialog(128,nil,-1)
		a.w(0x2b5f,0xff5c);                    // dialog -> -164(A5)
		a.w(0x2f2d,0xff5c,0x3f3c,0x0003,0x486d,0xff56,0x486d,0xff50,0x486d,0xff48,0xa98d); // GetDialogItem(dialog, 3, -170, -176, -184)
		a.w(0xa9f4);                            // ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=new File(dir,"DialogCdefApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CNTL"),128,null,0,cntl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CDEF"),128,null,0,cdef()));
		rf.write();
		MacApp68k p=MacApp68k.launch(app,null);
		p.thread.join(15000);
		if(!p.finished)throw new AssertionError("did not finish: "+p.exitMessage);
		if(p.exitMessage!=null)throw new AssertionError(p.exitMessage);
		int a5=p.toolbox.memory.readLong(0x904);
		int type=(short)p.toolbox.memory.readWord(a5-170),handle=p.toolbox.memory.readLong(a5-176);
		if(type!=6)throw new AssertionError("item 3 is not the radio button: type "+type);
		if(handle==0)throw new AssertionError("the radio button after the CDEF's control has no ControlHandle");
		System.out.println("68K dialog CDEF re-entry test passed.");
		System.exit(0);
	}
}
