package com.preber.erpsales.global.config;

import feign.RequestInterceptor;
import jakarta.servlet.http.HttpServletRequest;
import org.springframework.cloud.openfeign.EnableFeignClients;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.http.HttpHeaders;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/**
 * 다른 서비스 호출용 OpenFeign 설정
 *
 * 팀 규칙: 서비스 간 요청도 받은 Authorization 헤더를 그대로 넘기고, 받는 서비스가 공통 모듈로 직접 검증
 * 현재 요청 스레드에서 헤더를 꺼내므로 Feign 호출을 다른 스레드로 넘기면 헤더가 빠진다.
 */
@Configuration
@EnableFeignClients(basePackages = "com.preber.erpsales")
public class FeignConfig {

    @Bean
    RequestInterceptor forwardAuthorizationHeader() {
        return template -> {
            if (!(RequestContextHolder.getRequestAttributes() instanceof ServletRequestAttributes attributes)) {
                return;
            }
            HttpServletRequest request = attributes.getRequest();
            String authorization = request.getHeader(HttpHeaders.AUTHORIZATION);
            if (authorization != null) {
                template.header(HttpHeaders.AUTHORIZATION, authorization);
            }
        };
    }
}
