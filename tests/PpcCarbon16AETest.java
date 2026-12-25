import java.nio.charset.StandardCharsets;

/**
 * CarbonLib 1.6's AEHelpers and friends (PpcAppleEventHelpers) called as a PowerPC Carbon program calls them: AEBuildDesc /
 * vAEBuildDesc / AEBuildParameters / AEBuildAppleEvent building real descriptors (checked with the ordinary AE calls),
 * '@' substitutions, syntax error codes and positions, AEPrintDescToHandle text and its round trip, AEStream (plain, record,
 * event streams, nesting errors), the private AE hash tables and the OSADebugger calls (bad instance, forwarding to a component).
 */
public final class PpcCarbon16AETest {
	private PpcCarbon16AETest(){}

	static int fourcc(String s){s=(s+"    ").substring(0,4);return s.charAt(0)<<24|s.charAt(1)<<16|s.charAt(2)<<8|s.charAt(3);}
	static final int LONG=fourcc("long"),TEXT=fourcc("TEXT"),ENUM=fourcc("enum"),TYPE=fourcc("type"),NULL=fourcc("null"),WILD=fourcc("****"),RECO=fourcc("reco"),LIST=fourcc("list"),OBJ=fourcc("obj "),SHOR=fourcc("shor"),DOUB=fourcc("doub"),AEVT=fourcc("aevt"),KEYW=fourcc("keyw");
	static final int DIRECT=fourcc("----");

	/** A MacRoman C string: “ ” « » are written as the MacRoman bytes D2 D3 C7 C8. */
	static int mac(PpcCarbonHarness h,String s) throws Exception {return h.cstr(macText(s));}
	static String macText(String s){return s.replace('“','Ò').replace('”','Ó').replace('«','Ç').replace('»','È');}

	static int count(PpcCarbonHarness h,int desc) throws Exception {int n=h.alloc(4);h.eq("AECountItems",0,(short)h.call("AECountItems",desc,n));return h.readLong(n);}
	static int keyLong(PpcCarbonHarness h,int rec,String key) throws Exception {
		int type=h.alloc(4),buf=h.alloc(4),size=h.alloc(4);
		h.eq("AEGetParamPtr "+key,0,(short)h.call("AEGetParamPtr",rec,fourcc(key),LONG,type,buf,4,size));return h.readLong(buf);}
	/** {type, data} of a keyed item, as stored. */
	static Object[] keyData(PpcCarbonHarness h,int rec,String key) throws Exception {
		int type=h.alloc(4),buf=h.alloc(256),size=h.alloc(4);
		h.eq("AEGetParamPtr "+key,0,(short)h.call("AEGetParamPtr",rec,fourcc(key),WILD,type,buf,256,size));
		byte[] b=h.memory.readBytes(buf,Math.min(256,h.readLong(size)));return new Object[]{h.readLong(type),new String(b,StandardCharsets.ISO_8859_1)};}
	static Object[] nthData(PpcCarbonHarness h,int list,int i) throws Exception {
		int key=h.alloc(4),type=h.alloc(4),buf=h.alloc(256),size=h.alloc(4);
		h.eq("AEGetNthPtr "+i,0,(short)h.call("AEGetNthPtr",list,i,WILD,key,type,buf,256,size));
		byte[] b=h.memory.readBytes(buf,Math.min(256,h.readLong(size)));return new Object[]{h.readLong(type),new String(b,StandardCharsets.ISO_8859_1)};}
	static int keyDesc(PpcCarbonHarness h,int rec,String key) throws Exception {int d=h.alloc(8);h.eq("AEGetParamDesc "+key,0,(short)h.call("AEGetParamDesc",rec,fourcc(key),WILD,d));return d;}
	static String printed(PpcCarbonHarness h,int desc) throws Exception {
		int out=h.alloc(4);h.eq("AEPrintDescToHandle",0,h.call("AEPrintDescToHandle",desc,out));int hd=h.readLong(out);
		int n=h.call("GetHandleSize",hd);String s=new String(h.memory.readBytes(h.readLong(hd),n),StandardCharsets.ISO_8859_1);h.call("DisposeHandle",hd);return s;}
	static String text(int v){return new String(new char[]{(char)(v>>>24),(char)(v>>>16&255),(char)(v>>>8&255),(char)(v&255)});}

