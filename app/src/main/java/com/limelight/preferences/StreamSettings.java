package com.limelight.preferences;

import static com.limelight.utils.ServerHelper.getActiveDisplay;

import android.Manifest;
import android.content.Context;
import android.content.Intent;
import android.content.SharedPreferences;
import android.content.pm.PackageManager;
import android.content.res.Configuration;
import android.media.MediaCodecInfo;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.app.Activity;
import android.os.Handler;
import android.os.Vibrator;

import androidx.annotation.NonNull;
import androidx.appcompat.app.AppCompatActivity;
import androidx.core.content.FileProvider;
import androidx.fragment.app.DialogFragment;
import androidx.preference.CheckBoxPreference;
import androidx.preference.EditTextPreference;
import androidx.preference.ListPreference;
import androidx.preference.TwoStatePreference;
import androidx.preference.Preference;
import androidx.preference.PreferenceCategory;
import androidx.preference.PreferenceGroup;
import androidx.preference.PreferenceFragmentCompat;
import androidx.preference.PreferenceManager;
import androidx.preference.PreferenceScreen;
import androidx.recyclerview.widget.LinearLayoutManager;
import androidx.recyclerview.widget.RecyclerView;

import android.text.InputFilter;
import android.text.InputType;
import android.text.TextUtils;
import android.util.DisplayMetrics;
import android.util.Log;
import android.util.Range;
import android.view.Display;
import android.view.DisplayCutout;
import android.view.LayoutInflater;
import android.view.View;
import android.view.ViewGroup;
import android.view.WindowInsets;
import android.widget.EditText;
import android.widget.Toast;

import com.bytehamster.lib.preferencesearch.SearchConfiguration;
import com.bytehamster.lib.preferencesearch.SearchPreferenceResult;
import com.bytehamster.lib.preferencesearch.SearchPreferenceResultListener;
import com.google.gson.Gson;
import com.limelight.DebugInfoActivity;
import com.limelight.BuildConfig;
import com.limelight.GameMenu;
import com.limelight.menu.GameMenuEditor;
import com.limelight.menu.GameMenuLayout;
import com.limelight.menu.QuickBarEditor;
import com.limelight.LimeLog;
import com.limelight.PcView;
import com.limelight.R;
import com.limelight.about.AboutSection;
import com.limelight.backup.BackupRestoreController;
import com.limelight.binding.audio.MicrophoneCaptureManager;
import com.limelight.binding.input.evdev.ShizukuBridge;
import com.limelight.binding.input.evdev.ShizukuInputCapture;
import com.limelight.customkeys.CustomKeyImport;
import com.limelight.customkeys.CustomKeyStore;
import com.limelight.customkeys.SpecialKeysManager;
import com.limelight.gestures.GestureEditor;
import com.limelight.session.BackgroundPolicy;
import com.limelight.binding.input.virtual_controller.keyboard.KeyBoardControllerConfigurationLoader;
import com.limelight.binding.video.MediaCodecHelper;
import com.limelight.theme.ThemeManager;
import com.limelight.utils.Dialog;
import com.limelight.utils.FileUriUtils;
import com.limelight.utils.PerformanceDataTracker;
import com.limelight.utils.UiHelper;
import org.json.JSONObject;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Arrays;
import java.util.Iterator;
import java.util.Map;
import java.util.Locale;

public class StreamSettings extends AppCompatActivity implements SearchPreferenceResultListener, SettingsSections.Host {
    // Set by BackupOpenActivity: the intent data is a backup file to restore
    public static final String EXTRA_RESTORE_BACKUP = "com.limelight.RESTORE_BACKUP";
    // Set when Settings was opened from a running stream, which reconnects when Settings closes
    public static final String EXTRA_RESUME_STREAM = "com.limelight.RESUME_STREAM";
    private boolean streamResumed;

    // NOTE: Words people use for the same settings. Searching any word of a group also finds what the other words find, ranked after direct matches.
    // NOTE: Groups stay small and specific, since every extra word widens the results of every query in its group.
    static final java.util.List<java.util.List<String>> SEARCH_SYNONYMS = java.util.Arrays.asList(
            java.util.Arrays.asList("mouse", "cursor", "pointer"),
            java.util.Arrays.asList("trackpad", "touchpad"),
            java.util.Arrays.asList("touch", "touchscreen", "finger"),
            java.util.Arrays.asList("keyboard", "keys", "typing"),
            java.util.Arrays.asList("controller", "gamepad", "joystick"),
            java.util.Arrays.asList("mic", "microphone"),
            java.util.Arrays.asList("audio", "sound", "volume"),
            java.util.Arrays.asList("fps", "frame rate", "refresh rate"),
            java.util.Arrays.asList("bitrate", "quality"),
            java.util.Arrays.asList("latency", "lag", "delay"),
            java.util.Arrays.asList("pip", "picture-in-picture", "background"),
            java.util.Arrays.asList("theme", "style", "color", "colour"),
            java.util.Arrays.asList("backup", "restore", "export", "import"));

    // Settings this fork hides are left out of search results too
    private static final String[] HIDDEN_FROM_SEARCH = {"share_performance_logs", "option_view_shared_pref_logs"};

    private String appliedStyle;
    private PreferenceConfiguration previousPrefs;
    private int previousDisplayPixelCount;

    private SettingsFragment prefsFragment;
    private SearchConfiguration searchConfiguration;
    private SettingsSections sections;

    // HACK for Android 9
    static DisplayCutout displayCutoutP;

    // Closing Settings that a stream opened goes straight back to that stream, once, even if the leave policy is not Resume
    @Override
    public void finish() {
        if (!streamResumed && getIntent() != null && getIntent().getBooleanExtra(EXTRA_RESUME_STREAM, false)) {
            streamResumed = true;
            com.limelight.session.SessionResumer.resumeNow(this);
        }
        super.finish();
    }

