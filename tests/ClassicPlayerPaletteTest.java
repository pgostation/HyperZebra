/**
 * A palette animation in the browser's classic player (ClassicVmHost.takeChanged), headless in a Carbon program (PpcCarbonHarness;
 * run with -Dhz.portable68k=true): SetEntries changes the screen's colour table and no window's pixels, and the page is
 * painted again all the same - the fades and lights of games at 256 colours stood still there (Al Unser Jr. Arcade Racing).
 */
public class ClassicPlayerPaletteTest {
	public static void main(String[] args) throws Exception {
		PpcCarbonHarness.run("PlayerPalette",h->{
			ClassicVmHost host=(ClassicVmHost)h.rt.toolbox.host();int event=h.alloc(16),r=h.alloc(8),spec=h.alloc(8);
			h.eq("SetDepth",0,h.call("SetDepth",h.call("GetMainDevice"),8,1,1));
			h.memory.writeWord(r,60);h.memory.writeWord(r+2,20);h.memory.writeWord(r+4,160);h.memory.writeWord(r+6,220);
			int window=h.call("NewCWindow",0,r,h.pstr("Colours"),1,4,-1,0,0);h.check("a window",window!=0);
			h.call("SetPort",h.call("GetWindowPort",window));for(int i=0;i<20;i++)h.call("WaitNextEvent",0,event,1,0);
			ClassicVmHost.Shown shown=host.order.get(host.order.size()-1);h.eq("its depth",8,shown.imageDepth);
			h.check("it was painted",shown.clutSeen!=null);h.check("nothing changed",!host.takeChanged());
			h.memory.writeWord(spec,0);h.memory.writeWord(spec+2,0x1234);h.memory.writeWord(spec+4,0xabcd);h.memory.writeWord(spec+6,0x5678);
			h.call("SetEntries",100,0,spec);
			h.check("another colour in the table is a change",host.takeChanged());
			for(int i=0;i<20;i++)h.call("WaitNextEvent",0,event,1,0);
			h.eq("painted with it",0x12ab56,shown.clutSeen[100]&0xffffff);h.check("and settled",!host.takeChanged());
		});
		System.out.println("Palette animation in the classic player: passed.");
		System.exit(0);
	}
}
