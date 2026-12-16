package com.preber.erpsales.global.security;

import com.preber.erpsales.salesorder.domain.Actor;

/**
 * 로그인 사용자 (액세스 토큰 클레임)
 * userId = sub, name = name, role = role, warehouseId = warehouseId (본사 역할은 클레임이 없어 null)
 * 컨트롤러가 Jwt에서 만들어 서비스로 넘긴다.
 */
public record SalesUser(
        Long userId,
        String name,
        String role,
        Long warehouseId
) {

    // 발주 헤더와 이력에 남길 실행자 스냅샷
    public Actor toActor() {
        return new Actor(userId, name, role);
    }
}
