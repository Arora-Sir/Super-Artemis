package com.limelight.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertTrue;

import android.content.SharedPreferences;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;

import com.limelight.R;
import com.limelight.customkeys.CustomKey;
import com.limelight.customkeys.CustomKeyStore;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.Arrays;

// NOTE: A key made in the bar editor is pinned at once, scrolled into view, and kept when the user switches sets and comes back (it used to vanish from the bar on Save).
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class QuickBarEditorKeysTest {
    private AppCompatActivity activity;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        org.robolectric.android.controller.ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
        controller.get().setTheme(R.style.AppTheme_MaterialYou);
        activity = controller.setup().get();
        prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().clear().commit();
        BarSets.save(activity, new BarSets.State(Arrays.asList(
                new BarSets.Set("Desktop", Arrays.asList(
                        new BarSets.Bar(BarSets.TOP_LEFT, 3, false, 0, 0, new ArrayList<>()))),
                new BarSets.Set("Game", Arrays.asList(
                        new BarSets.Bar(BarSets.TOP_RIGHT, 3, false, 0, 0, new ArrayList<>())))), 0));
    }

    private QuickBarEditor.Session open() {
        QuickBarEditor.Session session = new QuickBarEditor.Session(activity, prefs, null, 0);
        session.open();
        ShadowLooper.idleMainLooper();
        return session;
    }

    @Test
    public void aNewKeyIsPinnedToTheSelectedBarAtOnce() throws Exception {
        QuickBarEditor.Session session = open();
        CustomKey key = CustomKeyStore.upsert(activity, new CustomKey(null, "Gemini Talk", false, "mic", Arrays.asList(0xA2, 0x4D)));

        session.keyCreated(key);

        assertTrue(QuickBarEditor.pinnedItems(session.rowsByBar.get(0)).contains(QuickBarLayout.customKeyItem(key.id)));
    }

    @Test
    public void aNewKeyStaysPinnedAfterSwitchingSetsAndBack() throws Exception {
        QuickBarEditor.Session session = open();
        CustomKey key = CustomKeyStore.upsert(activity, new CustomKey(null, "Gemini Talk", false, "mic", Arrays.asList(0xA2, 0x4D)));
        session.keyCreated(key);

        session.showSet(1);
        session.showSet(0);

        assertEquals(Arrays.asList(QuickBarLayout.customKeyItem(key.id)), QuickBarEditor.pinnedItems(session.rowsByBar.get(0)));
    }

    // NOTE: The style chosen in the editor is a draft. It is written on Save only, so Cancel leaves the setting alone.
    @Test
    public void theStyleIsADraftUntilSave() {
        QuickBarEditor.Session session = open();
        assertEquals(QuickBarLook.STYLE_RAIL, session.style);
        assertTrue(session.body.findViewById(R.id.quick_bar_style_rail).isSelected());

        session.body.findViewById(R.id.quick_bar_style_round).performClick();

        assertEquals(QuickBarLook.STYLE_ROUND, session.style);
        assertTrue(session.body.findViewById(R.id.quick_bar_style_round).isSelected());
        assertTrue(!session.body.findViewById(R.id.quick_bar_style_rail).isSelected());
        assertEquals(QuickBarLook.STYLE_RAIL, QuickBarLook.read(activity));
    }

    @Test
    public void resettingPositionIsUndoableWithoutChangingTheAnchorOrSavedBar() {
        QuickBarEditor.Session session = open();
        session.bar().offsetXDp = 20;
        session.bar().offsetYDp = -16;
        session.refresh();
        String anchor = session.bar().anchor;

        session.resetPosition.performClick();

        assertEquals(anchor, session.bar().anchor);
        assertEquals(0, session.bar().offsetXDp);
        assertEquals(0, session.bar().offsetYDp);

        android.app.AlertDialog dialog =
                (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.app.AlertDialog.BUTTON_NEUTRAL).performClick();
        assertEquals(20, session.bar().offsetXDp);
        assertEquals(-16, session.bar().offsetYDp);
        assertEquals(0, BarSets.load(activity).sets.get(0).bars.get(0).offsetXDp);
    }

    @Test
    public void saveWritesTheChosenStyle() {
        QuickBarEditor.Session session = open();
        session.body.findViewById(R.id.quick_bar_style_handle).performClick();
        android.app.AlertDialog dialog = (android.app.AlertDialog) org.robolectric.shadows.ShadowDialog.getLatestDialog();
        dialog.getButton(android.app.AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(QuickBarLook.STYLE_HANDLE, QuickBarLook.read(activity));
    }
}
