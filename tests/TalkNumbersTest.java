import java.util.*;

/** Arrays of numbers (TalkNumbers, LiveNode's numbers form): an element's text is the interpreter's (the numberFormat's text
 *  of a computed number), the text and object of every element stay what was stored, and the array reads as before. */
public class TalkNumbersTest {
    static int checks;
    static void check(boolean ok, String text) { checks++; if (!ok) throw new AssertionError(text); }

    /** What applyNumberFormat makes of a computed number under the default numberFormat */
    static String slow(double d) { return TTalk.applyNumberFormat(TTalk.formatRawNumber(d)); }

    public static void main(String[] args) throws Exception {
        Platform.set(new PortablePlatform());
        TTalk.numFormat = TTalk.DEFAULT_NUMBER_FORMAT_INSTANCE; TTalk.numberFormatPattern = TTalk.DEFAULT_NUMBER_FORMAT;
        // the element text of a number
        double[] fixed = {0, -0.0, 1, -1, 0.5, -0.5, 1.0 / 3, -1.0 / 3, 2.9999999, -2.9999999, 1e-7, -1e-7, 0.0000005, 0.0000015, 123456.789012,
            1099510.999999, 2147483647, -2147483647, 1e14 + 0.5, 3e20, 0.1 + 0.2, 1.25, 1099511.5, 12.0000005, -0.000001};
        for (int m = -300; m <= 300; m++) { double d = (2 * m + 1) / 128.0 / (1 << (m & 7)); check(TalkNumbers.text(d).equals(slow(d)), "exact tie " + d); } // binary ties of the 6th decimal
        for (double d : fixed) check(TalkNumbers.text(d).equals(slow(d)), "text of " + d + ": " + TalkNumbers.text(d) + " vs " + slow(d));
        Random r = new Random(3);
        for (int k = 0; k < 200000; k++) {
            double d;
            switch (k % 5) {
                case 0: d = (r.nextDouble() - 0.5) * 2e6; break;
                case 1: d = (r.nextDouble() - 0.5) * 20; break;
                case 2: d = r.nextInt(2000001) / 1e6 - 1; break; // 6 decimals exactly
                case 3: d = (r.nextInt(20000000) + 0.5) / 1e7; break; // near ties of the 6th decimal
                default: d = Math.scalb(r.nextDouble() - 0.5, r.nextInt(60) - 30); break;
            }
            String t = TalkNumbers.text(d);
            check(t.equals(slow(d)), "text of " + d + ": " + t + " vs " + slow(d));
            double back = TalkNumbers.number(t);
            if (back == back) check(TalkNumbers.text(back).equals(t), "the element text " + t + " reads back as " + back);
        }
        // right next to ties of the 6th decimal: within a few ulps either side
        for (int k = 0; k < 20000; k++) {
            double t = (r.nextInt(2000000000) - 1000000000 + 0.5) / 1e6 / (1 << r.nextInt(10));
            double d = t + Math.ulp(t) * (r.nextInt(101) - 50);
            check(TalkNumbers.text(d).equals(slow(d)), "near a tie " + d + ": " + TalkNumbers.text(d) + " vs " + slow(d));
        }
        // which texts are numbers' element texts
        String[] yes = {"0", "7", "-3", "0.5", "-.5", "0.333333", "2147483647", "-0", "12.25", "1099510.5"};
        String[] no = {"", "007", "+3", "3.0", " 5", "5 ", "1e3", "-0.5", ".5", "0.3333333", "2147483648", "abc", "1,2", "0x10", "NaN", "INF"};
        for (String s : yes) check(TalkNumbers.number(s) == TalkNumbers.number(s), s + " should be an element text of a number");
        for (String s : no) check(TalkNumbers.number(s) != TalkNumbers.number(s), "'" + s + "' should be no element text of a number");

        // LiveNode: a 1-D array as numbers, then changed by the interpreter
        ArrayList<String> items = new ArrayList<>();
        String literal = "7".intern();
        for (int i = 0; i < 6; i++) items.add(TalkNumbers.text(i * 1.25 - 2));
        LiveNode node = LiveNode.decode(TalkCollection.encodeArray(items));
        node.put("3", literal); // the interpreter's put of the literal 7: the object itself
        String text = node.encode();
        TalkNumbers.Grid g = node.numVector();
        check(g != null && g.plain() && g.w == 6 && g.h == 1, "a 1-D array of numbers");
        check(node.encode() == text, "the text stays while nothing changes");
        check(node.get("3") == literal, "an element is the very string that was stored");
        node.put("2", "3.0"); // no element text of a number: kept as text
        check(!g.plain() && node.get("2").equals("3.0"), "an override");
        node.put("2", "4");
        check(g.plain() && node.get("2").equals("4"), "an override gone");
        node.put("8", "1"); // grows: no grid any more, the same elements
        check(node.get("7").isEmpty() && node.get("8").equals("1") && node.get("3") == literal && node.size() == 8, "grown");
        check(node.numVector() == null || node.numVector().w == 8, "grown array");
        // the decoded text again (an array passed to a handler): numbers right away, the same text
        LiveNode again = LiveNode.decode(text);
        LiveNode fresh = LiveNode.decode(text);
        check(again.encode().equals(text) && fresh.get("3").equals("7") && fresh.numVector() != null, "decoded again");
        // a 2-D array of rows
        ArrayList<String> rows = new ArrayList<>();
        for (int y = 0; y < 4; y++) {
            ArrayList<String> row = new ArrayList<>();
            for (int x = 0; x < 5; x++) row.add(TalkNumbers.text((x - y) / 3.0));
            rows.add(TalkCollection.encodeArray(row));
        }
        String grid = TalkCollection.encodeArray(rows);
        LiveNode m = LiveNode.decode(grid);
        TalkNumbers.Grid mg = m.numGrid();
        check(mg != null && mg.w == 5 && mg.h == 4 && m.encode() == grid, "a 2-D array of numbers");
        check(m.child("2").get("3").equals(TalkNumbers.text(1 / 3.0)), "an element of a row");
        m.child("2").put("3", "1.5");
        m.touch();
        check(m.child("2").get("3").equals("1.5") && !m.encode().equals(grid), "a changed element");
        m.put("1", "x"); // a row replaced: no grid any more
        check(m.numGrid() == null && m.get("1").equals("x") && m.child("2").get("3").equals("1.5"), "a row replaced");
        System.out.println("TalkNumbersTest: " + checks + " checks");
    }
}
