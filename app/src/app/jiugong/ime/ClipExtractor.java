package app.jiugong.ime;

import java.util.ArrayList;
import java.util.BitSet;
import java.util.Collections;
import java.util.LinkedHashSet;
import java.util.List;
import java.util.Set;
import java.util.TreeMap;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/** Rules for a single clipboard entry. No clipboard reads, storage or logging here. */
final class ClipExtractor {
    private static final String VERIFY = "(?:验证码|校验码|动态(?:密码|口令|码)|短信码|登录码|安全码|认证码|一次性密码"
            + "|(?<![a-z])(?:otp|passcode|(?:verification|security|login|one[- ]time) +code|code)(?![a-z]))";
    private static final String PICKUP = "(?:取件(?:码|号)|取货码|提货码|取包码|取餐码|提取码|取快递码)";
    private static final String SEP = "[\\s　:：=，,、#【「（(\\[“\\\"'】]{0,8}";
    private static final String IS = SEP + "(?:是|为|is|号)?" + SEP;
    private static final String LEFT = "(?<![a-z0-9])", RIGHT = "(?![a-z0-9])";
    private static final String OTP = "([a-z0-9]{4,8})" + RIGHT;
    private static final String PICK = "([a-z0-9]{1,10}(?:[-－][a-z0-9]{1,10}){0,3})" + RIGHT;
    private static final Pattern SENSITIVE = pattern(VERIFY);
    private static final Pattern BARE_CODE = pattern("^\\s*([0-9]{4,8})\\s*$");
    private static final Pattern LINK = pattern(LEFT + "((?:https?://|www\\.)[a-z0-9\\[\\u3400-\\u9fff]"
            + "[a-z0-9._~:/?#\\[\\]@!$&'()*+,;=%\\u3400-\\u9fff-]*)");
    private static final Pattern TRACKING = pattern("(?:快递单号|快递号|物流单号|物流编号|运单号|运单编号|包裹单号|单号)"
            + IS + "([a-z0-9][a-z0-9-]{6,30}[a-z0-9])" + RIGHT);
    private static final Pattern CARRIER = pattern(LEFT + "((?:sf|yt|jdv?|zto|sto|yto|ems|jt|lp|yd)[0-9]{8,20})" + RIGHT);
    private static final Pattern PHONE = pattern(LEFT + "((?:\\+?86[ -]?)?1[3-9][0-9][ -]?[0-9]{4}[ -]?[0-9]{4})" + RIGHT);
    private static final Pattern CODE_AFTER = pattern(VERIFY + IS + OTP);
    // Do not cross a comma to bind the tail of a phone number to the next field.
    private static final String BEFORE = "[\\s　]{0,6}(?:is +your +|(?:是|为)?(?:您|你)?的?)";
    private static final Pattern CODE_BEFORE = pattern(LEFT + OTP + BEFORE + VERIFY);
    private static final Pattern PICK_AFTER = pattern(PICKUP + IS + PICK);
    private static final Pattern PICK_BEFORE = pattern(LEFT + PICK + BEFORE + "(?:取件|取货|提货|取餐)(?!码|号)");
    private static final Pattern PICK_NOTICE = pattern("凭" + SEP + PICK + "[^，。；,;\\n]{0,24}(?:取件|取货|提货|取餐)");
    private static final Pattern DIGIT = Pattern.compile("[0-9]");

    private static Pattern pattern(String regex) { return Pattern.compile(regex, Pattern.CASE_INSENSITIVE); }

    static boolean sensitive(String text) {
        return BARE_CODE.matcher(text).matches() || SENSITIVE.matcher(text).find();
    }

    static final class Result {
        final String kind, value;
        Result(String kind, String value) { this.kind = kind; this.value = value; }
    }

    private final TreeMap<Integer, Result> byPosition = new TreeMap<>();
    private final BitSet occupied = new BitSet();

    static List<Result> extract(String text) {
        ClipExtractor scan = new ClipExtractor();
        // A number in a URL or waybill is not a separate phone number.
        scan.find(text, "链接", LINK);
        scan.find(text, "快递单号", TRACKING, CARRIER);
        scan.find(text, "取件码", PICK_AFTER);
        scan.find(text, "手机号", PHONE);
        scan.find(text, "验证码", CODE_AFTER, CODE_BEFORE, BARE_CODE);
        scan.find(text, "取件码", PICK_BEFORE, PICK_NOTICE);
        List<Result> results = new ArrayList<>();
        Set<String> seen = new LinkedHashSet<>();
        for (Result result : scan.byPosition.values()) if (seen.add(result.value)) results.add(result);
        return Collections.unmodifiableList(results);
    }

    private void find(String text, String kind, Pattern... rules) {
        for (Pattern rule : rules) {
            Matcher matcher = rule.matcher(text);
            while (matcher.find()) {
                int start = matcher.start(1), end = matcher.end(1);
                int taken = occupied.nextSetBit(start);
                if (taken >= 0 && taken < end) continue;
                if (rule == LINK) {
                    while (end > start && ".,;:!?'\"".indexOf(text.charAt(end - 1)) >= 0) end--;
                    if (end > start && text.charAt(end - 1) == ')' && text.substring(start, end).indexOf('(') < 0) end--;
                }
                String value = text.substring(start, end);
                if (rule == PHONE) value = value.replace(" ", "").replace("-", "");
                else if (rule != LINK && (value.length() < 2 || !DIGIT.matcher(value).find())) continue;
                occupied.set(start, end);
                byPosition.put(start, new Result(kind, value));
            }
        }
    }
}
