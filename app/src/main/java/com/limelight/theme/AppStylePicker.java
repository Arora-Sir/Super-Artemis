package com.limelight.theme;

import android.app.AlertDialog;
import android.content.Context;
import android.graphics.drawable.GradientDrawable;
import android.view.Gravity;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.widget.FrameLayout;
import android.widget.LinearLayout;
import android.widget.TextView;

import com.limelight.R;
import com.limelight.ui.Dialogs;

import java.util.ArrayList;
import java.util.List;

// Lets users choose a Material color scheme. Apply commits the pending choice.
public final class AppStylePicker {
    public interface OnPicked {
        void onPicked(String scheme);
    }

    private static final int[] SCHEME_NAMES = {
            R.string.color_scheme_wallpaper, R.string.color_scheme_blue, R.string.color_scheme_teal, R.string.color_scheme_green,
            R.string.color_scheme_purple, R.string.color_scheme_orange, R.string.color_scheme_rose, R.string.color_scheme_amber, R.string.color_scheme_mono,
            R.string.color_scheme_custom};

    private AppStylePicker() {
    }

    public static void show(Context context, OnPicked onPicked) {
        show(context, ThemeManager.currentScheme(context), onPicked);
    }

    private static void show(Context context, String scheme, OnPicked onPicked) {
        AlertDialog.Builder builder = new AlertDialog.Builder(context);
        Context dialogContext = builder.getContext();
        View body = LayoutInflater.from(dialogContext).inflate(R.layout.dialog_app_style, null);
        String[] pendingScheme = {scheme};
        // NOTE: The ten tiles (Wallpaper, eight schemes and the custom tile) sit on one line in a wide dialog and in two rows of five on a phone.
        // NOTE: Every tile has the same weight, so both layouts stay symmetric on any screen and nothing scrolls sideways.
        boolean twoRows = Dialogs.isCompact(dialogContext);
        LinearLayout dots = body.findViewById(R.id.app_style_schemes);
        dots.setOrientation(twoRows ? LinearLayout.VERTICAL : LinearLayout.HORIZONTAL);
        TextView schemeLabel = body.findViewById(R.id.app_style_schemes_label);
        Runnable[] render = new Runnable[1];
        final AlertDialog[] styleDialog = new AlertDialog[1];
        // NOTE: The color picker takes the place of this dialog instead of opening on top of it, and this dialog comes back with the pending choice when the picker closes.
        Runnable openPicker = () -> {
            if (styleDialog[0] != null) {
                styleDialog[0].dismiss();
            }
            ColorPickerDialog.show(context, ThemeManager.customSeed(context), color -> {
                ThemeManager.chooseCustomColor(context, color);
                show(context, ThemeManager.SCHEME_CUSTOM, onPicked);
            }, () -> show(context, pendingScheme[0], onPicked));
        };
        render[0] = () -> {
            // NOTE: The tiles follow the accent row of DualClone. The last tile is the plus, and it wears the last custom color once there is one.
            // NOTE: The tiles carry no names, because ten names do not fit. The chosen name sits in the section label, and every tile has its name for screen readers.
            dots.removeAllViews();
            List<View> tiles = new ArrayList<>();
            for (int i = 0; i < ThemeManager.SCHEMES.size(); i++) {
                String option = ThemeManager.SCHEMES.get(i);
                if (ThemeManager.SCHEME_CUSTOM.equals(option)) {
                    continue;
                }
                boolean selected = option.equals(pendingScheme[0]);
                tiles.add(swatch(context, dialogContext, option, SCHEME_NAMES[i], selected, false, () -> {
                    pendingScheme[0] = option;
                    render[0].run();
                }));
            }
            boolean customSelected = ThemeManager.SCHEME_CUSTOM.equals(pendingScheme[0]);
            tiles.add(swatch(context, dialogContext, ThemeManager.SCHEME_CUSTOM, R.string.color_scheme_add, customSelected, true, openPicker));
            if (twoRows) {
                int perRow = (tiles.size() + 1) / 2;
                for (int start = 0; start < tiles.size(); start += perRow) {
                    LinearLayout row = new LinearLayout(dialogContext);
                    row.setOrientation(LinearLayout.HORIZONTAL);
                    for (int k = 0; k < perRow; k++) {
                        // A short last row is padded with empty tiles of the same weight, so the columns line up
                        row.addView(start + k < tiles.size() ? tiles.get(start + k) : emptyTile(dialogContext));
                    }
                    dots.addView(row, new LinearLayout.LayoutParams(ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
                }
            }
            else {
                for (View tile : tiles) {
                    dots.addView(tile);
                }
            }
            int shownName = SCHEME_NAMES[Math.max(0, ThemeManager.SCHEMES.indexOf(pendingScheme[0]))];
            schemeLabel.setText(context.getString(R.string.app_style_scheme_named, context.getString(shownName)));
        };
        render[0].run();

        builder.setCustomTitle(Dialogs.header(dialogContext, R.drawable.ic_sa_palette,
                        context.getString(R.string.title_app_style), context.getString(R.string.app_style_picker_hint)))
                .setView(body)
                .setPositiveButton(R.string.app_style_apply, (d, which) -> onPicked.onPicked(pendingScheme[0]))
                .setNegativeButton(R.string.game_menu_cancel, null);
        styleDialog[0] = Dialogs.show(builder, Dialogs.WIDTH_STANDARD_DP + 120);
    }

    private static View emptyTile(Context context) {
        View space = new View(context);
        space.setLayoutParams(new LinearLayout.LayoutParams(0, (int) Dialogs.dp(context, 48), 1f));
        return space;
    }

    // A round dot in the scheme's primary color, ringed and checked when it is the scheme in use.
    // The plus tile is a plus inside a rainbow ring, filled with the last custom color once one exists.
    private static View swatch(Context context, Context dialogContext, String scheme, int nameRes, boolean selected, boolean plus, Runnable onTap) {
        float density = context.getResources().getDisplayMetrics().density;
        FrameLayout item = new FrameLayout(dialogContext);
        item.setBackgroundResource(R.drawable.bg_button_text);
        android.widget.ImageView dot = new android.widget.ImageView(dialogContext);
        GradientDrawable circle = new GradientDrawable();
        circle.setShape(GradientDrawable.OVAL);
        int inset = (int) (6 * density);
        if (plus) {
            boolean hasColor = ThemeManager.hasCustomColor(context);
            int fill = hasColor ? ThemeManager.customSeed(context) : Dialogs.color(dialogContext, R.attr.saSurfaceContainerHigh);
            circle.setColor(fill);
            if (selected) {
                circle.setStroke((int) (3 * density), Dialogs.color(dialogContext, R.attr.saOnSurface));
            }
            dot.setImageResource(R.drawable.ic_sa_add);
            int glyph = hasColor ? AccentColors.onColor(fill) : Dialogs.color(dialogContext, R.attr.saOnSurface);
            dot.setImageTintList(android.content.res.ColorStateList.valueOf(glyph));
            dot.setPadding(inset, inset, inset, inset);
        }
        else {
            Context schemeContext = ThemeManager.materialYouContext(context, scheme);
            circle.setColor(Dialogs.color(schemeContext, R.attr.saPrimary));
            if (selected) {
                // A ring alone is hard to see on light swatches, so the swatch in use also carries a check in its own on-primary color
                circle.setStroke((int) (3 * density), Dialogs.color(dialogContext, R.attr.saOnSurface));
                dot.setImageResource(R.drawable.ic_sa_check);
                dot.setImageTintList(android.content.res.ColorStateList.valueOf(Dialogs.color(schemeContext, R.attr.saOnPrimary)));
                dot.setPadding(inset, inset, inset, inset);
            }
        }
        if (plus) {
            // A rainbow ring around the plus says any color can be picked, whether or not a custom color is saved yet
            GradientDrawable rainbow = new GradientDrawable(GradientDrawable.Orientation.TL_BR,
                    new int[] {0xFFFF5252, 0xFFFFB300, 0xFF66BB6A, 0xFF29B6F6, 0xFF7E57C2, 0xFFEC407A, 0xFFFF5252});
            rainbow.setGradientType(GradientDrawable.SWEEP_GRADIENT);
            rainbow.setShape(GradientDrawable.OVAL);
            android.graphics.drawable.LayerDrawable ring = new android.graphics.drawable.LayerDrawable(new android.graphics.drawable.Drawable[] {rainbow, circle});
            int rim = (int) (3 * density);
            ring.setLayerInset(1, rim, rim, rim, rim);
            dot.setBackground(ring);
        }
        else {
            dot.setBackground(circle);
        }
        int size = (int) (32 * density);
        item.addView(dot, new FrameLayout.LayoutParams(size, size, Gravity.CENTER));
        item.setContentDescription(context.getString(nameRes) + (selected ? ", " + context.getString(R.string.color_scheme_in_use) : ""));
        item.setOnClickListener(v -> onTap.run());
        item.setLayoutParams(new LinearLayout.LayoutParams(0, (int) (48 * density), 1f));
        return item;
    }
}
