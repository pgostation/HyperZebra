import java.util.Arrays;
/**
 * Checks HyperZebra's synthetic System file (SystemResources68k): the resource
 * IDs a real System file provides, the Inside Macintosh layouts of the
 * international records, and the definition-procedure stubs, which are run on
 * the 68K CPU to prove they honour the Pascal calling convention of their
 * kind. Headless: no display needed.
 */
public class SystemResources68kTest {
	static int failures;
	static void check(boolean ok,String what){if(ok)System.out.println("  ok  "+what);else{failures++;System.out.println("  FAIL "+what);}}
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	public static void main(String[] args) throws Exception {
		ResourceFile68k roman=SystemResources68k.build(StackTextEncoding.ROMAN),japanese=SystemResources68k.build(StackTextEncoding.JAPANESE);

		System.out.println("resource IDs of a real System file");
		for(String key:new String[]{"WDEF 0","WDEF 1","CDEF 0","CDEF 1","CDEF 63","MDEF 0","LDEF 0","MBDF 0","CURS 1","CURS 2","CURS 3","CURS 4","CURS -6078","CURS -6077","CURS -6076","CURS -6075","CURS -6074","CURS -6073","CURS -6072","CURS -5760","acur -6078","PAT# 0","PAT  16","PAT  17","ICON 0","ICON 1","ICON 2",
				"itl0 0","itl1 0","itl0 16384","itl1 16384","itlb 0","itlb 1","itlc 0","snd  1","vers 1","MENU -16490"}){
			String type=key.substring(0,4);int id=Integer.parseInt(key.substring(5));
			check(roman.get(fourcc(type),id)!=null,"'"+type+"' "+id+" present");
		}
		// Standard File dialogs: programs load them before asking for a file (六角大王 5.5 took a missing DLOG -3999 for "out of memory" on Save As)
		for(int[] d:new int[][]{{-4000,10},{-3999,10},{-6042,9},{-6043,12}}){ResourceFile68k.Resource dlog=roman.get(fourcc("DLOG"),d[0]),ditl=roman.get(fourcc("DITL"),d[0]);
			check(dlog!=null&&dlog.data().length==24&&(short)u2(dlog.data(),18)==d[0]&&ditl!=null&&u2(ditl.data(),0)+1==d[1],"DLOG/DITL "+d[0]+": Standard File dialog, "+d[1]+" items");}
		for(int label=0;label<8;label++){ResourceFile68k.Resource r=roman.get(fourcc("lstr"),SystemResources68k.LABEL_STRING_ID+label);check(r!=null&&r.data().length==32&&(r.data()[0]&0xff)>0&&(r.data()[0]&0xff)<32,"'lstr' "+(SystemResources68k.LABEL_STRING_ID+label)+": label "+label+"'s name, a Str31");}
		for(ResourceFile68k.Resource r:roman.ofType(fourcc("WDEF")))check((r.attributes&ResourceFile68k.RES_SYS_HEAP)!=0&&(r.attributes&ResourceFile68k.RES_LOCKED)!=0,"WDEF "+r.id+" is sysHeap+locked");

		byte[] ppat=roman.get(fourcc("ppat"),16).data();int map=u2(ppat,2)<<16|u2(ppat,4),table=u2(ppat,map+42)<<16|u2(ppat,map+44);
		check(u2(ppat,0)==1&&(u2(ppat,map+4)&0x8000)!=0&&u2(ppat,map+10)==8&&u2(ppat,map+12)==8&&u2(ppat,map+32)==1&&table+8+16==ppat.length&&u2(ppat,table+6)==1,
			"ppat 16 (colour desktop pattern): type 1, an 8x8 1-bit PixMap with a 2-colour table");

		System.out.println("cursors");
		for(ResourceFile68k.Resource r:roman.ofType(fourcc("CURS"))){byte[] d=r.data();boolean visible=false;for(int i=0;i<64;i++)visible|=d[i]!=0;
			check(d.length==68&&visible&&(short)u2(d,64)>=0&&(short)u2(d,64)<16&&(short)u2(d,66)>=0&&(short)u2(d,66)<16,"CURS "+r.id+" is 68 bytes, visible, hot spot inside");}
		byte[] acur=roman.get(fourcc("acur"),-6078).data();
		check(acur.length==36&&u2(acur,0)==8&&(short)u2(acur,4)==4&&(short)u2(acur,8)==-6078&&(short)u2(acur,32)==-6072,"acur -6078: 8 frames, CURS IDs 4, -6078..-6072 in the high words");
		byte[][] frames=new byte[8][];for(int i=0;i<8;i++)frames[i]=roman.get(fourcc("CURS"),(short)u2(acur,4+i*4)).data();
		boolean distinct=true;for(int i=0;i<8&&distinct;i++)for(int j=i+1;j<8;j++)if(Arrays.equals(frames[i],frames[j])){distinct=false;break;}
		check(distinct,"the 8 watch frames differ");

		System.out.println("Intl0Rec layout");
		byte[] us=roman.get(fourcc("itl0"),0).data(),jp=roman.get(fourcc("itl0"),SystemResources68k.JAPANESE_ITL).data();
		check(us.length==32&&jp.length==32,"32-byte records");
		check(us[0]=='.'&&us[1]==','&&us[2]==';'&&us[3]=='$'&&us[4]==0,"US decimalPt/thousSep/listSep/currSym");
		check((us[6]&0xff)==0xd0&&us[7]==0&&us[9]=='/'&&(us[10]&0xff)==0xff&&us[11]==0x60,"US currFmt, dateOrder mdy, dateSep '/', 12-hour, timeFmt");
		check(us[12]==' '&&us[13]=='A'&&us[14]=='M'&&us[16]==' '&&us[17]=='P'&&us[18]=='M'&&us[20]==':',"US mornStr/eveStr/timeSep at 12/16/20");
		check(us[29]==0&&us[30]==0&&us[31]==1,"US metricSys false, intl0Vers = region 0 version 1");
		check(jp[3]==0x5c&&jp[7]==2&&jp[9]=='.'&&jp[10]==1&&(jp[29]&0xff)==0xff&&jp[30]==14&&jp[31]==1,"Japanese yen, ymd, '.', 24-hour, metric, region 14");

		System.out.println("Intl1Rec layout");
		byte[] us1=roman.get(fourcc("itl1"),0).data(),jp1=roman.get(fourcc("itl1"),SystemResources68k.JAPANESE_ITL).data();
		check(us1.length==332&&jp1.length==332,"7 Str15 days + 12 Str15 months + 4 flags + 5 x 4 chars + version + RTS = 332 bytes");
		check(us1[0]==6&&new String(us1,1,6,"ISO-8859-1").equals("Sunday")&&us1[7*16]==7&&new String(us1,7*16+1,7,"ISO-8859-1").equals("January"),"US day and month names");
		check(us1[304]==0&&(us1[305]&0xff)==0xff&&us1[306]==0&&us1[307]==3,"US suppressDay/lngDateFmt/dayLeading0/abbrLen");
		check(us1[308]==0&&us1[312]==','&&us1[313]==' '&&us1[314]==0&&us1[316]==' '&&us1[317]==0&&us1[320]==','&&us1[321]==' '&&us1[324]==0,"US st0..st4 are 4-char arrays: \"\", \", \", \" \", \", \", \"\"");
		check(us1[328]==0&&us1[329]==1&&(us1[330]&0xff)==0x4e&&us1[331]==0x75,"US intl1Vers 1, localRtn RTS");
		check(jp1[0]==6&&(jp1[1]&0xff)==0x93&&(jp1[2]&0xff)==0xfa,"Japanese day names in Shift-JIS (日)");
		check(jp1[7*16]==1&&jp1[7*16+1]=='1'&&jp1[18*16]==2&&jp1[18*16+1]=='1'&&jp1[18*16+2]=='2',"Japanese months are numbers");
		check(jp1[307]==4&&(jp1[312]&0xff)==0x94&&(jp1[313]&0xff)==0x4e&&jp1[314]==' '&&jp1[315]==0&&jp1[328]==14,"Japanese abbrLen 4, st1 = 年, region 14");

		System.out.println("script bundle and configuration");
		byte[] b0=roman.get(fourcc("itlb"),0).data(),b1=roman.get(fourcc("itlb"),1).data();
		check(b0.length==50&&b1.length==50,"ItlbRecord + ItlbExtRecord = 50 bytes");
		check(u2(b0,0)==0&&u2(b0,2)==0&&u2(b0,12)==0&&u2(b0,36)==16383&&u2(b0,38)==12&&u2(b0,40)==3&&u2(b0,42)==12,"Roman: itl0/itl1 0, langEnglish, system font Chicago 12, application font Geneva 12");
		check(u2(b1,0)==16384&&u2(b1,2)==16384&&u2(b1,12)==11&&u2(b1,16)==16385&&u2(b1,36)==16384,"Japanese: itl0/itl1 16384, langJapanese, KCHR 16385, system font 16384");
		byte[] c0=roman.get(fourcc("itlc"),0).data(),c1=japanese.get(fourcc("itlc"),0).data();
		check(c0.length==48&&u2(c0,0)==0&&u2(c0,12)==0,"Roman program: itlc system script smRoman, region verUS");
		check(u2(c1,0)==1&&(c1[5]&0xff)==0xff&&u2(c1,12)==14,"Japanese program: itlc system script smJapanese, intlForce, region verJapan");

		System.out.println("keyboard layout");
		byte[] k0=roman.get(fourcc("KCHR"),0).data();
		check(k0!=null&&roman.get(fourcc("KCHR"),16385)!=null,"KCHR 0 (U.S.) and 16385 (itlbKeys of the Japanese bundle) present");
		int tables=u2(k0,2+256),dead=2+256+2+tables*128,deadKeys=u2(k0,dead);
		int end=dead+2,optionE=-1;
		for(int i=0;i<deadKeys&&end+4<=k0.length;i++){int n=u2(k0,end+2);if((k0[end]&0xff)==4&&(k0[end+1]&0xff)==14)optionE=end;end+=4+n*2+2;}
		check(u2(k0,0)==0&&tables==6&&deadKeys==5&&end==k0.length,"version 0, modifier table, 6 key tables, 5 dead-key records parsing to the exact length ("+k0.length+" bytes)");
		check(k0[2+0x02]==1&&k0[2+0x04]==2&&k0[2+0x10]==3&&k0[2+0x01]==0&&k0[2+0x08]==4&&k0[2+0x0a]==5&&k0[2+0x0c]==5&&k0[2+0x18]==3,
			"modifier byte -> table: shift 1, caps lock 2, control 3, option 4, shift/caps-option 5, command uses the plain table, control wins over option");
		int plain=2+256+2;
		check((k0[plain+512+8]&0xff)==0x8d&&(k0[plain+512+19]&0xff)==0xaa&&(k0[plain+640+8]&0xff)==0x82&&(k0[plain+512+14]&0xff)==0xab,"Option layer (Mac Roman): option-c \u00e7, option-2 \u2122, shift-option-c \u00c7, option-e is the \u00b4 dead key");
		boolean eAcute=false;if(optionE>=0){int n=u2(k0,optionE+2);for(int i=0;i<n;i++)eAcute|=k0[optionE+4+i*2]=='e'&&(k0[optionE+5+i*2]&0xff)==0x8e;
			eAcute&=k0[optionE+4+n*2]==0&&(k0[optionE+5+n*2]&0xff)==0xab;}
		check(eAcute,"dead key option-e (table 4, key 14): e -> \u00e9, no match -> \u00b4");
		check((k0[plain+36]&0xff)==13&&(k0[plain+76]&0xff)==3&&(k0[plain+48]&0xff)==9&&(k0[plain+51]&0xff)==8&&(k0[plain+53]&0xff)==0x1b,"Return 36 -> CR, Enter 76 -> 3, Tab 48, Delete 51, Escape 53");
		check(k0[plain+0]=='a'&&k0[plain+128]=='A'&&k0[plain+256]=='A'&&k0[plain+384]==1&&k0[plain+18]=='1'&&k0[plain+128+18]=='!'&&k0[plain+256+18]=='1',"a/A/A/^A across the tables, 1 shifts to ! but not under caps lock");
		check(SystemResources68k.keyChar(36,false,false,false)==13&&SystemResources68k.keyChar(46,true,false,false)=='M'&&SystemResources68k.keyChar(123,false,false,false)==0x1c,"keyChar agrees with the tables (Return, shift-m, left arrow)");

		System.out.println("generic icon families and decompressor stubs");
		for(int id:new int[]{-4000,-3999,-3998,-3997,-3996,-3995,-3993,-3991,-3985,-3984,-3983,-3970}){
			byte[] icn=roman.get(fourcc("ICN#"),id).data(),icl8=roman.get(fourcc("icl8"),id).data(),icl4=roman.get(fourcc("icl4"),id).data(),
				ics=roman.get(fourcc("ics#"),id).data(),ics8=roman.get(fourcc("ics8"),id).data(),ics4=roman.get(fourcc("ics4"),id).data();
			boolean masked=false;for(int i=128;i<256;i++)masked|=icn[i]!=0;
			check(icn.length==256&&icl8.length==1024&&icl4.length==512&&ics.length==64&&ics8.length==256&&ics4.length==128&&masked,"icon family "+id+": ICN#/icl8/icl4/ics#/ics8/ics4 sizes, a mask");
		}
		for(int id=0;id<=2;id++){byte[] d=roman.get(fourcc("dcmp"),id).data();
			check(u2(d,0)==0x2f00&&u2(d,2)==0x203c&&(u2(d,4)<<16|u2(d,6))==(ResourceManager68k.DCMP_SELECTOR|id)&&u2(d,8)==0xa822&&u2(d,10)==0x4e75,"dcmp "+id+" calls _ResourceDispatch with its private selector");}

		byte[] finderIcon=SystemIcons68k.systemFileIcon(fourcc("FNDR"),fourcc("ICN#")),finderSmall=SystemIcons68k.systemFileIcon(fourcc("FNDR"),fourcc("ics8"));
		check(finderIcon!=null&&finderIcon.length==256&&finderSmall!=null&&finderSmall.length==256&&SystemIcons68k.systemFileIcon(fourcc("dfil"),fourcc("icl4")).length==512
			&&SystemIcons68k.systemFileIcon(fourcc("TEXT"),fourcc("ICN#"))==null,"'MACS' icons for the Desktop Database: the Finder, desk accessories; none for other types");

		System.out.println("keyboard picture (KCAP) for Key Caps");
		{byte[] k=roman.get(fourcc("KCAP"),KeyboardLayout68k.KEYBOARD_TYPE).data();
			int o=16,arrays=u2(k,o),keys=0;o+=2;java.util.Set<Integer> codes=new java.util.HashSet<Integer>();boolean inside=true;
			int width=(short)u2(k,6)-(short)u2(k,2),height=(short)u2(k,4)-(short)u2(k,0);
			for(int a=0;a<arrays;a++){int shapes=u2(k,o)+1;o+=2;int sv=(short)u2(k,o),sh=(short)u2(k,o+2);o+=4*shapes;int n=u2(k,o)+1;o+=2;int v=0,h=0;
				for(int i=0;i<n;i++){codes.add(k[o+1]&0xff);v+=(short)u2(k,o+2);h+=(short)u2(k,o+4);o+=6;keys++;inside&=v>=0&&h>=0&&v+sv<=height&&h+sh<=width;}}
			check(o==k.length,"KCAP parses to its exact length ("+k.length+" bytes, "+arrays+" shape arrays)");
			check(keys>=100&&inside&&codes.contains(0x00)&&codes.contains(0x31)&&codes.contains(0x24)&&codes.contains(0x7a)&&codes.contains(0x4c),"KCAP: "+keys+" keys inside the keyboard (a, space, Return, F1, Enter)");}

		System.out.println("definition procedure stubs on the CPU");
		checkNativeDefStub(roman.get(fourcc("WDEF"),0).data(),ResourceManager68k.WDEF_SELECTOR,"WDEF 0 (varCode, window, message, param): LONGINT, served natively");
		checkNativeDefStub(roman.get(fourcc("CDEF"),0).data(),ResourceManager68k.CDEF_SELECTOR,"CDEF 0 (varCode, control, message, param): LONGINT, served natively");
		checkNativeDefStub(roman.get(fourcc("CDEF"),1).data(),ResourceManager68k.CDEF_SELECTOR|1,"CDEF 1 (varCode, control, message, param): LONGINT, served natively");
		checkStub(roman.get(fourcc("WDEF"),1).data(),12,true,"WDEF 1 (varCode, window, message, param): LONGINT");
		checkStub(roman.get(fourcc("CDEF"),63).data(),12,true,"CDEF 63 (varCode, control, message, param): LONGINT");
		checkNativeMdefStub(roman.get(fourcc("MDEF"),0).data(),"MDEF 0 (message, menu, rect, hitPt, whichItem), served natively");
		checkStub(roman.get(fourcc("LDEF"),0).data(),20,false,"LDEF(message, select, rect, cell, dataOffset, dataLen, list)");
		checkStub(roman.get(fourcc("MBDF"),0).data(),10,true,"MBDF(selector, message, param1, param2): LONGINT");

		System.out.println(failures==0?"SystemResources68kTest passed":failures+" failure(s)");
		if(failures!=0)System.exit(1);
	}

