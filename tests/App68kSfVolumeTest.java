import java.io.File;

/**
 * sfIsVolume: the Standard File desktop lists the mounted disks, and while one of them is selected the new-style reply
 * a hook reads says "volume" (sfIsVolume 1, sfIsFolder 0) with the FSSpec (vRefNum, fsRtParID, volume name) - ResEdit
 * and other folder-aware programs otherwise take the disk for a folder or a file. The program calls StandardGetFile;
 * the test goes to the desktop (Cmd-D), where the first row is selected, reads the reply, then cancels.
 */
public class App68kSfVolumeTest {
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.w(0x486d,0xfffc,0xa86e,0xa8fe,0xa912,0xa930,0xa9cc,0x42a7,0xa97b,0xa850);
		// StandardGetFile(nil, -1, nil, &reply at -256(A5))
		a.w(0x42a7,0x3f3c,0xffff,0x42a7,0x486d,0xff00,0x3f3c,0x0006,0xa9ea);
		a.w(0xa9f4);                            // ExitToShell
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		// what test.sh passes, so the test also runs on its own (without them a plain StandardGetFile opens the host's Open panel
		// and waits there, and the launcher window may come up)
		if(System.getProperty("hz68k.standardfile")==null)System.setProperty("hz68k.standardfile","guest");
		if(System.getProperty("hz.launcher")==null)System.setProperty("hz.launcher","false");
		// Cmd-D goes to the home folder's Desktop, which a scratch home (test.sh) does not have yet
		new File(System.getProperty("user.home"),"Desktop").mkdirs();
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File app=new File(dir,"SfVolumeApp");
		ResourceFile68k rf=new ResourceFile68k(app);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,code1()));
		rf.write();
		MacApp68k p=MacApp68k.launch(app,null);
		long deadline=System.currentTimeMillis()+10000;
		while(System.currentTimeMillis()<deadline&&(p.toolbox==null||p.toolbox.windows.order.isEmpty()))Thread.sleep(50);
		if(p.finished||p.toolbox.windows.order.isEmpty())throw new AssertionError("no Standard File dialog: "+p.exitMessage);
		Thread.sleep(1000);
		int reply=p.toolbox.cpu.a[5]-256;
		App68kStandardFileTest.key(p,'d',0x100);                    // Cmd-D: the desktop
		Thread.sleep(500);                                          // the first row, a disk, is selected (as System 7's list)
		M68kMemory m=p.toolbox.memory;
		int isFolder=m.readByte(reply+80),isVolume=m.readByte(reply+81),vRef=(short)m.readWord(reply+6),parID=m.readLong(reply+8);
		byte[] name=m.readBytes(reply+13,m.readByte(reply+12)&0xff);String shown=p.toolbox.encoding.decode(name);
		File first=p.toolbox.files.fileManager.volumes.get(0);
		String expected=p.toolbox.files.fileManager.volumeNameOf(first);
		System.out.println("selected: sfIsFolder "+isFolder+" sfIsVolume "+isVolume+" vRefNum "+vRef+" parID "+parID+" name \""+shown+"\" (expected \""+expected+"\")");
		if(isVolume!=1||isFolder!=0)throw new AssertionError("a selected disk must be sfIsVolume, not sfIsFolder");
		if(parID!=1||!shown.equals(expected))throw new AssertionError("a disk's FSSpec is (vRefNum, fsRtParID 1, volume name)");
		if(vRef!=p.toolbox.files.fileManager.volumeRefNumFor(first))throw new AssertionError("vRefNum of the disk");
		App68kStandardFileTest.key(p,0x1b,0);
		p.thread.join(5000);
		if(!p.finished)throw new AssertionError("did not quit after Cancel: "+p.exitMessage);
		System.out.println("68K Standard File volume test passed.");
		System.exit(0);
	}
}
