package com.limelight.customkeys;

import android.app.AlertDialog;
import android.content.Context;
import android.widget.Toast;

import com.limelight.GameMenu;
import com.limelight.R;
import com.limelight.ui.Dialogs;
import com.limelight.ui.ThemedDialogs;

public final class CustomKeyImport {
    private CustomKeyImport() {
    }

    public static AlertDialog confirm(Context context, String json) throws CustomKeyStore.FormatException {
        CustomKeyStore.validateImport(json);
        AlertDialog dialog = ThemedDialogs.show(ThemedDialogs.builder(context)
                .setTitle(R.string.title_import_special_button)
                .setMessage(R.string.confirm_import_custom_keys)
                .setNegativeButton(R.string.game_menu_cancel, null)
                .setPositiveButton(R.string.app_style_apply, (prompt, which) -> {
                    context.getSharedPreferences(GameMenu.PREF_NAME, Context.MODE_PRIVATE)
                            .edit().putString(GameMenu.KEY_NAME, json).apply();
                    Toast.makeText(context, R.string.pref_import_success, Toast.LENGTH_SHORT).show();
                }));
        dialog.getButton(AlertDialog.BUTTON_POSITIVE).setTextColor(
                Dialogs.color(dialog.getContext(), R.attr.saError));
        return dialog;
    }
}
