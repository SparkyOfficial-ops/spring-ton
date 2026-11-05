package dev.springton.autoconfigure;

import org.springframework.boot.autoconfigure.condition.ConditionOutcome;
import org.springframework.boot.autoconfigure.condition.SpringBootCondition;
import org.springframework.context.annotation.ConditionContext;
import org.springframework.core.type.AnnotatedTypeMetadata;

/**
 * Memory is the store unless the application asked for JDBC.
 */
class MemoryRepositoryCondition extends SpringBootCondition {

    @Override
    public ConditionOutcome getMatchOutcome(ConditionContext context, AnnotatedTypeMetadata metadata) {
        String mode = context.getEnvironment().getProperty("ton.repository", "auto");
        if ("jdbc".equalsIgnoreCase(mode)) {
            return ConditionOutcome.noMatch("ton.repository=jdbc");
        }
        return ConditionOutcome.match("invoices stay in memory");
    }
}
