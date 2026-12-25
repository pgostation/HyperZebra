/**
 * StdCLib's file streams (PpcStdio) called as a PowerPC program calls them: fopen modes, fread/fwrite, fseek/ftell,
 * fgets, ungetc, the getc macro's _filbuf, the _flag bits the feof/ferror macros read, remove and rename; and
 * SndNewChannel keeping the userInfo of a channel record the program passes in (SDL's Sound Manager audio, Maelstrom).
 */
public final class PpcStdioTest {
	private PpcStdioTest(){}

	static int call(PpcCarbonHarness h,String name,int... args) throws Exception {return h.rt.cpu.call(h.rt.nativeSymbol("StdCLib",name,Pef.CLASS_TVECTOR,false),args,null);}

	static void streams(PpcCarbonHarness h) throws Exception {
		int iob=h.rt.nativeSymbol("StdCLib","_iob",Pef.CLASS_DATA,false);
		String name=":hz stdio test";
		call(h,"remove",h.cstr(name));
		h.eq("fopen r of a missing file",0,call(h,"fopen",h.cstr(name),h.cstr("rb")));
		int f=call(h,"fopen",h.cstr(name),h.cstr("wb"));
		h.check("fopen wb",f!=0);
		h.check("the FILE is in _iob after the standard streams",f>=iob+3*PpcStdio.FILE_SIZE&&f<iob+PpcStdio.NFILE*PpcStdio.FILE_SIZE);
		h.eq("_flag _IOWRT",0x02,h.readWord(f+18));
		h.eq("fputs",0,call(h,"fputs",h.cstr("Hello\rWorld\r"),f));
		h.eq("fprintf",5,call(h,"fprintf",f,h.cstr("%d-%s"),12,h.cstr("ab")));
		int buf=h.alloc(64);h.memory.load(buf,new byte[]{1,2,3,4});
		h.eq("fwrite counts items",2,call(h,"fwrite",buf,2,2,f));
		h.eq("ftell after writes",21,call(h,"ftell",f));
		h.eq("fread on a write-only stream",0,call(h,"fread",buf,1,1,f));
		h.check("ferror after it",(h.readWord(f+18)&0x20)!=0);
		call(h,"clearerr",f);
		h.eq("fclose",0,call(h,"fclose",f));
		h.eq("fclose frees the block",0,h.readWord(f+18));

		f=call(h,"fopen",h.cstr(name),h.cstr("rb"));
		h.check("fopen rb",f!=0);
		h.eq("fgets stops after CR",buf,call(h,"fgets",buf,64,f));h.eq("first line","Hello\r",h.readC(buf));
		h.eq("getc macro: _filbuf",'W',call(h,"_filbuf",f));
		h.eq("_cnt kept at 0",0,h.readLong(f));
		h.eq("ungetc",'W',call(h,"ungetc",'W',f));
		h.eq("ftell counts the pushed-back char",6,call(h,"ftell",f));
		h.eq("fgetc after ungetc",'W',call(h,"fgetc",f));
		h.eq("fseek SEEK_END",0,call(h,"fseek",f,-4,2));
		h.eq("fread items",4,call(h,"fread",buf,1,8,f));
		h.eq("bytes",0x01020304,h.readLong(buf));
		h.check("feof bit",(h.readWord(f+18)&0x10)!=0);
		h.eq("fgetc at the end",-1,call(h,"fgetc",f));
		call(h,"rewind",f);
		h.eq("rewind clears EOF",0,h.readWord(f+18)&0x10);
		h.eq("fseek SEEK_CUR",0,call(h,"fseek",f,12,1));
		h.eq("fread whole items only",2,call(h,"fread",buf,2,2,f));h.eq("text","12-a",new String(h.memory.readBytes(buf,4),"ISO-8859-1"));
		h.eq("fclose",0,call(h,"fclose",f));

		f=call(h,"fopen",h.cstr(name),h.cstr("ab"));
		call(h,"fputc",'!',f);call(h,"fclose",f);
		f=call(h,"fopen",h.cstr(name),h.cstr("r+b"));
		h.eq("r+ flags",0x83,h.readWord(f+18));
		call(h,"fseek",f,0,2);h.eq("append wrote at the end",22,call(h,"ftell",f));
		call(h,"fseek",f,0,0);call(h,"fputc",'J',f);call(h,"fseek",f,0,0);
		h.eq("r+ overwrote in place",'J',call(h,"fgetc",f));
		call(h,"fclose",f);

		f=call(h,"fopen",h.cstr(name),h.cstr("w"));
		h.eq("w truncates",0,call(h,"fseek",f,0,2));h.eq("empty",0,call(h,"ftell",f));
		call(h,"fclose",f);

		String other=":hz stdio test 2";call(h,"remove",h.cstr(other));
		h.eq("rename",0,call(h,"rename",h.cstr(name),h.cstr(other)));
		h.eq("old name gone",0,call(h,"fopen",h.cstr(name),h.cstr("r")));
		h.eq("remove",0,call(h,"remove",h.cstr(other)));
		h.eq("remove a missing file",-1,call(h,"remove",h.cstr(other)));

		int out=iob+PpcStdio.FILE_SIZE;
		h.eq("freopen keeps stdout",out,call(h,"freopen",h.cstr("stdout.txt"),h.cstr("w"),out));
		h.eq("fputs to stdout",0,call(h,"fputs",h.cstr(""),out));
	}

