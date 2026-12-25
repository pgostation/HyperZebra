import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/**
 * Writing a resource fork back as the Resource Manager does (ResourceFile68k.write): what the program changed goes in, the
 * rest stays as the file has it. Two 'dcmp' 0 compressed CODE resources are read (expanded in memory) and left alone while
 * other resources change in place, are added, grow and are removed: they keep their compressed bytes and resCompressed,
 * and their place unless the fork is compacted (a removal, a growth, mapCompact). The bytes before the data area stay, the
 * map bits mapChanged and mapCompact are not written, and the map image (buildMap) gives the offsets the fork has. The System
 * 7.5 Finder reads its compressed CODE pages straight from its own fork at the offsets it noted. Headless, no VM; the fork
 * lives in the data fork so the test runs on every host.
 */
public class ResourceForkWriteBackTest {
	static int failures;
	static void check(boolean ok,String what){if(ok)System.out.println("  ok  "+what);else{failures++;System.out.println("  FAIL "+what);}}

	static final int CODE=ResourceFile68k.fourcc("CODE"),STR=ResourceFile68k.fourcc("STR "),TEXT=ResourceFile68k.fourcc("TEXT"),ICON=ResourceFile68k.fourcc("ICON");
	static final int COMPRESSED=ResourceFile68k.RES_COMPRESSED,PURGEABLE=0x20;
	/** 'dcmp' 0 bodies from MacResourceDecompressorTest: three BSR/JMP pairs, and words with variable-length deltas. */
	static final byte[] BODY1=bytes(0xfe,0x01,0x10,0x04,0x02,0xc1,0x00,0xff),BODY2=bytes(0xfe,0x05,0xc1,0x00,0x02,0x10,0x7f,0xff);

	public static void main(String[] args) throws Exception {
		File dir=Files.createTempDirectory("hz-fork-write-back").toFile();
		try{run(new File(dir,"Program"));}
		finally{for(File f:dir.listFiles())f.delete();dir.delete();}
		System.out.println(failures==0?"ResourceForkWriteBackTest passed":failures+" failure(s)");
		if(failures!=0)System.exit(1);
	}

