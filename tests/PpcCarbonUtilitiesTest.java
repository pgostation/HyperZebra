/**
 * CarbonLib's library-code utilities (PpcCarbonUtilities) called as a PowerPC Carbon program calls them: Math64 through
 * the hidden result pointer, long double functions in f1, atomics on guest memory, PLStringFuncs, Unicode collation, text
 * breaks and key translation, UTC conversions, locales, OSA storage trailers and the "not installed" services.
 */
public final class PpcCarbonUtilitiesTest {
	private PpcCarbonUtilitiesTest(){}

	static int hi(long v){return (int)(v>>>32);}
	static int lo(long v){return (int)v;}
	static long read64(PpcCarbonHarness h,int p) throws Exception {return ((long)h.readLong(p)<<32)|(h.readLong(p+4)&0xffffffffL);}
	static int uni(PpcCarbonHarness h,String s) throws Exception {int p=h.alloc(2*s.length()+2);for(int i=0;i<s.length();i++)h.memory.writeWord(p+2*i,s.charAt(i));return p;}
	static String readUni(PpcCarbonHarness h,int p,int n) throws Exception {StringBuilder sb=new StringBuilder();for(int i=0;i<n;i++)sb.append((char)h.readWord(p+2*i));return sb.toString();}

	static void math64(PpcCarbonHarness h) throws Exception {
		int r=h.alloc(8),rem=h.alloc(8);
		h.eq("S64Add returns the result pointer",r,h.call("S64Add",r,1,0,0,-1));
		h.eq("S64Add",0x1ffffffffL,read64(h,r));
		h.call("S64Multiply",r,hi(-3),lo(-3),1,0);h.eq("S64Multiply",-0x300000000L,read64(h,r));
		h.call("S64Divide",r,hi(-7),lo(-7),0,2,rem);h.eq("S64Divide quotient",-3,read64(h,r));h.eq("S64Divide remainder",-1,read64(h,rem));
		h.call("S64Divide",r,hi(-7),lo(-7),0,0,rem);h.eq("S64Divide by 0 (negative)",Long.MIN_VALUE,read64(h,r));h.eq("remainder = dividend",-7,read64(h,rem));
		h.call("U64Divide",r,-1,-1,0,10,rem);h.eq("U64Divide",Long.divideUnsigned(-1L,10),read64(h,r));h.eq("U64Divide remainder",5,read64(h,rem));
		h.call("S64ShiftRight",r,hi(-256),lo(-256),4);h.eq("S64ShiftRight arithmetic",-16,read64(h,r));
		h.call("U64ShiftRight",r,hi(-256),lo(-256),4);h.eq("U64ShiftRight logical",-256L>>>4,read64(h,r));
		h.call("S64ShiftLeft",r,0,1,64);h.eq("shift of 64",0,read64(h,r));
		h.call("S64ShiftLeft",r,0,1,0x80+3);h.eq("shift count's low 7 bits",8,read64(h,r));
		h.check("S64Compare",h.call("S64Compare",-1,-1,0,1)<0);
		h.check("U64Compare",h.call("U64Compare",-1,-1,0,1)>0);
		h.call("S64Set",r,-5);h.eq("S64Set",-5,read64(h,r));
		h.call("S64SetU",r,-5);h.eq("S64SetU",0xfffffffbL,read64(h,r));
		h.eq("S32Set",42,h.call("S32Set",7,42));
		h.call("S64Max",r);h.eq("S64Max",Long.MAX_VALUE,read64(h,r));
		h.call("S64BitwiseEor",r,0x0f0f0f0f,0x12345678,-1,0);h.eq("S64BitwiseEor",0xf0f0f0f012345678L,read64(h,r));
		h.eq("S64Eor",1,h.call("S64Eor",0,1,0,0));h.eq("S64Not",1,h.call("S64Not",0,0));h.eq("S64And",0,h.call("S64And",0,1,0,0));
		long big=(1L<<60)+1;
		h.call("SInt64ToLongDouble",new int[]{hi(big),lo(big)},null);h.eq("SInt64ToLongDouble head",(double)(1L<<60),h.lastDouble());
		h.call("LongDoubleToSInt64",new int[]{r,0,0,0,0},new double[]{1e18,7.0});h.eq("LongDoubleToSInt64 uses the tail",1000000000000000007L,read64(h,r));
		h.call("LongDoubleToUInt64",new int[]{r,0,0,0,0},new double[]{-5.0,0});h.eq("LongDoubleToUInt64 negative",0,read64(h,r));
	}

