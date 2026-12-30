package dev.springton.autoconfigure;

import dev.springton.InvoiceRepository;
import dev.springton.jdbc.JdbcInvoiceRepository;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.autoconfigure.jdbc.DataSourceAutoConfiguration;
import org.springframework.context.annotation.Bean;
import org.springframework.jdbc.core.JdbcTemplate;

import javax.sql.DataSource;

@AutoConfiguration(before = TonAutoConfiguration.class, after = DataSourceAutoConfiguration.class)
@ConditionalOnProperty(prefix = "ton", name = "merchant-wallet")
@ConditionalOnClass(JdbcTemplate.class)
@ConditionalOnBean(DataSource.class)
@ConditionalOnMissingBean(InvoiceRepository.class)
@ConditionalOnExpression("'${ton.repository:auto}' != 'memory'")
public class TonJdbcRepositoryAutoConfiguration {

    @Bean
    public InvoiceRepository invoiceRepository(DataSource dataSource) {
        return new JdbcInvoiceRepository(dataSource);
    }
}
