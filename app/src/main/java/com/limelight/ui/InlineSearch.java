package com.limelight.ui;

import android.animation.LayoutTransition;
import android.app.AlertDialog;
import android.content.Context;
import android.content.res.ColorStateList;
import android.os.Build;
import android.view.Gravity;
import android.view.KeyEvent;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.inputmethod.InputMethodManager;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.TooltipCompat;

import com.limelight.R;
import com.limelight.customkeys.KeyNames;
import com.limelight.customkeys.RecorderKeyboard;

import java.util.ArrayList;
import java.util.List;

/** A fixed toolbar which expands the search controls inside the current dialog. */
public final class InlineSearch extends LinearLayout {
    private final LinearLayout actions;
    private final LinearLayout controls;
    private final EditText field;
    private final ImageButton search;
    private final Runnable onFilterChanged;
    private final List<Integer> pressed = new ArrayList<>();
    private final List<String> pressedNames = new ArrayList<>();
    private boolean pressMode;

    public InlineSearch(Context context, boolean allowPressMode, Runnable onFilterChanged) {
        super(context);
        this.onFilterChanged = onFilterChanged;
        setOrientation(VERTICAL);
        int padding = (int) Dialogs.dp(context, 8);
        setPadding(padding, 0, padding, 0);

        actions = new LinearLayout(context);
        actions.setGravity(Gravity.END | Gravity.CENTER_VERTICAL);
        addView(actions);
        search = addAction(R.drawable.ic_ck_search, R.string.find_search_row, this::toggle);

        controls = new LinearLayout(context);
        controls.setOrientation(VERTICAL);
        controls.setVisibility(GONE);
        addView(controls);

        LinearLayout fieldRow = new LinearLayout(context);
        fieldRow.setGravity(Gravity.CENTER_VERTICAL);
        fieldRow.setBackgroundResource(R.drawable.bg_search_bar);
        fieldRow.setId(R.id.find_field_host);
        controls.addView(fieldRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        field = SearchField.create(context, text -> onFilterChanged.run(), this::close);
        field.setTag("inline_search_field");
        field.setBackground(null);
        field.setOnEditorActionListener((view, actionId, event) -> {
            hideKeyboard();
            return true;
        });
        fieldRow.addView(field, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        if (allowPressMode) {
            addPressMode(fieldRow);
        }

        LayoutTransition transition = new LayoutTransition();
        transition.setDuration(160);
        transition.disableTransitionType(LayoutTransition.DISAPPEARING);
        setLayoutTransition(transition);
    }

    public void setTitle(CharSequence title) {
        TextView label = new TextView(getContext());
        androidx.core.widget.TextViewCompat.setTextAppearance(label, R.style.TextAppearance_SuperArtemis_TitleMedium);
        label.setText(title);
        int space = (int) Dialogs.dp(getContext(), 16);
        label.setPaddingRelative(space, space / 2, 0, space / 2);
        actions.addView(label, 0, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
    }

    public LinearLayout withContent(View content) {
        LinearLayout container = new LinearLayout(getContext());
        container.setOrientation(VERTICAL);
        container.addView(this, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        ViewGroup.LayoutParams contentParams = content.getLayoutParams();
        int height = contentParams == null ? LayoutParams.WRAP_CONTENT : contentParams.height;
        container.addView(content, new LayoutParams(LayoutParams.MATCH_PARENT, height, 1f));
        return container;
    }

    public ImageButton addAction(int icon, int label, Runnable onClick) {
        ImageButton button = iconButton(getContext(), icon, label, onClick);
        int size = (int) Dialogs.dp(getContext(), 48);
        actions.addView(button, new LayoutParams(size, size));
        return button;
    }

    public static ImageButton iconButton(Context context, int icon, int label, Runnable onClick) {
        ImageButton button = new ImageButton(context);
        button.setImageResource(icon);
        button.setImageTintList(ColorStateList.valueOf(Dialogs.color(context, R.attr.saOnSurface)));
        button.setBackgroundResource(R.drawable.bg_button_text);
        label(button, label);
        button.setOnClickListener(view -> onClick.run());
        return button;
    }

    private static void label(ImageButton button, int res) {
        String text = button.getContext().getString(res);
        button.setContentDescription(text);
        TooltipCompat.setTooltipText(button, text);
    }

    public boolean matches(CharSequence label, CharSequence detail, List<Integer> keys) {
        return !isOpen() || KeySearch.matches(label, detail, keys, field.getText().toString(),
                pressMode ? pressed : null);
    }

    public boolean isOpen() {
        return controls.getVisibility() == VISIBLE;
    }

    public void attach(AlertDialog dialog) {
        attach(dialog, dialog::onBackPressed);
    }

    void attach(AlertDialog dialog, Runnable otherwise) {
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        handleBack(dialog, () -> {
            if (isOpen()) {
                close();
            } else {
                otherwise.run();
            }
        });
    }

    static void handleBack(AlertDialog dialog, Runnable onBack) {
        handleBack(dialog, onBack, null);
    }

    static void handleBack(AlertDialog dialog, Runnable onBack, android.content.DialogInterface.OnKeyListener otherKeys) {
        dialog.setOnKeyListener((target, key, event) -> {
            if (key != KeyEvent.KEYCODE_BACK) {
                return otherKeys != null && otherKeys.onKey(target, key, event);
            }
            if (event.getAction() == KeyEvent.ACTION_UP && !event.isCanceled()) {
                onBack.run();
            }
            return true;
        });
        if (Build.VERSION.SDK_INT >= 33) {
            SearchBackCallback.register(dialog, onBack);
        }
    }

    private void toggle() {
        if (isOpen()) {
            close();
            return;
        }
        controls.setVisibility(VISIBLE);
        label(search, R.string.find_close);
        search.setSelected(true);
        if (!pressMode) {
            Dialogs.openKeyboard(field);
        }
        onFilterChanged.run();
    }

    public void close() {
        if (!isOpen()) {
            return;
        }
        hideKeyboard();
        field.clearFocus();
        controls.setVisibility(GONE);
        label(search, R.string.find_search_row);
        search.setSelected(false);
        search.requestFocus();
        field.setText("");
        onFilterChanged.run();
    }

    private void hideKeyboard() {
        InputMethodManager keyboard = (InputMethodManager) getContext().getSystemService(Context.INPUT_METHOD_SERVICE);
        if (keyboard != null) {
            keyboard.hideSoftInputFromWindow(field.getWindowToken(), 0);
        }
    }

    private void addPressMode(LinearLayout fieldRow) {
        Context context = getContext();
        int size = (int) Dialogs.dp(context, 48);
        ScrollView keyboard = new ScrollView(context);
        keyboard.setVisibility(GONE);
        keyboard.setTag(Dialogs.NO_SCROLL_EDGES);
        controls.addView(keyboard, new LayoutParams(LayoutParams.MATCH_PARENT,
                (int) Dialogs.dp(context, ChoiceList.isShortWindow(context) ? 96 : 176)));

        LinearLayout panel = new LinearLayout(context);
        panel.setOrientation(VERTICAL);
        keyboard.addView(panel);
        LinearLayout pressedRow = new LinearLayout(context);
        pressedRow.setGravity(Gravity.CENTER_VERTICAL);
        panel.addView(pressedRow);
        TextView description = new TextView(context);
        description.setAccessibilityLiveRegion(View.ACCESSIBILITY_LIVE_REGION_POLITE);
        description.setText(R.string.find_press_hint);
        pressedRow.addView(description, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        TextView clear = new android.widget.Button(context);
        clear.setText(R.string.find_clear);
        clear.setOnClickListener(view -> {
            pressed.clear();
            pressedNames.clear();
            description.setText(R.string.find_press_hint);
            onFilterChanged.run();
        });
        pressedRow.addView(clear);

        ImageButton mode = iconButton(context, R.drawable.ic_ck_keyboard, R.string.find_mode_press, () -> { });
        fieldRow.addView(mode, new LayoutParams(size, size));
        mode.setOnClickListener(view -> {
            pressMode = !pressMode;
            keyboard.setVisibility(pressMode ? VISIBLE : GONE);
            field.setEnabled(!pressMode);
            mode.setImageResource(pressMode ? R.drawable.ic_ck_search : R.drawable.ic_ck_keyboard);
            label(mode, pressMode ? R.string.find_mode_type : R.string.find_mode_press);
            if (pressMode) {
                hideKeyboard();
                if (panel.getChildCount() == 1) {
                    KeyNames names = new KeyNames(context);
                    panel.addView(RecorderKeyboard.build(context, names, vk -> {
                        int normalized = KeySearch.normalize(vk);
                        if (!pressed.contains(normalized)) {
                            pressed.add(normalized);
                            pressedNames.add(KeySearch.keyName(vk, names));
                            description.setText(android.text.TextUtils.join(" + ", pressedNames));
                            onFilterChanged.run();
                        }
                    }));
                }
            } else {
                Dialogs.openKeyboard(field);
            }
            onFilterChanged.run();
        });
    }

    @androidx.annotation.RequiresApi(33)
    private static final class SearchBackCallback {
        static void register(AlertDialog dialog, Runnable onBack) {
            android.window.OnBackInvokedCallback callback = onBack::run;
            dialog.getOnBackInvokedDispatcher().registerOnBackInvokedCallback(
                    android.window.OnBackInvokedDispatcher.PRIORITY_DEFAULT, callback);
            dialog.getWindow().getDecorView().addOnAttachStateChangeListener(new OnAttachStateChangeListener() {
                @Override
                public void onViewAttachedToWindow(View view) {
                }

                @Override
                public void onViewDetachedFromWindow(View view) {
                    dialog.getOnBackInvokedDispatcher().unregisterOnBackInvokedCallback(callback);
                }
            });
        }
    }
}
