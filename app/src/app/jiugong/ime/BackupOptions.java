package app.jiugong.ime;

import android.widget.CompoundButton;
import java.util.ArrayList;

final class BackupOptions {
    boolean includeClips;
    private boolean includeMemory = true;

    void bindMemory(CompoundButton toggle) {
        toggle.setChecked(includeMemory);
        toggle.setOnCheckedChangeListener((view, checked) -> includeMemory = checked);
    }

    void apply(BackupData snapshot) {
        if (!includeMemory && snapshot.evolution != null) snapshot.evolution.memory = new PersonalMemory();
        if (!includeClips) snapshot.clips = null;
        else if (snapshot.clips == null) snapshot.clips = new ArrayList<>();
    }
}
