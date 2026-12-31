package app.jiugong.ime;

final class CalculationChecks {
    private static int count;

    private static void check(String text, int position, String expected) {
        Calculation calculation = Calculation.before(text, position);
        String actual = calculation == null ? null : calculation.equation();
        if (!java.util.Objects.equals(expected, actual))
            throw new AssertionError(text + " @" + position + ": " + actual + " != " + expected);
        System.out.println("PASS 光标前算式 " + text.replace("\n", "\\n") + " @" + position + " → " + expected);
        count++;
    }

    private static void result(String text, String expected) {
        check(text, text.length(), text + "=" + expected);
    }

    static int run() {
        count = 0;
        result("2+2", "4");
        result("2+3×4", "14");
        result("(2+3)*4", "20");
        result("2*(3+(4-1))", "12");
        result("20÷5/2", "2");
        result("9−3-2", "4");
        result("-3+5", "2");
        result("2×-3", "-6");
        result("−(2+3)", "-5");
        result("50%", "0.5");
        result("200×(10+5)%", "30");
        result("1+25%", "1.25");
        result("0.1+0.20", "0.3");
        result(".5+1.50", "2");
        result("1/3", "0.3333333333");
        result("2/3", "0.6666666667");
        result("1/3*3", "1");
        result("1/6-1/6", "0");
        result("9007199254740993+1", "9007199254740994");
        result("8-3-2", "3");
        result("12/3/2", "2");
        result("1000÷2÷2", "250");
        result("1000-50-10", "940");
        result("2026-10/2", "2021");
        for (String invalid : new String[]{"", "1/0", "1÷(2-2)", "2+", "(2+3", "2+3)", "2+3.",
                "2..5+1", "2(3+4)", "3**2", "2+%", "50%%", "()", "-3", "12345", "(42)", "2+2=4",
                "2+2 ", "2+2\n", "2+2元", "abc2+2", "Ａ2+2", "９2+2", "𝟚2+2", "abc(2+2)", "a-2+2",
                "2026-10-19", "2026/10/19", "2026−1−9", "10/19/2026", "26-10-19", "13800138000", "138-0013-8000",
                "010-12345678", "400-123-4567", "212-555-0198", "+86-138-0013-8000", "(212) 555-0198",
                "(010)-12345678", "(212)-555-0198", "010-12345678-123", "8888-1234", "86-13800138000"})
            check(invalid, invalid.length(), null);
        check("金额：2+2", 6, "2+2=4");
        check("合计1+1", 5, "1+1=2");
        check("𠀀1+1", 5, "1+1=2");
        check("é1+1", 4, null);
        check("e\u03011+1", 5, null);
        check("u\u0308\u030C1+1", 6, null);
        check("कि1+1", 5, null);
        check("９\u20DD1+1", 5, null);
        check("合计\uDB40\uDD001+1", 7, "1+1=2");
        check("\u03011+1", 50, null);
        check("合计Ａ1+1", 6, null);
        check("合计９1+1", 6, null);
        check("1+1 3+4", 7, "3+4=7");
        check("2+2", 50, null);
        check(" 2+2", 50, "2+2=4");
        check("\uDFDA2+2", 50, null);
        String overlong = "1+".repeat(Calculation.LIMIT / 2) + "1";
        check(overlong, overlong.length(), null);
        return count;
    }
}
