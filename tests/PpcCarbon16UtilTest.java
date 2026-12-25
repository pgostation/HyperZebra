import java.io.File;
import java.nio.file.Files;

/**
 * The CarbonLib 1.6 utility exports PpcCarbonUtilities and PpcUrlAccess add, called as a PowerPC Carbon program calls them:
 * ColorSync's display gamma and system-profile display, the (empty) workflow database, Image Capture's device list and the
 * objects a device library builds, Internet Config profiles with their own preferences, FSRef folder/alias/resource-file
 * calls with data-fork resource files, collections' retain counts, the scrap by name, the machine name, Sound Manager
 * info, the Sound Converter (ConvertBuffer and FillBuffer) and the UPP types the UI 3.3 table lacked.
 * Headless; the only files are made in the temporary folder.
 */
public final class PpcCarbon16UtilTest {
	private PpcCarbon16UtilTest(){}

	static int fourcc(String s){return (s.charAt(0)&255)<<24|(s.charAt(1)&255)<<16|(s.charAt(2)&255)<<8|(s.charAt(3)&255);}

	static void colorSync(PpcCarbonHarness h) throws Exception {
		int size=h.alloc(4),avid=h.alloc(4);
		h.eq("CMGetGammaByAVID size query",0,h.call("CMGetGammaByAVID",1,0,size));
		int n=h.readLong(size);h.eq("identity table size (3 channels of 256 bytes)",10+768,n);
		int g=h.alloc(n);h.memory.writeLong(size,n);
		h.eq("CMGetGammaByAVID",0,h.call("CMGetGammaByAVID",1,g,size));
		h.eq("table type",0,h.readLong(g));h.eq("channels",3,h.readWord(g+4));h.eq("entries",256,h.readWord(g+6));h.eq("entry 200 is linear",200,h.readByte(g+10+200));
		h.memory.writeLong(size,4);h.eq("buffer too small",-50,h.call("CMGetGammaByAVID",1,g,size));h.eq("size told",n,h.readLong(size));
		// a formula gamma set and read back
		int f=h.alloc(40);h.memory.writeLong(f,1);for(int i=0;i<9;i++)h.memory.writeLong(f+4+4*i,0x00018000);
		h.eq("CMSetGammaByAVID",0,h.call("CMSetGammaByAVID",1,f));
		h.memory.writeLong(size,0);h.call("CMGetGammaByAVID",1,0,size);h.eq("formula size",40,h.readLong(size));
		int back=h.alloc(40);h.memory.writeLong(size,40);h.eq("get the formula",0,h.call("CMGetGammaByAVID",1,back,size));h.eq("formula type",1,h.readLong(back));h.eq("red gamma",0x00018000,h.readLong(back+4));
		h.memory.writeLong(f,7);h.eq("invalid gamma type",-50,h.call("CMSetGammaByAVID",1,f));
		h.eq("no such display",-6222,h.call("CMGetGammaByAVID",99,g,size));h.eq("size cleared",0,h.readLong(size));
		h.eq("CMGetSystemProfileAVID",0,h.call("CMGetSystemProfileAVID",avid));h.eq("the main display",1,h.readLong(avid));
		h.eq("CMSetSystemProfileAVID main",0,h.call("CMSetSystemProfileAVID",1));
		h.eq("CMSetSystemProfileAVID unknown display",-6222,h.call("CMSetSystemProfileAVID",42));
		int prof=h.alloc(4);h.eq("CMGetSystemProfilePriv",0,h.call("CMGetSystemProfilePriv",prof));h.check("a profile",h.readLong(prof)!=0);h.call("CMCloseProfile",h.readLong(prof));
		int cmm=h.alloc(4);h.eq("CMGetPreferredCMMGlobal",0,h.call("CMGetPreferredCMMGlobal",cmm));h.eq("Apple's CMM",fourcc("appl"),h.readLong(cmm));
		h.eq("CMSetPreferredCMMGlobal unknown CMM",-175,h.call("CMSetPreferredCMMGlobal",fourcc("KCMS")));
		h.eq("CMSetPreferredCMMGlobal appl",0,h.call("CMSetPreferredCMMGlobal",fourcc("appl")));
		// workflows: an empty database
		int count=h.alloc(4);h.memory.writeLong(count,77);
		h.eq("CMInitWorkflows",0,h.call("CMInitWorkflows"));h.eq("CMCountWorkflows",0,h.call("CMCountWorkflows",count));h.eq("no workflows",0,h.readLong(count));
		int ref=h.alloc(4);h.memory.writeLong(ref,77);h.eq("CMGetIndWorkflow",-176,h.call("CMGetIndWorkflow",1,ref));h.eq("ref cleared",0,h.readLong(ref));
		h.eq("CMWorkflowIsActive",0,h.call("CMWorkflowIsActive",0)&0xff);h.eq("CMActivateCurrentWorkflow",-176,h.call("CMActivateCurrentWorkflow"));
		h.eq("CMImportWorkflow",-171,h.call("CMImportWorkflow",0,0));
	}

