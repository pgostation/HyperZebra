import java.util.Locale;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * A guess at an asset's licence from the documents that came with it (ENGINE-ASSETS-SPEC-ja.md §7.2) and the class it puts
 * the asset in (§7.3): A free, B credit needed, C its terms spread to the stack, NC no commercial use, E not taken in
 * (E10: terms against sharing the asset in a form it can be taken out of, or against redistributing the material itself;
 * engine-only licences). The author decides: this is only what the import window shows first.
 */
final class AssetLicenses {
	private AssetLicenses(){}

	static final String FREE="A",CREDIT="B",SPREADS="C",NONCOMMERCIAL="NC",NOT_TAKEN="E",UNKNOWN="?";

	/** A guess: the licence's name (SPDX where there is one), its class and the words it was found by */
	static final class Guess {
		final String license,klass,reason;
		Guess(String license,String klass,String reason){
			this.license=license; this.klass=klass; this.reason=reason==null?"":reason;
			if(!klass.equals(UNKNOWN))synchronized(NAMED){ NAMED.put(license.toLowerCase(java.util.Locale.ROOT),klass); }
		}
		boolean known(){ return !klass.equals(UNKNOWN); }
		boolean takenIn(){ return !klass.equals(NOT_TAKEN)&&!klass.equals(UNKNOWN); }
		@Override public String toString(){ return license+" ("+klass+")"; }
	}

	/** The classes of the licence names guesses have given (a VRM's "VRM: no redistribution"), for {@link #classOf} */
	private static final java.util.Map<String,String> NAMED=new java.util.HashMap<>();
	static final Guess NONE=new Guess("Unknown",UNKNOWN,"");

	/** The licences an author can choose in the import window, with their classes */
	static final String[][] CHOICES={
		{"CC0-1.0",FREE},{"Public domain",FREE},{"Own work",FREE},
		{"CC-BY-4.0",CREDIT},{"CC-BY-3.0",CREDIT},{"MIT",CREDIT},{"OFL-1.1",CREDIT},{"Apache-2.0",CREDIT},{"BSD-3-Clause",CREDIT},
		{"CC-BY-SA-4.0",SPREADS},{"CC-BY-SA-3.0",SPREADS},{"GPL-3.0",SPREADS},{"GPL-2.0",SPREADS},{"LGPL-3.0",SPREADS},
		{"CC-BY-ND-4.0",CREDIT},{"VRM-Public-License-1.0",CREDIT},{"CC-BY-NC-4.0",NONCOMMERCIAL},{"CC-BY-NC-SA-4.0",NONCOMMERCIAL},
		{"Unity-Asset-Store-EULA",NOT_TAKEN},{"Unity-Companion-License",NOT_TAKEN},{"No redistribution of the material",NOT_TAKEN},
		{"Unknown",UNKNOWN}};

	/** The class of a licence name (one of {@link #CHOICES}, else from its words) */
	static String classOf(String license){
		if(license==null)return UNKNOWN;
		for(String[] c:CHOICES)if(c[0].equalsIgnoreCase(license.trim()))return c[1];
		synchronized(NAMED){ String k=NAMED.get(license.trim().toLowerCase(java.util.Locale.ROOT)); if(k!=null)return k; }
		return guess(license).klass;
	}

	/**
	 * Whether code under the licence may be changed and shared in a stack with its notice (a game's GDScript made into
	 * HyperZebraTalk, GODOT-INTEROP-SPEC-ja.md §9.6): a free licence (the author's own, CC0, public domain), or one that
	 * wants only its notice (MIT, Apache, BSD, CC-BY) - not one that spreads its terms to the stack (GPL, ShareAlike), forbids
	 * changes (ND) or is for fonts (OFL) or avatars (VRM), nor an unknown one.
	 */
	static boolean convertible(String license){
		String k=classOf(license);
		if(k.equals(FREE))return true;
		if(!k.equals(CREDIT))return false;
		String l=license.trim().toUpperCase(Locale.ROOT);
		return !l.contains("-ND")&&!l.startsWith("OFL")&&!l.startsWith("VRM");
	}

	// terms that keep the material from being shared as it is (E10), in English and Japanese
	private static final Pattern NO_REDISTRIBUTION=Pattern.compile(
		"(再配布(は|を)?(一切)?(禁止|禁じ|不可|できません|しないで|お断り))|(素材(その)?(もの)?(自体|単体)?(の|を)(再配布|転載|販売|配布)(は|を)?(禁止|禁じ|不可|できません|しないで|お断り))"
		+"|((may|must|shall|can)\\s*not|cannot|can't|are not (allowed|permitted) to|is not (allowed|permitted) to|not allowed to|prohibited from)[^.\\n]{0,60}(redistribut|re-distribut|resell|re-sell|sublicens)[^.\\n]{0,80}(asset|material|file|content|model|texture|sound|resource|as is|as-is|standalone|stand-alone|source|raw|original)"
		+"|(redistribut|resell|re-sell)[^.\\n]{0,60}(is|are)\\s+(strictly\\s+)?(not allowed|not permitted|prohibited|forbidden)",
		Pattern.CASE_INSENSITIVE);

