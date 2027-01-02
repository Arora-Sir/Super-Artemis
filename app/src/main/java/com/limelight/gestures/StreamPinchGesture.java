package com.limelight.gestures;

import android.view.KeyEvent;
import android.view.MotionEvent;

import com.limelight.nvstream.jni.MoonBridge;

/** Keeps host-app zoom and local viewport zoom separate within a touch sequence. */
public final class StreamPinchGesture {
    public interface Target {
        void claim(MotionEvent event);
        void viewport(float previousX, float previousY, float x, float y, float scale);
        boolean hostTouch(byte action, int id, float x, float y, float pressure);
        void cancelHostTouch();
        void hostWheelZoom(short delta, boolean controlAlreadyDown, float x, float y);
    }

    private enum Owner { NONE, SCROLL, VIEWPORT_PENDING, VIEWPORT, HOST_TOUCH, HOST_WHEEL, DRAIN }
    private static final long LANDING_WINDOW_MS = 450;
    private static final double WHEEL_STEP = 0.16;
    private final Target target;
    private final float slop;
    private Owner owner = Owner.NONE;
    private int candidates;
    private final int[] startingIds = new int[2];
    private final float[] startingX = new float[2];
    private final float[] startingY = new float[2];
    private float previousX, previousY, previousSpan;
    private double wheelRemainder;

    public StreamPinchGesture(float slop, Target target) {
        this.slop = slop;
        this.target = target;
    }

    public boolean ownsTouch() {
        return owner != Owner.NONE && owner != Owner.SCROLL;
    }

    public void cancel() {
        if (owner == Owner.HOST_TOUCH) {
            target.cancelHostTouch();
        }
        owner = Owner.NONE;
        candidates = 0;
        wheelRemainder = 0;
    }

    public boolean onTouch(MotionEvent event, boolean allowLocal, boolean allowRemote) {
        int action = event.getActionMasked();
        int count = event.getPointerCount();
        switch (action) {
            case MotionEvent.ACTION_DOWN:
                cancel();
                return false;
            case MotionEvent.ACTION_POINTER_DOWN:
                boolean timely = event.getEventTime() - event.getDownTime() <= LANDING_WINDOW_MS;
                boolean local = count == 3 && allowLocal && timely && allFingers(event);
                if (ownsTouch()) {
                    boolean wasHostPinch = owner == Owner.HOST_TOUCH || owner == Owner.HOST_WHEEL;
                    if (owner == Owner.HOST_TOUCH) {
                        target.cancelHostTouch();
                    }
                    owner = local && wasHostPinch ? Owner.VIEWPORT_PENDING : Owner.DRAIN;
                    if (owner == Owner.VIEWPORT_PENDING) {
                        begin(event);
                    }
                    return true;
                }
                candidates = 0;
                if (local || (count == 2 && allowRemote && timely && owner != Owner.SCROLL && allFingers(event))) {
                    owner = Owner.NONE;
                    begin(event);
                }
                return false;
            case MotionEvent.ACTION_MOVE:
                return move(event);
            case MotionEvent.ACTION_POINTER_UP:
                boolean claimed = ownsTouch();
                if (owner == Owner.HOST_TOUCH) {
                    for (int i = 0; i < count; i++) {
                        sendContact(event, i, MoonBridge.LI_TOUCH_EVENT_UP);
                    }
                }
                candidates = 0;
                if (claimed) {
                    owner = Owner.DRAIN;
                }
                return claimed;
            case MotionEvent.ACTION_CANCEL:
            case MotionEvent.ACTION_UP:
                boolean consumed = ownsTouch();
                cancel();
                return consumed;
            default:
                return ownsTouch();
        }
    }

