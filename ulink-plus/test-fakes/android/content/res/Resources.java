package android.content.res;
import android.util.DisplayMetrics;
public class Resources {
 private final DisplayMetrics dm=new DisplayMetrics();
 public DisplayMetrics getDisplayMetrics(){return dm;}
 public int getIdentifier(String name,String kind,String pkg){
  if(kind.equals("drawable") && name.startsWith("ic_")) return 1000 + Math.abs(name.hashCode() % 10000);
  if(name.equals("tran_et_chat_input"))return 101;
  if(name.equals("tran_chat_input_layout"))return 102;
  return 0;
 }
}
