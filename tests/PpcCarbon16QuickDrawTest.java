/**
 * The CarbonLib 1.6 QuickDraw additions (PpcQuickDrawExtras) and Appearance extras (PpcAppearance) inside a headless Carbon
 * program: port-relative global/local conversion on a moved window, QDSwapPort, a GWorld over the caller's own buffer
 * (NewGWorldFromPtr: drawing shows up in the buffer, the buffer's pixels are read back, the buffer survives DisposeGWorld),
 * saved region bits put back through a mask, the port text and PixPat "Direct" accessors, the pattern origin, picture
 * recording suspended and resumed by SwapPortPicSaveHandle, GetPictureFromFile on a PICT file written here, theme fonts,
 * styles, variants, scenarios and sounds answering consistently, labels, the Finder's address, the desktop pattern round
 * trip and monitor desktop lists, and the screen-bits calls answering that saving is off.
 * Headless.
 */
public class PpcCarbon16QuickDrawTest {
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("qdappCarbon16QuickDraw",h->{
			int wr=rect(h,50,60,250,360);
			int w=h.call("NewCWindow",0,wr,h.pstr("QD"),1,0,-1,1,0);h.check("window",w!=0);
			int port=h.call("GetWindowPort",w);h.call("SetPortWindowPort",w);
			int rgb=h.alloc(6);

			// ---- an offscreen world over our own buffer
			int rowBytes=80,buf=h.alloc(rowBytes*8);h.memory.fill(buf,rowBytes*8,0);int slot=h.alloc(4);
			h.eq("NewGWorldFromPtr",0,(short)h.call("NewGWorldFromPtr",slot,32,rect(h,0,0,8,16),0,0,0,buf,rowBytes));
			int gw=h.readLong(slot);h.check("world",gw!=0);
			h.eq("its pixels are the buffer",buf,h.call("GetPixBaseAddr",h.call("GetGWorldPixMap",gw)));
			h.eq("its rowBytes are ours",rowBytes,h.readWord(h.readLong(h.call("GetGWorldPixMap",gw))+4)&0x3fff);
			h.call("SetGWorld",gw,0);color(h,rgb,0xff0000);h.call("RGBForeColor",rgb);
			h.call("PaintRect",rect(h,2,3,5,7));
			h.eq("PaintRect lands in the caller's buffer",0xff0000,h.readLong(buf+3*rowBytes+4*4)&0xffffff);
			h.eq("outside the rectangle untouched",0,h.readLong(buf)&0xffffff);
			h.memory.writeLong(buf+6*rowBytes+10*4,0xff0000ff);
			h.eq("the caller's writes are the world's pixels",0x0000ff,pixel(h,rgb,10,6));

			// ---- port-relative coordinates (another port current: the conversion still uses the port given)
			int pt=h.alloc(4);h.memory.writeLong(pt,0);
			h.eq("QDLocalToGlobalPoint returns its argument",pt,h.call("QDLocalToGlobalPoint",port,pt));
			h.eq("local (0,0) global v",50,sw(h,pt));h.eq("local (0,0) global h",60,sw(h,pt+2));
			h.eq("the current port is left alone",gw,h.call("GetQDGlobalsThePort"));
			h.call("QDGlobalToLocalPoint",port,pt);h.eq("and back v",0,sw(h,pt));h.eq("and back h",0,sw(h,pt+2));
			h.call("MoveWindow",w,100,120,0);
			int r=rect(h,0,0,10,20);
			h.eq("QDLocalToGlobalRect returns its argument",r,h.call("QDLocalToGlobalRect",port,r));
			h.eq("moved: top",120,sw(h,r));h.eq("moved: left",100,sw(h,r+2));h.eq("moved: bottom",130,sw(h,r+4));h.eq("moved: right",120,sw(h,r+6));
			h.call("QDGlobalToLocalRect",port,r);h.eq("rect back",0,sw(h,r));h.eq("rect back right",20,sw(h,r+6));
			int rgn=h.call("NewRgn");h.call("RectRgn",rgn,rect(h,5,6,15,26));
			h.eq("QDLocalToGlobalRegion returns its argument",rgn,h.call("QDLocalToGlobalRegion",port,rgn));
			int box=h.alloc(8);h.call("GetRegionBounds",rgn,box);h.eq("region moved top",125,sw(h,box));h.eq("region moved left",106,sw(h,box+2));
			h.call("QDGlobalToLocalRegion",port,rgn);h.call("GetRegionBounds",rgn,box);h.eq("region back",5,sw(h,box));
			int old=h.alloc(4);
			h.eq("QDSwapPort changes the port",1,h.call("QDSwapPort",port,old)&0xff);h.eq("the old port",gw,h.readLong(old));
			h.eq("QDSwapPort to the same port",0,h.call("QDSwapPort",port,old)&0xff);h.eq("now the window",port,h.readLong(old));
			h.call("DisposeGWorld",gw);h.check("the buffer stays the caller's",h.memory.isAllocated(buf));
			h.eq("still readable",0xff0000,h.readLong(buf+3*rowBytes+4*4)&0xffffff);
			h.eq("FourCC formats are not depths here",-157,(short)h.call("NewGWorldFromPtr",slot,fourcc("BGRA"),rect(h,0,0,8,16),0,0,0,buf,rowBytes));h.eq("no world",0,h.readLong(slot));
			h.eq("rowBytes too small",-50,(short)h.call("NewGWorldFromPtr",slot,32,rect(h,0,0,8,16),0,0,0,buf,16));

			// ---- saved region bits
			color(h,rgb,0xff0000);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,40,40));
			int saveRgn=h.call("NewRgn");h.call("RectRgn",saveRgn,rect(h,10,10,20,20));
			int bits=h.alloc(4);h.eq("QDSaveRegionBits",0,h.call("QDSaveRegionBits",saveRgn,bits));h.check("bits",h.readLong(bits)!=0);
			color(h,rgb,0x0000ff);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,0,0,40,40));
			h.eq("painted over",0x0000ff,pixel(h,rgb,15,15));
			int maskRgn=h.call("NewRgn");h.call("RectRgn",maskRgn,rect(h,10,10,15,20)); // only the top half back
			h.eq("QDRestoreRegionBits",0,h.call("QDRestoreRegionBits",maskRgn,h.readLong(bits)));
			h.eq("restored inside the mask",0xff0000,pixel(h,rgb,15,12));h.eq("not outside it",0x0000ff,pixel(h,rgb,15,17));h.eq("nor elsewhere",0x0000ff,pixel(h,rgb,30,30));
			h.eq("QDDisposeRegionBits",0,h.call("QDDisposeRegionBits",h.readLong(bits)));
			h.eq("disposed twice",-50,h.call("QDDisposeRegionBits",h.readLong(bits)));

			// ---- port text setters (with another port current)
			int other=h.call("CreateNewPort");h.call("SetPort",other);
			h.call("SetPortTextFont",port,4);h.call("SetPortTextFace",port,1);h.call("SetPortTextMode",port,2);h.call("SetPortTextSize",port,18);
			h.eq("SetPortTextFont",4,h.call("GetPortTextFont",port));h.eq("SetPortTextFace",1,h.call("GetPortTextFace",port)&0xff);
			h.eq("SetPortTextMode",2,h.call("GetPortTextMode",port));h.eq("SetPortTextSize",18,h.call("GetPortTextSize",port));
			h.eq("the current port kept its font",0,h.call("GetPortTextFont",other)&0xffff);
			h.call("SetPortWindowPort",w);

			// ---- PixPat Direct accessors: the port's own Handles, and drawing uses them
			int pp=h.call("NewPixPat");color(h,rgb,0x00ff00);h.call("MakeRGBPat",pp,rgb);
			h.call("SetPortPenPixPatDirect",port,pp);h.eq("GetPortPenPixPatDirect",pp,h.call("GetPortPenPixPatDirect",port));
			color(h,rgb,0);h.call("RGBForeColor",rgb);h.call("PaintRect",rect(h,50,50,60,60));
			h.eq("PaintRect draws with the pen PixPat set",0x00ff00,pixel(h,rgb,55,55));
			int bk=h.call("NewPixPat");h.call("SetPortBackPixPatDirect",port,bk);h.eq("GetPortBackPixPatDirect",bk,h.call("GetPortBackPixPatDirect",port));
			int fill=h.call("NewPixPat");h.call("SetPortFillPixPatDirect",port,fill);h.eq("SetPortFillPixPatDirect",fill,h.readLong(port+62));
			int white=h.alloc(8);h.call("BackPat",h.call("GetQDGlobalsWhite",white));

			// ---- pattern origin
			int pat=h.alloc(8);h.memory.fill(pat,8,0);h.memory.writeByte(pat,0x80); // one dot at (0,0) of each 8 x 8 cell
			color(h,rgb,0);h.call("RGBForeColor",rgb);color(h,rgb,0xffffff);h.call("RGBBackColor",rgb);
			h.call("PenPat",pat);h.call("PaintRect",rect(h,64,64,72,72));
			h.eq("dot at the cell's origin",0,pixel(h,rgb,64,64));h.eq("white beside it",0xffffff,pixel(h,rgb,65,64));
			int o=h.alloc(4);h.call("QDGetPatternOrigin",o);h.eq("pattern origin starts at 0",0,h.readLong(o));
			h.call("QDSetPatternOrigin",(2<<16)|3); // v 2, h 3
			h.call("QDGetPatternOrigin",o);h.eq("QDGetPatternOrigin v",2,sw(h,o));h.eq("QDGetPatternOrigin h",3,sw(h,o+2));
			h.call("PaintRect",rect(h,64,64,72,72));
			h.eq("the dot moved by the origin",0,pixel(h,rgb,64+5,64+6));h.eq("the old place is white",0xffffff,pixel(h,rgb,64,64));
			h.call("QDSetPatternOrigin",0);h.call("PenNormal");

			// ---- regions of the port
			h.eq("IsPortVisibleRegionEmpty",0,h.call("IsPortVisibleRegionEmpty",port)&0xff);
			h.eq("IsPortClipRegionEmpty",0,h.call("IsPortClipRegionEmpty",port)&0xff);
			int saveClip=h.call("NewRgn");h.call("GetPortClipRegion",port,saveClip);
			int clip=h.call("NewRgn");h.call("RectRgn",clip,rect(h,0,0,10,10));h.call("SetPortClipRegion",port,clip);
			int sect=h.call("NewRgn");h.call("RectRgn",sect,rect(h,5,5,20,20));h.call("SectRegionWithPortClipRegion",port,sect);
			h.call("GetRegionBounds",sect,box);h.eq("clip intersection bottom",10,sw(h,box+4));h.eq("clip intersection left",5,sw(h,box+2));
			h.call("SetEmptyRgn",clip);h.call("SetPortClipRegion",port,clip);h.eq("empty clip",1,h.call("IsPortClipRegionEmpty",port)&0xff);
			h.call("SetPortClipRegion",port,saveClip);
			h.call("RectRgn",sect,rect(h,-10,-10,5000,5000));h.call("SectRegionWithPortVisibleRegion",port,sect);h.call("GetRegionBounds",sect,box);h.eq("visible intersection",300,sw(h,box+6));
			h.eq("no printing reference",0,h.call("GetPortPrintingReference",port));
			h.call("SetPortPrintingReference",port,0x1234);h.eq("printing reference",0x1234,h.call("GetPortPrintingReference",port));

			// ---- picture recording suspended by SwapPortPicSaveHandle
			int frame=rect(h,0,0,100,100);
			int plain=h.call("OpenPicture",frame);h.call("PaintRect",rect(h,1,1,9,9));h.call("ClosePicture");
			int pic=h.call("OpenPicture",frame);h.call("PaintRect",rect(h,1,1,9,9));
			h.eq("SwapPortPicSaveHandle hands out the open picture",pic,h.call("SwapPortPicSaveHandle",port,0));
			h.eq("no picture being defined",0,h.call("IsPortPictureBeingDefined",port)&0xff);
			for(int i=0;i<5;i++)h.call("FrameOval",rect(h,10+i,10,40,40));
			h.eq("resumed",0,h.call("SwapPortPicSaveHandle",port,pic));
			h.eq("being defined again",1,h.call("IsPortPictureBeingDefined",port)&0xff);
			h.call("ClosePicture");
			h.eq("nothing drawn while suspended was recorded",h.call("GetHandleSize",plain),h.call("GetHandleSize",pic));
			h.eq("SwapPortPolySaveHandle with nothing open",0,h.call("SwapPortPolySaveHandle",port,0));

			// ---- GetPictureFromFile on a PICT file (512-byte header)
			int size=h.call("GetHandleSize",plain);int file=h.alloc(512+size);h.memory.fill(file,512,0);h.memory.copy(h.readLong(plain),file+512,size);
			int spec=specOf(h,"qdapp test.pict");h.call("FSpDelete",spec);
			h.eq("FSpCreate",0,(short)h.call("FSpCreate",spec,fourcc("ttxt"),fourcc("PICT"),0));
			int ref=h.alloc(4),count=h.alloc(4);h.eq("FSpOpenDF",0,(short)h.call("FSpOpenDF",spec,3,ref));
			h.memory.writeLong(count,512+size);h.eq("FSWrite",0,(short)h.call("FSWrite",(short)h.readWord(ref),count,file));h.call("FSClose",(short)h.readWord(ref));
			int picOut=h.alloc(4);
			h.eq("GetPictureFromFile",0,(short)h.call("GetPictureFromFile",spec,picOut));
			int got=h.readLong(picOut);h.check("a picture",got!=0&&h.call("GetHandleSize",got)>10); // (PICT files are kept as PNG on the host and come back re-encoded)
			h.eq("the picture's frame",h.readLong(h.readLong(plain)+6),h.readLong(h.readLong(got)+6));
			color(h,rgb,0xffffff);h.call("RGBBackColor",rgb);h.call("EraseRect",frame);h.call("DrawPicture",got,frame);h.eq("it draws what was recorded",0,pixel(h,rgb,5,5));h.eq("and only that",0xffffff,pixel(h,rgb,20,20));
			h.eq("a PICT file can be a desktop picture",1,h.call("FileContainsPossibleDesktopPicture",spec)&0xff);
			int text=specOf(h,"qdapp test.txt");h.call("FSpDelete",text);h.call("FSpCreate",text,fourcc("ttxt"),fourcc("TEXT"),0);
			h.call("FSpOpenDF",text,3,ref);h.memory.writeLong(count,5);h.call("FSWrite",(short)h.readWord(ref),count,h.cstr("hello"));h.call("FSClose",(short)h.readWord(ref));
			h.eq("a text file cannot",0,h.call("FileContainsPossibleDesktopPicture",text)&0xff);
			h.eq("GetPictureFromFile of a text file",-50,(short)h.call("GetPictureFromFile",text,picOut));h.eq("no picture",0,h.readLong(picOut));

			// ---- screen bits: saving is off
			h.eq("IsScreenBitSavingEnabled",0,h.call("IsScreenBitSavingEnabled")&0xff);
			int sref=h.alloc(4);h.memory.writeLong(sref,-1);
			h.eq("SaveScreenBits",-4,(short)h.call("SaveScreenBits",rect(h,0,0,10,10),sref));h.eq("no saved bits",0,h.readLong(sref));
			h.eq("GetSavedScreenBitsRepresentativePixMap",0,h.call("GetSavedScreenBitsRepresentativePixMap",0));

			appearance(h,spec,rgb,port);
			h.call("FSpDelete",spec);h.call("FSpDelete",text);
		});
		System.exit(0);
	}

	static void appearance(PpcCarbonHarness h,int pictSpec,int rgb,int port) throws Exception {
		// ---- theme fonts: Set...Font, GetThemeFont and GetTheme agree
		int name=h.alloc(256),sz=h.alloc(2),st=h.alloc(2);
		h.eq("GetSystemFont",0,h.call("GetSystemFont",name));String system=h.readP(name);
		h.call("GetThemeFont",0,-1,name,sz,st);h.eq("GetThemeFont agrees",system,h.readP(name));
		h.eq("SetSystemFont Geneva",0,h.call("SetSystemFont",h.pstr("Geneva")));
		h.call("GetSystemFont",name);h.eq("GetSystemFont after",  "Geneva",h.readP(name));
		h.call("GetThemeFont",0,-1,name,sz,st);h.eq("GetThemeFont system",  "Geneva",h.readP(name));h.eq("size",12,h.readWord(sz));
		h.call("GetThemeFont",104,-1,name,sz,st);h.eq("window titles use it","Geneva",h.readP(name));
		h.eq("a font that is not installed",-50,h.call("SetSystemFont",h.pstr("No Such Font")));
		h.eq("SetViewsFont",0,h.call("SetViewsFont",h.pstr("Geneva"),14));
		h.call("GetViewsFont",name,sz);h.eq("GetViewsFont","Geneva",h.readP(name));h.eq("views size",14,h.readWord(sz));
		h.call("GetThemeFont",3,-1,name,sz,st);h.eq("GetThemeFont views size",14,h.readWord(sz));
		int coll=h.call("NewCollection");h.eq("GetTheme",0,(short)h.call("GetTheme",coll));
		h.eq("collection: lgsf","Geneva",item(h,coll,"lgsf"));
		h.eq("SetThemeFontSmoothing",0,h.call("SetThemeFontSmoothing",1));h.call("GetThemeFontSmoothing",st);h.eq("GetThemeFontSmoothing",1,h.readByte(st));

		// ---- styles follow the setters
		h.eq("SetThemeScrollBarThumbStyle",0,h.call("SetThemeScrollBarThumbStyle",1));
		h.call("GetThemeScrollBarThumbStyle",st);h.eq("GetThemeScrollBarThumbStyle",1,h.readWord(st));
		h.eq("a style that does not exist",-50,h.call("SetThemeScrollBarArrowStyle",5));
		h.call("SetThemeCheckBoxStyle",0);h.call("GetThemeCheckBoxStyle",st);h.eq("GetThemeCheckBoxStyle",0,h.readWord(st));
		color(h,rgb,0x336699);h.eq("SetHighlightColor",0,h.call("SetHighlightColor",rgb));
		int hl=h.alloc(6);h.call("GetPortHiliteColor",port,hl);h.eq("hilite colour",0x3333,h.readWord(hl));

		// ---- variants, scenarios
		h.eq("CountThemeVariants",1,h.call("CountThemeVariants"));
		h.eq("GetIndThemeVariant",0,h.call("GetIndThemeVariant",1,name));String variant=h.readP(name);h.check("a variant name",!variant.isEmpty());
		int idx=h.alloc(2);h.eq("GetThemeVariantByName",0,h.call("GetThemeVariantByName",h.pstr(variant),idx));h.eq("its index",1,h.readWord(idx));
		h.eq("an unknown variant",-50,h.call("GetIndThemeVariant",2,name));
		h.eq("no user scenario yet",-43,h.call("GetUserScenarioFileName",name));
		h.eq("SaveUserScenario",0,h.call("SaveUserScenario",h.pstr("Mine")));
		h.eq("GetUserScenarioFileName",0,h.call("GetUserScenarioFileName",name));h.eq("its name","Mine",h.readP(name));
		final int[] seen={0};
		int iter=h.rt.nativeVector("qdappScenarioIterator",(r,c)->{seen[0]++;r.ret(1);});
		h.eq("IterateThemeScenarios",0,h.call("IterateThemeScenarios",iter,0));h.eq("the built-in one and ours",2,seen[0]);
		int scen=h.call("NewCollection");int hcol=h.alloc(6);color(h,hcol,0xcc3300);
		h.call("AddCollectionItem",scen,fourcc("hcol"),0,6,hcol);h.call("AddCollectionItem",scen,fourcc("smsf"),0,7,h.pstr("Geneva"));
		h.eq("SetScenario",0,h.call("SetScenario",scen));
		h.call("GetPortHiliteColor",port,hl);h.eq("the scenario's highlight colour",0xcccc,h.readWord(hl));
		h.call("GetSmallSystemFont",name);h.eq("the scenario's small font","Geneva",h.readP(name));
		h.eq("DeleteUserScenario",0,h.call("DeleteUserScenario",h.pstr("Mine")));h.eq("gone",-43,h.call("DeleteUserScenario",h.pstr("Mine")));

		// ---- sounds: no sound track, so off whatever the preference
		h.eq("SetThemeSoundsEnabled",0,h.call("SetThemeSoundsEnabled",1));h.eq("AreThemeSoundsEnabled",0,h.call("AreThemeSoundsEnabled")&0xff);
		int mask=h.alloc(4);h.call("SetThemeSoundMask",0x0f0f);h.call("GetThemeSoundMask",mask);h.eq("sound mask",0x0f0f,h.readLong(mask));
		h.eq("PlayThemeControlSound",0,h.call("PlayThemeControlSound",1));

		// ---- misc
		int idOut=h.alloc(4);h.eq("CopyThemeIdentifier",0,h.call("CopyThemeIdentifier",idOut));h.eq("identifier","com.apple.theme.appearance.platinum",h.text(h.readLong(idOut)));
		h.eq("IsThemeCreditDialogAvailable",0,h.call("IsThemeCreditDialogAvailable")&0xff);
		int ctx=h.alloc(4);h.eq("CreateThemeDrawingContextForPort",0,h.call("CreateThemeDrawingContextForPort",port,ctx));
		h.eq("DisposeThemeDrawingContext",0,h.call("DisposeThemeDrawingContext",h.readLong(ctx)));h.eq("twice",-50,h.call("DisposeThemeDrawingContext",h.readLong(ctx)));
		color(h,rgb,0x123456);h.eq("SetLabel",0,(short)h.call("SetLabel",3,rgb,h.pstr("Urgent")));
		int lc=h.alloc(6);h.eq("GetLabel",0,(short)h.call("GetLabel",3,lc,name));h.eq("label name","Urgent",h.readP(name));h.eq("label colour",0x1212,h.readWord(lc));
		int desc=h.alloc(8);int e=(short)h.call("GetFinderAddress",desc);
		h.check("GetFinderAddress "+e,e==0||e==-600);if(e==0)h.eq("a process address",fourcc("psn "),h.readLong(desc));
		int dev=h.alloc(4);h.eq("GetIconDevice",0,h.call("GetIconDevice",dev));h.eq("the main device",h.call("GetMainDevice"),h.readLong(dev));

		// ---- desktop pattern round trip
		int pp=h.call("NewPixPat");color(h,rgb,0x4080c0);h.call("MakeRGBPat",pp,rgb);
		h.eq("SetDesktopPattern",0,h.call("SetDesktopPattern",pp));
		h.check("GetDesktopPixPat",h.call("GetDesktopPixPat")!=0);
		int out=h.alloc(4);h.eq("GetDesktopPattern",0,h.call("GetDesktopPattern",out));int copy=h.readLong(out);
		h.check("a copy",copy!=0&&copy!=pp);h.eq("an RGB pattern",2,h.readWord(h.readLong(copy)));
		h.call("PenPixPat",copy);h.call("PaintRect",rect(h,80,80,90,90));h.eq("it paints the colour",0x4080c0,pixel(h,rgb,85,85));h.call("PenNormal");
		int pat=h.alloc(8);for(int i=0;i<8;i++)h.memory.writeByte(pat+i,i%2==0?0x11:0x44);h.call("PenPat",pat);
		h.eq("SetDesktopPattern of a pattern",0,h.call("SetDesktopPattern",h.call("GetPortPenPixPatDirect",port)));
		h.eq("DeskPattern follows",0x11441144,h.readLong(0xa3c));h.call("PenNormal");

		// ---- monitor desktop lists
		int list=h.alloc(4);h.eq("GetCurrentMonitorDesktopList",0,h.call("GetCurrentMonitorDesktopList",list));
		int l=h.readLong(list);h.check("records",h.call("CountMonitorDesktopRecordsInList",l)>=1);
		int recp=h.alloc(4);h.eq("GetMonitorDesktopRecordFromList",0,h.call("GetMonitorDesktopRecordFromList",l,1,recp));int rec=h.readLong(recp);
		h.eq("no picture",0,h.call("MonitorDesktopHasPicture",rec)&0xff);
		h.eq("SetMonitorDesktopToFile",0,h.call("SetMonitorDesktopToFile",rec,pictSpec));h.eq("a picture",1,h.call("MonitorDesktopHasPicture",rec)&0xff);
		h.call("SetMonitorDesktopAlignment",rec,2);int al=h.alloc(4);h.call("GetMonitorDesktopAlignment",rec,al);h.eq("alignment",2,h.readLong(al));
		int spec2=h.alloc(70);h.eq("CopyMonitorDesktopFile",0,h.call("CopyMonitorDesktopFile",rec,spec2));h.eq("the file",h.readP(pictSpec+6),h.readP(spec2+6));
		h.eq("SetMonitorDesktopRecordFromList",0,h.call("SetMonitorDesktopRecordFromList",l,1,rec));
		h.eq("SetCurrentMonitorDesktopList",0,h.call("SetCurrentMonitorDesktopList",l));
		int list0dev=h.call("GetDeviceList");int spec3=h.alloc(70);
		h.eq("GetDesktopPictureForDevice",0,h.call("GetDesktopPictureForDevice",list0dev,spec3));h.eq("the device's picture",h.readP(pictSpec+6),h.readP(spec3+6));
		h.eq("DisposeMonitorDesktopList",0,h.call("DisposeMonitorDesktopList",l));h.eq("twice",-50,h.call("DisposeMonitorDesktopList",l));
	}

	static String item(PpcCarbonHarness h,int coll,String tag) throws Exception {int size=h.alloc(4),buf=h.alloc(256);h.memory.writeLong(size,256);h.call("GetCollectionItem",coll,fourcc(tag),0,size,buf);return h.readP(buf);}
	static int specOf(PpcCarbonHarness h,String name) throws Exception {int spec=h.alloc(80);h.call("FSMakeFSSpec",0,0,h.pstr(name),spec);return spec;}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;}
	static int sw(PpcCarbonHarness h,int p) throws Exception {return (short)h.readWord(p);}
	static void color(PpcCarbonHarness h,int p,int rgb) throws Exception {h.memory.writeWord(p,(rgb>>>16&255)*0x101);h.memory.writeWord(p+2,(rgb>>>8&255)*0x101);h.memory.writeWord(p+4,(rgb&255)*0x101);}
	/** The pixel at local (x, y) of the current port as 0xRRGGBB (GetCPixel). */
	static int pixel(PpcCarbonHarness h,int rgb,int x,int y) throws Exception {h.call("GetCPixel",x,y,rgb);return (h.readWord(rgb)>>>8)<<16|(h.readWord(rgb+2)>>>8)<<8|(h.readWord(rgb+4)>>>8);}
}
