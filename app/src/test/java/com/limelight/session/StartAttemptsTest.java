package com.limelight.session;

import static org.junit.Assert.assertEquals;
import static org.junit.Assert.assertFalse;
import static org.junit.Assert.assertTrue;

import org.junit.Test;

public class StartAttemptsTest {
    private static final String HANDSHAKE = StartAttempts.HANDSHAKE_STAGE;

    // Plays the native start: each call fails with the next error, and the app asks for a retry the way Game.stageFailed does
    private static class FakeStart implements StartAttempts.Start {
        final StartAttempts attempts;
        final int[] results;
        int prepares;
        int connects;
        int keys;
        int stops;
        boolean prepareFails;
        boolean cancelDuringConnect;

        FakeStart(StartAttempts attempts, int... results) {
            this.attempts = attempts;
            this.results = results;
        }

        @Override
        public boolean prepare() {
            prepares++;
            return !prepareFails;
        }

        @Override
        public int connect() {
            int result = results[Math.min(connects, results.length - 1)];
            connects++;
            if (result != 0) {
                attempts.requestRetry(HANDSHAKE, result);
            }
            if (cancelDuringConnect) {
                attempts.cancel();
            }
            return result;
        }

        @Override
        public void renewKey() {
            keys++;
        }

        @Override
        public void stop() {
            stops++;
        }
    }

    @Test
    public void onlyAPcThatDidNotAnswerIsTriedAgain() {
        assertTrue(StartAttempts.isHostNotAnswering(HANDSHAKE, 110));
        assertTrue(StartAttempts.isHostNotAnswering(HANDSHAKE, -1));
        assertTrue(StartAttempts.isHostNotAnswering(HANDSHAKE, 104));
        assertTrue(StartAttempts.isHostNotAnswering(HANDSHAKE, 111));

        assertFalse(StartAttempts.isHostNotAnswering(HANDSHAKE, 403));
        assertFalse(StartAttempts.isHostNotAnswering(HANDSHAKE, 400));
        assertFalse(StartAttempts.isHostNotAnswering(HANDSHAKE, 101));
        assertFalse(StartAttempts.isHostNotAnswering("video stream establishment", 110));
        assertFalse(StartAttempts.isHostNotAnswering("Desktop", -1));
    }

    @Test
    public void aStalledPcGetsFourTriesEachWithAFreshKey() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 110);

        attempts.run(start);

        assertEquals(StartAttempts.MAX_ATTEMPTS, start.connects);
        assertEquals(StartAttempts.MAX_ATTEMPTS, start.prepares);
        assertEquals(StartAttempts.MAX_ATTEMPTS - 1, start.keys);
        // The last failure asks for no retry, so its error reaches the user
        assertFalse(attempts.requestRetry(HANDSHAKE, 110));
    }

    @Test
    public void theStreamStartsOnTheTryThatIsAnswered() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 110, -1, 0);

        attempts.run(start);

        assertEquals(3, start.connects);
        assertEquals(2, start.keys);
        assertEquals(0, start.stops);
    }

    @Test
    public void aRefusalFromThePcIsNotRepeated() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 403);

        attempts.run(start);

        assertEquals(1, start.connects);
    }

    @Test
    public void leavingDuringATryStartsNoOtherTry() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 110);
        start.cancelDuringConnect = true;

        attempts.run(start);

        assertEquals(1, start.connects);
        assertEquals(0, start.keys);
    }

    @Test
    public void aStreamThatCameUpAfterLeavingIsStopped() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 0);
        start.cancelDuringConnect = true;

        attempts.run(start);

        assertEquals(1, start.stops);
    }

    @Test
    public void nothingConnectsWhenTheAppCouldNotBeLaunched() {
        StartAttempts attempts = new StartAttempts(0, 0);
        FakeStart start = new FakeStart(attempts, 0);
        start.prepareFails = true;

        attempts.run(start);

        assertEquals(0, start.connects);
    }

    @Test
    public void aTryThatFailedFastStillWaitsForThePcToDropTheOldLaunch() {
        StartAttempts attempts = new StartAttempts();

        assertEquals(10800, attempts.waitBeforeRetry(200));
        // A try that already took 15 seconds only takes the short pause
        assertEquals(2000, attempts.waitBeforeRetry(15000));
    }

    @Test
    public void theScreenNamesTheTryThatIsComing() {
        StartAttempts attempts = new StartAttempts(0, 0);
        assertEquals(1, attempts.shownAttempt());

        attempts.requestRetry(HANDSHAKE, 110);

        assertEquals(1, attempts.attempt());
        assertEquals(2, attempts.shownAttempt());
    }
}
