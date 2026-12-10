package com.whoiswei.bushinailong.focuspeer;

import android.app.Activity;
import android.os.Bundle;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.TextView;

/** A separate, permissionless application supplies a real vendor-managed floating task. */
public final class PeerActivity extends Activity {
    private static final String TOUCH_TRACE_PREFIX = "focus-peer-touch-downs:";
    private EditText editor;
    private TextView traceView;
    private int downs;

    @Override public void onCreate(Bundle state) {
        super.onCreate(state);
        boolean keyboard = getIntent().getBooleanExtra("keyboard", false);
        TextView text = keyboard ? new EditText(this) : new TextView(this);
        if (keyboard) {
            editor = (EditText) text;
            getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_STATE_ALWAYS_VISIBLE);
        }
        text.setText("BushiNailong floating peer fixture");
        text.setTextSize(18);
        text.setBackgroundColor(0xffdff2e4);
        text.setPadding(24, 40, 24, 24);
        setContentView(text);
        if (getIntent().getBooleanExtra("traceTouch", false)) {
            traceView = text;
            traceView.setContentDescription(TOUCH_TRACE_PREFIX + downs);
        }
        if (keyboard) editor.requestFocus();
    }

    @Override public boolean dispatchTouchEvent(MotionEvent event) {
        if (traceView != null && event.getActionMasked() == MotionEvent.ACTION_DOWN) {
            traceView.setContentDescription(TOUCH_TRACE_PREFIX + ++downs);
        }
        return super.dispatchTouchEvent(event);
    }

    @Override public void onWindowFocusChanged(boolean focused) {
        super.onWindowFocusChanged(focused);
        if (focused && editor != null) {
            editor.post(() -> getSystemService(InputMethodManager.class).showSoftInput(editor,
                    InputMethodManager.SHOW_IMPLICIT));
        }
    }
}
