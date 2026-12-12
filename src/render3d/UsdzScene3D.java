import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.IdentityHashMap;
import java.util.LinkedHashMap;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.function.IntFunction;

/**
 * The card's 3D as one USDZ file (SHADER-SPEC-ja.md §9, H3): what Reality Composer Pro, Quick Look and Vision Pro open by
 * themselves, with no HyperZebra app round it.
 * <ul>
 * <li>Each model (and each part shown in the 3D) an Xform at its place in the scene, each of its material slots a Mesh of
 *     its own (its triangles; normals; st as USD lays it, v from the bottom).</li>
 * <li>A material with a shader (§4, the stack's own §5.3): its graph as MaterialX nodes for RealityKit (ShaderMaterialX3D's
 *     standalone: what the app gives each draw is written in as the inputs' values, the time is RealityKit's Time node, the
 *     eyes RealityKit's camera), and the shader's substitute PBR values (§6) as a UsdPreviewSurface for what reads no
 *     MaterialX. A standard one: a UsdPreviewSurface (the colour factors multiplied into its pictures); unlit: an unlit
 *     MaterialX node (and the preview's emissive).</li>
 * <li>The pictures as PNG files in textures/; the file a zip of them, stored, each 64-byte aligned (the USDZ rules).</li>
 * <li>Left out (said in {@link Made#notes}): the sky and the background, the particles, the fog, the lights (a viewer lights
 *     it its own way; a toon shader keeps the light it had, written in), the look's grading, animation (the scene as it is now).</li>
 * </ul>
 * Written by the desktop's File menu and HyperZebraTalk's export scene3D; the browser player runs the same code but has no
 * disk to write the file to (Cannot open URL).
 */
final class UsdzScene3D {
	private UsdzScene3D(){}

	/** What was left out or drawn another way (English: the catalogs' keys) */
	static final String NOTE_SKY="The sky and the background colour are not in the file.";
	static final String NOTE_PARTICLES="Particles are not in the file.";
	static final String NOTE_FOG="Fog is not in the file.";
	static final String NOTE_LIGHTS="The file has no lights: the viewer lights it its own way (toon shaders keep this scene's light).";
	static final String NOTE_TIME="Moving shaders go by the viewer's clock, not the stack's.";
	static final String NOTE_EMPTY="There is nothing in the 3D to write.";
	/** A shader that reads the key light (SHADER-SPEC-ja.md §13.4): the values written, the light at the model's middle */
	static final String NOTE_KEY_LIGHT="Shaders that read the key light keep it as it was when the file was written: one light, at the model's middle, and no shadows.";

	/** The file, its scene's text, what was left out */
	static final class Made {
		final byte[] bytes;
		final String usda;
		final List<String> notes;
		Made(byte[] bytes,String usda,List<String> notes){ this.bytes=bytes; this.usda=usda; this.notes=notes; }
	}

	static final String ROOT="/Root",MATERIALS=ROOT+"/Materials";
	private static final String WHITE="textures/white.png";

	/** names: a node's name by its id (null: none) */
	static Made write(Render3DScene scene,IntFunction<String> names){
		return new UsdzScene3D.Writer(scene,names).run();
	}

	// ================================================================== the writer

	private static final class Writer {
		final Render3DScene scene;
		final IntFunction<String> names;
		final Set<String> notes=new LinkedHashSet<>();
		/** the files after the scene's: path → bytes */
		final Map<String,byte[]> files=new LinkedHashMap<>();
		/** pictures written: a texture and what it was multiplied by → its path */
		final Map<Render3DScene.Texture,Map<String,String>> pictures=new IdentityHashMap<>();
		/** materials: their text with the name left out → their name; and the texts in order */
		final Map<String,String> materialNames=new HashMap<>();
		final List<String> materials=new ArrayList<>();
		final Set<String> usedNames=new java.util.HashSet<>();
		final StringBuilder prims=new StringBuilder();
		final Shading3D.Lights lights;
		Writer(Render3DScene scene,IntFunction<String> names){
			this.scene=scene; this.names=names;
			lights=new Shading3D.Lights(scene);
		}

		Made run(){
			int drawn=0;
			Set<String> nodeNames=new java.util.HashSet<>();
			boolean moving=false;
			for(Render3DScene.Node node:scene.nodes){
				if(node.sky){ notes.add(NOTE_SKY); continue; }
				if(!node.visible||node.mesh==null||node.mesh.triangleCount()==0)continue;
				String own=names==null?null:names.apply(node.id);
				String name=unique(nodeNames,identifier(own,node.id<0?"Part":"Node_"+node.id));
				moving|=node(node,name);
				drawn++;
			}
			if((scene.background>>>24)!=0)notes.add(NOTE_SKY);
			if(!scene.particles.isEmpty())notes.add(NOTE_PARTICLES);
			if(scene.fogFar>scene.fogNear)notes.add(NOTE_FOG);
			if(!scene.lights.isEmpty())notes.add(NOTE_LIGHTS);
			if(moving)notes.add(NOTE_TIME);
			if(drawn==0)notes.add(NOTE_EMPTY);
			StringBuilder b=new StringBuilder();
			b.append("#usda 1.0\n(\n    customLayerData = {\n        string creator = \"HyperZebra\"\n    }\n");
			b.append("    defaultPrim = \"Root\"\n    metersPerUnit = 1\n    upAxis = \"Y\"\n)\n\n");
			b.append("def Xform \"Root\" (\n    kind = \"component\"\n)\n{\n");
			b.append("    def Scope \"Materials\"\n    {\n");
			for(int i=0;i<materials.size();i++){ if(i>0)b.append('\n'); b.append(indent(materials.get(i))); }
			b.append("    }\n");
			b.append(prims);
			b.append("}\n");
			String usda=b.toString();
			Map<String,byte[]> all=new LinkedHashMap<>();
			all.put("scene.usda",usda.getBytes(StandardCharsets.UTF_8)); // (the first file: the package's root layer)
			all.putAll(files);
			return new Made(zip(all),usda,new ArrayList<>(notes));
		}

