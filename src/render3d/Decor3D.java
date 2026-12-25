/**
 * The decoration presets (3D-MODELER-SPEC-ja.md §6.2, version 2): furniture, small things, nature and the town's things.
 * Each stands on y = 0 with its middle at x = z = 0, its front toward +Z. Their materials: slot 1 the preset's own (Info's
 * material, the model's material), the others material presets (Made.slotLooks). Trees, rocks, bushes and grass change with
 * the seed, so a forest of them is not one tree repeated.
 */
final class Decor3D {
	private Decor3D(){}

	private static Recipe3D.Param n(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,"m"); }
	private static Recipe3D.Param k(String name,float min,float max,float def){ return Recipe3D.Param.number(name,min,max,def,""); }
	private static Recipe3D.Param i(String name,int min,int max,int def){ return Recipe3D.Param.integer(name,min,max,def); }
	private static Recipe3D.Param f(String name,boolean def){ return Recipe3D.Param.flag(name,def); }
	private static Recipe3D.Param c(String name,String... choices){ return Recipe3D.Param.choice(name,choices); }
	private static void add(String id,String look,String material,Presets3D.Maker m,Recipe3D.Param... ps){ Presets3D.register(new Presets3D.Info(id,Presets3D.DECOR,look,material,m,ps)); }

	/** the same at version 2: `now` makes the newest shape, `old` the one recipes saved as @1 keep */
	private static void add2(String id,String look,String material,Presets3D.Maker now,Presets3D.Maker old,Recipe3D.Param... ps){ Presets3D.register(new Presets3D.Info(id,2,Presets3D.DECOR,look,material,r->r.version>=2?now.make(r):old.make(r),ps)); }

	private static Presets3D.Made made(Kit3D k,String... looks){
		Presets3D.Made m=new Presets3D.Made(k.mesh());
		for(String l:looks)m.slotLooks.add(l);
		return m;
	}

	static void register(){
		// ---- furniture
		add("furniture/chair","A chair; without a back, a stool","wood/light",Decor3D::chair,n("seatheight",0.2f,1.2f,0.45f),n("width",0.25f,1.2f,0.45f),n("depth",0.25f,1.2f,0.45f),n("back",0,1.2f,0.45f),f("cushion",false));
		add("furniture/table","A table: square or round, on four legs or one","wood/light",Decor3D::table,c("shape","square","round"),n("width",0.3f,6,1.2f),n("depth",0.3f,4,0.8f),n("height",0.3f,1.4f,0.74f),c("legs","four","one"));
		add("furniture/desk","A desk with drawers","wood/light",Decor3D::desk,n("width",0.6f,3,1.2f),n("depth",0.4f,1.2f,0.6f),n("height",0.5f,1.2f,0.74f),i("drawers",0,4,3));
		add("furniture/sofa","A sofa","fabric/grey",Decor3D::sofa,n("width",0.8f,4,2),n("depth",0.6f,1.4f,0.9f),n("height",0.5f,1.2f,0.8f),i("seats",1,5,3),f("arms",true));
		add("furniture/bed","A bed with a pillow and a cover","wood/dark",Decor3D::bed,n("width",0.8f,2.4f,1.4f),n("length",1.6f,2.4f,2),n("height",0.3f,0.8f,0.45f),f("headboard",true));
		add("furniture/bookshelf","Shelves, with books on them or not","wood/dark",Decor3D::bookshelf,n("width",0.4f,3,0.8f),n("height",0.4f,3,1.8f),n("depth",0.2f,0.8f,0.3f),i("shelves",1,10,5),f("books",true));
		add("furniture/dresser","A chest of drawers","wood/light",Decor3D::dresser,n("width",0.4f,2.5f,1),n("height",0.4f,2,0.9f),n("depth",0.3f,1,0.5f),i("drawers",1,8,3));
		add("furniture/floorlamp","A standing lamp that lights the room","metal/iron",Decor3D::floorlamp,n("height",0.8f,2.5f,1.6f),k("brightness",0,50,6));
		add("furniture/curtain","A curtain with folds","fabric/red",Decor3D::curtain,n("width",0.3f,6,1.4f),n("height",0.5f,4,2.2f),i("folds",1,30,8));
		add("furniture/clock","A wall clock","wood/dark",Decor3D::clock,n("radius",0.08f,1,0.18f));
		add("furniture/tv","A flat television on a stand","plastic/black",Decor3D::tv,n("width",0.4f,3,1.1f));
		add("furniture/counter","A kitchen counter with a sink","paint/white",Decor3D::counter,n("width",0.6f,6,2),n("height",0.6f,1.2f,0.9f),n("depth",0.4f,1,0.6f),f("sink",true));
		// ---- small things
		add("prop/cup","A cup with a handle","ceramic",Decor3D::cup,n("radius",0.02f,0.2f,0.04f),n("height",0.03f,0.3f,0.09f));
		add2("prop/plate","A plate","ceramic",Nature3D::plate,r->made(new Kit3D().cone(0,0,0,r.number("radius")*0.6f,r.number("radius"),0.02f,32)),n("radius",0.05f,0.5f,0.13f));
		add2("prop/bottle","A bottle","glass",Nature3D::bottle,Decor3D::bottle,n("height",0.08f,1,0.3f),n("radius",0.02f,0.2f,0.04f));
		add2("prop/book","A closed book","fabric/red",Nature3D::book,Decor3D::book,n("width",0.08f,0.5f,0.16f),n("height",0.1f,0.6f,0.24f),n("thickness",0.005f,0.2f,0.03f));
		add("prop/crate","A wooden crate","wood/planks",Decor3D::crate,n("size",0.1f,3,0.6f));
		add("prop/barrel","A barrel with metal hoops","wood/planks",Decor3D::barrel,n("height",0.3f,3,0.9f),n("radius",0.1f,1.5f,0.3f));
		add("prop/key","A key","metal/brass",Decor3D::key,n("length",0.03f,1,0.08f));
		add2("prop/coin","A coin","metal/gold",Nature3D::coin,r->made(new Kit3D().cylinder(0,0,0,r.number("radius"),r.number("radius")*0.15f,32)),n("radius",0.005f,0.2f,0.012f));
		add("prop/chest","A treasure chest whose lid opens","wood/planks",Decor3D::chest,n("width",0.3f,2,0.7f),n("depth",0.2f,1.5f,0.45f),n("height",0.2f,1.5f,0.4f));
		add2("prop/sword","A sword","metal/silver",Nature3D::sword,Decor3D::sword,n("length",0.3f,2,0.9f));
		add("prop/shield","A shield","wood/planks",Decor3D::shield,c("shape","round","heater"),n("size",0.3f,1.5f,0.6f));
		add2("prop/staff","A staff with a gem at the top","wood/dark",Nature3D::staff,Decor3D::staff,n("height",0.6f,3,1.6f));
		add("prop/flag","A flag on a pole","fabric/red",Decor3D::flag,n("height",1,15,3),n("width",0.3f,5,1.2f));
		add("prop/sign","A signpost with a board","wood/light",Decor3D::sign,n("height",0.6f,4,1.6f),n("width",0.2f,3,0.8f));
		add2("prop/flowerpot","A pot with a plant","ceramic/terracotta",Nature3D::flowerpot,Decor3D::flowerpot,n("size",0.1f,1.5f,0.3f));
		add2("prop/candle","A candle that gives a small light","wax",Nature3D::candle,Decor3D::candle,n("height",0.03f,0.5f,0.15f),k("brightness",0,5,0.6f));
		// ---- nature
		add2("nature/tree","A tree: broadleaf, conifer, palm or bare; each seed another tree","nature/bark",Nature3D::tree,Decor3D::tree,c("kind","broadleaf","conifer","palm","bare"),n("height",1,40,6),k("crown",0.3f,2,1));
		add2("nature/bush","A bush","nature/leaves",Nature3D::bush,r->made(new Kit3D().mesh(Kit3D.lump(r.seed,r.number("size")/2,0.35f,2,1,0.75f,1),new float[]{0,r.number("size")*0.33f,0},Math3D.quatIdentity(),new float[]{1,1,1})),n("size",0.2f,5,1.2f));
		add("nature/grass","A tuft of grass","nature/leaves",Decor3D::grass,n("height",0.05f,2,0.35f),i("blades",3,64,14));
		add2("nature/flower","A flower","nature/stem",Nature3D::flower,Decor3D::flower,c("color","red","yellow","white"),n("height",0.05f,1.5f,0.4f),i("petals",3,12,5));
		add("nature/rock","A rock; each seed another","stone/rock",Decor3D::rock,n("size",0.1f,20,1),k("bumpy",0,1,0.35f),k("flat",0.2f,1,0.6f));
		add2("nature/stump","A tree stump","nature/bark",Nature3D::stump,r->made(new Kit3D().cone(0,0,0,r.number("radius")*1.15f,r.number("radius"),r.number("height"),20)),n("radius",0.1f,2,0.3f),n("height",0.1f,2,0.4f));
		add2("nature/mushroom","A mushroom","wax",Nature3D::mushroom,Decor3D::mushroom,n("height",0.03f,1,0.12f));
		add2("nature/cloud","A cloud to float in the sky","nature/cloud",Nature3D::cloud,Decor3D::cloud,n("size",1,200,12),i("puffs",2,20,6));
		// ---- the town
		add("town/streetlight","A street light that lights","metal/iron",Decor3D::streetlight,n("height",2,12,5),k("brightness",0,500,60));
		add("town/trafficlight","Traffic lights","paint/black",Decor3D::trafficlight,n("height",2,8,3.2f),c("lit","red","yellow","green"));
		add("town/bench","A bench","wood/light",Decor3D::bench,n("width",0.6f,5,1.6f));
		add2("town/mailbox","A post box","paint/red",Nature3D::mailbox,Decor3D::mailbox,n("height",0.6f,2,1.2f));
		add("town/vending","A vending machine","paint/red",Decor3D::vending,n("height",1,2.5f,1.8f));
		add2("town/trashcan","A rubbish bin","paint/green",Nature3D::trashcan,r->made(new Kit3D().cylinder(0,0,0,0.25f,0.8f,24).slot(1).cylinder(0,0.8f,0,0.27f,0.05f,24),"plastic/black"));
		add2("town/hydrant","A fire hydrant","paint/red",Nature3D::hydrant,Decor3D::hydrant);
		add("town/pole","A utility pole with its crossarm","stone/concrete",Decor3D::pole,n("height",4,20,9));
	}

	// ================================================================== furniture

	private static Presets3D.Made chair(Recipe3D r){
		float sh=r.number("seatheight"),w=r.number("width"),d=r.number("depth"),bh=r.number("back"),t=0.04f,leg=0.035f;
		Kit3D k=new Kit3D();
		for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2){
			float h=sh-t+(z<0&&bh>0?bh:0);
			k.block(x*(w/2-leg/2),0,z*(d/2-leg/2),leg,h,leg);
		}
		k.block(0,sh-t,0,w,t,d);
		if(bh>0){ k.block(0,sh+bh*0.45f,-d/2+leg/2,w,bh*0.5f,0.025f); }
		if(r.flag("cushion")){ k.slot(1).block(0,sh,0.01f,w-0.04f,0.05f,d-0.06f); return made(k,"fabric/red"); }
		return made(k);
	}
	private static Presets3D.Made table(Recipe3D r){
		boolean round=r.is("shape","round"),one=r.is("legs","one");
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"),t=0.04f;
		Kit3D k=new Kit3D();
		if(round)k.mesh(Primitives3D.cylinder(1,t/2,48),new float[]{0,h-t/2,0},Math3D.quatIdentity(),new float[]{w/2,1,d/2});
		else k.block(0,h-t,0,w,t,d);
		k.slot(1);
		if(one){ k.cylinder(0,0,0,0.05f,h-t,16).cone(0,0,0,Math.min(w,d)*0.3f,0.06f,0.05f,24); }
		else for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2){
			float lx=round?x*w*0.3f:x*(w/2-0.05f),lz=round?z*d*0.3f:z*(d/2-0.05f);
			k.block(lx,0,lz,0.05f,h-t,0.05f);
		}
		return made(k,one?"metal/iron":"wood/light");
	}
	private static Presets3D.Made desk(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"),t=0.03f;
		int dr=r.integer("drawers");
		Kit3D k=new Kit3D();
		k.block(0,h-t,0,w,t,d);
		float cw=Math.min(0.45f,w*0.4f);
		k.block(w/2-cw/2,0,0,cw,h-t,d-0.02f);          // the drawers' side
		k.block(-w/2+0.02f,0,0,0.04f,h-t,d-0.02f);     // the other side
		k.slot(1);
		for(int j=0;j<dr;j++){ float y=(h-t)*(j+0.5f)/dr; k.box(w/2-cw/2,y,d/2-0.005f,0.08f,0.02f,0.02f); }
		return made(k,"metal/brass");
	}
	private static Presets3D.Made sofa(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"); int seats=r.integer("seats"); boolean arms=r.flag("arms");
		float arm=arms?0.18f:0,sh=0.42f;
		Kit3D k=new Kit3D();
		k.block(0,0.08f,0,w,sh-0.16f,d);                         // the base
		float sw=(w-2*arm)/seats;
		for(int s=0;s<seats;s++)k.mesh(Shapes3D.roundedBox(sw-0.02f,0.14f,d-0.25f,0.05f,3),new float[]{-w/2+arm+sw*(s+0.5f),sh-0.01f,0.1f},Math3D.quatIdentity(),new float[]{1,1,1});
		k.mesh(Shapes3D.roundedBox(w-2*arm,h-sh+0.05f,0.22f,0.06f,3),new float[]{0,sh+(h-sh)/2,-d/2+0.11f},Math3D.quatIdentity(),new float[]{1,1,1});
		if(arms)for(int x=-1;x<=1;x+=2)k.mesh(Shapes3D.roundedBox(arm,h*0.75f,d,0.05f,3),new float[]{x*(w/2-arm/2),0.08f+h*0.375f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		k.slot(1);
		for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2)k.cone(x*(w/2-0.06f),0,z*(d/2-0.06f),0.025f,0.03f,0.08f,10);
		return made(k,"wood/dark");
	}
	private static Presets3D.Made bed(Recipe3D r){
		float w=r.number("width"),l=r.number("length"),h=r.number("height");
		Kit3D k=new Kit3D();
		k.block(0,0.1f,0,w,h-0.3f,l);
		for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2)k.block(x*(w/2-0.04f),0,z*(l/2-0.04f),0.08f,0.1f,0.08f);
		if(r.flag("headboard"))k.block(0,0,-l/2-0.03f,w+0.06f,h+0.55f,0.06f);
		k.slot(1).mesh(Shapes3D.roundedBox(w-0.04f,0.22f,l-0.04f,0.05f,3),new float[]{0,h-0.09f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		k.slot(2).mesh(Shapes3D.roundedBox(w*0.7f,0.12f,0.38f,0.05f,3),new float[]{0,h+0.07f,-l/2+0.3f},Math3D.quatIdentity(),new float[]{1,1,1});
		k.slot(3).mesh(Shapes3D.roundedBox(w+0.02f,0.06f,l*0.62f,0.03f,3),new float[]{0,h+0.02f,l*0.19f},Math3D.quatIdentity(),new float[]{1,1,1});
		return made(k,"fabric/white","fabric/white","fabric/blue");
	}
	private static Presets3D.Made bookshelf(Recipe3D r){
		float w=r.number("width"),h=r.number("height"),d=r.number("depth"),t=0.02f; int n=r.integer("shelves");
		Kit3D k=new Kit3D();
		k.block(-w/2+t/2,0,0,t,h,d).block(w/2-t/2,0,0,t,h,d).block(0,0,-d/2+0.005f,w,h,0.01f);
		for(int s=0;s<=n;s++)k.block(0,(h-t)*s/n,0,w-2*t,t,d);
		if(r.flag("books")){
			Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
			float gap=(h-t)/n;
			for(int s=0;s<n;s++){
				float x=-w/2+t+0.01f;
				while(true){
					float bw=rng.range(0.02f,0.05f),bh=gap*rng.range(0.6f,0.85f);
					if(x+bw>w/2-t-0.01f)break;
					if(rng.nextFloat()<0.08f){ x+=bw; continue; }
					k.slot(1+rng.nextInt(3)).block(x+bw/2,(h-t)*s/n+t,0.01f,bw,bh,d*0.8f);
					x+=bw+0.002f;
				}
				k.slot(0);
			}
			return made(k,"fabric/red","fabric/blue","paper");
		}
		return made(k);
	}
	private static Presets3D.Made dresser(Recipe3D r){
		float w=r.number("width"),h=r.number("height"),d=r.number("depth"); int n=r.integer("drawers");
		Kit3D k=new Kit3D();
		k.block(0,0.05f,0,w,h-0.05f,d);
		for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2)k.block(x*(w/2-0.03f),0,z*(d/2-0.03f),0.05f,0.05f,0.05f);
		float dh=(h-0.09f)/n;
		for(int j=0;j<n;j++)k.block(0,0.07f+dh*j,d/2,w-0.04f,dh-0.02f,0.015f);
		k.slot(1);
		for(int j=0;j<n;j++)for(int x=-1;x<=1;x+=2)k.ball(x*w*0.25f,0.07f+dh*(j+0.5f),d/2+0.025f,0.015f,1,1,1,10);
		return made(k,"metal/brass");
	}
	private static Presets3D.Made floorlamp(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,0.16f,0.14f,0.03f,24).cylinder(0,0.03f,0,0.012f,h-0.3f,12);
		k.slot(1).cone(0,h-0.32f,0,0.22f,0.13f,0.3f,24);
		Presets3D.Made m=made(k,"fabric/white");
		m.light("light",null,new float[]{0,h-0.2f,0},r.number("brightness"),0xFFE2B8);
		return m;
	}
	private static Presets3D.Made curtain(Recipe3D r){
		float w=r.number("width"),h=r.number("height"); int folds=r.integer("folds");
		MeshBuilder3D b=new MeshBuilder3D();
		int seg=folds*8;
		int[][] q=new int[seg+1][2];
		for(int i=0;i<=seg;i++){
			float x=-w/2+w*i/seg,z=(float)Math.sin(Math.PI*2*folds*i/seg)*0.05f;
			float nx=-(float)Math.cos(Math.PI*2*folds*i/seg)*0.3f,l=(float)Math.sqrt(nx*nx+1);
			q[i][0]=b.vertex(x,h,z,nx/l,0,1/l,(float)i/seg,0);
			q[i][1]=b.vertex(x,0.02f,z,nx/l,0,1/l,(float)i/seg,1);
		}
		for(int i=0;i<seg;i++)b.quad(q[i][0],q[i+1][0],q[i+1][1],q[i][1],0,0,1);
		b.slot=1;
		b.add(Primitives3D.cylinder(0.015f,w/2+0.05f,12),Math3D.trs(new float[]{0,h+0.03f,0},Math3D.quatAxisAngle(0,0,1,90),new float[]{1,1,1}));
		Presets3D.Made m=new Presets3D.Made(b.mesh());
		m.slotLooks.add("metal/iron");
		return m;
	}
	private static Presets3D.Made clock(Recipe3D r){
		float rad=r.number("radius");
		Kit3D k=new Kit3D();
		float[] face=Math3D.quatAxisAngle(1,0,0,90);
		k.mesh(Shapes3D.tube(rad,rad*0.12f,rad*0.2f,40),new float[]{0,rad,0},face,new float[]{1,1,1});
		k.slot(1).mesh(Primitives3D.cylinder(rad*0.9f,rad*0.04f,40),new float[]{0,rad,-rad*0.04f},face,new float[]{1,1,1});
		k.slot(2).box(0,rad*1.25f,rad*0.02f,rad*0.06f,rad*0.5f,rad*0.02f).box(rad*0.3f,rad,rad*0.03f,rad*0.6f,rad*0.04f,rad*0.02f);
		for(int h=0;h<12;h++){ double a=Math.PI*2*h/12; k.box((float)Math.sin(a)*rad*0.75f,rad+(float)Math.cos(a)*rad*0.75f,rad*0.01f,rad*0.05f,rad*0.12f,rad*0.01f,0); }
		return made(k,"paper","plastic/black");
	}
	private static Presets3D.Made tv(Recipe3D r){
		float w=r.number("width"),h=w*0.58f;
		Kit3D k=new Kit3D();
		k.block(0,0,0,w*0.35f,0.02f,0.22f).block(0,0.02f,-0.02f,0.06f,0.12f,0.04f);
		k.block(0,0.12f,0,w,h,0.05f);
		k.slot(1).block(0,0.12f+0.02f,0.026f,w-0.04f,h-0.04f,0.002f);
		return made(k,"glass/tinted");
	}
	private static Presets3D.Made counter(Recipe3D r){
		float w=r.number("width"),h=r.number("height"),d=r.number("depth");
		Kit3D k=new Kit3D();
		k.block(0,0.1f,0,w,h-0.14f,d-0.03f);
		int doors=Math.max(1,Math.round(w/0.5f));
		for(int j=0;j<doors;j++)k.block(-w/2+w*(j+0.5f)/doors,0.13f,d/2-0.015f,w/doors-0.01f,h-0.2f,0.02f);
		k.slot(1).block(0,h-0.04f,0,w+0.02f,0.04f,d);
		k.slot(2).block(0,0,0,w,0.1f,d-0.08f);
		if(r.flag("sink")){ k.slot(3).block(w*0.2f,h-0.005f,0,0.5f,0.01f,d*0.6f).rod(new float[]{w*0.2f,h,-d*0.35f},new float[]{w*0.2f,h+0.3f,-d*0.35f},0.015f,12).rod(new float[]{w*0.2f,h+0.3f,-d*0.35f},new float[]{w*0.2f,h+0.3f,-d*0.15f},0.015f,12); }
		return made(k,"stone/granite","plastic/black","metal/chrome");
	}

	// ================================================================== small things

	private static Presets3D.Made cup(Recipe3D r){
		float rad=r.number("radius"),h=r.number("height");
		Kit3D k=new Kit3D();
		k.mesh(Shapes3D.tube(rad,rad*0.1f,h,32),new float[]{0,h/2,0},Math3D.quatIdentity(),new float[]{1,1,1}).cylinder(0,0,0,rad*0.95f,rad*0.12f,32);
		k.ring(rad*1.05f,h*0.55f,0,h*0.22f,rad*0.18f,Math3D.quatAxisAngle(1,0,0,90));
		return made(k);
	}
	private static Presets3D.Made bottle(Recipe3D r){
		float h=r.number("height"),rad=r.number("radius");
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,rad,h*0.6f,24).cone(0,h*0.6f,0,rad,rad*0.35f,h*0.15f,24).cylinder(0,h*0.75f,0,rad*0.35f,h*0.25f,16);
		k.slot(1).cylinder(0,h*0.2f,0,rad*1.01f,h*0.25f,24);
		return made(k,"paper");
	}
	private static Presets3D.Made book(Recipe3D r){
		float w=r.number("width"),h=r.number("height"),t=r.number("thickness");
		Kit3D k=new Kit3D();
		k.block(0,0,0,w,0.004f,h).block(0,t-0.004f,0,w,0.004f,h).block(-w/2+0.002f,0,0,0.004f,t,h);
		k.slot(1).block(0.003f,0.004f,0,w-0.012f,t-0.008f,h-0.01f);
		return made(k,"paper");
	}
	private static Presets3D.Made crate(Recipe3D r){
		float s=r.number("size"),e=s*0.08f;
		Kit3D k=new Kit3D();
		k.block(0,0,0,s-0.01f,s-0.01f,s-0.01f);
		k.slot(1);
		for(int x=-1;x<=1;x+=2)for(int z=-1;z<=1;z+=2)k.block(x*(s/2-e/2),0,z*(s/2-e/2),e+0.004f,s,e+0.004f);
		for(int y=0;y<=1;y++)for(int x=-1;x<=1;x+=2){ k.block(x*(s/2-e/2),y*(s-e),0,e+0.004f,e,s); k.block(0,y*(s-e),x*(s/2-e/2),s,e,e+0.004f); }
		return made(k,"wood/dark");
	}
	private static Presets3D.Made barrel(Recipe3D r){
		float h=r.number("height"),rad=r.number("radius");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,rad*0.85f,rad,h/2,24).cone(0,h/2,0,rad,rad*0.85f,h/2,24);
		k.slot(1);
		for(float y:new float[]{0.08f,0.3f,0.7f,0.92f}){ float rr=y<0.5f?rad*(0.85f+0.3f*y):rad*(0.85f+0.3f*(1-y)); k.mesh(Shapes3D.tube(rr+0.006f,0.008f,0.03f,24),new float[]{0,h*y,0},Math3D.quatIdentity(),new float[]{1,1,1}); }
		return made(k,"metal/iron");
	}
	private static Presets3D.Made key(Recipe3D r){
		float l=r.number("length");
		Kit3D k=new Kit3D();
		k.ring(0,l*0.85f,0,l*0.13f,l*0.06f,Math3D.quatAxisAngle(1,0,0,90));
		k.box(0,l*0.38f,0,l*0.06f,l*0.6f,l*0.04f);
		k.box(l*0.06f,l*0.15f,0,l*0.1f,l*0.06f,l*0.04f).box(l*0.05f,l*0.28f,0,l*0.08f,l*0.05f,l*0.04f);
		return made(k);
	}
	private static Presets3D.Made chest(Recipe3D r){
		float w=r.number("width"),d=r.number("depth"),h=r.number("height"),body=h*0.62f;
		Kit3D k=new Kit3D();
		k.block(0,0,0,w,body,d);
		k.slot(1).block(-w/2+0.03f,0,0,0.03f,body+0.002f,d+0.01f).block(w/2-0.03f,0,0,0.03f,body+0.002f,d+0.01f).box(0,body*0.85f,d/2+0.01f,0.08f,0.1f,0.02f);
		Presets3D.Made m=made(k,"metal/iron");
		// the lid: turns about its back edge
		Kit3D lid=new Kit3D();
		float lh=h-body;
		lid.mesh(Primitives3D.cylinder(1,0.5f,24),new float[]{0,0,d/2},Math3D.quatAxisAngle(0,0,1,90),new float[]{lh,w,d/2});
		lid.slot(1).block(-w/2+0.03f,0,d/2,0.032f,lh+0.004f,d+0.012f).block(w/2-0.03f,0,d/2,0.032f,lh+0.004f,d+0.012f);
		Render3DScene.Mesh lm=lid.mesh();
		// (a half cylinder: the part below the hinge line is hidden in the body)
		Presets3D.Part p=new Presets3D.Part("lid","Lid",0,null,new float[]{0,body,-d/2},new float[]{0,0,0},lm,"wood/planks",true);
		p.hingeAxis=new float[]{1,0,0}; p.hingeAngle=-100;
		p.slotLooks.add("metal/iron");
		m.parts.add(p);
		return m;
	}
	private static Presets3D.Made sword(Recipe3D r){
		float l=r.number("length");
		Kit3D k=new Kit3D();
		k.box(0,l*0.2f+l*0.4f,0,l*0.05f,l*0.8f,l*0.008f).cone(0,l,0,l*0.025f,0,l*0.05f,4);
		k.slot(1).box(0,l*0.2f,0,l*0.22f,l*0.025f,l*0.04f).ball(0,0,0,l*0.03f,1,1,1,12);
		k.slot(2).cylinder(0,0.01f,0,l*0.018f,l*0.18f,12);
		return made(k,"metal/brass","fabric/leather");
	}
	private static Presets3D.Made shield(Recipe3D r){
		float s=r.number("size");
		Kit3D k=new Kit3D();
		float[] face=Math3D.quatAxisAngle(1,0,0,90);
		if(r.is("shape","round")){
			k.mesh(Primitives3D.cylinder(s/2,0.015f,40),new float[]{0,s/2,0},face,new float[]{1,1,1});
			k.slot(1).mesh(Shapes3D.tube(s/2+0.01f,0.025f,0.04f,40),new float[]{0,s/2,0},face,new float[]{1,1,1}).ball(0,s/2,0.03f,s*0.08f,1,1,0.5f,16);
		}else{
			float[][] pt=new float[24][];
			for(int i=0;i<24;i++){
				double a=Math.PI*2*i/24;
				float x=(float)Math.sin(a)*s/2,y=(float)Math.cos(a)*s/2;
				if(y<0)x*=(1+y/(s/2))*0.9f+0.1f; else y=Math.min(y,s*0.35f);
				pt[i]=new float[]{x,y};
			}
			k.mesh(Shapes3D.extrude(pt,0.03f),new float[]{0,s/2,0},Math3D.quatIdentity(),new float[]{1,1,1});
			k.slot(1).ball(0,s/2,0.02f,s*0.07f,1,1,0.5f,16);
		}
		return made(k,"metal/iron");
	}
	private static Presets3D.Made staff(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,0.018f,0.024f,h,12);
		k.slot(1).mesh(Shapes3D.gem(0.05f,0.08f,8),new float[]{0,h+0.05f,0},Math3D.quatAxisAngle(1,0,0,180),new float[]{1,1,1});
		return made(k,"glow/blue");
	}
	private static Presets3D.Made flag(Recipe3D r){
		float h=r.number("height"),w=r.number("width"),fh=w*0.66f;
		MeshBuilder3D b=new MeshBuilder3D();
		int seg=16;
		int[][] q=new int[seg+1][2];
		for(int i=0;i<=seg;i++){
			float x=w*i/seg,z=(float)Math.sin(Math.PI*1.5*i/seg)*w*0.08f*i/seg;
			q[i][0]=b.vertex(x+0.03f,h-0.05f,z,0,0,1,(float)i/seg,0);
			q[i][1]=b.vertex(x+0.03f,h-0.05f-fh,z,0,0,1,(float)i/seg,1);
		}
		for(int i=0;i<seg;i++)b.quad(q[i][0],q[i+1][0],q[i+1][1],q[i][1],0,0,1);
		b.slot=1;
		b.add(Primitives3D.cylinder(0.025f,h/2,12),Math3D.trs(new float[]{0,h/2,0},Math3D.quatIdentity(),new float[]{1,1,1}));
		b.add(Primitives3D.sphere(0.04f,12,6),Math3D.trs(new float[]{0,h,0},Math3D.quatIdentity(),new float[]{1,1,1}));
		Presets3D.Made m=new Presets3D.Made(b.meshSmoothed());
		m.slotLooks.add("metal/silver");
		return m;
	}
	private static Presets3D.Made sign(Recipe3D r){
		float h=r.number("height"),w=r.number("width");
		Kit3D k=new Kit3D();
		k.block(0,0,0,0.07f,h,0.07f).block(0,h-w*0.55f-0.05f,0.05f,w,w*0.5f,0.03f);
		return made(k);
	}
	private static Presets3D.Made flowerpot(Recipe3D r){
		float s=r.number("size");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,s*0.35f,s*0.5f,s*0.8f,24);
		k.slot(1).cylinder(0,s*0.7f,0,s*0.45f,s*0.06f,24);
		k.slot(2).mesh(Kit3D.lump(r.seed,s*0.5f,0.35f,2,1,0.9f,1),new float[]{0,s*1.25f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		return made(k,"ground/dirt","nature/leaves");
	}
	private static Presets3D.Made candle(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,0.012f+h*0.05f,h,16);
		k.slot(1).ball(0,h+0.02f,0,0.008f,1,2.2f,1,10);
		Presets3D.Made m=made(k,"glow/warm");
		m.light("light",null,new float[]{0,h+0.05f,0},r.number("brightness"),0xFFC070);
		return m;
	}

	// ================================================================== nature

	private static Presets3D.Made tree(Recipe3D r){
		String kind=r.text("kind");
		float h=r.number("height"),crown=r.number("crown");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		float trunkR=h*0.035f;
		switch(kind){
			case "conifer":{
				k.cone(0,0,0,trunkR,trunkR*0.3f,h*0.95f,10);
				k.slot(1);
				int layers=4+rng.nextInt(3);
				for(int i=0;i<layers;i++){
					float y=h*(0.2f+0.7f*i/layers),rad=h*0.28f*crown*(1-0.75f*i/layers)*rng.range(0.85f,1.1f);
					k.cone(rng.range(-0.05f,0.05f)*h*0.1f,y,0,rad,0,h*0.35f,12);
				}
				return made(k,"nature/pine");
			}
			case "palm":{
				float[] at={0,0,0};
				float lean=rng.range(0.05f,0.18f),dir=rng.range(0,(float)(Math.PI*2));
				int seg=8;
				for(int i=0;i<seg;i++){
					float t=(float)(i+1)/seg;
					float[] next={(float)Math.sin(dir)*lean*h*t*t,h*t,(float)Math.cos(dir)*lean*h*t*t};
					k.rod(at,next,trunkR*(1.1f-0.4f*t+0.4f/seg),trunkR*(1.1f-0.4f*t),8);
					at=next;
				}
				k.slot(1);
				int fronds=7+rng.nextInt(3);
				for(int f=0;f<fronds;f++){
					double a=Math.PI*2*f/fronds+rng.range(-0.2f,0.2f);
					frond(k.b,at,(float)Math.sin(a),(float)Math.cos(a),h*0.38f*crown,h*0.09f*crown,rng);
				}
				return made(k,"nature/palm");
			}
			case "bare":{
				branch(k,new float[]{0,0,0},new float[]{0,1,0},h*0.45f,trunkR,4,rng);
				return made(k);
			}
			default:{ // broadleaf
				float top=h*0.55f;
				k.rod(new float[]{0,0,0},new float[]{rng.range(-0.1f,0.1f),top,rng.range(-0.1f,0.1f)},trunkR*1.2f,trunkR*0.7f,10);
				int limbs=3+rng.nextInt(3);
				for(int i=0;i<limbs;i++){
					double a=Math.PI*2*i/limbs+rng.range(0,1);
					float len=h*0.25f;
					k.rod(new float[]{0,top*0.8f,0},new float[]{(float)Math.sin(a)*len*0.7f,top+len*0.5f,(float)Math.cos(a)*len*0.7f},trunkR*0.5f,trunkR*0.2f,8);
				}
				k.slot(1);
				int blobs=4+rng.nextInt(4);
				float cr=h*0.27f*crown;
				k.mesh(Kit3D.lump(r.seed,cr,0.3f,2,1,0.85f,1),new float[]{0,top+cr*0.7f,0},Math3D.quatIdentity(),new float[]{1,1,1});
				for(int i=0;i<blobs;i++){
					double a=rng.range(0,(float)(Math.PI*2));
					float d=cr*rng.range(0.4f,0.75f),rr=cr*rng.range(0.45f,0.7f);
					k.mesh(Kit3D.lump(r.seed+i+1,rr,0.3f,2,1,0.85f,1),new float[]{(float)Math.sin(a)*d,top+cr*rng.range(0.3f,1.1f),(float)Math.cos(a)*d},Math3D.quatIdentity(),new float[]{1,1,1});
				}
				return made(k,"nature/leaves");
			}
		}
	}
	/** a bare tree's branches: each splits in two or three, thinner, `depth` times */
	private static void branch(Kit3D k,float[] from,float[] way,float len,float r,int depth,Recipe3D.Rng rng){
		float[] to={from[0]+way[0]*len,from[1]+way[1]*len,from[2]+way[2]*len};
		k.rod(from,to,r,r*0.65f,depth>2?8:5);
		if(depth==0)return;
		int n=2+rng.nextInt(2);
		for(int i=0;i<n;i++){
			float[] w={way[0]+rng.range(-0.8f,0.8f),way[1]+rng.range(0.1f,0.6f),way[2]+rng.range(-0.8f,0.8f)};
			float l=(float)Math.sqrt(w[0]*w[0]+w[1]*w[1]+w[2]*w[2]);
			w[0]/=l; w[1]/=l; w[2]/=l;
			branch(k,to,w,len*rng.range(0.55f,0.75f),r*0.62f,depth-1,rng);
		}
	}
	/** a palm leaf: a strip arching out and down, a little wider in the middle */
	private static void frond(MeshBuilder3D b,float[] at,float dx,float dz,float len,float width,Recipe3D.Rng rng){
		int seg=8;
		int prevL=-1,prevR=-1;
		float droop=rng.range(0.6f,1.1f);
		for(int i=0;i<=seg;i++){
			float t=(float)i/seg;
			float x=at[0]+dx*len*t,z=at[2]+dz*len*t,y=at[1]+len*(0.35f*t-droop*t*t*0.7f);
			float hw=width*(float)Math.sin(Math.PI*Math.min(1,t*1.1f))*0.5f+0.01f;
			float sx=-dz*hw,sz=dx*hw;
			int L=b.vertex(x+sx,y,z+sz,0,1,0,0,t),R=b.vertex(x-sx,y,z-sz,0,1,0,1,t);
			if(prevL>=0)b.quad(prevL,prevR,R,L,0,1,0);
			prevL=L; prevR=R;
		}
	}
	private static Presets3D.Made grass(Recipe3D r){
		float h=r.number("height"); int n=r.integer("blades");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		MeshBuilder3D b=new MeshBuilder3D();
		for(int i=0;i<n;i++){
			double a=rng.range(0,(float)(Math.PI*2));
			float d=rng.range(0,h*0.25f),x=(float)Math.sin(a)*d,z=(float)Math.cos(a)*d;
			float bh=h*rng.range(0.6f,1.1f),bend=rng.range(0.1f,0.35f)*bh,w=h*0.04f;
			float ox=(float)Math.sin(a)*bend,oz=(float)Math.cos(a)*bend,sx=(float)Math.cos(a)*w,sz=-(float)Math.sin(a)*w;
			int p0=b.vertex(x-sx,0,z-sz,0,1,0,0,1),p1=b.vertex(x+sx,0,z+sz,0,1,0,1,1);
			int p2=b.vertex(x+ox*0.4f+sx*0.6f,bh*0.55f,z+oz*0.4f+sz*0.6f,0,1,0,1,0.5f),p3=b.vertex(x+ox*0.4f-sx*0.6f,bh*0.55f,z+oz*0.4f-sz*0.6f,0,1,0,0,0.5f);
			int p4=b.vertex(x+ox,bh,z+oz,0,1,0,0.5f,0);
			b.quad(p0,p1,p2,p3,(float)Math.sin(a),0.3f,(float)Math.cos(a));
			b.triangleFacing(p3,p2,p4,(float)Math.sin(a),0.3f,(float)Math.cos(a));
		}
		return new Presets3D.Made(b.mesh());
	}
	private static Presets3D.Made flower(Recipe3D r){
		float h=r.number("height"); int petals=r.integer("petals");
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,h*0.015f,h,8);
		k.mesh(Primitives3D.sphere(1,8,4),new float[]{h*0.08f,h*0.35f,0},Math3D.quatAxisAngle(0,0,1,-50),new float[]{h*0.03f,h*0.1f,h*0.012f});
		k.slot(1);
		for(int p=0;p<petals;p++){
			double a=Math.PI*2*p/petals;
			k.mesh(Primitives3D.sphere(1,10,5),new float[]{(float)Math.sin(a)*h*0.09f,h,(float)Math.cos(a)*h*0.09f},Kit3D.fromY((float)Math.sin(a)*0.9f,0.45f,(float)Math.cos(a)*0.9f),new float[]{h*0.06f,h*0.1f,h*0.015f});
		}
		k.slot(2).ball(0,h+h*0.01f,0,h*0.04f,1,0.6f,1,10);
		return made(k,"nature/petals-"+r.text("color"),"plastic/yellow");
	}
	private static Presets3D.Made rock(Recipe3D r){
		float s=r.number("size"),flat=r.number("flat");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Render3DScene.Mesh m=Kit3D.lump(r.seed,s/2,r.number("bumpy"),3,rng.range(0.8f,1.2f),flat,rng.range(0.8f,1.2f));
		// set on the ground: the lowest point at y = 0, a little sunk so it does not float
		float low=m.bounds()[1];
		Kit3D k=new Kit3D().mesh(m,new float[]{0,-low-s*0.05f,0},Math3D.quatAxisAngle(0,1,0,rng.range(0,360)),new float[]{1,1,1});
		return made(k);
	}
	private static Presets3D.Made mushroom(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,h*0.14f,h*0.1f,h*0.8f,12);
		k.slot(1).mesh(Shapes3D.hemisphere(h*0.4f,20),new float[]{0,h*0.8f+h*0.1f,0},Math3D.quatIdentity(),new float[]{1,0.9f,1});
		return made(k,"nature/mushroom");
	}
	private static Presets3D.Made cloud(Recipe3D r){
		float s=r.number("size"); int n=r.integer("puffs");
		Recipe3D.Rng rng=new Recipe3D.Rng(r.seed);
		Kit3D k=new Kit3D();
		for(int i=0;i<n;i++){
			float x=rng.range(-0.5f,0.5f)*s,z=rng.range(-0.2f,0.2f)*s,rr=s*rng.range(0.15f,0.3f);
			k.mesh(Kit3D.lump(r.seed+i,rr,0.15f,2,1,0.7f,1),new float[]{x,rr*0.5f,z},Math3D.quatIdentity(),new float[]{1,1,1});
		}
		return made(k);
	}

	// ================================================================== the town

	private static Presets3D.Made streetlight(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,0.09f,0.06f,h,12).rod(new float[]{0,h,0},new float[]{0,h+0.15f,0.6f},0.04f,10);
		k.box(0,h+0.12f,0.75f,0.2f,0.08f,0.4f);
		k.slot(1).box(0,h+0.075f,0.75f,0.16f,0.01f,0.32f);
		Presets3D.Made m=made(k,"glow/warm");
		m.light("light",null,new float[]{0,h,0.75f},r.number("brightness"),0xFFD8A0);
		return m;
	}
	private static Presets3D.Made trafficlight(Recipe3D r){
		float h=r.number("height");
		String lit=r.text("lit");
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,0.07f,h,12).block(0,h,0.1f,0.32f,0.95f,0.25f);
		String[] colours={"red","yellow","green"};
		for(int i=0;i<3;i++){
			k.slot(colours[i].equals(lit)?1:2).mesh(Primitives3D.cylinder(0.1f,0.01f,20),new float[]{0,h+0.78f-0.3f*i,0.23f},Math3D.quatAxisAngle(1,0,0,90),new float[]{1,1,1});
		}
		String on=lit.equals("red")?"light/tail":lit.equals("yellow")?"glow/warm":"glow/green";
		return made(k,on,"plastic/black");
	}
	private static Presets3D.Made bench(Recipe3D r){
		float w=r.number("width");
		Kit3D k=new Kit3D();
		for(int i=0;i<3;i++)k.block(0,0.42f,-0.15f+i*0.13f,w,0.03f,0.1f);
		for(int i=0;i<2;i++)k.box(0,0.6f+i*0.15f,-0.25f,w,0.1f,0.03f);
		k.slot(1);
		for(int x=-1;x<=1;x+=2){ k.block(x*(w/2-0.1f),0,-0.02f,0.05f,0.42f,0.45f); k.block(x*(w/2-0.1f),0.42f,-0.27f,0.05f,0.45f,0.04f); }
		return made(k,"metal/iron");
	}
	private static Presets3D.Made mailbox(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,0.2f,h*0.85f,24).mesh(Shapes3D.hemisphere(0.2f,24),new float[]{0,h*0.85f+0.05f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		k.slot(1).box(0,h*0.7f,0.19f,0.2f,0.025f,0.03f);
		return made(k,"plastic/black");
	}
	private static Presets3D.Made vending(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.block(0,0,0,0.9f,h,0.75f);
		k.slot(1).block(-0.1f,h*0.35f,0.376f,0.55f,h*0.55f,0.005f);
		k.slot(2).block(0.3f,h*0.45f,0.38f,0.12f,0.2f,0.01f).block(-0.1f,0.12f,0.38f,0.5f,0.15f,0.01f);
		return made(k,"glow/white","plastic/black");
	}
	private static Presets3D.Made hydrant(Recipe3D r){
		Kit3D k=new Kit3D();
		k.cylinder(0,0,0,0.13f,0.08f,20).cylinder(0,0.08f,0,0.1f,0.5f,20).mesh(Shapes3D.hemisphere(0.11f,20),new float[]{0,0.6f,0},Math3D.quatIdentity(),new float[]{1,1,1});
		for(int x=-1;x<=1;x+=2)k.rod(new float[]{0,0.4f,0},new float[]{x*0.17f,0.4f,0},0.04f,12);
		k.rod(new float[]{0,0.4f,0},new float[]{0,0.4f,0.17f},0.05f,12);
		return made(k);
	}
	private static Presets3D.Made pole(Recipe3D r){
		float h=r.number("height");
		Kit3D k=new Kit3D();
		k.cone(0,0,0,0.17f,0.11f,h,14);
		k.slot(1).box(0,h-0.5f,0,1.8f,0.1f,0.1f);
		for(int x=-1;x<=1;x++)k.slot(2).cylinder(x*0.7f,h-0.45f,0,0.04f,0.12f,10);
		return made(k,"metal/iron","ceramic");
	}
}
