package com.limelight.menu;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNull;

import android.view.View;
import android.widget.TextView;

import androidx.appcompat.app.AppCompatActivity;
import androidx.recyclerview.widget.RecyclerView;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.util.Collections;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class SpecialKeyMenuTest {
    @Test
    public void wideQuickMenuKeepsSectionsInConfiguredOrder() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme_MaterialYou);
        GameMenuRenderer.WideSections menu = new GameMenuRenderer.WideSections(activity, entry -> { });
        menu.setEntries(java.util.Arrays.asList(MenuEntry.header("Session"),
                MenuEntry.specialKey("A", "Action", R.drawable.ic_sa_keyboard, () -> { }),
                MenuEntry.header("Menu")));
        android.widget.LinearLayout columns = (android.widget.LinearLayout) menu.getChildAt(0);
        menu.measure(View.MeasureSpec.makeMeasureSpec(760, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(240, View.MeasureSpec.AT_MOST));
        menu.layout(0, 0, 760, menu.getMeasuredHeight());

        assertEquals(2, columns.getChildCount());
        RecyclerView session = (RecyclerView) columns.getChildAt(0);
        RecyclerView actions = (RecyclerView) columns.getChildAt(1);
        assertEquals(2, session.getAdapter().getItemCount());
        assertEquals(1, actions.getAdapter().getItemCount());
        assertEquals(session.getTop(), actions.getTop());
        org.junit.Assert.assertTrue(actions.getLeft() >= session.getRight());
    }

    @Test
    public void aShortcutTileKeepsKeyBoundariesAndOffersItsFullName() {
        AppCompatActivity activity = Robolectric.buildActivity(AppCompatActivity.class).setup().get();
        activity.setTheme(R.style.AppTheme_MaterialYou);
        RecyclerView grid = GameMenuRenderer.create(activity, GameMenuLayout.STYLE_GRID, entry -> { });
        MenuEntry key = MenuEntry.specialKey("Ctrl+Alt+Shift+F1", "Switch Monitor",
                R.drawable.ic_sa_keyboard, () -> { });
        GameMenuRenderer.setEntries(grid, Collections.singletonList(key));
        grid.measure(View.MeasureSpec.makeMeasureSpec(320, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(260, View.MeasureSpec.EXACTLY));
        grid.layout(0, 0, 320, 260);

        View tile = grid.getChildAt(0);
        TextView label = tile.findViewById(R.id.game_menu_item_label);
        assertEquals("Ctrl+\u200bAlt+\u200bShift+\u200bF1\nSwitch Monitor", label.getText().toString());
        assertNull(label.getEllipsize());
        assertEquals(Integer.MAX_VALUE, label.getMaxLines());
        assertEquals("Ctrl+Alt+Shift+F1, Switch Monitor", tile.getTooltipText().toString());
    }
}
