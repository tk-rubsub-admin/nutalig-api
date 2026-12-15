package com.nutalig.constant;

import org.apache.commons.lang3.StringUtils;

import java.util.Locale;

public enum TransportVehicleType {
    MOTORCYCLE,
    SEDAN,
    PICKUP,
    VAN,
    SUV,

    TRUCK,
    MINI_TRUCK;


    /**
     * Normalizes provider-specific vehicle ids/names without replacing the
     * original provider mapping stored in VehicleDto.mappingId.
     */
    public static TransportVehicleType from(TransportProvider provider, String value) {

        if (StringUtils.isBlank(value)) return null;
        value = value.toUpperCase(Locale.ROOT);

        if (TransportProvider.LALAMOVE.equals(provider)) {
            if (value.contains("MOTORCYCLE") || value.contains("MOTORBIKE")) return MOTORCYCLE;
            if (value.contains("PICK_UP") || value.contains("PICKUP")) return PICKUP;
            if (value.contains("BOX_TRUCK_JUMBO")) return MINI_TRUCK;
            if (value.contains("TRUCK") || value.contains("BOX_TRUCK")) return TRUCK;
            if (value.contains("VAN") || value.contains("MPV") || value.contains("MINIVAN")) return VAN;
            if (value.contains("CAR") || value.contains("SEDAN")) return SEDAN;
            if (value.contains("SUV")) return SUV;
        }

        if (TransportProvider.DELIVEREE.equals(provider)) {
            if (value.contains("MOTOR") || value.contains("BIKE") || value.contains("MOTO")) return MOTORCYCLE;
            if (value.contains("PICKUP") || value.contains("PICK UP") || value.contains("PICK-UP")) return PICKUP;
            if (value.contains("SUV") || value.contains("MPV")) return SUV;
            if (value.contains("SEDAN") || value.contains("CAR")) return SEDAN;
            if (value.contains("VAN") || value.contains("MINIVAN")) return VAN;
            if (value.contains("TRUCK") || value.contains("BOX") || value.contains("LORRY")) return TRUCK;
        }

        return null;
    }
}
