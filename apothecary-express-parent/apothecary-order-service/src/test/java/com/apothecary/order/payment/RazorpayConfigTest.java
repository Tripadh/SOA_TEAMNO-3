package com.apothecary.order.payment;

import com.apothecary.order.exception.PaymentGatewayException;
import com.fasterxml.jackson.databind.ObjectMapper;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.io.TempDir;
import org.springframework.boot.WebApplicationType;
import org.springframework.boot.builder.SpringApplicationBuilder;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.core.env.Environment;

import java.math.BigDecimal;
import java.nio.file.Files;
import java.nio.file.Path;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

class RazorpayConfigTest {

    @EnableConfigurationProperties
    static class TestConfig {
    }

    @Configuration
    static class DotEnvBootConfig {
        @org.springframework.context.annotation.Bean
        ObjectMapper objectMapper() {
            return new ObjectMapper();
        }

        @org.springframework.context.annotation.Bean
        RazorpayGatewayClient razorpayGatewayClient(Environment env, ObjectMapper objectMapper) {
            return new RazorpayGatewayClient(
                    env.getProperty("app.payment.razorpay.key-id", ""),
                    env.getProperty("app.payment.razorpay.key-secret", ""),
                    env.getProperty("app.payment.razorpay.webhook-secret", ""),
                    objectMapper
            );
        }
    }

    @Test
    void missingCredentialsThrowsClearGatewayException() {
        RazorpayGatewayClient client = new RazorpayGatewayClient("", "", "", new ObjectMapper());
        assertThatThrownBy(() -> client.createGatewayOrder(1L, new BigDecimal("100.00"), "INR"))
                .isInstanceOf(PaymentGatewayException.class)
                .hasMessage("Razorpay test credentials (RAZORPAY_KEY_ID / RAZORPAY_KEY_SECRET) are not configured.");
    }

    @Test
    void bindsRazorpayCredentialsFromEnvironmentVariables() {
        new ApplicationContextRunner()
                .withUserConfiguration(TestConfig.class)
                .withBean(ObjectMapper.class, ObjectMapper::new)
                .withBean(RazorpayGatewayClient.class)
                .withPropertyValues(
                        "RAZORPAY_KEY_ID=rzp_test_env_12345",
                        "RAZORPAY_KEY_SECRET=secret_env_67890",
                        "app.payment.razorpay.key-id=${RAZORPAY_KEY_ID:}",
                        "app.payment.razorpay.key-secret=${RAZORPAY_KEY_SECRET:}",
                        "app.payment.razorpay.webhook-secret=${RAZORPAY_WEBHOOK_SECRET:}"
                )
                .run(context -> {
                    assertThat(context).hasSingleBean(RazorpayGatewayClient.class);
                    RazorpayGatewayClient client = context.getBean(RazorpayGatewayClient.class);
                    assertThat(client.getPublicKeyId()).isEqualTo("rzp_test_env_12345");
                    assertThat(client.verifyPaymentSignature("order_1", "pay_1", "invalid")).isFalse();
                });
    }

    @Test
    void loadsOptionalDotEnvFileViaMainApplicationYaml(@TempDir Path tempDir) throws Exception {
        Path envFile = tempDir.resolve(".env");
        Files.writeString(envFile, """
                RAZORPAY_KEY_ID=rzp_test_dotenv_abc
                RAZORPAY_KEY_SECRET=secret_dotenv_xyz
                """);

        try (ConfigurableApplicationContext context = new SpringApplicationBuilder(DotEnvBootConfig.class)
                .web(WebApplicationType.NONE)
                .run(
                        "--spring.config.location=file:src/main/resources/application.yml",
                        "--spring.config.import=optional:file:" + envFile + "[.properties]",
                        "--spring.autoconfigure.exclude=org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration",
                        "--eureka.client.enabled=false"
                )) {
            Environment env = context.getEnvironment();
            assertThat(env.getProperty("RAZORPAY_KEY_ID")).isEqualTo("rzp_test_dotenv_abc");
            assertThat(env.getProperty("app.payment.razorpay.key-id")).isEqualTo("rzp_test_dotenv_abc");
            assertThat(env.getProperty("app.payment.razorpay.key-secret")).isEqualTo("secret_dotenv_xyz");
            RazorpayGatewayClient client = context.getBean(RazorpayGatewayClient.class);
            assertThat(client.getPublicKeyId()).isEqualTo("rzp_test_dotenv_abc");
        }
    }
}
