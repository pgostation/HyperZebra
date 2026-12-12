import java.awt.image.BufferedImage;
import java.io.File;
import java.io.IOException;
import java.net.URI;
import java.net.URISyntaxException;

import javax.imageio.ImageIO;

/** Desktop file references, shared by image linking and future sound/movie linking.
 * Relative paths are beside the user's .hzb, including when it has a separate working folder.
 * Decoding is separate from the reference, so a movie/MP3 need not be loaded to store its path.
 */
final class MediaFiles {
	private MediaFiles() {}

	static File baseDirectory(OStack stack) throws IOException {
		File directory = stack == null ? null : StackBundle.folderAround(stack.file);
		if (directory == null) throw new IOException("The stack has no file");
		return directory.getAbsoluteFile();
	}

	/** Raw OS path (with spaces, #, %, Unicode), or a file: URI from an older stack. */
	static URI reference(String path) throws IOException {
		if (path == null || path.trim().isEmpty()) throw new IOException("The file path is empty");
		path = path.trim();
		try {
			if (path.startsWith("file:")) {
				URI uri = new URI(path);
				new File(uri); // reject non-file/opaque URIs before storing them
				return uri;
			}
			File file = new File(path);
			return file.isAbsolute() ? file.toURI() : new URI(null, null, path.replace(File.separatorChar, '/'), null);
		} catch (URISyntaxException | IllegalArgumentException e) {
			throw new IOException("Invalid file path: " + path, e);
		}
	}

	/** A file picked beside/under the stack keeps a relative path; other files keep their absolute path. */
	static URI reference(OStack stack, File file) throws IOException {
		java.nio.file.Path base = baseDirectory(stack).toPath().normalize();
		java.nio.file.Path selected = file.getAbsoluteFile().toPath().normalize();
		return selected.startsWith(base) ? reference(base.relativize(selected).toString()) : selected.toUri();
	}

	static URI resolve(OStack stack, URI reference) throws IOException {
		return reference.isAbsolute() ? reference : baseDirectory(stack).toURI().resolve(reference);
	}

	static File localFile(OStack stack, URI reference) throws IOException {
		URI resolved = resolve(stack, reference);
		if (!"file".equalsIgnoreCase(resolved.getScheme())) throw new IOException("Not a local file: " + reference);
		try { return new File(resolved); }
		catch (IllegalArgumentException e) { throw new IOException("Invalid file path: " + reference, e); }
	}

	static String displayPath(URI reference) {
		if (reference == null) return "";
		try {
			return reference.isAbsolute() ? new File(reference).getPath() : reference.getPath();
		} catch (IllegalArgumentException e) { return reference.toString(); }
	}

	static BufferedImage readPicture(File source) throws IOException {
		BufferedImage image = ImageIO.read(source);
		if (image == null && source.length() < (256L << 20)) {
			// WebP and Photoshop pictures (ImageIO reads neither)
			byte[] data = java.nio.file.Files.readAllBytes(source.toPath());
			HzImage other = ObjReader.picture(data);
			if (other != null) {
				image = new BufferedImage(other.width, other.height, BufferedImage.TYPE_INT_ARGB);
				image.setRGB(0, 0, other.width, other.height, other.argb, 0, other.width);
			}
		}
		if (image == null) image = PictureFile.loadPbm(source.getPath());
		if (image == null) image = PictureFile.loadPICT(source.getPath());
		if (image == null) throw new IOException("Unsupported image: " + source.getName());
		return image;
	}
}
