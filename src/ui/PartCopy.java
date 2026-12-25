import java.io.StringReader;
import java.io.StringWriter;
import java.util.ArrayList;

/**
 * An Option-drag's copy of a button or field. It goes through the part's own XML, as Copy and Paste do, so that whatever a part
 * is saved with is copied too (a list written by hand here lost the effects, the behavior, the custom properties, the blending
 * mode … each time a part learned something new). What the XML does not say (the text, the font by name) is copied beside it.
 */
final class PartCopy {
	private PartCopy(){}

	/** The part a view of the authoring tools shows (a button for the button tool, a field for the field tool), or null: the card, or a part of the other kind. */
	static OButton buttonOf(Object view){
		if(view instanceof MyButton) return ((MyButton)view).btnData;
		if(view instanceof RoundedCornerButton) return ((RoundedCornerButton)view).btnData;
		if(view instanceof RectButton) return ((RectButton)view).btnData;
		if(view instanceof RoundButton) return ((RoundButton)view).btnData;
		if(view instanceof MyRadio) return ((MyRadio)view).btnData;
		if(view instanceof MyCheck) return ((MyCheck)view).btnData;
		if(view instanceof MyPopup) return ((MyPopup)view).btnData;
		return null;
	}
	static OField fieldOf(Object view){
		if(view instanceof MyTextArea) return ((MyTextArea)view).fldData;
		if(view instanceof MyScrollPane) return ((MyScrollPane)view).fldData;
		return null;
	}

	/** A copy of the button in front on the layer, with an id of its own (its view is not made yet). */
	static OButton button(OButton source, OCardBase layer) throws Exception {
		int id = layer.newPartId();
		OButton copy = new OButton(layer, id);
		copy.readXML(xml(source));
		same(source, copy, layer, id);
		copy.textFont = source.textFont;
		copy.textHeight = source.textHeight;
		copy.check_hilite = source.check_hilite;
		copy.setHilite(source.getAutoHilite() ? false : source.getHilite());
		layer.partsList.add(copy);
		layer.btnList.add(copy);
		layer.changed = true;
		return copy;
	}

	/** A copy of the field in front on the layer, with an id of its own (its view is not made yet). */
	static OField field(OField source, OCardBase layer) throws Exception {
		int id = layer.newPartId();
		OField copy = new OField(layer, id);
		copy.readXML(xml(source));
		same(source, copy, layer, id);
		copy.textFont = source.textFont;
		copy.scroll = source.scroll;
		copy.hilite = source.hilite;
		if(source.styleList!=null){
			copy.styleList = new ArrayList<styleClass>();
			for(styleClass run : source.styleList) copy.styleList.add(new styleClass(run.textPosition, run.styleId));
		}
		layer.partsList.add(copy);
		layer.fldList.add(copy);
		layer.changed = true;
		return copy;
	}

	private static XmlIn xml(OObject part) throws Exception {
		StringWriter out = new StringWriter();
		XmlOut writer = Platform.get().xmlOut(out);
		if(part instanceof OButton) ((OButton)part).writeXML(writer); else ((OField)part).writeXML(writer);
		writer.close();
		return Platform.get().xmlIn(new StringReader(out.toString()));
	}

	@SuppressWarnings("unchecked")
	private static void same(OObject source, OObject copy, OCardBase layer, int id){
		copy.id = id; //readXML gave it the source's
		copy.panelId = source.parent==layer ? source.panelId : 0; //(a panel is of its own card or background)
		if(copy instanceof OButton) ((OButton)copy).setText(((OButton)source).getText());
		else ((OField)copy).setText(((OField)source).getText());
		copy.scriptList = (ArrayList<String>)source.scriptList.clone();
		copy.stringList = new ArrayList[copy.scriptList.size()];
		copy.typeList = new ArrayList[copy.scriptList.size()];
		copy.osaScript = source.osaScript;
	}
}
