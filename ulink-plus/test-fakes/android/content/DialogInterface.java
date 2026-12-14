package android.content;
public interface DialogInterface {
 void dismiss();
 interface OnClickListener { void onClick(DialogInterface d,int which); }
 interface OnDismissListener { void onDismiss(DialogInterface d); }
 interface OnShowListener { void onShow(DialogInterface d); }
 interface OnCancelListener { void onCancel(DialogInterface d); }
}