	static void longDouble(PpcCarbonHarness h) throws Exception {
		int[] one={0,0,0,0},two={0,0,0,0,0,0,0,0};
		h.call("sinl",one,new double[]{Math.PI/2,0});h.eq("sinl",1.0,h.lastDouble());
		h.call("powl",two,new double[]{2,0,10,0});h.eq("powl",1024.0,h.lastDouble());
		h.call("floorl",one,new double[]{2.0,-0.25});h.eq("floorl sees the tail",1.0,h.lastDouble());
		h.call("fabsl",one,new double[]{-3.0,0});h.eq("fabsl",3.0,h.lastDouble());
		h.call("ldexpl",new int[]{0,0,0,0,3},new double[]{1.5,0});h.eq("ldexpl",12.0,h.lastDouble());
		int ip=h.alloc(16);
		h.call("modfl",new int[]{0,0,0,0,ip},new double[]{3.75,0});h.eq("modfl fraction",0.75,h.lastDouble());
		h.eq("modfl integer part",3.0,Double.longBitsToDouble(read64(h,ip)));
		int e=h.alloc(4);
		h.call("frexpl",new int[]{0,0,0,0,e},new double[]{8.0,0});h.eq("frexpl mantissa",0.5,h.lastDouble());h.eq("frexpl exponent",4,h.readLong(e));
		h.eq("relationl less",1,h.call("relationl",two,new double[]{1,0,2,0}));
		h.eq("relationl unordered",3,h.call("relationl",two,new double[]{Double.NaN,0,2,0}));
		h.eq("__isnan",1,h.call("__isnan",one,new double[]{Double.NaN,0}));
		h.eq("__signbit",1,h.call("__signbit",one,new double[]{-0.0,0}));
		h.eq("roundtoll",-3,h.call("roundtoll",one,new double[]{-2.5,0}));
		int q=h.alloc(4);
		h.call("remquol",new int[]{0,0,0,0,0,0,0,0,q},new double[]{7,0,2,0});h.eq("remquol remainder",-1.0,h.lastDouble());h.eq("remquol quotient",4,h.readLong(q));
		h.call("compound",new int[]{0,0,0,0},new double[]{0.1,2});h.check("compound",Math.abs(h.lastDouble()-1.21)<1e-12);
		h.call("annuity",new int[]{0,0,0,0},new double[]{0,5});h.eq("annuity rate 0",5.0,h.lastDouble());
		int x80=h.alloc(10),ld=h.alloc(16);
		h.memory.writeWord(x80,0x3fff);h.memory.writeLong(x80+2,0xc0000000);h.memory.writeLong(x80+6,0); // 1.5
		h.call("x80told",x80,ld);h.eq("x80told stores its result",1.5,Double.longBitsToDouble(read64(h,ld)));
	}

	static void atomics(PpcCarbonHarness h) throws Exception {
		int w=h.alloc(8);
		h.memory.writeLong(w,5);
		h.eq("AddAtomic answers the old value",5,h.call("AddAtomic",3,w));h.eq("AddAtomic",8,h.readLong(w));
		h.eq("DecrementAtomic",8,h.call("DecrementAtomic",w));h.eq("after DecrementAtomic",7,h.readLong(w));
		h.memory.writeWord(w+4,0x7fff);
		h.eq("IncrementAtomic16",0x7fff,h.call("IncrementAtomic16",w+4));h.eq("IncrementAtomic16 wraps",0x8000,h.readWord(w+4));
		h.eq("DecrementAtomic16 signed result",-32768,h.call("DecrementAtomic16",w+4));
		h.memory.writeByte(w+6,0x0f);
		h.eq("BitOrAtomic8",0x0f,h.call("BitOrAtomic8",0xf0,w+6));h.eq("after BitOrAtomic8",0xff,h.readByte(w+6));
		h.eq("BitAndAtomic8",0xff,h.call("BitAndAtomic8",0x3c,w+6));h.eq("after BitAndAtomic8",0x3c,h.readByte(w+6));
		h.eq("CompareAndSwap hit",1,h.call("CompareAndSwap",7,20,w));h.eq("swapped",20,h.readLong(w));
		h.eq("CompareAndSwap miss",0,h.call("CompareAndSwap",7,30,w));h.eq("unchanged",20,h.readLong(w));
		int b=h.alloc(4);
		h.eq("TestAndSet old",0,h.call("TestAndSet",9,b));h.eq("bit 9 = $40 of byte 1",0x40,h.readByte(b+1));
		h.eq("TestAndSet again",1,h.call("TestAndSet",9,b));
		h.eq("TestAndClear",1,h.call("TestAndClear",9,b));h.eq("cleared",0,h.readByte(b+1));
	}

