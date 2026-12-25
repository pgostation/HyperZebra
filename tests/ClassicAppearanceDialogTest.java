import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * What iTunes 2 (a classic PowerPC program on InterfaceLib/AppearanceLib) needs from the Toolbox: the Mac OS 8 Dialog
 * Manager calls (AppendDialogItemList, GetDialogItemAsControl, Move/SizeDialogItem, AutoSizeDialog) and 'dftb' fonts,
 * colour ports with pattern PixPats whose patData holds the pattern, extension files out of the program's resource chain
 * once their INITs ran (INIT 31 closes them), and window moves the host makes by itself redrawing the content.
 */
public final class ClassicAppearanceDialogTest {
	static int ostype(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.call("SetRect",r,left,top,right,bottom);return r;}
	static int[] readRect(PpcCarbonHarness h,int p) throws Exception {return new int[]{(short)h.readWord(p),(short)h.readWord(p+2),(short)h.readWord(p+4),(short)h.readWord(p+6)};}
	static int[] regionBox(PpcCarbonHarness h,int rgn) throws Exception {return readRect(h,h.readLong(rgn)+2);}

	/** A DITL item: handle placeholder, rectangle, type, data (padded to even length). */
	static void item(java.io.ByteArrayOutputStream out,int top,int left,int bottom,int right,int type,byte[] data){
		for(int i=0;i<4;i++)out.write(0);
		for(int v:new int[]{top,left,bottom,right}){out.write(v>>>8&0xff);out.write(v&0xff);}
		out.write(type);out.write(data.length);out.write(data,0,data.length);if((data.length&1)!=0)out.write(0);
	}
	static byte[] ditl(Object[]... items){
		java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();out.write(0);out.write(items.length-1);
		for(Object[] it:items)item(out,(Integer)it[0],(Integer)it[1],(Integer)it[2],(Integer)it[3],(Integer)it[4],((String)it[5]).getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		return out.toByteArray();
	}
	static ResourceFile68k.Resource res(String type,int id,byte[] data){return new ResourceFile68k.Resource(ResourceFile68k.fourcc(type),id,null,0,data);}

	public static void main(String[] args) throws Exception {
		List<ResourceFile68k.Resource> resources=new ArrayList<ResourceFile68k.Resource>();
		// DLOG 400: (40,40)-(240,340), documentProc, invisible, items DITL 400, no title
		resources.add(res("DLOG",400,new byte[]{0,40,0,40,0,(byte)240,1,84, 0,0, 0,0, 0,0, 0,0,0,0, 1,(byte)144, 0}));
		resources.add(res("DITL",400,ditl(new Object[]{10,10,30,80,4,"OK"},new Object[]{40,10,60,200,8+128,"Hello"})));
		// DLOG 402 with a 'dlgx' of kDialogFlagsUseControlHierarchy: the Dialog Manager makes its root control (MacMAME's main window asks for it)
		resources.add(res("DLOG",402,new byte[]{0,40,0,40,0,(byte)240,1,84, 0,0, 0,0, 0,0, 0,0,0,0, 1,(byte)144, 0}));
		resources.add(res("dlgx",402,new byte[]{0,0,0,0,0,2}));
		resources.add(res("DITL",401,ditl(new Object[]{70,10,86,200,8+128,"Appended text"})));
		// dftb 401: one entry - kControlUseFontMask|kControlUseJustMask, small system font (-2), teCenter (1), no name
		byte[] dftb=new byte[4+2+25];dftb[3]=1;dftb[5]=1;dftb[7]=0x41;dftb[8]=(byte)0xff;dftb[9]=(byte)0xfe;dftb[17]=1;
		resources.add(res("dftb",401,dftb));

		PpcCarbonHarness.run("Mac OS 8 dialog items",resources,h->{
			int d=h.call("GetNewDialog",400,0,-1);h.check("GetNewDialog",d!=0);
			h.eq("CountDITL",2,(short)h.call("CountDITL",d));
			int rootOut=h.alloc(4);
			h.eq("GetRootControl of a plain dialog",-30586,(short)h.call("GetRootControl",d,rootOut));
			int hd=h.call("GetNewDialog",402,0,-1);h.check("GetNewDialog with dlgx",hd!=0);
			h.eq("GetRootControl of a control hierarchy dialog",0,(short)h.call("GetRootControl",hd,rootOut));h.check("its root control",h.readLong(rootOut)!=0);
			h.eq("CreateRootControl on it",-30585,(short)h.call("CreateRootControl",hd,rootOut));
			h.eq("AppendDialogItemList",0,(short)h.call("AppendDialogItemList",d,401,0));
			h.eq("CountDITL after append",3,(short)h.call("CountDITL",d));
			h.eq("AppendDialogItemList of a missing DITL",-192,(short)h.call("AppendDialogItemList",d,999,0));
			int type=h.alloc(2),handle=h.alloc(4),box=h.alloc(8);
			h.call("GetDialogItem",d,3,type,handle,box);
			h.eq("appended item top",70,readRect(h,box)[0]);
			h.eq("appended text",8+128,h.readWord(type)&0xff);
			// 'dftb' 401 styles the appended static text: Geneva 10 (the small system font), centred
			DialogManager68k.Item appended=h.rt.toolbox.dialogs.item(d,3);
			h.check("dftb style applied",appended.textStyle!=null);
			h.eq("dftb size",10,appended.textStyle[3]);
			h.eq("dftb justification",1,appended.justification);
			h.check("item without dftb unstyled",h.rt.toolbox.dialogs.item(d,2).textStyle==null);
			int control=h.alloc(4);
			h.eq("GetDialogItemAsControl button",0,(short)h.call("GetDialogItemAsControl",d,1,control));
			h.check("button control",h.readLong(control)!=0);
			h.call("GetDialogItem",d,1,type,handle,box);h.eq("the item's control",h.readLong(handle),h.readLong(control));
			h.eq("GetDialogItemAsControl text",-30596,(short)h.call("GetDialogItemAsControl",d,2,control));h.eq("no control for text",0,h.readLong(control));
			h.eq("MoveDialogItem",0,(short)h.call("MoveDialogItem",d,2,50,100));
			h.call("GetDialogItem",d,2,type,handle,box);int[] r=readRect(h,box);
			h.eq("moved top",100,r[0]);h.eq("moved left",50,r[1]);h.eq("moved bottom",120,r[2]);h.eq("moved right",240,r[3]);
			h.eq("SizeDialogItem",0,(short)h.call("SizeDialogItem",d,2,100,30));
			h.call("GetDialogItem",d,2,type,handle,box);r=readRect(h,box);
			h.eq("sized bottom",130,r[2]);h.eq("sized right",150,r[3]);
			h.eq("MoveDialogItem of the button",0,(short)h.call("MoveDialogItem",d,1,200,150));
			h.eq("GetDialogItemAsControl again",0,(short)h.call("GetDialogItemAsControl",d,1,control));
			int ctl=h.readLong(h.readLong(control));h.eq("control moved (left)",200,(short)h.readWord(ctl+10));h.eq("control moved (top)",150,(short)h.readWord(ctl+8));
			// AutoSizeDialog: "Hello" needs one line of Chicago/Charcoal 12 in its 100-pixel box; the items below follow
			h.eq("AutoSizeDialog",0,(short)h.call("AutoSizeDialog",d));
			h.call("GetDialogItem",d,2,type,handle,box);r=readRect(h,box);
			h.check("auto-sized to one line ("+(r[2]-r[0])+")",r[2]-r[0]>=10&&r[2]-r[0]<=20);
			h.call("DisposeDialog",d);
		});

		PpcCarbonHarness.run("Pattern PixPats of a colour port",h->{
			int out=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,rect(h,50,50,250,350),out));int w=h.readLong(out);
			int port=h.call("GetWindowPort",w);h.call("SetPort",port);
			// OpenCPort's PixPats: bkPixPat (+32) white, pnPixPat (+58) and fillPixPat (+62) black, each with its pattern in patData
			int[] slots={32,58,62};int[] want={0,0xff,0xff};
			for(int i=0;i<3;i++){int pp=h.readLong(port+slots[i]);h.check("PixPat at +"+slots[i],pp!=0);int data=h.readLong(pp);
				h.eq("pattern type at +"+slots[i],0,h.readWord(data));int patData=h.readLong(data+6);h.check("patData at +"+slots[i],patData!=0);
				h.eq("patData byte at +"+slots[i],want[i],h.readByte(h.readLong(patData)+3));h.eq("pat1Data byte at +"+slots[i],want[i],h.readByte(data+23));}
			// what iTunes does around its drawing: take **(*bkPixPat)->patData, BackPat something else, BackPat the saved bytes back
			int gray=h.alloc(8);for(int i=0;i<8;i++)h.memory.writeByte(gray+i,(i&1)==0?0xaa:0x55);
			h.call("BackPat",gray);int data=h.readLong(h.readLong(port+32));
			h.eq("BackPat into patData",0x55,h.readByte(h.readLong(h.readLong(data+6))+1));h.eq("BackPat into pat1Data",0x55,h.readByte(data+21));
			int white=h.alloc(8);h.call("BackPat",white);h.eq("white again",0,h.readByte(h.readLong(h.readLong(data+6))+1));
			h.call("PenPat",gray);h.call("PenNormal");int pen=h.readLong(h.readLong(port+58));
			h.eq("PenNormal black patData",0xff,h.readByte(h.readLong(h.readLong(pen+6))+1));
			h.call("DisposeWindow",w);
		});

