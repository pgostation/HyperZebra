import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;

/**
 * Answers measured with tools/vmtest on System 7.5.3 and Mac OS 9 (Dec 22 2026): a VBL task keeps running while the program is in
 * Delay, VRemove of a task that is gone gives qErr; one path may write to a fork (opWrErr with the first refNum for another, two
 * only with fsRdWrShPerm), a closed file's refNum gives fnOpnErr and one that never was a file's rfNumErr. Run headless.
 */
public class App68kAppleAnswersTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);                                      // InitGraf
		a.w(0x41ed,0xfe0c,0x42a8,0x000e);                               // the VBLTask at -500(A5), a count of its runs behind it
		a.peaPc("task");a.w(0x215f,0x0006);                             // vblAddr
		a.w(0x317c,0x0002,0x000a,0x317c,0x0001,0x0004,0xa033);          // vblCount 2, vType, VInstall
		a.w(0x307c,0x003c,0xa03b);                                      // Delay(60)
		a.w(0x41ed,0xfe0c,0xa034,0x3b40,0xfe04);                        // VRemove -> -508
		a.w(0x41ed,0xfe0c,0xa034,0x3b40,0xfe02);                        // again -> -510
		a.w(0x3b7c,0x1234,0xfe3a,0xa9f4);
		a.label("task");
		a.w(0x52a8,0x000e,0x317c,0x0002,0x000a,0x4e75);                 // runs++, vblCount 2
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		retrace();files();
		System.out.println("App68kAppleAnswersTest passed");System.exit(0);
	}

	private static void retrace() throws Exception {
		File dir=Files.createTempDirectory("hz-answers").toFile(),file=new File(dir,"VblApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k p=MacApp68k.launch(file,null);p.thread.join(20000);
		check(p.finished&&p.memory.readWord(p.a5-454)==0x1234,"the program did not reach its end: "+p.exitMessage);
		int runs=p.memory.readLong(p.a5-500+14);
		check(runs>=10&&runs<=32,"every second tick of a 60 tick Delay: "+runs+" runs"); // fewer than 30 on a busy machine
		check((short)p.memory.readWord(p.a5-508)==0,"VRemove");check((short)p.memory.readWord(p.a5-510)==-1,"VRemove again: qErr");
	}

	private static void files() throws Exception {
		File dir=Files.createTempDirectory("hz-answers").toFile().getCanonicalFile(),f=new File(dir,"a.dat");
		Files.write(f.toPath(),"Hello".getBytes(StandardCharsets.US_ASCII));
		M68kMemory m=new M68kMemory();Mac68kApi api=new Mac68kApi(m);M68kCpu cpu=new M68kCpu(m,0x1000,api);
		FileManager68k fm=new FileManager68k(m,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(dir)),new ArrayList<String>(Arrays.asList("Vol")));
		fm.setRequester("AppleAnswers");fm.setDefaultDirectory(dir);
		for(int first=0;first<5;first++)for(int second=0;second<5;second++){
			int[] a=open(m,cpu,fm,first),b=open(m,cpu,fm,second);String what="permission "+first+", then "+second+": "+b[0];
			check(a[0]==0,"the first open");
			boolean free=first==1||second==1||first==4&&second==4;
			check(b[0]==(free?0:-49),what);check(free?b[1]!=a[1]:b[1]==a[1],what+", refNum "+b[1]+" after "+a[1]);
			if(free)check(call(m,cpu,fm,0xa001,b[1])==0,"close");
			check(call(m,cpu,fm,0xa001,a[1])==0,"close");
		}
		check(call(m,cpu,fm,0xa011,2+94*3)==-38,"GetEOF of a refNum with no open file: fnOpnErr");
		check(call(m,cpu,fm,0xa001,5000)==-51,"Close of a number that is no refNum: rfNumErr");
	}
	private static int[] open(M68kMemory m,M68kCpu cpu,FileManager68k fm,int permission) throws Exception {
		int pb=m.allocate(128,2),n=m.allocate(256,2);m.fill(pb,128,0);byte[] b="Vol:a.dat".getBytes(StandardCharsets.US_ASCII);
		m.writeByte(n,b.length);m.load(n+1,b);m.writeLong(pb+18,n);m.writeByte(pb+27,permission);cpu.a[0]=pb;fm.handle(cpu,0xa000);
		return new int[]{(short)m.readWord(pb+16),(short)m.readWord(pb+24)};
	}
	private static int call(M68kMemory m,M68kCpu cpu,FileManager68k fm,int trap,int ref) throws Exception {
		int pb=m.allocate(128,2);m.fill(pb,128,0);m.writeWord(pb+24,ref);cpu.a[0]=pb;fm.handle(cpu,trap);return (short)m.readWord(pb+16);
	}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
}
