import java.io.File;
import java.io.IOException;
import java.io.StringReader;
import java.io.StringWriter;
import java.lang.ref.WeakReference;
import java.nio.file.Files;
import java.util.HashMap;
import java.util.Map;


/**
 * HyperCard's Copy Card / Paste Card: the card (its parts, script, picture, paint layers, shapes and the text of its
 * background fields) is kept as the same XML the stack file holds and pasted after the current card under a new id, its
 * picture files copied to the new card's names. Scripts duplicate template cards this way (If Monks Had Macs "Journal":
 * go last cd of this bg / doMenu "Copy Card" / doMenu "Paste Card"). The picture files are read at the copy: Cut Card deletes
 * the card and its files before the paste, and a card painted on after Copy Card pastes as it was copied. What was copied is
 * in SharedClipboard, for every stack that runs beside this one.
 */
final class CardClipboard {
	private CardClipboard(){}

	static boolean hasCard(){ return SharedClipboard.card!=null; }

	static void copy(OCard cd) throws xTalkException {
		if(cd==null) throw new xTalkException("No card to copy");
		OStack st = cd.stack;
		OBackground bg = st==null ? null : backgroundOf(st, cd.bgid);
		String xml, bgXml;
		try{
			xml = xmlOf(cd::writeXML);
			bgXml = bg==null ? null : xmlOf(bg::writeXML);
		}catch(Exception e){
			throw new xTalkException("Cannot copy card: {0}", e.getMessage());
		}
		Map<String,byte[]> files = new HashMap<String,byte[]>();
		File folder = st!=null && st.file!=null ? st.file.getParentFile() : null;
		if(folder!=null){
			PictureSaver.flush();
			keepFiles(files, folder, cd);
			if(bg!=null) keepFiles(files, folder, bg);
		}
		//(the 3D models and textures, assets/3d, are for another stack)
		SharedClipboard.card = new SharedClipboard.Card(new WeakReference<Object>(st), keyOf(st), st!=null && StackSeal.sealsXml(st), xml, bgXml,
			bg==null ? null : bg.name, bg==null ? null : CardPaste.signature(bg), CardPaste.fonts(st), CardPaste.styles(st), files, Scene3DAssets.filesFor(st, xml, bgXml));
	}

	/** The stack's file as the user has it: the same stack closed and opened again is another OStack */
	private static String keyOf(OStack st){
		if(st==null || st.file==null) return null;
		File packed = StackBundle.packedOf(st.file);
		return (packed!=null ? packed : st.file).getAbsolutePath();
	}

	private interface XmlPart { void write(XmlOut writer) throws Exception; }
	private static String xmlOf(XmlPart part) throws Exception {
		StringWriter out = new StringWriter();
		XmlOut writer = Platform.get().xmlOut(out);
		part.write(writer);
		writer.flush();
		return XmlText.encodeControlChars(out.toString()); // binary in a field (MACBOY Organiser's cards): not valid XML 1.0
	}

	private static OBackground backgroundOf(OStack st, int id){
		for(OBackground bg : st.bgCacheList) if(bg.id==id) return bg;
		return null;
	}

	private static void keepFiles(Map<String,byte[]> files, File folder, OCardBase cd){
		if(cd.bitmapName!=null && !cd.bitmapName.isEmpty()) keep(files, folder, cd.bitmapName);
		if(cd.layers!=null) for(PaintLayer l : cd.layers) if(l.fileName!=null) keep(files, folder, l.fileName);
	}
	private static void keep(Map<String,byte[]> files, File folder, String name){
		File f = new File(folder, name);
		if(!f.isFile()) return;
		try{ files.put(name, Files.readAllBytes(f.toPath())); }
		catch(IOException e){ System.err.println("Copy Card: the picture "+name+" could not be read: "+e.getMessage()); }
	}

