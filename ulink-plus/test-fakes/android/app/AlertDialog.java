package android.app;
import android.content.Context; import android.content.DialogInterface; import android.view.View; import android.view.Window; import android.widget.Button;
public class AlertDialog implements DialogInterface {
 public static final int BUTTON_POSITIVE=-1, BUTTON_NEGATIVE=-2, BUTTON_NEUTRAL=-3; public static AlertDialog latest; public CharSequence title,message; public View view; public CharSequence[] items; public int theme;
 private final Button positive,negative,neutral; private final Window window=new Window(); private DialogInterface.OnClickListener positiveClick,negativeClick,neutralClick,itemClick; private DialogInterface.OnShowListener showListener; private DialogInterface.OnCancelListener cancelListener; private boolean showing; public Window getWindow(){return window;}
 public AlertDialog(Context c){positive=new Button(c);negative=new Button(c);neutral=new Button(c);} public Button getButton(int n){return n==BUTTON_NEGATIVE?negative:n==BUTTON_NEUTRAL?neutral:positive;} public boolean isShowing(){return showing;}
 public void setOnShowListener(DialogInterface.OnShowListener x){showListener=x;}
 public void show(){latest=this;showing=true;
  if(positiveClick!=null)positive.setOnClickListener(new View.OnClickListener(){public void onClick(View v){positiveClick.onClick(AlertDialog.this,BUTTON_POSITIVE);dismiss();}});
  if(negativeClick!=null)negative.setOnClickListener(new View.OnClickListener(){public void onClick(View v){negativeClick.onClick(AlertDialog.this,BUTTON_NEGATIVE);dismiss();}});
  if(neutralClick!=null)neutral.setOnClickListener(new View.OnClickListener(){public void onClick(View v){neutralClick.onClick(AlertDialog.this,BUTTON_NEUTRAL);dismiss();}});
  if(showListener!=null)showListener.onShow(this);}
 public void dismiss(){showing=false;} public void choose(int n){if(itemClick!=null)itemClick.onClick(this,n);dismiss();}
 public void cancel(){if(cancelListener!=null)cancelListener.onCancel(this);dismiss();}
 public static class Builder { private final AlertDialog dialog; public Builder(Context c){dialog=new AlertDialog(c);} public Builder(Context c,int theme){dialog=new AlertDialog(c);dialog.theme=theme;} public Builder setTitle(CharSequence s){dialog.title=s;return this;} public Builder setMessage(CharSequence s){dialog.message=s;return this;} public Builder setView(View v){dialog.view=v;return this;}
  public Builder setPositiveButton(CharSequence s,DialogInterface.OnClickListener l){dialog.positiveClick=l;return this;} public Builder setNegativeButton(CharSequence s,DialogInterface.OnClickListener l){dialog.negativeClick=l;return this;} public Builder setNeutralButton(CharSequence s,DialogInterface.OnClickListener l){dialog.neutralClick=l;return this;}
  public Builder setItems(CharSequence[] s,DialogInterface.OnClickListener l){dialog.items=s;dialog.itemClick=l;return this;} public Builder setOnCancelListener(DialogInterface.OnCancelListener l){dialog.cancelListener=l;return this;}
  public AlertDialog create(){return dialog;} public AlertDialog show(){dialog.show();return dialog;}
 }
}