	static void strings(PpcCarbonHarness h) throws Exception {
		int s=h.pstr("hello world"),t=h.pstr("world");
		h.eq("PLpos",7,h.call("PLpos",s,t));h.eq("PLpos miss",0,h.call("PLpos",s,h.pstr("xyz")));
		h.eq("PLstrstr",s+7,h.call("PLstrstr",s,t));
		h.eq("PLstrchr",s+5,h.call("PLstrchr",s,'o'));h.eq("PLstrrchr",s+8,h.call("PLstrrchr",s,'o'));
		h.eq("PLstrpbrk",s+3,h.call("PLstrpbrk",s,h.pstr("lw")));
		h.eq("PLstrspn",4,h.call("PLstrspn",s,h.pstr("hel")));
		h.eq("PLstrncmp equal prefix",0,h.call("PLstrncmp",h.pstr("abcdef"),h.pstr("abcxyz"),3));
		h.eq("PLstrncmp",-1,(short)h.call("PLstrncmp",h.pstr("abcdef"),h.pstr("abcxyz"),4));
		int d=h.pstr("ab");int big=h.alloc(256);h.memory.copy(d,big,3);
		h.call("PLstrncat",big,h.pstr("cdef"),2);h.eq("PLstrncat","abcd",h.readP(big));
		int dst=h.alloc(256);h.call("c2pstrcpy",dst,h.cstr("Carbon"));h.eq("c2pstrcpy","Carbon",h.readP(dst));
		int cd=h.alloc(256);h.call("p2cstrcpy",cd,h.pstr("Lib"));h.eq("p2cstrcpy","Lib",h.readC(cd));
		h.call("c2pstrcpy",cd,cd);h.eq("c2pstrcpy in place","Lib",h.readP(cd));
		h.eq("IdenticalString same",0,h.call("IdenticalString",h.pstr("abc"),h.pstr("abc"),0));
		h.eq("IdenticalString case",1,h.call("IdenticalString",h.pstr("abc"),h.pstr("ABC"),0));
		h.check("StringOrder",(short)h.call("StringOrder",h.pstr("apple"),h.pstr("banana"),0,0,0,0)<0);
	}

	static void unicode(PpcCarbonHarness h) throws Exception {
		int ref=h.alloc(4),eq=h.alloc(4),order=h.alloc(4);
		h.eq("UCCreateCollator",0,h.call("UCCreateCollator",0,0,1<<3,ref)); // case-insensitive
		int col=h.readLong(ref);
		int a=uni(h,"apple"),A=uni(h,"Apple"),b=uni(h,"banana");
		h.eq("UCCompareText",0,h.call("UCCompareText",col,a,5,A,5,eq,order));h.eq("case-insensitive equivalent",1,h.readByte(eq));h.eq("order",0,h.readLong(order));
		h.call("UCCompareText",col,a,5,b,6,eq,order);h.eq("apple < banana",-1,h.readLong(order));h.eq("not equivalent",0,h.readByte(eq));
		h.call("UCCompareTextDefault",0,a,5,A,5,eq,order);h.eq("case-sensitive: not equivalent",0,h.readByte(eq));
		int f10=uni(h,"file10"),f9=uni(h,"file9");
		h.call("UCCompareTextNoLocale",0,f10,6,f9,5,eq,order);h.eq("digits as characters",-1,h.readLong(order));
		h.call("UCCompareTextNoLocale",1<<17,f10,6,f9,5,eq,order);h.eq("digits as numbers",1,h.readLong(order));
		int cafe1=uni(h,"café"),cafe2=uni(h,"cafe");
		h.call("UCCompareTextDefault",1<<4,cafe1,4,cafe2,4,eq,order);h.eq("diacritic-insensitive",1,h.readByte(eq));
		int k1=h.alloc(256),k2=h.alloc(256),n1=h.alloc(4),n2=h.alloc(4);
		h.eq("UCGetCollationKey",0,h.call("UCGetCollationKey",col,a,5,64,n1,k1));h.call("UCGetCollationKey",col,b,6,64,n2,k2);
		h.call("UCCompareCollationKeys",k1,h.readLong(n1),k2,h.readLong(n2),eq,order);h.eq("keys order",-1,h.readLong(order));
		h.eq("UCDisposeCollator",0,h.call("UCDisposeCollator",ref));h.eq("ref cleared",0,h.readLong(ref));
		h.eq("disposed collator",-29507,h.call("UCCompareText",col,a,5,A,5,eq,order));
		// text breaks
		int loc=h.alloc(4),at=h.alloc(4);String text="Hello brave world";int tp=uni(h,text);
		h.eq("UCCreateTextBreakLocator",0,h.call("UCCreateTextBreakLocator",0,0,1<<4,loc));int br=h.readLong(loc);
		h.call("UCFindTextBreak",br,1<<4,0,tp,text.length(),0,at);h.eq("word end",5,h.readLong(at));
		h.call("UCFindTextBreak",br,1<<4,0,tp,text.length(),5,at);h.eq("space end",6,h.readLong(at));
		h.call("UCFindTextBreak",br,1<<4,2|1,tp,text.length(),11,at);h.eq("backwards to the word start",6,h.readLong(at));
		h.eq("type not in the locator",-25341,h.call("UCFindTextBreak",br,1<<6,0,tp,text.length(),0,at));
		h.eq("UCDisposeTextBreakLocator",0,h.call("UCDisposeTextBreakLocator",loc));
		// character properties
		int v=h.alloc(4);
		h.call("UCGetCharProperty",uni(h,"A"),1,1,v);h.eq("Lu",14,h.readLong(v));
		h.call("UCGetCharProperty",uni(h,"́"),1,2,v);h.eq("combining acute",230,h.readLong(v));
		h.call("UCGetCharProperty",uni(h,"א"),1,3,v);h.eq("Hebrew bidi R",2,h.readLong(v));
		h.call("UCGetCharProperty",uni(h,"7"),1,1,v);h.eq("Nd",8,h.readLong(v));
	}

