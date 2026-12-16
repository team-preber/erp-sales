package com.preber.erpsales.global.security;

import java.lang.annotation.Documented;
import java.lang.annotation.ElementType;
import java.lang.annotation.Retention;
import java.lang.annotation.RetentionPolicy;
import java.lang.annotation.Target;
import org.springframework.security.access.prepost.PreAuthorize;

/**
 * API 명세 권한 별칭 BRANCH: 지점 역할(BRANCH_MANAGER, BRANCH_STAFF)만 호출할 수 있다.
 * 역할 권한은 공통 보안 설정이 role 클레임에 ROLE_ 접두사를 붙여 만든다.
 */
@Documented
@Target({ElementType.METHOD, ElementType.TYPE})
@Retention(RetentionPolicy.RUNTIME)
@PreAuthorize("hasAnyRole('BRANCH_MANAGER', 'BRANCH_STAFF')")
public @interface BranchRoles {
}
