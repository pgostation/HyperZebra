import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Host text files as a hosted program sees them ({@link TextFile68k} through {@link FileManager68k}): a UTF-8 file
 * with LF line ends reads as MacJapanese with CR, what the program writes goes back as UTF-8 with LF, a Shift-JIS
 * file stays Shift-JIS, and a text file the program creates is saved as UTF-8 (unless the preference is off).
 * Drives the File Manager with parameter blocks like a program would.
 */
public final class App68kTextFileTest {
	private static final int PB=0x2000,NAME=0x2100,BUFFER=0x2200;
	private static M68kMemory memory;private static M68kCpu cpu;private static FileManager68k fm;

	public static void main(String[] args) throws Exception {
		File volume=Files.createTempDirectory("hz-text").toFile();
		System.setProperty("hz.state.dir",Files.createTempDirectory("hz-text-state").toString()); // ProgramFiles.txt goes there, not into the user's state
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		List<File> volumes=new ArrayList<File>(Arrays.asList(volume));List<String> names=new ArrayList<String>(Arrays.asList("Text"));
		fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,volumes,names);fm.setRequester("Prog");
		System.setProperty("hz68k.utf8text","true");FileManager68k.utf8TextFiles=true; // the property keeps PCARD's static initializer from applying the user's own preference

		// pure conversion: forms and round trips
		TextFile68k.Form form=TextFile68k.sniff("こんにちは\nさようなら\n".getBytes(StandardCharsets.UTF_8),true);
		assertTrue(form!=null&&form.utf8&&!form.bom&&form.newline.equals("\n"),"UTF-8 + LF recognized");
		assertTrue(TextFile68k.sniff("plain\rlines\r".getBytes(StandardCharsets.US_ASCII),true)==null,"ASCII with CR needs nothing");
		assertTrue(TextFile68k.sniff("plain\nlines\n".getBytes(StandardCharsets.US_ASCII),true).newline.equals("\n"),"ASCII with LF: line ends only");
		assertTrue(TextFile68k.sniff("plain\nlines\n".getBytes(StandardCharsets.US_ASCII),false)==null,"an untyped ASCII file is left alone");
		assertTrue(TextFile68k.sniff("日本語\n".getBytes(StandardCharsets.UTF_8),false)!=null,"an untyped file that is plainly UTF-8 converts");
		assertTrue(TextFile68k.sniff("日本語".getBytes(StandardCharsets.UTF_8),true).newline.equals("\n"),"a UTF-8 file without line ends gets LF");
		assertTrue(TextFile68k.sniff(MacJapaneseEncoder.encodeReplacing("日本語"),true)==null,"a legacy file without line ends needs nothing");
		byte[] sjis=MacJapaneseEncoder.encodeReplacing("日本語\r");
		assertTrue(TextFile68k.sniff(sjis,true)==null,"MacJapanese with CR needs nothing");
		assertTrue(TextFile68k.sniff(new byte[]{1,0,2},true)==null,"a NUL is not text");
		TextFile68k.Form bom=TextFile68k.sniff(new byte[]{(byte)0xef,(byte)0xbb,(byte)0xbf,'a','\r','\n'},true);
		assertTrue(bom.utf8&&bom.bom&&bom.newline.equals("\r\n"),"BOM and CRLF recognized");
		byte[] back=TextFile68k.toHost(TextFile68k.toProgram(new byte[]{(byte)0xef,(byte)0xbb,(byte)0xbf,'a','\r','\n','b'},bom,StackTextEncoding.JAPANESE),bom,StackTextEncoding.JAPANESE);
		assertTrue(Arrays.equals(back,new byte[]{(byte)0xef,(byte)0xbb,(byte)0xbf,'a','\r','\n','b'}),"BOM + CRLF survive the round trip");

		// a UTF-8 + LF file the host wrote: the program reads MacJapanese with CR and the right EOF
		File memo=new File(volume,"memo.txt");
		Files.write(memo.toPath(),"こんにちは\nさようなら\n".getBytes(StandardCharsets.UTF_8));
		int ref=open("memo.txt",true);
		byte[] expected=MacJapaneseEncoder.encodeReplacing("こんにちは\rさようなら\r");
		assertEquals(expected.length,getEof(ref),"GetEOF is the converted length");
		byte[] read=read(ref,64);
		assertTrue(Arrays.equals(read,expected),"the program reads MacJapanese with CR");
		close(ref);
		assertEquals("こんにちは\nさようなら\n",new String(Files.readAllBytes(memo.toPath()),StandardCharsets.UTF_8),"a read-only open leaves the host file alone");

