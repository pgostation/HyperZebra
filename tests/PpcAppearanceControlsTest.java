/**
 * The Appearance Manager's standard control kinds (AppearanceControls68k) inside a headless Carbon program: controls made
 * with NewControl and their Appearance procIDs and through the CarbonLib Create...Control calls, their data tags
 * (Set/GetControlData), keyboard focus and typing into edit text, tabs, bevel buttons, disclosure triangles, user panes
 * calling the program's procedures, drawing (in the Platinum look, not the push-button fallback) and hit testing.
 * Needs the Appearance Manager's ControlDispatch to offer its calls to ControlManager68k.appearanceCall first.
 */
public final class PpcAppearanceControlsTest {
	static int tag(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static final int TEXT=tag("text"),CFST=tag("cfst"),SELE=tag("sele"),PASS=tag("pass"),FLTR=tag("fltr"),TABI=tag("tabi"),RECT=tag("rect"),DRAW=tag("draw"),HITT=tag("hitt"),
		TREC=tag("trec"),LHAN=tag("lhan"),DFLT=tag("dflt"),THAN=tag("than"),FONT=tag("font");

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("AppearanceControls",PpcAppearanceControlsTest::controls);
		PpcCarbonHarness.run("InvisibleWindowCaret",PpcAppearanceControlsTest::invisibleCaret);
		System.exit(0);
	}

	static PpcCarbonHarness h;static int window,rect,out;

