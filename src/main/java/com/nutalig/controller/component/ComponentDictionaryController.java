package com.nutalig.controller.component;

import com.nutalig.constant.ComponentDictionaryStatus;
import com.nutalig.controller.request.PageableRequest;
import com.nutalig.controller.response.GeneralResponse;
import com.nutalig.controller.response.Pageable;
import com.nutalig.dto.ComponentDictionaryDto;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.service.ComponentDictionaryService;
import jakarta.validation.Valid;
import lombok.RequiredArgsConstructor;
import org.springframework.web.bind.annotation.*;

import org.springframework.security.access.prepost.PreAuthorize;

import static com.nutalig.constant.ResponseStatus.SUCCESS;

@RestController
@RequiredArgsConstructor
@RequestMapping("/v1/component-dictionaries")
public class ComponentDictionaryController {
    private final ComponentDictionaryService service;

    @GetMapping
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_VIEW')")
    public GeneralResponse<Pageable<ComponentDictionaryDto>> search(
            @RequestParam(required = false) String keyword,
            @RequestParam(required = false) String componentCode,
            @RequestParam(required = false) String nameTh,
            @RequestParam(required = false) String nameEn,
            @RequestParam(required = false) String nameZh,
            @RequestParam(required = false) ComponentDictionaryStatus status,
            @Valid PageableRequest pageableRequest) {
        return new GeneralResponse<>(SUCCESS, service.search(keyword, componentCode, nameTh, nameEn, nameZh, status, pageableRequest));
    }

    @GetMapping("/resolve/{componentCode}")
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_VIEW')")
    public GeneralResponse<ComponentDictionaryDto> resolve(@PathVariable String componentCode)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, service.getByCode(componentCode));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_VIEW')")
    public GeneralResponse<ComponentDictionaryDto> get(@PathVariable Long id) throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, service.get(id));
    }

    @PostMapping
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_CREATE')")
    public GeneralResponse<ComponentDictionaryDto> create(
            @RequestBody ComponentDictionaryDto request,
            @RequestHeader(value = "userId", required = false) String userId)
            throws InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, service.create(request, userId));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_EDIT')")
    public GeneralResponse<ComponentDictionaryDto> update(
            @PathVariable Long id,
            @RequestBody ComponentDictionaryDto request,
            @RequestHeader(value = "userId", required = false) String userId)
            throws DataNotFoundException, InvalidRequestException {
        return new GeneralResponse<>(SUCCESS, service.update(id, request, userId));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasAuthority('PERM_COMPONENT_DICTIONARY_EDIT')")
    public GeneralResponse<ComponentDictionaryDto> updateStatus(
            @PathVariable Long id,
            @RequestParam ComponentDictionaryStatus status,
            @RequestHeader(value = "userId", required = false) String userId)
            throws DataNotFoundException {
        return new GeneralResponse<>(SUCCESS, service.updateStatus(id, status, userId));
    }
}
