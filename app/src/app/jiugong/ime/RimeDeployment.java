package app.jiugong.ime;

import java.io.*;

/** Only the rebuildable files under noBackupFilesDir/rime-1. */
final class RimeDeployment {
    // Increment this ASCII identifier whenever APK assets/rime changes, independently of versionCode.
    private static final String ASSET_VERSION = "rime-assets-3";
    private static final String[] OUTPUTS = {"default.yaml", "jiugong.schema.yaml",
            "jiugong.prism.bin", "pinyin_simp.table.bin", "pinyin_simp.reverse.bin"};
    private final File marker, compiled;

    RimeDeployment(File root) {
        marker = new File(root, "ready");
        compiled = new File(root, "state/build");
    }

    static boolean needsDeploy(String version, boolean complete) {
        return !complete || !ASSET_VERSION.equals(version);
    }

    boolean needsDeploy() throws IOException {
        String version = null;
        if (marker.isFile() && marker.length() == ASSET_VERSION.length()) {
            byte[] bytes = new byte[ASSET_VERSION.length()];
            try (DataInputStream in = new DataInputStream(new FileInputStream(marker))) {
                in.readFully(bytes);
            }
            version = new String(bytes, "US-ASCII");
        }
        return needsDeploy(version, complete());
    }

    boolean complete() {
        for (String name : OUTPUTS) {
            File output = new File(compiled, name);
            if (!output.isFile() || output.length() == 0) return false;
        }
        return true;
    }

    void begin() throws IOException {
        if (!compiled.isDirectory() && !compiled.mkdirs()) throw new IOException();
        if (marker.exists() && !marker.delete()) throw new IOException();
        // Force Rime to rebuild even if an upstream schema version did not change.
        for (String name : OUTPUTS) {
            File output = new File(compiled, name);
            if (output.exists() && !output.delete()) throw new IOException();
        }
    }

    void markReady() throws IOException {
        try (FileOutputStream out = new FileOutputStream(marker)) {
            out.write(ASSET_VERSION.getBytes("US-ASCII"));
        }
    }
}
