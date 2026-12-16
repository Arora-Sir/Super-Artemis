package com.limelight.session;

// NOTE: Starts a stream and starts it again when the PC accepts the connection but does not answer the RTSP handshake in time.
// NOTE: A PC that is short of CPU can spend most of a minute opening audio devices before it replies, longer than the 15 second wait in moonlight-common-c.
// NOTE: One instance belongs to one stream start.
public final class StartAttempts {
    // Four tries 2 seconds apart cover about 65 seconds of a stalled PC
    public static final int MAX_ATTEMPTS = 4;
    private static final long PAUSE_MS = 2000;
    // NOTE: The PC keeps an unanswered launch for 10 seconds and drops a newer one until then, so a try that failed fast still waits
    private static final long SPACING_MS = 11000;
    private static final long PAUSE_STEP_MS = 100;

    // NOTE: Must match the stage name in stageNames of moonlight-common-c Connection.c
    public static final String HANDSHAKE_STAGE = "RTSP handshake";

    // NOTE: Errno values reported by moonlight-common-c, and -1 for a connection the PC closed without a reply
    private static final int CLOSED_WITHOUT_REPLY = -1;
    private static final int CONNECTION_RESET = 104;
    private static final int TIMED_OUT = 110;
    private static final int CONNECTION_REFUSED = 111;

    public interface Start {
        // Asks the PC to launch or resume the app, false when that failed and was already reported
        boolean prepare();

        // Runs the native connection start, 0 on success
        int connect();

        // A new try needs a new session key, so a request left over from an earlier try cannot be answered as this one
        void renewKey();

        // Ends a stream that came up after the user had already left
        void stop();
    }

    private final long pauseMs;
    private final long spacingMs;
    private int attempt = 1;
    private boolean retryRequested;
    private volatile boolean cancelled;

    public StartAttempts() {
        this(PAUSE_MS, SPACING_MS);
    }

    StartAttempts(long pauseMs, long spacingMs) {
        this.pauseMs = pauseMs;
        this.spacingMs = spacingMs;
    }

    // How long to wait before the next try, given how long the failed one took
    long waitBeforeRetry(long attemptTookMs) {
        return Math.max(pauseMs, spacingMs - attemptTookMs);
    }

    public static boolean isHostNotAnswering(String stage, int errorCode) {
        if (!HANDSHAKE_STAGE.equals(stage)) {
            return false;
        }
        return errorCode == TIMED_OUT || errorCode == CONNECTION_REFUSED
                || errorCode == CONNECTION_RESET || errorCode == CLOSED_WITHOUT_REPLY;
    }

    // Called from the stage failure callback, true means another try follows and no error should be shown
    public synchronized boolean requestRetry(String stage, int errorCode) {
        if (cancelled || attempt >= MAX_ATTEMPTS || !isHostNotAnswering(stage, errorCode)) {
            return false;
        }
        retryRequested = true;
        return true;
    }

    public synchronized int attempt() {
        return attempt;
    }

    // The try to name on screen, which is the next one between a failure and its retry
    public synchronized int shownAttempt() {
        return retryRequested ? attempt + 1 : attempt;
    }

    public void cancel() {
        cancelled = true;
    }

    public boolean isCancelled() {
        return cancelled;
    }

    // Blocks until the stream is up, the tries are used up or the start is cancelled
    public void run(Start start) {
        while (!cancelled) {
            if (!start.prepare() || cancelled) {
                return;
            }
            // Timed from after the launch request, so the next request is at least the full spacing behind this one
            long startedNs = System.nanoTime();
            if (start.connect() == 0) {
                if (cancelled) {
                    start.stop();
                }
                return;
            }
            if (!beginRetry() || !pause(waitBeforeRetry((System.nanoTime() - startedNs) / 1_000_000))) {
                return;
            }
            start.renewKey();
        }
    }

    private synchronized boolean beginRetry() {
        if (!retryRequested || cancelled) {
            return false;
        }
        retryRequested = false;
        attempt++;
        return true;
    }

    // Waits in small steps so a cancel ends the wait quickly
    private boolean pause(long ms) {
        for (long waited = 0; waited < ms && !cancelled; waited += PAUSE_STEP_MS) {
            try {
                Thread.sleep(PAUSE_STEP_MS);
            }
            catch (InterruptedException e) {
                Thread.currentThread().interrupt();
                return false;
            }
        }
        return !cancelled;
    }
}
