package com.footyplanner.catalog.domain;

public record BoundingBox(double minLat, double minLng, double maxLat, double maxLng) {

    public BoundingBox {
        if (!Double.isFinite(minLat)
                || !Double.isFinite(maxLat)
                || minLat < -90.0
                || maxLat > 90.0
                || minLat > maxLat) {
            throw new IllegalArgumentException("Invalid latitude bounds: [" + minLat + ", " + maxLat + "]");
        }
        if (!Double.isFinite(minLng)
                || !Double.isFinite(maxLng)
                || minLng < -180.0
                || maxLng > 180.0
                || minLng > maxLng) {
            throw new IllegalArgumentException("Invalid longitude bounds: [" + minLng + ", " + maxLng + "]");
        }
    }
}