	static int keyTranslate(PpcCarbonHarness h,int layout,int key,int mods,int options,int state,int len,int buf) throws Exception {
		return h.call("UCKeyTranslate",layout,key,0,mods,0,options,state,8,len,buf);
	}
	static void keys(PpcCarbonHarness h) throws Exception {
		int state=h.alloc(4),len=h.alloc(4),buf=h.alloc(32);
		h.eq("UCKeyTranslate KCHR",0,keyTranslate(h,0,0,0,0,state,len,buf));h.eq("a",1,h.readLong(len));h.eq("a","a",readUni(h,buf,1));
		keyTranslate(h,0,0,0x02,0,state,len,buf);h.eq("shift a","A",readUni(h,buf,h.readLong(len)));
		h.eq("key up: nothing",0,h.call("UCKeyTranslate",0,0,1,0,0,0,state,8,len,buf));h.eq("key up length",0,h.readLong(len));
		// a small 'uchr': key 0 is a dead acute (state 1), key 1 'e' (é after the dead key), key 2 'x'
		int u=h.alloc(128);M68kMemory m=h.memory;
		m.writeWord(u,0x1002);m.writeWord(u+2,0x0100);m.writeLong(u+4,0);m.writeLong(u+8,1);
		m.writeLong(u+12,0);m.writeLong(u+16,0);m.writeLong(u+20,40);m.writeLong(u+24,48);m.writeLong(u+28,68);m.writeLong(u+32,100);m.writeLong(u+36,0);
		m.writeWord(u+40,0x3001);m.writeWord(u+42,0);m.writeLong(u+44,0);
		m.writeWord(u+48,0x4001);m.writeWord(u+50,3);m.writeLong(u+52,1);m.writeLong(u+56,60);
		m.writeWord(u+60,0x4000);m.writeWord(u+62,0x4001);m.writeWord(u+64,'x');
		m.writeWord(u+68,0x5001);m.writeWord(u+70,2);m.writeLong(u+72,80);m.writeLong(u+76,88);
		m.writeWord(u+80,0xffff);m.writeWord(u+82,1);m.writeWord(u+84,0);m.writeWord(u+86,1);
		m.writeWord(u+88,'e');m.writeWord(u+90,0);m.writeWord(u+92,1);m.writeWord(u+94,1);m.writeWord(u+96,1);m.writeWord(u+98,0xe9);
		m.writeWord(u+100,0x6001);m.writeWord(u+102,1);m.writeWord(u+104,0xb4);
		m.writeLong(state,0);
		keyTranslate(h,u,0,0,0,state,len,buf);h.eq("dead key: no output",0,h.readLong(len));h.eq("dead key state",1,h.readLong(state));
		keyTranslate(h,u,1,0,0,state,len,buf);h.eq("e after the dead key","é",readUni(h,buf,h.readLong(len)));h.eq("state back to 0",0,h.readLong(state));
		keyTranslate(h,u,0,0,0,state,len,buf);keyTranslate(h,u,2,0,0,state,len,buf);h.eq("terminator then x","´x",readUni(h,buf,h.readLong(len)));
		keyTranslate(h,u,0,0,1,state,len,buf);h.eq("no dead keys","´",readUni(h,buf,h.readLong(len)));h.eq("no state",0,h.readLong(state));
		keyTranslate(h,u,1,0,0,state,len,buf);h.eq("plain e","e",readUni(h,buf,h.readLong(len)));
	}

