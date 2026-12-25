import java.awt.Color;
import java.awt.Graphics2D;
import java.awt.image.BufferedImage;
import java.io.File;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.InetAddress;
import java.net.ServerSocket;
import java.net.Socket;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;

/**
 * Open Transport and QuickTime as Frédéric Rinaldi's externals use them from HyperCard (XCMDs_Rinaldi, Oct 18 2026).
 * Open Transport (GetHTTP, EthernetAddress): ExpandMem is a System-heap Ptr of $1E8 bytes (the Shared Library Manager glue
 * replaced a smaller one and lost the globals at +$10C); a CodeWarrior A4 code resource whose Apple glue addresses its stub
 * records from A5 binds them through the records at A4; a C glue call's pointer result is in A0 too; the external's A5 world
 * has room above A5; sync TCP works in an external's VM; an "enet" endpoint binds to the host's hardware address. QuickTime
 * (CreateThumbnail, CompressPictFile, MovieMediaType, PictInfos ...): an external sees QuickTime 4.0.3 (qtim), 'qtrs' 0 and
 * ICM version 19; CompressPicture / CompressPictureFile make a Photo JPEG picture ($8200); MakeThumbnailFromPicture,
 * AddFilePreview and the 'pmak' preview maker. Headless; the externals and glue are assembled here.
 */
