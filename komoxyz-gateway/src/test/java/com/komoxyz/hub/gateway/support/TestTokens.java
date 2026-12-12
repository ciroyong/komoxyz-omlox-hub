package com.komoxyz.hub.gateway.support;

import com.nimbusds.jose.jwk.JWKSet;
import com.nimbusds.jose.jwk.RSAKey;
import com.nimbusds.jose.jwk.source.ImmutableJWKSet;

import org.springframework.core.io.ClassPathResource;
import org.springframework.security.converter.RsaKeyConverters;
import org.springframework.security.oauth2.jose.jws.SignatureAlgorithm;
import org.springframework.security.oauth2.jwt.JwsHeader;
import org.springframework.security.oauth2.jwt.JwtClaimsSet;
import org.springframework.security.oauth2.jwt.JwtEncoderParameters;
import org.springframework.security.oauth2.jwt.NimbusJwtEncoder;

import java.io.InputStream;
import java.security.KeyFactory;
import java.security.interfaces.RSAPrivateKey;
import java.security.interfaces.RSAPublicKey;
import java.security.spec.PKCS8EncodedKeySpec;
import java.time.Instant;
import java.util.List;

/**
 * 单测与联调用的 token 工厂。
 *
 * <p>密钥是 {@code src/test/resources/jwt/} 下的固定测试密钥对，<b>仅用于测试</b>：
 * 对应公钥通过 {@code komoxyz.gateway.security.public-key-location} 喂给网关验签。
 * 生产必须换成 OpenID Provider 的 JWKS。
 */
public final class TestTokens {

    private static final String DEFAULT_TENANT = "acme";

    private static final NimbusJwtEncoder ENCODER;

    static {
        ENCODER = buildEncoder();
    }

    private TestTokens() {
    }

    /** 默认身份：tenant=acme，roles=[viewer]。 */
    public static String bearer(String subject) {
        return "Bearer " + token(subject, DEFAULT_TENANT, List.of("viewer"));
    }

    public static String token(String subject, String tenant, List<String> roles) {
        JwtClaimsSet.Builder claims = JwtClaimsSet.builder()
                .subject(subject)
                .issuedAt(Instant.now())
                .expiresAt(Instant.now().plusSeconds(600));
        if (tenant != null) {
            claims.claim("tenant", tenant);
        }
        if (roles != null) {
            claims.claim("roles", roles);
        }
        JwsHeader headers = JwsHeader.with(SignatureAlgorithm.RS256).build();
        return ENCODER.encode(JwtEncoderParameters.from(headers, claims.build())).getTokenValue();
    }

    private static NimbusJwtEncoder buildEncoder() {
        try {
            RSAPrivateKey privateKey = loadPrivateKey();
            RSAPublicKey publicKey = loadPublicKey();
            RSAKey jwk = new RSAKey.Builder(publicKey).privateKey(privateKey).keyID("komoxyz-test").build();
            return new NimbusJwtEncoder(new ImmutableJWKSet<>(new JWKSet(jwk)));
        } catch (Exception e) {
            throw new IllegalStateException("cannot load test JWT key pair", e);
        }
    }

    private static RSAPrivateKey loadPrivateKey() throws Exception {
        try (InputStream in = new ClassPathResource("jwt/test-private.pem").getInputStream()) {
            byte[] der = decode(in.readAllBytes());
            return (RSAPrivateKey) KeyFactory.getInstance("RSA")
                    .generatePrivate(new PKCS8EncodedKeySpec(der));
        }
    }

    private static RSAPublicKey loadPublicKey() throws Exception {
        try (InputStream in = new ClassPathResource("jwt/test-public.pem").getInputStream()) {
            return RsaKeyConverters.x509().convert(in);
        }
    }

    private static byte[] decode(byte[] pem) {
        String text = new String(pem, java.nio.charset.StandardCharsets.US_ASCII)
                .replaceAll("-----[A-Z ]+-----", "")
                .replaceAll("\\s", "");
        return java.util.Base64.getDecoder().decode(text);
    }
}
