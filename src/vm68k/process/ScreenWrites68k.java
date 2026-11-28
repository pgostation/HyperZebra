/**
 * Direct screen writes and the windows' own buffers kept in step (P4: the desktop's MacAppHost and the browser's classic
 * player, ClassicVmHost). Hosted windows keep private pixel buffers, where on a real Mac a window's pixels ARE the screen
 * memory: device bytes a program writes over a window become the window's (adopt), a window's QuickDraw drawing is copied into
 * the device PixMap under it once the program has written the screen itself (publish), and a window shown composites the
 * device bytes written after it was shown (compositeRow). Moved here from MacAppHost unchanged.
 */
final class ScreenWrites68k {
	/** A window's buffer and place as the host keeps them (MacAppHost.HostWindow, ClassicVmHost.Shown) */
	abstract static class Surface {
		public abstract int record();
		boolean visible;
		int imageBase,imageWidth,imageHeight,imageRowBytes;
		/** Bits per pixel of the buffer: 32 (xRGB) or the indexed/16-bit depth of the hosted screen device. */
		int imageDepth=32;
		int contentLeft,contentTop;
		/** Direct screen writes are not taken into this window's buffer (the Finder's desktop: its zoom rectangles and drag
		 *  outlines are XORed on the screen and would otherwise stay behind in pieces). */
		boolean ignoresDeviceWrites;
		/** Memory write serial when the window was last shown: direct screen writes older than that stay under it. */
		volatile long shownSerial;
		/** Write serial of the window's own drawing per 32x32 tile of the current band (scratch for the compositor). */
		long[] bandSerial;
		/** Scratch of {@link #adopt} (emulation thread): band serials and colour tables. */
		long[] adoptBand;int[] adoptPaletteScratch,adoptWindowPaletteScratch;long adoptedSerial;
		/** Write serial up to which the window's own drawing was copied into the device PixMap ({@link #publish}). */
		long publishedSerial;int[] publishPaletteScratch,publishDevicePaletteScratch;
	}
	/** What the host gives: the QuickDraw whose main device is the screen (null: none written), the colour table of a depth,
	 *  its windows front to back */
	interface Owner {
		QuickDraw68k screenSource();
		int[] devicePalette(int depth,int[] reuse);
		java.util.List<? extends Surface> surfacesFrontToBack();
	}
	private final M68kMemory memory;
	private final Owner owner;
	ScreenWrites68k(M68kMemory memory,Owner owner){this.memory=memory;this.owner=owner;}
	/** 16-bit (xRGB 1:5:5:5) pixel values expanded to packed RGB. */
	private static final int[] RGB555=new int[32768];
	static{for(int v=0;v<32768;v++)RGB555[v]=(v>>>10&31)*255/31<<16|(v>>>5&31)*255/31<<8|(v&31)*255/31;}

