package com.limelight.ui;

import static org.junit.Assert.assertTrue;

import androidx.appcompat.app.AppCompatActivity;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.Robolectric;
import org.robolectric.android.controller.ActivityController;
import org.robolectric.annotation.Config;
import org.robolectric.RobolectricTestRunner;

// Both dialog kinds (framework and androidx) open in standard and AMOLED Material. A theme attribute that cannot be resolved crashes here,
// which is how the backup dialog once crashed on the tablet.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class StyleDialogsTest {
    private static AppCompatActivity activity(boolean amoled) {
        ActivityController<AppCompatActivity> controller = Robolectric.buildActivity(AppCompatActivity.class);
        AppCompatActivity activity = controller.get();
        activity.setTheme(R.style.AppTheme_MaterialYou);
        if (amoled) {
            activity.getTheme().applyStyle(R.style.ThemeOverlay_SuperArtemis_Amoled, true);
        }
        return controller.setup().get();
    }

    private static void showBoth(AppCompatActivity activity) {
        android.app.AlertDialog framework = new android.app.AlertDialog.Builder(activity)
                .setTitle("Title").setMessage("Message").setPositiveButton("OK", null).show();
        assertTrue(framework.isShowing());
        framework.dismiss();
        androidx.appcompat.app.AlertDialog androidx = new androidx.appcompat.app.AlertDialog.Builder(activity)
                .setTitle("Title").setMessage("Message").setPositiveButton("OK", null).setNeutralButton("Share", null).show();
        assertTrue(androidx.isShowing());
        androidx.dismiss();
    }

    @Test
    public void quitDialogUsesMaterialAndCancelNeverConfirms() {
        AppCompatActivity activity = activity(false);
        java.util.concurrent.atomic.AtomicInteger canceled = new java.util.concurrent.atomic.AtomicInteger();
        Runnable confirm = () -> org.junit.Assert.fail("Cancel must not quit the host session");
        com.limelight.utils.UiHelper.displayQuitConfirmationDialog(activity, confirm, canceled::incrementAndGet);
        android.app.AlertDialog prompt = org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog();
        android.util.TypedValue color = new android.util.TypedValue();
        assertTrue(prompt.getContext().getTheme().resolveAttribute(R.attr.saSurfaceContainerHigh, color, true));
        org.junit.Assert.assertEquals(activity.getString(R.string.cancel),
                prompt.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).getText().toString());
        prompt.getButton(android.app.AlertDialog.BUTTON_NEGATIVE).performClick();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        org.junit.Assert.assertEquals(1, canceled.get());
        org.junit.Assert.assertFalse(prompt.isShowing());

        com.limelight.utils.UiHelper.displayQuitConfirmationDialog(activity, confirm, canceled::incrementAndGet);
        org.robolectric.shadows.ShadowAlertDialog.getLatestAlertDialog().cancel();
        org.robolectric.shadows.ShadowLooper.idleMainLooper();
        org.junit.Assert.assertEquals(2, canceled.get());
    }

    @Test
    public void standardMaterialDialogsOpen() {
        showBoth(activity(false));
    }

    @Test
    public void amoledMaterialDialogsOpen() {
        showBoth(activity(true));
    }
}
