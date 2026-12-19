package kz.iitu.medicineplatform.knowledge;

import java.util.List;

public enum ReviewStatus {
    UNVERIFIED,
    PENDING,
    /**
     * Compiled from a cited source but not checked by a human expert. Such a claim
     * carries a source and a locator, and the interface must label it as not
     * expert-reviewed. It is deliberately distinct from {@link #VERIFIED}, which
     * requires a named reviewer and an entry in the review journal.
     */
    SOURCE_CITED,
    VERIFIED,
    REJECTED;

    /**
     * Statuses served by the public API, the unified search and the assistant.
     * A claim is publishable when its wording can be traced to a source, which
     * covers both expert-reviewed claims and source-cited ones.
     *
     * <p>Only {@code knowledge_claims} accepts {@link #SOURCE_CITED} at the database
     * level; the other tables that reuse this enum keep the original four statuses.
     */
    public static final List<ReviewStatus> PUBLISHABLE = List.of(VERIFIED, SOURCE_CITED);

    /** True when a claim with this status is shown to end users. */
    public boolean publishable() {
        return PUBLISHABLE.contains(this);
    }
}
