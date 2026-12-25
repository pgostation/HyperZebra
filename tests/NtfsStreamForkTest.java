import java.io.File;
import java.io.FileInputStream;
import java.io.FileOutputStream;
import java.nio.file.Files;
import java.util.Arrays;

/**
 * Windows: a file a Mac copied to an SMB share keeps its resource fork in the NTFS stream "name:AFP_Resource" and its
 * Finder info in "name:AFP_AfpInfo". Both are read (the program launches, its type shows), written back to the same
 * streams (no "._name" sidecar appears beside it), and a plain new file still gets a sidecar.
 */
public class NtfsStreamForkTest {
	public static void main(String[] args) throws Exception {
		if(!ResourceFile68k.WINDOWS){TestSkip.whole("needs Windows NTFS streams");return;}
		File root=Files.createTempDirectory("hz-ntfs-streams").toFile();
		try{
			File app=new File(root,"Game");Files.write(app.toPath(),new byte[0]);
			if(!probeStreams(app)){TestSkip.whole("the temporary folder's volume has no streams");return;}
			// what the SMB server leaves for a Mac client's copy
			ResourceFile68k built=new ResourceFile68k(app);
			built.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,new byte[]{0,0,0,32,0,0,0,8,0,0,0,32,0,0,0,8}));
			built.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,null,0,new byte[]{0,0,0,1,0x4e,0x75}));
			built.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR "),128,null,0,"hello".getBytes("US-ASCII")));
			byte[] fork=built.serialize();
			writeStream(app,"AFP_Resource",fork);
			byte[] afp=new byte[60];System.arraycopy(new byte[]{'A','F','P',0,0,0,1,0,0,0,0,0,0,0,0,(byte)0x80},0,afp,0,16);
			System.arraycopy("APPLTEST".getBytes("US-ASCII"),0,afp,16,8);afp[24]=0x21;afp[40]=0x5a; // Finder flags, an FXInfo byte
			writeStream(app,"AFP_AfpInfo",afp);

			// reading
			byte[] info=FinderInfo68k.stored(app);
			check(info!=null&&new String(info,0,8,"US-ASCII").equals("APPLTEST"),"Finder info from AFP_AfpInfo");
			check(FinderInfo68k.type(app)==ResourceFile68k.fourcc("APPL"),"the file's type is APPL");
			ResourceFile68k rf=ResourceFile68k.open(app);
			check(rf.storage==ResourceFile68k.Storage.NATIVE,"the fork comes from the stream, got "+rf.storage);
			check(Arrays.equals(rf.get(ResourceFile68k.fourcc("STR "),128).data(),"hello".getBytes("US-ASCII")),"a resource from AFP_Resource");
			check(MacApp68k.isApplication(app),"recognised as an application");
			check(ResourceFile68k.nativeForkLength(app)==fork.length,"fork length from the stream");
			check(Arrays.equals(HCConvert.getResourceForkBytes(app.getPath()),fork),"HCConvert reads the stream too");
			byte[] nativeInfo=FinderInfo68k.nativeFinderInfo(app);
			check(nativeInfo!=null&&nativeInfo.length==32&&nativeInfo[24]==0x5a,"the whole FInfo + FXInfo for the AppleDouble converter");

			// writing back
			rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("STR "),129,null,0,"again".getBytes("US-ASCII")));
			rf.write();
			File sidecar=ResourceFile68k.AppleDouble.sidecarOf(app);
			check(!sidecar.exists(),"no sidecar for a fork that lives in a stream");
			check(ResourceFile68k.open(app).get(ResourceFile68k.fourcc("STR "),129)!=null,"the new resource is in AFP_Resource");
			byte[] text=new byte[16];System.arraycopy("TEXTttxt".getBytes("US-ASCII"),0,text,0,8);
			FinderInfo68k.write(app,text);
			check(!sidecar.exists(),"no sidecar for Finder info that lives in a stream");
			byte[] afpBack=readStream(app,"AFP_AfpInfo");
			check(new String(afpBack,16,8,"US-ASCII").equals("TEXTttxt"),"new type and creator in AFP_AfpInfo");
			check(afpBack.length==60&&afpBack[0]=='A'&&afpBack[15]==(byte)0x80&&afpBack[40]==0x5a,"the rest of the record is kept");
			check(ResourceFile68k.fourcc("TEXT")==FinderInfo68k.type(app),"the new type reads back");

			// a fork in a stream without Finder info: the record is made
			File forkOnly=new File(root,"Fork Only");Files.write(forkOnly.toPath(),new byte[0]);writeStream(forkOnly,"AFP_Resource",fork);
			FinderInfo68k.write(forkOnly,text);
			byte[] made=readStream(forkOnly,"AFP_AfpInfo");
			check(made.length==60&&new String(made,0,4,"ISO-8859-1").equals("AFP\0")&&new String(made,16,8,"US-ASCII").equals("TEXTttxt"),"an AfpInfo record is made");

			// a plain host file still gets a sidecar (and no streams)
			File plain=new File(root,"Plain");Files.write(plain.toPath(),"data".getBytes("US-ASCII"));
			ResourceFile68k.writeForkBytes(plain,fork,ResourceFile68k.Storage.NONE);
			FinderInfo68k.write(plain,text);
			check(ResourceFile68k.AppleDouble.sidecarOf(plain).isFile(),"a plain file's fork goes to a sidecar");
			check(!ResourceFile68k.ntfsStream(plain,"AFP_Resource").exists()&&!ResourceFile68k.ntfsStream(plain,"AFP_AfpInfo").exists(),"and no streams are made for it");
			check(ResourceFile68k.open(plain).storage==ResourceFile68k.Storage.APPLEDOUBLE,"read back from the sidecar");
			System.out.println("NTFS stream fork test passed");
		}finally{delete(root);}
	}
	private static boolean probeStreams(File file){
		File probe=ResourceFile68k.ntfsStream(file,"hz.probe");
		try(FileOutputStream out=new FileOutputStream(probe)){out.write(1);}catch(Exception e){return false;}
		return probe.delete();
	}
	private static void writeStream(File file,String stream,byte[] bytes) throws Exception {try(FileOutputStream out=new FileOutputStream(ResourceFile68k.ntfsStream(file,stream))){out.write(bytes);}}
	private static byte[] readStream(File file,String stream) throws Exception {try(FileInputStream in=new FileInputStream(ResourceFile68k.ntfsStream(file,stream))){return in.readAllBytes();}}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
	private static void delete(File f){File[] c=f.listFiles();if(c!=null)for(File x:c)delete(x);f.delete();}
}
