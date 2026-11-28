import java.util.ArrayList;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.TreeMap;

/**
 * The order of the Font menu on the screen (FieldTextMenus): a Mac has several hundred families, so the menu starts with
 * the fonts chosen there last (kept between launches), then the usual ones of HyperCard stacks (Chicago, Geneva, Osaka…
 * and, in a Japanese UI, the host's Japanese gothic and mincho), and keeps every family in a submenu by first letter.
 * The menu scripts see (TTalk.fontMenu: put menu "Font" into…, fontExists) stays the plain sorted list.
 */
final class FontMenuOrder {
	static final int MAX_RECENT = 8;
	/** A flat "all fonts" submenu up to this many families; more are split by first letter */
	static final int FLAT_LIMIT = 40;
	private static final String KEY = "recent";

	private FontMenuOrder(){}

	private static java.util.prefs.Preferences prefs(){
		try{ return java.util.prefs.Preferences.userRoot().node("HyperZebra/FontMenu"); }
		catch(Exception e){ return null; }
	}

	/** The fonts chosen in the menu, the last one first */
	static List<String> recent(){
		List<String> list = new ArrayList<String>();
		java.util.prefs.Preferences p = prefs();
		String saved = p==null ? null : p.get(KEY, null);
		if(saved!=null) for(String n : saved.split("\n")) if(!n.isEmpty() && !containsIgnoreCase(list, n)) list.add(n);
		return list;
	}

	/** Puts family at the top of the recent fonts */
	static void used(String family){
		if(family==null || family.isEmpty()) return;
		List<String> list = recent();
		list.removeIf(n -> n.equalsIgnoreCase(family));
		list.add(0, family);
		while(list.size()>MAX_RECENT) list.remove(list.size()-1);
		java.util.prefs.Preferences p = prefs();
		if(p==null) return;
		try{ p.put(KEY, String.join("\n", list)); p.flush(); }catch(Exception e){}
	}

	/** The usual fonts of HyperCard stacks, those in all (the Font menu's families); Japanese ones first for a Japanese UI */
	static List<String> standard(List<String> all, boolean japanese){
		List<String> wanted = new ArrayList<String>();
		if(japanese){
			wanted.add("Osaka");
			//the host's Japanese gothic and mincho (one of each: the first this computer has)
			addFirst(wanted, all, "Hiragino Sans", "ヒラギノ角ゴシック", "Hiragino Kaku Gothic ProN", "ヒラギノ角ゴ ProN",
				"Yu Gothic UI", "Yu Gothic", "游ゴシック", "Meiryo", "メイリオ", "MS Gothic", "ＭＳ ゴシック", "Noto Sans CJK JP", "Noto Sans JP");
			addFirst(wanted, all, "Hiragino Mincho ProN", "ヒラギノ明朝 ProN", "Yu Mincho", "游明朝", "MS Mincho", "ＭＳ 明朝",
				"Noto Serif CJK JP", "Noto Serif JP");
		}
		for(String n : new String[]{"Chicago","Geneva","New York","Monaco","Times","Helvetica","Courier","Palatino","Symbol"}) wanted.add(n);
		if(!japanese) wanted.add("Osaka");
		List<String> out = new ArrayList<String>();
		for(String n : wanted){
			String found = find(all, n);
			if(found!=null && !containsIgnoreCase(out, found)) out.add(found);
		}
		return out;
	}

	/** Every family by first letter (A–Z, then "#" for digits and signs, then one group for the rest: Japanese and other
	 *  scripts), in the order of all; a single group when there are few */
	static Map<String,List<String>> groups(List<String> all, String otherName){
		TreeMap<String,List<String>> map = new TreeMap<String,List<String>>((a, b) -> rank(a, otherName)!=rank(b, otherName)
			? Integer.compare(rank(a, otherName), rank(b, otherName)) : a.compareTo(b));
		for(String n : all) map.computeIfAbsent(groupOf(n, otherName), k -> new ArrayList<String>()).add(n);
		return map;
	}

	private static int rank(String group, String otherName){
		return group.equals(otherName) ? 2 : group.equals("#") ? 1 : 0;
	}

	static String groupOf(String family, String otherName){
		char c = family.isEmpty() ? ' ' : Character.toUpperCase(family.charAt(0));
		if(c>='A' && c<='Z') return String.valueOf(c);
		if(c<0x80) return "#";
		//full-width Latin letters (ＭＳ ゴシック) go with their letters
		if(c>='Ａ' && c<='Ｚ') return String.valueOf((char)('A'+(c-'Ａ')));
		return otherName;
	}

	private static void addFirst(List<String> wanted, List<String> all, String... names){
		for(String n : names) if(find(all, n)!=null){ wanted.add(n); return; }
	}

	static String find(List<String> all, String name){
		for(String n : all) if(n.equalsIgnoreCase(name)) return n;
		return null;
	}

	static boolean containsIgnoreCase(List<String> list, String name){
		return find(list, name)!=null;
	}

	/** The top of the menu: the recent fonts still on this computer, then the standard ones not among them */
	static List<List<String>> topSections(List<String> all, boolean japanese){
		List<String> recent = new ArrayList<String>();
		for(String n : recent()){ String f = find(all, n); if(f!=null) recent.add(f); }
		Set<String> seen = new LinkedHashSet<String>();
		for(String n : recent) seen.add(n.toLowerCase());
		List<String> standard = new ArrayList<String>();
		for(String n : standard(all, japanese)) if(seen.add(n.toLowerCase())) standard.add(n);
		List<List<String>> out = new ArrayList<List<String>>();
		if(!recent.isEmpty()) out.add(recent);
		if(!standard.isEmpty()) out.add(standard);
		return out;
	}
}
