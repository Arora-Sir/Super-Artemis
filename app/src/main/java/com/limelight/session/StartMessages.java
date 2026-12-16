package com.limelight.session;

import android.content.res.Resources;

import com.limelight.R;

// NOTE: The words shown while a stream start is tried again, and in the error box when the PC never answered
public final class StartMessages {
    private StartMessages() {
    }

    public static String retrying(Resources res, StartAttempts attempts) {
        return res.getString(R.string.conn_retrying, attempts.shownAttempt(), StartAttempts.MAX_ATTEMPTS);
    }

    // NOTE: Used only when the PC still answers on its streaming port, so the text blames the PC and not the network or a firewall
    public static String noAnswer(Resources res, StartAttempts attempts, String stage, int errorCode) {
        return res.getString(R.string.conn_error_no_answer, attempts.attempt())
                + "\n\n" + res.getString(R.string.conn_error_msg) + " " + stage + " (error " + errorCode + ")";
    }
}
