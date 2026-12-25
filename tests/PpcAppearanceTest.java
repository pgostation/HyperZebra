import java.io.File;

/**
 * CarbonLib's Appearance drawing calls (PpcAppearance, AppearanceManager68k.Platinum) and Icon Services ($AA75,
 * IconServices68k, reached through the Toolbox bridge) inside a headless Carbon program: theme buttons, tabs, window
 * frames and tracks draw into a window and call the program's label/title procs, their geometry and hit tests agree,
 * theme cursors set, and IconRefs are counted, plotted, converted to icon families and suites, and found for files.
 */
public class PpcAppearanceTest {
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Appearance",h->{
			int wr=h.alloc(8);h.call("SetRect",wr,20,40,520,440);
			int w=h.call("NewCWindow",0,wr,h.pstr("Theme"),1,0,-1,1,0);
			h.check("window",w!=0);
			h.call("SetPortWindowPort",w);
			int rgb=h.alloc(6);

			// ---- DrawThemeButton: a default push button with a label proc
			int bounds=rect(h,20,20,40,120);int info=h.alloc(8);h.memory.writeLong(info,1);h.memory.writeWord(info+4,0);h.memory.writeWord(info+6,1); // active, off, default
			int before=pixel(h,rgb,70,30);
			final int[] labelCalls={0,0,0};
			int labelTv=h.rt.nativeVector("TestLabel",(r,c)->{labelCalls[0]++;labelCalls[1]=r.arg(0);labelCalls[2]=r.arg(1);});
			int labelUpp=h.call("NewThemeButtonDrawUPP",labelTv);
			h.eq("DrawThemeButton",0,h.call("DrawThemeButton",bounds,0,info,0,0,labelUpp,1234));
			h.check("button face drawn",pixel(h,rgb,70,30)!=before);
			h.check("default ring drawn",pixel(h,rgb,70,18)!=0xffffff);
			h.eq("label proc called",1,labelCalls[0]);h.eq("label proc kind",0,labelCalls[2]);
			int out=h.alloc(8);
			h.eq("GetThemeButtonContentBounds",0,h.call("GetThemeButtonContentBounds",bounds,0,info,out));
			h.check("content inside the button",sw(h,out)>=20&&sw(h,out+2)>=20&&sw(h,out+4)<=40&&sw(h,out+6)<=120&&sw(h,out+4)>sw(h,out)&&sw(h,out+6)>sw(h,out+2));
			h.check("label rect = content",labelCalls[1]!=0);
			h.eq("GetThemeButtonBackgroundBounds",0,h.call("GetThemeButtonBackgroundBounds",bounds,0,info,out));
			h.eq("default ring outset",16,sw(h,out));
			int cb=rect(h,50,20,66,160);h.memory.writeWord(info+4,1);h.memory.writeWord(info+6,0);
			h.eq("check box content",0,h.call("GetThemeButtonContentBounds",cb,1,info,out));
			h.check("check box label right of the box",sw(h,out+2)>=20+12);
			int beforeBox=pixel(h,rgb,26,58);
			h.eq("DrawThemeButton check box",0,h.call("DrawThemeButton",cb,1,info,0,0,0,0));
			h.check("check box drawn",pixel(h,rgb,26,58)!=beforeBox||pixel(h,rgb,20,58)!=0xffffff);
			int rgn=h.call("NewRgn");
			h.eq("GetThemeButtonRegion",0,h.call("GetThemeButtonRegion",bounds,0,info,rgn));
			h.eq("EmptyRgn",0,h.call("EmptyRgn",rgn)&0xff);

			// ---- tabs
			int tabRect=rect(h,80,20,101,100),pane=rect(h,98,10,160,200);
			int beforePane=pixel(h,rgb,100,130);
			h.eq("DrawThemeTabPane",0,h.call("DrawThemeTabPane",pane,1));
			h.check("tab pane drawn",pixel(h,rgb,100,130)!=beforePane);
			final int[] tabCalls={0};int tabUpp=h.call("NewThemeTabTitleDrawUPP",h.rt.nativeVector("TestTab",(r,c)->tabCalls[0]++));
			int beforeTab=pixel(h,rgb,60,90);
			h.eq("DrawThemeTab",0,h.call("DrawThemeTab",tabRect,3,0,tabUpp,0));
			h.check("tab drawn",pixel(h,rgb,60,90)!=beforeTab);h.eq("tab title proc",1,tabCalls[0]);
			h.eq("GetThemeTabRegion",0,h.call("GetThemeTabRegion",tabRect,3,0,rgn));

