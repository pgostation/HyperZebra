/**
 * GetMemFragment / FragPrepare on a block that is no PEF container answer cfragFragmentFormatErr (-2806) as the Code Fragment
 * Manager does, instead of stopping the program: StuffIt InstallerMaker's installers (Aladdin Expander 5.5, QuarkXPress 3.31's
 * Apple Installer) offer a 'fat' code resource - a routine descriptor first, the PEF 32 bytes in - to GetMemFragment, and go on
 * with their 68K code after the error.
 */
public final class PpcMemFragmentTest {
	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("MemFragment",PpcMemFragmentTest::memFragment);
	}
	private static void memFragment(PpcCarbonHarness h) throws Exception {
		int block=h.alloc(256);
		h.memory.writeWord(block,0xaafe);h.memory.writeByte(block+2,7); // a routine descriptor, not a container
		int conn=h.alloc(4),main=h.alloc(4);
		int err=h.rt.libraries.invoke("GetMemFragment",block,256,h.pstr("Fat"),1,conn,main,0);
		h.eq("GetMemFragment on a routine descriptor: cfragFragmentFormatErr",-2806,(short)err);
		h.eq("no connection was made",0,h.readLong(conn));
		int locator=h.alloc(16);h.memory.writeLong(locator,0);h.memory.writeLong(locator+4,block);h.memory.writeLong(locator+8,256); // {memory, address, length}
		err=h.rt.libraries.invoke("FragPrepare",0,locator,h.pstr("Fat"),0,0,conn,main,0);
		h.eq("FragPrepare on it: cfragFragmentFormatErr",-2806,(short)err);
	}
}
