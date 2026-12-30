package com.limelight.customkeys;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.content.SharedPreferences;
import android.view.View;
import android.view.ViewGroup;
import android.widget.EditText;

import androidx.appcompat.app.AppCompatActivity;
import androidx.preference.PreferenceManager;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;
import com.limelight.actions.StreamActionRegistry;
import com.limelight.menu.GameMenuEditor;
import com.limelight.menu.GameMenuLayout;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Before;
import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowDialog;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class KeyListSearchTest {
    private AppCompatActivity activity;
    private SharedPreferences prefs;

    @Before
    public void setUp() {
        activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme_MaterialYou);
        prefs = PreferenceManager.getDefaultSharedPreferences(activity);
        prefs.edit().clear().commit();
    }

    @Test
    public void specialKeysFilterInTheManager() {
        SpecialKeysManager.show(activity, null);
        ShadowLooper.idleMainLooper();
        AlertDialog manager = (AlertDialog) ShadowDialog.getLatestDialog();
        RecyclerView list = findList(manager.getWindow().getDecorView());
        assertEquals(BuiltInKeys.ALL.size(), list.getAdapter().getItemCount());

        search(manager).setText("unmatched-key-name");
        assertEquals(0, list.getAdapter().getItemCount());
        assertSame(manager, ShadowDialog.getLatestDialog());
        assertTrue(manager.isShowing());
    }

    @Test
    public void aFoundRowOfTheMenuEditorIsPinnedAndSaved() {
        GameMenuEditor.show(activity, prefs, () -> { });
        ShadowLooper.idleMainLooper();
        AlertDialog editor = (AlertDialog) ShadowDialog.getLatestDialog();
        RecyclerView list = findList(editor.findViewById(R.id.game_menu_editor_list));
        search(editor).setText(activity.getString(R.string.action_mouse_back));
        assertSame(editor, ShadowDialog.getLatestDialog());
        assertEquals(1, list.getAdapter().getItemCount());

        list.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 320, 240);
        list.getChildAt(0).performClick();
        editor.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();

        assertTrue(GameMenuLayout.getQuickItems(prefs).contains(StreamActionRegistry.ID_MOUSE_BACK));
    }

    @Test
    public void hidingAKeyKeepsItsRowInPlaceAndChangesPrefsOnlyOnSave() {
        SpecialKeysManager.show(activity, null);
        ShadowLooper.idleMainLooper();
        AlertDialog manager = (AlertDialog) ShadowDialog.getLatestDialog();
        RecyclerView list = findList(manager.getWindow().getDecorView());
        int initialCount = list.getAdapter().getItemCount();
        CustomKey first = SpecialKeys.visible(activity).get(0);
        layout(list);
        list.getChildAt(0).findViewById(R.id.custom_key_row_action).performClick();
        assertEquals(initialCount, list.getAdapter().getItemCount());
        assertEquals(first.id, SpecialKeys.visible(activity).get(0).id);
        layout(list);
        assertTrue(list.getChildAt(0).getAlpha() < 1f);

        manager.getButton(AlertDialog.BUTTON_NEUTRAL).performClick();
        layout(list);
        assertEquals(1f, list.getChildAt(0).getAlpha(), 0f);
        list.getChildAt(0).findViewById(R.id.custom_key_row_action).performClick();
        manager.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();

        assertEquals(first.id, SpecialKeys.hiddenBuiltIns(activity).get(0).id);
    }

    @Test
    public void discardOnlyPromptsAfterAChangeAndLeavesKeysIntact() {
        SpecialKeysManager.show(activity, null);
        ShadowLooper.idleMainLooper();
        AlertDialog clean = (AlertDialog) ShadowDialog.getLatestDialog();
        clean.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        assertSame(clean, ShadowDialog.getLatestDialog());

        SpecialKeysManager.show(activity, null);
        ShadowLooper.idleMainLooper();
        AlertDialog dirty = (AlertDialog) ShadowDialog.getLatestDialog();
        RecyclerView list = findList(dirty.getWindow().getDecorView());
        int savedCount = SpecialKeys.visible(activity).size();
        layout(list);
        list.getChildAt(0).findViewById(R.id.custom_key_row_action).performClick();
        dirty.getButton(AlertDialog.BUTTON_NEGATIVE).performClick();
        ShadowLooper.idleMainLooper();
        AlertDialog discard = (AlertDialog) ShadowDialog.getLatestDialog();
        assertTrue(discard != dirty && dirty.isShowing());
        discard.getButton(AlertDialog.BUTTON_POSITIVE).performClick();
        ShadowLooper.idleMainLooper();
        org.junit.Assert.assertFalse(dirty.isShowing());
        assertEquals(savedCount, SpecialKeys.visible(activity).size());
    }

    private static void layout(RecyclerView list) {
        ShadowLooper.idleMainLooper();
        list.measure(View.MeasureSpec.makeMeasureSpec(360, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(300, View.MeasureSpec.EXACTLY));
        list.layout(0, 0, 360, 300);
    }

    private EditText search(AlertDialog dialog) {
        ArrayList<View> buttons = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(buttons, activity.getString(R.string.find_search_row),
                View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, buttons.size());
        buttons.get(0).performClick();
        return dialog.findViewById(R.id.find_field_host).findViewWithTag("inline_search_field");
    }

    private static RecyclerView findList(View view) {
        if (view instanceof RecyclerView) {
            return (RecyclerView) view;
        }
        if (view instanceof ViewGroup) {
            ViewGroup parent = (ViewGroup) view;
            for (int i = 0; i < parent.getChildCount(); i++) {
                RecyclerView found = findList(parent.getChildAt(i));
                if (found != null) {
                    return found;
                }
            }
        }
        return null;
    }
}