	static void run(File file) throws Exception {
		byte[] code1=packed(BODY1),code2=packed(BODY2);
		byte[] expanded1=MacResourceDecompressor.decompress(code1),expanded2=MacResourceDecompressor.decompress(code2);
		byte[] text=new byte[40];for(int i=0;i<text.length;i++)text[i]=(byte)(i*13+1);
		byte[] original=fork(new Object[][]{{CODE,1,COMPRESSED|PURGEABLE,code1},{CODE,2,COMPRESSED|PURGEABLE,code2},
			{STR,128,0,pstring("Hello")},{TEXT,200,0,text}});
		Files.write(file.toPath(),original);
		List<int[]> was=entries(original);

		ResourceFile68k rf=ResourceFile68k.openDataFork(file);
		ResourceFile68k.Resource c1=rf.get(CODE,1),c2=rf.get(CODE,2);
		check(Arrays.equals(c1.data(),expanded1)&&Arrays.equals(c2.data(),expanded2),"the program reads both CODE resources expanded");
		check((c1.attributes&COMPRESSED)==0&&(c1.mapAttributes()&COMPRESSED)!=0,"in memory resCompressed is off; the map image keeps it");

		// a change that fits stays where it was; everything else keeps its place and bytes
		change(rf,STR,128,pstring("Jello"));
		rf.write();
		byte[] f1=Files.readAllBytes(file.toPath());
		check(f1.length==original.length,"a change in place keeps the fork's size ("+f1.length+" bytes)");
		check(Arrays.equals(Arrays.copyOfRange(f1,16,256),Arrays.copyOfRange(original,16,256)),"the bytes before the data area stay");
		check(sameEntry(was,entries(f1),CODE,1)&&sameEntry(was,entries(f1),CODE,2)&&sameEntry(was,entries(f1),TEXT,200),
			"unchanged resources keep their offsets and attributes (resCompressed included)");
		check(Arrays.equals(at(f1,CODE,1),code1)&&Arrays.equals(at(f1,CODE,2),code2),"the CODE resources are still compressed in the fork");
		check(entry(entries(f1),STR,128)[3]==entry(was,STR,128)[3]&&Arrays.equals(at(f1,STR,128),pstring("Jello")),"the changed STR is in its old place");
		check(sameMap(rf,f1),"the map image gives the offsets the fork has");

		// an added resource goes after the data; nothing moves
		ResourceFile68k.Resource icon=new ResourceFile68k.Resource(ICON,300,"",0,new byte[128]);icon.changed=true;rf.add(icon);
		int dataEnd=ResourceFile68k.u4(f1,8);
		rf.write();
		byte[] f2=Files.readAllBytes(file.toPath());List<int[]> e2=entries(f2);
		check(entry(e2,ICON,300)[3]==dataEnd&&sameEntry(entries(f1),e2,CODE,1)&&sameEntry(entries(f1),e2,CODE,2)&&sameEntry(entries(f1),e2,STR,128),
			"an added resource goes after the data, the others stay");
		check(sameMap(rf,f2),"the map image follows the added resource");

		// a growth compacts the fork: the grown TEXT goes last, the CODE resources keep their compressed bytes
		byte[] longer=Arrays.copyOf(text,90);longer[89]=7;
		change(rf,TEXT,200,longer);
		rf.write();
		byte[] f3=Files.readAllBytes(file.toPath());List<int[]> e3=entries(f3);
		check(packedTight(f3,e3),"a grown resource compacts the fork (no holes)");
		check(entry(e3,TEXT,200)[3]>entry(e3,ICON,300)[3]&&Arrays.equals(at(f3,TEXT,200),longer),"the grown TEXT comes last, with its new bytes");
		check(Arrays.equals(at(f3,CODE,1),code1)&&Arrays.equals(at(f3,CODE,2),code2)&&(entry(e3,CODE,1)[2]&COMPRESSED)!=0&&(entry(e3,CODE,2)[2]&COMPRESSED)!=0,
			"compacting keeps the CODE resources compressed, with resCompressed");
		check(sameMap(rf,f3),"the map image gives the compacted offsets");

		// a removal compacts as well
		rf.remove(rf.get(STR,128));
		rf.write();
		byte[] f4=Files.readAllBytes(file.toPath());List<int[]> e4=entries(f4);
		check(entry(e4,STR,128)==null&&packedTight(f4,e4),"a removal compacts the fork");
		check(Arrays.equals(at(f4,CODE,1),code1)&&Arrays.equals(at(f4,CODE,2),code2)&&Arrays.equals(at(f4,TEXT,200),longer),"the rest keeps its bytes");
		check(sameMap(rf,f4),"the map image follows the removal");

		// a change that shrinks stays in place; mapChanged is not written
		rf.attributes|=0x20;change(rf,ICON,300,new byte[100]);
		rf.write();
		byte[] f5=Files.readAllBytes(file.toPath());List<int[]> e5=entries(f5);
		check(entry(e5,ICON,300)[3]==entry(e4,ICON,300)[3]&&at(f5,ICON,300).length==100&&sameEntry(e4,e5,CODE,1)&&sameEntry(e4,e5,TEXT,200),
			"a shrunk resource stays in place, the others too");
		check((mapAttributes(f5)&0x60)==0&&(rf.attributes&0x60)==0,"mapChanged is cleared and not written");

		// mapCompact set by the program: the hole the shrunk ICON left goes
		rf.attributes|=0x40;change(rf,STR,129,null);
		rf.write();
		byte[] f6=Files.readAllBytes(file.toPath());List<int[]> e6=entries(f6);
		check(packedTight(f6,e6)&&(mapAttributes(f6)&0x40)==0&&(rf.attributes&0x40)==0,"mapCompact compacts the fork and is cleared");
		check(Arrays.equals(at(f6,CODE,1),code1)&&Arrays.equals(at(f6,CODE,2),code2),"the CODE resources are still compressed");

		// and after all that, the file opens with the CODE resources expanding as before
		ResourceFile68k again=ResourceFile68k.openDataFork(file);
		check(Arrays.equals(again.get(CODE,1).data(),expanded1)&&Arrays.equals(again.get(CODE,2).data(),expanded2)
			&&Arrays.equals(again.get(TEXT,200).data(),longer)&&again.get(ICON,300).data().length==100,"the written file reads back as the program left it");

		// a program's change to a compressed resource is written as it has it, without resCompressed
		ResourceFile68k.Resource r=again.get(CODE,1);byte[] mine=r.data().clone();mine[0]=0x4e;mine[1]=0x71;
		r.setData(mine);r.changed=true;again.write();
		byte[] f7=Files.readAllBytes(file.toPath());List<int[]> e7=entries(f7);
		check(Arrays.equals(at(f7,CODE,1),mine)&&(entry(e7,CODE,1)[2]&COMPRESSED)==0,"a changed compressed resource goes in expanded, without resCompressed");
		check(Arrays.equals(at(f7,CODE,2),code2)&&(entry(e7,CODE,2)[2]&COMPRESSED)!=0,"the other one stays compressed");
		check(sameMap(again,f7),"the map image follows");
	}

