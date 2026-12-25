package com.stackportal.service.user;

import com.stackportal.service.auth.EmailService;
import com.stackportal.common.response.ApiResponse;
import com.stackportal.common.exception.ApiException;
import com.stackportal.common.exception.FieldValidationException;
import com.stackportal.dto.request.user.CreateUserRequest;
import com.stackportal.dto.request.user.UpdateUserRequest;
import com.stackportal.dto.response.user.UserDto;
import com.stackportal.entity.tenant.Role;
import com.stackportal.entity.tenant.RoleName;
import com.stackportal.entity.tenant.User;
import com.stackportal.repository.tenant.RoleRepository;
import com.stackportal.repository.tenant.UserRepository;
import com.stackportal.repository.tenant.RefreshTokenRepository;
import com.stackportal.repository.master.TenantRepository;
import com.stackportal.service.platform.TenantLoginUrlService;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.security.core.Authentication;
import org.springframework.security.core.context.SecurityContextHolder;
import com.stackportal.tenant.context.TenantContext;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.data.domain.PageRequest;
import org.springframework.data.domain.Pageable;
import org.springframework.data.domain.Sort;
import org.springframework.http.HttpStatus;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;
import org.springframework.security.core.userdetails.UsernameNotFoundException;
import org.springframework.security.crypto.password.PasswordEncoder;
import org.springframework.stereotype.Service;

import java.util.List;
import java.util.Set;
import java.util.stream.Collectors;

@Service
@RequiredArgsConstructor
public class UserService implements UserDetailsService {

    private static final org.slf4j.Logger log = org.slf4j.LoggerFactory.getLogger(UserService.class);

    private final UserRepository userRepository;
    private final RoleRepository roleRepository;
    private final PasswordEncoder passwordEncoder;
    private final EmailService emailService;
    private final RefreshTokenRepository refreshTokenRepository;
    private final TenantRepository tenantRepository;
    private final TenantLoginUrlService tenantLoginUrlService;

    private static final Set<String> ASSIGNABLE_ROLES = Set.of("ADMIN", "MANAGER", "USER");

