import java.io.File;

/**
 * Object Support Library in Pack8: AEInstallObjectAccessor / AEResolve call the program's accessor with the specifier's
 * class, container type, key form and key data; AEDisposeToken goes through the dispose-token callback; a formTest
 * specifier is resolved by counting the elements (count callback), fetching each by index and asking the compare
 * callback, giving a list of the tokens that pass. Run with a display.
 */
public class App68kOslTest {
	static void pack8(Mini68kAssembler a,int selector){a.w(0x303c,selector,0xa816);}
	/** AEPutParamPtr(record at A5+rec, keyword, type, data at label (or nil), size) */
	static void putKey(Mini68kAssembler a,int rec,int keyword,int type,String dataLabel,int size){
		a.w(0x4267,0x486d,rec&0xffff).l(0x2f3c0000|(keyword>>>16)).w(keyword&0xffff).l(0x2f3c0000|(type>>>16)).w(type&0xffff);
		if(dataLabel==null)a.w(0x42a7);else a.peaPc(dataLabel);
		a.w(0x2f3c).l(size);pack8(a,0x0a0f);a.w(0x4a5f);
	}
	static byte[] code1(){
		Mini68kAssembler a=new Mini68kAssembler(0);
		a.w(0x0000,0x0001);
		a.label("main");
		a.w(0x486d,0xfffc,0xa86e);
		for(int off:new int[]{-656,-660,-664,-748})a.w(0x42ad,off&0xffff);
		// AEInstallSpecialHandler(keySelectProc, selproc, false): the program's own selector dispatcher (a linked-in OSL) sees the OSL
		// selectors first and chains the ones it leaves alone to Pack8's dispatcher through A1, as HyperCard 2.2's does
		a.w(0x4267,0x2f3c,0x7365,0x6c68);a.peaPc("selproc");a.w(0x4267);pack8(a,0x0500);a.w(0x4a5f);
		// AEInstallObjectAccessor('cwin', typeNull, accessor, 0, false)
		a.w(0x4267,0x2f3c,0x6377,0x696e,0x2f3c,0x6e75,0x6c6c);a.peaPc("accessor");a.w(0x42a7,0x4267);pack8(a,0x0937);a.w(0x3b5f,0xfd24); // -732
		// AESetObjectCallbacks(compare, count, disposeToken, 0, 0, 0, 0)
		a.w(0x4267);a.peaPc("compare");a.peaPc("count");a.peaPc("dispose");a.w(0x42a7,0x42a7,0x42a7,0x42a7);pack8(a,0x0e35);a.w(0x4a5f);
		// specifier 1: element 1 of class 'cwin' in the application (typeNull container)
		a.w(0x4267,0x42a7,0x42a7,0x3f3c,0x0100,0x486d,0xfd98);pack8(a,0x0706);a.w(0x4a5f);            // AECreateList(nil,0,true, VAR record -616)
		putKey(a,-616,0x77616e74,0x74797065,"cwin",4);                                              // want
		putKey(a,-616,0x66726f6d,0x6e756c6c,null,0);                                                 // from = null
		putKey(a,-616,0x666f726d,0x656e756d,"indx",4);                                              // form
		putKey(a,-616,0x73656c64,0x6c6f6e67,"one",4);                                               // seld = 1
		a.w(0x4267,0x486d,0xfd98,0x2f3c,0x6f62,0x6a20,0x486d,0xfd88);pack8(a,0x0603);a.w(0x4a5f);   // AECoerceDesc(record,'obj ', VAR spec -632)
		a.w(0x4267,0x486d,0xfd88,0x4267,0x486d,0xfd90);pack8(a,0x0536);a.w(0x3b5f,0xfd86);          // AEResolve(spec, 0, VAR token -624) -> -634
		a.w(0x2b6d,0xfd90,0xfd20,0x206d,0xfd94,0x2050,0x2b50,0xfd1c);                               // token type -> -736, its data long -> -740
		a.w(0x4267,0x486d,0xfd90);pack8(a,0x023a);a.w(0x4a5f);                                      // AEDisposeToken(token)
		// specifier 2: every 'cwin' whose (examined object) = 2
		a.w(0x4267,0x42a7,0x42a7,0x3f3c,0x0100,0x486d,0xfd60);pack8(a,0x0706);a.w(0x4a5f);            // cmpd record -672
		putKey(a,-672,0x72656c6f,0x656e756d,"equal",4);
		putKey(a,-672,0x6f626a31,0x65786d6e,null,0);
		putKey(a,-672,0x6f626a32,0x6c6f6e67,"two",4);
		a.w(0x4267,0x486d,0xfd60,0x2f3c,0x636d,0x7064,0x486d,0xfd58);pack8(a,0x0603);a.w(0x4a5f);   // -> 'cmpd' desc -680
		a.w(0x4267,0x42a7,0x42a7,0x3f3c,0x0100,0x486d,0xfd50);pack8(a,0x0706);a.w(0x4a5f);            // record2 -688
		putKey(a,-688,0x77616e74,0x74797065,"cwin",4);
		putKey(a,-688,0x66726f6d,0x6e756c6c,null,0);
		putKey(a,-688,0x666f726d,0x656e756d,"test",4);
		a.w(0x4267,0x486d,0xfd50,0x2f3c,0x7365,0x6c64,0x486d,0xfd58);pack8(a,0x0610);a.w(0x4a5f);   // AEPutParamDesc(record2,'seld',cmpd)
		a.w(0x4267,0x486d,0xfd50,0x2f3c,0x6f62,0x6a20,0x486d,0xfd48);pack8(a,0x0603);a.w(0x4a5f);   // -> spec2 -696
		a.w(0x4267,0x486d,0xfd48,0x4267,0x486d,0xfd40);pack8(a,0x0536);a.w(0x3b5f,0xfd3e,0x2b6d,0xfd40,0xfd18); // AEResolve(spec2, 0, VAR token2 -704) -> -706; its type -> -744
		a.w(0x4267,0x486d,0xfd40,0x486d,0xfd38);pack8(a,0x0407);a.w(0x4a5f);                        // AECountItems(token2, VAR -712)
		// AEGetNthPtr(token2, 1, typeWildCard, VAR keyword -716, VAR type -720, data -724, 4, VAR actual -728)
		a.w(0x4267,0x486d,0xfd40,0x2f3c,0x0000,0x0001,0x2f3c,0x2a2a,0x2a2a,0x486d,0xfd34,0x486d,0xfd30,0x486d,0xfd2c,0x2f3c,0x0000,0x0004,0x486d,0xfd28);pack8(a,0x100a);a.w(0x4a5f);
		a.w(0x4267,0x486d,0xfd40);pack8(a,0x023a);a.w(0x4a5f);                                      // AEDisposeToken(token2): each item through the callback
		a.w(0x3b7c,0x1234,0xfe5c,0xa9f4);                                                           // done -420; ExitToShell
		a.label("selproc");a.w(0x52ad,0xfd14,0x4ed1);                                                // chained -748; JMP (A1)
		// pascal OSErr accessor(desiredClass, container, containerClass, form, selectionData, VAR value, refcon)
		a.label("accessor");
		a.w(0x4e56,0x0000,0x52ad,0xfd70);                                                           // calls -656
		a.w(0x2b6e,0x0020,0xfd80,0x2b6e,0x0018,0xfd7c,0x2b6e,0x0014,0xfd78);                        // desiredClass -640, containerClass -644, form -648
		a.w(0x206e,0x0010,0x2068,0x0004,0x2050,0x2b50,0xfd74);                                      // seld data long -> -652
		a.w(0x4267,0x2f3c,0x746f,0x6b6e,0x486d,0xfd74,0x2f3c,0x0000,0x0004,0x2f2e,0x000c);pack8(a,0x0825);a.w(0x4a5f); // AECreateDesc('tokn', &index, 4, value)
		a.w(0x426e,0x0024,0x4e5e,0x205f,0xdefc,0x001c,0x4ed0);
		// pascal OSErr dispose(VAR token)
		a.label("dispose");
		a.w(0x4e56,0x0000,0x52ad,0xfd6c);                                                           // disposals -660
		a.w(0x4267,0x2f2e,0x0008);pack8(a,0x0204);a.w(0x4a5f);                                      // AEDisposeDesc(token)
		a.w(0x426e,0x000c,0x4e5e,0x205f,0x588f,0x4ed0);
		// pascal OSErr count(desiredType, containerClass, container, VAR result)
		a.label("count");
		a.w(0x4e56,0x0000,0x52ad,0xfd68,0x206e,0x0008,0x20bc,0x0000,0x0003);                        // counts -664; result = 3
		a.w(0x426e,0x0018,0x4e5e,0x205f,0xdefc,0x0010,0x4ed0);
		// pascal OSErr compare(oper, obj1, obj2, VAR result: Boolean): equal when both hold the same long
		a.label("compare");
		a.w(0x4e56,0x0000,0x206e,0x0010,0x2068,0x0004,0x2050,0x2210,0x206e,0x000c,0x2068,0x0004,0x2050,0x2410);
		a.w(0xb282,0x57c0,0x4400,0x206e,0x0008,0x1080,0x426e,0x0018,0x4e5e,0x205f,0xdefc,0x0010,0x4ed0);
		a.label("cwin");a.w(0x6377,0x696e);a.label("indx");a.w(0x696e,0x6478);a.label("one");a.l(1);a.label("two");a.l(2);
		a.label("equal");a.w(0x3d20,0x2020);a.label("test");a.w(0x7465,0x7374);
		return a.assemble();
	}

