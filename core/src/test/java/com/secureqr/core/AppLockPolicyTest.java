package com.secureqr.core;

import static org.junit.Assert.*;
import java.util.ArrayList;
import java.util.List;
import org.junit.Test;

public class AppLockPolicyTest {
    @Test public void defaultOffButEnabledColdLaunchIsLocked() {
        assertFalse(new AppLockPolicy(false, true).locked());
        assertTrue(new AppLockPolicy(true, true).locked());
        assertFalse(new AppLockPolicy(false, true).busy());
    }

    @Test public void currentForegroundAuthenticationUnlocksWithoutPersistingGrant() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long ticket = policy.begin(AppLockPolicy.Action.UNLOCK);
        List<Boolean> writes = new ArrayList<>();
        assertEquals(AppLockPolicy.Completion.APPLIED, policy.authenticated(ticket, true, value -> writes.add(value)));
        assertFalse(policy.locked());
        assertFalse(policy.busy());
        assertTrue(writes.isEmpty());
        assertTrue(new AppLockPolicy(policy.enabled(), true).locked());
    }

    @Test public void everyBackgroundRevokesGrantButKeepsActiveNativeRequest() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long first = policy.begin(AppLockPolicy.Action.UNLOCK);
        policy.authenticated(first, true, value -> true);
        policy.background();
        assertTrue(policy.locked());
        long next = policy.begin(AppLockPolicy.Action.UNLOCK);
        policy.background();
        assertTrue(policy.busy());
        assertEquals(next, policy.activeTicket());
        assertEquals(AppLockPolicy.Completion.APPLIED, policy.authenticated(next, true, value -> true));
        assertFalse(policy.locked());
    }

    @Test public void cancelNeverUnlocksAndManualRetryHasNewTicket() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long canceled = policy.begin(AppLockPolicy.Action.UNLOCK);
        assertTrue(policy.reject(canceled));
        assertTrue(policy.locked());
        assertFalse(policy.busy());
        long retry = policy.begin(AppLockPolicy.Action.UNLOCK);
        assertNotEquals(canceled, retry);
        assertEquals(AppLockPolicy.Completion.IGNORED, policy.authenticated(canceled, true, value -> true));
        assertTrue(policy.busy());
        assertTrue(policy.locked());
        assertEquals(AppLockPolicy.Completion.APPLIED, policy.authenticated(retry, true, value -> true));
        assertFalse(policy.locked());
    }

    @Test public void successfulNativeCallbackWhileBackgroundedNeverGrantsOrPersists() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long ticket = policy.begin(AppLockPolicy.Action.DISABLE);
        List<Boolean> writes = new ArrayList<>();
        policy.background();
        assertEquals(AppLockPolicy.Completion.BACKGROUND,
                policy.authenticated(ticket, false, value -> writes.add(value)));
        assertTrue(policy.enabled());
        assertTrue(policy.locked());
        assertFalse(policy.busy());
        assertTrue(writes.isEmpty());
    }

    @Test public void enablingRequiresAuthenticationThenSuccessfulPersistence() {
        AppLockPolicy policy = new AppLockPolicy(false, true);
        long canceled = policy.begin(AppLockPolicy.Action.ENABLE);
        assertFalse(policy.enabled());
        policy.reject(canceled);
        assertFalse(policy.enabled());
        List<Boolean> writes = new ArrayList<>();
        long accepted = policy.begin(AppLockPolicy.Action.ENABLE);
        assertEquals(AppLockPolicy.Completion.APPLIED,
                policy.authenticated(accepted, true, value -> { writes.add(value); return true; }));
        assertEquals(java.util.Collections.singletonList(true), writes);
        assertTrue(policy.enabled());
        assertFalse(policy.locked());
        policy.background();
        assertTrue(policy.locked());
    }

    @Test public void disablingRequiresItsOwnAuthenticationThenSuccessfulPersistence() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long unlock = policy.begin(AppLockPolicy.Action.UNLOCK);
        policy.authenticated(unlock, true, value -> true);
        long canceled = policy.begin(AppLockPolicy.Action.DISABLE);
        policy.reject(canceled);
        assertTrue(policy.enabled());
        List<Boolean> writes = new ArrayList<>();
        long accepted = policy.begin(AppLockPolicy.Action.DISABLE);
        assertEquals(AppLockPolicy.Completion.APPLIED,
                policy.authenticated(accepted, true, value -> { writes.add(value); return true; }));
        assertEquals(java.util.Collections.singletonList(false), writes);
        assertFalse(policy.enabled());
        policy.background();
        assertFalse(policy.locked());
    }

    @Test public void failedEnableWriteLocksWithoutPretendingPreferenceWasEnabled() {
        AppLockPolicy policy = new AppLockPolicy(false, true);
        long ticket = policy.begin(AppLockPolicy.Action.ENABLE);
        assertEquals(AppLockPolicy.Completion.STORAGE_FAILED, policy.authenticated(ticket, true, value -> false));
        assertFalse(policy.enabled());
        assertTrue(policy.locked());
        assertFalse(policy.storageHealthy());
        assertThrows(IllegalStateException.class, () -> policy.begin(AppLockPolicy.Action.ENABLE));
    }

    @Test public void failedDisableWriteKeepsEnabledAndLocksEvenAfterPriorUnlock() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long unlock = policy.begin(AppLockPolicy.Action.UNLOCK);
        policy.authenticated(unlock, true, value -> true);
        long disable = policy.begin(AppLockPolicy.Action.DISABLE);
        assertEquals(AppLockPolicy.Completion.STORAGE_FAILED,
                policy.authenticated(disable, true, value -> { throw new Exception("storage"); }));
        assertTrue(policy.enabled());
        assertTrue(policy.locked());
        assertFalse(policy.storageHealthy());
    }

    @Test public void corruptPreferenceStateAlwaysFailsClosed() {
        AppLockPolicy policy = new AppLockPolicy(false, false);
        assertTrue(policy.locked());
        assertFalse(policy.storageHealthy());
        assertThrows(IllegalStateException.class, () -> policy.begin(AppLockPolicy.Action.ENABLE));
    }

    @Test public void invalidatedAndRepeatedCallbacksCannotWriteSettings() {
        AppLockPolicy policy = new AppLockPolicy(true, true);
        long ticket = policy.begin(AppLockPolicy.Action.DISABLE);
        policy.invalidate();
        assertFalse(policy.reject(ticket));
        assertEquals(AppLockPolicy.Completion.IGNORED,
                policy.authenticated(ticket, true, value -> { fail("stale persistence"); return true; }));
        assertTrue(policy.enabled());
        assertTrue(policy.locked());
        long current = policy.begin(AppLockPolicy.Action.UNLOCK);
        policy.authenticated(current, true, value -> true);
        assertEquals(AppLockPolicy.Completion.IGNORED, policy.authenticated(current, true, value -> false));
        assertFalse(policy.locked());
    }

    @Test public void overlappingAndInapplicableRequestsAreRejected() {
        AppLockPolicy off = new AppLockPolicy(false, true);
        assertThrows(IllegalStateException.class, () -> off.begin(AppLockPolicy.Action.UNLOCK));
        assertThrows(IllegalStateException.class, () -> off.begin(AppLockPolicy.Action.DISABLE));
        long ticket = off.begin(AppLockPolicy.Action.ENABLE);
        assertThrows(IllegalStateException.class, () -> off.begin(AppLockPolicy.Action.ENABLE));
        assertEquals(ticket, off.activeTicket());
        AppLockPolicy on = new AppLockPolicy(true, true);
        assertThrows(IllegalStateException.class, () -> on.begin(AppLockPolicy.Action.ENABLE));
    }
}
