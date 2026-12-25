import java.io.File;
import java.util.ArrayList;
import java.util.List;

/**
 * Navigation Services (PpcNavServices) inside a real Carbon program: the options defaults, NavGetFile / NavPutFile /
 * NavChooseFolder answered through -Dhzppc.navreply (the reply record's layout, the 'fss ' FSSpecs in its AEDescList,
 * replacing, saveFileName, NavDisposeReply), NavAskSaveChanges, NavCustomControl, and the CarbonLib 1.1 dialog objects with
 * an event procedure (create, run, the callback messages, NavDialogGetReply, dispose).
 */
public final class PpcNavServicesTest {
	static final int FSS=0x66737320,NULL_TYPE=0x6e756c6c;
	static final int R_SELECTION=6,R_SAVE_NAME=24;

	static File dir,a,b;

	static void answer(String s){System.setProperty("hzppc.navreply",s);}
	static int ostype(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}

	/** The files of a reply's selection, read back as a program would: AECountItems + AEGetNthPtr(typeFSS). */
	static List<File> selection(PpcCarbonHarness h,int reply) throws Exception {
		List<File> files=new ArrayList<File>();
		int count=h.alloc(4),key=h.alloc(4),type=h.alloc(4),spec=h.alloc(80),size=h.alloc(4);
		h.eq("AECountItems",0,h.call("AECountItems",reply+R_SELECTION,count));
		for(int i=1;i<=h.readLong(count);i++){
			h.eq("AEGetNthPtr",0,h.call("AEGetNthPtr",reply+R_SELECTION,i,FSS,key,type,spec,70,size));
			h.eq("item type",FSS,h.readLong(type));h.eq("item size",70,h.readLong(size));
			files.add(h.rt.toolbox.files.fileForSpec(spec).getCanonicalFile());
		}
		return files;
	}
	static File canon(File f) throws Exception {return f.getCanonicalFile();}

