package com.limelight.menu;

import android.annotation.SuppressLint;
import android.content.Context;
import android.view.InputDevice;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.accessibility.AccessibilityManager;

import androidx.appcompat.widget.AppCompatImageButton;

import com.limelight.customkeys.CustomKey;

final class RepeatKeyButton extends AppCompatImageButton {
    interface PressState {
        void onPressed(boolean pressed);
    }

    private final PressState pressState;
    private int pointerId = -1;
    private boolean repeated;
    private final Runnable repeat = this::repeatClick;

    RepeatKeyButton(Context context, PressState pressState) {
        super(context);
        this.pressState = pressState;
    }

    static boolean supports(CustomKey key) {
        if (!key.isSingleCombo() || key.steps.get(0).keys.size() != 1) {
            return false;
        }
        int virtualKey = key.steps.get(0).keys.get(0);
        return virtualKey == 0x08 || virtualKey == 0x2E; // Backspace and Delete
    }

    @SuppressLint("ClickableViewAccessibility")
    @Override
    public boolean onTouchEvent(MotionEvent event) {
        AccessibilityManager accessibility = (AccessibilityManager) getContext()
                .getSystemService(Context.ACCESSIBILITY_SERVICE);
        if (!event.isFromSource(InputDevice.SOURCE_TOUCHSCREEN)
                || (accessibility != null && accessibility.isTouchExplorationEnabled())) {
            cancelPress();
            return super.onTouchEvent(event);
        }

        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                if (!isEnabled()) {
                    return super.onTouchEvent(event);
                }
                cancelPress();
                pointerId = event.getPointerId(0);
                repeated = false;
                setPressed(true);
                pressState.onPressed(true);
                postDelayed(repeat, ViewConfiguration.getLongPressTimeout());
                return true;
            case MotionEvent.ACTION_MOVE:
                int index = event.findPointerIndex(pointerId);
                if (index < 0 || !contains(event, index)) {
                    cancelPress();
                }
                return true;
            case MotionEvent.ACTION_UP:
                boolean click = pointerId == event.getPointerId(event.getActionIndex())
                        && !repeated && contains(event, event.getActionIndex());
                cancelPress();
                if (click) {
                    performClick();
                }
                return true;
            case MotionEvent.ACTION_POINTER_DOWN:
            case MotionEvent.ACTION_POINTER_UP:
            case MotionEvent.ACTION_CANCEL:
                cancelPress();
                return true;
            default:
                return true;
        }
    }

    @Override
    public void onWindowFocusChanged(boolean hasWindowFocus) {
        super.onWindowFocusChanged(hasWindowFocus);
        if (!hasWindowFocus) {
            cancelPress();
        }
    }

    @Override
    protected void onVisibilityChanged(View changedView, int visibility) {
        super.onVisibilityChanged(changedView, visibility);
        if (visibility != VISIBLE && pressState != null) {
            cancelPress();
        }
    }

    @Override
    protected void onDetachedFromWindow() {
        cancelPress();
        super.onDetachedFromWindow();
    }

    private boolean contains(MotionEvent event, int index) {
        return event.getX(index) >= 0 && event.getX(index) < getWidth()
                && event.getY(index) >= 0 && event.getY(index) < getHeight();
    }

    private void repeatClick() {
        if (pointerId < 0 || !isShown() || !hasWindowFocus() || !isEnabled()) {
            cancelPress();
            return;
        }
        repeated = true;
        callOnClick();
        if (pointerId >= 0) {
            postDelayed(repeat, ViewConfiguration.getKeyRepeatDelay());
        }
    }

    private void cancelPress() {
        if (pointerId < 0) {
            return;
        }
        pointerId = -1;
        removeCallbacks(repeat);
        setPressed(false);
        pressState.onPressed(false);
    }
}
