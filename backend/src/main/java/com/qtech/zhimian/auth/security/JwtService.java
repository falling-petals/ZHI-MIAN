package com.qtech.zhimian.auth.security;

import io.jsonwebtoken.Claims;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import java.nio.charset.StandardCharsets;
import java.security.SecureRandom;
import java.util.Date;
import javax.crypto.SecretKey;
import org.springframework.core.env.Environment;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.stereotype.Service;

@Service
public class JwtService {

    private static final long EXPIRATION_MILLIS = 24 * 60 * 60 * 1000L;
    private final SecretKey signingKey;

    @Autowired
    public JwtService(Environment environment) {
        String configuredSecret = environment.getProperty("ZHIMIAN_JWT_SECRET", "");
        this.signingKey = configuredSecret.isBlank()
                ? localDevelopmentKey(environment)
                : Keys.hmacShaKeyFor(configuredSecret.getBytes(StandardCharsets.UTF_8));
    }

    JwtService(String secret) {
        this.signingKey = Keys.hmacShaKeyFor(secret.getBytes(StandardCharsets.UTF_8));
    }

    public String createToken(Long userId, String username) {
        Date now = new Date();
        return Jwts.builder()
                .claim("userId", userId)
                .claim("username", username)
                .issuedAt(now)
                .expiration(new Date(now.getTime() + EXPIRATION_MILLIS))
                .signWith(signingKey, Jwts.SIG.HS256)
                .compact();
    }

    public CurrentUser parseToken(String token) {
        Claims claims = Jwts.parser().verifyWith(signingKey).build()
                .parseSignedClaims(token).getPayload();
        Long userId = claims.get("userId", Long.class);
        String username = claims.get("username", String.class);
        if (userId == null || username == null || username.isBlank()) {
            throw new IllegalArgumentException("JWT 缺少用户信息");
        }
        return new CurrentUser(userId, username);
    }

    private SecretKey localDevelopmentKey(Environment environment) {
        String[] activeProfiles = environment.getActiveProfiles();
        if (activeProfiles.length == 0) {
            throw new IllegalStateException("非本地或测试环境必须配置 ZHIMIAN_JWT_SECRET");
        }
        for (String profile : activeProfiles) {
            if (!"local".equals(profile) && !"test".equals(profile)) {
                throw new IllegalStateException("非本地或测试环境必须配置 ZHIMIAN_JWT_SECRET");
            }
        }
        byte[] key = new byte[32];
        new SecureRandom().nextBytes(key);
        return Keys.hmacShaKeyFor(key);
    }
}
