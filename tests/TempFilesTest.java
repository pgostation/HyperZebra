import java.io.File;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;

/**
 * HyperZebra's working files in one folder per run (TempFiles): {@code <tmpdir>/HyperZebra/<pid>-<start>}, removed when the
 * JVM exits, and the folders of runs that were killed swept at the next start - by the owner's pid and start time, so a
 * folder of a live run (also one whose pid was reused) is told apart. Nothing else in the temp folder is touched. Runs
 * child JVMs on a temp folder of its own; no display needed.
 */
public final class TempFilesTest {
	public static void main(String[] args) throws Exception {
		if(args.length>0){child(args);return;}
		File tmp=Files.createTempDirectory("hz-tempfiles").toFile().getCanonicalFile();
		File root=new File(tmp,TempFiles.FOLDER);
		File elsewhere=new File(tmp,"hyperzebra-rsrc-1.bin"); // another run's (or another program's) file outside the folder
		Files.write(elsewhere.toPath(),new byte[]{1});

		// a run that ends normally leaves nothing
		String made=runChild(tmp,"exit",false);
		File madeFile=new File(made);
		assertTrue(madeFile.getParentFile().getParentFile().equals(root),"a working file goes in <tmpdir>/HyperZebra/<run>: "+made);
		assertTrue(madeFile.getParentFile().getName().matches("[0-9]+-[0-9]+"),"the run folder is named <pid>-<start>: "+made);
		assertTrue(!madeFile.getParentFile().exists(),"the run folder goes at exit");

		// a killed run leaves its folder, which the next sweep removes
		String killed=runChild(tmp,"wait",true);
		File killedRun=new File(killed).getParentFile();
		assertTrue(new File(killed).isFile(),"a killed run's file stays (no shutdown hook ran)");
		File nested=new File(killedRun,"hyperzebra_qtmovie_1/sub");nested.mkdirs();
		Files.write(new File(nested,"x").toPath(),new byte[]{2});
		File outside=new File(tmp,"outside.txt");Files.write(outside.toPath(),new byte[]{3});
		boolean linked=true;
		try{Files.createSymbolicLink(new File(killedRun,"link").toPath(),outside.toPath());}catch(IOException|UnsupportedOperationException e){linked=false;}

		ProcessHandle self=ProcessHandle.current();
		String own=TempFiles.runName(self);
		File ownRun=new File(root,own);ownRun.mkdirs();
		Files.write(new File(ownRun,"mine.bin").toPath(),new byte[]{4});
		File reused=new File(root,self.pid()+"-1000");reused.mkdirs(); // this pid, but a process started long ago: over
		File unknownFresh=new File(root,self.pid()+"-0");unknownFresh.mkdirs(); // start time unknown, touched now: kept
		File notes=new File(root,"notes");notes.mkdirs();
		File plain=new File(root,"12345");plain.mkdirs();
		File fileNamedLikeRun=new File(root,"1-2");Files.write(fileNamedLikeRun.toPath(),new byte[]{5});

		int removed=TempFiles.sweep(root,own,System.currentTimeMillis());
		assertTrue(removed==2,"two run folders swept (killed, pid reused): "+removed);
		assertTrue(!killedRun.exists(),"the killed run's folder is gone with what is in it");
		assertTrue(!reused.exists(),"a folder of a reused pid is gone");
		assertTrue(new File(ownRun,"mine.bin").isFile(),"the own run's folder is kept");
		assertTrue(unknownFresh.isDirectory(),"a live pid without a start time is kept while fresh");
		assertTrue(notes.isDirectory()&&plain.isDirectory()&&fileNamedLikeRun.isFile(),"names not made by a run are left alone");
		assertTrue(elsewhere.isFile(),"nothing outside <tmpdir>/HyperZebra is touched");
		if(linked)assertTrue(outside.isFile(),"a link in a swept folder goes, not what it points to");

		// start time unknown and untouched for longer than a day: over
		assertTrue(unknownFresh.setLastModified(System.currentTimeMillis()-TempFiles.STALE_MILLIS-60_000),"set the date");
		assertTrue(TempFiles.sweep(root,own,System.currentTimeMillis())==1&&!unknownFresh.exists(),"an old folder of an unknown start goes");
		assertTrue(!TempFiles.isStale("abc-1",0,0)&&!TempFiles.isStale("-1",0,0)&&!TempFiles.isStale("1-",0,0),"only <digits>-<digits>");

		// in this JVM: files and folders land in the run folder, which is made again if something removed it
		String old=System.getProperty("java.io.tmpdir");
		try{
			System.setProperty("java.io.tmpdir",tmp.getPath());
			File f=TempFiles.createFile("hyperzebra-rsrc-",".bin").getCanonicalFile();
			assertTrue(f.getParentFile().equals(ownRun.getCanonicalFile()),"createFile in the run folder: "+f);
			File d=TempFiles.createDirectory("hyperzebra_qtmovie_");
			assertTrue(d.isDirectory()&&d.getCanonicalFile().getParentFile().equals(ownRun.getCanonicalFile()),"createDirectory in the run folder");
			TempFiles.deleteTree(ownRun.toPath());
			assertTrue(TempFiles.createFile("x",".bin").isFile(),"the run folder is made again");
		}finally{System.setProperty("java.io.tmpdir",old);}
		TempFiles.deleteTree(tmp.toPath());
		System.out.println("TempFilesTest: OK");
	}

	/** Runs this class in a child JVM on {@code tmp}: it makes a working file and prints its path, then exits or waits to be killed. */
	private static String runChild(File tmp,String mode,boolean kill) throws Exception {
		String java=ProcessHandle.current().info().command().orElse("java");
		List<String> command=new ArrayList<String>();
		command.add(java);command.add("-Djava.io.tmpdir="+tmp.getPath());command.add("-Djava.awt.headless=true");
		command.add("-cp");command.add(System.getProperty("java.class.path"));command.add("TempFilesTest");command.add(mode);
		Process p=new ProcessBuilder(command).redirectError(ProcessBuilder.Redirect.DISCARD).start();
		String line=new java.io.BufferedReader(new java.io.InputStreamReader(p.getInputStream(),StandardCharsets.UTF_8)).readLine();
		if(kill)p.destroyForcibly();
		p.getOutputStream().close();
		p.waitFor();
		assertTrue(line!=null&&!line.isEmpty(),"the child printed its working file");
		if(kill){long until=System.currentTimeMillis()+10_000;while(ProcessHandle.of(p.pid()).map(ProcessHandle::isAlive).orElse(false)&&System.currentTimeMillis()<until)Thread.sleep(20);}
		return line;
	}

	private static void child(String[] args) throws Exception {
		File f=TempFiles.createFile("hyperzebra-rsrc-",".bin");
		System.out.println(f.getCanonicalPath());System.out.flush();
		if(args[0].equals("wait"))while(System.in.read()>=0){}
	}

	private static void assertTrue(boolean condition,String message){if(!condition)throw new AssertionError(message);}
}
