package com.limelight.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.app.AlertDialog;
import android.view.View;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;
import org.robolectric.shadows.ShadowLooper;

import java.util.ArrayList;
import java.util.List;

// NOTE: Every picker (mouse mode, gesture actions, hold time, app action step, profile copy) is built by ChoiceList.
// NOTE: This checks the rows, the check on the current choice, and that a pick closes the dialog before its action runs.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class ChoiceListTest {
    @Test
    public void rowsShowTheCurrentChoiceAndAPickClosesBeforeItsAction() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        List<String> picked = new ArrayList<>();
        boolean[] openWhenPicked = new boolean[1];
        ChoiceList choices = new ChoiceList(ThemedDialogs.builder(activity), R.drawable.ic_gm_mouse_mode, "Mouse mode", R.string.game_menu_cancel);
        choices.add(R.drawable.ic_sa_mouse, "First", false, () -> picked.add("first"));
        AlertDialog[] dialog = new AlertDialog[1];
        choices.add(R.drawable.ic_sa_mouse, "Second", true, () -> {
            openWhenPicked[0] = dialog[0].isShowing();
            picked.add("second");
        });
        dialog[0] = choices.show();
        ShadowLooper.idleMainLooper();

        assertEquals(2, choices.list().getChildCount());
        View first = choices.list().getChildAt(0);
        View second = choices.list().getChildAt(1);
        assertEquals("First", ((TextView) first.findViewById(R.id.sa_choice_label)).getText().toString());
        assertEquals(View.INVISIBLE, first.findViewById(R.id.sa_choice_check).getVisibility());
        assertEquals(View.VISIBLE, second.findViewById(R.id.sa_choice_check).getVisibility());

        assertFalse(first.isSelected());
        assertTrue(second.isSelected());
        android.graphics.drawable.RippleDrawable background =
                (android.graphics.drawable.RippleDrawable) second.getBackground();
        assertTrue(background.getNumberOfLayers() > 1);

        second.performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, picked.size());
        assertEquals("second", picked.get(0));
        assertFalse(openWhenPicked[0]);
        assertFalse(dialog[0].isShowing());
    }

    @Test
    public void settingsPickerCancelAppearsOnlyInTheFooterAndDoesNotSelect() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        List<String> selected = new ArrayList<>();
        ChoiceList choices = new ChoiceList(ThemedDialogs.builder(activity), 0, "Choices",
                R.string.game_menu_cancel).useFooterCancel().enableSearch();
        choices.add(0, "First", true, () -> selected.add("first"));
        AlertDialog dialog = choices.show();
        ShadowLooper.idleMainLooper();

        org.junit.Assert.assertNull(dialog.findViewById(R.id.dialog_return_action));
        android.widget.Button cancel = dialog.getButton(AlertDialog.BUTTON_NEGATIVE);
        assertEquals(activity.getString(R.string.game_menu_cancel), cancel.getText().toString());
        assertTrue(cancel.getMinHeight() >= Math.round(Dialogs.dp(activity, 48)));
        cancel.performClick();
        ShadowLooper.idleMainLooper();
        assertFalse(dialog.isShowing());
        assertTrue(selected.isEmpty());
    }

    @Test
    public void openingAListScrollsTheCurrentChoiceIntoView() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        ChoiceList choices = new ChoiceList(ThemedDialogs.builder(activity), 0, "Choices",
                R.string.game_menu_cancel);
        for (int i = 0; i < 30; i++) {
            choices.add(0, "Choice " + i, i == 24, () -> { });
        }
        choices.show();
        ScrollView scroll = (ScrollView) choices.list().getParent();
        scroll.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(220, View.MeasureSpec.EXACTLY));
        scroll.layout(0, 0, 320, 220);
        ShadowLooper.idleMainLooper();

        int top = choices.list().getChildAt(24).getTop() - scroll.getScrollY();
        assertTrue(top >= 0 && top < scroll.getHeight());
    }

    @Test
    public void searchStaysOutsideTheScrollAndFiltersExistingRows() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        ChoiceList choices = new ChoiceList(ThemedDialogs.builder(activity), 0, "Choices",
                R.string.game_menu_cancel).enableSearch();
        choices.add(0, "Open menu", false, () -> { });
        choices.add(0, "Send clipboard", true, () -> { });
        AlertDialog dialog = choices.show();
        ShadowLooper.idleMainLooper();

        ArrayList<View> buttons = new ArrayList<>();
        dialog.getWindow().getDecorView().findViewsWithText(buttons, activity.getString(R.string.find_search_row),
                View.FIND_VIEWS_WITH_TEXT | View.FIND_VIEWS_WITH_CONTENT_DESCRIPTION);
        assertEquals(1, buttons.size());
        assertEquals(2, choices.list().getChildCount());
        View header = dialog.findViewById(R.id.dialog_search_header);
        int width = View.MeasureSpec.makeMeasureSpec((int) Dialogs.dp(activity, 360), View.MeasureSpec.EXACTLY);
        int wrap = View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED);
        header.measure(width, wrap);
        int closedHeight = header.getMeasuredHeight();
        buttons.get(0).performClick();
        header.measure(width, wrap);
        assertEquals("inline search must share the title row", closedHeight, header.getMeasuredHeight());
        assertEquals(dialog, org.robolectric.shadows.ShadowDialog.getLatestDialog());

        android.widget.EditText field = dialog.findViewById(R.id.find_field_host)
                .findViewWithTag("inline_search_field");
        org.junit.Assert.assertNull(field.getCompoundDrawablesRelative()[0]);
        assertEquals(activity.getString(R.string.find_close), buttons.get(0).getContentDescription());
        assertTrue(field.hasFocus());
        field.setText("clip");
        assertEquals(View.GONE, choices.list().getChildAt(0).getVisibility());
        assertEquals(View.VISIBLE, choices.list().getChildAt(1).getVisibility());
        assertTrue(choices.list().getChildAt(1).isSelected());

        dialog.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_DOWN,
                android.view.KeyEvent.KEYCODE_BACK));
        dialog.dispatchKeyEvent(new android.view.KeyEvent(android.view.KeyEvent.ACTION_UP,
                android.view.KeyEvent.KEYCODE_BACK));
        assertTrue(dialog.isShowing());
        assertEquals(View.VISIBLE, choices.list().getChildAt(0).getVisibility());
    }

    // NOTE: A chip grid holds short choices in one wrapping block. The chosen chip is selected, and a tap closes the dialog before its action runs.
    @Test
    public void chipsShareOneGridAndAPickClosesBeforeItsAction() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme);
        List<String> picked = new ArrayList<>();
        ChoiceList choices = new ChoiceList(ThemedDialogs.builder(activity), R.drawable.ic_sa_videocam, "Video resolution", R.string.game_menu_cancel);
        List<ChoiceList.Chip> chips = new ArrayList<>();
        chips.add(new ChoiceList.Chip("720p", "1280 x 720", false, () -> picked.add("720")));
        chips.add(new ChoiceList.Chip("1080p", "1920 x 1080", true, () -> picked.add("1080")));
        chips.add(new ChoiceList.Chip("4K", "3840 x 2160", false, () -> picked.add("4k")));
        choices.addChips(chips);
        AlertDialog dialog = choices.show();
        ShadowLooper.idleMainLooper();

        // One child holds every chip, instead of one tall row each
        assertEquals(1, choices.list().getChildCount());
        LinearLayout grid = (LinearLayout) choices.list().getChildAt(0);
        // Three choices fit one line of three equal cells
        assertEquals(1, grid.getChildCount());
        LinearLayout line = (LinearLayout) grid.getChildAt(0);
        assertEquals(3, line.getChildCount());
        assertFalse(line.getChildAt(0).isSelected());
        org.junit.Assert.assertTrue(line.getChildAt(1).isSelected());
        assertEquals("1080p, 1920 x 1080", line.getChildAt(1).getContentDescription().toString());

        line.getChildAt(2).performClick();
        ShadowLooper.idleMainLooper();
        assertEquals(1, picked.size());
        assertEquals("4k", picked.get(0));
        assertFalse(dialog.isShowing());
    }

    // NOTE: The columns divide the choices evenly, so the last line is never a single cell on its own (six choices are 3 by 2, eight are 4 by 2).
    @Test
    public void chipColumnsFillEveryLine() {
        assertEquals(1, ChoiceList.chipColumns(1));
        assertEquals(3, ChoiceList.chipColumns(3));
        assertEquals(4, ChoiceList.chipColumns(4));
        assertEquals(3, ChoiceList.chipColumns(6));
        assertEquals(4, ChoiceList.chipColumns(8));
        assertEquals(3, ChoiceList.chipColumns(9));
        // Five do not divide, so the last line has two cells and the empty cells keep the widths equal
        assertEquals(3, ChoiceList.chipColumns(5));
    }
}
