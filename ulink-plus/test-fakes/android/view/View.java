package android.view;
import android.content.Context; import android.graphics.drawable.Drawable; import android.os.Handler; import android.os.Looper;
public class View {
 public interface OnClickListener { void onClick(View v); }
 public static final int VISIBLE=0, INVISIBLE=4, GONE=8, FOCUS_DOWN=130, LAYOUT_DIRECTION_LTR=0, LAYOUT_DIRECTION_RTL=1, IMPORTANT_FOR_ACCESSIBILITY_NO=2;
 private Object tag; private OnClickListener click; private ViewParent parent; private ViewGroup.LayoutParams params; private int visibility=VISIBLE; private boolean enabled=true;
 public int layoutDirection; public CharSequence contentDescription; public float alpha=1;
 public boolean keepScreenOn; public int id;
 public View(Context c){} public void setTag(Object x){tag=x;} public Object getTag(){return tag;}
 public View findViewWithTag(Object x){return x.equals(tag)?this:null;} public View findById(int n){return id==n?this:null;}
 public ViewParent getParent(){return parent;} void assignParent(ViewParent p){parent=p;}
 public ViewGroup.LayoutParams getLayoutParams(){return params;} public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}
 public void setVisibility(int v){visibility=v;} public int getVisibility(){return visibility;}
 public boolean isShown(){return visibility==VISIBLE && (!(parent instanceof View) || ((View)parent).isShown());}
 public void setOnClickListener(OnClickListener x){click=x;} public boolean performClick(){if(click==null||!enabled)return false;click.onClick(this);return true;}
 public void setEnabled(boolean e){enabled=e;} public boolean isEnabled(){return enabled;}
 public void setPadding(int l,int t,int r,int b){} public void setMinimumWidth(int n){} public void setMinimumHeight(int n){}
 public void setBackgroundDrawable(Drawable d){} public void setBackground(Drawable d){} public void setBackgroundColor(int color){} public void setContentDescription(CharSequence s){contentDescription=s;} public void setKeepScreenOn(boolean v){keepScreenOn=v;}
 public void setLayoutDirection(int d){layoutDirection=d;} public int getLayoutDirection(){return layoutDirection;} public void setImportantForAccessibility(int x){} public void setFocusable(boolean v){} public void setElevation(float v){} public void setScaleX(float v){} public void setAlpha(float v){alpha=v;}
 public void setFitsSystemWindows(boolean value){} public boolean post(Runnable r){return new Handler(Looper.getMainLooper()).post(r);}
}
