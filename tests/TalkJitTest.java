import java.io.ByteArrayOutputStream;
import java.io.PrintStream;
import java.lang.reflect.Method;
import java.util.ArrayList;
import java.util.List;
import java.util.Random;
import java.util.TreeSet;

/**
 * Compiled HyperTalk (TalkJit) against the interpreter: random handlers run both ways on the same state, and the handler's value,
 * the error it stopped at and every global must come out the same. The expressions are meant to be nasty - text in
 * arithmetic, computed reals in variables, operators next to each other, chunks of chunks - since what the compiler takes
 * has to be exactly what the interpreter does, and what it does not take has to reach the interpreter unchanged.
 * Run on its own with -Dtalkjit.seed=N -Dtalkjit.cases=N; a difference prints the script.
 */
public class TalkJitTest {
    private static final String[] VALUES = {"0", "1", "2", "3", "7", "10", "-1", "-0", "-7", "007", "1.5", "-2.5", "0.1", "0.2", "0.3", "1e3", "+3",
        "", " ", " 5 ", "5 ", "abc", "ABC", "true", "false", "TRUE", "1,2,3", "a,b,,d", "a b  c", "2147483647", "2147483648", "-2147483649",
        "999999999", "1000000000", "9999999999", "123456789012345678", "1000000000000000", "0.333333", "1.0", "13.0", ".5", "5.", "∞", "NaN", "Infinity",
        "-Infinity", "to", "of", "in", "x y", "true false"};
    private static final String[] CONSTANTS = {"empty", "return", "space", "tab", "comma", "quote", "colon", "pi", "zero", "one", "ten", "true", "false", "up", "down", "lineFeed", "formFeed"};
    private static final String[] BINARY = {"+", "-", "*", "/", "div", "mod", "^", "&", "&&", "=", "is", "<>", "≠", "is not", "<", ">", "<=", ">=", "≤", "≥",
        "contains", "is in", "is not in", "and", "or"};
    private static final String[] VARIABLES = {"n1", "n2", "t1", "t2", "r", "q", "unset1", "it", "gv", "a", "an"};
    private static final String[] DESTINATIONS = {"n1", "n2", "t1", "t2", "r", "q", "newvar", "it", "gv", "made1", "a", "an"};
    /** The random handlers' variables and the constants' names they get in the last pass */
    private static final String[][] CONSTANT_NAMES = {{"n1", "one"}, {"t1", "up"}, {"q", "ten"}, {"r", "zero"}, {"newvar", "down"}, {"t2", "colon"}};
    private static final String[] CHUNKS = {"char", "character", "word", "item", "line"};
    private static final String[] FUNCTIONS = {"abs", "length", "trunc", "round", "sqrt", "max", "min", "offset", "charToNum", "numToChar", "lowerCase", "upperCase", "userFn",
        "pureSq", "pureMax", "pureCat", "pureId", "pureLen", "pureSome",
        "JSONValue", "replaceText", "base64Encode", "base64Decode", "compress", "decompress", "textEncode", "textDecode", "md5Digest", "messageDigest", "byteToNum", "numToByte",
        "ArrayToJSON", "JSONToArray"};

    private final Random random;

    TalkJitTest(long seed){ random = new Random(seed); }

    private String pick(String[] list){ return list[random.nextInt(list.length)]; }

    private String literal(){
        String v = pick(VALUES);
        if(v.matches("[0-9.]+") && random.nextBoolean()) return v;
        return "\""+v+"\"";
    }

    private String atom(){
        switch(random.nextInt(10)){
        case 0: case 1: case 2: return literal();
        case 3: return pick(CONSTANTS);
        default: return pick(VARIABLES);
        }
    }

    /** A number variable or literal: most programs should get to their end */
    private String numberAtom(){
        switch(random.nextInt(8)){
        case 0: return Integer.toString(random.nextInt(20));
        case 1: return "-"+random.nextInt(5);
        case 2: return pick(new String[]{"0.5", "1.5", "2.25", "\"3\"", "\" 4 \"", "100000", "999999999", "1000000000"});
        case 3: return pick(new String[]{"zero", "one", "ten", "pi", "random of 1", "random(1)", "random(0)"});
        default: return pick(new String[]{"n1", "n2", "n3", "r", "q", "n1", "n2"});
        }
    }

    private String number(int depth){
        if(depth<=0) return numberAtom();
        switch(random.nextInt(12)){
        case 0: return "-"+number(depth-1);
        case 1: return "("+number(depth-1)+")";
        case 2: return "the number of "+pick(CHUNKS)+"s "+(random.nextBoolean() ? "of " : "in ")+text(depth-1);
        case 3: return "the length of "+text(depth-1);
        case 4: return pick(new String[]{"abs", "trunc", "round", "sqrt", "length", "userFn", "pureSq", "pureId", "pureSome"})+"("+number(depth-1)+")";
        case 5: return number(depth-1)+pick(new String[]{" mod ", " div "})+"("+(1+random.nextInt(9))+")";
        default: return number(depth-1)+pick(new String[]{" + ", " - ", " * ", " / ", " ^ "})+number(depth-1);
        }
    }

    private String text(int depth){
        if(depth<=0) return random.nextBoolean() ? pick(new String[]{"t1", "t2", "t3"}) : pick(new String[]{"\"abc\"", "\"a,b,c\"", "\"x y z\"", "\"\"", "return", "space", "empty"});
        switch(random.nextInt(10)){
        case 0: return "("+text(depth-1)+")";
        case 1: return pick(CHUNKS)+" "+number(depth-1)+" of "+text(depth-1);
        case 2: return pick(CHUNKS)+" "+(1+random.nextInt(3))+" to "+(1+random.nextInt(4))+" of "+text(depth-1);
        case 3: return pick(new String[]{"lowerCase", "upperCase"})+"("+text(depth-1)+")";
        case 4: return number(depth-1)+" & "+text(depth-1);
        case 5: return text(depth-1)+" && "+number(depth-1);
        case 6: return textFunction(depth);
        default: return text(depth-1)+" & "+text(depth-1);
        }
    }

    /** Built-in functions of text TalkJit calls directly (TEXT_FUNCTIONS): their values, their errors */
    private String textFunction(int depth){
        String t = text(depth-1);
        switch(random.nextInt(14)){
        case 0: return "JSONValue("+pick(new String[]{"\"[1,2.5,[3,-3e2,0.1],true,null]\"", "(\"{\" & quote & \"a\" & quote & \":[1,2.25,\" & quote & \"x\" & quote & \"]}\")", "\"[\" & "+number(depth-1)+" & \"]\"", t})+", "+pick(new String[]{"\"3.2\"", "\"2\"", "\"a.2\"", "\"a.3\"", "\"9\"", t})+")";
        case 1: return "replaceText("+t+", "+pick(new String[]{"\"[ab]\"", "\"(.)(.)\"", "\"(\"", "\"\""})+", "+pick(new String[]{"\"x\"", "\"$2$1\"", "\"\"", "\"$9\""})+")";
        case 2: return "base64Decode(base64Encode("+t+"))";
        case 3: return "base64Encode("+t+")";
        case 4: return "decompress(compress("+t+"))";
        case 5: return "length(compress("+t+"))";
        case 6: return "textDecode(textEncode("+t+", \"UTF-8\"), \"UTF-8\")";
        case 7: return "base64Encode(textEncode("+t+", "+pick(new String[]{"\"UTF-8\"", "\"Shift_JIS\"", "\"nope\""})+"))";
        case 8: return "base64Encode("+pick(new String[]{"md5Digest", "sha1Digest"})+"("+t+"))";
        case 9: return "base64Encode(messageDigest("+t+", "+pick(new String[]{"\"SHA-256\"", "\"MD5\"", "\"x\""})+"))";
        case 10: return "byteToNum("+pick(new String[]{"numToByte("+number(depth-1)+")", t})+")";
        case 11: return "ArrayToJSON("+pick(new String[]{"["+t+", "+number(depth-1)+"]", "{k: "+t+"}", t})+pick(new String[]{"", ", \"object\"", ", \"array\", true", ", \"x\""})+")";
        case 12: return "ArrayToJSON(JSONToArray("+pick(new String[]{"\"[1,2.5,[3,-3e2,0.1],true,null]\"", "(\"{\" & quote & \"a\" & quote & \":[1,2.25,\" & quote & \"x\" & quote & \"]}\")", t})+"))";
        default: return "base64Decode("+t+")";
        }
    }

    private String condition(int depth){
        switch(random.nextInt(depth<=0 ? 7 : 10)){
        case 0: return number(1)+pick(new String[]{" < ", " > ", " <= ", " >= ", " ≤ ", " ≥ ", " = ", " <> ", " is ", " is not ", " ≠ "})+number(1);
        case 1: return text(1)+pick(new String[]{" = ", " is ", " is not ", " <> ", " < ", " > "})+text(1);
        case 2: return text(1)+" contains "+text(0);
        case 3: return text(0)+pick(new String[]{" is in ", " is not in "})+text(1);
        case 4: return pick(new String[]{"true", "false", "n1 > 3", "t1 is empty", "the ticks > 5", "the seconds < 5", "the ticks + n1 >= 0"});
        case 5: return number(0)+" = "+text(0);
        case 6: return "n1 mod 2 = 0";
        case 7: return condition(depth-1)+" and "+condition(depth-1);
        case 8: return condition(depth-1)+" or "+condition(depth-1);
        default: return "not ("+condition(depth-1)+")";
        }
    }

    /** Mostly what a script would say, sometimes anything at all */
    private String any(int depth){
        switch(random.nextInt(12)){
        case 0: case 1: case 2: case 3: case 4: return number(depth);
        case 5: case 6: case 7: case 8: return text(depth);
        case 9: case 10: return condition(depth-1);
        default: return nasty ? expression(depth) : number(depth);
        }
    }

    private boolean nasty;

    private String expression(int depth){
        if(depth<=0) return atom();
        switch(random.nextInt(14)){
        case 0: return "-"+expression(depth-1);
        case 1: return "not "+expression(depth-1);
        case 2: case 3: return "("+expression(depth-1)+")";
        case 4: return pick(CHUNKS)+" "+expression(depth-2)+" of "+expression(depth-1);
        case 5: return pick(CHUNKS)+" "+atom()+" to "+atom()+" of "+expression(depth-1);
        case 6: return "the number of "+pick(CHUNKS)+"s "+(random.nextBoolean() ? "of " : "in ")+expression(depth-1);
        case 7: return random.nextBoolean() ? "the length of "+expression(depth-1) : pick(FUNCTIONS)+"("+expression(depth-1)+")";
        case 8: return pick(FUNCTIONS)+"("+expression(depth-1)+","+expression(depth-2)+")";
        case 9: return atom()+" "+pick(BINARY)+" "+pick(BINARY)+" "+atom(); //operators next to each other
        default: return expression(depth-1)+" "+pick(BINARY)+" "+expression(depth-1);
        }
    }

    private String simple(int depth){
        String e = any(depth), n = nasty ? expression(depth) : number(depth);
        String numeric = pick(new String[]{"n1", "n2", "n3", "r", "q", "gv", "newvar"});
        String textual = pick(new String[]{"t1", "t2", "t3", "it", "newvar"});
        switch(random.nextInt(16)){
        case 0: return "put "+e+" after "+textual;
        case 1: return "put "+e+" before "+textual;
        case 2: return "get "+e;
        case 3: return "add "+n+" to "+numeric;
        case 4: return "subtract "+n+" from "+numeric;
        case 5: return "multiply "+numeric+" by "+n;
        case 6: return "divide "+numeric+" by "+n;
        case 7: return "put "+e+" into "+pick(CHUNKS)+" "+(1+random.nextInt(4))+" of "+textual;
        case 8: case 9: case 10: return "put "+number(depth)+" into "+pick(new String[]{"n1", "n2", "n3", "r", "q", "gv"});
        case 11: case 12: return "put "+text(depth)+" into "+pick(new String[]{"t1", "t2", "t3"});
        default: return "put "+e+" into "+pick(DESTINATIONS);
        }
    }

    private void statements(List<String> out, int count, int depth, boolean inLoop){
        for(int i=0; i<count; i++){
            switch(random.nextInt(depth>0 ? 22 : 16)){
            case 0:
                out.add("if "+cond(2)+" then "+simple(2));
                break;
            case 1:
                out.add("if "+cond(2)+" then "+simple(1)+" else "+simple(1));
                break;
            case 2:
                if(inLoop) out.add(random.nextBoolean() ? "if "+cond(1)+" then exit repeat" : "if "+cond(1)+" then next repeat");
                else out.add("if "+cond(1)+" then exit runCase");
                break;
            case 3:
                out.add("if "+cond(2)+" then return "+any(2));
                break;
            case 4:
                out.add(pick(new String[]{"set the itemDelimiter to \":\"", "set the itemDelimiter to \",\"", "set numberFormat to \"0.00\"", "set the numberFormat to \"0.######\"",
                    "put the result into r", "global gv", "do \"put 5 into d\"", "userCmd "+number(1), "put the itemDelimiter into t3"}));
                break;
            case 16: case 17: {
                out.add("if "+cond(2)+" then");
                statements(out, 1+random.nextInt(3), depth-1, inLoop);
                if(random.nextBoolean()){
                    if(random.nextBoolean()) out.add("else if "+cond(1)+" then");
                    else out.add("else");
                    statements(out, 1+random.nextInt(2), depth-1, inLoop);
                }
                out.add("end if");
                break;
            }
            case 18: {
                String limit = random.nextInt(4)==0 ? "n1 mod 4" : Integer.toString(random.nextInt(4));
                out.add("repeat with i"+depth+" = "+(random.nextBoolean() ? "1 to "+limit : limit+" down to 1"));
                statements(out, 1+random.nextInt(3), depth-1, true);
                out.add("end repeat");
                break;
            }
            case 19: {
                out.add("repeat "+(random.nextInt(4)==0 ? "n1 mod 4" : Integer.toString(random.nextInt(5)))+(random.nextBoolean() ? " times" : ""));
                statements(out, 1+random.nextInt(3), depth-1, true);
                out.add("end repeat");
                break;
            }
            case 20: {
                String k = "k"+depth;
                out.add("put 0 into "+k);
                out.add(random.nextBoolean() ? "repeat while "+k+" < 3" : "repeat until "+k+" >= 3");
                out.add("add 1 to "+k);
                statements(out, 1+random.nextInt(3), depth-1, true);
                out.add("end repeat");
                break;
            }
            case 21: {
                String k = "k"+depth;
                out.add("put 0 into "+k);
                out.add("repeat forever");
                out.add("add 1 to "+k);
                out.add("if "+k+" > 2 then exit repeat");
                statements(out, 1+random.nextInt(2), depth-1, true);
                out.add("end repeat");
                break;
            }
            default:
                out.add(simple(2));
                break;
            }
        }
    }