			// ---- window frame and regions
			int content=rect(h,200,30,280,230);int metrics=h.alloc(12);h.memory.writeWord(metrics,12);h.memory.writeWord(metrics+2,12);h.memory.writeWord(metrics+4,60);
			int attributes=0x20|0x18|0x40|0x80|0x01; // close, full zoom, collapse, title, grow
			final int[] titleCalls={0};int titleUpp=h.call("NewWindowTitleDrawingUPP",h.rt.nativeVector("TestTitle",(r,c)->titleCalls[0]++));
			int beforeTitle=pixel(h,rgb,130,190),beforeContent=pixel(h,rgb,130,240);
			h.eq("DrawThemeWindowFrame",0,h.call("DrawThemeWindowFrame",0,content,1,metrics,attributes,titleUpp,0));
			h.check("title bar drawn",pixel(h,rgb,130,190)!=beforeTitle);
			h.eq("content left alone",beforeContent,pixel(h,rgb,130,240));
			h.eq("title proc",1,titleCalls[0]);
			h.eq("GetThemeWindowRegion close box",0,h.call("GetThemeWindowRegion",0,content,1,metrics,attributes,2,rgn));
			h.eq("close box not empty",0,h.call("EmptyRgn",rgn)&0xff);
			int box=h.memory.readLong(rgn)+2;int cv=(sw(h,box)+sw(h,box+4))/2,chh=(sw(h,box+2)+sw(h,box+6))/2;
			int code=h.alloc(2);
			h.eq("GetThemeWindowRegionHit close",1,h.call("GetThemeWindowRegionHit",0,content,1,metrics,attributes,cv<<16|chh,code));
			h.eq("hit close box",2,h.readWord(code));
			h.eq("GetThemeWindowRegionHit content",1,h.call("GetThemeWindowRegionHit",0,content,1,metrics,attributes,240<<16|100,code));
			h.eq("hit content",33,h.readWord(code));
			h.eq("GetThemeWindowRegionHit outside",0,h.call("GetThemeWindowRegionHit",0,content,1,metrics,attributes,5<<16|5,code));
			h.eq("GetThemeWindowRegion structure",0,h.call("GetThemeWindowRegion",0,content,1,metrics,attributes,32,rgn));
			h.eq("structure top",200-22,sw(h,h.memory.readLong(rgn)+2));
			h.eq("DrawThemeTitleBarWidget",0,h.call("DrawThemeTitleBarWidget",0,content,2,metrics,attributes,1));

			// ---- a scroll bar track
			int track=h.alloc(36);h.memory.writeWord(track,0);h.memory.writeWord(track+2,20);h.memory.writeWord(track+4,300);h.memory.writeWord(track+6,180);h.memory.writeWord(track+8,316);
			h.memory.writeLong(track+10,0);h.memory.writeLong(track+14,100);h.memory.writeLong(track+18,50);h.memory.writeWord(track+26,4);h.memory.writeByte(track+28,0); // vertical, show thumb, active
			int beforeTrack=pixel(h,rgb,308,100);
			h.eq("DrawThemeTrack",0,h.call("DrawThemeTrack",track,0,0,0));
			h.check("track drawn",pixel(h,rgb,308,100)!=beforeTrack);
			int part=h.alloc(2);
			h.eq("HitTestThemeTrack up arrow",1,h.call("HitTestThemeTrack",track,25<<16|308,part));h.eq("up arrow part",20,h.readWord(part));
			h.eq("HitTestThemeTrack thumb",1,h.call("HitTestThemeTrack",track,100<<16|308,part));h.eq("thumb part",129,h.readWord(part));
			h.eq("HitTestThemeTrack page down",1,h.call("HitTestThemeTrack",track,150<<16|308,part));h.eq("page down part",23,h.readWord(part));
			int rel=h.alloc(4),val=h.alloc(4);
			h.eq("GetThemeTrackThumbPositionFromOffset",0,h.call("GetThemeTrackThumbPositionFromOffset",track,0,rel));
			h.eq("GetThemeTrackLiveValue",0,h.call("GetThemeTrackLiveValue",track,h.readLong(rel),val));
			h.eq("live value round trip",50,h.readLong(val));
			h.eq("GetThemeTrackBounds",0,h.call("GetThemeTrackBounds",track,out));h.eq("track below the arrow",36,sw(h,out));
			h.eq("GetThemeTrackThumbRgn",0,h.call("GetThemeTrackThumbRgn",track,rgn));h.eq("thumb region",0,h.call("EmptyRgn",rgn)&0xff);
			h.eq("DrawThemeScrollBarArrows",0,h.call("DrawThemeScrollBarArrows",rect(h,290,20,306,200),0,0,1,out));h.eq("arrow track left",36,sw(h,out+2));
			h.eq("DrawThemePopupArrow",0,h.call("DrawThemePopupArrow",rect(h,10,300,20,320),1,1,1,0,0));
			h.eq("DrawThemeChasingArrows",0,h.call("DrawThemeChasingArrows",rect(h,10,330,26,346),3,1,0,0));