	static void build(PpcCarbonHarness h) throws Exception {
		int d=h.alloc(8),err=h.alloc(8);
		h.eq("AEBuildDesc",0,h.call("AEBuildDesc",d,err,mac(h,"{'----':obj {form:name, want:type(cfol), seld:“Disk”, from:null()}, kNum:42, kLst:[1, -2, \"ab\"], kHex:'TEXT'(«41 42»), kSh:shor(7), kDb:1.5}")));
		h.eq("record type",RECO,h.readLong(d));h.eq("items",6,count(h,d));h.eq("no error",0,h.readLong(err));
		h.eq("integer",42,keyLong(h,d,"kNum"));
		int obj=keyDesc(h,d,"----");h.eq("coerced record keeps its type",OBJ,h.readLong(obj));h.eq("obj items",4,count(h,obj));
		Object[] form=keyData(h,obj,"form");h.eq("enumerator type",ENUM,form[0]);h.eq("enumerator","name",form[1]);
		Object[] want=keyData(h,obj,"want");h.eq("type(cfol)",TYPE,want[0]);h.eq("type data","cfol",want[1]);
		Object[] seld=keyData(h,obj,"seld");h.eq("string type",TEXT,seld[0]);h.eq("string","Disk",seld[1]);
		Object[] from=keyData(h,obj,"from");h.eq("null()",NULL,from[0]);h.eq("null() empty","",from[1]);
		int list=keyDesc(h,d,"kLst");h.eq("list",LIST,h.readLong(list));h.eq("list items",3,count(h,list));
		Object[] two=nthData(h,list,2);h.eq("negative",LONG,two[0]);h.eq("-2","ÿÿÿþ",two[1]);
		h.eq("list string","ab",nthData(h,list,3)[1]);
		Object[] hex=keyData(h,d,"kHex");h.eq("hex coerced",TEXT,hex[0]);h.eq("hex data","AB",hex[1]);
		Object[] sh=keyData(h,d,"kSh");h.eq("shor",SHOR,sh[0]);h.eq("shor data","\u0000\u0007",sh[1]);
		Object[] db=keyData(h,d,"kDb");h.eq("real",DOUB,db[0]);
		// substitutions: @ (AEDesc*), long(@), 'TEXT'(@) (C string), other(@) (length, pointer), hand(@@) (Handle), doub(@) (two words)
		int src=h.alloc(8);h.call("AEBuildDesc",src,0,h.cstr("\"given\""));
		int hd=h.call("NewHandle",3);h.memory.load(h.readLong(hd),"hnd".getBytes(StandardCharsets.ISO_8859_1));
		long bits=Double.doubleToLongBits(2.5);
		int sub=h.alloc(8);
		h.eq("AEBuildDesc with @",0,h.call("AEBuildDesc",sub,err,h.cstr("[@, long(@), 'TEXT'(@), 'abcd'(@), 'hand'(@@), doub(@)]"),src,99,h.cstr("hi"),3,h.cstr("xyz"),hd,(int)(bits>>>32),(int)bits));
		h.eq("substituted items",6,count(h,sub));
		h.eq("@ copies the AEDesc","given",nthData(h,sub,1)[1]);
		Object[] l99=nthData(h,sub,2);h.eq("long(@)",LONG,l99[0]);h.eq("long(@) value","\u0000\u0000\u0000c",l99[1]);
		h.eq("'TEXT'(@)","hi",nthData(h,sub,3)[1]);
		Object[] raw=nthData(h,sub,4);h.eq("other(@) type",fourcc("abcd"),raw[0]);h.eq("other(@) length+pointer","xyz",raw[1]);
		h.eq("(@@) Handle","hnd",nthData(h,sub,5)[1]);
		int key=h.alloc(4),type=h.alloc(4),buf=h.alloc(8),size=h.alloc(4);h.call("AEGetNthPtr",sub,6,DOUB,key,type,buf,8,size);
		h.eq("doub(@)",bits,((long)h.readLong(buf)<<32)|(h.readLong(buf+4)&0xffffffffL));
		// va_list form: the arguments are words at a pointer
		int va=h.alloc(8);h.memory.writeLong(va,7);h.memory.writeLong(va+4,h.cstr("va"));
		int vd=h.alloc(8);h.eq("vAEBuildDesc",0,h.call("vAEBuildDesc",vd,0,h.cstr("{a:long(@), b:'TEXT'(@)}"),va));
		h.eq("vAEBuildDesc long",7,keyLong(h,vd,"a   "));h.eq("vAEBuildDesc string","va",keyData(h,vd,"b   ")[1]);
		for(int x:new int[]{d,src,sub,vd})h.call("AEDisposeDesc",x);
	}

