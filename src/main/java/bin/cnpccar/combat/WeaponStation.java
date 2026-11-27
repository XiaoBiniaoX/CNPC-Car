package bin.cnpccar.combat;
import java.util.UUID;
/** Server-only station runtime; all native weapon ownership remains in the adapter. */
public final class WeaponStation {
    public UUID operator,target;
    public long nextFire,nextSearch,generation,request;
    public boolean pending;
    public String status="IDLE";
}