		/** One node: its Xform, a Mesh a slot; whether a shader of it moves */
		private boolean node(Render3DScene.Node node,String name){
			Render3DScene.Mesh mesh=node.mesh;
			boolean moving=false;
			prims.append('\n').append("    def Xform \"").append(name).append("\"\n    {\n");
			prims.append("        matrix4d xformOp:transform = (");
			float[] w=node.world;
			for(int c=0;c<4;c++){
				if(c>0)prims.append(", ");
				prims.append('(');
				for(int r=0;r<4;r++){ if(r>0)prims.append(", "); num(prims,w[c*4+r]); }
				prims.append(')');
			}
			prims.append(")\n        uniform token[] xformOpOrder = [\"xformOp:transform\"]\n");
			int slots=1;
			for(int s:mesh.triangleSlots)slots=Math.max(slots,s+1);
			Set<String> meshNames=new java.util.HashSet<>();
			boolean mirrored=w[0]*(w[5]*w[10]-w[9]*w[6])-w[4]*(w[1]*w[10]-w[9]*w[2])+w[8]*(w[1]*w[6]-w[5]*w[2])<0;
			for(int slot=0;slot<slots;slot++){
				int count=0;
				for(int s:mesh.triangleSlots)if(Math.max(0,s)==slot)count++;
				if(count==0)continue;
				Render3DScene.Material mat=node.material(slot);
				float[] u=Shading3DWgsl.drawUniform(scene,w,mirrored,mat);
				int shader=(int)(u[61]+0.5f);
				boolean oldToon=shader==Shaders3D.STANDARD&&u[60]>0.5f&&u[44]<1;
				ShaderGraph3D g=oldToon?Shaders3D.graph(Shaders3D.TOON):shader>0?Shaders3D.graph(shader):null;
				if(g!=null&&g.moving())moving=true;
				String material=g!=null?shaderMaterial(node,mat,u,g,oldToon):mat.unlit?unlitMaterial(mat):standardMaterial(mat);
				// (a graph adds the flow's offset itself, from its input)
				mesh(node,mesh,slot,count,mat,material,unique(meshNames,slots>1?"Mesh_"+(slot+1):"Mesh"),g==null);
			}
			prims.append("    }\n");
			return moving;
		}

		// ---------------------------------------------------------------- a mesh

