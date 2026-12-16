package com.preber.erpsales.global.security;

import com.preber.erpsales.salesorder.domain.Actor;
import org.springframework.security.oauth2.jwt.Jwt;

/**
 * 로그인 사용자 (액세스 토큰 클레임)
 * userId = sub, name = name, role = role, warehouseId = warehouseId (본사 역할은 클레임이 없어 null)
 * 컨트롤러가 @AuthenticationPrincipal Jwt에서 만들어 서비스로 넘긴다.
 */
public record SalesUser(
        Long userId,
        String name,
        String role,
        Long warehouseId
) {

    private static final String NAME_CLAIM = "name";
    private static final String ROLE_CLAIM = "role";
    private static final String WAREHOUSE_ID_CLAIM = "warehouseId";

    public static SalesUser from(Jwt jwt) {
        return new SalesUser(
                Long.valueOf(jwt.getSubject()),
                jwt.getClaimAsString(NAME_CLAIM),
                jwt.getClaimAsString(ROLE_CLAIM),
                parseLong(jwt.getClaimAsString(WAREHOUSE_ID_CLAIM)));
    }

    // 발주 헤더와 이력에 남길 실행자 스냅샷
    public Actor toActor() {
        return new Actor(userId, name, role);
    }

    public boolean hasRole(String expected) {
        return expected.equals(role);
    }

    // 소속 창고 클레임이 없거나 숫자가 아니면 null. 소속 창고가 필요한 쪽이 실패로 처리한다.
    private static Long parseLong(String value) {
        if (value == null) {
            return null;
        }
        try {
            return Long.valueOf(value);
        } catch (NumberFormatException exception) {
            return null;
        }
    }
}