	/** The licence the text (a LICENSE, README or terms file, or its name) says, or {@link #NONE} */
	static Guess guess(String text){
		if(text==null||text.isEmpty())return NONE;
		String t=text.toLowerCase(Locale.ROOT);
		if(t.contains("unity companion license"))return new Guess("Unity-Companion-License",NOT_TAKEN,"Unity Companion License");
		if(t.contains("unity asset store")||t.contains("asset store terms of service")||t.contains("asset store end user license"))
			return new Guess("Unity-Asset-Store-EULA",NOT_TAKEN,"Unity Asset Store");
		if(t.contains("mixamo"))return new Guess("Mixamo",NOT_TAKEN,"Mixamo");
		if(t.contains("fab standard license")||t.contains("fab.com/cla"))return new Guess("Fab-Standard-License",NOT_TAKEN,"Fab Standard License");
		if((t.contains("rpg maker")||t.contains("rpgツクール")||t.contains("rpgmaker"))&&(t.contains("rtp")||t.contains("run time package")))
			return new Guess("RPG-Maker-RTP",NOT_TAKEN,"RPG Maker RTP");
		Matcher no=NO_REDISTRIBUTION.matcher(text);
		if(no.find())return new Guess("No redistribution of the material",NOT_TAKEN,no.group().trim());
		if(t.contains("noncommercial")||t.contains("non-commercial")||t.contains("by-nc")||t.contains("by nc")||t.contains("非営利")||t.contains("商用不可")){
			boolean sa=t.contains("sharealike")||t.contains("share alike")||t.contains("by-nc-sa")||t.contains("nc-sa");
			return new Guess("CC-BY-NC"+(sa?"-SA":"")+"-"+version(t),NONCOMMERCIAL,"NonCommercial");
		}
		if(t.contains("cc0")||t.contains("creative commons zero")||t.contains("publicdomain/zero")||t.contains("public domain dedication"))
			return new Guess("CC0-1.0",FREE,"CC0");
		if(t.contains("public domain")||t.contains("パブリックドメイン"))return new Guess("Public domain",FREE,"public domain");
		if(t.contains("sharealike")||t.contains("share-alike")||t.contains("share alike")||t.contains("by-sa")||t.contains("cc by-sa"))
			return new Guess("CC-BY-SA-"+version(t),SPREADS,"ShareAlike");
		if(t.contains("gnu lesser general public license")||t.contains("lgpl"))return new Guess(t.contains("version 2")?"LGPL-2.1":"LGPL-3.0",SPREADS,"LGPL");
		if(t.contains("gnu general public license")||t.matches("(?s).*\\bgpl\\b.*"))return new Guess(t.contains("version 2")&&!t.contains("version 3")?"GPL-2.0":"GPL-3.0",SPREADS,"GPL");
		if(t.contains("sil open font license")||t.contains("open font license"))return new Guess("OFL-1.1",CREDIT,"SIL Open Font License");
		if(t.contains("apache license"))return new Guess("Apache-2.0",CREDIT,"Apache License");
		if(t.contains("permission is hereby granted, free of charge")||t.contains("mit license"))return new Guess("MIT",CREDIT,"MIT License");
		if(t.contains("redistribution and use in source and binary forms"))return new Guess("BSD-3-Clause",CREDIT,"BSD");
		if(t.contains("creativecommons.org/licenses/by/")||t.contains("attribution 4.0")||t.contains("attribution 3.0")||t.contains("cc-by")||t.contains("cc by")||t.contains("creative commons attribution"))
			return new Guess("CC-BY-"+version(t),CREDIT,"Creative Commons Attribution");
		return NONE;
	}