	static void syntaxErrors(PpcCarbonHarness h) throws Exception {
		Object[][] cases={
			{"[1, 2",2,5},{"[1 2]",14,3},{"{abcd 1}",17,6},{"{1:2}",16,1},{"«0102»",9,0},{"TEXT(«012»)",7,5},{"TEXT(«01x2»)",6,8},
			{"- 5",4,0},{"'abc",5,0},{"\"abc",10,0},{"1 2",3,2},{"long(5 x)",13,7},{"obj [1]",18,4},{"@@",19,0},{"#",1,0},{"]",11,0},
			{"long(:)",12,5},{"{a:1 b:2}",15,5},{"",2,0},{"toolong",1,0}};
		int d=h.alloc(8),err=h.alloc(8);
		for(Object[] c:cases){
			h.memory.writeLong(d,0x12345678);h.memory.writeLong(d+4,0x12345678);
			h.eq("errAEBuildSyntaxError for "+c[0],-1740,h.call("AEBuildDesc",d,err,mac(h,(String)c[0])));
			h.eq("aeBuildSyntax code for "+c[0],(int)(Integer)c[1],h.readLong(err));h.eq("error position for "+c[0],(int)(Integer)c[2],h.readLong(err+4));
			h.eq("result cleared for "+c[0],NULL,h.readLong(d));h.eq("no Handle for "+c[0],0,h.readLong(d+4));
		}
		h.eq("NULL error record is fine",-1740,h.call("AEBuildDesc",d,0,h.cstr("[")));
	}

	static int sign(PpcCarbonHarness h) throws Exception {int p=h.alloc(4);h.memory.writeLong(p,fourcc("MACS"));return p;}

	static void events(PpcCarbonHarness h) throws Exception {
		int ev=h.alloc(8),err=h.alloc(8);
		h.eq("AEBuildAppleEvent",0,h.call("AEBuildAppleEvent",fourcc("core"),fourcc("getd"),fourcc("sign"),sign(h),4,-1,0,ev,err,h.cstr("'----':obj {form:prop, want:type(prop), seld:type(pnam), from:null()}, kOpt:long(@)"),5));
		h.eq("event",AEVT,h.readLong(ev));
		int type=h.alloc(4),buf=h.alloc(4),size=h.alloc(4);
		h.call("AEGetAttributePtr",ev,fourcc("evcl"),TYPE,type,buf,4,size);h.eq("event class","core",text(h.readLong(buf)));
		h.call("AEGetAttributePtr",ev,fourcc("evid"),TYPE,type,buf,4,size);h.eq("event id","getd",text(h.readLong(buf)));
		h.eq("direct object",OBJ,h.readLong(keyDesc(h,ev,"----")));
		int opt=keyDesc(h,ev,"kOpt");h.eq("long(@) param",LONG,h.readLong(opt));
		h.eq("AEBuildParameters",0,h.call("AEBuildParameters",ev,err,h.cstr("abcd:\"x\", efgh:[]")));
		h.eq("params added",4,count(h,ev));h.eq("added param","x",keyData(h,ev,"abcd")[1]);
		h.eq("AEBuildParameters syntax error",-1740,h.call("AEBuildParameters",ev,err,h.cstr("zzzz:1, yyyy 2")));
		h.eq("no colon",17,h.readLong(err));h.eq("event unchanged",4,count(h,ev));
		String s=printed(h,ev);
		h.eq("event printed","'core'\\'getd'{'----':'obj '{'form':'prop', 'want':'type'('prop'), 'seld':'type'('pnam'), 'from':'null'()}, 'kOpt':5, 'abcd':ÒxÓ, 'efgh':[]}",s);
		h.eq("AEBuildAppleEvent syntax error",-1740,h.call("AEBuildAppleEvent",fourcc("core"),fourcc("getd"),fourcc("sign"),sign(h),4,-1,0,ev,err,h.cstr("'----' 1")));
		h.eq("event cleared",NULL,h.readLong(ev));
	}

