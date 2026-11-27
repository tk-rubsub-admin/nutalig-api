package com.nutalig.service;

import com.nutalig.constant.ComponentDictionaryStatus;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.Pageable;
import com.nutalig.controller.response.Pagination;
import com.nutalig.dto.ComponentDictionaryDto;
import com.nutalig.entity.ComponentDictionaryEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.ComponentDictionaryRepository;
import lombok.RequiredArgsConstructor;
import org.apache.commons.lang3.StringUtils;
import org.springframework.data.domain.Page;
import org.springframework.data.jpa.domain.Specification;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;
import java.util.Locale;

@Service
@RequiredArgsConstructor
public class ComponentDictionaryService {
    private final ComponentDictionaryRepository repository;

    @Transactional(readOnly = true)
    public Pageable<ComponentDictionaryDto> search(
            String keyword,
            String componentCode,
            String nameTh,
            String nameEn,
            String nameZh,
            ComponentDictionaryStatus status,
            PageableRequest request) {
        Specification<ComponentDictionaryEntity> specification = Specification.where(null);
        specification = specification.and(contains("componentCode", componentCode));
        specification = specification.and(contains("nameTh", nameTh));
        specification = specification.and(contains("nameEn", nameEn));
        specification = specification.and(contains("nameZh", nameZh));
        if (StringUtils.isNotBlank(keyword)) {
            String value = "%" + keyword.trim().toLowerCase(Locale.ROOT) + "%";
            specification = specification.and((root, query, cb) -> cb.or(
                    cb.like(cb.lower(root.get("componentCode")), value),
                    cb.like(cb.lower(root.get("nameTh")), value),
                    cb.like(cb.lower(root.get("nameEn")), value),
                    cb.like(cb.lower(root.get("nameZh")), value)));
        }
        if (status != null) {
            specification = specification.and((root, query, cb) -> cb.equal(root.get("status"), status));
        }

        org.springframework.data.domain.Pageable pageable = request.build();
        Page<ComponentDictionaryDto> page = repository.findAll(specification, pageable).map(this::toDto);
        Pageable<ComponentDictionaryDto> result = new Pageable<>();
        result.setRecords(page.getContent());
        result.setPagination(Pagination.build(page));
        return result;
    }

    @Transactional(readOnly = true)
    public ComponentDictionaryDto get(Long id) throws DataNotFoundException {
        return repository.findById(id).map(this::toDto)
                .orElseThrow(() -> new DataNotFoundException("Component dictionary " + id + " not found."));
    }

    @Transactional(readOnly = true)
    public ComponentDictionaryDto getByCode(String code) throws DataNotFoundException {
        return repository.findByComponentCodeIgnoreCase(StringUtils.trimToEmpty(code))
                .map(this::toDto)
                .orElseThrow(() -> new DataNotFoundException("Component dictionary code " + code + " not found."));
    }

    @Transactional
    public ComponentDictionaryDto create(ComponentDictionaryDto request, String userId)
            throws InvalidRequestException {
        validate(request, null);
        ComponentDictionaryEntity entity = new ComponentDictionaryEntity();
        apply(entity, request);
        entity.setCreatedBy(userId);
        entity.setUpdatedBy(userId);
        entity.setCreatedDate(ZonedDateTime.now());
        entity.setUpdatedDate(entity.getCreatedDate());
        return toDto(repository.save(entity));
    }

    @Transactional
    public ComponentDictionaryDto update(Long id, ComponentDictionaryDto request, String userId)
            throws DataNotFoundException, InvalidRequestException {
        ComponentDictionaryEntity entity = repository.findById(id)
                .orElseThrow(() -> new DataNotFoundException("Component dictionary " + id + " not found."));
        validate(request, id);
        apply(entity, request);
        entity.setUpdatedBy(userId);
        entity.setUpdatedDate(ZonedDateTime.now());
        return toDto(repository.save(entity));
    }

    @Transactional
    public ComponentDictionaryDto updateStatus(Long id, ComponentDictionaryStatus status, String userId)
            throws DataNotFoundException {
        ComponentDictionaryEntity entity = repository.findById(id)
                .orElseThrow(() -> new DataNotFoundException("Component dictionary " + id + " not found."));
        entity.setStatus(status);
        entity.setUpdatedBy(userId);
        entity.setUpdatedDate(ZonedDateTime.now());
        return toDto(repository.save(entity));
    }

    @Transactional(readOnly = true)
    public String resolveName(String componentCode, String originalName, String language) {
        if (StringUtils.isBlank(componentCode)) return originalName;
        return repository.findByComponentCodeIgnoreCase(componentCode.trim())
                .filter(item -> item.getStatus() == ComponentDictionaryStatus.ACTIVE)
                .map(item -> localizedName(item, language, originalName))
                .orElse(originalName);
    }

    private String localizedName(ComponentDictionaryEntity entity, String language, String fallback) {
        String languageCode = StringUtils.defaultIfBlank(language, "th").toLowerCase(Locale.ROOT);
        String value = switch (languageCode) {
            case "en", "en-us" -> entity.getNameEn();
            case "zh", "zh-cn", "cn" -> entity.getNameZh();
            default -> entity.getNameTh();
        };
        return StringUtils.defaultIfBlank(value, StringUtils.defaultIfBlank(entity.getNameTh(), fallback));
    }

    private void validate(ComponentDictionaryDto request, Long id) throws InvalidRequestException {
        if (request == null || StringUtils.isBlank(request.getNameTh())) {
            throw new InvalidRequestException("nameTh is required.");
        }
        String code = StringUtils.trimToNull(request.getComponentCode());
        if (code != null && (id == null
                ? repository.existsByComponentCodeIgnoreCase(code)
                : repository.existsByComponentCodeIgnoreCaseAndIdNot(code, id))) {
            throw new InvalidRequestException("componentCode already exists.");
        }
    }

    private void apply(ComponentDictionaryEntity entity, ComponentDictionaryDto request) {
        entity.setComponentCode(StringUtils.trimToNull(request.getComponentCode()));
        entity.setNameTh(StringUtils.trimToNull(request.getNameTh()));
        entity.setNameEn(StringUtils.trimToNull(request.getNameEn()));
        entity.setNameZh(StringUtils.trimToNull(request.getNameZh()));
        entity.setRemark(StringUtils.trimToNull(request.getRemark()));
        if (request.getStatus() != null) entity.setStatus(request.getStatus());
        if (entity.getStatus() == null) entity.setStatus(ComponentDictionaryStatus.ACTIVE);
    }

    private Specification<ComponentDictionaryEntity> contains(String field, String value) {
        if (StringUtils.isBlank(value)) return null;
        String pattern = "%" + value.trim().toLowerCase(Locale.ROOT) + "%";
        return (root, query, cb) -> cb.like(cb.lower(root.get(field)), pattern);
    }

    private ComponentDictionaryDto toDto(ComponentDictionaryEntity entity) {
        ComponentDictionaryDto dto = new ComponentDictionaryDto();
        dto.setId(entity.getId());
        dto.setComponentCode(entity.getComponentCode());
        dto.setNameTh(entity.getNameTh());
        dto.setNameEn(entity.getNameEn());
        dto.setNameZh(entity.getNameZh());
        dto.setStatus(entity.getStatus());
        dto.setRemark(entity.getRemark());
        dto.setCreatedBy(entity.getCreatedBy());
        dto.setUpdatedBy(entity.getUpdatedBy());
        dto.setCreatedDate(entity.getCreatedDate());
        dto.setUpdatedDate(entity.getUpdatedDate());
        return dto;
    }
}
