import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.nio.file.Files;
import java.util.Locale;

import javax.imageio.ImageIO;

/** Desktop media ingestion (as distinct from MediaFiles' external file references).
 * Image decoding/conversion is separate from storage: future sound/MP3/movie importers can use
 * addFile to preserve their encoded bytes, with playback supplied by the desktop/browser hosts.
 * Both paths respect the resource editor's working copy and the existing .hzb/Web export format.
 */
final class MediaImport {
	private MediaImport() {}
	static int addTimelineAudio(Rsrc resources,String name,TimelineAudio.Wave wave) throws IOException {
		return store(resources,TimelineAudio.TYPE,name,".wav",16000,target -> Files.write(target.toPath(),wave.bytes()));
	}
	static int addVideo(Rsrc resources,File source,int preferredId) throws IOException {
		ButtonVideoTools.probe(source);return addFile(resources,source,"VIDE",preferredId);
	}
	static int addAnimation(Rsrc resources,File source,int preferredId) throws IOException {
		return addAnimation(resources,source.getName(),GifImport.convert(source),preferredId);
	}
	static int addAnimation(Rsrc resources,String name,byte[] bytes,int preferredId) throws IOException {
		FrameAnimation.read(bytes);
		return store(resources,"ANIM",name,".hza",preferredId,target -> Files.write(target.toPath(),bytes));
	}

	/** A static icon in a format the WASM player's PngDecoder can also read. No size/alpha loss. */
	static int addIcon(Rsrc resources, File source, int preferredId) throws IOException {
		return addIcon(resources, source.getName(), MediaFiles.readPicture(source), preferredId);
	}

	static int addIcon(Rsrc resources, String name, BufferedImage decoded, int preferredId) throws IOException {
		return store(resources, "ICON", name, ".png", Math.max(1, preferredId), target -> {
			if (!ImageIO.write(decoded, "png", target)) throw new IOException("PNG encoder unavailable");
		});
	}

	/** A cursor (crsr: stack cursors are drawn from crsr first) as PNG, with its hot spot (the point that clicks) */
	static int addCursor(Rsrc resources, String name, BufferedImage decoded, int hotX, int hotY, int preferredId) throws IOException {
		int id = store(resources, "crsr", name, ".png", Math.max(1, preferredId), target -> {
			if (!ImageIO.write(decoded, "png", target)) throw new IOException("PNG encoder unavailable");
		});
		Rsrc.rsrcClass r = resources.rsrcIdMap.get("crsr" + id);
		if (r != null) {
			r.hotsporleft = Math.max(0, Math.min(decoded.getWidth() - 1, hotX));
			r.hotsportop = Math.max(0, Math.min(decoded.getHeight() - 1, hotY));
			resources.markChanged();
		}
		return id;
	}

	/** Encoded media storage, independent of its decoder/player. Does not imply playback support. */
	static int addFile(Rsrc resources, File source, String type, int preferredId) throws IOException {
		return addFile(resources, source, type, source.getName(), preferredId);
	}
	/** … under a name of its own (a sound named as play "name" finds it) */
	static int addFile(Rsrc resources, File source, String type, String name, int preferredId) throws IOException {
		int dot = source.getName().lastIndexOf('.');
		String extension = dot < 0 ? ".data" : source.getName().substring(dot).toLowerCase(Locale.ROOT);
		return store(resources, type, name, extension, preferredId,
			target -> Files.copy(source.toPath(), target.toPath()));
	}

	@FunctionalInterface
	private interface Writer { void write(File target) throws IOException; }

	private static int store(Rsrc resources, String type, String name, String extension, int preferredId, Writer writer) throws IOException {
		if (resources.ownDirectory() == null) throw new IOException("The stack has no file");
		int id = newId(resources, type, preferredId);
		// Renumbered resources may still use the old filename; unregistered files must survive too.
		String base = type + "_" + id;
		String filename = resources.freeFileName(base + extension, null);
		for (int n = 2; resources.fileToWrite(filename).exists() || new File(resources.ownDirectory(), filename).exists(); n++) {
			filename = resources.freeFileName(base + "-" + n + extension, null);
		}
		File target = resources.fileToWrite(filename);
		try {
			writer.write(target);
		} catch (IOException | RuntimeException e) {
			Files.deleteIfExists(target.toPath());
			throw e;
		}
		resources.addResource(id, type, name, filename);
		return id;
	}

	private static int newId(Rsrc resources, String type, int preferredId) throws IOException {
		int id = preferredId >= 1 && preferredId <= 32767 ? preferredId : 1000;
		for (int n = 0; n < 32767; n++, id = id == 32767 ? 1 : id + 1) {
			// A cicn in Home/a stack in use takes precedence even over a local ICON.
			if (resources.getFilePathAll(id, type) == null
				&& (!type.equals("ICON") || resources.getFilePathAll(id, "cicn") == null)) return id;
		}
		throw new IOException("No free resource ID for " + type);
	}
}
