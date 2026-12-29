package com.school.erp.controller.auth;

import com.school.erp.api.ApiResponse;
import com.school.erp.dto.auth.*;
import com.school.erp.security.AuthContextHolder;
import com.school.erp.security.AuthenticatedUser;
import com.school.erp.service.auth.AuthService;
import io.swagger.v3.oas.annotations.Operation;
import io.swagger.v3.oas.annotations.tags.Tag;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.validation.Valid;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.*;

import java.util.List;

@RestController
@RequestMapping({"/auth", "/api/v1/auth"})
@Tag(name = "Authentication APIs")
public class AuthController {

    private final AuthService authService;
    private final com.school.erp.service.auth.AuthManagementService newAuthService;

    public AuthController(AuthService authService, com.school.erp.service.auth.AuthManagementService newAuthService) {
        this.authService = authService;
        this.newAuthService = newAuthService;
    }

    @PostMapping("/password-reset/request")
    @Operation(summary = "Request Password Reset", description = "Queues a password reset email if an account exists for the given email address")
    public ResponseEntity<ApiResponse<Void>> requestPasswordReset(@RequestBody @Valid PasswordResetRequest request, HttpServletRequest httpRequest) {
        newAuthService.requestPasswordReset(request, httpRequest);
        return ResponseEntity.ok(ApiResponse.success(
                null,
                "If an account exists for that email address, password reset instructions have been processed."
        ));
    }

    @PostMapping("/password-reset/reset")
    @Operation(summary = "Submit Password Reset", description = "Resets password using token")
    public ResponseEntity<Void> submitPasswordReset(@RequestBody @Valid PasswordResetSubmitRequest request) {
        newAuthService.submitPasswordReset(request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/account-request")
    @Operation(summary = "Submit Account Request", description = "For external users requesting an account")
    public ResponseEntity<Void> submitAccountRequest(@RequestBody @Valid AccountRequestSubmitRequest request) {
        newAuthService.submitAccountRequest(request);
        return ResponseEntity.ok().build();
    }

    @PostMapping("/stop-impersonation")
    @Operation(summary = "Stop Impersonation", description = "Reverts to original super admin")
    public ResponseEntity<AuthTokenResponse> stopImpersonation() {
        return ResponseEntity.ok(newAuthService.stopImpersonation());
    }

    @PostMapping("/login")
    @Operation(summary = "Login / Signup", description = "Authenticates user by phone. Creates account if new. Returns user with roles per school.")
    public ResponseEntity<ApiResponse<AuthUserResponse>> login(@Valid @RequestBody AuthLoginRequest request) {
        return ResponseEntity.ok(ApiResponse.success(
                authService.loginOrSignup(request.phone()),
                "Login/signup processed successfully"
        ));
    }

    @PostMapping("/login/credentials")
    @Operation(summary = "Credential Login", description = "Authenticates a user by email, mobile number, or username and password.")
    public ResponseEntity<ApiResponse<LoginVerifyResponse>> loginWithCredentials(
            @Valid @RequestBody CredentialLoginRequest request,
            HttpServletRequest httpServletRequest
    ) {
        String userAgent = httpServletRequest.getHeader("User-Agent");
        String deviceInfo = userAgent == null ? null : "{\"userAgent\":\"" + userAgent.replace("\"", "\\\"") + "\"}";
        return ResponseEntity.ok(ApiResponse.success(
                authService.loginWithCredentials(request, deviceInfo),
                "Logged in successfully"
        ));
    }

    @PostMapping("/login/student-credentials")
    @Operation(summary = "Student Login", description = "Authenticates a student using their admission number and password. Returns JWT tokens directly.")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> loginStudentCredentials(
            @Valid @RequestBody StudentLoginRequest request,
            HttpServletRequest httpServletRequest
    ) {
        String userAgent = httpServletRequest.getHeader("User-Agent");
        String deviceInfo = userAgent == null ? null : "{\"userAgent\":\"" + userAgent.replace("\"", "\\\"") + "\"}";
        return ResponseEntity.ok(ApiResponse.success(
                authService.loginStudentWithCredentials(request, deviceInfo),
                "Student logged in successfully"
        ));
    }

    @PostMapping("/verify-otp")
    public ResponseEntity<ApiResponse<LoginVerifyResponse>> verifyOtp(
            @Valid @RequestBody OtpVerifyRequest request,
            HttpServletRequest httpServletRequest
    ) {
        String userAgent = httpServletRequest.getHeader("User-Agent");
        String deviceInfo = userAgent == null ? null : "{\"userAgent\":\"" + userAgent.replace("\"", "\\\"") + "\"}";
        return ResponseEntity.ok(ApiResponse.success(
                authService.verifyOtp(request, deviceInfo),
                "OTP verified successfully"
        ));
    }

    @GetMapping("/schools")
    @Operation(summary = "Get User Schools", description = "Returns all schools and roles for the given user")
    public ResponseEntity<ApiResponse<List<UserSchoolResponse>>> getUserSchools(@RequestParam Long userId) {
        return ResponseEntity.ok(ApiResponse.success(
                authService.getUserSchools(userId),
                "User schools fetched successfully"
        ));
    }

    @PostMapping("/select-school")
    @Operation(summary = "Select School", description = "Selects a school for the user session and returns JWT tokens")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> selectSchool(
            @Valid @RequestBody SelectSchoolRequest request,
            HttpServletRequest httpServletRequest
    ) {
        String userAgent = httpServletRequest.getHeader("User-Agent");
        String deviceInfo = userAgent == null ? null : "{\"userAgent\":\"" + userAgent.replace("\"", "\\\"") + "\"}";
        return ResponseEntity.ok(ApiResponse.success(
                request.role() == null || request.role().isBlank()
                        ? authService.selectSchool(request.userId(), request.schoolId(), deviceInfo)
                        : authService.selectSchool(request.userId(), request.schoolId(), request.role(), deviceInfo),
                "School selected successfully"
        ));
    }

    @PostMapping("/register")
    @Operation(summary = "Register User to School", description = "Registers a user with a specific role (ADMIN, TEACHER, STUDENT, PARENT, STAFF) to a school")
    public ResponseEntity<ApiResponse<AuthUserResponse>> registerUser(
            @Valid @RequestBody RegisterUserRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                authService.registerUserToSchool(request),
                "User registered to school successfully"
        ));
    }

