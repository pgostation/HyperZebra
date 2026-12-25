/**
 * The QuickTime math trap ($ABC2, D0 = selector): Pascal arguments on the stack, the result slot above them.
 * iTunes calls RectMatrix and friends while it builds its window; they used to stop it with an unsupported trap.
 */
public class QuickTimeMathTest {
	static M68kMemory memory;
	static M68kCpu cpu;
	static QuickTimeMath68k math;

	/** Pushes the arguments in declaration order (longs; a "short:" prefix is not needed here), reserves nothing: the result slot is pushed by the caller. */
	static int call(int selector,int resultBytes,int... args) throws Exception {
		cpu.a[7]=0x00eff000;
		cpu.a[7]-=resultBytes;int slot=cpu.a[7];
		for(int a:args){cpu.a[7]-=4;memory.writeLong(cpu.a[7],a);}
		cpu.d[0]=selector;
		int before=cpu.a[7];
		if(!math.handle(cpu))throw new AssertionError("selector $"+Integer.toHexString(selector)+" not handled");
		if(cpu.a[7]!=slot)throw new AssertionError("selector $"+Integer.toHexString(selector)+" popped "+(cpu.a[7]-before)+" bytes, not "+(slot-before));
		return slot;
	}
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);}

	public static void main(String[] args) throws Exception {
		memory=new M68kMemory();Mac68kApi api=new Mac68kApi(memory);cpu=new M68kCpu(memory,0x1000,api);math=new QuickTimeMath68k(memory);
		int m=memory.allocate(36,4),n=memory.allocate(36,4),r1=memory.allocate(8,4),r2=memory.allocate(8,4),w=memory.allocate(8,4),w2=memory.allocate(8,4);

		call(0x15,0,m); // SetIdentityMatrix
		check(memory.readLong(m)==0x10000&&memory.readLong(m+16)==0x10000&&memory.readLong(m+32)==0x40000000&&memory.readLong(m+4)==0,"identity");
		int slot=call(0x14,2,m);check(memory.readWord(slot)==0,"GetMatrixType(identity) = 0");

		call(0x19,0,m,3*0x10000,5*0x10000); // TranslateMatrix(m, 3, 5)
		check(memory.readLong(m+24)==3*0x10000&&memory.readLong(m+28)==5*0x10000,"translate");
		slot=call(0x14,2,m);check(memory.readWord(slot)==1,"GetMatrixType(translate) = 1");

		// RectMatrix(m, src 0,0,10,10 -> dst 0,0,20,40): scale 2 x 4
		memory.writeWord(r1,0);memory.writeWord(r1+2,0);memory.writeWord(r1+4,10);memory.writeWord(r1+6,10);
		memory.writeWord(r2,0);memory.writeWord(r2+2,0);memory.writeWord(r2+4,40);memory.writeWord(r2+6,20);
		call(0x1e,0,m,r1,r2);
		check(memory.readLong(m)==2*0x10000&&memory.readLong(m+16)==4*0x10000&&memory.readLong(m+24)==0,"RectMatrix scale/translate");
		slot=call(0x14,2,m);check(memory.readWord(slot)==2,"GetMatrixType(scale) = 2");

		// TransformRect(m, Rect(1,2,3,4 as top,left,bottom,right), nil): -> top 4, left 4, bottom 12, right 8
		memory.writeWord(r1,1);memory.writeWord(r1+2,2);memory.writeWord(r1+4,3);memory.writeWord(r1+6,4);
		slot=call(0x25,2,m,r1,0);
		check(memory.readByte(slot)!=0,"TransformRect result");
		check((short)memory.readWord(r1)==4&&(short)memory.readWord(r1+2)==4&&(short)memory.readWord(r1+4)==12&&(short)memory.readWord(r1+6)==8,"TransformRect rect");

		// InverseMatrix and ConcatMatrix: m x inverse = identity
		slot=call(0x1c,2,m,n);check(memory.readByte(slot)!=0,"InverseMatrix succeeded");
		check(memory.readLong(n)==0x8000&&memory.readLong(n+16)==0x4000,"inverse scale 1/2, 1/4");
		call(0x1b,0,n,m); // ConcatMatrix(a=n, b=m): m = n x m
		check(memory.readLong(m)==0x10000&&memory.readLong(m+16)==0x10000,"inverse x matrix = identity");

		// RotateMatrix 90 degrees about the origin maps (1,0) to (0,1)
		call(0x15,0,m);call(0x16,0,m,90*0x10000,0,0);
		int pt=memory.allocate(8,4);memory.writeLong(pt,0x10000);memory.writeLong(pt+4,0);
		slot=call(0x22,2,m,pt,1);check(memory.readWord(slot)==0,"TransformFixedPoints");
		check(Math.abs(memory.readLong(pt))<4&&Math.abs(memory.readLong(pt+4)-0x10000)<4,"rotate 90 degrees: "+Integer.toHexString(memory.readLong(pt))+","+Integer.toHexString(memory.readLong(pt+4)));

		// Comp (wide) arithmetic
		memory.writeLong(w,0);memory.writeLong(w+4,0xffffffff);memory.writeLong(w2,0);memory.writeLong(w2+4,1);
		call(0x01,0,w2,w); // CompAdd(src=w2, dst=w): 0xFFFFFFFF + 1 carries into the high long
		check(memory.readLong(w)==1&&memory.readLong(w+4)==0,"CompAdd carry");
		call(0x05,0,0x10000,0x10000,w2); // CompMul(65536, 65536, dst) = 2^32
		check(memory.readLong(w2)==1&&memory.readLong(w2+4)==0,"CompMul");
		slot=call(0x09,4,w,w2);check(memory.readLong(slot)==0,"CompCompare equal");
		// CompFixMul(src, 1.0, dst) on a time base's "no stop time" 0x7FFFFFFF_FFFFFFFF must keep it (the 64-bit product
		// wrapped to -1: slave time bases pinned at -1 and QuickTime music played its notes seconds apart)
		memory.writeLong(w,0x7fffffff);memory.writeLong(w+4,0xffffffff);
		call(0x07,0,w,0x10000,w2);
		check(memory.readLong(w2)==0x7fffffff&&memory.readLong(w2+4)==0xffffffff,"CompFixMul(max, 1.0)");
		call(0x07,0,w,0x20000,w2); // doubled: beyond the range, pinned at the top
		check(memory.readLong(w2)==0x7fffffff&&memory.readLong(w2+4)==0xffffffff,"CompFixMul saturates");
		memory.writeLong(w,0xffffffff);memory.writeLong(w+4,0xfffffff0); // -16 * 0.5 = -8
		call(0x07,0,w,0x8000,w2);
		check(memory.readLong(w2)==0xffffffff&&memory.readLong(w2+4)==0xfffffff8,"CompFixMul negative");

		slot=call(0x0a,4,0x10000,0x30000,0x20000);check(memory.readLong(slot)==0x18000,"FixMulDiv(1,3,2) = 1.5"); // 1.0 * 3.0 / 2.0
		slot=call(0x0e,4,0x20000);check(memory.readLong(slot)==0x40000,"FixExp2(2) = 4");
		slot=call(0x0f,4,0x80000);check(memory.readLong(slot)==0x30000,"FixLog2(8) = 3");
		slot=call(0x10,4,0x30000,0x20000);check(memory.readLong(slot)==0x90000,"FixPow(3,2) = 9");
		int cosOut=memory.allocate(4,4);
		slot=call(0x0b,4,0,cosOut);check(memory.readLong(slot)==0&&memory.readLong(cosOut)==0x40000000,"FracSinCos(0)");
		System.out.println("QuickTime math trap test passed.");
	}
}
