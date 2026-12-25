import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;

/**
 * URL "file:…" and "binfile:…" (LiveCode, OpenXTalk) for get URL, put … into|after URL and URL expressions: a file as a value.
 * The same for the app and hz (ScriptWeb, which asks the Sandbox before a read and has http: too) and for the browser's
 * player (PlayerUiHost), whose files are the page's own: java.io and Platform only, as TeaVM has no java.nio.file.
 */
final class ScriptFiles {
	private ScriptFiles() {}

	/** The file of a "file:" or "binfile:" URL (LiveCode): file:/path, file:///path or a name beside the stack; null for others */
	static File file(String address) {
		String a = address.trim();
		String rest;
		if(a.regionMatches(true, 0, "binfile:", 0, 8)) rest = a.substring(8);
		else if(a.regionMatches(true, 0, "file:", 0, 5)) rest = a.substring(5);
		else return null;
		if(rest.startsWith("///")) rest = rest.substring(2);
		else if(rest.startsWith("//localhost/")) rest = rest.substring(11);
		if(rest.contains("%")) {
			try { rest = java.net.URLDecoder.decode(rest.replace("+", "%2B"), StandardCharsets.UTF_8); }
			catch(IllegalArgumentException e) { /* a name with a % of its own */ }
		}
		return new File(TTalk.resolveFilePath(rest));
	}

	static boolean isBinary(String address) { return address.trim().regionMatches(true, 0, "binfile:", 0, 8); }

	/** The bytes (binary, TalkBinary) or the text as read from file reads it. LiveCode/OpenXTalk: a file that is not there is
	 *  empty (scripts load their saved state this way and fall back to defaults); only a directory or an unreadable file is an
	 *  error. Whether the script may read it is the caller's to have asked. */
	static String read(File file, boolean binary) throws xTalkException {
		if(!file.exists()) return "";
		if(!file.isFile()) throw new xTalkException("No such file: {0}", file.getPath());
		if(file.length() > TalkBinary.MAX_BYTES) throw new xTalkException("The file is too large: {0}", file.getPath());
		byte[] b;
		try { b = Platform.get().readAllBytes(file); }
		catch(IOException e) { throw new xTalkException("Cannot read the file: {0}", e.getMessage()); }
		if(binary) return TalkBinary.string(b);
		OpenFile f = new OpenFile();
		f.sniff(file);
		String text = f.decode(b);
		if(!text.isEmpty() && text.charAt(0) == '﻿') text = text.substring(1);
		return text.replace("\r\n", "\n").replace('\r', '\n');
	}

	/** put … into|after URL "file:…"|"binfile:…" */
	static void store(String address, String value, boolean append) throws xTalkException {
		File file = file(address);
		if(file == null) throw new xTalkException("put into URL writes only file: and binfile: URLs");
		if(file.isDirectory()) throw new xTalkException("Can't create that file.");
		File parent = file.getAbsoluteFile().getParentFile();
		if(parent != null && !parent.isDirectory()) throw new xTalkException("Can't create that file.");
		UiHost host = UiHost.get();
		if(!host.allowScriptFile(file, "WRITE")) throw new xTalkException("File access was denied: {0}", file.getPath());
		boolean created = !file.exists(), binary = isBinary(address);
		byte[] b;
		if(binary) b = TalkBinary.bytes(value);
		else {
			OpenFile f = new OpenFile();
			if(!created) f.sniff(file);
			b = f.encode(value.replace("\r\n", "\n").replace("\n", f.utf8 ? f.newline : "\r"));
		}
		try(FileOutputStream out = new FileOutputStream(file, append)) { out.write(b); }
		catch(IOException e) { throw new xTalkException("Cannot write the file: {0}", e.getMessage()); }
		if(created && !binary) host.finderInfo68kMarkNewTextFile(file);
		host.scriptFileWritten(file); // (the browser's player keeps it, as after close file)
	}
}
