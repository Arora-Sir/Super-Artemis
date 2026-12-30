package com.limelight.ui;

import android.app.AlertDialog;
import android.content.Context;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.core.text.BidiFormatter;
import androidx.core.widget.TextViewCompat;

import android.util.TypedValue;

import com.limelight.R;

import java.util.ArrayList;
import java.util.List;

// NOTE: One choice-list dialog for every Super Artemis picker: an icon header, one row per choice with its icon, and a check on the current one.
// NOTE: Picking a row closes the dialog first and then runs the row action, so an action that opens another dialog never stacks on top of this one.
public final class ChoiceList {
    private final AlertDialog.Builder builder;
    private final Context context;
    private final LinearLayout list;
    private final LinearLayout root;
    private final ScrollView scroll;
    private final int iconRes;
    private final CharSequence title;
    private View currentChoice;
    private final List<View> rows = new ArrayList<>();
    private final List<Entry> entries = new ArrayList<>();
    private boolean searchEnabled;
    private boolean wasSearching;
    private int unfilteredScroll;
    private InlineSearch search;
    private Runnable addAction;
    private TextView empty;

    private static final class Entry {
        final CharSequence label;
        final CharSequence subtitle;
        final List<Integer> keys;

        Entry(CharSequence label, CharSequence subtitle, List<Integer> keys) {
            this.label = label;
            this.subtitle = subtitle;
            this.keys = keys;
        }
    }
    private AlertDialog dialog;
    private final int headerExitLabel;
    private boolean footerCancel;

