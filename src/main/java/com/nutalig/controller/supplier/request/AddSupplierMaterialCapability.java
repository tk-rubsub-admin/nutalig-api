package com.nutalig.controller.supplier.request;

import lombok.Data;

import java.util.List;

@Data
public class AddSupplierMaterialCapability {
    private String productFamilyCode;
    private String productSubtype1Code;
    private List<String> productMaterialCode;
}