	static void time(PpcCarbonHarness h) throws Exception {
		int utc=h.alloc(8),local=h.alloc(8),back=h.alloc(8),secs=h.alloc(4),secs2=h.alloc(4);
		h.eq("GetUTCDateTime",0,h.call("GetUTCDateTime",utc,0));
		long now=System.currentTimeMillis()/1000+2082844800L;
		long got=((long)h.readWord(utc)<<32)|(h.readLong(utc+2)&0xffffffffL);
		h.check("GetUTCDateTime is now (got "+got+", want "+now+")",Math.abs(got-now)<=2);
		h.eq("ConvertUTCToLocalDateTime",0,h.call("ConvertUTCToLocalDateTime",utc,local));
		h.eq("ConvertLocalToUTCDateTime",0,h.call("ConvertLocalToUTCDateTime",local,back));
		h.eq("round trip seconds",h.readLong(utc+2),h.readLong(back+2));h.eq("round trip fraction",h.readWord(utc+6),h.readWord(back+6));
		long off=(h.readLong(local+2)&0xffffffffL)-(h.readLong(utc+2)&0xffffffffL);
		h.eq("local offset = the 68K clock's",Toolbox68k.localOffsetSeconds(),off);
		h.call("ConvertUTCToLocalTime",(int)got,secs);h.call("ConvertLocalTimeToUTC",h.readLong(secs),secs2);h.eq("UInt32 round trip",(int)got,h.readLong(secs2));
		int abs=h.alloc(8);
		h.call("DurationToAbsolute",abs,-1000);h.eq("DurationToAbsolute 1000 us",1_000_000L,read64(h,abs));
		h.call("DurationToAbsolute",abs,3);h.eq("DurationToAbsolute 3 ms",3_000_000L,read64(h,abs));
		h.eq("AbsoluteToDuration 1 ms = -1000 us",-1000,h.call("AbsoluteToDuration",0,1_000_000));
		h.eq("AbsoluteDeltaToDuration clamps",0,h.call("AbsoluteDeltaToDuration",0,5,0,9));
		h.call("AddDurationToAbsolute",abs,2,0,500);h.eq("AddDurationToAbsolute",2_000_500L,read64(h,abs));
	}

	static void locales(PpcCarbonHarness h) throws Exception {
		int ref=h.alloc(4),buf=h.alloc(64),lang=h.alloc(2),region=h.alloc(2),len=h.alloc(4),name=h.alloc(128);
		h.eq("LocaleRefFromLangOrRegionCode",0,h.call("LocaleRefFromLangOrRegionCode",11,-128,ref));
		int ja=h.readLong(ref);h.check("a LocaleRef",ja!=0);
		h.eq("LocaleRefGetPartString",0,h.call("LocaleRefGetPartString",ja,0x11,16,buf));h.eq("part string","ja_JP",h.readC(buf));
		h.call("LocaleRefGetPartString",ja,0x01,16,buf);h.eq("language part","ja",h.readC(buf));
		h.eq("buffer too small",-30001,h.call("LocaleRefGetPartString",ja,0x11,3,buf));
		h.eq("LocaleRefFromLocaleString",0,h.call("LocaleRefFromLocaleString",h.cstr("fr_FR"),ref));
		h.eq("LocaleStringToLangAndRegionCodes",0,h.call("LocaleStringToLangAndRegionCodes",h.cstr("de_DE"),lang,region));
		h.eq("German",2,h.readWord(lang));h.eq("Germany",3,h.readWord(region));
		h.call("LocaleRefFromLangOrRegionCode",0,0,ref);int us=h.readLong(ref);
		h.eq("LocaleGetName",0,h.call("LocaleGetName",us,0,1,us,64,len,name));
		h.eq("en_US in English","English (United States)",readUni(h,name,h.readLong(len)));
		int count=h.alloc(4);h.call("LocaleOperationCountLocales",0x75636f6c,count);h.check("collation locales",h.readLong(count)>=4);
		int rl=h.alloc(256);h.eq("LocaleGetRegionLanguageName",0,h.call("LocaleGetRegionLanguageName",1,rl));h.eq("French","français",new String(h.rt.pBytes(rl),java.nio.charset.Charset.forName("x-MacRoman")));
	}