			// ---- cursors, fonts, metrics, state
			h.eq("SetThemeCursor I-beam",0,h.call("SetThemeCursor",4));
			h.eq("SetThemeCursor pointing hand",0,h.call("SetThemeCursor",10));
			h.eq("SetAnimatedThemeCursor watch",0,h.call("SetAnimatedThemeCursor",7,3));
			h.eq("SetAnimatedThemeCursor spinning",0,h.call("SetAnimatedThemeCursor",14,1));
			h.eq("SetThemeCursor bad index",-30565,(short)h.call("SetThemeCursor",99));
			h.eq("UseThemeFont",0,h.call("UseThemeFont",1,0));
			int metric=h.alloc(4);h.eq("GetThemeMetric",0,h.call("GetThemeMetric",0,metric));h.eq("scroll bar width",16,h.readLong(metric));
			int state=h.alloc(4);h.eq("GetThemeDrawingState",0,h.call("GetThemeDrawingState",state));
			h.eq("NormalizeThemeDrawingState",0,h.call("NormalizeThemeDrawingState"));
			h.eq("SetThemeDrawingState",0,h.call("SetThemeDrawingState",h.readLong(state),1));
			h.eq("ApplyThemeBackground",0,h.call("ApplyThemeBackground",2,bounds,1,32,1));
			h.eq("IsValidAppearanceFileType",1,h.call("IsValidAppearanceFileType",fourcc("thme"))&0xff);
			int style=h.alloc(2);h.eq("GetThemeCheckBoxStyle",0,h.call("GetThemeCheckBoxStyle",style));
			h.eq("GetThemeBrushAsColor white",0,h.call("GetThemeBrushAsColor",-2,32,1,rgb));h.eq("kThemeBrushWhite",0xffff,h.readWord(rgb));
			h.eq("IterateThemes",0,h.call("IterateThemes",h.call("NewThemeIteratorUPP",h.rt.nativeVector("TestThemes",(r,c)->r.ret(1))),0));

			// ---- the menu primitives of AppearanceDispatch ($AA74, through the Toolbox bridge): the item proc is called back through Mixed Mode
			int menuRect=rect(h,230,300,330,420),itemRect=rect(h,250,301,268,419);
			h.eq("DrawThemeMenuBackground",0,h.call("DrawThemeMenuBackground",menuRect,0));
			final int[] itemCalls={0,0};int itemUpp=h.call("NewMenuItemDrawingUPP",h.rt.nativeVector("TestItem",(r,c)->{itemCalls[0]++;itemCalls[1]=r.arg(3);}));
			int beforeItem=pixel(h,rgb,360,260);
			h.eq("DrawThemeMenuItem",0,h.call("DrawThemeMenuItem",menuRect,itemRect,230,330,1,0,itemUpp,77));
			h.check("selected item drawn",pixel(h,rgb,360,260)!=beforeItem);
			h.eq("menu item proc",1,itemCalls[0]);h.eq("menu item proc data",77,itemCalls[1]);
			h.eq("DrawThemeMenuSeparator",0,h.call("DrawThemeMenuSeparator",rect(h,280,301,290,419)));
			int extra=h.alloc(4);h.eq("GetThemeMenuItemExtra",0,h.call("GetThemeMenuItemExtra",0,extra,extra+2));
			h.eq("GetThemeAccentColors",-30564,h.call("GetThemeAccentColors",extra));