    public ChoiceList(AlertDialog.Builder builder, int iconRes, CharSequence title, int cancelRes) {
        this.builder = builder;
        this.context = builder.getContext();
        this.iconRes = iconRes;
        this.title = title;
        list = new LinearLayout(context);
        list.setOrientation(LinearLayout.VERTICAL);
        int side = (int) Dialogs.dp(context, 8);
        list.setPadding(side, 0, side, side);
        scroll = new ScrollView(context);
        scroll.addView(list);
        root = new LinearLayout(context);
        root.setOrientation(LinearLayout.VERTICAL);
        root.addView(scroll, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        LinearLayout heading = Dialogs.compactTitle(context, iconRes, title);
        headerExitLabel = cancelRes == 0 || cancelRes == R.string.game_menu_cancel
                ? R.string.game_menu_cancel : 0;
        if (headerExitLabel != 0) {
            heading.addView(Dialogs.headerAction(context, headerExitLabel));
        }
        builder.setCustomTitle(heading).setView(root);
        if (cancelRes != 0 && cancelRes != R.string.game_menu_cancel) {
            builder.setNegativeButton(cancelRes, null);
        }
    }

    // True when the window is under 480 dp tall, so a choice list needs the height for its rows
    static boolean isShortWindow(Context context) {
        android.util.DisplayMetrics metrics = context.getResources().getDisplayMetrics();
        return metrics.heightPixels / metrics.density < 480;
    }

    // Themed context of the dialog, for views added below the rows such as section headings or an add button
    public Context context() {
        return context;
    }

    public LinearLayout list() {
        return list;
    }

    // NOTE: Adds an uppercase section label with a subtle divider line before it, grouping choices into distinct panels.
    public ChoiceList addSectionHeader(CharSequence title) {
        if (list.getChildCount() > 0) {
            View divider = new View(context);
            int dividerHeight = Math.max(1, (int) Dialogs.dp(context, 1));
            LinearLayout.LayoutParams divParams = new LinearLayout.LayoutParams(
                    ViewGroup.LayoutParams.MATCH_PARENT, dividerHeight);
            int marginVertical = (int) Dialogs.dp(context, 8);
            int marginHorizontal = (int) Dialogs.dp(context, 8);
            divParams.setMargins(marginHorizontal, marginVertical, marginHorizontal, marginVertical);
            divider.setLayoutParams(divParams);

            TypedValue tv = new TypedValue();
            if (context.getTheme().resolveAttribute(R.attr.saOutlineVariant, tv, true)) {
                divider.setBackgroundColor(tv.data);
            } else {
                divider.setBackgroundColor(0x33888888);
            }
            list.addView(divider);
        }

        TextView header = new TextView(context);
        header.setText(title);
        TextViewCompat.setTextAppearance(header, R.style.TextAppearance_SuperArtemis_SectionLabel);
        int padX = (int) Dialogs.dp(context, 16);
        int padTop = (int) Dialogs.dp(context, 6);
        int padBottom = (int) Dialogs.dp(context, 4);
        header.setPadding(padX, padTop, padX, padBottom);
        list.addView(header);
        return this;
    }

    public ChoiceList add(int iconRes, CharSequence label, boolean checked, Runnable onPick) {
        return add(iconRes, label, null, checked, onPick);
    }

    // A choice that sends these Windows virtual keys, so the Find panel can also find it by pressing them
    public ChoiceList add(int iconRes, CharSequence label, boolean checked, List<Integer> keys, Runnable onPick) {
        return add(iconRes, label, null, checked, keys, onPick);
    }

    public ChoiceList add(int iconRes, CharSequence label, CharSequence subtitle, boolean checked, Runnable onPick) {
        return add(iconRes, label, subtitle, checked, null, onPick);
    }

    // A choice with a short line under its label, for choices that need a hint before they are opened
    public ChoiceList add(int iconRes, CharSequence label, CharSequence subtitle, boolean checked, List<Integer> keys, Runnable onPick) {
        View row = LayoutInflater.from(context).inflate(R.layout.sa_choice_row, list, false);
        ImageView iconView = row.findViewById(R.id.sa_choice_icon);
        if (iconRes != 0) {
            iconView.setImageResource(iconRes);
            iconView.setVisibility(View.VISIBLE);
        } else {
            iconView.setVisibility(View.GONE);
        }
        TextView labelView = row.findViewById(R.id.sa_choice_label);
        // NOTE: A row whose text is in another script, such as a Hebrew language name in an English list, still lines up with every other row.
        // NOTE: The bidi wrapper pins the paragraph to the direction of the app language, so an English app keeps every row on the left and a Hebrew app mirrors the whole list.
        labelView.setText(BidiFormatter.getInstance().unicodeWrap(label.toString()));
        labelView.setTextDirection(View.TEXT_DIRECTION_LOCALE);
        labelView.setTextAlignment(View.TEXT_ALIGNMENT_VIEW_START);
        TextView hint = row.findViewById(R.id.sa_choice_subtitle);
        if (subtitle != null) {
            hint.setText(subtitle);
            hint.setVisibility(View.VISIBLE);
        }
        row.findViewById(R.id.sa_choice_check).setVisibility(checked ? View.VISIBLE : View.INVISIBLE);
        row.setSelected(checked);
        if (checked) {
            row.setBackgroundResource(R.drawable.bg_choice_selected);
            if (currentChoice == null) {
                currentChoice = row;
            }
        }
        row.setOnClickListener(v -> {
            dismiss();
            onPick.run();
        });
        row.setTag(label);
        rows.add(row);
        entries.add(new Entry(label, subtitle, keys));
        list.addView(row);
        return this;
    }

    // One short choice shown as a chip in a grid, with the longer text kept for the Find panel and for screen readers
    public static final class Chip {
        final CharSequence label;
        final CharSequence detail;
        final boolean checked;
        final Runnable onPick;

        public Chip(CharSequence label, CharSequence detail, boolean checked, Runnable onPick) {
            this.label = label;
            this.detail = detail;
            this.checked = checked;
            this.onPick = onPick;
        }
    }

    // NOTE: Several short choices share one grid of equal cells, so a row of resolutions takes two short lines instead of one tall row each.
    // NOTE: The columns divide the choices evenly (six become 3 by 2), so no cell is left alone on the last line. Cells look like the segmented buttons of the menu editor, and the chosen one is filled.
    static final String CHIP_GRID_TAG = "sa_chip_grid";

    // A column count that fills every line when it can, for example 3 for six choices and 4 for eight
    static int chipColumns(int count) {
        if (count <= 3) {
            return Math.max(1, count);
        }
        int[] preferred = {3, 4, 2};
        for (int columns : preferred) {
            if (count % columns == 0) {
                return columns;
            }
        }
        return 3;
    }

    public ChoiceList addChips(List<Chip> chips) {
        LinearLayout grid = new LinearLayout(context);
        grid.setOrientation(LinearLayout.VERTICAL);
        grid.setTag(CHIP_GRID_TAG);
        int side = (int) Dialogs.dp(context, 8);
        grid.setPadding(side, side / 2, side, side / 2);
        int columns = chipColumns(chips.size());
        int gap = (int) Dialogs.dp(context, 8);
        LinearLayout line = null;
        for (int i = 0; i < chips.size(); i++) {
            if (i % columns == 0) {
                line = new LinearLayout(context);
                line.setOrientation(LinearLayout.HORIZONTAL);
                LinearLayout.LayoutParams lineParams = new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
                if (i > 0) {
                    lineParams.topMargin = gap;
                }
                grid.addView(line, lineParams);
            }
            Chip chip = chips.get(i);
            TextView view = new TextView(context, null, 0, R.style.SuperArtemis_Segment);
            view.setText(chip.label);
            view.setMinHeight((int) Dialogs.dp(context, 48));
            view.setContentDescription(chip.detail != null ? chip.label + ", " + chip.detail : chip.label);
            view.setSelected(chip.checked);
            if (chip.checked && currentChoice == null) {
                currentChoice = view;
            }
            view.setOnClickListener(v -> {
                dismiss();
                chip.onPick.run();
            });
            view.setTag(chip.label);
            rows.add(view);
            entries.add(new Entry(chip.label, chip.detail, null));
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, ViewGroup.LayoutParams.WRAP_CONTENT, 1f);
            if (i % columns != 0) {
                cell.leftMargin = gap;
            }
            line.addView(view, cell);
        }
        // A short last line gets empty cells of the same weight, so every cell has the same width
        int missing = (columns - chips.size() % columns) % columns;
        for (int k = 0; k < missing && line != null; k++) {
            View space = new View(context);
            LinearLayout.LayoutParams cell = new LinearLayout.LayoutParams(0, 1, 1f);
            cell.leftMargin = gap;
            line.addView(space, cell);
        }
        list.addView(grid);
        return this;
    }