	static void system(PpcCarbonHarness h) throws Exception {
		int hd=h.call("NewHandle",11);h.check("NewHandle",hd!=0);
		int type=h.alloc(4);
		h.eq("no trailer yet",-1752,(short)h.call("OSAGetStorageType",hd,type));
		h.eq("OSAAddStorageType",0,(short)h.call("OSAAddStorageType",hd,0x73637074));
		h.eq("padded trailer",11+1+12,h.call("GetHandleSize",hd));
		h.eq("OSAGetStorageType",0,(short)h.call("OSAGetStorageType",hd,type));h.eq("'scpt'",0x73637074,h.readLong(type));
		int data=h.readLong(hd);h.eq("$FADEDEAD",0xfadedead,h.readLong(data+24-4));h.eq("trailer length 13",13,h.readWord(data+24-6));
		h.eq("OSARemoveStorageType",0,(short)h.call("OSARemoveStorageType",hd));h.eq("size back",11,h.call("GetHandleSize",hd));
		h.eq("IsHandleValid",1,h.call("IsHandleValid",hd));h.eq("IsHandleValid junk",0,h.call("IsHandleValid",h.alloc(8)));
		int ptr=h.call("NewPtr",16);h.eq("IsPointerValid",1,h.call("IsPointerValid",ptr));h.eq("a Handle's block is not a Ptr",0,h.call("IsPointerValid",h.readLong(hd)));
		int st=h.alloc(2);h.eq("BatteryStatus: no Power Manager",-4,(short)h.call("BatteryStatus",st,st+1));
		int pa=h.alloc(4),pb=h.alloc(4);h.memory.writeLong(pa,0x00050007);h.memory.writeLong(pb,0x00010002);
		h.eq("deltapoint",0x00040005,h.call("deltapoint",pa,pb));
		int np=h.alloc(64);h.memory.writeWord(np+16,-36);h.eq("PBWaitIOComplete",-36,(short)h.call("PBWaitIOComplete",np,100));
		// CallComponentFunctionWithStorageProcInfo: a call f(ci, long a, short b) as the Component Manager passes it
		// (flags, paramSize, what, then b, a, ci as a Pascal caller pushed them) reaches func(storage, a, b)
		int[] seen=new int[3];
		int func=h.rt.nativeVector("TestComponentFunction",(r,c)->{seen[0]=r.arg(0);seen[1]=r.arg(1);seen[2]=r.arg(2)&0xffff;r.ret(1234);});
		int params=h.alloc(16);h.memory.writeByte(params+1,6);h.memory.writeWord(params+2,5);
		h.memory.writeWord(params+4,0x0bcd);h.memory.writeLong(params+6,0x11223344);h.memory.writeLong(params+10,0x55667788);
		h.eq("CallComponentFunctionWithStorageProcInfo",1234,h.call("CallComponentFunctionWithStorageProcInfo",0x0abcdef0,params,func,0x0bf0));
		h.eq("storage",0x0abcdef0,seen[0]);h.eq("a",0x11223344,seen[1]);h.eq("b",0x0bcd,seen[2]);
		int upp=h.call("NewComponentFunctionUPP",func,0x0bf0);h.check("NewComponentFunctionUPP",h.rt.isRoutineDescriptor(upp));
		h.call("DisposeComponentFunctionUPP",upp);
	}

