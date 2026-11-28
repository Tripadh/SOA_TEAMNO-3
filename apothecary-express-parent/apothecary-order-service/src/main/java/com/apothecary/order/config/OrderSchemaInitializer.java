package com.apothecary.order.config;

import lombok.RequiredArgsConstructor;
import lombok.extern.slf4j.Slf4j;
import org.springframework.boot.CommandLineRunner;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Component;

import javax.sql.DataSource;
import java.sql.Connection;

/**
 * Ensures PostgreSQL check constraints created by earlier Hibernate ddl-auto runs
 * do not reject newly added OrderStatus/PaymentStatus/DeliveryStatus enum values.
 */
@Component
@RequiredArgsConstructor
@Slf4j
public class OrderSchemaInitializer implements CommandLineRunner {

    private final DataSource dataSource;
    private final JdbcTemplate jdbcTemplate;

    @Override
    public void run(String... args) {
        try (Connection conn = dataSource.getConnection()) {
            String product = conn.getMetaData().getDatabaseProductName();
            if (product == null || !product.toLowerCase().contains("postgres")) {
                return;
            }
            jdbcTemplate.execute("ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_order_status_check");
            jdbcTemplate.execute("ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_payment_status_check");
            jdbcTemplate.execute("ALTER TABLE orders DROP CONSTRAINT IF EXISTS orders_delivery_status_check");
            log.info("Synchronized PostgreSQL enum check constraints on orders table");
        } catch (Exception ex) {
            log.warn("Could not inspect/update PostgreSQL constraints: {}", ex.getMessage());
        }
    }
}
