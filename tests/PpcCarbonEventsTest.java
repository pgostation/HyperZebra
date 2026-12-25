import java.util.ArrayList;
import java.util.List;

/**
 * The Carbon Event Manager of PpcCarbon as a Carbon program uses it: handlers on the application and on windows (most
 * recently installed first, CallNextEventHandler running the rest of the chain), events made with CreateEvent and sent
 * with SendEventToEventTarget, the event queue (PostEventToQueue, ReceiveNextEvent, flushing), parameters with their
 * integer coercions, timers and RunApplicationEventLoop ended by QuitApplicationEventLoop from a timer, window modality,
 * sheets, groups and the other Carbon window calls, the window events the Window Manager calls send (Shown/Hidden,
 * BoundsChanging/Changed), windows found by class, a custom definition's kWindowMsgGetRegion, keys typed into a focused
 * MLTE object, Launch Services' extension parsing, and a pen tablet's data on mouse events (kEventParamTabletPointRec) and
 * its proximity events. Headless.
 */
public class PpcCarbonEventsTest {
	static final int CLASS_TEST=0x74657374; // 'test'

	public static void main(String[] args) throws Exception {
		System.setProperty("hz.tablet","false"); // no native pen reader: TabletInput is fed by hand
		PpcCarbonHarness.run("CarbonEvents",h->{handlers(h);controlTracking(h);queue(h);loop(h);windows(h);windowManagerEvents(h);windowClasses(h);customDefinitionRegions(h);textInput(h);waitNextEventTimers(h);nibs(h);systemPieces(h);embedding(h);launchServices(h);carbonLib13(h);fullScreen(h);tablet(h);});
		System.exit(0);
	}

	/** An EventTypeSpec list of one type. */
	static int types(PpcCarbonHarness h,int eventClass,int kind) throws Exception {int p=h.alloc(8);h.memory.writeLong(p,eventClass);h.memory.writeLong(p+4,kind);return p;}
	/** A handler UPP whose body is Java: {@code body} gets (callRef, event, userData) and returns the OSStatus. */
	interface HandlerBody { int run(int callRef,int event,int userData) throws Exception; }
	static int handler(PpcCarbonHarness h,HandlerBody body) throws Exception {
		int tv=h.rt.nativeVector("test handler",(r,c)->{try{r.ret(body.run(r.arg(0),r.arg(1),r.arg(2)));}catch(M68kException e){throw e;}catch(Exception e){throw new RuntimeException(e);}});
		return h.call("NewEventHandlerUPP",tv);
	}

