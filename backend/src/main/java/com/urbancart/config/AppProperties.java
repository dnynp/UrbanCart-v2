package com.urbancart.config;

import lombok.Getter;
import lombok.Setter;
import org.springframework.boot.context.properties.ConfigurationProperties;

import java.math.BigDecimal;
import java.time.Duration;
import java.util.Arrays;
import java.util.List;

@Getter
@Setter
@ConfigurationProperties(prefix = "app")
public class AppProperties {

    private String frontendUrls = "http://localhost:5173";
    private final Jwt jwt = new Jwt();
    private final Security security = new Security();
    private final Cors cors = new Cors();
    private final Admin admin = new Admin();
    private final Seed seed = new Seed();
    private final Commerce commerce = new Commerce();
    private final Payment payment = new Payment();
    private final PasswordReset passwordReset = new PasswordReset();

    public List<String> allowedOrigins() {
        return Arrays.stream(cors.getAllowedOrigins().split(","))
                .map(String::trim)
                .filter(value -> !value.isBlank())
                .toList();
    }

    @Getter
    @Setter
    public static class Jwt {
        private String secret = "";
        private Duration accessTokenTtl = Duration.ofMinutes(15);
        private Duration refreshTokenTtl = Duration.ofDays(7);
        private String issuer = "urbancart";
    }

    @Getter
    @Setter
    public static class Security {
        private int loginMaxAttempts = 5;
        private Duration loginWindow = Duration.ofMinutes(15);
        private int bcryptStrength = 12;
    }

    @Getter
    @Setter
    public static class Cors {
        private String allowedOrigins = "http://localhost:5173";
    }

    @Getter
    @Setter
    public static class Admin {
        private String email = "";
        private String password = "";
        private String name = "UrbanCart Admin";
    }

    @Getter
    @Setter
    public static class Seed {
        private boolean catalog = true;
    }

    @Getter
    @Setter
    public static class Commerce {
        private String currency = "USD";
        private BigDecimal freeShippingThreshold = new BigDecimal("200");
        private BigDecimal standardShipping = new BigDecimal("12");
        private BigDecimal expressShipping = new BigDecimal("24");
        private int lowStockThreshold = 5;
    private BigDecimal taxRate = new BigDecimal("0.08");
        private int maxLineQuantity = 10;
    }

    @Getter
    @Setter
    public static class Payment {
        private String provider = "razorpay";
        private String currency = "USD";
        private final Sandbox sandbox = new Sandbox();

        @Getter
        @Setter
        public static class Sandbox {
            private String keyId = "vy_sandbox_key";
            private String keySecret = "";
            private String webhookSecret = "";
        }
    }

    @Getter
    @Setter
    public static class PasswordReset {
        private Duration ttl = Duration.ofMinutes(30);
        private boolean exposeToken = false;
    }
}