	public static void main(String[] args) throws Exception {
		File dir=new File(System.getProperty("java.io.tmpdir"),"hz68k-test");dir.mkdirs();
		File file=new File(dir,"OslApp");
		ResourceFile68k rf=new ResourceFile68k(file);
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),0,null,0,App68kSmokeTest.code0()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("CODE"),1,"Main",0,code1()));
		rf.add(new ResourceFile68k.Resource(ResourceFile68k.fourcc("SIZE"),-1,null,0,new byte[]{0x58,0,0,4,0,0,0,4,0,0}));
		rf.write();
		MacApp68k process=MacApp68k.launch(file,null);
		process.thread.join(10000);
		if(!process.finished)throw new AssertionError("the program did not finish: "+process.exitMessage);
		int a5=process.a5;M68kMemory m=process.memory;
		int marker=m.readWord(a5-420),install=(short)m.readWord(a5-732),resolve1=(short)m.readWord(a5-634),calls=m.readLong(a5-656),cls=m.readLong(a5-640),containerClass=m.readLong(a5-644),form=m.readLong(a5-648),index=m.readLong(a5-652),tokenType=m.readLong(a5-736),tokenValue=m.readLong(a5-740);
		int disposals=m.readLong(a5-660),counts=m.readLong(a5-664),chained=m.readLong(a5-748),resolve2=(short)m.readWord(a5-706),listType=m.readLong(a5-744),items=m.readLong(a5-712),itemType=m.readLong(a5-720),itemValue=m.readLong(a5-724);
		System.out.println("marker=$"+Integer.toHexString(marker)+" install="+install+" resolve1="+resolve1+" accessor calls="+calls+" class="+AppleEvents68k.fourcc(cls)+" container="+AppleEvents68k.fourcc(containerClass)+" form="+AppleEvents68k.fourcc(form)+" index="+index+" token="+AppleEvents68k.fourcc(tokenType)+"="+tokenValue+" disposals="+disposals+" counts="+counts+" resolve2="+resolve2+" list="+AppleEvents68k.fourcc(listType)+" items="+items+" item="+AppleEvents68k.fourcc(itemType)+"="+itemValue);
		if(marker!=0x1234)throw new AssertionError("the program did not reach its end: "+process.exitMessage);
		if(install!=0||resolve1!=0)throw new AssertionError("AEInstallObjectAccessor/AEResolve failed: "+install+"/"+resolve1);
		if(tokenType!=0x746f6b6e||tokenValue!=1||cls!=0x6377696e||containerClass!=0x6e756c6c||form!=0x696e6478)throw new AssertionError("the accessor was not called with the specifier's class/container/form/index");
		if(resolve2!=0||listType!=0x6c697374||items!=1||itemType!=0x746f6b6e||itemValue!=2)throw new AssertionError("the whose clause did not give a list holding the token of element 2");
		if(counts!=1||calls!=4)throw new AssertionError("expected one count and 4 accessor calls (1 + 3 elements), got "+counts+"/"+calls);
		if(disposals<4)throw new AssertionError("tokens must be disposed through the dispose-token callback: "+disposals);
		if(chained!=6)throw new AssertionError("the keySelectProc must see the 6 OSL calls (install, callbacks, 2 resolves, 2 dispose-tokens) and chain them through A1: "+chained);
		System.out.println("68K OSL test passed ("+process.cpu.instructions+" instructions).");
		System.exit(0);
	}
}
