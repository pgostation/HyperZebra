/**
 * A material slot of a model (3D-BASIC-SPEC-ja.md §4.3): `material3D 2 of model3D "Robot"`, `material3D "Metal" of …`. The
 * model's file (or, for a primitive, the model's own colour and finish) gives the material; what a script or the author sets
 * here is kept as this model's own change over it - the file and the other models using it stay as they are. Setting a
 * property to empty takes that change back.
 */
public class OMaterial3D extends OObject {
	final int slot;
	Integer color,emissive;
	Float alpha,metallic,roughness;
	Boolean unlit,doubleSided,cutout,flat;
	/** Its texture (Scene3DTextures; "none": none) and how it is sampled; a Phong highlight (specular < 0: none) */
	String texture;
	/** The right eye's texture (VR-SPEC-ja.md §9: a spatial photo's other picture; values as texture; "none": none) */
	String rightTexture;
	/** The normal, occlusion and emissive maps over the file's (Scene3DTextures; "none": the file's taken away) */
	String normalTexture,occlusionTexture,emissiveTexture,roughnessTexture;
	Boolean textureSmooth,textureRepeat;
	Float specular,shininess;
	/** This slot's own shader (SHADER-SPEC-ja.md §12): null or none chosen, the model's */
	Scene3DShaders shaders;

	OMaterial3D(ONode3D node,int slot){
		this.parent=node; this.slot=slot; this.id=slot+1;
		this.objectType="material3d";
		this.scriptList=new java.util.ArrayList<>();
		// (the name is the slot's in the model's file: a material3D read with the stack's XML before a web page has
		// downloaded that file gets it when the file is read - opening the stack does not wait for every card's models)
		String n=node.slotNameIfReady(slot);
		this.name=n==null?"":n;
		if(n==null){ unnamed=true; node.unnamedSlots=true; }
	}
	private boolean unnamed;
	/** The slot's name from the model's file, once it can be read (reading it waits for the file when it has not come) */
	void named(){
		if(!unnamed)return;
		unnamed=false;
		name=node().slotName(slot);
	}

	ONode3D node(){ return (ONode3D)parent; }
	@Override public String typeName(){ return "material3D"; }
	@Override public String getShortShortName(){ return "material3D "+(slot+1); }
	@Override public String getShortName(){ named(); return name.isEmpty()?"material3D "+(slot+1):"material3D \""+name+"\""; }
	@Override public String getIdName(){ return "material3D "+(slot+1); }

	boolean overridesAnything(){
		return color!=null||emissive!=null||alpha!=null||metallic!=null||roughness!=null||unlit!=null||doubleSided!=null||cutout!=null||flat!=null
			||texture!=null||rightTexture!=null||textureSmooth!=null||textureRepeat!=null||specular!=null||normalTexture!=null||occlusionTexture!=null||emissiveTexture!=null||roughnessTexture!=null
			||shaders!=null&&shaders.chosen();
	}

