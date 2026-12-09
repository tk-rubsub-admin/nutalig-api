package com.nutalig.dto;

import lombok.Data;

@Data
public class AddressTransportDto {

    private String name;
    private String phone;
    private String address;
    private CoordinateDto coordinate;
}
