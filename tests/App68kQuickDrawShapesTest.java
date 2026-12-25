import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * QdShapes against drawings made by Apple's own QuickDraw (Mac OS 9.0.4 in SheepShaver, Dec 22 2026): ovals, round rectangles, arcs,
 * their frames, lines, polygons and scaled one-bit copies, pixel for pixel. Each row is hexadecimal without its last zeros; *n repeats
 * it. O w h, F w h pen, R w h corner, r w h corner pen, A w h start arc, a .. pen, L from to pen, P points, S1/SR source and result.
 */
public class App68kQuickDrawShapesTest {
	private static final String[] MEASURED={
		"O 11 2: ffe*2",
		"O 13 23: 07 1fc 3fe*2 7ff*3 fff8*9 7ff*3 3fe*2 1fc 07",
		"O 5 10: 7*2 f8*6 7*2",
		"O 17 22: 03e 0ff8 1ffc 3ffe*2 7fff*2 ffff8*8 7fff*2 3ffe*2 1ffc 0ff8 03e",
		"O 21 11: 03fe 1fffc 3fffe 7ffff fffff8*3 7ffff 3fffe 1fffc 03fe",
		"O 7 15: 38 7c*3 fe*7 7c*3 38",
		"O 4 21: 6*4 f*13 6*4",
		"O 3 21: 4*3 e*15 4*3",
		"O 1 21: 8*21",
		"O 18 4: 1ffe ffffc*2 1ffe",
		"F 46 21 1 5: 0000fffc 001fffffe 00fffffffc 03ffffffff 0fffffffffc 1ffc0000ffe 3f00000003f 700000000038 c0000000000c 800000000004*3 c0000000000c 700000000038 3f00000003f 1ffc0000ffe 0fffffffffc 03ffffffff 00fffffffc 001fffffe 0000fffc",
		"F 16 4 1 1: 3ffc 8001*2 3ffc",
		"F 3 16 1 1: 4 0 a*12 0 4",
		"F 16 1 4 2: ffff",
		"F 29 31 1 1: 001fc 00e038 01800c 060003 0c00018 180000c 1000004 2000002*2 4000001*2 c0000018 80000008*7 c0000018 4000001*2 2000002*2 1000004 180000c 0c00018 060003 01800c 00e038 001fc",
		"F 28 3 1 1: 1fffff8 0 1fffff8",
		"R 22 34 29 4: 1fffe fffffc*32 1fffe",
		"R 5 38 15 11: 7*2 f8*34 7*2",
		"R 16 6 17 0: ffff*6",
		"R 19 38 22 4: 1fff ffffe*36 1fff",
		"R 34 5 13 15: 3fffffff ffffffffc*3 3fffffff",
		"R 10 9 15 17: 1e 7f8 ffc*5 7f8 1e",
		"r 37 5 0 3 1 2: fffffffff8*2 8000000008 fffffffff8*2",
		"r 34 15 19 14 1 1: 03fffff 0c00000c 30000003 600000018 400000008 800000004*5 400000008 600000018 30000003 0c00000c 03fffff",
		"r 18 30 10 27 3 4: 0ffc 1ffe 3fff*2 70038*3 60018 e001c*14 60018 70038*3 3fff*2 1ffe 0ffc",
		"r 24 37 13 2 1 2: ffffff*2 fc003f*33 ffffff*2",
		"r 38 12 7 0 1 1: fffffffffc 8000000004*10 fffffffffc",
		"r 38 20 6 26 1 4: 3ffffffff 7ffffffff8*3 c00000000c*2 8000000004*8 c00000000c*2 7ffffffff8*3 3ffffffff",
		"A 43 14 -94 108: 0007ffc 00ffff8 07ffff 1fffff 7ffffe fffffc fffff8*2 0*6",
		"A 18 27 179 372: 01e 07f8 0ffc 1ffe 3fff*2 7fff8*3 ffffc*9 7fff8*3 3fff*2 1ffe 0ffc 07f8 01e",
		"A 44 5 -217 -57: 0*2 000003fffff 0000000fffe 000000001",
		"A 13 44 342 71: 07 0f8 0fc*3 0fe*5 0fc*2 078*3 07*2 06*3 04*2 0*22",
		"A 40 3 118 205: 078 fffff 0ffffffff",
		"A 5 20 6 151: 2 3*3 38*12 3*3 2",
		"A 28 18 -66 -38: 0*6 6 fe ffc fffc fe 0*7",
		"A 13 20 -62 90: 0f8 1f8 3f*2 7f 7e*2 3e 1c 0c 0*10",
		"A 22 29 -347 -117: 00f8 03f8 07f8 0ff 1ff 3ff*2 7ff*2 7fe ffe*5 fe f 8 0*11",
		"A 9 6 -83 -92: 0*3 f 6 2",
		"a 5 47 -141 -151 1 1: 0*12 08*23 88*3 0*2 5*5 0 2",
		"a 15 47 17 376 2 1: 038 044 0c6 082 183 101 3018*2 2008 600c*5 4004 c006*17 4004 600c*5 2008 3018*2 101 183 082 0c6 044 038",
		"a 21 35 168 146 1 3: 0*6 2*2 6*2 4*2 c 8*9 c 4*2 6*2 3*2 18 1c 0f 07e 03f 00f",
		"a 57 17 37 267 1 1: 0*2 0000000000078 0000000000007 1800000000000c 20000000000002 40000000000001 800000000000008*3 40000000000001 20000000000002 1800000000000c 0700000000007 00f0000000078 000fc00001f8 00001ffffc",
		"a 40 26 -302 -348 1 1: 0003ffc 001e0078 00e00007 03000000c 060000006 080000001 1000000008 2 4 4000000002 8000000001*6 4000000002*2 2000000004 1000000008 080000001 060000006 03000000c 00e00007 001e0078 0003ffc",
		"a 26 28 -85 -289 1 1: 003f 0040e 00001 00000c 000006 000002 000001 0000018 0000008*2 0000004*3 8000004*5 4000008*2 6000018 200001 100002 180006 0c000c 02001 01c0e 003f",
		"L 9 27 9 23 2 2: 0*23 006*6 0*35",
		"L 24 24 34 27 1 1: 0*24 000000c 00000038 00000007 00000000e 0*36",
		"L 24 24 24 17 1 1: 0*17 0000008*8 0*39",
		"L 16 23 11 25 4 2: 0*23 0000f 0007f 001fe 001f 0*37",
		"L 24 24 34 18 1 1: 0*18 000000002 000000004 000000018 00000006 00000008 0000003 000000c 0*39",
		"L 44 28 47 33 4 5: 0*28 00000000000f 00000000000f8*2 00000000000fc 00000000000fe 000000000007e*2 000000000003e 000000000001e*2 0*26",
		"L 16 23 43 53 5 1: 0*23 0000f8 00007c 00003e 00001f 00000f8 000007c 000003e 000001f 000000f8 0000007c*2 0000003e 0000001f 0000000f8 00000007c 00000003e 00000001f 00000000f8 000000007c 000000003e*2 000000001f 000000000f8 0000000007c 0000000003e 0000000001f 0000000000f8 00000000007c 00000000003e 00000000001f*2 0*10",
		"L 40 26 40 52 5 3: 0*26 0000000000f8*29 0*9",
		"L 24 24 35 10 1 1: 0*10 000000001 000000002 000000004 000000008 00000001*2 00000002 00000004 00000008*2 0000001 0000002 0000004 0000008*2 0*39",
		"L 23 13 16 20 4 6: 0*13 000001e 000003e 000007e 00000fe 00001fe 00003fe 00007fc 0000ff8 0000ff 0000fe 0000fc 0000f8 0000f 0*38",
		"P 23 7 21 62 42 15 4 61 12 25 39 17: 0*7 000001 0000018 000001e 000001f8 000001fc 000001ff 000001ff8 000001ffe 000001fff8 000001fffc 000001fffc8 000001ffe1 000001ff03 000001f007 0000038006 000004000e 00003c001c 0001fc003c 000ffc0078*2 001ffc00f 001ffc01f 001ffc03f 001ffc07e 001ffc0fe 003ffc0fc 003ffc1fc 003ffc3f8 003ffc7f8 007ffcff 007ffdff*2 007ffffe 007ffbfe 00fff3fc 00ffe3fc 00ffc3f8*2 01ff83f 01ff03f 01fe03e 01fc07e*2 03f807c 03f007c 03e0078 03c0078 078007*2 070006 060006 040006 080004 000004 0*3",
		"P 17 21 61 11 58 30 24 22 30 11: 0*11 0000000000000008 00000000000001f8 0000000800001ff8 000000300001fff 00000070003ffff 000000e003fffff 000001c07ffffff 000007c7fffffff 00000ffffffffff 0000107ffffffff 000000ffffffffe 0000003fffffffe 00000003ffffffe 000000001fffffe 0000000001ffffe 00000000001fffe 000000000001ffc 0000000000000fc 00000000000000c 0*34",
		"P 6 58 50 14 34 43 48 29: 0*16 0000000000008 000000000001 000000000003 000000000006 00000000000c 00000000001c 000000000038 000000000078 0000000000f 0000000001f 0000000003e 0000000007e 000000000fc 000000001f8 000000003f8 000000007f04 00000000ff08 00000001fe3 00000003fe6 00000007fcc 0000000fff8 0000001fff 0000003fee 0000007fcc 000000ff18 000001fe1 000003f82 000007f 00000fe 00001f8 00003f 00007c 0000f8 0001e 0003c 0007 000e 001c 003 006 008 01 0*6",
		"P 52 16 55 6 56 30 1 39 25 40 30 50 42 49: 0*8 00000000000002*3 00000000000006*3 0000000000000e*3 0000000000000f 0000000000001f*3 0000000000003f*3 0000000000007f*4 000000000000ff*2 000000000000fc 000000000001 00000000003e 000000000ffe 00000003fffc 000001fffffc 00007ffffffc 001ffffffff8 07fffffffff8 0007fffffff8 0000003ffff8 0000003ffff 0000001ffff*2 0000000fffe*2 00000007ffe 00000007ffc 00000003ffc 00000003f8 0*14",
		"S1 16 4 1 4: 8*4",
		"S1 31 4 19 4: e7f5c 35fdc bfeda b574e",
		"S1 16 5 16 20: b0bd*4 0ed3*4 9dbf*4 dc91*4 b553*4",
		"S1 16 4 3 4: e*4",
		"S1 16 16 16 8: beff ddbf ffdf fbf2 bd9f ff4b fe72 76d",
		"S1 2 4 15 4: ff 0 ff fffe",
		"S1 16 5 16 6: b0bd 0ed3 9dbf*2 dc91 b553",
		"S1 5 4 47 4: ff801ffffc 0000000003fe ff80000ffffe ffffe00ffffe",
		"SR 18 10 26 11 13 38: 0*11 0003ef 001127*2 001fc7 0001e8*2 001e3 000ec1*2 001ee9 001e2f*2 001fc6 001ffe*2 001fcf 0001f1*2 001d28 00133 000ff*2 0002d 001dd9*2 001edf 001dd1*2 000e08 000ede*2 000008 000f11*2 0002f8 001de8*2 000dc8 0*15",
		"SR 4 33 13 8 43 25: 0*8 00694774600d*2 00fe3cbc7a41c*2 009f047e2453*2 0087c07c07dec*2 000844be58332*2 00e67f35878de*2 009837f43fa3e 00e904f618202*2 00e0c47c058*2 00f1008c23ccc*2 007740b3bdd1c*2 001700c4584f*2 00efb778058fe*2 0*31",
		"SR 4 16 26 7 29 29: 0*7 006ccc79c 01ff03e6f 019fc061f 0183fc01f 000c0c66f*2 01e30ff8c 019c027fc 01ecc067c 01e03c61f 01f0c0063 0073cc06c 0013c007 01eff279f*2 01ef32073 001cc266 00033007c 01ecfd99f 000003ff 01e33c19f 01fc0e783 001c01f9f 00033380f*2 007c3fe0f 0070f218f 018fce78f 006f3e18 0*28",
		"SR 18 36 9 4 21 1: 0*4 0fffff8 0*59",
	};