	/** Sets a resource's bytes as ChangedResource leaves them, or (bytes null) adds a small STR with that id. */
	static void change(ResourceFile68k rf,int type,int id,byte[] bytes){
		if(bytes==null){ResourceFile68k.Resource r=new ResourceFile68k.Resource(type,id,"",0,pstring("x"));r.changed=true;rf.add(r);return;}
		ResourceFile68k.Resource r=rf.get(type,id);r.setData(bytes);r.changed=true;
	}

	// ------------------------------------------------------------------ forks built and read here, not by ResourceFile68k

	/** A type-8 compressed-resource header naming 'dcmp' 0 before the body. */
	static byte[] packed(byte[] body) throws Exception {
		byte[] raw=MacResourceDecompressor.expandBody(0,body);
		byte[] data=new byte[18+body.length];
		data[0]=(byte)0xa8;data[1]=(byte)0x9f;data[2]='e';data[3]='r';data[5]=0x12;data[6]=0x08;data[7]=0x01;
		data[8]=(byte)(raw.length>>>24);data[9]=(byte)(raw.length>>>16);data[10]=(byte)(raw.length>>>8);data[11]=(byte)raw.length;
		System.arraycopy(body,0,data,18,body.length);
		return data;
	}
	/** A fork with the data at 256, application bytes before it, resources {type,id,attributes,bytes} grouped by type. */
	static byte[] fork(Object[][] resources){
		ByteArrayOutputStream data=new ByteArrayOutputStream();int[] offsets=new int[resources.length];
		for(int i=0;i<resources.length;i++){byte[] b=(byte[])resources[i][3];offsets[i]=data.size();int4(data,b.length);data.write(b,0,b.length);}
		List<Integer> types=new ArrayList<Integer>();for(Object[] r:resources)if(!types.contains((Integer)r[0]))types.add((Integer)r[0]);
		ByteArrayOutputStream typeList=new ByteArrayOutputStream(),refs=new ByteArrayOutputStream();
		int2(typeList,types.size()-1);int refOffset=2+8*types.size();
		for(int type:types){
			int count=0;for(Object[] r:resources)if((Integer)r[0]==type)count++;
			int4(typeList,type);int2(typeList,count-1);int2(typeList,refOffset+refs.size());
			for(int i=0;i<resources.length;i++)if((Integer)resources[i][0]==type){
				int2(refs,(Integer)resources[i][1]);int2(refs,-1);refs.write((Integer)resources[i][2]);
				refs.write(offsets[i]>>>16);refs.write(offsets[i]>>>8);refs.write(offsets[i]);int4(refs,0);
			}
		}
		int mapLength=28+typeList.size()+refs.size();
		byte[] fork=new byte[256+data.size()+mapLength];
		for(int i=16;i<256;i++)fork[i]=(byte)(i^0x55); // the system and application bytes the Resource Manager leaves alone
		put4(fork,0,256);put4(fork,4,256+data.size());put4(fork,8,data.size());put4(fork,12,mapLength);
		System.arraycopy(data.toByteArray(),0,fork,256,data.size());
		int map=256+data.size();System.arraycopy(fork,0,fork,map,16);
		int names=28+typeList.size()+refs.size();
		fork[map+24]=0;fork[map+25]=28;fork[map+26]=(byte)(names>>>8);fork[map+27]=(byte)names; // type list, name list (empty)
		System.arraycopy(typeList.toByteArray(),0,fork,map+28,typeList.size());
		System.arraycopy(refs.toByteArray(),0,fork,map+28+typeList.size(),refs.size());
		return fork;
	}
	/** Every reference in a fork's map: {type, id, attributes, data offset}. */
	static List<int[]> entries(byte[] fork){
		int map=ResourceFile68k.u4(fork,4),typeList=map+ResourceFile68k.u2(fork,map+24);
		List<int[]> list=new ArrayList<int[]>();
		int types=(short)ResourceFile68k.u2(fork,typeList)+1;
		for(int t=0;t<types;t++){
			int at=typeList+2+8*t,type=ResourceFile68k.u4(fork,at),count=ResourceFile68k.u2(fork,at+4)+1,refs=typeList+ResourceFile68k.u2(fork,at+6);
			for(int k=0;k<count;k++){int e=refs+12*k;list.add(new int[]{type,(short)ResourceFile68k.u2(fork,e),fork[e+4]&0xff,ResourceFile68k.u4(fork,e+4)&0xffffff});}
		}
		return list;
	}
	static int[] entry(List<int[]> entries,int type,int id){for(int[] e:entries)if(e[0]==type&&e[1]==id)return e;return null;}
	static boolean sameEntry(List<int[]> a,List<int[]> b,int type,int id){int[] x=entry(a,type,id),y=entry(b,type,id);return x!=null&&y!=null&&Arrays.equals(x,y);}
	static byte[] at(byte[] fork,int type,int id){
		int[] e=entry(entries(fork),type,id);int start=ResourceFile68k.u4(fork,0)+e[3];
		return Arrays.copyOfRange(fork,start+4,start+4+ResourceFile68k.u4(fork,start));
	}
	static int mapAttributes(byte[] fork){return ResourceFile68k.u2(fork,ResourceFile68k.u4(fork,4)+22);}
	/** The data area holds the resources one after another from 0, nothing between them or after them. */
	static boolean packedTight(byte[] fork,List<int[]> entries){
		List<int[]> sorted=new ArrayList<int[]>(entries);sorted.sort((x,y)->Integer.compare(x[3],y[3]));
		int next=0,dataOffset=ResourceFile68k.u4(fork,0);
		for(int[] e:sorted){if(e[3]!=next)return false;next+=4+ResourceFile68k.u4(fork,dataOffset+e[3]);}
		return next==ResourceFile68k.u4(fork,8)&&ResourceFile68k.u4(fork,4)==dataOffset+next;
	}
	/** The in-memory map image (buildMap) has the fork's types, ids, offsets and header. */
	static boolean sameMap(ResourceFile68k rf,byte[] fork){
		byte[] image=rf.buildMap(0);
		byte[] asFork=new byte[ResourceFile68k.u4(fork,4)+image.length];
		System.arraycopy(image,0,asFork,0,16);System.arraycopy(image,0,asFork,ResourceFile68k.u4(fork,4),image.length);
		if(!Arrays.equals(Arrays.copyOf(image,16),Arrays.copyOf(fork,16)))return false;
		List<int[]> mine=entries(asFork),theirs=entries(fork);
		if(mine.size()!=theirs.size())return false;
		for(int[] e:theirs){int[] m=entry(mine,e[0],e[1]);if(m==null||m[3]!=e[3]||m[2]!=e[2])return false;}
		return true;
	}

	static byte[] pstring(String s){byte[] b=new byte[s.length()+1];b[0]=(byte)s.length();for(int i=0;i<s.length();i++)b[i+1]=(byte)s.charAt(i);return b;}
	static byte[] bytes(int... v){byte[] b=new byte[v.length];for(int i=0;i<v.length;i++)b[i]=(byte)v[i];return b;}
	static void int2(ByteArrayOutputStream o,int v){o.write(v>>>8);o.write(v);}
	static void int4(ByteArrayOutputStream o,int v){o.write(v>>>24);o.write(v>>>16);o.write(v>>>8);o.write(v);}
	static void put4(byte[] b,int o,int v){b[o]=(byte)(v>>>24);b[o+1]=(byte)(v>>>16);b[o+2]=(byte)(v>>>8);b[o+3]=(byte)v;}
}
