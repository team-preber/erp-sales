package com.preber.erpsales.global.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * 본사 조회 권한(처리 대기 발주 DA-02): ADMIN, HQ_MANAGER, HQ_STAFF (지점 역할은 403)
 * 역할 권한은 공통 보안 설정이 role 클레임에 ROLE_ 접두사를 붙여 만든다.
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@PreAuthorize("hasAnyRole('ADMIN', 'HQ_MANAGER', 'HQ_STAFF')")
public @interface HqRoles {
}