	static void print(PpcCarbonHarness h) throws Exception {
		int d=h.alloc(8);
		h.eq("build",0,h.call("AEBuildDesc",d,0,mac(h,"{abcd:1, efgh:[\"x\", 'TEXT'(«00»)], ijkl:obj {form:enum}, mnop:shor(3), qrst:2.5, uvwx:null(), wxyz:'ab  '(«0102FF»)}")));
		String want=macText("{'abcd':1, 'efgh':[“x”, 'TEXT'(«00»)], 'ijkl':'obj '{'form':'enum'}, 'mnop':'shor'(3), 'qrst':2.5, 'uvwx':'null'(), 'wxyz':'ab  '(«0102FF»)}");
		String got=printed(h,d);h.eq("AEPrintDescToHandle",want,got);
		int again=h.alloc(8);h.eq("printed text builds again",0,h.call("AEBuildDesc",again,0,h.cstr(got)));
		h.eq("round trip",want,printed(h,again));
		int n=h.alloc(8);h.memory.writeLong(n,NULL);h.memory.writeLong(n+4,0);h.eq("null descriptor","'null'()",printed(h,n));
		int out=h.alloc(4);h.memory.writeLong(out,-1);h.eq("NULL desc",-50,h.call("AEPrintDescToHandle",0,out));h.eq("result cleared",0,h.readLong(out));
		h.call("AEDisposeDesc",d);h.call("AEDisposeDesc",again);
	}

