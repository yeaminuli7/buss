package android.app; import android.content.Context; import android.content.res.Resources; import android.view.View; import android.view.ViewGroup; import android.widget.FrameLayout;
public class Activity extends Context { private final Resources resources=new Resources(); public final FrameLayout root=new FrameLayout(this); public boolean finishing;
 public Activity(){root.id=android.R.id.content;} public Resources getResources(){return resources;} public String getPackageName(){return "com.transsion.intercom";} public boolean isFinishing(){return finishing;}
 public View findViewById(int id){return root.findById(id);} public void addContentView(View v,ViewGroup.LayoutParams p){root.addView(v);} public Context getApplicationContext(){return this;} }
