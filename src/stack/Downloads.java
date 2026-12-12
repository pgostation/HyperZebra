import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.io.InputStream;
import java.io.OutputStream;
import java.net.URI;
import java.net.http.HttpClient;
import java.net.http.HttpRequest;
import java.net.http.HttpResponse;
import java.security.MessageDigest;
import java.time.Duration;

/**
 * Files fetched over the network with a window that shows how far they are (TesseractInstall: Tesseract and its languages;
 * WebAotBuild: the web export's script compiler), and their SHA-256 to check them by.
 */
final class Downloads {
	private Downloads(){}

	/** What a long download says and asks while it runs (another thread: the callee hands it to the event thread). */
	interface Progress {
		/** @param fraction 0-1, or -1 when not known */
		void report(String text,double fraction);
		boolean cancelled();
	}

	private static HttpClient client(){
		return HttpClient.newBuilder().followRedirects(HttpClient.Redirect.NORMAL).connectTimeout(Duration.ofSeconds(20)).build();
	}
	private static HttpRequest request(String url){
		return HttpRequest.newBuilder(URI.create(url)).header("User-Agent","HyperZebra/"+HZ.longVersion).timeout(Duration.ofMinutes(10)).GET().build();
	}

	/** The body of a page ({@code url}), which must answer 200 */
	static String text(String url) throws IOException,InterruptedException{
		HttpResponse<String> r=client().send(request(url),HttpResponse.BodyHandlers.ofString());
		if(r.statusCode()!=200)throw new IOException("HTTP "+r.statusCode()+" "+url);
		return r.body();
	}

	/** Downloads {@code url} into {@code to}, reporting how far it is. */
	static void download(String url,File to,String what,Progress p) throws IOException{
		p.report(what,-1);
		HttpResponse<InputStream> r;
		try{r=client().send(request(url),HttpResponse.BodyHandlers.ofInputStream());}
		catch(InterruptedException e){Thread.currentThread().interrupt();throw new IOException("interrupted");}
		try(InputStream in=r.body()){
			if(r.statusCode()!=200)throw new IOException("HTTP "+r.statusCode()+" "+url);
			long total=r.headers().firstValueAsLong("Content-Length").orElse(-1),done=0;
			long shown=0;
			try(OutputStream out=new FileOutputStream(to)){
				byte[] buf=new byte[65536];
				for(int n;(n=in.read(buf))>0;){
					if(p.cancelled())break;
					out.write(buf,0,n);
					done+=n;
					if(done-shown>=256*1024){shown=done;p.report(what,total>0?(double)done/total:-1);}
				}
			}
			if(!p.cancelled()&&total>0&&done!=total)throw new IOException("incomplete download "+url);
		}
		if(p.cancelled())to.delete();
	}

	static String sha256(File f) throws IOException{
		try(InputStream in=new java.io.FileInputStream(f)){
			MessageDigest md=MessageDigest.getInstance("SHA-256");
			byte[] buf=new byte[65536];
			for(int n;(n=in.read(buf))>0;)md.update(buf,0,n);
			StringBuilder b=new StringBuilder();
			for(byte x:md.digest())b.append(String.format("%02x",x&0xff));
			return b.toString();
		}catch(java.security.NoSuchAlgorithmException e){throw new IOException(e);}
	}
}
