import java.io.File;
import java.util.concurrent.CountDownLatch;

/**
 * A program that relinks the resource maps itself (HyperCard's "start using" puts a stack's map just below the current
 * stack's, mNext at map+16) changes the search order: GetResource follows the links from CurMap, as the ROM does.
 */
public class App68kMapChainTest {
	static final int TOP_MAP_HNDL=0x0a50,SYS_MAP_HNDL=0x0a54,TEST=ResourceFile68k.fourcc("TEST");

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-mapchain-test");dir.mkdirs();
		File app=App68kSmokeTest.buildApplication(new File(dir,"HelloApp"));
		final File home=resourceFile(new File(dir,"Home"),1),tool=resourceFile(new File(dir,"Tool"),2),lib=resourceFile(new File(dir,"Lib"),3),other=resourceFile(new File(dir,"Other"),4),scheme=resourceFile(new File(dir,"Scheme"),5),msLib=resourceFile(new File(dir,"MS Lib"),6),prefs=resourceFile(new File(dir,"Prefs"),7),under=resourceFile(new File(dir,"Under"),8),later=resourceFile(new File(dir,"Later"),9);
		final MacApp68k p=MacApp68k.launch(app,null);
		while(p.toolbox==null||p.toolbox.windows.order.isEmpty())Thread.sleep(50);
		final CountDownLatch done=new CountDownLatch(1);final String[] result=new String[1];
		p.toolbox.later(new Runnable(){public void run(){try{
			M68kMemory m=p.memory;M68kCpu cpu=p.cpu;Toolbox68k tb=p.toolbox;ResourceManager68k rm=tb.resources;
			int homeRef=rm.openFile(home),toolRef=rm.openFile(tool); // Tool opened last: the top map
			rm.useResFile(homeRef);
			if(getResource(tb,cpu,m,2)!=0)throw new AssertionError("Tool (opened later) is above Home: not searched from Home");
			// relink like HyperCard: Home on top, then Tool, then the rest of the chain
			int toolMap=m.readLong(TOP_MAP_HNDL),homeMap=m.readLong(m.readLong(toolMap)+16),rest=m.readLong(m.readLong(homeMap)+16);
			m.writeLong(TOP_MAP_HNDL,homeMap);m.writeLong(m.readLong(homeMap)+16,toolMap);m.writeLong(m.readLong(toolMap)+16,rest);
			if(getResource(tb,cpu,m,2)==0)throw new AssertionError("Tool relinked below Home is searched from Home");
			if(getResource(tb,cpu,m,1)==0)throw new AssertionError("Home's own resource");
			rm.useResFile(toolRef);
			if(getResource(tb,cpu,m,1)!=0)throw new AssertionError("Home relinked above Tool is not searched from Tool");
			if(m.readLong(TOP_MAP_HNDL)!=homeMap)throw new AssertionError("the program's chain survives");
			// a code fragment's library resources (OpenDocLib's InitCFragResources): open the file, take its map out of the
			// chain (TopMapHndl = its mNext, mNext = 0) and link it on top only while reading its own resources
			int libRef=rm.openFile(lib,1);int libMap=m.readLong(TOP_MAP_HNDL);
			rm.useResFile(toolRef);m.writeLong(TOP_MAP_HNDL,m.readLong(m.readLong(libMap)+16));m.writeLong(m.readLong(libMap)+16,0);
			if(getResource(tb,cpu,m,3)!=0)throw new AssertionError("an unlinked map is not searched"); // (a trap: the Resource Manager sees the program's chain)
			int otherRef=rm.openFile(other); // the top map, current
			if(m.readLong(m.readLong(libMap)+16)!=0)throw new AssertionError("opening another file leaves the unlinked map out (mNext 0)");
			for(int h=m.readLong(TOP_MAP_HNDL);h!=0;h=m.readLong(m.readLong(h)+16))if(h==libMap)throw new AssertionError("the unlinked map stays out of the chain");
			if(getResource(tb,cpu,m,3)!=0)throw new AssertionError("an unlinked map is not searched from the top of the chain");
			if(getResource(tb,cpu,m,4)==0)throw new AssertionError("Other's own resource");
			m.writeLong(m.readLong(libMap)+16,m.readLong(TOP_MAP_HNDL));m.writeLong(TOP_MAP_HNDL,libMap);rm.useResFile(libRef); // begin using
			if(getResource(tb,cpu,m,3)==0)throw new AssertionError("linked on top again: its own resource");
			if(getResource(tb,cpu,m,4)==0)throw new AssertionError("linked on top again: the chain below it is searched");
			m.writeLong(TOP_MAP_HNDL,m.readLong(m.readLong(libMap)+16));m.writeLong(m.readLong(libMap)+16,0);rm.useResFile(otherRef); // end using
			if(getResource(tb,cpu,m,3)!=0)throw new AssertionError("unlinked again: not searched");
			// Cyberdog opens its editors file again: a fresh path whose map is on top of the chain
			int again=rm.openFile(lib);
			if(again==libRef)throw new AssertionError("an unlinked file opened again gets a path of its own");
			if(m.readLong(TOP_MAP_HNDL)==libMap)throw new AssertionError("with a map of its own");
			if(getResource(tb,cpu,m,3)==0||getResource(tb,cpu,m,4)==0)throw new AssertionError("the new path's map is on top of the chain");
			// Kaleidoscope's INIT copies its scheme file's map into the system heap (HandToHand), disposes the original and
			// links the copy in its place: the copy is the file's map from then on, the freed block is never written again
			int schemeRef=rm.openFile(scheme);int original=m.readLong(TOP_MAP_HNDL);
			int copy=tb.api.createHandle(tb.api.handleContents(original));
			m.writeLong(TOP_MAP_HNDL,copy);tb.api.disposeHandleAndFree(original);
			int reuse=tb.api.createHandle(new byte[64]);int reuseData=m.readLong(reuse);for(int i=0;i<64;i++)m.writeByte(reuseData+i,0x5a);
			rm.useResFile(schemeRef);
			int got=getResource(tb,cpu,m,5);
			if(got==0||m.readByte(m.readLong(got))!=5)throw new AssertionError("the scheme's resource through the copied map");
			for(int i=0;i<64;i++)if(m.readByte(reuseData+i)!=0x5a)throw new AssertionError("a block allocated where the disposed map was is left alone");
			boolean entry=false;int cmap=m.readLong(copy);for(int i=0;i+4<=tb.api.handleSize(copy);i+=2)if(m.readLong(cmap+i)==got)entry=true;
			if(!entry)throw new AssertionError("the resource's Handle is recorded in the copy");
			// Microsoft Internet Library opens its own file, puts TopMapHndl back (LMSetTopMapHndl: the map stays out of the
			// chain, its mNext still set) and opens the next file through FSpOpenResFile with no resource trap in between:
			// closing that one hands the current file to the old top, not to the unlinked map
			int saved=rm.currentRefNum(),oldTop=m.readLong(TOP_MAP_HNDL);
			int msRef=rm.openFile(msLib,1);int msMap=m.readLong(TOP_MAP_HNDL);
			rm.useResFile(saved);m.writeLong(TOP_MAP_HNDL,oldTop);
			int prefsRef=rm.openFile(prefs,1);
			for(int h=m.readLong(TOP_MAP_HNDL);h!=0;h=m.readLong(m.readLong(h)+16))if(h==msMap)throw new AssertionError("a map put out by TopMapHndl stays out when the next file opens");
			rm.closeResFile(prefsRef);
			if(rm.currentRefNum()!=saved)throw new AssertionError("closing the next file makes the old top current, not the unlinked map ("+rm.currentRefNum()+", unlinked "+msRef+")");
			if(getResource(tb,cpu,m,6)!=0)throw new AssertionError("the unlinked map is not searched");
			// ... and links that copy under the System file's map (the System map's mNext): the scheme engine reads its cicns
			// and 'wnd#'s with UseResFile(0), the System file and what hangs below it
			rm.openFile(under);int underMap=m.readLong(TOP_MAP_HNDL),sysMap=m.readLong(SYS_MAP_HNDL);
			m.writeLong(TOP_MAP_HNDL,m.readLong(m.readLong(underMap)+16));
			m.writeLong(m.readLong(underMap)+16,m.readLong(m.readLong(sysMap)+16));m.writeLong(m.readLong(sysMap)+16,underMap);
			rm.useResFile(0);
			if(getResource(tb,cpu,m,8)==0)throw new AssertionError("a map linked under the System file's is searched from the System file");
			int laterRef=rm.openFile(later); // the chain is written out again
			if(m.readLong(m.readLong(sysMap)+16)!=underMap)throw new AssertionError("the map stays linked under the System file's when another file opens");
			rm.useResFile(0);
			if(getResource(tb,cpu,m,8)==0)throw new AssertionError("still searched from the System file after another file opened");
			rm.useResFile(laterRef);
			if(getResource(tb,cpu,m,8)==0||getResource(tb,cpu,m,9)==0)throw new AssertionError("searched from the top of the chain too, after the System file");
			result[0]="ok";
		}catch(Throwable t){result[0]="FAIL: "+t;}finally{done.countDown();}}});
		if(!done.await(20,java.util.concurrent.TimeUnit.SECONDS))throw new AssertionError("timeout");
		if(!"ok".equals(result[0]))throw new AssertionError(result[0]);
		System.out.println("68K map chain test passed");
		System.exit(0);
	}

	static File resourceFile(File file,int id) throws Exception {
		file.delete();ResourceFile68k rf=new ResourceFile68k(file);rf.add(new ResourceFile68k.Resource(TEST,id,"",0,new byte[]{(byte)id}));rf.write();return file;
	}
	static int getResource(Toolbox68k tb,M68kCpu cpu,M68kMemory m,int id) throws Exception {
		int sp=cpu.a[7];cpu.a[7]-=10;m.writeWord(cpu.a[7],id);m.writeLong(cpu.a[7]+2,TEST);m.writeLong(cpu.a[7]+6,0);
		if(!tb.handle(cpu,0xa9a0,0))throw new AssertionError("GetResource handled");
		int h=m.readLong(cpu.a[7]);cpu.a[7]=sp;return h;
	}
}
