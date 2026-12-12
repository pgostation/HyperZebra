import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * Godot 4's text files written (GODOT-INTEROP-SPEC-ja.md §4): .tscn scenes, .tres resources and project.godot, in the
 * format=3 form GodotText reads. The same input always gives the same bytes (G10): no time, no random ids. A uid
 * (uid://…) is made from a key with SHA-256 and written the way Godot writes its own (ResourceUID: base 34, the letters
 * a-y then the digits 0-8, the most significant first), so Godot keeps it.
 */
final class GodotTextWriter {
	private GodotTextWriter(){}

	// ------------------------------------------------------------------------------------------------ values

	/** A string as Godot writes it: \ and " escaped, line breaks as they are (String::c_escape_multiline) */
	static String str(String s){
		StringBuilder b=new StringBuilder(s.length()+2).append('"');
		for(int i=0;i<s.length();i++){
			char c=s.charAt(i);
			if(c=='\\'||c=='"')b.append('\\');
			b.append(c);
		}
		return b.append('"').toString();
	}

	/** A StringName (&"name") */
	static String name(String s){ return "&"+str(s); }

	/** A float as Godot writes one: 36.0, 0.5, -2.25 */
	static String real(double d){
		if(Double.isNaN(d))return "nan";
		if(Double.isInfinite(d))return d>0?"inf":"-inf";
		if(d==Math.rint(d)&&Math.abs(d)<1e15)return Long.toString((long)d)+".0";
		String t=Double.toString(d);
		if(t.contains("E")){
			t=new java.math.BigDecimal(d).stripTrailingZeros().toPlainString();
		}
		return t;
	}

	static String integer(long v){ return Long.toString(v); }

	static String bool(boolean b){ return b?"true":"false"; }

	static String vector2(double x,double y){ return "Vector2("+num(x)+", "+num(y)+")"; }

	static String vector2i(int x,int y){ return "Vector2i("+x+", "+y+")"; }

	/** A colour from 0-255 parts */
	static String color(int r,int g,int b,int a){
		return "Color("+num(r/255.0)+", "+num(g/255.0)+", "+num(b/255.0)+", "+num(a/255.0)+")";
	}

	/** A number inside a call: as short as Godot writes it (1, 0.5) */
	static String num(double d){
		if(d==Math.rint(d)&&Math.abs(d)<1e15)return Long.toString((long)d);
		String t=Double.toString(d);
		if(t.contains("E"))t=new java.math.BigDecimal(d).stripTrailingZeros().toPlainString();
		return t;
	}

	static String packedStrings(List<String> l){
		StringBuilder b=new StringBuilder("PackedStringArray(");
		for(int i=0;i<l.size();i++){ if(i>0)b.append(", "); b.append(str(l.get(i))); }
		return b.append(')').toString();
	}

	static String packedInts(List<Integer> l){
		StringBuilder b=new StringBuilder("PackedInt32Array(");
		for(int i=0;i<l.size();i++){ if(i>0)b.append(", "); b.append(l.get(i)); }
		return b.append(')').toString();
	}

	/** A Dictionary of texts as Godot writes one ({ then a "key": value line each) */
	static String dict(Map<String,String> m){
		if(m.isEmpty())return "{}";
		StringBuilder b=new StringBuilder("{\n");
		int i=0;
		for(Map.Entry<String,String> e:m.entrySet()){
			b.append(str(e.getKey())).append(": ").append(str(e.getValue()));
			b.append(++i<m.size()?",\n":"\n");
		}
		return b.append('}').toString();
	}

	/** A PackedByteArray as format=3 writes one (its bytes as numbers) */
	static String packedBytes(byte[] b){
		StringBuilder s=new StringBuilder("PackedByteArray(");
		for(int i=0;i<b.length;i++){ if(i>0)s.append(", "); s.append(b[i]&0xff); }
		return s.append(')').toString();
	}

	static String extResource(String id){ return "ExtResource("+str(id)+")"; }

	static String subResource(String id){ return "SubResource("+str(id)+")"; }

	// ------------------------------------------------------------------------------------------------ uids

	/** Godot's uid for a key: the SHA-256 of the key, 63 bits, as uid://… */
	static String uid(String key){
		return "uid://"+uidText(uidNumber(key));
	}

	static long uidNumber(String key){
		byte[] d=sha256(key.getBytes(StandardCharsets.UTF_8));
		long v=0;
		for(int i=0;i<8;i++)v=(v<<8)|(d[i]&0xff);
		v&=0x7FFFFFFFFFFFFFFFL;
		return v==0?1:v;
	}

	/** ResourceUID::id_to_text without the uid:// */
	static String uidText(long id){
		final int letters='z'-'a', base=letters+('9'-'0');
		StringBuilder b=new StringBuilder();
		do{
			int c=(int)(id%base);
			b.append(c<letters?(char)('a'+c):(char)('0'+c-letters));
			id/=base;
		}while(id!=0);
		return b.reverse().toString();
	}

	static byte[] sha256(byte[] b){
		try{ return MessageDigest.getInstance("SHA-256").digest(b); }
		catch(NoSuchAlgorithmException e){ throw new IllegalStateException(e); }
	}

	static String hex(byte[] b,int n){
		StringBuilder s=new StringBuilder();
		for(int i=0;i<n&&i<b.length;i++)s.append(String.format("%02x",b[i]&0xff));
		return s.toString();
	}

	/** A short id for an ext_resource or sub_resource line, stable for its path */
	static String shortId(int n,String path){
		return n+"_"+hex(sha256(path.getBytes(StandardCharsets.UTF_8)),3);
	}

	// ------------------------------------------------------------------------------------------------ scenes and resources

