/**
 * The meshopt compression of glTF buffer views (EXT_meshopt_compression, 3D-BASIC-SPEC-ja.md §6.2): vertex attributes (byte
 * groups of deltas), triangles (edge and vertex FIFOs) and index sequences, and the filters on decoded attributes
 * (octahedral normals, quaternions, exponential floats). Written from the extension's published description of the
 * bitstream (version 0); version 1 streams are refused with a message. Every read is checked: a broken stream is a
 * ModelError, never an exception from an array.
 */
final class MeshoptDecoder {
	private MeshoptDecoder(){}

	/** A view's data decoded: count elements of stride bytes, by mode (ATTRIBUTES, TRIANGLES, INDICES) and filter */
	static byte[] decode(byte[] src,int from,int length,int count,int stride,String mode,String filter){
		if(from<0||length<0||(long)from+length>src.length)throw new ModelError("A compressed glTF buffer view reaches past its buffer");
		if(count<0||stride<=0||(long)count*stride>(1L<<30))throw new ModelError("A compressed glTF buffer view is too large");
		byte[] data=java.util.Arrays.copyOfRange(src,from,from+length);
		byte[] out=new byte[count*stride];
		switch(mode==null?"ATTRIBUTES":mode){
			case "ATTRIBUTES":
				if(stride%4!=0||stride>256)throw new ModelError("A compressed glTF attribute has a stride that is not a multiple of 4");
				vertices(out,count,stride,data);
				break;
			case "TRIANGLES":
				if(stride!=2&&stride!=4||count%3!=0)throw new ModelError("Compressed glTF triangles must be 2- or 4-byte indices, three a triangle");
				triangles(out,count,stride,data);
				break;
			case "INDICES":
				if(stride!=2&&stride!=4)throw new ModelError("Compressed glTF indices must be 2 or 4 bytes");
				sequence(out,count,stride,data);
				break;
			default: throw new ModelError("A compressed glTF buffer view has an unknown mode: {0}",mode);
		}
		if(filter!=null)switch(filter){
			case "NONE": break;
			case "OCTAHEDRAL": octahedral(out,count,stride); break;
			case "QUATERNION": quaternion(out,count,stride); break;
			case "EXPONENTIAL": exponential(out,count,stride); break;
			default: throw new ModelError("A compressed glTF buffer view has an unknown filter: {0}",filter);
		}
		return out;
	}

	// ================================================================== attributes

	private static final int BLOCK_BYTES=8192,BLOCK_MAX=256,GROUP=16,TAIL=32;

	/** reads one byte, past the end a ModelError */
	private static final class In {
		final byte[] d; int at; final int end;
		In(byte[] d,int at,int end){ this.d=d; this.at=at; this.end=end; }
		int next(){ if(at>=end)throw new ModelError("A compressed glTF buffer view is cut short"); return d[at++]&255; }
	}

	static void vertices(byte[] out,int count,int stride,byte[] data){
		if(data.length<1+stride)throw new ModelError("A compressed glTF attribute is cut short");
		int header=data[0]&255;
		if((header&0xf0)!=0xa0)throw new ModelError("A compressed glTF attribute is not meshopt data");
		if((header&0x0f)!=0)throw new ModelError("This model uses meshopt version {0}, which HyperZebra cannot read yet",header&0x0f);
		int tail=Math.max(TAIL,stride);
		if(data.length<1+tail)throw new ModelError("A compressed glTF attribute is cut short");
		int end=data.length-tail;
		int[] last=new int[stride];
		for(int k=0;k<stride;k++)last[k]=data[data.length-stride+k]&255;
		int block=Math.min((BLOCK_BYTES/stride)&~(GROUP-1),BLOCK_MAX);
		In in=new In(data,1,end);
		int[] buf=new int[BLOCK_MAX];
		for(int first=0;first<count;first+=block){
			int n=Math.min(block,count-first);
			int aligned=(n+GROUP-1)&~(GROUP-1);
			for(int k=0;k<stride;k++){
				bytes(in,buf,aligned);
				int p=last[k];
				for(int i=0;i<n;i++){
					int z=buf[i];
					int v=(((z>>>1)^-(z&1))+p)&255; // (zig-zag back, then the delta)
					out[(first+i)*stride+k]=(byte)v;
					p=v;
				}
				last[k]=p;
			}
		}
		if(in.at!=end)throw new ModelError("A compressed glTF attribute has data left over");
	}
	/** a byte group stream: 2 bits of mode a group of 16 (zeros, 2-bit, 4-bit, whole bytes), the odd ones after */
	private static void bytes(In in,int[] buf,int size){
		int groups=size/GROUP,headerBytes=(groups+3)/4;
		int headerAt=in.at;
		if(in.at+headerBytes>in.end)throw new ModelError("A compressed glTF attribute is cut short");
		in.at+=headerBytes;
		for(int g=0;g<groups;g++){
			int mode=(in.d[headerAt+g/4]>>>((g%4)*2))&3;
			int o=g*GROUP;
			switch(mode){
				case 0: for(int i=0;i<GROUP;i++)buf[o+i]=0; break;
				case 1: case 2:{
					int bits=mode==1?2:4,perByte=8/bits,sentinel=(1<<bits)-1;
					int packed=GROUP/perByte;
					if(in.at+packed>in.end)throw new ModelError("A compressed glTF attribute is cut short");
					int bitsAt=in.at;
					In extra=new In(in.d,in.at+packed,in.end);
					int i=0;
					for(int b=0;b<packed;b++){
						int by=in.d[bitsAt+b]&255;
						for(int s=0;s<perByte;s++){
							int v=(by>>>(8-bits))&sentinel;
							by=(by<<bits)&255;
							buf[o+i++]=v==sentinel?extra.next():v;
						}
					}
					in.at=extra.at;
					break;
				}
				default:
					for(int i=0;i<GROUP;i++)buf[o+i]=in.next();
			}
		}
	}

