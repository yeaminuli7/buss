package android.content;
import java.io.File;
public class Context {
    public static final String CLIPBOARD_SERVICE = "clipboard";
    private final File cache;
    public final ClipboardManager clipboard = new ClipboardManager();
    public Context(File cache) { this.cache = cache; }
    public File getCacheDir() { return cache; }
    public Context getApplicationContext() { return this; }
    public Object getSystemService(String name) { return CLIPBOARD_SERVICE.equals(name) ? clipboard : null; }
}
