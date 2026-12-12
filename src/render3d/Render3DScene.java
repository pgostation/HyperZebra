import java.util.ArrayList;
import java.util.List;

/**
 * What a renderer draws (3D-BASIC-SPEC-ja.md §9): the scene-level description every backend takes - the software renderer,
 * wgpu (Vulkan / Metal) and the browser's WebGPU. It holds no HyperTalk state: the 3D scene part (scene3D) and its nodes
 * build one of these, and a renderer only reads it. Meshes, materials and textures may be shared by many nodes and scenes;
 * each carries a version that its owner bumps after changing it in place, so a GPU backend knows when to upload it again.
 * <p>
 * Colours given to the renderer are linear (glTF's factors); textures hold sRGB ARGB pixels as images do. The background
 * and fog colours are sRGB like every other colour an author types.
 */
final class Render3DScene {
	/** The background behind everything, sRGB ARGB; alpha 0 lets the card show through (`transparent`) */
	int background=0xff000000;
	/** Ambient light, linear */
	float[] ambient={0.2f,0.2f,0.2f};
	/** Fog: none when fogFar <= fogNear. Colour sRGB RGB. */
	int fogColor=0xffffff;
	float fogNear=0,fogFar=0;
	/** `antialias`, 1..4: above 1 every backend takes 4 samples a pixel (GPU 4x multisampling, software 2x2) */
	int antialias=1;
	/** The stack's look (SHADER-SPEC-ja.md §11): grading, the hemisphere's ambient, the default shader */
	Look3D look=Look3D.DEFAULT;
	/** The 3D clock, seconds: what moving shaders (Shaders3D) go by */
	float time;
	final Camera camera=new Camera();
	final List<Light> lights=new ArrayList<>();
	final List<Node> nodes=new ArrayList<>();
	/** The particles of the emitters shown (PARTICLE-3D-SPEC-ja.md §6), one entry an emitter; drawn after the opaque nodes */
	final List<Particles> particles=new ArrayList<>();
	/** Where the particles turn to face (PARTICLE-3D-SPEC-ja.md §7.1): the camera's place unless set (VR: between the eyes;
	 *  a panorama: its middle), null: the camera's */
	float[] particleEye;

	// ================================================================== parts of a scene

	/** A texture: ARGB pixels (not premultiplied), first row = top (glTF's UV 0,0 is the top left) */
	static final class Texture {
		final int width,height;
		final int[] argb;
		/** Linear filtering (false: nearest, for pixel art) */
		boolean smooth=true;
		/** Repeat outside 0..1 (false: clamp to the edge) */
		boolean repeat=true;
		int version;
		/** A page's video it shows (the browser's 3D draws it straight from the page's video: VR-SPEC-ja.md §9.6; argb is then
		 *  what Java draws), 0 none; and which of its picture: 0 all, 1 the left half, 2 the right half */
		int videoClip,videoHalf;
		Texture(int width,int height,int[] argb){
			if(width<=0||height<=0||argb.length<width*height)throw new IllegalArgumentException("texture size");
			this.width=width; this.height=height; this.argb=argb;
		}
	}

