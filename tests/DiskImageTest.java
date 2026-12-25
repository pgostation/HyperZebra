import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Disk images ({@link DiskImage}, {@link HfsVolume}, {@link DiskImages}): small HFS and MFS volumes built here byte by byte,
 * bare and inside Disk Copy 4.2, Disk Copy 6 (NDIF, ADC-compressed) and DART containers, read back and extracted with both forks
 * and Finder info; a self-mounting image (NDIF behind a small program) and a Disk Copy 4.2 image in MacBinary; two disks
 * of one name; the File Manager treats a mounted image as a locked volume.
 */
public final class DiskImageTest {
	private static final int PB=0x2000,NAME=0x2100,BUFFER=0x2200;
	private static M68kMemory memory;private static M68kCpu cpu;private static FileManager68k fm;
	private static final byte[] DATA=pattern(1500,7),RSRC=pattern(100,3),SPLIT=pattern(1800,5);

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-diskimage").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());

		// ADC: literals, a short copy and a long copy
		byte[] adc={(byte)0x82,'a','b','c',(byte)(((3-3)<<2)|0),2,(byte)0x45,0,2}; // "abc", copy 3 from 3 back, copy 9 from 3 back
		assertEquals("abcabcabcabcabc",new String(DiskImage.adc(adc,15),StandardCharsets.US_ASCII),"ADC decodes literals and both copy forms");

		// a bare HFS volume
		byte[] hfs=hfsVolume();
		File raw=new File(dir,"raw.dsk");Files.write(raw.toPath(),hfs);
		assertTrue(DiskImage.recognizes(raw),"a raw HFS volume is a disk image");
		try(DiskImage image=DiskImage.open(raw)){checkHfs(image);assertEquals("raw",image.container,"no container");}

		// HFS Plus, bare and inside an HFS wrapper (as Mac OS 8.1-9 formatted it): Unicode names, GMT dates
		byte[] plus=hfsPlusVolume();
		File plusFile=new File(dir,"plus.dsk");Files.write(plusFile.toPath(),plus);
		byte[] wrapped=new byte[16*512+plus.length];System.arraycopy(plus,0,wrapped,16*512,plus.length);
		int mdb=1024;put2(wrapped,mdb,0x4244);put4(wrapped,mdb+20,512);put2(wrapped,mdb+28,16);put2(wrapped,mdb+124,0x482B);put2(wrapped,mdb+126,0);put2(wrapped,mdb+128,plus.length/512);
		File wrappedFile=new File(dir,"wrapped.dsk");Files.write(wrappedFile.toPath(),wrapped);
		for(File f:new File[]{plusFile,wrappedFile})try(DiskImage image=DiskImage.open(f)){
			assertEquals("HFS Plus",image.volume.kind,f.getName()+": HFS Plus volume");
			assertEquals("Plus Disk",image.volume.unicodeName,f.getName()+": volume name");
			DiskImage.Entry folder=unicodeChild(image.volume.root,"フォルダ");
			assertTrue(folder!=null&&folder.folder,f.getName()+": Unicode folder name");
			DiskImage.Entry hello=unicodeChild(folder,"Hello");
			assertTrue(hello!=null,f.getName()+": file in the folder");
			assertTrue(Arrays.equals(image.volume.readFork(hello,false),DATA),f.getName()+": data fork");
			assertTrue(Arrays.equals(image.volume.readFork(hello,true),RSRC),f.getName()+": resource fork");
			assertEquals("TEXTttxt",new String(hello.finderInfo,0,8,StandardCharsets.US_ASCII),f.getName()+": Finder info");
			assertEquals(0xB0000200+Toolbox68k.localOffsetSeconds(),hello.modified,f.getName()+": GMT date made local");
			assertTrue(unicodeChild(image.volume.root,".journal")==null,f.getName()+": the journal file stays out of sight");
		}
		DiskImages.Mounted plusMount=DiskImages.mount(plusFile,null);
		assertTrue(new File(new File(plusMount.folder,"フォルダ"),"Hello").isFile(),"HFS Plus names on the host");

		// Disk Copy 4.2 around the MFS volume
		File dc42=new File(dir,"mfs.image");Files.write(dc42.toPath(),diskCopy42(mfsVolume(),"Mfs Disk"));
		try(DiskImage image=DiskImage.open(dc42)){
			assertEquals("Disk Copy 4.2",image.container,"Disk Copy 4.2 container");assertEquals("MFS",image.volume.kind,"MFS volume");
			DiskImage.Entry hello=child(image.volume.root,"Hello");
			assertTrue(hello!=null&&!hello.folder,"MFS file listed");
			assertTrue(Arrays.equals(image.volume.readFork(hello,false),DATA),"MFS data fork across two blocks");
			assertTrue(Arrays.equals(image.volume.readFork(hello,true),RSRC),"MFS resource fork");
			assertEquals("TEXTttxt",new String(hello.finderInfo,0,8,StandardCharsets.US_ASCII),"MFS Finder info");
		}

