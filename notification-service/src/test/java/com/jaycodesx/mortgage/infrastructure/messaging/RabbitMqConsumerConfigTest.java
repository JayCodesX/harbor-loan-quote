package com.jaycodesx.mortgage.infrastructure.messaging;

import com.jaycodesx.mortgage.ratesheet.service.RateSheetActivatedConsumer;
import com.jaycodesx.mortgage.ratesheet.service.RateSheetConnectionRegistry;
import org.junit.jupiter.api.Test;
import org.springframework.boot.test.context.runner.ApplicationContextRunner;

import static org.assertj.core.api.Assertions.assertThat;
import static org.mockito.Mockito.mock;

/**
 * Pins which RabbitMQ pieces exist for each combination of the two switches.
 * The case that matters is the production one: Kafka carries rate changes, so the
 * rate-sheet listener is off, but the quote-notification queue must still be
 * declared or live quote updates stop.
 */
class RabbitMqConsumerConfigTest {

    private final ApplicationContextRunner runner = new ApplicationContextRunner()
            .withUserConfiguration(RabbitMqConsumerConfig.class, RateSheetActivatedConsumer.class)
            .withBean(RateSheetConnectionRegistry.class, () -> mock(RateSheetConnectionRegistry.class));

    @Test
    void bothListenersAreWiredWhenRabbitMqConsumingIsOn() {
        runner.withPropertyValues("app.rabbitmq.consumer.enabled=true").run(context -> {
            assertThat(context).hasBean("quoteNotificationSnapshotQueue");
            assertThat(context).hasBean("rateSheetActivatedQueue");
            assertThat(context).hasSingleBean(RateSheetActivatedConsumer.class);
        });
    }

    @Test
    void quoteNotificationsSurviveHandingRateSheetsToKafka() {
        runner.withPropertyValues(
                "app.rabbitmq.consumer.enabled=true",
                "app.rabbitmq.rate-sheet-consumer.enabled=false"
        ).run(context -> {
            assertThat(context).hasBean("quoteNotificationSnapshotQueue");
            assertThat(context).hasBean("quoteNotificationSnapshotBinding");
            assertThat(context).doesNotHaveBean("rateSheetActivatedQueue");
            assertThat(context).doesNotHaveBean("rateSheetActivatedBinding");
            assertThat(context).doesNotHaveBean(RateSheetActivatedConsumer.class);
        });
    }

    @Test
    void nothingIsWiredWhenRabbitMqConsumingIsOff() {
        runner.withPropertyValues("app.rabbitmq.consumer.enabled=false").run(context -> {
            assertThat(context).doesNotHaveBean("quoteNotificationSnapshotQueue");
            assertThat(context).doesNotHaveBean("rateSheetActivatedQueue");
            assertThat(context).doesNotHaveBean(RateSheetActivatedConsumer.class);
        });
    }

    @Test
    void theRateSheetSwitchAloneDoesNotTurnRabbitMqOn() {
        runner.withPropertyValues("app.rabbitmq.rate-sheet-consumer.enabled=true").run(context -> {
            assertThat(context).doesNotHaveBean("rateSheetActivatedQueue");
            assertThat(context).doesNotHaveBean(RateSheetActivatedConsumer.class);
        });
    }
}
