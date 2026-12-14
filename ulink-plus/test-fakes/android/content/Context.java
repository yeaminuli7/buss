package android.content;
import android.content.res.Resources;
import java.util.HashMap;
import java.util.Map;
public class Context {
 public static final int RECEIVER_EXPORTED=2, MODE_PRIVATE=0;
 private static final Map<String,MemoryPreferences> STORES=new HashMap<String,MemoryPreferences>();
 protected final Resources resources = new Resources();
 public BroadcastReceiver receiver; public IntentFilter receiverFilter; public int receiverFlags;
 public final Map<String,Integer> permissions = new HashMap<String,Integer>();
 public Resources getResources(){return resources;} public String getPackageName(){return "io.github.yeaminuli7.ulinkplus.preview";}
 public int checkSelfPermission(String p){Integer v=permissions.get(p);return v==null?-1:v;}
 public void grant(String p){permissions.put(p,0);} public void revoke(String p){permissions.put(p,-1);}
 public Intent registerReceiver(BroadcastReceiver r,IntentFilter f){receiver=r;receiverFilter=f;return null;}
 public Intent registerReceiver(BroadcastReceiver r,IntentFilter f,int flags){receiverFlags=flags;return registerReceiver(r,f);}
 public void unregisterReceiver(BroadcastReceiver r){if(receiver!=r)throw new IllegalArgumentException();receiver=null;}
 public void broadcast(Intent i){if(receiver!=null)receiver.onReceive(this,i);}
 public void startActivity(Intent i){}
 public synchronized SharedPreferences getSharedPreferences(String name,int mode){
  MemoryPreferences p=STORES.get(name);if(p==null){p=new MemoryPreferences();STORES.put(name,p);}return p;
 }
 public static synchronized void clearPreferences(){STORES.clear();}
 private static final class MemoryPreferences implements SharedPreferences {
  private final Map<String,Object> values=new HashMap<String,Object>();
  public String getString(String k,String d){Object v=values.get(k);return v instanceof String?(String)v:d;}
  public int getInt(String k,int d){Object v=values.get(k);return v instanceof Integer?(Integer)v:d;}
  public long getLong(String k,long d){Object v=values.get(k);return v instanceof Long?(Long)v:d;}
  public boolean getBoolean(String k,boolean d){Object v=values.get(k);return v instanceof Boolean?(Boolean)v:d;}
  public Editor edit(){return new MemoryEditor();}
  private final class MemoryEditor implements SharedPreferences.Editor {
   private final Map<String,Object> changes=new HashMap<String,Object>();
   public Editor putString(String k,String v){changes.put(k,v);return this;}
   public Editor putInt(String k,int v){changes.put(k,Integer.valueOf(v));return this;}
   public Editor putLong(String k,long v){changes.put(k,Long.valueOf(v));return this;}
   public Editor putBoolean(String k,boolean v){changes.put(k,Boolean.valueOf(v));return this;}
   public Editor remove(String k){changes.put(k,null);return this;}
   public void apply(){for(Map.Entry<String,Object> e:changes.entrySet()){if(e.getValue()==null)values.remove(e.getKey());else values.put(e.getKey(),e.getValue());}}
  }
 }
}