		private void mesh(Render3DScene.Node node,Render3DScene.Mesh mesh,int slot,int count,Render3DScene.Material mat,String material,String name,boolean offsetUv){
			int[] map=new int[mesh.vertexCount()];
			java.util.Arrays.fill(map,-1);
			int[] faces=new int[count*3];
			int[] used=new int[mesh.vertexCount()];
			int n=0,f=0;
			for(int t=0;t<mesh.triangleCount();t++){
				if(Math.max(0,mesh.triangleSlots[t])!=slot)continue;
				for(int k=0;k<3;k++){
					int v=mesh.indices[t*3+k];
					if(map[v]<0){ map[v]=n; used[n++]=v; }
					faces[f++]=map[v];
				}
			}
			StringBuilder p=prims;
			p.append("\n        def Mesh \"").append(name).append("\" (\n            prepend apiSchemas = [\"MaterialBindingAPI\"]\n        )\n        {\n");
			if(mat.doubleSided)p.append("            uniform bool doubleSided = 1\n");
			float[] lo={Float.MAX_VALUE,Float.MAX_VALUE,Float.MAX_VALUE},hi={-Float.MAX_VALUE,-Float.MAX_VALUE,-Float.MAX_VALUE};
			for(int i=0;i<n;i++)for(int k=0;k<3;k++){ float c=mesh.positions[used[i]*3+k]; lo[k]=Math.min(lo[k],c); hi[k]=Math.max(hi[k],c); }
			p.append("            float3[] extent = [");
			vec(p,lo,0,3); p.append(", "); vec(p,hi,0,3); p.append("]\n");
			p.append("            int[] faceVertexCounts = [");
			for(int i=0;i<count;i++){ if(i>0)p.append(", "); p.append('3'); }
			p.append("]\n            int[] faceVertexIndices = [");
			for(int i=0;i<faces.length;i++){ if(i>0)p.append(", "); p.append(faces[i]); }
			p.append("]\n            rel material:binding = <").append(MATERIALS).append('/').append(material).append(">\n");
			// normals: the vertices', or each face's own (flat)
			p.append("            normal3f[] normals = [");
			if(mat.flat){
				for(int i=0;i<count;i++){
					float[] fn=faceNormal(mesh,used[faces[i*3]],used[faces[i*3+1]],used[faces[i*3+2]]);
					for(int k=0;k<3;k++){ if(i>0||k>0)p.append(", "); vec(p,fn,0,3); }
				}
				p.append("] (\n                interpolation = \"faceVarying\"\n            )\n");
			}else{
				for(int i=0;i<n;i++){ if(i>0)p.append(", "); vec(p,mesh.normals,used[i]*3,3); }
				p.append("] (\n                interpolation = \"vertex\"\n            )\n");
			}
			p.append("            point3f[] points = [");
			for(int i=0;i<n;i++){ if(i>0)p.append(", "); vec(p,mesh.positions,used[i]*3,3); }
			p.append("]\n");
			// st: v from the bottom (HyperZebra's from the top); a standard material's flow offset added; laid from three sides
			// by the world (triplanar): each face from the side it faces most
			float ou=offsetUv?mat.uvOffsetU:0,ov=offsetUv?mat.uvOffsetV:0;
			p.append("            texCoord2f[] primvars:st = [");
			if(offsetUv&&mat.triplanar){
				float k=1/Math.max(0.001f,mat.triplanarSize);
				for(int i=0;i<count;i++){
					int a=used[faces[i*3]],b=used[faces[i*3+1]],c=used[faces[i*3+2]];
					float[] fn=faceNormal(mesh,a,b,c),wo=node.world;
					float[] wn={wo[0]*fn[0]+wo[4]*fn[1]+wo[8]*fn[2],wo[1]*fn[0]+wo[5]*fn[1]+wo[9]*fn[2],wo[2]*fn[0]+wo[6]*fn[1]+wo[10]*fn[2]};
					float ax=Math.abs(wn[0]),ay=Math.abs(wn[1]),az=Math.abs(wn[2]);
					for(int j=0;j<3;j++){
						int v=j==0?a:j==1?b:c;
						float[] wp=Math3D.transformPoint(node.world,mesh.positions[v*3],mesh.positions[v*3+1],mesh.positions[v*3+2]);
						float su,sv;
						if(ax>=ay&&ax>=az){ su=wp[2]; sv=wp[1]; }else if(ay>=az){ su=wp[0]; sv=wp[2]; }else{ su=wp[0]; sv=wp[1]; }
						if(i>0||j>0)p.append(", ");
						p.append('('); num(p,su*k+ou); p.append(", "); num(p,1-(sv*k+ov)); p.append(')');
					}
				}
				p.append("] (\n                interpolation = \"faceVarying\"\n            )\n");
			}else{
				for(int i=0;i<n;i++){
					if(i>0)p.append(", ");
					p.append('('); num(p,mesh.uvs[used[i]*2]+ou); p.append(", "); num(p,1-(mesh.uvs[used[i]*2+1]+ov)); p.append(')');
				}
				p.append("] (\n                interpolation = \"vertex\"\n            )\n");
			}
			p.append("            uniform token subdivisionScheme = \"none\"\n        }\n");
		}

		private static float[] faceNormal(Render3DScene.Mesh m,int a,int b,int c){
			float[] p=m.positions;
			float ux=p[b*3]-p[a*3],uy=p[b*3+1]-p[a*3+1],uz=p[b*3+2]-p[a*3+2],vx=p[c*3]-p[a*3],vy=p[c*3+1]-p[a*3+1],vz=p[c*3+2]-p[a*3+2];
			float nx=uy*vz-uz*vy,ny=uz*vx-ux*vz,nz=ux*vy-uy*vx;
			float l=(float)Math.sqrt(nx*nx+ny*ny+nz*nz);
			return l>0?new float[]{nx/l,ny/l,nz/l}:new float[]{0,1,0};
		}

		// ---------------------------------------------------------------- materials

		/** A material's name: the same text (its name left out) once */
		private String material(String base,java.util.function.Function<String,String> text){
			String key=text.apply("\u0000");
			String known=materialNames.get(key);
			if(known!=null)return known;
			String name=unique(usedNames,base);
			materialNames.put(key,name);
			materials.add(text.apply(name));
			return name;
		}