	/** A metallic-roughness material (§4.3), linear factors */
	static final class Material {
		float[] baseColor={1,1,1,1};
		Texture baseTexture;
		/** The right eye's base texture (a spatial photo or video: VR-SPEC-ja.md §9); null: both eyes see baseTexture. Views
		 *  with one eye (the card, the desktop, movies) and the left eye draw baseTexture */
		Texture rightTexture;
		float metallic=0,roughness=1;
		/** glTF: metallic in B, roughness in G */
		Texture metallicRoughnessTexture;
		Texture normalTexture;
		float normalScale=1;
		/** glTF: occlusion in R */
		Texture occlusionTexture;
		float occlusionStrength=1;
		float[] emissive={0,0,0};
		Texture emissiveTexture;
		/** Colour as it is, no lighting (KHR_materials_unlit) */
		boolean unlit;
		boolean doubleSided;
		/** alphaMode MASK: alpha below cutoff is not drawn */
		boolean cutout;
		float cutoff=0.5f;
		/**
		 * A Phong highlight in place of the metallic-roughness one (an MTL's Ks and Ns): strength 0..1 (below 0:
		 * none of this, the PBR highlight) and shininess 1..1000 (Shading3D)
		 */
		float specular=-1,shininess=32;
		/** alphaMode BLEND: see-through by its alpha (also when the base colour's alpha is below 1): Shading3D.blended */
		boolean blend;
		/** One normal per face (the face's own), not the smoothed vertex normals */
		boolean flat;
		/** The sky (Sky3D): as unlit, and no fog over it */
		boolean sky;
		/** Toon shading (3D-MODELER-SPEC-ja.md §5.1): each light's strength rounded up to so many steps, a hard highlight; 0 off */
		int toonSteps;
		/** Left out of a model's outline (a figure's eyes and mouth) */
		boolean noOutline;
		/** The base texture laid from the three sides by the world position (no UVs needed), a repeat every triplanarSize
		 *  metres (3D-MODELER-SPEC-ja.md §7); the normal map is not used then */
		boolean triplanar; float triplanarSize=2;
		/** Added to every texture coordinate: moving water (textureFlow) */
		float uvOffsetU,uvOffsetV;
		/** Its shader (Shaders3D; INHERIT: the stack's default), parameters (null or NaN: the shader's defaults) and colour (sRGB; null: its default) */
		int shader=Shaders3D.INHERIT;
		float[] shaderParams;
		Integer shaderColor;
		int version;
		/** A copy that shares the textures */
		Material copy(){
			Material m=new Material();
			m.baseColor=baseColor.clone(); m.baseTexture=baseTexture; m.rightTexture=rightTexture; m.metallic=metallic; m.roughness=roughness;
			m.metallicRoughnessTexture=metallicRoughnessTexture; m.normalTexture=normalTexture; m.normalScale=normalScale;
			m.occlusionTexture=occlusionTexture; m.occlusionStrength=occlusionStrength; m.emissive=emissive.clone();
			m.emissiveTexture=emissiveTexture; m.unlit=unlit; m.doubleSided=doubleSided; m.cutout=cutout; m.cutoff=cutoff; m.flat=flat; m.blend=blend; m.specular=specular; m.shininess=shininess; m.sky=sky;
			m.triplanar=triplanar; m.triplanarSize=triplanarSize; m.uvOffsetU=uvOffsetU; m.uvOffsetV=uvOffsetV;
			m.toonSteps=toonSteps; m.noOutline=noOutline;
			m.shader=shader; m.shaderParams=shaderParams==null?null:shaderParams.clone(); m.shaderColor=shaderColor;
			return m;
		}
	}

	/**
	 * Triangles with positions, normals, texture coordinates and tangents per vertex; each triangle has a material slot
	 * (0-based here; HyperTalk numbers slots from 1).
	 */
	static final class Mesh {
		final float[] positions;
		float[] normals;
		final float[] uvs;
		/** x,y,z,handedness per vertex; made from the UVs when a material has a normal texture */
		float[] tangents;
		final int[] indices;
		final int[] triangleSlots;
		final List<Material> slots=new ArrayList<>();
		int version;
		private float[] bounds;

