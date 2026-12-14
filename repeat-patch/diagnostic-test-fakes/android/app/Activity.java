package android.app;
import android.content.Context;
import java.io.File;
public class Activity extends Context {
    public boolean finished;
    public Activity(File cache) { super(cache); }
    public void finish() { finished = true; }
}
