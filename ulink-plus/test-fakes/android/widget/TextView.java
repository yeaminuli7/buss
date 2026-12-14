package android.widget;
import android.content.Context; import android.graphics.Typeface; import android.view.View;
public class TextView extends View { protected String value=""; public TextView(Context c){super(c);} public void setText(CharSequence x){value=x==null?"":x.toString();} public CharSequence getText(){return value;} public void append(CharSequence s){value+=s;}
 public void setTextColor(int c){} public void setHintTextColor(int c){} public void setTextSize(float s){} public void setAllCaps(boolean b){} public void setGravity(int n){} public void setTypeface(Typeface t,int style){} public void setTextIsSelectable(boolean b){} public void setMinLines(int n){} public void setMaxLines(int n){} }