	/** The material drawn: the base with this model's changes */
	Render3DScene.Material apply(Render3DScene.Material base){
		if(!overridesAnything())return base;
		Render3DScene.Material m=base.copy();
		if(color!=null){ m.baseColor[0]=ONode3D.lin(color>>16); m.baseColor[1]=ONode3D.lin(color>>8); m.baseColor[2]=ONode3D.lin(color); }
		// (see-through below 1: blended - the colour's alpha alone drew it opaque, a material at 0 dark and outlined, Hozuki
		// Night's put-away sword, 2026-12-05)
		if(alpha!=null){ m.baseColor[3]=alpha; if(alpha<1)m.blend=true; }
		if(metallic!=null)m.metallic=metallic;
		if(roughness!=null)m.roughness=roughness;
		if(emissive!=null)m.emissive=new float[]{ONode3D.lin(emissive>>16),ONode3D.lin(emissive>>8),ONode3D.lin(emissive)};
		if(unlit!=null)m.unlit=unlit;
		if(doubleSided!=null)m.doubleSided=doubleSided;
		if(cutout!=null)m.cutout=cutout;
		if(flat!=null)m.flat=flat;
		boolean smooth=textureSmooth!=null?textureSmooth:base.baseTexture==null||base.baseTexture.smooth;
		boolean repeat=textureRepeat!=null?textureRepeat:base.baseTexture==null||base.baseTexture.repeat;
		if(texture!=null)m.baseTexture=Scene3DTextures.texture(node().stack(),texture,smooth,repeat);
		else m.baseTexture=Scene3DTextures.withFlags(base.baseTexture,smooth,repeat);
		// (its own picture for the left eye and no right one of its own: both eyes see it, not the base's right eye with it)
		if(rightTexture!=null)m.rightTexture=rightTexture.equals("none")?null:Scene3DTextures.texture(node().stack(),rightTexture,smooth,repeat);
		else if(texture!=null)m.rightTexture=null;
		if(normalTexture!=null)m.normalTexture=Scene3DTextures.texture(node().stack(),normalTexture,smooth,repeat,NoiseTexture.NORMAL);
		if(roughnessTexture!=null)m.metallicRoughnessTexture=Scene3DTextures.texture(node().stack(),roughnessTexture,smooth,repeat,NoiseTexture.ROUGHNESS);
		if(occlusionTexture!=null)m.occlusionTexture=Scene3DTextures.texture(node().stack(),occlusionTexture,smooth,repeat,NoiseTexture.OCCLUSION);
		if(emissiveTexture!=null){
			m.emissiveTexture=Scene3DTextures.texture(node().stack(),emissiveTexture,smooth,repeat);
			if(m.emissiveTexture!=null&&m.emissive[0]==0&&m.emissive[1]==0&&m.emissive[2]==0)m.emissive=new float[]{1,1,1};
		}
		if(specular!=null){ m.specular=specular; m.shininess=shininess!=null?shininess:32; }
		if(shaders!=null&&shaders.chosen())shaders.applyTo(m,node().stack());
		return m;
	}

	private Render3DScene.Material effective(){ return apply(node().baseMaterial(slot)); }
	private static String srgb(float[] linear){
		return Shading3D.toSrgbByte(linear[0])+","+Shading3D.toSrgbByte(linear[1])+","+Shading3D.toSrgbByte(linear[2]);
	}

	String property(String p){
		named();
		Render3DScene.Material m=effective();
		switch(p){
			case "number": case "id": return Integer.toString(slot+1);
			case "color": case "colour": return srgb(m.baseColor);
			case "alpha": return ONode3D.num(m.baseColor.length>3?m.baseColor[3]:1);
			case "metallic": return ONode3D.num(m.metallic);
			case "roughness": return ONode3D.num(m.roughness);
			case "emissive": return srgb(m.emissive);
			case "unlit": return Boolean.toString(m.unlit);
			case "doublesided": return Boolean.toString(m.doubleSided);
			case "cutout": return Boolean.toString(m.cutout);
			case "flat": return Boolean.toString(m.flat);
			case "textured": return Boolean.toString(m.baseTexture!=null);
			case "texture": return texture==null?"":texture;
			case "righttexture": return rightTexture==null?"":rightTexture;
			case "normaltexture": return normalTexture==null?"":normalTexture;
			case "occlusiontexture": return occlusionTexture==null?"":occlusionTexture;
			case "emissivetexture": return emissiveTexture==null?"":emissiveTexture;
			case "roughnesstexture": return roughnessTexture==null?"":roughnessTexture;
			case "preset": return "";
			case "texturefile":{ // the picture the model's MTL named for this slot (an OBJ: its MTL's map_Kd)
				GltfReader.Model gm=node().model();
				return gm!=null&&slot<gm.textureNames.size()?gm.textureNames.get(slot):"";
			}
			case "texturesmooth": return Boolean.toString(m.baseTexture==null?textureSmooth==null||textureSmooth:m.baseTexture.smooth);
			case "texturerepeat": return Boolean.toString(m.baseTexture==null?textureRepeat==null||textureRepeat:m.baseTexture.repeat);
			case "specular": return ONode3D.specularText(m.specular,m.shininess);
			case "shader": case "shaderparams": case "shadercolor": return shaders==null?"":shaders.property(p,node().stack());
		}
		return null;
	}

