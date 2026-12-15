package com.nutalig.dto;

import com.nutalig.constant.TransportVehicleType;
import com.nutalig.constant.TransportProvider;
import lombok.Data;

@Data
public class VehicleDto {

    private TransportProvider provider;
    private String mappingId;
    private String name;
    private TransportVehicleType normalizedType;
    private UnitValueDto length;
    private UnitValueDto height;
    private UnitValueDto width;
    private UnitValueDto load;

}
