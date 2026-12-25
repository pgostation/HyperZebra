import java.io.File;
import java.lang.reflect.Method;
import java.nio.file.Files;
import java.util.Calendar;

/**
 * The VM clock past 2040 (Toolbox68k.clockShiftSeconds): Mac dates are unsigned 32-bit seconds since 1904 local, so from
 * 2040 on the programs see the host's date whole 28-year cycles back (same weekdays and leap years); host file dates cross
 * the shift both ways. Run with -Dhz68k.yearshift=-28 so the shift is on today.
 */
public final class VmClockTest {
	private VmClockTest(){}

	static void check(String label,boolean ok){if(!ok)throw new AssertionError(label);}
	static void eq(String label,long want,long got){if(want!=got)throw new AssertionError(label+": expected "+want+", got "+got);}

	/** Local wall-clock milliseconds of a date (the zone-free form clockShiftSeconds takes). */
	static long local(int year,int month,int day,int hour,int minute,int second){
		Calendar c=Toolbox68k.macCalendar();c.clear();c.set(year,month-1,day,hour,minute,second);return c.getTimeInMillis();}
	static Calendar date(long macSeconds){Calendar c=Toolbox68k.macCalendar();c.setTimeInMillis((macSeconds-Toolbox68k.MAC_EPOCH_DELTA)*1000L);return c;}

	public static void main(String[] args) throws Exception {
		long cycle=Toolbox68k.CLOCK_CYCLE_SECONDS;
		eq("28 years of seconds",local(2041,1,1,0,0,0)/1000-local(2013,1,1,0,0,0)/1000,cycle);

		// auto: nothing before 2040, one cycle back 2040-2067, two from 2068
		eq("auto 2039-12-31",0,Toolbox68k.clockShiftSeconds(local(2039,12,31,23,59,59),"auto"));
		eq("auto (unset) 2026",0,Toolbox68k.clockShiftSeconds(local(2026,10,21,12,0,0),null));
		eq("auto 2040-01-01",-cycle,Toolbox68k.clockShiftSeconds(local(2040,1,1,0,0,0),"auto"));
		eq("auto 2067-12-31",-cycle,Toolbox68k.clockShiftSeconds(local(2067,12,31,23,59,59),""));
		eq("auto 2068-01-01",-2*cycle,Toolbox68k.clockShiftSeconds(local(2068,1,1,0,0,0),"auto"));
		// explicit settings
		long y2050=local(2050,6,1,0,0,0);
		eq("0 = the host's date",0,Toolbox68k.clockShiftSeconds(y2050,"0"));
		eq("off",0,Toolbox68k.clockShiftSeconds(y2050,"off"));
		eq("-28",-cycle,Toolbox68k.clockShiftSeconds(local(2026,1,1,0,0,0),"-28"));
		eq("-30 rounds to 28",-cycle,Toolbox68k.clockShiftSeconds(y2050,"-30"));
		eq("-56",-2*cycle,Toolbox68k.clockShiftSeconds(y2050,"-56"));
		eq("junk = auto",-cycle,Toolbox68k.clockShiftSeconds(y2050,"soon"));

		// with auto, every host second 2040-2099 is a 32-bit Mac date with the host's month, day, time and weekday
		for(int year=2040;year<=2099;year++)for(long ms:new long[]{local(year,1,1,0,0,0),local(year,12,31,23,59,59)}){
			long mac=ms/1000+Toolbox68k.MAC_EPOCH_DELTA+Toolbox68k.clockShiftSeconds(ms,"auto");
			check(year+" fits 32 bits ("+mac+")",mac>0&&mac<=0xffffffffL);
			Calendar host=Toolbox68k.macCalendar();host.setTimeInMillis(ms);Calendar vm=date(mac);
			for(int field:new int[]{Calendar.MONTH,Calendar.DAY_OF_MONTH,Calendar.HOUR_OF_DAY,Calendar.MINUTE,Calendar.SECOND,Calendar.DAY_OF_WEEK})
				eq(year+" field "+field,host.get(field),vm.get(field));
		}
		long leap=local(2040,2,29,6,28,16);Calendar leapVm=date(leap/1000+Toolbox68k.MAC_EPOCH_DELTA+Toolbox68k.clockShiftSeconds(leap,"auto"));
		eq("2040-02-29 → 2012",2012,leapVm.get(Calendar.YEAR));eq("leap day kept",29,leapVm.get(Calendar.DAY_OF_MONTH));
		eq("Feb 29 2040 is a Wednesday as in 2012",Calendar.WEDNESDAY,leapVm.get(Calendar.DAY_OF_WEEK));

		// the running clock (-Dhz68k.yearshift=-28): GetDateTime 28 years back, host time round trip
		check("run with -Dhz68k.yearshift=-28","-28".equals(System.getProperty("hz68k.yearshift")));
		eq("clock shift on",-cycle,Toolbox68k.clockShiftSeconds());
		long now=System.currentTimeMillis();
		long unshifted=now/1000+Toolbox68k.MAC_EPOCH_DELTA+Toolbox68k.localOffsetSeconds();
		check("macNow 28 years back",Math.abs(Toolbox68k.macNow()-(unshifted-cycle))<=2);
		long second=Math.floorDiv(now,1000L)*1000L;
		eq("hostMillis(macSeconds) round trip",second,Toolbox68k.hostMillis(Toolbox68k.macSeconds(now)));
		eq("host date in 2041 → VM 2013",2013,date(Toolbox68k.macSeconds(local(2041,3,15,12,0,0)-Toolbox68k.localOffsetSeconds()*1000L)).get(Calendar.YEAR));

		// a host file's date: read through the shift, written back unshifted
		File dir=Files.createTempDirectory("vmclock").toFile(),file=new File(dir,"f");
		try{
			Files.write(file.toPath(),new byte[]{1});
			long hostTime=local(2041,3,15,12,0,0);check("set host date",file.setLastModified(hostTime));
			int macDate=FileManager68k.macDate(file.lastModified());
			eq("file read 28 years back",2013,date(Integer.toUnsignedLong(macDate)).get(Calendar.YEAR));
			check("post-2040 file date not wrapped",Integer.toUnsignedLong(macDate)>Toolbox68k.MAC_EPOCH_DELTA);
			check("reset host date",file.setLastModified(local(2000,1,1,0,0,0)));
			Method set=FileManager68k.class.getDeclaredMethod("setHostModificationDate",File.class,int.class);set.setAccessible(true);
			set.invoke(null,file,macDate);
			eq("SetFInfo date back on the host unchanged",hostTime/1000,file.lastModified()/1000);
		}finally{file.delete();dir.delete();}
		System.out.println("VmClockTest: ok");
	}
}