    @Override
    public UserDetails loadUserByUsername(String username) throws UsernameNotFoundException {
        Long tenant = com.stackportal.tenant.context.TenantContext.getTenantId();
        log.debug("UserService.loadUserByUsername: username={} tenantId={} thread={}", username, tenant, Thread.currentThread().getId());
        return userRepository.findByEmailOrUsername(username, username)
                .orElseThrow(() -> new UsernameNotFoundException("User not found"));
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserDto> createUser(CreateUserRequest request) {
        requireTenantAdmin();
        if (userRepository.existsByEmailIgnoreCase(request.getEmail().trim()) || userRepository.existsByUsernameIgnoreCase(request.getEmail().trim())) {
            throw new FieldValidationException("email","Email already in use");
        }
        if (userRepository.existsByUsernameIgnoreCase(request.getUsername().trim()) || userRepository.existsByEmailIgnoreCase(request.getUsername().trim())) {
            throw new FieldValidationException("username","Username already in use");
        }

        String temporaryPassword = request.getPassword();
        validatePassword(temporaryPassword,"password");

        User user = new User();
        user.setName(request.getName());
        user.setUsername(request.getUsername().trim());
        user.setEmail(request.getEmail().trim());
        user.setFirstName(request.getFirstName());user.setLastName(request.getLastName());user.setPhone(request.getPhone());user.setAddress(request.getAddress());
        user.setPassword(passwordEncoder.encode(temporaryPassword));
        user.setActive(request.getActive() == null || request.getActive());
        user.setEmailVerified(true);
        user.setRoles(resolveRoles(request.getRoles()));

        userRepository.save(user);
        String tenantCode=tenantRepository.findById(TenantContext.requireTenantId()).orElseThrow(()->new ApiException("Tenant not found",HttpStatus.NOT_FOUND)).getCode();
        String loginUrl = tenantLoginUrlService.loginUrl(tenantCode);
        emailService.sendNewUserNotice(user.getEmail(), user.getName(), user.getAccountUsername(), loginUrl);
        return ApiResponse.ok("User created", toDto(user));
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserDto> updateUser(Long id, UpdateUserRequest request) {
        User actor = requireTenantAdmin();
        lockAdminRole();
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));

        rejectProtectedUser(user);
        Set<String> existingRoles = user.getRoles().stream().map(role -> role.getRoleName().name()).collect(Collectors.toSet());
        Set<String> requestedRoles = request.getRoles() == null || request.getRoles().isEmpty() ? existingRoles : request.getRoles();
        if (actor.getId().equals(id) && (!existingRoles.equals(requestedRoles) || Boolean.FALSE.equals(request.getActive()))) {
            throw new ApiException("You cannot change your own roles or deactivate your own account", HttpStatus.FORBIDDEN);
        }
        protectLastAdmin(user, request.getActive() == null ? user.isActive() : request.getActive(), requestedRoles);

        if (userRepository.existsByEmailIgnoreCaseAndIdNot(request.getEmail().trim(), id) || userRepository.existsByUsernameIgnoreCaseAndIdNot(request.getEmail().trim(), id)) {
            throw new FieldValidationException("email","Email already in use");
        }
        if (userRepository.existsByUsernameIgnoreCaseAndIdNot(request.getUsername().trim(), id) || userRepository.existsByEmailIgnoreCaseAndIdNot(request.getUsername().trim(), id)) {
            throw new FieldValidationException("username","Username already in use");
        }
        user.setName(request.getName());
        user.setUsername(request.getUsername().trim());
        user.setEmail(request.getEmail().trim());
        if(request.getFirstName()!=null)user.setFirstName(request.getFirstName());
        if(request.getLastName()!=null)user.setLastName(request.getLastName());
        if(request.getPhone()!=null)user.setPhone(request.getPhone());
        if(request.getAddress()!=null)user.setAddress(request.getAddress());

        if (request.getActive() != null) {
            boolean previousActive = user.isActive();
            user.setActive(request.getActive());
            if (previousActive != user.isActive()) {
                emailService.sendAccountStatusChange(user.getEmail(), user.isActive());
            }
        }

        if (request.getRoles() != null && !request.getRoles().isEmpty()) {
            Set<Role> resolvedRoles=resolveRoles(request.getRoles());
            user.getRoles().clear();
            user.getRoles().addAll(resolvedRoles);
        }

        userRepository.save(user);
        return ApiResponse.ok("User updated", toDto(user));
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> deleteUser(Long id) {
        User actor = requireTenantAdmin();
        lockAdminRole();
        User user = userRepository.findById(id).orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        rejectProtectedUser(user);
        if (actor.getId().equals(id)) throw new ApiException("You cannot delete your own account", HttpStatus.FORBIDDEN);
        protectLastAdmin(user, false, Set.of());
        if (user.isActive()) { user.setActive(false); userRepository.save(user); emailService.sendAccountStatusChange(user.getEmail(), false); }
        return ApiResponse.ok("User deactivated", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager")
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Void> setActive(Long id, boolean active) {
        User actor = requireTenantAdmin();
        lockAdminRole();
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        rejectProtectedUser(user);
        if (!active && actor.getId().equals(id)) throw new ApiException("You cannot deactivate your own account", HttpStatus.FORBIDDEN);
        protectLastAdmin(user, active, user.getRoles().stream().map(role -> role.getRoleName().name()).collect(Collectors.toSet()));
        boolean previousActive = user.isActive();
        user.setActive(active);
        userRepository.save(user);

        if (previousActive != active) {
            emailService.sendAccountStatusChange(user.getEmail(), active);
        }

        return ApiResponse.ok("User status updated", null);
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserDto> getUser(Long id) {
        requireTenantAdmin();
        User user = userRepository.findById(id)
                .orElseThrow(() -> new ApiException("User not found", HttpStatus.NOT_FOUND));
        return ApiResponse.ok("User fetched successfully", toDto(user));
    }

    @Transactional(transactionManager = "tenantTransactionManager", readOnly = true)
    @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<Page<UserDto>> listUsers(int page, int size, String search, String sortBy,
                                                String sortDir, Boolean active, Boolean emailVerified, String role) {
        requireTenantAdmin();
        RoleName roleName=null;
        if(role!=null&&!role.isBlank()){try{roleName=RoleName.valueOf(role);}catch(IllegalArgumentException ex){throw new ApiException("Invalid role filter",HttpStatus.BAD_REQUEST);}}
        Pageable pageable = PageRequest.of(page, size, createSort(sortBy, sortDir));
        Page<User> users = userRepository.findAll(
                UserSpecifications.withFilters(search, active, emailVerified, roleName), pageable);
        Page<UserDto> mapped = users.map(this::toDto);
        return ApiResponse.ok("Users fetched successfully", mapped);
    }

    private Sort createSort(String sortBy, String sortDir) {
        Set<String> supportedSortFields = Set.of("name", "email", "username", "active", "emailVerified", "createdAt", "updatedAt");
        String safeSortBy = supportedSortFields.contains(sortBy) ? sortBy : "createdAt";
        Sort.Direction direction = "asc".equalsIgnoreCase(sortDir) ? Sort.Direction.ASC : Sort.Direction.DESC;
        return Sort.by(direction, safeSortBy);
    }

    private UserDto toDto(User user) {
        return UserDto.builder()
                .id(user.getId())
                .name(user.getName())
                .username(user.getAccountUsername())
                .email(user.getEmail())
                .firstName(user.getFirstName()).lastName(user.getLastName()).phone(user.getPhone()).address(user.getAddress())
                .hasProfilePicture(user.getProfilePictureType()!=null)
                .active(user.isActive())
                .emailVerified(user.isEmailVerified())
                .createdAt(user.getCreatedAt())
                .updatedAt(user.getUpdatedAt())
                .roles(user.getRoles().stream()
                        .map(r -> r.getRoleName().name())
                        .collect(Collectors.toSet()))
                .build();
    }

    private java.util.Set<Role> resolveRoles(Set<String> roleNames) {
        if (roleNames == null || roleNames.isEmpty()) {
            Role userRole = roleRepository.findByRoleName(RoleName.USER)
                    .orElseThrow(() -> new ApiException("Default USER role not configured", HttpStatus.INTERNAL_SERVER_ERROR));
            return new java.util.HashSet<>(java.util.Set.of(userRole));
        }
        if (roleNames.stream().anyMatch(role -> !ASSIGNABLE_ROLES.contains(role))) {
            throw new ApiException("Only ADMIN, MANAGER, and USER roles can be assigned", HttpStatus.BAD_REQUEST);
        }
        List<Role> roles = roleNames.stream()
                .map(name -> roleRepository.findByRoleName(RoleName.valueOf(name))
                        .orElseThrow(() -> new ApiException("Role not found: " + name, HttpStatus.BAD_REQUEST)))
                .toList();
        return new java.util.HashSet<>(roles);
    }

    private User requireTenantAdmin() {
        TenantContext.requireTenantId();
        Authentication authentication = SecurityContextHolder.getContext().getAuthentication();
        if (authentication == null || !authentication.isAuthenticated() || !(authentication.getPrincipal() instanceof User actor)
                || actor.getId() == null || authentication.getAuthorities().stream().noneMatch(a -> "ROLE_ADMIN".equals(a.getAuthority()))) {
            throw new ApiException("Tenant administrator access required", HttpStatus.FORBIDDEN);
        }
        return actor;
    }

    private User currentUser() {
        TenantContext.requireTenantId();
        Authentication authentication=SecurityContextHolder.getContext().getAuthentication();
        if(authentication==null||!authentication.isAuthenticated()||!(authentication.getPrincipal() instanceof User actor)||actor.getId()==null)throw new ApiException("Tenant account required",HttpStatus.FORBIDDEN);
        return userRepository.findById(actor.getId()).orElseThrow(()->new ApiException("User not found",HttpStatus.NOT_FOUND));
    }

    @Transactional(transactionManager="tenantTransactionManager",readOnly=true)
    public ApiResponse<UserDto> myProfile(){return ApiResponse.ok("Profile fetched",toDto(currentUser()));}

    @Transactional(transactionManager="tenantTransactionManager")
    public ApiResponse<UserDto> updateMyProfile(String name,String firstName,String lastName,String phone,String address){
        User user=currentUser();user.setName(name.trim());user.setFirstName(firstName);user.setLastName(lastName);user.setPhone(phone);user.setAddress(address);userRepository.save(user);return ApiResponse.ok("Profile updated",toDto(user));
    }

    @Transactional(transactionManager="tenantTransactionManager")
    public ApiResponse<Void> changeMyPassword(String currentPassword,String newPassword){
        User user=currentUser();if(user.getPassword()==null||!passwordEncoder.matches(currentPassword,user.getPassword()))throw new ApiException("Current password is incorrect",HttpStatus.BAD_REQUEST);
        if(passwordEncoder.matches(newPassword,user.getPassword()))throw new ApiException("New password must be different",HttpStatus.BAD_REQUEST);
        validatePassword(newPassword,"newPassword");
        user.setPassword(passwordEncoder.encode(newPassword));user.setCredentialVersion(user.getCredentialVersion()+1);refreshTokenRepository.deleteByUser(user);userRepository.save(user);return ApiResponse.ok("Password changed. Please sign in again.",null);
    }

    @Transactional(transactionManager="tenantTransactionManager")
    public ApiResponse<UserDto> updateMyPicture(org.springframework.web.multipart.MultipartFile file){
        return storePicture(currentUser(),file);
    }

    @Transactional(transactionManager="tenantTransactionManager") @PreAuthorize("hasRole('ADMIN')")
    public ApiResponse<UserDto> updateUserPicture(Long id,org.springframework.web.multipart.MultipartFile file){
        requireTenantAdmin();User user=userRepository.findById(id).orElseThrow(()->new ApiException("User not found",HttpStatus.NOT_FOUND));rejectProtectedUser(user);return storePicture(user,file);
    }

    private ApiResponse<UserDto> storePicture(User user,org.springframework.web.multipart.MultipartFile file){
        if(file==null||file.isEmpty()||file.getSize()>2L*1024*1024)throw new ApiException("Image must be 2 MB or smaller",HttpStatus.BAD_REQUEST);
        String type=file.getContentType();if(type==null||!Set.of("image/jpeg","image/png").contains(type))throw new ApiException("Use a PNG or JPEG image",HttpStatus.BAD_REQUEST);
        try{byte[] bytes=file.getBytes();boolean signature=type.equals("image/png")?bytes.length>=8&&bytes[0]==(byte)137&&bytes[1]==80&&bytes[2]==78&&bytes[3]==71&&bytes[4]==13&&bytes[5]==10&&bytes[6]==26&&bytes[7]==10:bytes.length>=3&&bytes[0]==(byte)255&&bytes[1]==(byte)216&&bytes[2]==(byte)255;if(!signature)throw new ApiException("Invalid image content",HttpStatus.BAD_REQUEST);
            try(var stream=javax.imageio.ImageIO.createImageInputStream(new java.io.ByteArrayInputStream(bytes))){var readers=javax.imageio.ImageIO.getImageReaders(stream);if(!readers.hasNext())throw new ApiException("Invalid image content",HttpStatus.BAD_REQUEST);var reader=readers.next();try{reader.setInput(stream,true,true);if(reader.getWidth(0)>4096||reader.getHeight(0)>4096||reader.read(0)==null)throw new ApiException("Image dimensions must be at most 4096 pixels",HttpStatus.BAD_REQUEST);}finally{reader.dispose();}}
            user.setProfilePicture(bytes);user.setProfilePictureType(type);userRepository.save(user);return ApiResponse.ok("Profile picture updated",toDto(user));}catch(java.io.IOException ex){throw new ApiException("Unable to read image",HttpStatus.BAD_REQUEST);}
    }

    @Transactional(transactionManager="tenantTransactionManager",readOnly=true)
    public org.springframework.http.ResponseEntity<byte[]> myPicture(){User user=currentUser();if(user.getProfilePicture()==null)throw new ApiException("Profile picture not found",HttpStatus.NOT_FOUND);return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).contentType(org.springframework.http.MediaType.parseMediaType(user.getProfilePictureType())).body(user.getProfilePicture());}

    @Transactional(transactionManager="tenantTransactionManager",readOnly=true) @PreAuthorize("hasRole('ADMIN')")
    public org.springframework.http.ResponseEntity<byte[]> userPicture(Long id){requireTenantAdmin();User user=userRepository.findById(id).orElseThrow(()->new ApiException("User not found",HttpStatus.NOT_FOUND));if(user.getProfilePicture()==null)throw new ApiException("Profile picture not found",HttpStatus.NOT_FOUND);return org.springframework.http.ResponseEntity.ok().cacheControl(org.springframework.http.CacheControl.noStore()).contentType(org.springframework.http.MediaType.parseMediaType(user.getProfilePictureType())).body(user.getProfilePicture());}

    private void lockAdminRole() {
        roleRepository.lockByRoleName(RoleName.ADMIN)
                .orElseThrow(() -> new ApiException("Administrator role not configured", HttpStatus.CONFLICT));
    }

    private void rejectProtectedUser(User user) {
        if (user.getRoles().stream().anyMatch(role -> role.getRoleName() == RoleName.SUPER_ADMIN)) {
            throw new ApiException("Protected administrator accounts cannot be modified here", HttpStatus.FORBIDDEN);
        }
    }

    private void protectLastAdmin(User user, boolean targetActive, Set<String> targetRoles) {
        boolean currentlyEnabledAdmin = user.isActive() && user.isEmailVerified()
                && user.getRoles().stream().anyMatch(role -> role.getRoleName() == RoleName.ADMIN);
        if (currentlyEnabledAdmin && (!targetActive || !targetRoles.contains("ADMIN"))
                && userRepository.countEnabledUsersWithRole(RoleName.ADMIN) <= 1) {
            throw new ApiException("At least one active, verified administrator must remain", HttpStatus.CONFLICT);
        }
    }

    private void validatePassword(String password,String field) {
        if(password==null||password.length()<8||password.getBytes(java.nio.charset.StandardCharsets.UTF_8).length>72
                || !password.matches("^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9]).+$"))
            throw new FieldValidationException(field,"Use 8–72 UTF-8 bytes with uppercase, lowercase and a number");
    }
}

