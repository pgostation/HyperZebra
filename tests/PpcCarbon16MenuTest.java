import java.util.ArrayList;
import java.util.List;

/**
 * CarbonLib 1.6's Menu Manager additions in PpcCarbonToolbox inside a real Carbon program: CopyMenuItemData/SetMenuItemData
 * round trips (text, CFString, mark, command key, modifiers, glyph, style, enabling, icons, command ID, encoding, font,
 * refCon, indent, virtual key, submenus, attributes, properties through a Collection, the menu itself as item 0, command
 * IDs), CopyMenuItems, the root menu, title icons, IsMenuKeyEvent matching without choosing, IsShowContextualMenuEvent,
 * IsEventInMask, GetEventAttributes, menu item and control system properties, the definition procedures as code
 * (StandardMDEF against CalcMenuSize, pop-up placement, item rectangles, CarbonLibDefaultMBDF, PopupButtonCDEF) and
 * Toolbox object classes behind CreateCustomWindow and CreateCustomControl. Headless.
 */
public final class PpcCarbon16MenuTest {
	static int ostype(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static int rect(PpcCarbonHarness h,int top,int left,int bottom,int right) throws Exception {int r=h.alloc(8);h.call("SetRect",r,left,top,right,bottom);return r;}
	static int menu(PpcCarbonHarness h,int id,String items) throws Exception {int out=h.alloc(4);h.eq("CreateNewMenu",0,h.call("CreateNewMenu",id,0,out));int m=h.readLong(out);if(!items.isEmpty())h.call("AppendMenu",m,h.pstr(items));return m;}
	static String itemText(PpcCarbonHarness h,int menu,int item) throws Exception {int t=h.alloc(256);h.call("GetMenuItemText",menu,item,t);return h.readP(t);}
	static int event(PpcCarbonHarness h,int cls,int kind,int attributes) throws Exception {int out=h.alloc(4);h.eq("CreateEvent",0,h.call("CreateEvent",new int[]{0,cls,kind,0,0,attributes,out},new double[]{0}));return h.readLong(out);}
	static void param(PpcCarbonHarness h,int e,String name,String type,int size,int value) throws Exception {
		int p=h.alloc(4);if(size==1)h.memory.writeByte(p,value);else if(size==2)h.memory.writeWord(p,value);else h.memory.writeLong(p,value);
		h.eq("SetEventParameter "+name,0,h.call("SetEventParameter",e,ostype(name),ostype(type),size,p));
	}
	static int keyEvent(PpcCarbonHarness h,int ch,int code,int modifiers) throws Exception {
		int e=event(h,ostype("keyb"),1,0);param(h,e,"kchr","TEXT",1,ch);param(h,e,"kcod","magn",4,code);param(h,e,"kmod","magn",4,modifiers);return e;
	}
	static int window(PpcCarbonHarness h) throws Exception {int out=h.alloc(4);h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0,rect(h,60,60,260,360),out));return h.readLong(out);}
	interface HandlerBody { int run(int callRef,int event,int userData) throws Exception; }
	static int handler(PpcCarbonHarness h,HandlerBody body) throws Exception {
		int tv=h.rt.nativeVector("menu16 test handler",(r,c)->{try{r.ret(body.run(r.arg(0),r.arg(1),r.arg(2)));}catch(M68kException e){throw e;}catch(Exception e){throw new RuntimeException(e);}});
		return h.call("NewEventHandlerUPP",tv);
	}
	static int types(PpcCarbonHarness h,int cls,int... kinds) throws Exception {int p=h.alloc(8*kinds.length);for(int i=0;i<kinds.length;i++){h.memory.writeLong(p+8*i,cls);h.memory.writeLong(p+8*i+4,kinds[i]);}return p;}

	// MenuItemDataRec
	static final int F=4,TEXT=8,MARK=12,CMD_KEY=14,GLYPH=16,MODS=20,STYLE=24,ENABLED=25,ICON_ENABLED=26,ICON_ID=28,ICON_TYPE=32,ICON_HANDLE=36,CMD_ID=40,ENCODING=44,
		SUB_ID=48,SUB_HANDLE=50,FONT=54,REFCON=58,ATTR=62,CFTEXT=66,PROPS=70,INDENT=74,VKEY=78;
	static final int D_TEXT=1,D_MARK=2,D_CMD_KEY=4,D_GLYPH=8,D_MODS=16,D_STYLE=32,D_ENABLED=64,D_ICON_ENABLED=128,D_ICON_ID=256,D_ICON_HANDLE=512,D_CMD_ID=1024,
		D_ENCODING=2048,D_SUB_ID=4096,D_SUB_HANDLE=8192,D_FONT=16384,D_REFCON=32768,D_ATTR=65536,D_CFSTRING=1<<17,D_PROPS=1<<18,D_INDENT=1<<19,D_VKEY=1<<20;

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Menu16ItemData",PpcCarbon16MenuTest::itemData);
		PpcCarbonHarness.run("Menu16Keys",PpcCarbon16MenuTest::keys);
		PpcCarbonHarness.run("Menu16Properties",PpcCarbon16MenuTest::systemProperties);
		PpcCarbonHarness.run("Menu16Definitions",PpcCarbon16MenuTest::definitions);
		PpcCarbonHarness.run("Menu16ObjectClasses",PpcCarbon16MenuTest::objectClasses);
		System.exit(0);
	}

	static void itemData(PpcCarbonHarness h) throws Exception {
		int m=menu(h,200,"Alpha/A;Beta;Gamma;Omega");int icon=h.call("NewHandle",128);
		int rec=h.alloc(80);h.memory.writeLong(rec+F,D_TEXT|D_MARK|D_CMD_KEY|D_GLYPH|D_MODS|D_STYLE|D_ENABLED|D_ICON_ENABLED|D_ICON_ID|D_ICON_HANDLE|D_CMD_ID|D_FONT|D_REFCON|D_INDENT|D_VKEY|D_ENCODING);
		h.memory.writeLong(rec+TEXT,h.pstr("Delta"));h.memory.writeWord(rec+MARK,0x2713);h.memory.writeWord(rec+CMD_KEY,'D');h.memory.writeLong(rec+GLYPH,0x18);h.memory.writeLong(rec+MODS,1);
		h.memory.writeByte(rec+STYLE,1);h.memory.writeByte(rec+ENABLED,0);h.memory.writeByte(rec+ICON_ENABLED,0);h.memory.writeLong(rec+ICON_ID,3);h.memory.writeLong(rec+ICON_TYPE,1);h.memory.writeLong(rec+ICON_HANDLE,icon);
		h.memory.writeLong(rec+CMD_ID,ostype("dlta"));h.memory.writeLong(rec+FONT,4);h.memory.writeLong(rec+REFCON,0x12345678);h.memory.writeLong(rec+INDENT,2);h.memory.writeWord(rec+VKEY,0x33);h.memory.writeLong(rec+ENCODING,0x0100);
		h.eq("SetMenuItemData",0,h.call("SetMenuItemData",m,2,0,rec));
		// the classic calls see what was set
		h.eq("text",  "Delta",itemText(h,m,2));
		int w=h.alloc(4);h.call("GetItemMark",m,2,w);h.eq("GetItemMark (check mark)",0x12,h.readWord(w)&0xff);
		h.call("GetItemCmd",m,2,w);h.eq("GetItemCmd",'D',h.readWord(w)&0xff);
		h.eq("IsMenuItemEnabled",0,h.call("IsMenuItemEnabled",m,2)&0xff);
		h.call("GetMenuItemCommandID",m,2,w);h.eq("GetMenuItemCommandID",ostype("dlta"),h.readLong(w));
		h.call("GetMenuItemRefCon",m,2,w);h.eq("GetMenuItemRefCon",0x12345678,h.readLong(w));
		h.memory.writeLong(w,0);h.call("GetMenuItemModifiers",m,2,w);h.eq("GetMenuItemModifiers",1,h.readByte(w));
		h.eq("IsMenuItemIconEnabled",0,h.call("IsMenuItemIconEnabled",m,2)&0xff);
		h.memory.writeWord(w,0);h.call("GetMenuItemCommandKey",m,2,1,w);h.eq("virtual key",0x33,h.readWord(w));
		// and CopyMenuItemData gives everything back
		int out=h.alloc(80),text=h.alloc(256);h.memory.writeLong(out+F,0x1fffff&~(D_CFSTRING|D_PROPS));h.memory.writeLong(out+TEXT,text);
		h.eq("CopyMenuItemData",0,h.call("CopyMenuItemData",m,2,0,out));
		h.eq("copied text","Delta",h.readP(text));h.eq("copied mark",0x2713,h.readWord(out+MARK));h.eq("copied key",'D',h.readWord(out+CMD_KEY));h.eq("copied glyph",0x18,h.readLong(out+GLYPH));
		h.eq("copied modifiers",1,h.readLong(out+MODS));h.eq("copied style",1,h.readByte(out+STYLE));h.eq("copied enabled",0,h.readByte(out+ENABLED));h.eq("copied icon enabled",0,h.readByte(out+ICON_ENABLED));
		h.eq("copied icon ID",3,h.readLong(out+ICON_ID));h.eq("copied icon type",1,h.readLong(out+ICON_TYPE));h.eq("copied icon handle",icon,h.readLong(out+ICON_HANDLE));
		h.eq("copied command ID",ostype("dlta"),h.readLong(out+CMD_ID));h.eq("copied font",4,h.readLong(out+FONT));h.eq("copied refCon",0x12345678,h.readLong(out+REFCON));
		h.eq("copied indent",2,h.readLong(out+INDENT));h.eq("copied virtual key",0x33,h.readWord(out+VKEY));h.eq("copied encoding",0x0100,h.readLong(out+ENCODING));
		h.eq("copied attributes: disabled",1,h.readLong(out+ATTR)&1);h.eq("no submenu",0,h.readLong(out+SUB_HANDLE));
		// by command ID; unknown IDs and items
		int byId=h.alloc(80),t2=h.alloc(256);h.memory.writeLong(byId+F,D_TEXT|D_REFCON);h.memory.writeLong(byId+TEXT,t2);
		h.eq("CopyMenuItemData by command",0,h.call("CopyMenuItemData",m,ostype("dlta"),1,byId));h.eq("by command text","Delta",h.readP(t2));h.eq("by command refCon",0x12345678,h.readLong(byId+REFCON));
		h.eq("unknown command",-5622,h.call("CopyMenuItemData",m,ostype("none"),1,byId));
		h.eq("item out of range",-5622,h.call("CopyMenuItemData",m,9,0,byId));
		h.eq("NULL record",-50,h.call("CopyMenuItemData",m,1,0,0));
		// submenus by handle and by ID
		int sub=menu(h,201,"Sub One");int s=h.alloc(80);h.memory.writeLong(s+F,D_SUB_HANDLE);h.memory.writeLong(s+SUB_HANDLE,sub);
		h.eq("set submenu",0,h.call("SetMenuItemData",m,3,0,s));
		h.memory.writeLong(s+F,D_SUB_HANDLE|D_SUB_ID);h.memory.writeLong(s+SUB_HANDLE,0);h.eq("copy submenu",0,h.call("CopyMenuItemData",m,3,0,s));
		h.eq("submenu handle",sub,h.readLong(s+SUB_HANDLE));h.eq("submenu ID",201,(short)h.readWord(s+SUB_ID));
		h.call("GetMenuItemHierarchicalMenu",m,3,w);h.eq("GetMenuItemHierarchicalMenu",sub,h.readLong(w));
		// the menu itself (item 0): title, enabling; item-only flags are cleared
		int z=h.alloc(80);h.memory.writeLong(z+F,D_TEXT);h.memory.writeLong(z+TEXT,h.pstr("Edit"));h.eq("set title",0,h.call("SetMenuItemData",m,0,0,z));
		int title=h.alloc(256);h.call("GetMenuTitle",m,title);h.eq("GetMenuTitle","Edit",h.readP(title));
		h.memory.writeLong(z+F,D_TEXT|D_MARK|D_ENABLED);h.memory.writeLong(z+TEXT,text);h.eq("copy menu",0,h.call("CopyMenuItemData",m,0,0,z));
		h.eq("menu flags",D_TEXT|D_ENABLED,h.readLong(z+F));h.eq("menu title","Edit",h.readP(text));h.eq("menu enabled",1,h.readByte(z+ENABLED));
		// CFString text: when both formats are asked for, the one it was set in
		int cf=h.alloc(80);h.memory.writeLong(cf+F,D_CFSTRING);h.memory.writeLong(cf+CFTEXT,h.cfstr("Epsilon"));h.eq("set CFString",0,h.call("SetMenuItemData",m,1,0,cf));
		h.eq("CFString item text","Epsilon",itemText(h,m,1));
		h.memory.writeLong(cf+F,D_TEXT|D_CFSTRING);h.memory.writeLong(cf+TEXT,text);h.memory.writeLong(cf+CFTEXT,0);h.eq("copy both",0,h.call("CopyMenuItemData",m,1,0,cf));
		h.eq("only CFString",D_CFSTRING,h.readLong(cf+F));h.eq("CFString copy","Epsilon",h.text(h.readLong(cf+CFTEXT)));
		// properties through a Collection
		h.check("the Collection Manager is there",h.rt.toolbox.implemented(0xabf6));{
			int v=h.alloc(4);h.memory.writeLong(v,0xcafe);h.eq("SetMenuItemProperty",0,h.call("SetMenuItemProperty",m,1,ostype("HZtt"),ostype("prop"),4,v));
			int p=h.alloc(80);h.memory.writeLong(p+F,D_PROPS);h.eq("copy properties",0,h.call("CopyMenuItemData",m,1,0,p));
			int coll=h.readLong(p+PROPS);h.check("a new Collection",coll!=0);h.eq("one property",1,h.call("CountCollectionItems",coll));
			int info=h.alloc(16);h.eq("item info",0,(short)h.call("GetIndexedCollectionItemInfo",coll,1,info,info+4,info+8,info+12));
			h.eq("collection tag = creator",ostype("HZtt"),h.readLong(info));h.eq("collection id = tag",ostype("prop"),h.readLong(info+4));h.eq("size",4,h.readLong(info+8));
			h.eq("set properties on Omega",0,h.call("SetMenuItemData",m,4,0,p));
			int back=h.alloc(4),size=h.alloc(4);h.eq("GetMenuItemProperty",0,h.call("GetMenuItemProperty",m,4,ostype("HZtt"),ostype("prop"),4,size,back));h.eq("property value",0xcafe,h.readLong(back));
		}
		// CopyMenuItems: Delta (with its data) and Gamma after Alpha... of another menu
		int dst=menu(h,202,"First;Last");
		h.eq("CopyMenuItems",0,h.call("CopyMenuItems",m,2,2,dst,1));
		h.eq("copied items",4,h.call("CountMenuItems",dst));h.eq("copy 1","Delta",itemText(h,dst,2));h.eq("copy 2","Gamma",itemText(h,dst,3));h.eq("after","Last",itemText(h,dst,4));
		h.call("GetMenuItemCommandID",dst,2,w);h.eq("copied command ID",ostype("dlta"),h.readLong(w));h.eq("copied disabled",0,h.call("IsMenuItemEnabled",dst,2)&0xff);
		h.eq("CopyMenuItems past the end",-5622,h.call("CopyMenuItems",m,4,3,dst,0));
		// title icons
		int suite=h.call("NewHandle",4);h.eq("SetMenuTitleIcon",0,h.call("SetMenuTitleIcon",m,5,suite));
		int type=h.alloc(4),ic=h.alloc(4);h.eq("GetMenuTitleIcon",0,h.call("GetMenuTitleIcon",m,type,ic));h.eq("title icon type",5,h.readLong(type));h.eq("title icon",suite,h.readLong(ic));
		h.eq("unsupported title icon type",-50,h.call("SetMenuTitleIcon",m,1,suite));
		h.eq("remove title icon",0,h.call("SetMenuTitleIcon",m,0,0));h.call("GetMenuTitleIcon",m,type,ic);h.eq("no title icon",0,h.readLong(type));
		// the root menu stands for the menu bar
		h.call("ClearMenuBar");h.call("InsertMenu",m,0);h.call("InsertMenu",dst,0);
		int root=h.call("AcquireRootMenu");h.check("AcquireRootMenu",root!=0);h.eq("root items",2,h.call("CountMenuItems",root));h.eq("root item text","Edit",itemText(h,root,1));
		h.call("GetMenuItemHierarchicalMenu",root,2,w);h.eq("root item submenu",dst,h.readLong(w));
		h.call("ClearMenuBar");h.eq("SetRootMenu",0,h.call("SetRootMenu",root));h.eq("menu bar back",m,h.call("GetMenuHandle",200));h.eq("menu bar back 2",dst,h.call("GetMenuHandle",202));
		int mbar=h.call("GetMenuBar"),dup=h.alloc(4);h.eq("DuplicateMenuBar",0,h.call("DuplicateMenuBar",mbar,dup));h.check("a copy",h.readLong(dup)!=0&&h.readLong(dup)!=mbar);
		h.eq("same size",h.call("GetHandleSize",mbar),h.call("GetHandleSize",h.readLong(dup)));
		h.eq("IsSystemMenu",0,h.call("IsSystemMenu",m)&0xff);
		h.eq("SetSubmenuParentChoosable",0,h.call("SetSubmenuParentChoosable",m,3,1));h.eq("GetSubmenuParentChoosable",1,h.call("GetSubmenuParentChoosable",m,3)&0xff);
		h.eq("menu bar clock",0,h.call("IsMenuBarClockEnabled")&0xff);h.eq("no clock to enable",-4,h.call("EnableMenuBarClock"));
	}

	static void keys(PpcCarbonHarness h) throws Exception {
		int m=menu(h,210,"Save/S;Save As/S;F1");h.call("SetMenuItemModifiers",m,2,1);h.call("ClearMenuBar");h.call("InsertMenu",m,0);
		h.call("SetMenuItemCommandKey",m,3,1,0x7a);h.call("SetMenuItemModifiers",m,3,8); // F1 as a virtual key, without the command key
		int menuOut=h.alloc(4),itemOut=h.alloc(2);
		h.memory.writeWord(0xa26,0);
		int cmdS=keyEvent(h,'s',1,0x100);
		h.eq("IsMenuKeyEvent query",1,h.call("IsMenuKeyEvent",0,cmdS,2,menuOut,itemOut)&0xff);h.eq("menu",m,h.readLong(menuOut));h.eq("item",1,h.readWord(itemOut));
		h.eq("query only: no title hilited",0,h.readWord(0xa26));
		h.eq("IsMenuKeyEvent",1,h.call("IsMenuKeyEvent",0,cmdS,0,menuOut,itemOut)&0xff);h.eq("title hilited",210,(short)h.readWord(0xa26));h.call("HiliteMenu",0);
		h.eq("shift-cmd-S",1,h.call("IsMenuKeyEvent",m,keyEvent(h,'S',1,0x300),2,menuOut,itemOut)&0xff);h.eq("Save As",2,h.readWord(itemOut));
		h.eq("option-cmd-S: none",0,h.call("IsMenuKeyEvent",0,keyEvent(h,'s',1,0x900),2,menuOut,itemOut)&0xff);h.eq("no menu out",0,h.readLong(menuOut));
		h.eq("s alone: none",0,h.call("IsMenuKeyEvent",0,keyEvent(h,'s',1,0),2,menuOut,itemOut)&0xff);
		h.eq("F1 virtual key",1,h.call("IsMenuKeyEvent",0,keyEvent(h,0x10,0x7a,0),2,menuOut,itemOut)&0xff);h.eq("F1 item",3,h.readWord(itemOut));
		h.call("DisableMenuItem",m,1);
		h.eq("disabled item",0,h.call("IsMenuKeyEvent",0,cmdS,2,menuOut,itemOut)&0xff);
		h.eq("kMenuEventIncludeDisabledItems",1,h.call("IsMenuKeyEvent",0,cmdS,3,menuOut,itemOut)&0xff);
		h.eq("CouldBeMenuKeyEvent",1,h.call("CouldBeMenuKeyEvent",cmdS)&0xff);
		int down=event(h,ostype("mous"),1,0);param(h,down,"kmod","magn",4,0);
		h.eq("a mouse event is no key",0,h.call("IsMenuKeyEvent",0,down,0,menuOut,itemOut)&0xff);
		h.eq("plain click",0,h.call("IsShowContextualMenuEvent",down)&0xff);
		param(h,down,"kmod","magn",4,0x1000);h.eq("control-click",1,h.call("IsShowContextualMenuEvent",down)&0xff);
		int right=event(h,ostype("mous"),1,0);param(h,right,"mbtn","mbtn",2,2);h.eq("secondary button",1,h.call("IsShowContextualMenuEvent",right)&0xff);
		h.eq("IsEventInMask keyDown",1,h.call("IsEventInMask",cmdS,1<<3)&0xff);h.eq("IsEventInMask mouseDown mask",0,h.call("IsEventInMask",cmdS,1<<1)&0xff);
		h.eq("mouse-down in mDownMask",1,h.call("IsEventInMask",down,1<<1)&0xff);
		h.eq("GetEventAttributes",1,h.call("GetEventAttributes",event(h,ostype("test"),1,1)));h.eq("GetEventAttributes none",0,h.call("GetEventAttributes",cmdS));
	}

	static void systemProperties(PpcCarbonHarness h) throws Exception {
		int m=menu(h,220,"One;Two");int v=h.alloc(8),size=h.alloc(4),attr=h.alloc(4);h.memory.writeLong(v,0x11223344);
		h.eq("SetMenuItemSystemProperty",0,h.call("SetMenuItemSystemProperty",m,1,ostype("HZsy"),ostype("tag1"),4,v));
		h.eq("not a regular property",-5604,h.call("GetMenuItemProperty",m,1,ostype("HZsy"),ostype("tag1"),4,size,v+4));
		h.eq("GetMenuItemSystemProperty",0,h.call("GetMenuItemSystemProperty",m,1,ostype("HZsy"),ostype("tag1"),4,size,v+4));h.eq("value",0x11223344,h.readLong(v+4));
		h.eq("GetMenuItemSystemPropertySize",0,h.call("GetMenuItemSystemPropertySize",m,1,ostype("HZsy"),ostype("tag1"),size));h.eq("size",4,h.readLong(size));
		h.eq("ChangeMenuItemSystemPropertyAttributes",0,h.call("ChangeMenuItemSystemPropertyAttributes",m,1,ostype("HZsy"),ostype("tag1"),1,0));
		h.eq("GetMenuItemSystemPropertyAttributes",0,h.call("GetMenuItemSystemPropertyAttributes",m,1,ostype("HZsy"),ostype("tag1"),attr));h.eq("attributes",1,h.readLong(attr));
		h.eq("RemoveMenuItemSystemProperty",0,h.call("RemoveMenuItemSystemProperty",m,1,ostype("HZsy"),ostype("tag1")));
		h.eq("removed",-5604,h.call("GetMenuItemSystemPropertySize",m,1,ostype("HZsy"),ostype("tag1"),size));
		h.eq("creator 0",-5603,h.call("SetMenuItemSystemProperty",m,1,0,ostype("tag1"),4,v));
		int w=window(h),out=h.alloc(4);h.eq("CreatePushButtonControl",0,h.call("CreatePushButtonControl",w,rect(h,10,10,30,80),h.cfstr("OK"),out));int k=h.readLong(out);
		h.eq("SetControlSystemProperty",0,h.call("SetControlSystemProperty",k,ostype("HZsy"),ostype("tag2"),4,v));
		h.check("not a regular control property",h.call("GetControlPropertySize",k,ostype("HZsy"),ostype("tag2"),size)!=0);
		h.eq("GetControlSystemProperty",0,h.call("GetControlSystemProperty",k,ostype("HZsy"),ostype("tag2"),4,size,v+4));h.eq("control value",0x11223344,h.readLong(v+4));
		h.eq("GetControlSystemPropertySize",0,h.call("GetControlSystemPropertySize",k,ostype("HZsy"),ostype("tag2"),size));
		h.eq("ChangeControlSystemPropertyAttributes",0,h.call("ChangeControlSystemPropertyAttributes",k,ostype("HZsy"),ostype("tag2"),3,1));
		h.call("GetControlSystemPropertyAttributes",k,ostype("HZsy"),ostype("tag2"),attr);h.eq("control attributes",2,h.readLong(attr));
		h.eq("RemoveControlSystemProperty",0,h.call("RemoveControlSystemProperty",k,ostype("HZsy"),ostype("tag2")));
		h.eq("control removed",-5604,h.call("RemoveControlSystemProperty",k,ostype("HZsy"),ostype("tag2")));
	}

	static void definitions(PpcCarbonHarness h) throws Exception {
		int m=menu(h,230,"One;Two Two;Three");h.call("SetMenuTitle",m,h.pstr("A Title"));
		h.call("CalcMenuSize",m);int width=h.call("GetMenuWidth",m),height=h.call("GetMenuHeight",m);h.check("CalcMenuSize",width>0&&height==57);
		h.call("SetMenuWidth",m,0);h.call("SetMenuHeight",m,0);int r=h.alloc(8),which=h.alloc(2);
		h.call("StandardMDEF",2,m,r,0,which);h.eq("StandardMDEF size: width as MDEF 0",width,h.call("GetMenuWidth",m));h.eq("height",height,h.call("GetMenuHeight",m));
		h.call("SetMenuWidth",m,1);h.call("CallMenuDef",2,m,r,0,which);h.eq("CallMenuDef: the standard definition",width,h.call("GetMenuWidth",m));
		h.memory.writeWord(which,0);h.call("StandardMDEF",7,m,r,0,which);h.eq("kMenuThemeSavvyMsg",0x7473,h.readWord(which));
		h.call("SetRect",r,10,20,110,77);h.memory.writeWord(which,2);h.call("StandardMDEF",5,m,r,0,which);
		h.eq("item rect top",39,h.readWord(r));h.eq("item rect bottom",58,h.readWord(r+4));h.eq("item rect left",10,h.readWord(r+2));
		h.memory.writeWord(which,2);h.call("StandardMDEF",3,m,r,(100<<16)|200,which); // swapped: v = left, h = top
		h.eq("pop-up top",181,(short)h.readWord(r));h.eq("pop-up left",100,(short)h.readWord(r+2));h.eq("pop-up right",100+width,(short)h.readWord(r+6));h.eq("menu top",181,(short)h.readWord(which));
		int w=window(h);h.call("ShowWindow",w);h.call("SetPortWindowPort",w);h.call("SetRect",r,0,0,width,height);
		h.call("StandardMDEF",0,m,r,0,0); // draws in the current port
		h.memory.writeWord(which,0);h.call("StandardMDEF",1,m,r,(25<<16)|5,which);h.eq("mChooseMsg item 2",2,(short)h.readWord(which));
		h.call("DisableMenuItem",m,3);h.call("StandardMDEF",1,m,r,(45<<16)|5,which);h.eq("disabled item not chosen",0,(short)h.readWord(which));
		int td=h.alloc(24);h.memory.writeLong(td,m);h.call("StandardMDEF",10,m,r,(45<<16)|5,td);h.eq("find: under the mouse",3,h.readWord(td+6));h.eq("find: not selectable",0,h.readWord(td+4));h.eq("find: rect top",38,h.readWord(td+8));
		h.memory.writeWord(which,0);h.call("CarbonLibWrapperMDEF",8,m,r,0,which);h.eq("wrapper init",0,h.readWord(which));
		h.memory.writeLong(td+4,0);h.call("CarbonLibWrapperMDEF",10,m,r,(5<<16)|5,td);h.eq("wrapper find via mChooseMsg",1,h.readWord(td+4));
		// the menu bar definition
		h.call("ClearMenuBar");h.call("InsertMenu",m,0);
		int mbar=h.readWord(0xbaa);h.eq("MBDF height",mbar,h.call("CarbonLibDefaultMBDF",0,6,0,0));
		h.eq("MBDF hit below the bar",-1,h.call("CarbonLibDefaultMBDF",0,1,0,((mbar+5)<<16)|20));
		int list=h.readLong(h.readLong(0xa1c)),left=(short)h.readWord(list+10);h.eq("MBDF hit on the title",6,h.call("CarbonLibDefaultMBDF",0,1,0,(2<<16)|(left+2)));
		int rp=h.call("CarbonLibDefaultMBDF",0,9,0,6);h.eq("MBDF title rect left",left,(short)h.readWord(rp+2));
		// the pop-up button CDEF: the Control Manager's own part testing
		int out=h.alloc(4);int pm=menu(h,231,"Red;Green");h.call("InsertMenu",pm,-1);
		h.eq("CreatePopupButtonControl",0,h.call("CreatePopupButtonControl",w,rect(h,100,10,120,150),h.cfstr("Colour:"),231,0,-1,0,0,out));int popup=h.readLong(out);
		h.check("PopupButtonCDEF testCntl",h.call("PopupButtonCDEF",0,popup,1,(110<<16)|100)!=0);h.eq("PopupButtonCDEF outside",0,h.call("PopupButtonCDEF",0,popup,1,(5<<16)|5));
		h.eq("ScrollMenuImage",0,h.call("ScrollMenuImage",m,r,0,-19,0));h.eq("EraseMenuBackground",0,h.call("EraseMenuBackground",m,r,0));
		h.call("DisposeWindow",w);
	}

	static void objectClasses(PpcCarbonHarness h) throws Exception {
		List<Integer> seen=new ArrayList<Integer>();
		int windowHandler=handler(h,(ref,e,ud)->{int kind=h.call("GetEventKind",e);seen.add(kind);h.eq("userData",0x1234,ud);
			if(kind==1003){int part=h.alloc(2);h.memory.writeWord(part,4);h.call("SetEventParameter",e,ostype("wdpc"),ostype("wdpt"),2,part);return 0;} // kEventWindowHitTest: wInGoAway
			if(kind==1004){int f=h.alloc(4);h.memory.writeLong(f,0);h.call("SetEventParameter",e,ostype("wftr"),ostype("magn"),4,f);return 0;}
			return -9874;});
		int out=h.alloc(4);
		h.eq("RegisterToolboxObjectClass",0,h.call("RegisterToolboxObjectClass",h.cfstr("com.test.window"),0,3,types(h,ostype("wind"),1003,1004,1002),windowHandler,0x1234,out));
		int windowClass=h.readLong(out);h.check("class ref",windowClass!=0);
		h.eq("duplicate class ID",-50,h.call("RegisterToolboxObjectClass",h.cfstr("com.test.window"),0,0,0,windowHandler,0,out));
		int spec=h.alloc(8);h.memory.writeLong(spec,1);h.memory.writeLong(spec+4,windowClass);
		int wout=h.alloc(4);h.eq("CreateCustomWindow with an object class",0,h.call("CreateCustomWindow",spec,6,0,rect(h,80,80,200,300),wout));int w=h.readLong(wout);h.check("window",w!=0);
		h.call("ShowWindow",w);
		h.eq("CarbonLibObjectWDEF hit test",4,h.call("CarbonLibObjectWDEF",0,w,1,(100<<16)|100));
		h.check("the class saw its events: "+seen,seen.contains(1003));
		h.eq("in use",-50,h.call("UnregisterToolboxObjectClass",windowClass));
		h.memory.writeLong(spec+4,0x1000);h.eq("unknown class",-50,h.call("CreateCustomWindow",spec,6,0,rect(h,80,80,200,300),wout));
		// a control class
		List<Integer> controlSeen=new ArrayList<Integer>();
		int controlHandler=handler(h,(ref,e,ud)->{int kind=h.call("GetEventKind",e);controlSeen.add(kind);
			if(kind==3){int part=h.alloc(2);h.memory.writeWord(part,10);h.call("SetEventParameter",e,ostype("cprt"),ostype("cprt"),2,part);return 0;} // kEventControlHitTest
			if(kind==1000){int f=h.alloc(4);h.memory.writeLong(f,2);h.call("SetEventParameter",e,ostype("cftr"),ostype("magn"),4,f);return 0;}  // kEventControlInitialize: kControlSupportsFocus
			return kind==4?0:-9874;});
		h.eq("register control class",0,h.call("RegisterToolboxObjectClass",h.cfstr("com.test.control"),0,3,types(h,ostype("cntl"),3,4,1000),controlHandler,0,out));int controlClass=h.readLong(out);
		int cspec=h.alloc(8);h.memory.writeLong(cspec,1);h.memory.writeLong(cspec+4,controlClass);
		h.eq("CreateCustomControl with an object class",0,h.call("CreateCustomControl",w,rect(h,10,10,40,60),cspec,0,out));int k=h.readLong(out);h.check("control",k!=0);
		h.eq("TestControl through the class",10,h.call("TestControl",k,(20<<16)|20)&0xffff);
		h.check("the control class saw its events: "+controlSeen,controlSeen.contains(3));
		// a subclass of the window class: unhandled events go to the base
		h.eq("register subclass",0,h.call("RegisterToolboxObjectClass",h.cfstr("com.test.sub"),windowClass,0,0,0,0,out));int sub=h.readLong(out);
		h.eq("base in use by the subclass",-50,h.call("UnregisterToolboxObjectClass",windowClass));
		h.eq("unregister the subclass",0,h.call("UnregisterToolboxObjectClass",sub));
		h.eq("unregister unknown",-50,h.call("UnregisterToolboxObjectClass",sub));
		h.eq("private TB instance calls",-4,h.call("InstallTBInstanceDefinition",0,0,0));
	}
}