	/** One [node …] section and its properties */
	static final class Node {
		final LinkedHashMap<String,String> head=new LinkedHashMap<>();
		final LinkedHashMap<String,String> props=new LinkedHashMap<>();
		Node set(String key,String value){ props.put(key,value); return this; }
	}

	/** One [sub_resource …] section and its properties */
	static final class Sub {
		final String type,id;
		final LinkedHashMap<String,String> props=new LinkedHashMap<>();
		Sub(String type,String id){ this.type=type; this.id=id; }
		Sub set(String key,String value){ props.put(key,value); return this; }
	}

	/** A .tscn (gd_scene) or .tres (gd_resource) file */
	static final class Doc {
		final boolean scene;
		final String resourceType, scriptClass, uid;
		final List<String[]> ext=new ArrayList<>(); // type, path, uid (or null), id
		final List<Node> nodes=new ArrayList<>();
		final List<String> editable=new ArrayList<>();
		final List<Sub> subs=new ArrayList<>();
		final LinkedHashMap<String,String> resource=new LinkedHashMap<>();

		private Doc(boolean scene,String resourceType,String scriptClass,String uid){
			this.scene=scene; this.resourceType=resourceType; this.scriptClass=scriptClass; this.uid=uid;
		}
		static Doc scene(String uid){ return new Doc(true,null,null,uid); }
		static Doc resource(String type,String scriptClass,String uid){ return new Doc(false,type,scriptClass,uid); }

		/** The id of an ext_resource line for path (one line a path) */
		String ext(String type,String path,String uid){
			for(String[] e:ext)if(e[1].equals(path))return e[3];
			String id=shortId(ext.size()+1,path);
			ext.add(new String[]{type,path,uid,id});
			return id;
		}

		/** A [sub_resource] section (its id: type_n, n counting the doc's sub-resources from 1) */
		Sub sub(String type){
			Sub r=new Sub(type,type+"_"+(subs.size()+1));
			subs.add(r);
			return r;
		}

		Node root(String name,String type){
			Node n=new Node();
			n.head.put("name",str(name));
			if(type!=null)n.head.put("type",str(type));
			nodes.add(n);
			return n;
		}

		Node child(String name,String type,String parent){
			Node n=new Node();
			n.head.put("name",str(name));
			if(type!=null)n.head.put("type",str(type));
			n.head.put("parent",str(parent));
			nodes.add(n);
			return n;
		}

		Node instance(String name,String parent,String extId){
			Node n=new Node();
			n.head.put("name",str(name));
			n.head.put("parent",str(parent));
			n.head.put("instance",extResource(extId));
			nodes.add(n);
			return n;
		}

		/** Values of a node inside an instanced scene (no type: the node is the scene's) */
		Node override(String name,String parent){
			Node n=new Node();
			n.head.put("name",str(name));
			n.head.put("parent",str(parent));
			nodes.add(n);
			return n;
		}

		String text(){
			StringBuilder b=new StringBuilder();
			int steps=ext.size()+subs.size()+1;
			b.append(scene?"[gd_scene ":"[gd_resource ");
			if(!scene){
				b.append("type=").append(str(resourceType)).append(' ');
				if(scriptClass!=null)b.append("script_class=").append(str(scriptClass)).append(' ');
			}
			if(steps>1)b.append("load_steps=").append(steps).append(' ');
			b.append("format=3");
			if(uid!=null)b.append(" uid=").append(str(uid));
			b.append("]\n");
			if(!ext.isEmpty())b.append('\n');
			for(String[] e:ext){
				b.append("[ext_resource type=").append(str(e[0]));
				if(e[2]!=null)b.append(" uid=").append(str(e[2]));
				b.append(" path=").append(str(e[1])).append(" id=").append(str(e[3])).append("]\n");
			}
			for(Sub r:subs){
				b.append("\n[sub_resource type=").append(str(r.type)).append(" id=").append(str(r.id)).append("]\n");
				props(b,r.props);
			}
			if(!scene){
				b.append("\n[resource]\n");
				props(b,resource);
			}
			for(Node n:nodes){
				b.append("\n[node");
				for(Map.Entry<String,String> h:n.head.entrySet())b.append(' ').append(h.getKey()).append('=').append(h.getValue());
				b.append("]\n");
				props(b,n.props);
			}
			if(!editable.isEmpty()){
				b.append('\n');
				for(String p:editable)b.append("[editable path=").append(str(p)).append("]\n");
			}
			return b.toString();
		}

		private static void props(StringBuilder b,Map<String,String> props){
			for(Map.Entry<String,String> p:props.entrySet())b.append(p.getKey()).append(" = ").append(p.getValue()).append('\n');
		}
	}

	// ------------------------------------------------------------------------------------------------ project.godot

	/** project.godot: sections of key=value lines (Godot writes them without spaces) */
	static final class Project {
		final LinkedHashMap<String,LinkedHashMap<String,String>> sections=new LinkedHashMap<>();
		Project set(String section,String key,String value){
			sections.computeIfAbsent(section,k->new LinkedHashMap<>()).put(key,value);
			return this;
		}
		String text(){
			StringBuilder b=new StringBuilder();
			b.append("; Engine configuration file.\n")
			 .append("; It's best edited using the editor UI and not directly,\n")
			 .append("; since the parameters that go here are not all obvious.\n")
			 .append(";\n")
			 .append("; Format:\n")
			 .append(";   [section] ; section goes between []\n")
			 .append(";   param=value ; assign values to parameters\n\n")
			 .append("config_version=5\n");
			for(Map.Entry<String,LinkedHashMap<String,String>> s:sections.entrySet()){
				b.append("\n[").append(s.getKey()).append("]\n\n");
				for(Map.Entry<String,String> p:s.getValue().entrySet())b.append(p.getKey()).append('=').append(p.getValue()).append('\n');
			}
			return b.toString();
		}
	}
}