			// ---- Icon Services
			int refp=h.alloc(4);
			h.eq("GetIconRef folder",0,(short)h.call("GetIconRef",0,fourcc("macs"),fourcc("fldr"),refp));
			int folder=h.readLong(refp);h.check("folder IconRef",folder!=0);
			h.eq("IsValidIconRef",1,h.call("IsValidIconRef",folder)&0xff);
			int owners=h.alloc(2);
			h.eq("GetIconRefOwners",0,(short)h.call("GetIconRefOwners",folder,owners));h.eq("one owner",1,h.readWord(owners));
			h.eq("AcquireIconRef",0,(short)h.call("AcquireIconRef",folder));
			h.eq("GetIconRef again",0,(short)h.call("GetIconRef",0,fourcc("macs"),fourcc("fldr"),refp));h.eq("same IconRef",folder,h.readLong(refp));
			h.call("GetIconRefOwners",folder,owners);h.eq("three owners",3,h.readWord(owners));
			h.eq("ReleaseIconRef",0,(short)h.call("ReleaseIconRef",folder));h.call("ReleaseIconRef",folder);
			h.call("GetIconRefOwners",folder,owners);h.eq("back to one",1,h.readWord(owners));
			int iconRect=rect(h,20,360,52,392);int beforeIcon=pixel(h,rgb,376,40);
			h.eq("PlotIconRef",0,(short)h.call("PlotIconRef",iconRect,0,0,0,folder));
			h.check("icon plotted",pixel(h,rgb,376,40)!=beforeIcon);
			h.eq("PlotIconRef selected",0,(short)h.call("PlotIconRef",rect(h,60,360,76,376),0,0x4000,0,folder));
			int pt=h.alloc(4);h.memory.writeWord(pt,40);h.memory.writeWord(pt+2,376);
			h.eq("PtInIconRef inside",1,h.call("PtInIconRef",pt,iconRect,0,0,folder)&0xff);
			h.memory.writeWord(pt,5);h.memory.writeWord(pt+2,5);
			h.eq("PtInIconRef outside",0,h.call("PtInIconRef",pt,iconRect,0,0,folder)&0xff);
			h.eq("IconRefToRgn",0,(short)h.call("IconRefToRgn",rgn,iconRect,0,0,folder));h.eq("icon region",0,h.call("EmptyRgn",rgn)&0xff);
			h.eq("IsIconRefMaskEmpty",0,h.call("IsIconRefMaskEmpty",folder)&0xff);
			int famp=h.alloc(4);
			h.eq("IconRefToIconFamily",0,(short)h.call("IconRefToIconFamily",folder,-1,famp));
			int fam=h.readLong(famp);h.check("family handle",fam!=0);
			h.eq("icns type",fourcc("icns"),h.readLong(h.readLong(fam)));
			h.check("family has elements",h.call("GetHandleSize",fam)>8+8+256);
			int data=h.call("NewHandle",0);
			h.eq("GetIconFamilyData",0,(short)h.call("GetIconFamilyData",fam,fourcc("ICN#"),data));h.eq("ICN# size",256,h.call("GetHandleSize",data));
			h.eq("GetIconFamilyData il32",0,(short)h.call("GetIconFamilyData",fam,fourcc("il32"),data));h.check("il32 made",h.call("GetHandleSize",data)>0);
			int suitep=h.alloc(4);
			h.eq("IconFamilyToIconSuite",0,(short)h.call("IconFamilyToIconSuite",fam,-1,suitep));h.check("suite",h.readLong(suitep)!=0);
			h.eq("PlotIconSuite",0,(short)h.call("PlotIconSuite",rect(h,60,400,92,432),0,0,h.readLong(suitep)));
			int fam2p=h.alloc(4);
			h.eq("IconSuiteToIconFamily",0,(short)h.call("IconSuiteToIconFamily",h.readLong(suitep),-1,fam2p));
			h.eq("GetIconFamilyData from suite family",0,(short)h.call("GetIconFamilyData",h.readLong(fam2p),fourcc("ICN#"),data));h.eq("suite ICN#",256,h.call("GetHandleSize",data));
			int regp=h.alloc(4);
			h.eq("RegisterIconRefFromIconFamily",0,(short)h.call("RegisterIconRefFromIconFamily",fourcc("HZts"),fourcc("test"),fam,regp));
			h.eq("GetIconRef registered",0,(short)h.call("GetIconRef",0,fourcc("HZts"),fourcc("test"),refp));h.eq("registered IconRef",h.readLong(regp),h.readLong(refp));
			h.call("ReleaseIconRef",h.readLong(refp));h.call("ReleaseIconRef",h.readLong(regp));
			h.eq("still valid while registered",1,h.call("IsValidIconRef",h.readLong(regp))&0xff);
			h.eq("UnregisterIconRef",0,(short)h.call("UnregisterIconRef",fourcc("HZts"),fourcc("test")));
			h.eq("gone after unregistering",0,h.call("IsValidIconRef",h.readLong(regp))&0xff);
			h.eq("GetIconRef stop",0,(short)h.call("GetIconRef",0,fourcc("macs"),fourcc("stop"),refp));int stop=h.readLong(refp);
			h.eq("stop mask",0,h.call("IsIconRefMaskEmpty",stop)&0xff);
			h.eq("GetIconRef unknown type",0,(short)h.call("GetIconRef",0,fourcc("macs"),fourcc("zzzz"),refp));
			h.eq("GetIconRef document of an unknown creator",0,(short)h.call("GetIconRef",0,fourcc("????"),fourcc("TEXT"),refp));
			int compp=h.alloc(4),bgp=h.alloc(4),fgp=h.alloc(4);
			h.eq("CompositeIconRef",0,(short)h.call("CompositeIconRef",folder,stop,compp));
			h.eq("IsIconRefComposite",0,(short)h.call("IsIconRefComposite",h.readLong(compp),bgp,fgp));h.eq("background",folder,h.readLong(bgp));h.eq("foreground",stop,h.readLong(fgp));
			h.eq("PlotIconRef composite",0,(short)h.call("PlotIconRef",rect(h,100,360,132,392),0,0,0,h.readLong(compp)));
			h.eq("ReleaseIconRef composite",0,(short)h.call("ReleaseIconRef",h.readLong(compp)));
			int transform=h.alloc(2);
			h.check("GetIconRefVariant open folder",h.call("GetIconRefVariant",folder,fourcc("open"),transform)!=0);
			int sizes=h.alloc(4);h.eq("GetIconSizesFromIconRef",0,(short)h.call("GetIconSizesFromIconRef",-1,sizes,0,folder));h.check("large 1-bit",(h.readLong(sizes)&1)!=0);
			h.eq("ReleaseIconRef invalid",-2580,(short)h.call("ReleaseIconRef",0x1234));

