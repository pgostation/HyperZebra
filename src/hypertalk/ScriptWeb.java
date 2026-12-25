import java.io.ByteArrayOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.net.URI;
import java.net.URISyntaxException;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.nio.ByteBuffer;
import java.nio.charset.CharacterCodingException;
import java.nio.charset.Charset;
import java.nio.charset.CodingErrorAction;
import java.nio.charset.StandardCharsets;
import java.time.Duration;
import java.util.Locale;

/** URL "http(s)://…", "file:…" and "binfile:…" for the HyperTalk get URL / put URL commands and URL expressions. */
final class ScriptWeb {
	private static final int MAX_BYTES = 16 * 1024 * 1024;
	private static final int MAX_REDIRECTS = 5;
	private static final HttpClient CLIENT = HttpClient.newBuilder()
		.connectTimeout(Duration.ofSeconds(10))
		.followRedirects(HttpClient.Redirect.NEVER)
		.build();

	private ScriptWeb() {}

	/** put … into|after URL "file:…"|"binfile:…" */
	static void store(String address, String value, boolean append) throws xTalkException { ScriptFiles.store(address, value, append); }

	static String fetch(String address) throws xTalkException {
		java.io.File local = ScriptFiles.file(address);
		if(local != null) {
			if(local.isFile() && !Sandbox.allowFile(local, Sandbox.Access.READ, Sandbox.scriptRequester())) throw new xTalkException("File access was denied: {0}", local.getPath());
			return ScriptFiles.read(local, ScriptFiles.isBinary(address));
		}
		try {
			Body body = send(WebRequest.get(address), Sandbox.scriptRequester(), MAX_BYTES, Duration.ofSeconds(30), null);
			return decode(body.bytes, body.contentType);
		}catch(ScriptTasks.Failure f) {
			throw f.error;
		}
	}

	/** post … to URL … and get URL … with headers …: the script waits for the answer. A host the user refuses is an error at once
	 *  (as get URL has it); anything else that goes wrong comes back in the answer. */
	static WebRequest.Answer request(WebRequest request) throws xTalkException {
		try {
			Body body = send(request, Sandbox.scriptRequester(), MAX_BYTES, Duration.ofMillis(ScriptTasks.timeoutMillis(request)), null);
			return new WebRequest.Answer(ScriptTasks.decode(body.bytes, body.contentType), null);
		}catch(ScriptTasks.Failure f) {
			if(f.code.equals(ScriptTasks.PERMISSION_DENIED) || Thread.currentThread().isInterrupted()) throw f.error; //(stopped with Command-period)
			return new WebRequest.Answer(f.body, f.error);
		}
	}

	/** A response's bytes and its Content-Type */
	static final class Body {
		final byte[] bytes; final String contentType;
		Body(byte[] bytes, String contentType) { this.bytes = bytes; this.contentType = contentType; }
	}

