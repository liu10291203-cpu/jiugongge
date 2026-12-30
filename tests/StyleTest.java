package app.jiugong.ime;

public final class StyleTest {
    static int count;
    static void check(boolean ok, String name) {
        if (!ok) throw new AssertionError(name);
        count++;
        System.out.println("PASS " + name);
    }
    private static double linear(int channel) {
        double s = (channel & 255) / 255.0;
        return s <= 0.04045 ? s / 12.92 : Math.pow((s + 0.055) / 1.055, 2.4);
    }
    private static double luminance(int rgb) {
        return 0.2126 * linear(rgb >> 16) + 0.7152 * linear(rgb >> 8) + 0.0722 * linear(rgb);
    }
    private static double contrast(int fg, int bg) {
        double a = luminance(fg), b = luminance(bg);
        return (Math.max(a, b) + 0.05) / (Math.min(a, b) + 0.05);
    }
    private static boolean legible(int fg, int bg) { return contrast(fg, bg) >= 4.5; }
    public static void main(String[] args) {
        ThemeColors light = ThemeColors.forNight(false);
        ThemeColors dark = ThemeColors.forNight(true);
        check(legible(light.accent, light.key) && legible(dark.accent, dark.key)
                && legible(light.ink, light.key) && legible(dark.ink, dark.key),
                "深浅色剪贴板卡片上三角、文字与置顶圆点的对比度均至少 4.5:1");
        check(light.ink == 0xff172d31 && light.muted == 0xff52676e
                && light.accent == 0xff006d63 && legible(light.ink, light.alt)
                && light.surface == 0xfff4f7f7 && light.panel == 0xffe2e9eb
                && light.alt == 0xffccd9dc && light.key == 0xffffffff
                && light.secondary == 0xffd9eee9 && light.onAccent == 0xffffffff
                && light.pressed(light.key) == 0xffafdfd9 && light.pressed(light.accent) == 0xff004e46
                && light.pressed(light.alt) == light.pressed(light.key),
                "浅色功能键和输入键分层且按下色一致");
        check(dark.ink != light.ink && dark.surface != light.surface
                && dark.panel != light.panel && dark.key != light.key
                && dark.alt != dark.key && dark.accent == 0xff66d9c8
                && dark.onAccent == 0xff102523,
                "夜间标志返回深色配色");
        check(luminance(light.alt) < luminance(light.key) && luminance(dark.surface) < luminance(dark.key)
                && legible(light.ink, light.alt) && legible(light.muted, light.key)
                && legible(dark.ink, dark.surface) && legible(dark.muted, dark.key),
                "英文功能键日夜均深于普通键，功能主文字和字母角标反差至少 4.5 倍");
        check(ThemeColors.isNight(0x20) && ThemeColors.isNight(0x23)
                && !ThemeColors.isNight(0x11) && !ThemeColors.isNight(0),
                "夜间模式掩码判定");
        check(legible(dark.ink, dark.key) && legible(dark.ink, dark.alt)
                && legible(dark.muted, dark.key) && legible(dark.accent, dark.key)
                && legible(dark.onAccent, dark.accent) && legible(dark.accent, dark.secondary)
                && legible(light.muted, light.key), "文字、工具图标、候选高亮与键面反差至少 4.5 倍");
        check(legible(dark.muted, dark.pressed(dark.key)) && legible(dark.accent, dark.pressed(0))
                && legible(dark.onAccent, dark.pressed(dark.accent))
                && legible(dark.ink, dark.pressed(dark.alt)), "深色按压态反差至少 4.5 倍");
        double lightLine = contrast(light.candidateDivider, light.key);
        double darkLine = contrast(dark.candidateDivider, dark.key);
        check(light.candidateDivider == 0xffeef0f2 && lightLine > 1.1 && lightLine < 1.2,
                "浅色候选分割线为淡灰，与白底有轻微反差");
        check(dark.candidateDivider == 0xff344447 && darkLine > 1.1 && darkLine < 1.3,
                "深色候选分割线亮于键底且保持低反差");
        check(light.candidateStripe == 0xfff7f8fa && dark.candidateStripe == 0xff2b3a3d
                && contrast(light.candidateStripe, light.key) < lightLine
                && contrast(dark.candidateStripe, dark.key) < darkLine
                && legible(light.accent, light.candidateStripe) && legible(dark.accent, dark.candidateStripe),
                "浅深交替行比线更淡，首选高亮可辨");
        check(contrast(light.pressed(0), light.key) > 1.4 && contrast(dark.pressed(0), dark.key) > 1.4
                && light.pressed(0) != light.candidateDivider && dark.pressed(0) != dark.candidateDivider,
                "两套候选按压底色均区别于键底和分割线");
        System.out.println("StyleTest passed=" + count);
    }
}
