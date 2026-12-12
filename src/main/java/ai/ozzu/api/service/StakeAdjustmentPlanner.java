package ai.ozzu.api.service;

public final class StakeAdjustmentPlanner {
    private StakeAdjustmentPlanner() {}

    public static Adjustment plan(long netStake, int targetStake) {
        if (targetStake < 0 || netStake > 0) {
            throw new IllegalStateException("Invalid stake target or stake ledger balance");
        }
        long heldStake = Math.negateExact(netStake);
        long delta = Math.subtractExact((long) targetStake, heldStake);
        return new Adjustment(delta > 0, Math.toIntExact(Math.abs(delta)));
    }

    public record Adjustment(boolean debit, int amount) {}
}
