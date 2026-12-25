import java.util.ArrayList;
import java.util.List;

/**
 * What FileMaker Pro 4.0 (a PowerPC program on InterfaceLib) needs from the Toolbox: a program whose only 68K code is an
 * Installer VISE stub (CODE 10000, no CODE 0) runs as PowerPC; the launcher in its process information is the Finder;
 * AppleTalk's MPW glue (MPPOpen, NBPSetNTE, PRegisterName ... - FileMaker registers its serial number to find a second
 * copy); and a dialog whose item list the program rebuilds itself after the dialog is made (it shrinks the Handle to the
 * count and appends 20-byte records with PtrAndHand, turning static texts into its own user items).
 */
public final class FileMakerToolboxTest {
	static ResourceFile68k.Resource res(String type,int id,byte[] data){return new ResourceFile68k.Resource(ResourceFile68k.fourcc(type),id,null,0,data);}
	static int fourcc(String s){return ResourceFile68k.fourcc(s);}

	public static void main(String[] args) throws Exception {
		AppleTalk68k.mode=AppleTalk68k.LOCAL; // this process only: the test joins no LAN
		List<ResourceFile68k.Resource> resources=new ArrayList<ResourceFile68k.Resource>();
		resources.add(res("CODE",10000,new byte[11520])); // the VISE stub: more 68K code than a "requires PowerPC" alert, no CODE 0
		// DLOG 500: (40,40)-(240,340), invisible, DITL 500: OK button, static text, edit text, user item
		resources.add(res("DLOG",500,new byte[]{0,40,0,40,0,(byte)240,1,84, 0,0, 0,0, 0,0, 0,0,0,0, 1,(byte)0xf4, 0}));
		resources.add(res("DITL",500,ClassicAppearanceDialogTest.ditl(new Object[]{10,10,30,80,4,"OK"},new Object[]{40,10,56,100,8,"Field Name"},
			new Object[]{40,110,56,300,16,""},new Object[]{70,10,90,100,0,""})));

		PpcCarbonHarness.run("FileMaker Pro 4.0",resources,h->{
			M68kMemory m=h.memory;
			// the Finder launched it (FileMaker shows its Open dialog only then)
			int psn=h.alloc(8),info=h.alloc(60),launcher=h.alloc(8);
			h.eq("GetCurrentProcess",0,(short)h.call("GetCurrentProcess",psn));
			m.writeLong(info,60);
			h.eq("GetProcessInformation",0,(short)h.call("GetProcessInformation",psn,info));
			m.writeLong(launcher,m.readLong(info+40));m.writeLong(launcher+4,m.readLong(info+44));
			h.check("a launcher",m.readLong(launcher+4)!=0);
			m.writeLong(info,60);m.writeLong(info+4,0);m.writeLong(info+56,0);
			h.eq("the launcher's information",0,(short)h.call("GetProcessInformation",launcher,info));
			h.eq("the launcher is the Finder",fourcc("MACS"),m.readLong(info+20));

			// AppleTalk: the MPW glue reaches the .MPP driver
			h.eq("MPPOpen",0,(short)h.call("MPPOpen"));
			h.eq("IsMPPOpen",1,h.call("IsMPPOpen")&0xff);
			int node=h.alloc(2),net=h.alloc(2);
			h.eq("GetNodeAddress",0,(short)h.call("GetNodeAddress",node,net));h.check("a node number",m.readWord(node)!=0);
			int nte=h.alloc(108);
			h.call("NBPSetNTE",nte,h.pstr("Claris103F613BD048B"),h.pstr("Claris1FMP3"),h.pstr("*"),254);
			h.eq("NTE socket",254,m.readByte(nte+7));h.eq("NTE object length",19,m.readByte(nte+9));
			int pb=h.alloc(64);
			m.writeLong(pb+30,nte);m.writeByte(pb+34,0); // no verification
			h.eq("PRegisterName",0,(short)h.call("PRegisterName",pb,0));
			h.eq("the name's address is ours",m.readWord(node)&0xff,m.readByte(nte+6));
			h.eq("a second copy finds the name",AppleTalk68k.NBP_DUPLICATE,(short)h.call("PRegisterName",pb,0));
			int entity=h.alloc(100);h.call("NBPSetEntity",entity,h.pstr("Claris103F613BD048B"),h.pstr("Claris1FMP3"),0);
			m.writeLong(pb+30,entity);
			h.eq("PRemoveName",0,(short)h.call("PRemoveName",pb,0));
			h.eq("removed",AppleTalk68k.NBP_NOT_FOUND,(short)h.call("PRemoveName",pb,0));
			// NBPExtract on a lookup buffer: AddrBlock, enumerator, three strings per tuple
			byte[] tuples={0,0,5,(byte)200,0,1,'A',1,'T',1,'*', 0,0,6,(byte)201,0,2,'B','C',1,'T',1,'*'};
			int buffer=h.alloc(tuples.length);m.load(buffer,tuples);int name=h.alloc(99),address=h.alloc(4);
			h.eq("NBPExtract 2",0,(short)h.call("NBPExtract",buffer,2,2,name,address));
			h.eq("second node",6,m.readByte(address+2));h.eq("second object",2,m.readByte(name));h.eq("second type",'T',m.readByte(name+34));
			h.eq("NBPExtract 3",-3104,(short)h.call("NBPExtract",buffer,2,3,name,address));

			// the item list rebuilt by the program
			int d=h.call("GetNewDialog",500,0,-1);h.check("GetNewDialog",d!=0);
			int items=m.readLong(d+156);
			h.eq("the edit item is the edit field",2,(short)m.readWord(d+164));int te=m.readLong(d+160);h.check("its TextEdit record",te!=0);
			int data=m.readLong(items);byte[] copy=m.readBytes(data,h.call("GetHandleSize",items));
			h.call("SetHandleSize",items,2);
			int type=h.alloc(2),handle=h.alloc(4),box=h.alloc(8);
			int at=2;
			for(int i=0;i<4;i++){
				int length=copy[at+13]&0xff,size=14+length+(length&1);
				byte[] record=new byte[20];System.arraycopy(copy,at,record,0,Math.min(size,20));
				int kind=record[12]&0x7f;
				if(kind!=4)record[13]=6; // 20-byte records, but for the button
				if(kind==8){record[12]=0;PpcCarbonHarness.put(record,0,0x0BADF00D);PpcCarbonHarness.put(record,16,0x00123456);} // FileMaker's text user item
				else if(kind==16)PpcCarbonHarness.put(record,0,0x00ABCDE0); // its own data in the edit item's Handle field
				int p=h.alloc(20);m.load(p,record);
				h.eq("PtrAndHand "+(i+1),0,(short)h.call("PtrAndHand",p,items,kind==4?size:20));
				m.writeWord(m.readLong(items),i); // the count as the list grows
				h.call("GetDialogItem",d,1,type,handle,box); // a Dialog Manager call between two appends
				at+=size;
			}
			data=m.readLong(items);
			h.eq("still the edit field",2,(short)m.readWord(d+164));h.eq("with its TextEdit record",te,m.readLong(d+160));
			h.call("GetDialogItem",d,2,type,handle,box);
			h.eq("the text became a user item",0,m.readWord(type)&0x7f);h.eq("with the program's procedure",0x0BADF00D,m.readLong(handle));
			int second=data+2+16; // after the 16-byte OK record
			h.call("HideDialogItem",d,2);
			h.eq("HideDialogItem moves the rebuilt record",10+16384,(short)m.readWord(second+6));
			h.call("GetDialogItem",d,2,type,handle,box);h.eq("GetDialogItem sees it hidden",10+16384,(short)m.readWord(box+2));
			m.writeLong(data+2+16+20+20,0x0CAFE000); // a user item's procedure written straight into its record
			h.call("GetDialogItem",d,4,type,handle,box);h.eq("the record's procedure",0x0CAFE000,m.readLong(handle));
			h.call("DisposeDialog",d);
		});
		System.out.println("FileMakerToolboxTest passed");
	}
}
