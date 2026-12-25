// SPDX-License-Identifier: MIT
// Part of the Java port of Peeler for HyperZebra.
package peeler;

/**
 * StuffIt method 5, "LZAH": LZSS over a 4 KiB window of spaces with an adaptive Huffman code for literals and lengths and a
 * fixed one for the top 6 bits of a distance - Haruyasu Yoshizaki's LZHUF, the algorithm of LHarc 1 (-lh1-).
 */
final class Lzah {
	private Lzah(){}

	private static final int N=4096,F=60,THRESHOLD=2,N_CHAR=256-THRESHOLD+F,T=N_CHAR*2-1,R=T-1,MAX_FREQ=0x8000;
	private static final int[] D_CODE=new int[256],D_LEN=new int[256];
	static {
		int i=0;
		int[][] codes={{32,1},{16,3},{8,8},{4,12},{2,24},{1,16}}; // {copies of each value, how many values}
		int value=0;
		for(int[] c:codes)for(int v=0;v<c[1];v++,value++)for(int k=0;k<c[0];k++)D_CODE[i++]=value;
		int[][] lens={{3,32},{4,48},{5,64},{6,48},{7,48},{8,16}};
		i=0;for(int[] l:lens)for(int k=0;k<l[1];k++)D_LEN[i++]=l[0];
	}

	private static final class State {
		final byte[] src;int pos;final int end;int buf,bits;
		final int[] freq=new int[T+1],prnt=new int[T+N_CHAR],son=new int[T];
		State(byte[] src,int off,int len){this.src=src;pos=off;end=off+len;}
		int bit(){if(bits==0){buf=pos<end?src[pos++]&0xff:0;bits=8;}bits--;return (buf>>>bits)&1;}
		int bits8(){int v=0;for(int k=0;k<8;k++)v=v<<1|bit();return v;}
		void start(){
			for(int i=0;i<N_CHAR;i++){freq[i]=1;son[i]=i+T;prnt[i+T]=i;}
			for(int i=0,j=N_CHAR;j<=R;i+=2,j++){freq[j]=freq[i]+freq[i+1];son[j]=i;prnt[i]=prnt[i+1]=j;}
			freq[T]=0xffff;prnt[R]=0;
		}
		void reconstruct(){
			int j=0;
			for(int i=0;i<T;i++)if(son[i]>=T){freq[j]=(freq[i]+1)/2;son[j]=son[i];j++;}
			for(int i=0;j<T;i+=2,j++){
				int f=freq[j]=freq[i]+freq[i+1],k;
				for(k=j-1;f<freq[k];k--);
				k++;
				System.arraycopy(freq,k,freq,k+1,j-k);freq[k]=f;
				System.arraycopy(son,k,son,k+1,j-k);son[k]=i;
			}
			for(int i=0;i<T;i++){int k=son[i];if(k>=T)prnt[k]=i;else prnt[k]=prnt[k+1]=i;}
		}
		void update(int c){
			if(freq[R]==MAX_FREQ)reconstruct();
			c=prnt[c+T];
			do{
				int k=++freq[c],l=c+1;
				if(k>freq[l]){
					while(k>freq[++l]);
					l--;
					freq[c]=freq[l];freq[l]=k;
					int i=son[c];prnt[i]=l;if(i<T)prnt[i+1]=l;
					int j=son[l];son[l]=i;prnt[j]=c;if(j<T)prnt[j+1]=c;
					son[c]=j;
					c=l;
				}
			}while((c=prnt[c])!=0);
		}
		int character(){
			int c=son[R];
			while(c<T){c+=bit();c=son[c];}
			c-=T;update(c);
			return c;
		}
		int position(){
			int i=bits8(),c=D_CODE[i]<<6,j=D_LEN[i]-2;
			while(j-->0)i=(i<<1)+bit();
			return c|(i&0x3f);
		}
	}

	static byte[] decode(byte[] src,int off,int len,int raw){
		byte[] out=new byte[raw];
		if(raw==0)return out;
		State s=new State(src,off,len);s.start();
		byte[] text=new byte[N];java.util.Arrays.fill(text,0,N-F,(byte)' ');
		int r=N-F,n=0;
		while(n<raw){
			int c=s.character();
			if(c<256){out[n++]=(byte)c;text[r++]=(byte)c;r&=N-1;continue;}
			int i=(r-s.position()-1)&(N-1),j=c-255+THRESHOLD;
			for(int k=0;k<j&&n<raw;k++){byte b=text[(i+k)&(N-1)];out[n++]=b;text[r++]=b;r&=N-1;}
		}
		return out;
	}
}
