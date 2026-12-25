import java.io.ByteArrayOutputStream;
import java.util.ArrayList;
import java.util.List;

/**
 * The trap-level managers of {@link MiscManagers68k} reached the way a Carbon program reaches them: through the Toolbox
 * bridge (68K inline words) from PowerPC code - the Collection Manager with flatten procedures written as PowerPC routine
 * descriptors, ColorSync (system profile, elements, conversions, identity matching, flatten/open round trip), AVL trees
 * with a compare procedure, the Translation Manager, DebugLib, the Power Manager and speech recognition.
 */
public final class PpcManagers68kTest {
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}
	static byte[] bytes(String s){return s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);}
	static int buf(PpcCarbonHarness h,byte[] b) throws Exception {int p=h.alloc(Math.max(4,b.length));h.memory.load(p,b);return p;}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Collections",PpcManagers68kTest::collections);
		PpcCarbonHarness.run("ColorSync",PpcManagers68kTest::colorSync);
		PpcCarbonHarness.run("AVLTree",PpcManagers68kTest::avl);
		PpcCarbonHarness.run("MiscManagers",PpcManagers68kTest::misc);
		PpcCarbonHarness.run("TickParkFromPowerPc",PpcManagers68kTest::tickParkFromPowerPc);
		PpcCarbonHarness.run("MixedModeThinkC",PpcManagers68kTest::mixedModeThinkC);
		PpcCarbonHarness.run("NilRoutineDescriptor",PpcManagers68kTest::nilRoutineDescriptor);
		PpcCarbonHarness.run("CallUniversalProcPowerPcArgs",PpcManagers68kTest::callUniversalProcPowerPcArgs);
		PpcCarbonHarness.run("EmulatorRegisterFile",PpcManagers68kTest::emulatorRegisterFile);
		PpcCarbonHarness.run("TrapAddressFromPowerPc",PpcManagers68kTest::trapAddressFromPowerPc);
		System.exit(0);
	}

	// ------------------------------------------------------------------ Collection Manager

	static void collections(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int c=h.call("NewCollection");h.check("collection",c!=0);
		h.eq("empty",0,h.call("CountCollectionItems",c));
		h.eq("add foo",0,h.call("AddCollectionItem",c,fourcc("TEST"),2,3,buf(h,bytes("foo"))));
		h.eq("add bird",0,h.call("AddCollectionItem",c,fourcc("TEST"),1,4,buf(h,bytes("bird"))));
		h.eq("add abcd",0,h.call("AddCollectionItem",c,fourcc("ABCD"),7,0,0));
		h.eq("count",3,h.call("CountCollectionItems",c));
		h.eq("tags",2,h.call("CountCollectionTags",c));
		h.eq("tag exists",1,h.call("CollectionTagExists",c,fourcc("TEST")));
		h.eq("tag missing",0,h.call("CollectionTagExists",c,fourcc("NONE")));
		h.eq("tagged",2,h.call("CountTaggedCollectionItems",c,fourcc("TEST")));
		int out=h.alloc(64),size=h.alloc(4),tag=h.alloc(4),id=h.alloc(4),attr=h.alloc(4),index=h.alloc(4);
		h.eq("indexed tag",0,h.call("GetIndexedCollectionTag",c,1,tag));h.eq("first tag sorted",fourcc("ABCD"),h.readLong(tag));
		h.eq("get",0,h.call("GetCollectionItem",c,fourcc("TEST"),2,size,out));
		h.eq("size",3,h.readLong(size));h.eq("data","foo",new String(m.readBytes(out,3),"ISO-8859-1"));
		h.eq("missing",Collections68k.COLLECTION_ITEM_NOT_FOUND_ERR,(short)h.call("GetCollectionItem",c,fourcc("TEST"),9,size,out));
		h.eq("indexed info",0,h.call("GetIndexedCollectionItemInfo",c,2,tag,id,size,attr));
		h.eq("index 2 = TEST 1",1,h.readLong(id));h.eq("attributes default",Collections68k.DEFAULT_ATTRIBUTES,h.readLong(attr));
		h.eq("tagged item",0,h.call("GetTaggedCollectionItem",c,fourcc("TEST"),2,size,out));h.eq("second TEST","foo",new String(m.readBytes(out,3),"ISO-8859-1"));
		h.eq("item info",0,h.call("GetCollectionItemInfo",c,fourcc("TEST"),2,index,size,attr));h.eq("index",3,h.readLong(index));
		// replace, lock
		h.eq("replace",0,h.call("AddCollectionItem",c,fourcc("TEST"),2,5,buf(h,bytes("hello"))));
		h.eq("still 3",3,h.call("CountCollectionItems",c));
		h.eq("lock",0,h.call("SetCollectionItemInfo",c,fourcc("TEST"),2,Collections68k.LOCK_MASK,Collections68k.LOCK_MASK));
		h.eq("locked remove",Collections68k.COLLECTION_ITEM_LOCKED_ERR,(short)h.call("RemoveCollectionItem",c,fourcc("TEST"),2));
		h.eq("unlock",0,h.call("SetCollectionItemInfo",c,fourcc("TEST"),2,Collections68k.LOCK_MASK,0));
		h.eq("user attributes",0,h.call("SetIndexedCollectionItemInfo",c,1,0xffff,0x1234));
		h.eq("range",Collections68k.COLLECTION_INDEX_RANGE_ERR,(short)h.call("GetIndexedCollectionItem",c,9,size,out));
		// handles
		int hdl=h.call("NewHandle",0);
		h.eq("get hdl",0,h.call("GetCollectionItemHdl",c,fourcc("TEST"),2,hdl));h.eq("hdl size",5,h.call("GetHandleSize",hdl));
		// a non-persistent item stays out of the flattened form
		h.eq("add temp",0,h.call("AddCollectionItem",c,fourcc("TEMP"),1,2,buf(h,bytes("xy"))));
		h.eq("not persistent",0,h.call("SetCollectionItemInfo",c,fourcc("TEMP"),1,Collections68k.PERSISTENCE_MASK,0));
		// flatten through a PowerPC flatten procedure
		ByteArrayOutputStream flat=new ByteArrayOutputStream();int[] calls={0};
		int writer=rt.newRoutineDescriptor(rt.nativeVector("testFlatten",(r,cpu)->{int n=r.arg(0),data=r.arg(1);calls[0]++;flat.write(m.readBytes(data,n),0,n);h.eq("refCon",0x5eed,r.arg(2));r.ret(0);}),0x00000fe0,PpcRuntime.ISA_PPC);
		h.eq("flatten",0,h.call("FlattenCollection",c,writer,0x5eed));
		byte[] f=flat.toByteArray();
		h.eq("version",0x00010000,TrapManager68k.be32(f,0));h.eq("flat count",3,TrapManager68k.be32(f,8));h.check("proc called in pieces",calls[0]>1);
		h.eq("to hdl",0,h.call("FlattenCollectionToHdl",c,hdl));
		h.check("same as the proc's",java.util.Arrays.equals(f,m.readBytes(m.readLong(hdl),h.call("GetHandleSize",hdl))));
		// unflatten through a reading procedure
		int[] cursor={0};
		int reader=rt.newRoutineDescriptor(rt.nativeVector("testUnflatten",(r,cpu)->{int n=r.arg(0);m.load(r.arg(1),f,cursor[0],n);cursor[0]+=n;r.ret(0);}),0x00000fe0,PpcRuntime.ISA_PPC);
		int d=h.call("NewCollection");
		h.eq("unflatten",0,h.call("UnflattenCollection",d,reader,0));h.eq("all read",f.length,cursor[0]);
		h.eq("unflattened count",3,h.call("CountCollectionItems",d));
		h.eq("unflattened get",0,h.call("GetCollectionItem",d,fourcc("TEST"),2,size,out));h.eq("unflattened data","hello",new String(m.readBytes(out,5),"ISO-8859-1"));
		h.eq("user attributes kept",0,h.call("GetIndexedCollectionItemInfo",d,1,tag,id,size,attr));h.eq("attr",Collections68k.DEFAULT_ATTRIBUTES|0x1234,h.readLong(attr));
		int e=h.call("NewCollection");h.eq("from hdl",0,h.call("UnflattenCollectionFromHdl",e,hdl));h.eq("from hdl count",3,h.call("CountCollectionItems",e));
		// purge, clone, copy, exception procedure
		h.call("PurgeCollectionTag",d,fourcc("TEST"));h.eq("purged",1,h.call("CountCollectionItems",d));
		h.eq("clone",c,h.call("CloneCollection",c));h.eq("owners",2,h.call("CountCollectionOwners",c));h.call("DisposeCollection",c);h.eq("owners after",1,h.call("CountCollectionOwners",c));
		h.eq("copy",d,h.call("CopyCollection",c,d));h.eq("copied",4,h.call("CountCollectionItems",d));
		int handler=rt.newRoutineDescriptor(rt.nativeVector("testException",(r,cpu)->{h.eq("status",Collections68k.COLLECTION_ITEM_NOT_FOUND_ERR,(short)r.arg(1));r.ret(-1234);}),0x000002e0,PpcRuntime.ISA_PPC);
		h.call("SetCollectionExceptionProc",d,handler);h.eq("proc back",handler,h.call("GetCollectionExceptionProc",d));
		h.eq("exception result",-1234,(short)h.call("RemoveCollectionItem",d,fourcc("NONE"),1));
		h.call("EmptyCollection",d);h.eq("emptied",0,h.call("CountCollectionItems",d));
		h.call("DisposeCollection",c);h.call("DisposeCollection",d);h.call("DisposeCollection",e);
	}

	// ------------------------------------------------------------------ ColorSync

	static void colorSync(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int v=h.alloc(4);h.eq("version",0,h.call("CMGetColorSyncVersion",v));h.eq("3.0",0x0300,h.readLong(v));
		int ref=h.alloc(4);h.eq("system profile",0,h.call("CMGetSystemProfile",ref));int prof=h.readLong(ref);h.check("profile",prof!=0);
		int header=h.alloc(128);h.eq("header",0,h.call("CMGetProfileHeader",prof,header));
		h.eq("magic",fourcc("acsp"),h.readLong(header+36));h.eq("class",fourcc("mntr"),h.readLong(header+12));h.eq("space",fourcc("RGB "),h.readLong(header+16));
		int count=h.alloc(4);h.eq("count",0,h.call("CMCountProfileElements",prof,count));h.eq("elements",9,h.readLong(count));
		int found=h.alloc(4);h.eq("exists",0,h.call("CMProfileElementExists",prof,fourcc("rXYZ"),found));h.eq("rXYZ",1,h.readByte(found));
		int name=h.alloc(256),code=h.alloc(4);h.eq("description",0,h.call("CMGetScriptProfileDescription",prof,name,code));h.eq("name",ColorSync68k.GENERIC_RGB,h.readP(name));
		int valid=h.alloc(2),nf=h.alloc(2);h.eq("validate",0,h.call("CMValidateProfile",prof,valid,nf));h.eq("valid",1,h.readByte(valid));
		int size=h.alloc(4),data=h.alloc(64);
		h.eq("element size",0,h.call("CMGetProfileElement",prof,fourcc("wtpt"),size,0));h.eq("wtpt size",20,h.readLong(size));
		m.writeLong(size,20);h.eq("element",0,h.call("CMGetProfileElement",prof,fourcc("wtpt"),size,data));h.eq("XYZ type",fourcc("XYZ "),h.readLong(data));
		h.eq("tag missing",ColorSync68k.CM_ELEMENT_TAG_NOT_FOUND,h.call("CMGetProfileElement",prof,fourcc("none"),size,0));
		// conversions: XYZ -> Lab -> XYZ, the D50 white, RGB -> HSV -> RGB
		int src=h.alloc(32),lab=h.alloc(32),back=h.alloc(32);
		int[] xyz={16384,13107,9830};for(int i=0;i<3;i++)m.writeWord(src+2*i,xyz[i]);
		m.writeWord(src+8,31595);m.writeWord(src+10,32768);m.writeWord(src+12,27030);
		h.eq("XYZ->Lab",0,h.call("CMConvertXYZToLab",src,0,lab,2));
		h.check("white L 100",h.readWord(lab+8)>=65530);h.check("white a,b 0",Math.abs(h.readWord(lab+10)-32768)<=2&&Math.abs(h.readWord(lab+12)-32768)<=2);
		h.eq("Lab->XYZ",0,h.call("CMConvertLabToXYZ",lab,0,back,2));
		for(int i=0;i<3;i++)h.check("round trip "+i+": "+xyz[i]+" -> "+h.readWord(back+2*i),Math.abs(h.readWord(back+2*i)-xyz[i])<=8);
		int luv=h.alloc(32);h.eq("XYZ->Luv",0,h.call("CMConvertXYZToLuv",src,0,luv,1));h.eq("Luv->XYZ",0,h.call("CMConvertLuvToXYZ",luv,0,back,1));
		for(int i=0;i<3;i++)h.check("Luv round trip "+i,Math.abs(h.readWord(back+2*i)-xyz[i])<=16);
		int rgb=h.alloc(16),hsv=h.alloc(16);m.writeWord(rgb,65535);m.writeWord(rgb+2,32768);m.writeWord(rgb+4,0);
		h.eq("RGB->HSV",0,h.call("CMConvertRGBToHSV",rgb,hsv,1));h.eq("hue",5461,h.readWord(hsv));h.eq("value",65535,h.readWord(hsv+4));
		h.eq("HSV->RGB",0,h.call("CMConvertHSVToRGB",hsv,back,1));h.check("rgb back",Math.abs(h.readWord(back+2)-32768)<=2&&h.readWord(back)==65535&&h.readWord(back+4)==0);
		h.eq("RGB->HLS",0,h.call("CMConvertRGBToHLS",rgb,hsv,1));h.eq("HLS->RGB",0,h.call("CMConvertHLSToRGB",hsv,back,1));h.check("hls back",Math.abs(h.readWord(back+2)-32768)<=2);
		int fixed=h.alloc(12);h.eq("fixed",0,h.call("CMConvertXYZToFixedXYZ",src+8,fixed,1));h.eq("fixed Y",0x10000,h.readLong(fixed+4));
		// identity colour world
		int cw=h.alloc(4);h.eq("world",0,h.call("NCWNewColorWorld",cw,0,0));
		int colors=h.alloc(16);m.writeWord(colors,1234);m.writeWord(colors+2,5678);m.writeWord(colors+4,9012);
		h.eq("match",0,h.call("CWMatchColors",h.readLong(cw),colors,1));h.eq("unchanged",5678,h.readWord(colors+2));
		int gamut=h.alloc(4);m.writeLong(gamut,-1);h.eq("check",0,h.call("CWCheckColors",h.readLong(cw),colors,1,gamut));h.eq("in gamut",0,h.readLong(gamut));
		int info=h.alloc(20);h.eq("info",0,h.call("CMGetCWInfo",h.readLong(cw),info));h.eq("cmm","appl",ResourceFile68k.typeName(h.readLong(info+4)));
		h.call("CWDisposeColorWorld",h.readLong(cw));
		// flatten through a PowerPC procedure, reopen from a Ptr, edit a Handle-based profile
		ByteArrayOutputStream flat=new ByteArrayOutputStream();
		int writer=rt.newRoutineDescriptor(rt.nativeVector("testCMFlatten",(r,cpu)->{if(r.arg(0)==4){int n=m.readLong(r.arg(1));flat.write(m.readBytes(r.arg(2),n),0,n);}r.ret(0);}),0x00003fe0,PpcRuntime.ISA_PPC);
		h.eq("flatten",0,h.call("CMFlattenProfile",prof,0,writer,0,nf));
		byte[] icc=flat.toByteArray();h.eq("size field",icc.length,TrapManager68k.be32(icc,0));
		int loc=h.alloc(258);m.writeWord(loc,ColorSync68k.LOC_PTR);m.writeLong(loc+2,buf(h,icc));
		h.eq("open ptr",0,h.call("CMOpenProfile",ref,loc));int copy=h.readLong(ref);
		h.eq("copy desc",0,h.call("CMGetScriptProfileDescription",copy,name,code));h.eq("copy name",ColorSync68k.GENERIC_RGB,h.readP(name));
		int hdl=h.call("NewHandle",0);m.writeWord(loc,ColorSync68k.LOC_HANDLE);m.writeLong(loc+2,hdl);
		h.eq("copy to handle",0,h.call("CMCopyProfile",ref,loc,prof));int edited=h.readLong(ref);
		h.eq("handle filled",icc.length,h.call("GetHandleSize",hdl));
		h.eq("set element",0,h.call("CMSetProfileElement",edited,fourcc("test"),4,buf(h,bytes("abcd"))));
		h.eq("reference",0,h.call("CMSetProfileElementReference",edited,fourcc("test"),fourcc("tst2")));
		int tagOut=h.alloc(4),refs=h.alloc(2);h.eq("ind info",0,h.call("CMGetIndProfileElementInfo",edited,11,tagOut,size,refs));h.eq("tst2",fourcc("tst2"),h.readLong(tagOut));h.eq("shared",1,h.readByte(refs));
		int modified=h.alloc(2);h.call("CMProfileModified",edited,modified);h.eq("modified",1,h.readByte(modified));
		h.eq("update",0,h.call("CMUpdateProfile",edited));h.check("handle grew",h.call("GetHandleSize",hdl)>icc.length+24);
		h.eq("reopen",0,h.call("CMOpenProfile",ref,loc));int again=h.readLong(ref);
		h.eq("reopened count",0,h.call("CMCountProfileElements",again,count));h.eq("11 elements",11,h.readLong(count));
		m.writeLong(size,4);h.eq("partial",0,h.call("CMGetPartialProfileElement",again,fourcc("tst2"),1,size,data));h.eq("partial data","bcd",new String(m.readBytes(data,3),"ISO-8859-1"));h.eq("partial size",3,h.readLong(size));
		int rc=h.alloc(4);h.eq("clone",0,h.call("CMCloneProfileRef",again));h.call("CMGetProfileRefCount",again,rc);h.eq("refcount",2,h.readLong(rc));
		for(int p:new int[]{again,again,edited,copy,prof})h.eq("close",0,h.call("CMCloseProfile",p));
		// defaults, searches, PostScript
		h.eq("gray default",0,h.call("CMGetDefaultProfileBySpace",fourcc("GRAY"),ref));h.call("CMGetProfileHeader",h.readLong(ref),header);h.eq("gray space",fourcc("GRAY"),h.readLong(header+16));
		int search=h.alloc(44);m.writeLong(search+8,fourcc("RGB "));m.writeLong(search+36,0x04);int sref=h.alloc(4);
		h.eq("search",0,h.call("CMNewProfileSearch",search,0,count,sref));h.check("found RGB profiles",h.readLong(count)>=1);
		h.eq("search open",0,h.call("CMSearchGetIndProfile",h.readLong(sref),1,ref));h.call("CMDisposeProfileSearch",h.readLong(sref));
		int[] iterated={0};int iter=rt.newRoutineDescriptor(rt.nativeVector("testIterate",(r,cpu)->{iterated[0]++;h.eq("iterate version",0x00020000,m.readLong(r.arg(0)));r.ret(0);}),0x000003e0,PpcRuntime.ISA_PPC);
		int seed=h.alloc(4);h.eq("iterate",0,h.call("CMIterateColorSyncFolder",iter,seed,count,0));h.eq("iterated all",h.readLong(count),iterated[0]);
		StringBuilder ps=new StringBuilder();
		int psProc=rt.newRoutineDescriptor(rt.nativeVector("testPS",(r,cpu)->{if(r.arg(0)==4){int n=m.readLong(r.arg(1));ps.append(new String(m.readBytes(r.arg(2),n),java.nio.charset.StandardCharsets.US_ASCII));}r.ret(0);}),0x00003fe0,PpcRuntime.ISA_PPC);
		h.eq("system again",0,h.call("CMGetSystemProfile",ref));
		h.eq("ps colour space",0,h.call("CMGetPS2ColorSpace",h.readLong(ref),0,psProc,0,nf));h.check("CIEBasedABC: "+ps,ps.toString().startsWith("[/CIEBasedABC"));
	}

	// ------------------------------------------------------------------ AVL trees

	static void avl(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int compare=rt.newRoutineDescriptor(rt.nativeVector("testCompare",(r,cpu)->{int a=m.readLong(r.arg(1)),b=m.readLong(r.arg(2));r.ret(Integer.compare(a,b));}),0x00002ff0,PpcRuntime.ISA_PPC);
		int sizeProc=rt.newRoutineDescriptor(rt.nativeVector("testSize",(r,cpu)->r.ret(4)),0x000003f0,PpcRuntime.ISA_PPC);
		List<Integer> disposed=new ArrayList<Integer>();
		int dispose=rt.newRoutineDescriptor(rt.nativeVector("testDispose",(r,cpu)->disposed.add(m.readLong(r.arg(1)))),0x000003c0,PpcRuntime.ISA_PPC);
		int tree=h.alloc(4);h.eq("init",0,h.call("AVLInit",0,compare,sizeProc,dispose,77,tree));int t=h.readLong(tree);h.check("tree",t!=0);
		int item=h.alloc(4);
		for(int v:new int[]{5,3,8,1,4,7,9,2,6}){m.writeLong(item,v);h.eq("insert "+v,0,h.call("AVLInsert",t,item));}
		m.writeLong(item,4);h.eq("duplicate",MiscManagers68k.ERR_ITEM_ALREADY_IN_TREE,(short)h.call("AVLInsert",t,item));
		int count=h.alloc(4);h.eq("count",0,h.call("AVLCount",t,count));h.eq("9 items",9,h.readLong(count));
		int out=h.alloc(4),size=h.alloc(4);
		m.writeLong(item,7);h.eq("find",0,h.call("AVLFind",t,item,out,size));h.eq("found",7,h.readLong(out));h.eq("size",4,h.readLong(size));
		m.writeLong(item,42);h.eq("not found",MiscManagers68k.ERR_ITEM_NOT_FOUND_IN_TREE,(short)h.call("AVLFind",t,item,out,size));
		h.eq("ind item",0,h.call("AVLGetIndItem",t,3,out,size));h.eq("third",3,h.readLong(out));
		List<Integer> order=new ArrayList<Integer>();int[] maxLevel={0};
		int walker=rt.newRoutineDescriptor(rt.nativeVector("testWalk",(r,cpu)->{if((r.arg(2)&0xffff)==1)order.add(m.readLong(r.arg(1)));maxLevel[0]=Math.max(maxLevel[0],r.arg(4));h.eq("walk refCon",99,r.arg(6));r.ret(0);}),0x000febe0,PpcRuntime.ISA_PPC);
		h.eq("walk",0,h.call("AVLWalk",t,walker,0,99));h.eq("in order",java.util.Arrays.asList(1,2,3,4,5,6,7,8,9),order);h.check("balanced (depth "+maxLevel[0]+")",maxLevel[0]<=3);
		order.clear();h.eq("walk back",0,h.call("AVLWalk",t,walker,1,99));h.eq("reverse",java.util.Arrays.asList(9,8,7,6,5,4,3,2,1),order);
		m.writeLong(item,5);h.eq("remove",0,h.call("AVLRemove",t,item,out,size));h.eq("removed data",5,h.readLong(out));h.eq("dispose proc",java.util.Arrays.asList(5),disposed);
		order.clear();h.call("AVLWalk",t,walker,0,99);h.eq("after remove",java.util.Arrays.asList(1,2,3,4,6,7,8,9),order);
		int rc=h.alloc(4);h.eq("refcon",0,h.call("AVLGetRefcon",t,rc));h.eq("77",77,h.readLong(rc));
		disposed.clear();h.eq("dispose",0,h.call("AVLDispose",tree,0));h.eq("tree cleared",0,h.readLong(tree));h.eq("all disposed",8,disposed.size());
		h.eq("invalid",MiscManagers68k.ERR_NOT_VALID_TREE,(short)h.call("AVLCount",t,count));
	}

	// ------------------------------------------------------------------ the rest

	static void misc(PpcCarbonHarness h) throws Exception {
		M68kMemory m=h.memory;Toolbox68k tb=h.rt.toolbox;
		h.eq("TaskLevel",0,h.call("TaskLevel"));
		int mhz=h.call("GetCPUSpeed");h.check("GetCPUSpeed "+mhz,mhz>=25&&mhz<=2000);
		h.call("DisableIdle");h.call("EnableIdle");h.check("IdleUpdate",h.call("IdleUpdate")!=0);
		// DebugLib
		int name=h.alloc(256),sig=h.alloc(4),sel=h.alloc(4),setting=h.alloc(2);
		h.eq("component",0,h.call("NewDebugComponent",fourcc("hzts"),h.pstr("Test Component"),0));
		h.eq("duplicate",MiscManagers68k.DEBUGGING_DUPLICATE_SIGNATURE_ERR,h.call("NewDebugComponent",fourcc("hzts"),h.pstr("Again"),0));
		h.eq("option",0,h.call("NewDebugOption",fourcc("hzts"),5,h.pstr("Verbose")));
		h.eq("component info",0,h.call("GetDebugComponentInfo",1,sig,name));h.eq("sig",fourcc("hzts"),h.readLong(sig));h.eq("name","Test Component",h.readP(name));
		h.eq("set option",0,h.call("SetDebugOptionValue",fourcc("hzts"),5,1));
		h.eq("option info",0,h.call("GetDebugOptionInfo",1,fourcc("hzts"),sel,name,setting));h.eq("selector",5,h.readLong(sel));h.eq("option name","Verbose",h.readP(name));h.eq("on",1,h.readByte(setting));
		h.eq("no match",MiscManagers68k.DEBUGGING_NO_MATCH_ERR,h.call("GetDebugOptionInfo",2,fourcc("hzts"),sel,name,setting));
		h.eq("dispose component",0,h.call("DisposeDebugComponent",fourcc("hzts")));
		// Translation Manager: the program file itself as the document
		java.io.File doc=tb.app.file;int type=FinderInfo68k.type(doc);
		int spec=h.alloc(70);h.eq("spec",0,tb.files.fileManager.writeFSSpec(spec,doc));
		int types=h.alloc(12);m.writeLong(types,fourcc("TEXT"));m.writeLong(types+4,type);
		int how=h.alloc(2),path=h.alloc(64);
		h.eq("native",0,h.call("CanDocBeOpened",spec,0,fourcc("hzts"),types,1,how,path));h.eq("domNative",MiscManagers68k.DOM_NATIVE,h.readWord(how));
		m.writeLong(types+4,0);
		h.eq("cannot",MiscManagers68k.NO_TYPE_ERR,(short)h.call("CanDocBeOpened",spec,0,fourcc("hzts"),types,1,how,path));h.eq("domCannot",0,h.readWord(how));
		int kind=h.alloc(64);h.eq("kind",0,h.call("GetDocumentKindString",0,fourcc("APPL"),fourcc("hzts"),kind));h.eq("application","application program",h.readP(kind));
		int list=h.alloc(16),n=h.alloc(2);m.writeLong(types,fourcc("TEXT"));m.writeLong(types+4,fourcc("PICT"));m.writeWord(n,4);
		h.eq("extend",0,h.call("ExtendFileTypeList",types,2,list,n));h.eq("extended count",2,(short)h.readWord(n));h.eq("extended",fourcc("PICT"),h.readLong(list+4));
		h.eq("translate",MiscManagers68k.NO_TRANSLATION_PATH_ERR,(short)h.call("TranslateScrap",0,0,fourcc("TEXT"),0,0));
		// AppleWorks 5 imports Easy Open as the weak library "Translation" and calls it unchecked (Gestalt 'xlat' says PowerPC)
		int paths=h.rt.nativeSymbol("Translation","GetFileTranslationPaths",Pef.CLASS_TVECTOR,true);
		h.check("Translation library resolves",PpcRuntime.isNativeLibrary("Translation")&&paths!=0);
		h.eq("no translation paths",0,h.rt.cpu.call(paths,new int[]{spec,0,0,h.alloc(64)},null));
		// speech recognition is not installed
		int system=h.alloc(4);m.writeLong(system,-1);
		h.eq("SROpenRecognitionSystem",MiscManagers68k.K_SR_NOT_AVAILABLE,(short)h.call("SROpenRecognitionSystem",system,fourcc("srs1")));h.eq("system cleared",0,h.readLong(system));
	}

	// ------------------------------------------------------------------ scheduler polls from PowerPC code

	/** PowerPC code called from a 68K program polls with the 68K CPU standing still in the Mixed Mode call: the Ticks spin
	 *  park must not judge the PowerPC work by the 68K CPU's old PCs (StuffIt Expander's UnStuffEnginePPC, called after a
	 *  68K loop that compared $16A, was parked at every poll and ran at 1.5 MIPS). */
	static void tickParkFromPowerPc(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int loop68=h.alloc(16); // moveq #40,d0; loop: cmp.l $016A,d3; dbra d0,loop; rts
		int[] w68={0x7028,0xb6b8,0x016a,0x51c8,0xfffa,0x4e75};for(int i=0;i<w68.length;i++)m.writeWord(loop68+2*i,w68[i]);
		rt.cpu68.callPascal(loop68,0);
		h.check("the 68K CPU's recent PCs read Ticks",rt.cpu68.spinningOn(0x016a));
		int code=h.alloc(24),tvector=h.alloc(8); // li r3,0; lis r4,0x20; mtctr r4; loop: addi r3,r3,1; bdnz loop; blr
		int[] ppc={0x38600000,0x3c800020,0x7c8903a6,0x38630001,0x4200fffc,0x4e800020};for(int i=0;i<ppc.length;i++)m.writeLong(code+4*i,ppc[i]);
		m.writeLong(tvector,code);m.writeLong(tvector+4,0);
		rt.cpu.call(tvector,new int[0],null); // warm-up
		long started=System.nanoTime();
		h.eq("iterations",0x200000,rt.cpu.call(tvector,new int[0],null));
		long ms=(System.nanoTime()-started)/1_000_000;
		h.check("4M PowerPC instructions run without tick parks ("+ms+" ms; parked at every poll they take seconds)",ms<1000);
	}

	/** kThinkCStackBased (Mixed Mode convention 5): THINK C pushes a char with MOVE.B, so the byte is the high byte of its stack
	 *  word. AppleWorks 5's 68K MDEF passes its message to PowerPC code so (procInfo $FDC5: long, char, long, long, long); the
	 *  low byte is garbage, and the palettes got message $2A instead of mDrawMsg and stayed blank. */
	static void mixedModeThinkC(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int[] got=new int[5];
		int tv=rt.nativeVector("testThinkC",(r,cpu)->{for(int i=0;i<5;i++)got[i]=r.arg(i);});
		int rd=rt.newRoutineDescriptor(tv,0xfdc5,PpcRuntime.ISA_PPC);
		int saved=rt.cpu68.a[7],args=(saved-64)&~1;
		m.writeLong(args,0x11111111);m.writeWord(args+4,0x032a);m.writeLong(args+6,0x33333333);m.writeLong(args+10,0x44444444);m.writeLong(args+14,0x55555555);
		rt.cpu68.a[7]=args;rt.cpu68.callPascal(rd,18);rt.cpu68.a[7]=saved;
		h.eq("long before the char",0x11111111,got[0]);h.eq("the char is the word's high byte",3,got[1]);h.eq("long after it",0x33333333,got[2]);h.eq("last long",0x55555555,got[4]);
		// and the other way: PowerPC code calling a THINK C routine puts the char in the high byte
		int code=h.alloc(8);m.writeWord(code,0x7000);m.writeWord(code+2,0x102f);m.writeWord(code+4,0x0008);m.writeWord(code+6,0x4e75); // moveq #0,d0; move.b 8(sp),d0; rts
		h.eq("a 68K THINK C routine reads the char",3,rt.callUniversal(code,0xfdf5,new int[]{0x11111111,3,0x33333333,0x44444444,0x55555555}));
	}

	/** CallUniversalProc of PowerPC code passes the arguments along whatever procInfo says: SoundApp calls its I/O completion
	 *  object with procInfo $101 (no parameter in it) and reads the parameter block from r3 - it got 0, so the last buffer of
	 *  every sound was never read and files stopped short. */
	static void callUniversalProcPowerPcArgs(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;
		int[] got=new int[3];
		int tv=rt.nativeVector("testCompletion",(r,cpu)->{for(int i=0;i<3;i++)got[i]=r.arg(i);r.ret(0);});
		int rd=rt.newRoutineDescriptor(tv,0x101,PpcRuntime.ISA_PPC);
		int call=rt.nativeSymbol("InterfaceLib","CallUniversalProc",Pef.CLASS_TVECTOR,false);
		rt.cpu.call(call,new int[]{rd,0x101,0x0033fcd4,0x22222222,0x33333333},null);
		h.eq("first argument (procInfo has none)",0x0033fcd4,got[0]);h.eq("second",0x22222222,got[1]);h.eq("third",0x33333333,got[2]);
	}

	/** The 68K emulator keeps one register file: what a 68K routine called from PowerPC code leaves in its registers is there
	 *  for the next one, at the top level and while 68K code waits in a call to PowerPC code; the 68K caller gets its own
	 *  registers back when that call returns. Canvas 3.5.4's PowerPC code calls the THINK C "SetA4" routine of its 'aCOD'
	 *  resource and then 68K callbacks that use A4 as it set it (they ran with A4 = 0, then with a tool's A4, and crashed). */
	static void emulatorRegisterFile(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int setA4=h.alloc(8);m.writeWord(setA4,0x200c);m.writeLong(setA4+2,0x286f0004);m.writeWord(setA4+6,0x4e75); // move.l a4,d0; movea.l 4(sp),a4; rts
		int getA4=h.alloc(4);m.writeWord(getA4,0x200c);m.writeWord(getA4+2,0x4e75);                                // move.l a4,d0; rts
		rt.callUniversal(setA4,0xf1,new int[]{0x00123450}); // C, a long result, a long argument
		h.eq("A4 set by one 68K routine is there for the next",0x00123450,rt.callUniversal(getA4,0x31,new int[0]));
		// 68K code (A4 = $11111110) calls PowerPC code, which sets A4 for a 68K callback and calls it
		int[] inner=new int[1];
		int tv=rt.nativeVector("testSetA4Callback",(r,cpu)->{r.callUniversal(setA4,0xf1,new int[]{0x22222220});inner[0]=r.callUniversal(getA4,0x31,new int[0]);r.ret(0);});
		int rd=rt.newRoutineDescriptor(tv,0,PpcRuntime.ISA_PPC);
		int outer=h.alloc(16);int[] code={0x287c,0x1111,0x1110,0x4eb9,rd>>>16,rd&0xffff,0x200c,0x4e75}; // movea.l #$11111110,a4; jsr rd; move.l a4,d0; rts
		for(int i=0;i<code.length;i++)m.writeWord(outer+2*i,code[i]);
		rt.cpu68.callPascal(outer,0);
		h.eq("the callback sees the A4 the PowerPC code set while 68K code waits in the call",0x22222220,inner[0]);
		h.eq("the 68K caller has its own A4 back",0x11111110,rt.cpu68.d[0]);
	}

	/** CallUniversalProc of a Toolbox trap's GetTrapAddress address calls the trap with its own interface, whatever procInfo
	 *  says (on a Power Macintosh most traps are native routine descriptors, called with the arguments as they are). Canvas
	 *  3.5.4 calls FrameOval's address with procInfo 3: "Mixed Mode calling convention 3 is not supported" when an oval was drawn. */
	static void trapAddressFromPowerPc(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;M68kMemory m=h.memory;
		int rect=h.alloc(8);m.writeLong(rect,0);m.writeLong(rect+4,0);
		rt.callUniversal(rt.cpu68.trapRomAddress(0xa8a7),3,new int[]{rect,1,2,3,4,0}); // SetRect(r, left 1, top 2, right 3, bottom 4)
		h.eq("SetRect's top",2,m.readWord(rect));h.eq("left",1,m.readWord(rect+2));h.eq("bottom",4,m.readWord(rect+4));h.eq("right",3,m.readWord(rect+6));
	}

	/** NewRoutineDescriptor of a NIL procedure is NIL, as the Mixed Mode Manager answers: Resorcerer 2.2 hands
	 *  NewDlgHookProc(NULL) to SFPutFile as "no hook" (a descriptor of address 0 was called and Save File As crashed). */
	static void nilRoutineDescriptor(PpcCarbonHarness h) throws Exception {
		PpcRuntime rt=h.rt;
		int newRd=rt.nativeSymbol("InterfaceLib","NewRoutineDescriptor",Pef.CLASS_TVECTOR,false);
		h.eq("NewRoutineDescriptor(NULL) = NULL",0,rt.cpu.call(newRd,new int[]{0,0x3a0,1},null));
		int tv=rt.nativeVector("testHook",(r,cpu)->r.ret(0));
		int rd=rt.cpu.call(newRd,new int[]{tv,0x3a0,1},null);h.check("a real procedure gets a descriptor",rd!=0&&rt.isRoutineDescriptor(rd));
	}
}
