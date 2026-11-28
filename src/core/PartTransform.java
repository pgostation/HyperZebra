/** Affine transform in logical card coordinates, shared by rendering and hit testing. */
record PartTransform(double a, double b, double c, double d, double x, double y) {
    static final PartTransform IDENTITY = new PartTransform(1,0,0,1,0,0);
    static PartTransform of(double cx,double cy,double dx,double dy,double rotation,double sx,double sy) {
        if (rotation == 0 && sx == 1 && sy == 1)
            return dx == 0 && dy == 0 ? IDENTITY : new PartTransform(1,0,0,1,dx,dy);
        double angle = rotation * Math.PI / 180;
        double cos = Math.cos(angle), sin = Math.sin(angle);
        double a = cos*sx, b = sin*sx, c = -sin*sy, d = cos*sy;
        return new PartTransform(a,b,c,d,cx+dx-a*cx-c*cy,cy+dy-b*cx-d*cy);
    }
    PartTransform then(PartTransform outer) {
        if (outer == IDENTITY) return this;
        if (this == IDENTITY) return outer;
        return new PartTransform(outer.a*a+outer.c*b,outer.b*a+outer.d*b,outer.a*c+outer.c*d,outer.b*c+outer.d*d,
            outer.px(x,y),outer.py(x,y));
    }
    boolean translatedOnly() { return a == 1 && b == 0 && c == 0 && d == 1 && x == (int)x && y == (int)y; }
    double px(double px,double py) { return a*px+c*py+x; }
    double py(double px,double py) { return b*px+d*py+y; }
    double inverseX(double px,double py) { return (d*(px-x)-c*(py-y))/(a*d-b*c); }
    double inverseY(double px,double py) { return (a*(py-y)-b*(px-x))/(a*d-b*c); }

    int[] bounds(int left,int top,int right,int bottom) {
        double x1=px(left,top), x2=px(right,top), x3=px(left,bottom), x4=px(right,bottom);
        double y1=py(left,top), y2=py(right,top), y3=py(left,bottom), y4=py(right,bottom);
        return new int[]{(int)Math.floor(Math.min(Math.min(x1,x2),Math.min(x3,x4))),
            (int)Math.floor(Math.min(Math.min(y1,y2),Math.min(y3,y4))),
            (int)Math.ceil(Math.max(Math.max(x1,x2),Math.max(x3,x4))),
            (int)Math.ceil(Math.max(Math.max(y1,y2),Math.max(y3,y4)))};
    }
}
