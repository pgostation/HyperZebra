import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.List;
import java.util.Locale;
import java.util.Map;

/**
 * A web request as a script asks for it: post … to URL … [with headers …], get URL … with headers …, start task "fetchURL" with …
 * [sending …] [using …] [with headers …]. Its method, its headers (checked here, so that the desktop's HttpClient and the
 * browser's fetch take the same ones) and the bytes of its data. It is made on the script thread and never changes.
 *
 * <p>The data as bytes mirrors how an answer is read (ScriptTasks.decode): pictures, sounds, archives, application/octet-stream
 * and multipart/… are binary data (TalkBinary), anything else is text in the charset the Content-Type names, UTF-8 when it names
 * none. Text a script has already encoded (textEncode(json, "UTF-8")) goes as it is. A dictionary or an array is sent as JSON, or
 * as a form's fields when the Content-Type says so. Without a Content-Type header the data says it: JSON, binary data, else a form.
 */
final class WebRequest {
	final String method, url;
	/** {name, value}, each name once, in the order given */
	final List<String[]> headers;
	/** the data, or null when there is none */
	final byte[] body;

	private WebRequest(String method, String url, List<String[]> headers, byte[] body) {
		this.method = method; this.url = url; this.headers = headers; this.body = body;
	}

	/** What came back of a request a script waits for: the answer's text, and the error when it did not succeed (the text is then
	 *  what the server said about it, often the reason) */
	static final class Answer {
		final String text;
		final xTalkException error;
		Answer(String text, xTalkException error) { this.text = text == null ? "" : text; this.error = error; }
	}

	/** Reads a page, as get URL does */
	static WebRequest get(String url) { return new WebRequest("GET", url, List.of(), null); }

	static final String JSON = "application/json", FORM = "application/x-www-form-urlencoded", BINARY = "application/octet-stream";

	/**
	 * method: null or empty for POST when there is data and GET when there is none. headers: lines "Name: value", or a dictionary
	 * (null or empty: none). data: null for none (empty text is data with no bytes).
	 */
	static WebRequest make(String url, String method, String headers, String data, int maxSend) throws xTalkException {
		String m = method == null ? "" : method.trim().toUpperCase(Locale.ROOT);
		if (m.isEmpty()) m = data == null ? "GET" : "POST";
		switch (m) {
			case "GET": case "POST": case "PUT": case "PATCH": case "DELETE": break;
			default: throw new xTalkException("The method of a web request is GET, POST, PUT, PATCH or DELETE: {0}", m.length() > 20 ? m.substring(0, 20) + "…" : m);
		}
		if (m.equals("GET") && data != null) throw new xTalkException("A GET request sends no data: use POST or PUT");
		List<String[]> list = headers(headers);
		byte[] body = null;
		if (data != null) {
			String type = header(list, "Content-Type");
			if (TalkClosure.isToken(data)) throw TalkClosure.asText();
			if (TalkCollection.isCollection(data)) {
				if (type != null && mediaType(type).equals(FORM)) data = formFields(data);
				else {
					data = TalkJson.write(data, "", false);
					if (type == null) type = JSON;
				}
			}
			if (data.length() > maxSend) throw tooLarge(maxSend);
			if (type == null) type = isJson(data) ? JSON : isBinary(data) ? BINARY : FORM;
			if (header(list, "Content-Type") == null) list.add(new String[] {"Content-Type", type});
			body = bytes(data, type);
			if (body.length > maxSend) throw tooLarge(maxSend);
		}
		return new WebRequest(m, url, java.util.Collections.unmodifiableList(list), body);
	}

	private static xTalkException tooLarge(int maxSend) { return new xTalkException("The data to send is too large ({0} bytes at most)", maxSend); }

	// ---------------------------------------------------------------- headers

	/** Names that belong to the connection: the HTTP client makes them from the request itself (a browser refuses them too).
	 *  Accept-Encoding among them: a compressed answer would not be read */
	private static final java.util.Set<String> OWN = java.util.Set.of("host", "content-length", "connection", "transfer-encoding",
		"upgrade", "expect", "te", "trailer", "keep-alive", "proxy-connection", "accept-encoding");

	/** The headers of a script; its errors name a header or a line and never a value (a key or a password may be one) */
	private static List<String[]> headers(String given) throws xTalkException {
		List<String[]> list = new ArrayList<>();
		if (given == null || given.isEmpty()) return list;
		if (TalkCollection.isCollection(given)) {
			TalkCollection c = TalkCollection.decode(given);
			if (c.isArray()) {
				int n = 0;
				for (String line : c.arrayItems()) line(list, line, ++n);
			}
			else for (Map.Entry<String,String> e : c.dictionaryEntries().entrySet()) put(list, e.getKey(), e.getValue());
			return list;
		}
		int n = 0;
		for (String line : given.replace("\r\n", "\n").replace("\n\r", "\n").replace('\r', '\n').split("\n", -1)) line(list, line, ++n);
		return list;
	}

	private static void line(List<String[]> list, String line, int n) throws xTalkException {
		if (line.trim().isEmpty()) return;
		int colon = line.indexOf(':');
		if (colon <= 0) throw new xTalkException("Line {0} of the headers is not a name and a value (Name: value)", n);
		put(list, line.substring(0, colon), line.substring(colon + 1));
	}

