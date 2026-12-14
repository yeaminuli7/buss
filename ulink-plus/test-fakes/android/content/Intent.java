package android.content;
import android.os.Parcelable; import java.util.HashMap; import java.util.Map;
public class Intent {
 private final String action; private final Map<String,Object> extras=new HashMap<String,Object>();
 public Intent(String action){this.action=action;} public String getAction(){return action;}
 public Intent putExtra(String key,int value){extras.put(key,Integer.valueOf(value));return this;}
 public Intent putExtra(String key,Parcelable value){extras.put(key,value);return this;}
 public int getIntExtra(String key,int fallback){Object x=extras.get(key);return x instanceof Integer?((Integer)x).intValue():fallback;}
 @SuppressWarnings("unchecked") public <T extends Parcelable> T getParcelableExtra(String key){return (T) extras.get(key);}
}
