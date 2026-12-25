import java.util.ArrayList;
import java.util.List;

/**
 * The Data Browser (PpcDataBrowser) inside a headless Carbon program: a list-view browser in a window, callbacks written as
 * native routines wrapped with the New...UPP calls, items, columns, sorting through the compare callback, selection,
 * notifications, drawing into the window, clicks, keys, containers and scrolling.
 */
public final class PpcDataBrowserTest {
	static final int LIST_VIEW=0x6c737476,TEXT=0x74657874,NAME=1024,SIZE=1025;
	static final int ADDED=1,REMOVED=2,SELECTED=5,DESELECTED=6,DOUBLE_CLICKED=7,OPENED=8,CLOSED=10,SELECTION_CHANGED=14;
	static final String[] NAMES={"","Delta","alpha","Charlie","bravo"};

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("DataBrowser",PpcDataBrowserTest::listView);
		PpcCarbonHarness.run("DataBrowserKinds",PpcDataBrowserTest::columnKinds);
		System.exit(0);
	}

	static String name(int item){return item<NAMES.length?NAMES[item]:item==31?"child one":item==32?"child two":"item "+item;}

	static void listView(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;
		// a visible document window, its port current
		int rect=h.alloc(8);h.call("SetRect",rect,50,50,450,350);int out=h.alloc(4);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,rect,out));int window=h.readLong(out);
		h.call("ShowWindow",window);h.call("SetPortWindowPort",window);
		// the browser
		h.call("SetRect",rect,10,10,310,210);
		h.eq("CreateDataBrowserControl",0,h.call("CreateDataBrowserControl",window,rect,LIST_VIEW,out));int browser=h.readLong(out);
		h.check("a control",browser!=0&&h.readLong(browser)!=0);
		h.eq("the control's owner",window,h.call("GetControlOwner",browser));
		int style=h.alloc(4);h.call("GetDataBrowserViewStyle",browser,style);h.eq("view style",LIST_VIEW,h.readLong(style));

		// callbacks: item data (names, sizes, item 3 a container), comparison by name, notifications recorded
		final int[] pulls={0},compares={0};final List<int[]> notes=new ArrayList<int[]>();final int[] browserRef={browser};
		int dataTv=rt.nativeVector("test itemData",(r,c)->{
			int item=r.arg(1),property=r.arg(2),ref=r.arg(3),set=r.arg(4)&0xff;
			if(set!=0){r.ret(-4979);return;}
			switch(property){
				case NAME:pulls[0]++;in(h,"SetDataBrowserItemDataText",ref,in(h,"CFStringCreateWithCString",0,cstr(h,name(item)),0));r.ret(0);return;
				case SIZE:pulls[0]++;in(h,"SetDataBrowserItemDataText",ref,in(h,"CFStringCreateWithCString",0,cstr(h,Integer.toString(item*100)),0));r.ret(0);return;
				case 4:in(h,"SetDataBrowserItemDataBooleanValue",ref,item==3?1:0);r.ret(0);return; // kDataBrowserItemIsContainerProperty
				default:r.ret(-4972);
			}});
		int compareTv=rt.nativeVector("test compare",(r,c)->{compares[0]++;int a=r.arg(1),b=r.arg(2);r.ret(name(a).compareToIgnoreCase(name(b))<0?1:0);});
		int notifyTv=rt.nativeVector("test notify",(r,c)->{
			int item=r.arg(1),message=r.arg(2);notes.add(new int[]{item,message});
			if(message==OPENED&&item==3){int ids=h.rt.allocate(8,4);h.memory.writeLong(ids,31);h.memory.writeLong(ids+4,32);in(h,"AddDataBrowserItems",browserRef[0],3,2,ids,0);}});
		int callbacks=h.alloc(44);
		h.eq("InitDataBrowserCallbacks",0,h.call("InitDataBrowserCallbacks",callbacks));
		h.memory.writeLong(callbacks+4,h.call("NewDataBrowserItemDataUPP",dataTv));
		h.memory.writeLong(callbacks+8,h.call("NewDataBrowserItemCompareUPP",compareTv));
		h.memory.writeLong(callbacks+12,h.call("NewDataBrowserItemNotificationUPP",notifyTv));
		h.eq("SetDataBrowserCallbacks",0,h.call("SetDataBrowserCallbacks",browser,callbacks));
		int back=h.alloc(44);h.call("GetDataBrowserCallbacks",browser,back);h.eq("callbacks read back",h.readLong(callbacks+8),h.readLong(back+8));

		// columns
		h.eq("add Name column",0,h.call("AddDataBrowserListViewColumn",browser,columnDesc(h,NAME,"Name"),-1));
		h.eq("add Size column",0,h.call("AddDataBrowserListViewColumn",browser,columnDesc(h,SIZE,"Size"),-1));
		int n=h.alloc(4);h.call("GetDataBrowserTableViewColumnCount",browser,n);h.eq("column count",2,h.readLong(n));
		h.call("GetDataBrowserTableViewColumnProperty",browser,1,n);h.eq("second column",SIZE,h.readLong(n));
		h.eq("named width",0,h.call("SetDataBrowserTableViewNamedColumnWidth",browser,NAME,150));
		int w16=h.alloc(2);h.call("GetDataBrowserTableViewNamedColumnWidth",browser,NAME,w16);h.eq("width back",150,h.readWord(w16));
		h.eq("unknown column",-4972,h.call("GetDataBrowserTableViewNamedColumnWidth",browser,999,w16));

		// items
		int ids=h.alloc(16);for(int i=0;i<4;i++)h.memory.writeLong(ids+4*i,i+1);
		h.eq("AddDataBrowserItems",0,h.call("AddDataBrowserItems",browser,0,4,ids,0));
		h.eq("added notifications",4,count(notes,ADDED));
		h.eq("GetDataBrowserItemCount",0,h.call("GetDataBrowserItemCount",browser,0,0,-1,n));h.eq("count",4,h.readLong(n));
		int handle=h.call("NewHandle",0);h.eq("GetDataBrowserItems",0,h.call("GetDataBrowserItems",browser,0,0,-1,handle));
		h.eq("handle size",16,h.call("GetHandleSize",handle));h.eq("first item",1,h.readLong(h.readLong(handle)));h.eq("last item",4,h.readLong(h.readLong(handle)+12));

		// sorting through the compare callback, both orders
		h.eq("SetDataBrowserSortProperty",0,h.call("SetDataBrowserSortProperty",browser,NAME));
		h.check("compare callback used",compares[0]>0);
		h.eq("sorted rows","2,4,3,1",rows(h,browser,4));
		h.call("SetDataBrowserSortOrder",browser,2);h.eq("decreasing","1,3,4,2",rows(h,browser,4));
		h.call("SetDataBrowserSortOrder",browser,1);
		int row=h.alloc(4);h.call("GetDataBrowserTableViewItemRow",browser,3,row);h.eq("row of Charlie",2,h.readLong(row));

		// programmatic selection with notifications
		notes.clear();
		h.memory.writeLong(ids,1);h.memory.writeLong(ids+4,2);
		h.call("SetDataBrowserSelectedItems",browser,2,ids,1); // assign
		h.eq("1 selected",1,h.call("IsDataBrowserItemSelected",browser,1)&0xff);h.eq("3 not selected",0,h.call("IsDataBrowserItemSelected",browser,3)&0xff);
		h.eq("selected notifications",2,count(notes,SELECTED));h.eq("selection-set notification",1,count(notes,SELECTION_CHANGED));
		h.call("GetDataBrowserItemCount",browser,0,0,1,n);h.eq("selected count",2,h.readLong(n));
		h.memory.writeLong(ids,2);h.memory.writeLong(ids+4,3);h.call("SetDataBrowserSelectedItems",browser,2,ids,2); // toggle
		h.eq("toggled: 1 3 (row order)","3,1",selected(h,browser));
		int first=h.alloc(4),last=h.alloc(4);h.call("GetDataBrowserSelectionAnchor",browser,first,last);h.eq("anchor first (row order)",3,h.readLong(first));h.eq("anchor last",1,h.readLong(last));

		// drawing pulls the data and paints the header in Platinum grey
		pulls[0]=0;h.call("Draw1Control",browser);
		h.check("drawing pulled item data",pulls[0]>=8);
		int rgb=h.alloc(8);h.call("GetCPixel",200,15,rgb);h.eq("header grey",0xdd,h.readWord(rgb)>>>8);
		h.call("GetCPixel",100,15,rgb);h.eq("sorted header darker",0xbb,h.readWord(rgb)>>>8);
		snapshot(h,"-list");
		h.call("GetCPixel",200,100,rgb);h.eq("empty row area white",0xff,h.readWord(rgb)>>>8);
		pulls[0]=0;h.eq("UpdateDataBrowserItems",0,h.call("UpdateDataBrowserItems",browser,0,0,0,0,0));h.check("update pulled item data again",pulls[0]>=8);
		int bounds=h.alloc(8);h.eq("part bounds",0,h.call("GetDataBrowserItemPartBounds",browser,4,NAME,0,bounds));
		h.eq("row 1 top",11+16+16,(short)h.readWord(bounds));h.eq("name column left",11,(short)h.readWord(bounds+2));h.eq("name column right",161,(short)h.readWord(bounds+6));
		h.eq("missing item",-4971,h.call("GetDataBrowserItemPartBounds",browser,77,NAME,0,bounds));

		// clicks: a plain click selects one item, the second one is a double click; Shift extends, Command toggles
		notes.clear();
		int pt=(35<<16)|40; // row 0 = alpha (item 2)
		h.eq("HandleControlClick part",24,h.call("HandleControlClick",browser,pt,0,0));
		h.eq("click selects only alpha","2",selected(h,browser));
		h.check("deselection notified",count(notes,DESELECTED)==2&&count(notes,SELECTED)==1);
		h.call("HandleControlClick",browser,pt,0,0);h.eq("double click",1,count(notes,DOUBLE_CLICKED));
		h.call("HandleControlClick",browser,((35+32)<<16)|40,0x200,0);h.eq("shift extends","2,4,3",selected(h,browser));
		h.call("HandleControlClick",browser,((35+16)<<16)|40,0x100,0);h.eq("command toggles","2,3",selected(h,browser));
		int slot=h.alloc(4);h.eq("FindControl",24,h.call("FindControl",pt,window,slot));h.eq("found browser",browser,h.readLong(slot));

		// keys: down arrow moves the selection
		h.call("HandleControlClick",browser,pt,0,0);h.call("HandleControlKey",browser,0x7d,0x1f,0);h.eq("down arrow","4",selected(h,browser));
		h.call("HandleControlKey",browser,0x7e,0x1e,0);h.eq("up arrow","2",selected(h,browser));
		h.call("HandleControlKey",browser,0,'c',0);h.eq("type-select","3",selected(h,browser));

		// a header click sorts by that column again, the other way
		h.call("HandleControlClick",browser,(15<<16)|40,0,0);h.eq("header click reverses","1,3,4,2",rows(h,browser,4));
		h.call("HandleControlClick",browser,(15<<16)|40,0,0);h.eq("and back","2,4,3,1",rows(h,browser,4));

		// containers under the disclosure column: opening asks the program for the items, closing removes them
		h.eq("disclosure column",0,h.call("SetDataBrowserListViewDisclosureColumn",browser,NAME,1));
		notes.clear();
		h.eq("disclosure part",0,h.call("GetDataBrowserItemPartBounds",browser,3,NAME,0x64697363,bounds));
		int tv=((short)h.readWord(bounds)+(short)h.readWord(bounds+4))/2,th=((short)h.readWord(bounds+2)+(short)h.readWord(bounds+6))/2;
		h.call("HandleControlClick",browser,(tv<<16)|th,0,0);
		h.eq("opened notification",1,count(notes,OPENED));
		h.call("GetDataBrowserItemCount",browser,0,1,-1,n);h.eq("recursive count",6,h.readLong(n));
		h.call("GetDataBrowserItemCount",browser,0,0,-1,n);h.eq("top-level count",4,h.readLong(n));
		h.call("GetDataBrowserItemCount",browser,3,0,-1,n);h.eq("children",2,h.readLong(n));
		h.call("GetDataBrowserItemState",browser,3,n);h.check("open state",(h.readLong(n)&2)!=0);
		h.call("GetDataBrowserTableViewItemRow",browser,31,row);h.eq("child row",3,h.readLong(row));
		h.call("HandleControlClick",browser,((35+48)<<16)|60,0,0);snapshot(h,"-open");
		h.eq("child indented",11+16+16,(short)(h.call("GetDataBrowserItemPartBounds",browser,31,NAME,0x2d2d2d2d,bounds)==0?h.readWord(bounds+2):0));
		notes.clear();h.call("CloseDataBrowserContainer",browser,3);
		h.eq("children removed",2,count(notes,REMOVED));h.eq("closed",1,count(notes,CLOSED));
		h.call("GetDataBrowserItemCount",browser,0,1,-1,n);h.eq("count after close",4,h.readLong(n));

		// ForEachDataBrowserItem through a DataBrowserItemUPP
		final List<Integer> seen=new ArrayList<Integer>();
		int eachTv=rt.nativeVector("test each",(r,c)->{seen.add(r.arg(0));h.eq("clientData",1234,r.arg(2));});
		h.call("ForEachDataBrowserItem",browser,0,0,-1,h.call("NewDataBrowserItemUPP",eachTv),1234);
		h.eq("ForEach order","[2, 4, 3, 1]",seen.toString());

		// scrolling
		int many=h.alloc(400);for(int i=0;i<100;i++)h.memory.writeLong(many+4*i,100+i);h.call("AddDataBrowserItems",browser,0,100,many,0);
		h.call("SetDataBrowserScrollPosition",browser,50,0);int top=h.alloc(4),left=h.alloc(4);h.call("GetDataBrowserScrollPosition",browser,top,left);h.eq("scroll top",50,h.readLong(top));
		h.call("RevealDataBrowserItem",browser,2,0,0);h.call("GetDataBrowserScrollPosition",browser,top,left);h.eq("revealed first row",0,h.readLong(top));
		h.eq("select all enabled",1,h.call("EnableDataBrowserEditCommand",browser,0x73616c6c)&0xff);
		h.call("ExecuteDataBrowserEditCommand",browser,0x73616c6c);h.call("GetDataBrowserItemCount",browser,0,0,1,n);h.eq("all selected",104,h.readLong(n));

		// removal of everything, then disposal
		notes.clear();h.eq("RemoveDataBrowserItems",0,h.call("RemoveDataBrowserItems",browser,0,0,0,0));
		h.eq("removed notifications",104,count(notes,REMOVED));
		h.call("GetDataBrowserItemCount",browser,0,1,-1,n);h.eq("empty",0,h.readLong(n));
		h.call("DisposeControl",browser);
		h.eq("disposed browser",-50,h.call("GetDataBrowserItemCount",browser,0,1,-1,n));
		h.call("DisposeWindow",window);
	}

	static final int CHECK=0x63686278,DATE=0x64617465,CUSTOM=0x3f3f3f3f,COLUMN_VIEW=0x636c6d76,DONE=1026,WHEN=1027,DRAWN=1028;

	/** A browser without a compare callback (the default sort by the item data), check box, date and custom columns; the column view. */
	static void columnKinds(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;
		int rect=h.alloc(8);h.call("SetRect",rect,50,50,450,350);int out=h.alloc(4);
		h.call("CreateNewWindow",6,0x1f,rect,out);int window=h.readLong(out);h.call("ShowWindow",window);h.call("SetPortWindowPort",window);
		h.call("SetRect",rect,10,10,310,210);h.call("CreateDataBrowserControl",window,rect,LIST_VIEW,out);int browser=h.readLong(out);
		final int[] done={0,1,0,1,0,0},sets={0},drawn={0};
		int dataTv=rt.nativeVector("kinds itemData",(r,c)->{
			int item=r.arg(1),property=r.arg(2),ref=r.arg(3),set=r.arg(4)&0xff;
			if(property==DONE&&set!=0){int v=r.allocate(2,2);in(h,"GetDataBrowserItemDataButtonValue",ref,v);done[item]=h.memory.readWord(v);sets[0]++;r.ret(0);return;}
			switch(property){
				case NAME:in(h,"SetDataBrowserItemDataText",ref,in(h,"CFStringCreateWithCString",0,cstr(h,name(item)),0));break;
				case DONE:in(h,"SetDataBrowserItemDataButtonValue",ref,done[item]);break;
				case WHEN:in(h,"SetDataBrowserItemDataDateTime",ref,0xb0000000+item*86400);break;
				default:r.ret(-4972);return;
			}
			r.ret(0);});
		int drawTv=rt.nativeVector("kinds drawItem",(r,c)->{drawn[0]++;int re=r.arg(4);h.check("custom rect",(short)h.memory.readWord(re+6)>(short)h.memory.readWord(re+2));in(h,"PaintRect",re);});
		int callbacks=h.alloc(44);h.call("InitDataBrowserCallbacks",callbacks);h.memory.writeLong(callbacks+4,h.call("NewDataBrowserItemDataUPP",dataTv));h.call("SetDataBrowserCallbacks",browser,callbacks);
		int custom=h.alloc(32);h.eq("InitDataBrowserCustomCallbacks",0,h.call("InitDataBrowserCustomCallbacks",custom));h.memory.writeLong(custom+4,h.call("NewDataBrowserDrawItemUPP",drawTv));
		h.eq("SetDataBrowserCustomCallbacks",0,h.call("SetDataBrowserCustomCallbacks",browser,custom));
		h.call("SetDataBrowserHasScrollBars",browser,0,1);h.call("SetDataBrowserTableViewHiliteStyle",browser,1);
		int d=columnDesc(h,NAME,"Name");h.call("AddDataBrowserListViewColumn",browser,d,-1);
		d=columnDesc(h,DONE,"Done");h.memory.writeLong(d+4,CHECK);h.memory.writeLong(d+8,1|(1<<18));h.call("AddDataBrowserListViewColumn",browser,d,-1);
		d=columnDesc(h,WHEN,"Date");h.memory.writeLong(d+4,DATE);h.call("AddDataBrowserListViewColumn",browser,d,-1);
		d=columnDesc(h,DRAWN,"");h.memory.writeLong(d+4,CUSTOM);h.call("AddDataBrowserListViewColumn",browser,d,-1);
		int w=h.alloc(2);for(int p:new int[]{NAME,DONE,WHEN,DRAWN})h.call("SetDataBrowserTableViewNamedColumnWidth",browser,p,p==NAME?100:p==WHEN?120:30);
		h.call("AddDataBrowserItems",browser,0,4,0,0); // NIL items: IDs 1..4
		h.call("SetDataBrowserSortProperty",browser,NAME);h.eq("default sort by text","2,4,3,1",rows(h,browser,4));
		h.call("SetDataBrowserSortProperty",browser,DONE);h.eq("default sort by button value (stable)","2,4,3,1",rows(h,browser,4));
		h.call("SetDataBrowserSortProperty",browser,WHEN);h.call("SetDataBrowserSortOrder",browser,2);h.eq("dates decreasing","4,3,2,1",rows(h,browser,4));
		drawn[0]=0;h.call("Draw1Control",browser);h.eq("custom column drawn by the program",4,drawn[0]);
		snapshot(h,"-kinds");
		// the check box of the first row (item 4, unchecked): the program gets a set request with the new value
		int bounds=h.alloc(8);h.eq("check box cell",0,h.call("GetDataBrowserItemPartBounds",browser,4,DONE,0,bounds));
		int v=((short)h.readWord(bounds)+(short)h.readWord(bounds+4))/2,hh=((short)h.readWord(bounds+2)+(short)h.readWord(bounds+6))/2;
		h.call("HandleControlClick",browser,(v<<16)|hh,0,0);h.eq("set request",1,sets[0]);h.eq("checked",1,done[4]);
		// a user state round trip
		h.call("SetDataBrowserTableViewNamedColumnWidth",browser,NAME,77);h.call("GetDataBrowserUserState",browser,out);int state=h.readLong(out);h.check("state data",state!=0);
		h.call("SetDataBrowserTableViewNamedColumnWidth",browser,NAME,50);h.eq("SetDataBrowserUserState",0,h.call("SetDataBrowserUserState",browser,state));
		h.call("GetDataBrowserTableViewNamedColumnWidth",browser,NAME,w);h.eq("width restored",77,h.readWord(w));
		h.call("DisposeControl",browser);

		// the column view: the target's items in the first column, a container's in the next one
		final List<int[]> notes=new ArrayList<int[]>();final int[] ref={0};
		int selfTv=rt.nativeVector("column itemData",(r,c)->{int item=r.arg(1),property=r.arg(2),dref=r.arg(3);
			if(property==8)in(h,"SetDataBrowserItemDataText",dref,in(h,"CFStringCreateWithCString",0,cstr(h,"item "+item),0));
			else if(property==4)in(h,"SetDataBrowserItemDataBooleanValue",dref,item==12?1:0);else{r.ret(-4972);return;}
			r.ret(0);});
		int noteTv=rt.nativeVector("column notify",(r,c)->{int item=r.arg(1),message=r.arg(2);notes.add(new int[]{item,message});
			if(message==OPENED){int ids=r.allocate(8,4);if(item==1){h.memory.writeLong(ids,11);h.memory.writeLong(ids+4,12);in(h,"AddDataBrowserItems",ref[0],1,2,ids,0);}
				else if(item==12){h.memory.writeLong(ids,121);in(h,"AddDataBrowserItems",ref[0],12,1,ids,0);}}});
		h.eq("column view",0,h.call("CreateDataBrowserControl",window,rect,COLUMN_VIEW,out));int cv=h.readLong(out);ref[0]=cv;
		h.memory.writeLong(callbacks+4,h.call("NewDataBrowserItemDataUPP",selfTv));h.memory.writeLong(callbacks+12,h.call("NewDataBrowserItemNotificationUPP",noteTv));
		h.call("SetDataBrowserCallbacks",cv,callbacks);
		h.eq("SetDataBrowserTarget",0,h.call("SetDataBrowserTarget",cv,1));
		h.eq("target opened",1,count(notes,OPENED));
		int n=h.alloc(4);h.call("GetDataBrowserItemCount",cv,0,0,-1,n);h.eq("first column",2,h.readLong(n));
		h.eq("container part",0,h.call("GetDataBrowserItemPartBounds",cv,12,0,0,bounds));
		v=((short)h.readWord(bounds)+(short)h.readWord(bounds+4))/2;hh=((short)h.readWord(bounds+2)+(short)h.readWord(bounds+6))/2;
		h.call("HandleControlClick",cv,(v<<16)|hh,0,0);
		h.eq("container opened as the next column",2,count(notes,OPENED));
		h.call("GetDataBrowserColumnViewPathLength",cv,n);h.eq("path length",1,h.readLong(n));
		h.call("GetDataBrowserItemCount",cv,12,0,-1,n);h.eq("second column",1,h.readLong(n));
		h.eq("12 selected",1,h.call("IsDataBrowserItemSelected",cv,12)&0xff);
		h.call("HandleControlKey",cv,0x7c,0x1d,0);h.eq("right arrow into the next column",1,h.call("IsDataBrowserItemSelected",cv,121)&0xff);
		h.call("Draw1Control",cv);snapshot(h,"-column");
		h.call("DisposeWindow",window);
	}

	/** With -Ddbtest.png=<file>: the browser's pixels (window-local 0..320 x 0..220) as a PNG, to look at. */
	static void snapshot(PpcCarbonHarness h,String suffix) throws Exception {
		String file=System.getProperty("dbtest.png");if(file==null)return;
		java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(320,220,java.awt.image.BufferedImage.TYPE_INT_RGB);int rgb=h.alloc(8);
		for(int y=0;y<220;y++)for(int x=0;x<320;x++){h.call("GetCPixel",x,y,rgb);img.setRGB(x,y,(h.readWord(rgb)>>>8)<<16|(h.readWord(rgb+2)>>>8)<<8|h.readWord(rgb+4)>>>8);}
		javax.imageio.ImageIO.write(img,"png",new java.io.File(file+suffix+".png"));
	}

	/** A CarbonLib call from inside a native callback (which may only throw emulator exceptions). */
	static int in(PpcCarbonHarness h,String name,int... args) throws M68kException {try{return h.call(name,args);}catch(M68kException|RuntimeException e){throw e;}catch(Exception e){throw new RuntimeException(e);}}
	static int cstr(PpcCarbonHarness h,String s) throws M68kException {byte[] b=s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);int p=h.rt.allocate(b.length+1,4);h.memory.load(p,b);return p;}
	/** A DataBrowserListViewColumnDesc (mac68k alignment: 12 + 46 bytes). */
	static int columnDesc(PpcCarbonHarness h,int property,String title) throws Exception {
		int p=h.alloc(64);h.memory.writeLong(p,property);h.memory.writeLong(p+4,TEXT);h.memory.writeLong(p+8,(1<<17)|(1<<18));
		int hd=p+12;h.memory.writeWord(hd+4,40);h.memory.writeWord(hd+6,400);h.memory.writeLong(hd+10,h.cfstr(title));h.memory.writeWord(hd+14,1);
		return p;
	}
	static int count(List<int[]> notes,int message){int n=0;for(int[] e:notes)if(e[1]==message)n++;return n;}
	static String rows(PpcCarbonHarness h,int browser,int n) throws Exception {
		StringBuilder sb=new StringBuilder();int out=h.alloc(4);
		for(int i=0;i<n;i++){h.eq("row "+i,0,h.call("GetDataBrowserTableViewItemID",browser,i,out));if(sb.length()>0)sb.append(',');sb.append(h.readLong(out));}
		return sb.toString();
	}
	static String selected(PpcCarbonHarness h,int browser) throws Exception {
		int handle=h.call("NewHandle",0);h.call("GetDataBrowserItems",browser,0,1,1,handle);int n=h.call("GetHandleSize",handle)/4;
		StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++){if(sb.length()>0)sb.append(',');sb.append(h.readLong(h.readLong(handle)+4*i));}
		return sb.toString();
	}
}
