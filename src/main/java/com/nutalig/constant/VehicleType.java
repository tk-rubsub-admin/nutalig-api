package com.nutalig.constant;

import java.util.EnumSet;
import java.util.Set;

public enum VehicleType {
    MOTORCYCLE(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    CAR(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    PICKUP_TRUCK(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    VAN(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    FOUR_WHEEL_TRUCK(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    SIX_WHEEL_TRUCK(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE),
    TEN_WHEEL_TRUCK(TransportProvider.LALAMOVE, TransportProvider.DELIVEREE);

    private final Set<TransportProvider> providers;

    VehicleType(TransportProvider... providers) {
        this.providers = EnumSet.of(providers[0], providers);
    }

    public boolean supports(TransportProvider provider) {
        return provider != null && providers.contains(provider);
    }

    public Set<TransportProvider> getProviders() {
        return Set.copyOf(providers);
    }
}
