package bin.cnpccar.combat;

import java.util.UUID;

/** Server-only station runtime; not persisted. Native station mapping lives in the Adapter. */
public final class WeaponStation {
    public UUID operator;
    public UUID target;
    public long nextFire, nextSearch, generation, request;
    public boolean pending;
    public String status = "IDLE";
}
