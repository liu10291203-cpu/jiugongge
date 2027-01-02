package android.widget;

public class CompoundButton {
    public interface OnCheckedChangeListener {
        void onCheckedChanged(CompoundButton view, boolean checked);
    }

    private boolean checked;
    private OnCheckedChangeListener listener;

    public void setOnCheckedChangeListener(OnCheckedChangeListener listener) { this.listener = listener; }
    public boolean isChecked() { return checked; }
    public void setChecked(boolean value) {
        if (checked == value) return;
        checked = value;
        if (listener != null) listener.onCheckedChanged(this, checked);
    }
}
