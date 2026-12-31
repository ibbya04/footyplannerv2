package com.footyplanner.catalog.domain;

public record RadiusFilter(double lat, double lng, double radiusKm) {

    public static final double MAX_RADIUS_KM = 500.0;

    public RadiusFilter {
        if (!Double.isFinite(lat) || lat < -90.0 || lat > 90.0) {
            throw new IllegalArgumentException("lat must be between -90 and 90");
        }
        if (!Double.isFinite(lng) || lng < -180.0 || lng > 180.0) {
            throw new IllegalArgumentException("lng must be between -180 and 180");
        }
        if (!Double.isFinite(radiusKm) || radiusKm <= 0.0 || radiusKm > MAX_RADIUS_KM) {
            throw new IllegalArgumentException("radiusKm must be > 0 and <= " + MAX_RADIUS_KM);
        }
    }

    public double radiusMeters() {
        return radiusKm * 1000.0;
    }
}
