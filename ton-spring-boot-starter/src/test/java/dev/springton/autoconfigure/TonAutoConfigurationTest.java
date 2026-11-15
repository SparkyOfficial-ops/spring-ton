package dev.springton.autoconfigure;

import dev.springton.Currency;
import dev.springton.Invoice;
import dev.springton.InvoiceRepository;
import dev.springton.TonPaymentService;
import dev.springton.monitor.TonPaymentMonitor;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.context.ConfigurableApplicationContext;
import org.springframework.core.env.StandardEnvironment;
import org.springframework.core.env.SystemEnvironmentPropertySource;

import java.math.BigDecimal;
import java.time.Instant;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

import static org.assertj.core.api.Assertions.assertThat;

class TonAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TonAutoConfiguration.class))
            .withInitializer(TonAutoConfigurationTest::withoutAmbientMerchantWallet);

    /**
     * A developer shell often exports {@code TON_MERCHANT_WALLET}. Spring would treat that
     * as {@code ton.merchant-wallet} and turn the starter on, so this suite hides it.
     */
    private static void withoutAmbientMerchantWallet(ConfigurableApplicationContext context) {
        String name = StandardEnvironment.SYSTEM_ENVIRONMENT_PROPERTY_SOURCE_NAME;
        if (context.getEnvironment().getPropertySources().get(name) instanceof SystemEnvironmentPropertySource environment) {
            Map<String, Object> env = new HashMap<>(environment.getSource());
            env.keySet().removeIf(key -> key.equalsIgnoreCase("TON_MERCHANT_WALLET"));
            context.getEnvironment().getPropertySources()
                    .replace(name, new SystemEnvironmentPropertySource(name, env));
        }
    }

    @Test
    void staysOutOfTheWayUntilAWalletIsConfigured() {
        runner.run(context -> assertThat(context).doesNotHaveBean(TonPaymentService.class));
    }

    @Test
    void createsInvoicesWithoutOpeningAListener() throws Exception {
        runner.withPropertyValues(
                "ton.merchant-wallet=0:" + "ab".repeat(32),
                "ton.api-key=test-key",
                "ton.accepted-assets=TON,USDT",
                "ton.listener-enabled=false"
        ).run(context -> {
            assertThat(context).hasSingleBean(TonPaymentService.class);
            assertThat(context).doesNotHaveBean(TonPaymentMonitor.class);
            Invoice invoice = context.getBean(TonPaymentService.class)
                    .createInvoice(new BigDecimal("15.0"), Currency.USDT, "order_777");
            assertThat(invoice.getOrderId()).isEqualTo("order_777");
            assertThat(invoice.getPaymentLink()).contains(invoice.getMemo());
            String imports = new String(TonAutoConfiguration.class.getClassLoader()
                    .getResourceAsStream("META-INF/spring/org.springframework.boot.autoconfigure.AutoConfiguration.imports")
                    .readAllBytes());
            assertThat(imports).contains(TonAutoConfiguration.class.getName());
        });
    }

    @Test
    void aCustomRepositoryReplacesTheMemoryStore() {
        runner.withPropertyValues(
                "ton.merchant-wallet=0:" + "ab".repeat(32),
                "ton.listener-enabled=false"
        ).withBean(InvoiceRepository.class, EmptyRepository::new).run(context ->
                assertThat(context.getBean(InvoiceRepository.class)).isInstanceOf(EmptyRepository.class));
    }

    private static final class EmptyRepository implements InvoiceRepository {
        @Override
        public void save(Invoice invoice) {
        }

        @Override
        public Optional<Invoice> findByMemo(String memo) {
            return Optional.empty();
        }

        @Override
        public List<Invoice> findByOrderId(String orderId) {
            return List.of();
        }

        @Override
        public boolean memoExists(String memo) {
            return false;
        }

        @Override
        public boolean markPaid(Invoice invoice, String txHash, String eventId, String senderAddress, Instant paidAt) {
            return false;
        }

        @Override
        public int deleteExpiredBefore(Instant cutoff) {
            return 0;
        }
    }
}
