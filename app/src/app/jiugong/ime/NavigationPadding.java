package app.jiugong.ime;

/** Resolves the bottom space reserved for the system navigation area. */
final class NavigationPadding {
    private NavigationPadding() {}

    static int resolveBottom(int windowInsetBottom, int resourceHeight) {
        return windowInsetBottom >= 0 ? windowInsetBottom : Math.max(resourceHeight, 0);
    }
}