    // ---- numbers: what a variable holding a number must give back exactly, as the globals show it at the end

    private static final String[] NUMBERS = {"0", "1", "2", "3", "7", "10", "-1", "-7", "65536", "0.5", "-0.5", "1.5", "-1.5", "2.5", "0.1", "0.2", "0.3", "1.0", "13.0", "0.0",
        "2147483647", "2147483646", "-2147483647", "-2147483648", "999999999", "1000000000", "-999999999", "46341", "65537"};
    private static final String[] ODD_NUMBERS = {"-0", "-0.0", "2147483648", "2147483649", "-2147483649", "4294967296", "999999999999999", "1000000000000000", "9007199254740993",
        "1e15", "1e16", "1e300", "-1e300", "1e-300", "1e308", "1e400", "", " ", "5 ", " 5", "+3", "007", "-007", "1e3", "1E3", "5.", "-.5", ".5", "0x10", "0x1p-1", "0x1p3", "5f", "5d",
        "Infinity", "-Infinity", "NaN", "\n3\n", "00000000000000000005"};
    private static final String[] BAD_NUMBERS = {"abc", "1,2", "∞", "-", "1 2", "true"};
    private static final String[] NUMBER_VARIABLES = {"g1", "g2", "g3", "g4", "l1", "l2", "l3"};
    private static final String[] MATH = {"abs", "trunc", "round", "sqrt", "sin", "cos", "tan", "atan", "exp", "exp1", "exp2", "ln", "ln1", "log2", "length"};

    private String numberLiteral(){
        int kind = random.nextInt(40);
        String v = kind==0 ? pick(BAD_NUMBERS) : kind<12 ? pick(ODD_NUMBERS) : pick(NUMBERS);
        if(v.indexOf('\n')>=0) return "(return & 3 & return)";
        if(v.matches("[0-9]+(\\.[0-9]+)?") && random.nextBoolean()) return v;
        return "\""+v+"\"";
    }

    private String numberExpression(int depth){
        if(depth<=0) return random.nextInt(4)==0 ? numberLiteral() : pick(NUMBER_VARIABLES);
        switch(random.nextInt(12)){
        case 0: return "-"+numberExpression(depth-1);
        case 1: return "("+numberExpression(depth-1)+")";
        case 2: return pick(MATH)+"("+numberExpression(depth-1)+")";
        case 3: return pick(new String[]{"max", "min"})+"("+numberExpression(depth-1)+", "+numberExpression(depth-1)+")";
        case 4: return "the "+pick(MATH)+" of "+numberExpression(0);
        case 5: return "("+numberExpression(depth-1)+") mod ("+numberExpression(depth-1)+")";
        case 6: return "("+numberExpression(depth-1)+") div ("+numberExpression(depth-1)+")";
        default: return numberExpression(depth-1)+pick(new String[]{" + ", " - ", " * ", " / ", " ^ ", " mod ", " div ", " + ", " * "})+numberExpression(depth-1);
        }
    }

    private String numberCondition(int depth){
        String c = numberExpression(1)+pick(new String[]{" < ", " > ", " <= ", " >= ", " ≤ ", " ≥ ", " = ", " <> ", " is ", " is not ", " ≠ "})+numberExpression(1);
        if(depth<=0) return c;
        switch(random.nextInt(5)){
        case 0: return c+" and "+numberCondition(depth-1);
        case 1: return c+" or "+numberCondition(depth-1);
        case 2: return "not ("+c+")";
        default: return c;
        }
    }

    private void numberStatements(List<String> out, int count, int depth){
        for(int i=0; i<count; i++){
            String v = pick(NUMBER_VARIABLES), w = pick(NUMBER_VARIABLES);
            switch(random.nextInt(depth>0 ? 20 : 16)){
            case 0: out.add("add "+numberExpression(1)+" to "+v); break;
            case 1: out.add("subtract "+numberExpression(1)+" from "+v); break;
            case 2: out.add("multiply "+v+" by "+numberExpression(1)); break;
            case 3: out.add("divide "+v+" by "+numberExpression(1)); break;
            case 4: out.add("get "+numberExpression(2)); out.add("put it into "+v); break;
            case 5: out.add("put "+v+" into "+w); break;
            case 6: out.add("put ("+v+") into "+w); break;
            case 7: out.add("put "+v+" & \"\" into "+w); break;
            case 8: out.add("put "+numberLiteral()+" into "+v); break;
            case 9: out.add("put "+pick(new String[]{"numberFn("+v+")", "numberFn("+numberExpression(1)+")+1", "1+numberFn("+v+")"})+" into "+w); break;
            case 10: out.add("do \"put 2*"+v+" into "+w+"\""); break;
            case 11: out.add("put "+v+" after "+w); break;
            case 12: out.add("put "+numberExpression(1)+" into item 2 of "+v); break;
            case 13: out.add(pick(new String[]{"numberCmd "+v+", "+numberExpression(1), "numberCmd "+numberExpression(1), "numberCmd", "numberCmd "+v+",", "numberPass "+w}));
                if(random.nextBoolean()) out.add("put the result into "+w);
                break;
            case 14: case 15: out.add("put "+numberExpression(2)+" into "+v); break;
            case 16:
                out.add("if "+numberCondition(1)+" then");
                numberStatements(out, 1+random.nextInt(3), depth-1);
                if(random.nextBoolean()){
                    out.add("else");
                    numberStatements(out, 1+random.nextInt(2), depth-1);
                }
                out.add("end if");
                break;
            case 17: out.add(random.nextBoolean() ? "if "+numberCondition(1)+" then put "+numberExpression(1)+" into "+v+" else add 1 to "+w : "if "+numberCondition(1)+" then numberCmd "+v+", "+numberExpression(1)+" else numberPass "+w); break;
            case 18:
                out.add("repeat with i"+depth+" = "+pick(new String[]{"1 to 3", "3 down to 1", "2147483645 to 2147483646", "-1 to 1"}));
                numberStatements(out, 1+random.nextInt(3), depth-1);
                out.add("end repeat");
                break;
            default:
                out.add("repeat "+(1+random.nextInt(3))+" times");
                numberStatements(out, 1+random.nextInt(3), depth-1);
                out.add("end repeat");
                break;
            }
        }
    }

    /** A handler of numbers: most of its variables are globals, as those show at the end what they hold, raw numbers too */
    private String numberProgram(){
        List<String> out = new ArrayList<String>();
        out.add("global g1, g2, g3, g4");
        for(String v : NUMBER_VARIABLES) out.add("put "+(random.nextInt(4)==0 ? pick(new String[]{"1/3", "2/3", "10/4", "26/2", "2^31", "2^53", "0*-1"}) : numberLiteral())+" into "+v);
        numberStatements(out, 4+random.nextInt(8), 2);
        out.add("put l1 into g1");
        out.add("put l2 & \"~\" & l3 into g2");
        out.add("return g1 & \"~\" & g2 & \"~\" & g3 & \"~\" & g4 & \"~\" & the result");
        return String.join("\n", out);
    }

    private String cond(int depth){ return nasty && random.nextInt(4)==0 ? expression(depth) : condition(depth); }

    /** A handler body */
    private String program(){
        nasty = random.nextInt(3)==0;
        List<String> out = new ArrayList<String>();
        out.add("global gv");
        out.add("put 3 into gv");
        for(String v : new String[]{"n1", "n2", "n3"}) out.add("put "+(nasty ? literal() : Integer.toString(random.nextInt(9)))+" into "+v);
        out.add("put \"a,b,c,d\" into t1");
        out.add("put \"one two three\" & return & \"second line\" & return & 42 into t2");
        out.add("put empty into t3");
        out.add("put 0 into newvar");
        out.add("put "+(random.nextBoolean() ? "1/3" : "2^0.5")+" into r");
        out.add("put 10/4 into q");
        statements(out, 3+random.nextInt(8), 2, false);
        out.add("return n1 & \"~\" & n2 & \"~\" & n3 & \"~\" & t1 & \"~\" & t2 & \"~\" & t3 & \"~\" & r & \"~\" & q & \"~\" & newvar & \"~\" & it & \"~\" & (r*3) & \"~\" & the result");
        return String.join("\n", out);
    }

    private static final String HELPERS = String.join("\n",
        "on errorDialog m",
        "  global gErr",
        "  put m into gErr",
        "end errorDialog",
        "function userFn x, y",
        "  global gv",
        "  put x & \"/\" after gv",
        "  return x & y",
        "end userFn",
        "on userCmd x",
        "  global gv",
        "  put x into gv",
        "  return x",
        "end userCmd",
        "on numberCmd x, y",
        "  global g3, g4",
        "  put x into g3",
        "  add 1 to g4",
        "  return x & y & the paramCount",
        "end numberCmd",
        "on numberPass x",
        "  global g3",
        "  put x into g3",
        "  pass numberPass",
        "end numberPass",
        "function numberFn x",
        "  global g4",
        "  put x into g4",
        "  return x * 3",
        "end numberFn",
        //functions of return statements only: compiled into the calling statement (TalkJit.Inline)
        "function pureSq x",
        "  return x * x",
        "end pureSq",
        "function pureMax a, b",
        "  -- the larger",
        "  if a > b then return a",
        "  return b",
        "end pureMax",
        "function pureCat a, b",
        "  return a & b",
        "end pureCat",
        "function pureId v",
        "  return v",
        "end pureId",
        "function pureLen dx, dy",
        "  return sqrt(pureSq(dx) + pureSq(dy))",
        "end pureLen",
        "function pureSome x",
        "  if x is empty then return \"none\"",
        "  if x < 0 then return 0",
        "end pureSome");

    private static Method execute;
    private static final PrintStream REAL_ERR = System.err;

    /** -Dtalkjit.aot=true: "compiled" is the code Export for Web makes (TalkJitAot, ahead of time), not the run-time JIT */
    static final boolean AOT = Boolean.getBoolean("talkjit.aot");
    private static int aotGeneration;
    static int aotTaken, aotEntries;

    /** The scripts of the card, its background and the stack compiled ahead of time and registered as the player registers them */
    static void installAot(OObject... objects) throws Exception {
        TalkJit.AOT.clear();
        java.util.ArrayList<String> texts = new java.util.ArrayList<String>();
        for(OObject o : objects) if(o.scriptList!=null) texts.add(String.join("\n", o.scriptList));
        String prefix = "TalkAotTest"+(aotGeneration++)+"_";
        TalkJitAot.Output out = TalkJitAot.compile(texts, prefix);
        aotTaken += out.taken;
        aotEntries += out.entries;
        java.lang.invoke.MethodHandles.Lookup lookup = java.lang.invoke.MethodHandles.lookup();
        Class<?> index = null;
        for(java.util.Map.Entry<String,byte[]> e : out.classes.entrySet()){
            Class<?> c = lookup.defineClass(e.getValue());
            if(e.getKey().endsWith("Index")) index = c;
        }
        index.getDeclaredMethod("install").invoke(null);
        for(OObject o : objects) o.jit = null;
    }

    /** What a run left: the handler's value and the globals, with the error message among them */
    private static String run(OCard card, String script) throws Exception {
        if(AOT){
            card.setScript(script);
            if(TalkJit.enabled) installAot(card, card.bg, (OObject)card.bg.parent);
            else TalkJit.AOT.clear();
        }
        TTalk.ordinalRandom.setSeed(1); //char -4 is any char
        TTalk.stop = false;
        TTalk.exitingToHyperCard = false;
        TTalk.itemDelimiter = ",";
        TTalk.numFormat = TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE;
        TTalk.numberFormatPattern = TTalk.DEFAULT_NUMBER_FORMAT;
        TTalk.lastResult = null;
        TTalk.setGlobal("gerr", "");
        TTalk.setGlobal("gv", "9");
        for(String g : new String[]{"g1", "g2", "g3", "g4"}) TTalk.setGlobal(g, "");
        if(TTalk.globalData.rawNumbers!=null) TTalk.globalData.rawNumbers.clear();
        card.setScript(script);
        StringBuilder out = new StringBuilder();
        for(int pass=0; pass<3; pass++){
            MemoryData memory = new MemoryData();
            memory.treeset = new TreeSet<String>();
            memory.nameList = new ArrayList<String>();
            memory.valueList = new ValueList(); //as TTalk makes them: collections are changed in place (LiveNode)
            TTalk.stop = false;
            TTalk.exitingToHyperCard = false;
            String value;
            try{ value = ((Result)execute.invoke(TTalk.talk, card, card, "test", "return runCase()", memory, new String[0], 1)).theResult; }
            catch(java.lang.reflect.InvocationTargetException e){
                value = "thrown "+e.getCause().getMessage();
                if(Boolean.getBoolean("talkjit.traces")) e.getCause().printStackTrace(REAL_ERR);
            }
            out.append(value).append('\n');
            out.append("format ").append(TTalk.numberFormatPattern).append(" delimiter ").append(TTalk.itemDelimiter).append('\n');
            MemoryData g = TTalk.globalData;
            for(int i=0; i<g.nameList.size(); i++) out.append(g.nameList.get(i)).append('=').append(g.valueList.get(i)).append('\n');
            if(g.rawNumbers!=null) out.append("raw ").append(new TreeSet<String>(g.rawNumbers)).append('\n');
        }
        return out.toString();
    }

    /** A script run both ways; expected (if any) is the first line of what it leaves. */
    private static void same(OCard card, String name, String script, String expected) throws Exception {
        script = HELPERS+"\n"+script;
        TalkJit.setEnabled(false);
        String interpreted = run(card, script);
        TalkJit.setEnabled(true);
        String compiled = run(card, script);
        if(!interpreted.equals(compiled)) throw new AssertionError(name+": compiled code differs\n--- interpreter\n"+interpreted+"--- compiled\n"+compiled);
        if(expected!=null && !interpreted.startsWith(expected+"\n")) throw new AssertionError(name+": "+interpreted);
    }

