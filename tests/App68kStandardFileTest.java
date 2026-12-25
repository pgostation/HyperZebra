import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * SFPGetFile with a program-supplied old-style dialog (the file list starts 21 pixels
 * below the disk name, leaving room for the folder pop-up the Standard File Package draws above it).
 * Checks the pop-up strip is drawn, that Cmd-Up goes to the enclosing folder and that the pop-up menu can jump
 * two levels up; Escape then cancels and the program exits. The disk name's rectangle overlaps the list's scroll bar as
 * in HyperCard's Open dialog: a wheel turn (an arrow click) must scroll the list, not go up a folder. A document of a
 * program beside it shows the icon that program's bundle gives its type.
 */
public class App68kStandardFileTest {
	static final int SF_SAVE_DISK=0x214,CUR_DIR_STORE=0x398;
	static void word(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}
	static void item(ByteArrayOutputStream o,int top,int left,int bottom,int right,int type,String text){o.write(0);o.write(0);o.write(0);o.write(0);word(o,top);word(o,left);word(o,bottom);word(o,right);o.write(type);byte[] b=text.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);o.write(b.length);o.write(b,0,b.length);if((b.length&1)!=0)o.write(0);}

	/** A representative custom DITL. */
	static byte[] ditl(){
		ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,11);
		item(o,138,308,158,388,4,"Open");
		item(o,220,53,240,133,4,"Hidden");
		item(o,107,308,127,388,4,"Cancel");
		item(o,12,270,46,399,128,""); // overlaps the scroll bar (list right edge 286 - 16)
		item(o,36,308,56,388,4,"Eject");
		item(o,64,308,84,388,4,"Drive");
		item(o,33,12,163,286,0,"");
		item(o,219,22,239,42,0,"");
		item(o,95,307,96,389,128,"");
		item(o,1044,20,1145,116,136,"");
		// Painter 1.0's Save dialog: a "Type" label ending at the list's right part and its pop-up (a user item) beside it
		item(o,175,214,191,262,8,"Type");
		item(o,175,262,193,330,0,"");
		return o.toByteArray();
	}
	static byte[] dlog(){ByteArrayOutputStream o=new ByteArrayOutputStream();word(o,80);word(o,80);word(o,253);word(o,480);word(o,1);word(o,0x0100);word(o,0);word(o,0);word(o,0);word(o,128);o.write(0);o.write(0);return o.toByteArray();}

	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// SFPGetFile(where, prompt, nil, -1, nil, hook, &reply, 128, nil)
		a.w(0x2f3c,0x0064,0x0064);a.peaPc("prompt");a.w(0x42a7,0x3f3c,0xffff,0x42a7);a.peaPc("hook");a.w(0x486d,0xff00,0x3f3c,0x0080,0x42a7,0x3f3c,0x0004,0xa9ea);
		a.w(0xa9f4);                            // ExitToShell
		// old-style dialog hook: pascal short hook(short item, DialogPtr): -$180(a5) keeps the first item it was called with
		// (sfHookFirstCall, -1, before the dialog shows - HyperCard's New Stack hook sets its dialog up on that call), -$17e(a5) counts the calls
		a.label("hook");a.w(0x302f,0x0008,0x4a6d,0xfe82,0x6604,0x3b40,0xfe80,0x526d,0xfe82,0x3f40,0x000a,0x205f,0x5c4f,0x4ed0);
		a.label("prompt");a.pstr("");
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DLOG"),128,null,0,dlog()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("DITL"),128,null,0,ditl()));
		rf.write();return file;
	}

	/** A program 'WRTR' whose bundle gives its 'TEXT' documents icon family 129 (a 16x16 'ics8' of palette index 7, a 32x32 'icl8' of 5). */
	static File writer(File file) throws Exception {
		Files.write(file.toPath(),new byte[]{1});
		ResourceFile68k rf=new ResourceFile68k(file);
		ByteArrayOutputStream b=new ByteArrayOutputStream();
		for(char c:"WRTR".toCharArray())b.write(c);word(b,0);word(b,1); // version 0, 2 types
		for(char c:"ICN#".toCharArray())b.write(c);word(b,0);word(b,1);word(b,129);
		for(char c:"FREF".toCharArray())b.write(c);word(b,0);word(b,1);word(b,129);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("BNDL"),128,null,0,b.toByteArray()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),129,null,0,new byte[]{'T','E','X','T',0,1,0}));
		byte[] icl=new byte[1024],icn=new byte[256],ics8=new byte[256],ics=new byte[64];
		Arrays.fill(icl,(byte)5);Arrays.fill(icn,128,256,(byte)0xff);Arrays.fill(ics8,(byte)7);Arrays.fill(ics,32,64,(byte)0xff);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("icl8"),129,null,0,icl));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ICN#"),129,null,0,icn));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics8"),129,null,0,ics8));rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("ics#"),129,null,0,ics));
		ResourceFile68k.writeForkBytes(file,rf.serialize(),ResourceFile68k.Storage.NONE);
		FinderInfo68k.write(file,new byte[]{'A','P','P','L','W','R','T','R',0,0,0,0,0,0,0,0});
		return file;
	}
	/** The icon the dialog's list gives a file (StandardFile68k.fileImage, as one listing asks for it). */
	static java.awt.image.BufferedImage listImage(MacApp68k p,File f,int size) throws Exception {
		java.lang.reflect.Method m=StandardFile68k.class.getDeclaredMethod("fileImage",File.class,int.class,java.util.Map.class);m.setAccessible(true);
		return (java.awt.image.BufferedImage)m.invoke(p.toolbox.standardFile,f,size,new java.util.HashMap<Integer,File>());
	}

	static File currentFolder(MacApp68k p) throws Exception {
		int vRef=-(short)p.toolbox.memory.readWord(SF_SAVE_DISK),dirId=p.toolbox.memory.readLong(CUR_DIR_STORE);
		File d=p.toolbox.files.fileManager.directoryForId(dirId,vRef);return d==null?null:d.getCanonicalFile();
	}
	static void expectFolder(MacApp68k p,File expected,String when) throws Exception {
		File actual=currentFolder(p);
		if(!expected.getCanonicalFile().equals(actual))throw new AssertionError(when+": folder is "+actual+", expected "+expected.getCanonicalFile());
	}
	static int pixel(MacApp68k p,WindowManager68k.Window w,int x,int y){
		try{return TestPixels.rgb(p,w.record,x,y);}catch(Exception e){throw new RuntimeException(e);}
	}
	/** Waits for the program's pop-up menu to open (a fixed pause was too short where listing the folders takes longer: Windows'
	 *  AppData), then a moment for it to settle. */
	static void awaitPopup(MacApp68k p) throws Exception {
		long deadline=System.currentTimeMillis()+10000;
		while(!MacAppHost.of(p).popupOpen()&&System.currentTimeMillis()<deadline)Thread.sleep(50);
		if(!MacAppHost.of(p).popupOpen())throw new AssertionError("the pop-up menu did not open");
		Thread.sleep(300);
	}
	static void key(MacApp68k p,int ch,int modifiers) throws Exception {p.toolbox.events.postKey(3,0,ch,modifiers);Thread.sleep(40);p.toolbox.events.postKey(4,0,ch,modifiers);Thread.sleep(600);}

	public static void main(String[] args) throws Exception {
		// what test.sh passes, so the test also runs on its own: the wide layout whatever the user's preference says
		if(System.getProperty("hz68k.standardfile")==null)System.setProperty("hz68k.standardfile","wide");
		// three levels of the test's own under the temp folder: Cmd-Up, the pop-up and the disk name climb up to three folders,
		// and the list is sorted there - never in the system temp folder, whose thousands of entries outlast the waits below
		File dir=new File(java.nio.file.Files.createTempDirectory("hz68k-standardfile").toFile(),"a/b/hz68k-test");dir.mkdirs();
		File app=build(new File(dir,"StandardFileApp"));
		for(int i=0;i<12;i++)new File(dir,"entry"+i+".txt").createNewFile(); // more rows than the list shows: an active scroll bar
		// a document of a program beside it: the list shows the icon the program's bundle (BNDL/FREF) gives its type, as the Finder does
		writer(new File(dir,"Writer"));
		File letter=new File(dir,"letter");letter.createNewFile();FinderInfo68k.write(letter,new byte[]{'T','E','X','T','W','R','T','R',0,0,0,0,0,0,0,0});
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		Thread.sleep(1000);
		WindowManager68k.Window w=p.toolbox.windows.order.get(0);
		expectFolder(p,dir,"at start");
		java.awt.image.BufferedImage small=listImage(p,letter,16),large=listImage(p,letter,32);
		if(small==null||small.getWidth()!=16||(small.getRGB(0,0)&0xffffff)!=(MacSystemPalette.rgb(7)&0xffffff))throw new AssertionError("the document's row has not its program's 16x16 icon: "+small);
		if(large==null||large.getWidth()!=32||(large.getRGB(0,0)&0xffffff)!=(MacSystemPalette.rgb(5)&0xffffff))throw new AssertionError("the document's preview has not its program's 32x32 icon: "+large);
		if(listImage(p,new File(dir,"entry0.txt"),16)!=null)throw new AssertionError("a file of no program got an icon");
		int a5=p.toolbox.cpu.a[5],firstHookItem=(short)p.toolbox.memory.readWord(a5-0x180),hookCalls=p.toolbox.memory.readWord(a5-0x17e);
		if(hookCalls==0)throw new AssertionError("the dialog hook was never called before the dialog showed");
		if(firstHookItem!=-1)throw new AssertionError("an old-style dialog hook's first call must be sfHookFirstCall (-1), got "+firstHookItem);
		// the package works in the dialog's port (list clicks and scroll-bar tracking read the mouse in the current port's coordinates)
		if(p.toolbox.api.currentQuickDrawPort()!=w.record)throw new AssertionError("the Standard File dialog is not the current port: $"+Integer.toHexString(p.toolbox.api.currentQuickDrawPort()));
		DialogManager68k.Item list=p.toolbox.dialogs.item(w.record,7);int lx=list.rect[1]-12; // 0: the wide layout keeps the list where the DLOG put it
		if(lx!=0)throw new AssertionError("the list moved: "+java.util.Arrays.toString(list.rect));
		// the pop-up button above the list: a grey frame at y=12, a light face past the folder name
		if((pixel(p,w,lx+100,12)&0xff)>0xa0)throw new AssertionError("pop-up frame not drawn: "+Integer.toHexString(pixel(p,w,lx+100,12)));
		if((pixel(p,w,lx+250,22)&0xff)<0xe0)throw new AssertionError("pop-up face not light: "+Integer.toHexString(pixel(p,w,lx+250,22)));
		// the preview pane fills the button column's gap above Cancel (its light face just above the button)
		DialogManager68k.Item cancel=p.toolbox.dialogs.item(w.record,3);
		if(pixel(p,w,cancel.rect[1]+4,cancel.rect[0]-20)!=0xf7f7f7)throw new AssertionError("preview pane not drawn above Cancel: "+Integer.toHexString(pixel(p,w,cancel.rect[1]+4,cancel.rect[0]-20)));
		// the wheel over the list: arrow clicks on its scroll bar, whose up arrow lies inside the disk name's rectangle
		java.awt.Point q=MacAppHost.of(p).window(w.record).canvas.getLocationOnScreen();
		MacAppHost.of(p).listener().postWheel(q.x+lx+100,q.y+90,2,false);Thread.sleep(600);
		MacAppHost.of(p).listener().postWheel(q.x+lx+100,q.y+90,-1,false);Thread.sleep(600);
		expectFolder(p,dir,"after wheel turns");
		// Cmd-Up: enclosing folder
		key(p,0x1e,0x100);
		File parent=dir.getCanonicalFile().getParentFile();
		expectFolder(p,parent,"after Cmd-Up");
		// the pop-up menu: item 2 is the enclosing folder of the one shown
		p.toolbox.events.postMouse(true,w.left+lx+100,w.top+22,0,System.currentTimeMillis());Thread.sleep(80);
		p.toolbox.events.postMouse(false,w.left+lx+100,w.top+22,0x80,System.currentTimeMillis());awaitPopup(p);
		MacAppHost.of(p).injectPopupChoice(2);Thread.sleep(1000);
		expectFolder(p,parent.getParentFile(),"after pop-up choice");
		// the disk name (item 4, top right) is a button: a click goes up one folder, as in the Mac OS 8 Finder's dialogs
		File shown=currentFolder(p);
		// the wide layout: the dialog grew past its DLOG's 400 pixels, the disk name moved right with the button column and a
		// column header sits above the list (a frame line at its top, a light face under it)
		if(w.width!=500||w.height!=340)throw new AssertionError("the dialog is not 500x340: "+w.width+"x"+w.height);
		DialogManager68k.Item disk=p.toolbox.dialogs.item(w.record,4);
		if(disk.rect[1]!=370)throw new AssertionError("the disk name did not move right with the button column: "+java.util.Arrays.toString(disk.rect));
		DialogManager68k.Item open=p.toolbox.dialogs.item(w.record,1);
		if(open.rect[0]!=138+167)throw new AssertionError("the Open button did not follow the list's bottom: "+java.util.Arrays.toString(open.rect));
		// only items spanning the list's width widen: the label stays beside its pop-up (it grew over it and took its clicks)
		DialogManager68k.Item typeLabel=p.toolbox.dialogs.item(w.record,11),typePopup=p.toolbox.dialogs.item(w.record,12);
		if(typeLabel.rect[1]!=214||typeLabel.rect[3]!=262)throw new AssertionError("the label beside the pop-up was widened: "+java.util.Arrays.toString(typeLabel.rect));
		if(typePopup.rect[1]!=262||typePopup.rect[3]!=330)throw new AssertionError("the pop-up user item was widened: "+java.util.Arrays.toString(typePopup.rect));
		if((pixel(p,w,lx+100,33)&0xff)>0xb0)throw new AssertionError("header frame not drawn: "+Integer.toHexString(pixel(p,w,lx+100,33)));
		if((pixel(p,w,lx+200,42)&0xff)<0xe0)throw new AssertionError("header face not light: "+Integer.toHexString(pixel(p,w,lx+200,42)));
		if(pixel(p,w,lx+100,51)!=0)throw new AssertionError("list frame not under the header: "+Integer.toHexString(pixel(p,w,lx+100,51)));
		MacAppHost.of(p).injectClick(w.record,(disk.rect[1]+disk.rect[3])/2,(disk.rect[0]+disk.rect[2])/2,1);Thread.sleep(1000);
		expectFolder(p,shown.getParentFile()!=null&&p.toolbox.files.fileManager.onVolume(shown.getParentFile())?shown.getParentFile():shown,"after clicking the disk name");
		// a wheel turn over the list reaches its scroll bar through ModalDialog
		MacAppHost.of(p).listener().postWheel(q.x+lx+100,q.y+90,2,false);Thread.sleep(600);
		// the "Date Modified" header sorts the list by date; a second click flips the order
		StandardFile68k.setSort(0,false);
		StandardFile68k.setDetailColumn(1);
		int dateX=list.rect[3]-16-132+30,headerY=list.rect[0]+9;
		MacAppHost.of(p).injectClick(w.record,dateX,headerY,1);Thread.sleep(800);
		if(StandardFile68k.sortColumn!=1||StandardFile68k.sortDescending)throw new AssertionError("header click did not sort by date: "+StandardFile68k.sortColumn+" "+StandardFile68k.sortDescending);
		MacAppHost.of(p).injectClick(w.record,dateX,headerY,1);Thread.sleep(800);
		if(StandardFile68k.sortColumn!=1||!StandardFile68k.sortDescending)throw new AssertionError("second header click did not flip the order");
		StandardFile68k.setSort(0,false);
		// the arrow at the right of the second column pops up the choice of what it shows
		MacAppHost.of(p).injectClick(w.record,list.rect[3]-16-8,headerY,1);awaitPopup(p);
		MacAppHost.of(p).injectPopupChoice(2);Thread.sleep(1000);
		if(StandardFile68k.detailColumn!=2)throw new AssertionError("the column pop-up did not switch to Size: "+StandardFile68k.detailColumn);
		StandardFile68k.setDetailColumn(1);
		expectFolder(p,currentFolder(p),"after sorting");
		// Escape cancels; the program exits
		key(p,0x1b,0);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after Cancel: "+p.exitMessage);
		if(p.exitMessage!=null)throw new AssertionError(p.exitMessage);
		System.out.println("68K Standard File test passed.");
		System.exit(0);
	}
}
