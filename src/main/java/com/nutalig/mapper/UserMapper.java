package com.nutalig.mapper;

import com.nutalig.dto.UserDto;
import com.nutalig.dto.UserRoleDto;
import com.nutalig.entity.UserEntity;
import com.nutalig.entity.UserRoleEntity;
import com.nutalig.utils.EmployeeDisplayNameUtil;
import org.mapstruct.AfterMapping;
import org.mapstruct.Mapper;
import org.mapstruct.Mapping;
import org.mapstruct.MappingTarget;
import org.mapstruct.MappingConstants;
import org.springframework.security.core.GrantedAuthority;
import org.springframework.security.core.authority.SimpleGrantedAuthority;

import java.util.Arrays;
import java.util.List;
import java.util.stream.Collectors;

@Mapper(componentModel = MappingConstants.ComponentModel.SPRING)
public interface UserMapper {

    @Mapping(target = "authorities", ignore = true)
    @Mapping(target = "role", source = "userRoleEntity")
    @Mapping(target = "employeeId", source = "employeeEntity.employeeId")
    UserDto toDto(UserEntity entity);

    UserRoleDto toRoleDto(UserRoleEntity entity);

    @AfterMapping
    default void setEmployeeDisplayName(UserEntity entity, @MappingTarget UserDto dto) {
        String employeeName = EmployeeDisplayNameUtil.format(entity == null ? null : entity.getEmployeeEntity());
        if (employeeName != null) {
            dto.setDisplayName(employeeName);
        }
    }

//    @Mapping(target = "username", source = "email")
//    UserEntity toEntity(CreateNewUserRequest request);

    default List<GrantedAuthority> mapAuthorities(String role) {
        return Arrays.stream(role.split(","))
                .map(SimpleGrantedAuthority::new)
                .collect(Collectors.toList());
    }

}
