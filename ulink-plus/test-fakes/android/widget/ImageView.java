package android.widget; import android.content.Context; import android.view.View;
public class ImageView extends View { public int imageResource, tint; public ImageView(Context c){super(c);} public void setImageResource(int id){imageResource=id;} public void setColorFilter(int color){tint=color;} }
