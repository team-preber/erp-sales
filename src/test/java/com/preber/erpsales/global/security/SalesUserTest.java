package com.preber.erpsales.global.security;

import static org.assertj.core.api.Assertions.assertThat;

import com.preber.erpsales.salesorder.domain.Actor;
import java.time.Instant;
import org.junit.jupiter.api.DisplayName;
import org.junit.jupiter.api.Test;
import org.springframework.security.oauth2.jwt.Jwt;

class SalesUserTest {

    private static Jwt.Builder jwt() {
        return Jwt.withTokenValue("token")
                .header("alg", "RS256")
                .subject("20")
                .claim("name", "이지점")
                .claim("role", "BRANCH_STAFF")
                .issuedAt(Instant.parse("2026-12-14T01:00:00Z"))
                .expiresAt(Instant.parse("2026-12-14T01:05:00Z"));
    }

    @Test
    @DisplayName("sub, name, role, warehouseId 클레임으로 로그인 사용자를 만든다")
    void readsClaims() {
        SalesUser user = SalesUser.from(jwt().claim("warehouseId", 102L).build());

        assertThat(user).isEqualTo(new SalesUser(20L, "이지점", "BRANCH_STAFF", 102L));
        assertThat(user.toActor()).isEqualTo(new Actor(20L, "이지점", "BRANCH_STAFF"));
    }

    @Test
    @DisplayName("본사 역할처럼 warehouseId 클레임이 없으면 null")
    void allowsMissingWarehouse() {
        SalesUser user = SalesUser.from(jwt().build());

        assertThat(user.warehouseId()).isNull();
    }

    @Test
    @DisplayName("warehouseId 클레임이 숫자가 아니면 null")
    void ignoresNonNumericWarehouse() {
        SalesUser user = SalesUser.from(jwt().claim("warehouseId", "abc").build());

        assertThat(user.warehouseId()).isNull();
    }
}
