package com.nutalig.service;

import com.nutalig.constant.Status;
import com.nutalig.controller.auth.request.TemporaryLoginRequest;
import com.nutalig.controller.user.request.CreateTemporaryCredentialRequest;
import com.nutalig.controller.auth.response.LineLoginResponse;
import com.nutalig.dto.TemporaryCredentialDto;
import com.nutalig.dto.UserDto;
import com.nutalig.entity.TemporaryUserCredentialEntity;
import com.nutalig.entity.UserEntity;
import com.nutalig.exception.DataNotFoundException;
import com.nutalig.exception.InvalidRequestException;
import com.nutalig.repository.TemporaryUserCredentialRepository;
import com.nutalig.repository.UserRepository;
import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

import java.time.ZonedDateTime;

@Slf4j
@Service
@RequiredArgsConstructor
public class TemporaryCredentialService {
    private final TemporaryUserCredentialRepository credentialRepository;
    private final UserRepository userRepository;
    private final UserDetailsServiceImpl userDetailsService;
    private final AppSessionService appSessionService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    @Transactional
    public TemporaryCredentialDto create(CreateTemporaryCredentialRequest request, String actor)
            throws DataNotFoundException, InvalidRequestException {
        log.info("Create temporary credential login for {} by {}", request.getUserId(), actor);
        if (request.getExpiresAt().isBefore(ZonedDateTime.now())) {
            log.info("ExpiresAt must be in the future");
            throw new InvalidRequestException("expiresAt must be in the future");
        }
        if (credentialRepository.findByUsernameIgnoreCase(request.getUsername().trim()).isPresent()) {
            log.info("Temporary username already exists");
            throw new InvalidRequestException("Temporary username already exists");
        }
        UserEntity user = userRepository.findById(request.getUserId().trim())
                .orElseThrow(() -> new DataNotFoundException("User not found"));
        if (user.getStatus() != Status.ACTIVE) {
            log.info("Target user must be ACTIVE");
            throw new InvalidRequestException("Target user must be ACTIVE");
        }
        TemporaryUserCredentialEntity entity = new TemporaryUserCredentialEntity();
        entity.setUsername(request.getUsername().trim());
        entity.setPasswordHash(passwordEncoder.encode(request.getPassword()));
        entity.setUser(user);
        entity.setExpiresAt(request.getExpiresAt());
        entity.setEnabled(true);
        entity.setCreatedBy(actor);
        return toDto(credentialRepository.save(entity));
    }

    @Transactional
    public void revoke(Long id) throws DataNotFoundException {
        log.info("Revoke temporary credential login id {}", id);
        TemporaryUserCredentialEntity entity = credentialRepository.findById(id)
                .orElseThrow(() -> new DataNotFoundException("Temporary credential not found"));
        entity.setEnabled(false);
        entity.setRevokedAt(ZonedDateTime.now());
        if (entity.getUser() != null) {
            appSessionService.revokeSession(entity.getUser().getId());
        }
    }

    @Transactional
    public void revokeByUsername(String username) throws DataNotFoundException {
        TemporaryUserCredentialEntity entity = credentialRepository
                .findByUsernameIgnoreCase(username.trim())
                .orElseThrow(() -> new DataNotFoundException("Temporary credential not found"));
        revoke(entity.getId());
    }

    @Transactional
    public LineLoginResponse login(TemporaryLoginRequest request)
            throws InvalidRequestException, DataNotFoundException {
        TemporaryUserCredentialEntity credential = credentialRepository
                .findByUsernameIgnoreCase(request.getUsername().trim()).orElse(null);
        if (credential == null || !Boolean.TRUE.equals(credential.getEnabled())
                || credential.getRevokedAt() != null
                || credential.getExpiresAt() == null
                || !credential.getExpiresAt().isAfter(ZonedDateTime.now())
                || !passwordEncoder.matches(request.getPassword(), credential.getPasswordHash())) {
            throw new InvalidRequestException("Invalid or expired temporary credentials");
        }
        UserEntity user = credential.getUser();
        if (user == null || user.getStatus() != Status.ACTIVE) {
            throw new InvalidRequestException("Target user is inactive");
        }
        credential.setLastLoginAt(ZonedDateTime.now());
        String token = appSessionService.issueSessionToken(user, request.getDeviceType());
        return new LineLoginResponse(token, userDetailsService.getUserById(user.getId()));
    }

    private TemporaryCredentialDto toDto(TemporaryUserCredentialEntity entity) {
        TemporaryCredentialDto dto = new TemporaryCredentialDto();
        dto.setId(entity.getId());
        dto.setUsername(entity.getUsername());
        dto.setUserId(entity.getUser().getId());
        dto.setDisplayName(entity.getUser().getDisplayName());
        dto.setExpiresAt(entity.getExpiresAt());
        dto.setEnabled(entity.getEnabled());
        dto.setLastLoginAt(entity.getLastLoginAt());
        dto.setRevokedAt(entity.getRevokedAt());
        return dto;
    }
}