	/** MPW's own parts of StdCLib that MPW Shell 3.5's PowerPC code uses: fcntl.h descriptors, IntEnv.h path utilities, __p_CType. */
	static void mpw(PpcCarbonHarness h) throws Exception {
		String name=":hz mpw test";call(h,"remove",h.cstr(name));
		h.eq("open O_RDONLY of a missing file",-1,call(h,"open",h.cstr(name),0));
		int fd=call(h,"open",h.cstr(name),0x301); // O_WRONLY|O_CREAT|O_TRUNC
		h.check("open creates: a descriptor above the standard ones",fd>=3);
		int f=call(h,"fdopen",fd,h.cstr("w"));h.check("fdopen",f!=0);
		h.eq("fputs through it",0,call(h,"fputs",h.cstr("line\r"),f));
		int ref=h.alloc(4);h.eq("ioctl FIOREFNUM",0,call(h,"ioctl",fd,0x6605,ref));h.check("a refNum",(short)h.readWord(ref)!=0);
		h.eq("ioctl FIOINTERACTIVE on a file",-1,call(h,"ioctl",fd,0x6602,0));
		h.eq("close",0,call(h,"close",fd));
		h.eq("O_CREAT|O_EXCL on an existing file",-1,call(h,"open",h.cstr(name),0x501));
		fd=call(h,"open",h.cstr(name),0);f=call(h,"fdopen",fd,h.cstr("r"));int buf=h.alloc(64);
		h.eq("read back",buf,call(h,"fgets",buf,64,f));h.eq("contents","line\r",h.readC(buf));call(h,"close",fd);
		// MakeResolvedPath(volume, directory, path, resolveLeafAlias, buffer, &isFolder, &hadAlias, &leafIsAlias)
		int path=h.alloc(64);byte[] n=name.getBytes("ISO-8859-1");h.memory.writeByte(path,n.length);h.memory.load(path+1,n);
		int flags=h.alloc(4),full=h.alloc(256); // a full pathname: the temp folder's can be longer than 64 bytes
		h.eq("MakeResolvedPath",0,call(h,"MakeResolvedPath",0,0,path,1,full,flags,flags+1,flags+2));
		h.check("a full pathname ending in the name: "+h.readC(full),h.readC(full).endsWith(":hz mpw test")&&h.readC(full).indexOf(':')>0);
		h.eq("not a folder",0,h.memory.readByte(flags));
		int spec=h.alloc(80);
		h.eq("unlink",0,call(h,"unlink",h.cstr(name)));
		h.eq("MakeResolvedFSSpec of a missing file: fnfErr",-43,call(h,"MakeResolvedFSSpec",0,0,path,spec,flags,flags+1,flags+2));
		h.eq("the FSSpec still names it",n.length-1,h.memory.readByte(spec+6));
		// ctype.h: __p_CType points at the table; _BLA $40, _HEX $80
		int table=h.readLong(h.rt.nativeSymbol("StdCLib","__p_CType",Pef.CLASS_DATA,false));
		h.eq("isupper('A')",1,h.memory.readByte(table+'A')&1);h.eq("space is _WSP|_BLA",0x48,h.memory.readByte(table+' ')&0x48);
		h.eq("'f' is _LOW|_HEX",0x82,h.memory.readByte(table+'f')&0x82);
	}

	static void soundChannel(PpcCarbonHarness h) throws Exception {
		int chan=h.alloc(36+128*8),ptr=h.alloc(4);
		h.memory.writeLong(chan+12,0x12345678);h.memory.writeWord(chan+30,128);h.memory.writeLong(ptr,chan);
		h.eq("SndNewChannel",0,h.call("SndNewChannel",ptr,5,0,0));
		h.eq("the program's record is used",chan,h.readLong(ptr));
		h.eq("userInfo kept",0x12345678,h.readLong(chan+12));
		h.eq("SndDisposeChannel",0,h.call("SndDisposeChannel",chan,1));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("Stdio",PpcStdioTest::streams);
		PpcCarbonHarness.run("MPW StdCLib",PpcStdioTest::mpw);
		PpcCarbonHarness.run("SndNewChannel",PpcStdioTest::soundChannel);
		System.exit(0);
	}
}
