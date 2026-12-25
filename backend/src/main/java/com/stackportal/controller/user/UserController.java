package com.stackportal.controller.user;

import com.stackportal.common.response.ApiResponse;
import com.stackportal.dto.request.user.CreateUserRequest;
import com.stackportal.dto.request.user.UpdateUserRequest;
import com.stackportal.dto.response.user.UserDto;
import com.stackportal.service.user.UserService;
import jakarta.validation.Valid;
import jakarta.validation.constraints.Max;
import jakarta.validation.constraints.Min;
import lombok.RequiredArgsConstructor;
import org.springframework.data.domain.Page;
import org.springframework.http.ResponseEntity;
import org.springframework.security.access.prepost.PreAuthorize;
import org.springframework.validation.annotation.Validated;
import org.springframework.web.bind.annotation.*;

@RestController
@RequestMapping("/api/users")
@RequiredArgsConstructor
@Validated
public class UserController {

    private final UserService userService;

    @PostMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<UserDto>> createUser(@Valid @RequestBody CreateUserRequest request) {
        return ResponseEntity.status(201).body(userService.createUser(request));
    }

    @PutMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<UserDto>> updateUser(@PathVariable Long id,
                                                           @Valid @RequestBody UpdateUserRequest request) {
        return ResponseEntity.ok(userService.updateUser(id, request));
    }

    @GetMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<UserDto>> getUser(@PathVariable Long id) {
        return ResponseEntity.ok(userService.getUser(id));
    }

    @DeleteMapping("/{id}")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<Void>> deleteUser(@PathVariable Long id) {
        return ResponseEntity.ok(userService.deleteUser(id));
    }

    @PatchMapping("/{id}/status")
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<Void>> updateStatus(@PathVariable Long id, @RequestParam boolean active) {
        return ResponseEntity.ok(userService.setActive(id, active));
    }

    @GetMapping
    @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<Page<UserDto>>> listUsers(
            @RequestParam(defaultValue = "0") @Min(0) int page,
            @RequestParam(defaultValue = "10") @Min(1) @Max(100) int size,
            @RequestParam(required = false) String search,
            @RequestParam(defaultValue = "createdAt") String sortBy,
            @RequestParam(defaultValue = "desc") String sortDir,
            @RequestParam(required = false) Boolean active,
            @RequestParam(required = false) Boolean emailVerified,
            @RequestParam(required = false) String role) {
        return ResponseEntity.ok(userService.listUsers(page, size, search, sortBy, sortDir, active, emailVerified, role));
    }

    public record ProfileRequest(@jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(min=2,max=150) String name,
        @jakarta.validation.constraints.Size(max=75) String firstName,@jakarta.validation.constraints.Size(max=75) String lastName,
        @jakarta.validation.constraints.Size(max=30) @jakarta.validation.constraints.Pattern(regexp="^[+0-9() -]*$") String phone,
        @jakarta.validation.constraints.Size(max=500) String address) {}
    public record PasswordRequest(@jakarta.validation.constraints.NotBlank String currentPassword,
        @jakarta.validation.constraints.NotBlank @jakarta.validation.constraints.Size(min=8,max=72)
        @jakarta.validation.constraints.Pattern(regexp="^(?=.*[a-z])(?=.*[A-Z])(?=.*[0-9]).+$",message="Use uppercase, lowercase and a number") String newPassword) {}

    @GetMapping("/me") @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserDto>> myProfile(){return ResponseEntity.ok(userService.myProfile());}
    @PutMapping("/me") @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserDto>> updateProfile(@Valid @RequestBody ProfileRequest request){return ResponseEntity.ok(userService.updateMyProfile(request.name(),request.firstName(),request.lastName(),request.phone(),request.address()));}
    @PostMapping("/me/password") @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<Void>> changePassword(@Valid @RequestBody PasswordRequest request){return ResponseEntity.ok(userService.changeMyPassword(request.currentPassword(),request.newPassword()));}
    @PostMapping(value="/me/picture",consumes="multipart/form-data") @PreAuthorize("isAuthenticated()")
    public ResponseEntity<ApiResponse<UserDto>> picture(@RequestParam("file") org.springframework.web.multipart.MultipartFile file){return ResponseEntity.ok(userService.updateMyPicture(file));}
    @GetMapping("/me/picture") @PreAuthorize("isAuthenticated()")
    public ResponseEntity<byte[]> picture(){return userService.myPicture();}
    @PostMapping(value="/{id}/picture",consumes="multipart/form-data") @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<ApiResponse<UserDto>> userPicture(@PathVariable Long id,@RequestParam("file") org.springframework.web.multipart.MultipartFile file){return ResponseEntity.ok(userService.updateUserPicture(id,file));}
    @GetMapping("/{id}/picture") @PreAuthorize("hasRole('ADMIN')")
    public ResponseEntity<byte[]> userPicture(@PathVariable Long id){return userService.userPicture(id);}
}

