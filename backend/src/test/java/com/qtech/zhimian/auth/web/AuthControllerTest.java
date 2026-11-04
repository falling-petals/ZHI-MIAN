package com.qtech.zhimian.auth.web;

import com.qtech.zhimian.auth.service.AuthService;
import com.qtech.zhimian.auth.security.JwtService;
import com.qtech.zhimian.auth.mapper.UserMapper;
import com.qtech.zhimian.resume.mapper.ResumeMapper;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.util.Date;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.boot.test.autoconfigure.web.servlet.AutoConfigureMockMvc;
import org.springframework.boot.test.context.SpringBootTest;
import org.springframework.http.MediaType;
import org.springframework.test.context.bean.override.mockito.MockitoBean;
import org.springframework.test.context.TestPropertySource;
import org.springframework.test.context.ActiveProfiles;
import org.springframework.test.web.servlet.MockMvc;

import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.BDDMockito.given;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.get;
import static org.springframework.test.web.servlet.request.MockMvcRequestBuilders.post;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.jsonPath;
import static org.springframework.test.web.servlet.result.MockMvcResultMatchers.status;

@SpringBootTest
@ActiveProfiles("test")
@AutoConfigureMockMvc
@TestPropertySource(properties = "ZHIMIAN_JWT_SECRET=test-only-jwt-secret-with-at-least-32-bytes")
class AuthControllerTest {

    @Autowired
    private MockMvc mvc;

    @Autowired
    private JwtService jwtService;

    @MockitoBean
    private AuthService authService;

    @MockitoBean
    private UserMapper userMapper;

    @MockitoBean
    private ResumeMapper resumeMapper;

    @Test
    void unauthenticatedResumeEndpointReturns401() throws Exception {
        mvc.perform(get("/api/resumes"))
                .andExpect(status().isUnauthorized());
    }

    @Test
    void registrationAndLoginReturnJwt() throws Exception {
        given(authService.register(anyString(), anyString())).willReturn(new AuthService.AuthResult("register-token", "alice"));
        given(authService.login(anyString(), anyString())).willReturn(new AuthService.AuthResult("login-token", "alice"));

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("register-token"))
                .andExpect(jsonPath("$.data.username").value("alice"));

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"Password123\"}"))
                .andExpect(status().isOk())
                .andExpect(jsonPath("$.data.token").value("login-token"))
                .andExpect(jsonPath("$.data.username").value("alice"));
    }

    @Test
    void registrationRejectsPasswordLongerThan72Utf8Bytes() throws Exception {
        String password = "密".repeat(25);

        mvc.perform(post("/api/auth/register")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void loginRejectsPasswordLongerThan72Utf8Bytes() throws Exception {
        String password = "密".repeat(25);

        mvc.perform(post("/api/auth/login")
                        .contentType(MediaType.APPLICATION_JSON)
                        .content("{\"username\":\"alice\",\"password\":\"" + password + "\"}"))
                .andExpect(status().isBadRequest())
                .andExpect(jsonPath("$.code").value("VALIDATION_ERROR"));
    }

    @Test
    void validJwtCanAccessProtectedResumeEndpoint() throws Exception {
        mvc.perform(get("/api/resumes").header("Authorization", "Bearer " + jwtService.createToken(7L, "alice")))
                .andExpect(status().isOk());
    }

    @Test
    void invalidOrExpiredJwtReturns401() throws Exception {
        String expiredToken = Jwts.builder()
                .claim("userId", 7L)
                .claim("username", "alice")
                .expiration(new Date(System.currentTimeMillis() - 1_000))
                .signWith(Keys.hmacShaKeyFor("test-only-jwt-secret-with-at-least-32-bytes".getBytes(StandardCharsets.UTF_8)),
                        Jwts.SIG.HS256)
                .compact();

        mvc.perform(get("/api/resumes").header("Authorization", "Bearer invalid"))
                .andExpect(status().isUnauthorized());
        mvc.perform(get("/api/resumes").header("Authorization", "Bearer " + expiredToken))
                .andExpect(status().isUnauthorized());
    }

}
