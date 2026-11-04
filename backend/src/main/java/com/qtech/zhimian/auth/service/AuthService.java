package com.qtech.zhimian.auth.service;

import com.baomidou.mybatisplus.core.toolkit.Wrappers;
import com.qtech.zhimian.auth.entity.User;
import com.qtech.zhimian.auth.mapper.UserMapper;
import com.qtech.zhimian.auth.security.JwtService;
import com.qtech.zhimian.common.exception.BusinessException;
import org.springframework.dao.DuplicateKeyException;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;
import org.springframework.stereotype.Service;

@Service
public class AuthService {

    private final UserMapper userMapper;
    private final JwtService jwtService;
    private final BCryptPasswordEncoder passwordEncoder = new BCryptPasswordEncoder();

    public AuthService(UserMapper userMapper, JwtService jwtService) {
        this.userMapper = userMapper;
        this.jwtService = jwtService;
    }

    public AuthResult register(String username, String password) {
        if (findByUsername(username) != null) {
            throw new BusinessException("USERNAME_EXISTS", "用户名已存在");
        }
        User user = new User();
        user.setUsername(username);
        user.setPasswordHash(passwordEncoder.encode(password));
        try {
            userMapper.insert(user);
        } catch (DuplicateKeyException exception) {
            throw new BusinessException("USERNAME_EXISTS", "用户名已存在");
        }
        return new AuthResult(jwtService.createToken(user.getId(), user.getUsername()), user.getUsername());
    }

    public AuthResult login(String username, String password) {
        User user = findByUsername(username);
        if (user == null || !passwordEncoder.matches(password, user.getPasswordHash())) {
            throw new BusinessException("INVALID_CREDENTIALS", "用户名或密码错误");
        }
        return new AuthResult(jwtService.createToken(user.getId(), user.getUsername()), user.getUsername());
    }

    private User findByUsername(String username) {
        return userMapper.selectOne(Wrappers.<User>lambdaQuery().eq(User::getUsername, username));
    }

    public record AuthResult(String token, String username) {
    }
}