	static void stream(PpcCarbonHarness h) throws Exception {
		int v=h.alloc(4);h.memory.writeLong(v,42);
		int given=h.alloc(8);h.call("AEBuildDesc",given,0,h.cstr("'type'(cwin)"));
		int s=h.call("AEStreamOpen");h.check("AEStreamOpen",s!=0);
		h.eq("OpenRecord",0,h.call("AEStreamOpenRecord",s,RECO));
		h.eq("WriteKeyDesc",0,h.call("AEStreamWriteKeyDesc",s,fourcc("abcd"),LONG,v,4));
		h.eq("WriteKey",0,h.call("AEStreamWriteKey",s,fourcc("list")));
		h.eq("OpenList",0,h.call("AEStreamOpenList",s));
		h.eq("WriteDesc",0,h.call("AEStreamWriteDesc",s,TEXT,h.cstr("hi"),2));
		h.eq("OpenDesc",0,h.call("AEStreamOpenDesc",s,TEXT));
		h.eq("WriteData",0,h.call("AEStreamWriteData",s,h.cstr("ab"),2));h.eq("WriteData",0,h.call("AEStreamWriteData",s,h.cstr("cd"),2));
		h.eq("CloseDesc",0,h.call("AEStreamCloseDesc",s));
		h.eq("WriteAEDesc",0,h.call("AEStreamWriteAEDesc",s,given));
		h.call("AEDisposeDesc",given); // the stream keeps its own copy
		h.eq("CloseRecord on a list",-1737,h.call("AEStreamCloseRecord",s));
		h.eq("CloseList",0,h.call("AEStreamCloseList",s));
		h.eq("OpenKeyDesc",0,h.call("AEStreamOpenKeyDesc",s,fourcc("kdat"),fourcc("abcd")));
		h.eq("WriteData",0,h.call("AEStreamWriteData",s,h.cstr("xyz"),3));h.eq("CloseDesc",0,h.call("AEStreamCloseDesc",s));
		h.eq("SetRecordType",0,h.call("AEStreamSetRecordType",s,OBJ));
		h.eq("CloseRecord",0,h.call("AEStreamCloseRecord",s));
		int d=h.alloc(8);h.eq("AEStreamClose",0,h.call("AEStreamClose",s,d));
		h.eq("stream record type",OBJ,h.readLong(d));h.eq("stream items",3,count(h,d));h.eq("stream long",42,keyLong(h,d,"abcd"));
		int list=keyDesc(h,d,"list");h.eq("stream list",3,count(h,list));
		h.eq("WriteDesc","hi",nthData(h,list,1)[1]);h.eq("OpenDesc + WriteData","abcd",nthData(h,list,2)[1]);
		Object[] copy=nthData(h,list,3);h.eq("WriteAEDesc type",TYPE,copy[0]);h.eq("WriteAEDesc data","cwin",copy[1]);
		Object[] kd=keyData(h,d,"kdat");h.eq("OpenKeyDesc type",fourcc("abcd"),kd[0]);h.eq("OpenKeyDesc data","xyz",kd[1]);
		h.call("AEDisposeDesc",d);
		// nesting errors
		int s2=h.call("AEStreamOpen");
		h.eq("CloseList with nothing open",-1737,h.call("AEStreamCloseList",s2));
		h.eq("WriteData with no open desc",-1737,h.call("AEStreamWriteData",s2,v,4));
		h.eq("WriteKey at the top of a plain stream",-1737,h.call("AEStreamWriteKey",s2,fourcc("abcd")));
		h.eq("OptionalParam outside an event",-1737,h.call("AEStreamOptionalParam",s2,fourcc("abcd")));
		h.eq("OpenRecord",0,h.call("AEStreamOpenRecord",s2,RECO));
		h.eq("record item without a key",-1737,h.call("AEStreamWriteDesc",s2,LONG,v,4));
		h.memory.writeLong(d,0x11111111);
		h.eq("Close with an open record",-1737,h.call("AEStreamClose",s2,d));h.eq("desc cleared",NULL,h.readLong(d));
		h.eq("stream gone",-50,h.call("AEStreamOpenList",s2));
		int s3=h.call("AEStreamOpen");h.eq("WriteDesc",0,h.call("AEStreamWriteDesc",s3,LONG,v,4));
		h.eq("second top-level desc",-1737,h.call("AEStreamWriteDesc",s3,LONG,v,4));
		h.eq("close single",0,h.call("AEStreamClose",s3,d));h.eq("single desc",LONG,h.readLong(d));h.call("AEDisposeDesc",d);
		h.eq("close to NULL only disposes",0,h.call("AEStreamClose",h.call("AEStreamOpen"),0));
		// event streams
		int es=h.call("AEStreamCreateEvent",fourcc("core"),fourcc("setd"),fourcc("sign"),sign(h),4,-1,0);h.check("AEStreamCreateEvent",es!=0);
		h.eq("param without key",-1737,h.call("AEStreamWriteDesc",es,LONG,v,4));
		h.eq("param",0,h.call("AEStreamWriteKeyDesc",es,DIRECT,LONG,v,4));
		h.eq("OptionalParam",0,h.call("AEStreamOptionalParam",es,fourcc("kOpt")));
		h.eq("record param",0,h.call("AEStreamWriteKey",es,fourcc("data")));h.call("AEStreamOpenRecord",es,RECO);h.call("AEStreamWriteKeyDesc",es,fourcc("pnam"),TEXT,h.cstr("n"),1);h.call("AEStreamCloseRecord",es);
		int ev=h.alloc(8);h.eq("close event",0,h.call("AEStreamClose",es,ev));
		h.eq("event",AEVT,h.readLong(ev));h.eq("event params",2,count(h,ev));h.eq("event direct",42,keyLong(h,ev,"----"));
		int optk=h.alloc(8);h.eq("optk attribute",0,(short)h.call("AEGetAttributeDesc",ev,fourcc("optk"),LIST,optk));
		Object[] k=nthData(h,optk,1);h.eq("optional keyword type",KEYW,k[0]);h.eq("optional keyword","kOpt",k[1]);
		int os=h.call("AEStreamOpenEvent",ev);h.check("AEStreamOpenEvent",os!=0);
		h.eq("more",0,h.call("AEStreamWriteKeyDesc",os,fourcc("more"),LONG,v,4));
		int ev2=h.alloc(8);h.eq("close open event",0,h.call("AEStreamClose",os,ev2));
		h.eq("same event Handle",h.readLong(ev+4),h.readLong(ev2+4));h.eq("param added to the event",3,count(h,ev));
		h.check("event printed",printed(h,ev).startsWith("'core'\\'setd'{'----':42, 'data':{'pnam':ÒnÓ}, 'more':42, &'optk':['keyw'('kOpt')]"));
		h.call("AEDisposeDesc",ev);
	}

