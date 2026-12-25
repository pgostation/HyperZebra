import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.List;

/**
 * Documents dropped away from a program (DocumentOpeners): the programs that can open one are found among the launcher's
 * known programs by their bundles' file types, the document's creator and the document history; the program chosen
 * for a file type ("always") comes first, is used without asking and survives a round trip through launcher.properties;
 * an archive with one known expander program is opened in it without asking (when the host's expanders cannot read it:
 * MacArchivesTest); BinHex goes to the StuffIt programs; a system
 * extension is recognised by type or by its INIT resources and installed in the System Folder's Extensions folder (a
 * control panel in Control Panels) with its resource fork. Headless; run with -Dhz.state.dir=<scratch folder>.
 */
public class DocumentOpenersTest {
	static int failures;
	static void check(boolean ok,String what){if(!ok){failures++;System.err.println("FAIL: "+what);}else System.out.println("ok: "+what);}

	static File program(File dir,String name,String signature,String... types) throws Exception {
		File app=App68kCommandQTest.buildApplication(new File(dir,name)).getCanonicalFile();
		ResourceFile68k rf=ResourceFile68k.open(app);
		ByteArrayOutputStream b=new ByteArrayOutputStream();
		for(char c:signature.toCharArray())b.write(c);b.write(0);b.write(0);b.write(0);b.write(0); // version 0, one resource type
		for(char c:"FREF".toCharArray())b.write(c);b.write(0);b.write(types.length-1);
		for(int i=0;i<types.length;i++){b.write(0);b.write(i);b.write(0);b.write(128+i);}
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("BNDL"),128,null,0,b.toByteArray()));
		for(int i=0;i<types.length;i++)rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("FREF"),128+i,null,0,BundleIconTest.fref(types[i],i)));
		rf.write();
		return app;
	}
	static File file(File dir,String name,String type,String creator) throws Exception {
		File f=new File(dir,name);Files.write(f.toPath(),name.getBytes("UTF-8"));
		if(type!=null){byte[] info=new byte[16];for(int i=0;i<4;i++){info[i]=(byte)type.charAt(i);info[4+i]=(byte)creator.charAt(i);}FinderInfo68k.write(f,info);}
		return f;
	}

	public static void main(String[] args) throws Exception {
		if(System.getProperty("hz.state.dir")==null)throw new AssertionError("run with -Dhz.state.dir=<scratch folder>");
		File dir=Files.createTempDirectory("hz-openers").toFile().getCanonicalFile();
		LauncherStore.enabled=true;
		LauncherStore store=LauncherStore.get();
		File writer=program(dir,"Writer","WRTR","APPL","TEXT"),expander=program(dir,"Expander","SIT!","APPL","SIT!","SITD"),packer=program(dir,"Packer","CPCT","APPL","PACT","SIT!"),any=program(dir,"Anything","ANYT","APPL","****");
		store.addToDock(writer);store.recordOpened(expander,LauncherStore.KIND_APP);store.recordOpened(packer,LauncherStore.KIND_APP);store.addToDock(any);
		File letter=file(dir,"letter.txt",null,null),note=file(dir,"note","TEXT","WRTR"),sit=file(dir,"stuff.sit",null,null),cpt=file(dir,"pack.cpt","PACT","CPCT"),hqx=file(dir,"bundle.sit.hqx",null,null),odd=file(dir,"odd.dat","ODDT","ODDC");

		List<File> c=DocumentOpeners.candidates(letter);
		check(c.size()==1&&c.get(0).equals(writer),"a text file (type guessed from the name) goes to the program whose bundle claims TEXT: "+c);
		c=DocumentOpeners.candidates(note);
		check(c.size()==1&&c.get(0).equals(writer),"a TEXT document of creator WRTR: the same program, listed once: "+c);
		c=DocumentOpeners.candidates(cpt);
		check(c.size()==1&&c.get(0).equals(packer),"a Compact Pro archive: the program claiming PACT: "+c);
		c=DocumentOpeners.candidates(sit);
		check(c.size()==2&&c.contains(expander)&&c.contains(packer),"a StuffIt archive: both programs claiming SIT!: "+c);
		check(c.get(0).equals(expander),"the creator's own program comes first: "+c);
		check(DocumentOpeners.obvious(sit)==null,"two candidates: nothing obvious, the user chooses");
		check(DocumentOpeners.obvious(cpt).equals(packer),"one candidate: obvious");
		check(MacArchives.isMacArchive(sit)&&MacArchives.isMacArchive(cpt)&&MacArchives.isMacArchive(hqx)&&!MacArchives.isMacArchive(letter),"archives are told by type or name (.sit .cpt .hqx)");
		File seaStack=new File(dir,"Calendar 1.71-1.sea");Files.write(seaStack.toPath(),new byte[]{0,0,0,0x10,'S','T','A','K',0,0,0,0,0,0,0,0});
		check(!MacArchives.isMacArchive(seaStack)&&MacArchives.isMacArchive(file(dir,"Real.sea",null,null)),"a stack named like an archive (header STAK) is no archive");
		c=DocumentOpeners.candidates(hqx);
		check(c.size()==3&&c.contains(expander)&&c.contains(packer)&&c.get(2).equals(writer),"BinHex (a TEXT file) goes to the programs that open StuffIt archives first, the text editor last: "+c);
		// an archive goes to its one expander without asking, even though text editors are candidates for a BinHex file too
		check(DocumentOpeners.expanderFor(hqx)==null,"BinHex with two expanders: the user chooses ("+DocumentOpeners.expanderFor(hqx)+")");
		check(packer.equals(DocumentOpeners.expanderFor(cpt)),"the one expander of an archive is taken without asking");
		check(DocumentOpeners.expanderFor(letter)==null,"a text editor is no expander");
		c=DocumentOpeners.candidates(odd);
		check(c.size()==1&&c.get(0).equals(any),"a type nobody claims falls back to the program that claims any file: "+c);

		// the document history: the program that opened the document last comes first
		store.recordDocument(packer,sit);
		c=DocumentOpeners.candidates(sit);
		check(c.get(0).equals(packer)&&c.size()==2,"the program that opened the document last comes first: "+c);

		// "always open this kind of file with": first, obvious, and kept in the file
		store.setOpenerFor(ResourceFile68k.fourcc("SIT!"),expander);
		check(DocumentOpeners.obvious(sit).equals(expander),"the program chosen for the type is used without asking");
		check(DocumentOpeners.candidates(sit).get(0).equals(expander),"and heads the list");
		LauncherStore again=new LauncherStore(new File(AppPaths.stateDirectory(),"launcher.properties"));again.load();
		check(expander.getCanonicalFile().equals(again.openerFor(ResourceFile68k.fourcc("SIT!"))),"the choice survives a round trip through launcher.properties");
		store.setOpenerFor(ResourceFile68k.fourcc("SIT!"),null);
		check(DocumentOpeners.obvious(sit)==null,"the choice can be forgotten");
		check(DocumentOpeners.knownPrograms(store).size()==4,"the known programs: dock, history, openers: "+DocumentOpeners.knownPrograms(store));

		// system extensions
		File init=new File(dir,"Nifty Extension");Files.write(init.toPath(),new byte[0]);
		ResourceFile68k rf=new ResourceFile68k(init);rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("INIT"),128,null,0,new byte[]{0x4e,0x75}));rf.write();
		check(Extensions68k.isExtensionFile(init),"a file with INIT code and no CODE segments is an extension");
		check(!Extensions68k.isExtensionFile(writer),"a program is not");
		File typed=file(dir,"Typed Extension","INIT","abcd");
		check(Extensions68k.isExtensionFile(typed),"a file of type INIT is an extension");
		File cdev=file(dir,"Panel","cdev","abcd");
		check(Extensions68k.isExtensionFile(cdev),"a control panel counts");
		File system=new File(dir,"System Folder");
		File installed=Extensions68k.install(init,system);
		check(installed.equals(new File(new File(system,"Extensions"),"Nifty Extension"))&&installed.isFile(),"the extension is copied into Extensions: "+installed);
		check(!ResourceFile68k.open(installed).ofType(ResourceFile68k.fourcc("INIT")).isEmpty(),"with its resource fork");
		try{Extensions68k.install(typed,system);check(false,"a typed file without a resource fork cannot be installed");}catch(java.io.IOException e){check(true,"a typed file without a resource fork cannot be installed: "+e.getMessage());}
		ResourceFile68k crf=new ResourceFile68k(cdev);crf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cdev"),-4064,null,0,new byte[]{0x4e,0x75}));crf.write();
		check(Extensions68k.install(cdev,system).getParentFile().getName().equals("Control Panels"),"a control panel goes to Control Panels");

		// Kaleidoscope schemes: type 'Colr' creator 'Acid', installed into Apple Menu Items/Kaleidoscope Schemes
		File scheme=file(dir,"Fancy Scheme","Colr","Acid");
		ResourceFile68k srf=new ResourceFile68k(scheme);srf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("cinf"),-10240,null,0,new byte[8]));srf.write();
		check(KaleidoscopeScheme68k.isSchemeFile(scheme)&&!Extensions68k.isExtensionFile(scheme),"a Kaleidoscope scheme is recognised (and is no extension)");
		check(!KaleidoscopeScheme68k.isSchemeFile(file(dir,"Other Colr","Colr","abcd")),"a 'Colr' file of another creator is not a scheme");
		File download=new File(dir,"Fancy Download");download.mkdirs();
		Files.copy(scheme.toPath(),new File(download,"Fancy Scheme").toPath());FinderInfo68k.write(new File(download,"Fancy Scheme"),FinderInfo68k.read(scheme));
		Files.write(new File(download,"Read Me").toPath(),new byte[]{'h','i'});
		check(KaleidoscopeScheme68k.schemesIn(download).size()==1&&KaleidoscopeScheme68k.schemesIn(dir).contains(scheme),"a folder's schemes are found: "+KaleidoscopeScheme68k.schemesIn(download));
		File schemeInstalled=KaleidoscopeScheme68k.install(scheme,system);
		check(schemeInstalled.equals(new File(new File(new File(system,"Apple Menu Items"),"Kaleidoscope Schemes"),"Fancy Scheme"))&&KaleidoscopeScheme68k.isSchemeFile(schemeInstalled),"the scheme is copied into Apple Menu Items/Kaleidoscope Schemes: "+schemeInstalled);
		check(ResourceFile68k.open(schemeInstalled).get(ResourceFile68k.fourcc("cinf"),-10240)!=null,"with its resource fork");
		// opening it: the preferences name it, whatever else they hold stays
		File prefs=new File(new File(system,"Preferences"),"Kaleidoscope Preferences");
		KaleidoscopeScheme68k.select(schemeInstalled,system);
		byte[] prefsInfo=FinderInfo68k.read(prefs);
		check(prefs.isFile()&&new String(prefsInfo,0,8,"ISO-8859-1").equals("prefAcid"),"missing preferences are made");
		String aliasHost=new String(ResourceFile68k.open(prefs).get(ResourceFile68k.fourcc("alis"),128).data(),"ISO-8859-1");
		check(aliasHost.contains("Fancy Scheme"),"the alias names the scheme");
		ResourceFile68k prefsFile=ResourceFile68k.open(prefs);prefsFile.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("Acid"),128,null,0,new byte[46]));prefsFile.write();
		KaleidoscopeScheme68k.select(scheme,system);
		ResourceFile68k prefsAgain=ResourceFile68k.open(prefs);
		check(new String(prefsAgain.get(ResourceFile68k.fourcc("alis"),128).data(),"ISO-8859-1").contains(scheme.getAbsolutePath()),"choosing another scheme replaces the alias");
		check(prefsAgain.get(ResourceFile68k.fourcc("Acid"),128).data().length==46,"the panel's settings stay");

		// BinHex: a program in BinHex decodes to a MacBinary program (CRCs checked); a corrupted one is refused
		{byte[] dataFork=new byte[200],rsrcFork=new byte[700];for(int i=0;i<dataFork.length;i++)dataFork[i]=(byte)(i*5+3);for(int i=0;i<rsrcFork.length;i++)rsrcFork[i]=(byte)(i*11+(i>>2));
			StringBuilder text=new StringBuilder("(This file must be converted with BinHex 4.0)\n\n");
			for(String line:binHexLines("Packer",ResourceFile68k.fourcc("APPL"),ResourceFile68k.fourcc("CPCT"),dataFork,rsrcFork))text.append(line).append('\n');
			File hqxFile=new File(dir,"Packer.sea.hqx");Files.write(hqxFile.toPath(),text.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
			check(BinHex.looksLikeBinHex(hqxFile)&&!BinHex.looksLikeBinHex(sit),"a .hqx file is recognised as BinHex");
			File out=new File(dir,"hqx");out.mkdirs();
			File decoded=BinHex.decodeToMacBinary(hqxFile,out);
			ResourceFile68k.MacBinary mb=ResourceFile68k.MacBinary.read(decoded);
			check(mb!=null&&mb.type==ResourceFile68k.fourcc("APPL")&&java.util.Arrays.equals(mb.resourceFork,rsrcFork),"BinHex decodes to a MacBinary program: "+decoded.getName()+" "+ResourceFile68k.typeName(mb==null?0:mb.type));
			byte[] corrupt=Files.readAllBytes(hqxFile.toPath());int at=corrupt.length*2/3;corrupt[at]=(byte)(corrupt[at]=='A'?'B':'A');
			File bad=new File(dir,"bad.hqx");Files.write(bad.toPath(),corrupt);
			try{BinHex.decode(bad);check(false,"a corrupted BinHex file is refused");}catch(java.io.IOException e){check(e.getMessage().contains("CRC")||e.getMessage().contains("bad BinHex"),"a corrupted BinHex file is refused: "+e.getMessage());}
		}

		// BinHex posted in parts: mail headers and separator lines between the pieces are not part of the data
		{byte[] dataFork=new byte[300],rsrcFork=new byte[1000];for(int i=0;i<dataFork.length;i++)dataFork[i]=(byte)(i*7+1);for(int i=0;i<rsrcFork.length;i++)rsrcFork[i]=(byte)(i*13+(i>>3));
			String[] lines=binHexLines("Parts",ResourceFile68k.fourcc("APPL"),ResourceFile68k.fourcc("PRTS"),dataFork,rsrcFork);
			StringBuilder posted=new StringBuilder("Subject: Parts (1 of 2)\n\n(This file must be converted with BinHex 4.0)\n\n");
			for(int i=0;i<lines.length;i++){posted.append(lines[i]).append('\n');
				if(i==lines.length/2)posted.append("--- end of part 1 ---\n---\n\nRelay-Version: version B 2.10 5/3/83; site utzoo.UUCP\nSubject: Parts (2 of 2)\nLines: 404\n\n");}
			File parts=new File(dir,"parts.hqx");Files.write(parts.toPath(),posted.toString().getBytes(java.nio.charset.StandardCharsets.ISO_8859_1));
			ResourceFile68k.MacBinary mb=BinHex.decode(parts);
			check(java.util.Arrays.equals(mb.dataFork,dataFork)&&java.util.Arrays.equals(mb.resourceFork,rsrcFork)&&"Parts".equals(mb.name),"a BinHex file posted in parts decodes with its headers and separators left out");}

		// the host expander an archive goes to (MacArchives): jLHA for LHA by type, name or header, Peeler for the rest
		File kits=new File(dir,"kits");kits.mkdirs();
		MacArchives.Tool peeler=MacArchives.Tool.PEELER,jlha=MacArchives.Tool.JLHA;
		check(MacArchives.toolFor(file(kits,"a","SIT5","SIT!"))==peeler,"a 'SIT5' file goes to Peeler");
		check(MacArchives.toolFor(file(kits,"b","PACT","CPCT"))==peeler,"a 'PACT' file goes to Peeler");
		check(MacArchives.toolFor(file(kits,"c","LHA ","LARC"))==jlha,"an 'LHA ' file goes to jLHA");
		check(MacArchives.toolFor(file(kits,"e.lzh",null,null))==jlha,"an .lzh file with no type goes to jLHA");
		check(MacArchives.toolFor(file(kits,"f.cpt.bin",null,null))==peeler,"a .cpt.bin file goes to Peeler");
		check(MacArchives.toolFor(file(kits,"g.hqx",null,null))==peeler,"BinHex goes to Peeler");
		File lha=new File(kits,"download");Files.write(lha.toPath(),new byte[]{0x2a,0x11,'-','l','h','5','-',0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0,0});
		check(MacArchives.toolFor(lha)==jlha,"an LHA header (\"-lh5-\") with no name or type goes to jLHA");
		check(MacArchives.toolFor(file(kits,"h.dat",null,null))==null,"a file in no archive format goes to neither");

		if(failures>0){System.err.println(failures+" failure(s)");System.exit(1);}
		System.out.println("DocumentOpenersTest passed");
	}
	/** BinHex 4.0 lines (64 characters, the last one ending in a colon) of a file: no run-length packing except the 0x90 escape. */
	static String[] binHexLines(String name,int type,int creator,byte[] data,byte[] rsrc){
		java.io.ByteArrayOutputStream h=new java.io.ByteArrayOutputStream();byte[] n=name.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);
		h.write(n.length);h.write(n,0,n.length);h.write(0);
		for(int v:new int[]{type,creator})for(int k=24;k>=0;k-=8)h.write(v>>>k);
		h.write(0);h.write(0);for(int v:new int[]{data.length,rsrc.length})for(int k=24;k>=0;k-=8)h.write(v>>>k);
		java.io.ByteArrayOutputStream all=new java.io.ByteArrayOutputStream();byte[] header=h.toByteArray();
		for(byte[] part:new byte[][]{header,data,rsrc}){all.write(part,0,part.length);int crc=BinHex.crc(part,0,part.length);all.write(crc>>8);all.write(crc);}
		java.io.ByteArrayOutputStream packed=new java.io.ByteArrayOutputStream();for(byte b:all.toByteArray()){packed.write(b);if((b&0xff)==0x90)packed.write(0);}
		String alphabet="!\"#$%&'()*+,-012345689@ABCDEFGHIJKLMNPQRSTUVXYZ[`abcdefhijklmpqr";StringBuilder text=new StringBuilder(":");
		byte[] p=packed.toByteArray();int acc=0,bits=0;for(byte b:p){acc=(acc<<8)|(b&0xff);bits+=8;while(bits>=6){bits-=6;text.append(alphabet.charAt((acc>>>bits)&63));}}
		if(bits>0)text.append(alphabet.charAt((acc<<(6-bits))&63));text.append(':');
		java.util.List<String> lines=new java.util.ArrayList<String>();for(int i=0;i<text.length();i+=64)lines.add(text.substring(i,Math.min(text.length(),i+64)));
		return lines.toArray(new String[0]);
	}
}