	/** Byte offset and length of the device PixMap bytes under window row {@code y}, or null when the row is off the device. */
	int[] deviceSpan(int[] frame,Surface hw,int y){
		int base=frame[0],rowBytes=frame[1],depth=frame[2],left=frame[3],top=frame[4],right=frame[5],bottom=frame[6];
		int gy=hw.contentTop+y;if(gy<top||gy>=bottom)return null;
		int gx0=Math.max(hw.contentLeft,left),gx1=Math.min(hw.contentLeft+hw.imageWidth,right);if(gx0>=gx1)return null;
		int rowStart=base+(gy-top)*rowBytes,from=rowStart+((gx0-left)*depth>>>3),to=rowStart+(((gx1-left)*depth+7)>>>3);
		return new int[]{from,Math.max(1,to-from)};
	}
	/** True when any device byte under the window was written after {@code since} (sampled per 32-row band). */
	boolean deviceChangedSince(int[] frame,Surface hw,long since){
		if(memory.deviceSerial()<=since)return false; // no device write at all since then
		for(int y=0;y<hw.imageHeight;y+=32)if(deviceBandChangedSince(frame,hw,y,since))return true;return false;
	}
	boolean deviceBandChangedSince(int[] frame,Surface hw,int y,long since){
		if(memory.deviceSerial()<=since)return false;
		int top=frame[4],end=Math.min(hw.imageHeight,y+32);
		// device tiles are 32 rows tall: sampling the band's first device row and the tile boundary inside it covers every tile under the band
		for(int r=y;r<end;r++){int dy=hw.contentTop+r-top;if(dy<0||(r!=y&&(dy&31)!=0))continue;
			int[] span=deviceSpan(frame,hw,r);if(span!=null&&memory.maxTileSerial(span[0],span[1])>since)return true;}
		return false;
	}
	/** Write serial of the window's own pixels per 32-pixel-wide tile of the 32-row band starting at {@code bandRow}. */
	void windowBandSerials(Surface hw,int bandRow,int h){
		long[] band=hw.bandSerial;int depth=hw.imageDepth,base=hw.imageBase,rowBytes=hw.imageRowBytes;
		java.util.Arrays.fill(band,0);
		for(int y=bandRow;y<Math.min(h,bandRow+32);y++){int rowStart=base+y*rowBytes;
			for(int t=0;t<band.length;t++){int px=t<<5;int from=depth<=8?rowStart+(px*depth>>>3):depth==16?rowStart+px*2:rowStart+px*4,length=depth<=8?(32*depth+7)>>>3:depth==16?64:128;
				long s=memory.chunkSerial(from,length);if(s>band[t])band[t]=s;}}
	}
	/** Replaces the pixels of window row {@code y} with the main device PixMap pixels at the same global position. */
	void compositeRow(int[] frame,int[] clut,Surface hw,int y,int[] pixels){
		int base=frame[0],rowBytes=frame[1],depth=frame[2],left=frame[3],top=frame[4],right=frame[5],bottom=frame[6];
		int gy=hw.contentTop+y;if(gy<top||gy>=bottom)return;int rowBase=base+(gy-top)*rowBytes;
		byte[] raw=memory.raw();long[] bits=memory.deviceWriteBits();int deviceStart=memory.deviceStart();if(bits==null)return;
		long shown=hw.shownSerial;long[] band=hw.bandSerial;int w=hw.imageWidth,p=y*w;
		for(int x=0;x<w;x++){int gx=hw.contentLeft+x;if(gx<left||gx>=right)continue;int px=gx-left,rgb;
			// Only pixels the program wrote after this window was shown, and after the window's own drawing there
			// last changed, replace that drawing (a picture drawn over a directly cleared screen stays on top).
			long since=shown;int t=x>>>5;if(t<band.length&&band[t]>since)since=band[t];
			if((x&31)==0&&x+32<=w&&gx+32<=right){int bytes=depth<=8?(32*depth+7)>>>3:depth==16?64:128,o=depth<=8?rowBase+(px*depth>>>3):depth==16?rowBase+px*2:rowBase+px*4;if(memory.maxTileSerial(o,bytes)<=since){x+=31;continue;}} // the next 32 pixels untouched since then
			if(depth<=8){int bit=px*depth,o=rowBase+(bit>>>3);if(o<0||o>=raw.length||!written(bits,deviceStart,o,since))continue;int value=(raw[o]&0xff)>>>(8-depth-(bit&7))&((1<<depth)-1);rgb=clut==null||value>=clut.length?0:clut[value];}
			else if(depth==16){int o=rowBase+px*2;if(o+1>=raw.length||!written(bits,deviceStart,o,since))continue;int v=(raw[o]&0xff)<<8|(raw[o+1]&0xff);rgb=RGB555[v&0x7fff];}
			else{int o=rowBase+px*4;if(o+3>=raw.length||!written(bits,deviceStart,o,since))continue;rgb=(raw[o+1]&0xff)<<16|(raw[o+2]&0xff)<<8|(raw[o+3]&0xff);}
			pixels[p+x]=rgb;}
	}
	private boolean written(long[] bits,int deviceStart,int address,long since){
		int o=address-deviceStart;if(o<0||(o>>>6)>=bits.length||(bits[o>>>6]&(1L<<(o&63)))==0)return false;
		return memory.tileSerialAt(address)>since;
	}

