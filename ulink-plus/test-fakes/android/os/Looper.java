package android.os;
import java.util.ArrayList;
public class Looper {
 static class Entry { final Handler owner;final Runnable task;final long when;boolean removed;Entry(Handler h,Runnable r,long t){owner=h;task=r;when=t;} }
 private static final Looper MAIN=new Looper(); static final ArrayList<Entry> entries=new ArrayList<Entry>(); public static long now;
 public static Looper getMainLooper(){return MAIN;} public static synchronized void reset(){entries.clear();now=0;}
 static synchronized void add(Entry e){entries.add(e);} public static synchronized int pending(){int n=0;for(Entry e:entries)if(!e.removed)n++;return n;}
 public static void runNext(){Entry best=null;synchronized(Looper.class){for(Entry e:entries)if(!e.removed&&(best==null||e.when<best.when))best=e;if(best==null)throw new AssertionError("no timer");best.removed=true;now=best.when;}best.task.run();}
 public static void drain(){while(pending()>0)runNext();}
}
