import java.io.File;

/**
 * SFPPutFile with an old-style dialog hook: the SFReply's fName follows the name being typed, so a hook that looks at
 * reply.fName (PageMaker 6's installer checks the folder it is about to create there) sees what the user typed, and
 * Cancel leaves fName as it was (the installer's own Install button ends the dialog as Cancel and reads the name after).
 */
public class App68kSFPutReplyTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// SFPPutFile(where, prompt, "Abc", hook, &reply at -$100(a5), -3999, nil)
		a.w(0x2f3c,0x0064,0x0064);a.peaPc("prompt");a.peaPc("name");a.peaPc("hook");a.w(0x486d,0xff00,0x3f3c,0xf061,0x42a7,0x3f3c,0x0003,0xa9ea);
		a.w(0xa9f4);                            // ExitToShell
		// pascal short hook(short item, DialogPtr): copies the first four bytes of reply.fName to -$180(a5) on every call
		a.label("hook");a.w(0x2b6d,0xff0a,0xfe80,0x3f6f,0x0008,0x000a,0x205f,0x5c4f,0x4ed0);
		a.label("prompt");a.pstr("Name:");
		a.label("name");a.pstr("Abc");
		return a.assemble();
	}

	static File build(File file) throws Exception {
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();return file;
	}

	static int saveHilite(MacApp68k p,int control) throws Exception {return p.toolbox.memory.readByte(p.toolbox.memory.readLong(control)+17);}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=build(new File(dir,"SFPutReplyApp"));
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished)throw new AssertionError("exited early: "+p.exitMessage);
		Thread.sleep(1000);
		int seen=p.toolbox.cpu.a[5]-0x180;
		if(p.toolbox.memory.readLong(seen)!=(3<<24|'A'<<16|'b'<<8|'c'))
			throw new AssertionError(String.format("the first hook call did not see the default name in reply.fName: $%08X",p.toolbox.memory.readLong(seen)));
		// the default name is selected: typing replaces it, and the hook (called with the edit item) sees the new name
		p.toolbox.events.postKey(3,0,'Q',0);Thread.sleep(40);p.toolbox.events.postKey(4,0,'Q',0);Thread.sleep(800);
		int got=p.toolbox.memory.readLong(seen)>>>16;
		if(got!=(1<<8|'Q')){System.err.println(String.format("reply.fName seen by the hook: $%08X",p.toolbox.memory.readLong(seen)));
			throw new AssertionError("the hook did not see the typed name in reply.fName");}
		// the package's SetUpButtons: Save is dimmed while the name is empty and enabled again with a name (Word 5.1's hook dims
		// it on its first call and leaves enabling it to the package)
		int window=p.toolbox.dialogs.dialogs.keySet().iterator().next();int save=p.toolbox.dialogs.item(window,1).handle;
		if(saveHilite(p,save)!=0)throw new AssertionError("Save is dimmed with a name typed");
		p.toolbox.events.postKey(3,0,0x08,0);Thread.sleep(40);p.toolbox.events.postKey(4,0,0x08,0);Thread.sleep(800);
		if(saveHilite(p,save)!=255)throw new AssertionError("Save is not dimmed with the name field empty: "+saveHilite(p,save));
		p.toolbox.events.postKey(3,0,'Q',0);Thread.sleep(40);p.toolbox.events.postKey(4,0,'Q',0);Thread.sleep(800);
		if(saveHilite(p,save)!=0)throw new AssertionError("Save stays dimmed after typing a name again");
		p.toolbox.events.postKey(3,0,0x1b,0);Thread.sleep(40);p.toolbox.events.postKey(4,0,0x1b,0);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after Cancel: "+p.exitMessage);
		// Cancel clears only reply.good: the installer then reads the folder name it asked for from reply.fName
		int reply=p.toolbox.cpu.a[5]-0x100;
		if(p.toolbox.memory.readByte(reply)!=0)throw new AssertionError("Cancel left reply.good set");
		if(p.toolbox.memory.readByte(reply+10)!=1||p.toolbox.memory.readByte(reply+11)!='Q')throw new AssertionError("Cancel cleared reply.fName");
		System.out.println("68K SFPPutFile reply test passed.");
		System.exit(0);
	}
}
