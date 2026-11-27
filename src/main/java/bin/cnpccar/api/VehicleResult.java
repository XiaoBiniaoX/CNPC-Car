package bin.cnpccar.api;

public record VehicleResult(boolean success, String code) {
    public static VehicleResult ok() { return new VehicleResult(true, "SUCCESS"); }
    public static VehicleResult fail(String code) { return new VehicleResult(false, code); }
}
