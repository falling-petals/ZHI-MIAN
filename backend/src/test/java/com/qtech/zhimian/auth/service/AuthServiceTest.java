package com.qtech.zhimian.auth.service;

import com.qtech.zhimian.auth.entity.User;
import com.qtech.zhimian.auth.mapper.UserMapper;
import com.qtech.zhimian.auth.security.JwtService;
import com.qtech.zhimian.common.exception.BusinessException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.ArgumentCaptor;
import org.mockito.InjectMocks;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.BDDMockito.given;
import static org.mockito.Mockito.verify;

@ExtendWith(MockitoExtension.class)
class AuthServiceTest {

    @Mock
    private UserMapper userMapper;

    @Mock
    private JwtService jwtService;

    @InjectMocks
    private AuthService authService;

    @Test
    void registerStoresBcryptHashAndReturnsJwt() {
        given(userMapper.selectOne(any())).willReturn(null);
        given(userMapper.insert(any(User.class))).willAnswer(invocation -> {
            invocation.getArgument(0, User.class).setId(7L);
            return 1;
        });
        given(jwtService.createToken(7L, "alice")).willReturn("jwt-token");

        AuthService.AuthResult result = authService.register("alice", "Password123");

        ArgumentCaptor<User> userCaptor = ArgumentCaptor.forClass(User.class);
        verify(userMapper).insert(userCaptor.capture());
        User savedUser = userCaptor.getValue();
        assertEquals("alice", savedUser.getUsername());
        assertNotEquals("Password123", savedUser.getPasswordHash());
        assertTrue(new BCryptPasswordEncoder().matches("Password123", savedUser.getPasswordHash()));
        assertEquals(new AuthService.AuthResult("jwt-token", "alice"), result);
    }

    @Test
    void registerRejectsExistingUsername() {
        User existing = new User();
        existing.setUsername("alice");
        given(userMapper.selectOne(any())).willReturn(existing);

        BusinessException exception = assertThrows(BusinessException.class,
                () -> authService.register("alice", "Password123"));

        assertEquals("USERNAME_EXISTS", exception.getCode());
    }

    @Test
    void registerRejectsUsernameWhenInsertRacesWithAnotherRequest() {
        given(userMapper.selectOne(any())).willReturn(null);
        given(userMapper.insert(any(User.class))).willThrow(new DuplicateKeyException("Duplicate entry"));

        BusinessException exception = assertThrows(BusinessException.class,
                () -> authService.register("alice", "Password123"));

        assertEquals("USERNAME_EXISTS", exception.getCode());
    }

    @Test
    void loginVerifiesPasswordAndReturnsJwt() {
        User user = new User();
        user.setId(7L);
        user.setUsername("alice");
        user.setPasswordHash(new BCryptPasswordEncoder().encode("Password123"));
        given(userMapper.selectOne(any())).willReturn(user);
        given(jwtService.createToken(7L, "alice")).willReturn("jwt-token");

        AuthService.AuthResult result = authService.login("alice", "Password123");

        assertEquals(new AuthService.AuthResult("jwt-token", "alice"), result);
        verify(jwtService).createToken(eq(7L), eq("alice"));
    }
}
