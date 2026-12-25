/**
 * The 3D scene's arithmetic (3D-BASIC-SPEC-ja.md §3): right-handed, Y up, -Z forward, metres. Matrices are float[16] in
 * column-major order (element (row r, column c) at [c*4+r], as WGSL and glTF keep them); quaternions are float[4] x,y,z,w.
 * Clip space is WebGPU's: x and y -1..1, depth 0 (near) .. 1 (far), so the GPU and the software renderer share the matrices.
 */
final class Math3D {
	private Math3D(){}

	static float[] identity(){
		float[] m=new float[16];
		m[0]=m[5]=m[10]=m[15]=1;
		return m;
	}

	/** a·b */
	static float[] mul(float[] a,float[] b){
		float[] r=new float[16];
		for(int c=0;c<4;c++)for(int row=0;row<4;row++){
			float s=0;
			for(int k=0;k<4;k++)s+=a[k*4+row]*b[c*4+k];
			r[c*4+row]=s;
		}
		return r;
	}

	/** Translation · rotation · scale */
	static float[] trs(float[] t,float[] q,float[] s){
		float x=q[0],y=q[1],z=q[2],w=q[3];
		float xx=x*x,yy=y*y,zz=z*z,xy=x*y,xz=x*z,yz=y*z,wx=w*x,wy=w*y,wz=w*z;
		float[] m=new float[16];
		m[0]=(1-2*(yy+zz))*s[0]; m[1]=2*(xy+wz)*s[0];     m[2]=2*(xz-wy)*s[0];
		m[4]=2*(xy-wz)*s[1];     m[5]=(1-2*(xx+zz))*s[1]; m[6]=2*(yz+wx)*s[1];
		m[8]=2*(xz+wy)*s[2];     m[9]=2*(yz-wx)*s[2];     m[10]=(1-2*(xx+yy))*s[2];
		m[12]=t[0]; m[13]=t[1]; m[14]=t[2]; m[15]=1;
		return m;
	}

	/** The inverse of a general 4x4 matrix (null when singular) */
	static float[] invert(float[] m){
		double[] inv=new double[16];
		double a0=m[0],a1=m[1],a2=m[2],a3=m[3],a4=m[4],a5=m[5],a6=m[6],a7=m[7],a8=m[8],a9=m[9],a10=m[10],a11=m[11],a12=m[12],a13=m[13],a14=m[14],a15=m[15];
		inv[0]=a5*a10*a15-a5*a11*a14-a9*a6*a15+a9*a7*a14+a13*a6*a11-a13*a7*a10;
		inv[4]=-a4*a10*a15+a4*a11*a14+a8*a6*a15-a8*a7*a14-a12*a6*a11+a12*a7*a10;
		inv[8]=a4*a9*a15-a4*a11*a13-a8*a5*a15+a8*a7*a13+a12*a5*a11-a12*a7*a9;
		inv[12]=-a4*a9*a14+a4*a10*a13+a8*a5*a14-a8*a6*a13-a12*a5*a10+a12*a6*a9;
		inv[1]=-a1*a10*a15+a1*a11*a14+a9*a2*a15-a9*a3*a14-a13*a2*a11+a13*a3*a10;
		inv[5]=a0*a10*a15-a0*a11*a14-a8*a2*a15+a8*a3*a14+a12*a2*a11-a12*a3*a10;
		inv[9]=-a0*a9*a15+a0*a11*a13+a8*a1*a15-a8*a3*a13-a12*a1*a11+a12*a3*a9;
		inv[13]=a0*a9*a14-a0*a10*a13-a8*a1*a14+a8*a2*a13+a12*a1*a10-a12*a2*a9;
		inv[2]=a1*a6*a15-a1*a7*a14-a5*a2*a15+a5*a3*a14+a13*a2*a7-a13*a3*a6;
		inv[6]=-a0*a6*a15+a0*a7*a14+a4*a2*a15-a4*a3*a14-a12*a2*a7+a12*a3*a6;
		inv[10]=a0*a5*a15-a0*a7*a13-a4*a1*a15+a4*a3*a13+a12*a1*a7-a12*a3*a5;
		inv[14]=-a0*a5*a14+a0*a6*a13+a4*a1*a14-a4*a2*a13-a12*a1*a6+a12*a2*a5;
		inv[3]=-a1*a6*a11+a1*a7*a10+a5*a2*a11-a5*a3*a10-a9*a2*a7+a9*a3*a6;
		inv[7]=a0*a6*a11-a0*a7*a10-a4*a2*a11+a4*a3*a10+a8*a2*a7-a8*a3*a6;
		inv[11]=-a0*a5*a11+a0*a7*a9+a4*a1*a11-a4*a3*a9-a8*a1*a7+a8*a3*a5;
		inv[15]=a0*a5*a10-a0*a6*a9-a4*a1*a10+a4*a2*a9+a8*a1*a6-a8*a2*a5;
		double det=a0*inv[0]+a1*inv[4]+a2*inv[8]+a3*inv[12];
		if(det==0||!Double.isFinite(det))return null;
		float[] r=new float[16];
		for(int i=0;i<16;i++)r[i]=(float)(inv[i]/det);
		return r;
	}

