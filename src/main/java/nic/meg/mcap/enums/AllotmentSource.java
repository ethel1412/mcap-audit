package nic.meg.mcap.enums;

/**
 * Tracks how a seat_allotment row came to exist:
 *  - SYSTEM: produced by the automated Gale-Shapley allotment engine.
 *  - MANUAL: created directly by an institute user via the manual allotment
 *            feature (for REGULAR applicants who were never matched by the
 *            system in any round/phase). See SeatAllotment.allottedByUserId
 *            for who did it.
 */
public enum AllotmentSource {
    SYSTEM,
    MANUAL
}