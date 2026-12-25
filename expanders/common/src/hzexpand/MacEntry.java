package hzexpand;

import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * One item taken out of a Macintosh archive: a file with both forks and its Finder info, or a folder. Names stay the bytes
 * the archive holds (Mac OS Roman, Shift-JIS...), one array per path component, so whoever writes them out decides the
 * encoding; a component may contain '/' (a legal Mac name character).
 */
public final class MacEntry {
	/** The path inside the archive, outermost folder first; the last component is the item's own name. */
	public final List<byte[]> path=new ArrayList<byte[]>();
	public boolean folder;
	/** File type and creator ('TEXT', 'ttxt'); 0 when unknown or for a folder. */
	public int type,creator;
	/** Finder flags (kHasCustomIcon 0x0400, kHasBundle 0x2000...). */
	public int finderFlags;
	/** Mac dates: seconds since 1904-01-01 in the archive's local time; 0 when unknown. */
	public long created,modified;
	public byte[] data=new byte[0],rsrc=new byte[0];

	public MacEntry(){}
	public MacEntry(List<byte[]> parent,byte[] name){if(parent!=null)path.addAll(parent);path.add(name);}

	public byte[] name(){return path.isEmpty()?new byte[0]:path.get(path.size()-1);}
	public List<byte[]> parent(){return path.isEmpty()?new ArrayList<byte[]>():new ArrayList<byte[]>(path.subList(0,path.size()-1));}

	/**
	 * The entries as plain maps, the form HyperZebra reads them in (it loads the expander from its own jar and shares no class
	 * with it): "path" byte[][], "folder" Boolean, "type"/"creator"/"flags" Integer, "created"/"modified" Long, "data"/"rsrc" byte[].
	 */
	public static List<Map<String,Object>> toMaps(List<MacEntry> entries){
		List<Map<String,Object>> r=new ArrayList<Map<String,Object>>(entries.size());
		for(MacEntry e:entries){
			Map<String,Object> m=new LinkedHashMap<String,Object>();
			m.put("path",e.path.toArray(new byte[0][]));
			m.put("folder",Boolean.valueOf(e.folder));
			m.put("type",Integer.valueOf(e.type));
			m.put("creator",Integer.valueOf(e.creator));
			m.put("flags",Integer.valueOf(e.finderFlags));
			m.put("created",Long.valueOf(e.created));
			m.put("modified",Long.valueOf(e.modified));
			m.put("data",e.data);
			m.put("rsrc",e.rsrc);
			r.add(m);
		}
		return r;
	}

	/** A four-character code as text ("TEXT"), for listings. */
	public static String fourcc(int v){
		if(v==0)return "    ";
		char[] c=new char[4];
		for(int i=0;i<4;i++){int b=(v>>>(24-8*i))&0xff;c[i]=b>=0x20&&b<0x7f?(char)b:'?';}
		return new String(c);
	}
}
