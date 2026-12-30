package com.limelight.preferences;

import android.content.Context;
import android.util.AttributeSet;

import androidx.preference.Preference;

import com.limelight.theme.AppStylePicker;
import com.limelight.theme.ThemeManager;

// Opens the Material color palette picker.
public class AppStylePreference extends Preference {
    public AppStylePreference(Context context, AttributeSet attrs) {
        super(context, attrs);
    }

    @Override
    protected void onClick() {
        String scheme = ThemeManager.currentScheme(getContext());
        AppStylePicker.show(getContext(), pickedScheme -> {
            if (!pickedScheme.equals(scheme) && callChangeListener(pickedScheme)) {
                ThemeManager.chooseScheme(getContext(), pickedScheme);
            }
        });
    }
}