    private boolean move(MotionEvent event) {
        if (owner == Owner.DRAIN) {
            return true;
        }
        if (candidates == 0 || event.getPointerCount() != candidates) {
            return ownsTouch();
        }
        float x = center(event, true);
        float y = center(event, false);
        float currentSpan = span(event);
        if (previousSpan <= 0 || currentSpan <= 0) {
            remember(x, y, currentSpan);
            return ownsTouch();
        }
        float movement = (float) Math.hypot(x - previousX, y - previousY);
        float spread = Math.abs(currentSpan - previousSpan);
        if (owner == Owner.NONE || owner == Owner.VIEWPORT_PENDING) {
            if (candidates == 2) {
                // An off-center pinch moves its midpoint too. Prefer changing span unless the fingers move together.
                if (spread <= slop || spread <= movement * 0.7f) {
                    if (movement > slop * 1.5f && spread <= movement * 0.7f) {
                        owner = Owner.SCROLL;
                        candidates = 0;
                        return false;
                    }
                    return true;
                }
            } else if (Math.max(movement, spread) <= slop) {
                return owner == Owner.VIEWPORT_PENDING;
            }

            boolean alreadyClaimed = owner == Owner.VIEWPORT_PENDING;
            owner = candidates == 3 ? Owner.VIEWPORT : Owner.HOST_WHEEL;
            if (!alreadyClaimed) {
                target.claim(event);
            }
            if (owner == Owner.HOST_WHEEL && startHostTouch(event)) {
                owner = Owner.HOST_TOUCH;
            }
        }

        float scale = currentSpan / previousSpan;
        if (owner == Owner.VIEWPORT) {
            target.viewport(previousX, previousY, x, y, scale);
        } else if (owner == Owner.HOST_TOUCH) {
            for (int i = 0; i < candidates; i++) {
                if (!sendContact(event, i, MoonBridge.LI_TOUCH_EVENT_MOVE)) {
                    target.cancelHostTouch();
                    owner = Owner.DRAIN;
                    break;
                }
            }
        } else if (owner == Owner.HOST_WHEEL) {
            wheelRemainder += Math.log(scale) / WHEEL_STEP;
            int steps = Math.max(-4, Math.min(4, (int) wheelRemainder));
            if (steps != 0) {
                wheelRemainder -= steps;
                target.hostWheelZoom((short) (steps * 120),
                        (event.getMetaState() & KeyEvent.META_CTRL_ON) != 0, x, y);
            }
        }
        remember(x, y, currentSpan);
        return true;
    }

    private boolean startHostTouch(MotionEvent event) {
        for (int i = 0; i < candidates; i++) {
            int index = event.findPointerIndex(startingIds[i]);
            if (index < 0 || !target.hostTouch(MoonBridge.LI_TOUCH_EVENT_DOWN, startingIds[i],
                    startingX[i], startingY[i], event.getPressure(index))) {
                if (i > 0) {
                    target.cancelHostTouch();
                }
                return false;
            }
        }
        return true;
    }

    private boolean sendContact(MotionEvent event, int index, byte action) {
        return target.hostTouch(action, event.getPointerId(index), event.getX(index),
                event.getY(index), event.getPressure(index));
    }

    private void begin(MotionEvent event) {
        candidates = event.getPointerCount();
        remember(center(event, true), center(event, false), span(event));
        if (candidates == 2) {
            for (int i = 0; i < candidates; i++) {
                startingIds[i] = event.getPointerId(i);
                startingX[i] = event.getX(i);
                startingY[i] = event.getY(i);
            }
        }
    }

    private void remember(float x, float y, float span) {
        previousX = x;
        previousY = y;
        previousSpan = span;
    }

    private static boolean allFingers(MotionEvent event) {
        for (int i = 0; i < event.getPointerCount(); i++) {
            if (event.getToolType(i) != MotionEvent.TOOL_TYPE_FINGER) {
                return false;
            }
        }
        return true;
    }

    private static float center(MotionEvent event, boolean horizontal) {
        float total = 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            total += horizontal ? event.getX(i) : event.getY(i);
        }
        return total / event.getPointerCount();
    }

    private static float span(MotionEvent event) {
        float x = center(event, true);
        float y = center(event, false);
        float distances = 0;
        for (int i = 0; i < event.getPointerCount(); i++) {
            distances += (float) Math.hypot(event.getX(i) - x, event.getY(i) - y);
        }
        return distances / event.getPointerCount();
    }
}
