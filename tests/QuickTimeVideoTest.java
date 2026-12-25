import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * QuickTimeVideo, HyperZebra's own decoding of QuickTime video ('raw ', 'rle ', 'smc ', 'rpza', 'cvid') and its drawing
 * of the movie box: tests/data/quicktime/video/oracle.txt holds the SHA-256 of the frames the installed QuickTime drew
 * at QuickTimeVideo.sampleTimes for each movie (tools/qt/QtVideoOracle) - movies QuickTime's own compressors made of a
 * test pattern (tests/data/quicktime/video) and QuickTime's edited and flattened copies of one (container) - which
 * QuickTimeVideo.frameAt must reproduce pixel for pixel.
 */
public class QuickTimeVideoTest {
	public static void main(String[] args) throws Exception {
		units();
		int checked=0;
		for(String line:Files.readAllLines(TestData.file("quicktime/video/oracle.txt").toPath(),StandardCharsets.UTF_8)){
			if(line.startsWith("#")||line.isBlank())continue;
			String[] parts=line.split(" ",3);String hash=parts[0];int max=Integer.parseInt(parts[1]);String target=parts[2];
			QuickTimeFile q=QuickTimeFile.open(TestData.file(target));
			QuickTimeVideo video=new QuickTimeVideo(q);
			java.security.MessageDigest digest=java.security.MessageDigest.getInstance("SHA-256");
			for(long t:QuickTimeVideo.sampleTimes(q,max))digest.update(QuickTimeVideo.rgb(video.frameAt(t)));
			// a movie at its end shows its last frame (Myst's LibraryStairsDown went white at time = duration)
			if(q.duration>1&&!video.decodersEmpty()){
				byte[] end=QuickTimeVideo.rgb(video.frameAt(q.duration)),last=QuickTimeVideo.rgb(video.frameAt(q.duration-1));
				if(!java.util.Arrays.equals(end,last))throw new AssertionError(target+": the frame at the end is not the last frame");
			}
			q.close();
			StringBuilder hex=new StringBuilder();for(byte x:digest.digest())hex.append(String.format("%02x",x&0xff));
			if(!hex.toString().equals(hash))throw new AssertionError(target+": the frames differ from QuickTime's (tools/qt/QtVideoOracle shows where)");
			checked++;
		}
		System.out.println("QuickTime video oracle: "+checked+" movies match");
		System.out.println("QuickTimeVideo test passed.");
	}

	/** The colour rules QuickTime's decompressors follow (measured with the oracle). */
	private static void units(){
		// Photo JPEG / Motion JPEG A colour conversion: Y Cb Cr -> R G B as QuickTime drew them for DC-only probe blocks with
		// quantiser 1 (tools/qt/JpegProbe grid), whose samples reach the conversion as 128 + 31/32 of their distance, in 1/32 steps
		int[][] probes={{127,128,60,35,174,127},{113,128,80,48,147,114},{127,60,128,127,150,10},{113,80,128,114,130,30},
			{128,127,60,36,176,126},{128,113,80,62,167,102},{60,203,161,107,15,190},{0,128,240,156,0,4},{0,128,128,4,4,4}};
		for(int[] p:probes){
			int y=4096+31*(p[0]-128),cb=4096+31*(p[1]-128),cr=4096+31*(p[2]-128);
			check(JpegDecoder.red(y,cb,cr)==p[3]&&JpegDecoder.green(y,cb,cr)==p[4]&&JpegDecoder.blue(y,cb,cr)==p[5],"JPEG colour "+java.util.Arrays.toString(p));
		}
		// the baseline decoder itself: a 4:2:0 JPEG of odd size written by Java, decoded close to Java's own reading
		try{
			java.awt.image.BufferedImage src=new java.awt.image.BufferedImage(37,29,java.awt.image.BufferedImage.TYPE_INT_RGB);
			for(int y=0;y<29;y++)for(int x=0;x<37;x++)src.setRGB(x,y,(x*7)<<16|(y*8)<<8|((x+y)*3));
			java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();javax.imageio.ImageIO.write(src,"jpeg",out);byte[] jpeg=out.toByteArray();
			JpegDecoder d=JpegDecoder.decode(jpeg,0,jpeg.length);java.awt.image.BufferedImage java=javax.imageio.ImageIO.read(new java.io.ByteArrayInputStream(jpeg));
			check(d.width==37&&d.height==29,"JPEG size");
			int worst=0;for(int y=0;y<29;y++)for(int x=0;x<37;x++){int a=d.rgb[y*37+x],b=java.getRGB(x,y);for(int k=0;k<24;k+=8)worst=Math.max(worst,Math.abs((a>>k&255)-(b>>k&255)));}
			check(worst<=12,"JPEG decoded like Java's reader (largest difference "+worst+")");
		}catch(java.io.IOException e){throw new AssertionError(e);}
		check(JpegDecoder.grey(4096+31*(19-128))==22&&JpegDecoder.grey(4096+31*(18-128))==22&&JpegDecoder.grey(4096+31*127)==251,"JPEG grey");
		check(QuickTimeVideo.rgb555(0x7fff)==0xffffff&&QuickTimeVideo.rgb555(0x4210)==0x848484,"QuickDraw's 16-bit expansion repeats the high bits");
		check(QuickTimeVideo.Cinepak.yuv(100,10,-4)==(92<<16|99<<8|121),"Cinepak colour, one more blue for a negative V: "+Integer.toHexString(QuickTimeVideo.Cinepak.yuv(100,10,-4)));
		check(QuickTimeVideo.Cinepak.yuv(100,10,4)==(108<<16|91<<8|120),"Cinepak colour");
		int[] t=QuickTimeVideo.colorTable(grey(36));check(t[0]==0xffffff&&t[15]==0&&t[1]==0xeeeeee,"4-bit grey ramp");
	}
	private static QuickTimeFile.VideoDescription grey(int depth){
		byte[] d=new byte[86];d[3]=86;d[4]='r';d[5]='a';d[6]='w';d[7]=' ';d[83]=(byte)depth;d[84]=(byte)0xff;d[85]=(byte)0xff;
		return new QuickTimeFile.VideoDescription(d);
	}
	private static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}
}
