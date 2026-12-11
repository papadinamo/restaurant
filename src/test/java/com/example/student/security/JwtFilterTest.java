package com.example.student.security;

import jakarta.servlet.FilterChain;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.security.core.userdetails.User;
import org.springframework.security.core.userdetails.UserDetails;
import org.springframework.security.core.userdetails.UserDetailsService;

import java.util.List;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.anyString;
import static org.mockito.Mockito.never;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.verifyNoInteractions;
import static org.mockito.Mockito.when;

@ExtendWith(MockitoExtension.class)
@DisplayName("JwtFilter: проверка заголовка Authorization")
class JwtFilterTest {

    @Mock
    private UserDetailsService userDetailsService;

    @Mock
    private JwtService jwtService;

    @Mock
    private FilterChain filterChain;

    private JwtFilter filter;

    @BeforeEach
    void setUp() {
        filter = new JwtFilter(userDetailsService, jwtService);
        SecurityContextHolder.clearContext();
    }

    @AfterEach
    void tearDown() {
        SecurityContextHolder.clearContext();
    }

    private UserDetails user() {
        return User.withUsername("admin@example.com").password("x").authorities("ROLE_ADMIN").build();
    }

    @Test
    @DisplayName("Без заголовка запрос идёт дальше без аутентификации")
    void noHeader_passesThrough() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(jwtService);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Заголовок не Bearer игнорируется")
    void nonBearerHeader_ignored() throws Exception {
        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        request.addHeader("Authorization", "Basic YWRtaW46YWRtaW4=");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        verifyNoInteractions(jwtService);
    }

    @Test
    @DisplayName("Валидный токен -> пользователь аутентифицирован")
    void validToken_setsAuthentication() throws Exception {
        UserDetails user = user();
        when(jwtService.extractUsername("good-token")).thenReturn("admin@example.com");
        when(userDetailsService.loadUserByUsername("admin@example.com")).thenReturn(user);
        when(jwtService.validateToken("good-token", user)).thenReturn(true);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        request.addHeader("Authorization", "Bearer good-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNotNull();
        assertThat(SecurityContextHolder.getContext().getAuthentication().getName()).isEqualTo("admin@example.com");
    }

    @Test
    @DisplayName("Токен не прошёл проверку -> аутентификации нет, запрос идёт дальше")
    void invalidToken_noAuthentication() throws Exception {
        UserDetails user = user();
        when(jwtService.extractUsername("bad-token")).thenReturn("admin@example.com");
        when(userDetailsService.loadUserByUsername("admin@example.com")).thenReturn(user);
        when(jwtService.validateToken("bad-token", user)).thenReturn(false);

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        request.addHeader("Authorization", "Bearer bad-token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(filterChain).doFilter(request, response);
        assertThat(SecurityContextHolder.getContext().getAuthentication()).isNull();
    }

    @Test
    @DisplayName("Уже аутентифицирован -> пользователь повторно не загружается")
    void alreadyAuthenticated_skipsLoading() throws Exception {
        SecurityContextHolder.getContext().setAuthentication(
                new UsernamePasswordAuthenticationToken("someone", null, List.of()));
        when(jwtService.extractUsername("token")).thenReturn("admin@example.com");

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        request.addHeader("Authorization", "Bearer token");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        verify(userDetailsService, never()).loadUserByUsername(anyString());
        verify(filterChain).doFilter(request, response);
    }

    @Test
    @DisplayName("Ошибка разбора токена на /api/ -> 401 с JSON")
    void brokenToken_onApi_returns401() throws Exception {
        when(jwtService.extractUsername("broken")).thenThrow(new RuntimeException("boom"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/api/v1/student");
        request.addHeader("Authorization", "Bearer broken");
        MockHttpServletResponse response = new MockHttpServletResponse();

        filter.doFilter(request, response, filterChain);

        assertThat(response.getStatus()).isEqualTo(401);
        assertThat(response.getContentType()).startsWith("application/json");
        assertThat(response.getContentAsString()).contains("Invalid or expired session");
        verify(filterChain, never()).doFilter(any(), any());
    }

    @Test
    @DisplayName("Ошибка разбора токена вне /api/ -> исключение пробрасывается")
    void brokenToken_outsideApi_rethrows() {
        when(jwtService.extractUsername("broken")).thenThrow(new RuntimeException("boom"));

        MockHttpServletRequest request = new MockHttpServletRequest("GET", "/other");
        request.addHeader("Authorization", "Bearer broken");
        MockHttpServletResponse response = new MockHttpServletResponse();

        assertThatThrownBy(() -> filter.doFilter(request, response, filterChain))
                .isInstanceOf(RuntimeException.class)
                .hasMessage("boom");
    }
}