    public ChoiceList useFooterCancel() {
        footerCancel = true;
        builder.setCustomTitle(Dialogs.compactTitle(context, iconRes, title));
        builder.setNegativeButton(R.string.game_menu_cancel, null);
        return this;
    }

    public ChoiceList enableSearch() {
        searchEnabled = true;
        return this;
    }

    public ChoiceList addAction(Runnable action) {
        addAction = action;
        return this;
    }

    private void installHeader() {
        boolean hasKeys = false;
        for (Entry entry : entries) {
            if (entry.keys != null) {
                hasKeys = true;
                break;
            }
        }
        search = new InlineSearch(context, hasKeys, this::filterRows);
        if (addAction != null) {
            search.addAction(R.drawable.ic_gm_add, R.string.key_picker_add, addAction);
        }
        builder.setCustomTitle(search.compactHeader(iconRes, title, footerCancel ? 0 : headerExitLabel));
        empty = new TextView(context);
        empty.setText(R.string.find_no_results);
        empty.setGravity(android.view.Gravity.CENTER);
        empty.setPadding(0, (int) Dialogs.dp(context, 16), 0, (int) Dialogs.dp(context, 16));
        empty.setVisibility(View.GONE);
        root.addView(empty);
    }

    private void filterRows() {
        TextView section = null;
        View divider = null;
        boolean any = false;
        for (int i = 0; i < list.getChildCount(); i++) {
            View child = list.getChildAt(i);
            boolean matched;
            int at = rows.indexOf(child);
            if (at >= 0) {
                matched = filterRow(child, entries.get(at), section);
            } else if (CHIP_GRID_TAG.equals(child.getTag())) {
                matched = filterChips((LinearLayout) child, section);
            } else if (child instanceof TextView) {
                section = (TextView) child;
                section.setVisibility(View.GONE);
                continue;
            } else {
                divider = child;
                divider.setVisibility(View.GONE);
                continue;
            }
            if (matched) {
                if (section != null) {
                    section.setVisibility(View.VISIBLE);
                }
                if (divider != null) {
                    divider.setVisibility(View.VISIBLE);
                }
                any = true;
            }
        }
        boolean searching = search.isOpen();
        empty.setVisibility(searching && !any ? View.VISIBLE : View.GONE);
        if (searching && !wasSearching) {
            unfilteredScroll = scroll.getScrollY();
        }
        if (searching) {
            scroll.scrollTo(0, 0);
        } else if (wasSearching) {
            scroll.post(() -> scroll.scrollTo(0, unfilteredScroll));
        }
        wasSearching = searching;
    }

    private boolean filterChips(LinearLayout grid, TextView section) {
        boolean any = false;
        for (int r = 0; r < grid.getChildCount(); r++) {
            LinearLayout line = (LinearLayout) grid.getChildAt(r);
            boolean some = false;
            for (int c = 0; c < line.getChildCount(); c++) {
                View chip = line.getChildAt(c);
                int at = rows.indexOf(chip);
                if (at >= 0) {
                    some |= filterRow(chip, entries.get(at), section);
                }
            }
            line.setVisibility(some ? View.VISIBLE : View.GONE);
            any |= some;
        }
        grid.setVisibility(any ? View.VISIBLE : View.GONE);
        return any;
    }

    private boolean filterRow(View row, Entry entry, TextView section) {
        boolean visible = search.matches(entry.label, entry.subtitle, entry.keys)
                || (section != null && search.matches(section.getText(), null, entry.keys));
        row.setVisibility(visible ? View.VISIBLE : View.GONE);
        return visible;
    }

    public void dismiss() {
        if (dialog != null) {
            dialog.dismiss();
        }
    }

    public AlertDialog show() {
        if (searchEnabled) {
            installHeader();
        }
        if (currentChoice != null) {
            scroll.addOnLayoutChangeListener(new View.OnLayoutChangeListener() {
                @Override
                public void onLayoutChange(View view, int left, int top, int right, int bottom,
                                           int oldLeft, int oldTop, int oldRight, int oldBottom) {
                    scroll.removeOnLayoutChangeListener(this);
                    android.graphics.Rect bounds = new android.graphics.Rect();
                    currentChoice.getDrawingRect(bounds);
                    scroll.offsetDescendantRectToMyCoords(currentChoice, bounds);
                    if (bounds.bottom > scroll.getHeight()) {
                        scroll.scrollTo(0, bounds.top);
                    }
                }
            });
        }
        dialog = Dialogs.show(builder, Dialogs.WIDTH_STANDARD_DP);
        if (footerCancel) {
            Dialogs.styleChoiceFooter(dialog);
        }
        if (search != null) {
            search.attach(dialog);
        } else {
            Dialogs.bindReturn(dialog, dialog::dismiss);
        }
        return dialog;
    }
}
