package com.arena.ultralink.repeat;

import android.app.Activity;
import android.app.AlertDialog;
import android.content.DialogInterface;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.os.Handler;
import android.os.Looper;
import android.os.Message;
import android.text.InputFilter;
import android.text.InputType;
import android.util.Log;
import android.view.Gravity;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.Toast;

import java.lang.reflect.Field;
import java.lang.reflect.Method;
import java.util.Map;

/** Unofficial UI for the exact UltraLink APK identified in the build script. */
public final class RepeatPatch {
    private static final String TAG = "UltraLinkRepeatPatch";
    private static final String VIEW_TAG = "com.arena.ultralink.repeat.button.v1";
    private static final int ORIGINAL_SEND_MESSAGE = 1001;

    private RepeatPatch() { }

    /** Called after ChatActivity has inflated and initialized its original views. */
    public static void install(Activity activity) {
        String stage = "start";
        try {
            if (activity == null || activity.isFinishing() || findButton(activity) != null) {
                return;
            }
            stage = "input";
            int inputId = activity.getResources().getIdentifier(
                    "tran_et_chat_input", "id", activity.getPackageName());
            View inputView = inputId == 0 ? null : activity.findViewById(inputId);
            if (!(inputView instanceof EditText)) {
                RepeatInstallFailure.show(activity, stage, null);
                return;
            }

            stage = "handler";
            Object nativeHandler = activity.getClass().getField("X").get(activity);
            if (!(nativeHandler instanceof Handler)
                    || ((Handler) nativeHandler).getLooper() != Looper.getMainLooper()) {
                RepeatInstallFailure.show(activity, stage, null);
                return;
            }

            stage = "bindings";
            Field conversation = activity.getClass().getField("R");
            Class<?> stateClass = Class.forName("u2.d");
            Field connected = stateClass.getField("j");
            Field connectedConversation = stateClass.getField("l");
            Method getTo = Class.forName(
                    "com.transsion.intercom.model.conversation.Conversation").getMethod("getTo");

            stage = "button";
            RepeatButton button = new RepeatButton(activity, (EditText) inputView,
                    (Handler) nativeHandler, conversation, connected, connectedConversation, getTo);
            button.setTag(VIEW_TAG);
            stage = "layout";
            addToComposerRow(activity, (EditText) inputView, button);
            try {
                Toast.makeText(activity.getApplicationContext(),
                        "Repeat added beside the message box. Tap the keyboard icon if needed.",
                        Toast.LENGTH_LONG).show();
            } catch (Throwable ignored) {
                // A failed informational toast does not undo a successful install.
            }
        } catch (Throwable error) {
            // Report the stage and exception type only, without drafts, addresses or stack traces.
            // A failure in the add-on must not prevent the original activity from opening.
            RepeatInstallFailure.show(activity, stage, error);
        }
    }

