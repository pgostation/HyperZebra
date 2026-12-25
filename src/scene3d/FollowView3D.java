/**
 * The sums of a camera3D that follows (FOLLOW-CAMERA-3D-SPEC-ja.md §4.1), with neither the clock nor the screen: given the
 * seconds since the last step and where what it follows is now, where the camera is and which way it looks. Follow3D keeps one
 * for each camera that follows and puts the camera's follow… properties into it before each step; the tests drive it alone.
 * <p>
 * Each step: the point it should look at (what it follows, with followOffset as the camera sees it and followLookAhead, held
 * back by followDeadzone and kept in followBounds), the point it looks at brought toward that by followLag, then the camera
 * followDistance from that point, round it by followYaw and up by followPitch, turned to it. What lags is the point looked at,
 * so the camera's angle is always exact: nothing tilts or wobbles while it catches up.
 * <p>
 * The lag is the exact answer for a goal that moved in a straight line since the last step (a first-order lag; followLag is
 * what is left of the way after 1/60 s, as spriteFollowLag): the same movement gives the same path at 20, 60 or 144 pictures
 * a second, in a movie and in the browser.
 * <p>
 * Walls (followAvoid, §4.2): Follow3D casts the rays and says how far the view is free ({@link #wall}); the camera comes in
 * before a wall at once and goes back out slowly ({@link #arm}), on the same line from the point it looks at, so its angle
 * stays exact there too.
 */
final class FollowView3D {
	static final int NONE=0,MOVING=1,FRONT=2;
	static final String[] BEHIND_NAMES={"none","moving","front"};
	/** How far (m) it must have gone along the ground before the way it goes is taken again (followBehind moving) */
	static final double STRIDE=0.05;
	/** Coming toward the camera, nearer than this (degrees) to straight at it: the camera turns more slowly, not at all at 180 */
	static final double FACING=60;

	// the settings (Follow3D puts the camera's in before each step)
	double distance=5,pitch=20,yaw=0;
	/** where it looks, from what it follows: right, up and away as the camera sees it (m) */
	double[] offset={0,1,0};
	int behind=NONE;
	/** what is left after 1/60 s: across the ground and up and down; the turn round behind it */
	double lagSide=0.9,lagUp=0.9,turnLag=0.96;
	/** seconds ahead it looks along the way it goes (across the ground) */
	double lookAhead;
	/**
	 * The player turns it (followControl, FOLLOW-CAMERA-3D-SPEC-ja.md §3.3): it goes round behind only slowly (half way in
	 * STEERED_HALF seconds at the most), only while what it follows walks (targetWalks), away from it rather than across (not at
	 * all from 90°: walking across the picture as the camera sees it would swing the camera, and so the way across, round and
	 * round), and not while turnHeld (the player turned it in the last 2 seconds)
	 */
	boolean steered,turnHeld,targetWalks;
	static final double STEERED_HALF=0.6,ACROSS_FROM=45,ACROSS_TO=90;
	/** how far (m) it may move across the ground before the camera moves */
	double deadzone;
	/** x1,y1,z1,x2,y2,z2 the point looked at stays in (NaN: open that way), or null */
	double[] bounds;
	/**
	 * Several it follows (§3.6): how far it should stand to show them all (Follow3D.spread; NaN: followDistance). The distance
	 * goes there by followLag as the point it looks at does, the goal in a line between the steps, so it too is the same at any
	 * rate of pictures
	 */
	double spread=Double.NaN;
	private double spreadNow=Double.NaN,spreadWas=Double.NaN;
	/** How far it stands from the point it looks at, walls left out: followDistance, or as far as it has gone to show several */
	double distanceNow(){ return Double.isNaN(spread)||Double.isNaN(spreadNow)?distance:spreadNow; }

	/** followAvoid: how near (m) it may come, how much of what is left it goes back out each 1/60 s, how thick the view is */
	static final double ARM_MIN=0.3,ARM_BACK=0.95,ARM_RADIUS=0.2;

