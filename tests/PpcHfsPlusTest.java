import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * The HFS Plus File Manager API (FSRef calls) from a Carbon program: every call goes through CarbonLib as PowerPC code makes
 * it, so the bridged ones run the 68K Toolbox's _HighLevelFSDispatch / HFSDispatch / $A2A8 implementations. The calls
 * PpcCarbon answers natively (FSpMakeFSRef, FSMakeFSRefUnicode, FSCompareFSRefs, FSGetCatalogInfo) are also run through the
 * 68K interface ({@code rt.toolbox}). The files live in a temporary folder on the startup disk (HyperZebra HD), removed afterwards.
 */
public final class PpcHfsPlusTest {
	static final int CAT_NODE_FLAGS=0x2,CAT_PARENT=0x8,CAT_NODE_ID=0x10,CAT_CONTENT_MOD=0x40,CAT_FINDER=0x800,CAT_DATA_SIZES=0x4000,CAT_RSRC_SIZES=0x8000,CAT_VALENCE=0x2000;
	static final int FNF=-43,EOF=-39,RF_NUM=-51,F_BSY=-47,DUP_FN=-48,NSV=-35,NO_MORE_ITEMS=-1417,ITERATOR_NOT_FOUND=-1423,REFS_DIFFERENT=-1420,FORK_EXISTS=-1421,FORK_NOT_FOUND=-1409;