    /** A word another handler of the script uses as a variable (id, ln) is no variable in this one: its lines read the word
     *  as the language's (the id of this card), compiled ahead of time too (Gen.declarable is the handler's own); in the
     *  handler that uses them they stay variables */
    private static void handlerScopes(OCard card) throws Exception {
        String lib = String.join("\n",
            "on helper",
            "  global g1",
            "  put 7 into id",
            "  put \"a,b\" into ln",
            "  put the number of items of ln + id into g1",
            "end helper");
        same(card, "a variable of another handler", lib+"\n"+body("global g1", "helper", "repeat 5", "put the id of this card into i", "put the short id of this card + 1 into j",
            "end repeat", "put \"x,y\" into s", "put item 2 of s into t", "return g1 & \"/\" & (i is the id of this card) & (j - 1 is the short id of this card) & t"), "9/truetruey");
        same(card, "the variable in its own handler", lib+"\n"+body("global g1", "repeat 3", "helper", "end repeat", "return g1"), "9");
        String params = String.join("\n",
            "function check part, up, ln",
            "  repeat 3",
            "    if part is empty then put \"e\" after r else put part after r",
            "    if up is false then put \"f\" after r",
            "    put char 1 of ln & the number of items of ln after r",
            "  end repeat",
            "  return r",
            "end check");
        same(card, "parameters named as properties and functions", params+"\n"+body("return check(\"\", false, \"q,w\") & \"/\" & check(\"p\", true, empty)"),
            "efq2efq2efq2/p0p0p0");
        if(!AOT) return;
        //what a handler's lines compile to does not change with the words another handler of the script uses as variables
        //(the statements the second handler adds: as many with the helper's id or ln as with idx or lnx)
        for(String[] c : new String[][]{{"id", "idx", "show shape id n"}, {"id", "idx", "put the id of this card into s"}, {"ln", "lnx", "put ln(n) into s"},
                {"ln", "lnx", "put item 1 of s into ln2"}}){
            int[] added = new int[2];
            for(int k=0; k<2; k++){
                String helper = String.join("\n", "on helper", "  put 7 into "+c[k], "  return 1", "end helper");
                String drawn = String.join("\n", "on drawn n", "  repeat with i = 1 to n", "    "+c[2], "    put s * 2 into t", "  end repeat", "  return t", "end drawn");
                TalkJitAot.Output alone = TalkJitAot.compile(java.util.List.of(helper), "TalkAotScope"+(aotGeneration++)+"_");
                TalkJitAot.Output both = TalkJitAot.compile(java.util.List.of(helper+"\n"+drawn), "TalkAotScope"+(aotGeneration++)+"_");
                added[k] = both.fast-alone.fast;
            }
            if(added[0]!=added[1]) throw new AssertionError("a variable of another handler ("+c[0]+", "+c[2]+"): "+added[0]+" fast statements, with "+c[1]+" "+added[1]);
        }
    }

    /** Variables and parameters named like a constant (one, up, zero…): the interpreter reads the word as the variable once the
     *  handler has it, the constant before that (TalkJit.constantsPlain); compiled code must not keep the one it saw first */
    private static void constantNames(OCard card) throws Exception {
        same(card, "a condition on a variable named one", String.join("\n",
            "function crow dt, far",
            "  global gA, gB, gKGap",
            "  put 0.2 into gKGap",
            "  subtract 1 from gKGap",
            "  put gKGap > 0 into one -- (a comment)",
            "  put \"fly\" into gA[\"a\"]",
            "  put -1 into gB[\"a\"]",
            "  put empty into r",
            "  repeat for each line w in \"a\"",
            "    if gA[w] is \"fly\" then",
            "      if gB[w] <= 0 and one is false then",
            "        put \"aim\" & w after r",
            "      end if",
            "    end if",
            "  end repeat",
            "  return r & \"/\" & one",
            "end crow")+"\n"+calls("crow(1, 2)", 5), "aima/false aima/false aima/false aima/false aima/false ");
        same(card, "parameters named like constants", String.join("\n",
            "function fall x, down, up",
            "  repeat 3",
            "    if down is 7 then put \"y\" after r",
            "    put down - up & x after r",
            "    if x is empty and up is not empty then put \"e\" after r else put \"n\" after r",
            "  end repeat",
            "  return r",
            "end fall")+"\n"+calls("fall(empty, 7, 2) & fall(1, 3, empty)", 3), null);
        same(card, "an inlined function's parameters", "function pick up, down\n  if up > down then return up\n  return down & one\nend pick\n"+calls("pick(5, 7) & \",\" & pick(9, 7)", 4), "71,9 71,9 71,9 71,9 ");
        same(card, "repeat while and until", body("put 0 into two", "repeat while two < 5", "add 1 to two", "put two after r", "end repeat", "put 0 into three", "repeat until three > 4",
            "add 1 to three", "put three after r", "end repeat", "return r"), "1234512345");
        same(card, "repeat with, for each and their bounds", body("put empty into r", "put 4 into two", "put 6 into three", "repeat with i = two to three", "put i after r", "end repeat",
            "repeat with one = 3 to 6", "if one > 4 then put \"b\" after r", "put one after r", "end repeat", "repeat two", "put \"x\" after r", "end repeat", "put \"5,6,7\" into nine",
            "repeat for each item ten in nine", "if ten > 5 then put \"t\" after r", "put ten after r", "end repeat", "return r"), "45634b5b6xxxx5t6t7");
        same(card, "a chain of ifs", String.join("\n", "function chain q", "  put q into four", "  if four is 9 then", "    put \"a\" into z", "  else if four is 4 then", "    put \"b\" & four into z",
            "  else", "    put \"c\" into z", "  end if", "  if q > 5 then put four & \"y\" after z else put \"n\" & four after z", "  if q is 9 then return four & z", "  return z", "end chain")+"\n"
            +calls("chain(9) & chain(4) & chain(5)", 3), "9a9yb4n4cn5 9a9yb4n4cn5 9a9yb4n4cn5 ");
        same(card, "a constant until it is a variable", String.join("\n", "function later", "  put 0 into n", "  put 1 into m", "  repeat with i = 1 to 4", "    add one to n", "    multiply m by two",
            "    if one is 10 then put \"v\" after z else put \"c\" after z", "    if i > 2 then", "      put 10 into one", "      put 3 into two", "    end if", "  end repeat", "  return z & n & \",\" & m", "end later")
            +"\n"+calls("later()", 4), "cccv13,24 cccv13,24 cccv13,24 cccv13,24 ");
        for(String start : new String[]{"0", "1"}) same(card, "a variable in some calls only", String.join("\n", "function some q", "  if q then put 5 into one", "  put one & \"|\" into z",
            "  if one is 5 then put \"v\" after z", "  if one is 1 then put \"c\" after z", "  put 3 into n", "  if q then add one to n", "  return z & n", "end some")+"\n"
            +body("repeat with i = 1 to 8", "put some(i mod 2 = "+start+") & space after r", "end repeat", "return r"), null);
        same(card, "a variable that do makes", String.join("\n", "function made q", "  if q then do \"put 5 into one\"", "  if one is 5 then put \"v\" after z", "  if one is 1 then put \"c\" after z",
            "  put 3 into n", "  add one to n", "  return z & n", "end made")+"\n"+body("repeat with i = 1 to 8", "put made(i mod 2 = 0) & space after r", "end repeat", "return r"), "c4 v8 c4 v8 c4 v8 c4 v8 ");
        same(card, "a branch run for the first time later", String.join("\n", "function rare q", "  put q into four", "  if q > 20 then", "    put 2 into z", "    add four to z", "    put four & \"x\" & z into z",
            "    return z & four + 1", "  end if", "  return \"-\"", "end rare")+"\n"+body("repeat with i = 18 to 23", "put rare(i) & space after r", "end repeat", "return r"), null);
        same(card, "a command's arguments", "on take a, b\n  global g1\n  put a & \"+\" & b & space after g1\nend take\n"+body("global g1", "repeat with i = 1 to 4", "put i * 2 into one", "take one, two",
            "put userFn(one, two) after g1", "end repeat", "return g1"), "2+2 224+2 426+2 628+2 82");
        same(card, "chunks", body("repeat with i = 1 to 4", "put i into two", "put \"abcdef\" into four", "put char two of four after z", "put \"Q\" into char two of four", "put four & comma after z",
            "if char two of four is \"Q\" then put \"!\" after z", "end repeat", "return z"), "aQbcdef,!baQcdef,!cabQdef,!dabcQef,!");
        same(card, "arrays", body("put [] into one", "put [] into a", "repeat with i = 1 to 4", "put i into two", "put i * 3 into one[two]", "put one[two] into a[two]", "if a[two] > 6 then put \"!\" after z",
            "put one[two] & comma after z", "end repeat", "return z"), "3,6,!9,!12,");
        //the first word of a condition, before anything: = + & [ were read after the constant (TalkWords.checkWordsLine2)
        same(card, "arrays at the start of a condition", body("put [] into one", "put [] into up", "repeat with i = 1 to 4", "put i into two", "put i * 3 into one[two]", "put one[two] into up[two]",
            "if one[two] > 6 then put \"!\" after z", "if up[two] <= 6 then put \"?\" after z", "if one[two] = up[two] then put two & comma after z", "end repeat", "return z"), "?1,?2,!3,!4,");
        same(card, "a variable first in a condition", body("repeat with i = 1 to 3", "put 5 into one", "if one = 5 then put \"a\" after z", "if one + 1 is 6 then put \"b\" after z", "if one - 1 is 4 then put \"c\" after z",
            "if one * 2 is 10 then put \"d\" after z", "if one / 5 is 1 then put \"e\" after z", "if one ^ 2 is 25 then put \"f\" after z", "if one & \"x\" is \"5x\" then put \"g\" after z", "if one && 1 is \"5 1\" then put \"h\" after z",
            "if one \u2265 5 then put \"i\" after z", "if one \u2260 1 then put \"j\" after z", "if one begins with \"5\" then put \"k\" after z", "if one >= 5 and one <> 1 then put \"l\" after z", "end repeat",
            "return z & value(\"one + 1\") & value(\"one = 5\")"), "abcdefghijklabcdefghijklabcdefghijkl6true");
        same(card, "a parameter first in a condition", String.join("\n", "function first up, down", "  if up = 7 then put \"a\" after z", "  if down & up is 27 then put \"b\" after z", "  repeat until down + 1 > 5",
            "    add 1 to down", "    put down after z", "  end repeat", "  return z", "end first")+"\n"+calls("first(7, 2)", 4), "ab345 ab345 ab345 ab345 ");
        same(card, "repeat with and while, first in a condition", body("repeat with one = 1 to 4", "if one = 2 then put \"b\" after z", "put one after z", "end repeat", "put 0 into two", "repeat while two + 1 < 5",
            "add 1 to two", "put two after z", "end repeat", "return z"), "1b2341234");
        same(card, "first in a condition, the constant until it is a variable", String.join("\n", "function turns", "  repeat with i = 1 to 5", "    if one = 1 then put \"c\" after z else put \"v\" after z",
            "    if one + 1 = 11 then put \"w\" after z", "    if i is 3 then put 10 into one", "  end repeat", "  return z", "end turns")+"\n"+calls("turns()", 4), "cccvwvw cccvwvw cccvwvw cccvwvw ");
        same(card, "arithmetic statements and put after", body("put 3 into two", "repeat with i = 1 to 3", "multiply two by 2", "divide two by 4", "subtract 1 from two", "add 5 to two", "put two & comma after z",
            "if two > 4 then put \"!\" after z", "put \"a\" after one", "if one contains \"aa\" then put one after z", "end repeat", "return z"), "5.5,!6.75,!aa7.375,!aaa");
        //a global of such a name is written, but the word stays the constant. HyperCard has no answer to follow: J-2.3 stops at global
        //one ("Can't understand this"), at a parameter named one, and at put 5 into one and repeat with one (Dec 22 2026)
        same(card, "globals", "on setOne\n  global one\n  put 5 into one\nend setOne\n"+body("global one", "setOne", "repeat 3", "if one is 5 then put \"b\" after z", "if one is 1 then put \"c\" after z", "put one after z",
            "end repeat", "return z"), "c1c1c1");
        same(card, "a local", "function own\n  local one\n  put 6 into one\n  if one is 6 then put \"v\" after z\n  return z & one\nend own\n"+calls("own()", 4), "v6 v6 v6 v6 ");
        same(card, "a constant and a local of the script", "constant two = 7\nlocal one\nfunction pureOne x\n  return x & one & two\nend pureOne\nfunction script\n  put 5 into one\n  if two is 7 and one is 5 then put \"v\" after z\n"
            +"  return z & pureOne(3)\nend script\n"+calls("script()", 4), "v357 v357 v357 v357 ");
        same(card, "constants stay constants", body("repeat 4", "put one + two & up & down & zero after z", "if one is 1 and three is 3 and z is not empty then put \"y\" after z", "end repeat", "return z"),
            "3updown0y3updown0y3updown0y3updown0y");
        //a parameter or variable of such a name costs no compiled statement where the word can only be the variable, nor any
        //elsewhere in the script; nor does a constant's name in a comment or a text
        String plain = "on drawn n, %s\n  repeat with i = 1 to n\n    if %s > i and n is not empty then put %s * 2 into t\n    put zero into u\n  end repeat\n  return t\nend drawn";
        int[] fast = new int[3];
        for(int k=0; k<3; k++){
            String text = String.format(plain, k==0 ? "upx" : "up", k==0 ? "upx" : "up", k==0 ? "upx" : "up");
            if(k==2) text = "on other\n  return 3 -- put this into zero, add it to empty\nend other\n"+text.replace("end drawn", "  put \"back into zero\" into w\n  \"####\"\nend drawn"); //(a line of signs only, too)
            TalkJitAot.Output out = TalkJitAot.compile(java.util.List.of(text), "TalkAotConstant"+(aotGeneration++)+"_");
            if(out.taken!=out.entries) throw new AssertionError("constants' names: "+out);
            fast[k] = out.fast*1000+out.slow;
        }
        if(fast[0]!=fast[1] || fast[2]<fast[0]) throw new AssertionError("a parameter named up: "+fast[1]+" statements (fast * 1000 + slow), with upx "+fast[0]+", with texts "+fast[2]);
    }

