package com.qtech.zhimian.auth.web;

import com.qtech.zhimian.auth.service.AuthService;
import com.qtech.zhimian.common.api.ApiResponse;
import jakarta.validation.Valid;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RequestBody;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/auth")
public class AuthController {

    private final AuthService authService;

    public AuthController(AuthService authService) {
        this.authService = authService;
    }

    @PostMapping("/register")
    public ApiResponse<AuthService.AuthResult> register(@Valid @RequestBody RegisterRequest request) {
        return success(authService.register(request.username(), request.password()));
    }

    @PostMapping("/login")
    public ApiResponse<AuthService.AuthResult> login(@Valid @RequestBody LoginRequest request) {
        return success(authService.login(request.username(), request.password()));
    }

    private ApiResponse<AuthService.AuthResult> success(AuthService.AuthResult result) {
        return new ApiResponse<>("SUCCESS", "成功", result);
    }
}