			// ---- GetIconRefFromFile: a file and a folder next to the program
			File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");
			File doc=new File(dir,"IconTestDoc");java.nio.file.Files.write(doc.toPath(),new byte[]{1,2,3});
			File sub=new File(dir,"IconTestFolder");sub.mkdirs();
			int spec=h.alloc(80),label=h.alloc(2);
			h.eq("FSMakeFSSpec file",0,(short)h.call("FSMakeFSSpec",0,0,h.pstr(":IconTestDoc"),spec));
			h.eq("GetIconRefFromFile file",0,(short)h.call("GetIconRefFromFile",spec,refp,label));
			h.check("file IconRef",h.call("IsValidIconRef",h.readLong(refp))!=0);
			h.check("nothing there yet",nonWhite(h,rgb,140,404,436)==0);
			h.eq("PlotIconRef file",0,(short)h.call("PlotIconRef",rect(h,124,404,156,436),0,0,0,h.readLong(refp)));
			h.check("file icon plotted",nonWhite(h,rgb,140,404,436)>0);
			h.eq("FSMakeFSSpec folder",0,(short)h.call("FSMakeFSSpec",0,0,h.pstr(":IconTestFolder"),spec));
			h.eq("GetIconRefFromFile folder",0,(short)h.call("GetIconRefFromFile",spec,refp,label));
			h.eq("folder shares the generic folder IconRef",folder,h.readLong(refp));
			h.eq("GetIconRefFromFile missing",-43,(short)h.call("GetIconRefFromFile",specOf(h,":NoSuchIconFile"),refp,label));

