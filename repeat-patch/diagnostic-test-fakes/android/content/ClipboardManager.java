package android.content;
public class ClipboardManager {
    public ClipData clip;
    public boolean blocked;
    public void setPrimaryClip(ClipData data) {
        if (blocked) throw new SecurityException("Clipboard blocked in test");
        clip = data;
    }
}