	/** {@link MacAppHost#adoptDeviceWrites}: the device bytes written over a window since its own drawing there, copied into its buffer (the caller checked the window is visible, has a buffer and takes device writes) */
	boolean adopt(Surface hw){
		QuickDraw68k screen=owner.screenSource();if(screen==null)return false;
		int[] frame;int[] deviceClut;try{frame=screen.mainDeviceFrame();deviceClut=screen.mainDevicePalette(hw.adoptPaletteScratch);}catch(M68kCpuException e){return false;}
		if(frame==null)return false;if(deviceClut!=null)hw.adoptPaletteScratch=deviceClut;
		int w=hw.imageWidth,h=hw.imageHeight,depth=hw.imageDepth,base=hw.imageBase,rowBytes=hw.imageRowBytes;
		byte[] raw=memory.raw();if(base+(long)rowBytes*h>raw.length)return false;
		long[] bits=memory.deviceWriteBits();int deviceStart=memory.deviceStart();if(bits==null)return false;
		int deviceBase=frame[0],deviceRowBytes=frame[1],deviceDepth=frame[2],left=frame[3],top=frame[4],right=frame[5],bottom=frame[6];
		int[] windowClut=depth<=8?owner.devicePalette(depth,hw.adoptWindowPaletteScratch):null;if(windowClut!=null)hw.adoptWindowPaletteScratch=windowClut;
		int tileColumns=(w+31)>>>5,bands=(h+31)>>>5;long[] band=hw.adoptBand;if(band==null||band.length!=tileColumns*bands)band=hw.adoptBand=new long[tileColumns*bands];
		// device tiles examined by the previous pass need no second look: only writes after it can be newer than the window's drawing
		long shown=hw.shownSerial,examined=Math.max(shown,hw.adoptedSerial);boolean any=false;
		if(!deviceChangedSince(frame,hw,examined))return false;
		long beforeAdoption=memory.writeSerial();hw.adoptedSerial=beforeAdoption;
		// The window's own drawing per 32x32 tile, sampled for the whole window before anything is copied: a 256-byte
		// chunk straddles two rows when the buffer is not chunk-aligned, so the stamp of one band's copies would
		// otherwise make the next band's older device tiles look overdrawn.
		// Device pixels under a visible window in front belong to that window (on a real Mac the screen memory there IS the
		// front window): the window behind must not adopt them, or it shows the front window's content once exposed.
		java.util.List<int[]> covers=new java.util.ArrayList<int[]>();
		for(Surface front:owner.surfacesFrontToBack()){if(front==hw)break;if(front.visible&&front.imageBase>0)covers.add(new int[]{front.contentLeft,front.contentTop,front.contentLeft+front.imageWidth,front.contentTop+front.imageHeight});}
		java.util.Arrays.fill(band,0);boolean[] bandChanged=new boolean[bands];
		for(int b=0;b<bands;b++){int bandRow=b<<5;if(!(bandChanged[b]=deviceBandChangedSince(frame,hw,bandRow,examined)))continue;
			for(int y=bandRow,end=Math.min(h,bandRow+32);y<end;y++){int rowStart=base+y*rowBytes;
				for(int t=0;t<tileColumns;t++){int px=t<<5;int from=depth<=8?rowStart+(px*depth>>>3):depth==16?rowStart+px*2:rowStart+px*4,length=depth<=8?(32*depth+7)>>>3:depth==16?64:128;
					long s=memory.chunkSerial(from,length);if(s>band[b*tileColumns+t])band[b*tileColumns+t]=s;}}}
		for(int b=0;b<bands;b++){
			if(!bandChanged[b])continue;
			int bandRow=b<<5,bandEnd=Math.min(h,bandRow+32);
			int firstRow=-1,lastRow=-1;
			for(int t=0;t<tileColumns;t++){
				long since=Math.max(shown,band[b*tileColumns+t]);int x0=t<<5,x1=Math.min(w,x0+32),rowEnd=Math.min(hw.contentLeft+w,right);
				for(int y=bandRow;y<bandEnd;y++){
					int gy=hw.contentTop+y;if(gy<top||gy>=bottom)continue;int deviceRow=deviceBase+(gy-top)*deviceRowBytes,rowStart=base+y*rowBytes;
					int gx0=Math.max(hw.contentLeft+x0,left),gx1=Math.min(hw.contentLeft+x1,right);if(gx0>=gx1)continue;
					int o0=deviceRow+((gx0-left)*deviceDepth>>>3),o1=deviceRow+(((gx1-left)*deviceDepth+7)>>>3);
					long tileSerial=memory.maxTileSerial(o0,Math.max(1,o1-o0));
					if(tileSerial<=since){if(Mac68kApi.TRACE&&tileSerial>examined&&y==bandRow)System.err.println("[host] adopt $"+Integer.toHexString(hw.record())+" band "+bandRow+" tile "+t+" kept: device "+tileSerial+" <= window "+band[b*tileColumns+t]+" shown "+shown);continue;}
					boolean copied=false;int tileFrom=0,tileTo=0;long tileValue=0; // the device tile of the last written byte (32 bytes of this row)
					for(int gx=gx0;gx<gx1;gx++){int px=gx-left,x=gx-hw.contentLeft;
						int o=deviceDepth<=8?deviceRow+(px*deviceDepth>>>3):deviceDepth==16?deviceRow+px*2:deviceRow+px*4,rel=o-deviceStart;
						if(o<0||o>=raw.length||rel<0||(rel>>>6)>=bits.length||(bits[rel>>>6]&(1L<<(rel&63)))==0)continue;
						if(o<tileFrom||o>=tileTo){tileFrom=memory.tileStart(o);tileTo=tileFrom+32;tileValue=memory.tileSerialAt(o);}
						if(tileValue<=since)continue;
						if(!covers.isEmpty()&&coveredBy(covers,gx,gy))continue;
						if(Mac68kApi.TRACE&&!copied)System.err.println("[host] adopt $"+Integer.toHexString(hw.record())+" row "+y+" from device $"+Integer.toHexString(o)+" at "+gx+","+gy+" device serial "+memory.maxTileSerial(o,4)+" > "+since);
						// adopted: only a new write may bring these bytes back over the window's drawing. Below 8 bits a byte holds several
						// pixels: it is forgotten with its LAST pixel, or the pixels after the first were skipped as unwritten (Bee.B.'s
						// 16-grey screen came out as black/white stripes). A 32-pixel tile of a window that is not byte-aligned on the
						// screen ends inside a byte, whose rest belongs to the next tile: only the window's right edge ends one early
						// (MacPaint, its window dragged off the 8-pixel grid, lost a few pixels of every stroke each 32 - vertical stripes).
						if(deviceDepth>=8||((px+1)*deviceDepth&7)==0||gx==rowEnd-1)memory.forgetDeviceWrites(o,deviceDepth<=8?1:deviceDepth==16?2:4);
										if(deviceDepth==depth){
							if(depth>=8){int n=depth>>>3,d=depth<=8?rowStart+x:depth==16?rowStart+x*2:rowStart+x*4;for(int i=0;i<n;i++)raw[d+i]=raw[o+i];}
							else{int shift=8-depth-(px*depth&7),value=(raw[o]&0xff)>>>shift&((1<<depth)-1);putPixel(raw,rowStart,depth,x,value);}
						}else{
							int rgb;
							if(deviceDepth<=8){int value=(raw[o]&0xff)>>>(8-deviceDepth-(px*deviceDepth&7))&((1<<deviceDepth)-1);rgb=deviceClut==null||value>=deviceClut.length?0:deviceClut[value];}
							else if(deviceDepth==16){int v=(raw[o]&0xff)<<8|(raw[o+1]&0xff);rgb=RGB555[v&0x7fff];}
							else rgb=(raw[o+1]&0xff)<<16|(raw[o+2]&0xff)<<8|(raw[o+3]&0xff);
							if(depth==32){int d=rowStart+x*4;raw[d]=(byte)0xff;raw[d+1]=(byte)(rgb>>>16);raw[d+2]=(byte)(rgb>>>8);raw[d+3]=(byte)rgb;}
							else if(depth==16){int v=(rgb>>>19&31)<<10|(rgb>>>11&31)<<5|(rgb>>>3&31),d=rowStart+x*2;raw[d]=(byte)(v>>>8);raw[d+1]=(byte)v;}
							else putPixel(raw,rowStart,depth,x,nearestIndex(windowClut,rgb));
						}
						copied=true;}
					if(copied){if(firstRow<0)firstRow=y;lastRow=y;}
				}
			}
			if(firstRow>=0){memory.touch(base+firstRow*rowBytes,(lastRow-firstRow+1)*rowBytes);any=true;
				if(Mac68kApi.TRACE)System.err.println("[host] adopt $"+Integer.toHexString(hw.record())+" band "+bandRow+" rows "+firstRow+".."+lastRow+" examined "+examined);}
		}
		// pixels adopted from the device need no publishing back into it (publishWindowDrawing); drawing still unpublished keeps its turn
		if(any&&hw.publishedSerial>=beforeAdoption)hw.publishedSerial=memory.writeSerial();
		return any;
	}
	static boolean coveredBy(java.util.List<int[]> rects,int gx,int gy){for(int[] r:rects)if(gx>=r[0]&&gx<r[2]&&gy>=r[1]&&gy<r[3])return true;return false;}
	private static void putPixel(byte[] raw,int rowStart,int depth,int x,int value){
		if(depth==8){raw[rowStart+x]=(byte)value;return;}
		int bit=x*depth,o=rowStart+(bit>>>3),shift=8-depth-(bit&7),mask=((1<<depth)-1)<<shift;raw[o]=(byte)((raw[o]&~mask)|(value<<shift&mask));
	}
	private static int nearestIndex(int[] clut,int rgb){
		if(clut==null)return 0;int best=0,bestDistance=Integer.MAX_VALUE,r=rgb>>>16&255,g=rgb>>>8&255,b=rgb&255;
		for(int i=0;i<clut.length;i++){int c=clut[i],dr=(c>>>16&255)-r,dg=(c>>>8&255)-g,db=(c&255)-b,d=dr*dr+dg*dg+db*db;if(d<bestDistance){bestDistance=d;best=i;}}
		return best;
	}

