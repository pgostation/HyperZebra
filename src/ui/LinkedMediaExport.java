import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import org.w3c.dom.Document;
import org.w3c.dom.Element;
import org.w3c.dom.Node;
import org.w3c.dom.NodeList;

/** Resolves desktop picture/GIF/MP4 links only in the exported copy; browsers never receive author file URLs. */
final class LinkedMediaExport {
	private LinkedMediaExport() {}

	static List<String> icons(OStack owner, File xml) throws IOException {
		List<String> notes = new ArrayList<>();
		notes.addAll(animations(owner,xml));
		String original = Files.readString(xml.toPath(), StandardCharsets.UTF_8);
		if (!java.util.regex.Pattern.compile("<iconURI>\\s*[^<\\s]").matcher(original).find()) return notes;
		try {
			Document document = XmlSafe.dom().newDocumentBuilder().parse(xml);
			OStack copy = new OStack(null);
			copy.file = xml; copy.rsrc = new Rsrc(copy);
			NodeList resources = document.getElementsByTagName("media");
			for (int i = 0; i < resources.getLength(); i++) {
				Element media = (Element)resources.item(i);
				copy.rsrc.addResource(Integer.parseInt(text(media, "id").trim()), text(media, "type"), text(media, "name"), text(media, "file"));
			}
			NodeList parts = document.getElementsByTagName("part");
			// Reserve all numeric button icons too, so a missing icon cannot accidentally acquire a linked picture.
			for (int i = 0; i < parts.getLength(); i++) {
				Element part = (Element)parts.item(i);
				if (!text(part, "type").equals("button") || text(part, "icon").trim().isEmpty()) continue;
				int id = Integer.parseInt(text(part, "icon").trim());
				if (id > 0 && copy.rsrc.getResource1(id, "ICON") == null)
					copy.rsrc.addResource(id, "ICON", "", "_reserved_" + id);
			}
			Map<String, Integer> imported = new HashMap<>();
			for (int i = 0; i < parts.getLength(); i++) {
				Element part = (Element)parts.item(i);
				String reference = text(part, "iconURI");
				if (!text(part, "type").equals("button") || reference.trim().isEmpty()) continue;
				int id = 0;
				File source;
				BufferedImage image = null;
				try {
					source = MediaFiles.localFile(owner, new URI(reference)).getCanonicalFile();
					Integer existing = imported.get(source.getPath());
					if (existing != null) id = existing;
					else image = MediaFiles.readPicture(source);
				} catch (IOException | java.net.URISyntaxException | IllegalArgumentException e) {
					notes.add(International.t("Linked image not found or unreadable (the button shows none): {0}", reference));
					source = null;
				}
				if (image != null) {
					id = MediaImport.addIcon(copy.rsrc, source.getName(), image, 16000);
					imported.put(source.getPath(), id);
					Element media = document.createElement("media");
					set(media, "id", Integer.toString(id)); set(media, "type", "ICON");
					set(media, "name", ""); set(media, "file", copy.rsrc.getFileName1(id, "ICON")); set(media, "attrs", "32");
					document.getDocumentElement().appendChild(media);
				}
				set(part, "icon", Integer.toString(id));
				set(part, "iconURI", ""); // author paths are never handed to a browser
			}
			javax.xml.transform.Transformer transformer = javax.xml.transform.TransformerFactory.newInstance().newTransformer();
			transformer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING, "UTF-8");
			transformer.transform(new javax.xml.transform.dom.DOMSource(document), new javax.xml.transform.stream.StreamResult(xml));
			return notes;
		} catch (javax.xml.parsers.ParserConfigurationException | org.xml.sax.SAXException | javax.xml.transform.TransformerException | NumberFormatException e) {
			throw new IOException("Could not export linked images: " + xml.getName(), e);
		}
	}

	/** Embed linked GIFs and MP4s only in the exported copy, including stacks in use and Home. */
	static List<String> animations(OStack owner,File xml) throws IOException {
		List<String> notes=new ArrayList<>();
		String original=Files.readString(xml.toPath(),StandardCharsets.UTF_8);
		if(!original.contains("<buttonMedia"))return notes;
		try {
			Document doc=XmlSafe.dom().newDocumentBuilder().parse(xml);OStack copy=new OStack(null);copy.file=xml;copy.rsrc=new Rsrc(copy);
			NodeList resources=doc.getElementsByTagName("media");
			for(int i=0;i<resources.getLength();i++){Element m=(Element)resources.item(i);copy.rsrc.addResource(Integer.parseInt(text(m,"id").trim()),text(m,"type"),text(m,"name"),text(m,"file"));}
			Map<String,Integer> imported=new HashMap<>();Map<String,ButtonVideoTools.Info> videos=new HashMap<>();NodeList assignments=doc.getElementsByTagName("buttonMedia");
			for(int i=0;i<assignments.getLength();i++) {
				Element m=(Element)assignments.item(i);String uri=m.getAttribute("uri");if(uri.isEmpty())continue;
				int id=0;
				try {
					File source=MediaFiles.localFile(owner,new URI(uri)).getCanonicalFile();String kind=m.getAttribute("kind");String cacheKey=kind+":"+source.getPath();String resourceType=kind.equals("video")?"VIDE":"ANIM";Integer known=imported.get(cacheKey);
					if(kind.equals("video")){
						ButtonVideoTools.Info info=videos.get(cacheKey);if(info==null){info=ButtonVideoTools.probe(source);videos.put(cacheKey,info);}
						if(info.width()!=Integer.parseInt(m.getAttribute("width"))||info.height()!=Integer.parseInt(m.getAttribute("height"))||Math.abs(info.durationMs()-Long.parseLong(m.getAttribute("durationMs")))>50||info.audio()!=Boolean.parseBoolean(m.getAttribute("audio")))throw new IOException("Linked MP4 changed; apply its settings again");
					}
					if(known!=null)id=known;
					else {
						if(kind.equals("video")){
                            id=MediaImport.addFile(copy.rsrc,source,"VIDE",16000);
                        }else id=MediaImport.addAnimation(copy.rsrc,source,16000);
                        imported.put(cacheKey,id);
						Element r=doc.createElement("media");set(r,"id",Integer.toString(id));set(r,"type",resourceType);set(r,"name",source.getName());set(r,"file",copy.rsrc.getFileName1(id,resourceType));set(r,"attrs","32");doc.getDocumentElement().appendChild(r);
					}
				}catch(IOException|java.net.URISyntaxException|IllegalArgumentException e){notes.add(International.t("Linked media not found or unreadable: {0}",uri));}
				m.setAttribute("resource",Integer.toString(id));m.setAttribute("uri","");
			}
			javax.xml.transform.Transformer writer=javax.xml.transform.TransformerFactory.newInstance().newTransformer();
			writer.setOutputProperty(javax.xml.transform.OutputKeys.ENCODING,"UTF-8");writer.transform(new javax.xml.transform.dom.DOMSource(doc),new javax.xml.transform.stream.StreamResult(xml));
			return notes;
		}catch(javax.xml.parsers.ParserConfigurationException|org.xml.sax.SAXException|javax.xml.transform.TransformerException|NumberFormatException e){throw new IOException("Could not export linked media",e);}
	}

	/** A not-yet-opened stack beside the main one; relative paths are beside its actual file/folder. */
	static List<String> icons(File original, File xml) throws IOException {
		OStack owner = new OStack(null); owner.file = original;
		return icons(owner, xml);
	}

	private static Element child(Element parent, String name) {
		for (Node n = parent.getFirstChild(); n != null; n = n.getNextSibling())
			if (n instanceof Element && n.getNodeName().equals(name)) return (Element)n;
		return null;
	}
	private static String text(Element parent, String name) {
		Element e = child(parent, name); return e == null ? "" : e.getTextContent();
	}
	private static void set(Element parent, String name, String value) {
		Element e = child(parent, name);
		if (e == null) { e = parent.getOwnerDocument().createElement(name); parent.appendChild(e); }
		e.setTextContent(value);
	}
}