    /** Variables, parameters and globals named like a chunk, an object or a function: the variable before = - begins with and [,
     *  first in a condition too, as an ordinary name is. The object or the chunk stays where one is meant. The cases without
     *  arrays, begins with and switch: what HyperCard J-2.3 answers (Dec 22 2026, probestack group_w_variable_named_*) */
    private static void languageWordNames(OCard card) throws Exception {
        String values = String.join("\n", "function values @, x", "  global g1",
            "  if @ = 5 then put \"a\" after r", "  if @ - 1 = 4 then put \"b\" after r", "  if 4 = @ - 1 then put \"c\" after r", "  if @ - (1 + 1) = 3 then put \"d\" after r",
            "  if @ - length of \"ab\" = 3 then put \"e\" after r", "  if @ - item 1 of x = -2 then put \"f\" after r", "  if @ - 1 = char 1 of x then put \"no\" after r", "  if @ begins with 5 then put \"g\" after r",
            "  put @ - 1 & abs of @ - 1 & 2 * @ - 1 & max(@ - 1, 2) & max(2, @ - 1) & (@ - 1) * 2 & value(\"@ - 1\") after r",
            "  put 1 into z", "  add @ - 1 to z", "  subtract @ - 2 from z", "  multiply z by @ - 1", "  if z is 8 then add @ - 1 to item 1 of x", "  put comma & z & comma & x after r",
            "  repeat with i = @ - 1 to 6", "    put i after r", "  end repeat", "  repeat until @ - 1 < 2", "    subtract 1 from @", "    put \"x\" after r", "  end repeat",
            "  switch @ - 1", "  case 1", "    put \"s\" after r", "  end switch", "  return r", "end values")+"\n"+calls("values(5, \"7,b,c\")", 2);
        String arrays = String.join("\n", "function arrays", "  put [3,9] into @", "  if @[2] > 6 then put \"a\" after r", "  if @[2] - @[1] = 6 then put \"b\" after r", "  repeat while @[1] < 6",
            "    put @[1] + 1 into @[1]", "  end repeat", "  put [@[1] - 1, {n: 2}] into b", "  return r & @[1] & b[1] & value(\"@[2] - 1\")", "end arrays")+"\n"+calls("arrays()", 2);
        //(the second call reads the condition again, the global line not)
        String global = String.join("\n", "function shared", "  global @", "  put 5 into @", "  if @ - 1 = 4 then put \"a\" after r", "  put @ - 1 after r", "  put [3,9] into @", "  if @[2] > 6 then put \"b\" after r",
            "  return r", "end shared")+"\n"+calls("shared()", 4);
        for(String name : new String[]{"plain", "item", "line", "word", "char", "length", "date", "time", "name", "number", "id", "sum", "top", "card", "button", "cd", "field", "bg", "stack", "window", "menu", "cell", "column"}){
            String one = "abcdefg4494484,8,11,b,c456xxxs ";
            //(length of "ab" where length is a variable: an error, as in HyperCard)
            same(card, "a parameter named "+name, (name.equals("length") ? values.replace("length of \"ab\"", "2") : values).replace("@", name), one+one);
            same(card, "an array named "+name, arrays.replace("@", name), "ab658 ab658 ");
            same(card, "a global named "+name, global.replace("@", name), "a4b a4b a4b a4b ");
        }
        for(String name : new String[]{"card", "button", "cd", "field"}) same(card, "in a chunk's number, "+name, "function pieces "+name+"\n  return char 1 to "+name+" - 1 of \"abcdef\" & char "+name+" - 1 of \"abcdef\" & char "
            +name+" - 3 to "+name+" - 1 of \"abcdef\"\nend pieces\n"+calls("pieces(5)", 3), "abcddbcd abcddbcd abcddbcd ");
        //an if's other lines are put together from their words and read again (TTalk.combine): card - 1 must not come back as card "-1"
        for(String name : new String[]{"plain", "item", "card", "button", "cd", "field"}){
            String later = name.equals("plain") ? "other" : name.equals("card") ? "cd" : "card"; //(no variable when its line is read first)
            same(card, "in an if's other lines, "+name, String.join("\n", "function lines @", "  repeat with i = 1 to 2", "    if i is 2 then if "+later+" - 1 = 3 then put \"v\" after r else put \"c\" after r",
                "    put 4 into "+later, "  end repeat", "  if r is empty then", "    put \"no\" after r", "  else if @ - 1 = 4 then", "    put \"a\" after r", "  end if",
                "  if r is empty then put \"no\" after r", "  else if @ - 2 = 3 then put \"b\" after r", "  if r is empty then put \"no\" after r", "  else put @ - 1 after r",
                "  if @ - 1 = 4", "  then put @ - 3 after r", "  else put \"no\" after r", "  return r", "end lines").replace("@", name)+"\n"+calls("lines(5)", 3), "vab42 vab42 vab42 ");
        }
        //the chunk, though item is a variable: an of ends its number (item -1 is the whole text, ordinalCode)
        same(card, "a chunk counted with a minus", String.join("\n", "function chunks item", "  put \"7,b,c\" into x", "  put 1 into n", "  put item -1 of x into a", "  put item - n of x & \"|\" & item - 1 + 3 of x & \"|\" & item 2 of x after a",
            "  if item -1 of x = \"7,b,c\" then put \"!\" after a", "  return a", "end chunks")+"\n"+calls("chunks(5)", 3), "7,b,c7,b,c|b|b! 7,b,c7,b,c|b|b! 7,b,c7,b,c|b|b! ");
    }

    /** runCase: the values of the expression, one after the other */
    private static String calls(String expression, int times){ return body("repeat "+times, "put "+expression+" & space after z", "end repeat", "return z"); }

    /** set the loc/opacity/visible/rect… of shape id … to …: compiled (planSetShape, TalkJit.setShape), and the cases left to
     *  the interpreter (a set handler on the path, no such shape, calls in the values) */
    private static void shapeSets(OCard card) throws Exception {
        if(card.shapeList.stream().noneMatch(x -> x.id==9001)){
            for(int id : new int[]{9001, 9002}){
                OShape sh = new OShape(card, id); sh.name = "S"+id; sh.kind = "rect"; sh.left = 10; sh.top = 10; sh.width = 20; sh.height = 10;
                card.shapeList.add(sh);
            }
            card.normalizeLayers();
        }
        String show = "the loc of shape id 9001 & \"|\" & the rect of shape id 9002 & \"|\" & the opacity of shape id 9001 & \"|\" & the visible of shape id 9002 & \"|\" & the rotation of shape id 9001";
        String reset = "set the rect of shape id 9001 to 10,10,30,20\nset the rect of shape id 9002 to 10,10,30,20\nset the opacity of shape id 9001 to 100\nset the visible of shape id 9002 to true\nset the rotation of shape id 9001 to 0";
        int runs = TalkJit.setShapeRuns;
        same(card, "set a shape's loc in a loop", body(reset, "put [9001, 9002] into spr", "repeat with i = 1 to 20", "put i * 1.5 into x",
            "set the loc of shape id spr[1] to round(x) + 40, i * 2", "set the topleft of card shape id spr[2] to i, x", "end repeat", "return "+show), "70,40|20,30,40,40|100|true|0");
        if(TalkJit.setShapeRuns-runs<20) throw new AssertionError("the sets of the loop were not compiled: "+(TalkJit.setShapeRuns-runs));
        same(card, "set other properties", body(reset, "repeat with i = 1 to 5", "set the opacity of shape id 9001 to i * 10", "set the visible of shape id (9000 + 2) to (i mod 2 = 0)",
            "set the rotation of the shape id 9001 to i * 7.5", "set the rect of shape id 9002 to i, i, i + 30, i + 20", "set the width of shape id 9001 to 10 + i", "end repeat",
            "return "+show + " & \"|\" & the result"), null);
        same(card, "set in a one-line if", body(reset, "repeat with i = 1 to 4", "if i > 2 then set the left of shape id 9001 to i * 3 else set the top of shape id 9001 to i", "end repeat", "return "+show), null);
        same(card, "set of a shape that is not there", body(reset, "put 0 into n", "repeat with i = 1 to 3", "set the loc of shape id 9999 to 1, 2", "add 1 to n", "end repeat", "return n"), null);
        same(card, "set with a bad value", body(reset, "set the loc of shape id 9001 to \"a\", \"b\"", "return "+show), null);
        same(card, "set with calls in its value", "function nx v\n global g1\n add 1 to g1\n return v * 2\nend nx\n"+body(reset, "global g1", "put 0 into g1",
            "repeat with i = 1 to 3", "set the loc of shape id 9001 to nx(i), 5", "end repeat", "return g1 & \"|\" & "+show), "3|6,5|10,10,30,20|100|true|0");
        same(card, "a set handler on the path", "on set\n global g2\n put \"caught \" & the params after g2\nend set\n"+body(reset, "global g2", "put empty into g2",
            "repeat 2", "set the loc of shape id 9001 to 50, 60", "end repeat", "return g2 & \"|\" & "+show), null);
    }

    /** Handlers called in a loop (a game's per-unit command): each call's new locals, commands whose arguments make calls,
     *  computed numbers given unformatted, exit in a one-line if (TalkJit.declared, Plan.argTemps, Var LONE_ARG) */
    private static void handlerCalls(OCard card) throws Exception {
        String lib = String.join("\n",
            "on mover u, dx",
            "  global g1",
            "  put dx * 1.5 into step",
            "  put g1[u] + step into nx",
            "  put nx into keep",
            "  if keep > 100 then exit mover",
            "  put keep into g1[u]",
            "end mover",
            "function logged n",
            "  global g2",
            "  put n & \";\" after g2",
            "  return n * 2",
            "end logged",
            "function bump",
            "  global gv",
            "  add 1 to gv",
            "  return gv",
            "end bump",
            "on take a, b, c",
            "  global g3",
            "  put a & \"|\" & b & \"|\" & c & \"|\" & the paramCount & \";\" after g3",
            "end take",
            "on exact p",
            "  global g4",
            "  put p * 3 & \",\" & p after g4",
            "end exact",
            "function tripled p",
            "  return p * 3",
            "end tripled",
            "on leave",
            "  if true then exit other",
            "end leave");
        same(card, "new locals in a called handler", lib+"\n"+body("global g1", "put [1, 2, 3] into g1", "repeat 40", "repeat with u = 1 to 3", "mover u, u / 4",
            "end repeat", "end repeat", "return g1[1] & \",\" & g1[2] & \",\" & g1[3]"), null);
        //arguments one after the other, each with its calls: gv as the first argument is read before bump changes it
        same(card, "calls in a command's arguments", lib+"\n"+body("global gv, g2, g3", "put 5 into gv", "repeat 3", "take gv, bump(), logged(gv)", "end repeat",
            "return g3 & g2"), "5|6|12|3;6|7|14|3;7|8|16|3;6;7;8;");
        //the second argument cannot be computed here (no such variable: its name): the first is given, logged is called once
        same(card, "an argument left to the interpreter", lib+"\n"+body("global g2, g3", "repeat 3", "take logged(1), nosuchvar, logged(2)", "end repeat",
            "return g3 & g2"), "2|nosuchvar|4|3;2|nosuchvar|4|3;2|nosuchvar|4|3;1;2;1;2;1;2;");
        //gv was read before bump changed it: given as read, not read again after the call
        same(card, "a value read before a call, then the interpreter", lib+"\n"+body("global gv, g3", "put 5 into gv", "repeat 3", "take gv, bump(), nosuchvar", "end repeat",
            "return g3"), "5|6|nosuchvar|3;6|7|nosuchvar|3;7|8|nosuchvar|3;");
        same(card, "an error after a call in the arguments", lib+"\n"+body("global g2", "repeat 2", "take logged(1), \"a\" + 1", "end repeat", "return g2"), null);
        //a computed number goes as it is: 1/3 times 3 is 1 (the interpreter notes the raw argument)
        same(card, "computed numbers as arguments", lib+"\n"+body("global g4", "put 1/3 into r", "repeat 3", "exact r", "put tripled(r) & \";\" after t",
            "end repeat", "return g4 & \"/\" & t"), "1,0.3333331,0.3333331,0.333333/1;1;1;");
        same(card, "computed numbers with calls", lib+"\n"+body("global g3", "put 2/3 into r", "repeat 2", "take r, logged(r), r", "end repeat", "return g3"), null);
        same(card, "exit of another handler", lib+"\n"+body("repeat 3", "leave", "end repeat", "return 1"), null);
        //repeat for each (compiled: eachStart/eachSet), and the lines after it in the same block
        same(card, "for each item", body("put empty into r", "repeat for each item x in \"a,b,,c,\"", "put x & \"|\" after r", "end repeat", "put \"!\" after r", "return r"), "a|b||c|!");
        same(card, "for each line word char", body("put \"one two\" & return & \" three\" into t", "repeat for each line l in t", "put \"[\" & l & \"]\" after r", "end repeat",
            "repeat for each word w of t", "put w & \".\" after r", "end repeat", "repeat for each char ch in \"xyz\"", "put ch after r", "end repeat", "return r"), "[one two][ three]one.two.three.xyz");
        same(card, "for each with the itemDelimiter", body("put 0 into n", "set the itemDelimiter to \";\"", "repeat for each item x in \"1;2,3;4\"", "add 1 to n", "put x & \"/\" after r", "end repeat",
            "set the itemDelimiter to \",\"", "return n & r"), "31/2,3/4/");
        same(card, "for each, next and exit repeat", body("repeat for each item x in \"1,2,3,4,5,6\"", "if x = 2 then next repeat", "if x > 4 then exit repeat", "put x after r", "end repeat",
            "return r & x"), "1345");
        same(card, "for each over empty and changed text", body("put empty into r", "repeat for each item x in empty", "put \"no\" after r", "end repeat", "put \"1,2\" into t",
            "repeat for each item x in t", "put \",9\" after t", "put x after r", "end repeat", "return r & \"/\" & t"), "12/1,2,9,9");
        same(card, "for each into a global, nested", body("global g1", "repeat for each item g1 in \"a,b\"", "repeat for each char c in \"12\"", "put g1 & c & \" \" after r", "end repeat",
            "end repeat", "return r & g1"), "a1 a2 b1 b2 b");
        same(card, "for each key", body("put {p: 1, q: 2} into d", "repeat for each key k in d", "put k & d[k] after r", "end repeat", "put [5, 6] into a",
            "repeat for each key k in a", "put k after r", "end repeat", "return r"), "p1q212");
        same(card, "for each in a called handler", lib+"\n"+"function total t\n put 0 into s\n repeat for each item v in t\n add v to s\n end repeat\n return s\nend total\n"+
            body("repeat with i = 1 to 30", "put total(\"1,2,\" & i) into r", "end repeat", "return r"), "33");
        same(card, "a new global between calls", lib+"\n"+body("global g1", "put [5, 5] into g1", "repeat with i = 1 to 30", "mover 1, 1",
            "if i = 10 then do \"global newg; put 1 into newg\"", "end repeat", "return g1[1]"), null);
    }

