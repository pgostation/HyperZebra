import java.io.*;
import java.util.*;

/** Native numeric statements mixed with the real interpreter, including observable state and errors. */
public class TalkWasmStatementsTest {
    static int checks;
    static OCard card;
    static OBackground bg;
    static OField field;
    static void check(boolean ok, String text) { checks++; if(!ok) throw new AssertionError(text); }
    static final String HELPERS = "\nfunction bump\nglobal gCalls\nadd 1 to gCalls\nreturn gCalls\nend bump";
    static String run(TalkWasm.Backend backend, String x, String y, boolean function) throws Exception {
        TalkWasm.backend=backend; TTalk.stop=false; TTalk.exitingToHyperCard=false; TTalk.lastResult=null;
        TTalk.numFormat=TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE; TTalk.numberFormatPattern=TTalk.DEFAULT_NUMBER_FORMAT;
        TTalk.itemDelimiter=",";
        for(String name:new String[]{"gcalls","gtotal","gtrace"}) TTalk.setGlobal(name,"0");
        if(TTalk.globalData.rawNumbers!=null) TTalk.globalData.rawNumbers.clear();
        field.setText("");
        Result r=TTalk.talk.ReceiveMessage("drive",new String[]{x,y},card,card,null,new Result(),function,false,false,0);
        StringBuilder out=new StringBuilder(r.ret+":"+r.numeric+":"+r.theResult);
        for(String name:new String[]{"gcalls","gtotal","gtrace"}) {
            out.append('|').append(name).append('=').append(TTalk.getVariable(TTalk.globalData,name));
            out.append('/').append(TTalk.globalData.rawNumbers!=null && TTalk.globalData.rawNumbers.contains(name));
        }
        return out.append("|field=").append(field.getText()).append("|delimiter=").append(TTalk.itemDelimiter).toString();
    }
    static void same(TalkWasm.Backend backend,String body,String x,String y,boolean nativeExpected,boolean function) throws Exception {
        String script=(function?"function":"on")+" drive x,y\n"+body+"\nend drive"+HELPERS;
        card.setScript(script);
        String expected=run(null,x,y,function);
        int before=TalkWasmStatements.executed;
        String actual=run(backend,x,y,function);
        check(expected.equals(actual),"mixed execution differs\n"+body+"\nargs="+x+","+y+"\ninterpreter="+expected+"\nnative="+actual);
        if(nativeExpected) check(TalkWasmStatements.executed>before,"did not execute a native statement: "+body);
    }
    static String expression(Random random,int depth) {
        if(depth==0) return new String[]{"x","y","0.1","0.125","2.5","3","7","pi"}[random.nextInt(8)];
        String a=expression(random,depth-1),b=expression(random,depth-1);
        switch(random.nextInt(9)) {
            case 0: return "("+a+")+("+b+")";
            case 1: return "("+a+")-("+b+")";
            case 2: return "("+a+")*("+b+")";
            case 3: return "("+a+")/("+b+")";
            case 4: return "sqrt(abs("+a+"))";
            case 5: return "round("+a+")+trunc("+b+")";
            case 6: return "min("+a+","+b+")";
            case 7: return "("+a+")^2";
            default: return "abs("+a+")";
        }
    }
    public static void main(String[] args) throws Exception {
        if(args.length==0) System.setProperty("hz.talk.wasm.statementthreshold","1");
        Platform.set(new PortablePlatform()); Host.set(new HeadlessHost()); UiHost.set(new UiHost()); MenuNodes.set(new PlainMenus());
        HZ.setIntl(new International("en"));
        OStack stack=new OStack(null); HZ.setStack(stack);stack.rsrc=new Rsrc(stack);stack.setScript("");
        card=new OCard(stack);stack.curCard=card;bg=new OBackground(stack);bg.setScript("");card.bg=bg;card.parent=bg;bg.parent=stack;
        field=new OField(card,1);card.fldList.add(field);card.partsList.add(field);
        TalkPump.start();TTalk.lockErrorDialogs=true;TTalk.errorDialogForTest=()->0;
        TalkWasmTest.NodeBackend node;
        try { node=new TalkWasmTest.NodeBackend(); } catch(IOException e) { TestSkip.whole("Node is required"); return; }
        PrintStream stdout=System.out,stderr=System.err;
        try(TalkWasmTest.NodeBackend backend=node; PrintStream quiet=new PrintStream(OutputStream.nullOutputStream())) {
            System.setOut(quiet);System.setErr(quiet);
            if(args.length>0 && args[0].equals("--warmup")) {
                check(TalkWasmStatements.THRESHOLD==8,"expected the production warmup threshold");
                card.setScript("on drive x,y\nput x/3 into z\nreturn z\nend drive");
                for(int i=0;i<7;i++) run(backend,"2","3",false);
                check(TalkWasmStatements.compiled==0,"a cold statement was compiled");
                for(int i=0;i<10;i++) run(backend,"2","3",false);
                check(TalkWasmStatements.compiled==1 && TalkWasmStatements.executed==10,"warm statement did not reuse one module");
                card.setScript("on drive x,y\nput x/7 into z\nreturn z\nend drive");
                check(run(backend,"7","3",false).startsWith("0:false:1|"),"edited statement retained old code");
                check(TalkWasmStatements.compiled==1,"editing did not reset the warmup count");
                System.setOut(stdout);System.setErr(stderr);
                System.out.println("TalkWasmStatementsTest: warmup and invalidation "+checks+" checks passed");
                return;
            }
            for(String expr:new String[]{"x+y/3", "(x+y)*3", "x div y", "x^2", "2^3^2", "-2^2", "(x^2+y^2)^0.5", "sqrt(x*x+y*y)",
                    "abs(x)", "trunc(x)", "round(x)", "min(x,y)", "max(x,y)", "sum(x,y,0.1)", "average(x,y)",
                    "sqrt(1/3)", "round(2.5)", "round(3.5)", "round(-2.5)", "round(99999999999)", "trunc(-99999999999)",
                    "2147483647+1-1", "(2147483647+1)-2147483647", "1/3*3", "0.1+0.2", "10^20+10^20", "x+empty", "x+pi"}) {
                same(backend,"return "+expr,"1.25","2.5",true,false);
                same(backend,"global gTotal\nput "+expr+" into gTotal\nreturn gTotal","1.25","2.5",true,true);
            }
            // round(n, places) is LiveCode's form: left to the interpreter, the same value either way
            for(String expr:new String[]{"round(x/3, 2)", "round(x+y, -1)", "round(x, 0)"}) same(backend,"return "+expr,"1.25","2.5",false,true);
            for(String value:new String[]{"0","-0","007","+3","3.0"," 5 ",""," ","1e3","-2147483648","2147483648","1.23456789","-1.23456789"})
                for(String expr:new String[]{"x+1", "abs(x)", "round(x)", "x/3", "-x", "x mod 3", "x mod -2", "x*0", "-x*0", "0/x", "x*0+0", "(x*0)*(x*0)", "x*0 & \"|\"", "abs(x*0)", "round(x*0)", "min(x*0,0)", "max(0,x*0)"}) same(backend,"return "+expr,value,"2",false,true);
            for(String x:new String[]{"7","-7","-6","6","0","2147483647","-2147483648","13"})
                for(String y:new String[]{"2","-2","3","-3","0","1","-1"})
                    for(String expr:new String[]{"x mod y", "(x*3) mod y + 1", "x mod y * 2", "-x mod y", "x mod (y+0.5)"}) {
                        same(backend,"global gTotal\nput "+expr+" into gTotal\nreturn gTotal",x,y,false,true);
                        same(backend,"return "+expr,x,y,false,false);
                    }
            Random random=new Random(13);
            for(int i=0;i<400;i++) {
                String x=Double.toString((random.nextInt(20000)-10000)/16.0),y=Double.toString((1+random.nextInt(100))/8.0);
                String expression=new String[]{"(x+y)*3-x/7", "sqrt(x*x+y*y)", "round(x/y)+trunc(x)", "min(x,y)+max(x,y)", "x div y", "abs(x)*y+0.125"}[i%6];
                same(backend,"global gTotal\nput "+expression+" into gTotal\nreturn gTotal",x,y,true,true);
            }
            for(int i=0;i<200;i++) same(backend,"global gTotal\nput "+expression(random,2)+" into gTotal\nreturn gTotal","-3.125","2.75",false,true);
            same(backend,"global gCalls,gTotal\nput bump()+0.5 into z\nput z*2 into gTotal\nput gTotal into card field 1\nreturn card field 1 & gCalls","2","3",true,false);
            same(backend,"global gCalls,gTotal\nput bump() into z\nput 1/0 into gTotal\nput z+0.5 into gTotal\nreturn gCalls & gTotal","2","3",true,false);
            same(backend,"global gCalls,gTotal\nput 0 into z\nrepeat while z < 5\nadd 0.5 to z\nif z < 2 then next repeat\nadd 1 to gCalls\nend repeat\nput z/3 into gTotal\nreturn gTotal & gCalls","2","3",true,false);
            same(backend,"global gCalls\nput 0 into z\nrepeat forever\nadd 0.5 to z\nif z > 3 then exit repeat\nadd 1 to gCalls\nend repeat\nreturn z & gCalls","2","3",true,false);
            same(backend,"global gTotal\nput x/3 into z\ndo \"put z*2 into gTotal\"\nput gTotal+0.25 into gTotal\nreturn gTotal","2","3",true,false);
            same(backend,"global gTotal\nput x/3 into z\nset the itemDelimiter to \";\"\nput z*2 into gTotal\nreturn gTotal","2","3",true,false);
            same(backend,"global gTotal\nput 1 into gTotal\nput x/3 into gTotal\nput gTotal*2 into gTotal\nget gTotal+0.25\nreturn it","2","3",true,false);
            // Read live values again after an interpreted statement changes their type.
            same(backend,"global gCalls\nput 2 into z\nrepeat 3\nadd 0.5 to z\nput z after gCalls\nput \"text\" into z\nend repeat\nreturn z","2","3",true,false);
            // a variable named like a constant: add one to z reads the constant until there is one (the interpreter reads it anew each time)
            for(String change:new String[]{"add one to z","subtract one from z","multiply z by one","divide z by one"})
                same(backend,"global gTotal\nput 0.5 into z\nrepeat with i = 1 to 6\n"+change+"\nif i = 4 then put 10 into one\nend repeat\nput z into gTotal\nreturn gTotal","2","3",true,false);
            same(backend,"put x into one\nput one+0.5 into z\nadd one to z\nreturn z & one+two","2","3",true,false);
            card.setScript("on drive x,y\nput x/3 into z\nreturn z\nend drive");
            run(backend,"2","3",false);
            int cached=TalkWasmStatements.compiled;
            run(backend,"5","3",false);
            check(cached==TalkWasmStatements.compiled,"statement module was recompiled on a cache hit");
            card.setScript("on drive x,y\nput x/7 into z\nreturn z\nend drive");
            check(run(backend,"7","3",false).startsWith("0:false:1|"),"script replacement reused a stale statement");
            System.setProperty("hz.talk.wasm","false");
            int disabled=TalkWasmStatements.executed;
            same(backend,"return x/3","2","3",false,false);
            check(disabled==TalkWasmStatements.executed,"disabled statement compiler ran");
            System.clearProperty("hz.talk.wasm");
            TalkWasm.Backend unavailable=module -> { throw new IllegalStateException("compile unavailable"); };
            same(unavailable,"global gTotal\nput x/3 into gTotal\nreturn gTotal","2","3",false,false);
            // A guard failure/error must not replay an earlier write or execute later statements.
            same(backend,"global gCalls\nadd 1 to gCalls\nput x div 0 into z\nadd 100 to gCalls\nreturn z","2","3",true,false);
            bg.setScript("function sqrt a\nreturn a+7\nend sqrt");
            same(backend,"global gTotal\nput sqrt(x)+0.5 into gTotal\nadd 0.25 to gTotal\nreturn gTotal","2","3",true,false);
            bg.setScript("");
            System.setOut(stdout);System.setErr(stderr);
            System.out.println("TalkWasmStatementsTest: "+checks+" checks; "+TalkWasmStatements.compiled+" statement modules, "+TalkWasmStatements.executed+" native statements, "+TalkWasmStatements.fallbacks+" guard fallbacks");
        } finally { System.setOut(stdout);System.setErr(stderr);TalkWasm.backend=null; }
    }
}
