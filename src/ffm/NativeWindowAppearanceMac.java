import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;

import static java.lang.foreign.ValueLayout.*;

/**
 * A window's title bar dark or light (the IDE in dark mode, IdeTheme). The JDK has no per-window appearance (its
 * apple.awt.application.appearance is the whole application's, read once at start-up), so the NSWindow gets
 * {@code setAppearance:} with NSAppearanceNameDarkAqua or NSAppearanceNameAqua on AppKit's main queue. The window is found
 * among the application's windows by its title and its size (AWT gives no NSWindow pointer without opening its internals).
 */
public final class NativeWindowAppearanceMac {
    private static final Arena SHARED=Arena.global();
    private static final MethodHandle GET_CLASS, SELECTOR, POOL_PUSH, POOL_POP, SEND, SEND_LONG, SEND_INDEX, SEND_OBJECT, SEND_CSTRING, SEND_RECT, DISPATCH;
    private static final MemorySegment MAIN_QUEUE, APPLY;
    static {
        Linker linker=Linker.nativeLinker();
        SymbolLookup objc=SymbolLookup.libraryLookup("/usr/lib/libobjc.A.dylib",SHARED);
        SymbolLookup system=SymbolLookup.libraryLookup("/usr/lib/libSystem.B.dylib",SHARED);
        SymbolLookup.libraryLookup("/System/Library/Frameworks/AppKit.framework/AppKit",SHARED);
        GET_CLASS=linker.downcallHandle(objc.find("objc_getClass").orElseThrow(),FunctionDescriptor.of(ADDRESS,ADDRESS));
        SELECTOR=linker.downcallHandle(objc.find("sel_registerName").orElseThrow(),FunctionDescriptor.of(ADDRESS,ADDRESS));
        POOL_PUSH=linker.downcallHandle(objc.find("objc_autoreleasePoolPush").orElseThrow(),FunctionDescriptor.of(ADDRESS));
        POOL_POP=linker.downcallHandle(objc.find("objc_autoreleasePoolPop").orElseThrow(),FunctionDescriptor.ofVoid(ADDRESS));
        MemorySegment msg=objc.find("objc_msgSend").orElseThrow();
        SEND=linker.downcallHandle(msg,FunctionDescriptor.of(ADDRESS,ADDRESS,ADDRESS));
        SEND_LONG=linker.downcallHandle(msg,FunctionDescriptor.of(JAVA_LONG,ADDRESS,ADDRESS));
        SEND_INDEX=linker.downcallHandle(msg,FunctionDescriptor.of(ADDRESS,ADDRESS,ADDRESS,JAVA_LONG));
        SEND_OBJECT=linker.downcallHandle(msg,FunctionDescriptor.of(ADDRESS,ADDRESS,ADDRESS,ADDRESS));
        SEND_CSTRING=linker.downcallHandle(msg,FunctionDescriptor.of(ADDRESS,ADDRESS,ADDRESS));
        SEND_RECT=linker.downcallHandle(msg,FunctionDescriptor.of(MemoryLayout.structLayout(JAVA_DOUBLE,JAVA_DOUBLE,JAVA_DOUBLE,JAVA_DOUBLE),ADDRESS,ADDRESS));
        DISPATCH=linker.downcallHandle(system.find("dispatch_async_f").orElseThrow(),FunctionDescriptor.ofVoid(ADDRESS,ADDRESS,ADDRESS));
        MAIN_QUEUE=system.find("_dispatch_main_q").orElseThrow();
        try {
            APPLY=linker.upcallStub(MethodHandles.lookup().findStatic(NativeWindowAppearanceMac.class,"apply",
                MethodType.methodType(void.class,MemorySegment.class)),FunctionDescriptor.ofVoid(ADDRESS),SHARED);
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }

    private NativeWindowAppearanceMac() {}

    private record Request(String title, int width, int height, boolean dark) {}
    /** Windows to set, in order (several at once when the system's appearance changes). */
    private static final java.util.concurrent.ConcurrentLinkedQueue<Request> pending=new java.util.concurrent.ConcurrentLinkedQueue<>();

    /** The window titled {@code title}, {@code width} by {@code height} points: its title bar dark or light. */
    public static void set(String title, int width, int height, boolean dark) throws Throwable {
        pending.add(new Request(title==null ? "" : title,width,height,dark));
        DISPATCH.invokeExact(MAIN_QUEUE,MemorySegment.NULL,APPLY);
    }

    private static MemorySegment sel(Arena arena,String name) throws Throwable {
        return (MemorySegment)SELECTOR.invokeExact(arena.allocateFrom(name));
    }

    private static String string(Arena arena,MemorySegment nsString) throws Throwable {
        if (nsString.address()==0) return "";
        MemorySegment c=(MemorySegment)SEND_CSTRING.invokeExact(nsString,sel(arena,"UTF8String"));
        return c.address()==0 ? "" : c.reinterpret(Integer.MAX_VALUE).getString(0);
    }

    private static void apply(MemorySegment unused) {
        for (Request r; (r=pending.poll())!=null; ) apply(r);
    }

    private static void apply(Request r) {
        MemorySegment pool=null;
        try (Arena arena=Arena.ofConfined()) {
            pool=(MemorySegment)POOL_PUSH.invokeExact();
            MemorySegment app=(MemorySegment)SEND.invokeExact((MemorySegment)GET_CLASS.invokeExact(arena.allocateFrom("NSApplication")),sel(arena,"sharedApplication"));
            MemorySegment windows=(MemorySegment)SEND.invokeExact(app,sel(arena,"windows"));
            long count=(long)SEND_LONG.invokeExact(windows,sel(arena,"count"));
            MemorySegment found=MemorySegment.NULL, titled=MemorySegment.NULL;
            for (long i=0; i<count; i++) {
                MemorySegment w=(MemorySegment)SEND_INDEX.invokeExact(windows,sel(arena,"objectAtIndex:"),i);
                if (!r.title().equals(string(arena,(MemorySegment)SEND.invokeExact(w,sel(arena,"title"))))) continue;
                if (titled.address()==0) titled=w;
                MemorySegment frame=(MemorySegment)SEND_RECT.invokeExact((java.lang.foreign.SegmentAllocator)arena,w,sel(arena,"frame"));
                if (Math.abs(frame.get(JAVA_DOUBLE,16)-r.width())<2 && Math.abs(frame.get(JAVA_DOUBLE,24)-r.height())<2) { found=w; break; }
            }
            if (found.address()==0) found=titled;
            if (found.address()==0) return;
            MemorySegment name=(MemorySegment)SEND_OBJECT.invokeExact((MemorySegment)GET_CLASS.invokeExact(arena.allocateFrom("NSString")),
                sel(arena,"stringWithUTF8String:"),arena.allocateFrom(r.dark() ? "NSAppearanceNameDarkAqua" : "NSAppearanceNameAqua"));
            MemorySegment appearance=(MemorySegment)SEND_OBJECT.invokeExact((MemorySegment)GET_CLASS.invokeExact(arena.allocateFrom("NSAppearance")),
                sel(arena,"appearanceNamed:"),name);
            MemorySegment ignored=(MemorySegment)SEND_OBJECT.invokeExact(found,sel(arena,"setAppearance:"),appearance);
        } catch (Throwable ignored) {
            // The title bar keeps its look where AppKit does not answer as expected.
        } finally {
            if (pool!=null) try { POOL_POP.invokeExact(pool); } catch (Throwable ignored) {}
        }
    }
}
