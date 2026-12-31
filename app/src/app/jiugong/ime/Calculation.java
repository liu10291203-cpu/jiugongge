package app.jiugong.ime;

import java.math.BigDecimal;
import java.math.RoundingMode;
import java.util.ArrayList;
import java.util.Calendar;
import java.util.GregorianCalendar;
import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

final class Calculation {
    static final int LIMIT = 128;
    private static final Pattern MONTH_DAY = Pattern.compile("([0-9]{1,2})[-/]([0-9]{1,2})");
    private static final Pattern DATE = Pattern.compile("([0-9]{1,4})([-/])([0-9]{1,2})\\2([0-9]{1,4})");
    private static final Pattern PHONE = Pattern.compile(
            "(?:[0-9]{1,3}-)?(?:(?:[0-9]{2,4}|\\([0-9]{2,4}\\))-(?:[0-9]{7,8}|[0-9]{3,4}-[0-9]{3,4})"
                    + "|[0-9]{3,4}-[0-9]{4}|86-1[0-9]{10})(?:-[0-9]{1,6})?");
    static final class Choice {
        final String text, action;
        final boolean append;

        Choice(String text, String action, boolean append) {
            this.text = text;
            this.action = action;
            this.append = append;
        }
    }

    final String expression, result;
    final List<Choice> choices = new ArrayList<>(4);

    private Calculation(String expression, String result, long now, long generation) {
        this.expression = expression;
        this.result = result;
        addDates(now, generation);
        // A delayed click must not target a later occurrence of the same expression.
        String target = generation + "/" + expression;
        choices.add(new Choice(result, "计算/替换/" + target, false));
        choices.add(new Choice(equation(), "计算/追加/" + target, true));
    }

    String equation() { return expression + "=" + result; }

    private void addDates(long now, long generation) {
        Matcher match = MONTH_DAY.matcher(expression);
        if (!match.matches()) return;
        int month = Integer.parseInt(match.group(1)), day = Integer.parseInt(match.group(2));
        if (month < 1 || month > 12 || day < 1) return;
        GregorianCalendar calendar = new GregorianCalendar();
        calendar.setTimeInMillis(now);
        int year = calendar.get(Calendar.YEAR);
        calendar.set(year, month - 1, 1);
        if (day > calendar.getActualMaximum(Calendar.DAY_OF_MONTH)) return;
        String date = month + "月" + day + "日";
        String full = year + "年" + date;
        String prefix = "计算/日期/" + generation + "/";
        choices.add(new Choice(date, prefix + date, false));
        choices.add(new Choice(full, prefix + full, false));
    }

    Choice choice(String action) {
        for (Choice choice : choices) if (choice.action.equals(action)) return choice;
        return null;
    }

    private static boolean digit(char symbol) { return symbol >= '0' && symbol <= '9'; }

    static boolean canEnd(char symbol) { return digit(symbol) || symbol == ')' || symbol == '%'; }

    private static boolean symbol(char value) {
        return digit(value) || "+-−×÷/*().%".indexOf(value) >= 0;
    }

    private static boolean date(String expression) {
        Matcher match = DATE.matcher(expression);
        if (!match.matches()) return false;
        String first = match.group(1), middle = match.group(3), last = match.group(4);
        int month = Integer.parseInt(middle);
        if (last.length() == 4 && first.length() <= 2) {
            int day = Integer.parseInt(first);
            return day > 0 && month > 0 && Math.max(day, month) <= 31 && Math.min(day, month) <= 12;
        }
        boolean yearFirst = first.length() == 4 || (first.length() == 2 && middle.length() == 2 && last.length() == 2);
        int day = Integer.parseInt(last);
        return yearFirst && last.length() <= 2 && month >= 1 && month <= 12 && day >= 1 && day <= 31;
    }