	/** The matrix that takes normals of a model with matrix m to world space: the inverse transpose of its upper 3x3 (as a 4x4) */
	static float[] normalMatrix(float[] m){
		float[] inv=invert(m);
		if(inv==null)return identity();
		float[] r=new float[16];
		for(int c=0;c<3;c++)for(int row=0;row<3;row++)r[c*4+row]=inv[row*4+c];
		r[15]=1;
		return r;
	}

	/** A right-handed perspective projection to WebGPU's clip space. far <= 0: no far plane. */
	static float[] perspective(float fovYDegrees,float aspect,float near,float far){
		float f=(float)(1/Math.tan(Math.toRadians(fovYDegrees)/2));
		float[] m=new float[16];
		m[0]=f/aspect; m[5]=f; m[11]=-1;
		if(far>near){ m[10]=far/(near-far); m[14]=near*far/(near-far); }
		else{ m[10]=-1; m[14]=-near; }
		return m;
	}

	/** A right-handed orthographic projection; height is the visible height in metres */
	static float[] orthographic(float height,float aspect,float near,float far){
		float h=height/2,w=h*aspect;
		float[] m=new float[16];
		m[0]=1/w; m[5]=1/h; m[10]=1/(near-far); m[14]=near/(near-far); m[15]=1;
		return m;
	}

	// ================================================================== quaternions

	static float[] quatIdentity(){ return new float[]{0,0,0,1}; }

	static float[] quatAxisAngle(float ax,float ay,float az,float degrees){
		double len=Math.sqrt(ax*ax+ay*ay+az*az);
		if(len==0)return quatIdentity();
		double h=Math.toRadians(degrees)/2,s=Math.sin(h)/len;
		return new float[]{(float)(ax*s),(float)(ay*s),(float)(az*s),(float)Math.cos(h)};
	}

	/** a·b: b's rotation first, then a's */
	static float[] quatMul(float[] a,float[] b){
		return new float[]{
			a[3]*b[0]+a[0]*b[3]+a[1]*b[2]-a[2]*b[1],
			a[3]*b[1]-a[0]*b[2]+a[1]*b[3]+a[2]*b[0],
			a[3]*b[2]+a[0]*b[1]-a[1]*b[0]+a[2]*b[3],
			a[3]*b[3]-a[0]*b[0]-a[1]*b[1]-a[2]*b[2]};
	}