	private static void put(List<String[]> list, String name, String value) throws xTalkException {
		name = name.trim();
		value = value == null ? "" : value.trim();
		boolean token = !name.isEmpty() && name.length() <= 200;
		for (int i = 0; token && i < name.length(); i++) {
			char c = name.charAt(i);
			token = c > ' ' && c < 127 && "()<>@,;:\\\"/[]?={}".indexOf(c) < 0;
		}
		if (!token) throw new xTalkException("This is not the name of a header: {0}", name.length() > 40 ? name.substring(0, 40) + "…" : name);
		if (OWN.contains(name.toLowerCase(Locale.ROOT))) throw new xTalkException("HyperZebra sets the header {0} itself", name);
		for (int i = 0; i < value.length(); i++) {
			char c = value.charAt(i);
			if ((c < ' ' && c != '\t') || c >= 127) throw new xTalkException("The header {0} can hold only plain ASCII characters on one line", name);
		}
		for (int i = 0; i < list.size(); i++) if (list.get(i)[0].equalsIgnoreCase(name)) { list.set(i, new String[] {name, value}); return; }
		list.add(new String[] {name, value});
	}

	/** The value of a header, or null */
	String header(String name) { return header(headers, name); }
	private static String header(List<String[]> list, String name) {
		for (String[] h : list) if (h[0].equalsIgnoreCase(name)) return h[1];
		return null;
	}

	/** The headers as lines "Name: value" (what the browser's page is given) */
	String headerLines() {
		StringBuilder b = new StringBuilder();
		for (String[] h : headers) { if (b.length() > 0) b.append('\n'); b.append(h[0]).append(": ").append(h[1]); }
		return b.toString();
	}

	// ---------------------------------------------------------------- a redirect

	/**
	 * The request to send on to the address a redirect names, as browsers do: after 303, and after 301 and 302 to a POST, a GET
	 * without the data; after 307 and 308 the same again. Another server gets none of the headers that may hold a key (only what
	 * says how to read the data and the answer).
	 */
	WebRequest redirected(int status, String to, boolean sameServer) {
		boolean asGet = status == 303 ? !method.equals("GET") : (status == 301 || status == 302) && method.equals("POST");
		List<String[]> kept = new ArrayList<>();
		for (String[] h : headers) {
			String n = h[0].toLowerCase(Locale.ROOT);
			if (asGet && n.startsWith("content-")) continue;
			if (!sameServer && !n.equals("accept") && !n.equals("accept-language") && !n.equals("content-type") && !n.equals("content-language")) continue;
			kept.add(h);
		}
		return new WebRequest(asGet ? "GET" : method, to, kept, asGet ? null : body);
	}

	// ---------------------------------------------------------------- the data

	static String mediaType(String contentType) { return contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT); }

	/** Content types whose bytes are no text (ScriptTasks.decode reads the same ones as binary data); multipart's parts are made
	 *  by the script, with files among them */
	private static boolean binaryType(String contentType) {
		if (contentType.toLowerCase(Locale.ROOT).contains("charset=")) return false;
		String t = mediaType(contentType);
		return t.startsWith("image/") || t.startsWith("audio/") || t.startsWith("video/") || t.startsWith("multipart/") || t.equals(BINARY) ||
			t.equals("application/zip") || t.equals("application/gzip") || t.equals("application/x-gzip") || t.equals("application/pdf");
	}

	private static byte[] bytes(String data, String contentType) throws xTalkException {
		if (binaryType(contentType)) return TalkBinary.bytes(data);
		Charset charset = StandardCharsets.UTF_8;
		for (String parameter : contentType.split(";")) {
			String part = parameter.trim();
			if (!part.toLowerCase(Locale.ROOT).startsWith("charset=")) continue;
			String name = part.substring(8).trim().replace("\"", "");
			charset = Platform.get().optionalCharset(name);
			if (charset == null) throw new xTalkException("Unknown character encoding: {0}", name);
		}
		byte[] encoded = encodedAlready(data);
		return encoded != null ? encoded : data.getBytes(charset);
	}

	/** The bytes of data that textEncode made (one character a byte, and together they are UTF-8 past ASCII), or null for text */
	private static byte[] encodedAlready(String data) {
		boolean past = false;
		for (int i = 0; i < data.length(); i++) {
			char c = data.charAt(i);
			if (c > 0xFF) return null;
			if (c >= 0x80) past = true;
		}
		if (!past) return null;
		byte[] b = TalkBinary.bytes(data);
		try {
			StandardCharsets.UTF_8.newDecoder().onMalformedInput(CodingErrorAction.REPORT).onUnmappableCharacter(CodingErrorAction.REPORT).decode(ByteBuffer.wrap(b));
			return b;
		} catch (CharacterCodingException e) { return null; }
	}

	private static boolean isJson(String data) {
		int i = 0;
		while (i < data.length() && Character.isWhitespace(data.charAt(i))) i++;
		if (i == data.length() || (data.charAt(i) != '{' && data.charAt(i) != '[')) return false;
		try { TalkJson.parse(data); return true; }
		catch (xTalkException e) { return false; }
	}

	/** Control characters no text has */
	private static boolean isBinary(String data) {
		for (int i = 0; i < data.length(); i++) {
			char c = data.charAt(i);
			if (c < ' ' && c != '\t' && c != '\n' && c != '\r' && c != '\f') return true;
		}
		return false;
	}

	/** name=value&… of a dictionary */
	private static String formFields(String collection) throws xTalkException {
		TalkCollection c = TalkCollection.decode(collection);
		if (c.isArray()) throw new xTalkException("A form's fields are a dictionary: {name: value}");
		StringBuilder b = new StringBuilder();
		for (Map.Entry<String,String> e : c.dictionaryEntries().entrySet()) {
			String v = e.getValue() == null ? "" : e.getValue();
			if (TalkCollection.isCollection(v)) v = TalkJson.write(v, "", false);
			if (b.length() > 0) b.append('&');
			b.append(java.net.URLEncoder.encode(e.getKey(), StandardCharsets.UTF_8)).append('=').append(java.net.URLEncoder.encode(v, StandardCharsets.UTF_8));
		}
		return b.toString();
	}
}