		/** normals and uvs may be null (normals are then computed, uvs are 0) */
		Mesh(float[] positions,float[] normals,float[] uvs,int[] indices,int[] triangleSlots){
			int n=positions.length/3;
			if(positions.length!=n*3||indices.length%3!=0)throw new IllegalArgumentException("mesh arrays");
			for(int i:indices)if(i<0||i>=n)throw new IllegalArgumentException("mesh index "+i);
			if(normals!=null&&normals.length!=n*3)throw new IllegalArgumentException("mesh normals");
			if(uvs!=null&&uvs.length!=n*2)throw new IllegalArgumentException("mesh uvs");
			if(triangleSlots!=null&&triangleSlots.length!=indices.length/3)throw new IllegalArgumentException("mesh slots");
			this.positions=positions; this.indices=indices;
			this.uvs=uvs!=null?uvs:new float[n*2];
			this.triangleSlots=triangleSlots!=null?triangleSlots:new int[indices.length/3];
			this.normals=normals!=null?normals:computeNormals(positions,indices);
		}
		/** The vertices were moved in place (an animation's pose): drawn and picked afresh */
		public void moved(){ version++; bounds=null; if(tangentsMade)tangents=null; }
		/** The tangents were made from the UVs (made again after a pose), not given by the file */
		private boolean tangentsMade;
		/** A mesh of its own to pose: new positions, normals and tangents; the rest shared */
		Mesh posable(){
			Mesh m=new Mesh(this);
			return m;
		}
		private Mesh(Mesh o){
			positions=o.positions.clone(); normals=o.normals.clone();
			tangents=o.tangents==null||o.tangentsMade?null:o.tangents.clone(); tangentsMade=o.tangentsMade;
			uvs=o.uvs; indices=o.indices; triangleSlots=o.triangleSlots; slots.addAll(o.slots);
		}
		/** A mesh of its own (its slots, version, tangents) on the same geometry: the arrays shared, never written in place
		 *  (a pose or a cloth works on posable()'s copies) */
		Mesh sharingGeometry(){
			Mesh m=new Mesh(positions,normals,uvs,indices,triangleSlots,true);
			m.bounds=bounds;
			return m;
		}
		private Mesh(float[] positions,float[] normals,float[] uvs,int[] indices,int[] triangleSlots,boolean checked){
			this.positions=positions; this.normals=normals; this.uvs=uvs; this.indices=indices; this.triangleSlots=triangleSlots;
		}
		int vertexCount(){ return positions.length/3; }
		int triangleCount(){ return indices.length/3; }
		/** The material of a slot (a white default when the slot has none) */
		Material material(int slot){ return slot>=0&&slot<slots.size()&&slots.get(slot)!=null?slots.get(slot):DEFAULT_MATERIAL; }

