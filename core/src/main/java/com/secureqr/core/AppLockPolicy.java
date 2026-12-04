package com.secureqr.core;

/** Main-thread state policy. Grants are transient and are never part of persistence. */
public final class AppLockPolicy {
    public enum Action { UNLOCK, ENABLE, DISABLE }
    public enum Completion { APPLIED, IGNORED, BACKGROUND, STORAGE_FAILED }

    @FunctionalInterface
    public interface Persistence {
        boolean commit(boolean enabled) throws Exception;
    }

    private boolean enabled;
    private boolean storageHealthy;
    private boolean granted;
    private long generation;
    private long ticket;
    private Action action;

    public AppLockPolicy(boolean enabled, boolean storageHealthy) {
        this.enabled = enabled;
        this.storageHealthy = storageHealthy;
    }

    public boolean enabled() { return enabled; }
    public boolean locked() { return !storageHealthy || (enabled && !granted); }
    public boolean busy() { return action != null; }
    public boolean storageHealthy() { return storageHealthy; }
    public long activeTicket() { return busy() ? ticket : 0L; }

    public long begin(Action requested) {
        if (!storageHealthy || busy() || requested == null
                || (requested == Action.ENABLE && enabled)
                || (requested != Action.ENABLE && !enabled)) {
            throw new IllegalStateException("App lock request is unavailable");
        }
        action = requested;
        ticket = ++generation;
        return ticket;
    }

    /** Backgrounding revokes the grant, not an ongoing native credential activity. */
    public void background() { granted = false; }

    public boolean reject(long current) {
        if (!busy() || current != ticket) return false;
        action = null;
        return true;
    }

    /** Only a successful current native callback may call this method. */
    public Completion authenticated(long current, boolean foreground, Persistence persistence) {
        if (!busy() || current != ticket) return Completion.IGNORED;
        Action completed = action;
        action = null;
        if (!foreground) {
            granted = false;
            return Completion.BACKGROUND;
        }
        if (completed != Action.UNLOCK) {
            boolean updated = completed == Action.ENABLE;
            try {
                if (!persistence.commit(updated)) {
                    storageFailed();
                    return Completion.STORAGE_FAILED;
                }
            } catch (Exception failure) {
                storageFailed();
                return Completion.STORAGE_FAILED;
            }
            enabled = updated;
        }
        granted = enabled;
        return Completion.APPLIED;
    }

    public void storageFailed() {
        storageHealthy = false;
        invalidate();
    }

    /** Releasing the controller invalidates all previously issued callback tickets. */
    public void invalidate() {
        generation++;
        action = null;
        granted = false;
    }
}
