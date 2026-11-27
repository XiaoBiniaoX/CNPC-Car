package bin.cnpccar.api;

import java.util.Objects;

public final class VehicleResult {
    private final boolean success;
    private final String code;
    public VehicleResult(boolean success, String code) { this.success = success; this.code = code; }
    public boolean success() { return success; }
    public String code() { return code; }
    public static VehicleResult ok() { return new VehicleResult(true, "SUCCESS"); }
    public static VehicleResult fail(String code) { return new VehicleResult(false, code); }
    @Override public boolean equals(Object o) { if (this == o) return true; if (!(o instanceof VehicleResult)) return false; VehicleResult r = (VehicleResult)o; return success == r.success && Objects.equals(code, r.code); }
    @Override public int hashCode() { return Objects.hash(success, code); }
    @Override public String toString() { return "VehicleResult[success=" + success + ", code=" + code + "]"; }
}