	static float[] quatNormalize(float[] q){
		double len=Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);
		if(len==0||!Double.isFinite(len))return quatIdentity();
		return new float[]{(float)(q[0]/len),(float)(q[1]/len),(float)(q[2]/len),(float)(q[3]/len)};
	}

	/** Between two turns the short way, u 0 to 1 (a little past them too): the quaternions at a and b of the arrays, into out */
	static void quatSlerp(float[] qa,int a,float[] qb,int b,float u,float[] out){
		float ax=qa[a],ay=qa[a+1],az=qa[a+2],aw=qa[a+3],bx=qb[b],by=qb[b+1],bz=qb[b+2],bw=qb[b+3];
		float d=ax*bx+ay*by+az*bz+aw*bw;
		if(d<0){ d=-d; bx=-bx; by=-by; bz=-bz; bw=-bw; }
		float s0,s1;
		if(d>0.9995f){ s0=1-u; s1=u; }
		else{
			double th=Math.acos(Math.min(1,d)),sn=Math.sin(th);
			s0=(float)(Math.sin((1-u)*th)/sn); s1=(float)(Math.sin(u*th)/sn);
		}
		out[0]=s0*ax+s1*bx; out[1]=s0*ay+s1*by; out[2]=s0*az+s1*bz; out[3]=s0*aw+s1*bw;
		quatNormalizeIn(out);
	}
	static float[] quatSlerp(float[] a,float[] b,float u){ float[] q=new float[4]; quatSlerp(a,0,b,0,u,q); return q; }
	/** The quaternion in the array itself made one of length 1 */
	static void quatNormalizeIn(float[] q){
		float l=(float)Math.sqrt(q[0]*q[0]+q[1]*q[1]+q[2]*q[2]+q[3]*q[3]);
		if(l>0)for(int i=0;i<4;i++)q[i]/=l; else { q[0]=q[1]=q[2]=0; q[3]=1; }
	}

	/**
	 * The `rotation` property's degrees x,y,z (§3): yaw about Y, then pitch about the turned X, then roll about the turned Z
	 * (q = qY · qX · qZ).
	 */
	static float[] quatFromEuler(float xDeg,float yDeg,float zDeg){
		return quatMul(quatMul(quatAxisAngle(0,1,0,yDeg),quatAxisAngle(1,0,0,xDeg)),quatAxisAngle(0,0,1,zDeg));
	}

	/** The inverse of quatFromEuler: degrees x,y,z (pitch in -90..90) */
	static float[] eulerFromQuat(float[] q){
		float x=q[0],y=q[1],z=q[2],w=q[3];
		// rotation matrix entries of qY·qX·qZ: m12 = -sin(pitch)
		double m12=2*(y*z-w*x);
		double pitch=Math.asin(Math.max(-1,Math.min(1,-m12)));
		double yaw,roll;
		if(Math.abs(m12)<0.999999){
			yaw=Math.atan2(2*(x*z+w*y),1-2*(x*x+y*y));
			roll=Math.atan2(2*(x*y+w*z),1-2*(x*x+z*z));
		}else{ // gimbal lock: all of the turn in yaw
			yaw=Math.atan2(-2*(x*z-w*y),1-2*(y*y+z*z));
			roll=0;
		}
		return new float[]{(float)Math.toDegrees(pitch),(float)Math.toDegrees(yaw),(float)Math.toDegrees(roll)};
	}

	/** v turned by q */
	static float[] rotate(float[] q,float[] v){
		float x=q[0],y=q[1],z=q[2],w=q[3];
		float tx=2*(y*v[2]-z*v[1]),ty=2*(z*v[0]-x*v[2]),tz=2*(x*v[1]-y*v[0]);
		return new float[]{v[0]+w*tx+(y*tz-z*ty),v[1]+w*ty+(z*tx-x*tz),v[2]+w*tz+(x*ty-y*tx)};
	}

	/** The rotation that turns -Z toward target from eye, with +Y kept up as far as possible */
	static float[] quatLookAt(float[] eye,float[] target){
		float fx=target[0]-eye[0],fy=target[1]-eye[1],fz=target[2]-eye[2];
		double fl=Math.sqrt(fx*fx+fy*fy+fz*fz);
		if(fl==0)return quatIdentity();
		fx/=fl; fy/=fl; fz/=fl;
		// z axis of the camera = -forward
		float zx=-fx,zy=-fy,zz=-fz;
		float ux=0,uy=1,uz=0;
		if(Math.abs(zy)>0.9999f){ ux=0; uy=0; uz=zy>0?1:-1; }
		// x = up × z
		float xx=uy*zz-uz*zy,xy=uz*zx-ux*zz,xz=ux*zy-uy*zx;
		double xl=Math.sqrt(xx*xx+xy*xy+xz*xz);
		xx/=xl; xy/=xl; xz/=xl;
		float yx=zy*xz-zz*xy,yy=zz*xx-zx*xz,yz=zx*xy-zy*xx;
		return quatFromBasis(xx,xy,xz,yx,yy,yz,zx,zy,zz);
	}

	/** The quaternion of the rotation matrix whose columns are the axes x, y, z */
	static float[] quatFromBasis(float m00,float m10,float m20,float m01,float m11,float m21,float m02,float m12,float m22){
		double tr=m00+m11+m22,x,y,z,w;
		if(tr>0){ double s=Math.sqrt(tr+1)*2; w=s/4; x=(m21-m12)/s; y=(m02-m20)/s; z=(m10-m01)/s; }
		else if(m00>m11&&m00>m22){ double s=Math.sqrt(1+m00-m11-m22)*2; w=(m21-m12)/s; x=s/4; y=(m01+m10)/s; z=(m02+m20)/s; }
		else if(m11>m22){ double s=Math.sqrt(1+m11-m00-m22)*2; w=(m02-m20)/s; x=(m01+m10)/s; y=s/4; z=(m12+m21)/s; }
		else{ double s=Math.sqrt(1+m22-m00-m11)*2; w=(m10-m01)/s; x=(m02+m20)/s; y=(m12+m21)/s; z=s/4; }
		return quatNormalize(new float[]{(float)x,(float)y,(float)z,(float)w});
	}

	/** p transformed by m as a point (w = 1), the result divided by its w */
	static float[] transformPoint(float[] m,float x,float y,float z){
		float rx=m[0]*x+m[4]*y+m[8]*z+m[12],ry=m[1]*x+m[5]*y+m[9]*z+m[13],rz=m[2]*x+m[6]*y+m[10]*z+m[14],rw=m[3]*x+m[7]*y+m[11]*z+m[15];
		if(rw!=0&&rw!=1){ rx/=rw; ry/=rw; rz/=rw; }
		return new float[]{rx,ry,rz};
	}
}