	static void absent(PpcCarbonHarness h) throws Exception {
		int ref=h.alloc(4);h.memory.writeLong(ref,0x12345678);
		h.eq("NSLOpenNavigationAPI",-4200,h.call("NSLOpenNavigationAPI",ref));h.eq("client cleared",0,h.readLong(ref));
		h.eq("NSLLibraryVersion",0,h.call("NSLLibraryVersion"));
		int err=h.alloc(8);h.call("NSLStandardRegisterURL",err,h.cstr("http://x/"),0);h.eq("NSLError theErr",-4199,h.readLong(err));
		int opts=h.alloc(1030);h.eq("NSLGetDefaultDialogOptions",0,h.call("NSLGetDefaultDialogOptions",opts));
		h.eq("NSLGetDefaultDialogOptions NULL",-4176,h.call("NSLGetDefaultDialogOptions",0));
		int url=h.alloc(4);h.memory.writeLong(url,1);
		h.eq("NSLStandardGetURL cancelled",-128,h.call("NSLStandardGetURL",opts,0,0,0,h.cstr("http"),url));h.eq("no URL",0,h.readLong(url));
		int svc=h.alloc(4),svcLen=h.alloc(2);int u=h.cstr("afp://server");
		h.eq("NSLGetServiceFromURL",0,h.call("NSLGetServiceFromURL",u,svc,svcLen));h.eq("scheme length",3,h.readWord(svcLen));
		int enc=h.alloc(64),encLen=h.alloc(2),changed=h.alloc(1);h.memory.writeWord(encLen,64);
		h.eq("NSLHexEncodeText",0,h.call("NSLHexEncodeText",h.cstr("a b"),3,enc,encLen,changed));h.eq("encoded","a%20b",new String(h.memory.readBytes(enc,h.readWord(encLen)),"US-ASCII"));
		h.eq("FBCCreateSearchSession",-30501,(short)h.call("FBCCreateSearchSession",ref));
		h.eq("FBCVolumeIsIndexed",0,h.call("FBCVolumeIsIndexed",-1));
		h.eq("LALibraryVersion",0,h.call("LALibraryVersion"));
		h.eq("LAOpenAnalysisContext",-6986,h.call("LAOpenAnalysisContext",0,ref));
		h.eq("DCMLibraryVersion",0,h.call("DCMLibraryVersion"));
		h.eq("DCMCreateDictionaryIterator",0,h.call("DCMCreateDictionaryIterator",ref));int it=h.readLong(ref);
		h.eq("DCMCountObjectIterator",0,h.call("DCMCountObjectIterator",it));
		h.eq("DCMIterateObject",-7126,h.call("DCMIterateObject",it,h.alloc(4)));
		h.eq("DCMDisposeObjectIterator",0,h.call("DCMDisposeObjectIterator",it));
		int info=h.alloc(26);h.memory.writeLong(info,1);h.memory.fill(info+4,22,0xff);
		h.call("FNSSysInfoGet",info);h.eq("FontSync version",0,h.readWord(info+24));h.eq("version kept",1,h.readLong(info));
		h.eq("FNSReferenceCreate",-29581,h.call("FNSReferenceCreate",0,0,ref));
		h.eq("SecMacHasSignature",0,h.call("SecMacHasSignature",0,0));
		h.eq("CMValidImage",-181,h.call("CMValidImage",0));
	}