		/** A shader's: its graph for RealityKit, the substitute as the preview */
		private String shaderMaterial(Render3DScene.Node node,Render3DScene.Material mat,float[] u,ShaderGraph3D g,boolean oldToon){
			boolean blended=Shading3D.blended(mat);
			boolean blendVariant=(blended||mat.cutout)&&!g.seeThrough;
			if(g.readsLight())notes.add(NOTE_KEY_LIGHT);
			Map<String,String> given=new LinkedHashMap<>();
			given.put("BaseColor",v3(u[32],u[33],u[34]));
			given.put("Opacity",ShaderMaterialX3D.num(u[35]));
			given.put("Emissive",v3(u[36],u[37],u[38]));
			given.put("Metallic",ShaderMaterialX3D.num(u[39]));
			given.put("Roughness",ShaderMaterialX3D.num(Math.max(0.04f,u[40])));
			given.put("Cutoff",ShaderMaterialX3D.num(mat.cutout?u[43]:0));
			given.put("Fog","0");
			given.put("FogColour","(0, 0, 0)");
			given.put("UvOffset","("+ShaderMaterialX3D.num(u[58])+", "+ShaderMaterialX3D.num(u[59])+")");
			List<ShaderGraph3D.Param> ps=g.numbers();
			if(oldToon){
				// (the material's old toon style: its steps, hard, unlit in the shadow, no rim)
				for(ShaderGraph3D.Param q:ps){
					String nm=q.name.toLowerCase(java.util.Locale.ROOT);
					float v=nm.equals("steps")?u[60]:nm.equals("softness")?0.0001f:0;
					given.put(ShaderMaterialX3D.paramInput(q.name),ShaderMaterialX3D.num(v));
				}
				if(g.colour()!=null)given.put(ShaderMaterialX3D.paramInput(g.colour().name),"(0, 0, 0)");
			}else{
				for(int i=0;i<ps.size()&&i<ShaderGraph3D.MAX_NUMBERS;i++)given.put(ShaderMaterialX3D.paramInput(ps.get(i).name),ShaderMaterialX3D.num(u[64+i]));
				if(g.colour()!=null)given.put(ShaderMaterialX3D.paramInput(g.colour().name),v3(u[76],u[77],u[78]));
			}
			// the draw's world rows, normal rows, its 3x3's inverse (Scene3DRenderer.graph's)
			for(int r=0;r<3;r++)given.put("WorldRow"+r,v3(u[r],u[4+r],u[8+r]));
			given.put("WorldOffset",v3(u[12],u[13],u[14]));
			for(int r=0;r<3;r++)given.put("NormalRow"+r,v3(u[16+r],u[20+r],u[24+r]));
			float[] inv=inverse3(u);
			for(int r=0;r<3;r++)given.put("InverseRow"+r,v3(inv[r*3],inv[r*3+1],inv[r*3+2]));
			// the toon light: the scene's strongest at the node, the ambient there
			float[] c=centre(node);
			float[] key=keyLight(c);
			given.put("LightDir",v3(key[0],key[1],key[2]));
			given.put("LightColour",v3(key[3],key[4],key[5]));
			Look3D lk=scene.look;
			given.put("Ambient",v3(lights.ambientR*(lk.skyR+lk.groundR)*0.5f,lights.ambientG*(lk.skyG+lk.groundG)*0.5f,lights.ambientB*(lk.skyB+lk.groundB)*0.5f));
			Render3DScene.Texture[] tex={mat.baseTexture,mat.metallicRoughnessTexture,mat.normalTexture,mat.occlusionTexture,mat.emissiveTexture};
			for(int s=0;s<tex.length;s++)given.put(ShaderMaterialX3D.TEXTURE_INPUTS[s],"@"+picture(tex[s],null)+"@");
			// the substitute: its values over the base texture
			float[] sub=Shaders3D.substitute(oldToon?Shaders3D.TOON:(int)(u[61]+0.5f),new float[]{u[32],u[33],u[34],u[35]},new float[]{u[36],u[37],u[38]},u[39],u[40],
				oldToonNumbers(g,u,oldToon),new float[]{u[76],u[77],u[78]});
			if(sub==null)sub=new float[]{u[32],u[33],u[34],u[35],u[36],u[37],u[38],u[39],u[40]};
			final float[] s=sub;
			String base=ShaderMaterialX3D.materialName(g.id)+(blendVariant?"Blend":"");
			return material(base,name->{
				String path=MATERIALS+"/"+name;
				Preview pv=new Preview(path);
				pv.base(mat.baseTexture,new float[]{s[0],s[1],s[2],s[3]},blended||mat.cutout||s[3]<1,mat);
				pv.emissive(null,new float[]{s[4],s[5],s[6]});
				pv.metal(null,s[7],s[8]);
				if(mat.cutout)pv.threshold(u[43]);
				return ShaderMaterialX3D.standalone(g,blendVariant,MATERIALS,name,given,pv.text(),pv.ref());
			});
		}
		private static float[] oldToonNumbers(ShaderGraph3D g,float[] u,boolean oldToon){
			float[] n=new float[ShaderGraph3D.MAX_NUMBERS];
			if(!oldToon){ System.arraycopy(u,64,n,0,n.length); return n; }
			List<ShaderGraph3D.Param> ps=g.numbers();
			for(int i=0;i<ps.size()&&i<n.length;i++){
				String nm=ps.get(i).name.toLowerCase(java.util.Locale.ROOT);
				n[i]=nm.equals("steps")?u[60]:nm.equals("softness")?0.0001f:0;
			}
			return n;
		}

