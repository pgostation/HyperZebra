/** A single bounded streaming decoder. Times are source-file microseconds; transport is asynchronous. */
abstract class ButtonVideo {
    static final long MAX_FILE_BYTES=256L*1024*1024;
    static final int MAX_PIXELS=1920*1080;
    abstract HzImage frame();
    abstract long timeUs();
    abstract String state(); // loading, buffering, blocked, playing, paused, ended, unavailable
    abstract String error();
    abstract void request(boolean play,long seekUs); // negative: keep current time
    abstract void volume(int percent,boolean muted);
    abstract void close();
    /** The page's clip the browser's 3D takes its pictures from itself (a 3D board's video: VR-SPEC-ja.md §9.6), 0 when the
     *  pictures come through frame() */
    int pageClip(){return 0;}
    /** How many pictures the page's clip showed (pageClip's: they are not in frame()); -1 where frame() has them */
    int pictures(){return -1;}
}