		/** minX,minY,minZ,maxX,maxY,maxZ */
		float[] bounds(){
			if(bounds==null){
				float[] b={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
				for(int i=0;i<positions.length;i+=3)for(int k=0;k<3;k++){
					b[k]=Math.min(b[k],positions[i+k]); b[k+3]=Math.max(b[k+3],positions[i+k]);
				}
				if(positions.length==0)b=new float[6];
				bounds=b;
			}
			return bounds;
		}

		/** Area-weighted vertex normals */
		static float[] computeNormals(float[] p,int[] idx){
			float[] n=new float[p.length];
			for(int t=0;t<idx.length;t+=3){
				int a=idx[t]*3,b=idx[t+1]*3,c=idx[t+2]*3;
				float ux=p[b]-p[a],uy=p[b+1]-p[a+1],uz=p[b+2]-p[a+2],vx=p[c]-p[a],vy=p[c+1]-p[a+1],vz=p[c+2]-p[a+2];
				float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
				for(int v:new int[]{a,b,c}){ n[v]+=nx; n[v+1]+=ny; n[v+2]+=nz; }
			}
			for(int i=0;i<n.length;i+=3){
				double l=Math.sqrt(n[i]*n[i]+n[i+1]*n[i+1]+n[i+2]*n[i+2]);
				if(l>0){ n[i]/=l; n[i+1]/=l; n[i+2]/=l; } else n[i+1]=1;
			}
			return n;
		}

		/** Per-vertex tangents from the UVs (accumulated per triangle, orthogonalised against the normal) */
		float[] tangents(){
			if(tangents!=null)return tangents;
			int n=vertexCount();
			float[] tan=new float[n*3],bit=new float[n*3],t4=new float[n*4];
			float[] p=positions,uv=uvs;
			for(int t=0;t<indices.length;t+=3){
				int i0=indices[t],i1=indices[t+1],i2=indices[t+2];
				float e1x=p[i1*3]-p[i0*3],e1y=p[i1*3+1]-p[i0*3+1],e1z=p[i1*3+2]-p[i0*3+2];
				float e2x=p[i2*3]-p[i0*3],e2y=p[i2*3+1]-p[i0*3+1],e2z=p[i2*3+2]-p[i0*3+2];
				float du1=uv[i1*2]-uv[i0*2],dv1=uv[i1*2+1]-uv[i0*2+1],du2=uv[i2*2]-uv[i0*2],dv2=uv[i2*2+1]-uv[i0*2+1];
				float d=du1*dv2-du2*dv1;
				if(d==0)continue;
				float r=1/d;
				float tx=(e1x*dv2-e2x*dv1)*r,ty=(e1y*dv2-e2y*dv1)*r,tz=(e1z*dv2-e2z*dv1)*r;
				float bx=(e2x*du1-e1x*du2)*r,by=(e2y*du1-e1y*du2)*r,bz=(e2z*du1-e1z*du2)*r;
				for(int v:new int[]{i0,i1,i2}){ tan[v*3]+=tx; tan[v*3+1]+=ty; tan[v*3+2]+=tz; bit[v*3]+=bx; bit[v*3+1]+=by; bit[v*3+2]+=bz; }
			}
			for(int v=0;v<n;v++){
				float nx=normals[v*3],ny=normals[v*3+1],nz=normals[v*3+2];
				float tx=tan[v*3],ty=tan[v*3+1],tz=tan[v*3+2];
				float dot=nx*tx+ny*ty+nz*tz;
				tx-=nx*dot; ty-=ny*dot; tz-=nz*dot;
				double l=Math.sqrt(tx*tx+ty*ty+tz*tz);
				if(l<1e-12){ // any vector across the normal
					if(Math.abs(nx)<0.9f){ tx=0; ty=-nz; tz=ny; } else { tx=nz; ty=0; tz=-nx; }
					l=Math.sqrt(tx*tx+ty*ty+tz*tz);
				}
				tx/=l; ty/=l; tz/=l;
				// handedness: sign of (n × t) · bitangent
				float cx=ny*tz-nz*ty,cy=nz*tx-nx*tz,cz=nx*ty-ny*tx;
				float w=cx*bit[v*3]+cy*bit[v*3+1]+cz*bit[v*3+2]<0?-1:1;
				t4[v*4]=tx; t4[v*4+1]=ty; t4[v*4+2]=tz; t4[v*4+3]=w;
			}
			tangents=t4; tangentsMade=true;
			return t4;
		}
	}

	static final Material DEFAULT_MATERIAL=new Material();

	/**
	 * The scene as the right eye sees it (VR-SPEC-ja.md §9): every drawn material with a right eye's texture shows that in
	 * place of its base texture until the returned action puts them back (a VR180 capture draws the eyes one after the other;
	 * a material several nodes share is changed once). Nothing to do: an action that does nothing.
	 */
	Runnable rightEye(){
		java.util.IdentityHashMap<Material,Texture> swapped=new java.util.IdentityHashMap<>();
		for(Node n:nodes){
			if(n.mesh==null)continue;
			int slots=Math.max(n.mesh.slots.size(),n.overrides==null?0:n.overrides.length);
			for(int k=0;k<Math.max(1,slots);k++){
				Material m=n.material(k);
				if(m.rightTexture==null||swapped.containsKey(m))continue;
				swapped.put(m,m.baseTexture);
				m.baseTexture=m.rightTexture;
				m.version++;
			}
		}
		if(swapped.isEmpty())return ()->{};
		return ()->{ for(java.util.Map.Entry<Material,Texture> e:swapped.entrySet()){ e.getKey().baseTexture=e.getValue(); e.getKey().version++; } };
	}