	static void imageCapture(PpcCarbonHarness h) throws Exception {
		int pb=h.alloc(64);
		h.eq("ICAGetDeviceList",0,h.call("ICAGetDeviceList",pb,0));int list=h.readLong(pb+6);h.check("a device list",list!=0);
		h.memory.writeLong(pb+6,list);h.eq("ICAGetChildCount",0,h.call("ICAGetChildCount",pb,0));h.eq("no devices",0,h.readLong(pb+10));
		h.memory.writeLong(pb+6,list);h.memory.writeLong(pb+10,0);h.eq("ICAGetNthChild out of range",-9907,h.call("ICAGetNthChild",pb,0));h.eq("err in the header",-9907,(short)h.readWord(pb));h.eq("child cleared",0,h.readLong(pb+14));
		h.memory.writeLong(pb+6,list);h.eq("ICAGetObjectInfo",0,h.call("ICAGetObjectInfo",pb,0));h.eq("kICAList",fourcc("objl"),h.readLong(pb+10));
		h.memory.writeLong(pb+6,0x1234560);h.memory.writeLong(pb+10,77);h.eq("invalid object",-9905,h.call("ICAGetChildCount",pb,0));h.eq("count cleared",0,h.readLong(pb+10));
		// a device library builds a camera with a file and a property
		h.memory.writeLong(pb+6,list);h.memory.writeLong(pb+10,fourcc("icdv"));h.memory.writeLong(pb+14,fourcc("cmra"));
		h.eq("ICDNewObject camera",0,h.call("ICDNewObject",pb,0));int camera=h.readLong(pb+18);h.check("camera",camera!=0);
		h.memory.writeLong(pb+6,camera);h.memory.writeLong(pb+10,fourcc("file"));h.memory.writeLong(pb+14,fourcc("imag"));
		h.eq("ICDNewObject file",0,h.call("ICDNewObject",pb,0));int file=h.readLong(pb+18);
		h.memory.writeLong(pb+6,list);h.call("ICAGetChildCount",pb,0);h.eq("one device",1,h.readLong(pb+10));
		h.memory.writeLong(pb+6,list);h.memory.writeLong(pb+10,0);h.eq("ICAGetNthChild",0,h.call("ICAGetNthChild",pb,0));h.eq("the camera",camera,h.readLong(pb+14));h.eq("its subtype",fourcc("cmra"),h.readLong(pb+22));
		h.memory.writeLong(pb+6,file);h.eq("ICAGetRootOfObject",0,h.call("ICAGetRootOfObject",pb,0));h.eq("root = device list",list,h.readLong(pb+10));
		h.memory.writeLong(pb+6,file);h.eq("ICAGetParentOfObject",0,h.call("ICAGetParentOfObject",pb,0));h.eq("parent = camera",camera,h.readLong(pb+10));h.eq("parent type",fourcc("icdv"),h.readLong(pb+14));
		h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,0xcafe);h.eq("ICASetObjectRefCon",0,h.call("ICASetObjectRefCon",pb,0));
		h.memory.writeLong(pb+10,0);h.eq("ICAGetObjectRefCon",0,h.call("ICAGetObjectRefCon",pb,0));h.eq("refCon",0xcafe,h.readLong(pb+10));
		// properties: a width (ui32) and a file name (TEXT)
		h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,fourcc("iwid"));h.memory.writeLong(pb+14,fourcc("ui32"));h.memory.writeLong(pb+18,4);h.memory.writeLong(pb+22,2);
		h.eq("ICDNewProperty",0,h.call("ICDNewProperty",pb,0));int width=h.readLong(pb+26);
		int data=h.alloc(16);h.memory.writeLong(data,640);
		h.memory.writeLong(pb+6,width);h.memory.writeLong(pb+10,0);h.memory.writeLong(pb+14,data);h.memory.writeLong(pb+18,4);h.memory.writeLong(pb+22,fourcc("ui32"));
		h.eq("ICASetPropertyData",0,h.call("ICASetPropertyData",pb,0));
		h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,fourcc("ifil"));h.memory.writeLong(pb+14,fourcc("TEXT"));h.memory.writeLong(pb+18,0);h.memory.writeLong(pb+22,2);
		h.eq("ICDNewProperty name",0,h.call("ICDNewProperty",pb,0));int name=h.readLong(pb+26);
		int text=h.cstr("PICT0001.JPG");h.memory.writeLong(pb+6,name);h.memory.writeLong(pb+10,0);h.memory.writeLong(pb+14,text);h.memory.writeLong(pb+18,13);h.memory.writeLong(pb+22,fourcc("TEXT"));
		h.eq("ICASetPropertyData name",0,h.call("ICASetPropertyData",pb,0));
		h.memory.writeLong(pb+6,file);h.call("ICAGetPropertyCount",pb,0);h.eq("two properties",2,h.readLong(pb+10));
		h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,fourcc("iwid"));h.eq("ICAGetPropertyByType",0,h.call("ICAGetPropertyByType",pb,0));h.eq("the width",width,h.readLong(pb+14));h.eq("its size",4,h.readLong(pb+26));
		h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,fourcc("idpi"));h.eq("no such property",-9908,h.call("ICAGetPropertyByType",pb,0));
		int got=h.alloc(16);h.memory.writeLong(pb+6,width);h.memory.writeLong(pb+10,0);h.memory.writeLong(pb+14,-1);h.memory.writeLong(pb+18,got);
		h.eq("ICAGetPropertyData",0,h.call("ICAGetPropertyData",pb,0));h.eq("actual size",4,h.readLong(pb+22));h.eq("data type",fourcc("ui32"),h.readLong(pb+26));h.eq("640",640,h.readLong(got));
		h.memory.writeLong(pb+6,width);h.eq("ICAGetParentOfProperty",0,h.call("ICAGetParentOfProperty",pb,0));h.eq("the file",file,h.readLong(pb+10));
		h.memory.writeLong(pb+6,width);h.memory.writeLong(pb+10,5);h.eq("ICASetPropertyRefCon",0,h.call("ICASetPropertyRefCon",pb,0));h.memory.writeLong(pb+10,0);h.call("ICAGetPropertyRefCon",pb,0);h.eq("property refCon",5,h.readLong(pb+10));
		// the property dictionary
		int dictPtr=h.alloc(4);h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,dictPtr);
		h.eq("ICACopyObjectPropertyDictionary",0,h.call("ICACopyObjectPropertyDictionary",pb,0));int dict=h.readLong(dictPtr);
		h.eq("two entries",2,h.call("CFDictionaryGetCount",dict));
		int v=h.call("CFDictionaryGetValue",dict,h.cfstr("ifil"));h.eq("name string","PICT0001.JPG",h.text(v));
		int num=h.call("CFDictionaryGetValue",dict,h.cfstr("iwid"));int out=h.alloc(4);h.call("CFNumberGetValue",num,3,out);h.eq("width number",640,h.readLong(out));
		h.call("CFRelease",dict);
		// no device library: messages and downloads cannot reach a device; a completion proc is called with the block
		int[] calls={0};int completion=h.rt.nativeVector("test completion",(r,c)->{calls[0]++;r.ret(0);});
		h.memory.writeLong(pb+6,camera);h.memory.writeLong(pb+10,fourcc("open"));h.memory.writeLong(pb+30,9);
		h.eq("ICAObjectSendMessage",-9901,h.call("ICAObjectSendMessage",pb,completion));h.eq("completion called",1,calls[0]);h.eq("result cleared",0,h.readLong(pb+30));
		int ref=h.alloc(80);h.memory.writeLong(ref,-1);h.memory.writeLong(pb+6,file);h.memory.writeLong(pb+10,ref);h.memory.writeLong(pb+30,ref);
		h.eq("ICADownloadFile",-9900,h.call("ICADownloadFile",pb,0));h.eq("FSRef cleared",0,h.readLong(ref));
		h.memory.writeLong(pb+6,list);h.memory.writeLong(pb+10,fourcc("edea"));h.memory.writeLong(pb+14,completion);h.eq("ICARegisterEventNotification",0,h.call("ICARegisterEventNotification",pb,0));
		h.memory.writeLong(pb+6,camera);h.eq("ICDDisposeObject",0,h.call("ICDDisposeObject",pb,0));
		h.memory.writeLong(pb+6,list);h.call("ICAGetChildCount",pb,0);h.eq("no devices again",0,h.readLong(pb+10));
		h.memory.writeLong(pb+6,width);h.eq("its properties went with it",-9906,h.call("ICAGetPropertyInfo",pb,0));
		h.memory.writeLong(pb+6,list);h.eq("the device list stays",-9905,h.call("ICDDisposeObject",pb,0));
	}

	static void internetConfigProfiles(PpcCarbonHarness h) throws Exception {
		int instPtr=h.alloc(4);h.call("ICStart",instPtr,fourcc("hzTS"));int inst=h.readLong(instPtr);
		int id=h.alloc(4),count=h.alloc(4),name=h.alloc(256);
		h.eq("ICCountProfiles",0,h.call("ICCountProfiles",inst,count));h.eq("one profile",1,h.readLong(count));
		h.eq("ICGetCurrentProfile",0,h.call("ICGetCurrentProfile",inst,id));h.eq("profile 1",1,h.readLong(id));
		h.eq("ICGetIndProfile",0,h.call("ICGetIndProfile",inst,1,id));h.eq("first is 1",1,h.readLong(id));
		h.eq("ICGetIndProfile past the end",-676,h.call("ICGetIndProfile",inst,2,id));h.eq("id cleared",0,h.readLong(id));
		h.eq("ICGetProfileName",0,h.call("ICGetProfileName",inst,1,name));h.eq("Default","Default",h.readP(name));
		// a preference in profile 1, a new profile without it
		int key=h.pstr("HZTestKey"),val=h.cstr("one");
		h.eq("ICSetPref",0,h.call("ICSetPref",inst,key,0,val,3));
		h.eq("ICAddProfile",0,h.call("ICAddProfile",inst,0,id));int second=h.readLong(id);h.check("a new id",second!=1&&second!=0);
		h.call("ICCountProfiles",inst,count);h.eq("two profiles",2,h.readLong(count));
		h.call("ICGetProfileName",inst,second,name);h.check("a unique name",!h.readP(name).equals("Default")&&!h.readP(name).isEmpty());
		h.eq("ICSetProfileName",0,h.call("ICSetProfileName",inst,second,h.pstr("Office")));h.call("ICGetProfileName",inst,second,name);h.eq("renamed","Office",h.readP(name));
		int buf=h.alloc(16),size=h.alloc(4),attr=h.alloc(4);
		h.eq("ICSetCurrentProfile",0,h.call("ICSetCurrentProfile",inst,second));
		h.memory.writeLong(size,16);h.eq("not in the new profile",-666,h.call("ICGetPref",inst,key,attr,buf,size));
		h.eq("ICSetPref in Office",0,h.call("ICSetPref",inst,key,0,h.cstr("two"),3));
		h.eq("ICSetCurrentProfile back",0,h.call("ICSetCurrentProfile",inst,1));
		h.memory.writeLong(size,16);h.eq("ICGetPref",0,h.call("ICGetPref",inst,key,attr,buf,size));h.eq("profile 1's value","one",new String(h.memory.readBytes(buf,3),"ISO-8859-1"));
		// a copy of profile 1
		h.eq("ICAddProfile copy",0,h.call("ICAddProfile",inst,1,id));int third=h.readLong(id);
		h.call("ICSetCurrentProfile",inst,third);h.memory.writeLong(size,16);h.eq("copied preference",0,h.call("ICGetPref",inst,key,attr,buf,size));h.eq("copied value","one",new String(h.memory.readBytes(buf,3),"ISO-8859-1"));
		h.eq("deleting the current profile",-50,h.call("ICDeleteProfile",inst,third));
		h.call("ICSetCurrentProfile",inst,second);h.memory.writeLong(size,16);h.call("ICGetPref",inst,key,attr,buf,size);h.eq("Office's value","two",new String(h.memory.readBytes(buf,3),"ISO-8859-1"));
		h.eq("ICDeleteProfile",0,h.call("ICDeleteProfile",inst,third));h.eq("ICDeleteProfile again",-676,h.call("ICDeleteProfile",inst,third));
		h.call("ICSetCurrentProfile",inst,1);h.eq("ICDeleteProfile Office",0,h.call("ICDeleteProfile",inst,second));
		h.eq("deleting the last profile",-50,h.call("ICDeleteProfile",inst,1));
		h.call("ICCountProfiles",inst,count);h.eq("one profile again",1,h.readLong(count));
		h.eq("unknown profile",-676,h.call("ICSetCurrentProfile",inst,99));
		h.call("ICDeletePref",inst,key);
	}

	static void filesAndFolders(PpcCarbonHarness h) throws Exception {
		// FSFindFolderExtended: the folder FindFolderExtended names, as an FSRef
		int vref=h.alloc(2),dir=h.alloc(4),ref=h.alloc(80),path=h.alloc(1024);
		h.eq("FindFolderExtended",0,h.call("FindFolderExtended",(short)-32768,fourcc("pref"),0,0,0,vref,dir));
		File want=h.rt.toolbox.files.fileFor((short)h.readWord(vref),h.readLong(dir),null);
		h.eq("FSFindFolderExtended",0,h.call("FSFindFolderExtended",(short)-32768,fourcc("pref"),0,0,0,ref));
		h.eq("FSRefMakePath",0,h.call("FSRefMakePath",ref,path,1024));h.eq("the Preferences folder",want.getCanonicalPath(),new File(h.readC(path)).getCanonicalPath());
		int ref2=h.alloc(80);h.memory.fill(ref2,80,0);int canary=h.alloc(8);h.memory.writeLong(canary,0x55555555);
		h.eq("FSFindFolder",0,h.call("FSFindFolder",(short)-32768,fourcc("pref"),0,ref2,canary));h.eq("same FSRef",h.readLong(ref+4),h.readLong(ref2+4));h.eq("nothing written past it",0x55555555,h.readLong(canary));
		h.memory.writeWord(vref,0);h.memory.writeLong(dir,0);
		h.eq("FindFolderInternalExtended",0,h.call("FindFolderInternalExtended",(short)-32768,fourcc("pref"),0,0,0,vref,dir));
		h.eq("same folder",want.getCanonicalPath(),h.rt.toolbox.files.fileFor((short)h.readWord(vref),h.readLong(dir),null).getCanonicalPath());
		h.eq("FSFindFolderExtended unknown type",-43,h.call("FSFindFolderExtended",(short)-32768,fourcc("zzzz"),0,0,0,ref));h.eq("FSRef cleared",0,h.readLong(ref));
		// a resource file in the data fork
		File folder=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");folder.mkdirs();
		File f=new File(folder,"Carbon16Data.rsrc");f.delete();
		int spec=h.alloc(80);h.rt.toolbox.files.fileManager.writeFSSpec(spec,f);
		h.eq("FSpCreateDataForkAsResourceFile",0,h.call("FSpCreateDataForkAsResourceFile",spec,fourcc("hzTS"),fourcc("rsrc"),0));
		byte[] b=Files.readAllBytes(f.toPath());h.check("an empty map in the data fork",b.length>=256+30);h.eq("data offset 256",256,((b[0]&255)<<24|(b[1]&255)<<16|(b[2]&255)<<8|(b[3]&255)));
		h.eq("creating it again",-48,h.call("FSpCreateDataForkAsResourceFile",spec,fourcc("hzTS"),fourcc("rsrc"),0));
		int refNum=h.alloc(2);
		h.eq("FSpOpenDataForkAsResourceFile",0,h.call("FSpOpenDataForkAsResourceFile",spec,3,refNum));int rn=(short)h.readWord(refNum);h.check("a refNum",rn>0);
		int data=h.call("NewHandle",4);h.memory.writeLong(h.readLong(data),0x12345678);
		h.call("AddResource",data,fourcc("TEST"),128,h.pstr("probe"));h.eq("AddResource",0,(short)h.call("ResError"));
		h.call("UpdateResFile",rn);h.eq("UpdateResFile",0,(short)h.call("ResError"));
		h.eq("FSPathMakeRef",0,h.call("FSPathMakeRef",h.cstr(f.getAbsolutePath()),ref,0));
		int inChain=h.alloc(2),open=h.alloc(2);
		h.eq("FSResourceFileAlreadyOpen",1,h.call("FSResourceFileAlreadyOpen",ref,inChain,open)&0xff);h.eq("in the chain",1,h.readByte(inChain));h.eq("its refNum",rn,(short)h.readWord(open));
		h.call("CloseResFile",rn);
		h.eq("closed",0,h.call("FSResourceFileAlreadyOpen",ref,inChain,open)&0xff);h.eq("refNum cleared",0,h.readWord(open));
		h.check("still no resource fork",ResourceFile68k.nativeForkLength(f)==0);
		h.eq("reopened",0,h.call("FSpOpenDataForkAsResourceFile",spec,1,refNum));rn=(short)h.readWord(refNum);
		int got=h.call("Get1Resource",fourcc("TEST"),128);h.check("the resource",got!=0);h.eq("its data",0x12345678,h.readLong(h.readLong(got)));
		h.call("CloseResFile",rn);
		File plain=new File(folder,"Carbon16Plain.txt");Files.write(plain.toPath(),"not a resource map at all, just text".getBytes("ISO-8859-1"));
		h.rt.toolbox.files.fileManager.writeFSSpec(spec,plain);h.eq("a data fork that is no map",-199,h.call("FSpOpenDataForkAsResourceFile",spec,1,refNum));h.eq("refNum -1",-1,(short)h.readWord(refNum));
		h.eq("InsertOverrideFile of a closed file",-193,h.call("InsertOverrideFile",rn));
		f.delete();plain.delete();
		// Handle lock bits
		int hd=h.call("NewHandle",8);
		h.eq("unlocked",0,h.call("GetLockedBitState",hd)&0xff);
		h.eq("SetLockedBitState",0,h.call("SetLockedBitState",hd,1));h.eq("locked",1,h.call("GetLockedBitState",hd)&0xff);h.check("HGetState lock bit",(h.call("HGetState",hd)&0x80)!=0);
		h.call("SetLockedBitState",hd,0);h.eq("unlocked again",0,h.call("GetLockedBitState",hd)&0xff);
		h.eq("not a Handle",-109,h.call("SetLockedBitState",0,1));
		int cb=h.tvector("CloseEventLog");
		h.eq("RequestVolumeNotification",0,h.call("RequestVolumeNotification",cb,0));h.eq("DeclineVolumeNotification",0,h.call("DeclineVolumeNotification",cb,0));
		h.eq("DeclineVolumeNotification again",-50,h.call("DeclineVolumeNotification",cb,0));
		h.eq("MakeExecutable",0,h.call("MakeExecutable",hd,8));
	}

	static void misc(PpcCarbonHarness h) throws Exception {
		int c=h.call("NewCollection");h.check("a collection",c!=0);
		h.eq("retain count 1",1,h.call("GetCollectionRetainCount",c));
		h.eq("RetainCollection",0,h.call("RetainCollection",c));h.eq("retain count 2",2,h.call("GetCollectionRetainCount",c));
		h.eq("ReleaseCollection",0,h.call("ReleaseCollection",c));h.eq("retain count 1 again",1,h.call("GetCollectionRetainCount",c));
		h.call("ReleaseCollection",c);h.eq("released collection",0,h.call("GetCollectionRetainCount",c));h.eq("retaining it",-50,h.call("RetainCollection",c));
		// thread scheduler and grow zone read back
		int tv=h.tvector("RecordAnimationTimeout");int upp=h.call("NewThreadSchedulerUPP",tv);
		h.eq("SetThreadScheduler",0,(short)h.call("SetThreadScheduler",upp));h.eq("GetThreadScheduler",upp,h.call("GetThreadScheduler"));
		h.call("SetThreadScheduler",0);h.eq("no scheduler",0,h.call("GetThreadScheduler"));
		h.call("SetGrowZone",tv);h.eq("GetGrowZone",tv,h.call("GetGrowZone"));h.call("SetGrowZone",0);h.eq("no grow zone",0,h.call("GetGrowZone"));
		// the scrap by name
		int scrap=h.alloc(4),current=h.alloc(4),flavorSize=h.alloc(4);
		h.eq("GetScrapByName clipboard",0,h.call("GetScrapByName",h.cfstr("com.apple.scrap.clipboard"),0,scrap));h.call("GetCurrentScrap",current);h.eq("the current scrap",h.readLong(current),h.readLong(scrap));
		h.call("ClearCurrentScrap");h.eq("PutScrapFlavor",0,h.call("PutScrapFlavor",h.readLong(scrap),fourcc("TEXT"),0,4,h.cstr("text")));
		h.eq("text on the scrap",0,h.call("GetScrapFlavorSize",h.readLong(scrap),fourcc("TEXT"),flavorSize));
		h.eq("GetScrapByName clear",0,h.call("GetScrapByName",h.cfstr("com.apple.scrap.clipboard"),1,scrap));
		h.eq("cleared",-102,h.call("GetScrapFlavorSize",h.readLong(scrap),fourcc("TEXT"),flavorSize));
		h.eq("the find scrap",-100,h.call("GetScrapByName",h.cfstr("com.apple.scrap.find"),0,scrap));h.eq("scrap ref cleared",0,h.readLong(scrap));
		int name=h.call("CSCopyMachineName");h.check("a machine name",name!=0&&!h.text(name).isEmpty());h.call("CFRelease",name);
		// Sound Manager info
		int info=h.alloc(32);
		h.eq("SoundManagerGetInfo srat",0,h.call("SoundManagerGetInfo",fourcc("srat"),info));h.eq("44.1 kHz",0xac440000,h.readLong(info));
		h.memory.writeLong(info,0x00800080);h.eq("SoundManagerSetInfo volu",0,h.call("SoundManagerSetInfo",fourcc("volu"),info));
		h.memory.writeLong(info,0);h.call("SoundManagerGetInfo",fourcc("volu"),info);h.eq("volume read back",0x00800080,h.readLong(info));
		h.eq("unknown selector",-231,h.call("SoundManagerGetInfo",fourcc("zzzz"),info));
		h.eq("GetApplicationScript",h.call("GetScriptManagerVariable",18),h.call("GetApplicationScript"));
		h.check("MinimumProcessorSpeed",(short)h.call("MinimumProcessorSpeed")>0);
		int str=h.alloc(256);h.memory.writeByte(str,5);h.check("GetComponentPublicIndString of no component",h.call("GetComponentPublicIndString",0,str,128,1)!=0);h.eq("string cleared",0,h.readByte(str));
		int it=h.alloc(4),obj=h.alloc(4);
		h.eq("DCMCreateDictionaryIteratorInternal",0,h.call("DCMCreateDictionaryIteratorInternal",it));h.eq("empty",-7126,h.call("DCMIterateObject",h.readLong(it),obj));h.eq("dispose",0,h.call("DCMDisposeObjectIterator",h.readLong(it)));
		h.eq("OpenEventLog",-4,h.call("OpenEventLog"));
	}

	static void soundConverter(PpcCarbonHarness h) throws Exception {
		int in=h.alloc(28),out=h.alloc(28),scPtr=h.alloc(4);
		// 8-bit offset-binary mono 22.05 kHz to 16-bit stereo 'twos' at the same rate
		h.memory.writeLong(in+4,fourcc("raw "));h.memory.writeWord(in+8,1);h.memory.writeWord(in+10,8);h.memory.writeLong(in+12,0x56220000);
		h.memory.writeLong(out+4,fourcc("twos"));h.memory.writeWord(out+8,2);h.memory.writeWord(out+10,16);h.memory.writeLong(out+12,0x56220000);
		h.eq("SoundConverterOpen",0,h.call("SoundConverterOpen",in,out,scPtr));int sc=h.readLong(scPtr);h.check("a converter",sc!=0);
		int frames=h.alloc(4),bytes=h.alloc(4),outBytes=h.alloc(4);
		h.eq("SoundConverterGetBufferSizes",0,h.call("SoundConverterGetBufferSizes",sc,100,frames,bytes,outBytes));h.eq("100 frames",100,h.readLong(frames));h.eq("100 bytes",100,h.readLong(bytes));h.check("output room",h.readLong(outBytes)>=400);
		h.eq("SoundConverterBeginConversion",0,h.call("SoundConverterBeginConversion",sc));
		int src=h.alloc(4),dst=h.alloc(64);h.memory.writeLong(src,0x80ff0040); // 0, +127, -128, -64
		h.eq("SoundConverterConvertBuffer",0,h.call("SoundConverterConvertBuffer",sc,src,4,dst,frames,bytes));
		h.eq("4 frames out",4,h.readLong(frames));h.eq("16 bytes out",16,h.readLong(bytes));
		h.eq("silence",0,h.readLong(dst));h.eq("+127 both channels",0x7f007f00,h.readLong(dst+4));h.eq("-128",0x80008000,h.readLong(dst+8));h.eq("-64",0xc000c000,h.readLong(dst+12));
		h.eq("SoundConverterEndConversion",0,h.call("SoundConverterEndConversion",sc,dst,frames,bytes));h.eq("nothing held back",0,h.readLong(frames));
		h.eq("SoundConverterGetInfo",-231,h.call("SoundConverterGetInfo",sc,fourcc("cmfa"),dst));
		h.eq("SoundConverterClose",0,h.call("SoundConverterClose",sc));h.eq("closed",0x80008001,h.call("SoundConverterClose",sc));
		// 16-bit mono 11.025 kHz doubled to 22.05 kHz, fed by a FillBuffer proc: one buffer of 8 frames, then no more
		h.memory.writeLong(in+4,fourcc("twos"));h.memory.writeWord(in+8,1);h.memory.writeWord(in+10,16);h.memory.writeLong(in+12,0x2b110000);
		h.memory.writeLong(out+4,fourcc("sowt"));h.memory.writeWord(out+8,1);h.memory.writeWord(out+10,16);h.memory.writeLong(out+12,0x56220000);
		h.eq("SoundConverterOpen resampler",0,h.call("SoundConverterOpen",in,out,scPtr));sc=h.readLong(scPtr);h.call("SoundConverterBeginConversion",sc);
		int samples=h.alloc(16);for(int i=0;i<8;i++)h.memory.writeWord(samples+2*i,i*1000);
		int desc=h.alloc(28);h.memory.writeLong(desc+4,fourcc("twos"));h.memory.writeWord(desc+8,1);h.memory.writeWord(desc+10,16);h.memory.writeLong(desc+12,0x2b110000);h.memory.writeLong(desc+16,8);h.memory.writeLong(desc+20,samples);
		int[] fills={0};
		int proc=h.rt.nativeVector("test fill",(r,cpu)->{int dataPtr=r.arg(0);fills[0]++;if(fills[0]>1){r.ret(0);return;}r.memory.writeLong(dataPtr,desc);r.ret(1);});
		int fillUpp=h.call("NewSoundConverterFillBufferDataUPP",proc);h.check("a routine descriptor",h.rt.isRoutineDescriptor(fillUpp));
		int buffer=h.alloc(256),written=h.alloc(4),framesWritten=h.alloc(4),flags=h.alloc(4);
		h.eq("SoundConverterFillBuffer",0,h.call("SoundConverterFillBuffer",sc,fillUpp,0,buffer,256,written,framesWritten,flags));
		h.eq("asked twice",2,fills[0]);int n=h.readLong(framesWritten);h.check("about twice the frames ("+n+")",n>=14&&n<=16);h.eq("bytes",n*2,h.readLong(written));
		h.eq("did not fill the buffer",1,h.readLong(flags)&1);
		h.eq("first sample little-endian",0,h.readWord(buffer));int second=(short)((h.readByte(buffer+3)<<8)|h.readByte(buffer+2));h.eq("interpolated half way",500,second);
		int third=(short)((h.readByte(buffer+5)<<8)|h.readByte(buffer+4));h.eq("then the next input sample",1000,third);
		h.call("DisposeSoundConverterFillBufferDataUPP",fillUpp);h.call("SoundConverterClose",sc);
		h.memory.writeLong(out+4,fourcc("ima4"));h.eq("no encoders",-206,h.call("SoundConverterOpen",in,out,scPtr));h.eq("sc cleared",0,h.readLong(scPtr));
		h.eq("FillBuffer on no converter",0x80008001,h.call("SoundConverterFillBuffer",0x1000,fillUpp,0,buffer,256,written,framesWritten,flags));
	}

	static void upps(PpcCarbonHarness h) throws Exception {
		int[] seen=new int[4];
		int proc=h.rt.nativeVector("test iterator",(r,c)->{seen[0]=r.arg(0);seen[1]=r.arg(1);seen[2]=r.arg(2);seen[3]++;r.ret(0);});
		for(String type:new String[]{"DMDisplayListIterator","DMProfileListIterator"}){
			int upp=h.call("New"+type+"UPP",proc);h.check(type+" routine descriptor",h.rt.isRoutineDescriptor(upp));
			h.call("Invoke"+type+"UPP",11,22,33,upp);h.eq(type+" userData",11,seen[0]);h.eq(type+" index",22,seen[1]);h.eq(type+" entry",33,seen[2]);
			h.call("Dispose"+type+"UPP",upp);
		}
		int handler=h.rt.nativeVector("test exception handler",(r,c)->{r.ret(r.arg(0)+1);});
		h.eq("NewExceptionHandlerUPP is the TVector",handler,h.call("NewExceptionHandlerUPP",handler));
		h.eq("InvokeExceptionHandlerUPP",42,h.call("InvokeExceptionHandlerUPP",41,handler));
		h.call("DisposeExceptionHandlerUPP",handler);
		int[] phase={0};double[] pct={0};
		int fbc=h.rt.nativeVector("test FBC callback",(r,c)->{phase[0]=r.arg(0);pct[0]=r.farg(0);r.ret(1);});
		h.eq("NewFBCCallbackUPP",fbc,h.call("NewFBCCallbackUPP",fbc));
		h.eq("InvokeFBCCallbackUPP",1,h.call("InvokeFBCCallbackUPP",new int[]{3,0,0,fbc},new double[]{0.5})&0xff);h.eq("phase",3,phase[0]);h.eq("percent in f1",0.5,pct[0]);
		int srTap=h.call("NewSRTapUPP",proc);h.check("SRTap descriptor",h.rt.isRoutineDescriptor(srTap));h.call("DisposeSRTapUPP",srTap);
		h.eq("NewFBCIndexFilterUPP",fbc,h.call("NewFBCIndexFilterUPP",fbc));h.eq("NewFBCTaskCompletionUPP",fbc,h.call("NewFBCTaskCompletionUPP",fbc));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("util16ColorSync",PpcCarbon16UtilTest::colorSync);
		PpcCarbonHarness.run("util16ImageCapture",PpcCarbon16UtilTest::imageCapture);
		PpcCarbonHarness.run("util16ICProfiles",PpcCarbon16UtilTest::internetConfigProfiles);
		PpcCarbonHarness.run("util16Files",PpcCarbon16UtilTest::filesAndFolders);
		PpcCarbonHarness.run("util16Misc",PpcCarbon16UtilTest::misc);
		PpcCarbonHarness.run("util16SoundConverter",PpcCarbon16UtilTest::soundConverter);
		PpcCarbonHarness.run("util16Upps",PpcCarbon16UtilTest::upps);
		System.exit(0);
	}
}
