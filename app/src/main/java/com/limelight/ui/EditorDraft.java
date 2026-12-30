package com.limelight.ui;

import android.app.AlertDialog;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.Window;
import android.widget.Button;

import androidx.appcompat.view.WindowCallbackWrapper;

import com.limelight.R;

import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Objects;
import java.util.function.Consumer;
import java.util.function.Supplier;

/** Records complete editor actions and confirms before abandoning an unsaved draft. */
public final class EditorDraft<T> {
    private final Supplier<T> snapshot;
    private final Consumer<T> restore;
    private final Deque<T> undo = new ArrayDeque<>();
    private final T initial;
    private T latest;
    private Button undoButton;
    private boolean confirming;
    private java.util.function.BooleanSupplier pending = () -> false;

    public EditorDraft(Supplier<T> snapshot, Consumer<T> restore) {
        this.snapshot = snapshot;
        this.restore = restore;
        initial = snapshot.get();
        latest = initial;
    }

    public void changed() {
        T current = snapshot.get();
        if (!Objects.equals(latest, current)) {
            undo.push(latest);
            latest = current;
        }
        updateUndo();
    }

    private void undo() {
        T previous = undo.pollFirst();
        if (previous != null) {
            latest = previous;
            restore.accept(previous);
        }
        updateUndo();
    }

    private void updateUndo() {
        if (undoButton != null) {
            undoButton.setEnabled(!undo.isEmpty());
        }
    }

    public void includePendingChanges(java.util.function.BooleanSupplier pending) {
        this.pending = pending;
    }

    public void bind(AlertDialog dialog, InlineSearch search) {
        bind(dialog, search, null);
    }

    public void bind(AlertDialog dialog, InlineSearch search, android.content.DialogInterface.OnKeyListener otherKeys) {
        undoButton = dialog.getButton(AlertDialog.BUTTON_NEUTRAL);
        if (undoButton != null) {
            undoButton.setOnClickListener(view -> undo());
        }
        updateUndo();
        Runnable close = () -> requestClose(dialog);
        Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        if (cancel != null) {
            cancel.setOnClickListener(view -> close.run());
        }
        if (search != null) {
            search.attach(dialog, close);
        } else {
            InlineSearch.handleBack(dialog, close, otherKeys);
        }

        dialog.setCancelable(false);
        Window window = dialog.getWindow();
        View decor = window.getDecorView();
        int slop = ViewConfiguration.get(dialog.getContext()).getScaledWindowTouchSlop();
        window.setCallback(new WindowCallbackWrapper(window.getCallback()) {
            @Override
            public boolean dispatchTouchEvent(MotionEvent event) {
                int action = event.getActionMasked();
                if (action == MotionEvent.ACTION_OUTSIDE || action == MotionEvent.ACTION_DOWN
                        && (event.getX() < -slop || event.getY() < -slop
                        || event.getX() > decor.getWidth() + slop || event.getY() > decor.getHeight() + slop)) {
                    close.run();
                    return true;
                }
                return super.dispatchTouchEvent(event);
            }
        });
    }

    private void requestClose(AlertDialog dialog) {
        if (confirming) {
            return;
        }
        if (!pending.getAsBoolean() && Objects.equals(initial, snapshot.get())) {
            dialog.dismiss();
            return;
        }
        confirming = true;
        new AlertDialog.Builder(dialog.getContext())
                .setMessage(R.string.editor_discard_changes)
                .setNegativeButton(R.string.editor_keep_editing, null)
                .setPositiveButton(R.string.editor_discard, (prompt, which) -> dialog.dismiss())
                .setOnDismissListener(prompt -> confirming = false)
                .show();
    }
}
