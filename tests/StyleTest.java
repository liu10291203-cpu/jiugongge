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
        check(light.ink == 0xff1e232b && light.muted == 0xff6b7480
                && light.accent == 0xff2e6bc5 && light.onAccent == 0xffffffff
                && light.surface == 0xffeef1f5 && light.panel == 0xffe6eaf0
                && light.alt == 0xffe3e8ef && light.key == 0xffffffff
                && light.secondary == 0xffebf2ff && light.danger == 0xffb3261e
                && light.pressed(light.key) == 0xffc9d3e0 && light.pressed(light.accent) == 0xff2c63b0
                && light.pressed(light.alt) == light.pressed(light.key), "方案 A 浅色键盘、设置和按下色");
        check(dark.ink == 0xffe6e8eb && dark.muted == 0xffaeb4be
                && dark.accent == 0xff8ab4f8 && dark.onAccent == 0xff0b2a4a
                && dark.surface == 0xff1a1c1f && dark.panel == 0xff202327
                && dark.alt == 0xff33373d && dark.key == 0xff26292d
                && dark.secondary == 0xff253c5c && dark.danger == 0xfff2b8b5
                && dark.pressed(dark.key) == 0xff3e4148 && dark.pressed(dark.accent) == 0xffb4cdf7
                && dark.pressed(dark.alt) == dark.pressed(dark.key), "方案 A 深色键盘、设置和按下色");
        for (ThemeColors colors : new ThemeColors[]{light, dark}) {
            String mode = colors == dark ? "深色" : "浅色";
            check(legible(colors.ink, colors.alt) && legible(colors.muted, colors.key)
                    && contrast(colors.muted, colors.alt) >= 3 && contrast(colors.muted, colors.panel) >= 3
                    && legible(colors.ink, colors.panel), mode + "字母、角标、功能键与候选文字对比度");
            check(legible(colors.onAccent, colors.accent) && legible(colors.onAccent, colors.pressed(colors.accent))
                    && legible(colors.accent, colors.secondary) && legible(colors.danger, colors.surface),
                    mode + "强调键、按压态、次级按钮和警告文字对比度至少 4.5 倍");
            check(colors.candidateStripe == colors.key && legible(colors.accent, colors.key),
                    mode + "展开候选各行与主输入键同色，首选文字可辨");
            check(colors.key != colors.alt && colors.alt != colors.accent && colors.key != colors.accent
                    && contrast(colors.accent, colors.alt) >= 3,
                    mode + "主键、功能键、回车底色互异，锁定音节和当前分类在功能底色上可辨");
        }
        check(luminance(light.alt) < luminance(light.key) && luminance(dark.surface) < luminance(dark.key)
                && luminance(dark.key) < luminance(dark.alt), "日夜功能键采用表中各自的明度层次");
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
        check(light.candidateDivider == 0xffe9ecf0 && lightLine > 1.1 && lightLine < 1.2,
                "浅色候选分割线为淡灰，与白底有轻微反差");
        check(dark.candidateDivider == 0xff35383d && darkLine > 1.1 && darkLine < 1.3,
                "深色候选分割线亮于键底且保持低反差");
        check(contrast(light.pressed(0), light.key) > 1.4 && contrast(dark.pressed(0), dark.key) > 1.4
                && light.pressed(0) != light.candidateDivider && dark.pressed(0) != dark.candidateDivider,
                "两套候选按压底色均区别于键底和分割线");
        System.out.println("StyleTest passed=" + count);
    }
}
