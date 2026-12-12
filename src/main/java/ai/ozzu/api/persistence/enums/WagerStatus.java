package ai.ozzu.api.persistence.enums;

public enum WagerStatus {
    CREATED,
    PLACED,
    /** Retained only so historical audit records can still be deserialized. */
    @Deprecated
    LOCKED,
    SETTLED,
    CANCELED;

    public static boolean canTransition(WagerStatus oldStatus, WagerStatus newStatus) {
        if (oldStatus == null || newStatus == null || newStatus == LOCKED) {
            return false;
        }
        if (oldStatus == newStatus) {
            return true;
        }
        return switch (oldStatus) {
            case CREATED -> newStatus == PLACED || newStatus == CANCELED;
            case PLACED -> newStatus == CREATED || newStatus == SETTLED || newStatus == CANCELED;
            case LOCKED -> false; // Normalize legacy operational rows in the SQL migration.
            case SETTLED, CANCELED -> false;
        };
    }
}