	/** Pastes the copied card after {@code after} in its stack; answers the new card (not yet shown). */
	static OCard paste(OCard after) throws xTalkException {
		SharedClipboard.Card c = SharedClipboard.card;
		if(c==null) throw new xTalkException("No card to paste");
		if(after==null || after.stack==null) throw new xTalkException("No destination to paste into");
		OStack st = after.stack;
		boolean sameStack = c.stack().get()==st || (c.key()!=null && c.key().equals(keyOf(st)));
		OCard cd = new OCard(st);
		try{
			XmlIn reader = XmlText.decodingReader(Platform.get().xmlIn(new StringReader(sameStack ? c.xml() : CardPaste.renumbered(c.xml(), st, c.fonts(), c.styles()))));
			while(reader.hasNext()){
				if(reader.next()==XmlIn.START_ELEMENT && reader.getLocalName().equals("card")) break;
			}
			cd.readXML(reader);
		}catch(Exception e){
			st.cdCacheList.remove(cd);
			throw new xTalkException("Cannot paste card: {0}", e.getMessage());
		}
		cd.id = st.newCardOrBgId();
		File folder = st.file!=null ? st.file.getParentFile() : null;
		//pictures of a protected stack are sealed with its own key: they are copied only within the same stack
		boolean copyFiles = folder!=null && (sameStack || (!StackSeal.sealsXml(st) && !c.sealed()));
		int originalBackground = cd.bgid;
		OBackground bg = sameStack ? backgroundOf(st, cd.bgid) : c.bgXml()==null ? null : CardPaste.known(st, c.key(), cd.bgid, c.bgSignature());
		//another stack's card brings its background, as in HyperCard, and so does one whose background is gone (its last card
		//was cut); Copy Card, rename the background, Paste Card is how a script duplicates a background (HC J-2.3, HyperPiece++
		//バックグラウンドを複製する)
		if(c.bgXml()!=null && (bg==null || (sameStack && !java.util.Objects.equals(bg.name, c.bgName())))){
			try{ bg = CardPaste.background(st, sameStack ? c.bgXml() : CardPaste.renumbered(c.bgXml(), st, c.fonts(), c.styles()), c.bgName(), bg!=null ? bg.id : after.bgid); }
			catch(Exception e){ st.cdCacheList.remove(cd); throw new xTalkException("Cannot paste card: {0}", e.getMessage()); }
			copyPictures(c, bg, copyFiles, folder);
			if(!sameStack) CardPaste.remember(st, c.key(), originalBackground, c.bgSignature(), bg);
		}
		if(bg!=null) cd.bgid = bg.id;
		else{ //(copied without a background)
			cd.bgid = after.bgid;
			cd.bgfldList.clear();
			cd.bgbtnList.clear();
		}
		copyPictures(c, cd, copyFiles, folder);
		if(copyFiles && !sameStack) Scene3DAssets.putFiles(st, c.files3d()); //(the same names: a name is its content's hash)
		cd.timelines = Timeline.pasted(cd.timelines,originalBackground,cd.bgid,bg!=null,sameStack);
		cd.shows = Show.pasted(cd.shows,originalBackground,cd.bgid,bg!=null,sameStack);
		cd.changed = true;
		if (!cd.timelines.isEmpty() || !cd.shows.isEmpty()) Extensions.used(st, Extensions.TIMELINE); // (the card brings its timelines)
		st.AddNewCard(st.GetNumberof(after), cd.id);
		return cd;
	}

	/** The picture and layer files under the new id's names. */
	private static void copyPictures(SharedClipboard.Card c, OCardBase cd, boolean copyFiles, File folder){
		if(cd.bitmapName!=null && !cd.bitmapName.isEmpty()){
			String ext = cd.bitmapName.contains(".") ? cd.bitmapName.substring(cd.bitmapName.lastIndexOf('.')) : "";
			String name = "BMAP_"+cd.id+ext;
			cd.bitmapName = copyFiles && copyFile(c, cd.bitmapName, new File(folder, name)) ? name : null;
		}
		if(cd.layers!=null){
			int n = 1;
			for(PaintLayer l : cd.layers){
				if(l.fileName==null) continue;
				String name = "BMAP_"+cd.id+"_L"+(n++)+".png";
				l.fileName = copyFiles && copyFile(c, l.fileName, new File(folder, name)) ? name : null;
			}
		}
	}

	private static boolean copyFile(SharedClipboard.Card c, String from, File to){
		byte[] data = c.files().get(from);
		if(data==null) return false;
		try{
			Files.write(to.toPath(), data);
			PictureCache.invalidate(to);
			return true;
		}catch(IOException e){
			System.err.println("Paste Card: the picture "+to.getName()+" could not be written: "+e.getMessage());
			return false;
		}
	}
}