    /** One expression's operands left to right, as HyperCard (TTalk.orderedOperands): what is read before a call that changes it
     *  is the value from before the call, compiled (Sim.operands; a local stays where it is used: lateLocals) as interpreted */
    private static void evaluationOrder(OCard card) throws Exception {
        String lib = String.join("\n",
            "function bump",
            "  global gv",
            "  add 1 to gv",
            "  return gv",
            "end bump",
            "function setFirst",
            "  global g1",
            "  add 10 to g1[1]",
            "  return \"m\"",
            "end setFirst",
            "function prefix",
            "  global gv",
            "  put \"x\" before gv",
            "  return \"m\"",
            "end prefix");
        same(card, "a global read before a call", lib+"\n"+body("global gv", "put 5 into gv", "repeat 3", "put gv && bump() && gv into r", "end repeat", "return r"), "7 8 8");
        same(card, "a global next to arithmetic before a call", lib+"\n"+body("global gv", "put 5 into gv", "repeat 3", "put gv * 10 + bump() into r", "end repeat", "return r"), "78");
        same(card, "a local read before a call", lib+"\n"+body("global gv", "put 5 into gv", "put 1 into n", "repeat 3", "put n + bump() into n", "end repeat", "return n"), "22");
        same(card, "a local before a call as text", lib+"\n"+body("global gv", "put 0 into gv", "put 1/3 into n", "repeat 3", "put n & bump() into r", "end repeat", "return r & \",\" & (n * 3)"), "0.3333333,1");
        same(card, "an element read before a call", lib+"\n"+body("global g1", "put [1, 2] into g1", "repeat 3", "put g1[1] && setFirst() && g1[1] into r", "end repeat", "return r"), "21 m 31");
        same(card, "a chunk of a global read before a call", lib+"\n"+body("global gv", "put \"a,b\" into gv", "repeat 3", "put item 1 of gv && prefix() && item 1 of gv into r", "end repeat", "return r"), "xxa m xxxa");
        //the interpreter finishes the statement (nosuchvar is its name): the calls and the elements read are given as they were
        same(card, "an element read before a call, then the interpreter", lib+"\n"+body("global g1", "put [1, 2] into g1", "repeat 3",
            "put g1[1] && setFirst() && nosuchvar && g1[1] into r", "end repeat", "return r"), "21 m nosuchvar 31");
        same(card, "a local read before a call, then the interpreter", lib+"\n"+body("global gv", "put 5 into gv", "put 2 into n", "repeat 3",
            "put n && bump() && nosuchvar && n into r", "end repeat", "return r"), "2 8 nosuchvar 2");
        same(card, "a global read before a call, then the interpreter", lib+"\n"+body("global gv", "put 5 into gv", "repeat 3",
            "put gv && bump() && nosuchvar && gv into r", "end repeat", "return r"), "7 8 nosuchvar 8");
        same(card, "a computed global next to arithmetic before a call, then the interpreter", lib+"\n"+body("global gv", "repeat 3", "put 1/3 into gv",
            "put gv * 3 + bump() && nosuchvar into r", "end repeat", "return r"), "2.333333 nosuchvar");
        //random numbers in the order written: the random of before random(), as one statement each
        same(card, "random numbers in the order written", body("set the randomSeed to 7", "repeat 3", "put the random of 1000 && random(1000) into r", "end repeat",
            "set the randomSeed to 7", "repeat 3", "put the random of 1000 into a", "put random(1000) into b", "end repeat", "return (r = a && b)"), "true");
    }

    private static String body(String... lines){ return "function runCase\n"+String.join("\n", lines)+"\nend runCase"; }

    /** Functions compiled into the statement that calls them (TalkJit.Inline), and calls with arrays (recordIndex, the
     *  numbers of arrays of numbers) */
    private static void inlined(OCard card, OStack stack) throws Exception {
        String fns = String.join("\n",
            "function sqi x", "return x * x", "end sqi",
            "function clampi v, lo, hi", "if v < lo then return lo", "if v > hi then return hi", "return v", "end clampi",
            "function lenq dx, dy", "return sqrt(sqi(dx) + sqi(dy))", "end lenq",
            "function idi v", "return v", "end idi",
            "function lit7", "return 7", "end lit7",
            "function quoted", "return \"5.0\"", "end quoted",
            "function nothingi x", "if x > 1 then return \"big\"", "end nothingi",
            "function texti a, b", "return a & \"-\" & b", "end texti",
            "function twoi a, b", "return a", "end twoi",
            "function sgn x", "if x < 0 then return -1", "if x > 0 then return 1", "return 0", "end sgn",
            "function fibi n", "if n < 2 then return n", "return fibi(n - 1) + fibi(n - 2)", "end fibi",
            "function bump", "global g1", "add 1 to g1", "return g1", "end bump");
        same(card, "inlined numbers", fns+"\n"+body("put 0 into s", "repeat with i = 1 to 5", "add sqi(i) + sqi(i/2) to s", "end repeat", "return s & \",\" & lenq(3, 4) & \",\" & lenq(1, 1)"), "68.75,5,1.414214");
        same(card, "inlined clamp into an array", fns+"\n"+body("put [] into a", "repeat with i = 1 to 6", "put clampi(i/3 - 0.5, 0, 1) into a[i]", "end repeat",
            "return a[1] & \",\" & a[2] & \",\" & a[3] & \",\" & a[6] & \",\" & (a[2] + a[3])"), "0,0.166667,0.5,1,0.666667");
        same(card, "inlined into an array of numbers", fns+"\n"+body("put [] into a", "repeat with i = 1 to 50", "put i into a[i]", "end repeat",
            "repeat 3", "repeat with i = 1 to 50", "put clampi(a[i] + 0.25, 0, 40) into a[i]", "put sqi(a[i]) / 7 into b", "end repeat", "end repeat",
            "return a[1] & \",\" & a[50] & \",\" & b & \",\" & the number of items of a"), null);
        same(card, "inlined parameters as they were given", fns+"\n"+body("put idi(1/3) into y", "put idi(5) into z", "put idi(2.5) into w", "put idi(5/2) into v",
            "put idi(\" 7\") into u", "put clampi(1/3, 0, 1) into x", "put idi(lit7()) into t", "get idi(2/3)",
            "set the numberFormat to \"0.00\"", "return y & \"|\" & z & \"|\" & w & \"|\" & v & \"|\" & u & \"|\" & x & \"|\" & t & \"|\" & it & \"|\" & (y + 0)"), null);
        same(card, "inlined literal values", fns+"\n"+body("put [0, 0, 0] into a", "repeat 2", "put clampi(-5, 0, 640) into a[1]", "put clampi(900, 0, 640) into a[2]",
            "put quoted() into a[3]", "end repeat", "put lit7() into q", "set the numberFormat to \"0.00\"", "return a[1] & \"|\" & a[2] & \"|\" & a[3] & \"|\" & q & \"|\" & (a[3] + 0)"), null);
        same(card, "inlined empty value", fns+"\n"+body("put nothingi(0) into q", "put nothingi(5) into r", "return \"[\" & q & \"][\" & r & \"]\""), "[][big]");
        // return v after abs(v): v given a variable holding a computed real whole number (a mod beyond 32 bits) is that
        // number, which the caller writes "1058517682" (it was "1058517682.0", the raw form, once the call was compiled in place)
        same(card, "inlined parameter returned as given", "function bigOrRound v\nif abs(v) >= 1000000 then return v\nreturn round(v)\nend bigOrRound\n"+
            body("put (1781987592 * 16807) mod 2147483647 into s", "repeat with i = 1 to 300", "put \"x\" & bigOrRound(s) into r", "put bigOrRound(s) into q", "end repeat",
                "return r & \"|\" & q & \"|\" & bigOrRound(2.6)"), "x1058517682|1058517682|3");
        same(card, "inlined text", fns+"\n"+body("put texti(1/3, \"x\") into q", "return q & \"|\" & texti(2, 3) + 0"), null);
        same(card, "inlined conditions", fns+"\n"+body("put 0 into n", "repeat with i = 1 to 10", "if clampi(i, 3, 6) = i then add 1 to n", "if sgn(i - 5) > 0 then add 10 to n",
            "end repeat", "if lenq(3, 4) = 5 then add 100 to n", "return n"), "154");
        same(card, "inlined extra and missing arguments", fns+"\n"+body("put idi(4, 5, 6) into q", "put twoi(8) into r", "put clampi(5) into s", "return q & \"|\" & r & \"|\" & s"), null);
        same(card, "inlined text where a number is wanted", fns+"\n"+body("put sqi(\"abc\") into q", "return q"), null);
        same(card, "inlined comparisons of text", fns+"\n"+body("put 0 into n", "repeat with i = 1 to 3", "if idi(\"b\") > \"a\" then add 1 to n", "if clampi(\"c\", \"a\", \"b\") = \"b\" then add 2 to n", "end repeat", "return n"), null);
        same(card, "recursive and impure stay calls", fns+"\n"+body("put fibi(10) into q", "global g1", "put 0 into g1", "put bump() + bump() into r", "return q & \"|\" & r & \"|\" & g1"), "55|3|2");
        same(card, "inlined in a loop of text", fns+"\n"+body("put [1, 2, 3, 4] into a", "repeat with i = 1 to 4", "put \"p\" & i into t", "put clampi(a[i] * 1.5, 0, 5) into a[i]",
            "put a[i] & \",\" after r", "end repeat", "return r & t"), null);
        //put … after|before v[k] and v[k1][k2] (TalkJit.putIndexBeside): an element not there yet, a key written 1.0, a global,
        //an element that is itself a collection (left to the interpreter), keys that are not words or variables (not compiled)
        same(card, "put after and before elements", body("global g1", "put empty into g1", "put empty into g1[\"k\"]", "put \"x\" into g1[\"k\"][\"v\"]",
            "put 1 into b[0]", "repeat with i = 1 to 40", "put i & \",\" after g1[\"k\"][\"v\"]", "put \"<\" & i before g1[\"k\"][\"w\"]", "put i after b[0]",
            "put \"q\" after b[\"new\"]", "put \"r\" after b[i mod 3]", "end repeat", "put \"1.0\" into k", "put \"z\" after b[k]", "put \"y\" before b[k]",
            "put [[1, 2], 3] into c", "repeat 2", "put \"n\" after c[2]", "end repeat", "put \"m\" after c[1]",
            "return length(g1[\"k\"][\"v\"]) & \"|\" & char 1 to 9 of g1[\"k\"][\"v\"] & \"|\" & char 1 to 8 of g1[\"k\"][\"w\"] & \"|\" & length(b[0]) & \"|\" & b[\"new\"] & \"|\" & b[1] & \"|\" & b[2] & \"|\" & c[2] & \"|\" & length(c[1])"), null);
        //is a / is not a / is no (TalkJit.isA): raw computed numbers in variables, text, empty, arrays, an inlined function using it
        same(card, "is a types", "function intOf x\n if x is \"true\" then return 1\n if x is \"false\" or x is empty then return 0\n if x is not a number then return 0\n return trunc(x)\nend intOf\n"+
            body("put 1/3 into r", "put 12.0 into w", "put 0.1 + 0.2 into z", "put [1, 2] into arr", "put empty into q", "repeat with i = 1 to 3",
            "put (r is a number) & (w is an integer) & (z is an integer) & (z * 10 is an integer) & (\"1e3\" is a number) & (\"+3\" is a number) & (\" 4 \" is a number) into t1",
            "put (q is a number) & (q is not a number) & (arr is an array) & (\"x\" is not an array) & (\"1,2\" is a point) & (\"1,2\" is no point) & (\"TRUE\" is a logical) & (w is no integer) into t2",
            "put intOf(\"7.9\") & intOf(\"x\") & intOf(empty) & intOf(true) & intOf(i * 2.5) & intOf(r) into t3", "end repeat", "return t1 & \"|\" & t2 & \"|\" & t3"), null);
        //the keys of / is [not] among (TalkJit.keysOf, among): dictionaries, arrays, empty, text that is no collection (the
        //interpreter's), keys of an element, a large dictionary asked again and again (TTalk.amongText's cache), case, and/or around
        same(card, "keys and among", body("put empty into d", "repeat with i = 1 to 3000", "put i * 2 into d[\"k\" & i]", "end repeat",
            "put [10, 20, 30] into arr", "put empty into d2", "put d into d2[\"in\"]", "put \"Abc\" into d2[\"MiXed\"]", "put \"red,green\" into t", "put \"a\" & return & \"b\" into ls",
            "put 0 into n", "repeat with i = 1 to 4000", "if \"k\" & i is among the lines of the keys of d then add 1 to n", "end repeat",
            "put (\"k7\" is not among the lines of the keys of d) & (\"K7\" is among the lines of the keys of d) & (2 is among the lines of the keys of arr) & (4 is among the lines of the keys of arr) into r1",
            "put (\"mixed\" is among the lines of the keys of d2) & (\"k5\" is among the lines of the keys of d2[\"in\"]) & (\"in\" is among the lines of the keys of d2 and n > 0) & (empty is among the lines of the keys of q) into r2",
            "put (\"green\" is among the items of t) & (\"b\" is not among the lines of ls) & (\"c\" is among the lines of ls or n = 3000) & (the keys of arr) into r3",
            "put \"a,b\" into e[\"list\"]", "put empty into e[\"dict\"]", "put \"q,z\" into e[\"dict\"][\"items\"]", "put empty into r4", "repeat with i = 1 to 3",
            "put (\"b\" is among the items of e[\"list\"]) & (\"z\" is among the items of e[\"dict\"]) & (\"c\" is not among the items of e[\"list\"]) & (\"x\" is among the lines of the keys of e) after r4", "end repeat",
            "put \"plain\" into p", "get the keys of p", "return n & \"|\" & r1 & \"|\" & r2 & \"|\" & r3 & \"|\" & r4 & \"|\" & it"), null);
        //the number of elements of|in v (TalkJit.elementCount): arrays, dictionaries, an element, appending at the end, no collection
        same(card, "the number of elements", body("put empty into c", "put 1 into c[0]", "repeat with i = 1 to 50", "put i * 2 into c[the number of elements of c]", "end repeat",
            "put [4, 5, 6] into arr", "put arr into d[\"a\"]", "put empty into r", "repeat 3", "put the number of elements of c & \",\" & the number of elements in arr & \",\" & (the number of elements of d[\"a\"] + 1) & \",\" & c[50] & \";\" after r", "end repeat",
            "return r"), null);
        same(card, "the number of elements of no collection", body("put \"a,b\" into t", "put 0 into n", "repeat 3", "add 1 to n", "end repeat", "return n + the number of elements of t"), null);
        same(card, "the number of elements of empty", body("put empty into q", "put 0 into n", "repeat 3", "add 1 to n", "end repeat", "return n + the number of elements of q"), null);
        //f(v, g(…)): a variable of the handler's own read before a call (Expression.ownVariables), a global that the call changes
        //(the interpreter's order), a script with a line of local (none taken)
        String joinOf = "function joinOf a1, b1\n put a1 & \"-\" & b1 into t\n return t\nend joinOf\nfunction bump\n global g3\n put \"new\" into g3\n return \"b\"\nend bump\n";
        same(card, "own variable read before a call", joinOf+body("put \"ab\" into v", "put 2 into n", "put empty into r", "repeat 3", "put joinOf(v, joinOf(n * 2, \"c\")) & \";\" after r",
            "put joinOf(n, bump()) & joinOf(v & n, numberFn(3)) & \";\" after r", "put joinOf(n * 2 - 1, joinOf(numberFn(n), (n + 1) / 4)) & joinOf(numberFn(1), n - 0.5) & \";\" after r",
            "add 1 to n", "end repeat", "return r"), null);
        same(card, "global read before a call that changes it", joinOf+body("global g3", "put empty into r", "repeat 3", "put \"old\" into g3", "put joinOf(g3, bump()) & \";\" after r",
            "put \"old\" into g3", "put joinOf(g3, joinOf(bump(), g3)) & \";\" after r", "put 3 into g3", "put joinOf(g3 * 2, numberFn(1) & bump()) & \";\" after r",
            "put 3 into g3", "put joinOf(bump(), g3 + 1) & \";\" after r", "end repeat", "return r"), null);
        same(card, "read before a call with a line of local", "local sv\n"+joinOf+body("put \"ab\" into v", "put empty into r", "repeat 3", "put joinOf(v, bump()) & \";\" after r", "end repeat", "return r"), null);
        //calls in a statement that reads elements: the interpreter, finishing it, takes the elements compiled code read (TTalk.replayedIndex)
        same(card, "elements read before a call", body("global g1", "put [1, 2, 3] into g1", "put 0 into s", "repeat with i = 1 to 3", "put g1[i] + numberFn(g1[i]) into g1[i]",
            "add numberFn(i) + g1[i] to s", "end repeat", "return s & \"|\" & g1[1] & g1[2] & g1[3]"), null);
        same(card, "elements and a call that changes them", "function grow\n global g1\n put 100 into g1[1]\n return \"x\"\nend grow\n"+
            body("global g1", "put [1, 2] into g1", "repeat 2", "put g1[1] & grow() & g1[1] into q", "end repeat", "return q & \"|\" & g1[1]"), null);
        same(card, "element after a call that fails", "function textOf x\n global g1\n put \"abc\" into g1\n return \"t\"\nend textOf\n"+
            body("global g1", "put [1, 2] into g1", "put g1[1] & textOf(1) + 1 into q", "return q & \"|\" & g1"), null);
        same(card, "add a call to a local", body("put 1 into s", "repeat 3", "add numberFn(2) to s", "subtract numberFn(1) from s", "multiply s by numberFn(1)", "divide s by numberFn(1)", "end repeat", "return s"), null);
        same(card, "add a call to a global it changes", "function addg\n global g2\n put 50 into g2\n return 1\nend addg\n"+
            body("global g2", "put 1 into g2", "repeat 2", "add addg() to g2", "end repeat", "return g2"), null);
        same(card, "numbers into elements", body("put [] into a", "repeat with i = 1 to 8", "put i / 3 into a[i]", "end repeat", "repeat with i = 1 to 8", "put a[i] * 3 - 0.0000001 into a[i]", "end repeat",
            "put 0 into s", "repeat with i = 1 to 8", "add a[i] to s", "end repeat", "return s & \"|\" & a[1] & \"|\" & a[8] & \"|\" & (0 - 0.0000001)"), null);
        same(card, "element numbers of a grid", body("put [[1, 2], [3, 4]] into u", "repeat 3", "repeat with y = 1 to 2", "repeat with x = 1 to 2", "put u[y][x] * 1.5 + x into u[y][x]", "end repeat", "end repeat", "end repeat",
            "return u[1][1] & \",\" & u[2][2] & \",\" & (u[1][2] < u[2][1])"), null);
        //a nearer handler of the same name, a handler edited: the call is the interpreter's again
        String loop = fns.replace("function sqi x\nreturn x * x\nend sqi\n", "")+"\n"+body("put 0 into s", "repeat with i = 1 to 4", "add sqs(i) to s", "end repeat", "return s");
        stack.setScript("function sqs x\nreturn x * x\nend sqs");
        TalkJit.setEnabled(true);
        if(!run(card, HELPERS+"\n"+loop).startsWith("30\n")) throw new AssertionError("inlined stack function");
        card.bg.setScript("function sqs x\nreturn x + 1\nend sqs");
        String nearer = run(card, HELPERS+"\n"+loop);
        card.bg.setScript("");
        stack.setScript("function sqs x\nreturn x * 10\nend sqs");
        String edited = run(card, HELPERS+"\n"+loop);
        stack.setScript("");
        if(!nearer.startsWith("14\n") || !edited.startsWith("100\n")) throw new AssertionError("inlined function overridden or edited: "+nearer+"|"+edited);
        if(!"false".equals(System.getProperty("hz.talk.jit.inline")) && (TalkJit.inlinedCalls==0 || TalkJit.inlinedRuns==0)) throw new AssertionError("no call was compiled in place or ran so");
    }

