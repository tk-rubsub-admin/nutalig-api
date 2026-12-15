package com.nutalig.controller.auth.request;

import com.nutalig.constant.AppSessionDeviceType;
import jakarta.validation.constraints.NotBlank;
import jakarta.validation.constraints.NotNull;
import lombok.Data;

@Data
public class TemporaryLoginRequest {
    @NotBlank private String username;
    @NotBlank private String password;
    @NotNull private AppSessionDeviceType deviceType;
}
