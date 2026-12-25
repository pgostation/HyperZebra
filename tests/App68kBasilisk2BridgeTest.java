import java.awt.image.BufferedImage;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Arrays;
import javax.swing.SwingUtilities;

/**
 * The XCMD bridge as the XCMDs_basilisk2 externals need it (Oct 23 2026): bytes that are no Shift-JIS character come back from
 * HyperTalk as they went (UxGetTextValue / UxDraw 1.2 swap a trail byte $C2 for '?' around EvalExpr: 青 came back "??"),
 * CloseXWindow sends the window its xCloseEvt once (UxMovie disposes its movie only there), a SendHCMessage `send` reaches the
 * current card (UxFileDropPalette's palette messages), the card window and message box records have their close boxes and the
 * picture command's windows are in the WindowList (UxDraw's Port, UxCardImage2Res), HyperZebra's card in screen memory is
 * nobody's window drawing (Yennie's listDialog showed the card in its content), pop-up items draw outline/shadow hollow with the
 * mark before the icon, and popUpItem sits at the menu's top. The externals are assembled here; boots the test stack copy in a
 * scratch folder and needs a screen.
 */
public class App68kBasilisk2BridgeTest {
	static int failures=0;
	static void check(boolean ok,String name){if(!ok){failures++;System.out.println("FAIL: "+name);}}

	public static void main(String[] args) throws Exception {
		Path dir=Files.createTempDirectory("hzbasilisk2");
		try{
			Check[] plain={App68kBasilisk2BridgeTest::shiftJisBytesRoundTrip,()->evalExprKeepsBytes(dir.toFile()),()->closeXWindowSendsCloseEvent(dir.toFile()),App68kBasilisk2BridgeTest::popUpItems};
			for(Check c:plain){try{c.run();}catch(Throwable t){t.printStackTrace();failures++;}}
			Path main=dir.resolve("Card.hzb");
			NavigationTest.copyDir(TestData.file("HyperTalk Probe.hzb").toPath(),main);
			new Thread(()->{try{PCARD.main(new String[]{main.toString()});}catch(Exception e){e.printStackTrace();}}).start();
			long t0=System.currentTimeMillis();
			while(PCARD.pc==null||PCARD.pc.stack==null||PCARD.pc.stack.curCard==null||!TTalk.idle){
				Thread.sleep(200);
				if(System.currentTimeMillis()-t0>60000){System.out.println("FAIL: boot timeout");System.exit(1);}
			}
			Thread.sleep(1000);
			File d=dir.toFile();
			Check[] live={()->sendHCMessageReachesTheCard(d),()->windowRecords(d),()->pictureWindowInWindowList(d),()->cardIsNoWindowsDrawing(d)};
			for(Check c:live){try{c.run();}catch(Throwable t){t.printStackTrace();failures++;}}
		}finally{Xcmd68k.stackClosing(null);}
		if(failures==0)System.out.println("App68kBasilisk2BridgeTest passed");
		else System.out.println(failures+" basilisk2 bridge test(s) failed.");
		System.exit(failures==0?0:1);
	}

	interface Check{void run() throws Exception;}

	// ------------------------------------------------------------------ Shift-JIS bytes that are no character

