import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.List;

/**
 * The Edition Manager (_Pack11, EditionManager68k): Publish & Subscribe between two VMs, as between two programs. The
 * publisher creates an edition container, writes TEXT and PICT into a new edition, and the subscriber in the other VM gets a
 * Section Read event, reads the formats back with their marks ('fmts' too) and is up to date afterwards. Also: the edition's
 * Finder type follows its first standard format, the publisher's 'alis', multiplePublisherWrn / notThePublisherWrn, manual
 * subscribers hear nothing, GetEditionInfo, GetStandardFormats, GetLastEditionContainerUsed, the standard opener as a
 * routine the program can call, scripted dialogs (subscriber chooser, section options), Section Scroll for Open Publisher,
 * an alias brought up to date after a rename in the VM, and an edition someone subscribes to is not deleted.
 */
public class App68kEditionManagerTest {
	private static final int TOP=0x00fff000;
	private static final int TEXT=0x54455854,PICT=0x50494354,FMTS=0x666d7473,SND=0x736e6420,CREATOR=0x54455354;

	/** One VM with its own toolbox: a "program" of the test. */
	private static final class Vm {
		final M68kMemory memory=new M68kMemory();final Mac68kApi api;final M68kCpu cpu;final Toolbox68k tb;
		Vm(OStack stack) throws Exception {api=new Mac68kApi(memory,stack);cpu=new M68kCpu(memory,0x1000,api);cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000);tb=api.application();}
		/** A _Pack11 call: the arguments in Pascal order as value/size pairs (a byte-sized one as a word, value in the high byte); the OSErr. */
		int pack11(int selector,int... args) throws Exception {
			int bytes=0;for(int i=1;i<args.length;i+=2)bytes+=args[i];
			cpu.a[7]=TOP-2-bytes;memory.writeWord(TOP-2,0x7777);int at=TOP-2;
			for(int i=0;i<args.length;i+=2){at-=args[i+1];if(args[i+1]==4)memory.writeLong(at,args[i]);else memory.writeWord(at,args[i]);}
			cpu.d[0]=selector;api.handle(cpu,0xa82d,0x1100);
			check(cpu.a[7]==TOP-2,"selector $"+Integer.toHexString(selector)+" popped its arguments");
			return (short)memory.readWord(TOP-2);
		}
		int alloc(int size) throws Exception {int p=memory.allocate(size,2);memory.fill(p,size,0);return p;}
		int spec(File f) throws Exception {int s=alloc(110);tb.files.writeFileSpec(s,f);return s;}
		int handle(int at) throws Exception {return memory.readLong(at);}
		int section(int h) throws Exception {return memory.readLong(h);}
		private final java.util.Set<EventManager68k.Event> seenBefore=java.util.Collections.newSetFromMap(new java.util.IdentityHashMap<EventManager68k.Event,Boolean>());
		/** The Section events that came since the last look, after the program's next event call: "class/id/handle:type" each. */
		List<String> sectionEvents() throws Exception {
			tb.runEventWork();
			List<String> seen=new java.util.ArrayList<String>();
			for(EventManager68k.Event e:tb.events.pendingHighLevelEvents())if(e.appleEvent!=null&&seenBefore.add(e)){AppleEvents68k.Portable d=e.appleEvent.items.get(AppleEvents68k.KEY_DIRECT);
				seen.add(AppleEvents68k.fourcc(e.appleEvent.eventClass)+"/"+AppleEvents68k.fourcc(e.appleEvent.eventId)+"/"+(d==null||d.data.length<4?"-":Integer.toHexString(EditionManager68k.getLong(d.data,0))+":"+AppleEvents68k.fourcc(d.type)));}
			return seen;
		}
	}

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-editions").toFile().getCanonicalFile();
		try{
			Vm pub=new Vm(App68kAolFilesTest.stackIn(new File(dir,"P"),"P")),sub=new Vm(App68kAolFilesTest.stackIn(new File(dir,"S"),"S"));
			File document=new File(dir,"Report");Files.write(document.toPath(),new byte[1]);
			File subDocument=new File(dir,"Letter");Files.write(subDocument.toPath(),new byte[1]);
			File edition=new File(dir,"Report edition 1");
			int container=pub.spec(edition);

			// a new, empty edition container: 'edtu' with the publisher's creator
			check(pub.pack11(0x050e,container,4,CREATOR,4,0,2)==0,"CreateEditionContainerFile");
			check(edition.isFile()&&FinderInfo68k.type(edition)==0x65647475&&FinderInfo68k.creator(edition)==CREATOR,"an 'edtu' container of the creator: "+AppleEvents68k.fourcc(FinderInfo68k.type(edition)));
			check(pub.pack11(0x050e,container,4,CREATOR,4,0,2)==-48,"a second CreateEditionContainerFile is dupFNErr");

			int out=pub.alloc(4),docSpec=pub.spec(document);
			check(pub.pack11(0x0a02,container,4,docSpec,4,0x0a00,2,7,4,0,2,out,4)==0,"NewSection publisher");
			int pubSection=pub.handle(out),p=pub.section(pubSection);
			check(pub.memory.readByte(p)==1&&pub.memory.readByte(p+1)==0x0a&&pub.memory.readLong(p+8)==7&&pub.memory.readLong(p+4)!=0&&pub.memory.readLong(p+16)!=0,"the publisher's section record");
			check(pub.memory.readLong(p+28)!=0,"a registered section has a control block");
			check(pub.pack11(0x0208,pubSection,4)==0,"IsRegisteredSection");
			check(pub.pack11(0x0a02,container,4,docSpec,4,0x0500,2,7,4,0,2,out,4)==-451,"a kind that is neither: badSectionErr");

			// the subscriber in the other VM: nothing published yet, no Section Read
			int subOut=sub.alloc(4),subContainer=sub.spec(edition),subDocSpec=sub.spec(subDocument);
			check(sub.pack11(0x0a02,subContainer,4,subDocSpec,4,0x0100,2,1,4,0,2,subOut,4)==0,"NewSection subscriber");
			int subSection=sub.handle(subOut);
			check(sub.sectionEvents().isEmpty(),"no Section Read for an empty edition");

			// the publisher writes an edition: TEXT first, then a PICT
			byte[] text="Hello".getBytes(StandardCharsets.US_ASCII),picture={0,14,0,0,0,0,0,10,0,10,0x11,0x01,(byte)0xff,0};
			int ref=pub.alloc(4),buffer=pub.alloc(64);
			check(pub.pack11(0x0814,pubSection,4,CREATOR,4,docSpec,4,ref,4)==0,"OpenNewEdition");
			int pubRef=pub.handle(ref);check(pubRef!=0&&pub.memory.readLong(p+32)==pubRef,"the section's refNum is the edition's");
			check(pub.pack11(0x0814,pubSection,4,CREATOR,4,docSpec,4,ref,4)==-47,"a second OpenNewEdition while writing: fBsyErr");
			pub.memory.load(buffer,text);
			check(pub.pack11(0x081c,pubRef,4,TEXT,4,buffer,4,3,4)==0&&pub.pack11(0x081c,pubRef,4,TEXT,4,buffer+3,4,2,4)==0,"WriteEdition TEXT in two parts");
			pub.memory.load(buffer,picture);
			check(pub.pack11(0x081c,pubRef,4,PICT,4,buffer,4,picture.length,4)==0,"WriteEdition PICT");
			int size=pub.alloc(4);
			check(pub.pack11(0x0618,pubRef,4,TEXT,4,size,4)==0&&pub.memory.readLong(size)==5,"EditionHasFormat while writing");
			check(pub.pack11(0x0316,pubRef,4,0x0100,2)==0,"CloseEdition(successful)");
			check(pub.memory.readLong(p+32)==0,"no refNum once closed");
			check(FinderInfo68k.type(edition)==0x65647474,"the edition is typed after its first standard format (TEXT: 'edtt'): "+AppleEvents68k.fourcc(FinderInfo68k.type(edition)));
			EditionManager68k.Edition written=EditionManager68k.parse(Files.readAllBytes(edition.toPath()));
			check(written!=null&&written.formats.keySet().toString().equals(Arrays.asList(0x616c6973,TEXT,PICT).toString()),"formats in the order written, the publisher's alias first: "+(written==null?null:written.formats.keySet()));
			check(new String(written.formats.get(TEXT),StandardCharsets.US_ASCII).equals("Hello")&&written.mdDate==pub.memory.readLong(p+4),"the TEXT, and the section's date as the edition's");
			byte[] alis=written.formats.get(0x616c6973);check(EditionManager68k.getLong(alis,alis.length-4)==7,"'alis' ends with the publisher's section ID");

			// the subscriber hears of it and reads it
			List<String> events=sub.sectionEvents();
			check(events.equals(Arrays.asList("sect/read/"+Integer.toHexString(subSection)+":sect")),"Section Read to the subscriber in the other VM: "+events);
			check(pub.sectionEvents().isEmpty(),"the publisher hears nothing");
			int subRef=sub.alloc(4),subSize=sub.alloc(4),subBuffer=sub.alloc(64),mark=sub.alloc(4);
			check(sub.pack11(0x0814,subSection,4,CREATOR,4,subDocSpec,4,subRef,4)==-61,"OpenNewEdition on a subscriber: wrPermErr");
			check(sub.pack11(0x0412,subSection,4,subRef,4)==0,"OpenEdition");
			int r2=sub.handle(subRef);
			check(sub.pack11(0x0618,r2,4,TEXT,4,subSize,4)==0&&sub.memory.readLong(subSize)==5,"EditionHasFormat TEXT = 5");
			check(sub.pack11(0x0618,r2,4,SND,4,subSize,4)==-102,"no sound: noTypeErr");
			sub.memory.writeLong(subSize,3);
			check(sub.pack11(0x081a,r2,4,TEXT,4,subBuffer,4,subSize,4)==0&&sub.memory.readLong(subSize)==3&&new String(sub.memory.readBytes(subBuffer,3),StandardCharsets.US_ASCII).equals("Hel"),"ReadEdition 3 bytes");
			check(sub.pack11(0x061e,r2,4,TEXT,4,mark,4)==0&&sub.memory.readLong(mark)==3,"the TEXT mark moved on");
			sub.memory.writeLong(subSize,10);
			check(sub.pack11(0x081a,r2,4,TEXT,4,subBuffer,4,subSize,4)==0&&sub.memory.readLong(subSize)==2&&new String(sub.memory.readBytes(subBuffer,2),StandardCharsets.US_ASCII).equals("lo"),"the rest: fewer bytes than asked, noErr");
			sub.memory.writeLong(subSize,10);
			check(sub.pack11(0x081a,r2,4,TEXT,4,subBuffer,4,subSize,4)==-39&&sub.memory.readLong(subSize)==0,"past the end: eofErr");
			check(sub.pack11(0x0620,r2,4,TEXT,4,1,4)==0,"SetEditionFormatMark");
			sub.memory.writeLong(subSize,10);
			check(sub.pack11(0x081a,r2,4,TEXT,4,subBuffer,4,subSize,4)==0&&sub.memory.readLong(subSize)==4,"read again from the mark set");
			sub.memory.writeLong(subSize,64);
			check(sub.pack11(0x081a,r2,4,FMTS,4,subBuffer,4,subSize,4)==0&&sub.memory.readLong(subSize)==24,"'fmts' lists the three formats");
			check(sub.memory.readLong(subBuffer+8)==TEXT&&sub.memory.readLong(subBuffer+12)==5&&sub.memory.readLong(subBuffer+16)==PICT&&sub.memory.readLong(subBuffer+20)==picture.length,"'fmts': (type, length)");
			sub.memory.writeLong(subSize,64);
			check(sub.pack11(0x081a,r2,4,PICT,4,subBuffer,4,subSize,4)==0&&Arrays.equals(sub.memory.readBytes(subBuffer,picture.length),picture),"the PICT reads back");
			check(sub.pack11(0x081c,r2,4,TEXT,4,subBuffer,4,1,4)==-61,"WriteEdition on a subscriber's edition: wrPermErr");
			int s=sub.section(subSection);
			check(sub.memory.readLong(s+4)==0,"the subscriber is not up to date before closing");
			check(sub.pack11(0x0316,r2,4,0x0100,2)==0&&sub.memory.readLong(s+4)==written.mdDate,"CloseEdition(successful): the subscriber has the edition's date");
			check(sub.pack11(0x0316,r2,4,0x0100,2)==-51,"closing it again: rfNumErr");

			// GetEditionInfo
			int info=sub.alloc(126);
			check(sub.pack11(0x0422,subSection,4,info,4)==0,"GetEditionInfo");
			check(sub.memory.readLong(info+4)==written.mdDate&&sub.memory.readLong(info+8)==CREATOR&&sub.memory.readLong(info+12)==0x65647474,"its dates, creator and type");
			check(edition.equals(sub.tb.files.fileForSpec(info+16)),"its container");

			// a second publisher to the edition: multiplePublisherWrn; once the first is gone it is not the one that published
			int other=sub.alloc(4);
			check(sub.pack11(0x0a02,subContainer,4,subDocSpec,4,0x0a00,2,99,4,0,2,other,4)==-460,"multiplePublisherWrn");
			check(sub.pack11(0x0206,sub.handle(other),4)==0,"UnRegisterSection");
			check(sub.pack11(0x0206,sub.handle(other),4)==-452&&sub.pack11(0x0208,sub.handle(other),4)==-452,"not registered any more");
			check(pub.pack11(0x0206,pubSection,4)==0,"the first publisher unregisters");
			check(pub.memory.readLong(p+28)==0,"no control block once unregistered");
			int updated=sub.alloc(2);
			check(sub.pack11(0x0604,subDocSpec,4,sub.handle(other),4,updated,4)==-463,"another publisher registering: notThePublisherWrn");
			check(sub.pack11(0x0206,sub.handle(other),4)==0,"and goes");
			check(pub.pack11(0x0604,docSpec,4,pubSection,4,pub.alloc(2),4)==0,"the publisher registers again: noErr");

			// a manual subscriber hears nothing of the next edition
			sub.memory.writeWord(s+2,1);
			check(pub.pack11(0x0814,pubSection,4,CREATOR,4,docSpec,4,ref,4)==0,"OpenNewEdition again");
			pubRef=pub.handle(ref);pub.memory.load(buffer,"Bye".getBytes(StandardCharsets.US_ASCII));
			check(pub.pack11(0x081c,pubRef,4,TEXT,4,buffer,4,3,4)==0&&pub.pack11(0x0316,pubRef,4,0x0100,2)==0,"publish again");
			check(sub.sectionEvents().isEmpty(),"no Section Read for a manual subscriber");
			// an unsuccessful write leaves the edition as it was
			check(pub.pack11(0x0814,pubSection,4,CREATOR,4,docSpec,4,ref,4)==0,"OpenNewEdition");
			pubRef=pub.handle(ref);check(pub.pack11(0x081c,pubRef,4,TEXT,4,buffer,4,1,4)==0&&pub.pack11(0x0316,pubRef,4,0x0000,2)==0,"CloseEdition(not successful)");
			check(new String(EditionManager68k.parse(Files.readAllBytes(edition.toPath())).formats.get(TEXT),StandardCharsets.US_ASCII).equals("Bye"),"the edition stays as it was");

			// GetLastEditionContainerUsed and GetStandardFormats
			int last=sub.alloc(110);
			check(sub.pack11(0x0226,last,4)==0&&edition.equals(sub.tb.files.fileForSpec(last)),"GetLastEditionContainerUsed");
			int format=sub.alloc(4),preview=sub.api.createHandle(new byte[0]),aliasH=sub.api.createHandle(new byte[0]),formats=sub.api.createHandle(new byte[0]);
			check(sub.pack11(0x0a28,subContainer,4,format,4,preview,4,aliasH,4,formats,4)==0,"GetStandardFormats");
			check(sub.memory.readLong(format)==TEXT&&new String(sub.api.handleContents(preview),StandardCharsets.US_ASCII).equals("Bye"),"the preview is the TEXT when there is no prvw/PICT");
			check(sub.api.handleSize(aliasH)>0&&sub.api.handleSize(formats)==16,"the publisher's alias and the format list");

			// the standard opener is a routine a program can call (and its own opener chains to)
			int openerPtr=sub.alloc(4);
			check(sub.pack11(0x022a,openerPtr,4)==0&&sub.memory.readLong(openerPtr)!=0,"GetEditionOpenerProc");
			int pb=sub.alloc(148);sub.tb.files.writeFileSpec(pb+16,edition);
			check(sub.pack11(0x052e,0x0400,2,pb,4,sub.memory.readLong(openerPtr),4)==0&&sub.memory.readByte(pb+147)==2,"CallEditionOpenerProc eoCanSubscribe: TEXT only now");
			sub.memory.writeByte(pb+147,0);
			sub.cpu.a[7]=TOP-2;sub.cpu.pushWord(0x0400);sub.cpu.pushLong(pb);sub.cpu.callPascal(sub.memory.readLong(openerPtr),6);
			check(sub.cpu.a[7]==TOP-2&&sub.memory.readWord(TOP-2)==0&&sub.memory.readByte(pb+147)==2,"the opener called as code: noErr, the mask");

			// scripted dialogs: the subscriber's chooser and the section options
			int reply=sub.alloc(112);sub.memory.writeByte(reply+1,3);
			StandardFile68k.scriptedReply=edition;
			check(sub.pack11(0x0232,reply,4)==0&&sub.memory.readByte(reply)==0&&edition.equals(sub.tb.files.fileForSpec(reply+2)),"NewSubscriberDialog answers the edition chosen");
			int options=sub.alloc(10);sub.memory.writeLong(options+2,subSection);
			EditionManager68k.scriptedOptions="read auto";
			check(sub.pack11(0x023a,options,4)==0&&sub.memory.readByte(options)==0&&sub.memory.readByte(options+1)==1&&sub.memory.readLong(options+6)==0x72656164,"SectionOptionsDialog: Get Edition Now, changed");
			check(sub.memory.readWord(s+2)==0,"the update mode chosen is the section's");
			EditionManager68k.scriptedOptions="cancel";
			check(sub.pack11(0x023a,options,4)==-128&&sub.memory.readByte(options)==1,"cancelled options");

			// Open Publisher: the running publisher gets a Section Scroll for its section
			check(sub.pack11(0x0224,subContainer,4)==0,"GoToPublisherSection");
			events=pub.sectionEvents();
			check(events.equals(Arrays.asList("sect/scrl/"+Integer.toHexString(pubSection)+":sect")),"Section Scroll to the publisher: "+events);

			// an edition renamed: the subscriber's alias finds it and is brought up to date
			check(sub.pack11(0x0206,subSection,4)==0,"the subscriber unregisters (its document closed)");
			File renamed=new File(dir,"Renamed edition");check(sub.tb.files.fileManager.renameObject(edition,renamed)==0&&renamed.isFile(),"rename the edition in the VM (the Finder there, a program)");
			sub.memory.writeLong(s+4,0);
			check(sub.pack11(0x0604,subDocSpec,4,subSection,4,updated,4)==0&&sub.memory.readByte(updated)==1,"RegisterSection finds the renamed edition: aliasWasUpdated");
			check(renamed.getPath().equals(sub.tb.files.aliasHostPath(sub.api.handleContents(sub.memory.readLong(s+16)))),"the alias names the new place");
			check(sub.sectionEvents().equals(Arrays.asList("sect/read/"+Integer.toHexString(subSection)+":sect")),"an automatic subscriber behind its edition gets a Section Read at once");

			// an edition with a subscriber stays; with none it goes
			int renamedSpec=pub.spec(renamed);
			check(pub.pack11(0x0210,renamedSpec,4)==0&&renamed.isFile(),"DeleteEditionContainerFile keeps an edition someone subscribes to");
			check(sub.pack11(0x0206,subSection,4)==0&&pub.pack11(0x0210,renamedSpec,4)==0&&!renamed.exists(),"and deletes it once nobody does");
		}finally{StandardFile68k.scriptedReply=null;EditionManager68k.scriptedOptions=null;deleteTree(dir);}
		System.out.println("App68kEditionManagerTest passed");
		System.exit(0);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
