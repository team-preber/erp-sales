package com.preber.erpsales.global.feign;

import java.lang.reflect.Proxy;
import org.springframework.cloud.openfeign.FallbackFactory;

/**
 * 대체 응답을 만들지 않고 원래 예외를 그대로 다시 던지는 폴백
 * 폴백이 없으면 모든 예외가 NoFallbackAvailableException으로 감싸져 404, 409를 구분하는 기존 처리가 동작하지 않는다.
 * Feign 클라이언트마다 하위 클래스를 만들어 fallbackFactory로 지정한다.
 */
public abstract class RethrowingFallbackFactory<T> implements FallbackFactory<T> {

    private final Class<T> clientType;

    protected RethrowingFallbackFactory(Class<T> clientType) {
        this.clientType = clientType;
    }

    @Override
    public T create(Throwable cause) {
        Object fallback = Proxy.newProxyInstance(clientType.getClassLoader(), new Class<?>[] {clientType},
                (proxy, method, args) -> switch (method.getName()) {
                    case "equals" -> proxy == args[0];
                    case "hashCode" -> System.identityHashCode(proxy);
                    case "toString" -> clientType.getSimpleName() + " 폴백";
                    default -> throw rethrowable(cause);
                });
        return clientType.cast(fallback);
    }

    private static RuntimeException rethrowable(Throwable cause) {
        if (cause instanceof RuntimeException runtimeException) {
            return runtimeException;
        }
        return new IllegalStateException(cause);
    }
}
