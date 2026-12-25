import java.io.File;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Tools > Convert to AppleDouble (macOS): a file with a native resource fork and Finder info gets a "._name" sidecar
 * that HyperZebra's AppleDouble readers turn back into the same fork and Finder info; a folder is walked; files with
 * nothing to carry, existing "._" files and .DS_Store are left alone; a second run changes nothing.
 */
public class AppleDoubleConvertTest {
    public static void main(String[] args) throws Exception {
        if(!GMenu.isMacOSX()){TestSkip.whole("needs macOS forks");return;}
        File root=Files.createTempDirectory("hz-appledouble").toFile();
        try{
            File folder=new File(root,"Stacks");folder.mkdirs();
            File stack=new File(folder,"My Stack");Files.write(stack.toPath(),"data fork".getBytes("UTF-8"));
            byte[] fork=new byte[300];for(int i=0;i<fork.length;i++)fork[i]=(byte)(i*7);
            try(FileOutputStream out=new FileOutputStream(new File(stack.getPath()+"/..namedfork/rsrc"))){out.write(fork);}
            byte[] info=new byte[16];System.arraycopy("STAKWILD".getBytes("US-ASCII"),0,info,0,8);
            FinderInfo68k.write(stack,info);
            File plain=new File(folder,"notes.txt");Files.write(plain.toPath(),"hello".getBytes("UTF-8"));
            File dsStore=new File(folder,".DS_Store");Files.write(dsStore.toPath(),new byte[8]);
            File stray=new File(folder,"._stray");Files.write(stray.toPath(),new byte[8]);

            AppleDoubleConverter.Report report=AppleDoubleConverter.convert(Arrays.asList(folder),null);
            File sidecar=new File(folder,"._My Stack");
            check(sidecar.isFile(),"sidecar written beside the stack");
            check(report.written==1,"one sidecar written, got "+report.written);
            check(report.failed==0,"no failures: "+report.errors);
            check(!new File(folder,"._notes.txt").exists(),"a plain file gets no sidecar");
            check(!new File(folder,"._.DS_Store").exists()&&!new File(folder,"._._stray").exists(),".DS_Store and ._ files are ignored");
            byte[] bytes=Files.readAllBytes(sidecar.toPath());
            check(Arrays.equals(HCResource.extractResourceForkFromAppleDouble(bytes),fork),"the sidecar carries the native fork");
            byte[] fi=ResourceFile68k.AppleDouble.finderInfo(bytes);
            check(fi!=null&&new String(fi,0,8,"US-ASCII").equals("STAKWILD"),"the sidecar carries the Finder info");
            check(Arrays.equals(Files.readAllBytes(stack.toPath()),"data fork".getBytes("UTF-8")),"the original is untouched");

            AppleDoubleConverter.Report again=AppleDoubleConverter.convert(Arrays.asList(folder),null);
            check(again.written==0&&again.unchanged==1,"a second run finds the sidecar up to date: "+again.written+"/"+again.unchanged);

            // a single file target, Finder info only (no fork)
            File typed=new File(root,"Read Me");Files.write(typed.toPath(),"text".getBytes("UTF-8"));
            byte[] textInfo=new byte[16];System.arraycopy("TEXTttxt".getBytes("US-ASCII"),0,textInfo,0,8);
            FinderInfo68k.write(typed,textInfo);
            AppleDoubleConverter.Report one=AppleDoubleConverter.convert(Arrays.asList(typed),null);
            check(one.written==1&&new File(root,"._Read Me").isFile(),"Finder info alone earns a sidecar");
            byte[] back=ResourceFile68k.AppleDouble.finderInfo(Files.readAllBytes(new File(root,"._Read Me").toPath()));
            check(back!=null&&new String(back,0,8,"US-ASCII").equals("TEXTttxt"),"Finder info round trip");
            System.out.println("AppleDouble conversion test passed");
        }finally{delete(root);}
    }
    private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
    private static void delete(File f){File[] c=f.listFiles();if(c!=null)for(File x:c)delete(x);f.delete();}
}
