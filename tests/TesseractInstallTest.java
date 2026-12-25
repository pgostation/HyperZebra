import java.io.ByteArrayOutputStream;
import java.io.File;
import java.io.OutputStream;
import java.net.InetSocketAddress;
import java.nio.file.Files;
import java.util.Arrays;
import java.util.Map;
import java.util.concurrent.ConcurrentHashMap;
import java.util.zip.ZipEntry;
import java.util.zip.ZipOutputStream;
import com.sun.net.httpserver.HttpServer;

/**
 * Tesseract downloaded later (TesseractInstall) and its languages (PictureOcr): languages come from a local web server
 * standing in for tessdata_fast, kept in the state folder's tessdata and removed again; a tesseract's own languages and
 * the state folder's are read together. With tesseract installed: on macOS a ZIP made of it (bin/tesseract) is
 * "downloaded", unpacked into the state folder and found first, and its languages are only the state folder's.
 */
public class TesseractInstallTest {
	static void check(boolean ok,String what){if(!ok)throw new AssertionError(what);System.out.println("ok: "+what);}

	public static void main(String[] args) throws Exception {
		try{run();}catch(Throwable t){t.printStackTrace();System.exit(1);}
		System.exit(0);
	}

	static final Downloads.Progress QUIET=new Downloads.Progress(){
		@Override public void report(String text,double fraction){}
		@Override public boolean cancelled(){return false;}
	};

	static void run() throws Exception {
		File dir=Files.createTempDirectory("hz-tesseract-install").toFile();
		System.setProperty("hz.state.dir",new File(dir,"state").getPath());

		check(TesseractInstall.languageName("jpn_vert").contains(International.t("(vertical)")),"a vertical model is named as such ("+TesseractInstall.languageName("jpn_vert")+")");
		check(!TesseractInstall.languageName("deu").equals("deu"),"a language code gets its name ("+TesseractInstall.languageName("deu")+")");
		check(TesseractInstall.availableCodes().contains("jpn")&&!TesseractInstall.availableCodes().contains("osd"),"the downloadable list has the text languages");

		Map<String,byte[]> files=new ConcurrentHashMap<String,byte[]>();
		HttpServer server=HttpServer.create(new InetSocketAddress("127.0.0.1",0),0);
		server.createContext("/",ex->{
			byte[] b=files.get(ex.getRequestURI().getPath());
			if(b==null){ex.sendResponseHeaders(404,-1);ex.close();return;}
			ex.sendResponseHeaders(200,b.length);
			try(OutputStream o=ex.getResponseBody()){o.write(b);}
		});
		server.start();
		String base="http://127.0.0.1:"+server.getAddress().getPort();
		try{
			System.setProperty("hz.tessdata.url",base+"/tessdata/");
			files.put("/tessdata/xyz.traineddata",new byte[300000]);
			check(TesseractInstall.installLanguages(Arrays.asList("xyz"),QUIET)==null,"a language downloads");
			File got=new File(PictureOcr.extraTessdata(),"xyz.traineddata");
			check(got.length()==300000&&!new File(PictureOcr.extraTessdata(),"xyz.traineddata.part").exists(),"it is kept whole in the state folder's tessdata");
			check(TesseractInstall.added().contains("xyz"),"and listed as added");
			check(TesseractInstall.installLanguages(Arrays.asList("nope"),QUIET)!=null,"a missing language is reported");
			check(!new File(PictureOcr.extraTessdata(),"nope.traineddata").exists(),"and leaves no file");
			TesseractInstall.remove("xyz");
			check(!got.exists()&&TesseractInstall.added().isEmpty(),"a language is removed");

			File system=PictureOcr.executable();
			if(system==null||!PictureOcr.modern()){TestSkip.part("no tesseract 4+ installed: reading with the added languages is not checked");return;}
			if(PictureOcr.ownLanguages().contains("eng")){
				// a language of the state folder is read with one of tesseract's own: the own one is copied beside it
				File jpnLike=new File(dir,"jpx.traineddata");
				File eng=null;
				for(String d:new String[]{"/opt/homebrew/share/tessdata","/usr/local/share/tessdata","/usr/share/tesseract-ocr/5/tessdata","/usr/share/tesseract-ocr/4.00/tessdata"})
					if(new File(d,"eng.traineddata").isFile()){eng=new File(d,"eng.traineddata");break;}
				if(eng!=null){
					Files.copy(eng.toPath(),jpnLike.toPath());
					check(TesseractInstall.addFiles(new File[]{jpnLike})==null,"a traineddata file is added");
					check(PictureOcr.languages().contains("jpx")&&PictureOcr.languages().contains("eng"),"tesseract's own languages and the added one are read together");
					java.awt.image.BufferedImage img=PictureTranslationTest.card("OPEN THE DOOR");
					java.util.List<PictureOcr.Block> blocks=PictureOcr.recognize(img,"jpx+eng");
					check(new File(PictureOcr.extraTessdata(),"eng.traineddata").isFile(),"the own language was copied beside the added one");
					check(!blocks.isEmpty()&&blocks.get(0).text().toUpperCase().contains("DOOR"),"and the picture is read with both ("+blocks+")");
					TesseractInstall.remove("jpx");TesseractInstall.remove("eng");
				}
			}

			if(!TesseractInstall.mac()){TestSkip.part("the program download is macOS's");return;}
			File built=new File("build/tesseract-mac/tesseract/bin/tesseract");
			File program=built.isFile()?built:system;
			ByteArrayOutputStream zip=new ByteArrayOutputStream();
			try(ZipOutputStream z=new ZipOutputStream(zip)){
				z.putNextEntry(new ZipEntry("tesseract/"));
				z.putNextEntry(new ZipEntry("tesseract/bin/tesseract"));z.write(Files.readAllBytes(program.toPath()));
				z.putNextEntry(new ZipEntry("tesseract/._README.txt"));z.write(new byte[3]);
				z.putNextEntry(new ZipEntry("tesseract/README.txt"));z.write("x".getBytes());
			}
			files.put("/tesseract.zip",zip.toByteArray());
			files.put("/tessdata/eng.traineddata",Files.readAllBytes(engFile().toPath()));
			files.put("/tessdata/jpn.traineddata",new byte[1000]);
			System.setProperty("hz.tesseract.url",base+"/tesseract.zip");
			String r=TesseractInstall.installProgram(QUIET);
			check(r==null,"Tesseract downloads and unpacks ("+r+")");
			File exe=TesseractInstall.executable();
			check(exe!=null&&exe.canExecute()&&!new File(TesseractInstall.folder(),"._README.txt").exists(),"into the state folder, executable, without AppleDouble files");
			PictureOcr.reset();
			check(TesseractInstall.downloaded(PictureOcr.executable()),"the downloaded tesseract is used first");
			check(PictureOcr.ownLanguages().isEmpty()&&PictureOcr.languages().contains("eng"),"its languages are the state folder's ("+PictureOcr.languages()+")");
			if(built.isFile()){
				java.util.List<PictureOcr.Block> blocks=PictureOcr.recognize(PictureTranslationTest.card("OPEN THE DOOR"),"eng");
				check(!blocks.isEmpty()&&blocks.get(0).text().toUpperCase().contains("DOOR"),"HyperZebra's build reads a picture ("+blocks+")");
			}
		}finally{
			server.stop(0);
		}
	}

	static File engFile(){
		for(String d:new String[]{"/opt/homebrew/share/tessdata","/usr/local/share/tessdata"})
			if(new File(d,"eng.traineddata").isFile())return new File(d,"eng.traineddata");
		throw new AssertionError("no eng.traineddata");
	}
}
