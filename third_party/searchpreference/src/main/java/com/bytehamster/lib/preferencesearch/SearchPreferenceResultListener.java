package com.bytehamster.lib.preferencesearch;

import android.graphics.drawable.Drawable;

import androidx.annotation.NonNull;
import androidx.annotation.Nullable;

public interface SearchPreferenceResultListener {
    void onSearchResultClicked(@NonNull SearchPreferenceResult result);

    default boolean isSearchResultVisible(String key) {
        return true;
    }

    @Nullable
    default Controls getSearchResultControls(String key) {
        return null;
    }

    final class Controls {
        final CharSequence title;
        final CharSequence summary;
        final Drawable icon;
        final boolean enabled;
        final Boolean checked;
        final Runnable open;
        final Runnable toggle;

        public Controls(CharSequence title, CharSequence summary, Drawable icon, boolean enabled,
                        Boolean checked, Runnable open, Runnable toggle) {
            this.title = title;
            this.summary = summary;
            this.icon = icon;
            this.enabled = enabled;
            this.checked = checked;
            this.open = open;
            this.toggle = toggle;
        }
    }
}