	// where it has got to
	boolean started;
	/** followAvoid: how far (m) it stands from the point it looks at now; NaN: as far as followDistance (no wall yet) */
	double arm=Double.NaN;
	/** the free distance at the last wall step, and followDistance then */
	private double armFree=Double.NaN,armWant=Double.NaN;
	/** the point it looks at now */
	final double[] look=new double[3];
	/** the goal at the last step; what it followed then */
	private final double[] goalWas=new double[3],targetWas=new double[3];
	/** what it follows, lagged by followLookAhead: the difference is how far ahead it looks */
	private final double[] trail=new double[3];
	/** the middle of the deadzone */
	private final double[] held=new double[3];
	/** where it was when the way it goes was last taken */
	private final double[] anchor=new double[3];
	/** the way (degrees, 0 = +Z) the camera stands behind, as it has turned so far, and the way it turns toward */
	double heading,headingWant;
	/** the way what it follows faced at the last step */
	private double bodyWas;
	/** the next step's goal is where the camera goes from, not a movement (another target, following again) */
	private boolean fresh;

	/** One step: dt seconds since the last, what it follows at, and the way that faces (degrees about Y, +Z ahead) */
	void step(double dt,double[] target,double bodyYaw){
		if(!started){ start(target,bodyYaw); return; }
		if(!(dt>0))dt=0;
		// moved further than twice the distance in one step (put in another room): the camera goes with it at once
		if(Math.hypot(Math.hypot(target[0]-targetWas[0],target[1]-targetWas[1]),target[2]-targetWas[2])>2*Math.max(Math.max(distance,distanceNow()),0.5)){
			start(target,bodyYaw);
			return;
		}
		// in steps of at most 1/240 s, what it follows going in a line between where it was and where it is: the look ahead, the
		// deadzone, the bounds and the turn are not straight lines, and so the path stays the same at 20 or 144 pictures a second
		int n=dt<=SUB?1:(int)Math.min(MAX_SUBS,Math.ceil(dt/SUB));
		double[] from=targetWas.clone(),u=new double[3];
		double yawFrom=bodyWas,turned=wrap(bodyYaw-bodyWas);
		if(Double.isNaN(spread))spreadNow=spreadWas=Double.NaN;
		else if(Double.isNaN(spreadNow)||Double.isNaN(spreadWas))spreadNow=spreadWas=spread; // (several from now: there at once)
		double s0=spreadWas;
		for(int i=1;i<=n;i++){
			double f=i/(double)n;
			for(int a=0;a<3;a++)u[a]=i==n?target[a]:from[a]+(target[a]-from[a])*f;
			if(!Double.isNaN(spread)){
				double g0=s0+(spread-s0)*(i-1)/n,g=i==n?spread:s0+(spread-s0)*f;
				spreadNow=lagged(spreadNow,g0,g,rate(lagSide),dt/n);
			}
			sub(dt/n,u,i==n?bodyYaw:wrap(yawFrom+turned*f));
		}
		spreadWas=spread;
		bodyWas=bodyYaw;
	}
	/** the longest step worked out in one, and the most steps one is cut into */
	static final double SUB=1/240.0;
	static final int MAX_SUBS=64;
	private void sub(double dt,double[] target,double bodyYaw){
		turn(dt,target,bodyYaw);
		// how far ahead it looks: what it follows less where it was lookAhead seconds ago, as near as a lag gives it
		if(lookAhead>0){
			double k=1/lookAhead;
			trail[0]=lagged(trail[0],targetWas[0],target[0],k,dt);
			trail[2]=lagged(trail[2],targetWas[2],target[2],k,dt);
		}else{ trail[0]=target[0]; trail[2]=target[2]; }
		trail[1]=target[1];
		double[] goal=goal(target,true);
		if(fresh){ System.arraycopy(goal,0,goalWas,0,3); fresh=false; }
		double ks=rate(lagSide),ku=rate(lagUp);
		look[0]=lagged(look[0],goalWas[0],goal[0],ks,dt);
		look[1]=lagged(look[1],goalWas[1],goal[1],ku,dt);
		look[2]=lagged(look[2],goalWas[2],goal[2],ks,dt);
		System.arraycopy(goal,0,goalWas,0,3);
		System.arraycopy(target,0,targetWas,0,3);
	}

	/** At once where it should be: the first step, after a jump */
	void start(double[] target,double bodyYaw){
		heading=headingWant=bodyWas=bodyYaw;
		System.arraycopy(target,0,trail,0,3);
		System.arraycopy(target,0,anchor,0,3);
		System.arraycopy(target,0,targetWas,0,3);
		double[] goal=goal(target,false);
		System.arraycopy(goal,0,look,0,3);
		System.arraycopy(goal,0,goalWas,0,3);
		spreadNow=spreadWas=spread;
		started=true; fresh=false;
	}

