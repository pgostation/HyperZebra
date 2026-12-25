public class SystemVersionTest {
	public static void main(String[] args) throws Exception {
		Result result=TUtil.CallSystemFunction("systemversion",new String[0],null,null,true);
		// one number, as HyperCard writes it (HC J-2.3 on Mac OS 9.2.2 says "9.22"): the System 7.5.5 that externals see
		if(!"7.55".equals(result.theResult))throw new AssertionError("systemversion: "+result.theResult);
		if(Toolbox68k.SYSTEM_VERSION!=0x0755)throw new AssertionError("SysVersion changed");
		// programs see Mac OS 9.2.2 unless the launcher gives them System 7.5.5; stack externals (no program) see 7.5.5
		if(Toolbox68k.MAC_OS_9_VERSION!=0x0922)throw new AssertionError("the standard for programs is Mac OS 9.2.2");
		if(Toolbox68k.systemVersionFor(null)!=0x0755)throw new AssertionError("stack externals see System 7.5.5");
		if(!"Mac OS 9.2.2".equals(Toolbox68k.systemVersionName(0x0922))||!"System 7.5.5".equals(Toolbox68k.systemVersionName(0x0755)))
			throw new AssertionError("version names: "+Toolbox68k.systemVersionName(0x0922)+", "+Toolbox68k.systemVersionName(0x0755));
		// the System file's 'vers' 1 says the version the VM reports
		byte[] vers=SystemResources68k.build(StackTextEncoding.ROMAN,0x0922).get(ResourceFile68k.fourcc("vers"),1).data();
		if(vers[0]!=9||vers[1]!=0x22||(vers[2]&0xff)!=0x80||vers[6]!=5||!"9.2.2".equals(new String(vers,7,5,"US-ASCII")))
			throw new AssertionError("vers 1 of a 9.2.2 System");
		byte[] old=SystemResources68k.build(StackTextEncoding.ROMAN).get(ResourceFile68k.fourcc("vers"),1).data();
		if(old[0]!=7||old[1]!=0x55||!"7.5.5".equals(new String(old,7,5,"US-ASCII")))throw new AssertionError("vers 1 of the 7.5.5 System");
		System.out.println("System version test passed.");
	}
}
