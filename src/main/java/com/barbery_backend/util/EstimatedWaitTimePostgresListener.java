package com.barbery_backend.util;

import com.barbery_backend.dto.QueueEwtNotification;
import com.barbery_backend.service.EstimatedWaitTimeService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class EstimatedWaitTimePostgresListener {

    private static final String CHANNEL = "queue_ewt_channel";

    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private final EstimatedWaitTimeService estimatedWaitTimeService;

    private volatile Connection connection;
    private ExecutorService executorService;

    public EstimatedWaitTimePostgresListener(
            DataSource dataSource,
            ObjectMapper objectMapper,
            EstimatedWaitTimeService estimatedWaitTimeService
    ) {
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
        this.estimatedWaitTimeService = estimatedWaitTimeService;
    }

    @PostConstruct
    public void startListening() {
        executorService = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "ewt-postgres-db-listener");
            thread.setDaemon(true);
            return thread;
        });
        executorService.submit(this::listenLoop);
    }

    private void listenLoop() {
        while (!Thread.currentThread().isInterrupted()) {
            try (Connection conn = dataSource.getConnection()) {
                connection = conn;
                conn.setAutoCommit(true);

                PGConnection pgConnection = conn.unwrap(PGConnection.class);
                try (Statement statement = conn.createStatement()) {
                    statement.execute("LISTEN " + CHANNEL);
                }

                System.out.println("Listening to PostgreSQL: " + CHANNEL);
                while (!Thread.currentThread().isInterrupted() && !conn.isClosed()) {
                    PGNotification[] notifications = pgConnection.getNotifications(1000);
                    if (notifications == null) continue;

                    for (PGNotification notification : notifications) {
                        processNotification(notification.getParameter());
                    }
                }
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) {
                    System.err.println("PostgreSQL EWT listener error: " + error.getMessage());
                    try {
                        Thread.sleep(3000);
                    } catch (InterruptedException interrupted) {
                        Thread.currentThread().interrupt();
                    }
                }
            } finally {
                connection = null;
            }
        }
    }

    private void processNotification(String payload) {
        try {
            QueueEwtNotification notification =
                    objectMapper.readValue(payload, QueueEwtNotification.class);
            estimatedWaitTimeService.recalculateAndPublish(
                    notification.shopId(),
                    notification.barberId()
            );
            System.out.println("EWT updates published for shop="
                    + notification.shopId() + ", barber=" + notification.barberId());
        } catch (Exception error) {
            System.err.println("EWT notification processing error: " + error.getMessage());
        }
    }

    @PreDestroy
    public void stopListening() {
        if (executorService != null) executorService.shutdownNow();

        Connection conn = connection;
        if (conn != null) {
            try {
                conn.close();
            } catch (Exception error) {
                System.err.println("Error closing EWT listener connection: " + error.getMessage());
            }
        }
    }
}
