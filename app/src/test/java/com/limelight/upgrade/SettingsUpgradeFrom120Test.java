package com.limelight.upgrade;

import static org.junit.Assert.assertArrayEquals;
import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertNotNull;
import static org.junit.Assert.assertNull;
import static org.junit.Assert.assertTrue;

import android.content.ContentValues;
import android.content.Context;
import android.content.SharedPreferences;
import android.database.sqlite.SQLiteDatabase;

import androidx.preference.PreferenceManager;
import androidx.test.core.app.ApplicationProvider;

import com.limelight.GameMenu;
import com.limelight.computers.ComputerDatabaseManager;
import com.limelight.customkeys.CustomKey;
import com.limelight.customkeys.CustomKeyStore;
import com.limelight.customkeys.KeyStep;
import com.limelight.nvstream.http.ComputerDetails;
import com.limelight.nvstream.jni.MoonBridge;
import com.limelight.preferences.PreferenceConfiguration;
import com.limelight.profiles.ProfilesManager;
import com.limelight.profiles.ProfilesTestAccess;
import com.limelight.profiles.SettingsProfile;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.ByteArrayInputStream;
import java.io.File;
import java.io.FileOutputStream;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.security.cert.CertificateFactory;
import java.security.cert.X509Certificate;
import java.util.Base64;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;

