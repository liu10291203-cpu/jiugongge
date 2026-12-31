package app.jiugong.ime;

import java.util.ArrayDeque;

final class DeleteHistory {
    static final int LIMIT = 200000;
    private static final int STEPS = 20, TOTAL = 400000;
    private final ArrayDeque<Step> steps = new ArrayDeque<>();
    private int length;

    static final class Step {
        final int position;
        final String text;
        final Composition composition;
        final boolean whole;

        Step(int position, String text, Composition composition) {
            this(position, text, composition, false);
        }

        Step(int position, String text, Composition composition, boolean whole) {
            this.position = position;
            this.text = text;
            this.composition = composition;
            this.whole = whole;
        }
    }

    boolean canPush(int count) {
        int retiring = steps.size() == STEPS ? steps.getFirst().text.length() : 0;
        return count >= 0 && count <= LIMIT && length - retiring + count <= TOTAL;
    }

    void push(int position, String text, Composition composition) {
        push(position, text, composition, false);
    }

    void push(int position, String text, Composition composition, boolean whole) {
        if (!canPush(text.length())) throw new IllegalArgumentException();
        if (steps.size() == STEPS) length -= steps.removeFirst().text.length();
        steps.addLast(new Step(position, text, composition, whole));
        length += text.length();
    }

    Step peek() { return steps.peekLast(); }
    void pop() { length -= steps.removeLast().text.length(); }

    void clear() {
        steps.clear();
        length = 0;
    }
}