	/**
	 * The terms a VRM avatar carries in itself (VRM 0.x extensions.VRM.meta, VRM 1.0 extensions.VRMC_vrm.meta), or null when the
	 * file is no VRM. An avatar only its author may use, or one that may not be redistributed, is kept out (E10); one for
	 * non-profit use only is NC; a credit required is B.
	 */
	@SuppressWarnings("unchecked")
	static Guess vrm(byte[] glb){
		if(glb==null||glb.length<28||glb[0]!='g'||glb[1]!='l'||glb[2]!='T'||glb[3]!='F')return null;
		int jl=(glb[12]&255)|(glb[13]&255)<<8|(glb[14]&255)<<16|(glb[15]&255)<<24;
		if(jl<=0||20L+jl>glb.length)return null;
		Object parsed;
		try{ parsed=HzJson.parse(new String(glb,20,jl,java.nio.charset.StandardCharsets.UTF_8)); }catch(RuntimeException e){ return null; }
		if(!(parsed instanceof java.util.Map<?,?> json)||!(json.get("extensions") instanceof java.util.Map<?,?> ext))return null;
		if(ext.get("VRMC_vrm") instanceof java.util.Map<?,?> v1&&v1.get("meta") instanceof java.util.Map<?,?> m){
			String who=String.valueOf(m.get("avatarPermission")),use=String.valueOf(m.get("commercialUsage"));
			String credit=String.valueOf(m.get("creditNotation"));
			if(Boolean.FALSE.equals(m.get("allowRedistribution")))return new Guess("VRM: no redistribution",NOT_TAKEN,"allowRedistribution: false");
			if(who.equals("onlyAuthor")||who.equals("onlySeparatelyLicensedPerson"))return new Guess("VRM: "+who,NOT_TAKEN,"avatarPermission: "+who);
			if(use.equals("personalNonProfit"))return new Guess("VRM-Public-License-1.0 (non-profit)",NONCOMMERCIAL,"commercialUsage: personalNonProfit");
			return new Guess("VRM-Public-License-1.0",credit.equals("unnecessary")?FREE:CREDIT,"VRMC_vrm meta");
		}
		if(ext.get("VRM") instanceof java.util.Map<?,?> v0&&v0.get("meta") instanceof java.util.Map<?,?> m){
			String lic=String.valueOf(m.get("licenseName")),who=String.valueOf(m.get("allowedUserName")),use=String.valueOf(m.get("commercialUssageName"));
			if(lic.equals("Redistribution_Prohibited"))return new Guess("VRM: Redistribution_Prohibited",NOT_TAKEN,"licenseName: Redistribution_Prohibited");
			if(who.equals("OnlyAuthor")||who.equals("ExplicitlyLicensedPerson"))return new Guess("VRM: "+who,NOT_TAKEN,"allowedUserName: "+who);
			Guess g=switch(lic){
				case "CC0" -> new Guess("CC0-1.0",FREE,"licenseName: CC0");
				case "CC_BY", "CC_BY_ND" -> new Guess(lic.equals("CC_BY")?"CC-BY-4.0":"CC-BY-ND-4.0",CREDIT,"licenseName: "+lic);
				case "CC_BY_SA" -> new Guess("CC-BY-SA-4.0",SPREADS,"licenseName: CC_BY_SA");
				case "CC_BY_NC", "CC_BY_NC_SA", "CC_BY_NC_ND" -> new Guess("CC-BY-NC-4.0",NONCOMMERCIAL,"licenseName: "+lic);
				default -> NONE;
			};
			if(g.known()&&use.equals("Disallow")&&!g.klass.equals(NONCOMMERCIAL))g=new Guess(g.license+" (non-commercial)",NONCOMMERCIAL,"commercialUssageName: Disallow");
			return g;
		}
		return null;
	}
	/** The author a VRM names, or "" */
	@SuppressWarnings("unchecked")
	static String vrmAuthor(byte[] glb){
		try{
			int jl=(glb[12]&255)|(glb[13]&255)<<8|(glb[14]&255)<<16|(glb[15]&255)<<24;
			java.util.Map<String,Object> json=(java.util.Map<String,Object>)HzJson.parse(new String(glb,20,jl,java.nio.charset.StandardCharsets.UTF_8));
			java.util.Map<String,Object> ext=(java.util.Map<String,Object>)json.get("extensions");
			if(ext.get("VRMC_vrm") instanceof java.util.Map<?,?> v1&&v1.get("meta") instanceof java.util.Map<?,?> m&&m.get("authors") instanceof java.util.List<?> a&&!a.isEmpty())return String.valueOf(a.get(0));
			if(ext.get("VRM") instanceof java.util.Map<?,?> v0&&v0.get("meta") instanceof java.util.Map<?,?> m&&m.get("author")!=null)return String.valueOf(m.get("author"));
		}catch(RuntimeException e){ /* none */ }
		return "";
	}

	private static String version(String t){
		if(t.contains("4.0"))return "4.0";
		if(t.contains("3.0"))return "3.0";
		if(t.contains("2.0"))return "2.0";
		return "4.0";
	}

	/** The credit line an asset with this licence wants (B, C, NC), from what the package says of its author */
	static String credit(String title,String author,String license){
		String k=classOf(license);
		if(!k.equals(CREDIT)&&!k.equals(SPREADS)&&!k.equals(NONCOMMERCIAL))return "";
		StringBuilder b=new StringBuilder();
		b.append(title==null||title.isEmpty()?"(untitled)":title);
		if(author!=null&&!author.isEmpty())b.append(" by ").append(author);
		b.append(" (").append(license).append(')');
		return b.toString();
	}

	/** An author named in the text ("Author: …", "by …", "Copyright (c) 2024 …", "作者: …"), or "" */
	static String author(String text){
		if(text==null)return "";
		Matcher m=Pattern.compile("(?im)^\\s*(author|created by|made by|作者|制作|製作)\\s*[:：]?\\s*(.{1,80})$").matcher(text);
		if(m.find())return m.group(2).trim();
		m=Pattern.compile("(?i)copyright\\s*(\\(c\\)|©)?\\s*(\\d{4}(\\s*[-–,]\\s*\\d{4})?)?\\s*([^\\n.]{1,80})").matcher(text);
		if(m.find()){
			String a=m.group(4).trim();
			if(!a.isEmpty()&&!a.toLowerCase(Locale.ROOT).startsWith("notice")&&!a.toLowerCase(Locale.ROOT).startsWith("and permission"))return a;
		}
		return "";
	}
}