	public static void main(String[] args) {
		for(String line:MEASURED)drawing(line);
		scaling();angles();
		System.out.println("App68kQuickDrawShapesTest passed ("+MEASURED.length+" drawings)");
	}

	private static void drawing(String line) {
		String name=line.substring(0,line.indexOf(':'));String[] words=name.split(" ");int[] a=new int[words.length-1];
		for(int i=0;i<a.length;i++)a[i]=Integer.parseInt(words[i+1]);
		int width=64,height=64;boolean[][] drawn;
		if(words[0].startsWith("S")){
			boolean both=words[0].equals("SR");int from=both?a[0]:0,sw=a[both?1:0],sh=a[both?2:1],to=both?a[3]:0,dw=a[both?4:2],dh=a[both?5:3];
			if(!both)height=dh;drawn=scaled(from,sw,sh,to,dw,dh,height);
		}else{
			QdShapes shape;char kind=words[0].charAt(0);
			if(kind=='L')shape=QdShapes.line(a[0],a[1],a[2],a[3],a[4],a[5]);
			else if(kind=='P'){int n=a.length/2;int[] h=new int[n],v=new int[n];for(int i=0;i<n;i++){h[i]=a[2*i];v[i]=a[2*i+1];}shape=QdShapes.inside(QdShapes.closed(h,v));}
			else{
				width=a[0];height=a[1];boolean corners=kind=='R'||kind=='r',arc=kind=='A'||kind=='a';int ow=corners?a[2]:width,oh=corners?a[3]:height;
				shape=QdShapes.roundRect(0,0,width,height,ow,oh);
				if(kind=='F'||kind=='r'||kind=='a')shape=shape.frame(0,0,width,height,ow,oh,a[a.length-2],a[a.length-1]);
				if(arc)shape=shape.arc(0,0,width,height,a[2],a[3]);
			}
			drawn=new boolean[height][width];
			for(int i=0;i<shape.rows.length;i++){int[] row=shape.rows[i];int v=shape.top+i;if(v<0||v>=height)continue;
				for(int j=0;j<row.length;j+=2)for(int h=Math.max(0,row[j]);h<Math.min(width,row[j+1]);h++)drawn[v][h]=true;}
		}
		List<String> expected=new ArrayList<String>();
		for(String part:line.substring(line.indexOf(':')+2).split(" ")){int star=part.indexOf('*');
			for(int n=star<0?1:Integer.parseInt(part.substring(star+1));n>0;n--)expected.add(star<0?part:part.substring(0,star));}
		check(expected.size()==height,name+": "+expected.size()+" rows");
		for(int v=0;v<height;v++)check(expected.get(v).equals(hex(drawn[v])),name+", row "+v+": "+hex(drawn[v])+", Apple's "+expected.get(v));
	}
	private static String hex(boolean[] row) {
		StringBuilder s=new StringBuilder();
		for(int i=0;i<row.length;i+=4){int d=0;for(int j=0;j<4;j++)if(i+j<row.length&&row[i+j])d|=8>>j;s.append(Character.forDigit(d,16));}
		int end=s.length();while(end>1&&s.charAt(end-1)=='0')end--;return s.substring(0,end);
	}