	boolean setProperty(String p,String value) throws xTalkException {
		String v=value.trim();
		boolean clear=v.isEmpty();
		switch(p){
			case "color": case "colour": color=clear?null:ONode3D.colour(p,v)&0xffffff; break;
			case "alpha": alpha=clear?null:Math.max(0,Math.min(1,ONode3D.number(p,v))); break;
			case "metallic": metallic=clear?null:Math.max(0,Math.min(1,ONode3D.number(p,v))); break;
			case "roughness": roughness=clear?null:Math.max(0,Math.min(1,ONode3D.number(p,v))); break;
			case "emissive": emissive=clear?null:ONode3D.colour(p,v)&0xffffff; break;
			case "unlit": unlit=clear?null:ONode3D.bool(p,v); break;
			case "doublesided": doubleSided=clear?null:ONode3D.bool(p,v); break;
			case "cutout": cutout=clear?null:ONode3D.bool(p,v); break;
			case "flat": flat=clear?null:ONode3D.bool(p,v); break;
			case "texture": texture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "righttexture": rightTexture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "normaltexture": normalTexture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "occlusiontexture": occlusionTexture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "emissivetexture": emissiveTexture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "roughnesstexture": roughnessTexture=clear?null:Scene3DTextures.canonical(node().stack(),value); break;
			case "texturesmooth": textureSmooth=clear?null:ONode3D.bool(p,v); break;
			case "texturerepeat": textureRepeat=clear?null:ONode3D.bool(p,v); break;
			case "specular":{
				if(clear){ specular=null; shininess=null; break; }
				float[] sp=ONode3D.specularValue(p,v,shininess!=null?shininess:32);
				specular=sp[0]; shininess=sp[1]; break;
			}
			case "preset":{ // a material preset's values (3D-MODELER-SPEC-ja.md §7): written here, nothing of the name kept
				MaterialPresets3D.Look l=MaterialPresets3D.look(v);
				if(l==null)throw new xTalkException("No such material preset: {0}. Use one of: {1}",v,String.join(", ",MaterialPresets3D.ids()));
				color=l.tint(); metallic=l.metallic; roughness=l.roughness; alpha=l.alpha; emissive=l.emissive;
				String t=l.textureValue();
				texture=t.isEmpty()?"none":t; normalTexture=l.bumps&&!t.isEmpty()?t:"none"; occlusionTexture=null;
				unlit=null; specular=null; shininess=null;
				break;
			}
			case "shader": case "shaderparams": case "shadercolor": case "shadercolour":
				if(shaders==null)shaders=new Scene3DShaders();
				shaders.setProperty(p,value,node().stack());
				if(!shaders.chosen())shaders=null;
				else if(shaders.moving(node().stack()))Scene3DPart.playing(node());
				break;
			case "name": case "number": case "id": case "textured": case "texturefile": throw new xTalkException("The {0} of a material3D cannot be set",p);
			default: return false;
		}
		node().changed();
		return true;
	}