	static void controls(PpcCarbonHarness harness) throws Exception {
		h=harness;PpcRuntime rt=h.rt;rect=h.alloc(8);out=h.alloc(4);
		h.call("SetRect",rect,40,40,660,500);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,rect,out));window=h.readLong(out);
		h.call("ShowWindow",window);h.call("SetPortWindowPort",window);

		// ---- static text: the text tag round trip, a CFString, drawn as text on the window's background (no button frame)
		int st=newControl(10,10,30,210,"",0,0,0,288);
		h.check("static text has a Java definition",rt.toolbox.controls.nativeDefinition(st) instanceof AppearanceControls68k.Def);
		h.eq("SetControlData text",0,setText(st,TEXT,"Hello"));
		h.eq("text back","Hello",getText(st,TEXT));
		int size=h.alloc(4);h.eq("GetControlDataSize",0,h.call("GetControlDataSize",st,0,TEXT,size));h.eq("size",5,h.readLong(size));
		h.call("Draw1Control",st);
		h.check("static text drew dark pixels",dark(10,10,30,60)>10);
		h.eq("no push-button frame on the top edge",0xffffff,pixel(110,10));h.eq("nor at the corner",0xffffff,pixel(209,29));
		int cf=h.cfstr("World");int p=h.alloc(4);h.memory.writeLong(p,cf);
		h.eq("SetControlData cfst",0,h.call("SetControlData",st,0,CFST,4,p));h.eq("text from the CFString","World",getText(st,TEXT));
		h.eq("CreateStaticTextControl",0,h.call("CreateStaticTextControl",window,r(10,220,30,420),h.cfstr("Carbon text"),0,out));int st2=h.readLong(out);
		h.eq("Carbon static text","Carbon text",getText(st2,TEXT));
		int fontRec=h.alloc(24);h.memory.writeWord(fontRec,0x40);h.memory.writeWord(fontRec+10,-1); // kControlUseJustMask, teFlushRight
		h.eq("SetControlFontStyle",0,h.call("SetControlFontStyle",st2,fontRec));h.call("Draw1Control",st2);
		h.check("right-justified text ends near the right edge",dark(10,380,30,420)>5&&dark(10,220,30,300)==0);
		int best=h.alloc(8),base=h.alloc(2);h.eq("GetBestControlRect",0,h.call("GetBestControlRect",st2,best,base));
		int bw=(short)h.readWord(best+6)-(short)h.readWord(best+2);h.check("best width = the text's ("+bw+")",bw>30&&bw<150);h.check("baseline above the bottom",(short)h.readWord(base)<0);

		// ---- edit text: focus, typing through HandleControlKey, the selection tag, the frame and focus ring outside the field
		int et=newControl(50,14,66,200,"",0,0,0,272);
		h.eq("SetKeyboardFocus",0,h.call("SetKeyboardFocus",window,et,5));
		h.call("GetKeyboardFocus",window,out);h.eq("focused",et,h.readLong(out));
		for(char c:"abc".toCharArray())h.eq("key part",5,h.call("HandleControlKey",et,0,c,0));
		h.call("HandleControlKey",et,0x33,8,0); // delete
		h.eq("typed text","ab",getText(et,TEXT));
		int sel=h.alloc(4);h.call("GetControlData",et,0,SELE,4,sel,0);h.eq("selection start",2,h.readWord(sel));h.eq("selection end",2,h.readWord(sel+2));
		h.memory.writeWord(sel,0);h.memory.writeWord(sel+2,1);h.eq("set selection",0,h.call("SetControlData",et,0,SELE,4,sel));
		h.call("HandleControlKey",et,0,'X',0);h.eq("typed over the selection","Xb",getText(et,TEXT));
		h.call("GetControlData",et,0,THAN,4,p,0);h.check("the TEHandle",h.readLong(p)!=0&&rt.toolbox.textEdit.text(h.readLong(p)).length==2);
		h.call("Draw1Control",et);
		h.eq("the frame just outside the field",0x000000,pixel(13,58));h.eq("the focus ring",0x6666cc,pixel(10,58));h.eq("white inside",0xffffff,pixel(190,58));
		h.check("the text is drawn",dark(50,14,66,40)>5);
		h.call("IdleControls",window); // the caret blinks
		h.eq("Command keys are the program's",0,h.call("HandleControlKey",et,0,'q',0x100));
		// a key filter that blocks 'z'
		int filterTv=rt.nativeVector("test key filter",(r,c)->{int ch=h.memory.readWord(r.arg(2));r.ret(ch=='z'?0:1);});
		h.memory.writeLong(p,rt.newRoutineDescriptor(filterTv,0x3fe0,PpcRuntime.ISA_PPC));h.call("SetControlData",et,0,FLTR,4,p);
		h.call("HandleControlKey",et,0,'z',0);h.call("HandleControlKey",et,0,'y',0);h.eq("filtered","Xyb",getText(et,TEXT));
		// a password field from CreateEditTextControl: bullets shown, the clear text in 'pass'
		h.eq("CreateEditTextControl",0,h.call("CreateEditTextControl",window,r(50,230,66,400),h.cfstr("pw"),1,0,0,out));int pw=h.readLong(out);
		h.eq("focus moves",0,h.call("SetKeyboardFocus",window,pw,5));h.call("GetKeyboardFocus",window,out);h.eq("password focused",pw,h.readLong(out));
		h.call("HandleControlKey",pw,0,'x',0);
		h.eq("clear text","pwx",getText(pw,PASS));h.eq("bullets","¥¥¥",getText(pw,TEXT));
		h.eq("AdvanceKeyboardFocus",0,h.call("AdvanceKeyboardFocus",window));h.call("GetKeyboardFocus",window,out);h.eq("wraps to the first field",et,h.readLong(out));
		h.eq("DeactivateControl",0,h.call("DeactivateControl",et));h.eq("inactive frame grey",0x888888,pixel(13,58));h.eq("no ring while inactive",pixel(0,0),pixel(10,58));
		h.call("ActivateControl",et);

		// ---- tabs: SetControlMaximum + tab info tags, the value is the selected tab, hit testing along the row, the content rect
		int tabs=newControl(90,10,200,300,"",0,0,0,128);
		h.call("SetControlMaximum",tabs,3);
		String[] names={"One","Two","Three"};
		for(int i=0;i<3;i++){int info=h.alloc(260);h.memory.writeByte(info+4,names[i].length());for(int k=0;k<names[i].length();k++)h.memory.writeByte(info+5+k,names[i].charAt(k));
			h.eq("tab info",0,h.call("SetControlData",tabs,i+1,TABI,260,info));}
		h.eq("tab info for a missing tab",-30588,h.call("SetControlData",tabs,7,TABI,4,p));
		h.call("SetControlValue",tabs,1);h.call("Draw1Control",tabs);
		int[] first=new int[4],hits=new int[4];for(int x=11;x<299;x++){int part=h.call("TestControl",tabs,(100<<16)|x)&0xffff;if(part>=1&&part<=3){hits[part]++;if(first[part]==0)first[part]=x;}}
		h.check("three tabs along the row",hits[1]>20&&hits[2]>20&&hits[3]>20&&first[1]<first[2]&&first[2]<first[3]);
		h.eq("the pane is no tab",0,h.call("TestControl",tabs,(150<<16)|150)&0xffff);
		h.eq("click the second tab",2,h.call("HandleControlClick",tabs,(100<<16)|(first[2]+5),0,0)&0xffff);
		h.eq("value = the selected tab",2,h.call("GetControlValue",tabs));
		h.call("GetControlData",tabs,0,RECT,8,p=h.alloc(8),0);h.eq("content rect top",90+24,(short)h.readWord(p));h.eq("content rect bottom",199,(short)h.readWord(p+4));
		int tcr=h.alloc(8);h.eq("GetTabContentRect",0,h.call("GetTabContentRect",tabs,tcr));h.eq("same rect",(short)h.readWord(p+2),(short)h.readWord(tcr+2));
		h.eq("the pane's Platinum grey",0xeeeeee,pixel(150,150));
		h.check("tab titles drawn",dark(90,first[1],114,first[2])>5);
		int entries=h.alloc(20);h.memory.writeLong(entries+4,h.cfstr("Alpha"));h.memory.writeByte(entries+8,1);h.memory.writeLong(entries+14,h.cfstr("Beta"));h.memory.writeByte(entries+18,1);
		h.eq("CreateTabsControl",0,h.call("CreateTabsControl",window,r(210,320,300,610),1,0,2,entries,out));int ctabs=h.readLong(out);
		h.eq("two tabs",2,h.call("GetControlMaximum",ctabs));
		int tabi=h.alloc(260);h.call("GetControlData",ctabs,2,TABI,260,tabi,0);h.eq("second tab's name","Beta",h.readP(tabi+4));

		// ---- a user pane calling the program's drawing and hit-test procedures
		int pane=newControl(90,320,130,400,"",0,0,0,256);
		final int[] drawn={0,0};
		int drawTv=rt.nativeVector("test pane draw",(r,c)->{drawn[0]++;drawn[1]=r.arg(0);});
		int hitTv=rt.nativeVector("test pane hit",(r,c)->r.ret(7));
		h.memory.writeLong(p,rt.newRoutineDescriptor(drawTv,0x2c0,PpcRuntime.ISA_PPC));h.eq("draw proc",0,h.call("SetControlData",pane,0,DRAW,4,p));
		h.memory.writeLong(p,rt.newRoutineDescriptor(hitTv,0x3e0,PpcRuntime.ISA_PPC));h.call("SetControlData",pane,0,HITT,4,p);
		h.call("Draw1Control",pane);h.eq("draw proc called",1,drawn[0]);h.eq("with the control",pane,drawn[1]);
		h.eq("hit-test proc",7,h.call("TestControl",pane,(100<<16)|330)&0xffff);
		h.eq("a pane without kControlSupportsFocus takes no focus",-30582,(short)h.call("SetKeyboardFocus",window,pane,1));
		int pane2=newControl(135,320,139,330,"",4,0,4,256); // features: kControlSupportsFocus
		final int[] keyed={0};
		int focusTv=rt.nativeVector("test pane focus",(r,c)->r.ret((short)r.arg(1)==0?0:1)),keyTv=rt.nativeVector("test pane key",(r,c)->{keyed[0]=r.arg(2)&0xffff;r.ret(3);});
		h.memory.writeLong(p,rt.newRoutineDescriptor(focusTv,0x2e0,PpcRuntime.ISA_PPC));h.call("SetControlData",pane2,0,tag("foci"),4,p);
		h.memory.writeLong(p,rt.newRoutineDescriptor(keyTv,0x2ae0,PpcRuntime.ISA_PPC));h.call("SetControlData",pane2,0,tag("keyd"),4,p);
		h.eq("pane focus through its proc",0,h.call("SetKeyboardFocus",window,pane2,-1));h.call("GetKeyboardFocus",window,out);h.eq("pane focused",pane2,h.readLong(out));
		h.eq("key proc's part",3,h.call("HandleControlKey",pane2,0,'k',0));h.eq("key proc saw the character",'k',keyed[0]);
		h.eq("ClearKeyboardFocus",0,h.call("ClearKeyboardFocus",window));h.call("GetKeyboardFocus",window,out);h.eq("no focus",0,h.readLong(out));

		// ---- bevel buttons: toggle behaviour (min's high byte), hit testing, drawing
		int bevel=newControl(140,320,180,380,"B",0,0x100,0,33);
		h.eq("bevel button part",10,h.call("TestControl",bevel,(160<<16)|350)&0xffff);
		h.eq("bevel range",1,h.call("GetControlMaximum",bevel));
		h.eq("click",10,h.call("HandleControlClick",bevel,(160<<16)|350,0,0)&0xffff);h.eq("toggled on",1,h.call("GetControlValue",bevel));
		h.eq("a bevel sunk in",0x999999,pixel(335,145));
		h.call("HandleControlClick",bevel,(160<<16)|350,0,0);h.eq("toggled off",0,h.call("GetControlValue",bevel));h.eq("raised face",0xdddddd,pixel(335,145));
		h.eq("CreateBevelButtonControl",0,h.call("CreateBevelButtonControl",window,r(140,390,180,440),h.cfstr("C"),2,0,0,0,0,0,out));
		h.check("Carbon bevel button",rt.toolbox.controls.nativeDefinition(h.readLong(out)) instanceof AppearanceControls68k.Def);

		// ---- disclosure triangle (auto-toggle variant)
		int tri=newControl(190,320,204,334,"",0,0,1,66);
		h.eq("triangle part",4,h.call("TestControl",tri,(197<<16)|327)&0xffff);
		h.eq("click",4,h.call("HandleControlClick",tri,(197<<16)|327,0,0)&0xffff);h.eq("opened",1,h.call("GetControlValue",tri));
		h.check("triangle drawn",dark(190,320,204,334)>5);
		// a triangle with bounds wider than itself (Script Editor 1.8's "このスクリプトについて" label lies inside its 79-pixel
		// rectangle and is not drawn again when the window is deactivated): drawing it erases only the triangle
		int wide=newControl(210,320,226,400,"",0,0,0,64);
		h.call("PaintRect",r(214,350,222,395));h.call("HiliteControl",wide,255);
		h.eq("the label beside the triangle is kept",0x000000,pixel(370,218));h.check("the inactive triangle drawn",dark(210,320,226,336)>5);

		// ---- group box, separator, placard, window header, image well, pop-up arrow, little arrows, chasing arrows, clock
		int group=newControl(220,10,300,200,"Group",0,0,0,160);
		h.call("GetControlData",group,0,TREC,8,p,0);h.check("title rect",(short)h.readWord(p+6)>(short)h.readWord(p+2));
		h.eq("a group box takes no clicks",0,h.call("TestControl",group,(260<<16)|100)&0xffff);
		h.check("group title drawn",dark(220,20,236,70)>5);h.eq("etched frame",0x888888,pixel(10,260));
		int sep=newControl(310,10,312,200,"",0,0,0,144);h.eq("separator",0x888888,pixel(100,310));h.eq("separator's light line",0xffffff,pixel(100,311));
		newControl(320,10,336,100,"",0,0,0,224);h.eq("placard face",0xdddddd,pixel(50,328));
		newControl(340,10,360,200,"",0,0,0,336);h.eq("window header",0xeeeeee,pixel(50,350));
		int well=newControl(220,220,270,270,"",0,0,0,176);h.eq("image well part",26,h.call("TestControl",well,(240<<16)|240)&0xffff);h.eq("white well",0xffffff,pixel(245,245));
		newControl(220,280,236,296,"",0,0,0,192);h.check("pop-up arrow",dark(220,280,236,296)>3);
		int arrows=newControl(220,300,243,313,"",0,0,10,96);
		h.eq("up arrow",20,h.call("TestControl",arrows,(224<<16)|306)&0xffff);h.eq("down arrow",21,h.call("TestControl",arrows,(240<<16)|306)&0xffff);
		int chasing=newControl(250,300,266,316,"",0,0,0,112);int before=dark(250,300,266,316);
		h.check("chasing arrows drawn",before>5);long frame0=hash(250,300,266,316);h.call("IdleControls",window);h.check("the arrows turn at idle time",hash(250,300,266,316)!=frame0);
		int clock=newControl(320,220,340,320,"",2,0,2,240);h.check("clock text",dark(320,220,340,320)>10);h.eq("clock part",8,h.call("TestControl",clock,(330<<16)|250)&0xffff);
		int scroll=newControl(350,220,420,400,"",0,0,0,432);h.eq("scroll text box's bar",21,h.call("TestControl",scroll,(415<<16)|392)&0xffff);

		// ---- list box (Carbon), radio group, slider, the Appearance push button and auto-toggle check box
		h.eq("CreateListBoxControl",0,h.call("CreateListBoxControl",window,r(220,420,300,600),0,5,1,0,1,16,0,0,0,out));int lb=h.readLong(out);
		h.call("GetControlData",lb,0,LHAN,4,p,0);h.check("the list",h.readLong(p)!=0);h.eq("list box part",24,h.call("TestControl",lb,(240<<16)|450)&0xffff);
		h.eq("the list box takes the focus",0,h.call("SetKeyboardFocus",window,lb,24));
		int radio=newControl(310,420,330,600,"",0,0,0,416);h.eq("radio group draws nothing",0xffffff,pixel(500,320));
		int slider=newControl(340,420,358,600,"",50,0,100,48);
		int thumbX=420+(600-420-11)*50/100+5;h.eq("slider thumb",129,h.call("TestControl",slider,(345<<16)|thumbX)&0xffff);
		h.eq("slider page",22,h.call("TestControl",slider,(345<<16)|425)&0xffff);h.check("slider drawn",dark(340,420,358,600)>20);
		int vslider=newControl(300,604,360,620,"",100,0,100,48); // vertical: the maximum at the top (Audion's equalizer)
		h.eq("vertical slider's maximum at the top",129,h.call("TestControl",vslider,(305<<16)|612)&0xffff);
		h.call("SetControlValue",vslider,0);h.eq("its minimum at the bottom",129,h.call("TestControl",vslider,(355<<16)|612)&0xffff);
		int sb=h.call("NewControl",window,r(370,600,440,616),h.pstr(""),1,0,0,10,384,0); // kControlScrollBarProc: the classic scroll bar
		h.check("Appearance scroll bar is the Control Manager's own",h.rt.toolbox.controls.nativeDefinition(sb)==null);h.eq("its up arrow",20,h.call("TestControl",sb,(372<<16)|608)&0xffff);
		h.eq("its thumb",129,h.call("TestControl",sb,(390<<16)|608)&0xffff);
		int push=newControl(370,430,390,510,"OK",0,0,1,368);h.memory.writeByte(p,1);h.eq("default flag",0,h.call("SetControlData",push,0,DFLT,1,p));h.call("Draw1Control",push);
		h.eq("push button part",10,h.call("TestControl",push,(380<<16)|470)&0xffff);h.eq("the default ring",0x000000,pixel(470,366));
		int check=newControl(400,420,418,600,"Check",0,0,1,371);
		h.eq("check box part",11,h.call("TestControl",check,(409<<16)|425)&0xffff);
		h.call("HandleControlClick",check,(409<<16)|425,0,0);h.eq("auto-toggled",1,h.call("GetControlValue",check));
		h.check("check title",dark(400,440,418,500)>5);

		// ---- DrawControlInCurrentPort draws into the current port: PowerPlant draws a window's controls into an offscreen
		// GWorld and copies it to the window (DragThing 4.5's registration dialog came up blank: the controls went to the window)
		int label=newControl(430,10,450,200,"",0,0,0,288);setText(label,TEXT,"Offscreen");
		int field=newControl(430,220,446,400,"",0,0,0,272);setText(field,TEXT,"Typed");
		int button=newControl(430,420,450,500,"Go",0,0,1,368);
		long windowBefore=hash(425,5,455,505);
		int gwp=h.alloc(4);h.eq("NewGWorld",0,(short)h.call("NewGWorld",gwp,32,r(0,0,460,620),0,0,0));int gw=h.readLong(gwp);
		int savedPort=h.alloc(4),savedDevice=h.alloc(4);h.call("GetGWorld",savedPort,savedDevice);
		h.call("SetGWorld",gw,0);h.call("EraseRect",r(0,0,460,620));
		for(int c:new int[]{label,field,button})h.call("DrawControlInCurrentPort",c);
		h.call("SetGWorld",h.readLong(savedPort),h.readLong(savedDevice));
		h.eq("the window is left alone",windowBefore,hash(425,5,455,505));
		java.awt.image.BufferedImage off=h.rt.toolbox.api.quickDraw().scratchPortImage(gw);
		h.check("the static text is in the GWorld",darkIn(off,430,10,450,200)>10);
		h.check("the edit text's frame and text are in the GWorld",darkIn(off,429,219,447,401)>40);
		h.check("the push button is in the GWorld",darkIn(off,430,420,450,500)>20);
		int te=h.alloc(4);h.call("GetControlData",field,0,THAN,4,te,0);
		h.eq("the field's TextEdit record is back in the window",window,h.memory.readLong(h.memory.readLong(h.readLong(te))+82));
		h.call("DisposeGWorld",gw);

		snapshot();
		// ---- disposal: the focus goes with the control
		h.call("GetKeyboardFocus",window,out);h.eq("the list box has the focus",lb,h.readLong(out));
		h.call("DisposeControl",lb);h.call("GetKeyboardFocus",window,out);h.eq("focus gone with the list box",0,h.readLong(out));
		h.call("KillControls",window);
	}

	/**
	 * TEActivate in a window that is not shown yet draws no caret (its visRgn is empty): the Dialog Manager activates a dialog's
	 * first edit text item before the dialog shows, and AppleScript's display dialog then hides that item - the caret drawn into
	 * the buffer stayed under the message. Once the window shows, TEUpdate draws the caret.
	 */
	static void invisibleCaret(PpcCarbonHarness harness) throws Exception {
		h=harness;rect=h.alloc(8);out=h.alloc(4);
		h.call("SetRect",rect,40,40,340,200);
		h.eq("CreateNewWindow",0,h.call("CreateNewWindow",6,0x1f,rect,out));window=h.readLong(out); // not shown
		h.call("SetPortWindowPort",window);
		int te=h.call("TENew",r(20,20,40,200),r(20,20,40,200));h.check("TENew",te!=0);
		h.call("TEActivate",te);
		h.eq("no caret while the window is invisible",0,dark(20,18,40,24));
		h.call("ShowWindow",window);h.call("TEUpdate",r(0,0,160,300),te);
		h.check("the caret once the window shows",dark(20,18,40,24)>0);
		h.call("TEDispose",te);
	}

	static int r(int top,int left,int bottom,int right) throws Exception {int q=h.alloc(8);h.call("SetRect",q,left,top,right,bottom);return q;}
	static int newControl(int top,int left,int bottom,int right,String title,int value,int min,int max,int procId) throws Exception {
		int c=h.call("NewControl",window,r(top,left,bottom,right),h.pstr(title),1,value,min,max,procId,0);h.check("NewControl "+procId,c!=0);
		h.check("Java definition for "+procId,h.rt.toolbox.controls.nativeDefinition(c) instanceof AppearanceControls68k.Def);return c;
	}
	static int setText(int ctl,int tag,String s) throws Exception {return h.call("SetControlData",ctl,0,tag,s.length(),h.cstr(s));}
	static String getText(int ctl,int tag) throws Exception {
		int size=h.alloc(4);if(h.call("GetControlDataSize",ctl,0,tag,size)!=0)return null;int n=h.readLong(size),buf=h.alloc(n+1);
		h.eq("GetControlData",0,h.call("GetControlData",ctl,0,tag,n,buf,size));
		byte[] b=h.memory.readBytes(buf,n);return new String(b,java.nio.charset.StandardCharsets.ISO_8859_1);
	}
	/** The window's pixel at local (x, y) as RGB. */
	static int pixel(int x,int y) throws Exception {
		int[] px=h.rt.toolbox.api.quickDraw().windowPortPixels(window);int depth=px[4];int[] row=new int[px[2]];
		int[] clut=depth<=8?MacAppHost.of(h.rt.toolbox).devicePalette(depth):null;
		MacAppHost.readPixels(h.memory.raw(),px[0]+y*px[1],depth,clut,px[2],row);return row[x]&0xffffff;
	}
	static long hash(int top,int left,int bottom,int right) throws Exception {long x=17;for(int y=top;y<bottom;y++)for(int i=left;i<right;i++)x=x*31+pixel(i,y);return x;}
	/** Pixels in a local rectangle darker than mid grey. */
	static int dark(int top,int left,int bottom,int right) throws Exception {int n=0;for(int y=top;y<bottom;y++)for(int x=left;x<right;x++)if((pixel(x,y)>>>8&255)<128)n++;return n;}
	/** Pixels of an image's rectangle darker than mid grey. */
	static int darkIn(java.awt.image.BufferedImage img,int top,int left,int bottom,int right){int n=0;for(int y=top;y<bottom;y++)for(int x=left;x<right;x++)if((img.getRGB(x,y)>>>8&255)<128)n++;return n;}
	/** With -Dactest.png=<file>: the window's pixels as a PNG, to look at. */
	static void snapshot() throws Exception {
		String file=System.getProperty("actest.png");if(file==null)return;
		java.awt.image.BufferedImage img=new java.awt.image.BufferedImage(620,460,java.awt.image.BufferedImage.TYPE_INT_RGB);
		for(int y=0;y<460;y++)for(int x=0;x<620;x++)img.setRGB(x,y,pixel(x,y));
		javax.imageio.ImageIO.write(img,"png",new java.io.File(file));
	}
}
