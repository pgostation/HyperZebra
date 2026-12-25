/**
 * The Display Manager lists the display modes of the program's screen and switches it (DisplayManager68k): DMNewDisplayModeList,
 * DMGetIndexedDisplayModeFromList without an iterator (RezLib does that: the entry is copied to the buffer) and with a PowerPC
 * iterator, DMCheckDisplayMode, DMSetDisplayMode to a smaller mode and back, DMGetDisplayMode. Runs headless in a PowerPC program.
 */
public class PpcDisplayManagerTest {
	public static void main(String[] args) throws Exception {
		Class.forName("PCARD");MacAppHost.virtualScreen=null;MacAppHost.wholeDisplayPreferred=false;MacAppHost.screenScale=DisplayZoom.ONE; // the era screen, whatever game screen the preferences (java.util.prefs, outside user.home) name
		QuickDraw68k.screenDepth=32;
		PpcCarbonHarness.run("DisplayManager",h->{
			int[] f0=h.rt.app.api.quickDraw().mainDeviceFrame();
			int fullW=f0[5]-f0[3],fullH=f0[6]-f0[4];
			int resp=h.alloc(4);h.eq("Gestalt dply",0,h.call("Gestalt",0x64706c79,resp));h.eq("dply bit 0",1,h.readLong(resp)&1);
			// Display Manager 2.0 (Quake Demo refuses older), and an undefined selector answers 0 in the response (Quake Demo tests a
			// bit of it after a failed Gestalt without checking the error)
			h.eq("Gestalt dplv",0,h.call("Gestalt",0x64706c76,resp));h.check("dplv >= 2.0",Integer.compareUnsigned(h.readLong(resp),0x00020000)>=0);
			h.memory.writeLong(resp,1);h.eq("Gestalt undefined",-5551,(short)h.call("Gestalt",0x7a7a7a7a,resp));h.eq("undefined response",0,h.readLong(resp));
			int gd=h.call("DMGetFirstScreenDevice",1);h.check("first screen device",gd!=0);
			int idPtr=h.alloc(4);h.eq("display id",0,h.call("DMGetDisplayIDByGDevice",gd,idPtr,1));
			int count=h.alloc(4),list=h.alloc(4);
			h.eq("new list",0,h.call("DMNewDisplayModeList",h.readLong(idPtr),0,0,count,list));
			int n=h.readLong(count);h.check("several modes: "+n,n>=2); // at least 640x480 and a smaller one
			// the entries, read without an iterator
			int[] widths=new int[n],heights=new int[n],ids=new int[n];
			int buf=h.alloc(64);
			for(int i=0;i<n;i++){
				h.eq("entry "+i,0,h.call("DMGetIndexedDisplayModeFromList",h.readLong(list),i,0,0,buf));
				int res=h.readLong(buf+8);
				ids[i]=h.readLong(res+4);widths[i]=h.readLong(res+8);heights[i]=h.readLong(res+12);
				// up to 640x480 each mode is larger in both directions than the one before (WaterRace drops any that is not)
				if(i>0&&widths[i]<=640)h.check("mode "+i+" grows in width and height",widths[i]>widths[i-1]&&heights[i]>heights[i-1]);
				int depthBlock=h.readLong(buf+16);h.eq("3 depths",3,h.readLong(depthBlock));
				// RezLib (Penguin Power) indexes the first DMDepthInfoRec's arrays: switch infos 16 bytes, VPBlocks 42 bytes apart
				int rec0=h.readLong(depthBlock+4),sw0=h.readLong(rec0),vp0=h.readLong(rec0+4);
				for(int d=0;d<3;d++){
					h.eq("packed vpPixelSize "+d,new int[]{8,16,32}[d],h.readWord(vp0+d*42+0x20));
					h.eq("packed switch depth "+d,0x83+d,h.readWord(sw0+d*16));
				}
				int sw=h.readLong(buf+4);h.eq("switch info mode id",ids[i],h.readLong(sw+2));
			}
			h.eq("last mode is the full screen",fullW,widths[n-1]);h.eq("last mode height",fullH,heights[n-1]);
			h.eq("out of range index",-50,(short)h.call("DMGetIndexedDisplayModeFromList",h.readLong(list),n,0,0,buf));
			int small=-1;for(int i=0;i<n;i++)if(widths[i]==640&&heights[i]==480)small=i;
			h.check("a 640x480 mode",small>=0);
			// check, set, read back
			int ok=h.alloc(4),flags=h.alloc(4);
			h.eq("check",0,h.call("DMCheckDisplayMode",gd,ids[small],0x85,flags,0,ok));h.eq("mode valid",1,h.readByte(ok));h.eq("no confirm needed",1,h.readLong(flags)&3);
			h.eq("check unknown",0,h.call("DMCheckDisplayMode",gd,0x7777,0x85,flags,0,ok));h.eq("unknown mode invalid",0,h.readByte(ok));
			int depth=h.alloc(4);h.rt.memory.writeLong(depth,0x85);
			h.eq("set 640x480",0,h.call("DMSetDisplayMode",gd,ids[small],depth,0,0));
			int[] f1=h.rt.app.api.quickDraw().mainDeviceFrame();
			h.eq("device width",640,f1[5]-f1[3]);h.eq("device height",480,f1[6]-f1[4]);h.eq("depth kept",32,f1[2]);
			int info=h.alloc(16);h.eq("get mode",0,h.call("DMGetDisplayMode",gd,info));
			h.eq("current mode id",ids[small],h.readLong(info+2));h.eq("depth mode",0x85,h.readWord(info));
			// a depth change on top
			h.rt.memory.writeLong(depth,0x83);
			h.eq("set 8 bits",0,h.call("DMSetDisplayMode",gd,ids[small],depth,0,0));
			h.eq("8 bits",8,h.rt.app.api.quickDraw().mainDeviceFrame()[2]);
			// back to the full screen
			h.rt.memory.writeLong(depth,0x85);
			h.eq("set full",0,h.call("DMSetDisplayMode",gd,ids[n-1],depth,0,0));
			int[] f2=h.rt.app.api.quickDraw().mainDeviceFrame();
			h.eq("restored width",fullW,f2[5]-f2[3]);h.eq("restored height",fullH,f2[6]-f2[4]);h.eq("restored depth",32,f2[2]);
			h.eq("restored setting",null,h.rt.app.screenSizeOverride);
			h.eq("dispose",0,h.call("DMDisposeList",h.readLong(list)));
		});
		System.out.println("PowerPC Display Manager test passed.");
		System.exit(0);
	}
}