		/** A standard one: a UsdPreviewSurface */
		private String standardMaterial(Render3DScene.Material mat){
			float[] bc=mat.baseColor;
			return material("Material",name->{
				Preview pv=new Preview(MATERIALS+"/"+name);
				pv.base(mat.baseTexture,new float[]{bc[0],bc[1],bc[2],bc.length>3?bc[3]:1},Shading3D.blended(mat)||mat.cutout,mat);
				pv.emissive(mat.emissiveTexture,mat.emissive);
				pv.metal(mat.metallicRoughnessTexture,mat.metallic,mat.roughness);
				if(mat.normalTexture!=null&&!mat.triplanar)pv.normal(mat.normalTexture);
				if(mat.occlusionTexture!=null)pv.occlusion(mat.occlusionTexture);
				if(mat.cutout)pv.threshold(mat.cutoff);
				StringBuilder b=new StringBuilder();
				b.append("    def Material \"").append(name).append("\"\n    {\n");
				b.append("        token outputs:surface.connect = ").append(pv.ref()).append("\n\n").append(pv.text()).append("\n    }\n");
				return b.toString();
			});
		}

		/** An unlit one: RealityKit's unlit node (its colour as it is), and the preview's emissive for the rest */
		private String unlitMaterial(Render3DScene.Material mat){
			float[] bc=mat.baseColor;
			boolean see=Shading3D.blended(mat)||mat.cutout;
			return material("Unlit",name->{
				String path=MATERIALS+"/"+name;
				Preview pv=new Preview(path);
				pv.unlit(mat.baseTexture,new float[]{bc[0],bc[1],bc[2],bc.length>3?bc[3]:1},see,mat);
				if(mat.cutout)pv.threshold(mat.cutoff);
				StringBuilder b=new StringBuilder();
				b.append("    def Material \"").append(name).append("\"\n    {\n");
				b.append("        token outputs:mtlx:surface.connect = <").append(path).append("/Unlit.outputs:out>\n");
				b.append("        token outputs:surface.connect = ").append(pv.ref()).append("\n\n");
				// (the texture times the colour: st as the preview's, the image as it is)
				b.append("        def Shader \"Uv\"\n        {\n            uniform token info:id = \"ND_texcoord_vector2\"\n            float2 outputs:out\n        }\n\n");
				b.append("        def Shader \"Image\"\n        {\n            uniform token info:id = \"ND_image_color4\"\n");
				b.append("            asset inputs:file = @").append(picture(mat.baseTexture,null)).append("@\n");
				b.append("            float2 inputs:texcoord.connect = <").append(path).append("/Uv.outputs:out>\n            color4f outputs:out\n        }\n\n");
				b.append("        def Shader \"Parts\"\n        {\n            uniform token info:id = \"ND_separate4_color4\"\n");
				b.append("            color4f inputs:in.connect = <").append(path).append("/Image.outputs:out>\n");
				b.append("            float outputs:outr\n            float outputs:outg\n            float outputs:outb\n            float outputs:outa\n        }\n\n");
				b.append("        def Shader \"Rgb\"\n        {\n            uniform token info:id = \"ND_combine3_vector3\"\n");
				String[] ch={"r","g","b"};
				for(int i=0;i<3;i++)b.append("            float inputs:in").append(i+1).append(".connect = <").append(path).append("/Parts.outputs:out").append(ch[i]).append(">\n");
				b.append("            float3 outputs:out\n        }\n\n");
				b.append("        def Shader \"Times\"\n        {\n            uniform token info:id = \"ND_multiply_vector3\"\n");
				b.append("            float3 inputs:in1.connect = <").append(path).append("/Rgb.outputs:out>\n");
				b.append("            float3 inputs:in2 = ").append(v3(bc[0],bc[1],bc[2])).append("\n            float3 outputs:out\n        }\n\n");
				b.append("        def Shader \"Colour\"\n        {\n            uniform token info:id = \"ND_convert_vector3_color3\"\n");
				b.append("            float3 inputs:in.connect = <").append(path).append("/Times.outputs:out>\n            color3f outputs:out\n        }\n\n");
				if(see){
					b.append("        def Shader \"Alpha\"\n        {\n            uniform token info:id = \"ND_multiply_float\"\n");
					b.append("            float inputs:in1.connect = <").append(path).append("/Parts.outputs:outa>\n");
					b.append("            float inputs:in2 = ").append(ShaderMaterialX3D.num(bc.length>3?bc[3]:1)).append("\n            float outputs:out\n        }\n\n");
				}
				b.append("        def Shader \"Unlit\"\n        {\n            uniform token info:id = \"ND_realitykit_unlit_surfaceshader\"\n");
				b.append("            color3f inputs:color.connect = <").append(path).append("/Colour.outputs:out>\n");
				if(see){
					b.append("            float inputs:opacity.connect = <").append(path).append("/Alpha.outputs:out>\n");
					if(mat.cutout)b.append("            float inputs:opacityThreshold = ").append(ShaderMaterialX3D.num(mat.cutoff)).append('\n');
				}
				// (no applyPostProcessToneMap, no texcoord index: Vision Pro's placed view draws a material that has them grey - ShaderMaterialX3D.Mx.unlit)
				b.append("            token outputs:out\n        }\n\n");
				b.append(pv.text()).append("\n    }\n");
				return b.toString();
			});
		}

