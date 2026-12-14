package com.transsion.intercom.view.activity;
import android.app.Activity;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.os.Handler;
import android.os.Message;
import android.os.Looper;
import com.transsion.intercom.model.conversation.Conversation;
import java.util.ArrayList;

public class ChatActivity extends Activity {
 public final EditText composer=new EditText(this);
 public final LinearLayout row=new LinearLayout(this);
 public Handler X=new SendingHandler(); public Conversation R=new Conversation("device-A");
 public final ArrayList<Long> times=new ArrayList<Long>(); public final ArrayList<String> messages=new ArrayList<String>();
 public ChatActivity(){this(false);}
 public ChatActivity(boolean matchParentComposer){
  composer.id=101; row.id=102;
  LinearLayout.LayoutParams lp = new LinearLayout.LayoutParams(matchParentComposer ? -1 : 0,-2,matchParentComposer ? 0 : 1);
  lp.leftMargin=7; lp.rightMargin=9; lp.gravity=16;
  row.addView(composer,lp); root.addView(row);
 }
 public class SendingHandler extends Handler { public void handleMessage(Message msg){if(msg.what!=1001)throw new AssertionError("wrong native message code");times.add(Looper.now);messages.add((String)msg.obj);} }
}
