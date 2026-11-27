package com.nutalig.entity;

import com.nutalig.constant.ComponentDictionaryStatus;
import jakarta.persistence.*;
import lombok.Getter;
import lombok.Setter;

import java.time.ZonedDateTime;

@Getter
@Setter
@Entity
@Table(name = "component_dictionary")
public class ComponentDictionaryEntity {
    @Id
    @GeneratedValue(strategy = GenerationType.IDENTITY)
    private Long id;

    @Column(name = "component_code", unique = true, length = 100)
    private String componentCode;

    @Column(name = "name_th", nullable = false, length = 255)
    private String nameTh;

    @Column(name = "name_en", length = 255)
    private String nameEn;

    @Column(name = "name_zh", length = 255)
    private String nameZh;

    @Enumerated(EnumType.STRING)
    @Column(name = "status", nullable = false, length = 20)
    private ComponentDictionaryStatus status = ComponentDictionaryStatus.ACTIVE;

    @Column(name = "remark", length = 1000)
    private String remark;

    @Column(name = "created_by", length = 100)
    private String createdBy;

    @Column(name = "updated_by", length = 100)
    private String updatedBy;

    @Column(name = "created_date")
    private ZonedDateTime createdDate;

    @Column(name = "updated_date")
    private ZonedDateTime updatedDate;
}
