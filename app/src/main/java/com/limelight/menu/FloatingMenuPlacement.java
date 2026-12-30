package com.limelight.menu;

import android.annotation.SuppressLint;
import android.content.SharedPreferences;
import android.graphics.PointF;
import android.graphics.RectF;
import android.view.ViewTreeObserver;

import java.util.ArrayList;
import java.util.List;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;

import androidx.core.graphics.Insets;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;

public final class FloatingMenuPlacement {
    public static final String REMEMBER_POSITION = "remember_floating_menu_position";
    public static final String RESET_POSITION = "reset_floating_menu_position";
    private static final String POSITION_X = "floating_menu_position_x";
    private static final String POSITION_Y = "floating_menu_position_y";

    private final View button;
    private final ViewGroup parent;
    private final SharedPreferences prefs;
    public interface Obstructions {
        void collect(List<RectF> out);
    }

    private final Obstructions obstructions;
    private final List<RectF> occupied = new ArrayList<>();
    private final ViewTreeObserver.OnGlobalLayoutListener layoutListener = this::applyPosition;
    private final float fallbackZ;
    private final int slop;
    private float fractionX;
    private float fractionY;
    private boolean positioned;
    private float touchX;
    private float touchY;
    private float originX;
    private float originY;
    private boolean dragging;

    @SuppressLint("ClickableViewAccessibility")
    public FloatingMenuPlacement(View button, SharedPreferences prefs, Runnable click, Obstructions obstructions) {
        this.button = button;
        this.parent = (ViewGroup) button.getParent();
        this.prefs = prefs;
        this.obstructions = obstructions;
        fallbackZ = 10000f * button.getResources().getDisplayMetrics().density;
        slop = ViewConfiguration.get(button.getContext()).getScaledTouchSlop();
        if (prefs.getBoolean(REMEMBER_POSITION, false)) {
            fractionX = prefs.getFloat(POSITION_X, Float.NaN);
            fractionY = prefs.getFloat(POSITION_Y, Float.NaN);
            positioned = validFraction(fractionX) && validFraction(fractionY);
        }
        button.setOnClickListener(view -> click.run());
        button.setOnTouchListener((view, event) -> onTouch(event));
        parent.getViewTreeObserver().addOnGlobalLayoutListener(layoutListener);
        applyPosition();
    }

    public void close() {
        if (parent.getViewTreeObserver().isAlive()) {
            parent.getViewTreeObserver().removeOnGlobalLayoutListener(layoutListener);
        }
    }

    public void reset() {
        clearSavedPosition(prefs);
        positioned = false;
        applyPosition();
    }

    private boolean onTouch(MotionEvent event) {
        switch (event.getActionMasked()) {
            case MotionEvent.ACTION_DOWN:
                touchX = event.getRawX();
                touchY = event.getRawY();
                originX = button.getX();
                originY = button.getY();
                dragging = false;
                return true;
            case MotionEvent.ACTION_MOVE:
                float dx = event.getRawX() - touchX;
                float dy = event.getRawY() - touchY;
                dragging |= Math.hypot(dx, dy) > slop;
                if (dragging) {
                    Bounds bounds = new Bounds();
                    updatePosition(clamp(originX + dx, bounds.left, bounds.right),
                            clamp(originY + dy, bounds.top, bounds.bottom), fallbackZ);
                }
                return true;
            case MotionEvent.ACTION_UP:
                if (dragging) {
                    Bounds bounds = new Bounds();
                    placeClearOfBars(button.getX(), button.getY(), bounds);
                    fractionX = fraction(button.getX(), bounds.left, bounds.right);
                    fractionY = fraction(button.getY(), bounds.top, bounds.bottom);
                    positioned = true;
                    dragging = false;
                    if (prefs.getBoolean(REMEMBER_POSITION, false)) {
                        prefs.edit().putFloat(POSITION_X, fractionX).putFloat(POSITION_Y, fractionY).apply();
                    }

                } else {
                    button.performClick();
                }
                return true;
            case MotionEvent.ACTION_CANCEL:
                dragging = false;
                applyPosition();
                return true;
            default:
                return true;
        }
    }

    private void applyPosition() {
        if (dragging || button.getVisibility() != View.VISIBLE || button.getWidth() == 0 || parent.getWidth() == 0) {
            return;
        }
        Bounds bounds = new Bounds();
        float x = positioned ? bounds.left + fractionX * (bounds.right - bounds.left) : button.getLeft();
        float y = positioned ? bounds.top + fractionY * (bounds.bottom - bounds.top) : button.getTop();
        placeClearOfBars(x, y, bounds);
    }