	/** It follows another (or the same from a camera put somewhere else): from where it looks now, lagging toward the new goal */
	void retarget(double[] target){
		if(!started)return;
		System.arraycopy(target,0,trail,0,3);
		System.arraycopy(target,0,anchor,0,3);
		System.arraycopy(target,0,targetWas,0,3);
		held[0]=Double.NaN; // (the deadzone starts again round the new goal)
		fresh=true;
	}

	/**
	 * Following again from a camera a script put somewhere: the camera stays where it is and lags toward its place (the angle is
	 * the follow's at once; behind what it follows, the way round as the camera faces now)
	 */
	void resume(double[] camera,double cameraYaw,double[] target){
		if(behind!=NONE)heading=headingWant=wrap(cameraYaw-180-yaw); // (round where it stands until what it follows goes)
		double y=Math.toRadians(cameraYaw()),p=Math.toRadians(pitchNow());
		if(!Double.isNaN(spread)&&Double.isNaN(spreadNow))spreadNow=spreadWas=spread;
		double d=distanceNow();
		look[0]=camera[0]-d*Math.sin(y)*Math.cos(p);
		look[1]=camera[1]-d*Math.sin(p);
		look[2]=camera[2]-d*Math.cos(y)*Math.cos(p);
		started=true;
		retarget(target);
	}

	/** The way it stands behind: toward the way what it follows goes or faces, by followTurnLag */
	private void turn(double dt,double[] target,double bodyYaw){
		if(behind==NONE)return;
		if(behind==FRONT)headingWant=bodyYaw;
		else{
			double dx=target[0]-anchor[0],dz=target[2]-anchor[2];
			if(Math.hypot(dx,dz)>=STRIDE){
				headingWant=Math.toDegrees(Math.atan2(dx,dz));
				anchor[0]=target[0]; anchor[1]=target[1]; anchor[2]=target[2];
			}
		}
		double diff=wrap(headingWant-heading);
		double k=turnLag<=0?1:1-Math.pow(Math.min(0.99,turnLag),dt*60);
		if(steered&&behind==MOVING){
			if(turnHeld||!targetWalks)return;
			k=Math.min(k,1-Math.pow(0.5,dt/STEERED_HALF));
			k*=Math.max(0,Math.min(1,(ACROSS_TO-Math.abs(diff))/(ACROSS_TO-ACROSS_FROM)));
		}
		// coming toward the camera: the nearer to straight at it, the slower it turns (not at all straight at it), so walking down
		// the picture does not swing the camera round each time
		if(behind==MOVING)k*=Math.max(0,Math.min(1,(180-Math.abs(diff))/FACING));
		heading=wrap(heading+diff*k);
	}

	/** Where it should look: what it follows with the offset and the look ahead, held by the deadzone, kept in the bounds */
	private double[] goal(double[] target,boolean hold){
		double y=Math.toRadians(cameraYaw());
		double rx=Math.cos(y),rz=-Math.sin(y),fx=-Math.sin(y),fz=-Math.cos(y);
		double[] p={
			target[0]+rx*offset[0]+fx*offset[2]+(target[0]-trail[0]),
			target[1]+offset[1],
			target[2]+rz*offset[0]+fz*offset[2]+(target[2]-trail[2])};
		if(deadzone>0&&hold&&!Double.isNaN(held[0])){
			double dx=p[0]-held[0],dz=p[2]-held[2],d=Math.hypot(dx,dz);
			if(d>deadzone){ held[0]=p[0]-dx/d*deadzone; held[2]=p[2]-dz/d*deadzone; }
			held[1]=p[1];
		}else System.arraycopy(p,0,held,0,3);
		double[] g=held.clone();
		if(bounds!=null)for(int a=0;a<3;a++){
			double lo=bounds[a],hi=bounds[a+3];
			if(!Double.isNaN(lo)&&!Double.isNaN(hi)&&lo>hi){ double t=lo; lo=hi; hi=t; }
			if(!Double.isNaN(lo)&&g[a]<lo)g[a]=lo;
			if(!Double.isNaN(hi)&&g[a]>hi)g[a]=hi;
		}
		return g;
	}