	/** A drawn object: a mesh at a world transform, with materials of its own over some of the mesh's slots */
	static final class Node {
		Mesh mesh;
		/** World matrix (column-major) */
		float[] world=Math3D.identity();
		boolean visible=true;
		/** Materials that replace the mesh's for this node only, by slot (null entries: the mesh's) */
		Material[] overrides;
		/** The scene part's node id, for hit tests and messages */
		int id;
		/** Casts a shadow when a light casts them */
		boolean castsShadow=true;
		/** Hit by rays (Pick3D): not the sky */
		boolean pickable=true;
		/** The sky's sphere round the camera (Sky3D): not in the box shadows are fitted to */
		boolean sky;
		Material material(int slot){
			if(overrides!=null&&slot>=0&&slot<overrides.length&&overrides[slot]!=null)return overrides[slot];
			return mesh.material(slot);
		}
	}

	static final class Light {
		static final int DIRECTIONAL=0,POINT=1,SPOT=2;
		int type=DIRECTIONAL;
		/** Linear colour and intensity (glTF KHR_lights_punctual: directional in lux-like units, 1 = full; point in candela) */
		float[] color={1,1,1};
		float intensity=1;
		/** World direction the light travels (directional) */
		float[] direction={0,-1,0};
		/** World position (point) */
		float[] position={0,0,0};
		/** Point light range: no light past it; <= 0 no limit */
		float range=0;
		/** A spot light's cone (glTF KHR_lights_punctual): full light inside the inner angle, none past the outer, radians from
		 *  its direction (which it shines along: {@link #direction}) */
		float innerCone=0,outerCone=(float)(Math.PI/4);
		boolean enabled=true;
		/** Casts shadows (a directional light; the first such one only: Shading3D, 3D-BASIC-SPEC-ja.md 0.2) */
		boolean shadows;
	}

	static final class Camera {
		static final int PERSPECTIVE=0,ORTHOGRAPHIC=1;
		int projection=PERSPECTIVE;
		/** Vertical field of view, degrees (perspective) */
		float fieldOfView=50;
		/** Visible height in metres (orthographic) */
		float height=2;
		float near=0.05f,far=1000;
		float[] position={0,0,5};
		float[] rotation=Math3D.quatIdentity();

		float[] view(){ float[] v=Math3D.invert(Math3D.trs(position,rotation,new float[]{1,1,1})); return v!=null?v:Math3D.identity(); }
		float[] projection(float aspect){
			return projection==ORTHOGRAPHIC?Math3D.orthographic(height,aspect,near,far>near?far:near+1000):Math3D.perspective(fieldOfView,aspect,near,far);
		}
	}

	/**
	 * One emitter's particles as a renderer draws them (Particles3D): each particle {@link Particles3D#FLOATS} floats in the
	 * world: x, y, z, its speed vx, vy, vz (m/s), size (m), turn (radians), the colour as RGBA bytes (R in the lowest byte, sRGB,
	 * alpha 0-255) read by Float.intBitsToFloat, its picture's cell, and two spare
	 */
	static final class Particles {
		static final int NORMAL=0,ADD=1;
		/** toward the eye (up the world's up), long along its velocity, flat on the ground (XZ), upright turning round y only */
		static final int FACE_CAMERA=0,FACE_VELOCITY=1,FACE_FLAT=2,FACE_UP=3;
		/** per particle (Particles3D.FLOATS): position, velocity, size, turn, RGBA bits, its picture's cell, (GPU: near fade, distance) */
		float[] data=new float[0];
		int count;
		int blend=NORMAL,facing=FACE_CAMERA;
		/** the picture's cell in the atlas (Particles3D.CIRCLE …) when it has no texture */
		int shape;
		/** its own picture (null: the atlas), cut into cols × rows cells (a flipbook) read left to right, top to bottom */
		Texture texture;
		int cols=1,rows=1;
		/** lit by the ambient and the directional lights (Particles3D.light); else its own colour */
		boolean lit;
		/** facing velocity: how much longer a particle is for each m/s of its speed (stretch) */
		float stretch=0.05f;
		/** near fade (m): gone nearer than nearFade[0], whole from nearFade[1] (0,0: none) */
		float[] nearFade={0,0};
		/** where it is, for drawing it among the see-through nodes (its emitter's world place) */
		float[] centre={0,0,0};
		/** the emitter's node id */
		int id;
	}
}