	static void hashTables(PpcCarbonHarness h) throws Exception {
		int t=h.alloc(4),key=h.alloc(4),val=h.alloc(8),out=h.alloc(8);
		h.eq("AENewHashTable",0,h.call("AENewHashTable",16,4,8,0,t));int table=h.readLong(t);h.check("table",table!=0);
		h.memory.writeLong(key,1234);h.memory.writeLong(val,0x11112222);h.memory.writeLong(val+4,0x33334444);
		h.eq("AEAddKeyEntry",0,h.call("AEAddKeyEntry",table,key,val));
		h.eq("AEGetKeyValue found",1,h.call("AEGetKeyValue",table,key,out));h.eq("value",0x33334444,h.readLong(out+4));
		h.memory.writeLong(out,0);h.eq("AEKeyAtValue",1,h.call("AEKeyAtValue",table,val,out));h.eq("key at value",1234,h.readLong(out));
		h.memory.writeLong(val+4,0x55556666);h.eq("AEReplaceEntry",0,h.call("AEReplaceEntry",table,key,val));
		h.call("AEGetKeyValue",table,key,out);h.eq("replaced",0x55556666,h.readLong(out+4));
		h.memory.writeLong(key,99);
		h.eq("absent key",0,h.call("AEGetKeyValue",table,key,out));
		h.eq("AEReplaceEntry absent",-1701,h.call("AEReplaceEntry",table,key,val));
		h.eq("AERemoveKeyEntry absent",-1701,h.call("AERemoveKeyEntry",table,key));
		h.memory.writeLong(key,1234);h.eq("AERemoveKeyEntry",0,h.call("AERemoveKeyEntry",table,key));
		h.eq("removed",0,h.call("AEGetKeyValue",table,key,out));
		h.eq("AEDisposeHashTable",0,h.call("AEDisposeHashTable",table));
		h.eq("disposed table",0,h.call("AEGetKeyValue",table,key,out));
		h.eq("bad key size",-50,h.call("AENewHashTable",16,0,8,0,t));h.eq("out cleared",0,h.readLong(t));
	}

	static void debugger(PpcCarbonHarness h) throws Exception {
		int out=h.alloc(8);
		h.memory.writeLong(out,0xdeadbeef);
		h.eq("bad instance",0x80008001,h.call("OSADebuggerCreateSession",0x7777,1,0,out));h.eq("session cleared",0,h.readLong(out));
		h.memory.writeLong(out,0xdeadbeef);h.memory.writeLong(out+4,0xdeadbeef);
		h.eq("bad instance (state)",0x80008001,h.call("OSADebuggerGetSessionState",0,1,out));h.eq("state null desc",NULL,h.readLong(out));h.eq("state no Handle",0,h.readLong(out+4));
		// a scripting component that has a debugger gets the call, its arguments in the Component Manager's order
		int[] seen={0};
		Components68k.Component c=h.rt.toolbox.components.registerNative(fourcc("osa "),fourcc("test"),fourcc("hzae"),0,(ci,what,params)->{
			seen[0]=what;if(what!=0x0901)return 0x80008002;
			int session=h.memory.readLong(params),context=h.memory.readLong(params+4),script=h.memory.readLong(params+8);
			h.memory.writeLong(session,script*100+context);return 0;});
		int ci=h.rt.toolbox.components.open(c);
		h.eq("forwarded",0,h.call("OSADebuggerCreateSession",ci,7,3,out));h.eq("selector",0x0901,seen[0]);h.eq("session from the component",703,h.readLong(out));
		h.memory.writeLong(out,0xdeadbeef);
		h.eq("component without the selector",0x80008002,h.call("OSADebuggerGetCurrentCallFrame",ci,1,out));h.eq("frame cleared",0,h.readLong(out));
	}

	/** A descriptor of {@code type} holding {@code data}. */
	static int desc(PpcCarbonHarness h,String type,byte[] data) throws Exception {
		int d=h.alloc(8),p=h.alloc(Math.max(1,data.length));h.memory.load(p,data);
		h.eq("AECreateDesc "+type,0,(short)h.call("AECreateDesc",fourcc(type),p,data.length,d));return d;}
	/** AECoerceDesc's data, or null when it fails (errAECoercionFail). */
	static byte[] coerced(PpcCarbonHarness h,int d,String type) throws Exception {
		int out=h.alloc(8);int err=(short)h.call("AECoerceDesc",d,fourcc(type),out);
		if(err!=0){h.eq("coercion error to "+type,-1700,err);return null;}
		h.eq("coerced type",fourcc(type),h.readLong(out));int n=h.call("AEGetDescDataSize",out),buf=h.alloc(Math.max(1,n));
		h.call("AEGetDescData",out,buf,n);return h.memory.readBytes(buf,n);}
	static String hex(byte[] b){StringBuilder s=new StringBuilder();for(byte x:b)s.append(String.format("%02X",x&255));return s.toString();}

