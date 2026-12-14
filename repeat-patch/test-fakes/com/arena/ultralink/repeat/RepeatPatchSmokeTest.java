package com.arena.ultralink.repeat;

import android.app.AlertDialog;
import android.os.Looper;
import android.view.View;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import com.transsion.intercom.model.bt.dao.BtAttributeDao;
import com.transsion.intercom.model.conversation.Conversation;
import com.transsion.intercom.view.activity.ChatActivity;

/** Exercises UI wiring with deliberately minimal fakes, not an Android device. */
public final class RepeatPatchSmokeTest {
    private static void check(boolean condition, String message) {
        if (!condition) throw new AssertionError(message);
    }

    private static View button(ChatActivity activity) {
        return activity.root.findViewWithTag("com.arena.ultralink.repeat.button.v1");
    }

    private static void chooseCount(View button, int count) {
        button.performClick();
        AlertDialog countDialog = AlertDialog.latest;
        check(countDialog != null && countDialog.isShowing()
                && countDialog.view instanceof EditText, "count dialog");
        ((EditText) countDialog.view).setText(String.valueOf(count));
        countDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(AlertDialog.latest != countDialog && AlertDialog.latest.isShowing(),
                "confirmation dialog");
    }

    public static void main(String[] args) {
        Looper.reset();
        ChatActivity activity = new ChatActivity();
        u2.d.j = true;
        u2.d.l = activity.R;
        RepeatPatch.install(activity);
        View repeat = button(activity);
        check(repeat != null && repeat.getParent() == activity.row, "button in original composer row");
        LinearLayout.LayoutParams lp = (LinearLayout.LayoutParams) activity.composer.getLayoutParams();
        check(lp.width == 0 && lp.weight == 1 && lp.leftMargin == 7 && lp.rightMargin == 9
                && lp.gravity == 16, "composer keeps margins and gets remaining width");
        check(Toast.last.contains("beside the message box"), "install is announced");
        int viewCount = activity.row.children.size();
        RepeatPatch.install(activity);
        check(activity.row.children.size() == viewCount, "install is idempotent");

        ChatActivity matchParentLayout = new ChatActivity(true);
        RepeatPatch.install(matchParentLayout);
        LinearLayout.LayoutParams matchLp = (LinearLayout.LayoutParams) matchParentLayout.composer.getLayoutParams();
        check(button(matchParentLayout).getParent() == matchParentLayout.row
                && matchLp.width == 0 && matchLp.weight == 1 && matchLp.leftMargin == 7,
                "both original composer layout variants supported");

        repeat.performClick();
        check(Toast.last.contains("Type a message"), "empty draft rejected");
        activity.composer.setText("hello");
        u2.d.j = false;
        repeat.performClick();
        check(Toast.last.contains("Connect"), "disconnected rejected");
        u2.d.j = true;

        repeat.performClick();
        AlertDialog countDialog = AlertDialog.latest;
        ((EditText) countDialog.view).setText("4001");
        countDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(countDialog.isShowing() && ((EditText) countDialog.view).error != null,
                "count limit enforced");
        ((EditText) countDialog.view).setText("3");
        countDialog.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(AlertDialog.latest.message.toString().contains("consent"), "consent confirmation");
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(activity.messages.isEmpty() && Looper.pending() == 1 && repeat.keepScreenOn,
                "no inline send and screen kept awake");
        Looper.runNext();
        check(activity.messages.size() == 1 && activity.messages.get(0).equals("hello"),
                "original handler used");
        check(activity.composer.getText().toString().isEmpty(), "draft cleared after first attempt");
        activity.composer.setText("new draft");
        Looper.runNext();
        check(activity.times.get(1) - activity.times.get(0) >= 1500, "paced attempts");
        check(activity.composer.getText().toString().equals("new draft"), "new draft preserved");
        repeat.performClick();
        check(Looper.pending() == 0 && !repeat.keepScreenOn && Toast.last.contains("2/3"),
                "cancel stops and reports attempts");

        activity.composer.setText("another");
        chooseCount(repeat, 100);
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Looper.runNext();
        u2.d.l = new Conversation("device-B");
        Looper.runNext();
        check(activity.messages.size() == 3 && Looper.pending() == 0
                && Toast.last.contains("unavailable"), "peer change stops batch");
        u2.d.l = activity.R;

        activity.composer.setText("third");
        chooseCount(repeat, 4000);
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        check(Looper.pending() == 1, "4000 accepted");
        RepeatPatch.onPause(activity);
        check(Looper.pending() == 0 && !repeat.keepScreenOn && Toast.last.contains("background"),
                "pause stops batch");

        activity.composer.setText("visible");
        chooseCount(repeat, 3);
        AlertDialog.latest.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        Looper.runNext();
        int attemptedBeforeHidden = activity.messages.size();
        activity.row.setVisibility(View.GONE);
        Looper.runNext();
        check(activity.messages.size() == attemptedBeforeHidden && Looper.pending() == 0
                && Toast.last.contains("unavailable"), "hidden Stop control stops before next attempt");
        activity.row.setVisibility(View.VISIBLE);
        activity.composer.setVisibility(View.GONE);
        repeat.performClick();
        check(Toast.last.contains("keyboard"), "hidden composer cannot start a batch");
        activity.composer.setVisibility(View.VISIBLE);

        activity.composer.setText("test");
        BtAttributeDao.value = new String(new char[1001]).replace('\0', 'x');
        repeat.performClick();
        check(Toast.last.contains("do not fit"), "oversized envelope rejected");

        Looper.reset();
        ChatActivity brokenLayout = new ChatActivity(true);
        Object originalParams = brokenLayout.composer.getLayoutParams();
        brokenLayout.composer.setText("a private draft");
        brokenLayout.row.failAdd = true;
        AlertDialog.latest = null;
        RepeatPatch.install(brokenLayout);
        check(button(brokenLayout) == null && brokenLayout.composer.getLayoutParams() == originalParams,
                "failed attachment restores composer parameters");
        check(Looper.pending() == 1, "install error is posted after onCreate");
        Looper.runNext();
        String report = AlertDialog.latest.message.toString();
        check(report.contains("layout:IllegalStateException") && !report.contains("private")
                && !report.contains("device-A"), "error reports only stage and type");

        Looper.reset();
        ChatActivity missingInput = new ChatActivity();
        missingInput.row.removeView(missingInput.composer);
        RepeatPatch.install(missingInput);
        Looper.runNext();
        check(AlertDialog.latest.message.toString().contains("input:missing"),
                "missing input is reported instead of silently ignored");

        Looper.reset();
        ChatActivity missingHandler = new ChatActivity();
        missingHandler.X = null;
        RepeatPatch.install(missingHandler);
        Looper.runNext();
        check(AlertDialog.latest.message.toString().contains("handler:missing"),
                "missing handler is reported instead of silently ignored");

        Looper.reset();
        RepeatInstallFailure.showHookFailure(activity, new NoClassDefFoundError("private detail"));
        Looper.runNext();
        report = AlertDialog.latest.message.toString();
        check(report.contains("hook:NoClassDefFoundError") && !report.contains("private detail"),
                "hook load failure reports only exception type");

        Looper.reset();
        ChatActivity finishing = new ChatActivity();
        AlertDialog.latest = null;
        RepeatInstallFailure.show(finishing, "layout", null);
        finishing.finishing = true;
        Looper.runNext();
        check(AlertDialog.latest == null, "no diagnostic dialog for a finishing activity");

        System.out.println("RepeatPatchSmokeTest: all fake-Android tests passed");
    }
}