	// ================================================================== triangles

	private static final int[] CODE_AUX={0x00,0x76,0x87,0x56,0x67,0x78,0xa9,0x86,0x65,0x89,0x68,0x98,0x01,0x69,0,0};

	static void triangles(byte[] out,int count,int size,byte[] data){
		if(data.length<1+count/3+16)throw new ModelError("Compressed glTF triangles are cut short");
		int header=data[0]&255;
		if((header&0xf0)!=0xe0)throw new ModelError("Compressed glTF triangles are not meshopt data");
		int version=header&0x0f;
		if(version>1)throw new ModelError("This model uses meshopt version {0}, which HyperZebra cannot read yet",version);
		int[][] edges=new int[16][2];
		int[] verts=new int[16];
		for(int[] e:edges){ e[0]=-1; e[1]=-1; }
		java.util.Arrays.fill(verts,-1);
		int edgeAt=0,vertAt=0;
		int next=0,last=0;
		int fecMax=version>=1?13:15;
		int code=1;
		int safeEnd=data.length-16,auxAt=safeEnd;
		In in=new In(data,1+count/3,safeEnd);
		for(int i=0;i<count;i+=3){
			int codetri=data[code++]&255;
			int a,b,c;
			if(codetri<0xf0){
				int fe=codetri>>>4;
				int[] e=edges[(edgeAt-1-fe)&15];
				a=e[0]; b=e[1];
				int fec=codetri&15;
				if(fec<fecMax){
					int cf=verts[(vertAt-1-fec)&15];
					c=fec==0?next:cf;
					if(fec==0)next++;
					verts[vertAt]=c; vertAt=(vertAt+(fec==0?1:0))&15;
				}else{
					c=last=fec!=15?last+(fec-(fec^3)):index(in,last);
					verts[vertAt]=c; vertAt=(vertAt+1)&15;
				}
				edges[edgeAt][0]=c; edges[edgeAt][1]=b; edgeAt=(edgeAt+1)&15;
				edges[edgeAt][0]=a; edges[edgeAt][1]=c; edgeAt=(edgeAt+1)&15;
			}else{
				int feb,fec;
				if(codetri<0xfe){
					int aux=data[auxAt+(codetri&15)]&255;
					feb=aux>>>4; fec=aux&15;
					a=next++;
					int bf=verts[(vertAt-feb)&15];
					b=feb==0?next:bf;
					if(feb==0)next++;
					int cf=verts[(vertAt-fec)&15];
					c=fec==0?next:cf;
					if(fec==0)next++;
					verts[vertAt]=a; vertAt=(vertAt+1)&15;
					verts[vertAt]=b; vertAt=(vertAt+(feb==0?1:0))&15;
					verts[vertAt]=c; vertAt=(vertAt+(fec==0?1:0))&15;
				}else{
					int aux=in.next();
					int fea=codetri==0xfe?0:15;
					feb=aux>>>4; fec=aux&15;
					if(aux==0)next=0;
					a=fea==0?next++:0;
					b=feb==0?next++:verts[(vertAt-feb)&15];
					c=fec==0?next++:verts[(vertAt-fec)&15];
					if(fea==15)last=a=index(in,last);
					if(feb==15)last=b=index(in,last);
					if(fec==15)last=c=index(in,last);
					verts[vertAt]=a; vertAt=(vertAt+1)&15;
					verts[vertAt]=b; vertAt=(vertAt+((feb==0||feb==15)?1:0))&15;
					verts[vertAt]=c; vertAt=(vertAt+((fec==0||fec==15)?1:0))&15;
				}
				edges[edgeAt][0]=b; edges[edgeAt][1]=a; edgeAt=(edgeAt+1)&15;
				edges[edgeAt][0]=c; edges[edgeAt][1]=b; edgeAt=(edgeAt+1)&15;
				edges[edgeAt][0]=a; edges[edgeAt][1]=c; edgeAt=(edgeAt+1)&15;
			}
			put(out,i,size,a); put(out,i+1,size,b); put(out,i+2,size,c);
		}
		if(in.at!=safeEnd)throw new ModelError("Compressed glTF triangles have data left over");
	}
	private static int index(In in,int last){
		int v=vbyte(in);
		int d=(v>>>1)^-(v&1);
		return last+d;
	}
	private static int vbyte(In in){
		int lead=in.next();
		if(lead<128)return lead;
		int result=lead&127,shift=7;
		for(int i=0;i<4;i++){
			int g=in.next();
			result|=(g&127)<<shift;
			shift+=7;
			if(g<128)break;
		}
		return result;
	}
	private static void put(byte[] out,int i,int size,int v){
		if(v<0)throw new ModelError("Compressed glTF triangles name a vertex before the first");
		if(size==2){ out[2*i]=(byte)v; out[2*i+1]=(byte)(v>>>8); }
		else{ out[4*i]=(byte)v; out[4*i+1]=(byte)(v>>>8); out[4*i+2]=(byte)(v>>>16); out[4*i+3]=(byte)(v>>>24); }
	}