		/** A UsdPreviewSurface's nodes in a material */
		private final class Preview {
			final String path;
			final List<String> inputs=new ArrayList<>();
			final List<String> nodes=new ArrayList<>();
			boolean st;
			Preview(String path){ this.path=path; }
			String ref(){ return "<"+path+"/Preview.outputs:surface>"; }
			private String texture(String id,Render3DScene.Texture t,float[] mul,boolean colour,String[] outs,String extra){
				String file=picture(t,mul);
				if(!st){
					st=true;
					nodes.add("        def Shader \"PreviewSt\"\n        {\n            uniform token info:id = \"UsdPrimvarReader_float2\"\n"
						+"            string inputs:varname = \"st\"\n            float2 outputs:result\n        }");
				}
				StringBuilder s=new StringBuilder();
				s.append("        def Shader \"").append(id).append("\"\n        {\n            uniform token info:id = \"UsdUVTexture\"\n");
				s.append("            asset inputs:file = @").append(file).append("@\n");
				s.append("            float2 inputs:st.connect = <").append(path).append("/PreviewSt.outputs:result>\n");
				s.append("            token inputs:sourceColorSpace = \"").append(colour?"sRGB":"raw").append("\"\n");
				String wrap=t.repeat?"repeat":"clamp";
				s.append("            token inputs:wrapS = \"").append(wrap).append("\"\n            token inputs:wrapT = \"").append(wrap).append("\"\n");
				if(extra!=null)s.append(extra);
				for(int i=0;i<outs.length;i+=2)s.append("            ").append(outs[i]).append(" outputs:").append(outs[i+1]).append('\n');
				s.append("        }");
				nodes.add(s.toString());
				return "<"+path+"/"+id+".outputs:";
			}
			void base(Render3DScene.Texture t,float[] rgba,boolean see,Render3DScene.Material mat){
				if(t!=null){
					String o=texture("PreviewBase",t,rgba,true,new String[]{"float3","rgb","float","a"},null);
					inputs.add("color3f inputs:diffuseColor.connect = "+o+"rgb>");
					if(see)inputs.add("float inputs:opacity.connect = "+o+"a>");
				}else{
					inputs.add("color3f inputs:diffuseColor = "+v3(rgba[0],rgba[1],rgba[2]));
					if(see)inputs.add("float inputs:opacity = "+ShaderMaterialX3D.num(rgba[3]));
				}
			}
			void unlit(Render3DScene.Texture t,float[] rgba,boolean see,Render3DScene.Material mat){
				inputs.add("color3f inputs:diffuseColor = (0, 0, 0)");
				if(t!=null){
					String o=texture("PreviewBase",t,rgba,true,new String[]{"float3","rgb","float","a"},null);
					inputs.add("color3f inputs:emissiveColor.connect = "+o+"rgb>");
					if(see)inputs.add("float inputs:opacity.connect = "+o+"a>");
				}else{
					inputs.add("color3f inputs:emissiveColor = "+v3(rgba[0],rgba[1],rgba[2]));
					if(see)inputs.add("float inputs:opacity = "+ShaderMaterialX3D.num(rgba[3]));
				}
				inputs.add("float inputs:roughness = 1");
			}
			void emissive(Render3DScene.Texture t,float[] rgb){
				if(t!=null){
					String o=texture("PreviewEmissive",t,new float[]{rgb[0],rgb[1],rgb[2],1},true,new String[]{"float3","rgb"},null);
					inputs.add("color3f inputs:emissiveColor.connect = "+o+"rgb>");
				}else if(rgb[0]>0||rgb[1]>0||rgb[2]>0)inputs.add("color3f inputs:emissiveColor = "+v3(rgb[0],rgb[1],rgb[2]));
			}
			void metal(Render3DScene.Texture t,float metallic,float roughness){
				if(t!=null){
					// (glTF: roughness in G, metallic in B, each times its factor)
					String o=texture("PreviewMetal",t,new float[]{1,roughness,metallic,1},false,new String[]{"float","g","float","b"},null);
					inputs.add("float inputs:metallic.connect = "+o+"b>");
					inputs.add("float inputs:roughness.connect = "+o+"g>");
				}else{
					inputs.add("float inputs:metallic = "+ShaderMaterialX3D.num(metallic));
					inputs.add("float inputs:roughness = "+ShaderMaterialX3D.num(roughness));
				}
			}
			void normal(Render3DScene.Texture t){
				String o=texture("PreviewNormal",t,null,false,new String[]{"float3","rgb"},
					"            float4 inputs:scale = (2, 2, 2, 1)\n            float4 inputs:bias = (-1, -1, -1, 0)\n");
				inputs.add("normal3f inputs:normal.connect = "+o+"rgb>");
			}
			void occlusion(Render3DScene.Texture t){
				String o=texture("PreviewOcclusion",t,null,false,new String[]{"float","r"},null);
				inputs.add("float inputs:occlusion.connect = "+o+"r>");
			}
			void threshold(float cutoff){ inputs.add("float inputs:opacityThreshold = "+ShaderMaterialX3D.num(cutoff)); }
			String text(){
				StringBuilder s=new StringBuilder();
				s.append("        def Shader \"Preview\"\n        {\n            uniform token info:id = \"UsdPreviewSurface\"\n");
				for(String i:inputs)s.append("            ").append(i).append('\n');
				s.append("            token outputs:surface\n        }");
				for(String n:nodes)s.append("\n\n").append(n);
				return s.toString();
			}
		}