	/**
	 * Sends a request to an http(s) URL, following up to 5 redirects (WebRequest.redirected says what goes on to each); each host
	 * (the redirects' too) must be allowed for the requester (Sandbox). The failure's code is taskFailed's (ScriptTasks), its error
	 * get URL's. work: a task's (null: the script waits), whose cancel stops it at the next piece of the body.
	 */
	static Body send(WebRequest ask, String requester, int maxBytes, Duration timeout, ScriptTasks.Work work) throws ScriptTasks.Failure {
		URI uri;
		try { uri = new URI(ask.url.trim()); }
		catch(NullPointerException | URISyntaxException e) { throw new ScriptTasks.Failure(ScriptTasks.NETWORK_ERROR, new xTalkException("Invalid URL")); }
		for(int redirects=0; redirects<=MAX_REDIRECTS; redirects++) {
			try { validate(uri); }
			catch(xTalkException e) { throw new ScriptTasks.Failure(ScriptTasks.NETWORK_ERROR, e); }
			int port=uri.getPort();
			if(port<0) port=uri.getScheme().equalsIgnoreCase("https") ? 443 : 80;
			if(!Sandbox.allowNetwork(requester, Sandbox.NET_CONNECT, uri.getHost(), port))
				throw new ScriptTasks.Failure(ScriptTasks.PERMISSION_DENIED, new xTalkException("URL access was denied: {0}", uri.getHost()));
			try {
				HttpRequest.Builder request=HttpRequest.newBuilder(uri).timeout(timeout);
				if(ask.header("Accept")==null) request.header("Accept", "text/plain, application/json, */*");
				for(String[] h:ask.headers) request.header(h[0], h[1]);
				if(ask.method.equals("GET")) request.GET();
				else {
					request.method(ask.method, ask.body==null ? HttpRequest.BodyPublishers.noBody() : HttpRequest.BodyPublishers.ofByteArray(ask.body));
					//(without TLS the client asks to go on in HTTP/2 with the data: small servers answer that with an error)
					if(uri.getScheme().equalsIgnoreCase("http")) request.version(HttpClient.Version.HTTP_1_1);
				}
				HttpResponse<InputStream> response=CLIENT.send(request.build(), HttpResponse.BodyHandlers.ofInputStream());
				try(InputStream body=response.body()) {
					int status=response.statusCode();
					if(status==301 || status==302 || status==303 || status==307 || status==308) {
						String location=response.headers().firstValue("Location").orElse(null);
						if(location==null) throw new ScriptTasks.Failure(ScriptTasks.HTTP_ERROR, new xTalkException("Missing redirect destination (HTTP {0})", status));
						if(redirects==MAX_REDIRECTS) throw new ScriptTasks.Failure(ScriptTasks.HTTP_ERROR, new xTalkException("Too many redirects"));
						URI next=uri.resolve(location);
						ask=ask.redirected(status, next.toString(), sameServer(uri, next));
						//(data that was to go encrypted does not go on in the open)
						if(ask.body!=null && "https".equalsIgnoreCase(uri.getScheme()) && "http".equalsIgnoreCase(next.getScheme()))
							throw new ScriptTasks.Failure(ScriptTasks.HTTP_ERROR, new xTalkException("The server sends the data on to an address without encryption: {0}", next.getHost()));
						uri=next;
						continue;
					}
					boolean ok=status>=200 && status<300;
					ByteArrayOutputStream bytes=new ByteArrayOutputStream();
					byte[] buffer=new byte[8192];
					for(int count; (count=body.read(buffer))!=-1;) {
						if(work!=null && work.cancelled) throw new InterruptedException();
						if((long)bytes.size()+count>maxBytes && !ok) { bytes.reset(); break; } //(the error is what counts)
						if((long)bytes.size()+count>maxBytes)
							throw new ScriptTasks.Failure(ScriptTasks.TOO_LARGE, maxBytes==MAX_BYTES ? new xTalkException("URL content is too large (16 MB limit)") : new xTalkException("URL content is too large ({0} bytes at most)", maxBytes)); //(ScriptTasks.tooLargeText)
						bytes.write(buffer, 0, count);
					}
					String type=response.headers().firstValue("Content-Type").orElse("");
					if(!ok) throw new ScriptTasks.Failure(ScriptTasks.HTTP_ERROR, new xTalkException("Could not fetch URL (HTTP {0})", status),
						ScriptTasks.errorBody(bytes.toByteArray(), type));
					return new Body(bytes.toByteArray(), type);
				}
			}catch(InterruptedException e) {
				Thread.currentThread().interrupt();
				throw new ScriptTasks.Failure(ScriptTasks.NETWORK_ERROR, new xTalkException("Fetching URL was interrupted"));
			}catch(java.net.http.HttpTimeoutException e) {
				throw new ScriptTasks.Failure(ScriptTasks.TIMEOUT, new xTalkException("Could not fetch URL: {0}", e.getMessage()));
			}catch(IOException | IllegalArgumentException e) {
				throw new ScriptTasks.Failure(ScriptTasks.NETWORK_ERROR, new xTalkException("Could not fetch URL: {0}", e.getMessage()));
			}
		}
		throw new ScriptTasks.Failure(ScriptTasks.HTTP_ERROR, new xTalkException("Too many redirects"));
	}