	void writeXML(XmlOut w) throws XmlException {
		if(!overridesAnything())return;
		w.writeEmptyElement("material3d");
		w.writeAttribute("slot",Integer.toString(slot+1));
		if(color!=null)w.writeAttribute("color",String.format("#FF%06X",color&0xffffff));
		if(alpha!=null)w.writeAttribute("alpha",ONode3D.num(alpha));
		if(metallic!=null)w.writeAttribute("metallic",ONode3D.num(metallic));
		if(roughness!=null)w.writeAttribute("roughness",ONode3D.num(roughness));
		if(emissive!=null)w.writeAttribute("emissive",String.format("#FF%06X",emissive&0xffffff));
		if(unlit!=null)w.writeAttribute("unlit",unlit.toString());
		if(doubleSided!=null)w.writeAttribute("doubleSided",doubleSided.toString());
		if(cutout!=null)w.writeAttribute("cutout",cutout.toString());
		if(flat!=null)w.writeAttribute("flat",flat.toString());
		if(texture!=null)w.writeAttribute("texture",texture);
		if(rightTexture!=null)w.writeAttribute("rightTexture",rightTexture);
		if(normalTexture!=null)w.writeAttribute("normalTexture",normalTexture);
		if(occlusionTexture!=null)w.writeAttribute("occlusionTexture",occlusionTexture);
		if(emissiveTexture!=null)w.writeAttribute("emissiveTexture",emissiveTexture);
		if(roughnessTexture!=null)w.writeAttribute("roughnessTexture",roughnessTexture);
		if(textureSmooth!=null)w.writeAttribute("textureSmooth",textureSmooth.toString());
		if(textureRepeat!=null)w.writeAttribute("textureRepeat",textureRepeat.toString());
		if(specular!=null)w.writeAttribute("specular",ONode3D.num(specular)+","+ONode3D.num(shininess!=null?shininess:32));
		if(shaders!=null)shaders.write(w);
	}

	static void readXML(XmlIn r,ONode3D node){
		int slot;
		try{ slot=Integer.parseInt(r.getAttributeValue(null,"slot"))-1; }catch(Exception e){ return; }
		if(slot<0||slot>4096)return;
		OMaterial3D m=node.materialObject(slot,true);
		String v;
		if((v=r.getAttributeValue(null,"color"))!=null){ java.awt.Color c=OShape.color(v); if(c!=null)m.color=c.getRGB()&0xffffff; }
		if((v=r.getAttributeValue(null,"emissive"))!=null){ java.awt.Color c=OShape.color(v); if(c!=null)m.emissive=c.getRGB()&0xffffff; }
		m.alpha=fl(r,"alpha"); m.metallic=fl(r,"metallic"); m.roughness=fl(r,"roughness");
		m.unlit=bo(r,"unlit"); m.doubleSided=bo(r,"doubleSided"); m.cutout=bo(r,"cutout"); m.flat=bo(r,"flat");
		String tx=r.getAttributeValue(null,"texture");
		if(tx!=null&&(tx.equals("none")||tx.startsWith("checker ")||tx.startsWith("noise ")||tx.startsWith(Scene3DAssets.FOLDER)&&!tx.contains("..")))m.texture=tx;
		m.rightTexture=map(r,"rightTexture");
		m.textureSmooth=bo(r,"textureSmooth"); m.textureRepeat=bo(r,"textureRepeat");
		m.normalTexture=map(r,"normalTexture"); m.occlusionTexture=map(r,"occlusionTexture"); m.emissiveTexture=map(r,"emissiveTexture"); m.roughnessTexture=map(r,"roughnessTexture");
		float[] sp=ONode3D.numbers(r.getAttributeValue(null,"specular"));
		if(sp!=null&&sp.length==2){ m.specular=Math.max(-1,Math.min(1,sp[0])); m.shininess=Math.max(1,Math.min(1000,sp[1])); }
		Scene3DShaders sh=Scene3DShaders.read(r);
		m.shaders=sh.chosen()?sh:null; // (a name the stack has no shader of: kept, drawn as standard)
	}
	private static String map(XmlIn r,String k){
		String t=r.getAttributeValue(null,k);
		return t!=null&&(t.equals("none")||t.startsWith("checker ")||t.startsWith("noise ")||t.startsWith(Scene3DAssets.FOLDER)&&!t.contains(".."))?t:null;
	}
	private static Float fl(XmlIn r,String k){ try{ String v=r.getAttributeValue(null,k); if(v==null)return null; float f=Float.parseFloat(v); return Float.isFinite(f)?f:null; }catch(Exception e){ return null; } }
	private static Boolean bo(XmlIn r,String k){ String v=r.getAttributeValue(null,k); return v==null?null:Boolean.valueOf(v); }
}