	/**
	 * The coercions the Apple Event Manager makes without any handler (Interapplication Communication, table 4-1), as other
	 * programs scripted through AppleScript rely on them: Scriptable Text Editor coerces a font size to 'exte', AppleScript a
	 * 'true' descriptor to 'bool'.
	 */
	static void coercions(PpcCarbonHarness h) throws Exception {
		int twelve=desc(h,"long",new byte[]{0,0,0,12});
		h.eq("long -> exte (SANE 80-bit 12)","4002C000000000000000",hex(coerced(h,twelve,"exte")));
		h.eq("long -> doub","4028000000000000",hex(coerced(h,twelve,"doub")));
		h.eq("long -> sing","41400000",hex(coerced(h,twelve,"sing")));
		h.eq("long -> comp","000000000000000C",hex(coerced(h,twelve,"comp")));
		h.eq("long -> magn","0000000C",hex(coerced(h,twelve,"magn")));
		int ext=desc(h,"exte",new byte[]{(byte)0xC0,0x00,(byte)0xA0,0,0,0,0,0,0,0}); // -2.5
		h.eq("exte -> doub","C004000000000000",hex(coerced(h,ext,"doub")));
		h.eq("exte -> long (rounded to the nearest, ties to even)","FFFFFFFE",hex(coerced(h,ext,"long")));
		h.eq("exte -> TEXT","-2.5",new String(coerced(h,ext,"TEXT"),StandardCharsets.ISO_8859_1));
		h.eq("doub -> shor","0003",hex(coerced(h,desc(h,"doub",new byte[]{0x40,0x08,0,0,0,0,0,0}),"shor")));
		h.eq("TEXT -> doub","3FF8000000000000",hex(coerced(h,desc(h,"TEXT","1.5".getBytes(StandardCharsets.US_ASCII)),"doub")));
		h.eq("text that is no number",null,coerced(h,desc(h,"TEXT","abc".getBytes(StandardCharsets.US_ASCII)),"doub"));
		h.eq("too big for shor",null,coerced(h,desc(h,"doub",new byte[]{0x40,(byte)0xF0,0,0,0,0,0,0}),"shor")); // 65536.0
		h.eq("negative into magn",null,coerced(h,desc(h,"long",new byte[]{-1,-1,-1,-1}),"magn"));
		// booleans
		h.eq("true -> bool","01",hex(coerced(h,desc(h,"true",new byte[0]),"bool")));
		h.eq("fals -> bool","00",hex(coerced(h,desc(h,"fals",new byte[0]),"bool")));
		h.eq("enum true -> bool","01",hex(coerced(h,desc(h,"enum","true".getBytes(StandardCharsets.US_ASCII)),"bool")));
		h.eq("bool -> enum","fals",new String(coerced(h,desc(h,"bool",new byte[]{0}),"enum"),StandardCharsets.ISO_8859_1));
		h.eq("bool true -> true","",hex(coerced(h,desc(h,"bool",new byte[]{1}),"true")));
		h.eq("bool false is no 'true'",null,coerced(h,desc(h,"bool",new byte[]{0}),"true"));
		// a list of one item coerces as that item (Navigation Services samples, Audion's Save Playlist: reply.selection -> 'fss ')
		int one=h.alloc(8);h.eq("AECreateList",0,(short)h.call("AECreateList",0,0,0,one));int v=h.alloc(4);h.memory.writeLong(v,7);
		h.eq("AEPutPtr",0,(short)h.call("AEPutPtr",one,0,LONG,v,4));
		h.eq("list of one long -> long","00000007",hex(coerced(h,one,"long")));
		h.eq("list of one long -> doub","401C000000000000",hex(coerced(h,one,"doub")));
		h.eq("AEPutPtr second",0,(short)h.call("AEPutPtr",one,0,LONG,v,4));
		h.eq("list of two items",null,coerced(h,one,"long"));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("ae16 helpers",h->{build(h);syntaxErrors(h);events(h);print(h);stream(h);hashTables(h);debugger(h);});
		PpcCarbonHarness.run("ae standard coercions",PpcCarbon16AETest::coercions);
		System.exit(0);
	}
}
