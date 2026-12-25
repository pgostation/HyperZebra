import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.Collections;
import java.util.List;
import java.util.Set;

/**
 * The ways a classic Mac virus goes from file to file, against the real gate: small 68K programs make the same Toolbox calls
 * (AddResource into another program, raw writes to its fork, deleting it) with a four-byte stand-in and nothing of a virus; the
 * extension list and the scan get files built here with the shape infected files have. Run with a display and without -Dhz.sandbox=allow.
 */
public class VirusGuard68kTest {
	static int failures=0;
	static final List<Sandbox.Request> asked=new java.util.concurrent.CopyOnWriteArrayList<Sandbox.Request>();
	static volatile Sandbox.Answer answer=Sandbox.Answer.DENY;
	static final int CODE=ResourceFile68k.fourcc("CODE"),STR=ResourceFile68k.fourcc("STR "),INIT=ResourceFile68k.fourcc("INIT"),NVIR=ResourceFile68k.fourcc("nVIR");
	static final byte[] ORIGINAL_ENTRY={0,0,0x3f,0x3c,0,1,(byte)0xa9,(byte)0xf0};

	static void check(boolean ok,String name){if(!ok){failures++;System.out.println("FAIL: "+name);}}

	// ------------------------------------------------------------------ programs

	static Mini68kAssembler program(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001); // segment header
		a.label("main");
		return a;
	}
	/** Ends a program: the data its calls name. */
	static byte[] finish(Mini68kAssembler a,String target){
		a.w(0xa9f4);                // ExitToShell
		a.label("target");a.pstr(target);
		a.label("none");a.pstr("");
		a.label("pb");for(int i=0;i<20;i++)a.w(0,0,0,0);
		return a.assemble();
	}
	/** D7 = OpenResFile(target); AddResource of a four-byte 'CODE' 999 and 'STR ' 999; UpdateResFile; CloseResFile. */
	static void addCodeToOpenFile(Mini68kAssembler a){
		a.w(0x558f);a.peaPc("target");a.w(0xa997,0x3e1f);    // SUBQ #2,SP; PEA; _OpenResFile; MOVE.W (SP)+,D7
		for(int type:new int[]{CODE,STR}){
			a.w(0x7004,0xa122,0x2c08);                       // MOVEQ #4,D0; _NewHandle; MOVE.L A0,D6
			a.w(0x2f06,0x2f3c,type>>>16,type&0xffff,0x3f3c,999);a.peaPc("none");a.w(0xa9ab); // AddResource(D6,type,999,"")
		}
		a.w(0x3f07,0xa999,0x3f07,0xa99a);                    // UpdateResFile(D7); CloseResFile(D7)
	}
	static byte[] infecting(String target){Mini68kAssembler a=program();addCodeToOpenFile(a);return finish(a,target);}
	/** A linker: makes the file itself, then writes code into it. */
	static byte[] building(String target){
		Mini68kAssembler a=program();
		a.peaPc("target");a.w(0xa9b1);                       // CreateResFile
		addCodeToOpenFile(a);
		return finish(a,target);
	}
	/** Opens the target's resource fork and writes into it past the Resource Manager. */
	static byte[] writingFork(String target){
		Mini68kAssembler a=program();
		a.leaPc("pb",0);a.leaPc("target",1);a.w(0x2149,0x0012,0x117c,0x0003,0x001b,0xa00a); // ioNamePtr; ioPermssn=rdwr; _OpenRF
		a.w(0x2149,0x0020,0x217c,0,4,0x0024,0x4268,0x002c,0xa003,0xa001);                   // ioBuffer; ioReqCount=4; ioPosMode=0; _Write; _Close
		return finish(a,target);
	}
	static byte[] deleting(String target){
		Mini68kAssembler a=program();
		a.leaPc("pb",0);a.leaPc("target",1);a.w(0x2149,0x0012,0xa009);                      // ioNamePtr; _Delete
		return finish(a,target);
	}

	static File app(File file,byte[] code1) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(CODE,0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(CODE,1,"Main",0,code1));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		FinderInfo68k.write(file,"APPLtest\0\0\0\0\0\0\0\0".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		return file;
	}
	/** A program another one attacks: nothing runs it. */
	static File victim(File folder,String name) throws Exception {return app(new File(folder,name),new byte[]{0,0,0,1,(byte)0xa9,(byte)0xf4});}
	static void run(File app,List<File> documents) throws Exception {
		MacApp68k p=MacApp68k.launch(app,documents);
		p.thread.join(30000);
		if(!p.finished)throw new AssertionError(app.getName()+" did not end: "+p.exitMessage);
	}
	static int prompts(String verb){int n=0;for(Sandbox.Request r:asked)if(verb.equals(r.verb))n++;return n;}

	// ------------------------------------------------------------------ what programs may do

	static void programs(File folder) throws Exception {
		File target=victim(folder,"Victim");byte[] before=fork(target);
		answer=Sandbox.Answer.DENY;
		run(app(new File(folder,"Infector"),infecting("Victim")),null);
		ResourceFile68k after=ResourceFile68k.open(target);
		check(after.get(CODE,999)==null,"refused code stays out of another program in HyperZebra HD");
		check(after.get(STR,999)!=null,"what else the program wrote goes on");
		check(prompts(Sandbox.CHANGE_PROGRAM)==1,"one question, got "+prompts(Sandbox.CHANGE_PROGRAM));
		check(Arrays.equals(after.get(CODE,1).data(),ResourceFile68k.open(new ResourceFile68k(target).file).get(CODE,1).data()),"its own code is as it was");
		check(before.length>0,"the victim has a fork");

		asked.clear();answer=Sandbox.Answer.ALLOW_ONCE;
		File updated=victim(folder,"Updated");
		run(app(new File(folder,"Updater"),infecting("Updated")),null);
		check(ResourceFile68k.open(updated).get(CODE,999)!=null,"an installation the user allows writes its code");

		asked.clear();answer=Sandbox.Answer.DENY;
		byte[] clean=fork(target);
		run(app(new File(folder,"ForkWriter"),writingFork("Victim")),null);
		check(Arrays.equals(clean,fork(target)),"a raw write to a program's resource fork is refused");
		check(prompts(Sandbox.CHANGE_PROGRAM)==1,"the raw write was asked about");

		asked.clear();
		run(app(new File(folder,"Deleter"),deleting("Victim")),null);
		check(target.exists(),"deleting a program is refused");
		check(prompts(Sandbox.CHANGE_PROGRAM)==1,"deleting was asked about");

		asked.clear();
		File output=new File(folder,"Output");
		run(app(new File(folder,"Linker"),building("Output")),null);
		check(output.exists()&&ResourceFile68k.open(output).get(CODE,999)!=null,"a program writes code into the file it made");
		check(prompts(Sandbox.CHANGE_PROGRAM)==0,"without a question");

		asked.clear();
		File document=victim(folder,"Project");
		run(app(new File(folder,"Editor"),infecting("Project")),Collections.singletonList(document));
		check(ResourceFile68k.open(document).get(CODE,999)!=null,"a resource editor changes the file it was handed");
		check(prompts(Sandbox.CHANGE_PROGRAM)==0,"without a question");

		asked.clear();
		run(app(new File(folder,"Vain"),infecting("Vain")),null);
		check(ResourceFile68k.open(new File(folder,"Vain")).get(CODE,999)==null,"a program's own code is asked for: an INIT inside it could be doing this");
		check(prompts(Sandbox.CHANGE_PROGRAM)==1,"its own code was asked about");
	}
	static byte[] fork(File file) throws IOException {return ResourceFile68k.readForkBytes(file,new ResourceFile68k(file));}

	// ------------------------------------------------------------------ extensions

	static File extension(File folder,String name,byte[] code) throws Exception {
		File file=new File(folder,name);
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(INIT,128,null,0,code));
		rf.add(new ResourceFile68k.Resource(STR,128,null,0,new byte[]{1,'a'}));
		rf.write();
		FinderInfo68k.write(file,"INITtest\0\0\0\0\0\0\0\0".getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
		return file;
	}
	static void extensions(File folder) throws Exception {
		File mine=extension(folder,"Mine",new byte[]{1,2,3,4});
		asked.clear();answer=Sandbox.Answer.DENY;
		check(ExtensionGuard.review(Collections.singletonList(mine),"P").isEmpty(),"the first run takes what is there");
		check(asked.isEmpty(),"without a question");

		File dropped=extension(folder,"Dropped",new byte[]{5,6,7,8}),other=extension(folder,"Other",new byte[]{9,9,9,9});
		Set<File> held=ExtensionGuard.review(Arrays.asList(mine,dropped,other),"P");
		check(held.contains(dropped)&&held.contains(other)&&!held.contains(mine),"new extensions stay out when refused: "+held);
		check(prompts(Sandbox.LOAD_EXTENSIONS)==1,"one question for all of them");
		check(asked.get(0).subject.contains("Dropped")&&asked.get(0).subject.contains("Other"),"it names them");
		ExtensionGuard.review(Arrays.asList(mine,dropped),"Q");
		check(prompts(Sandbox.LOAD_EXTENSIONS)==1,"a refused extension is not asked about again this session");

		asked.clear();answer=Sandbox.Answer.ALLOW_ONCE;
		File installed=extension(folder,"Installed",new byte[]{7,7,7,7});
		check(ExtensionGuard.review(Collections.singletonList(installed),"P").isEmpty(),"an allowed extension loads");
		check(ExtensionGuard.review(Collections.singletonList(installed),"P").isEmpty()&&asked.size()==1,"and is known from then on");

		asked.clear();answer=Sandbox.Answer.DENY;
		ResourceFile68k rf=ResourceFile68k.open(mine);
		rf.get(STR,128).setData(new byte[]{1,'b'});rf.get(STR,128).changed=true;rf.write();
		check(ExtensionGuard.review(Collections.singletonList(mine),"P").isEmpty()&&asked.isEmpty(),"an extension's own settings are no change of code");
		rf=ResourceFile68k.open(mine);
		rf.add(new ResourceFile68k.Resource(CODE,256,null,0,new byte[]{1,1}));rf.write();
		check(ExtensionGuard.review(Collections.singletonList(mine),"P").contains(mine),"an extension whose code changed stays out");
		check(prompts(Sandbox.LOAD_EXTENSIONS)==1,"and is asked about");

		asked.clear();
		File infected=infected(new File(folder,"Infected"),NVIR);
		check(ExtensionGuard.review(Collections.singletonList(infected),"P").contains(infected),"an infected extension stays out");
		check(prompts(Sandbox.INFECTED_WITH)==1&&"nVIR".equals(asked.get(0).subject),"and the user is told which virus");
	}

	// ------------------------------------------------------------------ known viruses

	/** The shape of an infected program: the first jump table entry leads to segment 256, the virus's type keeps the old entry. */
	static File infected(File file,int holder) throws Exception {
		byte[] code0=App68kSmokeTest.code0();
		code0[16+4]=1;code0[16+5]=0;
		app(file,new byte[]{0,0,0,1,(byte)0xa9,(byte)0xf4});
		ResourceFile68k rf=ResourceFile68k.open(file);
		rf.get(CODE,0).setData(code0);rf.get(CODE,0).changed=true;
		rf.add(new ResourceFile68k.Resource(CODE,256,null,0,new byte[372]));
		for(int id:new int[]{1,3,6,7})rf.add(new ResourceFile68k.Resource(holder,id,null,0,new byte[32]));
		rf.add(new ResourceFile68k.Resource(holder,2,null,0,ORIGINAL_ENTRY));
		rf.write();
		return file;
	}
	static void scan(File folder) throws Exception {
		File clean=victim(folder,"Clean");
		check(VirusScan68k.scan(ResourceFile68k.open(clean),"Clean")==null,"a clean program");

		File nvir=infected(new File(folder,"Infected nVIR"),NVIR);
		VirusScan68k.Finding found=VirusScan68k.scan(ResourceFile68k.open(nvir),nvir.getName());
		check(found!=null&&"nVIR".equals(found.name)&&found.repairable(),"nVIR by its jump table");
		VirusScan68k.Finding clone=VirusScan68k.scan(ResourceFile68k.open(infected(new File(folder,"Infected clone"),ResourceFile68k.fourcc("Hpat"))),"x");
		check(clone!=null&&clone.name.contains("Hpat"),"a clone under another resource type");

		// what cleaning left in old programs (AppleFax 1.2 ships so): the resource, and nothing runs it
		ResourceFile68k leftover=ResourceFile68k.open(victim(folder,"Leftover"));
		leftover.add(new ResourceFile68k.Resource(NVIR,1,null,0,new byte[378]));
		check(VirusScan68k.scan(leftover,"Leftover")==null,"a leftover resource is no infection");

		// a program whose code starts in a high segment of its own, as Aldus Chart's does
		ResourceFile68k high=ResourceFile68k.open(victim(folder,"High"));
		byte[] code0=high.get(CODE,0).data().clone();code0[16+4]=1;code0[16+5]=0x3e;high.get(CODE,0).setData(code0);
		high.add(new ResourceFile68k.Resource(CODE,318,null,0,new byte[8]));
		check(VirusScan68k.scan(high,"High")==null,"a high first segment alone is no infection");

		ResourceFile68k mdef=ResourceFile68k.open(victim(folder,"Menus"));
		mdef.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("MDEF"),0,null,0,new byte[8]));
		check(VirusScan68k.scan(mdef,"Menus")!=null&&!VirusScan68k.scan(mdef,"Menus").repairable(),"MDEF 0 in a program, nothing to repair with");
		ResourceFile68k init29=ResourceFile68k.open(victim(folder,"Twenty Nine"));
		init29.add(new ResourceFile68k.Resource(INIT,29,null,0,new byte[8]));
		check("INIT 29".equals(VirusScan68k.scan(init29,"x").name),"INIT 29 in a program");
		ResourceFile68k desktop=new ResourceFile68k(new File(folder,"Desktop"));
		desktop.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("WDEF"),0,null,0,new byte[8]));
		check(VirusScan68k.scan(desktop,"Desktop")!=null,"WDEF in the Desktop file");

		VirusScan68k.decider=(f,x)->VirusScan68k.Choice.CANCEL;
		try{MacApp68k.launch(nvir,null);check(false,"cancelling keeps an infected program closed");}
		catch(IOException e){check(true,"");}

		byte[] code1=ResourceFile68k.open(nvir).get(CODE,1).data();
		VirusScan68k.decider=(f,x)->VirusScan68k.Choice.REPAIR;
		run(nvir,null);
		ResourceFile68k repaired=ResourceFile68k.open(nvir);
		check(VirusScan68k.scan(repaired,nvir.getName())==null,"repaired");
		check(repaired.get(CODE,256)==null&&repaired.ofType(NVIR).isEmpty(),"the virus's resources are gone");
		check(Arrays.equals(Arrays.copyOfRange(repaired.get(CODE,0).data(),16,24),ORIGINAL_ENTRY),"the jump table has its old entry");
		check(Arrays.equals(code1,repaired.get(CODE,1).data()),"the program's code is untouched");
		check(keptOriginal(nvir.getName()),"the infected file is kept in Deleted Files");
		VirusScan68k.decider=null;
	}
	static boolean keptOriginal(String name) throws IOException {
		List<java.nio.file.Path> kept=new ArrayList<java.nio.file.Path>();
		try(java.util.stream.Stream<java.nio.file.Path> all=Files.walk(DeletedFiles.folder().toPath())){all.filter(p->p.getFileName().toString().equals(name)).forEach(kept::add);}
		if(kept.isEmpty())return false;
		ResourceFile68k rf=ResourceFile68k.open(kept.get(0).toFile());
		return VirusScan68k.scan(rf,name)!=null;
	}

	public static void main(String[] args) throws Exception {
		Sandbox.enabled=true;
		Sandbox.decider=r->{asked.add(r);return answer;};
		File applications=new File(FileSystem68k.bootVolumeDirectory(),"Applications");
		File folder=new File(applications,"virus-guard-"+System.nanoTime());folder.mkdirs();
		check(Sandbox.isBuiltIn(folder),"the programs lie in HyperZebra HD, open to all");
		ExtensionGuard.review(Collections.<File>emptyList(),"P"); // a list exists, so nothing a VM below loads is the first run's
		Files.deleteIfExists(new File(ExtensionGuard.folder(),"extensions.sha256").toPath());
		extensions(folder);
		programs(folder);
		scan(folder);
		if(failures>0)throw new AssertionError(failures+" failures");
		System.out.println("VirusGuard68kTest passed");
		System.exit(0);
	}
}
