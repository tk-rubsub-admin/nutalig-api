package com.nutalig.dto;

import com.nutalig.constant.ComponentDictionaryStatus;
import lombok.Data;

import java.time.ZonedDateTime;

@Data
public class ComponentDictionaryDto {
    private Long id;
    private String componentCode;
    private String nameTh;
    private String nameEn;
    private String nameZh;
    private ComponentDictionaryStatus status;
    private String remark;
    private String createdBy;
    private String updatedBy;
    private ZonedDateTime createdDate;
    private ZonedDateTime updatedDate;
}
