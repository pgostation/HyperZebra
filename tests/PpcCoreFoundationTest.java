/**
 * CoreFoundation for PowerPC programs (PpcCoreFoundation) called as a Carbon program calls it: strings (CFSTR constants,
 * encodings, searching, mutation, formats with %@), numbers, booleans, data, arrays and dictionaries with CF's own and with
 * no callbacks, sets and bags, dates and Gregorian conversions, time zones, URLs (file URLs of host files, path styles,
 * components), the main bundle, preferences written to the Preferences folder and read back, XML property lists, character
 * sets and UUIDs. Headless.
 */
public class PpcCoreFoundationTest {
	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("CoreFoundation",h->{strings(h);scalars(h);collections(h);time(h);urls(h);bundlesAndPreferences(h);propertyLists(h);characterSets(h);});
		System.exit(0);
	}

	static void strings(PpcCarbonHarness h) throws Exception {
		int a=h.call("__CFStringMakeConstantString",h.cstr("hello")),b=h.call("__CFStringMakeConstantString",h.cstr("hello"));
		h.eq("CFSTR is uniqued",a,b);
		h.check("CFSTR is a string",h.call("CFGetTypeID",a)==h.call("CFStringGetTypeID"));
		h.call("CFRelease",a);h.eq("constant survives release","hello",h.text(a));
		int m=h.call("CFStringCreateMutableCopy",0,0,a);
		h.call("CFStringAppendCString",m,h.cstr(", world"),0);
		h.eq("append","hello, world",h.text(m));
		int range=h.alloc(8);
		h.eq("find","1",String.valueOf(h.call("CFStringFindWithOptions",m,h.cfstr("WORLD"),0,12,1,range)));
		h.eq("find location",7,h.readLong(range));
		int found=h.alloc(8);h.call("CFStringFind",found,m,h.cfstr("lo"),0);h.eq("CFStringFind (range by value)",3,h.readLong(found));
		h.call("CFStringReplace",m,0,5,h.cfstr("HELLO"));h.eq("replace","HELLO, world",h.text(m));
		h.call("CFStringLowercase",m,0);h.eq("lowercase","hello, world",h.text(m));
		h.eq("compare case-insensitive",0,h.call("CFStringCompare",h.cfstr("abc"),h.cfstr("ABC"),1));
		h.eq("compare numerically",-1,h.call("CFStringCompare",h.cfstr("file9"),h.cfstr("file10"),64));
		h.eq("int value",42,h.call("CFStringGetIntValue",h.cfstr("  42abc")));
		// formats: %@ describes objects, the rest is printf
		int n=h.alloc(4);h.memory.writeLong(n,7);int num=h.call("CFNumberCreate",0,3,n);
		int f=h.call("CFStringCreateWithFormat",0,0,h.cfstr("%@ has %d items (%@)"),h.cfstr("box"),3,num);
		h.eq("format","box has 3 items (7)",h.text(f));
		// encodings: MacJapanese / UTF-8 round trips, C string pointers
		byte[] sjis="日本".getBytes("MS932");int p=h.alloc(sjis.length+1);h.memory.load(p,sjis);
		int j=h.call("CFStringCreateWithCString",0,p,1);h.eq("MacJapanese decode","日本",h.text(j));
		int buf=h.alloc(32);h.eq("GetCString UTF-8",1,h.call("CFStringGetCString",j,buf,32,0x08000100));
		h.eq("UTF-8 bytes","e697a5e69cac",hex(h.memory.readBytes(buf,6)));
		h.eq("GetCString to Roman fails (lossy)",0,h.call("CFStringGetCString",j,buf,32,0));
		int ptr=h.call("CFStringGetCStringPtr",h.cfstr("abc"),0);h.eq("CStringPtr","abc",h.readC(ptr));
		int parts=h.call("CFStringCreateArrayBySeparatingStrings",0,h.cfstr("a,b,,c"),h.cfstr(","));
		h.eq("separate count",4,h.call("CFArrayGetCount",parts));
		h.eq("combine","a-b--c",h.text(h.call("CFStringCreateByCombiningStrings",0,parts,h.cfstr("-"))));
		int ext=h.call("CFStringCreateExternalRepresentation",0,h.cfstr("A"),0x100,0);
		h.eq("external UTF-16 with BOM",4,h.call("CFDataGetLength",ext));
		h.eq("from external","A",h.text(h.call("CFStringCreateFromExternalRepresentation",0,ext,0x100)));
		// CFStringGetBytes: characters converted and bytes used
		int used=h.alloc(4);h.eq("GetBytes converted",3,h.call("CFStringGetBytes",h.cfstr("xyz"),0,3,0,0,0,buf,32,used));h.eq("GetBytes used",3,h.readLong(used));
	}

	static void scalars(PpcCarbonHarness h) throws Exception {
		int t=h.readLong(h.data("kCFBooleanTrue")),f=h.readLong(h.data("kCFBooleanFalse"));
		h.check("booleans differ",t!=0&&f!=0&&t!=f);h.eq("true",1,h.call("CFBooleanGetValue",t));
		int d=h.alloc(8);long bits=Double.doubleToRawLongBits(2.5);h.memory.writeLong(d,(int)(bits>>>32));h.memory.writeLong(d+4,(int)bits);
		int num=h.call("CFNumberCreate",0,13,d);int out=h.alloc(8);
		h.eq("double -> int is lossy",0,h.call("CFNumberGetValue",num,9,out));h.eq("truncated",2,h.readLong(out));
		h.eq("is float",1,h.call("CFNumberIsFloatType",num));
		int data=h.call("CFDataCreateMutable",0,0);h.call("CFDataAppendBytes",data,h.cstr("abc"),3);h.call("CFDataAppendBytes",data,h.cstr("def"),3);
		h.eq("data length",6,h.call("CFDataGetLength",data));h.eq("byte ptr","abcdef",new String(h.memory.readBytes(h.call("CFDataGetBytePtr",data),6)));
		h.call("CFDataDeleteBytes",data,1,2);h.eq("delete bytes","adef",new String(h.memory.readBytes(h.call("CFDataGetBytePtr",data),4)));
		h.eq("retain count",1,h.call("CFGetRetainCount",data));h.call("CFRetain",data);h.eq("retained",2,h.call("CFGetRetainCount",data));
	}

	static void collections(PpcCarbonHarness h) throws Exception {
		int cb=h.data("kCFTypeArrayCallBacks");
		int s=h.cfstr("item");
		int a=h.call("CFArrayCreateMutable",0,0,cb);
		h.call("CFArrayAppendValue",a,s);h.eq("array retains its values",2,h.call("CFGetRetainCount",s));
		h.call("CFArrayAppendValue",a,h.cfstr("b"));h.call("CFArrayAppendValue",a,h.cfstr("a"));
		h.eq("contains (CFEqual)",1,h.call("CFArrayContainsValue",a,0,3,h.cfstr("a")));
		h.call("CFArraySortValues",a,0,3,h.tvector("CFStringCompare"),0);
		h.eq("sorted","(a, b, item)",h.text(h.call("CFCopyDescription",a)));
		h.call("CFRelease",a);h.eq("released with the array",1,h.call("CFGetRetainCount",s));
		int raw=h.call("CFArrayCreateMutable",0,0,0);h.call("CFArrayAppendValue",raw,0x1234);h.eq("no callbacks: plain pointers",0x1234,h.call("CFArrayGetValueAtIndex",raw,0));
		// dictionaries: CF keys compare by value
		int d=h.call("CFDictionaryCreateMutable",0,0,h.data("kCFTypeDictionaryKeyCallBacks"),h.data("kCFTypeDictionaryValueCallBacks"));
		h.call("CFDictionarySetValue",d,h.cfstr("k1"),h.cfstr("v1"));h.call("CFDictionarySetValue",d,h.cfstr("k2"),h.cfstr("v2"));
		h.call("CFDictionarySetValue",d,h.cfstr("k1"),h.cfstr("v1b"));
		h.eq("dict count",2,h.call("CFDictionaryGetCount",d));h.eq("dict get","v1b",h.text(h.call("CFDictionaryGetValue",d,h.cfstr("k1"))));
		h.call("CFDictionaryAddValue",d,h.cfstr("k2"),h.cfstr("ignored"));h.eq("add keeps","v2",h.text(h.call("CFDictionaryGetValue",d,h.cfstr("k2"))));
		h.call("CFDictionaryRemoveValue",d,h.cfstr("k2"));h.eq("removed",0,h.call("CFDictionaryContainsKey",d,h.cfstr("k2")));
		int copy=h.call("CFDictionaryCreateCopy",0,d);h.eq("copy equal",1,h.call("CFEqual",copy,d));
		// sets and bags
		int set=h.call("CFSetCreateMutable",0,0,h.data("kCFTypeSetCallBacks"));h.call("CFSetAddValue",set,h.cfstr("x"));h.call("CFSetAddValue",set,h.cfstr("x"));h.eq("set count",1,h.call("CFSetGetCount",set));
		int bag=h.call("CFBagCreateMutable",0,0,h.data("kCFTypeBagCallBacks"));h.call("CFBagAddValue",bag,h.cfstr("x"));h.call("CFBagAddValue",bag,h.cfstr("x"));h.eq("bag count",2,h.call("CFBagGetCountOfValue",bag,h.cfstr("x")));
	}

	static void time(PpcCarbonHarness h) throws Exception {
		h.call("CFAbsoluteTimeGetCurrent");double now=h.lastDouble();
		h.check("now after 2020",now>600000000);
		int gmt=h.call("CFTimeZoneCreateWithTimeIntervalFromGMT",new int[]{0,0,0},new double[]{0});
		// 2001-01-02 03:04:05 GMT = 86400 + 3*3600 + 4*60 + 5
		long sec=Double.doubleToRawLongBits(5.0);
		h.call("CFGregorianDateGetAbsoluteTime",2001,(1<<24)|(2<<16)|(3<<8)|4,(int)(sec>>>32),(int)sec,gmt);
		h.eq("gregorian -> absolute",86400+3*3600+4*60+5,(long)h.lastDouble());
		int g=h.alloc(16);h.call("CFAbsoluteTimeGetGregorianDate",new int[]{g,0,0,gmt},new double[]{86400.0*31});
		h.eq("absolute -> gregorian month",2,h.readByte(g+4));h.eq("day",1,h.readByte(g+5));
		h.eq("day of week (2001-01-01 was a Monday)",1,h.call("CFAbsoluteTimeGetDayOfWeek",new int[]{0,0,gmt},new double[]{0}));
		int date=h.call("CFDateCreate",new int[]{0,0,0},new double[]{100.5});h.call("CFDateGetAbsoluteTime",date);h.check("date",h.lastDouble()==100.5);
	}

	static void urls(PpcCarbonHarness h) throws Exception {
		int u=h.call("CFURLCreateWithString",0,h.cfstr("http://user:pw@example.com:8080/a/b.txt?q=1#frag"),0);
		h.eq("host","example.com",h.text(h.call("CFURLCopyHostName",u)));h.eq("port",8080,h.call("CFURLGetPortNumber",u));
		h.eq("path","/a/b.txt",h.text(h.call("CFURLCopyPath",u)));h.eq("query","q=1",h.text(h.call("CFURLCopyQueryString",u,0)));
		h.eq("extension","txt",h.text(h.call("CFURLCopyPathExtension",u)));h.eq("last","b.txt",h.text(h.call("CFURLCopyLastPathComponent",u)));
		int rel=h.call("CFURLCreateWithString",0,h.cfstr("../c"),u);h.eq("relative","http://user:pw@example.com:8080/c",h.text(h.call("CFCopyDescription",rel)));
		int hfs=h.call("CFURLCreateWithFileSystemPath",0,h.cfstr("Some Disk:Folder:File"),1,0);
		h.eq("HFS path to URL","file://localhost/Some%20Disk/Folder/File",h.text(h.call("CFURLGetString",hfs)));
		h.eq("back to HFS","Some Disk:Folder:File",h.text(h.call("CFURLCopyFileSystemPath",hfs,1)));
		h.eq("POSIX","/Some Disk/Folder/File",h.text(h.call("CFURLCopyFileSystemPath",hfs,0)));
		// a real host file: the application's own file through its URL and an FSRef
		int main=h.call("CFBundleGetMainBundle");int bu=h.call("CFBundleCopyBundleURL",main);
		int props=h.alloc(4),err=h.alloc(4);
		h.eq("bundle folder exists",1,h.call("CFURLCreateDataAndPropertiesFromResource",0,bu,0,props,0,err));
		int exists=h.call("CFDictionaryGetValue",h.readLong(props),h.cfstr("kCFURLFileExists"));h.eq("kCFURLFileExists",1,h.call("CFBooleanGetValue",exists));
		int ref=h.alloc(80);h.eq("CFURLGetFSRef",1,h.call("CFURLGetFSRef",bu,ref));
		int back=h.call("CFURLCreateFromFSRef",0,ref);h.eq("FSRef round trip",1,h.call("CFEqual",back,bu));
	}

	static void bundlesAndPreferences(PpcCarbonHarness h) throws Exception {
		int main=h.call("CFBundleGetMainBundle");h.check("main bundle",main!=0&&h.call("CFGetTypeID",main)==h.call("CFBundleGetTypeID"));
		h.check("info dictionary",h.call("CFBundleGetInfoDictionary",main)!=0);
		h.eq("localized string falls back to the key","Hello",h.text(h.call("CFBundleCopyLocalizedString",main,h.cfstr("Hello"),0,0)));
		int app=h.readLong(h.data("kCFPreferencesCurrentApplication"));
		int key=h.cfstr("HZTestKey");int v=h.alloc(4);h.memory.writeLong(v,1234);int num=h.call("CFNumberCreate",0,3,v);
		h.call("CFPreferencesSetAppValue",key,num,app);h.eq("synchronize",1,h.call("CFPreferencesAppSynchronize",app));
		int ok=h.alloc(1);h.eq("integer value",1234,h.call("CFPreferencesGetAppIntegerValue",key,app,ok));h.eq("valid",1,h.readByte(ok));
		h.call("CFPreferencesSetAppValue",key,0,app);h.call("CFPreferencesAppSynchronize",app);h.eq("removed",0,h.call("CFPreferencesCopyAppValue",key,app));
	}

	static void propertyLists(PpcCarbonHarness h) throws Exception {
		String xml="<?xml version=\"1.0\" encoding=\"UTF-8\"?><!DOCTYPE plist PUBLIC \"-//Apple Computer//DTD PLIST 1.0//EN\" \"http://www.apple.com/DTDs/PropertyList-1.0.dtd\">"
			+"<plist version=\"1.0\"><dict><key>name</key><string>Zebra</string><key>n</key><integer>3</integer><key>list</key><array><true/><real>1.5</real></array></dict></plist>";
		byte[] b=xml.getBytes("UTF-8");int p=h.alloc(b.length);h.memory.load(p,b);int data=h.call("CFDataCreate",0,p,b.length);
		int err=h.alloc(4);int pl=h.call("CFPropertyListCreateFromXMLData",0,data,0,err);
		h.check("parsed",pl!=0);h.eq("name","Zebra",h.text(h.call("CFDictionaryGetValue",pl,h.cfstr("name"))));
		int list=h.call("CFDictionaryGetValue",pl,h.cfstr("list"));h.eq("array count",2,h.call("CFArrayGetCount",list));
		int again=h.call("CFPropertyListCreateXMLData",0,pl);int pl2=h.call("CFPropertyListCreateFromXMLData",0,again,0,err);
		h.eq("XML round trip equal",1,h.call("CFEqual",pl,pl2));
		byte[] old="{ a = \"x y\"; b = ( 1, 2 ); }".getBytes("UTF-8");int q=h.alloc(old.length);h.memory.load(q,old);
		int ascii=h.call("CFPropertyListCreateFromXMLData",0,h.call("CFDataCreate",0,q,old.length),0,err);
		h.eq("old-style plist","x y",h.text(h.call("CFDictionaryGetValue",ascii,h.cfstr("a"))));
	}

	static void characterSets(PpcCarbonHarness h) throws Exception {
		int ws=h.call("CFCharacterSetGetPredefined",3);h.eq("space is white",1,h.call("CFCharacterSetIsCharacterMember",ws,' '));h.eq("x is not",0,h.call("CFCharacterSetIsCharacterMember",ws,'x'));
		int m=h.call("CFCharacterSetCreateMutable",0);h.call("CFCharacterSetAddCharactersInString",m,h.cfstr("aeiou"));
		int r=h.alloc(8);h.eq("find from set",1,h.call("CFStringFindCharacterFromSet",h.cfstr("xyzzyo"),m,0,6,0,r));h.eq("found at",5,h.readLong(r));
		int u1=h.call("CFUUIDCreateFromString",0,h.cfstr("12345678-1234-1234-1234-123456789ABC"));
		h.eq("UUID string","12345678-1234-1234-1234-123456789ABC",h.text(h.call("CFUUIDCreateString",0,u1)));
		h.eq("UUIDs uniqued",u1,h.call("CFUUIDCreateFromString",0,h.cfstr("12345678-1234-1234-1234-123456789abc")));
	}

	static String hex(byte[] b){StringBuilder sb=new StringBuilder();for(byte x:b)sb.append(String.format("%02x",x&0xff));return sb.toString();}
}
