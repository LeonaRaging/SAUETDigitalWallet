package sa.uet.digitalwallet_system.adapter.messaging;

import org.springframework.amqp.core.*;
import org.springframework.amqp.support.converter.JacksonJsonMessageConverter;
import org.springframework.amqp.support.converter.MessageConverter;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;

import java.util.ArrayList;
import java.util.List;

@Configuration
public class RabbitConfig {
    public static final String EXCHANGE = "transfers";
    public static final int PARTITIONS = 4;
    public static final int MAX_QUEUE_LENGTH = 10000;

    public static String routingKey(Long sourceWalletId) {
        return String.valueOf(sourceWalletId % PARTITIONS);
    }

    @Bean
    Declarables transferTopology() {
        DirectExchange exchange = new DirectExchange(EXCHANGE);
        List<Declarable> all = new ArrayList<>(List.of(exchange));
        for (int i = 0; i < PARTITIONS; i++) {
            Queue queue = QueueBuilder.durable(EXCHANGE + "." + i)
                    .maxLength(MAX_QUEUE_LENGTH)
                    .overflow(QueueBuilder.Overflow.rejectPublish)
                    .build();
            all.add(queue);
            all.add(BindingBuilder.bind(queue).to(exchange).with(String.valueOf(i)));
        }
        return new Declarables(all);
    }

    @Bean
    MessageConverter messageConverter() {
        return new JacksonJsonMessageConverter();
    }
}
