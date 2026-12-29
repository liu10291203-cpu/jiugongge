package app.jiugong.ime;

enum GuideStatus {
    DISABLED("未启用"), ENABLED("已启用，未选中"), CURRENT("使用中");

    final String label;
    GuideStatus(String label) { this.label = label; }

    static GuideStatus of(String enabledId, String selectedId) {
        if (enabledId == null) return DISABLED;
        return enabledId.equals(selectedId) ? CURRENT : ENABLED;
    }

    boolean enableStep() { return this == DISABLED; }
    boolean switchStep() { return this != CURRENT; }
}
