package com.limelight.gestures;
import androidx.appcompat.content.res.AppCompatResources;

import android.app.AlertDialog;
import android.content.Context;
import android.content.SharedPreferences;
import android.graphics.drawable.Drawable;
import android.content.res.Configuration;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.Button;
import android.view.Gravity;
import android.widget.CompoundButton;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;
import android.widget.Toast;

import com.limelight.R;
import com.limelight.actions.StreamAction;
import com.limelight.actions.StreamActionRegistry;
import com.limelight.customkeys.CustomKey;
import com.limelight.customkeys.IconCatalog;
import com.limelight.customkeys.KeyNames;
import com.limelight.customkeys.SpecialKeys;
import com.limelight.menu.GameMenuLayout;
import com.limelight.ui.ChoiceList;
import com.limelight.ui.Dialogs;
import com.limelight.ui.EditorDraft;

import java.util.ArrayList;
import java.util.List;
import java.util.LinkedHashMap;
import java.util.Map;
import java.util.Objects;

// NOTE: Lists every multi-finger gesture in sections (taps, double taps, holds, swipes) with the action each one runs, and changes an action in a picker.
// Wide screens show taps and swipes side by side.
public final class GestureEditor {
    static final class Option {
        final String binding;
        final String label;
        final int iconRes;
        // Options of one group share a heading in the picker
        final int groupRes;
        final List<Integer> comboKeys;

        Option(String binding, String label, int iconRes, int groupRes) {
            this(binding, label, iconRes, groupRes, null);
        }

        Option(String binding, String label, int iconRes, int groupRes, List<Integer> comboKeys) {
            this.binding = binding;
            this.label = label;
            this.iconRes = iconRes;
            this.groupRes = groupRes;
            this.comboKeys = comboKeys;
        }
    }

    // Upstream setting key, kept so the saved choice carries over
    // Master switch for every multi-finger gesture in every touch mode, shown on the Settings row
    public static final String ENABLED_PREF = "checkbox_gestures_enabled";
    // Wide enough for two columns of gesture rows
    private static final int TWO_COLUMN_MIN_WIDTH_DP = 720;

    private GestureEditor() {
    }

    // Nothing first, then the menu and mouse options, every stream action except session actions, then special keys
    static List<Option> options(Context context, List<CustomKey> keys) {
        List<Option> options = new ArrayList<>();
        options.add(new Option(GestureBindingStore.NONE, context.getString(R.string.gesture_action_none),
                R.drawable.ic_sa_touch_app, 0));
        options.add(new Option(GestureBindingStore.QUICK_MENU, context.getString(R.string.gesture_action_quick_menu),
                R.drawable.ic_sa_menu_open, R.string.gesture_group_menu));
        options.add(new Option(GestureBindingStore.MIDDLE_CLICK, context.getString(R.string.gesture_action_middle_click),
                R.drawable.ic_sa_mouse, R.string.gesture_group_menu));
        for (StreamAction action : GameMenuLayout.configurableActions()) {
            // The Middle mouse click option above already covers this action, and older saved gestures keep that value
            if (StreamActionRegistry.ID_MOUSE_MIDDLE.equals(action.id)) {
                continue;
            }
            options.add(new Option(action.id, context.getString(action.nameRes), action.iconRes, R.string.gesture_group_actions));
        }
        for (CustomKey key : keys) {
            options.add(keyOption(context, key));
        }
        return options;
    }

    private static Option keyOption(Context context, CustomKey key) {
        return new Option(GestureBindingStore.customKeyBinding(key.id),
                com.limelight.customkeys.KeyLabels.pickerLabel(context, key), IconCatalog.drawableFor(key.icon),
                R.string.gesture_group_keys,
                key.isSingleCombo() ? key.keys : null);
    }

    static Option optionFor(List<Option> options, String binding, Context context) {
        for (Option option : options) {
            if (option.binding.equals(binding)) {
                return option;
            }
        }
        List<Integer> combo = GestureBindingStore.comboKeys(binding);
        if (combo != null) {
            for (Option option : options) {
                if (combo.equals(option.comboKeys)) {
                    return option;
                }
            }
            return new Option(binding, new KeyNames(context).describe(combo), R.drawable.ic_sa_keyboard,
                    R.string.gesture_group_keys, combo);
        }
        // A special key that was deleted or hidden after it was bound does nothing until the binding is changed
        return new Option(binding, context.getString(R.string.gesture_action_missing_key), R.drawable.ic_sa_keyboard, 0);
    }

