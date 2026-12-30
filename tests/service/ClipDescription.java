package android.content;

import android.os.PersistableBundle;

public final class ClipDescription {
    public static final String EXTRA_IS_SENSITIVE = "android.content.extra.IS_SENSITIVE";
    private PersistableBundle extras;
    ClipDescription(boolean sensitive) {
        if (sensitive) {
            extras = new PersistableBundle();
            extras.putBoolean(EXTRA_IS_SENSITIVE, true);
        }
    }
    public void setExtras(PersistableBundle extras) { this.extras = extras; }
    public PersistableBundle getExtras() { return extras; }
}
