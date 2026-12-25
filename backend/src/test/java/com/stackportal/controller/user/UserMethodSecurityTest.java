package com.stackportal.controller.user;

import com.stackportal.common.response.ApiResponse;
import com.stackportal.service.user.UserService;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.config.annotation.method.configuration.EnableMethodSecurity;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.test.context.junit.jupiter.SpringJUnitConfig;
import java.util.List;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

@SpringJUnitConfig(UserMethodSecurityTest.Config.class)
class UserMethodSecurityTest {
 @Configuration @EnableMethodSecurity(proxyTargetClass=true) static class Config {
  @Bean UserService userService(){return mock(UserService.class);}
  @Bean UserController userController(UserService service){return new UserController(service);}
 }
 @Autowired UserController controller;@Autowired UserService service;
 private UserService target(){return org.springframework.test.util.AopTestUtils.getTargetObject(service);}
 @AfterEach void cleanup(){SecurityContextHolder.clearContext();reset(target());}
 @Test void managerCannotAccessAdminUserEndpoint(){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("manager","",List.of(new SimpleGrantedAuthority("ROLE_MANAGER"))));assertThatThrownBy(()->controller.getUser(4L)).isInstanceOf(AccessDeniedException.class);verifyNoInteractions(target());}
 @Test void adminCanAccessAdminUserEndpoint(){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("admin","",List.of(new SimpleGrantedAuthority("ROLE_ADMIN"))));when(target().getUser(4L)).thenReturn(ApiResponse.ok("ok",null));assertThat(controller.getUser(4L).getStatusCode().value()).isEqualTo(200);verify(target()).getUser(4L);}
 @Test void profileRequiresAuthentication(){SecurityContextHolder.clearContext();assertThatThrownBy(()->controller.myProfile()).isInstanceOf(org.springframework.security.authentication.AuthenticationCredentialsNotFoundException.class);verifyNoInteractions(target());}
 @Test void authenticatedManagerCanAccessOwnProfile(){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken("manager","",List.of(new SimpleGrantedAuthority("ROLE_MANAGER"))));when(target().myProfile()).thenReturn(ApiResponse.ok("ok",null));assertThat(controller.myProfile().getStatusCode().value()).isEqualTo(200);verify(target()).myProfile();}
}
