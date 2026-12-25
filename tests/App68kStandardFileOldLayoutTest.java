import java.io.ByteArrayOutputStream;
import java.io.File;

/**
 * SFPGetFile/SFPPutFile with dialogs laid out for the 64K ROM's Standard File (Font/DA Mover 4.1's DLOG 300 and 301): the
 * package makes room for what it adds. The get dialog's list starts at the top (14), so the list and everything reaching
 * below its top move down 20 pixels and the folder pop-up fits above it; the put dialog has no file list (item 8 is a
 * 1-pixel dividing line), so it gets one at (16,24)-(231,106) and every other item moves down 110 pixels. In the wide
 * layout that put dialog's controls under the list keep together (the disk name moves right with Eject and Drive) and no
 * preview pane is put over the list.
 */
public class App68kStandardFileOldLayoutTest {
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}
	static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,String text){o.write(0);o.write(0);o.write(0);o.write(0);word(o,top);word(o,left);word(o,bottom);word(o,right);o.write(type);byte[] b=text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);o.write(b.length);o.write(b,0,b.length);if((b.length&1)!=0)o.write(0);}

	/** Font/DA Mover 4.1's Open dialog: the old getDlgID items plus "New" (11). */
	static byte[] getItems(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,10);
		item(o,113,256,131,336,4,"Open");
		item(o,1152,59,1232,77,4,"X");
		item(o,163,256,181,336,4,"Cancel");
		item(o,14,252,34,347,128,"");
		item(o,43,256,61,336,4,"Eject");
		item(o,68,256,86,336,4,"Drive");
		item(o,14,12,176,230,0,"");
		item(o,14,229,176,245,0,"");
		item(o,99,252,100,340,0,"");
		item(o,1044,20,1145,116,136,"X");
		item(o,138,256,156,336,4,"New");
		return o.toByteArray();
	}
	/** Its "Create:" dialog: the 64K ROM's putDlgID items, item 8 the dividing line. */
	static byte[] putItems(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,7);
		item(o,74,12,92,82,4,"Create");
		item(o,74,114,92,184,4,"Cancel");
		item(o,12,12,28,184,136,"Create:");
		item(o,16,209,34,295,128,"");
		item(o,43,217,61,287,4,"Eject");
		item(o,74,217,92,287,4,"Drive");
		item(o,34,14,50,182,16,"");
		item(o,16,200,88,201,128,"");
		return o.toByteArray();
	}
	static byte[] dlog(int bottom,int right,int items){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,0);word(o,0);word(o,bottom);word(o,right);word(o,1);word(o,0);word(o,0);word(o,0);word(o,0);word(o,items);o.write(0);o.write(0);return o.toByteArray();}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// SFPGetFile(where, prompt, nil, -1, nil, nil, &reply, 300, nil)
		a.w(0x2f3c,0x0064,0x0064);a.peaPc("prompt");a.w(0x42a7,0x3f3c,0xffff,0x42a7,0x42a7,0x486d,0xff00,0x3f3c,0x012c,0x42a7,0x3f3c,0x0004,0xa9ea);
		// SFPPutFile(where, prompt, "", nil, &reply, 301, nil), twice
		for(int i=0;i<2;i++){a.w(0x2f3c,0x0064,0x0064);a.peaPc("prompt");a.peaPc("prompt");a.w(0x42a7,0x486d,0xff00,0x3f3c,0x012d,0x42a7,0x3f3c,0x0003,0xa9ea);}
		a.w(0xa9f4);                            // ExitToShell
		a.label("prompt");a.pstr("");
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),300,null,0,dlog(200,349,300)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),300,null,0,getItems()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),301,null,0,dlog(104,304,301)));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),301,null,0,putItems()));
		rf.write();return file;
	}

	/** Waits for the Standard File dialog with {@code items} items (and {@code width}, unless 0) to be up. */
	static WindowManager68k.Window await(MacApp68k p,int items,int width) throws Exception {
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline){
			if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
			if(p.toolbox!=null&&!p.toolbox.windows.order.isEmpty()){WindowManager68k.Window w=p.toolbox.windows.order.get(0);DialogManager68k.Dialog d=p.toolbox.dialogs.dialogs.get(w.record);
				if(d!=null&&d.list.size()==items&&(width==0||w.width==width)){Thread.sleep(800);return w;}}
			Thread.sleep(50);
		}
		throw new AssertionError("no dialog with "+items+" items"+(width==0?"":" and width "+width));
	}
	static int[] rect(MacApp68k p,WindowManager68k.Window w,int item){return p.toolbox.dialogs.item(w.record,item).rect;}
	static void expect(int[] actual,int[] expected,String what){if(!java.util.Arrays.equals(actual,expected))throw new AssertionError(what+" is "+java.util.Arrays.toString(actual)+", expected "+java.util.Arrays.toString(expected));}
	static void escape(MacApp68k p) throws Exception {p.toolbox.events.postKey(3,0,0x1b,0);Thread.sleep(40);p.toolbox.events.postKey(4,0,0x1b,0);}

	public static void main(String[] args) throws Exception {
		System.setProperty("hz68k.standardfile","classic");StandardFile68k.wide=false;
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=build(new File(dir,"StandardFileOldLayoutApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		// get: the list, the disk name and the button column 20 pixels lower, the window 20 taller, the pop-up above the list
		WindowManager68k.Window w=await(p,11,0);
		expect(rect(p,w,7),new int[]{34,12,196,230},"the list");
		expect(rect(p,w,4),new int[]{34,252,54,347},"the disk name");
		expect(rect(p,w,1),new int[]{133,256,151,336},"Open");
		if(w.height!=220)throw new AssertionError("the get dialog is not 20 pixels taller: "+w.height);
		if((TestPixels.rgb(p,w.record,112,13)&0xff)>0xa0)throw new AssertionError("pop-up frame not drawn above the list: "+Integer.toHexString(TestPixels.rgb(p,w.record,112,13)));
		escape(p);
		// put: a list at the top, every other item 110 pixels lower, the window 110 taller
		w=await(p,8,0);
		expect(rect(p,w,8),new int[]{24,16,106,231},"the put dialog's list");
		expect(rect(p,w,1),new int[]{184,12,202,82},"Create");
		expect(rect(p,w,7),new int[]{144,14,160,182},"the name field");
		if(w.height!=214)throw new AssertionError("the put dialog is not 110 pixels taller: "+w.height);
		// the same in the wide layout: the list takes the width, the disk name keeps with Eject, no preview over the list
		StandardFile68k.wide=true;
		escape(p);
		w=await(p,8,500);
		int[] list=rect(p,w,8),disk=rect(p,w,4),eject=rect(p,w,5);
		if(list[1]!=16||list[3]<=231)throw new AssertionError("the list did not widen: "+java.util.Arrays.toString(list));
		if(eject[1]<=217||disk[1]-209!=eject[1]-217)throw new AssertionError("the disk name did not move right with Eject: "+java.util.Arrays.toString(disk)+" "+java.util.Arrays.toString(eject));
		if(disk[0]<=list[2]||rect(p,w,1)[0]<=list[2])throw new AssertionError("the old controls are not under the list");
		if(TestPixels.rgb(p,w.record,eject[1]+4,list[0]+40)==0xf7f7f7)throw new AssertionError("a preview pane was drawn over the list");
		escape(p);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after Cancel: "+p.exitMessage);
		if(p.exitMessage!=null)throw new AssertionError(p.exitMessage);
		System.out.println("68K Standard File old layout test passed.");
		System.exit(0);
	}
}