    static String expressionBefore(CharSequence text, int position) {
        if (text == null || text.length() == 0 || position < text.length()) return null;
        int end = text.length();
        if (!canEnd(text.charAt(end - 1))) return null;
        int start = end;
        while (start > 0 && symbol(text.charAt(start - 1))) {
            start--;
            if (end - start > LIMIT) return null;
        }
        // Check the base character behind any combining marks without moving the expression start.
        int before = start;
        while (before > 0) {
            int boundary = Character.codePointBefore(text, before);
            int type = Character.getType(boundary);
            if (type == Character.NON_SPACING_MARK || type == Character.COMBINING_SPACING_MARK
                    || type == Character.ENCLOSING_MARK) {
                before -= Character.charCount(boundary);
                continue;
            }
            if (type == Character.SURROGATE) return null;
            if (Character.isLetterOrDigit(boundary)
                    && Character.UnicodeScript.of(boundary) != Character.UnicodeScript.HAN) return null;
            break;
        }
        if (before == 0 && end < position) return null;
        return text.subSequence(start, end).toString();
    }

    static Calculation before(CharSequence text, int position) {
        return before(text, position, System.currentTimeMillis(), 0);
    }

    static Calculation before(CharSequence text, int position, long now, long generation) {
        String expression = expressionBefore(text, position);
        if (expression == null) return null;
        String normalized = expression.replace('−', '-');
        if (date(normalized) || PHONE.matcher(normalized).matches()) return null;
        try {
            Parser parser = new Parser(normalized.replace('×', '*').replace('÷', '/'));
            Value value = parser.sum();
            if (!parser.operated || parser.index != normalized.length()) return null;
            return new Calculation(expression, value.format(), now, generation);
        } catch (IllegalArgumentException invalid) {
            return null;
        }
    }

    private static final class Value {
        final BigDecimal numerator, denominator;

        Value(BigDecimal numerator, BigDecimal denominator) {
            if (denominator.signum() == 0) throw new IllegalArgumentException();
            this.numerator = numerator;
            this.denominator = denominator;
        }

        String format() {
            BigDecimal number;
            try {
                number = numerator.divide(denominator);
            } catch (ArithmeticException repeating) {
                number = numerator.divide(denominator, 10, RoundingMode.HALF_UP);
            }
            return number.stripTrailingZeros().toPlainString();
        }
    }

    private static final class Parser {
        final String text;
        int index;
        boolean operated;

        Parser(String text) { this.text = text; }

        boolean take(char symbol) {
            if (index == text.length() || text.charAt(index) != symbol) return false;
            index++;
            return true;
        }

        Value sum() {
            Value left = product();
            while (take('+') || take('-')) {
                operated = true;
                boolean add = text.charAt(index - 1) == '+';
                Value right = product();
                BigDecimal first = left.numerator.multiply(right.denominator);
                BigDecimal second = right.numerator.multiply(left.denominator);
                left = new Value(add ? first.add(second) : first.subtract(second),
                        left.denominator.multiply(right.denominator));
            }
            return left;
        }

        Value product() {
            Value left = factor();
            while (take('*') || take('/')) {
                operated = true;
                boolean multiply = text.charAt(index - 1) == '*';
                Value right = factor();
                left = new Value(left.numerator.multiply(multiply ? right.numerator : right.denominator),
                        left.denominator.multiply(multiply ? right.denominator : right.numerator));
            }
            return left;
        }

        Value factor() {
            boolean negative = take('-');
            Value value;
            if (take('(')) {
                value = sum();
                if (!take(')')) throw new IllegalArgumentException();
            } else {
                int start = index;
                digits();
                if (take('.') && !digits()) throw new IllegalArgumentException();
                if (start == index) throw new IllegalArgumentException();
                value = new Value(new BigDecimal(text.substring(start, index)), BigDecimal.ONE);
            }
            BigDecimal numerator = negative ? value.numerator.negate() : value.numerator;
            if (take('%')) {
                operated = true;
                numerator = numerator.movePointLeft(2);
            }
            return new Value(numerator, value.denominator);
        }

        boolean digits() {
            int start = index;
            while (index < text.length() && digit(text.charAt(index))) index++;
            return start != index;
        }
    }
}
