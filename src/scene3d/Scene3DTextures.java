import java.util.Map;

/**
 * A material's texture as scripts set it (3D-BASIC-SPEC-ja.md §6.3, 0.3): the `texture` property of a model or a material3D.
 * What it holds, and how it is saved:
 * <ul>
 * <li>{@code checker size,cells,r1,g1,b1,r2,g2,b2}: a made texture, saved as these numbers only (squares of the two colours,
 * the first at the top left)</li>
 * <li>{@code assets/3d/<sha256>.png} (or .jpg): a picture kept in the stack, once however many materials use it. Set from image
 * file data (PNG, JPEG, BMP, TGA: {@code url ("binfile:brick.png")}, imageCreate, textureFromImageData3D) or from a file's
 * path; BMP and TGA are kept as PNG</li>
 * <li>{@code noise <preset> name value, … [seed n]}: a made texture (NoiseTexture, 3D-MODELER-SPEC-ja.md §7), saved as
 * this text only; in a normal or occlusion texture the same text gives the normal or occlusion map of the picture's height</li>
 * <li>{@code none}: no texture (on a material3D: none, though the model's file gives one); empty takes a material3D's change
 * back</li>
 * </ul>
 * The pictures are decoded once per stack and kept with their smooth / repeat flags.
 */
final class Scene3DTextures {
	private Scene3DTextures(){}

	static final int MAX_CHECKER=2048;

	/** The texture value a script's value stands for (see the class), checked; files and data are kept in the stack */
	static String canonical(OStack st,String value) throws xTalkException {
		String v=value.trim();
		if(v.isEmpty())return "";
		if(v.equalsIgnoreCase("none"))return "none";
		if(v.equalsIgnoreCase("preset"))return "preset"; // a preset's own (a terrain's colours): Scene3DPresets
		if(v.regionMatches(true,0,"checker",0,7)&&(v.length()==7||Character.isWhitespace(v.charAt(7)))){
			checker(v.substring(7)); // (checked)
			StringBuilder b=new StringBuilder("checker ");
			for(char c:v.substring(7).toCharArray())if(!Character.isWhitespace(c))b.append(c);
			return b.toString();
		}
		if(v.regionMatches(true,0,"noise",0,5)&&(v.length()==5||Character.isWhitespace(v.charAt(5)))){
			java.util.List<String> problems=new java.util.ArrayList<>();
			Recipe3D r=NoiseTexture.recipe(v.substring(5),problems);
			if(r==null)throw new xTalkException("No such made texture: {0}. Use one of: {1}",v.substring(5).trim(),String.join(", ",NoiseTexture.presets()));
			return "noise "+r.canonical();
		}
		if(v.startsWith(Scene3DAssets.FOLDER)&&!v.contains("..")&&(v.endsWith(".png")||v.endsWith(".jpg"))){
			if(picture(st,v)==null)throw new xTalkException("No such texture in the stack: {0}",v);
			return v;
		}
		byte[] data=TalkBinary.bytes(value);
		byte[] image=looksLikeImage(data)?ObjReader.imageForGltf(data):null;
		if(image==null){
			// a file's path
			if(v.length()>1024||v.indexOf('\n')>=0)throw new xTalkException("A texture is image data, a file, checker … or none");
			// a picture inside the stack ("pictures/x.png"): read as the stack's other pictures are (HzImages), so its folder,
			// a packed .hzb and the player in the browser find the same file
			byte[] own=new java.io.File(v).isAbsolute()||v.contains("..")?null:HzImages.bytes(st,v);
			if(own!=null){
				image=ObjReader.imageForGltf(own);
				if(image==null)throw new xTalkException("Cannot read the texture: {0}",v);
			}else{
				java.io.File f=Scene3DAssets.scriptFile(st,v);
				if(!f.isFile())throw new xTalkException("A texture is image data, a file, checker … or none");
				if(!UiHost.get().allowScriptFile(f,"READ"))throw new xTalkException("File access was denied: {0}",f.getPath());
				try{ data=Platform.get().readAllBytes(f); }catch(java.io.IOException e){ throw new xTalkException("Cannot read the texture: {0}",f.getPath()); }
				image=ObjReader.imageForGltf(data);
				if(image==null)throw new xTalkException("Cannot read the texture: {0}",f.getPath());
			}
		}
		return keep(st,image);
	}

