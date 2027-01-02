package app.jiugong.ime;

/** The basic path takes only timings, enum codes and operation flags. */
interface LogSink {
    void updateEditor(boolean ordinary);
    boolean recording();
    void keyLatency(long milliseconds);
    void page(int mode);
    void backspace(boolean repeating);
    void longPress();
    void deleteSwipe(boolean undo);
    void candidateCalculation(long milliseconds);
    void candidates(String input, String[] words);
    void detailedKey(String key);
    void selected(int rank);
    void selectedDeleted(boolean deleted);
    boolean markProblem(long... state);
}