    @PostMapping("/register/student")
    @Operation(summary = "Register Student", description = "Creates user account + student record + assigns STUDENT role to school in one step")
    public ResponseEntity<ApiResponse<AuthUserResponse>> registerStudent(
            @Valid @RequestBody RegisterStudentRequest request
    ) {
        return ResponseEntity.status(HttpStatus.CREATED).body(ApiResponse.success(
                authService.registerStudent(request),
                "Student registered successfully"
        ));
    }

    @GetMapping("/me")
    @Operation(summary = "Get Current User", description = "Returns the authenticated user's profile with all school-role mappings")
    public ResponseEntity<ApiResponse<AuthUserResponse>> getCurrentUser() {
        AuthenticatedUser authUser = AuthContextHolder.get();
        return ResponseEntity.ok(ApiResponse.success(
                authService.getCurrentUser(authUser.userId()),
                "Current user fetched successfully"
        ));
    }

    @GetMapping("/me/credentials")
    @Operation(summary = "Get Account Credentials", description = "Returns the authenticated user's login identifiers and password status (never plaintext password)")
    public ResponseEntity<ApiResponse<AccountCredentialsResponse>> getMyCredentials() {
        AuthenticatedUser authUser = AuthContextHolder.get();
        return ResponseEntity.ok(ApiResponse.success(
                authService.getAccountCredentials(authUser.userId()),
                "Account credentials fetched successfully"
        ));
    }

    @PutMapping("/me/username")
    @Operation(summary = "Update Username", description = "Sets or updates the authenticated user's unique username")
    public ResponseEntity<ApiResponse<AccountCredentialsResponse>> updateMyUsername(
            @Valid @RequestBody UpdateUsernameRequest request
    ) {
        AuthenticatedUser authUser = AuthContextHolder.get();
        return ResponseEntity.ok(ApiResponse.success(
                authService.updateUsername(authUser.userId(), request.username()),
                "Username updated successfully"
        ));
    }

    @PostMapping("/me/change-password")
    @Operation(summary = "Change Password", description = "Changes the authenticated user's password after verifying the current password")
    public ResponseEntity<ApiResponse<Void>> changeMyPassword(
            @Valid @RequestBody ChangePasswordRequest request
    ) {
        AuthenticatedUser authUser = AuthContextHolder.get();
        authService.changePassword(authUser.userId(), request);
        return ResponseEntity.ok(ApiResponse.success(null, "Password changed successfully"));
    }

    @PostMapping("/me/send-reset-link")
    @Operation(summary = "Send Password Reset Link", description = "Queues a password reset email to the authenticated user's registered email address")
    public ResponseEntity<ApiResponse<Void>> sendMyResetLink(HttpServletRequest httpRequest) {
        AuthenticatedUser authUser = AuthContextHolder.get();
        AccountCredentialsResponse creds = authService.getAccountCredentials(authUser.userId());
        if (creds.email() != null && !creds.email().isBlank()) {
            PasswordResetRequest req = new PasswordResetRequest();
            req.setEmail(creds.email());
            newAuthService.requestPasswordReset(req, httpRequest);
        }
        return ResponseEntity.ok(ApiResponse.success(
                null,
                "If an email address is registered on your account, password reset instructions have been queued."
        ));
    }

    @PostMapping("/logout")
    @Operation(summary = "Logout", description = "Invalidates the current session by deleting the auth session")
    public ResponseEntity<ApiResponse<Void>> logout(HttpServletRequest httpServletRequest) {
        String header = httpServletRequest.getHeader(HttpHeaders.AUTHORIZATION);
        if (header != null && header.startsWith("Bearer ")) {
            authService.logout(header.substring(7));
        }
        return ResponseEntity.ok(ApiResponse.success(null, "Logged out successfully"));
    }

    @PostMapping("/refresh")
    @Operation(summary = "Refresh Token", description = "Generates new access and refresh tokens using a valid refresh token")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> refreshToken(
            @Valid @RequestBody RefreshTokenRequest request
    ) {
        return ResponseEntity.ok(ApiResponse.success(
                authService.refreshToken(request.refreshToken()),
                "Token refreshed successfully"
        ));
    }

    @PostMapping("/switch-persona/{roleId}")
    @Operation(summary = "Switch Persona", description = "Switches the active persona for the user and returns refreshed tokens")
    public ResponseEntity<ApiResponse<AuthTokenResponse>> switchPersona(
            @PathVariable String roleId,
            HttpServletRequest httpServletRequest
    ) {
        String userAgent = httpServletRequest.getHeader("User-Agent");
        String deviceInfo = userAgent == null ? null : "{\"userAgent\":\"" + userAgent.replace("\"", "\\\"") + "\"}";
        return ResponseEntity.ok(ApiResponse.success(
                authService.switchPersona(roleId, deviceInfo),
                "Persona switched successfully"
        ));
    }
}