		// ---------------------------------------------------------------- the light a toon shader keeps

		private float[] centre(Render3DScene.Node node){
			float[] b=node.mesh.bounds();
			return Math3D.transformPoint(node.world,(b[0]+b[3])/2,(b[1]+b[4])/2,(b[2]+b[5])/2);
		}
		/** toward the strongest light at p, its radiance there (Scene3DRenderer.FrameInfo.keyLight) */
		private float[] keyLight(float[] p){
			float[] best={0,1,0,0,0,0};
			float most=-1;
			for(int i=0;i<lights.count;i++){
				float dx=lights.vec[i*3],dy=lights.vec[i*3+1],dz=lights.vec[i*3+2];
				float r=lights.radiance[i*3],g=lights.radiance[i*3+1],b=lights.radiance[i*3+2];
				if(lights.point[i]){
					dx-=p[0]; dy-=p[1]; dz-=p[2];
					float d2=Math.max(dx*dx+dy*dy+dz*dz,1e-4f),l=(float)Math.sqrt(dx*dx+dy*dy+dz*dz);
					if(l>0){ dx/=l; dy/=l; dz/=l; }
					r/=d2; g/=d2; b/=d2;
				}
				float s=r+g+b;
				if(s>most){ most=s; best=new float[]{dx,dy,dz,r,g,b}; }
			}
			return best;
		}
		/** the inverse of a draw's world 3x3 (u[0..10], column-major), by rows; the identity when it has none */
		private static float[] inverse3(float[] u){
			double a=u[0],b=u[4],c=u[8],d=u[1],e=u[5],f=u[9],g=u[2],h=u[6],i=u[10]; // (rows)
			double det=a*(e*i-f*h)-b*(d*i-f*g)+c*(d*h-e*g);
			if(Math.abs(det)<1e-12)return new float[]{1,0,0,0,1,0,0,0,1};
			double k=1/det;
			return new float[]{(float)((e*i-f*h)*k),(float)((c*h-b*i)*k),(float)((b*f-c*e)*k),
				(float)((f*g-d*i)*k),(float)((a*i-c*g)*k),(float)((c*d-a*f)*k),
				(float)((d*h-e*g)*k),(float)((b*g-a*h)*k),(float)((a*e-b*d)*k)};
		}

		// ---------------------------------------------------------------- pictures

		/**
		 * A texture's PNG in the file (null: a white one), its channels multiplied by mul (rgba; a colour's rgb in linear when
		 * it is the base or emissive colour: given as such) or as it is (null). Each picture and product once.
		 */
		private String picture(Render3DScene.Texture t,float[] mul){
			if(t==null){
				if(!files.containsKey(WHITE))files.put(WHITE,HzPng.encode(new HzImage(4,4,filled(16,0xffffffff))));
				return WHITE;
			}
			if(mul!=null&&mul[0]==1&&mul[1]==1&&mul[2]==1&&mul[3]==1)mul=null;
			String key=mul==null?"":java.util.Arrays.toString(mul);
			Map<String,String> made=pictures.computeIfAbsent(t,k->new HashMap<>());
			String known=made.get(key);
			if(known!=null)return known;
			int[] px=t.argb;
			if(mul!=null){
				px=new int[t.width*t.height];
				for(int i=0;i<px.length;i++){
					int c=t.argb[i];
					int a=Math.round((c>>>24)*clamp01(mul[3]));
					int r=scale(c>>16&255,mul[0]),g=scale(c>>8&255,mul[1]),b=scale(c&255,mul[2]);
					px[i]=a<<24|r<<16|g<<8|b;
				}
			}else if(px.length!=t.width*t.height)px=java.util.Arrays.copyOf(px,t.width*t.height);
			String path="textures/t"+(files.size()+1)+".png";
			files.put(path,HzPng.encode(new HzImage(t.width,t.height,px)));
			made.put(key,path);
			return path;
		}
		/** an sRGB byte times a linear factor */
		private static int scale(int srgb,float f){
			if(f==1)return srgb;
			return Shading3D.toSrgbByte(Shading3D.SRGB_TO_LINEAR[srgb]*Math.max(0,f));
		}
		private static float clamp01(float f){ return f<0?0:f>1?1:f; }
		private static int[] filled(int n,int c){ int[] a=new int[n]; java.util.Arrays.fill(a,c); return a; }
	}

	// ================================================================== text

