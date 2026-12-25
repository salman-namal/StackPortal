package com.stackportal.controller.user;

import org.junit.jupiter.api.Test;
import org.springframework.security.access.prepost.PreAuthorize;

import static org.assertj.core.api.Assertions.assertThat;

class UserControllerAuthorizationTest {

    @Test
    void restrictsTenantUserManagementToTenantAdmins() {
        for (var method : UserController.class.getDeclaredMethods()) {
            PreAuthorize authorization=method.getAnnotation(PreAuthorize.class);
            assertThat(authorization).as(method.getName()).isNotNull();
            if (java.util.Set.of("createUser","updateUser","getUser","deleteUser","updateStatus","listUsers").contains(method.getName()))
                assertThat(authorization.value()).isEqualTo("hasRole('ADMIN')");
        }
    }
}