	/** 青い山脈 with 青's trail byte $C2 put to '?', a lead byte at the end, an unassigned pair: decoded for an external and encoded
	 *  back, the bytes are the same; valid text decodes as it always did; the plain decoding still marks the bad bytes U+FFFD. */
	static void shiftJisBytesRoundTrip() throws Exception {
		byte[] valid=MacJapaneseEncoder.encode("青い山脈");
		check(valid[0]==(byte)0x90&&valid[1]==(byte)0xC2,"青 is $90 $C2");
		byte[] swapped=valid.clone();swapped[1]='?';
		for(byte[] bytes:new byte[][]{swapped,{(byte)0x82,(byte)0xA0,(byte)0x90},{(byte)0xEB,0x40,'a'},{(byte)0x81,0x0D,'b'}}){
			String text=MacJapaneseDecoder.decode(bytes,0,bytes.length,true);
			check(Arrays.equals(MacJapaneseEncoder.encodeReplacing(text),bytes),"lossless round trip of "+hex(bytes)+": "+hex(MacJapaneseEncoder.encodeReplacing(text)));
			check(MacJapaneseDecoder.decode(bytes).indexOf('\uFFFD')>=0,"the plain decoding still marks "+hex(bytes)+" as no Japanese text");
		}
		check("\uEF90?い山脈".equals(MacJapaneseDecoder.decode(swapped,0,swapped.length,true)),"the lone lead byte is one private-use character, the '?' stays");
		String all="青い山脈 ♥①Ⅰ ｱｲｳ \\ ¥ abc 漢字";
		byte[] b=MacJapaneseEncoder.encode(all);
		check(MacJapaneseDecoder.decode(b,0,b.length,true).equals(MacJapaneseDecoder.decode(b)),"valid text decodes the same both ways");
		check(Xcmd68k.decodeText(StackTextEncoding.ROMAN,new byte[]{(byte)0x90,'?'}).equals(StackTextEncoding.ROMAN.decode(new byte[]{(byte)0x90,'?'})),"one-byte encodings are left alone");
	}

