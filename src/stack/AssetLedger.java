import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/**
 * The stack's asset ledger (ENGINE-ASSETS-SPEC-ja.md §7.1): for each asset taken in from a package, where it came from, who
 * made it, its licence and the class that licence puts it in (A, B, C, NC), and the credit line it wants. Saved in the
 * stack's XML as &lt;assetLedger&gt; (the git text form keeps it there too); the licence documents that came with the assets
 * are kept once each beside it. A row's asset is named "3d:&lt;hash&gt;.glb" (a file of assets/3d) or "rsrc:&lt;type&gt;:&lt;id&gt;"
 * (a resource), not by its assets/3d path, so the ledger alone does not keep a file from being cleared away; a row goes
 * when its asset does ({@link #prune}).
 */
final class AssetLedger {
	static final class Row {
		String ref="",source="",origin="",author="",license="",klass="",credit="";
		/** Its licence document's number in {@link #texts} (0: none) */
		int text;
		Row copy(){ Row r=new Row(); r.ref=ref; r.source=source; r.origin=origin; r.author=author; r.license=license; r.klass=klass; r.credit=credit; r.text=text; return r; }
	}

	final List<Row> rows=new ArrayList<>();
	/** The licence documents, by number */
	final Map<Integer,String> texts=new LinkedHashMap<>();

	static AssetLedger of(OStack st,boolean create){
		if(st==null)return null;
		if(st.assetLedger==null&&create)st.assetLedger=new AssetLedger();
		return st.assetLedger;
	}

	/** The ref of a file of the stack's assets/3d */
	static String ref3d(String asset){
		String n=asset.startsWith(Scene3DAssets.FOLDER)?asset.substring(Scene3DAssets.FOLDER.length()):asset;
		return "3d:"+n;
	}
	static String refResource(String type,int id){ return "rsrc:"+type.trim()+":"+id; }
	/** A card's or background's picture file made from assets (a tile map) */
	static String refPicture(String file){ return "picture:"+file; }

	/** Records an asset (its row replaced when the asset is already there: the same bytes from another package) */
	void put(Row r,String licenseText){
		if(licenseText!=null&&!licenseText.isEmpty()){
			int found=0;
			for(Map.Entry<Integer,String> e:texts.entrySet())if(e.getValue().equals(licenseText))found=e.getKey();
			if(found==0){ found=texts.size()+1; while(texts.containsKey(found))found++; texts.put(found,licenseText); }
			r.text=found;
		}
		for(int i=0;i<rows.size();i++)if(rows.get(i).ref.equals(r.ref)){ rows.set(i,r); return; }
		rows.add(r);
	}
	Row row(String ref){ for(Row r:rows)if(r.ref.equals(ref))return r; return null; }

	/** The credit lines of the assets that want one (classes B, C and NC), each once, in the order they came */
	String credits(){
		java.util.LinkedHashSet<String> lines=new java.util.LinkedHashSet<>();
		for(Row r:rows){
			if(r.credit.isEmpty())continue;
			if(r.klass.equals("B")||r.klass.equals("C")||r.klass.equals("NC"))lines.add(r.credit); // (AssetLicenses' classes: the player has no AssetLicenses)
		}
		return String.join("\n",lines);
	}

	/**
	 * After a save: drops the rows whose asset is gone (a 3D file not among {@code used3d} - the assets/3d names the saved
	 * stack or this session used - a resource the stack no longer has, or a picture file no card or background shows), and the licence documents no row names. True when
	 * something went (the stack is marked changed so the next save writes the shorter ledger).
	 */
	boolean prune(OStack st,java.util.Set<String> used3d){
		boolean any=rows.removeIf(r->{
			if(r.ref.startsWith("3d:"))return !used3d.contains(Scene3DAssets.FOLDER+r.ref.substring(3));
			if(r.ref.startsWith("picture:")){
				String f=r.ref.substring(8);
				for(OCard c:st.cdCacheList)if(f.equals(c.bitmapName))return false;
				for(OBackground b:st.bgCacheList)if(f.equals(b.bitmapName))return false;
				return true;
			}
			if(r.ref.startsWith("rsrc:")){
				String[] p=r.ref.split(":",3);
				if(p.length<3||st.rsrc==null)return false;
				try{ return st.rsrc.rsrcIdMap.get(p[1]+Integer.parseInt(p[2]))==null; }catch(NumberFormatException e){ return true; }
			}
			return false;
		});
		java.util.Set<Integer> named=new java.util.HashSet<>();
		for(Row r:rows)named.add(r.text);
		any|=texts.keySet().removeIf(k->!named.contains(k));
		return any;
	}

	// ================================================================== saving

	/** Elements of a later HyperZebra in the ledger (XmlKeep), written back. */
	java.util.List<XmlKeep.Node> kept;

	void write(XmlOut w) throws XmlException {
		if(rows.isEmpty()&&kept==null)return;
		w.writeStartElement("assetLedger");
		for(Row r:rows){
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("asset");
			w.writeAttribute("ref",r.ref);
			if(!r.source.isEmpty())w.writeAttribute("source",r.source);
			if(!r.origin.isEmpty())w.writeAttribute("origin",r.origin);
			if(!r.author.isEmpty())w.writeAttribute("author",r.author);
			w.writeAttribute("license",r.license);
			w.writeAttribute("class",r.klass);
			if(!r.credit.isEmpty())w.writeAttribute("credit",r.credit);
			if(r.text!=0)w.writeAttribute("text",Integer.toString(r.text));
			w.writeEndElement();
		}
		for(Map.Entry<Integer,String> e:texts.entrySet()){
			w.writeCharacters("\n\t\t\t");
			w.writeStartElement("licenseText");
			w.writeAttribute("id",Integer.toString(e.getKey()));
			w.writeCharacters(e.getValue());
			w.writeEndElement();
		}
		if(kept!=null)for(XmlKeep.Node n:kept){ w.writeCharacters("\n\t\t\t"); XmlKeep.write(w,n); }
		w.writeCharacters("\n\t\t");
		w.writeEndElement();
		w.writeCharacters("\n\t\t");
	}

	/** Reads the assetLedger element (the reader is on its start tag) up to its end tag */
	static AssetLedger read(XmlIn r) throws XmlException {
		AssetLedger l=new AssetLedger();
		while(r.hasNext()){
			int ev=r.next();
			if(ev==XmlIn.START_ELEMENT){
				String elm=r.getLocalName();
				if(elm.equals("asset")){
					Row row=new Row();
					row.ref=attr(r,"ref"); row.source=attr(r,"source"); row.origin=attr(r,"origin"); row.author=attr(r,"author");
					row.license=attr(r,"license"); row.klass=attr(r,"class"); row.credit=attr(r,"credit");
					try{ row.text=Integer.parseInt(attr(r,"text")); }catch(NumberFormatException e){ row.text=0; }
					if(!row.ref.isEmpty())l.rows.add(row);
				}else if(elm.equals("licenseText")){
					int id;
					try{ id=Integer.parseInt(attr(r,"id")); }catch(NumberFormatException e){ id=0; }
					String t=r.getElementText();
					if(id>0)l.texts.put(id,t);
				}else l.kept=XmlKeep.add(l.kept,r); // a later HyperZebra's: kept
			}else if(ev==XmlIn.END_ELEMENT&&r.getLocalName().equals("assetLedger"))break;
		}
		return l;
	}
	private static String attr(XmlIn r,String n){ String v=r.getAttributeValue(null,n); return v==null?"":v; }
}
