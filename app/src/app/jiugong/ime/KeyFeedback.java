package app.jiugong.ime;

final class KeyFeedback {
    static final int STEP = 5;
    private long lastPress = -50;

    static int duration(int strength, boolean adjustable) {
        if (strength <= 0) return 0;
        float fraction = Math.min(100, strength) / 100f;
        return adjustable ? 10 + Math.round(14 * fraction) : 12 + Math.round(20 * fraction);
    }

    static int amplitude(int strength) {
        if (strength <= 0) return 0;
        double fraction = Math.min(100, strength) / 100.0;
        return Math.max(1, Math.min(255, (int) Math.round(30 + 225 * Math.pow(fraction, 1.6))));
    }

    boolean allowPress(long now) {
        if (now - lastPress < 50) return false;
        lastPress = now;
        return true;
    }

    static final class Preview {
        private long lastTime = -80;
        private int current, played;

        boolean change(int strength, long now) {
            if (current == strength) return false;
            current = strength;
            if (strength == 0 || now - lastTime < 80) return false;
            played = strength;
            lastTime = now;
            return true;
        }

        boolean finish(long now) {
            boolean pending = current > 0 && current != played;
            if (pending) lastTime = now;
            current = played = 0;
            return pending;
        }
    }
}
