package com.limelight.ui;

import android.animation.ValueAnimator;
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
import android.widget.Button;
import android.widget.EditText;
import android.widget.ImageButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.widget.TooltipCompat;
import androidx.core.view.OneShotPreDrawListener;
import androidx.core.view.ViewCompat;
import androidx.core.view.WindowInsetsCompat;
import androidx.core.view.WindowInsetsControllerCompat;

import com.limelight.R;
import com.limelight.customkeys.KeyNames;
import com.limelight.customkeys.RecorderKeyboard;

import java.util.ArrayList;
import java.util.List;

/** A fixed toolbar which expands the search controls inside the current dialog. */
public final class InlineSearch extends LinearLayout {
    private final LinearLayout actions;
    private final LinearLayout controls;
    private final LinearLayout fieldRow;
    private final EditText field;
    private final ImageButton search;
    private final ImageView searchGlyph;
    private final Runnable onFilterChanged;
    private final List<Integer> pressed = new ArrayList<>();
    private final List<String> pressedNames = new ArrayList<>();
    private boolean pressMode;
    private final List<View> secondaryActions = new ArrayList<>();
    private View compactTitle;
    private View overflow;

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

        fieldRow = new LinearLayout(context);
        fieldRow.setGravity(Gravity.CENTER_VERTICAL);
        fieldRow.setBackgroundResource(R.drawable.bg_search_bar);
        fieldRow.setId(R.id.find_field_host);
        controls.addView(fieldRow, new LayoutParams(LayoutParams.MATCH_PARENT, LayoutParams.WRAP_CONTENT));
        field = SearchField.create(context, text -> onFilterChanged.run(), this::close);
        field.setTag("inline_search_field");
        field.setBackground(null);
        field.setCompoundDrawablesRelative(null, null, null, null);
        field.setOnClickListener(view -> {
            if (isOpen() && !pressMode) {
                focusSearch();
            }
        });
        searchGlyph = new ImageView(context);
        searchGlyph.setImageResource(R.drawable.ic_ck_search);
        searchGlyph.setImageTintList(ColorStateList.valueOf(Dialogs.color(context, R.attr.saOnSurfaceVariant)));
        searchGlyph.setImportantForAccessibility(View.IMPORTANT_FOR_ACCESSIBILITY_NO);
        int glyphSize = (int) Dialogs.dp(context, 24);
        LayoutParams glyphParams = new LayoutParams(glyphSize, glyphSize);
        glyphParams.setMarginStart((int) Dialogs.dp(context, 12));
        fieldRow.addView(searchGlyph, glyphParams);
        field.setOnEditorActionListener((view, actionId, event) -> {
            hideKeyboard();
            return true;
        });
        fieldRow.addView(field, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        if (allowPressMode) {
            addPressMode(fieldRow);
        }

    }

