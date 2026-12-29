package app.jiugong.ime;

final class Rime {
    static { System.loadLibrary("jiugong"); }
    private Rime() {}
    static synchronized native boolean open(String folder, boolean deploy);
    static synchronized native String[] lookup(String input);
    static synchronized native void closeSession();
}
