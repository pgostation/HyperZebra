import java.awt.geom.PathIterator;
import java.util.ArrayList;
import java.util.Arrays;
import java.util.List;

/** A curve in saved card coordinates, with an adaptive arc-length lookup table. */
final class MotionPath {
    record Point(double x, double y, double angle) {}
    private record Segment(double x0,double y0,double x1,double y1,double x2,double y2,double x3,double y3) {
        Point at(double t) {
            double a=1-t;
            double dx=a*a*(x1-x0)+2*a*t*(x2-x1)+t*t*(x3-x2);
            double dy=a*a*(y1-y0)+2*a*t*(y2-y1)+t*t*(y3-y2);
            if (dx==0 && dy==0) {
                double near=t<.5?Math.min(1,t+.0001):Math.max(0,t-.0001), b=1-near;
                dx=b*b*(x1-x0)+2*b*near*(x2-x1)+near*near*(x3-x2);
                dy=b*b*(y1-y0)+2*b*near*(y2-y1)+near*near*(y3-y2);
            }
            return new Point(a*a*a*x0+3*a*a*t*x1+3*a*t*t*x2+t*t*t*x3,
                a*a*a*y0+3*a*a*t*y1+3*a*t*t*y2+t*t*t*y3,Math.atan2(dy,dx)*180/Math.PI);
        }
        static Segment line(double x0,double y0,double x1,double y1) {
            return new Segment(x0,y0,(2*x0+x1)/3,(2*y0+y1)/3,(x0+2*x1)/3,(y0+2*y1)/3,x1,y1);
        }
    }

    private final List<Segment> segments;
    private final double[] lengths, parameters;

    static MotionPath from(OShape shape) {
        List<Segment> segments=new ArrayList<>();
        var transform=java.awt.geom.AffineTransform.getTranslateInstance(shape.left,shape.top);
        transform.concatenate(shape.rotationTransform());
        PathIterator it=shape.geometry().getPathIterator(transform);
        double[] v=new double[6];
        double x=0,y=0,firstX=0,firstY=0;
        for (;!it.isDone();it.next()) {
            if (segments.size()>=8192) return null;
            switch (it.currentSegment(v)) {
                case PathIterator.SEG_MOVETO -> {
                    if (!segments.isEmpty()) return new MotionPath(segments);
                    x=firstX=v[0]; y=firstY=v[1];
                }
                case PathIterator.SEG_LINETO -> {
                    if (x!=v[0] || y!=v[1]) segments.add(Segment.line(x,y,v[0],v[1]));
                    x=v[0]; y=v[1];
                }
                case PathIterator.SEG_QUADTO -> {
                    segments.add(new Segment(x,y,(x+2*v[0])/3,(y+2*v[1])/3,(v[2]+2*v[0])/3,(v[3]+2*v[1])/3,v[2],v[3]));
                    x=v[2]; y=v[3];
                }
                case PathIterator.SEG_CUBICTO -> {
                    segments.add(new Segment(x,y,v[0],v[1],v[2],v[3],v[4],v[5]));
                    x=v[4]; y=v[5];
                }
                case PathIterator.SEG_CLOSE -> {
                    if (x!=firstX || y!=firstY) segments.add(Segment.line(x,y,firstX,firstY));
                    x=firstX; y=firstY;
                }
                default -> {}
            }
        }
        return segments.isEmpty()?null:new MotionPath(segments);
    }

    private MotionPath(List<Segment> segments) {
        this.segments=segments;
        List<Double> arc=new ArrayList<>(), times=new ArrayList<>();
        arc.add(0.0);times.add(0.0);
        int depth=0;
        while (depth<9 && (long)segments.size()*(1<<depth)<32768) depth++;
        for (int i=0;i<segments.size();i++) {
            Segment s=segments.get(i);
            subdivide(s,i,0,1,s.at(0),s.at(1),depth,arc,times);
        }
        lengths=new double[arc.size()];
        parameters=new double[times.size()];
        for (int i=0;i<arc.size();i++) { lengths[i]=arc.get(i); parameters[i]=times.get(i); }
    }

    private static void subdivide(Segment s,int index,double a,double b,Point start,Point end,int depth,
                                  List<Double> arc,List<Double> times) {
        double third=(b-a)/3;
        Point p=s.at(a+third), q=s.at(b-third);
        double dx=end.x-start.x, dy=end.y-start.y;
        if (depth>0 && (Math.hypot(p.x-start.x-dx/3,p.y-start.y-dy/3)>.12
                || Math.hypot(q.x-end.x+dx/3,q.y-end.y+dy/3)>.12)) {
            double middle=(a+b)/2;
            Point centre=s.at(middle);
            subdivide(s,index,a,middle,start,centre,depth-1,arc,times);
            subdivide(s,index,middle,b,centre,end,depth-1,arc,times);
        } else {
            arc.add(arc.get(arc.size()-1)+Math.hypot(dx,dy));
            times.add(index+b);
        }
    }

    /**
     * The path as its lookup has it, for a player of its own (the Godot runtime, GODOT-INTEROP-SPEC-ja.md §5.6): the
     * segments' control points (x0, y0 … x3, y3, eight a segment), the arc lengths and the segment parameters at them.
     */
    double[][] table() {
        double[] points=new double[segments.size()*8];
        for (int i=0;i<segments.size();i++) {
            Segment s=segments.get(i);
            double[] p={s.x0,s.y0,s.x1,s.y1,s.x2,s.y2,s.x3,s.y3};
            System.arraycopy(p,0,points,i*8,8);
        }
        return new double[][]{points,lengths.clone(),parameters.clone()};
    }

    Point at(double fraction,boolean constantSpeed) {
        double progress=Math.min(1,Math.max(0,fraction));
        double parameter=progress*segments.size();
        if (constantSpeed && progress>0 && progress<1 && lengths[lengths.length-1]>0) {
            double distance=progress*lengths[lengths.length-1];
            int i=Arrays.binarySearch(lengths,distance);
            if (i>=0) parameter=parameters[i];
            else {
                i=-i-1;
                double ratio=(distance-lengths[i-1])/(lengths[i]-lengths[i-1]);
                parameter=parameters[i-1]+ratio*(parameters[i]-parameters[i-1]);
            }
        }
        int index=Math.min(segments.size()-1,(int)parameter);
        return segments.get(index).at(parameter-index);
    }

    /** Source edits invalidate the lookup. Runtime animation of the source does not affect followers. */
    record Geometry(int x,int y,int width,int height,float angle,int sides,String kind,String path) {
        static Geometry of(OShape s) {
            return new Geometry(s.left,s.top,s.width,s.height,s.rotation,s.sides,s.kind,s.pathData);
        }
    }
}
