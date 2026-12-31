package com.urbancart.common.util;

import org.junit.jupiter.api.Test;

import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;

import static org.assertj.core.api.Assertions.assertThat;

class HashingTest {

    @Test
    void sha256MatchesKnownVector() {
        // FIPS 180-2 test vector for "abc"
        assertThat(Hashing.sha256Hex("abc"))
                .isEqualTo("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad");
    }

    @Test
    void sha256MatchesKnownEmptyStringVector() {
        assertThat(Hashing.sha256Hex(""))
                .isEqualTo("e3b0c44298fc1c149afbf4c8996fb92427ae41e4649b934ca495991b7852b855");
    }

    @Test
    void sha256HashesUtf8Bytes() {
        assertThat(Hashing.sha256Hex("héllo")).isEqualTo(Hashing.sha256Hex("héllo"));
        assertThat(Hashing.sha256Hex("héllo")).hasSize(64).isNotEqualTo(Hashing.sha256Hex("hello"));
    }

    @Test
    void hmacSha256MatchesKnownVector() {
        // RFC 4231-style sanity vector
        assertThat(Hashing.hmacSha256Hex("key", "The quick brown fox jumps over the lazy dog"))
                .isEqualTo("f7bc83f430538424b13298e6aa6fb143ef4d59a14946175997479dbc2d1a3cd8");
    }

    @Test
    void hmacSha256DependsOnSecret() {
        String a = Hashing.hmacSha256Hex("secret-a", "payload");
        String b = Hashing.hmacSha256Hex("secret-b", "payload");

        assertThat(a).hasSize(64).isNotEqualTo(b);
    }

    @Test
    void constantTimeEqualsHandlesNullsAndMismatches() {
        assertThat(Hashing.constantTimeEquals(null, "x")).isFalse();
        assertThat(Hashing.constantTimeEquals("x", null)).isFalse();
        assertThat(Hashing.constantTimeEquals(null, null)).isFalse();
        assertThat(Hashing.constantTimeEquals("abc", "abc")).isTrue();
        assertThat(Hashing.constantTimeEquals("abc", "abd")).isFalse();
        assertThat(Hashing.constantTimeEquals("abc", "abcd")).isFalse();
        assertThat(Hashing.constantTimeEquals("", "")).isTrue();
    }

    @Test
    void randomTokenIsUrlSafeAndDecodesToRequestedByteLength() {
        String token = Hashing.randomToken(32);

        assertThat(token).doesNotContain("+", "/", "=");
        byte[] decoded = Base64.getUrlDecoder().decode(token);
        assertThat(decoded).hasSize(32);
    }

    @Test
    void randomTokensAreDistinct() {
        Set<String> tokens = new HashSet<>();
        for (int i = 0; i < 100; i++) {
            tokens.add(Hashing.randomToken(24));
        }
        assertThat(tokens).hasSize(100);
    }
}
