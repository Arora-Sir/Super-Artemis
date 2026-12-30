package com.limelight.preferences;

import android.content.Context;
import android.content.res.Configuration;
import android.os.Bundle;
import android.view.Gravity;
import android.view.View;
import android.view.Window;
import android.view.WindowManager;
import android.view.inputmethod.EditorInfo;
import android.widget.Button;
import android.widget.EditText;
import android.widget.LinearLayout;
import android.widget.TextView;

import androidx.appcompat.app.AlertDialog;
import androidx.core.widget.TextViewCompat;
import androidx.preference.EditTextPreferenceDialogFragmentCompat;

import com.limelight.R;
import com.limelight.ui.Dialogs;

// Keep AndroidX's text draft, saved instance state, and preference validation.
public final class NumberPreferenceDialog extends EditTextPreferenceDialogFragmentCompat {
    private Button compactCancel;
    private Button compactApply;

    public static NumberPreferenceDialog create(String preferenceKey) {
        NumberPreferenceDialog dialog = new NumberPreferenceDialog();
        Bundle arguments = new Bundle(1);
        arguments.putString(ARG_KEY, preferenceKey);
        dialog.setArguments(arguments);
        return dialog;
    }

    @Override
    protected View onCreateDialogView(Context context) {
        Configuration viewport = context.getResources().getConfiguration();
        boolean shortPhone = viewport.orientation == Configuration.ORIENTATION_LANDSCAPE
                && viewport.smallestScreenWidthDp < 600 && viewport.screenHeightDp < 480;
        compactCancel = null;
        compactApply = null;
        if (!shortPhone) {
            return super.onCreateDialogView(context);
        }

        // The shortest window only has room for the field and one line of actions above the IME.
        LinearLayout content = new LinearLayout(context);
        content.setOrientation(LinearLayout.VERTICAL);
        int side = Math.round(Dialogs.dp(context, 16));
        content.setPaddingRelative(side, Math.round(Dialogs.dp(context, 8)), side, 0);

        TextView label = new TextView(context);
        label.setText(getPreference().getDialogTitle());
        label.setLabelFor(android.R.id.edit);
        TextViewCompat.setTextAppearance(label, R.style.TextAppearance_SuperArtemis_TitleMedium);
        content.addView(label);

        LinearLayout row = new LinearLayout(context);
        row.setGravity(Gravity.CENTER_VERTICAL);
        content.addView(row);
        EditText field = new EditText(context);
        field.setId(android.R.id.edit);
        field.setSingleLine(true);
        row.addView(field, new LinearLayout.LayoutParams(0, LinearLayout.LayoutParams.WRAP_CONTENT, 1f));

        compactCancel = Dialogs.outlinedAction(context, R.string.game_menu_cancel);
        compactApply = Dialogs.outlinedAction(context, R.string.app_style_apply);
        row.addView(compactCancel);
        row.addView(compactApply);
        compactCancel.setOnClickListener(view -> finishWithButton(AlertDialog.BUTTON_NEGATIVE));
        compactApply.setOnClickListener(view -> finishWithButton(AlertDialog.BUTTON_POSITIVE));
        return content;
    }

    private void finishWithButton(int button) {
        onClick(requireDialog(), button);
        dismiss();
    }

    @Override
    protected void onPrepareDialogBuilder(AlertDialog.Builder builder) {
        super.onPrepareDialogBuilder(builder);
        if (compactApply != null) {
            builder.setTitle(null).setNegativeButton(null, null).setPositiveButton(null, null);
            return;
        }
        builder.setCustomTitle(Dialogs.compactTitle(builder.getContext(), R.drawable.ic_sa_tune,
                        getPreference().getDialogTitle()))
                .setNegativeButton(R.string.game_menu_cancel, this)
                .setPositiveButton(R.string.app_style_apply, this);
    }

    @Override
    public void onStart() {
        super.onStart();
        AlertDialog dialog = (AlertDialog) requireDialog();
        Window window = dialog.getWindow();
        if (window != null) {
            int inputState = window.getAttributes().softInputMode & WindowManager.LayoutParams.SOFT_INPUT_MASK_STATE;
            window.setSoftInputMode(inputState | WindowManager.LayoutParams.SOFT_INPUT_ADJUST_RESIZE);
        }
        EditText field = dialog.findViewById(android.R.id.edit);
        if (field != null) {
            field.setImeOptions(field.getImeOptions() | EditorInfo.IME_FLAG_NO_EXTRACT_UI | EditorInfo.IME_FLAG_NO_FULLSCREEN);
        }
        Dialogs.fitWidth(dialog, Dialogs.WIDTH_STANDARD_DP);
        if (compactApply != null) {
            Dialogs.styleDraftFooter(null, compactCancel, compactApply);
        } else {
            Dialogs.styleDraftFooter(null, dialog.getButton(AlertDialog.BUTTON_NEGATIVE),
                    dialog.getButton(AlertDialog.BUTTON_POSITIVE));
        }
    }
}