	/** A UniChar copy of {@code s} in guest memory. */
	static int uni(PpcCarbonHarness h,String s) throws Exception {int p=h.alloc(2*s.length()+2);for(int i=0;i<s.length();i++)h.memory.writeWord(p+2*i,s.charAt(i));return p;}
	/** An HFSUniStr255's text. */
	static String uniStr(PpcCarbonHarness h,int p) throws Exception {int n=h.readWord(p);StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++)sb.append((char)h.readWord(p+2+2*i));return sb.toString();}
	static long read64(PpcCarbonHarness h,int p) throws Exception {return ((long)h.readLong(p)<<32)|(h.readLong(p+4)&0xffffffffL);}
	static int fourcc(String s){return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static int bytes(PpcCarbonHarness h,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);int p=h.alloc(b.length+1);h.memory.load(p,b);return p;}
	static String read(PpcCarbonHarness h,int p,int n) throws Exception {return new String(h.memory.readBytes(p,n),StandardCharsets.ISO_8859_1);}
	/** FSCreateFileUnicode(parent, name) with no catalog info; the new FSRef. */
	static int create(PpcCarbonHarness h,int parent,String name) throws Exception {int ref=h.alloc(80);h.eq("FSCreateFileUnicode "+name,0,(short)h.call("FSCreateFileUnicode",parent,name.length(),uni(h,name),0,0,ref,0));return ref;}
	/** Writes {@code text} to the data fork of {@code ref} (FSOpenFork, FSWriteFork, FSCloseFork). */
	static void fill(PpcCarbonHarness h,int ref,String text) throws Exception {
		int refNum=h.alloc(2),actual=h.alloc(4);h.eq("open "+text,0,(short)h.call("FSOpenFork",ref,0,0,3,refNum));int r=(short)h.readWord(refNum);
		h.eq("write "+text,0,(short)h.call("FSWriteFork",r,1,0,0,text.length(),bytes(h,text),actual));h.eq("close "+text,0,(short)h.call("FSCloseFork",r));
	}

	/** A program cannot delete its own running file (its resource fork is open): fBsyErr, and the file stays - an installer's
	 *  quit-time cleanup once deleted its own archive on the host. */
	static void ownFileIsBusy(PpcCarbonHarness h) throws Exception {
		File self=h.rt.app.file;int spec=h.alloc(80);h.rt.libraries.makeFSSpec(self,spec);
		h.eq("FSpDelete of the running program",-47,(short)h.call("FSpDelete",spec));
		int ref=h.alloc(80);h.eq("FSpMakeFSRef",0,(short)h.call("FSpMakeFSRef",spec,ref));
		h.eq("FSDeleteObject of the running program",-47,(short)h.call("FSDeleteObject",ref));
		h.check("the program's file is still there",self.exists());
	}

	/**
	 * A resource file opened again read-only (fsRdPerm) gets a path and refNum of its own, so closing it leaves the first open -
	 * Acrobat Reader 5 checks each plug-in's signature that way and then looks for the plug-in's language file next to it. Any
	 * other permission hands back the open file. Indexed PBGetFCBInfo lists the resource forks the Resource Manager opened
	 * (and only those on the volume asked for).
	 */
	static void resourceForkPaths(PpcCarbonHarness h,File dir) throws Exception {
		File file=new File(dir,"Plug");ResourceFile68k rf=new ResourceFile68k(file);rf.add(new ResourceFile68k.Resource(fourcc("TEST"),128,null,0,new byte[]{1,2,3}));rf.write();
		int spec=h.alloc(80);h.rt.libraries.makeFSSpec(file,spec);int vRef=(short)h.readWord(spec),parent=h.readLong(spec+2);
		int first=(short)h.call("FSpOpenResFile",spec,1);h.check("first path "+first,first>0);
		int second=(short)h.call("FSpOpenResFile",spec,1);h.check("a second read-only path "+second,second>0&&second!=first);
		h.call("UseResFile",second);h.check("the second path's map",h.call("Get1Resource",fourcc("TEST"),128)!=0);
		int third=(short)h.call("HOpenResFile",vRef,parent,h.pstr("Plug"),1);h.check("HOpenResFile read-only: a third path",third>0&&third!=first&&third!=second);
		h.call("CloseResFile",third);h.call("CloseResFile",second);
		h.call("UseResFile",first);h.eq("first path still open",0,(short)h.call("ResError"));
		h.check("first path's resources",h.call("Get1Resource",fourcc("TEST"),128)!=0);
		h.eq("fsCurPerm hands back the open file",first,(short)h.call("FSpOpenResFile",spec,0));
		// the FCB table, by index
		int pb=h.alloc(80),name=h.alloc(64);boolean listed=false;
		for(int index=1;index<200;index++){
			h.memory.fill(pb,80,0);h.memory.writeLong(pb+18,name);h.memory.writeWord(pb+28,index);
			if((short)h.call("PBGetFCBInfoSync",pb)!=0)break;
			if((short)h.readWord(pb+24)==first){listed=true;h.eq("FCB name","Plug",h.readP(name));h.check("resource fork flag",(h.readWord(pb+36)&0x200)!=0);h.eq("FCB parent",parent,h.readLong(pb+58));}
		}
		h.check("the resource file is in the FCB table",listed);
		h.memory.fill(pb,80,0);h.memory.writeWord(pb+22,vRef);h.memory.writeWord(pb+28,1);h.eq("index 1 on the file's volume",0,(short)h.call("PBGetFCBInfoSync",pb));
		h.memory.fill(pb,80,0);h.memory.writeWord(pb+22,-99);h.memory.writeWord(pb+28,1);h.eq("no such volume",RF_NUM,(short)h.call("PBGetFCBInfoSync",pb));
		h.call("CloseResFile",first);
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("HfsPlus",h->{
			File dir=new File(FileSystem68k.bootVolumeDirectory(),"HFSPlusTest-"+System.nanoTime());
			if(!dir.mkdirs())throw new AssertionError("cannot make "+dir);
			try{body(h,dir.getCanonicalFile());resourceForkPaths(h,dir.getCanonicalFile());}finally{deleteTree(dir);}
			ownFileIsBusy(h);
		});
		System.exit(0);
	}

	static void body(PpcCarbonHarness h,File dir) throws Exception {
		PpcRuntime rt=h.rt;
		// ---- the folder's FSRef (FSPathMakeRef, PpcCarbon) and a new file with Finder info
		int folder=h.alloc(80);byte[] path=dir.getPath().getBytes(StandardCharsets.UTF_8);int cpath=h.alloc(path.length+1);h.memory.load(cpath,path);
		h.eq("FSPathMakeRef",0,h.call("FSPathMakeRef",cpath,folder,0));
		String name="Data é.dat";int catInfo=h.alloc(144);h.memory.writeLong(catInfo+72,fourcc("TEST"));h.memory.writeLong(catInfo+76,fourcc("HZts"));
		int file=h.alloc(80),spec=h.alloc(70);
		h.eq("FSCreateFileUnicode",0,(short)h.call("FSCreateFileUnicode",folder,name.length(),uni(h,name),CAT_FINDER,catInfo,file,spec));
		File host=new File(dir,name);h.check("created on the host",host.isFile());
		h.eq("FSCreateFileUnicode again",DUP_FN,(short)h.call("FSCreateFileUnicode",folder,name.length(),uni(h,name),0,0,0,0));
		h.eq("new file's type",fourcc("TEST"),FinderInfo68k.type(host));

		// ---- the data fork
		int nameBuf=h.alloc(512),refNum=h.alloc(2),actual=h.alloc(4),pos=h.alloc(8),buf=h.alloc(64);
		h.eq("FSGetDataForkName",0,(short)h.call("FSGetDataForkName",nameBuf));h.eq("data fork name","",uniStr(h,nameBuf));
		h.eq("FSOpenFork data",0,(short)h.call("FSOpenFork",file,0,0,3,refNum));int data=(short)h.readWord(refNum);h.check("refNum",data>0);
		h.eq("FSWriteFork",0,(short)h.call("FSWriteFork",data,1,0,0,10,bytes(h,"0123456789"),actual));h.eq("written",10,h.readLong(actual));
		h.eq("FSGetForkSize",0,(short)h.call("FSGetForkSize",data,pos));h.eq("fork size",10,read64(h,pos));
		h.eq("FSGetForkPosition",0,(short)h.call("FSGetForkPosition",data,pos));h.eq("fork position",10,read64(h,pos));
		h.eq("FSSetForkPosition",0,(short)h.call("FSSetForkPosition",data,1,0,2));
		h.eq("FSReadFork at mark",0,(short)h.call("FSReadFork",data,0,0,0,4,buf,actual));h.eq("read",4,h.readLong(actual));h.eq("bytes","2345",read(h,buf,4));
		h.eq("FSReadFork past the end",EOF,(short)h.call("FSReadFork",data,1,0,8,10,buf,actual));h.eq("read at end",2,h.readLong(actual));h.eq("end bytes","89",read(h,buf,2));
		h.eq("FSSetForkPosition past the end",EOF,(short)h.call("FSSetForkPosition",data,1,0,20));
		h.eq("FSReadFork newline mode",-1412,(short)h.call("FSReadFork",data,0x0d81,0,0,4,buf,actual));
		// the classic calls take the same refNum
		int eof=h.alloc(4),count=h.alloc(4);
		h.eq("GetEOF",0,(short)h.call("GetEOF",data,eof));h.eq("classic EOF",10,h.readLong(eof));
		h.eq("SetFPos",0,(short)h.call("SetFPos",data,1,5));h.memory.writeLong(count,3);h.eq("FSRead",0,(short)h.call("FSRead",data,count,buf));h.eq("FSRead bytes","567",read(h,buf,3));
		// PBReadForkSync ($A2A8)
		int fpb=h.alloc(96);h.memory.writeWord(fpb+24,data);h.memory.writeLong(fpb+32,buf);h.memory.writeLong(fpb+36,2);h.memory.writeWord(fpb+44,1);h.memory.writeLong(fpb+46,0);h.memory.writeLong(fpb+50,7);
		h.eq("PBReadForkSync",0,(short)h.call("PBReadForkSync",fpb));h.eq("PBReadFork actual",2,h.readLong(fpb+40));h.eq("PBReadFork bytes","78",read(h,buf,2));
		h.eq("FSSetForkSize",0,(short)h.call("FSSetForkSize",data,1,0,6));h.eq("host length after FSSetForkSize",6,(int)host.length());
		int alloc=h.alloc(8);h.memory.writeLong(alloc+4,4096);h.eq("FSAllocateFork",0,(short)h.call("FSAllocateFork",data,0,1,0,0,0,4096,alloc));h.eq("allocated",4096,read64(h,alloc));
		// FSGetForkCBInfo: this fork by refNum, and by iteration
		int forkInfo=h.alloc(48),cbRef=h.alloc(80),iter=h.alloc(2),actualRef=h.alloc(2);
		h.eq("FSGetForkCBInfo",0,(short)h.call("FSGetForkCBInfo",data,0,0,actualRef,forkInfo,cbRef,nameBuf));h.eq("CB logical EOF",6,read64(h,forkInfo+24));
		h.eq("CB ref",0,(short)rt.toolbox("FSCompareFSRefs",cbRef,file));
		boolean found=false;for(int i=0;i<64;i++){int e=(short)h.call("FSGetForkCBInfo",0,0,iter,actualRef,0,0,0);if(e!=0)break;if((short)h.readWord(actualRef)==data)found=true;}
		h.check("FSGetForkCBInfo iteration finds the fork",found);
		h.eq("FSFlushFork",0,(short)h.call("FSFlushFork",data));
		h.eq("FSCloseFork",0,(short)h.call("FSCloseFork",data));
		h.eq("FSCloseFork again",-38,(short)h.call("FSCloseFork",data));
		h.eq("host data",new String("012345"),new String(Files.readAllBytes(host.toPath()),StandardCharsets.ISO_8859_1));

		// ---- the resource fork
		h.eq("FSGetResourceForkName",0,(short)h.call("FSGetResourceForkName",nameBuf));h.eq("resource fork name","RESOURCE_FORK",uniStr(h,nameBuf));
		h.eq("FSOpenFork resource",0,(short)h.call("FSOpenFork",file,13,nameBuf+2,3,refNum));int rsrc=(short)h.readWord(refNum);
		h.eq("FSWriteFork resource",0,(short)h.call("FSWriteFork",rsrc,1,0,0,5,bytes(h,"abcde"),actual));
		h.eq("FSCloseFork resource",0,(short)h.call("FSCloseFork",rsrc));
		byte[] fork=ResourceFile68k.readForkBytes(host,null);h.eq("host resource fork","abcde",fork==null?null:new String(fork,StandardCharsets.ISO_8859_1));
		h.eq("FSOpenFork named fork",FORK_NOT_FOUND,(short)h.call("FSOpenFork",file,4,uni(h,"Blah"),1,refNum));
		h.eq("FSCreateFork resource",FORK_EXISTS,(short)h.call("FSCreateFork",file,13,nameBuf+2));
		// FSDeleteFork empties a fork; FSIterateForks: data, then resource (when not empty), then no more
		int forkIt=h.alloc(16),forkSize=h.alloc(8);List<String> forks=new ArrayList<String>();
		for(int i=0;i<4;i++){int e=(short)h.call("FSIterateForks",file,forkIt,nameBuf,forkSize,0);if(e==NO_MORE_ITEMS)break;h.eq("FSIterateForks",0,e);forks.add(uniStr(h,nameBuf)+"="+read64(h,forkSize));}
		h.eq("forks","[=6, RESOURCE_FORK=5]",forks.toString());
		int other=create(h,folder,"Forked");h.eq("FSOpenFork other resource",0,(short)h.call("FSOpenFork",other,13,nameBuf+2,3,refNum));rsrc=(short)h.readWord(refNum);
		h.eq("write other resource",0,(short)h.call("FSWriteFork",rsrc,1,0,0,3,bytes(h,"xyz"),actual));h.eq("close other resource",0,(short)h.call("FSCloseFork",rsrc));
		h.eq("FSDeleteFork resource",0,(short)h.call("FSDeleteFork",other,13,nameBuf+2));fork=ResourceFile68k.readForkBytes(new File(dir,"Forked"),null);h.check("resource fork emptied",fork==null||fork.length==0);
		h.eq("FSDeleteObject Forked",0,(short)h.call("FSDeleteObject",other));

		// ---- catalog information (the 68K FSGetCatalogInfo; PpcCarbon answers the PowerPC import itself)
		int info=h.alloc(144),outName=h.alloc(512),outSpec=h.alloc(70),parent=h.alloc(80),folderInfo=h.alloc(144);
		h.eq("FSGetCatalogInfo",0,(short)rt.toolbox("FSGetCatalogInfo",file,CAT_NODE_FLAGS|CAT_PARENT|CAT_NODE_ID|CAT_FINDER|CAT_DATA_SIZES|CAT_RSRC_SIZES,info,outName,outSpec,parent));
		h.eq("nodeFlags",0,h.readWord(info)&0x10);h.eq("data size",6,read64(h,info+104));h.eq("rsrc size",5,read64(h,info+120));h.eq("type",fourcc("TEST"),h.readLong(info+72));
		h.eq("name",name,uniStr(h,outName));h.eq("parentRef",0,(short)rt.toolbox("FSCompareFSRefs",parent,folder));
		h.eq("FSGetCatalogInfo folder",0,(short)rt.toolbox("FSGetCatalogInfo",folder,CAT_NODE_FLAGS|CAT_NODE_ID|CAT_VALENCE,folderInfo,0,0,0));
		h.eq("folder flag",0x10,h.readWord(folderInfo)&0x10);h.eq("parent ID",h.readLong(folderInfo+8),h.readLong(info+4));h.eq("valence",1,h.readLong(folderInfo+136));
		// PBGetCatalogInfoSync (HFSDispatch $76) says the same
		int rpb=h.alloc(72),pbInfo=h.alloc(144);h.memory.writeLong(rpb+28,file);h.memory.writeLong(rpb+32,CAT_DATA_SIZES);h.memory.writeLong(rpb+36,pbInfo);
		h.eq("PBGetCatalogInfoSync",0,(short)h.call("PBGetCatalogInfoSync",rpb));h.eq("PB data size",6,read64(h,pbInfo+104));
		// FSSetCatalogInfo: Finder info and the modification date go to the host
		h.memory.writeLong(info+72,fourcc("BINA"));h.memory.writeLong(info+76,fourcc("HZts"));
		long utc=946684800L+2082844800L;h.memory.writeWord(info+24,0);h.memory.writeLong(info+26,(int)utc);h.memory.writeWord(info+30,0); // 2000-01-01 00:00 UTC
		h.eq("FSSetCatalogInfo",0,(short)h.call("FSSetCatalogInfo",file,CAT_FINDER|CAT_CONTENT_MOD,info));
		h.eq("host type after FSSetCatalogInfo",fourcc("BINA"),FinderInfo68k.type(host));h.eq("host date",946684800000L,host.lastModified());
		h.eq("FSGetCatalogInfo type",0,(short)rt.toolbox("FSGetCatalogInfo",file,CAT_FINDER|CAT_CONTENT_MOD,info,0,0,0));h.eq("type now",fourcc("BINA"),h.readLong(info+72));h.eq("content mod date",(int)utc,h.readLong(info+26));
		// FSpMakeFSRef / PBMakeFSRef / FSMakeFSRefUnicode lead back to the same object
		int again=h.alloc(80);h.eq("FSpMakeFSRef",0,(short)rt.toolbox("FSpMakeFSRef",outSpec,again));h.eq("same ref",0,(short)rt.toolbox("FSCompareFSRefs",again,file));
		h.eq("FSMakeFSRefUnicode",0,(short)rt.toolbox("FSMakeFSRefUnicode",folder,name.length(),uni(h,name),0,again));h.eq("same ref (Unicode)",0,(short)rt.toolbox("FSCompareFSRefs",again,file));
		h.eq("FSMakeFSRefUnicode missing",FNF,(short)rt.toolbox("FSMakeFSRefUnicode",folder,4,uni(h,"none"),0,again));
		h.eq("FSCompareFSRefs different",REFS_DIFFERENT,(short)rt.toolbox("FSCompareFSRefs",folder,file));
		int mpb=h.alloc(72);h.memory.writeWord(mpb+22,h.readWord(outSpec));h.memory.writeLong(mpb+48,h.readLong(outSpec+2));h.memory.writeLong(mpb+18,outSpec+6);h.memory.writeLong(mpb+60,again);
		h.eq("PBMakeFSRefSync",0,(short)h.call("PBMakeFSRefSync",mpb));h.eq("same ref (PB)",0,(short)rt.toolbox("FSCompareFSRefs",again,file));

		// ---- rename, folders, iteration, move, exchange, delete
		String renamedName="Renamed ü/1.bin";int renamed=h.alloc(80);
		h.eq("FSRenameUnicode",0,(short)h.call("FSRenameUnicode",file,renamedName.length(),uni(h,renamedName),0,renamed));
		h.check("renamed on the host",!host.exists()&&new File(dir,"Renamed ü:1.bin").isFile());
		h.eq("old FSRef follows the rename",0,(short)rt.toolbox("FSCompareFSRefs",file,renamed));
		int sub=h.alloc(80),subId=h.alloc(4);
		h.eq("FSCreateDirectoryUnicode",0,(short)h.call("FSCreateDirectoryUnicode",folder,3,uni(h,"Sub"),0,0,sub,0,subId));h.check("folder made",new File(dir,"Sub").isDirectory());h.check("dirID",h.readLong(subId)>2);
		int second=create(h,folder,"Second");
		int it=h.alloc(4),count2=h.alloc(4),changed=h.alloc(1),names=h.alloc(512*2),infos=h.alloc(144*2);List<String> listed=new ArrayList<String>();int calls=0;
		h.eq("FSOpenIterator",0,(short)h.call("FSOpenIterator",folder,0,it));
		for(;;){int e=(short)h.call("FSGetCatalogInfoBulk",h.readLong(it),2,count2,changed,CAT_NODE_FLAGS,infos,0,0,names);calls++;
			for(int i=0;i<h.readLong(count2);i++)listed.add(uniStr(h,names+512*i)+((h.readWord(infos+144*i)&0x10)!=0?"/":""));
			if(e==NO_MORE_ITEMS)break;h.eq("FSGetCatalogInfoBulk",0,e);if(calls>10)throw new AssertionError("iteration does not end");}
		h.eq("listing","[Renamed ü/1.bin, Second, Sub/]",listed.toString());
		h.eq("FSCloseIterator",0,(short)h.call("FSCloseIterator",h.readLong(it)));h.eq("FSCloseIterator again",ITERATOR_NOT_FOUND,(short)h.call("FSCloseIterator",h.readLong(it)));
		// PBOpenIteratorSync + PBGetCatalogInfoBulkSync + FSCatalogSearch over the subtree
		int bpb=h.alloc(64);h.memory.writeLong(bpb+28,folder);h.memory.writeLong(bpb+20,1);h.eq("PBOpenIteratorSync subtree",0,(short)h.call("PBOpenIteratorSync",bpb));
		int search=h.alloc(24);h.memory.writeLong(search+4,1);h.memory.writeLong(search+8,3);h.memory.writeLong(search+12,uni(h,"sec"));int refs=h.alloc(80*4);
		h.eq("FSCatalogSearch",0,(short)h.call("FSCatalogSearch",h.readLong(bpb+24),search,4,count2,0,0,0,refs,0,0));h.eq("found",1,h.readLong(count2));h.eq("found Second",0,(short)rt.toolbox("FSCompareFSRefs",refs,second));
		h.eq("FSCatalogSearch end",NO_MORE_ITEMS,(short)h.call("FSCatalogSearch",h.readLong(bpb+24),search,4,count2,0,0,0,refs,0,0));
		h.eq("PBCloseIteratorSync",0,(short)h.call("PBCloseIteratorSync",bpb));
		// FSMoveObject into Sub
		int moved=h.alloc(80);h.eq("FSMoveObject",0,(short)h.call("FSMoveObject",renamed,sub,moved));h.check("moved on the host",new File(new File(dir,"Sub"),"Renamed ü:1.bin").isFile());
		h.eq("FSGetCatalogInfo moved",0,(short)rt.toolbox("FSGetCatalogInfo",moved,CAT_PARENT,info,0,0,0));h.eq("new parent",h.readLong(subId),h.readLong(info+4));
		// FSExchangeObjects: the contents trade places
		int a=create(h,folder,"A"),b=create(h,folder,"B");fill(h,a,"alpha");fill(h,b,"beta");
		h.eq("FSExchangeObjects",0,(short)h.call("FSExchangeObjects",a,b));
		h.eq("A holds",new String("beta"),new String(Files.readAllBytes(new File(dir,"A").toPath()),StandardCharsets.ISO_8859_1));
		h.eq("B holds",new String("alpha"),new String(Files.readAllBytes(new File(dir,"B").toPath()),StandardCharsets.ISO_8859_1));
		// FSDeleteObject: a file, an empty folder; a folder with files is busy
		h.eq("FSDeleteObject folder with files",F_BSY,(short)h.call("FSDeleteObject",sub));
		h.eq("FSDeleteObject file",0,(short)h.call("FSDeleteObject",moved));h.check("deleted",!new File(new File(dir,"Sub"),"Renamed ü:1.bin").exists());
		h.eq("FSDeleteObject folder",0,(short)h.call("FSDeleteObject",sub));h.check("folder deleted",!new File(dir,"Sub").exists());
		h.eq("FSDeleteObject gone",FNF,(short)h.call("FSDeleteObject",sub));

		// ---- volumes
		int vol=h.alloc(2),vinfo=h.alloc(126),vname=h.alloc(512),root=h.alloc(80);
		h.eq("FSGetVolumeInfo 1",0,(short)h.call("FSGetVolumeInfo",0,1,vol,0x40|0x80|0x4000|0x8000,vinfo,vname,root));
		h.eq("volume",-1,(short)h.readWord(vol));h.eq("signature",0x482b,h.readWord(vinfo+120));h.check("total bytes",read64(h,vinfo+40)>0);h.eq("block size",4096,h.readLong(vinfo+56));
		h.eq("volume name",FileSystem68k.BOOT_VOLUME_NAME,uniStr(h,vname));
		h.eq("root folder",FileSystem68k.bootVolumeDirectory().getCanonicalFile(),rt.toolbox.files.fsRefFile(root));
		int rootSpec=h.alloc(70);h.memory.writeWord(rootSpec,-1);h.memory.writeLong(rootSpec+2,1);byte[] vn=FileSystem68k.BOOT_VOLUME_NAME.getBytes(StandardCharsets.ISO_8859_1);h.memory.writeByte(rootSpec+6,vn.length);h.memory.load(rootSpec+7,vn);
		int rootAgain=h.alloc(80);h.eq("FSpMakeFSRef of a volume",0,(short)rt.toolbox("FSpMakeFSRef",rootSpec,rootAgain));h.eq("volume root ref",0,(short)rt.toolbox("FSCompareFSRefs",rootAgain,root));
		h.eq("FSGetVolumeInfo by vRefNum",0,(short)h.call("FSGetVolumeInfo",-1,0,vol,0,0,0,0));
		h.eq("FSGetVolumeInfo past the last",NSV,(short)h.call("FSGetVolumeInfo",0,999,vol,0,0,0,0));
		int vpb=h.alloc(44);h.memory.writeLong(vpb+24,1);h.memory.writeLong(vpb+28,0x40);h.memory.writeLong(vpb+32,vinfo);
		h.eq("PBGetVolumeInfoSync",0,(short)h.call("PBGetVolumeInfoSync",vpb));h.eq("PB volume",-1,(short)h.readWord(vpb+22));

		// ---- Apple Event coercions between 'fss ', 'fsrf' and 'alis'
		int secondSpec=h.alloc(70);h.eq("FSGetCatalogInfo spec",0,(short)rt.toolbox("FSGetCatalogInfo",second,0,0,0,secondSpec,0));
		int desc=h.alloc(8),coerced=h.alloc(8),back=h.alloc(8),refOut=h.alloc(80),specOut=h.alloc(70);
		h.eq("AECreateDesc fss",0,(short)h.call("AECreateDesc",fourcc("fss "),secondSpec,70,desc));
		h.eq("AECoerceDesc fss->fsrf",0,(short)h.call("AECoerceDesc",desc,fourcc("fsrf"),coerced));h.eq("coerced type",fourcc("fsrf"),h.readLong(coerced));
		h.eq("AEGetDescData",0,(short)h.call("AEGetDescData",coerced,refOut,80));h.eq("coerced FSRef",0,(short)rt.toolbox("FSCompareFSRefs",refOut,second));
		h.eq("AECoerceDesc fsrf->fss",0,(short)h.call("AECoerceDesc",coerced,fourcc("fss "),back));h.eq("AEGetDescData fss",0,(short)h.call("AEGetDescData",back,specOut,70));
		h.eq("round-trip FSSpec",read(h,secondSpec,70),read(h,specOut,70));
		int alias=h.alloc(8),aliasRef=h.alloc(8);
		h.eq("AECoerceDesc fss->alis",0,(short)h.call("AECoerceDesc",desc,fourcc("alis"),alias));
		h.eq("AECoerceDesc alis->fsrf",0,(short)h.call("AECoerceDesc",alias,fourcc("fsrf"),aliasRef));h.eq("AEGetDescData alias ref",0,(short)h.call("AEGetDescData",aliasRef,refOut,80));
		h.eq("alias FSRef",0,(short)rt.toolbox("FSCompareFSRefs",refOut,second));
		for(int d:new int[]{desc,coerced,back,alias,aliasRef})h.call("AEDisposeDesc",d);
	}

	static void deleteTree(File f){File[] children=f.listFiles();if(children!=null)for(File c:children)deleteTree(c);f.delete();}
}