		PpcCarbonHarness.run("Extension files leave the resource chain",h->{
			File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
			File ext=new File(dir,"ExtensionWithThing");ext.delete();
			ResourceFile68k rf=new ResourceFile68k(ext);rf.add(res("thng",128,new byte[]{'P','R','E','F'}));rf.write();
			ResourceManager68k resources68k=h.rt.toolbox.resources;int app=h.call("CurResFile")&0xffff;
			int ref=resources68k.openFileNoChain(ext);h.check("opened",ref>0);resources68k.pin(ref);
			int thng=ostype("thng");
			h.check("searchable while the loader holds it",h.call("GetResource",thng,128)!=0);
			resources68k.initsStarting(ref);resources68k.initsDone(ref); // its INITs ran: INIT 31 closes the file
			h.eq("not in the program's chain",0,h.call("GetResource",thng,128));
			h.call("UseResFile",ref);h.check("found while current",h.call("Get1Resource",thng,128)!=0);h.call("UseResFile",app);
			// the program opens the file itself: searched again until it closes it
			h.eq("reopened: same file",ref,resources68k.openFile(ext));h.check("reopened: found",h.call("GetResource",thng,128)!=0);
			h.call("CloseResFile",ref);h.call("UseResFile",app);h.eq("closed again: out of reach",0,h.call("GetResource",thng,128));
			// an INIT that opens its own file keeps it where the program can see it
			File kept=new File(dir,"ExtensionKeepingItsFile");kept.delete();
			ResourceFile68k rk=new ResourceFile68k(kept);rk.add(res("thng",129,new byte[]{'K','E','E','P'}));rk.write();
			int keptRef=resources68k.openFileNoChain(kept);resources68k.pin(keptRef);
			resources68k.initsStarting(keptRef);resources68k.openFile(kept);h.call("UseResFile",app);resources68k.initsDone(keptRef);
			resources68k.extensionsLoaded(); // the loader's end: INIT-time opens sit below the application
			h.check("kept open by its INIT",h.call("GetResource",thng,129)!=0);
		});