	// ================================================================== index sequences

	static void sequence(byte[] out,int count,int size,byte[] data){
		if(data.length<1+count+4)throw new ModelError("Compressed glTF indices are cut short");
		int header=data[0]&255;
		if((header&0xf0)!=0xd0)throw new ModelError("Compressed glTF indices are not meshopt data");
		if((header&0x0f)>1)throw new ModelError("This model uses meshopt version {0}, which HyperZebra cannot read yet",header&0x0f);
		int safeEnd=data.length-4;
		In in=new In(data,1,safeEnd);
		int[] last=new int[2];
		for(int i=0;i<count;i++){
			int v=vbyte(in);
			int which=v&1;
			v>>>=1;
			int d=(v>>>1)^-(v&1);
			int idx=last[which]+d;
			last[which]=idx;
			put(out,i,size,idx);
		}
		if(in.at!=safeEnd)throw new ModelError("Compressed glTF indices have data left over");
	}

	// ================================================================== filters

	/** normals and tangents: x, y and a z that also says how long (signed 8- or 16-bit), made a unit vector at full scale */
	static void octahedral(byte[] d,int count,int stride){
		if(stride!=4&&stride!=8)throw new ModelError("An octahedral glTF filter needs 4 or 8 bytes an element");
		boolean wide=stride==8;
		float max=wide?32767:127;
		for(int i=0;i<count;i++){
			float x=get(d,i,0,wide),y=get(d,i,1,wide),z=get(d,i,2,wide)-Math.abs(x)-Math.abs(y);
			float t=Math.min(z,0);
			x+=x>=0?t:-t;
			y+=y>=0?t:-t;
			float l=(float)Math.sqrt(x*x+y*y+z*z);
			float s=l>0?max/l:0;
			set(d,i,0,wide,rnd(x*s)); set(d,i,1,wide,rnd(y*s)); set(d,i,2,wide,rnd(z*s));
		}
	}
	/** rotations: three components and which one was left out (the largest, made again), 16-bit */
	static void quaternion(byte[] d,int count,int stride){
		if(stride!=8)throw new ModelError("A quaternion glTF filter needs 8 bytes an element");
		float scale=(float)(1/Math.sqrt(2));
		for(int i=0;i<count;i++){
			int w3=(short)((d[i*8+6]&255)|(d[i*8+7]&255)<<8);
			int sf=w3|3;
			float ss=scale/sf;
			float x=get(d,i,0,true)*ss,y=get(d,i,1,true)*ss,z=get(d,i,2,true)*ss;
			float ww=1-x*x-y*y-z*z;
			float w=(float)Math.sqrt(Math.max(0,ww));
			int qc=w3&3;
			int xf=rnd(x*32767),yf=rnd(y*32767),zf=rnd(z*32767),wf=rnd(w*32767);
			set(d,i,(qc+1)&3,true,xf); set(d,i,(qc+2)&3,true,yf); set(d,i,(qc+3)&3,true,zf); set(d,i,qc&3,true,wf);
		}
	}
	/** floats as a 24-bit mantissa and an 8-bit exponent */
	static void exponential(byte[] d,int count,int stride){
		if(stride%4!=0)throw new ModelError("An exponential glTF filter needs whole 4-byte numbers");
		for(int at=0;at+3<count*stride;at+=4){
			int v=(d[at]&255)|(d[at+1]&255)<<8|(d[at+2]&255)<<16|(d[at+3]&255)<<24;
			int m=(v<<8)>>8,e=v>>24;
			float f=(float)(Math.scalb(1.0,e)*m);
			int bits=Float.floatToRawIntBits(f);
			d[at]=(byte)bits; d[at+1]=(byte)(bits>>>8); d[at+2]=(byte)(bits>>>16); d[at+3]=(byte)(bits>>>24);
		}
	}
	/** rounded half away from zero */
	private static int rnd(float f){ return (int)(f+(f>=0?0.5f:-0.5f)); }
	private static float get(byte[] d,int i,int k,boolean wide){
		if(wide){ int p=i*8+k*2; return (short)((d[p]&255)|(d[p+1]&255)<<8); }
		return d[i*4+k];
	}
	private static void set(byte[] d,int i,int k,boolean wide,int v){
		if(wide){ int p=i*8+k*2; d[p]=(byte)v; d[p+1]=(byte)(v>>>8); }
		else d[i*4+k]=(byte)v;
	}
}
