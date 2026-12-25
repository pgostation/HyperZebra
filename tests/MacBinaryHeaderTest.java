import java.io.File;
import java.nio.file.Files;

/** A document whose first bytes read like a MacBinary header (MacWrite 2.2's 128-byte header) is not a MacBinary container. */
public class MacBinaryHeaderTest {
	public static void main(String[] args) throws Exception {
		// MacWrite 2.2 header: 00 03 01 2a 00 03 ... (zero at 74 and 82, zero fork lengths), 520 bytes in all
		byte[] doc=new byte[520];
		doc[1]=3;doc[2]=1;doc[3]=0x2a;doc[5]=3;
		if(ResourceFile68k.MacBinary.looksLikeMacBinary(doc))throw new AssertionError("MacWrite header taken for MacBinary");
		File file=File.createTempFile("macwrite",".doc");file.deleteOnExit();Files.write(file.toPath(),doc);
		if(ResourceFile68k.MacBinary.headerLooksLikeMacBinary(file))throw new AssertionError("MacWrite header file taken for MacBinary");
		// a real one: name "Hello", type TEXT, creator ttxt, 5 data bytes
		byte[] real=new byte[256];
		real[1]=5;System.arraycopy("Hello".getBytes("ISO-8859-1"),0,real,2,5);
		System.arraycopy("TEXT".getBytes("ISO-8859-1"),0,real,65,4);System.arraycopy("ttxt".getBytes("ISO-8859-1"),0,real,69,4);
		real[86]=5;System.arraycopy("hello".getBytes("ISO-8859-1"),0,real,128,5);
		if(!ResourceFile68k.MacBinary.looksLikeMacBinary(real))throw new AssertionError("real MacBinary rejected");
		Files.write(file.toPath(),real);
		if(!ResourceFile68k.MacBinary.headerLooksLikeMacBinary(file))throw new AssertionError("real MacBinary file rejected");
		System.out.println("MacBinaryHeaderTest passed.");
	}
}
