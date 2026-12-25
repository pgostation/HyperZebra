import java.io.File;
import java.lang.reflect.InvocationTargetException;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.TreeSet;

/**
 * Binary data in HyperTalk (TalkBinary, LiveCode's syntax): byte strings, the byte chunk, binaryEncode/binaryDecode,
 * base64, compress, digests, textEncode/textDecode, open file … for binary read|write|update|append, URL "binfile:"/"file:",
 * imageToArray/arrayToImage, imageFilter/imageCombine/imageCreate/imageSize and the screenFilter/screenOverlay properties; and collections changed in place (LiveNode/ValueList): fast, and still values (a copy does not
 * change with the original). Headless; files only in a temporary folder.
 */
public class TalkBinaryTest {
	private static void equal(String expected, String actual, String label) {
		if(!expected.equals(actual)) throw new AssertionError(label+": expected ["+expected+"], got ["+actual+"]");
	}

	private static MemoryData memory() {
		MemoryData data=new MemoryData();
		data.treeset=new TreeSet<>();
		data.nameList=new ArrayList<>();
		data.valueList=new ValueList();
		return data;
	}

	private static String run(String script) throws Exception {
		Method method=TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class,
			String.class, String.class, MemoryData.class, String[].class, int.class);
		method.setAccessible(true);
		Result r=(Result)method.invoke(TTalk.talk, null, null, "test", script, memory(), new String[0], 1);
		return r.theResult;
	}

	private static void expectError(String script, String label) throws Exception {
		try { run(script); throw new AssertionError(label+": accepted"); }
		catch(InvocationTargetException e) {
			if(!(e.getCause() instanceof xTalkException)) throw e;
		}
	}

	private static String q(File f) { return "\"" + f.getAbsolutePath() + "\""; }

	public static void main(String[] args) throws Exception {
		Method init=TTalk.class.getDeclaredMethod("init");
		init.setAccessible(true);
		TTalk.talk=new TTalk();
		init.invoke(TTalk.talk);
		boolean sandbox=Sandbox.enabled;
		Sandbox.enabled=false;
		File dir=Files.createTempDirectory("hz-binary").toFile();
		try {
			bytes();
			formats();
			files(dir);
			images(dir);
			imageOperations();
			collections();
		}finally {
			Sandbox.enabled=sandbox;
			for(File f : dir.listFiles()) f.delete();
			dir.delete();
		}
		System.out.println("TalkBinary tests passed.");
	}

	static void bytes() throws Exception {
		equal("0,13,10,255,65", run("put numToByte(0) & numToByte(13) & numToByte(10) & numToByte(255) & \"A\" into d\n"+
			"return byteToNum(byte 1 of d) & \",\" & byteToNum(byte 2 of d) & \",\" & byteToNum(byte 3 of d) & \",\" & byteToNum(byte 4 of d) & \",\" & byteToNum(last byte of d)"), "numToByte and byteToNum");
		equal("true,true,0,255", run("return (numToByte(13) is return) & \",\" & (numToByte(10) is linefeed) & \",\" & byteToNum(numToByte(256)) & \",\" & byteToNum(numToByte(-1))"), "return is byte 13; numbers wrap");
		equal("2,3,6,4,6", run("put binaryEncode(\"C*\", 1, 2, 3, 4, 5, 6) into d\n"+
			"return byteToNum(byte 2 of d) & \",\" & byteToNum(byte (1+2) of d) & \",\" & byteToNum(last byte of d) & \",\" & byteToNum(char 1 of byte 4 to 5 of d) & \",\" & the number of bytes in d"), "the byte chunk");
		equal("9,5", run("put binaryEncode(\"C*\", 1, 2, 3, 4, 5, 6) into d\nput numToByte(9) into byte 1 of d\ndelete byte 2 of d\nreturn byteToNum(byte 1 of d) & \",\" & the length of d"), "put into and delete a byte");
		equal("6,5", run("put 5 into byte\nput byte + 1 into x\nreturn x & \",\" & byte"), "a variable named byte stays one");
		equal("3,0", run("return byteOffset(\"c\", \"abcabc\", 3) & \",\" & byteOffset(\"z\", \"abc\")"), "byteOffset skips");
	}

	static void formats() throws Exception {
		// an array as values (HyperZebra): its elements one after another, an array of numbered keys by key, empty is 0
		equal("ABCD|6|1,-2,0|3", run("put 65 into a[1]\nput 66 into a[2]\nput 67 into a[3]\nput 1 into s[0]\nput -2 into s[1]\nput empty into s[2]\n"
			+ "get binaryDecode(\"s3\", binaryEncode(\"s*\", s), x, y, z)\n"
			+ "return binaryEncode(\"C*\", a, 68) & \"|\" & the length of binaryEncode(\"s*\", s) & \"|\" & x & \",\" & y & \",\" & z & \"|\" & it"), "binaryEncode with an array");
		// (keys apart or past the count: still in the order of their numbers)
		equal("ACB|BAC", run("put 65 into g[0]\nput 66 into g[9]\nput 67 into g[4]\nput 65 into h[2]\nput 66 into h[1]\nput 67 into h[3]\n"
			+ "return binaryEncode(\"C*\", g) & \"|\" & binaryEncode(\"C*\", h)"), "binaryEncode with an array whose keys are apart");
		equal("3:1,258,abc:14", run("put binaryEncode(\"N2a5x\", 1, 258, \"abc\", \"\") into d\nget binaryDecode(\"N2A5\", d, p, q, s)\nreturn it & \":\" & p & \",\" & q & \",\" & s & \":\" & the length of d"), "binaryEncode/binaryDecode N, a, A, x");
		equal("-2,70000,1.5,65535,-1,4294967295", run("get binaryDecode(\"sifSnM\", binaryEncode(\"sifSnM\", -2, 70000, 1.5, 65535, -1, 4294967295), a, b, c, d, e, f)\n"+
			"return a & \",\" & b & \",\" & c & \",\" & d & \",\" & e & \",\" & f"), "little- and big-endian numbers");
		equal("0102ff,200,01000001,3", run("get binaryDecode(\"H*\", binaryEncode(\"C3\", 1, 2, 255), h)\n"+
			"get binaryDecode(\"h3\", binaryEncode(\"C2\", 2, 16), l)\nget binaryDecode(\"B8\", \"A\", b)\nput it into n\nreturn h & \",\" & l & \",\" & b & \",\" & byteToNum(binaryEncode(\"b2\", \"11\"))"), "hex and bits");
		equal("1,keep", run("put \"keep\" into skip\nget binaryDecode(\"xC\", binaryEncode(\"CC\", 1, 7), skip, v)\nreturn it & \",\" & skip"), "x leaves its variable");
		equal("1", run("get binaryDecode(\"NN\", binaryEncode(\"N\", 5), a, b)\nreturn it"), "binaryDecode counts what the data had");
		equal("900150983cd24fb0d6963f7d28e17f72,a9993e364706816aba3e25717850c26c9cd0d89d", run("get binaryDecode(\"H*\", md5Digest(\"abc\"), m)\nget binaryDecode(\"H*\", sha1Digest(\"abc\"), s)\nreturn m & \",\" & s"), "md5 and sha1");
		equal("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", run("get binaryDecode(\"H*\", messageDigest(\"abc\", \"SHA-256\"), h)\nreturn h"), "messageDigest SHA-256");
		equal("SGVsbG8=,Hello", run("return base64Encode(\"Hello\") & \",\" & base64Decode(\"SGVs bG8=\")"), "base64");
		equal("72,1,true", run("put base64Encode(binaryEncode(\"x60\", \"\")) into b\nreturn the length of line 1 of b & \",\" & the number of lines of b + 0 - 1 & \",\" & (base64Decode(b) = binaryEncode(\"x60\", \"\"))"), "base64 lines of 72 like LiveCode");
		equal("abcabcabc,true", run("put compress(\"abcabcabc\") into z\nreturn decompress(z) & \",\" & (byteToNum(byte 1 of z) = 31)"), "compress is gzip");
		equal("e697a5,true,82a0,0d0a", run("get binaryDecode(\"H*\", textEncode(\"日\", \"UTF-8\"), u)\nput textDecode(textEncode(\"日本\" & return & \"x\", \"UTF-8\"), \"UTF-8\") = \"日本\" & return & \"x\" into same\n"+
			"get binaryDecode(\"H*\", textEncode(\"あ\", \"Shift_JIS\"), j)\nget binaryDecode(\"H*\", textEncode(return & linefeed, \"MacRoman\"), n)\nreturn u & \",\" & same & \",\" & j & \",\" & n"), "textEncode/textDecode");
		equal("a" + "\n" + "b" + "\n" + "c", run("return textDecode(binaryEncode(\"a*\", \"a\" & linefeed & \"b\" & return & linefeed & \"c\"), \"UTF-8\")"), "textDecode makes every line end a return");
		expectError("return binaryEncode(\"N\")", "binaryEncode without a value");
		expectError("return binaryEncode(\"Q\", 1)", "unknown binaryEncode type");
		expectError("return decompress(\"plain\")", "decompress of plain text");
		expectError("return textEncode(\"a\", \"no-such-encoding\")", "unknown text encoding");
	}

	static void files(File dir) throws Exception {
		File f=new File(dir, "data.bin");
		equal("0,13,10,255,AB", run("open file "+q(f)+" for binary write\nwrite numToByte(0) & numToByte(13) & numToByte(10) & numToByte(255) & \"AB\" to file "+q(f)+"\nclose file "+q(f)+"\n"+
			"open file "+q(f)+" for binary read\nread from file "+q(f)+" for 2 bytes\nput it into a\nread from file "+q(f)+" until eof\nput it into b\nclose file "+q(f)+"\n"+
			"return byteToNum(char 1 of a) & \",\" & byteToNum(char 2 of a) & \",\" & byteToNum(char 1 of b) & \",\" & byteToNum(char 2 of b) & \",\" & char 3 to 4 of b"), "binary write and read");
		byte[] b=Files.readAllBytes(f.toPath());
		equal("0 13 10 255 65 66", join(b), "the bytes on disk");
		run("open file "+q(f)+" for binary append\nwrite \"C\" to file "+q(f)+"\nclose file "+q(f));
		equal("0 13 10 255 65 66 67", join(Files.readAllBytes(f.toPath())), "append");
		run("open file "+q(f)+" for binary update\nwrite \"Z\" to file "+q(f)+" at 2\nclose file "+q(f));
		equal("0 90 10 255 65 66 67", join(Files.readAllBytes(f.toPath())), "update keeps the rest");
		run("open file "+q(f)+" for binary write\nwrite \"Q\" to file "+q(f)+"\nclose file "+q(f));
		equal("81", join(Files.readAllBytes(f.toPath())), "write empties the file");
		expectError("open file "+q(f)+" for read\nwrite \"x\" to file "+q(f), "writing a file opened for read");
		run("close file "+q(f));
		equal("Can't open that file.", run("open file "+q(new File(dir, "missing.bin"))+" for binary read\nreturn the result"), "for read does not create a file");
		equal("true,true", run("put \"a\" & numToByte(0) & numToByte(200) into URL (\"binfile:\" & "+q(f)+")\nget URL (\"binfile:\" & "+q(f)+")\nreturn (byteToNum(byte 2 of it) = 0) & \",\" & (byteToNum(last byte of it) = 200)"), "URL binfile");
		equal("97 0 200", join(Files.readAllBytes(f.toPath())), "binfile wrote the bytes");
		File t=new File(dir, "notes.txt");
		equal("true", run("put \"x\" & return & \"y\" into URL (\"file:\" & "+q(t)+")\nput \"z\" after URL (\"file:\" & "+q(t)+")\nreturn URL (\"file:\" & "+q(t)+") = \"x\" & return & \"yz\""), "URL file text and after");
		equal("120 13 121 122", join(Files.readAllBytes(t.toPath())), "text URL writes return as CR");
		run("open file "+q(t)+"\nwrite \"plain\" to file "+q(t)+"\nclose file "+q(t));
		equal("plain", new String(Files.readAllBytes(t.toPath()), "US-ASCII"), "open file without a mode as before");
		if(!t.setReadOnly()) throw new AssertionError("Could not make the test file read-only");
		try {
			if(!t.canWrite()){ // A privileged user may still have write access.
				equal("plain", run("open file "+q(t)+"\nread from file "+q(t)+" for 16834\nclose file "+q(t)+"\nreturn it"), "bare open reads a read-only file");
				if(t.canWrite()) throw new AssertionError("Reading changed the file permissions");
				equal("Can't open that file.", run("open file "+q(t)+" for write\nreturn the result"), "explicit write mode still requires write access");
				equal("plain", Files.readString(t.toPath()), "read-only open preserves the file");
				if(HostFileAttributes68k.readOnlyCopy(t)){
					String name = q(t);
					equal("ain", run("open file "+name+"\nread from file "+name+" for 2\nwrite \"A\" to file "+name+" at 2\n"+
						"read from file "+name+" until eof\nclose file "+name+"\nreturn it"), "the first write to a host copy preserves the read position");
					equal("pA", Files.readString(t.toPath()), "writing to the host copy still truncates at close");
				}
			}
		} finally {
			t.setWritable(true);
		}
		equal("", run("return URL (\"binfile:\" & "+q(new File(dir, "missing.bin"))+")"), "a missing file reads as empty (LiveCode)");
		expectError("get URL (\"binfile:\" & "+q(dir)+")", "a folder");
	}

	/** TalkPixels' own encoding of rows is TalkCollection's, and reads back */
	static void pixelRows() throws Exception {
		java.util.Random r = new java.util.Random(5);
		for(int k=0; k<300; k++) {
			int w = 1 + r.nextInt(40);
			int[] cells = new int[w];
			String[] text = k % 3 == 0 ? new String[w] : null;
			java.util.ArrayList<String> list = new java.util.ArrayList<>();
			for(int x=0; x<w; x++) {
				cells[x] = r.nextInt();
				if(text != null && r.nextInt(4) == 0) text[x] = new String[]{"red", "", "1,2,3", "007,1,2,3", "über", "a\u0000b"}[r.nextInt(6)];
				list.add(text != null && text[x] != null ? text[x] : TalkPixels.pixelText(cells[x]));
			}
			String mine = TalkPixels.rowText(cells, 0, w, text), theirs = TalkCollection.encodeArray(list);
			if(!mine.equals(theirs)) throw new AssertionError("rowText differs from encodeArray: " + list);
			int[] back = new int[w];
			boolean plain = text == null || java.util.Arrays.stream(text).allMatch(t -> t == null);
			int n = TalkPixels.parseRow(mine, back, 0, w);
			if(plain ? n != w || !java.util.Arrays.equals(back, cells) : n != -1) throw new AssertionError("parseRow " + n + " " + list);
			if(TalkPixels.parseRow(mine, back, 0, w + 1) != -1) throw new AssertionError("parseRow of another length");
		}
		// a whole grid's text in one pass (gridText, LiveNode.encode) is encodeArray of the rows' texts
		for(int k=0; k<60; k++) {
			int w = 1 + r.nextInt(k < 50 ? 30 : 400), h = 1 + r.nextInt(k < 50 ? 30 : 300);
			int[] cells = new int[w * h];
			for(int i=0; i<cells.length; i++) cells[i] = k % 4 == 0 ? r.nextInt() : r.nextInt(3) == 0 ? 0xFF000000 | r.nextInt(1000) : r.nextInt();
			java.util.ArrayList<String> rows = new java.util.ArrayList<>();
			for(int y=0; y<h; y++) rows.add(TalkPixels.rowText(cells, y * w, w, null));
			String mine = TalkPixels.gridText(new TalkPixels.Grid(w, h, cells)), theirs = TalkCollection.encodeArray(rows);
			if(!theirs.equals(mine)) throw new AssertionError("gridText differs from encodeArray of the rows: " + w + "x" + h);
		}
		if(TalkPixels.gridText(new TalkPixels.Grid(4000, 1, new int[4000])) != null) throw new AssertionError("gridText of a row too long for the short form");
		for(String bad : new String[]{"0,0,0", "00,1,2,3", "1,2,3,256", " 1,2,3,4", "1,2,3,4 ", "1,2,3,4,5", "-1,2,3,4", "1,,3,4", "1.0,2,3,4"})
			if(TalkPixels.canonical(bad) >= 0) throw new AssertionError("canonical " + bad);
		if(TalkPixels.canonical("255,0,10,128") != (128L << 24 | 255 << 16 | 10)) throw new AssertionError("canonical");
	}

	static void images(File dir) throws Exception {
		pixelRows();
		File png=new File(dir, "a.png");
		String make="put [] into px\nrepeat with y = 1 to 3\nput [] into row\nrepeat with x = 1 to 4\nput (x*60) & \",\" & (y*80) & \",0,255\" after row\nend repeat\nput row after px\nend repeat\nput \"0,0,255,128\" into px[2][2]\n";
		equal("60,80,0,255 0,0,255,128 240,240,0,255 3 4", run(make+"put arrayToImage(px) into URL (\"binfile:\" & "+q(png)+")\nput imageToArray(URL (\"binfile:\" & "+q(png)+")) into q\n"+
			"return q[1][1] && q[2][2] && q[3][4] && the number of items of q && the number of items of q[1]"), "PNG round trip");
		java.awt.image.BufferedImage img=javax.imageio.ImageIO.read(png);
		equal("4x3 800000ff", img.getWidth()+"x"+img.getHeight()+" "+Integer.toHexString(img.getRGB(1, 1)), "the PNG file");
		equal("127,127,255,255", run(make+"put imageToArray(arrayToImage(px, \"bmp\")) into b\nreturn b[2][2]"), "BMP has no alpha: on white");
		equal("true", run(make+"return byteToNum(byte 1 of arrayToImage(px, \"jpeg\")) = 255"), "JPEG");
		equal("10,20,30,255 0,0,0,0 1,2,3,4", run("put [[\"10,20,30\", \"\"], [[1, 2, 3, 4]]] into px\nput imageToArray(arrayToImage(px)) into q\nreturn q[1][1] && q[1][2] && q[2][1]"), "r,g,b, empty and [r, g, b, a] pixels");
		// an image's array keeps its pixels as numbers (TalkPixels): elements still read and change as text
		String load="put imageToArray(URL (\"binfile:\" & "+q(png)+")) into q\n";
		equal("red 5,6,7,8 true 1,2,3,4 6 4 0,0,255,128", run(load+"put \"red\" into q[1][2]\nput \"5,6,7,8\" into q[1][3]\nput \"1,2,3,4\" into q[3][6]\n"+
			"return q[1][2] && q[1][3] && (q[3][5] = empty) && q[3][6] && the number of items of q[3] && the number of items of q[1] && q[2][2]"), "pixel array cells as text");
		equal("195,80,0,255 15,240,0,255 true", run(load+"repeat with y = 1 to 3\nrepeat with x = 1 to 4\n"+
			"put 255 - item 1 of q[y][x] & \",\" & item 2 of q[y][x] & \",\" & item 3 of q[y][x] & \",\" & item 4 of q[y][x] into q[y][x]\nend repeat\nend repeat\n"+
			"put imageToArray(arrayToImage(q)) into r\nreturn r[1][1] && r[3][4] && (r = q)"), "pixel array changed in place, back to an image");
		equal("x 3 true 1,1,1,1 60,80,0,255", run(load+"put q into c\nput \"x\" into q[2]\nput \"1,1,1,1\" into c[1][1]\nreturn q[2] && the number of items of q && (c[2] <> q[2]) && c[1][1] && q[1][1]"), "a row replaced");
		expectError("return imageToArray(\"not a picture\")", "not image data");
		expectError("return arrayToImage(\"x\")", "not an array");
		expectError("return arrayToImage([[\"1,2,3\"]], \"tiff\")", "an unknown format");
	}


	/** px of the image data in v, as "r,g,b,a" of pixel x,y (from 1) */
	private static String pixel(String setup, String expression, int x, int y) throws Exception {
		return run(setup+"\nput imageToArray("+expression+") into px\nreturn px["+y+"]["+x+"]");
	}

	/** A pixel script as a HyperTalk string: lines joined with return */
	private static String script(String... lines) {
		StringBuilder b = new StringBuilder();
		for(String l : lines) { if(b.length()>0) b.append(" & return & "); b.append('"').append(l).append('"'); }
		return b.toString();
	}

	static void imageOperations() throws Exception {
		String red = "put imageCreate(2, 1, \"#FF0000\") into img";
		String rb = "put arrayToImage([[\"255,0,0\", \"0,0,255\"]]) into img";
		equal("255,0,0,255", pixel(red, "img", 1, 1), "imageCreate with a colour");
		equal("0,0,0,0", pixel("put imageCreate(3, 2) into img", "img", 3, 2), "imageCreate is clear");
		equal("3,2", run("return imageSize(imageCreate(3, 2))"), "imageSize");
		//pixel scripts
		equal("0,255,255,255", pixel(red, "imageFilter(img, \"put 255 - r into r; put 255 - g into g; put 255 - b into b\")", 1, 1), "invert");
		equal("77,77,77,255", pixel(red, "imageFilter(img, \"put r * 0.3 + g * 0.59 + b * 0.11 into v; put v into r; put v into g; put v into b\")", 1, 1), "grayscale, rounded");
		equal("255,0,0,128", pixel(red, "imageFilter(img, \"multiply a by 0.5\")", 1, 1), "multiply, a rounded half");
		equal("255,0,0,255", pixel(red, "imageFilter(img, \"add 100 to r\")", 1, 1), "values above 255 are 255");
		equal("0,0,0,255", pixel(red, "imageFilter(img, \"subtract 300 from r\")", 1, 1), "values below 0 are 0");
		equal("10,1,2,3", pixel(red, "imageFilter(img, \"put 10 into r; put y + 1 into g; put w into b; put h * 3 into a\")", 1, 1), "x, y, w, h");
		equal("0,1,0,255", pixel(red, "imageFilter(img, \"put 0 into r; put x into g\")", 2, 1), "x counts from 0");
		equal("0,0,255,255", pixel(rb, "imageFilter(img, \"get pixel w - 1 - x, y\")", 1, 1), "get pixel: flip");
		equal("0,0,0,0", pixel(rb, "imageFilter(img, \"get pixel x - 5, y\")", 1, 1), "get pixel outside is clear");
		equal("128,0,128,255", pixel(rb, "imageFilter(img, \"get pixel 0.5, 0\")", 1, 1), "between pixels is blended");
		equal("0,0,255,255", pixel(rb, "imageFilter(img, \"put red(x + 9, y) into r; put blue(x + 9, y) into b\")", 1, 1), "red(), blue(): edges repeat");
		equal("255,255,255,255", pixel(red, "imageFilter(img, " + script("if r > 200 then", "put 255 into g", "put 255 into b", "else", "put 0 into r", "end if") + ")", 1, 1), "if then else end if");
		equal("255,7,0,255", pixel(red, "imageFilter(img, \"if r = 0 then put 1 into g else put 7 into g\")", 1, 1), "one-line if else");
		equal("255,9,0,255", pixel(red, "imageFilter(img, " + script("if r is not 255 then put 1 into g", "else if r > 100 then put 9 into g") + ")", 1, 1), "else if on the next line");
		equal("255,15,0,255", pixel(red, "imageFilter(img, " + script("repeat with i = 1 to 5", "add i to g", "end repeat") + ")", 1, 1), "repeat with");
		equal("255,6,0,255", pixel(red, "imageFilter(img, " + script("repeat with i = 3 down to 1", "add i to g", "end repeat") + ")", 1, 1), "repeat down to");
		equal("255,4,0,255", pixel(red, "imageFilter(img, " + script("repeat 4 times", "add 1 to g", "end repeat") + ")", 1, 1), "repeat n times");
		equal("255,3,0,255", pixel(red, "imageFilter(img, " + script("repeat", "add 1 to g", "if g = 3 then exit repeat", "end repeat") + ")", 1, 1), "repeat with exit repeat");
		equal("255,6,0,255", pixel(red, "imageFilter(img, " + script("repeat with i = 1 to 4", "if i mod 2 = 1 then next repeat", "add i to g", "end repeat") + ")", 1, 1), "next repeat");
		equal("255,5,0,255", pixel(red, "imageFilter(img, " + script("repeat while g < 5", "add 1 to g", "end repeat", "-- a comment") + ")", 1, 1), "repeat while, comments");
		equal("255,2,3,255", pixel(red, "imageFilter(img, \"put 7 div 3 into g; put -7 mod 4 + 6 into b\")", 1, 1), "div and mod as in HyperTalk");
		equal("255,2,4,255", pixel(red, "imageFilter(img, \"put round(2.5) into g; put round(3.5) into b\")", 1, 1), "round halves to even");
		equal("255,8,1,255", pixel(red, "imageFilter(img, \"put 2 ^ 3 into g; put (1 < 2 and not (3 = 4)) or false into b\")", 1, 1), "^, comparisons, and, or, not");
		equal("255,3,9,255", pixel(red, "imageFilter(img, \"put min(5, 3, 4) into g; put max(1, 9) into b\")", 1, 1), "min and max");
		equal("255,0,0,255", pixel(red, "imageFilter(img, \"put n into g\")", 1, 1), "other variables start at 0");
		equal("4,2 1,2", run(rb+"\nreturn imageSize(imageFilter(img, \"get pixel x div 2, y\", 4, 2)) && imageSize(imageFilter(img, \"get pixel y, h - 1 - x\", 1, 2))"), "a result of another size");
		equal("0,0,255,255", pixel(rb, "imageFilter(img, \"get pixel y, h - 1 - x\", 1, 2)", 1, 2), "rotate 90 clockwise as a script");
		equal("255,0,0,255", pixel("put imageCreate(5, 5, \"red\") into img", "imageFilter(img, " + script("repeat with dy = -1 to 1", "repeat with dx = -1 to 1", "add red(x + dx, y + dy) to s", "end repeat", "end repeat", "put s / 9 into r") + ")", 3, 3), "a blur of one colour");
		equal("true", run(red+"\nput \"put 255 - r into r\" into f\nput imageFilter(img, f) into a\nput imageFilter(img, f) into b\nreturn imageToArray(a) = imageToArray(b)"), "the same script twice");
		expectError(red+"\nget imageFilter(img, \"sparkle\")", "not a statement");
		expectError(red+"\nget imageFilter(img, \"put 1 + into r\")", "an expression that ends early");
		expectError(red+"\nget imageFilter(img, \"put sqrt(1, 2) into r\")", "a function with the wrong arguments");
		expectError(red+"\nget imageFilter(img, \"put nosuch(1) into r\")", "an unknown function");
		expectError(red+"\nget imageFilter(img, " + script("repeat 3", "add 1 to r") + ")", "a repeat without end repeat");
		expectError(red+"\nget imageFilter(img, " + script("if r > 0 then", "put 1 into g") + ")", "an if without end if");
		expectError(red+"\nget imageFilter(img, \"put \\\"a\\\" into r\")", "text in a pixel script");
		expectError(red+"\nget imageFilter(img, " + script("repeat", "end repeat") + ")", "a loop that does not end");
		expectError(red+"\nget imageFilter(img, \"put 1 into r\", 0, 5)", "an empty result");
		expectError(red+"\nget imageFilter(img)", "no script");
		//combining
		equal("0,0,255,255", pixel("put imageCreate(2, 1, \"red\") into img", "imageCombine(img, imageCreate(1, 1, \"blue\"), 1, 0)", 2, 1), "imageCombine at x,y");
		equal("255,0,0,255", pixel("put imageCreate(2, 1, \"red\") into img", "imageCombine(img, imageCreate(1, 1, \"blue\"), \"1,0\")", 1, 1), "imageCombine with a point leaves the rest");
		equal("255,0,0,255", pixel("put imageCreate(1, 1, \"red\") into img", "imageCombine(img, imageCreate(1, 1, \"white\"), 0, 0, \"multiply\")", 1, 1), "multiply by white");
		String half = pixel("put imageCreate(1, 1, \"red\") into img", "imageCombine(img, imageCreate(1, 1, \"blue\"), 0, 0, \"normal\", 50)", 1, 1);
		int r = Integer.parseInt(half.split(",")[0]), b = Integer.parseInt(half.split(",")[2]);
		if(Math.abs(r-128)>2 || Math.abs(b-128)>2) throw new AssertionError("imageCombine at 50%: "+half);
		expectError(red+"\nget imageCombine(img, img, 0, 0, \"sideways\")", "an unknown mode");
		expectError("get imageCreate(0, 5)", "an empty image");
		expectError("get imageCreate(100000, 100000)", "too large");
		expectError("get imageCreate(5, 5, \"nosuchcolour\")", "an unknown colour");
		expectError("get imageFilter(\"text\", \"put 1 into r\")", "not image data");
		//the screen
		equal("multiply r by 0.5|", run("set the screenFilter to \"multiply r by 0.5\"\nput the screenFilter into f\nset the screenFilter to empty\nreturn f & \"|\" & the screenFilter"), "the screenFilter");
		expectError("set the screenFilter to \"sparkle\"", "a screenFilter that does not compile");
		equal("true|0", run(red+"\nset the screenOverlay to img\nput the screenOverlay = img into same\nset the screenOverlay to empty\nreturn same & \"|\" & the length of the screenOverlay"), "the screenOverlay");
		expectError("set the screenOverlay to \"text\"", "a screenOverlay that is no image");
		java.awt.image.BufferedImage shown = new java.awt.image.BufferedImage(4, 4, java.awt.image.BufferedImage.TYPE_INT_ARGB);
		run("set the screenFilter to \"repeat\" & return & \"end repeat\"");
		if(TalkImage.filterScreen(shown)!=shown || TalkImage.screenFilter!=null) throw new AssertionError("a screenFilter that runs too long is dropped, the card shown as it is");
		TalkImage.resetScreen();
	}

	static void collections() throws Exception {
		equal("505000 100,100,0,255 1,1,0,255 z 100 100", run("put [] into px\nrepeat with y = 1 to 100\nput [] into row\nrepeat with x = 1 to 100\nput \"0,0,0,255\" after row\nend repeat\nput row after px\nend repeat\n"+
			"repeat with y = 1 to 100\nrepeat with x = 1 to 100\nput x & \",\" & y & \",0,255\" into px[y][x]\nend repeat\nend repeat\n"+
			"put 0 into s\nrepeat with y = 1 to 100\nrepeat with x = 1 to 100\nadd item 1 of px[y][x] to s\nend repeat\nend repeat\n"+
			"put px into q\nput \"z\" into q[1][1]\nreturn s && px[100][100] && px[1][1] && q[1][1] && the number of items of px && the number of elements in px[3]"), "elements changed in place; a copy is a value");
		equal("9 2", run("put [1, 2, 3] into a\nput a into b\nput 9 into a[2]\nput a into shown\nreturn shown[2] && b[2]"), "a copy taken after the change has it, one taken before does not");
		equal("7", run("global gArr\nput [1, 2] into gArr\nput 7 into gArr[1]\nreturn gArr[1]"), "a global changed in place");
		equal("7", TalkCollection.decode(TTalk.getVariable(TTalk.globalData, "garr")).get("1"), "the global's text is up to date for other handlers");
		equal("Jiro,21,2", run("put {name: \"Taro\", age: 20} into p\nput \"Jiro\" into p[\"name\"]\nput 21 into p[\"age\"]\nreturn p[\"name\"] & \",\" & the age of p & \",\" & the number of elements of p"), "a dictionary changed in place");
		equal("0,a,b,c", run("put [\"a\", \"b\"] into x\nput \"c\" after x\nput 0 before x\nreturn item 1 of x & \",\" & x[2] & \",\" & x[3] & \",\" & x[4]"), "after and before");
		equal("x1x", run("put [[1]] into x\nput \"x\" & x[1][1] & \"x\" into x[1][1]\nreturn x[1][1]"), "the value reads the element first");
		expectError("put [1, 2] into x\nput 5 into x[1][1]", "an element that is no collection");
		//a row longer than 64 KB, more than 100000 elements
		equal("70000 120000", run("put [] into big\nput [] into row\nrepeat with i = 1 to 120000\nput i after row\nend repeat\nput row after big\nput the number of items of big[1] into n\n"+
			"put [] into wide\nrepeat with i = 1 to 7000\nput \"0123456789\" after wide\nend repeat\nput [wide] into outer\nput outer into copied\nreturn the number of items of copied[1] * 10 && n"), "large collections");
	}

	private static String join(byte[] b) {
		StringBuilder s=new StringBuilder();
		for(byte x : b) { if(s.length()>0) s.append(' '); s.append(x & 0xFF); }
		return s.toString();
	}
}
