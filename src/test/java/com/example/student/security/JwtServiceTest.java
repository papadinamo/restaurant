package com.example.student.security;

import com.example.student.model.Role;
import io.jsonwebtoken.ExpiredJwtException;
import io.jsonwebtoken.JwtException;
import io.jsonwebtoken.Jwts;
import io.jsonwebtoken.security.Keys;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;

import java.util.Date;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

@DisplayName("JwtService: выпуск и проверка JWT-токенов")
class JwtServiceTest {

    // Тестовый ключ для формирования просроченного токена
    private static final String SECRET =
            "modernprogrammingtechnologiesisinterestingandusefullstudentsloveitreadwritecodeenjoyaprogrammerslifeletusnotgetboredwithrestap";

    private final JwtService jwtService = new JwtService(SECRET);

    private UserDetails userDetails(String username) {
        return User.withUsername(username).password("x").authorities("ROLE_ADMIN").build();
    }

    @Test
    @DisplayName("Из токена достаётся email пользователя")
    void generateToken_containsUsername() {
        String token = jwtService.generateToken("admin@example.com", Set.of(Role.ADMIN));

        assertThat(token).isNotBlank();
        assertThat(jwtService.extractUsername(token)).isEqualTo("admin@example.com");
    }

    @Test
    @DisplayName("Из токена достаются роли")
    void generateToken_containsRoles() {
        String token = jwtService.generateToken("admin@example.com", Set.of(Role.ADMIN, Role.TEACHER));

        assertThat(jwtService.extractRoles(token)).containsExactlyInAnyOrder(Role.ADMIN, Role.TEACHER);
    }

    @Test
    @DisplayName("Токен валиден для своего пользователя")
    void validateToken_sameUser_true() {
        String token = jwtService.generateToken("admin@example.com", Set.of(Role.ADMIN));

        assertThat(jwtService.validateToken(token, userDetails("admin@example.com"))).isTrue();
    }

    @Test
    @DisplayName("Токен не валиден для другого пользователя")
    void validateToken_otherUser_false() {
        String token = jwtService.generateToken("admin@example.com", Set.of(Role.ADMIN));

        assertThat(jwtService.validateToken(token, userDetails("teacher@example.com"))).isFalse();
    }

    @Test
    @DisplayName("Подделанная подпись -> JwtException")
    void tamperedSignature_throws() {
        String token = jwtService.generateToken("admin@example.com", Set.of(Role.ADMIN));
        String tampered = token.substring(0, token.lastIndexOf('.') + 1) + "invalidsignature";

        assertThatThrownBy(() -> jwtService.extractUsername(tampered))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("Мусор вместо токена -> JwtException")
    void garbageToken_throws() {
        assertThatThrownBy(() -> jwtService.extractUsername("not-a-jwt"))
                .isInstanceOf(JwtException.class);
    }

    @Test
    @DisplayName("Просроченный токен -> ExpiredJwtException")
    void expiredToken_throws() {
        String expired = Jwts.builder()
                .subject("admin@example.com")
                .issuedAt(new Date(System.currentTimeMillis() - 120_000))
                .expiration(new Date(System.currentTimeMillis() - 60_000))
                .signWith(Keys.hmacShaKeyFor(SECRET.getBytes()))
                .compact();

        assertThatThrownBy(() -> jwtService.validateToken(expired, userDetails("admin@example.com")))
                .isInstanceOf(ExpiredJwtException.class);
    }
}
