package android.view;
import android.content.Context;
import android.graphics.drawable.Drawable;

public class View {
 public interface OnClickListener { void onClick(View v); }
 public static final int VISIBLE=0, INVISIBLE=4, GONE=8;
 private Object tag; private OnClickListener click; private ViewParent parent;
 private ViewGroup.LayoutParams params; private int visibility=VISIBLE;
 public boolean keepScreenOn; public int id;
 public View(Context c){} public void setTag(Object x){tag=x;} public Object getTag(){return tag;}
 public View findViewWithTag(Object x){return x.equals(tag)?this:null;} public View findById(int n){return id==n?this:null;}
 public ViewParent getParent(){return parent;} void assignParent(ViewParent p){parent=p;}
 public ViewGroup.LayoutParams getLayoutParams(){return params;} public void setLayoutParams(ViewGroup.LayoutParams p){params=p;}
 public void setVisibility(int v){visibility=v;} public int getVisibility(){return visibility;}
 public boolean isShown(){return visibility==VISIBLE && (!(parent instanceof View) || ((View)parent).isShown());}
 public void setOnClickListener(OnClickListener x){click=x;} public boolean performClick(){if(click==null)return false; click.onClick(this);return true;}
 public void setPadding(int l,int t,int r,int b){} public void setMinimumWidth(int n){} public void setMinimumHeight(int n){}
 public void setBackgroundDrawable(Drawable d){} public void setContentDescription(CharSequence s){} public void setKeepScreenOn(boolean v){keepScreenOn=v;}
}
