// SPDX-License-Identifier: MIT
// Java port of Peeler (https://github.com/pappadf/peeler), Copyright (c) 2026 pappadf.
package peeler;

/** StuffIt method 3: one static Huffman tree sent pre-order at the start (1 + 8 bits per leaf, 0 per branch), MSB-first bits. */
final class StuffIt3 {
	private StuffIt3(){}

	private static final int MAX_NODES=8192; // 511 for a proper tree; some encoders wrote larger ones (unar reads them)

	private static final class State {
		final byte[] src;final int end;int pos,bit;
		final int[] zero=new int[MAX_NODES],one=new int[MAX_NODES],sym=new int[MAX_NODES];int nodes;
		State(byte[] src,int off,int len){this.src=src;pos=off;end=off+len;}
		int readBit() throws PeelException {
			if(pos>=end)throw new PeelException("StuffIt 3: premature end of the compressed data");
			int b=(src[pos]>>>(7-bit))&1;
			if(++bit==8){bit=0;pos++;}
			return b;
		}
		int node(int depth) throws PeelException {
			if(nodes>=MAX_NODES||depth>2048)throw new PeelException("StuffIt 3: damaged Huffman tree");
			int b=readBit(),i=nodes++;
			zero[i]=one[i]=-1;sym[i]=0;
			if(b==1){int v=0;for(int k=0;k<8;k++)v=v<<1|readBit();sym[i]=v;return i;}
			int z=node(depth+1),o=node(depth+1);
			zero[i]=z;one[i]=o;
			return i;
		}
	}

	static byte[] decode(byte[] src,int off,int len,int raw) throws PeelException {
		byte[] out=new byte[raw];
		if(raw==0)return out;
		if(len==0)throw new PeelException("StuffIt 3: no compressed data");
		State s=new State(src,off,len);
		int root=s.node(0);
		if(s.zero[root]==-1&&s.one[root]==-1){java.util.Arrays.fill(out,(byte)s.sym[root]);return out;}
		for(int i=0;i<raw;i++){
			int n=root;
			while(s.zero[n]!=-1||s.one[n]!=-1){
				n=s.readBit()==1?s.one[n]:s.zero[n];
				if(n<0)throw new PeelException("StuffIt 3: damaged Huffman tree");
			}
			out[i]=(byte)s.sym[n];
		}
		return out;
	}
}
