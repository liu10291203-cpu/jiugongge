package android.util;

import java.io.*;
import java.nio.file.*;

// Same stream lifecycle as Android AtomicFile, backed by an atomic rename on the host.
public final class AtomicFile {
    public static int failWrites, lostWrites, attempts;
    public static boolean refuseDelete;
    private final File file, temp;
    public AtomicFile(File file) {
        this.file = file;
        temp = new File(file + ".new");
    }
    public File getBaseFile() { return file; }
    public FileInputStream openRead() throws IOException { return new FileInputStream(file); }
    public FileOutputStream startWrite() throws IOException {
        if (Thread.currentThread().getName().equals("main")) throw new AssertionError("synchronous write");
        attempts++;
        if (failWrites > 0) {
            failWrites--;
            throw new IOException("injected write failure");
        }
        return new FileOutputStream(temp);
    }
    public void finishWrite(FileOutputStream stream) {
        try {
            stream.close();
            if (lostWrites > 0) {
                lostWrites--;
                temp.delete();
                return;
            }
            Files.move(temp.toPath(), file.toPath(), StandardCopyOption.ATOMIC_MOVE, StandardCopyOption.REPLACE_EXISTING);
        } catch (IOException e) { throw new AssertionError(e); }
    }
    public void failWrite(FileOutputStream stream) {
        try { stream.close(); temp.delete(); }
        catch (IOException e) { throw new AssertionError(e); }
    }
    public void delete() {
        if (Thread.currentThread().getName().equals("main")) throw new AssertionError("synchronous delete");
        if (refuseDelete) return;
        file.delete();
        temp.delete();
    }
}