    /** Put the control inside the original text row, rather than in a free-floating overlay. */
    private static void addToComposerRow(Activity activity, EditText composer, RepeatButton button) {
        int rowId = activity.getResources().getIdentifier(
                "tran_chat_input_layout", "id", activity.getPackageName());
        Object parent = composer.getParent();
        View rowView = rowId == 0 ? null : activity.findViewById(rowId);
        if (!(parent instanceof LinearLayout) || parent != rowView
                || !(composer.getLayoutParams() instanceof LinearLayout.LayoutParams)) {
            throw new IllegalStateException("Unexpected message input layout");
        }
        LinearLayout row = (LinearLayout) parent;
        LinearLayout.LayoutParams original = (LinearLayout.LayoutParams) composer.getLayoutParams();
        // One original layout uses MATCH_PARENT; give its text field the remaining width.
        // Preserve margins and gravity, and roll back if adding the control fails.
        LinearLayout.LayoutParams resized = new LinearLayout.LayoutParams(
                (ViewGroup.MarginLayoutParams) original);
        resized.width = 0;
        resized.weight = 1f;
        resized.gravity = original.gravity;
        LinearLayout.LayoutParams buttonParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.WRAP_CONTENT, dp(activity, 40));
        buttonParams.gravity = Gravity.CENTER_VERTICAL;
        try {
            composer.setLayoutParams(resized);
            row.addView(button, buttonParams);
        } catch (Throwable error) {
            try {
                if (button.getParent() == row) {
                    row.removeView(button);
                }
                composer.setLayoutParams(original);
            } catch (Throwable ignored) {
                // Best effort: never turn a failed add-on into an app crash.
            }
            throw error;
        }
    }

    /** Called on pause as well as destruction; nothing continues in the background. */
    public static void onPause(Activity activity) {
        try {
            RepeatButton button = findButton(activity);
            if (button != null) {
                button.pause();
            }
        } catch (Throwable error) {
            Log.w(TAG, "Could not stop repeat control: " + error.getClass().getSimpleName());
        }
    }

    private static RepeatButton findButton(Activity activity) {
        if (activity == null) {
            return null;
        }
        View root = activity.findViewById(android.R.id.content);
        View candidate = root == null ? null : root.findViewWithTag(VIEW_TAG);
        return candidate instanceof RepeatButton ? (RepeatButton) candidate : null;
    }

    private static int dp(Activity activity, int value) {
        return (int) (value * activity.getResources().getDisplayMetrics().density + 0.5f);
    }

    private static final class RepeatButton extends Button implements View.OnClickListener,
            RepeatQueue.Scheduler, RepeatQueue.Gateway, RepeatQueue.Observer {
        private final Activity activity;
        private final EditText composer;
        private final Handler nativeHandler;
        private final Handler timer;
        private final Field conversation;
        private final Field connected;
        private final Field connectedConversation;
        private final Method getTo;
        private final RepeatQueue queue;
        private AlertDialog dialog;
        private boolean handledInitialDraft;

        RepeatButton(Activity activity, EditText composer, Handler nativeHandler,
                Field conversation, Field connected, Field connectedConversation, Method getTo) {
            super(activity);
            this.activity = activity;
            this.composer = composer;
            this.nativeHandler = nativeHandler;
            this.conversation = conversation;
            this.connected = connected;
            this.connectedConversation = connectedConversation;
            this.getTo = getTo;
            this.timer = new Handler(Looper.getMainLooper());
            this.queue = new RepeatQueue(this, this, this);
            setText("Repeat");
            setTextColor(Color.WHITE);
            setTextSize(12);
            setAllCaps(false);
            setGravity(Gravity.CENTER);
            setPadding(dp(activity, 12), 0, dp(activity, 12), 0);
            setMinWidth(0);
            setMinimumWidth(dp(activity, 68));
            setMinHeight(0);
            setMinimumHeight(dp(activity, 40));
            GradientDrawable background = new GradientDrawable();
            background.setColor(0xff205acb);
            background.setCornerRadius(dp(activity, 20));
            setBackgroundDrawable(background);
            setContentDescription("Repeat the current message");
            setOnClickListener(this);
        }

        @Override public void onClick(View ignored) {
            try {
                if (queue.isRunning()) {
                    queue.stop(RepeatQueue.EndReason.CANCELLED);
                    return;
                }
                if (dialog != null && dialog.isShowing()) {
                    return;
                }
                if (!composer.isShown()) {
                    toast("Tap the keyboard icon and type a message first.");
                    return;
                }
                String text = composer.getText() == null ? "" : composer.getText().toString();
                if (text.trim().isEmpty()) {
                    toast("Type a message first, then tap Repeat.");
                    return;
                }
                if (text.getBytes("UTF-8").length > 500) {
                    toast("The message exceeds the original 500-byte input limit.");
                    return;
                }
                String peer = currentPeer();
                if (peer == null) {
                    toast("Connect to the device in this chat before repeating.");
                    return;
                }
                if (!payloadFits(text)) {
                    toast("The text and user information do not fit in one message.");
                    return;
                }
                showCountDialog(text, peer);
            } catch (Exception error) {
                Log.w(TAG, "Could not prepare repeat: " + error.getClass().getSimpleName());
                toast("Repeat is unavailable on this device.");
            }
        }

        private void showCountDialog(final String text, final String peer) {
            final EditText countInput = new EditText(activity);
            countInput.setInputType(InputType.TYPE_CLASS_NUMBER);
            countInput.setSingleLine(true);
            countInput.setFilters(new InputFilter[] { new InputFilter.LengthFilter(4) });
            countInput.setText("100");
            countInput.selectAll();
            countInput.setHint("1–4000");
            final AlertDialog countDialog = new AlertDialog.Builder(activity)
                    .setTitle("Repeat message")
                    .setMessage("How many times should this message be attempted? (1–4000)")
                    .setView(countInput)
                    .setPositiveButton("Continue", null)
                    .setNegativeButton("Cancel", null)
                    .create();
            trackDialog(countDialog);
            countDialog.setOnShowListener(new DialogInterface.OnShowListener() {
                @Override public void onShow(DialogInterface ignored) {
                    countDialog.getButton(AlertDialog.BUTTON_POSITIVE).setOnClickListener(
                            new View.OnClickListener() {
                        @Override public void onClick(View view) {
                            int count;
                            try {
                                count = Integer.parseInt(countInput.getText().toString());
                            } catch (NumberFormatException e) {
                                countInput.setError("Enter a number from 1 to 4000.");
                                return;
                            }
                            if (count < 1 || count > RepeatQueue.MAX_COUNT) {
                                countInput.setError("Enter a number from 1 to 4000.");
                                return;
                            }
                            if (!peer.equals(currentPeer())) {
                                countDialog.dismiss();
                                toast("The connected device changed. Start again.");
                                return;
                            }
                            countDialog.dismiss();
                            showReviewDialog(text, peer, count);
                        }
                    });
                }
            });
            countDialog.show();
        }

        private void showReviewDialog(final String text, final String peer, final int count) {
            long seconds = ((count - 1L) * RepeatQueue.GAP_MS) / 1000L;
            String duration = count == 1 ? "one attempt" : seconds < 60
                    ? "about " + seconds + " second(s)"
                    : "about " + (seconds / 60L) + " minute(s) " + (seconds % 60L) + " second(s)";
            String description = "Attempt " + count + " copies to the connected device:\n" + peer
                    + "\n\nAttempts are spaced by at least 1.5 seconds (" + duration + "). "
                    + "Keep this chat open; its screen stays awake while repeating. Avoid other "
                    + "messages during the batch. Stop prevents new attempts, but submitted sends "
                    + "may still finish. Delivery is not confirmed.\n\n"
                    + "Only send with the recipient's consent.";
            AlertDialog review = new AlertDialog.Builder(activity)
                    .setTitle("Confirm repeated messages")
                    .setMessage(description)
                    .setPositiveButton("Start", new DialogInterface.OnClickListener() {
                        @Override public void onClick(DialogInterface ignored, int which) {
                            if (!peer.equals(currentPeer()) || !payloadFits(text)) {
                                toast("The connection or message changed. Start again.");
                                return;
                            }
                            handledInitialDraft = false;
                            if (!queue.start(text, count, peer)) {
                                toast("Could not start repeating.");
                            }
                        }
                    })
                    .setNegativeButton("Cancel", null)
                    .create();
            trackDialog(review);
            review.show();
        }

        private void trackDialog(final AlertDialog next) {
            dialog = next;
            next.setOnDismissListener(new DialogInterface.OnDismissListener() {
                @Override public void onDismiss(DialogInterface ignored) {
                    if (dialog == next) {
                        dialog = null;
                    }
                }
            });
        }

        void pause() {
            queue.stop(RepeatQueue.EndReason.BACKGROUND);
            if (dialog != null) {
                dialog.dismiss();
                dialog = null;
            }
        }

        private String currentPeer() {
            try {
                if (activity.isFinishing() || !connected.getBoolean(null)) {
                    return null;
                }
                Object current = conversation.get(activity);
                Object active = connectedConversation.get(null);
                if (current == null || active == null) {
                    return null;
                }
                Object currentId = getTo.invoke(current);
                Object activeId = getTo.invoke(active);
                if (!(currentId instanceof String) || !currentId.equals(activeId)
                        || ((String) currentId).isEmpty()) {
                    return null;
                }
                return (String) currentId;
            } catch (Exception error) {
                Log.w(TAG, "Could not check connection: " + error.getClass().getSimpleName());
                return null;
            }
        }

        /** Match the original service's Fastjson envelope and 1,000-byte transport limit. */
        @SuppressWarnings("unchecked")
        private boolean payloadFits(String text) {
            try {
                Class<?> dao = Class.forName("com.transsion.intercom.model.bt.dao.BtAttributeDao");
                String userKey = (String) dao.getField("USERINFO").get(null);
                Object user = dao.getMethod("queryAttribute", String.class).invoke(null, userKey);
                Class<?> jsonClass = Class.forName("com.alibaba.fastjson.JSONObject");
                Object json = jsonClass.getConstructor().newInstance();
                Map<String, Object> fields = (Map<String, Object>) json;
                fields.put("text", text);
                fields.put("user", user);
                String serialized = (String) jsonClass.getMethod("toJSONString").invoke(json);
                return serialized.getBytes("UTF-8").length <= 1000;
            } catch (Exception error) {
                Log.w(TAG, "Could not validate message size: " + error.getClass().getSimpleName());
                return false;
            }
        }

        @Override public boolean postDelayed(Runnable task, long delayMs) {
            return timer.postDelayed(task, delayMs);
        }

        @Override public void remove(Runnable task) {
            timer.removeCallbacks(task);
        }

        @Override public boolean isReady(String expectedPeer, String text) {
            // If the user switches away from text mode, the inline Stop control can disappear.
            // Stop before the next attempt rather than continuing without an accessible control.
            return isShown() && composer.isShown()
                    && expectedPeer.equals(currentPeer()) && payloadFits(text);
        }

        @Override public boolean attempt(String text) {
            try {
                // Dispatch synchronously on the main looper, through the same handler and
                // message code used by the original send button. This also lets us stop
                // on a synchronous exception instead of piling up handler messages.
                Message message = nativeHandler.obtainMessage(ORIGINAL_SEND_MESSAGE, text);
                nativeHandler.dispatchMessage(message);
                if (!handledInitialDraft) {
                    handledInitialDraft = true;
                    if (composer.getText() != null && text.equals(composer.getText().toString())) {
                        composer.setText("");
                    }
                }
                return true;
            } catch (RuntimeException error) {
                Log.w(TAG, "Original send path failed: " + error.getClass().getSimpleName());
                return false;
            }
        }

        @Override public void onProgress(int attempts, int total) {
            setKeepScreenOn(true);
            setText("Stop " + attempts + "/" + total);
            setContentDescription("Stop repeating; " + attempts + " of " + total + " attempted");
        }

        @Override public void onFinished(RepeatQueue.EndReason reason, int attempts, int total) {
            setKeepScreenOn(false);
            setText("Repeat");
            setContentDescription("Repeat the current message");
            String detail;
            switch (reason) {
                case COMPLETE:
                    detail = "Repeat finished.";
                    break;
                case CANCELLED:
                    detail = "Repeat stopped.";
                    break;
                case BACKGROUND:
                    detail = "Repeat stopped because the chat went to the background.";
                    break;
                case UNAVAILABLE:
                    detail = "Repeat stopped because the connection or message is unavailable.";
                    break;
                default:
                    detail = "Repeat stopped because the send path failed.";
                    break;
            }
            toast(detail + " Attempted " + attempts + "/" + total + "; delivery is not confirmed.");
        }

        private void toast(String message) {
            Toast.makeText(activity.getApplicationContext(), message, Toast.LENGTH_LONG).show();
        }
    }
}