	static void handlers(PpcCarbonHarness h) throws Exception {
		List<String> log=new ArrayList<String>();
		int app=h.call("GetApplicationEventTarget");
		int first=handler(h,(ref,e,ud)->{log.add("first");return -9874;});                  // installed first: runs last
		int second=handler(h,(ref,e,ud)->{log.add("second");int r=h.call("CallNextEventHandler",ref,e);log.add("next="+r);return 0;});
		h.eq("install first",0,h.call("InstallEventHandler",app,first,1,types(h,CLASS_TEST,1),0,0));
		h.eq("install second",0,h.call("InstallEventHandler",app,second,1,types(h,CLASS_TEST,1),0,0));
		int out=h.alloc(4);
		h.eq("CreateEvent",0,h.call("CreateEvent",new int[]{0,CLASS_TEST,1,0,0,0,out},new double[]{0}));
		int e=h.readLong(out);
		h.eq("class",CLASS_TEST,h.call("GetEventClass",e));
		// a parameter stored as UInt32 and read back as SInt16
		int v=h.alloc(4);h.memory.writeLong(v,0x1234);h.call("SetEventParameter",e,0x70617261,0x6d61676e,4,v);
		int got=h.alloc(4),actual=h.alloc(4);h.eq("GetEventParameter",0,h.call("GetEventParameter",e,0x70617261,0x73686f72,actual,2,0,got));
		h.eq("coerced to a short",0x1234,h.readWord(got));
		h.eq("missing parameter",-9870,h.call("GetEventParameter",e,0x6e6f6e65,0x6d61676e,0,4,0,got));
		h.eq("sent and handled",0,h.call("SendEventToEventTarget",e,app));
		h.eq("chain order","[second, first, next=-9874]",log.toString());
		// a window handler runs before the application's
		log.clear();
		int w=h.alloc(4);int bounds=h.alloc(8);h.call("SetRect",bounds,50,50,250,200);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,bounds,w));int window=h.readLong(w);
		int onWindow=handler(h,(ref,ev,ud)->{log.add("window "+ud);return -9874;});
		h.call("InstallEventHandler",h.call("GetWindowEventTarget",window),onWindow,1,types(h,CLASS_TEST,1),77,0);
		h.call("SendEventToEventTarget",e,window);
		h.eq("window then application","[window 77, second, first, next=-9874]",log.toString());
		h.call("ReleaseEvent",e);
		h.call("DisposeWindow",window);
	}

	/**
	 * TrackControl and HandleControlClick send kEventControlHit themselves, under a program's own WaitNextEvent loop too, and a
	 * control with a command ID goes on to kEventCommandProcess (REALbasic 5 push buttons act on nothing else).
	 */
	static void controlTracking(PpcCarbonHarness h) throws Exception {
		List<String> log=new ArrayList<String>();
		int w=h.alloc(4),bounds=h.alloc(8),rect=h.alloc(8);
		h.call("SetRect",bounds,50,50,250,200);h.call("CreateNewWindow",6,0x1f,bounds,w);int window=h.readLong(w);
		h.call("SetPortWindowPort",window);
		h.call("SetRect",rect,10,10,90,30);int button=h.call("NewControl",window,rect,h.pstr("OK"),1,0,0,1,368,0);
		h.call("SetControlCommandID",button,0x5243746c); // 'RCtl'
		int target=h.call("GetControlEventTarget",button);
		h.call("InstallEventHandler",target,handler(h,(ref,e,ud)->{log.add("hit");return -9874;}),1,types(h,0x636e746c,1),0,0);
		int command=h.alloc(14);
		h.call("InstallEventHandler",target,handler(h,(ref,e,ud)->{
			h.call("GetEventParameter",e,0x2d2d2d2d,0x68636d64,0,14,0,command);log.add(String.format("command %08X",h.readLong(command+4)));return 0;}),1,types(h,0x636d6473,1),0,0);
		int inside=20<<16|50,outside=100<<16|50;
		h.eq("TrackControl's part",10,(short)h.call("TrackControl",button,inside,0));
		h.eq("the hit, then the command","[hit, command 5243746C]",log.toString());
		log.clear();
		h.eq("HandleControlClick's part",10,(short)h.call("HandleControlClick",button,inside,0,-1));
		h.eq("the same, once","[hit, command 5243746C]",log.toString());
		log.clear();
		h.eq("no part",0,(short)h.call("TrackControl",button,outside,0));
		h.eq("no hit","[]",log.toString());
		h.call("DisposeWindow",window);
	}

	static void queue(PpcCarbonHarness h) throws Exception {
		int out=h.alloc(4);
		h.call("CreateEvent",new int[]{0,CLASS_TEST,2,0,0,0,out},new double[]{0});int a=h.readLong(out);
		h.call("CreateEvent",new int[]{0,CLASS_TEST,3,0,0,0,out},new double[]{0});int b=h.readLong(out);
		int q=h.call("GetMainEventQueue");
		h.eq("post a",0,h.call("PostEventToQueue",q,a,1));h.eq("post b high",0,h.call("PostEventToQueue",q,b,2));
		h.eq("posted twice",-9860,h.call("PostEventToQueue",q,a,1));
		h.eq("two in the queue",2,h.call("GetNumEventsInQueue",q));
		// ReceiveNextEvent for kind 2 only: skips b (high priority, first) and pulls a
		int got=h.alloc(4);
		h.eq("receive",0,h.call("ReceiveNextEvent",new int[]{1,types(h,CLASS_TEST,2),0,0,1,got},new double[]{0}));
		h.eq("received a",a,h.readLong(got));h.eq("one left",1,h.call("GetNumEventsInQueue",q));
		h.call("ReleaseEvent",a);
		h.eq("flush",0,h.call("FlushEventQueue",q));h.eq("empty",0,h.call("GetNumEventsInQueue",q));
		h.eq("timeout with nothing to receive",-9875,h.call("ReceiveNextEvent",new int[]{1,types(h,CLASS_TEST,9),0,0,1,got},new double[]{0.05}));
		h.call("ReleaseEvent",a);h.call("ReleaseEvent",b);
	}

	static void loop(PpcCarbonHarness h) throws Exception {
		int[] fired={0};
		int tv=h.rt.nativeVector("test timer",(r,c)->{if(++fired[0]==3)try{h.call("QuitApplicationEventLoop");}catch(M68kException e){throw e;}catch(Exception e){throw new RuntimeException(e);}});
		int upp=h.call("NewEventLoopTimerUPP",tv);int ref=h.alloc(4);
		h.eq("install timer",0,h.call("InstallEventLoopTimer",new int[]{h.call("GetMainEventLoop"),0,0,0,0,upp,0,ref},new double[]{0.01,0.01}));
		long start=System.nanoTime();
		h.call("RunApplicationEventLoop");
		h.eq("timer fired three times, then the loop quit",3,fired[0]);
		h.check("quickly",(System.nanoTime()-start)/1e9<5);
		h.call("RemoveEventLoopTimer",h.readLong(ref));
	}

	static void windows(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4);int bounds=h.alloc(8);h.call("SetRect",bounds,40,60,340,260);
		h.call("CreateNewWindow",6,0x1f,bounds,w);int parent=h.readLong(w);
		h.call("CreateNewWindow",11,0,bounds,w);int sheet=h.readLong(w); // kSheetWindowClass
		int kind=h.alloc(4),unavailable=h.alloc(4);
		h.call("GetWindowModality",parent,kind,unavailable);h.eq("document: modeless",0,h.readLong(kind));
		h.eq("ShowSheetWindow",0,h.call("ShowSheetWindow",sheet,parent));
		h.call("GetWindowModality",sheet,kind,unavailable);h.eq("sheet: window modal",3,h.readLong(kind));
		int out=h.alloc(4);h.eq("sheet parent",0,h.call("GetSheetWindowParent",sheet,out));h.eq("parent",parent,h.readLong(out));
		h.eq("visible",1,h.call("IsWindowVisible",sheet));
		h.call("HideSheetWindow",sheet);h.eq("hidden",0,h.call("IsWindowVisible",sheet));
		// groups
		int g=h.alloc(4);h.eq("CreateWindowGroup",0,h.call("CreateWindowGroup",0,g));int group=h.readLong(g);
		h.call("SetWindowGroup",parent,group);h.eq("GetWindowGroup",group,h.call("GetWindowGroup",parent));
		h.eq("one window in it",1,h.call("CountWindowGroupContents",group,0));
		h.call("SetWindowGroupLevel",group,5);int level=h.alloc(4);h.call("GetWindowGroupLevel",group,level);h.eq("level",5,h.readLong(level));
		// positioning bounds leave the menu bar out
		int avail=h.alloc(8);h.eq("positioning bounds",0,h.call("GetAvailableWindowPositioningBounds",0,avail));
		h.check("below the menu bar",h.readWord(avail)>0);
		// alternate title and alpha
		int title=h.cfstr("Other");h.call("SetWindowAlternateTitle",parent,title);h.call("CopyWindowAlternateTitle",parent,out);h.eq("alternate title","Other",h.text(h.readLong(out)));
		h.call("SetWindowAlpha",new int[]{parent},new double[]{0.5});int alpha=h.alloc(4);h.call("GetWindowAlpha",parent,alpha);h.check("alpha",Float.intBitsToFloat(h.readLong(alpha))==0.5f);
		// attributes changed and read back
		int attr=h.alloc(4);h.call("ChangeWindowAttributes",parent,0x100,0x10);h.call("GetWindowAttributes",parent,attr);h.eq("attributes",(0x1f|0x100)&~0x10,h.readLong(attr));
		h.call("DisposeWindow",sheet);h.call("DisposeWindow",parent);
	}

	/** CarbonLib 1.3+ calls Airburst's FreeRegLib makes without checking its weak imports: the resource chain walk, window
	 *  retain counts, a default button pressed with Return inside RunAppModalLoopForWindow (kEventCommandProcess from the
	 *  control's command ID), ConstrainWindowToScreen. */
	static void carbonLib13(PpcCarbonHarness h) throws Exception {
		// the chain, top down, ends with 0 and resFNotFound
		int ref=h.alloc(2);h.eq("GetTopResourceFile",0,h.call("GetTopResourceFile",ref));
		h.eq("the current file is on top",(short)h.call("CurResFile"),(short)h.readWord(ref));
		int files=1,err;while((err=(short)h.call("GetNextResourceFile",(short)h.readWord(ref),ref))==0){files++;h.check("a file",(short)h.readWord(ref)!=0);h.check("ends",files<100);}
		h.eq("end of the chain",-193,err);h.eq("no next file",0,h.readWord(ref));
		h.check("the System file is in the chain too: "+files,files>=2);
		// retain counts
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,40,60,340,260);
		h.call("CreateNewWindow",6,0x1f,bounds,w);int win=h.readLong(w);
		h.eq("one reference",1,h.call("GetWindowRetainCount",win));
		h.call("RetainWindow",win);h.eq("two",2,h.call("GetWindowRetainCount",win));
		h.call("ReleaseWindow",win);h.check("still there",inWindowList(h,win));
		h.call("ReleaseWindow",win);h.check("disposed at the last release",!inWindowList(h,win));
		// Return presses the default button of an app-modal window
		h.call("CreateNewWindow",4,0,bounds,w);int dialog=h.readLong(w);h.call("ShowWindow",dialog);h.call("SelectWindow",dialog);
		int out=h.alloc(4),rect=h.alloc(8);h.call("SetRect",rect,10,10,80,30);
		h.eq("CreatePushButtonControl",0,h.call("CreatePushButtonControl",dialog,rect,h.cfstr("OK"),out));int ok=h.readLong(out);
		h.call("SetRect",rect,100,10,170,30);h.call("CreatePushButtonControl",dialog,rect,h.cfstr("Cancel"),out);int cancel=h.readLong(out);
		h.call("SetControlCommandID",ok,0x6f6b2020);h.call("SetControlCommandID",cancel,0x6e6f7420); // 'ok  ', 'not '
		h.eq("SetWindowDefaultButton",0,h.call("SetWindowDefaultButton",dialog,ok));h.call("SetWindowCancelButton",dialog,cancel);
		h.call("GetWindowDefaultButton",dialog,out);h.eq("default button",ok,h.readLong(out));
		h.call("GetWindowCancelButton",dialog,out);h.eq("cancel button",cancel,h.readLong(out));
		List<Integer> commands=new ArrayList<Integer>();
		int hi=h.alloc(16);
		int quit=handler(h,(cr,e,ud)->{h.call("GetEventParameter",e,0x2d2d2d2d,0x68636d64,0,14,0,hi);commands.add(h.readLong(hi+4));h.call("QuitAppModalLoopForWindow",dialog);return 0;});
		int app=h.call("GetApplicationEventTarget"),handlerRef=h.alloc(4);
		h.call("InstallEventHandler",app,quit,1,types(h,0x636d6473,1),0,handlerRef); // kEventClassCommand, kEventCommandProcess
		int rec=h.alloc(16);for(int i=0;i<20&&(h.call("WaitNextEvent",0xffff,rec,0,0)&0xff)!=0;i++){} // activate and update events
		h.rt.toolbox.events.postKey(3,0x24,0x0d,0);
		h.eq("RunAppModalLoopForWindow",0,h.call("RunAppModalLoopForWindow",dialog));
		h.eq("Return pressed OK","[1869291552]",commands.toString());
		h.rt.toolbox.events.postKey(3,0x35,0x1b,0);
		h.call("RunAppModalLoopForWindow",dialog);
		h.eq("Escape pressed Cancel",0x6e6f7420,(int)commands.get(1));
		h.call("RemoveEventHandler",h.readLong(handlerRef));h.call("DisposeWindow",dialog);
		// a window partly off the given screen rectangle moves back onto it
		h.call("SetRect",bounds,500,300,700,450);h.call("CreateNewWindow",6,0x1f,bounds,w);win=h.readLong(w);
		int screen=h.alloc(8);h.call("SetRect",screen,0,20,600,400); // left, top, right, bottom
		int structure=h.alloc(8);h.eq("ConstrainWindowToScreen",0,h.call("ConstrainWindowToScreen",win,32,0,screen,structure));
		h.check("inside on the right",(short)h.readWord(structure+6)<=600);h.check("inside at the bottom",(short)h.readWord(structure+4)<=400);
		h.call("GetWindowBounds",win,32,bounds);h.eq("moved there",(short)h.readWord(structure+6),(short)h.readWord(bounds+6));
		h.call("SetRect",screen,0,20,150,400);h.call("ConstrainWindowToScreen",win,32,1,screen,structure); // kWindowConstrainMayResize
		h.check("shrunk to fit",(short)h.readWord(structure+6)-(short)h.readWord(structure+2)<=150&&(short)h.readWord(structure+2)>=0);
		h.call("DisposeWindow",win);
	}
	/** QuickTime's BeginFullScreen as Airburst calls it after HideMenuBar: the window covers the whole screen, menu-bar band
	 *  included, and the menu bar stays hidden until EndFullScreen; fullScreenPreflightSize (8) makes no window. */
	static void fullScreen(PpcCarbonHarness h) throws Exception {
		h.call("EnterMovies");
		int state=h.alloc(4),width=h.alloc(2),height=h.alloc(2),window=h.alloc(4),black=h.alloc(6);
		h.eq("preflight",0,h.call("BeginFullScreen",state,0,width,height,window,black,8));
		h.eq("no window for a preflight",0,h.readLong(window));int screenHeight=(short)h.readWord(height);
		h.eq("BeginFullScreen",0,h.call("BeginFullScreen",state,0,width,height,window,black,0));
		int w=h.readLong(window);h.check("a window",w!=0);
		int r=h.alloc(8);h.call("GetWindowBounds",w,33,r);h.eq("from the top of the screen",0,(short)h.readWord(r));h.eq("all of it",screenHeight,(short)h.readWord(r+4));
		h.eq("menu bar hidden",0,h.call("IsMenuBarVisible")&0xff);
		h.call("EndFullScreen",h.readLong(state),0);
		h.eq("menu bar back",1,h.call("IsMenuBarVisible")&0xff);h.check("window gone",!inWindowList(h,w));
		h.eq("DontChangeMenuBar",0,h.call("BeginFullScreen",state,0,width,height,window,black,4));
		h.call("GetWindowBounds",h.readLong(window),33,r);h.check("below the menu bar",(short)h.readWord(r)>0);h.eq("menu bar kept",1,h.call("IsMenuBarVisible")&0xff);
		h.call("EndFullScreen",h.readLong(state),0);
	}
	static boolean inWindowList(PpcCarbonHarness h,int window) throws Exception {
		for(int p=h.call("GetWindowList");p!=0;p=h.call("GetNextWindow",p))if(p==window)return true;return false;
	}

	/** CarbonLib sends kEventWindowShown/Hidden from ShowWindow/HideWindow and kEventWindowBoundsChanging (whose handler may
	 *  change the bounds) and Changed from MoveWindow/SizeWindow/SetWindowBounds (Acrobat 5 lays its views out only from these). */
	static void windowManagerEvents(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,40,60,340,260); // left, top, right, bottom
		h.call("CreateNewWindow",6,0x1f,bounds,w);int win=h.readLong(w);
		List<String> log=new ArrayList<String>();int rect=h.alloc(8);
		int on=handler(h,(ref,e,ud)->{
			int kind=h.call("GetEventKind",e);
			if(kind==26||kind==27){h.call("GetEventParameter",e,0x63726374,0x71647274,0,8,0,rect); // kEventParamCurrentBounds
				log.add(kind+":"+(short)h.readWord(rect)+","+(short)h.readWord(rect+2)+","+(short)h.readWord(rect+4)+","+(short)h.readWord(rect+6));
				if(kind==26&&(short)h.readWord(rect+6)-(short)h.readWord(rect+2)>500){h.memory.writeWord(rect+6,(short)h.readWord(rect+2)+500);h.call("SetEventParameter",e,0x63726374,0x71647274,8,rect);} // no wider than 500
			}else log.add(String.valueOf(kind));
			return 0;});
		int list=h.alloc(32);int[] kinds={24,25,26,27};for(int i=0;i<4;i++){h.memory.writeLong(list+8*i,0x77696e64);h.memory.writeLong(list+8*i+4,kinds[i]);}
		h.call("InstallEventHandler",h.call("GetWindowEventTarget",win),on,4,list,0,0);
		h.call("ShowWindow",win);h.call("ShowWindow",win);
		h.eq("shown once","[24]",log.toString());log.clear();
		h.call("MoveWindow",win,100,80,0);
		h.eq("moved","[26:80,100,280,400, 27:80,100,280,400]",log.toString());log.clear();
		h.call("SizeWindow",win,700,150,1);
		h.eq("the handler limits the width","[26:80,100,230,800, 27:80,100,230,600]",log.toString());log.clear();
		int now=h.alloc(8);h.call("GetWindowBounds",win,40,now);h.eq("width as the handler set it",500,(short)h.readWord(now+6)-(short)h.readWord(now+2));
		h.call("SizeWindow",win,500,150,1);h.eq("no change, no events","[]",log.toString());
		h.call("SetRect",bounds,10,50,210,150);h.call("SetWindowBounds",win,33,bounds);
		h.eq("SetWindowBounds","[26:50,10,150,210, 27:50,10,150,210]",log.toString());log.clear();
		h.call("HideWindow",win);h.call("ShowHide",win,0);
		h.eq("hidden once","[25]",log.toString());
		h.call("DisposeWindow",win);
	}

	/** GetFrontWindowOfClass/GetNextWindowOfClass find windows of the class asked (Acrobat 5 asks for alerts before it quits);
	 *  alert and modal windows get the dialog background; the Help menu exists. */
	static void windowClasses(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,40,60,340,260);
		h.call("CreateNewWindow",6,0x1f,bounds,w);int doc=h.readLong(w);h.call("ShowWindow",doc);
		h.call("CreateNewWindow",4,0,bounds,w);int modal=h.readLong(w);
		h.eq("no alert",0,h.call("GetFrontWindowOfClass",1,1));
		h.eq("the visible document",doc,h.call("GetFrontWindowOfClass",6,1));
		h.eq("the movable modal, hidden too",modal,h.call("GetFrontWindowOfClass",4,0));
		h.eq("no visible movable modal",0,h.call("GetFrontWindowOfClass",4,1));
		h.eq("any class",modal,h.call("GetFrontWindowOfClass",-1,0));
		h.eq("next document after the modal",doc,h.call("GetNextWindowOfClass",modal,6,0));
		h.eq("dialog background on the modal's port",0xdddd,h.readWord(modal+42)); // CGrafPort rgbBkColor
		int menu=h.alloc(4),first=h.alloc(2);
		h.eq("HMGetHelpMenu",0,h.call("HMGetHelpMenu",menu,first));h.check("a Help menu",h.readLong(menu)!=0);h.eq("its first item for the program",1,h.readWord(first));
		h.call("DisposeWindow",modal);h.call("DisposeWindow",doc);
	}

	/** A definition proc registered with CreateCustomWindow that offers kWindowCanGetWindowRegion gets kWindowMsgGetRegion
	 *  for the structure and content regions (Acrobat 5's tool bar ignores wCalcRgns). */
	static void customDefinitionRegions(PpcCarbonHarness h) throws Exception {
		List<Integer> messages=new ArrayList<Integer>();int port=h.alloc(8);
		int tv=h.rt.nativeVector("test WDEF",(r,c)->{try{ // (varCode, window, message, param)
			int win=r.arg(1),msg=r.arg(2),param=r.arg(3);messages.add(msg);int result=0;
			if(msg==7){h.memory.writeLong(param,0x10);result=1;} // kWindowMsgGetFeatures: kWindowCanGetWindowRegion
			else if(msg==8){h.call("GetWindowBounds",win,40,port);int code=h.readWord(param+4); // kWindowMsgGetRegion: frame 3 pixels round the content
				if(code==32)h.call("InsetRect",port,-3,-3);h.call("RectRgn",h.readLong(param),port);}
			r.ret(result);}catch(M68kException e){throw e;}catch(Exception e){throw new RuntimeException(e);}});
		int spec=h.alloc(8);h.memory.writeLong(spec,0);h.memory.writeLong(spec+4,h.rt.newRoutineDescriptor(tv,0x3bb0,PpcRuntime.ISA_PPC));
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,100,100,400,140);
		h.eq("CreateCustomWindow",0,h.call("CreateCustomWindow",spec,12,0,bounds,w));int win=h.readLong(w);
		h.call("ShowWindow",win);
		h.check("asked for the regions",messages.contains(7)&&messages.contains(8));
		h.check("never asked to calculate them the classic way",!messages.contains(2));
		int s=h.alloc(8);h.call("GetWindowBounds",win,32,s);
		h.eq("structure top",97,(short)h.readWord(s));h.eq("structure left",97,(short)h.readWord(s+2));h.eq("structure bottom",143,(short)h.readWord(s+4));h.eq("structure right",403,(short)h.readWord(s+6));
		h.call("DisposeWindow",win);
	}

	/** A key typed while a focused MLTE object sits in the focus window goes into it through WaitNextEvent (the Text Services
	 *  Manager's job in CarbonLib; ADM never calls TXNKeyDown); Return and command keys still come back to the program. */
	static void textInput(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4),bounds=h.alloc(8);h.call("SetRect",bounds,40,60,340,260);
		h.call("CreateNewWindow",6,0x1f,bounds,w);int win=h.readLong(w);h.call("ShowWindow",win);h.call("SelectWindow",win);
		int obj=h.alloc(4),frame=h.alloc(4),r=h.alloc(8);h.call("SetRect",r,10,10,200,30);
		h.eq("TXNNewObject",0,h.call("TXNNewObject",0,win,r,0,1,0x54455854,0,obj,frame,0));int txn=h.readLong(obj);
		h.call("SetUserFocusWindow",win);h.call("TXNFocus",txn,1);
		int rec=h.alloc(16);
		// the window's activate and update events; an update event comes again until it is answered, as CheckUpdate makes them
		for(int i=0;i<20&&(h.call("WaitNextEvent",0xffff,rec,0,0)&0xff)!=0;i++)if(h.readWord(rec)==6){h.call("BeginUpdate",win);h.call("EndUpdate",win);}
		h.rt.toolbox.events.postKey(3,0x00,'a',0);
		h.eq("the key went to the text",0,h.call("WaitNextEvent",0xffff,rec,0,0)&0xff);
		h.eq("one character",2,h.call("TXNDataSize",txn));
		h.rt.toolbox.events.postKey(3,0x24,0x0d,0);
		h.eq("Return comes back",1,h.call("WaitNextEvent",0xffff,rec,0,0)&0xff);h.eq("a key-down",3,h.readWord(rec));
		h.rt.toolbox.events.postKey(3,0x00,'a',0x100);
		h.eq("command-A comes back",1,h.call("WaitNextEvent",0xffff,rec,0,0)&0xff);
		h.eq("still one character",2,h.call("TXNDataSize",txn));
		h.call("TXNDeleteObject",txn);h.call("DisposeWindow",win);
	}

	/** Event loop timers fire while a Carbon program sleeps in WaitNextEvent (Acrobat 5 draws its thumbnails from one). */
	static void waitNextEventTimers(PpcCarbonHarness h) throws Exception {
		int[] fired={0};
		int tv=h.rt.nativeVector("test WNE timer",(r,c)->fired[0]++);
		int upp=h.call("NewEventLoopTimerUPP",tv),ref=h.alloc(4),rec=h.alloc(16);
		h.eq("install timer",0,h.call("InstallEventLoopTimer",new int[]{h.call("GetMainEventLoop"),0,0,0,0,upp,0,ref},new double[]{0.02,0}));
		for(int i=0;i<20&&fired[0]==0;i++)h.call("WaitNextEvent",0xffff,rec,6,0);
		h.eq("fired once during WaitNextEvent",1,fired[0]);
		h.call("RemoveEventLoopTimer",h.readLong(ref));
	}

	/** An Interface Builder nib in a bundle: CreateWindowFromNib makes its window with the controls, IDs and pop-up menus;
	 *  InsertDialogItem moves such a control into a dialog, which keeps it when the nib window goes. */
	static void nibs(PpcCarbonHarness h) throws Exception {
		java.io.File bundle=java.nio.file.Files.createTempDirectory("hznib").toFile();
		java.io.File nib=new java.io.File(bundle,"Contents/Resources/dialog.nib");nib.mkdirs();
		java.nio.file.Files.write(new java.io.File(bundle,"Contents/Info.plist").toPath(),("<?xml version=\"1.0\" encoding=\"UTF-8\"?><plist version=\"0.9\"><dict><key>CFBundleIdentifier</key><string>test.nib</string></dict></plist>").getBytes("UTF-8"));
		java.nio.file.Files.write(new java.io.File(nib,"objects.xib").toPath(),(
			"<?xml version=\"1.0\" standalone=\"yes\"?><object class=\"NSIBObjectData\"><array count=\"1\" name=\"allObjects\">"
			+"<object class=\"IBCarbonWindow\" id=\"200\"><string name=\"windowRect\">44 52 144 352 </string><string name=\"title\">Extra</string>"
			+"<object name=\"rootControl\" class=\"IBCarbonRootControl\" id=\"201\"><string name=\"bounds\">0 0 100 300 </string><array count=\"2\" name=\"subviews\">"
			+"<object class=\"IBCarbonCheckBox\" id=\"202\"><string name=\"bounds\">10 10 28 200 </string><ostype name=\"controlSignature\">TEST</ostype><int name=\"controlID\">6</int><string name=\"title\">Reverse</string></object>"
			+"<object class=\"IBCarbonPopupButton\" id=\"203\"><string name=\"bounds\">40 10 60 200 </string><ostype name=\"controlSignature\">TEST</ostype><int name=\"controlID\">8</int><string name=\"title\">Print:</string>"
			+"<object name=\"menu\" class=\"IBCarbonMenu\" id=\"204\"><string name=\"title\">Print:</string><array count=\"2\" name=\"items\"><object class=\"IBCarbonMenuItem\"><string name=\"title\">All</string></object><object class=\"IBCarbonMenuItem\"><string name=\"title\">Odd</string></object></array></object></object>"
			+"</array></object><int name=\"carbonWindowClass\">4</int></object></array>"
			+"<dictionary count=\"1\" name=\"nameTable\"><string>Extra</string><reference idRef=\"200\"/></dictionary></object>").getBytes("UTF-8"));
		int url=h.call("CFURLCreateWithFileSystemPath",0,h.cfstr(bundle.getAbsolutePath()),0,1);
		int b=h.call("CFBundleCreate",0,url);h.check("bundle",b!=0);
		int out=h.alloc(4);
		h.eq("missing nib",-10960,h.call("CreateNibReferenceWithCFBundle",b,h.cfstr("none"),out));
		h.eq("CreateNibReferenceWithCFBundle",0,h.call("CreateNibReferenceWithCFBundle",b,h.cfstr("dialog"),out));int ref=h.readLong(out);
		h.eq("unknown window",-10962,h.call("CreateWindowFromNib",ref,h.cfstr("Other"),out));
		h.eq("CreateWindowFromNib",0,h.call("CreateWindowFromNib",ref,h.cfstr("Extra"),out));int window=h.readLong(out);
		h.check("window",window!=0);h.eq("hidden",0,h.call("IsWindowVisible",window));
		int title=h.alloc(256);h.call("GetWTitle",window,title);h.eq("title","Extra",h.readP(title));
		int id=h.alloc(8);h.memory.writeLong(id,0x54455354);h.memory.writeLong(id+4,8);
		h.eq("pop-up by ID",0,h.call("GetControlByID",window,id,out));int popup=h.readLong(out);
		h.eq("first item chosen",1,h.call("GetControlValue",popup));h.eq("two items",2,h.call("GetControlMaximum",popup));
		h.memory.writeLong(id+4,6);h.eq("check box by ID",0,h.call("GetControlByID",window,id,out));int check=h.readLong(out);
		int r=h.alloc(8);h.call("GetControlBounds",check,r);h.eq("check box top",10,h.readWord(r));h.eq("check box right",200,h.readWord(r+6));
		h.eq("DisposeNibReference",0,h.call("DisposeNibReference",ref)&0);
		// into a dialog
		int dbox=h.alloc(8);h.call("SetRect",dbox,100,100,400,300);
		int items=h.call("NewHandleClear",2);h.memory.writeWord(h.readLong(items),0xffff); // an empty item list
		int dialog=h.call("NewDialog",0,dbox,h.pstr(""),0,1,-1,0,0,items);h.check("dialog",dialog!=0);
		h.eq("InsertDialogItem",0,h.call("InsertDialogItem",dialog,0,4,check,r));
		h.call("DisposeWindow",window);
		h.eq("the control lives on in the dialog",dialog,h.call("GetControlOwner",check));
		h.call("DisposeDialog",dialog);
	}

	/** The colour alert icons (cicn 0-2: ADM plots GetCIcon(2) in its alerts) and PBXGetVolInfo's 64-bit sizes. */
	static void systemPieces(PpcCarbonHarness h) throws Exception {
		for(int k=0;k<3;k++){int icon=h.call("GetCIcon",k);h.check("cicn "+k,icon!=0);h.call("DisposeCIcon",icon);}
		int pb=h.alloc(160);h.memory.writeWord(pb+22,-1);
		h.eq("PBXGetVolInfoSync",0,(short)h.call("PBXGetVolInfoSync",pb));
		long total=((long)h.readLong(pb+122)<<32)|(h.readLong(pb+126)&0xffffffffL),free=((long)h.readLong(pb+130)<<32)|(h.readLong(pb+134)&0xffffffffL);
		h.check("total bytes "+total,total>0);h.check("free bytes "+free,free>=0&&free<=total);
	}

	/** The root control and the flat embedding hierarchy of the Appearance Manager: the root never takes clicks meant for the window. */
	static void embedding(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(4),b=h.alloc(8);h.call("SetRect",b,50,50,350,250);h.call("CreateNewWindow",6,0x1f,b,w);int win=h.readLong(w);
		int out=h.alloc(4);h.eq("no root yet",-30586,h.call("GetRootControl",win,out));
		h.eq("CreateRootControl",0,h.call("CreateRootControl",win,out));int root=h.readLong(out);h.check("a root control",root!=0);
		h.eq("GetRootControl",0,h.call("GetRootControl",win,out));h.eq("the same root",root,h.readLong(out));
		int r=h.alloc(8);h.call("SetRect",r,10,10,90,30);int btn=h.call("NewControl",win,r,h.pstr("OK"),1,0,0,1,0,0);
		int n=h.alloc(2);h.call("CountSubControls",root,n);h.eq("one sub control",1,h.readWord(n));
		h.eq("GetSuperControl",0,h.call("GetSuperControl",btn,out));h.eq("embedded in the root",root,h.readLong(out));
		int c=h.alloc(4);h.call("FindControl",(20<<16)|20,win,c);h.eq("the button is hit",btn,h.readLong(c));
		h.call("FindControl",(150<<16)|150,win,c);h.eq("the root takes no clicks",0,h.readLong(c));
		h.call("DisposeWindow",win);
	}

	static void launchServices(PpcCarbonHarness h) throws Exception {
		String name="Read Me.txt";int p=h.alloc(2*name.length());for(int i=0;i<name.length();i++)h.memory.writeWord(p+2*i,name.charAt(i));
		int at=h.alloc(4);h.eq("LSGetExtensionInfo",0,h.call("LSGetExtensionInfo",name.length(),p,at));h.eq("extension starts after the dot",8,h.readLong(at));
		int ref=h.alloc(80);h.eq("LSFindApplicationForInfo of an unknown creator",-10814,h.call("LSFindApplicationForInfo",0x7a7a7a7a,0,0,ref,0));
		h.eq("LSInit",0,h.call("LSInit",0));
	}

	/** The next event of one type (ReceiveNextEvent, pulled; the caller releases it), or fails. */
	static int receive(PpcCarbonHarness h,int eventClass,int kind) throws Exception {
		int got=h.alloc(4);
		h.eq("receive "+AppleEvents68k.fourcc(eventClass)+"/"+kind,0,h.call("ReceiveNextEvent",new int[]{1,types(h,eventClass,kind),0,0,1,got},new double[]{0.5}));
		return h.readLong(got);
	}
	/** A parameter's bytes as asked for {@code type}, or null when the event has none. */
	static byte[] param(PpcCarbonHarness h,int e,int name,int type,int size) throws Exception {
		int b=h.alloc(size);if(h.call("GetEventParameter",e,name,type,0,size,0,b)!=0)return null;return h.memory.readBytes(b,size);
	}
	static int word(byte[] b,int o){return (short)((b[o]&0xff)<<8|b[o+1]&0xff);}

	/**
	 * A pen tablet (TabletInput fed by hand): kEventTabletProximity when the pen comes near, turns round and leaves
	 * (TabletProximityRec pointerType 1 pen / 3 eraser, enterProximity), and mouse events carrying kEventParamTabletEventType
	 * kEventTabletPoint with a TabletPointRec (place, the tip as button 1, pressure 0..65535, tilt of full -32767..32767);
	 * a moved pointer is kEventMouseMoved (hovering: no pressure); the mouse's events have no tablet data.
	 */
	static void tablet(PpcCarbonHarness h) throws Exception {
		final int MOUS=0x6d6f7573,TBLT=0x74626c74,TBRC=0x74627263,TBPX=0x74627078,MAGN=0x6d61676e;
		h.call("FlushEventQueue",h.call("GetMainEventQueue"));
		TabletInput.reset();TabletInput.available=true;
		try{
			TabletInput.record(0,0,0.5f,false,true,30f,-20f);TabletInput.penNear=true;
			int e=receive(h,TBLT,2);byte[] px=param(h,e,TBPX,TBPX,30);
			h.check("proximity record",px!=null);h.eq("pen",1,px[28]);h.eq("entering",1,px[29]);h.eq("Wacom",0x056a,word(px,0));
			h.call("ReleaseEvent",e);

			h.rt.toolbox.events.postMouse(true,100,120,0,0);
			e=receive(h,MOUS,1);
			byte[] t=param(h,e,TBLT,MAGN,4);h.check("tablet event type",t!=null);h.eq("kEventTabletPoint",1,t[3]);
			byte[] p=param(h,e,TBRC,TBRC,32);h.check("TabletPointRec",p!=null);
			h.eq("absX",100,word(p,2));h.eq("absY",120,word(p,6));h.eq("tip down",1,word(p,12));
			h.eq("half pressure",32768,word(p,14)&0xffff);h.eq("tilt X 30 degrees",16384,word(p,16));h.eq("tilt Y 20 degrees toward the user",10922,word(p,18));
			h.call("ReleaseEvent",e);
			h.rt.toolbox.events.postMouse(false,100,120,0,0);
			e=receive(h,MOUS,2);p=param(h,e,TBRC,TBRC,32);
			h.eq("lifted: no pressure",0,word(p,14));h.eq("lifted: no button",0,word(p,12));h.call("ReleaseEvent",e);

			// the pointer moves with the pen hovering: kEventMouseMoved with the tablet point
			h.memory.writeLong(0x830,(130<<16)|110);
			e=receive(h,MOUS,5);p=param(h,e,TBRC,TBRC,32);
			h.check("moved: TabletPointRec",p!=null);h.eq("moved to",110,word(p,2));h.eq("hovering",0,word(p,14));h.call("ReleaseEvent",e);

			// the eraser end: the pen leaves, the eraser comes
			TabletInput.penNearEraser=true;
			e=receive(h,TBLT,2);px=param(h,e,TBPX,TBPX,30);h.eq("pen leaves",1,px[28]);h.eq("leaving",0,px[29]);h.call("ReleaseEvent",e);
			e=receive(h,TBLT,2);px=param(h,e,TBPX,TBPX,30);h.eq("eraser",3,px[28]);h.eq("eraser entering",1,px[29]);h.call("ReleaseEvent",e);

			// the mouse again
			TabletInput.penNear=false;TabletInput.penNearEraser=false;
			e=receive(h,TBLT,2);px=param(h,e,TBPX,TBPX,30);h.eq("eraser leaves",3,px[28]);h.eq("eraser leaving",0,px[29]);h.call("ReleaseEvent",e);
			h.rt.toolbox.events.postMouse(true,60,70,0,0);
			e=receive(h,MOUS,1);h.check("a mouse click has no tablet data",param(h,e,TBRC,TBRC,32)==null);h.call("ReleaseEvent",e);
			h.rt.toolbox.events.postMouse(false,60,70,0,0);
			h.call("ReleaseEvent",receive(h,MOUS,2));
		}finally{TabletInput.reset();TabletInput.available=false;h.call("FlushEventQueue",h.call("GetMainEventQueue"));}
	}
}
