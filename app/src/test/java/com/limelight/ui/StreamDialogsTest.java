package com.limelight.ui;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertNotEquals;
import static org.junit.Assert.assertSame;
import static org.junit.Assert.assertTrue;

import android.content.Context;
import android.content.res.Configuration;
import android.view.View;
import android.view.ViewGroup;
import android.widget.ImageButton;
import android.util.TypedValue;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.R;
import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.annotation.Config;

import java.io.File;
import java.nio.charset.StandardCharsets;
import java.nio.file.Files;
import java.util.ArrayList;
import java.util.List;
import java.util.concurrent.atomic.AtomicInteger;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

// NOTE: Dialogs over the stream must carry the app style, and a plain AlertDialog.Builder on the activity silently drops it.
// NOTE: This test reads the sources of the stream screens and the shared dialog helpers and fails on any dialog built without the themed context.
@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class StreamDialogsTest {
    private static final String[] SOURCES = {
            "Game.java", "GameMenu.java", "utils/Dialog.java", "utils/SpinnerDialog.java"};
    // A builder or progress dialog whose context argument is anything other than a themed context
    private static final Pattern RAW_DIALOG = Pattern.compile("new (?:android\\.app\\.)?(AlertDialog\\.Builder|ProgressDialog)\\(([^)]*)\\)");

    private static File source(String path) {
        // Gradle runs unit tests from the module folder, an IDE may run them from the project root
        File module = new File("src/main/java/com/limelight/" + path);
        return module.exists() ? module : new File("app/src/main/java/com/limelight/" + path);
    }

    @Test
    public void streamDialogsUseTheThemedContext() throws Exception {
        List<String> problems = new ArrayList<>();
        for (String path : SOURCES) {
            File file = source(path);
            assertTrue("Missing source " + file.getAbsolutePath(), file.exists());
            String code = new String(Files.readAllBytes(file.toPath()), StandardCharsets.UTF_8);
            Matcher matcher = RAW_DIALOG.matcher(code);
            while (matcher.find()) {
                String argument = matcher.group(2);
                if (!argument.contains("themedContext") && !argument.contains("ThemedDialogs")) {
                    problems.add(path + ": " + matcher.group());
                }
            }
        }
        assertTrue("Dialogs without the app style: " + problems, problems.isEmpty());
    }

    @Test
    public void themedContextResolvesTheColorRoles() {
        Context context = ThemedDialogs.context(ApplicationProvider.getApplicationContext());
        TypedValue value = new TypedValue();
        assertTrue(context.getTheme().resolveAttribute(R.attr.saPrimary, value, true));
        assertNotEquals(0, Dialogs.color(context, R.attr.saPrimary));
    }

    @Test
    public void advancedMenuHasInlineBackOnCompactPhone() {
        verifyNestedHeader(320, 1.5f, true);
    }

    @Test
    public void advancedMenuHasInlineBackOnTablet() {
        verifyNestedHeader(600, 1f, false);
    }

    private static void verifyNestedHeader(int widthDp, float fontScale, boolean compact) {
        Context base = ApplicationProvider.getApplicationContext();
        Configuration configuration = new Configuration(base.getResources().getConfiguration());
        configuration.screenWidthDp = widthDp;
        configuration.fontScale = fontScale;
        Context context = ThemedDialogs.context(base.createConfigurationContext(configuration));
        AtomicInteger parentOpens = new AtomicInteger();
        InlineSearch header = new InlineSearch(context, false, () -> { }).compactHeader(
                R.drawable.ic_gm_customize_menu, "Advanced Menu", R.string.game_menu_return_to_stream,
                R.string.game_menu_back_to_quick_menu, parentOpens::incrementAndGet);

        View returnAction = header.findViewById(R.id.dialog_return_action);
        ViewGroup row = (ViewGroup) returnAction.getParent();
        View back = row.getChildAt(0);
        assertSame(row, header.getChildAt(0));
        assertEquals(2, header.getChildCount());
        assertTrue(back instanceof ImageButton);
        assertEquals(context.getText(R.string.game_menu_back_to_quick_menu), back.getContentDescription());
        assertEquals(compact, returnAction instanceof ImageButton);

        int width = Math.round(Dialogs.dp(context, widthDp));
        header.measure(View.MeasureSpec.makeMeasureSpec(width, View.MeasureSpec.EXACTLY),
                View.MeasureSpec.makeMeasureSpec(0, View.MeasureSpec.UNSPECIFIED));
        header.layout(0, 0, width, header.getMeasuredHeight());
        assertEquals(Math.round(Dialogs.dp(context, 48)), back.getWidth());
        assertEquals(Math.round(Dialogs.dp(context, 48)), back.getHeight());
        assertTrue(row.getChildAt(1).getWidth() > 0);
        assertTrue(returnAction.getRight() <= row.getWidth());

        back.performClick();
        assertEquals(1, parentOpens.get());
    }
}