		// the program appends a line: the host file is UTF-8 with LF again
		ref=open("memo.txt",false);
		setPosition(ref,2,0); // from the end
		write(ref,MacJapaneseEncoder.encodeReplacing("追記\r"));
		close(ref);
		assertEquals("こんにちは\nさようなら\n追記\n",new String(Files.readAllBytes(memo.toPath()),StandardCharsets.UTF_8),"written back as UTF-8 + LF");
		ref=open("memo.txt",true);
		assertTrue(Arrays.equals(read(ref,64),MacJapaneseEncoder.encodeReplacing("こんにちは\rさようなら\r追記\r")),"reads back converted");
		close(ref);

		// the host changes the file between opens: a fresh copy
		Thread.sleep(20);
		Files.write(memo.toPath(),"書き直し\n".getBytes(StandardCharsets.UTF_8));
		ref=open("memo.txt",true);
		assertTrue(Arrays.equals(read(ref,64),MacJapaneseEncoder.encodeReplacing("書き直し\r")),"a changed host file is converted anew");
		close(ref);

		// a Shift-JIS file with CR (an old Mac file) is untouched, and stays Shift-JIS when written
		File old=new File(volume,"old.txt");
		Files.write(old.toPath(),MacJapaneseEncoder.encodeReplacing("旧\r"));
		ref=open("old.txt",false);
		assertTrue(Arrays.equals(read(ref,64),MacJapaneseEncoder.encodeReplacing("旧\r")),"legacy bytes as they are");
		write(ref,MacJapaneseEncoder.encodeReplacing("新\r"));
		close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(old.toPath()),MacJapaneseEncoder.encodeReplacing("旧\r新\r")),"a Shift-JIS file stays Shift-JIS");

		// a Shift-JIS file with LF line ends: only the line ends are swapped, and swapped back
		File unix=new File(volume,"unix.txt");
		Files.write(unix.toPath(),MacJapaneseEncoder.encodeReplacing("一\n二\n"));
		ref=open("unix.txt",false);
		assertTrue(Arrays.equals(read(ref,64),MacJapaneseEncoder.encodeReplacing("一\r二\r")),"LF reads as CR");
		write(ref,MacJapaneseEncoder.encodeReplacing("三\r"));
		close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(unix.toPath()),MacJapaneseEncoder.encodeReplacing("一\n二\n三\n")),"LF line ends restored, encoding kept");

		// a file the program creates with the extension's TEXT type: saved as UTF-8 + LF
		create("new.txt");
		ref=open("new.txt",false);
		write(ref,MacJapaneseEncoder.encodeReplacing("新規\rファイル\r"));
		close(ref);
		assertEquals("新規\nファイル\n",new String(Files.readAllBytes(new File(volume,"new.txt").toPath()),StandardCharsets.UTF_8),"a new text file is UTF-8 + LF on the host");
		ref=open("new.txt",true);
		assertTrue(Arrays.equals(read(ref,64),MacJapaneseEncoder.encodeReplacing("新規\rファイル\r")),"...and reads back as written");
		close(ref);
		// a new TEXT file whose bytes would not come back as written (CRLF line ends, 何かon林檎's decrypted dictionaries) keeps them
		byte[] crlf=MacJapaneseEncoder.encodeReplacing("event.OnBoot : こんにちは\r\nsentence : やあ\r\n");
		create("dict.txt");
		ref=open("dict.txt",false);
		write(ref,crlf);
		close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"dict.txt").toPath()),crlf),"a CRLF text file stays the program's bytes on the host");
		ref=open("dict.txt",true);
		assertTrue(Arrays.equals(read(ref,crlf.length),crlf),"...and reads back unchanged");
		close(ref);

		// a TEXT file a Unix-born program writes with LF line ends (MacSSH's lsh: known_hosts) reads back with LF - also in a later
		// session, and after the program rewrote it
		byte[] lf="; ACL for host 127.0.0.1\n{KDM6YWNsKDU6ZW50cnk=}\n".getBytes(StandardCharsets.US_ASCII);
		create("hosts.txt");
		ref=open("hosts.txt",false);write(ref,lf);close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"hosts.txt").toPath()),lf),"LF text stays the program's bytes on the host");
		FileManager68k.ProgramFiles.forget();fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,volumes,names);fm.setRequester("Prog"); // the next start
		ref=open("hosts.txt",true);
		assertTrue(Arrays.equals(read(ref,lf.length+8),lf),"...and reads back with LF in a later session");
		close(ref);
		byte[] lf2="; ACL for host 127.0.0.1\n{KDM6YWNsKDU6ZW50cnk=}\n; ACL for host 10.0.0.1\n{KDM6YWNs}\n".getBytes(StandardCharsets.US_ASCII);
		ref=open("hosts.txt",false);setEof(ref,0);write(ref,lf2);close(ref);
		FileManager68k.ProgramFiles.forget();fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,volumes,names);fm.setRequester("Prog");
		ref=open("hosts.txt",true);
		assertTrue(Arrays.equals(read(ref,lf2.length+8),lf2),"a rewritten LF file reads back with LF in a later session");
		close(ref);
		// ...also when it keeps the new file open and the event loop syncs it meanwhile (lsh appends to known_hosts this way)
		create("open-hosts.txt");
		ref=open("open-hosts.txt",false);write(ref,lf);Thread.sleep(300);fm.syncViews();write(ref,lf2);close(ref);
		FileManager68k.ProgramFiles.forget();fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,volumes,names);fm.setRequester("Prog");
		byte[] both=new byte[lf.length+lf2.length];System.arraycopy(lf,0,both,0,lf.length);System.arraycopy(lf2,0,both,lf.length,lf2.length);
		ref=open("open-hosts.txt",true);
		assertTrue(Arrays.equals(read(ref,both.length+8),both),"an LF file kept open while synced reads back with LF in a later session");
		close(ref);
		Thread.sleep(20);
		Files.write(new File(volume,"hosts.txt").toPath(),"edited\non the host\n".getBytes(StandardCharsets.US_ASCII));
		ref=open("hosts.txt",true);
		assertTrue(Arrays.equals(read(ref,64),"edited\ron the host\r".getBytes(StandardCharsets.US_ASCII)),"once the host changed it, it is a host text file again");
		close(ref);

		// an untyped new file waits for SetFInfo: data stays data, TEXT converts
		create("later");
		ref=open("later",false);write(ref,MacJapaneseEncoder.encodeReplacing("後で\r"));close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"later").toPath()),MacJapaneseEncoder.encodeReplacing("後で\r")),"untyped: left in the program's encoding");
		ref=open("later",false);setPosition(ref,2,0);write(ref,MacJapaneseEncoder.encodeReplacing("追加\r"));close(ref); // appended before the type arrives: still pending
		setFileInfo("later",0x54455854,0x74747874); // 'TEXT' 'ttxt'
		assertEquals("後で\n追加\n",new String(Files.readAllBytes(new File(volume,"later").toPath()),StandardCharsets.UTF_8),"SetFInfo to TEXT converts the new file");
		create("save.tmp");
		ref=open("save.tmp",false);write(ref,MacJapaneseEncoder.encodeReplacing("安全\r"));close(ref);
		rename("save.tmp","safe.txt");
		assertEquals("安全\n",new String(Files.readAllBytes(new File(volume,"safe.txt").toPath()),StandardCharsets.UTF_8),"a safe-save temp renamed to .txt is converted by its new name");
		create("data.txt");
		ref=open("data.txt",false);write(ref,new byte[]{1,2,3,0,(byte)0x82,(byte)0xa0});close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"data.txt").toPath()),new byte[]{1,2,3,0,(byte)0x82,(byte)0xa0}),"binary in a .txt stays binary");

		// the preference off: a new text file keeps the program's encoding
		FileManager68k.utf8TextFiles=false;
		create("classic.txt");
		ref=open("classic.txt",false);write(ref,MacJapaneseEncoder.encodeReplacing("旧式\r"));close(ref);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"classic.txt").toPath()),MacJapaneseEncoder.encodeReplacing("旧式\r")),"preference off: MacJapanese + CR");
		FileManager68k.utf8TextFiles=true;

		// a UTF-8 file the program reads and does not change keeps characters MacJapanese cannot hold
		File emoji=new File(volume,"emoji.txt");
		Files.write(emoji.toPath(),"絵文字😀\n".getBytes(StandardCharsets.UTF_8));
		ref=open("emoji.txt",false);read(ref,64);close(ref);
		assertEquals("絵文字😀\n",new String(Files.readAllBytes(emoji.toPath()),StandardCharsets.UTF_8),"unchanged text is not rewritten");

		// a document kept open: Save = SetEOF 0 + Write + FlushVol reaches the host at once, and the event loop syncs too
		Files.write(memo.toPath(),"最初\n".getBytes(StandardCharsets.UTF_8));
		ref=open("memo.txt",false);
		setEof(ref,0);write(ref,MacJapaneseEncoder.encodeReplacing("保存した\r二行目\r"));
		flushVolume();
		assertEquals("保存した\n二行目\n",new String(Files.readAllBytes(memo.toPath()),StandardCharsets.UTF_8),"FlushVol writes the open document back");
		setPosition(ref,2,0);write(ref,MacJapaneseEncoder.encodeReplacing("三行目\r"));
		Thread.sleep(300);fm.syncViews();
		assertEquals("保存した\n二行目\n三行目\n",new String(Files.readAllBytes(memo.toPath()),StandardCharsets.UTF_8),"the event loop sync writes it back too");
		close(ref);

		// a new document kept open (Save As): once text is in it the host copy is UTF-8, and later writes keep going
		create("fresh.txt");
		ref=open("fresh.txt",false);
		write(ref,MacJapaneseEncoder.encodeReplacing("一枚目\r"));
		flushVolume();
		assertEquals("一枚目\n",new String(Files.readAllBytes(new File(volume,"fresh.txt").toPath()),StandardCharsets.UTF_8),"a new file still open is UTF-8 on the host after FlushVol");
		write(ref,MacJapaneseEncoder.encodeReplacing("二枚目\r"));
		assertEquals(MacJapaneseEncoder.encodeReplacing("一枚目\r二枚目\r").length,getEof(ref),"the program's view of the new file is unchanged");
		close(ref);
		assertEquals("一枚目\n二枚目\n",new String(Files.readAllBytes(new File(volume,"fresh.txt").toPath()),StandardCharsets.UTF_8),"...and complete after Close");
		create("fresh.bin");
		ref=open("fresh.bin",false);write(ref,new byte[]{0,1,2});flushVolume();
		assertTrue(Arrays.equals(Files.readAllBytes(new File(volume,"fresh.bin").toPath()),new byte[]{0,1,2}),"a new binary file is left alone");
		close(ref);

		System.out.println("App68kTextFileTest passed");
	}

	private static void name(String name) throws Exception {byte[] b=name.getBytes(StandardCharsets.US_ASCII);memory.writeByte(NAME,b.length);memory.load(NAME+1,b);}
	private static void call(int trap) throws Exception {cpu.a[0]=PB;fm.handle(cpu,trap);}
	private static int result(){return (short)cpu.d[0];}
	private static void create(String file) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);call(0xa008);assertEquals(0,result(),"Create "+file);}
	private static int open(String file,boolean readOnly) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeByte(PB+27,readOnly?1:3);call(0xa000);assertEquals(0,result(),"Open "+file);return (short)memory.readWord(PB+24);}
	private static void close(int ref) throws Exception {memory.writeWord(PB+24,ref);call(0xa001);assertEquals(0,result(),"Close");}
	private static int getEof(int ref) throws Exception {memory.writeWord(PB+24,ref);call(0xa011);assertEquals(0,result(),"GetEOF");return memory.readLong(PB+28);}
	private static void setPosition(int ref,int mode,int offset) throws Exception {memory.writeWord(PB+24,ref);memory.writeWord(PB+44,mode);memory.writeLong(PB+46,offset);call(0xa044);assertEquals(0,result(),"SetFPos");}
	private static byte[] read(int ref,int count) throws Exception {memory.writeWord(PB+24,ref);memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,count);memory.writeWord(PB+44,1);memory.writeLong(PB+46,0);call(0xa002);int actual=memory.readLong(PB+40);return memory.readBytes(BUFFER,actual);}
	private static void write(int ref,byte[] data) throws Exception {memory.writeWord(PB+24,ref);memory.load(BUFFER,data);memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,data.length);memory.writeWord(PB+44,0);memory.writeLong(PB+46,0);call(0xa003);assertEquals(0,result(),"Write");assertEquals(data.length,memory.readLong(PB+40),"Write count");}
	private static void rename(String from,String to) throws Exception {name(from);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);byte[] b=to.getBytes(StandardCharsets.US_ASCII);memory.writeByte(NAME+64,b.length);memory.load(NAME+65,b);memory.writeLong(PB+28,NAME+64);call(0xa00b);assertEquals(0,result(),"Rename "+from);}
	private static void setEof(int ref,int length) throws Exception {memory.writeWord(PB+24,ref);memory.writeLong(PB+28,length);call(0xa012);assertEquals(0,result(),"SetEOF");}
	private static void flushVolume() throws Exception {memory.writeLong(PB+18,0);memory.writeWord(PB+22,-1);call(0xa013);assertEquals(0,result(),"FlushVol");}
	private static void setFileInfo(String file,int type,int creator) throws Exception {name(file);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,-1);memory.writeWord(PB+28,0);call(0xa00c);assertEquals(0,result(),"GetFInfo "+file);memory.writeLong(PB+32,type);memory.writeLong(PB+36,creator);call(0xa00d);assertEquals(0,result(),"SetFInfo "+file);}
	private static void assertTrue(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	private static void assertEquals(Object expected,Object actual,String message){if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(message+": expected "+expected+" but was "+actual);}
}