	/**
	 * The other direction of {@link #adoptDeviceWrites}: once a program has written to the screen memory itself, the pixels
	 * its windows get through QuickDraw are copied into the device PixMap under them as well, so that the screen memory it
	 * reads back holds what the screen shows - on a real Mac a window's pixels ARE the screen memory. Bee.B. draws its
	 * backdrop PICT into its window and then copies the screen memory into its own frame buffers; here the device still
	 * held the title text it had drawn directly, and the game played over "HIGH SCORES". Called after every trap by
	 * Toolbox68k.handle (emulation thread); rows are copied only when their 256-byte chunks were written since the last
	 * pass, and never where a visible window in front covers them. The copies are plain array writes (no write stamps), so
	 * the adoption pass does not take them for the program's own screen writes.
	 */
	/** The write serial and window layout of the last complete publishing pass. */
	long publishCheckedSerial=-1;private int publishCheckedLayout;
	void publish(){
		// Nothing tracked was written since the last pass: every window's newest chunk is already published. Without this
		// each trap scanned the chunk serials of every visible window (a megabyte of 32-bit pixels is 5000 chunks) - most of
		// the time ResEdit's colour pop-up spent learning its MDEF's layout.
		long serial=memory.writeSerial();java.util.List<? extends Surface> order=owner.surfacesFrontToBack();int layout=1;
		for(Surface hw:order)layout=layout*31+(hw.visible?1:0)+hw.record()*7+hw.imageBase*13+hw.contentLeft*17+hw.contentTop*19+hw.imageRowBytes*23+hw.imageHeight;
		if(serial==publishCheckedSerial&&layout==publishCheckedLayout)return;
		QuickDraw68k screen=owner.screenSource();if(screen==null)return;
		int[] frame;try{frame=screen.mainDeviceFrame();}catch(M68kCpuException e){return;}
		if(frame==null||frame[0]<=0)return;
		byte[] raw=memory.raw();int deviceBase=frame[0],deviceRowBytes=frame[1],deviceDepth=frame[2],left=frame[3],top=frame[4],right=frame[5],bottom=frame[6];
		if(deviceBase+(long)deviceRowBytes*(bottom-top)>raw.length)return;
		publishCheckedSerial=serial;publishCheckedLayout=layout;
		java.util.List<? extends Surface> frontToBack=order;java.util.List<int[]> covers=new java.util.ArrayList<int[]>();
		int[] deviceClut=null;boolean deviceClutRead=false;
		for(Surface hw:frontToBack){
			if(!hw.visible||hw.imageBase<=0){continue;}
			int w=hw.imageWidth,h=hw.imageHeight,depth=hw.imageDepth,base=hw.imageBase,rowBytes=hw.imageRowBytes;
			if(base+(long)rowBytes*h<=raw.length){
				long newest=memory.chunkSerial(base,rowBytes*h);
				if(newest>hw.publishedSerial){
					long since=hw.publishedSerial;hw.publishedSerial=memory.writeSerial();
					int[] windowClut=depth<=8?owner.devicePalette(depth,hw.publishPaletteScratch):null;if(windowClut!=null)hw.publishPaletteScratch=windowClut;
					if(!deviceClutRead){deviceClutRead=true;if(deviceDepth<=8){try{deviceClut=screen.mainDevicePalette(hw.publishDevicePaletteScratch);}catch(M68kCpuException e){deviceClut=null;}if(deviceClut!=null)hw.publishDevicePaletteScratch=deviceClut;}}
					int gx0=Math.max(hw.contentLeft,left),gx1=Math.min(hw.contentLeft+w,right);int copiedRows=0,skippedRows=0;
					if(gx0<gx1)for(int y=0;y<h;y++){
						int gy=hw.contentTop+y;if(gy<top||gy>=bottom)continue;
						int rowStart=base+y*rowBytes;long rowSerial=memory.chunkSerial(rowStart,rowBytes);if(rowSerial<=since)continue;
						int deviceRow=deviceBase+(gy-top)*deviceRowBytes;
						// the program's own writes there since the window drew win, as they would on a real screen
						int d0=deviceRow+((gx0-left)*deviceDepth>>>3),d1=deviceRow+(((gx1-left)*deviceDepth+7)>>>3);
						if(memory.maxTileSerial(d0,Math.max(1,d1-d0))>rowSerial){skippedRows++;continue;}
						copiedRows++;
						boolean aligned=depth==deviceDepth&&depth>=8;
						if(aligned&&covers.isEmpty()){int n=depth>>>3;System.arraycopy(raw,rowStart+(gx0-hw.contentLeft)*n,raw,deviceRow+(gx0-left)*n,(gx1-gx0)*n);continue;}
						for(int gx=gx0;gx<gx1;gx++){
							if(!covers.isEmpty()&&coveredBy(covers,gx,gy))continue;
							int x=gx-hw.contentLeft,px=gx-left;
							if(depth==deviceDepth){
								if(depth>=8){int n=depth>>>3;System.arraycopy(raw,rowStart+x*n,raw,deviceRow+px*n,n);}
								else{int shift=8-depth-(x*depth&7),value=(raw[rowStart+(x*depth>>>3)]&0xff)>>>shift&((1<<depth)-1);putPixel(raw,deviceRow,depth,px,value);}
							}else{
								int rgb;
								if(depth<=8){int value=(raw[rowStart+(x*depth>>>3)]&0xff)>>>(8-depth-(x*depth&7))&((1<<depth)-1);rgb=windowClut==null||value>=windowClut.length?0:windowClut[value];}
								else if(depth==16){int o=rowStart+x*2,v=(raw[o]&0xff)<<8|(raw[o+1]&0xff);rgb=RGB555[v&0x7fff];}
								else{int o=rowStart+x*4;rgb=(raw[o+1]&0xff)<<16|(raw[o+2]&0xff)<<8|(raw[o+3]&0xff);}
								if(deviceDepth==32){int d=deviceRow+px*4;raw[d]=(byte)0xff;raw[d+1]=(byte)(rgb>>>16);raw[d+2]=(byte)(rgb>>>8);raw[d+3]=(byte)rgb;}
								else if(deviceDepth==16){int v=(rgb>>>19&31)<<10|(rgb>>>11&31)<<5|(rgb>>>3&31),d=deviceRow+px*2;raw[d]=(byte)(v>>>8);raw[d+1]=(byte)v;}
								else putPixel(raw,deviceRow,deviceDepth,px,nearestIndex(deviceClut,rgb));
							}
						}
					}
					if(Mac68kApi.TRACE&&(copiedRows>0||skippedRows>0))System.err.println("[host] publish $"+Integer.toHexString(hw.record())+" rows copied "+copiedRows+" skipped "+skippedRows+" since "+since);
				}
			}
			covers.add(new int[]{hw.contentLeft,hw.contentTop,hw.contentLeft+w,hw.contentTop+h});
		}
	}
}