	/** A name USD takes: ASCII letters, digits and _, not starting with a digit (else the fallback) */
	static String identifier(String name,String fallback){
		StringBuilder s=new StringBuilder();
		if(name!=null)for(char c:name.toCharArray()){
			if(c<128&&(Character.isLetterOrDigit(c)||c=='_'))s.append(c);
			else if(s.length()>0&&s.charAt(s.length()-1)!='_')s.append('_');
		}
		while(s.length()>0&&s.charAt(s.length()-1)=='_')s.setLength(s.length()-1);
		if(s.length()==0||s.chars().allMatch(c->c=='_'))return fallback;
		if(Character.isDigit(s.charAt(0)))s.insert(0,'_');
		return s.toString();
	}
	private static String unique(Set<String> used,String name){
		String n=name;
		for(int k=2;!used.add(n.toLowerCase(java.util.Locale.ROOT));k++)n=name+"_"+k;
		return n;
	}
	private static String indent(String text){
		StringBuilder b=new StringBuilder();
		for(String line:text.split("\n",-1)){
			if(b.length()>0)b.append('\n');
			if(!line.isEmpty())b.append("    ").append(line);
		}
		return b.toString();
	}
	private static String v3(float x,float y,float z){ return "("+ShaderMaterialX3D.num(x)+", "+ShaderMaterialX3D.num(y)+", "+ShaderMaterialX3D.num(z)+")"; }
	private static void vec(StringBuilder b,float[] a,int at,int n){
		b.append('(');
		for(int i=0;i<n;i++){ if(i>0)b.append(", "); num(b,a[at+i]); }
		b.append(')');
	}
	/** A float to 1e-6 (no exponent) */
	static void num(StringBuilder b,float x){
		if(!Float.isFinite(x))x=0;
		long r=Math.round(x*1e6);
		if(r==0){ b.append('0'); return; }
		if(r<0){ b.append('-'); r=-r; }
		b.append(r/1000000);
		long f=r%1000000;
		if(f!=0){
			b.append('.');
			String d=Long.toString(f+1000000).substring(1);
			int e=d.length();
			while(e>0&&d.charAt(e-1)=='0')e--;
			b.append(d,0,e);
		}
	}

	// ================================================================== the package

	/** A zip of the files in order, stored (not compressed), each one's data at a multiple of 64 bytes (the USDZ rules) */
	static byte[] zip(Map<String,byte[]> files){
		java.io.ByteArrayOutputStream out=new java.io.ByteArrayOutputStream();
		java.io.ByteArrayOutputStream central=new java.io.ByteArrayOutputStream();
		int count=0;
		for(Map.Entry<String,byte[]> e:files.entrySet()){
			byte[] name=e.getKey().getBytes(StandardCharsets.UTF_8),data=e.getValue();
			java.util.zip.CRC32 crc=new java.util.zip.CRC32();
			crc.update(data);
			int offset=out.size();
			int at=offset+30+name.length;
			int pad=(64-at%64)%64;
			if(pad>0&&pad<4)pad+=64; // (an extra field is at least its 4-byte head)
			out.write(le32(0x04034b50),0,4);
			out.write(le16(20),0,2); out.write(le16(0),0,2); out.write(le16(0),0,2); // version, flags, stored
			out.write(le16(0),0,2); out.write(le16(0x21),0,2); // time, date (1980-01-01)
			out.write(le32((int)crc.getValue()),0,4); out.write(le32(data.length),0,4); out.write(le32(data.length),0,4);
			out.write(le16(name.length),0,2); out.write(le16(pad),0,2);
			out.write(name,0,name.length);
			if(pad>0){
				out.write(le16(0x1986),0,2); out.write(le16(pad-4),0,2); // (the padding usdzip writes)
				out.write(new byte[pad-4],0,pad-4);
			}
			out.write(data,0,data.length);
			central.write(le32(0x02014b50),0,4);
			central.write(le16(20),0,2); central.write(le16(20),0,2); central.write(le16(0),0,2); central.write(le16(0),0,2);
			central.write(le16(0),0,2); central.write(le16(0x21),0,2);
			central.write(le32((int)crc.getValue()),0,4); central.write(le32(data.length),0,4); central.write(le32(data.length),0,4);
			central.write(le16(name.length),0,2); central.write(le16(0),0,2); central.write(le16(0),0,2);
			central.write(le16(0),0,2); central.write(le16(0),0,2); central.write(le32(0),0,4); central.write(le32(offset),0,4);
			central.write(name,0,name.length);
			count++;
		}
		int cdAt=out.size();
		byte[] cd=central.toByteArray();
		out.write(cd,0,cd.length);
		out.write(le32(0x06054b50),0,4); out.write(le16(0),0,2); out.write(le16(0),0,2);
		out.write(le16(count),0,2); out.write(le16(count),0,2); out.write(le32(cd.length),0,4); out.write(le32(cdAt),0,4); out.write(le16(0),0,2);
		return out.toByteArray();
	}
	private static byte[] le16(int v){ return new byte[]{(byte)v,(byte)(v>>8)}; }
	private static byte[] le32(int v){ return new byte[]{(byte)v,(byte)(v>>8),(byte)(v>>16),(byte)(v>>24)}; }
}