	/**
	 * followAvoid's step: the view from the point it looks at is free for free metres (the rays) after dt seconds. Nearer than
	 * the camera is: it comes in at once; further: back out by 5% of what is left each 1/60 s (a wall that went by does not
	 * swing the camera out and in). Held by no wall, it keeps to followDistance as that changes (a tween of it is not slowed).
	 */
	void wall(double free,double dt){
		double want=Math.max(0,distanceNow());
		free=Math.min(want,Math.max(Math.min(ARM_MIN,want),free));
		boolean held=!Double.isNaN(arm)&&!Double.isNaN(armWant)&&arm<armWant-1e-9;
		if(Double.isNaN(arm)||free<=arm||!held)arm=free;
		else arm=free-(free-arm)*Math.pow(ARM_BACK,Math.max(0,dt)*60);
		armFree=free; armWant=want;
	}
	/** followAvoid off: at followDistance again */
	void noWall(){ arm=armFree=armWant=Double.NaN; }
	/** How far it stands now from the point it looks at */
	double armNow(){ double d=Math.max(0,distanceNow()); return Double.isNaN(arm)?d:Math.min(arm,d); }

	/** From the point it looks at toward the camera (a unit vector); its right and its up as the camera sees them */
	double[] away(){
		double y=Math.toRadians(cameraYaw()),p=Math.toRadians(pitchNow());
		return new double[]{Math.sin(y)*Math.cos(p),Math.sin(p),Math.cos(y)*Math.cos(p)};
	}
	double[] right(){ double y=Math.toRadians(cameraYaw()); return new double[]{Math.cos(y),0,-Math.sin(y)}; }
	double[] up(){
		double y=Math.toRadians(cameraYaw()),p=Math.toRadians(pitchNow());
		return new double[]{-Math.sin(y)*Math.sin(p),Math.cos(p),-Math.cos(y)*Math.sin(p)};
	}

	/** The way the camera stands from the point it looks at (degrees about Y, 0: on the +Z side, looking toward -Z) */
	double cameraYaw(){ return behind==NONE?yaw:wrap(heading+180+yaw); }
	double pitchNow(){ return Math.max(-90,Math.min(90,pitch)); }

	/** Where the camera is (followAvoid: before the wall) */
	double[] position(){
		double y=Math.toRadians(cameraYaw()),p=Math.toRadians(pitchNow()),d=armNow();
		return new double[]{look[0]+d*Math.sin(y)*Math.cos(p),look[1]+d*Math.sin(p),look[2]+d*Math.cos(y)*Math.cos(p)};
	}
	/** Its turn as the rotation property's degrees x,y,z: looking down by the pitch, round by its yaw */
	double[] rotation(){ return new double[]{-pitchNow(),cameraYaw(),0}; }

	/** Whether it has come to rest: at its goal and turned all the way (what it follows still) */
	boolean settled(){
		if(!started)return true;
		for(int a=0;a<3;a++)if(Math.abs(look[a]-goalWas[a])>1e-4)return false;
		if(lookAhead>0&&(Math.abs(trail[0]-targetWas[0])>1e-4||Math.abs(trail[2]-targetWas[2])>1e-4))return false;
		if(!Double.isNaN(arm)&&!Double.isNaN(armFree)&&arm<armFree-1e-4)return false; // (going back out from a wall)
		if(!Double.isNaN(spread)&&!Double.isNaN(spreadNow)&&Math.abs(spreadNow-spread)>1e-4)return false; // (several: going out or in)
		if(behind==NONE)return true;
		double d=Math.abs(wrap(headingWant-heading));
		return d<0.01||steered&&behind==MOVING&&(turnHeld||!targetWalks||d>=ACROSS_TO); // (steered: it does not turn there)
	}

	/** A lag's rate (per second) from what is left after 1/60 s; infinite: none */
	static double rate(double lag){
		if(!(lag>0))return Double.POSITIVE_INFINITY;
		return -60*Math.log(Math.min(0.99,lag));
	}
	/**
	 * Where y comes to after dt seconds of a lag of rate k toward a goal that went from u0 to u in a straight line meanwhile (the
	 * exact answer of y' = k(u - y)): the same whether the time is taken in one step or many
	 */
	static double lagged(double y,double u0,double u,double k,double dt){
		if(Double.isInfinite(k))return u;
		double kd=k*dt,e=Math.exp(-kd);
		double g=kd<1e-6?1-kd/2:-Math.expm1(-kd)/kd;
		return u-(u-u0)*g+(y-u0)*e;
	}
	static double wrap(double deg){ deg%=360; if(deg>180)deg-=360; if(deg<-180)deg+=360; return deg; }
}