	/** The one-bit source of the measurements, 64 x 64 of noise, copied as CopyBits does it. */
	private static boolean[][] scaled(int from,int sw,int sh,int to,int dw,int dh,int height) {
		int[] noise=new int[64*64];int seed=99;
		for(int i=0;i<512;i++){seed=seed*1103515245+12345;for(int b=0;b<8;b++)noise[i*8+b]=seed>>>16>>>(7-b)&1;}
		int[] source=new int[sw*sh];for(int y=0;y<sh;y++)for(int x=0;x<sw;x++)source[y*sw+x]=noise[(from+y)*64+from+x];
		int[] picked=QdShapes.highest(source,sw,sh,dw,dh);int w=Math.min(sw,dw),h=Math.min(sh,dh);
		boolean[][] drawn=new boolean[height][64];
		for(int y=0;y<dh&&to+y<height;y++)for(int x=0;x<dw&&to+x<64;x++)drawn[to+y][to+x]=source[picked[QdShapes.source(y,h,dh)*w+QdShapes.source(x,w,dw)]]!=0;
		return drawn;
	}

	private static void scaling() {
		int[] taken=new int[7];for(int i=0;i<7;i++)taken[i]=QdShapes.source(i,16,7)+1;
		check(Arrays.equals(taken,new int[]{2,5,7,9,11,14,16}),"16 to 7 pixels take "+Arrays.toString(taken));
		int[] row=new int[16];for(int i=0;i<16;i++)row[i]=~(i+1)&0xffffff;
		int[] mean=QdShapes.mean(row,16,1,7,1,false);for(int i=0;i<7;i++)mean[i]=~mean[i]&0xffffff;
		check(Arrays.equals(mean,new int[]{2,4,7,9,11,13,16}),"32-bit pixels averaged: "+Arrays.toString(mean));
		check(QdShapes.scaled(-37,74,53)==-27&&QdShapes.scaled(-9,2,33)==-149&&QdShapes.scaled(5,10,7)==4,"MapPt rounds a half away from zero");
		check(QdShapes.scaledSize(1,100,10)==1&&QdShapes.scaledSize(0,100,10)==0,"ScalePt leaves at least 1");
	}
	private static void angles() {
		check(QdShapes.slopeFromAngle(0)==0&&QdShapes.slopeFromAngle(45)==-65536&&QdShapes.slopeFromAngle(135)==65536,"slopes of 0, 45 and 135 degrees");
		check(QdShapes.slopeFromAngle(89)==-3754544&&QdShapes.slopeFromAngle(1)==-1144&&QdShapes.slopeFromAngle(95)==749079,"SlopeFromAngle's own table");
	}
	private static void check(boolean ok,String what) {if(!ok)throw new AssertionError(what);}
}
