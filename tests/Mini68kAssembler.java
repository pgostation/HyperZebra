import java.io.ByteArrayOutputStream;
import java.util.HashMap;
import java.util.List;
import java.util.ArrayList;
import java.util.Map;

/** Tiny label-aware 68K assembler used by the tests to build real application code. */
final class Mini68kAssembler {
	private final ByteArrayOutputStream out=new ByteArrayOutputStream();
	private final Map<String,Integer> labels=new HashMap<String,Integer>();
	private final List<int[]> fixups=new ArrayList<int[]>();// {position, kind, base} kind: 0 = byte branch, 1 = word displacement (pc-relative), 2 = absolute long
	private final List<String> fixupLabels=new ArrayList<String>();
	private int base;

	Mini68kAssembler(int base){this.base=base;}

	int here(){return out.size();}
	void label(String name){labels.put(name,out.size());}
	/** Where a label is in the code (its byte offset). */
	int at(String name){return labels.get(name);}
	Mini68kAssembler w(int... words){for(int v:words){out.write(v>>>8);out.write(v);}return this;}
	Mini68kAssembler l(int v){return w(v>>>16,v&0xffff);}
	Mini68kAssembler bytes(byte[] b){out.write(b,0,b.length);if((out.size()&1)!=0)out.write(0);return this;}
	Mini68kAssembler pstr(String s){byte[] b=s.getBytes(java.nio.charset.StandardCharsets.ISO_8859_1);out.write(b.length);out.write(b,0,b.length);if((out.size()&1)!=0)out.write(0);return this;}

	/** Bcc.S label (0x60 BRA, 0x67 BEQ, 0x66 BNE ...). */
	/** Bcc label, always encoded with a 16-bit displacement. */
	Mini68kAssembler branch(int opcodeHigh,String label){w(opcodeHigh<<8);int pos=out.size();w(0);fixups.add(new int[]{pos,1,pos});fixupLabels.add(label);return this;}
	/** PEA label(PC). */
	/** DBRA Dn,label (16-bit displacement from the extension word). */
	Mini68kAssembler dbra(int dn,String label){w(0x51c8|dn);int pos=out.size();w(0);fixups.add(new int[]{pos,1,pos});fixupLabels.add(label);return this;}
	Mini68kAssembler peaPc(String label){w(0x487a);int pos=out.size();w(0);fixups.add(new int[]{pos,1,pos});fixupLabels.add(label);return this;}
	/** LEA label(PC),An. */
	Mini68kAssembler leaPc(String label,int an){w(0x41fa|(an<<9));int pos=out.size();w(0);fixups.add(new int[]{pos,1,pos});fixupLabels.add(label);return this;}
	/** JSR label (absolute long). */
	Mini68kAssembler jsr(String label){w(0x4eb9);int pos=out.size();l(0);fixups.add(new int[]{pos,2,0});fixupLabels.add(label);return this;}
	/** The address of a label (base + offset) as a long: an immediate operand or a pointer in data. */
	Mini68kAssembler l(String label){int pos=out.size();l(0);fixups.add(new int[]{pos,2,0});fixupLabels.add(label);return this;}

	byte[] assemble(){
		byte[] b=out.toByteArray();
		for(int i=0;i<fixups.size();i++){
			int[] f=fixups.get(i);Integer target=labels.get(fixupLabels.get(i));
			if(target==null)throw new IllegalStateException("undefined label "+fixupLabels.get(i));
			if(f[1]==0){int d=target-f[2];if(d<-128||d>127)throw new IllegalStateException("branch too far");b[f[0]+1]=(byte)d;}
			else if(f[1]==1){int d=target-f[2];b[f[0]]=(byte)(d>>8);b[f[0]+1]=(byte)d;}
			else{int a=base+target;b[f[0]]=(byte)(a>>>24);b[f[0]+1]=(byte)(a>>>16);b[f[0]+2]=(byte)(a>>>8);b[f[0]+3]=(byte)a;}
		}
		return b;
	}
}
