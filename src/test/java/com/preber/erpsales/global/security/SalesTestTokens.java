package com.preber.erpsales.global.security;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;
import com.preber.erpcommon.security.testfixture.TestTokenFactory;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.security.GeneralSecurityException;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.security.spec.X509EncodedKeySpec;
import java.time.Instant;
import java.time.temporal.ChronoUnit;
import java.util.Base64;
import java.util.List;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

/**
 * 컨트롤러 테스트용 액세스 토큰
 * 공통 TestTokenFactory는 sub와 role만 넣어서, 같은 테스트 키쌍으로 name, warehouseId 클레임까지 넣은 토큰을 만든다.
 * issuer, audience는 TestTokenFactory와 같아 실제 보안 설정의 검증을 그대로 통과한다.
 */
public final class SalesTestTokens {

    private static final String PRIVATE_KEY = "erp-security-test/test-private.pem";
    private static final String PUBLIC_KEY = "erp-security-test/test-public.pem";
    private static final NimbusJwtEncoder ENCODER = createEncoder();

    private SalesTestTokens() {
    }

    public static String bearer(Long userId, String name, String role, Long warehouseId) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .issuer(TestTokenFactory.ISSUER)
                .audience(List.of(TestTokenFactory.AUDIENCE))
                .subject(String.valueOf(userId))
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plus(5, ChronoUnit.MINUTES))
                .claim("name", name)
                .claim("role", role);
        if (warehouseId != null) {
            claims.claim("warehouseId", warehouseId);
        }
        JwsHeader header = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return "Bearer " + ENCODER.encode(JwtEncoderParameters.from(header, claims.build())).getTokenValue();
    }

    private static NimbusJwtEncoder createEncoder() {
        try {
            KeyFactory keyFactory = KeyFactory.getInstance("RSA");
            RSAPrivateKey privateKey = (RSAPrivateKey) keyFactory.generatePrivate(
                    new PKCS8EncodedKeySpec(readPem(PRIVATE_KEY)));
            RSAPublicKey publicKey = (RSAPublicKey) keyFactory.generatePublic(
                    new X509EncodedKeySpec(readPem(PUBLIC_KEY)));
            RSAKey rsaKey = new RSAKey.Builder(publicKey).privateKey(privateKey).build();
            return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(rsaKey)));
        } catch (GeneralSecurityException exception) {
            throw new IllegalStateException("테스트 키를 읽을 수 없습니다", exception);
        }
    }

    private static byte[] readPem(String location) {
        try (InputStream in = SalesTestTokens.class.getClassLoader().getResourceAsStream(location)) {
            if (in == null) {
                throw new IllegalStateException("테스트 키 파일이 없습니다: " + location);
            }
            String pem = new String(in.readAllBytes(), StandardCharsets.US_ASCII)
                    .replaceAll("-----[A-Z ]+-----", "")
                    .replaceAll("\\s", "");
            return Base64.getDecoder().decode(pem);
        } catch (IOException exception) {
            throw new IllegalStateException("테스트 키 파일을 읽을 수 없습니다: " + location, exception);
        }
    }
}