// NOTE: Seeds app data in the exact formats Super Artemis 1.2.0 (tag v1.2.0) wrote, then loads it with the current code. Every value is made up.
// NOTE: The key names and file layouts below were read from the v1.2.0 sources (PreferenceConfiguration, ProfilesManager, CustomKeyStore, ComputerDatabaseManager).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class SettingsUpgradeFrom120Test {
    // Throwaway self-signed EC certificate used only to exercise X.509 parsing
    private static final String TEST_CERT_BASE64 =
            "MIIBUzCB+aADAgECAggKZIWhFrRkHzAKBggqhkjOPQQDAzAdMRswGQYDVQQDExJTdXBlciBBcnRlbWlzIFRlc3QwIBcNMjYxMDA3MTMyODMyWhgPMjEyNjA5MTMxMzI4MzJaMB0xGzAZBgNVBAMTElN1cGVyIEFydGVtaXMgVGVzdDBZMBMGByqGSM49AgEGCCqGSM49AwEHA0IABH+k0XIVeuiL6HWrM5BV+Gacy6lWwXQP4T9wxgDrfJ3yjNiWHqpOVRuvy2StnvNAFd4yLqeBXcqhv6cZdF6RuBKjITAfMB0GA1UdDgQWBBRDW2mPLgZ3b++IKY1gkcmVcRyWuDAKBggqhkjOPQQDAwNJADBGAiEAxHzAWdrE6azQvlGPv0clEVYMYcNMOwamLRNMRHXrdVQCIQDbsmEI/pC21IBj1BCf5JlGEC8kXea6O0Zl06CNj2c/kg==";

    private static final String PROFILE_A = "11111111-1111-4111-8111-111111111111";
    private static final String PROFILE_B = "22222222-2222-4222-8222-222222222222";

    // A profiles.json as 1.2.0 wrote it: Gson of ProfilesData, options as a plain map, numbers without a type tag
    private static final String PROFILES_JSON_120 = "{\"profiles\":["
            + "{\"uuid\":\"" + PROFILE_A + "\",\"name\":\"Couch\",\"createdUtc\":1700000000000,\"modifiedUtc\":1700000100000,"
            + "\"options\":{\"list_fps\":\"120\",\"list_resolution\":\"1920x1080\",\"seekbar_bitrate_kbps\":30000,\"checkbox_enable_hdr\":true,\"checkbox_enable_microphone\":false}},"
            + "{\"uuid\":\"" + PROFILE_B + "\",\"name\":\"Travel\",\"createdUtc\":1700000200000,\"modifiedUtc\":1700000300000,"
            + "\"options\":{\"list_fps\":\"30\",\"seekbar_deadzone\":9}}"
            + "],\"activeProfileId\":\"" + PROFILE_B + "\",\"defaultTemplateId\":\"" + PROFILE_A + "\"}";

    // A specialPrefs "special_key" value as 1.2.0 wrote it: plain shortcut, stepped key with a hotkey, and a key without an ID
    private static final String CUSTOM_KEYS_JSON_120 = "{\"data\":["
            + "{\"id\":\"kabc1\",\"name\":\"Fake Copy\",\"sticky\":false,\"keys\":[\"0xA2\",\"0x43\"],\"icon\":\"copy\"},"
            + "{\"id\":\"kabc2\",\"name\":\"Fake Macro\",\"sticky\":false,\"keys\":[\"0x41\"],\"icon\":\"bolt\","
            + "\"steps\":[{\"type\":\"combo\",\"keys\":[\"0x41\"]},{\"type\":\"wait\",\"amount\":250},{\"type\":\"text\",\"text\":\"hello sample\"},"
            + "{\"type\":\"hold\",\"keys\":[\"0x10\"]},{\"type\":\"release\",\"keys\":[\"0x10\"]},{\"type\":\"repeat\",\"amount\":3},{\"type\":\"action\",\"text\":\"mic_toggle\"}],"
            + "\"hotkey\":[\"0xA2\",\"0x31\"],\"hotkeyToPc\":true},"
            + "{\"name\":\"Fake Esc\",\"sticky\":true,\"keys\":[\"VK_RETURN\"]}"
            + "]}";

    private Context context;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        context = ApplicationProvider.getApplicationContext();
        ProfilesTestAccess.reset(context);
        prefs = PreferenceManager.getDefaultSharedPreferences(context);
        prefs.edit().clear().commit();
        context.getSharedPreferences(GameMenu.PREF_NAME, Context.MODE_PRIVATE).edit().clear().commit();
        context.deleteDatabase("computers4.db");
    }

    @Test
    public void settingsWrittenBy120LoadWithTheSameValues() {
        prefs.edit()
                .putString("list_resolution", "2560x1440")
                .putString("list_fps", "90")
                .putInt("seekbar_bitrate_kbps", 45000)
                .putString("list_audio_config", "51")
                .putString("list_video_scale_mode", "fill")
                .putString("video_format", "forceh265")
                .putString("frame_pacing", "smoothness")
                .putBoolean("checkbox_enable_hdr", true)
                .putString("list_background_policy", "resume")
                .putString("analog_scrolling", "left")
                .putString("mouse_mode_list", "2")
                .putInt("seekbar_deadzone", 12)
                .putBoolean("checkbox_enable_microphone", true)
                .putString("list_microphone_device", "3")
                .putString("list_microphone_initial_state", "follow_last")
                .putInt("seekbar_network_grace_seconds", 45)
                .putString("list_landscape_side", "reverse")
                .putInt("seekbar_resolution_scale_factor", 80)
                .putBoolean("checkbox_mouse_nav_buttons", true)
                .putString("edit_diy_w_h", "1234x567")
                .putString("custom_refresh_rate", "75")
                .commit();

        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);

        assertEquals(2560, config.width);
        assertEquals(1440, config.height);
        assertEquals(90f, config.fps, 0f);
        assertEquals(45000, config.bitrate);
        assertEquals(MoonBridge.AUDIO_CONFIGURATION_51_SURROUND, config.audioConfiguration);
        assertEquals(PreferenceConfiguration.ScaleMode.FILL, config.videoScaleMode);
        assertEquals(PreferenceConfiguration.FormatOption.FORCE_HEVC, config.videoFormat);
        assertEquals(PreferenceConfiguration.FRAME_PACING_MAX_SMOOTHNESS, config.framePacing);
        assertTrue(config.enableHdr);
        assertFalse(config.enablePip);
        assertEquals("resume", prefs.getString("list_background_policy", null));
        assertEquals(PreferenceConfiguration.AnalogStickForScrolling.LEFT, config.analogStickForScrolling);
        assertTrue(config.touchscreenTrackpad);
        assertFalse(config.enableMultiTouchScreen);
        assertEquals(12, config.deadzonePercentage);
        assertTrue(config.enableMicrophone);
        assertEquals(3, config.microphoneDeviceId);
        assertEquals(PreferenceConfiguration.MICROPHONE_INITIAL_STATE_FOLLOW_LAST, config.microphoneInitialState);
        assertEquals(45, config.networkGraceSeconds);
        assertEquals(PreferenceConfiguration.LANDSCAPE_REVERSE, config.landscapeSide);
        assertEquals(80, config.resolutionScaleFactor);
        assertTrue(config.mouseNavButtons);
        assertEquals("1234x567", config.customResolution);
        assertEquals("75", config.customRefreshRate);
    }

    // NOTE: Settings from before the 1.x releases still migrate. The old keys are removed and the new keys carry the value, so a second read agrees with the first.
    @Test
    public void oldPreferenceKeysStillMigrateToTheCurrentKeys() {
        prefs.edit()
                .putString("list_resolution_fps", "1080p60")
                .putBoolean("checkbox_51_surround", true)
                .putBoolean("checkbox_stretch_video", true)
                .putBoolean("checkbox_enforce_refresh_rate", true)
                .putBoolean("checkbox_disable_frame_drop", true)
                .putInt("seekbar_bitrate", 20)
                .putBoolean("checkbox_enable_pip", true)
                .commit();

        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);

        assertEquals(1920, config.width);
        assertEquals(1080, config.height);
        assertEquals(60f, config.fps, 0f);
        assertEquals(20000, config.bitrate);
        assertEquals(MoonBridge.AUDIO_CONFIGURATION_51_SURROUND, config.audioConfiguration);
        assertEquals(PreferenceConfiguration.ScaleMode.STRETCH, config.videoScaleMode);
        assertTrue(config.enforceDisplayMode);
        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, config.framePacing);
        assertTrue(config.enablePip);

        assertFalse(prefs.contains("list_resolution_fps"));
        assertFalse(prefs.contains("checkbox_51_surround"));
        assertFalse(prefs.contains("checkbox_stretch_video"));
        assertFalse(prefs.contains("checkbox_enforce_refresh_rate"));
        assertFalse(prefs.contains("checkbox_disable_frame_drop"));
        assertEquals("1920x1080", prefs.getString("list_resolution", null));
        // The migration stores the float as text, so 60.0 is the stored form
        assertEquals(60f, Float.parseFloat(prefs.getString("list_fps", null)), 0f);
        assertEquals("51", prefs.getString("list_audio_config", null));
        assertEquals("stretch", prefs.getString("list_video_scale_mode", null));
        assertEquals("balanced", prefs.getString("frame_pacing", null));

        PreferenceConfiguration again = PreferenceConfiguration.readPreferences(context);
        assertEquals(config.width, again.width);
        assertEquals(config.fps, again.fps, 0f);
        assertEquals(config.framePacing, again.framePacing);
        assertEquals(config.videoScaleMode, again.videoScaleMode);
    }

    @Test
    public void removedWarpFramePacingFromOlderReleasesBecomesBalanced() {
        prefs.edit().putString("frame_pacing", "warp2").commit();

        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);

        assertEquals(PreferenceConfiguration.FRAME_PACING_BALANCED, config.framePacing);
        assertEquals("balanced", prefs.getString("frame_pacing", null));
    }

    @Test
    public void profilesFileWrittenBy120LoadsWithOrderActiveAndTemplate() throws IOException {
        writeProfilesFile(PROFILES_JSON_120);

        ProfilesManager manager = ProfilesManager.getInstance();
        assertTrue(manager.load(context));

        List<SettingsProfile> profiles = manager.getProfiles();
        assertEquals(2, profiles.size());
        assertEquals(UUID.fromString(PROFILE_A), profiles.get(0).getUuid());
        assertEquals("Couch", profiles.get(0).getName());
        assertEquals(1700000000000L, profiles.get(0).getCreatedUtc());
        assertEquals(1700000100000L, profiles.get(0).getModifiedUtc());
        assertEquals("120", profiles.get(0).getOptions().get("list_fps"));
        assertEquals("1920x1080", profiles.get(0).getOptions().get("list_resolution"));
        assertEquals(30000, ((Number) profiles.get(0).getOptions().get("seekbar_bitrate_kbps")).intValue());
        assertEquals(Boolean.TRUE, profiles.get(0).getOptions().get("checkbox_enable_hdr"));
        assertEquals("Travel", profiles.get(1).getName());

        assertEquals("Travel", manager.getActiveName());
        assertEquals(UUID.fromString(PROFILE_A), manager.getDefaultTemplateId());
        assertEquals("120", manager.defaultTemplateOptions().get("list_fps"));
    }

    // NOTE: The active profile from the old file overlays the plain settings when the stream reads them, as it did in 1.2.0.
    @Test
    public void activeProfileFrom120StillOverridesTheBaseSettings() throws IOException {
        writeProfilesFile(PROFILES_JSON_120);
        prefs.edit().putString("list_fps", "60").putInt("seekbar_deadzone", 5).putString("list_resolution", "1280x720").commit();
        assertTrue(ProfilesManager.getInstance().load(context));

        PreferenceConfiguration config = PreferenceConfiguration.readPreferences(context);

        // Travel is active: it sets fps and the deadzone, and leaves the resolution to the base settings
        assertEquals(30f, config.fps, 0f);
        assertEquals(9, config.deadzonePercentage);
        assertEquals(1280, config.width);
        assertEquals(720, config.height);
    }

    @Test
    public void profilesFileFrom120SurvivesASaveAndReload() throws IOException {
        writeProfilesFile(PROFILES_JSON_120);
        ProfilesManager manager = ProfilesManager.getInstance();
        assertTrue(manager.load(context));
        assertTrue(manager.save(context));

        // load() clears the in-memory profiles first, so this reads the file that save() just wrote
        ProfilesManager reloaded = manager;
        assertTrue(reloaded.load(context));

        assertEquals(2, reloaded.getProfiles().size());
        assertEquals("Travel", reloaded.getActiveName());
        assertEquals(UUID.fromString(PROFILE_A), reloaded.getDefaultTemplateId());
        assertEquals("120", reloaded.getProfiles().get(0).getOptions().get("list_fps"));
    }

    @Test
    public void customKeysWrittenBy120LoadWithStepsHotkeysAndIcons() throws Exception {
        context.getSharedPreferences(GameMenu.PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString(GameMenu.KEY_NAME, CUSTOM_KEYS_JSON_120).commit();

        List<CustomKey> keys = CustomKeyStore.load(context);

        assertEquals(3, keys.size());

        CustomKey copy = keys.get(0);
        assertEquals("kabc1", copy.id);
        assertEquals("Fake Copy", copy.name);
        assertEquals("copy", copy.icon);
        assertFalse(copy.sticky);
        assertEquals(java.util.Arrays.asList(0xA2, 0x43), copy.keys);
        assertTrue(copy.isSingleCombo());
        assertNull(copy.hotkey);

        CustomKey macro = keys.get(1);
        assertEquals("kabc2", macro.id);
        assertEquals("bolt", macro.icon);
        assertEquals(7, macro.steps.size());
        assertEquals(KeyStep.combo(java.util.Collections.singletonList(0x41)), macro.steps.get(0));
        assertEquals(KeyStep.waitMs(250), macro.steps.get(1));
        assertEquals(KeyStep.text("hello sample"), macro.steps.get(2));
        assertEquals(KeyStep.hold(0x10), macro.steps.get(3));
        assertEquals(KeyStep.release(0x10), macro.steps.get(4));
        assertEquals(KeyStep.repeat(3), macro.steps.get(5));
        assertEquals(KeyStep.action("mic_toggle"), macro.steps.get(6));
        assertNotNull(macro.hotkey);
        assertEquals(java.util.Arrays.asList(0xA2, 0x31), macro.hotkey.virtualKeys());
        assertTrue(macro.hotkey.toPc);

        // A key saved without an ID gets its list position, so its saved on-screen position still matches
        CustomKey enter = keys.get(2);
        assertEquals("2", enter.id);
        assertEquals("Fake Esc", enter.name);
        assertTrue(enter.sticky);
        assertEquals(java.util.Collections.singletonList(0x0D), enter.keys);
    }

    @Test
    public void customKeysFrom120KeepEveryFieldAfterASaveAndReload() throws Exception {
        context.getSharedPreferences(GameMenu.PREF_NAME, Context.MODE_PRIVATE)
                .edit().putString(GameMenu.KEY_NAME, CUSTOM_KEYS_JSON_120).commit();
        List<CustomKey> before = CustomKeyStore.load(context);

        CustomKeyStore.save(context, before);
        List<CustomKey> after = CustomKeyStore.load(context);

        assertEquals(before.size(), after.size());
        for (int i = 0; i < before.size(); i++) {
            assertEquals(before.get(i).id, after.get(i).id);
            assertEquals(before.get(i).name, after.get(i).name);
            assertEquals(before.get(i).icon, after.get(i).icon);
            assertEquals(before.get(i).sticky, after.get(i).sticky);
            assertEquals(before.get(i).keys, after.get(i).keys);
            assertEquals(before.get(i).steps, after.get(i).steps);
            assertEquals(before.get(i).hotkey == null, after.get(i).hotkey == null);
        }
        assertEquals(before.get(1).hotkey.virtualKeys(), after.get(1).hotkey.virtualKeys());
        assertEquals(before.get(1).hotkey.toPc, after.get(1).hotkey.toPc);
    }

    @Test
    public void savedPcsWrittenBy120LoadWithAddressesMacAndCertificate() throws Exception {
        seedComputersDb120();

        ComputerDatabaseManager db = new ComputerDatabaseManager(context);
        try {
            Map<String, ComputerDetails> hosts = new HashMap<>();
            for (ComputerDetails details : db.getAllComputers()) {
                hosts.put(details.uuid, details);
            }
            assertEquals(2, hosts.size());

            ComputerDetails full = hosts.get("sample-uuid-0001");
            assertNotNull(full);
            assertEquals("Sample Desk", full.name);
            assertEquals("192.0.2.10", full.localAddress.address);
            assertEquals(47989, full.localAddress.port);
            assertEquals("198.51.100.20", full.remoteAddress.address);
            assertEquals(48000, full.remoteAddress.port);
            assertEquals(48000, full.externalPort);
            assertEquals("sample-pc.invalid", full.manualAddress.address);
            assertEquals("2001:db8::10", full.ipv6Address.address);
            assertEquals("02:00:00:00:00:01", full.macAddress);
            assertEquals(ComputerDetails.State.UNKNOWN, full.state);
            assertArrayEquals(testCertificate().getEncoded(), full.serverCert.getEncoded());

            // A PC added by hand and never reached has only a manual address, no MAC and no certificate
            ComputerDetails manualOnly = hosts.get("sample-uuid-0002");
            assertNotNull(manualOnly);
            assertEquals("Sample Laptop", manualOnly.name);
            assertEquals("203.0.113.5", manualOnly.manualAddress.address);
            assertNull(manualOnly.localAddress);
            assertNull(manualOnly.remoteAddress);
            assertNull(manualOnly.macAddress);
            assertNull(manualOnly.serverCert);
            assertEquals(com.limelight.nvstream.http.NvHTTP.DEFAULT_HTTP_PORT, manualOnly.externalPort);
        }
        finally {
            db.close();
        }
    }

    // NOTE: A saved PC from 1.2.0 keeps its home address when a poll over Tailscale reports the Tailscale address as local.
    @Test
    public void savedHomeAddressSurvivesATailscalePollAfterTheUpgrade() throws Exception {
        seedComputersDb120();
        ComputerDatabaseManager db = new ComputerDatabaseManager(context);
        ComputerDetails saved;
        try {
            saved = db.getComputerByUUID("sample-uuid-0001");
        }
        finally {
            db.close();
        }
        assertNotNull(saved);

        ComputerDetails poll = new ComputerDetails();
        poll.state = ComputerDetails.State.ONLINE;
        poll.name = saved.name;
        poll.localAddress = new ComputerDetails.AddressTuple("100.100.0.9", 47989);
        saved.update(poll);

        assertEquals("192.0.2.10", saved.localAddress.address);
    }

    private void writeProfilesFile(String json) throws IOException {
        File file = new File(new File(context.getFilesDir(), "profiles"), "profiles.json");
        file.getParentFile().mkdirs();
        try (FileOutputStream out = new FileOutputStream(file)) {
            out.write(json.getBytes(StandardCharsets.UTF_8));
        }
    }

    // The Computers table of computers4.db with the JSON Addresses column, as 1.2.0 created and filled it
    private void seedComputersDb120() throws Exception {
        SQLiteDatabase raw = context.openOrCreateDatabase("computers4.db", 0, null);
        try {
            raw.execSQL("CREATE TABLE IF NOT EXISTS Computers(UUID TEXT PRIMARY KEY, ComputerName TEXT NOT NULL, Addresses TEXT NOT NULL, MacAddress TEXT, ServerCert TEXT)");

            ContentValues full = new ContentValues();
            full.put("UUID", "sample-uuid-0001");
            full.put("ComputerName", "Sample Desk");
            full.put("Addresses", "{\"local\":{\"address\":\"192.0.2.10\",\"port\":47989},\"remote\":{\"address\":\"198.51.100.20\",\"port\":48000},"
                    + "\"manual\":{\"address\":\"sample-pc.invalid\",\"port\":47989},\"ipv6\":{\"address\":\"2001:db8::10\",\"port\":47989}}");
            full.put("MacAddress", "02:00:00:00:00:01");
            full.put("ServerCert", testCertificate().getEncoded());
            raw.insertOrThrow("Computers", null, full);

            ContentValues manual = new ContentValues();
            manual.put("UUID", "sample-uuid-0002");
            manual.put("ComputerName", "Sample Laptop");
            manual.put("Addresses", "{\"manual\":{\"address\":\"203.0.113.5\",\"port\":47989}}");
            manual.putNull("MacAddress");
            manual.putNull("ServerCert");
            raw.insertOrThrow("Computers", null, manual);
        }
        finally {
            raw.close();
        }
    }

    private static X509Certificate testCertificate() throws Exception {
        return (X509Certificate) CertificateFactory.getInstance("X.509").generateCertificate(
                new ByteArrayInputStream(Base64.getDecoder().decode(TEST_CERT_BASE64)));
    }
}