    void reloadSettings() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode mode = getActiveDisplay(StreamSettings.this, previousPrefs).getMode();
            previousDisplayPixelCount = mode.getPhysicalWidth() * mode.getPhysicalHeight();
        }
        prefsFragment = new SettingsFragment(PreferenceConfiguration.readPreferences(
                this,
                PreferenceManager.getDefaultSharedPreferences(this)
        ));
        getSupportFragmentManager().beginTransaction().replace(
                R.id.stream_settings, prefsFragment
        ).commitAllowingStateLoss();
    }

    @Override
    public boolean isSearchResultVisible(String key) {
        if (prefsFragment == null || prefsFragment.getPreferenceScreen() == null) {
            return true;
        }
        Preference preference = prefsFragment.findPreference(key);
        return preference != null && preference.isShown();
    }

    @Override
    public SearchPreferenceResultListener.Controls getSearchResultControls(String key) {
        Preference preference = prefsFragment == null ? null : prefsFragment.findPreference(key);
        if (preference == null) {
            return null;
        }
        Boolean checked = null;
        Runnable toggle = null;
        Runnable open = null;
        if (preference instanceof TwoStatePreference && !(preference instanceof AmoledBlackPreference)) {
            TwoStatePreference setting = (TwoStatePreference) preference;
            checked = setting.isChecked();
            toggle = () -> SwitchTargetPreference.toggle(setting);
            if (setting instanceof SwitchTargetPreference && setting.getOnPreferenceClickListener() != null) {
                open = () -> setting.getOnPreferenceClickListener().onPreferenceClick(setting);
            }
        }
        android.graphics.drawable.Drawable icon = preference.getIcon();
        if (icon != null && icon.getConstantState() != null) {
            icon = icon.getConstantState().newDrawable(getResources(), getTheme());
        }
        return new SearchPreferenceResultListener.Controls(preference.getTitle(), preference.getSummary(),
                icon, preference.isEnabled() && preference.isSelectable(), checked, open, toggle);
    }

    // Rebuilds the settings list with the result's categories expanded, because highlight() cannot reach collapsed items
    @Override
    public void onSearchResultClicked(@NonNull SearchPreferenceResult result) {
        result.closeSearchPage(this);
        prefsFragment = new SettingsFragment(PreferenceConfiguration.readPreferences(
                this,
                PreferenceManager.getDefaultSharedPreferences(this)
        ));
        prefsFragment.pendingSearchResult = result;
        getSupportFragmentManager().beginTransaction().replace(
                R.id.stream_settings, prefsFragment
        ).commitAllowingStateLoss();
    }

    @Override
    protected void onResume() {
        super.onResume();
        // The app style changed in settings while this screen was in the background
        if (ThemeManager.needsRecreate(this, appliedStyle)) {
            recreate();
        }
    }

    @Override
    protected void onCreate(Bundle savedInstanceState) {
//        setTheme(R.style.AppTheme);
        // Apply Material before inflating any views
        appliedStyle = ThemeManager.apply(this);
        getTheme().applyStyle(R.style.ThemeOverlay_SuperArtemis_SearchPage, true);
        super.onCreate(savedInstanceState);

        previousPrefs = PreferenceConfiguration.readPreferences(this);

        UiHelper.setLocale(this);

        setContentView(R.layout.activity_stream_settings);
        setupSearchBar();
        sections = new SettingsSections(this, findViewById(R.id.settings_sections));

//        UiHelper.notifyNewRootView(this);
    }

    // NOTE: The search bar stays above the list instead of scrolling away with it, so search is one tap from anywhere in settings.
    // NOTE: The search page opens in its own full-screen container on top of the bar and the list.
    // Search comes from the SearchPreference library by @ByteHamster (MIT)
    private void setupSearchBar() {
        searchConfiguration = new SearchConfiguration(this);
        searchConfiguration.setFragmentContainerViewId(R.id.settings_search_container);
        searchConfiguration.setBreadcrumbsEnabled(true);
        // Exact matching keeps short queries like "menu style" from ranking loosely related settings first
        searchConfiguration.setFuzzySearchEnabled(false);
        searchConfiguration.setTextHint(getString(R.string.search_settings_hint));
        for (String key : HIDDEN_FROM_SEARCH) {
            searchConfiguration.ignorePreference(key);
        }
        if (!ThemeManager.isSupported()) {
            searchConfiguration.ignorePreference(ThemeManager.PREF_KEY);
        }
        SearchConfiguration.setSynonyms(SEARCH_SYNONYMS);
        searchConfiguration.index(R.xml.preferences);
        findViewById(R.id.settings_search_bar).setOnClickListener(v -> searchConfiguration.showSearchFragment());
    }

    // Called once the settings list exists, so the section list can follow its scrolling
    @Override
    public void onSettingsListReady(androidx.preference.PreferenceFragmentCompat fragment) {
        if (sections != null) {
            sections.attach(fragment);
        }
    }

    @Override
    public void onAttachedToWindow() {
        super.onAttachedToWindow();

        // We have to use this hack on Android 9 because we don't have Display.getCutout()
        // which was added in Android 10.
        if (Build.VERSION.SDK_INT == Build.VERSION_CODES.P) {
            // Insets can be null when the activity is recreated on screen rotation
            // https://stackoverflow.com/questions/61241255/windowinsets-getdisplaycutout-is-null-everywhere-except-within-onattachedtowindo
            WindowInsets insets = getWindow().getDecorView().getRootWindowInsets();
            if (insets != null) {
                displayCutoutP = insets.getDisplayCutout();
            }
        }

        reloadSettings();
    }

    @Override
    public void onConfigurationChanged(Configuration newConfig) {
        super.onConfigurationChanged(newConfig);

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            Display.Mode mode = getActiveDisplay(StreamSettings.this, previousPrefs).getMode();

            // If the display's physical pixel count has changed, we consider that it's a new display
            // and we should reload our settings (which include display-dependent values).
            //
            // NB: We aren't using displayId here because that stays the same (DEFAULT_DISPLAY) when
            // switching between screens on a foldable device.
            if (mode.getPhysicalWidth() * mode.getPhysicalHeight() != previousDisplayPixelCount) {
                reloadSettings();
            }
        }
    }

    @Override
    // NOTE: This will NOT be called on Android 13+ with android:enableOnBackInvokedCallback="true"
    public void onBackPressed() {
        // The search page is on the back stack, so Back closes it first instead of ending Settings
        if (getSupportFragmentManager().getBackStackEntryCount() > 0) {
            super.onBackPressed();
            return;
        }
        finish();
    }

    public static class SettingsFragment extends PreferenceFragmentCompat {
        private static final int READ_REQUEST_CODE = 1001;
        private static final int READ_REQUEST_SPECIAL_CODE = 1002;
        private static final int RECORD_AUDIO_PERMISSION_REQUEST_CODE = 1003;

        private int nativeResolutionStartIndex = Integer.MAX_VALUE;
        private boolean nativeFramerateShown = false;

        private PreferenceConfiguration prevPrefConfig;
        SearchPreferenceResult pendingSearchResult;

        // Registers its file picker launchers here, because they must exist before the fragment starts
        private final BackupRestoreController backupRestore = new BackupRestoreController(this);
        private MicrophoneCaptureManager microphoneCaptureManager;
        private CheckBoxPreference microphoneEnablePreference;
        private ListPreference microphoneDevicePreference;
        private MicrophonePreviewPreference microphonePreviewPreference;
        private boolean pendingMicrophoneEnableAfterPermission;

        // Used by the system when it recreates the fragment, which reads the current settings itself
        public SettingsFragment() {
        }

        public SettingsFragment(PreferenceConfiguration prefCfg) {
            prevPrefConfig = prefCfg;
        }

        // A subclass rebuilt by the system (the profile editor) supplies the settings it edits before the screen is built
        protected void setPrevPrefConfig(PreferenceConfiguration prefCfg) {
            prevPrefConfig = prefCfg;
        }

        protected SharedPreferences getPrefs() {
            return getPreferenceManager().getSharedPreferences();
        }

        private void setValue(String preferenceKey, String value) {
            ListPreference pref = (ListPreference) findPreference(preferenceKey);

            pref.setValue(value);
        }

        private void appendPreferenceEntry(ListPreference pref, String newEntryName, String newEntryValue) {
            CharSequence[] newEntries = Arrays.copyOf(pref.getEntries(), pref.getEntries().length + 1);
            CharSequence[] newValues = Arrays.copyOf(pref.getEntryValues(), pref.getEntryValues().length + 1);

            // Add the new option
            newEntries[newEntries.length - 1] = newEntryName;
            newValues[newValues.length - 1] = newEntryValue;

            pref.setEntries(newEntries);
            pref.setEntryValues(newValues);
        }

        private void addNativeResolutionEntry(int nativeWidth, int nativeHeight, boolean insetsRemoved, boolean portrait, boolean is_custom) {
            ListPreference pref = (ListPreference) findPreference(PreferenceConfiguration.RESOLUTION_PREF_STRING);

            String newName;

            if (insetsRemoved) {
                newName = getResources().getString(R.string.resolution_prefix_native_fullscreen);
            }
            else {
                newName = is_custom ? getResources().getString(R.string.resolution_prefix_custom) : getResources().getString(R.string.resolution_prefix_native);
            }

            if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
                if (portrait) {
                    newName += " " + getResources().getString(R.string.resolution_prefix_native_portrait);
                }
                else {
                    newName += " " + getResources().getString(R.string.resolution_prefix_native_landscape);
                }
            }

            newName += " ("+nativeWidth+"x"+nativeHeight+")";

            String newValue = nativeWidth+"x"+nativeHeight;

            // Check if the native resolution is already present
            for (CharSequence value : pref.getEntryValues()) {
                if (newValue.equals(value.toString())) {
                    // It is present in the default list, so don't add it again
                    return;
                }
            }

            if (pref.getEntryValues().length < nativeResolutionStartIndex) {
                nativeResolutionStartIndex = pref.getEntryValues().length;
            }
            appendPreferenceEntry(pref, newName, newValue);
        }

        private void addNativeResolutionEntries(int nativeWidth, int nativeHeight, boolean insetsRemoved, boolean is_custom) {
            if (PreferenceConfiguration.isSquarishScreen(nativeWidth, nativeHeight)) {
                addNativeResolutionEntry(nativeHeight, nativeWidth, insetsRemoved, true, is_custom);
            }
            addNativeResolutionEntry(nativeWidth, nativeHeight, insetsRemoved, false, is_custom);
        }

        private void addNativeFrameRateEntry(float framerate, boolean is_custom) {
            if (!is_custom) {
                framerate = Math.round(framerate);
                if (framerate == 0) {
                    return;
                }
            }

            ListPreference pref = (ListPreference) findPreference(PreferenceConfiguration.FPS_PREF_STRING);
            String fpsValue = is_custom ? Float.toString(framerate) : Integer.toString(Math.round(framerate));
            String fpsName = (is_custom ? getResources().getString(R.string.resolution_prefix_custom) : getResources().getString(R.string.resolution_prefix_native)) +
                    " (" + fpsValue + " " + getResources().getString(R.string.fps_suffix_fps) + ")";

            // Check if the native frame rate is already present
            for (CharSequence value : pref.getEntryValues()) {
                if (fpsValue.equals(value.toString())) {
                    // It is present in the default list, so don't add it again
                    nativeFramerateShown = false;
                    return;
                }
            }

            appendPreferenceEntry(pref, fpsName, fpsValue);
            nativeFramerateShown = true;
        }

        private void removeValue(String preferenceKey, String value, Runnable onMatched) {
            int matchingCount = 0;

            ListPreference pref = (ListPreference) findPreference(preferenceKey);

            // Count the number of matching entries we'll be removing
            for (CharSequence seq : pref.getEntryValues()) {
                if (seq.toString().equalsIgnoreCase(value)) {
                    matchingCount++;
                }
            }

            // Create the new arrays
            CharSequence[] entries = new CharSequence[pref.getEntries().length-matchingCount];
            CharSequence[] entryValues = new CharSequence[pref.getEntryValues().length-matchingCount];
            int outIndex = 0;
            for (int i = 0; i < pref.getEntryValues().length; i++) {
                if (pref.getEntryValues()[i].toString().equalsIgnoreCase(value)) {
                    // Skip matching values
                    continue;
                }

                entries[outIndex] = pref.getEntries()[i];
                entryValues[outIndex] = pref.getEntryValues()[i];
                outIndex++;
            }

            if (pref.getValue().equalsIgnoreCase(value)) {
                onMatched.run();
            }

            // Update the preference with the new list
            pref.setEntries(entries);
            pref.setEntryValues(entryValues);
        }

        private void resetBitrateToDefault(SharedPreferences prefs, String res, String fps) {
            if (res == null) {
                res = prefs.getString(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.DEFAULT_RESOLUTION);
            }
            if (fps == null) {
                fps = prefs.getString(PreferenceConfiguration.FPS_PREF_STRING, PreferenceConfiguration.DEFAULT_FPS);
            }

            prefs.edit()
                    .putInt(PreferenceConfiguration.BITRATE_PREF_STRING,
                            PreferenceConfiguration.getDefaultBitrate(res, fps))
                    .apply();
        }

        @NonNull
        @Override
        public View onCreateView(@NonNull LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState) {
            View view = super.onCreateView(inflater, container, savedInstanceState);
            UiHelper.applyStatusBarPadding(view);
            return view;
        }

        public View onCreateView(LayoutInflater inflater, ViewGroup container, Bundle savedInstanceState, boolean unused) {
            return super.onCreateView(inflater, container, savedInstanceState);
        }

        @Override
        public void onCreatePreferences(Bundle bundle, String s) {
            if (prevPrefConfig == null) {
                prevPrefConfig = PreferenceConfiguration.readPreferences(requireContext());
            }
            initializePreferences();
        }

        public void initializePreferences() {
            addPreferencesFromResource(R.xml.preferences);
            PreferenceScreen screen = getPreferenceScreen();

            AppCompatActivity activity = (AppCompatActivity) requireActivity();

            expandPendingSearchTarget();
            setupBackupRestore();
            setupGameMenuEditor();
            setupCustomKeys();
            setupQuickBar();
            setupGestures();
            setupBackgroundPolicy();
            setupAppStyle();
            hideUpstreamPerformanceSharing();
            AboutSection.bind(this);
            com.limelight.presets.PresetsDialog.bind(this);
        com.limelight.hosthelp.LockKeyHelp.bind(this);
        com.limelight.theme.SurfaceLiftDialog.bind(this);
            PackageManager pm = activity.getPackageManager();

            // hide on-screen controls category on non touch screen devices
            if (!pm.hasSystemFeature(PackageManager.FEATURE_TOUCHSCREEN)) {
                PreferenceCategory category = findPreference("category_onscreen_controls");
                if (category != null) {
                    screen.removePreference(category);
                }
                category = findPreference("category_special_key_layout");
                if (category != null) {
                    screen.removePreference(category);
                }
                category = findPreference("category_full_keyboard");
                if (category != null) {
                    screen.removePreference(category);
                }
            }

            // Hide remote desktop mouse mode on pre-Oreo (which doesn't have pointer capture)
            // and NVIDIA SHIELD devices (which support raw mouse input in pointer capture mode)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    getActivity().getPackageManager().hasSystemFeature("com.nvidia.feature.shield")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_input_settings");
                category.removePreference(findPreference("checkbox_absolute_mouse_mode"));
            }

            // Hide gamepad motion sensor option when running on OSes before Android 12.
            // Support for motion, LED, battery, and other extensions were introduced in S.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_gamepad_motion_sensors"));
            }

            // Hide gamepad motion sensor fallback option if the device has no gyro or accelerometer
            if (!pm.hasSystemFeature(PackageManager.FEATURE_SENSOR_ACCELEROMETER) &&
                    !activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_SENSOR_GYROSCOPE)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_force_device_motion"));
                category.removePreference(findPreference("checkbox_gamepad_motion_fallback"));
            }

            // Hide USB driver options on devices without USB host support
            if (!pm.hasSystemFeature(PackageManager.FEATURE_USB_HOST)) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_gamepad_settings");
                category.removePreference(findPreference("checkbox_usb_bind_all"));
                category.removePreference(findPreference("checkbox_usb_driver"));
            }

            // Remove PiP mode on devices pre-Oreo, where the feature is not available (some low RAM devices),
            // and on Fire OS where it violates the Amazon App Store guidelines for some reason.
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    !pm.hasSystemFeature("android.software.picture_in_picture") ||
                    pm.hasSystemFeature("com.amazon.software.fireos")) {
                ListPreference policy = findPreference(BackgroundPolicy.PREF_KEY);
                if (policy != null) {
                    // Without picture-in-picture only Disconnect and Resume remain
                    policy.setEntries(Arrays.copyOf(policy.getEntries(), 2));
                    policy.setEntryValues(Arrays.copyOf(policy.getEntryValues(), 2));
                }
            }

            initializeMicrophonePreferences(screen);

            // Fire TV apps are not allowed to use WebViews or browsers, so hide the Help category
            /*if (getActivity().getPackageManager().hasSystemFeature("amazon.hardware.fire_tv")) {
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_help");
                screen.removePreference(category);
            }*/
            PreferenceCategory category_gamepad_settings =
                    (PreferenceCategory) findPreference("category_gamepad_settings");
            // Remove the vibration options if the device can't vibrate
            if (!((Vibrator)getActivity().getSystemService(Context.VIBRATOR_SERVICE)).hasVibrator()) {
                category_gamepad_settings.removePreference(findPreference("checkbox_vibrate_fallback"));
                category_gamepad_settings.removePreference(findPreference("seekbar_vibrate_fallback_strength"));
                // The entire OSC category may have already been removed by the touchscreen check above
                PreferenceCategory category = findPreference("category_onscreen_controls");
                if (category != null) {
                    category.removePreference(findPreference("checkbox_vibrate_osc"));
                }
                category = findPreference("category_special_key_layout");
                if (category != null) {
                    category.removePreference(findPreference("checkbox_vibrate_keyboard"));
                }
                category = findPreference("category_gamepad_settings");
                if (category != null) {
                    category.removePreference(findPreference("checkbox_enable_device_rumble"));
                }
            }
            else if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O ||
                    !((Vibrator)getActivity().getSystemService(Context.VIBRATOR_SERVICE)).hasAmplitudeControl()) {
                // Remove the vibration strength selector of the device doesn't have amplitude control
                category_gamepad_settings.removePreference(findPreference("seekbar_vibrate_fallback_strength"));
            }



            // Check custom refresh rate
            String customRefreshRateStr = prevPrefConfig.customRefreshRate;
            if (customRefreshRateStr != null && !customRefreshRateStr.isEmpty()) {
                try {
                    float customRefreshRateValue = Float.parseFloat(customRefreshRateStr.trim().replace(',', '.'));
                    if (customRefreshRateValue > 0) {
                        addNativeFrameRateEntry(customRefreshRateValue, true);
                    }
                } catch (NumberFormatException e) {
                    getPrefs().edit().remove(PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING).apply();
                }
            }

            Display display = activity.getWindowManager().getDefaultDisplay();
            float maxSupportedFps = display.getRefreshRate();

            // Hide non-supported resolution/FPS combinations
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                int maxSupportedResW = 0;

                // Add a native resolution with any insets included for users that don't want content
                // behind the notch of their display
                boolean hasInsets = false;
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.P) {
                    DisplayCutout cutout;

                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        // Use the much nicer Display.getCutout() API on Android 10+
                        cutout = display.getCutout();
                    }
                    else {
                        // Android 9 only
                        cutout = displayCutoutP;
                    }

                    if (cutout != null) {
                        int widthInsets = cutout.getSafeInsetLeft() + cutout.getSafeInsetRight();
                        int heightInsets = cutout.getSafeInsetBottom() + cutout.getSafeInsetTop();

                        if (widthInsets != 0 || heightInsets != 0) {
                            DisplayMetrics metrics = new DisplayMetrics();
                            display.getRealMetrics(metrics);

                            int width = Math.max(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);
                            int height = Math.min(metrics.widthPixels - widthInsets, metrics.heightPixels - heightInsets);

                            addNativeResolutionEntries(width, height, false, false);
                            hasInsets = true;
                        }
                    }
                }

                // Always allow resolutions that are smaller or equal to the active
                // display resolution because decoders can report total non-sense to us.
                // For example, a p201 device reports:
                // AVC Decoder: OMX.amlogic.avc.decoder.awesome
                // HEVC Decoder: OMX.amlogic.hevc.decoder.awesome
                // AVC supported width range: 64 - 384
                // HEVC supported width range: 64 - 544
                for (Display.Mode candidate : display.getSupportedModes()) {
                    // Some devices report their dimensions in the portrait orientation
                    // where height > width. Normalize these to the conventional width > height
                    // arrangement before we process them.

                    int width = Math.max(candidate.getPhysicalWidth(), candidate.getPhysicalHeight());
                    int height = Math.min(candidate.getPhysicalWidth(), candidate.getPhysicalHeight());

                    // Some TVs report strange values here, so let's avoid native resolutions on a TV
                    // unless they report greater than 4K resolutions.
                    if (!activity.getPackageManager().hasSystemFeature(PackageManager.FEATURE_TELEVISION) ||
                            (width > 3840 || height > 2160)) {
                        addNativeResolutionEntries(width, height, hasInsets, false);
                    }

                    if ((width >= 3840 || height >= 2160) && maxSupportedResW < 3840) {
                        maxSupportedResW = 3840;
                    }
                    else if ((width >= 2560 || height >= 1440) && maxSupportedResW < 2560) {
                        maxSupportedResW = 2560;
                    }
                    else if ((width >= 1920 || height >= 1080) && maxSupportedResW < 1920) {
                        maxSupportedResW = 1920;
                    }

                    if (candidate.getRefreshRate() > maxSupportedFps) {
                        maxSupportedFps = candidate.getRefreshRate();
                    }
                }

                // This must be called to do runtime initialization before calling functions that evaluate
                // decoder lists.
                MediaCodecHelper.initialize(getContext(), GlPreferences.readPreferences(requireContext()).glRenderer);

                MediaCodecInfo avcDecoder = MediaCodecHelper.findProbableSafeDecoder("video/avc", -1);
                MediaCodecInfo hevcDecoder = MediaCodecHelper.findProbableSafeDecoder("video/hevc", -1);

                if (avcDecoder != null) {
                    Range<Integer> avcWidthRange = avcDecoder.getCapabilitiesForType("video/avc").getVideoCapabilities().getSupportedWidths();

                    LimeLog.info("AVC supported width range: "+avcWidthRange.getLower()+" - "+avcWidthRange.getUpper());

                    // If 720p is not reported as supported, ignore all results from this API
                    if (avcWidthRange.contains(1280)) {
                        if (avcWidthRange.contains(3840) && maxSupportedResW < 3840) {
                            maxSupportedResW = 3840;
                        }
                        else if (avcWidthRange.contains(1920) && maxSupportedResW < 1920) {
                            maxSupportedResW = 1920;
                        }
                        else if (maxSupportedResW < 1280) {
                            maxSupportedResW = 1280;
                        }
                    }
                }

                if (hevcDecoder != null) {
                    Range<Integer> hevcWidthRange = hevcDecoder.getCapabilitiesForType("video/hevc").getVideoCapabilities().getSupportedWidths();

                    LimeLog.info("HEVC supported width range: "+hevcWidthRange.getLower()+" - "+hevcWidthRange.getUpper());

                    // If 720p is not reported as supported, ignore all results from this API
                    if (hevcWidthRange.contains(1280)) {
                        if (hevcWidthRange.contains(3840) && maxSupportedResW < 3840) {
                            maxSupportedResW = 3840;
                        }
                        else if (hevcWidthRange.contains(1920) && maxSupportedResW < 1920) {
                            maxSupportedResW = 1920;
                        }
                        else if (maxSupportedResW < 1280) {
                            maxSupportedResW = 1280;
                        }
                    }
                }

                LimeLog.info("Maximum resolution slot: "+maxSupportedResW);

                if (maxSupportedResW != 0) {
                    if (maxSupportedResW < 3840) {
                        // 4K is unsupported
                        removeEntryFromListAndSetValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_4K, PreferenceConfiguration.RES_1440P);
                    }
                    if (maxSupportedResW < 2560) {
                        // 1440p is unsupported
                        removeEntryFromListAndSetValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1440P, PreferenceConfiguration.RES_1080P);
                    }
                    if (maxSupportedResW < 1920) {
                        // 1080p is unsupported
                        removeEntryFromListAndSetValue(PreferenceConfiguration.RESOLUTION_PREF_STRING, PreferenceConfiguration.RES_1080P, PreferenceConfiguration.RES_720P);
                    }
                    // Never remove 720p
                }
            }
            else {
                // We can get the true metrics via the getRealMetrics() function (unlike the lies
                // that getWidth() and getHeight() tell to us).
                DisplayMetrics metrics = new DisplayMetrics();
                display.getRealMetrics(metrics);
                int width = Math.max(metrics.widthPixels, metrics.heightPixels);
                int height = Math.min(metrics.widthPixels, metrics.heightPixels);
                addNativeResolutionEntries(width, height, false, false);
            }

            // Add custom resolution at the end of the list after all standard and native display modes
            String customResStr = prevPrefConfig.customResolution;
            if (customResStr != null && !customResStr.isEmpty()) {
                String[] resolutionSegments = customResStr.split("x");
                if (resolutionSegments.length == 2) {
                    try {
                        addNativeResolutionEntries(Integer.parseInt(resolutionSegments[0]), Integer.parseInt(resolutionSegments[1]), false, true);
                    } catch (Exception e) {
                        e.printStackTrace();
                    }
                }
            }

            if (!PreferenceConfiguration.readPreferences(this.getActivity()).unlockFps) {
                // We give some extra room in case the FPS is rounded down
                if (maxSupportedFps < 118) {
                    removeEntryFromListAndSetValue(PreferenceConfiguration.FPS_PREF_STRING, "120", "90");
                }
                if (maxSupportedFps < 88) {
                    // 1080p is unsupported
                    removeEntryFromListAndSetValue(PreferenceConfiguration.FPS_PREF_STRING, "90", "60");
                }
                // Never remove 30 FPS or 60 FPS
            }
            addNativeFrameRateEntry(maxSupportedFps, false);

            // Android L introduces the drop duplicate behavior of releaseOutputBuffer()
            // that the unlock FPS option relies on to not massively increase latency.
            findPreference(PreferenceConfiguration.UNLOCK_FPS_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    // HACK: We need to let the preference change succeed before reinitializing to ensure
                    // it's reflected in the new layout.
                    reloadSettings();

                    // Allow the original preference change to take place
                    return true;
                }
            });

            // Remove HDR preference for devices below Nougat
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.N) {
                LimeLog.info("Excluding HDR toggle based on OS");
                PreferenceCategory category =
                        (PreferenceCategory) findPreference("category_video_settings");
                category.removePreference(findPreference("checkbox_enable_hdr"));
            }
            else {
                Display.HdrCapabilities hdrCaps = display.getHdrCapabilities();
                Log.d("HDR CAP", display + "");
                // We must now ensure our display is compatible with HDR10
                boolean foundHdr10 = false;
                if (hdrCaps != null) {
                    // getHdrCapabilities() returns null on Lenovo Lenovo Mirage Solo (vega), Android 8.0
                    for (int hdrType : hdrCaps.getSupportedHdrTypes()) {
                        if (hdrType == Display.HdrCapabilities.HDR_TYPE_HDR10) {
                            foundHdr10 = true;
                            break;
                        }
                    }
                }

                if (!foundHdr10) {
                    LimeLog.info("Excluding HDR toggle based on display capabilities");
                    PreferenceCategory category =
                            (PreferenceCategory) findPreference("category_video_settings");
                    category.removePreference(findPreference("checkbox_enable_hdr"));
                }
                else if (PreferenceConfiguration.isShieldAtvFirmwareWithBrokenHdr()) {
                    LimeLog.info("Disabling HDR toggle on old broken SHIELD TV firmware");
                    PreferenceCategory category =
                            (PreferenceCategory) findPreference("category_video_settings");
                    CheckBoxPreference hdrPref = (CheckBoxPreference) category.findPreference("checkbox_enable_hdr");
                    hdrPref.setEnabled(false);
                    hdrPref.setChecked(false);
                    hdrPref.setSummary("Update the firmware on your NVIDIA SHIELD Android TV to enable HDR");
                }
            }

            // Add a listener to the FPS and resolution preference
            // so the bitrate can be auto-adjusted
            findPreference(PreferenceConfiguration.RESOLUTION_PREF_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    SharedPreferences prefs = getPrefs();
                    String valueStr = (String) newValue;

                    // Detect if this value is the native resolution option
                    CharSequence[] values = ((ListPreference)preference).getEntryValues();
                    boolean isNativeRes = true;
                    for (int i = 0; i < values.length; i++) {
                        // Look for a match prior to the start of the native resolution entries
                        if (valueStr.equals(values[i].toString()) && i < nativeResolutionStartIndex) {
                            isNativeRes = false;
                            break;
                        }
                    }

                    // If this is native resolution, show the warning dialog
                    if (isNativeRes) {
                        Dialog.displayDialog(getActivity(),
                                getResources().getString(R.string.title_native_res_dialog),
                                getResources().getString(R.string.text_native_res_dialog),
                                false);
                    }

                    // Write the new bitrate value
                    resetBitrateToDefault(prefs, valueStr, null);

                    // Allow the original preference change to take place
                    return true;
                }
            });
            findPreference(PreferenceConfiguration.FPS_PREF_STRING).setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    SharedPreferences prefs = getPrefs();
                    String valueStr = (String) newValue;

                    // If this is native frame rate, show the warning dialog
                    CharSequence[] values = ((ListPreference)preference).getEntryValues();
                    if (nativeFramerateShown && values[values.length - 1].toString().equals(newValue.toString())) {
                        Dialog.displayDialog(getActivity(),
                                getResources().getString(R.string.title_native_fps_dialog),
                                getResources().getString(R.string.text_native_res_dialog),
                                false);
                    }

                    // Write the new bitrate value
                    resetBitrateToDefault(prefs, null, valueStr);

                    // Allow the original preference change to take place
                    return true;
                }
            });

            findPreference("checkbox_enable_perf_logging").setOnPreferenceChangeListener(new Preference.OnPreferenceChangeListener() {
                @Override
                public boolean onPreferenceChange(Preference preference, Object newValue) {
                    Boolean loggingEnabled = (Boolean) newValue;

                    if(!loggingEnabled) {
                        new PerformanceDataTracker().clearLogs(preference.getContext());
                    }

                    // Allow the original preference change to take place
                    return true;
                }
            });

            Preference _pref;
            _pref = findPreference("import_keyboard_file");
            if (_pref != null) {
                _pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/json");
                        startActivityForResult(intent, READ_REQUEST_CODE);
                        return false;
                    }
                });
            }

            _pref = findPreference("import_special_button_file");
            if (_pref != null) {
                _pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        Intent intent = new Intent(Intent.ACTION_OPEN_DOCUMENT);
                        intent.addCategory(Intent.CATEGORY_OPENABLE);
                        intent.setType("application/json");
                        startActivityForResult(intent, READ_REQUEST_SPECIAL_CODE);
                        return false;
                    }
                });
            }

            _pref = findPreference("share_performance_logs");
            if (_pref != null) {
                _pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        Context context = preference.getContext();
                        PerformanceDataTracker tracker = new PerformanceDataTracker();
                        String logs = tracker.getLog(context);

                        if (logs == null || logs.trim().isEmpty()) {
                            Toast.makeText(context, context.getString(R.string.toast_no_logs), Toast.LENGTH_SHORT).show();
                            return false;
                        }

                        String prefixMessage = context.getString(R.string.email_prefix_message);
                        String emailRecipient = context.getString(R.string.email_recipient);
                        String emailSubject = context.getString(R.string.email_subject);
                        String chooserTitle = context.getString(R.string.email_chooser_title);
                        String noEmailClientsMsg = context.getString(R.string.toast_no_email_clients);

                        try {
                            File cacheDir = context.getCacheDir();
                            File logFile = new File(cacheDir, "artemistics_logs.txt");
                            try (FileOutputStream fos = new FileOutputStream(logFile)) {
                                fos.write(logs.getBytes(StandardCharsets.UTF_8));
                            }

                            Uri logFileUri = FileProvider.getUriForFile(context,
                                    context.getPackageName() + ".fileprovider",
                                    logFile);

                            Intent emailIntent = new Intent(Intent.ACTION_SEND);
                            emailIntent.setType("text/plain");
                            emailIntent.putExtra(Intent.EXTRA_EMAIL, new String[]{emailRecipient});
                            emailIntent.putExtra(Intent.EXTRA_SUBJECT, emailSubject);
                            emailIntent.putExtra(Intent.EXTRA_TEXT, prefixMessage);
                            emailIntent.putExtra(Intent.EXTRA_STREAM, logFileUri);

                            emailIntent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);

                            context.startActivity(Intent.createChooser(emailIntent, chooserTitle));
                        } catch (IOException e) {
                            Log.d("PerformanceDataTracker", "Error creating log file");
                        } catch (android.content.ActivityNotFoundException ex) {
                            Toast.makeText(context, noEmailClientsMsg, Toast.LENGTH_SHORT).show();
                        }
                        return false;
                    }
                });
            }

            _pref = findPreference("export_keyboard_file");
            if (_pref != null) {
                _pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(Preference preference) {
                        File file = new File(requireActivity().getExternalCacheDir(),"export_settings");
                        if(!file.exists()){
                            file.mkdir();
                        }
                        File file1= getJsonContent(requireActivity(),file);
                        if(file1==null){
                            Toast.makeText(requireActivity(),getString(R.string.pref_error_occurred),Toast.LENGTH_SHORT).show();
                            return false;
                        }
                        Uri uri;
                        Intent intent = new Intent(Intent.ACTION_SEND);
                        intent.addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION);
                        String authority= BuildConfig.APPLICATION_ID+".fileprovider";
                        uri = FileProvider.getUriForFile(requireActivity(),authority,file1);
                        intent.putExtra(Intent.EXTRA_STREAM, uri);
                        intent.setType("application/json");
                        startActivity(Intent.createChooser(intent,getString(R.string.pref_save_keyboard_profile)));
                        return false;
                    }
                });
            }

            _pref = findPreference("pref_debug_info");
            if (_pref != null) {
                _pref.setOnPreferenceClickListener(new Preference.OnPreferenceClickListener() {
                    @Override
                    public boolean onPreferenceClick(@NonNull Preference preference) {
                        Intent intent=new Intent(requireActivity(), DebugInfoActivity.class);
                        requireActivity().startActivity(intent);
                        return false;
                    }
                });
            }

            EditTextPreference bitrateEditPref = findPreference(PreferenceConfiguration.CUSTOM_BITRATE_PREF_STRING);
            if (bitrateEditPref != null) {
                bitrateEditPref.setOnBindEditTextListener((EditText editText) -> {
                    editText.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(5)});
                });

                bitrateEditPref.setOnPreferenceChangeListener((preference, newValue) -> {
                    String value = (String) newValue;
                    final int bitrate;
                    try {
                        float bitrateValue = Float.parseFloat(value.trim().replace(',', '.'));
                        if (Float.isNaN(bitrateValue) || bitrateValue < 0 || bitrateValue > 9999) {
                            throw new NumberFormatException();
                        }
                        bitrate = (int) (bitrateValue * 1000);
                    } catch (NumberFormatException e) {
                        Toast.makeText(getActivity(), R.string.pref_enter_value_0_9999, Toast.LENGTH_SHORT).show();
                        return false;
                    }
                    SharedPreferences prefs = getPrefs();
                    prefs.edit().putInt(PreferenceConfiguration.BITRATE_PREF_STRING, bitrate).apply();
                    Toast.makeText(getActivity(), getString(R.string.pref_set_success), Toast.LENGTH_SHORT).show();
                    return true;
                });
            }

            // The Custom Resolution dialog validates the size itself (CustomResolutionPreference); a saved size reloads the
            // settings so the picker lists it in its Custom section
            Preference resolutionEditPref = findPreference(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING);
            if (resolutionEditPref != null) {
                resolutionEditPref.setOnPreferenceChangeListener((preference, newValue) -> {
                    editAndReload(PreferenceConfiguration.CUSTOM_RESOLUTION_PREF_STRING, (String) newValue);
                    return true;
                });
            }

            EditTextPreference customRefreshRatePref = findPreference(PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING);
            if (customRefreshRatePref != null) {
                customRefreshRatePref.setOnBindEditTextListener((EditText editText) -> {
                    editText.setInputType(InputType.TYPE_CLASS_NUMBER | InputType.TYPE_NUMBER_FLAG_DECIMAL);
                    editText.setFilters(new InputFilter[]{new InputFilter.LengthFilter(7)});
                });

                customRefreshRatePref.setOnPreferenceChangeListener((preference, newValue) -> {
                    try {
                        float refreshRate = Float.parseFloat(((String) newValue).trim().replace(',', '.'));
                        if (Float.isNaN(refreshRate) || refreshRate < 0.001f || refreshRate > 9999) {
                            throw new NumberFormatException();
                        }

                        String formattedValue = String.format(Locale.ROOT, "%.3f", refreshRate)
                                .replaceAll("0+$", "").replaceAll("\\.$", "");
                        customRefreshRatePref.setText(formattedValue);
                        reloadSettings();
                    } catch (NumberFormatException e) {
                        Toast.makeText(getActivity(), R.string.pref_enter_value_0_9999, Toast.LENGTH_SHORT).show();
                    }
                    return false;
                });
            }
        }

        private void initializeMicrophonePreferences(PreferenceScreen screen) {
            microphoneEnablePreference = findPreference(PreferenceConfiguration.ENABLE_MICROPHONE_PREF_STRING);
            microphoneDevicePreference = findPreference(PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING);
            microphonePreviewPreference = findPreference("microphone_preview");

            if (microphoneEnablePreference != null) {
                microphoneEnablePreference.setOnPreferenceChangeListener((preference, newValue) -> {
                    boolean enableMicrophone = (Boolean) newValue;

                    if (enableMicrophone &&
                            !MicrophoneCaptureManager.hasRecordAudioPermission(requireContext())) {
                        pendingMicrophoneEnableAfterPermission = true;
                        requestPermissions(
                                new String[] { Manifest.permission.RECORD_AUDIO },
                                RECORD_AUDIO_PERMISSION_REQUEST_CODE);
                        return false;
                    }

                    pendingMicrophoneEnableAfterPermission = false;
                    getPrefs().edit()
                            .putBoolean(PreferenceConfiguration.ENABLE_MICROPHONE_PREF_STRING, enableMicrophone)
                            .apply();
                    microphoneEnablePreference.setChecked(enableMicrophone);

                    if (isResumed()) {
                        refreshMicrophonePreview();
                    }
                    return false;
                });
            }

            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                getPrefs().edit()
                        .putString(PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING, "0")
                        .apply();
                screen.removePreferenceRecursively(PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING);
                microphoneDevicePreference = null;
            }
            else {
                populateMicrophoneDevicePreference();

                if (microphoneDevicePreference != null) {
                    microphoneDevicePreference.setOnPreferenceChangeListener((preference, newValue) -> {
                        String selectedDeviceId = (String) newValue;
                        getPrefs().edit()
                                .putString(PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING, selectedDeviceId)
                                .apply();
                        microphoneDevicePreference.setValue(selectedDeviceId);

                        if (isResumed()) {
                            refreshMicrophonePreview();
                        }
                        return false;
                    });
                }
            }

            if (microphonePreviewPreference != null) {
                int statusResId = MicrophoneCaptureManager.hasRecordAudioPermission(requireContext()) ?
                        R.string.microphone_preview_inactive :
                        R.string.microphone_preview_permission_required;
                microphonePreviewPreference.updatePreviewState(getString(statusResId), 0.0, false);
            }
        }

        private void populateMicrophoneDevicePreference() {
            if (microphoneDevicePreference == null || Build.VERSION.SDK_INT < Build.VERSION_CODES.M) {
                return;
            }

            java.util.List<MicrophoneCaptureManager.InputDeviceEntry> deviceEntries =
                    MicrophoneCaptureManager.getAvailableInputDevices(requireContext());
            CharSequence[] labels = new CharSequence[deviceEntries.size() + 1];
            CharSequence[] values = new CharSequence[deviceEntries.size() + 1];

            labels[0] = getString(R.string.microphone_device_default);
            values[0] = "0";

            String selectedValue = getPrefs().getString(
                    PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING, "0");
            boolean hasSelectedDevice = "0".equals(selectedValue);

            for (int i = 0; i < deviceEntries.size(); i++) {
                MicrophoneCaptureManager.InputDeviceEntry deviceEntry = deviceEntries.get(i);
                labels[i + 1] = deviceEntry.label;
                values[i + 1] = Integer.toString(deviceEntry.id);
                if (values[i + 1].equals(selectedValue)) {
                    hasSelectedDevice = true;
                }
            }

            if (!hasSelectedDevice) {
                selectedValue = "0";
                getPrefs().edit()
                        .putString(PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING, selectedValue)
                        .apply();
                if (microphonePreviewPreference != null) {
                    microphonePreviewPreference.updatePreviewState(
                            getString(R.string.microphone_preview_selected_missing), 0.0, false);
                }
            }

            microphoneDevicePreference.setEntries(labels);
            microphoneDevicePreference.setEntryValues(values);
            microphoneDevicePreference.setValue(selectedValue);
        }

        private int getSelectedMicrophoneDeviceId() {
            String selectedValue = getPrefs().getString(
                    PreferenceConfiguration.MICROPHONE_DEVICE_PREF_STRING, "0");
            try {
                return Integer.parseInt(selectedValue);
            }
            catch (NumberFormatException e) {
                return 0;
            }
        }

        private MicrophoneCaptureManager getMicrophoneCaptureManager() {
            if (microphoneCaptureManager == null) {
                microphoneCaptureManager = new MicrophoneCaptureManager(requireContext());
            }
            return microphoneCaptureManager;
        }

        private void refreshMicrophonePreview() {
            if (!isAdded() || microphonePreviewPreference == null) {
                return;
            }

            stopMicrophonePreview();

            if (!MicrophoneCaptureManager.hasRecordAudioPermission(requireContext())) {
                microphonePreviewPreference.updatePreviewState(
                        getString(R.string.microphone_preview_permission_required), 0.0, false);
                return;
            }

            if (!getMicrophoneCaptureManager().startPreview(
                    getSelectedMicrophoneDeviceId(),
                    (level, signalDetected, status) -> {
                        if (microphonePreviewPreference != null) {
                            microphonePreviewPreference.updatePreviewState(
                                    status, level, signalDetected);
                        }
                    })) {
                microphonePreviewPreference.updatePreviewState(
                        getString(R.string.microphone_preview_open_failed), 0.0, false);
            }
        }

        private void stopMicrophonePreview() {
            if (microphoneCaptureManager != null) {
                microphoneCaptureManager.stop();
            }
        }

        private void removeEntryFromListAndSetValue(String resolutionPrefString, String entryToRemove, String nextDefault) {
            removeValue(resolutionPrefString, entryToRemove, new Runnable() {
                @Override
                public void run() {
                    SharedPreferences prefs = getPrefs();
                    setValue(resolutionPrefString, nextDefault);
                    resetBitrateToDefault(prefs, null, null);
                }
            });
        }

        private void editAndReload(String prefKey, String newVal) {
            SharedPreferences prefs = getPrefs();
            prefs.edit().putString(prefKey, newVal).apply();

            reloadSettings();
        }

        protected void reloadSettings() {
            // HACK: We need to let the preference change succeed before reinitializing to ensure
            // it's reflected in the new layout.
            final Handler h = new Handler();
            h.postDelayed(new Runnable() {
                @Override
                public void run() {
                    // Ensure the activity is still open when this timeout expires
                    StreamSettings settingsActivity = (StreamSettings) SettingsFragment.this.getActivity();
                    if (settingsActivity != null) {
                        settingsActivity.reloadSettings();
                    }
                }
            }, 500);
        }

        // A clicked search result can sit in a collapsed section, so its sections open before the list is drawn
        private void expandPendingSearchTarget() {
            if (pendingSearchResult != null) {
                Preference target = findPreference(pendingSearchResult.getKey());
                if (target != null) {
                    expandParents(target);
                }
            }
        }

        // The editor holds the menu style picker and the section order with their live preview, so there is no separate setting for either
        private void setupGameMenuEditor() {
            Preference customize = findPreference("pref_customize_game_menu");
            if (customize != null) {
                customize.setOnPreferenceClickListener(preference -> {
                    SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> GameMenuEditor.show(ThemeManager.dialogContext(requireContext()), prefs, null));
                    return true;
                });
            }
        }

        // Material You needs Android 12 for wallpaper colors, and the screen rebuilds right away so the change is visible
        // NOTE: Sharing performance logs emails them to the upstream Artemis dataset, and the dashboard link shows that dataset.
        // NOTE: Neither belongs to this fork, so both are hidden while local performance logging stays available.
        private void hideUpstreamPerformanceSharing() {
            for (String key : new String[] {"share_performance_logs", "option_view_shared_pref_logs"}) {
                Preference preference = findPreference(key);
                if (preference != null) {
                    preference.setVisible(false);
                }
            }
        }

        private void setupAppStyle() {
            // Pure black changes every window, so the screen rebuilds right away like it does for a new app style
            Preference amoled = findPreference(ThemeManager.PREF_AMOLED);
            if (amoled != null) {
                amoled.setOnPreferenceChangeListener((preference, newValue) -> {
                    requireActivity().getWindow().getDecorView().post(() -> requireActivity().recreate());
                    return true;
                });
            }
            Preference style = findPreference(ThemeManager.PREF_KEY);
            if (style == null) {
                return;
            }
            if (!ThemeManager.isSupported()) {
                style.setVisible(false);
                return;
            }
            // AppStylePreference opens the Material palette picker, and the screen rebuilds right away so the change is visible
            style.setOnPreferenceChangeListener((preference, newValue) -> {
                requireActivity().getWindow().getDecorView().post(() -> requireActivity().recreate());
                return true;
            });
        }

        // The summary spells out what each choice costs, since the trade-off is battery against convenience
        private void setupBackgroundPolicy() {
            ListPreference policy = findPreference(BackgroundPolicy.PREF_KEY);
            if (policy == null) {
                return;
            }
            SharedPreferences prefs = PreferenceManager.getDefaultSharedPreferences(requireContext());
            String current = BackgroundPolicy.get(prefs);
            if (!BackgroundPolicy.PIP.equals(current) || Arrays.asList(policy.getEntryValues()).contains(BackgroundPolicy.PIP)) {
                policy.setValue(current);
            }
            else {
                policy.setValue(BackgroundPolicy.DISCONNECT);
            }
            policy.setSummaryProvider(preference -> {
                String value = ((ListPreference) preference).getValue();
                if (BackgroundPolicy.RESUME.equals(value)) {
                    return getString(R.string.summary_background_resume);
                }
                if (BackgroundPolicy.PIP.equals(value)) {
                    return getString(R.string.summary_background_pip);
                }
                return getString(R.string.summary_background_disconnect);
            });
        }

        private void setupGestures() {
            // The row opens the editor, the switch after its divider turns every multi-finger gesture on or off
            Preference resetFloating = findPreference(com.limelight.menu.FloatingMenuPlacement.RESET_POSITION);
            if (resetFloating != null) {
                resetFloating.setOnPreferenceClickListener(preference -> {
                    com.limelight.menu.FloatingMenuPlacement.clearSavedPosition(getPreferenceManager().getSharedPreferences());
                    return true;
                });
            }

            Preference gestures = findPreference(GestureEditor.ENABLED_PREF);
            if (gestures != null) {
                gestures.setOnPreferenceClickListener(preference -> {
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> GestureEditor.show(ThemeManager.dialogContext(requireContext()), PreferenceManager.getDefaultSharedPreferences(requireContext())));
                    return true;
                });
            }
        }

        private void setupQuickBar() {
            Preference quickBar = findPreference("pref_quick_bar");
            if (quickBar != null) {
                quickBar.setOnPreferenceClickListener(preference -> {
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> QuickBarEditor.show(ThemeManager.dialogContext(requireContext()), PreferenceManager.getDefaultSharedPreferences(requireContext()), null));
                    return true;
                });
            }
        }

        private static final int SHIZUKU_PERMISSION_REQUEST_CODE = 10042;
        private Object shizukuRegistration;
        private boolean shizukuStatusListenerRegistered;
        private String pendingShizukuToggleKey;

        private final Runnable shizukuActiveStatusListener = () -> {
            if (isAdded()) {
                requireActivity().runOnUiThread(this::updateShizukuSummaries);
            }
        };

        private void setupCustomKeys() {
            bindKeyboardService();
            bindShizukuInputGrab();

            Preference customKeys = findPreference("pref_custom_keys");
            if (customKeys != null) {
                customKeys.setOnPreferenceClickListener(preference -> {
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> SpecialKeysManager.show(ThemeManager.dialogContext(requireContext()), null));
                    return true;
                });
            }
        }

        private void setupBackupRestore() {
            Preference backupPref = findPreference("pref_backup_settings");
            if (backupPref != null) {
                backupPref.setOnPreferenceClickListener(preference -> {
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> backupRestore.showBackupOptions());
                    return true;
                });
            }
            Preference restorePref = findPreference("pref_restore_settings");
            if (restorePref != null) {
                restorePref.setOnPreferenceClickListener(preference -> {
                    com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () -> backupRestore.chooseRestoreFile());
                    return true;
                });
            }
        }

        // NOTE: Android keeps Alt+Tab, the Windows key and some other shortcuts of a physical keyboard for itself unless the keyboard service is on (upstream #556).
        // NOTE: The row says whether the service is on and opens Android's accessibility page, because only the user can turn a service on.
        private void bindKeyboardService() {
            Preference service = findPreference("pref_keyboard_service");
            if (service == null) {
                return;
            }
            service.setSummary(isKeyboardServiceOn(requireContext()) ? R.string.summary_keyboard_service_on : R.string.summary_keyboard_service_off);
            service.setOnPreferenceClickListener(preference -> {
                com.limelight.ui.SafeRun.run(requireContext(), preference.getKey(), () ->
                        startActivity(new Intent(android.provider.Settings.ACTION_ACCESSIBILITY_SETTINGS)));
                return true;
            });
        }

        private void bindShizukuInputGrab() {
            if (ShizukuInputCapture.isSupported() && shizukuRegistration == null) {
                shizukuRegistration = ShizukuBridge.addListeners(
                        (requestCode, granted) -> {
                            if (requestCode != SHIZUKU_PERMISSION_REQUEST_CODE || !isAdded()) {
                                return;
                            }
                            requireActivity().runOnUiThread(() -> {
                                updateShizukuSummaries();
                                if (!granted && pendingShizukuToggleKey != null) {
                                    showShizukuErrorDialog(pendingShizukuToggleKey,
                                            R.string.shizuku_status_permission_denied);
                                }
                                pendingShizukuToggleKey = null;
                            });
                        },
                        () -> {
                            if (isAdded()) {
                                requireActivity().runOnUiThread(this::updateShizukuSummaries);
                            }
                        },
                        () -> {
                            if (isAdded()) {
                                requireActivity().runOnUiThread(this::updateShizukuSummaries);
                            }
                        });
            }
            if (!shizukuStatusListenerRegistered) {
                ShizukuInputCapture.addActiveStatusListener(shizukuActiveStatusListener);
                shizukuStatusListenerRegistered = true;
            }

            Preference.OnPreferenceChangeListener listener = (preference, newValue) -> {
                boolean enabled = Boolean.TRUE.equals(newValue);
                String key = preference.getKey();
                if (enabled) {
                    if (!ShizukuInputCapture.isSupported()) {
                        showShizukuErrorDialog(key, R.string.shizuku_status_unsupported);
                        return false;
                    }
                    if (!ShizukuInputCapture.isShizukuRunning()) {
                        showShizukuErrorDialog(key, R.string.shizuku_status_not_running);
                        return true;
                    }
                    if (!ShizukuInputCapture.hasPermission()) {
                        pendingShizukuToggleKey = key;
                        ShizukuInputCapture.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
                    }
                }
                if (getView() != null) {
                    getView().post(this::updateShizukuSummaries);
                }
                return true;
            };

            CheckBoxPreference keyGrab = findPreference(PreferenceConfiguration.CHECKBOX_SHIZUKU_KEY_GRAB);
            if (keyGrab != null) {
                keyGrab.setOnPreferenceChangeListener(listener);
                keyGrab.setEnabled(ShizukuInputCapture.isSupported());
            }
            CheckBoxPreference mouseGrab = findPreference(PreferenceConfiguration.CHECKBOX_SHIZUKU_MOUSE_GRAB);
            if (mouseGrab != null) {
                mouseGrab.setOnPreferenceChangeListener(listener);
                mouseGrab.setEnabled(ShizukuInputCapture.isSupported());
            }
            updateShizukuSummaries();
        }

        private void showShizukuErrorDialog(String prefKey, int messageRes) {
            if (!isAdded()) {
                return;
            }
            new androidx.appcompat.app.AlertDialog.Builder(ThemeManager.dialogContext(requireContext()))
                    .setTitle(R.string.title_shizuku_grab_dialog)
                    .setMessage(messageRes)
                    .setPositiveButton(R.string.shizuku_action_retry, (dialog, which) -> {
                        if (!ShizukuInputCapture.isSupported()) {
                            return;
                        }
                        if (ShizukuInputCapture.isShizukuRunning() && !ShizukuInputCapture.hasPermission()) {
                            pendingShizukuToggleKey = prefKey;
                            ShizukuInputCapture.requestPermission(SHIZUKU_PERMISSION_REQUEST_CODE);
                        } else {
                            updateShizukuSummaries();
                        }
                    })
                    .setNegativeButton(R.string.shizuku_action_disable, (dialog, which) -> {
                        CheckBoxPreference pref = findPreference(prefKey);
                        if (pref != null) {
                            pref.setChecked(false);
                        }
                        updateShizukuSummaries();
                    })
                    .show();
        }

        private void updateShizukuSummaries() {
            if (!isAdded()) {
                return;
            }
            String status;
            if (!ShizukuInputCapture.isSupported()) {
                status = getString(R.string.shizuku_status_unsupported);
            } else if (!ShizukuInputCapture.isShizukuRunning()) {
                status = getString(R.string.shizuku_status_not_running);
            } else if (!ShizukuInputCapture.hasPermission()) {
                status = getString(R.string.shizuku_status_not_granted);
            } else if (ShizukuInputCapture.isAnyActive()) {
                status = getString(R.string.shizuku_status_capturing,
                        ShizukuInputCapture.getActiveKbdCount(),
                        ShizukuInputCapture.getActiveMouseCount());
            } else {
                status = getString(R.string.shizuku_status_ready_idle);
            }

            CheckBoxPreference keyGrab = findPreference(PreferenceConfiguration.CHECKBOX_SHIZUKU_KEY_GRAB);
            if (keyGrab != null) {
                keyGrab.setSummary(getString(R.string.summary_shizuku_key_grab) + " [" + status + "]");
            }
            CheckBoxPreference mouseGrab = findPreference(PreferenceConfiguration.CHECKBOX_SHIZUKU_MOUSE_GRAB);
            if (mouseGrab != null) {
                mouseGrab.setSummary(getString(R.string.summary_shizuku_mouse_grab) + " [" + status + "]");
            }
        }

        static boolean isKeyboardServiceOn(Context context) {
            String enabled = android.provider.Settings.Secure.getString(context.getContentResolver(),
                    android.provider.Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES);
            String service = new android.content.ComponentName(context, com.limelight.KeyboardAccessibilityService.class).flattenToString();
            return enabled != null && enabled.contains(service);
        }

        private void scrollToTop(String key) {
            Preference target = findPreference(key);
            RecyclerView list = getListView();
            if (target == null || list == null || !(list.getAdapter() instanceof PreferenceGroup.PreferencePositionCallback)
                    || !(list.getLayoutManager() instanceof LinearLayoutManager)) {
                return;
            }
            int position = ((PreferenceGroup.PreferencePositionCallback) list.getAdapter()).getPreferenceAdapterPosition(target);
            if (position >= 0) {
                // 64dp leaves room for the section header above the result, which a 16dp offset pushed under the search bar
                ((LinearLayoutManager) list.getLayoutManager()).scrollToPositionWithOffset(position, (int) (64 * getResources().getDisplayMetrics().density));
            }
        }

        private static void expandParents(Preference preference) {
            PreferenceGroup parent = preference.getParent();
            while (parent != null) {
                parent.setInitialExpandedChildrenCount(Integer.MAX_VALUE);
                parent = parent.getParent();
            }
        }

        @Override
        public void onViewCreated(@NonNull View view, Bundle savedInstanceState) {
            super.onViewCreated(view, savedInstanceState);
            // Material draws each section as one rounded container
            if (SettingsListStyle.apply(getListView())) {
                setDivider(null);
            }
            if (pendingSearchResult != null) {
                String targetKey = pendingSearchResult.getKey();
                pendingSearchResult.highlight(this);
                pendingSearchResult = null;
                // The library scrolls the result to the very top, so the final offset follows right behind it in the same frame and once more when the list has settled
                getListView().post(() -> scrollToTop(targetKey));
                getListView().postDelayed(() -> scrollToTop(targetKey), 350);
            }
            if (getActivity() instanceof SettingsSections.Host) {
                ((SettingsSections.Host) getActivity()).onSettingsListReady(this);
            }
            // A backup opened from another app goes straight to the password prompt or restore preview, once
            Intent intent = requireActivity().getIntent();
            if (intent.getBooleanExtra(EXTRA_RESTORE_BACKUP, false) && intent.getData() != null) {
                intent.removeExtra(EXTRA_RESTORE_BACKUP);
                backupRestore.startRestore(intent.getData());
            }
        }

        @Override
        public void onResume() {
            super.onResume();
            refreshMicrophonePreview();
            // The user may come back from the accessibility page with the keyboard service turned on or off
            bindKeyboardService();
            updateShizukuSummaries();
        }

        @Override
        public void onPause() {
            stopMicrophonePreview();
            super.onPause();
        }

        @Override
        public void onDestroy() {
            if (ShizukuInputCapture.isSupported() && shizukuRegistration != null) {
                ShizukuBridge.removeListeners((ShizukuBridge.ListenerRegistration) shizukuRegistration);
                shizukuRegistration = null;
            }
            if (shizukuStatusListenerRegistered) {
                ShizukuInputCapture.removeActiveStatusListener(shizukuActiveStatusListener);
                shizukuStatusListenerRegistered = false;
            }
            stopMicrophonePreview();
            microphoneCaptureManager = null;
            backupRestore.shutdown();
            super.onDestroy();
        }

        @Override
        public void onActivityResult(int requestCode, int resultCode, Intent data) {
            super.onActivityResult(requestCode, resultCode, data);
            if (requestCode == READ_REQUEST_CODE && resultCode == Activity.RESULT_OK && data.getData() != null) {
                try {
                    Uri uri = data.getData();
                    String json = FileUriUtils.openUriForRead(getActivity(), uri);
                    if (TextUtils.isEmpty(json)) {
                        Toast.makeText(getActivity(), getString(R.string.pref_empty_file), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    String name = getPrefs().getString(KeyBoardControllerConfigurationLoader.OSC_PREFERENCE, KeyBoardControllerConfigurationLoader.OSC_PREFERENCE_VALUE);
                    SharedPreferences.Editor prefEditor = requireActivity().getSharedPreferences(name, Activity.MODE_PRIVATE).edit();
                    JSONObject object = new JSONObject(json);
                    Iterator it = object.keys();
                    prefEditor.clear();
                    while (it.hasNext()) {
                        String key = (String) it.next();// 获得key
                        String value = object.getString(key);// 获得value
                        prefEditor.putString(key, value);
                    }
                    prefEditor.apply();
                    Toast.makeText(getActivity(), getString(R.string.pref_import_success), Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    e.printStackTrace();
                    Toast.makeText(getActivity(), getString(R.string.pref_error_occurred) + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
                return;
            }

            if (requestCode == READ_REQUEST_SPECIAL_CODE && resultCode == Activity.RESULT_OK
                    && data != null && data.getData() != null) {
                try {
                    Uri uri = data.getData();
                    String json = FileUriUtils.openUriForRead(getActivity(), uri);
                    if (TextUtils.isEmpty(json)) {
                        Toast.makeText(getActivity(), getString(R.string.pref_empty_file), Toast.LENGTH_SHORT).show();
                        return;
                    }
                    CustomKeyImport.confirm(requireContext(), json);
                } catch (CustomKeyStore.FormatException e) {
                    Toast.makeText(getActivity(), R.string.wrong_import_format, Toast.LENGTH_SHORT).show();
                } catch (Exception e) {
                    e.printStackTrace();
                    Toast.makeText(getActivity(), getString(R.string.pref_error_occurred) + e.getMessage(), Toast.LENGTH_SHORT).show();
                }
            }
        }

        @Override
        public void onRequestPermissionsResult(int requestCode, @NonNull String[] permissions, @NonNull int[] grantResults) {
            super.onRequestPermissionsResult(requestCode, permissions, grantResults);

            if (requestCode != RECORD_AUDIO_PERMISSION_REQUEST_CODE) {
                return;
            }

            boolean granted = grantResults.length > 0 &&
                    grantResults[0] == PackageManager.PERMISSION_GRANTED;

            if (granted) {
                if (pendingMicrophoneEnableAfterPermission && microphoneEnablePreference != null) {
                    getPrefs().edit()
                            .putBoolean(PreferenceConfiguration.ENABLE_MICROPHONE_PREF_STRING, true)
                            .apply();
                    microphoneEnablePreference.setChecked(true);
                }
                pendingMicrophoneEnableAfterPermission = false;
                if (isResumed()) {
                    refreshMicrophonePreview();
                }
                return;
            }

            pendingMicrophoneEnableAfterPermission = false;
            if (microphoneEnablePreference != null) {
                microphoneEnablePreference.setChecked(false);
            }
            getPrefs().edit()
                    .putBoolean(PreferenceConfiguration.ENABLE_MICROPHONE_PREF_STRING, false)
                    .apply();
            Toast.makeText(requireContext(), R.string.microphone_permission_denied, Toast.LENGTH_SHORT).show();
            if (microphonePreviewPreference != null) {
                microphonePreviewPreference.updatePreviewState(
                        getString(R.string.microphone_preview_permission_required), 0.0, false);
            }
        }

        @Override
        public void onDisplayPreferenceDialog(@NonNull Preference preference) {
            if (preference.getClass() == ListPreference.class || preference.getClass() == ValueListPreference.class) {
                showListSettingChoices((ListPreference) preference);
            } else if (preference instanceof EditTextPreference
                    && (PreferenceConfiguration.CUSTOM_BITRATE_PREF_STRING.equals(preference.getKey())
                    || PreferenceConfiguration.CUSTOM_REFRESH_RATE_PREF_STRING.equals(preference.getKey()))) {
                String tag = "androidx.preference.PreferenceFragment.DIALOG";
                if (getParentFragmentManager().findFragmentByTag(tag) == null) {
                    NumberPreferenceDialog dialog = NumberPreferenceDialog.create(preference.getKey());
                    dialog.setTargetFragment(this, 0);
                    dialog.show(getParentFragmentManager(), tag);
                }
            } else if (preference instanceof ConfirmDeleteOscPreference) {
                DialogFragment dialogFragment = ConfirmDeleteOscPreference.DialogFragmentCompat.newInstance(preference.getKey());
                dialogFragment.setTargetFragment(this, 0);
                dialogFragment.show(getFragmentManager(), null);
            } else if (preference instanceof ConfirmDeleteKeyboardPreference) {
                DialogFragment dialogFragment = ConfirmDeleteKeyboardPreference.DialogFragmentCompat.newInstance(preference.getKey());
                dialogFragment.setTargetFragment(this, 0);
                dialogFragment.show(getFragmentManager(), null);
            } else super.onDisplayPreferenceDialog(preference);
        }

        private void showListSettingChoices(ListPreference preference) {
            CharSequence[] labels = preference.getEntries();
            CharSequence[] values = preference.getEntryValues();
            if (labels == null || values == null || labels.length != values.length) {
                return;
            }
            int icon = "list_microphone_initial_state".equals(preference.getKey())
                    ? R.drawable.ic_gm_microphone : R.drawable.ic_sa_tune;
            com.limelight.ui.ChoiceList choices = new com.limelight.ui.ChoiceList(
                    com.limelight.ui.ThemedDialogs.builder(requireContext()), icon,
                    preference.getDialogTitle(), R.string.game_menu_cancel).useFooterCancel();
            for (int index = 0; index < labels.length; index++) {
                String value = values[index].toString();
                choices.add(0, labels[index], value.equals(preference.getValue()), () -> {
                    if (preference.callChangeListener(value)) {
                        preference.setValue(value);
                    }
                });
            }
            android.app.AlertDialog dialog = choices.show();
            com.limelight.ui.Dialogs.reshowOnRotation(dialog, () -> showListSettingChoices(preference));
        }

        private File getJsonContent(Context context,File file){
            String name = getPrefs().getString(KeyBoardControllerConfigurationLoader.OSC_PREFERENCE, KeyBoardControllerConfigurationLoader.OSC_PREFERENCE_VALUE);
            SharedPreferences pref = context.getSharedPreferences(name, Activity.MODE_PRIVATE);
            Map<String,?> map = pref.getAll();
            File file1= new File(file,name+".json");
            String jsonStr=new Gson().toJson(map);
            if(!FileUriUtils.writerFileString(file1,jsonStr)){
                return null;
            }
            return file1;
        }

        //获取所有设置项配置文件
        private File getAllJsonData(File file){
            SharedPreferences pref = getPrefs();
            Map<String,?> map = pref.getAll();
            //获取适配电脑的数据库信息
//            List<ComputerDetails> map= new ComputerDatabaseManager(context).getAllComputers();
            File file1= new File(file,"allJSON.json");
            String jsonStr=new Gson().toJson(map);
            if(!FileUriUtils.writerFileString(file1,jsonStr)){
                return null;
            }
            return file1;
        }
    }
}

