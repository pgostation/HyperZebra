import java.io.ByteArrayOutputStream;
import java.io.File;
import java.nio.file.Files;

/**
 * Writes DART images for {@link DiskImageTest}: the RLE and LZH compressors the tests need (DiskImage only reads). Run alone
 * from the HyperZebra folder, it makes the fixtures in tests/data/dart.
 */
final class DartWriter {
	private DartWriter(){}
	private static final int N=4096,F=60,THRESHOLD=2,N_CHAR=256-THRESHOLD+F,T=2*N_CHAR-1,R=T-1;
	static final int RLE=0,LZH=1,NONE=2,CHUNK_DATA=20480,CHUNK=20960;

	public static void main(String[] args) throws Exception {
		File dir=new File("tests/data/dart");dir.mkdirs();
		Files.write(new File(dir,"mfs-lzh.dart").toPath(),image(DiskImageTest.mfsVolume(),LZH,1,-1));
		Files.write(new File(dir,"hfs-rle.dart").toPath(),image(DiskImageTest.padded(DiskImageTest.hfsVolume(),800),RLE,1,-1));
	}

	/** A DART image of {@code disk} (400 KB and up, in 20 KB chunks); {@code storedChunk}, when not -1, is kept uncompressed with the length $FFFF. */
	static byte[] image(byte[] disk,int compression,int type,int storedChunk) throws Exception {
		int kilobytes=disk.length/1024,slots=kilobytes<=800?40:72,chunks=kilobytes/20;
		byte[] header=new byte[4+2*slots];
		header[0]=(byte)compression;header[1]=(byte)type;put2(header,2,kilobytes);
		ByteArrayOutputStream body=new ByteArrayOutputStream();
		for(int i=0;i<chunks;i++){
			byte[] chunk=new byte[CHUNK];
			System.arraycopy(disk,i*CHUNK_DATA,chunk,0,CHUNK_DATA);
			if(!java.util.Arrays.equals(chunk,new byte[CHUNK]))for(int t=CHUNK_DATA;t<CHUNK;t+=12)chunk[t+3]=(byte)(i+1); // tags, on sectors in use
			byte[] stored=compression==RLE?rle(chunk):compression==LZH?lzh(chunk):chunk;
			int length=compression==RLE?stored.length/2:stored.length;
			if(i==storedChunk){stored=chunk;length=0xffff;}
			put2(header,4+2*i,length);body.write(stored);
		}
		ByteArrayOutputStream out=new ByteArrayOutputStream();out.write(header);body.writeTo(out);
		return out.toByteArray();
	}

	static byte[] rle(byte[] plain){
		ByteArrayOutputStream out=new ByteArrayOutputStream();
		int i=0;
		while(i<plain.length){
			int run=1;
			while(i+2*run<plain.length&&plain[i+2*run]==plain[i]&&plain[i+2*run+1]==plain[i+1])run++;
			if(run>1){word(out,-run);out.write(plain,i,2);i+=2*run;continue;}
			int literal=1;
			while(i+2*literal<plain.length&&(i+2*literal+2>=plain.length||plain[i+2*literal]!=plain[i+2*literal+2]||plain[i+2*literal+1]!=plain[i+2*literal+3]))literal++;
			word(out,literal);out.write(plain,i,2*literal);i+=2*literal;
		}
		return out.toByteArray();
	}
	private static void word(ByteArrayOutputStream out,int v){out.write(v>>>8);out.write(v);}

	static byte[] lzh(byte[] plain){
		Lzh lzh=new Lzh();
		byte[] text=new byte[N+plain.length]; // the window's zeros, then the data
		System.arraycopy(plain,0,text,N,plain.length);
		for(int i=N;i<text.length;){
			int best=0,distance=0;
			for(int d=0;d<N-F&&best<F;d++){ // F bytes of the ring are the look-ahead of LZHUF's own compressor
				int n=0;
				while(n<F&&i+n<text.length&&text[i+n]==text[i-d-1+n])n++;
				if(n>best){best=n;distance=d;}
			}
			if(best>THRESHOLD){lzh.symbol(255-THRESHOLD+best);lzh.distance(distance);i+=best;}
			else lzh.symbol(text[i++]&0xff);
		}
		return lzh.finish();
	}

	/** LZHUF's coder: the same tree as the decompressor's, walked from the leaf. */
	private static final class Lzh {
		private final int[] freq=new int[T+1],son=new int[T],prnt=new int[T+N_CHAR];
		private final ByteArrayOutputStream out=new ByteArrayOutputStream();
		private int buffer,count;
		Lzh(){
			for(int i=0;i<N_CHAR;i++){freq[i]=1;son[i]=i+T;prnt[i+T]=i;}
			for(int i=0,j=N_CHAR;j<=R;i+=2,j++){freq[j]=freq[i]+freq[i+1];son[j]=i;prnt[i]=prnt[i+1]=j;}
			freq[T]=0xffff;prnt[R]=0;
		}
		private void bit(int b){buffer=buffer<<1|b;if(++count==8){out.write(buffer);buffer=count=0;}}
		void symbol(int c){
			int[] path=new int[T];int n=0;
			for(int k=prnt[c+T];k!=R;k=prnt[k])path[n++]=k&1;
			while(n>0)bit(path[--n]);
			update(c);
		}
		/** The top 6 bits in the static code: 3 bits for 0, 4 for 1-3, 5 for 4-11, 6 for 12-23, 7 for 24-47, 8 for 48-63. */
		void distance(int d){
			int top=d>>>6,length,code;
			if(top<1){length=3;code=top;}
			else if(top<4){length=4;code=top+1;}
			else if(top<12){length=5;code=top+6;}
			else if(top<24){length=6;code=top+24;}
			else if(top<48){length=7;code=top+72;}
			else{length=8;code=top+192;}
			for(int k=length-1;k>=0;k--)bit((code>>>k)&1);
			for(int k=5;k>=0;k--)bit((d>>>k)&1);
		}
		private void update(int symbol){
			int c=prnt[symbol+T];
			do{
				int k=++freq[c],l=c+1;
				if(k>freq[l]){
					while(k>freq[++l]);
					l--;
					freq[c]=freq[l];freq[l]=k;
					int i=son[c];prnt[i]=l;if(i<T)prnt[i+1]=l;
					int j=son[l];son[l]=i;
					prnt[j]=c;if(j<T)prnt[j+1]=c;
					son[c]=j;c=l;
				}
			}while((c=prnt[c])!=0);
		}
		byte[] finish(){while(count!=0)bit(0);return out.toByteArray();}
	}
	private static void put2(byte[] b,int o,int v){b[o]=(byte)(v>>>8);b[o+1]=(byte)v;}
}
