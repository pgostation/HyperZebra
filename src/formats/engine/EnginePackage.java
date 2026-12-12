import java.io.File;
import java.io.IOException;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A package of assets opened for import (ENGINE-ASSETS-SPEC-ja.md §3): a Unity .unitypackage, a Unity project folder, a Godot
 * project folder, or an asset pack (a ZIP or a plain folder from an asset site). An archive is unpacked into a folder of its
 * own under the run's temporary folder (removed on {@link #close}); a folder is read where it is. Nothing in it is run.
 * <p>
 * Its {@link #entries} are the files an author may take in (models, textures, sounds, Godot scenes) and those shown but not
 * taken (scripts, shaders, formats of later versions), each with the licence its nearest licence document says.
 */
final class EnginePackage implements java.io.Closeable {
	enum Kind { UNITY_PACKAGE, UNITY_PROJECT, GODOT_PROJECT, ASSET_PACK }

	static final long MAX_TOTAL=1L<<30;
	static final int MAX_FILES=100_000;
	static final int MAX_LICENSE_TEXT=256*1024;

	/** A file of the package */
	static final class Entry {
		/** Its path in the package (forward slashes) */
		final String path;
		/** model, texture, sound, scene, script, shader, other */
		final String type;
		/** Why it cannot be taken in ("" when it can) */
		final String notTaken;
		final long size;
		/** The licence its nearest licence document says (the package's when none is nearer) */
		AssetLicenses.Guess license=AssetLicenses.NONE;
		/** That document's path ("" none) and the author it names */
		String licenseFile="",author="";
		Entry(String path,String type,String notTaken,long size){ this.path=path; this.type=type; this.notTaken=notTaken; this.size=size; }
		boolean takenIn(){ return notTaken.isEmpty(); }
		String name(){ int s=path.lastIndexOf('/'); return s<0?path:path.substring(s+1); }
		@Override public String toString(){ return path; }
	}

	final Kind kind;
	/** The package's name (its file's or folder's) */
	final String name;
	/** The folder its files are in */
	final File root;
	final List<Entry> entries=new ArrayList<>();
	/** Licence documents found: path → text */
	final Map<String,String> licenseTexts=new LinkedHashMap<>();
	/** A Unity package's or project's assets: GUID → path */
	final Map<String,String> guids=new LinkedHashMap<>();
	/** What the package's whole says (its top licence document, or where it came from) */
	AssetLicenses.Guess license=AssetLicenses.NONE;

	/** The temporary folder an archive was unpacked into (root is in it), or null for a folder read where it is */
	private final File unpacked;

	private EnginePackage(Kind kind,String name,File root,File unpacked){ this.kind=kind; this.name=name; this.root=root; this.unpacked=unpacked; }

	/** Whether a file or folder dropped or chosen is a package this reads */
	static boolean isPackage(File f){
		if(f==null)return false;
		String n=f.getName().toLowerCase(Locale.ROOT);
		if(f.isFile())return n.endsWith(".unitypackage")||n.endsWith(".zip");
		return f.isDirectory();
	}
	/** Whether a folder is a Godot or Unity project (dropped on the card window, it opens the import window) */
	static boolean isProjectFolder(File f){
		return f!=null&&f.isDirectory()&&(new File(f,"project.godot").isFile()||new File(f,"Assets").isDirectory()&&new File(f,"ProjectSettings").isDirectory());
	}

	static EnginePackage open(File f) throws IOException {
		String lower=f.getName().toLowerCase(Locale.ROOT);
		EnginePackage p;
		if(f.isFile()&&lower.endsWith(".unitypackage")){
			File dir=TempFiles.createDirectory("unitypackage");
			p=new EnginePackage(Kind.UNITY_PACKAGE,stem(f.getName()),dir,dir);
			try(java.io.InputStream in=new java.io.FileInputStream(f)){ p.unpackUnity(TarReader.read(in)); }
			catch(IOException|RuntimeException e){ p.close(); throw e; }
			// a package Unity's own Asset Store window downloaded is kept under "Asset Store-5.x"
			if(f.getAbsolutePath().contains("Asset Store-5.x")||f.getAbsolutePath().contains("Asset Store"+File.separator))
				p.license=new AssetLicenses.Guess("Unity-Asset-Store-EULA",AssetLicenses.NOT_TAKEN,"Unity Asset Store");
		}else if(f.isFile()&&lower.endsWith(".zip")){
			File dir=TempFiles.createDirectory("assetpack");
			try{ unzip(f,dir); }catch(IOException|RuntimeException e){ TempFiles.deleteTree(dir.toPath()); throw e; }
			File top=single(dir);
			Kind k=new File(top,"project.godot").isFile()?Kind.GODOT_PROJECT:new File(top,"Assets").isDirectory()&&new File(top,"ProjectSettings").isDirectory()?Kind.UNITY_PROJECT:Kind.ASSET_PACK;
			p=new EnginePackage(k,stem(f.getName()),top,dir);
		}else if(f.isDirectory()){
			Kind k=new File(f,"project.godot").isFile()?Kind.GODOT_PROJECT:new File(f,"Assets").isDirectory()&&new File(f,"ProjectSettings").isDirectory()?Kind.UNITY_PROJECT:Kind.ASSET_PACK;
			p=new EnginePackage(k,f.getName(),f,null);
		}else throw new IOException("Not a package of assets: "+f.getName());
		p.scan();
		return p;
	}

	/** The folder an archive's files are in: its one top folder when it has only that (and no files beside it) */
	private static File single(File dir){
		File[] in=dir.listFiles(x->!x.getName().equals("__MACOSX")&&!x.getName().startsWith("."));
		return in!=null&&in.length==1&&in[0].isDirectory()?in[0]:dir;
	}
	private static String stem(String n){ int d=n.lastIndexOf('.'); return d>0?n.substring(0,d):n; }

	/** A file of the package by its path, or null when it is not there or would be outside it */
	File file(String path){
		if(path==null)return null;
		String c=TarReader.clean(path);
		if(c==null)return null;
		File f=new File(root,c.replace('/',File.separatorChar));
		try{
			String base=root.getCanonicalPath()+File.separator;
			if(!f.getCanonicalPath().startsWith(base))return null;
		}catch(IOException e){ return null; }
		return f.isFile()?f:null;
	}
	byte[] bytes(String path) throws IOException {
		File f=file(path);
		if(f==null)throw new IOException("Not in the package: "+path);
		return java.nio.file.Files.readAllBytes(f.toPath());
	}
	Entry entry(String path){ for(Entry e:entries)if(e.path.equals(path))return e; return null; }
	/** A text file of the package (UTF-8, else Shift_JIS, else Latin-1), or null when it is not there */
	String text(String path){
		File f=file(path);
		if(f==null||f.length()>(64L<<20))return null;
		try{ return text(java.nio.file.Files.readAllBytes(f.toPath())); }catch(IOException e){ return null; }
	}

	@Override public void close(){
		if(unpacked!=null)TempFiles.deleteTree(unpacked.toPath());
	}

	// ================================================================== reading the package

	private void unpackUnity(Map<String,byte[]> tar) throws IOException {
		// <guid>/pathname: the asset's path; <guid>/asset: its bytes; <guid>/asset.meta: Unity's import settings
		Map<String,String> pathOf=new LinkedHashMap<>();
		for(Map.Entry<String,byte[]> e:tar.entrySet()){
			String n=e.getKey();
			if(!n.endsWith("/pathname"))continue;
			String guid=n.substring(0,n.length()-"/pathname".length());
			String path=new String(e.getValue(),StandardCharsets.UTF_8).split("\n",2)[0].trim();
			String c=TarReader.clean(path);
			if(c==null||c.isEmpty())throw new IOException("The package has a file outside it: "+path);
			pathOf.put(guid,c);
		}
		long total=0;
		for(Map.Entry<String,String> e:pathOf.entrySet()){
			String guid=e.getKey(),path=e.getValue();
			guids.put(guid.contains("/")?guid.substring(guid.lastIndexOf('/')+1):guid,path);
			byte[] asset=tar.get(guid+"/asset"),meta=tar.get(guid+"/asset.meta");
			File target=new File(root,path.replace('/',File.separatorChar));
			if(asset!=null){
				total+=asset.length;
				if(total>MAX_TOTAL)throw new IOException("The package is too large");
				target.getParentFile().mkdirs();
				java.nio.file.Files.write(target.toPath(),asset);
			}else target.mkdirs(); // a folder
			if(meta!=null){
				File m=new File(target.getPath()+".meta");
				m.getParentFile().mkdirs();
				java.nio.file.Files.write(m.toPath(),meta);
			}
		}
	}

	private static void unzip(File zip,File dir) throws IOException {
		long total=0; int count=0;
		try(java.util.zip.ZipFile z=new java.util.zip.ZipFile(zip,java.nio.charset.Charset.forName("UTF-8"))){
			java.util.Enumeration<? extends java.util.zip.ZipEntry> all=z.entries();
			while(all.hasMoreElements()){
				java.util.zip.ZipEntry e=all.nextElement();
				String c=TarReader.clean(e.getName());
				if(c==null)throw new IOException("The archive has a file outside it: "+e.getName());
				if(c.startsWith("__MACOSX/")||c.isEmpty())continue;
				File t=new File(dir,c.replace('/',File.separatorChar));
				if(e.isDirectory()){ t.mkdirs(); continue; }
				if(++count>MAX_FILES)throw new IOException("The archive has too many files");
				t.getParentFile().mkdirs();
				try(java.io.InputStream in=z.getInputStream(e);java.io.OutputStream out=new java.io.FileOutputStream(t)){
					byte[] buf=new byte[65536];
					for(int n;(n=in.read(buf))>0;){
						total+=n;
						if(total>MAX_TOTAL)throw new IOException("The archive is too large");
						out.write(buf,0,n);
					}
				}
			}
		}catch(IllegalArgumentException e){ throw new IOException("The archive's file names cannot be read: "+e.getMessage()); }
	}

	private void scan() throws IOException {
		List<String> paths=new ArrayList<>();
		walk(root,"",paths,0);
		// licence documents first: each file takes the nearest one in its folder or above
		for(String p:paths)if(isLicenseDocument(p)){
			File f=file(p);
			if(f!=null&&f.length()<=MAX_LICENSE_TEXT)licenseTexts.put(p,text(java.nio.file.Files.readAllBytes(f.toPath())));
		}
		if(license==AssetLicenses.NONE)license=licenseFor("");
		if(kind!=Kind.UNITY_PACKAGE)for(String p:paths)if(p.endsWith(".meta")){ // (also a pack that kept Unity's .meta files)
			File f=file(p);
			if(f==null||f.length()>65536)continue;
			String g=guidOf(text(java.nio.file.Files.readAllBytes(f.toPath())));
			if(g!=null)guids.put(g,p.substring(0,p.length()-5));
		}
		for(String p:paths){
			if(p.endsWith(".meta")||p.endsWith(".import")||p.endsWith(".uid")||isLicenseDocument(p))continue;
			File f=file(p);
			Entry e=classify(p,f==null?0:f.length());
			if(e==null)continue;
			String doc=nearestDocument(p);
			AssetLicenses.Guess g=doc==null?AssetLicenses.NONE:AssetLicenses.guess(licenseTexts.get(doc));
			// the package's own word wins when it keeps its assets out (E10); a file with no document of its own takes the package's
			if(license.klass.equals(AssetLicenses.NOT_TAKEN)||!g.known())g=license;
			e.license=g;
			e.licenseFile=doc==null?"":doc;
			e.author=doc==null?"":AssetLicenses.author(licenseTexts.get(doc));
			if(p.toLowerCase(Locale.ROOT).endsWith(".vrm")&&f!=null&&f.length()<=GltfReader.MAX_FILE){
				// a VRM says its own terms: they count over a document's, and keep it out whenever either does (E10)
				byte[] b=java.nio.file.Files.readAllBytes(f.toPath());
				AssetLicenses.Guess v=AssetLicenses.vrm(b);
				if(v!=null&&(v.klass.equals(AssetLicenses.NOT_TAKEN)||!e.license.klass.equals(AssetLicenses.NOT_TAKEN))){ e.license=v; e.licenseFile=""; }
				String a=AssetLicenses.vrmAuthor(b);
				if(!a.isEmpty())e.author=a;
			}
			entries.add(e);
		}
	}

	/** The licence the documents at the top of the package say */
	private AssetLicenses.Guess licenseFor(String folder){
		AssetLicenses.Guess best=AssetLicenses.NONE;
		for(Map.Entry<String,String> e:licenseTexts.entrySet()){
			String p=e.getKey();
			String dir=p.contains("/")?p.substring(0,p.lastIndexOf('/')+1):"";
			if(!dir.equals(folder))continue;
			AssetLicenses.Guess g=AssetLicenses.guess(e.getValue());
			if(g.klass.equals(AssetLicenses.NOT_TAKEN))return g; // (a "no redistribution" anywhere in them wins)
			if(!best.known())best=g;
		}
		return best;
	}
	/** The licence document nearest the file: in its folder, else the folder above, … ; null none */
	private String nearestDocument(String path){
		String dir=path.contains("/")?path.substring(0,path.lastIndexOf('/')+1):"";
		while(true){
			String found=null;
			for(String p:licenseTexts.keySet()){
				String d=p.contains("/")?p.substring(0,p.lastIndexOf('/')+1):"";
				if(!d.equals(dir))continue;
				if(found==null||AssetLicenses.guess(licenseTexts.get(p)).known()&&!AssetLicenses.guess(licenseTexts.get(found)).known())found=p;
			}
			if(found!=null)return found;
			if(dir.isEmpty())return null;
			String up=dir.substring(0,dir.length()-1);
			dir=up.contains("/")?up.substring(0,up.lastIndexOf('/')+1):"";
		}
	}

	private void walk(File dir,String prefix,List<String> out,int depth) throws IOException {
		if(depth>32)return;
		File[] in=dir.listFiles();
		if(in==null)return;
		java.util.Arrays.sort(in,(a,b)->a.getName().compareTo(b.getName()));
		for(File f:in){
			String n=f.getName();
			if(n.startsWith(".")||n.equals("__MACOSX"))continue; // .godot, .import, .git, .DS_Store
			String p=prefix+n;
			if(f.isDirectory()){
				if(prefix.isEmpty()&&kind==Kind.UNITY_PROJECT&&!n.equals("Assets"))continue; // Library, Temp, Packages, ProjectSettings…
				walk(f,p+"/",out,depth+1);
			}else{
				out.add(p);
				if(out.size()>MAX_FILES)throw new IOException("The package has too many files");
			}
		}
	}

	static boolean isLicenseDocument(String path){
		String n=path.substring(path.lastIndexOf('/')+1).toLowerCase(Locale.ROOT);
		String stem=n.contains(".")?n.substring(0,n.lastIndexOf('.')):n;
		String ext=n.contains(".")?n.substring(n.lastIndexOf('.')+1):"";
		if(!ext.isEmpty()&&!ext.equals("txt")&&!ext.equals("md")&&!ext.equals("html")&&!ext.equals("htm"))return false;
		stem=stem.replace('_',' ').replace('-',' ').trim();
		return stem.startsWith("license")||stem.startsWith("licence")||stem.startsWith("copying")||stem.startsWith("credits")||stem.startsWith("credit")
			||stem.startsWith("readme")||stem.startsWith("read me")||stem.startsWith("terms")||stem.startsWith("attribution")
			||stem.contains("利用規約")||stem.contains("規約")||stem.contains("ライセンス")||stem.contains("お読みください")||stem.contains("readme");
	}

	/** What kind of file it is and whether it can be taken in now (null: not shown at all) */
	private Entry classify(String path,long size){
		String n=path.toLowerCase(Locale.ROOT);
		String ext=n.contains(".")?n.substring(n.lastIndexOf('.')+1):"";
		switch(ext){
			case "glb": case "gltf": case "vrm": case "obj": case "fbx": case "vox": case "stl": case "ply": return new Entry(path,"model","",size);
			case "blend": case "dae": case "3ds": case "max": case "ma": case "mb": case "usd": case "usdz": case "usda": case "usdc":
				return new Entry(path,"model","Export it from Blender as glTF",size);
			case "png": case "jpg": case "jpeg": case "bmp": case "tga": case "webp": case "psd": return new Entry(path,"texture","",size);
			case "ase": case "aseprite": return new Entry(path,"sprite","",size);
			case "tmx": case "ldtk": return new Entry(path,"tilemap","",size);
			case "tsx": case "ldtkl": return new Entry(path,"other","Taken in with the maps that use it",size);
			case "ttf": case "otf": case "woff": return new Entry(path,"font","",size);
			case "woff2": return new Entry(path,"font","WOFF2 fonts cannot be read: use the TTF or WOFF version",size);
			case "tres": return new Entry(path,"resource","",size);
			case "exr": case "hdr": case "dds": case "ktx": case "ktx2": case "tif": case "tiff":
				return new Entry(path,"texture","This picture format comes in a later version",size);
			case "wav": case "mp3": case "aif": case "aiff": case "ogg": case "oga": return new Entry(path,"sound","",size);
			case "flac": case "opus": return new Entry(path,"sound","This sound format comes in a later version",size);
			case "tscn": return new Entry(path,"scene","",size);
			case "prefab": return new Entry(path,"prefab","",size);
			case "unity": return new Entry(path,"scene","",size);
			case "anim": case "controller": return new Entry(path,"other","Taken in with the models whose Animator uses it",size);
			case "mat": return new Entry(path,"other","Taken in with the prefabs that use it",size);
			case "cs": case "gd": case "gdc": case "js": case "dll": case "so": case "dylib": case "gdextension": case "gdnlib": case "py": case "lua":
				return new Entry(path,"script","Scripts are not taken in: write the behaviour in HyperZebraTalk",size);
			case "shader": case "gdshader": case "shadergraph": case "hlsl": case "cginc": case "glsl": case "shadersubgraph":
				return new Entry(path,"shader","Shaders are not taken in",size);
			case "asset": case "fnt":
				return new Entry(path,"other","This comes in a later version",size);
			default: return null;
		}
	}

	/** The guid line of a Unity .meta */
	static String guidOf(String meta){
		for(String l:meta.split("\n")){
			String t=l.trim();
			if(t.startsWith("guid:"))return t.substring(5).trim();
		}
		return null;
	}

	/** A text file's text: UTF-8, else Shift_JIS (Japanese asset sites' read-me files), else Latin-1 */
	static String text(byte[] b){
		for(java.nio.charset.Charset cs:new java.nio.charset.Charset[]{StandardCharsets.UTF_8,java.nio.charset.Charset.forName("windows-31j")}){
			try{
				String s=cs.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT)
					.decode(java.nio.ByteBuffer.wrap(b)).toString();
				return s.startsWith("﻿")?s.substring(1):s;
			}catch(CharacterCodingException e){ /* the next */ }
		}
		return new String(b,StandardCharsets.ISO_8859_1);
	}
}
