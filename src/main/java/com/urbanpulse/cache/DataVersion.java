package com.urbanpulse.cache;

/**
 * A counter that goes up every time complaint data changes (after the commit).
 * Cached aggregates are stored under keys that include the version they were
 * computed at, so bumping it makes every older entry unreachable at once.
 *
 * Why not just delete the entries? A request that read the old rows just before a
 * change committed could store them again just after the delete; with versions it
 * stores them under the old version, which nobody reads any more.
 */
public interface DataVersion {

    /** The current version. May throw if the store (Redis) is down. */
    long current();

    /** Moves to a new version. May throw if the store (Redis) is down. */
    void bump();
}
