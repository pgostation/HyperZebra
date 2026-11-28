import java.awt.Cursor;
import java.io.ByteArrayInputStream;
import java.lang.foreign.Arena;
import java.lang.foreign.FunctionDescriptor;
import java.lang.foreign.Linker;
import java.lang.foreign.MemoryLayout;
import java.lang.foreign.MemorySegment;
import java.lang.foreign.SymbolLookup;
import java.lang.invoke.MethodHandle;
import java.lang.invoke.MethodHandles;
import java.lang.invoke.MethodType;
import javax.imageio.ImageIO;
import javax.swing.SwingUtilities;

import static java.lang.foreign.ValueLayout.*;

/** Reads the same AppKit cursor artwork and hotspot that AWT uses for its predefined cursor types. */
public final class NativeCursorMac {
    private static final Arena SHARED=Arena.global();
    private static final MethodHandle GET_CLASS, SELECTOR, POOL_PUSH, POOL_POP, SEND, RESPONDS, SEND_POINT, SEND_LENGTH, DISPATCH;
    private static final MemorySegment MAIN_QUEUE, READ;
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
        RESPONDS=linker.downcallHandle(msg,FunctionDescriptor.of(JAVA_BOOLEAN,ADDRESS,ADDRESS,ADDRESS));
        SEND_POINT=linker.downcallHandle(msg,FunctionDescriptor.of(MemoryLayout.structLayout(JAVA_DOUBLE,JAVA_DOUBLE),ADDRESS,ADDRESS));
        SEND_LENGTH=linker.downcallHandle(msg,FunctionDescriptor.of(JAVA_LONG,ADDRESS,ADDRESS));
        DISPATCH=linker.downcallHandle(system.find("dispatch_async_f").orElseThrow(),FunctionDescriptor.ofVoid(ADDRESS,ADDRESS,ADDRESS));
        MAIN_QUEUE=system.find("_dispatch_main_q").orElseThrow();
        try {
            READ=linker.upcallStub(MethodHandles.lookup().findStatic(NativeCursorMac.class,"read",
                MethodType.methodType(void.class,MemorySegment.class)),FunctionDescriptor.ofVoid(ADDRESS),SHARED);
        } catch (ReflectiveOperationException e) { throw new ExceptionInInitializerError(e); }
    }

    private NativeCursorMac() {}

    public static void request(int cursorType) throws Throwable {
        // AppKit reads run on its main queue without waiting for it from the Swing EDT.
        DISPATCH.invokeExact(MAIN_QUEUE,MemorySegment.ofAddress(cursorType+1L),READ);
    }

    private static String selector(int type) {
        return switch (type) {
            case Cursor.DEFAULT_CURSOR -> "arrowCursor";
            case Cursor.TEXT_CURSOR -> "IBeamCursor";
            case Cursor.HAND_CURSOR -> "pointingHandCursor";
            case Cursor.CROSSHAIR_CURSOR -> "crosshairCursor";
            case Cursor.WAIT_CURSOR -> "javaBusyButClickableCursor";
            case Cursor.MOVE_CURSOR -> "javaMoveCursor";
            case Cursor.N_RESIZE_CURSOR, Cursor.S_RESIZE_CURSOR -> "resizeUpDownCursor";
            case Cursor.E_RESIZE_CURSOR, Cursor.W_RESIZE_CURSOR -> "resizeLeftRightCursor";
            case Cursor.NE_RESIZE_CURSOR -> "javaResizeNECursor";
            case Cursor.NW_RESIZE_CURSOR -> "javaResizeNWCursor";
            case Cursor.SE_RESIZE_CURSOR -> "javaResizeSECursor";
            case Cursor.SW_RESIZE_CURSOR -> "javaResizeSWCursor";
            default -> null;
        };
    }

    private static MemorySegment sel(Arena arena,String name) throws Throwable {
        return (MemorySegment)SELECTOR.invokeExact(arena.allocateFrom(name));
    }

    private static void read(MemorySegment context) {
        int type=(int)context.address()-1;
        String shape=selector(type);
        if (shape==null) return;
        MemorySegment pool=null;
        try (Arena arena=Arena.ofConfined()) {
            pool=(MemorySegment)POOL_PUSH.invokeExact();
            MemorySegment cls=(MemorySegment)GET_CLASS.invokeExact(arena.allocateFrom("NSCursor"));
            MemorySegment key=sel(arena,shape);
            if (cls.address()==0 || !(boolean)RESPONDS.invokeExact(cls,sel(arena,"respondsToSelector:"),key)) return;
            MemorySegment cursor=(MemorySegment)SEND.invokeExact(cls,key);
            MemorySegment image=(MemorySegment)SEND.invokeExact(cursor,sel(arena,"image"));
            MemorySegment size=(MemorySegment)SEND_POINT.invokeExact((java.lang.foreign.SegmentAllocator)arena,image,sel(arena,"size"));
            MemorySegment point=(MemorySegment)SEND_POINT.invokeExact((java.lang.foreign.SegmentAllocator)arena,cursor,sel(arena,"hotSpot"));
            double w=size.get(JAVA_DOUBLE,0),h=size.get(JAVA_DOUBLE,8),x=point.get(JAVA_DOUBLE,0),y=point.get(JAVA_DOUBLE,8);
            if (!(w>0 && h>0 && w<=512 && h<=512 && Double.isFinite(x) && Double.isFinite(y))) return;
            MemorySegment data=(MemorySegment)SEND.invokeExact(image,sel(arena,"TIFFRepresentation"));
            long length=(long)SEND_LENGTH.invokeExact(data,sel(arena,"length"));
            if (length<=0 || length>4_194_304) return;
            MemorySegment bytes=(MemorySegment)SEND.invokeExact(data,sel(arena,"bytes"));
            if (bytes.address()==0) return;
            byte[] tiff=bytes.reinterpret(length).toArray(JAVA_BYTE);
            SwingUtilities.invokeLater(()->{
                try {
                    var bitmap=ImageIO.read(new ByteArrayInputStream(tiff));
                    if (bitmap!=null) RecordedCursor.useSystemArtwork(type,new RecordedCursor.Artwork(bitmap,w,h,x,y));
                } catch (java.io.IOException ignored) {}
            });
        } catch (Throwable ignored) {
            // Keep the Java shape if this runtime's AppKit cursor is unavailable.
        } finally {
            if (pool!=null) try { POOL_POP.invokeExact(pool); } catch (Throwable ignored) {}
        }
    }
}
