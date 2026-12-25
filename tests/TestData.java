import java.io.File;

/**
 * Files the tests carry with them (tests/data): fixtures made for the tests, so no test reads anything outside the
 * project. Found from the project folder the tests run in (test.sh and test.ps1 run them there), or from
 * -Dhz.test.data=DIR.
 */
final class TestData {
	private TestData(){}

	/** The tests/data folder. */
	static File dir(){
		String override=System.getProperty("hz.test.data");
		if(override!=null&&!override.isBlank())return new File(override);
		return new File("tests","data");
	}

	/** A file or folder under tests/data ("/"-separated path); fails when it is missing, since the tests ship it. */
	static File file(String path){
		File f=new File(dir(),path.replace('/',File.separatorChar));
		if(!f.exists())throw new AssertionError("test fixture missing: "+f.getAbsolutePath()+" (run the tests from the HyperZebra folder)");
		return f;
	}
}
