package dev.springton.autoconfigure;

import com.fasterxml.jackson.databind.ObjectMapper;
import dev.springton.DefaultTonPaymentService;
import dev.springton.InMemoryInvoiceRepository;
import dev.springton.InvoiceArchivalService;
import dev.springton.InvoiceRepository;
import dev.springton.TonPaymentException;
import dev.springton.TonPaymentProperties;
import dev.springton.TonPaymentService;
import dev.springton.api.RestTonApiClient;
import dev.springton.api.TonApiClient;
import dev.springton.monitor.TonPaymentMonitor;
import org.springframework.beans.factory.ObjectProvider;
import org.springframework.boot.autoconfigure.AutoConfiguration;
import org.springframework.boot.autoconfigure.condition.ConditionalOnBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnExpression;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingBean;
import org.springframework.boot.autoconfigure.condition.ConditionalOnMissingClass;
import org.springframework.boot.autoconfigure.condition.ConditionalOnProperty;
import org.springframework.boot.context.properties.EnableConfigurationProperties;
import org.springframework.context.ApplicationEventPublisher;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Conditional;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;

import javax.sql.DataSource;
import java.time.Clock;

@AutoConfiguration
@EnableConfigurationProperties(TonPaymentProperties.class)
@ConditionalOnProperty(prefix = "ton", name = "merchant-wallet")
public class TonAutoConfiguration {

    @Bean
    @ConditionalOnMissingBean(InvoiceRepository.class)
    @Conditional(MemoryRepositoryCondition.class)
    public InvoiceRepository invoiceRepository() {
        return new InMemoryInvoiceRepository();
    }

    @Bean
    @ConditionalOnProperty(prefix = "ton", name = "repository", havingValue = "jdbc")
    @ConditionalOnMissingBean({InvoiceRepository.class, javax.sql.DataSource.class})
    public InvoiceRepository jdbcRepositoryRequiresDataSource() {
        throw new TonPaymentException("ton.repository=jdbc requires a DataSource");
    }

    @Bean
    @ConditionalOnProperty(prefix = "ton", name = "repository", havingValue = "jdbc")
    @ConditionalOnBean(DataSource.class)
    @ConditionalOnMissingClass("org.springframework.jdbc.core.JdbcTemplate")
    @ConditionalOnMissingBean(InvoiceRepository.class)
    public InvoiceRepository jdbcRepositoryRequiresSpringJdbc() {
        throw new TonPaymentException("ton.repository=jdbc requires spring-jdbc on the classpath");
    }

    @Bean
    @ConditionalOnMissingBean
    public TonApiClient tonApiClient(TonPaymentProperties properties, ObjectProvider<ObjectMapper> objectMappers) {
        return new RestTonApiClient(properties, objectMappers.getIfAvailable(ObjectMapper::new));
    }

    @Bean
    @ConditionalOnMissingBean
    public TonPaymentService tonPaymentService(TonPaymentProperties properties, InvoiceRepository repository) {
        return new DefaultTonPaymentService(properties, repository, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean
    @ConditionalOnProperty(prefix = "ton", name = "listener-enabled", havingValue = "true", matchIfMissing = true)
    public TonPaymentMonitor tonPaymentMonitor(TonPaymentProperties properties,
                                               TonApiClient client,
                                               InvoiceRepository repository,
                                               ApplicationEventPublisher publisher) {
        return new TonPaymentMonitor(properties, client, repository, publisher, Clock.systemUTC());
    }

    @Bean
    @ConditionalOnMissingBean
    public InvoiceArchivalService invoiceArchivalService(InvoiceRepository repository,
                                                         TonPaymentProperties properties) {
        return new InvoiceArchivalService(repository, properties, Clock.systemUTC());
    }

    @Configuration(proxyBeanMethods = false)
    @ConditionalOnExpression("${ton.invoice-retention-days:90} > 0")
    @EnableScheduling
    static class ArchivalSchedulingConfiguration {
    }
}
