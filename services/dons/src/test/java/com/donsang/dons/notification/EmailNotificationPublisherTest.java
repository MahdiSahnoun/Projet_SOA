package com.donsang.dons.notification;

import static org.assertj.core.api.Assertions.assertThatCode;
import static org.mockito.ArgumentMatchers.any;
import static org.mockito.ArgumentMatchers.eq;
import static org.mockito.Mockito.verify;
import static org.mockito.Mockito.when;

import java.util.Map;
import java.util.concurrent.CompletableFuture;

import org.apache.kafka.common.KafkaException;
import org.junit.jupiter.api.Test;
import org.junit.jupiter.api.extension.ExtendWith;
import org.mockito.Mock;
import org.mockito.junit.jupiter.MockitoExtension;
import org.springframework.kafka.core.KafkaTemplate;

/**
 * La notification email est « best-effort » : un producteur Kafka indisponible
 * ne doit jamais faire échouer la requête métier (régression corrigée : le
 * {@code send} synchrone échouait et remontait jusqu'au contrôleur en HTTP 500).
 */
@ExtendWith(MockitoExtension.class)
class EmailNotificationPublisherTest {

    @Mock
    @SuppressWarnings("unused")
    private KafkaTemplate<String, EmailNotificationEvent> kafka;

    private EmailNotificationEvent evenement() {
        return new EmailNotificationEvent(null, EmailNotificationEvent.Type.DON_STATUT_CHANGE,
                "donneur@test.tn", "Donneur Démo", "DON-1", Map.of("statut", "EN_ATTENTE"));
    }

    @Test
    void producteurKafkaInjoignable_nePropagePasL_erreur() {
        when(kafka.send(eq("notifications.email"), any(), any(EmailNotificationEvent.class)))
                .thenThrow(new KafkaException("No resolvable bootstrap urls given in bootstrap.servers"));
        EmailNotificationPublisher publisher = new EmailNotificationPublisher(kafka, "notifications.email");

        assertThatCode(() -> publisher.publierApresCommit(evenement())).doesNotThrowAnyException();
    }

    @Test
    void producteurDisponible_publieSurLeTopic() {
        when(kafka.send(eq("notifications.email"), any(), any(EmailNotificationEvent.class)))
                .thenReturn(CompletableFuture.completedFuture(null));
        EmailNotificationEvent evenement = evenement();
        EmailNotificationPublisher publisher = new EmailNotificationPublisher(kafka, "notifications.email");

        publisher.publierApresCommit(evenement);

        verify(kafka).send("notifications.email", evenement.eventId(), evenement);
    }
}