			// ---- a custom icon (-16455 in the resource fork, kHasCustomIcon set), a registered resource, an .icns file
			File custom=new File(dir,"IconTestCustom");custom.delete();java.nio.file.Files.write(custom.toPath(),new byte[0]);
			byte[] icn=new byte[256];for(int i=0;i<128;i++){icn[i]=(byte)((i/4)%2==0?0xff:0x81);icn[128+i]=(byte)0xff;} // a striped square, solid mask
			ResourceFile68k rf=new ResourceFile68k(custom);
			rf.add(new ResourceFile68k.Resource(fourcc("ICN#"),-16455,null,0,icn));rf.add(new ResourceFile68k.Resource(fourcc("ICN#"),128,null,0,icn));rf.write();
			int cspec=specOf(h,":IconTestCustom"),finfo=h.alloc(16);
			h.eq("FSpGetFInfo",0,(short)h.call("FSpGetFInfo",cspec,finfo));h.memory.writeWord(finfo+8,h.readWord(finfo+8)|0x0400);
			h.eq("FSpSetFInfo",0,(short)h.call("FSpSetFInfo",cspec,finfo));
			h.eq("GetIconRefFromFile custom",0,(short)h.call("GetIconRefFromFile",cspec,refp,label));int customRef=h.readLong(refp);
			h.eq("custom icon data",0,(short)h.call("IconRefToIconFamily",customRef,1,famp));
			h.eq("custom ICN#",0,(short)h.call("GetIconFamilyData",h.readLong(famp),fourcc("ICN#"),data));
			h.eq("custom ICN# first byte",0xff,h.readByte(h.readLong(data)));h.eq("custom ICN# second row",0x81,h.readByte(h.readLong(data)+4));
			h.eq("RegisterIconRefFromResource",0,(short)h.call("RegisterIconRefFromResource",fourcc("HZts"),fourcc("rsrc"),cspec,128,regp));
			h.eq("registered resource plots",0,(short)h.call("PlotIconRef",rect(h,160,404,192,436),0,0,0,h.readLong(regp)));
			h.eq("UnregisterIconRef resource",0,(short)h.call("UnregisterIconRef",fourcc("HZts"),fourcc("rsrc")));
			int ispec=h.alloc(80);h.call("FSMakeFSSpec",0,0,h.pstr(":IconTest.icns"),ispec);
			h.eq("WriteIconFile",0,(short)h.call("WriteIconFile",fam,ispec));
			h.eq("ReadIconFile",0,(short)h.call("ReadIconFile",ispec,fam2p));
			h.eq("read back",h.call("GetHandleSize",fam),h.call("GetHandleSize",h.readLong(fam2p)));
			h.eq("RegisterIconRefFromIconFile",0,(short)h.call("RegisterIconRefFromIconFile",fourcc("HZts"),fourcc("file"),ispec,regp));
			h.call("GetIconRefOwners",folder,owners);h.eq("folder owners: GetIconRef and GetIconRefFromFile",2,h.readWord(owners));
			h.eq("ReleaseIconRef folder",0,(short)h.call("ReleaseIconRef",folder));h.eq("ReleaseIconRef folder again",0,(short)h.call("ReleaseIconRef",folder));
			h.eq("folder IconRef gone",0,h.call("IsValidIconRef",folder)&0xff);
			doc.delete();sub.delete();custom.delete();new File(dir,"IconTest.icns").delete();
		});
		System.exit(0);
	}

	static int specOf(PpcCarbonHarness h,String name) throws Exception {int spec=h.alloc(80);h.call("FSMakeFSSpec",0,0,h.pstr(name),spec);return spec;}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.memory.writeWord(r,top);h.memory.writeWord(r+2,left);h.memory.writeWord(r+4,bottom);h.memory.writeWord(r+6,right);return r;}
	static int sw(PpcCarbonHarness h,int p) throws Exception {return (short)h.readWord(p);}
	/** Pixels of row y from x0 to x1 that are not white. */
	static int nonWhite(PpcCarbonHarness h,int rgb,int y,int x0,int x1) throws Exception {int n=0;for(int x=x0;x<x1;x++)if(pixel(h,rgb,x,y)!=0xffffff)n++;return n;}
	/** The pixel at local (x, y) as 0xRRGGBB (GetCPixel). */
	static int pixel(PpcCarbonHarness h,int rgb,int x,int y) throws Exception {h.call("GetCPixel",x,y,rgb);return (h.readWord(rgb)>>>8)<<16|(h.readWord(rgb+2)>>>8)<<8|(h.readWord(rgb+4)>>>8);}
}
