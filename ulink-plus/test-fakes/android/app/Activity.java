package android.app;
import android.content.Context; import android.content.Intent; import android.os.Bundle; import android.view.View; import android.view.Window;
public class Activity extends Context {
 public static final int RESULT_OK=-1; public boolean finishing; public View content; public Intent lastIntent; public int lastRequest;
 public String[] requestedPermissions; public int permissionRequest; private final Window window=new Window();
 protected void onCreate(Bundle b){} protected void onStart(){} protected void onStop(){} protected void onDestroy(){}
 protected void onActivityResult(int request,int result,Intent data){} public void onRequestPermissionsResult(int request,String[] permissions,int[] grants){}
 public Window getWindow(){return window;} public void setContentView(View v){content=v;} public boolean isFinishing(){return finishing;} public void onBackPressed(){finishing=true;}
 public void requestPermissions(String[] p,int request){requestedPermissions=p;permissionRequest=request;}
 public void startActivityForResult(Intent i,int request){lastIntent=i;lastRequest=request;}
}
