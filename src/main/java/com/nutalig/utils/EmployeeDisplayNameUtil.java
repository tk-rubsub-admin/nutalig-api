package com.nutalig.utils;

import com.nutalig.entity.EmployeeEntity;
import org.apache.commons.lang3.StringUtils;

/**
 * Central format for employee names shown to users.
 */
public final class EmployeeDisplayNameUtil {
    private EmployeeDisplayNameUtil() {
    }

    public static String format(EmployeeEntity employee) {
        if (employee == null) {
            return null;
        }
        String nickname = StringUtils.trimToNull(employee.getNickName());
        String fullName = StringUtils.trimToNull((StringUtils.defaultString(employee.getFirstNameTh()) + " "
                + StringUtils.defaultString(employee.getLastNameTh())).trim());
        String name = StringUtils.defaultIfBlank(nickname, fullName);
        String teamName = null;
        if (employee.getTeam() != null) {
            teamName = StringUtils.firstNonBlank(
                    employee.getTeam().getNameTh(),
                    employee.getTeam().getNameEn(),
                    employee.getTeam().getId() == null ? null : employee.getTeam().getId().getCode()
            );
        }
        if (StringUtils.isBlank(name)) {
            name = employee.getEmployeeId();
        }
        return StringUtils.isBlank(teamName) ? name : name + " (" + teamName + ")";
    }

    public static String formatFullname(EmployeeEntity employee) {
        if (employee == null) {
            return null;
        }
        String fullName = StringUtils.trimToNull((StringUtils.defaultString(employee.getFirstNameTh()) + " "
                + StringUtils.defaultString(employee.getLastNameTh())).trim());

        return StringUtils.defaultIfBlank(fullName,  employee.getEmployeeId());
    }
}