	/** NameRegistryLib (PpcNameRegistry): the root and "device-tree", lookups, paths, properties, iteration, and a search for a
	 *  property no entry has (Acrobat's Web Buy looks for "local-mac-address") ending with done set. */
	static void nameRegistry(PpcCarbonHarness h) throws Exception {
		int id=h.alloc(16),other=h.alloc(16),out=h.alloc(64),size=h.alloc(4),done=h.alloc(1),cookie=h.alloc(4);
		h.eq("RegistryEntryIDInit",0,h.call("RegistryEntryIDInit",id));
		h.eq("absolute lookup",0,h.call("RegistryCStrEntryLookup",0,h.cstr("Devices:device-tree"),id));
		h.eq("relative lookup from the root",0,h.call("RegistryCStrEntryLookup",0,h.cstr("device-tree"),other));
		h.eq("same entry",1,h.call("RegistryEntryIDCompare",id,other)&0xff);
		h.eq("missing path",-2550,h.call("RegistryCStrEntryLookup",0,h.cstr("Devices:pci"),other));
		h.eq("RegistryEntryToPathSize",0,h.call("RegistryEntryToPathSize",id,size));h.eq("path size","Devices:device-tree".length()+1,h.readLong(size));
		h.eq("RegistryCStrEntryToPath",0,h.call("RegistryCStrEntryToPath",id,out,64));h.eq("path","Devices:device-tree",h.readC(out));
		h.eq("buffer too small",-2551,h.call("RegistryCStrEntryToPath",id,out,4));
		h.eq("RegistryCStrEntryToName",0,h.call("RegistryCStrEntryToName",id,other,out,done));h.eq("name","device-tree",h.readC(out));h.eq("not the root",0,h.readByte(done));
		// properties
		h.eq("no such property",-2539,h.call("RegistryPropertyGetSize",id,h.cstr("model"),size));
		h.eq("RegistryPropertyCreate",0,h.call("RegistryPropertyCreate",id,h.cstr("hz-test"),h.cstr("abc"),4));
		h.eq("twice",-2553,h.call("RegistryPropertyCreate",id,h.cstr("hz-test"),h.cstr("abc"),4));
		h.eq("RegistryPropertyGetSize",0,h.call("RegistryPropertyGetSize",id,h.cstr("hz-test"),size));h.eq("size",4,h.readLong(size));
		h.memory.writeLong(size,2);h.eq("truncated",-2543,h.call("RegistryPropertyGet",id,h.cstr("hz-test"),out,size));h.eq("actual size back",4,h.readLong(size));
		h.memory.writeLong(size,16);h.eq("RegistryPropertyGet",0,h.call("RegistryPropertyGet",id,h.cstr("hz-test"),out,size));h.eq("value","abc",h.readC(out));
		h.eq("RegistryPropertyIterateCreate",0,h.call("RegistryPropertyIterateCreate",id,cookie));
		h.eq("RegistryPropertyIterate",0,h.call("RegistryPropertyIterate",cookie,out,done));h.eq("property name","hz-test",h.readC(out));h.eq("more",0,h.readByte(done));
		h.call("RegistryPropertyIterate",cookie,out,done);h.eq("properties done",1,h.readByte(done));
		h.call("RegistryPropertyIterateDispose",cookie);
		// entry iteration (from the root, descendants) and search
		h.eq("RegistryEntryIterateCreate",0,h.call("RegistryEntryIterateCreate",cookie));
		h.eq("RegistryEntryIterate",0,h.call("RegistryEntryIterate",cookie,5,other,done));h.eq("first descendant",1,h.call("RegistryEntryIDCompare",id,other)&0xff);h.eq("not done",0,h.readByte(done));
		h.call("RegistryEntryIterate",cookie,1,other,done);h.eq("iteration done",1,h.readByte(done));
		h.eq("RegistryEntryIterateSet",0,h.call("RegistryEntryIterateSet",cookie,id));
		h.eq("RegistryEntrySearch",0,h.call("RegistryEntrySearch",cookie,2,other,done,h.cstr("local-mac-address"),0,0));h.eq("nothing has a MAC address",1,h.readByte(done));
		h.eq("RegistryEntryIterateSet back",0,h.call("RegistryEntryIterateSet",cookie,id));
		h.call("RegistryEntryIterate",cookie,2,other,done); // to the root
		h.eq("search descendants",0,h.call("RegistryEntrySearch",cookie,5,other,done,h.cstr("hz-test"),0,0));h.eq("found",0,h.readByte(done));h.eq("the entry with it",1,h.call("RegistryEntryIDCompare",id,other)&0xff);
		h.call("RegistryEntryIterateDispose",cookie);h.eq("cookie cleared",0,h.readLong(cookie));
		h.eq("RegistryPropertyDelete",0,h.call("RegistryPropertyDelete",id,h.cstr("hz-test")));
		// a new entry under device-tree
		h.eq("RegistryCStrEntryCreate",0,h.call("RegistryCStrEntryCreate",id,h.cstr("hz"),other));
		h.call("RegistryCStrEntryToPath",other,out,64);h.eq("new entry's path","Devices:device-tree:hz",h.readC(out));
		h.eq("RegistryEntryDelete",0,h.call("RegistryEntryDelete",other));h.eq("deleted entry",-2538,h.call("RegistryEntryToPathSize",other,size));
		h.eq("RegistryEntryIDDispose",0,h.call("RegistryEntryIDDispose",id));h.eq("disposed ID",-2538,h.call("RegistryEntryToPathSize",id,size));
	}

	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("NameRegistry",PpcCarbonUtilitiesTest::nameRegistry);
		PpcCarbonHarness.run("Math64",PpcCarbonUtilitiesTest::math64);
		PpcCarbonHarness.run("LongDouble",PpcCarbonUtilitiesTest::longDouble);
		PpcCarbonHarness.run("Atomics",PpcCarbonUtilitiesTest::atomics);
		PpcCarbonHarness.run("Strings",PpcCarbonUtilitiesTest::strings);
		PpcCarbonHarness.run("Unicode",PpcCarbonUtilitiesTest::unicode);
		PpcCarbonHarness.run("KeyTranslate",PpcCarbonUtilitiesTest::keys);
		PpcCarbonHarness.run("Time",PpcCarbonUtilitiesTest::time);
		PpcCarbonHarness.run("Locales",PpcCarbonUtilitiesTest::locales);
		PpcCarbonHarness.run("SystemGlue",PpcCarbonUtilitiesTest::system);
		PpcCarbonHarness.run("AbsentServices",PpcCarbonUtilitiesTest::absent);
		System.exit(0);
	}
}