    /** What the random handlers do not reach: the things that take compiled code out of its assumptions. */
    /** put … after a local array in compiled code costs the same for each element: before, the compiled append asked for the
     *  variable's text, which encodes the whole array, so building one was quadratic (3,000 elements: 55 ms). 4x the elements
     *  must take well under 16x the time. */
    private static void appendScales(OCard card) throws Exception {
        TalkJit.setEnabled(true);
        String script = "function build n\n put [] into a\n repeat with i = 1 to n\n put 0 after a\n end repeat\n return the number of items of a\nend build\n";
        java.util.function.IntFunction<Double> time = n -> {
            try{
                run(card, script+body("return build("+n+")"));
                long best = Long.MAX_VALUE;
                for(int k=0; k<3; k++){ long t = System.nanoTime(); run(card, script+body("return build("+n+")")); best = Math.min(best, System.nanoTime()-t); }
                return best/1e6;
            }catch(Exception e){ throw new RuntimeException(e); }
        };
        double small = time.apply(4000), large = time.apply(16000);
        if(large > small*9 && large > 50) throw new AssertionError("building an array with put after is not linear: 4,000 in "+small+" ms, 16,000 in "+large+" ms");
    }

    private static void directed(OCard card, OStack stack) throws Exception {
        inlined(card, stack);
        handlerCalls(card);
        evaluationOrder(card);
        handlerScopes(card);
        constantNames(card);
        languageWordNames(card);
        shapeSets(card);
        //table chunks (TalkTable): cell and column are left to the interpreter, row is line; variables named row, col and cell
        //are still compiled as variables
        same(card, "table chunks in a loop", body("put \"a\" & tab & \"b\" & return & \"c\" & tab & \"d\" into t", "put empty into r",
            "repeat with i = 1 to 2", "put cell 2,i of t & column 1 of t & row i of t & the number of columns of t after r",
            "put i into cell 3,i of t", "end repeat", "return r & \"/\" & t"), null);
        same(card, "variables named row, col and cell", body("put 0 into s", "repeat with row = 1 to 3", "repeat with col = 1 to 2",
            "put row * col + s into s", "put col into cell", "end repeat", "end repeat", "return s & \",\" & cell & \",\" & item col of line row - 2 of (\"p,q\" & return & \"r,s\")"), "18,2,q");
        //elements of collections: v[k] and v[k1][k2] read and put where they are (TalkJit.index1/2, putIndex1/2)
        same(card, "2-D array in place", body("put [[1, 2, 3], [4, 5, 6]] into a", "put a into b", "repeat with y = 1 to 2", "repeat with x = 1 to 3",
            "put a[y][x] * 10 + y into a[y][x]", "end repeat", "end repeat", "return a[2][3] & \",\" & b[2][3] & \",\" & a[1][1] & \",\" & item 2 of a[1]"), "62,6,11,21");
        same(card, "array grows", body("put [] into a", "repeat with i = 1 to 5", "put i*i into a[i]", "end repeat", "return a[5] & a[3] & a[9] & the number of items of a"), "2595");
        same(card, "dictionary in place", body("put {name: \"x\"} into d", "repeat 3", "put d[\"name\"] & \"y\" into d[\"name\"]", "end repeat", "return the name of d"), "xyyy");
        same(card, "computed keys", body("put {a: 1} into d", "repeat with i = 1 to 2", "put i into d[i/3]", "end repeat", "put empty into r",
            "repeat for each key in d", "put key & \"|\" after r", "end repeat", "return r"), "a|0.333333|0.666667|");
        same(card, "index of an index", body("put [2, 1] into k", "put [\"p\", \"q\"] into a", "repeat with i = 1 to 2", "put a[k[i]] after r", "end repeat", "return r"), "qp");
        same(card, "computed number into an element", body("put 1/3 into r", "put [0] into a", "repeat 2", "put r into a[1]", "end repeat", "return a[1]"), "0.333333");
        same(card, "global array", body("global g1", "put [1, 2] into g1", "repeat with i = 1 to 2", "put g1[i] + 1 into g1[i]", "end repeat", "return g1[1] & g1[2]"), "23");
        //an array built one element at a time (put … after/before): the interpreter adds to the live node
        same(card, "array built by put after", body("put [] into a", "repeat with i = 1 to 50", "put i*i after a", "end repeat", "put \"x\" before a",
            "return a[1] & \",\" & a[2] & \",\" & a[51] & \",\" & the number of items of a"), null);
        same(card, "global array built by put after", body("global g2", "put [] into g2", "repeat with i = 1 to 20", "put i after g2", "end repeat",
            "return g2[20] & \",\" & g2[1]"), "20,1");
        appendScales(card);
        same(card, "element of a text", body("put \"abc\" into s", "repeat 2", "put 1 into s[1]", "end repeat", "return s"), null);
        same(card, "index of a text", body("put \"abc\" into s", "repeat 2", "get s[1]", "end repeat", "return it"), null);
        same(card, "index 0", body("put [1] into a", "repeat 2", "put 5 into a[0]", "end repeat", "return a[1]"), null);
        same(card, "element that is no array", body("put [1, 2] into a", "repeat 2", "put 3 into a[1][1]", "end repeat", "return a[1]"), null);
        same(card, "unset variable", body("repeat 2", "put z[1] into q", "end repeat", "return q"), null);
        same(card, "number becomes an array", body("put 5 into a", "repeat with i = 1 to 3", "add 1 to a", "end repeat", "put [a] into a", "repeat 2", "put a[1] + 1 into a[1]", "end repeat", "return a[1]"), "10");
        //JSON both ways (TalkJson): ArrayToJSON and JSONToArray called directly (TEXT_FUNCTIONS), the JSON of in a loop
        same(card, "ArrayToJSON in a loop", body("put [] into a", "repeat with i = 1 to 3", "put {n: i, s: \"x\" & i} after a", "end repeat",
            "repeat 2", "put ArrayToJSON(a) into j", "end repeat", "return j"), "[{\"n\":1,\"s\":\"x1\"},{\"n\":2,\"s\":\"x2\"},{\"n\":3,\"s\":\"x3\"}]");
        same(card, "JSONToArray in a loop", body("put \"[10,20,30]\" into j", "put 0 into t", "repeat with i = 1 to 3", "put JSONToArray(j) into a", "add a[i] to t", "end repeat",
            "return t"), "60");
        same(card, "the JSON of in a loop", body("put {k: [1, 2], json: 3} into d", "repeat 2", "put the JSON of d & \"|\" & the prettified json of d[\"k\"] & \"|\" after r",
            "end repeat", "return r"), null);
        same(card, "JSON errors", body("repeat 2", "put JSONToArray(\"[1,\") into a", "end repeat", "return a"), null);
        //a handler takes over a command compiled code does itself
        same(card, "handler of add", "on add x\n global gv\n put \"add:\" & x into gv\nend add\n"+body("put 1 into n", "repeat 3", "add 2 to n", "end repeat", "global gv", "return n & gv"), "1add:");
        same(card, "handler of get", "on get x\n put 5 into gv\nend get\n"+body("get 3", "return it"), "it");
        same(card, "handler of put", "on put\n global gv\n put 7 into gv\n pass put\nend put\n"+body("put 1 into n", "repeat 2", "put n+1 into n", "end repeat", "return n"), null);
        //...which comes after the code was compiled
        String script = HELPERS+"\n"+body("put 1 into n", "repeat 3", "add 2 to n", "end repeat", "return n");
        TalkJit.setEnabled(true);
        if(!run(card, script).startsWith("7\n")) throw new AssertionError("add");
        card.bg.setScript("on add x\nend add");
        if(!run(card, script).startsWith("1\n")) throw new AssertionError("a handler added later must take add over");
        card.bg.setScript("");
        if(!run(card, script).startsWith("7\n")) throw new AssertionError("add again");
        //a function of the stack before the built-in
        same(card, "function abs", "function abs x\n return 99\nend abs\n"+body("return abs(-5)+1"), "100");
        same(card, "function length", "function length x\n return 99\nend length\n"+body("return length(\"abc\") & the length of \"abc\""), "993");
        script = HELPERS+"\n"+body("return abs(-5)+1");
        if(!run(card, script).startsWith("6\n")) throw new AssertionError("abs");
        stack.setScript("function abs x\n return 99\nend abs");
        if(!run(card, script).startsWith("100\n")) throw new AssertionError("a function added later must take the call");
        stack.setScript("");
        //the script changes: nothing old runs
        if(!run(card, HELPERS+"\n"+body("return 1+1")).startsWith("2\n") || !run(card, HELPERS+"\n"+body("return 1+2")).startsWith("3\n")) throw new AssertionError("new script");
        //a script that changes itself runs on as it was until the handler ends
        same(card, "set the script", body("set the script of this card to \"function runCase\" & return & \"return 5\" & return & \"end runCase\"", "put 1 into n", "add 1 to n", "return n"), "2");
        //numberFormat in the middle of compiled code
        same(card, "numberFormat", body("put 1/3 into x", "repeat 3", "put x & \"\" into y", "add 1 to z", "set numberFormat to \"0.00\"", "put x*2 into w", "end repeat", "return x & y & w"), null);
        //the speed limit is the interpreter's
        StackSpeed.mips = 100000;
        same(card, "speed limit", body("put 0 into n", "repeat 50", "add 1 to n", "end repeat", "return n"), "50");
        StackSpeed.mips = 0;
        //a block longer than a method
        StringBuilder many = new StringBuilder();
        for(int i=0; i<700; i++) many.append(i%7==0 ? "if n mod 2 = 0 then add 2 to n\n" : "add 1 to n\n");
        same(card, "long block", body("put 0 into n", many.toString(), "return n"), null);
        same(card, "error in a long block", body("put 0 into n", many.toString(), "put \"x\"+1 into m", "return n"), null);
        same(card, "exit repeat from a long loop", body("put 0 into n", "repeat 3", many.toString(), "exit repeat", "end repeat", "return n"), null);
        //locals, globals
        same(card, "local before global", body("put 1 into gv", "global gv", "put 2 into gv", "put gv into a", "return a"), null);
        same(card, "global in a function", "function setter\n global gv\n put 4 into gv\nend setter\n"+body("global gv", "put 1 into gv", "get setter()", "return gv"), "4");
        same(card, "variable made by do", body("repeat with i = 1 to 3", "do \"put i into m\" & i", "end repeat", "return m1 & m2 & m3"), "123");
        same(card, "counter changed in the loop", body("repeat with i = 1 to 3", "put 10 into i", "put j+1 into j", "end repeat", "return i & j"), null);
        same(card, "put after unset", body("repeat 2", "put 1 after s", "end repeat", "return s & hzputaftervalue"), "111");
        same(card, "raw number", body("put 1/3 into v", "put v into w", "put w*3 into a", "put v & \"\" into b", "add 1 to v", "put (v) into c", "return a & b & c"), null);
        //calls
        same(card, "recursion", "function fact n\n if n<=1 then return 1\n return n*fact(n-1)\nend fact\n"+body("return fact(10)"), "3628800");
        same(card, "too deep", "function deep n\n return deep(n+1)\nend deep\n"+body("return deep(1)"), null);
        same(card, "a call changes what follows", "function setter\n global gv\n put 4 into gv\n return 1\nend setter\n"+body("global gv", "put 1 into gv", "put gv + setter() into a", "put (gv) + setter() into b", "return a & b"), null);
        same(card, "a variable named a", body("put 1 into a", "put 2 into an", "put 3 into no", "if a is an then put 9 into a", "if a is not no then put a + an into b", "put (a is a) into c", "put 5 is a number into d", "return a & b & c & d"), null);
        same(card, "two calls and what they change", "function setter x\n global gv\n put x into gv\n return x\nend setter\n"+body("global gv", "put 1 into gv", "put setter(2) + gv + setter(gv+1) into a", "put (gv) & setter(9) into b", "put setter(gv) & (gv) into c", "return a & b & c & gv"), null);
        //random: by its range, and the same when it is no number
        same(card, "random of one", body("return random of 1 & random(1) & the random of 1 & (random of 1 + 1)"), "1112");
        same(card, "random of nothing", body("return random(0) & random(-3) & random(empty) & random of 1.9 & random(1/3)"), "11111");
        same(card, "random of text", body("put random(\"x\") into a", "return a"), null);
        same(card, "random in range", body("put 0 into bad", "repeat 300", "put random of 6 into x", "if x < 1 or x > 6 or trunc(x) <> x then add 1 to bad", "get char (random of 5) of \"ABCDE\"", "if it is not in \"ABCDE\" or it is empty then add 1 to bad", "end repeat", "return bad"), "0");
        same(card, "functions after by are no variables", body("put 8 into n", "multiply n by random(1)", "put random of 1 into a", "put 1 + abs(2) into b", "multiply n by abs(2)", "if abs of 2 = 2 then put 5 into c", "add abs of 2 to c", "put -random of 1 into d", "return n & a & b & c"), "16137");
        same(card, "the of form next to a call", body("put 0 into t", "repeat 300", "add random(1) to t", "add random of 1 to t", "end repeat", "return t"), "600");
        same(card, "a function declared a variable below", body("repeat 300", "put abs of -2 into y", "put y + 1 into abs", "end repeat", "return y & abs"), "23");
        same(card, "a declaration counts for the lines below it", body("repeat 300", "if 1 + abs of -2 = 3 then put 1 into b", "put width of this card into w", "put 7 into abs", "put w into width", "end repeat", "return b & w"), "1512");
        same(card, "do declares nothing", body("do \"put 5 into abs\"", "repeat 300", "put abs of -2 into a", "put abs(-3) into b", "end repeat", "return a & b & abs"), "235");
        same(card, "the of form below a declaration", body("put 5 into abs", "return abs of -2"), null);
        same(card, "a call below a declaration", body("put 5 into abs", "return abs(-2)"), null);
        same(card, "a call below a parameter", "function callIt abs\n return abs(-2)\nend callIt\n"+body("return callIt(5)"), null);
        same(card, "the function below a declaration", body("put 5 into abs", "return (the abs of -2) & abs"), "25");
        same(card, "a chunk number below a declaration", body("put 2 into abs", "return char abs of \"xyz\""), "y");
        same(card, "value of a call below a declaration", body("put 5 into abs", "return value(\"abs(-2)\")"), "abs(-2)");
        same(card, "delete from an unset name", body("delete char 1 of abs", "return abs"), "bs");
        same(card, "random of a handler", "function random x\n return 7\nend random\n"+body("return random(5) & \"/\" & (random of 1)"), "7/1");
        script = HELPERS+"\n"+body("put empty into seen", "repeat 400", "get random of 6", "if it is not in seen then put it after seen", "end repeat", "return the length of seen");
        TalkJit.setEnabled(true);
        if(!run(card, script).startsWith("6\n")) throw new AssertionError("random gives all its values");
        //the clocks
        same(card, "clocks", body("put the ticks into a", "put the seconds into b", "put the milliseconds into c", "return (the ticks >= a) & (the seconds >= b) & (the secs >= b) & (the milliseconds >= c) & (a > 0)"), "truetruetruetruetrue");
        same(card, "repeat until the ticks", body("put the ticks + 2 into e", "put 0 into n", "repeat until the ticks >= e", "add 1 to n", "end repeat", "return n > 0"), "true");
        same(card, "a variable called ticks", body("put 5 into ticks", "return ticks & (the ticks > 5)"), "5true");
        same(card, "a handler called ticks", "function ticks\n return 3\nend ticks\n"+body("return (the ticks > 5) & ticks()"), "true3");
        same(card, "the ticks as text", body("put the ticks & \"\" into a", "return a is a number"), "true");
        same(card, "a call then text", "function setter\n global gv\n put \"x\" into gv\n return \"y\"\nend setter\n"+body("global gv", "put 1 into gv", "put setter(-gv) + 1 into a", "return a"), null);
        same(card, "exit to HyperCard in a function", "function leave\n exit to HyperCard\nend leave\n"+body("global gv", "put leave() into gv", "put 5 into gv", "return 1"), null);
        same(card, "exit and pass", "on h1\n exit h1\n put 1 into a\nend h1\non h2\n pass h2\nend h2\n"+body("h1", "h2", "return the result"), null);
        same(card, "params", "function p a, b\n return the paramCount & param(2) & b & the params\nend p\n"+body("return p(1, 2+3)"), null);
        same(card, "the result", "on r\n return 5\nend r\n"+body("r", "put the result into a", "put 1 into b", "put the result into c", "return a & \"/\" & c"), null);
        same(card, "a function without return", "function none\n put 1 into a\nend none\n"+body("return none() & \"!\""), "!");
        same(card, "last statement's result", "on r\n put 1 into a\nend r\n"+body("r", "return the result"), null);
        //numbers held in variables: everything that can look at them, at any moment
        same(card, "a loop that goes on compiled", body("put 0 into t", "repeat with i = 1 to 100", "add i to t", "end repeat", "repeat 100", "add 1 to t", "end repeat", "repeat with i = 10 down to 1", "add i to t", "if i = 5 then exit repeat", "end repeat", "return t & i"), "51955");
        same(card, "the bounds are read once", body("put 0 into t", "put 0 into u", "put 3 into n", "repeat with i = 1 to n", "put 1 into n", "add 1 to t", "end repeat", "put 3 into n", "repeat n times", "put 1 into n", "add 1 to u", "end repeat", "return t & u & i"), "333");
        same(card, "repeat with no counter yet", body("put 0 into t", "repeat with i = 5 to 1", "add 1 to t", "end repeat", "return i & \"/\" & t"), null);
        same(card, "the counter as text and in do", body("repeat with i = 1 to 3", "put i & \",\" after s", "do \"put i*2 into j\"", "put j after s", "end repeat", "return s"), "1,22,43,6");
        same(card, "a whole real below a numberFormat without decimals", body("repeat 3", "set numberFormat to \"00.\"",
            "put (0.5*2) & \"|\" & (3+0) & \"|\" & (1.5*2) into a", "put 0.5*2 into v", "put a & \"|\" & v into a", "set numberFormat to \"00.#\"",
            "put a & \"|\" & (0.5*2) into a", "set numberFormat to \"0.######\"", "end repeat", "return a"), "1|03|3|1|01");
        same(card, "the counter below the numberFormat", body("repeat with i = 1 to 3", "put i & \",\" after s", "if i = 1 then set numberFormat to \"000\"", "end repeat", "return s & i"), null);
        same(card, "a number seen by a called handler", "function see\n global g1\n return g1 + 1\nend see\non seen\n global g1\n add 1 to g1\nend seen\n"+body("global g1", "put 1 into g1", "repeat 3", "add 1 to g1", "put see() into a", "seen", "add 1 to g1", "end repeat", "return g1 & a"), null);
        same(card, "a number seen by do and value", body("put 1 into a", "repeat 3", "add 1 to a", "do \"add 10 to a\"", "add 1 to a", "put value(\"a*2\") into b", "end repeat", "return a & b"), null);
        same(card, "a number seen by the debugger's error", body("put 1 into a", "repeat 3", "add 1 to a", "end repeat", "put \"x\"+1 into b", "return a"), null);
        same(card, "the result after numbers", "on r\n return 5\nend r\n"+body("put 1 into a", "repeat 3", "r", "add 1 to a", "put the result into b", "r", "put the result into c", "end repeat", "return a & b & c"), null);
        same(card, "kinds", body("put 2147483647 + 1 into a", "put 26/2 into b", "put 0*-1 into c", "put -0.0 + 0 into d", "put 3000000000 - 1 into e", "put 7.0 mod 2 into f", "put -7 mod 2 into g", "put -7.5 mod 2 into h",
            "put -6 mod 2 into i", "put 1/0 into j", "put -1/0 into k", "put 0/0 into l", "return a & \"~\" & b & \"~\" & c & \"~\" & d & \"~\" & e & \"~\" & f & \"~\" & g & \"~\" & h & \"~\" & i & \"~\" & j & \"~\" & k & \"~\" & l"), null);
        same(card, "a real keeps its digits", body("put 1/3 into a", "put a into b", "put b*3 into c", "put c = 1 into d", "put b into e", "put e & \"\" into f", "put round(e*1000000000) into g", "put sqrt(a) * 1000000000 into h", "put abs(a) * 1000000000 into i", "return c & d & f & g & h & i"), null);
        same(card, "comparisons of numbers and text", body("put 0 into n", "put \"abc\" into t", "put \"\" into e", "put \"+1\" into p", "put \"1e2\" into q", "repeat 3", "if t = 5 then add 1 to n", "if t < 5 then add 1 to n", "if e = 0 then add 1 to n", "if e < 1 then add 1 to n", "if p = 1 then add 1 to n", "if q = 100 then add 1 to n", "if q + 0 = 100 then add 1 to n", "if p + 0 = 1 then add 1 to n", "end repeat", "return n"), null);
        same(card, "nearly equal", body("put 0.1 + 0.2 into a", "put 1/3*3 into b", "return (a = 0.3) & (a <> 0.3) & (a < 0.3) & (a >= 0.3) & (b = 1) & (b > 1) & (b <= 1)"), null);
        same(card, "repeat while on numbers and text", body("put 0 into n", "repeat while n < 3", "add 1 to n", "if n = 2 then put \"3\" into n", "end repeat", "put \"abc\" into t", "repeat until t = \"abc\" or t is 5", "end repeat", "return n"), "3");
        same(card, "not a boolean", body("if 1 + 1 then put 1 into a", "return a"), null);
        same(card, "not a boolean in and", body("put 5 into x", "if x > 1 and x then put 1 into a", "return a"), null);
        same(card, "a bad side of or", body("put 5 into x", "put \"t\" into t", "if x > 1 or t then put 1 into a", "return a"), null);
        same(card, "a collection in a number's place", body("put 1 into a", "repeat 3", "add 1 to a", "end repeat", "return a"), "4");
        same(card, "a real goes through variables", "function third\n put 1/3 into y\n return y\nend third\non cmd\n put 1/3 into y\n return y\nend cmd\n"+body("put third()*3 into a", "cmd", "put the result into b", "put 1/3 into c", "get c", "put it*3 into d", "put it into e", "put e*3 = 1 into f", "put third() & \"\" into g", "return a & b & d & f & g"), null);
        same(card, "return of a held number", "function plain\n put 5 into y\n add 1 to y\n return y\nend plain\nfunction tt\n put \"text\" into y\n return y\nend tt\nfunction none\n return unsetName\nend none\n"+body("return plain() & tt() & none()"), null);
        same(card, "random reads text", body("put 1/3*5 into a", "put 2.9999999 + 0 into b", "put 0 into n", "repeat 50", "if random(b) > 3 then add 1 to n", "if random(2.9999999 + 0) = 3 then put 1 into c", "if random(b) = 3 then put 1 into d", "if random(\"1.9999999\") > 1 then add 1 to n", "put random(1/0) into e", "end repeat", "return n & a"), null);
        same(card, "the last pass's result", "on r\n return 5\nend r\non h\n repeat 1\n r\n end repeat\nend h\non i\n repeat with j = 1 to 2\n r\n end repeat\nend i\n"+body("h", "put the result into a", "i", "return a & \"/\" & the result"), null);
        same(card, "round to places", body("put 0 into p", "repeat with i = 1 to 20", "put round(p + 0.07, 3) into p", "end repeat", "return p & \"~\" & round(1/3, 4) & \"~\" & round(1249.5, -1)"), "1.4~0.3333~1250");
        same(card, "functions of a number", body("put -3.7 into x", "return abs(x) & \"~\" & trunc(x) & \"~\" & round(x) & \"~\" & round(2.5) & \"~\" & round(3.5) & \"~\" & trunc(0-0.5) & \"~\" & abs(-2147483648) & \"~\" & abs(3000000000) & \"~\" & trunc(3000000000) & \"~\" & trunc(1/0) & \"~\" & trunc(0/0) & \"~\" & round(-1/0) & \"~\" & sqrt(-1) & \"~\" & max(1, 2.5) & \"~\" & min(3, 2) & \"~\" & max(-0.5, -1) & \"~\" & ln(empty) & \"~\" & exp(empty)"), null);
        //finding handlers: what the script says, each time (the values are those of the scan through all handler lines)
        same(card, "a handler spelled otherwise", "function F x\n return x*2\nend f\n"+body("return f(4)"), "8");
        same(card, "the first of two handlers", "on dup\n return 1\nend dup\non dup\n return 2\nend dup\n"+body("dup", "return the result"), "1");
        same(card, "the last on before the end", "on dup\n return 1\non dup\n return 2\nend dup\n"+body("dup", "return the result"), "2");
        same(card, "an end before the handler", "end dup\non dup\n return 1\nend dup\n"+body("dup", "return the result"), "1");
        same(card, "an end of something else", "on dup\n return 1\nend other\nend dup\nend dup\n"+body("dup", "return the result"), "1");
        same(card, "a command and a function of a name", "on both\n return 1\nend both\nfunction both\n return 2\nend both\n"+body("both", "get the result", "return it & both()"), "12");
        same(card, "a function is no command", "function only\n return 1\nend only\n"+body("only", "return the result"), null);
        same(card, "a handler is no function", "on only\n return 1\nend only\n"+body("return only()"), null);
        same(card, "handlers one after the other", "on a1\n return 1\nend a1\non a2\n return 2\nend a2\non a3\n return 3\nend a3\n"+body("repeat 3", "a1", "get the result", "a2", "put the result after it", "a3", "put the result after it", "end repeat", "return it"), "123");
        same(card, "parameters", "function p a, b, c\n return a & b & c & the paramCount & param(3) & the params\nend p\n"+body("return p(1,2)"), "122p(\"1\",\"2\")");
        same(card, "more arguments than parameters", "function p a\n return a & the paramCount & param(2)\nend p\n"+body("return p(1,2)"), "122");
        same(card, "a comma at the end", "function p a,\n return a\nend p\n"+body("return p(1,2)"), "1");
        same(card, "a comment after the parameters", "function p a, b -- first, second\n return b\nend p\n"+body("return p(1,2)"), "2");
        same(card, "quoted parameters", "function p \"a\", \"b\"\n return a & b\nend p\n"+body("return p(1,2)"), "12");
        same(card, "the same parameter twice", "function p A, a\n return a\nend p\n"+body("return p(1,2)"), "2");
        same(card, "a parameter with a mark", "function p é\n return é\nend p\n"+body("return p(1,2)"), "1");
        same(card, "a parameter that cannot be", "function p if\n return 1\nend p\n"+body("return p(1,2)"), null);
        same(card, "no parameter between commas", "function p a,,b\n return 1\nend p\n"+body("return p(1,2)"), null);
        same(card, "a parameter called it", "function p it\n put 1 into it\n return it\nend p\n"+body("return p(5)"), "1");
        same(card, "a real as an argument", "function p y\n return y*3\nend p\n"+body("return p(1/3) & \"/\" & p(p(1/9))"), "1/1");
        same(card, "the script changes in the handler", "on change\n set the script of this card to \"on change\" & return & \"return 9\" & return & \"end change\"\n return 1\nend change\n"+body("change", "get the result", "change", "return it & the result"), "19");
        for(String[] c : new String[][]{{"on f\n return 1\nend f", "1"}, {"on g\nend g\non f\n return 2\nend f", "2"}, {"on f\n return 3\nend f\non g\nend g", "3"}}){
            //the same name at another line of a new script
            if(!run(card, HELPERS+"\n"+c[0]+"\n"+body("f", "return the result")).startsWith(c[1]+"\n")) throw new AssertionError("a handler moved: "+c[1]);
        }
        //a statement that is a message
        String cmd = "on c a, b\n return a & \"/\" & b & \"/\" & the paramCount\nend c\n";
        same(card, "empty arguments", cmd+body("c 1,,2", "get the result", "c 1,", "return it & \"~\" & the result"), "1//3~1//2");
        same(card, "brackets and commas", cmd+body("c (1),max(2,3)", "return the result"), "1/3/2");
        same(card, "computed arguments", "on c a\n return a*3 & the params\nend c\n"+body("c 1/3", "return the result"), null);
        same(card, "a word that is no variable", cmd+body("c hello, world", "return the result"), null);
        same(card, "a message nobody takes", body("nothingHere 1", "return 5"), null);
        same(card, "a variable as a statement", body("put 5 into x", "x", "return the result"), null);
        same(card, "an expression as a statement", body("put 5 into x", "x + 1", "return the result"), null);
        same(card, "a handler that passes", "on c x\n global gv\n put x into gv\n pass c\nend c\n"+body("global gv", "repeat 2", "c 2", "end repeat", "return gv & the result"), null);
        same(card, "a message and held numbers", "on c\n global gv\n add 1 to gv\nend c\n"+body("global gv", "put 1 into gv", "repeat 5", "add 1 to gv", "c", "end repeat", "return gv"), "11");
        same(card, "exit to HyperCard in a command", "on c\n exit to HyperCard\nend c\n"+body("global gv", "put 1 into gv", "c", "put 2 into gv", "return 5"), null);
        same(card, "an error in a command", "on c\n put \"x\"+1 into q\nend c\n"+body("global gv", "put 1 into gv", "c", "put 2 into gv", "return 5"), null);
        same(card, "words of the language as handlers", "on number\n return 7\nend number\non version\n return 8\nend version\non empty\n return 9\nend empty\n"+body("number", "get the result", "version", "put the result after it", "empty", "return it & the result"), null);
        same(card, "a message in a one-line if", cmd+body("if 1=1 then c 1,2", "get the result", "if 1=2 then put 3 into x else c 4", "return it & \"~\" & the result"), "1/2/2~4//1");
        same(card, "a message nobody takes in a one-line if", body("if 1=1 then nothingHere 1", "return 5"), null);
        same(card, "a variable as a one-line then", body("put 5 into x", "if 1=1 then x", "return the result"), null);
        same(card, "an error in a command of a one-line if", "on c\n put \"x\"+1 into q\nend c\n"+body("global gv", "put 1 into gv", "if 1=1 then c", "put 2 into gv", "return 5"), null);
        same(card, "exit to HyperCard in a one-line if", "on c\n exit to HyperCard\nend c\n"+body("global gv", "put 1 into gv", "if 1=1 then c", "put 2 into gv", "return 5"), null);
        same(card, "held numbers and a one-line if", "on c\n global gv\n add 1 to gv\nend c\n"+body("global gv", "put 1 into gv", "repeat with i = 1 to 6", "add 1 to gv", "if i mod 2 = 0 then c else add 10 to gv", "end repeat", "return gv"), "40");
        same(card, "the case of a word in a one-line if", "on c a\n return a\nend c\n"+body("put \"Word\" into v", "if 1=1 then c v", "get the result", "if 1=1 then c Hello", "return it & the result"), null);
        //global
        same(card, "global lists", body("global g1, g2", "put 1 into g1", "put 2 into g2", "global g3,g4", "put g1+g2 into g3", "return g3"), "3");
        same(card, "global below a local", body("put 1 into g1", "add 1 to g1", "global g1", "add 1 to g1", "return g1"), null);
        same(card, "global in a loop", body("put 3 into g1", "repeat 2", "global g1", "add 1 to g1", "end repeat", "return g1"), null);
        same(card, "global that cannot be", body("global if", "return 1"), null);
        same(card, "global leaves the result", "on c\n return 5\nend c\n"+body("c", "global g1", "return the result"), "5");
        //lines
        same(card, "continuation", body("put 1 + \u00c2\n 2 into a", "if a = 3 \u00c2\n then put 7 into b", "return a & b"), null);
        same(card, "comments", body("-- nothing", "put 1 into a -- one", "", "repeat 2 -- twice", "add 1 to a", "end repeat", "return a"), "3");
        same(card, "else on the next line", body("if 1=2 then put 1 into a", "else put 2 into a", "if 1=1 then", "put 3 into b", "else", "put 4 into b", "end if", "return a & b"), "23");
        same(card, "put else", body("if 1=2 then", "put 1 into a else", "put 2 into a", "end if", "return a"), null);
        //an abort reaches a loop that has nothing but compiled code
        String loop = HELPERS+"\n"+body("put 0 into n", "repeat forever", "add 1 to n", "end repeat");
        Thread stopper = new Thread(() -> {
            try{ Thread.sleep(200); }catch(InterruptedException e){ }
            TTalk.stop = true;
        });
        stopper.start();
        long t0 = System.nanoTime();
        run1(card, loop);
        stopper.join();
        if(System.nanoTime()-t0>20_000_000_000L) throw new AssertionError("the abort took long");
        loop = HELPERS+"\n"+body("repeat forever", "end repeat");
        stopper = new Thread(() -> {
            try{ Thread.sleep(200); }catch(InterruptedException e){ }
            TTalk.stop = true;
        });
        stopper.start();
        run1(card, loop);
        stopper.join();
        TTalk.stop = false;
    }