	/** Pushes a result slot (functions), argumentBytes of arguments and a return address, runs the stub, and checks the stack. */
	static void checkStub(byte[] code,int argumentBytes,boolean function,String what) throws Exception {
		M68kMemory memory=new M68kMemory();
		memory.load(0x10000,code);
		M68kCpu cpu=new M68kCpu(memory,0x1000);
		int sp=0x00fff000;
		if(function){sp-=4;memory.writeLong(sp,0x12345678);}
		int resultSlot=sp;
		for(int i=0;i<argumentBytes;i+=2){sp-=2;memory.writeWord(sp,0x5555);}
		sp-=4;memory.writeLong(sp,M68kCpu.RETURN_SENTINEL);
		cpu.a[7]=sp;cpu.a[0]=0;
		cpu.run(0x10000);
		boolean ok=function?cpu.a[7]==resultSlot&&memory.readLong(resultSlot)==0:cpu.a[7]==resultSlot;
		check(ok,what+(ok?"":" (SP "+Integer.toHexString(cpu.a[7])+" expected "+Integer.toHexString(resultSlot)+")"));
	}
	/**
	 * The System WDEF 0 / CDEF 0-1 hand their call to _ResourceDispatch with a private selector: a minimal $A822 handler
	 * reads (varCode, target, message, param) under the stub's return address and writes the result the way
	 * ResourceManager68k.resourceDispatch does; the stub must then pop the 12 bytes of arguments and leave that result.
	 */
	static void checkNativeDefStub(byte[] code,int selector,String what) throws Exception {
		M68kMemory memory=new M68kMemory();
		memory.load(0x10000,code);
		int[] seen=new int[6];
		M68kCpu cpu=new M68kCpu(memory,0x1000,(c,opcode,pc)->{
			if(opcode!=0xa822)return false;
			int sp=c.a[7];seen[0]++;seen[1]=c.d[0];
			seen[2]=(short)memory.readWord(sp+14);seen[3]=memory.readLong(sp+10);seen[4]=(short)memory.readWord(sp+8);seen[5]=memory.readLong(sp+4);
			memory.writeLong(sp+16,0x0badcafe);return true;});
		int sp=0x00fff000;
		sp-=4;memory.writeLong(sp,0x12345678);int resultSlot=sp;
		sp-=2;memory.writeWord(sp,7);                    // varCode
		sp-=4;memory.writeLong(sp,0x00123456);           // WindowPtr / ControlHandle
		sp-=2;memory.writeWord(sp,3);                    // message
		sp-=4;memory.writeLong(sp,0x00abcdef);           // param
		sp-=4;memory.writeLong(sp,M68kCpu.RETURN_SENTINEL);
		cpu.a[7]=sp;cpu.a[0]=0;
		cpu.run(0x10000);
		boolean dispatched=seen[0]==1&&seen[1]==selector&&seen[2]==7&&seen[3]==0x00123456&&seen[4]==3&&seen[5]==0x00abcdef;
		boolean ok=dispatched&&cpu.a[7]==resultSlot&&memory.readLong(resultSlot)==0x0badcafe;
		check(ok,what+(ok?"":String.format(" (%d dispatch(es), D0 $%08X expected $%08X, args %d/$%X/%d/$%X, SP $%X expected $%X, result $%08X)",
			seen[0],seen[1],selector,seen[2],seen[3],seen[4],seen[5],cpu.a[7],resultSlot,memory.readLong(resultSlot))));
	}
	/** MDEF 0 hands (message, menu, rect, hitPt, whichItem) to _ResourceDispatch under its return address and pops the 18 bytes (a procedure). */
	static void checkNativeMdefStub(byte[] code,String what) throws Exception {
		M68kMemory memory=new M68kMemory();
		memory.load(0x10000,code);
		int[] seen=new int[7];
		M68kCpu cpu=new M68kCpu(memory,0x1000,(c,opcode,pc)->{
			if(opcode!=0xa822)return false;
			int sp=c.a[7];seen[0]++;seen[1]=c.d[0];
			seen[2]=(short)memory.readWord(sp+20);seen[3]=memory.readLong(sp+16);seen[4]=memory.readLong(sp+12);seen[5]=memory.readLong(sp+8);seen[6]=memory.readLong(sp+4);
			return true;});
		int sp=0x00fff000,top=sp;
		sp-=2;memory.writeWord(sp,2);                    // message: mSizeMsg
		sp-=4;memory.writeLong(sp,0x00123456);           // MenuHandle
		sp-=4;memory.writeLong(sp,0x00222222);           // menuRect
		sp-=4;memory.writeLong(sp,0x00100020);           // hitPt
		sp-=4;memory.writeLong(sp,0x00333333);           // whichItem
		sp-=4;memory.writeLong(sp,M68kCpu.RETURN_SENTINEL);
		cpu.a[7]=sp;cpu.a[0]=0;
		cpu.run(0x10000);
		boolean ok=seen[0]==1&&seen[1]==ResourceManager68k.MDEF_SELECTOR&&seen[2]==2&&seen[3]==0x00123456&&seen[4]==0x00222222&&seen[5]==0x00100020&&seen[6]==0x00333333&&cpu.a[7]==top;
		check(ok,what+(ok?"":String.format(" (%d dispatch(es), D0 $%08X, args %d/$%X/$%X/$%X/$%X, SP $%X expected $%X)",seen[0],seen[1],seen[2],seen[3],seen[4],seen[5],seen[6],cpu.a[7],top)));
	}
	static int u2(byte[] b,int o){return (b[o]&0xff)<<8|(b[o+1]&0xff);}
}
