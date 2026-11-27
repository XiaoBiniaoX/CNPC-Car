package bin.cnpccar.adapter.superb;

import java.util.*;

/** Native transform routing and fair physical-mechanism leases, without optional classes. */
public final class SuperbAim {
    private static final class Lease {
        String owner;
        final List<String> order = new ArrayList<>();
        long tick = Long.MIN_VALUE, until;
        boolean finished;
    }
    private final Map<Integer, Lease> leases = new HashMap<>();
    public String select(int controller, List<String> candidates, Set<String> pending, long now) {
        Lease lease = leases.computeIfAbsent(controller, ignored -> new Lease());
        if (lease.tick == now) return lease.owner; // Never switch mechanisms halfway through a server tick.
        lease.tick = now;
        if (lease.owner != null && candidates.contains(lease.owner) && (pending.contains(lease.owner) || !lease.finished && now < lease.until)) return lease.owner;
        for (String candidate : candidates) if (!lease.order.contains(candidate)) lease.order.add(candidate);
        int previous = lease.owner == null ? -1 : lease.order.indexOf(lease.owner);
        lease.owner = null;
        for (int step = 1; step <= lease.order.size(); step++) {
            String next = lease.order.get((previous + step) % lease.order.size());
            if (candidates.contains(next)) { lease.owner = next; break; }
        }
        lease.until = now + 20; lease.finished = false;
        return lease.owner;
    }
    public boolean owns(int controller, String station) {
        Lease lease = leases.get(controller);
        return lease != null && station.equals(lease.owner);
    }
    public String owner(int controller) {
        Lease lease = leases.get(controller); return lease == null ? null : lease.owner;
    }
    public void finish(String station) {
        for (Lease lease : leases.values()) if (station.equals(lease.owner)) lease.finished = true;
    }
    public static int controller(String transform) {
        return switch (transform) {
            case "Turret", "Barrel" -> 1;
            case "WeaponStation", "WeaponStationBarrel" -> 2;
            case "Passenger" -> -1; // Per-weapon passenger aim, never the operator's unrelated turret seat.
            default -> 0; // Unknown/addon transforms retain the existing controller-seat fallback.
        };
    }
}
