package android.widget;
import android.content.Context; import android.view.ViewGroup;
public class LinearLayout extends ViewGroup {
 public static final int VERTICAL=1,HORIZONTAL=0; public LinearLayout(Context c){super(c);} public void setOrientation(int n){} public void setGravity(int n){}
 public static class LayoutParams extends ViewGroup.MarginLayoutParams { public float weight; public int gravity;
  public LayoutParams(int w,int h){super(w,h);} public LayoutParams(int w,int h,float weight){super(w,h);this.weight=weight;}
 }
}