    static String slotTitle(Context context, GestureBindingStore.Slot slot) {
        switch (slot.kind) {
            case DOUBLE_TAP:
                return context.getString(R.string.gesture_double_tap, slot.fingers);
            case HOLD:
                return context.getString(R.string.gesture_hold, slot.fingers);
            case SWIPE_UP:
                return context.getString(R.string.gesture_swipe_up, slot.fingers);
            case SWIPE_DOWN:
                return context.getString(R.string.gesture_swipe_down, slot.fingers);
            case SWIPE_LEFT:
                return context.getString(R.string.gesture_swipe_left, slot.fingers);
            case SWIPE_RIGHT:
                return context.getString(R.string.gesture_swipe_right, slot.fingers);
            default:
                return context.getString(R.string.gesture_tap, slot.fingers);
        }
    }

    static int slotIcon(GestureBindingStore.Slot slot) {
        switch (slot.kind) {
            case SWIPE_UP:
                return R.drawable.ic_sa_swipe_up;
            case SWIPE_DOWN:
                return R.drawable.ic_sa_swipe_down;
            case SWIPE_LEFT:
                return R.drawable.ic_sa_swipe_left;
            case SWIPE_RIGHT:
                return R.drawable.ic_sa_swipe_right;
            case DOUBLE_TAP:
                return R.drawable.ic_sa_gesture;
            case HOLD:
                return R.drawable.ic_ck_timer;
            default:
                return R.drawable.ic_sa_touch_app;
        }
    }

    private static final class State {
        final Map<String, String> bindings;
        final Long hold;

        State(Map<String, String> bindings, Long hold) {
            this.bindings = new LinkedHashMap<>(bindings);
            this.hold = hold;
        }

        @Override
        public boolean equals(Object other) {
            if (!(other instanceof State)) {
                return false;
            }
            State state = (State) other;
            return bindings.equals(state.bindings) && Objects.equals(hold, state.hold);
        }

        @Override
        public int hashCode() {
            return Objects.hash(bindings, hold);
        }
    }

    private static final class Draft {
        final SharedPreferences prefs;
        final Map<String, String> bindings = new LinkedHashMap<>();
        final List<Runnable> refreshers;
        final EditorDraft<State> history;
        Long hold;

        Draft(SharedPreferences prefs, List<Runnable> refreshers) {
            this.prefs = prefs;
            this.refreshers = refreshers;
            for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
                if (prefs.contains(slot.prefKey())) {
                    bindings.put(slot.prefKey(), GestureBindingStore.get(prefs, slot));
                }
            }
            hold = prefs.contains(GestureBindingStore.HOLD_DURATION_PREF)
                    ? GestureBindingStore.holdDurationMs(prefs) : null;
            history = new EditorDraft<>(() -> new State(bindings, hold), state -> {
                bindings.clear();
                bindings.putAll(state.bindings);
                hold = state.hold;
                refreshAll(refreshers);
            });
        }

        String get(GestureBindingStore.Slot slot) {
            String binding = bindings.get(slot.prefKey());
            return binding != null ? binding : GestureBindingStore.defaultFor(prefs, slot);
        }

        void set(GestureBindingStore.Slot slot, String binding) {
            String preference = slot.prefKey();
            if (binding.equals(GestureBindingStore.defaultFor(prefs, slot))) {
                bindings.remove(preference);
            } else {
                bindings.put(preference, binding);
            }
            history.changed();
        }

        long duration() {
            return hold == null ? GestureBindingStore.DEFAULT_HOLD_MS : hold;
        }

        void setDuration(long duration) {
            hold = duration == GestureBindingStore.DEFAULT_HOLD_MS ? null : duration;
            history.changed();
        }

        void preset() {
            GestureBindingStore.applyWindowsPreset(bindings::put);
            history.changed();
            refreshAll(refreshers);
        }

        void reset() {
            bindings.clear();
            hold = null;
            history.changed();
            refreshAll(refreshers);
        }

