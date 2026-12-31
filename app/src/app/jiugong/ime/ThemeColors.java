package app.jiugong.ime;

/** Immutable palette selected from the system night-mode flag. */
final class ThemeColors {
    final int ink, muted, accent, danger, surface, panel, alt, key, secondary, onAccent, candidateDivider, candidateStripe;
    private final int pressedKey, pressedAccent;

    private ThemeColors(int ink, int muted, int accent, int danger,
                        int surface, int panel, int alt, int key, int secondary, int onAccent,
                        int pressedKey, int pressedAccent, int candidateDivider) {
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.danger = danger;
        this.surface = surface;
        this.panel = panel;
        this.alt = alt;
        this.key = key;
        this.secondary = secondary;
        this.onAccent = onAccent;
        this.pressedKey = pressedKey;
        this.pressedAccent = pressedAccent;
        this.candidateDivider = candidateDivider;
        this.candidateStripe = key; // 展开候选的各行共用主输入键底色。
    }

    static ThemeColors forNight(boolean night) {
        return night
                ? new ThemeColors(0xffe6e8eb, 0xffaeb4be, 0xff8ab4f8, 0xfff2b8b5,
                        0xff1a1c1f, 0xff202327, 0xff33373d, 0xff26292d, 0xff253c5c, 0xff0b2a4a,
                        0xff3e4148, 0xffb4cdf7, 0xff35383d)
                : new ThemeColors(0xff1e232b, 0xff6b7480, 0xff2e6bc5, 0xffb3261e,
                        0xffeef1f5, 0xffe6eaf0, 0xffe3e8ef, 0xffffffff, 0xffebf2ff, 0xffffffff,
                        0xffc9d3e0, 0xff2c63b0, 0xffe9ecf0);
    }

    int pressed(int background) {
        return background == accent ? pressedAccent : pressedKey;
    }

    static boolean isNight(int uiModeNightMask) {
        return (uiModeNightMask & 0x30) == 0x20;
    }
}
