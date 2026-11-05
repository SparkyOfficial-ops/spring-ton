package dev.springton.autoconfigure;

import dev.springton.InvoiceRepository;
import dev.springton.InMemoryInvoiceRepository;
import dev.springton.jdbc.JdbcInvoiceRepository;
import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.AutoConfigurations;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseBuilder;
import org.springframework.jdbc.datasource.embedded.EmbeddedDatabaseType;

import javax.sql.DataSource;

import static org.assertj.core.api.Assertions.assertThat;

class TonJdbcAutoConfigurationTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withConfiguration(AutoConfigurations.of(TonJdbcRepositoryAutoConfiguration.class, TonAutoConfiguration.class))
            .withPropertyValues(
                    "ton.merchant-wallet=0:" + "ab".repeat(32),
                    "ton.listener-enabled=false")
            .withBean(DataSource.class, () -> new EmbeddedDatabaseBuilder()
                    .generateUniqueName(true)
                    .setType(EmbeddedDatabaseType.H2)
                    .build());

    @Test
    void aDataSourceSelectsJdbc() {
        runner.run(context -> assertThat(context.getBean(InvoiceRepository.class)).isInstanceOf(JdbcInvoiceRepository.class));
    }

    @Test
    void memoryModeIgnoresTheDataSource() {
        runner.withPropertyValues("ton.repository=memory")
                .run(context -> assertThat(context.getBean(InvoiceRepository.class)).isInstanceOf(InMemoryInvoiceRepository.class));
    }
}
