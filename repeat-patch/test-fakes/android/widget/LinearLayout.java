package android.widget;
import android.content.Context;
import android.view.ViewGroup;

public class LinearLayout extends ViewGroup {
 public LinearLayout(Context c){super(c);}
 public static class LayoutParams extends ViewGroup.MarginLayoutParams {
  public float weight; public int gravity;
  public LayoutParams(int w,int h){super(w,h);}
  public LayoutParams(int w,int h,float weight){super(w,h);this.weight=weight;}
  public LayoutParams(ViewGroup.MarginLayoutParams p){
   super(p.width,p.height);leftMargin=p.leftMargin;topMargin=p.topMargin;rightMargin=p.rightMargin;bottomMargin=p.bottomMargin;
  }
 }
}
