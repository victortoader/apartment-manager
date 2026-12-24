package com.apartmentmanager;

import com.apartmentmanager.model.Role;
import com.apartmentmanager.security.JwtUtil;
import org.junit.jupiter.api.Test;

import java.util.Base64;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class JwtSecretTest {

    private static final long DAY_MS = 86_400_000L;

    @Test
    void aBase64KeyOfAtLeast32BytesWorks() {
        String secret = Base64.getEncoder().encodeToString(new byte[32]);
        JwtUtil jwtUtil = new JwtUtil(secret, DAY_MS);

        String token = jwtUtil.generateToken("owner", Role.OWNER);

        assertThat(jwtUtil.getUsernameFromToken(token)).isEqualTo("owner");
    }

    @Test
    void aTooShortKeyFailsClearly() {
        String secret = Base64.getEncoder().encodeToString(new byte[16]);

        assertThatThrownBy(() -> new JwtUtil(secret, DAY_MS))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET")
                .hasMessageContaining("32 bytes");
    }

    @Test
    void aKeyThatIsNotBase64FailsClearly() {
        assertThatThrownBy(() -> new JwtUtil("not base64 at all!!", DAY_MS))
                .isInstanceOf(IllegalStateException.class)
                .hasMessageContaining("JWT_SECRET");
    }
}