	/**
	 * A picture file of a project the author chose to take in (a Godot scene's material or particle, an engine package's) as a
	 * texture kept in the stack, as {@link #canonical} keeps a script's file. Read here, not as a script's file: the author
	 * chose the project, so there is no Sandbox question (a headless import was refused, the app asked about each picture).
	 */
	static String importedFile(OStack st,java.io.File f) throws xTalkException {
		byte[] data;
		try{ data=Platform.get().readAllBytes(f); }catch(java.io.IOException e){ throw new xTalkException("Cannot read the texture: {0}",f.getPath()); }
		byte[] image=ObjReader.imageForGltf(data);
		if(image==null)throw new xTalkException("Cannot read the texture: {0}",f.getPath());
		return keep(st,image);
	}

	/** A picture's data (PNG or JPEG) kept in the stack once: its assets/3d/… name */
	private static String keep(OStack st,byte[] image) throws xTalkException {
		HzImage decoded=PlayerUiHost.decodeImageData(image);
		if(decoded==null)throw new xTalkException("A texture is image data, a file, checker … or none");
		if(decoded.width>GltfReader.MAX_TEXTURE||decoded.height>GltfReader.MAX_TEXTURE)throw new xTalkException("A texture can be at most {0} pixels across",Integer.toString(GltfReader.MAX_TEXTURE));
		if(st==null||st.file==null)throw new xTalkException("The stack has no folder to keep the texture in");
		try{ return Scene3DAssets.store(st,image,PngDecoder.isPng(image)?".png":".jpg"); }
		catch(java.io.IOException e){ throw new xTalkException("Cannot keep the texture: {0}",String.valueOf(e.getMessage())); }
	}

	private static boolean looksLikeImage(byte[] b){
		if(b.length<8)return false;
		if(PngDecoder.isPng(b))return true;
		if((b[0]&255)==0xFF&&(b[1]&255)==0xD8)return true;
		if(b[0]=='B'&&b[1]=='M')return true;
		if(WebpDecoder.looksLikeWebp(b)||PsdReader.looksLikePsd(b))return true;
		// TGA: an uncompressed or RLE true-colour picture (no signature: its header's type and depth)
		return b.length>18&&(b[2]==2||b[2]==10)&&((b[16]&255)==24||(b[16]&255)==32);
	}

	/** The texture of a value from {@link #canonical} with its flags, or null (none, or a picture that cannot be read) */
	static Render3DScene.Texture texture(OStack st,String value,boolean smooth,boolean repeat){ return texture(st,value,smooth,repeat,NoiseTexture.COLOUR); }
	/** The same for a map of a kind (NoiseTexture.COLOUR, NORMAL, OCCLUSION): a made texture gives that map of itself */
	static Render3DScene.Texture texture(OStack st,String value,boolean smooth,boolean repeat,int map){
		if(value==null||value.isEmpty()||value.equals("none"))return null;
		if(!value.startsWith("noise "))map=NoiseTexture.COLOUR;
		String key=value+"|"+smooth+"|"+repeat+"|"+map;
		synchronized(CACHE){
			// (no stack: made textures only, kept apart - a weak reference to nothing fails in the browser player's runtime)
			Map<String,Render3DScene.Texture> forStack=st==null?NO_STACK:CACHE.computeIfAbsent(st,k->new java.util.HashMap<>());
			if(forStack.containsKey(key))return forStack.get(key);
			Render3DScene.Texture t=null;
			if(value.startsWith("checker ")){
				try{ t=checker(value.substring(8)); }catch(xTalkException e){ t=null; }
			}else if(value.startsWith("noise ")){
				Recipe3D r=NoiseTexture.recipe(value.substring(6),null);
				if(r!=null){ int size=NoiseTexture.picture(r).size; t=new Render3DScene.Texture(size,size,NoiseTexture.pixels(r,map)); }
			}else{
				HzImage img=picture(st,value);
				if(img!=null)t=new Render3DScene.Texture(img.width,img.height,img.argb);
			}
			if(t!=null){ t.smooth=smooth; t.repeat=repeat; }
			forStack.put(key,t);
			return t;
		}
	}
	private static final Map<OStack,Map<String,Render3DScene.Texture>> CACHE=new java.util.WeakHashMap<>();
	/** The textures of material presets and thumbnails (no stack: generated from their text), the most recent kept */
	private static final Map<String,Render3DScene.Texture> NO_STACK=new java.util.LinkedHashMap<String,Render3DScene.Texture>(16,0.75f,true){
		@Override protected boolean removeEldestEntry(Map.Entry<String,Render3DScene.Texture> e){ return size()>64; }
	};

