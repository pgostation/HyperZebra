import java.io.ByteArrayOutputStream;
import java.io.File;

/** A DLOG/DITL/ALRT driven application: ModalDialog with button, check box, static and edit text. */
public class App68kDialogTest {
	static byte[] pstr(String s){byte[] b=s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);byte[] r=new byte[b.length+1];r[0]=(byte)b.length;System.arraycopy(b,0,r,1,b.length);return r;}
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}
	static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,byte[] data){o.write(0);o.write(0);o.write(0);o.write(0);word(o,top);word(o,left);word(o,bottom);word(o,right);o.write(type);o.write(data.length);o.write(data,0,data.length);if((data.length&1)!=0)o.write(0);}

	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,5);
		byte[] ok=pstr("OK");item(o,120,200,140,260,4,java.util.Arrays.copyOfRange(ok,1,ok.length));
		byte[] chk=pstr("Check me");item(o,20,20,40,140,5,java.util.Arrays.copyOfRange(chk,1,chk.length));
		byte[] st=pstr("Enter:");item(o,50,20,70,100,8+128,java.util.Arrays.copyOfRange(st,1,st.length));
		byte[] ed=pstr("abc");item(o,50,110,70,280,16,java.util.Arrays.copyOfRange(ed,1,ed.length));
		item(o,80,20,100,40,64,new byte[]{0,(byte)128}); // picture item: PICT 128
		// a static text whose rectangle runs into the OK button's lower half (MacPaint's About box): its erase must not cut the button
		byte[] over=pstr("Overlapping");item(o,130,20,146,280,8+128,java.util.Arrays.copyOfRange(over,1,over.length));
		return o.toByteArray();
	}
	/** A version 1 PICT that paints its whole 20x20 frame black. */
	static byte[] pict(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,0);word(o,0);word(o,0);word(o,20);word(o,20);
		o.write(0x11);o.write(0x01);o.write(0x31);word(o,0);word(o,0);word(o,20);word(o,20);o.write(0xff);
		byte[] b=o.toByteArray();b[0]=(byte)(b.length>>>8);b[1]=(byte)b.length;return b;
	}
	static byte[] dlog(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,100);word(o,100);word(o,260);word(o,400);word(o,1);word(o,0x0100);word(o,0);word(o,0);word(o,0);word(o,128);byte[] t=pstr("");o.write(t,0,t.length);o.write(0);return o.toByteArray();}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		a.w(0x598f,0x3f3c,0x0080,0x42a7,0x2f3c,0xffff,0xffff,0xa97c); // GetNewDialog(128,nil,-1)
		a.w(0x2b5f,0xff5c);                    // dialog -> -164(A5)
		a.label("loop");
		a.w(0x486d,0xff50,0xa910,0x2f2d,0xff50,0xa873); // SetPort(WMgrPort): ModalDialog itself must make the dialog the port
		a.w(0x42a7,0x486d,0xff58,0xa991);      // ModalDialog(nil,&item)
		a.w(0x486d,0xff54,0xa874);             // GetPort -> -172(A5)
		a.w(0x302d,0xff58,0x0c40,0x0001);a.branch(0x67,"quit"); // item 1 -> quit
		a.branch(0x60,"loop");
		a.label("quit");
		a.w(0x2f2d,0xff5c,0xa983);             // DisposeDialog
		a.w(0xa9f4);
		return a.assemble();
	}

	/** RGB of a window pixel from its 32-bit buffer in guest memory. */
	static int pixel(MacApp68k p,MacAppHost.HostWindow hw,int x,int y) throws Exception {return TestPixels.rgb(p,hw.record,x,y);}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,ditl()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("PICT"),128,null,0,pict()));
		rf.write();return file;
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=build(new File(dir,"DialogApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window w=p.toolbox.windows.order.get(0);
		if(args.length>0){MacAppHost.HostWindow hw=MacAppHost.of(p).window(w.record);java.awt.Rectangle r=hw.window().getBounds();javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(r.x-10,r.y-10,r.width+20,r.height+20)),"png",new File(args[0]));}
		// the picture item (item 5 at 80,20-100,40 local) is drawn by DrawDialog: black inside, white beside it
		{MacAppHost.HostWindow hw=MacAppHost.of(p).window(w.record);int inside=pixel(p,hw,30,90),beside=pixel(p,hw,50,90);
			if(inside!=0)throw new AssertionError(String.format("picture item not drawn: pixel inside $%06X",inside));
			if(beside!=0xffffff)throw new AssertionError(String.format("pixel beside the picture item $%06X",beside));
			// DrawDialog draws the controls after the other items: the OK button's bottom edge (row 139) survives item 6's erase
			int edge=pixel(p,hw,230,139);if((edge&0xff)>=0xf0)throw new AssertionError(String.format("OK button cut by the static text's erase: $%06X",edge));
			// a plain dialog's default item has no bold ring (only alerts and SetDialogDefaultItem draw one)
			int ring=pixel(p,hw,197,125);if(ring!=0xffffff)throw new AssertionError(String.format("default ring round a plain dialog's OK: $%06X",ring));
			// dBoxProc's frame lies outside the 300x160 content, as Mac OS 9 draws it (measured on a real Mac): black outline 6 out,
			// light grey inside its left, the grey bevel inside its right, a 1-pixel shadow beyond; the content's edge is the program's
			int[][] want={{-6,0x000000},{-5,0xc6c6c6},{-4,0xffffff},{0,0xffffff},{303,0xaaaaaa},{304,0x6c6c6c},{305,0x000000},{306,0x000000}};
			for(int[] wnt:want){int got=pixel(p,hw,wnt[0],60);
				for(int shift=0;shift<24;shift+=8)if(Math.abs((got>>>shift&255)-(wnt[1]>>>shift&255))>8)throw new AssertionError(String.format("dialog frame at x=%d: want $%06X got $%06X",wnt[0],wnt[1],got));}
			int below=pixel(p,hw,60,166);if(below!=0)throw new AssertionError(String.format("dialog frame's shadow at y=166: $%06X",below));
			int strucData=p.memory.readLong(p.memory.readLong(w.record+114));
			int[] struc={(short)p.memory.readWord(strucData+2),(short)p.memory.readWord(strucData+4),(short)p.memory.readWord(strucData+6),(short)p.memory.readWord(strucData+8)};
			if(struc[0]!=w.top-6||struc[1]!=w.left-6||struc[2]!=w.top+160+7||struc[3]!=w.left+300+7)throw new AssertionError("dBoxProc strucRgn "+java.util.Arrays.toString(struc)+" for content at "+w.left+","+w.top);}
		// click the check box (item 2 at 20,20-40,140 local)
		p.toolbox.events.postMouse(true,w.left+30,w.top+30,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,w.left+30,w.top+30,0x80,System.currentTimeMillis());Thread.sleep(400);
		DialogManager68k.Item check=p.toolbox.dialogs.item(w.record,2);
		int value=p.toolbox.controls.value(check.handle);
		// the Dialog Manager reports the hit but leaves the value to the program (this one never toggles it)
		if(value!=0)throw new AssertionError("ModalDialog changed the check box itself: "+value);
		int port=p.toolbox.memory.readLong(p.toolbox.memory.readLong(0x904)-172);
		if(port!=w.record)throw new AssertionError(String.format("ModalDialog left port $%X, not the dialog $%X",port,w.record));
		// type into the edit field, which has the initial text "abc" selected
		p.toolbox.events.postKey(3,0,'x',0x80);Thread.sleep(300);
		DialogManager68k.Item edit=p.toolbox.dialogs.item(w.record,4);
		String text=new String(p.toolbox.textEdit.text(edit.teHandle),"ISO-8859-1");
		if(!"abcx".equals(text)&&!"x".equals(text))throw new AssertionError("edit text: '"+text+"'");
		if(args.length>1){MacAppHost.HostWindow hw=MacAppHost.of(p).window(w.record);java.awt.Rectangle r=hw.window().getBounds();javax.imageio.ImageIO.write(new java.awt.Robot().createScreenCapture(new java.awt.Rectangle(r.x-10,r.y-10,r.width+20,r.height+20)),"png",new File(args[1]));}
		// press OK
		p.toolbox.events.postMouse(true,w.left+230,w.top+130,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,w.left+230,w.top+130,0x80,System.currentTimeMillis());
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after OK: "+p.exitMessage);
		if(p.exitMessage!=null)throw new AssertionError(p.exitMessage);
		System.out.println("68K dialog test passed; edit text='"+text+"'.");
		System.exit(0);
	}
}