	/**
	 * start task "fetchURL" on the desktop: each fetch on a thread of its own (ScriptTasks keeps how many run), the
	 * requester the stack that started it (taken on the script thread, when the task starts). The time limit covers the
	 * whole fetch: when it is up the thread is interrupted (a read of the body stops) and the task fails with timeout.
	 */
	static final ScriptTasks.Backend TASKS = new ScriptTasks.Backend() {
		private final java.util.concurrent.ExecutorService threads = java.util.concurrent.Executors.newCachedThreadPool(r -> {
			Thread t = new Thread(r, "HyperTalk task");
			t.setDaemon(true);
			return t;
		});
		private final java.util.concurrent.ScheduledExecutorService clock = java.util.concurrent.Executors.newSingleThreadScheduledExecutor(r -> {
			Thread t = new Thread(r, "HyperTalk task clock");
			t.setDaemon(true);
			return t;
		});

		@Override public void start(ScriptTasks.Work work) {
			if(work.function != null) {
				// start task function: on a thread of its own, the module (TalkWasmJvm) or the interpreter (TaskFunction.runHere)
				work.handle = threads.submit(() -> {
					ScriptTasks.Outcome outcome;
					try { outcome = work.function.runHere(work.numbers, work, code -> work.running = code); }
					catch(RuntimeException | StackOverflowError e) { outcome = ScriptTasks.Outcome.failed(TaskFunction.COMPUTATION_ERROR, String.valueOf(e)); }
					if(outcome != null && !work.cancelled) ScriptTasks.report(work, outcome);
				});
				return;
			}
			String requester = Sandbox.scriptRequester();
			//(an extension's permissions go with its task: the thread that fetches asks in its name, a redirect's host too)
			StackExtensions.Loaded extension = StackExtensions.running();
			java.util.concurrent.atomic.AtomicBoolean timedOut = new java.util.concurrent.atomic.AtomicBoolean();
			Runnable fetch = () -> {
				ScriptTasks.Outcome outcome;
				try {
					Body body = send(work.request, requester, work.maxBytes, Duration.ofMillis(work.timeoutMillis), work);
					outcome = ScriptTasks.Outcome.done(ScriptTasks.decode(body.bytes, body.contentType));
				}catch(ScriptTasks.Failure f) {
					outcome = timedOut.get() ? ScriptTasks.Outcome.failed(ScriptTasks.TIMEOUT, ScriptTasks.timeoutText(work.timeoutMillis))
						: ScriptTasks.Outcome.failed(f.code, f.getMessage(), f.body);
				}catch(RuntimeException e) {
					outcome = ScriptTasks.Outcome.failed(ScriptTasks.NETWORK_ERROR, String.valueOf(e));
				}
				if(!work.cancelled) ScriptTasks.report(work, outcome);
			};
			java.util.concurrent.Future<?> f = threads.submit(extension == null ? fetch
				: () -> StackExtensions.runningAs(extension, () -> { fetch.run(); return null; }));
			work.handle = f;
			clock.schedule(() -> { if(!f.isDone()) { timedOut.set(true); f.cancel(true); } }, work.timeoutMillis, java.util.concurrent.TimeUnit.MILLISECONDS);
		}

		@Override public void cancel(ScriptTasks.Work work) {
			Object code = work.running;
			if(code instanceof TalkWasm.Code) ((TalkWasm.Code)code).signal(TaskFunction.CANCEL, 1); // (the module stops within 65536 steps)
			Object h = work.handle;
			if(h instanceof java.util.concurrent.Future) ((java.util.concurrent.Future<?>)h).cancel(true);
		}
	};

	private static boolean sameServer(URI a, URI b) {
		return a.getScheme().equalsIgnoreCase(b.getScheme()) && a.getHost()!=null && a.getHost().equalsIgnoreCase(b.getHost()) && a.getPort()==b.getPort();
	}

	private static void validate(URI uri) throws xTalkException {
		String scheme=uri.getScheme();
		if(scheme==null || !(scheme.equalsIgnoreCase("http") || scheme.equalsIgnoreCase("https")) ||
				uri.getHost()==null || uri.getUserInfo()!=null)
			throw new xTalkException("An HTTP or HTTPS URL is required");
	}

	private static String decode(byte[] bytes, String contentType) throws xTalkException {
		Charset charset=StandardCharsets.UTF_8;
		for(String parameter:contentType.split(";")) {
			String part=parameter.trim();
			if(part.toLowerCase(Locale.ROOT).startsWith("charset=")) {
				String name=part.substring(8).trim().replace("\"", "");
				try { charset=Charset.forName(name); }
				catch(Exception e) { throw new xTalkException("Unknown character encoding: {0}", name); }
			}
		}
		int offset=0;
		if(bytes.length>=3 && (bytes[0]&255)==0xef && (bytes[1]&255)==0xbb && (bytes[2]&255)==0xbf) {
			charset=StandardCharsets.UTF_8;
			offset=3;
		}
		String type=contentType.split(";")[0].trim().toLowerCase(Locale.ROOT);
		boolean declaredCharset=contentType.toLowerCase(Locale.ROOT).contains("charset=");
		//pictures, sounds, archives …: the bytes as binary data (TalkBinary), as LiveCode gives them
		if(!declaredCharset && (type.startsWith("image/") || type.startsWith("audio/") || type.startsWith("video/") ||
				type.equals("application/octet-stream") || type.equals("application/zip") || type.equals("application/gzip") ||
				type.equals("application/pdf") || type.equals("application/x-gzip")))
			return TalkBinary.string(bytes);
		try {
			return charset.newDecoder()
				.onMalformedInput(CodingErrorAction.REPORT)
				.onUnmappableCharacter(CodingErrorAction.REPORT)
				.decode(ByteBuffer.wrap(bytes, offset, bytes.length-offset)).toString();
		}catch(CharacterCodingException e) {
			if(declaredCharset) throw new xTalkException("Cannot read URL content as text");
			return TalkBinary.string(bytes);//no text: the bytes
		}
	}
}
