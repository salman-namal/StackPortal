package com.stackportal.service.user;

import com.stackportal.common.exception.ApiException;
import com.stackportal.dto.request.user.CreateUserRequest;
import com.stackportal.dto.request.user.UpdateUserRequest;
import com.stackportal.entity.tenant.Role;
import com.stackportal.entity.tenant.RoleName;
import com.stackportal.entity.tenant.User;
import com.stackportal.repository.tenant.RoleRepository;
import com.stackportal.repository.tenant.UserRepository;
import com.stackportal.service.auth.EmailService;
import com.stackportal.tenant.context.TenantContext;
import java.util.Optional;
import java.util.Set;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.authority.SimpleGrantedAuthority;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.crypto.password.PasswordEncoder;
import static org.assertj.core.api.Assertions.*;
import static org.mockito.Mockito.*;

class UserAuthorizationPolicyTest {
    private final UserRepository users=mock(UserRepository.class);
    private final RoleRepository roles=mock(RoleRepository.class);
    private final EmailService email=mock(EmailService.class);
    private final UserService service=new UserService(users,roles,mock(PasswordEncoder.class),email,mock(com.stackportal.repository.tenant.RefreshTokenRepository.class),mock(com.stackportal.repository.master.TenantRepository.class),mock(com.stackportal.service.platform.TenantLoginUrlService.class));
    private final Role admin=Role.builder().id(1L).roleName(RoleName.ADMIN).build();
    private final Role manager=Role.builder().id(2L).roleName(RoleName.MANAGER).build();

    @BeforeEach void setUp(){TenantContext.setTenantId(42L);authenticate(user(1L,admin),"ROLE_ADMIN");when(roles.lockByRoleName(RoleName.ADMIN)).thenReturn(Optional.of(admin));}
    @AfterEach void clear(){SecurityContextHolder.clearContext();TenantContext.clear();}
    private static User user(long id,Role role){User u=new User();u.setId(id);u.setName("Test User");u.setEmail("user"+id+"@example.test");u.setUsername("user"+id);u.setActive(true);u.setEmailVerified(true);u.setRoles(Set.of(role));return u;}
    private static void authenticate(Object principal,String role){SecurityContextHolder.getContext().setAuthentication(new UsernamePasswordAuthenticationToken(principal,"",Set.of(new SimpleGrantedAuthority(role))));}
    private static UpdateUserRequest request(User user,Set<String> roles,Boolean active){var r=new UpdateUserRequest();r.setName(user.getName());r.setUsername("user"+user.getId());r.setEmail(user.getEmail());r.setRoles(roles);r.setActive(active);return r;}

    @Test void rejectsNonTenantAndNonAdminCallers(){authenticate("platform-user","ROLE_ADMIN");assertThatThrownBy(()->service.getUser(2L)).isInstanceOf(ApiException.class);authenticate(user(2L,manager),"ROLE_MANAGER");assertThatThrownBy(()->service.getUser(2L)).isInstanceOf(ApiException.class);verifyNoInteractions(users);}
    @Test void rejectsMissingTenant(){TenantContext.clear();assertThatThrownBy(()->service.getUser(1L)).isInstanceOf(RuntimeException.class);verifyNoInteractions(users);}
    @Test void preventsOwnRoleOrStatusChangesAndDeletion(){var self=user(1L,admin);when(users.findById(1L)).thenReturn(Optional.of(self));assertThatThrownBy(()->service.updateUser(1L,request(self,Set.of("MANAGER"),true))).isInstanceOf(ApiException.class);assertThatThrownBy(()->service.setActive(1L,false)).isInstanceOf(ApiException.class);assertThatThrownBy(()->service.deleteUser(1L)).isInstanceOf(ApiException.class);verify(users,never()).save(any());verify(users,never()).deleteById(anyLong());}
    @Test void preventsLastEnabledAdminBeingDeactivatedDemotedOrDeleted(){var target=user(2L,admin);when(users.findById(2L)).thenReturn(Optional.of(target));when(users.countEnabledUsersWithRole(RoleName.ADMIN)).thenReturn(1L);assertThatThrownBy(()->service.setActive(2L,false)).isInstanceOf(ApiException.class);assertThatThrownBy(()->service.updateUser(2L,request(target,Set.of("MANAGER"),true))).isInstanceOf(ApiException.class);assertThatThrownBy(()->service.deleteUser(2L)).isInstanceOf(ApiException.class);assertThat(target.isActive()).isTrue();verify(users,never()).save(any());verify(users,never()).deleteById(anyLong());}
    @Test void allowsDeactivationWhenAnotherEnabledAdminRemains(){var target=user(2L,admin);when(users.findById(2L)).thenReturn(Optional.of(target));when(users.countEnabledUsersWithRole(RoleName.ADMIN)).thenReturn(2L);service.setActive(2L,false);assertThat(target.isActive()).isFalse();verify(roles).lockByRoleName(RoleName.ADMIN);verify(users).save(target);}
    @Test void blocksProtectedSuperAdminAndAssignment(){var protectedRole=Role.builder().id(3L).roleName(RoleName.SUPER_ADMIN).build();var target=user(2L,protectedRole);when(users.findById(2L)).thenReturn(Optional.of(target));assertThatThrownBy(()->service.setActive(2L,false)).isInstanceOf(ApiException.class);var input=new CreateUserRequest();input.setName("Test");input.setUsername("test");input.setEmail("test@example.test");input.setPassword("Password1");input.setRoles(Set.of("SUPER_ADMIN"));assertThatThrownBy(()->service.createUser(input)).isInstanceOf(ApiException.class);verify(users,never()).save(any());}
}
