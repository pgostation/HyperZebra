/** Immutable, persisted media assignment; playback lives in AnimationSession, never here. */
final class ButtonMedia {
    static final ButtonMedia NONE=new ButtonMedia(0,"","contain","auto",-1);
    final int resource,repeat;
    final String uri,fit,start,kind;
    final int videoWidth,videoHeight,volume,poster;
    final long videoDurationMs,inMs,outMs;
    final boolean audio,muted;
    /** a movie's own controller bar (play/pause and a position track) under its picture */
    final boolean controller;
    final ChromaKey key;
    /** the controller bar's height in card pixels, under the movie picture (QuickTime's movie controller is 16) */
    static final int CONTROLLER_HEIGHT=16;
    ButtonMedia(int resource,String uri,String fit,String start,int repeat){
        this(resource,uri,fit,start,repeat,"gif",0,0,0,false,100,false,0,0,0,ChromaKey.NONE);
    }
    ButtonMedia(int resource,String uri,String fit,String start,int repeat,String kind,int width,int height,long duration,boolean audio,int volume,boolean muted,long inMs,long outMs,int poster,ChromaKey key){
        this(resource,uri,fit,start,repeat,kind,width,height,duration,audio,volume,muted,inMs,outMs,poster,key,false);
    }
    ButtonMedia(int resource,String uri,String fit,String start,int repeat,String kind,int width,int height,long duration,boolean audio,int volume,boolean muted,long inMs,long outMs,int poster,ChromaKey key,boolean controller){
        this.controller=controller&&kind.equals("video");this.resource=resource;this.uri=uri;this.fit=fit;this.start=start;this.repeat=repeat;this.kind=kind;
        videoWidth=width;videoHeight=height;videoDurationMs=duration;this.audio=audio;this.volume=volume;this.muted=muted;
        this.inMs=inMs;this.outMs=outMs;this.poster=poster;this.key=key;
    }
    boolean video(){return kind.equals("video");}
    String resourceType(){return video()?"VIDE":"ANIM";}
    long endMs(){return outMs>0?Math.min(outMs,videoDurationMs):videoDurationMs;}
    long spanUs(){return Math.max(1,endMs()-inMs)*1000;}
    /** the controller bar is drawn and takes clicks: a movie button at least a bar and a play box tall/wide */
    boolean showsController(int w,int h){return controller&&h>CONTROLLER_HEIGHT&&w>=CONTROLLER_HEIGHT*2;}
    boolean active(){return resource!=0||!uri.isEmpty();}
    @Override public boolean equals(Object o){return o instanceof ButtonMedia m&&resource==m.resource&&repeat==m.repeat&&uri.equals(m.uri)&&fit.equals(m.fit)&&start.equals(m.start)&&kind.equals(m.kind)&&videoWidth==m.videoWidth&&videoHeight==m.videoHeight&&videoDurationMs==m.videoDurationMs&&audio==m.audio&&volume==m.volume&&muted==m.muted&&inMs==m.inMs&&outMs==m.outMs&&poster==m.poster&&controller==m.controller&&key.equals(m.key);}
    @Override public int hashCode(){return java.util.Objects.hash(resource,repeat,uri,fit,start,kind,videoWidth,videoHeight,videoDurationMs,audio,volume,muted,inMs,outMs,poster,key,controller);}
    static ButtonMedia read(XmlIn in) throws XmlException {
        int id=integer(in,"resource",0),repeat=integer(in,"repeat",-1);
        String uri=value(in,"uri",""),fit=value(in,"fit","contain"),start=value(in,"start","auto");
        if(!fit.equals("contain")&&!fit.equals("cover")&&!fit.equals("stretch")&&!fit.equals("native"))fit="contain";
        if(!start.equals("auto")&&!start.equals("click")&&!start.equals("script"))start="auto";
        String kind=value(in,"kind","gif");
        int w=integer(in,"width",0),h=integer(in,"height",0),volume=Math.max(0,Math.min(100,integer(in,"volume",100))),poster=integer(in,"poster",0);
        long duration=longValue(in,"durationMs",0),from=longValue(in,"inMs",0),to=longValue(in,"outMs",0);
        boolean audio=Boolean.parseBoolean(value(in,"audio","false")),muted=Boolean.parseBoolean(value(in,"muted","false")),controller=Boolean.parseBoolean(value(in,"controller","false"));
        int rgb;try{rgb=Integer.parseInt(value(in,"keyColor","00ff00"),16);}catch(NumberFormatException e){rgb=0x00ff00;}
        ChromaKey key=new ChromaKey(Boolean.parseBoolean(value(in,"keyEnabled","false")),rgb,integer(in,"keyTolerance",0),integer(in,"keyFeather",0));
        in.skipElement();
        if(!kind.equals("video"))return new ButtonMedia(id,uri,fit,start,Math.max(-1,repeat));
        if(w<1||h<1||w>1920||h>1920||(long)w*h>ButtonVideo.MAX_PIXELS||duration<1||duration>86400000||from<0||from>=duration||to<0||to>duration||to>0&&to<=from)return NONE;
        return new ButtonMedia(id,uri,fit,start,Math.max(-1,repeat),kind,w,h,duration,audio,volume,muted,from,to,poster,key,controller);
    }
    private static String value(XmlIn in,String key,String d){String s=in.getAttributeValue(null,key);return s==null?d:s;}
    private static int integer(XmlIn in,String key,int d){try{return Integer.parseInt(value(in,key,""));}catch(NumberFormatException e){return d;}}
    private static long longValue(XmlIn in,String key,long d){try{return Long.parseLong(value(in,key,""));}catch(NumberFormatException e){return d;}}
    void write(XmlOut out) throws XmlException {
        if(!active())return;
        out.writeStartElement("buttonMedia");out.writeAttribute("version","1");
        out.writeAttribute("resource",Integer.toString(resource));out.writeAttribute("uri",uri);
        out.writeAttribute("fit",fit);out.writeAttribute("start",start);out.writeAttribute("repeat",Integer.toString(repeat));
        if(video()){
            out.writeAttribute("kind","video");out.writeAttribute("width",""+videoWidth);out.writeAttribute("height",""+videoHeight);out.writeAttribute("durationMs",""+videoDurationMs);
            out.writeAttribute("audio",""+audio);out.writeAttribute("volume",""+volume);out.writeAttribute("muted",""+muted);out.writeAttribute("inMs",""+inMs);out.writeAttribute("outMs",""+outMs);out.writeAttribute("poster",""+poster);
            if(controller)out.writeAttribute("controller","true");
            out.writeAttribute("keyEnabled",""+key.enabled);out.writeAttribute("keyColor",Integer.toHexString(key.rgb));out.writeAttribute("keyTolerance",""+key.tolerance);out.writeAttribute("keyFeather",""+key.feather);
        }
        out.writeEndElement();
    }
    static int[] bounds(int iw,int ih,int w,int h,String fit){
        double s=fit.equals("native")?1:fit.equals("cover")?Math.max((double)w/iw,(double)h/ih):Math.min((double)w/iw,(double)h/ih);
        int fw=fit.equals("stretch")?w:Math.max(1,(int)Math.round(iw*s)),fh=fit.equals("stretch")?h:Math.max(1,(int)Math.round(ih*s));
        return new int[]{(w-fw)/2,(h-fh)/2,fw,fh};
    }
}
