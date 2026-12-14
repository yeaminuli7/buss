package android.app;
import android.content.Context;
import android.content.DialogInterface;
public class AlertDialog implements DialogInterface {
    public static AlertDialog latest;
    public CharSequence title, message;
    public String positiveLabel, negativeLabel, neutralLabel;
    private OnClickListener positive, negative, neutral;
    public void clickPositive() { if (positive != null) positive.onClick(this, -1); }
    public void clickNegative() { if (negative != null) negative.onClick(this, -2); }
    public void clickNeutral() { if (neutral != null) neutral.onClick(this, -3); }
    public static class Builder {
        private final AlertDialog dialog = new AlertDialog();
        public Builder(Context context) {}
        public Builder setTitle(CharSequence title) { dialog.title = title; return this; }
        public Builder setMessage(CharSequence message) { dialog.message = message; return this; }
        public Builder setPositiveButton(CharSequence label, OnClickListener click) { dialog.positiveLabel = label.toString(); dialog.positive = click; return this; }
        public Builder setNegativeButton(CharSequence label, OnClickListener click) { dialog.negativeLabel = label.toString(); dialog.negative = click; return this; }
        public Builder setNeutralButton(CharSequence label, OnClickListener click) { dialog.neutralLabel = label.toString(); dialog.neutral = click; return this; }
        public Builder setCancelable(boolean value) { return this; }
        public AlertDialog show() { AlertDialog.latest = dialog; return dialog; }
    }
}
