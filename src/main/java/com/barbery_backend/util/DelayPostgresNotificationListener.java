package com.barbery_backend.util;

import com.barbery_backend.dto.DelayStatusEvent;
import com.barbery_backend.service.DelayService;
import jakarta.annotation.PostConstruct;
import jakarta.annotation.PreDestroy;
import org.postgresql.PGConnection;
import org.postgresql.PGNotification;
import org.springframework.stereotype.Component;
import tools.jackson.databind.ObjectMapper;

import javax.sql.DataSource;
import java.sql.Connection;
import java.sql.Statement;
import java.time.LocalDateTime;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;

@Component
public class DelayPostgresNotificationListener {

    private static final String CHANNEL = "delay_status_channel";

    private final DataSource dataSource;
    private final ObjectMapper objectMapper;
    private final DelayService delayService;

    private volatile Connection connection;
    private ExecutorService executorService;

    public DelayPostgresNotificationListener(
            DataSource dataSource,
            ObjectMapper objectMapper,
            DelayService delayService
    ) {
        this.dataSource = dataSource;
        this.objectMapper = objectMapper;
        this.delayService = delayService;
    }


    //it creates the bg-thread for listening the DB for getting the const. update from it
    @PostConstruct
    public void startListening() {
        executorService = Executors.newSingleThreadExecutor(task -> {
            Thread thread = new Thread(task, "delay-sse-db-listener");
            thread.setDaemon(true);
            return thread;
        });

        executorService.submit(this::listenLoop);
    }


    // it listens channel of db - delay_status_channel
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
                    PGNotification[] notifications = pgConnection.getNotifications(1000);// this line checks every sec for response from Postgresql db
                    if (notifications == null) {
                        continue;
                    }

                    for (PGNotification notification : notifications) {
                        publishNotification(notification.getParameter());
                    }
                }
            } catch (Exception error) {
                if (!Thread.currentThread().isInterrupted()) {
                    System.err.println("PostgreSQL delay listener error: " + error.getMessage());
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

    //it receives the data from listenLoop on every 1 second
    private void publishNotification(String payload) {
        try {
            DelayStatusEvent notification =
                    objectMapper.readValue(payload, DelayStatusEvent.class); //payload JSON ko DelayStatusEvent mein parse karta hai

            DelayStatusEvent currentState = DelayStatusEvent.from(  //response fields ko SSE event ke format mein rakhta hai.
                    delayService.getDelayByShopAndBarber(           //it gets the updated data from delay table
                            notification.shopId(),
                            notification.barberId()
                    )
            ).withServerTime(LocalDateTime.now());

            delayService.publishDelayUpdate(currentState);
            System.out.println("SSE delay event sent for shop="
                    + notification.shopId() + ", barber=" + notification.barberId());
        } catch (Exception error) {
            System.err.println("Delay notification processing error: " + error.getMessage());
        }
    }

    @PreDestroy
    public void stopListening() {
        if (executorService != null) {
            executorService.shutdownNow();
        }

        Connection conn = connection;
        if (conn != null) {
            try {
                conn.close();
            } catch (Exception error) {
                System.err.println("Error closing PostgreSQL listener: " + error.getMessage());
            }
        }
    }
}
