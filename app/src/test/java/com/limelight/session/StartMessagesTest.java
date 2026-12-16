package com.limelight.session;

import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import android.content.res.Resources;

import androidx.test.core.app.ApplicationProvider;

import com.limelight.shadows.ShadowMoonBridge;

import org.junit.Test;
import org.junit.runner.RunWith;
import org.robolectric.RobolectricTestRunner;
import org.robolectric.RuntimeEnvironment;
import org.robolectric.annotation.Config;

@RunWith(RobolectricTestRunner.class)
@Config(sdk = 33, shadows = {ShadowMoonBridge.class})
public class StartMessagesTest {
    // Every language offered in the picker, so a broken number placeholder fails here and not on a user's screen
    private static final String[] LANGUAGES = {"en", "cs", "de", "el", "es", "fr", "hu", "in", "it", "iw", "ja", "ko",
            "nb-rNO", "nl", "pt-rBR", "ro", "ru", "sv", "uk", "vi", "zh-rCN", "zh-rTW"};

    @Test
    public void theRetryTextAndTheErrorTextFormatInEveryLanguage() {
        for (String language : LANGUAGES) {
            RuntimeEnvironment.setQualifiers(language);
            Resources res = ApplicationProvider.getApplicationContext().getResources();
            StartAttempts attempts = new StartAttempts(0, 0);
            attempts.requestRetry(StartAttempts.HANDSHAKE_STAGE, 110);

            String retrying = StartMessages.retrying(res, attempts);
            String error = StartMessages.noAnswer(res, attempts, StartAttempts.HANDSHAKE_STAGE, 110);

            assertTrue(language, retrying.contains("2") && retrying.contains("4"));
            assertTrue(language, error.contains("RTSP handshake (error 110)"));
            assertFalse(language, error.contains("%"));
        }
    }
}