		PpcCarbonHarness.run("Window moves the host makes",h->{
			int out=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,rect(h,60,60,160,260),out));int w=h.readLong(out);
			h.call("ShowWindow",w);WindowManager68k windows=h.rt.toolbox.windows;WindowManager68k.Window win=windows.window(w);
			int update=h.readLong(w+122);
			h.call("BeginUpdate",w);h.call("EndUpdate",w);h.check("no update pending",h.call("EmptyRgn",update)!=0);
			// a user drag within the screen: nothing to draw again
			windows.hostMoved(w,win.left+20+win.frameLeft,win.top+win.frameTop);
			h.check("drag on screen: no update",h.call("EmptyRgn",update)!=0);
			// the host puts the window somewhere by itself: the whole content is drawn again
			windows.hostPlaced(w,win.left-10+win.frameLeft,win.top+win.frameTop);
			int[] box=regionBox(h,update);
			h.eq("placed: update left",win.left,box[1]);h.eq("placed: update right",win.left+win.width,box[3]);
			h.eq("placed: update top",win.top,box[0]);h.eq("placed: update bottom",win.top+win.height,box[2]);
			h.call("BeginUpdate",w);h.call("EndUpdate",w);
			// dragged half off the screen's right edge and back: the part that was off the screen is exposed
			int[] screen=h.rt.toolbox.api.quickDraw().screenBounds();int oldLeft=win.left;
			windows.hostMoved(w,screen[3]-100+win.frameLeft,win.top+win.frameTop);
			h.call("BeginUpdate",w);h.call("EndUpdate",w);
			windows.hostMoved(w,oldLeft+win.frameLeft,win.top+win.frameTop);
			box=regionBox(h,update);
			h.check("exposed from off screen",h.call("EmptyRgn",update)==0);
			h.eq("exposed band starts at the old screen edge",oldLeft+100,box[1]);h.eq("exposed band ends at the content's right",oldLeft+win.width,box[3]);
			h.call("DisposeWindow",w);
		});
		// With the embedding hierarchy ('dlgx' kDialogFlagsUseControlHierarchy) the control under the mouse is the deepest:
		// iTunes' Preferences append each pane's check boxes inside the tab control, and every click hit the tabs instead.
		List<ResourceFile68k.Resource> embedding=new ArrayList<ResourceFile68k.Resource>();
		for(int id:new int[]{402,403})embedding.add(res("DLOG",id,new byte[]{0,40,0,40,0,(byte)240,1,84, 0,0, 0,0, 0,0, 0,0,0,0, 1,(byte)146, 0}));
		embedding.add(res("DITL",402,ditl(new Object[]{10,10,190,290,4,"Pane"},new Object[]{50,50,66,150,5,"Check"})));
		embedding.add(res("dlgx",402,new byte[]{0,0, 0,0,0,0x0f})); // version.w, flags.l
		// tab# 402: version 0, two tabs {icon 0, name, 6 reserved bytes}
		embedding.add(res("tab#",402,new byte[]{0,0,0,2, 0,0,3,'O','n','e',0,0,0,0,0,0, 0,0,3,'T','w','o',0,0,0,0,0,0}));
		PpcCarbonHarness.run("Items embedded in an earlier item",embedding,h->{
			int point=(58<<16)|60; // (v 58, h 60): inside both items
			int hierarchy=h.call("GetNewDialog",402,0,-1),flat=h.call("GetNewDialog",403,0,-1);
			h.eq("FindDialogItem with the hierarchy: the check box",1,(short)h.call("FindDialogItem",hierarchy,point));
			h.eq("FindDialogItem without it: the first item",0,(short)h.call("FindDialogItem",flat,point));
			h.eq("FindDialogItem outside the check box",0,(short)h.call("FindDialogItem",hierarchy,(100<<16)|200));
			// the tab control's initial value names its 'tab#' (CNTL 1340 in iTunes: value 1340, max 5): the CDEF reads it
			// before NewControl's clamp, else the tabs had no names
			int tabs=h.call("NewControl",hierarchy,rect(h,10,10,100,200),h.pstr(""),1,402,1,5,128,0);
			h.eq("tabs from tab# 402",2,(short)h.call("GetControlMaximum",tabs));h.eq("first tab selected",1,(short)h.call("GetControlValue",tabs));
			int slider=h.call("NewControl",hierarchy,rect(h,120,10,140,200),h.pstr(""),1,500,0,100,48,0);
			h.eq("a slider's value is still clamped",100,(short)h.call("GetControlValue",slider));
		});
		// CopyMask through a deep mask blends by the mask's darkness (black copies, white keeps, greys mix): iTunes draws its LCD
		// apple as a black picture through an antialiased grey mask - thresholded, it was a solid, jagged black apple.
		PpcCarbonHarness.run("CopyMask with a deep mask",h->{
			int[] base=new int[3],pm=new int[3];
			for(int i=0;i<3;i++){int gw=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",gw,32,rect(h,0,0,1,4),0,0,0));
				pm[i]=h.call("GetGWorldPixMap",h.readLong(gw));h.call("LockPixels",pm[i]);base[i]=h.call("GetPixBaseAddr",pm[i]);}
			int[] mask={0x000000,0x808080,0xffffff,0x404040};
			for(int x=0;x<4;x++){h.memory.writeLong(base[0]+x*4,0);h.memory.writeLong(base[1]+x*4,mask[x]);h.memory.writeLong(base[2]+x*4,0xffffff);}
			int r=rect(h,0,0,1,4);
			h.call("CopyMask",h.readLong(pm[0]),h.readLong(pm[1]),h.readLong(pm[2]),r,r,r);
			int[] want={0x00,0x80,0xff,0x40};
			for(int x=0;x<4;x++){int got=h.memory.readLong(base[2]+x*4)&0xff;h.check("deep mask pixel "+x+": want ~$"+Integer.toHexString(want[x])+" got $"+Integer.toHexString(got),Math.abs(got-want[x])<=2);}
		});
		// A list's scroll bar the program disposed of: its Handle goes to the next control, which LActivate must leave alone
		// (iTunes' search field was redrawn unclipped with its edit-text frame, and dimmed, at every LActivate)
		PpcCarbonHarness.run("List scroll bar disposed by the program",h->{
			int w=h.call("NewCWindow",0,rect(h,40,40,300,400),h.pstr("List"),1,0,-1,1,0);h.call("SetPort",w);
			int list=h.call("LNew",rect(h,10,10,110,150),rect(h,0,0,5,1),0,0,w,1,0,0,1);h.check("LNew",list!=0);
			int bar=h.readLong(h.readLong(list)+28);h.check("the list has a scroll bar",bar!=0);
			h.call("DisposeControl",bar);
			int field=h.call("NewControl",w,rect(h,150,10,166,150),h.pstr(""),1,0,0,0,272,0); // kControlEditTextProc
			h.call("LActivate",0,list);
			h.eq("the control made after the scroll bar is not dimmed by LActivate"+(field==bar?"":" (Handle not reused)"),0,(short)h.call("GetControlHilite",field)&0xff);
		});
		// Without a QuickTime extension the native Movie Toolbox serves the graphics importers: iTunes opens a 'grip'/'PNGf' for each PNG
		// resource, and a failed OpenADefaultComponent left its control without a GWorld (the program then crashed in its drawing loop).
		java.awt.image.BufferedImage png=new java.awt.image.BufferedImage(4,2,java.awt.image.BufferedImage.TYPE_INT_ARGB);
		int[] pngPixels={0xffff0000,0xff00ff00,0x800000ff,0x00000000,0xff112233,0xff445566,0xff778899,0xffaabbcc};
		for(int i=0;i<8;i++)png.setRGB(i%4,i/4,pngPixels[i]);
		java.io.ByteArrayOutputStream pngBytes=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(png,"png",pngBytes);
		List<ResourceFile68k.Resource> pngResources=new ArrayList<ResourceFile68k.Resource>();pngResources.add(res("PNGf",5000,pngBytes.toByteArray()));
		PpcCarbonHarness.run("Graphics importer for a PNG resource",pngResources,h->{
			int ci=h.alloc(4);
			h.eq("OpenADefaultComponent grip/PNGf",0,(short)h.call("OpenADefaultComponent",ostype("grip"),ostype("PNGf"),ci));h.check("an instance",h.readLong(ci)!=0);
			int importer=h.readLong(ci);
			int data=h.call("GetResource",ostype("PNGf"),5000);h.check("PNGf resource",data!=0);
			h.eq("SetDataHandle",0,h.call("GraphicsImportSetDataHandle",importer,data));
			int natural=h.alloc(8);h.eq("GetNaturalBounds",0,h.call("GraphicsImportGetNaturalBounds",importer,natural));
			int[] nb=readRect(h,natural);h.eq("natural width",4,nb[3]);h.eq("natural height",2,nb[2]);
			int gw=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",gw,32,rect(h,0,0,6,8),0,0,0));
			int pm=h.call("GetGWorldPixMap",h.readLong(gw));h.call("LockPixels",pm);int base=h.call("GetPixBaseAddr",pm),rowBytes=h.readWord(h.readLong(pm)+4)&0x3fff;
			h.eq("SetGWorld",0,h.call("GraphicsImportSetGWorld",importer,h.readLong(gw),0));
			h.eq("Draw",0,h.call("GraphicsImportDraw",importer));
			for(int i=0;i<8;i++){int got=h.memory.readLong(base+(i/4)*rowBytes+(i%4)*4);h.check("pixel "+i+": want $"+Integer.toHexString(pngPixels[i])+" got $"+Integer.toHexString(got),got==pngPixels[i]);}
			h.eq("SetBoundsRect",0,h.call("GraphicsImportSetBoundsRect",importer,rect(h,3,4,5,8)));
			h.eq("Draw into the bounds",0,h.call("GraphicsImportDraw",importer));
			h.check("image moved to the bounds rectangle",h.memory.readLong(base+3*rowBytes+4*4)==0xffff0000&&h.memory.readLong(base+4*rowBytes+4*4)==0xff112233);
			h.eq("SetDataHandle of zeros",0,h.call("GraphicsImportSetDataHandle",importer,h.call("NewHandleClear",16)));
			h.eq("no image in the data",-2014,h.call("GraphicsImportGetNaturalBounds",importer,natural));
			h.eq("CloseComponent",0,(short)h.call("CloseComponent",importer));
			// GetGraphicsImporterForFile finds the importer by the file's first bytes
			File file=File.createTempFile("importer",".dat");file.deleteOnExit();java.nio.file.Files.write(file.toPath(),pngBytes.toByteArray());
			int spec=h.alloc(70);h.rt.toolbox.files.fileManager.writeFSSpec(spec,file);int gi=h.alloc(4);
			h.eq("GetGraphicsImporterForFile",0,(short)h.call("GetGraphicsImporterForFile",spec,gi));h.check("importer for the file",h.readLong(gi)!=0);
			h.eq("natural bounds of the file",0,h.call("GraphicsImportGetNaturalBounds",h.readLong(gi),natural));h.eq("file image width",4,readRect(h,natural)[3]);
			h.call("CloseComponent",h.readLong(gi));
			java.nio.file.Files.write(file.toPath(),new byte[]{1,2,3,4,5,6,7,8});
			h.eq("GetGraphicsImporterForFile of unknown data",-2014,(short)h.call("GetGraphicsImporterForFile",spec,gi));
			// GetGraphicsImporterForDataRef with a bare handle reference: OS9Map hands every downloaded map tile over this way
			// (it failed with codecUnimpErr and the map stayed grey); the data decides the importer, as QuickTime validates them
			int handleRef=h.call("NewHandle",4);h.memory.writeLong(h.readLong(handleRef),data);
			h.eq("GetGraphicsImporterForDataRef hndl",0,(short)h.call("GetGraphicsImporterForDataRef",handleRef,ostype("hndl"),gi));
			h.eq("natural bounds through the handle reference",0,h.call("GraphicsImportGetNaturalBounds",h.readLong(gi),natural));h.eq("handle reference image width",4,readRect(h,natural)[3]);
			h.call("CloseComponent",h.readLong(gi));
			int pointerRef=h.call("NewHandle",8);h.memory.writeLong(h.readLong(pointerRef),h.readLong(data));h.memory.writeLong(h.readLong(pointerRef)+4,pngBytes.size());
			h.eq("GetGraphicsImporterForDataRefWithFlags ptr",0,(short)h.call("GetGraphicsImporterForDataRefWithFlags",pointerRef,ostype("ptr "),gi,0));
			h.eq("natural bounds through the pointer reference",0,h.call("GraphicsImportGetNaturalBounds",h.readLong(gi),natural));h.eq("pointer reference image height",2,readRect(h,natural)[2]);
			h.call("CloseComponent",h.readLong(gi));
			h.memory.writeLong(h.readLong(handleRef),h.call("NewHandleClear",16));
			h.eq("GetGraphicsImporterForDataRef of unknown data",-2014,(short)h.call("GetGraphicsImporterForDataRef",handleRef,ostype("hndl"),gi));
			h.eq("no importer left behind",0,h.readLong(gi));
			// a PICT file named and typed as PNG (MacBeat's skin: Star.png is a PICT): the data decides, the picture is played by DrawPicture
			java.awt.image.BufferedImage red=new java.awt.image.BufferedImage(3,2,java.awt.image.BufferedImage.TYPE_INT_RGB);
			for(int y=0;y<2;y++)for(int x=0;x<3;x++)red.setRGB(x,y,0xff0000);
			byte[] picture=HCResourceExport.pict(red),pictFile=new byte[512+picture.length];System.arraycopy(picture,0,pictFile,512,picture.length);
			File pict=File.createTempFile("importer",".png");pict.deleteOnExit();java.nio.file.Files.write(pict.toPath(),pictFile);
			h.rt.toolbox.files.fileManager.writeFSSpec(spec,pict);
			h.eq("GetGraphicsImporterForFile of a PICT called .png",0,(short)h.call("GetGraphicsImporterForFile",spec,gi));
			int pictImporter=h.readLong(gi);
			h.eq("GetBoundsRect of the PICT",0,h.call("GraphicsImportGetBoundsRect",pictImporter,natural));
			int[] pb=readRect(h,natural);h.eq("PICT width",3,pb[3]);h.eq("PICT height",2,pb[2]);
			for(int i=0;i<6*rowBytes/4;i++)h.memory.writeLong(base+i*4,0xff000000|0x00ff00); // green everywhere
			h.eq("SetGWorld for the PICT",0,h.call("GraphicsImportSetGWorld",pictImporter,h.readLong(gw),0));
			h.eq("Draw the PICT",0,h.call("GraphicsImportDraw",pictImporter));
			h.check("PICT drawn red at 0,0 and 2,1: $"+Integer.toHexString(h.memory.readLong(base)),(h.memory.readLong(base)&0xffffff)==0xff0000&&(h.memory.readLong(base+rowBytes+8)&0xffffff)==0xff0000);
			h.check("outside the picture left alone",(h.memory.readLong(base+3*4)&0xffffff)==0x00ff00&&(h.memory.readLong(base+2*rowBytes)&0xffffff)==0x00ff00);
			int pic=h.alloc(4);h.eq("GetAsPicture of the PICT",0,h.call("GraphicsImportGetAsPicture",pictImporter,pic));h.check("the picture itself",h.readLong(pic)!=0&&h.memory.readWord(h.readLong(h.readLong(pic))+8)==3);
			h.call("CloseComponent",pictImporter);
		});
		System.out.println("ClassicAppearanceDialogTest passed");
	}
}