	public static void main(String[] args) throws Exception {
		dir=new File(System.getProperty("java.io.tmpdir"),"hz-navtest");dir.mkdirs();
		a=new File(dir,"alpha.txt");b=new File(dir,"beta.txt");
		java.nio.file.Files.write(a.toPath(),"a".getBytes());java.nio.file.Files.write(b.toPath(),"b".getBytes());
		new File(dir,"new.txt").delete();

		PpcCarbonHarness.run("NavLibrary",h->{
			h.eq("NavServicesCanRun",1,h.call("NavServicesCanRun")&0xff);
			h.check("NavLibraryVersion",h.call("NavLibraryVersion")!=0);
			h.eq("NavLoad",0,h.call("NavLoad"));h.eq("NavUnload",0,h.call("NavUnload"));
			int o=h.alloc(2048);
			h.eq("NavGetDefaultDialogOptions",0,h.call("NavGetDefaultDialogOptions",o));
			h.eq("version",0,h.readWord(o));h.eq("flags",0xe4,h.readLong(o+2));h.eq("location v",0xffff,h.readWord(o+6));h.eq("location h",0xffff,h.readWord(o+8));
			int c=h.alloc(66);
			h.eq("NavGetDefaultDialogCreationOptions",0,h.call("NavGetDefaultDialogCreationOptions",c));
			h.eq("c flags",0xe4,h.readLong(c+2));h.eq("c location",-1,h.readLong(c+6));h.eq("c modality",2,h.readLong(c+42));h.eq("c clientName",0,h.readLong(c+10));
			h.eq("NavCreatePreview of no file",-50,h.call("NavCreatePreview",0,0,0,0)); // previews are stored now (PpcCarbon16PrintTest): no object is paramErr
			// a classic program (no CarbonLib) importing NavigationLib: not available unless -Dhzppc.nav=true, so it keeps Standard File
			int canRun=h.rt.nativeSymbol("NavigationLib","NavServicesCanRun",Pef.CLASS_TVECTOR,false),version=h.rt.nativeSymbol("NavigationLib","NavLibraryVersion",Pef.CLASS_TVECTOR,false);
			Integer cbon=h.rt.toolbox.gestaltValues.remove(0x63626f6e);
			try{
				h.eq("classic NavServicesCanRun",0,h.rt.cpu.call(canRun)&0xff);h.eq("classic NavLibraryVersion",0,h.rt.cpu.call(version));
				System.setProperty("hzppc.nav","true");
				h.eq("classic NavServicesCanRun with hzppc.nav",1,h.rt.cpu.call(canRun)&0xff);h.check("classic NavLibraryVersion with hzppc.nav",h.rt.cpu.call(version)!=0);
			}finally{System.clearProperty("hzppc.nav");h.rt.toolbox.gestaltValues.put(0x63626f6e,cbon);}
		});

		PpcCarbonHarness.run("NavGetFile",h->{
			int reply=h.alloc(256);
			answer(a.getPath());
			h.eq("NavGetFile",0,h.call("NavGetFile",0,reply,0,0,0,0,0,0));
			h.eq("version",1,h.readWord(reply));h.eq("validRecord",1,h.readByte(reply+2));h.eq("replacing",0,h.readByte(reply+3));
			h.eq("selection type",0x6c697374,h.readLong(reply+R_SELECTION)); // 'list'
			List<File> files=selection(h,reply);h.eq("count",1,files.size());h.eq("file",canon(a),files.get(0));
			h.eq("NavDisposeReply",0,h.call("NavDisposeReply",reply));
			h.eq("disposed selection",NULL_TYPE,h.readLong(reply+R_SELECTION));h.eq("disposed handle",0,h.readLong(reply+R_SELECTION+4));
			// several files with kNavAllowMultipleFiles, a type list handle
			int tl=h.call("NewHandle",16);int tp=h.readLong(tl);h.memory.writeLong(tp,ostype("ttxt"));h.memory.writeWord(tp+6,1);h.memory.writeLong(tp+8,ostype("TEXT"));
			answer(a.getPath()+File.pathSeparator+b.getPath());
			h.eq("NavGetFile multiple",0,h.call("NavGetFile",0,reply,0,0,0,0,tl,0));
			files=selection(h,reply);h.eq("count",2,files.size());h.eq("second",canon(b),files.get(1));
			h.call("NavDisposeReply",reply);
			// cancelled: userCanceledErr, no valid record, and NavDisposeReply still fine
			answer("cancel");
			h.eq("NavGetFile cancel",-128,h.call("NavGetFile",0,reply,0,0,0,0,0,0));
			h.eq("cancel valid",0,h.readByte(reply+2));h.eq("cancel selection",NULL_TYPE,h.readLong(reply+R_SELECTION));
			h.eq("NavDisposeReply after cancel",0,h.call("NavDisposeReply",reply));
			h.eq("NavGetFile no reply",-50,h.call("NavGetFile",0,0,0,0,0,0,0,0));
		});

		PpcCarbonHarness.run("NavPutFile",h->{
			int reply=h.alloc(256),o=h.alloc(2048);
			h.call("NavGetDefaultDialogOptions",o);h.rt.toolbox.writePascal(o+1034,"new.txt",255);
			answer(dir.getPath()); // a folder: the default name in it
			h.eq("NavPutFile",0,h.call("NavPutFile",0,reply,o,0,ostype("TEXT"),ostype("ttxt"),0));
			h.eq("valid",1,h.readByte(reply+2));h.eq("replacing",0,h.readByte(reply+3));
			List<File> files=selection(h,reply);h.eq("file",new File(canon(dir),"new.txt"),files.get(0));
			h.check("not created",!new File(dir,"new.txt").exists());
			h.eq("saveFileName","new.txt",h.text(h.readLong(reply+R_SAVE_NAME)));
			h.eq("NavCompleteSave",0,h.call("NavCompleteSave",reply,0));
			h.eq("NavDisposeReply",0,h.call("NavDisposeReply",reply));h.eq("saveFileName released",0,h.readLong(reply+R_SAVE_NAME));
			answer(a.getPath()); // an existing file: replacing
			h.eq("NavPutFile replace",0,h.call("NavPutFile",0,reply,o,0,ostype("TEXT"),ostype("ttxt"),0));
			h.eq("replacing",1,h.readByte(reply+3));h.eq("replaced name","alpha.txt",h.text(h.readLong(reply+R_SAVE_NAME)));
			h.call("NavDisposeReply",reply);
		});

		PpcCarbonHarness.run("NavChooseFolder",h->{
			int reply=h.alloc(256);
			answer(dir.getPath());
			h.eq("NavChooseFolder",0,h.call("NavChooseFolder",0,reply,0,0,0,0));
			h.eq("valid",1,h.readByte(reply+2));h.eq("folder",canon(dir),selection(h,reply).get(0));
			// the chosen folder's FSSpec names it by its own directory ID and no name (Disk Copy 6.3 reads parID as the folder)
			int key=h.alloc(4),type=h.alloc(4),spec=h.alloc(80),size=h.alloc(4);
			h.eq("AEGetNthPtr",0,h.call("AEGetNthPtr",reply+R_SELECTION,1,FSS,key,type,spec,70,size));
			h.eq("folder FSSpec parID",h.rt.toolbox.files.fileManager.directoryIdFor(dir),h.readLong(spec+2));
			h.eq("folder FSSpec name",0,h.readByte(spec+6));
			h.call("NavDisposeReply",reply);
		});

		PpcCarbonHarness.run("NavAskSaveChanges",h->{
			int result=h.alloc(4),o=h.alloc(2048);h.call("NavGetDefaultDialogOptions",o);
			answer("save");h.eq("NavAskSaveChanges",0,h.call("NavAskSaveChanges",o,1,result,0,0));h.eq("save",1,h.readLong(result));
			answer("dontsave");h.call("NavAskSaveChanges",o,2,result,0,0);h.eq("don't save",3,h.readLong(result));
			answer("cancel");h.call("NavCustomAskSaveChanges",o,result,0,0);h.eq("cancel",2,h.readLong(result));
			answer("discard");h.eq("NavAskDiscardChanges",0,h.call("NavAskDiscardChanges",o,result,0,0));h.eq("discard",1,h.readLong(result));
			answer("cancel");h.call("NavAskDiscardChanges",o,result,0,0);h.eq("discard cancel",2,h.readLong(result));
			// successive answers: the first to this dialog, the next to the following one
			answer("save;"+a.getPath());
			h.call("NavAskSaveChanges",o,1,result,0,0);h.eq("sequence save",1,h.readLong(result));
			int reply=h.alloc(256);h.eq("sequence put",0,h.call("NavPutFile",0,reply,o,0,0,0,0));h.eq("sequence file",canon(a),selection(h,reply).get(0));
			h.call("NavDisposeReply",reply);
		});

		PpcCarbonHarness.run("NavCarbonDialogs",h->{
			final List<Integer> messages=new ArrayList<Integer>();final int[] seen=new int[8];final String[] mode={""};
			final int nameBuf=h.alloc(256),cbReply=h.alloc(256);
			int proc=h.rt.nativeVector("testNavEvent",(r,c)->{
				int msg=r.arg(0),cb=r.arg(1),ud=r.arg(2);messages.add(msg);seen[0]=ud;
				try{
					int ctx=h.readLong(cb+2);seen[1]=ctx;seen[2]=h.readLong(cb+6);
					if(msg==1&&h.readWord(cb+14)==h.readWord(cb+10))h.memory.writeWord(cb+14,h.readWord(cb+10)+40); // ask for a custom area 40 high
					if(msg==2){
						seen[3]=h.call("NavCustomControl",ctx,23,nameBuf); // kNavCtlGetEditFileName
						if(mode[0].equals("terminate"))h.call("NavCustomControl",ctx,30,0);
						if(mode[0].equals("accept"))h.call("NavCustomControl",ctx,16,0);
						if(mode[0].equals("controls")){ // a one-item DITL (static text) appended to the dialog window
							int ditl=h.call("NewHandle",2+14+4);int p=h.readLong(ditl);h.memory.writeWord(p,0);h.memory.writeWord(p+6+2,10);h.memory.writeWord(p+6+6,200);h.memory.writeWord(p+6+4,24);
							h.memory.writeByte(p+14,8);h.memory.writeByte(p+15,4);h.memory.load(p+16,"Hint".getBytes());
							seen[6]=h.call("NavCustomControl",ctx,19,ditl);int first=h.alloc(2);h.call("NavCustomControl",ctx,20,first);seen[7]=h.readWord(first);
							int block=h.alloc(8);h.memory.writeWord(block,0x403);h.memory.writeLong(block+2,h.readLong(cb+6));seen[3]=h.rt.trap(0xa08b,0,block,0); // CountDITL
						}
					}
					if(msg==12){seen[4]=h.readLong(cb+32);seen[5]=h.call("NavDialogGetReply",ctx,cbReply);}
					if(msg==3&&mode[0].equals("dispose"))h.call("NavDialogDispose",ctx);
				}catch(Exception e){throw new RuntimeException(e);}
			});
			int upp=h.call("NewNavEventUPP",proc);
			int o=h.alloc(66),out=h.alloc(4),reply=h.alloc(256);
			h.call("NavGetDefaultDialogCreationOptions",o);h.memory.writeLong(o+26,h.cfstr("Report.txt"));
			// Put dialog through a UPP: customize, start, accept, user action, terminate
			h.eq("NavCreatePutFileDialog",0,h.call("NavCreatePutFileDialog",o,ostype("TEXT"),ostype("ttxt"),upp,0x1234,out));
			int d=h.readLong(out);h.check("dialog ref",d!=0);
			h.eq("NavDialogGetUserAction before",0,h.call("NavDialogGetUserAction",d));
			h.eq("GetSaveFileName","Report.txt",h.text(h.call("NavDialogGetSaveFileName",d)));
			h.eq("SetSaveFileName",0,h.call("NavDialogSetSaveFileName",d,h.cfstr("Letter.txt")));
			answer(dir.getPath());
			h.eq("NavDialogRun",0,h.call("NavDialogRun",d));
			h.eq("messages",List.of(1,1,2,9,12,3),messages);
			h.eq("client data",0x1234,seen[0]);h.eq("context",d,seen[1]);h.check("window",seen[2]!=0);h.eq("window",seen[2],h.call("NavDialogGetWindow",d));
			h.eq("edit file name at start",0,seen[3]);h.eq("edit file name","Letter.txt",h.readP(nameBuf));
			h.eq("userAction in NavCBRec",3,seen[4]);h.eq("GetReply in the callback",0,seen[5]);
			h.eq("NavDialogGetUserAction",3,h.call("NavDialogGetUserAction",d));
			h.eq("NavDialogGetReply",0,h.call("NavDialogGetReply",d,reply));
			h.eq("put file",new File(canon(dir),"Letter.txt"),selection(h,reply).get(0));h.eq("put saveFileName","Letter.txt",h.text(h.readLong(reply+R_SAVE_NAME)));
			h.call("NavDisposeReply",reply);h.call("NavDisposeReply",cbReply);
			h.call("NavDialogDispose",d);
			h.eq("disposed",0,h.call("NavDialogGetUserAction",d));
			// Get dialog with a bare TVector, cancelled: no reply
			messages.clear();answer("cancel");mode[0]="controls";
			h.eq("NavCreateGetFileDialog",0,h.call("NavCreateGetFileDialog",0,0,proc,0,0,0,out));d=h.readLong(out);
			h.eq("run",0,h.call("NavDialogRun",d));
			h.eq("cancel messages",List.of(1,1,2,10,12,3),messages);
			// the hidden dialog stands for Navigation's window with items of its own: the first control ID is never 0 (Script Editor
			// 1.8 takes 0 for "no custom controls")
			h.eq("AddControlList",0,seen[6]);h.eq("first control ID",10,seen[7]);h.eq("items after AddControlList",11,seen[3]);
			h.eq("cancel action",1,h.call("NavDialogGetUserAction",d));h.eq("GetReply after cancel",-5694,h.call("NavDialogGetReply",d,reply));
			h.call("NavDialogDispose",d);
			// kNavCtlTerminate from kNavCBStart: the panel is never asked, no user action
			messages.clear();mode[0]="terminate";answer(a.getPath());
			h.call("NavCreateGetFileDialog",0,0,upp,0,0,0,out);d=h.readLong(out);h.call("NavDialogRun",d);
			h.eq("terminate messages",List.of(1,1,2,3),messages);h.eq("terminate action",0,h.call("NavDialogGetUserAction",d));
			h.call("NavDialogDispose",d);
			// kNavCtlAccept from kNavCBStart on a Choose Folder dialog whose location was set: that folder, without asking
			messages.clear();mode[0]="accept";answer("cancel");
			h.call("NavCreateChooseFolderDialog",0,upp,0,0,out);d=h.readLong(out);
			int loc=h.alloc(8),spec=h.alloc(80);h.rt.toolbox.files.writeFileSpec(spec,dir);h.eq("AECreateDesc",0,h.call("AECreateDesc",FSS,spec,70,loc));
			h.eq("SetLocation",0,h.call("NavCustomControl",d,8,loc));
			int got=h.alloc(8);h.eq("GetLocation",0,h.call("NavCustomControl",d,7,got));h.eq("location type",FSS,h.readLong(got));
			h.eq("unknown selector",-5698,h.call("NavCustomControl",d,99,0));
			h.call("NavDialogRun",d);h.eq("accept action",4,h.call("NavDialogGetUserAction",d));
			h.eq("accept reply",0,h.call("NavDialogGetReply",d,reply));h.eq("accepted folder",canon(dir),selection(h,reply).get(0));
			h.call("NavDisposeReply",reply);h.call("NavDialogDispose",d);
			// an ask-save-changes dialog disposed from its own kNavCBTerminate
			messages.clear();mode[0]="dispose";answer("dontsave");
			h.eq("NavCreateAskSaveChangesDialog",0,h.call("NavCreateAskSaveChangesDialog",o,1,upp,0,out));d=h.readLong(out);
			h.call("NavDialogRun",d);
			h.eq("ask messages",List.of(2,12,3),messages);h.eq("ask action in callback",7,seen[4]);h.eq("GetReply of an alert",-5695,seen[5]);
			h.eq("disposed in callback",0,h.call("NavDialogGetUserAction",d));
			// discard dialog without an event proc
			answer("discard");h.call("NavCreateAskDiscardChangesDialog",o,0,0,out);d=h.readLong(out);h.call("NavDialogRun",d);
			h.eq("discard action",8,h.call("NavDialogGetUserAction",d));h.call("NavDialogDispose",d);
		});
		PpcCarbonHarness.run("NavPutFileFormatAndCheckBoxes",h->{
			// Script Editor 1.8's Save As: a Format pop-up (popupExtension), and two check boxes of its own (kNavCtlAddControlList)
			// whose clicks it handles in kNavCBEvent by finding the item under the event's GLOBAL point
			final List<Integer> messages=new ArrayList<Integer>();final int[] seen=new int[12];final boolean[] added={false};final int[] first={0};
			int proc=h.rt.nativeVector("testNavFormat",(r,c)->{
				int msg=r.arg(0),cb=r.arg(1);messages.add(msg);
				try{
					int ctx=h.readLong(cb+2),window=h.readLong(cb+6);
					if(msg==1&&!added[0]){added[0]=true; // two check boxes, 18 pixels apart
						int ditl=h.call("NewHandle",2+2*(14+6));int p=h.readLong(ditl);h.memory.writeWord(p,1);
						for(int i=0;i<2;i++){int q=p+2+i*20;h.memory.writeWord(q+4,10+18*i);h.memory.writeWord(q+6,7);h.memory.writeWord(q+8,28+18*i);h.memory.writeWord(q+10,220);
							h.memory.writeByte(q+12,5);h.memory.writeByte(q+13,6);h.memory.load(q+14,(i==0?"Open  ":"Splash").getBytes());}
						h.call("NavCustomControl",ctx,19,ditl);int id=h.alloc(2);h.call("NavCustomControl",ctx,20,id);first[0]=h.readWord(id);}
					if(msg==8){int spec=h.readLong(cb+26);seen[0]=h.readLong(spec+6);seen[1]++;} // kNavCBPopupMenuSelect: the NavMenuItemSpec
					if(msg==0){ // kNavCBEvent: a click on the first check box only is toggled by the program
						int e=h.readLong(cb+26),item=h.readWord(cb+30);seen[2]=h.readWord(e);seen[3]=item;
						int port=h.alloc(4);h.call("GetPort",port);seen[4]=h.readLong(port)==window?1:0;
						int pt=h.alloc(4);h.memory.writeLong(pt,h.readLong(e+10));h.call("GlobalToLocal",pt);
						seen[5]=(short)h.call("FindDialogItem",window,h.readLong(pt))+1;
						if(item==first[0]+1){int out=h.alloc(4);h.call("GetDialogItemAsControl",window,item,out);int ctl=h.readLong(out);h.call("SetControlValue",ctl,h.call("GetControlValue",ctl)==0?1:0);}}
					if(msg==9){for(int i=1;i<=2;i++){int out=h.alloc(4);h.call("GetDialogItemAsControl",window,first[0]+i,out);seen[5+i]=h.call("GetControlValue",h.readLong(out));}
						seen[8]=messages.indexOf(8);seen[9]=messages.indexOf(0);}
				}catch(Exception e){throw new RuntimeException(e);}
			});
			int o=h.alloc(2048),reply=h.alloc(256);h.call("NavGetDefaultDialogOptions",o);
			String[][] items={{"TEXT","Text"},{"osas","Compiled"},{"APPL","Application"}};
			int ext=h.call("NewHandle",3*512);int p=h.readLong(ext);
			for(int i=0;i<3;i++){h.memory.writeLong(p+512*i+2,ostype("ToyS"));h.memory.writeLong(p+512*i+6,ostype(items[i][0]));h.rt.toolbox.writePascal(p+512*i+10,items[i][1],255);}
			h.memory.writeLong(o+1550,ext);
			answer(new File(dir,"Applet").getPath()+"|format=Application|item1=1|item2=1");
			h.eq("NavPutFile",0,h.call("NavPutFile",0,reply,o,proc,ostype("osas"),ostype("ToyS"),0));
			h.eq("one Format choice",1,seen[1]);h.eq("Format type",ostype("APPL"),seen[0]);
			h.check("Format before the clicks, both before accept",seen[8]>=0&&seen[9]>seen[8]&&messages.indexOf(9)>seen[9]);
			h.eq("event what (mouseDown)",1,seen[2]);h.eq("dialog port current",1,seen[4]);h.eq("item under the global point",seen[3],seen[5]);
			h.eq("first check box toggled by the program",1,seen[6]);h.eq("second check box set when the program ignores the click",1,seen[7]);
			h.call("NavDisposeReply",reply);
			// the program's own type is the Format shown first: choosing it is no change
			messages.clear();seen[1]=0;added[0]=false;
			answer(new File(dir,"Script").getPath()+"|format=Compiled");
			h.call("NavPutFile",0,reply,o,proc,ostype("osas"),ostype("ToyS"),0);h.eq("same Format: no kNavCBPopupMenuSelect",0,seen[1]);
			h.call("NavDisposeReply",reply);
		});

		System.clearProperty("hzppc.navreply");
		System.exit(0);
	}
}
