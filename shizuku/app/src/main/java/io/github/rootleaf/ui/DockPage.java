package io.github.rootleaf.ui;

import android.content.Context;
import android.view.MotionEvent;
import android.widget.ScrollView;

/** A dock and its scroll pages share a single pointer stream. */
public final class DockPage extends ScrollView {
    public DockPage(Context context) {
        super(context);
        setMotionEventSplittingEnabled(false);
    }

    private boolean cancelled;
    @Override public boolean dispatchTouchEvent(MotionEvent e) {
        int action = e.getActionMasked();
        if (action == MotionEvent.ACTION_DOWN) {
            cancelled = false;
            // Never submit an action visible through the navigation material.
            if (e.getY() >= getHeight() - getPaddingBottom()) return false;
        }
        if (cancelled) return true;
        if (action == MotionEvent.ACTION_POINTER_DOWN) {
            cancelled = true;
            MotionEvent cancel = MotionEvent.obtain(e);
            cancel.setAction(MotionEvent.ACTION_CANCEL);
            try { super.dispatchTouchEvent(cancel); } finally { cancel.recycle(); }
            return true;
        }
        return super.dispatchTouchEvent(e);
    }
}
