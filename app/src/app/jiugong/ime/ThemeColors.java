package app.jiugong.ime;

/** Immutable palette selected from the system night-mode flag. */
final class ThemeColors {
    final int ink, muted, accent, surface, panel, alt, key, secondary, onAccent, candidateDivider, candidateStripe;
    private final int pressedKey, pressedAccent;

    private ThemeColors(int ink, int muted, int accent,
                        int surface, int panel, int alt, int key, int secondary, int onAccent,
                        int pressedKey, int pressedAccent, int candidateDivider, int candidateStripe) {
        this.ink = ink;
        this.muted = muted;
        this.accent = accent;
        this.surface = surface;
        this.panel = panel;
        this.alt = alt;
        this.key = key;
        this.secondary = secondary;
        this.onAccent = onAccent;
        this.pressedKey = pressedKey;
        this.pressedAccent = pressedAccent;
        this.candidateDivider = candidateDivider;
        this.candidateStripe = candidateStripe;
    }

    static ThemeColors forNight(boolean night) {
        return night
                ? new ThemeColors(0xffe8f1f1, 0xffb4c5c7, 0xff66d9c8,
                        0xff121a1c, 0xff1d2a2d, 0xff354447, 0xff263538, 0xff264b47, 0xff102523,
                        0xff364f52, 0xff42b2a3, 0xff344447, 0xff2b3a3d)
                : new ThemeColors(0xff172d31, 0xff52676e, 0xff006d63,
                        0xfff4f7f7, 0xffe2e9eb, 0xffccd9dc, 0xffffffff, 0xffd9eee9, 0xffffffff,
                        0xffafdfd9, 0xff004e46, 0xffeef0f2, 0xfff7f8fa);
    }

    int pressed(int background) {
        return background == accent ? pressedAccent : pressedKey;
    }

    static boolean isNight(int uiModeNightMask) {
        return (uiModeNightMask & 0x30) == 0x20;
    }
}