		// Disk Copy 6 (NDIF): the HFS volume as a zero chunk, raw chunks and an ADC chunk; the table in the 'bcem' resource
		File ndif=new File(dir,"ndif.img");
		Files.write(ndif.toPath(),ndifData(hfs));
		ResourceFile68k fork=new ResourceFile68k(ndif);fork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("bcem"),128,null,0,ndifTable(hfs)));
		ResourceFile68k.writeForkBytes(ndif,fork.serialize(),ResourceFile68k.Storage.NONE);
		assertTrue(DiskImage.recognizes(ndif),"an NDIF image is a disk image");
		try(DiskImage image=DiskImage.open(ndif)){checkHfs(image);assertEquals("Disk Copy 6 (NDIF)",image.container,"NDIF container");}
		// the same with 2 stray bytes in front of the data fork (ArtPad 243 en-de.img, Macintosh Garden): read past them
		File shifted=new File(dir,"shifted.img");byte[] plain=ndifData(hfs);byte[] two=new byte[plain.length+2];System.arraycopy(plain,0,two,2,plain.length);
		Files.write(shifted.toPath(),two);ResourceFile68k.writeForkBytes(shifted,fork.serialize(),ResourceFile68k.Storage.NONE);
		try(DiskImage image=DiskImage.open(shifted)){checkHfs(image);}

		// bzip2 (UDBZ chunks): a vector made by the bzip2 tool
		byte[] bz=hex("425a6839314159265359e5b5f3090000045100001040000244a00021b5180c029069c2a30bb9229c284872daf98480");
		assertEquals("hello hello hello\n",new String(Bzip2.decompress(bz,18),StandardCharsets.US_ASCII),"bzip2 decodes");

		// UDIF: a GUID partition table and the HFS volume as stored, zlib and ADC chunks, block table in the XML property list
		File udif=new File(dir,"udif.dmg");Files.write(udif.toPath(),udif(hfs));
		assertTrue(DiskImage.recognizes(udif),"a UDIF image is a disk image");
		try(DiskImage image=DiskImage.open(udif)){checkHfs(image);assertEquals("UDIF, GUID partition table",image.container,"UDIF container");}

		dart(dir);

		// ISO 9660 with a Joliet tree (Unicode names) and Apple's extensions (type/creator, resource fork as an associated file)
		File iso=new File(dir,"cd.iso");Files.write(iso.toPath(),iso(true));
		try(DiskImage image=DiskImage.open(iso)){
			assertEquals("ISO 9660 (Joliet)",image.volume.kind,"Joliet CD");
			assertEquals("Test CD",image.volume.unicodeName,"Joliet volume name");
			DiskImage.Entry folder=unicodeChild(image.volume.root,"フォルダ");
			assertTrue(folder!=null&&folder.folder,"Joliet folder name");
			DiskImage.Entry hello=unicodeChild(folder,"Hello.txt");
			assertTrue(hello!=null,"Joliet file name, version taken off");
			assertTrue(Arrays.equals(image.volume.readFork(hello,false),DATA),"ISO data");
			assertTrue(Arrays.equals(image.volume.readFork(hello,true),RSRC),"resource fork from the associated file");
			assertEquals("TEXTttxt",new String(hello.finderInfo,0,8,StandardCharsets.US_ASCII),"type and creator from the AA entry");
		}
		File plainIso=new File(dir,"plain.iso");Files.write(plainIso.toPath(),iso(false));
		try(DiskImage image=DiskImage.open(plainIso)){
			assertEquals("ISO 9660",image.volume.kind,"plain ISO 9660");
			DiskImage.Entry hello=unicodeChild(unicodeChild(image.volume.root,"FOLDER"),"HELLO.TXT");
			assertTrue(hello!=null&&Arrays.equals(image.volume.readFork(hello,true),RSRC),"ISO names; resource fork");
		}

		// an Apple partition map with block 0 left blank (no Driver Descriptor Record), as on the Info-Mac III CD:
		// the map entry in block 1, the HFS partition in block 2 onwards
		byte[] noDdr=new byte[2*512+hfs.length];
		put2(noDdr,512,0x504D);put4(noDdr,516,1);put4(noDdr,520,2);put4(noDdr,524,hfs.length/512);
		System.arraycopy("Apple_HFS".getBytes(StandardCharsets.US_ASCII),0,noDdr,512+48,9);
		System.arraycopy(hfs,0,noDdr,2*512,hfs.length);
		File noDdrIso=new File(dir,"noddr.iso");Files.write(noDdrIso.toPath(),noDdr);
		assertTrue(DiskImage.recognizes(noDdrIso),"a partition map without block 0 is a disk image");
		try(DiskImage image=DiskImage.open(noDdrIso)){checkHfs(image);assertEquals("raw, Apple partition map",image.container,"partition map without a Driver Descriptor Record");}

		// a CD ripped with 2352-byte sectors (BIN/CUE, MODE1/2352) holding the old Apple partition map ("TS", The Manhole CD-ROM):
		// the user data of each sector is read, the map's first entry starts the HFS volume at block 6
		byte[] cdDisk=new byte[((6*512+hfs.length)+2047)/2048*2048];
		put2(cdDisk,0,0x4552);put2(cdDisk,2,512);put4(cdDisk,4,cdDisk.length/512); // Driver Descriptor Record
		put2(cdDisk,512,0x5453);put4(cdDisk,514,6);put4(cdDisk,518,hfs.length/512);System.arraycopy("TFS1".getBytes(StandardCharsets.US_ASCII),0,cdDisk,522,4);
		System.arraycopy(hfs,0,cdDisk,6*512,hfs.length);
		int sectors=Math.max(17,cdDisk.length/2048);byte[] cdSectors=new byte[sectors*2352];
		for(int s=0;s<sectors;s++){int o=s*2352;for(int i=1;i<11;i++)cdSectors[o+i]=(byte)0xff;cdSectors[o+15]=1;
			if(s*2048<cdDisk.length)System.arraycopy(cdDisk,s*2048,cdSectors,o+16,Math.min(2048,cdDisk.length-s*2048));}
		File cdBin=new File(dir,"Test CD.bin");Files.write(cdBin.toPath(),cdSectors);
		File cue=new File(dir,"Test CD.cue");Files.write(cue.toPath(),("FILE \"Test CD.bin\" BINARY\r\n  TRACK 01 MODE1/2352\r\n    INDEX 01 00:00:00\r\n  TRACK 02 AUDIO\r\n").getBytes(StandardCharsets.US_ASCII));
		assertTrue(DiskImage.recognizes(cue),"a .cue sheet names a disk image");
		for(File f:new File[]{cdBin,cue})try(DiskImage image=DiskImage.open(f)){checkHfs(image);assertEquals("CD (2352-byte sectors), old Apple partition map",image.container,f.getName()+": raw CD, old partition map");}
		DiskImages.Mounted cdMount=DiskImages.mount(cue,null);
		assertTrue(cdMount.optical&&cdMount.readOnly,"an optical image stays locked");
		// HyperTalk paths name a mounted disk by its volume name ("Cosmic Osmo CD:Cosmic Osmo Files:CO.Resource")
		assertEquals(cdMount.folder,FileSystem68k.hostVolumeNamed(cdMount.name),"a mounted image is a volume for HyperTalk paths");
		assertEquals(cdMount.folder,TUtil.diskFolder(cdMount.name),"there is a disk <mounted image>");
		DiskImages.unmount(cdMount);
		writableMounts(dir,raw,ndif,hfs);

		// something else is not an image
		File text=new File(dir,"notes.img");Files.write(text.toPath(),pattern(4096,1));
		assertTrue(!DiskImage.recognizes(text),"a file named .img is not an image by its name");

		// mounted: the volume becomes a folder with forks and Finder info, locked for programs
		DiskImages.Mounted mounted=DiskImages.mount(ndif,null);
		assertEquals("Test Disk",mounted.name,"volume name");
		File hello=new File(new File(mounted.folder,"Folder"),"Hello");
		assertTrue(Arrays.equals(Files.readAllBytes(hello.toPath()),DATA),"extracted data fork");
		assertTrue(Arrays.equals(ResourceFile68k.readForkBytes(hello,null),RSRC),"extracted resource fork");
		assertEquals(ResourceFile68k.fourcc("TEXT"),FinderInfo68k.type(hello),"extracted Finder info");
		assertTrue(DiskImages.mount(ndif,null)==mounted,"mounting again answers the mount there is");
		assertTrue(DiskImages.mounted().contains(mounted),"listed");

		File writable=new File(dir,"work");writable.mkdirs();
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);
		fm=new FileManager68k(memory,StackTextEncoding.ROMAN,new ArrayList<File>(Arrays.asList(writable,mounted.folder)),new ArrayList<String>(Arrays.asList("Work",mounted.name)));
		fm.setRequester("Prog");fm.lockVolume(mounted.folder);
		String path="Test Disk:Folder:Hello";
		assertEquals(0,open(path,1),"read-only open on the locked disk");close();
		assertEquals(0,open(path,0),"fsCurPerm open is granted read-only");
		memory.load(BUFFER,new byte[]{1});memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,1);memory.writeWord(PB+44,0);call(0xa003);
		assertEquals(-61,result(),"writing a fork opened with fsCurPerm: wrPermErr");close();
		// a read/write open is granted and the write refused (IM Files: no error until PBWrite, PBSetEOF or PBAllocate)
		assertEquals(0,open(path,3),"read/write open on the locked disk");
		memory.load(BUFFER,new byte[]{1});memory.writeLong(PB+32,BUFFER);memory.writeLong(PB+36,1);memory.writeWord(PB+44,0);call(0xa003);
		assertEquals(-44,result(),"writing a fork opened read/write on the locked disk: wPrErr");close();
		name("Test Disk:New");memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);call(0xa008);assertEquals(-44,result(),"Create on the locked disk");
		name(path);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);call(0xa009);assertEquals(-44,result(),"Delete on the locked disk");
		name("Work:New");memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);call(0xa008);assertEquals(0,result(),"Create on the writable disk");
		memory.writeLong(PB+18,0);memory.writeWord(PB+22,-2);memory.writeWord(PB+28,0);call(0xa007);
		assertEquals(0,result(),"GetVInfo");assertEquals(0x0080,memory.readWord(PB+38),"ioVAtrb: locked by hardware");
		// the capacity is the image's, not the host disk's: installers refuse to run from a "hard disk" over 2 MB (QuarkXPress 3.31's, from a floppy)
		long blockSize=memory.readLong(PB+52)&0xffffffffL,total=(memory.readWord(PB+46)&0xffffL)*blockSize;
		assertTrue(mounted.capacity>0&&mounted.capacity<(1L<<24),"the mount knows the image's size ("+mounted.capacity+")");
		assertTrue(Math.abs(total-mounted.capacity)<=blockSize,"ioVNmAlBlks * ioVAlBlkSiz describes the image ("+total+" vs "+mounted.capacity+")");
		memory.writeWord(PB+22,-1);call(0xa007);assertEquals(0,memory.readWord(PB+38),"the other volume is not locked");
		name(path);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);memory.writeWord(PB+28,0);call(0xa00c);
		assertEquals(0,result(),"GetFInfo");assertEquals(0,memory.readByte(PB+30)&1,"a file on a locked disk is not itself locked");
		// a Roman disk name under the Japanese system: the program knows "Test Disk®" by its bytes on the disc ($A8, "ｨ" in
		// Shift-JIS) and opens files by full paths in those bytes (AmandaStories' MacroMind Player: "Amandastories®:...")
		fm=new FileManager68k(memory,StackTextEncoding.JAPANESE,new ArrayList<File>(Arrays.asList(writable,mounted.folder)),new ArrayList<String>(Arrays.asList("Work","Test Disk®")));
		fm.setRequester("Prog");fm.lockVolume(mounted.folder);
		byte[] romanPath="test disk®:Folder:Hello".getBytes("x-MacRoman");
		nameBytes(romanPath);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);memory.writeByte(PB+27,1);call(0xa000);
		assertEquals(0,result(),"a full path names the Roman disk in the program's bytes");close();
		memory.fill(NAME,32,0);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);memory.writeWord(PB+28,2);call(0xa007);
		assertEquals(0,result(),"GetVInfo of the Roman disk");
		assertTrue(Arrays.equals("Test Disk®".getBytes("x-MacRoman"),memory.readBytes(NAME+1,memory.readByte(NAME))),"GetVInfo names it in the disc's bytes ($A8), not \"?\"");
		// the mount dialog's "Launch …" button shows the program's own name, not its Shift-JIS reading
		assertEquals("AmandaStories®",FileManager68k.displayName("AmandaStories®"),"a Roman program name as the user reads it");
		assertEquals("Read Me/Install",FileManager68k.displayName("Read Me:Install"),"a host ':' is the Mac name's '/'");

		// unmounting deletes the extracted copy (no program uses it); "delete all" empties the cache
		File slot=mounted.folder.getParentFile();
		DiskImages.unmount(mounted);
		assertTrue(!slot.exists(),"unmounting deletes the extracted files");
		assertTrue(DiskImages.mountedFrom(ndif)==null,"unmounted");
		// a self-mounting image: the NDIF data behind a small program, its 'bcem' beside the CODE; an APPL of Disk Copy's ('oneb')
		File smi=new File(dir,"Test Installer");Files.write(smi.toPath(),ndifData(hfs));
		ResourceFile68k smiFork=new ResourceFile68k(smi);
		smiFork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		smiFork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,App68kSmokeTest.code1()));
		smiFork.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("bcem"),128,null,0,ndifTable(hfs)));
		ResourceFile68k.writeForkBytes(smi,smiFork.serialize(),ResourceFile68k.Storage.NONE);
		FinderInfo68k.write(smi,Arrays.copyOf("APPLoneb".getBytes(StandardCharsets.US_ASCII),16));
		assertTrue(DiskImage.recognizes(smi),"a self-mounting image is a disk image");
		try(DiskImage image=DiskImage.open(smi)){checkHfs(image);assertEquals("self-mounting image (NDIF)",image.container,"self-mounting image");}
		DiskImages.Mounted smiMount=DiskImages.mount(smi,null);
		assertEquals("Test Disk",smiMount.name,"self-mounting image's volume name");
		assertTrue(Arrays.equals(ResourceFile68k.readForkBytes(new File(new File(smiMount.folder,"Folder"),"Hello"),null),RSRC),"self-mounting image: extracted resource fork");
		// a second disk of the same name is numbered, as the Finder does
		DiskImages.Mounted udifMount=DiskImages.mount(udif,null);
		assertEquals("Test Disk 2",udifMount.name,"a second \"Test Disk\" is numbered");
		assertTrue(udifMount.folder.isDirectory()&&!udifMount.folder.equals(smiMount.folder),"each disk has its own folder");
		// a Disk Copy 4.2 image in MacBinary, as archives offered them for download
		File bin=new File(dir,"mfs.image.bin");
		ResourceFile68k.MacBinary mb=new ResourceFile68k.MacBinary();mb.header[1]=9;System.arraycopy("mfs.image".getBytes(StandardCharsets.US_ASCII),0,mb.header,2,9);
		System.arraycopy("dImgdCpy".getBytes(StandardCharsets.US_ASCII),0,mb.header,65,8);mb.dataFork=diskCopy42(mfsVolume(),"Mfs Disk");mb.write(bin);
		try(DiskImage image=DiskImage.open(bin)){assertEquals("Disk Copy 4.2 in MacBinary",image.container,"Disk Copy 4.2 in MacBinary");assertEquals("MFS",image.volume.kind,"MFS volume in MacBinary");}
		DiskImages.Mounted binMount=DiskImages.mount(bin,null);
		assertTrue(Arrays.equals(Files.readAllBytes(new File(binMount.folder,"Hello").toPath()),DATA),"MacBinary image: extracted data fork");
		// an empty HFS volume as DIZero writes it on a drive a program added (Disk Copy's new images): the layout a Mac gives an
		// 800K floppy (1594 allocation blocks of 512 from sector 4), and larger disks with bigger allocation blocks
		for(long blankSectors:new long[]{1600,2880,204800}){
			HfsFormat format=new HfsFormat(blankSectors,"Blank Disk".getBytes(StandardCharsets.US_ASCII),0xB5000000);
			byte[] disk=format.image(blankSectors);
			assertEquals(0x4244,(disk[1024]&255)<<8|disk[1025]&255,blankSectors+" blankSectors: MDB signature");
			assertTrue(Arrays.equals(Arrays.copyOfRange(disk,1024,1024+162),Arrays.copyOfRange(disk,(int)(blankSectors-2)*512,(int)(blankSectors-2)*512+162)),blankSectors+" blankSectors: alternate MDB");
			assertTrue(format.allocationBlocks<=0xffff&&(long)format.allocationBlocks*format.allocationBlockSize<=blankSectors*512,blankSectors+" blankSectors: allocation blocks fit");
			try(DiskImage image=DiskImage.ofDisk("blank",new DiskImage.BytesSource(disk))){
				assertEquals("HFS",image.volume.kind,blankSectors+" blankSectors: HFS");
				assertEquals("Blank Disk",HostMacFiles.volumeName(image.volume,StackTextEncoding.ROMAN),blankSectors+" blankSectors: volume name");
				assertEquals(0,image.volume.root.fileCount(),blankSectors+" blankSectors: empty");
			}
		}
		HfsFormat floppy=new HfsFormat(1600,"untitled".getBytes(StandardCharsets.US_ASCII),0);
		assertEquals(1594,floppy.allocationBlocks,"800K: allocation blocks as a Mac formats it");assertEquals(512,floppy.allocationBlockSize,"800K: 512-byte blocks");
		assertEquals(4,floppy.firstAllocationSector,"800K: allocation blocks from sector 4");
		// a volume read through a program's driver: a locked copy for that program alone, released when it quits
		DiskImages.Mounted driveCopy=DiskImages.extractDrive("drive 10",new DiskImage.BytesSource(hfsVolume()));
		assertTrue(new File(new File(driveCopy.folder,"Folder"),"Hello").isFile(),"a drive's volume is copied out");
		assertTrue(!DiskImages.mounted().contains(driveCopy),"a drive's copy is not a mounted image for the launcher");
		DiskImages.release(driveCopy);
		assertTrue(!driveCopy.folder.exists(),"a released drive copy is deleted");
		assertTrue(DiskImages.mounted().containsAll(Arrays.asList(plusMount,smiMount,udifMount,binMount)),"all listed");
		assertTrue(DiskImages.extractedBytes()>0,"the mounted disks' copies take room");
		assertEquals(0L,DiskImages.deleteAllExtracted(),"nothing is kept for running programs");
		assertTrue(DiskImages.mounted().isEmpty(),"all disks unmounted");
		assertEquals(0L,DiskImages.extractedBytes(),"every extracted copy is gone");
		DiskImages.deleteTree(dir);
		System.out.println("DiskImageTest OK");
	}

	/** DART: fixtures in tests/data/dart (made by {@link DartWriter}) through the mount and extract paths, then the format's corners. */
	private static void dart(File dir) throws Exception {
		// the example of the format notes: 512 zero words, then 3 words as they are
		byte[] rle=hex("fe00000000034244df191e19"),expected=new byte[1030];
		System.arraycopy(rle,6,expected,1024,6);
		assertTrue(Arrays.equals(DiskImage.dartRle(rle,1030),expected),"DART RLE");
		assertThrows(()->DiskImage.dartRle(hex("00001234"),4),"a zero RLE count is damage");
		assertThrows(()->DiskImage.dartRle(hex("0002"),4),"RLE data ending early");
		assertThrows(()->DartLzh.decompress(new byte[8],DartWriter.CHUNK),"LZH data ending early");

		File lzh=TestData.file("dart/mfs-lzh.dart"),rleFile=TestData.file("dart/hfs-rle.dart");
		assertTrue(DiskImage.recognizes(lzh),"a DART image is a disk image");
		try(DiskImage image=DiskImage.open(lzh)){
			assertEquals("DART",image.container,"DART container");assertEquals("MFS",image.volume.kind,"MFS in DART");
			assertEquals(400*1024L,image.source.length(),"400 KB of disk");
			DiskImage.Entry hello=child(image.volume.root,"Hello");
			assertTrue(hello!=null&&Arrays.equals(image.volume.readFork(hello,false),DATA),"LZH: data fork");
			assertTrue(Arrays.equals(image.volume.readFork(hello,true),RSRC),"LZH: resource fork");
			assertEquals("TEXTttxt",new String(hello.finderInfo,0,8,StandardCharsets.US_ASCII),"LZH: Finder info");
		}
		try(DiskImage image=DiskImage.open(rleFile)){checkHfs(image);assertEquals("DART",image.container,"RLE: DART container");assertEquals(800*1024L,image.source.length(),"800 KB of disk");}
		DiskImages.Mounted mounted=DiskImages.mount(lzh,null);
		assertEquals("DART / MFS",mounted.description,"mounted kind");
		assertTrue(Arrays.equals(Files.readAllBytes(new File(mounted.folder,"Hello").toPath()),DATA),"a mounted DART image's file");
		DiskImages.unmount(mounted);
		File extracted=DiskImages.extractTo(rleFile,dir,null);
		assertEquals(Long.valueOf(DATA.length),Long.valueOf(new File(new File(extracted,"Folder"),"Hello").length()),"an extracted DART image's file");

		ResourceFile68k.MacBinary mb=new ResourceFile68k.MacBinary();mb.header[1]=8;System.arraycopy("mfs.dart".getBytes(StandardCharsets.US_ASCII),0,mb.header,2,8);
		File bin=new File(dir,"mfs.dart.bin");mb.dataFork=Files.readAllBytes(lzh.toPath());mb.write(bin);
		try(DiskImage image=DiskImage.open(bin)){assertEquals("DART in MacBinary",image.container,"DART in MacBinary");assertEquals("MFS",image.volume.kind,"MFS in DART in MacBinary");}

		// the same disk with each compression, tags in every chunk and the matches LZH makes of it: back sector for sector
		byte[] busy=DiskImageTest.padded(hfsVolume(),400);
		java.util.Random random=new java.util.Random(1);
		byte[] noise=new byte[20480];random.nextBytes(noise);System.arraycopy(noise,0,busy,5*20480,noise.length);
		for(int i=0;i<60000;i++)busy[6*20480+i]=(byte)(i*i>>>9&(i/4096));
		for(int compression:new int[]{DartWriter.RLE,DartWriter.LZH,DartWriter.NONE}){
			byte[] image=DartWriter.image(busy,compression,1,compression==DartWriter.NONE?-1:3); // a chunk that did not compress: $FFFF
			try(DiskImage.Source s=DiskImage.DartSource.of(new DiskImage.BytesSource(image))){
				assertTrue(Arrays.equals(s.read(0,busy.length),busy),"DART compression "+compression+" round trip");
				assertTrue(Arrays.equals(s.read(5*20480-3,7),Arrays.copyOfRange(busy,5*20480-3,5*20480+4)),"a read across two chunks");
			}
		}
		assertThrows(()->DartLzh.decompress(Arrays.copyOf(DartWriter.lzh(new byte[DartWriter.CHUNK]),10),DartWriter.CHUNK),"a cut LZH chunk");

		// the other sizes: 1440 KB has 72 table entries, 720 KB 36 of its 40
		for(int kilobytes:new int[]{720,1440}){
			File f=new File(dir,kilobytes+".dart");Files.write(f.toPath(),DartWriter.image(DiskImageTest.padded(hfsVolume(),kilobytes),DartWriter.RLE,16,-1));
			try(DiskImage image=DiskImage.open(f)){checkHfs(image);assertEquals(kilobytes*1024L,image.source.length(),kilobytes+" KB of disk");}
		}

		// a nearly blank disk under RLE is smaller than any other image, and still a disk
		byte[] blank=new byte[400*1024];put2(blank,1024,0xD2D7);put4(blank,1024+20,1024);
		File tiny=new File(dir,"tiny.dart");Files.write(tiny.toPath(),DartWriter.image(blank,DartWriter.RLE,1,-1));
		assertTrue(tiny.length()<1536&&DiskImage.recognizes(tiny),"a tiny DART image is a disk image");

		// disks that are not a Mac's are named, not called "not a disk image"; a Mac volume on one labelled Lisa still opens
		byte[] foreign=new byte[400*1024];foreign[0x400]=1;
		String[][] kinds={{"2","Lisa disk in a DART image"},{"3","Apple II disk in a DART image"},{"1","DART image without a Macintosh volume"}};
		for(String[] kind:kinds){
			File f=new File(dir,"foreign"+kind[0]);Files.write(f.toPath(),DartWriter.image(foreign,DartWriter.RLE,Integer.parseInt(kind[0]),-1));
			assertTrue(!DiskImage.recognizes(f),kind[1]+": can't be mounted");
			assertEquals(kind[1],DiskImage.unsupportedKind(f),"the kind reported");
			try(DiskImage image=DiskImage.open(f)){throw new AssertionError(kind[1]+" opened");}
			catch(DiskImage.UnsupportedImageException e){assertEquals(kind[1],e.kind,"open reports the kind");}
		}
		File dos=new File(dir,"dos");Files.write(dos.toPath(),DartWriter.image(new byte[720*1024],DartWriter.RLE,17,-1));
		assertEquals("MS-DOS disk in a DART image",DiskImage.unsupportedKind(dos),"an MS-DOS disk");
		File labelled=new File(dir,"labelled");Files.write(labelled.toPath(),DartWriter.image(mfsVolume(),DartWriter.RLE,2,-1));
		try(DiskImage image=DiskImage.open(labelled)){assertEquals("MFS",image.volume.kind,"a Mac volume decides, not the label");}

		// no signature to go by: a header has to fit the file
		byte[] good=Files.readAllBytes(rleFile.toPath());
		byte[] wrongSize=good.clone();put2(wrongSize,2,500);
		byte[] tableEnds=good.clone();put2(tableEnds,4+2*5,0);
		byte[] tableRuns=Files.readAllBytes(lzh.toPath());put2(tableRuns,4+2*20,1);
		byte[][] notDart={Arrays.copyOf(good,good.length-1),Arrays.copyOf(good,good.length+512),wrongSize,tableEnds,tableRuns};
		for(int i=0;i<notDart.length;i++){
			File f=new File(dir,"bad"+i);Files.write(f.toPath(),notDart[i]);
			assertTrue(!DiskImage.recognizes(f),"bad header "+i);
			assertEquals(null,DiskImage.unsupportedKind(f),"bad header "+i+": not a DART image at all");
		}
		File padding=new File(dir,"padded");Files.write(padding.toPath(),Arrays.copyOf(good,good.length+100));
		assertTrue(DiskImage.recognizes(padding),"padding after the last chunk");
	}
	private interface Failing {void run() throws Exception;}
	private static void assertThrows(Failing code,String message) throws Exception {
		try{code.run();}catch(java.io.IOException e){return;}
		throw new AssertionError(message+": no IOException");
	}
	/** {@code volume} on a disk of {@code kilobytes}. */
	static byte[] padded(byte[] volume,int kilobytes){return Arrays.copyOf(volume,kilobytes*1024);}

	private static void checkHfs(DiskImage image) throws Exception {
		assertEquals("HFS",image.volume.kind,"HFS volume");
		assertEquals("Test Disk",new String(image.volume.name,StandardCharsets.US_ASCII),"volume name");
		DiskImage.Entry folder=child(image.volume.root,"Folder");
		assertTrue(folder!=null&&folder.folder,"folder listed under the root");
		DiskImage.Entry hello=child(folder,"Hello");
		assertTrue(hello!=null&&!hello.folder,"file listed in its folder");
		assertEquals(1500L,hello.dataLength,"data fork length");
		assertTrue(Arrays.equals(image.volume.readFork(hello,false),DATA),"data fork");
		assertTrue(Arrays.equals(image.volume.readFork(hello,true),RSRC),"resource fork");
		assertEquals("TEXTttxt",new String(hello.finderInfo,0,8,StandardCharsets.US_ASCII),"Finder info");
		DiskImage.Entry split=child(folder,"Split");
		assertTrue(split!=null&&Arrays.equals(image.volume.readFork(split,true),SPLIT),"a resource fork in four pieces, the fourth from the extents overflow file");
	}
	private static DiskImage.Entry unicodeChild(DiskImage.Entry parent,String name){for(DiskImage.Entry e:parent.children)if(name.equals(e.unicodeName))return e;return null;}
	private static DiskImage.Entry child(DiskImage.Entry parent,String name){for(DiskImage.Entry e:parent.children)if(new String(e.name,StandardCharsets.US_ASCII).equals(name))return e;return null;}

	// ------------------------------------------------------------------ building volumes

	private static void writableMounts(File dir,File raw,File ndif,byte[] original) throws Exception {
		File renamed=new File(dir,"writable.img");
		Files.copy(raw.toPath(),renamed.toPath());
		DiskImages.Mounted writable=DiskImages.mount(renamed,null);
		DiskImages.Mounted readOnly=DiskImages.mount(raw,null,DiskImages.Mode.READ_ONLY);
		DiskImages.Mounted defaultRaw=DiskImages.mount(raw,null);
		DiskImages.Mounted working=DiskImages.mount(ndif,null,DiskImages.Mode.WORKING_COPY);
		DiskImages.Mounted defaultNdif=DiskImages.mount(ndif,null);
		byte[] lockedBytes=original.clone();
		put2(lockedBytes,1034,0x8000);
		File lockedFile=new File(dir,"locked.dsk");
		Files.write(lockedFile.toPath(),lockedBytes);
		DiskImages.Mounted locked=DiskImages.mount(lockedFile,null);
		try{
			assertTrue(!writable.readOnly&&readOnly.readOnly,"raw HFS mounts writable regardless of the extension and can be opened read-only");
			assertTrue(!defaultRaw.readOnly&&defaultRaw!=readOnly,"an explicit read-only mount leaves the default mode available");
			assertTrue(!working.readOnly&&defaultNdif.readOnly,"an NDIF is read-only by default and can be opened as a writable copy");
			assertTrue(DiskImages.mount(ndif,null)==defaultNdif,"reopening a disk in the same mode reuses the mount");
			assertTrue(locked.readOnly,"the HFS volume's software lock is retained");
			assertTrue(!DiskWorkingCopy.changed(writable),"a new working copy has no changes");
			File data=new File(writable.folder,"Folder/Hello");
			Files.writeString(data.toPath(),"new ranking");
			assertTrue(DiskWorkingCopy.changed(writable),"editing a mounted file marks the copy as changed");
			assertTrue(HostFileAttributes68k.setLocked(data,true),"a file can be locked on the working copy");
			File target=Files.createDirectory(dir.toPath().resolve("saved-disks")).toFile();
			Files.createDirectory(target.toPath().resolve(writable.folder.getName()));
			File saved=DiskWorkingCopy.export(writable,target);
			assertTrue(saved.getName().endsWith(" 2"),"a folder already there is kept");
			File savedData=new File(saved,"Folder/Hello");
			assertEquals("new ranking",Files.readString(savedData.toPath()),"export reads the changed working copy");
			assertTrue(HostFileAttributes68k.locked(savedData)&&HostFileAttributes68k.locked(data),"export preserves the file lock");
			assertTrue(Arrays.equals(ResourceFile68k.readForkBytes(savedData,null),RSRC),"export preserves the resource fork");
			assertEquals(ResourceFile68k.fourcc("TEXT"),FinderInfo68k.type(savedData),"export preserves Finder info");
			assertTrue(!DiskWorkingCopy.changed(writable)&&Arrays.equals(Files.readAllBytes(renamed.toPath()),original),
				"export records the saved snapshot and preserves the original image");
		}finally{
			for(DiskImages.Mounted m:new DiskImages.Mounted[]{writable,readOnly,defaultRaw,working,defaultNdif,locked})DiskImages.unmount(m);
		}
	}

	/** 64 sectors of HFS: 512-byte allocation blocks from sector 16; extents tree at blocks 0-1, catalog at 2-3, "Hello" data at 4-6, resource fork
	 *  at 7; "Split" has only a resource fork, in blocks 8, 10 and 12 (its catalog extents) and 14 (a record of the extents tree). */
	static byte[] hfsVolume(){
		byte[] v=new byte[64*512];int mdb=1024,first=16*512;
		put2(v,mdb,0x4244);put4(v,mdb+2,0xB0000000);put4(v,mdb+6,0xB0000100);put2(v,mdb+18,48);put4(v,mdb+20,512);put2(v,mdb+28,16);
		v[mdb+36]=9;System.arraycopy("Test Disk".getBytes(StandardCharsets.US_ASCII),0,v,mdb+37,9);
		put4(v,mdb+130,1024);put2(v,mdb+134,0);put2(v,mdb+136,2);  // extents file: 2 nodes at block 0
		put4(v,mdb+146,1024);put2(v,mdb+150,2);put2(v,mdb+152,2);  // catalog: 2 nodes at block 2
		header(v,first,1,1);                                        // extents tree: one leaf, one record
		int extentLeaf=first+512;v[extentLeaf+8]=(byte)0xff;v[extentLeaf+9]=1;put2(v,extentLeaf+10,1);
		byte[] extent={7,(byte)0xff,0,0,0,18,0,3, 0,14,0,1,0,0,0,0,0,0,0,0}; // keyLength 7, resource fork, file 18, from file block 3; (14,1)
		System.arraycopy(extent,0,v,extentLeaf+14,extent.length);put2(v,extentLeaf+510,14);put2(v,extentLeaf+508,14+extent.length);
		header(v,first+1024,1,1);
		int leaf=first+1024+512;
		v[leaf+8]=(byte)0xff;v[leaf+9]=1;
		List<byte[]> records=new ArrayList<byte[]>();
		records.add(record(1,"Test Disk",directory(2)));
		records.add(record(2,"Folder",directory(16)));
		byte[] file=new byte[102];file[0]=2;
		System.arraycopy("TEXTttxt".getBytes(StandardCharsets.US_ASCII),0,file,4,8);
		put4(file,20,17);put4(file,26,DATA.length);put4(file,30,1536);put4(file,36,RSRC.length);put4(file,40,512);
		put4(file,44,0xB0000000);put4(file,48,0xB0000200);
		put2(file,74,4);put2(file,76,3);put2(file,86,7);put2(file,88,1);
		records.add(record(16,"Hello",file));
		byte[] split=new byte[102];split[0]=2;
		System.arraycopy("rsrcRSED".getBytes(StandardCharsets.US_ASCII),0,split,4,8);
		put4(split,20,18);put4(split,36,SPLIT.length);put4(split,40,2048);
		put2(split,86,8);put2(split,88,1);put2(split,90,10);put2(split,92,1);put2(split,94,12);put2(split,96,1);
		records.add(record(16,"Split",split));
		int at=14;put2(v,leaf+10,records.size());
		for(int i=0;i<records.size();i++){byte[] r=records.get(i);System.arraycopy(r,0,v,leaf+at,r.length);put2(v,leaf+512-2*(i+1),at);at+=r.length;}
		put2(v,leaf+512-2*(records.size()+1),at);
		System.arraycopy(DATA,0,v,first+4*512,DATA.length);System.arraycopy(RSRC,0,v,first+7*512,RSRC.length);
		for(int i=0;i<4;i++)System.arraycopy(SPLIT,i*512,v,first+(8+2*i)*512,Math.min(512,SPLIT.length-i*512));
		return v;
	}
	/** 64 blocks of HFS Plus (512-byte blocks): extents tree (empty) at blocks 8-9, catalog (2048-byte nodes) at 16-23, "Hello" data at 24-26, resource fork at 27. */
	static byte[] hfsPlusVolume(){
		byte[] v=new byte[64*512];int h=1024;
		put2(v,h,0x482B);put2(v,h+2,4);put4(v,h+16,0xB0000000);put4(v,h+20,0xB0000100);put4(v,h+40,512);put4(v,h+44,64);
		put4(v,h+192+4,1024);put4(v,h+192+16,8);put4(v,h+192+20,2);   // extents file
		put4(v,h+272+4,4096);put4(v,h+272+16,16);put4(v,h+272+20,8);  // catalog file
		header(v,8*512,0,0);header(v,16*512,1,4);put2(v,16*512+32,2048);v[16*512+510]=0;v[16*512+511]=0;put2(v,16*512+2046,14);
		int leaf=16*512+2048,node=2048;v[leaf+8]=(byte)0xff;v[leaf+9]=1;
		List<byte[]> records=new ArrayList<byte[]>();
		records.add(plusRecord(1,"Plus Disk",plusFolder(2)));
		records.add(plusRecord(2,"フォルダ",plusFolder(16)));
		byte[] file=new byte[248];put2(file,0,2);put4(file,8,17);put4(file,12,0xB0000000);put4(file,16,0xB0000200);
		System.arraycopy("TEXTttxt".getBytes(StandardCharsets.US_ASCII),0,file,48,8);
		put4(file,88+4,DATA.length);put4(file,88+16,24);put4(file,88+20,3);
		put4(file,168+4,RSRC.length);put4(file,168+16,27);put4(file,168+20,1);
		records.add(plusRecord(16,"Hello",file));
		byte[] journal=new byte[248];put2(journal,0,2);put4(journal,8,18);
		records.add(plusRecord(2,".journal",journal));
		int at=14;put2(v,leaf+10,records.size());
		for(int i=0;i<records.size();i++){byte[] r=records.get(i);System.arraycopy(r,0,v,leaf+at,r.length);put2(v,leaf+node-2*(i+1),at);at+=r.length;}
		put2(v,leaf+node-2*(records.size()+1),at);
		System.arraycopy(DATA,0,v,24*512,DATA.length);System.arraycopy(RSRC,0,v,27*512,RSRC.length);
		return v;
	}
	private static byte[] plusFolder(int id){byte[] d=new byte[88];put2(d,0,1);put4(d,8,id);put4(d,12,0xB0000000);put4(d,16,0xB0000100);return d;}
	private static byte[] plusRecord(int parent,String name,byte[] data){
		ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] n=name.getBytes(StandardCharsets.UTF_16BE);int keyLength=6+n.length;
		out.write(keyLength>>>8);out.write(keyLength);out.write(parent>>>24);out.write(parent>>>16);out.write(parent>>>8);out.write(parent);
		out.write(0);out.write(n.length/2);out.write(n,0,n.length);out.write(data,0,data.length);return out.toByteArray();
	}
	private static void header(byte[] v,int node,int firstLeaf,int records){
		v[node+8]=1;put2(v,node+10,3);put2(v,node+14,firstLeaf==0?0:1);put4(v,node+16,firstLeaf);put4(v,node+20,records);put4(v,node+24,firstLeaf);put4(v,node+28,firstLeaf);
		put2(v,node+32,512);put2(v,node+34,37);put4(v,node+36,2);put2(v,node+510,14);
	}
	private static byte[] directory(int id){byte[] d=new byte[70];d[0]=1;put4(d,6,id);put4(d,10,0xB0000000);put4(d,14,0xB0000100);return d;}
	private static byte[] record(int parent,String name,byte[] data){
		ByteArrayOutputStream out=new ByteArrayOutputStream();byte[] n=name.getBytes(StandardCharsets.US_ASCII);
		out.write(6+n.length);out.write(0);out.write(parent>>>24);out.write(parent>>>16);out.write(parent>>>8);out.write(parent);out.write(n.length);out.write(n,0,n.length);
		if((out.size()&1)!=0)out.write(0);out.write(data,0,data.length);return out.toByteArray();
	}
	/** 800 sectors of MFS: directory at sectors 4-5, 1024-byte allocation blocks from sector 6; "Hello" data in blocks 2-3, resource fork in 4. */
	static byte[] mfsVolume(){
		byte[] v=new byte[800*512];int mdb=1024;
		put2(v,mdb,0xD2D7);put2(v,mdb+12,1);put2(v,mdb+14,4);put2(v,mdb+16,2);put2(v,mdb+18,397);put4(v,mdb+20,1024);put2(v,mdb+28,6);put4(v,mdb+30,17);
		v[mdb+36]=8;System.arraycopy("Mfs Disk".getBytes(StandardCharsets.US_ASCII),0,v,mdb+37,8);
		int map=mdb+64;put2(v,map,(3<<4)|(1>>>8));v[map+2]=1;v[map+3]=0;v[map+4]=0x10; // 12-bit entries: block 2 → 3, 3 → end, 4 → end
		int e=4*512;v[e]=(byte)0x80;System.arraycopy("TEXTttxt".getBytes(StandardCharsets.US_ASCII),0,v,e+2,8);
		put4(v,e+18,16);put2(v,e+22,2);put4(v,e+24,DATA.length);put4(v,e+28,2048);put2(v,e+32,4);put4(v,e+34,RSRC.length);put4(v,e+38,1024);
		v[e+50]=5;System.arraycopy("Hello".getBytes(StandardCharsets.US_ASCII),0,v,e+51,5);
		System.arraycopy(DATA,0,v,6*512,DATA.length);System.arraycopy(RSRC,0,v,6*512+2*1024,RSRC.length);
		return v;
	}
	private static byte[] diskCopy42(byte[] data,String name){
		byte[] out=new byte[84+data.length];out[0]=(byte)name.length();System.arraycopy(name.getBytes(StandardCharsets.US_ASCII),0,out,1,name.length());
		put4(out,64,data.length);put2(out,82,0x0100);System.arraycopy(data,0,out,84,data.length);return out;
	}
	/** NDIF chunks: sectors 0-1 zeros, 2-31 raw, 32-47 ADC (literal runs), 48-63 raw. */
	private static byte[] ndifData(byte[] v){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		out.write(v,2*512,30*512);
		out.write(0);                       // padding: chunk offsets need not be contiguous
		byte[] adc=literalAdc(Arrays.copyOfRange(v,32*512,48*512));out.write(adc,0,adc.length);
		out.write(v,48*512,16*512);
		return out.toByteArray();
	}
	private static byte[] ndifTable(byte[] v){
		int adcLength=literalAdc(Arrays.copyOfRange(v,32*512,48*512)).length;
		byte[] t=new byte[0x80+12*5];put2(t,0,0x000b);put4(t,0x44,64);put4(t,0x7c,5);
		chunk(t,0,0,0,0,0);chunk(t,1,2,2,0,30*512);chunk(t,2,32,0x83,30*512+1,adcLength);chunk(t,3,48,2,30*512+1+adcLength,16*512);chunk(t,4,64,0xff,0,0);
		return t;
	}
	private static void chunk(byte[] t,int i,int sector,int type,int offset,int length){int at=0x80+12*i;put4(t,at,sector<<8|type);put4(t,at+4,offset);put4(t,at+8,length);}
	private static byte[] literalAdc(byte[] plain){ByteArrayOutputStream out=new ByteArrayOutputStream();for(int i=0;i<plain.length;i+=128){int n=Math.min(128,plain.length-i);out.write(0x80|(n-1));out.write(plain,i,n);}return out.toByteArray();}

	/** A UDIF image of {@code volume} behind a GUID partition table: sectors 0-39 stored, the volume as a zlib chunk and an ADC chunk. */
	private static byte[] udif(byte[] volume) throws Exception {
		int first=40,sectors=first+volume.length/512;
		byte[] disk=new byte[sectors*512];System.arraycopy(volume,0,disk,first*512,volume.length);
		disk[446+4]=(byte)0xEE;disk[510]=0x55;disk[511]=(byte)0xAA;                       // protective MBR
		System.arraycopy("EFI PART".getBytes(StandardCharsets.US_ASCII),0,disk,512,8);
		le4(disk,512+72,2);le4(disk,512+80,4);le4(disk,512+84,128);                         // entries at LBA 2: 4 of 128 bytes
		byte[] hfsGuid={0x00,0x53,0x46,0x48,0,0,(byte)0xAA,0x11,(byte)0xAA,0x11,0x00,0x30,0x65,0x43,(byte)0xEC,(byte)0xAC};
		System.arraycopy(hfsGuid,0,disk,1024,16);le4(disk,1024+32,first);le4(disk,1024+40,sectors-1);
		ByteArrayOutputStream data=new ByteArrayOutputStream();
		List<long[]> chunks=new ArrayList<long[]>(); // type, first sector, count, offset, length
		chunks.add(new long[]{1,0,first,data.size(),first*512});data.write(disk,0,first*512);
		int half=volume.length/1024;
		java.util.zip.Deflater deflater=new java.util.zip.Deflater();deflater.setInput(disk,first*512,half*512);deflater.finish();
		byte[] z=new byte[volume.length+1024];int zn=deflater.deflate(z);deflater.end();
		chunks.add(new long[]{0x80000005L,first,half,data.size(),zn});data.write(z,0,zn);
		byte[] adc=literalAdc(Arrays.copyOfRange(disk,(first+half)*512,sectors*512));
		chunks.add(new long[]{0x80000004L,first+half,sectors-first-half,data.size(),adc.length});data.write(adc,0,adc.length);
		chunks.add(new long[]{0xffffffffL,sectors,0,data.size(),0});
		byte[] mish=new byte[204+40*chunks.size()];
		System.arraycopy("mish".getBytes(StandardCharsets.US_ASCII),0,mish,0,4);put4(mish,4,1);put4(mish,20,sectors);put4(mish,200,chunks.size());
		for(int i=0;i<chunks.size();i++){long[] c=chunks.get(i);int at=204+40*i;put4(mish,at,(int)c[0]);put4(mish,at+12,(int)c[1]);put4(mish,at+20,(int)c[2]);put4(mish,at+28,(int)c[3]);put4(mish,at+36,(int)c[4]);}
		String xml="<?xml version=\"1.0\" encoding=\"UTF-8\"?>\n<!DOCTYPE plist PUBLIC \"-//Apple//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">\n"
			+"<plist version=\"1.0\"><dict><key>resource-fork</key><dict><key>blkx</key><array><dict><key>Attributes</key><string>0x0050</string>"
			+"<key>Data</key><data>\n"+java.util.Base64.getMimeEncoder().encodeToString(mish)+"\n</data><key>Name</key><string>whole disk</string></dict></array></dict></dict></plist>\n";
		byte[] plist=xml.getBytes(StandardCharsets.UTF_8);
		int xmlOffset=data.size();data.write(plist,0,plist.length);
		byte[] koly=new byte[512];System.arraycopy("koly".getBytes(StandardCharsets.US_ASCII),0,koly,0,4);put4(koly,4,4);put4(koly,8,512);
		put4(koly,36,xmlOffset);put4(koly,220,xmlOffset);put4(koly,228,plist.length);put4(koly,496,sectors);
		data.write(koly,0,512);
		return data.toByteArray();
	}
	/** A small ISO 9660 CD: FOLDER/HELLO.TXT with an associated file (the resource fork) and an AA entry; a Joliet tree when {@code joliet}. */
	private static byte[] iso(boolean joliet){
		byte[] v=new byte[26*2048];
		byte[] aa=new byte[14];aa[0]='A';aa[1]='A';aa[2]=14;aa[3]=2;System.arraycopy("TEXTttxt".getBytes(StandardCharsets.US_ASCII),0,aa,4,8);
		descriptor(v,16,1,"TEST CD",20,false);
		if(joliet)descriptor(v,17,2,"Test CD",21,true);
		v[(joliet?18:17)*2048]=(byte)255;System.arraycopy("CD001".getBytes(StandardCharsets.US_ASCII),0,v,(joliet?18:17)*2048+1,5);v[(joliet?18:17)*2048+6]=1;
		directory(v,20,20,new byte[][]{isoRecord(22,2048,2,"FOLDER".getBytes(StandardCharsets.US_ASCII),null)});
		directory(v,22,20,new byte[][]{isoRecord(25,RSRC.length,4,"HELLO.TXT;1".getBytes(StandardCharsets.US_ASCII),null),isoRecord(24,DATA.length,0,"HELLO.TXT;1".getBytes(StandardCharsets.US_ASCII),aa)});
		if(joliet){
			directory(v,21,21,new byte[][]{isoRecord(23,2048,2,"フォルダ".getBytes(StandardCharsets.UTF_16BE),null)});
			directory(v,23,21,new byte[][]{isoRecord(24,DATA.length,0,"Hello.txt;1".getBytes(StandardCharsets.UTF_16BE),null)});
		}
		System.arraycopy(DATA,0,v,24*2048,DATA.length);System.arraycopy(RSRC,0,v,25*2048,RSRC.length);
		return v;
	}
	private static void descriptor(byte[] v,int sector,int type,String name,int root,boolean joliet){
		int at=sector*2048;v[at]=(byte)type;System.arraycopy("CD001".getBytes(StandardCharsets.US_ASCII),0,v,at+1,5);v[at+6]=1;
		byte[] n=joliet?name.getBytes(StandardCharsets.UTF_16BE):name.getBytes(StandardCharsets.US_ASCII);
		for(int i=0;i<32;i++)v[at+40+i]=joliet?(i%2==0?0:(byte)' '):(byte)' ';
		System.arraycopy(n,0,v,at+40,n.length);
		if(joliet){v[at+88]=0x25;v[at+89]=0x2F;v[at+90]=0x45;}
		le4(v,at+128,2048);
		byte[] r=isoRecord(root,2048,2,new byte[]{0},null);System.arraycopy(r,0,v,at+156,r.length);
	}
	private static void directory(byte[] v,int sector,int parent,byte[][] records){
		int at=sector*2048;
		byte[] self=isoRecord(sector,2048,2,new byte[]{0},null),up=isoRecord(parent,2048,2,new byte[]{1},null);
		System.arraycopy(self,0,v,at,self.length);at+=self.length;System.arraycopy(up,0,v,at,up.length);at+=up.length;
		for(byte[] r:records){System.arraycopy(r,0,v,at,r.length);at+=r.length;}
	}
	private static byte[] isoRecord(int extent,int length,int flags,byte[] name,byte[] systemUse){
		int pad=(name.length&1)==0?1:0,su=systemUse==null?0:systemUse.length,size=33+name.length+pad+su;
		byte[] r=new byte[size+(size&1)];r[0]=(byte)r.length;
		le4(r,2,extent);put4(r,6,extent);le4(r,10,length);put4(r,14,length);
		r[18]=100;r[19]=1;r[20]=2;r[21]=3;r[22]=4;r[23]=5;r[25]=(byte)flags;r[28]=1;r[31]=1;r[32]=(byte)name.length;
		System.arraycopy(name,0,r,33,name.length);
		if(systemUse!=null)System.arraycopy(systemUse,0,r,33+name.length+pad,su);
		return r;
	}
	private static void le4(byte[] b,int o,int v){b[o]=(byte)v;b[o+1]=(byte)(v>>>8);b[o+2]=(byte)(v>>>16);b[o+3]=(byte)(v>>>24);}
	private static byte[] hex(String s){byte[] b=new byte[s.length()/2];for(int i=0;i<b.length;i++)b[i]=(byte)Integer.parseInt(s.substring(2*i,2*i+2),16);return b;}

	private static byte[] pattern(int n,int seed){byte[] b=new byte[n];for(int i=0;i<n;i++)b[i]=(byte)(i*seed+i/7);return b;}
	private static void put2(byte[] b,int o,int v){b[o]=(byte)(v>>>8);b[o+1]=(byte)v;}
	private static void put4(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}

	// ------------------------------------------------------------------ File Manager calls

	private static void name(String name){nameBytes(name.getBytes(StandardCharsets.US_ASCII));}
	private static void nameBytes(byte[] b){try{memory.writeByte(NAME,b.length);memory.load(NAME+1,b);}catch(Exception e){throw new RuntimeException(e);}}
	private static void call(int trap) throws Exception {cpu.a[0]=PB;fm.handle(cpu,trap);}
	private static int result(){return (short)cpu.d[0];}
	private static int open(String path,int permission) throws Exception {name(path);memory.writeLong(PB+18,NAME);memory.writeWord(PB+22,0);memory.writeByte(PB+27,permission);call(0xa000);return result();}
	private static void close() throws Exception {call(0xa001);}
	private static void assertTrue(boolean condition,String message){if(!condition)throw new AssertionError(message);}
	private static void assertEquals(Object expected,Object actual,String message){if(expected==null?actual!=null:!expected.equals(actual))throw new AssertionError(message+": expected "+expected+" but was "+actual);}
}