    private void placeClearOfBars(float x, float y, Bounds bounds) {
        occupied.clear();
        obstructions.collect(occupied);
        float width = button.getWidth();
        float height = button.getHeight();
        x = clamp(x, bounds.left, bounds.right);
        y = clamp(y, bounds.top, bounds.bottom);
        if (isClear(x, y, width, height, occupied)) {
            updatePosition(x, y, 0f);
            return;
        }
        PointF position = nearestClearPosition(x, y, width, height,
                new RectF(bounds.left, bounds.top, bounds.right, bounds.bottom), occupied);
        if (position != null) {
            updatePosition(position.x, position.y, 0f);
        } else {
            // A densely filled tiny viewport can have no free rectangle.
            updatePosition(x, y, fallbackZ);
        }
    }

    private void updatePosition(float x, float y, float z) {
        if (button.getX() != x) {
            button.setX(x);
        }
        if (button.getY() != y) {
            button.setY(y);
        }
        if (button.getTranslationZ() != z) {
            button.setTranslationZ(z);
        }
    }

    static PointF nearestClearPosition(float x, float y, float width, float height,
                                       RectF travel, List<RectF> obstacles) {
        x = clamp(x, travel.left, travel.right);
        y = clamp(y, travel.top, travel.bottom);
        if (isClear(x, y, width, height, obstacles)) {
            return new PointF(x, y);
        }

        // The nearest clear top-left point lies at the requested coordinate or an obstacle edge on each axis.
        float[] xs = new float[3 + obstacles.size() * 2];
        float[] ys = new float[xs.length];
        xs[0] = x;
        ys[0] = y;
        xs[1] = travel.left;
        ys[1] = travel.top;
        xs[2] = travel.right;
        ys[2] = travel.bottom;
        int edge = 3;
        for (RectF obstacle : obstacles) {
            xs[edge] = (float) Math.floor(obstacle.left - width);
            ys[edge++] = (float) Math.floor(obstacle.top - height);
            xs[edge] = (float) Math.ceil(obstacle.right);
            ys[edge++] = (float) Math.ceil(obstacle.bottom);
        }
        float distance = Float.POSITIVE_INFINITY;
        PointF nearest = null;
        for (float candidateX : xs) {
            if (candidateX < travel.left || candidateX > travel.right) {
                continue;
            }
            for (float candidateY : ys) {
                float dx = candidateX - x;
                float dy = candidateY - y;
                float candidateDistance = dx * dx + dy * dy;
                if (candidateY >= travel.top && candidateY <= travel.bottom && candidateDistance < distance
                        && isClear(candidateX, candidateY, width, height, obstacles)) {
                    if (nearest == null) {
                        nearest = new PointF();
                    }
                    nearest.set(candidateX, candidateY);
                    distance = candidateDistance;
                }
            }
        }
        return nearest;
    }

    private static boolean isClear(float x, float y, float width, float height, List<RectF> obstacles) {
        for (RectF obstacle : obstacles) {
            if (x < obstacle.right && x + width > obstacle.left && y < obstacle.bottom && y + height > obstacle.top) {
                return false;
            }
        }
        return true;
    }

    public static void clearSavedPosition(SharedPreferences prefs) {
        prefs.edit().remove(POSITION_X).remove(POSITION_Y).apply();
    }

    private static boolean validFraction(float value) {
        return value >= 0f && value <= 1f;
    }

    static float fraction(float value, float low, float high) {
        return high > low ? (clamp(value, low, high) - low) / (high - low) : 0f;
    }

    private static float clamp(float value, float low, float high) {
        return Math.max(low, Math.min(value, high));
    }

    private final class Bounds {
        private final int left;
        private final int top;
        private final int right;
        private final int bottom;

        private Bounds() {
            WindowInsetsCompat insets = ViewCompat.getRootWindowInsets(parent);
            Insets edges = insets != null
                    ? insets.getInsets(WindowInsetsCompat.Type.systemBars() | WindowInsetsCompat.Type.displayCutout())
                    : Insets.NONE;
            left = Math.max(parent.getPaddingLeft(), edges.left);
            top = Math.max(parent.getPaddingTop(), edges.top);
            right = Math.max(left, parent.getWidth() - Math.max(parent.getPaddingRight(), edges.right) - button.getWidth());
            bottom = Math.max(top, parent.getHeight() - Math.max(parent.getPaddingBottom(), edges.bottom) - button.getHeight());
        }
    }
}