    public void setTitle(CharSequence title) {
        TextView label = new TextView(getContext());
        androidx.core.widget.TextViewCompat.setTextAppearance(label, R.style.TextAppearance_SuperArtemis_TitleMedium);
        label.setText(title);
        int space = (int) Dialogs.dp(getContext(), 16);
        label.setPaddingRelative(space, space / 2, 0, space / 2);
        actions.addView(label, 0, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
    }

    /** Puts the title and search actions in one row. Pressed-key controls can expand below it. */
    public InlineSearch compactHeader(int icon, CharSequence title) {
        return compactHeader(icon, title, 0);
    }

    public InlineSearch compactHeader(int icon, CharSequence title, int returnLabel) {
        return compactHeader(icon, title, returnLabel, 0, null);
    }

    public InlineSearch compactHeader(int icon, CharSequence title, int returnLabel,
                                      int parentLabel, Runnable openParent) {
        setId(R.id.dialog_search_header);
        Context context = getContext();
        int side = (int) Dialogs.dp(context, 16);
        int vertical = (int) Dialogs.dp(context, 8);
        setPaddingRelative(side, vertical, side, vertical);
        compactTitle = Dialogs.compactTitle(context, openParent == null ? icon : 0, title);
        compactTitle.setPadding(0, 0, 0, 0);
        actions.addView(compactTitle, 0, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        controls.removeView(fieldRow);
        actions.addView(fieldRow, 1, new LayoutParams(0, LayoutParams.WRAP_CONTENT, 1f));
        fieldRow.setVisibility(GONE);
        android.content.res.Configuration configuration = getResources().getConfiguration();
        if (secondaryActions.size() > 1 && (configuration.screenWidthDp < 380 || configuration.fontScale >= 1.4f)) {
            installOverflow();
        }
        int touchSize = Math.round(Dialogs.dp(context, 48));
        if (returnLabel != 0) {
            if (openParent != null && (configuration.screenWidthDp < 400 || configuration.fontScale >= 1.4f)) {
                ImageButton resume = iconButton(context, R.drawable.ic_ck_play_arrow, returnLabel, () -> { });
                resume.setId(R.id.dialog_return_action);
                actions.addView(resume, new LayoutParams(touchSize, touchSize));
            } else {
                actions.addView(Dialogs.headerAction(context, returnLabel));
            }
        }
        if (openParent != null) {
            ImageButton back = iconButton(context, R.drawable.ic_ck_arrow_back, parentLabel, openParent);
            back.getDrawable().mutate().setAutoMirrored(true);
            actions.addView(back, 0, new LayoutParams(touchSize, touchSize));
        }
        actions.setMinimumHeight((int) Dialogs.dp(context, 56));
        return this;
    }

    private void installOverflow() {
        Context context = getContext();
        List<View> collapsed = new ArrayList<>();
        boolean veryNarrow = getResources().getConfiguration().screenWidthDp < 320
                || getResources().getConfiguration().fontScale >= 1.4f;
        for (View action : secondaryActions) {
            if (action != search && (veryNarrow || !(action instanceof Button))) {
                actions.removeView(action);
                collapsed.add(action);
            }
        }
        if (collapsed.isEmpty()) {
            return;
        }
        ImageButton more = iconButton(context, R.drawable.ic_sa_more_horiz, R.string.dialog_more_actions, () -> { });
        int size = (int) Dialogs.dp(context, 48);
        actions.addView(more, new LayoutParams(size, size));
        more.setOnClickListener(anchor -> {
            android.widget.PopupMenu menu = new android.widget.PopupMenu(context, anchor);
            for (int i = 0; i < collapsed.size(); i++) {
                View action = collapsed.get(i);
                menu.getMenu().add(0, i, i, action.getContentDescription()).setEnabled(action.isEnabled());
            }
            menu.setOnMenuItemClickListener(item -> collapsed.get(item.getItemId()).performClick());
            menu.show();
        });
        overflow = more;
    }

    private void showCompactSearch(boolean open) {
        if (compactTitle == null) {
            return;
        }
        compactTitle.setVisibility(open ? GONE : VISIBLE);
        fieldRow.setVisibility(open ? VISIBLE : GONE);
        if (overflow != null) {
            overflow.setVisibility(open ? GONE : VISIBLE);
        }
        for (View view : secondaryActions) {
            if (view != search) {
                view.setVisibility(open ? GONE : VISIBLE);
            }
        }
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
        secondaryActions.add(button);
        return button;
    }

    public Button addReset(int description, Runnable action) {
        Button button = Dialogs.outlinedAction(getContext(), R.string.game_menu_editor_reset);
        CharSequence label = getResources().getText(description);
        button.setContentDescription(label);
        TooltipCompat.setTooltipText(button, label);
        button.setOnClickListener(view -> action.run());
        actions.addView(button);
        secondaryActions.add(button);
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
        dialog.getWindow().clearFlags(WindowManager.LayoutParams.FLAG_ALT_FOCUSABLE_IM);
        dialog.getWindow().setSoftInputMode(WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        Runnable back = () -> {
            if (isOpen()) {
                close();
            } else {
                otherwise.run();
            }
        };
        Dialogs.bindReturn(dialog, back);
        handleBack(dialog, back);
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
        int[] origin = new int[2];
        search.getLocationOnScreen(origin);
        controls.setVisibility(VISIBLE);
        showCompactSearch(true);
        search.setImageResource(R.drawable.ic_sa_close);
        label(search, R.string.find_close);
        if (compactTitle != null && (Build.VERSION.SDK_INT < 26 || ValueAnimator.areAnimatorsEnabled())) {
            searchGlyph.animate().cancel();
            field.animate().cancel();
            field.setAlpha(0f);
            OneShotPreDrawListener.add(searchGlyph, () -> {
                if (!isOpen()) {
                    return;
                }
                int[] destination = new int[2];
                searchGlyph.getLocationOnScreen(destination);
                searchGlyph.setTranslationX(origin[0] + search.getWidth() / 2f
                        - destination[0] - searchGlyph.getWidth() / 2f);
                searchGlyph.animate().translationX(0f).setDuration(160).start();
                field.animate().alpha(1f).setDuration(160).start();
            });
        }
        search.setSelected(true);
        if (!pressMode) {
            focusSearch();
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
        showCompactSearch(false);
        searchGlyph.animate().cancel();
        searchGlyph.setTranslationX(0f);
        field.animate().cancel();
        field.setAlpha(1f);
        search.setImageResource(R.drawable.ic_ck_search);
        label(search, R.string.find_search_row);
        search.setSelected(false);
        search.requestFocus();
        field.setText("");
        onFilterChanged.run();
    }

    private void focusSearch() {
        field.requestFocus();
        field.post(() -> {
            if (!isOpen() || pressMode || !field.hasFocus() || !field.isAttachedToWindow()) {
                return;
            }
            WindowInsetsControllerCompat insets = ViewCompat.getWindowInsetsController(field);
            if (insets != null) {
                insets.show(WindowInsetsCompat.Type.ime());
            } else {
                Dialogs.openKeyboard(field);
            }
        });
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
