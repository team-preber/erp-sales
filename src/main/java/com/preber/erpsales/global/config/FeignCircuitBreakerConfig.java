package com.preber.erpsales.global.config;

import io.github.resilience4j.circuitbreaker.CircuitBreakerRegistry;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JCircuitBreakerFactory;
import org.springframework.cloud.circuitbreaker.resilience4j.Resilience4JConfigBuilder;
import org.springframework.cloud.client.circuitbreaker.Customizer;
import org.springframework.cloud.openfeign.CircuitBreakerNameResolver;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

/**
 * Feign 서킷 브레이커 설정
 * 차단 기준 값은 application.yaml의 resilience4j.circuitbreaker.configs.default에 둔다.
 */
@Configuration
public class FeignCircuitBreakerConfig {

    // 기본값은 메서드마다 회로를 따로 만든다. 드물게 부르는 메서드도 함께 차단되도록 클라이언트(contextId) 단위로 묶는다.
    @Bean
    CircuitBreakerNameResolver circuitBreakerNameResolver() {
        return (feignClientName, target, method) -> feignClientName;
    }

    // 이 연결이 없으면 application.yaml 값 대신 라이브러리 기본값이 쓰인다.
    @Bean
    Customizer<Resilience4JCircuitBreakerFactory> defaultCircuitBreakerConfig(CircuitBreakerRegistry registry) {
        return factory -> factory.configureDefault(id -> new Resilience4JConfigBuilder(id)
                .circuitBreakerConfig(registry.getDefaultConfig())
                .build());
    }
}