        void save() {
            SharedPreferences.Editor editor = prefs.edit();
            for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
                String key = slot.prefKey();
                editor.putString(key, bindings.get(key));
            }
            if (hold != null) {
                editor.putLong(GestureBindingStore.HOLD_DURATION_PREF, hold);
            } else {
                editor.remove(GestureBindingStore.HOLD_DURATION_PREF);
            }
            editor.apply();
        }
    }

    public static void show(Context context, SharedPreferences prefs) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        Context dialogContext = builder.getContext();
        final List<Option> options = options(context, SpecialKeys.visible(context));
        final List<Runnable> refreshers = new ArrayList<>();
        Draft draft = new Draft(prefs, refreshers);
        final boolean twoColumns = Dialogs.isWide(context)
                || context.getResources().getDisplayMetrics().widthPixels / context.getResources().getDisplayMetrics().density >= TWO_COLUMN_MIN_WIDTH_DP;

        LinearLayout columns = new LinearLayout(dialogContext);
        columns.setOrientation(twoColumns ? LinearLayout.HORIZONTAL : LinearLayout.VERTICAL);
        int side = (int) Dialogs.dp(dialogContext, 12);
        columns.setPadding(side, 0, side, (int) Dialogs.dp(dialogContext, 8));
        LinearLayout taps = column(dialogContext, twoColumns);
        LinearLayout swipes = column(dialogContext, twoColumns);
        columns.addView(taps);
        columns.addView(swipes);

        addSection(taps, R.string.gesture_section_taps);
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            if (slot.kind == GestureBindingStore.Kind.TAP) {
                addRow(context, taps, draft, slot, options, refreshers);
            }
        }
        addSection(taps, R.string.gesture_section_double_taps);
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            if (slot.kind == GestureBindingStore.Kind.DOUBLE_TAP) {
                addRow(context, taps, draft, slot, options, refreshers);
            }
        }
        addSection(taps, R.string.gesture_section_holds);
        for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
            if (slot.kind == GestureBindingStore.Kind.HOLD) {
                addRow(context, taps, draft, slot, options, refreshers);
            }
        }
        addHoldDurationRow(context, taps, draft, refreshers);
        for (int fingers : GestureBindingStore.SWIPE_FINGER_COUNTS) {
            TextView header = addSection(swipes, 0);
            header.setText(context.getString(R.string.gesture_section_swipes, fingers));
            for (GestureBindingStore.Slot slot : GestureBindingStore.SLOTS) {
                if (slot.fingers == fingers && slot.kind.isSwipe()) {
                    addRow(context, swipes, draft, slot, options, refreshers);
                }
            }
        }

        // One tap sets the swipes Windows uses on a touchpad
        View preset = LayoutInflater.from(dialogContext).inflate(R.layout.gesture_row, swipes, false);
        ((ImageView) preset.findViewById(R.id.gesture_row_icon)).setImageResource(R.drawable.ic_ck_window);
        ((TextView) preset.findViewById(R.id.gesture_row_title)).setText(R.string.gesture_windows_preset);
        ((TextView) preset.findViewById(R.id.gesture_row_action)).setText(R.string.gesture_windows_preset_summary);
        preset.setOnClickListener(v -> draft.preset());
        swipes.addView(preset);

        ScrollView scroll = new ScrollView(dialogContext);
        LinearLayout content = new LinearLayout(dialogContext);
        content.setOrientation(LinearLayout.VERTICAL);
        content.addView(columns);
        content.addView(hint(dialogContext, R.string.gesture_editor_hint));
        scroll.setId(R.id.gesture_editor_scroll);
        scroll.addView(content);

        String dialogTitle = context.getString(R.string.title_gestures);
        LinearLayout heading = Dialogs.compactTitle(dialogContext, R.drawable.ic_sa_gesture, dialogTitle);
        heading.setGravity(Gravity.CENTER);
        TextView title = heading.findViewById(R.id.sa_dialog_compact_title);
        LinearLayout.LayoutParams titleParams = (LinearLayout.LayoutParams) title.getLayoutParams();
        titleParams.width = ViewGroup.LayoutParams.WRAP_CONTENT;
        titleParams.weight = 0;
        title.setGravity(Gravity.CENTER);
        Runnable updateHeading = () -> {
            Configuration viewport = scroll.getResources().getConfiguration();
            boolean hideHeading = viewport.orientation == Configuration.ORIENTATION_LANDSCAPE
                    && viewport.smallestScreenWidthDp > 0 && viewport.smallestScreenWidthDp < 600
                    && viewport.screenHeightDp > 0 && viewport.screenHeightDp < 480;
            heading.setVisibility(hideHeading ? View.GONE : View.VISIBLE);
            androidx.core.view.ViewCompat.setAccessibilityPaneTitle(scroll, hideHeading ? dialogTitle : null);
        };
        updateHeading.run();
        scroll.addOnLayoutChangeListener((view, left, top, right, bottom, oldLeft, oldTop, oldRight, oldBottom) ->
                updateHeading.run());
        builder.setCustomTitle(heading)
                .setView(scroll)
                .setPositiveButton(R.string.game_menu_editor_save, (dialog, which) -> draft.save())
                .setNeutralButton(R.string.editor_undo, null)
                .setNegativeButton(R.string.game_menu_cancel, null);
        int width = Dialogs.WIDTH_STANDARD_DP;
        if (twoColumns) {
            width = dialogContext.getResources().getConfiguration().screenHeightDp < 480
                    ? 720 : Dialogs.WIDTH_WIDE_DP;
        }
        AlertDialog editor = Dialogs.show(builder, width);
        Button reset = Dialogs.outlinedAction(dialogContext, R.string.game_menu_editor_reset);
        reset.setOnClickListener(view -> draft.reset());
        Dialogs.styleEditorFooter(editor, reset);
        draft.history.bind(editor, null);
    }

    private static TextView hint(Context context, int label) {
        TextView hint = new TextView(context);
        hint.setText(label);
        hint.setGravity(Gravity.START);
        androidx.core.widget.TextViewCompat.setTextAppearance(hint, R.style.TextAppearance_SuperArtemis_BodyMedium);
        int inset = (int) Dialogs.dp(context, 12);
        hint.setPaddingRelative(inset, inset / 2, inset, inset / 2);
        return hint;
    }

    private static LinearLayout column(Context context, boolean twoColumns) {
        LinearLayout column = new LinearLayout(context);
        column.setOrientation(LinearLayout.VERTICAL);
        column.setLayoutParams(twoColumns
                ? new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f)
                : new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        return column;
    }

    private static TextView addSection(LinearLayout parent, int titleRes) {
        TextView header = (TextView) LayoutInflater.from(parent.getContext()).inflate(R.layout.special_keys_header, parent, false);
        if (titleRes != 0) {
            header.setText(titleRes);
        }
        parent.addView(header);
        return header;
    }

    private static void addRow(Context context, LinearLayout parent, Draft draft, GestureBindingStore.Slot slot,
                               List<Option> options, List<Runnable> refreshers) {
        View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.gesture_row, parent, false);
        ((ImageView) row.findViewById(R.id.gesture_row_icon)).setImageResource(slotIcon(slot));
        ((TextView) row.findViewById(R.id.gesture_row_title)).setText(slotTitle(context, slot));
        TextView action = row.findViewById(R.id.gesture_row_action);
        Runnable refresh = () -> {
            Option option = optionFor(options, draft.get(slot), context);
            boolean none = GestureBindingStore.NONE.equals(option.binding);
            action.setText(option.label);
            action.setTextColor(Dialogs.color(context, none ? R.attr.saOnSurfaceVariant : R.attr.saPrimary));
            Drawable icon = none ? null : AppCompatResources.getDrawable(context, option.iconRes);
            if (icon != null) {
                int size = (int) Dialogs.dp(context, 16);
                icon = icon.mutate();
                icon.setBounds(0, 0, size, size);
                icon.setTint(Dialogs.color(context, R.attr.saPrimary));
            }
            action.setCompoundDrawablesRelative(icon, null, null, null);
        };
        refresh.run();
        refreshers.add(refresh);
        row.setOnClickListener(v -> choose(context, draft, slot, options, refresh));
        // NOTE: Holding a row that runs a key or flow edits that key in place, so a forgotten name or icon is fixed without leaving the editor.
        row.setOnLongClickListener(v -> {
            String keyId = GestureBindingStore.customKeyId(draft.get(slot));
            if (keyId == null || com.limelight.customkeys.KeyEditActions.kindOf(context, keyId) == com.limelight.customkeys.KeyEditActions.Kind.NONE) {
                return false;
            }
            com.limelight.customkeys.KeyEditActions.edit(context, keyId, () -> {
                CustomKey changed = SpecialKeys.find(context, keyId);
                for (int i = 0; i < options.size() && changed != null; i++) {
                    if (options.get(i).binding.equals(GestureBindingStore.customKeyBinding(keyId))) {
                        options.set(i, keyOption(context, changed));
                    }
                }
                refreshAll(refreshers);
            });
            return true;
        });
        parent.addView(row);
    }

    // How long a hold takes, picked from three choices like any other gesture setting
    private static void addHoldDurationRow(Context context, LinearLayout parent, Draft draft, List<Runnable> refreshers) {
        View row = LayoutInflater.from(parent.getContext()).inflate(R.layout.gesture_row, parent, false);
        ((ImageView) row.findViewById(R.id.gesture_row_icon)).setImageResource(R.drawable.ic_ck_timer);
        ((TextView) row.findViewById(R.id.gesture_row_title)).setText(R.string.gesture_hold_duration);
        TextView value = row.findViewById(R.id.gesture_row_action);
        Runnable refresh = () -> {
            value.setText(holdDurationLabel(context, draft.duration()));
            value.setTextColor(Dialogs.color(context, R.attr.saPrimary));
        };
        refresh.run();
        refreshers.add(refresh);
        row.setOnClickListener(v -> chooseHoldDuration(context, draft, refresh));
        parent.addView(row);
    }

    static String holdDurationLabel(Context context, long durationMs) {
        return context.getString(R.string.gesture_hold_seconds, String.valueOf(durationMs / 1000f).replace(".0", ""));
    }

    private static void chooseHoldDuration(Context context, Draft draft, Runnable onChosen) {
        long current = draft.duration();
        ChoiceList choices = new ChoiceList(new AlertDialog.Builder(context), R.drawable.ic_ck_timer,
                context.getString(R.string.gesture_hold_duration), R.string.game_menu_cancel);
        for (long duration : GestureBindingStore.HOLD_DURATIONS_MS) {
            choices.add(R.drawable.ic_ck_timer, holdDurationLabel(context, duration), duration == current, () -> {
                draft.setDuration(duration);
                onChosen.run();
            });
        }
        choices.show();
    }

    private static void refreshAll(List<Runnable> refreshers) {
        for (Runnable refresh : refreshers) {
            refresh.run();
        }
    }

    // The Windows keys a binding sends, so the Find panel can find it by pressing them. Actions send none.
    static List<Integer> keysFor(Context context, String binding) {
        String keyId = GestureBindingStore.customKeyId(binding);
        if (keyId != null) {
            CustomKey key = SpecialKeys.find(context, keyId);
            return key != null ? key.keys : null;
        }
        return GestureBindingStore.comboKeys(binding);
    }

    // NOTE: The same key, flow or action on two gestures is allowed, but the user is told which gesture already runs it.
    static GestureBindingStore.Slot otherSlotWith(SharedPreferences prefs, GestureBindingStore.Slot slot, String binding) {
        return otherSlotWith(other -> GestureBindingStore.get(prefs, other), slot, binding);
    }

    private static GestureBindingStore.Slot otherSlotWith(java.util.function.Function<GestureBindingStore.Slot, String> get,
                                                          GestureBindingStore.Slot slot, String binding) {
        if (GestureBindingStore.NONE.equals(binding)) {
            return null;
        }
        for (GestureBindingStore.Slot other : GestureBindingStore.SLOTS) {
            if (!other.prefKey().equals(slot.prefKey()) && binding.equals(get.apply(other))) {
                return other;
            }
        }
        return null;
    }

    private static void warnIfShared(Context context, Draft draft, GestureBindingStore.Slot slot, Option option) {
        GestureBindingStore.Slot other = otherSlotWith(draft::get, slot, option.binding);
        if (other != null) {
            Toast.makeText(context, context.getString(R.string.gesture_duplicate_warning, option.label, slotTitle(context, other)), Toast.LENGTH_LONG).show();
        }
    }

    // Picker with the options grouped under headings, each with its icon, and a check on the current choice
    private static void choose(Context context, Draft draft, GestureBindingStore.Slot slot, List<Option> options, Runnable onChosen) {
        String current = draft.get(slot);
        Option selected = optionFor(options, current, context);
        List<Option> displayed = new ArrayList<>(options);
        if (!displayed.contains(selected) && selected.comboKeys != null) {
            displayed.add(selected);
        }
        ChoiceList choices = new ChoiceList(new AlertDialog.Builder(context), slotIcon(slot), slotTitle(context, slot), R.string.game_menu_cancel)
                .enableSearch();

        int group = -1;
        for (Option option : displayed) {
            if (option.groupRes != group) {
                group = option.groupRes;
                if (group != 0) {
                    addSection(choices.list(), group);
                }
            }
            choices.add(option.iconRes, option.label, option == selected, keysFor(context, option.binding), () -> {
                // Keep a raw preset binding independent of the matching key's visibility.
                if (option != selected) {
                    draft.set(slot, option.binding);
                    warnIfShared(context, draft, slot, option);
                    onChosen.run();
                }
            });
        }
        // A key or flow made here is bound to this gesture straight away
        choices.addAction(() -> com.limelight.customkeys.KeyPicker.createKey(context, key -> {
            // The new key joins the editor's own options, or its row would read "Deleted custom key" until the editor is reopened
            options.add(keyOption(context, key));
            draft.set(slot, GestureBindingStore.customKeyBinding(key.id));
            onChosen.run();
            choices.dismiss();
        }));
        choices.show();
    }
}