    /** One run that is stopped from outside */
    private static void run1(OCard card, String script) throws Exception {
        TTalk.stop = false;
        TTalk.exitingToHyperCard = false;
        card.setScript(script);
        MemoryData memory = new MemoryData();
        memory.treeset = new TreeSet<String>();
        memory.nameList = new ArrayList<String>();
        memory.valueList = new ArrayList<String>();
        try{ execute.invoke(TTalk.talk, card, card, "test", "return runCase()", memory, new String[0], 1); }
        catch(java.lang.reflect.InvocationTargetException e){ /* the abort */ }
    }

    public static void main(String[] args) throws Exception {
        System.setProperty("hz.talk.jitthreshold", System.getProperty("talkjit.threshold", "1"));
        if(AOT) TalkJit.useCompiler(null); //only what was compiled ahead of time
        long seed = Long.getLong("talkjit.seed", 20261105L);
        int cases = Integer.getInteger("talkjit.cases", 4000);
        PCARD.pc = new PCARD();
        //warnings while scripts run (TalkWarnings) as the desktop has them, where a chunk past the end goes back to the
        //interpreter; the ahead-of-time code is the web player's, which looks for none
        TalkWarnings.enabled = !AOT;
        HZ.setIntl(new International("English"));
        OStack stack = new OStack(PCARD.pc);
        HZ.setStack(stack);
        OCard card = AuthoringUndoTest.setup(stack);
        stack.cdCacheList.add(card);
        stack.cardIdList.add(card.id);
        card.parent = card.bg;
        card.bg.parent = stack;
        card.bg.setScript("");
        stack.setScript("");
        Method init = TTalk.class.getDeclaredMethod("init");
        init.setAccessible(true);
        TTalk.talk = new TTalk();
        init.invoke(TTalk.talk);
        execute = TTalk.class.getDeclaredMethod("doScript", OObject.class, OObject.class, String.class, String.class, MemoryData.class, String[].class, int.class);
        execute.setAccessible(true);
        TTalk.errorDialogForTest = () -> 0;
        TTalk.lockErrorDialogs = true;

        PrintStream out = System.out, err = System.err;
        PrintStream quiet = new PrintStream(new ByteArrayOutputStream(){ @Override public void write(byte[] b, int o, int n){ reset(); } });
        TalkJitTest generator = new TalkJitTest(seed);
        int failures = 0, errors = 0, unstable = 0, numberErrors = 0;
        try{
            System.setOut(quiet);
            System.setErr(quiet);
            directed(card, stack);
            for(int n=0; n<cases && failures<5; n++){
                String body = generator.program();
                String script = HELPERS+"\nfunction runCase\n"+body+"\nend runCase";
                TalkJit.setEnabled(false);
                String expected = run(card, script);
                //a line reads differently the very first time, before TTalk's token cache has it: that is the interpreter's own
                if(expected.contains("Java heap space")) continue; //a handler that makes a giant text: when it runs out depends on the moment
                String again = run(card, script);
                if(!again.equals(expected)){
                    unstable++;
                    if(System.getProperty("talkjit.showunstable")!=null) out.println("=== the interpreter differs from itself, case "+n+"\n"+body+"\n--- first\n"+expected+"--- again\n"+again);
                    expected = again;
                }
                TalkJit.setEnabled(true);
                String actual = run(card, script);
                if(expected.contains("gerr=\n")==false) errors++;
                if(!expected.equals(actual)){
                    failures++;
                    out.println("=== case "+n+" differs (seed "+seed+")\n"+body+"\n--- interpreter\n"+expected+"--- compiled\n"+actual);
                }
            }
            for(int n=0; n<cases && failures<5; n++){
                String body = generator.numberProgram();
                String script = HELPERS+"\nfunction runCase\n"+body+"\nend runCase";
                TalkJit.setEnabled(false);
                run(card, script);
                String expected = run(card, script);
                if(expected.contains("Java heap space")) continue;
                TalkJit.setEnabled(true);
                String actual = run(card, script);
                if(expected.contains("gerr=\n")==false) numberErrors++;
                if(!expected.equals(actual)){
                    failures++;
                    out.println("=== number case "+n+" differs (seed "+seed+")\n"+body+"\n--- interpreter\n"+expected+"--- compiled\n"+actual);
                }
            }
            //the same kind of handlers with variables named like constants, which their expressions use as well
            for(int n=0; n<cases/4 && failures<5; n++){
                String body = generator.program();
                for(String[] name : CONSTANT_NAMES) body = body.replaceAll("\\b"+name[0]+"\\b", name[1]);
                String script = HELPERS+"\nfunction runCase\n"+body+"\nend runCase";
                TalkJit.setEnabled(false);
                run(card, script);
                String expected = run(card, script);
                if(expected.contains("Java heap space")) continue;
                TalkJit.setEnabled(true);
                String actual = run(card, script);
                if(!expected.equals(actual)){
                    failures++;
                    out.println("=== constant name case "+n+" differs (seed "+seed+")\n"+body+"\n--- interpreter\n"+expected+"--- compiled\n"+actual);
                }
            }
        }finally{
            System.setOut(out);
            System.setErr(err);
        }
        System.out.println("TalkJitTest"+(AOT ? " (ahead of time)" : "")+": "+cases+" random handlers, "+errors+" ended in a script error, "+cases+" of numbers, "+numberErrors+" ended in an error, "+
            (AOT ? aotTaken+" of "+aotEntries+" blocks compiled ahead of time, "+TalkJit.aotAttached+" scripts took their code, "+TalkJit.aotRefused+" refused, " : "")+
            TalkJit.compiled+" blocks compiled, "+TalkJit.failures+" not, "+TalkJit.inlinedCalls+" calls compiled in place (run "+TalkJit.inlinedRuns+" times), "+failures+" differences ("+unstable+" handlers ran differently in the interpreter alone)");
        if(AOT && (TalkJit.aotAttached==0 || TalkJit.compiled>0)) throw new AssertionError("the ahead-of-time code did not run, or the run-time compiler did");
        if(failures>0 || TalkJit.failures>0) throw new AssertionError("compiled HyperTalk differs from the interpreter");
        System.exit(0);
    }
}
