import java.util.ArrayList;
import java.util.List;

/**
 * CarbonLib's Toolbox accessors and Carbon-only calls (PpcCarbonToolbox) inside a real Carbon program: port accessors on a
 * window and a GWorld, QDRegionToRects through a program callback, List Manager accessors, 32-bit control values and the
 * Create...Control functions, control data accessors, custom CDEF/MDEF specs, menu attributes, properties and command IDs,
 * hierarchical menus, ParamText, dialog items inserted and removed, TextEdit hooks, the scrap's flavor list, help content.
 */
public final class PpcCarbonToolboxTest {
	static int ostype(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.call("SetRect",r,left,top,right,bottom);return r;}
	static int window(PpcCarbonHarness h) throws Exception {int out=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,rect(h,50,50,250,350),out));return h.readLong(out);}
	static String controlText(PpcCarbonHarness h,int control,int tag) throws Exception {
		int buf=h.alloc(256),size=h.alloc(4);h.eq("GetControlData",0,(short)h.call("GetControlData",control,0,tag,255,buf,size));
		return new String(h.memory.readBytes(buf,h.readLong(size)),"MacRoman");
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Ports",h->{
			int w=window(h),port=h.call("GetWindowPort",w);
			h.call("SetPortPenSize",port,(3<<16)|2);int pt=h.alloc(4);h.call("GetPortPenSize",port,pt);
			h.eq("pen size v",3,h.readWord(pt));h.eq("pen size h",2,h.readWord(pt+2));
			h.call("SetPortPenMode",port,10);h.eq("pen mode",10,h.call("GetPortPenMode",port));
			h.eq("GetPortChExtra",0,h.call("GetPortChExtra",port));
			h.call("SetPortFracHPenLocation",port,0x4000);h.eq("frac pen",0x4000,h.call("GetPortFracHPenLocation",port)&0xffff);
			int rgb=h.alloc(6);h.eq("GetPortOpColor",rgb,h.call("GetPortOpColor",port,rgb));h.eq("default op colour",0,h.readWord(rgb));
			int want=h.alloc(6);h.memory.writeWord(want,0x1111);h.memory.writeWord(want+2,0x2222);h.memory.writeWord(want+4,0x3333);
			h.call("SetPortOpColor",port,want);h.call("GetPortOpColor",port,rgb);h.eq("op colour green",0x2222,h.readWord(rgb+2));
			int pp=h.call("NewPixPat");h.eq("GetPortBackPixPat",pp,h.call("GetPortBackPixPat",port,pp));
			h.eq("window IsPortOffscreen",0,h.call("IsPortOffscreen",port)&0xff);
			h.eq("IsValidPort",1,h.call("IsValidPort",port)&0xff);
			int gw=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",gw,32,rect(h,0,0,20,30),0,0,0));
			h.eq("GWorld IsPortOffscreen",1,h.call("IsPortOffscreen",h.readLong(gw))&0xff);
			int bounds=h.alloc(8);h.eq("GetPixBounds",bounds,h.call("GetPixBounds",h.call("GetPortPixMap",h.readLong(gw)),bounds));
			h.eq("pix bounds bottom",20,h.readWord(bounds+4));h.eq("pix bounds right",30,h.readWord(bounds+6));
			h.call("SetPort",port);
			h.eq("no picture",0,h.call("IsPortPictureBeingDefined",port)&0xff);
			int pic=h.call("OpenPicture",rect(h,0,0,10,10));h.eq("picture being defined",1,h.call("IsPortPictureBeingDefined",port)&0xff);
			h.call("ClosePicture");h.call("KillPicture",pic);
			h.eq("IsPortRegionBeingDefined",0,h.call("IsPortRegionBeingDefined",port)&0xff);
			// the arrow in the QuickDraw globals
			int saved=h.alloc(68),arrow=h.alloc(68),back=h.alloc(68);h.call("GetQDGlobalsArrow",saved);
			for(int i=0;i<68;i++)h.memory.writeByte(arrow+i,i);h.call("SetQDGlobalsArrow",arrow);h.call("GetQDGlobalsArrow",back);
			h.eq("arrow byte 33",33,h.readByte(back+33));h.call("SetQDGlobalsArrow",saved);
			h.eq("CreateCGContextForPort",-4,h.call("CreateCGContextForPort",port,h.alloc(4)));
			h.eq("QDAddRectToDirtyRegion",0,h.call("QDAddRectToDirtyRegion",port,rect(h,0,0,5,5)));
			// a flattened region back into a region
			int rgn=h.call("NewRgn"),copy=h.call("NewRgn");h.call("RectRgn",rgn,rect(h,1,2,3,4));int flat=h.call("NewHandle",0);
			h.call("RgnToHandle",rgn,flat);h.call("HandleToRgn",flat,copy);h.eq("HandleToRgn",1,h.call("EqualRgn",rgn,copy)&0xff);
		});

		PpcCarbonHarness.run("QDRegionToRects",h->{
			final List<int[]> seen=new ArrayList<int[]>();
			int tv=h.rt.nativeVector("TestRegionToRects",(r,c)->{int message=r.arg(0),rect=r.arg(2);
				seen.add(message!=2?new int[]{message}:new int[]{message,(short)r.memory.readWord(rect),(short)r.memory.readWord(rect+2),(short)r.memory.readWord(rect+4),(short)r.memory.readWord(rect+6)});r.ret(0);});
			int upp=h.call("NewRegionToRectsUPP",tv);
			int a=h.call("NewRgn"),b=h.call("NewRgn"),u=h.call("NewRgn");
			// two separate rectangles
			h.call("RectRgn",a,rect(h,0,0,10,10));h.call("RectRgn",b,rect(h,20,30,40,50));h.call("UnionRgn",a,b,u);
			h.eq("QDRegionToRects",0,h.call("QDRegionToRects",u,5,upp,0));
			h.eq("messages",4,seen.size());h.eq("init",1,seen.get(0)[0]);h.eq("terminate",3,seen.get(3)[0]);
			h.eq("first rect",java.util.Arrays.toString(new int[]{2,0,0,10,10}),java.util.Arrays.toString(seen.get(1)));
			h.eq("second rect",java.util.Arrays.toString(new int[]{2,20,30,40,50}),java.util.Arrays.toString(seen.get(2)));
			// parsed from the bottom right
			seen.clear();h.call("QDRegionToRects",u,10,upp,0);h.eq("from bottom",20,seen.get(1)[1]);
			// an L shape: the top band, then the narrower one below
			seen.clear();h.call("RectRgn",a,rect(h,0,0,10,20));h.call("RectRgn",b,rect(h,10,0,20,10));h.call("UnionRgn",a,b,u);
			h.call("QDRegionToRects",u,5,upp,0);h.eq("L messages",4,seen.size());
			h.eq("L top",java.util.Arrays.toString(new int[]{2,0,0,10,20}),java.util.Arrays.toString(seen.get(1)));
			h.eq("L bottom",java.util.Arrays.toString(new int[]{2,10,0,20,10}),java.util.Arrays.toString(seen.get(2)));
			// two rectangles making one: one rectangle
			seen.clear();h.call("RectRgn",a,rect(h,0,0,10,10));h.call("RectRgn",b,rect(h,10,0,20,10));h.call("UnionRgn",a,b,u);
			h.call("QDRegionToRects",u,5,upp,0);h.eq("merged messages",3,seen.size());h.eq("merged bottom",20,seen.get(1)[3]);
		});

		PpcCarbonHarness.run("Lists",h->{
			int w=window(h),view=rect(h,10,10,110,110),bounds=rect(h,0,0,5,1);
			int list=h.call("LNew",view,bounds,(16<<16)|100,0,w,0,0,0,1);h.check("LNew",list!=0);
			h.eq("GetListPort",w,h.call("GetListPort",list));
			int out=h.alloc(8);h.eq("GetListDataBounds",out,h.call("GetListDataBounds",list,out));h.eq("data bottom",5,h.readWord(out+4));
			h.call("GetListViewBounds",list,out);h.eq("view bottom",110,h.readWord(out+4));
			h.call("GetListCellSize",list,out);h.eq("cell height",16,h.readWord(out));h.eq("cell width",100,h.readWord(out+2));
			h.check("vertical scroll bar",h.call("GetListVerticalScrollBar",list)!=0);h.eq("no horizontal",0,h.call("GetListHorizontalScrollBar",list));
			h.eq("GetListActive",1,h.call("GetListActive",list)&0xff);
			h.call("SetListRefCon",list,0x12345678);h.eq("refCon",0x12345678,h.call("GetListRefCon",list));
			h.call("SetListUserHandle",list,0x2000);h.eq("userHandle",0x2000,h.call("GetListUserHandle",list));
			h.call("SetListSelectionFlags",list,0x80);h.eq("selFlags",0x80,h.call("GetListSelectionFlags",list));
			h.call("SetListClickTime",list,77);h.eq("clikTime",77,h.call("GetListClickTime",list));
			int indent=h.alloc(4);h.memory.writeLong(indent,(2<<16)|3);h.call("SetListCellIndent",list,indent);h.call("GetListCellIndent",list,out);h.eq("indent h",3,h.readWord(out+2));
			int spec=h.alloc(8);h.memory.writeLong(spec,1);int outList=h.alloc(4); // kListDefStandardTextType
			h.eq("CreateCustomList",0,h.call("CreateCustomList",view,bounds,(16<<16)|100,spec,w,0,0,0,1,outList));h.check("custom list",h.readLong(outList)!=0);
			h.eq("custom list rows",5,h.call("GetListDataBounds",h.readLong(outList),out)==out?h.readWord(out+4):-1);
			// a kListDefProcPtr spec: listDefProc is a Handle whose master pointer is the UPP
			int ldef=h.rt.nativeVector("TestLDEF",(r,c)->{});int upp=h.call("NewListDefUPP",ldef);h.memory.writeLong(spec,0);h.memory.writeLong(spec+4,upp);
			h.eq("CreateCustomList proc",0,h.call("CreateCustomList",view,bounds,(16<<16)|100,spec,w,0,0,0,1,outList));
			int def=h.call("GetListDefinition",h.readLong(outList));h.check("listDefProc",def!=0);h.eq("definition UPP",upp,h.readLong(def));
			h.eq("RegisterListDefinition",0,h.call("RegisterListDefinition",1234,spec));
		});

		PpcCarbonHarness.run("Controls",h->{
			int w=window(h),out=h.alloc(4);
			h.eq("CreatePushButtonControl",0,h.call("CreatePushButtonControl",w,rect(h,10,10,30,80),h.cfstr("OK"),out));int button=h.readLong(out);
			int title=h.alloc(256);h.call("GetControlTitle",button,title);h.eq("title","OK",h.readP(title));h.eq("value",0,h.call("GetControlValue",button));
			h.eq("not hilited",0,h.call("IsControlHilited",button)&0xff);h.call("HiliteControl",button,10);h.eq("hilited",1,h.call("IsControlHilited",button)&0xff);
			h.call("HiliteControl",button,255);h.eq("inactive is not hilited",0,h.call("IsControlHilited",button)&0xff);h.call("HiliteControl",button,0);
			h.eq("CreateCheckBoxControl",0,h.call("CreateCheckBoxControl",w,rect(h,40,10,60,100),h.cfstr("Check"),1,1,out));h.eq("check value",1,h.call("GetControl32BitValue",h.readLong(out)));
			// 32-bit values on a scroll bar, clamped to the Control Manager's shorts; the view size kept
			h.eq("CreateScrollBarControl",0,h.call("CreateScrollBarControl",w,rect(h,0,184,200,200),5,0,100,10,0,0,out));int bar=h.readLong(out);
			h.eq("32-bit value",5,h.call("GetControl32BitValue",bar));h.eq("32-bit max",100,h.call("GetControl32BitMaximum",bar));h.eq("view size",10,h.call("GetControlViewSize",bar));
			h.call("SetControl32BitMaximum",bar,1000000);h.eq("clamped max",32767,h.call("GetControl32BitMaximum",bar));
			h.call("SetControl32BitValue",bar,40000);h.eq("clamped value",32767,h.call("GetControl32BitValue",bar));
			h.call("SetControl32BitMinimum",bar,-50);h.eq("min",-50,h.call("GetControl32BitMinimum",bar));
			h.call("SetControlViewSize",bar,20);h.eq("new view size",20,h.call("GetControlViewSize",bar));
			// text controls keep their text in the data tags
			h.eq("CreateStaticTextControl",0,h.call("CreateStaticTextControl",w,rect(h,70,10,90,200),h.cfstr("Hello"),0,out));h.eq("static text","Hello",controlText(h,h.readLong(out),ostype("text")));
			h.eq("CreateEditTextControl",0,h.call("CreateEditTextControl",w,rect(h,100,10,120,200),h.cfstr("Edit me"),0,0,0,out));h.eq("edit text","Edit me",controlText(h,h.readLong(out),ostype("text")));
			h.eq("CreateEditUnicodeTextControl",0,h.call("CreateEditUnicodeTextControl",w,rect(h,100,10,120,200),h.cfstr("Uni"),0,0,out));
			int cf=h.alloc(4),size=h.alloc(4);h.eq("cfst",0,(short)h.call("GetControlData",h.readLong(out),0,ostype("cfst"),4,cf,size));h.eq("unicode text","Uni",h.text(h.readLong(cf)));
			// bevel button: content, menu value
			int info=h.alloc(6);h.memory.writeWord(info,3);h.memory.writeWord(info+2,128); // kControlContentPictRes 128
			h.eq("CreateBevelButtonControl",0,h.call("CreateBevelButtonControl",w,rect(h,130,10,170,50),h.cfstr("B"),1,0,info,0,0,0,out));int bevel=h.readLong(out);
			int back=h.alloc(6);h.eq("GetBevelButtonContentInfo",0,(short)h.call("GetBevelButtonContentInfo",bevel,back));h.eq("content type",3,h.readWord(back));h.eq("content id",128,h.readWord(back+2));
			int mv=h.alloc(2);h.eq("default menu value",0,(short)h.call("GetBevelButtonMenuValue",bevel,mv));h.eq("menu value",0,h.readWord(mv));
			h.eq("SetBevelButtonMenuValue",0,(short)h.call("SetBevelButtonMenuValue",bevel,3));h.call("GetBevelButtonMenuValue",bevel,mv);h.eq("menu value 3",3,h.readWord(mv));
			h.eq("not a bevel button",-30581,(short)h.call("GetBevelButtonMenuValue",button,mv));
			// pop-up menus
			int m=h.call("NewMenu",200,h.pstr("Pop"));h.call("AppendMenu",m,h.pstr("A;B;C"));h.call("InsertMenu",m,-1);
			h.eq("CreatePopupButtonControl",0,h.call("CreatePopupButtonControl",w,rect(h,180,10,200,150),h.cfstr("Choose:"),200,0,0,0,0,out));int popup=h.readLong(out);
			h.eq("popup menu",m,h.call("GetControlPopupMenuHandle",popup));h.eq("popup max",3,h.call("GetControlMaximum",popup));
			int m2=h.call("NewMenu",201,h.pstr("Pop2"));h.call("AppendMenu",m2,h.pstr("X;Y"));h.call("SetControlPopupMenuHandle",popup,m2);
			h.eq("new popup menu",m2,h.call("GetControlPopupMenuHandle",popup));h.eq("new popup ID",201,h.call("GetControlPopupMenuID",popup));h.eq("new popup max",2,h.call("GetControlMaximum",popup));
			// property attributes
			int data=h.alloc(4);h.eq("SetControlProperty",0,h.call("SetControlProperty",button,ostype("HZtt"),ostype("prop"),4,data));
			h.eq("ChangeControlPropertyAttributes",0,h.call("ChangeControlPropertyAttributes",button,ostype("HZtt"),ostype("prop"),1,0));
			int attr=h.alloc(4);h.eq("GetControlPropertyAttributes",0,h.call("GetControlPropertyAttributes",button,ostype("HZtt"),ostype("prop"),attr));h.eq("attributes",1,h.readLong(attr));
			h.eq("missing property",-5604,h.call("GetControlPropertyAttributes",button,ostype("HZtt"),ostype("none"),attr));
			// tabs, disclosure triangle, user pane
			int tabs=h.alloc(20);h.memory.writeLong(tabs+4,h.cfstr("One"));h.memory.writeByte(tabs+8,1);h.memory.writeLong(tabs+14,h.cfstr("Two"));h.memory.writeByte(tabs+18,1);
			h.eq("CreateTabsControl",0,h.call("CreateTabsControl",w,rect(h,0,0,150,300),0,0,2,tabs,out));int tab=h.readLong(out);h.eq("tabs max",2,h.call("GetControlMaximum",tab));
			int content=h.alloc(8);h.eq("GetTabContentRect",0,(short)h.call("GetTabContentRect",tab,content));h.check("content below the tabs",(short)h.readWord(content)>0);
			h.eq("SetTabEnabled",0,(short)h.call("SetTabEnabled",tab,2,0));
			h.eq("CreateUserPaneControl",0,h.call("CreateUserPaneControl",w,rect(h,0,0,50,50),2,out));h.eq("user pane features",2,h.call("GetControlValue",h.readLong(out)));
			// a custom CDEF from a ControlDefSpec runs through Mixed Mode
			final List<Integer> messages=new ArrayList<Integer>();
			int cdef=h.rt.nativeVector("TestCDEF",(r,c)->{messages.add(r.arg(2)&0xffff);r.ret(0);});
			int spec=h.alloc(8);h.memory.writeLong(spec+4,h.call("NewControlDefUPP",cdef));
			h.eq("CreateCustomControl",0,h.call("CreateCustomControl",w,rect(h,0,0,20,20),spec,0,out));h.check("custom control",h.readLong(out)!=0);h.check("initCntl",messages.contains(3));
			// colour procs (CarbonLib 1.1)
			int colorUpp=h.call("NewControlColorUPP",cdef);h.check("NewControlColorUPP",colorUpp!=0);h.eq("SetControlColorProc",0,h.call("SetControlColorProc",button,colorUpp));
			h.eq("GetControlClickActivation",0,h.call("GetControlClickActivation",button,0,0,attr));h.eq("activate, ignore click",2,h.readLong(attr));
		});

		PpcCarbonHarness.run("Menus",h->{
			int out=h.alloc(4);h.eq("CreateNewMenu",0,h.call("CreateNewMenu",300,0,out));int m=h.readLong(out);
			h.eq("append 1",0,h.call("AppendMenuItemTextWithCFString",m,h.cfstr("First"),0,ostype("abcd"),0));
			h.eq("append 2",0,h.call("AppendMenuItemTextWithCFString",m,h.cfstr("Second"),0,ostype("efgh"),0));
			h.call("InsertMenu",m,0);
			h.eq("ChangeMenuAttributes",0,h.call("ChangeMenuAttributes",m,1,0));h.eq("GetMenuAttributes",0,h.call("GetMenuAttributes",m,out));h.eq("attributes",1,h.readLong(out));
			h.eq("excludes mark column",1,h.call("GetMenuExcludesMarkColumn",m)&0xff);h.call("SetMenuExcludesMarkColumn",m,0);h.eq("mark column again",0,h.call("GetMenuExcludesMarkColumn",m)&0xff);
			// item properties
			int data=h.alloc(4);h.memory.writeLong(data,0xcafebabe);
			h.eq("SetMenuItemProperty",0,h.call("SetMenuItemProperty",m,1,ostype("HZtt"),ostype("prop"),4,data));
			h.eq("GetMenuItemPropertySize",0,h.call("GetMenuItemPropertySize",m,1,ostype("HZtt"),ostype("prop"),out));h.eq("size",4,h.readLong(out));
			int buf=h.alloc(4);h.eq("GetMenuItemProperty",0,h.call("GetMenuItemProperty",m,1,ostype("HZtt"),ostype("prop"),4,out,buf));h.eq("property",0xcafebabeL,h.readLong(buf)&0xffffffffL);
			h.call("ChangeMenuItemPropertyAttributes",m,1,ostype("HZtt"),ostype("prop"),1,0);h.call("GetMenuItemPropertyAttributes",m,1,ostype("HZtt"),ostype("prop"),out);h.eq("property attributes",1,h.readLong(out));
			h.eq("RemoveMenuItemProperty",0,h.call("RemoveMenuItemProperty",m,1,ostype("HZtt"),ostype("prop")));h.eq("removed",-5604,h.call("GetMenuItemPropertySize",m,1,ostype("HZtt"),ostype("prop"),out));
			// command IDs
			h.eq("CountMenuItemsWithCommandID",1,h.call("CountMenuItemsWithCommandID",m,ostype("efgh")));h.eq("count in the menu bar",1,h.call("CountMenuItemsWithCommandID",0,ostype("abcd")));
			h.eq("IsMenuCommandEnabled",1,h.call("IsMenuCommandEnabled",m,ostype("efgh"))&0xff);h.call("DisableMenuCommand",m,ostype("efgh"));h.eq("disabled command",0,h.call("IsMenuCommandEnabled",m,ostype("efgh"))&0xff);
			h.call("GetMenuItemAttributes",m,2,out);h.eq("disabled attribute",1,h.readLong(out)&1);
			h.call("ChangeMenuItemAttributes",m,1,32,0);h.call("GetMenuItemAttributes",m,1,out);h.eq("hidden attribute",32,h.readLong(out));
			h.eq("SetMenuCommandProperty",0,h.call("SetMenuCommandProperty",m,ostype("efgh"),ostype("HZtt"),ostype("cmdp"),2,data));
			h.eq("GetMenuCommandPropertySize",0,h.call("GetMenuCommandPropertySize",m,ostype("efgh"),ostype("HZtt"),ostype("cmdp"),out));h.eq("command property size",2,h.readLong(out));
			h.eq("unknown command",-5622,h.call("GetMenuCommandPropertySize",m,ostype("zzzz"),ostype("HZtt"),ostype("cmdp"),out));
			// hierarchical menus
			h.eq("CreateNewMenu sub",0,h.call("CreateNewMenu",301,0,out));int sub=h.readLong(out);h.call("AppendMenuItemTextWithCFString",sub,h.cfstr("Deep"),0,ostype("xyzw"),0);
			h.eq("SetMenuItemHierarchicalMenu",0,h.call("SetMenuItemHierarchicalMenu",m,1,sub));h.call("GetMenuItemHierarchicalMenu",m,1,out);h.eq("submenu",sub,h.readLong(out));
			h.eq("command in a submenu",1,h.call("CountMenuItemsWithCommandID",m,ostype("xyzw")));
			// sizes, fonts, retain counts, the standard window menu
			h.call("SetMenuWidth",m,123);h.eq("width",123,h.call("GetMenuWidth",m));h.call("SetMenuHeight",m,45);h.eq("height",45,h.call("GetMenuHeight",m));
			int font=h.alloc(2),size=h.alloc(2);h.call("SetMenuFont",m,3,10);h.call("GetMenuFont",m,font,size);h.eq("font",3,h.readWord(font));h.eq("font size",10,h.readWord(size));
			h.call("RetainMenu",m);h.eq("retain count",2,h.call("GetMenuRetainCount",m));h.call("ReleaseMenu",m);h.eq("released",1,h.call("GetMenuRetainCount",m));
			h.eq("CreateStandardWindowMenu",0,h.call("CreateStandardWindowMenu",0,out));h.eq("window menu items",4,h.call("CountMenuItems",h.readLong(out)));
			h.eq("GetMenuTrackingData",-5620,h.call("GetMenuTrackingData",m,h.alloc(24)));
			// a custom MDEF from a MenuDefSpec
			final List<Integer> messages=new ArrayList<Integer>();
			int mdef=h.rt.nativeVector("TestMDEF",(r,c)->messages.add(r.arg(0)&0xffff));int upp=h.call("NewMenuDefUPP",mdef);
			int spec=h.alloc(8);h.memory.writeLong(spec+4,upp);h.eq("CreateCustomMenu",0,h.call("CreateCustomMenu",spec,302,0,out));int custom=h.readLong(out);
			int back=h.alloc(8);h.eq("GetMenuDefinition",0,h.call("GetMenuDefinition",custom,back));h.eq("definition",upp,h.readLong(back+4));
			h.check("mSizeMsg",messages.contains(2));
			// font menu
			h.eq("CreateNewMenu fonts",0,h.call("CreateNewMenu",303,0,out));int fonts=h.readLong(out);
			h.eq("CreateStandardFontMenu",0,h.call("CreateStandardFontMenu",fonts,0,0,0,out));h.check("fonts",h.call("CountMenuItems",fonts)>0);
			int family=h.alloc(2),style=h.alloc(2);h.eq("GetFontFamilyFromMenuSelection",0,h.call("GetFontFamilyFromMenuSelection",fonts,1,family,style));
		});

		PpcCarbonHarness.run("Dialogs",h->{
			h.call("ParamText",h.pstr("Alpha"),h.pstr("Beta"),h.pstr(""),h.pstr("Delta"));
			int[] p={h.alloc(256),h.alloc(256),h.alloc(256),h.alloc(256)};h.call("GetParamText",p[0],p[1],0,p[3]);
			h.eq("param 0","Alpha",h.readP(p[0]));h.eq("param 1","Beta",h.readP(p[1]));h.eq("param 3","Delta",h.readP(p[3]));
			// a dialog of a button and a static text; an item inserted between them and removed again
			byte[] ditl={0,1, 0,0,0,0, 0,10,0,10,0,30,0,70, 4,2,'O','K', 0,0,0,0, 0,40,0,10,0,60,0,(byte)200, 8,5,'H','e','l','l','o',0};
			int items=h.rt.toolbox.api.createHandle(ditl);
			int d=h.call("NewDialog",0,rect(h,50,50,200,300),h.pstr("T"),0,1,-1,0,0,items);h.check("NewDialog",d!=0);
			h.eq("CountDITL",2,(short)h.call("CountDITL",d));
			int text=h.rt.toolbox.api.createHandle("Inserted".getBytes("MacRoman"));
			h.eq("InsertDialogItem",0,h.call("InsertDialogItem",d,1,8,text,rect(h,70,10,90,200)));h.eq("CountDITL after insert",3,(short)h.call("CountDITL",d));
			int type=h.alloc(2),handle=h.alloc(4),box=h.alloc(8),str=h.alloc(256);
			h.call("GetDialogItem",d,2,type,handle,box);h.eq("inserted type",8,h.readWord(type)&0x7f);h.call("GetDialogItemText",h.readLong(handle),str);h.eq("inserted text","Inserted",h.readP(str));
			h.eq("inserted top",70,h.readWord(box));
			h.call("GetDialogItem",d,3,type,handle,box);h.call("GetDialogItemText",h.readLong(handle),str);h.eq("moved text","Hello",h.readP(str));h.eq("moved top",40,h.readWord(box));
			h.eq("RemoveDialogItems",0,h.call("RemoveDialogItems",d,2,1,1));h.eq("CountDITL after remove",2,(short)h.call("CountDITL",d));
			h.call("GetDialogItem",d,2,type,handle,box);h.call("GetDialogItemText",h.readLong(handle),str);h.eq("text back in place","Hello",h.readP(str));
			h.call("GetDialogItem",d,1,type,handle,box);h.eq("button kept",4,h.readWord(type)&0x7f);
			int b=h.alloc(2),secs=h.alloc(4),left=h.alloc(4);
			h.eq("no timeout",-5640,h.call("GetDialogTimeout",d,b,secs,left));
			h.eq("SetDialogTimeout",0,h.call("SetDialogTimeout",d,1,10));h.eq("GetDialogTimeout",0,h.call("GetDialogTimeout",d,b,secs,left));h.eq("button",1,h.readWord(b));h.eq("seconds",10,h.readLong(secs));
			h.call("SetModalDialogEventMask",d,0x400);h.call("GetModalDialogEventMask",d,b);h.eq("event mask",0x400,h.readWord(b));
			h.call("DisposeDialog",d);
			// low memory: the hilite colour
			int rgb=h.alloc(6),back=h.alloc(6);h.memory.writeWord(rgb,0x1234);h.memory.writeWord(rgb+2,0x5678);h.memory.writeWord(rgb+4,0x9abc);
			h.call("LMSetHiliteRGB",rgb);h.call("LMGetHiliteRGB",back);h.eq("hilite blue",0x9abc,h.readWord(back+4));
			// TextEdit
			int te=h.call("TENew",rect(h,0,0,100,100),rect(h,0,0,100,100));h.call("TESetClickLoop",0x4000,te);h.eq("clickLoop",0x4000,h.readLong(h.readLong(te)+42));
			h.eq("TEGetScrapHandle",h.readLong(0xab4),h.call("TEGetScrapHandle"));
			h.call("TESetDoTextHook",0x1230);h.eq("do text hook",0x1230,h.call("TEGetDoTextHook"));h.call("TESetDoTextHook",0);
		});

		PpcCarbonHarness.run("ScrapHelpMisc",h->{
			int scrap=h.alloc(4);h.call("GetCurrentScrap",scrap);h.call("ClearCurrentScrap");
			h.eq("PutScrapFlavor TEXT",0,h.call("PutScrapFlavor",h.readLong(scrap),ostype("TEXT"),0,5,h.cstr("hello")));
			h.eq("PutScrapFlavor styl",0,h.call("PutScrapFlavor",h.readLong(scrap),ostype("styl"),0,2,h.alloc(2)));
			int count=h.alloc(4);h.call("GetScrapFlavorCount",h.readLong(scrap),count);h.eq("flavor count",2,h.readLong(count));
			int list=h.alloc(32);h.memory.writeLong(count,4);h.eq("GetScrapFlavorInfoList",0,h.call("GetScrapFlavorInfoList",h.readLong(scrap),count,list));
			h.eq("info count",2,h.readLong(count));h.eq("first flavor",ostype("TEXT"),h.readLong(list));h.eq("second flavor",ostype("styl"),h.readLong(list+8));
			h.eq("ClearScrap",0,h.call("ClearScrap",scrap));h.call("GetScrapFlavorCount",h.readLong(scrap),count);h.eq("cleared",0,h.readLong(count));
			// help tags
			int w=window(h),rec=h.alloc(534),back=h.alloc(534);h.memory.writeLong(rec,3);h.memory.writeLong(rec+14,ostype("pstr"));h.memory.writeByte(rec+18,3);h.memory.writeByte(rec+19,'T');
			h.eq("HMSetWindowHelpContent",0,h.call("HMSetWindowHelpContent",w,rec));h.eq("HMGetWindowHelpContent",0,h.call("HMGetWindowHelpContent",w,back));
			h.eq("content type",ostype("pstr"),h.readLong(back+14));h.eq("content",'T',h.readByte(back+19));
			h.eq("HMGetControlHelpContent",0,h.call("HMGetControlHelpContent",0x1234,back));h.eq("no content",ostype("none"),h.readLong(back+14));
			h.call("HMSetHelpTagsDisplayed",1);h.eq("tags displayed",1,h.call("HMAreHelpTagsDisplayed")&0xff);h.call("HMSetHelpTagsDisplayed",0);h.eq("tags hidden",0,h.call("HMAreHelpTagsDisplayed")&0xff);
			h.call("HMSetTagDelay",250);int delay=h.alloc(4);h.call("HMGetTagDelay",delay);h.eq("tag delay",250,h.readLong(delay));
			h.eq("HMInstallWindowContentCallback",0,h.call("HMInstallWindowContentCallback",w,0x5000));h.call("HMGetWindowContentCallback",w,delay);h.eq("callback",0x5000,h.readLong(delay));
			// process name, type strings, user name
			int psn=h.alloc(8);h.memory.writeLong(psn+4,2);int name=h.alloc(4); // kCurrentProcess
			h.eq("CopyProcessName",0,h.call("CopyProcessName",psn,name));h.check("process name",h.text(h.readLong(name)).length()>0);
			h.eq("CreateTypeStringWithOSType","TEXT",h.text(h.call("CreateTypeStringWithOSType",ostype("TEXT"))));
			h.eq("CSCopyUserName: the owner name ('STR ' -16096), as CFGetUserName",h.text(h.call("CFGetUserName")),h.text(h.call("CSCopyUserName",1)));
			h.eq("DisableScreenUpdates",0,h.call("DisableScreenUpdates"));h.eq("EnableScreenUpdates",0,h.call("EnableScreenUpdates"));
		});
		System.exit(0);
	}
}