	/** A texture of the model's file with other flags (the file's own stays as it is) */
	static Render3DScene.Texture withFlags(Render3DScene.Texture t,boolean smooth,boolean repeat){
		if(t==null||t.smooth==smooth&&t.repeat==repeat)return t;
		synchronized(FLAGGED){
			Render3DScene.Texture[] known=FLAGGED.get(t);
			int i=(smooth?1:0)|(repeat?2:0);
			if(known==null){ known=new Render3DScene.Texture[4]; FLAGGED.put(t,known); }
			if(known[i]==null){ known[i]=new Render3DScene.Texture(t.width,t.height,t.argb); known[i].smooth=smooth; known[i].repeat=repeat; }
			return known[i];
		}
	}
	private static final Map<Render3DScene.Texture,Render3DScene.Texture[]> FLAGGED=new java.util.WeakHashMap<>();

	private static HzImage picture(OStack st,String asset){
		byte[] b=st==null?null:Scene3DAssets.bytes(st,asset);
		return b==null?null:PlayerUiHost.decodeImageData(b);
	}

	/** checker size,cells,r1,g1,b1,r2,g2,b2: squares of the two colours (sRGB 0-255), the first at the top left */
	static Render3DScene.Texture checker(String numbers) throws xTalkException {
		float[] v=ONode3D.numbers(numbers.trim());
		if(v==null||v.length!=8)throw new xTalkException("Use checker size,cells,r1,g1,b1,r2,g2,b2");
		int size=Math.round(v[0]),cells=Math.round(v[1]);
		if(size<2||size>MAX_CHECKER)throw new xTalkException("A checker texture is 2 to {0} pixels across",Integer.toString(MAX_CHECKER));
		if(cells<1||cells>size)throw new xTalkException("A checker texture has 1 to {0} squares across",Integer.toString(size));
		int a=0xff000000|clamp(v[2])<<16|clamp(v[3])<<8|clamp(v[4]),b=0xff000000|clamp(v[5])<<16|clamp(v[6])<<8|clamp(v[7]);
		int[] px=new int[size*size];
		for(int y=0;y<size;y++)for(int x=0;x<size;x++)px[y*size+x]=((x*cells/size+y*cells/size)&1)==0?a:b;
		return new Render3DScene.Texture(size,size,px);
	}
	private static int clamp(float f){ return Math.max(0,Math.min(255,Math.round(f))); }

	/**
	 * textureFromImageData3D(data, width, height): image data (PNG) for imageData's bytes, four a pixel (the first unused, then
	 * red, green, blue: opaque), the layout of MetaCard's imageData (and of a scene3D's imageData here)
	 */
	static String fromImageData(String data,String width,String height) throws xTalkException {
		int w,h;
		try{ w=Integer.parseInt(width.trim()); h=Integer.parseInt(height.trim()); }
		catch(NumberFormatException e){ throw new xTalkException("Use textureFromImageData3D(data, width, height)"); }
		if(w<1||h<1||w>GltfReader.MAX_TEXTURE||h>GltfReader.MAX_TEXTURE)throw new xTalkException("A texture can be at most {0} pixels across",Integer.toString(GltfReader.MAX_TEXTURE));
		byte[] b=TalkBinary.bytes(data);
		if(b.length<(long)w*h*4)throw new xTalkException("The imageData is shorter than {0} x {1} pixels",Integer.toString(w),Integer.toString(h));
		int[] px=new int[w*h];
		for(int i=0;i<px.length;i++)px[i]=0xff000000|(b[i*4+1]&255)<<16|(b[i*4+2]&255)<<8|(b[i*4+3]&255);
		return TalkBinary.string(HzPng.encode(new HzImage(w,h,px)));
	}
}
