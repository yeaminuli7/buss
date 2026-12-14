package android.view;
import android.content.Context;
import java.util.ArrayList;

public class ViewGroup extends View implements ViewParent {
 public final ArrayList<View> children=new ArrayList<View>();
 public boolean failAdd;
 public ViewGroup(Context c){super(c);}
 public void addView(View v){addView(v,new LayoutParams(LayoutParams.WRAP_CONTENT,LayoutParams.WRAP_CONTENT));}
 public void addView(View v,LayoutParams p){
  if(failAdd)throw new IllegalStateException("fake add failure with private data");
  if(v.getParent()!=null)throw new IllegalStateException("already parented");
  v.setLayoutParams(p); children.add(v); v.assignParent(this);
 }
 public void removeView(View v){if(children.remove(v))v.assignParent(null);}
 public void removeAllViews(){for(View v:new ArrayList<View>(children))removeView(v);}
 public View findViewWithTag(Object x){View v=super.findViewWithTag(x);if(v!=null)return v; for(View child:children){v=child.findViewWithTag(x);if(v!=null)return v;}return null;}
 public View findById(int n){View v=super.findById(n);if(v!=null)return v;for(View c:children){v=c.findById(n);if(v!=null)return v;}return null;}
 public static class LayoutParams { public static final int MATCH_PARENT=-1, WRAP_CONTENT=-2; public int width,height; public LayoutParams(int w,int h){width=w;height=h;} }
 public static class MarginLayoutParams extends LayoutParams { public int leftMargin,topMargin,rightMargin,bottomMargin; public MarginLayoutParams(int w,int h){super(w,h);} public void setMarginStart(int n){leftMargin=n;} public void setMarginEnd(int n){rightMargin=n;} public void setMargins(int l,int t,int r,int b){leftMargin=l;topMargin=t;rightMargin=r;bottomMargin=b;} }
}