public class App68kRinaldiOtQtTest {
	private static final int TOP=0x00fff000;
	static final String UTILS="OTClnt$LclUtils",CLIENT="OTClnt$LclClnt";

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-rinaldi-otqt").toFile().getCanonicalFile();
		try{
			OStack stack=App68kRinaldiXcmdTest.stackIn(new File(dir,"S"),"S");
			glueLinkedFromA4();
			a4GlueExternal(stack);
			openTransportInExternalVm(stack);
			quickTimeGestalt(stack);
			compressPicture(stack);
			thumbnailsAndPreviews(stack,new File(dir,"S"));
		}finally{deleteTree(dir);}
		System.out.println("App68kRinaldiOtQtTest passed");
		System.exit(0);
	}

	// ------------------------------------------------------------------ Open Transport

	/**
	 * A code resource as CodeWarrior links GetHTTP: its SetUpA4 (A4 = start + globals), a stub record for function
	 * {@code index} of {@code set} among the A4 globals at {@code REC}, and Apple's stub that addresses it as REC(A5). The
	 * external checks GetPtrSize(ExpandMem), relocates the record's class pointer, calls the stub as OTCreateConfiguration("enet")
	 * and returns 1000 (ExpandMem $1E8) + 100 (A5+REC still empty) + 10 (the A4 record bound) + 1 (a configuration came back).
	 */
	static final int REC=0x20;
	static byte[] a4External(String set,int index){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.label("start");
		a.w(0x2f0c);                                      // MOVE.L A4,-(SP)
		a.branch(0x61,"setupA4");                         // BSR.W SetUpA4
		a.w(0x7e00);                                      // MOVEQ #0,D7
		a.w(0x2078,0x02b6,0xa021);                        // MOVEA.L ExpandMem,A0; _GetPtrSize
		a.w(0x0c80).l(0x1e8);a.branch(0x66,"l1");a.w(0x0647,1000); // CMPI.L #$1E8,D0; BNE; ADDI.W #1000,D7
		a.label("l1");
		a.leaPc("start",0);a.w(0x2008,0xd1ac,REC+4);       // relocate: ADD.L start,REC+4(A4)
		a.w(0x598f);a.peaPc("enet");a.branch(0x61,"stub"); // OTCreateConfiguration("enet"): result slot, the string, the stub
		a.w(0x201f,0x4a80);a.branch(0x67,"l2");            // MOVE.L (SP)+,D0; TST.L D0; BEQ
		a.w(0x0c80).l(-1);a.branch(0x67,"l2");a.w(0x5247); // CMPI.L #-1,D0; BEQ; ADDQ.W #1,D7
		a.label("l2");
		a.w(0x4aac,REC);a.branch(0x67,"l3");a.w(0x0647,10); // TST.L REC(A4): the record the stub bound
		a.label("l3");
		a.w(0x4aad,REC);a.branch(0x66,"l4");a.w(0x0647,100); // TST.L REC(A5): untouched
		a.label("l4");
		a.w(0x2007,0x285f);                               // MOVE.L D7,D0; MOVEA.L (SP)+,A4
		returnD0(a);
		a.label("setupA4");
		a.leaPc("start",0);a.w(0xd1fc).l("globals");a.w(0x2008,0xa055,0xc18c,0x4e75); // LEA start(PC),A0; ADDA.L #globals,A0; MOVE.L A0,D0; _StripAddress; EXG D0,A4; RTS
		a.label("stub");
		a.w(0x41ed,REC,0x2010,0x6704,0x2040,0x4ed0,0x4efa,0x0002); // LEA REC(A5),A0; MOVE.L (A0),D0; BEQ.S; MOVEA.L D0,A0; JMP (A0); JMP dispatch(PC)
		a.w(0x2278,0x02b6,0x2269,0x010c,0x2269,0x0088,0x4ed1);    // dispatch: the ASLM globals' __SLM11FuncDispatch
		a.label("enet");a.bytes("enet\0".getBytes(StandardCharsets.ISO_8859_1));
		a.label("cvr");for(int i=0;i<6;i++)a.w(0);a.w(0x0100,0x0100);a.bytes((set+"\0").getBytes(StandardCharsets.ISO_8859_1));
		a.label("globals");for(int i=0;i<REC/2;i++)a.w(0);
		a.l(0).l("cvr").l(0).w(index);                    // the stub record: cache, class vector record, reserved, index
		for(int i=0;i<16;i++)a.w(0);
		return a.assemble();
	}

	/** OpenTransport68k.linkA4Stubs changes the stub's LEA d(A5) to d(A4) only where A4+d holds a record of a known function set. */
	static void glueLinkedFromA4(){
		byte[] code=a4External(UTILS,16);
		int lea=indexOf(code,new byte[]{0x41,(byte)0xed,0,REC,0x20,0x10});
		check(lea>0,"the assembled stub");
		check(OpenTransport68k.linkA4Stubs(code)==1&&(code[lea+1]&0xff)==0xec,"the stub addresses its record from A4");
		byte[] unknown=a4External("NoSuch$Set",16);
		check(OpenTransport68k.linkA4Stubs(unknown)==0,"a record of an unknown function set is left alone");
		byte[] noA4=a4External(UTILS,16);int setup=indexOf(noA4,new byte[]{(byte)0xc1,(byte)0x8c,0x4e,0x75});noA4[setup]=0x4e;noA4[setup+1]=0x71; // no EXG D0,A4: not an A4 resource
		check(OpenTransport68k.linkA4Stubs(noA4)==0,"code without CodeWarrior's SetUpA4 is left alone");
	}

	/** GetHTTP's arrangement run as an external: ExpandMem is a $1E8-byte Ptr, the stub binds through A4, the A5 world above A5 is empty. */
	static void a4GlueExternal(OStack stack) throws Exception {
		String r=run(stack,"A4Glue",a4External(UTILS,16));
		check("1111".equals(r),"A4-linked Open Transport glue in an external: "+r+" (1000 ExpandMem size, 100 A5 world untouched, 10 bound at A4, 1 configuration)");
	}

	/**
	 * In an external's VM: OTAllocMem's pointer comes back in A0 as well as D0 (GetHTTP's receive buffer), a TCP request and
	 * reply against a local server (sync and blocking, as GetHTTP does it), and an "enet" endpoint bound with an AF_8022
	 * address, which returns the host's hardware address (EthernetAddress) or kENXIOErr without one.
	 */
	static void openTransportInExternalVm(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory m=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		Toolbox68k tb=api.application();
		// the A5 world an external runs with has HyperCard's room above A5, zeroed: GetHTTP's glue keeps its globals up to A5+$1A6
		tb.openA5World(cpu);int a5=tb.externalA5World();
		check(cpu.a[5]==a5&&m.blockSize(a5)>=Toolbox68k.A5_WORLD_ABOVE,"the A5 world reaches A5+$"+Integer.toHexString(m.blockSize(a5)));
		for(int i=0x20;i<0x1a8;i+=4)check(m.readLong(a5+i)==0,"A5+$"+Integer.toHexString(i)+" is zero");
		int client=m.allocate(36,4);m.fill(client,36,0);
		check(c(m,cpu,UTILS,3,1,client)==0,"InitOpenTransport");
		int p=c(m,cpu,UTILS,1,100,client);
		check(p!=0&&cpu.a[0]==p,"OTAllocMem's pointer is in A0 too: D0 $"+Integer.toHexString(p)+" A0 $"+Integer.toHexString(cpu.a[0]));
		// TCP
		final ServerSocket server=new ServerSocket(0,4,InetAddress.getLoopbackAddress());
		final String[] request={null};
		Thread t=new Thread(()->{try(Socket s=server.accept()){InputStream in=s.getInputStream();byte[] b=new byte[256];int n=in.read(b);request[0]=n>0?new String(b,0,n,StandardCharsets.ISO_8859_1):"";
			OutputStream out=s.getOutputStream();out.write("HTTP/1.0 200 OK\r\n\r\nHello from the host".getBytes(StandardCharsets.ISO_8859_1));out.flush();}catch(Exception e){e.printStackTrace();}});
		t.setDaemon(true);t.start();
		int err=m.allocate(4,4);
		int cfg=pascal(m,cpu,UTILS,16,cstring(m,"tcp"));
		int ep=c(m,cpu,CLIENT,29,cfg,0,0,err,client);
		check(ep!=0&&m.readLong(err)==0,"OTOpenEndpoint tcp "+m.readLong(err));
		check(pascal(m,cpu,CLIENT,13,ep)==0&&pascal(m,cpu,CLIENT,11,ep)==0,"OTSetSynchronous, OTSetBlocking");
		check(pascal(m,cpu,CLIENT,41,ep,0,0)==0,"OTBind");
		int addr=m.allocate(16,4);m.fill(addr,16,0);m.writeWord(addr,2);m.writeWord(addr+2,server.getLocalPort());m.writeLong(addr+4,0x7f000001);
		int call=m.allocate(40,4);m.fill(call,40,0);m.writeLong(call,16);m.writeLong(call+4,16);m.writeLong(call+8,addr);
		check(pascal(m,cpu,CLIENT,43,ep,call,0)==0,"OTConnect to the local server");
		String get="GET /index.html HTTP/1.0\r\n\r\n";
		check(pascal(m,cpu,CLIENT,51,ep,cstring(m,get),get.length(),0)==get.length(),"OTSnd");
		int buf=m.allocate(256,4),flags=m.allocate(4,4);StringBuilder reply=new StringBuilder();
		for(int i=0;i<20;i++){int n=pascal(m,cpu,CLIENT,52,ep,buf,256,flags);if(n<=0)break;reply.append(new String(m.readBytes(buf,n),StandardCharsets.ISO_8859_1));}
		check(reply.toString().endsWith("Hello from the host"),"the reply: "+reply);
		check(request[0]!=null&&request[0].startsWith("GET /index.html"),"the request reached the server: "+request[0]);
		c(m,cpu,CLIENT,9,ep,client);server.close();
		// enet
		cfg=pascal(m,cpu,UTILS,16,cstring(m,"enet"));
		ep=c(m,cpu,CLIENT,29,cfg,0,0,err,client);
		byte[] hw=((OpenTransport)tb.openTransport()).hardwareAddress();
		if(hw==null){check(ep==0&&m.readLong(err)==OpenTransport.NO_SUCH_DEVICE,"no Ethernet port: kENXIOErr "+m.readLong(err));return;}
		check(ep!=0&&m.readLong(err)==0,"OTOpenEndpoint enet "+m.readLong(err));
		int reqBuf=m.allocate(16,2);m.fill(reqBuf,16,0);m.writeWord(reqBuf,0x2008);m.writeWord(reqBuf+8,0x8888);
		int retBuf=m.allocate(16,2);m.fill(retBuf,16,0);
		int req=m.allocate(16,4);m.fill(req,16,0);m.writeLong(req+4,10);m.writeLong(req+8,reqBuf);
		int ret=m.allocate(16,4);m.fill(ret,16,0);m.writeLong(ret,16);m.writeLong(ret+8,retBuf);
		check(pascal(m,cpu,CLIENT,41,ep,req,ret)==0,"OTBind enet");
		check(m.readLong(ret+4)==10&&m.readWord(retBuf)==0x2008&&m.readWord(retBuf+8)==0x8888,"the bound T8022Address keeps the family and the SAP");
		check(java.util.Arrays.equals(m.readBytes(retBuf+2,6),hw),"the bound address is the host's hardware address");
		c(m,cpu,CLIENT,9,ep,client);
	}

	// ------------------------------------------------------------------ QuickTime

	/** An external's Gestalt: QuickTime 4.0.3, 'qtrs' 0 (no PowerPC QuickTimeLib for 68K code), 'icmp' = CodecManagerVersion = 19. */
	static void quickTimeGestalt(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory m=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		int[] qtim=gestalt(api,cpu,"qtim"),qtrs=gestalt(api,cpu,"qtrs"),icmp=gestalt(api,cpu,"icmp");
		check(qtim[0]==0&&qtim[1]==0x04038000,"qtim "+Integer.toHexString(qtim[1]));
		check(qtrs[0]==0&&qtrs[1]==0,"qtrs defined, 0: "+qtrs[0]+" "+qtrs[1]);
		check(icmp[0]==0&&icmp[1]==19,"icmp "+icmp[1]);
		int out=m.allocate(4,2);
		check(icm(m,api,cpu,0x00,new int[]{out,4})==0&&m.readLong(out)==19,"CodecManagerVersion "+m.readLong(out));
	}

	/** CompressPicture: a Photo JPEG picture over the same frame ($8200, ImageDescription 'jpeg') that draws the same colours; an unknown codec is noCodecErr. */
	static void compressPicture(OStack stack) throws Exception {
		Object[] v=vm(stack);M68kMemory m=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		byte[] source=HCResourceExport.pict(halves(64,48));
		int src=api.createHandle(source),dst=api.createHandle(new byte[0]);
		check(icm(m,api,cpu,0x24,new int[]{src,4},new int[]{dst,4},new int[]{0x300,4},new int[]{0x6a706567,4})==0,"CompressPicture 'jpeg'");
		byte[] compressed=api.handleContents(dst);
		check(java.util.Arrays.equals(java.util.Arrays.copyOfRange(compressed,2,10),java.util.Arrays.copyOfRange(source,2,10)),"the same picture frame");
		int op=indexOf(compressed,new byte[]{(byte)0x82,0x00});
		check(op>0&&indexOf(compressed,"jpeg".getBytes(StandardCharsets.ISO_8859_1))>op&&indexOf(compressed,new byte[]{(byte)0xff,(byte)0xd8,(byte)0xff})>op,"a CompressedQuickTime opcode with JPEG data");
		BufferedImage drawn=api.quickDraw().renderPicture(compressed);
		check(drawn!=null&&drawn.getWidth()==64&&drawn.getHeight()==48,"the compressed picture draws");
		check(near(drawn.getRGB(10,24),0xff0000)&&near(drawn.getRGB(54,24),0x0000ff),"its colours: "+Integer.toHexString(drawn.getRGB(10,24))+" "+Integer.toHexString(drawn.getRGB(54,24)));
		check(icm(m,api,cpu,0x24,new int[]{src,4},new int[]{dst,4},new int[]{0x200,4},new int[]{0x78797a7a,4})==-8961,"an unknown codec is noCodecErr");
	}

	/**
	 * CompressPictureFile over one open PICT file (CompressPictFile without a destination; the 512-byte header stays),
	 * MakeThumbnailFromPicture (80 pixels at most, aspect kept), AddFilePreview ('pnot' 0 naming the PICT it added) and the
	 * 'pmak' preview maker (CreateThumbnail) on a picture file.
	 */
	static void thumbnailsAndPreviews(OStack stack,File folder) throws Exception {
		Object[] v=vm(stack);M68kMemory m=(M68kMemory)v[0];Mac68kApi api=(Mac68kApi)v[1];M68kCpu cpu=(M68kCpu)v[2];
		Toolbox68k tb=api.application();
		byte[] picture=HCResourceExport.pict(halves(200,100));
		byte[] file=new byte[512+picture.length];for(int i=0;i<512;i++)file[i]=(byte)i;System.arraycopy(picture,0,file,512,picture.length);
		File pict=new File(folder,"Halves.pict");Files.write(pict.toPath(),file);
		// CompressPictureFile in place
		int pb=m.allocate(80,2),name=m.allocate(64,2);m.fill(pb,80,0);pascalString(m,name,"Halves.pict");
		m.writeLong(pb+18,name);m.writeByte(pb+27,3);cpu.a[0]=pb;api.handle(cpu,0xa000,0x1010); // PBOpen, fsRdWrPerm
		check((short)m.readWord(pb+16)==0,"PBOpen "+(short)m.readWord(pb+16));
		int refNum=m.readWord(pb+24);
		check(icm(m,api,cpu,0x26,new int[]{refNum,2},new int[]{refNum,2},new int[]{0x200,4},new int[]{0x6a706567,4})==0,"CompressPictureFile");
		cpu.a[0]=pb;api.handle(cpu,0xa001,0x1012); // PBClose
		byte[] after=Files.readAllBytes(pict.toPath());
		check(after.length>512&&java.util.Arrays.equals(java.util.Arrays.copyOf(after,512),java.util.Arrays.copyOf(file,512)),"the file header stays");
		check(indexOf(after,new byte[]{(byte)0x82,0x00})>512&&indexOf(after,"jpeg".getBytes(StandardCharsets.ISO_8859_1))>512,"the file holds a Photo JPEG picture now");
		// MakeThumbnailFromPicture
		int src=api.createHandle(picture),thumb=api.createHandle(new byte[10]);
		check(icm(m,api,cpu,0x2a,new int[]{src,4},new int[]{0,2},new int[]{thumb,4},new int[]{-1,4})==0,"MakeThumbnailFromPicture");
		int[] frame=PictureCompression68k.frameOf(api.handleContents(thumb));
		check(frame[3]-frame[1]==80&&frame[2]-frame[0]==40,"an 80x40 thumbnail: "+java.util.Arrays.toString(frame));
		// AddFilePreview into a resource file
		pascalString(m,name,"Preview.rsrc");
		cpu.a[7]=TOP-4;m.writeLong(cpu.a[7],name);api.handle(cpu,0xa9b1,0x1014); // CreateResFile
		cpu.a[7]=TOP-6;m.writeWord(cpu.a[7]+4,0);m.writeLong(cpu.a[7],name);api.handle(cpu,0xa997,0x1016); // OpenResFile
		int res=(short)m.readWord(TOP-2);
		check(res>0,"OpenResFile "+res);
		check(icm(m,api,cpu,0x46,new int[]{res,2},new int[]{0x50494354,4},new int[]{thumb,4})==0,"AddFilePreview");
		byte[] pnot=tb.resources.resourceData(res,0x706e6f74,0);
		check(pnot!=null&&pnot.length==12&&MacApp68k.u4(pnot,6)==0x50494354,"'pnot' 0 names a PICT");
		byte[] preview=tb.resources.resourceData(res,0x50494354,(short)MacApp68k.u2(pnot,10));
		check(java.util.Arrays.equals(preview,api.handleContents(thumb)),"the preview is the thumbnail");
		cpu.a[7]=TOP-2;m.writeWord(cpu.a[7],res);api.handle(cpu,0xa99a,0x1018); // CloseResFile
		// the preview maker on the (now compressed) picture file
		Components68k.Component maker=tb.components.find(PictureCompression68k.PMAK,0);
		check(maker!=null,"a 'pmak' component is registered");
		int ci=tb.components.open(maker),spec=m.allocate(80,2),type=m.allocate(4,2),result=m.allocate(4,2);
		tb.files.fileManager.writeFSSpec(spec,pict);
		check(tb.components.call(ci,2,new int[]{type,4},new int[]{result,4},new int[]{spec,4},new int[]{-1,4})==0,"PreviewMakePreview");
		check(m.readLong(type)==0x50494354,"a PICT preview");
		frame=PictureCompression68k.frameOf(api.handleContents(m.readLong(result)));
		check(frame[3]-frame[1]==80&&frame[2]-frame[0]==40,"of the picture in the file: "+java.util.Arrays.toString(frame));
		Files.write(new File(folder,"plain.txt").toPath(),"no picture".getBytes(StandardCharsets.US_ASCII));
		tb.files.fileManager.writeFSSpec(spec,new File(folder,"plain.txt"));
		check(tb.components.call(ci,2,new int[]{type,4},new int[]{result,4},new int[]{spec,4},new int[]{-1,4})==-2048,"a file without a picture: noMovieFound (\"No picture datas in file\")");
		tb.components.close(ci);
	}

	// ------------------------------------------------------------------ helpers

	/** An external's VM for {@code stack}, its Toolbox set up (low memory, the resource chain) by a first trap. */
	private static Object[] vm(OStack stack) throws Exception {
		M68kMemory memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory,stack);M68kCpu cpu=new M68kCpu(memory,0x1000,api);
		cpu.a[7]=TOP-4;api.handle(cpu,0xa975,0x1000); // _TickCount
		return new Object[]{memory,api,cpu};
	}

	/** A picture of {@code w} x {@code h}: the left half red, the right half blue. */
	static BufferedImage halves(int w,int h){
		BufferedImage image=new BufferedImage(w,h,BufferedImage.TYPE_INT_RGB);Graphics2D g=image.createGraphics();
		g.setColor(Color.RED);g.fillRect(0,0,w/2,h);g.setColor(Color.BLUE);g.fillRect(w/2,0,w-w/2,h);g.dispose();return image;
	}
	static boolean near(int argb,int rgb){for(int s=0;s<24;s+=8)if(Math.abs((argb>>s&0xff)-(rgb>>s&0xff))>40)return false;return true;}

	/** An Image Compression Manager call ($AAA3, D0 = selector): the OSErr; {@code args} {value,size} in declaration order. */
	static int icm(M68kMemory m,Mac68kApi api,M68kCpu cpu,int selector,int[]... args) throws Exception {
		cpu.a[7]=TOP-2;m.writeWord(cpu.a[7],0x7fff);
		for(int[] a:args){if(a[1]==2){cpu.a[7]-=2;m.writeWord(cpu.a[7],a[0]);}else{cpu.a[7]-=4;m.writeLong(cpu.a[7],a[0]);}}
		cpu.d[0]=selector;api.handle(cpu,0xaaa3,0x1020);
		check(cpu.a[7]==TOP-2,"ICM selector $"+Integer.toHexString(selector)+" pops its arguments");
		return (short)m.readWord(TOP-2);
	}
	/** Gestalt: {error, response}. */
	static int[] gestalt(Mac68kApi api,M68kCpu cpu,String selector) throws Exception {
		cpu.d[0]=ResourceFile68k.fourcc(selector);cpu.a[0]=0;api.handle(cpu,0xa1ad,0x1022);return new int[]{(short)cpu.d[0],cpu.a[0]};
	}

	/** An ASLM stub for function {@code index} of {@code set} with absolute addressing (the glue EthernetAddress links). */
	static int stub(M68kMemory m,String set,int index) throws Exception {
		int cvr=m.allocate(64,4);m.fill(cvr,64,0);m.writeWord(cvr+12,0x0100);m.writeWord(cvr+14,0x0100);m.load(cvr+16,(set+"\0").getBytes(StandardCharsets.ISO_8859_1));
		int rec=m.allocate(16,4);m.fill(rec,16,0);m.writeLong(rec+4,cvr);m.writeWord(rec+12,index);
		int code=m.allocate(32,2);
		int[] words={0x41f9,rec>>>16,rec&0xffff,0x2010,0x6704,0x2040,0x4ed0,0x2278,0x02b6,0x2269,0x010c,0x2269,0x0088,0x4ed1};
		for(int i=0;i<words.length;i++)m.writeWord(code+2*i,words[i]);
		return code;
	}
	/** A C call through the glue: arguments as longs, right to left, the caller pops; D0. */
	static int c(M68kMemory m,M68kCpu cpu,String set,int index,int... args) throws Exception {
		int code=stub(m,set,index);cpu.a[7]=TOP-4;int sp=cpu.a[7];
		for(int i=args.length-1;i>=0;i--)cpu.pushLong(args[i]);
		cpu.call(code);cpu.a[7]=sp;return cpu.d[0];
	}
	/** A Pascal call with long arguments and a long result. */
	static int pascal(M68kMemory m,M68kCpu cpu,String set,int index,int... args) throws Exception {
		int code=stub(m,set,index);cpu.a[7]=TOP-4;int sp=cpu.a[7];
		cpu.a[7]-=4;
		for(int a:args)cpu.pushLong(a);
		cpu.callPascal(code,args.length*4);
		int r=m.readLong(cpu.a[7]);cpu.a[7]=sp;return r;
	}
	static int cstring(M68kMemory m,String s) throws Exception {int a=m.allocate(s.length()+2,2);m.load(a,(s+"\0").getBytes(StandardCharsets.ISO_8859_1));return a;}
	static void pascalString(M68kMemory m,int at,String s) throws Exception {byte[] b=s.getBytes(StandardCharsets.ISO_8859_1);m.writeByte(at,b.length);m.load(at+1,b);}

	/** Puts D0 as a decimal string into the external's return value (NumToStr, then PasToZero) and returns. */
	private static void returnD0(Mini68kAssembler a){
		a.w(0x206f,0x0004,0x2140,0x0050);  // inArgs[0] = D0
		a.leaPc("buf",1);a.w(0x2149,0x0054); // inArgs[1] = buf
		a.w(0x317c,0x000e,0x004c,0x2268,0x0048,0x4e91); // request 14 NumToStr
		a.w(0x206f,0x0004);a.leaPc("buf",1);a.w(0x2149,0x0050); // inArgs[0] = buf
		a.w(0x317c,0x0007,0x004c,0x2268,0x0048,0x4e91); // request 7 PasToZero
		a.w(0x206f,0x0004,0x2168,0x0070,0x0042,0x4e75); // returnValue = outArgs[0]; RTS
		a.label("buf");for(int i=0;i<128;i++)a.w(0);
	}
	private static String run(OStack stack,String name,byte[] code,String... params) throws Exception {
		File f=new File(stack.file.getParentFile(),"XFCN_68k_1_"+name+".data");Files.write(f.toPath(),code);
		return Xcmd68k.execute(f,params,StackTextEncoding.ROMAN,stack);
	}
	static int indexOf(byte[] b,byte[] what){outer:for(int i=0;i+what.length<=b.length;i++){for(int j=0;j<what.length;j++)if(b[i+j]!=what[j])continue outer;return i;}return -1;}
	private static void check(boolean condition,String what){if(!condition)throw new AssertionError(what);}
	private static void deleteTree(File f){File[] kids=f.listFiles();if(kids!=null)for(File k:kids)deleteTree(k);f.delete();}
}