	/** EvalExpr of the quoted bytes UxGetTextValue builds: the answer Handle holds the same bytes, so the external can put $C2 back. */
	static void evalExprKeepsBytes(File dir) throws Exception {
		OStack stack=stackIn(new File(dir,"JP"),"JP");stack.legacyTextEncoding=StackTextEncoding.JAPANESE;
		PCARD saved=PCARD.pc;
		try{
			M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);
			int block=memory.allocate(128,2);memory.fill(block,128,0);
			HyperCard68kCallbacks callbacks=new HyperCard68kCallbacks(memory,api,block);
			byte[] value=MacJapaneseEncoder.encode("青い山脈");value[1]='?';
			byte[] expression=new byte[value.length+2];expression[0]='"';System.arraycopy(value,0,expression,1,value.length);expression[expression.length-1]='"';
			int text=memory.allocate(256,2);memory.writeByte(text,expression.length);memory.load(text+1,expression);memory.writeLong(block+80,text);
			callbacks.handle(2);
			int handle=memory.readLong(block+112);
			byte[] answer=handle==0?new byte[0]:memory.readCString(memory.readLong(handle),256);
			check(Arrays.equals(answer,value),"EvalExpr gives the external its bytes back: "+hex(answer));
		}finally{PCARD.pc=saved;}
	}

	// ------------------------------------------------------------------ CloseXWindow

	/** "o" opens a window; "c" calls CloseXWindow; an xCloseEvt would be counted (and answered with CloseXWindow, as most do). */
	static byte[] closingXfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004);                                   // MOVEA.L 4(SP),A0: paramPtr
		a.w(0x0c50,0xffff);a.branch(0x67,"event");             // CMPI.W #-1,(A0); BEQ event
		a.w(0x2268,0x0002,0x2251,0x0c11,0x0063);a.branch(0x67,"close"); // params[0]^^ = 'c'?
		a.leaPc("rect",1);a.w(0x2149,0x0064);                  // in5 = rect
		a.leaPc("title",1);a.w(0x2149,0x0068);                 // in6 = title
		a.w(0x217c,0x0000,0x0001,0x0054);                      // in1 = visible
		a.w(0x42a8,0x0050,0x42a8,0x0060,0x42a8,0x006c);        // in0 color, in4 procID, in7 floating = 0
		a.w(0x317c,0x0064,0x004c,0x2268,0x0048,0x4e91);        // request 100 NewXWindow
		a.leaPc("window",1);a.w(0x22a8,0x0070);a.w(0x4e75);    // window = outArgs[0]
		a.label("close");
		a.leaPc("window",1);a.w(0x2151,0x0050,0x317c,0x0065,0x004c,0x2268,0x0048,0x4e91);a.w(0x4e75); // CloseXWindow(window)
		a.label("event");
		a.w(0x2268,0x0002,0x3011);                             // D0 = XWEventInfo.what
		a.w(0x0c40,0x03e9);a.branch(0x66,"notclose");
		a.leaPc("closed",1);a.w(0x5291);                       // closed++
		a.leaPc("window",1);a.w(0x2151,0x0050,0x317c,0x0065,0x004c,0x2268,0x0048,0x4e91);a.w(0x4e75); // CloseXWindow from its xCloseEvt
		a.label("notclose");
		a.w(0x0c40,0x03e8);a.branch(0x66,"done");a.leaPc("opened",1);a.w(0x5291);
		a.label("done");a.w(0x4e75);
		a.label("window");a.l(0);a.label("opened");a.l(0);a.label("closed");a.l(0);
		a.label("rect");a.w(50,60,150,260);a.label("title");a.pstr("Closing");
		return a.assemble();
	}
	static int closingCounter(Xcmd68k.Session s,int index) throws Exception {return s.memory.readLong(Xcmd68k.CODE_BASE+closingXfcn().length-8-8-12+index*4);}

	static void closeXWindowSendsCloseEvent(File dir) throws Exception {
		File f=new File(dir,"XFCN_68k_1_Closing.data");Files.write(f.toPath(),closingXfcn());
		Xcmd68k.execute(f,new String[]{"o"},StackTextEncoding.ROMAN,null);
		check(Xcmd68k.sessions().size()==1,"the VM with a window is kept: "+Xcmd68k.sessions().size());
		if(Xcmd68k.sessions().size()!=1)return;
		Xcmd68k.Session s=Xcmd68k.sessions().get(0);
		check(closingCounter(s,0)!=0&&closingCounter(s,1)==1,"the window is open and had its xOpenEvt");
		Xcmd68k.execute(f,new String[]{"c"},StackTextEncoding.ROMAN,null);
		// HyperCard J-2.3 measured Oct 24 (counted in a HyperTalk global, also after XWAllowReentrancy): CloseXWindow sends one
		// xCloseEvt - the earlier "none" kept its counters in the code resource. XMover's Close loops until its handler unlinks it
		check(closingCounter(s,2)==1,"CloseXWindow sends one xCloseEvt: "+closingCounter(s,2));
		check(OXWindow.find("closing")==null,"the window is gone");
		Xcmd68k.stackClosing(null);
	}

	// ------------------------------------------------------------------ pop-up menus

	/** popUpItem's top below the menu's top edge; outline text drawn hollow; the mark in the column before the icon. */
	static void popUpItems() throws Exception {
		SwingUtilities.invokeAndWait(()->{
			try{
				javax.swing.JPopupMenu popup=new javax.swing.JPopupMenu();
				for(String s:new String[]{"one","two","three"})popup.add(new javax.swing.JMenuItem(s));
				int h1=popup.getComponent(0).getPreferredSize().height,h2=popup.getComponent(1).getPreferredSize().height,top=popup.getInsets().top;
				check(MacAppHost.popupItemTop(popup,0)==0,"popUpItem 0: the menu's top at `top`");
				check(MacAppHost.popupItemTop(popup,1)==top,"popUpItem 1 begins below the menu's top inset");
				check(MacAppHost.popupItemTop(popup,3)==top+h1+h2,"popUpItem 3 below the two items above it: "+MacAppHost.popupItemTop(popup,3));
				javax.swing.JMenuItem mi=new javax.swing.JMenuItem("");mi.setFont(new java.awt.Font(java.awt.Font.SANS_SERIF,java.awt.Font.BOLD,48));
				MacAppHost.PopupItemIcon hollow=new MacAppHost.PopupItemIcon(mi,"",null,"I",8),filled=new MacAppHost.PopupItemIcon(mi,"",null,"I",0);
				check(ink(hollow)<ink(filled)*0.8,"outline text is hollow: ink "+ink(hollow)+" vs "+ink(filled));
				BufferedImage icon=new BufferedImage(16,16,BufferedImage.TYPE_INT_ARGB);
				MacAppHost.PopupItemIcon marked=new MacAppHost.PopupItemIcon(mi,"✓ ",icon,null,0);
				check(marked.getIconWidth()==mi.getFontMetrics(mi.getFont()).stringWidth("✓ ")+16,"the mark's column comes before the icon: "+marked.getIconWidth());
			}catch(Exception e){throw new RuntimeException(e);}
		});
	}
	private static long ink(javax.swing.Icon icon){
		BufferedImage im=new BufferedImage(Math.max(1,icon.getIconWidth()),Math.max(1,icon.getIconHeight()),BufferedImage.TYPE_INT_RGB);
		java.awt.Graphics2D g=im.createGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,im.getWidth(),im.getHeight());icon.paintIcon(null,g,0,0);g.dispose();
		long n=0;for(int y=0;y<im.getHeight();y++)for(int x=0;x<im.getWidth();x++)n+=255-(im.getRGB(x,y)&255);return n;
	}

	// ------------------------------------------------------------------ with the card window

	/** SendHCMessage of params[0] (ZeroToPas, then request 5). */
	static byte[] sendXfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2268,0x0002,0x2151,0x0050);        // in0 = *params[0]
		a.leaPc("buf",1);a.w(0x2149,0x0054);                   // in1 = buf
		a.w(0x317c,0x0008,0x004c,0x2268,0x0048,0x4e91);        // ZeroToPas
		a.w(0x206f,0x0004);a.leaPc("buf",1);a.w(0x2149,0x0050); // in0 = buf
		a.w(0x317c,0x0005,0x004c,0x2268,0x0048,0x4e91);        // SendHCMessage
		a.w(0x4e75);
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
		return a.assemble();
	}

	/** `send "x"` from SendHCMessage: to the object of the handler that called the external (HC J-2.3 measured), or the current card
	 *  when none runs (an external window's events at idle: UxFileDropPalette's OpenPalette went to the stack). */
	static void sendHCMessageReachesTheCard(File dir) throws Exception {
		String saved=PCARD.pc.stack.curCard.scriptList==null?"":String.join("\n",PCARD.pc.stack.curCard.scriptList);
		NavigationTest.run("set the script of this card to \"on hzBasSend\" & return & \"global gHzBasSent\" & return & \"put \" & quote & \"card\" & quote & \" into gHzBasSent\" & return & \"end hzBasSend\"");
		NavigationTest.run("global gHzBasSent\nput empty into gHzBasSent");
		try{
			run(dir,"Send",sendXfcn(),"send \"hzBasSend\"");
			check("card".equals(global("ghzbassent")),"SendHCMessage `send` with no handler running reaches the current card: "+global("ghzbassent"));
		}finally{
			NavigationTest.run("set the script of this card to "+lit(saved));
			Xcmd68k.stackClosing(null);
		}
	}
	/** A HyperTalk expression for text of several lines. */
	private static String lit(String text){StringBuilder sb=new StringBuilder();for(String line:text.split("\n",-1)){if(sb.length()>0)sb.append(" & return & ");sb.append(TTalk.quoteLiteral(line));}return sb.length()==0?"empty":sb.toString();}
	private static String global(String name){MemoryData g=TTalk.globalData;synchronized(g){int i=g.nameList==null?-1:g.nameList.indexOf(name);return i<0?null:g.valueList.get(i);}}

	/** "k": a window, so the VM stays; "p": PaintRect 0,0,10,10 into the window whose title has 13 characters (the picture). */
	static byte[] windowXfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x206f,0x0004,0x2268,0x0002,0x2251,0x0c11,0x0070);a.branch(0x67,"paint"); // params[0]^^ = 'p'?
		a.w(0x42a7,0x42a7);a.peaPc("wrect");a.peaPc("title");
		a.w(0x3f3c,0x0100,0x3f3c,2,0x2f3c,0xffff,0xffff,0x4267,0x42a7,0xa913,0x588f); // NewWindow far from the card, kept
		a.w(0x4e75);
		a.label("paint");
		a.w(0x2478,0x09d6);                                     // MOVEA.L WindowList,A2
		a.label("loop");a.w(0x200a);a.branch(0x67,"done");
		a.w(0x266a,0x0086,0x200b);a.branch(0x67,"next");        // titleHandle
		a.w(0x2653,0x0c13,0x000d);a.branch(0x67,"found");       // length 13?
		a.label("next");a.w(0x246a,0x0090);a.branch(0x60,"loop");
		a.label("found");a.w(0x2f0a,0xa873);a.peaPc("prect");a.w(0xa8a2); // SetPort(w); PaintRect
		a.label("done");a.w(0x4e75);
		a.label("wrect");a.w(440,600,460,630);a.label("prect");a.w(0,0,10,10);a.label("title");a.pstr("K");
		return a.assemble();
	}
	static Toolbox68k keptToolbox(){java.util.List<Xcmd68k.Session> s=Xcmd68k.sessions();return s.size()==1?s.get(0).macApi.application():null;}

	/** HC J-2.3 measured: the stack window's record has goAwayFlag 0 and windowKind $1E, the message box 1 and 8 and the title "Message". */
	static void windowRecords(File dir) throws Exception {
		try{
			run(dir,"Win",windowXfcn(),"k");
			Toolbox68k tb=keptToolbox();check(tb!=null&&tb.cardWindow!=null,"the VM is kept with the card window");
			if(tb==null||tb.cardWindow==null)return;
			boolean card=false,msg=false;
			for(int r:tb.cardWindow.records()){int kind=tb.memory.readWord(r+108),goAway=tb.memory.readByte(r+112);String title=tb.cardWindow.title(r);
				if(kind==0x1e){card=true;check(goAway==0,"the stack window has no close box in its record");}
				if("Message".equals(title)){msg=true;check(kind==8&&goAway==1,"the message box: windowKind 8, goAwayFlag 1 ("+kind+","+goAway+")");}}
			check(card&&(msg||GMsg.msg==null),"the card window and the message box are in the list");
		}finally{Xcmd68k.stackClosing(null);}
	}

	/** A window of the picture command is in the WindowList (windoid: kind 8, goAwayFlag 1) and drawing into its port shows on it. */
	static void pictureWindowInWindowList(File dir) throws Exception {
		File png=new File(dir,"zzpicture.png");
		BufferedImage white=new BufferedImage(40,30,BufferedImage.TYPE_INT_RGB);java.awt.Graphics g=white.getGraphics();g.setColor(java.awt.Color.WHITE);g.fillRect(0,0,40,30);g.dispose();
		javax.imageio.ImageIO.write(white,"png",png);
		try{
			String r=NavigationTest.run("picture "+TTalk.quoteLiteral(png.getPath())+",\"file\",\"windoid\",true");
			OWindow w=null;synchronized(OWindow.list){for(OWindow o:OWindow.list)if(o.gpw!=null&&"zzpicture.png".equals(((GPictWindow)o.gpw).name))w=o;}
			check(w!=null,"the picture window opened: "+r);
			if(w==null)return;
			run(dir,"Win",windowXfcn(),"k");
			Toolbox68k tb=keptToolbox();if(tb==null||tb.cardWindow==null){check(false,"VM kept");return;}
			int found=0;
			for(int rec:tb.cardWindow.records())if("zzpicture.png".equals(tb.cardWindow.title(rec)))found=rec;
			check(found!=0,"the picture window is in the externals' WindowList");
			if(found!=0)check(tb.memory.readWord(found+108)==8&&tb.memory.readByte(found+112)==1&&tb.memory.readByte(found+110)==1,"a picture windoid: kind 8, visible, close box");
			check(tb.cardWindow.records().get(0)==found,"the windoid is the front window");
			run(dir,"Win",windowXfcn(),"p");
			Xcmd68k.pump();
			java.awt.Component glass=((GPictWindow)w.gpw).getGlassPane();
			check(glass instanceof CardViews68kSwing.PictureGlass&&((CardViews68kSwing.PictureGlass)glass).image!=null,"what the external painted into the picture's port shows on it");
			final GPictWindow gpw=(GPictWindow)w.gpw;
			NavigationTest.run("close window \"zzpicture.png\"");
			run(dir,"Win",windowXfcn(),"k");
			boolean gone=true;for(int rec:tb.cardWindow.records())if("zzpicture.png".equals(tb.cardWindow.title(rec)))gone=false;
			check(gone||gpw.isDisplayable(),"a closed picture window leaves the list");
		}finally{Xcmd68k.stackClosing(null);}
	}

	/** NewDialog (behind every window, visible) over the card before the external's first QuickDraw trap, then GetPort: the card goes
	 *  into screen memory under the dialog, and the dialog must not take it for its own drawing (Yennie's listDialog). */
	static byte[] dialogXfcn(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x7002,0xa122,0x2050,0x30bc,0xffff);               // NewHandle(2), (h)^ = -1: no items; handle in A0
		a.w(0x2c08);                                           // MOVE.L A0,D6
		a.w(0x42a7,0x42a7);a.peaPc("drect");a.peaPc("title");   // result, dStorage nil, &rect, title
		a.w(0x3f3c,0x0100,0x3f3c,1,0x42a7,0x4267,0x42a7,0x2f06,0xa97d,0x588f); // visible, dBoxProc, behind nil, no goAway, refCon 0, items; NewDialog
		a.peaPc("port");a.w(0xa874);                           // GetPort: the external's first QuickDraw trap
		a.w(0x4e75);
		a.label("port");a.l(0);a.label("drect");a.w(30,30,450,610);a.label("title");a.pstr("D");
		return a.assemble();
	}

	static void cardIsNoWindowsDrawing(File dir) throws Exception {
		try{
			run(dir,"Dlg",dialogXfcn());
			Toolbox68k tb=keptToolbox();if(tb==null){check(false,"the VM with the dialog is kept");return;}
			int record=0;for(WindowManager68k.Window w:tb.windows.order)if(w.width>200)record=w.record;
			MacAppHost.HostWindow hw=record==0?null:MacAppHost.of(tb).window(record);
			check(hw!=null&&hw.imageBase>0,"the dialog has a host window");
			if(hw==null||hw.imageBase<=0)return;
			MacAppHost.of(tb).adoptDeviceWrites(record);
			byte[] raw=tb.memory.raw();int bpp=hw.imageDepth/8,first=-1,odd=0;
			for(int y=12;y<hw.imageHeight-12;y++)for(int x=12;x<hw.imageWidth-12;x++){int o=hw.imageBase+y*hw.imageRowBytes+x*bpp,v=0;for(int i=0;i<bpp;i++)v=v<<8|(raw[o+i]&0xff);
				if(first<0)first=v;else if(v!=first)odd++;} // inside its frame
			if(System.getProperty("bas.dump")!=null){BufferedImage im=new BufferedImage(hw.imageWidth,hw.imageHeight,BufferedImage.TYPE_INT_RGB);
				for(int y=0;y<hw.imageHeight;y++)for(int x=0;x<hw.imageWidth;x++){int o=hw.imageBase+y*hw.imageRowBytes+x*bpp,v=0;for(int i=0;i<bpp;i++)v=v<<8|(raw[o+i]&0xff);im.setRGB(x,y,bpp==2?((v>>10&31)*8)<<16|((v>>5&31)*8)<<8|(v&31)*8:v&0xffffff);}
				javax.imageio.ImageIO.write(im,"png",new File(System.getProperty("bas.dump")));System.out.println("dialog "+hw.imageWidth+"x"+hw.imageHeight+" depth "+hw.imageDepth+" at "+hw.contentLeft+","+hw.contentTop);}
			check(odd==0,"the dialog's content stays its own (no card pixels adopted): "+odd+" pixels differ");
		}finally{Xcmd68k.stackClosing(null);}
	}

	// ------------------------------------------------------------------ helpers

	static OStack stackIn(File dir,String name){
		dir.mkdirs();
		OStack stack=new OStack(null);stack.file=new File(dir,"_stack.xml");stack.path=stack.file.getPath();stack.name=name;
		stack.legacyTextEncoding=StackTextEncoding.ROMAN;stack.width=16;stack.height=8;
		return stack;
	}
	static String run(File dir,String name,byte[] code,String... params) throws Exception {
		File f=new File(dir,"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,PCARD.pc.stack);
	}
	static String hex(byte[] b){StringBuilder sb=new StringBuilder();for(byte x:b)sb.append(String.format("%02X",x&0xff));return sb.toString();}
	@SuppressWarnings("unused") private static final java.nio.charset.Charset ASCII=StandardCharsets.US_ASCII;
}
